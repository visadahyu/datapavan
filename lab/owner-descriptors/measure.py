#!/usr/bin/env python3
"""What a question whose a connection is (ConnectivityManager.getConnectionOwnerUid) costs Android's system process, on an
emulator, and what an Android 10 as users have it does once that process has no file descriptor left.

    measure.py count --serial emulator-NNNN --apk APK --out DIR [--per-row N]
        An image with root. The descriptors of system_server before and after a counted number of questions, of three kinds
        (network/src/debug, OwnerFlood) at two rates each, and over a while with no question of ours: DIR/rows.tsv.
    measure.py limit --serial emulator-NNNN --apk APK --key hold-power.jar --out DIR
        An image as users have it, which refuses root, with a PIN and under Android's always-on VPN. What a user still can
        do, by keys and touches alone: before the questions, at three counts on the way, and at the limit. There a round each
        for the first thing touched, since the first window that comes to the front may end Android's system process: the
        lock screen's emergency button, the held power key, the phone app; how long until it is in front, when Android ended
        and came back, and whether the tunnel and connections came back with it. The emergency dialer's own screen is opened,
        nothing is typed in it, and no call is ever placed. DIR/limit.json, with the screens and Android's log beside it.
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

    def harness(self, function):
        """A function of the emulator checks' own (scripts/adb-ui.sh), as they use it."""
        script = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "scripts", "adb-ui.sh")
        done = subprocess.run(["bash", "-c", 'set -uo pipefail; . "$0"; ' + function, script], stdin=subprocess.DEVNULL,
                              env=dict(os.environ, ANDROID_SERIAL=self.serial), timeout=400, check=False)
        return done.returncode == 0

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
STAGES = (20000, 28000, 32000)
# What is touched first once no descriptor is left, a round each: at the limit the first window that comes to the front ends
# Android's system process (run 51065094649: InputChannel.dup fails and the answer to the app is written from nothing), and
# with it the limit.
FIRST = ("emergency", "power-menu", "phone")
STEPS = ("home", "phone", "settings", "shade", "power-menu", "kept-connection", "new-connection", "lookup", "lock", "unlock")
LAUNCHER = "com.google.android.apps.nexuslauncher"
DIALER = "com.android.dialer"
DIALER_IN_FRONT = r"(ActivityTaskManager: Displayed com\.android\.dialer/|am_on_resume_called: \[0,com\.android\.dialer\.)"
EMERGENCY_IN_FRONT = r"am_on_resume_called: \[0,com\.android\.phone\.EmergencyDialer"


# How far apart two pictures of one screen are at most: run 51065094649's of the PIN's field were 0.0001 apart, of the
# emergency dialer 0.0004, and one of each 0.048.
SAME = 0.01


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
        self.begun, self.pictures, self.kept = device.clock(), 0, None
        self.places, self.learnt = {}, {}
        size = re.search(r"([0-9]+)x([0-9]+)\s*$", device.shell("wm size"))
        self.wide, self.high = (int(size.group(1)), int(size.group(2))) if size else (1080, 2400)

    def key(self, name, wait=1.5):
        self.device.shell("input keyevent KEYCODE_" + name, timeout=15)
        self.device.sleep(wait)

    def tap(self, place, wait=1.5):
        # Nothing is ever touched on the emergency dialer's own screen, where one that did not close would take it.
        dialer = self.learnt.get("emergency")
        if dialer is not None:
            now = seen(self.device.raw_screen())
            if apart(now, dialer) < SAME or place == "emergency" and apart(now, dialer) < apart(now, self.learnt["pin"][1]):
                return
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
        # The list before it taken away first: read again where Android gives none, it would have the PIN typed anywhere.
        self.device.shell("rm -f /data/local/tmp/window.xml; uiautomator dump /data/local/tmp/window.xml", timeout=40)
        for node in re.findall(r"<node [^>]*>", self.device.shell("cat /data/local/tmp/window.xml", timeout=20)):
            bounds = re.search(r'bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]"', node)
            if bounds and re.search(pattern, node):
                left, top, right, bottom = map(int, bounds.groups())
                self.places[place] = ((left + right) // 2, (top + bottom) // 2)
                return True
        return False

    def drawer(self):
        """The launcher's list of all apps."""
        self.key("HOME")
        self.swipe(75, 15, 3)

    def learn(self):
        """The place of the lock screen's emergency button, by Android's own list of the screen."""
        self.key("HOME")
        self.key("SLEEP")
        self.key("WAKEUP")
        self.swipe(80, 20)
        self.find("emergency", r'resource-id="com\.android\.systemui:id/emergency_call_button"')
        self.open_lock()

    def open_lock(self):
        """The PIN typed, where its field is on the screen: never into another, the emergency dialer's above all."""
        if self.find("pin", r'resource-id="com\.android\.systemui:id/pinEntry"'):
            self.type_pin()

    def type_pin(self):
        self.device.shell("input text " + PIN, timeout=15)
        self.key("ENTER", 3)

    def hold_power(self):
        """The power key held for a second and a half (HoldPower.java), as a finger has the power menu."""
        self.device.shell("CLASSPATH=/data/local/tmp/hold-power.jar app_process / HoldPower", timeout=20)
        self.device.sleep(2)

    # --- The steps: each says whether it worked, by what, and which picture shows it.

    def opens(self, place, package, name, ask=True):
        """
        An app's icon touched in the launcher's list: whether it came to the front. The list moves as its first row, the
        apps Android suggests, comes and goes, so that the icon is looked for again each time while Android can be asked.
        """
        self.drawer()
        if ask and not self.find(place, r'text="%s"' % place.capitalize()):
            self.swipe(70, 35)
            self.find(place, r'text="%s"' % place.capitalize())
        if place not in self.places:
            return {"worked": False, "by": "its icon was not found", "picture": self.picture(name + "-" + place)[1]}
        mark = self.mark()
        self.tap(place, 6)
        _, file = self.picture(name + "-" + place)
        worked = self.said_since(mark, r"(ActivityTaskManager: Displayed %s/|am_on_resume_called: \[0,%s\.)" % (
            (re.escape(package),) * 2))
        return {"worked": worked, "by": "in front" if worked else "nothing in the log", "picture": file}

    def looks(self, step, name, does, undo, shows=None):
        """
        A step that only the screen tells: whether it now looks as it did before the questions, or as if nothing was done.
        Before them the screen must have changed, and Android's own list of it must hold [shows].
        """
        before, _ = self.picture(name + "-" + step + "-before")
        does()
        after, file = self.picture(name + "-" + step)
        if name == "before":
            self.learnt[step] = (before, after)
            changed, there = apart(before, after), shows is None or self.find(step, shows)
            undo()
            return {"worked": changed > 0.02 and there, "picture": file, "by": "the screen changed by %.3f%s" % (
                changed, "" if there else ", but what it is for is not on it")}
        undo()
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
        elif apart(field, self.learnt["pin"][1]) > SAME:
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
        self.learnt["emergency"], file = self.picture(name + "-emergency")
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
        said["power-menu"] = self.looks("power-menu", name, self.hold_power, lambda: self.key("BACK"),
                                        r'text="(Power off|Restart)"')
        said["kept-connection"], said["new-connection"] = self.keeps(name), self.connects(name)
        said["lookup"] = self.resolves()
        said["lock"], said["unlock"] = self.locks(name)
        if emergency:
            # The last: what it opens is left by its Back key and the PIN.
            said["emergency"] = self.emergency(name)
        said["memory"] = memory(self.device)
        said["ended"] = round(self.device.clock() - self.begun, 1)
        return said

    # --- At the limit, where only the first touch meets it.

    def moments(self, mark):
        """When what happened since the first touch behind [mark], in seconds after it, by the log's own clock."""
        found = {}
        with open(self.log, "rb") as file:
            file.seek(mark)
            for raw in file:
                line = raw.decode("utf-8", "replace")
                stamp = re.match(r"\s*([0-9]+\.[0-9]+) ", line)
                for name, pattern in MOMENTS:
                    # The emergency dialer and the phone app: the last time, since Android's end takes away the first.
                    if stamp and (name not in found or name in ("emergency", "phone")) and re.search(pattern, line):
                        found[name] = float(stamp.group(1))
        touch = found.pop("touch", None)
        return {} if touch is None else {name: round(at - touch, 1) for name, at in found.items()}

    def stays(self, mark, name):
        """Whether [name] is in front since [mark], and Android did not end behind it."""
        at = self.moments(mark)
        return name in at and at[name] > at.get("ended", -1)

    def until_in_front(self, name, mark, seconds, step):
        """Does [step] again and again, as a user would, until [name] is in front and stays there."""
        until = self.device.clock() + seconds
        while self.device.clock() < until:
            step()
            if self.stays(mark, name):
                self.device.sleep(5)
                if self.stays(mark, name):
                    return True
        return False

    def first(self, what, pid):
        """The first touch at the limit, and what came of it."""
        mark = self.mark()
        said = {}
        if what == "emergency":
            self.key("SLEEP")

            def ask():
                self.key("WAKEUP", 1)
                self.swipe(80, 20, 1)
                self.tap("emergency", 2)

            said["worked"] = self.until_in_front("emergency", mark, 90, ask)
            said["picture"] = self.picture("limit-emergency")[1]
            self.key("BACK", 2)
        elif what == "phone":
            def ask():
                alive = pid_of(self.device)
                if alive != pid:
                    # Android started again: asked as before, with its lock screen first.
                    self.key("WAKEUP")
                    self.swipe(80, 20)
                    self.open_lock()
                self.opens("phone", DIALER, "limit", ask=alive != pid)

            said["worked"] = self.until_in_front("phone", mark, 120, ask)
            said["picture"] = self.picture("limit-phone-last")[1]
        else:
            menu = self.looks("power-menu", "limit", self.hold_power, lambda: None)
            said.update(menu)
            within(self.device, 20, lambda: pid_of(self.device) not in (0, pid), 1)
            self.key("BACK", 2)
        said["android-ended"] = pid_of(self.device) != pid
        said["moments"] = self.moments(mark)
        return said


def pid_of(device):
    return number(device.shell("pidof system_server", timeout=15)) or 0


def boots(device):
    return number(device.shell("settings get global boot_count", timeout=20))


def memory(device):
    """What the kernel holds for itself and what is left, in kB: each question's socket is the kernel's."""
    said = device.shell("cat /proc/meminfo", timeout=15)
    return {name: int(kb) for name, kb in re.findall(r"^(MemAvailable|SUnreclaim): +([0-9]+) kB", said, re.M)}


# Android's log for each moment of a round, by the round's first touch.
MOMENTS = (
    ("touch", r"AndroidRuntime: Calling main entry (com\.android\.commands\.input\.Input|HoldPower)"),
    ("crashed", r"DEBUG\s*: .*>>> system_server <<<"), ("ended", r" boot_progress_start: "),
    ("lock-screen", r" boot_progress_enable_screen: "), ("unlocked", r" am_user_state_changed: \[0,3\]"),
    ("tunnel", r" Vpn\s*: Established by " + re.escape(PKG)), ("emergency", EMERGENCY_IN_FRONT), ("phone", DIALER_IN_FRONT))
ASKED = re.compile(r"^\s*([0-9.]+) .* OwnerFlood\s*: kind .* per-second ([0-9]+) .* since-start ([0-9]+|-) here ([0-9]+)")
FULL = re.compile(r"^\s*([0-9.]+) .* InetDiagMessage\s*: .*EMFILE")
REFUSED = re.compile(r"EMFILE|Too many open files")


def from_log(path):
    """From Android's log: the flood's lines, when a question was first refused, and each ten seconds' deaths after it."""
    asked, full, deaths, crashed, others, last = [], None, {}, {}, 0, 0.0
    with open(path, "rb") as file:
        for raw in file:
            line = raw.decode("utf-8", "replace")
            if full is not None and " boot_progress_start: " in line:
                # The first round's end: what follows is a new Android's.
                break
            stamp = re.match(r"\s*([0-9]+\.[0-9]+) ", line)
            last = float(stamp.group(1)) if stamp else last
            found = ASKED.match(line)
            if found:
                asked.append((float(found.group(1)), int(found.group(4)), int(found.group(2))))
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
    before = [one for one in asked if full is not None and one[0] <= full]
    if before:
        # The flood's last line before it, and what it asked since at its even rate.
        at, count_then, rate = before[-1]
        limit = round(count_then + (full - at) * rate)
    return {"asked-lines": len(asked), "asked-at-limit": limit, "refused-before": others, "crashed": crashed,
            "deaths": [[at, deaths[at]] for at in sorted(deaths)]}


def open_again(device, phone):
    """The phone unlocked behind Android's start, as its user does it: whether the launcher came to the front."""
    mark = phone.mark()

    def unlocked():
        phone.key("WAKEUP")
        phone.swipe(80, 20)
        phone.open_lock()
        # On the lock screen the key does nothing.
        phone.key("HOME")
        return phone.said_since(mark, r"am_on_resume_called: \[0,%s\." % re.escape(LAUNCHER))

    return bool(within(device, 90, unlocked, 5))


def limit(device, apk, out, key):
    about = facts(device)
    if about["type"] != "user":
        raise SystemExit("this image is a %s build, not one as users have it" % about["type"])
    refused = device.adb("root").strip()
    about["adb-root"] = refused.splitlines()[-1] if refused else "-"
    if "uid=0" in device.shell("su 0 id"):
        raise SystemExit("this image gives root: it is not one as users have it")
    log = os.path.join(out, "logcat.txt")
    follower, server = device.follow_log(log), Server()
    run = {"rounds": []}

    def keep(name, value):
        run[name] = value
        with open(os.path.join(out, "limit.json"), "w", encoding="utf-8") as file:
            json.dump(run, file, indent=1, sort_keys=True)
        print("%s %s" % (name, json.dumps(value, sort_keys=True)), flush=True)

    try:
        prepare(device, apk)
        device.adb("push", key, "/data/local/tmp/hold-power.jar")
        # Onboarding answered as a user does: before it, a tunnel that Android starts holds every app (ADR 0047, decision
        # 7), and run 51065094649 read connections as dead behind the restart from that.
        if not device.harness("profile_off_by_taps " + PKG):
            raise Lost("onboarding could not be answered")
        # Under Android's always-on VPN, so that each start of Android shows whether the tunnel comes back untouched.
        device.shell("settings put secure always_on_vpn_lockdown 0")
        device.shell("settings put secure always_on_vpn_app " + PKG)
        device.shell("locksettings set-pin " + PIN)
        start_tunnel(device)
        device.sleep(30)
        about["leak"] = line_of(dump(device), "owner-leak") or "owner-leak -"
        write_facts(out, dict(about, what="limit"))
        phone = Phone(device, out, log, server)
        phone.learn()
        keep("before", phone.look("before", emergency=True))
        # The emergency dialer left and the phone open again, by the field's own place on the screen.
        phone.swipe(80, 20)
        phone.open_lock()
        stages = []
        for number_of, first in enumerate(FIRST):
            phone.kept = None
            fresh = {"kept-connection": phone.keeps("round-" + first)}
            for stage in STAGES if number_of == 0 else STAGES[-1:]:
                asked = here(device)
                if stage > asked:
                    flood(device, "none", stage - asked, 1000)
                    if not within(device, (stage - asked) / 1000 + 60, lambda: flooded(device), 1):
                        raise Lost("the questions up to %d did not end" % stage)
                if number_of == 0:
                    for package in (DIALER, "com.android.settings"):
                        device.shell("am force-stop " + package)
                    stages.append({"asked": here(device), "phone": phone.opens("phone", DIALER, "at-%d" % stage),
                                   "new-connection": phone.connects("at-%d" % stage), "memory": memory(device)})
                    keep("stages", stages)
            # Where the icon is now, for the limit, where Android cannot be asked.
            phone.drawer()
            phone.find("phone", r'text="Phone"')
            phone.key("HOME")
            for package in (DIALER, "com.android.settings"):
                device.shell("am force-stop " + package)
            pid, mark = pid_of(device), phone.mark()
            # On past the limit and behind it, as an app's flows go on asking.
            flood(device, "none", 9000, 100)
            if not within(device, 40, lambda: phone.said_since(mark, r"InetDiagMessage\s*: .*EMFILE"), 1):
                raise Lost("no question was refused: the limit was not reached")
            device.sleep(3)
            said = {"first": first, "fresh": fresh, "untouched": {
                "kept-connection": phone.keeps("limit-" + first), "new-connection": phone.connects("limit-" + first),
                "lookup": phone.resolves(), "android-ended": pid_of(device) != pid}}
            if number_of == 0:
                keep("log", from_log(log))
            said["touched"] = phone.first(first, pid)
            if not said["touched"]["android-ended"]:
                device.adb("reboot", timeout=60)
                device.sleep(25)
                follower.terminate()
                follower = device.follow_log(log)
            within(device, 180, lambda: device.shell("getprop sys.boot_completed", timeout=10).strip() == "1"
                   and pid_of(device) not in (0, pid) and boots(device) is not None, 2)
            said["unlocked"] = open_again(device, phone)
            said["tunnel-back"] = bool(within(device, 60, lambda: tunnel_up(device), 2))
            said["moments"] = phone.moments(mark)
            if not said["tunnel-back"]:
                start_tunnel(device)
            device.sleep(5)
            lines = dump(device)
            said["held"], said["count"] = line_of(lines, "routes-held"), line_of(lines, "owner-questions")
            said["after"] = {"new-connection": phone.connects("after-" + first), "lookup": phone.resolves()}
            keep("rounds", run["rounds"] + [said])
        keep("after", phone.look("after", emergency=False))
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
    wrong += ["the run has no part \"%s\"" % part for part in ("before", "stages", "log", "rounds", "after")
              if not run.get(part)]
    before = run.get("before", {})
    for step in STEPS + ("emergency",):
        if before and not before.get(step, {}).get("worked"):
            wrong.append("%s did not work before the questions either (%s): what it does at the limit is not shown" % (
                step, before.get(step, {}).get("by", "not tried")))
    if "log" in run:
        log = run["log"]
        if log["asked-at-limit"] is None:
            wrong.append("no question was refused: the limit was not reached")
        elif log["asked-at-limit"] < 25000:
            wrong.append("no descriptor was left after %d questions already" % log["asked-at-limit"])
        else:
            says.append("no descriptor was left after about %d questions; other refusals before that in Android's log: %d" % (
                log["asked-at-limit"], log["refused-before"]))
    if len(run.get("stages", STAGES)) != len(STAGES):
        wrong.append("the stages are not all there")
    for stage in run.get("stages", []):
        says.append("after %6d questions: the phone app opens: %s; a new connection: %s; memory %s" % (
            stage["asked"], said_of(stage["phone"]), said_of(stage["new-connection"]), stage["memory"]))
    rounds = run.get("rounds", [])
    wrong += ["no round whose first touch is " + first for first in FIRST if first not in [one["first"] for one in rounds]]
    for one in rounds:
        name, still, touched = one["first"], one["untouched"], one["touched"]
        at = touched["moments"]
        if not one["fresh"]["kept-connection"]["worked"]:
            wrong.append(name + ": the connection to keep did not open before the limit")
        says.append("at the limit, nothing touched: a kept connection %s; a new one %s; a lookup %s; Android ended by "
                    "itself: %s" % (*(said_of(still[step]) for step in ("kept-connection", "new-connection", "lookup")),
                                    "YES" if still["android-ended"] else "no"))
        if still["android-ended"]:
            wrong.append(name + ": Android had ended before it: what this first touch does at the limit is not shown")
        elif touched["android-ended"]:
            says.append("  first touch %s: Android's system process ended %s s behind it, its start %s s, the lock screen "
                        "%s s" % (name, *(at.get(moment, "-") for moment in ("crashed", "ended", "lock-screen"))))
            if "ended" not in at:
                wrong.append(name + ": when Android ended is not in the log")
        else:
            says.append("  first touch %s: Android went on; the phone was started again by adb" % name)
        if name == "power-menu":
            says.append("  the power menu at the first try: %s (%s)" % (said_of(touched), touched["by"]))
        else:
            says.append("  the %s in front, tried until it is: %s" % (
                "emergency dialer" if name == "emergency" else "phone app",
                "%s s behind the first touch" % at.get(name, "-") if touched["worked"] else "NOT IN THE TIME WATCHED"))
        if not one["unlocked"]:
            wrong.append(name + ": the phone was not unlocked again: whether the tunnel comes back is not shown")
        says.append("  behind it: the tunnel back untouched: %s; %s; a new connection %s; a lookup %s; %s" % (
            "yes" if one["tunnel-back"] else "NO", one["held"], said_of(one["after"]["new-connection"]),
            said_of(one["after"]["lookup"]), one["count"]))
    if run.get("after"):
        look = run["after"]
        says.append("the phone after its last start: " + "; ".join(
            "%s %s" % (step, said_of(look[step])) for step in STEPS if step in look))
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
        else:
            one.add_argument("--key", required=True)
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
            limit(device, asked.apk, asked.out, asked.key)
    except Lost as error:
        print("NOT JUDGED: %s" % error)
        judge(asked.out)
        return 1
    return judge(asked.out)


if __name__ == "__main__":
    sys.exit(main())
