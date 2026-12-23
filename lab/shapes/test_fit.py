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
import shutil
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
BY = {"engine": "e", "sender": "s", "tools": "t"}


def session(name, seconds, family="own", number=0):
    """A session whose app sends, in each second, `seconds`' (small, large) packets; steady throughout where its class is."""
    packets = [Packet(us, WALL + us // 1000, 1, APP, False, 100 if i < small else 900, 1000)
               for s, (small, large) in enumerate(seconds) for i in range(small + large) for us in (s * 1_000_000 + i * 1000,)]
    whole = [[0, len(seconds) * 1000]]
    steady, audio = classes.CLASSES[name]
    label = {"format": 3, "by": BY, "beside": None, "session": f"{name}-{family}-{number}", "class": name, "split": "training", "family": family, "condition": {}, "uid": APP,
             "made": {"pool": "training"}, "plan": f"{name}-{family}-{number}",
             "from_ms": 0, "to_ms": len(seconds) * 1000, "steady_ms": whole if steady else [], "audio_ms": whole if audio else [], "sends": {**dict.fromkeys(scoring.SENDS, 0), "received_pm": None}, "files": []}
    scoring.check_label(label)
    return scoring.Session(label, Trace(WALL, 0, packets))


def fitted(sessions, statistic=DEVIATION, grids=fit.GRIDS):
    return fit.Fit([fit.prepare(s, 30, 300, counters.PAYLOAD, grids) for s in sessions], statistic, 30, grids)


class Grid(unittest.TestCase):
    def test_every_point_is_the_rule_itself(self):
        # The grid's short way against the scorer's: made-up sessions of every kind, and ones that break and vary at random.
        r = random.Random(4)
        sessions = []
        for name in ("voice-20-dtx", "voice-60", "acks-quic", "screen-share-15"):
            trace, _, label = synthetic.make(name, 2, 70)
            sessions.append(scoring.Session(label, trace))
        for k in range(6):
            level = r.choice((9, 20, 50))
            ups = [0 if r.random() < 0.05 else max(0, int(r.gauss(level, level * r.choice((0.02, 0.1, 0.25))))) for _ in range(70)]
            sessions.append(session(r.choice(("game-sync-30", "upload")), [(n - n // 9, n // 9) for n in ups], number=k))
        # At the edges of the constants: exactly 10 a second and 90 % small in a session of one window; a quiet stretch between
        # two alike; and one stated before the session's own time began.
        edges = [session("game-sync-30", even(10, 0, 30)), session("upload", even(50, 5, 30)), session("game-sync-30", even(50, 0, 32) + even(0, 0, 20) + even(50, 0, 32))]
        begun = session("game-sync-30", even(50, 0, 70), number=1)
        begun.label.update(from_ms=35_000, steady_ms=[[35_000, 70_000]])
        for counting, s in itertools.product((counters.PAYLOAD, counters.ALL), sessions + edges + [begun]):
            prepared = fit.prepare(s, 30, 300, counting)
            for statistic, grid in fit.GRIDS.items():
                false, missed, episodes = fit.outcomes(prepared, statistic, 30, grid)
                got = {p: (f, m, episodes) for p, f, m in zip(fit.points(grid), false, missed, strict=True)}
                for point in r.sample(sorted(got), 200 if s in edges else 20):
                    rule = R1(counting=counting, spread=statistic, **{name: v[i] for (name, v, _), i in zip(grid, point)})
                    scored = scoring.score(s, rule, R0())
                    self.assertEqual(got[point], (scored.false, scored.missed, scored.episodes), (s.label["session"], rule))


class Choice(unittest.TestCase):
    """On scores made up for a grid of 5 by 5, open on every side but the second constant's first."""

    GRID = (("min_per_s", (1, 2, 3, 4, 5), (False, False)), ("hold_s", (0, 1, 2, 3, 4), (True, False)))

    def choose(self, rows, missed=None):
        """`rows`: a line for each value of the first constant, `.` admissible and `x` not; `missed` the same, in digits."""
        return fit.choose([int(c == "x") for c in "".join(rows)], [int(c) for c in "".join(missed or ["00000"] * 5)], 9, self.GRID)

    def test_the_furthest_from_the_failing(self):
        # The grid's edge is three steps from its middle row. Every hold does as well there: none is taken.
        self.assertEqual(self.choose([".....", ".....", ".....", ".....", "....."]), fit.Choice((2, 0), 0, 9, 3, 25))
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

    def test_a_hold_that_nothing_asks_for_is_none(self):
        self.assertEqual(self.choose(["xxxxx", "xxxxx", ".....", "xxxxx", "xxxxx"]).point, (2, 0))
        # One value of it that does worse, and it is chosen as any other; and a rate is never taken so, whose first value means no such thing.
        self.assertEqual(self.choose(["xxxxx", "xxxxx", "....x", "xxxxx", "xxxxx"]).point, (2, 1))
        self.assertEqual(self.choose(["..xxx"] * 5).point, (2, 0))

    def test_no_point(self):
        self.assertIsNone(self.choose(["xxxxx"] * 5))

    def test_a_grid_closed_on_every_side(self):
        grid = (("hold_s", (0, 1, 2), (True, True)),)
        self.assertEqual(fit.margins([True, True, True], grid), [1, 1, 1])
        self.assertEqual(fit.margins([True, True, False], grid), [2, 1, 0])

    def test_margins_are_the_steps_to_the_nearest_not_kept(self):
        # Against the definition itself, on grids of three constants kept at random: the largest number of steps along one.
        r = random.Random(9)
        for _ in range(30):
            grid = tuple((str(k), tuple(range(r.randint(2, 5))), (r.random() < 0.4, r.random() < 0.4)) for k in range(3))
            kept = {p: r.random() < 0.93 for p in fit.points(grid)}
            around = itertools.product(*(range(-1 if not first else 0, len(v) + (not last)) for _, v, (first, last) in grid))
            bare = [p for p in around if not kept.get(p, False)]
            steps = lambda p: min((max(abs(a - b) for a, b in zip(p, q)) for q in bare), default=1)
            self.assertEqual(fit.margins(list(kept.values()), grid), [steps(p) if k else 0 for p, k in kept.items()])

    def test_where_a_constant_can_go_no_further(self):
        ends = {(statistic, name): closed for statistic, grid in fit.GRIDS.items() for name, _, closed in grid}
        self.assertEqual({k for k, closed in ends.items() if closed[0]}, {(DEVIATION, "hold_s"), (MEDIAN, "hold_s"), (MEDIAN, "off_s")})
        self.assertEqual({k for k, closed in ends.items() if closed[1]}, {(DEVIATION, "small_share_pm"), (MEDIAN, "small_share_pm")})
        # On a closed last end, the furthest lies at that end.
        grid = (("small_share_pm", (1, 2, 3), (False, True)),)
        self.assertEqual(fit.margins([True, True, True], grid), [1, 2, 3])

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

    # The least rate: 9 a second must not be stated, 11 must (the grid's next value is 12). The share of small ones: 84 of 100 must not, 87 must. The deviation: 21 % must
    # not, 18 % must.
    BELOW = [("backup", even(9)), ("upload", even(100, 16)), ("screen-share-15", swinging(79, 121))]
    ABOVE = [("game-sync-30", even(11)), ("datachannel-40", even(100, 13)), ("game-input-60", swinging(82, 118))]

    def sessions(self, *more):
        return [session(name, seconds) for name, seconds in self.BELOW + self.ABOVE] + list(more)

    def test_the_one_point_there_is(self):
        f = fitted(self.sessions())
        choice = f.choose()
        # The hold changes nothing here, so there is none.
        self.assertEqual(f.constants(choice.point), {"small_share_pm": 850, "spread_pm": 200, "min_per_s": 10, "hold_s": 0})
        self.assertEqual((choice.missed, choice.episodes, choice.margin, choice.kept), (0, 3, 1, 6))
        scored = scoring.table(self.sessions(), R1(**f.constants(choice.point)), R0())[0]
        self.assertEqual([(sum(x.false for x in row.sessions), sum(x.missed for x in row.sessions)) for row in scored], [(0, 0)] * 6)

    def test_what_cannot_be_had_is_missed(self):
        # An upload at 19 % must not be stated: the 18 % one can no longer be told from it at any bound of the grid, and is missed.
        f = fitted(self.sessions(session("upload", swinging(81, 119), number=1)))
        choice = f.choose()
        self.assertEqual((choice.missed, choice.episodes, f.constants(choice.point)["spread_pm"] <= 150), (1, 3, True))

    def test_no_admissible_point(self):
        f = fitted([session("game-sync-30", even(50)), session("upload", even(50)), session("telemetry", even(1))])
        self.assertIsNone(f.choose())
        point, wrong = f.nearest()
        self.assertEqual((wrong, f.constants(point)), ({"upload": 1}, {"small_share_pm": 1000, "spread_pm": 50, "min_per_s": 20, "hold_s": 0}))
        said = []
        self.assertIsNone(fit.tell(f, said.append))
        self.assertIn("no point without a false statement", said[0])
        self.assertIn("upload 1", said[0])

    def test_the_acknowledgements_over_quic_rule_nothing_out(self):
        f = fitted([session("game-sync-30", even(50)), session("acks-quic", even(50))])
        self.assertEqual(f.choose().missed, 0)
        said = []
        fit.tell(f, said.append)
        self.assertTrue(any("ruled nothing out: acks-quic 1" in line for line in said), said)
        self.assertIsNone(fitted([session("game-sync-30", even(50)), session("acks-tcp", even(50))]).choose())

    def test_one_quiet_second_in_ten_takes_the_median(self):
        # Three quiet seconds in thirty: the deviation is a third of the mean, as is that of an upload that swings by a third.
        gaps = [(0, 0) if s % 10 == 5 else (50, 0) for s in range(60)]
        sessions = [session("game-sync-30", gaps), session("upload", swinging(68, 132))]
        deviation, median = fitted(sessions).choose(), fitted(sessions, MEDIAN).choose()
        self.assertEqual((deviation.missed, median.missed, fit.better(deviation, median)), (1, 0, MEDIAN))
        self.assertGreaterEqual(fitted(sessions, MEDIAN).constants(median.point)["off_s"], 3)

    def told(self, sessions):
        """What is said of the choice made again without each."""
        fits = {statistic: fitted(sessions, statistic) for statistic in fit.GRIDS}
        said = []
        fit.tell_without(fits, *fit.taken(fits), said.append)
        return said

    def test_what_bounds_each_constant(self):
        f = fitted(self.sessions())
        bounds = f.bounds(f.choose())
        self.assertEqual(bounds, {"small_share_pm": [(800, ["upload"], []), (900, [], ["datachannel-40"])], "spread_pm": [(150, [], ["game-input-60"]), (250, ["screen-share-15"], [])],
                                  "min_per_s": [(9, ["backup"], []), (12, [], ["game-sync-30"])], "hold_s": [None, None]})

    def test_bounds_further_off_and_at_the_grids_end(self):
        # Between 6 a second, stated falsely at the grid's first rate alone, and 16, missed at its last: the choice lies between, and
        # each side is looked for as far as it is.
        f = fitted([session("game-sync-30", even(16)), session("datachannel-40", even(100)), session("backup", even(5))])
        choice = f.choose()
        self.assertGreater(choice.point[2], 1)
        self.assertEqual(f.bounds(choice)["min_per_s"], [(4, ["backup"], []), (20, [], ["game-sync-30"])])
        said = []
        fit.tell(f, said.append)
        self.assertIn("    min_per_s down to 4: false: backup", said)
        self.assertIn("    min_per_s up to 20: missed: game-sync-30", said)
        self.assertIn("    hold_s up: nothing within the grid holds it", said)

    def test_without_a_class(self):
        # The backup's 13 a second alone forbids the lower rates: without it they are chosen, and it is stated.
        sessions = [session("game-sync-30", even(16)), session("backup", even(13)), session("upload", even(3))]
        said = self.told(sessions)
        self.assertIn("  one family of steady senders: none to leave out", said)
        line = next(line for line in said if "without the class backup" in line)
        self.assertIn("it then has 1 false statements, 0 of 0 episodes missed", line)
        self.assertIn("'min_per_s': 9", line)
        # Without the one steady class there is nothing to choose by; the other quiet one changes nothing.
        self.assertFalse(any("class game-sync-30" in line or "class upload" in line for line in said), said)
        self.assertIn("without each of 1 others nothing moves", said[-1])

    def test_without_a_familys_steady_senders(self):
        # The second maker's sender goes at 11 a second and sets the least rate; every class that is not steady stays, whoever sent it.
        sessions = [session("game-sync-30", even(30)), session("sensor-12", even(11), "other"), session("backup", even(9)), session("backup", even(9), "other")]
        said = self.told(sessions)
        line = next(line for line in said if "without other's steady senders" in line)
        self.assertIn("it then has 0 false statements, 1 of 1 episodes missed", line)
        self.assertFalse(any("without own's" in line for line in said), said)

    def test_the_statistic_is_chosen_again_too(self):
        # Only the class with quiet seconds asks for the median.
        gaps = [(0, 0) if s % 10 == 5 else (50, 0) for s in range(60)]
        sessions = [session("game-sync-30", gaps), session("game-sync-60", even(60)), session("upload", swinging(68, 132))]
        fits = {statistic: fitted(sessions, statistic) for statistic in fit.GRIDS}
        self.assertEqual(fit.taken(fits)[0], MEDIAN)
        self.assertEqual(fit.taken(fits, lambda kind, family: kind != "game-sync-30")[0], DEVIATION)
        self.assertIn("'spread': 'deviation'", next(line for line in self.told(sessions) if "class game-sync-30" in line))


class Classes(unittest.TestCase):
    """The plans of classes.py played by arithmetic: that the set of classes gives the fit something to lose."""

    @classmethod
    def setUpClass(cls):
        cls.sessions = []
        for name in classes.CLASSES:
            for seed in (1, 2):
                trace, _, label = synthetic.make(name, seed, 300)
                cls.sessions.append(scoring.Session(label, trace))

    def test_every_constant_is_bounded_on_the_side_that_states_too_much(self):
        for statistic in fit.GRIDS:
            f = fitted(self.sessions, statistic)
            choice = f.choose()
            bounds = f.bounds(choice)
            for name, way in {"small_share_pm": 0, "min_per_s": 0, "spread_pm": 1}.items():
                self.assertTrue(bounds[name][way] and bounds[name][way][1], (statistic, name, bounds[name]))
            # Too high a share or rate misses something; what would miss for too tight a spread is a phone's unevenness, which
            # arithmetic does not have.
            for name in ("small_share_pm", "min_per_s"):
                self.assertTrue(bounds[name][1] and bounds[name][1][2], (statistic, name, bounds[name]))
            self.assertLess(choice.kept, len(f.points) / 10)

    def test_the_least_rate_lies_on_no_class(self):
        # Between the slowest steady class and the fastest that is too slow, and a packet lost here and there costs neither.
        fits = {statistic: fitted(self.sessions, statistic) for statistic in fit.GRIDS}
        chosen = {statistic: f.constants(f.choose().point) for statistic, f in fits.items()}
        self.assertEqual({c["min_per_s"] for c in chosen.values()}, {classes.MIN_PER_S})
        for s in self.sessions:
            if s.label["class"] == "sensor-12":
                ups = [p for p in s.trace.events if not p.down and p.payload]
                gone = {id(p) for p in ups[90::180]}  # one in fifteen seconds
                thinned = scoring.Session(s.label, Trace(s.trace.wall_start, 0, [p for p in s.trace.events if id(p) not in gone], 0, True))
                got = scoring.score(thinned, R1(**chosen[DEVIATION]), R0())
                self.assertEqual((got.statements, got.missed), (1, 0))

    def test_which_classes_no_constants_could_state(self):
        ever = {}
        for s in self.sessions:
            if not classes.CLASSES[s.label["class"]][0]:
                prepared = fit.prepare(s, 30, 300, counters.PAYLOAD)
                stated = any(any(fit.outcomes(prepared, statistic, 30, grid)[0]) for statistic, grid in fit.GRIDS.items())
                ever[s.label["class"]] = ever.get(s.label["class"], False) or stated
        self.assertEqual({name for name, stated in ever.items() if not stated}, set(classes.ARITHMETIC))
        self.assertLessEqual(set(classes.BORDER), {name for name, stated in ever.items() if stated})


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
            json.dump({**s.label, "split": split, "made": {"pool": split}, "files": [{"name": "t.bin", "sha256": hashlib.sha256(blob).hexdigest()}]}, f)
        return folder

    def whole_set(self, without=()):
        """A session of every class, quiet or as steady as can be, and Known's."""
        return [self.keep(session(name, even(1) if fit.counted(name) or name in fit.EXEMPT else even(50), number=9)) for name in classes.CLASSES if name not in without] + [
            self.keep(session(name, seconds)) for name, seconds in Known.BELOW + Known.ABOVE]

    def test_a_fit_written_and_read(self):
        folders = self.whole_set()
        path = os.path.join(self.folder, "fit.json")
        status, out, err = self.run_(fit, *folders, "--out", path, "--least", "1")
        self.assertEqual((status, err), (0, ""))
        self.assertIn("# sessions scored, and void: voice-20 1, ", out)
        with open(path, encoding="utf-8") as f:
            data = json.load(f)
        r1 = rules.from_json(R1, data["r1"])
        self.assertEqual((r1.small_share_pm, r1.spread, r1.spread_pm, r1.min_per_s, r1.counting), (850, DEVIATION, 200, 10, "payload"))
        self.assertEqual((len(data["fitted_on"]), data["void"], "registered_ms" in data), (len(folders), [], False))
        self.assertEqual((data["least"], data["sessions"]["upload"], data["sessions"]["mqtt"], len(data["sessions"])), (1, 2, 1, len(classes.CLASSES)))
        self.assertEqual(data["limits"]["least_made_pm"]["value"], 950)
        self.assertIn('"small_share_pm": 850', self.run_(shapes, "score", "--rules", path, folders[-1])[1])
        self.assertIn("KeyError", self.run_(shapes, "score", "--registration", path, folders[-1])[2])  # no date: no registration
        self.assertIn("FileExistsError", self.run_(fit, *folders, "--out", path, "--least", "1")[2])

    def test_what_is_pooled_is_said_and_refused(self):
        path = os.path.join(self.folder, "fit.json")
        folders = self.whole_set()
        for change, words in (({"condition": {"link": "uplink-500"}}, "more than one condition (--mixed takes them together): -; link=uplink-500"),
                              ({"by": {**BY, "tools": "t2"}}, "more than one engine, sender or set of tools"), ({"by": {**BY, "tools": "-"}}, "do not say which engine")):
            other = session("game-sync-30", even(50), "other")
            other.label.update(change)
            one = self.keep(other)
            status, out, err = self.run_(fit, *folders, one, "--out", path, "--least", "1", *(["--mixed"] if "do not" in words else []))
            self.assertEqual((status, os.path.exists(path)), (1, False))
            self.assertIn(words, err)
            if "condition" in change:
                # Without --out too it is told; with --mixed it is written, and says so.
                self.assertIn(f"# conditions: - {len(folders)}; link=uplink-500 1", self.run_(fit, *folders, one)[1])
                self.assertEqual(self.run_(fit, *folders, one, "--out", path, "--least", "1", "--mixed")[0], 0)
                with open(path, encoding="utf-8") as f:
                    self.assertEqual(json.load(f)["conditions"], ["-", "link=uplink-500"])
                os.remove(path)
            shutil.rmtree(one)

    def test_a_class_that_is_missing_or_void_stops_it(self):
        path = os.path.join(self.folder, "fit.json")
        for name in ("game-snapshot", "data-mixed"):  # a steady one, which nothing else would miss, and one that forbids
            folders = self.whole_set(without=(name,))
            status, _, err = self.run_(fit, *folders, "--out", path, "--least", "1")
            self.assertEqual(status, 1)
            self.assertIn(f"fewer than 1 sessions that can be scored: {name} 0:", err)
            # There, and void: as good as missing.
            void = session(name, even(1), number=9)
            void.trace.dropped = 1
            status, out, err = self.run_(fit, *folders, self.keep(void), "--out", path, "--least", "1")
            self.assertEqual(status, 1)
            self.assertIn(f"{name} 0 (1)", out)
            self.assertIn(f"scored: {name} 0:", err)
            for folder in os.listdir(self.folder):
                shutil.rmtree(os.path.join(self.folder, folder))
        # One session of a class that was to have two.
        self.assertIn("fewer than 2 sessions that can be scored: voice-20 1, ", self.run_(fit, *self.whole_set(), "--out", path, "--least", "2")[2])
        self.assertFalse(os.path.exists(path))

    def test_refused(self):
        path = os.path.join(self.folder, "fit.json")
        made, real = self.keep(session("game-sync-30", even(50)), "test"), self.keep(session("game-sync-30", even(50), "real"))
        held = self.keep(session("game-sync-30", even(50), "held"), "heldout")
        for args, words in (((made,), "training sessions alone"), ((made, "--out", path), "training sessions alone"), ((made, "--try", "--out", path), "fix no constant"),
                            ((real, "--try"), "--try takes made-up ones"), ((made, real), "one split at a time"), ((held,), "training sessions alone"),
                            ((real, real), "given twice"), ((real, "--out", path), "--out asks for --least N")):
            status, out, err = self.run_(fit, *args)
            self.assertEqual((status, out), (1, ""), args)
            self.assertIn(words, err)
        # Every steady stretch under a window; then one that is not.
        short = [self.keep(session(name, even(1) if fit.counted(name) else even(50, 0, 20), number=9)) for name in classes.CLASSES]
        self.assertIn("nothing to miss", self.run_(fit, *short, "--out", path, "--least", "1")[2])
        self.assertIn("no class rules out any point", self.run_(fit, *short, real, "--out", path, "--least", "1")[2])
        self.assertFalse(os.path.exists(path))
        self.assertTrue(self.run_(fit, "--try", made)[1].startswith("# Made-up sessions"))

    def test_no_point_writes_nothing(self):
        folders = [self.keep(session(name, even(50), number=9)) for name in classes.CLASSES]
        path = os.path.join(self.folder, "fit.json")
        status, out, _ = self.run_(fit, *folders, "--out", path, "--least", "1")
        self.assertEqual((status, os.path.exists(path)), (1, False))
        self.assertIn("no constant is fixed", out)

    def test_a_void_session_is_told_and_left_out(self):
        s = session("game-sync-30", even(50), "lossy")
        s.trace.dropped = 3
        out = self.run_(fit, self.keep(s), self.keep(session("game-sync-30", even(50))))[1]
        self.assertIn("# void: game-sync-30-lossy-0: 3 packets dropped", out)
        self.assertIn("0 of 1 episodes missed", out)
        self.assertNotIn("of 2 episodes", out)
        self.assertLess(out.index("payload alone"), out.index("every packet"))


if __name__ == "__main__":
    unittest.main()
