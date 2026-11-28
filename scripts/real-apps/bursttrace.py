# SPDX-License-Identifier: Apache-2.0
"""The burst trace's files (FORMAT.md section 1), read and written by the real-apps lab's tools.

A trace is the drains of one `lab-trace start`, in the order of their numbers. Each file has a 32-byte header and
20-byte records; a record with the flow 0xFFFFFFFFFFFFFFFF is the epoch marker, which says that the engine started
afresh and that flow ids restarted. The reader turns the files into events tagged with their epoch, so that offline
joins use (epoch, flow id), as FORMAT.md says.
"""
import struct
from dataclasses import dataclass

MAGIC = b"DPLT"
VERSION = 1
HEADER = struct.Struct("<4sHHQQII")
RECORD = struct.Struct("<IQII")
MARKER_FLOW = 0xFFFFFFFFFFFFFFFF
NO_UID = 0xFFFFFFFF
DOWN_BIT = 1 << 31
HELD_BIT = 1 << 30
BYTES_MASK = HELD_BIT - 1
STILL_ON = 1


class TraceError(ValueError):
    """A file that is not a version-1 burst trace, or whose size does not match its header."""


@dataclass(frozen=True)
class Event:
    """One merged burst of calls: its time in ms since the trace started (CLOCK_BOOTTIME), its epoch and flow, the UID
    (None for none), whether it was received by the app (down) or sent by it (up), whether the blocking gate held it,
    and its bytes."""

    t: int
    epoch: int
    flow: int
    uid: int | None
    down: bool
    held: bool
    bytes: int


@dataclass
class Trace:
    """The drains of one trace: the start fields of the first header, the events, the epochs' first times, the dropped
    count summed over the drains, whether the trace was still on after the last drain, and per drain, in order, its
    header's flag bit 0 and its dropped count (PREREG-2b section 4: the traced span and the lossy spans)."""

    wall_start: int
    boot_start: int
    events: list
    epochs: dict
    dropped: int
    still_on: bool
    files: int
    drains: list


def header(data):
    """The header of one file as a dict, checked against FORMAT.md."""
    if len(data) < HEADER.size:
        raise TraceError("shorter than a header")
    magic, version, flags, wall, boot, dropped, count = HEADER.unpack_from(data)
    if magic != MAGIC or version != VERSION:
        raise TraceError(f"not a version-{VERSION} trace (magic {magic!r}, version {version})")
    if len(data) != HEADER.size + count * RECORD.size:
        raise TraceError(f"{count} events in the header, {len(data)} bytes in the file")
    return {"flags": flags, "wall_start": wall, "boot_start": boot, "dropped": dropped, "events": count}


def records(data):
    """The raw records of one file, as (time, flow, uid, word) tuples."""
    count = header(data)["events"]
    return [RECORD.unpack_from(data, HEADER.size + i * RECORD.size) for i in range(count)]


def read(blobs):
    """A Trace from the contents of a trace's files, in drain order. The epoch is 0 for the engine that ran when the
    trace started and is set by each marker for the events after it, across files."""
    blobs = list(blobs)
    if not blobs:
        raise TraceError("no trace file")
    first = header(blobs[0])
    events, epochs, dropped, epoch, still_on, drains = [], {0: 0}, 0, 0, False, []
    for blob in blobs:
        head = header(blob)
        if (head["wall_start"], head["boot_start"]) != (first["wall_start"], first["boot_start"]):
            raise TraceError("files of different traces")
        dropped += head["dropped"]
        still_on = bool(head["flags"] & STILL_ON)
        drains.append({"on": still_on, "dropped": head["dropped"], "events": head["events"]})
        for t, flow, uid, word in records(blob):
            if flow == MARKER_FLOW:
                epoch = word & BYTES_MASK
                epochs.setdefault(epoch, t)
                continue
            events.append(Event(t, epoch, flow, None if uid == NO_UID else uid, bool(word & DOWN_BIT),
                                bool(word & HELD_BIT), word & BYTES_MASK))
    return Trace(first["wall_start"], first["boot_start"], events, epochs, dropped, still_on, len(blobs), drains)


def zero_starts(data):
    """The file with both start fields of its header zeroed, for the kept copy (audit F-3): relative times only."""
    header(data)
    return data[:8] + bytes(16) + data[24:]


def main(argv):
    """`bursttrace.py header FILE` prints the header's wall_start, boot_start, events, dropped and flags, for the
    emulator check's shell."""
    if len(argv) != 3 or argv[1] != "header":
        raise SystemExit("usage: bursttrace.py header FILE")
    with open(argv[2], "rb") as f:
        h = header(f.read())
    print(h["wall_start"], h["boot_start"], h["events"], h["dropped"], h["flags"])
    return 0


def encode(events, wall_start=0, boot_start=0, dropped=0, still_on=False):
    """A trace file of the given events, each (t, flow, uid, down, held, bytes) or ('epoch', t, n): for the tests and
    for the emulator check's own fixtures."""
    body = b""
    count = 0
    for e in events:
        if e[0] == "epoch":
            body += RECORD.pack(e[1], MARKER_FLOW, NO_UID, e[2] & BYTES_MASK)
        else:
            t, flow, uid, down, held, size = e
            word = (DOWN_BIT if down else 0) | (HELD_BIT if held else 0) | min(size, BYTES_MASK)
            body += RECORD.pack(t, flow, NO_UID if uid is None else uid, word)
        count += 1
    return HEADER.pack(MAGIC, VERSION, STILL_ON if still_on else 0, wall_start, boot_start, dropped, count) + body


if __name__ == "__main__":
    import sys
    sys.exit(main(sys.argv))
