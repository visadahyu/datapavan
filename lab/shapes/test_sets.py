# SPDX-License-Identifier: Apache-2.0
"""The list of a whole set of sessions (sets.py): no session twice, a fair share of each class wherever a night is cut, and what became of each."""
import contextlib
import io
import json
import os
import tempfile
import unittest
from collections import Counter, defaultdict

import classes
import plans
import scoring
import sets
import situations
from sets import SetError

HOURS, EMULATORS = 9, 4


class Made(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.sets = {pool: sets.make(sets.sizes(pool), EMULATORS, HOURS) for pool in ("training", "heldout")}

    def test_no_session_twice(self):
        for pool, rows in self.sets.items():
            self.assertEqual(len({r.session for r in rows}), len(rows))
            self.assertEqual(len({(r.name, r.seed) for r in rows}), len(rows), pool)  # over every condition: no two have one plan
            self.assertTrue(all(plans.NAME.fullmatch(r.session) for r in rows))
            many = {(name, condition): n for (name, condition), (n, _) in sets.streams(sets.sizes(pool)).items()}
            self.assertEqual(Counter((r.name, r.condition) for r in rows), many)
        self.assertEqual({r.name for r in self.sets["training"]}, set(classes.CLASSES))

    def test_every_night_has_its_time(self):
        for rows in self.sets.values():
            for (night, emulator), seconds in self.time(rows).items():
                self.assertLess(seconds + sets.START, HOURS * 3600, (night, emulator))
            # And no emulator stands idle while another works: all nights but the last are full.
            last = max(r.night for r in rows)
            for (night, _), seconds in self.time(rows).items():
                self.assertTrue(night == last or seconds > 0.75 * HOURS * 3600, (night, seconds))

    @staticmethod
    def time(rows):
        out = Counter()
        for r in rows:
            out[(r.night, r.emulator)] += sets.cost(r.seconds)
        return out

    def test_a_cut_night_leaves_a_fair_part_of_each_class(self):
        rows = self.sets["training"]
        for cut in (0.25, 0.5, 0.75):
            # Every emulator of the first night stopped at this part of it.
            hands = defaultdict(list)
            for r in rows:
                if r.night == 0:
                    hands[r.emulator].append(r)
            played = Counter(r.name for hand in hands.values() for r in hand[: int(cut * len(hand))])
            share = sum(played.values()) / len(rows)
            for name in classes.CLASSES:
                self.assertLessEqual(abs(played[name] - 20 * share), 2.5, (cut, name, played[name], 20 * share))

    def test_a_class_is_not_one_emulators_nor_one_hours(self):
        rows = self.sets["training"]
        for name in classes.CLASSES:
            mine = [r for r in rows if r.name == name]
            self.assertGreaterEqual(len({r.emulator for r in mine}), 3, name)
            self.assertLessEqual(max(Counter(r.emulator for r in mine).values()), 12, name)
        together = sum(a.name == b.name for a, b in zip(rows, rows[1:]) if (a.night, a.emulator) == (b.night, b.emulator))
        self.assertLess(together, len(rows) / 20)

    def test_one_start_for_one_way(self):
        rows = self.sets["heldout"]
        for (night, emulator) in {(r.night, r.emulator) for r in rows}:
            hand = [r.setup for r in rows if (r.night, r.emulator) == (night, emulator)]
            changes = sum(a != b for a, b in zip(hand, hand[1:]))
            self.assertEqual(changes + 1, len(set(hand)), (night, emulator))
            # And the night still holds it, with every start and each block's own.
            used = sum(sets.cost(r.seconds) for r in rows if (r.night, r.emulator) == (night, emulator))
            self.assertLess(used + (changes + 3) * sets.START, HOURS * 3600, (night, emulator, changes))

    def test_the_same_list_again(self):
        self.assertEqual(sets.make(sets.sizes("training"), EMULATORS, HOURS), self.sets["training"])
        self.assertNotEqual(sets.make(sets.sizes("training"), EMULATORS, HOURS, seed="other"), self.sets["training"])

    def test_the_study(self):
        rows = sets.make(None, 2, 9, back_pm=50, seed="study", many=sets.study())
        self.assertEqual({r.session for r in rows}, set(situations.sessions()))
        self.assertEqual((len(rows), max(r.night for r in rows), {r.setup[0] for r in rows}), (227, 0, {"30", "31", "34", "36"}))
        for r in rows:
            self.assertTrue(r.session.startswith(f"{r.name}-a{r.setup[0]}-"))
        self.assertEqual(len(sets.make(None, 2, 1, many=sets.study(["c01", "c13"], ["30", "31"], 1))), 3)

    def test_refused(self):
        good = {"classes": ["mqtt"], "sessions": 2, "seconds": 300, "conditions": [{}]}
        for bad in ({"classes": ["walkie"]}, {"classes": ["mqtt", "mqtt"]}, {"sessions": 0}, {"seconds": 1.5}, {"conditions": [{"wind": "north"}]}, {"conditions": [{"android": "13"}]},
                    {"conditions": [{"link": "loss-99"}]}, {"conditions": [{}, {"android": "14"}]}, {"conditions": [{"screen": "dim"}]}):
            with self.assertRaises(SetError, msg=bad):
                sets.make([{**good, **bad}], 1, 9)
        with self.assertRaises(SetError):
            sets.make(sets.sizes("training"), EMULATORS, HOURS, nights=2)
        self.assertEqual(max(r.night for r in sets.make(sets.sizes("training"), EMULATORS, HOURS, nights=3)), 2)


class Kept(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = folder.name
        self.set = os.path.join(self.root, "one")
        self.sizes = os.path.join(self.root, "sizes.json")
        with open(self.sizes, "w", encoding="utf-8") as f:
            json.dump([{"classes": ["mqtt", "sensor-8"], "sessions": 3, "seconds": 300, "conditions": [{}, {"via": "wireguard"}]}], f)

    def said(self, *args):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = sets.main(list(args))
        return code, out.getvalue(), err.getvalue()

    def made(self, name="one", pool="trial"):
        self.assertEqual(self.said("make", os.path.join(self.root, name), self.sizes, "--pool", pool, "--emulators", "2")[0], 0)
        return sets.read(os.path.join(self.root, name))[1]

    def told(self, run, session, *words, label=True):
        """A run's ledger with these lines on the session, and its folder with a label."""
        folder = os.path.join(self.set, "runs", run, "sessions", session)
        os.makedirs(folder, exist_ok=True)
        if label:
            open(os.path.join(folder, "session.json"), "w").close()
        for what in words:
            scoring.write_ledger(folder, session, session.rsplit("-", 1)[0], "trial", what)
        return folder

    def test_written_and_read(self):
        rows = self.made()
        self.assertEqual((len(rows), {r.setup for r in rows}), (12, {("34", "direct"), ("34", "wireguard")}))
        self.assertIn("FileExistsError", self.said("make", self.set, self.sizes, "--pool", "trial")[2])
        path = os.path.join(self.set, sets.LIST)
        with open(path, encoding="ascii") as f:
            text = f.read()
        for bad in (text[: text.rindex("\n", 0, -1) + 1], text.replace("shapes-set 1", "shapes-set 2"), text + text.splitlines()[-1] + "\n", text[:-1]):
            with open(path, "w", encoding="ascii") as f:
                f.write(bad)
            with self.assertRaises(SetError):
                sets.read(self.set)

    def test_the_next_set_has_other_seeds(self):
        mine = {r.session for r in self.made()}
        self.assertFalse(mine & {r.session for r in self.made("two")})
        # Another pool draws apart from this one, and may count from 1 again; training wants every class.
        self.assertIn("the fit asks for every class", self.said("make", os.path.join(self.root, "three"), self.sizes, "--pool", "training")[2])
        self.assertEqual({r.seed for r in self.made("three", "heldout") if r.name == "mqtt"}, set(range(1, 7)))

    def test_what_became_of_each(self):
        rows = self.made()
        a, b, c, d, e, f = (r.session for r in rows[:6])
        kept = self.told("api34-20270101T000000Z-5580", a, "not kept: the engine started afresh", "whole")
        self.told("api34-20270101T000000Z-5580", b, "whole", "void: the engine's count is not the capture's: 1 more")
        for night in "123":
            self.told(f"api34-2027010{night}T000000Z-5582", c, "no label: cut")
        self.told("api34-20270101T000000Z-5580", d, *["not played: it did not begin"] * 5, label=False)
        self.told("api34-20270101T000000Z-5580", e, "whole", label=False)  # a ledger's word without its label is none
        self.told("api34-20270102T000000Z-5580", f, "not whole: cut", "not kept: it did not come whole")
        again = self.told("api34-20270103T000000Z-5580", f, "fits, but 1.2% left out for lateness")
        state = sets.became(self.set, rows)
        self.assertEqual([state[s] for s in (a, b, c, d, e, f)], [("kept", kept), ("missing", 1), ("given up", "no label: cut"), ("missing", 0), ("missing", 0), ("kept", again)])
        self.assertEqual(self.said("folders", self.set)[1].split(), [kept, again])
        out = self.said("status", self.set)[1]
        self.assertIn("# trial: 12 sessions, 2 kept, 1 given up, 9 missing: 1 hours of one emulator", out)
        self.assertIn(f"# given up: {c}: no label: cut", out)
        # What is asked of the next night: what is missing, never what is kept or given up.
        due = sets.next_block(rows, state, set(), 0, rows[0].emulator, 9 * 3600, 9 * 3600)
        self.assertFalse({a, c, f} & {r.session for r in due})
        self.assertEqual(len({r.setup for r in due}), 1)

    def test_a_fourth_try_is_none(self):
        rows = self.made()
        a, b = (r.session for r in rows[:2])
        for night in "123":
            self.told(f"api34-2027010{night}T000000Z-5580", a, "not kept: it did not come whole", label=False)
        self.told("api34-20270104T000000Z-5580", a, "whole")
        self.told("api34-20270101T000000Z-5580", b, "not kept: it did not come whole", "whole", "void: the engine's count is not the capture's: 1 more")
        kept = self.told("api34-20270102T000000Z-5580", b, "whole")
        state = sets.became(self.set, rows)
        self.assertEqual((state[a][0], state[b]), ("given up", ("kept", kept)))

    def test_a_situation_that_ends(self):
        # Twice missing from Android's list on Android 14: its third session is not played there, and is on Android 11.
        self.assertEqual(self.said("study", self.set, "--only", "c01", "--trial")[0], 0)
        rows = sets.read(self.set)[1]
        for k in (1, 2):
            self.told("api34-20270101T000000Z-5580", f"c01-a34-{k}", f"not kept: a recording of A is {scoring.UNLISTED}", label=False)
        state = sets.became(self.set, rows)
        self.assertEqual((state["c01-a34-3"][0], state["c01-a34-1"][0], state["c01-a30-3"]), ("given up", "given up", ("missing", 0)))
        self.assertIn("a part of the study is a trial", self.said("study", self.set + "2", "--only", "c01")[2])

    def test_the_next_block(self):
        rows = sets.make(sets.sizes("training"), 2, 3)
        state = {r.session: ("missing", 0) for r in rows}
        block = lambda taken=(), night=1, emulator=0, seconds=9 * 3600, longest=3600: sets.next_block(rows, state, set(taken), night, emulator, seconds, longest)
        first = block()
        self.assertEqual({(r.night, r.emulator) for r in first}, {(0, 0)})  # what the night before left comes first
        self.assertLessEqual(sets.START + sum(sets.cost(r.seconds) for r in first), 3600)
        for r in rows:
            if r.night == 0:
                state[r.session] = ("kept", "")
        self.assertEqual({(r.night, r.emulator) for r in block()}, {(1, 0)})
        self.assertFalse({r.session for r in block()} & {r.session for r in block([r.session for r in block()])})
        # Never another's beside its own, though there is time for more.
        self.assertEqual({(r.night, r.emulator) for r in block(longest=9 * 3600)}, {(1, 0)})
        # Its own done, it helps the other; then the nights after.
        own = [r.session for r in rows if (r.night, r.emulator) == (1, 0)]
        self.assertEqual({(r.night, r.emulator) for r in block(own)}, {(1, 1)})
        self.assertEqual({r.night for r in block([r.session for r in rows if r.night == 1])}, {2})
        # Nothing that the time left does not hold.
        self.assertEqual(block(seconds=sets.START + 300), [])
        self.assertEqual(len(block(seconds=sets.START + 306)), 1)

    def test_what_is_registered(self):
        rows = self.made()
        base = {"android": "34", "via": "direct", "screen": "on"}
        sizes = json.loads(self.said("registered", self.set)[1])
        want = [[name, {**base, "via": via}, 3] for name in ("mqtt", "sensor-8") for via in ("direct", "wireguard")]
        self.assertEqual(sorted(sizes, key=str), sorted(want, key=lambda w: str([w[0], dict(sorted(w[1].items())), w[2]])))
        with self.assertRaisesRegex(SetError, "missing: mqtt 6, sensor-8 6"):
            sets.finished([self.set], sizes)
        want = [self.told("api34-20270101T000000Z-5580", r.session, "whole") for r in rows]
        self.assertEqual(sets.finished([self.set], sizes), want)
        self.assertEqual(sets.kept(self.set), want)


if __name__ == "__main__":
    unittest.main()
