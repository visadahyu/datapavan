# SPDX-License-Identifier: Apache-2.0
"""The phone, for the real-apps lab's tools: which one, how input reaches it, and how its dumps are read.

Which phone (audit C-6): ANDROID_SERIAL must be set (never "the only device"), `adb get-serialno` must say the same,
the transport must not be ip:port (no wireless debugging, audit 6.1), and the device is either an emulator that says
so (emulator-N with the qemu property) or a phone listed with its model in ~/.config/datapavan/lab-phones, outside
every repository. No serial is ever written into a file the tools keep; every child gets the serial in its
environment, the sourced adb-ui.sh helpers included.

Input (audit C1): every key event, `am start`, `pm clear` and tap goes through `Phone.input`, which runs adb-ui.sh's
call_idle first and sends nothing when the phone is in a call or its state cannot be read.

The parsers below take the dumps' text, so that the tests can feed them synthetic dumps.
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
APP = "org.visadahyu.datapavan.advanced"
SERVICE = f"{APP}/org.visadahyu.datapavan.network.NetworkVpnService"
# The lab's files, under the app's noBackupFilesDir, as run-as reads them from the app's data folder (FORMAT.md 2).
LAB_DIR = "files/../no_backup/lab"
UI_DUMP = "/sdcard/datapavan-ui.xml"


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


def judge_phone(serial, said, qemu, model, phones):
    """Why the phone is refused, or None when it may be used: `said` is what `adb get-serialno` printed, `qemu` the
    qemu properties' values, `model` ro.product.model, `phones` the listed phones."""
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
    if not phones[serial] or phones[serial] != model:
        return f"the phone's model is not the one listed beside its serial in {LAB_PHONES}"
    return None


class Phone:
    """One checked phone. The serial stays in memory and in the children's environment only."""

    def __init__(self, phones_file=LAB_PHONES):
        serial = os.environ.get("ANDROID_SERIAL", "")
        self.serial = serial
        self.env = dict(os.environ, ANDROID_SERIAL=serial)
        said = qemu = model = ""
        if serial and ":" not in serial:
            said = self._run(["adb", "-s", serial, "get-serialno"], check=False).strip()
            qemu = " ".join(self.getprop(p) for p in ("ro.boot.qemu", "ro.kernel.qemu"))
            model = self.getprop("ro.product.model")
        why = judge_phone(serial, said, qemu.split(), model, listed_phones(phones_file))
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

    def call_idle(self):
        """adb-ui.sh's call_idle, with this phone's serial: True only when the phone is out of any call."""
        r = subprocess.run(["bash", "-c", f". {shlex.quote(ADB_UI)}; call_idle"], env=self.env, capture_output=True,
                           text=True, stdin=subprocess.DEVNULL)
        return r.returncode == 0

    def input(self, command, wait=True, what="input"):
        """Sends one input (a key event, am start, pm clear or tap) within a second after the call check. While the
        phone is in a call it waits, never sends, checking every 10 s; with wait False it refuses at once."""
        while True:
            began = time.monotonic()
            if self.call_idle() and time.monotonic() - began < 1.0:
                return self.shell(command)
            if not wait:
                raise Refused(f"the phone is in a call or its call state could not be read: no {what} was sent")
            print(f"waiting: the phone is in a call or its call state cannot be read; no {what} is sent", flush=True)
            time.sleep(10)

    def key(self, name):
        return self.input(f"input keyevent {name}", what=f"key {name}")

    def ui_dump(self):
        """A uiautomator dump of the screen, read into memory and deleted from the phone at once; never on disk here."""
        self.shell(f"rm -f {UI_DUMP}; uiautomator dump {UI_DUMP} >/dev/null 2>&1", check=False)
        try:
            return self.adb("exec-out", "cat", UI_DUMP, check=False)
        finally:
            self.shell(f"rm -f {UI_DUMP}", check=False)

    def uptime_ms(self):
        """CLOCK_BOOTTIME on the phone, in ms, from /proc/uptime (10 ms steps)."""
        return int(float(self.shell("cat /proc/uptime").split()[0]) * 1000)

    def packages(self):
        return set(re.findall(r"^package:(\S+)", self.shell("pm list packages"), re.M))

    def uids(self):
        """Every package's UID, as `cmd package list packages -U` prints them."""
        out = {}
        for pkg, uid in re.findall(r"^package:(\S+) uid:(\d+)", self.shell("cmd package list packages -U"), re.M):
            out.setdefault(int(uid), pkg)
        return out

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
    owners = set()
    for line in text.splitlines():
        if "VPN" in line and "NetworkAgentInfo" in line:
            m = re.search(r"OwnerUid: (\d+)", line)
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
