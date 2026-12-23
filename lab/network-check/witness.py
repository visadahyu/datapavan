#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The network-check lab's witness: what crossed each interface of its network namespace, one JSON line a TCP, UDP or
ICMP packet, or a piece of an IP packet ("fragment"): headers and a digest only. It is apart from the box, so
that the box's own log is never its only proof.

    python3 -I witness.py OUT NAME=INTERFACE ...      until SIGTERM; "ready" in OUT.ready

A line: at (NAME), t, out (it left by this interface), proto, src, sport, dst, dport, flags, seq, size (its payload),
length (the whole IP packet's), digest (of the transport header and payload, the checksum left out). The last line
counts what the witness missed."""

import hashlib
import ipaddress
import json
import os
import selectors
import signal
import socket
import struct
import sys

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import packet as pk  # noqa: E402

ETH_P_ALL = 3
SOL_PACKET, PACKET_STATISTICS = 263, 6
PACKET_OUTGOING = 4
SO_TIMESTAMPNS = 35
ICMP, ICMP6 = 1, 58
# Neighbour discovery and multicast listener reports: the link's own talk.
LINK_ICMP6 = {130, 131, 132, 133, 134, 135, 136, 143}


def describe(raw):
    p = pk.parse(raw)
    if p is None:
        if pk.is_fragment(raw):
            four = raw[0] >> 4 == 4
            src, dst = (raw[12:16], raw[16:20]) if four else (raw[8:24], raw[24:40])
            data = raw[(raw[0] & 15) * 4:int.from_bytes(raw[2:4], "big")] if four else raw[40:]
            return {"proto": "fragment", "src": str(ipaddress.ip_address(src)), "sport": 0,
                    "dst": str(ipaddress.ip_address(dst)), "dport": 0, "flags": 0, "seq": 0, "size": len(data),
                    "digest": hashlib.sha256(raw[4:8] + data if four else data).hexdigest()[:16]}
        if raw and raw[0] >> 4 == 4 and raw[9] == ICMP:
            at, src, dst = (raw[0] & 15) * 4, raw[12:16], raw[16:20]
        elif len(raw) > 40 and raw[0] >> 4 == 6 and raw[6] == ICMP6 and raw[40] not in LINK_ICMP6:
            at, src, dst = 40, raw[8:24], raw[24:40]
        else:
            return None
        return {"proto": "icmp", "src": str(ipaddress.ip_address(src)), "sport": 0,
                "dst": str(ipaddress.ip_address(dst)), "dport": 0, "flags": raw[at], "seq": 0,
                "size": len(raw) - at, "digest": hashlib.sha256(raw[at:]).hexdigest()[:16]}
    zero = p.l4 + {pk.TCP: 16, pk.UDP: 6}.get(p.proto, 2)
    digest = hashlib.sha256(p.raw[p.l4:zero] + p.raw[zero + 2:]).hexdigest()[:16]
    return {"proto": pk.NAMES[p.proto], "src": p.src, "sport": p.sport, "dst": p.dst,
            "dport": p.dport, "flags": p.flags, "seq": p.seq, "size": p.size, "digest": digest}


def main():
    out, *points = sys.argv[1:]
    selector = selectors.DefaultSelector()
    taps = []
    for point in points:
        name, interface = point.split("=")
        tap = socket.socket(socket.AF_PACKET, socket.SOCK_DGRAM, socket.htons(ETH_P_ALL))
        tap.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 8 << 20)
        tap.setsockopt(socket.SOL_SOCKET, SO_TIMESTAMPNS, 1)
        tap.bind((interface, ETH_P_ALL))
        tap.setblocking(False)
        selector.register(tap, selectors.EVENT_READ, name)
        taps.append(tap)
    ours, theirs = socket.socketpair()
    signal.signal(signal.SIGTERM, lambda *_: theirs.send(b"x"))
    selector.register(ours, selectors.EVENT_READ, None)
    open(out + ".ready", "w").close()
    # Kept as they come and described at the end: describing takes longer than the next packet does to come.
    going, came = True, []
    while going:
        for key, _ in selector.select():
            if key.data is None:
                going = False
                continue
            while True:
                try:
                    raw, control, _, peer = key.fileobj.recvmsg(65536, 64)
                except BlockingIOError:
                    break
                came.append((key.data, raw, control[0][2], peer[2] == PACKET_OUTGOING))
    missed = sum(struct.unpack("=II", tap.getsockopt(SOL_PACKET, PACKET_STATISTICS, 8))[1] for tap in taps)
    with open(out, "w") as file:
        for name, raw, stamp, outgoing in came:
            line = describe(raw)
            if line is None:
                continue
            seconds, nanos = struct.unpack("=qq", stamp)
            four = raw[0] >> 4 == 4
            line["length"] = int.from_bytes(raw[2:4], "big") if four else 40 + int.from_bytes(raw[4:6], "big")
            print(json.dumps({"at": name, "t": seconds + nanos / 1e9, "out": outgoing, **line}), file=file)
        print(json.dumps({"at": "end", "missed": missed}), file=file)


if __name__ == "__main__":
    main()
