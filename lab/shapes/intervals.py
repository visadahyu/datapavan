# SPDX-License-Identifier: Apache-2.0
"""The 95 % intervals of F2's score table, with nothing but Python's own library.

- A rate per hour: the exact (Garwood, 1936) interval of a Poisson count over its hours. It treats the events as
  independent, so beside it stands the profile-likelihood interval of a negative-binomial mean whose units are the
  sessions, which allows for sessions that differ. The wider of the two is the one to cite.
- A proportion: Wilson's score interval, and over clusters the platform gaps lab's own interval over boots
  (docs/platform-gaps/M1-PREREGISTRATION.md, "The interval over boots"; GapsWilson.cluster) with sessions in the boots'
  place. One thing is stricter here: at 0 or all of n, where a design effect cannot be estimated, the number of clusters
  stands for n, since the episodes of one session may well fail together. And one event more never makes a bound better: an
  upper bound is never below the one the same clusters give with no event, nor a lower one above that with all. A single
  event shows no clustering, so its design effect alone would say that every trial stands for itself.
"""
import math
from collections import Counter

Z = 1.959963984540054
CHI2_1 = Z * Z  # the 0.95 quantile of chi-squared with 1 degree of freedom
# Student's t, its 0.975 quantile for 1 to 30 degrees of freedom, as in GapsWilson.
T975 = (12.706205, 4.302653, 3.182446, 2.776445, 2.570582, 2.446912, 2.364624, 2.306004, 2.262157, 2.228139, 2.200985,
        2.178813, 2.160369, 2.144787, 2.131450, 2.119905, 2.109816, 2.100922, 2.093024, 2.085963, 2.079614, 2.073873,
        2.068658, 2.063899, 2.059539, 2.055529, 2.051831, 2.048407, 2.045230, 2.042272)


def _root(f, lo, hi):
    """Where the increasing function `f` crosses 0 between `lo` and `hi`."""
    for _ in range(100):
        mid = (lo + hi) / 2
        if f(mid) < 0:
            lo = mid
        else:
            hi = mid
    return (lo + hi) / 2


def _poisson_at_most(k, mean):
    """P(X <= k) for a Poisson X of `mean`."""
    if k < 0:
        return 0.0
    if mean <= 0:
        return 1.0
    return min(1.0, math.fsum(math.exp(i * math.log(mean) - mean - math.lgamma(i + 1)) for i in range(k + 1)))


def poisson(events, exposure):
    """The exact 95 % interval of the rate of `events` in `exposure`."""
    if events < 0 or exposure <= 0:
        raise ValueError(f"{events} events in {exposure}")
    top = events + 10 * math.sqrt(events + 1) + 20
    low = 0.0 if events == 0 else _root(lambda m: 0.975 - _poisson_at_most(events - 1, m), 0.0, top)
    high = _root(lambda m: 0.025 - _poisson_at_most(events, m), 0.0, top)
    return low / exposure, high / exposure


def _nb_log_likelihood(mean, a, sessions):
    """Of a mean of `mean` per unit of exposure and the variance m + a m^2; a = 0 is Poisson. Without lgamma(y + 1).
    `sessions`: how many sessions have each (count, exposure)."""
    out = 0.0
    for (y, t), n in sessions.items():
        m = mean * t
        one = y * math.log(m)
        # The product of (1 + a i) for i below y is Gamma(y + 1/a) a^y / Gamma(1/a): exact where a is small.
        one += math.fsum(math.log1p(a * i) for i in range(y)) - (y + 1 / a) * math.log1p(a * m) if a else -m
        out += n * one
    return out


def _best_a(mean, sessions):
    """The dispersion that fits best at this mean, and its log likelihood: a grid over e^-14 to e^8, then a golden-section
    search round its best point; and no dispersion at all where that fits as well."""
    f = lambda u: _nb_log_likelihood(mean, math.exp(u), sessions)
    at = max(range(-14, 9), key=f)
    lo, hi, g = at - 1, at + 1, (math.sqrt(5) - 1) / 2
    for _ in range(35):
        x, y = hi - g * (hi - lo), lo + g * (hi - lo)
        if f(x) < f(y):
            lo = x
        else:
            hi = y
    u = (lo + hi) / 2
    poisson_ = _nb_log_likelihood(mean, 0, sessions)
    return (0.0, poisson_) if poisson_ >= f(u) else (math.exp(u), f(u))


def negative_binomial(counts, exposures):
    """(rate, dispersion a, low, high): the maximum-likelihood rate of a negative binomial over sessions, each with its
    count and exposure, and the rate's 95 % profile-likelihood interval. None with fewer than 2 sessions or no event,
    where no dispersion can be told: the Poisson interval stands alone."""
    if len(counts) != len(exposures) or any(t <= 0 for t in exposures) or any(y < 0 for y in counts):
        raise ValueError("one count and one exposure above 0 for each session")
    if len(counts) < 2 or sum(counts) == 0:
        return None
    sessions = Counter(zip(counts, exposures))
    profile = lambda log_mean: _best_a(math.exp(log_mean), sessions)[1]
    # The rate that fits best: golden section over the log, round the pooled rate, within e^3 of it.
    centre = math.log(sum(counts) / math.fsum(exposures))
    lo, hi, g = centre - 3, centre + 3, (math.sqrt(5) - 1) / 2
    for _ in range(45):
        x, y = hi - g * (hi - lo), lo + g * (hi - lo)
        if profile(x) < profile(y):
            lo = x
        else:
            hi = y
    best = (lo + hi) / 2
    top = profile(best)
    fall = lambda u: 2 * (top - profile(u)) - CHI2_1
    reach_low, reach_high = best - 1, best + 1
    while fall(reach_low) < 0 and reach_low > best - 40:
        reach_low -= 1
    while fall(reach_high) < 0 and reach_high < best + 40:
        reach_high += 1
    # Past 40 on the log the data give no upper bound at all: infinity, and none below as 0.
    low = math.exp(_root(lambda u: -fall(u), reach_low, best)) if fall(reach_low) >= 0 else 0.0
    high = math.exp(_root(fall, best, reach_high)) if fall(reach_high) >= 0 else math.inf
    return math.exp(best), _best_a(math.exp(best), sessions)[0], low, high


def t975(df):
    """Student's t's 0.975 quantile: the table to 30 degrees of freedom, then the Cornish-Fisher expansion."""
    if df < 1:
        raise ValueError(f"degrees of freedom: {df}")
    if df <= len(T975):
        return T975[df - 1]
    return Z + (Z**3 + Z) / (4 * df) + (5 * Z**5 + 16 * Z**3 + 3 * Z) / (96 * df * df)


def _score(p, n, z):
    z2 = z * z
    centre = (p + z2 / (2 * n)) / (1 + z2 / n)
    half = z * math.sqrt(p * (1 - p) / n + z2 / (4 * n * n)) / (1 + z2 / n)
    return max(0.0, centre - half), min(1.0, centre + half)


def wilson(events, trials):
    """Wilson's 95 % score interval for `events` in `trials`."""
    if not 0 <= events <= trials or trials < 1:
        raise ValueError(f"{events} of {trials}")
    return _score(events / trials, trials, Z)


def design_effect(events, trials):
    """The cluster-robust variance of the pooled proportion over its binomial one, never below 1; 1 at 0 or all."""
    k, n, y = _clusters(events, trials)
    p = y / n
    if y in (0, n):
        return 1.0
    robust = k / (k - 1) * math.fsum((e - p * t) ** 2 for e, t in zip(events, trials)) / (n * n)
    return max(1.0, robust / (p * (1 - p) / n))


def cluster_wilson(events, trials):
    """The 95 % interval of a proportion whose trials come in clusters: `events` and `trials` of each. None with fewer than
    2 clusters."""
    if len(events) == len(trials) == 1:
        return None
    k, n, y = _clusters(events, trials)
    t = t975(k - 1)
    none, every = _score(0.0, min(n, k), t)[1], _score(1.0, min(n, k), t)[0]
    if y in (0, n):
        return (0.0, none) if y == 0 else (every, 1.0)
    low, high = _score(y / n, n / design_effect(events, trials), t)
    return min(low, every), max(high, none)


def _clusters(events, trials):
    if len(events) != len(trials) or len(events) < 2 or any(t < 1 or not 0 <= e <= t for e, t in zip(events, trials)):
        raise ValueError("at least 2 clusters, each with at least one trial and no more events than trials")
    return len(events), sum(trials), sum(events)
