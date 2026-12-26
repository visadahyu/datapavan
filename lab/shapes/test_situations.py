# SPDX-License-Identifier: Apache-2.0
"""The 24 situations as plans (situations.py): each is whole, written and read back the same, and is what its words say."""
import os
import tempfile
import unittest
from collections import Counter

import applog
import plans
import situations
from situations import CellError

S = 1_000_000


class Made(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.cells = {n: situations.make(situations.name(n, "34", 1)) for n in situations.SITUATIONS}

    def app(self, number, letter="A"):
        return next(a for a in self.cells[number].apps if a.letter == letter)

    def test_the_studys_sessions(self):
        names = situations.sessions()
        self.assertEqual((len(names), len(set(names))), (227, 227))
        count = Counter((int(s[1:3]) not in range(15, 25), s.split("-")[1]) for s in names)
        self.assertEqual(count, {(True, "a30"): 42, (True, "a31"): 45, (True, "a34"): 45, (True, "a36"): 45, (False, "a34"): 50})
        self.assertNotIn("c13-a30-1", names)

    def test_written_and_read_the_same(self):
        with tempfile.TemporaryDirectory() as folder:
            for cell in self.cells.values():
                situations.write(folder, cell)
                self.assertEqual(situations.read(os.path.join(folder, cell.session + ".cell")), cell)
            path = os.path.join(folder, "c10-a34-1.cell")
            with open(path, encoding="ascii") as f:
                text = f.read()
            front, behind = "app\tA\tlab-a\tfront\tsound\tyes\n", "app\tB\tlab-b\tbehind\tsilenced\tyes\n"
            for bad in (text[:-1], text.replace(behind + front, front + behind), text.replace("front", "above"), text.replace("silenced", "-"), text.replace("seconds\t180", "seconds\t181"),
                        text.replace(behind, ""), text.replace("via\tdirect\n", ""), text.replace("lab-b", "whatsapp")):
                with open(path, "w", encoding="ascii") as f:
                    f.write(bad)
                with self.assertRaises(CellError, msg=bad):
                    situations.read(path)

    def test_who_records_and_when(self):
        for n, cell in self.cells.items():
            at, record, whole = situations.length(n)
            heard = [a for a in cell.apps if a.sound == "sound"]
            self.assertEqual([a.letter for a in heard], ["A"], n)
            first, last = heard[0].plan.records[0][0], sum(heard[0].plan.records[-1])
            self.assertEqual((first, last), (at * S, (at + record) * S), n)
            self.assertGreaterEqual(min(first, whole * S - last), 60 * S)  # the widest edge, and the 30 s beyond it, at both ends
            self.assertEqual(cell.apps[-1].place, "front")
        self.assertEqual(self.app(12).plan.records, [(60 * S, 29_500_000), (90_500_000, 29_500_000)])
        self.assertEqual((self.app(10, "B").sound, self.app(10, "B").plan.records), ("silenced", self.app(10).plan.records))
        self.assertEqual({n: c.acts for n, c in self.cells.items() if c.acts}, {13: [(90 * S, "mic-off")]})

    def test_who_sends_and_when(self):
        within = lambda n, letter="A": [us / S for us, _ in situations.sends(self.app(n, letter).plan)]
        for n in (1, 3, 6, 10, 11, 12, 13, 14, 25):
            self.assertTrue(60 <= min(within(n)) < 62 and 118 < max(within(n)) < 120, n)
        self.assertEqual([round(min(within(n)) - 120) for n in (4, 5)], [32, 180])  # past the edge of 30 s, and 3 minutes
        for n in (7, 8, 9, *range(20, 25)):
            self.assertEqual(within(n), [])
        self.assertTrue(min(within(8, "B")) < 1 and max(within(8, "B")) > 179)
        self.assertTrue(60 <= min(within(9, "B")) < 60.1 and 119.9 < max(within(9, "B")) < 120)
        self.assertEqual(situations.sends(self.app(14, "T").plan), situations.sends(self.app(14).plan))

    def test_the_survey_of_sources(self):
        # Luanti: 57 bytes ten times a second, over 4 kbit/s and under 6. A muted call: 73 bytes fifty times a second.
        for (n, letter), (size, each) in {(16, "B"): (57, 10), (21, "B"): (57, 10), (25, "A"): (73, 50)}.items():
            got = situations.sends(self.app(n, letter).plan)
            seconds = 60 if n == 25 else situations.length(n)[2]
            self.assertEqual(({s for _, s in got}, len(got)), ({size}, each * seconds))
        self.assertTrue(4000 < 57 * 10 * 8 < 6000)
        # Signal's frames are all of one size, and in a silence one comes each 0.42 s or so and never later; after each run of them, a frame of
        # two bytes, 60 ms on, and no second one.
        got = situations.sends(self.app(2).plan)
        self.assertEqual({s for _, s in got}, {268, 30})
        full = [us for us, size in got if size == 268]
        gaps = [(b - a) / 1000 for a, b in zip(full, full[1:])]
        self.assertTrue(min(gaps) == 60 and 300 < max(gaps) <= 480 and sum(gap > 300 for gap in gaps) > 10, max(gaps))
        for (_, _), (a, size), (b, after) in zip(got, got[1:], got[2:]):
            self.assertEqual(after == 30, b - a == 60_000 and b not in full, (a, b))
            self.assertFalse(size == after == 30)
        # And its minute is one of turns, in no stretch of half a minute even: with the kept minute, and with one that never pauses.
        for k in range(1, 4):
            sent = [us for us, size in situations.sends(situations.make(situations.name(2, "36", k)).apps[0].plan) if size == 268]
            runs, begin = [], sent[0]
            for a, b in zip(sent, sent[1:]):
                if b - a > 300_000:
                    runs.append(a - begin)
                    begin = b
            self.assertLess(max(runs + [sent[-1] - begin]), 20 * S)
        with self.assertRaises(CellError):
            always = type("Always", (), {"__init__": lambda self, words: None, "sizes": lambda self, *a: [240] * 2000})
            kept, plans.Kept = plans.Kept, always
            try:
                situations.make("c02-a34-1")
            finally:
                plans.Kept = kept
        self.assertEqual((self.app(25).sound, self.app(25).plan.records), ("sound", [(60 * S, 60 * S)]))

    def test_what_is_played(self):
        for n, cell in self.cells.items():
            self.assertEqual({a.letter for a in cell.apps if not a.played}, {14: {"T"}, 15: {"A"}, 16: {"A", "B"}, 17: {"A"}, 18: {"A"}, 19: {"A"}, 21: {"B"}}.get(n, set()))
            for a in cell.apps:
                self.assertEqual((a.plan.made["cell"], a.plan.made["apps"]), (cell.session, str(sum(x.played for x in cell.apps))))

    def test_which_need_other_makers_programs(self):
        self.assertEqual({n for n in situations.SITUATIONS if situations.others(f"c{n:02}")}, {15, 16, 17, 18, 19, 21})

    def test_answers_and_tls_count_as_sent(self):
        plan = self.app(24, "B").plan
        self.assertEqual([s for s in plan.sends if s.side == "a"], [])
        got = situations.sends(plan)
        self.assertEqual((len(got), {size for _, size in got}), (sum(1 for s in plan.sends) // 2, {35}))
        self.assertEqual({size for _, size in situations.sends(self.app(6).plan)}, {15 + applog.TLS_RECORD})

    def test_a_recording_is_for_a_situation_alone(self):
        text = self.app(1).plan.text()
        line = "record\t60000000\t60000000\n"
        self.assertIn(line, text)
        for bad in (line * 2, "record\t0\t0\n", "record\t60000000\t120000001\n", "record\t1\n"):
            with self.assertRaises(plans.PlanError, msg=bad):
                plans.parse(text.replace(line, bad))
        with self.assertRaises(plans.PlanError):
            plans.parse(text.replace("pool\tstudy", "pool\ttrial"))
        with self.assertRaises(plans.PlanError):  # nor are the situations' own senders classes
            plans.parse(self.app(7).plan.text().replace("pool\tstudy", "pool\ttrial").replace("record\t60000000\t60000000\n", ""))
        for bad in ("c26-a34-1", "c1-a34-1", "c01-a35-1", "c01-34-1", "voice-20-1"):
            with self.assertRaises(CellError):
                situations.make(bad)


if __name__ == "__main__":
    unittest.main()
