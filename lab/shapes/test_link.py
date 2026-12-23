# SPDX-License-Identifier: Apache-2.0
"""The proposed levels of a worse link (link.py): that each reaches the classes it is for within a session, and its commands."""
import contextlib
import io
import os
import tempfile
import unittest

import classes
import link
import plans


class Levels(unittest.TestCase):
    def test_each_level_reaches_its_classes(self):
        for level, (kind, names, why) in link.LEVELS.items():
            self.assertTrue(why and set(names) <= set(classes.CLASSES), level)
            for name in names:
                plan = plans.make(name, 1, 300)
                if kind == "loss":
                    self.assertIsNone(link.fills(level, plan))
                    self.assertTrue(any(s.channel != "u" for s in plan.sends), name)
                    continue
                least, most = link.fills(level, plan)
                # Full well within a session of five minutes, and within a stall.
                self.assertLess(most, link.STALL_S if level == "stall" else 200, (level, name))
                self.assertLess(least, most)

    def test_the_uplink_is_a_share_of_the_class(self):
        plan = plans.make("game-input-125", 1, 60)
        bits, each = link.offered(plan)
        self.assertEqual((round(each), 125 * 8 * (42 + 24) < bits < 125 * 8 * (42 + 80)), (125, True))
        self.assertEqual(link.rate("uplink-500", plan, False), round(bits / 2))
        # In the tunnel a datagram is longer: its message's header and tag, and padding.
        self.assertGreater(link.offered(plan, True)[0], bits + 125 * 8 * 32)
        # The answers of a download's receiver are its only datagrams: a hundred a second.
        self.assertEqual(link.offered(plans.make("acks-quic", 1, 60)), (100 * 8 * (35 + 42), 100))
        with self.assertRaises(plans.PlanError):
            link.rate("uplink-500", plans.make("upload", 1, 60), False)

    def test_what_uplink_500_does_to_the_least_rate(self):
        # What its reason says.
        per_s = lambda name, share: link.offered(plans.make(name, 1, 60))[1] * share
        self.assertLess(per_s("voice-60", 0.5), classes.MIN_PER_S)
        self.assertGreater(per_s("voice-20", 0.5), 2 * classes.MIN_PER_S)
        for name in link.DIRECT:
            self.assertEqual(per_s(name, 0.8) > classes.MIN_PER_S, name != "sensor-8", name)

    def test_times(self):
        self.assertEqual(link.times("uplink-800", 300), [("lift", 294)])
        self.assertEqual(link.times("stall", 300), [("stop", 45), ("go", 55), ("stop", 105), ("go", 115), ("stop", 165), ("go", 175), ("stop", 225), ("go", 235), ("lift", 294)])
        # A stall that would not end before the limit is lifted does not begin.
        self.assertEqual(link.times("stall", 61), [("lift", 55)])
        self.assertEqual(link.times("stall", 62), [("stop", 45), ("go", 55), ("lift", 56)])
        self.assertEqual(link.times("loss-10", 3), [("lift", 0)])


class Commands(unittest.TestCase):
    def said(self, *args):
        out = io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(io.StringIO()):
            code = link.main([str(a) for a in args])
        return code, out.getvalue().splitlines()

    def test_commands(self):
        plan = plans.make("voice-20", 1, 20)
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, "x.plan")
            with open(path, "w", encoding="ascii") as f:
                f.write(plan.text())
            code, on = self.said("on", "uplink-500", path, "eth0", 18850)
            rate = link.rate("uplink-500", plan, False)
            self.assertEqual((code, on), (0, [
                "tc qdisc replace dev eth0 root handle 1: htb",
                f"tc class add dev eth0 parent 1: classid 1:10 htb rate {rate}bit burst 1600b cburst 1600b",
                "tc qdisc add dev eth0 parent 1:10 handle 10: pfifo limit 4000",
                "tc filter add dev eth0 parent 1: protocol ip prio 1 u32 match ip protocol 17 0xff match ip dport 18851 0xffff flowid 1:10"]))
            self.assertIn(f"rate {link.STALL_BPS}bit", self.said("stop", "stall", path, "eth0", 18850)[1][0])
            self.assertIn("rate 1000000000bit", self.said("go", "stall", path, "eth0", 18850)[1][0])
            self.assertIn(f"class change dev eth0 parent 1: classid 1:10 htb rate {rate}bit", self.said("go", "uplink-500", path, "eth0", 18850)[1][0])
            self.assertIn("rate 1000000000bit", self.said("lift", "uplink-500", "eth0")[1][0])
            # The tunnel's own port, and more for each datagram.
            tunnel = self.said("on", "uplink-500", path, "eth0", 18854, "--wireguard")[1]
            self.assertEqual((sum("dport 18854 " in line for line in tunnel), sum("dport" in line for line in tunnel)), (1, 1))
            loss = self.said("on", "loss-10", path, "eth0", 18850)[1]
            self.assertIn("netem limit 4000 delay 40ms loss 1%", loss[2])
            self.assertEqual([line.split("--sport ")[1] for line in loss if "iptables -I" in line],
                             [f"{p} -m statistic --mode random --probability 0.01 -j DROP" for p in (18852, 18853)])
            self.assertEqual(sum("match ip protocol 6 0xff match ip dport" in line for line in loss), 2)
            # What was put there is what is taken away.
            off = self.said("off", "loss-10", "eth0", 18850)[1]
            self.assertEqual(off, ["tc qdisc del dev eth0 root"] + [line.replace("-I", "-D") for line in loss if line.startswith("iptables")])
            self.assertEqual(self.said("off", "stall", "eth0", 18850)[1], ["tc qdisc del dev eth0 root"])
            self.assertEqual(self.said("on", "stall", os.path.join(folder, "none"), "eth0", 18850)[0], 1)
        self.assertEqual(self.said("times", "stall", 70)[1], ["stop 45", "go 55", "lift 64"])
        self.assertEqual(self.said("classes", "loss-10")[1], list(link.ADAPT))
        self.assertEqual([self.said("classes", "uplink-500", *more)[1] for more in ((), ("--wireguard",))], [list(link.DIRECT), list(link.TUNNEL)])
        self.assertEqual(len(self.said("levels")[1]), 1 + len(link.LEVELS))


if __name__ == "__main__":
    unittest.main()
