# SPDX-License-Identifier: Apache-2.0
"""What stands between the shell app and the table: its log (applog.py), a capture of its packets (capture.py) and its peer
(peer.py). The app's own side is tested on the JVM (lab/shapes-app/test.sh), and the two together in chain.py there."""
import dataclasses
import hashlib
import os
import socket
import ssl
import struct
import tempfile
import threading
import time
import unittest

import applog
import capture
import counters
import peer
import plans
import synthetic
from applog import LogError
from plans import AUDIO, STEADY
from tracefile import SET_BACK, TCP, UDP, Marker, Packet, Trace, TraceError

HERE = os.path.dirname(os.path.abspath(__file__))
APP = synthetic.APP


def fixture(name):
    with open(os.path.join(HERE, "testdata", name), encoding="ascii") as f:
        return f.read()


class Log(unittest.TestCase):
    def setUp(self):
        # Written by the app's own code on a clock moved by hand (ShapesLabTest.testTheLogsText).
        self.plan, self.text = plans.parse(fixture("app.plan")), fixture("app.log")
        self.log = applog.parse(self.text)

    def test_the_apps_log_is_read(self):
        log = self.log
        self.assertEqual((log.session, log.plan, log.family), ("fixture-1", self.plan.sha256(), "jvm"))
        self.assertEqual(log.clocks, [(1_800_000_005_000, 5_000_000), (1_800_000_008_000, 8_000_000)])
        self.assertEqual(([i for _, i in log.sent], [i for _, i in log.late], log.failed), ([0, 2, 4, 5, 6, 7, 8, 9], [10, 11, 12], [(40_000, 3, "IOException")]))
        self.assertEqual((log.replies, log.received), ([(1_990_000, "u", 35)], {"u": (12, 3456)}))
        self.assertEqual((log.phone, log.refused), ([(True, False, False)] * 2, 1))
        self.assertEqual([size for _, size in log.marks], applog.mark_sizes(self.plan.sha256()))
        applog.check(log, self.plan)

    def test_the_label_is_what_was_sent(self):
        # Steady: 0 to 60 ms (the frame at 40 failed) and 1,000 to 1,040; what came after was left out for lateness. The lone frames at
        # 460 and 860 ms join the audio, not the steady. (testdata/app.plan)
        self.assertEqual(applog.intervals(self.log, self.plan, STEADY), [(0, 60_000), (1_000_000, 1_040_000)])
        self.assertEqual(applog.intervals(self.log, self.plan, AUDIO), [(0, 1_040_000)])
        label = applog.label(self.log, self.plan, applog.Match(7_250_400, 12_345, 0, [], 2, 0.0104), 5, [], {"network": "wifi"})
        self.assertEqual((label["from_ms"], label["to_ms"]), (7250, 10250))
        self.assertEqual(label["sends"], {"made": 8, "late": 3, "failed": 2, "uncounted": 2, "received_pm": 43200, "resent_pm": 10, "lag_ms": 12.3, "behind_ms": 0.0})
        self.assertEqual((label["steady_ms"], label["audio_ms"]), ([[7250, 7310], [8250, 8290]], [[7250, 8290]]))
        self.assertEqual((label["class"], label["family"], label["condition"]), ("voice-20-dtx", "jvm", {"awake": "yes", "network": "wifi", "screen": "off"}))
        self.assertEqual((label["split"], label["made"], label["plan"]), ("training", {"pool": "training"}, self.plan.sha256()))
        for phone, condition in (((None, None, None), {}), ((False, True, False), {"screen": "on"}), ((False, False, True), {"screen": "off", "doze": "yes"})):
            self.log.phone = [phone] * 2
            self.assertEqual(applog.label(self.log, self.plan, applog.Match(0, 0, 0, []), 5, [])["condition"], condition)

    def test_how_late_the_app_came(self):
        # Of twenty sends one is 150 ms late, and does not count; the next latest is 40.
        plan = plans.Plan("x", "mqtt", 9, [plans.Send(i * 100_000, "a", "u", 9) for i in range(20)], made={"pool": "trial"})
        late = [150_000, 40_000] + [1_000] * 18
        log = applog.Log(sent=[(i * 100_000 + ms, i) for i, ms in enumerate(late)])
        self.assertEqual((applog.behind_ms(log, plan), applog.behind_ms(applog.Log(), plan)), (150.0, 0.0))
        self.assertEqual((applog.behind_ms(log, plan, 0.9), applog.behind_ms(log, plan, 1)), (40.0, 150.0))

    def test_the_apps_constants_are_these(self):
        with open(os.path.join(HERE, "..", "shapes-app", "src", "org", "visadahyu", "lab", "shapesapp", "ShapesLabPacer.java"), encoding="utf-8") as f:
            self.assertIn(f"LATE_US = {applog.LATE_MS}_000;", f.read())

    def test_intervals_join_up_to_their_gap(self):
        for tag, gap in ((STEADY, 250_000), (AUDIO, 1_000_000)):
            plan = plans.Plan("x", "voice-20", 9, [plans.Send(0, "a", "u", 9, tag)] * 4, made={"pool": "trial"})
            log = applog.Log(sent=[(0, 0), (gap, 1), (2 * gap + 1, 2), (3 * gap, 3)])
            self.assertEqual(applog.intervals(log, plan, tag), [(0, gap), (2 * gap + 1, 3 * gap)])
        self.assertEqual(applog.intervals(applog.Log(sent=[(5, 0)]), plan, AUDIO), [])  # one send is no interval

    def test_refused(self):
        for old, new in (("shapes-log\t1", "shapes-log\t2"), ("end\t", "end\t1"), ("s\t0\t0\n", ""), ("family\tjvm", "s\t0\t0"), ("s\t20000\t2", "s\t20000"),
                         ("s\t20000\t2", "sk\t20000\t2"), ("s\t20000\t2", "s\tx\t2"), ("s\t20000\t2", "clock\t1\t1"), ("s\t20000\t2", "session\tother"), ("m\t-250001", "m\t250001"), ("w\t3\t1\t0\t0\n", "r\t3\tu\t1\n"),
                         ("w\t3\t1\t0\t0", "w\t3\tyes\t0\t0"), ("w\t3\t1\t0\t0", "w\t3\t1"), ("q\t2990000\tu", "q\t2990000")):
            self.assertIn(old, self.text)
            with self.assertRaises(LogError, msg=f"{old!r} {new!r}"):
                applog.parse(self.text.replace(old, new, 1))
        for change in (lambda log: log.sent.pop(), lambda log: log.sent.append((9, 0)), lambda log: log.late.append((9, 1)), lambda log: setattr(log, "plan", "0" * 64),
                       lambda log: setattr(log, "session", "other"), lambda log: log.marks.reverse(), lambda log: log.phone.__setitem__(1, (True, True, False)),
                       lambda log: log.phone.__setitem__(1, (False, False, False))):
            log = applog.parse(self.text)
            change(log)
            with self.assertRaises(LogError):
                applog.check(log, self.plan)


def played(name, seconds=12, **more):
    """A plan played by arithmetic as synthetic.py does, with the marks a phone's session has, in a trace that began 5 s before."""
    plan = plans.make(name, 2, seconds, **more)
    trace, log = synthetic.play(plan)
    log.marks = list(zip((-250_000, seconds * 1_000_000 + 250_000), applog.mark_sizes(log.plan)))
    marks = [Packet(us, trace.wall_start + us // 1000, 1, APP, False, size, size + 28) for us, size in log.marks]
    moved = [dataclasses.replace(p, us=p.us + 5_000_000) for p in marks[:1] + trace.events + marks[1:]]
    # The app gives the peer's packets their answers a moment after they come.
    log.replies = [(p.us - 5_000_000, "u", p.payload) for p in moved[1:-1] if plan.replies and not p.down and p.protocol == UDP]
    return plan, log, Trace(trace.wall_start - 5_000, trace.boot_us, moved)


class Match(unittest.TestCase):
    def test_every_class_fits_its_own_trace(self):
        for name in plans.MAKERS:
            plan, log, trace = played(name)
            fit = applog.match(log, plan, trace, APP)
            self.assertEqual((fit.offset_us, fit.lag_us, fit.problems), (5_000_000, 0, []), name)
            datagrams = sum(1 for s in plan.sends if s.side == "a" and s.channel == "u") + len(log.replies) + 2
            self.assertEqual(fit.datagrams, datagrams, name)

    def test_the_session_is_found_among_others(self):
        one, two = played("telemetry"), played("voice-20")
        later = [dataclasses.replace(p, us=p.us + 60_000_000) for p in two[2].events]
        greeting = Packet(1, 0, 1, APP, False, 1, 29)
        both = Trace(0, 0, [greeting] + one[2].events + [greeting] + later)
        self.assertEqual(applog.match(one[1], one[0], both, APP).offset_us, 5_000_000)
        fit = applog.match(two[1], two[0], both, APP)
        self.assertEqual((fit.offset_us, fit.problems), (65_000_000, []))
        # Its own part begins with its first mark, a quarter second before its start, and has clocks of its own.
        cut, moved = applog.within(both, fit, two[0])
        self.assertEqual((len(cut.events), cut.events[0].us, moved.offset_us, cut.boot_us), (len(later) - 1, 0, 250_000, 64_750_000))
        self.assertEqual(cut.wall_start, later[0].wall)

    def test_a_clock_moved_in_another_sessions_time(self):
        plan, log, trace = played("game-sync-30")
        before = [Packet(1, trace.wall_start - 7_000_000, 1, APP, False, 1, 29), Marker(2, trace.wall_start, SET_BACK)]
        cut, moved = applog.within(Trace(trace.wall_start - 7_000_000, 0, before + trace.events), applog.match(log, plan, trace, APP), plan)
        self.assertFalse(counters.clock_moved(cut))
        label = applog.label(log, plan, moved, APP, [])
        self.assertEqual((label["from_ms"], label["to_ms"]), (250, 12_250))
        inside = Trace(trace.wall_start, 0, trace.events[:9] + [Marker(trace.events[9].us, trace.events[9].wall, SET_BACK)] + trace.events[9:])
        self.assertTrue(counters.clock_moved(applog.within(inside, applog.match(log, plan, trace, APP), plan)[0]))

    def test_a_datagram_not_counted_is_told(self):
        plan, log, trace = played("game-sync-30")
        ups = [i for i, p in enumerate(trace.events) if not p.down][1:-1]
        for lost in (ups[3:4], ups[:1], ups[-1:], ups[5:40:3], ups):
            events = [p for i, p in enumerate(trace.events) if i not in lost]
            fit = applog.match(log, plan, Trace(0, 0, events), APP)
            self.assertEqual((fit.uncounted, fit.datagrams, fit.offset_us, fit.lag_us, fit.problems), (len(lost), len(ups) + 2 - len(lost), 5_000_000, 0, []))
        # Without a mark nothing says where the session stands.
        for mark in (0, -1):
            events = [p for p in trace.events if p is not [q for q in trace.events if not q.down][mark]]
            self.assertIn("not in the trace", applog.match(log, plan, Trace(0, 0, events), APP).problems[0])

    def test_a_datagram_of_a_marks_size(self):
        # One of the session's own is as long as its last mark; the rest after it is not taken for left out.
        plan = plans.Plan("x", "mqtt", 9, [], made={"pool": "trial"})
        first, last = applog.mark_sizes(plan.sha256())
        sends = [(-250_000, first), (1_000_000, 50), (2_000_000, last), (3_000_000, 60), (9_250_000, last)]
        log = applog.Log(marks=[sends[0], sends[-1]], replies=[(us, "u", size) for us, size in sends[1:-1]])
        at = lambda chosen: Trace(0, 0, [Packet(us + 1_000_000, 0, 1, APP, False, size, size + 28) for us, size in chosen])
        self.assertEqual(applog.match(log, plan, at(sends), APP).uncounted, 0)
        self.assertEqual(applog.match(log, plan, at(sends[:2] + sends[3:]), APP).uncounted, 1)
        self.assertIn("not in the trace", applog.match(log, plan, at(sends[:4]), APP).problems[0])
        # A mark counted up to two seconds late, as after a pause, is the mark still.
        for late, fits in ((2_000_000, True), (2_000_001, False)):
            self.assertEqual(not applog.match(log, plan, at(sends[:-1] + [(9_250_000 + late, last)]), APP).problems, fits)

    def test_a_packet_added_does_not_fit(self):
        plan, log, trace = played("game-sync-30")
        at = next(i for i, p in enumerate(trace.events) if i > 50 and not p.down)
        for events in (trace.events[:at] + [trace.events[at]] + trace.events[at:],
                       trace.events[:at] + [dataclasses.replace(trace.events[at], payload=trace.events[at].payload + 1)] + trace.events[at + 1 :]):
            self.assertIn("not in the trace", applog.match(log, plan, Trace(0, 0, events), APP).problems[0])
        self.assertIn("not in the trace", applog.match(log, plan, trace, APP + 1).problems[0])

    def test_lags(self):
        plan, log, trace = played("tunnel-keepalive")
        events = [dataclasses.replace(p, us=p.us + late) for p, late in zip([p for p in trace.events if not p.down], (300, 0, 900))]
        fit = applog.match(log, plan, Trace(0, 0, events), APP)
        self.assertEqual((fit.offset_us, fit.lag_us, fit.datagrams), (5_000_300, 900, 3))

    def test_a_session_that_did_not_happen_is_not_whole(self):
        plan, log, trace = played("acks-quic")
        due = sum(s.size for s in plan.sends)
        log.received = {"u": (1, due)}
        fit = applog.Match(0, 0, 2, [])
        self.assertEqual((applog.received_share(log, plan), applog.shortfalls(log, plan, fit)), (1, []))
        log.received = {"u": (1, due // 2)}
        self.assertEqual(applog.shortfalls(log, plan, fit), ["50.0% not received"])
        log.received = {}
        self.assertEqual(applog.shortfalls(log, plan, fit), ["100.0% not received"])
        # Of two channels the one that came worse says it.
        both = plans.Plan("x", "mqtt", 9, [plans.Send(0, "p", "u", 100), plans.Send(1, "p", "t", 100)], made={"pool": "trial"})
        self.assertEqual(applog.received_share(applog.Log(received={"u": (1, 100), "t": (1, 40)}), both), 0.4)
        self.assertEqual(applog.received_share(applog.Log(received={"t": (1, 100)}), both), 0)
        self.assertEqual(applog.shortfalls(applog.Log(refused=2), plan, fit), ["100.0% failed", "100.0% not received"])
        plan, log, _ = played("upload")
        self.assertEqual((applog.received_share(log, plan), applog.shortfalls(log, plan, fit)), (None, []))
        log.sent, log.late = log.sent[:-40], [(us, i) for us, i in log.sent[-40:]]
        log.failed = [(0, 0, "x")]
        self.assertEqual(applog.shortfalls(log, plan, applog.Match(0, 0, 2, [], 20)), ["2.0% left out for lateness", "0.0% failed", "1.0% not counted"])

    def test_a_connections_bytes(self):
        for over, name in (("t", "voice-40"), ("s", "upload")):
            plan, log, trace = played(name, transport=over)
            writes = [i for i, p in enumerate(trace.events) if p.protocol == TCP and not p.down and p.payload]
            lost = Trace(0, 0, [p for i, p in enumerate(trace.events) if i != writes[3]])
            self.assertIn("at least", applog.match(log, plan, lost, APP).problems[0])
            again = Trace(0, 0, [p for i, p in enumerate(trace.events) for _ in range(2 if i in writes else 1)])
            self.assertIn("sent again", applog.match(log, plan, again, APP).problems[0])
            # One in ten lost and sent again, as a network with loss makes it: that fits, and is told.
            tenth = set(writes[::10])
            some = applog.match(log, plan, Trace(0, 0, [p for i, p in enumerate(trace.events) for _ in range(2 if i in tenth else 1)]), APP)
            self.assertEqual(some.problems, [])
            self.assertTrue(0.07 < some.resent < 0.11, some.resent)
            self.assertEqual(applog.match(log, plan, trace, APP).resent, 0)

    def test_the_bytes_of_the_sessions_own_time(self):
        # The plan before it and the log after it cross on another connection, and are not the session's.
        plan, log, trace = played("upload", 3)
        around = [Packet(5_000_000 + us, 0, 9, APP, False, 5000, 5052, TCP) for us in (-400_001, 3_900_001)]
        self.assertEqual(applog.match(log, plan, Trace(0, 0, trace.events + around), APP).problems, [])
        for us in (-400_000, 3_900_000):
            within = Packet(5_000_000 + us, 0, 9, APP, False, 5000 + sum(s.size for s in plan.sends) // 3, 65535, TCP)
            self.assertIn("another connection's", applog.match(log, plan, Trace(0, 0, trace.events + [within]), APP).problems[0])
        # Each write is one record of TLS at the least: 22 bytes, and 16 more where the sender pads.
        self.assertEqual((applog.TLS_RECORD, applog.TLS_PADDING), (22, 16))

    def test_a_pause_fits_and_cuts_the_label(self):
        # The phone slept from 4 to 7 s: what was due then was not sent, and is not in the trace.
        plan, log, trace = played("game-sync-30")
        asleep = lambda us: 4_000_000 <= us < 7_000_000
        log.late = [(7_000_000, i) for us, i in log.sent if asleep(us)]
        log.sent = [(us, i) for us, i in log.sent if not asleep(us)]
        applog.check(log, plan)
        slept = Trace(0, 0, [p for p in trace.events if p.down or not asleep(p.us - 5_000_000)])
        self.assertEqual(applog.match(log, plan, slept, APP).problems, [])
        (a, b), (c, d) = applog.intervals(log, plan, STEADY)
        self.assertEqual((a, b < 4_000_000, b > 3_900_000, c >= 7_000_000, c < 7_100_000, d > 11_900_000), (0, True, True, True, True, True))


def ethernet(source, destination, protocol, ports, payload, fragment=0, kind=0x0800, flags=0x18):
    head = struct.pack(">HHIIBBHHH", *ports, 0, 0, 5 << 4, flags, 0, 0, 0) if protocol == TCP else struct.pack(">HHHH", *ports, 8 + payload, 0)
    ip = struct.pack(">BBHHHBBH4s4s", 0x45, 0, 20 + len(head) + payload, 0, fragment, 64, protocol, 0, socket.inet_aton(source), socket.inet_aton(destination))
    return b"\0" * 12 + struct.pack(">H", kind) + ip + head + b"x" * payload


def pcap(*frames, magic=0xA1B2C3D4, order="<", link=1, unit=1):
    out = struct.pack(order + "IHHiIII", magic, 2, 4, 0, 0, 65535, link)
    for us, frame in frames:
        out += struct.pack(order + "4I", us // 1_000_000, us % 1_000_000 * unit, len(frame), len(frame)) + frame
    return out


class Capture(unittest.TestCase):
    PHONE, HOST, PORT = "10.0.2.15", "10.0.2.2", 18850
    AT = 1_800_000_000_999_500

    def test_the_sessions_packets_alone(self):
        up = lambda protocol, port, own, payload: ethernet(self.PHONE, self.HOST, protocol, (own, port), payload)
        down = lambda protocol, port, own, payload: ethernet(self.HOST, self.PHONE, protocol, (port, own), payload)
        frames = [up(TCP, self.PORT, 40000, 50), up(UDP, 53, 40001, 40), up(UDP, self.PORT + 1, 40002, 100), down(UDP, self.PORT + 1, 40002, 80),
                  up(TCP, self.PORT + 3, 40003, 0), down(TCP, self.PORT + 2, 40004, 1200), up(UDP, self.PORT + 4, 40002, 9),
                  ethernet(self.PHONE, self.HOST, 1, (0, self.PORT + 1), 8), ethernet(self.PHONE, self.HOST, UDP, (40002, self.PORT + 1), 8, kind=0x86DD), b"\0" * 20,
                  ethernet(self.PHONE, self.HOST, UDP, (40002, self.PORT + 1), 8, fragment=100), up(UDP, self.PORT + 1, 40002, 7)]
        wanted = [Packet(0, 1_800_000_000_999, 1, 7, False, 100, 128, UDP), Packet(1000, 1_800_000_001_000, 1, 7, True, 80, 108, UDP),
                  Packet(2000, 1_800_000_001_001, 2, 7, False, 0, 40, TCP), Packet(3000, 1_800_000_001_002, 3, 7, True, 1200, 1240, TCP),
                  Packet(9000, 1_800_000_001_008, 1, 7, False, 7, 35, UDP)]
        timed = [(self.AT + 1000 * (i - 2), f) for i, f in enumerate(frames)]
        for more in ({}, {"order": ">"}, {"magic": 0xA1B23C4D, "unit": 1000}, {"magic": 0xA1B23C4D, "unit": 1000, "order": ">"}):
            trace = capture.trace(pcap(*timed, **more), self.PORT, 7)
            self.assertEqual((trace.wall_start, trace.events), (1_800_000_000_999, wanted))
        # The last packet cut, as when the emulator is killed: the rest stands.
        self.assertEqual(capture.trace(pcap(*timed)[:-3], self.PORT, 7).events, wanted[:-1])

    def test_flows_and_cut_packets(self):
        up, down = ((lambda own, a=a, b=b, back=back: ethernet(a, b, UDP, (self.PORT + 1, own) if back else (own, self.PORT + 1), 8)) for a, b, back in ((self.PHONE, self.HOST, False), (self.HOST, self.PHONE, True)))
        trace = capture.trace(pcap((0, up(4000)), (1, down(4001)), (2, up(4001)), (3, down(4000)), (4, up(4000)[:41]), (5, up(4000)[:42])), self.PORT, 7)
        # A frame kept only up to the ports' header is read, one byte less is passed over.
        self.assertEqual([(p.us, p.flow, p.payload) for p in trace.events], [(0, 1, 8), (1, 2, 8), (2, 2, 8), (3, 1, 8), (5, 1, 8)])

    def test_refused(self):
        one = ethernet(self.PHONE, self.HOST, UDP, (4000, self.PORT + 1), 8)
        for blob in (b"", b"\0" * 40, pcap()[:20], pcap((0, one), link=101), pcap(), pcap((5, one), (4, one)),
                     pcap((0, ethernet(self.PHONE, self.HOST, UDP, (4000, self.PORT + 1), 8, fragment=0x2000)))):
            with self.assertRaises(TraceError):
                capture.trace(blob, self.PORT, 7)


class Peer(unittest.TestCase):
    """The peer on this computer's loopback, against a client written here: the app's own is in chain.py."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = folder.name
        os.makedirs(os.path.join(self.folder, "plans"))
        self.said = []
        self.peer = None
        for _ in range(20):  # four ports in a row, wherever they are free
            try:
                self.peer = peer.Peer(os.path.join(self.folder, "plans"), os.path.join(self.folder, "out"), port=0, say=self.said.append)
                break
            except (OSError, OverflowError):
                continue
        thread = threading.Thread(target=self.peer.run)
        thread.start()
        self.addCleanup(thread.join)
        self.addCleanup(self.peer.stopping.set)

    def keep(self, plan, name=None):
        with open(os.path.join(self.folder, "plans", (name or plan.session) + ".plan"), "w", encoding="ascii") as f:
            f.write(plan.text())

    def greet(self, words):
        s = socket.create_connection(("127.0.0.1", self.peer.port), timeout=10)
        self.addCleanup(s.close)
        s.sendall(words)
        return s, s.makefile("rb")

    def test_a_session(self):
        plan = plans.Plan("t-1", "datachannel-40", 1, [plans.Send(us, "p", c, 100 + us // 1000) for us in range(0, 1_000_000, 100_000) for c in "ust"], made={"pool": "trial"})
        self.keep(plan)
        control, lines = self.greet(b"shapes 1 t-1\n")
        _, length, sha256, certificate = lines.readline().split()
        text = lines.read(int(length))
        self.assertEqual((text.decode(), sha256.decode()), (plan.text(), plan.sha256()))

        context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
        context.check_hostname, context.verify_mode = False, ssl.CERT_NONE
        secure = context.wrap_socket(socket.create_connection(("127.0.0.1", self.peer.port + 3), timeout=10))
        plain = socket.create_connection(("127.0.0.1", self.peer.port + 2), timeout=10)
        datagrams = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        for s in (secure, plain, datagrams):
            self.addCleanup(s.close)
        self.assertEqual((hashlib.sha256(secure.getpeercert(True)).hexdigest().encode(), secure.version()), (certificate, "TLSv1.3"))
        datagrams.settimeout(10)
        datagrams.connect(("127.0.0.1", self.peer.port + 1))
        datagrams.send(b"H")
        self.assertEqual(datagrams.recv(10), b"h")
        control.sendall(b"ready\n")
        self.assertEqual(lines.readline(), b"go\n")
        datagrams.send(b"D" * 30)
        datagrams.send(b"M" * 400)  # a mark is no frame
        plain.sendall(b"D" * 40)
        secure.sendall(b"D" * 50)
        self.assertEqual([len(datagrams.recv(2000)) for _ in range(10)], [100 + 100 * i for i in range(10)])
        for s in (plain, secure):
            got = 0
            while got < 5500:
                got += len(s.recv(5500 - got))
        log = applog.Log()
        words = ["shapes-log\t1", "session\tt-1", f"plan\t{plan.sha256()}", "family\ttest", "clock\t1\t1", "clock\t2\t2", "w\t0\t-\t-\t-", "w\t1\t-\t-\t-"]
        words += [f"m\t{us}\t{size}" for us, size in zip((-1, 1), applog.mark_sizes(plan.sha256()))]
        log = ("\n".join(words) + f"\nend\t{len(words)}\n").encode()
        control.sendall(f"log {len(log)}\n".encode() + log)
        self.assertEqual(lines.readline(), b"bye\n")
        kept = {}
        for n in os.listdir(os.path.join(self.folder, "out", "t-1")):
            with open(os.path.join(self.folder, "out", "t-1", n), "rb") as f:
                kept[n] = f.read()
        self.assertEqual((kept["session.plan"], kept["app.log"]), (text, log))
        self.assertEqual(kept["peer.txt"].decode(), "received s 1 50\nreceived t 1 40\nreceived u 1 30\nlate 0\nsends 30\n")
        # Once is enough.
        self.assertEqual(self.greet(b"shapes 1 t-1\n")[1].readline(), b"no t-1 was played already\n")

    def test_what_it_does_not_play(self):
        self.keep(plans.make("mqtt", 1, 1, "other"), "misnamed")
        for words, answer in ((b"shapes 1 none\n", b"no no plan none\n"), (b"shapes 2 x\n", b"no not a greeting\n"), (b"GET / HTTP/1.1\n", b"no not a greeting\n"),
                              (b"shapes 1 ../plans/misnamed\n", b"no not a greeting\n"), (b"shapes 1 ..\n", b"no not a greeting\n"), (b"shapes 1 misnamed\n", b"no a plan of another name\n")):
            self.assertEqual(self.greet(words)[1].readline(), answer)
        # A log that is not the plan's is not kept.
        self.keep(plans.Plan("t-2", "mqtt", 1, [], made={"pool": "trial"}))
        control, lines = self.greet(b"shapes 1 t-2\n")
        lines.read(int(lines.readline().split()[1]))
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as datagrams:
            datagrams.settimeout(10)
            datagrams.sendto(b"H", ("127.0.0.1", self.peer.port + 1))
            datagrams.recv(1)
        control.sendall(b"ready\nlog 5\nnever")
        self.assertEqual((lines.readline(), lines.readline()), (b"go\n", b""))
        self.assertFalse(os.path.exists(os.path.join(self.folder, "out", "t-2")))
        self.assertTrue(self.said[-1].startswith("session failed: t-2: LogError"), self.said)
        self.assertEqual(self.said[-2], "session begun: t-2")
        # Played and not kept: the ledger has it all the same.
        with open(os.path.join(self.folder, "out", "ledger.tsv"), encoding="utf-8") as f:
            self.assertTrue(f.read().startswith("t-2\tmqtt\ttrial\tnot whole: LogError"))

    def test_a_connection_left_waiting_is_not_the_next_sessions(self):
        self.keep(plans.Plan("t-3", "mqtt", 1, [plans.Send(0, "p", "t", 5)], made={"pool": "trial"}))
        stale = socket.create_connection(("127.0.0.1", self.peer.port + 2), timeout=10)
        self.addCleanup(stale.close)
        control, lines = self.greet(b"shapes 1 t-3\n")
        lines.read(int(lines.readline().split()[1]))
        own = socket.create_connection(("127.0.0.1", self.peer.port + 2), timeout=10)
        self.addCleanup(own.close)
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as datagrams:
            datagrams.settimeout(10)
            datagrams.sendto(b"H", ("127.0.0.1", self.peer.port + 1))
            datagrams.recv(1)
        control.sendall(b"ready\n")
        self.assertEqual((lines.readline(), own.recv(10)), (b"go\n", b"DDDDD"))

    def begun(self, name):
        """A session that the peer has begun and said `go` to: its connection, and the socket its datagrams go to."""
        control, lines = self.greet(f"shapes 1 {name}\n".encode())
        lines.read(int(lines.readline().split()[1]))
        datagrams = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.addCleanup(datagrams.close)
        datagrams.settimeout(10)
        datagrams.sendto(b"H", ("127.0.0.1", self.peer.port + 1))
        self.assertEqual(datagrams.recv(1), b"h")
        control.sendall(b"ready\n")
        self.assertEqual(lines.readline(), b"go\n")
        return control, lines, datagrams

    def test_an_app_that_went_away_keeps_nobody_waiting(self):
        """An app that Android stops ends its connections (the kernel closes a dead process's sockets), and its datagrams' port just falls silent: so the
        peer's own logs of 2026-12-24 have it, from real emulators. The peer is then free at once, whatever its plan still had to send in datagrams."""
        frames = [plans.Send(us, "p", "u", 60) for us in range(0, 60_000_000, 50_000)]
        for name in ("t-4", "t-5"):
            self.keep(plans.Plan(name, "datachannel-40", 60, frames, made={"pool": "trial"}))
        control, lines, _ = self.begun("t-4")
        lines.close()
        control.close()
        since = time.monotonic()
        _, _, datagrams = self.begun("t-5")
        self.assertLess(time.monotonic() - since, 5)
        self.assertIn("session failed: t-4: Refused: no log came", self.said)
        # And nothing of the first one's comes to the second: 20 frames a second, and not 40.
        first = datagrams.recv(100)
        since, n = time.monotonic(), 0
        while time.monotonic() - since < 1:
            n += len(datagrams.recv(100)) == len(first)
        self.assertLess(n, 30)

    def test_one_that_went_away_before_its_turn_is_no_session(self):
        """A try given up while the peer was at another's leaves a connection behind that says the session's name: the runner, at its second try, took it for
        that one's beginning (2026-12-24, c04-a34-1)."""
        for name in ("t-6", "t-7"):
            self.keep(plans.Plan(name, "mqtt", 1, [], made={"pool": "trial"}))
        first, first_lines, _ = self.begun("t-6")
        stale, stale_lines = self.greet(b"shapes 1 t-7\n")
        stale_lines.close()
        stale.close()
        first_lines.close()
        first.close()
        self.begun("t-7")
        self.assertEqual([one for one in self.said if "t-7" in one][:2], ["gone before its turn: t-7", "session begun: t-7"])

    def test_where_it_listens(self):
        for good in ("127.0.0.1", "10.0.0.1", "172.31.0.1", "192.168.1.1"):
            self.assertEqual(peer.private(good), good)
        for bad in ("0.0.0.0", "8.8.8.8", "172.32.0.1", "169.254.0.1", "::1", "localhost", "", "010.0.0.1"):
            with self.assertRaises(ValueError):
                peer.private(bad)


if __name__ == "__main__":
    unittest.main()
