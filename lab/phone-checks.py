#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""What lab/run-phone.sh reads of a phone, judged on the text alone (ADR 0048's amendment of 2026-12-21).

    lab/phone-checks.py serial MODEL            the serial of the one lab phone of that model, from the file outside every
                                                repository that scripts/real-apps/device.py reads (stdout goes into a
                                                variable of the caller, never to a file or a screen)
    lab/phone-checks.py identity MODEL|- SAID QEMU MODEL_READ SERIALNO...    (the serial in GAPS_SERIAL)
    lab/phone-checks.py call TOOK_MS  <DUMP     "idle", or why nothing may be sent (device.py's own rule)
    lab/phone-checks.py keyguard      <DUMP     "off", "showing" or "unread"
    lab/phone-checks.py route ADDRESS OWN PLACE <DUMP     "clear", "covered" or "unread", from "ip -4 route show table all": OWN is the
                                                observer's own interface while its tunnel is up, or "-"; PLACE is "phone", or
                                                "emulator" for the dry run
    lab/phone-checks.py networks UID  <DUMP     "vpns=<n> ours=<yes|late|no> iface=<the observer's own interface or -> default=<kind>",
                                                from "dumpsys connectivity"; "late" is the observer's VPN, not up yet
    lab/phone-checks.py observer      <DUMP     the observer's own state, one line, from its dump
    lab/phone-checks.py rows          <ANSWER   "none", "one", "more" or "unread", from "content query --projection _id"
    lab/phone-checks.py readings T0 CONFIRMED <LINES    the readings of indicators (lab/run-phone-attended.sh), their times in milliseconds
                                                since the phone's second T0; a line of any other shape is "reading kind=unread". Whether
                                                another app's toast was there is said, never how many, and only after CONFIRMED, the time
                                                of the person's tap: before it that would tell of the owner's phone and nothing of the reads
    lab/phone-checks.py install APK SECONDS     installs one app for the phone's first user: "Success", or Android's own code for a
                                                refusal, and nothing else that adb said (GAPS_ADB, GAPS_SERIAL)
    lab/phone-checks.py log OUT SINCE [attended]    the lab's apps' lines, streamed into OUT (GAPS_ADB, GAPS_SERIAL); with
                                                "attended" the fixture's too, and the behaviours that a person confirms

Each prints a verdict and nothing of what it read: no address, no package, no network's name, no serial. A dump that does
not hold what is looked for is "unread", which the runner takes as a refusal. An error of the script's own is told by its
kind alone, never with the text it was at.
"""
import ctypes
import importlib.util
import ipaddress
import os
import re
import signal
import subprocess
import sys
import time

# The scripts it loads leave no compiled copy beside them: a run's copy of its tools is checked by its digest.
sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, ".."))


def module(name, *places):
    """A script of the repository as a module: beside this one in a run's copy of its tools, or where the repository has it."""
    for place in places:
        path = os.path.join(place, name)
        if os.path.exists(path):
            spec = importlib.util.spec_from_file_location(re.sub(r"\W", "_", name[:-3]), path)
            loaded = importlib.util.module_from_spec(spec)
            spec.loader.exec_module(loaded)
            return loaded
    sys.exit(f"{name} is not beside {os.path.basename(__file__)}")


def device():
    return module("device.py", HERE, os.path.join(ROOT, "scripts", "real-apps"))


def privacy():
    return module("check-lab-privacy.py", HERE, os.path.join(ROOT, "scripts"))


def serial(model):
    listed = [s for s, m in device().listed_phones().items() if m == model]
    if len(listed) != 1:
        return None, f"{len(listed)} lab phones of the model {model} are listed (one is needed) in the lab phones' file"
    if ":" in listed[0] or listed[0].startswith(("adb-", "emulator-")):
        return None, f"the serial listed for {model} is an emulator's or a wireless one"
    return listed[0], None


def identity(model, said, qemu, read, serialno):
    """Why the device is refused, or "ok". model is "-" for the dry run's emulator."""
    mine = os.environ.get("GAPS_SERIAL", "")
    emulated = re.fullmatch(r"emulator-\d+", mine) is not None
    if (model == "-") != emulated:
        return "the serial is an emulator's, and the run names a phone" if emulated else "the serial is not an emulator's"
    if model != "-" and "1" in qemu.split():
        return "the device says that it is an emulator"
    why = device().judge_phone(mine, said, qemu.split(), read, {} if model == "-" else {mine: model}, tuple(serialno))
    return why or "ok"


def call(text, took_ms):
    d = device()
    reading = d.call_reading(*d.split_call_text(text))
    reading["took_ms"] = took_ms
    return d.call_refusal(reading) or "idle"


def keyguard(text):
    values = re.findall(r"(?:^|[\s{])(?:mKeyguardShowing|isKeyguardShowing|mIsShowing|showing)=(\w+)", text)
    if not values or any(v not in ("true", "false") for v in values):
        return "unread"
    return "showing" if "true" in values else "off"


def route(text, address, own="-", place="phone"):
    """Whether a route of the phone's own networks covers the address, other than a default one, which covers every address
    and says nothing: on the link, or through a gateway. The routes of the observer's own interface, which it holds while its
    tunnel is up, are the lab's and are passed over; those of any other tunnel are not. The dry run's emulator has 10.0.2.0/24
    for its own network, whose every packet the lab's capture sees: that one network is passed over there, and all else is
    judged as on a phone."""
    if own != "-" and not re.fullmatch(r"tun\d+", own):
        return "unread"
    wanted = ipaddress.ip_address(address)
    seen = False
    for line in text.replace("\r", "").splitlines():
        words = line.split()
        if words and words[0] in ("local", "broadcast", "unreachable", "prohibit", "blackhole", "throw", "multicast", "anycast", "nat", "unicast"):
            words = words[1:]
        if not words:
            continue
        if words[0] == "default":
            seen = True
            continue
        try:
            network = ipaddress.ip_network(words[0], strict=False)
        except ValueError:
            return "unread"
        seen = True
        device = words[words.index("dev") + 1] if "dev" in words[:-1] else None
        if own != "-" and device == own:
            continue
        if place == "emulator" and str(network) == "10.0.2.0/24" and re.fullmatch(r"(?:eth|radio|wlan)\d+", device or ""):
            continue
        if network.prefixlen and wanted in network:
            return "covered"
    return "clear" if seen else "unread"


def networks(text, uid):
    agents = [line for line in text.replace("\r", "").splitlines() if re.search(r"NetworkAgentInfo\s*\{", line)]
    active = re.search(r"Active default network:\s*(\w+)", text)
    if active is None:
        return "unread"
    kinds, vpns = {}, {}
    for line in agents:
        netid = re.search(r"network\s*\{\s*(\d+)\s*\}", line)
        kind = re.search(r"ni\s*\{\s*(?:\[type:\s*)?([A-Za-z_]+)", line)
        if not netid or not kind:
            return "unread"
        kinds[netid.group(1)] = kind.group(1).lower()
        if kind.group(1) == "VPN":
            owner = re.search(r"(?:OwnerUid|EstablishingAppUid):\s*(\d+)", line)
            iface = re.search(r"InterfaceName:\s*(tun\d+)(?!\w)", line)
            vpns[netid.group(1)] = (owner.group(1) if owner else "-", re.search(r"(?<![A-Z])CONNECTED", line) is not None, iface.group(1) if iface else "-")
    ours, iface = "no", "-"
    if len(vpns) == 1:
        owner, up, name = next(iter(vpns.values()))
        if owner == uid:
            ours, iface = "yes" if up else "late", name
    default = "none" if active.group(1) == "none" else kinds.get(active.group(1), "unread")
    return f"vpns={len(vpns)} ours={ours} iface={iface} default={default}"


def observer(text):
    """The observer's state as one line of key=value: its tunnel's start in ms (the caller keeps the seconds)."""
    found = {"running": "no-dump", "since": "0", "starts": "0", "fd_open": "-", "routes": "-", "apps": "-", "list": "-", "lifetime_s": "-", "left_s": "0", "overflow": "-"}
    for line in text.replace("\r", "").splitlines():
        words = line.split()
        if not words:
            continue
        pairs = dict(w.split("=", 1) for w in words[1:] if "=" in w)
        if words[0] == "running" and len(words) == 2:
            found["running"] = words[1]
        elif words[0] == "observer":
            found.update({k: v for k, v in pairs.items() if k in ("routes", "apps", "since", "list")})
        elif words[0] == "tunnel":
            found.update({k: v for k, v in pairs.items() if k in ("starts", "fd_open")})
        elif words[0] == "phone":
            found.update({k: v for k, v in pairs.items() if k in ("lifetime_s", "left_s")})
        elif words[0] == "flows" and "overflow" in pairs:
            found["overflow"] = pairs["overflow"]
    return " ".join(f"{k}={re.sub(r'[^A-Za-z0-9.,_-]', '_', v) or '-'}" for k, v in found.items())


def ends_with_the_runner(child_of):
    """Ends the adb this script started when the script is asked to end, or when the runner is killed (Linux's PR_SET_PDEATHSIG)."""
    def stop(*_):
        if child_of[0] is not None:
            child_of[0].terminate()
            # adb is seen gone before this script is, so that what waits for this one has waited for both.
            for _ in range(20):
                if child_of[0].poll() is not None:
                    break
                time.sleep(0.1)
            else:
                child_of[0].kill()
        # Not an exit that waits for a stream: the runner goes on at once.
        os._exit(143)
    signal.signal(signal.SIGTERM, stop)
    signal.signal(signal.SIGINT, stop)
    ctypes.CDLL(None).prctl(1, signal.SIGTERM)


def install(apk, seconds):
    child = [None]
    ends_with_the_runner(child)
    child[0] = subprocess.Popen([os.environ["GAPS_ADB"], "-s", os.environ["GAPS_SERIAL"], "install", "--no-incremental", "--user", "0", apk],
                                stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, errors="replace")
    try:
        said = child[0].communicate(timeout=seconds)[0]
    except subprocess.TimeoutExpired:
        child[0].terminate()
        print("no answer")
        return 1
    if child[0].returncode == 0 and re.search(r"^Success", said, re.M):
        print("Success")
        return 0
    code = re.search(r"INSTALL_[A-Z_]+", said)
    print(code.group(0) if code else "no code")
    return 1


def rows(text):
    """How many rows an answer of "content query --projection _id" lists; "unread" for anything it does not say so."""
    lines = [line for line in text.replace("\r", "").splitlines() if line.strip()]
    if lines == ["No result found."]:
        return "none"
    if not lines or not all(re.fullmatch(r"Row: \d+ _id=\d+", line) for line in lines):
        return "unread"
    return "one" if len(lines) == 1 else "more"


READINGS = {"toast": ("control", "fixture", "system", "other"), "bar": ("lab", "mic", "fixture"),
            "notifications": ("probe", "fixture", "named")}


# What tells of apps that are not the lab's: said as there or not.
OTHERS = ("system", "other", "mic", "named")


def readings(text, since, confirmed):
    """The lines of the readers on the phone, each "<kind> <began> <ended> read=<n> <what>=<n> ..." with the phone's clock as
    "date +%s.%N" gives it. A clock without its fraction is taken as widely as it may be: a second's start, a second's end."""
    out = []
    number = {}
    for line in text.replace("\r", "").splitlines():
        words = line.split()
        if not words:
            continue
        said = "reading kind=unread"
        kind = words[0]
        names = ("read",) + READINGS.get(kind, ())
        pairs = [w.split("=", 1) for w in words[3:]]
        clocks = [re.fullmatch(r"(\d{10})(?:\.(\d{9}))?(?:\.%?N)?", w) for w in words[1:3]]
        if kind in READINGS and len(words) == 3 + len(names) and all(clocks) and all(len(p) == 2 and p[1].isdigit() for p in pairs) \
                and tuple(p[0] for p in pairs) == names:
            began, ended = [(int(c.group(1)) - since) * 1000 + (int(c.group(2)) // 1000000 if c.group(2) else 0) for c in clocks]
            if clocks[1].group(2) is None:
                ended += 999
            number[kind] = number.get(kind, 0) + 1
            if 0 <= began <= ended < 3600000:
                counts = " ".join(f"{n}={'-' if kind == 'toast' and n in OTHERS and ended <= confirmed else min(int(v), 1 if n in OTHERS else 9)}" for n, v in pairs[1:])
                said = f"reading kind={kind} n={number[kind]} from={began} to={ended} read={'yes' if int(pairs[0][1]) else 'no'} {counts}"
        out.append(said)
    return "\n".join(out)


BEHAVIOURS = ("proc-net", "vpn-seen", "loopback", "short-lived", "carried-by-system")
# What the sessions with a person beside the phone log besides: two behaviours of the probe's, and the fixture.
ATTENDED = ("appops-closed", "indicators")
LINE = re.compile(r"^\s*(\d+\.\d+)\s+(\d+)\s+(\d+)\s+([A-Z])\s+(\S+?)\s*:\s(.*)$")


def log(out, since, attended=False):
    """The probe's lines from the phone's log since a time of the phone's own clock. The log is never cleared. The stream
    starts again from the same time when the cable is cut, and a line already read (its time, process and text) is not
    written twice. A line that holds anything the privacy check does not allow is never written: its place says so."""
    check = privacy()
    begins = {"GapsProbe": tuple(b + " " for b in BEHAVIOURS + (ATTENDED if attended else ()))}
    if attended:
        begins["GapsFixture"] = ("fixture ",)
    seen = set()
    child = [None]
    parent = os.getppid()
    ends_with_the_runner(child)
    with open(out, "a", encoding="utf-8") as f:
        while os.getppid() == parent:
            child[0] = subprocess.Popen([os.environ["GAPS_ADB"], "-s", os.environ["GAPS_SERIAL"], "logcat", "-v", "epoch", "-T", since, "-s"] + [tag + ":I" for tag in begins],
                                        stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, errors="replace")
            for line in child[0].stdout:
                m = LINE.match(line.rstrip("\r\n"))
                if not m or not m.group(6).startswith(begins.get(m.group(5), "\0")):
                    continue
                key = (m.group(1), m.group(2), m.group(3), m.group(6))
                if key in seen:
                    continue
                seen.add(key)
                text = m.group(6).strip()
                f.write((text if not check.phone_text(text) else "withheld: a line the privacy check does not allow") + "\n")
                f.flush()
            child[0].wait()
            time.sleep(1)


def main(args):
    what = args[0] if args else ""
    if what == "serial" and len(args) == 2:
        found, why = serial(args[1])
        if why:
            print(why, file=sys.stderr)
            return 3
        print(found)
    elif what == "identity" and len(args) >= 5:
        print(identity(args[1], args[2], args[3], args[4], args[5:]))
    elif what == "call" and len(args) == 2:
        print(call(sys.stdin.read(), int(args[1])))
    elif what == "call-command":
        print(device().CALL_COMMAND)
    elif what == "keyguard":
        print(keyguard(sys.stdin.read()))
    elif what == "route" and len(args) == 4 and args[3] in ("phone", "emulator"):
        print(route(sys.stdin.read(), args[1], args[2], args[3]))
    elif what == "networks" and len(args) == 2:
        print(networks(sys.stdin.read(), args[1]))
    elif what == "observer":
        print(observer(sys.stdin.read()))
    elif what == "install" and len(args) == 3:
        return install(args[1], int(args[2]))
    elif what == "rows":
        print(rows(sys.stdin.read()))
    elif what == "readings" and len(args) == 3:
        print(readings(sys.stdin.read(), int(args[1]), int(args[2])))
    elif what == "log" and (len(args) == 3 or args[3:] == ["attended"]):
        log(args[1], args[2], len(args) == 4)
    else:
        print(__doc__, file=sys.stderr)
        return 2
    return 0


def quiet(kind, *_):
    """An error's kind alone: its message may hold what was read (a number that is none, a name)."""
    print(f"phone-checks: a reading failed ({kind.__name__})", file=sys.stderr)


if __name__ == "__main__":
    sys.excepthook = quiet
    sys.exit(main(sys.argv[1:]))
