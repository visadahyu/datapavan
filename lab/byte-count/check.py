#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Checks a run of BH4's spike (lab/byte-count/run.sh): whether Android's own count of an app's bytes, inside and outside
the VPN, lets the product say that traffic went around its tunnel (DESIGN §13.3, BH4).

    lab/byte-count/check.py DIR                the run's files read, its summary printed and kept (summary.txt, bytes.tsv)
    lab/byte-count/check.py --cases KIND       the cases of an emulator or of the lab's phone, in order, one per line
    lab/byte-count/check.py --matrix ASKED     the workflow's versions, from the table of images: ASKED is one version or "all";
                                               empty, those of a line "Bytes-spike-versions: 10 12" in the commit message on
                                               stdin, or all
    lab/byte-count/check.py --own-netstats UIDS   a filter for the lab's phone: of `dumpsys netstats --uid --tag` on stdin,
                                               the entries of these UIDs ("A/B/C") alone, with no identifier of a network
    lab/byte-count/check.py --self-test        made-up runs in each version's form: one passes, and each expectation
                                               below, broken once, fails by its own name

Three counts of the same traffic, as differences of two snapshots: Android's by the shell (`dumpsys netstats`), split into
the VPN's network and the networks beneath ("outside"); Android's by the call an app may make (`querySummary` for Wi-Fi and
mobile data), which has only the outside; and the tunnel's own (the connection log's IP bytes). The server's own count of the
payload is the truth, with the headers that the known sizes need (40 bytes per 1460 of TCP, 28 per datagram).

What Android does with an inside app's bytes is read from the case `inside`: "apart", kept on the VPN's network alone, or
"repeated", kept there and again beneath. The surplus of an app is then what the product could state: its outside count where
they are kept apart; where they are repeated, its outside count less what the tunnel itself counted for it. Each direction
is judged on its own, so that one cannot hide the other.

Judged, each by its name; a version passes only if all hold:

    kind       an inside app's bytes are either kept apart or repeated whole, not in part
    left-out   an app left out of the tunnel: its outside count within 5 % of the server's, each way
    inside     an app inside: no surplus above 1 % of its session or 64 KB, whichever is larger
    around     the control: of 2 MB that did go around, while the tunnel was replaced twice with no reading, at least the floor
               shows, and no more than they were. The floor is what the two rules above allow together: the app left out may be
               5 % off, and the app inside 1 % of its session or 64 KB (90 % of the 2 MB beside 8 MB inside)
    replaced   the same with a reading before each replacement, 16 s after the last query, and one after it: by the product's
               windows, which end and start at a replacement, the 2 MB show to within 5 %, no window inside has a surplus,
               and over the whole session at least the floor of `around` shows
    call       the call an app may make gives what the shell's dump holds outside the VPN
    tunnel     where the bytes are repeated: the tunnel's own count of the app is within 5 % of Android's on the VPN's network
    fresh      a reading 16 s after the last query holds the traffic before it, to within 5 %
    restart    readings before the tunnel's end and after its start, each 16 s after the last query: no surplus inside
    named      what Android fetched for an inside app: no surplus once what the tunnel carried for Android's own services, and
               Android does not count as theirs, is named (an app may not read another app's tags: run 50966200597)

Exit: 0 passes, 1 fails, 2 the run is not whole, so that the version is not judged.
"""
import argparse
import collections
import json
import pathlib
import re
import sys
import tempfile

EMULATOR = ["plain", "inside", "left-out", "together", "around", "replaced", "late", "restart-slow", "restart-quick", "download-in",
            "download-out", "dns-in", "dns-out", "tag-own", "mobile", "switch", "edge"]
# On the lab's phone nothing changes a setting: no network is switched and no clock is set.
PHONE = [c for c in EMULATOR if c not in ("mobile", "switch", "edge")]
JUDGED = ["kind", "left-out", "inside", "around", "replaced", "call", "tunnel", "fresh", "restart", "named"]
# Cases whose facts are told and never judged: a run without one of them is still whole.
TOLD_ONLY = {"restart-quick", "download-out", "dns-out", "tag-own", "switch", "edge"}

SHARE = 0.05
FLOOR = 64 * 1024
WAIT_MS = 15_000
# Android 11's and 12's images refuse the shell the forced poll (NETWORK_STACK; the gaps lab, 2026-12-17). Run 50966200597
# threw the refusal away and kept no word of any poll, so its snapshots there are of whenever Android last counted.
REFUSES_POLL = (30, 31)
TAGS = {0xFFFFFF01: "downloads", 0xFFFFFF02: "media", 0xFFFFFF03: "backup", 0xFFFFFF04: "restore", 0xFFFFFF05: "app installs",
        0xFFFFFF41: "time", 0xFFFFFF42: "DHCP server", 0xFFFFFF81: "network probe", 0xFFFFFF82: "DNS", 0xFFFFFF83: "DNS over TLS"}
NO_APP = -1
SYSTEM = {NO_APP: "no app that Android named", 0: "root (0)", 1000: "system (1000)", 1051: "DNS resolver (1051)", 1073: "network stack (1073)"}


class NotWhole(Exception):
    """The run does not hold what a case needs."""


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


Api = collections.namedtuple("Api", "at elapsed totals counts tags vpn")


def api(text):
    """The reader's answer (ByteReader.java): counts {(window, uid): [received, sent]}, Wi-Fi and mobile data together."""
    counts, tags, errors = {}, "not-asked", []
    at = elapsed = 0
    totals, vpn, whole = [0, 0, 0, 0], "not-asked", False
    for line in text.replace('data="', "\n").splitlines():
        words = line.strip().split()
        if not words:
            continue
        if words[0] == "at" and len(words) == 3:
            at, elapsed = int(words[1]), int(words[2])
        elif words[0] == "totals":
            totals = [int(w) for w in words[1:5]]
        elif words[0] == "q" and len(words) == 9:
            count = counts.setdefault((int(words[1]), int(words[3])), [0, 0])
            count[0] += int(words[5])
            count[1] += int(words[6])
        elif words[0] == "vpn":
            vpn = words[1].rstrip('"')
        elif words[0] == "tags":
            tags = words[1]
        elif words[0] == "error" and words[1].endswith("-tag"):
            # Another app's tags are closed to an app: an answer, and no fault of the counts beside it.
            tags = "refused-" + words[2]
        elif words[0] == "error":
            errors.append(" ".join(words[1:]))
        elif words[0] == "took":
            whole = True
    if not whole or not at:
        raise NotWhole("a reading of the reader's is cut")
    if errors:
        raise NotWhole(f"the reader's call failed: {errors[0]}")
    return Api(at, elapsed, totals, counts, tags, vpn)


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


class Run:
    def __init__(self, folder):
        self.folder = pathlib.Path(folder)
        self.info, self.uids, self.polls, self.edge = {}, {}, {}, None
        for line in self.read("run.txt").splitlines():
            words = line.split()
            if words[:1] == ["uid"] and len(words) == 3:
                self.uids[words[1]] = int(words[2])
            elif words[:1] == ["poll"] and len(words) == 3:
                self.polls[words[1]] = words[2]
            elif words[:1] == ["edge"] and len(words) == 4:
                self.edge = int(words[1])
            elif len(words) >= 1:
                self.info[words[0]] = " ".join(words[1:])
        self.cases = self.info.get("cases", "").split(",")
        self.ops, self.done = collections.defaultdict(list), set()
        seen = set()
        for line in self.read("fixture.log").splitlines():
            m = re.search(r"\brun=(\S+) case=(\S+) pkg=\S+ uid=(\d+) kind=(\w+)(.*)$", line)
            if not m or m[1] != self.info.get("run") or line in seen:
                continue
            seen.add(line)
            if m[4] == "op":
                self.ops[m[2]].append(dict(w.split("=", 1) for w in m[5].split()) | {"uid": int(m[3])})
            elif m[4] == "done":
                self.done.add(m[2])
        self.server = collections.defaultdict(lambda: collections.defaultdict(lambda: [0, 0]))
        for line in self.read("server.jsonl").splitlines():
            r = json.loads(line)
            count = self.server[r["case"]][r["op"]]
            count[0] += r["payload"]
            count[1] += r["datagrams"]
        self.kept = {}

    def read(self, name):
        path = self.folder / name
        if not path.is_file():
            raise NotWhole(f"{name} is missing")
        return path.read_text(encoding="utf-8", errors="replace")

    def load(self, kind, name):
        if kind != "engine" and (self.folder / f"netstats-{name}.txt").is_file():
            self.polled(name)
        if (kind, name) not in self.kept:
            self.kept[kind, name] = {"netstats": netstats, "api": api, "engine": engine}[kind](self.read(f"{kind}-{name}.txt"))
        return self.kept[kind, name]

    def polled(self, name):
        """A snapshot holds what Android had counted when it was taken: only one that made Android count is judged."""
        if self.polls.get(name, "refused") == "refused" and (self.polls or int(self.info.get("sdk", 0)) in REFUSES_POLL):
            raise NotWhole(f"Android was not made to count for the snapshot {name}")

    def settled(self, b, uid, moved):
        """Whether the snapshot [b] held all of what the app [uid] had [moved]: with no operation of its own since, its count
        may not have grown in a later snapshot, up to the last before its next one."""
        at, starts = self.load("api", b).at, [int(op["start"]) for ops in self.ops.values() for op in ops if op["uid"] == uid]
        until = min([s for s in starts if s > at], default=float("inf"))
        later = [n for n in (p.name[len("netstats-"):-len(".txt")] for p in self.folder.glob("netstats-*.txt"))
                 if at < self.load("api", n).at < until]
        for where in ("vpn", "outside") if later else ():
            grew = self.shell(b, max(later, key=lambda n: self.load("api", n).at), uid, where)
            if sum(grew) > bound(moved):
                raise NotWhole(f"the snapshot {b} was taken before Android had counted the case: {ways(grew)} came after it")

    # The differences of two snapshots, each [received, sent].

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

    def tunnel(self, a, b, uid):
        one, two = self.load("engine", a), self.load("engine", b)
        if one is None or two is None:
            raise NotWhole(f"no count of the tunnel's between {a} and {b}")
        was, now = one.get(uid, [0, 0]), two.get(uid, [0, 0])
        return grown([now[0] - was[0], now[1] - was[1]], f"the tunnel's count of {uid} between {a} and {b}")

    def moved(self, case, net):
        """The case's operations as the fixture logged them, whole, on the network they were to have; its payload."""
        if case not in self.done:
            raise NotWhole(f"the fixture did not end the case {case}")
        for op in self.ops[case]:
            if op["result"] != "ok":
                raise NotWhole(f"{case}: {op['op']} failed ({op.get('error', '-')})")
            if op["vpn"] != net:
                raise NotWhole(f"{case}: {op['op']} ran with vpn={op['vpn']}, not {net}")
        payload = 0
        for name in {op["op"] for op in self.ops[case]} - {"dns"}:
            fixture = sum(int(op["moved"]) for op in self.ops[case] if op["op"] == name)
            server = self.server[case][name][0]
            payload += server
            # TCP moves every byte; a datagram may be lost on the way, which is not Android's count's fault, if few are.
            if abs(fixture - server) > (0.02 * server if name.startswith("udp") else 0):
                raise NotWhole(f"{case}: {name}: the fixture says {fixture} bytes and the server {server}")
        return payload

    def truth(self, case):
        """The server's own count of the case in IP bytes, as the app [received, sent] it, without TCP's acknowledgements."""
        ways = self.server[case]
        tcp = 1 + 40 / 1460
        received = (ways["tcp-down"][0] + ways["download"][0]) * tcp + ways["udp-down"][0] + 28 * ways["udp-down"][1]
        sent = ways["tcp-up"][0] * tcp + ways["udp-up"][0] + 28 * ways["udp-up"][1]
        return [received, sent]


def grown(delta, what):
    if min(delta) < 0:
        raise NotWhole(f"{what} went down ({delta[0]}, {delta[1]})")
    return delta


# --- The rules --------------------------------------------------------------------------------------------------------

def bound(payload):
    return max(payload // 100, FLOOR)


def surplus(outside, tunnel, kind):
    """What the product could state as gone around the tunnel, each way on its own: never less than nothing."""
    less = [0, 0] if kind == "apart" else tunnel
    return sum(max(0, outside[i] - less[i]) for i in (0, 1))


def least(truth, payload):
    """The least of a known surplus of [truth] bytes that must show in a session of [payload]: the design lets the count of
    an app outside be 5 % off, and that of an app inside 1 % of its session or 64 KB; a surplus is made of both."""
    return truth * (1 - SHARE) - bound(payload)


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


class Verdict:
    def __init__(self):
        self.judged = collections.defaultdict(list)
        self.facts, self.missing, self.rows = [], [], []
        self.short = False  # Whether `around` fell short of its floor, and did not state too much.

    def judge(self, name, ok, detail):
        self.judged[name].append((ok, detail))

    def fact(self, text):
        self.facts.append(text)


def look(run):
    v = Verdict()
    uid_in, uid_out, uid_own = run.uids["in"], run.uids["out"], run.uids["advanced"]
    names = SYSTEM | {uid_in: "the inside app", uid_out: "the app left out", uid_own: "Advanced"}
    if "downloads" in run.uids:
        names.setdefault(run.uids["downloads"], "Android's download provider")
    if "gms" in run.uids:
        names.setdefault(run.uids["gms"], "Google Play services")

    def attempt(case, work):
        """A case's part, or the reason why the run does not hold it."""
        if case not in run.cases:
            if case in (EMULATOR if run.info.get("kind") == "emulator" else PHONE) and case not in TOLD_ONLY:
                v.missing.append(f"{case}: not in this run")
            return
        try:
            work()
        except NotWhole as e:
            (v.facts if case in TOLD_ONLY else v.missing).append(f"{case}: not measured: {e}")

    def table(case, a, b, uid):
        row = [case, names[uid], run.shell(a, b, uid, "vpn"), run.shell(a, b, uid, "outside"), run.call(a, b, uid)]
        try:
            row.append(run.tunnel(a, b, uid))
        except NotWhole:
            row.append(["-", "-"])
        v.rows.append(row)
        ours, theirs = row[4], row[3]
        apart = max(abs(ours[i] - theirs[i]) for i in (0, 1))
        v.judge("call", apart <= max(SHARE / 5 * sum(theirs), FLOOR),
                f"{case}: {names[uid]}: the call says {ways(ours)}; the shell's dump, outside the VPN, {ways(theirs)}")

    # Which kind of version this is: from the inside app alone.
    kind, share = None, 0.0
    try:
        run.settled("inside-b", uid_in, run.moved("inside", "true"))
        beneath, inside = (run.shell("inside-a", "inside-b", uid_in, w) for w in ("outside", "vpn"))
        if sum(inside) == 0:
            raise NotWhole("Android counted nothing of the inside app on the VPN's network")
        share = sum(beneath) / sum(inside)
        # A few per cent outside are no repetition: they are judged as a surplus (`inside`), under the rule of "apart".
        kind = "repeated" if share >= 0.9 else "apart" if share <= SHARE else "in part"
        v.judge("kind", kind != "in part", f"an inside app's bytes: {ways(inside)} on the VPN's network, {ways(beneath)} outside it "
                f"({share:.1%}): " + {"repeated": "repeated beneath", "apart": "kept apart", "in part": "repeated in part"}[kind])
    except NotWhole as e:
        v.missing.append(f"inside: not measured: {e}")
    rule = "apart" if kind == "apart" else "repeated"

    def over_the_tunnel(outside, tunnel):
        """The surplus by this version's rule; none can be told where the case `inside` did not say which rule it is."""
        if kind is None:
            raise NotWhole("the case inside did not tell how this version counts, so no rule gives a surplus")
        return surplus(outside, tunnel, rule)

    def left_out(case, a, b, what=None):
        what = what or case
        def work():
            run.moved(what, "false")
            uid = uid_in if case == "plain" else uid_out
            count, truth = run.call(a, b, uid), run.truth(what)
            run.settled(b, uid, sum(truth))
            table(case, a, b, uid)
            payload = [sum(run.server[what][op][0] for op in ops) for ops in (("tcp-down", "udp-down"), ("tcp-up", "udp-up"))]
            v.judge("left-out", abs(off(count, truth)) <= SHARE,
                    f"{case}: Android counted {ways(count)} for {ways(truth)} by the server's count with headers "
                    f"({off(count, truth):+.2%}; {off(count, payload):+.2%} against the payload alone)")
        return work

    def inside(case, a, b, what=None):
        what = what or case
        def work():
            payload = run.moved(what, "true")
            run.settled(b, uid_in, payload)
            table(case, a, b, uid_in)
            count, own = run.call(a, b, uid_in), run.tunnel(a, b, uid_in)
            over = over_the_tunnel(count, own)
            v.judge("inside", over <= bound(payload), f"{case}: a surplus of {kb(over)} over a session of {kb(payload)} "
                    f"(at most {kb(bound(payload))}): outside {ways(count)}; the tunnel's own count {ways(own)}")
            if rule == "repeated":
                short = [max(0, own[i] - count[i]) for i in (0, 1)]
                v.fact(f"{case}: outside, Android counts {ways(short)} less for the app than the tunnel did ({short[0] / own[0]:.1%}, "
                       f"{short[1] / own[1]:.1%}): as much going around would not show. It left {ways(run.call(a, b, uid_own))} on Advanced")
        return work

    attempt("plain", left_out("plain", "plain-a", "plain-b"))
    attempt("inside", inside("inside", "inside-a", "inside-b"))
    attempt("left-out", left_out("left-out", "left-out-a", "left-out-b"))
    attempt("together", inside("together", "together-a", "together-b", "together-in"))
    attempt("together", left_out("together", "together-a", "together-b", "together-out"))
    attempt("mobile", inside("mobile", "mobile-a", "mobile-b", "mobile-in"))
    attempt("mobile", left_out("mobile", "mobile-a", "mobile-b", "mobile-out"))

    def the_tunnel():
        if kind in (None, "apart"):
            return
        own, androids = run.tunnel("inside-a", "inside-b", uid_in), run.shell("inside-a", "inside-b", uid_in, "vpn")
        v.judge("tunnel", abs(off(own, androids)) <= SHARE, f"the tunnel counted {ways(own)} and Android, on the VPN's network, "
                f"{ways(androids)} ({off(own, androids):+.2%})")

    attempt("inside", the_tunnel)

    def advanced():
        a, b = "inside-a", "inside-b"
        table("inside", a, b, uid_own)
        v.fact(f"Advanced's own UID over the inside app's session: {ways(run.shell(a, b, uid_own, 'vpn'))} on the VPN's network, "
               f"{ways(run.shell(a, b, uid_own, 'outside'))} outside it")
        one, two = run.load("api", a), run.load("api", b)
        v.fact(f"the same call asked for the VPN's network: {two.vpn}; asked for another app's traffic by tag: {two.tags}")
        nobody = run.tunnel(a, b, NO_APP)
        if sum(nobody):
            v.fact(f"over the same session the tunnel carried {ways(nobody)} that Android named no app for")
        live = [two.totals[i] - one.totals[i] for i in (0, 1)]
        all_uids = [sum(two.counts[k][i] - one.counts.get(k, [0, 0])[i] for k in two.counts if k[0] == 0) for i in (0, 1)]
        v.fact(f"over the same session TrafficStats' live totals grew by {ways(live)}, and the call's sum over the UIDs read by {ways(all_uids)}")

    attempt("inside", advanced)

    def around():
        payload = run.moved("around-1", "true") + run.moved("around-2", "true") + run.moved("around-gap", "false")
        run.settled("around-b", uid_in, payload)
        table("around", "around-a", "around-b", uid_in)
        over = over_the_tunnel(run.call("around-a", "around-b", uid_in), run.tunnel("around-a", "around-b", uid_in))
        truth = sum(run.truth("around-gap"))
        v.short = over < least(truth, payload)
        v.judge("around", least(truth, payload) <= over <= truth * (1 + SHARE) + FLOOR,
                f"{kb(truth)} went around while the tunnel was replaced with no reading: {over / truth:.0%} of it shows, {kb(over)} "
                f"(at least {least(truth, payload) / truth:.0%})")
        v.fact(f"around: Android left {ways(run.call('around-a', 'around-b', uid_own))} on Advanced's own count, over a tunnel set up "
               "again twice")

    attempt("around", around)

    def replaced():
        payload = run.moved("replaced-1", "true") + run.moved("replaced-2", "true") + run.moved("replaced-gap", "false")
        a, b, truth = "replaced-a", "replaced-b", sum(run.truth("replaced-gap"))
        run.settled(b, uid_in, payload)
        table("replaced", a, b, uid_in)
        for before, reading in ((a, "replaced-r1"), ("replaced-r2", "replaced-r3")):
            if run.load("api", reading).elapsed - run.load("api", before).elapsed <= WAIT_MS:
                raise NotWhole(f"the reading {reading} did not wait for Android's 15 seconds")

        def between(one, two):
            return over_the_tunnel(run.call(one, two, uid_in), run.tunnel(one, two, uid_in))

        shown = between("replaced-r2", "replaced-r3")
        v.judge("replaced", abs(shown / truth - 1) <= SHARE, f"{kb(truth)} went around between two replacements, a reading before "
                f"each: the window between shows {kb(shown)} ({shown / truth:.1%})")
        for one, two, what in ((a, "replaced-r1", "replaced-1"), ("replaced-r4", b, "replaced-2")):
            moved = run.moved(what, "true")
            false = between(one, two)
            v.judge("replaced", false <= bound(moved), f"the window inside, {one[9:]} to {two[9:]}: a surplus of {kb(false)} over "
                    f"{kb(moved)} (at most {kb(bound(moved))})")
        whole = between(a, b)
        v.judge("replaced", least(truth, payload) <= whole <= truth * (1 + SHARE) + FLOOR, f"over the whole session {whole / truth:.0%} "
                f"shows, {kb(whole)} (at least {least(truth, payload) / truth:.0%}), beside `around`, the same with no reading")
        v.fact(f"replaced: Android left {ways(run.call(a, b, uid_own))} on Advanced's own count")

    attempt("replaced", replaced)

    def late():
        for case, net in (("late-in", "true"), ("late-out", "false")):
            run.moved(case, net)
        for case, uid in (("late-in", uid_in), ("late-out", uid_out)):
            whole = sum(run.call("late-0", "late-end", uid))
            if whole < 100_000:
                v.fact(f"late: {names[uid]} has nothing outside the VPN to be late with")
                continue
            ended = max(int(op["end"]) for op in run.ops[case])
            said, before = [], run.load("api", "late-0").elapsed
            for n in ("late-1", "late-2", "late-3"):
                r = run.load("api", n)
                part = sum(run.call("late-0", n, uid)) / whole
                said.append(f"{part:.0%} at {(r.at - ended) / 1000:.1f} s ({(r.elapsed - before) / 1000:.1f} s after the last query)")
                if n == "late-3":
                    if r.elapsed - before <= WAIT_MS:
                        raise NotWhole("the last reading did not wait for Android's 15 seconds")
                    v.judge("fresh", abs(1 - part) <= SHARE, f"{names[uid]}: a reading 16 s after the last query holds {part:.1%} of the traffic")
                before = r.elapsed
            v.fact(f"late: {names[uid]}'s traffic in the call's count after it ended: " + "; ".join(said))

    attempt("late", late)

    def window(case, a, b, what, judged):
        payload = run.moved(what, "true")
        # The tunnel's own count of the same window was taken as each reading's neighbour (run.sh, restart_case).
        own = run.tunnel(a, b, uid_in)
        over = over_the_tunnel(run.call(a, b, uid_in), own)
        text = f"{case}: between readings {a[-1]} and {b[-1]}, a surplus of {kb(over)} over {kb(payload)} inside (at most {kb(bound(payload))})"
        if judged:
            v.judge("restart", over <= bound(payload), text)
        else:
            v.fact(text + ("" if over <= bound(payload) else ": ABOVE THE BOUND"))

    def restart(case, judged):
        def work():
            run.moved(f"{case}-gap", "false")
            window(case, f"{case}-0", f"{case}-1", f"{case}-1", judged)
            window(case, f"{case}-2", f"{case}-3", f"{case}-2", judged)
            one, two, three = (run.load("api", f"{case}-{n}") for n in "123")
            gap = run.call(f"{case}-1", f"{case}-2", uid_in)
            spanned = over_the_tunnel(run.call(f"{case}-0", f"{case}-3", uid_in), run.tunnel(f"{case}-0", f"{case}-3", uid_in))
            v.fact(f"{case}: the start's reading came {(two.elapsed - one.elapsed) / 1000:.1f} s after the last query"
                   + ("" if judged or two.elapsed - one.elapsed < WAIT_MS else " (not within Android's 15 seconds, as this case means to)")
                   + f" and held {ways(gap)} of the {ways(run.truth(f'{case}-gap'))} moved with no tunnel; two readings that span "
                   f"the restart would state {kb(spanned)}")
            try:
                end, seen = (sum(run.call(f"{case}-0", f"{case}-{n}", uid_in)) for n in ("end", "3"))
                v.fact(f"{case}: the last reading held {seen / end:.1%} of what Android had counted at the end" if end else
                       f"{case}: Android counted nothing outside")
            except NotWhole as e:
                v.fact(f"{case}: not told what the last reading missed: {e}")
            if judged and (two.elapsed - one.elapsed <= WAIT_MS or three.elapsed - two.elapsed <= WAIT_MS):
                raise NotWhole("a reading did not wait for Android's 15 seconds")
        return work

    attempt("restart-slow", restart("restart-slow", True))
    attempt("restart-quick", restart("restart-quick", False))

    def holders(case, a, b):
        """Which UIDs' counts grew with the case, on which network, by the shell; on a phone, the project's own and the
        download provider's alone."""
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

    def for_the_app(case, judged):
        def work():
            a, b = f"{case}-a", f"{case}-b"
            uid = uid_in if case.endswith("-in") else uid_out
            payload = run.moved(case, "true" if uid == uid_in else "false")
            run.settled(b, uid, payload)
            table(case, a, b, uid)
            v.fact(f"{case}: whose count grew: " + ("; ".join(holders(case, a, b)) or "nobody's"))
            own = {names.get(u, f"UID {u}"): run.tunnel(a, b, u) for u in {uid, run.uids.get("downloads", uid), 1051, uid_own, NO_APP}}
            v.fact(f"{case}: the tunnel's own count: " + "; ".join(f"{n} {ways(c)}" for n, c in own.items() if sum(c) >= 1_000))
            if not judged:
                return
            count, own = run.call(a, b, uid), run.tunnel(a, b, uid)
            # What the tunnel carried under a UID of Android's services, and Android does not count as theirs: it gave it to
            # the app they worked for. Only where the bytes are repeated beneath can it look like a surplus of the app's.
            pool = [0, 0]
            for service in {run.uids.get("downloads"), 1051} - {None}:
                carried, theirs = run.tunnel(a, b, service), run.call(a, b, service)
                pool = [pool[i] + max(0, carried[i] - theirs[i]) for i in (0, 1)]
            before = over_the_tunnel(count, own)
            after = over_the_tunnel(count, [own[i] + pool[i] for i in (0, 1)])
            v.judge("named", after <= bound(payload), f"{case}: a surplus of {kb(before)}; the tunnel carried {ways(pool)} for "
                    f"Android's own services that Android does not count as theirs: {kb(after)} left (at most {kb(bound(payload))})")
        return work

    attempt("download-in", for_the_app("download-in", True))
    attempt("dns-in", for_the_app("dns-in", True))
    attempt("download-out", for_the_app("download-out", False))
    attempt("dns-out", for_the_app("dns-out", False))

    def tag_own():
        a, b = "tag-own-a", "tag-own-b"
        run.moved("tag-own", "false")
        table("tag-own", a, b, uid_out)
        whole, tagged = sum(run.shell(a, b, uid_out, "outside")), sum(run.shell(a, b, uid_out, "outside", 0xFFFFFF01))
        if not whole:
            raise NotWhole("Android counted nothing of it")
        v.fact(f"tag-own: an app put the tag of Android's downloads on its own socket: {tagged / whole:.0%} of its {kb(whole)} outside "
               "carry it" + (": the tag does not prove that Android moved them" if tagged > whole / 2 else ""))

    attempt("tag-own", tag_own)

    def switch():
        if "switch" not in run.done:
            raise NotWhole("the fixture did not end the case")
        a, b = "switch-a", "switch-b"
        table("switch", a, b, uid_in)
        over = over_the_tunnel(run.call(a, b, uid_in), run.tunnel(a, b, uid_in))
        payload = sum(int(op["moved"]) for op in run.ops["switch"])
        beneath = " then ".join(dict.fromkeys(op["beneath"] for op in run.ops["switch"]))
        v.fact(f"switch: the network beneath changed ({beneath}) during {kb(payload)} inside: a surplus of {kb(over)}"
               + ("" if over <= bound(payload) else f": ABOVE THE BOUND ({kb(bound(payload))})"))

    attempt("switch", switch)

    def edge():
        a, b = "edge-a", "edge-b"
        payload = run.moved("edge-in", "true")
        run.moved("edge-out", "false")
        one, two = run.load("netstats", a), run.load("netstats", b)
        grew = set()
        for key in two:
            if key[1] == uid_out and key[2] == 0:
                grew |= {st for st, count in two[key].items() if count != one.get(key, {}).get(st, [0, 0])}
        if len(grew) < 2:
            raise NotWhole("Android's statistics did not cross an edge of their records (they kept the network's time, not the clock's)")
        count, truth = run.call(a, b, uid_out), run.truth("edge-out")
        over = over_the_tunnel(run.call(a, b, uid_in), run.tunnel(a, b, uid_in))
        alone = run.load("api", b).counts.get((1, uid_out), [0, 0])
        v.fact(f"edge: a session in {len(grew)} of Android's two-hour records: the app left out {off(count, truth):+.2%} against the "
               f"server, the inside app a surplus of {kb(over)}" + ("" if over <= bound(payload) and abs(off(count, truth)) <= SHARE
                                                                  else ": ABOVE THE BOUND"))
        v.fact(f"edge: one reading from the session's start to now holds {sum(alone) / sum(count):.0%} of the difference of two")

    attempt("edge", edge)
    return v, kind, share


def check(folder):
    """The run's verdict: its exit code and its lines."""
    try:
        run = Run(folder)
        for who in ("in", "out", "advanced"):
            if who not in run.uids:
                raise NotWhole(f"run.txt names no UID for {who}")
    except NotWhole as e:
        return 2, [f"NOT JUDGED: {e}"], []
    v, kind, _ = look(run)
    if "ended" not in run.info:
        v.missing.append("the run did not reach its end")
    failed = [name for name in JUDGED if any(not ok for ok, _ in v.judged[name])]
    release = f"Android {run.info.get('release', '?')} (API {run.info.get('sdk', '?')}, {run.info.get('kind', '?')}, kernel {run.info.get('kernel', '?')})"
    code = 1 if failed else 2 if v.missing else 0
    rule = {"apart": "a surplus is the app's count outside the VPN", "repeated": "a surplus is the app's count outside the VPN less the "
            "tunnel's own count of it"}.get(kind, "no rule gives a surplus here")
    no = "no surplus may be stated on this version"
    if failed == ["around"] and v.short and v.judged["replaced"]:
        no = "a surplus may be stated only with a reading before each replacement of the tunnel (replaced), and never across one"
    lines = [f"{release}: " + {0: f"PASSES: {rule}", 1: "FAILS: " + ", ".join(failed) + f": {no}",
                               2: "NOT JUDGED: the run is not whole"}[code], ""]
    for name in JUDGED:
        for ok, detail in v.judged[name]:
            lines.append(f"{'ok  ' if ok else 'FAIL'} {name}: {detail}")
    lines += [""] + [f"missing: {m}" for m in dict.fromkeys(v.missing)] + [f"fact: {f}" for f in v.facts]
    rows = ["case\tapp\tvpn_received\tvpn_sent\toutside_received\toutside_sent\tcall_received\tcall_sent\ttunnel_received\ttunnel_sent"]
    rows += ["\t".join([case, name, *(str(n) for count in counts for n in count)]) for case, name, *counts in v.rows]
    return code, lines, rows


# --- The self-test ----------------------------------------------------------------------------------------------------

class Phone:
    """A made-up device that counts as a version does, and writes a run's files as run.sh does; [broken] names one fault."""
    UIDS = {"in": 10201, "out": 10202, "reader": 10203, "advanced": 10204, "downloads": 10050, "gms": 10060}

    def __init__(self, folder, sdk, kind, broken=""):
        self.folder, self.sdk, self.kind, self.broken = pathlib.Path(folder), sdk, kind, broken
        self.android, self.tunnel = collections.defaultdict(lambda: [0, 0]), collections.defaultdict(lambda: [0, 0])
        self.shown, self.uncounted = {}, collections.defaultdict(lambda: [0, 0])
        self.now, self.query, self.network, self.bucket = 1_797_500_000_000, 0, "wifi", 1_797_494_400
        self.fixture, self.server, self.snaps = [], [], []

    def ident(self, network):
        if self.sdk < 31:
            return "{type=%s, subType=COMBINED, metered=false, defaultNetwork=true}" % {"vpn": "VPN", "wifi": "WIFI", "mobile": "MOBILE"}[network]
        return "{type=%s, ratType=COMBINED, metered=false, defaultNetwork=true, oemManaged=OEM_NONE, subId=-1}" % {"vpn": 17, "wifi": 1, "mobile": 0}[network]

    def add(self, network, uid, count, tag=0):
        for t in {0, tag}:
            total = self.android[network, uid, t, self.bucket]
            total[0] += int(count[0])
            total[1] += int(count[1])

    def carry(self, uid, count, inside, tag=0, socket=None):
        """Bytes of [uid] through the tunnel or beside it; [socket] is the UID the tunnel sees, where it is another's."""
        if not inside:
            self.add(self.network, uid, count, tag)
            return
        self.add("vpn", uid, count, tag)
        share = {"apart": 0, "repeated": 0.995, "in part": 0.4}[self.kind]
        if share:
            self.add(self.network, uid, [n * share for n in count], tag)
            for t in {0, tag}:
                for i in (0, 1):
                    self.uncounted[self.network, uid, t, self.bucket][i] += int(count[i] * share)
        own = self.tunnel[socket or uid]
        slip = 0.8 if self.broken == "tunnel" else 1
        own[0] += int(count[0] * slip)
        own[1] += int(count[1] * slip)

    def move(self, who, case, ops, inside, tag=0):
        uid, start = self.UIDS[who], self.now
        for op, asked in ops:
            datagrams = asked // 1200 if op.startswith("udp") else 60 if op == "dns" else 0
            size = datagrams * 1200 if op.startswith("udp") else asked
            wire = size * 1.02 + 28 * datagrams if op.startswith("udp") else size * 1.0274
            if self.broken == "left-out" and case == "left-out":
                wire *= 1.09
            count = [wire, size * 0.015] if op in ("tcp-down", "udp-down", "download") else [size * 0.015, wire]
            if op.startswith("udp"):
                count = [size + 28 * datagrams, 100] if op == "udp-down" else [100, size + 28 * datagrams]
            if op == "dns":
                count = [9_000, 7_000]
                self.carry(uid if self.sdk >= 30 else 1051, count, inside, 0xFFFFFF82 if self.sdk >= 30 else 0)
            elif op == "download":
                self.carry(uid, count, inside, 0xFFFFFF01, 99_999 if self.broken == "named" else self.UIDS["downloads"])
            else:
                self.carry(uid, count, inside, tag)
            if self.broken == "inside" and case == "inside" and op == "tcp-down":
                self.add(self.network, uid, [250_000, 0])
            self.now += 1_500
            result = "failed error=IOException:reset" if self.broken == "op" and case == "left-out" else "ok"
            vpn = "false" if self.broken == "network" and case == "inside" else str(inside).lower()
            self.fixture.append(f"  1797500000.100  4000  4020 I ByteFixture: run=btest case={case} pkg=p uid={uid} kind=op op={op} asked={asked} "
                                f"moved={0 if op == 'dns' else size} datagrams={datagrams} vpn={vpn} beneath={self.network} start={start} "
                                f"end={self.now} result={result}")
            if op != "dns":
                said = size - 5_000 if self.broken == "server" and case == "inside" and op == "tcp-up" else size
                self.server.append({"case": case, "op": op, "payload": said, "datagrams": datagrams, "whole": True, "at": 1})
        self.fixture.append(f"  1797500000.200  4000  4020 I ByteFixture: run=btest case={case} pkg=p uid={uid} kind=done at={self.now}")

    def poll(self):
        self.shown = {k: list(c) for k, c in self.android.items()}
        self.uncounted.clear()

    def replace(self):
        """The tunnel replaced, at which Android counts; as Android 10 does it (`forgets`), what it had not counted of the old
        tunnel's apps by then stays with the VPN's own app."""
        if self.broken in ("forgets", "forgets-all"):
            for (network, uid, tag, bucket), count in self.uncounted.items():
                self.add(network, self.UIDS["advanced"], count, tag)
                for i in (0, 1):
                    self.android[network, uid, tag, bucket][i] -= count[i]
        self.poll()

    def engine(self, name, up=True):
        lines = ["log"] if up else ["no-tunnel"]
        for uid, (received, sent) in self.tunnel.items() if up else ():
            # Two records of each app, as a flow's segments, and one of its lookups.
            lines.append(f"tcp {uid} 10.0.2.2:8798 up=1 down=1 ended wire={sent // 2}/{received // 2} - flow=1 state=foreground at=1-2")
            lines.append(f"lookups {uid} 3 wire={sent - sent // 2}/{received - received // 2} state=foreground")
        (self.folder / f"engine-{name}.txt").write_text("\n".join(lines) + "\n")

    def read(self, name, wait=0, polled=False):
        self.now += wait
        if polled or self.now - self.query > WAIT_MS:
            if not (self.broken == "fresh" and name == "late-3"):
                self.poll()
        if self.broken == "restart" and name == "restart-slow-2":
            self.shown = dict(self.before)
        self.query = self.now
        self.before = {k: list(c) for k, c in self.shown.items()}
        lines = [f"me {self.UIDS['reader']} {self.sdk}", f"at {self.now} {self.now - 1_797_400_000_000}", "totals 1 2 3 4"]
        counts = collections.defaultdict(lambda: [0, 0])
        for (network, uid, tag, _), count in self.shown.items():
            if network != "vpn" and not tag:
                for i in (0, 1):
                    counts[network, uid][i] += count[i]
        for (network, uid), (received, sent) in counts.items():
            if self.broken == "call" and uid == self.UIDS["out"]:
                received = int(received * 0.96)
            lines.append(f"q 0 {network} {uid} 2 {received} {sent} 1 1")
        # Another app's tags are refused, as the first run's reader said it and as the reader says it since.
        lines += ["error wifi-tag SecurityException:from_a_different_uid"] if self.sdk == 31 else ["tags refused-SecurityException:from_a_different_uid"]
        lines += ["vpn null", "took 40"]
        (self.folder / f"api-{name}.txt").write_text('Broadcasting: Intent { x }\nBroadcast completed: result=0, data="' + "\n".join(lines) + '\n"\n')

    def snap(self, name, up=True):
        self.now += 3_000
        self.snaps.append(name)
        self.engine(name, up)
        self.poll()
        if self.broken == "early" and name == "inside-b":
            for (network, uid, tag, _), count in self.shown.items():
                count[1] -= 900_000 if uid == self.UIDS["in"] else 0
        lines = ["UID stats:", "  Pending bytes: 0", "  History since boot:"]
        for tagged in (False, True):
            lines += ["UID tag stats:"] if tagged else []
            for (network, uid, tag, bucket), (received, sent) in self.shown.items():
                if bool(tag) == tagged:
                    lines += [f"  ident=[{self.ident(network)}] uid={uid} set=FOREGROUND tag={tag:#x}", "    NetworkStatsHistory: bucketDuration=7200",
                              f"      st={bucket} rb={received} rp=1 tb={sent} tp=1 op=0"]
                    # Android 10's own notes of what it moved to an app from its VPN's.
                    if self.sdk == 29 and network == "wifi" and not tag:
                        lines += [f"  ident=[{self.ident(network)}] uid={uid} set=DBG_VPN_IN tag=0x0", "    NetworkStatsHistory: bucketDuration=7200",
                                  f"      st={bucket} rb={received} rp=1 tb={sent} tp=1 op=0"]
        if not (self.broken == "file" and name == "around-b"):
            (self.folder / f"netstats-{name}.txt").write_text("\n".join(lines) + "\n")
        self.read(name, polled=True)

    def run(self):
        session = [("tcp-down", 4_000_000), ("tcp-up", 3_000_000), ("udp-down", 1_000_000), ("udp-up", 2_000_000)]
        self.snap("plain-a", up=False)
        self.move("in", "plain", session, False)
        self.snap("plain-b", up=False)
        self.snap("inside-a")
        self.move("in", "inside", session, True)
        self.snap("inside-b")
        self.snap("left-out-a")
        self.move("out", "left-out", session, False)
        self.snap("left-out-b")
        self.snap("together-a")
        self.move("in", "together-in", session, True)
        self.move("out", "together-out", session, False)
        self.snap("together-b")
        self.snap("around-a")
        self.move("in", "around-1", [("tcp-down", 4_000_000)], True)
        self.replace()
        kept = {k: list(c) for k, c in self.android.items()}
        self.move("in", "around-gap", [("tcp-down", 1_500_000), ("tcp-up", 500_000)], False)
        if self.broken == "around":
            self.android.update(kept)
        if self.broken == "around-more":
            self.add(self.network, self.UIDS["in"], [600_000, 0])
        if self.broken == "around-less":
            self.add(self.network, self.UIDS["in"], [-300_000, 0])
        self.replace()
        self.move("in", "around-2", [("tcp-down", 4_000_000)], True)
        self.snap("around-b")
        self.snap("replaced-a")
        self.move("in", "replaced-1", [("tcp-down", 4_000_000)], True)
        if self.broken == "replaced-false":
            self.add(self.network, self.UIDS["in"], [200_000 if self.kind == "apart" else 300_000, 0])
        self.engine("replaced-r1")
        # A reading that made Android count nothing, or none that helps, leaves the bytes to be forgotten.
        if self.broken == "forgets-all":
            self.query = self.now + 17_000
        self.read("replaced-r1", 5_000 if self.broken == "replaced-early" else 17_000)
        self.replace()
        self.read("replaced-r2", 3_000)
        self.engine("replaced-r2")
        self.move("in", "replaced-gap", [("tcp-down", 1_500_000), ("tcp-up", 500_000)], False)
        if self.broken == "replaced-short":
            self.add(self.network, self.UIDS["in"], [-150_000, 0])
        self.engine("replaced-r3")
        self.read("replaced-r3", 17_000)
        self.replace()
        self.read("replaced-r4", 3_000)
        self.engine("replaced-r4")
        self.move("in", "replaced-2", [("tcp-down", 4_000_000)], True)
        self.snap("replaced-b")
        self.read("late-0", 17_000)
        self.move("in", "late-in", [("tcp-down", 300_000)], True)
        self.move("out", "late-out", [("tcp-down", 300_000)], False)
        self.read("late-1", 500)
        self.read("late-2", 6_000)
        self.read("late-3", 17_000)
        self.snap("late-end")
        for case, wait in (("restart-slow", 17_000), ("restart-quick", 5_000)):
            self.now += 17_000
            self.engine(f"{case}-0")
            self.read(f"{case}-0")
            self.move("in", f"{case}-1", [("tcp-down", 2_000_000)], True)
            self.now += 17_000
            self.engine(f"{case}-1")
            self.read(f"{case}-1")
            self.move("in", f"{case}-gap", [("tcp-down", 1_000_000)], False)
            self.read(f"{case}-2", wait)
            self.engine(f"{case}-2")
            self.move("in", f"{case}-2", [("tcp-down", 2_000_000)], True)
            self.now += 17_000
            self.engine(f"{case}-3")
            self.read(f"{case}-3")
            self.snap(f"{case}-end")
        for case, ops in (("download", [("download", 2_000_000)]), ("dns", [("dns", 60)])):
            for who in ("in", "out"):
                self.snap(f"{case}-{who}-a")
                self.move(who, f"{case}-{who}", ops, who == "in")
                self.snap(f"{case}-{who}-b")
        self.snap("tag-own-a")
        self.move("out", "tag-own", [("tcp-down", 500_000)], False, 0xFFFFFF01)
        self.snap("tag-own-b")
        self.network = "mobile"
        small = [("tcp-down", 2_000_000), ("tcp-up", 1_000_000), ("udp-up", 500_000)]
        self.snap("mobile-a")
        self.move("in", "mobile-in", small, True)
        self.move("out", "mobile-out", small, False)
        self.snap("mobile-b")
        self.snap("switch-a")
        self.move("in", "switch", [("tcp-down", 500_000)] * 2, True)
        self.network = "wifi"
        self.move("in", "switch", [("tcp-down", 500_000)] * 2, True)
        self.snap("switch-b")
        self.snap("edge-a")
        self.move("in", "edge-in", [("tcp-down", 1_500_000)], True)
        self.move("out", "edge-out", [("tcp-down", 1_500_000)], False)
        self.bucket += 7200
        self.move("in", "edge-in", [("tcp-down", 1_500_000)], True)
        self.move("out", "edge-out", [("tcp-down", 1_500_000)], False)
        self.snap("edge-b")
        info = ["run btest", "kind emulator", f"sdk {self.sdk}", "release test", "kernel test", "cases " + ",".join(EMULATOR)]
        info += [f"uid {who} {uid}" for who, uid in self.UIDS.items()] + ["edge 1 from 2"]
        info += [] if self.broken == "end" else ["ended"]
        if self.broken != "no-word":
            info += [f"poll {name} {'refused' if self.broken == 'refused' and name == 'inside-b' else 'forced'}" for name in self.snaps]
        (self.folder / "run.txt").write_text("\n".join(info) + "\n")
        # The fixture's lines are kept as often as they were read.
        (self.folder / "fixture.log").write_text("\n".join(self.fixture + self.fixture[:9]) + "\n")
        (self.folder / "server.jsonl").write_text("".join(json.dumps(r) + "\n" for r in self.server))
        return self


def self_test():
    root = pathlib.Path(__file__).resolve().parents[2]

    def verdict(sdk, kind, broken=""):
        with tempfile.TemporaryDirectory() as folder:
            Phone(folder, sdk, kind, broken).run()
            return check(folder)

    def failing(lines):
        return {line.split()[1].rstrip(":") for line in lines if line.startswith("FAIL ")}

    # A run that holds everything passes, in both kinds and both forms of the dump, with the rule it needs.
    for sdk, kind, rule in ((29, "repeated", "less the tunnel's own"), (30, "repeated", "less the tunnel's own"), (31, "apart", "outside the VPN"),
                            (34, "repeated", "less the tunnel's own"), (36, "apart", "outside the VPN")):
        code, lines, rows = verdict(sdk, kind)
        assert code == 0 and "PASSES" in lines[0] and rule in lines[0], (sdk, kind, code, lines)
        judged = {line.split()[1].rstrip(":") for line in lines if line.startswith("ok ")}
        assert judged == set(JUDGED) - (set() if kind == "repeated" else {"tunnel"}), (sdk, kind, judged)
        assert len(rows) == 1 + 16, rows  # The head, and one row per app of each case that is compared.
        # What two readings miss is told: a start's reading within the 15 seconds, and one that spans the restart.
        text = "\n".join(lines)
        assert re.search(r"fact: restart-quick: between readings 2 and 3, .* ABOVE THE BOUND", text), text
        assert "two readings that span the restart would state 1," in text, text
        assert re.search(r"fact: late: the app left out's traffic .*: 0% at .*; 0% at .*; 100% at ", text), text
        assert "fact: around: Android left 0.0 kB received" in text, text
        assert "fact: tag-own: an app put the tag of Android's downloads on its own socket: 100% of" in text, text
        assert "fact: edge: a session in 2 of Android's two-hour records" in text, text

    # Each expectation broken once fails by its own name, and by no other, in the kind it is judged in.
    for broken, kind in (("left-out", "apart"), ("left-out", "repeated"), ("inside", "apart"), ("inside", "repeated"), ("around", "apart"),
                         ("around", "repeated"), ("call", "apart"), ("fresh", "apart"), ("fresh", "repeated"), ("restart", "apart"),
                         ("restart", "repeated"), ("named", "repeated")):
        code, lines, _ = verdict(34, kind, broken)
        got = failing(lines)
        # A call that gives less than Android holds takes the app left out below its 5 % with the headers too, or not.
        assert code == 1 and broken in got and got <= {broken, "left-out" if broken == "call" else broken}, (broken, kind, code, got, lines)
        assert ("only with a reading" if broken == "around" else "no surplus may be stated") in lines[0], lines[0]
    for kind in ("apart", "repeated"):
        code, lines, _ = verdict(34, kind, "around-more")
        assert code == 1 and failing(lines) == {"around"} and "no surplus may be stated" in lines[0], (kind, lines)
    # The floor of `around`: 15 % short fails, and Android 10's way with a tunnel replaced fails it, where the readings of
    # `replaced` save the app's bytes; the first line then says on what condition a surplus may be stated.
    assert round(least(2_054_800, 10_000_000)) == 1_852_060
    for kind in ("apart", "repeated"):
        code, lines, _ = verdict(34, kind, "around-less")
        assert code == 1 and failing(lines) == {"around"} and "only with a reading before each replacement" in lines[0], (kind, lines)
    code, lines, _ = verdict(29, "repeated", "forgets")
    assert code == 1 and failing(lines) == {"around"} and "only with a reading before each replacement" in lines[0], lines
    assert any(line.startswith("ok   replaced: over the whole session 9") for line in lines), lines
    # `replaced`: each of its parts broken alone, and a reading that does not save the bytes.
    for broken, said in (("replaced-short", "the window between shows"), ("replaced-false", "the window inside, a to r1"),
                         ("forgets-all", "over the whole session")):
        code, lines, _ = verdict(34, "repeated", broken)
        assert code == 1 and "replaced" in failing(lines) and "no surplus may be stated" in lines[0], (broken, lines)
        assert any(line.startswith("FAIL replaced: ") and said in line for line in lines), (broken, lines)
    code, lines, _ = verdict(34, "repeated", "replaced-early")
    assert code == 2 and any("the reading replaced-r1 did not wait for Android's 15 seconds" in line for line in lines), lines
    code, lines, _ = verdict(34, "in part")
    assert code == 1 and "kind" in failing(lines), lines
    code, lines, _ = verdict(34, "repeated", "tunnel")
    assert code == 1 and "tunnel" in failing(lines), lines

    # A run that is not whole is not judged, and says why.
    for broken, why in (("op", "left-out: not measured: left-out: tcp-down failed"), ("network", "ran with vpn=false, not true"),
                        ("server", "tcp-up: the fixture says 3000000 bytes and the server 2995000"),
                        ("file", "around: not measured: netstats-around-b.txt is missing"), ("end", "did not reach its end"),
                        ("early", "inside: not measured: the snapshot inside-b was taken before Android had counted the case"),
                        ("refused", "inside: not measured: Android was not made to count for the snapshot inside-b")):
        code, lines, _ = verdict(34, "apart", broken)
        assert code == 2 and "NOT JUDGED" in lines[0] and any(why in line for line in lines), (broken, code, lines)
    with tempfile.TemporaryDirectory() as folder:
        assert check(folder)[0] == 2
    # A run that kept no word of its polls (50966200597) is read where the image takes the shell's poll, and not where it
    # refuses it: there nothing is judged.
    assert verdict(34, "repeated", "no-word")[0] == 0
    code, lines, _ = verdict(30, "repeated", "no-word")
    assert code == 2 and "missing: around: not measured: Android was not made to count" in "\n".join(lines), lines
    assert not [line for line in lines if line.startswith(("ok ", "FAIL "))], lines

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

    # The rules at their edges.
    assert bound(10_000_000) == 100_000 and bound(1_000_000) == FLOOR
    assert surplus([100, 50], [90, 80], "repeated") == 10 and surplus([100, 50], [90, 80], "apart") == 150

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
        kept = "\n".join(own_netstats(text.splitlines(), {str(uid)}))
        assert netstats(kept) == {k: c for k, c in found.items() if k[1] == uid} and "subscriberId" not in kept, api_level
    print("== lab/byte-count/check.py's self-test passed")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("folder", nargs="?")
    parser.add_argument("--cases", choices=["emulator", "phone"])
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
