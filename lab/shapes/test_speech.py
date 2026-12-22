# SPDX-License-Identifier: Apache-2.0
"""The speech tables (speech/speech.py). Making them all again takes a minute and is `test.sh speech`."""
import hashlib
import math
import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "speech"))
import speech  # noqa: E402


class Script(unittest.TestCase):
    def test_a_conversation(self):
        turns = speech.script()
        self.assertEqual({side for side, _, _ in turns}, set(speech.VOICES))
        self.assertTrue(all(text.isascii() and text.strip() == text and text for _, _, text in turns))
        self.assertTrue(all(-1000 < pause < 1000 for _, pause, _ in turns))


class Tables(unittest.TestCase):
    def test_the_kept_minute_of_six_tables(self):
        self.assertEqual(sorted(os.listdir(speech.TABLES)), sorted(speech.name(ms, dtx, 0, side) for ms in (20, 40, 60) for dtx in (0, 1) for side in "AB"))
        for n in os.listdir(speech.TABLES):
            values, sizes = speech.read_table(os.path.join(speech.TABLES, n))
            self.assertEqual(n, speech.name(int(values["frame_ms"]), values["dtx"] == "1", values["fec"] == "1", values["side"]))
            self.assertEqual(len(sizes) * int(values["frame_ms"]), 60_000, n)
            self.assertEqual(0 in sizes, values["dtx"] == "1", n)
            self.assertTrue(all(x == 0 or 2 < x < 400 for x in sizes))
            with open(os.path.join(speech.TABLES, n), encoding="ascii") as f:
                self.assertEqual(f.read(), speech.excerpt(os.path.join(speech.TABLES, n)))

    def test_every_table_has_its_sum(self):
        with open(speech.SUMS, encoding="ascii") as f:
            lines = f.read().splitlines()[1:]
        self.assertEqual([line.split("  ")[1] for line in lines], [speech.name(*c, side) for c in speech.CONFIGS for side in speech.VOICES])
        self.assertTrue(all(len(line.split("  ")[0]) == hashlib.sha256().digest_size * 2 for line in lines))


class Encoder(unittest.TestCase):
    """On a second of a tone and three of quiet, where libopus is on the computer."""

    def setUp(self):
        try:
            self.lib, _ = speech.opus()
        except speech.Unavailable as e:
            self.skipTest(f"{e} is not on this computer")

    def test_frames_and_silence(self):
        tone = [int(9000 * math.sin(i / 6) * math.sin(i / 700)) for i in range(speech.RATE)]
        samples = speech.array.array("h", tone + [(i * 7) % 5 - 2 for i in range(3 * speech.RATE)])
        for ms in (20, 40, 60):
            whole = speech.encode(self.lib, samples, ms, 0, 0)
            quiet = speech.encode(self.lib, samples, ms, 1, 0)
            self.assertEqual((len(whole), len(quiet)), (4000 // ms, 4000 // ms))
            self.assertNotIn(0, whole)
            self.assertNotIn(0, quiet[: 1000 // ms])
            # Silence is suppressed but for a frame now and then.
            self.assertTrue(0 < sum(1 for x in quiet[-1000 // ms:] if x) < 500 // ms)
        self.assertEqual(speech.encode(self.lib, samples, 20, 1, 1), speech.encode(self.lib, samples, 20, 1, 1))


if __name__ == "__main__":
    unittest.main()
