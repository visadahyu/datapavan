# SPDX-License-Identifier: Apache-2.0
"""What a capture shows of a session that goes through the WireGuard tunnel (test-record.sh): each packet of the session's ports as one data message
of its padded length to or from the tunnel's port, and nothing of the rest. Its bytes are none of a real message's but the first."""
import struct

PORT, WIREGUARD = 18850, 18854


def frame(part):
    """A captured packet with its header, as chain.Capture gives it, or the file's header as it is."""
    if len(part) < 58:
        return part
    clock, packet = part[:8], part[16:]
    ip = packet[14:]
    if packet[12:14] != b"\x08\x00" or ip[9] not in (6, 17):
        return b""
    at = (ip[0] & 15) * 4
    source, destination = struct.unpack_from(">HH", ip, at)
    down, up = (port in range(PORT + 1, PORT + 4) for port in (source, destination))
    if down == up:
        return b""
    length = struct.unpack_from(">H", ip, 2)[0]
    inside = max(length, min(-(-length // 16) * 16, 1420))
    ports = (WIREGUARD, 40000) if down else (40000, WIREGUARD)
    out = packet[:14] + struct.pack(">BBHHHBBH8s", 0x45, 0, 60 + inside, 0, 0, 64, 17, 0, ip[12:20])
    out += struct.pack(">HHHH", *ports, 40 + inside, 0) + b"\x04\0\0\0" + b"\0" * (28 + inside)
    return clock + struct.pack("<II", len(out), len(out)) + out
