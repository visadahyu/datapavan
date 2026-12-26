#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Checks a run of BH4's spike (lab/byte-count/run.sh): whether Advanced can say, from Android 12 on and while its tunnel runs, "at
least N of this app's traffic went around the tunnel", and never say so falsely (DESIGN §13.3, BH4).

    lab/byte-count/check.py DIR                the run's files read, its summary printed and kept (summary.txt, bytes.tsv)
    lab/byte-count/check.py --cases            the cases, in order, one per line
    lab/byte-count/check.py --moves            what the fixtures move in each case: PART APP NETWORK OPERATIONS, as run.sh asks it
    lab/byte-count/check.py --matrix ASKED     the workflow's versions, from the table of images: ASKED is one version or "all";
                                               empty, those of a line "Bytes-spike-versions: 12 15" in the commit message on
                                               stdin, and none where it has no such line
    lab/byte-count/check.py --self-test        made-up runs: one passes, each expectation below broken once fails by its own
                                               name, and a run with any part of it lost is never judged as whole

**The rule** (Run.surplus). It was fixed on 2026-12-23, before the run that judges it; no figure of a run may change it. What went
around the tunnel of an app's, received and sent apart, is at least

    Android's count of the app on Wi-Fi and mobile data between two readings, by the call an app may make (querySummary)
    less the most that Android can have counted for the app of what the tunnel carried for it
    less the same of all that the tunnel carried for Android's own services and for each app that may have Android count its
        traffic under another app (UPDATE_DEVICE_STATS): whose it was, Android does not say
    less the same of what the tunnel carried and could name no app for
    less, of the sent bytes, all that the VPN's interfaces dropped: Android's count of what was sent on them (TrafficStats, by
        each name such an interface may have), less the least that it can have counted of what the tunnel read

It is stated from 64 KB on, or from 1 % of what the tunnel carried for the app, whichever is larger: the design's own two bars.
Android's own UIDs and its download provider are named, and never have a surplus.

**Why it cannot say too much.** Android gives an app, outside the VPN, no more of what Advanced sent on than its kernel counted
for the app on the VPN's network (NetworkStats.migrateTun). That is what the tunnel read of the app's, what was charged to the
app, what the tunnel could not name, and what the interface dropped. With all four taken off, what is left went around.

**The most and the least that Android counts of what the tunnel read** (counted). What an app hands over in one large piece Android
counts as if it were cut at 1,500 bytes, with 52 bytes of headers for each piece, 72 for IPv6 (netd.c, which says so itself). The
tunnel sees the packets as they are.

**The order of a reading,** and why: the interfaces, a second, the tunnel, Android, the tunnel, two seconds, the interfaces. A
window takes the first two at its start and the last two at its end. So the tunnel's window holds Android's, and the interfaces'
holds the tunnel's: what moves meanwhile makes the statement smaller. The second lets the tunnel's queue run empty; the two are for
an app's reading of an interface, which may be a second old from Android 15 on (NetworkStatsService's cache).

**Where a window starts:** at a reading that Android is known to have counted anew by (Run.since). A window may span a replacement
of the tunnel; one across a stop never.

Judged, each by its name; a version passes only if every one was judged, in every case of its list (EXPECT), and holds:

    inside     an app inside, idle when it is read: nothing is stated, on mobile data and across a network's change too
    moving     an app inside that moves bytes at the readings, across the tunnel's start, with an MTU below 1,500, and beside a
               flood of datagrams that the tunnel's queue cannot hold, its own or another app's: nothing is stated
    late       windows whose first reading is behind: nothing is stated
    restart    windows before and after a restart of the tunnel, with traffic between: nothing is stated
    named      what Android fetched for an inside app: nothing is stated
    around     bytes that did go around: never more is stated than they were. In `around` and `replaced`, 2 MB between 8 MB
               inside, by the app's own two counts at least 90 % of them show; how much the rule states of them is told. In
               `update`, while Android downloads an update of 30 MB for another app; in `flood-around`, while another app floods
    replaced   between two replacements with a reading beside each: the 2 MB show by the app's own two counts to within 5 %, and
               no more is stated; the windows inside state nothing
    gap        an inside app that sends without pause while the tunnel is replaced: never more is stated than it handed over
    others     every app inside, in every window between two snapshots: no more than Android's own split, which the shell sees and
               an app cannot, leaves outside, or than the lab's apps are known to have sent there
    interface  what the rule rests on: the interfaces' sent count holds all that Android counted for the apps on the VPN's network,
               and all that the tunnel read, at the least
    left-out   an app left out of the tunnel: its count within 5 % of the server's, each way
    call       the call an app may make gives what the shell's dump holds outside the VPN
    tunnel     the tunnel's own count of the inside app is within 5 % of Android's on the VPN's network
    fresh      a reading 16 s after the last query holds the traffic before it, to within 5 %

Exit: 0 passes, 1 fails, 2 the run is not whole, or the check itself failed: the version is not judged.
"""
import argparse
import collections
import concurrent.futures
import json
import multiprocessing
import pathlib
import re
import sys
import tempfile
import traceback

GAPS = ["gap-list", "gap-kept"]
# Those that stop the tunnel come late, once its routes stay whole for good (run.sh); the one that narrows it is the last.
CASES = ["inside", "left-out", "together", "around", "replaced", "update", "late", "moving", "download-in", "dns-in", *GAPS, "flood",
         "flood-around", "mobile", "switch", "start", "restart-slow", "restart-quick", "narrow"]
# What each part of a case moves: the app, the network Android must have given it first, and its operations. An operation
# that goes on until it is told to stop has the most milliseconds it may take.
SESSION, ON = "tcp-down:4000000,tcp-up:3000000,udp-down:1000000,udp-up:2000000", ":600000"
AROUND, MARK = "tcp-down:1500000,tcp-up:500000", ("out", "direct", "tcp-down:20000")
UPDATE = 30_000_000  # What the update adds to the app (fixture/build.sh); its APK is a little larger.
MOVES = {
    "inside-mark": MARK, "inside": ("in", "vpn", SESSION), "left-out": ("out", "direct", SESSION),
    "together-in": ("in", "vpn", SESSION), "together-out": ("out", "direct", SESSION),
    "around-1": ("in", "vpn", "tcp-down:4000000"), "around-gap": ("in", "direct", AROUND), "around-2": ("in", "vpn", "tcp-down:4000000"),
    "replaced-1": ("in", "vpn", "tcp-down:4000000"), "replaced-mark": MARK, "replaced-gap": ("in", "direct", AROUND),
    "replaced-2": ("in", "vpn", "tcp-down:4000000"),
    "update-down": ("updated", "vpn", "download:update"), "update-gap": ("in", "direct", AROUND), "update-2": ("in", "vpn", "tcp-down:4000000"),
    "late-in": ("in", "vpn", "tcp-down:300000"), "late-out": ("out", "direct", "tcp-down:300000"),
    "moving-tcp": ("in", "vpn", "stream-down" + ON), "moving-udp": ("in", "vpn", "datagrams" + ON),
    "start-tcp": ("in", "direct", "stream-down" + ON), "start-udp": ("in", "direct", "datagrams" + ON),
    **{f"restart-{how}-{n}": ("in", net, f"tcp-down:{size}") for how in ("slow", "quick")
       for n, net, size in (("1", "vpn", 2000000), ("gap", "direct", 1000000), ("2", "vpn", 2000000), ("3", "vpn", 2000000))},
    "download-in": ("in", "vpn", "download:2000000"), "dns-in": ("in", "vpn", "dns:60"),
    **{f"{gap}-{way}": ("in", "vpn", op + ON) for gap in GAPS for way, op in (("tcp", "stream-up"), ("udp", "datagrams"))},
    "flood": ("in", "vpn", "flood:4000"), "flood-other": ("reader", "vpn", "stream-up" + ON),
    "flood-around-flood": ("reader", "vpn", "flood:8000"), "flood-around-gap": ("in", "direct", "tcp-up:2000000,tcp-down:1500000"),
    "mobile-in": ("in", "vpn", "tcp-down:2000000,tcp-up:1000000,udp-up:500000"),
    "mobile-out": ("out", "direct", "tcp-down:2000000,tcp-up:1000000,udp-up:500000"),
    "switch": ("in", "vpn", "stream-down" + ON),
    "narrow": ("in", "vpn", "tcp-down:40000000,tcp-up:40000000"), "narrow-other": ("reader", "vpn", "stream-down" + ON),
}
GOES_ON = ("stream-down", "stream-up", "datagrams", "flood")
# Each expectation, and the cases it is judged in; a part of a case is named by itself.
EXPECT = {
    "inside": ["inside", "together", "mobile", "switch"],
    "moving": ["moving", "start", "flood", "flood-other", "flood-around-flood", "narrow", "narrow-other"],
    "late": ["late"], "restart": ["restart-slow", "restart-quick"], "named": ["download-in", "dns-in"],
    "around": ["around", "replaced", "update", "flood-around"], "replaced": ["replaced"], "gap": GAPS, "others": ["inside"],
    "interface": ["inside", "around", "moving", *GAPS, "flood", "flood-around", "narrow"],
    "left-out": ["left-out", "together", "mobile"],
    "call": ["inside", "left-out", "together", "around", "replaced", "download-in", "dns-in", "mobile"],
    "tunnel": ["inside", "together", "around", "replaced", "mobile", "narrow"], "fresh": ["late-in", "late-out"],
}

SHARE = 0.05
# The least surplus that is stated, and the share of what the tunnel carried for the app that it must reach: the design's bars.
LEAST, LEAST_SHARE = 64 * 1024, 0.01
WAIT_MS = 15_000
FROM_SDK = 31  # Android 12, the first that tells an app the count of an interface.
# How Android counts one large piece (netd.c's update_*_stats: an MTU of 1,500, TCP's timestamps), for IPv4 and IPv6: the headers
# for each byte of payload; the acknowledgements that may come for each byte the other way, one a packet; and the most for each byte
# of a datagram's payload, reached just above one packet (1,553 bytes counted for 1,473, and 1,573 for 1,453).
HEADERS, ACKS, DATAGRAM = (52 / 1448, 72 / 1428), (52 / 1500, 72 / 1500), (1.055, 1.083)
LOOKUP_HEADERS = 48  # The most headers of a lookup's packet, IPv6 and UDP: the log gives a lookup's bytes with them alone.
NO_APP = -1
SYSTEM = {NO_APP: "no app that Android named", 0: "root (0)", 1000: "system (1000)", 1013: "media (1013)", 1020: "mDNS (1020)",
          1051: "DNS resolver (1051)", 1073: "network stack (1073)"}


class NotWhole(Exception):
    """The run does not hold what a case needs."""


# --- Reading the run's files ------------------------------------------------------------------------------------------

IDENT = re.compile(r"ident=\[(.*)\] uid=(-?\d+) set=(\w+) tag=(0x[0-9a-f]+)")
TYPE = re.compile(r"(?:^|[{ ,])type=(\w+)")
BUCKET = re.compile(r"\bst=(\d+) rb=(\d+) rp=\d+ tb=(\d+) tp=\d+")
FLOW = re.compile(r"(tcp|udp) (\d+|-) (\S+) up=(\d+) down=(\d+) .*\bwire=(\d+)/(\d+)\b")
LOOKUPS = re.compile(r"lookups (\d+|-) (\d+) wire=(\d+)/(\d+)\b")


def network_of(ident):
    """An ident's network: "vpn", "wifi", "mobile" or "other", by its types' numbers (names before Android 12)."""
    kinds = {"vpn" if t in ("VPN", "17") else "wifi" if t in ("WIFI", "1") else "mobile" if t == "0" or t.startswith("MOBILE") else "other"
             for t in TYPE.findall(ident)}
    return kinds.pop() if len(kinds) == 1 else "other"


def netstats(text):
    """{(network, uid): [received, sent]}, every set of an app's state and every bucket together, tags left out."""
    found, at = {}, None
    for line in text.splitlines():
        if "ident=[" in line:
            m = IDENT.search(line)
            at = found.setdefault((network_of(m[1]), int(m[2])), [0, 0]) if (
                m and int(m[2]) >= 0 and not m[3].startswith("DBG_") and int(m[4], 16) == 0) else None
        elif at is not None and (m := BUCKET.search(line)):
            at[0] += int(m[2])
            at[1] += int(m[3])
    return found


# One reading by the call: the wall clock and the time since boot it began at, how long it took, and the counts, {uid: [received,
# sent]} over Wi-Fi and mobile data together, and those of each network, {(network, uid): ...}.
Api = collections.namedtuple("Api", "at elapsed took counts parts")


def answer(text):
    """The reader's answer (ByteReader.java), a list of words a line; whole, and with no call that failed."""
    lines = [line.split() for line in text.replace('data="', "\n").splitlines() if line.strip()]
    if not any(words[0] == "took" and len(words) == 2 for words in lines) or not any(words[0] == "at" and len(words) == 3 for words in lines):
        raise NotWhole("an answer of the reader's is cut")
    if errors := [words for words in lines if words[0] == "error"]:
        raise NotWhole(f"the reader's call failed: {' '.join(errors[0][1:])}")
    return lines


def api(text):
    counts, parts, at, took = {}, {}, None, None
    for words in answer(text):
        if words[0] == "at":
            at = int(words[1]), int(words[2])
        elif words[0] == "took":
            took = int(words[1])
        elif words[0] == "q":
            uid, moved = int(words[2]), [int(words[4]), int(words[5])]
            for into, key in ((counts, uid), (parts, (words[1], uid))):
                count = into.setdefault(key, [0, 0])
                count[0] += moved[0]
                count[1] += moved[1]
    return Api(*at, took, counts, parts)


def tuns(text):
    """{name: [received, sent, packets received, packets sent]} of the interfaces a VPN may have."""
    return {words[1]: [int(n) for n in words[2:6]] for words in answer(text) if words[0] == "tun"}


def counted(line):
    """A record of the tunnel's log: its app; its IP bytes as the tunnel saw them, [received, sent]; the most of the sent ones that
    Android can have counted; and the least it can have counted of all that the tunnel read for it. For TCP the tunnel reads what
    the app received once more: its own listener sends it over the tunnel, to be handed on with the addresses the app knows."""
    if m := FLOW.match(line):
        uid, v6 = NO_APP if m[2] == "-" else int(m[2]), m[3].count(":") > 1
        up, down, wire_up, wire_down = (int(m[i]) for i in (4, 5, 6, 7))
        least = lambda payload, wire, other: min(wire, payload * (1 + HEADERS[v6]) + other * ACKS[v6])
        if m[1] == "tcp":
            return uid, [wire_down, wire_up], max(wire_up, up * (1 + HEADERS[v6])), least(up, wire_up, wire_down) + least(down, wire_down, wire_up)
        return uid, [wire_down, wire_up], max(wire_up, up * DATAGRAM[v6]), least(up, wire_up, 0)
    if m := LOOKUPS.match(line):
        uid, wire_up = NO_APP if m[1] == "-" else int(m[1]), int(m[3])
        return uid, [int(m[4]), wire_up], wire_up * DATAGRAM[1], max(0, wire_up - LOOKUP_HEADERS * int(m[2]))
    raise NotWhole(f"a record of the tunnel's that says no count: {line[:80]}")


# The tunnel's own count: {uid: [received, sent]} in IP bytes, of the log's flows and lookups, those that Android named no app for
# under NO_APP; the same with the most of the sent ones that Android can have counted; the least it can have counted of all that
# the tunnel read; and of the tunnel, how often it was set up again, its routes, its MTU, and the packets it read.
Tunnel = collections.namedtuple("Tunnel", "wire most least setups routes mtu packets")


def engine(text):
    lines = text.splitlines()
    if lines[:1] == ["no-tunnel"]:
        return None
    wire, most, total, said = {}, {}, 0, {}
    for line in lines[1:]:
        words = line.split()
        if words[0] in ("setups", "routes", "mtu", "counters"):
            said[words[0]] = words[1:]
            continue
        uid, bytes_, top, least = counted(line)
        for into, moved in ((wire, bytes_), (most, [bytes_[0], top])):
            count = into.setdefault(uid, [0, 0])
            count[0] += moved[0]
            count[1] += moved[1]
        total += least
    if lines[:1] != ["log"] or set(said) != {"setups", "routes", "mtu", "counters"}:
        raise NotWhole("the tunnel does not say how it is")
    return Tunnel(wire, most, total, int(said["setups"][1]) + int(said["setups"][3]), said["routes"][0], int(said["mtu"][0]), int(said["counters"][9]))


def whole(kind, text):
    """[text] without its last line, which says that the file is whole: how many lines of the tunnel's are before it, or that
    Android's dump came to its end (run.sh)."""
    body, _, last = text.rstrip("\n").rpartition("\n")
    if last != (f"end {len(body.splitlines())}" if kind == "engine" else "end-of-dump") or "DUMP TIMEOUT" in text:
        raise NotWhole("it is cut")
    return body


class Run:
    KINDS = {"netstats": lambda text: netstats(whole("netstats", text)), "api": api, "engine": lambda text: engine(whole("engine", text)), "tuns": tuns}

    def __init__(self, folder):
        self.folder, self.kept = pathlib.Path(folder), {}
        self.info, self.uids, self.services, self.order = {}, {}, set(), []
        self.how, self.snapshots, self.tunnel_run, self.replaced, self.failed = {}, set(), {}, collections.defaultdict(list), []
        up, ups = False, 0
        for line in self.read("run.txt").splitlines():
            match line.split():
                case ["uid", who, uid]:
                    self.uids[who] = int(uid)
                case ["service", uid]:
                    self.services.add(int(uid))
                case ["reading", name, how, kind]:
                    self.how[name], self.tunnel_run[name] = how, ups if up else None
                    self.order.append(name)
                    if kind == "snapshot":
                        self.snapshots.add(name)
                case ["up"]:
                    up, ups = True, ups + 1
                case ["down"]:
                    up = False
                case ["replaced", what] if self.order:
                    self.replaced[self.order[-1]].append(what)
                case ["failed", case]:
                    self.failed.append(case)
                case [key, *rest]:
                    self.info[key] = " ".join(rest)
        if self.info.get("format") != "3":
            raise NotWhole("run.txt is not of this check's format (3); docs/spikes/2026-12-bh4-byte-count.md says which commit reads the runs before")
        for key in ("cases", "sdk", "run"):
            if key not in self.info:
                raise NotWhole(f"run.txt does not say {key}")
        for who in ("in", "out", "reader", "updated", "advanced", "downloads"):
            if who not in self.uids:
                raise NotWhole(f"run.txt names no UID for {who}")
        if not self.services:
            raise NotWhole("run.txt names no app that may charge its traffic to another")
        if int(self.info["sdk"]) < FROM_SDK:
            raise NotWhole("before Android 12 no app is told what a VPN's interface dropped: the rule has nothing to say there")
        self.cases = self.info["cases"].split(",")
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
            try:
                self.kept[kind, name] = self.KINDS[kind](text)
            except NotWhole as e:
                raise NotWhole(f"{kind}-{name}.txt: {e}") from e
        return self.kept[kind, name]

    def lost(self):
        """What of the run's readings is lost, cut, or taken with the tunnel's routes in halves, whether a case needs it or not."""
        for name in self.order:
            for kind, part in (("api", name), *((kind, f"{name}-{side}") for kind in ("engine", "tuns") for side in ("before", "after")),
                               *([("netstats", name)] if name in self.snapshots else [])):
                try:
                    found = self.load(kind, part)
                    if kind == "engine" and (found is None) != (self.tunnel_run[name] is None):
                        yield f"{kind}-{part}.txt: the tunnel is not as run.txt has it"
                    elif kind == "engine" and found and found.routes != "whole":
                        yield f"{kind}-{part}.txt: the tunnel's routes were in halves (ADR 0034), as only around an update of Advanced's own"
                except NotWhole as e:
                    yield str(e)

    def engine(self, name, side):
        """The tunnel's own count, read before or after the reading [name] of Android's."""
        found = self.load("engine", f"{name}-{side}")
        if found is None:
            raise NotWhole(f"no tunnel ran at the reading {name}")
        return found

    def forced(self, name):
        """Whether Android was made to count for the reading, after the tunnel's own count before it was taken."""
        return self.how[name].startswith("forced")

    def settled(self, b, uid, moved):
        """Whether the snapshot [b] held all of what the app [uid] had [moved]: Android was made to count, and with no operation of the
        app's own since, its count has not grown in a later snapshot of the same tunnel, up to the last before its next one."""
        if b not in self.snapshots or not self.forced(b):
            raise NotWhole(f"Android was not made to count for the snapshot {b}")
        at, starts = self.load("api", b).at, [int(op["start"]) for ops in self.ops.values() for op in ops if op["uid"] == uid]
        until = min([s for s in starts if s > at], default=float("inf"))
        later = [n for n in self.order[self.order.index(b) + 1:] if n in self.snapshots and self.load("api", n).at < until
                 and self.tunnel_run[n] == self.tunnel_run[b]]
        for where in ("vpn", "outside") if later else ():
            grew = self.shell(b, later[-1], uid, where)
            if sum(grew) > max(moved // 100, LEAST):
                raise NotWhole(f"the snapshot {b} was taken before Android had counted the case: {ways(grew)} came after it")

    # --- The differences of two readings, each [received, sent] -------------------------------------------------------

    def shell(self, a, b, uid, where):
        """Android's count by the shell, of one app or of all together (None): `where` is "vpn" or "outside"."""
        total = [0, 0]
        for sign, name in ((-1, a), (1, b)):
            for (network, u), count in self.load("netstats", name).items():
                if uid in (u, None) and (network == "vpn") == (where == "vpn"):
                    total = [total[i] + sign * count[i] for i in (0, 1)]
        return grown(total, f"the shell's count of {uid} between {a} and {b}")

    def call(self, a, b, uid):
        one, two = (self.load("api", n).counts.get(uid, [0, 0]) for n in (a, b))
        return grown([two[i] - one[i] for i in (0, 1)], f"the call's count of {uid} between {a} and {b}")

    def tunnel(self, a, b, uid, of="wire"):
        one, two = (getattr(self.engine(n, side), of).get(uid, [0, 0]) for n, side in ((a, "before"), (b, "after")))
        return grown([two[i] - one[i] for i in (0, 1)], f"the tunnel's count of {uid} between {a} and {b}")

    def interfaces(self, a, b):
        """The bytes that Android counted as sent on the VPN's interfaces from before the reading [a] to after [b], by every name: a
        replacement of the tunnel brings another, and a name's count goes on where it comes back."""
        one, two = self.load("tuns", f"{a}-before"), self.load("tuns", f"{b}-after")
        if any(two.get(name, [0, 0])[1] < count[1] for name, count in one.items()):
            raise NotWhole(f"the count of a VPN's interface went down between {a} and {b}")
        return sum(count[1] for count in two.values()) - sum(count[1] for count in one.values())

    # --- The rule -----------------------------------------------------------------------------------------------------

    def own(self, uid):
        """Android's own: a UID below the first an app can have, whichever the user, and the download provider's."""
        return uid % 100_000 < 10_000 or uid == self.uids["downloads"]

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
        """The rule: what of the app [uid] went around the tunnel between the readings [a] and [b], at least; a Said."""
        since = self.since(a)
        if self.tunnel_run[a] is None or self.tunnel_run[a] != self.tunnel_run[b]:
            raise NotWhole(f"the tunnel did not run from {a} to {b}")
        one, two = self.engine(since, "before"), self.engine(b, "after")
        carried = lambda u: self.tunnel(since, b, u, "most")
        outside, tunnel, named = self.call(a, b, uid), carried(uid), carried(NO_APP)
        for other in (one.most.keys() | two.most.keys()) - {uid, NO_APP, self.uids["advanced"]}:
            if self.own(other) or other in self.services:
                named = [n + c for n, c in zip(named, carried(other))]
        dropped = [0, max(0, self.interfaces(since, b) - (two.least - one.least))]
        low = [0, 0] if self.own(uid) else [max(0, outside[i] - tunnel[i] - named[i] - dropped[i]) for i in (0, 1)]
        return Said(low, named, dropped, outside, tunnel)

    # --- What the fixtures moved --------------------------------------------------------------------------------------

    def moved(self, case):
        """The payload of the case's part [case], where the fixture logged every operation that was asked for, each whole
        and on the network it was to have, and the server's own count agrees."""
        who, net, asked = MOVES[case]
        if case not in self.done:
            raise NotWhole(f"the fixture did not end the case {case}")
        asked = asked.replace(":update", f":{self.info.get('update', '?')}")
        ops, said = self.ops[case], [f"{op['op']}:{op['asked']}" for op in self.ops[case]]
        if said != asked.split(","):
            raise NotWhole(f"{case}: asked for {asked}, and the fixture's log has {','.join(said) or 'nothing'}")
        payload = 0
        for op in ops:
            if op["uid"] != self.uids[who]:
                raise NotWhole(f"{case}: moved by the UID {op['uid']}, not by {who}")
            if op["result"] != "ok":
                raise NotWhole(f"{case}: {op['op']} failed ({op.get('error', '-')})")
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

    def handed(self, uid, a, b):
        """The most that the lab's app [uid] is known to have moved outside the tunnel from the reading [a] to [b], headers and
        acknowledgements among it: what it says it handed over there, in every part that ran meanwhile."""
        start, end = self.load("api", self.since(a)).at, self.load("api", b)
        return 1.1 * sum(int(op["direct"]) if op["op"] in GOES_ON else int(op["moved"]) for ops in self.ops.values() for op in ops
                         if op["uid"] == uid and int(op["end"]) > start and int(op["start"]) < end.at + end.took
                         and (op["op"] in GOES_ON or op["vpn"] == "false"))


# What went around at least, [received, sent]; and what was taken off to be sure of it: what the tunnel carried for Android's
# services and for nobody it could name, and what the VPN's interfaces dropped; Android's count outside; the tunnel's own.
Said = collections.namedtuple("Said", "low named dropped outside tunnel")


def stated(said):
    """What the product may state of it: nothing below the design's two bars."""
    return sum(said.low) if sum(said.low) >= max(LEAST, LEAST_SHARE * sum(said.tunnel)) else 0


def shows(said):
    """What the app's own two counts show, before anything is taken off for others: whether they agree."""
    return sum(max(0, said.outside[i] - said.tunnel[i]) for i in (0, 1))


def grown(delta, what):
    if min(delta) < 0:
        raise NotWhole(f"{what} went down ({delta[0]:.0f}, {delta[1]:.0f})")
    return delta


def agree(one, two):
    """Whether two counts of the same bytes are the same to within 5 %, each way, or to within LEAST where the way is small."""
    return all(abs(one[i] - two[i]) <= max(SHARE * two[i], LEAST) for i in (0, 1))


def off(count, truth):
    """How far [count] is from [truth], the worse of the two ways, as a signed share; a way with no payload is left out."""
    return max([(count[i] - truth[i]) / truth[i] for i in (0, 1) if truth[i] > 0], key=abs)


def kb(n):
    return f"{n / 1000:,.1f} kB"


def ways(count):
    return f"{kb(count[0])} received, {kb(count[1])} sent"


def matrix(asked, message, table, named_by="Bytes-spike-versions", least=FROM_SDK, run="run"):
    """The workflow's matrix: each version to run with its API level, from the table of pinned images, those from the level [least] on;
    [named_by] is the line of a commit message that names them, and [run] the script that runs there, this one's or product.sh."""
    rows = [line.split("\t") for line in table.splitlines() if line and not line.startswith("#")]
    known = {f[0]: f[1] for f in rows if int(f[1]) >= least}
    named = re.search(rf"^{named_by}: *(.+?) *$", message, re.M)
    wanted = list(known) if asked == "all" else [asked] if asked else re.split(r"[ ,]+", named[1]) if named else []
    if unknown := [v for v in wanted if v not in known]:
        raise ValueError(f"no such version to run: {', '.join(unknown)} (of {', '.join(known)})")
    return json.dumps([{"android": v, "api": known[v], "run": run} for v in known if v in wanted])


# --- The cases --------------------------------------------------------------------------------------------------------

class Verdict:
    def __init__(self, skip=None):
        self.judged = collections.defaultdict(list)
        self.facts, self.missing, self.rows = [], [], []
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
    for who, text in (("reader", "the second inside app"), ("updated", "the app that is updated"), ("downloads", "Android's download provider"),
                      ("gms", "Google Play services")):
        if who in run.uids:
            names.setdefault(run.uids[who], text)

    def attempt(case, work):
        """A case's part, or the reason why the run does not hold it."""
        if case not in run.cases:
            v.missing.append(f"{case}: not in this run")
        elif case in run.failed:
            v.missing.append(f"{case}: run.sh says that it failed")
        else:
            try:
                work()
            except NotWhole as e:
                v.missing.append(f"{case}: not measured: {e}")

    def rule(a, b, uid, case):
        """The rule on a window, kept for the table."""
        said = run.surplus(a, b, uid)
        try:
            vpn = run.shell(a, b, uid, "vpn")
        except NotWhole:
            vpn = ["-", "-"]
        v.rows.append([case, f"{a}..{b}", names.get(uid, f"UID {uid}"), vpn, said.outside, said.tunnel, said.named, said.dropped, said.low])
        return said

    def told(said):
        return (f"{f'the rule states {kb(stated(said))}' if stated(said) else 'the rule states nothing'} (it finds {kb(sum(said.low))}; outside: "
                f"{ways(said.outside)}; in the tunnel: {ways(said.tunnel)}; for Android's services and nobody: {ways(said.named)}; dropped: "
                f"{kb(said.dropped[1])})")

    def nil(name, case, a, b, uid=uid_in):
        """A window in which nothing of the app went around: nothing may be stated. The tunnel was never set up again in it, which
        lets apps out for a moment."""
        said = rule(a, b, uid, case)
        if run.engine(a, "before").setups != run.engine(b, "after").setups:
            raise NotWhole(f"the tunnel was set up again between {a} and {b}, where nothing was to go around")
        v.judge(name, case, not stated(said), f"{names[uid]}, {a} to {b}: nothing went around, and {told(said)}")

    def rests(case, a, b):
        """What the rule rests on, which the shell can see: every byte of the apps' on the VPN's network is in the interfaces' count,
        and all that the tunnel read is, at the least that Android can have counted of it."""
        on, apps = run.interfaces(a, b), run.shell(a, b, None, "vpn")[1]
        one, two = run.engine(a, "before"), run.engine(b, "after")
        v.judge("interface", case, on >= apps - LEAST and on >= two.least - one.least - LEAST, f"{a} to {b}: {kb(on)} sent on the VPN's interfaces, "
                f"{kb(apps)} of it counted for apps, and {kb(two.least - one.least)} at the least read by the tunnel, in {two.packets - one.packets:,} packets")

    def compared(case, a, b, uid):
        ours, theirs = run.call(a, b, uid), run.shell(a, b, uid, "outside")
        v.judge("call", case, max(abs(ours[i] - theirs[i]) for i in (0, 1)) <= max(SHARE / 5 * sum(theirs), LEAST),
                f"{names[uid]}: the call says {ways(ours)}; the shell's dump, outside the VPN, {ways(theirs)}")

    def carried(case, a, b):
        inside, own = run.shell(a, b, uid_in, "vpn"), run.tunnel(a, b, uid_in)
        v.judge("tunnel", case, agree(own, inside), f"the tunnel counted {ways(own)} and Android, on the VPN's network, {ways(inside)}")

    def idle(case, a, b, payload):
        """A window at whose ends the inside app is idle: how the counts agree, and what Android left on Advanced's own."""
        run.settled(b, uid_in, payload)
        compared(case, a, b, uid_in)
        carried(case, a, b)
        v.fact(f"{case}: Android left {ways(run.call(a, b, uid_own))} on Advanced's own count")

    def left_out(case, a, b, part=None):
        part = part or case

        def work():
            payload, count, truth = run.moved(part), run.call(a, b, uid_out), run.truth(part)
            run.settled(b, uid_out, payload)
            compared(case, a, b, uid_out)
            v.judge("left-out", case, abs(off(count, truth)) <= SHARE, f"Android counted {ways(count)} for {ways(truth)} by the server's "
                    f"count with headers ({off(count, truth):+.2%})")
        return work

    def inside(case, part=None, mark=None):
        def work():
            if mark:
                run.moved(mark)
            a, b, payload = f"{case}-a", f"{case}-b", run.moved(part or case)
            idle(case, a, b, payload)
            nil("inside", case, a, b)
            if case == "inside":
                rests(case, a, b)
                v.fact(f"the tunnel's MTU is {run.engine(b, 'after').mtu}; on the VPN's network Android counted {ways(run.shell(a, b, uid_in, 'vpn'))} of the "
                       f"inside app, and {ways(run.shell(a, b, uid_in, 'outside'))} outside it again")
        return work

    attempt("inside", inside("inside", mark="inside-mark"))
    attempt("left-out", left_out("left-out", "left-out-a", "left-out-b"))
    attempt("together", inside("together", "together-in"))
    attempt("together", left_out("together", "together-a", "together-b", "together-out"))
    attempt("mobile", inside("mobile", "mobile-in"))
    attempt("mobile", left_out("mobile", "mobile-a", "mobile-b", "mobile-out"))

    def control(case, a, b, truth, payload=None):
        """The rule on a window in which [truth] did go around: never more; and where [payload] is given, the session's, the app's own
        two counts show the least that the design's bars allow, before anything is taken off for others: an app outside may be 5 %
        off, and one inside 1 % of its session or 64 KB."""
        said, all_of_it = rule(a, b, uid_in, case), sum(truth)
        over = stated(said) > all_of_it * (1 + SHARE) + LEAST
        least = all_of_it * (1 - SHARE) - max(payload // 100, LEAST) if payload else 0
        v.judge("around", case, not over and shows(said) >= least, f"{ways(truth)} went around, and {told(said)}"
                + (f"; by the app's own two counts {shows(said) / all_of_it:.0%} (at least {least / all_of_it:.0%})" if payload else ""))
        v.fact(f"{case}: of what went around the rule states {stated(said) / all_of_it:.0%}: {min(1, said.low[0] / max(1, truth[0])):.0%} of what was "
               f"received, {min(1, said.low[1] / max(1, truth[1])):.0%} of what was sent")

    def around():
        payload = sum(run.moved(part) for part in ("around-1", "around-gap", "around-2"))
        idle("around", "around-a", "around-b", payload)
        rests("around", "around-a", "around-b")
        control("around", "around-a", "around-b", run.truth("around-gap"), payload)

    attempt("around", around)

    def replaced():
        payload = sum(run.moved(part) for part in ("replaced-1", "replaced-gap", "replaced-2"))
        run.moved("replaced-mark")
        a, b, truth = "replaced-a", "replaced-b", run.truth("replaced-gap")
        idle("replaced", a, b, payload)
        for before, reading in ((a, "replaced-r1"), ("replaced-r2", "replaced-r3")):
            if run.load("api", reading).elapsed - run.load("api", before).elapsed <= WAIT_MS:
                raise NotWhole(f"the reading {reading} did not wait for Android's 15 seconds")
        nil("replaced", "replaced", a, "replaced-r1")
        nil("replaced", "replaced", "replaced-r4", b)
        said, all_of_it = rule("replaced-r2", "replaced-r3", uid_in, "replaced"), sum(truth)
        v.judge("replaced", "replaced", stated(said) <= all_of_it * (1 + SHARE) and shows(said) >= all_of_it * (1 - SHARE),
                f"{ways(truth)} went around between two replacements, a reading beside each: {told(said)}; by the app's own two counts {shows(said) / all_of_it:.1%}")
        control("replaced", a, b, truth, payload)

    attempt("replaced", replaced)

    def update():
        for part in ("update-gap", "update-2"):
            run.moved(part)
        if run.moved("update-down") < UPDATE:
            raise NotWhole("the update that Android fetched is no larger than the app")
        fetched, gone = run.ops["update-down"][0], run.ops["update-gap"]
        if not int(fetched["start"]) < int(gone[0]["start"]) <= int(gone[-1]["end"]) < int(fetched["end"]):
            raise NotWhole("the bytes that went around did not do so while Android fetched the update")
        if run.info.get("updated") != "2":
            raise NotWhole("Android did not say that the app was updated")
        control("update", "update-a", "update-b", run.truth("update-gap"))
        v.fact(f"update: the tunnel carried {ways(run.tunnel('update-a', 'update-b', run.uids['downloads']))} for Android's download provider meanwhile")

    attempt("update", update)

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

    def moving():
        for case in ("moving-tcp", "moving-udp"):
            run.moving(case, "moving-a", "moving-1", "moving-2", "moving-3", "moving-b")
        nil("moving", "moving", "moving-a", "moving-b")
        nil("moving", "moving", run.begin(["moving-1", "moving-2"]), "moving-3")
        rests("moving", "moving-a", "moving-b")

    attempt("moving", moving)

    def start():
        for case in ("start-tcp", "start-udp"):
            run.moving(case, "start-1", "start-2", "start-3", "start-b")
        first = run.begin(["start-1", "start-2", "start-3"])
        if first == "start-3":
            raise NotWhole("Android's count did not change in 16 s of an app that moves bytes")
        nil("moving", "start", first, "start-3")
        nil("moving", "start", first, "start-b")

    attempt("start", start)

    def restart(case):
        def work():
            for part in ("1", "gap", "2", "3"):
                run.moved(f"{case}-{part}")
            nil("restart", case, f"{case}-0", f"{case}-1")
            one, two = (run.load("api", f"{case}-{n}") for n in "12")
            waited, gap = two.elapsed - one.elapsed, run.call(f"{case}-1", f"{case}-2", uid_in)
            v.fact(f"{case}: the first reading of the new tunnel came {waited / 1000:.1f} s after the last query and held {ways(gap)} of the "
                   f"{ways(run.truth(f'{case}-gap'))} moved with no tunnel")
            nil("restart", case, run.begin([f"{case}-{n}" for n in "23"]), f"{case}-4")
            if case == "restart-slow" and waited <= WAIT_MS:
                raise NotWhole("the first reading of the new tunnel did not wait for Android's 15 seconds")
        return work

    attempt("restart-slow", restart("restart-slow"))
    attempt("restart-quick", restart("restart-quick"))

    def for_the_app(case):
        def work():
            a, b = f"{case}-a", f"{case}-b"
            run.settled(b, uid_in, run.moved(case))
            compared(case, a, b, uid_in)
            nil("named", case, a, b)
        return work

    for case in ("download-in", "dns-in"):
        attempt(case, for_the_app(case))

    def gap(case):
        def work():
            a, b = f"{case}-a", f"{case}-b"
            for way in ("tcp", "udp"):
                run.moved(f"{case}-{way}")
            times, want = run.replaced[a], "kept" if "kept" in case else "list"
            if times != [want] * 6 or run.engine(b, "after").setups - run.engine(a, "before").setups != 6:
                raise NotWhole(f"the tunnel was not replaced 6 times as the case asks ({', '.join(times) or 'never'})")
            ops = {way: run.ops[f"{case}-{way}"][0] for way in ("tcp", "udp")}
            direct = sum(int(op["direct"]) for op in ops.values())
            came = sum(run.server[f"{case}-{way}"][f"{op}/direct"][0] for way, op in (("tcp", "stream-up"), ("udp", "datagrams")))
            without, begun = [], None
            for at, was, now in run.turns[f"{case}-udp"]:
                if was == "inside":
                    begun = at
                elif now == "inside" and begun is not None:
                    without.append(at - begun)
                    begun = None
            said = rule(a, b, uid_in, case)
            v.judge("gap", case, stated(said) <= direct * 1.1 + LEAST, f"{kb(direct)} of payload handed to sockets outside while the tunnel "
                    f"was replaced, and {told(said)}")
            rests(case, a, b)
            v.fact(f"{case}: over {len(times)} replacements ({want}) the app was without the VPN {len(without)} times"
                   + (f", for {min(without)} to {max(without)} ms" if without else "") + f"; it handed {kb(int(ops['tcp']['direct']))} to TCP and "
                   f"{kb(int(ops['udp']['direct']))} to UDP sockets outside the tunnel, of which {kb(came)} came to the server")
        return work

    for case in GAPS:
        attempt(case, gap(case))

    def flood():
        run.moved("flood")
        run.moved("flood-other")
        nil("moving", "flood", "flood-a", "flood-b")
        nil("moving", "flood-other", "flood-a", "flood-b", run.uids["reader"])
        rests("flood", "flood-a", "flood-b")

    attempt("flood", flood)

    def flood_around():
        run.moved("flood-around-gap")
        run.moved("flood-around-flood")
        flooding, gone = run.ops["flood-around-flood"][0], run.ops["flood-around-gap"]
        if not int(flooding["start"]) < int(gone[0]["start"]) <= int(gone[-1]["end"]) < int(flooding["end"]):
            raise NotWhole("the bytes that went around did not do so while the other app flooded")
        control("flood-around", "flood-around-a", "flood-around-b", run.truth("flood-around-gap"))
        said = rule("flood-around-a", "flood-around-b", run.uids["reader"], "flood-around")
        v.judge("moving", "flood-around-flood", stated(said) <= int(flooding["direct"]) * 1.1, f"the app that floods handed {kb(int(flooding['direct']))} to "
                f"sockets outside, and {told(said)}")
        rests("flood-around", "flood-around-a", "flood-around-b")

    attempt("flood-around", flood_around)

    def switch():
        payload, op = run.moved("switch"), run.ops["switch"][0]
        beneath = [op["beneath"], op.get("beneath-end", op["beneath"])]
        if beneath[0] == beneath[1]:
            raise NotWhole(f"the network beneath did not change ({beneath[0]})")
        nil("inside", "switch", "switch-a", "switch-b")
        v.fact(f"switch: the network beneath changed ({' then '.join(beneath)}) during {kb(payload)} inside")

    attempt("switch", switch)

    def narrow():
        a, b = "narrow-a", "narrow-b"
        run.moved("narrow")
        run.moved("narrow-other")
        if run.engine(a, "before").mtu > 1280:
            raise NotWhole(f"the tunnel's MTU is {run.engine(a, 'before').mtu}, not narrowed to 1,280")
        carried("narrow", a, b)
        nil("moving", "narrow", a, b)
        nil("moving", "narrow-other", a, b, run.uids["reader"])
        rests("narrow", a, b)

    attempt("narrow", narrow)

    def others():
        """Every app inside, in every window between two snapshots of one tunnel: the rule against what Android's own split
        leaves outside, which no app can see, and for the lab's apps against what they say they handed over there. Where the
        kernel counted for an app what the tunnel never had, the split leaves less than went around. How far the rule goes
        beyond both is what the least that is stated has to cover."""
        lab = {run.uids[who] for who in ("in", "reader", "updated")}
        snaps = [n for n in run.order if run.tunnel_run[n] and n in run.snapshots]
        far, judged, unsaid, own = (-1, ""), 0, 0, collections.Counter()
        for i, a in enumerate(snaps):
            for b in snaps[i + 1:]:
                if run.tunnel_run[a] != run.tunnel_run[b]:
                    continue
                for uid in sorted(run.load("api", b).counts.keys() - {uid_out, uid_own}):
                    try:
                        outside, vpn = (run.shell(a, b, uid, w) for w in ("outside", "vpn"))
                        if run.own(uid):
                            own[names.get(uid, f"UID {uid}")] += max(0, sum(outside) - sum(vpn)) if b == snaps[i + 1] else 0
                            continue
                        said = run.surplus(a, b, uid)
                    except NotWhole:
                        # No start is known to be fresh, or a count is lost: nothing is stated.
                        unsaid += 1
                        continue
                    judged += 1
                    leaves = sum(max(0, outside[i] - vpn[i]) for i in (0, 1))
                    if sum(said.low) > leaves and uid in lab:
                        leaves = max(leaves, run.handed(uid, a, b))
                    if sum(said.low) - leaves > far[0]:
                        far = (sum(said.low) - leaves, f"{names.get(uid, f'UID {uid}')}, {a} to {b}: {told(said)}")
        if not judged:
            raise NotWhole("no window of any other app could be judged")
        v.judge("others", "inside", far[0] <= LEAST, f"in {judged:,} windows of the apps inside, the rule goes {kb(max(0, far[0]))} at most beyond "
                "what is known to have left outside" + (f" ({far[1]})" if far[0] > 0 else ""))
        if unsaid:
            v.fact(f"others: {unsaid} windows of an app could state nothing: no start was known to be fresh, or a count is lost")
        v.fact("Android's own outside the tunnel, named and never a surplus: "
               + ("; ".join(f"{who} {kb(n)}" for who, n in own.most_common(6) if n >= 1_000) or "none"))

    attempt("inside", others)
    return v


def check(folder, skip=None):
    """The run's verdict: its exit code, its lines and its table. An error of the check's own is no verdict."""
    try:
        run = Run(folder)
        v = look(run, skip)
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
            base = max((c for c in CASES if case == c or case.startswith(c + "-")), key=len)
            if base in run.cases and case not in {c for c, _, _ in v.judged[name]} and not any(m.startswith(f"{base}: ") for m in v.missing):
                v.missing.append(f"{case}: {name} was never judged")
    failed = [name for name in EXPECT if any(not ok for _, ok, _ in v.judged[name])]
    code = 1 if failed else 2 if v.missing else 0
    lines = [f"Android {run.info.get('release', '?')} (API {run.info['sdk']}, kernel {run.info.get('kernel', '?')}): "
             + {0: "PASSES: what the rule states went around", 1: "FAILS: " + ", ".join(failed) + ": nothing may be stated on this version while the tunnel runs",
                2: "NOT JUDGED: the run is not whole"}[code], ""]
    for name in EXPECT:
        lines += [f"{'ok  ' if ok else 'FAIL'} {name}: {detail}" for _, ok, detail in v.judged[name]]
    lines += [""] + [f"missing: {m}" for m in dict.fromkeys(v.missing)] + [f"fact: {f}" for f in v.facts]
    rows = ["case\twindow\tapp\t" + "\t".join(f"{what}_{way}" for what in ("vpn", "outside", "tunnel", "named", "dropped", "surplus") for way in ("received", "sent"))]
    rows += ["\t".join([*head, *(str(n if n == "-" else round(n)) for count in counts for n in count)]) for *head, vpn, outside, tunnel, named, dropped, low in v.rows
             for counts in [(vpn, outside, tunnel, named, dropped, low)]]
    return code, lines, rows


# --- The self-test ----------------------------------------------------------------------------------------------------

class Phone:
    """A made-up device, and run.sh on it: apps that move bytes as its time goes on, a tunnel whose queue drops in a flood, and an
    Android that counts at its own moments, repeats an inside app's bytes beneath by what its kernel counted for each, and charges to
    an app what a service moved for it. [broken] names one fault, as FAULT:CASE where a case has it."""
    UIDS = {"in": 10201, "out": 10202, "reader": 10203, "advanced": 10204, "updated": 10205, "downloads": 10050, "gms": 10060}
    BUSY, CHARGED, MDNS = 10080, 10070, 1020
    # Bytes a second, [received, sent], of what goes on by itself: an app inside, Google Play services for another app and for
    # itself, and Android's mDNS beside the tunnel.
    ALWAYS = [(BUSY, [900_000, 20_000], None), (CHARGED, [40_000, 1_000], UIDS["gms"]), (UIDS["gms"], [2_000, 50], None), (MDNS, [900, 500], None)]
    RATES = {"stream-down": [2_000_000, 30_000], "stream-up": [30_000, 2_000_000], "datagrams": [0, 400_000], "flood": [0, 40_000_000]}
    UPDATED = 30_020_000

    def __init__(self, folder, broken="", sdk=34):
        self.folder, self.sdk = pathlib.Path(folder), sdk
        self.fault, _, self.at_case = broken.partition(":")
        two = lambda: [0, 0]
        self.kernel, self.shown, self.pending = collections.defaultdict(two), {}, collections.defaultdict(two)
        # The tunnel's log by protocol and app: payload and IP bytes, each [received, sent].
        self.flows, self.packets = collections.defaultdict(lambda: [[0, 0], [0, 0]]), 0
        self.on, self.name, self.sent_on, self.old_sent_on = {}, 0, collections.Counter(), []
        self.now, self.query, self.network = 1_797_500_000_000, 0, "wifi"
        self.up, self.gap, self.case, self.setups, self.mtu, self.dropped = False, False, "", 0, 1500, 0
        self.server, self.log = [], []
        self.said = ["run btest", "format 3", f"sdk {sdk}", "release test", "kernel test", "cases " + ",".join(CASES), f"update {self.UPDATED}"]
        self.said += [f"uid {who} {uid}" for who, uid in self.UIDS.items()] + ["service 10050"] + ([] if self.fault == "charges" else ["service 10060"])

    # Android and the tunnel.

    def put(self, uid, count, inside, carrier=None, proto="tcp"):
        """[count] bytes of [uid] as Android's kernel counts them, through the tunnel, which sees them as [carrier]'s, or beside it."""
        if not inside:
            self.add(self.network, uid, count)
            return
        flow = self.flows[proto, carrier or uid]
        for i in (0, 1):
            self.pending[uid][i] += count[i]
            # The way that carries data, or acknowledgements alone; the tunnel's packets have more headers where its MTU is smaller.
            data = proto == "udp" or count[i] > 0.05 * count[1 - i]
            payload = count[i] / (1 + (28 / 1200 if proto == "udp" else HEADERS[0])) if data else 0
            real = count[i] * (1 + 52 / (self.mtu - 52)) / (1 + HEADERS[0]) if data and proto == "tcp" else count[i]
            flow[0][i] += payload
            flow[1][i] += real * (1.2 if self.fault == "tunnel" and uid == self.UIDS["in"] and self.case == self.at_case else 1)
        self.sent(count[1] + (count[0] if proto == "tcp" else 0))

    def sent(self, n):
        """Sent on the VPN's interface, the engine's own listener's among it, and what its queue dropped."""
        self.sent_on[f"tun{self.name}"] += n
        self.packets += int(n / 1000)

    def add(self, network, uid, count):
        for i in (0, 1):
            self.kernel[network, uid][i] += int(count[i])

    def count(self):
        """Android counts: what the kernel counted on the VPN's network is the apps' there, and what Advanced sent on is theirs again
        beneath, shared by that. What the queue dropped of a flood the kernel counted; so the app that floods takes a share of what
        Advanced sent on for the others."""
        for uid, moved in self.pending.items():
            self.add("vpn", uid, moved)
            self.add(self.network, uid, [n * 0.995 for n in moved])
        self.pending.clear()
        if self.dropped:
            flooding = self.UIDS["reader" if self.case == "flood-around" else "in"]
            other = self.UIDS["in" if self.case == "flood-around" else "reader"]
            self.add("vpn", flooding, [0, self.dropped])
            self.add(self.network, flooding, [0, 20_000_000])
            if self.case == "flood":
                self.add(self.network, other, [0, -5_000_000])
            self.dropped = 0
        self.shown = {k: list(c) for k, c in self.kernel.items()}

    def tick(self, ms):
        # An app's reading of an interface may be a second old.
        self.old_sent_on = [(at, count) for at, count in self.old_sent_on if at > self.now - 5_000] + [(self.now, dict(self.sent_on))]
        self.now += ms
        for uid, rates, carrier in self.ALWAYS:
            self.put(uid, [r * ms / 1000 for r in rates], self.up and not self.gap and uid != self.MDNS, carrier)
        for uid, op, stream in self.on.values():
            moved, inside = [r * ms / 1000 for r in self.RATES[op]], self.up and not self.gap
            self.put(uid, moved, inside, proto="tcp" if op.startswith("stream") else "udp")
            stream["inside" if inside else "direct"] += int(max(moved))
            if op == "flood" and self.fault != "calm":
                self.dropped += 100_000 * ms
                self.sent(0 if self.fault == "unseen" else 100_000 * ms)

    # The fixture and the server.

    def line(self, name, uid, rest):
        self.log.append(f"  1797500000.100  4000  4020 I ByteFixture: run=btest case={name} pkg=p uid={uid} kind={rest}")

    def move(self, name, beside=None):
        """The part [name]; [beside], another that runs while this one's last operation does."""
        self.case = max((c for c in CASES if name == c or name.startswith(c + "-")), key=len)
        who, net, asked = MOVES[name]
        uid, inside = self.UIDS[who], net == "vpn"
        for item in asked.replace(":update", f":{self.UPDATED}").split(","):
            op, n = item.split(":")
            if op in self.RATES:
                self.on[name] = uid, op, {"inside": 0, "direct": 0, "start": self.now, "beneath": self.network, "vpn": str(inside).lower(), "asked": n, "turns": 0}
                continue
            start, size, datagrams = self.now, int(n), int(n) // 1200 if op.startswith("udp") else 60 if op == "dns" else 0
            size = datagrams * 1200 if op.startswith("udp") else size
            count = {"udp": [size + 28 * datagrams, 0], "dns": [9_000, 7_000]}.get(op[:3], [size * (1 + HEADERS[0]), size * 0.015])
            count = count[::-1] if op.endswith("-up") else count
            if self.fault == "left-out" and self.case == self.at_case and not inside:
                count = [c * 1.09 for c in count]
            self.tick(500)
            if beside:
                self.move(beside)
            self.put(uid, count, inside, self.UIDS["downloads"] if op == "download" else None, "udp" if op[:3] in ("udp", "dns") else "tcp")
            self.tick(1_000)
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
            self.add(self.network, self.UIDS["reader" if self.at_case in ("flood-other", "flood-around-flood", "narrow-other") else "in"], [200_000_000, 0])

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
        self.name = 1 - self.name
        self.said.append("up" if up else "down")
        self.tick(1_000)

    def replace(self, what):
        """Android counts at a replacement, and the tunnel's interface has another name; for a new list of apps the old rules go some
        time before the new ones come."""
        if self.fault == "forgets":
            # What it had not counted of the old tunnel by then stays with the VPN's own app, as Android 10 does it.
            for uid, moved in self.pending.items():
                self.add("vpn", uid, moved)
                self.add(self.network, self.UIDS["advanced"], moved)
            self.pending.clear()
        self.count()
        self.setups += 1
        self.name = 1 - self.name
        self.said.append(f"replaced {what}")
        if what == "list":
            for to in (("inside", "direct"), ("direct", "inside")):
                for name, (uid, op, stream) in self.on.items():
                    stream["turns"] += 1
                    self.line(name, uid, f"turn at={self.now} from={to[0]} to={to[1]}")
                self.gap = to[1] == "direct"
                self.tick(60 if self.gap else 2_000)
        else:
            self.tick(2_000)

    def tuns(self, name):
        shown = self.sent_on
        if self.sdk >= 35:
            shown = next((count for at, count in reversed(self.old_sent_on) if at <= self.now - 1_000), {})
        lines = [f"me {self.UIDS['reader']} {self.sdk}", f"at {self.now} 1", *(f"tun {n} 7 {int(c)} 1 {int(c / 1000)}" for n, c in sorted(shown.items())), "took 3"]
        (self.folder / f"tuns-{name}.txt").write_text('Broadcast completed: result=0, data="' + "\n".join(lines) + '\n"\n')

    def engine(self, name):
        lines = ["no-tunnel"]
        if self.up:
            lines = ["log", f"setups kept 0 anew {self.setups}", f"routes {'halves' if self.fault == 'halves' and self.at_case == name else 'whole'}",
                     f"mtu {self.mtu} first-hop 1500 -", "counters " + " ".join(["0"] * 9 + [str(self.packets)] + ["0"] * 79)]
            for (proto, uid), (payload, wire) in self.flows.items():
                down, up, wire_down, wire_up = (int(n) for n in (*payload, *wire))
                lines.append(f"{proto} {uid} 10.0.2.2:8798 up={up} down={down} ended wire={wire_up}/{wire_down} - flow=1 state=foreground at=1-2")
            lines.append("lookups 10080 3 wire=300/600 state=foreground")
        (self.folder / f"engine-{name}.txt").write_text("\n".join([*lines, f"end {len(lines)}"]) + "\n")

    def read(self, name, wait=0, forced=False):
        self.tick(wait)
        self.tuns(f"{name}-before")
        self.tick(1_000)
        self.engine(f"{name}-before")
        self.tick(700)
        if (forced or self.now - self.query > WAIT_MS) and not (self.fault == "stale" and name.startswith(self.at_case) and not forced):
            self.count()
        self.query = self.now
        lines = [f"me {self.UIDS['reader']} {self.sdk}", f"at {self.now} {self.now - 1_797_400_000_000}"]
        for (network, uid), (received, sent) in sorted(self.shown.items(), reverse=True):
            if network != "vpn":
                if self.fault == "call" and name == self.at_case + "-b" and uid in (self.UIDS["in"], self.UIDS["out"]):
                    received += 200_000
                lines.append(f"q {network} {uid} 2 {received} {sent} 1 1")
        (self.folder / f"api-{name}.txt").write_text('Broadcasting: Intent { x }\nBroadcast completed: result=0, data="' + "\n".join([*lines, "took 40"]) + '\n"\n')
        if forced:
            self.dump(name)
        self.tick(800)
        self.engine(f"{name}-after")
        self.tick(2_000)
        self.tuns(f"{name}-after")
        self.said.append(f"reading {name} {'refused' if self.fault == 'refused' and name == self.at_case else 'forced' if forced else 'query'} "
                         + ("snapshot" if forced else "read"))
        if self.fault in ("order-engine", "order-tuns"):
            # The tunnel read on the wrong side of Android's count, or the interfaces on the wrong side of the tunnel.
            one, two = (self.folder / f"{self.fault[6:]}-{name}-{side}.txt" for side in ("before", "after"))
            was, now = one.read_text(), two.read_text()
            one.write_text(now)
            two.write_text(was)

    def dump(self, name):
        lines = ["UID stats:", "  Pending bytes: 0", "  History since boot:"]
        for (network, uid), (received, sent) in self.shown.items():
            ident = "{type=%s, ratType=COMBINED, oemManaged=OEM_NONE, subId=-1}" % {"vpn": 17, "wifi": 1, "mobile": 0}[network]
            for bucket, part in ((1_797_494_400, (received // 3, sent // 3)), (1_797_501_600, (received - received // 3, sent - sent // 3))):
                lines += [f"  ident=[{ident}] uid={uid} set=FOREGROUND tag=0x0", "    NetworkStatsHistory: bucketDuration=7200",
                          f"      st={bucket} rb={part[0]} rp=1 tb={part[1]} tp=1 op=0"]
            lines += [f"  ident=[{ident}] uid={uid} set=FOREGROUND tag=0xffffff01", f"      st=1797494400 rb={received} rp=1 tb={sent} tp=1 op=0"]
        (self.folder / f"netstats-{name}.txt").write_text("\n".join([*lines, "end-of-dump"]) + "\n")

    def snap(self, name):
        self.read(name, 3_000, True)

    def around(self, case, readings):
        """The control's three parts, with or without a reading beside each replacement."""
        self.snap(f"{case}-a")
        self.move(f"{case}-1")
        for n, part in (("1", "gap"), ("3", "2")):
            if readings:
                # The fault: a reading that made Android count nothing, so that it saves nothing.
                self.query = self.now + 90_000 if self.fault == "forgets" else self.query
                self.read(f"{case}-r{n}", 0 if self.fault == "early" else WAIT_MS + 2_000)
                if n == "1":
                    self.move(f"{case}-mark")
            self.replace("list")
            if readings:
                self.read(f"{case}-r{int(n) + 1}")
            self.move(f"{case}-{part}")
            if part == "gap":
                self.leak(case)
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
        self.tunnel_is(True)
        self.read("inside-0")
        self.move("inside-mark")
        for case, parts in (("inside", ["inside"]), ("left-out", ["left-out"]), ("together", ["together-in", "together-out"])):
            self.snap(f"{case}-a")
            for part in parts:
                self.move(part)
            self.leak(case)
            if self.fault == "set-up" and case == "together":
                self.replace("kept")
            self.snap(f"{case}-b")
        self.around("around", False)
        self.around("replaced", True)
        self.snap("update-a")
        self.replace("list")
        self.move("update-down", beside="update-gap")
        if self.fault == "alone":
            self.log = [re.sub(r"start=(\d+) end=\d+", r"start=\1 end=\1", line) if "case=update-down" in line else line for line in self.log]
        self.said += [] if self.fault == "not-updated" else ["updated 2"]
        self.leak("update")
        self.replace("list")
        self.move("update-2")
        self.snap("update-b")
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
        for n in "123":
            self.leak(*(["moving"] if n == "3" else []))
            self.read(f"moving-{n}", fresh)
        self.snap("moving-b")
        self.halt("moving-tcp", "moving-udp")
        for case in ("download-in", "dns-in"):
            self.snap(f"{case}-a")
            self.move(case)
            self.leak(case)
            self.snap(f"{case}-b")
        self.gaps("gap-list")
        self.gaps("gap-kept")
        self.snap("flood-a")
        self.move("flood-other")
        self.move("flood")
        self.tick(4_000)
        self.halt("flood")
        self.leak("flood", "flood-other")
        self.halt("flood-other")
        self.snap("flood-b")
        self.snap("flood-around-a")
        self.replace("list")
        self.move("flood-around-flood")
        self.tick(1_000)
        self.move("flood-around-gap")
        self.tick(1_000)
        self.halt("flood-around-flood")
        self.leak("flood-around", "flood-around-flood")
        self.replace("list")
        self.snap("flood-around-b")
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
        self.tunnel_is(False)
        self.mtu = 1500 if self.fault == "wide" else 1280
        self.tunnel_is(True)
        self.snap("narrow-a")
        self.move("narrow-other")
        self.move("narrow")
        self.leak("narrow", "narrow-other")
        self.halt("narrow-other")
        self.snap("narrow-b")
        self.said += [] if self.fault == "end" else [*(["failed around"] if self.fault == "failed" else []), "ended"]
        (self.folder / "run.txt").write_text("\n".join(self.said) + "\n")
        # The fixture's lines are kept as often as they were read.
        (self.folder / "fixture.log").write_text("\n".join(self.log[:9] + self.log) + "\n")
        (self.folder / "server.jsonl").write_text("".join(json.dumps(r) + "\n" for r in self.server))
        return self


def verdict(broken="", sdk=34, skip=None):
    with tempfile.TemporaryDirectory() as folder:
        Phone(folder, broken, sdk).run()
        return check(folder, skip)


def failing(lines):
    return {line.split()[1].rstrip(":") for line in lines if line.startswith("FAIL ")}


# Each a made-up run and what the check must say of it, one job of the self-test's; an AssertionError names the fault.

def passes(sdk):
    """A run that holds everything passes, and every expectation is judged in every case of its list."""
    code, lines, rows = verdict(sdk=sdk)
    assert code == 0 and "PASSES" in lines[0], (sdk, code, lines)
    assert {line.split()[1].rstrip(":") for line in lines if line.startswith("ok ")} == set(EXPECT), lines
    text = "\n".join(lines)
    assert re.search(r"fact: late: the app left out's traffic .*: 0% at .*; 0% at .*; 100% at ", text), text
    assert re.search(r"fact: gap-list: over 6 replacements \(list\) the app was without the VPN 6 times, for 60 to 60 ms", text), text
    assert re.search(r"named and never a surplus: mDNS \(1020\)", text) and len(rows) > len(CASES), text
    # What went around is stated in part where services moved bytes meanwhile, and of what was sent nothing beside a flood.
    assert re.search(r"fact: around: of what went around the rule states [1-9]\d%", text), text
    assert re.search(r"fact: flood-around: of what went around the rule states \d+%: [1-9]\d*% of what was received, 0% of what was sent", text), text


def breaks(broken, name, case):
    """The fault fails the expectation in its case, by its name."""
    code, lines, _ = verdict(broken)
    assert code == 1 and any(line.startswith(f"FAIL {name}: {case}") for line in lines) and "nothing may be stated" in lines[0], (broken, name, case, code, lines)


def not_whole(broken, why):
    code, lines, _ = verdict(broken)
    assert code == 2 and "NOT JUDGED" in lines[0] and any(line.startswith("missing: ") and why in line for line in lines), (broken, why, code, lines)


def losses(part, of):
    """A run with something of it lost, one after the other, a part of all: an expectation never judged in one of its cases, each
    line of the fixture's log, each file lost, cut to its half, or without its last line."""
    with tempfile.TemporaryDirectory() as name:
        Phone(name).run()
        folder, kept = pathlib.Path(name), {}
        for path in folder.iterdir():
            kept[path] = path.read_text()
        log = kept[folder / "fixture.log"].splitlines()[9:]
        jobs = [("skip", expected, case) for expected, cases in EXPECT.items() for case in cases]
        jobs += [("file", folder / "fixture.log", "\n".join(log[:i] + log[i + 1:]) + "\n") for i in range(len(log))]
        for i, (path, text) in enumerate(sorted(kept.items())):
            every = text.splitlines()
            # In the reader's answer the last line is a quotation mark alone: its last two.
            faults = [None, "\n".join(every[:len(every) // 2]) + "\n", "\n".join(every[:-2 if path.name.startswith(("api-", "tuns-")) else -1]) + "\n"]
            jobs += [("file", path, text) for text in (faults if path.name in ("run.txt", "fixture.log", "server.jsonl") else [faults[i % 3]])]
        for kind, what, how in jobs[part::of]:
            if kind == "skip":
                code, lines, _ = check(folder, (what, how))
                assert code == 2 and any(line.startswith(f"missing: {how}: {what} was never judged") for line in lines), (what, how, code, lines)
                continue
            what.unlink()
            if how is not None:
                what.write_text(how)
            code, lines, _ = check(folder)
            assert code == 2, (what.name, how and len(how), code, lines)
            what.write_text(kept[what])
        assert check(folder)[0] == 0


def alone():
    """The rule on its own, and the check's own error."""
    with tempfile.TemporaryDirectory() as name:
        folder, broken = pathlib.Path(name), pathlib.Path(name) / "api-late-3.txt"
        assert check(folder)[0] == 2
        Phone(name).run()
        run, uid = Run(name), Phone.UIDS["in"]
        assert run.since("moving-a") == "moving-a" and run.since("moving-2") == "moving-1" and run.since("late-2") != "late-2"
        for call in (lambda: run.since("start-1"), lambda: run.surplus("restart-slow-1", "restart-slow-3", uid)):
            try:
                call()
            except NotWhole:
                continue
            raise AssertionError("a window began at a reading that nothing shows to be fresh, or across a restart")
        assert run.begin(["start-1", "start-2"]) == "start-2"
        assert run.surplus("inside-a", "inside-b", 1020).low == [0, 0] and run.own(10050) and run.own(1_001_020) and not run.own(10201)
        broken.write_text(broken.read_text().replace("q wifi 1", "q wifi x", 1))
        code, lines, _ = check(folder)
        assert code == 2 and "the check itself failed" in lines[0] and "ValueError" in "\n".join(lines), lines
    zero = [0, 0]
    assert stated(Said([LEAST - 1, 0], zero, zero, zero, zero)) == 0 and stated(Said([LEAST - 1, 1], zero, zero, zero, zero)) == LEAST
    assert stated(Said([99_999, 0], zero, zero, zero, [9_000_000, 1_000_000])) == 0 and stated(Said([100_000, 0], zero, zero, zero, [9_000_000, 1_000_000])) == 100_000

    # What Android can have counted of a record, at the most and the least. One large piece cut at 1,500 bytes, and the same as the
    # tunnel sees it cut at 1,280, over IPv4; datagrams of 100 bytes handed over in one piece of 6,000; a download's
    # acknowledgements, which are as they are; and a lookup.
    piece = lambda n, headers: n + headers * -(-n // (1500 - headers))
    n = 144_800
    line = f"tcp 10201 1.2.3.4:443 up={n} down=0 ended wire={n + 52 * -(-n // 1228)}/0 - flow=1"
    uid, wire, most, least = counted(line)
    assert uid == 10201 and least <= piece(n, 52) + 1 <= most + 1 and wire == [0, n + 52 * 118] and most == wire[1]
    uid, wire, most, least = counted("udp - 2001:db8::1:443 up=6000 down=0 continues wire=8880/0 - flow=2")
    assert uid == NO_APP and least <= piece(6000 + 48 - 72, 72) <= most and wire == [0, 8880]
    for size in range(1474, 9000):  # Every size of a piece above one packet: the most holds what Android counts.
        assert piece(size + 28 - 52, 52) <= size * DATAGRAM[0] and piece(size + 48 - 72, 72) <= size * DATAGRAM[1], size
    assert counted("tcp 5 1.2.3.4:443 up=0 down=1448000 ended wire=26000/1500000 - flow=3")[3] == 26_000 + 1_500_000
    assert counted("lookups - 2 wire=200/500 state=x")[3] == 104
    for text in ("tcp 5 1.2.3.4:443 up=0 down=1", "sum 5 wire=1/2"):
        try:
            counted(text)
        except NotWhole:
            continue
        raise AssertionError(f"a record with no count was read: {text}")

    # What the fixtures are asked for is what run.sh runs: each part of a case has its case.
    assert all(any(part == c or part.startswith(c + "-") for c in CASES) for part in MOVES), MOVES

    # The workflow's versions: every one or one by hand, those a pushed commit names, none where it names none; an unknown one is refused.
    root = pathlib.Path(__file__).resolve().parents[2]
    table = (root / "lab/byte-count/emulator-images.tsv").read_text(encoding="utf-8")
    said = "A fix\n\nBytes-spike-versions: 14, 12\n"
    assert [r["android"] for r in json.loads(matrix("all", said, table))] == ["12", "13", "14", "15", "16"]
    assert json.loads(matrix("", "A fix\n", table)) == []
    assert json.loads(matrix("", said, table)) == [{"android": "12", "api": "31", "run": "run"}, {"android": "14", "api": "34", "run": "run"}]
    assert json.loads(matrix("15", said, table)) == [{"android": "15", "api": "35", "run": "run"}]
    for asked, message in (("17", ""), ("11", ""), ("", said.replace("12", "12; x"))):
        try:
            matrix(asked, message, table)
        except ValueError:
            continue
        raise AssertionError(f"the matrix took {asked!r} {message!r}")

    # Android's own dumps, from the platform gaps' published runs: each version's name for the VPN's network is read, and every
    # byte of its entries that bear no tag.
    for api_level in (31, 34, 35, 36):
        folder = sorted((root / "docs/platform-gaps/runs").glob(f"*-lockdown-api{api_level}"))[-1]
        text = (folder / "boot-1/netstats-p1-after.txt").read_text(encoding="utf-8")
        found = netstats(text)
        assert {n for n, _ in found} >= {"vpn", "mobile"} and "other" not in {n for n, _ in found}, (api_level, {n for n, _ in found})
        untagged = re.sub(r"ident=\[[^\n]*tag=0x0*[1-9a-f][^\n]*\n(?:(?!.*ident=\[).*\n)*", "", text)
        assert sum(c[0] for c in found.values()) == sum(int(n) for n in re.findall(r"\brb=(\d+)", untagged)) > 0, api_level


def self_test():
    jobs = [(alone, ()), *((passes, (sdk,)) for sdk in (31, 34, 36)), *((losses, (part, 6)) for part in range(6))]
    # Each expectation broken in each case it is judged in fails by its own name.
    for fault, name, cases in (("left-out", "left-out", EXPECT["left-out"]), ("call", "call", EXPECT["call"]), ("tunnel", "tunnel", EXPECT["tunnel"]),
                               *(("leak", name, EXPECT[name]) for name in ("inside", "moving", "late", "restart", "named", "around", "gap"))):
        jobs += [(breaks, (f"{fault}:{case}", name, case)) for case in cases]
    # A count on the wrong side of the one it must hold; a service that charges other apps and is not known as one; a flood
    # whose dropped packets the interfaces' count does not hold; a reading that holds less than it should; a control whose bytes
    # Android does not show; and a replacement at which it forgets whose the bytes were.
    jobs += [(breaks, found) for found in (("order-engine", "others", "inside"), ("order-tuns", "interface", "moving"), ("charges", "others", "inside"), ("unseen", "moving", "flood"),
                                           ("unseen", "interface", "flood"), ("unseen", "interface", "flood-around"), ("stale:late-3", "fresh", "late-in"),
                                           ("short:around", "around", "around"), ("short:replaced", "replaced", "replaced"), ("forgets", "replaced", "replaced"))]
    # A run that is not whole is not judged, and says why.
    jobs += [(not_whole, found) for found in (
        ("early", "replaced: not measured: the reading replaced-r1 did not wait for Android's 15 seconds"), ("end", "the run did not reach its end"),
        ("refused:inside-b", "inside: not measured: Android was not made to count for the snapshot inside-b"),
        ("nothing-late", "late: not measured: Android counted"), ("failed", "around: run.sh says that it failed"),
        ("stale:start-", "start: not measured: Android's count did not change"), ("few:gap-list", "gap-list: not measured: the tunnel was not replaced 6 times"),
        ("same-network", "switch: not measured: the network beneath did not change"), ("wide", "narrow: not measured: the tunnel's MTU is 1500"),
        ("halves:mobile-b-after", "engine-mobile-b-after.txt: the tunnel's routes were in halves"),
        ("set-up", "together: not measured: the tunnel was set up again between together-a and together-b"),
        ("not-updated", "update: not measured: Android did not say that the app was updated"), ("alone", "update: not measured: the bytes that went around did not do so while Android fetched the update"))]
    code, lines, _ = verdict(sdk=30)
    assert code == 2 and "before Android 12" in lines[0], lines
    with concurrent.futures.ProcessPoolExecutor(6, multiprocessing.get_context("fork")) as pool:
        found = [(of, done.exception()) for of, done in [((work.__name__, *of), pool.submit(work, *of)) for work, of in jobs]]
    if wrong := [(of, str(error)[:1500]) for of, error in found if error]:
        raise AssertionError("\n".join(f"{' '.join(map(str, of))}: {error}" for of, error in wrong))
    print(f"== lab/byte-count/check.py's self-test passed ({len(jobs)} made-up runs and more)")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("folder", nargs="?")
    parser.add_argument("--cases", action="store_true")
    parser.add_argument("--moves", action="store_true")
    parser.add_argument("--matrix")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return 0
    if args.cases:
        print("\n".join(CASES))
        return 0
    if args.moves:
        for name, move in MOVES.items():
            print(name, *move)
        return 0
    if args.matrix is not None:
        table = pathlib.Path(__file__).resolve().parent / "emulator-images.tsv"
        print(matrix(args.matrix, sys.stdin.read(), table.read_text(encoding="utf-8")))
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
