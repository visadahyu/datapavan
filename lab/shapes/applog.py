# SPDX-License-Identifier: Apache-2.0
"""The shell app's own log of what it sent (lab/shapes-app, ShapesLabLog): the source of a session's labels, and its match with
the packets a trace holds.

The log is text, tab-separated; its times are microseconds since the plan's start, on the clock that never jumps:

    shapes-log 1
    session NAME, plan SHA256 (of the plan's text), family FAMILY (who sent: "shell" on Android, "jvm" on the host)
    m US SIZE               a datagram a quarter second before the plan's start, and one after its end: where the log and a
                            trace meet, in a session without datagrams too. Their sizes come from the plan's hash
    clock WALL_MS BOOT_US   both clocks, read together: once at the plan's start, once at its end
    w US HELD SCREEN DOZE   the phone's state, each 1, 0 or - where there is no phone: whether the app held a wake lock, the screen
                            was on, Doze had begun; once at the plan's start, once at its end
    s US INDEX              the plan's INDEX-th p line (from 0) handed to its socket, the time read just before
    k US INDEX              left out: the app came to it more than LATE_MS late, as after a sleep of the phone
    f US INDEX WORD         the socket refused it
    r US CHANNEL SIZE       an answer the plan's reply line asked for
    q US CHANNEL WORD       such an answer that the socket refused
    a READY ASKED           when a recording was made ready, and when Android was asked to begin it, before its `o`
    o US SESSION            the app's recording began, by Android's own number of it (lab/shapes-recorder alone)
    i US SESSION 1|0|-      Android said that it gives this recording silence, sound, or neither: at its first chunk and at each change
    c US SESSION            it was closed
    n SESSION BYTES         how much it read in all
    x US WORD               a recording failed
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
# How far a recording's edges may be from the plan's, and Android's list of it from the app's own word.
RECORD_US = 1_000_000


class LogError(ValueError):
    """A log that is not whole, or not of this plan."""


@dataclass
class Recording:
    """One recording of the app's own, in us since the plan's start. `silenced`: (us, True, False or None) at each change."""

    session: int
    begun: int
    asked: int | None = None  # when Android was asked to begin it
    closed: int | None = None
    silenced: list = field(default_factory=list)
    read: int | None = None

    def heard(self):
        """[(from, to)] where Android gave it sound, by Android's own word: what the samples hold says nothing on an emulator."""
        out = []
        for k, (us, silent) in enumerate(self.silenced):
            until = self.silenced[k + 1][0] if k + 1 < len(self.silenced) else self.closed
            # The first word comes with the first chunk, a tenth of a second in: it holds from the beginning.
            if silent is False and until is not None:
                out.append((self.begun if k == 0 else us, until))
        return out


@dataclass
class Log:
    session: str = ""
    plan: str = ""
    family: str = ""
    marks: list = field(default_factory=list)  # (us, size)
    phone: list = field(default_factory=list)  # (wake lock, screen, Doze), each True, False or None
    refused: int = 0  # answers the socket refused
    clocks: list = field(default_factory=list)  # (wall ms, boot us)
    sent: list = field(default_factory=list)  # (us, index)
    late: list = field(default_factory=list)
    failed: list = field(default_factory=list)  # (us, index, word)
    replies: list = field(default_factory=list)  # (us, channel, size)
    received: dict = field(default_factory=dict)  # channel: (count, bytes)
    recordings: list = field(default_factory=list)
    unrecorded: list = field(default_factory=list)  # (us, word): recordings that failed


def parse(text):
    """The log in `text`."""
    log, lines, asked = Log(), text.split("\n"), None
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
                _, *state = v
                held, screen, doze = ({"0": False, "1": True, "-": None}[word] for word in state)
                log.phone.append((held, screen, doze))
            elif kind == "q":
                _, _, _ = v
                log.refused += 1
            elif kind in ("s", "k"):
                us, index = v
                (log.sent if kind == "s" else log.late).append((int(us), int(index)))
            elif kind == "f":
                us, index, word = v
                log.failed.append((int(us), int(index), word))
            elif kind == "r":
                us, channel, size = v
                log.replies.append((int(us), channel, int(size)))
            elif kind == "a":
                _, asked = map(int, v)
            elif kind == "o":
                us, session = v
                log.recordings.append(Recording(int(session), int(us), asked))
                asked = None
            elif kind in ("i", "c", "n"):
                session = int(v[0] if kind == "n" else v[1])
                one = next(r for r in reversed(log.recordings) if r.session == session)
                if kind == "i":
                    us, _, word = v
                    one.silenced.append((int(us), {"0": False, "1": True, "-": None}[word]))
                elif kind == "c":
                    us, _ = v
                    one.closed = int(us)
                else:
                    _, size = v
                    one.read = int(size)
            elif kind == "x":
                us, word = v
                log.unrecorded.append((int(us), word))
            elif kind == "d":
                channel, count, size = v
                log.received[channel] = (int(count), int(size))
            else:
                raise LogError(f"not a line of a log: {line}")
    except (ValueError, TypeError, KeyError, StopIteration) as e:
        raise LogError(f"not a line of a log: {line}") from e
    if not (log.session and log.plan and log.family) or len(log.clocks) != 2 or [m[0] > 0 for m in log.marks] != [False, True] or len(log.phone) != 2:
        raise LogError("without its session, plan, family, both clocks, both marks or both states of the phone")
    return log


def check(log, plan):
    """Refuses a log that is not this plan's, or that does not account for each of the app's sends once."""
    if log.session != plan.session or log.plan != plan.sha256():
        raise LogError("the log is of another plan")
    if len(set(log.phone)) > 1:
        raise LogError("the phone's state changed within the session: the wake lock, the screen or Doze")
    if [size for _, size in log.marks] != mark_sizes(log.plan):
        raise LogError("marks of another size")
    told = sorted([i for _, i in log.sent] + [i for _, i in log.late] + [i for _, i, _ in log.failed])
    if told != [i for i, s in enumerate(plan.sends) if s.side == plans.APP]:
        raise LogError("the log leaves out some of the plan's sends, or tells one twice")
    if log.unrecorded or len(log.recordings) != len(plan.records) or any(r.closed is None for r in log.recordings):
        raise LogError(f"{len(log.recordings)} recordings of the plan's {len(plan.records)}" + "".join(f", {word}" for _, word in log.unrecorded))
    for r, (at, lasts) in zip(log.recordings, plan.records):
        if abs(r.begun - at) > RECORD_US or abs(r.closed - at - lasts) > RECORD_US:
            raise LogError("a recording a second or more off its plan")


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
    the app sent that the trace lacks. `resent`: the share of the bytes on connections that came more than once. `problems`: words, empty where they fit."""

    offset_us: int
    lag_us: int
    datagrams: int
    problems: list
    uncounted: int = 0
    resent: float = 0.0


def datagrams_of(log, plan):
    """(us, size) of each datagram the log says was sent, the marks and the answers among them, in order."""
    return sorted(log.marks + [(us, plan.sends[i].size) for us, i in log.sent if plan.sends[i].channel == "u"] + [(us, size) for us, _, size in log.replies])


def match(log, plan, trace, uid):
    """Sets the log beside the packets of `uid` in `trace`, which may hold other sessions. Every datagram in the trace between the
    marks is one the app sent, with its size, in order. One the app sent may be missing: on its direct path the engine
    counts a datagram once its socket took it, and one that found the socket full it drops uncounted. What it wrote on a connection is there by its bytes, since TCP cuts and joins writes and may send again. Sends left out or
    refused are no misfit: the log says they were not made, and the label is cut there."""
    problems, wanted = [], datagrams_of(log, plan)
    up = [p for p in trace.events if isinstance(p, Packet) and p.uid == uid and not p.down and p.payload]
    datagrams = [p for p in up if p.protocol == UDP]
    streams = sorted((us, plan.sends[i].size, plan.sends[i].channel) for us, i in log.sent if plan.sends[i].channel != "u")
    found = between_marks(wanted, datagrams)
    if found is None:
        return Match(0, 0, 0, problems + ["the datagrams of the log are not in the trace"])
    uncounted, pairs = len(wanted) - len(found), list(zip(wanted, found))
    if uncounted:
        pairs = [(wanted[0], found[0]), (wanted[-1], found[-1])]
    lags = [p.us - us for (us, _), p in pairs]
    offset = int(statistics.median(lags))
    resent = 0.0
    if streams:
        misfit, resent = _streams(streams, [p for p in up if p.protocol == TCP], offset, plan.seconds)
        problems += misfit
    return Match(offset, max(lags) - min(lags), len(found), problems, uncounted, resent)


def between_marks(wanted, datagrams, slack_us=SLACK_US):
    """The trace's datagrams from the session's first mark to its last, each one of `wanted`, in order, some of them left out; or
    None. The marks stand as far apart in both, within `slack_us`: another datagram may have a mark's size."""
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
                if abs(q.us - first.us - apart) <= slack_us:
                    return found
                break
    return None


def _streams(writes, packets, offset, seconds):
    """What does not fit of the bytes written on connections, in words, and the share of them sent again: TCP sends again what was
    lost, which a condition with loss is there to make, so up to a quarter more fits and is told. TLS makes a record of each write,
    or of each 16 KB of it."""
    packets = [p for p in packets if -400_000 <= p.us - offset <= seconds * 1_000_000 + 900_000]
    records = sum(-(-size // 16384) for _, size, channel in writes if channel == "s")
    written = sum(size for _, size, _ in writes) + TLS_RECORD * records
    most = written + TLS_PADDING * records
    carried = sum(p.payload for p in packets)
    if carried < written:
        return [f"at least {written} bytes written on connections, {carried} in the trace"], 0.0
    if carried > most * 1.25 + 200:
        return [f"at most {most} bytes written on connections, {carried} in the trace: another connection's, or most sent again"], 0.0
    return [], max(0.0, (carried - most) / most)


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
    failed = len(log.failed) + log.refused
    received = received_share(log, plan)
    shares = [("left out for lateness", len(log.late) / due if due else 0, 0.01), ("failed", failed / due if due else float(failed > 0), 0),
              ("not counted", fit.uncounted / due if due else float(fit.uncounted > 0), 0), ("not received", 0 if received is None else 1 - received, 0.01)]
    return [f"{share:.1%} {words}" for words, share, most in shares if share > most]


def behind_ms(log, plan, share=0.95):
    """How late the app came to its sends, in ms: all but one in twenty no later than this. A send up to LATE_MS late goes out at
    once, in a small burst after a pause, and is no line of its own in the log."""
    late = sorted(us - plan.sends[i].us for us, i in log.sent)
    return round(late[min(len(late) - 1, int(share * len(late)))] / 1000, 1) if late else 0.0


def label(log, plan, fit, uid, files, condition=None, split=None, by=None):
    """The session's label for scoring.py, its times moved to the trace's clock by the match. The split is the plan's pool. What the phone
    said of itself is a condition: nobody types it."""
    ms = lambda us: max(0, (us + fit.offset_us) // 1000)
    held, screen, doze = log.phone[0] if log.phone else (None, None, None)
    phone = {**({"awake": "yes"} if held else {}), **({} if screen is None else {"screen": "on" if screen else "off"}), **({"doze": "yes"} if doze else {})}
    received = received_share(log, plan)
    return {
        "format": 3, "session": plan.session, "class": plan.name, "split": split or plan.made["pool"], "family": log.family,
        "condition": {**plan.detail, **phone, **(condition or {})}, "made": plan.made, "plan": plan.sha256(), "uid": uid,
        "from_ms": ms(0), "to_ms": ms(plan.seconds * 1_000_000),
        "steady_ms": [[ms(a), ms(b)] for a, b in intervals(log, plan, plans.STEADY)],
        "audio_ms": [[ms(a), ms(b)] for a, b in intervals(log, plan, plans.AUDIO)],
        "sends": {"made": len(log.sent), "late": len(log.late), "failed": len(log.failed) + log.refused, "uncounted": fit.uncounted,
                  "received_pm": None if received is None else int(received * 1000), "resent_pm": round(fit.resent * 1000),
                  "lag_ms": round(fit.lag_us / 1000, 1), "behind_ms": behind_ms(log, plan)},
        "by": {"engine": "-", "sender": "-", "tools": "-", **(by or {})}, "beside": None, "files": files,
    }
