# SPDX-License-Identifier: Apache-2.0
"""The shell app's own log of what it sent (lab/shapes-app, ShapesLabLog): the source of a session's labels, and its match with
the packets a trace holds.

The log is text, tab-separated; its times are microseconds since the plan's start, on the clock that never jumps:

    shapes-log 1
    session NAME, plan SHA256 (of the plan's text), family FAMILY (who sent: "shell" on Android, "jvm" on the host)
    m US SIZE               a datagram a quarter second before the plan's start, and one after its end: where the log and a
                            trace meet, in a session without datagrams too. Their sizes come from the plan's hash
    clock WALL_MS BOOT_US   both clocks, read together: once at the plan's start, once at its end
    w US HELD               whether the app held a wake lock, 1 or 0: once at the plan's start, once at its end
    s US INDEX              the plan's INDEX-th p line (from 0) handed to its socket, the time read just before
    k US INDEX              left out: the app came to it more than LATE_MS late, as after a sleep of the phone
    f US INDEX WORD         the socket refused it
    r US CHANNEL SIZE       an answer the plan's reply line asked for
    d CHANNEL COUNT BYTES   what the app received on a channel, up to the second mark
    end LINES               the lines before it

A label comes from what was sent, not from what the plan wanted: a session whose phone slept has its label cut there.
"""
import statistics
from dataclasses import dataclass, field, replace

import plans
from tracefile import TCP, UDP, Packet, Trace

LATE_MS = 200
# Sends that stand for one label within this many ms of each other are one interval of it. Steady ones come at most 100 ms
# apart; frames of a silence each 400 ms, which carry audio still but are not steady.
JOIN_MS = {plans.STEADY: 250, plans.AUDIO: 1000}
# What TLS 1.3 adds to a record: its header (5), content type (1) and tag (16), and what the host's Java pads it with (16).
TLS_RECORD, TLS_PADDING = 22, 16
# How much longer after its send one mark may be counted than the other: Android may be asked first whose the socket is.
SLACK_US = 2_000_000


class LogError(ValueError):
    """A log that is not whole, or not of this plan."""


@dataclass
class Log:
    session: str = ""
    plan: str = ""
    family: str = ""
    marks: list = field(default_factory=list)  # (us, size)
    awake: list = field(default_factory=list)  # (us, held)
    clocks: list = field(default_factory=list)  # (wall ms, boot us)
    sent: list = field(default_factory=list)  # (us, index)
    late: list = field(default_factory=list)
    failed: list = field(default_factory=list)  # (us, index, word)
    replies: list = field(default_factory=list)  # (us, channel, size)
    received: dict = field(default_factory=dict)  # channel: (count, bytes)


def parse(text):
    """The log in `text`."""
    log, lines = Log(), text.split("\n")
    if lines[0] != "shapes-log\t1" or lines[-1] != "" or lines[-2] != f"end\t{len(lines) - 2}":
        raise LogError("not a whole version-1 log")
    try:
        for line in lines[1:-2]:
            kind, *v = line.split("\t")
            if kind in ("session", "plan", "family") and not getattr(log, kind):
                value, = v
                setattr(log, kind, value)
            elif kind == "clock":
                wall, boot = v
                log.clocks.append((int(wall), int(boot)))
            elif kind == "m":
                us, size = v
                log.marks.append((int(us), int(size)))
            elif kind == "w":
                us, held = v
                log.awake.append((int(us), {"0": False, "1": True}[held]))
            elif kind in ("s", "k"):
                us, index = v
                (log.sent if kind == "s" else log.late).append((int(us), int(index)))
            elif kind == "f":
                us, index, word = v
                log.failed.append((int(us), int(index), word))
            elif kind == "r":
                us, channel, size = v
                log.replies.append((int(us), channel, int(size)))
            elif kind == "d":
                channel, count, size = v
                log.received[channel] = (int(count), int(size))
            else:
                raise LogError(f"not a line of a log: {line}")
    except (ValueError, TypeError, KeyError) as e:
        raise LogError(f"not a line of a log: {line}") from e
    if not (log.session and log.plan and log.family) or len(log.clocks) != 2 or [m[0] > 0 for m in log.marks] != [False, True] or len(log.awake) != 2:
        raise LogError("without its session, plan, family, both clocks, both marks or both words on the wake lock")
    return log


def check(log, plan):
    """Refuses a log that is not this plan's, or that does not account for each of the app's sends once."""
    if log.session != plan.session or log.plan != plan.sha256():
        raise LogError("the log is of another plan")
    if len({held for _, held in log.awake}) > 1:
        raise LogError("a wake lock held for a part of the session")
    if [size for _, size in log.marks] != mark_sizes(log.plan):
        raise LogError("marks of another size")
    told = sorted([i for _, i in log.sent] + [i for _, i in log.late] + [i for _, i, _ in log.failed])
    if told != [i for i, s in enumerate(plan.sends) if s.side == plans.APP]:
        raise LogError("the log leaves out some of the plan's sends, or tells one twice")


def mark_sizes(sha256):
    """The sizes of the two marks of a session whose plan has this hash: no other session in one trace has both."""
    return [100 + int(sha256[at : at + 4], 16) % 1000 for at in (0, 4)]


def intervals(log, plan, tag):
    """Where the label `tag` held, in us since the plan's start: from the first to the last send of each run."""
    out = []
    for us in sorted(us for us, i in log.sent if plan.sends[i].tags & tag):
        if out and us - out[-1][1] <= JOIN_MS[tag] * 1000:
            out[-1][1] = us
        else:
            out.append([us, us])
    return [(a, b) for a, b in out if b > a]


@dataclass
class Match:
    """How the log and the trace fit. `offset_us`: a datagram's time in the trace less its send's in the log, the median.
    `lag_us`: how much later than the soonest of them the latest datagram was counted; with some not counted it cannot be told
    which, and both are the two marks' alone. `datagrams`: how many were matched, the marks among them. `uncounted`: how many
    the app sent that the trace lacks. `problems`: words, empty where they fit."""

    offset_us: int
    lag_us: int
    datagrams: int
    problems: list
    uncounted: int = 0


def match(log, plan, trace, uid):
    """Sets the log beside the packets of `uid` in `trace`, which may hold other sessions. Every datagram in the trace between the
    marks is one the app sent, with its size, in order. One the app sent may be missing: on its direct path the engine
    counts a datagram once its socket took it, and one that found the socket full it drops uncounted. What it wrote on a connection is there by its bytes, since TCP cuts and joins writes and may send again. Sends left out or
    refused are no misfit: the log says they were not made, and the label is cut there."""
    problems = []
    wanted = sorted(log.marks + [(us, plan.sends[i].size) for us, i in log.sent if plan.sends[i].channel == "u"] + [(us, size) for us, _, size in log.replies])
    up = [p for p in trace.events if isinstance(p, Packet) and p.uid == uid and not p.down and p.payload]
    datagrams = [p for p in up if p.protocol == UDP]
    streams = sorted((us, plan.sends[i].size, plan.sends[i].channel) for us, i in log.sent if plan.sends[i].channel != "u")
    found = _between_marks(wanted, datagrams)
    if found is None:
        return Match(0, 0, 0, problems + ["the datagrams of the log are not in the trace"])
    uncounted, pairs = len(wanted) - len(found), list(zip(wanted, found))
    if uncounted:
        pairs = [(wanted[0], found[0]), (wanted[-1], found[-1])]
    lags = [p.us - us for (us, _), p in pairs]
    offset = int(statistics.median(lags))
    if streams:
        problems += _streams(streams, [p for p in up if p.protocol == TCP], offset, plan.seconds)
    return Match(offset, max(lags) - min(lags), len(found), problems, uncounted)


def _between_marks(wanted, datagrams):
    """The trace's datagrams from the session's first mark to its last, each one of `wanted`, in order, some of them left out; or
    None. The marks stand as far apart in both, within SLACK_US: another datagram may have a mark's size."""
    sizes, apart = [size for _, size in wanted], wanted[-1][0] - wanted[0][0]
    for at, first in enumerate(datagrams):
        if first.payload != sizes[0]:
            continue
        place, found = 0, []
        for q in datagrams[at : at + len(sizes)]:
            # Each takes the next of its size: that finds an order where there is one.
            while place < len(sizes) and sizes[place] != q.payload:
                place += 1
            if place == len(sizes):
                break
            found.append(q)
            place += 1
            if place == len(sizes):
                if abs(q.us - first.us - apart) <= SLACK_US:
                    return found
                break
    return None


def _streams(writes, packets, offset, seconds):
    """What does not fit of the bytes written on connections, in words. TLS makes a record of each write, or
    of each 16 KB of it."""
    packets = [p for p in packets if -400_000 <= p.us - offset <= seconds * 1_000_000 + 900_000]
    records = sum(-(-size // 16384) for _, size, channel in writes if channel == "s")
    written = sum(size for _, size, _ in writes) + TLS_RECORD * records
    most = written + TLS_PADDING * records
    carried = sum(p.payload for p in packets)
    if carried < written:
        return [f"at least {written} bytes written on connections, {carried} in the trace"]
    if carried > most * 1.01 + 200:
        return [f"at most {most} bytes written on connections, {carried} in the trace: sent again, or another connection's"]
    return []


def within(trace, fit, plan, before_ms=2000):
    """The part of `trace` that holds the session, from a little before its start to its end, as a trace of its own, and the match
    moved to it. A run's one trace holds many sessions; what the clock or the engine did in another one's time is not this one's."""
    first, last = fit.offset_us - before_ms * 1000, fit.offset_us + plan.seconds * 1_000_000
    events = [e for e in trace.events if first <= e.us < last]
    if not events:
        return trace, fit
    base, wall = events[0].us, events[0].wall
    return (Trace(wall, trace.boot_us + base, [replace(e, us=e.us - base) for e in events], trace.dropped, trace.synthetic),
            replace(fit, offset_us=fit.offset_us - base))


def received_share(log, plan):
    """The least share, over the channels, of the bytes the peer had to send that the app received; None where it had none."""
    due = {}
    for s in plan.sends:
        if s.side == plans.PEER:
            due[s.channel] = due.get(s.channel, 0) + s.size
    return min((log.received.get(channel, (0, 0))[1] / size for channel, size in due.items()), default=None)


def shortfalls(log, plan, fit):
    """Why a session that fits is not a whole one, in words; empty where it is: what was not sent, counted or received is what
    a phone or a computer too busy for its class leaves out, and then the class did not happen."""
    due = len(log.sent) + len(log.late) + len(log.failed)
    received = received_share(log, plan)
    shares = [("left out for lateness", len(log.late) / due if due else 0, 0.01), ("failed", len(log.failed) / due if due else 0, 0),
              ("not counted", fit.uncounted / due if due else fit.uncounted, 0), ("not received", 0 if received is None else 1 - received, 0.01)]
    return [f"{share:.1%} {words}" for words, share, most in shares if share > most]


def label(log, plan, fit, split, uid, files, condition=None):
    """The session's label for scoring.py, its times moved to the trace's clock by the match. A wake lock is a condition."""
    ms = lambda us: max(0, (us + fit.offset_us) // 1000)
    return {
        "format": 1, "session": plan.session, "class": plan.name, "split": split, "family": log.family,
        "condition": {**plan.detail, **({"awake": "yes"} if log.awake and log.awake[0][1] else {}), **(condition or {})}, "uid": uid, "from_ms": ms(0), "to_ms": ms(plan.seconds * 1_000_000),
        "steady_ms": [[ms(a), ms(b)] for a, b in intervals(log, plan, plans.STEADY)],
        "audio_ms": [[ms(a), ms(b)] for a, b in intervals(log, plan, plans.AUDIO)],
        "sends": {"made": len(log.sent), "late": len(log.late), "failed": len(log.failed), "uncounted": fit.uncounted}, "files": files,
    }
