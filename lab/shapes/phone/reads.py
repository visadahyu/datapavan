#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""What run.sh reads of the lab's phone, judged on the text alone, each answer on the standard input:

    reads.py networks UID          of `dumpsys connectivity`: "wifi N", the number of the Wi-Fi network that is the phone's default, or "wifi -"; "vpns N"; and of a
                                   VPN "vpn N ours|other", ours where UID owns it
    reads.py engine UID...         of Advanced's own dump: whether it runs and holds nothing, since when its counters count, and by which way the flows of these apps
                                   went ("way UID WAY COUNT"); of all other apps' flows the number alone
    reads.py observer              of its observer's dump: every line of a shape known here, an app that is not the project's under a stand-in's name
    reads.py log                   of the phone's log: the recorder's own lines, of a failure the kind alone
    reads.py clean                 lines as they come, each network address in them replaced (the peer's words)
    reads.py microphone            of `dumpsys audio` and, after a line "@record", `dumpsys appops`: "recording N" and "running N", how many record now, or "unread"
    reads.py own                   of a line with the phone's `ADDRESS/PREFIX` and then `ip -o addr` of this computer: its address in the phone's own network
    reads.py listen PORT/tcp|udp... FOR      of a line "PHONE HOST", both addresses: takes what comes to these ports of HOST from PHONE; prints those that nothing reached

**Nothing of anybody's is printed.** An answer of the phone holds its network's name and addresses, other apps' names and numbers, hosts. So only what is known to say
none of it is let through, by its whole shape, and never the rest with something taken out; and an error is told by its kind. `own` and `listen` deal in addresses, for
the runner's memory alone, and are given them where no list of this computer's processes shows them.
"""
import ipaddress
import re
import select
import socket
import sys
import time

OURS = "org.visadahyu."
APP = re.compile(r"[A-Za-z][\w]*(?:\.[\w]+)+|android")


def agents(text):
    """The networks of `dumpsys connectivity`: [(number, kind, connected, its line)]. Android 11 has either order of a line's parts."""
    out = []
    for line in text.replace("\r", "").splitlines():
        if not re.search(r"NetworkAgentInfo\s*\{", line):
            continue
        number, kind = re.search(r"\bnetwork\s*\{\s*(\d+)\s*\}", line), re.search(r"\bni\s*\{\s*(?:\[type:\s*)?([A-Za-z_]+)", line)
        if number and kind:
            out.append((number[1], kind[1].upper(), re.search(r"(?<![A-Z])CONNECTED", line) is not None, line))
    return out


def networks(text, uid):
    default = re.search(r"Active default network:\s*(\d+)", text)
    found = [a for a in agents(text) if a[2]]
    # Under a VPN of an app's, the default network of the phone is the one beneath it, or the VPN itself, by the version.
    wifi = [number for number, kind, _, _ in found if kind == "WIFI"]
    vpns = [(number, line) for number, kind, _, line in found if kind == "VPN"]
    if default is None or not agents(text):
        raise ValueError("no networks")
    up = len(wifi) == 1 and default[1] in (*wifi, *(number for number, _ in vpns))
    out = [f"wifi {wifi[0] if up else '-'}", f"vpns {len(vpns)}"]
    for number, line in vpns:
        owner = re.search(r"(?:OwnerUid|EstablishingAppUid):\s*(\d+)", line)
        out.append(f"vpn {number} {'ours' if owner and owner[1] == uid else 'other'}")
    return out


ENGINE = re.compile(r"running (?:true|false)|(?:routes|settings)-held (?:true|false)|counters-since \d+")


def engine(text, uids):
    out, others, first = [], 0, set()
    for line in (line.strip() for line in text.replace("\r", "").splitlines()):
        if ENGINE.fullmatch(line) and line.split()[0] not in first:
            first.add(line.split()[0])
            out.append(line)
        elif way := re.fullmatch(r"flow-route (\S+) (\S+) (\d+)", line):
            if way[1] in uids:
                out.append(f"way {way[1]} {way[2] if re.fullmatch('direct|tool|tunnel:[0-9]+', way[2]) else 'another'} {way[3]}")
            else:
                others += int(way[3])
    return [*out, f"way-others {others}"]


class Names:
    """The names that an app of the phone may be written by: the project's own as it is, the build's own stand-ins (`other`, `other1` ...), and any other by one of ours, so that
    two of them stay two."""

    def __init__(self):
        self.given = {}

    def of(self, app):
        if app.startswith(OURS) and APP.fullmatch(app) or re.fullmatch(r"other\d*", app):
            return app
        return self.given.setdefault(app, f"other-{len(self.given) + 1}")


STATES = r"(?:\d+:(?:true|false|-))(?:\|\d+:(?:true|false|-))*"
ACCESS = r"(?:-|-?\d+:-?\d+)"
WORD, REASONS = r"[A-Za-z0-9_-]+", r"[a-z+-]+"
# By the first word of a line, what each of its fields may hold (SensorLog.kt and OpsRecord.kt write them). `app` and `cands` name apps.
FIELDS = {
    "sensor-session": {"n": r"\d+", "kind": WORD, "key": r"[\w-]+", "source": WORD, "start": r"\d+", "end": r"\d+|open", "silenced": STATES + "|-", "screen_start": WORD, "lock_start": WORD,
                       "mode_start": WORD, "screen_end": WORD, "lock_end": WORD, "mode_end": WORD, "at_observer_start": "true", "candidates": "cands", "candidates_end": "cands"},
    "sensor-mode": {"at": r"\d+", "mode": WORD, "by": WORD},
    "sensor-screen": {"at": r"\d+", "event": WORD},
    "sensor-torch": {"at": r"\d+", "camera": r"\d+", "state": WORD},
    "sensor-camera": {"at": r"\d+", "camera": r"\d+", "available": WORD},
    "sensor-recordings": {"at": r"\d+", "list": r"-|\d+:[A-Z0-9_]+:(?:true|false)(?:,\d+:[A-Z0-9_]+:(?:true|false))*"},
    "sensor-ops-grant": {"at": r"\d+", "granted": WORD},
    "sensor-ops-edge": {"at": r"\d+", "kind": WORD, "read": r"\d+|-", "grant": WORD, "running": r"\d+|-", "took_us": r"\d+|-"},
    "sensor-ops-stats": {"op": WORD, "readings": r"\d+", "failed": r"\d+", "median_us": r"\d+", "p95_us": r"\d+", "max_us": r"\d+"},
    "sensor-ops-change": {"at": r"\d+", "prev": r"\d+|-", "op": WORD, "app": "app", "uid": "uid", "mode": r"\d+|-", "running": WORD, "fg": ACCESS, "bg": ACCESS,
                          "states": rf"-|\d+:{ACCESS}(?:,\d+:{ACCESS})*", "parts": rf"-|\d+/\d+/\d+:{ACCESS}(?:,\d+/\d+/\d+:{ACCESS})*", "gone": "true"},
    # Of a reading that failed the result alone: the error's text is Android's, and may name anything.
    "sensor-ops-failed": {"at": r"\d+", "op": WORD, "result": WORD, "error": None},
}


def candidates(text, names):
    if text == "-":
        return text
    out = []
    for part in text.split(";"):
        app, *rest = part.split("/")
        if not re.fullmatch(rf"{REASONS}/{WORD}/\d+", "/".join(rest)):
            return None
        out.append("/".join([names.of(app), *rest]))
    return ";".join(out)


def observed(line, names):
    """The line with its apps under names that may be written, or None where it is of no shape known here."""
    word, *parts = line.split()
    shapes, out, ours = FIELDS.get(word), [word], False
    if shapes is None:
        return None
    for part in parts:
        key, eq, value = part.partition("=")
        if not eq or key not in shapes:
            return None
        shape = shapes[key]
        if shape is None:
            continue
        if shape == "cands":
            value = candidates(value, names)
            if value is None:
                return None
        elif shape == "app":
            value = names.of(value)
            ours = value.startswith(OURS)
        elif shape == "uid":
            value = value if ours and value.isdigit() else "-"
        elif not re.fullmatch(shape, value):
            return None
        out.append(f"{key}={value}")
    return " ".join(out)


def observer(text):
    """The observer's lines, and last how many of its own were of no shape known here."""
    names, out, withheld = Names(), [], 0
    for line in (line.strip() for line in text.replace("\r", "").splitlines()):
        if not line.startswith("sensor-"):
            continue
        kept = observed(line, names)
        withheld += kept is None
        out += [kept] if kept else []
    return out + ([f"withheld {withheld}"] if withheld else [])


LOG = re.compile(r"^\s*(\d+\.\d+)\s+\d+\s+\d+\s+I\s+ShapesLab\s*:\s+session=([A-Za-z0-9_.-]{1,80}) result=(\w+)(?: (.*))?$")


def log(text):
    out = []
    for line in text.replace("\r", "").splitlines():
        if not (m := LOG.match(line)):
            continue
        rest = " ".join(re.findall(r"\b(?:sent|late|failed|received)=\d+", m[4] or "") if m[3] == "ok" else re.findall(r"^error=[A-Za-z-]+", m[4] or ""))
        out.append(f"{m[1]} session={m[2]} result={m[3]}" + (f" {rest}" if rest else ""))
    return out


ADDRESS4 = re.compile(r"\d+(?:\.\d+){3}")
COLONS = re.compile(r"[0-9A-Fa-f]*:[0-9A-Fa-f]*:[0-9A-Fa-f:]*(?:%\w+)?")


def address6(word):
    """Whether a run of hexadecimal digits and colons is a network's address: IPv6 or a device's own."""
    word = word.split("%")[0]
    if re.fullmatch(r"[0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5}", word):
        return True
    try:
        ipaddress.IPv6Address(word)
        return any(c.isalnum() for c in word)
    except ValueError:
        return False


def clean(line):
    line = ADDRESS4.sub("ADDRESS", line)
    return COLONS.sub(lambda m: "ADDRESS" if address6(m[0]) or address6(m[0].rstrip(":")) or address6(m[0].strip(":")) else m[0], line)


def microphone(text):
    """How many recordings are active and how many apps stand in Android's record as using the microphone now. The heads of both dumps must be there: without them nothing
    was read, and nought would be a guess."""
    audio, mark, record = text.replace("\r", "").partition("@record")
    head = re.search(r"RecordActivityMonitor dump time:", audio)
    recording = len(re.findall(r"^riid \d+; active\? true", audio, re.MULTILINE)) if head else "unread"
    # Android 11's record of one operation: a line "Running start at: ..." for each app that uses it now.
    running = len(re.findall(r"^\s*Running start at:", record, re.MULTILINE)) if mark and re.search(r"Current AppOps Service state:", record) else "unread"
    return [f"recording {recording}", f"running {running}"]


def own(text):
    """This computer's address in the network of the phone's, private both."""
    phone, _, text = text.partition("\n")
    there, found = ipaddress.IPv4Interface(phone.strip()), []
    for one in re.findall(r"\binet (\d+(?:\.\d+){3}/\d+)", text):
        here = ipaddress.IPv4Interface(one)
        if here.ip != there.ip and here.ip in there.network and here.ip.is_private and here.network.prefixlen < 32:
            found.append(str(here.ip))
    if not found:
        raise ValueError("no address")
    return [min(found)]


def listen(phone, host, ports, seconds):
    """The ports of `ports` that nothing from the phone reached within so many seconds."""
    sockets, came = {}, set()
    for port in ports:
        number, kind = port.split("/")
        s = socket.socket(socket.AF_INET, socket.SOCK_STREAM if kind == "tcp" else socket.SOCK_DGRAM)
        if kind == "tcp":
            s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        s.bind((host, int(number)))
        if kind == "tcp":
            s.listen(4)
        sockets[s] = port
    print("listening", flush=True)
    until = time.monotonic() + seconds
    while len(came) < len(ports) and (left := until - time.monotonic()) > 0:
        for s in select.select(list(sockets), [], [], left)[0]:
            if sockets[s].endswith("tcp"):
                conn, source = s.accept()
                conn.close()
            else:
                _, source = s.recvfrom(100)
            if source[0] == phone:
                came.add(sockets[s])
    return [port for port in ports if port not in came]


def main(args):
    what = args[0] if args else ""
    if what == "clean":
        for line in sys.stdin:
            print(clean(line.rstrip("\n")), flush=True)
        return 0
    if what == "listen":
        phone, host = sys.stdin.readline().split()
        out = listen(phone, host, args[1:-1], float(args[-1]))
        print("missed", *out)
        return int(bool(out))
    text = sys.stdin.buffer.read().decode("utf-8", "replace")
    say = {"networks": lambda: networks(text, args[1]), "engine": lambda: engine(text, args[1:]), "observer": lambda: observer(text), "log": lambda: log(text),
           "microphone": lambda: microphone(text), "own": lambda: own(text)}
    if what not in say:
        print(__doc__, file=sys.stderr)
        return 2
    for line in say[what]():
        print(line)
    return 0


def quiet(kind, *_):
    """An error's kind alone: its message may hold what was read."""
    print(f"reads.py: a reading failed ({kind.__name__})", file=sys.stderr)


if __name__ == "__main__":
    sys.excepthook = quiet
    sys.exit(main(sys.argv[1:]))
