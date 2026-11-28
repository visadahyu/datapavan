# SPDX-License-Identifier: Apache-2.0
"""A test of verify_lab.py's analysis on a synthetic emulator run: the burst lab's schedule, the relay pair and the
ticker as an ideal engine would trace them, then the same with a byte lost, which must fail."""
import contextlib
import io
import json
import os
import shutil
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import burstlab  # noqa: E402
import bursttrace  # noqa: E402
import verify_lab  # noqa: E402

UID = 10123
WALL = 1_764_300_000_000
PORTS = {"bursts": 4001, "relay-in": 4002, "relay-out": 4003, "tick-down": 4004, "tick-up": 4005}
NAMES = {"bursts": "bursts.burstlab-a.home.arpa", "relay-in": "in.burstlab-a.home.arpa",
         "relay-out": "out.burstlab-b.home.arpa", "tick-down": "tick.burstlab-a.home.arpa",
         "tick-up": "tock.burstlab-b.home.arpa"}


def synthetic(folder, lose_a_byte=False):
    events, lab, flow_bytes = [], [], {}

    def add(t, flow, down, size):
        events.append((t, flow, UID, down, False, size))
        b = flow_bytes.setdefault(flow, [0, 0])
        b[1 if down else 0] += size
    t = 1000
    for gap, size in burstlab.SCHEDULE:
        for i in range(burstlab.SENDS):
            add(t + 2, 1, True, size)  # a 2 ms down lag
            lab.append(f"send bursts {size} {WALL + t}")
            t += gap if i < burstlab.SENDS - 1 else 0
        t += burstlab.GROUP_GAP_MS
    for i in range(burstlab.RELAY_COUNT):
        t = 10_000 + i * burstlab.RELAY_EVERY
        add(t, 2, True, 1448)
        add(t + 1, 2, True, 2648)
        add(t + 21, 3, False, 4096)
    for i in range(500):
        add(30_000 + i * 20, 4, True, burstlab.TICK)
        add(30_007 + i * 20, 5, False, burstlab.TICK)
    events.sort()
    with open(os.path.join(folder, "trace-00000.bin"), "wb") as f:
        f.write(bursttrace.encode(events, wall_start=WALL, boot_start=500, still_on=True))
    with open(os.path.join(folder, "log-0.jsonl"), "w", encoding="utf-8") as f:
        for flow, port in zip(range(1, 6), PORTS):
            up, down = flow_bytes[flow]
            f.write(json.dumps({"kind": "segment", "flow": flow, "uid": UID, "start": WALL + 900, "end": WALL + 45_000,
                                "up": up, "down": down - (1 if lose_a_byte and flow == 2 else 0), "protocol": 6,
                                "namedBy": 0, "name": NAMES[port], "address": "10.0.2.2", "asn": 0,
                                "port": PORTS[port], "via": 0, "blocked": False}) + "\n")
    with open(os.path.join(folder, "events.log"), "w", encoding="utf-8") as f:
        f.write("\n".join(lab) + "\n")


class Analysis(unittest.TestCase):
    def args(self, folder):
        return ["--traces", folder, "--logs", folder, "--events", os.path.join(folder, "events.log"), "--uid", str(UID),
                "--ports", ",".join(f"{k}={v}" for k, v in PORTS.items()), "--stop-uptime-ms", str(500 + 50_000)]

    def test_ideal_run_passes(self):
        folder = tempfile.mkdtemp()
        try:
            synthetic(folder)
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                self.assertEqual(verify_lab.main(self.args(folder)), 0)
            self.assertIn("median lag 20.0 ms", out.getvalue())
            self.assertIn("22, 14, 6", out.getvalue())
            self.assertIn("median 2.0 ms", out.getvalue())
            self.assertIn("of at least 4 KiB under g = 20, 50 ms: 9, 6", out.getvalue())
            self.assertIn("first 5 datagrams up were stamped [0, 0, 0, 0, 0] ms", out.getvalue())
        finally:
            shutil.rmtree(folder)

    def test_no_flow_inside_the_trace_fails(self):
        # The review's minor 19: the byte check must not pass on no flow at all.
        folder = tempfile.mkdtemp()
        try:
            synthetic(folder)
            args = self.args(folder)
            args[args.index("--stop-uptime-ms") + 1] = str(500 + 40_000)
            err = io.StringIO()
            with contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(err):
                with self.assertRaises(SystemExit):
                    verify_lab.main(args)
            self.assertIn("would check nothing", err.getvalue())
        finally:
            shutil.rmtree(folder)

    def test_a_lost_byte_fails(self):
        folder = tempfile.mkdtemp()
        try:
            synthetic(folder, lose_a_byte=True)
            with contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
                with self.assertRaises(SystemExit):
                    verify_lab.main(self.args(folder))
        finally:
            shutil.rmtree(folder)


if __name__ == "__main__":
    unittest.main()
