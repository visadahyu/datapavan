# SPDX-License-Identifier: Apache-2.0
"""The two rules that read per-second counts (counters.py): R0, two-way traffic, and R1, a steady small-packet upload.

R1 is ADR 0061 decision 3: "over a window BH6 sets (first 30 seconds), an app sends packets at a steady rhythm (the spread
of its packets per second below a bound) and mostly small ones". The product has not set its constants. Every constant
is a named parameter here, and SOURCE says where its value comes from: "adr" (the ADR's own number, or its first one),
"training" (UNSET by the product; the value here only lets the tools run, and the training sessions fix it before the
registration) or "open" (the ADR is silent; the registration says which reading it takes).

R0 is ADR 0060 decision 1 as accepted on 2026-12-15: in each 5-second window of a session, one app other than Advanced sent
and received at least 10 packets and 1 KB each way. The amendment of 2026-12-21 took the test out of the product, so R0's
error is of a rule that does not ship. With `both_s` 4 it is the form BH2's spike measured.

The ADR's "spread" is a word, not a statistic. Two are here: the packets per second's standard deviation over their mean, and,
in case one quiet second costs the first too much, the seconds that lie far from the median. Which one, the training
sessions say (fit.py).

All arithmetic is in whole numbers, so that an engine that builds the same rule gets the same answers to the last bit.
"""
from dataclasses import asdict, dataclass, fields

from counters import PAYLOAD, derive

DEVIATION = "deviation"  # the standard deviation over the mean stays below spread_pm
MEDIAN = "median"  # at most off_s seconds of the window lie further than spread_pm of the median from it


@dataclass(frozen=True)
class R1:
    """R1's constants. Rates are per mille where the name ends in _pm."""

    window_s: int = 30
    small_max: int = 300
    small_share_pm: int = 900
    spread: str = DEVIATION
    spread_pm: int = 250
    off_s: int = 0
    min_per_s: int = 10
    hold_s: int = 0
    counting: str = PAYLOAD

    SOURCE = {
        "window_s": "adr",  # "first 30 seconds"; the engine keeps 60, so at most 60
        "small_max": "adr",  # decision 1: "first 300 bytes"
        "small_share_pm": "training",  # "mostly small ones"
        "spread": "training",  # which statistic "the spread of its packets per second" is
        "spread_pm": "training",  # its bound: "below a bound"
        "off_s": "training",  # of the median's statistic alone: how many seconds may lie further than that
        "min_per_s": "training",  # not in the ADR: without it one packet a second, perfectly steady, is stated
        "hold_s": "training",  # not in the ADR: how long a statement outlives a window that fails, before a new one
        "counting": "open",  # not in the ADR: whether a packet without payload counts (counters.py)
    }

    def __post_init__(self):
        if not 2 <= self.window_s <= 60:
            raise ValueError("window_s: 2 to 60, the seconds the engine keeps")
        if not 500 < self.small_share_pm <= 1000:
            raise ValueError("small_share_pm: mostly small means more than half")
        if self.spread_pm <= 0 or self.min_per_s < 1 or self.hold_s < 0 or self.small_max < 0:
            raise ValueError("a bound out of its range")
        if self.spread not in (DEVIATION, MEDIAN) or not 0 <= self.off_s < self.window_s or (self.spread == DEVIATION and self.off_s):
            raise ValueError("spread: deviation, which takes no off_s, or median with off_s below the window")

    def holds(self, window):
        """Whether the rule holds over `window`, one Second for each of its seconds."""
        n = len(window)
        ups = [s.up for s in window]
        total = sum(ups)
        if total < self.min_per_s * n:
            return False
        if sum(s.small for s in window) * 1000 < self.small_share_pm * total:
            return False
        if self.spread == DEVIATION:
            return below_deviation(n, total, sum(x * x for x in ups), self.spread_pm)
        return far_from_median(sorted(ups), self.spread_pm) <= self.off_s

    def said(self, events):
        """The rule's statements in a trace's events, by app and time: what a rule must have to be scored (scoring.py)."""
        return [s for run in derive(events, self.small_max, self.counting) for s in statements(run, self)]


def below_deviation(n, total, squares, bound_pm):
    """Whether the population's standard deviation over the mean is strictly below the bound, squared to stay whole:
    n * sum(x^2) - sum(x)^2 against (bound * sum(x))^2."""
    return (n * squares - total * total) * 1_000_000 < bound_pm * bound_pm * total * total


def far_from_median(ordered, bound_pm):
    """How many of the `ordered` counts lie further from their median than `bound_pm` of it. Twice the median is the sum of the
    two in the middle, so that an even number of seconds stays whole. Where most seconds are quiet the median is nought, and all are
    far: a burst now and then is no rhythm, though its quiet seconds agree."""
    twice = ordered[(len(ordered) - 1) // 2] + ordered[len(ordered) // 2]
    if not twice:
        return len(ordered)
    return sum(1 for x in ordered if abs(2 * x - twice) * 1000 > bound_pm * twice)


def spans(held, window_s, hold_s):
    """The statements that windows raise, as (first, stated, end): `held` gives, in order, the runs of window starts at which
    the rule holds, each run's first and last. A window that holds more than `hold_s` checks after the last one that
    did raises a new statement."""
    out = []
    for first, last in held:
        if out and first + window_s <= out[-1][2] + 1 + hold_s:
            out[-1][2] = last + window_s
        else:
            out.append([first, first + window_s, last + window_s])
    return [tuple(s) for s in out]


def runs(numbers):
    """The runs of consecutive whole numbers in `numbers`, given in order: each run's first and last."""
    out = []
    for n in numbers:
        if out and n == out[-1][1] + 1:
            out[-1][1] = n
        else:
            out.append([n, n])
    return out


def starts(run, uid, window_s):
    """The first seconds of the app's windows within `run`, in order. Only the windows that hold a second with counts: a clock
    set forward by years leaves no loop over them."""
    near = {s - back for s in run.apps[uid] for back in range(window_s)}
    return sorted(s for s in near if run.first <= s <= run.last - window_s + 1)


@dataclass(frozen=True)
class Statement:
    """One statement about an app: `first` the first second of the window that raised it, `stated` the second at whose
    start it could first be shown (the window's end), `end` the second after the last window that held. In seconds of the
    wall clock."""

    uid: int
    first: int
    stated: int
    end: int
    packets: int
    bytes: int


def statements(run, rule):
    """R1's statements in `run`, by app and time. The rule is read at each second's end over the window behind it, as
    an engine that holds the last seconds would; a flow of no app raises none."""
    out = []
    for uid in sorted(u for u in run.apps if u is not None):
        held = [s for s in starts(run, uid, rule.window_s) if rule.holds(run.window(uid, s, rule.window_s))]
        for first, stated, end in spans(runs(held), rule.window_s, rule.hold_s):
            span = run.window(uid, first, end - first)
            out.append(Statement(uid, first, stated, end, sum(s.up for s in span), sum(s.up_bytes for s in span)))
    return sorted(out, key=lambda s: (s.first, s.uid))


@dataclass(frozen=True)
class R0:
    """R0's constants, all of them the ADR's of 2026-12-15 but `both_s`, BH2's: the seconds of a window in which the app
    must both send and receive, 0 for no such test."""

    window_s: int = 5
    min_packets: int = 10
    min_bytes: int = 1024
    both_s: int = 0
    counting: str = PAYLOAD

    SOURCE = {"window_s": "adr", "min_packets": "adr", "min_bytes": "adr", "both_s": "adr", "counting": "open"}

    def __post_init__(self):
        if not 0 <= self.both_s <= self.window_s or self.window_s < 1:
            raise ValueError("both_s: at most the window's seconds")

    def holds(self, window):
        """Whether one app's `window` of seconds is two-way traffic."""
        return (
            sum(s.up for s in window) >= self.min_packets
            and sum(s.down for s in window) >= self.min_packets
            and sum(s.up_bytes for s in window) >= self.min_bytes
            and sum(s.down_bytes for s in window) >= self.min_bytes
            and sum(1 for s in window if s.up and s.down) >= self.both_s
        )


def two_way(run, rule, from_ms, to_ms, exclude=()):
    """R0 over a session from `from_ms` to `to_ms` of the wall clock: its whole windows one after another, from the first
    whole second in it (the counts have no finer time), each as (first second, whether one app not in `exclude` held it).
    What is left over after the last whole window is not judged."""
    first, last = -(-from_ms // 1000), to_ms // 1000
    apps = [uid for uid in run.apps if uid is not None and uid not in exclude]
    return [
        (at, any(rule.holds(run.window(uid, at, rule.window_s)) for uid in apps))
        for at in range(first, last - rule.window_s + 1, rule.window_s)
    ]


def as_json(rule):
    """The rule's constants, each with where its value comes from."""
    return {k: {"value": v, "source": rule.SOURCE[k]} for k, v in asdict(rule).items()}


def from_json(kind, values):
    """The rule, or the like, `kind` with the constants in `values`, all of them, none unknown."""
    names = {f.name for f in fields(kind)}
    if set(values) != names:
        raise ValueError(f"{kind.__name__}: constants {sorted(set(values) ^ names)} missing or unknown")
    return kind(**{k: v["value"] if isinstance(v, dict) else v for k, v in values.items()})
