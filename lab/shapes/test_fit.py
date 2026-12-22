# SPDX-License-Identifier: Apache-2.0
"""The fit of R1's free constants (fit.py): the grid against the rule itself, the choice on made-up scores and on made-up traces whose
best point is known, ties, sets with no admissible point, and what is refused."""
import contextlib
import hashlib
import io
import itertools
import json
import os
import random
import tempfile
import unittest

import classes
import counters
import fit
import rules
import scoring
import shapes
import synthetic
from rules import DEVIATION, MEDIAN, R0, R1
from tracefile import Packet, Trace, encode

APP = 10001
WALL = 1_000_000_000_000


def session(name, seconds, family="own", number=0):
    """A session whose app sends, in each second, `seconds`' (small, large) packets; steady throughout where its class is."""
    packets = [Packet(us, WALL + us // 1000, 1, APP, False, 100 if i < small else 900, 1000)
               for s, (small, large) in enumerate(seconds) for i in range(small + large) for us in (s * 1_000_000 + i * 1000,)]
    whole = [[0, len(seconds) * 1000]]
    steady, audio = classes.CLASSES[name]
    label = {"format": 1, "session": f"{name}-{family}-{number}", "class": name, "split": "training", "family": family, "condition": {}, "uid": APP,
             "from_ms": 0, "to_ms": len(seconds) * 1000, "steady_ms": whole if steady else [], "audio_ms": whole if audio else [], "sends": dict.fromkeys(scoring.SENDS, 0), "files": []}
    scoring.check_label(label)
    return scoring.Session(label, Trace(WALL, 0, packets))


def fitted(sessions, statistic=DEVIATION, grids=fit.GRIDS):
    return fit.Fit([fit.prepare(s, 30, 300, counters.PAYLOAD, grids) for s in sessions], statistic, 30, grids)


class Grid(unittest.TestCase):
    def test_every_point_is_the_rule_itself(self):
        # The grid's short way against the scorer's: made-up sessions of every kind, and ones that break and vary at random.
        r = random.Random(4)
        sessions = []
        for name in ("voice-20-dtx", "voice-60", "acks-quic", "screen-share"):
            trace, _, label = synthetic.make(name, 2, 70)
            sessions.append(scoring.Session(label, trace))
        for k in range(6):
            level = r.choice((9, 20, 50))
            ups = [0 if r.random() < 0.05 else max(0, int(r.gauss(level, level * r.choice((0.02, 0.1, 0.25))))) for _ in range(70)]
            sessions.append(session(r.choice(("game-sync", "upload")), [(n - n // 9, n // 9) for n in ups], number=k))
        # At the edges of the constants: exactly 10 a second and 90 % small in a session of one window; a quiet stretch between
        # two alike; and one stated before the session's own time began.
        edges = [session("game-sync", even(10, 0, 30)), session("upload", even(50, 5, 30)), session("game-sync", even(50, 0, 32) + even(0, 0, 20) + even(50, 0, 32))]
        begun = session("game-sync", even(50, 0, 70), number=1)
        begun.label.update(from_ms=35_000, steady_ms=[[35_000, 70_000]])
        for counting, s in itertools.product((counters.PAYLOAD, counters.ALL), sessions + edges + [begun]):
            prepared = fit.prepare(s, 30, 300, counting)
            for statistic, grid in fit.GRIDS.items():
                got = fit.outcomes(prepared, statistic, 30, grid)
                self.assertEqual(len(got), len(list(itertools.product(*(v for _, v, _ in grid)))))
                for point in r.sample(sorted(got), 200 if s in edges else 20):
                    rule = R1(counting=counting, spread=statistic, **{name: v[i] for (name, v, _), i in zip(grid, point)})
                    scored = scoring.score(s, rule, R0())
                    self.assertEqual(got[point], (scored.false, scored.missed, scored.episodes), (s.label["session"], rule))


class Choice(unittest.TestCase):
    """On scores made up for a grid of 5 by 5, open on every side but the second constant's first."""

    GRID = (("min_per_s", (1, 2, 3, 4, 5), (False, False)), ("hold_s", (0, 1, 2, 3, 4), (True, False)))

    def choose(self, rows, missed=None):
        """`rows`: a line for each value of the first constant, `.` admissible and `x` not; `missed` the same, in digits."""
        at = lambda lines: {(i, j): c for i, line in enumerate(lines) for j, c in enumerate(line)}
        false = {p: int(c == "x") for p, c in at(rows).items()}
        return fit.choose(false, {p: int(c) for p, c in at(missed or ["00000"] * 5).items()}, 9, self.GRID)

    def test_the_furthest_from_the_failing(self):
        # The grid's edge is three steps from its middle row; the hold's closed side is no edge, so its first three all tie.
        self.assertEqual(self.choose([".....", ".....", ".....", ".....", "....."]), fit.Choice((2, 1), 0, 9, 3, 25))
        self.assertEqual(self.choose(["xxxxx", "x...x", "x...x", "x...x", "xxxxx"]), fit.Choice((2, 2), 0, 9, 2, 9))
        # Two steps from the rate's open edge above and from the x's below: the second row, on the hold's closed side.
        self.assertEqual(self.choose(["....x", "....x", "....x", "xxxxx", "xxxxx"]), fit.Choice((1, 1), 0, 9, 2, 12))

    def test_fewer_misses_come_first(self):
        # One point misses none: it is taken, though its neighbours all miss one.
        got = self.choose(["....."] * 5, ["11111", "11111", "11111", "11101", "11111"])
        self.assertEqual(got, fit.Choice((3, 3), 0, 9, 1, 1))
        # A point that misses none but is not admissible is no point.
        got = self.choose([".....", ".....", ".....", "...x.", "....."], ["11111", "11111", "11111", "11101", "11111"])
        self.assertEqual((got.missed, got.kept), (1, 24))

    def test_ties(self):
        # Three points one step from what fails, in a row: the middle one.
        self.assertEqual(self.choose(["xxxxx", "xxxxx", "x...x", "xxxxx", "xxxxx"]).point, (2, 2))
        # Two alone, as far from each other as from nothing: the stricter, the larger rate.
        self.assertEqual(self.choose(["xxxxx", "x.xxx", "xxxxx", "x.xxx", "xxxxx"]).point, (3, 1))
        # And the shorter hold.
        self.assertEqual(self.choose(["xxxxx", "x.x.x", "xxxxx", "xxxxx", "xxxxx"]).point, (1, 1))

    def test_no_point(self):
        self.assertIsNone(self.choose(["xxxxx"] * 5))

    def test_a_grid_closed_on_every_side(self):
        grid = (("hold_s", (0, 1, 2), (True, True)),)
        self.assertEqual(fit.margins({(0,), (1,), (2,)}, grid), {(0,): 1, (1,): 1, (2,): 1})
        self.assertEqual(fit.margins({(0,), (1,)}, grid), {(1,): 1, (0,): 2})

    def test_where_a_constant_can_go_no_further(self):
        ends = {(statistic, name): closed for statistic, grid in fit.GRIDS.items() for name, _, closed in grid}
        self.assertEqual({k for k, closed in ends.items() if closed[0]}, {(DEVIATION, "hold_s"), (MEDIAN, "hold_s"), (MEDIAN, "off_s")})
        self.assertEqual({k for k, closed in ends.items() if closed[1]}, {(DEVIATION, "small_share_pm"), (MEDIAN, "small_share_pm")})
        # On a closed last end, the furthest lies at that end.
        grid = (("small_share_pm", (1, 2, 3), (False, True)),)
        self.assertEqual(fit.margins({(0,), (1,), (2,)}, grid), {(0,): 1, (1,): 2, (2,): 3})

    def test_which_statistic(self):
        c = lambda missed: fit.Choice((0,), missed, 9, 1, 1)
        for deviation, median, taken in ((c(2), c(2), DEVIATION), (c(2), c(3), DEVIATION), (c(2), c(1), MEDIAN), (None, c(9), MEDIAN), (c(9), None, DEVIATION), (None, None, None)):
            self.assertEqual(fit.better(deviation, median), taken)


def even(n, large=0, length=60):
    return [(n - large, large)] * length


def swinging(low, high, length=60):
    """Seconds that alternate: their deviation over their mean is (high - low) / (high + low)."""
    return [(low, 0), (high, 0)] * (length // 2)


class Known(unittest.TestCase):
    """Sessions that leave one value of a constant possible each."""

    # The least rate: 9 a second must not be stated, 11 must. The share of small ones: 84 of 100 must not, 87 must. The deviation: 21 % must
    # not, 18 % must.
    BELOW = [("backup", even(9)), ("upload", even(100, 16)), ("screen-share", swinging(79, 121))]
    ABOVE = [("game-sync", even(11)), ("datachannel", even(100, 13)), ("game-input", swinging(82, 118))]

    def sessions(self, *more):
        return [session(name, seconds) for name, seconds in self.BELOW + self.ABOVE] + list(more)

    def test_the_one_point_there_is(self):
        f = fitted(self.sessions())
        choice = f.choose()
        # The hold changes nothing here, so its six values tie: the middle of them, the shorter of the two.
        self.assertEqual(f.constants(choice.point), {"small_share_pm": 850, "spread_pm": 200, "min_per_s": 10, "hold_s": 2})
        self.assertEqual((choice.missed, choice.episodes, choice.margin, choice.kept), (0, 3, 1, 6))
        scored = scoring.table(self.sessions(), R1(**f.constants(choice.point)), R0())[0]
        self.assertEqual([(sum(x.false for x in row.sessions), sum(x.missed for x in row.sessions)) for row in scored], [(0, 0)] * 6)

    def test_what_cannot_be_had_is_missed(self):
        # An upload at 19 % must not be stated: the 18 % one can no longer be told from it at any bound of the grid, and is missed.
        f = fitted(self.sessions(session("upload", swinging(81, 119), number=1)))
        choice = f.choose()
        self.assertEqual((choice.missed, choice.episodes, f.constants(choice.point)["spread_pm"] <= 150), (1, 3, True))

    def test_no_admissible_point(self):
        f = fitted([session("game-sync", even(50)), session("upload", even(50)), session("telemetry", even(1))])
        self.assertIsNone(f.choose())
        point, wrong = f.nearest()
        self.assertEqual((wrong, f.constants(point)), ({"upload": 1}, {"small_share_pm": 1000, "spread_pm": 50, "min_per_s": 20, "hold_s": 0}))
        said = []
        self.assertIsNone(fit.tell(f, said.append))
        self.assertIn("no point without a false statement", said[0])
        self.assertIn("upload 1", said[0])

    def test_the_acknowledgements_over_quic_rule_nothing_out(self):
        f = fitted([session("game-sync", even(50)), session("acks-quic", even(50))])
        self.assertEqual(f.choose().missed, 0)
        said = []
        fit.tell(f, said.append)
        self.assertTrue(any("ruled nothing out: acks-quic 1" in line for line in said), said)
        self.assertIsNone(fitted([session("game-sync", even(50)), session("acks-tcp", even(50))]).choose())

    def test_one_quiet_second_in_ten_takes_the_median(self):
        # Three quiet seconds in thirty: the deviation is a third of the mean, as is that of an upload that swings by a third.
        gaps = [(0, 0) if s % 10 == 5 else (50, 0) for s in range(60)]
        sessions = [session("game-sync", gaps), session("upload", swinging(68, 132))]
        deviation, median = fitted(sessions).choose(), fitted(sessions, MEDIAN).choose()
        self.assertEqual((deviation.missed, median.missed, fit.better(deviation, median)), (1, 0, MEDIAN))
        self.assertGreaterEqual(fitted(sessions, MEDIAN).constants(median.point)["off_s"], 3)

    def test_without_a_family(self):
        # The second maker's backup sends 13 a second: with it the rate is 15 at the least; without it, less.
        first = [session("game-sync", even(30)), session("backup", even(5))]
        second = [session("backup", even(13), "other"), session("game-sync", even(16), "other")]
        f = fitted(first + second)
        rate = lambda without=None: f.constants(f.choose(without).point)["min_per_s"]
        self.assertEqual((rate(), rate("other"), rate("own")), (15, 12, 15))
        said = []
        fit.tell(f, said.append)
        self.assertNotIn("one family", "\n".join(said))
        self.assertIn("on other it then has 1 false, 0 of 1 episodes missed", "\n".join(said))
        self.assertIn("'min_per_s': -1", next(line for line in said if "without other" in line))
        self.assertIn("does not move", next(line for line in said if "without own" in line))


class CommandLine(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = folder.name

    def run_(self, tool, *args):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            status = tool.main(list(args))
        return status, out.getvalue(), err.getvalue()

    def keep(self, s, split="training"):
        folder = os.path.join(self.folder, s.label["session"])
        os.makedirs(folder)
        s.trace.synthetic = split == "test"
        blob = encode(s.trace)
        with open(os.path.join(folder, "t.bin"), "wb") as f:
            f.write(blob)
        with open(os.path.join(folder, "session.json"), "w", encoding="utf-8") as f:
            json.dump({**s.label, "split": split, "files": [{"name": "t.bin", "sha256": hashlib.sha256(blob).hexdigest()}]}, f)
        return folder

    def test_a_fit_written_and_read(self):
        quiet = [self.keep(session(name, even(1), number=9)) for name in classes.CLASSES if fit.counted(name)]
        folders = quiet + [self.keep(session(name, seconds)) for name, seconds in Known.BELOW + Known.ABOVE]
        path = os.path.join(self.folder, "fit.json")
        status, out, err = self.run_(fit, *folders, "--out", path)
        self.assertEqual((status, err), (0, ""))
        with open(path, encoding="utf-8") as f:
            data = json.load(f)
        r1 = rules.from_json(R1, data["r1"])
        self.assertEqual((r1.small_share_pm, r1.spread, r1.spread_pm, r1.min_per_s, r1.counting), (850, DEVIATION, 200, 10, "payload"))
        self.assertEqual((len(data["fitted_on"]), data["void"], "registered_ms" in data), (len(folders), [], False))
        self.assertIn('"small_share_pm": 850', self.run_(shapes, "score", "--rules", path, folders[-1])[1])
        self.assertIn("KeyError", self.run_(shapes, "score", "--registration", path, folders[-1])[2])  # no date: no registration
        self.assertIn("FileExistsError", self.run_(fit, *folders, "--out", path)[2])

    def test_refused(self):
        path = os.path.join(self.folder, "fit.json")
        made, real = self.keep(session("game-sync", even(50)), "test"), self.keep(session("game-sync", even(50), "real"))
        held = self.keep(session("game-sync", even(50), "held"), "heldout")
        for args, words in (((made,), "training sessions alone"), ((made, "--out", path), "training sessions alone"), ((made, "--try", "--out", path), "fix no constant"),
                            ((real, "--try"), "--try takes made-up ones"), ((made, real), "one split at a time"), ((held,), "registered rules"),
                            ((real, real), "given twice"), ((real, "--out", path), "no session of")):
            status, out, err = self.run_(fit, *args)
            self.assertEqual((status, out), (1, ""), args)
            self.assertIn(words, err)
        quiet = [self.keep(session(name, even(1), number=9)) for name in classes.CLASSES if fit.counted(name)]
        self.assertIn("nothing to miss", self.run_(fit, *quiet, "--out", path)[2])
        self.assertFalse(os.path.exists(path))
        self.assertTrue(self.run_(fit, "--try", made)[1].startswith("# Made-up sessions"))

    def test_no_point_writes_nothing(self):
        folders = [self.keep(session(name, even(50), number=9)) for name in classes.CLASSES if fit.counted(name)] + [self.keep(session("game-sync", even(50)))]
        path = os.path.join(self.folder, "fit.json")
        status, out, _ = self.run_(fit, *folders, "--out", path)
        self.assertEqual((status, os.path.exists(path)), (1, False))
        self.assertIn("no constant is fixed", out)

    def test_a_void_session_is_told_and_left_out(self):
        s = session("game-sync", even(50), "lossy")
        s.trace.dropped = 3
        out = self.run_(fit, self.keep(s), self.keep(session("game-sync", even(50))))[1]
        self.assertIn("# void: game-sync-lossy-0: 3 packets dropped", out)
        self.assertIn("0 of 1 episodes missed", out)
        self.assertNotIn("of 2 episodes", out)
        self.assertLess(out.index("payload alone"), out.index("every packet"))


if __name__ == "__main__":
    unittest.main()
