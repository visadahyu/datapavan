# SPDX-License-Identifier: Apache-2.0
"""The file both sides hold (testdata/engine-packets.bin): the engine's writer makes it byte for byte
(core/net/src/engine/packettrace.rs, core/net/testdata/packet-trace.bin), each side naming its hash."""
import hashlib
import os
import unittest

from tracefile import FRESH_ENGINE, SET_BACK, TCP, Marker, Packet, Trace, encode, read

FILE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "testdata", "engine-packets.bin")
SHA256 = "d7b7c0dfbb24f125efab637571926ac38c5672c52f8332fca28236880953fa70"
S = 1_794_873_600_000
KNOWN = Trace(S, 3_600_000_000, [
    Marker(0, S, FRESH_ENGINE),
    Packet(1_250, S + 1, 1, 10_123, False, 160, 188),
    Packet(21_300, S + 21, 1, 10_123, True, 172, 200),
    Packet(40_000, S + 40, 0x0102030405060708, None, False, 1_200, 1_248, held=True),
    Packet(41_000, S + 41, 2, 10_124, False, 0, 52, TCP),
    Packet(41_007, S + 41, 2, 10_124, True, 1_448, 1_500, TCP),
    Packet(60_000, S + 60, 1, 10_123, True, 0, 56, 1),
    Packet(2_000_000, S + 2_000, 3, 10_125, False, 0, 28),
    Marker(3_000_000, S - 1_000, SET_BACK),
    Packet(3_000_001, S - 1_000, 4, 10_126, True, 65_495, 65_535),
], dropped=3)


class EngineFile(unittest.TestCase):
    def test_the_file_both_sides_hold(self):
        with open(FILE, "rb") as f:
            data = f.read()
        self.assertEqual(hashlib.sha256(data).hexdigest(), SHA256)
        self.assertEqual(read([FILE]), KNOWN)
        self.assertEqual(encode(KNOWN), data)


if __name__ == "__main__":
    unittest.main()
