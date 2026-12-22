# SPDX-License-Identifier: Apache-2.0
"""The speech tables (speech/speech.py). Making them all again takes a minute and is `test.sh speech`."""
import hashlib
import itertools
import math
import os
import re
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "speech"))
import speech  # noqa: E402
import talk  # noqa: E402


class Script(unittest.TestCase):
    def test_a_conversation(self):
        turns = speech.script()
        self.assertEqual({side for side, _, _ in turns}, set(speech.VOICES))
        self.assertTrue(all(text.isascii() and text.strip() == text and text for _, _, text in turns))
        self.assertTrue(all(-1000 < pause < 1000 for _, pause, _ in turns))


class Talk(unittest.TestCase):
    """The made-up conversations (speech/talk.py)."""

    def some(self, pool, seed, n=400):
        turns = talk.turns(pool, seed)
        return next(turns), [next(turns) for _ in range(n)]

    def test_each_seed_and_pool_has_its_own(self):
        self.assertEqual(self.some("training", 1), self.some("training", 1))
        told = [self.some(pool, seed)[1] for pool, seed in (("training", 1), ("training", 2), ("trial", 1), ("heldout", 1))]
        for a, b in itertools.combinations(told, 2):
            self.assertNotEqual(a[:20], b[:20])

    def test_no_held_out_sentence_is_a_training_one(self):
        sentences = {pool: {t for seed in range(20) for _, _, text in self.some(pool, seed)[1] for t in re.split(r"(?<=[.?!]) ", text)} for pool in talk.SETS}
        self.assertFalse(sentences["training"] & sentences["heldout"])
        self.assertTrue(all(t.isascii() and "{" not in t for pool in sentences.values() for t in pool))
        self.assertFalse(set(speech.POOL_VOICES["training"].values()) & set(speech.POOL_VOICES["heldout"].values()))

    def test_turns_are_short_middling_and_long(self):
        _, turns = self.some("training", 3, 3000)
        lengths = [len(re.findall(r"[.?!](?: |$)", text)) for _, pause, text in turns if pause > 0]
        self.assertTrue(0.55 < sum(n == 1 for n in lengths) / len(lengths) < 0.7)
        self.assertTrue(0.1 < sum(n >= 5 for n in lengths) / len(lengths) < 0.22)
        self.assertEqual({side for side, _, _ in turns}, {"A", "B"})
        self.assertTrue(any(pause < 0 for _, pause, _ in turns))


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
    """On a second of a tone and three of quiet, and on conversations, where the two libraries are on the computer."""

    def setUp(self):
        try:
            self.lib, _ = speech.opus()
            speech._library("libflite.so.1")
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

    def test_no_two_sessions_have_the_same_steady_stretches(self):
        # The review's own measure: over seeds, the stretches in which side A sends every frame. One script gave 42.7 s each time.
        stretches = []
        for seed in range(1, 5):
            talked = speech.Conversation("training", f"test {seed}", 120)
            self.assertTrue(all(len(talked.sizes(60, 1, 0, side)) * 60 >= 120_000 for side in "AB"))
            sizes = talked.sizes(60, 1, 0, "A")[:2000]
            stretches.append(max(len(list(group)) for sent, group in itertools.groupby(sizes, bool) if sent))
        self.assertGreaterEqual(len(set(stretches)), 4, stretches)


if __name__ == "__main__":
    unittest.main()
