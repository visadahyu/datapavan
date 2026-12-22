#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Checks a run of BH4's spike (lab/byte-count/run.sh): whether Android's own count of an app's bytes, inside and outside
the VPN, lets the product say that traffic went around its tunnel (DESIGN §13.3, BH4), and never say so falsely.

    lab/byte-count/check.py DIR                the run's files read, its summary printed and kept (summary.txt, bytes.tsv)
    lab/byte-count/check.py --cases KIND       the cases of an emulator or of the lab's phone, in order, one per line
    lab/byte-count/check.py --moves            what the fixtures move in each case: CASE APP NETWORK OPERATIONS, as run.sh asks it
    lab/byte-count/check.py --matrix ASKED     the workflow's versions, from the table of images: ASKED is one version or "all";
                                               empty, those of a line "Bytes-spike-versions: 10 12" in the commit message on
                                               stdin, or all
    lab/byte-count/check.py --own-netstats UIDS   a filter for the lab's phone: of `dumpsys netstats --uid --tag` on stdin,
                                               the entries of these UIDs ("A/B/C") alone, with no identifier of a network
    lab/byte-count/check.py --self-test        made-up runs: one passes, each expectation below broken once fails by its own
                                               name, and a run with any part of it lost is never judged as whole

Three counts of the same traffic, as differences of two readings: Android's by the shell (`dumpsys netstats`), split into
the VPN's network and the networks beneath ("outside"); Android's by the call an app may make (`querySummary` for Wi-Fi and
mobile data), which has only the outside; and the tunnel's own (the connection log's IP bytes). The server's own count of the
payload is the truth, with the headers that the known sizes need (40 bytes per 1460 of TCP, 28 per datagram).

The rule (Run.surplus) is one function, and every case is judged by it. What went around the tunnel, each way on its own, is
at least

    Android's count of the app outside the VPN, between two readings
    less the tunnel's own count of the app, over a window that holds Android's at both ends: from before the moment since
        which Android is known to have counted (Run.since), to after the second reading
    less what the tunnel carried for Android's own services, and for the apps that may have Android count their traffic
        under another app (UPDATE_DEVICE_STATS), and Android does not count as theirs: whose it was, Android does not say
    less what the tunnel carried and could name no app for

and is stated from LEAST on. Android's own UIDs and its download provider are named and never have a surplus.

Judged, each by its name; a version passes only if every one was judged, in every case of its list (EXPECT), and holds:

    left-out   an app left out of the tunnel: its outside count within 5 % of the server's, each way
    inside     an app inside, idle when it is read: nothing is stated, on mobile data and across a network's change too
    moving     an app inside that moves bytes at both readings, across the tunnel's start, and beside a flood of datagrams
               that the tunnel's queue cannot hold: nothing is stated
    late       windows whose first reading is behind: nothing is stated
    restart    windows before and after a restart of the tunnel, with traffic between: nothing is stated
    around     the control: of 2 MB that did go around, while the tunnel was replaced twice with no reading, never more than
               they were is found; and by the app's own counts, before what was carried for Android's services is taken off,
               at least the floor shows: how much those services hid is told beside it. The floor is what the design's two
               bars allow together: the app left out may be 5 % off, and the app inside 1 % of its session or 64 KB (90 % of
               the 2 MB beside 8 MB inside)
    replaced   the same with a reading before each replacement, 16 s after the last query, and one after it; between the
               two the 2 MB show to within 5 %, and the windows inside state nothing
    gap        an inside app that sends without pause while the tunnel is replaced: never more than went around
    others     every app inside, in every window between two snapshots: no more than Android's own split, which the shell
               sees and an app cannot, leaves outside
    named      what Android fetched for an inside app: nothing is stated
    call       the call an app may make gives what the shell's dump holds outside the VPN
    tunnel     the tunnel's own count of the inside app is within 5 % of Android's on the VPN's network
    fresh      a reading 16 s after the last query holds the traffic before it, to within 5 %

Exit: 0 passes, 1 fails, 2 the run is not whole, or the check itself failed: the version is not judged.
"""
import argparse
import collections
import json
import pathlib
import re
import sys
import tempfile
import traceback

GAPS = ["gap-list", "gap-kept", "gap-list-locked", "gap-kept-locked"]
EMULATOR = ["plain", "inside", "left-out", "together", "around", "replaced", "late", "moving", "start", "restart-slow", "restart-quick",
            "download-in", "download-out", "dns-in", "dns-out", "tag-own", "gap-list", "gap-kept", "flood", "mobile", "switch", "edge",
            "gap-list-locked", "gap-kept-locked"]
# On the lab's phone nothing changes a setting: no network is switched, no clock is set, and nothing is blocked.
PHONE = [c for c in EMULATOR if c not in ("mobile", "switch", "edge", "gap-list-locked", "gap-kept-locked")]
# What each part of a case moves: the app, the network Android must have given it first, and its operations. An operation
# that goes on until it is told to stop has the most milliseconds it may take.
SESSION, ON = "tcp-down:4000000,tcp-up:3000000,udp-down:1000000,udp-up:2000000", ":600000"
AROUND = "tcp-down:1500000,tcp-up:500000"
MOVES = {
    "plain": ("in", "direct", SESSION), "inside": ("in", "vpn", SESSION), "left-out": ("out", "direct", SESSION),
    "together-in": ("in", "vpn", SESSION), "together-out": ("out", "direct", SESSION),
    "around-1": ("in", "vpn", "tcp-down:4000000"), "around-gap": ("in", "direct", AROUND), "around-2": ("in", "vpn", "tcp-down:4000000"),
    "replaced-1": ("in", "vpn", "tcp-down:4000000"), "replaced-gap": ("in", "direct", AROUND), "replaced-2": ("in", "vpn", "tcp-down:4000000"),
    "inside-mark": ("out", "direct", "tcp-down:20000"), "replaced-mark": ("out", "direct", "tcp-down:20000"),
    "late-in": ("in", "vpn", "tcp-down:300000"), "late-out": ("out", "direct", "tcp-down:300000"),
    "moving-tcp": ("in", "vpn", "stream-down" + ON), "moving-udp": ("in", "vpn", "datagrams" + ON),
    "start-tcp": ("in", "direct", "stream-down" + ON), "start-udp": ("in", "direct", "datagrams" + ON),
    **{f"restart-{how}-{n}": ("in", net, f"tcp-down:{size}") for how in ("slow", "quick")
       for n, net, size in (("1", "vpn", 2000000), ("gap", "direct", 1000000), ("2", "vpn", 2000000), ("3", "vpn", 2000000))},
    "download-in": ("in", "vpn", "download:2000000"), "download-out": ("out", "direct", "download:2000000"),
    "dns-in": ("in", "vpn", "dns:60"), "dns-out": ("out", "direct", "dns:60"), "tag-own": ("out", "direct", "tcp-down:500000"),
    **{f"{gap}-{way}": ("in", "vpn", op + ON) for gap in GAPS for way, op in (("tcp", "stream-up"), ("udp", "datagrams"))},
    "flood": ("in", "vpn", "flood:4000"), "flood-other": ("reader", "vpn", "stream-up" + ON),
    "mobile-in": ("in", "vpn", "tcp-down:2000000,tcp-up:1000000,udp-up:500000"),
    "mobile-out": ("out", "direct", "tcp-down:2000000,tcp-up:1000000,udp-up:500000"),
    "switch": ("in", "vpn", "stream-down" + ON),
    "edge-in": ("in", "vpn", "tcp-down:3000000"), "edge-out": ("out", "direct", "tcp-down:3000000"),
}
GOES_ON = ("stream-down", "stream-up", "datagrams", "flood")
# Each expectation, and the cases it is judged in; a part of a case is named by itself.
EXPECT = {
    "left-out": ["plain", "left-out", "together", "mobile"], "inside": ["inside", "together", "mobile", "switch"],
    "moving": ["moving", "start", "flood", "flood-other"], "late": ["late"], "restart": ["restart-slow", "restart-quick"],
    "around": ["around"], "replaced": ["replaced"], "gap": GAPS, "others": ["inside"], "named": ["download-in", "dns-in"],
    "call": ["plain", "inside", "left-out", "together", "around", "replaced", "download-in", "dns-in", "mobile"],
    "tunnel": ["inside", "together", "around", "replaced", "mobile"], "fresh": ["late-in", "late-out"],
}
# Cases whose facts are told and never judged. What Android itself refuses there is a fact; a part that is lost is not.
TOLD_ONLY = {"download-out", "dns-out", "tag-own", "edge"}

SHARE = 0.05
# The least surplus that is stated: the design's own floor for what an app inside may show, and what every case here holds
# the rule to, whatever the size of its session. The design's other bar, 1 % of a session, would let more pass.
LEAST = 64 * 1024
WAIT_MS = 15_000
# Runs before 2026-12-22's second build of this spike have no line "format 2": the tunnel was read once per reading, in an
# order that only the reading's name tells, and their run.txt does not say when the tunnel came up. In the first of them
# (50966200597) Android 11's and 12's images refused the shell's forced poll, and the refusal was thrown away.
OLD_AFTER = {"replaced-r2", "replaced-r4", "restart-slow-2", "restart-quick-2"}
OLD_UP = {"inside-a", "restart-slow-2", "restart-quick-2"}
OLD_MOVES = {"switch": ("in", "vpn", ",".join(["tcp-down:500000"] * 8))}
REFUSES_POLL = (30, 31)
TAGS = {0xFFFFFF01: "downloads", 0xFFFFFF02: "media", 0xFFFFFF03: "backup", 0xFFFFFF04: "restore", 0xFFFFFF05: "app installs",
        0xFFFFFF41: "time", 0xFFFFFF42: "DHCP server", 0xFFFFFF81: "network probe", 0xFFFFFF82: "DNS", 0xFFFFFF83: "DNS over TLS"}
NO_APP = -1
SYSTEM = {NO_APP: "no app that Android named", 0: "root (0)", 1000: "system (1000)", 1013: "media (1013)", 1020: "mDNS (1020)",
          1051: "DNS resolver (1051)", 1073: "network stack (1073)"}


class NotWhole(Exception):
    """The run does not hold what a case needs."""


class Refused(NotWhole):
    """What the case asked for did not come about on this device, and the run says why."""


# --- Reading the run's files ------------------------------------------------------------------------------------------

IDENT = re.compile(r"ident=\[(.*)\] uid=(-?\d+) set=(\w+) tag=(0x[0-9a-f]+)")
TYPE = re.compile(r"(?:^|[{ ,])type=(\w+)")
BUCKET = re.compile(r"\bst=(\d+) rb=(\d+) rp=\d+ tb=(\d+) tp=\d+")


def network_of(ident):
    """An ident's network: "vpn", "wifi", "mobile" or "other", by its types' names (Android 10, 11) or numbers (from 12)."""
    kinds = {"vpn" if t in ("VPN", "17") else "wifi" if t in ("WIFI", "1") else "mobile" if t == "0" or t.startswith("MOBILE") else "other"
             for t in TYPE.findall(ident)}
    return kinds.pop() if len(kinds) == 1 else "other"


def netstats(text):
    """{(network, uid, tag): {bucket start: [received, sent]}}, every set of an app's state together. Android 10 also dumps
    its own notes of what it moved from a VPN app to the apps (sets DBG_VPN_IN and DBG_VPN_OUT): no traffic, left out."""
    found, at = {}, None
    for line in text.splitlines():
        if "ident=[" in line:
            m = IDENT.search(line)
            at = found.setdefault((network_of(m[1]), int(m[2]), int(m[4], 16)), {}) if (
                m and int(m[2]) >= 0 and not m[3].startswith("DBG_")) else None
        elif at is not None and (m := BUCKET.search(line)):
            bucket = at.setdefault(int(m[1]), [0, 0])
            bucket[0] += int(m[2])
            bucket[1] += int(m[3])
    return found


def own_netstats(lines, uids):
    """The phone's filter: the entries of [uids] alone, each ident cut to its types."""
    yield "UID stats:"
    on = False
    for line in lines:
        if "ident=[" in line:
            m = IDENT.search(line)
            on = bool(m) and m[2] in uids
            if on:
                yield f"  ident=[{', '.join('{type=' + t + '}' for t in TYPE.findall(m[1]))}] uid={m[2]} set={m[3]} tag={m[4]}"
        elif on and (m := BUCKET.search(line)):
            yield f"      {m[0]}"
        elif line.startswith("end-of-dump"):
            yield line.rstrip("\n")


# One reading by the call: the wall clock and the time since boot it began at, how long it took, TrafficStats' totals, the
# counts {(window, uid): [received, sent]} over Wi-Fi and mobile data together, those of each network ({(network, uid): ...},
# the longer window), and what the reader was told about tags, the VPN's network and the VPN's interface.
Api = collections.namedtuple("Api", "at elapsed took totals counts parts tags vpn tun")


def api(text):
    """The reader's answer (ByteReader.java)."""
    counts, parts, tags, errors = {}, {}, "not-asked", []
    at = elapsed = 0
    totals, vpn, tun, took = [0, 0, 0, 0], "not-asked", None, None
    for line in text.replace('data="', "\n").splitlines():
        words = line.strip().split()
        if not words:
            continue
        if words[0] == "at" and len(words) == 3:
            at, elapsed = int(words[1]), int(words[2])
        elif words[0] == "totals":
            totals = [int(w) for w in words[1:5]]
        elif words[0] == "q" and len(words) == 9:
            window, uid, moved = int(words[1]), int(words[3]), [int(words[5]), int(words[6])]
            for into, key in ((counts, (window, uid)), *([(parts, (words[2], uid))] if window == 0 else [])):
                count = into.setdefault(key, [0, 0])
                count[0] += moved[0]
                count[1] += moved[1]
        elif words[0] == "vpn":
            vpn = words[1].rstrip('"')
        elif words[0] == "tun":
            tun = (words[1], int(words[2]), int(words[3]))
        elif words[0] == "tags":
            tags = words[1]
        elif words[0] == "error" and words[1].endswith("-tag"):
            # Another app's tags are closed to an app: an answer, and no fault of the counts beside it.
            tags = "refused-" + words[2]
        elif words[0] == "error":
            errors.append(" ".join(words[1:]))
        elif words[0] == "took":
            took = int(words[1])
    if took is None or not at:
        raise NotWhole("an answer of the reader's is cut")
    if errors:
        raise NotWhole(f"the reader's call failed: {errors[0]}")
    return Api(at, elapsed, took, totals, counts, parts, tags, vpn, tun)


def engine(text):
    """The tunnel's own count, {uid: [received, sent]} in IP bytes: the log's flows and lookups, those that Android named no
    app for under NO_APP; None with no tunnel."""
    lines = text.splitlines()
    if not lines or lines[0] != "log":
        return None
    found = {}
    for line in lines[1:]:
        words = line.split()
        m = re.search(r" wire=(\d+)/(\d+)", line)
        if m and len(words) > 1 and (words[1].isdigit() or words[1] == "-"):
            count = found.setdefault(NO_APP if words[1] == "-" else int(words[1]), [0, 0])
            count[0] += int(m[2])
            count[1] += int(m[1])
    return found


def whole(kind, name, text):
    """[text] without its last line, which says that the file is whole: how many records of the tunnel's, or that Android's
    dump came to its end (run.sh)."""
    body, _, last = text.rstrip("\n").rpartition("\n")
    ends = f"end {len(body.splitlines())}" if kind == "engine" else "end-of-dump"
    if last != ends or "DUMP TIMEOUT" in text:
        raise NotWhole(f"{kind}-{name}.txt is cut")
    return body


class Run:
    def __init__(self, folder):
        self.folder = pathlib.Path(folder)
        self.info, self.uids, self.services, self.edge = {}, {}, set(), None
        self.how, self.snapshots, self.tunnel_run, self.replaced, self.failed = {}, set(), {}, collections.defaultdict(list), []
        up, ups, last = False, 0, None
        for line in self.read("run.txt").splitlines():
            words = line.split()
            match words:
                case ["uid", who, uid]:
                    self.uids[who] = int(uid)
                case ["service", uid]:
                    self.services.add(int(uid))
                case ["edge", at, *_]:
                    self.edge = int(at)
                case ["poll", name, how] | ["reading", name, how, _]:
                    self.how[name] = how
                    if words[-1] == "snapshot":
                        self.snapshots.add(name)
                    self.tunnel_run[name] = ups if up else None
                    last = name
                case ["up"]:
                    up, ups = True, ups + 1
                case ["down"]:
                    up = False
                case ["replaced", what]:
                    self.replaced[last].append(what)
                case ["failed", case]:
                    self.failed.append(case)
                case [key, *rest]:
                    self.info[key] = " ".join(rest)
        for key in ("kind", "cases", "sdk", "run"):
            if key not in self.info:
                raise NotWhole(f"run.txt does not say {key}")
        for who in ("in", "out", "advanced"):
            if who not in self.uids:
                raise NotWhole(f"run.txt names no UID for {who}")
        self.old, self.kept = self.info.get("format") != "2", {}
        self.cases = self.info["cases"].split(",")
        self.order = list(self.how)
        if self.old:
            self.read_as_old()
        elif not self.services:
            raise NotWhole("run.txt names no app that may charge its traffic to another")
        self.fixture()
        self.server = collections.defaultdict(lambda: collections.defaultdict(lambda: [0, 0]))
        for line in self.read("server.jsonl").splitlines():
            try:
                r = json.loads(line)
            except ValueError as e:
                raise NotWhole("the server's log is cut") from e
            count = self.server[r["case"]][r["op"] + ("/" + r["way"] if "way" in r else "")]
            count[0] += r["payload"]
            count[1] += r["datagrams"]

    def read_as_old(self):
        """The readings of a run of format 1, in the order of the device's time since its boot, and when its tunnel came up."""
        names = [p.name[len("api-"):-len(".txt")] for p in self.folder.glob("api-*.txt")]
        self.order, ups, said = sorted(names, key=lambda n: self.load("api", n).elapsed), 0, bool(self.how)
        if "gms" in self.uids:
            self.services.add(self.uids["gms"])
        for name in self.order:
            ups += name in OLD_UP
            self.tunnel_run[name] = ups or None
            if (self.folder / f"netstats-{name}.txt").is_file():
                self.snapshots.add(name)
            self.how.setdefault(name, "query" if name not in self.snapshots else
                                "unsaid" if said or int(self.info["sdk"]) in REFUSES_POLL else "forced")

    def fixture(self):
        self.ops, self.done, self.turns = collections.defaultdict(list), {}, collections.defaultdict(list)
        seen = set()
        for line in self.read("fixture.log").splitlines():
            m = re.search(r"\brun=(\S+) case=(\S+) pkg=\S+ uid=(\d+) kind=(\w+)(.*)$", line)
            if not m or m[1] != self.info["run"] or line in seen:
                continue
            seen.add(line)
            said = dict(w.split("=", 1) for w in m[5].split() if "=" in w)
            if m[4] == "op":
                self.ops[m[2]].append(said | {"uid": int(m[3])})
            elif m[4] == "turn":
                self.turns[m[2]].append((int(said["at"]), said["from"], said["to"]))
            elif m[4] == "done":
                self.done[m[2]] = int(said["at"])

    def read(self, name):
        path = self.folder / name
        if not path.is_file():
            raise NotWhole(f"{name} is missing")
        return path.read_text(encoding="utf-8", errors="replace")

    def load(self, kind, name):
        if (kind, name) not in self.kept:
            text = self.read(f"{kind}-{name}.txt")
            if not self.old and kind != "api":
                text = whole(kind, name, text)
            self.kept[kind, name] = {"netstats": netstats, "api": api, "engine": engine}[kind](text)
        return self.kept[kind, name]

    def lost(self):
        """What of the run's readings is lost or cut, whether a case needs it or not."""
        for name in self.order if not self.old else ():
            for kind, part in (("api", name), ("engine", f"{name}-before"), ("engine", f"{name}-after"), *([("netstats", name)] if name in self.snapshots else [])):
                try:
                    self.load(kind, part)
                except NotWhole as e:
                    yield str(e)

    def engine(self, name, side):
        """The tunnel's own count, read before ([side] "before") or after the reading [name] of Android's."""
        if not self.old:
            found = self.load("engine", f"{name}-{side}")
        else:
            # Read once per reading, before Android or after it: where it was the other, the neighbour's is the next that is
            # certainly before it, or after it.
            at, there = self.order.index(name), lambda n: (self.folder / f"engine-{n}.txt").is_file()
            if there(name) and (name in OLD_AFTER) == (side == "after"):
                near = name
            else:
                near = next((n for n in (reversed(self.order[:at]) if side == "before" else self.order[at + 1:]) if there(n)), None)
            if near is None:
                raise NotWhole(f"no count of the tunnel's {side} the reading {name}")
            found = self.load("engine", near)
        if found is None:
            raise NotWhole(f"no tunnel's count {side} the reading {name}")
        return found

    def forced(self, name):
        """Whether Android was made to count for the reading, after the tunnel's own count before it was taken."""
        return self.how.get(name, "").startswith("forced")

    def full(self, name):
        """A reading that must hold all that was moved before it: Android was made to count, by the shell or by the reader's
        own query once Android's limit was over. The rule needs no such reading; how much of a known size shows does."""
        if not self.forced(name) and not (self.how.get(name) == "query" and name in self.snapshots):
            raise NotWhole(f"Android was not made to count for the snapshot {name}")

    def settled(self, b, uid, moved):
        """Whether the snapshot [b] held all of what the app [uid] had [moved]: with no operation of its own since, its count
        may not have grown in a later snapshot of the same tunnel, up to the last before its next operation."""
        self.full(b)
        at, starts = self.load("api", b).at, [int(op["start"]) for ops in self.ops.values() for op in ops if op["uid"] == uid]
        until = min([s for s in starts if s > at], default=float("inf"))
        later = [n for n in self.order[self.order.index(b) + 1:] if n in self.snapshots and self.load("api", n).at < until and self.tunnel_run[n] == self.tunnel_run[b]]
        for where in ("vpn", "outside") if later else ():
            grew = self.shell(b, later[-1], uid, where)
            if sum(grew) > max(moved // 100, LEAST):
                raise NotWhole(f"the snapshot {b} was taken before Android had counted the case: {ways(grew)} came after it")

    # --- The differences of two readings, each [received, sent] -------------------------------------------------------

    def shell(self, a, b, uid, where, tag=0):
        """Android's count by the shell: `where` is "vpn" or "outside"."""
        total = [0, 0]
        for sign, name in ((-1, a), (1, b)):
            for (network, u, t), buckets in self.load("netstats", name).items():
                if u == uid and t == tag and (network == "vpn") == (where == "vpn"):
                    for received, sent in buckets.values():
                        total[0] += sign * received
                        total[1] += sign * sent
        return grown(total, f"the shell's count of {uid} between {a} and {b}")

    def call(self, a, b, uid, window=0):
        one, two = (self.load("api", n).counts.get((window, uid), [0, 0]) for n in (a, b))
        return grown([two[0] - one[0], two[1] - one[1]], f"the call's count of {uid} between {a} and {b}")

    def tunnel(self, a, b, uid, sides=("before", "after")):
        one, two = self.engine(a, sides[0]), self.engine(b, sides[1])
        if self.old and uid in (self.uids["in"], self.uids["out"]) and (self.folder / f"engine-{b}.txt").is_file():
            # The lab's own apps were idle at every reading of a run of format 1: the count read a moment before Android's holds
            # all they had moved, and the next reading's holds the next case's bytes too.
            two = self.load("engine", b)
        was, now = one.get(uid, [0, 0]), two.get(uid, [0, 0])
        return grown([now[0] - was[0], now[1] - was[1]], f"the tunnel's count of {uid} between {a} and {b}")

    # --- The rule -----------------------------------------------------------------------------------------------------

    def own(self, uid):
        """Android's own: a UID below the first an app can have, whichever the user, and the download provider's."""
        return uid % 100_000 < 10_000 or uid == self.uids.get("downloads")

    def since(self, a):
        """The reading before which the tunnel's count must be taken for a window that starts at the reading [a]: one that
        Android is known to have counted after. Where it was made to count for [a], [a] itself. Else Android may have answered
        with an older count, for as long as other apps go on asking, and an app cannot see it; but where [a] differs from an
        earlier reading, Android has counted since that one began. The call asks for Wi-Fi first: a difference there was
        counted before all the rest of [a] was read, and one in mobile data alone proves it for the readings after it."""
        at = self.order.index(a)
        if self.forced(a):
            return a
        for i in range(at - 1, -1, -1):
            if self.tunnel_run[self.order[i]] != self.tunnel_run[a]:
                break
            was = self.load("api", self.order[i])
            first = lambda n: {k: c for k, c in n.parts.items() if k[0] == "wifi"}
            if first(was) != first(self.load("api", a)) or any(self.load("api", n).parts != was.parts for n in self.order[i + 1:at]):
                return self.order[i]
        raise NotWhole(f"nothing shows that Android had counted anew by the reading {a}")

    def begin(self, names):
        """The first of the readings [names] that a window can start at: a tunnel's first one never can, on its own."""
        for name in names:
            try:
                self.since(name)
                return name
            except NotWhole:
                continue
        raise NotWhole(f"Android's count did not change from {names[0]} to {names[-1]}: no window can start")

    def surplus(self, a, b, uid):
        """The rule: what of the app [uid] went around the tunnel between the readings [a] and [b], at least; a Said.

        True whatever Android's delay is: its count at [a] is of some moment after since(a) began, and its count at [b] of one
        before [b] ended; what it moved from the tunnel to the app in between is never more than the app, or a service for it,
        moved in the tunnel in between; and the tunnel's window holds that time whole."""
        since = self.since(a)
        if self.tunnel_run[a] is None or self.tunnel_run[a] != self.tunnel_run[b]:
            raise NotWhole(f"the tunnel did not run from {a} to {b}")
        one, two = self.engine(since, "before"), self.engine(b, "after")
        carried = lambda u: self.tunnel(since, b, u)
        outside, tunnel, named = self.call(a, b, uid), carried(uid), carried(NO_APP)
        for other in sorted(one.keys() | two.keys()):
            if other not in (uid, NO_APP, self.uids["advanced"]) and (self.own(other) or other in self.services):
                theirs, counted = carried(other), self.call(a, b, other)
                named = [named[i] + max(0, theirs[i] - counted[i]) for i in (0, 1)]
        low = [0, 0] if self.own(uid) else [max(0, outside[i] - tunnel[i] - named[i]) for i in (0, 1)]
        return Said(low, named, outside, tunnel)

    def dropped(self, a, b):
        """What the kernel counted as sent on the VPN's interface between the readings and the tunnel never had, whoever sent it:
        its queue holds so much, and drops the rest. An app may ask for the interface's count from Android 12 on (TrafficStats);
        None before, and across a replacement, whose interface is another. What moved while the two readings were taken is in
        it too. Told beside the rule, and no part of it: the rule was fixed before run 51009439922 showed what this is for."""
        since = self.since(a)
        window = self.order[self.order.index(since):self.order.index(b)]
        one, two = self.load("api", since).tun, self.load("api", b).tun
        if not one or not two or one[0] != two[0] or any(self.replaced[n] for n in window):
            return None
        was, now = self.engine(since, "after"), self.engine(b, "before")
        return max(0, two[2] - one[2] - sum(sent for _, sent in now.values()) + sum(sent for _, sent in was.values()))

    # --- What the fixtures moved --------------------------------------------------------------------------------------

    def moved(self, case):
        """The payload of the case's part [case], where the fixture logged every operation that was asked for, each whole
        and on the network it was to have, and the server's own count agrees."""
        who, net, asked = (OLD_MOVES if self.old and case in OLD_MOVES else MOVES)[case]
        if case not in self.done:
            raise NotWhole(f"the fixture did not end the case {case}")
        ops, said = self.ops[case], [f"{op['op']}:{op['asked']}" for op in self.ops[case]]
        if said != asked.split(","):
            raise NotWhole(f"{case}: asked for {asked}, and the fixture's log has {','.join(said) or 'nothing'}")
        payload = 0
        for op in ops:
            if op["uid"] != self.uids[who]:
                raise NotWhole(f"{case}: moved by the UID {op['uid']}, not by {who}")
            if op["result"] != "ok":
                raise Refused(f"{case}: {op['op']} failed ({op.get('error', '-')})")
            if op["vpn"] != str(net == "vpn").lower():
                raise NotWhole(f"{case}: {op['op']} ran with vpn={op['vpn']}, not on {net}")
            if op["op"] in GOES_ON:
                if int(op["moved"]) < LEAST:
                    raise NotWhole(f"{case}: {op['op']} moved {op['moved']} bytes alone")
                if len(self.turns[case]) != int(op["turns"]):
                    raise NotWhole(f"{case}: the log holds {len(self.turns[case])} of {op['turns']} changes of the app's way out")
                if not any(way.startswith(op["op"].replace("flood", "datagrams") + "/") for way in self.server[case]):
                    raise NotWhole(f"{case}: the server's log has nothing of {op['op']}")
        for name in {op["op"] for op in ops} - {"dns"} - set(GOES_ON):
            fixture, server = sum(int(op["moved"]) for op in ops if op["op"] == name), self.server[case][name][0]
            payload += server
            # TCP moves every byte; a datagram may be lost on the way, which is not Android's count's fault, if few are.
            if abs(fixture - server) > (0.02 * server if name.startswith("udp") else 0):
                raise NotWhole(f"{case}: {name}: the fixture says {fixture} bytes and the server {server}")
        return payload + sum(int(op["moved"]) for op in ops if op["op"] in GOES_ON)

    def moving(self, case, *names):
        """That the part [case], which goes on, was moving bytes at each of the readings [names]."""
        self.moved(case)
        start, end = int(self.ops[case][0]["start"]), int(self.ops[case][0]["end"])
        for name in names:
            r = self.load("api", name)
            if not start < r.at <= r.at + r.took < end:
                raise NotWhole(f"{case} was not moving at the reading {name}")

    def truth(self, case):
        """The server's own count of the case in IP bytes, as the app [received, sent] it, without TCP's acknowledgements."""
        ways = self.server[case]
        tcp = 1 + 40 / 1460
        received = (ways["tcp-down"][0] + ways["download"][0]) * tcp + ways["udp-down"][0] + 28 * ways["udp-down"][1]
        sent = ways["tcp-up"][0] * tcp + ways["udp-up"][0] + 28 * ways["udp-up"][1]
        return [received, sent]


# What went around at least, [received, sent]; and beside it, what the tunnel carried for Android's services and for nobody
# it could name, which could hide as much; Android's count outside; the tunnel's own.
Said = collections.namedtuple("Said", "low named outside tunnel")


def stated(said):
    """What the product may state of it: nothing below LEAST."""
    return sum(said.low) if sum(said.low) >= LEAST else 0


def shows(said):
    """What the statement would hold had the tunnel carried nothing for Android's services meanwhile: how well the counts of
    the app itself agree. What it does hold is less by what it names beside it."""
    return sum(max(0, said.outside[i] - said.tunnel[i]) for i in (0, 1))


def grown(delta, what):
    if min(delta) < 0:
        raise NotWhole(f"{what} went down ({delta[0]}, {delta[1]})")
    return delta


def floor(truth, payload):
    """The least of a known surplus of [truth] bytes that must show in a session of [payload]: the design lets the count of
    an app outside be 5 % off, and that of an app inside 1 % of its session or 64 KB; a surplus is made of both."""
    return truth * (1 - SHARE) - max(payload // 100, LEAST)


def agree(one, two):
    """Whether two counts of the same bytes are the same to within 5 %, each way, or to within LEAST where the way is small."""
    return all(abs(one[i] - two[i]) <= max(SHARE * two[i], LEAST) for i in (0, 1))


def off(count, truth):
    """How far [count] is from [truth], the worse of the two ways, as a signed share; a way with no payload is left out."""
    shares = [(count[i] - truth[i]) / truth[i] for i in (0, 1) if truth[i] > 0]
    return max(shares, key=abs)


def kb(n):
    return f"{n / 1000:,.1f} kB"


def ways(count):
    return f"{kb(count[0])} received, {kb(count[1])} sent"


def matrix(asked, message, table):
    """The workflow's matrix: each version to run with its API level, from the table of pinned images."""
    known = {f[0]: f[1] for f in (line.split("\t") for line in table.splitlines() if line and not line.startswith("#"))}
    named = re.search(r"^Bytes-spike-versions: *(.+?) *$", message, re.M)
    wanted = [asked] if asked not in ("", "all") else re.split(r"[ ,]+", named[1]) if named and asked != "all" else list(known)
    if unknown := [v for v in wanted if v not in known]:
        raise ValueError(f"no such version to run: {', '.join(unknown)} (of {', '.join(known)})")
    return json.dumps([{"android": v, "api": known[v]} for v in known if v in wanted])


# --- The cases --------------------------------------------------------------------------------------------------------

class Verdict:
    def __init__(self, skip=None):
        self.judged = collections.defaultdict(list)
        self.facts, self.missing, self.rows, self.shown = [], [], [], {}
        self.skip = skip  # The self-test's: an expectation in a case that is never judged.

    def judge(self, name, case, ok, detail):
        if (name, case) != self.skip:
            self.judged[name].append((case, ok, f"{case}: {detail}"))

    def fact(self, text):
        self.facts.append(text)


def look(run, skip=None):
    v = Verdict(skip)
    uid_in, uid_out, uid_own = run.uids["in"], run.uids["out"], run.uids["advanced"]
    names = SYSTEM | {uid_in: "the inside app", uid_out: "the app left out", uid_own: "Advanced"}
    for who, text in (("reader", "the second inside app"), ("downloads", "Android's download provider"), ("gms", "Google Play services")):
        if who in run.uids:
            names.setdefault(run.uids[who], text)
    every = EMULATOR if run.info["kind"] == "emulator" else PHONE

    def attempt(case, work):
        """A case's part, or the reason why the run does not hold it."""
        if case not in run.cases:
            if case not in TOLD_ONLY:
                v.missing.append(f"{case}: not in this run")
            return
        if case in run.failed:
            v.missing.append(f"{case}: run.sh says that it failed")
            return
        try:
            work()
        except Refused as e:
            (v.facts if case in TOLD_ONLY else v.missing).append(f"{case}: not measured: {e}")
        except NotWhole as e:
            v.missing.append(f"{case}: not measured: {e}")

    def rule(a, b, uid, case):
        """The rule on a window, kept for the table."""
        said = run.surplus(a, b, uid)
        try:
            vpn = run.shell(a, b, uid, "vpn")
        except NotWhole:
            vpn = ["-", "-"]
        v.rows.append([case, f"{a}..{b}", names.get(uid, f"UID {uid}"), vpn, said.outside, said.tunnel, said.named, said.low])
        return said

    def told(said):
        return (f"the rule finds {kb(sum(said.low))} (outside: {ways(said.outside)}; in the tunnel: {ways(said.tunnel)}; for Android's "
                f"services: {ways(said.named)})")

    def nil(name, case, a, b, uid=uid_in):
        """A window in which nothing of the app went around: nothing may be stated."""
        said = rule(a, b, uid, case)
        v.judge(name, case, not stated(said), f"{names[uid]}, {a} to {b}: nothing went around, and {told(said)}")
        return said

    def idle(case, a, b, payload):
        """A window at whose ends the inside app is idle: how the counts agree, and what Android left on Advanced's own."""
        run.settled(b, uid_in, payload)
        compared(case, a, b, uid_in)
        inside, own, count = run.shell(a, b, uid_in, "vpn"), run.tunnel(a, b, uid_in), run.call(a, b, uid_in)
        v.judge("tunnel", case, agree(own, inside), f"the tunnel counted {ways(own)} and Android, on the VPN's "
                f"network, {ways(inside)} ({off(own, inside):+.2%})")
        v.fact(f"{case}: Android left {ways(run.call(a, b, uid_own))} on Advanced's own count")
        if case not in ("around", "replaced"):
            short = [max(0, own[i] - count[i]) for i in (0, 1)]
            v.fact(f"{case}: outside, Android counts {ways(short)} less for the app than the tunnel did ({short[0] / max(1, own[0]):.1%}, "
                   f"{short[1] / max(1, own[1]):.1%}): as much going around would not show")

    def compared(case, a, b, uid):
        ours, theirs = run.call(a, b, uid), run.shell(a, b, uid, "outside")
        v.judge("call", case, max(abs(ours[i] - theirs[i]) for i in (0, 1)) <= max(SHARE / 5 * sum(theirs), LEAST),
                f"{names[uid]}: the call says {ways(ours)}; the shell's dump, outside the VPN, {ways(theirs)}")

    def left_out(case, a, b, part=None):
        part = part or case

        def work():
            payload = run.moved(part)
            uid = uid_in if case == "plain" else uid_out
            count, truth = run.call(a, b, uid), run.truth(part)
            run.settled(b, uid, payload)
            compared(case, a, b, uid)
            alone = [sum(run.server[part][op][0] for op in ops) for ops in (("tcp-down", "udp-down"), ("tcp-up", "udp-up"))]
            v.judge("left-out", case, abs(off(count, truth)) <= SHARE,
                    f"Android counted {ways(count)} for {ways(truth)} by the server's count with headers "
                    f"({off(count, truth):+.2%}; {off(count, alone):+.2%} against the payload alone)")
        return work

    def inside(case, a, b, part=None):
        def work():
            if case == "inside" and not run.old:
                run.moved("inside-mark")
            payload = run.moved(part or case)
            idle(case, a, b, payload)
            nil("inside", case, a, b)
        return work

    attempt("plain", left_out("plain", "plain-a", "plain-b"))
    attempt("inside", inside("inside", "inside-a", "inside-b"))
    attempt("left-out", left_out("left-out", "left-out-a", "left-out-b"))
    attempt("together", inside("together", "together-a", "together-b", "together-in"))
    attempt("together", left_out("together", "together-a", "together-b", "together-out"))
    attempt("mobile", inside("mobile", "mobile-a", "mobile-b", "mobile-in"))
    attempt("mobile", left_out("mobile", "mobile-a", "mobile-b", "mobile-out"))

    def version():
        """What is told of the version beside its verdict: how it counts an app inside, and what the calls answer."""
        a, b = "inside-a", "inside-b"
        beneath, vpn = (run.shell(a, b, uid_in, w) for w in ("outside", "vpn"))
        if not sum(vpn):
            raise NotWhole("Android counted nothing of the inside app on the VPN's network")
        v.fact(f"an inside app's bytes: {ways(vpn)} on the VPN's network, and {ways(beneath)} outside it again "
               f"({sum(beneath) / sum(vpn):.1%})")
        one, two = run.load("api", a), run.load("api", b)
        v.fact(f"Advanced's own UID over the inside app's session: {ways(run.shell(a, b, uid_own, 'vpn'))} on the VPN's network, "
               f"{ways(run.shell(a, b, uid_own, 'outside'))} outside it")
        v.fact(f"the same call asked for the VPN's network: {two.vpn}; asked for another app's traffic by tag: {two.tags}")
        live = [two.totals[i] - one.totals[i] for i in (0, 1)]
        total = [sum(two.counts[k][i] - one.counts.get(k, [0, 0])[i] for k in two.counts if k[0] == 0) for i in (0, 1)]
        v.fact(f"over the same session TrafficStats' live totals grew by {ways(live)}, and the call's sum over the UIDs read by {ways(total)}")

    attempt("inside", version)

    def control(name, case, a, b, truth, payload):
        """The rule on a window in which [truth] did go around: never more, and the floor shows or is named beside it."""
        said, low = rule(a, b, uid_in, case), floor(sum(truth), payload)
        over = sum(said.low) > sum(truth) * (1 + SHARE) + LEAST
        v.judge(name, case, not over and shows(said) >= low, f"{kb(sum(truth))} went around: {told(said)}, {sum(said.low) / sum(truth):.0%} of "
                f"it; before what was carried for Android's services is taken off, {shows(said) / sum(truth):.0%} (at least {low / sum(truth):.0%})")
        v.shown[case] = not over

    def around():
        payload = sum(run.moved(part) for part in ("around-1", "around-gap", "around-2"))
        idle("around", "around-a", "around-b", payload)
        control("around", "around", "around-a", "around-b", run.truth("around-gap"), payload)

    attempt("around", around)

    def replaced():
        payload = sum(run.moved(part) for part in ("replaced-1", "replaced-gap", "replaced-2"))
        a, b, truth = "replaced-a", "replaced-b", run.truth("replaced-gap")
        if not run.old:
            run.moved("replaced-mark")
        idle("replaced", a, b, payload)
        for before, reading in ((a, "replaced-r1"), ("replaced-r2", "replaced-r3")):
            if run.load("api", reading).elapsed - run.load("api", before).elapsed <= WAIT_MS:
                raise NotWhole(f"the reading {reading} did not wait for Android's 15 seconds")
        nil("replaced", "replaced", a, "replaced-r1")
        nil("replaced", "replaced", "replaced-r4", b)
        said = rule("replaced-r2", "replaced-r3", uid_in, "replaced")
        v.judge("replaced", "replaced", sum(said.low) <= sum(truth) * (1 + SHARE) and shows(said) >= sum(truth) * (1 - SHARE),
                f"{kb(sum(truth))} went around between two replacements, a reading before each: {told(said)}, {sum(said.low) / sum(truth):.1%} of it")
        control("replaced", "replaced", a, b, truth, payload)

    attempt("replaced", replaced)

    def late():
        for case, uid in (("late-in", uid_in), ("late-out", uid_out)):
            run.moved(case)
            all_of_it, truth = sum(run.call("late-0", "late-end", uid)), sum(run.truth(case))
            if all_of_it < truth / 2:
                raise NotWhole(f"Android counted {kb(all_of_it)} of the {kb(truth)} of {names[uid]}: nothing to be late with")
            said, before = [], run.load("api", "late-0").elapsed
            for n in ("late-1", "late-2", "late-3"):
                r, part = run.load("api", n), sum(run.call("late-0", n, uid)) / all_of_it
                said.append(f"{part:.0%} at {(r.at - int(run.ops[case][-1]['end'])) / 1000:.1f} s ({(r.elapsed - before) / 1000:.1f} s after the last query)")
                if n == "late-3":
                    if r.elapsed - before <= WAIT_MS:
                        raise NotWhole("the last reading did not wait for Android's 15 seconds")
                    v.judge("fresh", case, abs(1 - part) <= SHARE, f"{names[uid]}: a reading 16 s after the last query holds {part:.1%} of the traffic")
                before = r.elapsed
            v.fact(f"late: {names[uid]}'s traffic in the call's count after it ended: " + "; ".join(said))
        for a in ("late-1", "late-2"):
            nil("late", "late", a, "late-3")

    attempt("late", late)

    def wrongly(a, b, tunnel):
        """What the plain difference states with [tunnel] as the tunnel's count, for what is told beside the rule."""
        said, outside = run.surplus(run.begin([a, b]), b, uid_in), run.call(a, b, uid_in)
        return sum(max(0, outside[i] - tunnel[i] - said.named[i]) for i in (0, 1))

    def moving():
        for case in ("moving-tcp", "moving-udp"):
            run.moving(case, "moving-a", "moving-1", "moving-2", "moving-3", "moving-b")
        a = run.begin(["moving-1", "moving-2"])
        nil("moving", "moving", "moving-a", "moving-b")
        nil("moving", "moving", a, "moving-3")
        # What the first runs of the spike did: at the end the tunnel before Android, at the start Android before the tunnel.
        moved = run.tunnel("moving-3", "moving-3", uid_in)
        v.fact(f"moving: {ways(moved)} went through the tunnel while the last reading was taken: read in the other order at both ends, "
               f"the rule would state {kb(wrongly(a, 'moving-3', run.tunnel(a, 'moving-3', uid_in, ('after', 'before'))))}, all of it false")

    attempt("moving", moving)

    def start():
        for case in ("start-tcp", "start-udp"):
            run.moving(case, "start-1", "start-2", "start-3", "start-b")
        first = run.begin(["start-1", "start-2", "start-3"])
        if first == "start-3":
            raise NotWhole("Android's count did not change in 16 s of an app that moves bytes")
        nil("moving", "start", first, "start-3")
        nil("moving", "start", first, "start-b")
        turned = sorted(t for case in ("start-tcp", "start-udp") for t in run.turns[case])
        v.fact("start: the app's way out as it saw it: " + ("; ".join(f"{was} to {now} {(run.load('api', 'start-1').at - at) / 1000:.1f} s "
               "before the first reading" for at, was, now in turned) or "one alone"))
        # The first reading taken as the start, with the tunnel's count as it stood before the tunnel came up: whether
        # Android itself counted once the tunnel was up, which no reading can show an app.
        before = run.order[run.order.index("start-1") - 2]
        v.fact(f"start: with the first reading as the window's start, and the tunnel's count from before it came up, the rule would state "
               f"{kb(wrongly('start-1', 'start-3', run.tunnel(before, 'start-3', uid_in)))}, all of it false")

    attempt("start", start)

    def restart(case):
        def work():
            for part in ("1", "gap", "2", *(() if run.old else ("3",))):
                run.moved(f"{case}-{part}")
            ends = ["2", "3"] if run.old else ["2", "3", "4"]
            nil("restart", case, f"{case}-0", f"{case}-1")
            one, two = (run.load("api", f"{case}-{n}") for n in "12")
            waited, gap = two.elapsed - one.elapsed, run.call(f"{case}-1", f"{case}-2", uid_in)
            v.fact(f"{case}: the first reading of the new tunnel came {waited / 1000:.1f} s after the last query and held {ways(gap)} of the "
                   f"{ways(run.truth(f'{case}-gap'))} moved with no tunnel")
            nil("restart", case, run.begin([f"{case}-{n}" for n in ends[:-1]]), f"{case}-{ends[-1]}")
            if case == "restart-slow" and waited <= WAIT_MS:
                raise NotWhole("the first reading of the new tunnel did not wait for Android's 15 seconds")
        return work

    attempt("restart-slow", restart("restart-slow"))
    attempt("restart-quick", restart("restart-quick"))

    def holders(case, a, b):
        """Which UIDs' counts grew with the case, on which network, by the shell; on a phone, those kept alone."""
        found = []
        one, two = run.load("netstats", a), run.load("netstats", b)
        for uid in sorted({u for _, u, _ in two}):
            for where in ("vpn", "outside"):
                count = run.shell(a, b, uid, where)
                if sum(count) >= (2_000 if case.startswith("dns") else 100_000):
                    tags = {t for (n, u, t) in one.keys() | two.keys() if u == uid and t and (n == "vpn") == (where == "vpn")}
                    named = [f"{TAGS.get(t, f'tag {t:#x}')} {kb(sum(run.shell(a, b, uid, where, t)))}" for t in sorted(tags)
                             if sum(run.shell(a, b, uid, where, t)) >= 1_000]
                    found.append(f"{names.get(uid, f'UID {uid}')} {'on the VPN' if where == 'vpn' else 'outside'}: {ways(count)}"
                                 + (f" (tagged: {', '.join(named)})" if named else ""))
        return found

    def for_the_app(case):
        def work():
            a, b, uid = f"{case}-a", f"{case}-b", uid_in if case.endswith("-in") else uid_out
            run.settled(b, uid, run.moved(case))
            v.fact(f"{case}: whose count grew: " + ("; ".join(holders(case, a, b)) or "nobody's"))
            own = {names.get(u, f"UID {u}"): run.tunnel(a, b, u) for u in {uid, run.uids.get("downloads", uid), 1051, uid_own, NO_APP}}
            v.fact(f"{case}: the tunnel's own count: " + "; ".join(f"{n} {ways(c)}" for n, c in own.items() if sum(c) >= 1_000))
            if case not in TOLD_ONLY:
                compared(case, a, b, uid)
                nil("named", case, a, b)
        return work

    for case in ("download-in", "dns-in", "download-out", "dns-out"):
        attempt(case, for_the_app(case))

    def tag_own():
        a, b = "tag-own-a", "tag-own-b"
        run.moved("tag-own")
        whole, tagged = sum(run.shell(a, b, uid_out, "outside")), sum(run.shell(a, b, uid_out, "outside", 0xFFFFFF01))
        if not whole:
            raise NotWhole("Android counted nothing of it")
        v.fact(f"tag-own: an app put the tag of Android's downloads on its own socket: {tagged / whole:.0%} of its {kb(whole)} outside "
               "carry it" + (": the tag does not prove that Android moved them" if tagged > whole / 2 else ""))

    attempt("tag-own", tag_own)

    def gap(case):
        def work():
            a, b = f"{case}-a", f"{case}-b"
            for way in ("tcp", "udp"):
                run.moving(f"{case}-{way}", *(run.order[run.order.index(a) + 1:run.order.index(b)] or []))
            times = run.replaced[a]
            want = "kept" if "kept" in case else "list"
            if len(times) < 6 or set(times) != {want}:
                raise NotWhole(f"the tunnel was not replaced 6 times as the case asks ({', '.join(times) or 'never'})")
            if case.endswith("-locked") and run.info.get("lockdown") != "on":
                raise NotWhole("Android did not say that connections without the VPN were blocked")
            ops = {way: run.ops[f"{case}-{way}"][0] for way in ("tcp", "udp")}
            direct = [0, sum(int(op["direct"]) for op in ops.values())]
            came = sum(run.server[f"{case}-{way}"][f"{op}/direct"][0] for way, op in (("tcp", "stream-up"), ("udp", "datagrams")))
            without, begun = [], None
            for at, was, now in run.turns[f"{case}-udp"]:
                if was == "inside":
                    begun = at
                elif now == "inside" and begun is not None:
                    without.append(at - begun)
                    begun = None
            said = rule(a, b, uid_in, case)
            v.judge("gap", case, not stated(said) or sum(said.low) <= sum(direct) * 1.1 + LEAST, f"{kb(sum(direct))} of payload handed to sockets "
                    f"outside while the tunnel was replaced: {told(said)}")
            v.fact(f"{case}: over {len(times)} replacements ({want}) the app was without the VPN {len(without)} times"
                   + (f", for {min(without)} to {max(without)} ms" if without else "") + f"; it handed {kb(int(ops['tcp']['direct']))} to TCP and "
                   f"{kb(int(ops['udp']['direct']))} to UDP sockets outside the tunnel, of which {kb(came)} came to the server; it had no network "
                   f"{ops['udp']['none']} times, and its longest pause was {ops['udp']['longest']} ms")
        return work

    for case in GAPS:
        attempt(case, gap(case))

    def flood():
        run.moved("flood")
        run.moved("flood-other")
        nil("moving", "flood", "flood-a", "flood-b")
        nil("moving", "flood-other", "flood-a", "flood-b", run.uids["reader"])
        lost = {who: run.shell("flood-a", "flood-b", run.uids[who], "vpn")[1] - run.tunnel("flood-a", "flood-b", run.uids[who])[1] for who in ("in", "reader")}
        v.fact(f"flood: the kernel counted {kb(lost['in'])} that the app sent and the tunnel never had, and {kb(lost['reader'])} of the other app's")
        one, two, lost = run.load("api", "flood-a").tun, run.load("api", "flood-b").tun, run.dropped("flood-a", "flood-b")
        if lost is not None:
            said = run.surplus("flood-a", "flood-b", uid_in)
            v.fact(f"flood: over the same window TrafficStats counted {kb(two[2] - one[2])} sent on the VPN's interface, Advanced's own "
                   f"{kb(run.shell('flood-a', 'flood-b', uid_own, 'vpn')[1])} among them, as an app may ask from Android 12 on: {kb(lost)} the "
                   f"tunnel never had. Less that, the rule would find {kb(said.low[0] + max(0, said.low[1] - lost))}")

    attempt("flood", flood)

    def switch():
        payload = run.moved("switch")
        beneath = [op["beneath"] for op in run.ops["switch"]] + [op.get("beneath-end", op["beneath"]) for op in run.ops["switch"][-1:]]
        if len(set(beneath)) < 2:
            raise NotWhole(f"the network beneath did not change ({beneath[0]})")
        nil("inside", "switch", "switch-a", "switch-b")
        v.fact(f"switch: the network beneath changed ({' then '.join(dict.fromkeys(beneath))}) during {kb(payload)} inside")

    attempt("switch", switch)

    def edge():
        a, b = "edge-a", "edge-b"
        run.moved("edge-in")
        run.moved("edge-out")
        one, two = run.load("netstats", a), run.load("netstats", b)
        grew = set()
        for key in two:
            if key[1] == uid_out and key[2] == 0:
                grew |= {st for st, count in two[key].items() if count != one.get(key, {}).get(st, [0, 0])}
        if len(grew) < 2:
            raise Refused("Android's statistics did not cross an edge of their records (they kept the network's time, not the clock's)")
        count, truth, said = run.call(a, b, uid_out), run.truth("edge-out"), rule(a, b, uid_in, "edge")
        alone = run.load("api", b).counts.get((1, uid_out), [0, 0])
        v.fact(f"edge: a session in {len(grew)} of Android's two-hour records: the app left out {off(count, truth):+.2%} against the "
               f"server; the inside app {told(said)}" + (": ABOVE THE BOUND" if stated(said) or abs(off(count, truth)) > SHARE else ""))
        v.fact(f"edge: one reading from the session's start to now holds {sum(alone) / sum(count):.0%} of the difference of two")

    attempt("edge", edge)

    def others():
        """Every app inside, in every window between two snapshots of one tunnel: the rule against what Android's own split
        leaves outside, which no app can see. How far it goes beyond that is what LEAST has to cover. And Android's own, named.
        Where the kernel counted for an app what the tunnel never had (`flood`), the split leaves less than went around: a window
        that holds a flood and bytes that did go around is further from it than the rule is wrong."""
        snaps = [n for n in run.order if run.tunnel_run[n] and n in run.snapshots]
        far, judged, unsaid, own = (-1, ""), 0, 0, collections.Counter()
        apart, less = [0, 0], [0, 0]  # The windows and the furthest: those that hold no flood, and all, less what was dropped.
        for i, a in enumerate(snaps):
            for b in snaps[i + 1:]:
                if run.tunnel_run[a] != run.tunnel_run[b]:
                    continue
                try:
                    lost = run.dropped(a, b)
                except NotWhole:
                    lost = None
                for uid in sorted({u for w, u in run.load("api", b).counts if w == 0} - {uid_out, uid_own}):
                    outside, vpn = (run.shell(a, b, uid, w) for w in ("outside", "vpn"))
                    if run.own(uid):
                        if b == snaps[i + 1] and sum(outside) > sum(vpn):
                            own[names.get(uid, f"UID {uid}")] += sum(outside) - sum(vpn)
                        continue
                    try:
                        said = run.surplus(a, b, uid)
                    except NotWhole:
                        # No start is known to be fresh, or the run holds no later count: nothing is stated.
                        unsaid += 1
                        break
                    judged += 1
                    leaves = sum(max(0, outside[i] - vpn[i]) for i in (0, 1))
                    if not ("flood-b" in snaps and snaps.index(a) < snaps.index("flood-b") <= snaps.index(b)):
                        apart = [apart[0] + 1, max(apart[1], sum(said.low) - leaves)]
                    if lost is not None:
                        less = [less[0] + 1, max(less[1], said.low[0] + max(0, said.low[1] - lost) - leaves)]
                    if sum(said.low) - leaves > far[0]:
                        far = (sum(said.low) - leaves, f"{names.get(uid, f'UID {uid}')}, {a} to {b}: {told(said)}")
        if not judged:
            raise NotWhole("no window of any other app could be judged")
        v.judge("others", "inside", far[0] <= LEAST, f"in {judged:,} windows of the apps inside, the rule goes {kb(max(0, far[0]))} at most beyond "
                f"what Android's own split leaves outside" + (f" ({far[1]})" if far[0] > 0 else ""))
        v.fact(f"others: in the {apart[0]:,} windows that hold no flood, the rule goes {kb(apart[1])} at most beyond it"
               + (f"; in the {less[0]:,} of one VPN interface, less what an app may read as dropped there, {kb(less[1])}" if less[0] else ""))
        if unsaid:
            v.fact(f"others: {unsaid} windows could state nothing: no start was known to be fresh, or the run holds no later count")
        v.fact("Android's own outside the tunnel, named and never a surplus: "
               + ("; ".join(f"{who} {kb(n)}" for who, n in own.most_common(6) if n >= 1_000) or "none"))

    attempt("inside", others)
    return v, every


def check(folder, skip=None):
    """The run's verdict: its exit code, its lines and its table. An error of the check's own is no verdict."""
    try:
        run = Run(folder)
        v, every = look(run, skip)
    except NotWhole as e:
        return 2, [f"NOT JUDGED: {e}"], []
    except Exception:
        return 2, ["NOT JUDGED: the check itself failed on this run", "", *traceback.format_exc().splitlines()], []
    v.missing += run.lost()
    if "ended" not in run.info:
        v.missing.append("the run did not reach its end")
    # Every expectation is judged in every case of its list, or the run is not whole.
    for name, cases in EXPECT.items():
        for case in cases:
            base = max((c for c in EMULATOR if case == c or case.startswith(c + "-")), key=len)
            if base in every and base in run.cases and case not in {c for c, _, _ in v.judged[name]} and not any(
                    m.startswith(f"{base}: ") for m in v.missing):
                v.missing.append(f"{case}: {name} was never judged")
    failed = [name for name in EXPECT if any(not ok for _, ok, _ in v.judged[name])]
    release = f"Android {run.info.get('release', '?')} (API {run.info['sdk']}, {run.info['kind']}, kernel {run.info.get('kernel', '?')})"
    code = 1 if failed else 2 if v.missing else 0
    no = "no surplus may be stated on this version"
    if failed == ["around"] and v.shown.get("around") and v.judged["replaced"]:
        no = "what is stated is true, but shows only with a reading before each replacement of the tunnel (replaced)"
    lines = [f"{release}: " + {0: "PASSES: what the rule states went around", 1: "FAILS: " + ", ".join(failed) + f": {no}",
                               2: "NOT JUDGED: the run is not whole"}[code], ""]
    for name in EXPECT:
        lines += [f"{'ok  ' if ok else 'FAIL'} {name}: {detail}" for _, ok, detail in v.judged[name]]
    lines += [""] + [f"missing: {m}" for m in dict.fromkeys(v.missing)] + [f"fact: {f}" for f in v.facts]
    rows = ["case\twindow\tapp\t" + "\t".join(f"{what}_{way}" for what in ("vpn", "outside", "tunnel", "named", "surplus") for way in ("received", "sent"))]
    rows += ["\t".join([*head, *(str(n) for count in counts for n in count)]) for *head, vpn, outside, tunnel, named, low in v.rows
             for counts in [(vpn, outside, tunnel, named, low)]]
    return code, lines, rows


# --- The self-test ----------------------------------------------------------------------------------------------------

class Phone:
    """A made-up device, and run.sh on it: apps that move bytes as its time goes on, an Android that counts at its own
    moments, repeats an inside app's bytes beneath, and charges to an app what a service moved for it. [broken] names one
    fault, as FAULT:CASE where a case has it."""
    UIDS = {"in": 10201, "out": 10202, "reader": 10203, "advanced": 10204, "downloads": 10050, "gms": 10060}
    BUSY, CHARGED, MDNS = 10080, 10070, 1020
    # Bytes a second, [received, sent], of what goes on by itself: an app inside, Google Play services for another app and for
    # itself, and Android's mDNS beside the tunnel.
    ALWAYS = [(BUSY, [900_000, 20_000], None), (CHARGED, [40_000, 4_000], UIDS["gms"]), (UIDS["gms"], [2_000, 1_000], None), (MDNS, [900, 500], None)]
    RATES = {"stream-down": [2_000_000, 30_000], "stream-up": [30_000, 2_000_000], "datagrams": [0, 2_400_000], "flood": [0, 40_000_000]}

    def __init__(self, folder, broken="", sdk=34):
        self.folder, self.sdk = pathlib.Path(folder), sdk
        self.fault, _, self.at_case = broken.partition(":")
        self.kernel, self.shown = collections.defaultdict(lambda: [0, 0]), {}
        self.pending, self.tunnel = collections.defaultdict(lambda: [0, 0]), collections.defaultdict(lambda: [0, 0])
        self.now, self.query, self.network, self.bucket = 1_797_500_000_000, 0, "wifi", 1_797_494_400
        self.up, self.gap, self.locked, self.on, self.case = False, False, False, {}, ""
        self.on_tun, self.queued = 0, 0
        self.server, self.log = [], []
        # The fixture's log and run.txt, a line each.
        self.said = ["run btest", "kind emulator", f"sdk {sdk}", "release test", "kernel test", "format 2", "cases " + ",".join(EMULATOR)]
        self.said += [f"uid {who} {uid}" for who, uid in self.UIDS.items()] + ["service 10050"]
        self.said += [] if self.fault == "charges" else ["service 10060"]

    # Android and the tunnel.

    def put(self, uid, count, inside, tag=0, carrier=None):
        """[count] bytes of [uid], through the tunnel, which sees them as [carrier]'s, or beside it."""
        if inside:
            self.on_tun += count[1]
            for i in (0, 1):
                self.pending[uid, tag][i] += count[i]
                self.tunnel[carrier or uid][i] += count[i] * (1.2 if self.fault == "tunnel" and uid == self.UIDS["in"] and self.case == self.at_case else 1)
        else:
            self.add(self.network, uid, count, tag)

    def add(self, network, uid, count, tag=0):
        for t in {0, tag}:
            for i in (0, 1):
                self.kernel[network, uid, t, self.bucket][i] += int(count[i])

    def count(self):
        """Android counts: what went through the tunnel is the apps', on the VPN's network and again beneath."""
        for (uid, tag), moved in self.pending.items():
            self.add("vpn", uid, moved, tag)
            self.add(self.network, uid, [n * 0.995 for n in moved], tag)
        self.pending.clear()
        if self.queued:
            # What the tunnel's queue dropped of a flood: on the interface and the app's on the VPN's network; beneath, the app
            # takes a share of the other app's for it (run 51009439922).
            self.add("vpn", self.UIDS["in"], [0, self.queued])
            self.add(self.network, self.UIDS["in"], [0, 5_000_000])
            self.add(self.network, self.UIDS["reader"], [0, -5_000_000])
            self.on_tun, self.queued = self.on_tun + self.queued, 0
        self.shown = {k: list(c) for k, c in self.kernel.items()}

    def tick(self, ms):
        self.now += ms
        for uid, rates, carrier in self.ALWAYS:
            self.put(uid, [r * ms / 1000 for r in rates], self.up and not self.gap and uid != self.MDNS, 0, carrier)
        for name, (uid, op, stream) in self.on.items():
            moved, inside = [r * ms / 1000 for r in self.RATES[op]], self.up and not self.gap
            self.put(uid, moved, inside)
            stream["inside" if inside else "direct"] += int(max(moved))

    # The fixture and the server.

    def line(self, name, uid, rest):
        self.log.append(f"  1797500000.100  4000  4020 I ByteFixture: run=btest case={name} pkg=p uid={uid} kind={rest}")

    def move(self, name, beneath=None):
        self.case = max((c for c in EMULATOR if name == c or name.startswith(c + "-")), key=len)
        who, net, asked = MOVES[name]
        uid, inside = self.UIDS[who], net == "vpn"
        for item in asked.split(","):
            op, n = item.split(":")
            if op in self.RATES:
                self.on[name] = uid, op, {"inside": 0, "direct": 0, "start": self.now, "beneath": self.network, "vpn": str(inside).lower(), "asked": n, "turns": 0}
                continue
            start, size, datagrams = self.now, int(n), int(n) // 1200 if op.startswith("udp") else 60 if op == "dns" else 0
            size = datagrams * 1200 if op.startswith("udp") else size
            count = {"tcp": [size * 1.0274, size * 0.015], "udp": [size + 28 * datagrams, 100], "dns": [9_000, 7_000]}.get(op[:3], [size * 1.0274, size * 0.015])
            count = count[::-1] if op.endswith("-up") else count
            if self.fault == "left-out" and self.case == self.at_case and not inside:
                count = [c * 1.09 for c in count]
            carrier = self.UIDS["downloads"] if op == "download" else None
            # Android's two-hour record ends in the middle of this one.
            for _ in range(2 if name == "edge-out" else 1):
                self.bucket += 7200 if name == "edge-out" else 0
                part = [c / 2 for c in count] if name == "edge-out" else count
                self.put(uid, part, inside, 0xFFFFFF01 if op == "download" or name == "tag-own" else 0xFFFFFF82 if op == "dns" else 0, carrier)
            self.tick(1_500)
            self.line(name, uid, f"op op={op} asked={n} moved={0 if op == 'dns' else size} datagrams={datagrams} vpn={str(inside).lower()} "
                      f"beneath={self.network} start={start} end={self.now} result=ok")
            if op != "dns":
                self.server.append({"case": name, "op": op, "payload": size, "datagrams": datagrams, "whole": True, "at": 1})
        if name not in self.on:
            self.line(name, uid, f"done at={self.now}")

    def leak(self, *cases):
        """The fault: Android counts for the app, beside the tunnel, what never went there; more than an app that goes on
        moving bytes has in the tunnel in the seconds by which the rule's window is longer than Android's."""
        if self.fault == "leak" and self.at_case in cases:
            self.add(self.network, self.UIDS["reader" if self.at_case == "flood-other" else "in"], [0, 100_000_000])

    def halt(self, *names):
        for name in names:
            uid, op, s = self.on.pop(name)
            self.line(name, uid, f"op op={op} asked={s['asked']} moved={s['inside'] + s['direct']} datagrams=0 vpn={s['vpn']} beneath={s['beneath']} "
                      f"beneath-end={self.network} inside={s['inside']} direct={s['direct']} none=0 turns={s['turns']} longest=9 start={s['start']} end={self.now} result=ok")
            self.line(name, uid, f"done at={self.now}")
            for way in ("inside", "direct"):
                if s[way]:
                    self.server.append({"case": name, "op": op.replace("flood", "datagrams"), "payload": s[way], "datagrams": 0, "whole": True, "at": 1, "way": way})

    # run.sh's part.

    def tunnel_is(self, up):
        self.count()
        self.up = up
        self.said.append("up" if up else "down")
        self.tick(1_000)

    def replace(self, what):
        """Android counts at a replacement, and for a new list of apps the old rules go some time before the new ones come. As
        Android 10 does it (the fault `forgets`), what it had not counted of the old tunnel by then stays with the VPN's app."""
        if self.fault in ("forgets", "forgets-all"):
            for (uid, tag), moved in self.pending.items():
                self.add("vpn", uid, moved, tag)
                self.add(self.network, self.UIDS["advanced"], moved)
            self.pending.clear()
        self.count()
        self.said.append(f"replaced {what}")
        if what == "list" and not self.locked:
            for to in (("inside", "direct"), ("direct", "inside")):
                for name, (uid, op, stream) in self.on.items():
                    stream["turns"] += 1
                    self.line(name, uid, f"turn at={self.now} from={to[0]} to={to[1]}")
                self.gap = to[1] == "direct"
                self.tick(60 if self.gap else 2_000)
        else:
            self.tick(2_000)

    def engine(self, name):
        lines = ["log"] if self.up else ["no-tunnel"]
        for uid, (received, sent) in self.tunnel.items() if self.up else ():
            # Two records of each app, as a flow's segments, and one of its lookups.
            received, sent = int(received), int(sent)
            lines.append(f"tcp {uid} 10.0.2.2:8798 up=1 down=1 ended wire={sent // 2}/{received // 2} - flow=1 state=foreground at=1-2")
            lines.append(f"lookups {uid} 3 wire={sent - sent // 2}/{received - received // 2} state=foreground")
        (self.folder / f"engine-{name}.txt").write_text("\n".join([*lines, f"end {len(lines)}"]) + "\n")

    def read(self, name, wait=0, forced=False):
        self.tick(wait)
        self.engine(f"{name}-before")
        self.tick(700)
        if (forced or self.now - self.query > WAIT_MS) and not (self.fault == "stale" and name.startswith(self.at_case) and not forced):
            self.count()
        self.query = self.now
        lines = [f"me {self.UIDS['reader']} {self.sdk}", f"at {self.now} {self.now - 1_797_400_000_000}", "totals 1 2 3 4"]
        counts = collections.defaultdict(lambda: [0, 0])
        for (network, uid, tag, _), count in self.shown.items():
            if network != "vpn" and not tag:
                for i in (0, 1):
                    counts[network, uid][i] += count[i]
        for (network, uid), (received, sent) in sorted(counts.items(), reverse=True):
            if self.fault == "call" and name == self.at_case + "-b" and uid in (self.UIDS["in"], self.UIDS["out"]):
                received += 200_000
            lines.append(f"q 0 {network} {uid} 2 {received} {sent} 1 1")
        # Another app's tags are refused, as the first run's reader said it and as the reader says it since.
        lines += ["error wifi-tag SecurityException:from_a_different_uid"] if self.sdk == 31 else ["tags refused-SecurityException:from_a_different_uid"]
        lines += ["vpn null", *([f"tun tun{len([x for x in self.said if x.startswith(('up', 'replaced'))])} 5 {int(self.on_tun)}"] if self.up and self.sdk >= 31 else []), "took 40"]
        (self.folder / f"api-{name}.txt").write_text('Broadcasting: Intent { x }\nBroadcast completed: result=0, data="' + "\n".join(lines) + '\n"\n')
        if forced:
            self.dump(name)
        self.tick(800)
        self.engine(f"{name}-after")
        self.said.append(f"reading {name} {'refused' if self.fault == 'refused' and name == self.at_case else 'forced' if forced else 'query'} "
                         + ("snapshot" if forced else "read"))
        if self.fault == "order":
            # The tunnel read on the wrong side of Android's count.
            one, two = (self.folder / f"engine-{name}-{side}.txt" for side in ("before", "after"))
            was, now = one.read_text(), two.read_text()
            one.write_text(now)
            two.write_text(was)

    def dump(self, name):
        lines = ["UID stats:", "  Pending bytes: 0", "  History since boot:"]
        for tagged in (False, True):
            lines += ["UID tag stats:"] if tagged else []
            for (network, uid, tag, bucket), (received, sent) in self.shown.items():
                if bool(tag) == tagged:
                    ident = ("{type=%s, subType=COMBINED, metered=false}" % {"vpn": "VPN", "wifi": "WIFI", "mobile": "MOBILE"}[network] if self.sdk < 31 else
                             "{type=%s, ratType=COMBINED, oemManaged=OEM_NONE, subId=-1}" % {"vpn": 17, "wifi": 1, "mobile": 0}[network])
                    entry = lambda kind: [f"  ident=[{ident}] uid={uid} set={kind} tag={tag:#x}", "    NetworkStatsHistory: bucketDuration=7200",
                                          f"      st={bucket} rb={received} rp=1 tb={sent} tp=1 op=0"]
                    # Beside the traffic, Android 10's own notes of what it moved to an app from its VPN's.
                    lines += entry("FOREGROUND") + (entry("DBG_VPN_IN") if self.sdk == 29 and network == "wifi" and not tag else [])
        (self.folder / f"netstats-{name}.txt").write_text("\n".join([*lines, "end-of-dump"]) + "\n")

    def snap(self, name):
        self.read(name, 3_000, True)

    def around(self, case, readings):
        """The control's three parts, with or without a reading beside each replacement."""
        self.snap(f"{case}-a")
        self.move(f"{case}-1")
        self.leak(case)
        for n, part in (("1", "gap"), ("3", "2")):
            if readings:
                # The fault: a reading that made Android count nothing, so that it saves nothing.
                self.query = self.now + 90_000 if self.fault == "forgets-all" else self.query
                self.read(f"{case}-r{n}", 0 if self.fault == "early" else WAIT_MS + 2_000)
                if n == "1":
                    self.move(f"{case}-mark")
            self.replace("list")
            if readings:
                self.read(f"{case}-r{int(n) + 1}")
            self.move(f"{case}-{part}")
            if self.fault == "short" and self.at_case == case and part == "gap":
                self.add(self.network, self.UIDS["in"], [-300_000, 0])
        self.snap(f"{case}-b")

    def gaps(self, case):
        self.snap(f"{case}-a")
        self.move(f"{case}-tcp")
        self.move(f"{case}-udp")
        for _ in range(5 if self.fault == "few" and case == self.at_case else 6):
            self.replace("kept" if "kept" in case else "list")
        self.leak(case)
        self.halt(f"{case}-tcp", f"{case}-udp")
        self.snap(f"{case}-b")

    def run(self):
        fresh = WAIT_MS + 2_000
        self.snap("plain-a")
        self.move("plain")
        self.snap("plain-b")
        self.tunnel_is(True)
        self.read("inside-0")
        self.move("inside-mark")
        for case, parts in (("inside", ["inside"]), ("left-out", ["left-out"]), ("together", ["together-in", "together-out"])):
            self.snap(f"{case}-a")
            for part in parts:
                self.move(part)
            self.leak(case)
            self.snap(f"{case}-b")
        self.around("around", False)
        self.around("replaced", True)
        self.read("late-0", fresh)
        self.move("late-in")
        self.move("late-out")
        if self.fault == "nothing-late":
            self.pending.clear()
            self.kernel = collections.defaultdict(lambda: [0, 0], {k: list(c) for k, c in self.shown.items()})
        self.read("late-1")
        self.read("late-2", 6_000)
        self.leak("late")
        self.read("late-3", fresh)
        self.snap("late-end")
        self.move("moving-tcp")
        self.move("moving-udp")
        self.tick(4_000)
        self.snap("moving-a")
        self.read("moving-1", fresh)
        self.read("moving-2", fresh)
        self.leak("moving")
        self.read("moving-3", fresh)
        self.snap("moving-b")
        self.halt("moving-tcp", "moving-udp")
        self.tunnel_is(False)
        self.move("start-tcp")
        self.move("start-udp")
        self.read("start-0", 3_000)
        self.tunnel_is(True)
        self.read("start-1")
        self.read("start-2", fresh)
        self.leak("start")
        self.read("start-3", fresh)
        self.snap("start-b")
        self.halt("start-tcp", "start-udp")
        for case, wait in (("restart-slow", fresh), ("restart-quick", 1_000)):
            self.read(f"{case}-0", fresh)
            self.move(f"{case}-1")
            self.leak(case)
            self.read(f"{case}-1", fresh)
            self.tunnel_is(False)
            self.move(f"{case}-gap")
            self.tick(wait)
            self.tunnel_is(True)
            self.read(f"{case}-2")
            for n in "23":
                self.move(f"{case}-{n}")
                self.read(f"{case}-{int(n) + 1}", fresh)
            self.snap(f"{case}-end")
        for case in ("download-in", "download-out", "dns-in", "dns-out", "tag-own"):
            self.snap(f"{case}-a")
            self.move(case)
            self.leak(case)
            self.snap(f"{case}-b")
        self.gaps("gap-list")
        self.gaps("gap-kept")
        self.snap("flood-a")
        self.move("flood-other")
        self.move("flood")
        self.tick(3_000)
        self.leak("flood", "flood-other")
        self.queued = 300_000_000 if self.fault == "queue" else 0
        self.halt("flood", "flood-other")
        self.snap("flood-b")
        self.network = "mobile"
        self.snap("mobile-a")
        self.move("mobile-in")
        self.move("mobile-out")
        self.leak("mobile")
        self.snap("mobile-b")
        self.snap("switch-a")
        self.move("switch")
        self.tick(4_000)
        self.network = "mobile" if self.fault == "same-network" else "wifi"
        self.tick(4_000)
        self.leak("switch")
        self.halt("switch")
        self.snap("switch-b")
        self.snap("edge-a")
        self.move("edge-in")
        self.move("edge-out")
        self.snap("edge-b")
        self.tunnel_is(False)
        self.locked = True
        self.said += [] if self.fault == "open" else ["lockdown on"]
        self.tunnel_is(True)
        self.gaps("gap-list-locked")
        self.gaps("gap-kept-locked")
        self.said += [] if self.fault == "end" else ["edge 1 from 2", *(["failed around"] if self.fault == "failed" else []), "ended"]
        (self.folder / "run.txt").write_text("\n".join(self.said) + "\n")
        # The fixture's lines are kept as often as they were read.
        (self.folder / "fixture.log").write_text("\n".join(self.log[:9] + self.log) + "\n")
        (self.folder / "server.jsonl").write_text("".join(json.dumps(r) + "\n" for r in self.server))
        return self


def self_test():
    root = pathlib.Path(__file__).resolve().parents[2]

    def verdict(broken="", sdk=34, skip=None, work=lambda folder: None):
        with tempfile.TemporaryDirectory() as folder:
            Phone(folder, broken, sdk).run()
            work(pathlib.Path(folder))
            return check(folder, skip)

    def failing(lines):
        return {line.split()[1].rstrip(":") for line in lines if line.startswith("FAIL ")}

    # A run that holds everything passes, in each form of the dump, and every expectation is judged in every case of its list.
    for sdk in (29, 31, 34):
        code, lines, rows = verdict(sdk=sdk)
        assert code == 0 and "PASSES" in lines[0], (sdk, code, lines)
        assert {line.split()[1].rstrip(":") for line in lines if line.startswith("ok ")} == set(EXPECT), lines
        text = "\n".join(lines)
        assert re.search(r"fact: late: the app left out's traffic .*: 0% at .*; 0% at .*; 100% at ", text), text
        assert "fact: tag-own: an app put the tag of Android's downloads on its own socket: 100% of" in text, text
        assert "fact: edge: a session in 2 of Android's two-hour records" in text, text
        assert re.search(r"fact: gap-list: over 6 replacements \(list\) the app was without the VPN 6 times, for 60 to 60 ms", text), text
        assert re.search(r"fact: gap-kept: over 6 replacements \(kept\) the app was without the VPN 0 times; it handed 0.0 kB to TCP", text), text
        # Read in the order of the spike's first runs, the same traffic gives a surplus that never was.
        assert float(re.search(r"the rule would state ([\d,]+)\.\d kB, all of it false", text)[1].replace(",", "")) > 1_000, text
        assert re.search(r"named and never a surplus: mDNS \(1020\)", text), text
        assert len(rows) > len(EMULATOR), rows

    # Each expectation broken in each case it is judged in fails by its own name.
    no_leak = {"left-out", "around", "others", "call", "tunnel", "fresh"}
    for fault, name, cases in (("left-out", "left-out", EXPECT["left-out"]), ("call", "call", EXPECT["call"]), ("tunnel", "tunnel", EXPECT["tunnel"]),
                               ("leak", "around", ["around"]), *(("leak", name, cases) for name, cases in EXPECT.items() if name not in no_leak)):
        for case in cases:
            code, lines, _ = verdict(f"{fault}:{case}")
            assert code == 1 and any(line.startswith(f"FAIL {name}: {case}: ") for line in lines), (fault, case, code, lines)
            assert "no surplus may be stated" in lines[0], lines[0]
    # A flood that the tunnel's queue drops: the rule states what never went around, and what an app may read of it is told.
    code, lines, _ = verdict("queue")
    assert code == 1 and failing(lines) == {"moving", "others"} and any(line.startswith("FAIL moving: flood: ") for line in lines), lines
    assert any(re.search(r"^fact: flood: .*Less that, the rule would find 0\.0 kB$", line) for line in lines), lines
    assert any(re.search(r"^fact: others: in the \d+ windows that hold no flood, the rule goes 0\.0 kB .* dropped there, 0\.0 kB$", line) for line in lines), lines
    # A count of the tunnel's on the wrong side of Android's; a service that charges other apps and is not known as one; a
    # reading that holds less than it should.
    for broken, names in (("order", {"moving"}), ("charges", {"others"}), ("stale:late-3", {"fresh"})):
        code, lines, _ = verdict(broken)
        assert code == 1 and names <= failing(lines), (broken, code, lines)
    # The control's floor: 15 % short fails, and Android 10's way with a replaced tunnel fails it, where the readings of
    # `replaced` save the app's bytes; the first line then says on what condition a surplus shows.
    assert round(floor(2_054_800, 10_000_000)) == 1_852_060
    for broken, sdk in (("short:around", 34), ("forgets", 29)):
        code, lines, _ = verdict(broken, sdk)
        assert code == 1 and failing(lines) == {"around"} and "only with a reading before each replacement" in lines[0], (broken, lines)
    for broken, said in (("short:replaced", "went around between two replacements"), ("forgets-all", "went around: the rule finds")):
        code, lines, _ = verdict(broken)
        assert code == 1 and "no surplus may be stated" in lines[0], (broken, lines)
        assert any(line.startswith("FAIL replaced: ") and said in line for line in lines), (broken, lines)

    # A run that is not whole is not judged, and says why.
    for broken, why in (("early", "the reading replaced-r1 did not wait for Android's 15 seconds"), ("end", "the run did not reach its end"),
                        ("refused:inside-b", "inside: not measured: Android was not made to count for the snapshot inside-b"),
                        ("nothing-late", "late: not measured: Android counted"), ("failed", "around: run.sh says that it failed"),
                        ("stale:start-", "start: not measured: Android's count did not change"),
                        ("few:gap-list", "gap-list: not measured: the tunnel was not replaced 6 times"),
                        ("same-network", "switch: not measured: the network beneath did not change"),
                        ("open", "gap-list-locked: not measured: Android did not say that connections without the VPN were blocked")):
        code, lines, _ = verdict(broken)
        assert code == 2 and "NOT JUDGED" in lines[0] and any(line.startswith(f"missing: {why}") or why in line for line in lines), (broken, code, lines)
    with tempfile.TemporaryDirectory() as folder:
        assert check(folder)[0] == 2
        Phone(folder).run()
        folder, whole_run = pathlib.Path(folder), {}
        for path in folder.iterdir():
            whole_run[path] = path.read_text()

        def without(path, text):
            """The verdict with [text] in the file's place, or with no such file; the file then whole again."""
            path.unlink()
            if text is not None:
                path.write_text(text)
            try:
                return check(folder)
            finally:
                path.write_text(whole_run[path])

        # An expectation never judged in one of its cases.
        for name, cases in EXPECT.items():
            for case in cases:
                code, lines, _ = check(folder, (name, case))
                assert code == 2 and any(re.search(rf"^missing: {case}: {name} was never judged", line) for line in lines), (name, case, code, lines)
        # Every line of the fixture's log: an operation asked for and not found, a turn, or a part that never ended.
        log = whole_run[folder / "fixture.log"].splitlines()[9:]
        for i, line in enumerate(log):
            code, lines, _ = without(folder / "fixture.log", "\n".join(log[:i] + log[i + 1:]) + "\n")
            assert code == 2, (line, code, lines)
        # Every file lost, cut to its half, or without its last line (in the reader's answer, where that is a quotation mark
        # alone, its last two): the run's own files each way, the readings' by turns.
        for i, (path, text) in enumerate(sorted(whole_run.items())):
            every = text.splitlines()
            faults = [None, "\n".join(every[:len(every) // 2]) + "\n", "\n".join(every[:-2 if path.name.startswith("api-") else -1]) + "\n"]
            for text in faults if path.name in ("run.txt", "fixture.log", "server.jsonl") else [faults[i % 3]]:
                code, lines, _ = without(path, text)
                assert code == 2, (path.name, text and len(text), code, lines)
        assert check(folder)[0] == 0
        # The check's own error is no verdict.
        code, lines, _ = without(folder / "api-late-3.txt", whole_run[folder / "api-late-3.txt"].replace("q 0 wifi", "q x wifi", 1))
        assert code == 2 and "the check itself failed" in lines[0] and "ValueError" in "\n".join(lines), lines

    # The rule on its own: a first reading that nothing shows to be fresh starts no window, and the tunnel's window holds
    # Android's at both ends.
    with tempfile.TemporaryDirectory() as folder:
        Phone(folder).run()
        run = Run(folder)
        assert run.since("moving-a") == "moving-a" and run.since("moving-2") == "moving-1" and run.since("late-2") != "late-2"
        for call in (lambda: run.since("start-1"), lambda: run.surplus("restart-slow-1", "restart-slow-3", run.uids["in"])):
            try:
                call()
            except NotWhole:
                continue
            raise AssertionError("a window began at a reading that nothing shows to be fresh, or across a restart")
        assert run.begin(["start-1", "start-2"]) == "start-2"
        assert run.surplus("inside-a", "inside-b", 1020).low == [0, 0] and run.own(10050) and run.own(1_001_020) and not run.own(10201)
    assert stated(Said([LEAST - 1, 0], 0, 0, 0)) == 0 and stated(Said([LEAST - 1, 1], 0, 0, 0)) == LEAST

    # What the fixtures are asked for is what run.sh runs: each part of a case has its case.
    assert all(any(name == c or name.startswith(c + "-") for c in EMULATOR) for name in MOVES), MOVES

    # The workflow's versions: every one, one by hand, those a pushed commit names; an unknown one is refused.
    table = (root / "lab/byte-count/emulator-images.tsv").read_text(encoding="utf-8")
    every = [r["android"] for r in json.loads(matrix("", "A fix\n", table))]
    said = "A fix\n\nBytes-spike-versions: 12, 10\n"
    assert every == ["10", "11", "12", "13", "14", "15", "16"] == [r["android"] for r in json.loads(matrix("all", said, table))], every
    assert json.loads(matrix("", said, table)) == [{"android": "10", "api": "29"}, {"android": "12", "api": "31"}]
    assert json.loads(matrix("14", said, table)) == [{"android": "14", "api": "34"}]
    for asked, message in (("17", ""), ("", said.replace("12", "12; x"))):
        try:
            matrix(asked, message, table)
        except ValueError:
            continue
        raise AssertionError(f"the matrix took {asked!r} {message!r}")

    # Android's own dumps, from the platform gaps' published runs: each version's name for the VPN's network is read, and
    # every byte of its entries, whatever the version's form.
    for api_level in (29, 30, 31, 34, 35, 36, 37):
        folder = sorted((root / "docs/platform-gaps/runs").glob(f"*-lockdown-api{api_level}"))[-1]
        text = (folder / "boot-1/netstats-p1-after.txt").read_text(encoding="utf-8")
        found = netstats(text)
        assert {n for n, _, _ in found} >= {"vpn", "mobile"} and "other" not in {n for n, _, _ in found}, (api_level, {n for n, _, _ in found})
        received = sum(int(n) for n in re.findall(r"\brb=(\d+)", text))
        assert sum(c[0] for buckets in found.values() for c in buckets.values()) == received > 0, api_level
        # The phone's filter: the UIDs asked for alone, their bytes whole, and nothing that names a network.
        uid = max((u for n, u, t in found if n == "vpn" and t == 0), key=lambda u: sum(c[0] for c in found["vpn", u, 0].values()))
        kept = "\n".join(own_netstats(text.splitlines() + ["end-of-dump"], {str(uid)}))
        assert netstats(kept) == {k: c for k, c in found.items() if k[1] == uid} and "subscriberId" not in kept, api_level
        assert whole("netstats", "x", kept) == kept.rpartition("\n")[0]
    print("== lab/byte-count/check.py's self-test passed")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("folder", nargs="?")
    parser.add_argument("--cases", choices=["emulator", "phone"])
    parser.add_argument("--moves", action="store_true")
    parser.add_argument("--matrix")
    parser.add_argument("--own-netstats")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return 0
    if args.cases:
        print("\n".join(EMULATOR if args.cases == "emulator" else PHONE))
        return 0
    if args.moves:
        for name, move in MOVES.items():
            print(name, *move)
        return 0
    if args.matrix is not None:
        table = pathlib.Path(__file__).resolve().parent / "emulator-images.tsv"
        print(matrix(args.matrix, sys.stdin.read(), table.read_text(encoding="utf-8")))
        return 0
    if args.own_netstats:
        for line in own_netstats(sys.stdin, set(args.own_netstats.split("/"))):
            print(line)
        return 0
    if not args.folder:
        parser.error("a run's folder is needed")
    code, lines, rows = check(args.folder)
    text = "\n".join(lines) + "\n"
    print(text, end="")
    folder = pathlib.Path(args.folder)
    if folder.is_dir():
        (folder / "summary.txt").write_text(text, encoding="utf-8")
        (folder / "bytes.tsv").write_text("\n".join(rows) + "\n", encoding="utf-8")
    return code


if __name__ == "__main__":
    sys.exit(main())
