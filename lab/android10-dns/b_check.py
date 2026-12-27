#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Option B's prototype (ADR 0058, point 9; DESIGN §13.3, BH8): a run of lab/android10-dns/b-run.sh judged by the
criteria its plan set for each experiment before any run, and BH8's unit 1 for the gate per lookup and the budgets.

    lab/android10-dns/b_check.py OUT [OUT...] --expect 4,5,... [--ways direct-enc,...] [--release RUN]
                                                                                 the verdicts; 3 when one fails
    lab/android10-dns/b_check.py --self-test                                     each expectation, broken once

OUT is a run's folder: `results.txt` (b-run.sh's `result` lines), `fetches.tsv` (each try of the workload app: experiment,
case, number, name, port, address, resolve, connect, first byte, total, outcome, moment, last line), `memory.tsv` (cycle,
point, footprint, native heap, native heap allocated, names held) and `cpu.tsv` (round, order, work, mode, ticks, tries
answered, tries). `--expect` names the experiments the run must hold, so that a run cut short never passes, and `--ways`
the ways experiment 4 must have measured (all five otherwise), since one of them needs an emulator of its own. RUN is a
folder of scripts/verify-network-release.sh's memory, the release build measured on the same emulator in the same job.

The criteria, B being the design (`B-fetch-on` or `B-auto`, one mode since BH8's unit 1) and A main's way:
They are the prototype's plan's, set before any run (2026-12-10); the numbers it left open are BH8's unit 1's, written
before its runs: the 5 ms allowed a cold fetch beside its lookup, the bounds of 6 and 7 over tries a second apart, and the
CPU's gate, which is the project's own relative one.
  4  time to first byte. On every way, B answers as many tries as A, by stand-ins; warm, B's median whole fetch is under
     5 ms over A's; cold, at most one lookup on the app's way (A's own median lookup there) and those 5 ms over it, the
     tries of both begun once Android had started the app that makes them (START_MS after its screen was made): until
     2026-12-27 B's could run in the app's first moments and A's long after them; no
     answer through the tunnel names another address than its name's; and on the tool's way the test tool's own log holds a
     connection for each answered try, so that one the engine dialled directly, which looks the same and faster, shows.
  5  breakage. Each fixture answers under A, and under B as under A, but for B's two designed gaps, which are reported: two
     names of one address on one socket directly (at least one is answered, and the refusal is counted), and ICMP; and for
     UDP through the tool, which says nothing where A's fails too. A name whose server only the tool knows is answered
     through the tool under B, asked of it by name, and nowhere else: not directly, nor by the address A gives the app.
     The gate per
     lookup: an app's own lookup gets no stand-in of B's (a real address for a direct or a tunnelled app), and a
     fetch by name at once after it is answered by one. The image's apps ran, some of them made lookups of their own, and
     B still answered Android's resolver's meanwhile, some of them with stand-ins. No lookup met a full map.
  6  engine restart. No event meets a stand-in the map lost, counted over all the tries after it, whichever app's flow met
     it; a handover and a change of addresses keep every name the map held, and fail no try A does not;
     over a process's death and ADR 0047's clear, B's longest outage is at most Java's cache time (2 s) over A's. B's tries
     were by stand-ins.
  7  stale stand-ins. The tunnel stopped, B's tries go from stand-ins to the real address with an outage of at most Java's
     2 s, one try's bound (1 s) and the second between two tries, or A's own.
     An outage is read from the tries: from the start of a failed one to the start of the next that is answered. Until
     2026-12-22 the first answer after the stop's command was read instead, which in run 51026981333 was one that still
     went through the tunnel: 90 ms, beside a try that timed out at a stand-in and the next, answered 2.1 s after it.
  10 the tool reconnecting. Its own connection opens in every case where A's does, and the names B sent in plain are A's,
     and the tool's alone; with the fetch off, censored and its name not learned, it is refused and nothing goes plain.
  11 the budgets. Memory: the release build's median footprint with the service alone, in this job, and the median over the
     cycles of what a full map (18,432 names: B's room of 2,048 and the chain's of 16,384) adds to the network process, read
     at once and once freed pages were given back, the larger of the two, within the budget of scripts/network-memory.sh
     (36 MB). Where the kernel's huge pages are "always", as in Android 10's image, the footprint holds some 10 MB more for the same live memory, so
     that run's sum is reported and the cap is judged by the run that has them "never" (b-job.sh's memory-no-huge-pages);
     both say the spread over the cycles, the huge pages and the live allocation. CPU: over rounds of A and B in
     turn, B's ticks are not higher by the project's relative gate (scripts/network-memory.py: an exact one-sided rank-sum
     p of 0.05 at most and a rise of 5 % or more of the median), for connections and for a download, each work's p
     adjusted by Holm's method; every try of both answered. A's are asked too: a round that lost one did less
     work, and with B off the engine is the one that ships, so that a loss there is a fault to find, though not B's. Each
     line says whose it was, and how each lost try failed.
"""
import argparse
import importlib.util
import os
import re
import statistics
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
WARM_MS = 5.0
JAVA_MS = 2000
TRY_MS = 1000
GAP_MS = 1000
START_MS = 5000
FIRST = 1024
FULL = 18432
EXPERIMENTS = ["4", "5", "6", "7", "10", "11-memory", "11-cpu"]
WAYS = ["direct-enc", "direct-tunnel", "direct-censored", "tunnel", "tool"]
FETCHES = ["exp", "case", "n", "name", "port", "address", "resolve", "connect", "first", "total", "outcome", "at", "last"]
B_LABELS = ("B-fetch-on", "B-auto")


def network_memory():
    """scripts/network-memory.py, whose exact rank-sum p-value and Holm's method judge the CPU here too."""
    spec = importlib.util.spec_from_file_location("network_memory", os.path.join(ROOT, "scripts", "network-memory.py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def budget_mb():
    with open(os.path.join(ROOT, "scripts", "network-memory.sh"), encoding="utf-8") as f:
        found = re.search(r"^NETWORK_FOOTPRINT_BUDGET_MB=\$\{NETWORK_FOOTPRINT_BUDGET_MB:-(\d+)\}$", f.read(), re.M)
    if not found:
        raise ValueError("scripts/network-memory.sh names no budget")
    return int(found.group(1))


def is_stand_in(address):
    return bool(re.match(r"^198\.1[89]\.\d+\.\d+$", address))


class Run:
    """The rows of one or more folders, read together: an experiment may be split over the emulators of a job."""

    def __init__(self, folders):
        self.results, self.fetches, self.memory, self.cpu, self.env = [], [], [], [], {}
        for i, folder in enumerate(folders):
            lines = self._lines(folder, "results.txt")
            self.results += [line[len("result "):] for line in lines if line.startswith("result ")]
            self.fetches += [dict(zip(FETCHES, line.split("\t"))) for line in self._lines(folder, "fetches.tsv")]
            self.env.update(line.split("\t", 1) for line in self._lines(folder, "env.tsv") if "\t" in line)
            for name, into in (("memory.tsv", self.memory), ("cpu.tsv", self.cpu)):
                rows = self._lines(folder, name)
                if rows:
                    head = rows[0].split("\t")
                    into += [dict(zip(head, row.split("\t")), folder=i) for row in rows[1:]]

    @staticmethod
    def _lines(folder, name):
        path = os.path.join(folder, name)
        if not os.path.isfile(path):
            return []
        with open(path, encoding="utf-8", errors="replace") as f:
            return [line.rstrip("\n") for line in f if line.strip()]

    def tries(self, case):
        return [f for f in self.fetches if f["exp"] == "4" and f["case"] == case]


class Verdicts:
    def __init__(self):
        self.lines, self.failed = [], False

    def say(self, good, text):
        self.lines.append(f"{'ok' if good else 'FAIL'}: {text}")
        self.failed |= not good

    def note(self, text):
        self.lines.append(f"note: {text}")


def median(values):
    return statistics.median(values) if values else None


def numbers(tries, column):
    return [int(f[column]) for f in tries if f["outcome"] == "ok" and f[column].isdigit()]


def begun(run, way, mode):
    """How long after the app's start the fresh tries of this case began, in ms, or None where the run does not say."""
    said = [m.group(1) for m in (re.match(rf"^4 {way} {mode} fresh begun (\d+) ms after ", line) for line in run.results) if m]
    return int(said[0]) if len(said) == 1 else None


def check_4(run, out, wanted):
    ways = sorted({f["case"].split("/")[0] for f in run.fetches if f["exp"] == "4"})
    out.say(ways == sorted(wanted), f"4: ways measured: {', '.join(ways) or 'none'} (wanted {', '.join(sorted(wanted))})")
    for way in ways:
        for kind in ("fresh", "warm"):
            a, b = run.tries(f"{way}/A/{kind}"), run.tries(f"{way}/B-fetch-on/{kind}")
            what = f"4 {way} {kind}"
            a_ok, b_ok = [f for f in a if f["outcome"] == "ok"], [f for f in b if f["outcome"] == "ok"]
            answered = bool(a_ok) and len(a) == len(b) and len(b_ok) >= len(a_ok)
            out.say(answered, f"{what}: B answered {len(b_ok)} of {len(b)} tries, A {len(a_ok)} of {len(a)}")
            by_stand_in = all(is_stand_in(f["address"]) for f in b_ok) and not any(is_stand_in(f["address"]) for f in a_ok)
            # A chained app's own lookups get ADR 0038's stand-ins from Android 11 on; on Android 10 A gives none.
            out.say(by_stand_in, f"{what}: every answer of B's by a stand-in, none of A's")
            if kind == "fresh":
                after = [begun(run, way, mode) for mode in ("A", "B-fetch-on")]
                out.say(all(ms is not None and ms >= START_MS for ms in after),
                        f"{what}: the tries began {after[0]} ms after the app's start under A and {after[1]} under B "
                        f"(each at least {START_MS})")
            at, bt, lookup = median(numbers(a, "total")), median(numbers(b, "total")), median(numbers(a, "resolve"))
            if None in (at, bt, lookup):
                out.say(False, f"{what}: no time to compare")
                continue
            bar = WARM_MS if kind == "warm" else lookup + WARM_MS
            good = bt - at < bar if kind == "warm" else bt - at <= bar
            out.say(good, f"{what}: B's median whole fetch {bt:g} ms, A's {at:g} ({bt - at:+g}; the bar {bar:g})")
            if way == "tool":
                for mode, ok in (("A", a_ok), ("B-fetch-on", b_ok)):
                    opened = [int(line.split(" ")[-1]) for line in run.results
                              if re.match(rf"4 tool {mode} {kind} through-tool \d+$", line)]
                    out.say(bool(ok) and len(opened) == 1 and opened[0] >= len(ok),
                            f"{what}: the tool opened {opened[0] if opened else 'an unknown number of'} connections for the "
                            f"{len(ok)} tries answered under {mode}")
            # The part B adds by its design, the name asked again at the connection, apart from the runner's own noise in
            # the lookup before it, which both make alike.
            ac, bc = median(numbers(a, "connect")), median(numbers(b, "connect"))
            out.note(f"{what}: of it the connection, B {bc:g} ms, A {ac:g}")
    crossed = [f for f in run.fetches if f["exp"] == "4" and f["case"].startswith("tunnel/") and f["outcome"] == "ok"
               and not names_its_own(f)]
    out.say(not crossed, f"4 tunnel: {len(crossed)} answers named another address than their name's")


def names_its_own(fetch):
    """Whether the lab peer's answer names the address its name stands for: aN-... is 203.0.113.N."""
    wanted = re.match(r"^a(\d+)-", fetch["name"])
    reached = re.search(r"\breached (\S+)", fetch["last"])
    return bool(wanted and reached and reached.group(1) == f"203.0.113.{wanted.group(1)}")


def outage(run, experiment, case):
    """The case's longest time without an answer, in ms: from the start of a failed try to the start of the next answered one
    (inf when none came); 0 when none failed; None when it holds no try."""
    tries = [f for f in run.fetches if (f["exp"], f["case"]) == (experiment, case)]
    longest, since = 0, None
    for f in tries:
        if f["outcome"] != "ok":
            since = int(f["at"]) if since is None else since
        elif since is not None:
            longest, since = max(longest, int(f["at"]) - since), None
    if not tries:
        return None
    return float("inf") if since is not None else longest


def addresses(run, experiment, case):
    """Whether each of the case's answered tries went to a stand-in, in order."""
    return [is_stand_in(f["address"]) for f in run.fetches if (f["exp"], f["case"], f["outcome"]) == (experiment, case, "ok")]


def fixtures(run):
    """(way, mode, fixture) to what it said, from `5 fixtures WAY MODE FIXTURE SAID`."""
    found = {}
    for line in run.results:
        words = line.split(" ", 5)
        if words[:2] == ["5", "fixtures"] and len(words) == 6:
            found[tuple(words[2:5])] = words[5]
    return found


def answers(fixture, said):
    """Whether the fixture's own words say its server answered it."""
    if fixture == "workload-tcp":
        return said == "pong" or bool(re.match(r"^ok ([1-9]\d*)/\1$", said))
    if fixture == "udp-pair":
        return said.split(" ")[0] == "2"
    return said == "echo" if fixture == "workload-udp" else said.startswith("ok ")


def check_5(run, out):
    found = fixtures(run)
    ways = sorted({way for way, _, _ in found})
    out.say(ways == ["direct", "tool", "tunnel"], f"5: the fixtures ran on {', '.join(ways) or 'no way'}")
    for way in ways:
        for fixture in ("workload-tcp", "workload-udp", "webview", "ping", "udp-pair"):
            a, b = found.get((way, "A", fixture)), found.get((way, "B-auto", fixture))
            what = f"5 {way} {fixture}"
            if a is None and b is None and way == "tunnel" and fixture in ("webview", "ping"):
                continue
            if a is None or b is None:
                out.say(False, f"{what}: A or B did not run")
            elif fixture == "ping":
                out.note(f"{what}: A {a.split(' ')[0]}, B {b.split(' ')[0]} (ICMP to a stand-in: B's designed gap)")
            elif fixture == "udp-pair":
                got_a, got_b = int(a.split(" ")[0]), int(b.split(" ")[0])
                if way == "direct" and got_b < got_a:
                    counts = fields(found.get((way, "B-auto", "b"), ""))
                    counted = int(counts.get("udp-collision", "0")) > 0
                    out.say(got_b >= 1 and counted, f"{what}: {got_b} of two names answered, A {got_a}, the refusal "
                                                    f"{'' if counted else 'not '}counted (B's designed gap)")
                else:
                    out.say(got_b >= got_a, f"{what}: {got_b} of two names answered, A {got_a}")
            else:
                out.say(b == a, f"{what}: B said '{b}', A '{a}'")
            if a is None or fixture == "ping":
                continue
            if way == "tool" and fixture in ("workload-udp", "udp-pair") and not answers(fixture, a):
                out.note(f"{what}: A itself said '{a}': this shows nothing of B")
            else:
                out.say(answers(fixture, a), f"{what}: A's own answer, '{a}'")
        if way != "tunnel":
            for mode in ("A", "B-auto"):
                far = re.match(r"^through-tool (\d+) (.+)$", found.get((way, mode, "far"), ""))
                asked, said = (int(far.group(1)), far.group(2)) if far else (0, "not run")
                if (way, mode) == ("tool", "B-auto"):
                    out.say(said == "pong" and asked > 0, f"5 {way} far: a name only the tool knows, under {mode}: '{said}', "
                                                          f"asked of the tool by name {asked} times")
                else:
                    out.say(bool(far) and said != "pong" and asked == 0,
                            f"5 {way} far: a name only the tool knows, under {mode}: '{said}' (wanted: no answer)")
        full = fields(found.get((way, "B-auto", "b"), "")).get("full")
        out.say(full == "0", f"5 {way}: {full or 'no count of'} lookups met a full map")
        gate = re.match(r"^own-lookup (\S*) then fetch (\S*) ?(\S*)$", found.get((way, "B-auto", "gate"), ""))
        own, address, outcome = gate.groups() if gate else ("", "", "")
        real = bool(re.match(r"^\d+\.\d+\.\d+\.\d+$", own)) and (way == "tool" or not is_stand_in(own))
        out.say(real and is_stand_in(address) and outcome == "ok",
                f"5 {way}: the gate per lookup: the app's own lookup {own or 'not made'}, then a fetch by name at "
                f"{address or '-'}, {outcome or 'not made'}")
        v6only = fields(found.get((way, "B-auto", "b"), "")).get("v6only")
        out.say(v6only == "0", f"5 {way}: {v6only or 'no'} names refused for having IPv6 addresses alone")
    apps = [line for line in run.results if line.startswith("5 auto apps/")]
    ran = sorted(line.split(" ")[2].split("/")[1] for line in apps)
    out.say(ran == ["direct", "tool"], f"5: the image's apps ran {', '.join(ran) or 'on no way'} (the run's lines say why not)")
    put = 0
    for line in apps:
        counts = fields(line.split(" ", 3)[3])
        named, asked = int(counts.get("named", "0")), int(counts.get("asked", "0"))
        put += named
        given = int(counts.get("given", "0"))
        out.say(asked > 0 and counts.get("off") == "0",
                f"5 {line.split(' ')[2]}: {named} flows of apps' own lookups, {asked} of Android's resolver's lookups B's, "
                f"{counts.get('off', '-')} A's")
        out.say(given > 0 and counts.get("full") == "0", f"5 {line.split(' ')[2]}: {given} stand-ins given, "
                                                         f"{counts.get('full', 'no count of')} refused by a full map")
    if apps:
        out.say(put > 0, f"5: the image's apps made {put} flows of lookups of their own (none, and the gate was not put to them)")


def fields(text):
    """`a 1 b 2 ...` as a dictionary."""
    words = text.split(" ")
    return dict(zip(words[::2], words[1::2]))


def check_6(run, out):
    rows, held = {}, {}
    for line in run.results:
        words, unknown = line.split(" "), re.search(r"at the end held (\d+) full (\d+) unknown \+(-?\d+)$", line)
        if words[0] == "6" and unknown:
            rows[(words[1], words[2])] = int(unknown.group(3))
            around = re.search(r"b before held (\d+) .*, after held (\d+) ", line)
            held[words[1], words[2]] = ([int(n) for n in around.groups()] if around else [0, 0]) + [int(n) for n in unknown.groups()[:2]]
    events = sorted({event for event, _ in rows})
    out.say(events == ["handover", "kill", "profile", "spare"], f"6: events run: {', '.join(events) or 'none'}")
    for event in events:
        a_case, b_case = f"{event}/A", f"{event}/B-fetch-on"
        a_out, b_out = outage(run, "6", a_case), outage(run, "6", b_case)
        if (event, "B-fetch-on") not in rows or a_out is None or b_out is None:
            out.say(False, f"6 {event}: A or B did not run")
            continue
        out.say(rows[(event, "B-fetch-on")] == 0, f"6 {event}: {rows[(event, 'B-fetch-on')]} flows of B's to a stand-in the map had lost")
        before, after, end, full = held[(event, "B-fetch-on")]
        kept = after >= before > 0 or event in ("kill", "profile")
        out.say(kept and end > 0 and full == 0, f"6 {event}: names held before it {before}, right after it {after}, at the end {end}; "
                                                f"{full} lookups met a full map")
        out.say(any(addresses(run, "6", b_case)), f"6 {event}: B's tries went by stand-ins")
        a_failed, b_failed = [sum(1 for f in run.fetches if (f["exp"], f["case"]) == ("6", case) and f["outcome"] != "ok")
                              for case in (a_case, b_case)]
        if event in ("handover", "spare"):
            out.say(b_failed <= a_failed, f"6 {event}: {b_failed} of B's tries failed, {a_failed} of A's")
        else:
            out.say(b_out <= a_out + JAVA_MS, f"6 {event}: B's longest outage {b_out} ms ({b_failed} tries failed), A's {a_out} "
                                              f"({a_failed}); at most {JAVA_MS} ms over it")


def check_7(run, out):
    a, b = outage(run, "7", "A"), outage(run, "7", "B-fetch-on")
    if a is None or b is None:
        out.say(False, "7: A or B did not run")
        return
    went = addresses(run, "7", "B-fetch-on")
    out.say(bool(went) and went[0] and not went[-1], f"7: B's answered tries: {sum(went)} by a stand-in, then "
                                                     f"{len(went) - sum(went)} at the real address (both, or the stop was not seen)")
    bound = max(JAVA_MS + TRY_MS + GAP_MS, a)
    out.say(b <= bound, f"7: the tunnel stopped, B's longest outage {b} ms, A's {a} (the bar {bound})")


def check_10(run, out):
    rows = {}
    for line in run.results:
        found = re.match(r"^10 (A|B-\S+) (\S+) own (\S+).* plain (\S+)", line)
        if found:
            rows[found.group(1, 2)] = (found.group(3), set(found.group(4).split(",")) - {"none"})
    cases = ["first", "again", "censored", "handover", "process"]
    modes = sorted({mode for mode, _ in rows if mode != "A"})
    out.say("B-fetch-on" in modes, f"10: modes run: {', '.join(['A'] + modes) if rows else 'none'}")
    for mode in modes:
        for case in cases:
            a, b = rows.get(("A", case)), rows.get((mode, case))
            if not a or not b:
                out.say(False, f"10 {mode} {case}: A or B did not run")
                continue
            out.say(b[0] == "open" or a[0] != "open", f"10 {mode} {case}: the tool's own connection {b[0]}, A's {a[0]}")
            out.say(b[1] <= a[1] and b[1] <= {"tool"}, f"10 {mode} {case}: names in plain: {', '.join(sorted(b[1])) or 'none'}"
                                                       f"; A's: {', '.join(sorted(a[1])) or 'none'}")
        if mode == "B-fetch-off":
            unlearned = rows.get((mode, "unlearned-censored"))
            out.say(bool(unlearned) and unlearned[0] != "open" and not unlearned[1],
                    f"10 {mode}: censored, its name not learned: {unlearned[0] if unlearned else 'not run'}, names in plain: "
                    f"{', '.join(sorted(unlearned[1])) or 'none' if unlearned else '-'}")
    opened = [case for case in cases if rows.get(("A", case), ("",))[0] == "open"]
    out.say(len(opened) == len(cases), f"10: A's own connection opened in {len(opened)} of {len(cases)} cases")


def grown(rows, point, column, base="0"):
    """The point's growth over the point `base` (0 names) in its own cycle, a value a cycle."""
    zero = {(r["folder"], r["cycle"]): r for r in rows if r["point"] == base}
    out = []
    for r in rows:
        before = zero.get((r["folder"], r["cycle"]))
        if r["point"] == point and before and r[column].isdigit() and before[column].isdigit():
            out.append(int(r[column]) - int(before[column]))
    return out


def check_memory(run, release_kb, budget, out):
    cycles = len({(r["folder"], r["cycle"]) for r in run.memory})
    full = [r for r in run.memory if r["point"] in (str(FULL), "full-given")]
    held = sorted({r["held"] for r in full})
    out.say(cycles >= 3 and len(full) == 2 * cycles and held == [str(FULL)],
            f"11: {cycles} cycles, each with a full map read twice, holding {', '.join(held) or 'nothing'} names (wanted {FULL})")
    at_once, given = grown(run.memory, str(FULL), "footprint_kb"), grown(run.memory, "full-given", "footprint_kb")
    if len(at_once) != cycles or len(given) != cycles or not cycles:
        out.say(False, "11: a cycle's footprint could not be read")
        return
    added = max(median(at_once), median(given))
    if release_kb is None:
        out.say(False, "11: no release build measured in this job (--release)")
        return
    total = (release_kb + added) / 1024
    said = (f"11: the release build alone {release_kb / 1024:.1f} MB and what a full map adds {added / 1024:+.2f} MB "
            f"(at once {median(at_once) / 1024:+.2f}, once freed pages were given back {median(given) / 1024:+.2f}): "
            f"{total:.1f} of {budget} MB")
    pages = run.env.get("huge_pages", "-")
    if pages == "always":
        out.note(f"{said}, {'within' if total <= budget else 'OVER'} (huge pages always: reported, not judged; the cap is "
                 "judged by the run that has them never)")
    else:
        out.say(total <= budget, f"{said} (huge pages {pages})")
    for what, column in (("footprint", "footprint_kb"), ("live allocation", "native_alloc_kb"), ("huge pages", "anon_huge_kb")):
        reads = [int(r[column]) for r in run.memory if r["point"] == "0" and r[column].isdigit()]
        more = grown(run.memory, str(FULL), column)
        if reads and more:
            out.note(f"11: {what} at 0 names {min(reads) / 1024:.1f} to {max(reads) / 1024:.1f} MB over the cycles; a full map "
                     f"adds {min(more) / 1024:+.2f} to {max(more) / 1024:+.2f} (median {median(more) / 1024:+.2f})")
    over = [v for v in map(max, zip(at_once, given)) if (release_kb + v) / 1024 > budget]
    if over:
        out.note(f"11: {len(over)} of {cycles} cycles would pass the budget by themselves, by up to "
                 f"{(release_kb + max(over)) / 1024 - budget:.1f} MB (the project gates the median)")
    # From 1,024 names, not from none: the seconds after a process settles still free some of its start, which hid as much
    # as a third of the map in run 51026981333 (170 and 238 bytes a name read from none).
    live = grown(run.memory, str(FULL), "native_alloc_kb", "1024")
    if live:
        out.note(f"11: live allocation from {FIRST:,} to {FULL:,} names: {median(live) * 1024 / (FULL - FIRST):.0f} bytes a name "
                 f"(the median of {len(live)} cycles, {min(live) / 1024:+.2f} to {max(live) / 1024:+.2f} MB)")


def check_cpu(run, out):
    gate = network_memory()
    works = sorted({r["work"] for r in run.cpu})
    modes = sorted({r["mode"] for r in run.cpu} - {"A"})
    if not works or len(modes) != 1:
        out.say(False, "11 cpu: not run against one mode of B's")
        return
    rows = []
    for work in works:
        ticks = {mode: [int(r["ticks"]) for r in run.cpu if (r["work"], r["mode"]) == (work, mode)] for mode in ("A", modes[0])}
        for mode in ticks:
            missed = sum(int(r["tries"]) - int(r["ok"]) for r in run.cpu if (r["work"], r["mode"]) == (work, mode))
            tried = sum(int(r["tries"]) for r in run.cpu if (r["work"], r["mode"]) == (work, mode))
            out.say(tried > 0 and missed == 0, f"11 cpu {work}, {mode}: {missed} of {tried} tries not answered"
                                               + (" (B off: the engine as it ships)" if missed and mode == "A" else ""))
        lost = [f for f in run.fetches if f["exp"] == "11" and f["case"].startswith(f"cpu/{work}/")
                and not f["case"].endswith("/warm-up") and f["outcome"] != "ok"]
        for f in lost:
            out.note(f"{f['case']}, a try at {f['at']} ms since the boot: {f['outcome']} after {f['total']} ms, {f['last']}")
        a, b = ticks["A"], ticks[modes[0]]
        # Fewer rounds than this cannot reach p 0.05 after Holm's correction for two works, whatever they read.
        enough = len(a) >= 5 and len(b) >= 5 and median(a) and median(a) >= 20
        out.say(bool(enough), f"11 cpu {work}: {len(a)} rounds of A and {len(b)} of B, {median(a) or 0:g} ticks a round of A "
                              "(at least 5 rounds and 20 ticks, or a rise could not show)")
        if enough:
            rows.append((work, a, b, gate.ranksum_p(a, b)))
    adjusted = gate.holm([p for _, _, _, p in rows]) if rows else []
    for (work, a, b, _), p in zip(rows, adjusted):
        rise = median(b) / median(a) - 1
        higher = p <= gate.COMPARE_ALPHA and rise >= gate.COMPARE_FLOOR
        out.note(f"11 cpu {work}: rounds of A {min(a)} to {max(a)} ticks, of B {min(b)} to {max(b)}: a rise is seen only past that")
        out.say(not higher, f"11 cpu {work}: B {median(b):g} ticks a round, A {median(a):g} ({rise:+.1%}, one-sided p {p:.3f} "
                            "after Holm's)")


def release_alone(folder):
    """The release build's median footprint with the service alone, in KB (docs/network-memory.md)."""
    if not folder:
        return None
    path = os.path.join(folder, "cycles.tsv")
    if not os.path.isfile(path):
        return None
    with open(path, encoding="utf-8") as f:
        rows = [line.rstrip("\n").split("\t") for line in f]
    return median([int(r[3]) for r in rows if len(r) == 4 and r[1:3] == ["alone", "footprint"] and r[3].isdigit()])


def check(run, expected, release_kb, budget, ways):
    out = Verdicts()
    checks = {"5": check_5, "6": check_6, "7": check_7, "10": check_10}
    for experiment in expected:
        if experiment == "4":
            check_4(run, out, ways)
        elif experiment == "11-memory":
            check_memory(run, release_kb, budget, out)
        elif experiment == "11-cpu":
            check_cpu(run, out)
        else:
            checks[experiment](run, out)
    return out


# --- the self-test --------------------------------------------------------------------------------------------------


def good_run():
    """A run that meets every criterion, as text by file."""
    fetches, results, memory, cpu = [], [], ["cycle\tpoint\tfootprint_kb\tnative_heap_kb\tnative_alloc_kb\tanon_huge_kb\theld"], [
        "round\torder\twork\tmode\tticks\tok\ttries"]
    for way in ("direct-enc", "tunnel", "tool"):
        for mode in ("A", "B-fetch-on"):
            for kind in ("fresh", "warm"):
                if way == "tool":
                    results.append(f"4 tool {mode} {kind} through-tool 4")
                if kind == "fresh":
                    results.append(f"4 {way} {mode} fresh begun 5004 ms after the app's start, each lookup+connection/whole: 90+1/95")
                for n in range(1, 5):
                    b = mode != "A"
                    name = f"a{30 + n}-1-1.b-lab.test" if way == "tunnel" else f"f1-e1-{n}.b-lab.test"
                    address = f"198.18.0.{n}" if b else "198.51.100.1"
                    resolve, total = (90, 95 + 44 * b) if kind == "fresh" else (4, 7 + n % 2)
                    last = f"reached 203.0.113.{30 + n} 8080" if way == "tunnel" else "pong"
                    fetches.append("\t".join(map(str, ["4", f"{way}/{mode}/{kind}", n, name, 8790, address, resolve, 1, 1,
                                                       total, "ok", 1000 * n, last])))
    for way in ("direct", "tool", "tunnel"):
        for mode in ("A", "B-auto"):
            b = mode != "A"
            said = {"workload-tcp": "ok 1/1" if way == "tunnel" else "pong", "workload-udp": "failed: timed out" if way == "tool" else "echo",
                    "udp-pair": f"{1 if b and way == 'direct' else 0 if way == 'tool' else 2} of 2 (two names)"}
            if way != "tunnel":
                said.update({"webview": "ok finished", "ping": "no-answer (ICMP)"})
                said["far"] = "through-tool 1 pong" if b and way == "tool" else "through-tool 0 failed: java.net.ConnectException"
            own = "198.18.0.9" if way == "tool" else "203.0.113.10"
            said["gate"] = f"own-lookup {own} then fetch {'198.18.0.8' if b else '198.51.100.1'} ok"
            said["b"] = "held 9 dialled 2 v6only 0 collision 0 udp-direct 2 udp-collision 10 full 0 unknown 0 refused-stranger 0"
            results += [f"5 fixtures {way} {mode} {k} {v}" for k, v in said.items()]
    results.append("5 auto apps/direct/B-auto named 12 asked 40 given 9 real 5 off 0 full 0 share-given 0.23 asked-by 10122,10134")
    results.append("5 auto apps/tool/B-auto named 0 asked 31 given 8 real 5 off 0 full 0 share-given 0.26 asked-by 10122,10134")

    def loop(experiment, case, b, fails, until):
        """20 tries a second apart: by a stand-in under B before the try `until`, those of `fails` failed."""
        for n in range(1, 21):
            address = "198.18.0.5" if b and n < until else "198.51.100.1"
            outcome = "connect:SocketTimeoutException" if n in fails else "ok"
            fetches.append("\t".join(map(str, [experiment, case, n, "r1.b-lab.test", 8790, address, 1, 1, 0, 3, outcome,
                                               5000 + 1000 * n, "pong"])))

    for event in ("handover", "spare", "kill", "profile"):
        for mode in ("A", "B-fetch-on"):
            held = [0, 0, 0] if mode == "A" else [3, 0 if event in ("kill", "profile") else 3, 4]
            results.append(f"6 {event} {mode} failed 0 (-) first-ok-after 800 ms; b before held {held[0]} mode auto, after held "
                           f"{held[1]} mode auto, at the end held {held[2]} full 0 unknown +0")
            loop("6", f"{event}/{mode}", mode != "A", (12,) if event == "kill" and mode != "A" else (), 21)
    for mode in ("A", "B-fetch-on"):
        loop("7", mode, mode != "A", (12,) if mode != "A" else (), 13)
    for mode in ("A", "B-fetch-on", "B-fetch-off"):
        for case in ("first", "again", "censored", "handover", "process"):
            results.append(f"10 {mode} {case} own open plain {'tool' if case == 'censored' else 'none'}")
    results.append("10 B-fetch-off unlearned-censored own failed:ECONNREFUSED plain none (wanted: refused, none)")
    for c in range(1, 6):
        for point, more in (("0", 0), ("1024", 300), ("18432", 1500), ("full-given", 1300), ("cleared", 1200)):
            held = {"18432": 18432, "full-given": 18432, "1024": 1024}.get(point, 0)
            memory.append(f"{c}\t{point}\t{42000 + 100 * c + more}\t{25000 + more}\t{20000 + more}\t0\t{held}")
    for r in range(1, 7):
        for work in ("connections", "download"):
            for mode in ("A", "B-auto"):
                cpu.append(f"{r}\tA B-auto\t{work}\t{mode}\t{60 + r % 3}\t300\t300")
    return {"results.txt": [f"result {line}" for line in results], "fetches.tsv": fetches, "memory.tsv": memory, "cpu.tsv": cpu,
            "env.tsv": ["venue\temulator", "huge_pages\tnever"]}


def self_test():
    failures = []

    def verdicts(files, expected=None, release_kb=33000, budget=36):
        with tempfile.TemporaryDirectory() as folder:
            for name, lines in files.items():
                with open(os.path.join(folder, name), "w", encoding="utf-8") as f:
                    f.write("".join(line + "\n" for line in lines))
            return check(Run([folder]), expected or EXPERIMENTS, release_kb, budget, ["direct-enc", "tool", "tunnel"])

    def expect(what, good):
        if not good:
            failures.append(what)

    whole = verdicts(good_run())
    expect(f"the good run passes: {[line for line in whole.lines if line.startswith('FAIL')]}", not whole.failed)

    def broken(what, says, change, **more):
        """The good run with one thing changed must fail, on the line that names it, and nowhere else."""
        files = good_run()
        change(files)
        out = verdicts(files, **more)
        failed = [line for line in out.lines if line.startswith("FAIL")]
        expect(f"{what}: {failed}", out.failed and failed and all(says in line for line in failed))

    def edit(name, old, new, count=1):
        def change(files):
            hits = [i for i, line in enumerate(files[name]) if re.search(old, line)]
            assert hits, f"{old} is in no line of {name}"
            for i in hits[:count] if count else hits:
                files[name][i] = re.sub(old, new, files[name][i])
        return change

    def drop(name, pattern):
        def change(files):
            kept = [line for line in files[name] if not re.search(pattern, line)]
            assert len(kept) < len(files[name]), pattern
            files[name] = kept
        return change

    every = 0
    # Experiment 4.
    broken("a try of B's fails", "answered 3 of 4", edit("fetches.tsv", r"(direct-enc/B-fetch-on/warm\t1\t.*\t)ok\t", r"\1connect:X\t"))
    broken("a try of B's is missing", "answered 3 of 3", drop("fetches.tsv", r"direct-enc/B-fetch-on/warm\t1\t"))
    broken("no try of A's answered", "direct-enc fresh", edit("fetches.tsv", r"(direct-enc/A/fresh\t.*\t)ok\t", r"\1read:X\t", every))
    broken("B answered with a real address", "by a stand-in",
           edit("fetches.tsv", r"(tunnel/B-fetch-on/warm\t2\t\S+\t\S+\t)198\.18\.0\.2", r"\g<1>198.51.100.1"))
    broken("A answered with a stand-in", "by a stand-in",
           edit("fetches.tsv", r"(tunnel/A/warm\t2\t\S+\t\S+\t)198\.51\.100\.1", r"\g<1>198.18.0.77"))
    slower = r"(direct-enc/B-fetch-on/%s\t.*\t1\t1\t)\d+(\tok)"
    broken("warm, B is over 5 ms slower", "warm: B's median", edit("fetches.tsv", slower % "warm", r"\g<1>13\2", every))
    broken("cold, B is slower than a lookup and 5 ms", "fresh: B's median", edit("fetches.tsv", slower % "fresh", r"\g<1>191\2", every))
    broken("B's fresh tries began with the app's start", "began 5004 ms after the app's start under A and 0 under B",
           edit("results.txt", r"(4 tunnel B-fetch-on fresh begun) 5004", r"\1 0"))
    broken("the run does not say when they began", "under A and None under B", drop("results.txt", r"4 tool B-fetch-on fresh begun"))
    broken("an answer through the tunnel is another name's", "another address",
           edit("fetches.tsv", r"(tunnel/B-fetch-on/warm\t3\t.*reached )203\.0\.113\.33", r"\g<1>203.0.113.34"))
    broken("a way was not measured", "ways measured: direct-enc, tool (wanted", drop("fetches.tsv", r"^4\ttunnel/"))
    broken("the engine dialled a chained app's connections directly", "the tool opened 0 connections",
           edit("results.txt", r"(4 tool B-fetch-on \S+ through-tool) 4", r"\1 0", every))
    broken("one of them", "the tool opened 3 connections", edit("results.txt", r"(4 tool B-fetch-on warm through-tool) 4", r"\1 3"))
    broken("the tool's own log was not read", "the tool opened an unknown number", drop("results.txt", r"4 tool B-fetch-on fresh through"))
    broken("experiment 4 did not run", "ways measured: none", drop("fetches.tsv", r"^4\t"))
    # Experiment 5.
    def alike(way, fixture, said):
        return edit("results.txt", rf"(5 fixtures {way} \S+ {fixture}) .*", rf"\1 {said}", every)

    for way, fixture in (("direct", "workload-tcp"), ("tunnel", "workload-tcp"), ("tool", "workload-tcp"), ("direct", "workload-udp"),
                         ("tunnel", "workload-udp"), ("direct", "webview"), ("tool", "webview")):
        broken(f"{fixture} on the way {way} fails under A and B alike", "A's own answer", alike(way, fixture, "failed: X"))
    broken("no try of a tunnel's was answered, under A and B alike", "A's own answer", alike("tunnel", "workload-tcp", "ok 0/1"))
    broken("the tunnel carries one name of two under A too", "A's own answer", alike("tunnel", "udp-pair", "1 of 2"))
    broken("a chained app's connection left directly", "a name only the tool knows, under B",
           edit("results.txt", r"(tool B-auto far) .*", r"\1 through-tool 0 failed: X"))
    broken("it left through the tool by an address", "a name only the tool knows, under B",
           edit("results.txt", r"(tool B-auto far) .*", r"\1 through-tool 0 pong"))
    broken("the name the tool alone knows is reached directly", "a name only the tool knows, under A",
           edit("results.txt", r"(direct A far) .*", r"\1 through-tool 0 pong"))
    broken("the tool's name was not tried", "a name only the tool knows, under B", drop("results.txt", r"tool B-auto far"))
    broken("the image's apps got no stand-in", "0 stand-ins given", edit("results.txt", r"given 9", "given 0"))
    broken("the image's apps met a full map", "900 refused by a full map", edit("results.txt", r"off 0 full 0", "off 0 full 900"))
    broken("the fixtures met a full map", "lookups met a full map", edit("results.txt", r"(direct B-auto b .* full) 0", r"\1 900"))
    for fixture, said in (("workload-tcp", "failed: X"), ("workload-udp", "failed: X"), ("webview", "failed: X")):
        broken(f"{fixture} fails under B", fixture, edit("results.txt", rf"(5 fixtures direct B-auto {fixture}) .*", rf"\1 {said}"))
    broken("a fixture did not run under B", "did not run", drop("results.txt", r"5 fixtures tool B-auto webview "))
    broken("a way did not run", "the fixtures ran on", drop("results.txt", r"5 fixtures tunnel "))
    broken("neither name of one address is answered", "udp-pair: 0", edit("results.txt", r"(direct B-auto udp-pair) 1", r"\1 0"))
    broken("the refused name is not counted", "not counted", edit("results.txt", r"(direct B-auto b .*udp-collision) 10", r"\1 0"))
    broken("the tunnel carries one name of two", "tunnel udp-pair", edit("results.txt", r"(tunnel B-auto udp-pair) 2", r"\1 1"))
    broken("the gate of before: an app's own lookup turns B off", "the gate per lookup",
           edit("results.txt", r"(direct B-auto gate own-lookup \S+ then fetch) 198\.18\.0\.8", r"\1 198.51.100.1"))
    broken("an app's own lookup got B's stand-in", "the gate per lookup",
           edit("results.txt", r"(tunnel B-auto gate own-lookup) \S+", r"\1 198.18.0.3"))
    broken("the app's own lookup failed", "the gate per lookup", edit("results.txt", r"(direct B-auto gate own-lookup) \S+", r"\1 failed"))
    broken("the fetch after it failed", "the gate per lookup",
           edit("results.txt", r"(direct B-auto gate .* 198\.18\.0\.8) ok", r"\1 connect:X"))
    broken("names of IPv6 alone were refused", "IPv6 addresses alone", edit("results.txt", r"(tool B-auto b .*v6only) 0", r"\1 2"))
    broken("the image's apps' own lookups turned B off", "Android's resolver's lookups", edit("results.txt", r"asked 40", "asked 0"))
    broken("B was off for some of them", "Android's resolver's lookups", edit("results.txt", r"off 0 full", "off 7 full"))
    broken("the image's apps did not run on a way", "the image's apps ran direct", drop("results.txt", r"5 auto apps/tool"))
    broken("the image's apps did not run", "the image's apps ran on no way", drop("results.txt", r"5 auto apps/"))
    broken("no app asked by itself", "lookups of their own", edit("results.txt", r"named 12", "named 0"))
    # Experiment 6.
    for event in ("handover", "spare", "kill", "profile"):
        broken(f"a flow met a stand-in lost by the event {event}", "had lost",
               edit("results.txt", rf"(6 {event} B-fetch-on .*unknown) \+0", r"\1 +1"))
    for event in ("handover", "spare"):
        broken(f"the map came empty through the event {event}", "names held before it 3, right after it 0",
               edit("results.txt", rf"(6 {event} B-fetch-on .*after held) 3", r"\1 0"))
    broken("the map stays empty after the event", "at the end 0", edit("results.txt", r"(6 kill B-fetch-on .*end held) 4", r"\1 0"))
    broken("a lookup after the event met a full map", "1 lookups met a full map",
           edit("results.txt", r"(6 profile B-fetch-on .*end held 4 full) 0", r"\1 1"))
    broken("the count was read at the event and not at the end", "events run: handover, kill, profile",
           edit("results.txt", r"(6 spare .*), at the end held .*", r"\1 unknown +0", every))
    def fail_tries(case, tries):
        return edit("fetches.tsv", rf"^({case}\t(?:{tries})\t.*\t)ok(\t\d+\tpong)$", r"\1read:X\2", every)

    broken("the handover fails a try A does not", "of B's tries failed", fail_tries("6\\thandover/B-fetch-on", "9"))
    broken("B is back over 2 s after A", "longest outage 3000", fail_tries("6\\tkill/B-fetch-on", "13|14"))
    broken("B never comes back", "longest outage inf", fail_tries("6\\tprofile/B-fetch-on", "1[5-9]|20"))
    broken("B's tries went by no stand-in", "went by stand-ins",
           edit("fetches.tsv", r"^(6\tspare/B-fetch-on\t.*\t)198\.18\.0\.5\t", r"\g<1>198.51.100.1\t", every))
    broken("an event did not run", "events run", drop("results.txt", r"6 kill "))
    broken("B did not run in an event", "did not run", drop("results.txt", r"6 kill B"))
    broken("B's tries in an event are missing", "did not run", drop("fetches.tsv", r"^6\tkill/B"))
    # Experiment 7.
    broken("a stale stand-in outlives Java's cache", "the tunnel stopped", fail_tries("7\\tB-fetch-on", "13|14|15|16"))
    broken("the stop was never seen", "the stop was not seen",
           edit("fetches.tsv", r"^(7\tB-fetch-on\t.*\t)198\.51\.100\.1\t", r"\g<1>198.18.0.5\t", every))
    broken("experiment 7 did not run under B", "7: A or B", drop("fetches.tsv", r"^7\tB-fetch-on"))
    # Experiment 10.
    broken("the tool does not reconnect", "own connection", edit("results.txt", r"(10 B-fetch-on censored own) open", r"\1 no-answer"))
    broken("another app's name goes plain", "names in plain", edit("results.txt", r"(10 B-fetch-on censored .*plain) tool", r"\1 app,tool"))
    broken("the tool's name goes plain where A's does not", "names in plain", edit("results.txt", r"(10 B-fetch-off first .*plain) none", r"\1 tool"))
    broken("an unlearned name goes plain", "not learned", edit("results.txt", r"(unlearned-censored .*plain) none", r"\1 tool"))
    broken("an unlearned name's connection opens", "not learned", edit("results.txt", r"(unlearned-censored own) \S+", r"\1 open"))
    broken("the unlearned case did not run", "not learned", drop("results.txt", r"unlearned-censored"))
    broken("a case did not run", "did not run", drop("results.txt", r"10 B-fetch-on process"))
    broken("the design did not run", "modes run", drop("results.txt", r"10 B-fetch-on "))
    broken("A itself did not open", "A's own connection opened in 4", edit("results.txt", r"(10 A first own) open", r"\1 no-answer"))
    # Experiment 11.
    broken("the full map passes the budget", "of 36 MB", lambda files: None, release_kb=35400)
    broken("the full map passes the budget where the huge pages are not read", "of 36 MB", edit("env.tsv", "never", "-"),
           release_kb=35400)
    always = good_run()
    always["env.tsv"][1] = "huge_pages\talways"
    out = verdicts(always, ["11-memory"], release_kb=35400)
    expect(f"with huge pages always the sum is said, not judged: {out.lines}",
           not out.failed and any("OVER (huge pages always: reported, not judged" in line for line in out.lines))
    broken("no release build was measured", "no release build", lambda files: None, release_kb=None)
    broken("the map was not full", "each with a full map", edit("memory.tsv", r"\t18432$", "\t18431", every))
    broken("a cycle's read is missing", "11: ", edit("memory.tsv", r"(3\t18432\t)\d+", r"\1-"))
    broken("too few cycles", "2 cycles", drop("memory.tsv", r"^[345]\t"))
    more = edit("cpu.tsv", r"(download\tB-auto\t)6(\d)", r"\g<1>7\2", every)
    broken("B's download takes more CPU", "11 cpu download: B 71", more)
    broken("a CPU try of B's was not answered", "11 cpu connections, B-auto: 1 of 1800 tries not answered",
           edit("cpu.tsv", r"(connections\tB-auto\t\d+\t)300", r"\g<1>299"))
    broken("one of A's", "11 cpu download, A: 1 of 1800 tries not answered (B off", edit("cpu.tsv", r"(download\tA\t\d+\t)300", r"\g<1>299"))
    lost = good_run()
    lost["fetches.tsv"].append("\t".join(["11", "cpu/download/A", "3", "cpu1-a.warm.b-lab.test", "8790", "198.51.100.1", "1", "1", "2",
                                          "30120", "read:SocketTimeoutException", "654321", "bytes 41000000"]))
    out = verdicts(lost, ["11-cpu"])
    expect(f"how a lost try failed is said: {out.lines}",
           any("read:SocketTimeoutException after 30120 ms, bytes 41000000" in line for line in out.lines))
    broken("too few rounds to show a rise", "or a rise could not show", drop("cpu.tsv", r"^[3456]\t"))
    broken("the CPU part did not run", "11 cpu: not run", lambda files: files.update({"cpu.tsv": []}))
    # A rise under 5 % is no failure, however steady, and one cycle over the budget is said and not failed.
    steady = good_run()
    steady["cpu.tsv"] = [re.sub(r"(B-auto\t)6(\d)(\t3)", lambda m: f"{m[1]}{int('6' + m[2]) + 2}{m[3]}", line) for line in steady["cpu.tsv"]]
    out = verdicts(steady, ["11-cpu"])
    expect(f"a rise of 3 % passes: {out.lines}", not out.failed)
    one = good_run()
    one["memory.tsv"] = [re.sub(r"^(5\t18432\t)\d+", r"\g<1>49000", line) for line in one["memory.tsv"]]
    out = verdicts(one, ["11-memory"])
    expect(f"one cycle over is said: {out.lines}", not out.failed and any("1 of 5 cycles would pass" in line for line in out.lines))
    expect("the budget is network-memory.sh's", budget_mb() == 36)
    if failures:
        print("b_check.py's self-test failed:", *failures, sep="\n  ", file=sys.stderr)
        return 1
    print("b_check.py: every expectation of option B's runs holds on a good run and fails when it is broken")
    return 0


def main(args):
    parser = argparse.ArgumentParser(description="Judges a run of lab/android10-dns/b-run.sh by option B's criteria.")
    parser.add_argument("folders", nargs="*")
    parser.add_argument("--expect", default="")
    parser.add_argument("--release", default="")
    parser.add_argument("--ways", default=",".join(WAYS))
    parser.add_argument("--self-test", action="store_true")
    asked = parser.parse_args(args)
    if asked.self_test:
        return self_test()
    expected = [e for e in asked.expect.split(",") if e]
    ways = asked.ways.split(",")
    if not set(ways) <= set(WAYS):
        parser.error(f"--ways takes some of {','.join(WAYS)}")
    if not asked.folders or not expected or not set(expected) <= set(EXPERIMENTS):
        parser.error(f"a run's folder and --expect with some of {','.join(EXPERIMENTS)} are needed")
    missing = [folder for folder in asked.folders if not os.path.isdir(folder)]
    if missing:
        print(f"no such run: {', '.join(missing)}", file=sys.stderr)
        return 2
    out = check(Run(asked.folders), expected, release_alone(asked.release), budget_mb(), ways)
    print("\n".join(out.lines))
    print("option B's criteria: " + ("NOT all met" if out.failed else "all met"))
    return 3 if out.failed else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
