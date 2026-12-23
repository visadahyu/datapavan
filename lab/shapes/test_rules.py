# SPDX-License-Identifier: Apache-2.0
"""R0 and R1 (rules.py) at each edge of each constant."""
import unittest

import rules
from counters import Run, Second
from rules import R0, R1

APP = 10001


def seconds(ups, small=None, size=100):
    """One Second for each of `ups` packets sent, all small unless `small` says how many are."""
    small = ups if small is None else small
    return [Second(u, 0, s, u * size) for u, s in zip(ups, small)]


def run(ups, at=100, uid=APP, **more):
    """A run whose app sends `ups` packets in the seconds from `at`; a nought leaves its second out."""
    kept = {at + i: s for i, s in enumerate(seconds(ups, **more)) if s.up}
    return Run({uid: kept}, at, at + len(ups) - 1)


class Steady(unittest.TestCase):
    def test_the_rate(self):
        rule = R1(window_s=4, min_per_s=10)
        self.assertTrue(rule.holds(seconds([10, 10, 10, 10])))
        self.assertFalse(rule.holds(seconds([10, 10, 10, 9])))
        self.assertFalse(R1(window_s=4, min_per_s=1).holds(seconds([0, 0, 0, 0])))

    def test_the_small_share(self):
        rule = R1(window_s=2, small_share_pm=900)
        self.assertTrue(rule.holds(seconds([50, 50], [45, 45])))
        self.assertTrue(rule.holds(seconds([50, 50], [50, 40])))
        self.assertFalse(rule.holds(seconds([50, 50], [45, 44])))
        self.assertFalse(rule.holds(seconds([5000, 5000], [4500, 4499])))

    def test_the_spread_is_below_its_bound(self):
        # 15 and 25: mean 20, standard deviation 5, a quarter of it.
        self.assertFalse(R1(window_s=2, spread_pm=250).holds(seconds([15, 25])))
        self.assertTrue(R1(window_s=2, spread_pm=251).holds(seconds([15, 25])))
        self.assertTrue(R1(window_s=2, spread_pm=1).holds(seconds([20, 20])))
        # Worked by hand: 12, 16, 20, 32 have mean 20, variance (64 + 16 + 0 + 144) / 4 = 56, 0.3742 of the mean.
        self.assertFalse(R1(window_s=4, spread_pm=374).holds(seconds([12, 16, 20, 32])))
        self.assertTrue(R1(window_s=4, spread_pm=375).holds(seconds([12, 16, 20, 32])))

    def test_the_seconds_far_from_the_median(self):
        rule = lambda **more: R1(**{"window_s": 5, "spread": rules.MEDIAN, "spread_pm": 100, "off_s": 1, **more})
        # The median is 20, a tenth of it 2: 18 and 22 are near, 17 and 23 far.
        self.assertTrue(rule(off_s=0).holds(seconds([18, 20, 22, 20, 21])))
        self.assertTrue(rule().holds(seconds([17, 20, 22, 20, 21])))
        self.assertTrue(rule().holds(seconds([18, 20, 23, 20, 21])))
        self.assertFalse(rule().holds(seconds([17, 20, 23, 20, 21])))
        self.assertTrue(rule(off_s=2).holds(seconds([17, 20, 23, 20, 21])))
        # Of an even number the median lies between the two in the middle, 20 and 25: 22.5, and a tenth of it 2.25.
        self.assertEqual([rules.far_from_median([20, 20, 25, 25], pm) for pm in (111, 112)], [4, 0])
        # Of an odd number it is the one in the middle, whatever stands beside it.
        self.assertEqual(rules.far_from_median([10, 18, 20, 22, 30], 100), 2)
        self.assertEqual(rules.far_from_median([20], 1), 0)
        # A burst each five seconds: most seconds are quiet and so alike, and that is no steady rhythm.
        self.assertEqual(rules.far_from_median([0, 0, 0, 0, 60], 100), 5)
        self.assertFalse(R1(window_s=5, spread=rules.MEDIAN, spread_pm=400, off_s=4).holds(seconds([0, 0, 60, 0, 0])))
        # One quiet second in five: the deviation is half the mean, and the median does not move.
        self.assertFalse(R1(window_s=5, spread_pm=499).holds(seconds([20, 0, 20, 20, 20])))
        self.assertTrue(rule().holds(seconds([20, 0, 20, 20, 20])))

    def test_what_is_received_plays_no_part(self):
        window = [Second(20, 900, 20, 2000, 900_000)] * 30
        self.assertTrue(R1().holds(window))

    def test_constants_out_of_range(self):
        R1(spread=rules.MEDIAN, off_s=29)
        R1(window_s=60, small_share_pm=1000), R1(window_s=2, small_share_pm=501, hold_s=0, min_per_s=1, small_max=0, spread_pm=1)
        for bad in (dict(window_s=61), dict(window_s=1), dict(small_share_pm=500), dict(small_share_pm=1001), dict(spread_pm=0),
                    dict(min_per_s=0), dict(hold_s=-1), dict(small_max=-1), dict(off_s=1), dict(spread="range"), dict(spread=rules.MEDIAN, off_s=-1),
                    dict(spread=rules.MEDIAN, off_s=30)):
            with self.assertRaises(ValueError):
                R1(**bad)


class Statements(unittest.TestCase):
    RULE = R1(window_s=3, spread_pm=100, min_per_s=10)

    def said(self, ups, rule=None, **more):
        return [(s.first, s.stated, s.end) for s in rules.statements(run(ups, **more), rule or self.RULE)]

    def test_stated_at_a_windows_end_and_no_sooner(self):
        self.assertEqual(self.said([20, 20]), [])
        self.assertEqual(self.said([20, 20, 20]), [(100, 103, 103)])
        self.assertEqual(self.said([20] * 10), [(100, 103, 110)])
        self.assertEqual(self.said([0, 0, 5, 20, 20, 20, 20, 0, 0]), [(103, 106, 107)])

    def test_a_break_ends_it(self):
        # Seconds 100 to 104 hold, 105 is quiet, 106 to 109 hold again: raised anew at 109.
        self.assertEqual(self.said([20] * 5 + [0] + [20] * 4), [(100, 103, 105), (106, 109, 110)])

    def test_the_hold_bridges_failed_windows(self):
        # Windows that end at 106, 107 and 108 fail: three checks. A hold of three bridges them, of two does not.
        ups = [20] * 5 + [0] + [20] * 4
        rule = lambda hold: R1(window_s=3, spread_pm=100, min_per_s=10, hold_s=hold)
        self.assertEqual(self.said(ups, rule(3)), [(100, 103, 110)])
        self.assertEqual(self.said(ups, rule(2)), [(100, 103, 105), (106, 109, 110)])

    def test_a_window_may_begin_before_the_apps_first_packet(self):
        # 0, 30, 30: mean 20, standard deviation 14.1, 0.707 of it.
        self.assertEqual(self.said([0, 30, 30], R1(window_s=3, spread_pm=708)), [(100, 103, 103)])
        self.assertEqual(self.said([0, 30, 30], R1(window_s=3, spread_pm=707)), [])

    def test_runs(self):
        self.assertEqual(rules.runs([1, 2, 3, 5, 6, 9]), [[1, 3], [5, 6], [9, 9]])
        self.assertEqual(rules.runs([]), [])
        # Runs apart by less than the hold are one statement, whose end is the last's.
        self.assertEqual([rules.spans([(0, 2), (5, 6)], 4, hold) for hold in (1, 2)], [[(0, 4, 6), (5, 9, 10)], [(0, 4, 10)]])

    def test_its_packets_and_bytes(self):
        s, = rules.statements(run([20, 20, 20, 21], size=80), self.RULE)
        self.assertEqual((s.packets, s.bytes), (81, 6480))

    def test_apps_apart_and_none_for_no_app(self):
        both = Run({APP: run([20] * 4).apps[APP], 7: run([30] * 4).apps[APP], None: run([40] * 4).apps[APP]}, 100, 103)
        self.assertEqual([(s.uid, s.packets) for s in rules.statements(both, self.RULE)], [(7, 120), (APP, 80)])

    def test_no_window_crosses_the_runs_ends(self):
        # The app's own seconds are too few; the run's first and last second are other apps'.
        apps = {APP: run([20, 20]).apps[APP]}
        self.assertEqual(rules.statements(Run(apps, 90, 200), self.RULE), [])
        self.assertEqual(rules.statements(Run({APP: run([20] * 3).apps[APP]}, 100, 101), self.RULE), [])

    def test_a_clock_set_far_forward_costs_nothing(self):
        far = run([20] * 5)
        far.apps[APP].update({s: Second(20, 0, 20, 2000) for s in range(10**12, 10**12 + 4)})
        far.last = 10**12 + 3
        self.assertEqual([s.stated for s in rules.statements(far, self.RULE)], [103, 10**12 + 3])


class TwoWay(unittest.TestCase):
    EXACT = Second(2, 2, 2, 205, 205)

    def test_each_bound(self):
        rule, window = R0(), [Second(2, 2, 0, 205, 205)] * 4 + [Second(2, 2, 0, 204, 204)]
        self.assertTrue(rule.holds(window))  # 10 packets and 1,024 bytes each way
        for less in (Second(1, 2, 0, 204, 204), Second(2, 1, 0, 204, 204), Second(2, 2, 0, 203, 204), Second(2, 2, 0, 204, 203)):
            self.assertFalse(rule.holds(window[:4] + [less]))

    def test_both_ways_within_a_second(self):
        # The spike's burst, all in one second: the rule of 2026-12-15 takes it, the spike's own does not.
        burst = [Second(30, 30, 0, 4800, 4800)] + [Second()] * 4
        self.assertTrue(R0().holds(burst))
        self.assertFalse(R0(both_s=4).holds(burst))
        four = [self.EXACT] * 4 + [Second(5, 0, 0, 900)]
        self.assertTrue(R0(both_s=4, min_packets=8, min_bytes=800).holds(four))
        self.assertFalse(R0(both_s=5, min_packets=8, min_bytes=800).holds(four))
        R0(window_s=1)
        for bad in (dict(both_s=6), dict(both_s=-1), dict(window_s=0)):
            with self.assertRaises(ValueError):
                R0(**bad)

    def test_a_sessions_whole_windows(self):
        full = Run({APP: {s: self.EXACT for s in range(100, 112)}}, 100, 111)
        judged = lambda a, b, **more: rules.two_way(full, R0(), a, b, **more)
        self.assertEqual(judged(100_000, 110_000), [(100, True), (105, True)])
        self.assertEqual(judged(100_001, 110_999), [(101, True)])  # from the first whole second; the rest not judged
        self.assertEqual(judged(105_000, 115_000), [(105, True), (110, False)])
        self.assertEqual(judged(100_000, 104_999), [])
        self.assertEqual(judged(100_000, 105_000, exclude=(APP,)), [(100, False)])

    def test_one_app_alone_must_hold_it(self):
        halves = Run({APP: {s: Second(4, 0, 0, 900, 0) for s in range(5)}, 7: {s: Second(0, 4, 0, 0, 900) for s in range(5)}}, 0, 4)
        self.assertEqual(rules.two_way(halves, R0(), 0, 5000), [(0, False)])
        nobody = Run({None: {s: self.EXACT for s in range(5)}}, 0, 4)
        self.assertEqual(rules.two_way(nobody, R0(), 0, 5000), [(0, False)])


class Constants(unittest.TestCase):
    def test_every_constant_says_where_it_comes_from(self):
        for kind in (R0, R1):
            told = rules.as_json(kind())
            self.assertEqual(set(told), set(kind.SOURCE))
            self.assertLessEqual({v["source"] for v in told.values()}, {"adr", "training", "open"})
            self.assertEqual(rules.from_json(kind, told), kind())
        self.assertEqual(R0(), R0(window_s=5, min_packets=10, min_bytes=1024, both_s=0))
        self.assertEqual((R1().window_s, R1().small_max), (30, 300))
        self.assertEqual({k for k, v in R1.SOURCE.items() if v == "adr"}, {"window_s", "small_max"})

    def test_a_constant_missing_or_unknown(self):
        values = {k: v["value"] for k, v in rules.as_json(R0()).items()}
        self.assertEqual(rules.from_json(R0, values), R0())
        for bad in ({**values, "extra": 1}, {k: v for k, v in values.items() if k != "both_s"}):
            with self.assertRaises(ValueError):
                rules.from_json(R0, bad)


if __name__ == "__main__":
    unittest.main()
