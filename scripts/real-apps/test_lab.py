# SPDX-License-Identifier: Apache-2.0
"""Tests of the runner: the arms, the raw folder's rule, the record's host and DNS figures, the undo time, the
aggregate of a synthetic session with its held-out rule (PREREG-2b 7a) and kept folder (FORMAT.md 3); and `session`
itself on a fake phone that answers as a lab build does (the review's R2 and R4 to R10): the refusals, the call-checked
inputs and their order, the clean arm, the drains' cadence, lost drains and exports, and the tripwire's actions."""
import argparse
import contextlib
import hashlib
import io
import json
import os
import re
import shutil
import sys
import tempfile
import unittest
import zipfile
from unittest import mock

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import bursttrace  # noqa: E402
import device  # noqa: E402
import features  # noqa: E402
import lab  # noqa: E402
import lane2  # noqa: E402

PKG = "org.example.app"
UID = 10100
GMS_UID = 10050
WALL = 1_764_300_000_000
FAKE_ASN = b"the lab APK's asn.bin, for the tests"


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
        self.assertEqual(lab.expected_signature("forced", ["x.com"], PKG), a)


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
        # A refused or unreachable flow on the row is no "works again" (the review's minor 20).
        refused = [segments[0], segment(2, "t.tracker.com", WALL + 9000, 0, 0, outcome=1),
                   segment(7, "t.tracker.com", WALL + 12_000, 300, 900)]
        self.assertEqual(lab.undo_ms(refused, UID, [(WALL + 5000, "allow")]), 7000)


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
            [{"t": 40_000, "file": "trace-00000.bin", "events": len(events), "dropped": 0, "on": True, "lost": False,
              "status_epoch": 0}],
            "end_rel": 40_000, "notes": [], "trips": [], "datapavan_uid": 10200, "first_screen": {"verdict": "first screen unknown"},
            "python": "3.14.10", "lossy": []}
    with open(os.path.join(folder, "meta.json"), "w") as f:
        json.dump(meta, f)
    for name_, text in (("screen.tsv", "0\toff\n20000\toff\n"), ("power-start.txt", "  level: 90\n  Charge counter: 3000000\n"),
                        ("power-end.txt", "  level: 89\n  Charge counter: 2990000\n"), ("marks-rel.tsv", "1000\tfeed does not load\n"),
                        ("batterystats.txt", "    Capacity: 3100, Computed drain: 2.0, actual drain: 1-3\n")):
        with open(os.path.join(folder, name_), "w") as f:
            f.write(text)


def write_split(path, text):
    with open(path, "w") as f:
        f.write(text)
    with open(path + ".sha256", "w") as f:
        f.write(f"{hashlib.sha256(text.encode()).hexdigest()}  {os.path.basename(path)}\n")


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
            write_split(path, split_text)
        args = argparse.Namespace(raw=self.raw, record=self.record, split=[path] if path else None)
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
        self.assertEqual(record["python"], "3.14.10")
        keep = os.path.join(self.raw, "keep", name)
        self.assertEqual(sorted(os.listdir(keep)), ["drains.tsv", "features.tsv", "flows.tsv", "others.json",
                                                    "screen.tsv", "session.tsv", "trace-00000.bin"])
        with open(os.path.join(keep, "trace-00000.bin"), "rb") as f:
            head = bursttrace.header(f.read())
        self.assertEqual((head["wall_start"], head["boot_start"]), (0, 0))
        self.assertFalse(os.path.exists(os.path.join(self.raw, name)))
        text = json.dumps(record)
        self.assertNotIn(str(WALL), text)  # no time finer than the date and type
        # The kept folder rebuilds the windows (the review's R10): the span, the windows per length, the drains.
        with open(os.path.join(keep, "session.tsv")) as f:
            kept = dict(line.rstrip("\n").split("\t") for line in f)
        self.assertEqual((kept["span_end_ms"], kept["windows_5"], kept["windows_60"], kept["step_ms"]),
                         ("40000", "1", "1", "10000"))
        self.assertEqual((kept["psl_sha256"], kept["python"]), (features.PSL_SHA256, "3.14.10"))
        with open(os.path.join(keep, "drains.tsv")) as f:
            self.assertEqual(f.read().splitlines()[1].split("\t")[:6], ["40000", "trace-00000.bin", "300", "0", "1", "0"])
        for kept_file in os.listdir(keep):
            with open(os.path.join(keep, kept_file), "rb") as f:
                self.assertNotIn(str(WALL).encode(), f.read(), kept_file)

    def test_held_out_or_no_split_keeps_features_out_of_the_record(self):
        for split_text in (f"{PKG}\tcalls\tholdout\n", None, "other.app\tcalls\tcalibrate\n"):
            name, record = self.run_with(split_text)
            self.assertNotIn("features", record)
            self.assertTrue(os.path.exists(os.path.join(self.raw, "keep", name, "features.tsv")))
            shutil.rmtree(self.raw)
            shutil.rmtree(self.record)


# The fake phone.

class Clock:
    """The patched time.monotonic and time.sleep: a sleep moves the clock, so that a session's minutes take none."""

    def __init__(self):
        self.now = 1000.0

    def monotonic(self):
        return self.now

    def sleep(self, seconds):
        self.now += max(0.0, seconds)


class FakePhone:
    """A phone with the lab build, answering the commands lab.py sends as FORMAT.md 2 says the app does, and logging
    each in `log` as (kind, text): `dump`, `shell`, `adb` or `input`. `events` are trace records (relative ms, flow,
    UID, down, held, bytes) the drains give once their time has come; `segments` the log's records, by wall time.
    `drain_plan` maps a drain's count (1 for the first) to `silent` (its dump is cut: no line, the file written all
    the same) or `failed` (`lab-trace drain-failed`, no file)."""

    def __init__(self, clock, emulator=True, events=(), segments=(), drain_plan=None):
        self.clock, self.emulator = clock, emulator
        self.serial = "emulator-5554" if emulator else "R0000LAB"
        self.env = dict(os.environ)
        self.events, self.segments, self.drain_plan = list(events), list(segments), drain_plan or {}
        self.retention = 30
        self.log = []
        self.up0, self.wall0, self.clock0 = 7_000_000, WALL, clock.now
        self.installed = {PKG: 42, lab.APP: 1, "com.google.android.gms": 300}
        self.uid_of = {PKG: UID, lab.APP: 10200, "com.google.android.gms": GMS_UID}
        self.granted = {PKG: {"android.permission.READ_CONTACTS", "android.permission.INTERNET"}}
        self.on, self.paused, self.forced, self.allowed, self.entries = False, 0, set(), {}, set()
        self.trace_on, self.boot_start, self.wall_start, self.emitted, self.drains = False, None, None, 0, 0
        self.unplugged, self.status_epoch = False, 0
        self.numbers = {"trace": 0, "log": 0, "blocking": 0}
        self.jobs = {"trace": {}, "log": {}, "blocking": {}}
        self.files = {}

    # Clocks.
    def uptime_ms(self):
        return self.up0 + int((self.clock.now - self.clock0) * 1000)

    def wall_ms(self):
        return self.wall0 + int((self.clock.now - self.clock0) * 1000)

    # What lab.py calls.
    def packages(self):
        return set(self.installed)

    def uids(self):
        return {self.uid_of[p]: p for p in self.installed if p in self.uid_of}

    def version_code(self, package):
        return self.installed.get(package)

    def launcher(self, package):
        return f"{package}/.Main"

    def ui_dump(self):
        return b'<hierarchy><node package="org.example.app" class="android.view.View" resource-id=""/></hierarchy>'

    def key(self, name):
        return self.input(f"input keyevent {name}", what=f"key {name}")

    def input(self, command, wait=True, what="input"):
        self.log.append(("input", command))
        words = command.split()
        if words[:2] == ["pm", "revoke"]:
            self.granted.get(words[2], set()).discard(words[3])
        elif words[:2] == ["pm", "uninstall"]:
            self.installed.pop(words[2], None)
        return ""

    def adb(self, *args, check=True, binary=False, timeout=600):
        self.log.append(("adb", " ".join(args)))
        if args[0] == "pull":
            with zipfile.ZipFile(args[2], "w") as z:
                z.writestr("assets/asn.bin", FAKE_ASN)
            return b"" if binary else ""
        m = re.fullmatch(rf"run-as {re.escape(lab.APP)} cat no_backup/lab/(\S+)", args[1]) if args[0] == "exec-out" else None
        if m:
            return self.files.get(m.group(1), b"")
        return b"" if binary else ""

    def shell(self, command, check=True, timeout=600):
        self.log.append(("shell", command))
        if command == "dumpsys battery":
            return ("Current Battery Service state:\n" + ("  (UPDATES STOPPED -- use 'reset' to restart)\n" if self.unplugged else "")
                    + f"  AC powered: false\n  USB powered: {'false' if self.unplugged else 'true'}\n  level: 80\n"
                    "  Charge counter: 3000000\n")
        if command == "dumpsys battery unplug":
            self.unplugged = True
        if command == "dumpsys battery reset":
            self.unplugged = False
        if command.startswith("dumpsys package "):
            pkg = command.split()[2]
            granted = "".join(f"        {p}: granted=true, flags=[ ]\n" for p in sorted(self.granted.get(pkg, ())))
            return (f"  versionCode={self.installed.get(pkg, 0)} minSdk=24\n    User 0: installed=true stopped=false\n"
                    f"      runtime permissions:\n{granted}")
        if command == f"pm path {lab.APP}":
            return "package:/data/app/~~x/org.visadahyu.datapavan.advanced-1/base.apk\n"
        if command == "dumpsys connectivity":
            return f"  NetworkAgentInfo{{ ni{{VPN CONNECTED}} Transports: VPN OwnerUid: {self.uid_of[lab.APP]} }}\n"
        if command == "settings get secure always_on_vpn_app":
            return "null\n"
        if command == "dumpsys power":
            return "Display Power: state=ON\n"
        if command == "dumpsys deviceidle":
            return "  mState=ACTIVE mLightState=ACTIVE\n  mCharging=true\n"
        if command.startswith("am get-standby-bucket"):
            return "10\n"
        if command == "cat /proc/uptime; date +%s.%N":
            wall = self.wall_ms()
            return f"{self.uptime_ms() / 1000:.2f} 1.00\n{wall // 1000}.{wall % 1000:03d}000000\n"
        if command == "date +%Y%m%d%H%M":
            return "202611281200\n"
        if command == f"run-as {lab.APP} ls no_backup/lab":
            return "".join(f"{n}\n" for n in sorted(self.files))
        if command == f"run-as {lab.APP} rm -rf no_backup/lab":
            self.files.clear()
        m = re.fullmatch(rf"run-as {re.escape(lab.APP)} rm no_backup/lab/(\S+)", command)
        if m:
            self.files.pop(m.group(1), None)
        return ""

    # The dump (FORMAT.md 2).
    def blocking_lines(self):
        lines = [f"blocking-forced {h}" for h in sorted(self.forced)]
        lines.append(f"blocking {'on' if self.on else 'off'} paused-ms {self.paused} table 95 82 12 1 covered 40")
        lines += [f"blocking-allowed {p} {u}" for p, u in sorted(self.allowed.items())]
        lines += [f"blocking-allowed-entry {p} {h}" for p, h in sorted(self.entries)]
        return lines

    def job(self, kind, lines):
        self.numbers[kind] += 1
        self.jobs[kind][self.numbers[kind]] = lines
        return self.numbers[kind]

    def dump(self, *words, timeout=120):
        self.log.append(("dump", " ".join(words)))
        lab_lines, blocking_extra = self.lab_command(list(words))
        base = ["running true", "private-dns off", "dns-way doh x",
                f"log retention {self.retention} days 0 records 0 key-rows 0 key true lock open failures 0 skipped 0"]
        if words[:1] == ("find-tool",):
            base.append("tool none")
        state = ["lab-state trace on", "lab-state exempt yes", "lab-state left-out -", "lab-state epoch 0"] \
            if words[:1] == ("lab-state",) else []
        bl = self.blocking_lines()
        return base + state + lab_lines + bl[:len(self.forced)] + blocking_extra + bl[len(self.forced):] + \
            ["activity-late none"]

    def lab_command(self, w):
        if w[:2] == ["lab-trace", "status"]:
            return [f"lab-trace {'on' if self.trace_on else 'off'} 0 262144 {self.status_epoch}"], []
        if w[:2] == ["lab-trace", "start"]:
            self.trace_on, self.boot_start, self.wall_start = True, self.uptime_ms(), self.wall_ms()
            return ["lab-trace started 262144"], []
        if w[:2] == ["lab-trace", "stop"]:
            self.trace_on = False
            return ["lab-trace stopped"], []
        if w[:2] == ["lab-trace", "drain"]:
            self.drains += 1
            now = self.uptime_ms() - self.boot_start
            due = [e for e in self.events[self.emitted:] if e[0] <= now]
            self.emitted += len(due)
            plan = self.drain_plan.get(self.drains)
            if plan == "failed":
                return ["lab-trace drain-failed"], []
            self.numbers["trace"] += 1
            n = self.numbers["trace"]
            self.files[f"trace-{n}.bin"] = bursttrace.encode(due, wall_start=self.wall_start, boot_start=self.boot_start,
                                                             still_on=self.trace_on)
            self.jobs["trace"][n] = [f"lab-trace drained {n} {len(due)} 0"]
            return ([] if plan == "silent" else [f"lab-trace drain-started {n} {len(due)} 0"]), []
        if w[:2] == ["lab-trace", "poll"]:
            n = int(w[2])
            return self.jobs["trace"].get(n, [f"lab-trace drain-lost {n}"]), []
        if w[:1] == ["log-json"]:
            frm, to = int(w[1]), int(w[2])
            mine = [s for s in self.segments if s["start"] <= to and s["end"] >= frm]
            n = self.job("log", None)
            self.files[f"log-{n}.jsonl"] = "".join(json.dumps(s) + "\n" for s in mine).encode()
            self.jobs["log"][n] = [f"log-json {n} {len(mine)}"]
            return [f"log-json-started {n}"], []
        if w[:1] == ["log-json-poll"]:
            n = int(w[1])
            return self.jobs["log"].get(n, [f"log-json-lost {n}"]), []
        if w[:1] == ["blocking-poll"]:
            n = int(w[1])
            lines = self.jobs["blocking"].get(n)
            return [], (lines + [f"blocking-done {n}"] if lines is not None else [f"blocking-lost {n}"])
        lines = None
        if w[:1] == ["blocking-switch"]:
            self.on, lines = w[1] == "on", []
        elif w[:1] == ["blocking-force-clear"]:
            self.forced, lines = set(), ["blocking-forced-cleared"]
        elif w[:1] == ["blocking-force"]:
            self.forced |= set(w[1:])
            lines = []
        elif w[:1] == ["blocking-allow-app"]:
            self.allowed[w[1]] = self.wall_ms() + 3_600_000
            lines = []
        elif w[:1] == ["blocking-block-app"]:
            self.allowed.pop(w[1], None)
            lines = []
        elif w[:1] == ["blocking-allow-entries"]:
            self.entries |= {(w[1], h) for h in w[2:]}
            lines = []
        elif w[:1] == ["blocking-block-entries"]:
            self.entries -= {(w[1], h) for h in w[2:]}
            lines = []
        if lines is not None:
            return [], [f"blocking-started {self.job('blocking', lines)}"]
        return [], []

    def sent(self, kind="input"):
        return [text for k, text in self.log if k == kind]


def relays(count, start_ms, a=1, b=2, uid=UID):
    """A relay's traffic: every second an arriving burst on flow a, and 30 ms later a leaving one on flow b."""
    events = []
    for i in range(count):
        t = start_ms + i * 1000
        events += [(t + k, a, uid, True, False, 300) for k in range(0, 21, 5)]
        events += [(t + 30 + k, b, uid, False, False, 300) for k in range(0, 21, 5)]
    return events


def relay_segments(a=1, b=2, uid=UID):
    return [segment(a, "in.a-example.com", WALL + 1000, 0, 90_000, uid=uid, end=WALL + 200_000),
            segment(b, "out.b-example.net", WALL + 1000, 90_000, 0, uid=uid, end=WALL + 200_000)]


class Session(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.raw, self.record = os.path.join(self.dir, "raw"), os.path.join(self.dir, "record")
        self.queue = os.path.join(self.dir, "lane-2", "queue", "real-apps.tsv")
        os.makedirs(self.raw)
        self.clock = Clock()
        self.patches = [mock.patch.object(lab.time, "monotonic", self.clock.monotonic),
                        mock.patch.object(lab.time, "sleep", self.clock.sleep),
                        mock.patch.object(features, "ASN_SHA256", hashlib.sha256(FAKE_ASN).hexdigest())]
        for p in self.patches:
            p.start()

    def tearDown(self):
        for p in reversed(self.patches):
            p.stop()
        shutil.rmtree(self.dir)

    def scan(self, package=PKG, code=42):
        folder = os.path.join(self.raw, "scans", f"2026-11-28-{package}-{code}")
        os.makedirs(folder, exist_ok=True)
        with open(os.path.join(folder, "scan.json"), "w") as f:
            json.dump({"package": package, "version_code": code}, f)

    def args(self, kind, package=PKG, **extra):
        values = dict(type=kind, package=package, arm="off", fresh=False, firebase=False, minutes=None, apps=None,
                      exempt=[], location=False, private_dns=None, backup_off_checked=True, battery_only=False,
                      check_run=False, no_aggregate=False, raw=self.raw, record=self.record, lane2_queue=self.queue,
                      split=None)
        values.update(extra)
        return argparse.Namespace(**values)

    def run_session(self, phone, args):
        out = io.StringIO()
        with mock.patch.object(device, "Phone", lambda: phone), contextlib.redirect_stdout(out):
            code = lab.session(args)
        return code, out.getvalue()

    def record_of(self, kind, package=PKG, code=42):
        paths = [p for p in os.listdir(os.path.join(self.record, package, str(code))) if f"-{kind}-" in p]
        with open(os.path.join(self.record, package, str(code), paths[0])) as f:
            return json.load(f)

    def keep(self):
        (name,) = os.listdir(os.path.join(self.raw, "keep"))
        return os.path.join(self.raw, "keep", name)

    def test_no_scan_of_the_installed_version_no_launch(self):
        phone = FakePhone(self.clock)
        self.scan(code=41)  # an older version's scan
        with self.assertRaises(device.Refused) as caught:
            self.run_session(phone, self.args("launch"))
        self.assertIn("no scan", str(caught.exception))
        self.assertFalse([c for c in phone.sent() if c.startswith("am start")])

    def test_a_queued_package_is_never_installed_scanned_or_launched(self):
        self.scan()
        lane2.queue_line(self.queue, "2026-11-28", PKG, 42, "tripwire-coupling")
        phone = FakePhone(self.clock)
        with self.assertRaises(device.Refused):
            self.run_session(phone, self.args("launch"))
        with self.assertRaises(device.Refused):
            lab.scan(phone, PKG, self.raw, self.queue)
        with self.assertRaises(device.Refused):
            lab.install(phone, PKG, self.queue)
        self.assertEqual(phone.sent(), [])

    def test_a_launch_session(self):
        self.scan()
        phone = FakePhone(self.clock, events=relays(10, 5000), segments=relay_segments())
        # Left by an earlier session: a forced row, an app's hour and a row allowed in an app.
        phone.forced, phone.allowed, phone.entries = {"x.tracker.com"}, {"com.other": WALL}, {("com.other", "y.com")}
        code, out = self.run_session(phone, self.args("launch"))
        self.assertEqual(code, 0, out)
        sent = phone.sent()
        # R4: the denied permission revoked through the call check before the launch; force-stop through it too.
        self.assertEqual(sent[:3], ["pm revoke org.example.app android.permission.READ_CONTACTS",
                                    "am force-stop org.example.app", "am start -W -n org.example.app/.Main"])
        self.assertIn("input keyevent KEYCODE_HOME", sent)
        # R5: the arm started clean, and exactly off.
        dumps = phone.sent("dump")
        for command in ("blocking-switch off", "blocking-force-clear", "blocking-block-app com.other",
                        "blocking-block-entries com.other y.com"):
            self.assertIn(command, dumps)
        self.assertEqual((phone.forced, phone.allowed, phone.entries), (set(), {}, set()))
        # R9: every lab job started and then polled; the lab's folder empty at the end.
        self.assertTrue(any(d.startswith("lab-trace poll ") for d in dumps))
        self.assertTrue(any(d.startswith("log-json-poll ") for d in dumps))
        self.assertEqual(phone.files, {})
        record = self.record_of("launch")
        self.assertEqual(record["permissions_after"], [])
        self.assertEqual(record["trace"]["lost"], 0)
        self.assertGreater(record["tripwire"]["runs"], 0)
        keep = self.keep()
        for name in ("drains.tsv", "session.tsv", "features.tsv", "flows.tsv", "others.json"):
            self.assertTrue(os.path.exists(os.path.join(keep, name)), name)
        with open(os.path.join(keep, "drains.tsv")) as f:
            rows = [line.rstrip("\n").split("\t") for line in f][1:]
        self.assertTrue(rows and all(r[5] == "0" for r in rows))
        self.assertTrue(all(r[8] == "0" for r in rows))  # no wall-clock step

    def test_a_log_that_keeps_nothing_is_refused_before_any_launch(self):
        self.scan()
        phone = FakePhone(self.clock)
        phone.retention = 0
        with self.assertRaises(device.Refused) as caught:
            self.run_session(phone, self.args("launch", arm="on"))
        self.assertIn("connection log keeps 0 days", str(caught.exception))
        self.assertFalse([c for c in phone.sent() if c.startswith("am start")])

    def test_an_arm_that_does_not_hold_is_refused(self):
        self.scan()
        phone = FakePhone(self.clock)
        phone.paused = 60_000
        with self.assertRaises(device.Refused) as caught:
            self.run_session(phone, self.args("launch", arm="on"))
        self.assertIn("paused", str(caught.exception))
        self.assertFalse([c for c in phone.sent() if c.startswith("am start")])
        self.assertEqual(os.listdir(self.raw), ["scans"])

    def test_a_lost_drain_makes_its_span_lossy(self):
        self.scan()
        # The first drain's dump is cut (its file comes all the same), the second fails (its events are gone).
        phone = FakePhone(self.clock, events=relays(40, 5000), segments=relay_segments(),
                          drain_plan={1: "silent", 2: "failed"})
        code, out = self.run_session(phone, self.args("background", minutes=4, check_run=True))
        self.assertEqual(code, 0, out)
        with open(os.path.join(self.keep(), "drains.tsv")) as f:
            rows = [line.rstrip("\n").split("\t") for line in f][1:]
        self.assertEqual([r[5] for r in rows[:2]], ["1", "1"])
        self.assertNotEqual(rows[0][1], "-")  # the cut drain's file was pulled by the sweep
        self.assertEqual(rows[1][1], "-")
        with open(os.path.join(self.keep(), "session.tsv")) as f:
            kept = dict(line.rstrip("\n").split("\t") for line in f)
        self.assertNotEqual(kept["lossy_ms"], "-")
        with open(os.path.join(self.keep(), "features.tsv")) as f:
            header = f.readline().rstrip("\n").split("\t")
            lossy = [dict(zip(header, line.rstrip("\n").split("\t"))) for line in f]
        early = [r for r in lossy if r["window_min"] == "5" and r["start_ms"] == "0"]
        self.assertTrue(early and all(r["lossy"] == "1" and r["either_one"] == "-" for r in early))
        self.assertEqual(self.record_of("background")["trace"]["lost"], 2)

    def test_an_epoch_without_its_marker_is_taken_from_the_status(self):
        # The engine's note: a marker the ring dropped is in no file; the status says the epoch moved on.
        self.scan()
        phone = FakePhone(self.clock, events=relays(10, 5000), segments=relay_segments())
        phone.status_epoch = 1
        code, out = self.run_session(phone, self.args("launch"))
        self.assertEqual(code, 0, out)
        with open(os.path.join(self.keep(), "drains.tsv")) as f:
            rows = [line.rstrip("\n").split("\t") for line in f][1:]
        self.assertEqual([(r[6], r[7]) for r in rows[:1]], [("1", "1")])
        with open(os.path.join(self.keep(), "session.tsv")) as f:
            self.assertNotEqual(dict(line.rstrip("\n").split("\t") for line in f)["lossy_ms"], "-")
        self.assertIn("an epoch marker was dropped", " ".join(self.record_of("launch")["notes"]))

    def test_passive_drains_run_across_the_launches(self):
        apps = [f"org.example.app{i}" for i in range(7)]
        phone = FakePhone(self.clock)
        for i, p in enumerate(apps):
            phone.installed[p], phone.uid_of[p] = 5, 10300 + i
            self.scan(p, 5)
        listing = os.path.join(self.dir, "apps.txt")
        with open(listing, "w") as f:
            f.write("\n".join(apps) + "\n")
        code, out = self.run_session(phone, self.args("passive", package=None, apps=listing, minutes=8, check_run=True))
        self.assertEqual(code, 0, out)
        order = [(k, t) for k, t in phone.log if (k, t) in (("dump", "lab-trace drain"),) or
                 (k == "input" and t.startswith("am start"))]
        launches = [i for i, (k, _) in enumerate(order) if k == "input"]
        drains = [i for i, (k, _) in enumerate(order) if k == "dump"]
        # R8: seven launches of 60 s each take seven minutes; the 5-minute cadence drains among them.
        self.assertTrue(any(launches[0] < d < launches[-1] for d in drains), order)

    def test_a_trip_by_another_package_uninstalls_nothing(self):
        self.scan()
        events = relays(70, 2000, uid=GMS_UID)
        phone = FakePhone(self.clock, events=events, segments=relay_segments(uid=GMS_UID))
        code, out = self.run_session(phone, self.args("background", minutes=3, check_run=True))
        self.assertEqual(code, 3, out)
        self.assertIn("for the maintainer: com.google.android.gms tripped tripwire-coupling", out)
        self.assertFalse([c for c in phone.sent() if c.startswith("pm uninstall")])
        self.assertIn("com.google.android.gms", phone.installed)
        self.assertFalse(os.path.exists(self.queue))
        self.assertEqual(self.record_of("background")["foreign_trips"],
                         [{"package": "com.google.android.gms", "sdk": "tripwire-coupling"}])

    def test_a_check_run_on_a_phone_still_acts(self):
        self.scan()
        phone = FakePhone(self.clock, emulator=False, events=relays(70, 2000), segments=relay_segments())
        code, out = self.run_session(phone, self.args("background", minutes=3, check_run=True))
        self.assertEqual(code, 3, out)
        self.assertIn("pm uninstall org.example.app", phone.sent())
        self.assertIn("am force-stop org.example.app", phone.sent())
        with open(self.queue) as f:
            self.assertEqual(f.read().split("\t")[1:], [PKG, "42", "tripwire-coupling\n"])

    def test_a_check_run_on_an_emulator_spares_the_projects_own_app(self):
        own = "org.visadahyu.datapavan.labfixture"
        self.scan(own, 1)
        phone = FakePhone(self.clock, events=relays(70, 2000, uid=10400), segments=relay_segments(uid=10400))
        phone.installed[own], phone.uid_of[own] = 1, 10400
        code, out = self.run_session(phone, self.args("background", package=own, minutes=3, check_run=True))
        self.assertEqual(code, 0, out)
        self.assertIn("the action is suppressed", out)
        self.assertFalse([c for c in phone.sent() if c.startswith("pm uninstall")])
        self.assertEqual(self.record_of("background", own, 1)["tripwire"]["suppressed"],
                         [[own, "tripwire-coupling"]])

    def test_battery_only_needs_a_traced_session_without_a_trip(self):
        self.scan()
        phone = FakePhone(self.clock)
        with self.assertRaises(device.Refused):
            self.run_session(phone, self.args("passive", package=None, apps=self.listing([PKG]), battery_only=True,
                                              minutes=1, check_run=True))
        os.makedirs(os.path.join(self.record, PKG, "42"))
        with open(os.path.join(self.record, PKG, "42", "2026-11-27-background-off-1.json"), "w") as f:
            json.dump({"type": "background", "check_run": False, "trace": {"drains": 120}, "tripped": []}, f)
        self.assertTrue(lab.traced_without_trip(self.record, PKG, 42))
        self.assertFalse(lab.traced_without_trip(self.record, PKG, 43))

    def listing(self, apps):
        path = os.path.join(self.dir, "apps.txt")
        with open(path, "w") as f:
            f.write("\n".join(apps) + "\n")
        return path

    def test_an_unreadable_manifest_is_lane_2(self):
        # The review's R12: a manifest aapt2 cannot dump is a gate that did not run.
        fake_aapt2 = os.path.join(self.dir, "aapt2")
        with open(fake_aapt2, "w") as f:
            f.write("#!/bin/sh\necho 'error: failed to parse binary XML' >&2\nexit 1\n")
        os.chmod(fake_aapt2, 0o755)
        phone = FakePhone(self.clock)
        phone.shell = lambda command, check=True, timeout=600: ("package:/data/app/x/base.apk\n"
                                                                 if command.startswith("pm path") else "")
        with mock.patch.object(lane2, "aapt2_path", lambda root=None: fake_aapt2), \
                mock.patch.object(lane2, "dex_classes_path", lambda build=True: "/bin/false"), \
                contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(lab.scan(phone, PKG, self.raw, self.queue), 3)
        with open(self.queue) as f:
            self.assertEqual(f.read().split("\t")[1:], [PKG, "42", "gate-unreadable\n"])
        self.assertIn("pm uninstall org.example.app", phone.sent())
        self.assertEqual(os.listdir(os.path.join(self.raw, "scans")), [])


class Epochs(unittest.TestCase):
    def test_an_epoch_marker_the_ring_dropped_is_taken_from_the_status(self):
        # The engine's note (FORMAT-builder-a.md): the header has no epoch; a dropped marker is in no file.
        one = bursttrace.encode([(5, 1, UID, True, False, 100)], wall_start=WALL, boot_start=1)
        two = bursttrace.encode([(70_000, 1, UID, True, False, 100)], wall_start=WALL, boot_start=1)
        trace = bursttrace.read([one, two], after=[(1, 60_000), (1, 120_000)])
        self.assertEqual([e.epoch for e in trace.events], [0, 1])
        self.assertEqual(trace.epochs, {0: 0, 1: 60_000})
        drains = [{"t": 60_000, "file": "a", "status_epoch": 0}, {"t": 120_000, "file": None, "status_epoch": 2},
                  {"t": 180_000, "file": "b", "status_epoch": 2}]
        with tempfile.TemporaryDirectory() as d:
            for name in ("a", "b"):
                open(os.path.join(d, name), "wb").close()
            files, after = lab.trace_inputs(d, drains)
        self.assertEqual([os.path.basename(p) for p in files], ["a", "b"])
        self.assertEqual(after, [(2, 120_000), (2, 180_000)])


if __name__ == "__main__":
    unittest.main()
