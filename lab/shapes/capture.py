# SPDX-License-Identifier: Apache-2.0
"""Turns a capture of the shell app's traffic (an emulator's -tcpdump file) into a packet trace (tracefile.py), for the
smoke runs made before the engine writes one: it proves the chain from the app to the table, not what the engine counts.

Only packets between the peer's session ports (PORT + 1 to PORT + 3, peer.py) and one other address are read; nothing of any
other packet is kept or said, and no address or port reaches the trace. Every packet is given one UID, since a capture
names no app. `tunnelled` reads the other kind, a session through the lab's WireGuard peer: of what is in the tunnel only the number of
packets and their padded lengths can be seen. Its clock is the computer's wall clock alone: the time since the start is the difference of it, so a clock set
while the capture ran cannot be told from it.
"""
import struct

from tracefile import TCP, UDP, Packet, Trace, TraceError

ETHERNET, IPV4 = 1, 0x0800


def packets(blob):
    """Each packet of a classic pcap file as (us since 1970, its Ethernet frame, its length on the wire)."""
    if len(blob) < 24:
        raise TraceError("shorter than a capture's header")
    magic = blob[:4]
    order, unit = {b"\xd4\xc3\xb2\xa1": ("<", 1), b"\xa1\xb2\xc3\xd4": (">", 1), b"\x4d\x3c\xb2\xa1": ("<", 1000), b"\xa1\xb2\x3c\x4d": (">", 1000)}.get(magic, (None, 0))
    if order is None:
        raise TraceError("not a pcap file")
    if struct.unpack_from(order + "I", blob, 20)[0] & 0xFFFF != ETHERNET:
        raise TraceError("a capture of another link than Ethernet")
    at = 24
    while at + 16 <= len(blob):
        seconds, part, held, whole = struct.unpack_from(order + "4I", blob, at)
        at += 16
        if at + held > len(blob):
            break  # the last packet of a capture stopped by a kill
        yield seconds * 1_000_000 + part // unit, blob[at : at + held], whole
        at += held


def trace(blob, port, uid):
    """The trace of what crossed the peer's session ports, `port` + 1 to `port` + 3."""
    return _between(blob, range(port + 1, port + 4), uid)


# A WireGuard data message: its type, three reserved bytes, the receiver, the counter; then the packet, padded, and a tag of 16.
DATA, AROUND = b"\x04\0\0\0", 32


def tunnelled(blob, port, uid):
    """The data messages to and from the WireGuard peer at `port`, each as a packet whose payload and whole length are the padded
    length of the packet inside. A keepalive, which holds none, is left out."""

    def inside(payload):
        if payload[:4] != DATA or len(payload) <= AROUND:
            return None
        return len(payload) - AROUND

    return _between(blob, range(port, port + 1), uid, inside)


def _between(blob, ports, uid, inside=None):
    out, start, flows = None, 0, {}
    for us, frame, _ in packets(blob):
        if len(frame) < 34 or struct.unpack_from(">H", frame, 12)[0] != IPV4:
            continue
        ip = 14
        header = (frame[ip] & 15) * 4
        protocol = frame[ip + 9]
        if frame[ip] >> 4 != 4 or protocol not in (TCP, UDP):
            continue
        length, _, fragment = struct.unpack_from(">HHH", frame, ip + 2)
        if fragment & 0x1FFF:
            continue  # a later part of a packet: no ports in it
        if len(frame) < ip + header + (20 if protocol == TCP else 8):
            continue
        source, destination = struct.unpack_from(">HH", frame, ip + header)
        if (source in ports) == (destination in ports):
            continue
        if fragment & 0x2000:
            raise TraceError("a packet of the session in fragments")
        down = source in ports
        inner = (frame[ip + header + 12] >> 4) * 4 if protocol == TCP else 8
        payload = length - header - inner
        if inside:
            if protocol != UDP or (payload := inside(frame[ip + header + 8 : ip + length])) is None:
                continue
            length = payload
        if out is None:
            start = us
            out = Trace(us // 1000, 0)
        flow = flows.setdefault((protocol, destination if down else source, source if down else destination), len(flows) + 1)
        if us < start:
            raise TraceError("the capture's clock went back")
        out.events.append(Packet(us - start, us // 1000, flow, uid, down, payload, length, protocol))
    if out is None:
        raise TraceError("no packet of a session in the capture")
    return out
