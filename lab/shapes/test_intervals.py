# SPDX-License-Identifier: Apache-2.0
"""The intervals (intervals.py), against published values and values worked out another way."""
import math
import unittest
from collections import Counter
from fractions import Fraction

import intervals

# Bliss and Fisher (1953), Biometrics 9, 176-200: red mites on 150 apple leaves, 70 leaves with none, 38 with one, and so on.
MITES = [y for y, leaves in enumerate((70, 38, 17, 10, 9, 3, 2, 1)) for _ in range(leaves)]


def exact_poisson_at_most(k, mean):
    """P(X <= k) by whole fractions, but for e^-mean."""
    term, total = Fraction(1), Fraction(1)
    for i in range(1, k + 1):
        term = term * mean / i
        total += term
    return float(total) * math.exp(-float(mean))


def nb_log_likelihood(mean, a, counts, exposures):
    """The likelihood as the product of ratios its pmf's recurrence gives, no logarithm of a gamma."""
    out = 0.0
    for (y, t), n in Counter(zip(counts, exposures)).items():
        q = a * mean * t / (1 + a * mean * t)
        p = (1 + a * mean * t) ** (-1 / a)
        for i in range(y):
            p *= (1 / a + i) / (i + 1) * q
        out += n * math.log(p)
    return out


class Poisson(unittest.TestCase):
    def test_published(self):
        # 0: 3.68888 (Garwood's upper limit; arXiv 2104.05620). 6: 2.20 to 13.06 (Hanley, "Exact Poisson CI").
        self.assertEqual(intervals.poisson(0, 1)[0], 0)
        self.assertAlmostEqual(intervals.poisson(0, 1)[1], 3.68888, 5)
        self.assertEqual([round(x, 2) for x in intervals.poisson(6, 1)], [2.20, 13.06])

    def test_by_its_definition(self):
        for events in (1, 2, 5, 10, 60, 400):
            low, high = intervals.poisson(events, 1)
            self.assertAlmostEqual(1 - exact_poisson_at_most(events - 1, Fraction(low)), 0.025, 9)
            self.assertAlmostEqual(exact_poisson_at_most(events, Fraction(high)), 0.025, 9)

    def test_the_exposure(self):
        low, high = intervals.poisson(6, 4)
        self.assertEqual((round(low, 3), round(high, 3)), (0.550, 3.265))
        for events, exposure in ((-1, 1), (1, 0)):
            with self.assertRaises(ValueError):
                intervals.poisson(events, exposure)


class NegativeBinomial(unittest.TestCase):
    def test_published_fit(self):
        # The maximum-likelihood fit of the mites: mean 1.1467, k 1.0246 (as given in arXiv 1206.6456).
        rate, a, _, _ = intervals.negative_binomial(MITES, [1] * 150)
        self.assertAlmostEqual(rate, 1.1467, 4)
        self.assertAlmostEqual(1 / a, 1.0246, 4)

    def test_the_interval_by_its_definition(self):
        counts, exposures = [0, 3, 0, 9, 1, 0, 2], [1, 2, 1, 3, 1, 0.5, 2]
        for y, t in ((MITES, [1] * 150), (counts, exposures)):
            _, _, low, high = intervals.negative_binomial(y, t)
            grid = [math.exp(-6 + 0.02 * i) for i in range(500)]
            top = max(nb_log_likelihood(m, a, y, t) for a in grid[::5] for m in [low * (high / low) ** (j / 60) for j in range(61)])
            for end in (low, high):
                fall = 2 * (top - max(nb_log_likelihood(end, a, y, t) for a in grid))
                self.assertAlmostEqual(fall, 3.8415, delta=0.02)

    def test_no_dispersion_is_the_poisson_likelihood_interval(self):
        # Ten equal counts vary less than Poisson's: a = 0, and the ends solve 2 (m - y + y log(y / m)) = 3.8415, y = 20.
        rate, a, low, high = intervals.negative_binomial([2] * 10, [1] * 10)
        self.assertAlmostEqual(rate, 2, 5)
        self.assertLess(a, 1e-5)
        for end in (low * 10, high * 10):
            self.assertAlmostEqual(2 * (end - 20 + 20 * math.log(20 / end)), 3.841459, 3)

    def test_wider_than_poisson_where_sessions_differ(self):
        _, _, low, high = intervals.negative_binomial([0, 0, 0, 12, 0, 0], [1] * 6)
        exact = intervals.poisson(12, 6)
        self.assertTrue(low < exact[0] and high > exact[1])

    def test_refused_or_not_told(self):
        self.assertIsNone(intervals.negative_binomial([0, 0, 0], [1, 1, 1]))
        self.assertIsNone(intervals.negative_binomial([4], [1]))
        self.assertIsNotNone(intervals.negative_binomial([4, 0], [1, 1]))
        for counts, exposures in (([1, 2], [1]), ([1, 2], [1, 0]), ([1, -1], [1, 1])):
            with self.assertRaises(ValueError):
                intervals.negative_binomial(counts, exposures)


class Proportions(unittest.TestCase):
    def test_wilson(self):
        # Computed here, not read in a source: each end is checked by the interval's definition, (p - x)^2 = z^2 x (1 - x) / n.
        # The counts are those Newcombe compared seven methods on (Statistics in Medicine 17, 857-872, 1998, Table I, as
        # others' code cites it); his table was not read, so these are not said to be his values.
        for events, trials, low, high in ((81, 263, 0.2553, 0.3662), (15, 148, 0.0624, 0.1605), (0, 20, 0, 0.1611), (1, 29, 0.0061, 0.1718), (20, 20, 0.8389, 1), (1, 1, 0.2065, 1)):
            got = intervals.wilson(events, trials)
            self.assertEqual([round(x, 4) for x in got], [low, high])
            for x in got:
                self.assertAlmostEqual((events / trials - x) ** 2, 3.841458820694124 * x * (1 - x) / trials, 12)

    def test_over_clusters_as_the_gaps_lab(self):
        # The values of lab/gaps-tools' own test, computed apart from its code (GapsToolsTest).
        twenty = [20] * 5
        self.assertAlmostEqual(intervals.t975(4), 2.776445, 6)
        self.assertEqual(intervals.t975(30), 2.042272)
        self.assertAlmostEqual(intervals.t975(40), 2.02108, delta=5e-5)  # the usual tables' value
        for events, trials, effect, low, high in (
            ([2, 4, 6, 3, 5], twenty, 1.0, 0.112328, 0.330613),
            ([0, 0, 10, 0, 10], twenty, 9.375, 0.037824, 0.613883),
            ([3, 9], [10, 30], 1.0, 0.01984, 0.900735),
        ):
            self.assertAlmostEqual(intervals.design_effect(events, trials), effect, 6)
            # But where one event more would make a bound better than none makes it, which the gaps lab's does not see to.
            k, t = len(events), intervals.t975(len(events) - 1)
            none = t * t / (k + t * t)
            got = intervals.cluster_wilson(events, trials)
            self.assertAlmostEqual(got[0], min(low, 1 - none), 6)
            self.assertAlmostEqual(got[1], max(high, none), 6)
        self.assertAlmostEqual(intervals.design_effect([5, 9], [20, 20]), 1.758242, 6)
        self.assertAlmostEqual(intervals.design_effect([1, 12, 2], twenty[:3]), 9.866667, 6)

    def test_one_event_more_never_makes_a_bound_better(self):
        # Ten episodes in each of thirty sessions: one missed was once bounded at 0.020, and none at 0.122.
        for sessions, episodes in ((30, 10), (75, 2), (5, 20), (12, 1)):
            highs, lows = zip(*[(high, low) for low, high in (intervals.cluster_wilson([1] * n + [0] * (sessions - n), [episodes] * sessions) for n in range(sessions + 1))])
            self.assertEqual(min(highs), highs[0])
            most = intervals.cluster_wilson([episodes] * sessions, [episodes] * sessions)[0]
            self.assertLessEqual(max(intervals.cluster_wilson([episodes] * (sessions - n) + [episodes - 1] * n, [episodes] * sessions)[0] for n in range(1, sessions)), most)
        self.assertAlmostEqual(intervals.cluster_wilson([1] + [0] * 29, [10] * 30)[1], intervals.cluster_wilson([0] * 30, [10] * 30)[1], 12)

    def test_clusters_of_one_trial_are_trials(self):
        # 1 of 2, each its own cluster: V = 2 (1/4 + 1/4) / 4 = 1/4 against 1/8 for a binomial, so n is 1; t is 12.706.
        self.assertAlmostEqual(intervals.design_effect([1, 0], [1, 1]), 2, 12)
        low, high = intervals.cluster_wilson([1, 0], [1, 1])
        self.assertAlmostEqual(low + high, 1, 12)
        self.assertAlmostEqual((0.5 - low) ** 2, 12.706205**2 * low * (1 - low), 9)

    def test_none_or_all_counts_the_clusters(self):
        # 0 of 100 in 5 clusters is 0 of 5: t^2 / (5 + t^2) = 7.708647 / 12.708647.
        self.assertEqual(intervals.cluster_wilson([0] * 5, [20] * 5)[0], 0)
        self.assertAlmostEqual(intervals.cluster_wilson([0] * 5, [20] * 5)[1], 0.606567, 5)
        self.assertAlmostEqual(intervals.cluster_wilson([20] * 5, [20] * 5)[0], 1 - 0.606567, 5)

    def test_refused_or_not_told(self):
        self.assertIsNone(intervals.cluster_wilson([1], [2]))
        for events, trials in (([1, 2], [2]), ([3, 0], [2, 2]), ([0, 0], [0, 2]), ([], [])):
            with self.assertRaises(ValueError):
                intervals.cluster_wilson(events, trials)
        for events, trials in ((2, 1), (0, 0), (-1, 5)):
            with self.assertRaises(ValueError):
                intervals.wilson(events, trials)
        with self.assertRaises(ValueError):
            intervals.t975(0)


if __name__ == "__main__":
    unittest.main()
