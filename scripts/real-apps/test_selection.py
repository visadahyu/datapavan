# SPDX-License-Identifier: Apache-2.0
"""Tests of the pool, the cover, the crossing and the split (T-PLAN Parts D and E, PREREG-2b section 5) on toy data."""
import contextlib
import hashlib
import io
import json
import os
import sys
import tempfile
import unittest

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
        self.assertTrue(pool.has_desc(self.chart_screen(), "Top free"))
        self.assertFalse(pool.has_desc(self.chart_screen(), "Hidden Star rating: 2.0"))  # no area on the screen

    def test_titles_are_guessed_before_the_category_and_checked_on_the_details_page(self):
        self.assertEqual(pool.guess_title("WhatsApp Communication Messaging", "Communication"), "WhatsApp")
        self.assertEqual(pool.guess_title("Spotify: Music and Podcasts Music & Audio Podcast", "Music & Audio"),
                         "Spotify: Music and Podcasts")
        self.assertIsNone(pool.guess_title("TikTok Social Networking Live", "Entertainment"))
        self.assertIsNone(pool.guess_title("Communication", "Communication"))  # never an empty title
        p = self.PLAY
        page = (f'<hierarchy><node {p} text="WhatsApp"/><node {p} text="WhatsApp LLC"/><node {p} text="4.5"/>'
                f'<node {p} text="5B+"/><node {p} text="Install"/></hierarchy>')
        label = "WhatsApp Communication Messaging"
        self.assertEqual(pool.details_title(page, label, "WhatsApp"), "whatsapp")
        self.assertEqual(pool.details_bucket(page), "5B+")
        # another app's page: its title does not begin the label at a word boundary
        self.assertIsNone(pool.details_title(page.replace('text="WhatsApp"', 'text="WhatsApp Business"'), label,
                                             "WhatsApp"))
        self.assertIsNone(pool.details_title(page, "WhatsAppX Communication", None))
        # a shorter text that begins the label does not pass for a longer guessed title
        self.assertIsNone(pool.details_title(page, "WhatsApp Business Communication", "WhatsApp Business"))
        # texts of another app's window are never read
        self.assertIsNone(pool.details_title(page.replace(p, 'package="org.other"'), label, None))

    def test_web_details_give_the_install_bucket(self):
        html = ('<div class="wVqUob"><div class="ClM7O">4.5star</div><div class="g1rdde">243M reviews</div></div>'
                '<div class="wVqUob"><div class="ClM7O">10B+</div><div class="g1rdde">Downloads</div></div>')
        self.assertEqual(pool.web_bucket(html), "10B+")
        self.assertEqual(pool.bucket_value(pool.web_bucket(html.replace("10B+", "100K+"))), 10**5)
        self.assertEqual(pool.web_bucket("<div>no count</div>"), "")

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

    def test_swipes_stay_inside_plays_window(self):
        self.assertEqual(pool.swipe_points(self.chart_screen()), (540, 1755, 540, 702))
        self.assertIsNone(pool.swipe_points('<hierarchy><node package="org.other" bounds="[0,0][1080,2340]"/></hierarchy>'))

    def test_label_listings_round_trip(self):
        with tempfile.TemporaryDirectory() as d:
            path = os.path.join(d, "labels.tsv")
            rows = [{"date": "2026-11-29", "category": "Communication", "rank": 1, "label": "WhatsApp Communication"}]
            digest = pool.write_table(path, rows, pool.LABEL_COLUMNS)
            self.assertEqual(digest, hashlib.sha256(get(path).encode()).hexdigest())
            self.assertEqual(pool.read_table(path, pool.LABEL_COLUMNS),
                             [{"date": "2026-11-29", "category": "Communication", "rank": "1",
                               "label": "WhatsApp Communication"}])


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
