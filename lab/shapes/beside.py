# SPDX-License-Identifier: Apache-2.0
"""The engine's trace of a session beside the emulator's capture of the same one, second by second: whether what the engine counted is
what left the phone and came to it. It is asked before any rule is fitted to the engine's counts; it scores no rule.

The two have clocks of their own and stand on two sides of the engine. The session is found in both by its two marks (applog.py), and the
capture's clock is moved so that the datagram that left soonest after its count left at once: `latest_ms` is how much longer the
slowest took, which a queue on the phone makes long. Then each packet falls in a second of the engine's wall clock.

What can be told apart depends on the path:
- *Datagrams, directly or through a tool on the phone:* one leaves for each the engine counted, with the same payload. Every one in the capture must
  be one the engine counted, in order; how many it counted that never left is told.
- *Connections, directly or through a tool:* the engine counts the app's own packets, and sends their bytes on over a connection of its
  own, cut anew. Only bytes can be set beside each other; how many packets carried them is given for both. Each side sends some
  again by itself, unseen by the other: the network's what was lost there, and the phone what an app was slow to acknowledge, which
  the engine counts at each crossing (seen on a busy computer: 114 bytes of 715,112, one packet). So the bytes agree within a hundredth.
- *Through the WireGuard tunnel:* each packet of the app, a bare acknowledgement too, is one message of the tunnel, of its length padded to 16
  bytes. The counts are of all packets, and an upload the engine counted may be lost before it left.

A packet counted just before a second's edge may leave just after it, so two neighbouring seconds can differ by one and the session be the same.
"""
from dataclasses import dataclass, field

import applog
from tracefile import TCP, UDP, Packet

# The tunnel's MTU, which record.sh writes into its configuration: a message is padded up to it and no further.
MTU = 1420
# How far the two wall clocks may be apart, and how much later than the engine's last count a queue on the phone may let the last packet go.
NEAR_MS, LATE_MS = 5_000, 60_000
# What a connection may carry on either side beyond the other, in a hundred: bytes sent again there.
AGAIN = 1


class BesideError(ValueError):
    """A session that cannot be found in both."""


def padded(wire, mtu=MTU):
    """The length a packet of `wire` bytes has inside a message of the tunnel."""
    return max(wire, min(-(-wire // 16) * 16, mtu))


COUNTS = ("up", "down", "up_bytes", "down_bytes")


@dataclass
class Beside:
    """One session. `seconds`: a second since the first mark's: (the engine's counts, the capture's), each up, down, up_bytes and
    down_bytes: datagrams (through the tunnel all packets), and the payload bytes of connections. `stream_packets`: packets with
    payload on connections, sent and received, the engine's and the capture's. `why`: what differs in all, in words."""

    seconds: dict = field(default_factory=dict)
    counted: int = 0
    left: int = 0
    latest_ms: float = 0.0
    stream_packets: list = field(default_factory=lambda: [[0, 0], [0, 0]])
    why: list = field(default_factory=list)

    def total(self, side, count):
        return sum(pair[side][count] for pair in self.seconds.values())

    def differ(self, count):
        """(in how many seconds the two differ, by how much at the most)."""
        apart = [abs(engine[count] - captured[count]) for engine, captured in self.seconds.values()]
        return sum(1 for n in apart if n), max(apart, default=0)


def compare(trace, log, plan, uid, captured, tunnel=False):
    """The session whose engine's trace is `trace`, beside `captured`, a trace of the whole run's capture (capture.py)."""
    wanted = applog.datagrams_of(log, plan)
    sent = [e for e in trace.events if isinstance(e, Packet) and e.uid == uid and not e.down]
    marks = applog.between_marks(wanted, [p for p in sent if p.protocol == UDP and p.payload])
    if marks is None:
        raise BesideError("the log's datagrams are not in the engine's trace")
    first, last = marks[0], marks[-1]
    size = (lambda p: padded(p.wire)) if tunnel else (lambda p: p.payload)
    counts = (lambda p: True) if tunnel else (lambda p: p.protocol == UDP and p.payload > 0)
    counted = [p for p in sent[_place(sent, first) : _place(sent, last) + 1] if counts(p)]
    near = [p for p in captured.events if first.wall - NEAR_MS <= p.wall <= last.wall + LATE_MS]
    left = applog.between_marks([(p.us, size(p)) for p in counted], [p for p in near if not p.down and counts(p)], slack_us=LATE_MS * 1000)
    if left is None:
        raise BesideError("the capture lacks a mark, or a packet left that the engine did not count, or out of its order")
    pairs = list(zip(counted, left)) if len(left) == len(counted) else [(counted[0], left[0]), (counted[-1], left[-1])]
    apart = [c.us - e.us for e, c in pairs]
    soonest = min(apart)
    out = Beside(counted=len(counted), left=len(left), latest_ms=round((max(apart) - soonest) / 1000, 1))

    begin = first.wall // 1000
    kept = {id(p) for p in left}

    def add(side, p, us, wall):
        both = out.seconds.setdefault(wall // 1000 - begin, ([0] * 4, [0] * 4))
        if counts(p):
            both[side][COUNTS.index("down" if p.down else "up")] += 1
        elif not tunnel and p.protocol == TCP and p.payload:
            both[side][COUNTS.index("down_bytes" if p.down else "up_bytes")] += p.payload
            out.stream_packets[p.down][side] += 1

    start, end = _place(trace.events, first), _place(trace.events, last)
    for e in trace.events[start : end + 1]:
        if isinstance(e, Packet) and e.uid == uid:
            add(0, e, e.us, e.wall)
    for p in near:
        us = p.us - soonest
        # What was sent is known packet by packet; a late one may leave after the last mark was counted. The rest by its time.
        if id(p) in kept or (first.us <= us <= last.us and (p.down or not counts(p))):
            add(1, p, us, first.wall + (us - first.us) // 1000)
    for second in range(max(out.seconds) + 1):
        out.seconds.setdefault(second, ([0] * 4, [0] * 4))
    out.seconds = dict(sorted(out.seconds.items()))
    out.why = _why(out, "packets" if tunnel else "datagrams")
    return out


def _place(events, one):
    return next(i for i, e in enumerate(events) if e is one)


def _why(b, what):
    why = []
    if b.left != b.counted:
        why.append(f"{b.counted - b.left} of {b.counted} {what} counted never left")
    engine, captured = b.total(0, 1), b.total(1, 1)
    if engine != captured:
        why.append(f"{captured} {what} came, {engine} counted")
    for count, words in ((2, "sent"), (3, "received")):
        engine, captured = b.total(0, count), b.total(1, count)
        if abs(captured - engine) * 100 > AGAIN * min(engine, captured):
            why.append(f"{captured} bytes {words} on connections, {engine} counted")
    return why


COLUMNS = ("session", "class", "seconds", "sent_counted", "sent_left", "sent_seconds", "sent_most", "received_counted", "received_came", "received_seconds", "received_most",
           "up_bytes_counted", "up_bytes_left", "up_bytes_seconds", "up_bytes_most", "down_bytes_counted", "down_bytes_came", "down_bytes_seconds", "down_bytes_most",
           "stream_sent_counted", "stream_sent_left", "stream_received_counted", "stream_received_came", "latest_ms", "in_all")


def cells(plan, b):
    """The session's row: for each count the engine's total, the capture's, in how many seconds they differ and by how much at the most."""
    out = [plan.session, plan.name, len(b.seconds)]
    for count in range(4):
        out += [b.total(0, count), b.total(1, count), *b.differ(count)]
    return out + [*b.stream_packets[0], *b.stream_packets[1], b.latest_ms, "; ".join(b.why) or "same"]


def by_second(b):
    """The lines of seconds.tsv: each second's counts, the engine's and the capture's."""
    yield ("second", *(f"{c}_{side}" for c in COUNTS for side in ("engine", "capture")))
    for second, (engine, captured) in b.seconds.items():
        yield (second, *(n for pair in zip(engine, captured) for n in pair))
