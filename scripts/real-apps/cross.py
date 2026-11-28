#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The real-apps lab's crossing (T-PLAN Part E, audit 3.4, 5.3 and E-1): the SDKs found statically in each app crossed
with the hosts the network monitoring saw it reach, into candidate rows of the graded table for a person to grade.

  cross.py --scans DIR --records DIR [--pool POOL.tsv] --out CANDIDATES.tsv

Each candidate is keyed by an SDK and a host. An app's SDKs come from its scan.json (lab.py scan), by these keys:
- a Maven coordinate: from an εxodus tracker id, through data/exodus/trackers.tsv's code signature matched to the
  classes of data/blocking/hosts.tsv's rows (an alternative a prefix of the classes, or they of it, as TrackerCode and
  coverage.py join them), and through data/blocking/waiting.tsv's εxodus name; and from the classes of a hosts.tsv or
  waiting.tsv row present in the app's own classes, which also crosses the rows that join no εxodus tracker (the three
  Firebase rows) by host;
- `name:<sdk>` where waiting.tsv names the SDK by a name that is not a coordinate;
- `sdks:<id>` for data/sdks's SDKs;
- `unmapped:<id>` for an εxodus id that maps to none of the above.
Each row says how many apps hold the SDK, how many of them reached the host, and how many apps without it reached it.
"Comparable apps without it" are, as written here, every app of the crossing that does not hold the SDK; with --pool,
those of the same Part D category are counted beside them. The attribution flag of audit 3.4 is set when at least three
apps with the SDK reached the host and none without it did. Breakage lines and forced-block results come from the
records of sessions whose arm forced or allowed that host. The output goes to the private record; it never writes
data/blocking/hosts.tsv.
"""
import argparse
import glob
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
COLUMNS = ("sdk", "host", "domain", "in_table", "apps_holding", "with_reached", "without_reached",
           "without_same_category", "attributed", "apps_with", "apps_without", "breakage", "forced")


def rows(path):
    with open(path, encoding="utf-8") as f:
        return [line.rstrip("\n").split("\t") for line in f if line.strip() and not line.startswith("#")]


def joins(alternative, classes):
    return alternative.startswith(classes) or classes.startswith(alternative)


class Mapping:
    """The tables that map an εxodus id or a class prefix to SDK keys."""

    def __init__(self, root=ROOT):
        self.trackers = {}
        for f in rows(os.path.join(root, "data", "exodus", "trackers.tsv")):
            alts = [a.replace("\\.", ".") for a in f[4].split("|")] if len(f) > 4 and f[4] else []
            self.trackers[int(f[0])] = (f[1], alts)
        self.hosts = rows(os.path.join(root, "data", "blocking", "hosts.tsv"))
        self.waiting = rows(os.path.join(root, "data", "blocking", "waiting.tsv"))
        self.grade = {r[0]: r[3] for r in self.hosts}

    @staticmethod
    def key(sdk):
        return sdk if ":" in sdk else f"name:{sdk}"

    def exodus(self, tracker):
        """The SDK keys of one εxodus id."""
        if tracker not in self.trackers:
            return {f"unmapped:{tracker}"}
        name, alts = self.trackers[tracker]
        keys = {r[1] for r in self.hosts if any(joins(a, r[2]) for a in alts)}
        keys |= {self.key(r[0]) for r in self.waiting if len(r) > 2 and r[2] == name}
        return keys or {f"unmapped:{tracker}"}

    def prefixes(self, present):
        """The SDK keys of the hosts.tsv and waiting.tsv rows whose classes the app holds."""
        present = set(present)
        keys = {r[1] for r in self.hosts if r[2] in present}
        keys |= {self.key(r[0]) for r in self.waiting if len(r) > 1 and r[1] in present}
        return keys

    def table_prefixes(self):
        """Every class prefix of hosts.tsv and waiting.tsv, which lab.py scan looks for in an app's classes."""
        return sorted({r[2] for r in self.hosts} | {r[1] for r in self.waiting if len(r) > 1})


def sdk_keys(scan, mapping):
    keys = set()
    for t in scan.get("exodus_embedded", []):
        keys |= mapping.exodus(int(t))
    keys |= mapping.prefixes(scan.get("table_prefixes", []))
    keys |= {f"sdks:{s}" for s in scan.get("sdks", [])}
    return keys


def load(folder, name):
    out = []
    for path in sorted(glob.glob(os.path.join(folder, "**", name), recursive=True)):
        with open(path, encoding="utf-8") as f:
            out.append(json.load(f))
    return out


def cross(scans, records, mapping, categories=None):
    """The candidate rows, sorted by SDK and host."""
    categories = categories or {}
    holds = {s["package"]: sdk_keys(s, mapping) for s in scans}
    reached, domains, breakage, forced = {}, {}, {}, {}
    for r in records:
        pkg = r["package"]
        for h in r.get("hosts", []):
            reached.setdefault(h["host"], set()).add(pkg)
            domains[h["host"]] = h.get("domain", "")
        arm = r.get("arm", "")
        for prefix, into in (("forced:", forced), ("entries:", breakage)):
            if arm.startswith(prefix):
                for host in arm[len(prefix):].split(","):
                    lines = [m["text"] for m in r.get("marks", []) if m.get("text")]
                    into.setdefault((pkg, host), []).extend(lines or ["no mark"])
    apps = sorted(holds)
    out = []
    for sdk in sorted({k for ks in holds.values() for k in ks}):
        with_sdk = [p for p in apps if sdk in holds[p]]
        without = [p for p in apps if sdk not in holds[p]]
        for host in sorted(reached):
            w = sorted(set(with_sdk) & reached[host])
            if not w:
                continue
            wo = sorted(set(without) & reached[host])
            same = sorted(p for p in wo if categories.get(p) and categories.get(p) in {categories.get(x) for x in with_sdk})
            out.append({
                "sdk": sdk, "host": host, "domain": domains.get(host, ""), "in_table": mapping.grade.get(host, "-"),
                "apps_holding": len(with_sdk), "with_reached": len(w), "without_reached": len(wo),
                "without_same_category": len(same), "attributed": int(len(w) >= 3 and not wo),
                "apps_with": ",".join(w), "apps_without": ",".join(wo) or "-",
                "breakage": " | ".join(f"{p}: {x}" for p in w for x in breakage.get((p, host), [])) or "-",
                "forced": " | ".join(f"{p}: {x}" for p in w for x in forced.get((p, host), [])) or "-",
            })
    return out


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--scans", required=True)
    parser.add_argument("--records", required=True)
    parser.add_argument("--pool")
    parser.add_argument("--out", required=True)
    args = parser.parse_args(argv)
    if os.path.abspath(args.out).startswith(os.path.join(ROOT, "data") + os.sep):
        raise SystemExit("refused: the crossing's candidates go to the private record, never into data/")
    categories = {}
    if args.pool:
        for r in rows(args.pool):
            if r[0] != "date":
                categories[r[3]] = r[1]
    result = cross(load(args.scans, "scan.json"), load(args.records, "*.json"), Mapping(), categories)
    with open(args.out, "w", encoding="utf-8") as f:
        f.write("\t".join(COLUMNS) + "\n")
        for r in result:
            f.write("\t".join(str(r[c]).replace("\t", " ") for c in COLUMNS) + "\n")
    print(f"{len(result)} candidate rows, {sum(r['attributed'] for r in result)} attributed: {args.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
