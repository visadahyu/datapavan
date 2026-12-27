# SPDX-License-Identifier: Apache-2.0
"""The product's rule of apps that keep sending (kept.py's `E` and `told`), and the cases that the engine answers too (sending_cases.py)."""
import unittest

import kept
import rules
import sending_cases
from counters import Second


class Cases(unittest.TestCase):
    def test_the_file_is_what_the_rule_answers(self):
        """The named cases against what was set down by hand, and the file that the engine's test reads against both."""
        self.assertEqual(sending_cases.FILE.read_text().splitlines(), sending_cases.file_text().splitlines())

    def test_a_wrong_answer_set_down_fails(self):
        name, (events, wanted) = next(iter(sending_cases.NAMED.items()))
        sending_cases.NAMED[name] = (events, [*wanted[:-1], "-"])
        try:
            with self.assertRaises(SystemExit):
                sending_cases.file_text()
        finally:
            sending_cases.NAMED[name] = (events, wanted)


class Engine(unittest.TestCase):
    def test_the_study_s_rules_stay_as_registered(self):
        self.assertEqual((kept.K.least_mean, kept.K.hold_s, kept.K.min_per_s, kept.K.small_max, kept.K.most_kbit), (50, 0, 5, 700, 128))
        self.assertEqual((kept.E.least_mean, kept.E.hold_s), (57, kept.E.window_s - 1))
        self.assertEqual({k: v["source"] for k, v in rules.as_json(kept.E).items()}, kept.Engine.SOURCE)

    def test_a_statement_is_no_longer_than_the_app_sent(self):
        voice = {100 + s: Second(50, 0, 50, 3_000) for s in range(30)}
        statement, = rules.statements(kept.Run({0: voice}, 0, 299), kept.E)
        self.assertEqual((statement.first, statement.end), (94, 136))
        self.assertEqual(kept.told(voice, {}, 300), [kept.Told(129, 30, 1_500, 90_000, 0, 0)])
        self.assertEqual(kept.told(voice, dict.fromkeys(voice, "b"), 300)[0].background, 30)

    def test_what_comes_after_is_not_known_yet(self):
        voice = {100 + s: Second(50, 0, 50, 3_000) for s in range(30)}
        self.assertEqual(kept.told({s: c for s, c in voice.items() if s < 123}, {}, 123), [])
        self.assertEqual([t.seconds for t in kept.told({s: c for s, c in voice.items() if s < 124}, {}, 124)], [24])


if __name__ == "__main__":
    unittest.main()
