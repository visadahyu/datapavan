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

    def test_dumps_reduce_to_packages_and_buckets(self):
        xml = ('<hierarchy><node resource-id="v:id/row" text="" content-desc=""><node resource-id="" '
               'content-desc="details?id=com.example.one, Example One"/></node>'
               '<node resource-id="v:id/row"><node content-desc="no package here"/></node></hierarchy>')
        self.assertEqual(pool.chart_packages(xml, "v:id/row", "content-desc", r"id=([\w.]+)"), ["com.example.one"])
        self.assertEqual(pool.details_bucket('<hierarchy><node text="4.5"/><node text="10M+"/></hierarchy>'), "10M+")

    def test_taps_refuse_install_price_and_tiles(self):
        play = 'package="com.android.vending"'
        xml = ('<hierarchy><node package="org.other" content-desc="Top charts" bounds="[0,200][100,250]"/>'
               f'<node {play} resource-id="v:id/tab" content-desc="Top charts" bounds="[0,0][100,50]"/>'
               f'<node {play} resource-id="v:id/buy" text="Install" bounds="[0,60][100,90]"/>'
               f'<node {play} resource-id="v:id/price" text="₺29,99" bounds="[0,60][100,90]"/>'
               f'<node {play} resource-id="v:id/row" content-desc="Game" bounds="[0,100][100,150]"/></hierarchy>')
        self.assertEqual(pool.tap_target(xml, {"desc": "Top charts"}, "v:id/row"), (50, 25))
        self.assertIsNone(pool.tap_target(xml.replace(f'{play} resource-id="v:id/tab"', 'package="org.other"'),
                                          {"desc": "Top charts"}, "v:id/row"))
        for target in ({"id": "v:id/buy"}, {"id": "v:id/price"}, {"id": "v:id/row"}):
            with self.assertRaises(device.Refused):
                pool.tap_target(xml, target, "v:id/row")
        self.assertIsNone(pool.tap_target(xml, {"id": "v:id/none"}, "v:id/row"))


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
