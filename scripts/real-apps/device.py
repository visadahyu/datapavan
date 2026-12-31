# SPDX-License-Identifier: Apache-2.0
"""The phone, for the real-apps lab's tools: which one, how input reaches it, and how its dumps are read.

Which phone (audit C-6): ANDROID_SERIAL must be set (never "the only device"), `adb get-serialno` must say the same,
the transport must not be ip:port (no wireless debugging, audit 6.1), and the device is either an emulator that says
so (emulator-N with the qemu property) or a phone listed with its model in ~/.config/datapavan/lab-phones, outside
every repository. No serial is ever written into a file the tools keep; every child gets the serial in its
environment, the sourced adb-ui.sh helpers included.

Input (audit C1): every key event, `am start`, `pm clear`, `pm revoke`, `am force-stop`, uninstall and tap goes
through `Phone.input`, which reads the call state first (`call_reading`, the same rule as adb-ui.sh's call_idle) and
sends nothing when the phone is in a call or its state cannot be read.

The parsers below take the dumps' text, so that the tests can feed them real and derived dumps.
"""
import os
import re
import shlex
import subprocess
import time
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
ADB_UI = os.path.join(ROOT, "scripts", "adb-ui.sh")
LAB_PHONES = os.path.expanduser("~/.config/datapavan/lab-phones")
# Advanced, or the lab's build of it, which stands beside a released one under another name (the A40's, ".lab"): named in the environment, and nothing else is taken.
APP = os.environ.get("DATAPAVAN_PACKAGE", "org.visadahyu.datapavan.advanced")
if APP not in ("org.visadahyu.datapavan.advanced", "org.visadahyu.datapavan.advanced.lab"):
    raise SystemExit(f"DATAPAVAN_PACKAGE names {APP!r}, which is not Advanced")
SERVICE = f"{APP}/org.visadahyu.datapavan.network.NetworkVpnService"
# The lab's files, under the app's noBackupFilesDir, as run-as reads them from the app's data folder
# (FORMAT-builder-a.md): run-as starts there, so the path is relative.
LAB_DIR = "no_backup/lab"
# uiautomator's dumps, where no app can read them (review minor 4): /data/local/tmp belongs to the shell user, and
# adb-ui.sh takes the same folder from DATAPAVAN_UI_DUMP in the lab's environment.
UI_DUMP = "/data/local/tmp/datapavan-ui.xml"

# The call check (audit-T-plan C1; the review's R1). One adb call reads, in this order, the audio service, the audio
# policy and the telephony registry (nearest the input), and only the lines the rule reads cross the cable. The
# reading itself may take at most READ_BOUND_MS, and the input goes at most SEND_BOUND_MS after it ends.
CALL_AUDIO_LINES = r"^[[:space:]]*audio mode:|^[[:space:]]*- (requested|actual) mode =|mModeOwnerPid:"
CALL_COMMAND = ("echo @audio; dumpsys audio | grep -iE '" + CALL_AUDIO_LINES + "'; "
                "echo @policy; dumpsys media.audio_policy | grep 'Phone state:'; "
                "echo @telephony; dumpsys telephony.registry | grep mCallState")
READ_BOUND_MS = 2000
SEND_BOUND_MS = 1000


class Refused(SystemExit):
    """The phone or the step is refused; the message says why, and nothing was sent."""

    def __init__(self, message):
        super().__init__(f"refused: {message}")


def listed_phones(path=LAB_PHONES):
    """The lab phones' file: SERIAL MODEL a line; '#' starts a comment."""
    phones = {}
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            for line in f:
                line = line.split("#", 1)[0].strip()
                if line:
                    serial, _, model = line.partition(" ")
                    phones[serial] = model.strip()
    return phones


def judge_phone(serial, said, qemu, model, phones, serialno=()):
    """Why the phone is refused, or None when it may be used: `said` is what `adb get-serialno` printed, `qemu` the
    qemu properties' values, `model` ro.product.model, `phones` the listed phones, `serialno` the phone's own
    ro.serialno and ro.boot.serialno (adb echoes the serial it was given, so `said` alone proves little: review
    minor 2)."""
    if not serial:
        return "ANDROID_SERIAL is not set; the lab names its phone by its serial, never the only device"
    if ":" in serial or serial.startswith("adb-"):
        return "the transport is over the network (ip:port or mDNS); the lab uses the cable only, no wireless debugging"
    if said != serial:
        return "adb get-serialno names another device than ANDROID_SERIAL"
    if re.fullmatch(r"emulator-\d+", serial):
        return None if "1" in qemu else "an emulator's serial on a device that does not say it is an emulator"
    if serial not in phones:
        return f"the phone is not listed in {LAB_PHONES}"
    if serial not in serialno:
        return "the phone's own ro.serialno is not ANDROID_SERIAL"
    if not phones[serial] or phones[serial] != model:
        return f"the phone's model is not the one listed beside its serial in {LAB_PHONES}"
    return None


class Phone:
    """One checked phone. The serial stays in memory and in the children's environment only."""

    def __init__(self, phones_file=LAB_PHONES):
        serial = os.environ.get("ANDROID_SERIAL", "")
        self.serial = serial
        self.env = dict(os.environ, ANDROID_SERIAL=serial, DATAPAVAN_UI_DUMP=UI_DUMP)
        said = qemu = model = ""
        serialno = ()
        if serial and ":" not in serial:
            said = self._run(["adb", "-s", serial, "get-serialno"], check=False).strip()
            qemu = " ".join(self.getprop(p) for p in ("ro.boot.qemu", "ro.kernel.qemu"))
            model = self.getprop("ro.product.model")
            serialno = tuple(self.getprop(p) for p in ("ro.serialno", "ro.boot.serialno"))
        why = judge_phone(serial, said, qemu.split(), model, listed_phones(phones_file), serialno)
        if why:
            raise Refused(why)
        self.emulator = serial.startswith("emulator-")

    def _run(self, args, check=True, binary=False, timeout=600):
        r = subprocess.run(args, env=self.env, capture_output=True, timeout=timeout, stdin=subprocess.DEVNULL)
        if check and r.returncode != 0:
            raise RuntimeError(f"{' '.join(args[:4])} … failed ({r.returncode}): {r.stderr.decode(errors='replace')[-300:]}")
        return r.stdout if binary else r.stdout.decode(errors="replace").replace("\r", "")

    def adb(self, *args, check=True, binary=False, timeout=600):
        return self._run(["adb", "-s", self.serial, *args], check=check, binary=binary, timeout=timeout)

    def shell(self, command, check=True, timeout=600):
        return self.adb("shell", command, check=check, timeout=timeout)

    def getprop(self, name):
        return self._run(["adb", "-s", self.serial, "shell", "getprop", name], check=False).strip()

    def dump(self, *words, timeout=120):
        """The network part's dump with one lab command (FORMAT.md 2), as lines."""
        command = "dumpsys activity service " + SERVICE + "".join(" " + shlex.quote(w) for w in words)
        return [line.strip() for line in self.shell(command, timeout=timeout).splitlines()]

    def call_reading(self):
        """The call check's reading of the phone now (`call_reading` below), with `took_ms`, the reading's duration,
        and `ended`, the monotonic time it ended. A reading adb could not make counts as unreadable."""
        began = time.monotonic()
        try:
            text = self._run(["adb", "-s", self.serial, "shell", CALL_COMMAND], check=False, timeout=10)
        except subprocess.TimeoutExpired:
            text = ""
        ended = time.monotonic()
        reading = call_reading(*split_call_text(text))
        reading["took_ms"] = round((ended - began) * 1000)
        reading["ended"] = ended
        return reading

    def call_idle(self):
        """True only when the phone is out of any call, by a reading that took at most READ_BOUND_MS."""
        reading = self.call_reading()
        return reading["idle"] and reading["took_ms"] <= READ_BOUND_MS

    def input(self, command, wait=True, what="input"):
        """Sends one input (a key event, am start, pm clear, pm revoke, am force-stop, an uninstall or a tap) at most
        SEND_BOUND_MS after a call check that took at most READ_BOUND_MS. While the phone is in a call, or its state
        cannot be read, it waits, never sends, checking every 10 s and saying why; with wait False it refuses at once."""
        while True:
            reading = self.call_reading()
            why = call_refusal(reading)
            if why is None and (time.monotonic() - reading["ended"]) * 1000 <= SEND_BOUND_MS:
                return self.shell(command)
            why = why or "the input could not follow the reading within its bound"
            if not wait:
                raise Refused(f"{why}: no {what} was sent")
            print(f"waiting: {why}; no {what} is sent", flush=True)
            time.sleep(10)

    def key(self, name):
        return self.input(f"input keyevent {name}", what=f"key {name}")

    def ui_dump(self):
        """A uiautomator dump of the screen, read into memory and deleted from the phone at once; never on disk here."""
        self.shell(f"rm -f {UI_DUMP}; uiautomator dump {UI_DUMP} >/dev/null 2>&1", check=False)
        try:
            return self.adb("exec-out", "cat", UI_DUMP, check=False, binary=True)
        finally:
            self.shell(f"rm -f {UI_DUMP}", check=False)

    def uptime_ms(self):
        """CLOCK_BOOTTIME on the phone, in ms, from /proc/uptime (10 ms steps)."""
        return int(float(self.shell("cat /proc/uptime").split()[0]) * 1000)

    def packages(self):
        return set(re.findall(r"^package:(\S+)", self.shell("pm list packages"), re.M))

    def uids(self):
        """Every UID's package, as `cmd package list packages -U` prints them (`uid_packages`)."""
        return uid_packages(self.shell("cmd package list packages -U"))

    def version_code(self, package):
        m = re.search(r"versionCode=(\d+)", self.shell(f"dumpsys package {shlex.quote(package)}"))
        return int(m.group(1)) if m else None

    def launcher(self, package):
        """The launcher activity, as `cmd package resolve-activity --brief` gives it (audit C-8)."""
        out = self.shell("cmd package resolve-activity --brief -a android.intent.action.MAIN "
                         f"-c android.intent.category.LAUNCHER {shlex.quote(package)}", check=False)
        lines = [line.strip() for line in out.splitlines() if "/" in line]
        if not lines:
            raise Refused(f"{package} has no launcher activity")
        return lines[-1]


# The parsers, on the dumps' text.

def uid_packages(text):
    """UID -> package from `cmd package list packages -U`; a UID several packages share is `shared:UID`, which is not a
    subject of 2b (PREREG-2b section 2): flows.tsv marks its flows so, and the grid leaves it out (review minor 9)."""
    seen = {}
    for pkg, uid in re.findall(r"^package:(\S+) uid:(\d+)", text, re.M):
        seen.setdefault(int(uid), set()).add(pkg)
    return {uid: next(iter(pkgs)) if len(pkgs) == 1 else f"shared:{uid}" for uid, pkgs in seen.items()}


def split_call_text(text):
    """The three parts of CALL_COMMAND's output, (telephony, audio, policy), by its @ markers; a part whose marker is
    missing is empty, and so unreadable."""
    parts, current = {}, None
    for line in text.replace("\r", "").splitlines():
        if line in ("@audio", "@policy", "@telephony"):
            current = line[1:]
            parts[current] = []
        elif current:
            parts[current].append(line)
    return tuple("\n".join(parts.get(k, [])) for k in ("telephony", "audio", "policy"))


MODE_VALUE = re.compile(r"[A-Z][A-Z0-9_]*")


def call_reading(telephony, audio, policy):
    """The call check's rule (the review's R1), on the text of `dumpsys telephony.registry`, `dumpsys audio` and
    `dumpsys media.audio_policy` (whole, or only the lines CALL_COMMAND keeps). The phone is idle only when all hold:
    - the telephony registry prints at least one `mCallState=` line and every one is 0 (1 rings, 2 is off the hook);
    - the audio policy prints at least one `Phone state:` line and every one is AUDIO_MODE_NORMAL;
    - the audio service prints an `Audio mode:` section (Android 12 on) or an `mModeOwnerPid:` line (the A40's Android
      11 prints no section), and in the section every `- Actual mode =` line (at least one) and every `- Requested
      mode =` line is MODE_NORMAL, and every `mModeOwnerPid:` is 0.
    The `Ringer mode:` section's `- mode (internal|external)` lines are the ringer, never the audio mode, and are not
    read. Anything missing, unparsable or different fails closed, so that a VoIP call (MODE_IN_COMMUNICATION, a mode
    owner) with mCallState 0 is a call. Gives each source's reading and `idle`; no other text of the dumps is kept."""
    states = re.findall(r"mCallState=([^\s,]*)", telephony)
    tel_ok = bool(states) and all(s == "0" for s in states)
    phone = [m.group(1) for m in re.finditer(r"Phone state:[ \t]*(\S*)", policy)]
    policy_ok = bool(phone) and all(p == "AUDIO_MODE_NORMAL" for p in phone)
    section, inside, requested, actual, owners = False, False, [], [], []
    for line in audio.replace("\r", "").splitlines():
        text = line.strip()
        if re.fullmatch(r"audio mode:", text, re.I):
            section = inside = True
            continue
        if inside:
            m = re.fullmatch(r"- (requested|actual) mode = (\S*)", text, re.I)
            if m:
                (actual if m.group(1).lower() == "actual" else requested).append(m.group(2).upper())
                continue
            if not text.startswith("- "):
                inside = False
        m = re.fullmatch(r"mModeOwnerPid:[ \t]*(\S*)", text)
        if m:
            owners.append(m.group(1))
    normal = ("MODE_NORMAL", "NORMAL")
    audio_ok = ((section or bool(owners))
                and (not section or (bool(actual) and all(v in normal for v in actual + requested)))
                and all(o == "0" for o in owners))

    def shown(values):
        return [v if MODE_VALUE.fullmatch(v) else "unparsable" for v in values]
    return {
        "idle": tel_ok and policy_ok and audio_ok,
        "telephony": {"ok": tel_ok, "states": [s if s.isdigit() else "unparsable" for s in states]},
        "policy": {"ok": policy_ok, "states": shown(phone)},
        "audio": {"ok": audio_ok, "section": section, "requested": shown(requested), "actual": shown(actual),
                  "owners": ["0" if o == "0" else ("non-zero" if o.isdigit() else "unparsable") for o in owners]},
    }


def call_refusal(reading):
    """Why no input may follow a reading (`Phone.call_reading`), or None: the real reason, for the runner's waiting
    line (review minor 1)."""
    if reading["took_ms"] > READ_BOUND_MS:
        return f"reading the call state took {reading['took_ms']} ms, more than {READ_BOUND_MS} ms"
    if reading["idle"]:
        return None
    busy = [name for name in ("telephony", "policy", "audio") if not reading[name]["ok"]]
    unread = [n for n in busy if not (reading[n].get("states") or reading[n].get("section") or reading[n].get("owners"))]
    if unread:
        return f"the call state could not be read ({', '.join(unread)})"
    return f"the phone is in a call or its call state is not normal ({', '.join(busy)})"


def describe_call_reading(reading):
    """The probe's lines (audit-T-plan K-3): which source said what, how long the reading took, and the verdict;
    nothing of the dumps beyond the values the rule reads."""
    t, p, a = reading["telephony"], reading["policy"], reading["audio"]
    yes = {True: "idle", False: "NOT idle"}
    lines = [f"read in one adb call: dumpsys audio, dumpsys media.audio_policy, dumpsys telephony.registry: "
             f"{reading['took_ms']} ms (bound {READ_BOUND_MS} ms; the input then within {SEND_BOUND_MS} ms)",
             f"telephony.registry: {len(t['states'])} mCallState line(s): {' '.join(t['states']) or '-'}: {yes[t['ok']]}",
             f"media.audio_policy: {len(p['states'])} Phone state line(s): {' '.join(p['states']) or '-'}: {yes[p['ok']]}",
             f"audio: 'Audio mode:' section {'printed' if a['section'] else 'not printed'}; requested "
             f"{' '.join(a['requested']) or '-'}; actual {' '.join(a['actual']) or '-'}; {len(a['owners'])} "
             f"mModeOwnerPid line(s): {' '.join(a['owners']) or '-'}: {yes[a['ok']]}"]
    why = call_refusal(reading)
    lines.append(f"verdict: {'idle: input may be sent' if why is None else why}")
    return lines


def battery(text):
    """`dumpsys battery`: level, whether plugged (AC, USB or wireless), the charge counter, and whether its state is
    simulated (`unplug` or `set` left it stopped)."""
    def field(name):
        m = re.search(rf"^\s*{re.escape(name)}:\s*(\S+)", text, re.M)
        return m.group(1) if m else None
    plugged = any(field(f"{k} powered") == "true" for k in ("AC", "USB", "Wireless", "Dock"))
    counter = field("Charge counter")
    return {"level": int(field("level")) if (field("level") or "").isdigit() else None, "plugged": plugged,
            "charge_counter": int(counter) if counter and counter.lstrip("-").isdigit() else None,
            "simulated": "UPDATES STOPPED" in text}


def display(text):
    """`dumpsys power`: on, off, doze or unknown, from mWakefulness and the display's state."""
    m = re.search(r"mWakefulness=(\w+)", text)
    state = re.search(r"Display Power: state=(\w+)", text)
    if state:
        return {"ON": "on", "OFF": "off", "DOZE": "doze", "DOZE_SUSPEND": "doze", "VR": "on",
                "ON_SUSPEND": "on"}.get(state.group(1).upper(), "unknown")
    if m:
        return {"Awake": "on", "Asleep": "off", "Dozing": "doze", "Dreaming": "on"}.get(m.group(1), "unknown")
    return "unknown"


def deviceidle(text):
    """`dumpsys deviceidle`: the deep and light states, and whether the device counts as charging."""
    def field(name):
        m = re.search(rf"\b{name}=(\S+)", text)
        return m.group(1) if m else "unknown"
    return {"deep": field("mState"), "light": field("mLightState"), "charging": field("mCharging")}


def granted_runtime(text):
    """The runtime permissions `dumpsys package PACKAGE` shows granted, for its first user."""
    granted = set()
    for m in re.finditer(r"^\s*(android\.permission\.[A-Z_]+): granted=true", text, re.M):
        granted.add(m.group(1))
    return granted


def requested(text):
    """The permissions the package requests, from its `requested permissions:` section."""
    m = re.search(r"requested permissions:\n((?:\s+\S+\n)+)", text)
    return {line.strip().split(":")[0] for line in m.group(1).splitlines()} if m else set()


def stopped(text):
    """Whether the package is in the stopped state (never launched since install, or force-stopped)."""
    m = re.search(r"\bstopped=(true|false)", text)
    return None if not m else m.group(1) == "true"


def connectivity_vpn_owners(text):
    """The owner UIDs of the VPN networks `dumpsys connectivity` lists."""
    # The same reading as scripts/smoke-network.sh and verify-network-release.sh, which the shards run on API 35 and
    # older: a network's line names its type as `ni{VPN ` (Android 12 and later) or `ni{[type: VPN` (11 and before),
    # and its owner as `OwnerUid: N `.
    owners = set()
    for line in text.splitlines():
        if re.search(r"ni\{(VPN |\[type: VPN)", line):
            m = re.search(r"OwnerUid: (\d+) ", line + " ")
            if m:
                owners.add(int(m.group(1)))
    return owners


def batterystats(text, uid=None):
    """The named numbers of `dumpsys batterystats` (audit C-11; the raw text, which can name sync accounts, is never
    kept): the capacity and the computed and actual drain in mAh, and the CPU time of the UID (ms), where printed."""
    out = {}
    m = re.search(r"Capacity: ([\d.]+), Computed drain: ([\d.]+), actual drain: ([\d.]+)(?:-([\d.]+))?", text)
    if m:
        out["capacity_mah"] = float(m.group(1))
        out["computed_drain_mah"] = float(m.group(2))
        out["actual_drain_mah"] = [float(m.group(3)), float(m.group(4) or m.group(3))]
    if uid is not None:
        name = f"u0a{uid - 10000}" if uid >= 10000 else str(uid)
        section = re.search(rf"^  {re.escape(name)}:\n((?:    .*\n)+)", text, re.M)
        if section:
            cpu = re.search(r"Total cpu time: u=([\dhms ]+?) s=([\dhms ]+?)\s", section.group(1) + " ")
            if cpu:
                out["cpu_ms"] = duration_ms(cpu.group(1)) + duration_ms(cpu.group(2))
    return out


def duration_ms(text):
    """batterystats' durations, as 1h 2m 3s 456ms, in ms."""
    total = 0
    for value, unit in re.findall(r"(\d+)(ms|h|m|s)", text):
        total += int(value) * {"h": 3_600_000, "m": 60_000, "s": 1000, "ms": 1}[unit]
    return total


# The consent platforms whose views a first screen may show (audit C-3), by resource-id package or class name prefix.
CMP_PREFIXES = ("com.google.android.ump", "com.google.android.gms.ads.consent", "com.onetrust", "io.didomi",
                "com.usercentrics", "com.sourcepoint", "com.consentmanager", "com.iabtcf", "com.cookiebot",
                "net.consentmanager", "com.quantcast.choice", "com.appconsent", "com.liveramp")


def first_screen(xml_text, package):
    """What the first screen shows, read from a uiautomator dump and never its text (audit C-3): the resource-id
    packages and the class names present, the consent platforms matched, and whether a window of another package is
    on top. A dump that cannot be read gives 'first screen unknown'."""
    try:
        root = ET.fromstring(xml_text)
    except ET.ParseError:
        return {"verdict": "first screen unknown", "cmp": [], "id_packages": [], "classes": []}
    ids, classes, packages = set(), set(), set()
    for node in root.iter("node"):
        rid = node.get("resource-id") or ""
        if ":id/" in rid:
            ids.add(rid.split(":id/")[0])
        if node.get("class"):
            classes.add(node.get("class"))
        if node.get("package"):
            packages.add(node.get("package"))
    cmp = sorted({p for p in CMP_PREFIXES for x in ids | classes if x.startswith(p)})
    other = sorted(p for p in packages if p != package)
    verdict = "stopped at consent" if cmp else "first screen unknown"
    return {"verdict": verdict, "cmp": cmp, "id_packages": sorted(ids), "classes": sorted(classes),
            "other_window": bool(other)}
