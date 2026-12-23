# SPDX-License-Identifier: Apache-2.0
"""The packet trace of the shapes lab (F2): its format, version 1, its writer and its reader.

A trace holds one record for each packet the engine counted on a flow of the apps its start named, in the order it counted
them: no address, port, name or payload. A packet of any other app, or of none Android named, leaves nothing in it. One packet is
what the engine counts at once: a datagram that crossed the tunnel in fragments, or that a WireGuard peer sent so, is put
together first and is one record, of its whole length, without the later fragments' own headers. Two clocks are read at each
count: the wall clock, which the engine's seconds go by, and the time since the trace started, which never jumps. A trace may be
several files, the drains of one start.

Not in it: lookups to the tunnel's own DNS address; ICMP echoes; flows that never opened; a SYN sent again before its server
answered; a datagram that did not leave on the direct path or through the user's tool; an ICMP error that came through a WireGuard
tunnel; and what the engine answers an app itself, its resets, "unreachable" and "too big", with the packets they refuse. In it
though lost: what an app sent into a WireGuard tunnel, counted as it was handed over, whether the tunnel then sent, kept or
dropped it.

All fields are little-endian.

Header, 40 bytes: magic "DPSH"; u16 version, 1; u16 flags (bit 0: synthetic, made by a program for the tools' tests;
bit 1: the trace went on after this file); u64 the wall clock at the trace's start, in ms since 1970; u64 the time
since the phone started then, in microseconds; u32 packets dropped since the file before (the buffer was full, or another
thread held it); u32 the records in this file; u32 the file's number, from 0; u32 zero.

Record, 36 bytes: u64 microseconds since the trace's start; u64 the wall clock in ms, as the engine read it for this
count; u64 the flow's id; u32 the UID, 0xFFFFFFFF for none (the engine's own traces hold no such record); u16 the payload's bytes,
after the TCP or UDP header, 0 of an ICMP error; u16 the IP packet's bytes, headers included, 65,535 where an IPv6 packet has
more; u8 bits (bit 0: received by the app, else sent; bit 1: held by tracker blocking and released later, which no other wait
sets; bit 2: a marker); u8 the IP protocol; u16 zero.

A marker's payload field is its kind (1: an engine started afresh, 2: the engine saw the wall clock set back), its
UID 0xFFFFFFFF, its packet's bytes and protocol 0, its flow field 0. The second is written where the clock went back by a second or
more between two readings of one engine. One set back between an engine and the one it hands over to leaves no marker: the two
clocks of the records show it.

The sizes of packets that carry speech can tell what was said (Wright et al., IEEE S&P 2008), so a trace is never
published; the per-second counts derived from it (counters.py) may be.
"""
import struct
from dataclasses import dataclass, field

MAGIC = b"DPSH"
VERSION = 1
HEADER = struct.Struct("<4sHHQQIIII")
RECORD = struct.Struct("<QQQIHHBBH")
SYNTHETIC, WENT_ON = 1, 2
DOWN, HELD, MARKER = 1, 2, 4
NO_UID = 0xFFFFFFFF
FRESH_ENGINE, SET_BACK = 1, 2
TCP, UDP = 6, 17


class TraceError(ValueError):
    """Not a whole trace of version 1."""


@dataclass(frozen=True)
class Packet:
    """One packet: us since the trace's start, wall in ms, the flow, the UID (None for none), whether the app received
    it, its payload's and its whole bytes, its protocol, and whether the engine held it."""

    us: int
    wall: int
    flow: int
    uid: int | None
    down: bool
    payload: int
    wire: int
    protocol: int = UDP
    held: bool = False


@dataclass(frozen=True)
class Marker:
    """An engine's fresh start, or the wall clock set back."""

    us: int
    wall: int
    kind: int


@dataclass
class Trace:
    """The files of one trace, joined: the clocks at its start, its events in the order counted, the packets dropped,
    and whether it is synthetic."""

    wall_start: int
    boot_us: int
    events: list = field(default_factory=list)
    dropped: int = 0
    synthetic: bool = False


def encode(trace, number=0, went_on=False):
    """One file of `trace`'s events."""
    flags = (SYNTHETIC if trace.synthetic else 0) | (WENT_ON if went_on else 0)
    out = [HEADER.pack(MAGIC, VERSION, flags, trace.wall_start, trace.boot_us, trace.dropped, len(trace.events), number, 0)]
    for e in trace.events:
        if isinstance(e, Marker):
            out.append(RECORD.pack(e.us, e.wall, 0, NO_UID, e.kind, 0, MARKER, 0, 0))
        else:
            bits = (DOWN if e.down else 0) | (HELD if e.held else 0)
            uid = NO_UID if e.uid is None else e.uid
            out.append(RECORD.pack(e.us, e.wall, e.flow, uid, e.payload, e.wire, bits, e.protocol, 0))
    return b"".join(out)


def decode(blobs):
    """The trace in `blobs`, its files' contents in the order of their numbers. Refused: a file cut short or too long,
    another version, an unknown bit, marker or non-zero reserved field, a payload larger than its packet, and files
    that are not one trace's, whole and in order."""
    trace, went_on = None, False
    for i, blob in enumerate(blobs):
        if len(blob) < HEADER.size:
            raise TraceError(f"file {i}: shorter than a header")
        magic, version, flags, wall, boot, dropped, count, number, zero = HEADER.unpack_from(blob)
        if magic != MAGIC or version != VERSION:
            raise TraceError(f"file {i}: not a version-{VERSION} trace")
        if flags & ~(SYNTHETIC | WENT_ON) or zero:
            raise TraceError(f"file {i}: unknown flags or reserved bytes")
        if len(blob) != HEADER.size + count * RECORD.size:
            raise TraceError(f"file {i}: {count} records in the header, {len(blob)} bytes in the file")
        if number != i:
            raise TraceError(f"file {i}: it is number {number}, one before it is missing or out of order")
        synthetic = bool(flags & SYNTHETIC)
        if trace is None:
            trace = Trace(wall, boot, [], 0, synthetic)
        elif (wall, boot, synthetic) != (trace.wall_start, trace.boot_us, trace.synthetic):
            raise TraceError(f"file {i}: of another trace")
        elif not went_on:
            raise TraceError(f"file {i}: the file before says it was the last")
        went_on = bool(flags & WENT_ON)
        trace.dropped += dropped
        for at in range(HEADER.size, len(blob), RECORD.size):
            trace.events.append(_event(RECORD.unpack_from(blob, at)))
    if trace is None:
        raise TraceError("no file")
    if went_on:
        raise TraceError("the trace went on after its last file here")
    return trace


def _event(record):
    us, wall, flow, uid, payload, wire, bits, protocol, zero = record
    if bits & ~(DOWN | HELD | MARKER) or zero:
        raise TraceError("a record with unknown bits or reserved bytes")
    if bits & MARKER:
        if payload not in (FRESH_ENGINE, SET_BACK) or bits != MARKER or (flow, uid, wire, protocol) != (0, NO_UID, 0, 0):
            raise TraceError("an unknown marker")
        return Marker(us, wall, payload)
    if payload > wire:
        raise TraceError("a payload larger than its packet")
    return Packet(us, wall, flow, None if uid == NO_UID else uid, bool(bits & DOWN), payload, wire, protocol, bool(bits & HELD))


def read(paths):
    """The trace in the files `paths`, in the order of their numbers."""
    blobs = []
    for path in paths:
        with open(path, "rb") as f:
            blobs.append(f.read())
    return decode(blobs)


def write(path, trace):
    """The whole of `trace` as one file."""
    with open(path, "wb") as f:
        f.write(encode(trace))
