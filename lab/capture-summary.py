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
# lockdown set and the tunnel up is never read (M4's review, minor 9). The capture's clock is first checked against the
# host's, as lab/lockdown-flows.py does (the same rule, kept the same in both): the first frame that holds the probe's
# p0 payload against the facts' "p0 event what=payloads host=<ms>", the capture shifted by a whole number of quarter
# hours (at most 14 hours) and the rest within 15 s; otherwise nothing is summed, and a "clock answer=refused" line
# says why (the smoke runs of 2026-12-15: the emulator's dump was off the host's clock by the host's offset from UTC). The
# shift's size is never printed, only whether there was one (the project keeps the local time zone out of all it publishes).
import struct
import sys
from collections import Counter

SUFFIX = b"\x04gaps\x07example\x00"
P0_MARKER = b"gaps-lockdown p0"
ZONE_STEP_MS = 15 * 60 * 1000
MAX_SHIFT_MS = 14 * 3600 * 1000
CLOCK_TOLERANCE_MS = 15 * 1000


def clock(times_and_frames, text):
    """(shift ms, residual ms, None), or (None, None, why): lab/lockdown-flows.py's clock_of, the same rule."""
    event = None
    for line in text.splitlines():
        f = line.split()
        if len(f) >= 3 and f[0] == "p0" and f[1] == "event":
            keys = dict(w.split("=", 1) for w in f[2:] if "=" in w)
            if keys.get("what") == "payloads" and keys.get("host", "").isdigit():
                event = int(keys["host"])
                break
    if event is None:
        return None, None, "no-p0-payloads-event"
    marker = next((t for t, frame in times_and_frames if P0_MARKER in frame), None)
    if marker is None:
        return None, None, "no-p0-marker"
    offset = event - marker
    shift = round(offset / ZONE_STEP_MS) * ZONE_STEP_MS
    residual = offset - shift
    # Never the offset itself in the reason: with the shift, it would say the machine's zone (the review of 2026-12-17).
    if abs(shift) > MAX_SHIFT_MS:
        return None, None, "shift-beyond-14h"
    if abs(residual) > CLOCK_TOLERANCE_MS:
        return None, None, f"residual={residual}"
    return shift, residual, None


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
    records = []
    at = 24
    while at + 16 <= len(data):
        sec, usec, caplen = struct.unpack(endian + "3I", data[at:at + 12])
        records.append((sec * 1000 + usec // 1000, data[at + 16:at + 16 + caplen]))
        at += 16 + caplen
    shift = 0
    if spans is not None:
        shift, residual, why = clock(records, facts)
        if why is not None:
            print(f"clock answer=refused why={why}")
            spans, shift = [], 0
        else:
            print(f"clock answer=checked source=p0-marker shifted={'yes' if shift else 'no'} residual={residual}")
    packets, to = 0, Counter()
    patterns = {"gaps-loopback": b"gaps-loopback", "gaps-short-lived": b"gaps-short-lived", "gaps.example": SUFFIX}
    hits = Counter()
    names = set()
    for t, frame in records:
        t += shift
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
    pcap = (struct.pack("<IHHiIII", 0xA1B2C3D4, 2, 4, 0, 0, 65535, 1) + frame(500, b"gaps-short-lived") + frame(1500, b"x")
            + frame(1600, b"gaps-lockdown p0") + frame(2500, b"gaps-loopback"))
    facts = ("idle window edge=open host=1000 device=- res=none\nidle window edge=close host=2000 device=- res=none\n"
             "p0 event what=payloads host=1590 device=- res=none\n"
             "p1 window edge=open host=2400 device=- res=none\np1 window edge=close host=2450 device=- res=none cut=tunnel-down\n")
    ahead = "\n".join(" ".join(w if not w.startswith("host=") else f"host={int(w[5:]) + 18_000_000}" for w in line.split())
                      for line in facts.splitlines())
    with tempfile.TemporaryDirectory() as tmp:
        path = os.path.join(tmp, "c.pcap")
        with open(path, "wb") as f:
            f.write(pcap)
        whole, cut, behind, refused = io.StringIO(), io.StringIO(), io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(whole):
            main(path)
        with contextlib.redirect_stdout(cut):
            main(path, facts)
        with contextlib.redirect_stdout(behind):
            main(path, ahead)
        with contextlib.redirect_stdout(refused):
            main(path, facts.replace("what=payloads", "what=quiet"))
    problems = []
    if "packets 4" not in whole.getvalue() or "pattern gaps-short-lived 1" not in whole.getvalue() or "clock" in whole.getvalue():
        problems.append("the whole capture: " + whole.getvalue())
    if ("clock answer=checked source=p0-marker shifted=no residual=-10" not in cut.getvalue() or "packets 2" not in cut.getvalue()
            or "pattern gaps-short-lived 0" not in cut.getvalue() or "pattern gaps-loopback 0" not in cut.getvalue()):
        problems.append("the windows only: " + cut.getvalue())
    # A capture 5 hours behind the host's clock (the smoke runs of 2026-12-15): shifted by the zone step, the same sums.
    if "clock answer=checked source=p0-marker shifted=yes residual=-10" not in behind.getvalue() or "packets 2" not in behind.getvalue():
        problems.append("a capture behind the host's clock: " + behind.getvalue())
    # A clock that cannot be checked: nothing summed.
    if "clock answer=refused why=no-p0-payloads-event" not in refused.getvalue() or "packets 0" not in refused.getvalue():
        problems.append("a clock not checked: " + refused.getvalue())
    for p in problems:
        print("capture-summary self-test: " + p, file=sys.stderr)
    if problems:
        sys.exit(1)
    print("capture-summary self-test: the whole capture, and a lockdown boot's windows only on a checked clock, summed right")


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    elif len(sys.argv) == 3:
        main(sys.argv[1], open(sys.argv[2], encoding="utf-8").read())
    else:
        main(sys.argv[1])
