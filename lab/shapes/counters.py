# SPDX-License-Identifier: Apache-2.0
"""The counts per app and second that ADR 0061 decision 1 describes, derived from a packet trace (tracefile.py).

The engine does not count packets per second yet (ADR 0061 is accepted, not built). This is a copy of what it would
count, made to follow the accounting the engine has today for bytes (core/net/src/engine/logbook.rs, activity.rs):
- a count falls in the second of the wall clock read for it, wall_ms // 1000, never in the time since the start;
- a clock the engine saw set back ends what was counted (`Shared::log_now`, `clock_set_back`): a new run of seconds
  begins, and no window may cross it. The engine sets each reading of the clock beside the one before it, 1,000 ms or more
  back, and it reads the clock for more than packets: a flow opened, a lookup. So the packets alone cannot tell, either
  way, and only the trace's marker does (`derive`);
- a clock set back that it did not take for one puts its counts in the earlier second again;
- an engine that starts afresh begins a new run.
engine-tie/ holds the test that the engine's own code gives the same seconds and bytes for testdata/engine-seconds.tsv.

What is new, with no engine code to tie to: the packets each way, and the small ones sent. ADR 0061 does not say whether
a packet with no payload, as TCP's bare acknowledgements, counts; `counting` names the two readings.
"""
from dataclasses import dataclass, field

from tracefile import SET_BACK, Marker

PAYLOAD = "payload"  # only packets that carry payload: BH2's spike's unit
ALL = "all"  # every IP packet, bare acknowledgements included
STEP_MS = 1000


@dataclass
class Second:
    """One app's counts in one second: packets each way, small packets sent, payload bytes and IP bytes each way."""

    up: int = 0
    down: int = 0
    small: int = 0
    up_bytes: int = 0
    down_bytes: int = 0
    up_wire: int = 0
    down_wire: int = 0


@dataclass
class Run:
    """Seconds counted by one engine on one reading of the wall clock: per UID (None for no app) and second, its counts;
    a second without counts is absent. `first` and `last` are the run's seconds over all its apps."""

    apps: dict = field(default_factory=dict)
    first: int | None = None
    last: int | None = None

    def window(self, uid, first, n):
        """The app's counts in the `n` seconds from `first`, a second without counts as nought."""
        seconds = self.apps.get(uid, {})
        return [seconds.get(s, NOTHING) for s in range(first, first + n)]


NOTHING = Second()


def derive(events, small_max, counting=PAYLOAD):
    """The runs of seconds in `events`, taken in the order they were counted; a marker alone ends one. `small_max`: the
    largest payload of a small packet."""
    if counting not in (PAYLOAD, ALL):
        raise ValueError(f"counting: {counting}")
    runs, run = [], Run()

    def close():
        nonlocal run
        if run.first is not None:
            runs.append(run)
        run = Run()

    for e in events:
        if isinstance(e, Marker):
            close()
            continue
        second = e.wall // 1000
        run.first = second if run.first is None else min(run.first, second)
        run.last = second if run.last is None else max(run.last, second)
        c = run.apps.setdefault(e.uid, {}).setdefault(second, Second())
        counted = e.payload > 0 or counting == ALL
        if e.down:
            c.down += counted
            c.down_bytes += e.payload
            c.down_wire += e.wire
        else:
            c.up += counted
            c.small += counted and e.payload <= small_max
            c.up_bytes += e.payload
            c.up_wire += e.wire
    close()
    return runs


def marked(events):
    """`events` with the markers an engine would write if it read the clock for these packets and nothing else: for the vectors
    it is held to, which have none. Never for a trace of its own."""
    out, last = [], None
    for e in events:
        if last is not None and e.wall + STEP_MS <= last:
            out.append(Marker(e.us, e.wall, SET_BACK))
        last = e.wall
        out.append(e)
    return out


def clock_moved(trace, tolerance_ms=500):
    """Whether the wall clock and the time since the start came apart by more than `tolerance_ms` anywhere in the trace,
    or an engine started afresh: such a session's intervals cannot be laid on its seconds, and it is not scored."""
    return any(isinstance(e, Marker) or abs(e.wall - trace.wall_start - e.us // 1000) > tolerance_ms for e in trace.events)
