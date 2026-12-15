#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Sums up an emulator's capture for a gaps run (lab/run.sh, ADR 0048): the packets, the connections (SYNs) and
# datagrams to the lab's server, the packets that hold the probe's payloads, and each distinct name under
# .gaps.example that a DNS packet holds, so that a row can tell which of the probe's lookups left the virtual
# phone. It prints nothing else of the capture, which stays on the machine that ran it.
#
#   python3 -I lab/capture-summary.py CAPTURE.pcap [LOCKDOWN.txt] > capture.txt
#   python3 -I lab/capture-summary.py --self-test
#
# With a lockdown boot's facts (M4), only the packets inside its windows are summed (the "<w> window edge=open|close
# host=<ms>" lines; a window with no close ends where the next opens, or at the capture's end): the set-up gap between
# lockdown set and the tunnel up is never read (M4's review, minor 9).
import struct
import sys
from collections import Counter

SUFFIX = b"\x04gaps\x07example\x00"


def windows(text):
    """The windows' spans (open ms, close ms or None) of a lockdown boot's facts, in their order."""
    opened, closed = [], {}
    for line in text.splitlines():
        f = line.split()
        if len(f) >= 4 and f[1] == "window":
            keys = dict(w.split("=", 1) for w in f[2:] if "=" in w)
            if not keys.get("host", "").isdigit():
                continue
            if keys.get("edge") == "open" and f[0] not in [n for n, _ in opened]:
                opened.append((f[0], int(keys["host"])))
            elif keys.get("edge") == "close":
                closed[f[0]] = int(keys["host"])
    spans = []
    for i, (name, start) in enumerate(opened):
        spans.append((start, closed.get(name, opened[i + 1][1] if i + 1 < len(opened) else None)))
    return spans


def main(path, facts=None):
    data = open(path, "rb").read()
    endian = "<" if data[:4] == b"\xd4\xc3\xb2\xa1" else ">"
    link = struct.unpack(endian + "I", data[20:24])[0]
    spans = windows(facts) if facts is not None else None
    at, packets, to = 24, 0, Counter()
    patterns = {"gaps-loopback": b"gaps-loopback", "gaps-short-lived": b"gaps-short-lived", "gaps.example": SUFFIX}
    hits = Counter()
    names = set()
    while at + 16 <= len(data):
        sec, usec, caplen = struct.unpack(endian + "3I", data[at:at + 12])
        frame = data[at + 16:at + 16 + caplen]
        at += 16 + caplen
        t = sec * 1000 + usec // 1000
        if spans is not None and not any(start <= t and (close is None or t < close) for start, close in spans):
            continue
        packets += 1
        for name, pattern in patterns.items():
            if pattern in frame:
                hits[name] += 1
        # The label before ".gaps.example": its length byte, then that many printable bytes.
        start = frame.find(SUFFIX)
        while start > 0:
            for length in range(1, min(63, start - 1) + 1):
                label = frame[start - length:start]
                if frame[start - length - 1] == length and all(48 <= b <= 57 or 97 <= b <= 122 or b == 45 for b in label):
                    names.add(label.decode() + ".gaps.example")
                    break
            start = frame.find(SUFFIX, start + 1)
        ip = frame[14:] if link == 1 and frame[12:14] in (b"\x08\x00", b"\x86\xdd") else b""
        if not (ip[:1] and ip[0] >> 4 == 4 and len(ip) >= 24):
            continue
        proto, header, dst = ip[9], (ip[0] & 15) * 4, ".".join(str(b) for b in ip[16:20])
        l4 = ip[header:]
        if proto in (6, 17) and len(l4) >= 4:
            port = struct.unpack("!H", l4[2:4])[0]
            if dst == "10.0.2.2" and port in (8792, 8793, 8796):
                if proto == 17:
                    to[("udp", f"{dst}:{port}")] += 1
                elif len(l4) >= 14 and l4[13] & 0x12 == 0x02:
                    to[("tcp-syn", f"{dst}:{port}")] += 1
    print(f"packets {packets}")
    for (kind, where), n in sorted(to.items()):
        print(f"to {kind} {where} {n}")
    for name in patterns:
        print(f"pattern {name} {hits[name]}")
    for name in sorted(names):
        print(f"query {name}")


def self_test():
    import contextlib, io, os, tempfile
    def frame(t_ms, payload):
        body = b"\0" * 14 + payload
        return struct.pack("<4I", t_ms // 1000, (t_ms % 1000) * 1000, len(body), len(body)) + body
    pcap = struct.pack("<IHHiIII", 0xA1B2C3D4, 2, 4, 0, 0, 65535, 1) + frame(500, b"gaps-short-lived") + frame(1500, b"x") + frame(2500, b"gaps-loopback")
    with tempfile.TemporaryDirectory() as tmp:
        path = os.path.join(tmp, "c.pcap")
        with open(path, "wb") as f:
            f.write(pcap)
        whole, cut = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(whole):
            main(path)
        with contextlib.redirect_stdout(cut):
            main(path, "idle window edge=open host=1000 device=- res=none\nidle window edge=close host=2000 device=- res=none\n"
                       "p1 window edge=open host=2400 device=- res=none\np1 window edge=close host=2450 device=- res=none cut=tunnel-down\n")
    problems = []
    if "packets 3" not in whole.getvalue() or "pattern gaps-short-lived 1" not in whole.getvalue():
        problems.append("the whole capture: " + whole.getvalue())
    if "packets 1" not in cut.getvalue() or "pattern gaps-short-lived 0" not in cut.getvalue() or "pattern gaps-loopback 0" not in cut.getvalue():
        problems.append("the windows only: " + cut.getvalue())
    for p in problems:
        print("capture-summary self-test: " + p, file=sys.stderr)
    if problems:
        sys.exit(1)
    print("capture-summary self-test: the whole capture, and a lockdown boot's windows only, summed right")


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    elif len(sys.argv) == 3:
        main(sys.argv[1], open(sys.argv[2], encoding="utf-8").read())
    else:
        main(sys.argv[1])
