#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""What the network part's memory is made of on Android 10's emulator, beside the release check that gates it
(docs/network-memory.md, "Freed pages given back"; docs/ci-flakes.md, run 50988501718): lab/android10-pages/run.sh runs
scripts/verify-network-release.sh unchanged and this reads the network process next to it.

    python3 -I lab/android10-pages/pages.py sample OUT --memory DIR --package PKG [--every S]
        until a TERM: every S seconds (3) the network process's /proc/<pid>/smaps summed by what the memory is, with the
        kernel's counters of huge pages, to OUT/series.tsv; and at each point the release check reads (a new
        DIR/dumps/cycle<N>-<point>.txt.kb), the whole smaps to OUT/points/, and at `alone` the allocator's own account by
        arena (`am dumpheap -m`, bionic's malloc_info) and what its pages hold (`content`). The first seconds of each
        network process, some 25 reads a second, go to OUT/early.txt, with Android's own events of its start beside them
        (OUT/events.txt). An emulator only: these need root (`su 0`).
    python3 -I lab/android10-pages/pages.py content PID
        the native heap's pages now, by run of touched pages: how many, how many of them all zeros, and each large run's
        first bytes; nothing else of what they hold is kept
    python3 -I lab/android10-pages/pages.py who DUMP [--least KB]
        the largest live allocations of a malloc debug dump (`am dumpheap -n`), summed by the code that made them
    python3 -I lab/android10-pages/pages.py cpu ROUNDS.tsv
        the engine's CPU time of two builds in turn (lab/android10-pages/cpu.sh): fails where B costs 5 % or more over A
        with an exact one-sided p of at most 0.05, as BH8's comparison does
    python3 -I lab/android10-pages/pages.py report RUN...
        the runs' cycles at `alone` and `after`, and each arm's medians, as Markdown
    python3 -I lab/android10-pages/pages.py --self-test

KB throughout, as smaps and dumpsys give them; the tables are in MB of 1,024 KB.
"""
import importlib.util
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
EARLY_SCRIPT = "/data/local/tmp/datapavan-early.sh"
EARLY_OUT = "/data/local/tmp/datapavan-early.txt"
# Run as root for as long as the run: each new process's first reads, the native and the Java heap's huge and private
# dirty KB, and each native mapping that holds huge pages.
EARLY_TEXT = """name=$1 out=$2 last=
while [ ! -e $out.stop ]; do
  p=$(pidof $name); p=${p%% *}
  if [ -n "$p" ] && [ "$p" != "$last" ]; then
    last=$p n=0
    while [ $n -lt 80 ] && [ -r /proc/$p/smaps ]; do
      read up idle </proc/uptime
      awk -v at="$up $p" '/^[0-9a-f]+-[0-9a-f]+ /{ k = index($0, "[anon:libc_malloc]") > 0; j = index($0, "dalvik-") > 0; a = $1 }
        $1 == "AnonHugePages:" { if (k) { h += $2; if ($2 > 0) s = s " " a ":" $2 } if (j) jh += $2 }
        $1 == "Private_Dirty:" { if (k) d += $2; if (j) jd += $2 }
        END { print at, "native", d + 0, h + 0, "java", jd + 0, jh + 0, "at" s }' /proc/$p/smaps >>$out
      n=$((n + 1)); sleep 0.02
    done
  fi
  sleep 0.05
done
"""
PAGE = 4096
KINDS = ["native", "java", "other-anon", "file"]
FIELDS = ["Size", "Rss", "Private_Dirty", "Swap", "AnonHugePages"]
COUNTERS = ["thp_fault_alloc", "thp_collapse_alloc", "thp_split_page", "thp_split_pmd"]
HEADER = re.compile(r"^[0-9a-f]+-[0-9a-f]+ [-rwxps]{4} [0-9a-f]+ \S+ (\d+) *(.*)$")
FIELD = re.compile(r"^(\w+): +(\d+) kB$")


def kind(name, inode):
    """What a mapping is, as Android's Debug.getMemoryInfo tells the native heap: the allocator's by its name (jemalloc's on
    Android 10, Scudo's from 11)."""
    if name in ("[heap]", "[anon:libc_malloc]") or name.startswith("[anon:scudo:"):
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


def adb_bytes(*args, timeout=30):
    try:
        return subprocess.run(["adb", *args], stdin=subprocess.DEVNULL, capture_output=True, timeout=timeout,
                              check=False).stdout
    except subprocess.TimeoutExpired:
        return b""


def adb(*args, timeout=30):
    return adb_bytes(*args, timeout=timeout).decode("utf-8", "replace").replace("\r\n", "\n")


def push(text, path):
    with tempfile.NamedTemporaryFile("w", suffix=".sh") as script:
        script.write(text)
        script.flush()
        adb("push", script.name, path)


def native_maps(text):
    """The native heap's mappings in smaps, as (first page, pages)."""
    out = []
    for line in text.splitlines():
        header = HEADER.match(line)
        if header and kind(header.group(2).strip(), header.group(1)) == "native":
            first, end = (int(part, 16) for part in line.split()[0].split("-"))
            out.append((first // PAGE, (end - first) // PAGE))
    return out


def runs_of(maps, pagemap):
    """The runs of pages present in the mappings, as (first page, pages, of them the process's own): bit 63 of each entry
    says present, bit 56 mapped by this process alone."""
    out, at = [], 0
    for first, pages in maps:
        run = None
        for n in range(pages):
            entry = int.from_bytes(pagemap[at + 8 * n:at + 8 * n + 8], "little")
            if entry >> 63 & 1:
                if run is None:
                    run = [first + n, 0, 0]
                    out.append(run)
                run[1] += 1
                run[2] += entry >> 56 & 1
            else:
                run = None
        at += 8 * pages
    return [tuple(run) for run in out]


def describe(runs, data):
    """Lines on the runs' content: the totals, then each run of 128 KB or more. A page of zeros is one never written, or
    written with zeros."""
    zero, at, lines, pages, own = 0, 0, [], 0, 0
    nothing = bytes(PAGE)
    for first, count, mine in runs:
        body = data[at:at + count * PAGE]
        at += count * PAGE
        empty = sum(body[i * PAGE:(i + 1) * PAGE] == nothing for i in range(count))
        zero, pages, own = zero + empty, pages + count, own + mine
        if count * PAGE >= 128 * 1024:
            start = next((i for i in range(0, len(body), 16) if any(body[i:i + 16])), 0)
            lines.append(f"run\t{first * PAGE:x}\t{count * PAGE // 1024}\t{mine * PAGE // 1024}\t{empty * PAGE // 1024}\t"
                         f"{start}\t{body[start:start + 32].hex()}")
    return [f"total\t{pages * PAGE // 1024}\t{own * PAGE // 1024}\t{zero * PAGE // 1024}",
            "# total: KB present, the process's own, all zeros; run: address, KB, own, zeros, first written byte, 32 bytes"] + lines


def content(pid):
    maps = native_maps(adb("exec-out", f"su 0 cat /proc/{pid}/smaps"))
    if sum(pages for _, pages in maps) * PAGE > 512 << 20:
        return ["unread: the allocator reserves more than 512 MB (Scudo), too many pages to look through"]
    script = "/data/local/tmp/datapavan-content.sh"
    push("".join(f"dd if=/proc/{pid}/pagemap bs=8 skip={first} count={pages} 2>/dev/null\n" for first, pages in maps), script)
    pagemap = adb_bytes("exec-out", f"su 0 sh {script}")
    if not maps or len(pagemap) != 8 * sum(pages for _, pages in maps):
        return [f"unread: {len(pagemap)} bytes of the page map for {len(maps)} mappings"]
    runs = runs_of(maps, pagemap)
    push("".join(f"dd if=/proc/{pid}/mem bs={PAGE} skip={first} count={pages} 2>/dev/null\n" for first, pages, _ in runs), script)
    data = adb_bytes("exec-out", f"su 0 sh {script}")
    if len(data) != PAGE * sum(pages for _, pages, _ in runs):
        return [f"unread: {len(data)} bytes of {PAGE * sum(pages for _, pages, _ in runs)}"]
    return describe(runs, data)


def who(text, least=64):
    """The live allocations of a malloc debug dump of LEAST KB or more, summed by size and by the frames that made them;
    frames as the dump gives them (bt_info), or as the mapping and the offset in its file."""
    maps = []
    for line in text.partition("\nMAPS\n")[2].splitlines():
        found = re.match(r"^([0-9a-f]+)-([0-9a-f]+) \S+ ([0-9a-f]+) \S+ \d+ *(.*)$", line)
        if found:
            maps.append((int(found[1], 16), int(found[2], 16), int(found[3], 16), found[4]))

    def place(pc):
        for start, end, offset, name in maps:
            if start <= pc < end:
                return f"{os.path.basename(name) or 'no name'}+{pc - start + offset:x}"
        return f"{pc:x}"

    rows, total = [], 0
    lines = text.partition("\nMAPS\n")[0].splitlines()
    for at, line in enumerate(lines):
        found = re.match(r"^z \d+ +sz +(\d+) +num +(\d+) +bt(.*)$", line)
        if not found:
            continue
        size, number = int(found[1]), int(found[2])
        total += size * number
        if size < least * 1024:
            continue
        said = lines[at + 1].strip() if at + 1 < len(lines) else ""
        if said.startswith("bt_info"):
            frames = [f"{os.path.basename(lib)} {name or '+' + offset}" for lib, offset, name in
                      re.findall(r'\{"([^"]*)" ([0-9a-f]+) (?:"([^"]*)" [0-9a-f]+)?\}', said)]
        else:
            frames = [place(int(pc, 16)) for pc in found[3].split()]
        rows.append((size * number, size, number, frames))
    rows.sort(key=lambda row: -row[0])
    return total, rows


def cpu(path):
    """The engine's CPU time of builds A and B in turn; the lines to print, and whether B costs no more."""
    spec = importlib.util.spec_from_file_location(
        "network_memory", os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../scripts/network-memory.py"))
    gate = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(gate)
    rows, lines, good = table(path), [], True
    for work, title in (("load", "ticks (10 ms) for the load"), ("start", "ticks from the process's start to the load")):
        a, b = ([int(row[work]) for row in rows if row["build"] == build] for build in "AB")
        if len(a) < 5 or len(b) < 5 or statistics.median(a) < 20:
            lines.append(f"{title}: {len(a)} rounds of A and {len(b)} of B; at least 5 each and 20 ticks, or a rise could not show")
            good = False
            continue
        rise = statistics.median(b) / statistics.median(a) - 1
        p = gate.ranksum_p(a, b)
        higher = p <= gate.COMPARE_ALPHA and rise >= gate.COMPARE_FLOOR
        good = good and not higher
        lines.append(f"{title}: A {statistics.median(a):g} ({min(a)} to {max(a)}), B {statistics.median(b):g} ({min(b)} to "
                     f"{max(b)}), {rise:+.1%}, one-sided p {p:.3f}, {len(a)} and {len(b)} rounds: "
                     + ("B costs more" if higher else "no rise shown"))
    for what in ("faults", "seconds"):
        a, b = ([float(row[what]) for row in rows if row["build"] == build] for build in "AB")
        if a and b:
            lines.append(f"{what} over the load, not judged: A {statistics.median(a):g}, B {statistics.median(b):g}")
    return lines, good


def sample(out, memory, package, every):
    process = f"{package}:network"
    os.makedirs(os.path.join(out, "points"), exist_ok=True)
    push(DEVICE_TEXT, DEVICE_SCRIPT)
    push(EARLY_TEXT, EARLY_SCRIPT)
    adb("shell", f"su 0 rm -f {EARLY_OUT} {EARLY_OUT}.stop")
    early = subprocess.Popen(["adb", "shell", f"su 0 sh {EARLY_SCRIPT} {process} {EARLY_OUT}"], stdin=subprocess.DEVNULL,
                             stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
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
                    with open(os.path.join(out, "points", point.group(1) + ".content.tsv"), "w", encoding="utf-8") as kept:
                        kept.write("\n".join(content(got["pid"])) + "\n")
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
    adb("shell", f"su 0 touch {EARLY_OUT}.stop")
    try:
        early.wait(timeout=10)
    except subprocess.TimeoutExpired:
        early.kill()
    for name, text in (("early.txt", adb("exec-out", f"su 0 cat {EARLY_OUT}")),
                       ("events.txt", "\n".join(line for line in adb("logcat", "-d", "-b", "events", "-v", "monotonic").splitlines()
                                                if process in line or f"{package}/" in line))):
        with open(os.path.join(out, name), "w", encoding="utf-8") as kept:
            kept.write(text)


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
        held = os.path.join(run, "pages", "points", at + ".content.tsv")
        if os.path.exists(held):
            with open(held, encoding="utf-8") as text:
                said = text.readline().split("\t")
            if said[0] == "total":
                got["zeros"] = int(said[3])
        xml = os.path.join(run, "pages", "points", at + ".malloc.xml")
        if os.path.exists(xml):
            with open(xml, encoding="utf-8") as text:
                got["arenas"] = arenas(text.read())
        out[(cycle, point)] = got
    return out


def mb(kb):
    return "-" if kb is None else f"{kb / 1024:.1f}"


COLUMNS = [("footprint", "footprint"), ("native", "native pages"), ("huge", "of them in huge pages"),
           ("zeros", "of them all zeros"), ("mapped", "the heap's size"), ("allocated", "allocated"), ("java-huge", "Java heap in huge pages")]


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
    assert kind("[anon:scudo:primary]", "0") == "native" and kind("[anon:bionic TLS]", "0") == "other-anon"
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
            "pages/points/cycle1-alone.content.tsv": "total\t31004\t31004\t7168\n",
        }
        for name, body in files.items():
            with open(os.path.join(run, name), "w", encoding="utf-8") as out:
                out.write(body)
        said = report([run])
        assert "| 1, alone | 38.2 | 30.3 | 20.0 | 7.0 | 27.1 | 22.3 | 0.0 | 0: 2.0 + 1.0, 1: 0.0 + 0.0 |" in said, said
        assert "| now, alone | 1 | 38.2 (38.2 to 38.2) | 38.2 | 30.3 (30.3 to 30.3) | 20.0 (20.0 to 20.0) |" in said, said
        assert "load" not in said, said
        os.remove(os.path.join(run, "pages", "series.tsv"))
        assert "not measured, no series.tsv" in report([run])
    assert native_maps(text) == [(0x70000, 1024)], native_maps(text)
    here, mine = 1 << 63, 1 << 56
    entries = [0, here | mine, here, 0, 1 << 62, here | mine]
    runs = runs_of([(100, 4), (900, 2)], b"".join(e.to_bytes(8, "little") for e in entries))
    assert runs == [(101, 2, 1), (901, 1, 1)], runs
    pages = bytes(PAGE) + b"\x01" * PAGE + bytes(PAGE)
    assert describe(runs, pages)[0] == "total\t12\t8\t8", describe(runs, pages)
    large = describe([(16, 40, 40)], bytes(PAGE + 16) + b"seen" + bytes(39 * PAGE - 20))
    assert large[2] == f"run\t10000\t160\t160\t156\t{PAGE + 16}\t{(b'seen' + bytes(28)).hex()}", large
    dump = ("Android Native Heap Dump v1.2\n\nz 0  sz  4194304  num    2  bt 0000007000001010 0000007000002020\n"
            "z 0  sz   131072  num    1  bt 0000000000000001\n"
            '  bt_info {"/system/lib64/libhwui.so" 1a0 "make()" 10} {"/x/base.apk" 33 }\n'
            "z 0  sz      100  num    3  bt 1\nMAPS\n7000001000-7000003000 r-xp 00005000 fd:00 1    /system/lib64/libc.so\nEND\n")
    total, rows = who(dump)
    assert total == 8388608 + 131072 + 300, total
    assert [row[:3] for row in rows] == [(8388608, 4194304, 2), (131072, 131072, 1)], rows
    assert rows[0][3] == ["libc.so+5010", "libc.so+6020"] and rows[1][3] == ["libhwui.so make()", "base.apk +33"], rows
    with tempfile.TemporaryDirectory() as root:
        rounds = os.path.join(root, "rounds.tsv")

        def judged(b_load, rounds_of=6):
            with open(rounds, "w", encoding="utf-8") as out:
                out.write("round\tbuild\tstart\tload\tfaults\tseconds\n")
                for n in range(rounds_of):
                    out.write(f"{n}\tA\t{100 + n}\t{200 + n}\t5\t9.0\n{n}\tB\t{100 + n}\t{b_load + n}\t5\t9.0\n")
            return cpu(rounds)

        assert judged(200)[1] and judged(180)[1] and judged(206)[1], judged(206)
        assert not judged(230)[1] and "B costs more" in judged(230)[0][0], judged(230)
        assert not judged(200, rounds_of=4)[1], "four rounds cannot show a rise"
    print("ok: pages.py reads smaps, the page map, malloc_info, malloc debug's dump, a run's tables and the CPU rounds")


def main(args):
    if args == ["--self-test"]:
        self_test()
    elif args[:1] == ["sample"] and len(args) >= 2:
        given = dict(zip(args[2::2], args[3::2]))
        sample(args[1], given["--memory"], given["--package"], float(given.get("--every", "3")))
    elif args[:1] == ["content"] and len(args) == 2:
        print("\n".join(content(args[1])))
    elif args[:1] == ["who"] and len(args) in (2, 4):
        with open(args[1], encoding="utf-8", errors="replace") as text:
            total, rows = who(text.read(), int(args[3]) if len(args) == 4 else 64)
        print(f"{total / 1048576:.1f} MB live; those of the size asked, {sum(row[0] for row in rows) / 1048576:.1f} MB")
        for whole, size, number, frames in rows:
            print(f"{whole / 1048576:7.2f} MB = {number} x {size}: " + " < ".join(frames))
    elif args[:1] == ["cpu"] and len(args) == 2:
        lines, good = cpu(args[1])
        print("\n".join(lines))
        sys.exit(0 if good else 1)
    elif args[:1] == ["report"] and len(args) > 1:
        print(report(args[1:]))
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
