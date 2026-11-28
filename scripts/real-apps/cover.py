#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The real-apps lab's cover (T-PLAN Part D 3, audit 3.2, 3.3 and D-3): the apps of the frozen pool chosen so that each
of εxodus's 50 most prevalent trackers is embedded in at least k = 2 of them, by a greedy set cover.

  cover.py --page TRACKERS_PAGE --pool POOL.tsv --scans DIR --seed-file SEED [--k 2] [--add PACKAGE ...] [--out FILE]

- TRACKERS_PAGE is the saved copy of εxodus's tracker list that data/blocking/SOURCE pins (the Internet Archive copy
  of 2026-11-13): its SHA-256 must equal the one SOURCE records, or the cover is refused. It is ODbL, kept in the raw
  folder, never committed. Its top 50 is read with data/blocking/coverage.py's own parser.
- POOL.tsv is pool.py's frozen listing (date, category, rank, package, bucket).
- DIR holds lab.py scan's scan.json files; a tracker counts only where the scan found it embedded (its classes in the
  app), never only referenced.
- SEED is the file pool.py's seed was written to before the draw; ties between apps that cover as much are broken by
  the order a draw with that seed gives the pool.
Each step takes the app that meets the most remaining needs (a tracker needs k apps); it stops when no app meets one.
A tracker the pool holds in fewer than k apps is covered as far as the pool allows, and reported. The 2b classes of
audit 2.1 are added by name (--add). The output, with the inputs' hashes, is the record the plan asks for before any
launch: it is reproducible from the hashed listing, the seed and the pinned copy; Play's charts themselves are not.
"""
import argparse
import glob
import hashlib
import importlib.util
import json
import os
import random
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
BLOCKING_SOURCE = os.path.join(ROOT, "data", "blocking", "SOURCE")


def coverage_module():
    """data/blocking/coverage.py, loaded by its path, writing no bytecode cache into data/ (whose every file must name
    its licence)."""
    sys.dont_write_bytecode = True
    spec =importlib.util.spec_from_file_location("coverage_tsv", os.path.join(ROOT, "data", "blocking", "coverage.py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def pinned_sha256(path=BLOCKING_SOURCE):
    """The SHA-256 that SOURCE's prevalence entry records for the tracker list's copy."""
    with open(path, encoding="utf-8") as f:
        text = f.read()
    entry = text.split("prevalence:", 1)[1] if "prevalence:" in text else ""
    m = re.search(r"sha256 ([0-9a-f]{64})", entry)
    if not m:
        raise ValueError(f"{path}: no sha256 in its prevalence entry")
    return m.group(1)


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def top50(page, pinned=None):
    """The top 50 tracker ids (as integers) of the pinned copy, most prevalent first; refused on a hash mismatch."""
    want = pinned or pinned_sha256()
    got = sha256_file(page)
    if got != want:
        raise SystemExit(f"refused: {page} has SHA-256 {got}, data/blocking/SOURCE pins {want}")
    coverage = coverage_module()
    with open(page, encoding="utf-8") as f:
        apps = coverage.prevalence(f.read())
    return [int(i) for i in coverage.ranked(apps)[:50]]


def read_pool(path):
    pool = []
    with open(path, encoding="utf-8") as f:
        for line in f:
            if line.startswith("#") or line.startswith("date\t") or not line.strip():
                continue
            v = line.rstrip("\n").split("\t")
            pool.append({"date": v[0], "category": v[1], "rank": int(v[2]), "package": v[3], "bucket": v[4]})
    return pool


def read_scans(folder):
    """Each scanned package's embedded εxodus tracker ids, from lab.py scan's scan.json files under `folder`; where a
    package has several, the newest scan (by its folder's date, then the version code) wins, never an arbitrary one."""
    found, newest = {}, {}
    for path in glob.glob(os.path.join(folder, "**", "scan.json"), recursive=True):
        with open(path, encoding="utf-8") as f:
            scan = json.load(f)
        key = (os.path.basename(os.path.dirname(path))[:10], scan.get("version_code") or 0)
        if scan["package"] in newest and newest[scan["package"]] >= key:
            continue
        newest[scan["package"]] = key
        found[scan["package"]] = set(int(i) for i in scan.get("exodus_embedded", []))
    return found


def read_seed(path):
    with open(path, encoding="utf-8") as f:
        return int(f.read().split()[0])


def greedy(apps, top, k, seed):
    """The cover: `apps` maps a package to its embedded tracker ids. Returns the chosen packages with what each met,
    and the trackers left short with how many apps the pool holds them in."""
    need = {t: k for t in top}
    order = sorted(apps)
    random.Random(seed).shuffle(order)
    rank = {p: i for i, p in enumerate(order)}
    chosen = []
    left = set(apps)
    while True:
        best, gain = None, 0
        for p in sorted(left, key=rank.get):
            g = sum(1 for t in apps[p] if need.get(t, 0) > 0)
            if g > gain:
                best, gain = p, g
        if best is None:
            break
        met = sorted(t for t in apps[best] if need.get(t, 0) > 0)
        for t in met:
            need[t] -= 1
        chosen.append({"package": best, "met": met})
        left.discard(best)
    held = {t: sum(1 for p in apps if t in apps[p]) for t in top}
    short = [{"tracker": t, "needed": k, "chosen": k - need[t], "in_pool": held[t]} for t in top if need[t] > 0]
    return chosen, short


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--page", required=True)
    parser.add_argument("--pool", required=True)
    parser.add_argument("--scans", required=True)
    parser.add_argument("--seed-file", required=True)
    parser.add_argument("--k", type=int, default=2)
    parser.add_argument("--add", nargs="*", default=[], help="packages added by name for the 2b classes (audit 2.1)")
    parser.add_argument("--out")
    args = parser.parse_args(argv)
    top = top50(args.page)
    pool = read_pool(args.pool)
    scans = read_scans(args.scans)
    packages = sorted({p["package"] for p in pool})
    unscanned = [p for p in packages if p not in scans]
    apps = {p: scans[p] for p in packages if p in scans}
    seed = read_seed(args.seed_file)
    chosen, short = greedy(apps, top, args.k, seed)
    names = {c["package"] for c in chosen}
    added = [p for p in args.add if p not in names]
    result = {
        "k": args.k, "seed": seed,
        "page_sha256": sha256_file(args.page), "pool_sha256": sha256_file(args.pool),
        "pool_apps": len(packages), "scanned": len(apps), "unscanned": unscanned,
        "chosen": chosen, "added_by_name": added, "short": short,
    }
    text = json.dumps(result, indent=1, sort_keys=True) + "\n"
    if args.out:
        with open(args.out, "w", encoding="utf-8") as f:
            f.write(text)
    sys.stdout.write(text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
