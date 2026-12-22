#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The chain from the sender to the score table, on a loopback of its own (lab/shapes-app/test.sh starts it in a network
namespace): the app's session code on the JVM, the peer, a capture of the loopback, then the capture's packets beside
the app's log, the labels made from it, and the table. It tests the tools: a loopback is no phone's network.

    chain.py CLASSES     (the compiled sender)
"""
import os
import socket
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
    peer = peers.Peer(os.path.join(folder, "plans"), os.path.join(folder, "out"), say=said.append)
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
