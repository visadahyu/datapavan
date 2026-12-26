# SPDX-License-Identifier: Apache-2.0
"""P, K and L (kept.py) at each edge of each constant."""
import unittest

import kept
import rules
from counters import Second
from kept import KeptUp
from tracefile import Packet

APP, WALL = 10001, 1_000_000_000_000


def window(*seconds):
    """A Second for each (packets, small ones, bytes)."""
    return [Second(up, 0, small, size) for up, small, size in seconds]


class Each(unittest.TestCase):
    def rule(self, **more):
        return KeptUp(**{"window_s": 10, "least_mean": None, "most_kbit": None, "in_ten_s": 0, **more})

    def test_the_rate(self):
        self.assertTrue(self.rule(min_per_s=5).holds(window(*[(5, 5, 500)] * 10)))
        self.assertFalse(self.rule(min_per_s=5).holds(window(*[(5, 5, 500)] * 9, (4, 4, 400))))
        self.assertFalse(self.rule(min_per_s=1).holds(window(*[(0, 0, 0)] * 10)))

    def test_seconds_with_two_packets(self):
        rule = self.rule(min_per_s=1, in_ten_s=8)
        self.assertTrue(rule.holds(window(*[(2, 2, 200)] * 8, *[(0, 0, 0)] * 2)))
        self.assertFalse(rule.holds(window(*[(2, 2, 200)] * 7, *[(0, 0, 0)] * 3)))
        # A second with one packet is none of them.
        self.assertFalse(rule.holds(window(*[(2, 2, 200)] * 7, *[(1, 1, 100)] * 3)))
        # Of thirty, twenty-four.
        self.assertEqual([KeptUp(min_per_s=1, least_mean=None).holds(window(*[(9, 9, 900)] * n, *[(0, 0, 0)] * (30 - n))) for n in (23, 24)], [False, True])

    def test_the_small_share_and_size(self):
        self.assertTrue(self.rule().holds(window(*[(8, 6, 800)] * 10)))
        self.assertFalse(self.rule().holds(window(*[(8, 6, 800)] * 9, (8, 5, 800))))

    def test_the_least_mean(self):
        rule = self.rule(least_mean=50)
        self.assertTrue(rule.holds(window(*[(10, 10, 500)] * 10)))
        self.assertFalse(rule.holds(window(*[(10, 10, 500)] * 9, (10, 10, 499))))

    def test_the_most_bits(self):
        rule = self.rule(most_kbit=128)
        self.assertTrue(rule.holds(window(*[(50, 50, 16_000)] * 10)))
        self.assertFalse(rule.holds(window(*[(50, 50, 16_000)] * 9, (50, 50, 16_001))))

    def test_constants_out_of_range(self):
        for bad in (dict(window_s=61), dict(min_per_s=0), dict(in_ten_s=11), dict(in_ten_s=-1), dict(small_share_pm=500), dict(least_mean=0), dict(most_kbit=0), dict(hold_s=-1)):
            with self.assertRaises(ValueError, msg=bad):
                KeptUp(**bad)
        self.assertEqual({k: v["source"] for k, v in rules.as_json(kept.K).items()}, KeptUp.SOURCE)


class Named(unittest.TestCase):
    """The three as they are registered, on whole traces."""

    def said(self, step_ms, size, seconds=60, pause=None):
        events = [Packet(round(i * step_ms * 1000), WALL + int(i * step_ms), 1, APP, False, size, size + 28) for i in range(int(seconds * 1000 / step_ms))
                  if pause is None or not pause[0] <= i * step_ms / 1000 % pause[2] < pause[1]]
        return "".join(name for name, rule in (("P", kept.P), ("K", kept.K), ("L", kept.L)) if rule.said(events))

    def test_what_each_states(self):
        self.assertEqual(self.said(20, 110), "PKL")
        self.assertEqual(self.said(20, 35), "PL")  # a download's acknowledgements
        self.assertEqual(self.said(120, 550), "KL")  # long frames: too few a second and too large to be even and small
        self.assertEqual(self.said(250, 100), "L")
        self.assertEqual(self.said(400, 100), "")
        self.assertEqual(self.said(20, 701), "")
        self.assertEqual(self.said(5, 200), "PL")  # 320 kbit/s
        self.assertEqual(self.said(20, 110, pause=(0, 1, 6)), "KL")  # a second of silence in six
        self.assertEqual(self.said(20, 110, pause=(0, 5, 15)), "")

    def test_the_product_s_words(self):
        p = kept.P
        self.assertEqual((p.window_s, p.small_max, p.small_share_pm, p.spread, p.spread_pm, p.min_per_s, p.hold_s), (30, 300, 750, rules.DEVIATION, 250, 10, 0))


if __name__ == "__main__":
    unittest.main()
