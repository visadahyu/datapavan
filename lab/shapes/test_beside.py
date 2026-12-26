# SPDX-License-Identifier: Apache-2.0
"""The engine's trace set beside the capture (beside.py), on sessions played by arithmetic, and the shapes.py commands record.sh asks."""
import contextlib
import dataclasses
import io
import os
import shutil
import tempfile
import unittest

import applog
import beside
import capture
import plans
import scoring
import shapes
import tracefile
from beside import BesideError, compare, padded
from test_app import APP, ethernet, pcap, played
from tracefile import TCP, UDP, Packet, Trace

CLOCK_US = 1_700_000  # how far the capture's wall clock stands ahead of the phone's


def seen(trace, delay=lambda i, p: 0, lost=(), tunnel=False):
    """What a capture on a clock of its own shows of the engine's trace: each packet but the `lost`, by its place, `delay` us after."""
    out = []
    for i, p in enumerate(trace.events):
        if i in lost:
            continue
        us = p.us + CLOCK_US + delay(i, p)
        size = padded(p.wire) if tunnel else p.payload
        out.append(dataclasses.replace(p, us=us, wall=trace.wall_start + us // 1000, payload=size, wire=size if tunnel else p.wire))
    return Trace(trace.wall_start, 0, sorted(out, key=lambda p: p.us))


def put(result):
    return dict(zip(beside.COLUMNS, beside.cells(plans.make("mqtt", 1, 9), result)))


class Compare(unittest.TestCase):
    def test_every_class_is_the_same_as_itself(self):
        for name in plans.MAKERS:
            plan, log, trace = played(name)
            for tunnel in (False, True):
                b = compare(trace, log, plan, APP, seen(trace, tunnel=tunnel), tunnel)
                self.assertEqual((b.why, b.latest_ms), ([], 0.0), (name, tunnel))
                self.assertEqual([b.differ(c) for c in range(4)], [(0, 0)] * 4, (name, tunnel))
                self.assertEqual(sorted(b.seconds), list(range(len(b.seconds))))
            up = sum(p.payload for p in trace.events if p.protocol == TCP and not p.down)
            self.assertEqual(compare(trace, log, plan, APP, seen(trace)).total(0, 2), up, name)

    def test_the_seconds_are_the_engines(self):
        plan, log, trace = played("game-sync-30")
        b = compare(trace, log, plan, APP, seen(trace))
        # Thirty a second sent and twenty received; the first mark a quarter second before the first.
        self.assertEqual([len(b.seconds), b.seconds[0][0][:2], b.seconds[1][0][:2], b.seconds[5][1][:2]], [14, [1, 0], [30, 20], [30, 20]])
        lines = list(beside.by_second(b))
        self.assertEqual(lines[0], ("second", "up_engine", "up_capture", "down_engine", "down_capture", "up_bytes_engine", "up_bytes_capture", "down_bytes_engine", "down_bytes_capture"))
        self.assertEqual(lines[2], (1, 30, 30, 20, 20, 0, 0, 0, 0))

    def test_a_packet_that_leaves_later_falls_in_the_next_second(self):
        plan, log, trace = played("game-sync-30")
        # The last send of a second leaves 50 ms late, and those behind it wait their turn, less and less.
        third = max(i for i, p in enumerate(trace.events) if not p.down and p.wall // 1000 == trace.wall_start // 1000 + 7)
        since = trace.events[third].us
        b = compare(trace, log, plan, APP, seen(trace, lambda i, p: max(0, 50_000 - (p.us - since) // 2) if i >= third else 0))
        self.assertEqual((b.why, b.differ(0), b.latest_ms), ([], (2, 1), 50.0))
        self.assertEqual(sum(b.seconds[s][1][0] for s in b.seconds), b.counted)

    def test_a_datagram_that_never_left(self):
        plan, log, trace = played("voice-20")
        ups = [i for i, p in enumerate(trace.events) if not p.down][1:-1]
        b = compare(trace, log, plan, APP, seen(trace, lost=ups[100:140]))
        self.assertEqual((b.why, b.counted - b.left), ([f"40 of {b.counted} datagrams counted never left"], 40))
        self.assertEqual(put(b)["sent_most"], b.differ(0)[1])
        self.assertGreater(b.differ(0)[1], 20)

    def test_a_datagram_the_engine_did_not_count(self):
        plan, log, trace = played("voice-20")
        at = [i for i, p in enumerate(trace.events) if not p.down][50]
        without = Trace(trace.wall_start, 0, trace.events[:at] + trace.events[at + 1 :])
        with self.assertRaisesRegex(BesideError, "did not count"):
            compare(without, log, plan, APP, seen(trace))
        # Sent and not counted, as one that found its socket full, and so not in the capture either: the two agree.
        self.assertEqual(compare(without, log, plan, APP, seen(without)).why, [])

    def test_what_came_and_was_not_counted(self):
        plan, log, trace = played("voice-20")
        at = [i for i, p in enumerate(trace.events) if p.down][50]
        without = Trace(trace.wall_start, 0, trace.events[:at] + trace.events[at + 1 :])
        b = compare(without, log, plan, APP, seen(trace))
        self.assertEqual((b.why, b.differ(1)), ([f"{b.total(1, 1)} datagrams came, {b.total(1, 1) - 1} counted"], (1, 1)))

    def test_a_connection_is_compared_by_its_bytes(self):
        plan, log, trace = played("upload")
        # The engine sends the bytes on in packets of its own: twice as many, half as long.
        halves = []
        for p in trace.events:
            parts = (p.payload // 2, p.payload - p.payload // 2) if p.protocol == TCP else (p.payload,)
            halves += [dataclasses.replace(p, payload=n) for n in parts]
        cut = Trace(trace.wall_start, 0, halves)
        b = compare(trace, log, plan, APP, seen(cut))
        self.assertEqual((b.why, b.differ(2), b.stream_packets[0][1]), ([], (0, 0), 2 * b.stream_packets[0][0]))
        ups = [i for i, p in enumerate(cut.events) if p.protocol == TCP and not p.down]
        for more, fits in ((ups[: len(ups) // 200], True), (ups[: len(ups) // 50], False)):
            again = Trace(cut.wall_start, 0, sorted(cut.events + [cut.events[i] for i in more], key=lambda p: p.us))
            self.assertEqual(not compare(trace, log, plan, APP, seen(again)).why, fits)
        # The other way round: what the phone sent again to an app, or an app into the tunnel, is counted at each crossing and never leaves so.
        for less, fits in ((ups[7:8], True), (ups[: len(ups) // 200], True), (ups[: len(ups) // 50], False)):
            why = compare(trace, log, plan, APP, seen(cut, lost=less)).why
            self.assertEqual(not why, fits)
        self.assertIn("bytes sent on connections", why[0])

    def test_the_tunnels_messages(self):
        self.assertEqual([padded(n) for n in (29, 32, 33, 1405, 1408, 1409, 1420, 1500)], [32, 32, 48, 1408, 1408, 1420, 1420, 1500])
        plan, log, trace = played("acks-tcp")
        b = compare(trace, log, plan, APP, seen(trace, tunnel=True), True)
        # A bare acknowledgement is a packet there.
        self.assertGreater(b.total(0, 0), 100)
        acks = [i for i, p in enumerate(trace.events) if not p.down and not p.payload]
        b = compare(trace, log, plan, APP, seen(trace, lost=acks[5:8], tunnel=True), True)
        self.assertIn("3 of", b.why[0])

    def test_not_found(self):
        plan, log, trace = played("voice-20")
        far = Trace(trace.wall_start, 0, [dataclasses.replace(p, wall=p.wall + 60_000) for p in seen(trace).events])
        first = next(i for i, p in enumerate(trace.events) if not p.down)
        for engine, captured in ((trace, far), (trace, seen(trace, lost=[first])), (Trace(trace.wall_start, 0, trace.events[first + 1 :]), seen(trace))):
            with self.assertRaises(BesideError):
                compare(engine, log, plan, APP, captured)
        with self.assertRaises(BesideError):
            compare(trace, log, plan, APP + 1, seen(trace))

    def test_two_sessions_in_one_capture(self):
        one, two = played("voice-20"), played("game-sync-30")
        later = [dataclasses.replace(p, us=p.us + 25_000_000, wall=p.wall + 25_000) for p in two[2].events]
        second = Trace(two[2].wall_start + 25_000, 0, [dataclasses.replace(p, us=p.us - 25_000_000) for p in later])
        both = Trace(one[2].wall_start, 0, one[2].events + later)
        for (plan, log, _), trace in ((one, one[2]), (two, second)):
            b = compare(trace, log, plan, APP, seen(both))
            self.assertEqual((b.why, [b.differ(c) for c in range(4)]), ([], [(0, 0)] * 4))


class Tunnelled(unittest.TestCase):
    def test_the_messages_inside(self):
        phone, host = "10.0.2.15", "10.0.2.2"

        def message(kind, inside, up=True):
            ends, ports = ((phone, host), (40000, 18854)) if up else ((host, phone), (18854, 40000))
            frame = ethernet(*ends, UDP, ports, 32 + inside)
            return frame[:42] + bytes([kind, 0, 0, 0]) + frame[46:]

        frames = [message(1, 116), message(4, 0), message(4, 48), message(4, 1420, False), ethernet(phone, host, UDP, (40000, 18851), 80),
                  ethernet(phone, host, TCP, (40000, 18854), 80), message(4, 64)[:42]]
        trace = capture.tunnelled(pcap(*((1000 * i, f) for i, f in enumerate(frames))), 18854, 7)
        self.assertEqual([(p.us, p.down, p.payload, p.wire, p.uid) for p in trace.events], [(0, False, 48, 48, 7), (1000, True, 1420, 1420, 7)])
        with self.assertRaises(tracefile.TraceError):
            capture.tunnelled(pcap((0, message(4, 0))), 18854, 7)


class Commands(unittest.TestCase):
    def said(self, *args):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = shapes.main([str(a) for a in args])
        return code, out.getvalue().splitlines(), err.getvalue()

    def test_room_holds_every_class(self):
        for name in plans.MAKERS:
            plan, _, trace = played(name, seconds=60)
            text = plan.text()
            # Beyond the least: what the plan alone makes, and the plan and the log besides.
            needed = len(trace.events) + 3 * len(text) // 1400
            shapes_room = shapes.room(plan, text)
            self.assertGreaterEqual(shapes_room, max(needed, shapes.LEAST_ROOM), name)
            long = plans.make(name, 2, 900)
            self.assertLessEqual(shapes.room(long, long.text()), shapes.MOST_ROOM, name)
        plan = plans.make("acks-tcp", 2, 600)
        self.assertGreater(shapes.room(plan, plan.text()), 600 * 200 * 2 + 600 * 100)
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, "x.plan")
            with open(path, "w", encoding="ascii") as f:
                f.write(plans.make("acks-tcp", 2, 1800).text())
            code, _, err = self.said("room", path)
            self.assertEqual((code, "a shorter session" in err), (1, True))

    def test_head(self):
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, "x.bin")
            tracefile.write(path, Trace(1, 2, [Packet(0, 1, 1, 7, False, 1, 29)], dropped=3))
            self.assertEqual(self.said("head", path)[:2], (0, ["1\t3"]))
            with open(path, "r+b") as f:
                f.truncate(50)
            self.assertEqual(self.said("head", path)[0], 1)

    def test_beside(self):
        # A capture of a session of datagrams, made frame by frame.
        plan, log, trace = played("game-sync-30")
        ends = {False: ("10.0.2.15", "10.0.2.2", (40000, 18851)), True: ("10.0.2.2", "10.0.2.15", (18851, 40000))}
        frames = [((trace.wall_start * 1000) + p.us, ethernet(ends[p.down][0], ends[p.down][1], UDP, ends[p.down][2], p.payload)) for p in trace.events]
        lines = ["shapes-log\t1", f"session\t{plan.session}", f"plan\t{plan.sha256()}", "family\tshell"]
        lines += [f"clock\t{us}\t{us}" for us in (0, 1)] + ["w\t0\t0\t1\t0"] * 2 + [f"m\t{us}\t{size}" for us, size in log.marks] + [f"s\t{us}\t{i}" for us, i in log.sent]
        with tempfile.TemporaryDirectory() as folder:
            for name in ("one", "none"):
                os.mkdir(os.path.join(folder, name))
                with open(os.path.join(folder, name, "session.plan"), "w", encoding="ascii") as f:
                    f.write(plan.text())
            with open(os.path.join(folder, "one", "app.log"), "w", encoding="ascii") as f:
                f.write("\n".join(lines + [f"end\t{len(lines)}"]) + "\n")
            tracefile.write(os.path.join(folder, "one", "engine-0.bin"), trace)
            with open(os.path.join(folder, "all.pcap"), "wb") as f:
                f.write(pcap(*frames))
            code, out, _ = self.said("beside", os.path.join(folder, "one"), os.path.join(folder, "none"), "--capture", os.path.join(folder, "all.pcap"), "--uid", APP)
            rows = [dict(zip(beside.COLUMNS, line.split("\t"))) for line in out]
            self.assertEqual((code, len(rows), rows[1]["in_all"], rows[1]["sent_counted"], rows[1]["sent_left"]), (0, 3, "same", "362", "362"))
            self.assertTrue(rows[2]["in_all"].startswith("cannot be compared"))
            with open(os.path.join(folder, "one", "seconds.tsv"), encoding="ascii") as f:
                self.assertEqual(len(f.readlines()), 15)

            # Its last word goes into the label, and where it voids the session, into the ledger.
            one, everything = os.path.join(folder, "one"), os.path.join(folder, "all.pcap")
            self.assertEqual(self.said("label", one, "--trace", os.path.join(one, "engine-0.bin"), "--uid", APP)[0], 0)
            self.assertIsNone(scoring.load_label(one)["beside"])
            self.said("beside", one, "--capture", everything, "--uid", APP)
            self.assertEqual(scoring.load_label(one)["beside"], "same")
            with open(everything, "wb") as f:
                twice = next(i for i, p in enumerate(trace.events) if p.down and i > 100)
                f.write(pcap(*frames[:twice], frames[twice], *frames[twice:]))  # one more came than was counted
            self.said("beside", one, "--capture", everything, "--uid", APP)
            self.assertIn("datagrams came", scoring.load_label(one)["beside"])
            self.assertIn("void: the engine's count is not the capture's", scoring.ledger([one])[-1][-1])

            # Of a held-out one nothing but that word is told: the same session, but for its pool and so its marks.
            held = os.path.join(folder, "held")
            os.mkdir(held)
            old = applog.mark_sizes(plan.sha256())
            plan.made["pool"] = "heldout"
            new = dict(zip(old, applog.mark_sizes(plan.sha256())))
            lines[2] = f"plan\t{plan.sha256()}"
            lines = [f"m\t{line.split(chr(9))[1]}\t{new[int(line.split(chr(9))[2])]}" if line.startswith("m\t") else line for line in lines]
            ends_ = (next(i for i, p in enumerate(trace.events) if p.payload == old[0]), max(i for i, p in enumerate(trace.events) if p.payload == old[1]))
            marked = [dataclasses.replace(p, payload=new[p.payload], wire=new[p.payload] + 28) if i in ends_ else p for i, p in enumerate(trace.events)]
            for name, text in (("session.plan", plan.text()), ("app.log", "\n".join(lines + [f"end\t{len(lines)}"]) + "\n")):
                with open(os.path.join(held, name), "w", encoding="ascii") as f:
                    f.write(text)
            tracefile.write(os.path.join(held, "engine-0.bin"), Trace(trace.wall_start, trace.boot_us, marked))
            with open(everything, "wb") as f:
                f.write(pcap(*((trace.wall_start * 1000 + p.us, ethernet(ends[p.down][0], ends[p.down][1], UDP, ends[p.down][2], p.payload)) for p in marked)))
            row = dict(zip(beside.COLUMNS, self.said("beside", held, "--capture", everything, "--uid", APP)[1][1].split("\t")))
            self.assertEqual({v for k, v in row.items() if k not in ("session", "class", "in_all")}, {"-"})
            self.assertEqual(row["in_all"], "same")
            self.assertFalse(os.path.exists(os.path.join(held, "seconds.tsv")))


if __name__ == "__main__":
    unittest.main()
