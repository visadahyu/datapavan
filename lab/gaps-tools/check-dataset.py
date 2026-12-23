#!/usr/bin/env python3
"""An independent check of the platform gaps' dataset (ADR 0048): Python's standard library alone, sharing no code with the tools that
make the rows (lab/gaps-tools/src), so that a mistake in them is not repeated here.

    python3 -I check-dataset.py [docs/platform-gaps]

It checks results.csv's columns, words, dates and keys; every rate and interval, computed again from the counts of the boots; each row
against its run's own files (the build, the image, the commit, the captures' digest, the run's rows); the counts of short-lived, of the
resolver's part under the reference observer and of the shared cache, counted again from the raw flows; the ledger against the runs; and the README's tables
and links against results.csv and the files. Exit 0 when nothing is wrong, 1 with a line for each problem.
"""
import collections, csv, datetime, hashlib, math, pathlib, re, sys

COLUMNS = """behaviour part android api image image_revision archive_sha1 image_files_sha256 fingerprint security_patch play_update
resolver emulator result measured trials events rate ci95 ci95_boots source source_read advanced probe_commit date run capture_sha256
boots observers repeated replicated device maker maker_version""".split()
PARTS = {"vpn-seen": ["-"], "appops-closed": ["-"], "proc-net": ["-"], "loopback": ["-", "no-internet"], "indicators": ["-"],
         "webview": ["-"], "short-lived": ["udp", "tcp"], "one-vpn": ["slot", "owner", "advanced"], "lockdown": ["tunnel-up"],
         "adb-trace": ["grant", "special", "listener", "install", "advanced"],
         "carried-by-system": ["download", "tab", "push", "resolver-off", "resolver-opportunistic", "resolver-hostname",
                               "resolver-cache-answer", "resolver-cache-nxdomain"]}
API = {"10": "29", "11": "30", "12": "31", "13": "33", "14": "34", "15": "35", "16": "36", "17": "37"}
RESULTS = {"held", "not held", "in part", "not run", "measured"}
EVENTS = {"refused", "failed", "quiet-no", "done", "promoted", "not-promoted", "held", "void", "not-restored", "session"}
LAB = "org.visadahyu.lab.gapsprobe"
problems, notes = [], []


def problem(text):
    problems.append(text)


# ---- statistics, written from the README's Method and from textbooks

def t_quantile(df, p=0.975):
    """Student's t quantile, by bisection on Simpson's integral of the density."""
    c = math.exp(math.lgamma((df + 1) / 2) - math.lgamma(df / 2)) / math.sqrt(df * math.pi)

    def below(x):
        n = 4000
        h = x / n
        f = lambda u: c * (1 + u * u / df) ** (-(df + 1) / 2)
        return 0.5 + h / 3 * (f(0) + f(x) + sum((4 if i % 2 else 2) * f(i * h) for i in range(1, n)))
    low, high = 0.0, 100.0
    for _ in range(60):
        mid = (low + high) / 2
        low, high = (mid, high) if below(mid) < p else (low, mid)
    return low


T = {}


def score(p, n, z):
    centre = p + z * z / (2 * n)
    half = z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n))
    return max(0.0, (centre - half) / (1 + z * z / n)), min(1.0, (centre + half) / (1 + z * z / n))


def wilson(y, n):
    return score(y / n, n, 1.959963984540054)


def over_boots(boots):
    boots = [(y, m) for y, m in boots if m]
    k = len(boots)
    n = sum(m for _, m in boots)
    p = sum(y for y, _ in boots) / n
    deff = 1.0
    if 0 < p < 1:
        v = k / (k - 1) * sum((y - p * m) ** 2 for y, m in boots) / n ** 2
        deff = max(1.0, v / (p * (1 - p) / n))
    t = T.setdefault(k - 1, t_quantile(k - 1))
    return deff, score(p, n / deff, t)


def mover(p1, i1, p2, i2):
    d = p1 - p2
    return (d - math.sqrt((p1 - i1[0]) ** 2 + (i2[1] - p2) ** 2), d + math.sqrt((i1[1] - p1) ** 2 + (p2 - i2[0]) ** 2))


def near(text, pair, where, what, sep="-"):
    """Whether "low-high" (or "low to high"), three decimals, is the pair within a rounding of its last digit."""
    m = re.fullmatch(r"(-?\d\.\d{3})" + re.escape(sep) + r"(-?\d\.\d{3})", text)
    if not m or any(abs(float(a) - b) > 0.00051 for a, b in zip(m.groups(), pair)):
        problem(f"{where}: {what} is {text!r}, computed again {pair[0]:.4f}{sep}{pair[1]:.4f}")


# ---- files

def fields(path):
    """A run.txt or image.txt: the first word of a line, and the rest."""
    out = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        name, _, value = line.partition(" ")
        out.setdefault(name, value)
    return out


def boot_dirs(run):
    dirs = [d for d in run.iterdir() if d.is_dir() and re.fullmatch(r"(boot|session)-\d+", d.name)]
    return sorted(dirs, key=lambda d: int(d.name.split("-")[1]))


def uid_of(boot, package):
    for line in (boot / "uids.txt").read_text(encoding="utf-8").splitlines():
        m = re.match(r"(?:package:)?(\S+) uid:(\d+)", line)
        if m and m[1] == package:
            return m[2]
    return None


def flows(path):
    return [line.split(" ") for line in path.read_text(encoding="utf-8").splitlines() if line.startswith(("udp ", "tcp "))]


def count_short_lived(boot, step):
    """(closed sockets without an owner or, for kept-open ones, the same; trials), each trial's flow found by its local port."""
    ports = re.findall(rf"^short-lived {step} trial=\d+ local=(\d+)$", (boot / "probe.log").read_text(encoding="utf-8"), re.M)
    proto = step.split("-")[0]
    owner = {}
    for f in flows(boot / f"flows-{step}.txt"):
        if f[0] == proto and ":" in f[1]:
            owner[f[1].rsplit(":", 1)[1]] = f[3]
    return sum(owner.get(p) == "-" for p in ports), len(ports), sum(p not in owner for p in ports)


def count_cache(boot, kind, api):
    """[normal trials whose peer's lookup left no flow of its own, normal trials, zero trials whose lookup reached the VPN, zero trials].
    A trial over which Advanced answered from the network's resolver, or not at all, or lost count of an owner, is excluded, as M1 registered."""
    peer = "1051" if api == "29" else uid_of(boot, LAB + ".peer")
    ttl, last, before, got = None, "", "", [0, 0, 0, 0]
    state, seen, blocks = collections.defaultdict(str), collections.defaultdict(set), {}
    for line in (boot / f"cache-{kind}.txt").read_text(encoding="utf-8").splitlines():
        w = line.split(" ")
        if w[0] == "block":
            ttl = re.search(r"ttl=(\w+)", line)[1]
        if w[0] not in ("start", "probe", "peer") or len(w) < 3:
            continue
        if w[2] == "read":
            if w[0] == "probe":
                before = last
                blocks[w[1]] = (ttl, before)
            last = (w[0], w[1])
        elif w[2] == "dns-answers":
            state[last] += " ".join(re.findall(r"(?:network|failed) \d+", line))
        elif w[2] == "counters":
            state[last] += line.split("length=")[1]
        elif w[2] == "flow":
            seen[w[0], w[1]].add(tuple(w[3:7]))
    for trial, (block, start) in blocks.items():
        if state[start] != state["peer", trial]:
            continue
        old = {f[:3] for f in seen["probe", trial]}
        reached = any(f[:3] not in old and f[3] == peer for f in seen["peer", trial])
        got[1 if block == "normal" else 3] += 1
        got[0] += block == "normal" and not reached
        got[2] += block != "normal" and reached
    return got


# ---- one row

def boots_of(row):
    """The counts "boots" gives: [(number, observer, events, trials) or (number, observer, None, word)]."""
    out = []
    for piece in row["boots"].split("; "):
        m = re.fullmatch(r"(\d+) (\w+) (?:(\d+)/(\d+)|(.+))", piece)
        if m:
            out.append((int(m[1]), m[2], int(m[3]), int(m[4])) if m[3] else (int(m[1]), m[2], None, m[5]))
    return out


def check_words(row, where):
    if row["part"] not in PARTS.get(row["behaviour"], []):
        problem(f"{where}: no such behaviour and part")
    if API.get(row["android"]) != row["api"]:
        problem(f"{where}: Android {row['android']} is not API {row['api']}")
    if row["result"] not in RESULTS:
        problem(f"{where}: result {row['result']!r}")
    phone = row["device"] != "emulator"
    hexes = {"image_files_sha256": 64, "probe_commit": 12, "capture_sha256": 64}
    for name, digits in hexes.items():
        if not (re.fullmatch(f"[0-9a-f]{{{digits}}}", row[name]) or (phone and row[name] == "-")):
            problem(f"{where}: {name} is {row[name]!r}")
    if not phone:
        if not re.fullmatch(r"[0-9a-f]{40}|not-in-sdk-cache", row["archive_sha1"]):
            problem(f"{where}: archive_sha1")
        if f"android-{row['api']}" not in row["image"]:
            problem(f"{where}: image {row['image']} is not API {row['api']}'s")
        if (row["maker"], row["maker_version"]) != ("-", "-"):
            problem(f"{where}: an emulator's row with a maker")
    else:
        for name in ("image", "image_revision", "archive_sha1", "image_files_sha256", "emulator", "capture_sha256"):
            if row[name] != "-":
                problem(f"{where}: a phone's row with {name}")
    for name, pattern in {"security_patch": r"\d{4}-\d\d-\d\d", "play_update": r"\d{4}-\d\d|none|unread", "date": r"\d{4}-\d\d-\d\d",
                          "resolver": r"\S+@\d+|none|unread", "trials": r"\d+", "events": r"\d+|-",
                          "source_read": r"-|\d{4}-\d\d-\d\d(( |:|;|,).*)?"}.items():
        if not re.fullmatch(pattern, row[name]):
            problem(f"{where}: {name} is {row[name]!r}")
    for day in re.findall(r"\d{4}-\d\d-\d\d", " ".join((row["date"], row["source_read"], row["security_patch"]))):
        datetime.date.fromisoformat(day)
    if row["source_read"] == "-" and row["result"] != "not run":
        notes.append(f"{where}: its source has no date (source_read is -)")
    for name in COLUMNS:
        if row[name] == "" or row[name] != row[name].strip() or "\n" in row[name]:
            problem(f"{where}: {name} is empty, padded or of several lines")


def check_numbers(row, where):
    boots = boots_of(row)
    takes = "advanced" if any(b[1] == "advanced" for b in boots) else None
    counted = [(b[2], b[3]) for b in boots if b[2] is not None and (takes is None or b[1] == takes)]
    timing = row["behaviour"] == "short-lived" or row["part"].startswith("resolver-")
    if not timing:
        if (row["trials"], row["events"], row["rate"], row["ci95"], row["ci95_boots"]) != ("1", "-", "-", "-", "-"):
            problem(f"{where}: a one-trial row with counts")
        return
    n = int(row["trials"])
    y = None if row["events"] == "-" else int(row["events"])
    if counted and y is not None and (sum(b[0] for b in counted), sum(b[1] for b in counted)) != (y, n):
        problem(f"{where}: its boots sum to {sum(b[0] for b in counted)}/{sum(b[1] for b in counted)}, the row says {y}/{n}")
    if row["rate"] == "-":
        if (row["ci95"], row["ci95_boots"]) != ("-", "-"):
            problem(f"{where}: an interval without a rate")
        return
    if n < 100:
        problem(f"{where}: a rate on {n} trials, under the 100 that ADR 0048 asks for")
    if f"{y / n:.3f}" != row["rate"]:
        problem(f"{where}: rate {row['rate']}, {y}/{n} is {y / n:.3f}")
    near(row["ci95"], wilson(y, n), where, "ci95")
    deff, interval = over_boots(counted)
    near(row["ci95_boots"], interval, where, "ci95_boots")
    m = re.search(r"design effect (\d+\.\d\d) over (\d+) (?:boots|sessions)", row["boots"])
    if not m or abs(float(m[1]) - deff) > 0.0051 or int(m[2]) != sum(b[1] > 0 for b in counted):
        problem(f"{where}: design effect {m and m[0]}, computed again {deff:.3f} over {len(counted)}")


def check_observers(row, where):
    if not (row["behaviour"] == "short-lived" or row["part"].startswith("resolver-")):
        return
    boots = boots_of(row)
    for observer, name in (("advanced", "Advanced"), ("reference", "the reference")):
        mine = [b for b in boots if b[1] == observer and b[2] is not None]
        said = re.search(name + (r" (?:held|in part|not held|measured),? (\d+)/(\d+)" if row["behaviour"] == "short-lived" else r" (\d+)/(\d+)"),
                         row["observers"])
        if mine and said and (sum(b[2] for b in mine), sum(b[3] for b in mine)) != (int(said[1]), int(said[2])):
            problem(f"{where}: observers says {name} {said[1]}/{said[2]}, its boots {sum(b[2] for b in mine)}/{sum(b[3] for b in mine)}")
    m = re.search(r"difference (-?\d\.\d{3} to -?\d\.\d{3})", row["observers"])
    if m:
        a, r = ([(b[2], b[3]) for b in boots if b[1] == o and b[2] is not None] for o in ("advanced", "reference"))
        pa, pr = (sum(y for y, _ in s) / sum(n for _, n in s) for s in (a, r))
        near(m[1], mover(pa, over_boots(a)[1], pr, over_boots(r)[1]), where, "the observers' difference", " to ")


def check_run(root, row, where):
    if not re.fullmatch(r"runs/\d{8}T\d{6}Z-[A-Za-z0-9-]+", row["run"]) or not (root / row["run"]).is_dir():
        return problem(f"{where}: its run {row['run']} is not in runs/")
    run = root / row["run"]
    said = fields(run / "run.txt")
    for name, want in (("behaviour", row["behaviour"]), ("android", row["android"]), ("api", row["api"]), ("probe_commit", row["probe_commit"])):
        if said.get(name) != want:
            problem(f"{where}: {name} is {want}, its run.txt says {said.get(name)}")
    stamp = run.name.split("-")[0]
    if f"{stamp[:4]}-{stamp[4:6]}-{stamp[6:8]}" != row["date"] or not said.get("date", "").startswith(row["date"]):
        problem(f"{where}: date {row['date']}, its run is {run.name}, dated {said.get('date')}")
    boots = boot_dirs(run)
    if len(boots) != int(said.get("boots", said.get("sessions", 0))):
        problem(f"{where}: {len(boots)} boots in its run, run.txt says {said.get('boots', said.get('sessions'))}")
    if boots and row["boots"] != "-" and [b[0] for b in boots_of(row)] != [int(b.name.split("-")[1]) for b in boots]:
        problem(f"{where}: its boots are not its run's")
    for at in boots or [run]:
        image = fields(at / "image.txt")
        for name in ("image", "image_revision", "archive_sha1", "image_files_sha256", "fingerprint", "security_patch", "play_update",
                     "resolver", "emulator", "maker", "maker_version"):
            if name in image and image[name] != row[name]:
                problem(f"{where}: {name} is {row[name]!r}, {at.relative_to(root)}/image.txt says {image[name]!r}")
        if fields(at / "run.txt").get("probe_commit") != row["probe_commit"]:
            problem(f"{where}: {at.name} ran another commit")
    if row["device"] == "emulator":
        if boots:
            lines = "".join(f"{fields(b / 'run.txt')['capture_sha256']}  {b.name}\n" for b in boots)
            capture = hashlib.sha256(lines.encode()).hexdigest()
        else:
            capture = said.get("capture_sha256")
        if capture != row["capture_sha256"]:
            problem(f"{where}: capture_sha256 is not its run's")
    check_own_rows(root, run, row, where)
    observers = said.get("observers", "").split(",")
    if boots and row["boots"] != "-" and observers != [""] and row["behaviour"] != "adb-trace" and [b[1] for b in boots_of(row)] != observers:
        problem(f"{where}: its boots' observers are not run.txt's")
    check_raw(row, where, boots)


def check_own_rows(root, run, row, where):
    """The row against the one its run gave: the words that a later reading may change (a source, its date, a repeat) are set apart."""
    with open(run / "rows.csv", newline="", encoding="utf-8") as f:
        own = [r for r in csv.reader(f) if r[:2] == [row["behaviour"], row["part"]]]
    if len(own) != 1:
        return problem(f"{where}: {len(own)} rows of it in its run's rows.csv")
    # The runs of 2026-11-14 are of before the boots' columns, and those before M6 of before the phone's.
    names = [c for c in COLUMNS[:31] if c not in ("ci95_boots", "boots", "observers")] if len(own[0]) == 28 else COLUMNS[:len(own[0])]
    for name, value in zip(names, own[0]):
        if value != row[name] and name not in ("source", "source_read", "advanced", "repeated", "replicated"):
            differs[name].append(where)


differs = collections.defaultdict(list)
recounted = collections.Counter()


def check_raw(row, where, dirs):
    """The counts again, from the flows and the probe's lines."""
    if not dirs or row["boots"] == "-":
        return
    for boot, said in zip(dirs, boots_of(row)):
        if said[2] is None:
            continue
        if row["behaviour"] == "short-lived":
            y, n, lost = count_short_lived(boot, row["part"] + "-closed")
            oy, on, _ = count_short_lived(boot, row["part"] + "-open")
            if oy or not on:
                problem(f"{where}: {boot.name}: {oy} of {on} kept-open sockets without an owner")
        elif row["part"].startswith("resolver-cache-"):
            y, n, reached, zeros = count_cache(boot, row["part"].rsplit("-", 1)[1], row["api"])
            if reached != zeros:
                problem(f"{where}: {boot.name}: {reached} of {zeros} control lookups reached the VPN")
        elif row["part"] in ("resolver-off", "resolver-opportunistic") and said[1] == "reference":
            step = "resolve-" + row["part"].split("-")[1]
            asked = set(re.findall(rf"^carried-by-system {step} trial=\d+ name=(\S+)", (boot / "probe.log").read_text(encoding="utf-8"), re.M))
            uid = uid_of(boot, LAB)
            y, n = len(asked & {f[9] for f in flows(boot / f"flows-{step}.txt") if len(f) > 9 and f[3] == uid}), len(asked)
        else:
            continue
        recounted[row["behaviour"] + " " + row["part"]] += 1
        if (y, n) != said[2:]:
            problem(f"{where}: {boot.name} ({said[1]}) counted again {y}/{n}, the row says {said[2]}/{said[3]}")


# ---- the ledger, the README

def check_ledger(root, rows):
    with open(root / "ledger.csv", newline="", encoding="utf-8") as f:
        ledger = list(csv.DictReader(f))
    runs = {p.name for p in (root / "runs").iterdir()}
    promoted = {l["attempt"] for l in ledger if l["event"] == "promoted"}
    for number, l in enumerate(ledger, 2):
        if None in l.values() or None in l or not re.fullmatch(r"\d{4}-\d\d-\d\dT\d\d:\d\d:\d\dZ", l["when"]) or l["event"] not in EVENTS:
            problem(f"ledger.csv:{number}: not a line of the ledger")
        elif l["attempt"][0].isdigit() and l["when"].replace("-", "").replace(":", "") < l["attempt"].split("-")[0]:
            problem(f"ledger.csv:{number}: its event is before its attempt")
        if re.search(r"/home/|/Users/|/root/", ",".join(map(str, l.values()))):
            problem(f"ledger.csv:{number}: names a folder of the computer that ran it")
    for run in sorted(promoted - runs):
        problem(f"ledger.csv: {run} was promoted and is not in runs/")
    first = min((l["attempt"] for l in ledger), default="")
    for run in sorted(runs - promoted):
        if run > first:
            problem(f"runs/{run} is in no 'promoted' line of the ledger")
    used = {r["run"].split("/")[1] for r in rows}
    for run in sorted(runs - used):
        if run > first:
            problem(f"runs/{run} gives no row")
        else:
            earlier.append(run)
    return ledger


earlier = []


def cells(line):
    return [c.strip().replace("\\|", "|") for c in re.split(r"(?<!\\)\|", line.strip())[1:-1]]


def table(text, name):
    block = re.search(rf"<!-- {name}: .*?-->\n(.*?)<!-- {name} end -->", text, re.S)
    tables, now = [], None
    for line in block[1].splitlines():
        if not line.startswith("|"):
            now = None
        elif now is None:
            now = [cells(line)]
            tables.append(now)
        elif not re.fullmatch(r"[|\-: ]+", line):
            now.append(cells(line))
    return tables


def check_readme(root, rows):
    text = (root / "README.md").read_text(encoding="utf-8")
    order = lambda r: (r["behaviour"], r["part"], r["android"])

    def compare(shown, wanted, what):
        shown, wanted = collections.Counter(map(tuple, shown)), collections.Counter(map(tuple, wanted))
        for r in (shown - wanted):
            problem(f"README's {what}: a line that results.csv does not give: {' | '.join(r)[:200]}")
        for r in (wanted - shown):
            problem(f"README's {what}: a row of results.csv that it does not show: {' | '.join(r)[:200]}")
    emulator = [r for r in rows if r["device"] == "emulator"]
    phone = [r for r in rows if r["device"] != "emulator"]
    bare = lambda s: re.sub(r"\s+", " ", s.replace("`", ""))
    main = table(text, "results")[0]
    compare([[bare(c) for c in (r[0], r[1], r[2], r[3], r[4], r[9], r[10])] + [re.search(r"\((.*?)\)", r[8])[1]] for r in main[1:]],
            [[bare(r[c]) for c in ("behaviour", "part", "android", "result", "measured", "observers", "repeated", "run")] for r in emulator], "results")
    compare([[r[5]] for r in main[1:]], [[counts(r)] for r in emulator], "counts")
    phones = table(text, "phones")
    compare([[bare(c) for c in (r[0], r[1], r[2], r[3], r[4], r[5], r[6], r[7], r[8])] + [re.search(r"\((.*?)\)", r[11])[1]] for r in phones[1][1:]],
            [[r["device"], r["android"], r["behaviour"], r["part"], r["result"], bare(r["measured"]), counts(r), r["boots"], bare(r["observers"]), r["run"]] for r in phone], "phones")
    images = table(text, "images")[0]
    compare([[bare(c) for c in r] for r in images[1:]],
            {(f"{r['android']} (API {r['api']})", f"{r['image']} r{r['image_revision']}", r["archive_sha1"], r["image_files_sha256"], r["fingerprint"],
              r["security_patch"], r["play_update"], r["resolver"], r["emulator"]) for r in emulator}, "images")
    for page in sorted(root.glob("*.md")):
        body = page.read_text(encoding="utf-8")
        for target in set(re.findall(r"\]\(([^)\s]+)\)", body)):
            if target.startswith(("http://", "https://", "#", "mailto:")):
                links[target].add(page.name)
            elif not (root / target.split("#")[0]).exists():
                (problem if target.startswith(("runs", "M", "m", "results", "ledger", "DATASET")) else notes.append)(f"{page.name}: its link {target} is not here")


links = collections.defaultdict(set)


def counts(r):
    if r["events"] == "-":
        return "-"
    if r["rate"] == "-":
        return f"{r['trials']}: {r['events']}, - (-)"
    return f"{r['trials']}: {r['events']}, {r['rate']} ({r['ci95']}; {r['ci95_boots']})"


def main():
    root = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "docs/platform-gaps")
    with open(root / "results.csv", newline="", encoding="utf-8") as f:
        raw = list(csv.reader(f))
    if raw[0] != COLUMNS or any(len(r) != len(COLUMNS) for r in raw):
        sys.exit("results.csv: not the columns the README defines")
    rows = [dict(zip(COLUMNS, r)) for r in raw[1:]]
    seen = set()
    for number, row in enumerate(rows, 2):
        where = f"results.csv:{number} {row['behaviour']} {row['part']} {row['android']}{'' if row['device'] == 'emulator' else ' ' + row['device']}"
        key = (row["behaviour"], row["part"], row["android"], row["device"])
        if key in seen:
            problem(f"{where}: a second row of the same behaviour, part, version and device")
        seen.add(key)
        for check in (check_words, check_numbers, check_observers):
            check(row, where)
        check_run(root, row, where)
    ledger = check_ledger(root, rows)
    check_readme(root, rows)
    for name, where in differs.items():
        problem(f"{name}: {len(where)} rows differ from their run's own rows.csv: {'; '.join(where[:30])}")
    print(f"{len(rows)} rows, {len(ledger)} ledger lines, {len(list((root / 'runs').iterdir()))} runs, {len(earlier)} of them before the ledger and in no row")
    print("boots counted again from their raw flows: " + ", ".join(f"{k} {v}" for k, v in sorted(recounted.items())))
    for n in notes:
        print("note: " + n)
    for p in problems:
        print(p, file=sys.stderr)
    sys.exit(1 if problems else 0)


main()
