#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The real-apps lab's frozen candidate pool (T-PLAN Part D 1 and 2, audit 3.2, D-1 and D-2, the maintainer's word of
2026-11-29).

  pool.py seed --out SEED                     writes a seeded draw's seed, before any listing is read; never overwrites
  pool.py chart CATEGORY --ui UI.json --date D --out LABELS.tsv
                                              reads Play's "Top charts, Top free" of one category on the lab phone
  pool.py resolve --in LABELS.tsv --out RAW.tsv [--unresolved FILE] [--candidates 3]
                                              each row's package and install bucket, checked on the phone's details page
  pool.py buckets --in RAW.tsv --out RAW2.tsv each app's install bucket from Play's web details page (rows without one)
  pool.py freeze --in RAW.tsv --seed-file SEED [--n 10] --out POOL.tsv
                                              the top N of each category by install bucket, ties by the seeded draw

Play 54 on the A40 (read 2026-11-29) shows no package in a chart's row, only a content description ("<title>
<category> <tags> Star rating: ..."); its resource ids are obfuscated, and one screen holds six rows. So:
- `chart` writes LABELS.tsv, `date, category, rank, label`: a label is a row's description before " Star rating:",
  which names the app, its category and Play's tags. No other screen text is written: every uiautomator dump is read
  into memory, reduced at once and deleted from the phone, so the account's name never stays.
- `resolve` looks each label up in Play's public web search from this machine (only the label, or the title it starts
  with, is sent; TLS verified; no cookie), and checks each candidate on the phone: its details page, opened by Play's
  own market:// intent with no tap, must show a title that begins the label at a word boundary. The first candidate
  that does gives the package. Its install bucket comes from Play's web details page for Türkiye's store (gl=TR),
  since the phone's details sheet shows none. A label no candidate matches goes to the unresolved file and is
  dropped.
- The listing's rows keep the fixed columns `date, category, rank, package, bucket` (RAW.tsv), which `buckets` and
  `freeze` read; a listing typed by hand in those columns is taken as it is. `freeze` prints the pool's SHA-256 and
  writes it beside the pool; the script's commit, the seed, that hash and the cover's output go on record before any
  launch.

The phone's input (audit D-1 and the maintainer's word of 2026-11-29), on Play's chart and category screens only: taps
on the chart tab, on the "Categories" chip and on the category's name in the list that chip opens, each found by its
content description in Play's own window; swipes to scroll the chart and that list; Android's Back key once when a
Play prompt covers the home. Never a tap on an app's row, a text "Install" or "Installed", a price or any other
button. Play's home is opened by its own intent with its task cleared, so a chart is never read from where Play was
left, and each step waits until its screen shows (the chart's "Top free" chip, the chosen category on the chip, a
ranked row). Each input follows a call check within a second (device.Phone.input), and the package list is checked
unchanged afterwards.
UI.json:
  {"home": {"apps": "https://play.google.com/store/apps", "games": "https://play.google.com/store/games"},
   "chart_tab": {"desc": "Top charts"},
   "chart_page": {"desc": "Top free"},
   "categories_chip": {"desc": "Categories"},
   "row_marker": " Star rating:",
   "rows": 30,
   "swipes": 8}
CATEGORY is the category's name as Play's list shows it ("Communication"), or "Games" for the Games tab's top free,
which needs no category.
"""
import argparse
import hashlib
import os
import random
import re
import shlex
import sys
import time
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import device  # noqa: E402

PRICE = re.compile(r"[$€£₺¥]|\d+[.,]\d\d")
PACKAGE = re.compile(r"^[a-zA-Z][\w]*(\.[\w]+)+$")
BUCKET = re.compile(r"^(\d[\d.,]*)\s*([KMB]?)\+$")
BOUNDS = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
DETAILS_ID = re.compile(r"details\?id=([A-Za-z]\w*(?:\.\w+)+)")
COLUMNS = ("date", "category", "rank", "package", "bucket")
LABEL_COLUMNS = ("date", "category", "rank", "label")
UNRESOLVED_COLUMNS = ("date", "category", "rank", "label", "tried")
PLAY = "com.android.vending"
SEARCH = "https://play.google.com/store/search?q={q}&c=apps&hl=en&gl=TR"
DETAILS = "https://play.google.com/store/apps/details?id={p}&hl=en&gl=TR"
WEB_BUCKET = re.compile(r">\s*(\d[\d.,]*\s*[KMB]?\+)\s*</div>\s*<div[^>]*>\s*Downloads\s*<")
USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64)"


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


def play_nodes(xml_text):
    """The nodes of Play's own window: a description or text another app's window shows is never read or tapped."""
    return [n for n in nodes(xml_text) if n.get("package") == PLAY]


def bounds(node):
    """A node's bounds as (left, top, right, bottom), or None when it has no area on the screen."""
    m = BOUNDS.match(node.get("bounds") or "")
    if not m:
        return None
    a, b, c, d = map(int, m.groups())
    return (a, b, c, d) if c > a and d > b else None


def norm(text):
    return " ".join((text or "").casefold().split())


def row_label(desc, marker):
    """A row's description before the rating, or before Play's "Installed" where an installed app shows no rating."""
    words = desc.split(marker)[0].split()
    if words and words[-1] == "Installed":
        words = words[:-1]
    return " ".join(words)


def chart_rows(xml_text, marker):
    """A chart screen's rows as (rank, label): each number that a text of Play shows gives a rank, and its row is the
    widest node of Play right of it, within whose height it sits, with a description; the label is that description
    before the rating. A row with no rank beside it (cut by the screen's edge) is skipped; the next screen shows it
    whole."""
    rows, ranks = [], []
    for n in play_nodes(xml_text):
        b = bounds(n)
        if b is None:
            continue
        desc = " ".join((n.get("content-desc") or "").split())
        text = (n.get("text") or "").strip()
        if desc:
            rows.append((b, desc))
        elif text.isdigit():
            ranks.append((b, int(text)))
    out = []
    for (_, r_top, r_right, r_bottom), rank in ranks:
        mid = (r_top + r_bottom) // 2
        beside = [(b, d) for b, d in rows if b[0] >= r_right and b[1] <= mid <= b[3]]
        if beside:
            label = row_label(max(beside, key=lambda bd: bd[0][2] - bd[0][0])[1], marker)
            if label:
                out.append((rank, label))
    return sorted(out)


def guess_title(label, category):
    """The title a label starts with when the row names its category after the title ("WhatsApp Communication
    Messaging" in Communication gives "WhatsApp"), else None."""
    words, cat = label.split(), category.split()
    for i in range(1, len(words) - len(cat) + 1):
        if words[i:i + len(cat)] == cat:
            return " ".join(words[:i])
    return None


def details_title(xml_text, label, guess=None):
    """The details page's title when a text of Play on the page begins the label at a word boundary (the longest such
    text), and covers at least the guessed title; else None. Another app's page shows no such text."""
    want, best = norm(label), None
    for n in play_nodes(xml_text):
        t = norm(n.get("text"))
        if len(t) < 2 or t.isdigit():
            continue
        if (want == t or want.startswith(t + " ")) and (best is None or len(t) > len(best)):
            best = t
    if best is None or (guess and len(best) < len(norm(guess))):
        return None
    return best


def details_bucket(xml_text):
    """The install bucket a details page shows: the first text that is a bucket and nothing else, else ''."""
    for node in nodes(xml_text):
        text = (node.get("text") or "").strip()
        if BUCKET.match(text):
            return text.replace(" ", "")
    return ""


def search_candidates(html, k):
    """The first k distinct packages that Play's web search page links to, in the page's order."""
    out = []
    for m in DETAILS_ID.finditer(html):
        if m.group(1) not in out:
            out.append(m.group(1))
            if len(out) >= k:
                break
    return out


def web_get(url):
    """One page of Play's public web site, from this machine: a generic agent, no cookie; urllib's default context
    verifies TLS."""
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept-Language": "en"})
    with urllib.request.urlopen(request, timeout=30) as response:
        return response.read().decode("utf-8", errors="replace")


def web_search(query):
    """Play's public web search for one query: the query is all that is sent."""
    return web_get(SEARCH.format(q=urllib.parse.quote(query)))


def web_bucket(html):
    """The install bucket Play's web details page shows beside "Downloads" ("10B+"), else ''."""
    m = WEB_BUCKET.search(html)
    return m.group(1).replace(" ", "") if m else ""


def details_bucket_web(package):
    """An app's install bucket from Play's web details page for Türkiye's store: the phone's details sheet shows none."""
    time.sleep(1)
    return web_bucket(web_get(DETAILS.format(p=urllib.parse.quote(package))))


def tap_target(xml_text, target, marker):
    """The centre of the element of Play's own window that `target` names by resource-id or content description,
    refusing a text "Install", a price and an app's row (a description holding the chart's row marker)."""
    for node in play_nodes(xml_text):
        by_id = "id" in target and node.get("resource-id") == target["id"]
        by_desc = "desc" in target and node.get("content-desc") == target["desc"]
        if not (by_id or by_desc):
            continue
        text = (node.get("text") or "") + " " + (node.get("content-desc") or "")
        words = text.split()
        if "Install" in words or "Installed" in words or PRICE.search(text) or (marker and marker in text):
            raise device.Refused(f"the element named {target} is an Install button, a price or an app's row")
        b = bounds(node)
        if b:
            return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    return None


def swipe_points(xml_text):
    """A swipe up over Play's largest view, from 75 % to 30 % of its height at its middle."""
    best = None
    for n in play_nodes(xml_text):
        b = bounds(n)
        if b and (best is None or (b[2] - b[0]) * (b[3] - b[1]) > (best[2] - best[0]) * (best[3] - best[1])):
            best = b
    if best is None:
        return None
    left, top, right, bottom = best
    x = (left + right) // 2
    return x, top + (bottom - top) * 3 // 4, x, top + (bottom - top) * 3 // 10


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


def read_table(path, columns):
    rows = []
    with open(path, encoding="utf-8") as f:
        for line in f:
            v = line.rstrip("\n").split("\t")
            if not line.strip() or line.startswith("#") or tuple(v) == columns:
                continue
            rows.append(dict(zip(columns, v + [""] * (len(columns) - len(v)))))
    return rows


def write_table(path, rows, columns):
    text = "\t".join(columns) + "\n" + "".join("\t".join(str(r[c]) for c in columns) + "\n" for r in rows)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)
    return hashlib.sha256(text.encode()).hexdigest()


def read_rows(path):
    return read_table(path, COLUMNS)


def write_rows(path, rows):
    return write_table(path, rows, COLUMNS)


def dump(phone):
    return phone.ui_dump().decode(errors="replace")


def tap(phone, xml_text, target, marker):
    point = tap_target(xml_text, target, marker)
    if point is None:
        raise SystemExit(f"Play's screen has no element {target}")
    phone.input(f"input tap {point[0]} {point[1]}", what="tap")
    time.sleep(3)


def swipe(phone, xml_text):
    points = swipe_points(xml_text)
    if points is None:
        raise SystemExit("Play's window shows nothing to scroll")
    phone.input("input swipe {} {} {} {} 400".format(*points), what="swipe")
    time.sleep(2)


def open_page(phone, url, fresh=False):
    """Play's own page for a URL by its intent, with no tap; `fresh` clears Play's task first, so the page opens at its
    start and not where Play was left."""
    flags = " --activity-clear-task" if fresh else ""
    phone.input(f"am start -a android.intent.action.VIEW -d {shlex.quote(url)}{flags} {PLAY}", what="am start")
    time.sleep(4)


def wait_for(phone, test, tries=4):
    """The first dump for which `test` holds, a dump every 2 s; None when none does."""
    for _ in range(tries):
        xml = dump(phone)
        if test(xml):
            return xml
        time.sleep(2)
    return None


def has_desc(xml_text, desc):
    return any(n.get("content-desc") == desc and bounds(n) for n in play_nodes(xml_text))


def chart(args):
    import json
    phone = device.Phone()
    with open(args.ui, encoding="utf-8") as f:
        ui = json.load(f)
    marker, wanted, swipes = ui["row_marker"], ui.get("rows", 30), ui.get("swipes", 8)
    tab, page = ui["chart_tab"]["desc"], ui["chart_page"]["desc"]
    games = args.category == "Games"
    before = phone.packages()
    try:
        open_page(phone, ui["home"]["games" if games else "apps"], fresh=True)
        xml = wait_for(phone, lambda x: has_desc(x, tab))
        if xml is None:
            phone.key("KEYCODE_BACK")  # a prompt of Play over the home: closed, never answered
            xml = wait_for(phone, lambda x: has_desc(x, tab))
        if xml is None:
            raise SystemExit(f"Play's home shows no {tab!r}")
        tap(phone, xml, ui["chart_tab"], marker)
        xml = wait_for(phone, lambda x: has_desc(x, page))
        if xml is None:
            raise SystemExit(f"Play's chart did not open: no {page!r}")
        if not games:
            tap(phone, xml, ui["categories_chip"], marker)
            for _ in range(swipes + 1):
                xml = dump(phone)
                point = (tap_target(xml, {"desc": args.category}, marker)
                         or tap_target(xml, {"desc": args.category + " Selected"}, marker))
                if point:
                    phone.input(f"input tap {point[0]} {point[1]}", what="tap")
                    time.sleep(3)
                    break
                swipe(phone, xml)
            else:
                raise SystemExit(f"Play's list of categories has no {args.category!r}")
            if wait_for(phone, lambda x: has_desc(x, page) and has_desc(x, args.category)) is None:
                raise SystemExit(f"Play's chart did not switch to {args.category!r}")
        seen = {}
        for _ in range(swipes + 1):
            xml = wait_for(phone, lambda x: chart_rows(x, marker), tries=3) or dump(phone)
            new = [(rank, label) for rank, label in chart_rows(xml, marker) if rank not in seen]
            seen.update(new)
            if len(seen) >= wanted or (seen and not new):
                break
            swipe(phone, xml)
    finally:
        phone.key("KEYCODE_HOME")
    if phone.packages() != before:
        raise SystemExit("the package list changed while Play's chart was read: stop and look")
    if not seen:
        raise SystemExit("Play's chart showed no rows on this phone")
    rows = [{"date": args.date, "category": args.category, "rank": r, "label": seen[r]} for r in sorted(seen)[:wanted]]
    print(write_table(args.out, rows, LABEL_COLUMNS), args.out, f"{len(rows)} rows")


def resolve(args):
    phone = device.Phone()
    labels = read_table(args.input, LABEL_COLUMNS)
    before = phone.packages()
    rows, unresolved = [], []
    try:
        for r in labels:
            guess = guess_title(r["label"], r["category"])
            tried, found = [], None
            for query in dict.fromkeys(q for q in (guess, r["label"]) if q):
                time.sleep(1)
                for package in search_candidates(web_search(query), args.candidates):
                    if package in tried:
                        continue
                    tried.append(package)
                    open_page(phone, "market://details?id=" + package)
                    for _ in range(2):
                        xml = dump(phone)
                        if details_title(xml, r["label"], guess):
                            found = (package, details_bucket(xml) or details_bucket_web(package) or "unknown")
                            break
                        time.sleep(3)
                    if found:
                        break
                if found:
                    break
            if found:
                rows.append({"date": r["date"], "category": r["category"], "rank": r["rank"], "package": found[0],
                             "bucket": found[1]})
            else:
                unresolved.append(dict(r, tried=",".join(tried)))
                print(f"unresolved: {r['category']} {r['rank']}", file=sys.stderr, flush=True)
    finally:
        phone.key("KEYCODE_HOME")
    if phone.packages() != before:
        raise SystemExit("the package list changed while Play's pages were read: stop and look")
    if args.unresolved:
        write_table(args.unresolved, unresolved, UNRESOLVED_COLUMNS)
    print(write_rows(args.out, rows), args.out, f"{len(rows)} resolved, {len(unresolved)} unresolved")


def buckets(args):
    """Rows without a bucket get it from Play's web details page (no phone is needed: its details sheet shows none)."""
    rows = read_rows(args.input)
    for r in rows:
        if not r["bucket"] or r["bucket"] == "unknown":
            r["bucket"] = details_bucket_web(r["package"]) or "unknown"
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
    p = sub.add_parser("resolve")
    p.add_argument("--in", dest="input", required=True)
    p.add_argument("--out", required=True)
    p.add_argument("--unresolved")
    p.add_argument("--candidates", type=int, default=3)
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
    elif args.command == "resolve":
        resolve(args)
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
