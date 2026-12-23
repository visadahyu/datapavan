# SPDX-License-Identifier: Apache-2.0
"""R2: a steady small-packet upload told from single packets. Research only: it is there to say what R1 (rules.py), which sees counts per
second alone, loses against a rule that sees each packet, and no product cites it.

R2 is R1 with one thing changed, where steadiness is read from: not the spread of the packets per second but the gaps between packets.
The window, the size of a small packet, the share of small ones, the least rate, the hold and what a packet is are R1's, and so is
how statements are made of windows. It looks at each flow of an app by itself, since a rhythm is one stream's:

- **The step** is the gap the flow typically waits: the smallest one such that gaps no longer than it make up at least half of the time
  between the window's first and last packet. Packets sent at once have gaps of nought and weigh nothing.
- **In rhythm:** from the first packet hop to the one nearest to a step later, if it lies within `near_pm` of a step of that moment, and on
  from there; where none does, begin anew at the next packet. The time hopped over is in rhythm, but for a hop that passes over a packet
  right after one that did: there the flow sends faster than its step. One packet passed over now and then is a call's control packet
  between its frames. A hop starts from the packet itself, so neither a clock that drifts nor a sender that counts each gap from its last
  send falls out.
- **The window holds** when the step is no longer than the least rate allows, no more than `off_pm` of the window is out of rhythm, and
  at least `small_share_pm` of the packets are small. The app is stated while any of its flows holds.

It reads of a packet its two moments, flow, app, direction and payload's size, and of the sizes only whether each is small. It says nothing about what an
upload carries: 20 ms speech and a game that sends 50 times a second have the same rhythm. The step it found stands in its
statements as a description.

All arithmetic is in whole numbers, as R1's.
"""
from bisect import bisect_left
from dataclasses import dataclass

import rules
from counters import ALL, PAYLOAD
from tracefile import Marker


@dataclass(frozen=True)
class R2:
    """R2's constants. Shares are per mille."""

    window_s: int = 30
    small_max: int = 300
    small_share_pm: int = 900
    min_per_s: int = 10
    near_pm: int = 250
    off_pm: int = 100
    hold_s: int = 0
    counting: str = PAYLOAD

    SOURCE = {
        "window_s": "r1",
        "small_max": "r1",
        "small_share_pm": "training",
        "min_per_s": "training",  # the step is at most a second over it
        "near_pm": "training",  # how far from one step later a packet may come, of the step
        "off_pm": "training",  # how much of the window may be out of rhythm
        "hold_s": "training",
        "counting": "r1",
    }

    def __post_init__(self):
        rules.R1(window_s=self.window_s, small_max=self.small_max, small_share_pm=self.small_share_pm, min_per_s=self.min_per_s, hold_s=self.hold_s)
        if not 1 <= self.near_pm < 500:
            raise ValueError("near_pm: under half a step, or every packet is near some step")
        if not 0 <= self.off_pm < 1000:
            raise ValueError("off_pm: a share of the window, less than all of it")
        if self.counting not in (PAYLOAD, ALL):
            raise ValueError(f"counting: {self.counting}")

    def holds(self, sent):
        """Whether the rule holds over a window in which one flow sent `sent`: (moment in microseconds, whether small), in order."""
        small = sum(1 for _, s in sent if s)
        if small * 1000 < self.small_share_pm * len(sent):
            return False
        moments = [us for us, _ in sent]
        t = step(moments)
        return slow_enough(t, self.min_per_s) and few_off(self.window_s, in_rhythm(moments, t, self.near_pm), self.off_pm)

    def said(self, events):
        """The rule's statements in a trace's events, by app and time."""
        return [s for run in derive(events, self.small_max, self.counting) for s in statements(run, self)]


def step(moments):
    """The step of packets sent at `moments`, in order: the smallest of their gaps such that the gaps no longer than it make up at least
    half of the time from the first to the last. 0 where there is no such time."""
    gaps = sorted(b - a for a, b in zip(moments, moments[1:]))
    whole, so_far = sum(gaps), 0
    for gap in gaps:
        so_far += gap
        if 2 * so_far >= whole:
            return gap
    return 0


def slow_enough(step_us, min_per_s):
    """Whether there is a step, and it is that of at least `min_per_s` packets a second."""
    return 0 < step_us * min_per_s <= 1_000_000


def in_rhythm(moments, step_us, near_pm):
    """How many microseconds of `moments` are hopped over, a step or nearly at a time, without the hops that pass over packets one after
    the other: any step has a packet near its end where packets come at twice its rate or more."""
    moments = sorted(set(moments))  # packets of one microsecond are one moment, and none passes over another
    covered = at = 0
    passed = False  # whether the last hop passed over a packet
    reach = near_pm * step_us // 1000
    n = len(moments)
    while at < n:
        here = moments[at]
        due = here + step_us
        # The first packet at or after the moment one is due, and the one before it: the nearest is one of the two.
        after = bisect_left(moments, due, at + 1)
        near = [i for i in (after - 1, after) if at < i < n and abs(moments[i] - due) <= reach]
        if near:
            to = min(near, key=lambda i: abs(moments[i] - due))  # of two equally near the earlier
            if not (passed and to > at + 1):
                covered += moments[to] - here
            at, passed = to, to > at + 1
        else:
            at += 1
    return covered


def few_off(window_s, covered_us, off_pm):
    """Whether no more than `off_pm` of a window with `covered_us` hopped over is out of rhythm. The whole window counts, so a stream that began or
    ended within it is out of rhythm for the rest."""
    whole = window_s * 1_000_000
    return (whole - covered_us) * 1000 <= off_pm * whole


@dataclass
class Run:
    """What one engine counted on one reading of the wall clock: per UID and flow, by second of the wall clock, the packets sent as
    (microseconds since the trace's start, whether small). `first` and `last` are the seconds of all its packets, as counters.Run's."""

    apps: dict
    first: int | None = None
    last: int | None = None

    def sent(self, uid, flow, first, n):
        """What the flow sent in the `n` seconds from `first`, by moment."""
        seconds = self.apps[uid][flow]
        out = [p for s in range(first, first + n) for p in seconds.get(s, ())]
        # A clock set back by less than the engine takes for a step puts later packets in an earlier second.
        out.sort(key=lambda p: p[0])
        return out


def derive(events, small_max, counting=PAYLOAD):
    """The runs in `events`; a marker alone ends one, as in counters.derive. What is received, or of no app, only moves a run's ends."""
    runs, run = [], Run({})
    for e in events:
        if isinstance(e, Marker):
            runs.append(run)
            run = Run({})
            continue
        second = e.wall // 1000
        run.first = second if run.first is None else min(run.first, second)
        run.last = second if run.last is None else max(run.last, second)
        if not e.down and e.uid is not None and (e.payload > 0 or counting == ALL):
            run.apps.setdefault(e.uid, {}).setdefault(e.flow, {}).setdefault(second, []).append((e.us, e.payload <= small_max))
    return [r for r in runs + [run] if r.first is not None]


def starts(run, uid, flow, window_s):
    """The first seconds of the flow's windows within `run`, in order: those of the windows that hold a second in which it sent."""
    near = {s - back for s in run.apps[uid][flow] for back in range(window_s)}
    return sorted(s for s in near if run.first <= s <= run.last - window_s + 1)


@dataclass(frozen=True)
class Statement:
    """One statement about an app: its first second, the one at whose start it could be shown and the one after its last window, as
    rules.Statement's; and the step in microseconds in the window that raised it, the shortest where several flows did."""

    uid: int
    first: int
    stated: int
    end: int
    step_us: int


def statements(run, rule):
    """R2's statements in `run`, by app and time, read at each second's end over the window behind it."""
    out = []
    for uid, flows in sorted(run.apps.items()):
        steps = {}  # the first second of each window that holds: the step
        for flow in flows:
            for s in starts(run, uid, flow, rule.window_s):
                sent = run.sent(uid, flow, s, rule.window_s)
                if rule.holds(sent):
                    t = step([us for us, _ in sent])
                    steps[s] = min(t, steps.get(s, t))
        for first, stated, end in rules.spans(rules.runs(sorted(steps)), rule.window_s, rule.hold_s):
            out.append(Statement(uid, first, stated, end, steps[first]))
    return sorted(out, key=lambda s: (s.first, s.uid))
