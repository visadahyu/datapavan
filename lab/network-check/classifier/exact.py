#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The few exact tests the rule and its analysis use. All of them count orders or outcomes; none assumes a shape of what
a network does to a packet."""

import functools
from math import comb


def fisher(failed, tries, others_failed, others):
    """How often chance alone would put at least so many of all the failures on the first side, had the sides been the
    same (Fisher's exact test, one side). It holds whatever the common rate of failure is."""
    if not (0 <= failed <= tries and 0 <= others_failed <= others):
        raise ValueError("more failures than tries")
    failures = failed + others_failed
    ways = sum(comb(tries, n) * comb(others, failures - n) for n in range(failed, min(tries, failures) + 1))
    return ways / comb(tries + others, failures)


def at_most(failed, tries, share):
    """How often so few failures, or fewer, would come of so many tries if each failed with this probability."""
    return sum(comb(tries, n) * share ** n * (1 - share) ** (tries - n) for n in range(failed + 1))


def tries_for(share, beta):
    """The fewest tries of which none fails with a probability of at most beta, if each fails with this one."""
    tries = 1
    while at_most(0, tries, share) > beta:
        tries += 1
    return tries


@functools.cache
def _ways(low, high, wins):
    """Orders of `low` and `high` items in which a high one stands before a low one exactly `wins` times."""
    if wins < 0:
        return 0
    if low == 0 or high == 0:
        return int(wins == 0)
    return _ways(low - 1, high, wins - high) + _ways(low, high - 1, wins)


def slower(these, others):
    """How often chance alone would make `these` numbers so much smaller than `others` (Mann and Whitney's exact test,
    one side). A tie counts against it."""
    if not these or not others:
        return 1.0
    wrong = sum(this >= other for this in these for other in others)
    ways = sum(_ways(len(these), len(others), wins) for wins in range(wrong + 1))
    return ways / comb(len(these) + len(others), len(these))


def area(these, others):
    """The area between the two sets' distribution curves over the smaller of their largest values: Kakhki et al., IMC
    2015, 5.1. Here each number is a whole transfer's rate, not a moment's."""
    width = min(max(these), max(others))
    points = sorted({*these, *others})
    between = sum((right - left) * abs(sum(v <= left for v in these) / len(these) - sum(v <= left for v in others) / len(others))
                  for left, right in zip(points, points[1:]))
    return between / width if width > 0 else float("inf")


def interval(right, runs, sure=0.95):
    """Clopper and Pearson's interval for a share, from runs that do not depend on each other."""
    def solve(wanted):
        low, high = 0.0, 1.0
        for _ in range(60):
            middle = (low + high) / 2
            low, high = (middle, high) if wanted(middle) else (low, middle)
        return (low + high) / 2
    if not 0 <= right <= runs or runs == 0:
        raise ValueError("no such share")
    tail = (1 - sure) / 2
    low = 0.0 if right == 0 else solve(lambda share: 1 - at_most(right - 1, runs, share) < tail)
    high = 1.0 if right == runs else solve(lambda share: at_most(right, runs, share) > tail)
    return low, high
