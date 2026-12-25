#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Judges what "Now" says went outside the tunnel (BH4, DESIGN §13.3): of the apps the user left out, and of each stretch without the
tunnel, against the lab's own server. The run is lab/byte-count/product.sh's.

    lab/byte-count/product.py DIR              the run's files read, its summary printed and kept (product.txt)
    lab/byte-count/product.py --cases SDK      the cases of the Android version with this API level, in order, one per line
    lab/byte-count/product.py --moves          what the fixtures move in each case: PART APP NETWORK OPERATIONS
    lab/byte-count/product.py --matrix ASKED   the workflow's versions, as check.py's: one, "all", or those of a line
                                               "Bytes-product-versions: 10 14" in the commit message on stdin
    lab/byte-count/product.py --self-test      a made-up run passes, and each expectation below broken once fails by its own name

The network part asks Android by itself, as on a user's phone: nothing here makes Android count, which would prove its readings for it.
So the spike's own runs (run.sh), whose shell does, cannot stand for these. The verdict names the kernel: on one that counts sent
bytes too high (Reading.kt, countsHigh; none of the pinned images has one) a stretch says what was received alone, and `enough` would fail.

Judged, each by its name; every one in every case of its list (EXPECT), or the run is not whole:

    left-out   an app left out: what it moved is between the two bounds that are said, and within 5 % where one number is
    moving     left out while it moves bytes: never more is said than went outside, and at least half of it
    download   an app left out for which Android's download provider fetches a file: the upper bound has it, whichever way it went, and
               the lower one says no more than went outside since the window began, the file too where Android fetched it outside
    no-line    an app that is inside though the user's list has it is not said to be outside: one installed anew while the tunnel runs, whose
               new UID is inside, and the one left out while every app is held, as after a start before onboarding is done
    elsewhere  what the same apps move in a work profile is in no app's amount here, and in no stretch's (one version, PROFILE_SDK)
    never-more a stretch without the tunnel: never more is said than the lab's apps moved in it and Android counted for all others
    enough     of a stretch long enough to be read, at least half is said; where all moved after its beginning was read, nine tenths
    length     the stretch said is this one: why it began, and for how long, to within 5 s
    unknown    after the network part's process was killed: the length, and that the amount is not known
    access     usage access taken away: no amount is said; given back: what is said begins after that
    profile    under "Keep nothing on this phone", after the screen went off and on: nothing from before it, of no app and no stretch

Exit: 0 passes, 1 fails, 2 the run is not whole.
"""
import collections
import json
import pathlib
import re
import sys
import tempfile
import traceback

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import check  # noqa: E402  (its reading of the shell's dump, and its bars)

ON = ":600000"
MOVES = {
    "left-out": ("out", "direct", "tcp-down:4000000,tcp-up:3000000,udp-down:1000000,udp-up:2000000"),
    "moving-down": ("in", "any", "stream-down" + ON), "moving-up": ("in", "any", "stream-up" + ON),
    "download": ("out", "direct", "download:6000000"),
    "reinstalled": ("out", "any", "tcp-down:1000000"),
    "off-short": ("in", "any", "stream-down" + ON), "off-minute-down": ("in", "any", "stream-down" + ON), "off-minute-up": ("in", "any", "stream-up" + ON),
    "off-out-stream": ("out", "any", "stream-down" + ON), "off-out-in": ("in", "direct", "tcp-down:2000000,tcp-up:1000000"),
    "off-download": ("updated", "vpn", "download:20000000"),
    "off-flood": ("in", "vpn", "flood:8000"), "off-flood-other": ("reader", "vpn", "stream-up" + ON),
    "off-tile": ("in", "direct", "tcp-down:2000000"),
    "killed": ("in", "any", "stream-down" + ON), "access": ("out", "direct", "tcp-down:1000000"),
    "profile-before": ("out", "direct", "tcp-down:5000000"), "profile-after": ("out", "direct", "tcp-down:1000000"),
    "work-profile-out": ("out", "any", "tcp-down:2000000"), "work-profile-in": ("in", "any", "tcp-down:2000000"),
    # Of no case: some bytes inside the tunnel while product.sh waits for a count to be proven, each time under a number of its own
    # ("tick-1"). Android's count proves nothing while no app moves anything, as on a phone at rest (Reading.kt, Proof).
    "tick": ("reader", "vpn", "stream-down" + ON),
}
CASES = ["left-out", "moving", "download", "off-out", "off-minute", "off-short", "off-download", "off-flood", "off-tile", "killed", "access", "profile", "held",
         "work-profile", "reinstalled"]
# The one version that makes a work profile: what the calls answer for another user of the phone is one rule in all of them.
PROFILE_SDK = 33
# Android 11's download provider binds its socket to the network of the app it downloads for, which its own VPN refuses it (EPERM): an app
# left out gets no download there, whatever VPN leaves it out (run 51775408566). So nothing is asked of it on that version.
NO_DOWNLOAD_SDK = 30
STOPS = ["off-out", "off-minute", "off-short", "off-download", "off-flood", "off-tile"]
EXPECT = {
    "left-out": ["left-out"], "moving": ["moving"], "download": ["download"], "no-line": ["held", "reinstalled"],
    "elsewhere": ["work-profile"], "never-more": STOPS,
    "enough": ["off-out", "off-minute"], "length": [*STOPS, "killed"], "unknown": ["killed"], "access": ["access"], "profile": ["profile"],
}
SLACK = check.LEAST
TCP = 1 + 52 / 1448
IN, OUT = "org.visadahyu.lab.bytefixture", "org.visadahyu.lab.bytefixture.out"

Line = collections.namedtuple("Line", "since to least most")
Stretch = collections.namedtuple("Stretch", "why lasted moved")
Said = collections.namedtuple("Said", "access apps stretches")


def cases(sdk):
    return [case for case in CASES if (case != "work-profile" or sdk == PROFILE_SDK) and (case != "download" or sdk != NO_DOWNLOAD_SDK)]


def said(text):
    """The network part's answer (OutsideDump.kt), whole."""
    lines = [line.strip() for line in text.splitlines()]
    if "outside-end" not in lines:
        raise check.NotWhole("the network part's answer is cut")
    access, apps, stretches = None, {}, []
    for line in lines:
        if m := re.fullmatch(r"outside-access (true|false)", line):
            access = m[1] == "true"
        elif m := re.fullmatch(r"outside-app (\S+) from (\d+) to (\d+|-) least (\d+) (\d+) most (?:(\d+) (\d+)|-)", line):
            for app in m[1].split(","):
                apps[app] = Line(int(m[2]), None if m[3] == "-" else int(m[3]), [int(m[4]), int(m[5])], [int(m[6]), int(m[7])] if m[6] else None)
        elif m := re.fullmatch(r"outside-stretch (\w+) (\d+|-) moved (?:(\d+) (\d+)|(unknown|-))", line):
            stretches.append(Stretch(m[1], None if m[2] == "-" else int(m[2]), [int(m[3]), int(m[4])] if m[3] else m[5]))
        elif line.startswith("outside-") and line != "outside-end":
            raise check.NotWhole(f"a line this check does not know: {line}")
    return Said(access, apps, stretches)


class Run:
    def __init__(self, folder):
        self.folder = pathlib.Path(folder)
        self.info, self.uids, self.marks, self.failed = {}, {}, {}, []
        for line in self.read("run.txt").splitlines():
            match line.split():
                case ["uid", who, uid]:
                    self.uids[who] = int(uid)
                case ["mark", name, at]:
                    self.marks[name] = int(at)
                case ["failed", case]:
                    self.failed.append(case)
                case [key, *rest]:
                    self.info[key] = " ".join(rest)
        for key in ("product", "cases", "sdk"):
            if key not in self.info:
                raise check.NotWhole(f"run.txt does not say {key}: is it a run of product.sh?")
        self.cases = self.info["cases"].split(",")
        # What the server had of each part, IP bytes [received, sent] by the app, by the way it went.
        self.server = collections.defaultdict(lambda: collections.defaultdict(lambda: [0.0, 0.0]))
        for line in self.read("server.jsonl").splitlines():
            r = json.loads(line)
            if r["case"].startswith("tick-"):
                continue
            way = r.get("way") or ("inside" if r["op"] == "download" else MOVES[r["case"]][1])
            size = r["payload"] * TCP if not r["datagrams"] else r["payload"] + 28 * r["datagrams"]
            up = r["op"].endswith("-up") or r["op"] == "datagrams"
            count = self.server[r["case"]][way]
            count[1 if up else 0] += size
            # What acknowledges it, at most one packet for each: told in no truth, allowed in every bound (loose).

    def read(self, name):
        path = self.folder / name
        if not path.is_file():
            raise check.NotWhole(f"{name} is missing")
        return path.read_text(encoding="utf-8", errors="replace")

    def said(self, name):
        try:
            return said(self.read(f"said-{name}.txt"))
        except check.NotWhole as e:
            raise check.NotWhole(f"said-{name}.txt: {e}") from e

    def mark(self, name):
        if name not in self.marks:
            raise check.NotWhole(f"run.txt does not say when {name} was")
        return self.marks[name]

    def outside(self, *parts):
        """What the lab's apps moved outside in [parts], [received, sent], by the server: never 0 for a part that ran."""
        total = [0.0, 0.0]
        for part in parts:
            if part not in self.server:
                raise check.NotWhole(f"the server has nothing of {part}")
            for way in ("direct", "any"):
                total = [total[i] + self.server[part][way][i] for i in (0, 1)]
        return total

    def went(self, part):
        """Which way each operation of [part] went, as the fixture saw its own network: "inside" or "direct"."""
        ways = {"inside" if m[1] == "true" else "direct" for m in re.finditer(rf" case={part} .* kind=op .* vpn=(true|false) .*result=ok", self.read("fixture.log"))}
        if not ways:
            raise check.NotWhole(f"the fixture says of no operation of {part} which way it went")
        return ways

    def on_vpn(self, case, app):
        """What Android counted as received for [app] on the VPN's network in [case]."""
        texts = [self.read(f"netstats-{case}-{side}.txt") for side in ("a", "b")]
        if not all(text.rstrip().endswith("end-of-dump") for text in texts):
            raise check.NotWhole("a snapshot of Android's counts is cut")
        uid = self.uids[{IN: "in", OUT: "out"}[app]]
        one, two = (check.netstats(text).get(("vpn", uid), [0, 0])[0] for text in texts)
        return max(0, two - one)

    def others(self, case):
        """What Android counted beneath for every app of the first user but the lab's and Datapavan, from before the stretch to after it: the
        most that those not known to the lab can have moved in it."""
        texts = [self.read(f"netstats-{case}-{side}.txt") for side in ("a", "b")]
        if not all(text.rstrip().endswith("end-of-dump") for text in texts):
            raise check.NotWhole("a snapshot of Android's counts is cut")
        one, two = map(check.netstats, texts)
        lab = {self.uids[w] for w in ("in", "out", "reader", "updated", "advanced")}
        total = [0, 0]
        for (network, uid), count in two.items():
            if network != "vpn" and 10_000 <= uid < 100_000 and uid not in lab:
                was = one.get((network, uid), [0, 0])
                total = [total[i] + max(0, count[i] - was[i]) for i in (0, 1)]
        return total


def loose(count):
    """The most that Android may count for [count] of the server's: 5 %, the other way's acknowledgements, and the bar."""
    return [count[i] * 1.05 + count[1 - i] * 0.05 + SLACK for i in (0, 1)]


def grew(before, after, app):
    """What is said of the app [app] more in [after] than in [before], as one window goes on: (least, most)."""
    one, two = before.apps.get(app), after.apps.get(app)
    if one is None or two is None or one.most is None or two.most is None:
        raise check.NotWhole(f"no amount is said of {app}")
    if one.since != two.since:
        raise check.NotWhole(f"the window of {app} began anew")
    return [two.least[i] - one.least[i] for i in (0, 1)], [two.most[i] - one.most[i] for i in (0, 1)]


def look(run, skip=None):
    judged, missing, facts = collections.defaultdict(list), [], []

    def judge(name, case, ok, detail):
        if (name, case) != skip:
            judged[name].append((case, ok, f"{case}: {detail}"))

    def attempt(case, work):
        if case not in cases(int(run.info["sdk"])):
            return
        if case not in run.cases:
            missing.append(f"{case}: not in this run")
        elif case in run.failed:
            missing.append(f"{case}: product.sh says that it failed")
        else:
            try:
                work()
            except check.NotWhole as e:
                missing.append(f"{case}: not measured: {e}")

    def left_out():
        least, most = grew(run.said("left-out-a"), run.said("left-out-b"), OUT)
        truth = run.outside("left-out")
        one = all(least[i] >= 0.95 * most[i] for i in (0, 1))
        inside = all(least[i] - SLACK <= truth[i] * 1.05 and truth[i] * 0.95 <= most[i] + SLACK for i in (0, 1))
        near = not one or all(abs(most[i] - truth[i]) <= 0.05 * truth[i] + truth[1 - i] * 0.05 for i in (0, 1))
        judge("left-out", "left-out", inside and near,
              f"{'one number' if one else 'two bounds'}, {check.ways(least)} to {check.ways(most)}; by the server {check.ways(truth)}")

    def moving():
        line, truth = run.said("moving-b").apps.get(IN), run.outside("moving-down", "moving-up")
        if line is None or line.most is None:
            raise check.NotWhole("nothing is said of the app")
        judge("moving", "moving", all(line.most[i] <= loose(truth)[i] for i in (0, 1)) and all(line.most[i] >= truth[i] / 2 for i in (0, 1)),
              f"said {check.ways(line.most)}; by the server {check.ways(truth)} went outside")

    def download():
        before, after = run.said("download-a"), run.said("download-b")
        _, most = grew(before, after, OUT)
        size = run.server["download"]["inside"][0]
        # Android 12 and later let the provider use the network of the app it downloads for, so that for an app left out the file goes
        # outside too; Android's own count of the app on the VPN's network says which way it was (run 51811547030).
        inside = run.on_vpn("download", OUT)
        way = "inside" if inside >= 0.9 * size else "outside" if inside <= SLACK else None
        if way is None:
            raise check.NotWhole(f"Android counted {check.kb(inside)} of the file's {check.kb(size)} on the VPN's network: neither way")
        # The lower bound is of the whole window, and stands at nought where Android's services moved more than the app: how much it grew
        # says nothing. What went outside in the window is the first case's, and the file where it did.
        line, first = after.apps[OUT], run.said("left-out-a").apps.get(OUT)
        outside = run.outside("left-out") if first and first.since == line.since else [0, 0]
        if way == "outside":
            outside = [outside[0] + size, outside[1]]
        judge("download", "download", size > 5_000_000 and most[0] >= 0.95 * size and line.least[0] <= loose(outside)[0],
              f"{check.kb(most[0])} more at the most, of a file of {check.kb(size)}; at the least {check.kb(line.least[0])} in all, of "
              f"{check.kb(outside[0])} that went outside")
        facts.append(f"download: Android fetched the file {way} the tunnel for the app left out")

    def held():
        if OUT not in run.said("held-a").apps:
            raise check.NotWhole("the app had no line before every app was held")
        run.mark("held-on")
        apps = run.said("held-b").apps
        judge("no-line", "held", not apps, f"said to be outside while every app is held: {', '.join(apps) or 'none'}")

    def work_profile():
        moved = [run.outside(part)[0] for part in ("work-profile-out", "work-profile-in")]
        if min(moved) < 2_000_000:
            raise check.NotWhole("the work profile's apps did not move their bytes")
        _, most = grew(run.said("work-profile-one"), run.said("work-profile-two"), OUT)
        after, others = run.said("work-profile-b").stretches, run.others("work-profile")
        if not after or after[0].moved == "-":
            raise check.NotWhole("nothing is said of the stretch")
        stretch = [0, 0] if after[0].moved == "unknown" else after[0].moved
        judge("elsewhere", "work-profile", all(most[i] <= SLACK and stretch[i] <= SLACK + others[i] for i in (0, 1)),
              f"of {check.kb(moved[0])} and {check.kb(moved[1])} there, said here: {check.ways(most)} of the app left out, {check.ways(stretch)} of the stretch")

    def reinstalled():
        apps = run.said("reinstalled-b").apps
        if run.went("reinstalled") != {"inside"}:
            raise check.NotWhole("the app installed anew was not inside the tunnel")
        judge("no-line", "reinstalled", OUT not in apps, f"said to be outside: {', '.join(apps) or 'none'}")

    def stretch(case, why, parts, enough=None):
        after = run.said(f"{case}-b").stretches
        if not after:
            raise check.NotWhole("no stretch is said")
        top, lasted = after[0], run.mark(f"{case}-on") - run.mark(f"{case}-off")
        # Android 10 keeps no time of a process's end, and the view says so.
        near = top.lasted is None if why == "itself" and int(run.info["sdk"]) < 30 else top.lasted is not None and abs(top.lasted - lasted) <= 5_000
        judge("length", case, top.why == why and near, f"said: {top.why}, {top.lasted} ms; it was {why}, some {lasted} ms")
        if parts is None:
            judge("unknown", case, top.moved == "unknown", f"said of the amount: {top.moved}")
            return
        if top.moved == "-":
            raise check.NotWhole("the amount was still waited for")
        truth, others = run.outside(*parts), run.others(case)
        # Of what went inside before and after nothing is told apart here: it is the truth's to have none of it.
        bound = [loose(truth)[i] + others[i] for i in (0, 1)]
        moved = [0, 0] if top.moved == "unknown" else top.moved
        text = "that it is not known" if top.moved == "unknown" else check.ways(top.moved)
        judge("never-more", case, all(moved[i] <= bound[i] for i in (0, 1)),
              f"said: {text}; by the server {check.ways(truth)} of the lab's, and by Android at most {check.ways(others)} of the others'")
        if enough:
            judge("enough", case, all(moved[i] >= enough * truth[i] - SLACK for i in (0, 1)), f"said: {text}, of {check.ways(truth)}")
        elif sum(truth):
            facts.append(f"{case}: {text} is said of {check.ways(truth)}")

    def access():
        without, back = run.said("access-without"), run.said("access-back")
        line = back.apps.get(OUT)
        judge("access", "access", without.access is False and all(x.most is None for x in without.apps.values()) and back.access is True
              and line is not None and line.since >= run.mark("access-back"),
              f"without it: access {without.access}, {sum(x.most is not None for x in without.apps.values())} amounts; after: from "
              f"{line.since if line else '-'}, given back at {run.mark('access-back')}")

    def profile():
        line, before = run.said("profile-b").apps.get(OUT), run.said("profile-a").apps.get(OUT)
        if line is None or line.most is None or before is None or before.most is None:
            raise check.NotWhole("nothing is said of the app before or after")
        truth = run.outside("profile-after")
        stretches = sum(isinstance(stretch.moved, list) for stretch in run.said("profile-b").stretches)
        judge("profile", "profile", line.since >= run.mark("profile-on") and all(line.most[i] <= loose(truth)[i] for i in (0, 1)) and not stretches,
              f"before {check.ways(before.most)}; after, from {line.since} (the screen came on at {run.mark('profile-on')}), {check.ways(line.most)} of "
              f"{check.ways(truth)}, and the amounts of {stretches} stretches")

    for case, work in (("left-out", left_out), ("moving", moving), ("download", download), ("held", held), ("work-profile", work_profile),
                       ("reinstalled", reinstalled),
                       ("off-out", lambda: stretch("off-out", "user", ["off-out-in"], 0.9)),
                       ("off-minute", lambda: stretch("off-minute", "user", ["off-minute-down", "off-minute-up"], 0.5)),
                       ("off-short", lambda: stretch("off-short", "user", ["off-short"])),
                       ("off-download", lambda: stretch("off-download", "user", [])), ("off-flood", lambda: stretch("off-flood", "user", [])),
                       ("off-tile", lambda: stretch("off-tile", "user", ["off-tile"])), ("killed", lambda: stretch("killed", "itself", None)),
                       ("access", access), ("profile", profile)):
        attempt(case, work)
    return judged, missing, facts


def verdict(folder, skip=None):
    try:
        run = Run(folder)
        judged, missing, facts = look(run, skip)
    except check.NotWhole as e:
        return 2, [f"NOT JUDGED: {e}"]
    except Exception:
        return 2, ["NOT JUDGED: the check itself failed on this run", *traceback.format_exc().splitlines()]
    if "ended" not in run.info:
        missing.append("the run did not reach its end")
    for name, cases in EXPECT.items():
        for case in cases:
            if case in run.cases and case not in {c for c, _, _ in judged[name]} and not any(m.startswith(f"{case}: ") for m in missing):
                missing.append(f"{case}: {name} was never judged")
    failed = [name for name in EXPECT if any(not ok for _, ok, _ in judged[name])]
    code = 1 if failed else 2 if missing else 0
    lines = [f"Android {run.info.get('release', '?')} (API {run.info['sdk']}, kernel {run.info.get('kernel') or '?'}), at {run.info.get('commit', 'unknown')[:12]}: " + {
        0: 'PASSES: what "Now" says went outside did', 1: f"FAILS: {', '.join(failed)}", 2: "NOT JUDGED: the run is not whole"}[code], ""]
    for name in EXPECT:
        lines += [f"{'ok  ' if ok else 'FAIL'} {name}: {detail}" for _, ok, detail in judged[name]]
    return code, lines + [""] + [f"missing: {m}" for m in dict.fromkeys(missing)] + [f"fact: {f}" for f in facts]


# --- The self-test ----------------------------------------------------------------------------------------------------

def made_up(folder, broken="", sdk=PROFILE_SDK):
    """A run in which all is as it should be, but for the fault [broken]."""
    folder = pathlib.Path(folder)
    server, marks = [], []

    def served(part, op, payload, way=None, datagrams=0):
        server.append({"case": part, "op": op, "payload": payload, "datagrams": datagrams, "whole": True, "at": 1} | ({"way": way} if way else {}))

    def answer(name, apps=(), stretches=(), access=True, end=True):
        lines = [f"outside-access {str(access).lower()}"]
        for app, since, to, least, most in apps:
            lines.append(f"outside-app {app} from {since} to {to or '-'} least {round(least[0])} {round(least[1])} most "
                         + (f"{round(most[0])} {round(most[1])}" if most else "-"))
        lines += [f"outside-stretch {why} {lasted} moved {moved if isinstance(moved, str) else f'{round(moved[0])} {round(moved[1])}'}" for why, lasted, moved in stretches]
        (folder / f"said-{name}.txt").write_text("\n".join(lines + ["outside-end"] * end) + "\n")

    def counted(case, grown=0, lab=0):
        for side, n in (("a", 1_000), ("b", 1_000 + grown)):
            rows = [(10_080, n), (10_201, 5_000 + (lab if side == "b" else 0)), (1_010_080, 9_000_000 if side == "b" else 0)]
            (folder / f"netstats-{case}-{side}.txt").write_text("\n".join(
                [line for uid, r in rows for line in (f"  ident=[{{type=1}}] uid={uid} set=DEFAULT tag=0x0", f"      st=1 rb={r} rp=1 tb=0 tp=1 op=0")]
                + ["end-of-dump"] * (broken != "cut-counts")))

    session = [(4_000_000 * TCP + 1_000_000 + 28 * 833, 3_000_000 * TCP + 2_000_000 + 28 * 1_666)]
    for op, n, d in (("tcp-down", 4_000_000, 0), ("tcp-up", 3_000_000, 0), ("udp-down", 1_000_000, 833), ("udp-up", 2_000_000, 1_666)):
        served("left-out", op, n, datagrams=d)
    more = 1.2 if broken == "left-out" else 1.01
    # One number that is far off, or two bounds that leave the truth out.
    answer("left-out-a", [(OUT, 100, 900, (5_000, 500), (5_000, 500))])
    answer("left-out-b", [(OUT, 700 if broken == "anew" else 100, 9_000, *[[5_000 + session[0][0] * more, 500 + session[0][1] * more]] * 2)])
    served("moving-down", "stream-down", 30_000_000, "direct")
    served("moving-down", "stream-down", 90_000_000, "inside")
    served("moving-up", "stream-up", 10_000_000, "direct")
    part = {"moving-more": 1.5, "moving-less": 0.2}.get(broken, 0.8)
    answer("moving-b", [(IN, 100, 900, (0, 0), (30_000_000 * TCP * part, 10_000_000 * TCP * part))])
    served("download", "download", 6_000_000)
    served("tick-1", "stream-down", 400_000, "inside")
    # Android's services had moved more than the app by the first look, and less by the second: the lower bound leaves nought.
    since = 100 if broken != "download-anew" else 950
    answer("download-a", [(OUT, since, 960, (0, 0), (5_200_000, 90_000))])
    # Fetched inside the tunnel, all that is told at the least went outside before it; fetched outside, the file is in it rightly.
    outside, half = broken == "download-outside", broken == "download-half"
    answer("download-b", [(OUT, since, 1_900, (11_300_000 if outside or broken == "download" else 900_000, 0),
                           (5_200_000 + (6_200_000 if broken != "download-lost" else 3_000_000), 180_000))])
    for side, n in (("a", 0), ("b", 0 if outside else 3_000_000 if half else 6_200_000)):
        (folder / f"netstats-download-{side}.txt").write_text("".join(
            f"  ident=[{{type={kind}}}] uid={uid} set=DEFAULT tag=0x0\n      st=1 rb={r} rp=1 tb=0 tp=1 op=0\n" for kind, uid, r in ((1, 10_202, 5_000_000), (17, 10_202, n))) + "end-of-dump\n")
    answer("reinstalled-b", [(OUT, 100, 900, (0, 0), (0, 0))] if broken == "no-line" else [])
    way = "false" if broken == "outside-anew" else "true"
    (folder / "fixture.log").write_text(f"1.0 1 2 I ByteFixture: run=r case=reinstalled pkg={OUT} uid=10206 kind=op op=tcp-down asked=1 moved=1 datagrams=0 vpn={way} beneath=wifi "
                                        "start=1 end=2 result=ok\n")
    answer("held-a", [] if broken == "no-line-before" else [(OUT, 100, 900, (0, 0), (0, 0))])
    answer("held-b", [(OUT, 950, None, (0, 0), None)] if broken == "no-line-held" else [])
    marks.extend(["mark held-on 60000"] * (broken != "never-held"))
    stop = lambda case, lasted: marks.extend([f"mark {case}-off 1000", f"mark {case}-on {1_000 + lasted}"])
    wrong = 9_000_000 if broken.startswith("never-more:") else 0
    at = broken.partition(":")[2]
    for case, lasted, moved in (("off-out", 40_000, [2_000_000 * TCP, 1_000_000 * TCP]), ("off-minute", 60_000, [50_000_000 * TCP, 20_000_000 * TCP]),
                                ("off-short", 5_000, "unknown"), ("off-download", 40_000, "unknown"), ("off-flood", 40_000, "unknown"),
                                ("off-tile", 60_000, [1_900_000 * TCP, 9_000])):
        stop(case, lasted)
        counted(case, grown=30_000, lab=99_000_000)
        if case == at and wrong:
            moved = [(0 if moved == "unknown" else moved[0]) + 40_000_000, 0 if moved == "unknown" else moved[1]]
        if broken == f"enough:{case}":
            moved = [100_000, 100_000]
        why = "taken" if broken == f"why:{case}" else "user"
        answer(f"{case}-b", stretches=[(why, lasted + (9_000 if broken == f"length:{case}" else 1_200), moved), ("user", 77, "unknown")])
    served("off-out-in", "tcp-down", 2_000_000)
    served("off-out-in", "tcp-up", 1_000_000)
    served("off-out-stream", "stream-down", 80_000_000, "direct")
    served("off-minute-down", "stream-down", 60_000_000, "direct")
    served("off-minute-down", "stream-down", 200_000_000, "inside")
    served("off-minute-up", "stream-up", 25_000_000, "direct")
    served("off-short", "stream-down", 5_000_000, "direct")
    served("off-tile", "tcp-down", 2_000_000)
    for part in ("work-profile-out", "work-profile-in"):
        served(part, "tcp-down", 100_000 if broken == part else 2_000_000)
    answer("work-profile-one", [(OUT, 100, 900, (0, 0), (0, 0))])
    answer("work-profile-two", [(OUT, 100, 1_900, *[(2_000_000 if broken == "elsewhere-app" else 9_000, 0)] * 2)])
    counted("work-profile", grown=30_000, lab=99_000_000)
    answer("work-profile-b", stretches=[("user", 40_000, [2_000_000 * TCP, 50] if broken == "elsewhere-stretch" else [20_000, 50])])
    stop("killed", 1_500)
    answer("killed-b", stretches=[("itself", 1_600, [5, 5] if broken == "unknown" else "unknown")])
    marks.append("mark access-back 50000")
    answer("access-without", [(OUT, 40_000, 45_000 if broken == "access" else None, (0, 0), (9, 9) if broken == "access" else None)], access=broken == "access-said")
    answer("access-back", [(OUT, 40_000 if broken == "access-early" else 50_100, 90_000, (0, 0), (1_000_000, 9))])
    marks.append("mark profile-on 80000")
    served("profile-before", "tcp-down", 5_000_000)
    served("profile-after", "tcp-down", 1_000_000)
    answer("profile-a", [(OUT, 100, 70_000, (5_200_000, 9), (5_200_000, 9))])
    answer("profile-b", [(OUT, 100 if broken == "profile-early" else 80_500, 99_000, (0, 0), (6_300_000 if broken == "profile" else 1_036_000, 9))],
           stretches=[("user", 40_000, [9, 9])] if broken == "profile-stretch" else [], end=broken != "cut")
    run = ["product 1", "commit 0123456789abcdef", f"sdk {sdk}", "release test", "kernel 4.14.175-test", "cases " + ",".join(cases(sdk)), *marks]
    run += [f"uid {who} {uid}" for who, uid in {"in": 10_201, "out": 10_202, "reader": 10_203, "advanced": 10_204, "updated": 10_205}.items()]
    (folder / "run.txt").write_text("\n".join(run + ([] if broken == "end" else ["ended"])) + "\n")
    (folder / "server.jsonl").write_text("".join(json.dumps(r) + "\n" for r in server))


def self_test():
    def of(broken="", skip=None, sdk=PROFILE_SDK):
        with tempfile.TemporaryDirectory() as d:
            made_up(d, broken, sdk)
            return verdict(d, skip)

    code, lines = of()
    assert code == 0, "\n".join(lines)
    code, others = of(sdk=PROFILE_SDK + 1)
    assert code == 0 and [line for line in lines[2:] if "work-profile" not in line] == others[2:], "without the work profile's case\n" + "\n".join(others)
    code, fetched = of("download-outside")
    assert code == 0 and any("fetched the file outside the tunnel" in line for line in fetched) and any("inside the tunnel" in line for line in lines), "\n".join(fetched)
    code, others = of(sdk=NO_DOWNLOAD_SDK)
    assert code == 0 and not any("ok   download" in line for line in others), "without the download's\n" + "\n".join(others)
    assert "kernel 4.14.175-test), at 0123456789ab:" in lines[0], lines[0]
    broken = [("left-out", "left-out"), ("moving-more", "moving"), ("moving-less", "moving"), ("download", "download"), ("download-anew", "download"), ("download-lost", "download"), ("no-line", "no-line"), ("no-line-held", "no-line"), ("unknown", "unknown"),
              ("elsewhere-app", "elsewhere"), ("elsewhere-stretch", "elsewhere"), ("profile-stretch", "profile"),
              ("access", "access"), ("access-said", "access"), ("access-early", "access"), ("profile", "profile"), ("profile-early", "profile")]
    broken += [(f"never-more:{case}", "never-more") for case in STOPS] + [(f"enough:{case}", "enough") for case in EXPECT["enough"]]
    broken += [(f"{fault}:{case}", "length") for case in STOPS for fault in ("length", "why")]
    for fault, name in broken:
        code, lines = of(fault)
        failing = {line.split()[1].rstrip(":") for line in lines if line.startswith("FAIL ")}
        assert (code, failing) == (1, {name}), f"{fault}: {code}, {failing}, not {name} alone\n" + "\n".join(lines)
    for fault, why in (("anew", "began anew"), ("cut", "is cut"), ("cut-counts", "counts is cut"), ("end", "did not reach its end"), ("no-line-before", "had no line before"),
                       ("never-held", "when held-on was"), ("work-profile-out", "did not move"), ("work-profile-in", "did not move"),
                       ("outside-anew", "was not inside the tunnel"), ("download-half", "neither way")):
        code, lines = of(fault)
        assert code == 2 and any(why in line for line in lines), f"{fault}: {code}\n" + "\n".join(lines)
    for name, cases in EXPECT.items():
        for case in cases:
            code, lines = of(skip=(name, case))
            assert code == 2 and f"missing: {case}: {name} was never judged" in lines, f"{name} in {case} is lost unseen"
    assert [r["android"] for r in json.loads(matrix("all", ""))] == ["10", "11", "12", "13", "14", "15", "16"]
    assert json.loads(matrix("", "Bytes-product-versions: 10\nBytes-spike-versions: 14\n")) == [{"android": "10", "api": "29", "run": "product"}]
    assert all(max((c for c in CASES if part == c or part.startswith(c + "-")), default=None, key=len) for part in MOVES if part != "tick"), "a part of no case"
    print(f"lab/byte-count/product.py: a whole run passes, {len(broken)} faults each fail by their own name, and what is lost is told")


def matrix(asked, message):
    table = pathlib.Path(__file__).resolve().with_name("emulator-images.tsv").read_text(encoding="utf-8")
    return check.matrix(asked, message, table, "Bytes-product-versions", 29, "product")


def main():
    match sys.argv[1:]:
        case ["--matrix", asked]:
            print(matrix(asked, sys.stdin.read()))
        case ["--self-test"]:
            self_test()
        case ["--cases", sdk] if sdk.isdigit():
            print("\n".join(cases(int(sdk))))
        case ["--moves"]:
            print("\n".join(" ".join((part, *asked)) for part, asked in MOVES.items()))
        case [folder] if not folder.startswith("-"):
            code, lines = verdict(folder)
            text = "\n".join(lines) + "\n"
            print(text, end="")
            if pathlib.Path(folder).is_dir():
                (pathlib.Path(folder) / "product.txt").write_text(text, encoding="utf-8")
            sys.exit(code)
        case _:
            sys.exit(__doc__)


if __name__ == "__main__":
    main()
