# SPDX-License-Identifier: Apache-2.0
"""The cases of what passes through an app that the engine answers too (passing_cases.py)."""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import features  # noqa: E402
import passing_cases  # noqa: E402


class PassingCases(unittest.TestCase):
    def test_the_file_is_what_the_lab_answers(self):
        self.assertEqual(passing_cases.FILE.read_text().splitlines(), passing_cases.file_text().splitlines())

    def test_a_named_case_is_held_to_what_was_set_down(self):
        name, (lines, wanted) = next(iter(passing_cases.NAMED.items()))
        passing_cases.NAMED[name] = (lines, [*wanted[:-1], "0 0 0"])
        try:
            with self.assertRaises(SystemExit):
                passing_cases.file_text()
        finally:
            passing_cases.NAMED[name] = (lines, wanted)

    def test_what_the_engine_does_otherwise_is_in_no_case(self):
        late = [*passing_cases.TWO, *[("d", 20 * i, 1, 100) for i in range(11)], ("r", 5_000)]
        with self.assertRaises(passing_cases.Unfit):
            passing_cases.answer(late[:-1], 5_000)
        at_once = [*passing_cases.TWO, ("d", 0, 1, 1500), ("d", 0, 2, 1500)]
        with self.assertRaises(passing_cases.Unfit):
            passing_cases.answer(at_once, 5_000)

    def test_the_constants_are_the_registered_ones(self):
        self.assertEqual(passing_cases.constants(), (15, features.TRIP_GAP_MS, features.TRIP_MIN_BYTES, 50, 100))


if __name__ == "__main__":
    unittest.main()
