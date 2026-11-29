#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The real-apps lab's frozen candidate pool (T-PLAN Part D 1 and 2, audit 3.2, D-1 and D-2, the maintainer's word of
2026-11-29).

  pool.py seed --out SEED                     writes a seeded draw's seed, before any listing is read; never overwrites
  pool.py chart CATEGORY --ui UI.json --date D --out LABELS.tsv
                                              reads Play's "Top charts, Top free" of one category on the lab phone
  pool.py resolve --in LABELS.tsv --out RAW.tsv [--unresolved FILE] [--candidates 3]
                                              each row's package, checked on the phone's details page, and its install
                                              bucket from Play's web details page
  pool.py buckets --in RAW.tsv --out RAW2.tsv each app's install bucket from Play's web details page (rows without one)
  pool.py freeze --in RAW.tsv --seed-file SEED [--n 10] --out POOL.tsv
                                              the top N of each category by install bucket, ties by the seeded draw

Play 54 on the A40 (read 2026-11-29) shows no package in a chart's row, only a content description ("<title>
<category> <tags> Star rating: ..."); its resource ids are obfuscated, and one screen holds six rows. So:
- `chart` writes LABELS.tsv, `date, category, rank, label`: a row is a description of Play's that holds the rating
  marker or ends with " Installed", beside a rank Play shows as a number; its label is the description before the
  rating (or before "Installed"), which names the app, its category and Play's tags. A rank seen with two labels
  stops the run; gaps in the ranks are reported. No other screen text is written: every uiautomator dump is read into
  memory, reduced at once and deleted from the phone, so the account's name never stays.
- `resolve` looks each label up in Play's public web search from this machine (TLS verified; no cookie). Two queries
  at most: the title the label starts with, when Play's category name (or, for Games, a genre name) follows a title
  in it, then the whole label; nothing else is sent. Each candidate is checked on the phone: its details page, opened
  by Play's own market:// intent with Play's task cleared (so the page read is never the previous one) and no tap,
  must show the title: a text equal to the guessed title, or, with no guess, Play's topmost text on the page, above
  the developer's line, of at least 4 characters, that begins the label at a word boundary. The first candidate that
  passes gives the package. Its install bucket comes from Play's web details page for Türkiye's store (gl=TR) only,
  never from the phone; a bucket is a number with K, M or B, or at least 100, then "+", so an age rating ("12+") is
  never one. A 404 is a miss for that candidate; a 429, a consent or CAPTCHA page, or a network error stops the run at
  once, never retried, and keeps the rows already written: rows are written as they resolve. A label no candidate
  matches goes to the unresolved file and is dropped. The counts of unknown buckets and of duplicate packages are
  printed.
- The listing's rows keep the fixed columns `date, category, rank, package, bucket` (RAW.tsv), which `buckets` and
  `freeze` read; a listing typed by hand in those columns is taken as it is. `freeze` prints the pool's SHA-256 and
  writes it beside the pool; the script's commit, the seed, that hash and the cover's output go on record before any
  launch.

The phone's input (audit D-1 and the maintainer's word of 2026-11-29), on Play's chart and category screens only: taps
on the chart tab, on the "Categories" chip and on the category's name in the list that chip opens, each found by its
content description in Play's own window; swipes to scroll the chart and that list; Android's Back key once, only when
Play is in focus and one of its known prompts covers the home. Never a tap on an app's row, a text "Install" or
"Installed", a price or any other button. Before each tap or swipe: Play's window must hold the focus (`dumpsys
window`'s mCurrentFocus); the point must hit the target (the last node in dump order whose bounds hold the point is the
target or inside it; for a swipe, the target is the list that holds the chart's rows or the category names, and both
ends of the swipe are tested); and a fresh dump just before the input must show the same node with the same bounds.
Anything else is refused and nothing is sent. Each round of the chart must show the chart ("Top free", and the chosen
category at its height) before a swipe; a round with no rows ends the reading. Play's home is opened by its own intent
with its task cleared, so a chart is never read from where Play was left, and each step waits until its screen shows.
Each input follows a call check within a second (device.Phone.input); Home and the package list's check run on every
path, errors included.
UI.json:
  {"home": {"apps": "https://play.google.com/store/apps", "games": "https://play.google.com/store/games"},
   "chart_tab": {"desc": "Top charts"},
   "chart_page": {"desc": "Top free"},
   "categories_chip": {"desc": "Categories"},
   "row_marker": " Star rating:",
   "prompt_texts": ["Want to stay in the loop?"],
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
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import device  # noqa: E402

PRICE = re.compile(r"[$€£₺¥]|\d+[.,]\d\d")
PACKAGE = re.compile(r"^[a-zA-Z][\w]*(\.[\w]+)+$")
# An install bucket: a number with K, M or B ("500M+", "1.5K+"), or a plain number of at least 100 ("100+",
# "1,000,000+"); an age rating ("12+", "18+") is never one.
BUCKET_TEXT = r"(?:\d+(?:\.\d+)?\s*[KMB]|[1-9]\d{0,2}(?:,\d{3})+|[1-9]\d{2,})\+"
BUCKET = re.compile(rf"^{BUCKET_TEXT}$")
BOUNDS = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
DETAILS_ID = re.compile(r"details\?id=([A-Za-z]\w*(?:\.\w+)+)")
COLUMNS = ("date", "category", "rank", "package", "bucket")
LABEL_COLUMNS = ("date", "category", "rank", "label")
UNRESOLVED_COLUMNS = ("date", "category", "rank", "label", "tried")
PLAY = "com.android.vending"
SEARCH = "https://play.google.com/store/search?q={q}&c=apps&hl=en&gl=TR"
DETAILS = "https://play.google.com/store/apps/details?id={p}&hl=en&gl=TR"
WEB_BUCKET = re.compile(rf">\s*({BUCKET_TEXT})\s*</div>\s*<div[^>]*>\s*Downloads\s*<")
USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64)"
FOCUS_COMMAND = "dumpsys window | grep mCurrentFocus"
PROMPT_TEXTS = ("Want to stay in the loop?",)
# A swipe runs over 45 % of its list's height; a list shorter than this is no list to scroll (a short drag on one row
# could read as a tap).
MIN_SWIPE_VIEW = 500
CONSENT_HOSTS = ("consent.google.com", "consent.youtube.com")
BLOCKED_PAGE = re.compile(r'action="https://consent\.google\.com|id="captcha-form"|class="g-recaptcha"|/sorry/index')

# Play's app categories and game genres, as its category list names them.
APP_CATEGORIES = (
    "Art & Design", "Auto & Vehicles", "Beauty", "Books & Reference", "Business", "Comics", "Communication", "Dating",
    "Education", "Entertainment", "Events", "Finance", "Food & Drink", "Health & Fitness", "House & Home",
    "Libraries & Demo", "Lifestyle", "Maps & Navigation", "Medical", "Music & Audio", "News & Magazines", "Parenting",
    "Personalization", "Photography", "Productivity", "Shopping", "Social", "Sports", "Tools", "Travel & Local",
    "Video Players & Editors", "Watch apps", "Watch faces", "Weather")
GAME_GENRES = (
    "Action", "Adventure", "Arcade", "Board", "Card", "Casino", "Casual", "Educational", "Music", "Puzzle", "Racing",
    "Role Playing", "Simulation", "Sports", "Strategy", "Trivia", "Word")


class WebMiss(Exception):
    """Play's web site answered 404: a miss for that query or candidate."""


class WebStop(Exception):
    """Play's web site refused (429), showed a consent or CAPTCHA page, or could not be reached: the run stops, never
    retried."""


def pause(seconds):
    time.sleep(seconds)


def bucket_value(text):
    """An install bucket as Play writes it (1B+, 500M+, 10K+, 1,000,000+) as a number; 0 when it is unknown or not a
    bucket (an age rating, "12+")."""
    text = (text or "").strip()
    if not BUCKET.match(text):
        return 0
    m = re.match(r"^([\d.,]+)\s*([KMB]?)\+$", text)
    return int(float(m.group(1).replace(",", "")) * {"": 1, "K": 10**3, "M": 10**6, "B": 10**9}[m.group(2)])


def nodes(xml_text):
    try:
        return list(ET.fromstring(xml_text).iter("node"))
    except ET.ParseError:
        return []


def tree(xml_text):
    """A dump's nodes in dump order, and each element's parent."""
    try:
        root = ET.fromstring(xml_text)
    except ET.ParseError:
        return [], {}
    return list(root.iter("node")), {child: parent for parent in root.iter() for child in parent}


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


def desc_of(node):
    return " ".join((node.get("content-desc") or "").split())


def node_key(node):
    """What makes a node the same node in a later dump: its window, class, id, description, text and bounds."""
    return tuple(node.get(a) or "" for a in ("package", "class", "resource-id", "content-desc", "text", "bounds"))


def top_node(all_nodes, point):
    """The node a tap at `point` reaches: the last one in dump order whose bounds hold the point."""
    x, y = point
    hit = None
    for n in all_nodes:
        b = bounds(n)
        if b and b[0] <= x < b[2] and b[1] <= y < b[3]:
            hit = n
    return hit


def within(node, ancestor, parents):
    while node is not None:
        if node is ancestor:
            return True
        node = parents.get(node)
    return False


def hit_ok(xml_text, key, points):
    """True when the dump holds exactly one node with `key`, and at each point the node a tap reaches is that node or
    inside it: no other view, of Play or of another window, covers the point."""
    all_nodes, parents = tree(xml_text)
    targets = [n for n in all_nodes if node_key(n) == key]
    if len(targets) != 1 or bounds(targets[0]) is None:
        return False
    return all(within(top_node(all_nodes, p), targets[0], parents) for p in points)


def focused_package(text):
    """The package of the window `dumpsys window`'s mCurrentFocus lines name, or None when they name none (null, a
    popup), disagree, or are missing."""
    found = set()
    for value in re.findall(r"mCurrentFocus=(\S+(?: \S+)*)", text or ""):
        m = re.match(r"Window\{[0-9a-f]+ u\d+ ([A-Za-z][\w.]*)[/}]", value.strip())
        found.add(m.group(1) if m else None)
    return found.pop() if len(found) == 1 else None


def play_focused(phone):
    return focused_package(phone.shell(FOCUS_COMMAND, check=False)) == PLAY


def is_row_desc(desc, marker):
    """A chart row's description: it holds the rating marker, or ends with Play's "Installed" (an installed app shows
    no rating)."""
    return bool(desc) and ((marker and marker in desc) or desc.endswith(" Installed"))


def row_label(desc, marker):
    """A row's description before the rating, or before Play's "Installed" where an installed app shows no rating."""
    words = desc.split(marker)[0].split()
    if words and words[-1] == "Installed":
        words = words[:-1]
    return " ".join(words)


def chart_rows(xml_text, marker):
    """A chart screen's rows as (rank, label): each number that a text of Play shows gives a rank, and its row is a
    node of Play right of it, within whose height it sits, whose description is a row's (`is_row_desc`); the label is
    that description before the rating. A row with no rank beside it (cut by the screen's edge) is skipped; the next
    screen shows it whole. Two labels at one rank stop the run."""
    rows, ranks = [], []
    for n in play_nodes(xml_text):
        b = bounds(n)
        if b is None:
            continue
        desc = desc_of(n)
        text = (n.get("text") or "").strip()
        if is_row_desc(desc, marker):
            rows.append((b, desc))
        elif not desc and text.isdigit():
            ranks.append((b, int(text)))
    out = {}
    for (_, r_top, r_right, r_bottom), rank in ranks:
        mid = (r_top + r_bottom) // 2
        labels = {row_label(d, marker) for b, d in rows if b[0] >= r_right and b[1] <= mid <= b[3]} - {""}
        if len(labels) > 1 or (labels and rank in out and out[rank] not in labels):
            raise SystemExit(f"Play's chart shows rank {rank} with two labels: stop and look")
        if labels:
            out[rank] = labels.pop()
    return sorted(out.items())


def guess_title(label, category):
    """The title a label starts with when a category name follows it in the label ("WhatsApp Communication Messaging"
    gives "WhatsApp"), else None. The chart's own category is tried first, then every name of the chart's kind: Play's
    app categories (TikTok's row names Social in Entertainment's chart), or the game genres for the Games chart; the
    earliest name after at least one word wins."""
    words = label.split()

    def first(names):
        best = None
        for name in names:
            cat = name.split()
            for i in range(1, len(words) - len(cat) + 1):
                if words[i:i + len(cat)] == cat:
                    best = i if best is None else min(best, i)
                    break
        return best
    tries = ([category] if category in APP_CATEGORIES else []) + [GAME_GENRES if category == "Games" else APP_CATEGORIES]
    for names in tries:
        i = first([names] if isinstance(names, str) else names)
        if i is not None:
            return " ".join(words[:i])
    return None


def details_title(xml_text, label, guess=None):
    """The details page's title, normalised, else None. With a guessed title, a text of Play on the screen must equal
    it. With none, the longest text of Play that begins the label at a word boundary must be the page's title: Play's
    topmost text, with the developer's line below it, of at least 4 characters. Another app's page, or a developer's
    name that begins the label, gives None."""
    texts = []
    for n in play_nodes(xml_text):
        t, b = norm(n.get("text")), bounds(n)
        if b and t and not t.isdigit():
            texts.append((b, t))
    if guess:
        g = norm(guess)
        return g if any(t == g for _, t in texts) else None
    want, best = norm(label), None
    for _, t in texts:
        if (want == t or want.startswith(t + " ")) and (best is None or len(t) > len(best)):
            best = t
    if best is None or len(best) < 4:
        return None
    ordered = sorted(texts, key=lambda bt: (bt[0][1], bt[0][0]))
    (title_b, title), rest = ordered[0], ordered[1:]
    if title != best or not any(b[1] >= title_b[3] for b, _ in rest):
        return None
    return best


def search_candidates(html, k):
    """The first k distinct packages that Play's web search page links to, in the page's order."""
    out = []
    for m in DETAILS_ID.finditer(html):
        if m.group(1) not in out:
            out.append(m.group(1))
            if len(out) >= k:
                break
    return out


def blocked_page(final_url, html):
    """True for a consent or CAPTCHA page in place of Play's."""
    parts = urllib.parse.urlsplit(final_url or "")
    return parts.hostname in CONSENT_HOSTS or parts.path.startswith("/sorry") or bool(BLOCKED_PAGE.search(html))


def web_get(url):
    """One page of Play's public web site, from this machine: a generic agent, no cookie; urllib's default context
    verifies TLS. A 404 raises WebMiss; a 429, any other error answer, a network error, or a consent or CAPTCHA page
    raises WebStop, never retried."""
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept-Language": "en"})
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            final = response.geturl()
            html = response.read().decode("utf-8", errors="replace")
    except urllib.error.HTTPError as e:
        e.close()
        if e.code == 404:
            raise WebMiss("Play's web site answered 404") from None
        why = "429, too many requests" if e.code == 429 else str(e.code)
        raise WebStop(f"Play's web site answered {why}") from None
    except (urllib.error.URLError, OSError) as e:
        raise WebStop(f"Play's web site could not be reached ({e.__class__.__name__})") from None
    if blocked_page(final, html):
        raise WebStop("Play's web site showed a consent or CAPTCHA page")
    return html


def web_search(query):
    """Play's public web search for one query: the query is all that is sent."""
    return web_get(SEARCH.format(q=urllib.parse.quote(query)))


def web_bucket(html):
    """The install bucket Play's web details page shows beside "Downloads" ("10B+"), else ''."""
    m = WEB_BUCKET.search(html)
    return m.group(1).replace(" ", "") if m else ""


def details_bucket_web(package):
    """An app's install bucket from Play's web details page for Türkiye's store, the only source of a bucket: the
    phone's details sheet shows none."""
    pause(1)
    return web_bucket(web_get(DETAILS.format(p=urllib.parse.quote(package))))


def target_nodes(xml_text, target, marker):
    """The nodes of Play's own window, with an area, that `target` names by resource-id or content description,
    refusing a text "Install", a price and an app's row (a description holding the chart's row marker)."""
    out = []
    for node in play_nodes(xml_text):
        by_id = "id" in target and node.get("resource-id") == target["id"]
        by_desc = "desc" in target and node.get("content-desc") == target["desc"]
        if not (by_id or by_desc):
            continue
        text = (node.get("text") or "") + " " + (node.get("content-desc") or "")
        words = text.split()
        if "Install" in words or "Installed" in words or PRICE.search(text) or (marker and marker in text):
            raise device.Refused(f"the element named {target} is an Install button, a price or an app's row")
        if bounds(node):
            out.append(node)
    return out


def centre(b):
    return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2


def tap_target(xml_text, target, marker):
    """The centre of the first element of Play's own window that `target` names (`target_nodes`), else None."""
    found = target_nodes(xml_text, target, marker)
    return centre(bounds(found[0])) if found else None


def scroll_view(xml_text, is_member):
    """The list to swipe: the deepest node of Play that holds every node of Play that `is_member(xml_text, node)` takes
    (at least two), at least MIN_SWIPE_VIEW high; else None."""
    all_nodes, parents = tree(xml_text)
    members = [n for n in all_nodes if n.get("package") == PLAY and bounds(n) and is_member(xml_text, n)]
    if len(members) < 2:
        return None
    node = parents.get(members[0])
    while node is not None and node.tag == "node":
        if all(within(m, node, parents) for m in members):
            b = bounds(node)
            if node.get("package") == PLAY and b and b[3] - b[1] >= MIN_SWIPE_VIEW:
                return node
            return None
        node = parents.get(node)
    return None


def swipe_points(b):
    """A swipe up over a view, from 75 % to 30 % of its height at its middle."""
    left, top, right, bottom = b
    x = (left + right) // 2
    return x, top + (bottom - top) * 3 // 4, x, top + (bottom - top) * 3 // 10


def chip_row(xml_text, page, category=None):
    """True when Play's window shows the chart's chip `page` ("Top free") and, with a category, the category's
    description at the same height (the chip that names the chosen category)."""
    chips = [bounds(n) for n in play_nodes(xml_text) if desc_of(n) == page and bounds(n)]
    if not chips or category is None:
        return bool(chips)
    for n in play_nodes(xml_text):
        b = bounds(n)
        if b and desc_of(n) == category and any(c[1] <= (b[1] + b[3]) // 2 <= c[3] for c in chips):
            return True
    return False


def at_chip_height(xml_text, page, node):
    """True when the node sits at the height of the chart's chip `page`: it is a chip, not an entry of the list."""
    b = bounds(node)
    return bool(b) and any(c[1] <= (b[1] + b[3]) // 2 <= c[3]
                           for c in (bounds(n) for n in play_nodes(xml_text) if desc_of(n) == page) if c)


def prompt_shown(xml_text, prompts):
    """True when a text or description of Play's window holds one of Play's known prompts."""
    wanted = [norm(p) for p in prompts]
    for n in play_nodes(xml_text):
        if bounds(n) and any(w and (w in norm(n.get("text")) or w in norm(n.get("content-desc"))) for w in wanted):
            return True
    return False


def has_desc(xml_text, desc):
    return any(n.get("content-desc") == desc and bounds(n) for n in play_nodes(xml_text))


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


def table_text(rows, columns):
    return "\t".join(columns) + "\n" + "".join("\t".join(str(r[c]) for c in columns) + "\n" for r in rows)


def write_table(path, rows, columns):
    text = table_text(rows, columns)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)
    return hashlib.sha256(text.encode()).hexdigest()


class Table:
    """A table written row by row, each row flushed as it comes, so that a stop keeps what was done; `close` gives the
    SHA-256 that write_table would give for the same rows."""

    def __init__(self, path, columns):
        self.columns, self.digest = columns, hashlib.sha256()
        self.f = open(path, "w", encoding="utf-8")
        self._write("\t".join(columns) + "\n")

    def _write(self, text):
        self.f.write(text)
        self.f.flush()
        self.digest.update(text.encode())

    def add(self, row):
        self._write("\t".join(str(row[c]) for c in self.columns) + "\n")

    def close(self):
        self.f.close()
        return self.digest.hexdigest()


def read_rows(path):
    return read_table(path, COLUMNS)


def write_rows(path, rows):
    return write_table(path, rows, COLUMNS)


def dump(phone):
    return phone.ui_dump().decode(errors="replace")


def checked_tap(phone, target, marker, xml=None, skip=None):
    """A tap on the element `target` names, after the checks: the point hits it (no other view covers it), a fresh
    dump just before the tap shows the same node with the same bounds and still hits it, and Play's window holds the
    focus. `skip` leaves out nodes that are not the one meant (a chip of the same name)."""
    xml = dump(phone) if xml is None else xml
    found = [n for n in target_nodes(xml, target, marker) if not (skip and skip(xml, n))]
    if not found:
        raise SystemExit(f"Play's screen has no element {target}")
    for node in found:
        point = centre(bounds(node))
        if hit_ok(xml, node_key(node), [point]):
            break
    else:
        raise device.Refused(f"another view covers the element {target} at its point: no tap was sent")
    fresh = dump(phone)
    target_nodes(fresh, target, marker)
    if not hit_ok(fresh, node_key(node), [point]):
        raise device.Refused(f"the element {target} moved, went or is covered in a fresh dump: no tap was sent")
    if not play_focused(phone):
        raise device.Refused("Play's window does not hold the focus: no tap was sent")
    phone.input(f"input tap {point[0]} {point[1]}", what="tap")
    pause(3)


def checked_swipe(phone, xml, screen_ok, is_member, what):
    """A swipe up over the list that holds the nodes `is_member` takes, after the checks: the screen is `what`
    (`screen_ok`), both ends of the swipe hit that list, a fresh dump just before the swipe shows the same list with the
    same bounds and passes the same checks, and Play's window holds the focus."""
    if not screen_ok(xml):
        raise device.Refused(f"the screen is not {what}: no swipe was sent")
    view = scroll_view(xml, is_member)
    if view is None:
        raise device.Refused(f"{what} shows no list to scroll: no swipe was sent")
    key, points = node_key(view), swipe_points(bounds(view))
    ends = [points[:2], points[2:]]
    if not hit_ok(xml, key, ends):
        raise device.Refused(f"another view covers {what}'s list: no swipe was sent")
    fresh = dump(phone)
    if not screen_ok(fresh) or not hit_ok(fresh, key, ends):
        raise device.Refused(f"{what} changed or is covered in a fresh dump: no swipe was sent")
    if not play_focused(phone):
        raise device.Refused("Play's window does not hold the focus: no swipe was sent")
    phone.input("input swipe {} {} {} {} 400".format(*points), what="swipe")
    pause(2)


def open_page(phone, url, fresh=False):
    """Play's own page for a URL by its intent, with no tap; `fresh` clears Play's task first, so the page opens at its
    start and not where Play was left."""
    flags = " --activity-clear-task" if fresh else ""
    phone.input(f"am start -a android.intent.action.VIEW -d {shlex.quote(url)}{flags} {PLAY}", what="am start")
    pause(4)


def wait_for(phone, test, tries=4):
    """The first dump for which `test` holds, a dump every 2 s; None when none does."""
    for i in range(tries):
        xml = dump(phone)
        if test(xml):
            return xml
        if i + 1 < tries:
            pause(2)
    return None


def home_and_check(phone, before, what):
    """Home, then the package list's check: both run on every path."""
    try:
        phone.key("KEYCODE_HOME")
    finally:
        if phone.packages() != before:
            raise SystemExit(f"the package list changed while {what}: stop and look")


def chart(args):
    import json
    phone = device.Phone()
    with open(args.ui, encoding="utf-8") as f:
        ui = json.load(f)
    marker, wanted, swipes = ui["row_marker"], ui.get("rows", 30), ui.get("swipes", 8)
    tab, page = ui["chart_tab"]["desc"], ui["chart_page"]["desc"]
    prompts = ui.get("prompt_texts", PROMPT_TEXTS)
    games = args.category == "Games"
    category = None if games else args.category
    kind = GAME_GENRES if games else APP_CATEGORIES

    def on_chart(x):
        return chip_row(x, page, category)

    def is_row(x, n):
        return is_row_desc(desc_of(n), marker)

    seen = {}
    before = phone.packages()
    try:
        open_page(phone, ui["home"]["games" if games else "apps"], fresh=True)
        xml = wait_for(phone, lambda x: has_desc(x, tab))
        if xml is None:
            # A prompt of Play over the home is closed, never answered, by Back once: only when Play holds the focus
            # and the prompt is one Play is known to show.
            if not (prompt_shown(dump(phone), prompts) and play_focused(phone)):
                raise SystemExit(f"Play's home shows no {tab!r} and no known prompt in Play's focus: nothing was sent")
            phone.key("KEYCODE_BACK")
            xml = wait_for(phone, lambda x: has_desc(x, tab))
        if xml is None:
            raise SystemExit(f"Play's home shows no {tab!r}")
        checked_tap(phone, ui["chart_tab"], marker, xml)
        xml = wait_for(phone, lambda x: has_desc(x, page))
        if xml is None:
            raise SystemExit(f"Play's chart did not open: no {page!r}")
        if not games:
            checked_tap(phone, ui["categories_chip"], marker, xml)

            def is_category(x, n):
                d = desc_of(n)
                d = d[:-len(" Selected")] if d.endswith(" Selected") else d
                return d in kind and not at_chip_height(x, page, n)
            for _ in range(swipes + 1):
                xml = dump(phone)
                names = [t for t in ({"desc": args.category}, {"desc": args.category + " Selected"})
                         if [n for n in target_nodes(xml, t, marker) if not at_chip_height(xml, page, n)]]
                if names:
                    checked_tap(phone, names[0], marker, xml, skip=lambda x, n: at_chip_height(x, page, n))
                    break
                checked_swipe(phone, xml, lambda x: scroll_view(x, is_category) is not None, is_category,
                              "Play's list of categories")
            else:
                raise SystemExit(f"Play's list of categories has no {args.category!r}")
            if wait_for(phone, on_chart) is None:
                raise SystemExit(f"Play's chart did not switch to {args.category!r}")
        for round_ in range(swipes + 1):
            xml = wait_for(phone, lambda x: on_chart(x) and chart_rows(x, marker), tries=3)
            if xml is None:
                if seen:
                    print("a round of the chart found no rows: the reading stops there", file=sys.stderr, flush=True)
                break
            new = []
            for rank, label in chart_rows(xml, marker):
                if rank not in seen:
                    new.append((rank, label))
                elif seen[rank] != label:
                    raise SystemExit(f"Play's chart showed rank {rank} with two labels: stop and look")
            seen.update(new)
            if len(seen) >= wanted or not new or round_ == swipes:
                break
            checked_swipe(phone, xml, on_chart, is_row, "Play's chart")
    finally:
        home_and_check(phone, before, "Play's chart was read")
    if not seen:
        raise SystemExit("Play's chart showed no rows on this phone")
    ranks = sorted(seen)[:wanted]
    gaps = [r for r in range(1, ranks[-1] + 1) if r not in seen]
    if gaps:
        print(f"gaps in the ranks: {' '.join(map(str, gaps))}", file=sys.stderr, flush=True)
    rows = [{"date": args.date, "category": args.category, "rank": r, "label": seen[r]} for r in ranks]
    print(write_table(args.out, rows, LABEL_COLUMNS), args.out, f"{len(rows)} rows, {len(gaps)} gaps")


def resolve_row(phone, r, k):
    """A label's package and web bucket, and the candidates tried: (package, bucket) or None. A 404 on a query or a
    candidate's web page is a miss; WebStop goes up."""
    guess = guess_title(r["label"], r["category"])
    tried = []
    for query in dict.fromkeys(q for q in (guess, r["label"]) if q):
        pause(1)
        try:
            html = web_search(query)
        except WebMiss:
            continue
        for package in search_candidates(html, k):
            if package in tried:
                continue
            tried.append(package)
            open_page(phone, "market://details?id=" + package, fresh=True)
            if wait_for(phone, lambda x: details_title(x, r["label"], guess), tries=2) is None:
                continue
            try:
                return (package, details_bucket_web(package) or "unknown"), tried
            except WebMiss:
                continue
    return None, tried


def summary(rows):
    unknown = sum(1 for r in rows if not BUCKET.match(r["bucket"] or ""))
    packages = [r["package"] for r in rows]
    dups = sorted({p for p in packages if packages.count(p) > 1})
    return f"{unknown} unknown buckets, {len(dups)} duplicate packages" + (f" ({' '.join(dups)})" if dups else "")


def resolve(args):
    phone = device.Phone()
    labels = read_table(args.input, LABEL_COLUMNS)
    rows, unresolved, stopped = [], [], None
    out = Table(args.out, COLUMNS)
    missed = Table(args.unresolved, UNRESOLVED_COLUMNS) if args.unresolved else None
    try:
        before = phone.packages()
        try:
            for r in labels:
                found, tried = resolve_row(phone, r, args.candidates)
                if found:
                    row = {"date": r["date"], "category": r["category"], "rank": r["rank"], "package": found[0],
                           "bucket": found[1]}
                    rows.append(row)
                    out.add(row)
                else:
                    unresolved.append(dict(r, tried=",".join(tried)))
                    if missed:
                        missed.add(unresolved[-1])
                    print(f"unresolved: {r['category']} {r['rank']}", file=sys.stderr, flush=True)
        except WebStop as e:
            stopped = str(e)
        finally:
            home_and_check(phone, before, "Play's pages were read")
    finally:
        digest = out.close()
        if missed:
            missed.close()
    print(digest, args.out, f"{len(rows)} resolved, {len(unresolved)} unresolved, {summary(rows)}")
    if stopped:
        raise SystemExit(f"stopped: {stopped}; the {len(rows)} rows resolved are kept in {args.out}, the other "
                         f"{len(labels) - len(rows) - len(unresolved)} labels were not read")


def buckets(args):
    """Rows without a bucket get it from Play's web details page (no phone is needed: its details sheet shows none);
    a 404 leaves "unknown", a stop keeps what was read."""
    rows, stopped = read_rows(args.input), None
    for r in rows:
        if not BUCKET.match(r["bucket"] or ""):
            try:
                r["bucket"] = details_bucket_web(r["package"]) or "unknown"
            except WebMiss:
                r["bucket"] = "unknown"
            except WebStop as e:
                stopped = str(e)
                break
    print(write_rows(args.out, rows), args.out, summary(rows))
    if stopped:
        raise SystemExit(f"stopped: {stopped}; the rows read so far are in {args.out}")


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
