#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The chain from the sender to the score table, on a loopback of its own (lab/shapes-app/test.sh starts it in a network
namespace): the app's session code on the JVM, the peer, a capture of the loopback, then the capture's packets beside
the app's log, the labels made from it, and the table. It tests the tools: a loopback is no phone's network.

    chain.py CLASSES     (the compiled sender)
"""
import os
import socket
import statistics
import struct
import subprocess
import sys
import tempfile
import threading
import time

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "shapes"))
import applog  # noqa: E402
import capture  # noqa: E402
import peer as peers  # noqa: E402
import plans  # noqa: E402
import rules  # noqa: E402
import scoring  # noqa: E402
import situations  # noqa: E402
import tracefile  # noqa: E402

UID = 10001
SECONDS = 9
# A window of 4 s, so that sessions of a few seconds hold one: the rule's own window is the product's, not tried here.
RULE = rules.R1(window_s=4, spread_pm=350)
OUTGOING = 4  # PACKET_OUTGOING: the loopback shows each packet twice, going and coming


class Capture(threading.Thread):
    """Everything on the loopback, as a pcap file's bytes."""

    def __init__(self):
        super().__init__()
        self.socket = socket.socket(socket.AF_PACKET, socket.SOCK_RAW, socket.htons(3))
        self.socket.bind(("lo", 0))
        self.socket.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 1 << 24)
        self.socket.settimeout(0.2)
        self.parts = [struct.pack("<IHHiIII", 0xA1B2C3D4, 2, 4, 0, 0, 65535, 1)]
        self.over = False

    def run(self):
        while not self.over:
            try:
                frame, address = self.socket.recvfrom(65535)
            except TimeoutError:
                continue
            if address[2] == OUTGOING:
                now = time.time_ns() // 1000
                self.parts.append(struct.pack("<4I", now // 1_000_000, now % 1_000_000, len(frame), len(frame)) + frame)
        self.socket.close()

    def stop(self):
        self.over = True
        self.join()
        return b"".join(self.parts)


def play(folder, classes, plan):
    """One session: (the app's line, the plan, its log, its trace)."""
    with open(os.path.join(folder, "plans", plan.session + ".plan"), "w", encoding="ascii") as f:
        f.write(plan.text())
    recording = Capture()
    recording.start()
    said = []
    peer = peers.Peer(os.path.join(folder, "plans"), os.path.join(folder, "out"), say=lambda words: words.startswith("session goes") or said.append(words))
    running = threading.Thread(target=peer.run, args=(1,))
    running.start()
    try:
        done = subprocess.run(["java", "-cp", classes, "org.visadahyu.lab.shapesapp.ShapesLabHost", f"127.0.0.1:{peer.port}", plan.session],
                              capture_output=True, text=True, timeout=60)
    finally:
        peer.stopping.set()
        running.join()
        blob = recording.stop()
    assert done.returncode == 0, (done.stdout, done.stderr, said)
    assert said == [f"session begun: {plan.session}", f"session whole: {plan.session}"], said
    with open(os.path.join(folder, "out", plan.session, "app.log"), encoding="ascii") as f:
        log = applog.parse(f.read())
    with open(os.path.join(folder, "out", plan.session, "session.plan"), encoding="ascii") as f:
        assert plans.parse(f.read()) == plan
    return done.stdout.strip(), log, capture.trace(blob, peer.port, UID)


def play_together(folder, classes, cell):
    """The apps of a situation at once, each on its own peer: (each app's log, the clocks' distance at the start in ms)."""
    for a in cell.apps:
        with open(os.path.join(folder, "plans", a.plan.session + ".plan"), "w", encoding="ascii") as f:
            f.write(a.plan.text())
    together, said = peers.Together(), []
    both = [peers.Peer(os.path.join(folder, "plans"), os.path.join(folder, "out"), say=said.append, together=together, port=port) for port in (18850, 18855)[: len(cell.apps)]]
    running = [threading.Thread(target=p.run, args=(1,)) for p in both]
    for r in running:
        r.start()
    try:
        apps = []
        for a, p in zip(cell.apps, both):
            apps.append(subprocess.Popen(["java", "-cp", classes, "org.visadahyu.lab.shapesapp.ShapesLabHost", f"127.0.0.1:{p.port}", a.plan.session, *(["records"] if a.plan.records else [])]))
            time.sleep(1)  # as Android starts them, one after the other
        assert [app.wait(60) for app in apps] == [0] * len(apps), said
    finally:
        for p in both:
            p.stopping.set()
        for r in running:
            r.join()
    logs = []
    for a in cell.apps:
        with open(os.path.join(folder, "out", a.plan.session, "app.log"), encoding="ascii") as f:
            logs.append(applog.parse(f.read()))
        applog.check(logs[-1], a.plan)
    walls = [log.clocks[0][0] for log in logs]
    return logs, max(walls) - min(walls)


def situations_chain(folder, classes):
    """Short copies of three situations: a gap in the recording; two apps, one silenced; and a recorder that sends nothing."""
    situations.QUIET, situations.SHORT = 2, 6
    for number in (12, 10, 7):
        cell = situations.make(situations.name(number, "34", 1))
        logs, apart = play_together(folder, classes, cell)
        assert apart < 100, apart
        for a, log in zip(cell.apps, logs):
            assert [(round(r.begun / 1e6, 1), round(r.closed / 1e6, 1)) for r in log.recordings] == [(at / 1e6, (at + lasts) / 1e6) for at, lasts in a.plan.records], log.recordings
            assert not log.late and not log.failed and len(log.sent) == sum(1 for s in a.plan.sends if s.side == plans.APP)
        print(f"situation {number}: {len(logs)} apps began within {apart} ms of each other; recorded as planned")
        if number == 12:
            # The same plan without its recording: the same sends, at the same moments but for the computer's own unevenness.
            bare = plans.Plan(cell.session + ".bare", *[getattr(cell.apps[0].plan, k) for k in ("name", "seconds", "sends", "replies", "detail", "made")])
            _, log, _ = play(folder, classes, bare)
            assert [i for _, i in log.sent] == [i for _, i in logs[0].sent] and not log.recordings
            assert statistics.median(abs(x - y) for (x, _), (y, _) in zip(log.sent, logs[0].sent)) < 5_000


def main(classes):
    sessions = []
    cases = [("voice-20", None), ("voice-60-dtx", None), ("voice-20", "s"), ("voice-40", "t"), ("game-sync-30", None), ("telemetry", None),
             ("videocall", None), ("acks-quic", None), ("acks-tcp", None)]
    with tempfile.TemporaryDirectory() as folder:
        os.makedirs(os.path.join(folder, "plans"))
        for n, (name, over) in enumerate(cases):
            plan = plans.make(name, 7, SECONDS, f"{n}-{name}", over)
            line, log, trace = play(folder, classes, plan)
            applog.check(log, plan)
            fit = applog.match(log, plan, trace, UID)
            print(f"{plan.session}{' over ' + plan.detail['over'] if over else ''}: {line}; {fit.datagrams} datagrams matched, counted within {fit.lag_us / 1000:.1f} ms")
            assert not (fit.problems or fit.uncounted or log.late or log.failed), (fit.problems, fit.uncounted, len(log.late), len(log.failed))
            assert applog.shortfalls(log, plan, fit) == [], applog.shortfalls(log, plan, fit)
            # The peer's side came whole: what the app received is what the plan has the peer send.
            for channel, (count, size) in log.received.items():
                wanted = [s.size for s in plan.sends if s.side == plans.PEER and s.channel == channel]
                assert size == sum(wanted) and (channel != "u" or count == len(wanted)), (channel, count, size, len(wanted), sum(wanted))
            # Through the trace's own file, as a recorded session goes.
            trace = tracefile.decode([tracefile.encode(trace)])
            label = applog.label(log, plan, fit, UID, [])
            scoring.check_label(label)
            sessions.append(scoring.Session(label, trace))
        situations_chain(folder, classes)
    rows, voids = scoring.table(sessions, RULE, rules.R0())
    assert not voids, voids
    got = {}
    for row in rows:
        cells = dict(zip(scoring.COLUMNS, scoring.cells(row)))
        got[(cells["class"], cells["condition"])] = (cells["statements"], cells["false"], cells["missed"])
    # What the rule says of these sessions follows from the plans, whose pacing is even: one statement where the sends are small
    # and quick, none elsewhere, and the QUIC acknowledgements' false one.
    for (name, condition), (statements, false, missed) in got.items():
        wanted = {"telemetry": ("0", "0"), "videocall": ("0", "0"), "acks-tcp": ("0", "0"), "acks-quic": ("1", "1")}.get(name, ("1", "0"))
        if name != "voice-60-dtx":  # its silences fall where the conversation has them
            assert (statements, false, missed) == (*wanted, "0"), (name, condition, statements, false, missed)
    assert len(got) == len(cases), got
    print(f"the chain's test passed: {len(cases)} sessions, from the sender to the table")


if __name__ == "__main__":
    main(sys.argv[1])
