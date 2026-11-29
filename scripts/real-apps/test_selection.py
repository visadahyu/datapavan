# SPDX-License-Identifier: Apache-2.0
"""Tests of the pool, the cover, the crossing and the split (T-PLAN Parts D and E, PREREG-2b section 5) on toy data."""
import contextlib
import hashlib
import html
import io
import json
import os
import shlex
import sys
import tempfile
import unittest
import urllib.error
import urllib.parse
from unittest import mock

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import cover  # noqa: E402
import cross  # noqa: E402
import device  # noqa: E402
import pool  # noqa: E402
import split  # noqa: E402

PAGE = "".join(f'<a href="/en/trackers/{i}/">\n Tracker {i}&nbsp;<span>found in {1000 - i} applications</span>'
               for i in range(1, 61))


def put(path, text, mode="w"):
    with open(path, mode, encoding="utf-8") as f:
        f.write(text)


def get(path, mode="r"):
    with open(path, mode, **({} if "b" in mode else {"encoding": "utf-8"})) as f:
        return f.read()


# Play's screens as nested uiautomator dumps: Play's window, its views inside it, and other windows after it.
PLAY_PKG = 'package="com.android.vending"'
FOCUS_PLAY = "  mCurrentFocus=Window{9e4c0e0 u0 com.android.vending/com.google.android.finsky.activities.MainActivity}\n"
FOCUS_OTHER = "  mCurrentFocus=Window{1a2b3c u0 org.other/org.other.Main}\n"


def leaf(desc="", text="", b="[0,0][10,10]", pkg=PLAY_PKG):
    desc, text = html.escape(desc), html.escape(text)  # as uiautomator writes "Art & Design"
    return f'<node {pkg} class="android.view.View" text="{text}" content-desc="{desc}" bounds="{b}"/>'


def group(b, *children):
    return (f'<node {PLAY_PKG} class="androidx.recyclerview.widget.RecyclerView" text="" content-desc="" bounds="{b}">'
            + "".join(children) + "</node>")


def screen(*children, overlay=""):
    return (f'<hierarchy><node {PLAY_PKG} class="android.widget.FrameLayout" text="" content-desc="" '
            'bounds="[0,0][1080,2340]">' + "".join(children) + "</node>" + overlay + "</hierarchy>")


def chips(category=None):
    return leaf("Top free", b="[36,302][404,398]") + leaf(category or "Categories", b="[428,302][943,398]")


def chart_page(first, labels, category=None, installed=()):
    items = []
    for i, label in enumerate(labels):
        top = 450 + i * 300
        items.append(leaf(text=str(first + i), b=f"[36,{top + 60}][144,{top + 120}]"))
        tail = " Installed" if first + i in installed else " Star rating: 4.5 91 MB"
        items.append(leaf(label + tail, b=f"[348,{top}][1044,{top + 185}]"))
    return screen(chips(category), group("[0,420][1080,2340]", *items))


def category_list(names):
    return screen(chips(), group("[0,420][1080,2340]",
                                 *[leaf(n, b=f"[75,{450 + i * 200}][1005,{600 + i * 200}]") for i, n in enumerate(names)]))


def details_page(title, developer):
    return screen(leaf("Back"), leaf(text=title, b="[200,300][900,380]"), leaf(text=developer, b="[200,390][900,440]"),
                  leaf(text="4.5", b="[100,500][300,560]"), leaf(text="12+", b="[400,500][600,560]"),
                  leaf(text="Install", b="[60,700][1020,820]"))


HOME = screen(leaf("Home"), leaf("Top charts", b="[0,2200][270,2340]"))
PROMPT = screen(leaf(text="Want to stay in the loop?", b="[100,900][980,1000]"), leaf(text="No thanks", b="[100,1100][500,1200]"))
UI = {"home": {"apps": "https://play.google.com/store/apps", "games": "https://play.google.com/store/games"},
      "chart_tab": {"desc": "Top charts"}, "chart_page": {"desc": "Top free"},
      "categories_chip": {"desc": "Categories"}, "row_marker": " Star rating:", "rows": 7, "swipes": 8}


class FakePhone:
    """A phone that records every input and every check, and answers each dump with the screen of its state; a tap
    moves the state by the description of the node it reaches, a swipe, Back and an intent by their own names."""

    def __init__(self, screens, moves, focus=FOCUS_PLAY):
        self.screens, self.moves, self.focus = screens, moves, focus
        self.state, self.inputs, self.events, self.pkgs = "blank", [], [], {"a.b", "com.android.vending"}
        self.whats = []  # what each input reached, on the screen it was sent to

    def what(self, command):
        if command.startswith("am start"):
            words = shlex.split(command)
            return "start:" + words[words.index("-d") + 1]
        if command.startswith("input tap"):
            x, y = map(int, command.split()[2:4])
            hit = pool.top_node(pool.nodes(self.xml()), (x, y))
            return "tap:" + ((hit.get("content-desc") or hit.get("text")) if hit is not None else "")
        if command.startswith("input swipe"):
            return "swipe"
        return command.replace("input keyevent KEYCODE_", "").lower()

    def xml(self):
        if self.state.startswith("d:"):
            return self.screens.get(self.state, screen())
        return self.screens[self.state]

    def input(self, command, wait=True, what="input"):
        self.inputs.append(command)
        self.events.append("input")
        w = self.what(command)
        self.whats.append(w)
        if w.startswith("start:market://details?id="):
            self.state = "d:" + w.split("=", 1)[1]
        else:
            self.state = self.moves.get((self.state, w), self.moves.get((None, w), self.state))

    def key(self, name):
        return self.input(f"input keyevent {name}", what=f"key {name}")

    def shell(self, command, check=True, timeout=600):
        if command != pool.FOCUS_COMMAND:  # every input goes through input(); the shell only reads the focus
            raise AssertionError(f"pool sent {command!r} through shell")
        self.events.append("focus")
        return self.focus(self) if callable(self.focus) else self.focus

    def ui_dump(self):
        self.events.append("dump")
        return self.xml().encode()

    def packages(self):
        self.events.append("packages")
        return set(self.pkgs)

    def taps(self):
        return [c for c in self.inputs if c.startswith("input tap") or c.startswith("input swipe")]

    def checked(self):
        """True when every tap and swipe followed a fresh dump and then a focus check."""
        out = True
        for i, e in enumerate(self.events):
            if e == "input" and self.inputs[self.events[:i + 1].count("input") - 1].startswith(("input tap",
                                                                                                "input swipe")):
                out = out and self.events[i - 2:i] == ["dump", "focus"]
        return out


def run_quietly(argv, phone, web=None):
    """pool.main with a fake phone (and Play's web site, as urlopen), no waiting; (SystemExit or None, stderr)."""
    err, out = io.StringIO(), io.StringIO()
    patches = [mock.patch.object(pool.device, "Phone", lambda: phone), mock.patch.object(pool, "pause", lambda s: None)]
    if web is not None:
        patches.append(mock.patch.object(pool.urllib.request, "urlopen", web))
    with contextlib.ExitStack() as stack:
        for p in patches:
            stack.enter_context(p)
        stack.enter_context(contextlib.redirect_stderr(err))
        stack.enter_context(contextlib.redirect_stdout(out))
        try:
            pool.main(argv)
            stop = None
        except SystemExit as e:
            stop = e
    return stop, err.getvalue() + out.getvalue()


class Response:
    def __init__(self, url, body):
        self.url, self.body = url, body

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        return False

    def geturl(self):
        return self.url

    def read(self):
        return self.body.encode()


def fake_web(searches, details, sent=None):
    """urlopen over Play's web site: `searches` maps a query, `details` a package, to a page, an error code, or a
    (final URL, page) pair for a redirect; anything else is a 404."""
    def urlopen(request, timeout=None):
        url = request.full_url
        parts = urllib.parse.urlsplit(url)
        q = urllib.parse.parse_qs(parts.query)
        value = (searches.get(q["q"][0], 404) if parts.path.endswith("/search")
                 else details.get(q["id"][0], 404) if parts.path.endswith("/details") else 404)
        if sent is not None:
            sent.append(url)
        if isinstance(value, int):
            raise urllib.error.HTTPError(url, value, "error", {}, None)
        if isinstance(value, tuple):
            return Response(*value)
        return Response(url, value)
    return urlopen


def links(*packages):
    return "".join(f'<a href="/store/apps/details?id={p}">x</a>' for p in packages)


def downloads(bucket):
    return f'<div class="wVqUob"><div class="ClM7O">{bucket}</div><div class="g1rdde">Downloads</div></div>'



class Pool(unittest.TestCase):
    def test_buckets(self):
        self.assertEqual(pool.bucket_value("1B+"), 10**9)
        self.assertEqual(pool.bucket_value("500M+"), 5 * 10**8)
        self.assertEqual(pool.bucket_value("1,000,000+"), 10**6)
        self.assertEqual(pool.bucket_value("unknown"), 0)

    def test_freeze_ties_by_the_seeded_draw(self):
        rows = [{"date": "d", "category": "social", "rank": i, "package": f"p{i}", "bucket": b}
                for i, b in enumerate(["1B+", "500M+", "500M+", "500M+", "100M+"], 1)]
        a = pool.freeze(rows, 7, 3)
        self.assertEqual(a[0]["package"], "p1")
        self.assertEqual(len(a), 3)
        self.assertEqual(a, pool.freeze(list(reversed(rows)), 7, 3))  # Play's rank does not order ties
        seeds = {tuple(r["package"] for r in pool.freeze(rows, s, 3)) for s in range(20)}
        self.assertGreater(len(seeds), 1)

    PLAY = 'package="com.android.vending"'
    MARK = " Star rating:"

    def chart_screen(self):
        """A chart screen as Play 54 dumps it on the A40: ranks as texts left of rows that carry only a description."""
        p = self.PLAY
        return ('<hierarchy>'
                f'<node {p} content-desc="" bounds="[0,0][1080,2340]"/>'
                f'<node {p} text="1" bounds="[36,544][144,604]"/>'
                f'<node {p} content-desc="WhatsApp Communication Messaging Star rating: 4.5 91 MB" '
                'bounds="[348,482][1044,667]"/>'
                f'<node {p} content-desc="Top free" bounds="[36,302][404,398]"/>'
                f'<node {p} content-desc="Communication" bounds="[428,302][943,398]"/>'
                f'<node {p} text="2" bounds="[36,801][144,861]"/>'
                f'<node {p} content-desc="Trendyol - Online Alışveriş Shopping Online marketplace Star rating: 4.5" '
                'bounds="[348,739][1044,924]"/>'
                f'<node {p} text="3" bounds="[36,1058][144,1118]"/>'
                f'<node {p} content-desc="Telegram Communication Messaging Sharing Installed" '
                'bounds="[348,996][1044,1181]"/>'
                f'<node {p} content-desc="Cut Off Communication Star rating: 4.0" bounds="[348,2200][1044,2340]"/>'
                '<node package="org.other" text="3" bounds="[36,2250][144,2300]"/>'
                '<node package="org.other" content-desc="Elsewhere Star rating: 1.0" bounds="[348,2200][1044,2340]"/>'
                f'<node {p} content-desc="Hidden Star rating: 2.0" bounds="[0,0][0,0]"/>'
                '</hierarchy>')

    def test_chart_rows_pair_ranks_with_labels_of_plays_own_rows(self):
        self.assertEqual(pool.chart_rows(self.chart_screen(), self.MARK),
                         [(1, "WhatsApp Communication Messaging"),
                          (2, "Trendyol - Online Alışveriş Shopping Online marketplace"),
                          (3, "Telegram Communication Messaging Sharing")])  # an installed app shows no rating
        self.assertEqual(pool.chart_rows("not xml", self.MARK), [])

    def test_a_row_is_a_description_with_the_marker_or_installed(self):
        p = self.PLAY
        rank = f'<node {p} text="1" bounds="[36,544][144,604]"/>'
        for desc in ("Sponsored WhatsApp Communication", "Top free", "Installed", "Communication Installed now"):
            xml = f'<hierarchy>{rank}<node {p} content-desc="{desc}" bounds="[348,482][1044,667]"/></hierarchy>'
            self.assertEqual(pool.chart_rows(xml, self.MARK), [], desc)
        xml = (f'<hierarchy>{rank}<node {p} content-desc="Ad Shown Here" bounds="[348,482][1044,667]"/>'
               f'<node {p} content-desc="WhatsApp Communication Star rating: 4.5" bounds="[348,482][1044,667]"/>'
               '</hierarchy>')
        self.assertEqual(pool.chart_rows(xml, self.MARK), [(1, "WhatsApp Communication")])

    def test_two_labels_at_one_rank_stop(self):
        p = self.PLAY
        rank = f'<node {p} text="1" bounds="[36,544][144,604]"/>'
        two = (f'<hierarchy>{rank}<node {p} content-desc="WhatsApp Communication Star rating: 4.5" '
               f'bounds="[348,482][1044,667]"/><node {p} content-desc="Telegram Communication Star rating: 4.4" '
               'bounds="[348,500][1044,600]"/></hierarchy>')
        with self.assertRaises(SystemExit):
            pool.chart_rows(two, self.MARK)
        twice = (f'<hierarchy>{rank}<node {p} content-desc="WhatsApp Communication Star rating: 4.5" '
                 f'bounds="[348,482][1044,667]"/><node {p} text="1" bounds="[36,844][144,904]"/>'
                 f'<node {p} content-desc="Telegram Communication Star rating: 4.4" bounds="[348,782][1044,967]"/>'
                 '</hierarchy>')
        with self.assertRaises(SystemExit):
            pool.chart_rows(twice, self.MARK)
        # one row's description on a node and its child: one label
        same = two.replace("Telegram Communication Star rating: 4.4", "WhatsApp Communication Star rating: 4.5")
        self.assertEqual(pool.chart_rows(same, self.MARK), [(1, "WhatsApp Communication")])
        self.assertTrue(pool.has_desc(self.chart_screen(), "Top free"))
        self.assertFalse(pool.has_desc(self.chart_screen(), "Hidden Star rating: 2.0"))  # no area on the screen

    def test_titles_are_guessed_before_a_category_or_genre_name(self):
        self.assertEqual(pool.guess_title("WhatsApp Communication Messaging", "Communication"), "WhatsApp")
        # the chart's own category first: a genre or category word inside the title does not cut it
        self.assertEqual(pool.guess_title("Spotify: Music and Podcasts Music & Audio Podcast", "Music & Audio"),
                         "Spotify: Music and Podcasts")
        # any app category of Play's list, not only the chart's: TikTok names Social in Entertainment's chart
        self.assertEqual(pool.guess_title("TikTok Social Networking Live", "Entertainment"), "TikTok")
        # Games rows name a genre after the title, and their tags may name more genres
        self.assertEqual(pool.guess_title("Subway Surfers Arcade Casual Single player", "Games"), "Subway Surfers")
        self.assertEqual(pool.guess_title("Roblox Adventure Multiplayer Casual", "Games"), "Roblox")
        self.assertEqual(pool.guess_title("Candy Crush Saga Puzzle Match 3 Casual", "Games"), "Candy Crush Saga")
        self.assertEqual(pool.guess_title("8 Ball Pool Sports Billiards", "Games"), "8 Ball Pool")
        self.assertIsNone(pool.guess_title("King Legends Fun Times", "Entertainment"))
        self.assertIsNone(pool.guess_title("Communication", "Communication"))  # never an empty title
        self.assertIsNone(pool.guess_title("Racing", "Games"))

    def test_the_details_page_must_show_the_title(self):
        page = details_page("WhatsApp", "WhatsApp LLC")
        label = "WhatsApp Communication Messaging"
        self.assertEqual(pool.details_title(page, label, "WhatsApp"), "whatsapp")
        # with a guess, a text equal to it: another app's page whose title only begins with it does not pass
        self.assertIsNone(pool.details_title(details_page("WhatsApp Business", "WhatsApp LLC"), label, "WhatsApp"))
        self.assertIsNone(pool.details_title(page, "WhatsApp Business Communication", "WhatsApp Business"))
        # texts of another app's window are never read
        self.assertIsNone(pool.details_title(page.replace(PLAY_PKG, 'package="org.other"'), label, "WhatsApp"))

    def test_with_no_guess_the_text_must_be_the_pages_title_not_the_developers_name(self):
        label = "King Legends Fun Times"
        # Candy Crush's page: King, its developer, begins the label at a word boundary, but is not the page's title
        self.assertIsNone(pool.details_title(details_page("Candy Crush Saga", "King"), label))
        self.assertEqual(pool.details_title(details_page("King Legends", "Legends Studio"), label), "king legends")
        # the title is Play's topmost text, with the developer's line below it
        self.assertIsNone(pool.details_title(details_page("Legends Studio", "King Legends"), label))
        self.assertIsNone(pool.details_title(screen(leaf(text="King Legends", b="[200,300][900,380]")), label))
        # at least 4 characters
        self.assertIsNone(pool.details_title(details_page("Abc", "Dev"), "Abc Fun Times"))
        self.assertIsNone(pool.details_title(details_page("WhatsAppX", "Dev"), "WhatsApp Fun"))

    def test_web_details_give_the_install_bucket(self):
        html = ('<div class="wVqUob"><div class="ClM7O">4.5star</div><div class="g1rdde">243M reviews</div></div>'
                '<div class="wVqUob"><div class="ClM7O">10B+</div><div class="g1rdde">Downloads</div></div>')
        self.assertEqual(pool.web_bucket(html), "10B+")
        self.assertEqual(pool.bucket_value(pool.web_bucket(html.replace("10B+", "100K+"))), 10**5)
        self.assertEqual(pool.web_bucket(html.replace("10B+", "500+")), "500+")
        self.assertEqual(pool.web_bucket("<div>no count</div>"), "")

    def test_an_age_rating_is_never_a_bucket(self):
        for text in ("12+", "18+", "3+", "50+", "99+"):
            self.assertIsNone(pool.BUCKET.match(text), text)
            self.assertEqual(pool.bucket_value(text), 0, text)
        for text, value in (("100+", 100), ("1,000+", 1000), ("5K+", 5000), ("1.5K+", 1500), ("1B+", 10**9)):
            self.assertEqual(pool.bucket_value(text), value, text)
        html = '<div class="ClM7O"><span>12+</span></div><div class="g1rdde">Downloads</div>'
        self.assertEqual(pool.web_bucket(html.replace("<span>12+</span>", "12+")), "")
        self.assertEqual(pool.web_bucket('<div>Rated for 12+</div><div>Downloads</div>'), "")

    def test_the_focus_is_read_from_dumpsys_window(self):
        self.assertEqual(pool.focused_package(FOCUS_PLAY), "com.android.vending")
        self.assertEqual(pool.focused_package(FOCUS_OTHER), "org.other")
        self.assertEqual(pool.focused_package(FOCUS_PLAY + FOCUS_PLAY), "com.android.vending")
        for text in ("", "  mCurrentFocus=null\n", FOCUS_PLAY + FOCUS_OTHER, FOCUS_PLAY + "  mCurrentFocus=null\n",
                     "  mCurrentFocus=Window{ab12 u0 PopupWindow:1d2e3f}\n"):
            self.assertIsNone(pool.focused_package(text), text)

    def test_a_tap_must_hit_its_target(self):
        tab = leaf("Top charts", b="[0,2200][270,2340]")
        key = pool.node_key(pool.target_nodes(screen(tab), {"desc": "Top charts"}, self.MARK)[0])
        self.assertTrue(pool.hit_ok(screen(tab), key, [(135, 2270)]))
        # a view drawn after it over the point, of Play or of another window
        self.assertFalse(pool.hit_ok(screen(tab, leaf(b="[0,2000][1080,2340]")), key, [(135, 2270)]))
        self.assertFalse(pool.hit_ok(screen(tab, overlay=leaf(b="[0,2000][1080,2340]", pkg='package="org.other"')),
                                     key, [(135, 2270)]))
        # a child of the target is the target
        nested = (f'<node {PLAY_PKG} class="c" text="" content-desc="Top charts" bounds="[0,2200][270,2340]">'
                  + leaf(text="Top charts", b="[20,2250][250,2300]") + '</node>')
        key = pool.node_key(pool.target_nodes(screen(nested), {"desc": "Top charts"}, self.MARK)[0])
        self.assertTrue(pool.hit_ok(screen(nested), key, [(135, 2270)]))
        # the same node with other bounds is not the same node
        self.assertFalse(pool.hit_ok(screen(nested.replace("[0,2200][270,2340]", "[0,2100][270,2340]")), key,
                                     [(135, 2270)]))

    def test_search_candidates_keep_the_pages_order_without_repeats(self):
        html = ('<a href="/store/apps/details?id=com.whatsapp">x</a><a href="/store/apps/details?id=com.whatsapp">'
                '<a href="/store/apps/details?id=com.whatsapp.w4b&hl=en"><a href="details?id=org.telegram.messenger">'
                '<a href="details?id=notapackage">')
        self.assertEqual(pool.search_candidates(html, 2), ["com.whatsapp", "com.whatsapp.w4b"])
        self.assertEqual(pool.search_candidates(html, 5), ["com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger"])

    def test_taps_refuse_install_price_and_app_rows(self):
        p = self.PLAY
        xml = ('<hierarchy><node package="org.other" content-desc="Top charts" bounds="[0,200][100,250]"/>'
               f'<node {p} resource-id="v:id/tab" content-desc="Top charts" bounds="[0,0][100,50]"/>'
               f'<node {p} resource-id="v:id/buy" text="Install" bounds="[0,60][100,90]"/>'
               f'<node {p} resource-id="v:id/price" text="₺29,99" bounds="[0,60][100,90]"/>'
               f'<node {p} content-desc="Communication" bounds="[75,1964][1005,2110]"/>'
               f'<node {p} content-desc="Game Star rating: 4.0" bounds="[0,100][100,150]"/>'
               f'<node {p} content-desc="Telegram Communication Installed" bounds="[0,160][100,190]"/></hierarchy>')
        self.assertEqual(pool.tap_target(xml, {"desc": "Top charts"}, self.MARK), (50, 25))
        self.assertEqual(pool.tap_target(xml, {"desc": "Communication"}, self.MARK), (540, 2037))
        self.assertIsNone(pool.tap_target(xml.replace(f'{p} resource-id="v:id/tab"', 'package="org.other"'),
                                          {"desc": "Top charts"}, self.MARK))
        for target in ({"id": "v:id/buy"}, {"id": "v:id/price"}, {"desc": "Game Star rating: 4.0"},
                       {"desc": "Telegram Communication Installed"}):
            with self.assertRaises(device.Refused):
                pool.tap_target(xml, target, self.MARK)
        self.assertIsNone(pool.tap_target(xml, {"id": "v:id/none"}, self.MARK))

    def test_swipes_run_over_the_list_that_holds_the_rows(self):
        def is_row(x, n):
            return pool.is_row_desc(pool.desc_of(n), self.MARK)
        page = chart_page(1, ["A Communication", "B Communication"], "Communication")
        view = pool.scroll_view(page, is_row)
        self.assertEqual(pool.bounds(view), (0, 420, 1080, 2340))
        self.assertEqual(pool.swipe_points(pool.bounds(view)), (540, 1860, 540, 996))
        self.assertIsNone(pool.scroll_view(chart_page(1, ["A Communication"], "Communication"), is_row))  # one row
        self.assertIsNone(pool.scroll_view(page.replace(PLAY_PKG, 'package="org.other"'), is_row))
        short = page.replace('bounds="[0,420][1080,2340]"', 'bounds="[0,420][1080,800]"')
        self.assertIsNone(pool.scroll_view(short, is_row))

    def test_label_listings_round_trip(self):
        with tempfile.TemporaryDirectory() as d:
            path = os.path.join(d, "labels.tsv")
            rows = [{"date": "2026-11-29", "category": "Communication", "rank": 1, "label": "WhatsApp Communication"}]
            digest = pool.write_table(path, rows, pool.LABEL_COLUMNS)
            self.assertEqual(digest, hashlib.sha256(get(path).encode()).hexdigest())
            self.assertEqual(pool.read_table(path, pool.LABEL_COLUMNS),
                             [{"date": "2026-11-29", "category": "Communication", "rank": "1",
                               "label": "WhatsApp Communication"}])


class Chart(unittest.TestCase):
    """pool.py chart on a fake phone: every input through Phone.input, each tap and swipe checked."""
    LABELS = [f"App{i} Communication Messaging" for i in range(1, 10)]

    def screens(self, **change):
        s = {"blank": screen(), "home": HOME, "prompt": PROMPT,
             "chart0": chart_page(1, ["Other Tools", "More Tools"]),
             "listA": category_list(["Art & Design", "Auto & Vehicles", "Beauty", "Books & Reference", "Business"]),
             "listB": category_list(["Comics", "Communication", "Dating", "Education", "Entertainment"]),
             "c1": chart_page(1, self.LABELS[0:3], "Communication"),
             "c2": chart_page(3, self.LABELS[2:6], "Communication", installed=(4,)),
             "c3": chart_page(7, self.LABELS[6:9], "Communication")}
        s.update(change)
        return s

    MOVES = {(None, "start:https://play.google.com/store/apps"): "home", ("home", "tap:Top charts"): "chart0",
             ("chart0", "tap:Categories"): "listA", ("listA", "swipe"): "listB", ("listB", "tap:Communication"): "c1",
             ("c1", "swipe"): "c2", ("c2", "swipe"): "c3", ("prompt", "back"): "home", (None, "home"): "blank"}

    def run_chart(self, phone, ui=UI, category="Communication"):
        with tempfile.TemporaryDirectory() as d:
            ui_path, out = os.path.join(d, "ui.json"), os.path.join(d, "labels.tsv")
            put(ui_path, json.dumps(ui))
            stop, text = run_quietly(["chart", category, "--ui", ui_path, "--date", "2026-11-29", "--out", out], phone)
            rows = pool.read_table(out, pool.LABEL_COLUMNS) if os.path.exists(out) else None
        return stop, rows, text

    def assert_closed(self, phone):
        """Home, then the package list, on every path."""
        self.assertEqual(phone.inputs[-1], "input keyevent KEYCODE_HOME")
        self.assertEqual(phone.events[-1], "packages")
        self.assertEqual(phone.events.count("packages"), 2)
        self.assertTrue(phone.checked())

    def test_a_category_is_read_through_checked_inputs(self):
        phone = FakePhone(self.screens(), self.MOVES)
        stop, rows, text = self.run_chart(phone)
        self.assertIsNone(stop, text)
        self.assertEqual([(r["rank"], r["label"]) for r in rows],
                         [(str(i), self.LABELS[i - 1]) for i in range(1, 8)])
        self.assertEqual(phone.whats[1:-1],
                         ["tap:Top charts", "tap:Categories", "swipe", "tap:Communication", "swipe", "swipe"])
        self.assertIn("--activity-clear-task", phone.inputs[0])
        self.assertNotIn("input keyevent KEYCODE_BACK", phone.inputs)
        self.assert_closed(phone)

    def test_no_swipe_on_a_chart_that_does_not_show_its_category(self):
        # after one swipe the chip no longer names the category: the round is not the chart, and the reading stops
        phone = FakePhone(self.screens(c2=chart_page(3, self.LABELS[2:6])), self.MOVES)
        stop, rows, text = self.run_chart(phone)
        self.assertIsNone(stop, text)
        self.assertEqual([r["rank"] for r in rows], ["1", "2", "3"])
        self.assertIn("found no rows", text)
        self.assertEqual(sum(c.startswith("input swipe") for c in phone.inputs), 2)  # the list's and the chart's one
        self.assert_closed(phone)
        # the chip names another category: the switch's check stops before any swipe on the chart
        phone = FakePhone(self.screens(c1=chart_page(1, self.LABELS[0:3], "Dating")), self.MOVES)
        stop, rows, _ = self.run_chart(phone)
        self.assertIn("did not switch", str(stop))
        self.assertEqual(sum(c.startswith("input swipe") for c in phone.inputs), 1)
        self.assert_closed(phone)
        # the category shown, but not at the chip's height
        moved = chart_page(1, self.LABELS[0:3], "Communication").replace("[428,302][943,398]", "[428,1302][943,1398]")
        phone = FakePhone(self.screens(c1=moved), self.MOVES)
        stop, _, _ = self.run_chart(phone)
        self.assertIn("did not switch", str(stop))

    def test_no_input_while_another_app_holds_the_focus(self):
        phone = FakePhone(self.screens(), self.MOVES, focus=FOCUS_OTHER)
        stop, rows, _ = self.run_chart(phone)
        self.assertIsInstance(stop, pool.device.Refused)
        self.assertEqual(phone.taps(), [])
        self.assert_closed(phone)
        # the focus leaves Play on the chart: no swipe there
        phone = FakePhone(self.screens(), self.MOVES, focus=lambda p: FOCUS_OTHER if p.state == "c1" else FOCUS_PLAY)
        stop, _, _ = self.run_chart(phone)
        self.assertIsInstance(stop, pool.device.Refused)
        self.assertEqual(phone.whats[-2], "tap:Communication")
        self.assert_closed(phone)

    def test_no_tap_when_another_view_covers_the_point(self):
        for overlay in (dict(overlay=leaf(b="[0,2000][1080,2340]", pkg='package="org.other"')),
                        dict(cover=leaf("Sheet", b="[0,2000][1080,2340]"))):
            cover = overlay.pop("cover", "")
            home = screen(leaf("Home"), leaf("Top charts", b="[0,2200][270,2340]"), cover, **overlay)
            phone = FakePhone(self.screens(home=home), self.MOVES)
            stop, _, _ = self.run_chart(phone)
            self.assertIsInstance(stop, pool.device.Refused)
            self.assertIn("covers", str(stop))
            self.assertEqual(phone.taps(), [])
            self.assert_closed(phone)

    def test_no_tap_when_the_fresh_dump_differs(self):
        # the tab moves between the dump the step waited for and the fresh one
        dumps = iter([HOME, HOME.replace("[0,2200][270,2340]", "[0,2100][270,2240]")] + [HOME] * 20)
        screens = self.screens()
        phone = FakePhone(screens, self.MOVES)
        real = phone.xml
        phone.xml = lambda: next(dumps) if phone.state == "home" else real()
        stop, _, _ = self.run_chart(phone)
        self.assertIsInstance(stop, pool.device.Refused)
        self.assertEqual(phone.taps(), [])
        self.assert_closed(phone)

    def test_back_once_and_only_over_a_known_prompt_in_plays_focus(self):
        moves = dict(self.MOVES)
        moves[(None, "start:https://play.google.com/store/apps")] = "prompt"
        phone = FakePhone(self.screens(), moves)
        stop, rows, text = self.run_chart(phone)
        self.assertIsNone(stop, text)
        self.assertEqual(phone.inputs.count("input keyevent KEYCODE_BACK"), 1)
        # a prompt that stays: Back once, then a stop
        moves[("prompt", "back")] = "prompt"
        phone = FakePhone(self.screens(), moves)
        stop, _, _ = self.run_chart(phone)
        self.assertIn("shows no 'Top charts'", str(stop))
        self.assertEqual(phone.inputs.count("input keyevent KEYCODE_BACK"), 1)
        self.assert_closed(phone)
        # an unknown screen, or a known prompt while another app holds the focus: no Back at all
        for screens, focus in ((self.screens(prompt=screen(leaf(text="Sign in to continue"))), FOCUS_PLAY),
                               (self.screens(), FOCUS_OTHER)):
            phone = FakePhone(screens, moves, focus=focus)
            stop, _, _ = self.run_chart(phone)
            self.assertIsNotNone(stop)
            self.assertNotIn("input keyevent KEYCODE_BACK", phone.inputs)
            self.assert_closed(phone)

    def test_a_rank_with_two_labels_across_rounds_stops(self):
        c2 = chart_page(3, ["Changed Communication"] + self.LABELS[3:6], "Communication")
        phone = FakePhone(self.screens(c2=c2), self.MOVES)
        stop, rows, _ = self.run_chart(phone)
        self.assertIn("rank 3 with two labels", str(stop))
        self.assertIsNone(rows)
        self.assert_closed(phone)

    def test_gaps_in_the_ranks_are_reported(self):
        c2 = chart_page(5, self.LABELS[4:6], "Communication")
        phone = FakePhone(self.screens(c2=c2), self.MOVES)
        stop, rows, text = self.run_chart(phone)
        self.assertIsNone(stop, text)
        self.assertEqual([r["rank"] for r in rows], ["1", "2", "3", "5", "6", "7", "8"])
        self.assertIn("gaps in the ranks: 4", text)

    def test_the_package_list_is_checked_after_an_error(self):
        phone = FakePhone(self.screens(home=screen(leaf("Home"))), self.MOVES)
        real = phone.packages
        calls = []

        def packages():
            calls.append(1)
            return real() | ({"new.app"} if len(calls) > 1 else set())
        phone.packages = packages
        stop, _, _ = self.run_chart(phone)
        self.assertIn("package list changed", str(stop))
        self.assertEqual(phone.inputs[-1], "input keyevent KEYCODE_HOME")

    def test_the_games_chart_needs_no_category(self):
        games = [f"Game{i} Arcade Casual" for i in range(1, 8)]
        screens = {"blank": screen(), "home": HOME, "g1": chart_page(1, games[:4]), "g2": chart_page(4, games[3:])}
        moves = {(None, "start:https://play.google.com/store/games"): "home", ("home", "tap:Top charts"): "g1",
                 ("g1", "swipe"): "g2", (None, "home"): "blank"}
        phone = FakePhone(screens, moves)
        stop, rows, text = self.run_chart(phone, category="Games")
        self.assertIsNone(stop, text)
        self.assertEqual([r["label"] for r in rows], games)
        self.assertEqual(phone.whats[1:-1], ["tap:Top charts", "swipe"])
        self.assert_closed(phone)


class Resolve(unittest.TestCase):
    """pool.py resolve on a fake phone and a fake Play web site."""
    LABELS = [("Communication", "1", "WhatsApp Communication Messaging"),
              ("Games", "1", "Subway Surfers Arcade Casual Single player"),
              ("Entertainment", "2", "King Legends Fun Times")]
    PAGES = {"d:com.whatsapp.w4b": details_page("WhatsApp Business", "WhatsApp LLC"),
             "d:com.whatsapp": details_page("WhatsApp", "WhatsApp LLC"),
             "d:a.fake": details_page("Subway Surfers", "Copycat"),
             "d:com.kiloo.subwaysurf": details_page("Subway Surfers", "SYBO Games"),
             "d:com.king.candycrushsaga": details_page("Candy Crush Saga", "King")}
    SEARCHES = {"WhatsApp": links("com.whatsapp.w4b", "com.whatsapp"),
                "Subway Surfers": links("a.fake", "com.kiloo.subwaysurf"),
                "King Legends Fun Times": links("com.king.candycrushsaga")}
    DETAILS = {"com.whatsapp": downloads("5B+"), "a.fake": 404, "com.kiloo.subwaysurf": downloads("1B+"),
               "com.king.candycrushsaga": downloads("1B+")}

    def run_resolve(self, searches=None, details=None, labels=None):
        phone = FakePhone(dict(self.PAGES, blank=screen()), {(None, "home"): "blank"})
        sent = []
        web = fake_web(self.SEARCHES if searches is None else searches, self.DETAILS if details is None else details,
                       sent)
        with tempfile.TemporaryDirectory() as d:
            src, out, miss = (os.path.join(d, n) for n in ("labels.tsv", "raw.tsv", "unresolved.tsv"))
            pool.write_table(src, [dict(zip(pool.LABEL_COLUMNS, ("2026-11-29",) + row)) for row in
                                   (labels or self.LABELS)], pool.LABEL_COLUMNS)
            stop, text = run_quietly(["resolve", "--in", src, "--out", out, "--unresolved", miss], phone, web)
            rows, unresolved = pool.read_rows(out), pool.read_table(miss, pool.UNRESOLVED_COLUMNS)
        return stop, rows, unresolved, phone, sent, text

    def test_each_candidate_is_checked_on_a_fresh_page_and_the_bucket_comes_from_the_web(self):
        stop, rows, unresolved, phone, sent, text = self.run_resolve()
        self.assertIsNone(stop, text)
        self.assertEqual([(r["package"], r["bucket"]) for r in rows],
                         [("com.whatsapp", "5B+"), ("com.kiloo.subwaysurf", "1B+")])  # a.fake: web 404, a miss
        self.assertEqual([r["rank"] for r in unresolved], ["2"])  # the developer's name is not the page's title
        self.assertEqual(unresolved[0]["tried"], "com.king.candycrushsaga")
        starts = [c for c in phone.inputs if c.startswith("am start")]
        self.assertEqual(len(starts), 5)
        self.assertTrue(all("--activity-clear-task" in c for c in starts))
        self.assertEqual(phone.taps(), [])
        self.assertEqual(phone.inputs[-1], "input keyevent KEYCODE_HOME")
        self.assertEqual(phone.events[-1], "packages")
        self.assertIn("0 unknown buckets, 0 duplicate packages", text)
        # only the guessed title, then the label, is sent; nothing of the phone's screen
        queries = [urllib.parse.parse_qs(urllib.parse.urlsplit(u).query).get("q", [None])[0] for u in sent]
        self.assertEqual([q for q in queries if q], ["WhatsApp", "Subway Surfers", "King Legends Fun Times"])

    def test_a_search_404_is_a_miss_and_an_unknown_bucket_is_counted(self):
        searches = dict(self.SEARCHES, WhatsApp=404)
        searches["WhatsApp Communication Messaging"] = links("com.whatsapp")
        stop, rows, _, _, _, text = self.run_resolve(searches, dict(self.DETAILS, **{"com.whatsapp": "<div/>"}))
        self.assertIsNone(stop, text)
        self.assertEqual(rows[0]["bucket"], "unknown")
        self.assertIn("1 unknown buckets", text)

    def test_duplicate_packages_are_counted(self):
        labels = [("Communication", "1", "WhatsApp Communication Messaging"),
                  ("Social", "4", "WhatsApp Communication Messaging")]
        stop, rows, _, _, _, text = self.run_resolve(labels=labels)
        self.assertIsNone(stop, text)
        self.assertIn("1 duplicate packages (com.whatsapp)", text)

    def test_a_429_stops_cleanly_and_keeps_the_rows_written(self):
        searches = dict(self.SEARCHES, **{"Subway Surfers": 429})
        stop, rows, unresolved, phone, sent, text = self.run_resolve(searches)
        self.assertIn("429", str(stop))
        self.assertEqual([r["package"] for r in rows], ["com.whatsapp"])
        self.assertEqual(unresolved, [])
        self.assertFalse(any("King" in u for u in sent))  # never retried, nothing after the stop
        self.assertEqual(phone.inputs[-1], "input keyevent KEYCODE_HOME")
        self.assertEqual(phone.events[-1], "packages")

    def test_a_consent_page_stops(self):
        details = dict(self.DETAILS, **{"com.whatsapp": ("https://consent.google.com/ml?continue=x", "<form>")})
        stop, rows, _, phone, _, _ = self.run_resolve(details=details)
        self.assertIn("consent or CAPTCHA", str(stop))
        self.assertEqual(rows, [])
        self.assertEqual(phone.events[-1], "packages")

    def test_web_errors(self):
        for code, kind in ((404, pool.WebMiss), (429, pool.WebStop), (500, pool.WebStop)):
            with mock.patch.object(pool.urllib.request, "urlopen", fake_web({}, {"a.b": code})):
                with self.assertRaises(kind):
                    pool.web_get(pool.DETAILS.format(p="a.b"))

        def offline(request, timeout=None):
            raise urllib.error.URLError("no route")
        with mock.patch.object(pool.urllib.request, "urlopen", offline):
            with self.assertRaises(pool.WebStop):
                pool.web_get(pool.DETAILS.format(p="a.b"))
        for final, page in (("https://www.google.com/sorry/index?continue=x", "<p>unusual traffic</p>"),
                            ("https://play.google.com/store/apps", '<div id="captcha-form"></div>')):
            with mock.patch.object(pool.urllib.request, "urlopen", fake_web({}, {"a.b": (final, page)})):
                with self.assertRaises(pool.WebStop):
                    pool.web_get(pool.DETAILS.format(p="a.b"))

    def test_the_phone_is_left_at_home_and_checked_when_the_phone_fails(self):
        phone = FakePhone(dict(self.PAGES, blank=screen()), {(None, "home"): "blank"})

        def broken():
            raise RuntimeError("adb went away")
        phone.ui_dump = broken
        with tempfile.TemporaryDirectory() as d:
            src, out = os.path.join(d, "labels.tsv"), os.path.join(d, "raw.tsv")
            pool.write_table(src, [dict(zip(pool.LABEL_COLUMNS, ("2026-11-29",) + self.LABELS[0]))],
                             pool.LABEL_COLUMNS)
            with self.assertRaises(RuntimeError):
                run_quietly(["resolve", "--in", src, "--out", out], phone, fake_web(self.SEARCHES, self.DETAILS))
        self.assertEqual(phone.inputs[-1], "input keyevent KEYCODE_HOME")
        self.assertEqual(phone.events[-1], "packages")


class Cover(unittest.TestCase):
    def test_the_newest_scan_of_a_package_wins(self):
        with tempfile.TemporaryDirectory() as d:
            for folder, code, ids in (("2026-11-28-a.b-7", 7, [1]), ("2026-11-29-a.b-8", 8, [2]), ("2026-11-27-a.b-9", 9, [3])):
                os.makedirs(os.path.join(d, folder))
                put(os.path.join(d, folder, "scan.json"),
                    json.dumps({"package": "a.b", "version_code": code, "exodus_embedded": ids}))
            self.assertEqual(cover.read_scans(d), {"a.b": {2}})

    def test_pinned_copy_and_parser(self):
        self.assertTrue(cover.pinned_sha256().startswith("9f4764b0"))
        with tempfile.TemporaryDirectory() as d:
            page = os.path.join(d, "trackers.html")
            put(page, PAGE)
            with self.assertRaises(SystemExit):
                cover.top50(page)
            digest = hashlib.sha256(PAGE.encode()).hexdigest()
            top = cover.top50(page, pinned=digest)
        self.assertEqual(top, list(range(1, 51)))

    def test_greedy_cover_with_k_two(self):
        apps = {"a": {1, 2, 3}, "b": {1, 2}, "c": {3, 4}, "d": {4}, "e": {9}, "f": {1, 2}}
        chosen, short = cover.greedy(apps, [1, 2, 3, 4, 5], 2, seed=1)
        names = [c["package"] for c in chosen]
        self.assertEqual(names[0], "a")  # meets three needs
        self.assertIn("c", names)  # the only other app with tracker 3
        need = {t: 2 for t in [1, 2, 3, 4, 5]}
        for c in chosen:
            for t in c["met"]:
                need[t] -= 1
        self.assertEqual({t: n for t, n in need.items() if n > 0}, {5: 2})
        self.assertEqual(short, [{"tracker": 5, "needed": 2, "chosen": 0, "in_pool": 0}])
        self.assertNotIn("e", names)
        self.assertEqual(chosen, cover.greedy(apps, [1, 2, 3, 4, 5], 2, seed=1)[0])

    def test_ties_follow_the_seed(self):
        apps = {f"p{i}": {1} for i in range(8)}
        firsts = {cover.greedy(apps, [1], 1, seed=s)[0][0]["package"] for s in range(30)}
        self.assertGreater(len(firsts), 1)


class Crossing(unittest.TestCase):
    def setUp(self):
        self.root = tempfile.mkdtemp()
        os.makedirs(os.path.join(self.root, "data", "exodus"))
        os.makedirs(os.path.join(self.root, "data", "blocking"))
        put(os.path.join(self.root, "data", "exodus", "trackers.tsv"), 
            "1\tAdKit\tAds\thttps://x\tcom.adkit.\tadkit\\.com\n2\tLonely\tAds\thttps://y\tcom.lonely.\t\n"
            "3\tWaits\tAds\thttps://z\tcom.waits.\t\n")
        put(os.path.join(self.root, "data", "blocking", "hosts.tsv"), 
            "t.adkit.com\tcom.adkit:sdk\tcom.adkit.\tblock\t-\tf\tcode\ts\td\n"
            "fis.example.com\tcom.fire:installations\tcom.fire.installations.\tkeep\t-\tf\tcode\ts\td\n")
        put(os.path.join(self.root, "data", "blocking", "waiting.tsv"), 
            "Waits SDK\tcom.waits.\tWaits\tclosed\td\n")

    def tearDown(self):
        import shutil
        shutil.rmtree(self.root)

    def test_mapping(self):
        m = cross.Mapping(self.root)
        self.assertEqual(m.exodus(1), {"com.adkit:sdk"})
        self.assertEqual(m.exodus(2), {"unmapped:2"})
        self.assertEqual(m.exodus(3), {"name:Waits SDK"})
        self.assertEqual(m.exodus(99), {"unmapped:99"})
        self.assertEqual(m.prefixes(["com.fire.installations."]), {"com.fire:installations"})

    def test_attribution_counts(self):
        m = cross.Mapping(self.root)
        scans = [{"package": f"w{i}", "exodus_embedded": [1]} for i in range(3)]
        scans += [{"package": "x", "exodus_embedded": [], "table_prefixes": ["com.fire.installations."]},
                  {"package": "y", "exodus_embedded": [], "sdks": ["pawns"]}]
        records = [{"package": f"w{i}", "arm": "off", "hosts": [{"host": "t.adkit.com", "domain": "adkit.com"}]}
                   for i in range(3)]
        records += [{"package": "x", "arm": "forced:fis.example.com", "marks": [{"text": "sign-in fails"}],
                     "hosts": [{"host": "fis.example.com"}, {"host": "cdn.shared.net"}]},
                    {"package": "w0", "arm": "off", "hosts": [{"host": "cdn.shared.net"}]}]
        rows = {(r["sdk"], r["host"]): r for r in cross.cross(scans, records, m)}
        adkit = rows[("com.adkit:sdk", "t.adkit.com")]
        self.assertEqual((adkit["apps_holding"], adkit["with_reached"], adkit["without_reached"], adkit["attributed"]),
                         (3, 3, 0, 1))
        self.assertEqual(adkit["in_table"], "block")
        fire = rows[("com.fire:installations", "fis.example.com")]
        self.assertEqual((fire["with_reached"], fire["attributed"], fire["forced"]), (1, 0, "x: sign-in fails"))
        shared = rows[("com.adkit:sdk", "cdn.shared.net")]
        self.assertEqual((shared["with_reached"], shared["without_reached"], shared["attributed"]), (1, 1, 0))
        self.assertNotIn(("sdks:pawns", "t.adkit.com"), rows)

    def test_never_into_data(self):
        with self.assertRaises(SystemExit):
            cross.main(["--scans", self.root, "--records", self.root, "--out",
                        os.path.join(cross.ROOT, "data", "blocking", "candidates.tsv")])


class Split(unittest.TestCase):
    def test_draw_rule(self):
        apps = {f"call{i}": "calls" for i in range(5)}
        apps.update({"g1": "games", "b1": "browsers-news", "b2": "browsers-news", "vpn": "own-group"})
        sides = split.draw(apps)
        held = [p for p, (_, s) in sides.items() if s == "holdout"]
        self.assertEqual(sum(1 for p in held if p.startswith("call")), 2)  # round(5 / 3)
        self.assertEqual(sides["g1"], ("games", "calibrate"))  # n = 1 holds out none
        self.assertEqual(sum(1 for p in ("b1", "b2") if sides[p][1] == "holdout"), 1)  # max(1, round(2 / 3))
        self.assertEqual(sides["vpn"], ("own-group", "own-group"))
        self.assertEqual(sides, split.draw(dict(reversed(list(apps.items())))))  # the list's order does not matter

    def test_the_draw_is_python_random_by_class_order(self):
        import random
        rng = random.Random(split.SEED)
        calls = sorted(["c", "a", "b", "d"])
        rng.shuffle(calls)
        games = sorted(["z", "y", "x"])
        rng.shuffle(games)
        sides = split.draw({**{p: "calls" for p in "abcd"}, **{p: "games" for p in "xyz"}})
        self.assertEqual(sides[calls[-1]][1], "holdout")
        self.assertEqual(sides[games[-1]][1], "holdout")
        self.assertEqual([p for p in calls[:-1] if sides[p][1] == "holdout"], [])

    def test_output_written_once_and_read(self):
        with tempfile.TemporaryDirectory() as d:
            lst, out = os.path.join(d, "list.tsv"), os.path.join(d, "split.tsv")
            put(lst, "a\tcalls\nb\tcalls\nc\tcalls\nv\town-group\n")
            with contextlib.redirect_stdout(io.StringIO()):
                split.main(["--list", lst, "--out", out])
            digest = hashlib.sha256(get(out, "rb")).hexdigest()
            self.assertEqual(get(out + ".sha256").split()[0], digest)
            with self.assertRaises(SystemExit):
                split.main(["--list", lst, "--out", out])
            sides = split.read_split(out)
            self.assertEqual(sorted(sides.values()).count("holdout"), 1)
            self.assertTrue(split.readable(sides, "v"))
            self.assertFalse(split.readable(sides, [p for p, s in sides.items() if s == "holdout"][0]))
            self.assertFalse(split.readable(sides, "unlisted"))
            self.assertFalse(split.readable(None, "a"))
            # An addition's own draw is read beside the first; each file must match its .sha256, and no app be in two.
            lst2, out2 = os.path.join(d, "list2.tsv"), os.path.join(d, "split2.tsv")
            put(lst2, "x\tgames\ny\tgames\n")
            with contextlib.redirect_stdout(io.StringIO()):
                split.main(["--list", lst2, "--out", out2, "--addition", "1"])
            both = split.read_split([out, out2])
            self.assertEqual(set(both), {"a", "b", "c", "v", "x", "y"})
            put(out2 + ".sha256", "0" * 64 + "  split2.tsv\n")
            with self.assertRaises(SystemExit):
                split.read_split([out, out2])
            os.remove(out2 + ".sha256")
            with self.assertRaises(SystemExit):
                split.read_split(out2)
            with self.assertRaises(SystemExit):
                split.read_split([out, out])
            put(lst, mode="a", text="a\tgames\n")
            with self.assertRaises(SystemExit):
                split.read_list(lst)


if __name__ == "__main__":
    unittest.main()
