#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The network part's memory (W9 part 4, docs/network-memory.md): reads `dumpsys meminfo` of Datapavan Advanced's
network process, sums a run's cycles into medians and spreads, gates them against the budget and the baseline kept
beside the scripts, and compares two APKs measured in turn (ABBA) with a rank-sum test.

    python3 -I scripts/network-memory.py read DUMP
        `MEASURE KB` lines: the footprint (Private Dirty + SwapPss Dirty of the TOTAL line), PSS, Private Dirty and
        Clean, SwapPss Dirty, RSS, and the App Summary's parts (PSS)
    python3 -I scripts/network-memory.py report RUN
        a run's medians, spreads and parts as Markdown, for the job summary
    python3 -I scripts/network-memory.py summary RUN
        a run's `point measure n median min max mad` rows, tab-separated
    python3 -I scripts/network-memory.py gate RUN --baseline FILE --budget-mb MB --load-slack-pct PCT
        the verdicts; fails on the budget, the return after the load, or a rise over the baseline
    python3 -I scripts/network-memory.py compare RUN_A RUN_B
        the rank-sum test of B against A, cycle by cycle (ADR 0053's speed work); fails when B is higher
    python3 -I scripts/network-memory.py baseline RUN... --commit COMMIT
        the baseline's rows from at least ten runs of one commit on one image
    python3 -I scripts/network-memory.py --self-test

A RUN is a directory that scripts/verify-network-release.sh or scripts/network-memory.sh wrote: `cycles.tsv` (`cycle
point measure kb`) and `env.tsv` (`key value`: the commit, the image's fingerprint, the emulator's version and the
device's memory and screen). All values are KB, as dumpsys gives them.

The points: `open` the network screen open after its first frame; `alone` the service alone, 60 s after the screen
closed, the audit's screen in front; `load` right after a fixed workload with "Now" open; `after` 60 s after the
workload with "Now" and the network screen closed; `trim` 10 s after a forced `am send-trim-memory RUNNING_LOW`,
reported apart and never gated.

The baseline's rule (the audit of 2026-12-02, findings 1 and 6): a median of the footprint more than max(10 %, 3 x MAD)
over the baseline fails, the MAD (unscaled) taken from the ten or more runs that set it; one as far below it says to
lower it; a baseline taken on another image, emulator or device reads "baseline stale" and gates nothing.
"""
import math
import os
import re
import statistics
import sys
import tempfile

POINTS = ["open", "alone", "load", "after", "trim"]
GATED_POINTS = ["open", "alone", "load", "after"]
BUDGETED_POINTS = ["open", "alone"]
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
# A rank-sum z at or above this, B over A, with B's median beyond A's range, is a rise (ADR 0053's reading).
RANK_Z = 1.96
ENV_KEYS = ["fingerprint", "emulator", "device"]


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


def gate(run, baseline_path, budget_mb, load_slack_pct):
    """The verdicts on one run, as lines, and whether it failed."""
    cycles, env = load_run(run)
    rows = summarise(cycles)
    out, failed = [], False
    for point in BUDGETED_POINTS:
        row = rows.get((point, "footprint"))
        if row is None:
            out.append(f"FAIL: no footprint at the point {point}")
            failed = True
            continue
        if row["median"] > budget_mb * 1024:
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
    if baseline_path and not os.path.exists(baseline_path):
        out.append(f"note: no baseline at {baseline_path}: nothing compared")
    elif baseline_path:
        baseline = read_baseline(baseline_path)
        for point in GATED_POINTS:
            for measure in BASELINE_MEASURES:
                base, row = baseline.get((point, measure)), rows.get((point, measure))
                if base is None or row is None:
                    continue
                changed = [k for k in ENV_KEYS if env.get(k, "") != base[k]]
                name = f"the {measure} at {point}"
                if changed:
                    differ = "; ".join("%s against %s" % (env.get(k, ""), base[k]) for k in changed)
                    out.append(f"note: baseline stale for {name}: the {', '.join(changed)} differ from the baseline's "
                               f"({differ}): not compared")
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
    return out, failed


def ranksum(a, b):
    """The rank-sum (Mann-Whitney) z of B against A, ties averaged and corrected: positive when B is higher."""
    values = sorted([(v, 0) for v in a] + [(v, 1) for v in b])
    ranks, i, ties = [0.0] * len(values), 0, 0.0
    while i < len(values):
        j = i
        while j + 1 < len(values) and values[j + 1][0] == values[i][0]:
            j += 1
        for k in range(i, j + 1):
            ranks[k] = (i + j) / 2 + 1
        t = j - i + 1
        ties += t ** 3 - t
        i = j + 1
    n_a, n_b = len(a), len(b)
    n = n_a + n_b
    u = sum(r for r, (_, side) in zip(ranks, values) if side == 1) - n_b * (n_b + 1) / 2
    variance = n_a * n_b / 12 * ((n + 1) - ties / (n * (n - 1)))
    return 0.0 if variance == 0 else (u - n_a * n_b / 2) / math.sqrt(variance)


def compare(run_a, run_b):
    a_cycles, _ = load_run(run_a)
    b_cycles, _ = load_run(run_b)
    out, failed = [], False
    for point in GATED_POINTS:
        for measure in BASELINE_MEASURES:
            a = list(a_cycles.get((point, measure), {}).values())
            b = list(b_cycles.get((point, measure), {}).values())
            if not a or not b:
                if measure == "footprint":
                    out.append(f"FAIL: no {measure} at {point} for both APKs")
                    failed = True
                continue
            z = ranksum(a, b)
            said = (f"the {measure} at {point}: B {mb(statistics.median(b))} MB ({mb(min(b))}-{mb(max(b))}, {len(b)}), "
                    f"A {mb(statistics.median(a))} MB ({mb(min(a))}-{mb(max(a))}, {len(a)}), rank-sum z {z:+.2f}")
            if measure != "footprint":
                out.append(f"info: {said}")
            elif z >= RANK_Z and statistics.median(b) > max(a):
                out.append(f"FAIL: {said}: B is higher")
                failed = True
            else:
                out.append(f"ok: {said}")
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

    # Android 15's form, as the emulator prints it with -d, and Android 11's, as the A40 prints it (made-up numbers).
    android15 = """Applications Memory Usage (in Kilobytes):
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
    got = read(android15)
    expect("footprint", got["footprint"], 29700)
    expect("pss", got["pss"], 43900)
    expect("private clean", got["private_clean"], 1800)
    expect("rss", got["rss"], 90000)
    expect("private other", got["private_other"], 3352)
    expect("system", got["system"], 14100)
    android11 = android15.replace("SwapPss", "   Swap").replace("TOTAL    43900    29000     1800      700",
                                                                   "TOTAL    43900    29000     1800      500")
    expect("Swap Dirty's footprint", read(android11)["footprint"], 29500)
    try:
        read("no table here")
        failures.append("a dump with no table was read")
    except ValueError:
        pass

    expect("rank-sum, B all higher", round(ranksum([1, 2, 3, 4], [5, 6, 7, 8]), 3), 2.309)
    expect("rank-sum, B all lower", round(ranksum([5, 6, 7, 8], [1, 2, 3, 4]), 3), -2.309)
    expect("rank-sum, all equal", ranksum([3, 3], [3, 3]), 0.0)
    expect("MAD", mad([10, 11, 12, 13, 50]), 1)

    env = {"commit": "c0ffee", "fingerprint": "fp/1", "emulator": "37.3.10.0 (build_id 16970787)",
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
        lines, failed = verdicts("stale", [cycle(40000, 20100)] * 5, dict(env, fingerprint="fp/2"))
        expect("a changed image gates nothing against the baseline", failed, False)
        expect("a changed image reads stale", any("baseline stale" in l for l in lines), True)
        lines, failed = verdicts("budget", [cycle(50000, 20100)] * 5, dict(env, fingerprint="fp/2"))
        expect("over the budget fails, stale or not", failed, True)
        lines, failed = verdicts("leak", [cycle(30300, 20100, 23000)] * 5)
        expect("no return after the load fails", failed, True)
        expect("the return is named", any(l.startswith("FAIL: 60 s after the load") for l in lines), True)

        a = run_dir(f"{tmp}/a", [cycle(30000 + 10 * i, 20000 + 10 * i) for i in range(4)])
        b_same = run_dir(f"{tmp}/b-same", [cycle(30005 + 10 * i, 20005 + 10 * i) for i in range(4)])
        b_high = run_dir(f"{tmp}/b-high", [cycle(33000 + 10 * i, 20005 + 10 * i) for i in range(4)])
        expect("the same APK twice passes", compare(a, b_same)[1], False)
        expect("a higher B fails", compare(a, b_high)[1], True)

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
