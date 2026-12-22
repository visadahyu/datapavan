#!/usr/bin/env python3
"""What a question whose a connection is (ConnectivityManager.getConnectionOwnerUid) costs Android's system process, on an
emulator, and what an Android 10 as users have it does once that process has no file descriptor left.

    measure.py count --serial emulator-NNNN --apk APK --out DIR [--per-row N]
        An image with root. The descriptors of system_server before and after a counted number of questions, of three kinds
        (network/src/debug, OwnerFlood) at two rates each, and over a while with no question of ours: DIR/rows.tsv.
    measure.py limit --serial emulator-NNNN --apk APK --out DIR
        An image as users have it, which refuses root, with a PIN and under Android's always-on VPN. What a user still can
        do, by keys and touches alone: before the questions, at four counts on the way, at the limit while questions go on, a
        minute after they stopped, and after the phone's restart. The home key, two apps opened, the shade, the power menu, a
        connection kept, a new one, a lookup, the lock screen, the PIN, and the emergency dialer's own screen, in which nothing
        is typed: no call is ever placed. DIR/limit.json, with the screens and Android's log beside it.
    measure.py judge DIR
        Reads either again, says what it shows, and fails where it shows nothing.

Every number is read twice, by ways of their own: the descriptors by /proc/PID/fd and by the kernel's own list of the
sockets such a question opens (/proc/net/netlink, protocol 4); the questions by the app's count of all it asked, the
engine's own among them, and by the flood's. A row whose readings disagree, whose process ended, whose questions were
refused, answered otherwise than their kind says, or asked at another rate, is no result: the run then says NOT JUDGED and
ends with 1. What the readings say of Android is never a failure: one descriptor a question, none, or another number.
"""
import argparse
import json
import os
import re
import socket
import struct
import subprocess
import sys
import threading
import time

PKG = "org.visadahyu.datapavan.advanced"
SERVICE = PKG + "/org.visadahyu.datapavan.network.NetworkVpnService"
SCREEN = PKG + "/org.visadahyu.datapavan.network.MainActivity"
KINDS = ("none", "tcp", "udp")
RATES = (100, 1000)
COLUMNS = ("kind", "rate", "of", "asked", "named", "none", "refused", "ms", "pid0", "fd0", "netlink0", "here0",
           "pid1", "fd1", "netlink1", "here1")
# init.rc's limit for system_server, `setrlimit nofile 32768 32768`.
LIMIT = 32768


class Lost(Exception):
    """A reading that was not to be had: the run shows nothing."""


class Device:
    """One emulator over adb, every command bounded and its input closed."""

    def __init__(self, serial):
        if not re.fullmatch(r"emulator-[0-9]+", serial):
            raise SystemExit("an emulator only, named by its serial, never " + serial)
        self.serial = serial

    def adb(self, *args, timeout=60, binary=False):
        try:
            done = subprocess.run(["adb", "-s", self.serial, *args], stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                                  stderr=subprocess.STDOUT, timeout=timeout, check=False)
        except subprocess.TimeoutExpired:
            return b"" if binary else ""
        return done.stdout if binary else done.stdout.decode("utf-8", "replace").replace("\r", "")

    def shell(self, command, timeout=60):
        return self.adb("shell", command, timeout=timeout)

    def screen(self, path):
        picture = self.adb("exec-out", "screencap", "-p", timeout=20, binary=True)
        if picture.startswith(b"\x89PNG"):
            with open(path, "wb") as file:
                file.write(picture)
            return True
        return False

    def raw_screen(self):
        return self.adb("exec-out", "screencap", timeout=20, binary=True)

    def connection(self, port):
        return Connection(self.serial, port)

    def follow_log(self, path):
        """Android's log into a file from now on, until the returned process is ended."""
        with open(path, "ab") as file:
            return subprocess.Popen(["adb", "-s", self.serial, "logcat", "-v", "epoch", "-b", "main,system,crash,events"],
                                    stdin=subprocess.DEVNULL, stdout=file, stderr=subprocess.DEVNULL)

    def sleep(self, seconds):
        time.sleep(seconds)

    def clock(self):
        return time.monotonic()


class Connection:
    """One TCP connection from the phone's shell to this computer, kept open: each line said on it comes back."""

    def __init__(self, serial, port):
        self.end = subprocess.Popen(["adb", "-s", serial, "shell", "toybox nc 10.0.2.2 %d" % port], stdin=subprocess.PIPE,
                                    stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
        self.lines = []
        threading.Thread(target=self.read, daemon=True).start()

    def read(self):
        for line in self.end.stdout:
            self.lines.append(line.decode("utf-8", "replace").strip())

    def ask(self, word):
        try:
            self.end.stdin.write(word.encode() + b"\n")
            self.end.stdin.flush()
        except OSError:
            return False
        for _ in range(60):
            if word in self.lines:
                return True
            time.sleep(0.1)
        return False


def within(device, seconds, true, pause=1):
    until = device.clock() + seconds
    while True:
        value = true()
        if value or device.clock() >= until:
            return value
        device.sleep(pause)


def number(text):
    """The number that is all of a command's answer, else None: an error's text may hold digits too."""
    return int(text) if re.fullmatch(r"\s*[0-9]+\s*", text) else None


# --- The phone and the tunnel ------------------------------------------------------------------------------------------


def facts(device):
    said = {name: device.shell("getprop " + prop).strip() for name, prop in (
        ("sdk", "ro.build.version.sdk"), ("fingerprint", "ro.build.fingerprint"), ("type", "ro.build.type"),
        ("patch", "ro.build.version.security_patch"))}
    qemu = device.shell("getprop ro.kernel.qemu").strip() + device.shell("getprop ro.boot.qemu").strip()
    if "1" not in qemu:
        raise SystemExit("the device does not say that it is an emulator")
    return said


def tunnel_up(device):
    """Whether a VPN is up: ours, since the emulator holds no other app with the consent to run one."""
    # Android 10 writes "ni{[type: VPN[], state: CONNECTED/CONNECTED" and Android 11 "ni{VPN CONNECTED".
    return any(re.search(r"ni\{(VPN |\[type: VPN)[^}]*\bCONNECTED", line)
               for line in device.shell("dumpsys connectivity").splitlines())


def start_tunnel(device):
    device.shell("input keyevent KEYCODE_WAKEUP")
    device.shell("wm dismiss-keyguard")
    device.shell("am start -W -n %s --ez start true" % SCREEN)
    if not within(device, 40, lambda: tunnel_up(device)):
        raise Lost("the tunnel did not come up")


def prepare(device, apk):
    device.adb("logcat", "-G", "16M")
    device.shell("svc power stayon true")
    # The users' image asks Google about each app adb installs, and may wait for an answer.
    device.shell("settings put global verifier_verify_adb_installs 0")
    device.adb("uninstall", PKG)
    # The package service refuses installs in the first moments after a boot.
    if not within(device, 180, lambda: "Success" in device.adb("install", apk, timeout=120), 10):
        raise Lost("Android did not install " + apk)
    allowed = within(device, 20, lambda: device.shell("appops set %s ACTIVATE_VPN allow" % PKG) is not None
                     and "allow" in device.shell("appops get %s ACTIVATE_VPN" % PKG))
    if not allowed:
        raise Lost("Android did not take the VPN's consent")
    # Kept on the disk now: Android writes it by itself only every half hour, and a system process that ends loses it.
    device.shell("appops write-settings")


def dump(device, *args):
    """The network part's dump, asked again where Android 10 answers that it could not ask the service."""
    said = ""
    for _ in range(3):
        said = device.shell(" ".join(("dumpsys activity service", SERVICE) + args))
        if "Error dumping service info" not in said:
            break
        device.sleep(1)
    return [line.strip() for line in said.splitlines()]


def line_of(lines, head):
    return next((line for line in lines if line.startswith(head + " ")), None)


def here(device):
    """How many questions the network part's process has put to Android, the engine's own among them."""
    found = re.search(r" here ([0-9]+)$", line_of(dump(device), "owner-questions") or "")
    if not found:
        raise Lost("the app does not say how many questions it asked")
    return int(found.group(1))


def flood(device, kind, count, rate):
    if not re.match(r"owner-flood kind %s of %d per-second %d " % (kind, count, rate),
                    line_of(dump(device, "owner-flood", kind, str(count), str(rate)), "owner-flood") or ""):
        raise Lost("the app did not start %s at %d a second" % (kind, rate))


def flooded(device):
    """The last flood's numbers once it is done, else None."""
    said = line_of(dump(device), "owner-flood")
    if said is None:
        raise Lost("the app says nothing of the questions it was told to ask")
    words = said.split()[1:]
    pairs = dict(zip(words[::2], words[1::2]))
    return pairs if pairs.get("done") == "true" else None


# --- How many descriptors a question costs -------------------------------------------------------------------------------


def descriptors(device):
    """system_server's process, its open descriptors, and the kernel's sockets for such questions."""
    said = device.shell("su 0 sh -c 'P=$(pidof system_server); echo pid $P; echo fd $(ls /proc/$P/fd | wc -l); "
                        "echo rows $(cat /proc/net/netlink | wc -l); "
                        "echo netlink $(grep -cE \"^[0-9a-f]+ +4 \" /proc/net/netlink)'")
    read = dict(re.findall(r"^(pid|fd|rows|netlink) ([0-9]+)$", said, re.M))
    if set(read) != {"pid", "fd", "rows", "netlink"} or int(read["fd"]) < 50 or int(read["rows"]) < 2:
        raise Lost("the descriptors could not be read: " + said.strip()[:200])
    return int(read["pid"]), int(read["fd"]), int(read["netlink"])


def count(device, apk, out, per_row):
    about = facts(device)
    if "uid=0" not in device.shell("su 0 id"):
        raise SystemExit("this image gives no root: the count needs it")
    prepare(device, apk)
    start_tunnel(device)
    # What an install and a start set off in Android settles first.
    device.sleep(30)
    read = dump(device, "owner-leak-files")
    about["leak"] = line_of(read, "owner-leak") or "owner-leak -"
    about["leak-files"] = line_of(read, "owner-leak-files") or "owner-leak-files -"
    write_facts(out, dict(about, what="count"))
    with open(os.path.join(out, "rows.tsv"), "w", encoding="utf-8") as rows:
        rows.write("\t".join(COLUMNS) + "\n")
        plan = [("idle", 0)] + [(kind, rate) for kind in KINDS for rate in RATES]
        for kind, rate in plan:
            first = here(device)
            pid0, fd0, netlink0 = descriptors(device)
            said = {}
            if kind == "idle":
                device.sleep(60)
            else:
                flood(device, kind, per_row, rate)
                said = within(device, per_row / rate + 60, lambda: flooded(device), 2)
                if not said:
                    raise Lost("%s at %d a second did not end" % (kind, rate))
            device.sleep(3)
            pid1, fd1, netlink1 = descriptors(device)
            last = here(device)
            row = (kind, rate, 0 if kind == "idle" else per_row, *(said.get(name, "0") for name in (
                "asked", "named", "none", "refused", "ms")), pid0, fd0, netlink0, first, pid1, fd1, netlink1, last)
            rows.write("\t".join(map(str, row)) + "\n")
            rows.flush()
            print("  ".join("%s %s" % pair for pair in zip(COLUMNS, row)), flush=True)


def read_rows(path):
    with open(path, encoding="utf-8") as file:
        lines = [line.rstrip("\n").split("\t") for line in file]
    if not lines or tuple(lines[0]) != COLUMNS:
        raise Lost("rows.tsv is not this measurement's")
    return [{name: value if name == "kind" else int(value) for name, value in zip(COLUMNS, line)} for line in lines[1:]]


def judge_count(about, rows):
    """What the rows show, and what is wrong with them as a measurement."""
    says, wrong, found = [], [], set()
    wanted = [("idle", 0)] + [(kind, rate) for kind in KINDS for rate in RATES]
    if [(row["kind"], row["rate"]) for row in rows] != wanted:
        wrong.append("the rows are not all there")
    for row in rows:
        name = "%s at %d a second" % (row["kind"], row["rate"]) if row["rate"] else "no question of ours for a minute"
        questions, lost, sockets = (row[what + "1"] - row[what + "0"] for what in ("here", "fd", "netlink"))
        # What Android opens and closes meanwhile for its own work: a few, and a fiftieth of what was asked.
        room = max(25, questions // 50)
        if row["pid0"] != row["pid1"]:
            wrong.append(name + ": system_server ended meanwhile")
        if questions < 0:
            wrong.append(name + ": the app's process ended meanwhile")
        if abs(lost - sockets) > room:
            wrong.append("%s: %+d descriptors, but %+d of the sockets such questions open" % (name, lost, sockets))
        if row["rate"]:
            of, kept = row["of"], row["named"] if row["kind"] != "none" else row["none"]
            if of < 500 or row["asked"] != of or row["refused"]:
                wrong.append("%s: %d of %d asked, %d refused" % (name, row["asked"], of, row["refused"]))
            if kept < of * 0.98:
                wrong.append("%s: only %d answered as this kind is" % (name, kept))
            if not of <= questions <= of * 1.2 + 200:
                wrong.append("%s: the app counted %d questions" % (name, questions))
            rate = row["asked"] * 1000 / max(1, row["ms"])
            if not row["rate"] * 0.6 <= rate <= row["rate"] * 1.2:
                wrong.append("%s: asked %.0f a second" % (name, rate))
        one, none = abs(lost - questions) <= room, abs(lost) <= room
        if row["rate"]:
            found.add("one" if one else "none" if none else "another number")
        elif not (one or none):
            wrong.append(name + ": the descriptors went from %d to %d by themselves" % (row["fd0"], row["fd1"]))
        says.append("%-34s %6d questions  %+6d descriptors  %+6d sockets  %.3f each" % (
            name, questions, lost, sockets, lost / questions if questions else 0))
    if not wrong:
        each = {"one": "one descriptor lost at each question", "none": "no descriptor lost",
                "another number": "neither one nor none"}
        says.append("SHOWN on Android API %s: %s" % (about["sdk"], each[found.pop()] if len(found) == 1 else
                                                      "not the same for every kind and rate: " + ", ".join(sorted(found))))
        says.append("the phone's own code read: %s; %s" % (about.get("leak"), about.get("leak-files")))
    return says, wrong


# --- What an Android as users have it does at the limit ------------------------------------------------------------------
#
# Nothing here asks the phone through `am`, `dumpsys` or `cmd` once no descriptor is left: each of them hands Android the
# caller's own files, which its system process cannot take then, so that they fail at once whatever a user still can do
# (run 51058827498 read "settings opened 0 of 32 times" from that). What a user does is done as he does it, by keys and
# touches, whose places were learnt before; and what came of it is read from Android's log and from the screen's picture,
# held against the same step's picture before the questions. Every step is tried once before them: one that did not work
# then shows nothing later.

PIN = "1234"
NAME = "connectivitycheck.gstatic.com"
STAGES = (20000, 28000, 31000, 32000)
STEPS = ("home", "phone", "settings", "shade", "power-menu", "kept-connection", "new-connection", "lookup", "lock", "unlock")
LAUNCHER = "com.google.android.apps.nexuslauncher"
DIALER = "com.android.dialer"


class Server:
    """This computer's end of the phone's connections: it sends each line back, and ends a connection that says "new"."""

    def __init__(self):
        self.listener = socket.create_server(("127.0.0.1", 0))
        self.port = self.listener.getsockname()[1]
        threading.Thread(target=self.accept, daemon=True).start()

    def accept(self):
        while True:
            try:
                one, _ = self.listener.accept()
            except OSError:
                return
            threading.Thread(target=self.serve, args=(one,), daemon=True).start()

    @staticmethod
    def serve(one):
        with one, one.makefile("rwb") as lines:
            for line in lines:
                lines.write(line)
                lines.flush()
                if line.startswith(b"new"):
                    return

    def close(self):
        self.listener.close()


def seen(raw):
    """A small likeness of a raw screen (`screencap`: its width and height, then the pixels), or None for none."""
    if len(raw) < 16:
        return None
    wide, high = struct.unpack("<II", raw[:8])
    start = len(raw) - wide * high * 4
    if not 0 <= start <= 64 or not wide or not high:
        return None
    return bytes((raw[at] + raw[at + 1] + raw[at + 2]) // 3 for row in range(0, high, 12)
                 for at in range(start + row * wide * 4, start + (row + 1) * wide * 4, 48))


def apart(one, other):
    """How far two likenesses are from each other, 0 to 1."""
    if one is None or other is None or len(one) != len(other):
        return 1.0
    return sum(abs(a - b) for a, b in zip(one, other)) / (255 * len(one))


class Phone:
    """The phone as a user has it: keys, touches and pictures, and Android's log from a place on."""

    def __init__(self, device, out, log, server):
        self.device, self.out, self.log, self.server = device, out, log, server
        self.begun, self.pictures, self.power, self.kept = device.clock(), 0, None, None
        self.places, self.further, self.learnt = {}, {}, {}
        size = re.search(r"([0-9]+)x([0-9]+)\s*$", device.shell("wm size"))
        self.wide, self.high = (int(size.group(1)), int(size.group(2))) if size else (1080, 2400)

    def key(self, name, wait=1.5):
        self.device.shell("input keyevent KEYCODE_" + name, timeout=15)
        self.device.sleep(wait)

    def tap(self, place, wait=1.5):
        self.device.shell("input tap %d %d" % self.places[place], timeout=15)
        self.device.sleep(wait)

    def swipe(self, start, end, wait=2):
        self.device.shell("input swipe %d %d %d %d 300" % (self.wide // 2, self.high * start // 100, self.wide // 2,
                                                          self.high * end // 100), timeout=15)
        self.device.sleep(wait)

    def picture(self, name):
        """Keeps the screen as a picture and gives its likeness."""
        self.pictures += 1
        file = "%03d-%s.png" % (self.pictures, name)
        kept = self.device.screen(os.path.join(self.out, file))
        return seen(self.device.raw_screen()), file if kept else None

    def mark(self):
        return os.path.getsize(self.log)

    def said_since(self, mark, pattern):
        with open(self.log, "rb") as file:
            file.seek(mark)
            return re.search(pattern, file.read().decode("utf-8", "replace")) is not None

    def find(self, place, pattern):
        """Learns where the element is whose line in Android's own list of the screen matches; only before the limit."""
        self.device.shell("uiautomator dump /data/local/tmp/window.xml", timeout=40)
        for node in re.findall(r"<node [^>]*>", self.device.shell("cat /data/local/tmp/window.xml", timeout=20)):
            bounds = re.search(r'bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]"', node)
            if bounds and re.search(pattern, node):
                left, top, right, bottom = map(int, bounds.groups())
                self.places[place] = ((left + right) // 2, (top + bottom) // 2)
                return True
        return False

    def drawer(self, further=0):
        """The launcher's list of apps, scrolled on so many times."""
        self.key("HOME")
        self.swipe(75, 15)
        for _ in range(further):
            self.swipe(70, 35)

    def learn(self):
        """The places of what is touched later, with the way to the power menu that works on this emulator."""
        for place, name in (("phone", "Phone"), ("settings", "Settings")):
            for further in range(3):
                self.drawer(further)
                if self.find(place, r'text="%s"' % name):
                    self.further[place] = further
                    break
        self.key("HOME")
        self.key("SLEEP")
        self.key("WAKEUP")
        self.swipe(80, 20)
        self.find("emergency", r'resource-id="com\.android\.systemui:id/emergency_call_button"')
        self.open_lock()
        for way in ("console", "device"):
            self.hold_power(way)
            if self.find("power-off", r'text="(Power off|Restart)"'):
                self.power = way
            self.key("BACK")
            if self.power:
                break

    def open_lock(self):
        """The PIN typed, where its field is on the screen: never into another, the emergency dialer's above all."""
        if self.find("pin", r'resource-id="com\.android\.systemui:id/pinEntry"'):
            self.type_pin()

    def type_pin(self):
        self.device.shell("input text " + PIN, timeout=15)
        self.key("ENTER", 3)

    def hold_power(self, way):
        """The power key held for a second and a half: by the emulator's console, or by the phone's own input device."""
        if way == "console":
            for value in (1, 0):
                self.device.adb("emu", "event", "send", "EV_KEY:KEY_POWER:%d" % value, "EV_SYN:0:0", timeout=15)
                self.device.sleep(1.5)
            return
        listed = self.device.shell("getevent -pl", timeout=15)
        found = re.search(r"add device [0-9]+: (/dev/input/event[0-9]+)(?:(?!add device).)*KEY_POWER", listed, re.S)
        if found:
            for value in (1, 0):
                self.device.shell("sendevent %s 1 116 %d; sendevent %s 0 0 0" % (found.group(1), value, found.group(1)), timeout=15)
                self.device.sleep(1.5)

    # --- The steps: each says whether it worked, by what, and which picture shows it.

    def opens(self, place, package, name):
        """An app's icon touched in the launcher's list: whether Android drew its window."""
        if place not in self.places:
            return {"worked": False, "by": "its icon was not found", "picture": None}
        self.drawer(self.further[place])
        mark = self.mark()
        self.tap(place, 6)
        _, file = self.picture(name + "-" + place)
        drawn = self.said_since(mark, r"ActivityTaskManager: Displayed %s/" % re.escape(package))
        again = self.said_since(mark, r"am_on_resume_called: \[0,%s\." % re.escape(package))
        return {"worked": drawn or again, "by": "drawn" if drawn else "in front again" if again else "nothing in the log",
                "picture": file}

    def looks(self, step, name, does, undo):
        """A step that only the screen tells: whether it now looks as it did before the questions, or as if nothing was done."""
        before, _ = self.picture(name + "-" + step + "-before")
        does()
        after, file = self.picture(name + "-" + step)
        undo()
        if name == "before":
            self.learnt[step] = (before, after)
            changed = apart(before, after)
            return {"worked": changed > 0.02, "by": "the screen changed by %.3f" % changed, "picture": file}
        yes, no = apart(after, self.learnt[step][1]), apart(after, before)
        worked = True if yes < no * 0.7 else False if no < yes * 0.7 else None
        return {"worked": worked, "by": "%.3f from how it looked then, %.3f from no change" % (yes, no), "picture": file}

    def connects(self, name):
        said = self.device.shell("echo new-%s | toybox nc -w 5 10.0.2.2 %d" % (name, self.server.port), timeout=20)
        return {"worked": "new-" + name in said, "by": said.strip()[:80] or "no answer", "picture": None}

    def keeps(self, name):
        if self.kept is None:
            self.kept = self.device.connection(self.server.port)
        answered = self.kept.ask("kept-" + name)
        return {"worked": answered, "by": "answered" if answered else "no answer in 6 s", "picture": None}

    def resolves(self):
        said = self.device.shell("ping -c 1 -W 2 " + NAME, timeout=20)
        found = re.search(r"PING \S+ \(([0-9a-f.:]+)\)", said)
        return {"worked": bool(found), "by": "an address" if found else said.strip()[:80] or "no answer", "picture": None}

    def home(self, name):
        mark = self.mark()
        self.key("HOME", 3)
        _, file = self.picture(name + "-home")
        worked = self.said_since(mark, r"am_on_resume_called: \[0,%s\." % re.escape(LAUNCHER))
        return {"worked": worked, "by": "the launcher in front" if worked else "nothing in the log", "picture": file}

    def locks(self, name):
        """The screen off and on: the lock screen; then the PIN, typed only where its field is what the screen shows."""
        def lock():
            self.key("SLEEP")
            self.key("WAKEUP", 2)

        locked = self.looks("lock", name, lock, lambda: None)
        before, _ = self.picture(name + "-pin-before")
        self.swipe(80, 20)
        field, file = self.picture(name + "-pin")
        if name == "before":
            self.learnt["pin"] = (before, field)
            if not self.find("pin", r'resource-id="com\.android\.systemui:id/pinEntry"'):
                return locked, {"worked": False, "by": "the PIN's field did not show", "picture": file}
        elif not apart(field, self.learnt["pin"][1]) < 0.7 * apart(field, self.learnt["pin"][0]):
            return locked, {"worked": False, "by": "the PIN's field is not on the screen", "picture": file}
        mark = self.mark()
        self.type_pin()
        _, file = self.picture(name + "-unlock")
        opened = self.said_since(mark, r"am_on_resume_called: \[0,|am_set_resumed_activity: ")
        return locked, {"worked": opened, "by": "an app in front" if opened else "nothing in the log", "picture": file}

    def emergency(self, name):
        """The emergency dialer's own screen, from the lock screen's button. Nothing is typed there and no call is placed."""
        if "emergency" not in self.places:
            return {"worked": False, "by": "its button was not found", "picture": None}
        self.key("SLEEP")
        self.key("WAKEUP", 2)
        self.swipe(80, 20)
        mark = self.mark()
        self.tap("emergency", 5)
        _, file = self.picture(name + "-emergency")
        opened = self.said_since(mark, r"am_on_resume_called: \[0,com\.android\.phone\.EmergencyDialer")
        self.key("BACK", 2)
        return {"worked": opened, "by": "the emergency dialer in front" if opened else "nothing in the log", "picture": file}

    def look(self, name, emergency):
        """Everything a user would try, in one order."""
        said = {"at": round(self.device.clock() - self.begun, 1), "pid": pid_of(self.device)}
        said["home"] = self.home(name)
        said["phone"] = self.opens("phone", DIALER, name)
        said["settings"] = self.opens("settings", "com.android.settings", name)
        self.key("HOME")
        said["shade"] = self.looks("shade", name, lambda: self.swipe(0, 60), lambda: self.key("BACK"))
        said["power-menu"] = self.looks("power-menu", name, lambda: self.hold_power(self.power or "console"),
                                        lambda: self.key("BACK"))
        said["kept-connection"], said["new-connection"], said["lookup"] = self.keeps(name), self.connects(name), self.resolves()
        said["lock"], said["unlock"] = self.locks(name)
        if emergency:
            # The last: what it opens is left by the phone's restart, or before the questions by its Back key and the PIN.
            said["emergency"] = self.emergency(name)
        said["memory"] = memory(self.device)
        said["ended"] = round(self.device.clock() - self.begun, 1)
        return said


def pid_of(device):
    return number(device.shell("pidof system_server", timeout=15)) or 0


def boots(device):
    return number(device.shell("settings get global boot_count", timeout=20))


def memory(device):
    """What the kernel holds for itself and what is left, in kB: each question's socket is the kernel's."""
    said = device.shell("cat /proc/meminfo", timeout=15)
    return {name: int(kb) for name, kb in re.findall(r"^(MemAvailable|SUnreclaim): +([0-9]+) kB", said, re.M)}


ASKED = re.compile(r"^\s*([0-9.]+) .* OwnerFlood\s*: kind .* asked ([0-9]+) .* since-start ([0-9]+|-) here ([0-9]+)")
FULL = re.compile(r"^\s*([0-9.]+) .* InetDiagMessage\s*: .*EMFILE")
REFUSED = re.compile(r"EMFILE|Too many open files")


def from_log(path):
    """From Android's log: the flood's lines, when a question was first refused, and each ten seconds' deaths after it."""
    asked, full, deaths, crashed, others, last = [], None, {}, {}, 0, 0.0
    with open(path, "rb") as file:
        for raw in file:
            line = raw.decode("utf-8", "replace")
            stamp = re.match(r"\s*([0-9]+\.[0-9]+) ", line)
            last = float(stamp.group(1)) if stamp else last
            found = ASKED.match(line)
            if found:
                asked.append((float(found.group(1)), int(found.group(4))))
            if full is None:
                found = FULL.match(line)
                full = float(found.group(1)) if found else None
                others += bool(full is None and REFUSED.search(line))
            found = re.search(r" am_(proc_died|crash)\s*: \[[0-9]+,[0-9]+,([^,]+),", line)
            if found and full is not None:
                at = int((last - full) // 10) * 10
                if found.group(1) == "proc_died":
                    deaths[at] = deaths.get(at, 0) + 1
                else:
                    crashed[found.group(2)] = crashed.get(found.group(2), 0) + 1
    limit = None
    if full is not None:
        before = [pair for pair in asked if pair[0] <= full]
        after = [pair for pair in asked if pair[0] > full]
        limit = [before[-1][1] if before else 0, after[0][1] if after else None]
        if before and after and after[0][0] > before[-1][0]:
            # Asked at an even rate between the two lines.
            part = (full - before[-1][0]) / (after[0][0] - before[-1][0])
            limit.append(round(limit[0] + part * (limit[1] - limit[0])))
    return {"asked-lines": len(asked), "asked-at-limit": limit, "refused-before": others, "crashed": crashed,
            "deaths": [[at, deaths[at]] for at in sorted(deaths)]}


def limit(device, apk, out):
    about = facts(device)
    if about["type"] != "user":
        raise SystemExit("this image is a %s build, not one as users have it" % about["type"])
    refused = device.adb("root").strip()
    about["adb-root"] = refused.splitlines()[-1] if refused else "-"
    if "uid=0" in device.shell("su 0 id"):
        raise SystemExit("this image gives root: it is not one as users have it")
    log = os.path.join(out, "logcat.txt")
    follower, server = device.follow_log(log), Server()
    run = {}

    def keep(name, value):
        run[name] = value
        with open(os.path.join(out, "limit.json"), "w", encoding="utf-8") as file:
            json.dump(run, file, indent=1, sort_keys=True)
        print("%s %s" % (name, json.dumps(value, sort_keys=True)), flush=True)

    try:
        prepare(device, apk)
        # Under Android's always-on VPN, so that the phone's restart shows whether the tunnel comes back untouched.
        device.shell("settings put secure always_on_vpn_lockdown 0")
        device.shell("settings put secure always_on_vpn_app " + PKG)
        device.shell("locksettings set-pin " + PIN)
        start_tunnel(device)
        device.sleep(45)
        about["leak"] = line_of(dump(device), "owner-leak") or "owner-leak -"
        write_facts(out, dict(about, what="limit"))
        phone = Phone(device, out, log, server)
        phone.learn()
        boot = boots(device)
        keep("before", phone.look("before", emergency=True))
        # The emergency dialer left and the phone open again, by the field's own place on the screen.
        phone.swipe(80, 20)
        phone.open_lock()
        stages = []
        for stage in STAGES:
            asked = here(device)
            if stage > asked:
                flood(device, "none", stage - asked, 1000)
                if not within(device, (stage - asked) / 1000 + 60, lambda: flooded(device), 1):
                    raise Lost("the questions up to %d did not end" % stage)
            for package in (DIALER, "com.android.settings"):
                device.shell("am force-stop " + package)
            stages.append({"asked": here(device), "phone": phone.opens("phone", DIALER, "at-%d" % stage),
                           "new-connection": phone.connects("at-%d" % stage), "memory": memory(device)})
            keep("stages", stages)
        for package in (DIALER, "com.android.settings"):
            device.shell("am force-stop " + package)
        # On past the limit, and for two minutes behind it as an app's flows go on asking: asked for now, since nothing
        # can be asked of the app once no descriptor is left.
        flood(device, "none", 12000, 100)
        within(device, 40, lambda: phone.said_since(0, r"InetDiagMessage\s*: .*EMFILE"), 1)
        device.sleep(5)
        keep("going-on", phone.look("going-on", emergency=False))
        within(device, 150, lambda: phone.said_since(0, r"OwnerFlood\s*: kind none of 12000 .* done true"), 2)
        # The questions have stopped: what the phone is a minute later.
        device.sleep(60)
        keep("stopped", phone.look("stopped", emergency=True))
        keep("log", from_log(log))
        ended = pid_of(device) != run["before"]["pid"]
        if not ended:
            device.adb("reboot", timeout=60)
            device.sleep(20)
        up = within(device, 180, lambda: (boots(device) or 0) > (boot or 0), 3)
        within(device, 120, lambda: device.shell("getprop sys.boot_completed", timeout=10).strip() == "1", 2)
        device.sleep(10)
        # The log's reader ended with the phone.
        follower.terminate()
        follower = device.follow_log(log)
        mark = phone.mark()

        def unlocked():
            phone.key("WAKEUP")
            phone.swipe(80, 20)
            phone.open_lock()
            return phone.said_since(mark, r"am_on_resume_called: \[0,%s\." % re.escape(LAUNCHER))

        # The tunnel comes at the first unlock: Android starts an always-on VPN then (AOSP, Android 10's Vpn).
        again_open = bool(within(device, 90, unlocked, 5))
        back = bool(within(device, 90, lambda: tunnel_up(device), 3))
        again = {"by": "itself" if ended else "adb reboot", "boot-count-rose": bool(up), "unlocked": again_open, "tunnel-back": back,
                 "phone": phone.opens("phone", DIALER, "restarted"), "new-connection": phone.connects("restarted")}
        if not back:
            start_tunnel(device)
        again["count"] = line_of(dump(device), "owner-questions")
        keep("restarted", again)
    finally:
        device.shell("settings delete secure always_on_vpn_app", timeout=20)
        follower.terminate()
        server.close()


def said_of(step):
    return "yes" if step["worked"] else "CANNOT BE TOLD, see the picture" if step["worked"] is None else "NO"


def judge_limit(about, run):
    says, wrong = [], []
    if about.get("type") != "user":
        wrong.append("not a build as users have it")
    wrong += ["the run has no part \"%s\"" % part for part in ("before", "stages", "going-on", "stopped", "log", "restarted")
              if part not in run]
    before = run.get("before", {})
    for step in STEPS + ("emergency",):
        if before and not before.get(step, {}).get("worked"):
            wrong.append("%s did not work before the questions either (%s): what it does at the limit is not shown" % (
                step, before.get(step, {}).get("by", "not tried")))
    if "log" in run:
        log = run["log"]
        if log["asked-at-limit"] is None:
            wrong.append("no question was refused: the limit was not reached")
        elif log["asked-at-limit"][0] < 25000:
            wrong.append("no descriptor was left after %d questions already" % log["asked-at-limit"][0])
        else:
            says.append("no descriptor was left after %s to %s questions, about %s; other refusals before that in Android's "
                        "log: %d" % (*(log["asked-at-limit"] + ["-"])[:3], log["refused-before"]))
        says.append("apps' processes that died in each ten seconds behind it: " + (
            ", ".join("%d s: %d" % (at, times) for at, times in log["deaths"]) or "none"))
        says.append("apps that crashed: " + (", ".join("%s %d" % one for one in sorted(log["crashed"].items())) or "none"))
    if len(run.get("stages", STAGES)) != len(STAGES):
        wrong.append("the stages are not all there")
    for stage in run.get("stages", []):
        says.append("after %6d questions: the phone app opens: %s; a new connection: %s; memory %s" % (
            stage["asked"], said_of(stage["phone"]), said_of(stage["new-connection"]), stage["memory"]))
    for part, title in (("going-on", "at the limit, the questions going on"), ("stopped", "a minute after they stopped")):
        if part not in run:
            continue
        look = run[part]
        for step in STEPS + (("emergency",) if part == "stopped" else ()):
            if step not in look:
                wrong.append("%s: %s was not tried" % (part, step))
            elif before.get(step, {}).get("worked"):
                says.append("%s: %-16s %s (%s)" % (title, step, said_of(look[step]), look[step]["by"]))
        if look["pid"] != before.get("pid"):
            says.append("%s: system_server had started again by itself" % title)
    if "restarted" in run:
        again = run["restarted"]
        if not again["boot-count-rose"]:
            wrong.append("the phone did not start again")
        if not again["unlocked"]:
            wrong.append("the phone was not unlocked after its start: whether the tunnel comes back is not shown")
        says.append("the phone started again (%s): the tunnel back untouched: %s; the phone app opens: %s; a new connection: "
                    "%s; %s" % (again["by"], "yes" if again["tunnel-back"] else "NO", said_of(again["phone"]),
                                said_of(again["new-connection"]), again["count"]))
    return says, wrong


# --- The run -------------------------------------------------------------------------------------------------------------


def write_facts(out, about):
    with open(os.path.join(out, "facts.json"), "w", encoding="utf-8") as file:
        json.dump(about, file, indent=1, sort_keys=True)


def judge(out):
    try:
        with open(os.path.join(out, "facts.json"), encoding="utf-8") as file:
            about = json.load(file)
        if about["what"] == "count":
            says, wrong = judge_count(about, read_rows(os.path.join(out, "rows.tsv")))
        else:
            with open(os.path.join(out, "limit.json"), encoding="utf-8") as file:
                says, wrong = judge_limit(about, json.load(file))
    except (OSError, ValueError, KeyError, Lost) as error:
        print("NOT JUDGED: %s: %s" % (type(error).__name__, error))
        return 1
    print("%s, patch %s" % (about["fingerprint"], about["patch"]))
    print("\n".join(says))
    for one in wrong:
        print("NOT JUDGED: " + one)
    return 1 if wrong else 0


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    does = parser.add_subparsers(dest="does", required=True)
    for name in ("count", "limit"):
        one = does.add_parser(name)
        one.add_argument("--serial", required=True)
        one.add_argument("--apk", required=True)
        one.add_argument("--out", required=True)
        if name == "count":
            one.add_argument("--per-row", type=int, default=2000)
    does.add_parser("judge").add_argument("out")
    asked = parser.parse_args()
    if asked.does == "judge":
        return judge(asked.out)
    if os.path.exists(os.path.join(asked.out, "facts.json")):
        raise SystemExit(asked.out + " already holds a run")
    os.makedirs(asked.out, exist_ok=True)
    device = Device(asked.serial)
    try:
        if asked.does == "count":
            count(device, asked.apk, asked.out, asked.per_row)
        else:
            limit(device, asked.apk, asked.out)
    except Lost as error:
        print("NOT JUDGED: %s" % error)
        judge(asked.out)
        return 1
    return judge(asked.out)


if __name__ == "__main__":
    sys.exit(main())
