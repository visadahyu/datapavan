#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The A40 real-apps lab's session runner (T-PLAN Part C with audit-T-plan's changes; PREREG-2b sections 4, 7a and 8).

  lab.py check [PACKAGE ...] [--private-dns MODE] [--phonebook-count]
  lab.py probe-call
  lab.py install PACKAGE
  lab.py scan PACKAGE [--uninstall]
  lab.py session TYPE [PACKAGE] --arm ARM [--fresh] [--firebase] [--minutes N] [--apps FILE] [--exempt PACKAGE ...]
                 [--location] [--backup-off-checked] [--battery-only] [--check-run] [--no-aggregate]
  lab.py mark TEXT...
  lab.py allow PACKAGE
  lab.py aggregate SESSION
  lab.py adr0050 [--hours N] [--dialog]

Common options: --raw DIR, --record DIR, --lane2-queue FILE, --split FILE (split.py's output; once per file, the first
draw and each addition's), all defaulting to the strategy repository's folders (FORMAT.md section 3; DATAPAVAN_STRATEGY
names that repository, else it is the sibling of this checkout's main folder).

Types: first-run (the first launch after install, 60 s), launch (cold start, 60 s), background (launch, 60 s, home,
then at least 2 h under `dumpsys battery unplug`), screen-off (the same with the screen off), hand (the maintainer uses
the app; `lab.py mark` stamps lines; `lab.py mark stop` ends it), passive (no package: every app of --apps launched
once for 60 s, then at least 72 h). Arms: off, on, allowed (the app allowed for its hour at the session's start),
entries:HOST,... (those rows allowed in the app), forced:HOST,... (those rows forced to block). Every arm starts clean:
nothing forced or allowed from an earlier session (the review's R5).

What the runner never does: tap inside a third-party app (its only input is key events, `am start -W -n` of the
resolved launcher activity, `pm clear` with --fresh, `pm revoke`, `am force-stop` and uninstalls, each right after the
call check, `lab.py probe-call` shows it); `monkey`; launch an app whose lane-2 gate did not pass on the version
installed now, or one the lane-2 queue lists (R2); keep a serial, IMEI, phone number, account name or screen text in
any file; time finer than the date and type in the record. `adr0050 --dialog` prints a screen's strings: run it only
on the maintainer's word for that read, and never into a file that is kept.
"""
import argparse
import glob
import json
import os
import platform
import re
import shlex
import shutil
import signal
import subprocess
import sys
import tempfile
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
LONG = ("background", "screen-off", "passive")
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
FA_TAGS = ("FA", "FA-SVC")
# How long the runner polls each kind of the app's lab jobs (FORMAT.md 2) before it counts the job lost.
POLL_S = {"trace": 60, "log": 180, "blocking": 40}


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


def expected_signature(kind, hosts, package):
    """The arm's signature as `set_arm` leaves it: blocking on or off, and only the arm's own allowed or forced rows."""
    out = [f"blocking {'off' if kind == 'off' else 'on'}"]
    if kind == "entries":
        out += [f"blocking-allowed-entry {package} {h}" for h in sorted(set(hosts))]
    elif kind == "forced":
        out += [f"blocking-forced {h}" for h in sorted(set(hosts))]
    return sorted(out)


# The app's lab jobs (FORMAT.md 2): a command that takes time answers STARTED N at once, and its poll tells when it is
# done, so that no dump outlasts dumpsys's 5 s (the review's R9).
JOBS = {
    "trace": {"started": r"lab-trace drain-started (\d+) (\d+) (\d+)$", "poll": ("lab-trace", "poll"),
              "done": r"lab-trace (drained|drain-failed) {n}( \d+ \d+)?$", "running": "lab-trace drain-running",
              "lost": "lab-trace drain-lost"},
    "log": {"started": r"log-json-started (\d+)$", "poll": ("log-json-poll",), "done": r"log-json(-failed)? {n}( \d+)?$",
            "running": "log-json-running", "lost": "log-json-lost"},
    "blocking": {"started": r"blocking-started (\d+)$", "poll": ("blocking-poll",), "done": r"blocking-done {n}$",
                 "running": "blocking-running", "lost": "blocking-lost"},
}


def started(kind, lines):
    """The STARTED line's match of a lab job, or None where the dump printed none (it was cut, or refused)."""
    return next((m for m in (re.match(JOBS[kind]["started"], line) for line in lines) if m), None)


def poll_job(phone, kind, n, limit_s=None):
    """Polls the app's lab job N of `kind` about every second: the lines of the poll that found it done, or None when
    the app knows no such job (it started again since) or it is still running after `limit_s` (POLL_S)."""
    spec = JOBS[kind]
    done = re.compile(spec["done"].format(n=n))
    deadline = time.monotonic() + (limit_s if limit_s is not None else POLL_S[kind])
    while True:
        lines = phone.dump(*spec["poll"], str(n), timeout=30)
        if any(done.match(line) for line in lines):
            return lines
        if f"{spec['lost']} {n}" in lines or time.monotonic() >= deadline:
            return None
        time.sleep(1)


def blocking_job(phone, *words):
    """One of the app's lab blocking commands, waited for through its poll: the poll's lines (its own lines, then the
    dump's blocking lines). Refused when it does not complete: an arm is set exactly or not at all."""
    m = started("blocking", phone.dump(*words, timeout=30))
    lines = poll_job(phone, "blocking", int(m.group(1))) if m else None
    if lines is None:
        raise device.Refused(f"{words[0]} did not complete")
    for bad in ("blocking-failed", "blocking-waiting", "blocking-force-failed"):
        if bad in lines:
            raise device.Refused(f"{words[0]}: {bad}")
    refused = [line.split()[1] for line in lines if line.startswith("blocking-refused ")]
    if refused:
        raise device.Refused(f"the table does not hold: {' '.join(refused)}")
    return lines


# The check.

def lab_state(lines):
    state = {}
    for line in lines_starting(lines, "lab-state"):
        words = line.split()
        if len(words) >= 3:
            state[words[1]] = words[2:]
    return state


def held_permissions(phone, packages, location=False):
    """Each package's granted permissions that no test app may hold (DENIED, and LOCATION unless measured)."""
    out = {}
    for pkg in packages:
        held = device.granted_runtime(phone.shell(f"dumpsys package {shlex.quote(pkg)}"))
        bad = held & (DENIED | (set() if location else LOCATION))
        if bad:
            out[pkg] = sorted(bad)
    return out


def lab_asn(phone):
    """The SHA-256 of the asn.bin inside the installed lab APK, which names every flow's ASN (the review's minor 12)."""
    paths = re.findall(r"^package:(\S+)", phone.shell(f"pm path {APP}"), re.M)
    base = next((p for p in paths if p.endswith("/base.apk")), paths[0] if paths else None)
    if base is None:
        return None
    with tempfile.TemporaryDirectory() as d:
        local = os.path.join(d, "base.apk")
        phone.adb("pull", base, local)
        with zipfile.ZipFile(local) as z:
            name = next((n for n in z.namelist() if n.endswith("asn.bin")), None)
            return features.sha256_of(z.read(name)) if name else None


def check(phone, packages=(), private_dns=None, battery_only=False, phonebook=False, location=False, held_ok=False):
    """T-PLAN C 3 with audit C-2, C-7 and 4.7: prints each item and fails at the first wrong one. Returns what the
    session records. With held_ok, a test app's denied permissions are reported in the result's `held` (the session
    revokes them, then checks again: the review's R4) instead of refused."""
    battery_text = phone.shell("dumpsys battery")
    if device.battery(battery_text)["simulated"]:
        phone.shell("dumpsys battery reset")
        say("reset: a simulated battery state was left by an earlier run (dumpsys battery reset)")
        battery_text = phone.shell("dumpsys battery")
    for tag in FA_TAGS:
        if phone.shell(f"getprop log.tag.{tag}", check=False).strip():
            phone.shell(f"setprop log.tag.{tag} ''", check=False)
            say(f"reset: log.tag.{tag} was left set by an earlier run")
    record = {}
    uids = {pkg: uid for uid, pkg in phone.uids().items()}
    if APP not in uids:
        raise device.Refused(f"{APP} is not installed")
    if not battery_only:
        status = lines_starting(phone.dump("lab-trace", "status"), "lab-trace")
        if not status or status[0] == "lab-trace absent":
            raise device.Refused("the build is not the lab build: lab-trace is absent")
        say(f"ok: the lab build ({status[0]})")
        asn = lab_asn(phone)
        if asn != features.ASN_SHA256:
            raise device.Refused("the lab APK's asn.bin is not the ASN table PREREG-2b pins")
        record["asn_sha256"] = asn
        say("ok: the lab APK's ASN table is the one PREREG-2b pins")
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
        # The connection log keeps nothing until its retention is set (0 days by default on a fresh install), and the
        # flows' names, ports and spans come only from it: a session without it could not join its trace to a flow.
        kept = [line.split() for line in lines_starting(lines, "log retention")]
        days = int(kept[0][2]) if kept and len(kept[0]) > 2 and kept[0][2].isdigit() else 0
        if days < 7 and not battery_only:
            raise device.Refused(f"the connection log keeps {days} days; set 7 or 30 first (the dump's log-retention 7)")
        record["log_retention_days"] = days
        record["dns_way"] = " ".join(lines_starting(lines, "dns-way")[0].split()[:2]) if lines_starting(lines, "dns-way") else "-"
        say(f"ok: Private DNS {mode}; Datapavan's DNS {record['dns_way']}")
        # No tool in the chain (audit 4.7): none installed, or tools installed that do not answer, as on the A40,
        # which keeps the circumvention tools its earlier labs used. A tool that answers would carry the apps' flows.
        tool = [line for line in phone.dump("find-tool") if line.startswith("tool ")]
        if not tool or not (tool[0] == "tool none" or (tool[0].startswith("tool installed ")
                                                       and tool[0].endswith(" not-answering"))):
            raise device.Refused(f"find-tool says '{tool[0] if tool else 'nothing'}': a tool answers, or none was read")
        record["find_tool"] = tool[0].split()[1]
        owners = device.connectivity_vpn_owners(phone.shell("dumpsys connectivity"))
        if owners != {uids[APP]}:
            raise device.Refused("another VPN is running, or Datapavan's VPN is not up")
        always = phone.shell("settings get secure always_on_vpn_app").strip()
        if always not in ("", "null", APP):
            raise device.Refused("another VPN app is set always-on")
        say(f"ok: Datapavan's VPN is the only one, no other is always-on, and no tool answers ({tool[0]})")
    held = held_permissions(phone, packages, location)
    if held and not held_ok:
        pkg = sorted(held)[0]
        raise device.Refused(f"{pkg} holds {' '.join(held[pkg])}; a session revokes them first")
    record["held"] = held
    if PHOTOS in uids:
        record["photos_installed"] = True
    if phonebook:
        # Counted on the phone: no name or number crosses the cable (the review's minor 18).
        count = phone.shell("content query --uri content://icc/adn | grep -c '^Row:'", check=False).strip()
        say(f"the SIM's phonebook holds {count if count.isdigit() else '?'} entries")
    power = device.battery(battery_text)
    record["battery"] = {"level": power["level"], "plugged": power["plugged"]}
    say(f"ok: battery {power['level']} %, {'plugged' if power['plugged'] else 'on battery'}")
    return record


def refuse_queued(queue, packages):
    """The review's R2: the lab never installs, scans or launches a package the lane-2 queue lists."""
    listed = sorted(set(packages) & lane2.queued(queue))
    if listed:
        raise device.Refused(f"{' '.join(listed)} is in the lane-2 queue: lane 2 only")


def scanned(raw, package, code):
    """The path of `scan`'s scan.json of the package at version code `code`, or None (the review's R2)."""
    for path in sorted(glob.glob(os.path.join(raw, "scans", "*", "scan.json")), reverse=True):
        if re.fullmatch(rf"\d{{4}}-\d{{2}}-\d{{2}}-{re.escape(package)}-{code}", os.path.basename(os.path.dirname(path))):
            try:
                with open(path, encoding="utf-8") as f:
                    scan_ = json.load(f)
            except (OSError, ValueError):
                continue
            if scan_.get("package") == package and scan_.get("version_code") == code:
                return path
    return None


def traced_without_trip(record_dir, package, code):
    """Whether the package completed, at this version code, a traced long session (background, screen-off or passive,
    not a check run) without a trip: the condition of a battery-only session, which runs no tripwire (minor 8)."""
    for path in glob.glob(os.path.join(record_dir, package, str(code), "*.json")):
        try:
            with open(path, encoding="utf-8") as f:
                r = json.load(f)
        except (OSError, ValueError):
            continue
        if r.get("type") in LONG and not r.get("check_run") and (r.get("trace") or {}).get("drains") \
                and not r.get("tripped") and not r.get("foreign_trips"):
            return True
    return False


# The install and the scan.

def install(phone, package, queue):
    refuse_queued(queue, [package])
    before = phone.packages()
    r = subprocess.run(["bash", "-c", f". {shlex.quote(device.ADB_UI)}; install_from_play {shlex.quote(package)}"],
                       env=phone.env, stdin=subprocess.DEVNULL, capture_output=True, text=True)
    phone.shell(f"rm -f {device.UI_DUMP}", check=False)
    after = phone.packages()
    others = sorted(after - before - {package})
    for other in others:
        phone.input(f"pm uninstall {shlex.quote(other)}", what="uninstall")
        say(f"uninstalled: {other}, which came with the install")
    if r.returncode != 0 or package not in after:
        raise SystemExit(f"{package} was not installed: {r.stderr.strip()[-200:]}")
    say(f"installed: {package}, not launched")


def scan(phone, package, raw, queue, uninstall=False):
    """T-PLAN C 5 with C2 and C3: the app's APKs pulled, the lane-2 gate, then the scan. Returns 0, or 3 for lane 2: a
    traffic-sharing SDK matched, or a manifest the gate could not read (`gate-unreadable`, the review's R12)."""
    refuse_queued(queue, [package])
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
        classes, components, libraries, unreadable = lane2.read_apks(apks, os.path.join(folder, "dex"))
        hits = sorted({h[0] for h in lane2.match(lane2.signatures("traffic-sharing"), classes, components, libraries)})
        if unreadable or not apks:
            hits = ["gate-unreadable"] + hits
        if hits:
            shutil.rmtree(folder, ignore_errors=True)
            phone.input(f"pm uninstall {shlex.quote(package)}", what="uninstall")
            lane2.queue_line(queue, today(), package, code, hits)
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
        if uninstall and package in phone.packages():
            phone.input(f"pm uninstall {shlex.quote(package)}", what="uninstall")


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


def set_arm(phone, kind, hosts, package, apps=()):
    """The review's R5: every arm starts clean. Blocking is switched, every forced row cleared, every app's hour and
    every row allowed in an app blocked again; then the arm's own command; then the dump's blocking lines must say
    exactly the arm, or the session is refused. Gives the arm's signature."""
    blocking_job(phone, "blocking-switch", "off" if kind == "off" else "on")
    lines = blocking_job(phone, "blocking-force-clear")
    for line in lines_starting(lines, "blocking-allowed"):
        blocking_job(phone, "blocking-block-app", line.split()[1])
    entries = {}
    for line in lines_starting(lines, "blocking-allowed-entry"):
        words = line.split()
        if len(words) >= 3:
            entries.setdefault(words[1], []).append(words[2])
    for pkg, rows in sorted(entries.items()):
        blocking_job(phone, "blocking-block-entries", pkg, *rows)
    if kind == "entries":
        blocking_job(phone, "blocking-allow-entries", package, *hosts)
    elif kind == "forced":
        blocking_job(phone, "blocking-force", *hosts)
    lines = phone.dump("lab-state")
    signature = arm_signature(lines)
    want = expected_signature(kind, hosts, package)
    if signature != want:
        raise device.Refused(f"the arm is not exactly {kind}: the dump says {'; '.join(signature) or 'nothing'}")
    paused = next((m for m in (re.match(r"blocking on paused-ms (\d+)", line) for line in lines) if m), None)
    if paused and int(paused.group(1)) > 0:
        raise device.Refused("tracker blocking is paused: an on arm needs it running")
    return signature


def revoke(phone, package, location):
    """`pm revoke` of each denied permission, through the call check: revoking kills the app's process (R4)."""
    for perm in held_permissions(phone, [package], location).get(package, []):
        phone.input(f"pm revoke {shlex.quote(package)} {perm}", what="pm revoke")
        say(f"revoked: {perm}")


def clock(phone):
    """The phone's CLOCK_BOOTTIME and wall clock now, in ms, read together, and whether the wall clock had ms (toybox's
    date prints %N where it can, else seconds only)."""
    text = phone.shell("cat /proc/uptime; date +%s.%N", check=False).split()
    up = int(float(text[0]) * 1000) if text else None
    m = re.fullmatch(r"(\d+)\.(\d{3,})", text[2]) if len(text) > 2 else None
    if m:
        return up, int(m.group(1)) * 1000 + int(m.group(2)[:3]), True
    m = re.match(r"(\d+)", text[2]) if len(text) > 2 else None
    return up, (int(m.group(1)) * 1000 if m else None), False


class Runner:
    """One session's state on the workstation: the phone, its folder, the drains, the screen samples (kept in phone
    boottime until the trace's header is known), the flows the exports name, the trips, and what the runner lost."""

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
        self.foreign = []
        self.suppressed = []
        self.tripwire_runs = 0
        self.stopped = False
        self.uids = phone.uids()
        self.marks_seen = 0
        self.tracing = False
        self.last_drain = None
        self.interval = 300 if args.type in ("screen-off", "passive") else 60
        self.pulled = set()
        self.epoch_marked = 0
        self.covered = []
        self.midnights = set()

    def rel(self, boot_ms):
        return boot_ms - self.boot_start if self.boot_start is not None and boot_ms is not None else None

    def note(self, text):
        if text not in self.notes:
            self.notes.append(text)

    def sample(self):
        self.samples.append((self.phone.uptime_ms(), device.display(self.phone.shell("dumpsys power"))))

    def trace_started(self):
        """The drains' cadence runs from the trace's start, across every wait of the session (the review's R8)."""
        self.tracing = True
        self.last_drain = time.monotonic()

    def lab_files(self):
        """The names in the app's lab folder, as run-as lists them."""
        return self.phone.shell(f"run-as {APP} ls {device.LAB_DIR}", check=False).split()

    def pull_trace(self, n, entry):
        """Pulls trace-N.bin into this drain's own file, removes it from the phone, and fills the entry from its header."""
        data = self.phone.adb("exec-out", f"run-as {APP} cat {device.LAB_DIR}/trace-{n}.bin", binary=True)
        head = bursttrace.header(data)
        name = f"trace-{self.drains.index(entry):05d}.bin"
        with open(os.path.join(self.folder, name), "wb") as f:
            f.write(data)
        self.phone.shell(f"run-as {APP} rm {device.LAB_DIR}/trace-{n}.bin", check=False)
        self.pulled.add(n)
        if self.boot_start is None:
            self.boot_start, self.wall_start = head["boot_start"], head["wall_start"]
        entry.update(file=name, events=head["events"], dropped=head["dropped"],
                     on=bool(head["flags"] & bursttrace.STILL_ON))
        self.epoch_marked = max([self.epoch_marked, *bursttrace.markers(data)])
        return head

    def sweep(self):
        """Pulls every trace file the app wrote and the runner has not pulled yet, in number order (the review's R9): a
        drain whose poll was lost gets its file back; a file whose drain never said its number goes to the first drain
        that lost its answer, still marked lost, since which drain it was is not known."""
        names = self.lab_files()
        waiting = sorted(int(m.group(1)) for m in (re.fullmatch(r"trace-(\d+)\.bin", x) for x in names) if m)
        for n in waiting:
            if n in self.pulled:
                continue
            entry = next((d for d in self.drains if d.get("n") == n and d.get("file") is None), None)
            if entry is not None:
                self.pull_trace(n, entry)
                entry["lost"] = False
                self.note("a drain's file came after its poll gave up; it was pulled")
                continue
            entry = next((d for d in self.drains if d.get("n") is None and d.get("file") is None), None)
            if entry is None:
                self.drains.append({"up": None, "t": None, "n": n, "events": None, "dropped": 0, "on": None,
                                    "lost": True, "status_epoch": None, "file": None})
                entry = self.drains[-1]
            entry["n"] = n
            self.pull_trace(n, entry)
            self.note("a trace file of a drain whose answer was lost was pulled; its span stays lossy")

    def drain(self, final=False):
        """One drain (FORMAT.md 2): the trace's epoch read first, the drain started, its file polled for and pulled.
        A drain that answered nothing, failed, or whose file never came, is lost: its span is lossy."""
        status = lines_starting(self.phone.dump("lab-trace", "status"), "lab-trace")
        words = status[0].split() if status else []
        status_epoch = int(words[4]) if len(words) == 5 and words[1] in ("on", "off") and words[4].isdigit() else None
        lines = self.phone.dump("lab-trace", "drain", timeout=30)
        up, wall, precise = clock(self.phone)
        entry = {"up": up, "t": None, "n": None, "events": None, "dropped": 0, "on": None, "lost": True,
                 "status_epoch": status_epoch, "file": None, "wall": wall, "precise": precise}
        self.drains.append(entry)
        m = started("trace", lines)
        if m:
            n = int(m.group(1))
            entry.update(n=n, events=int(m.group(2)), dropped=int(m.group(3)))
            done = poll_job(self.phone, "trace", n)
            if done and f"lab-trace drained {n} {m.group(2)} {m.group(3)}" in done:
                self.pull_trace(n, entry)
                entry["lost"] = False
            else:
                self.note("a drain's file was not written or not found in time: its span is lossy")
        else:
            failed = "lab-trace drain-failed" in lines
            self.note("a drain failed: its events are lost, its span lossy" if failed
                      else "a drain printed no answer: its span is lossy")
        self.sweep()
        if not entry["lost"] and status_epoch is not None and status_epoch > self.epoch_marked:
            # The engine's fixer's note (FORMAT-builder-a.md): a marker the ring dropped is in no file.
            entry["epoch_lost"] = True
            self.note("an epoch marker was dropped: the epoch is taken from lab-trace status, the span is lossy")
            self.epoch_marked = status_epoch
        if self.boot_start is not None:
            for d in self.drains:
                if d["t"] is None and d.get("up") is not None:
                    d["t"] = d["up"] - self.boot_start
        if entry["dropped"]:
            self.note("the ring dropped events")
        if entry["on"] is False and not final:
            self.note("the trace stopped during the session")
        signature = arm_signature(self.phone.dump("lab-state"))
        if self.arm is not None and signature != self.arm:
            self.note("the arm changed under the session")
            self.arm = signature
        self.sample()
        if not final and entry["t"] is not None:
            self.export(max(0, entry["t"] - 16 * 60_000), entry["t"])
            self.tripwire(entry["t"])

    def trace_files(self):
        return trace_inputs(self.folder, self.drains)

    def export(self, start_rel, end_rel):
        """`log-json` for a window of relative ms (FORMAT.md 2): started, polled, pulled; asked again up to three times.
        A window exported whole, without a locked day, counts as covered; what no export covered is lossy (R9)."""
        if self.wall_start is None:
            self.note("no export: no drain was pulled, so the trace's wall-clock start is not known")
            return False
        frm, to = self.wall_start + start_rel - 2000, self.wall_start + end_rel + 2000
        for _ in range(3):
            m = started("log", self.phone.dump("log-json", str(frm), str(to), timeout=30))
            if m is None:
                self.note("log-json printed no started line; asked again")
                time.sleep(2)
                continue
            n = m.group(1)
            lines = poll_job(self.phone, "log", int(n))
            if lines is None or f"log-json-failed {n}" in lines:
                self.note("an export was not written or not found in time; asked again")
                continue
            locked = [line.split()[1] for line in lines_starting(lines, "log-json-locked")]
            if locked:
                self.note(f"days not readable, the phone locked: {' '.join(sorted(set(locked)))}")
            text = self.phone.adb("exec-out", f"run-as {APP} cat {device.LAB_DIR}/log-{n}.jsonl", binary=True)
            self.phone.shell(f"run-as {APP} rm {device.LAB_DIR}/log-{n}.jsonl", check=False)
            self.keep_log(text)
            if not locked:
                self.covered.append((start_rel, end_rel))
            return True
        self.note("an export of the log was lost: what no other export covered is lossy")
        return False

    def keep_log(self, text):
        path = os.path.join(self.folder, f"log-{self.exports:05d}.jsonl")
        self.exports += 1
        with open(path, "wb") as f:
            f.write(text)
        for line in text.decode(errors="replace").splitlines():
            if line.strip():
                self.segments.setdefault(line, json.loads(line))

    def lossy_exports(self, end):
        """The parts of [0, end] that no whole export covered: the segments of their flows may be missing."""
        gaps, at = [], 0
        for a, b in sorted(self.covered):
            if a > at:
                gaps.append((at, a))
            at = max(at, b)
        if at < end:
            gaps.append((at, end))
        return gaps

    def session_now(self, now):
        files, after = self.trace_files()
        trace = bursttrace.read((read_bytes(p) for p in files), after=after, since=now - 16 * 60_000)
        flows = features.flows_from_segments(self.segments.values(), trace, self.uids, SUFFIXES())
        screen = [(self.rel(t), s) for t, s in self.samples]
        return features.Session.build(trace, flows, screen, self.drains, now)

    def tripwire(self, now):
        """PREREG-2b section 8 at this drain, always evaluated (the review's R6). It acts on the session's own apps only
        (R7): force-stop, uninstall, the scan's files deleted, one lane-2 line. A trip by any other package is noted,
        stops the session and goes to the maintainer, and nothing is uninstalled. A check run suppresses the action
        only on an emulator, for the project's own app."""
        self.tripwire_runs += 1
        exempt = set(self.args.exempt)
        own = set(self.packages) - exempt
        for package, sdk in features.tripwire(self.session_now(now), now, self.args.type, exempt):
            if package in {p for p, _ in self.trips + self.foreign + self.suppressed}:
                continue
            if package not in own:
                self.foreign.append((package, sdk))
                self.stopped = True
                self.note(f"a package not of this session tripped the tripwire ({sdk}); nothing was uninstalled")
                say(f"for the maintainer: {package} tripped {sdk}; it is not this session's app, so nothing was "
                    "uninstalled, and the session stops")
                continue
            if self.args.check_run and self.phone.emulator and package.startswith("org.visadahyu."):
                self.suppressed.append((package, sdk))
                say(f"check run: {package} tripped {sdk}; the action is suppressed (an emulator, the project's own app)")
                continue
            self.trips.append((package, sdk))
            code = self.phone.version_code(package)
            self.phone.input(f"am force-stop {shlex.quote(package)}", what="am force-stop")
            self.phone.input(f"pm uninstall {shlex.quote(package)}", what="uninstall")
            for folder in glob.glob(os.path.join(self.args.raw, "scans", f"*-{package}-*")):
                shutil.rmtree(folder, ignore_errors=True)
            lane2.queue_line(self.args.lane2_queue, today(), package, code, sdk)
            say(f"lane 2: {package} ({sdk}); force-stopped and uninstalled")

    def wait(self, minutes, stop_on_mark=False):
        """Waits for the session's minutes: a screen sample every 10 s and at every mark, a drain every interval from
        the trace's start, whatever wait it falls in (R8). A hand session ends at the mark `stop`; a session ends at a
        trip by another package, and a non-passive one at its own app's trip."""
        end = time.monotonic() + minutes * 60
        while time.monotonic() < end and not self.stopped:
            time.sleep(max(0.0, min(10.0, end - time.monotonic())))
            self.sample()
            marks = read_marks(self.folder)
            if len(marks) > self.marks_seen:
                self.marks_seen = len(marks)
                if stop_on_mark and any(m[1] == "stop" for m in marks):
                    return
            if self.tracing and time.monotonic() - self.last_drain >= self.interval:
                self.last_drain = time.monotonic()
                self.drain()
                if self.stopped or (self.trips and self.args.type != "passive"):
                    return
            self.midnight()

    def midnight(self):
        """Audit B2: before each local midnight, the day's window is exported while its key is open: once a day."""
        clock_text = self.phone.shell("date +%Y%m%d%H%M", check=False).strip()
        if len(clock_text) == 12 and clock_text.isdigit() and int(clock_text[8:]) >= 2355 \
                and clock_text[:8] not in self.midnights and self.boot_start is not None:
            self.midnights.add(clock_text[:8])
            self.export(0, self.rel(self.phone.uptime_ms()))

    def clock_steps(self):
        """Each drain's wall clock against its boot clock, as the step from the trace's start in ms; a step of more than
        a second (two where the phone's date has seconds only) is noted (the review's minor 11)."""
        if self.wall_start is None:
            return
        for d in self.drains:
            if d.get("up") is not None and d.get("wall") is not None:
                d["clock_step_ms"] = (d["wall"] - d["up"]) - (self.wall_start - self.boot_start)
                if abs(d["clock_step_ms"]) > (1000 if d.get("precise") else 2000):
                    self.note("the phone's wall clock stepped during the session: flows and events may be shifted")

    def finish(self):
        """At the session's end: every file left in the lab's folder pulled (traces, whole exports), then the folder
        removed with its .part files (R9)."""
        self.sweep()
        for name in self.lab_files():
            m = re.fullmatch(r"log-(\d+)\.jsonl", name)
            if m:
                self.keep_log(self.phone.adb("exec-out", f"run-as {APP} cat {device.LAB_DIR}/{name}", binary=True))
                self.note("an export that came late was pulled")
        self.phone.shell(f"run-as {APP} rm -rf {device.LAB_DIR}", check=False)
        if self.lab_files():
            self.note("the lab's folder could not be emptied")
        self.clock_steps()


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
    # The review's R2: no app the lane-2 queue lists, and none whose gate did not pass on the version installed now.
    refuse_queued(args.lane2_queue, apps)
    codes = {p: phone.version_code(p) for p in apps}
    for p in apps:
        if codes[p] is None:
            raise device.Refused(f"{p} is not installed")
        if not scanned(args.raw, p, codes[p]):
            raise device.Refused(f"{p} {codes[p]} has no scan of its own: lab.py scan {p} first")
        if args.battery_only and not traced_without_trip(args.record, p, codes[p]):
            raise device.Refused(f"{p} {codes[p]}: a battery-only session runs no tripwire, so it needs a traced "
                                 "background, screen-off or passive session without a trip first")
    shared = sorted(set(apps) - set(phone.uids().values()))
    if shared:
        raise device.Refused(f"{' '.join(shared)} shares its UID with another package: not a subject (PREREG-2b 2)")
    record = check(phone, apps, args.private_dns, args.battery_only, location=args.location, held_ok=True)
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
            "version_codes": codes, "build": build_commit(), "state": {k: v for k, v in record.items() if k != "held"},
            "uids": {str(u): p for u, p in run.uids.items()}, "battery_only": args.battery_only,
            "location": args.location, "firebase": args.firebase, "python": platform.python_version()}
    unplugged = False
    logcat = None
    failed = None

    def stop(signum, _frame):
        raise KeyboardInterrupt(f"signal {signum}")

    for sig in (signal.SIGTERM, signal.SIGHUP):
        signal.signal(sig, stop)
    try:
        if not args.battery_only:
            run.arm = set_arm(phone, kind, hosts, args.package, apps)
        if args.fresh:
            phone.input(f"pm clear {shlex.quote(args.package)}", what="pm clear")
        # The review's R4: the check reported the denied permissions; they are revoked, then checked again.
        for p in apps:
            revoke(phone, p, args.location)
        still = held_permissions(phone, apps, args.location)
        if still:
            raise device.Refused(f"still held after pm revoke: {json.dumps(still, sort_keys=True)}")
        meta["stopped_before"] = {p: device.stopped(phone.shell(f"dumpsys package {shlex.quote(p)}")) for p in apps}
        if args.type == "first-run" and not meta["stopped_before"].get(args.package):
            raise SystemExit("first-run needs an app never launched since its install")
        meta["power_start"] = power_state(phone, apps)
        phone.shell("dumpsys batterystats --reset")
        with open(os.path.join(folder, "power-start.txt"), "w", encoding="utf-8") as f:
            f.write(phone.shell("dumpsys battery"))
        if not args.battery_only:
            answer = lines_starting(phone.dump("lab-trace", "start"), "lab-trace")
            if not answer or not answer[0].startswith("lab-trace started"):
                raise device.Refused(f"lab-trace start: {answer[0] if answer else 'no answer'}")
            run.trace_started()
        run.sample()
        if args.firebase:
            for tag in FA_TAGS:
                phone.shell(f"setprop log.tag.{tag} VERBOSE")
            logcat_file = open(os.path.join(folder, "logcat-fa.txt"), "wb")  # closed in the finally below
            logcat = subprocess.Popen(["adb", "-s", phone.serial, "logcat", "-v", "epoch", "-T", "1", "-s", "FA:V",
                                       "FA-SVC:V"], env=phone.env, stdout=logcat_file, stderr=subprocess.DEVNULL,
                                      stdin=subprocess.DEVNULL)
        if kind == "allowed":
            blocking_job(phone, "blocking-allow-app", args.package)
            stamp(phone, folder, "allow")
            run.arm = arm_signature(phone.dump("lab-state"))
        if args.type == "launch":
            phone.input(f"am force-stop {shlex.quote(args.package)}", what="am force-stop")
        for p in apps:
            if run.stopped:
                break
            launch(phone, p)
            if args.type == "hand":
                break
            run.wait(1)
            if p == args.package:
                # Audit C-3: one dump at 60 s, reduced at once to resource-id packages and class names, never text.
                meta["first_screen"] = device.first_screen(phone.ui_dump().decode(errors="replace"), p)
            phone.key("KEYCODE_HOME")
        if args.type in LONG and not run.stopped:
            unplugged = True
            phone.shell("dumpsys battery unplug")
            meta["deviceidle_unplugged"] = device.deviceidle(phone.shell("dumpsys deviceidle"))
            if args.type == "screen-off" and device.display(phone.shell("dumpsys power")) == "on":
                phone.key("KEYCODE_POWER")
        if args.type == "hand":
            run.wait(minutes, stop_on_mark=True)
        elif args.type not in ("first-run", "launch") and not run.stopped:
            run.wait(minutes - 1 if args.type != "passive" else minutes)
    except KeyboardInterrupt as e:
        run.note(f"stopped early: {e}")
    except (device.Refused, SystemExit) as e:
        failed = e
    finally:
        if unplugged:
            phone.shell("dumpsys battery reset", check=False)
        if args.firebase:
            for tag in FA_TAGS:
                phone.shell(f"setprop log.tag.{tag} ''", check=False)
        if logcat:
            logcat.terminate()
            logcat.wait(10)
            logcat_file.close()
        for sig in (signal.SIGTERM, signal.SIGHUP):
            signal.signal(sig, signal.SIG_DFL)
    if run.tracing:
        run.drain(final=True)
        phone.dump("lab-trace", "stop")
        if run.boot_start is not None:
            run.export(0, run.rel(phone.uptime_ms()))
            # PREREG-2b section 8 at the last drain too.
            last = next((d["t"] for d in reversed(run.drains) if d.get("t") is not None), None)
            run.tripwire(last if last is not None else run.rel(phone.uptime_ms()))
        run.finish()
    elif not args.battery_only:
        phone.shell(f"run-as {APP} rm -rf {device.LAB_DIR}", check=False)
    meta["end_rel"] = run.rel(phone.uptime_ms()) if run.boot_start is not None else None
    with open(os.path.join(folder, "batterystats.txt"), "w", encoding="utf-8") as f:
        f.write(phone.shell("dumpsys batterystats"))
    with open(os.path.join(folder, "power-end.txt"), "w", encoding="utf-8") as f:
        f.write(phone.shell("dumpsys battery"))
    meta["power_end"] = power_state(phone, [p for p in apps if p not in {t[0] for t in run.trips}])
    meta["permissions_after"] = held_permissions(phone, [p for p in apps if p not in {t[0] for t in run.trips}],
                                                 args.location)
    if meta["permissions_after"]:
        run.note("a denied permission was granted again during the session")
        say(f"FAILED: denied permissions held after the session: {json.dumps(meta['permissions_after'], sort_keys=True)}")
    late = [line for line in phone.dump() if line.startswith("activity-late ")]
    meta["activity_late"] = late[0] if late else "-"
    meta["drains"] = [{k: d.get(k) for k in ("t", "file", "events", "dropped", "on", "lost", "status_epoch",
                                             "epoch_lost", "clock_step_ms")} for d in run.drains]
    meta["lossy"] = run.lossy_exports(meta["end_rel"]) if run.tracing and meta["end_rel"] is not None else []
    meta["notes"] = run.notes + ([f"refused during the session: {failed}"] if failed else [])
    meta["trips"] = run.trips
    meta["foreign_trips"] = run.foreign
    meta["tripwire"] = {"runs": run.tripwire_runs, "suppressed": run.suppressed}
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
    say(f"session: {name}; drains {len(run.drains)}; notes: {'; '.join(meta['notes']) or 'none'}")
    if failed is not None and not run.tracing:
        # Refused before anything was measured: nothing to keep.
        shutil.rmtree(folder, ignore_errors=True)
        raise failed
    code = aggregate(args, name) if not args.no_aggregate else 0
    if failed is not None:
        raise failed
    if meta["permissions_after"]:
        return 4
    return 3 if run.foreign else code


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
    """The undo time (audit 1.6): from the allow mark to the first opened flow (outcome 0, not refused or unreachable:
    the review's minor 20) on a host that was blocked before it."""
    allows = [t for t, text in marks if text == "allow"]
    if not allows:
        return None
    allow = allows[0]
    mine = [s for s in segments if s.get("kind") == "segment" and s.get("uid") == uid]
    blocked = {s.get("name") for s in mine if s.get("blocked") and s["start"] < allow}
    after = sorted(s["start"] for s in mine if s.get("name") in blocked and not s.get("blocked")
                   and s.get("outcome") == 0 and s["start"] >= allow)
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


def trace_inputs(folder, drains):
    """The session's kept or raw trace files in drain order, with the epoch `lab-trace status` gave before each drain
    (and the lost drains' after it), as Runner.trace_files gives them."""
    files, after = [], []
    for d in drains:
        if d.get("file") and os.path.exists(os.path.join(folder, d["file"])):
            files.append(os.path.join(folder, d["file"]))
            after.append((d.get("status_epoch"), d.get("t") or 0))
        elif after and d.get("status_epoch") is not None:
            after[-1] = (max(after[-1][0] or 0, d["status_epoch"]), d.get("t") or after[-1][1])
    return files, after


DRAIN_COLUMNS = ("t_ms", "file", "events", "dropped", "on", "lost", "status_epoch", "epoch_lost", "clock_step_ms")


def write_drains(path, drains):
    """drains.tsv (FORMAT.md 3): every drain the runner asked for, in order, lost ones included."""
    with open(path, "w", encoding="utf-8") as f:
        f.write("\t".join(DRAIN_COLUMNS) + "\n")
        for d in drains:
            row = {**d, "t_ms": d.get("t")}
            f.write("\t".join(features.text(row.get(c)) for c in DRAIN_COLUMNS) + "\n")


def write_session(path, meta, session_, asn):
    """session.tsv (FORMAT.md 3): what rebuilds the session's windows, empty ones included, and its pins."""
    rows = [("type", meta["type"]), ("arm", meta["arm"]), ("end_ms", meta.get("end_rel")),
            ("span_end_ms", session_.end), ("step_ms", features.STEP_MS),
            *((f"windows_{w}", n) for w, n in session_.window_counts().items()),
            ("lossy_ms", ",".join(f"{a}-{b}" for a, b in session_.lossy) or "-"),
            ("python", meta.get("python") or platform.python_version()),
            ("psl_sha256", features.PSL_SHA256), ("asn_sha256", asn or "-")]
    with open(path, "w", encoding="utf-8") as f:
        for key, value in rows:
            f.write(f"{key}\t{features.text(value)}\n")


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
    drains = meta["drains"]
    files, after = trace_inputs(folder, drains)
    suffixes = features.Suffixes()
    sides = split.read_split(args.split)
    marks = []
    if os.path.exists(os.path.join(folder, "marks-rel.tsv")):
        with open(os.path.join(folder, "marks-rel.tsv"), encoding="utf-8") as f:
            marks = [(int(v[0]), v[1]) for v in (line.rstrip("\n").split("\t", 1) for line in f) if len(v) == 2]
    summaries, removed = {}, None
    keep = os.path.join(args.raw, "keep", name)
    asn = (meta.get("state") or {}).get("asn_sha256")
    if files:
        trace = bursttrace.read((read_bytes(p) for p in files), after=after)
        flows = features.flows_from_segments(segments, trace, uids, suffixes)
        screen = features.read_screen(os.path.join(folder, "screen.tsv"))
        session_ = features.Session.build(trace, flows, screen, drains, meta.get("end_rel") or 0, meta.get("lossy", []))
        removed = session_.removed
        os.makedirs(keep, exist_ok=True)
        for p in files:
            with open(p, "rb") as f:
                data = f.read()
            with open(os.path.join(keep, os.path.basename(p)), "wb") as f:
                f.write(bursttrace.zero_starts(data))
        features.write_flows(os.path.join(keep, "flows.tsv"), flows)
        shutil.copy(os.path.join(folder, "screen.tsv"), os.path.join(keep, "screen.tsv"))
        write_drains(os.path.join(keep, "drains.tsv"), drains)
        write_session(os.path.join(keep, "session.tsv"), meta, session_, asn)
        # The review's R11: rows streamed for the session's apps; every other package's maxima only.
        apps = [p for p in meta["apps"] if p in session_.packages()]
        summaries = features.write_grid(os.path.join(keep, "features.tsv"), features.grid(session_, apps))
        others = {}
        for r in features.grid(session_, [p for p in session_.packages() if p not in meta["apps"]]):
            others.setdefault(r["package"], features.Summary()).add(r)
        with open(os.path.join(keep, "others.json"), "w", encoding="utf-8") as f:
            json.dump({p: s.result() for p, s in others.items()}, f, indent=1, sort_keys=True)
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
            "format": 2, "package": package, "version_code": meta["version_codes"].get(package), "date": name[:10],
            "type": meta["type"], "arm": meta["arm"], "build": meta["build"], "check_run": meta["check_run"],
            "python": meta.get("python") or platform.python_version(),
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
            "permissions_after": meta.get("permissions_after", {}).get(package, []),
            "activity_late": meta.get("activity_late"),
            "trace": {"drains": len(drains), "lost": sum(1 for d in drains if d.get("lost")),
                      "dropped": sum(d.get("dropped") or 0 for d in drains), "events_removed": removed},
            "tripwire": meta.get("tripwire"),
            "notes": meta.get("notes", []),
            "tripped": [sdk for p, sdk in meta.get("trips", []) if p == package],
            "foreign_trips": [{"package": p, "sdk": sdk} for p, sdk in meta.get("foreign_trips", [])],
        }
        # PREREG-2b 7a: held-out apps' features, and every app's without a split, go to the kept folder only.
        if split.readable(sides, package) and package in summaries:
            record["features"] = summaries[package].result()
        code = record["version_code"]
        path = os.path.join(args.record, package, str(code), f"{name[:10]}-{meta['type']}-{arm_label(meta['arm'])}-{name.rsplit('-', 1)[1]}.json")
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as f:
            json.dump(record, f, indent=1, sort_keys=True)
        written.append(path)
    shutil.rmtree(folder)
    say(f"aggregate: {len(written)} record(s) written, the kept data in keep/{name}, the raw folder deleted")
    return 3 if meta.get("trips") or meta.get("foreign_trips") else 0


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
    import xml.etree.ElementTree as ET
    for path in files:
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
    now = int(time.time() * 1000)
    m = started("log", phone.dump("log-json", str(now - args.hours * 3_600_000), str(now), timeout=30))
    lines = poll_job(phone, "log", int(m.group(1))) if m else None
    if lines and f"log-json-failed {m.group(1)}" not in lines:
        n = m.group(1)
        data = phone.adb("exec-out", f"run-as {APP} cat {device.LAB_DIR}/log-{n}.jsonl", binary=True)
        phone.shell(f"run-as {APP} rm {device.LAB_DIR}/log-{n}.jsonl", check=False)
        segments = [json.loads(line) for line in data.decode(errors="replace").splitlines() if line.strip()]
        say(f"its flows in the last {args.hours} h (the workstation's clock):")
        for h in hosts_of(segments, uid, features.Suffixes()):
            say(f"  {h['host']}: {h['flows']} flows, {h['up']} B up, {h['down']} B down")
    else:
        say("the log's export did not complete")
    if args.dialog:
        say("its own dialog's strings, read without a tap (on the maintainer's word for this read):")
        try:
            for node in ET.fromstring(phone.ui_dump()).iter("node"):
                if node.get("package") == WEATHER and node.get("text"):
                    say("  " + node.get("text"))
        except ET.ParseError:
            say("  the screen could not be read")
    return 0


def probe_call(phone):
    """Audit-T-plan K-3, read only: one call check, which source said what, how long it took, and the verdict."""
    reading = phone.call_reading()
    for line in device.describe_call_reading(reading):
        say(line)
    return 0 if device.call_refusal(reading) is None else 1


def main(argv=None):
    strategy = strategy_repository()
    research = os.path.join(strategy, "research", "2026-11-a40-real-apps")
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--raw", default=os.path.join(research, "raw"))
    parser.add_argument("--record", default=os.path.join(research, "record"))
    parser.add_argument("--lane2-queue", default=os.path.join(strategy, "lane-2", "queue", "real-apps.tsv"))
    parser.add_argument("--split", action="append",
                        help="split.py's output, once per file; with none, every app counts as held out (PREREG-2b 7a)")
    sub = parser.add_subparsers(dest="command", required=True)
    p = sub.add_parser("check")
    p.add_argument("packages", nargs="*")
    p.add_argument("--private-dns")
    p.add_argument("--phonebook-count", action="store_true")
    p.add_argument("--location", action="store_true")
    sub.add_parser("probe-call")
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
    p.add_argument("--check-run", action="store_true",
                   help="the tooling's own check: shorter types allowed; the tripwire still runs, and its action is "
                        "suppressed only on an emulator for the project's own app")
    p.add_argument("--no-aggregate", action="store_true")
    p = sub.add_parser("mark")
    p.add_argument("text", nargs="+")
    p = sub.add_parser("allow")
    p.add_argument("package")
    p = sub.add_parser("aggregate")
    p.add_argument("session")
    p = sub.add_parser("adr0050")
    p.add_argument("--hours", type=int, default=24)
    p.add_argument("--dialog", action="store_true", help="print the dialog's strings: on the maintainer's word only")
    args = parser.parse_args(argv)
    if args.command in ("scan", "session", "mark", "allow", "aggregate"):
        args.raw = checked_raw(args.raw)
    if args.command == "check":
        check(device.Phone(), args.packages, args.private_dns, phonebook=args.phonebook_count, location=args.location)
        return 0
    if args.command == "probe-call":
        return probe_call(device.Phone())
    if args.command == "install":
        install(device.Phone(), args.package, args.lane2_queue)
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
        blocking_job(phone, "blocking-allow-app", args.package)
        stamp(phone, folder, "allow")
        return 0
    if args.command == "aggregate":
        return aggregate(args, args.session)
    if args.command == "adr0050":
        return adr0050(device.Phone(), args)
    return 2


if __name__ == "__main__":
    sys.exit(main())
