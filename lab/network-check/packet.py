# SPDX-License-Identifier: Apache-2.0
"""Packets, DNS messages and ClientHellos as the network-check lab's box reads and writes them. Python's standard
library only. A packet the parser does not know (fragments, extension headers, ICMP but pings) is None: the box passes
it and counts it."""

import hashlib
import hmac
import ipaddress
import struct

TCP, UDP, ICMP, ICMP6 = 6, 17, 1, 58
PINGS = {ICMP: (8, 0), ICMP6: (128, 129)}       # echo request, echo reply
NAMES = {TCP: "tcp", UDP: "udp", ICMP: "icmp", ICMP6: "icmp"}
FIN, SYN, RST, PSH, ACK = 1, 2, 4, 8, 16
A, AAAA = 1, 28
NXDOMAIN = 3


class Packet:
    __slots__ = ("raw", "family", "proto", "src", "dst", "sport", "dport", "seq", "ack", "flags", "l4", "data_at", "bare",
                 "piece")

    @property
    def payload(self):
        return self.raw[self.data_at:]

    @property
    def size(self):
        return len(self.raw) - self.data_at


def parse(raw):
    """The TCP, UDP or ping packet in raw, an IP packet, or None. A ping's ports are its identifier, at the end that
    asks, and 0 at the other."""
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
    p.raw, p.family, p.l4, p.bare, p.piece = raw, version, l4, False, None
    p.src, p.dst = str(ipaddress.ip_address(src)), str(ipaddress.ip_address(dst))
    return p if ports(p) else None


def ports(p):
    """Reads the transport header at p.l4; false when there is none that is known."""
    raw, l4 = p.raw, p.l4
    p.seq = p.ack = p.flags = 0
    if p.proto == TCP and len(raw) >= l4 + 20:
        p.sport, p.dport, p.seq, p.ack, offset, p.flags = struct.unpack("!HHIIBB", raw[l4:l4 + 14])
        p.data_at = l4 + (offset >> 4) * 4
    elif p.proto == UDP and len(raw) >= l4 + 8:
        p.sport, p.dport = struct.unpack("!HH", raw[l4:l4 + 4])
        p.data_at = l4 + 8
    elif p.proto in PINGS and len(raw) >= l4 + 8 and raw[l4] in PINGS[p.proto]:
        ident = int.from_bytes(raw[l4 + 4:l4 + 6], "big")
        p.sport, p.dport = (ident, 0) if raw[l4] == PINGS[p.proto][0] else (0, ident)
        p.data_at = l4 + 8
    else:
        return False
    return True


def unread(raw):
    """What parse() makes nothing of, by its IP header, or None when it is no IP packet. Its ports are 0 and it is bare,
    but for the first piece of a packet, whose transport header is there to read. piece: of a packet in pieces, what
    all its pieces share and whether this is the first."""
    if len(raw) >= 20 and raw[0] >> 4 == 4:
        l4, proto, src, dst = (raw[0] & 15) * 4, raw[9], raw[12:16], raw[16:20]
        offset, ident = int.from_bytes(raw[6:8], "big") & 0x1FFF, raw[4:6]
    elif len(raw) >= 40 and raw[0] >> 4 == 6:
        l4, proto, src, dst, offset, ident = 40, raw[6], raw[8:24], raw[24:40], 0, b""
        if proto == 44 and len(raw) >= 48:
            l4, proto, offset, ident = 48, raw[40], int.from_bytes(raw[42:44], "big") >> 3, raw[44:48]
    else:
        return None
    p = Packet()
    p.raw, p.family, p.proto, p.l4 = raw, raw[0] >> 4, proto, l4
    p.src, p.dst = str(ipaddress.ip_address(src)), str(ipaddress.ip_address(dst))
    p.piece = ((p.src, p.dst, proto, ident), offset == 0) if is_fragment(raw) else None
    p.bare = not (p.piece and offset == 0 and ports(p))
    if p.bare:
        p.sport = p.dport = p.seq = p.ack = p.flags = 0
        p.data_at = len(raw)
    return p


def is_fragment(raw):
    """Whether raw is a piece of an IP packet: IPv4's offset or its flag for more, or IPv6's fragment header."""
    if len(raw) >= 20 and raw[0] >> 4 == 4:
        return bool(int.from_bytes(raw[6:8], "big") & 0x3FFF)
    return len(raw) >= 40 and raw[0] >> 4 == 6 and raw[6] == 44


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


def readdressed(p, src, dst):
    """The TCP or UDP packet p between other addresses, everything else as it was."""
    at = p.l4 + {TCP: 16, UDP: 6}[p.proto]
    return ip_packet(src, dst, p.proto, p.raw[p.l4:at] + b"\0\0" + p.raw[at + 2:])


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


def dns_answer(question, addresses, ttl, rcode=0, authoritative=False):
    """An answer to question (a Dns) with these addresses, those of the type it asked for."""
    records = b""
    count = 0
    for address in addresses:
        packed = ipaddress.ip_address(address).packed
        if len(packed) == {A: 4, AAAA: 16}.get(question.type):
            records += struct.pack("!HHHIH", 0xC00C, question.type, 1, ttl, len(packed)) + packed
            count += 1
    flags = 0x8080 | question.flags & 0x0100 | rcode | (0x0400 if authoritative else 0)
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


# What the readers below found: a name; NO_NAME, a whole message without one, or bytes that are no such message; MORE, a
# message that goes on past the bytes given.
NO_NAME, MORE = object(), object()
ECH = 0xFE0D


class Hello:
    """What a TLS ClientHello says: name (a string, NO_NAME or MORE) and ech, whether it has that extension."""

    def __init__(self, name, ech=False):
        self.name, self.ech = name, ech


def joined_records(data):
    """The one record that says what data's handshake records say together, or data as it is when it is not whole
    records of a handshake."""
    message, at = b"", 0
    while len(data) >= at + 5 and data[at] == 22:
        end = at + 5 + int.from_bytes(data[at + 3:at + 5], "big")
        message += data[at + 5:end]
        if len(message) >= 4 and len(message) >= 4 + int.from_bytes(message[1:4], "big"):
            return data[:3] + len(message).to_bytes(2, "big") + message if len(message) < 1 << 16 else data
        at = end
    return data if at == 0 else data[:3] + b"\xff\xff" + message


def client_hello(data, partial=False):
    """The TLS ClientHello that data starts with. A record cut short is MORE, unless partial is true: then it is read as
    far as it goes. A hello spread over several records is not joined (joined_records does that)."""
    if data and data[0] != 22:
        return Hello(NO_NAME)
    if len(data) < 9:
        return Hello(MORE)
    if data[5] != 1:
        return Hello(NO_NAME)
    end = 5 + int.from_bytes(data[3:5], "big")
    if len(data) < end and not partial:
        return Hello(MORE)
    return hello_message(data[5:end], len(data) < end)


def hello_message(message, short=False):
    """The ClientHello in message, a handshake message; short says that more of it was to come."""
    found = Hello(NO_NAME)
    end = MORE if short else NO_NAME
    body = message[4:]
    try:
        at = 34
        at += 1 + body[at]
        at += 2 + int.from_bytes(body[at:at + 2], "big")
        at += 1 + body[at]
        stop = at + 2 + int.from_bytes(body[at:at + 2], "big")
        at += 2
        while at < stop:
            if len(body) < at + 4:
                found.name = found.name if found.name is not NO_NAME else end
                return found
            kind, length = struct.unpack("!HH", body[at:at + 4])
            at += 4
            if kind == ECH:
                found.ech = True
            if kind == 0:
                names = body[at:at + length]
                size = int.from_bytes(names[3:5], "big")
                if len(names) < length or len(names) < 5 + size:
                    found.name = end
                    return found
                if names[2] == 0:
                    found.name = names[5:5 + size].decode("ascii", "replace").lower()
            at += length
    except IndexError:
        found.name = end
    return found


VERBS = (b"GET ", b"POST ", b"HEAD ", b"CONNECT ", b"OPTIONS ", b"DELETE ", b"PUT ")


def http_host(data):
    """The Host an HTTP request names; NO_NAME when it is none or names none."""
    if not data.startswith(VERBS):
        return NO_NAME
    for line in data.split(b"\r\n\r\n", 1)[0].split(b"\r\n")[1:]:
        key, colon, value = line.partition(b":")
        if colon and key.strip().lower() == b"host":
            return value.strip().decode("ascii", "replace").lower().partition(":")[0]
    return NO_NAME


def known_protocol(data):
    """Whether data fits one of the three fingerprints Bock et al., FOCI 2020, section 4.3 reports: a DNS header as over
    UDP, an HTTP verb, a TLS handshake record whose length is right."""
    if len(data) >= 12 and not data[2] & 0x80 and int.from_bytes(data[4:6], "big") < 15 and data[6:8] == b"\0\0" and \
            dns(data) is not None:
        return True
    if len(data) >= 8 and data.startswith(VERBS):
        return True
    return len(data) >= 41 and data[0] == 22 and data[1] == 3 and data[2] in (1, 2, 3) and \
        int.from_bytes(data[3:5], "big") == len(data) - 5


# --- QUIC's first packet (RFC 9001, 5): its keys come from the packet itself, so anyone on the path can read it.

QUIC_SALT = bytes.fromhex("38762cf7f55934b34d179ae6a4c80cadccbb7f0a")


def _sbox():
    box, p, q = [0] * 256, 1, 1
    while True:
        p ^= (p << 1) & 0xFF ^ (0x1B if p & 0x80 else 0)
        for shift in (1, 2, 4):
            q ^= (q << shift) & 0xFF
        q ^= 0x09 if q & 0x80 else 0
        box[p] = 0x63 ^ q ^ ((q << 1 | q >> 7) ^ (q << 2 | q >> 6) ^ (q << 3 | q >> 5) ^ (q << 4 | q >> 4)) & 0xFF
        if p == 1:
            box[0] = 0x63
            return box


SBOX = _sbox()


class Aes128:
    """AES-128's forward cipher (FIPS 197), all that reading a QUIC Initial needs."""

    def __init__(self, key):
        words = [list(key[i:i + 4]) for i in range(0, 16, 4)]
        constant = 1
        for i in range(4, 44):
            word = list(words[-1])
            if i % 4 == 0:
                word = [SBOX[b] for b in word[1:] + word[:1]]
                word[0] ^= constant
                constant = (constant << 1) & 0xFF ^ (0x1B if constant & 0x80 else 0)
            words.append([a ^ b for a, b in zip(word, words[i - 4])])
        self.rounds = [sum(words[i:i + 4], []) for i in range(0, 44, 4)]

    def block(self, data):
        state = [a ^ b for a, b in zip(data, self.rounds[0])]
        for number, key in enumerate(self.rounds[1:], 1):
            state = [SBOX[state[(i + 4 * (i % 4)) % 16]] for i in range(16)]
            if number < 10:
                mixed = []
                for i in range(0, 16, 4):
                    column = state[i:i + 4]
                    every = column[0] ^ column[1] ^ column[2] ^ column[3]
                    for j in range(4):
                        pair = column[j] ^ column[(j + 1) % 4]
                        mixed.append(column[j] ^ every ^ (pair << 1) & 0xFF ^ (0x1B if pair & 0x80 else 0))
                state = mixed
            state = [a ^ b for a, b in zip(state, key)]
        return bytes(state)


def _expand(secret, label, size):
    label = b"tls13 " + label
    info = struct.pack("!HB", size, len(label)) + label + b"\0"
    return hmac.new(secret, info + b"\1", hashlib.sha256).digest()[:size]


def _varint(data, at):
    size = 1 << (data[at] >> 6)
    return int.from_bytes(data[at:at + size], "big") & (1 << 8 * size - 2) - 1, at + size


def is_quic_v1(data):
    """Whether a datagram has QUIC version 1's long header."""
    return len(data) >= 5 and data[0] & 0x80 and data[1:5] == b"\0\0\0\1"


def quic_hello(data):
    """The ClientHello in a client's QUIC version 1 Initial, the first packet of a datagram, or None when it is none.
    Its pieces are joined inside the datagram, not across datagrams. The packet's tag is not checked."""
    try:
        if not is_quic_v1(data) or data[0] & 0x70 != 0x40:
            return None
        at = 6 + data[5]
        connection = data[6:at]
        at += 1 + data[at]
        token, at = _varint(data, at)
        length, at = _varint(data, at + token)
        secret = _expand(hmac.new(QUIC_SALT, connection, hashlib.sha256).digest(), b"client in", 32)
        mask = Aes128(_expand(secret, b"quic hp", 16)).block(data[at + 4:at + 20])
        size = ((data[0] ^ mask[0]) & 3) + 1
        number = int.from_bytes(bytes(a ^ b for a, b in zip(data[at:at + size], mask[1:])), "big")
        nonce = (int.from_bytes(_expand(secret, b"quic iv", 12), "big") ^ number).to_bytes(12, "big")
        cipher, sealed = Aes128(_expand(secret, b"quic key", 16)), data[at + size:at + length - 16]
        plain = b"".join(
            bytes(a ^ b for a, b in zip(sealed[i:i + 16], cipher.block(nonce + (2 + i // 16).to_bytes(4, "big"))))
            for i in range(0, len(sealed), 16))
        pieces, at = {}, 0
        while at < len(plain):
            if plain[at] in (0, 1):         # PADDING, PING
                at += 1
            elif plain[at] == 6:            # CRYPTO
                offset, at = _varint(plain, at + 1)
                size, at = _varint(plain, at)
                pieces[offset] = plain[at:at + size]
                at += size
            else:
                return None
        message = b""
        while len(message) in pieces and pieces[len(message)]:
            message += pieces[len(message)]
        if len(message) < 4 or message[0] != 1:
            return Hello(NO_NAME)
        return hello_message(message, len(message) < 4 + int.from_bytes(message[1:4], "big"))
    except (IndexError, ValueError, struct.error):
        return None
