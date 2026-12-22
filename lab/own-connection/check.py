#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Checks a run of BH7's spike (lab/own-connection/run.sh): whether what Datapavan Advanced's engine sees of an app's
connections lets the product state that the app kept one of its own open in the background, with its destination, how long,
its rhythm and its bytes, and whether what is not such a connection is never stated (DESIGN §13.3, BH7).

    lab/own-connection/check.py DIR             the run's files read, its summary printed and kept (summary.txt, readings.tsv)
    lab/own-connection/check.py --roles         the apps of the run, one per line: NAME HOLD EXEMPT NOTIFY KEY=VALUE...
    lab/own-connection/check.py --night         the night's phases, one per line: NAME SECONDS WAKE (when, in seconds, the
                                                lab's broadcast wakes the app built for push, 0 for never)
    lab/own-connection/check.py --matrix ASKED  the workflow's versions, from the table of images: ASKED is one version or "all";
                                                empty, those of a line "Connection-spike-versions: 10 12" in the commit
                                                message on stdin, or all
    lab/own-connection/check.py --sample        a line of states.tsv from what run.sh reads of the device, on stdin
    lab/own-connection/check.py --own-log UIDS  a filter for the lab's phone: of the log's lines on stdin (log-json), those of
                                                these UIDs ("A/B/C") alone
    lab/own-connection/check.py --own-trace UIDS   the same for one of the trace's files, bytes in and bytes out
    lab/own-connection/check.py --self-test     a made-up night passes, and each expectation below, broken once, fails by its
                                                own name

What is judged is the engine's view alone: the connection log's records (log-json) and the engine's burst trace, which holds
the time and size of each count of an app's bytes. The truth is the lab server's own log.

THE RULE, made before the first run and corrected after it and after the second (runs 51005703202 and 51026102324; the record
says what it was each time). Of one app and one destination (its name and port), at one moment:

  - an *exchange* is the bytes of one connection less than 5 s apart; the one that ends the connection is none (corrected);
  - a connection is *kept* when, while the app was not in use (ADR 0046: with its notification, or in the background), it
    carried at least 3 exchanges in which the app sent something, each begun 10 s or more after the connection opened; half
    of them at most 2 kB, both ways together; and it was quiet for nine tenths of the time from the first to the last;
  - its *rhythm* is the gap between exchanges, to within a tenth, that fills the most time, where it came at least twice and
    fills half of the time or more; else it has none;
  - the app *kept a connection of its own open* when its kept connections there lasted 10 minutes together, each from its
    opening, or from when the app was no longer in use, to its last such exchange, never to the moment of the reading. They
    are taken together only where one rhythm runs through them. Without one, a connection must last the 10 minutes alone, and the
    server must have begun at least 2 of its exchanges: that parts messages from a client's requests, which the app begins.

A connection on which the app sent nothing, and only its TCP stack did, is told apart by the log's own counts: the tunnel's
packets without a byte of the app's.

Judged, each by its name; a version passes only if all hold:

    log       each connection the server had is one flow of the log, of its app, under its name, with its start and its end;
              where the server gave the app up as silent, the log may hold it open longer, which is told and not judged
    stated    at each reading, every five minutes, an app whose connection the server saw kept is stated, under its name; and
              one whose connection the server did not see kept is not
    length    how long it is stated to have been open is what the server saw, to within a minute or 5 %
    rhythm    the rhythm stated is the one the app was set to, to within 2 s or 5 %
    size      the bytes stated for one exchange are those the app's own frames make in TLS
    first     how many exchanges are stated to have been begun by the server is what its own log says, to within one
    never     the app built for push, the poller, the download, the stream, the connection left idle and the client that asks
              now and then and lets its connection go: stated at no reading
    stack     the connection kept by TCP's keep-alive alone is not stated by the app's bytes, and the log's packets give its
              time and its rhythm, to within a fifth
    push      an app's call finds the app that declares Google's components, and each other push service's, and no other
    exempt    an app's call tells which of the lab's apps the run exempted from battery optimisation, before and after
    service   an app with usage access reads which of the lab's apps ran a foreground service

Exit: 0 passes, 1 fails, 2 the run is not whole, so that the version is not judged.
"""
import argparse
import bisect
import collections
import importlib.util
import json
import pathlib
import re
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("bursttrace", ROOT / "scripts/real-apps/bursttrace.py")
bursttrace = importlib.util.module_from_spec(spec)
sys.modules["bursttrace"] = bursttrace
spec.loader.exec_module(bursttrace)

PACKAGE = "org.visadahyu.lab.connfixture"
Role = collections.namedtuple("Role", "name kind hold exempt notify asked")


def role(name, kind, hold, exempt=False, notify=False, **asked):
    return Role(name, kind, hold, exempt, notify, asked)


# Every app of the run. `own` keeps a connection by messages of its own, `stack` by TCP's keep-alive alone; `never` looks like it
# and is not; `told` is the rule's edge, told and not judged: a poller whose server keeps its connection does keep one.
ROLES = [
    role("fgs", "own", "fgs", notify=True, do="ws", beat="ping", every=30, quiet=100, drop=420),
    role("fgsx", "own", "fgs", exempt=True, do="ws", beat="message", every=60, quiet=190, push=1),
    role("none", "own", "none", do="ws", beat="ping", every=30, quiet=100),
    role("nonex", "own", "none", exempt=True, do="ws", beat="ping", every=30, quiet=100),
    role("svcx", "own", "service", exempt=True, do="ws", beat="empty", every=240, quiet=730),
    # A messenger with no sign of life of its own: the server speaks at these uneven seconds, and the app answers.
    role("irregular", "own", "fgs", do="ws", beat="none",
         says="35.160.208.518.540.635.895.965.1365.1420.1570.1950.1981.2191.2309.2599.2684.2859.3199.3261.3501.3530.3635"),
    role("stack", "stack", "fgs", do="stack", every=30),
    role("pollk", "told", "fgs", do="poll", every=180, size=300),
    role("push", "never", "none", do="fetch", size=2000),
    role("poll", "never", "fgs", do="poll", every=180, idle=75, size=2000),
    role("download", "never", "fgs", do="download", pace=8000),
    role("stream", "never", "fgs", do="stream", every=10, size=160000),
    role("idle", "never", "fgs", do="idle", idle=660, again=60, size=2000),
    # An HTTP client's connection in ordinary use, by the seconds of its requests: Google Play services' own of the first run on
    # Android 10, which the rule then stated. The client ends it after five minutes with nothing to ask.
    role("pool", "never", "fgs", do="pool", asks="0.11.16.24.44.71.96.137.254_0.18.61.130.264.458", leaves=300, again=60, size=400),
]
BY_NAME = {r.name: r for r in ROLES}
# What one sign of life makes in TLS 1.3, as (sent, received): a frame's 2 bytes and its text, 4 more for the app's mask, and
# 22 of the record (RFC 8446, 5.2: 5 of header, 1 of type, 16 of tag). `none` is the server's message and the app's receipt.
BEATS = {"ping": (28, 24), "empty": (28, 24), "message": (45, 39), "none": (44, 68)}

# A night in an hour: (phase, seconds, when the app built for push is woken). Doze's own times are hours; run.sh forces each step.
NIGHT = [("screen-off", 360, 180), ("light", 600, 300), ("light-window", 75, 0), ("deep", 900, 450), ("deep-window", 90, 0),
         ("deep-again", 720, 360), ("awake", 240, 120)]
# What `dumpsys deviceidle` must say in this share of a phase's samples for the phase to be what it is called. Forcing light
# Doze does not hold back its own windows, which its alarm opens after some minutes (DeviceIdleController, android15-release).
STATES = {"light": ("light", "IDLE", 0.5), "deep": ("deep", "IDLE", 0.8), "deep-again": ("deep", "IDLE", 0.8)}

JUDGED = ["log", "stated", "length", "rhythm", "size", "first", "never", "stack", "push", "exempt", "service"]
# The components of each push service that fixture/push and fixture/pushes declare (fixture/src/.../ConnReader.java asks for them).
GOOGLE = {("service", "com.google.firebase.MESSAGING_EVENT"), ("receiver", "com.google.android.c2dm.intent.RECEIVE")}
OTHERS = {("service", a) for a in ("com.huawei.push.action.MESSAGING_EVENT", "com.hihonor.push.action.MESSAGING_EVENT",
                                   "com.heytap.mcs.action.RECEIVE_MCS_MESSAGE", "com.heytap.msp.push.RECEIVE_MCS_MESSAGE",
                                   "org.unifiedpush.android.connector.PUSH_EVENT")} | {
          ("receiver", a) for a in ("org.unifiedpush.android.connector.MESSAGE", "com.xiaomi.mipush.RECEIVE_MESSAGE",
                                    "com.vivo.pushclient.action.RECEIVE", "com.amazon.device.messaging.intent.RECEIVE")}

# The rule's numbers.
GAP = 5_000
OPENING = 10_000
EXCHANGES = 3
SMALL = 2_048
QUIET = 0.9
KEPT = 600_000
SAME = 0.1
FILLS = 0.5
TIMES = 2
BEGUN = 2

GRACE = 30_000  # ADR 0046's "in use" grace after an app left the screen.
EVERY = 300_000  # A reading of the rule each five minutes.
LINGER = 30_000  # The engine writes a TCP flow's last record 30 s after its relay ended (Limits::close_linger).
WALKS_BACK = 120_000  # How far the engine puts a quiet stretch in its app's new state (ADR 0046, "How it is built"; WINDOW).
QUARTER = 900_000  # The engine cuts every record at the wall clock's quarter hours (SEGMENT_MS).
ALERTS = (23, 24, 31)  # TLS's closing alert, whole in its record: ChaCha20 in 1.2, 1.3, and AES-GCM in 1.2.
NOT_IN_USE = (2, 3)  # LogRecord's states: with its notification, in the background.
PROBE = 52  # A TCP keep-alive in the tunnel: 20 bytes of IP, 20 of TCP, 12 of its timestamps.


class NotWhole(Exception):
    """The run does not hold what the check needs."""


# --- The rule ---------------------------------------------------------------------------------------------------------

Exchange = collections.namedtuple("Exchange", "start end up down first")
Statement = collections.namedtuple("Statement", "name port ms connections exchanges rhythm fills size begun states")


class Flow:
    """One connection as the engine saw it: its log records and the trace's events."""

    def __init__(self, uid, ident):
        self.uid, self.ident, self.segments, self.events = uid, ident, [], []
        self.name, self.port, self.protocol, self.ended = "", 0, 6, False

    def close(self):
        self.segments.sort()
        # By time alone: within a millisecond the order is the engine's own, which says who spoke first.
        self.events.sort(key=lambda e: e[0])
        self.start, self.end = self.segments[0][0], max(s[1] for s in self.segments)
        self.starts = [s[0] for s in self.segments]
        self.exchanges = exchanges(self.events)
        # The connection's end takes bytes of its own (TLS's closing alert): no sign that the app keeps it. The engine knows a
        # relay's end; the log's last record may end up to LINGER after it. So here it is the last exchange of a connection
        # that ended with it, or, within LINGER of the record's end, one in which the app sent an alert's bytes and no more.
        if self.ended and self.exchanges:
            after, last = self.end - self.exchanges[-1].end, self.exchanges[-1]
            if after <= GAP or (after <= LINGER and last.up in ALERTS):
                self.exchanges.pop()

    def state(self, at):
        """The app's state at a moment, by the record that holds it: 0 for none."""
        i = bisect.bisect_right(self.starts, at) - 1
        return self.segments[i][2] if i >= 0 else 0


def exchanges(events):
    """The events (time, received or not, bytes) of one connection, those less than GAP apart together."""
    found, last = [], None
    for at, down, size in events:
        if last is None or at - last >= GAP:
            found.append([at, at, 0, 0, "server" if down else "app"])
        found[-1][1] = at
        found[-1][3 if down else 2] += size
        last = at
    return [Exchange(*e) for e in found]


def kept(flow, at):
    """The connection's inner exchanges and the time it was kept by the moment `at`, as (from, to, exchanges); None where the
    rule does not call it kept."""
    inner = [e for e in flow.exchanges if e.end <= at and e.up > 0 and e.start >= flow.start + OPENING and flow.state(e.start) in NOT_IN_USE]
    if len(inner) < EXCHANGES or median([e.up + e.down for e in inner]) > SMALL:
        return None
    if sum(e.end - e.start for e in inner) > (1 - QUIET) * (inner[-1].end - inner[0].start):
        return None
    begun = next(s[0] for s in flow.segments if s[2] in NOT_IN_USE)
    return max(flow.start, begun), inner[-1].end, inner


def rhythm(chains):
    """The gap, to within a tenth, that came twice or more and fills the most of the time between the exchanges, as (gap, the
    share it fills): one long pause is no rhythm."""
    gaps = [b.start - a.start for chain in chains for a, b in zip(chain, chain[1:])]
    best = (0, 0.0)
    for gap in gaps:
        near = [g for g in gaps if abs(g - gap) <= max(1000, SAME * gap)]
        if len(near) >= TIMES and sum(near) / sum(gaps) > best[1]:
            best = (median(near), sum(near) / sum(gaps))
    return best


def stated(flows, at):
    """What the rule states of one app's connections by the moment `at`: one statement for each destination it kept."""
    by_place = collections.defaultdict(list)
    for flow in flows:
        if flow.protocol == 6 and flow.start <= at and (found := kept(flow, at)):
            by_place[flow.name, flow.port].append((flow, *found))
    out = []
    for (name, port), those in by_place.items():
        gap, fills = rhythm([chain for *_, chain in those])
        if fills < FILLS:
            those = [t for t in those if t[2] - t[1] >= KEPT and begun_by_server(t[3]) >= BEGUN]
        ms = sum(to - begun for _, begun, to, _ in those)
        if ms < KEPT:
            continue
        inner = [e for *_, chain in those for e in chain]
        size = collections.Counter((e.up, e.down) for e in inner).most_common(1)[0][0]
        out.append(Statement(name, port, ms, len(those), len(inner), gap if fills >= FILLS else None, fills, size, begun_by_server(inner),
                             collections.Counter(flow.state(e.start) for flow, _, _, chain in those for e in chain)))
    return out


def begun_by_server(inner):
    return sum(e.first == "server" for e in inner)


def by_stack(flows, at):
    """The time a connection was open with no byte of the app's and packets all the same, and the packets the app sent, by
    the log's records alone: (milliseconds, packets)."""
    ms = packets = 0
    for flow in flows:
        for start, end, state, up, down, wire_up, _ in flow.segments:
            if state in NOT_IN_USE and end <= at and up == down == 0 and wire_up >= EXCHANGES * PROBE:
                ms += end - start
                packets += wire_up / PROBE
    return ms, packets


def median(values):
    ordered = sorted(values)
    return ordered[len(ordered) // 2]


# --- Reading the run's files ------------------------------------------------------------------------------------------

Conn = collections.namedtuple("Conn", "role number opened closed why beats pushes gets")


class Run:
    def __init__(self, folder):
        self.folder = pathlib.Path(folder)
        self.info, self.uids = {}, {}
        for line in self.read("run.txt").splitlines():
            words = line.split()
            if words[:1] == ["uid"] and len(words) == 3:
                self.uids[words[1]] = int(words[2])
            elif words:
                self.info[words[0]] = " ".join(words[1:])
        if "ended" not in self.info:
            raise NotWhole("the run stopped before its end (run.log says where)")
        if missing := [r.name for r in ROLES if r.name not in self.uids]:
            raise NotWhole(f"no UID of {', '.join(missing)}")
        self.phases = [(w[0], int(w[1]) * 1000, int(w[2]) * 1000) for w in (line.split() for line in self.read("phases.tsv").splitlines()) if len(w) == 3]
        if [p[0] for p in self.phases] != [p[0] for p in NIGHT]:
            raise NotWhole(f"the night's phases are not whole: {', '.join(p[0] for p in self.phases) or 'none'}")
        # When the last app was sent from the screen, with ADR 0046's grace; each app's own time is its fixture's to say.
        self.background = int(self.info["background"]) + GRACE
        self.night = (self.phases[0][1], self.phases[-1][2])
        self.samples = [w for w in (line.split("\t") for line in self.read("states.tsv").splitlines()) if len(w) >= 4]
        self.server()
        self.engine()
        self.said()

    def read(self, name):
        path = self.folder / name
        if not path.is_file():
            raise NotWhole(f"{name} is missing")
        return path.read_text(encoding="utf-8", errors="replace")

    def server(self):
        """The server's connections, its clock moved to the device's by what each app said of the time as it asked."""
        lines = [json.loads(line) for line in self.read("server.jsonl").splitlines()]
        apart = [r["t"] - r["at"] for r in lines if r["what"] == "open" and r["at"]]
        if not apart:
            raise NotWhole("no app reached the lab's server")
        self.apart = median(apart)
        if max(apart) - min(apart) > 20_000:
            raise NotWhole(f"the device's clock moved during the run ({min(apart)} to {max(apart)} ms from the server's)")
        self.conns, now = collections.defaultdict(list), {}
        for r in lines:
            at, key = r["t"] - self.apart, (r["role"], r["conn"])
            if r["what"] == "open":
                now[key] = Conn(*key, at, [None], [""], [], [], [])
                self.conns[r["role"]].append(now[key])
            elif key in now:
                conn = now[key]
                if r["what"] == "closed" and r["why"] != "server-stopped":
                    conn.closed[0], conn.why[0] = at, r["why"]
                elif r["what"] in ("beat", "push", "get"):
                    {"beat": conn.beats, "push": conn.pushes, "get": conn.gets}[r["what"]].append(at)

    def engine(self):
        flows = {}
        for r in map(json.loads, self.read("log-night.jsonl").splitlines()):
            if r["kind"] != "segment" or r["uid"] is None:
                continue
            flow = flows.setdefault(r["flow"], Flow(r["uid"], r["flow"]))
            flow.segments.append((r["start"], r["end"], r["state"], r["up"], r["down"], r["wireUp"], r["wireDown"]))
            flow.name, flow.port, flow.protocol = r["name"] or flow.name or r["address"], r["port"], r["protocol"]
            flow.ended = flow.ended or not r["continues"]
        files = sorted(self.folder.glob("trace-*.bin"), key=lambda p: int(re.sub(r"\D", "", p.stem)))
        if not files:
            raise NotWhole("the engine's trace is missing")
        try:
            trace = bursttrace.read(f.read_bytes() for f in files)
        except bursttrace.TraceError as e:
            raise NotWhole(f"the engine's trace cannot be read: {e}") from e
        if trace.dropped:
            raise NotWhole(f"the engine's trace dropped {trace.dropped} counts")
        if len(trace.epochs) != 1:
            raise NotWhole("the engine started anew during the run, so its flows' numbers do not join the log's")
        for e in trace.events:
            if e.flow in flows:
                flows[e.flow].events.append((trace.wall_start + e.t, e.down, e.bytes))
        self.flows = collections.defaultdict(list)
        for flow in flows.values():
            flow.close()
            self.flows[flow.uid].append(flow)

    def said(self):
        """The fixtures' own lines, by role, and what the reader answered."""
        self.lines, seen = collections.defaultdict(list), set()
        for line in self.read("fixture.log").splitlines():
            m = re.search(r"\brun=(\S+) role=(\S+) uid=\d+ (at=.*)$", line)
            if m and m[1] == self.info.get("run") and line not in seen:
                seen.add(line)
                self.lines[m[2]].append(dict(w.split("=", 1) for w in m[3].split() if "=" in w))
        moved = [int(x["at"]) - int(x["up"]) for lines in self.lines.values() for x in lines if "up" in x]
        if moved and max(moved) - min(moved) > 3_000:
            raise NotWhole(f"the device's clock was set during the run, by {max(moved) - min(moved)} ms: the trace's times do not join the log's")
        # What Android's log says of its freezer: (when, freeze, unfreeze or lifted, the app).
        self.freezer = []
        for line in (self.read("processes.txt") if self.info.get("kind") == "emulator" else "").splitlines():
            m = re.match(r"\s*(\d+\.\d+) .*?(?:I am_(freeze|unfreeze): \[\d+," + re.escape(PACKAGE) + r"\.(\w+)|freezer override set to (true))", line)
            if m:
                self.freezer.append((float(m[1]) * 1000, m[2] or "lifted", m[3] or "-"))
        self.facts = {name: facts(self.read(f"facts-{name}.txt"), name) for name in ("before", "after", "end")}

    def of(self, name):
        return self.flows.get(self.uids[name], [])

    def left(self, name):
        """When the app was no longer in use: when its screen was left, by its own word, with ADR 0046's grace."""
        return max([int(x["at"]) for x in self.lines[name] if x.get("kind") == "left"]) + GRACE

    def phase(self, at):
        return next((p[0] for p in self.phases if p[1] <= at < p[2]), "-")


Facts = collections.namedtuple("Facts", "found exempt foreground guarded declares events")


def facts(text, name):
    found, exempt, foreground, guarded, declares, events, whole = {}, {}, {}, {}, {}, 0, False
    for line in text.replace('data="', "\n").splitlines():
        words = line.strip().split()
        if not words:
            continue
        if words[0] == "error" or words[0] == "refused":
            raise NotWhole(f"the reader's answer {name} failed: {' '.join(words[1:])}")
        if words[0] in ("service", "receiver") and len(words) == 3:
            found[words[0], words[1]] = set(words[2].split(",")) - {"-"}
        elif words[0] == "guarded":
            guarded[words[1]] = set(words[2].split(",")) - {"-"}
        elif words[0] == "declares":
            declares[words[1]] = set(words[2].split(","))
        elif words[0] == "exempt":
            exempt[words[1]] = words[2] == "true"
        elif words[0] == "foreground":
            foreground[words[1]] = int(words[2].removeprefix("starts="))
        elif words[0] == "events":
            events = int(words[1])
        whole = whole or words[0] == "done"
    if not whole:
        raise NotWhole(f"the reader's answer {name} is cut")
    return Facts(found, exempt, foreground, guarded, declares, events)


# --- The truth, by the server's log -----------------------------------------------------------------------------------

def truth(run, name, at):
    """How long the server saw the app's connections kept by the moment `at`, by the rule's own measure and the server's own
    record of each sign of life: milliseconds. Where a connection was open as the app left use and quiet for more than two
    minutes after, the log puts it out of use from two minutes before the record's next byte or its cut at a quarter hour,
    whichever is first, and so must the rule."""
    ms, left = 0, run.left(name)
    for conn in run.conns[name]:
        inner = [b for b in conn.beats if max(left, conn.opened + OPENING) <= b <= at]
        if len(inner) >= EXCHANGES:
            ms += inner[-1] - (conn.opened if conn.opened > left else max(left, min(inner[0], (left // QUARTER + 1) * QUARTER) - WALKS_BACK))
    return ms


def true_first(run, name, at):
    """How many of the exchanges the server began, by its own log, by the moment `at`: a message of its own with nothing in the 5 s
    before it on that connection."""
    count, left = 0, run.left(name)
    for conn in run.conns[name]:
        last = None
        for t, own in sorted([(t, True) for t in conn.pushes] + [(t, False) for t in conn.beats]):
            count += own and (last is None or t - last >= GAP) and max(left, conn.opened + OPENING) <= t <= at
            last = t
    return count


# --- The verdict ------------------------------------------------------------------------------------------------------

class Verdict:
    def __init__(self):
        self.judged = collections.defaultdict(list)
        self.facts, self.missing, self.rows = [], [], []

    def judge(self, name, ok, detail):
        self.judged[name].append((ok, detail))


def minutes(ms):
    return f"{ms / 60_000:.1f} min"


def say(s):
    return (f"{s.name} port {s.port}: open for {minutes(s.ms)} in {s.connections} connection(s), {s.exchanges} exchanges, "
            + (f"one about every {s.rhythm / 1000:.0f} s" if s.rhythm else "in no steady rhythm")
            + f" (the gap fills {s.fills:.0%}), {s.size[0]} bytes sent and {s.size[1]} received each time, {s.begun} begun by the server")


def look(run):
    v = Verdict()
    for name, (which, state, share) in STATES.items():
        _, start, end = next(p for p in run.phases if p[0] == name)
        inside = [w[1 if which == "light" else 2] for w in run.samples if start <= int(w[0]) * 1000 <= end]
        if inside.count(state) < share * len(inside) or not inside:
            v.missing.append(f"the phase {name} was not Doze's: {collections.Counter(inside).most_common(3)}")
    if refused := [n for n, lines in run.lines.items() if any(x.get("kind") == "refused" for x in lines)]:
        v.missing.append(f"refused to run: {', '.join(refused)}")
    if lifted := [at for at, what, _ in run.freezer if what == "lifted" and run.night[0] <= at <= run.night[1]]:
        v.missing.append(f"the freezer was lifted {len(lifted)} times in the night, as each `dumpsys activity service` lifts it: every "
                         "frozen app ran again for some seconds")
    if absent := [r.name for r in ROLES if not run.conns[r.name]]:
        v.missing.append(f"never reached the lab's server: {', '.join(absent)}")
    if inside := [r.name for r in ROLES if r.kind in ("own", "stack") and not any(x.get("kind") == "left" for x in run.lines[r.name])]:
        v.missing.append(f"never said that they left the screen: {', '.join(inside)}")
    if run.night[1] - run.background < 2 * KEPT:
        v.missing.append(f"the night was {minutes(run.night[1] - run.background)} alone")
    if v.missing:
        return v

    readings = list(range(run.background + EVERY, run.night[1], EVERY)) + [run.night[1]]
    look_at_log(run, v)
    for r in ROLES:
        look_at_role(run, v, r, readings)
    if not any(truth(run, r.name, run.night[1]) >= KEPT + 60_000 for r in ROLES if r.kind == "own"):
        v.missing.append("the server saw no app keep a connection, so that there was nothing to state")
    look_at_stack(run, v)
    look_at_facts(run, v)
    told(run, v, readings)
    return v


def look_at_log(run, v):
    for r in ROLES:
        flows, used = sorted(run.of(r.name), key=lambda f: f.start), set()
        wrong, held, count = [], [], 0
        for conn in run.conns[r.name]:
            if conn.opened > run.night[1] - 5_000:
                continue
            count += 1
            near = [f for f in flows if f.ident not in used and f.name == f"{r.name}.bh7.invalid" and abs(f.start - conn.opened) <= 10_000]
            if not near:
                wrong.append(f"no flow for its connection {conn.number}, opened in {run.phase(conn.opened)}")
                continue
            flow = min(near, key=lambda f: abs(f.start - conn.opened))
            used.add(flow.ident)
            closed = conn.closed[0]
            if closed and conn.why[0] == "quiet":
                # The app went silent: where Android cut it off from the network, its end of the connection cannot close.
                held.append((flow.end if flow.ended else run.night[1]) - closed)
                continue
            # A connection the night's end cut short may have its last record still to come.
            if closed and closed < run.night[1] - 2 * LINGER and not (flow.ended and -5_000 <= flow.end - closed <= 2 * LINGER):
                wrong.append(f"its connection {conn.number} ended by the server at {run.phase(closed)}, "
                             + (f"{(flow.end - closed) / 1000:+.0f} s in the log" if flow.ended else "open in the log"))
        v.judge("log", not wrong, f"{r.name}: {count} connection(s) at the server, {len(used)} of them in the log"
                + (f"; {'; '.join(wrong[:3])}" if wrong else ""))
        if held:
            v.facts.append(f"{r.name}: {len(held)} connection(s) the server ended because the app was silent; the log held them open "
                           f"up to {minutes(max(held))} longer")


def look_at_role(run, v, r, readings):
    """The rule at each reading, beside the truth."""
    wrong = collections.defaultdict(list)
    count = must = 0
    last = None
    for at in readings:
        found = stated(run.of(r.name), at)
        true = truth(run, r.name, at) if r.kind == "own" else 0
        minute = f"at {minutes(at - run.background)}"
        v.rows.append([r.name, minute, minutes(true), "; ".join(say(s) for s in found) or "-"])
        count += 1
        if r.kind == "never" and found:
            wrong["never"].append(f"{minute}: {say(found[0])}")
        if r.kind != "own":
            continue
        # A minute each way of the bound is neither's.
        if true >= KEPT + 60_000:
            must += 1
            if len(found) != 1 or found[0].name != f"{r.name}.bh7.invalid":
                wrong["stated"].append(f"{minute}: kept for {minutes(true)}, stated {[say(s) for s in found] or 'nothing'}")
                continue
            last = s = found[0]
            if abs(s.ms - true) > max(60_000, 0.05 * true):
                wrong["length"].append(f"{minute}: {minutes(s.ms)} stated, {minutes(true)} by the server")
            every = r.asked.get("every", 0) * 1000
            if (s.rhythm is not None) if not every else s.rhythm is None or abs(s.rhythm - every) > max(2_000, 0.05 * every):
                wrong["rhythm"].append(f"{minute}: {f'{s.rhythm / 1000:.1f} s' if s.rhythm else 'none'} stated, "
                                       + (f"set to {every // 1000} s" if every else "though it was given none"))
            if abs(s.begun - true_first(run, r.name, at)) > 1:
                wrong["first"].append(f"{minute}: {s.begun} stated, {true_first(run, r.name, at)} by the server")
            if s.size != BEATS[r.asked["beat"]]:
                wrong["size"].append(f"{minute}: {s.size} bytes stated, {BEATS[r.asked['beat']]} by the frames")
        elif true <= KEPT - 60_000 and found:
            wrong["stated"].append(f"{minute}: stated, {say(found[0])}, but kept for {minutes(true)} alone")
    if r.kind == "never":
        v.judge("never", not wrong["never"], f"{r.name}: stated at {len(wrong['never'])} of {count} readings"
                + (f"; {wrong['never'][0]}" if wrong["never"] else ""))
    if r.kind == "own":
        v.judge("stated", not wrong["stated"], f"{r.name}: {must} of {count} readings had a connection kept by the server's log, "
                f"{len(wrong['stated'])} read wrongly" + (f"; {wrong['stated'][0]}" if wrong["stated"] else ""))
        if must:
            for name in ("length", "rhythm", "size", "first"):
                v.judge(name, not wrong[name], f"{r.name}: " + (wrong[name][0] if wrong[name] else "nothing stated" if last is None else say(last)))


def look_at_stack(run, v):
    for r in (r for r in ROLES if r.kind == "stack"):
        flows = run.of(r.name)
        # To the log's own end: its last record is cut when it is exported, some seconds after the night.
        end = max((f.end for f in flows), default=run.night[1])
        true = sum(min(c.closed[0] or end, end) - max(c.opened, run.left(r.name)) for c in run.conns[r.name])
        ms, packets = by_stack(flows, end)
        gap = ms / packets if packets else 0
        every = r.asked["every"] * 1000
        found = stated(flows, end)
        # The log cuts a record where the state changes and each quarter hour: the first and the last may hold bytes.
        v.judge("stack", not found and ms >= max(KEPT, 0.75 * true) and abs(gap - every) <= 0.2 * every,
                f"{r.name}: open for {minutes(true)} by the server's log; "
                + (f"stated by the app's bytes: {say(found[0])}" if found else "nothing stated by the app's bytes") + "; by the log's packets alone, "
                f"{minutes(ms)} with {packets:.0f} sent, one every {gap / 1000:.1f} s")


def look_at_facts(run, v):
    def names(packages):
        return sorted(p.removeprefix(PACKAGE + ".") for p in packages if p.startswith(PACKAGE)) or ["none"]

    for wanted, who in ((GOOGLE, "push"), (OTHERS, "pushes")):
        for kind, action in sorted(wanted):
            found = names(run.facts["after"].found.get((kind, action), set()))
            v.judge("push", found == [who], f"{kind} {action}: {', '.join(found)}")
    for name, wanted in (("before", set()), ("after", {r.name for r in ROLES if r.exempt}), ("end", {r.name for r in ROLES if r.exempt})):
        found = {p.removeprefix(PACKAGE + ".") for p, yes in run.facts[name].exempt.items() if yes and p.startswith(PACKAGE)}
        seen = {p.removeprefix(PACKAGE + ".") for p in run.facts[name].exempt}
        v.judge("exempt", found == wanted and {r.name for r in ROLES} <= seen,
                f"{name}: {', '.join(sorted(found)) or 'none'} exempt, by an app's own call")
    ran = {p.removeprefix(PACKAGE + ".") for p, n in run.facts["end"].foreground.items() if n and p.startswith(PACKAGE)}
    wanted = {r.name for r in ROLES if r.hold == "fgs"}
    v.judge("service", ran == wanted, f"a foreground service by usage events: {', '.join(sorted(ran)) or 'none'}"
            + ("" if ran == wanted else f"; the run started one in {', '.join(sorted(wanted))}"))


def told(run, v, readings):
    """The facts of the run that nothing fails on."""
    end = run.night[1]
    for r in (r for r in ROLES if r.kind == "told"):
        found = stated(run.of(r.name), end)
        v.facts.append(f"the rule's edge, {r.name}, a poller whose server keeps its connection: " + ("; ".join(say(s) for s in found) or "nothing stated"))
    for r in (r for r in ROLES if r.kind == "own"):
        cells = []
        for phase, start, until in run.phases:
            beats = sum(start <= b < until for c in run.conns[r.name] for b in c.beats)
            opens = sum(start <= c.opened < until for c in run.conns[r.name])
            ends = [c.why[0] for c in run.conns[r.name] if c.closed[0] and start <= c.closed[0] < until]
            cells.append(f"{phase} {beats}" + (f" of {(until - start) // (r.asked['every'] * 1000)}" if "every" in r.asked else "")
                         + (f", {opens} opened" if opens else "") + (f", ended {'/'.join(sorted(set(ends)))}" if ends else ""))
        v.facts.append(f"{r.name} ({r.hold}, {'exempt' if r.exempt else 'not exempt'}), signs of life at the server by phase: " + "; ".join(cells))
        failed = collections.Counter(x["why"] for x in run.lines[r.name] if x.get("kind") == "closed")
        v.facts.append(f"{r.name}, why its connections ended, in its own words: "
                       + (", ".join(f"{why} {n}" for why, n in failed.most_common(4)) or "none did"))
        extra = len([f for f in run.of(r.name) if f.start <= end]) - len([c for c in run.conns[r.name] if c.opened <= end])
        if extra:
            v.facts.append(f"{r.name}: {extra:+d} flows in the log than connections at the server")
        behind = [(f.end - f.exchanges[-1].end) for f in run.of(r.name) if f.exchanges and f.end - f.exchanges[-1].end > 2 * r.asked.get("every", 300) * 1000 + LINGER]
        if behind:
            v.facts.append(f"{r.name}: {len(behind)} connection(s) stayed open in the log after their last byte, {minutes(max(behind))} at most")
    states = collections.Counter()
    for r in (r for r in ROLES if r.kind == "own"):
        for flow in run.of(r.name):
            for start, stop, state, *_ in flow.segments:
                states[r.name, state] += stop - start
    v.facts.append("the app's state in the log's records: " + "; ".join(
        f"{name} {'with its notification' if s == 2 else 'in the background' if s == 3 else 'in use' if s == 1 else f'none told (0x{s:02x})'} {minutes(ms)}"
        for (name, s), ms in sorted(states.items())))
    v.facts.append(f"a WebSocket ping and an empty text of the app's own, one exchange each: {BEATS['ping']} and {BEATS['empty']} bytes by "
                   "their frames; in the trace " + ", ".join(
                       f"{n} {collections.Counter((e.up, e.down) for f in run.of(n) for e in f.exchanges[1:]).most_common(1)[0][0] if any(f.exchanges[1:] for f in run.of(n)) else '-'}"
                       for n in ("nonex", "svcx")))
    slept = [int(x["up"]) - int(x["awake"]) for lines in run.lines.values() for x in lines if "awake" in x]
    v.facts.append(f"the device slept {(max(slept) - min(slept)) / 1000:.0f} s between the fixtures' first line and their last" if slept else "no fixture's line")
    frozen = collections.defaultdict(lambda: collections.defaultdict(set))
    for w in run.samples:
        for cell in w[4:]:
            name, _, what = cell.partition(":")
            frozen[name][what].add(run.phase(int(w[0]) * 1000))
    v.facts.append("each process as Android had it: " + ("; ".join(
        f"{name} " + ", ".join(f"{what} in {'/'.join(p for p, _, _ in run.phases if p in phases)}" for what, phases in sorted(whats.items()))
        for name, whats in sorted(frozen.items())) or "not read"))
    quiet = [(name, (f.starts[1] - run.left(name)) / 1000) for name in ("fgs", "fgsx", "nonex", "svcx") for f in run.of(name)
             if f.start < run.left(name) and len(f.segments) > 1 and f.segments[0][2] == 1]
    v.facts.append("how long after an app left use the log's record of its open connection says so: "
                   + (", ".join(f"{name} {late:.0f} s" for name, late in quiet) or "no such record"))
    thawed = collections.Counter(name for at, what, name in run.freezer if what == "unfreeze" and run.night[0] <= at <= run.night[1])
    ices = collections.Counter(name for at, what, name in run.freezer if what == "freeze" and at <= run.night[1])
    v.facts.append("frozen by Android: " + (", ".join(f"{name} {n} times, {thawed[name]} of them undone in the night" for name, n in sorted(ices.items())) or "none"))
    if (run.folder / "exempt.txt").is_file():
        shell = {line.split(",")[1] for line in run.read("exempt.txt").splitlines() if line.startswith(("system,", "user,"))}
        call = {p for p, yes in run.facts["end"].exempt.items() if yes}
        v.facts.append(f"exempt from battery optimisation, every app of the device: {len(call & shell)} by the call and by the shell's list, "
                       f"{len(call - shell)} by the call alone, {len(shell - call)} by the list alone")
    google = [run.facts["after"].found.get(k, set()) for k in sorted(GOOGLE, reverse=True)]
    v.facts.append(f"apps of the device built for Google's push service: {len(google[0])} by the service's action, {len(google[1])} by the "
                   f"receiver's, {len(run.facts['after'].guarded.get('com.google.android.c2dm.permission.SEND', set()))} by a receiver that only Google's sender may reach")
    known = {uid: name for name, uid in run.uids.items()}
    others = []
    for uid, flows in run.flows.items():
        if uid not in {run.uids[r.name] for r in ROLES}:
            others += [f"{known.get(uid, f'UID {uid}')} {say(s)}" for s in stated(flows, end)]
    v.facts.append("every other app of the device, by the same rule: " + ("; ".join(others) or "nothing stated"))
    kinds(run, v)


def kinds(run, v):
    """The three kinds of keep-alive as the log's counts show them, cut every few seconds (run.sh's `kinds`)."""
    try:
        records = [json.loads(line) for line in run.read("log-kinds.jsonl").splitlines()]
    except NotWhole as e:
        v.facts.append(f"the kinds of keep-alive, second by second: {e}")
        return
    since = int(run.info.get("kinds", "0"))
    for name in ("fgs", "fgsx", "stack"):
        cuts = sorted((r["start"], r) for r in records if r["kind"] == "segment" and r["uid"] == run.uids[name] and r["start"] >= since)
        with_bytes = sum(1 for _, r in cuts if r["up"])
        packets = [start for start, r in cuts if not r["up"] and not r["down"] and r["wireUp"] >= 40]
        v.facts.append(f"{name}, its records cut every few seconds, {len(cuts)}: {with_bytes} with the app's bytes, {len(packets)} with packets alone"
                       + (f", {', '.join(f'{(b - a) / 1000:.0f}' for a, b in zip(packets, packets[1:]))} s apart" if len(packets) > 1 else ""))


def summary(run, v):
    lines = [f"BH7's spike, Android {run.info.get('release')} (API {run.info.get('sdk')}), {run.info.get('kind')}, run {run.info.get('run')}", ""]
    for name in JUDGED:
        for ok, detail in v.judged.get(name, []):
            lines.append(f"{'ok  ' if ok else 'FAIL'} {name}: {detail}")
    failed = [name for name in JUDGED if any(not ok for ok, _ in v.judged.get(name, []))]
    unread = [] if v.missing else [name for name in JUDGED if not v.judged.get(name)]
    lines += [""] + [f"fact {f}" for f in v.facts] + [""]
    lines += [f"missing: {m}" for m in v.missing] + [f"missing: nothing judged for {name}" for name in unread]
    if v.missing or unread:
        lines.append("NOT JUDGED: the run is not whole")
        code = 2
    else:
        lines.append(f"FAILS: {', '.join(failed)}" if failed else "PASSES: every expectation holds")
        code = 1 if failed else 0
    return "\n".join(lines) + "\n", code


def check(folder):
    folder = pathlib.Path(folder)
    try:
        run = Run(folder)
        v = look(run)
        text, code = summary(run, v)
        rows = [["app", "reading", "kept by the server's log", "stated"], *v.rows]
        (folder / "readings.tsv").write_text("".join("\t".join(map(str, row)) + "\n" for row in rows), encoding="utf-8")
    except NotWhole as e:
        text, code = f"NOT JUDGED: the run is not whole: {e}\n", 2
    (folder / "summary.txt").write_text(text, encoding="utf-8")
    return text, code


def sample(text):
    """A line of states.tsv from what run.sh reads of the device every 30 s: the time, light and deep Doze, the screen and the
    charger, and each process of the lab's as `dumpsys activity processes` has it (its state's number, 19 for cached; frozen
    or not, from the version that says so)."""
    first, _, rest = text.partition("\n")
    words = rest.split("\n", 4)
    if not first.strip().isdigit() or len(words) < 5:
        raise ValueError("not a sample")
    light, deep, screen, charging = (w.strip() for w in words[:4])
    found, name = {}, None
    for line in words[4].splitlines():
        if re.search(r"\*(?:APP|PERS)\* UID ", line):
            m = re.search(re.escape(PACKAGE) + r"\.(\w+)", line)
            name = m[1] if m else None
            if name:
                found[name] = {}
        elif name:
            for key, pattern in (("state", r"\b[mc]?[Cc]urProcState=(\d+)"), ("frozen", r"\bisFrozen=(true|false)")):
                if (m := re.search(pattern, line)) and key not in found[name]:
                    found[name][key] = m[1]
    return "\t".join([first.strip(), light, deep, f"{screen}/{charging}",
                      *(f"{n}:{','.join(f'{k}={w}' for k, w in sorted(what.items())) or 'there'}" for n, what in sorted(found.items()))])


def matrix(asked, message, table):
    """The workflow's matrix: each version to run with its API level, from the table of pinned images."""
    known = {f[0]: f[1] for f in (line.split("\t") for line in table.splitlines() if line and not line.startswith("#"))}
    named = re.search(r"^Connection-spike-versions: *(.+?) *$", message, re.M)
    wanted = [asked] if asked not in ("", "all") else re.split(r"[ ,]+", named[1]) if named and asked != "all" else list(known)
    if unknown := [v for v in wanted if v not in known]:
        raise ValueError(f"no such version to run: {', '.join(unknown)} (of {', '.join(known)})")
    return json.dumps([{"android": v, "api": known[v]} for v in known if v in wanted])


def own_trace(data, uids):
    """One of the trace's files with the events of [uids] and the epochs' markers alone."""
    kept_records = [r for r in bursttrace.records(data) if r[1] == bursttrace.MARKER_FLOW or r[2] in uids]
    head = bursttrace.header(data)
    return bursttrace.HEADER.pack(bursttrace.MAGIC, bursttrace.VERSION, head["flags"], head["wall_start"], head["boot_start"],
                                  head["dropped"], len(kept_records)) + b"".join(bursttrace.RECORD.pack(*r) for r in kept_records)


# --- The self-test: a made-up night -----------------------------------------------------------------------------------

# An HTTP client that asks at uneven times for more than ten minutes on one connection.
POOL = (30, 75, 170, 290, 300, 470, 515, 760, 810)
BASE = 1_797_900_000_000 + 7 * 60_000  # The made-up device's clock as the last app left the screen, off any quarter hour.


class Night:
    """A made-up run: each app's connections as the server and the engine would each have them, changed by a test before
    they are written. Times are milliseconds after `base`."""

    def __init__(self, seed=1):
        self.base = BASE
        self.random = __import__("random").Random(seed)
        self.phases, at = [], 20_000
        for name, seconds, _ in NIGHT:
            self.phases.append([name, at, at + seconds * 1000])
            at += seconds * 1000 + 2_000
        self.end = self.phases[-1][2]
        self.uids = {r.name: 10_200 + i for i, r in enumerate(ROLES)} | {"pushes": 10_230, "reader": 10_231, "advanced": 10_232, "gms": 10_100}
        # Each app leaves the screen as the next one opens, the last one at self.base.
        self.left = {r.name: -115_000 + 10_000 * i if i < len(ROLES) - 1 else 0 for i, r in enumerate(ROLES)}
        self.lifts = []  # When a command of the run lifted the freezer.
        self.misled = {}  # By how much an app's own word of when it left is off.
        self.known = dict(self.uids)  # What run.txt says of them, which a test may cut.
        self.conns = {r.name: [] for r in ROLES}
        self.clock = 0  # By how much the device's clock is set in mid-night.
        self.deep, self.light, self.dropped, self.markers, self.ended = "IDLE", "IDLE", 0, 0, True
        self.states, self.info, self.apart = {r.name: 2 if r.notify else 3 for r in ROLES}, {}, 1_234
        fgs = {r.name for r in ROLES if r.hold == "fgs"}
        exempt = {r.name for r in ROLES if r.exempt}
        self.facts = {n: {"found": {k: {"push"} for k in GOOGLE} | {k: {"pushes"} for k in OTHERS},
                          "exempt": set() if n == "before" else set(exempt), "foreground": set() if n == "before" else set(fgs)}
                      for n in ("before", "after", "end")}
        cut = [(p[1], p[2]) for p in self.phases if p[0] in ("light", "deep", "deep-again")]
        for r in ROLES:
            self.make(r, cut)

    def conn(self, name, opened, closed=None, why="app-closed"):
        made = {"opened": opened, "closed": closed, "why": why, "beats": [], "gets": [], "moved": [(opened + 300, 1500, 2500)], "packets": 0,
                "pushes": []}
        self.conns[name].append(made)
        return made

    def push(self, c, t):
        """A message of the server's, and the app's receipt 40 ms later."""
        c["pushes"].append(t)
        c["beats"].append(t + 40)
        c["moved"].append((t, 44, 68))

    def make(self, r, cut):
        end, start, every = self.end + 30_000, self.left[r.name] - 5_000, int(r.asked.get("every", 0)) * 1000
        if "says" in r.asked:
            c = self.conn(r.name, start)
            for t in (start + int(s) * 1000 for s in r.asked["says"].split(".")):
                if t < end:
                    self.push(c, t)
        elif r.kind == "own":
            at = start
            # An app that nothing holds loses the network as Doze begins, and comes back when it ends.
            away = cut if r.name == "none" else []
            up, down = BEATS[r.asked["beat"]]
            while at < end:
                stop = min([at + r.asked["drop"] * 1000] if "drop" in r.asked else [end], default=end)
                lost = next((a for a, b in away if a < stop and b > at), None)
                stop = min(stop, lost if lost is not None else end)
                c = self.conn(r.name, at)
                t = at + every
                while t < stop:
                    c["beats"].append(t)
                    c["moved"].append((t, up, down))
                    t += every
                if r.asked.get("push"):
                    for _ in range(8):
                        self.push(c, self.random.randrange(at + 60_000, int(stop) - 60_000))
                if stop >= end:
                    break
                if lost is not None and stop == lost:
                    c["closed"], c["why"] = stop + r.asked["quiet"] * 1000, "quiet"
                    at = next(b for a, b in away if a == lost) + 8_000
                else:
                    c["closed"], c["why"] = stop, "dropped"
                    at = stop + 2_500
        elif r.kind == "stack":
            self.conn(r.name, start)["packets"] = every
        elif r.name == "push":
            for (_, a, _), (_, _, wake) in zip(self.phases, NIGHT):
                if wake:
                    c = self.conn(r.name, a + wake * 1000, a + wake * 1000 + 400)
                    c["gets"].append(c["opened"] + 100)
        elif r.name == "poll":
            for at in range(start, end, every + 2_000):
                self.conn(r.name, at, at + 75_300, "idle")["gets"].append(at + 100)
        elif r.name == "idle":
            for at in range(start, end, 722_000):
                self.conn(r.name, at, at + 660_300, "idle")["gets"].append(at + 100)
        elif r.name == "pool":
            at, asks = start, [[int(s) * 1000 for s in one.split(".")] for one in r.asked["asks"].split("_")]
            for n in range(20):
                if at < end:
                    c = self.conn(r.name, at, at + asks[n % 2][-1] + 300_000)
                    c["gets"] += [at + t for t in asks[n % 2]]
                    c["moved"] += [(at + t, 216, 520) for t in asks[n % 2][1:]]
                    at = c["closed"] + 60_000
        elif r.name == "download":
            self.conn(r.name, start)["moved"] += [(at, 0, 8_022) for at in range(start + 1_000, end, 1_000)]
        else:
            size = int(r.asked["size"])
            self.conn(r.name, start)["moved"] += [(at, 160, size + 200) for at in range(start + every, end, every)]

    def write(self, folder):
        folder = pathlib.Path(folder)
        (folder / "run.txt").write_text("".join(f"{k} {w}\n" for k, w in ({
            "run": "k1", "kind": "emulator", "sdk": "35", "release": "15", "background": str(self.base), "kinds": str(self.base + self.end + 5_000)} | self.info).items())
            + "".join(f"uid {n} {u}\n" for n, u in self.known.items()) + ("ended\n" if self.ended else ""))
        (folder / "phases.tsv").write_text("".join(f"{n}\t{(self.base + a) // 1000}\t{(self.base + b) // 1000}\n" for n, a, b in self.phases))
        rows = []
        for name, a, b in self.phases:
            for at in range(a + 5_000, b, 30_000):
                rows.append([(self.base + at) // 1000, self.light if name == "light" else "OVERRIDE" if name.startswith("deep") else "ACTIVE",
                             self.deep if name in ("deep", "deep-again") else "INACTIVE", "false/false", "none:frozen=true", "fgs:frozen=false"])
        (folder / "states.tsv").write_text("".join("\t".join(map(str, r)) + "\n" for r in rows))
        server, log, events, fixture, ident = [], [], [], [], 0
        for name, conns in self.conns.items():
            for number, c in enumerate(conns, 1):
                ident += 1
                if c["closed"]:
                    # TLS's closing alerts, as the first run had them: the server's alone where the app was cut off, both, or,
                    # where a client lets its connection go, the app's alone.
                    c["moved"] = c["moved"] + [(c["closed"], 0 if c["why"] == "quiet" else 24, 0 if name == "pool" else 24)]
                on = {"role": name, "conn": number}
                server.append({"t": c["opened"] + 200, "what": "open", "path": "/x", "at": self.base + c["opened"] + 195} | on)
                server += [{"t": t, "what": "beat", "kind": "x", "size": 0} | on for t in c["beats"]] + [{"t": t, "what": "get", "size": 1} | on for t in c["gets"]]
                server += [{"t": t, "what": "push", "n": 1} | on for t in c["pushes"]]
                server.append({"t": c["closed"] or self.end + 200_000, "what": "closed", "why": c["why"] if c["closed"] else "server-stopped"} | on)
                fixture.append(f"{(self.base + c['opened']) / 1000:.3f}  1  2 I ConnFixture: run=k1 role={name} uid={self.uids[name]} at={self.base + c['opened']} "
                               f"up={5_000_000 + c['opened'] - (self.clock if c['opened'] > 0 else 0)} awake={5_000_000 + c['opened']} kind=open conn={number} port=1")
                if number == 1 and name in self.left:
                    left = self.left[name] + self.misled.get(name, 0)
                    fixture.append(f"{(self.base + left) / 1000:.3f}  1  2 I ConnFixture: run=k1 role={name} uid={self.uids[name]} "
                                   f"at={self.base + left} up={5_000_000 + left} awake={5_000_000 + left} kind=left")
                if not c.get("unlogged"):
                    log += self.records(name, ident, c)
                for t, up, down in c["moved"]:
                    # Both in one millisecond where the server began, as an emulator answers: the engine's order alone tells.
                    sent, came = (t, ident, self.uids[name], False, False, up), (t + 60, ident, self.uids[name], True, False, down)
                    events += [e for e in (((t, *came[1:]), sent) if t in c.get("order", c["pushes"]) else (sent, came)) if e[5]]
        for r in server:
            r["t"] += self.base + self.apart
        (folder / "server.jsonl").write_text("".join(json.dumps(r) + "\n" for r in sorted(server, key=lambda r: r["t"])))
        (folder / "log-night.jsonl").write_text("".join(json.dumps(r) + "\n" for r in log))
        (folder / "exempt.txt").write_text("system-excidle,a.b,1\n" + "".join(f"user,{PACKAGE}.{n},2\n" for n in ("fgsx", "nonex", "svcx")))
        (folder / "log-kinds.jsonl").write_text("".join(json.dumps(r) + "\n" for r in log))
        (folder / "fixture.log").write_text("\n".join(fixture) + "\n")
        frozen = [(t, f"I am_{what}: [77,{PACKAGE}.none{more}]") for t, what, more in ((-100_000, "freeze", ""), (900_000, "unfreeze", ",19"))]
        frozen += [(t, "D ActivityManager: freezer override set to true") for t in (-90_000, *self.lifts)]
        (folder / "processes.txt").write_text("".join(f"         {(self.base + t) / 1000:.3f}   577   620 {said}\n" for t, said in frozen))
        begun = -600_000
        events = [(t - begun, *rest) for t, *rest in sorted(events, key=lambda e: e[0])] + [("epoch", 1, n) for n in range(1, self.markers + 1)]
        half = len(events) // 2
        for n, part in enumerate((events[:half], events[half:]), 1):
            (folder / f"trace-{n}.bin").write_bytes(bursttrace.encode(part, wall_start=self.base + begun, boot_start=77, dropped=self.dropped, still_on=True))
        for name, f in self.facts.items():
            lines = ["sdk 35"] + [f"{kind} {action} {','.join(PACKAGE + '.' + p for p in sorted(who)) or '-'}" for (kind, action), who in f["found"].items()]
            lines += [f"exempt {PACKAGE}.{r.name} {str(r.name in f['exempt']).lower()}" for r in ROLES] + ["events 9"]
            lines += [f"foreground {PACKAGE}.{n} starts=1 stops=0" for n in sorted(f["foreground"])] + ["done"]
            (folder / f"facts-{name}.txt").write_text('Broadcast completed: result=0, data="' + "\n".join(lines) + '\n"\n')

    def records(self, name, ident, c):
        """The connection's records: cut where the app leaves use and each quarter hour, as the engine cuts them."""
        # The log's last record of a connection may end up to 30 s after its closing bytes (27.7 s in the second run).
        stop = c["closed"] + c.get("lag", 0) if c["closed"] else self.end + 13_000
        used = {**dict.fromkeys(self.uids, 0), **self.left}[name] + GRACE
        signs = range(c["opened"], stop, c["packets"]) if c["packets"] else [t for t, *_ in c["moved"]]
        edge = used + QUARTER - (self.base + used) % QUARTER
        used = max(used, min([edge, *(t for t in signs if t > used)]) - WALKS_BACK)
        quarter = [t for t in range(-(self.base % 900_000), stop, 900_000) if c["opened"] < t < stop]
        cuts = sorted({c["opened"], stop, *quarter, *([used] if c["opened"] < used < stop else [])})
        out = []
        for a, b in zip(cuts, cuts[1:]):
            inside = [(up, down) for t, up, down in c["moved"] if a <= t < b or t >= b == stop]
            probes = 52 * len([t for t in range(c["opened"] + c["packets"], stop, c["packets"]) if a <= t < b]) if c["packets"] else 0
            up, down = sum(i[0] for i in inside), sum(i[1] for i in inside)
            out.append({"kind": "segment", "flow": ident, "uid": self.uids[name], "start": self.base + a, "end": self.base + b, "up": up, "down": down,
                        "wireUp": up + probes + 52 * len(inside), "wireDown": down + probes + 52 * len(inside), "protocol": 6,
                        "continues": b != stop or not c["closed"], "address": "10.0.2.2", "port": 8805, "name": c.get("name", f"{name}.bh7.invalid"),
                        "state": 1 if a < used else self.states[name]})
        return out


def self_test():
    def run(change=None, seed=1):
        night = Night(seed)
        if change:
            change(night)
        with tempfile.TemporaryDirectory() as folder:
            night.write(folder)
            return check(folder)

    def failed(text):
        return {line.split()[1].rstrip(":") for line in text.splitlines() if line.startswith("FAIL ")}

    for seed in range(1, 6):
        text, code = run(seed=seed)
        assert code == 0, text
    # What a passing night says, by the numbers it was made with.
    assert re.search(r"^ok   rhythm: fgsx: fgsx\.bh7\.invalid port 8805: open for 5\d\.\d min in 1 connection\(s\), \d+ exchanges, one about every 60 s", text, re.M), text
    assert re.search(r"^ok   rhythm: fgs: .* in 8 connection\(s\).* 30 s .* 28 bytes sent and 24 received each time, 0 begun by the server$", text, re.M), text
    assert re.search(r"^ok   rhythm: irregular: .* in 1 connection\(s\).* in no steady rhythm .* 44 bytes sent and 68 received each time, 1\d begun by the server$", text, re.M), text
    assert "fact the rule's edge, pollk, a poller whose server keeps its connection: pollk.bh7.invalid port 8805: open for" in text, text

    def moved(name, change):
        def do(night):
            for c in night.conns[name]:
                c["moved"] = change(c)
        return do

    def unlog(night):
        night.conns["poll"][3]["unlogged"] = True

    def misname(night):
        for c in night.conns["svcx"]:
            c["name"] = "other.invalid"

    def late_end(night):
        c = night.conns["fgs"][2]
        records = night.records
        night.records = lambda name, ident, conn: records(name, ident, {**c, "closed": c["closed"] + 200_000} if conn is c else conn)

    def long_pool(night, order):
        """The client asks at uneven times for 13 minutes on one connection; the engine sees the server begin those of `order`."""
        c = night.conns["pool"][2]
        c.update(moved=[(c["opened"] + t * 1000, 161, 524) for t in POOL], gets=[c["opened"] + t * 1000 for t in POOL],
                 closed=c["opened"] + 1_110_000, order=[c["opened"] + t * 1000 for t in order])
        night.conns["pool"][3:] = []

    def cut_off(name):
        """The engine still counts exchanges the server never had: the app was cut off for most of the night."""
        def do(night):
            for c in night.conns[name]:
                c["beats"] = [b for b in c["beats"] if b < 300_000]
        return do

    def fact(when, part, change):
        def do(night):
            change(night.facts[when][part])
        return do

    every = {
        "log": [unlog, misname, late_end],
        "stated": [moved("svcx", lambda c: c["moved"][:1]), misname, cut_off("nonex")],
        "length": [moved("nonex", lambda c: [m for m in c["moved"] if m[0] < 1_800_000]), lambda night: night.misled.update(fgsx=200_000)],
        "rhythm": [moved("svcx", lambda c: c["moved"] + [(t + 120_000, up, down) for t, up, down in c["moved"][1:]]),
                   moved("nonex", lambda c: [(t + (i * 7919 % 25_000) - 12_000, up, down) for i, (t, up, down) in enumerate(c["moved"])])],
        "size": [moved("nonex", lambda c: [(t, up + 9, down) for t, up, down in c["moved"]])],
        "first": [lambda night: night.conns["fgsx"][0].update(order=[]),
                  lambda night: night.conns["fgsx"][0]["pushes"].extend(range(100_000, 2_000_000, 200_000))],
        "never": [lambda night: long_pool(night, POOL[3:6]),
                  moved("stream", lambda c: [(t, up, 300) for t, up, _ in c["moved"]]),
                  moved("download", lambda c: [(t, 60, 300) for t, _, _ in c["moved"][::30]]),
                  # Asked again each minute, on two of its connections: ten minutes and more together.
                  lambda night: [c["moved"].extend((c["opened"] + t, 40, 40) for t in range(60_000, 655_000, 60_000)) for c in night.conns["idle"][:2]]],
        "stack": [lambda night: night.conns["stack"][0].update(packets=0), lambda night: night.conns["stack"][0].update(packets=60_000),
                  moved("stack", lambda c: c["moved"] + [(t, 28, 24) for t in range(60_000, 3_000_000, 30_000)])],
        "push": [fact("after", "found", lambda f: f[("service", "com.google.firebase.MESSAGING_EVENT")].clear()),
                 fact("after", "found", lambda f: f[("receiver", "com.xiaomi.mipush.RECEIVE_MESSAGE")].add("fgs"))],
        "exempt": [fact("after", "exempt", lambda e: e.discard("svcx")), fact("before", "exempt", lambda e: e.add("fgs"))],
        "service": [fact("end", "foreground", lambda f: f.discard("poll")), fact("end", "foreground", lambda f: f.add("svcx"))],
    }
    assert list(every) == JUDGED
    for name, changes in every.items():
        for n, change in enumerate(changes):
            text, code = run(change)
            assert code == 1 and name in failed(text), f"{name}, broken by {n}, is not told ({code}):\n{text}"
    for only in ("log", "length", "size", "first", "push", "exempt", "service"):
        text, _ = run(every[only][0])
        assert failed(text) == {only}, (only, text)

    # A long pool of requests at uneven times, which the app begins, is not stated; nor where the log's record ends 27.7 s after
    # the closing bytes of a shorter one, as it did in the second run.
    for change in (lambda night: long_pool(night, ()), lambda night: long_pool(night, POOL[:1]),
                   lambda night: [c.update(lag=27_700) for c in night.conns["pool"] + night.conns["fgs"]]):
        text, code = run(change)
        assert code == 0, text
    # The log cuts a record at each quarter hour, and puts the app out of use from two minutes before: here 140 s after it left.
    text, code = run(lambda night: setattr(night, "base", BASE - night.left["svcx"] + 900_000 - (BASE % 900_000) - 170_000))
    assert code == 0 and re.search(r"record of its open connection says so: .*svcx 20 s", text), text
    # An app Android cut off for the night, and that came back: what was kept is told, and no more.
    for seed in (2, 3):
        text, code = run(lambda night: night.conns.__setitem__("nonex", night.conns["none"][:1]), seed)
        assert code == 0 and re.search(r"^ok   stated: nonex: 0 of \d+ readings", text, re.M), text
    # Where Android cut an app off, its connection's end may reach the engine long after the server gave it up: told alone.
    def lingers(night):
        records = night.records
        night.records = lambda name, ident, c: records(name, ident, {**c, "closed": c["closed"] + 700_000} if c["why"] == "quiet" else c)

    text, code = run(lingers)
    assert code == 0 and "fact none: 3 connection(s) the server ended because the app was silent; the log held them open up to 11.7 min longer" in text, text
    # A run that is not whole is never judged, and says why.
    for change, why in ((lambda n: setattr(n, "deep", "ACTIVE"), "the phase deep was not Doze's"), (lambda n: setattr(n, "light", "INACTIVE"), "the phase light"),
                        (lambda n: setattr(n, "dropped", 3), "dropped 6 counts"), (lambda n: setattr(n, "markers", 1), "started anew"),
                        (lambda n: setattr(n, "ended", False), "stopped before its end"), (lambda n: n.phases.pop(), "phases are not whole"),
                        (lambda n: n.conns.__setitem__("poll", []), "never reached the lab's server: poll"),
                        (lambda n: [n.conns.__setitem__(r.name, n.conns["none"][:1]) for r in ROLES if r.kind == "own"], "nothing to state"),
                        (lambda n: n.known.pop("idle"), "no UID of idle"), (lambda n: n.left.pop("svcx"), "never said that they left the screen: svcx"), (lambda n: setattr(n, "clock", 9_000), "the device's clock was set"),
                        (lambda n: n.lifts.append(700_000), "the freezer was lifted 1 times in the night")):
        text, code = run(change)
        assert code == 2 and why in text and "PASSES" not in text, (why, text)
    text, _ = run()
    assert "every app of the device: 3 by the call and by the shell's list, 0 by the call alone, 0 by the list alone" in text, text
    assert "fact frozen by Android: none 1 times, 1 of them undone in the night" in text, text
    assert re.search(r"^fact how long after an app left use the log's record of its open connection says so: .*svcx 85 s$", text, re.M), text
    with tempfile.TemporaryDirectory() as folder:
        Night().write(folder)
        lines = pathlib.Path(folder, "facts-end.txt")
        lines.write_text(lines.read_text().replace("done", ""))
        assert check(folder) == ("NOT JUDGED: the run is not whole: the reader's answer end is cut\n", 2)

    # The rule's own bounds.
    def flow(moved, state=3, opened=0, protocol=6, server=()):
        f = Flow(1, 1)
        f.segments, f.name, f.port, f.protocol = [(opened, 10 ** 7, state, 0, 0, 0, 0)], "a", 1, protocol
        f.events = [e for t, up, down in moved for e in (((t, True, down), (t, False, up)) if t in server else ((t, False, up), (t + 50, True, down))) if e[2]]
        f.close()
        return f

    def says(moved, at=10 ** 7, **kw):
        return stated([flow(moved, **kw)], at)

    minute = [(t, 28, 24) for t in range(60_000, 660_001, 60_000)]
    s, = says(minute)
    assert (s.ms, s.rhythm, s.size, s.exchanges) == (660_050, 60_000, (28, 24), 11)
    assert not says(minute[:9]) and not says(minute, at=599_000), "stated before ten minutes"
    assert not says(minute, state=1), "an app in use"
    assert not says(minute, state=0x50), "an app whose state was not told"
    assert not says(minute, protocol=17), "a UDP flow"
    assert not says([(t, 0, 24) for t, _, _ in minute]), "the server alone spoke"
    assert says([(t, 28, 2_020) for t, _, _ in minute]) and not says([(t, 29, 2_020) for t, _, _ in minute]), "2 kB an exchange"
    assert not says(minute[:1] + minute[-1:]) and says([minute[0], minute[5], minute[-1]]), "three exchanges"
    assert not says([(100, 900, 900), (9_000, 28, 24), minute[5], minute[-1]]), "the connection's opening counted"
    assert not says([(t + d, 28, 24) for t in range(60_000, 900_000, 60_000) for d in range(0, 12_000, 2_000)]), "a busy connection"
    # Together, two of six minutes are kept for twelve, and the time between them is not.
    half = [m for m in minute if m[0] <= 360_000]
    two = [flow(half), flow([(t + 2_000_000, up, down) for t, up, down in half], opened=2_000_000)]
    assert [(s.ms, s.connections, s.rhythm) for s in stated(two, 10 ** 7)] == [(720_100, 2, 60_000)] and not stated(two[:1], 10 ** 7)
    # Two that share no rhythm are not taken together (Google Play services' requests on Android 10, the first run).
    asks = [[int(s) * 1000 for s in one.split(".")] for one in BY_NAME["pool"].asked["asks"].split("_")]
    two = [flow([(t + at, 640, 700) for t in part], opened=at) for part, at in ((asks[0], 0), (asks[1], 1_900_000))]
    assert sum(to - begun for begun, to, _ in (kept(f, 10 ** 7) for f in two)) >= KEPT and not stated(two, 10 ** 7)
    # Nor two short ones without a rhythm on which the server began exchanges: each must last the ten minutes alone.
    talk = [flow([(t + at, 44, 68) for t in part], opened=at, server=[t + at for t in part]) for part, at in ((asks[0], 0), (asks[1], 1_900_000))]
    assert all(begun_by_server(kept(f, 10 ** 7)[2]) >= BEGUN for f in talk) and not stated(talk, 10 ** 7)
    # The bytes that end a connection are no sign that it is kept: five requests, then five idle minutes until the client lets go.
    asked = [(t, 640, 700) for t in (0, 60_000, 200_000, 290_000, 400_000)]
    for sent, ends, to in ((24, 700_010, 400_050), (24, 727_700, 400_050), (63, 700_010, 400_050), (63, 727_700, 700_000), (28, 728_500, 700_000), (24, 760_000, 700_000)):
        gone = flow([*asked, (700_000, sent, 0)])
        assert kept(gone, 10 ** 7)[1] == 700_000, "an open connection's last exchange is a sign of life"
        # Ended with the record, or an alert's bytes within 30 s of its end; a ping before a cut is no end.
        gone.segments, gone.ended = [(0, ends, 3, 0, 0, 0, 0)], True
        gone.close()
        assert kept(gone, 10 ** 7)[1] == to, (sent, ends, kept(gone, 10 ** 7)[1])
    # One connection of messages at uneven times: stated, with no rhythm, only where the server began two exchanges.
    uneven = [(60_000 + 1_000 * n * n * n, 28, 24) for n in range(3, 13)]
    s, = says(uneven, server=[t for t, *_ in uneven[2:4]])
    assert s.rhythm is None and s.begun == 2 and not says(uneven, server=[uneven[2][0]]) and not says(uneven)
    # One long pause between four exchanges fills most of the time, and is no rhythm; two such are.
    pause = [(20_000, 28, 24), (60_000, 28, 24), (660_000, 28, 24), (690_000, 28, 24)]
    assert not says(pause) and says([*pause[:3], (1_260_000, 28, 24)])[0].rhythm == 600_000

    # A sample of the device's state, as Android writes it.
    assert sample("1797900000\nIDLE\nOVERRIDE\nfalse\nfalse\nACTIVITY MANAGER RUNNING PROCESSES (dumpsys activity processes)\n"
                  f"  *APP* UID 10201 ProcessRecord{{1a 4321:{PACKAGE}.fgs/u0a201}}\n    curProcState=4 mRepProcState=4 setProcState=4\n"
                  "      isFreezeExempt=false isPendingFreeze=false isFrozen=false\n"
                  "  *PERS* UID 1000 ProcessRecord{2b 9:system/1000}\n    curProcState=0\n      isFrozen=true\n"
                  f"  *APP* UID 10202 ProcessRecord{{3c 77:{PACKAGE}.none/u0a202}}\n    mCurProcState=19\n") == (
        "1797900000\tIDLE\tOVERRIDE\tfalse/false\tfgs:frozen=false,state=4\tnone:state=19")
    try:
        sample("error: no devices\n")
        raise AssertionError("an answer without a time was taken for a sample")
    except ValueError:
        pass

    # The workflow's choice of versions, and the phone's filters.
    table = "# x\n10\t29\n15\t35\n16\t36\n"
    assert json.loads(matrix("", "Fix\n\nConnection-spike-versions: 10, 16\n", table)) == [{"android": "10", "api": "29"}, {"android": "16", "api": "36"}]
    assert len(json.loads(matrix("", "Fix", table))) == len(json.loads(matrix("all", "Connection-spike-versions: 10", table))) == 3
    try:
        matrix("9", "", table)
        raise AssertionError("an unknown version was taken")
    except ValueError:
        pass
    data = bursttrace.encode([(1, 5, 10_200, False, False, 7), (2, 6, 10_999, True, False, 8), ("epoch", 3, 1)], wall_start=9)
    left = bursttrace.read([own_trace(data, {10_200})])
    assert [(e.uid, e.bytes) for e in left.events] == [(10_200, 7)] and left.wall_start == 9 and len(left.epochs) == 2
    print("== lab/own-connection/check.py's self-test passed")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("dir", nargs="?")
    parser.add_argument("--roles", action="store_true")
    parser.add_argument("--night", action="store_true")
    parser.add_argument("--matrix")
    parser.add_argument("--sample", action="store_true")
    parser.add_argument("--own-log")
    parser.add_argument("--own-trace")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
    elif args.roles:
        for r in ROLES:
            print(r.name, r.hold, "exempt" if r.exempt else "-", "notify" if r.notify else "-", *(f"{k}={w}" for k, w in r.asked.items()))
    elif args.night:
        for phase in NIGHT:
            print(*phase)
    elif args.sample:
        print(sample(sys.stdin.read()))
    elif args.matrix is not None:
        print(matrix(args.matrix, sys.stdin.read(), (pathlib.Path(__file__).parent / "emulator-images.tsv").read_text(encoding="utf-8")))
    elif args.own_log is not None:
        uids = {int(u) for u in args.own_log.split("/")}
        for line in sys.stdin:
            if json.loads(line)["uid"] in uids:
                sys.stdout.write(line)
    elif args.own_trace is not None:
        sys.stdout.buffer.write(own_trace(sys.stdin.buffer.read(), {int(u) for u in args.own_trace.split("/")}))
    elif args.dir:
        text, code = check(args.dir)
        print(text, end="")
        return code
    else:
        parser.error("a run's folder, or one of the options")
    return 0


if __name__ == "__main__":
    sys.exit(main())
