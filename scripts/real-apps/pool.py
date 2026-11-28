#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The real-apps lab's frozen candidate pool (T-PLAN Part D 1 and 2, audit 3.2, D-1 and D-2).

  pool.py seed --out SEED                     writes a seeded draw's seed, before any listing is read; never overwrites
  pool.py chart CATEGORY --ui UI.json --date D --out RAW.tsv
                                              reads Play's "Top charts, Top free" of one category on the lab phone
  pool.py buckets --in RAW.tsv --out RAW2.tsv each app's install bucket from its Play details page
  pool.py freeze --in RAW.tsv --seed-file SEED [--n 10] --out POOL.tsv
                                              the top N of each category by install bucket, ties by the seeded draw

The listing's rows are `date, category, rank, package, bucket`, tab-separated: every uiautomator dump is read into
memory, reduced to those fields at once and deleted from the phone; no dump, account name or other screen text is ever
written. `freeze` prints the pool's SHA-256 and writes it beside the pool; the script's commit, the seed, that hash and
the cover's output go on record before any launch.

The phone's input (audit D-1): the only taps are on Play's chart tab and on the category's chip, found by the
resource-id or content description that UI.json names, never on a text "Install", a price or an app tile, each within
a second after the call check; the package list is checked unchanged afterwards. Details pages are opened by Play's own
market:// intent, with no tap. UI.json holds, as read from Play on the phone by hand once:
  {"chart_tab": {"id": "..."} or {"desc": "..."},
   "categories": {"CATEGORY": {"id": ...} or {"desc": ...}, ...},
   "tile": {"id": "..."},                         the resource-id of one row of the chart
   "package": {"attribute": "...", "regex": "..."}}
                                                  where a row's package shows in the dump: the attribute of the row or
                                                  of a node inside it, and a regex whose first group is the package
If Play's rows show no package (the chart's dump may carry only titles), `chart` fails and says so; the listing is then
the maintainer's, typed by hand in the same columns, and `buckets` and `freeze` take it as it is.
"""
import argparse
import hashlib
import os
import random
import re
import shlex
import sys
import time
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import device  # noqa: E402

PRICE = re.compile(r"[$€£₺¥]|\d+[.,]\d\d")
PACKAGE = re.compile(r"^[a-zA-Z][\w]*(\.[\w]+)+$")
BUCKET = re.compile(r"^(\d[\d.,]*)\s*([KMB]?)\+$")
COLUMNS = ("date", "category", "rank", "package", "bucket")


def bucket_value(text):
    """An install bucket as Play writes it (1B+, 500M+, 10K+, 1,000,000+) as a number; 0 when it is unknown."""
    m = BUCKET.match((text or "").strip())
    if not m:
        return 0
    return int(float(m.group(1).replace(",", "")) * {"": 1, "K": 10**3, "M": 10**6, "B": 10**9}[m.group(2)])


def nodes(xml_text):
    try:
        return list(ET.fromstring(xml_text).iter("node"))
    except ET.ParseError:
        return []


def chart_packages(xml_text, tile_id, attribute, regex):
    """The packages of a chart's rows in screen order: for each node whose resource-id is the tile's, the first match
    of `regex` in `attribute` of the node or a node inside it. Nothing else of the dump is returned."""
    pattern = re.compile(regex)
    out = []
    try:
        root = ET.fromstring(xml_text)
    except ET.ParseError:
        return out
    for tile in root.iter("node"):
        if tile.get("resource-id") != tile_id:
            continue
        for node in tile.iter("node"):
            m = pattern.search(node.get(attribute) or "")
            if m and PACKAGE.match(m.group(1)):
                out.append(m.group(1))
                break
    return out


def details_bucket(xml_text):
    """The install bucket a details page shows: the first text that is a bucket and nothing else, else ''."""
    for node in nodes(xml_text):
        text = (node.get("text") or "").strip()
        if BUCKET.match(text):
            return text.replace(" ", "")
    return ""


PLAY = "com.android.vending"


def tap_target(xml_text, target, tile_id):
    """The centre of the element of Play's own window that UI.json names by resource-id or content description,
    refusing a text "Install", a price, and the chart's app tiles."""
    for node in nodes(xml_text):
        # Play's own views only: a content description another app's window shows is never tapped (minor 17).
        if node.get("package") != PLAY:
            continue
        by_id = "id" in target and node.get("resource-id") == target["id"]
        by_desc = "desc" in target and node.get("content-desc") == target["desc"]
        if not (by_id or by_desc):
            continue
        text = (node.get("text") or "") + " " + (node.get("content-desc") or "")
        if "Install" in text.split() or PRICE.search(text) or node.get("resource-id") == tile_id:
            raise device.Refused(f"the element named {target} is an Install button, a price or an app tile")
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds") or "")
        if m:
            a, b, c, d = map(int, m.groups())
            return (a + c) // 2, (b + d) // 2
    return None


def freeze(rows, seed, n):
    """The top n of each category by install bucket, highest first; apps of one bucket are ordered by a draw with the
    seed over the listing's packages, never by Play's rank, which changes by account."""
    order = sorted({r["package"] for r in rows})
    random.Random(seed).shuffle(order)
    draw = {p: i for i, p in enumerate(order)}
    out = []
    for category in sorted({r["category"] for r in rows}):
        mine = {}
        for r in rows:
            if r["category"] == category:
                mine.setdefault(r["package"], r)
        ranked = sorted(mine.values(), key=lambda r: (-bucket_value(r["bucket"]), draw[r["package"]]))
        out.extend(ranked[:n])
    return out


def read_rows(path):
    rows = []
    with open(path, encoding="utf-8") as f:
        for line in f:
            v = line.rstrip("\n").split("\t")
            if not line.strip() or line.startswith("#") or tuple(v) == COLUMNS:
                continue
            rows.append(dict(zip(COLUMNS, v + [""] * (5 - len(v)))))
    return rows


def write_rows(path, rows):
    text = "\t".join(COLUMNS) + "\n" + "".join("\t".join(str(r[c]) for c in COLUMNS) + "\n" for r in rows)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)
    return hashlib.sha256(text.encode()).hexdigest()


def tap(phone, xml_text, target, tile_id):
    point = tap_target(xml_text, target, tile_id)
    if point is None:
        raise SystemExit(f"Play's screen has no element {target}")
    phone.input(f"input tap {point[0]} {point[1]}", what="tap")
    time.sleep(2)


def chart(args):
    import json
    phone = device.Phone()
    with open(args.ui, encoding="utf-8") as f:
        ui = json.load(f)
    tile = ui["tile"]["id"]
    before = phone.packages()
    phone.input("am start -a android.intent.action.VIEW -d market://apps com.android.vending", what="am start")
    time.sleep(3)
    tap(phone, phone.ui_dump().decode(errors="replace"), ui["chart_tab"], tile)
    tap(phone, phone.ui_dump().decode(errors="replace"), ui["categories"][args.category], tile)
    packages = chart_packages(phone.ui_dump().decode(errors="replace"), tile, ui["package"]["attribute"],
                              ui["package"]["regex"])
    phone.key("KEYCODE_HOME")
    if phone.packages() != before:
        raise SystemExit("the package list changed while Play's chart was read: stop and look")
    if not packages:
        raise SystemExit("Play's chart rows show no package on this phone: the listing is the maintainer's, by hand")
    rows = [{"date": args.date, "category": args.category, "rank": i + 1, "package": p, "bucket": ""}
            for i, p in enumerate(dict.fromkeys(packages))]
    print(write_rows(args.out, rows), args.out)


def buckets(args):
    phone = device.Phone()
    rows = read_rows(args.input)
    before = phone.packages()
    for r in rows:
        if r["bucket"]:
            continue
        phone.input(f"am start -a android.intent.action.VIEW -d {shlex.quote('market://details?id=' + r['package'])} "
                    "com.android.vending", what="am start")
        time.sleep(4)
        r["bucket"] = details_bucket(phone.ui_dump().decode(errors="replace")) or "unknown"
    phone.key("KEYCODE_HOME")
    if phone.packages() != before:
        raise SystemExit("the package list changed while Play's pages were read: stop and look")
    print(write_rows(args.out, rows), args.out)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = parser.add_subparsers(dest="command", required=True)
    p = sub.add_parser("seed")
    p.add_argument("--out", required=True)
    p = sub.add_parser("chart")
    p.add_argument("category")
    p.add_argument("--ui", required=True)
    p.add_argument("--date", required=True)
    p.add_argument("--out", required=True)
    p = sub.add_parser("buckets")
    p.add_argument("--in", dest="input", required=True)
    p.add_argument("--out", required=True)
    p = sub.add_parser("freeze")
    p.add_argument("--in", dest="input", required=True)
    p.add_argument("--seed-file", required=True)
    p.add_argument("--n", type=int, default=10)
    p.add_argument("--out", required=True)
    args = parser.parse_args(argv)
    if args.command == "seed":
        if os.path.exists(args.out):
            raise SystemExit(f"refused: {args.out} exists; a seed is written once, before the draw")
        seed = int.from_bytes(os.urandom(8), "big")
        with open(args.out, "x", encoding="utf-8") as f:
            f.write(f"{seed}\n")
        print(seed)
    elif args.command == "chart":
        chart(args)
    elif args.command == "buckets":
        buckets(args)
    elif args.command == "freeze":
        with open(args.seed_file, encoding="utf-8") as f:
            seed = int(f.read().split()[0])
        digest = write_rows(args.out, freeze(read_rows(args.input), seed, args.n))
        with open(args.out + ".sha256", "w", encoding="utf-8") as f:
            f.write(f"{digest}  {os.path.basename(args.out)}\n")
        print(digest, args.out)
    return 0


if __name__ == "__main__":
    sys.exit(main())
