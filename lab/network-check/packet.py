# SPDX-License-Identifier: Apache-2.0
"""Packets, DNS messages and ClientHellos as the network-check lab's box reads and writes them. Python's standard
library only. A packet the parser does not know (fragments, extension headers, other protocols) is None: the box
passes it and counts it."""

import ipaddress
import struct

TCP, UDP = 6, 17
FIN, SYN, RST, PSH, ACK = 1, 2, 4, 8, 16
A, AAAA = 1, 28
NXDOMAIN = 3


class Packet:
    __slots__ = ("raw", "family", "proto", "src", "dst", "sport", "dport", "seq", "ack", "flags", "l4", "data_at")

    @property
    def payload(self):
        return self.raw[self.data_at:]

    @property
    def size(self):
        return len(self.raw) - self.data_at


def parse(raw):
    """The TCP or UDP packet in raw, an IP packet, or None."""
    if len(raw) < 20:
        return None
    p = Packet()
    version = raw[0] >> 4
    if version == 4:
        l4, total = (raw[0] & 15) * 4, int.from_bytes(raw[2:4], "big")
        if int.from_bytes(raw[6:8], "big") & 0x3FFF:
            return None
        p.proto, src, dst = raw[9], raw[12:16], raw[16:20]
    elif version == 6 and len(raw) >= 40:
        l4, total = 40, 40 + int.from_bytes(raw[4:6], "big")
        p.proto, src, dst = raw[6], raw[8:24], raw[24:40]
    else:
        return None
    raw = raw[:total]
    p.raw, p.family, p.l4 = raw, version, l4
    p.src, p.dst = str(ipaddress.ip_address(src)), str(ipaddress.ip_address(dst))
    p.seq = p.ack = p.flags = 0
    if p.proto == TCP and len(raw) >= l4 + 20:
        p.sport, p.dport, p.seq, p.ack, offset, p.flags = struct.unpack("!HHIIBB", raw[l4:l4 + 14])
        p.data_at = l4 + (offset >> 4) * 4
    elif p.proto == UDP and len(raw) >= l4 + 8:
        p.sport, p.dport = struct.unpack("!HH", raw[l4:l4 + 4])
        p.data_at = l4 + 8
    else:
        return None
    return p


def checksum(data):
    if len(data) % 2:
        data += b"\0"
    total = sum(struct.unpack("!%dH" % (len(data) // 2), data))
    while total >> 16:
        total = (total & 0xFFFF) + (total >> 16)
    return ~total & 0xFFFF


def ip_packet(src, dst, proto, segment, ttl=64):
    """An IP packet carrying segment, whose own checksum field is still zero."""
    src, dst = ipaddress.ip_address(src), ipaddress.ip_address(dst)
    at = {TCP: 16, UDP: 6}[proto]
    pseudo = src.packed + dst.packed + (struct.pack("!BBH", 0, proto, len(segment)) if src.version == 4
                                        else struct.pack("!II", len(segment), proto))
    value = checksum(pseudo + segment)
    if proto == UDP and value == 0:
        value = 0xFFFF
    segment = segment[:at] + struct.pack("!H", value) + segment[at + 2:]
    if src.version == 4:
        head = struct.pack("!BBHHHBBH", 0x45, 0, 20 + len(segment), 0, 0x4000, ttl, proto, 0) + src.packed + dst.packed
        head = head[:10] + struct.pack("!H", checksum(head)) + head[12:]
    else:
        head = struct.pack("!IHBB", 6 << 28, len(segment), proto, ttl) + src.packed + dst.packed
    return head + segment


def tcp_packet(src, sport, dst, dport, seq, ack, flags, payload=b""):
    return ip_packet(src, dst, TCP, struct.pack("!HHIIBBHHH", sport, dport, seq & 0xFFFFFFFF, ack & 0xFFFFFFFF,
                                               5 << 4, flags, 0, 0, 0) + payload)


def udp_packet(src, sport, dst, dport, payload):
    return ip_packet(src, dst, UDP, struct.pack("!HHHH", sport, dport, 8 + len(payload), 0) + payload)


class Dns:
    """The header and the one question of a DNS message."""

    def __init__(self, message):
        self.id, self.flags, questions, self.answers = struct.unpack("!HHHH", message[:8])
        if questions != 1:
            raise ValueError("not one question")
        labels, at = [], 12
        while message[at]:
            if message[at] > 63:
                raise ValueError("a compressed question")
            labels.append(message[at + 1:at + 1 + message[at]].decode("ascii").lower())
            at += 1 + message[at]
        self.name = ".".join(labels)
        self.type, _ = struct.unpack("!HH", message[at + 1:at + 5])
        self.question = message[12:at + 5]
        self.response = bool(self.flags & 0x8000)
        self.rcode = self.flags & 15


def dns(message):
    try:
        return Dns(message)
    except (ValueError, IndexError, struct.error):
        return None


def dns_query(ident, name, qtype):
    labels = b"".join(bytes([len(part)]) + part.encode("ascii") for part in name.split(".")) + b"\0"
    return struct.pack("!HHHHHH", ident, 0x0100, 1, 0, 0, 0) + labels + struct.pack("!HH", qtype, 1)


def dns_answer(question, addresses, ttl, rcode=0):
    """An answer to question (a Dns) with these addresses, those of the type it asked for."""
    records = b""
    count = 0
    for address in addresses:
        packed = ipaddress.ip_address(address).packed
        if len(packed) == {A: 4, AAAA: 16}.get(question.type):
            records += struct.pack("!HHHIH", 0xC00C, question.type, 1, ttl, len(packed)) + packed
            count += 1
    flags = 0x8080 | question.flags & 0x0100 | rcode
    return struct.pack("!HHHHHH", question.id, flags, 1, count, 0, 0) + question.question + records


def dns_addresses(message):
    """The A and AAAA addresses in an answer whose names are pointers or plain."""
    question = Dns(message)
    at, found = 12 + len(question.question), []
    for _ in range(question.answers):
        while message[at] and message[at] < 192:
            at += 1 + message[at]
        at += 2 if message[at] >= 192 else 1
        kind, _, _, length = struct.unpack("!HHIH", message[at:at + 10])
        at += 10
        if kind in (A, AAAA):
            found.append(str(ipaddress.ip_address(message[at:at + length])))
        at += length
    return found


# What client_hello() found: a name; NO_NAME, a whole hello without one or bytes that are no hello; MORE, a hello
# that goes on past the bytes given.
NO_NAME, MORE = object(), object()


def client_hello(data, partial=False):
    """The server name in the TLS ClientHello that data starts with. A record cut short is MORE, unless partial is
    true and the name is whole in the bytes there are. A hello spread over several records is not joined."""
    if data and data[0] != 22:
        return NO_NAME
    if len(data) < 9:
        return MORE
    if data[5] != 1:
        return NO_NAME
    end = 5 + int.from_bytes(data[3:5], "big")
    if len(data) < end and not partial:
        return MORE
    try:
        body = data[9:end]
        at = 34
        at += 1 + body[at]
        at += 2 + int.from_bytes(body[at:at + 2], "big")
        at += 1 + body[at]
        stop = at + 2 + int.from_bytes(body[at:at + 2], "big")
        at += 2
        while at < stop:
            if len(body) < at + 4:
                return MORE if len(data) < end else NO_NAME
            kind, length = struct.unpack("!HH", body[at:at + 4])
            at += 4
            if kind == 0:
                names = body[at:at + length]
                size = int.from_bytes(names[3:5], "big")
                if len(names) < length or len(names) < 5 + size:
                    return MORE if len(data) < end else NO_NAME
                return names[5:5 + size].decode("ascii", "replace").lower() if names[2] == 0 else NO_NAME
            at += length
        return NO_NAME
    except IndexError:
        return MORE if len(data) < end else NO_NAME
