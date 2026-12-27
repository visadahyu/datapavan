#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The network part's memory (W9 part 4, docs/network-memory.md): reads `dumpsys meminfo` of Datapavan Advanced's
network process, sums a run's cycles into medians and spreads, gates them against the budget and the baseline kept
beside the scripts, and compares two APKs measured in turn (A B B A) with an exact rank-sum test.

    python3 -I scripts/network-memory.py read DUMP
        `MEASURE KB` lines: the footprint (Private Dirty + SwapPss Dirty of the TOTAL line), PSS, Private Dirty and
        Clean, SwapPss Dirty, RSS, and the App Summary's parts (PSS)
    python3 -I scripts/network-memory.py held DUMP
        the Java heap's rows in KB on one line: `held` (its Private Dirty beyond its Heap Size), `dirty`, `size`, `alloc`,
        `los` and `regions` (-1 where the dump details neither); `none` where it has no Dalvik Heap row to read
    python3 -I scripts/network-memory.py look RUN CYCLE SECONDS DUMP --bound-s S
        one look of the wait at `open`: DUMP's Java heap added to RUN's open-heap.tsv with the decision, which is
        printed first (`wait`, `settled`, `steady`, `bound` or `none`; below), then what the run's output says, if anything
    python3 -I scripts/network-memory.py quiet RUN CYCLE POINT REOPENED SECONDS THREADS --reopen N
        one look of the wait before the reads at `alone` and `after`: the network process's thread names (THREADS, one a
        line) counted into RUN's quiet.tsv with the decision, which is printed first (`quiet`, `wait`, `again`, `bound` or
        `none`; below), then what the run's output says, if anything
    python3 -I scripts/network-memory.py report RUN
        a run's medians, spreads and parts as Markdown, for the job summary
    python3 -I scripts/network-memory.py summary RUN
        a run's `point measure n median min max mad` rows, tab-separated
    python3 -I scripts/network-memory.py rerun RUN
        the run's screen-open bursts (below), at most two, moved from cycles.tsv to reruns.tsv and said in reruns.txt;
        prints the numbers of the cycles to run in their place, each kept whatever it reads
    python3 -I scripts/network-memory.py gate RUN --baseline FILE --budget-mb MB --load-slack-pct PCT
        the verdicts; fails on the budget, the return after the load, a rise over the baseline, or an environment
        value that could not be read; a baseline of another image, emulator or device reads "baseline not compared"
    python3 -I scripts/network-memory.py compare RUN_A RUN_B
        the relative gate of B against A, cycle by cycle (below); fails when B is higher
    python3 -I scripts/network-memory.py baseline RUN... --commit COMMIT
        the baseline's rows from at least ten runs of one commit on one image
    python3 -I scripts/network-memory.py --self-test

A RUN is a directory that scripts/verify-network-release.sh or scripts/network-memory.sh wrote: `cycles.tsv` (`cycle
point measure kb`) and `env.tsv` (`key value`: the commit, the image's fingerprint, the emulator's version (from the
emulator's source.properties, else `emulator -version`), with the first lines of both as `emulator_said` when the
version could not be read, and the device's memory and screen). All values are KB, as dumpsys gives them.

The points: `open` the network screen open, 5 s after it showed "Turn off" and once its Java heap has settled (`look`,
BH1): it holds no more than 2 MB beyond its own size, or what it holds fell less than 1 MB in 4 s, or 60 s have passed;
each look goes to open-heap.tsv, the report lists them and the verdicts say them; `alone` the service alone, 60 s after the
screen closed, the audit's screen in front; `load` 5 s after a fixed workload, with "Now" open; `after` 60 s after
"Now" and the network screen closed, once the workload ended; `trim` 10 s after a forced `am send-trim-memory
RUNNING_LOW`, reported apart and never gated.

The wait before `alone` and `after` (2026-12-26, docs/network-memory.md, "A name asked before the read"): a name that an
app asks goes through the network part's resolver, whose threads (RESOLVER_THREAD) live RESOLVER_THREAD_S after their
last exchange, with a TLS connection and what its handshake left: 1.5 to 2 MB, gone or collected later. A read that
found them took a second state of the same process. The app gives its freed pages back GIVE_BACK_S after its screens
closed. So with none of the threads the process is `quiet` and is read; with some, until GIVE_BACK_S past the threads'
life, it may be that their last exchange ended before the give-back: `wait`; from then on an exchange came after it, and
what it left is not collected: `again`, the screen is opened and closed once more, as a user does, and the read comes 60 s
after that; `bound` when that was done N times, or REOPEN_RUN times in the run: read as it is, and said. No cycle is left out, and nothing is read
without its wait on record: a list with no thread is `none`, a defect of the reading.

The baseline's rule (the audit of 2026-12-02, findings 1 and 6): a median of the footprint more than max(10 %, 3 x MAD)
over the baseline fails, the MAD (unscaled) taken from the ten or more runs that set it; one as far below it says to
lower it. A baseline taken on another image, emulator or device is not compared, and the verdicts say so ("baseline
not compared"); an environment value that could not be read fails, since then nothing says which (the review of
2026-12-03, critical 1).

A screen-open burst: a cycle whose footprint at `open` reads more than 1.5 times the run's median at `alone`, and whose
Java heap still held more than OPEN_HELD_KB beyond its size when the wait at `open` ended (by the ratio alone where no
look was kept). In 6 of the baseline's 50 cycles the screen's start held about 30 MB more of freed Java heap (57 to 63 MB
against 27 to 29); the open/alone ratio was 1.0 to 1.2 otherwise and 2.2 or more in a burst. Since the app gives its freed
pages back (2026-12-19) `alone` is 8 MB lower and every ordinary cycle's ratio is 1.48 to 1.61 on Android 15: by the ratio
alone two ordinary cycles were run again in each of 29 runs (2026-12-26). A run on an emulator runs each burst's cycle
once again, at most two (`rerun`), so that three bursts in five cycles do not move the median at `open` over its budget
(about 1 run in 100 before). The run's median at `alone` is the reference, not its other cycles' median at `open`,
which three bursts of five make a burst itself.

The relative gate (`compare`, the review of 2026-12-03, major 2): at `open`, `alone` and `after`, B's footprint against
A's by an exact one-sided rank-sum (Mann-Whitney) p-value over every split of the pooled cycles, ties at mid-ranks,
adjusted for the three points by Holm's method; a point fails when its adjusted p is at most 0.05 and B's median is at
least 5 % over A's, half the 10 % rise the gate is built to catch, so that an offset under 5 % of a block's own (a fresh
install, the emulator's state) never fails it.
At `open` each side's bursts are left out, unless that would leave fewer than half its cycles (a rise that most cycles
show is a rise). `load` is reported and not gated here: its cycles spread too widely (SD about 2 MB) to catch a 10 %
rise in 9 runs of 10 with five cycles a block, and the same release's check gates it against the baseline.
"""
import contextlib
import functools
import io
import math
import os
import re
import statistics
import sys
import tempfile

POINTS = ["open", "alone", "load", "after", "trim"]
GATED_POINTS = ["open", "alone", "load", "after"]
BUDGETED_POINTS = ["open", "alone"]
# The budget at `open` is gated on CI's image alone, the image the baseline was taken on and the budget was set on (the
# maintainer, 2026-12-09, «فقط تصویر CI»); on another image it is reported. The screen-open point reads how the runtime
# keeps the screen's pages, which differs by Android version: on Android 11 ART held 24.8 MB of the Java heap's pages
# dirty for a heap of 12 MB, about 6 MB of it live, as on 10 and 17 (F.2, 2026-12-09), read at 5 s, before ART gave them
# back (by 7 s, BH1). `alone`, the service's own
# lasting memory, is gated on every image. Without a baseline, which image is CI's is not known, and both are gated.
IMAGE_BUDGETED_POINTS = ["open"]
MEASURES = [
    "footprint", "pss", "private_dirty", "private_clean", "swappss_dirty", "rss",
    "java_heap", "native_heap", "code", "stack", "graphics", "private_other", "system",
]
PARTS = {
    "Java Heap": "java_heap", "Native Heap": "native_heap", "Code": "code", "Stack": "stack",
    "Graphics": "graphics", "Private Other": "private_other", "System": "system",
}
BASELINE_MEASURES = ["footprint", "pss"]
BASELINE_RISE = 0.10
BASELINE_MADS = 3
ENV_KEYS = ["fingerprint", "emulator", "device"]
# What a value of env.tsv that was read looks like; anything else ("unknown", nothing) was not read.
ENV_FORMS = {
    "fingerprint": r"^[^/\s]+/[^/\s]+/[^/\s]+:\S+$",
    "emulator": r"^(none|\d+(\.\d+)+ \(build_id \d+\))$",
    "device": r"^\d+ MB, \d+x\d+, \d+ dpi$",
}
BURST_RATIO = 1.5
BURST_RERUNS = 2
# The wait at `open` (BH1, docs/network-memory.md, "The wait at `open`"): it ends when the Java heap holds no more than
# OPEN_HELD_KB beyond its size, above every heap read without a burst on Android 11, 15 and 17 (0 or under, about -7 MB
# on 15) and under every burst (12.6 MB or more on Android 11, 21.9 or more on 15); or when what it holds fell less than
# OPEN_STEADY_KB in OPEN_STEADY_S or more, at the third look at the earliest: a heap that holds pages ART does not give
# back with the screen open, none seen yet; or at the shell's bound (60 s). It warns, never fails, past OPEN_WARN_S
# (every wait measured ended by 7 s) or when the first look held more than OPEN_WARN_FIRST_KB (a burst held 22 to 24 MB).
OPEN_HELD_KB = 2048
OPEN_STEADY_KB = 1024
OPEN_STEADY_S = 4
OPEN_WARN_S = 15
OPEN_WARN_FIRST_KB = 30 * 1024
# The wait before `alone` and `after`: the resolver's pool (Exchanger.kt: a cached pool, whose threads end 60 s after their
# last work), and when the app gives its freed pages back once its screens closed (FreedPages.AFTER_MS). The shell's
# self-test holds both to the app's code.
RESOLVER_THREAD = "network-dns"
RESOLVER_THREAD_S = 60
GIVE_BACK_S = 5
QUIET_POINTS = ["alone", "after"]
# The most times a run opens and closes the screen again, about 70 s each: threads that never ended would otherwise take the
# activity shard past its time, with no verdict at all.
REOPEN_RUN = 6
COMPARE_POINTS = ["open", "alone", "after"]
COMPARE_ALPHA = 0.05
COMPARE_FLOOR = 0.05


def read(text):
    """The measures of one `dumpsys meminfo` of one process, in KB."""
    lines = text.replace("\r", "").split("\n")
    names = None
    total = None
    for i, line in enumerate(lines):
        if names is None and re.match(r"^\s+-{4,}(\s+-{4,})+\s*$", line) and i >= 2:
            top, bottom = lines[i - 2].split(), lines[i - 1].split()
            if len(top) == len(bottom):
                names = [f"{a} {b}" for a, b in zip(top, bottom)]
        elif names is not None and total is None:
            found = re.match(r"^\s*TOTAL\s+(\d[\d\s]*)$", line)
            if found:
                total = [int(v) for v in found.group(1).split()]
    if names is None or total is None:
        raise ValueError("no table with a TOTAL line in the dump")
    columns = dict(zip(names, total))
    if "Private Dirty" not in columns:
        raise ValueError(f"the TOTAL line has no Private Dirty column: {names}")
    swap = columns.get("SwapPss Dirty", columns.get("Swap Dirty", 0))
    out = {
        "footprint": columns["Private Dirty"] + swap,
        "pss": columns.get("Pss Total"),
        "private_dirty": columns["Private Dirty"],
        "private_clean": columns.get("Private Clean"),
        "swappss_dirty": swap,
        "rss": columns.get("Rss Total"),
    }
    summary = "\n".join(lines)
    for label, key in PARTS.items():
        found = re.search(rf"^\s*{label}:\s+(\d+)", summary, re.M)
        if found:
            out[key] = int(found.group(1))
    found = re.search(r"TOTAL PSS:\s+(\d+)", summary)
    if found:
        out["pss"] = int(found.group(1))
    found = re.search(r"TOTAL RSS:\s+(\d+)", summary)
    if found and out["rss"] is None:
        out["rss"] = int(found.group(1))
    if out["pss"] is None:
        raise ValueError("no PSS in the dump")
    return {k: v for k, v in out.items() if v is not None}


def heap_held(text):
    """The Java heap's rows of one `dumpsys meminfo`, in KB: `held`, its Private Dirty less its Heap Size, which is the
    pages of the Java heap dirty beyond the heap's own size, freed by the collector and not yet given back, when it is
    over 0, and how far under its size the dirty pages are when it is under 0 (a settled heap on Android 15 reads about
    -7 MB); `dirty`, `size` and `alloc`, the Dalvik Heap row's Private Dirty, Heap Size and Heap Alloc; and `los` and
    `regions`, the Private Dirty of its large-object space and of its regions (`.LOS` and `.Heap`, where the dump details
    them, -1 where not). Every value is read by the column's name in the table's header, as `-d` and `-a` print
    different columns. None where the dump has no Dalvik Heap row with those columns (an Android that prints none)."""
    lines = text.replace("\r", "").split("\n")
    names = None
    row = None
    details = {}
    for i, line in enumerate(lines):
        if names is None and re.match(r"^\s+-{4,}(\s+-{4,})+\s*$", line) and i >= 2:
            top, bottom = lines[i - 2].split(), lines[i - 1].split()
            if len(top) == len(bottom):
                names = [f"{a} {b}" for a, b in zip(top, bottom)]
            continue
        if names is None:
            continue
        found = re.match(r"^\s*Dalvik Heap\s+(\d[\d\s]*)$", line)
        if row is None and found:
            row = dict(zip(names, (int(v) for v in found.group(1).split())))
            continue
        found = re.match(r"^\s*\.(LOS|Heap)\s+(\d[\d\s]*)$", line)
        if found:
            detail = dict(zip(names, (int(v) for v in found.group(2).split())))
            if "Private Dirty" in detail:
                details[found.group(1)] = detail["Private Dirty"]
    if row is None or not {"Private Dirty", "Heap Size", "Heap Alloc"} <= row.keys():
        return None
    return {
        "held": row["Private Dirty"] - row["Heap Size"],
        "dirty": row["Private Dirty"],
        "size": row["Heap Size"],
        "alloc": row["Heap Alloc"],
        "los": details.get("LOS", -1),
        "regions": details.get("Heap", -1),
    }


def detail(kb):
    """A row of the Java heap's detail in MB, or "" where the dump details none (-1)."""
    return "" if kb == -1 else mb(kb)


def parse_held(said):
    """The `key value` pairs `held` prints, as a dict of ints; None for `none`."""
    if said.strip() == "none":
        return None
    words = said.split()
    return {k: int(v) for k, v in zip(words[::2], words[1::2])}


def load_looks(run):
    """The looks of the wait at `open` (open-heap.tsv): {cycle: [(seconds, heap or None, decision), ...]}, in order. A
    row of a run before the decision column (BH1's first three runs) has the decision ""."""
    looks = {}
    path = os.path.join(run, "open-heap.tsv")
    if not os.path.exists(path):
        return looks
    with open(path, encoding="utf-8") as f:
        for line in f:
            cells = line.rstrip("\n").split("\t")
            if len(cells) < 3 or not cells[0].isdigit():
                continue
            looks.setdefault(int(cells[0]), []).append(
                (int(cells[1]), parse_held(cells[2]), cells[3] if len(cells) > 3 else ""))
    return looks


def decide(looks, bound_s):
    """Whether the wait at `open` ends after its latest look, and why, from the cycle's looks so far, [(seconds, held KB
    or None), ...]: "settled" when the heap holds no more than OPEN_HELD_KB beyond its size; "steady" when its held
    pages fell less than OPEN_STEADY_KB since the latest look at least OPEN_STEADY_S before (pages that ART does not
    give back with the screen open); "bound" at bound_s from the screen's start; "none" for a dump with no
    Java heap's row; otherwise "wait"."""
    t, held = looks[-1]
    if held is None:
        return "none"
    if held <= OPEN_HELD_KB:
        return "settled"
    earlier = [h for s, h in looks[:-1] if t - s >= OPEN_STEADY_S and h is not None]
    if earlier and earlier[-1] - held < OPEN_STEADY_KB:
        return "steady"
    if t >= bound_s:
        return "bound"
    return "wait"


def look(run, cycle, seconds, dump, bound_s):
    """One look of the wait at `open` in cycle `cycle`, `seconds` from the screen's start: the dump's Java heap added to
    open-heap.tsv with the decision (`decide`), which is returned with a line for the run's output, or "" where there is
    nothing to say (a heap settled at its first look, or a wait that goes on)."""
    with open(dump, encoding="utf-8", errors="replace") as f:
        heap = heap_held(f.read())
    before = [(s, h["held"] if h else None) for s, h, _ in load_looks(run).get(cycle, [])]
    decision = decide(before + [(seconds, heap["held"] if heap else None)], bound_s)
    said = "none" if heap is None else " ".join(f"{k} {v}" for k, v in heap.items())
    with open(os.path.join(run, "open-heap.tsv"), "a", encoding="utf-8") as f:
        f.write(f"{cycle}\t{seconds}\t{said}\t{decision}\n")
    first = load_looks(run)[cycle][0]
    first_s, first_heap = first[0], first[1]
    if decision == "none":
        line = f"cycle {cycle}, open: the dump at {seconds} s gives no Java heap's row to read"
    elif decision == "settled" and first_s == seconds:
        line = ""
    elif decision == "settled":
        line = (f"cycle {cycle}, open: waited {seconds} s from the screen's start for the Java heap to give back the "
                f"pages it freed: {mb(first_heap['held'])} MB held beyond its size at {first_s} s (large objects "
                f"{detail(first_heap['los']) or '-'} MB, regions {detail(first_heap['regions']) or '-'} MB dirty), "
                f"{mb(heap['held'])} MB now")
    elif decision == "steady":
        line = (f"cycle {cycle}, open: the Java heap held {mb(first_heap['held'])} MB beyond its size at {first_s} s and "
                f"{mb(heap['held'])} MB at {seconds} s, less than {mb(OPEN_STEADY_KB)} MB fewer in {OPEN_STEADY_S} s: "
                f"settled as it is, read now")
    elif decision == "bound":
        line = (f"cycle {cycle}, open: the Java heap still held {mb(heap['held'])} MB beyond its size {seconds} s from "
                f"the screen's start, the wait's bound: read as it is")
    else:
        line = ""
    return decision, line


def thread_counts(text):
    """How many of the resolver's threads, and how many threads in all, a list of thread names holds, one a line."""
    names = [line.strip() for line in text.replace("\r", "").split("\n") if line.strip()]
    return names.count(RESOLVER_THREAD), len(names)


def decide_quiet(resolver, threads, seconds, reopened, reopen, in_run=0):
    """Whether the read at `alone` or `after` comes now, `seconds` after the screen closed (the top of this file); `in_run`,
    how many times this run opened the screen again so far, at any point."""
    if not threads:
        return "none"
    if not resolver:
        return "quiet"
    if seconds < RESOLVER_THREAD_S + GIVE_BACK_S:
        return "wait"
    return "again" if reopened < reopen and in_run < REOPEN_RUN else "bound"


def load_quiet(run):
    """The looks before the reads (quiet.tsv): {(cycle, point): [(reopened, seconds, resolver, threads, decision), ...]}."""
    looks = {}
    path = os.path.join(run, "quiet.tsv")
    if not os.path.exists(path):
        return looks
    with open(path, encoding="utf-8") as f:
        for line in f:
            cells = line.rstrip("\n").split("\t")
            if len(cells) == 7:
                looks.setdefault((int(cells[0]), cells[1]), []).append((*map(int, cells[2:6]), cells[6]))
    return looks


def quiet(run, cycle, point, reopened, seconds, names, reopen):
    """One look of the wait before the read at `point`: kept in quiet.tsv with its decision, returned with a line for the
    run's output, or "" where there is nothing to say."""
    with open(names, encoding="utf-8", errors="replace") as f:
        resolver, threads = thread_counts(f.read())
    looks = load_quiet(run)
    in_run = sum(row[4] == "again" for rows in looks.values() for row in rows)
    decision = decide_quiet(resolver, threads, seconds, reopened, reopen, in_run)
    before = looks.get((cycle, point), [])
    with open(os.path.join(run, "quiet.tsv"), "a", encoding="utf-8") as f:
        f.write(f"{cycle}\t{point}\t{reopened}\t{seconds}\t{resolver}\t{threads}\t{decision}\n")
    at = f"cycle {cycle}, {point}"
    if decision == "none":
        return decision, f"{at}: no thread of the network process could be read"
    if decision == "again":
        return decision, (f"{at}: {resolver} of the resolver's threads {seconds} s after the screen closed: a name was asked "
                          f"since the app gave its pages back; the screen is opened and closed again, and read 60 s later")
    if decision == "bound":
        return decision, (f"{at}: {resolver} of the resolver's threads still, after {reopened} more times of opening and "
                          f"closing the screen: read as it is")
    if decision == "quiet" and before and before[-1][4] == "wait":
        return decision, f"{at}: read {seconds} s after the screen closed, once the resolver's threads had ended"
    return decision, ""


def quiet_lines(looks, seen_at_open=None):
    """The verdicts' lines on the wait before `alone` and `after`: an `info` line, a `warn` for each read taken with the
    resolver's threads there, a FAIL where no thread could be read; and a `warn` when no look at `open`, where the start's
    own work has just run on them, saw one (`seen_at_open`, by cycle): the wait is then blind."""
    if not looks:
        return []
    out, waited = [], []
    for (cycle, point), rows in sorted(looks.items()):
        reopened, seconds, resolver, _, decision = rows[-1]
        if decision == "none":
            out.append(f"FAIL: no thread of the network process could be read at {point} of cycle {cycle}: the wait before "
                       f"the read could not look, a defect of the reading")
        elif decision != "quiet":
            out.append(f"warn: cycle {cycle}'s read at {point} was taken with {resolver} of the resolver's threads there, after "
                       f"{reopened} more times of opening and closing the screen: names were asked all along, or the threads "
                       f"no longer end")
        if len(rows) > 1:
            waited.append(f"{cycle} at {point} ({'the screen opened again ' + str(reopened) + ' times, ' if reopened else ''}"
                          f"{decision} at {seconds} s)")
    if seen_at_open and not any(seen_at_open.values()):
        out.append(f"warn: no thread named {RESOLVER_THREAD} at open in any of {len(seen_at_open)} cycles, where the start's own work "
                   f"runs on them: the wait before alone and after cannot see the resolver's threads")
    out.insert(0, f"info: the reads at alone and after waited for the resolver's threads in {len(waited)} of {len(looks)}: "
                  f"{'; '.join(waited) if waited else 'none'}")
    return out


def threads_at(run, point):
    """The resolver's threads in the thread names kept at `point` (dumps/cycle<N>-<point>.threads), by cycle."""
    out = {}
    folder = os.path.join(run, "dumps")
    for name in sorted(os.listdir(folder)) if os.path.isdir(folder) else []:
        found = re.match(rf"^cycle(\d+)-{point}\.threads$", name)
        if found:
            with open(os.path.join(folder, name), encoding="utf-8", errors="replace") as f:
                out[int(found.group(1))] = thread_counts(f.read())[0]
    return out


def wait_lines(looks):
    """The verdicts' lines on the wait at `open`: an `info` line on how it went, a `warn` line for each wait past
    OPEN_WARN_S or first look over OPEN_WARN_FIRST_KB (never on how many cycles waited, which CI's bursts of 2026-12-13
    would have failed), and a FAIL for a look whose dump had no Java heap's row (a defect of the reading)."""
    if not looks:
        return []
    out, waited = [], []
    for cycle, rows in sorted(looks.items()):
        first_s, first_heap, _ = rows[0]
        last_s, last_heap, decision = rows[-1]
        if any(h is None for _, h, _ in rows):
            out.append(f"FAIL: cycle {cycle}'s dump at open gave no Java heap's row: the wait at open could not look, a "
                       f"defect of the reading")
            continue
        if len(rows) > 1:
            waited.append(f"{cycle} ({mb(first_heap['held'])} MB held at {first_s} s, {decision or 'ended'} at {last_s} s"
                          f" with {mb(last_heap['held'])} MB)")
        if last_s > OPEN_WARN_S:
            out.append(f"warn: cycle {cycle}'s read at open waited until {last_s} s from the screen's start, past "
                       f"{OPEN_WARN_S} s ({decision or 'ended'}, {mb(last_heap['held'])} MB held beyond the Java heap's "
                       f"size): the screen's start frees what ART gives back later than it did")
        if first_heap["held"] > OPEN_WARN_FIRST_KB:
            out.append(f"warn: cycle {cycle}'s Java heap held {mb(first_heap['held'])} MB beyond its size at its first "
                       f"look at open, more than {mb(OPEN_WARN_FIRST_KB)} MB: the screen's start frees more than it did")
    said = "; ".join(waited) if waited else "none"
    out.insert(0, f"info: the read at open waited for the Java heap in {len(waited)} of {len(looks)} cycles: {said}")
    return out


def mad(values):
    middle = statistics.median(values)
    return statistics.median(abs(v - middle) for v in values)


def load_run(run):
    cycles = {}
    with open(os.path.join(run, "cycles.tsv"), encoding="utf-8") as f:
        for line in f:
            if not line.strip() or line.startswith("#"):
                continue
            cycle, point, measure, kb = line.rstrip("\n").split("\t")
            cycles.setdefault((point, measure), {})[int(cycle)] = int(kb)
    env = {}
    path = os.path.join(run, "env.tsv")
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            for line in f:
                if "\t" in line:
                    key, value = line.rstrip("\n").split("\t", 1)
                    env[key] = value
    return cycles, env


def summarise(cycles):
    rows = {}
    for (point, measure), by_cycle in cycles.items():
        values = list(by_cycle.values())
        rows[(point, measure)] = {
            "n": len(values), "median": statistics.median(values), "min": min(values), "max": max(values),
            "mad": mad(values),
        }
    return rows


def mb(kb):
    return f"{kb / 1024:.1f}"


def summary_rows(run):
    cycles, _ = load_run(run)
    rows = summarise(cycles)
    out = []
    for point in POINTS:
        for measure in MEASURES:
            row = rows.get((point, measure))
            if row:
                out.append("\t".join([point, measure] + [f"{row[k]:g}" for k in ("n", "median", "min", "max", "mad")]))
    return "\n".join(out)


def report(run):
    cycles, env = load_run(run)
    rows = summarise(cycles)
    lines = ["### The network part's memory", ""]
    for key in ["commit", "apk", "fingerprint", "emulator", "device", "audit"]:
        if key in env:
            lines.append(f"- {key}: `{env[key]}`")
    lines += ["", "Medians across cycles in MB, the range in brackets; the footprint is Private Dirty + SwapPss Dirty.", ""]
    shown = ["footprint", "pss", "private_clean", "rss", "swappss_dirty"]
    lines.append("| Point | n | " + " | ".join(shown) + " |")
    lines.append("|---|---|" + "---|" * len(shown))
    for point in POINTS:
        if (point, "footprint") not in rows:
            continue
        cells = []
        for measure in shown:
            row = rows.get((point, measure))
            cells.append(f"{mb(row['median'])} ({mb(row['min'])}-{mb(row['max'])})" if row else "")
        label = point + (" (forced, not gated)" if point == "trim" else "")
        lines.append(f"| {label} | {rows[(point, 'footprint')]['n']} | " + " | ".join(cells) + " |")
    parts = [PARTS[k] for k in PARTS]
    lines += ["", "The App Summary's parts (PSS), medians in MB:", ""]
    lines.append("| Point | " + " | ".join(parts) + " |")
    lines.append("|---|" + "---|" * len(parts))
    for point in POINTS:
        if (point, "footprint") not in rows:
            continue
        lines.append(f"| {point} | " + " | ".join(
            mb(rows[(point, p)]["median"]) if (point, p) in rows else "" for p in parts) + " |")
    looks = load_looks(run)
    if looks:
        lines += ["", "The read at `open`: the Java heap's pages beyond its size (Private Dirty less Heap Size; under 0, "
                  "how far under it), in MB, at the first look and at the read, seconds from the screen's start, every "
                  "cycle run (open-heap.tsv):", ""]
        lines.append("| Cycle | First look | Held | Large objects | Regions | Read at | Held | Ended |")
        lines.append("|---|---|---|---|---|---|---|---|")
        for cycle, rows_of in sorted(looks.items()):
            (first_s, first, _), (last_s, last, decision) = rows_of[0], rows_of[-1]
            if first is None or last is None:
                lines.append(f"| {cycle} | {first_s} s | no Java heap's row | | | {last_s} s | | {decision or 'none'} |")
                continue
            lines.append(f"| {cycle} | {first_s} s | {mb(first['held'])} | {detail(first['los'])} | {detail(first['regions'])} | "
                         f"{last_s} s | {mb(last['held'])} | {decision or '-'} |")
    quiets = load_quiet(run)
    if quiets:
        lines += ["", f"The reads at `alone` and `after`: the resolver's threads (`{RESOLVER_THREAD}`) and all threads of the network "
                  "process at the first look and at the read, seconds from the screen's last close (quiet.tsv; the names in "
                  "dumps/):", ""]
        lines.append("| Cycle | Point | First look | Read at | Screen opened again | Ended |")
        lines.append("|---|---|---|---|---|---|")
        for (cycle, point), rows_of in sorted(quiets.items()):
            first, last = rows_of[0], rows_of[-1]
            lines.append(f"| {cycle} | {point} | {first[2]} of {first[3]}, {first[1]} s | {last[2]} of {last[3]}, {last[1]} s | "
                         f"{last[0]} | {last[4]} |")
    return "\n".join(lines)


def read_baseline(path):
    rows = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            if not line.strip() or line.startswith("#"):
                continue
            cells = line.rstrip("\n").split("\t")
            if cells[0] == "point":
                continue
            point, measure, value, spread, runs, commit, fingerprint, emulator, device = cells
            rows[(point, measure)] = {
                "value": float(value), "mad": float(spread), "runs": int(runs), "commit": commit,
                "fingerprint": fingerprint, "emulator": emulator, "device": device,
            }
    return rows


def bursts(cycles, looks=None):
    """The cycles whose footprint at `open` reads more than BURST_RATIO times the run's median at `alone`, the highest
    first, less those whose Java heap held nothing when the wait at `open` ended (`looks`, load_looks): the screen-open
    bursts (the top of this file)."""
    opened = cycles.get(("open", "footprint"), {})
    alone = list(cycles.get(("alone", "footprint"), {}).values())
    if not alone:
        return []
    bound = BURST_RATIO * statistics.median(alone)
    last = {c: rows[-1][1] for c, rows in (looks or {}).items()}
    settled = {c for c, heap in last.items() if heap is not None and heap["held"] <= OPEN_HELD_KB}
    return sorted((c for c, kb in opened.items() if kb > bound and c not in settled), key=lambda c: -opened[c])


def rerun(run):
    """Moves the run's bursts, at most BURST_RERUNS, from cycles.tsv to reruns.tsv, with a line each in reruns.txt; returns
    the numbers of the cycles to run in their place."""
    cycles, _ = load_run(run)
    chosen = bursts(cycles, load_looks(run))[:BURST_RERUNS]
    if not chosen:
        return []
    path = os.path.join(run, "cycles.tsv")
    with open(path, encoding="utf-8") as f:
        lines = f.readlines()
    moved = [line for line in lines if line.split("\t")[0].strip() in {str(c) for c in chosen}]
    kept = [line for line in lines if line not in moved]
    numbers = [int(line.split("\t")[0]) for line in lines if line.split("\t")[0].strip().isdigit()]
    old = os.path.join(run, "reruns.tsv")
    if os.path.exists(old):
        with open(old, encoding="utf-8") as f:
            numbers += [int(line.split("\t")[0]) for line in f if line.split("\t")[0].strip().isdigit()]
    first = max(numbers) + 1
    again = list(range(first, first + len(chosen)))
    with open(old, "a", encoding="utf-8") as f:
        f.writelines(moved)
    with open(path + ".new", "w", encoding="utf-8") as f:
        f.writelines(kept)
    os.replace(path + ".new", path)
    median = statistics.median(cycles[("alone", "footprint")].values())
    with open(os.path.join(run, "reruns.txt"), "a", encoding="utf-8") as f:
        for burst, new in zip(chosen, again):
            f.write(f"cycle {burst}'s footprint at open read {mb(cycles[('open', 'footprint')][burst])} MB, more than "
                    f"{BURST_RATIO:g} times the run's median at alone ({mb(median)} MB): a screen-open burst, run once "
                    f"more as cycle {new}, kept whatever it reads\n")
    return again


def unreadable(env):
    """The keys of env.tsv whose values were not read, with what was there."""
    return [(k, env.get(k, "")) for k in ENV_KEYS if not re.match(ENV_FORMS[k], env.get(k, ""))]


def gate(run, baseline_path, budget_mb, load_slack_pct):
    """The verdicts on one run, as lines, and whether it failed."""
    cycles, env = load_run(run)
    baseline = read_baseline(baseline_path) if baseline_path and os.path.exists(baseline_path) else None
    reruns = []
    if os.path.exists(os.path.join(run, "reruns.txt")):
        with open(os.path.join(run, "reruns.txt"), encoding="utf-8") as f:
            reruns = [line.rstrip("\n") for line in f if line.strip()]
    return gate_cycles(cycles, env, baseline, baseline_path, budget_mb, load_slack_pct, reruns, load_looks(run),
                       quiet_lines(load_quiet(run), threads_at(run, "open")))


def gate_cycles(cycles, env, baseline, baseline_path, budget_mb, load_slack_pct, reruns=(), looks=None, quiets=()):
    """The verdicts on one run's cycles, as lines, and whether it failed. A line "note: baseline not compared ..." names
    each reason a footprint's row of the baseline was not compared; the run "holds to its baseline" only without one.
    `looks` are the wait at `open`'s (load_looks), said by wait_lines; `quiets` the lines of the wait before `alone` and
    `after` (quiet_lines)."""
    rows = summarise(cycles)
    out, failed = [f"note: {line}" for line in reruns], False
    waits = wait_lines(looks or {}) + list(quiets)
    out += waits
    failed |= any(line.startswith("FAIL") for line in waits)
    ci_image = baseline.get(("open", "footprint"), {}).get("fingerprint") if baseline else None
    for point in BUDGETED_POINTS:
        row = rows.get((point, "footprint"))
        if row is None:
            out.append(f"FAIL: no footprint at the point {point}")
            failed = True
            continue
        if row["median"] > budget_mb * 1024:
            if point in IMAGE_BUDGETED_POINTS and ci_image is not None and env.get("fingerprint", "") != ci_image:
                out.append(f"note: the footprint at {point}, {mb(row['median'])} MB, is over its budget of {budget_mb} MB, "
                           f"which is gated at {point} on CI's image alone ({ci_image}): reported, not gated")
                continue
            out.append(f"FAIL: the footprint at {point}, {mb(row['median'])} MB, is over its budget of {budget_mb} MB")
            failed = True
        else:
            out.append(f"ok: the footprint at {point}, {mb(row['median'])} MB, is within its budget of {budget_mb} MB")
    before, after = cycles.get(("alone", "footprint"), {}), cycles.get(("after", "footprint"), {})
    paired = [after[c] - before[c] for c in sorted(set(before) & set(after))]
    if paired:
        rise = statistics.median(paired)
        slack = load_slack_pct / 100 * statistics.median(before.values())
        verdict = "ok" if rise <= slack else "FAIL"
        failed |= verdict == "FAIL"
        out.append(f"{verdict}: 60 s after the load the footprint is {mb(rise)} MB over its value before it (the median "
                   f"of {len(paired)} cycles' differences; allowed {mb(slack)} MB, {load_slack_pct:g} % of the value before)")
    elif ("load", "footprint") in rows:
        out.append("FAIL: no pair of a value before and after the load")
        failed = True
    missing = unreadable(env)
    for key, value in missing:
        said = f"; source.properties and `emulator -version` said: {env['emulator_said']}" if key == "emulator" and env.get("emulator_said") else ""
        out.append(f"FAIL: the {key} the run was measured on could not be read ({value or 'nothing'}{said}): the "
                   f"baseline cannot be compared, a defect of the measurement")
        failed = True
    not_compared = {}
    if baseline is None:
        not_compared[f"no baseline at {baseline_path}" if baseline_path else "no baseline given"] = list(GATED_POINTS)
    elif missing:
        not_compared["an environment value could not be read (above)"] = list(GATED_POINTS)
    else:
        for point in GATED_POINTS:
            for measure in BASELINE_MEASURES:
                base, row = baseline.get((point, measure)), rows.get((point, measure))
                name = f"the {measure} at {point}"
                if base is None or row is None:
                    if measure == "footprint":
                        why = "the baseline has no row there" if base is None else "the run has no reads there"
                        not_compared.setdefault(why, []).append(point)
                    continue
                changed = [k for k in ENV_KEYS if env.get(k, "") != base[k]]
                if changed:
                    if measure == "footprint":
                        differ = "; ".join(f"{env.get(k, '')} against {base[k]}" for k in changed)
                        why = (f"the {', '.join(changed)} {'differs' if len(changed) == 1 else 'differ'} from the "
                               f"baseline's ({differ})")
                        not_compared.setdefault(why, []).append(point)
                    continue
                threshold = max(BASELINE_RISE * base["value"], BASELINE_MADS * base["mad"])
                delta = row["median"] - base["value"]
                said = (f"{name}, {mb(row['median'])} MB, against the baseline's {mb(base['value'])} MB "
                        f"({'+' if delta >= 0 else '-'}{mb(abs(delta))} MB; the threshold {mb(threshold)} MB)")
                if measure != "footprint":
                    out.append(f"info: {said}")
                elif delta > threshold:
                    out.append(f"FAIL: {said} rose over the baseline")
                    failed = True
                elif -delta > threshold:
                    out.append(f"note: {said} sits clearly below the baseline: lower it, in a commit that says why")
                else:
                    out.append(f"ok: {said}")
    for why, points in not_compared.items():
        out.append(f"note: baseline not compared at {', '.join(points)}: {why}")
    return out, failed


def not_compared(lines):
    """What the verdicts say was not compared against the baseline, one reason a line."""
    return [line[len("note: baseline not compared "):] for line in lines if line.startswith("note: baseline not compared ")]


@functools.lru_cache(maxsize=4096)
def _rank_sums(doubled, n_b):
    """How many of the splits of the pooled values, ranked (each rank doubled, so that a mid-rank is a whole number), give
    B each rank sum: a tuple whose s-th entry counts the splits with a sum of s or more, and the number of splits."""
    top = sum(doubled)
    ways = [[0] * (top + 1) for _ in range(n_b + 1)]
    ways[0][0] = 1
    for seen, rank in enumerate(doubled):
        for k in range(min(seen + 1, n_b), 0, -1):
            below, here = ways[k - 1], ways[k]
            for s in range(top - rank, -1, -1):
                if below[s]:
                    here[s + rank] += below[s]
    at_least, running = [0] * (top + 2), 0
    for s in range(top, -1, -1):
        running += ways[n_b][s]
        at_least[s] = running
    return tuple(at_least), running


def ranksum_p(a, b):
    """The exact one-sided rank-sum (Mann-Whitney) p-value of B over A: the share of all splits of the pooled values into
    groups of len(a) and len(b) whose B rank sum is at least the one observed, ties at mid-ranks."""
    values = sorted([(v, 0) for v in a] + [(v, 1) for v in b])
    doubled, i = [0] * len(values), 0
    while i < len(values):
        j = i
        while j + 1 < len(values) and values[j + 1][0] == values[i][0]:
            j += 1
        for k in range(i, j + 1):
            doubled[k] = i + j + 2
        i = j + 1
    observed = sum(r for r, (_, side) in zip(doubled, values) if side == 1)
    at_least, splits = _rank_sums(tuple(doubled), len(b))
    return at_least[observed] / splits


def holm(pvalues):
    """Holm's step-down adjusted p-values, in the order given: a test fails at level alpha when its adjusted p is at most
    alpha, and the chance that any of them fails by chance stays within alpha."""
    order = sorted(range(len(pvalues)), key=lambda i: pvalues[i])
    adjusted, running = [1.0] * len(pvalues), 0.0
    for rank, i in enumerate(order):
        running = max(running, min(1.0, (len(pvalues) - rank) * pvalues[i]))
        adjusted[i] = running
    return adjusted


def calm(cycles, looks=None):
    """A side's cycles less its screen-open bursts, unless that would leave fewer than half of them."""
    every = sorted(cycles.get(("open", "footprint"), {}))
    burst = set(bursts(cycles, looks))
    kept = [c for c in every if c not in burst]
    return kept if 2 * len(kept) >= len(every) else every


def compare_cycles(a_cycles, b_cycles, a_looks=None, b_looks=None):
    """The relative gate of B against A (the top of this file), as lines, and whether it failed."""
    rows = []
    for point in GATED_POINTS:
        for measure in BASELINE_MEASURES:
            a_by, b_by = a_cycles.get((point, measure), {}), b_cycles.get((point, measure), {})
            if not a_by or not b_by:
                rows.append((point, measure, None, None, None, ""))
                continue
            left = ""
            if point == "open":
                a_kept, b_kept = calm(a_cycles, a_looks), calm(b_cycles, b_looks)
                out_a, out_b = len(a_by) - len(a_kept), len(b_by) - len(b_kept)
                if out_a or out_b:
                    left = f"; screen-open bursts left out: {out_a} of A, {out_b} of B"
                a_by = {c: a_by[c] for c in a_kept if c in a_by}
                b_by = {c: b_by[c] for c in b_kept if c in b_by}
            a, b = list(a_by.values()), list(b_by.values())
            rows.append((point, measure, a, b, ranksum_p(a, b), left))
    gated = [i for i, row in enumerate(rows) if row[1] == "footprint" and row[0] in COMPARE_POINTS and row[4] is not None]
    adjusted = dict(zip(gated, holm([rows[i][4] for i in gated])))
    out, failed = [], False
    for i, (point, measure, a, b, p, left) in enumerate(rows):
        if p is None:
            if measure == "footprint":
                out.append(f"FAIL: no {measure} at {point} for both APKs")
                failed = True
            continue
        rise = statistics.median(b) / statistics.median(a) - 1
        said = (f"the {measure} at {point}: B {mb(statistics.median(b))} MB ({mb(min(b))}-{mb(max(b))}, {len(b)}), "
                f"A {mb(statistics.median(a))} MB ({mb(min(a))}-{mb(max(a))}, {len(a)}), {rise:+.1%}, one-sided p {p:.4f}")
        if i in adjusted:
            said += f", Holm's {adjusted[i]:.4f}{left}"
            if adjusted[i] <= COMPARE_ALPHA and rise >= COMPARE_FLOOR:
                out.append(f"FAIL: {said}: B is higher (Holm's p at most {COMPARE_ALPHA:g}, a rise of "
                           f"{COMPARE_FLOOR:.0%} or more)")
                failed = True
            else:
                out.append(f"ok: {said}")
        elif measure == "footprint":
            out.append(f"info: {said}{left} (reported, not gated here; the release's own check gates it against the baseline)")
        else:
            out.append(f"info: {said}{left}")
    return out, failed


def compare(run_a, run_b):
    a_cycles, _ = load_run(run_a)
    b_cycles, _ = load_run(run_b)
    out, failed = compare_cycles(a_cycles, b_cycles, load_looks(run_a), load_looks(run_b))
    for side, run in (("A", run_a), ("B", run_b)):
        for line in wait_lines(load_looks(run)) + quiet_lines(load_quiet(run), threads_at(run, "open")):
            verdict, said = line.split(": ", 1)
            out.append(f"{verdict}: {side}, {said}")
            failed |= verdict == "FAIL"
    return out, failed


def baseline(runs, commit):
    medians, env = {}, None
    for run in runs:
        cycles, run_env = load_run(run)
        key = tuple(run_env.get(k, "") for k in ENV_KEYS)
        if env is None:
            env = key
        elif key != env:
            raise ValueError(f"{run} was measured on another image, emulator or device: {key} against {env}")
        for (point, measure), row in summarise(cycles).items():
            medians.setdefault((point, measure), []).append(row["median"])
    if len(runs) < 10:
        raise ValueError(f"a baseline needs at least ten runs, not {len(runs)}")
    lines = ["\t".join(["point", "measure", "value_kb", "mad_kb", "runs", "commit"] + ENV_KEYS)]
    for point in GATED_POINTS:
        for measure in BASELINE_MEASURES:
            values = medians.get((point, measure))
            if values:
                lines.append("\t".join([point, measure, f"{statistics.median(values):g}", f"{mad(values):g}",
                                        str(len(values)), commit, *env]))
    return "\n".join(lines)


def self_test():
    failures = []

    def expect(what, got, wanted):
        if got != wanted:
            failures.append(f"{what}: got {got!r}, wanted {wanted!r}")

    # Android 11's form, as the A40 prints it with -d (made-up numbers): the table's columns are Android 15's, the
    # summary's swap is "TOTAL SWAP PSS" where Android 15 prints "TOTAL SWAP (KB)".
    android11 = """Applications Memory Usage (in Kilobytes):
Uptime: 1 Realtime: 1

** MEMINFO in pid 4242 [org.visadahyu.datapavan.advanced:network] **
                   Pss  Private  Private  SwapPss      Rss     Heap     Heap     Heap
                 Total    Dirty    Clean    Dirty    Total     Size    Alloc     Free
                ------   ------   ------   ------   ------   ------   ------   ------
  Native Heap    16000    15900       80      100    17000    20000    18000     2000
  Dalvik Heap     5000     4900        0       20     6000    12000     9000     3000
        .Heap     3000     3000        0        0     3000
        TOTAL    43900    29000     1800      700    90000    32000    27000     5000

 App Summary
                       Pss(KB)                        Rss(KB)
                        ------                         ------
           Java Heap:     8964                          20000
         Native Heap:    15996                          17000
                Code:     1824                          30000
               Stack:     1308                           1400
            Graphics:        0                              0
       Private Other:     3352
              System:    14100
             Unknown:                                    2000

           TOTAL PSS:    43900            TOTAL RSS:    90000       TOTAL SWAP PSS:      700
"""
    for form, dump in (("Android 11's", android11),
                       ("Android 15's", android11.replace("TOTAL SWAP PSS:      700", "TOTAL SWAP (KB):      700"))):
        got = read(dump)
        expect(f"{form} footprint", got["footprint"], 29700)
        expect(f"{form} pss", got["pss"], 43900)
        expect(f"{form} private clean", got["private_clean"], 1800)
        expect(f"{form} rss", got["rss"], 90000)
        expect(f"{form} private other", got["private_other"], 3352)
        expect(f"{form} system", got["system"], 14100)
    # The Java heap's rows (BH1): within its size nothing is held; a burst's freed pages are its dirty pages beyond it.
    expect("the Java heap held, within its size: how far under it", heap_held(android11),
           {"held": -7100, "dirty": 4900, "size": 12000, "alloc": 9000, "los": -1, "regions": 3000})
    burst = android11.replace("  Dalvik Heap     5000     4900", "  Dalvik Heap    36000    35700").replace(
        "        .Heap     3000     3000        0        0     3000",
        "        .Heap    20800    20800        0        0    20900\n         .LOS    14500    14500        0        0    16200")
    expect("the Java heap held in a burst", heap_held(burst),
           {"held": 23700, "dirty": 35700, "size": 12000, "alloc": 9000, "los": 14500, "regions": 20800})
    expect("no Java heap's row", heap_held("Applications Memory Usage (in Kilobytes):\n"), None)
    # `-a` prints Pss Clean second: every value is read by its column's name.
    full = burst.replace("Pss  Private  Private  SwapPss", "Pss      Pss  Private  Private  SwapPss").replace(
        "Total    Dirty    Clean    Dirty", "Total    Clean    Dirty    Clean    Dirty").replace(
        "                ------   ------", "                ------   ------   ------").replace(
        "  Dalvik Heap    36000    35700", "  Dalvik Heap    36000      111    35700").replace(
        "         .LOS    14500    14500", "         .LOS    14500      222    14500").replace(
        "        .Heap    20800    20800", "        .Heap    20800      333    20800")
    expect("the Java heap's rows by the columns' names (-a)", heap_held(full),
           {"held": 23700, "dirty": 35700, "size": 12000, "alloc": 9000, "los": 14500, "regions": 20800})
    # The wait at open's decision, look after look (seconds, held KB).
    expect("settled at once", decide([(5, -7000)], 60), "settled")
    expect("a burst waits", decide([(5, 23900)], 60), "wait")
    expect("given back by the next look", decide([(5, 23900), (7, -7000)], 60), "settled")
    expect("13 MB held, 2 s on", decide([(5, 13000), (7, 12950)], 60), "wait")
    expect("13 MB held, 4 s on: steady", decide([(5, 13000), (7, 12950), (9, 12900)], 60), "steady")
    expect("still falling, 1 MB or more in 4 s", decide([(5, 30000), (7, 29400), (9, 28900)], 60), "wait")
    expect("growing is steady", decide([(5, 13000), (7, 14000), (9, 15000)], 60), "steady")
    expect("its bound", decide([(5, 40000), (7, 38000), (9, 36000), (11, 34000), (13, 32000)], 13), "bound")
    expect("no Java heap's row", decide([(5, None)], 60), "none")
    # Where the kernel keeps no swap PSS, dumpsys names the column "Swap Dirty".
    no_swappss = android11.replace("SwapPss", "   Swap").replace("TOTAL    43900    29000     1800      700",
                                                                   "TOTAL    43900    29000     1800      500")
    expect("Swap Dirty's footprint", read(no_swappss)["footprint"], 29500)
    try:
        read("no table here")
        failures.append("a dump with no table was read")
    except ValueError:
        pass

    # The exact rank-sum p-value: 1 split in 70 puts four values all over four; against every split, ties included.
    expect("rank-sum p, B all higher", ranksum_p([1, 2, 3, 4], [5, 6, 7, 8]), 1 / 70)
    expect("rank-sum p, B all lower", ranksum_p([5, 6, 7, 8], [1, 2, 3, 4]), 1.0)
    expect("rank-sum p, all equal", ranksum_p([3, 3], [3, 3]), 1.0)
    import itertools
    for a, b in (([1, 2, 2, 5], [2, 3, 5, 5, 7]), ([4, 4, 4], [4, 5, 6]), ([10, 30, 20, 20, 50], [20, 40, 30])):
        pooled, doubled = sorted(a + b), {}
        for v in set(pooled):
            first, last = pooled.index(v), len(pooled) - 1 - pooled[::-1].index(v)
            doubled[v] = first + last + 2
        seen = sum(doubled[v] for v in b)
        sums = [sum(doubled[pooled[i]] for i in pick) for pick in itertools.combinations(range(len(pooled)), len(b))]
        expect(f"rank-sum p of {b} over {a}, against every split", round(ranksum_p(a, b), 12),
               round(sum(s >= seen for s in sums) / len(sums), 12))
    expect("Holm's adjusted p", [round(x, 9) for x in holm([0.01, 0.04, 0.03])], [0.03, 0.06, 0.06])
    expect("MAD", mad([10, 11, 12, 13, 50]), 1)

    env = {"commit": "c0ffee", "fingerprint": "google/sdk/emu:15/AE3A/1:userdebug/dev-keys",
           "emulator": "37.3.10.0 (build_id 16970787)",
           "device": "4096 MB, 1080x2400, 420 dpi"}

    def run_dir(path, values, env=env):
        os.makedirs(path)
        with open(os.path.join(path, "cycles.tsv"), "w", encoding="utf-8") as f:
            for cycle, by_point in enumerate(values, 1):
                for point, (footprint, pss) in by_point.items():
                    f.write(f"{cycle}\t{point}\tfootprint\t{footprint}\n{cycle}\t{point}\tpss\t{pss}\n")
        with open(os.path.join(path, "env.tsv"), "w", encoding="utf-8") as f:
            for key, value in env.items():
                f.write(f"{key}\t{value}\n")
        return path

    def cycle(open_kb, alone_kb, after_kb=None):
        return {"open": (open_kb, 44000), "alone": (alone_kb, 38000), "load": (alone_kb + 4000, 45000),
                "after": (after_kb if after_kb is not None else alone_kb + 200, 38500)}

    with tempfile.TemporaryDirectory() as tmp:
        base_runs = [run_dir(f"{tmp}/main{i}", [cycle(30000 + 50 * i, 20000 + 30 * i)] * 3) for i in range(10)]
        rows = baseline(base_runs, "c0ffee")
        path = os.path.join(tmp, "baseline.tsv")
        with open(path, "w", encoding="utf-8") as f:
            f.write("# made up\n" + rows + "\n")
        base = read_baseline(path)
        expect("baseline's open footprint", base[("open", "footprint")]["value"], 30225)
        expect("baseline's runs", base[("open", "footprint")]["runs"], 10)
        try:
            baseline(base_runs[:9], "c0ffee")
            failures.append("a baseline of nine runs was written")
        except ValueError:
            pass

        def verdicts(name, values, env=env):
            lines, failed = gate(run_dir(f"{tmp}/{name}", values, env), path, 48, 10)
            return lines, failed

        lines, failed = verdicts("same", [cycle(30300, 20100)] * 5)
        expect("an unchanged run passes", failed, False)
        expect("an unchanged run, its baseline lines", sum(l.startswith("ok: the footprint at") for l in lines), 6)
        lines, failed = verdicts("rise", [cycle(34000, 20100)] * 5)
        expect("a 12 % rise at open fails", failed, True)
        expect("the rise is named", any(l.startswith("FAIL: the footprint at open") and "rose" in l for l in lines), True)
        lines, failed = verdicts("below", [cycle(26000, 20100)] * 5)
        expect("a run clearly below passes", failed, False)
        expect("a run clearly below says to lower", any("lower it" in l for l in lines), True)
        lines, failed = verdicts("stale", [cycle(40000, 20100)] * 5, dict(env, fingerprint="google/sdk/emu:15/BP1A/2:user/k"))
        expect("a changed image gates nothing against the baseline", failed, False)
        expect("a changed image is named as not compared", not_compared(lines),
               ["at open, alone, load, after: the fingerprint differs from the baseline's "
                "(google/sdk/emu:15/BP1A/2:user/k against google/sdk/emu:15/AE3A/1:userdebug/dev-keys)"])
        lines, failed = verdicts("budget", [cycle(30300, 50000)] * 5, dict(env, fingerprint="google/sdk/emu:15/BP1A/2:user/k"))
        expect("over the budget at alone fails, compared or not", failed, True)
        lines, failed = verdicts("open-other", [cycle(50000, 20100)] * 5, dict(env, fingerprint="google/sdk/emu:15/BP1A/2:user/k"))
        expect("over the budget at open on another image is reported, not gated", failed, False)
        expect("its note", any(l.startswith("note: the footprint at open") and "reported, not gated" in l for l in lines), True)
        lines, failed = verdicts("open-ci", [cycle(50000, 20100)] * 5)
        expect("over the budget at open on CI's image fails", failed, True)
        expect("by its budget", any(l.startswith("FAIL: the footprint at open") and "over its budget" in l for l in lines), True)
        lines, failed = gate(run_dir(f"{tmp}/open-nobase", [cycle(50000, 20100)] * 5), None, 48, 10)
        expect("over the budget at open with no baseline fails", failed, True)
        lines, failed = verdicts("unread", [cycle(30300, 20100)] * 5, dict(env, emulator="unknown",
                                                                         emulator_said="INFO | something else"))
        expect("an emulator version not read fails", failed, True)
        expect("its words are kept", any(l.startswith("FAIL: the emulator") and "something else" in l for l in lines), True)
        lines, failed = verdicts("undevice", [cycle(30300, 20100)] * 5, dict(env, device=" MB, , 420 dpi"))
        expect("a device not read fails", failed, True)
        expect("an unchanged run compares every row", not_compared(verdicts("same2", [cycle(30300, 20100)] * 5)[0]), [])
        no_load = run_dir(f"{tmp}/no-load", [{k: v for k, v in cycle(30300, 20100).items() if k in ("open", "alone")}] * 5)
        lines, failed = gate(no_load, path, 48, 10)
        expect("a run without the load points names them as not compared", not_compared(lines),
               ["at load, after: the run has no reads there"])
        lines, failed = gate(no_load, os.path.join(tmp, "none.tsv"), 48, 10)
        expect("no baseline is named as not compared", not_compared(lines)[0].endswith("none.tsv"), True)
        lines, failed = verdicts("leak", [cycle(30300, 20100, 23000)] * 5)
        expect("no return after the load fails", failed, True)
        expect("the return is named", any(l.startswith("FAIL: 60 s after the load") for l in lines), True)

        # The screen-open bursts: three of five would move the median at open over its budget; two are run again,
        # the highest first, and named; the run's other cycles' median at open would not have found them.
        burst = run_dir(f"{tmp}/burst", [cycle(30000, 26000), cycle(61000, 26100), cycle(30100, 25900),
                                          cycle(60000, 26050), cycle(62000, 26000)])
        expect("the bursts, highest first", bursts(load_run(burst)[0]), [5, 2, 4])
        expect("two are run again, as cycles 6 and 7", rerun(burst), [6, 7])
        cycles_left, _ = load_run(burst)
        expect("their reads left cycles.tsv", sorted(cycles_left[("open", "footprint")]), [1, 3, 4])
        with open(os.path.join(burst, "reruns.tsv"), encoding="utf-8") as f:
            expect("and are kept in reruns.tsv", sorted({int(line.split()[0]) for line in f}), [2, 5])
        with open(os.path.join(burst, "cycles.tsv"), "a", encoding="utf-8") as f:
            for again in (6, 7):
                f.write(f"{again}\topen\tfootprint\t30050\n{again}\talone\tfootprint\t26000\n")
        lines, failed = gate(burst, None, 48, 10)
        expect("the re-runs are said in the verdicts", sum("a screen-open burst, run once more" in l for l in lines), 2)
        expect("the median at open is no burst once they ran", any("footprint at open, 29.3 MB" in l for l in lines), True)
        expect("no burst, no re-run", rerun(run_dir(f"{tmp}/calm", [cycle(30000, 26000)] * 5)), [])
        expect("the rerun command", main(["rerun", run_dir(f"{tmp}/calm-command", [cycle(30000, 26000)] * 5)]), 0)

        # The wait at open: each look in open-heap.tsv with its decision, said in the run's output, the report and the
        # verdicts; a warning past 15 s or over 30 MB at the first look, never a failure on how many cycles waited.
        waits = run_dir(f"{tmp}/waits", [cycle(30300, 20100)] * 5)
        dumps = {}
        for held in (-7000, 23900, 13000, 12900, 33000):
            dumps[held] = os.path.join(tmp, f"dump{held}")
            with open(dumps[held], "w", encoding="utf-8") as f:
                f.write(android11.replace("  Dalvik Heap     5000     4900", f"  Dalvik Heap     5000 {12000 + held:8d}"))
        expect("a heap settled at its first look says nothing", look(waits, 1, 5, dumps[-7000], 60), ("settled", ""))
        decision, line = look(waits, 2, 5, dumps[23900], 60)
        expect("a burst's first look waits", (decision, line), ("wait", ""))
        decision, line = look(waits, 2, 7, dumps[-7000], 60)
        expect("its return is said", (decision, "waited 7 s" in line and "23.3 MB held beyond its size at 5 s" in line),
               ("settled", True))
        for t, held in ((5, 13000), (7, 12900), (9, 12900)):
            decision, line = look(waits, 3, t, dumps[held], 60)
        expect("a steady heap is said", (decision, "12.7 MB beyond its size at 5 s and 12.6 MB at 9 s" in line),
               ("steady", True))
        look(waits, 4, 5, dumps[33000], 60)
        look(waits, 4, 18, dumps[-7000], 60)
        with open(os.path.join(waits, "open-heap.tsv"), encoding="utf-8") as f:
            expect("every look kept with its decision", [l.split("\t")[3].strip() for l in f],
                   ["settled", "wait", "settled", "wait", "wait", "steady", "wait", "settled"])
        lines, failed = gate(waits, path, 48, 10)
        expect("waits never fail the gate", failed, False)
        expect("the waits are said", [l for l in lines if l.startswith("info: the read at open")][0].startswith(
            "info: the read at open waited for the Java heap in 3 of 4 cycles: 2 (23.3 MB held at 5 s, settled at 7 s"),
            True)
        expect("a wait past 15 s and a first look over 30 MB warn", [l.split(":")[1] for l in lines if l.startswith("warn")],
               [" cycle 4's read at open waited until 18 s from the screen's start, past 15 s (settled, -6.8 MB held beyond the Java heap's size)",
                " cycle 4's Java heap held 32.2 MB beyond its size at its first look at open, more than 30.0 MB"])
        text = report(waits)
        expect("the report lists the reads at open", "| 3 | 5 s | 12.7 |  | 2.9 | 9 s | 12.6 | steady |" in text, True)
        with open(os.path.join(waits, "open-heap.tsv"), "a", encoding="utf-8") as f:
            f.write("5\t5\tnone\tnone\n")
        lines, failed = gate(waits, path, 48, 10)
        expect("a look with no Java heap's row fails the gate", (failed, any(
            l.startswith("FAIL: cycle 5's dump at open gave no Java heap's row") for l in lines)), (True, True))
        with contextlib.redirect_stdout(io.StringIO()) as printed:
            expect("the look command", main(["look", waits, "6", "5", dumps[-7000], "--bound-s", "60"]), 0)
        expect("prints its decision", printed.getvalue(), "settled\n")

        # A cycle over the ratio whose Java heap had settled is no burst (2026-12-26): the usual ratio passed 1.5 once the
        # app gave its freed pages back. One whose heap still held pages when the wait ended is, and so is one with no look.
        def looked(name, held_last):
            run = run_dir(f"{tmp}/{name}", [cycle(27000, 17500), cycle(60000, 17500), cycle(26000, 17500)])
            for number, held in enumerate(held_last, 1):
                if held is not None:
                    look(run, number, 5, dumps[held], 60)
            return run
        expect("a settled heap over the ratio is not run again", rerun(looked("ratio", (-7000, -7000, -7000))), [])
        expect("a heap that still holds pages is", rerun(looked("holds", (-7000, 12900, -7000))), [4])
        expect("a cycle with no look goes by the ratio", rerun(looked("no-look", (-7000, None, -7000))), [4])
        expect("so does one whose look had no Java heap's row", bursts(load_run(looked("no-row", (-7000, -7000, -7000)))[0],
                                                                        {1: [(5, None, "none")], 2: [(5, {"held": 0}, "settled")]}), [1])
        near = run_dir(f"{tmp}/near", [cycle(kb, 17500) for kb in (26000, 26100, 26200, 26900, 27000)])
        expect("the relative gate leaves a cycle over the ratio out with no look", any(
            "bursts left out: 2 of A, 2 of B" in l for l in compare(near, near)[0]), True)
        for number in range(1, 6):
            look(near, number, 5, dumps[-7000], 60)
        expect("and none whose heap had settled", any("bursts left out" in l for l in compare(near, near)[0]), False)

        # The wait before alone and after: its decision, each look in quiet.tsv, the verdicts and the report.
        def threads(name, resolver, others=30):
            path_of = os.path.join(tmp, name)
            with open(path_of, "w", encoding="utf-8") as f:
                f.write("network-dns\n" * resolver + "network-engine\n" * others)
            return path_of
        calm_threads, busy = threads("calm-threads", 0), threads("busy-threads", 4)
        expect("the resolver's threads by their name alone", thread_counts(
            "main\nnetwork-dns\r\nnetwork-dns-tim\nnetwork-dns-pro\nnetwork-dns\nnetwork-engine\n\n"), (2, 6))
        expect("none of them: read", decide_quiet(0, 30, 60, 0, 3), "quiet")
        expect("some, their last exchange perhaps before the give-back: wait", decide_quiet(2, 30, 64, 0, 3), "wait")
        expect("some, their last exchange after it: again", decide_quiet(2, 30, 65, 2, 3), "again")
        expect("some, after the last time: as it is", decide_quiet(2, 30, 65, 3, 3), "bound")
        expect("on a phone, as it is", decide_quiet(2, 30, 65, 0, 0), "bound")
        expect("opened again six times in the run: as it is", [decide_quiet(2, 30, 65, 0, 3, n) for n in (5, 6)], ["again", "bound"])
        many = run_dir(f"{tmp}/many", [cycle(30300, 20100)] * 5)
        expect("counted over the run's cycles and points", [
            quiet(many, number, point, 0, 65, busy, 3)[0] for number in range(1, 5) for point in QUIET_POINTS], ["again"] * 6 + ["bound"] * 2)
        expect("no thread read", decide_quiet(0, 0, 60, 0, 3), "none")

        def quieted(name, values):
            run = run_dir(f"{tmp}/{name}", values)
            for number in range(1, len(values) + 1):
                for point in QUIET_POINTS:
                    quiet(run, number, point, 0, 60, calm_threads, 3)
            return run
        waited = quieted("quiet", [cycle(30300, 20100)] * 5)
        lines, failed = gate(waited, path, 48, 10)
        expect("quiet reads pass", (failed, "info: the reads at alone and after waited for the resolver's threads in 0 of 10: none" in lines),
               (False, True))
        expect("a look that waits says nothing", quiet(waited, 6, "after", 0, 62, busy, 3), ("wait", ""))
        expect("the threads' end is said", quiet(waited, 6, "after", 0, 63, calm_threads, 3),
               ("quiet", "cycle 6, after: read 63 s after the screen closed, once the resolver's threads had ended"))
        expect("a name after the give-back opens the screen again", quiet(waited, 7, "after", 0, 65, busy, 3)[0], "again")
        expect("and the read after it is quiet", quiet(waited, 7, "after", 1, 60, calm_threads, 3), ("quiet", ""))
        expect("names all along: read as it is", quiet(waited, 8, "alone", 3, 65, busy, 3)[0], "bound")
        lines, failed = gate(waited, path, 48, 10)
        expect("a read with the resolver's threads there warns, and does not fail by itself", (failed, [
            l.split(":")[1] for l in lines if l.startswith("warn")]), (False, [
                " cycle 8's read at alone was taken with 4 of the resolver's threads there, after 3 more times of opening and "
                "closing the screen"]))
        expect("the waits are said", "in 2 of 13: 6 at after (quiet at 63 s); 7 at after (the screen opened again 1 times, quiet at 60 s)"
               in [l for l in lines if l.startswith("info: the reads at alone")][0], True)
        expect("the report lists them", "| 7 | after | 4 of 34, 65 s | 0 of 30, 60 s | 1 | quiet |" in report(waited), True)
        expect("no thread read fails the gate", (quiet(waited, 9, "after", 0, 60, threads("no-threads", 0, 0), 3)[0],
                                                gate(waited, path, 48, 10)[1]), ("none", True))
        # The start's work runs on the resolver's threads just before `open`: a run that saw none there is blind.
        blind = quieted("blind", [cycle(30300, 20100)] * 5)
        os.makedirs(os.path.join(blind, "dumps"))
        for number, count in ((1, 0), (2, 0)):
            with open(os.path.join(blind, "dumps", f"cycle{number}-open.threads"), "w", encoding="utf-8") as f:
                f.write("network-dns\n" * count + "main\n")
        expect("a wait that cannot see the threads warns", [l for l in gate(blind, path, 48, 10)[0] if l.startswith("warn")][0].startswith(
            "warn: no thread named network-dns at open in any of 2 cycles"), True)
        with open(os.path.join(blind, "dumps", "cycle2-open.threads"), "a", encoding="utf-8") as f:
            f.write("network-dns\n")
        expect("one that saw them does not", [l for l in gate(blind, path, 48, 10)[0] if l.startswith("warn")], [])
        # A real leak after quiet reads fails as it did, and so does one of the resolver's own threads, which never end.
        expect("a leak after quiet reads fails", gate(quieted("quiet-leak", [cycle(30300, 20100, 23000)] * 5), path, 48, 10)[1], True)
        stuck = run_dir(f"{tmp}/stuck", [cycle(30300, 20100, 23000)] * 5)
        for number in range(1, 6):
            quiet(stuck, number, "after", 3, 65, busy, 3)
        lines, failed = gate(stuck, path, 48, 10)
        expect("a leak of the resolver's threads fails, and is named", (failed, sum("no longer end" in l for l in lines)), (True, 5))
        with contextlib.redirect_stdout(io.StringIO()) as printed:
            expect("the quiet command", main(["quiet", waited, "10", "after", "0", "60", calm_threads, "--reopen", "3"]), 0)
        expect("prints its decision first", printed.getvalue(), "quiet\n")

        # The relative gate: eight cycles a side, as --compare's four blocks of four give.
        afters = [27000, 27300, 26800, 27500, 26900, 27200, 27600, 26700]

        def side(name, opens, alones):
            values = [{"open": (o, 44000), "alone": (a, 38000), "load": (31000 + 300 * i, 45000), "after": (afters[i], 38500)}
                      for i, (o, a) in enumerate(zip(opens, alones))]
            return run_dir(f"{tmp}/{name}", values)
        opens = [28000, 28300, 27700, 28600, 27900, 28200, 28800, 27500]
        alones = [25800, 26100, 25500, 26400, 25700, 26000, 26600, 25300]
        a = side("a", opens, alones)
        expect("the same APK twice passes", compare(a, side("b-same", [x + 37 for x in opens], [x - 23 for x in alones]))[1],
               False)
        lines, failed = compare(a, side("b-alone", opens, [round(x * 1.1) for x in alones]))
        expect("10 % more at alone fails", failed, True)
        expect("and names alone", [l.split(":")[1] for l in lines if l.startswith("FAIL")], [" the footprint at alone"])
        expect("3 % more at alone, every cycle over A, passes: under the least rise",
               compare(a, side("b-small", opens, [x + 1000 for x in alones]))[1], False)
        a_burst = side("a-burst", [61000] + opens[1:], alones)
        lines, failed = compare(a_burst, side("b-open", [round(x * 1.1) for x in opens], alones))
        expect("10 % more at open fails, A's burst left out", failed, True)
        expect("the burst left out is said", any("bursts left out: 1 of A, 0 of B" in l for l in lines), True)
        lines, failed = compare(a, side("b-bursts", [60000 + x for x in range(8)], alones))
        expect("a burst in every cycle of B is a rise, not left out", failed, True)
        lines, failed = compare(a, side("b-load", opens, alones))
        expect("load is reported, not gated", any(l.startswith("info: the footprint at load") for l in lines), True)
        lines, failed = compare(a, waits)
        expect("the relative gate says each side's waits", any(l.startswith("warn: B, cycle 4's read at open") for l in lines),
               True)

    if failures:
        print("network-memory.py: self-test FAILED:\n  " + "\n  ".join(failures), file=sys.stderr)
        return 1
    print("network-memory.py: self-test passed")
    return 0


def main(args):
    if args == ["--self-test"]:
        return self_test()
    if len(args) >= 2 and args[0] == "read":
        with open(args[1], encoding="utf-8", errors="replace") as f:
            for key, value in read(f.read()).items():
                print(key, value)
        return 0
    if len(args) == 2 and args[0] == "held":
        with open(args[1], encoding="utf-8", errors="replace") as f:
            held = heap_held(f.read())
        print("none" if held is None else " ".join(f"{k} {v}" for k, v in held.items()))
        return 0
    if len(args) == 7 and args[0] == "look" and args[5] == "--bound-s":
        decision, line = look(args[1], int(args[2]), int(args[3]), args[4], int(args[6]))
        print(f"{decision} {line}".rstrip())
        return 0
    if len(args) == 9 and args[0] == "quiet" and args[7] == "--reopen":
        decision, line = quiet(args[1], int(args[2]), args[3], int(args[4]), int(args[5]), args[6], int(args[8]))
        print(f"{decision} {line}".rstrip())
        return 0
    if len(args) == 2 and args[0] == "report":
        print(report(args[1]))
        return 0
    if len(args) == 2 and args[0] == "summary":
        print(summary_rows(args[1]))
        return 0
    if len(args) >= 2 and args[0] == "gate":
        options = dict(zip(args[2::2], args[3::2]))
        lines, failed = gate(args[1], options.get("--baseline"), float(options["--budget-mb"]),
                             float(options.get("--load-slack-pct", 15)))
        print("\n".join(lines))
        return 1 if failed else 0
    if len(args) == 2 and args[0] == "rerun":
        for again in rerun(args[1]):
            print(again)
        return 0
    if len(args) == 3 and args[0] == "compare":
        lines, failed = compare(args[1], args[2])
        print("\n".join(lines))
        return 1 if failed else 0
    if len(args) >= 4 and args[0] == "baseline" and args[-2] == "--commit":
        print(baseline(args[1:-2], args[-1]))
        return 0
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    try:
        sys.exit(main(sys.argv[1:]))
    except (ValueError, OSError, KeyError) as error:
        print(f"network-memory.py: {error}", file=sys.stderr)
        sys.exit(1)
