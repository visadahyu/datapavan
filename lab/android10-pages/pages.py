#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""What the network part's memory is made of on Android 10's emulator, beside the release check that gates it
(docs/network-memory.md, "Freed pages given back"; docs/ci-flakes.md, run 50988501718): lab/android10-pages/run.sh runs
scripts/verify-network-release.sh unchanged and this reads the network process next to it.

    python3 -I lab/android10-pages/pages.py sample OUT --memory DIR --package PKG [--every S]
        until a TERM: every S seconds (3) the network process's /proc/<pid>/smaps summed by what the memory is, with the
        kernel's counters of huge pages, to OUT/series.tsv; and at each point the release check reads (a new
        DIR/dumps/cycle<N>-<point>.txt.kb), the whole smaps to OUT/points/, and at `alone` the allocator's own account by
        arena (`am dumpheap -m`, bionic's malloc_info). An emulator only: smaps needs root (`su 0`).
    python3 -I lab/android10-pages/pages.py report RUN...
        the runs' cycles at `alone` and `after`, and each arm's medians, as Markdown
    python3 -I lab/android10-pages/pages.py --self-test

KB throughout, as smaps and dumpsys give them; the tables are in MB of 1,024 KB.
"""
import os
import re
import signal
import statistics
import subprocess
import sys
import tempfile
import time

DEVICE_SCRIPT = "/data/local/tmp/datapavan-pages.sh"
# Run as root on the device: the time, the process, the kernel's huge-page counters, and the process's map.
DEVICE_TEXT = """p=$(pidof "$1") || exit 0
set -- $p
echo "uptime $(cat /proc/uptime)"
echo "pid $1"
grep '^thp_' /proc/vmstat
cat /proc/$1/smaps
"""
KINDS = ["native", "java", "other-anon", "file"]
FIELDS = ["Size", "Rss", "Private_Dirty", "Swap", "AnonHugePages"]
COUNTERS = ["thp_fault_alloc", "thp_collapse_alloc", "thp_split_page", "thp_split_pmd"]
HEADER = re.compile(r"^[0-9a-f]+-[0-9a-f]+ [-rwxps]{4} [0-9a-f]+ \S+ (\d+) *(.*)$")
FIELD = re.compile(r"^(\w+): +(\d+) kB$")


def kind(name, inode):
    """What a mapping is, as Android 10's Debug.getMemoryInfo tells the native heap: the allocator's by its name."""
    if name in ("[heap]", "[anon:libc_malloc]"):
        return "native"
    if "dalvik-" in name:
        return "java"
    return "file" if inode != "0" else "other-anon"


def read_smaps(text):
    """The sums by kind, the counters, the pid and the uptime of one reading; None where no process was there."""
    sums = {k: dict.fromkeys(FIELDS, 0) for k in KINDS}
    said = {}
    now = None
    for line in text.splitlines():
        header = HEADER.match(line)
        if header:
            now = kind(header.group(2).strip(), header.group(1))
            continue
        field = FIELD.match(line)
        if field and now:
            if field.group(1) in sums[now]:
                sums[now][field.group(1)] += int(field.group(2))
            continue
        words = line.split()
        if now is None and len(words) >= 2:
            said[words[0]] = words[1]
    if "pid" not in said or now is None:
        return None
    return {"pid": said["pid"], "uptime": float(said["uptime"]), "sums": sums,
            "counters": {c: int(said.get(c, -1)) for c in COUNTERS}}


def arenas(xml):
    """KB allocated by arena, of bionic's malloc_info: [(arena, large, bins)]."""
    out = []
    for nr, body in re.findall(r'<heap nr="(\d+)">(.*?)</heap>', xml, re.S):
        def of(tag):
            found = re.search(rf"<{tag}>(\d+)</{tag}>", body)
            return int(found.group(1)) // 1024 if found else 0
        out.append((int(nr), of("allocated-large") + of("allocated-huge"), of("allocated-bins")))
    return out


def adb(*args, timeout=30):
    try:
        return subprocess.run(["adb", *args], stdin=subprocess.DEVNULL, capture_output=True, timeout=timeout,
                              check=False).stdout.decode("utf-8", "replace").replace("\r\n", "\n")
    except subprocess.TimeoutExpired:
        return ""


def sample(out, memory, package, every):
    process = f"{package}:network"
    os.makedirs(os.path.join(out, "points"), exist_ok=True)
    with tempfile.NamedTemporaryFile("w", suffix=".sh") as script:
        script.write(DEVICE_TEXT)
        script.flush()
        adb("push", script.name, DEVICE_SCRIPT)
    stop = []
    signal.signal(signal.SIGTERM, lambda *_: stop.append(1))
    seen, last = set(), 0.0

    def read():
        return adb("exec-out", f"su 0 sh {DEVICE_SCRIPT} {process}")

    with open(os.path.join(out, "series.tsv"), "w", encoding="utf-8") as series:
        series.write("\t".join(["uptime", "pid", "at"] + [f"{k}.{f}" for k in KINDS for f in FIELDS] + COUNTERS) + "\n")

        def row(got, at):
            series.write("\t".join([f"{got['uptime']:.1f}", got["pid"], at]
                                   + [str(got["sums"][k][f]) for k in KINDS for f in FIELDS]
                                   + [str(got["counters"][c]) for c in COUNTERS]) + "\n")
            series.flush()

        while not stop:
            dumps = os.path.join(memory, "dumps")
            for name in sorted(os.listdir(dumps)) if os.path.isdir(dumps) else []:
                point = re.fullmatch(r"(cycle\d+-\w+)\.txt\.kb", name)
                if not point or name in seen or not os.path.getsize(os.path.join(dumps, name)):
                    continue
                seen.add(name)
                text = read()
                with open(os.path.join(out, "points", point.group(1) + ".smaps"), "w", encoding="utf-8") as kept:
                    kept.write(text)
                got = read_smaps(text)
                if got is None:
                    print(f"pages.py: no network process at {point.group(1)}", file=sys.stderr)
                    continue
                row(got, point.group(1))
                if point.group(1).endswith("-alone"):
                    xml = "/data/local/tmp/datapavan-malloc.xml"
                    adb("shell", f"am dumpheap -m {got['pid']} {xml}")
                    with open(os.path.join(out, "points", point.group(1) + ".malloc.xml"), "w", encoding="utf-8") as kept:
                        kept.write(adb("exec-out", f"su 0 cat {xml}"))
            if time.monotonic() - last >= every:
                last = time.monotonic()
                got = read_smaps(read())
                if got:
                    row(got, "-")
            time.sleep(0.3)


def table(path):
    with open(path, encoding="utf-8") as text:
        rows = [line.rstrip("\n").split("\t") for line in text if line.strip()]
    return [dict(zip(rows[0], row)) for row in rows[1:]]


def cycles_of(run):
    """The run's points: the check's own footprint, and what smaps, dumpsys and the allocator said beside it."""
    memory = os.path.join(run, "memory")
    footprint = {}
    with open(os.path.join(memory, "cycles.tsv"), encoding="utf-8") as text:
        for line in text:
            cycle, point, measure, kb = line.rstrip("\n").split("\t")
            if measure == "footprint":
                footprint[(int(cycle), point)] = int(kb)
    beside = {row["at"]: row for row in table(os.path.join(run, "pages", "series.tsv")) if row["at"] != "-"}
    out = {}
    for (cycle, point), kb in sorted(footprint.items()):
        at = f"cycle{cycle}-{point}"
        got = {"footprint": kb}
        with open(os.path.join(memory, "dumps", at + ".txt"), encoding="utf-8") as text:
            heap = re.search(r"^ *Native Heap +(.*)$", text.read(), re.M)
        if heap:
            numbers = [int(n) for n in heap.group(1).split()]
            got |= {"native": numbers[1], "mapped": numbers[-3], "allocated": numbers[-2]}
        if at in beside:
            got |= {"huge": int(beside[at]["native.AnonHugePages"]), "java-huge": int(beside[at]["java.AnonHugePages"]),
                    "smaps-native": int(beside[at]["native.Private_Dirty"])}
        xml = os.path.join(run, "pages", "points", at + ".malloc.xml")
        if os.path.exists(xml):
            with open(xml, encoding="utf-8") as text:
                got["arenas"] = arenas(text.read())
        out[(cycle, point)] = got
    return out


def mb(kb):
    return "-" if kb is None else f"{kb / 1024:.1f}"


COLUMNS = [("footprint", "footprint"), ("native", "native pages"), ("huge", "of them in huge pages"),
           ("mapped", "the heap's size"), ("allocated", "allocated"), ("java-huge", "Java heap in huge pages")]


def report(runs):
    lines, arms = [], {}
    for run in runs:
        with open(os.path.join(run, "arm"), encoding="utf-8") as text:
            arm = text.read().strip()
        try:
            points = cycles_of(run)
        except FileNotFoundError as missing:
            lines += [f"**{os.path.basename(run)}** ({arm}): not measured, no {os.path.basename(missing.filename)}", ""]
            continue
        lines += [f"**{os.path.basename(run)}** ({arm})", "",
                  "| Cycle, point | " + " | ".join(title for _, title in COLUMNS) + " | by arena (large + bins) |",
                  "|---" * (len(COLUMNS) + 2) + "|"]
        for (cycle, point), got in points.items():
            if point not in ("alone", "after"):
                continue
            by_arena = ", ".join(f"{nr}: {mb(large)} + {mb(bins)}" for nr, large, bins in got.get("arenas", []))
            lines.append(f"| {cycle}, {point} | " + " | ".join(mb(got.get(key)) for key, _ in COLUMNS) + f" | {by_arena} |")
            arms.setdefault((arm, point), []).append((os.path.basename(run), got))
        lines.append("")
    top = ["| Arm, point | cycles | footprint: median (range) | each run's median | native pages | in huge pages | allocated |",
           "|---|---|---|---|---|---|---|"]

    def spread(values):
        values = [v for v in values if v is not None]
        return f"{mb(statistics.median(values))} ({mb(min(values))} to {mb(max(values))})" if values else "-"

    for (arm, point), rows in sorted(arms.items(), key=lambda item: (item[0][1], item[0][0])):
        by_run = {}
        for run, got in rows:
            by_run.setdefault(run, []).append(got["footprint"])
        top.append(f"| {arm}, {point} | {len(rows)} | {spread([g['footprint'] for _, g in rows])} | "
                   + ", ".join(mb(statistics.median(v)) for v in by_run.values()) + " | "
                   + " | ".join(spread([g.get(key) for _, g in rows]) for key in ("native", "huge", "allocated")) + " |")
    return "\n".join(["MB of 1,024 KB; the footprint is the release check's own read.", ""] + top + [""] + lines)


def self_test():
    text = """uptime 101.25 300.00
pid 4242
thp_fault_alloc 7
thp_split_pmd 3
70000000-70400000 rw-p 00000000 00:00 0                                  [anon:libc_malloc]
Size:               4096 kB
Rss:                2100 kB
Private_Dirty:      2100 kB
AnonHugePages:      2048 kB
Swap:                 12 kB
VmFlags: rd wr mr mw me nr
70400000-70500000 rw-p 00000000 00:00 0                                  [anon:dalvik-main space (region space)]
Size:               1024 kB
Private_Dirty:       400 kB
AnonHugePages:         0 kB
70500000-70600000 r-xp 00001000 fd:00 991                                /system/lib64/libc.so
Private_Dirty:         8 kB
70600000-70700000 rw-p 00000000 00:00 0
Private_Dirty:        16 kB
"""
    got = read_smaps(text)
    assert got["pid"] == "4242" and got["uptime"] == 101.25
    assert got["counters"]["thp_fault_alloc"] == 7 and got["counters"]["thp_collapse_alloc"] == -1
    native = got["sums"]["native"]
    assert (native["Private_Dirty"], native["AnonHugePages"], native["Swap"]) == (2100, 2048, 12), native
    assert [got["sums"][k]["Private_Dirty"] for k in KINDS] == [2100, 400, 16, 8], got["sums"]
    assert read_smaps("") is None and read_smaps("uptime 1 2\npid 5\n") is None
    xml = ('<malloc version="jemalloc-1"><heap nr="0"><allocated-large>2097152</allocated-large><allocated-huge>0'
           '</allocated-huge><allocated-bins>1048576</allocated-bins><bins-total>1048576</bins-total></heap>'
           '<heap nr="1"><allocated-large>1024</allocated-large><allocated-huge>0</allocated-huge>'
           '<allocated-bins>0</allocated-bins></heap></malloc>')
    assert arenas(xml) == [(0, 2048, 1024), (1, 1, 0)], arenas(xml)
    with tempfile.TemporaryDirectory() as root:
        run = os.path.join(root, "now-1")
        os.makedirs(os.path.join(run, "memory", "dumps"))
        os.makedirs(os.path.join(run, "pages", "points"))
        files = {
            "arm": "now\n",
            "memory/cycles.tsv": "1\talone\tfootprint\t39164\n1\talone\tpss\t49881\n1\tload\tfootprint\t52404\n",
            "memory/dumps/cycle1-alone.txt": "  Native Heap    31146    31004        0        0    27736    22877     4858\n",
            "memory/dumps/cycle1-load.txt": "nothing\n",
            "pages/series.tsv": "\t".join(["uptime", "at", "native.AnonHugePages", "java.AnonHugePages",
                                           "native.Private_Dirty"]) + "\n1.0\t-\t1\t1\t1\n2.0\tcycle1-alone\t20480\t0\t31004\n",
            "pages/points/cycle1-alone.malloc.xml": xml,
        }
        for name, body in files.items():
            with open(os.path.join(run, name), "w", encoding="utf-8") as out:
                out.write(body)
        said = report([run])
        assert "| 1, alone | 38.2 | 30.3 | 20.0 | 27.1 | 22.3 | 0.0 | 0: 2.0 + 1.0, 1: 0.0 + 0.0 |" in said, said
        assert "| now, alone | 1 | 38.2 (38.2 to 38.2) | 38.2 | 30.3 (30.3 to 30.3) | 20.0 (20.0 to 20.0) |" in said, said
        assert "load" not in said, said
        os.remove(os.path.join(run, "pages", "series.tsv"))
        assert "not measured, no series.tsv" in report([run])
    print("ok: pages.py reads smaps, malloc_info and a run's tables")


def main(args):
    if args == ["--self-test"]:
        self_test()
    elif args[:1] == ["sample"] and len(args) >= 2:
        given = dict(zip(args[2::2], args[3::2]))
        sample(args[1], given["--memory"], given["--package"], float(given.get("--every", "3")))
    elif args[:1] == ["report"] and len(args) > 1:
        print(report(args[1:]))
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
