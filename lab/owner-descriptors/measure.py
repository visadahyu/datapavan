#!/usr/bin/env python3
"""What a question whose a connection is (ConnectivityManager.getConnectionOwnerUid) costs Android's system process, on an
emulator, and what an Android 10 as users have it does once that process has no file descriptor left.

    measure.py count --serial emulator-NNNN --apk APK --out DIR [--per-row N]
        An image with root. The descriptors of system_server before and after a counted number of questions, of three kinds
        (network/src/debug, OwnerFlood) at two rates each, and over a while with no question of ours: DIR/rows.tsv.
    measure.py limit --serial emulator-NNNN --apk APK --out DIR
        An image as users have it, which refuses root. Questions until Android has no descriptor left for them, once with the
        tunnel started by hand and once under Android's always-on VPN: whether system_server starts again by itself or once
        the phone is used, after how many questions, what is on the screen, and whether the tunnel comes back:
        DIR/rounds.json, with the screens and Android's log beside it.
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
import subprocess
import sys
import time

PKG = "org.visadahyu.datapavan.advanced"
SERVICE = PKG + "/org.visadahyu.datapavan.network.NetworkVpnService"
SCREEN = PKG + "/org.visadahyu.datapavan.network.MainActivity"
SETTINGS = "com.android.settings/.Settings"
KINDS = ("none", "tcp", "udp")
RATES = (100, 1000)
COLUMNS = ("kind", "rate", "of", "asked", "named", "none", "refused", "ms", "pid0", "fd0", "netlink0", "here0",
           "pid1", "fd1", "netlink1", "here1")
# init.rc's limit for system_server, `setrlimit nofile 32768 32768`.
LIMIT = 32768
FLOOD = 45000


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

    def follow_log(self, path):
        """Android's log into a file from now on, until the returned process is ended."""
        with open(path, "wb") as file:
            return subprocess.Popen(["adb", "-s", self.serial, "logcat", "-v", "epoch", "-b", "main,system,crash,events"],
                                    stdin=subprocess.DEVNULL, stdout=file, stderr=subprocess.DEVNULL)

    def sleep(self, seconds):
        time.sleep(seconds)

    def clock(self):
        return time.monotonic()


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


def pid_of(device):
    return number(device.shell("pidof system_server", timeout=15)) or 0


def boots(device):
    return number(device.shell("settings get global boot_count", timeout=20))


def use(device, out, name, begun, screens):
    """The phone used as a user does: Home, then Android's settings; whether they came to the front, and the screen."""
    device.shell("input keyevent KEYCODE_WAKEUP", timeout=15)
    device.shell("input keyevent KEYCODE_HOME", timeout=15)
    device.sleep(2)
    began = device.clock()
    said = device.shell("am start -W -n " + SETTINGS, timeout=30)
    took = round(device.clock() - began, 1)
    front = re.search(r"mCurrentFocus=(.*)", device.shell("dumpsys window", timeout=30))
    picture(device, out, name, begun, screens)
    return {"at": round(began - begun, 1), "opened": "Status: ok" in said, "seconds": took,
            "front": front.group(1).strip() if front else "-"}


def picture(device, out, name, begun, screens):
    file = "%s-%03d.png" % (name, len(screens))
    screens.append({"at": round(device.clock() - begun, 1), "file": file if device.screen(os.path.join(out, file)) else None})


ASKED = re.compile(r"^\s*([0-9.]+) .* OwnerFlood\s*: kind .* asked ([0-9]+) .* since-start ([0-9]+|-) here ([0-9]+)")
FULL = re.compile(r"^\s*([0-9.]+) .* InetDiagMessage\s*: .*EMFILE")


def from_log(path, since):
    """From Android's log behind the byte [since]: the floods' lines, and when a first descriptor was refused."""
    asked, full, crashes = [], None, {}
    with open(path, "rb") as file:
        file.seek(since)
        for raw in file:
            line = raw.decode("utf-8", "replace")
            found = ASKED.match(line)
            if found:
                asked.append((float(found.group(1)), int(found.group(4))))
            if full is None:
                found = FULL.match(line)
                full = float(found.group(1)) if found else None
            found = re.search(r" am_crash\s*: \[[0-9]+,[0-9]+,([^,]+),", line)
            if found and full is not None:
                crashes[found.group(1)] = crashes.get(found.group(1), 0) + 1
    return asked, full, crashes


def round_of(device, out, name, log, hands_off, used_for):
    """One round: questions until Android has no descriptor left, the phone left alone, then used, then what comes back."""
    since = os.path.getsize(log)
    start_tunnel(device)
    pid, boot, begun, screens = pid_of(device), boots(device), device.clock(), []
    if not pid or boot is None:
        raise Lost("system_server's process or the boot count could not be read")
    said = {"round": name, "boot": boot, "before": use(device, out, name, begun, screens)}
    flood(device, "none", FLOOD, 1000)
    asked_at = device.clock()

    def ended():
        now = pid_of(device)
        return now != 0 and now != pid

    # Left alone: the questions go on for three quarters of a minute, some 13 s of them behind the limit.
    left_until = asked_at + FLOOD / 1000 + hands_off
    restarted = None
    while device.clock() < left_until and restarted is None:
        if ended():
            restarted = "by itself"
            break
        if device.clock() - asked_at > 25:
            picture(device, out, name, begun, screens)
        device.sleep(3)
    said["uses"] = []
    until = device.clock() + used_for
    while restarted is None and device.clock() < until:
        said["uses"].append(use(device, out, name, begun, screens))
        if ended():
            restarted = "once the phone was used"
    said["restarted"] = restarted
    said["restarted-after-s"] = round(device.clock() - asked_at, 1) if restarted else None
    if restarted:
        back = within(device, 240, lambda: (boots(device) or 0) > boot, 3)
        said["android-back-after-s"] = round(device.clock() - asked_at, 1) if back else None
        device.sleep(20)
        picture(device, out, name, begun, screens)
        said["tunnel-back"] = bool(within(device, 90, lambda: tunnel_up(device), 3))
        said["tunnel-seen-after-s"] = round(device.clock() - asked_at, 1)
        said["consent"] = device.shell("appops get %s ACTIVATE_VPN" % PKG).strip().splitlines()[-1:] or ["-"]
        said["after"] = use(device, out, name, begun, screens)
        if not said["tunnel-back"]:
            start_tunnel(device)
        said["count-after"] = line_of(dump(device), "owner-questions")
    asked, full, crashes = from_log(log, since)
    said.update({"asked-lines": len(asked), "asked-last": asked[-1][1] if asked else 0, "crashes": crashes})
    # The questions asked when Android's log first says that no descriptor was left, between two of the flood's lines.
    said["asked-at-limit"] = None
    if full is not None:
        before = [pair for pair in asked if pair[0] <= full]
        after = [pair for pair in asked if pair[0] > full]
        said["asked-at-limit"] = [before[-1][1] if before else 0, after[0][1] if after else None]
    said["screens"] = screens
    return said


def limit(device, apk, out, hands_off=60, used_for=90):
    about = facts(device)
    if about["type"] != "user":
        raise SystemExit("this image is a %s build, not one as users have it" % about["type"])
    refused = device.adb("root").strip()
    about["adb-root"] = refused.splitlines()[-1] if refused else "-"
    if "uid=0" in device.shell("su 0 id"):
        raise SystemExit("this image gives root: it is not one as users have it")
    log = os.path.join(out, "logcat.txt")
    follower = device.follow_log(log)
    rounds = []
    try:
        prepare(device, apk)
        start_tunnel(device)
        device.sleep(30)
        about["leak"] = line_of(dump(device), "owner-leak") or "owner-leak -"
        write_facts(out, dict(about, what="limit"))
        for name in ("by-hand", "always-on"):
            if name == "always-on":
                device.shell("settings put secure always_on_vpn_lockdown 0")
                device.shell("settings put secure always_on_vpn_app " + PKG)
            rounds.append(round_of(device, out, name, log, hands_off, used_for))
            with open(os.path.join(out, "rounds.json"), "w", encoding="utf-8") as file:
                json.dump(rounds, file, indent=1, sort_keys=True)
            print(json.dumps(rounds[-1], sort_keys=True), flush=True)
            if not rounds[-1]["restarted"]:
                break
    finally:
        device.shell("settings delete secure always_on_vpn_app")
        follower.terminate()


def judge_limit(about, rounds):
    says, wrong = [], []
    if about.get("type") != "user":
        wrong.append("not a build as users have it")
    if not rounds:
        wrong.append("no round")
    for said in rounds:
        name, at = said["round"], said["asked-at-limit"]
        if not said["before"]["opened"]:
            wrong.append(name + ": Android's settings did not open before the questions either")
        if said["asked-lines"] < 20:
            wrong.append("%s: only %d of the flood's lines in the log" % (name, said["asked-lines"]))
        if said["asked-last"] < 25000:
            wrong.append("%s: the last line says %d questions, far from the limit" % (name, said["asked-last"]))
        if at is not None and at[0] < 20000:
            wrong.append("%s: no descriptor was left after %d questions already" % (name, at[0]))
        if said["asked-last"] >= LIMIT + 5000 and at is None and not said["restarted"]:
            says.append(name + ": more questions than the limit has descriptors, and none was refused")
        elif at is None and not said["restarted"]:
            wrong.append(name + ": neither a refused descriptor nor a restart was seen")
        if not any(screen["file"] for screen in said["screens"]):
            wrong.append(name + ": no screen was kept")
        says.append("%s: no descriptor left after %s questions; system_server started again: %s%s" % (
            name, "-" if at is None else "%s to %s" % tuple(at), said["restarted"] or "never, in the time watched",
            ", %s s after the first question" % said["restarted-after-s"] if said["restarted"] else ""))
        opened = [one for one in said["uses"] if one["opened"]]
        if said["uses"]:
            says.append("%s: used at the limit, Android's settings opened %d of %d times; in front at the last: %s" % (
                name, len(opened), len(said["uses"]), said["uses"][-1]["front"]))
        says.append("%s: apps that crashed from the limit on: %s" % (
            name, ", ".join("%s %d" % pair for pair in sorted(said["crashes"].items())) or "none in the log"))
        if said["restarted"]:
            says.append("%s: the tunnel came back by itself: %s; consent then: %s; count then: %s" % (
                name, "yes" if said["tunnel-back"] else "no", " ".join(said["consent"]), said["count-after"]))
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
            with open(os.path.join(out, "rounds.json"), encoding="utf-8") as file:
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
