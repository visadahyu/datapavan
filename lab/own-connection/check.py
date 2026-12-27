#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Checks a run of BH7's lab (lab/own-connection/run.sh): whether what Datapavan Advanced states of the apps that keep a
connection of their own is what the lab's server and the apps themselves saw, and whether it states nothing of the apps that only
look like it (DESIGN §13.3, BH7; docs/spikes/2026-12-bh7-own-connection.md).

    lab/own-connection/check.py DIR             the run's files read, its summary printed and kept (summary.txt, readings.tsv)
    lab/own-connection/check.py --roles PLAN SEED    the apps of a run, one per line: NAME HOLD EXEMPT NOTIFY KEY=VALUE...
    lab/own-connection/check.py --phases PLAN   its phases, one per line: NAME SECONDS WAKE (when, in seconds, the lab's
                                                broadcast wakes the app built for push, 0 for never)
    lab/own-connection/check.py --matrix ASKED  the workflow's jobs, a version and a plan each, from the table of images: ASKED is
                                                one version or "all"; empty, those of a line "Connection-spike-versions: 10 12"
                                                in the commit message on stdin, or all
    lab/own-connection/check.py --sample        a line of states.tsv from what run.sh reads of the device, on stdin
    lab/own-connection/check.py --own-log UIDS  a filter for the lab's phone: of the log's lines on stdin (log-json), those of
                                                these UIDs ("A/B/C") alone
    lab/own-connection/check.py --own-trace UIDS   the same for one of the trace's files, bytes in and bytes out
    lab/own-connection/check.py --own-kept UIDS    the same for what the engine stated (lab-kept)
    lab/own-connection/check.py --chance FIRST LAST   how many made-up runs, one for each seed from FIRST to before LAST, are red by the
                                                rule's own chance alone, and by which app
    lab/own-connection/check.py --self-test     a made-up run of each plan passes, and each expectation below, broken once, fails
                                                by its own name

TWO PLANS, a run each. The *night*: an hour of forced Doze. The *visits*: 54 minutes with the screen on, in which one app comes back to
the screen twice. The apps' schedules are drawn anew for each run from its seed, which run.txt keeps and the summary says: the
times at which a client asks, at which a server speaks or is late, and each beat's gap.

WHAT IS JUDGED is what the engine's own rule stated, a reading each five minutes, written down by the lab's build itself (kept.txt;
core/net/src/engine/standing.rs). THE RULE is rule.py's, beside which its numbers stand; the engine's lab build folds its lists at 64
signs of life where the product's holds 256, so that an hour tries what a night does. The truth is the lab server's own log, with what
TCP carried by the server's kernel, and the apps' own lines: when each was on the screen, and what it heard.

Judged, each by its name; a run passes only if all of its plan's hold:

    log       each connection the server had is one flow of the log, of its app, under its name, with its start and its end;
              where the server gave the app up as silent, the log may hold it open longer, which is told and not judged
    stated    at each reading, an app whose connection the truth has kept for ten minutes is stated, under its name and no other,
              and of the right stretch; one whose connection was not kept is not
    length    how long it is stated to have been open is the truth, to within a minute or 5 %
    rhythm    the rhythm stated is the one the app or the server was set to, to within 2 s or 5 %, or none
    whose     whose beat it is, the app's or the server's, and whether the app sent anything
    bytes     what is stated to have been sent and received is what the server's kernel carried in that time, to within 5 % and an
              exchange
    first     how many exchanges are stated to have been begun by the server is what its own log says, to within one
    noted     whether the app's notification could show
    never     the app built for push, the poller, the download, the stream, the connection left idle, the clients that ask at random
              times, the one whose server is late, and the one that syncs: stated at no reading
    stretches the app that came back to the screen is stated of each of its three stretches, each with its own rhythm, and the one
              whose beat slows down with its new one
    alike     rule.py, fed from the engine's trace and the apps' own lines, states the same of each of the lab's apps
    full      an app is stated for longer than a list holds
    stack     the connection kept by TCP's keep-alive alone is not stated, and the log's packets give its time and its rhythm, to
              within a fifth
    push      an app's call finds the app that declares Google's components, and each other push service's, and no other
    exempt    an app's call tells which of the lab's apps the run exempted from battery optimisation, before and after
    service   an app with usage access reads which of the lab's apps ran a foreground service

A RUN CAN BE RED BY CHANCE ALONE. Six apps speak at times drawn at random, and the rule finds a rhythm in such times now and then: a
client of `never` is then stated, or the messenger or the server's heartbeat is given a rhythm that is not its own. By --chance that
is 9 of 3,000 runs, so one job in some three hundred, and of a set of eight jobs about one set in forty. Such a run is red all the
same, since the rule was wrong in it, and `alike` holds in it. It is no reason to change the rule or an expectation: the next run, of
other schedules, tells it from a fault, which comes again. Two such runs in one set are no chance.

Told and not judged: a poller whose server keeps its connection, data every three seconds, what a bound of five minutes would have
stated, and every other app of the device.

Exit: 0 passes, 1 fails, 2 the run is not whole, so that the version is not judged.
"""
import argparse
import bisect
import collections
import importlib.util
import json
import pathlib
import random
import re
import sys
import tempfile
import types

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parents[1]


def module(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    made = importlib.util.module_from_spec(spec)
    sys.modules[name] = made
    spec.loader.exec_module(made)
    return made


bursttrace = module("bursttrace", ROOT / "scripts/real-apps/bursttrace.py")
rule = module("rule", HERE / "rule.py")

PACKAGE = "org.visadahyu.lab.connfixture"
Role = collections.namedtuple("Role", "name plans kind hold exempt notify asked")
NIGHT, VISITS = "night", "visits"


def dotted(times):
    return ".".join(map(str, times))


def roles(seed, plan=None):
    """Every app of a run, with the schedules its seed draws. `own` keeps a connection; `stack` by TCP's keep-alive alone; `never`
    looks like it and is not; `told` is told and not judged. A client asks at random, with nothing of a rhythm in it: each gap by
    itself, however long the one before was."""
    r = random.Random(f"bh7-{seed}")
    made = []

    def role(name, plans, kind, hold, exempt=False, notify=False, **asked):
        made.append(Role(name, plans, kind, hold, exempt, notify, asked))

    def random_times(mean, limit, until):
        times, at = [0], 0
        while (at := at + max(1, round(min(limit, r.expovariate(1 / mean))))) < until:
            times.append(at)
        return times

    both = (NIGHT, VISITS)
    every = {name: r.randint(*between) for name, between in {
        "fgs": (25, 45), "fgsx": (50, 80), "none": (25, 60), "nonex": (25, 60), "svcx": (150, 280), "alone": (35, 60), "heart": (35, 60),
        "pinged": (35, 60), "player": (50, 70), "slow-before": (25, 45), "slow-after": (80, 110)}.items()}
    # A server gives up an app that missed three of its signs of life, as servers do.
    keeps = lambda name: {"every": every[name], "quiet": round(3.3 * every[name])}
    role("fgs", both, "own", "fgs", notify=True, do="ws", beat="ping", drop=420, **keeps("fgs"))
    role("fgsx", (NIGHT,), "own", "fgs", exempt=True, do="ws", beat="message", push=1, **keeps("fgsx"))
    role("none", (NIGHT,), "own", "none", do="ws", beat="ping", **keeps("none"))
    role("nonex", (NIGHT,), "own", "none", exempt=True, do="ws", beat="ping", **keeps("nonex"))
    role("svcx", (NIGHT,), "own", "service", exempt=True, do="ws", beat="empty", **keeps("svcx"))
    # A messenger with no sign of life of its own: the server speaks at uneven seconds, and the app answers.
    says, at = [], 0
    while (at := at + min(590, 22 + round(r.expovariate(1 / 130)))) < 3_660:
        says.append(at)
    role("irregular", both, "own", "fgs", do="ws", beat="none", says=dotted(says))
    # The server alone speaks, and the app never answers; the same with nothing that holds the app, which Doze cuts off.
    role("alone", (NIGHT,), "own", "fgs", do="ws", beat="none", ticks=every["alone"])
    role("alonecut", (NIGHT,), "own", "none", do="ws", beat="none", ticks=every["alone"])
    # A server's heartbeat beside the app's own requests, and a server that pings an idle connection, as HTTP/2 servers do.
    role("heart", both, "own", "fgs", do="ws", beat="none", ticks=every["heart"], talks=dotted(random_times(400, 1_500, 3_600)[1:]))
    role("pinged", (NIGHT,), "own", "fgs", do="ws", beat="none", pings=every["pinged"])
    # A player with its notification: a control connection, and beside it one that fills its buffer from the same place.
    role("player", both, "own", "fgs", notify=True, do="ws", beat="ping", beside=1, **keeps("player"))
    # A beat that slows down, and one that is another each time the app comes back to the screen.
    role("slows", both, "own", "fgs", do="ws", beat="ping", quiet=400, every=every["slow-before"], steps=f"960:{every['slow-after']}")
    role("returns", (VISITS,), "own", "fgs", do="ws", beat="ping", quiet=400, rates=dotted((r.randint(25, 40), r.randint(75, 95), r.randint(50, 65))))
    role("stack", (NIGHT,), "stack", "fgs", do="stack", every=30)
    role("push", (NIGHT,), "never", "none", do="fetch", size=2000)
    role("poll", (NIGHT,), "never", "fgs", do="poll", every=180, idle=75, size=2000)
    role("download", (NIGHT,), "never", "fgs", do="download", pace=8000)
    role("stream", (NIGHT,), "never", "fgs", do="stream", every=10, size=160000)
    role("idle", (VISITS,), "never", "fgs", do="idle", idle=660, again=60, size=2000)
    # Clients that ask at random times on one connection, and let go of it once nothing was asked for long enough.
    for name in ("pool", "pool2", "pool3"):
        role(name, both, "never", "fgs", do="pool", asks=dotted(random_times(r.choice((45, 90, 150, 240)), 900, 3_300)), leaves=900, again=60, size=400)
    asks = random_times(r.choice((60, 90, 150)), 600, 3_300)
    role("late", both, "never", "fgs", do="pool", asks=dotted(asks), waits=dotted(r.randint(6, 18) if r.random() < 0.3 else 0 for _ in asks), leaves=600, again=60, size=400)
    role("syncs", both, "never", "fgs", do="syncs", beat="ping", every=r.randint(8, 14), lasts=60, again=r.randint(240, 420))
    role("pollk", (VISITS,), "told", "fgs", do="poll", every=180, size=300)
    role("chatty", (NIGHT,), "told", "fgs", do="ws", beat="ping", every=3, quiet=30)
    return [one for one in made if plan is None or plan in one.plans]


# A night in an hour: (phase, seconds, when the app built for push is woken). Doze's own times are hours; run.sh forces each step. The
# first phase is long enough for an app that Doze then cuts off to have been stated.
PHASES = {
    NIGHT: [("screen-off", 780, 180), ("light", 600, 300), ("light-window", 75, 0), ("deep", 900, 450), ("deep-window", 90, 0), ("deep-again", 540, 270),
            ("awake", 240, 120)],
    # The app `returns` comes to the screen for three minutes, and for a moment.
    VISITS: [("away", 1_020, 0), ("visit", 180, 0), ("away-2", 1_020, 0), ("moment", 5, 0), ("away-3", 1_020, 0)],
}
# What `dumpsys deviceidle` must say in this share of a phase's samples for the phase to be what it is called. Forcing light
# Doze does not hold back its own windows, which its alarm opens after some minutes (DeviceIdleController, android15-release).
STATES = {"light": ("light", "IDLE", 0.5), "deep": ("deep", "IDLE", 0.8), "deep-again": ("deep", "IDLE", 0.8)}

ALL = ["log", "stated", "length", "rhythm", "whose", "bytes", "first", "noted", "never", "stretches", "alike", "full", "stack", "push", "exempt", "service"]
JUDGED = {NIGHT: ALL, VISITS: [name for name in ALL if name not in ("full", "stack", "push", "exempt", "service")]}
# The components of each push service that fixture/push and fixture/pushes declare (fixture/src/.../ConnReader.java asks for them).
GOOGLE = {("service", "com.google.firebase.MESSAGING_EVENT"), ("receiver", "com.google.android.c2dm.intent.RECEIVE")}
OTHERS = {("service", a) for a in ("com.huawei.push.action.MESSAGING_EVENT", "com.hihonor.push.action.MESSAGING_EVENT",
                                   "com.heytap.mcs.action.RECEIVE_MCS_MESSAGE", "com.heytap.msp.push.RECEIVE_MCS_MESSAGE",
                                   "org.unifiedpush.android.connector.PUSH_EVENT")} | {
          ("receiver", a) for a in ("org.unifiedpush.android.connector.MESSAGE", "com.xiaomi.mipush.RECEIVE_MESSAGE",
                                    "com.vivo.pushclient.action.RECEIVE", "com.amazon.device.messaging.intent.RECEIVE")}

CHANCE, CHANCE_OF = 9, 3_000  # Runs red by chance alone, of so many made-up ones: --chance 0 3000.
RED = 686  # The seed of one of them, by a client that the rule states.
AT_RANDOM = ("pool", "pool2", "pool3", "late", "irregular", "heart")  # The apps whose times are drawn at random.
GRACE = 30  # ADR 0046's "in use" grace after an app left the screen, in seconds.
LINGER = 30  # The engine writes a TCP flow's last record 30 s after its relay ended (Limits::close_linger).
LAB_FULL = 64  # The signs of life a list of the engine's lab build holds (standing.rs, `bounds`).
EDGE = 60  # Seconds on either side of the ten minutes in which nothing is judged.
ALERTS = (23, 24, 31, 48)  # TLS's closing alert, whole in its record: ChaCha20 in 1.2, 1.3, and AES-GCM in 1.2; and two of them.
NOT_IN_USE = (2, 3)  # LogRecord's states: with its notification, in the background.
PROBE = 52  # A TCP keep-alive in the tunnel: 20 bytes of IP, 20 of TCP, 12 of its timestamps.
HOST = "{}.bh7.invalid"


class NotWhole(Exception):
    """The run does not hold what the check needs."""


def median(values):
    ordered = sorted(values)
    return ordered[len(ordered) // 2]


# --- Reading the run's files ------------------------------------------------------------------------------------------

Conn = collections.namedtuple("Conn", "role number opened closed why beats pushes ticks gets carried")
# Times in seconds of the device's clock, with their fractions; `carried` is (when, from the app, to it) at each event.


class Flow:
    """One connection as the engine saw it: its log records and the trace's counts."""

    def __init__(self, uid, ident):
        self.uid, self.ident, self.segments, self.events = uid, ident, [], []
        self.name, self.port, self.protocol, self.ended = "", 0, 6, False

    def close(self):
        self.segments.sort()
        # By time alone: within a millisecond the order is the engine's own, which says who spoke first.
        self.events.sort(key=lambda e: e[0])
        self.start, self.end = self.segments[0][0], max(s[1] for s in self.segments)
        self.starts = [s[0] for s in self.segments]
        self.closed = None
        if self.ended:
            # The engine knows when a side closed. Here it is the last bytes, where they are the record's end or an alert's.
            last = self.events[-1][0] if self.events else self.end
            tail = sum(size for at, _, size in self.events if last - at < 1)
            # In whole seconds, as the engine and rule.py count: bytes that ended a full exchange's gap before the record did are a sign of life
            # of their own (run 51849476547, Android 12: a network cut 4.4 s and five seconds of the clock after the server's last word).
            self.closed = last if int(self.end) - int(last) < rule.GAP or (self.end - last <= LINGER and tail in ALERTS) else self.end

    def record(self, at):
        """The record that holds a moment: (start, end, state, up, down, the tunnel's up, its down)."""
        return self.segments[max(0, bisect.bisect_right(self.starts, at) - 1)]

    def seconds(self):
        """The seconds in which it had bytes: (second, up, down, who sent the first, who the last)."""
        out = []
        for at, down, size in self.events:
            second, who = int(at), rule.SERVER if down else rule.APP
            if not out or out[-1][0] != second:
                out.append([second, 0, 0, who, who])
            out[-1][2 if down else 1] += size
            out[-1][4] = who
        return out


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
        self.plan, self.seed = self.info.get("plan"), self.info.get("seed", "")
        if self.plan not in PHASES or not self.seed.isdigit():
            raise NotWhole("the run does not say its plan and its seed")
        self.roles = roles(int(self.seed), self.plan)
        self.by_name = {r.name: r for r in self.roles}
        if without := [r.name for r in self.roles if r.name not in self.uids]:
            raise NotWhole(f"no UID of {', '.join(without)}")
        if self.info.get("setups-before") != self.info.get("setups-after") or not self.info.get("setups-before", "").isdigit():
            raise NotWhole(f"the tunnel was set up again during the run, which can cut a connection ({self.info.get('setups-before')} to {self.info.get('setups-after')})")
        if self.info.get("routes") != "whole":
            raise NotWhole("the run began before the tunnel's routes were whole")
        self.phases = [(w[0], int(w[1]), int(w[2])) for w in (line.split() for line in self.read("phases.tsv").splitlines()) if len(w) == 3]
        if [p[0] for p in self.phases] != [p[0] for p in PHASES[self.plan]]:
            raise NotWhole(f"the run's phases are not whole: {', '.join(p[0] for p in self.phases) or 'none'}")
        self.background = int(self.info["background"]) / 1000 + GRACE
        self.night = (self.phases[0][1], self.phases[-1][2])
        self.samples = [w for w in (line.split("\t") for line in self.read("states.tsv").splitlines()) if len(w) >= 4]
        self.server()
        self.engine()
        self.said()
        self.stated()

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
            at, key = (r["t"] - self.apart) / 1000, (r["role"], r["conn"])
            if r["what"] == "open":
                now[key] = Conn(*key, at, [None], [""], [], [], [], [], [])
                self.conns[r["role"]].append(now[key])
            elif key not in now:
                continue
            conn = now[key]
            if "in" in r:
                conn.carried.append((at, r["in"], r["out"]))
            if r["what"] == "closed" and r["why"] != "server-stopped":
                conn.closed[0], conn.why[0] = at, r["why"]
            elif r["what"] in ("beat", "push", "tick", "get"):
                {"beat": conn.beats, "push": conn.pushes, "tick": conn.ticks, "get": conn.gets}[r["what"]].append(at)

    def engine(self):
        flows = {}
        for r in map(json.loads, self.read("log-night.jsonl").splitlines()):
            if r["kind"] != "segment" or r["uid"] is None:
                continue
            flow = flows.setdefault(r["flow"], Flow(r["uid"], r["flow"]))
            flow.segments.append((r["start"] / 1000, r["end"] / 1000, r["state"], r["up"], r["down"], r["wireUp"], r["wireDown"]))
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
                flows[e.flow].events.append(((trace.wall_start + e.t) / 1000, e.down, e.bytes))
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
                self.freezer.append((float(m[1]), m[2] or "lifted", m[3] or "-"))
        self.facts = {name: facts(self.read(f"facts-{name}.txt"), name) for name in ("before", "after", "end")}

    def stated(self):
        """What the engine stated: [(moment, {UID: {(name, port): statement}})], each time by the device's clock."""
        self.readings = []
        for line in self.read("kept.txt").splitlines():
            words = line.split()
            if words[:1] == ["kept-read"]:
                boot, wall = int(words[1]), int(words[2])
                self.readings.append((wall, collections.defaultdict(dict)))
            elif words[:1] == ["kept"]:
                if not self.readings or int(words[1]) != boot:
                    raise NotWhole("the engine's statements are not whole")
                begun, until, seconds, lines, signs = (int(w) for w in words[5:10])
                self.readings[-1][1][int(words[2])][words[4], int(words[3])] = rule.Statement(
                    begun - boot + wall, until - boot + wall, seconds, lines, signs, None if words[10] == "-" else int(words[10]),
                    {"a": rule.APP, "s": rule.SERVER, "-": None}[words[11]], int(words[12]), int(words[13]), int(words[14]), words[15] == "1", words[16] == "1", 0, 0)
        self.readings = [(at, said) for at, said in self.readings if self.background < at <= self.night[1]]
        if len(self.readings) < (self.night[1] - self.background) / rule.KEPT:
            raise NotWhole(f"the engine wrote down {len(self.readings)} readings of its rule alone")

    def of(self, name):
        return self.flows.get(self.uids[name], [])

    def used(self, name):
        """The times in which the app was in use, by its own word, with ADR 0046's grace: [(from, until)]."""
        out = []
        for x in sorted(self.lines[name], key=lambda x: (int(x["at"]), x.get("kind") != "shown")):
            if x.get("kind") == "shown" and (not out or out[-1][1] is not None):
                out.append([int(x["at"]) / 1000, None])
            elif x.get("kind") == "left" and out:
                out[-1][1] = int(x["at"]) / 1000 + GRACE
        return [(a, b if b is not None else float("inf")) for a, b in out]

    def out(self, name, at):
        """The times out of use up to `at`, after the app was opened."""
        used = [u for u in self.used(name) if u[0] <= at]
        return [(b, min(at, n[0])) for (_, b), n in zip(used, [*used[1:], (at, at)]) if b < min(at, n[0])]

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


# --- The truth, by the server's log and the apps' own lines -----------------------------------------------------------

Truth = collections.namedtuple("Truth", "begun until seconds gap server carried stretch beats")


def signs(run, r):
    """Each connection's signs of life as the truth has them: [(conn, [(when, begun by the server)])]. Every frame of the app's the
    server heard, and, where the server speaks and the app does not answer, each message the app itself says it heard."""
    out = []
    for conn in run.conns[r.name]:
        # The server's clock has milliseconds, and an app can answer within one: a push stands before the answer of the same moment
        # (run 52039025672 took two of ten for the app's own).
        own = sorted([(t, False) for t in conn.beats] + [(t, True) for t in conn.pushes], key=lambda sign: (sign[0], not sign[1]))
        heard = []
        last = None
        for t, server in own:
            if last is None or t - last >= rule.GAP:
                heard.append([t, server, not server])
            else:
                heard[-1][2] |= not server
            last = t
        # What comes less than five seconds before the connection's end is of the exchange that ends it.
        ends = conn.closed[0] - rule.GAP if conn.closed[0] and conn.why[0] != "quiet" else float("inf")
        heard = [(t, server) for t, server, answered in heard if answered and t < ends]
        if "ticks" in r.asked:
            heard += [(int(x["at"]) / 1000, True) for x in run.lines[r.name] if x.get("kind") == "tick" and int(x["conn"]) == conn.number]
        out.append((conn, sorted(heard)))
    return out


def gap_at(run, r, begun, conn):
    """The gap of the beat in a stretch that began at `begun`: what the app or the server was set to; None for none."""
    a = r.asked
    if "rates" in a:
        rates = [int(x) for x in a["rates"].split(".")]
        return rates[min(len(rates) - 1, sum(used[0] < begun for used in run.used(r.name)) - 1)]
    return next((int(a[k]) for k in ("every", "ticks", "pings") if k in a), None)


def truth(run, r, at):
    """The newest stretch that lasted ten minutes by the moment `at`, or None. Not as the rule reads it: from the end of each time out
    of use, it walks back from each sign of life the truth has to the one before, on whatever connection, as long as no more passed
    than an app that opens its connection again needs: a period to the drop, one to the next sign, and ten seconds to connect; ten
    minutes for one with no period. An exchange that is not over yet is not taken."""
    all_signs = [(t, server, conn) for conn, heard in signs(run, r) for t, server in heard if t >= conn.opened + rule.OPENING]
    out = run.out(r.name, at)
    for index, (a, b) in reversed(list(enumerate(out))):
        inside = sorted((t, server, conn) for t, server, conn in all_signs if a <= t <= min(b, at - rule.GAP - 1))
        # A connection counts from its third sign of life on, as the rule says it.
        heard = collections.Counter(conn.number for *_, conn in inside)
        inside = [s for s in inside if heard[s[2].number] >= rule.EXCHANGES]
        while inside:
            conn = inside[-1][2]
            gap = gap_at(run, r, a, conn)
            longest = 2 * gap + 10 if gap else rule.QUIET
            step = None
            if "steps" in r.asked:
                # Once the new gap can be known, the walk goes back to the last beat before the step and no further.
                when, after = (int(x) for x in r.asked["steps"].split(":"))
                turn = conn.opened + when
                if sum(t > turn for t, *_ in inside) > rule.CHOSEN + 1 and inside[-1][0] - turn > rule.KEPT + EDGE:
                    step, gap, longest = turn, after, 2 * after + 10
            first = len(inside) - 1
            while first and inside[first][0] - inside[first - 1][0] <= longest and not (step and inside[first][0] - inside[first - 1][0] < (after + int(r.asked["every"])) / 2):
                first -= 1
            walk = inside[first:]
            begun, seconds, before = None, 0, None
            for t, _, conn in walk:
                since = max(conn.opened, a)
                if begun is None:
                    begun = since if t - since <= longest and not step else t
                    before = begun
                seconds += t - max(before, min(since, t))
                before = t
            until = walk[-1][0]
            if seconds >= rule.KEPT:
                return Truth(begun, until, seconds, gap, sum(server for _, server, _ in walk), carried(run, r, begun, until), index, len(walk))
            inside = inside[:first]
    return None


def carried(run, r, begun, until):
    """What the server's kernel carried between two moments, from the app and to it, on all of its connections."""
    total = [0, 0]
    for conn in run.conns[r.name]:
        def upto(t):
            i = bisect.bisect_right([c[0] for c in conn.carried], t) - 1
            return conn.carried[i][1:] if i >= 0 else (0, 0)
        before, after = upto(begun) if conn.opened < begun - 1 else (0, 0), upto(until + 2)
        total = [total[0] + max(0, after[0] - before[0]), total[1] + max(0, after[1] - before[1])]
    return tuple(total)


# --- The rule, fed from the engine's trace ----------------------------------------------------------------------------

def by_rule(run, uid, name, moments, kept=rule.KEPT, full=LAB_FULL):
    """What rule.py states of an app at each moment: {moment: {(name, port): statement}}. Its bytes are the trace's; when it was in
    use, the app's own word, or the log's records for an app that is not the lab's."""
    events, ticks = [], [int(x["at"]) // 1000 for x in run.lines.get(name, ()) if x.get("kind") == "tick"]
    for flow in run.flows.get(uid, []):
        if flow.protocol != 6:
            continue
        place, line = (flow.name, flow.port), flow.ident
        events.append((int(flow.start), 1, "o", place, line))
        for second, up, down, first, last in flow.seconds():
            record = flow.record(second + 1)
            # Whether the app's stack acknowledged what the server alone sent: the app's own word where it is the lab's.
            acked = up > 0 or (("ticks" not in run.by_name[name].asked or any(abs(t - second) <= 2 for t in ticks)) if name in run.by_name
                               else record[5] - record[3] >= rule.ACK)
            events.append((second, 2, "s", place, line, up, down, first, last, acked, record[2] == 2))
        if flow.closed is not None:
            events.append((int(flow.closed), 3, "c", place, line))
        if name not in run.by_name:
            events += [(int(a), 0, "u", None, int(b) + 1) for a, b, state, *_ in flow.segments if state not in NOT_IN_USE]
    if name in run.by_name:
        events += [(int(a), 0, "u", None, int(min(b, 1e11)) + 1) for a, b in run.used(name)]
        # The app is opened after the engine began to look, and nothing of before counts.
    places = {e[3]: rule.Place(kept, full) for e in events if e[3]}
    out, wait = {}, sorted(moments)
    for at, _, what, place, *more in sorted([*events, (float("inf"), 0, "end", None)], key=lambda e: e[:2]):
        while wait and wait[0] < at:
            moment = wait.pop(0)
            out[moment] = {p: said for p, one in places.items() if (said := one.read(moment))}
        if what == "u":
            for one in places.values():
                one.used(at, more[0])
        elif what == "o":
            places[place].opened(more[0], at)
        elif what == "c":
            places[place].closed(more[0], at)
        elif what == "s":
            places[place].second(more[0], at, *more[1:])
    return out


def by_stack(flows, at):
    """The time a connection was open with no byte of the app's and packets all the same, and the packets the app sent, by
    the log's records alone: (seconds, packets)."""
    seconds = packets = 0
    for flow in flows:
        for start, end, state, up, down, wire_up, _ in flow.segments:
            if state in NOT_IN_USE and end <= at and up == down == 0 and wire_up >= rule.EXCHANGES * PROBE:
                seconds += end - start
                packets += wire_up / PROBE
    return seconds, packets


# --- The verdict ------------------------------------------------------------------------------------------------------

class Verdict:
    def __init__(self):
        self.judged = collections.defaultdict(list)
        self.facts, self.missing, self.rows, self.unasked = [], [], [], []  # `unasked`: the apps that the truth had stated at no reading.

    def judge(self, name, ok, detail):
        self.judged[name].append((ok, detail))


def minutes(seconds):
    return f"{seconds / 60:.1f} min"


def say(said, ident=None):
    s = said
    beat = (f"{'the server' if s.by == rule.SERVER else 'the app'} about every {s.rhythm} s" if s.rhythm
            else f"no steady rhythm, {s.server} begun by the server")
    return (f"{ident + ': ' if ident else ''}open for {minutes(s.seconds)} in {s.lines} connection(s), {s.signs} signs of life, {beat}, "
            f"{s.sent} bytes sent and {s.received} received{', its notification could show' if s.noted else ''}{'' if s.answered else ', the app sent nothing'}")


def look(run):
    v = Verdict()
    if run.plan == NIGHT:
        for name, (which, state, share) in STATES.items():
            _, start, end = next(p for p in run.phases if p[0] == name)
            inside = [w[1 if which == "light" else 2] for w in run.samples if start <= int(w[0]) <= end]
            if inside.count(state) < share * len(inside) or not inside:
                v.missing.append(f"the phase {name} was not Doze's: {collections.Counter(inside).most_common(3)}")
    if refused := [n for n, lines in run.lines.items() if any(x.get("kind") == "refused" for x in lines)]:
        v.missing.append(f"refused to run: {', '.join(refused)}")
    if lifted := [at for at, what, _ in run.freezer if what == "lifted" and run.night[0] <= at <= run.night[1]]:
        v.missing.append(f"the freezer was lifted {len(lifted)} times in the night, as each `dumpsys activity service` lifts it: every "
                         "frozen app ran again for some seconds")
    if absent := [r.name for r in run.roles if not run.conns[r.name]]:
        v.missing.append(f"never reached the lab's server: {', '.join(absent)}")
    if unsaid := [r.name for r in run.roles if r.kind in ("own", "stack") and not run.out(r.name, run.night[1])]:
        v.missing.append(f"never said that they left the screen: {', '.join(unsaid)}")
    if v.missing:
        return v

    moments = [at for at, _ in run.readings]
    mirror = {r.name: by_rule(run, run.uids[r.name], r.name, moments) for r in run.roles}
    look_at_log(run, v)
    seen = {}
    for r in run.roles:
        seen[r.name] = look_at_role(run, v, r)
        look_alike(run, v, r, mirror[r.name])
    if not any(seen.values()):
        v.missing.append("the server saw no app keep a connection, so that there was nothing to state")
    elif v.unasked:
        # What holds these is a foreground service, which nothing cuts off: such an app, or the network under it, broke.
        v.missing.append(f"by the server's log these kept no connection for ten minutes at any reading, so that nothing was asked of them: {', '.join(v.unasked)}")
    look_at_stretches(run, v, seen)
    if run.plan == NIGHT:
        longest = max((s.signs for _, said in run.readings for r in run.roles if r.kind == "own" for s in said[run.uids[r.name]].values()), default=0)
        v.judge("full", longest > LAB_FULL, f"an app was stated for {longest} signs of life, of which a list holds {LAB_FULL}")
        look_at_stack(run, v)
        look_at_facts(run, v)
    told(run, v, moments, mirror)
    return v


def look_at_log(run, v):
    for r in run.roles:
        flows, taken = sorted(run.of(r.name), key=lambda f: f.start), set()
        wrong, held, count = [], [], 0
        for conn in run.conns[r.name]:
            if conn.opened > run.night[1] - 5:
                continue
            count += 1
            near = [f for f in flows if f.ident not in taken and f.name == HOST.format(r.name) and abs(f.start - conn.opened) <= 10]
            if not near:
                wrong.append(f"no flow for its connection {conn.number}, opened in {run.phase(conn.opened)}")
                continue
            flow = min(near, key=lambda f: abs(f.start - conn.opened))
            taken.add(flow.ident)
            closed = conn.closed[0]
            if closed and conn.why[0] == "quiet":
                # The app went silent: where Android cut it off from the network, its end of the connection cannot close.
                held.append((flow.end if flow.ended else run.night[1]) - closed)
                continue
            # A connection the night's end cut short may have its last record still to come.
            if closed and closed < run.night[1] - 2 * LINGER and not (flow.ended and -5 <= flow.end - closed <= 2 * LINGER):
                wrong.append(f"its connection {conn.number} ended by the server at {run.phase(closed)}, "
                             + (f"{flow.end - closed:+.0f} s in the log" if flow.ended else "open in the log"))
        v.judge("log", not wrong, f"{r.name}: {count} connection(s) at the server, {len(taken)} of them in the log"
                + (f"; {'; '.join(wrong[:3])}" if wrong else ""))
        if held:
            v.facts.append(f"{r.name}: {len(held)} connection(s) the server ended because the app was silent; the log held them open "
                           f"up to {minutes(max(held))} longer")


def look_at_role(run, v, r):
    """The engine's statements of a role beside the truth, at each reading: the stretches stated, by their order."""
    wrong = collections.defaultdict(list)
    count, must, last, seen = len(run.readings), 0, None, collections.Counter()
    notified = r.hold == "fgs" and (r.notify or int(run.info["sdk"]) < 33)
    ident = HOST.format(r.name)
    for at, everything in run.readings:
        found = everything[run.uids[r.name]]
        minute = f"at {minutes(at - run.background)}"
        true = truth(run, r, at) if r.kind == "own" else None
        v.rows.append([r.name, minute, minutes(true.seconds) if true else "-", "; ".join(say(s, n) for (n, _), s in found.items()) or "-"])
        if r.kind == "never" and found:
            wrong["never"].append(f"{minute}: {say(*found.values())}")
        if r.kind != "own":
            continue
        gap = true and true.gap
        # While a beat that slowed down is not known by the new one yet, the time before it and the time with it are both true.
        if "steps" in r.asked and (not true or gap == r.asked["every"]) and any(c.opened + int(r.asked["steps"].split(":")[0]) < at for c in run.conns[r.name]):
            continue
        # A minute each way of the ten is neither's, nor is a beat that has not come once more than the rule asks for.
        if true and true.seconds >= rule.KEPT + EDGE and (not gap or true.beats > rule.TIMES + 2):
            must += 1
            if len(found) != 1 or next(iter(found))[0] != ident:
                wrong["stated"].append(f"{minute}: kept for {minutes(true.seconds)}, stated {[say(s, n) for (n, _), s in found.items()] or 'nothing'}")
                continue
            s, = found.values()
            # A sign of life of the reading's own second or two may be over for the one and not for the other, and a connection's third
            # brings its first two with it.
            true = min((t for t in (true, truth(run, r, at + 3)) if t), key=lambda t: abs(t.until - s.until))
            if abs(s.until - true.until) > (gap or 60) + 10:
                wrong["stated"].append(f"{minute}: up to {minutes(s.until - run.background)}, where the last sign of life was at {minutes(true.until - run.background)}")
                continue
            last = s
            seen[true.stretch] += 1
            if "steps" in r.asked and gap != r.asked["every"]:
                seen["after"] += 1
            if abs(s.seconds - true.seconds) > max(EDGE, 0.05 * true.seconds):
                wrong["length"].append(f"{minute}: {minutes(s.seconds)} stated, {minutes(true.seconds)} by the truth")
            if (s.rhythm is not None) if not gap else s.rhythm is None or abs(s.rhythm - gap) > max(2, 0.05 * gap):
                wrong["rhythm"].append(f"{minute}: {s.rhythm or 'none'} stated, " + (f"set to {gap} s" if gap else "though it was given none"))
            by = None if not gap else rule.SERVER if "ticks" in r.asked or "pings" in r.asked else rule.APP
            answers = not ("ticks" in r.asked and "talks" not in r.asked)
            if s.by != by or (s.answered != answers and "talks" not in r.asked):
                wrong["whose"].append(f"{minute}: {say(s)}; it is {by or 'nobody'}'s, and the app {'sent' if answers else 'sent nothing'}")
            for stated, real, way in ((s.sent, true.carried[0], "sent"), (s.received, true.carried[1], "received")):
                if abs(stated - real) > 0.05 * real + 700 + (165_000 if "beside" in r.asked and way == "received" else 0):
                    wrong["bytes"].append(f"{minute}: {stated} bytes {way} stated, {real} carried by the server's kernel")
            if by != rule.SERVER and abs(s.server - true.server) > 1:
                wrong["first"].append(f"{minute}: {s.server} stated, {true.server} by the server")
            if s.noted != notified:
                wrong["noted"].append(f"{minute}: its notification {'could' if s.noted else 'could not'} show by the statement")
        elif not (true or truth(run, r, at + EDGE)) and found:
            wrong["stated"].append(f"{minute}: stated, {say(*found.values())}, but never kept for ten minutes")
    if r.kind == "never":
        v.judge("never", not wrong["never"], f"{r.name}: stated at {len(wrong['never'])} of {count} readings"
                + (f"; {wrong['never'][0]}" if wrong["never"] else ""))
    if r.kind == "own":
        if not must and r.hold == "fgs":
            v.unasked.append(r.name)
        v.judge("stated", not wrong["stated"], f"{r.name}: {must} of {count} readings had a connection kept by the truth, "
                f"{len(wrong['stated'])} read wrongly" + (f"; {wrong['stated'][0]}" if wrong["stated"] else ""))
        if must:
            for name in ("length", "rhythm", "whose", "bytes", "first", "noted"):
                v.judge(name, not wrong[name], f"{r.name}: " + (wrong[name][0] if wrong[name] else "nothing stated" if last is None else say(last)))
    return seen


def look_alike(run, v, r, mirror):
    """rule.py's statements beside the engine's, field by field."""
    wrong, both = [], 0
    for at, everything in run.readings:
        engine, other = everything[run.uids[r.name]], mirror[at]
        if engine.keys() != other.keys():
            # A stretch that has just lasted, by the one and not by the other yet.
            if all(s.seconds < rule.KEPT + 40 for s in [*engine.values(), *other.values()]):
                continue
            wrong.append(f"at {minutes(at - run.background)}: the engine {[say(s) for s in engine.values()] or 'nothing'}, rule.py {[say(s) for s in other.values()] or 'nothing'}")
            continue
        for place, a in engine.items():
            b, both = other[place], both + 1
            slack = lambda x: 0.03 * x + 200 + (170_000 if "beside" in r.asked else 0)
            alike = (abs(a.until - b.until) <= 6 and abs(a.seconds - b.seconds) <= 12 and abs(a.signs - b.signs) <= 1 and a.by == b.by and (a.rhythm is None) == (b.rhythm is None)
                     and abs((a.rhythm or 0) - (b.rhythm or 0)) <= 1 and abs(a.server - b.server) <= 1 and a.answered == b.answered
                     and abs(a.sent - b.sent) <= slack(b.sent) and abs(a.received - b.received) <= slack(b.received))
            if not alike:
                wrong.append(f"at {minutes(at - run.background)}: the engine {say(a)}; rule.py {say(b)}")
    v.judge("alike", not wrong, f"{r.name}: {both} statement(s) of both" + (f"; {len(wrong)} unlike, the first {wrong[0]}" if wrong else ""))


def look_at_stretches(run, v, seen):
    if "returns" in seen:
        v.judge("stretches", {0, 1, 2} <= set(seen["returns"]), "returns: stated of its stretches " + (", ".join(str(n + 1) for n in sorted(seen["returns"])) or "none")
                + f" of {len(run.out('returns', run.night[1]))}")
    v.judge("stretches", seen["slows"]["after"] > 0, f"slows: stated with its slower beat at {seen['slows']['after']} readings")


def look_at_stack(run, v):
    for r in (r for r in run.roles if r.kind == "stack"):
        flows = run.of(r.name)
        # To the log's own end: its last record is cut when it is exported, some seconds after the night.
        end = max((f.end for f in flows), default=run.night[1])
        left = run.out(r.name, run.night[1])[0][0] - GRACE
        true = sum(min(c.closed[0] or end, end) - max(c.opened, left) for c in run.conns[r.name])
        seconds, packets = by_stack(flows, end)
        gap = seconds / packets if packets else 0
        every = r.asked["every"]
        found = [s for _, said in run.readings for s in said[run.uids[r.name]].values()]
        # The log cuts a record where the state changes and each quarter hour: the first and the last may hold bytes.
        v.judge("stack", not found and seconds >= max(rule.KEPT, 0.75 * true) and abs(gap - every) <= 0.2 * every,
                f"{r.name}: open for {minutes(true)} by the server's log; "
                + (f"stated: {say(found[0])}" if found else "nothing stated") + "; by the log's packets alone, "
                f"{minutes(seconds)} with {packets:.0f} sent, one every {gap:.1f} s")


def look_at_facts(run, v):
    def names(packages):
        return sorted(p.removeprefix(PACKAGE + ".") for p in packages if p.startswith(PACKAGE)) or ["none"]

    for wanted, who in ((GOOGLE, "push"), (OTHERS, "pushes")):
        for kind, action in sorted(wanted):
            found = names(run.facts["after"].found.get((kind, action), set()))
            v.judge("push", found == [who], f"{kind} {action}: {', '.join(found)}")
    exempt = {r.name for r in run.roles if r.exempt}
    for name, wanted in (("before", set()), ("after", exempt), ("end", exempt)):
        found = {p.removeprefix(PACKAGE + ".") for p, yes in run.facts[name].exempt.items() if yes and p.startswith(PACKAGE)}
        asked = {p.removeprefix(PACKAGE + ".") for p in run.facts[name].exempt}
        v.judge("exempt", found == wanted and {r.name for r in run.roles} <= asked,
                f"{name}: {', '.join(sorted(found)) or 'none'} exempt, by an app's own call")
    ran = {p.removeprefix(PACKAGE + ".") for p, n in run.facts["end"].foreground.items() if n and p.startswith(PACKAGE)}
    wanted = {r.name for r in run.roles if r.hold == "fgs"}
    v.judge("service", ran == wanted, f"a foreground service by usage events: {', '.join(sorted(ran)) or 'none'}"
            + ("" if ran == wanted else f"; the run started one in {', '.join(sorted(wanted))}"))


def told(run, v, moments, mirror):
    """The facts of the run that nothing fails on."""
    end = run.night[1]
    known = {uid: name for name, uid in run.uids.items()}
    for r in (r for r in run.roles if r.kind == "told"):
        found = run.readings[-1][1][run.uids[r.name]]
        v.facts.append(f"{r.name}, told and not judged: " + ("; ".join(say(s) for s in found.values()) or "nothing stated"))
    # A bound of five minutes, by rule.py on the same bytes, and the product's own bound of the list.
    five, whole = [], []
    for r in run.roles:
        short, long = by_rule(run, run.uids[r.name], r.name, moments, kept=300), by_rule(run, run.uids[r.name], r.name, moments, full=rule.FULL)
        first = lambda said: next((minutes(at - run.background) for at in moments if said[at]), "never")
        if r.kind == "never":
            five.append(f"{r.name} at {sum(bool(short[at]) for at in moments)} of {len(moments)} readings")
        elif any(short.values()):
            five.append(f"{r.name} first at {first(short)}, not {first(mirror[r.name])}")
        for at in moments:
            for place, s in long[at].items():
                t = mirror[r.name][at].get(place)
                if t is None or abs(s.seconds - t.seconds) > 60:
                    whole.append(f"{r.name} at {minutes(at - run.background)}: {say(s)}, folded at {LAB_FULL} {say(t) if t else 'nothing'}")
    v.facts.append("a bound of five minutes would have stated: " + ("; ".join(five) or "nothing"))
    v.facts.append(f"lists of {rule.FULL} signs of life beside lists of {LAB_FULL}, by rule.py: " + ("; ".join(whole[:3]) if whole else "every statement alike"))
    for r in (r for r in run.roles if r.kind == "own"):
        heard = [t for _, those in signs(run, r) for t, _ in those]
        cells = []
        for phase, start, until in run.phases:
            opens = sum(start <= c.opened < until for c in run.conns[r.name])
            ends = [c.why[0] for c in run.conns[r.name] if c.closed[0] and start <= c.closed[0] < until]
            cells.append(f"{phase} {sum(start <= t < until for t in heard)}" + (f", {opens} opened" if opens else "") + (f", ended {'/'.join(sorted(set(ends)))}" if ends else ""))
        v.facts.append(f"{r.name} ({r.hold}, {'exempt' if r.exempt else 'not exempt'}), signs of life by phase: " + "; ".join(cells))
        failed = collections.Counter(x["why"] for x in run.lines[r.name] if x.get("kind") == "closed")
        if failed:
            v.facts.append(f"{r.name}, why its connections ended, in its own words: " + ", ".join(f"{why} {n}" for why, n in failed.most_common(4)))
    slept = [int(x["up"]) - int(x["awake"]) for lines in run.lines.values() for x in lines if "awake" in x]
    v.facts.append(f"the device slept {(max(slept) - min(slept)) / 1000:.0f} s between the fixtures' first line and their last" if slept else "no fixture's line")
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
    lab = {run.uids[r.name] for r in run.roles}
    others = {}
    for at, everything in run.readings:
        for uid, found in everything.items():
            for (name, port), s in found.items():
                if uid not in lab:
                    others[uid, name, port] = f"{known.get(uid, f'UID {uid}')} {say(s, f'{name} port {port}')}, at {minutes(at - run.background)}"
    v.facts.append("every other app of the device, by the engine: " + ("; ".join(others.values()) or "nothing stated"))
    last = moments[-1]
    traced = [f"{known.get(uid, f'UID {uid}')} {say(s, f'{n} port {p}')}" for uid in run.flows if uid not in lab
              for (n, p), s in by_rule(run, uid, known.get(uid, "-"), [last])[last].items()]
    v.facts.append("the same by rule.py on the trace, at the last reading: " + ("; ".join(traced) or "nothing stated"))


def summary(run, v):
    lines = [f"BH7's lab, {run.plan}, Android {run.info.get('release')} (API {run.info.get('sdk')}), {run.info.get('kind')}, run {run.info.get('run')}, seed {run.seed}", ""]
    judged = JUDGED[run.plan]
    for name in judged:
        for ok, detail in v.judged.get(name, []):
            lines.append(f"{'ok  ' if ok else 'FAIL'} {name}: {detail}")
    failed = [name for name in judged if any(not ok for ok, _ in v.judged.get(name, []))]
    unread = [] if v.missing else [name for name in judged if not v.judged.get(name)]
    lines += [""] + [f"fact {f}" for f in v.facts]
    lines += [f"fact chance alone makes {CHANCE} of {CHANCE_OF:,} runs red, by {', '.join(AT_RANDOM)}, whose times are drawn at random (--chance)", ""]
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
        rows = [["app", "reading", "kept by the truth", "stated by the engine"], *v.rows]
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
    """The workflow's matrix: each version to run with its API level, from the table of pinned images, once for each plan."""
    known = {f[0]: f[1] for f in (line.split("\t") for line in table.splitlines() if line and not line.startswith("#"))}
    named = re.search(r"^Connection-spike-versions: *(.+?) *$", message, re.M)
    wanted = [asked] if asked not in ("", "all") else re.split(r"[ ,]+", named[1]) if named and asked != "all" else list(known)
    if unknown := [v for v in wanted if v not in known]:
        raise ValueError(f"no such version to run: {', '.join(unknown)} (of {', '.join(known)})")
    return json.dumps([{"android": v, "api": known[v], "plan": plan} for v in known if v in wanted for plan in PHASES])


def own_trace(data, uids):
    """One of the trace's files with the events of [uids] and the epochs' markers alone."""
    kept_records = [r for r in bursttrace.records(data) if r[1] == bursttrace.MARKER_FLOW or r[2] in uids]
    head = bursttrace.header(data)
    return bursttrace.HEADER.pack(bursttrace.MAGIC, bursttrace.VERSION, head["flags"], head["wall_start"], head["boot_start"],
                                  head["dropped"], len(kept_records)) + b"".join(bursttrace.RECORD.pack(*r) for r in kept_records)


def own_kept(lines, uids):
    """The engine's statements of [uids] alone, with the moments of every reading."""
    return (line for line in lines if (w := line.split()) and (w[0] == "kept-read" or (w[0] == "kept" and int(w[2]) in uids)))


# --- The self-test: a made-up run -------------------------------------------------------------------------------------

BASE = 1_797_900_000 + 7 * 60  # The made-up device's clock as the last app left the screen, off any quarter hour.
QUARTER = 900


class Night:
    """A made-up run of a plan: each app's connections as the server, the apps and the engine would each have them, changed by a
    test before they are written. Times are seconds after `base`."""

    def __init__(self, plan=NIGHT, seed=1):
        self.plan, self.seed, self.base, self.apart = plan, seed, BASE, 1_234
        self.roles = roles(seed, plan)
        self.phases, at = [], 20
        for name, seconds, _ in PHASES[plan]:
            self.phases.append([name, at, at + seconds])
            at += seconds + 2
        self.end = self.phases[-1][2]
        self.uids = {r.name: 10_200 + i for i, r in enumerate(self.roles)} | {"pushes": 10_240, "reader": 10_241, "advanced": 10_242, "gms": 10_100}
        # Each app leaves the screen as the next one opens, the last one at the base.
        self.left = {r.name: 5 * (i + 1 - len(self.roles)) for i, r in enumerate(self.roles)}
        self.visits = {"returns": [(p[1], p[1] + (180 if p[0] == "visit" else 2)) for p in self.phases if p[0] in ("visit", "moment")]}
        self.lifts, self.known, self.clock = [], dict(self.uids), 0
        self.deep, self.light, self.dropped, self.markers, self.ended = "IDLE", "IDLE", 0, 0, True
        self.states = {r.name: 2 if r.hold == "fgs" and r.notify else 3 for r in self.roles}
        self.info, self.kept = {}, lambda lines: lines
        fgs, exempt = {r.name for r in self.roles if r.hold == "fgs"}, {r.name for r in self.roles if r.exempt}
        self.facts = {n: {"found": {k: {"push"} for k in GOOGLE} | {k: {"pushes"} for k in OTHERS},
                          "exempt": set() if n == "before" else set(exempt), "foreground": set() if n == "before" else set(fgs)}
                      for n in ("before", "after", "end")}
        self.cut = [(p[1], p[2]) for p in self.phases if p[0] in ("light", "deep", "deep-again")]
        self.conns = {r.name: [] for r in self.roles}
        for r in self.roles:
            self.make(r)

    def conn(self, name, opened, closed=None, why="app-closed"):
        """A connection, its opening said already. `said`: (when, who begins, the app's bytes, the server's, what the server's log
        and the app's call it)."""
        made = {"opened": opened, "closed": closed, "why": why, "said": [(opened + 0.3, "a", 1500, 2500, "hello")], "packets": 0}
        self.conns[name].append(made)
        return made

    def make(self, r):
        a, start, end = r.asked, self.left[r.name] - 4, self.end + 30
        do = a["do"]
        if do in ("ws", "syncs"):
            self.websocket(r, start, end)
        elif do == "stack":
            self.conn(r.name, start)["packets"] = a["every"]
        elif do == "fetch":
            for (_, begun, _), (_, _, wake) in zip(self.phases, PHASES[self.plan]):
                if wake:
                    self.conn(r.name, begun + wake, begun + wake + 0.4)["said"].append((begun + wake + 0.35, "a", 200, 2100, "get"))
        elif do == "poll" and "idle" in a:
            for at in range(start, end, a["every"] + 2):
                self.conn(r.name, at, at + a["idle"] + 0.3, "idle")["said"].append((at + 0.4, "a", 200, 2100, "get"))
        elif do == "poll":
            self.conn(r.name, start)["said"] += [(at, "a", 163, 424, "get") for at in range(start + 1, end, a["every"])]
        elif do == "idle":
            for at in range(start, end, a["idle"] + 62):
                self.conn(r.name, at, at + a["idle"] + 0.3, "idle")["said"].append((at + 0.4, "a", 200, 2100, "get"))
        elif do == "pool":
            at, asks = start, [int(s) for s in a["asks"].split(".")]
            waits = [int(s) for s in a["waits"].split(".")] if "waits" in a else [0] * len(asks)
            while at < end:
                c, free = self.conn(r.name, at), 0
                for ask, wait in zip(asks, waits):
                    # A request due while the last one waits goes right behind its answer.
                    ask = max(ask, free)
                    if at + ask + wait >= end:
                        break
                    free = ask + wait + 0.1
                    if wait:
                        c["said"] += [(at + ask, "a", 216, 0, "asked"), (at + ask + wait, "s", 0, 520, "get")]
                    else:
                        c["said"].append((at + ask, "a", 216, 520, "get"))
                last = c["said"][-1][0] + a["leaves"]
                if last < end:
                    c["closed"] = last
                at = last + a["again"]
        elif do == "download":
            self.conn(r.name, start)["said"] += [(at, "s", 0, 8_022, "-") for at in range(start + 1, end)]
        else:
            self.stream(r.name, start, end, a["every"], a["size"])

    def stream(self, name, start, end, every, size):
        self.conn(name, start)["said"] += [(at, "a", 160, size + 200, "get") for at in range(start + every, end, every)]

    def websocket(self, r, start, end):
        a, at, draws = r.asked, start, random.Random(self.seed)
        beat = {"ping": (28, 24), "empty": (28, 24), "message": (45, 39)}.get(a["beat"])
        away = self.cut if r.hold == "none" and not r.exempt else []
        turns = [start] + [begun for begun, _ in self.visits.get(r.name, [])]
        while at < end:
            stop = min(end, at + a["drop"] if "drop" in a else end, at + a["lasts"] if "lasts" in a else end)
            lost = next((begun for begun, until in away if begun < stop and until > at), None)
            stop = min(stop, lost if lost is not None else end)
            c, said = self.conn(r.name, at), []

            def every(t):
                gap = int(a.get("every", 60))
                if "rates" in a:
                    gap = int(a["rates"].split(".")[min(2, sum(turn <= t for turn in turns) - 1)])
                if "steps" in a and t - at >= int(a["steps"].split(":")[0]):
                    gap = int(a["steps"].split(":")[1])
                return gap

            t = at
            while beat and (t := t + every(t)) < stop:
                said.append((t, "a", *beat, "beat"))
            spoken = [at + int(s) for s in a["says"].split(".")] if "says" in a else []
            if a.get("push"):
                t = at
                while (t := t + draws.uniform(40, 400)) < stop:
                    spoken.append(t)
            said += [(t, "s", 44, 68, "push") for t in spoken if t < stop]
            for key, size in (("ticks", (0, 41)), ("pings", (28, 24))):
                n = 1
                # What the server says to an app that was cut off reaches the engine, and no further.
                while key in a and at + n * a[key] < end:
                    t = at + n * a[key]
                    if t < stop:
                        said.append((t, "s", *size, "tick" if key == "ticks" else "push"))
                    elif lost is not None:
                        said.append((t, "s", *size, "lost"))
                    n += 1
            said += [(at + int(s), "a", 45, 39, "beat") for s in a["talks"].split(".") if s and at + int(s) < stop] if "talks" in a else []
            # Those less than a second apart would be one exchange; a second of its own for each keeps the made-up truth plain.
            c["said"] += sorted(said)
            if stop >= end:
                break
            if lost is not None:
                if "quiet" in a:
                    c["closed"], c["why"] = stop + a["quiet"], "quiet"
                    at = next(until for begun, until in away if begun == lost) + 8
                    continue
                break
            c["closed"], c["why"] = stop, "dropped" if "drop" in a else "app-closed"
            at = stop + 2.5 if "drop" in a else at + a["again"]
        if a.get("beside"):
            self.stream(r.name, start + 1, end, 10, 160_000)

    # --- Its files ---

    def write(self, folder):
        folder, base = pathlib.Path(folder), self.base
        (folder / "run.txt").write_text("".join(f"{k} {w}\n" for k, w in ({
            "run": "k1", "kind": "emulator", "sdk": "35", "release": "15", "plan": self.plan, "seed": str(self.seed), "routes": "whole", "setups-before": "2",
            "setups-after": "2", "background": str(base * 1000)} | self.info).items())
            + "".join(f"uid {n} {u}\n" for n, u in self.known.items()) + ("ended\n" if self.ended else ""))
        (folder / "phases.tsv").write_text("".join(f"{n}\t{base + a}\t{base + b}\n" for n, a, b in self.phases))
        (folder / "states.tsv").write_text("".join("\t".join(map(str, [
            base + at, self.light if name == "light" else "OVERRIDE" if name.startswith("deep") else "ACTIVE",
            self.deep if name in ("deep", "deep-again") else "INACTIVE", "false/false", "none:frozen=true"])) + "\n"
            for name, a, b in self.phases for at in range(a + 5, b, 30)))
        server, log, events, fixture, ident = [], [], [], [], 0

        def line(name, at, kind, more=""):
            up = 5_000 + at - (self.clock if at > 0 else 0)
            fixture.append(f"{base + at:.3f}  1  2 I ConnFixture: run=k1 role={name} uid={self.uids[name]} at={round((base + at) * 1000)} "
                           f"up={round(up * 1000)} awake={round((5_000 + at) * 1000)} kind={kind}{more}")

        for r in self.roles:
            name, on = r.name, 0
            if name in self.left and r.kind != "never" or r.asked["do"] != "fetch" and name in self.left:
                left = self.left[name]
                line(name, left - 5, "shown")
                line(name, left, "left")
                for a, b in self.visits.get(name, []):
                    line(name, a, "shown")
                    line(name, b, "left")
            for number, c in enumerate(self.conns[name], 1):
                ident += 1
                on = {"role": name, "conn": number}
                carried = [0, 0]
                said = list(c["said"])
                if c["closed"]:
                    # TLS's closing alerts: the server's alone where the app was cut off, else both.
                    said.append((c["closed"], "s" if c["why"] == "quiet" else "a", 0 if c["why"] == "quiet" else 24, 24, "end"))
                for t, who, up, down, what in sorted(said, key=lambda s: s[0]):
                    carried = [carried[0] + up, carried[1] + down]
                    sent, came = (t + (0.02 if who == "s" else 0), ident, self.uids[name], False, False, up), (t + (0.06 if who == "a" else 0), ident, self.uids[name], True, False, down)
                    events += [e for e in ((sent, came) if who == "a" else (came, sent)) if e[5]]
                    at = {"t": t + 0.03, "in": carried[0], "out": carried[1]} | on
                    if c.get("unserved"):
                        continue
                    if what == "hello":
                        server.append(at | {"what": "open", "path": "/x", "at": round((base + t) * 1000)})
                        line(name, t, "open", f" conn={number} port=1")
                    elif what in ("beat", "push"):
                        server += ([at | {"what": "push", "n": 1}] if what == "push" else []) + ([at | {"what": "beat", "kind": "x", "size": 0, "t": t + 0.05}] if up else [])
                    elif what in ("tick", "lost"):
                        server.append(at | {"what": "tick", "n": 1})
                        if what == "tick":
                            line(name, t, "tick", f" conn={number}")
                    elif what in ("get", "asked"):
                        server.append(at | {"what": what, "size": 1})
                    elif what == "end":
                        server.append(at | {"what": "closed", "why": c["why"]})
                if not c["closed"] and not c.get("unserved"):
                    server.append({"t": self.end + 200, "in": carried[0], "out": carried[1], "what": "closed", "why": "server-stopped"} | on)
                if not c.get("unlogged"):
                    log += self.records(name, ident, c, said)
        for x in server:
            x["t"] = round((x["t"] + base) * 1000) + self.apart
        (folder / "server.jsonl").write_text("".join(json.dumps(x) + "\n" for x in sorted(server, key=lambda x: x["t"])))
        (folder / "log-night.jsonl").write_text("".join(json.dumps(x) + "\n" for x in log))
        (folder / "exempt.txt").write_text("system-excidle,a.b,1\n" + "".join(f"user,{PACKAGE}.{r.name},2\n" for r in self.roles if r.exempt))
        (folder / "fixture.log").write_text("\n".join(fixture) + "\n")
        frozen = [(t, f"I am_{what}: [77,{PACKAGE}.none{more}]") for t, what, more in ((-100, "freeze", ""), (900, "unfreeze", ",19"))]
        frozen += [(t, "D ActivityManager: freezer override set to true") for t in (-90, *self.lifts)]
        (folder / "processes.txt").write_text("".join(f"         {base + t:.3f}   577   620 {said}\n" for t, said in frozen))
        begun = -600
        events = [(round((t - begun) * 1000), *rest) for t, *rest in sorted(events, key=lambda e: e[0])] + [("epoch", 1, n) for n in range(1, self.markers + 1)]
        half = len(events) // 2
        for n, part in enumerate((events[:half], events[half:]), 1):
            (folder / f"trace-{n}.bin").write_bytes(bursttrace.encode(part, wall_start=(base + begun) * 1000, boot_start=77, dropped=self.dropped, still_on=True))
        for name, f in self.facts.items():
            lines = ["sdk 35"] + [f"{kind} {action} {','.join(PACKAGE + '.' + p for p in sorted(who)) or '-'}" for (kind, action), who in f["found"].items()]
            lines += [f"exempt {PACKAGE}.{r.name} {str(r.name in f['exempt']).lower()}" for r in self.roles] + ["events 9"]
            lines += [f"foreground {PACKAGE}.{n} starts=1 stops=0" for n in sorted(f["foreground"])] + ["done"]
            (folder / f"facts-{name}.txt").write_text('Broadcast completed: result=0, data="' + "\n".join(lines) + '\n"\n')
        (folder / "kept.txt").write_text("".join(x + "\n" for x in self.kept(self.engine(folder))))

    def engine(self, folder):
        """What the engine's rule would write down of this run, by rule.py on the run's own files, in the engine's words: its times are
        since the phone started."""
        try:
            run = Made(folder)
        except (NotWhole, KeyError, ValueError):
            return []
        boot, lines = self.base - 5_000, []
        moments = range(self.base - 95, self.base + int(self.end), 300)
        stated = {r.name: by_rule(run, run.uids[r.name], r.name, moments) for r in run.roles}
        for at in moments:
            lines.append(f"kept-read {at - boot} {at}")
            for name, said in stated.items():
                for (host, port), s in said[at].items():
                    lines.append(f"kept {at - boot} {run.uids[name]} {port} {host} {s.begun - boot} {s.until - boot} {s.seconds} {s.lines} {s.signs} {s.rhythm or '-'} "
                                 f"{ {rule.APP: 'a', rule.SERVER: 's', None: '-'}[s.by]} {s.server} {s.sent} {s.received} {int(s.noted)} {int(s.answered)}")
        return lines

    def records(self, name, ident, c, said):
        """The connection's records: cut where the app leaves use or comes back to it, and each quarter hour, as the engine cuts them."""
        # The log's last record of a connection may end up to 30 s after its closing bytes (27.7 s in the second run).
        stop = c.get("logged", c["closed"] + c.get("lag", 0) if c["closed"] else self.end + 13)
        used = [(self.left[name] - 5, self.left[name] + GRACE), *((a, b + GRACE) for a, b in self.visits.get(name, []))] if name in self.left else []
        edges = {t for a, b in used for t in (a, b)} | set(range(-(self.base % QUARTER), int(stop) + 1, QUARTER))
        cuts = sorted({c["opened"], stop, *(t for t in edges if c["opened"] < t < stop)})
        out = []
        for a, b in zip(cuts, cuts[1:]):
            inside = [s for s in said if a <= s[0] < b or s[0] >= b == stop]
            probes = 52 * len([t for t in range(int(c["opened"]) + c["packets"], int(min(stop, c.get("probes", stop))), c["packets"]) if a <= t < b]) if c["packets"] else 0
            up, down = sum(s[2] for s in inside), sum(s[3] for s in inside)
            acks = 52 * sum(s[4] != "lost" for s in inside)
            out.append({"kind": "segment", "flow": ident, "uid": self.uids[name], "start": round((self.base + a) * 1000), "end": round((self.base + b) * 1000), "up": up, "down": down,
                        "wireUp": up + probes + acks, "wireDown": down + probes + 52 * len(inside), "protocol": 6,
                        "continues": b != stop or not c["closed"], "address": "10.0.2.2", "port": 8805, "name": c.get("name", HOST.format(name)),
                        "state": 1 if any(x <= a < y for x, y in used) else self.states[name]})
        return out


def by_chance(seed):
    """The apps with random times that the rule reads wrongly in the made-up night of `seed`, though nothing is wrong with the run: a
    client stated, a rhythm where there is none, or another than the server's. By rule.py on the schedule itself, a reading each five
    minutes."""
    night, wrong = Night(NIGHT, seed), set()
    for r in (r for r in night.roles if r.name in AT_RANDOM):
        place, base, happens = rule.Place(full=LAB_FULL), 10_000, []
        for line, c in enumerate(night.conns[r.name]):
            happens.append((c["opened"], 0, place.opened, (line, int(base + c["opened"]))))
            for at, who, up, down, _ in c["said"]:
                first = rule.APP if who == "a" else rule.SERVER
                last = rule.APP if first == rule.SERVER and up or not down else rule.SERVER
                happens.append((at, 1, place.second, (line, int(base + at), up, down, first, last, True, False)))
            if c["closed"]:
                happens.append((c["closed"], 2, place.closed, (line, int(base + c["closed"]))))
        left = night.left[r.name]
        happens.append((left - 5, -1, place.used, (int(base + left - 5), int(base + left + GRACE))))
        happens += [(at, 3, None, (int(base + at),)) for at in range(-95, int(night.end), 300)]
        for _, _, do, what in sorted(happens, key=lambda h: h[:2]):
            if do:
                do(*what)
                continue
            said = place.read(*what)
            if said and (r.kind == "never" or (said.rhythm is not None if r.name == "irregular" else
                                               said.by != rule.SERVER or abs(said.rhythm - r.asked["ticks"]) > max(2, 0.05 * r.asked["ticks"]))):
                wrong.add(r.name)
    return wrong


class Made(Run):
    """A made-up run read before the engine's statements of it are written."""

    def stated(self):
        self.readings = []


def self_test():
    # A push and its answer of one millisecond are begun by the server; a sign of the app's own is not.
    line = types.SimpleNamespace(beats=[40.0, 90.0, 140.001], pushes=[40.0, 140.0], closed=(None,), why=("",), number=1)
    heard = signs(types.SimpleNamespace(conns={"irregular": [line]}), types.SimpleNamespace(name="irregular", asked={}))
    assert heard == [(line, [(40.0, True), (90.0, False), (140.0, True)])], heard

    def run(change=None, plan=NIGHT, seed=1):
        night = Night(plan, seed)
        if change:
            change(night)
        with tempfile.TemporaryDirectory() as folder:
            night.write(folder)
            return check(folder)

    def failed(text):
        return {line.split()[1].rstrip(":") for line in text.splitlines() if line.startswith("FAIL ")}

    # Schedules drawn anew: a client that asks at random is stated by chance at one run in some hundreds, and none of these is, as
    # --chance says of the same seeds. One that it names is red, by that app and by nothing else.
    for plan in PHASES:
        for seed in range(1, 9):
            text, code = run(plan=plan, seed=seed)
            assert code == 0, text
    assert not any(by_chance(seed) for seed in range(1, 9))
    text, code = run(seed=RED)
    assert code == 1 and by_chance(RED) and failed(text) <= {"never", "rhythm", "whose"}, text
    assert {line.split()[2].rstrip(":") for line in text.splitlines() if line.startswith("FAIL ")} == by_chance(RED), text
    text, _ = run()
    assert re.search(r"^ok   rhythm: fgsx: open for [45]\d\.\d min in 1 connection\(s\), \d+ signs of life, the app about every \d\d s", text, re.M), text
    assert re.search(r"^ok   first: irregular: .* no steady rhythm, \d+ begun by the server", text, re.M), text
    assert re.search(r"^ok   whose: alone: .* the server about every \d\d s, .*, the app sent nothing$", text, re.M), text
    assert re.search(r"^ok   stretches: slows: stated with its slower beat at [1-9]", text, re.M), text
    assert re.search(r"^fact chatty, told and not judged: nothing stated$", text, re.M), text
    assert re.search(r"^fact a bound of five minutes would have stated: .*fgs first at (4|5|6|7|8|9)\.\d min, not 1\d\.\d min", text, re.M), text

    def said(name, change, column=None):
        """The engine's statements of an app changed: a field by its place in the line, or the whole line."""
        def do(night):
            uid = str(night.uids[name])
            def lines(those):
                out = []
                for x in those:
                    w = x.split()
                    if w[0] == "kept" and w[2] == uid:
                        if column is None:
                            out += change(x)
                            continue
                        w[column] = str(change(w[column]))
                    out.append(" ".join(w))
                return out
            before = night.kept
            night.kept = lambda those: lines(before(those))
        return do

    def stated_anyway(name):
        """A statement of an app that has none, at the last reading."""
        def do(night):
            night.kept = lambda those: [*those, f"kept {those[[i for i, x in enumerate(those) if x.startswith('kept-read')][-1]].split()[1]} {night.uids[name]} 8805 {name}.bh7.invalid "
                                        f"4000 5900 1900 1 20 95 a 0 500 600 0 1"]
        return do

    def fact(when, part, change):
        def do(night):
            change(night.facts[when][part])
        return do

    def third(x):
        """Nothing stated of a stretch that began after the last visit."""
        return [] if int(x.split()[5]) > 5_000 + 1_900 else [x]

    def cut_off(name):
        """The engine still counts what the server never had: the app was cut off for most of the night."""
        def do(night):
            for c in night.conns[name]:
                c["said"] = [s if s[0] < 300 else (*s[:4], "-") for s in c["said"]]
        return do

    def late_end(night):
        night.conns["fgs"][2]["logged"] = night.conns["fgs"][2]["closed"] + 200

    every = {
        "log": [(NIGHT, lambda n: n.conns["poll"][3].update(unlogged=True)), (NIGHT, lambda n: n.conns["svcx"][0].update(name="other.invalid")), (NIGHT, late_end)],
        "stated": [(NIGHT, said("svcx", lambda x: [])), (NIGHT, said("fgs", lambda x: [x, x.replace("fgs.bh7", "other.bh7")])), (NIGHT, said("fgs", lambda x: [x.replace("fgs.bh7", "other.bh7")])),
                   (NIGHT, cut_off("nonex")), (VISITS, said("returns", lambda w: int(w) - 700, 6))],
        "length": [(NIGHT, said("nonex", lambda w: int(w) + 400, 7)), (NIGHT, said("nonex", lambda w: int(w) - 400, 7)), (NIGHT, said("fgsx", lambda w: int(w) + 400, 7))],
        "rhythm": [(NIGHT, said("nonex", lambda w: int(w) * 2, 10)), (NIGHT, said("irregular", lambda w: 60, 10)), (NIGHT, said("fgs", lambda w: "-", 10))],
        "whose": [(NIGHT, said("heart", lambda w: "a", 11)), (NIGHT, said("alone", lambda w: 1, 16)), (NIGHT, said("fgs", lambda w: 0, 16))],
        "bytes": [(NIGHT, said("fgs", lambda w: int(w) // 3, 13)), (NIGHT, said("player", lambda w: int(w) // 2, 14)), (NIGHT, said("nonex", lambda w: int(w) + 1_500, 14))],
        "first": [(NIGHT, said("fgsx", lambda w: 0, 12)), (NIGHT, said("irregular", lambda w: int(w) + 3, 12))],
        "noted": [(NIGHT, said("fgs", lambda w: 0, 15)), (NIGHT, said("fgsx", lambda w: 1, 15))],
        "never": [(plan, stated_anyway(name)) for plan, name in ((NIGHT, "pool"), (NIGHT, "late"), (NIGHT, "syncs"), (NIGHT, "poll"), (VISITS, "idle"), (NIGHT, "push"), (NIGHT, "stream"), (NIGHT, "download"))],
        "stretches": [(VISITS, said("returns", third)), (NIGHT, said("slows", lambda x: x and ([] if int(x.split()[10]) > 60 else [x])))],
        "alike": [(NIGHT, said("nonex", lambda w: int(w) + 30, 7)), (NIGHT, said("pinged", lambda w: int(w) + 2, 9)), (NIGHT, stated_anyway("chatty"))],
        "full": [(NIGHT, lambda n: [said(r.name, lambda w: min(int(w), 60), 9)(n) for r in n.roles])],
        "stack": [(NIGHT, lambda n: n.conns["stack"][0].update(packets=0)), (NIGHT, lambda n: n.conns["stack"][0].update(packets=60)), (NIGHT, stated_anyway("stack")),
                  # Its packets for the first 28 minutes alone, to a quarter hour.
                  (NIGHT, lambda n: n.conns["stack"][0].update(probes=1_680))],
        "push": [(NIGHT, fact("after", "found", lambda f: f[("service", "com.google.firebase.MESSAGING_EVENT")].clear())),
                 (NIGHT, fact("after", "found", lambda f: f[("receiver", "com.xiaomi.mipush.RECEIVE_MESSAGE")].add("fgs")))],
        "exempt": [(NIGHT, fact("after", "exempt", lambda e: e.discard("svcx"))), (NIGHT, fact("before", "exempt", lambda e: e.add("fgs")))],
        "service": [(NIGHT, fact("end", "foreground", lambda f: f.discard("poll"))), (NIGHT, fact("end", "foreground", lambda f: f.add("svcx")))],
    }
    assert list(every) == ALL
    for name, changes in every.items():
        for n, (plan, change) in enumerate(changes):
            text, code = run(change, plan)
            assert code == 1 and name in failed(text), f"{name}, broken by {n}, is not told ({code}):\n{text}"
    for only in ("log", "push", "exempt", "service"):
        plan, change = every[only][0]
        assert failed(run(change, plan)[0]) == {only}, only

    # The log's last record may end up to 30 s after a connection's closing bytes; that is no sign of life.
    text, code = run(lambda n: [c.update(lag=27.7) for name in ("fgs", "pool", "syncs") for c in n.conns[name]])
    assert code == 0, text
    # An app Android cut off for the night, and that came back: what was kept is told, and no more.
    def gone(night):
        c = night.conns["nonex"][0]
        c.update(said=[s for s in c["said"] if s[0] < 400], closed=600, why="quiet")

    text, code = run(gone, seed=2)
    assert code == 0 and re.search(r"^ok   stated: nonex: 0 of \d+ readings", text, re.M), text
    # Where Android cut an app off, its connection's end may reach the engine long after the server gave it up: told alone.
    text, code = run(lambda n: [c.update(logged=c["closed"] + 700) for c in n.conns["none"] if c["why"] == "quiet"])
    assert code == 0 and re.search(r"^fact none: \d connection\(s\) the server ended because the app was silent; the log held them open up to 11\.7 min longer", text, re.M), text

    # A run that is not whole is never judged, and says why.
    for change, why in ((lambda n: setattr(n, "deep", "ACTIVE"), "the phase deep was not Doze's"), (lambda n: setattr(n, "light", "INACTIVE"), "the phase light"),
                        (lambda n: setattr(n, "dropped", 3), "dropped 6 counts"), (lambda n: setattr(n, "markers", 1), "started anew"),
                        (lambda n: setattr(n, "ended", False), "stopped before its end"), (lambda n: n.phases.pop(), "phases are not whole"),
                        (lambda n: n.conns.__setitem__("poll", []), "never reached the lab's server: poll"),
                        (lambda n: [c.update(said=c["said"][:1]) for r in n.roles if r.kind == "own" for c in n.conns[r.name]], "nothing to state"),
                        (lambda n: [c.update(said=[s for s in c["said"] if s[0] < 400]) for c in n.conns["alone"]], "nothing was asked of them: alone"),
                        (lambda n: n.known.pop("pool"), "no UID of pool"), (lambda n: n.left.pop("svcx"), "never said that they left the screen: svcx"),
                        (lambda n: setattr(n, "clock", 9), "the device's clock was set"), (lambda n: n.lifts.append(700), "the freezer was lifted 1 times in the night"),
                        (lambda n: n.info.update({"setups-after": "3"}), "the tunnel was set up again during the run"), (lambda n: n.info.update(routes="halves"), "before the tunnel's routes were whole"),
                        (lambda n: n.info.update(seed="-"), "its plan and its seed"), (lambda n: setattr(n, "kept", lambda x: x[:4]), "readings of its rule alone")):
        text, code = run(change)
        assert code == 2 and why in text and "PASSES" not in text, (why, text)
    text, _ = run()
    assert "every app of the device: 3 by the call and by the shell's list, 0 by the call alone, 0 by the list alone" in text, text
    assert "fact frozen by Android: none 1 times, 1 of them undone in the night" in text, text
    with tempfile.TemporaryDirectory() as folder:
        Night().write(folder)
        lines = pathlib.Path(folder, "facts-end.txt")
        lines.write_text(lines.read_text().replace("done", ""))
        assert check(folder) == ("NOT JUDGED: the run is not whole: the reader's answer end is cut\n", 2)

    # A seed draws the same run each time, and another another; what the apps are asked is one word each for the shell.
    assert roles(5) == roles(5) != roles(6) and all(re.fullmatch(r"[a-z0-9.:]+", str(w)) for r in roles(7) for w in r.asked.values())
    assert {r.name for r in roles(5, NIGHT)} | {r.name for r in roles(5, VISITS)} == {r.name for r in roles(5)}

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
    assert json.loads(matrix("", "Fix\n\nConnection-spike-versions: 10, 16\n", table)) == [
        {"android": v, "api": api, "plan": plan} for v, api in (("10", "29"), ("16", "36")) for plan in (NIGHT, VISITS)]
    assert len(json.loads(matrix("", "Fix", table))) == len(json.loads(matrix("all", "Connection-spike-versions: 10", table))) == 6
    try:
        matrix("9", "", table)
        raise AssertionError("an unknown version was taken")
    except ValueError:
        pass
    data = bursttrace.encode([(1, 5, 10_200, False, False, 7), (2, 6, 10_999, True, False, 8), ("epoch", 3, 1)], wall_start=9)
    left = bursttrace.read([own_trace(data, {10_200})])
    assert [(e.uid, e.bytes) for e in left.events] == [(10_200, 7)] and left.wall_start == 9 and len(left.epochs) == 2
    assert list(own_kept(["kept-read 1 2", "kept 1 10200 1 a 1", "kept 1 10999 1 b 1"], {10_200})) == ["kept-read 1 2", "kept 1 10200 1 a 1"]
    print("== lab/own-connection/check.py's self-test passed")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("dir", nargs="?")
    parser.add_argument("--roles", nargs=2, metavar=("PLAN", "SEED"))
    parser.add_argument("--phases", choices=sorted(PHASES))
    parser.add_argument("--matrix")
    parser.add_argument("--sample", action="store_true")
    parser.add_argument("--own-log")
    parser.add_argument("--own-trace")
    parser.add_argument("--own-kept")
    parser.add_argument("--chance", nargs=2, type=int, metavar=("FIRST", "LAST"))
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    uids = {int(u) for u in (args.own_log or args.own_trace or args.own_kept or "").split("/") if u}
    if args.self_test:
        self_test()
    elif args.chance:
        red = {seed: wrong for seed in range(*args.chance) if (wrong := by_chance(seed))}
        print(f"{len(red)} of {args.chance[1] - args.chance[0]} runs red by chance alone")
        for seed, wrong in red.items():
            print(f"seed {seed}: {', '.join(sorted(wrong))}")
    elif args.roles:
        for r in roles(int(args.roles[1]), None if args.roles[0] == "all" else args.roles[0]):
            print(r.name, r.hold, "exempt" if r.exempt else "-", "notify" if r.notify else "-", *(f"{k}={w}" for k, w in r.asked.items()))
    elif args.phases:
        for phase in PHASES[args.phases]:
            print(*phase)
    elif args.sample:
        print(sample(sys.stdin.read()))
    elif args.matrix is not None:
        print(matrix(args.matrix, sys.stdin.read(), (HERE / "emulator-images.tsv").read_text(encoding="utf-8")))
    elif args.own_log is not None:
        for line in sys.stdin:
            if json.loads(line)["uid"] in uids:
                sys.stdout.write(line)
    elif args.own_trace is not None:
        sys.stdout.buffer.write(own_trace(sys.stdin.buffer.read(), uids))
    elif args.own_kept is not None:
        for line in own_kept(sys.stdin.read().splitlines(), uids):
            print(line)
    elif args.dir:
        text, code = check(args.dir)
        print(text, end="")
        return code
    else:
        parser.error("a run's folder, or one of the options")
    return 0


if __name__ == "__main__":
    sys.exit(main())
