#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The A40 real-apps lab's session runner (T-PLAN Part C with audit-T-plan's changes; PREREG-2b sections 4, 7a and 8).

  lab.py check [PACKAGE ...] [--private-dns MODE] [--phonebook-count]
  lab.py install PACKAGE
  lab.py scan PACKAGE [--uninstall]
  lab.py session TYPE [PACKAGE] --arm ARM [--fresh] [--firebase] [--minutes N] [--apps FILE] [--exempt PACKAGE ...]
                 [--location] [--backup-off-checked] [--battery-only] [--check-run] [--no-aggregate]
  lab.py mark TEXT...
  lab.py allow PACKAGE
  lab.py aggregate SESSION
  lab.py adr0050 [--hours N] [--dialog]

Common options: --raw DIR, --record DIR, --lane2-queue FILE, --split FILE (split.py's output), all defaulting to the
strategy repository's folders (FORMAT.md section 3; DATAPAVAN_STRATEGY names that repository, else it is the sibling
of this checkout's main folder).

Types: first-run (the first launch after install, 60 s), launch (cold start, 60 s), background (launch, 60 s, home,
then at least 2 h under `dumpsys battery unplug`), screen-off (the same with the screen off), hand (the maintainer uses
the app; `lab.py mark` stamps lines; `lab.py mark stop` ends it), passive (no package: every app of --apps launched
once for 60 s, then at least 72 h). Arms: off, on, allowed (the app allowed for its hour at the session's start),
entries:HOST,... (those rows allowed in the app), forced:HOST,... (those rows forced to block).

What the runner never does: tap inside a third-party app (its only input is key events, `am start -W -n` of the
resolved launcher activity and `pm clear` with --fresh, each within a second after the call check); `monkey`; keep a
serial, IMEI, phone number, account name or screen text in any file; time finer than the date and type in the record.
"""
import argparse
import glob
import json
import os
import re
import shlex
import shutil
import signal
import subprocess
import sys
import time
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import bursttrace  # noqa: E402
import device  # noqa: E402
import features  # noqa: E402
import lane2  # noqa: E402
import split  # noqa: E402

ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
APP = device.APP
GMS = "com.google.android.gms"
TYPES = ("first-run", "launch", "background", "screen-off", "hand", "passive")
MINUTES = {"first-run": 1, "launch": 1, "background": 120, "screen-off": 120, "hand": 5, "passive": 4320}
LEAST = {"background": 120, "screen-off": 120, "passive": 4320}
# Permissions no test app may hold (audit 4.2, C-2): contacts, phone, SMS, call log, nearby devices; location unless
# the session measures it.
DENIED = {
    "android.permission.READ_CONTACTS", "android.permission.WRITE_CONTACTS", "android.permission.GET_ACCOUNTS",
    "android.permission.READ_PHONE_STATE", "android.permission.READ_PHONE_NUMBERS", "android.permission.CALL_PHONE",
    "android.permission.ANSWER_PHONE_CALLS", "android.permission.ADD_VOICEMAIL", "android.permission.USE_SIP",
    "android.permission.ACCEPT_HANDOVER", "android.permission.READ_CALL_LOG", "android.permission.WRITE_CALL_LOG",
    "android.permission.PROCESS_OUTGOING_CALLS", "android.permission.SEND_SMS", "android.permission.RECEIVE_SMS",
    "android.permission.READ_SMS", "android.permission.RECEIVE_WAP_PUSH", "android.permission.RECEIVE_MMS",
    "android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT", "android.permission.BLUETOOTH_ADVERTISE",
    "android.permission.NEARBY_WIFI_DEVICES", "android.permission.UWB_RANGING",
}
LOCATION = {"android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_BACKGROUND_LOCATION"}
PHOTOS = "com.google.android.apps.photos"


def say(text):
    print(text, flush=True)


def today():
    return time.strftime("%Y-%m-%d", time.gmtime())


def read_text(path):
    with open(path, encoding="utf-8", errors="replace") as f:
        return f.read()


def read_bytes(path):
    with open(path, "rb") as f:
        return f.read()


def strategy_repository():
    if os.environ.get("DATAPAVAN_STRATEGY"):
        return os.environ["DATAPAVAN_STRATEGY"]
    common = subprocess.run(["git", "-C", ROOT, "rev-parse", "--path-format=absolute", "--git-common-dir"],
                            capture_output=True, text=True).stdout.strip()
    main = os.path.dirname(common) if common else ROOT
    return os.path.join(os.path.dirname(main), "visadahyu-strategy")


def build_commit():
    return subprocess.run(["git", "-C", ROOT, "rev-parse", "HEAD"], capture_output=True, text=True).stdout.strip()


def checked_raw(path):
    """The raw folder, refused inside a git repository unless that repository ignores it (T-PLAN C 9)."""
    path = os.path.abspath(path)
    probe = path
    while not os.path.isdir(probe):
        probe = os.path.dirname(probe)
    top = subprocess.run(["git", "-C", probe, "rev-parse", "--show-toplevel"], capture_output=True, text=True)
    if top.returncode == 0:
        # A file inside it, so that a pattern for folders (raw/) matches before the folder exists.
        ignored = subprocess.run(["git", "-C", top.stdout.strip(), "check-ignore", "-q", os.path.join(path, "session")])
        if ignored.returncode != 0:
            raise device.Refused(f"the raw folder {path} is inside a repository that does not ignore it")
    os.makedirs(path, exist_ok=True)
    return path


def arm_label(arm):
    return arm.split(":", 1)[0]


def parse_arm(arm):
    kind, _, hosts = arm.partition(":")
    if kind not in ("off", "on", "allowed", "entries", "forced") or (kind in ("entries", "forced")) != bool(hosts):
        raise SystemExit(f"unknown arm {arm!r}: off, on, allowed, entries:HOST,... or forced:HOST,...")
    return kind, [h for h in hosts.split(",") if h]


def lines_starting(lines, word):
    return [line for line in lines if line == word or line.startswith(word + " ")]


def arm_signature(lines):
    """What a session's arm is, as the dump's blocking lines say it, for noticing a change under the session (B3)."""
    out = []
    for line in lines:
        if re.match(r"blocking (on|off) ", line):
            out.append(" ".join(line.split()[:2]))
        elif line.startswith(("blocking-allowed ", "blocking-allowed-entry ", "blocking-forced ")):
            out.append(" ".join(line.split()[:3]))
    return sorted(out)


# The check.

def lab_state(lines):
    state = {}
    for line in lines_starting(lines, "lab-state"):
        words = line.split()
        if len(words) >= 3:
            state[words[1]] = words[2:]
    return state


def check(phone, packages=(), private_dns=None, battery_only=False, phonebook=False, location=False):
    """T-PLAN C 3 with audit C-2, C-7 and 4.7: prints each item and fails at the first wrong one. Returns what the
    session records."""
    battery_text = phone.shell("dumpsys battery")
    if device.battery(battery_text)["simulated"]:
        phone.shell("dumpsys battery reset")
        say("reset: a simulated battery state was left by an earlier run (dumpsys battery reset)")
        battery_text = phone.shell("dumpsys battery")
    record = {}
    uids = {pkg: uid for uid, pkg in phone.uids().items()}
    if APP not in uids:
        raise device.Refused(f"{APP} is not installed")
    if not battery_only:
        status = lines_starting(phone.dump("lab-trace", "status"), "lab-trace")
        if not status or status[0] == "lab-trace absent":
            raise device.Refused("the build is not the lab build: lab-trace is absent")
        say(f"ok: the lab build ({status[0]})")
        lines = phone.dump("lab-state")
        state = lab_state(lines)
        if lines_starting(lines, "running") != ["running true"]:
            raise device.Refused("the network part is not running")
        left = set(state.get("left-out", ["-"])) - {"-"}
        if left & set(packages):
            raise device.Refused(f"left out of the tunnel: {' '.join(sorted(left & set(packages)))}")
        say(f"ok: the network part runs; no test app is left out; exempt from battery optimisation: "
            f"{' '.join(state.get('exempt', ['?']))}")
        record["lab_state"] = {k: " ".join(v) for k, v in state.items() if k != "left-out"}
        dns = lines_starting(lines, "private-dns")
        mode = dns[0].split()[1] if dns and len(dns[0].split()) > 1 else "-"
        if (mode == "strict") != (private_dns == "strict"):
            raise device.Refused(f"Private DNS is {mode}; strict Private DNS is an arm of its own (--private-dns strict)")
        record["private_dns"] = mode
        record["dns_way"] = " ".join(lines_starting(lines, "dns-way")[0].split()[:2]) if lines_starting(lines, "dns-way") else "-"
        say(f"ok: Private DNS {mode}; Datapavan's DNS {record['dns_way']}")
        tool = [line for line in phone.dump("find-tool") if line.startswith("tool ")]
        if tool[:1] != ["tool none"]:
            raise device.Refused(f"find-tool says '{tool[0] if tool else 'nothing'}', not 'tool none'")
        owners = device.connectivity_vpn_owners(phone.shell("dumpsys connectivity"))
        if owners != {uids[APP]}:
            raise device.Refused("another VPN is running, or Datapavan's VPN is not up")
        always = phone.shell("settings get secure always_on_vpn_app").strip()
        if always not in ("", "null", APP):
            raise device.Refused("another VPN app is set always-on")
        say("ok: Datapavan's VPN is the only one, no other is always-on, and find-tool says tool none")
    for pkg in packages:
        held = device.granted_runtime(phone.shell(f"dumpsys package {shlex.quote(pkg)}"))
        bad = held & (DENIED | (set() if location else LOCATION))
        if bad:
            raise device.Refused(f"{pkg} holds {' '.join(sorted(bad))}; the session revokes them first")
    if PHOTOS in uids:
        record["photos_installed"] = True
    if phonebook:
        rows = phone.shell("content query --uri content://icc/adn", check=False)
        say(f"the SIM's phonebook holds {sum(1 for line in rows.splitlines() if line.startswith('Row:'))} entries")
    power = device.battery(battery_text)
    record["battery"] = {"level": power["level"], "plugged": power["plugged"]}
    say(f"ok: battery {power['level']} %, {'plugged' if power['plugged'] else 'on battery'}")
    return record


# The install and the scan.

def install(phone, package):
    before = phone.packages()
    r = subprocess.run(["bash", "-c", f". {shlex.quote(device.ADB_UI)}; install_from_play {shlex.quote(package)}"],
                       env=phone.env, stdin=subprocess.DEVNULL, capture_output=True, text=True)
    phone.shell(f"rm -f {device.UI_DUMP}", check=False)
    after = phone.packages()
    others = sorted(after - before - {package})
    for other in others:
        phone.adb("uninstall", other, check=False)
        say(f"uninstalled: {other}, which came with the install")
    if r.returncode != 0 or package not in after:
        raise SystemExit(f"{package} was not installed: {r.stderr.strip()[-200:]}")
    say(f"installed: {package}, not launched")


def scan(phone, package, raw, queue, uninstall=False):
    """T-PLAN C 5 with C2 and C3: the app's APKs pulled, the lane-2 gate, then the scan. Returns 0, or 3 for lane 2."""
    code = phone.version_code(package)
    folder = os.path.join(raw, "scans", f"{today()}-{package}-{code}")
    shutil.rmtree(folder, ignore_errors=True)
    os.makedirs(os.path.join(folder, "apks"))
    try:
        paths = re.findall(r"^package:(\S+)", phone.shell(f"pm path {shlex.quote(package)}"), re.M)
        apks = []
        for i, path in enumerate(paths):
            local = os.path.join(folder, "apks", f"{i}.apk")
            phone.adb("pull", path, local)
            apks.append(local)
        classes, components, libraries = lane2.read_apks(apks, os.path.join(folder, "dex"))
        hits = lane2.match(lane2.signatures("traffic-sharing"), classes, components, libraries)
        if hits:
            shutil.rmtree(folder, ignore_errors=True)
            phone.adb("uninstall", package, check=False)
            for sdk in sorted({h[0] for h in hits}):
                lane2.queue_line(queue, today(), package, code, sdk)
            say(f"lane 2: {package}")
            return 3
        result = {"package": package, "version_code": code, "apks": len(apks)}
        scanner = os.path.join(ROOT, "core", "target", "release", "examples", "scan_trackers")
        if not os.access(scanner, os.X_OK):
            subprocess.run(["cargo", "build", "-q", "--release", "--example", "scan_trackers", "--manifest-path",
                            os.path.join(ROOT, "core", "engine", "Cargo.toml")], check=True)
        dexes = sorted(glob.glob(os.path.join(folder, "dex", "*", "classes*.dex")))
        found = subprocess.run([scanner, os.path.join(ROOT, "data", "exodus", "trackers.tsv"), *dexes], check=True,
                               capture_output=True, text=True).stdout if dexes else ""
        rows = [line.split("\t") for line in found.splitlines() if line]
        result["exodus_embedded"] = sorted(int(r[1]) for r in rows if r[0] == "embedded")
        result["exodus_referenced"] = sorted(int(r[1]) for r in rows if r[0] == "referenced")
        result["sdks"] = sorted({h[0] for h in lane2.match(lane2.signatures(None), classes, components, libraries)})
        sys.path.insert(0, HERE)
        import cross
        result["table_prefixes"] = [p for p in cross.Mapping().table_prefixes() if any(c.startswith(p) for c in classes)]
        result["versions"] = sdk_versions(apks)
        result["phone_scan"] = phone_scan(phone, package)
        shutil.rmtree(os.path.join(folder, "apks"), ignore_errors=True)
        shutil.rmtree(os.path.join(folder, "dex"), ignore_errors=True)
        with open(os.path.join(folder, "scan.json"), "w", encoding="utf-8") as f:
            json.dump(result, f, indent=1, sort_keys=True)
        say(f"scanned: {package} {code}: {len(result['exodus_embedded'])} εxodus trackers embedded, "
            f"{len(result['sdks'])} data/sdks SDKs")
        return 0
    finally:
        for sub in ("apks", "dex"):
            shutil.rmtree(os.path.join(folder, sub), ignore_errors=True)
        if uninstall:
            phone.adb("uninstall", package, check=False)


def sdk_versions(apks):
    """The SDK versions the APKs state in META-INF/<group>_<artifact>.version files (audit 1.8)."""
    out = {}
    for apk in apks:
        with zipfile.ZipFile(apk) as z:
            for name in z.namelist():
                m = re.fullmatch(r"META-INF/(.+)\.version", name)
                if m:
                    out[m.group(1)] = z.read(name).decode(errors="replace").strip()[:40]
    return out


def phone_scan(phone, package):
    """The phone's own scan of the package from tracker-scan.tsv (audit C3: the shipped matcher), by run-as."""
    for app in (APP, "org.visadahyu.datapavan"):
        text = phone.shell(f"run-as {app} cat no_backup/tracker-scan.tsv", check=False)
        for line in text.splitlines():
            v = line.split("\t")
            if len(v) == 5 and v[0] == package:
                ids = lambda s: [int(x) for x in s.split(",") if x.isdigit()]  # noqa: E731
                return {"from": app, "unreadable": v[2] == "1", "embedded": ids(v[3]), "referenced": ids(v[4])}
    return None


# The session.

def power_state(phone, packages):
    """T-PLAN C 6.2 and audit 6.2: each app's standby bucket, Doze's states, Datapavan's exemption; Samsung's sleeping
    lists are not readable over adb here and are recorded unknown."""
    idle = device.deviceidle(phone.shell("dumpsys deviceidle"))
    whitelist = phone.shell("cmd deviceidle whitelist", check=False)
    return {
        "buckets": {p: phone.shell(f"am get-standby-bucket {shlex.quote(p)}", check=False).strip() for p in packages},
        "deep": idle["deep"], "light": idle["light"], "exempt": APP in whitelist, "samsung_sleeping": "unknown",
    }


def set_arm(phone, kind, hosts, package):
    out = phone.dump("blocking-set", "off" if kind == "off" else "on")
    if kind == "entries":
        out = phone.dump("blocking-allow-entries", package, *hosts)
    elif kind == "forced":
        out = phone.dump("blocking-force", *hosts)
        if "blocking-force-failed" in out:
            raise device.Refused("blocking-force: the engine refused the rewritten table")
    refused = [line for line in out if line.startswith("blocking-refused")]
    if refused:
        raise device.Refused(f"the table does not hold: {' '.join(r.split()[1] for r in refused)}")
    return arm_signature(out)


def revoke(phone, package, location):
    held = device.granted_runtime(phone.shell(f"dumpsys package {shlex.quote(package)}"))
    for perm in sorted(held & (DENIED | (set() if location else LOCATION))):
        phone.shell(f"pm revoke {shlex.quote(package)} {perm}", check=False)
        say(f"revoked: {perm}")


class Runner:
    """One session's state on the workstation: the phone, its folder, the drains, the screen samples (kept in phone
    boottime until the trace's header is known), the flows the drains' exports name, and the trips."""

    def __init__(self, phone, args, folder, packages):
        self.phone, self.args, self.folder, self.packages = phone, args, folder, packages
        self.boot_start = None
        self.wall_start = None
        self.drains = []
        self.samples = []
        self.segments = {}
        self.exports = 0
        self.arm = None
        self.notes = []
        self.trips = []
        self.uids = phone.uids()
        self.marks_seen = 0

    def rel(self, boot_ms):
        return boot_ms - self.boot_start if self.boot_start is not None else None

    def sample(self):
        self.samples.append((self.phone.uptime_ms(), device.display(self.phone.shell("dumpsys power"))))

    def drain(self, final=False):
        lines = self.phone.dump("lab-trace", "drain")
        got = [re.match(r"lab-trace drained (\d+) (\d+) (\d+)$", line) for line in lines]
        got = [m for m in got if m]
        if not got:
            self.notes.append("a drain printed no 'lab-trace drained' line")
            return
        n = int(got[0].group(1))
        data = self.phone.adb("exec-out", f"run-as {APP} cat {device.LAB_DIR}/trace-{n}.bin", binary=True)
        head = bursttrace.header(data)
        self.phone.shell(f"run-as {APP} rm {device.LAB_DIR}/trace-{n}.bin", check=False)
        with open(os.path.join(self.folder, f"trace-{len(self.drains):05d}.bin"), "wb") as f:
            f.write(data)
        if self.boot_start is None:
            self.boot_start, self.wall_start = head["boot_start"], head["wall_start"]
        now = self.rel(self.phone.uptime_ms())
        status = lines_starting(self.phone.dump("lab-trace", "status"), "lab-trace")
        signature = arm_signature(self.phone.dump("lab-state"))
        if self.arm is not None and signature != self.arm:
            self.notes.append("the arm changed under the session")
            self.arm = signature
        self.drains.append({"t": now, "n": n, "events": head["events"], "dropped": head["dropped"],
                            "on": bool(head["flags"] & bursttrace.STILL_ON), "status": status[0] if status else "-"})
        if head["dropped"]:
            self.notes.append("the ring dropped events")
        if status and status[0].startswith("lab-trace off") and not final:
            self.notes.append("the trace stopped during the session")
        self.sample()
        if not final:
            self.export(max(0, now - 16 * 60_000), now)
            self.tripwire(now)

    def export(self, start_rel, end_rel):
        """`log-json` for a window of relative ms (FORMAT.md 2): retried when it ran out of time, its locked days kept."""
        frm, to = self.wall_start + start_rel - 2000, self.wall_start + end_rel + 2000
        for _ in range(3):
            lines = self.phone.dump("log-json", str(frm), str(to), timeout=90)
            locked = [line.split()[1] for line in lines_starting(lines, "log-json-locked")]
            if locked:
                self.notes.append(f"days not readable, the phone locked: {' '.join(locked)}")
            done = [re.match(r"log-json (\d+) (\d+)$", line) for line in lines]
            waiting = [re.match(r"log-json-waiting (\d+)$", line) for line in lines]
            m = next((x for x in done if x), None) or next((x for x in waiting if x), None)
            if m is None:
                self.notes.append("log-json printed no result line")
                return
            n = m.group(1)
            text = self.phone.adb("exec-out", f"run-as {APP} cat {device.LAB_DIR}/log-{n}.jsonl", binary=True)
            self.phone.shell(f"run-as {APP} rm {device.LAB_DIR}/log-{n}.jsonl", check=False)
            if next((x for x in done if x), None) is None:
                time.sleep(10)
                continue
            path = os.path.join(self.folder, f"log-{self.exports:05d}.jsonl")
            self.exports += 1
            with open(path, "wb") as f:
                f.write(text)
            for line in text.decode(errors="replace").splitlines():
                if line.strip():
                    self.segments.setdefault(line, json.loads(line))
            return
        self.notes.append("log-json kept waiting; the export is incomplete")

    def session_now(self, now):
        trace = bursttrace.read(read_bytes(p) for p in sorted(glob.glob(os.path.join(self.folder, "trace-*.bin"))))
        trace.events = [e for e in trace.events if e.t >= now - 16 * 60_000]
        flows = features.flows_from_segments(self.segments.values(), trace, self.uids, SUFFIXES())
        screen = [(self.rel(t), s) for t, s in self.samples]
        return features.Session.build(trace, flows, screen, self.drains, now)

    def tripwire(self, now):
        """PREREG-2b section 8 at this drain."""
        if self.args.check_run and not self.args.trip_on_check:
            return
        session = self.session_now(now)
        for package, sdk in features.tripwire(session, now, self.args.type, set(self.args.exempt)):
            if package in {p for p, _ in self.trips}:
                continue
            self.trips.append((package, sdk))
            code = self.phone.version_code(package)
            self.phone.shell(f"am force-stop {shlex.quote(package)}", check=False)
            self.phone.adb("uninstall", package, check=False)
            for folder in glob.glob(os.path.join(self.args.raw, "scans", f"*-{package}-*")):
                shutil.rmtree(folder, ignore_errors=True)
            lane2.queue_line(self.args.lane2_queue, today(), package, code, sdk)
            say(f"lane 2: {package} ({sdk}); force-stopped and uninstalled")

    def wait(self, minutes, interval, stop_on_mark=False):
        """Waits for the session's minutes: a screen sample every 10 s and at every mark, a drain every `interval` s.
        A hand session ends at the mark `stop`; a non-passive session ends at a trip."""
        end = time.monotonic() + minutes * 60
        last_drain = time.monotonic()
        while time.monotonic() < end:
            time.sleep(10)
            self.sample()
            marks = read_marks(self.folder)
            if len(marks) > self.marks_seen:
                self.marks_seen = len(marks)
                if stop_on_mark and any(m[1] == "stop" for m in marks):
                    return
            if time.monotonic() - last_drain >= interval:
                last_drain = time.monotonic()
                self.drain()
                if self.trips and self.args.type != "passive":
                    return
            self.midnight()

    def midnight(self):
        """Audit B2: before local midnight, the day's window is exported while its key is open."""
        clock = self.phone.shell("date +%H%M", check=False).strip()
        if clock.isdigit() and int(clock) >= 2355 and "midnight" not in self.notes and self.boot_start is not None:
            self.export(0, self.rel(self.phone.uptime_ms()))
            self.notes.append("midnight")


_SUFFIXES = None


def SUFFIXES():
    global _SUFFIXES
    if _SUFFIXES is None:
        _SUFFIXES = features.Suffixes()
    return _SUFFIXES


def read_marks(folder):
    out = []
    path = os.path.join(folder, "marks.tsv")
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            for line in f:
                v = line.rstrip("\n").split("\t", 1)
                if len(v) == 2 and v[0].isdigit():
                    out.append((int(v[0]), v[1]))
    return out


def session_name(raw, kind, arm, package):
    base = f"{today()}-{kind}-{arm_label(arm)}-{package or 'all'}"
    n = 1
    while os.path.exists(os.path.join(raw, f"{base}-{n}")) or glob.glob(os.path.join(raw, "keep", f"{base}-{n}")):
        n += 1
    return f"{base}-{n}"


def launch(phone, package):
    component = phone.launcher(package)
    phone.input(f"am start -W -n {shlex.quote(component)}", what="am start")


def session(args):
    if args.type not in TYPES:
        raise SystemExit(f"unknown type {args.type}: {', '.join(TYPES)}")
    if (args.type == "passive") != (args.package is None):
        raise SystemExit("passive takes no package (--apps FILE lists its apps); every other type takes one")
    minutes = args.minutes or MINUTES[args.type]
    if minutes < LEAST.get(args.type, 0) and not args.check_run:
        raise SystemExit(f"{args.type} runs at least {LEAST[args.type]} minutes")
    if args.fresh and args.type == "hand":
        raise SystemExit("--fresh clears the app's data: for logged-out arms only, never a hand session")
    kind, hosts = parse_arm(args.arm)
    phone = device.Phone()
    apps = [args.package] if args.package else [line.strip() for line in read_text(args.apps).splitlines() if line.strip()]
    record = check(phone, apps, args.private_dns, args.battery_only, location=args.location)
    if record.get("photos_installed") and not args.backup_off_checked:
        raise SystemExit("Google Photos is installed: check by hand that its backup is off (or on, for the backup "
                         "session), then pass --backup-off-checked")
    raw = args.raw
    name = session_name(raw, args.type, args.arm, args.package)
    folder = os.path.join(raw, name)
    os.makedirs(folder)
    with open(os.path.join(raw, "current"), "w", encoding="utf-8") as f:
        f.write(name + "\n")
    run = Runner(phone, args, folder, apps)
    meta = {"type": args.type, "arm": args.arm, "package": args.package, "apps": apps, "check_run": args.check_run,
            "version_codes": {p: phone.version_code(p) for p in apps}, "build": build_commit(), "state": record,
            "uids": {str(u): p for u, p in run.uids.items()}, "battery_only": args.battery_only,
            "location": args.location, "firebase": args.firebase}
    unplugged = False
    logcat = None
    interval = 300 if args.type in ("screen-off", "passive") else 60

    def stop(signum, _frame):
        raise KeyboardInterrupt(f"signal {signum}")

    signal.signal(signal.SIGTERM, stop)
    try:
        if not args.battery_only:
            run.arm = set_arm(phone, kind, hosts, args.package)
        if args.fresh:
            phone.input(f"pm clear {shlex.quote(args.package)}", what="pm clear")
        for p in apps:
            revoke(phone, p, args.location)
        meta["stopped_before"] = {p: device.stopped(phone.shell(f"dumpsys package {shlex.quote(p)}")) for p in apps}
        if args.type == "first-run" and not meta["stopped_before"].get(args.package):
            raise SystemExit("first-run needs an app never launched since its install")
        meta["power_start"] = power_state(phone, apps)
        phone.shell("dumpsys batterystats --reset")
        with open(os.path.join(folder, "power-start.txt"), "w", encoding="utf-8") as f:
            f.write(phone.shell("dumpsys battery"))
        if not args.battery_only:
            started = lines_starting(phone.dump("lab-trace", "start"), "lab-trace")
            if not started or not started[0].startswith("lab-trace started"):
                raise device.Refused(f"lab-trace start: {started[0] if started else 'no answer'}")
        run.sample()
        if args.firebase:
            for tag in ("FA", "FA-SVC"):
                phone.shell(f"setprop log.tag.{tag} VERBOSE")
            logcat_file = open(os.path.join(folder, "logcat-fa.txt"), "wb")  # closed in the finally below
            logcat = subprocess.Popen(["adb", "-s", phone.serial, "logcat", "-v", "epoch", "-T", "1", "-s", "FA:V",
                                       "FA-SVC:V"], env=phone.env, stdout=logcat_file, stderr=subprocess.DEVNULL,
                                      stdin=subprocess.DEVNULL)
        if kind == "allowed":
            phone.dump("blocking-allow-app", args.package)
            stamp(phone, folder, "allow")
            run.arm = arm_signature(phone.dump("lab-state"))
        if args.type == "launch":
            phone.shell(f"am force-stop {shlex.quote(args.package)}")
        for p in apps:
            launch(phone, p)
            if args.type == "hand":
                break
            run.wait(1, interval if not args.battery_only else 10 ** 9)
            if p == args.package:
                # Audit C-3: one dump at 60 s, reduced at once to resource-id packages and class names, never text.
                meta["first_screen"] = device.first_screen(phone.ui_dump().decode(errors="replace"), p)
            phone.key("KEYCODE_HOME")
        if args.type in ("background", "screen-off", "passive"):
            phone.shell("dumpsys battery unplug")
            unplugged = True
            meta["deviceidle_unplugged"] = device.deviceidle(phone.shell("dumpsys deviceidle"))
            if args.type == "screen-off" and device.display(phone.shell("dumpsys power")) == "on":
                phone.key("KEYCODE_POWER")
        if args.type == "hand":
            run.wait(minutes, interval, stop_on_mark=True)
        elif args.type not in ("first-run", "launch"):
            run.wait(minutes - 1 if args.type != "passive" else minutes, interval if not args.battery_only else 10 ** 9)
    except KeyboardInterrupt as e:
        run.notes.append(f"stopped early: {e}")
    finally:
        if unplugged:
            phone.shell("dumpsys battery reset", check=False)
        if args.firebase:
            for tag in ("FA", "FA-SVC"):
                phone.shell(f"setprop log.tag.{tag} ''", check=False)
        if logcat:
            logcat.terminate()
            logcat.wait(10)
            logcat_file.close()
        signal.signal(signal.SIGTERM, signal.SIG_DFL)
    if not args.battery_only:
        run.drain(final=True)
        phone.dump("lab-trace", "stop")
        if run.boot_start is not None:
            run.export(0, run.rel(phone.uptime_ms()))
            # PREREG-2b section 8 at the last drain too.
            run.tripwire(run.drains[-1]["t"] if run.drains else run.rel(phone.uptime_ms()))
    meta["end_rel"] = run.rel(phone.uptime_ms()) if run.boot_start is not None else None
    with open(os.path.join(folder, "batterystats.txt"), "w", encoding="utf-8") as f:
        f.write(phone.shell("dumpsys batterystats"))
    with open(os.path.join(folder, "power-end.txt"), "w", encoding="utf-8") as f:
        f.write(phone.shell("dumpsys battery"))
    meta["power_end"] = power_state(phone, [p for p in apps if p not in {t[0] for t in run.trips}])
    meta["permissions_after"] = {p: sorted(device.granted_runtime(phone.shell(f"dumpsys package {shlex.quote(p)}"))
                                           & (DENIED | (set() if args.location else LOCATION))) for p in apps}
    late = [line for line in phone.dump() if line.startswith("activity-late ")]
    meta["activity_late"] = late[0] if late else "-"
    meta["drains"] = run.drains
    meta["notes"] = run.notes
    meta["trips"] = run.trips
    meta["datapavan_uid"] = {p: u for u, p in run.uids.items()}.get(APP)
    with open(os.path.join(folder, "meta.json"), "w", encoding="utf-8") as f:
        json.dump(meta, f, indent=1, sort_keys=True)
    with open(os.path.join(folder, "screen.tsv"), "w", encoding="utf-8") as f:
        for t, s in run.samples:
            if run.boot_start is not None:
                f.write(f"{t - run.boot_start}\t{s}\n")
    marks = read_marks(folder)
    with open(os.path.join(folder, "marks-rel.tsv"), "w", encoding="utf-8") as f:
        for t, text in marks:
            if run.boot_start is not None:
                f.write(f"{t - run.boot_start}\t{text}\n")
    try:
        os.remove(os.path.join(raw, "current"))
    except FileNotFoundError:
        pass
    say(f"session: {name}; drains {len(run.drains)}; notes: {'; '.join(run.notes) or 'none'}")
    if not args.no_aggregate:
        return aggregate(args, name)
    return 0


def stamp(phone, folder, text):
    with open(os.path.join(folder, "marks.tsv"), "a", encoding="utf-8") as f:
        f.write(f"{phone.uptime_ms()}\t{text}\n")


def current_session(raw):
    path = os.path.join(raw, "current")
    if not os.path.exists(path):
        raise SystemExit("no session is running")
    with open(path, encoding="utf-8") as f:
        return os.path.join(raw, f.read().strip())


# The aggregate.

def hosts_of(segments, uid, suffixes):
    """Per host the app reached (its name, else its /24 or /48): flows, segments, bytes, blocked, ECH and own DNS."""
    out = {}
    if uid is None:
        return []
    for s in segments:
        if s.get("kind") != "segment" or s.get("uid") != uid:
            continue
        name = s.get("name") or features.prefix(s.get("address") or "")
        h = out.setdefault(name, {"host": name, "domain": suffixes.registrable(s.get("name") or "") or "-",
                                  "flows": set(), "segments": 0, "up": 0, "down": 0, "blocked": 0, "blocked_sdk": set(),
                                  "ech": 0, "ech_hidden": 0, "dns_plain": 0, "dns_encrypted": 0})
        h["flows"].add(s["flow"])
        h["segments"] += 1
        h["up"] += int(s.get("up", 0))
        h["down"] += int(s.get("down", 0))
        if s.get("blocked"):
            h["blocked"] += 1
            if s.get("blockedSdk"):
                h["blocked_sdk"].add(s["blockedSdk"])
        h["ech"] += s.get("ech") == 1
        h["ech_hidden"] += s.get("ech") == 2
        h["dns_plain"] += s.get("dns") == 1
        h["dns_encrypted"] += s.get("dns") == 2
    for h in out.values():
        h["flows"] = len(h["flows"])
        h["blocked_sdk"] = sorted(h["blocked_sdk"])
    return sorted(out.values(), key=lambda h: (-h["up"] - h["down"], h["host"]))


def dns_bounds(segments, uid):
    """Audit 1.5: ECH's share of the app's hello-named flows; its own DoH as a lower bound (known resolvers and plain DNS
    around the resolver) and, as an upper-bound cue, the share of its hello-named flows whose name no DNS answer through
    the network part gave in the session (an over-count: an answer for the same name leaves no trace in the record)."""
    mine = [s for s in segments if s.get("kind") == "segment" and s.get("uid") == uid]
    hello = [s for s in mine if s.get("namedBy") in (features.NAMED_BY_TLS, features.NAMED_BY_QUIC) and s.get("name")]
    looked = {s.get("name") for s in segments if s.get("kind") == "segment" and s.get("namedBy") == features.NAMED_BY_DNS}
    looked |= {s.get("dnsName") for s in segments if s.get("kind") == "segment" and s.get("dnsName")}
    flows = {s["flow"] for s in mine}
    return {
        "hello_named_flows": len({s["flow"] for s in hello}),
        "ech_offered_flows": len({s["flow"] for s in hello if s.get("ech") in (1, 2)}),
        "own_dns_lower_flows": len({s["flow"] for s in mine if s.get("dns") in (1, 2)}),
        "flows": len(flows),
        "named_not_looked_up_flows": len({s["flow"] for s in hello if s.get("name") not in looked}),
    }


def undo_ms(segments, uid, marks):
    """The undo time (audit 1.6): from the allow mark to the first opened flow on a host that was blocked before it."""
    allows = [t for t, text in marks if text == "allow"]
    if not allows:
        return None
    allow = allows[0]
    mine = [s for s in segments if s.get("kind") == "segment" and s.get("uid") == uid]
    blocked = {s.get("name") for s in mine if s.get("blocked") and s["start"] < allow}
    after = sorted(s["start"] for s in mine if s.get("name") in blocked and not s.get("blocked") and s["start"] >= allow)
    return after[0] - allow if after else None


def firebase(folder, segments, gms_uid):
    path = os.path.join(folder, "logcat-fa.txt")
    if not os.path.exists(path):
        return None
    with open(path, encoding="utf-8", errors="replace") as f:
        text = f.read()
    gms = [s for s in segments if s.get("kind") == "segment" and s.get("uid") == gms_uid
           and (s.get("name") or "").endswith("app-measurement.com")]
    return {"upload_lines": len(re.findall(r"Uploading data", text)),
            "successful_uploads": len(re.findall(r"Successful upload", text)),
            "gms_measurement_flows": len({s["flow"] for s in gms}),
            "gms_measurement_up": sum(int(s.get("up", 0)) for s in gms)}


def aggregate(args, name):
    """T-PLAN C 8 with PREREG-2b 7a: the private record per app, the kept folder, then the raw folder deleted."""
    folder = os.path.join(args.raw, name)
    with open(os.path.join(folder, "meta.json"), encoding="utf-8") as f:
        meta = json.load(f)
    uids = {int(u): p for u, p in meta["uids"].items()}
    by_package = {p: u for u, p in uids.items()}
    segments = {}
    for path in sorted(glob.glob(os.path.join(folder, "log-*.jsonl"))):
        with open(path, encoding="utf-8", errors="replace") as f:
            for line in f:
                if line.strip():
                    segments.setdefault(line.strip(), json.loads(line))
    segments = list(segments.values())
    traces = sorted(glob.glob(os.path.join(folder, "trace-*.bin")))
    suffixes = features.Suffixes()
    sides = split.read_split(args.split)
    marks = []
    if os.path.exists(os.path.join(folder, "marks-rel.tsv")):
        with open(os.path.join(folder, "marks-rel.tsv"), encoding="utf-8") as f:
            marks = [(int(v[0]), v[1]) for v in (line.rstrip("\n").split("\t", 1) for line in f) if len(v) == 2]
    rows, removed = [], None
    keep = os.path.join(args.raw, "keep", name)
    if traces:
        trace = bursttrace.read(read_bytes(p) for p in traces)
        flows = features.flows_from_segments(segments, trace, uids, suffixes)
        screen = features.read_screen(os.path.join(folder, "screen.tsv"))
        session_ = features.Session.build(trace, flows, screen, meta["drains"], meta.get("end_rel") or 0)
        removed = session_.removed
        rows = features.grid(session_)
        os.makedirs(keep, exist_ok=True)
        for p in traces:
            with open(p, "rb") as f:
                data = f.read()
            with open(os.path.join(keep, os.path.basename(p)), "wb") as f:
                f.write(bursttrace.zero_starts(data))
        features.write_flows(os.path.join(keep, "flows.tsv"), flows)
        shutil.copy(os.path.join(folder, "screen.tsv"), os.path.join(keep, "screen.tsv"))
        features.write_grid(os.path.join(keep, "features.tsv"), rows)
        # The marks' wall-clock form is relative already; they let the undo time be read from the log's wall clock.
        marks_wall = [(trace.wall_start + t, text) for t, text in marks]
    else:
        marks_wall = []
    stats_path = os.path.join(folder, "batterystats.txt")
    stats = device.batterystats(read_text(stats_path),
                                meta.get("datapavan_uid")) if os.path.exists(stats_path) else {}
    start_power = device.battery(read_text(os.path.join(folder, "power-start.txt")))
    end_power = device.battery(read_text(os.path.join(folder, "power-end.txt")))
    hours = (meta.get("end_rel") or 0) / 3_600_000
    written = []
    for package in meta["apps"]:
        uid = by_package.get(package)
        record = {
            "format": 1, "package": package, "version_code": meta["version_codes"].get(package), "date": name[:10],
            "type": meta["type"], "arm": meta["arm"], "build": meta["build"], "check_run": meta["check_run"],
            "private_dns": meta["state"].get("private_dns"), "dns_way": meta["state"].get("dns_way"),
            "lab_state": meta["state"].get("lab_state"), "power": {"start": meta.get("power_start"),
                                                                   "end": meta.get("power_end")},
            "hosts": hosts_of(segments, uid, suffixes), "dns": dns_bounds(segments, uid),
            "lookups": sum(int(s.get("count", 0)) for s in segments if s.get("kind") == "lookups" and s.get("uid") == uid),
            "marks": [{"seconds": round(t / 1000), "text": text} for t, text in marks if text != "stop"],
            "undo_ms": undo_ms(segments, uid, marks_wall),
            "firebase": firebase(folder, segments, by_package.get(GMS)),
            "battery": {"computed_drain_mah": stats.get("computed_drain_mah"), "actual_drain_mah": stats.get("actual_drain_mah"),
                        "datapavan_cpu_ms": stats.get("cpu_ms"),
                        "charge_counter_used": (start_power["charge_counter"] - end_power["charge_counter"])
                        if start_power["charge_counter"] is not None and end_power["charge_counter"] is not None else None,
                        "per_hour_mah": round(stats["computed_drain_mah"] / hours, 2) if stats.get("computed_drain_mah") and hours else None,
                        "caveat": "per-UID figures under a local VPN can land on Datapavan's UID (audit 1.2)"},
            "first_screen": (meta.get("first_screen") or {}).get("verdict") if package == meta.get("package") else None,
            "stopped_before": meta.get("stopped_before", {}).get(package),
            "permissions_after": meta.get("permissions_after", {}).get(package),
            "activity_late": meta.get("activity_late"),
            "trace": {"drains": len(meta["drains"]), "dropped": sum(d["dropped"] for d in meta["drains"]),
                      "events_removed": removed},
            "notes": meta.get("notes", []),
            "tripped": [sdk for p, sdk in meta.get("trips", []) if p == package],
        }
        # PREREG-2b 7a: held-out apps' features, and every app's without a split, go to the kept folder only.
        if split.readable(sides, package) and rows:
            record["features"] = features.summary(rows, package)
        code = record["version_code"]
        path = os.path.join(args.record, package, str(code), f"{name[:10]}-{meta['type']}-{arm_label(meta['arm'])}-{name.rsplit('-', 1)[1]}.json")
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as f:
            json.dump(record, f, indent=1, sort_keys=True)
        written.append(path)
    shutil.rmtree(folder)
    say(f"aggregate: {len(written)} record(s) written, the kept data in keep/{name}, the raw folder deleted")
    return 3 if meta.get("trips") else 0


# ADR 0050's read-only steps (audit 1.10).

WEATHER = "com.sec.android.daemonapp"


def adr0050(phone, args):
    text = phone.shell(f"dumpsys package {WEATHER}")
    say("permission flags:")
    for line in text.splitlines():
        if "LOCATION" in line and "granted=" in line:
            say("  " + line.strip())
    say("appops:")
    for line in phone.shell(f"appops get {WEATHER}", check=False).splitlines():
        say("  " + line.strip())
    say("default-permission files that name it:")
    files = phone.shell(f"grep -l {WEATHER} /system/etc/default-permissions/*.xml /product/etc/default-permissions/*.xml "
                        "/vendor/etc/default-permissions/*.xml 2>/dev/null", check=False).split()
    for path in files:
        import xml.etree.ElementTree as ET
        try:
            root = ET.fromstring(phone.adb("exec-out", "cat", path, binary=True))
        except ET.ParseError:
            say(f"  {path}: not readable as XML")
            continue
        for exception in root.iter("exception"):
            if exception.get("package") == WEATHER:
                perms = [f"{p.get('name')}{' fixed' if p.get('fixed') == 'true' else ''}" for p in exception.iter("permission")]
                say(f"  {path}: {', '.join(perms)}")
    uid = {p: u for u, p in phone.uids().items()}.get(WEATHER)
    lines = phone.dump("log-json", str(int(time.time() * 1000) - args.hours * 3_600_000), str(int(time.time() * 1000)))
    done = next((m for m in (re.match(r"log-json (\d+) (\d+)$", line) for line in lines) if m), None)
    if done:
        data = phone.adb("exec-out", f"run-as {APP} cat {device.LAB_DIR}/log-{done.group(1)}.jsonl", binary=True)
        phone.shell(f"run-as {APP} rm {device.LAB_DIR}/log-{done.group(1)}.jsonl", check=False)
        segments = [json.loads(line) for line in data.decode(errors="replace").splitlines() if line.strip()]
        say(f"its flows in the last {args.hours} h (the workstation's clock):")
        for h in hosts_of(segments, uid, features.Suffixes()):
            say(f"  {h['host']}: {h['flows']} flows, {h['up']} B up, {h['down']} B down")
    if args.dialog:
        import xml.etree.ElementTree as ET
        say("its own dialog's strings, read without a tap:")
        try:
            for node in ET.fromstring(phone.ui_dump()).iter("node"):
                if node.get("package") == WEATHER and node.get("text"):
                    say("  " + node.get("text"))
        except ET.ParseError:
            say("  the screen could not be read")
    return 0


def main(argv=None):
    strategy = strategy_repository()
    research = os.path.join(strategy, "research", "2026-11-a40-real-apps")
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--raw", default=os.path.join(research, "raw"))
    parser.add_argument("--record", default=os.path.join(research, "record"))
    parser.add_argument("--lane2-queue", default=os.path.join(strategy, "lane-2", "queue", "real-apps.tsv"))
    parser.add_argument("--split", help="split.py's output; with none, every app counts as held out (PREREG-2b 7a)")
    sub = parser.add_subparsers(dest="command", required=True)
    p = sub.add_parser("check")
    p.add_argument("packages", nargs="*")
    p.add_argument("--private-dns")
    p.add_argument("--phonebook-count", action="store_true")
    p.add_argument("--location", action="store_true")
    p = sub.add_parser("install")
    p.add_argument("package")
    p = sub.add_parser("scan")
    p.add_argument("package")
    p.add_argument("--uninstall", action="store_true")
    p = sub.add_parser("session")
    p.add_argument("type")
    p.add_argument("package", nargs="?")
    p.add_argument("--arm", required=True)
    p.add_argument("--fresh", action="store_true")
    p.add_argument("--firebase", action="store_true")
    p.add_argument("--minutes", type=int)
    p.add_argument("--apps")
    p.add_argument("--exempt", nargs="*", default=[], help="relays run as positives, exempt from the tripwire")
    p.add_argument("--location", action="store_true")
    p.add_argument("--private-dns")
    p.add_argument("--backup-off-checked", action="store_true")
    p.add_argument("--battery-only", action="store_true")
    p.add_argument("--check-run", action="store_true", help="the tooling's own check: shorter types allowed, no tripwire")
    p.add_argument("--trip-on-check", action="store_true", help="with --check-run, run the tripwire anyway")
    p.add_argument("--no-aggregate", action="store_true")
    p = sub.add_parser("mark")
    p.add_argument("text", nargs="+")
    p = sub.add_parser("allow")
    p.add_argument("package")
    p = sub.add_parser("aggregate")
    p.add_argument("session")
    p = sub.add_parser("adr0050")
    p.add_argument("--hours", type=int, default=24)
    p.add_argument("--dialog", action="store_true")
    args = parser.parse_args(argv)
    if args.command in ("scan", "session", "mark", "allow", "aggregate"):
        args.raw = checked_raw(args.raw)
    if args.command == "check":
        check(device.Phone(), args.packages, args.private_dns, phonebook=args.phonebook_count, location=args.location)
        return 0
    if args.command == "install":
        install(device.Phone(), args.package)
        return 0
    if args.command == "scan":
        return scan(device.Phone(), args.package, args.raw, args.lane2_queue, args.uninstall)
    if args.command == "session":
        return session(args)
    if args.command == "mark":
        stamp(device.Phone(), current_session(args.raw), " ".join(args.text).replace("\t", " "))
        return 0
    if args.command == "allow":
        phone = device.Phone()
        folder = current_session(args.raw)
        phone.dump("blocking-allow-app", args.package)
        stamp(phone, folder, "allow")
        return 0
    if args.command == "aggregate":
        return aggregate(args, args.session)
    if args.command == "adr0050":
        return adr0050(device.Phone(), args)
    return 2


if __name__ == "__main__":
    sys.exit(main())
