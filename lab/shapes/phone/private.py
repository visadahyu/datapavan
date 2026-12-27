#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Whether anything kept of the study on the phone holds what is somebody's own. It is the second line: nothing of it is written in the first place (reads.py, run.sh).

    ... | private.py known                what there is to look for, out of the phone's and this computer's own answers on the standard input, for the runner's memory alone;
                                          ends 3, and gives nothing, where not all of it was read
    ... | private.py look UID,UID... PATH...     looks for it, given as `known` prints it, in every file under these paths; the UIDs are the study's own apps'.
                                          Ends 0 where nothing is found, 1 where something is

`known` reads sections, each after a line "@NAME": @serial; @phone, `ip -o addr` and `ip -o link` of the phone; @here, the same of this computer; @wifi, the phone's `dumpsys wifi`;
@packages, its `pm list packages -U`.

Looked for: the serial; every address of either, IPv4 and IPv6, and any other that a file holds; any device's own address (MAC), with its colons or without; the name of the
phone's Wi-Fi; every package of the phone that is not the project's; and other apps' UIDs, where a file says of a number that it is one, and in the engine's traces. **A find is told by
its file and its kind,** never by its text."""
import ipaddress
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]
import reads  # noqa: E402
import tracefile  # noqa: E402

SECTIONS = ("serial", "phone", "here", "wifi", "packages")
MAC = re.compile(r"(?<![0-9A-Fa-f:-])[0-9A-Fa-f]{2}([:-])[0-9A-Fa-f]{2}(?:\1[0-9A-Fa-f]{2}){4}(?![0-9A-Fa-f:-])")
# Where a number is said to be a UID: "uid=10123", "OwnerUid: 10123", "UID 10123", "u0a123", "u0_a123", and the lines of the study's own files.
UIDS = re.compile(r"uids?\W{1,3}(\d{4,})|\bu\d+_?a(\d+)\b|^way (\S+) |^[A-Z] (\d+)$|^\s*\"[A-Z]\": (\d+),?$", re.IGNORECASE | re.MULTILINE)
# To whoever reads it at the phone's first start: what is there instead, and where it is mended.
NO_NAME = ("the Wi-Fi's name: `dumpsys wifi` has no line `mWifiInfo SSID: \"NAME\", BSSID: ...` with a name on this phone. Look on your own terminal at `adb shell dumpsys wifi | grep -m3 SSID`, say "
           "to nobody what the name is but only how the line is written, and have `known` in private.py read it so")
LOOPBACK = ("127.0.0.1", "::1", "0.0.0.0")


def known(text):
    """([(kind, what)] to look for, what of it was not read)."""
    parts, now, lacks = {}, None, []
    for line in text.replace("\r", "").splitlines():
        if line.startswith("@") and line[1:] in SECTIONS:
            now = parts.setdefault(line[1:], [])
        elif now is not None:
            now.append(line)
    out = {("serial", line.strip()) for line in parts.get("serial", ()) if line.strip()}
    for of in ("phone", "here"):
        whole = "\n".join(parts.get(of, ()))
        addresses = {("address", a.lower()) for a in re.findall(r"\binet6? ([0-9A-Fa-f:.]+)", whole) if a not in LOOPBACK}
        macs = {("mac", m.lower()) for m in re.findall(r"\blink/\w+ ((?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2})", whole) if set(m) - set("0:")}
        whose = "the phone's" if of == "phone" else "this computer's"
        lacks += ([] if addresses else [f"{whose} addresses"]) + ([] if macs or of == "here" else ["the phone's own device address"])
        out |= addresses | macs
    # The network the phone is on, as Android says it of itself: the first is enough, and saved networks' names are not asked for.
    for line in parts.get("wifi", ()):
        # In quotes where there is one; "<none>" and "<unknown ssid>" are Android's words for none.
        if "mWifiInfo" in line and (name := re.search(r'SSID: (?:"([^"]+)"|([^"<][^"]*)), BSSID: ', line)):
            out.add(("wifi", name[1] or name[2]))
            break
    for package, uid in re.findall(r"^package:(\S+)(?: uid:(\d+))?", "\n".join(parts.get("packages", ())), re.MULTILINE):
        # "android" and the like are words; a package that somebody installed has a dot.
        if "." in package and not package.startswith(reads.OURS):
            out.add(("package", package))
    kinds = {kind for kind, _ in out}
    lacks += [words for kind, words in (("serial", "the serial"), ("wifi", NO_NAME), ("package", "the other apps' names")) if kind not in kinds]
    return sorted(out), lacks


def found(data, what, ours):
    """The kinds of what somebody's own a file's bytes hold."""
    kinds, text = set(), data.decode("utf-8", "replace")
    low = text.lower()
    for kind, one in what:
        if kind in ("serial", "address", "mac"):
            if one.lower() in low or kind == "mac" and one.replace(":", "") in low:
                kinds.add({"serial": "the serial", "address": "an address", "mac": "a device's own address"}[kind])
        # A name that is a part of another word is none.
        elif one in text and re.search(rf"(?<![\w.]){re.escape(one)}(?![\w])", text):
            kinds.add({"wifi": "the Wi-Fi's name", "package": "another app's name"}[kind])
    if data[:4] == tracefile.MAGIC:
        try:
            trace = tracefile.decode([data])
        except tracefile.TraceError:
            # Whose packets a cut one holds nobody can say. The runner keeps none (put_away): one that is there has another story, and somebody reads it.
            return kinds | {"a packet trace that is not whole, and so cannot be searched,"}
        if {e.uid for e in trace.events if isinstance(e, tracefile.Packet)} - ours:
            kinds.add("another app's UID")
        return kinds
    if MAC.search(text):
        kinds.add("a device's own address")
    if any(a not in LOOPBACK for a in re.findall(r"(?<![\w.])\d{1,3}(?:\.\d{1,3}){3}(?![\w.])", text)) or any(is6(m[0]) for m in reads.COLONS.finditer(text)):
        kinds.add("an address")
    for match in UIDS.finditer(text):
        number = match[1] or match[2] and 10_000 + int(match[2]) or match[3] or match[4] or match[5]
        if str(number).isdigit() and int(number) not in ours:
            kinds.add("another app's UID")
    return kinds


def is6(word):
    if word in LOOPBACK:
        return False
    try:
        ipaddress.IPv6Address(word)
        return any(c.isalnum() for c in word)
    except ValueError:
        return False


def files(paths):
    for path in paths:
        if os.path.isdir(path):
            for at, _, names in sorted(os.walk(path)):
                yield from (os.path.join(at, name) for name in sorted(names))
        else:
            yield path


def look(what, ours, paths):
    """[(file, as it is under the folder of its path, kind)] of every find."""
    out = []
    for top in paths:
        for path in files([top]):
            with open(path, "rb") as f:
                data = f.read()
            at = os.path.relpath(path, os.path.dirname(os.path.abspath(top)))
            out += [(at, kind) for kind in sorted(found(data, what, ours))]
            # A file's name is kept as well, and then not told.
            out += [(os.path.dirname(at) or ".", f"{kind}, as a file's name,") for kind in sorted(found(os.path.basename(path).encode(), what, ours))]
    return out


def main(args):
    if args[:1] == ["known"] and len(args) == 1:
        what, lacks = known(sys.stdin.buffer.read().decode("utf-8", "replace"))
        if lacks:
            print(f"could not be read, and so could not be looked for: {', '.join(lacks)}", file=sys.stderr)
            return 3
        for kind, one in what:
            print(kind, one)
        return 0
    if args[:1] == ["look"] and len(args) > 2:
        what = [tuple(line.split(" ", 1)) for line in sys.stdin.read().splitlines() if " " in line]
        if not what:
            print("nothing to look for was given")
            return 3
        finds = look(what, {int(uid) for uid in args[1].split(",")}, args[2:])
        for path, kind in finds:
            print(f"{kind} in {path}")
        return int(bool(finds))
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.excepthook = reads.quiet
    sys.exit(main(sys.argv[1:]))
