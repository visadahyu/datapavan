# SPDX-License-Identifier: Apache-2.0
"""The trace's format (tracefile.py): its bytes, and what the reader refuses."""
import unittest

import tracefile
from tracefile import FRESH_ENGINE, HEADER, RECORD, SET_BACK, SYNTHETIC, TCP, WENT_ON, Marker, Packet, Trace, TraceError, decode, encode

UP = Packet(1, 0x0102, 3, 4, False, 5, 57, TCP)
EVENTS = [UP, Packet(20, 1000, 9, None, True, 1200, 1228, held=True), Marker(30, 1001, FRESH_ENGINE), Marker(2**40, 2, SET_BACK)]


class Format(unittest.TestCase):
    def test_the_bytes(self):
        self.assertEqual((HEADER.size, RECORD.size), (40, 36))
        self.assertEqual(
            encode(Trace(0x0A, 0x0B, [UP], 6, True), 0).hex(),
            "44505348" "0100" "0100" "0a00000000000000" "0b00000000000000" "06000000" "01000000" "00000000" "00000000"
            "0100000000000000" "0201000000000000" "0300000000000000" "04000000" "0500" "3900" "00" "06" "0000",
        )

    def test_the_bits(self):
        for event, bits in ((UP, 0), (Packet(1, 1, 1, 1, True, 1, 1), 1), (Packet(1, 1, 1, 1, False, 1, 1, held=True), 2), (Packet(1, 1, 1, 1, True, 1, 1, held=True), 3), (Marker(1, 1, 1), 4)):
            blob = encode(Trace(1, 1, [event]))
            self.assertEqual((blob[HEADER.size + 32], decode([blob]).events), (bits, [event]))

    def test_round_trip(self):
        for synthetic in (False, True):
            trace = Trace(1_800_000_000_123, 77, EVENTS, 0, synthetic)
            self.assertEqual(decode([encode(trace)]), trace)
        self.assertEqual(decode([encode(Trace(1, 2, []))]).events, [])

    def test_files_joined(self):
        first, second = Trace(5, 6, EVENTS[:2], 1), Trace(5, 6, EVENTS[2:], 2)
        whole = decode([encode(first, 0, went_on=True), encode(second, 1)])
        self.assertEqual((whole.events, whole.dropped), (EVENTS, 3))

    def refused(self, *blobs):
        with self.assertRaises(TraceError):
            decode(list(blobs))

    def test_files_refused(self):
        a, b = encode(Trace(5, 6, EVENTS), 0, True), encode(Trace(5, 6, EVENTS), 1)
        decode([a, b])
        self.refused()
        self.refused(a)  # it went on, and nothing follows
        self.refused(b)  # number 1, alone
        self.refused(encode(Trace(5, 6, [])), b)  # the first says it was the last
        self.refused(a, encode(Trace(5, 6, []), 2))  # number 1 missing
        for other in (Trace(4, 6, []), Trace(5, 7, []), Trace(5, 6, [], 0, True)):
            self.refused(a, encode(other, 1))

    def test_a_damaged_file_refused(self):
        good = encode(Trace(5, 6, [UP]))
        self.refused(good[:-1])
        self.refused(good + b"\0")
        self.refused(good[:39])
        at = HEADER.size
        # The magic, the version, an unknown flag, the header's zero; an unknown bit, the record's zero.
        for offset, value in ((0, 0x45), (4, 2), (6, 4), (36, 1), (at + 32, 8), (at + 34, 1)):
            bad = bytearray(good)
            bad[offset] = value
            self.refused(bytes(bad))
        self.refused(encode(Trace(5, 6, [Packet(1, 1, 1, 1, False, 58, 57)])))
        self.refused(encode(Trace(5, 6, [Marker(1, 1, 3)])))
        marker = bytearray(encode(Trace(5, 6, [Marker(1, 1, 1)])))
        marker[at + 16] = 1  # a marker with a flow
        self.refused(bytes(marker))

    def test_flags(self):
        self.assertEqual((SYNTHETIC, WENT_ON, FRESH_ENGINE, SET_BACK, tracefile.TCP, tracefile.UDP), (1, 2, 1, 2, 6, 17))
        self.assertEqual(tracefile.NO_UID, 2**32 - 1)


if __name__ == "__main__":
    unittest.main()
