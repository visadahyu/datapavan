# SPDX-License-Identifier: Apache-2.0
"""Tests of the runner's offline parts: the arms, the raw folder's rule, the record's host and DNS figures, the undo
time, and the aggregate of a synthetic session with its held-out rule (PREREG-2b 7a) and kept folder (FORMAT.md 3)."""
import argparse
import contextlib
import io
import json
import os
import shutil
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import bursttrace  # noqa: E402
import device  # noqa: E402
import lab  # noqa: E402

PKG = "org.example.app"
UID = 10100
WALL = 1_764_300_000_000


def segment(flow, name, start, up, down, uid=UID, **extra):
    s = {"kind": "segment", "flow": flow, "uid": uid, "start": start, "end": start + 500, "up": up, "down": down,
         "wireUp": up, "wireDown": down, "protocol": 6, "outcome": 0, "namedBy": 1 if name else 4, "ech": 0, "dns": 0,
         "continues": False, "cameIn": False, "address": "203.0.113.7", "port": 443, "asn": 64500, "network": 0,
         "name": name, "resolver": "", "dnsName": "", "state": 1, "via": 0, "tunnel": 0, "proxy": None,
         "blockedSdk": "", "blocked": False}
    s.update(extra)
    return s


class Arms(unittest.TestCase):
    def test_parse(self):
        self.assertEqual(lab.parse_arm("off"), ("off", []))
        self.assertEqual(lab.parse_arm("forced:a.com,b.com"), ("forced", ["a.com", "b.com"]))
        for bad in ("forced", "on:a.com", "maybe"):
            with self.assertRaises(SystemExit):
                lab.parse_arm(bad)
        self.assertEqual(lab.arm_label("entries:a.com"), "entries")

    def test_signature_ignores_the_pause_clock(self):
        a = lab.arm_signature(["blocking on paused-ms 0 table 95 82 12 1 covered 40", "blocking-forced x.com",
                               "blocked 10100 x.com 3 1"])
        b = lab.arm_signature(["blocking on paused-ms 500 table 95 82 12 1 covered 41", "blocking-forced x.com"])
        self.assertEqual(a, b)
        self.assertNotEqual(a, lab.arm_signature(["blocking on paused-ms 0 table 95 82 12 1 covered 40"]))


class RawFolder(unittest.TestCase):
    def test_refused_inside_a_repository_unless_ignored(self):
        with self.assertRaises(device.Refused):
            lab.checked_raw(os.path.join(lab.ROOT, "scripts", "real-apps", "raw-not-ignored"))
        self.assertFalse(os.path.exists(os.path.join(lab.ROOT, "scripts", "real-apps", "raw-not-ignored")))
        ignored = os.path.join(lab.ROOT, "build", "real-apps-test-raw")
        try:
            self.assertEqual(lab.checked_raw(ignored), ignored)
        finally:
            shutil.rmtree(ignored, ignore_errors=True)


class Figures(unittest.TestCase):
    def test_hosts_dns_and_undo(self):
        segments = [segment(1, "t.tracker.com", WALL + 1000, 10, 0, blocked=True, outcome=4, blockedSdk="com.t:sdk"),
                    segment(2, "t.tracker.com", WALL + 9000, 300, 900),
                    segment(3, "cdn.example.com", WALL + 2000, 50, 5000, ech=1, dns=2),
                    segment(4, "dns.resolver.net", WALL + 2000, 1, 1, uid=10050, namedBy=0),
                    segment(5, "dns.resolver.net", WALL + 2100, 1, 1),
                    segment(6, "", WALL + 3000, 5, 5),
                    {"kind": "lookups", "uid": UID, "start": WALL, "end": WALL + 1, "count": 4}]
        hosts = {h["host"]: h for h in lab.hosts_of(segments, UID, lab.SUFFIXES())}
        self.assertEqual(hosts["t.tracker.com"]["flows"], 2)
        self.assertEqual(hosts["t.tracker.com"]["blocked_sdk"], ["com.t:sdk"])
        self.assertEqual(hosts["cdn.example.com"]["domain"], "example.com")
        self.assertIn("203.0.113.0/24", hosts)
        bounds = lab.dns_bounds(segments, UID)
        self.assertEqual(bounds["hello_named_flows"], 4)
        self.assertEqual(bounds["ech_offered_flows"], 1)
        self.assertEqual(bounds["own_dns_lower_flows"], 1)
        self.assertEqual(bounds["named_not_looked_up_flows"], 3)  # dns.resolver.net was answered through the resolver
        self.assertEqual(lab.undo_ms(segments, UID, [(WALL + 5000, "allow")]), 4000)
        self.assertIsNone(lab.undo_ms(segments, UID, []))


def synthetic_session(raw, name):
    folder = os.path.join(raw, name)
    os.makedirs(folder)
    events = []
    for i in range(30):
        t = 5000 + i * 1000
        events += [(t + k, 1, UID, True, False, 300) for k in range(0, 21, 5)]
        events += [(t + 30 + k, 2, UID, False, False, 300) for k in range(0, 21, 5)]
    with open(os.path.join(folder, "trace-00000.bin"), "wb") as f:
        f.write(bursttrace.encode(events, wall_start=WALL, boot_start=777, still_on=True))
    with open(os.path.join(folder, "log-00000.jsonl"), "w") as f:
        for s in (segment(1, "in.a-example.com", WALL + 4000, 0, 45000), segment(2, "out.b-example.net", WALL + 4000, 45000, 0)):
            f.write(json.dumps(s) + "\n")
    meta = {"type": "background", "arm": "off", "package": PKG, "apps": [PKG], "check_run": False,
            "version_codes": {PKG: 42}, "build": "0" * 40, "state": {"private_dns": "plain", "dns_way": "way doh"},
            "uids": {str(UID): PKG, "10050": "com.google.android.gms", "10200": lab.APP}, "drains":
            [{"t": 40_000, "n": 1, "events": len(events), "dropped": 0, "on": True, "status": "lab-trace on"}],
            "end_rel": 40_000, "notes": [], "trips": [], "datapavan_uid": 10200, "first_screen": {"verdict": "first screen unknown"}}
    with open(os.path.join(folder, "meta.json"), "w") as f:
        json.dump(meta, f)
    for name_, text in (("screen.tsv", "0\toff\n20000\toff\n"), ("power-start.txt", "  level: 90\n  Charge counter: 3000000\n"),
                        ("power-end.txt", "  level: 89\n  Charge counter: 2990000\n"), ("marks-rel.tsv", "1000\tfeed does not load\n"),
                        ("batterystats.txt", "    Capacity: 3100, Computed drain: 2.0, actual drain: 1-3\n")):
        with open(os.path.join(folder, name_), "w") as f:
            f.write(text)


class Aggregate(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.raw, self.record = os.path.join(self.dir, "raw"), os.path.join(self.dir, "record")

    def tearDown(self):
        shutil.rmtree(self.dir)

    def run_with(self, split_text):
        name = "2026-11-28-background-off-org.example.app-1"
        synthetic_session(self.raw, name)
        path = None
        if split_text is not None:
            path = os.path.join(self.dir, "split.tsv")
            with open(path, "w") as f:
                f.write(split_text)
        args = argparse.Namespace(raw=self.raw, record=self.record, split=path)
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(lab.aggregate(args, name), 0)
        with open(os.path.join(self.record, PKG, "42", "2026-11-28-background-off-1.json")) as f:
            record = json.load(f)
        return name, record

    def test_calibrating_app_has_its_features_in_the_record(self):
        name, record = self.run_with(f"{PKG}\tcalls\tcalibrate\n")
        coupling = record["features"]["coupling"]
        cell = [c for c in coupling if (c["window_min"], c["gap_ms"], c["min_bytes"]) == (5, 20, 1024)][0]
        self.assertEqual(cell["either_one"]["max_count"], 30)
        self.assertEqual(cell["either_one"]["max_fraction_20"], "1")
        self.assertEqual(cell["start_one"]["max_count"], 30)
        self.assertEqual(record["marks"], [{"seconds": 1, "text": "feed does not load"}])
        self.assertEqual(record["battery"]["charge_counter_used"], 10000)
        keep = os.path.join(self.raw, "keep", name)
        self.assertEqual(sorted(os.listdir(keep)), ["features.tsv", "flows.tsv", "screen.tsv", "trace-00000.bin"])
        with open(os.path.join(keep, "trace-00000.bin"), "rb") as f:
            head = bursttrace.header(f.read())
        self.assertEqual((head["wall_start"], head["boot_start"]), (0, 0))
        self.assertFalse(os.path.exists(os.path.join(self.raw, name)))
        text = json.dumps(record)
        self.assertNotIn(str(WALL), text)  # no time finer than the date and type

    def test_held_out_or_no_split_keeps_features_out_of_the_record(self):
        for split_text in (f"{PKG}\tcalls\tholdout\n", None, "other.app\tcalls\tcalibrate\n"):
            name, record = self.run_with(split_text)
            self.assertNotIn("features", record)
            self.assertTrue(os.path.exists(os.path.join(self.raw, "keep", name, "features.tsv")))
            shutil.rmtree(self.raw)
            shutil.rmtree(self.record)


if __name__ == "__main__":
    unittest.main()
