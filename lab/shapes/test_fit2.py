# SPDX-License-Identifier: Apache-2.0
"""The fit of R2's free constants (fit2.py) and the two rules beside each other (compare2.py): the grid against the rule itself, made-up traces
whose best point is known, what is taken over from R1's fit, and what is refused."""
import contextlib
import hashlib
import io
import json
import os
import random
import shutil
import tempfile
import unittest

import classes
import compare2
import fit
import fit2
import rules
import scoring
import sets
import synthetic
from rule2 import R2
from rules import R0, R1
from tracefile import Packet, Trace, encode

APP = 10001
WALL = 1_800_000_000_000
BY = {"engine": "e", "sender": "s", "tools": "t"}


def session(name, sends, seconds=60, family="own", number=0, split="training"):
    """A session whose app sends at `sends`: (ms, bytes) or (ms, bytes, flow). Steady throughout where its class is."""
    packets = [Packet(round(ms * 1000), WALL + int(ms), flow[0] if flow else 1, APP, False, size, size + 28) for ms, size, *flow in sorted(sends)]
    whole = [[0, seconds * 1000]]
    steady, audio = classes.CLASSES[name]
    label = {"format": 3, "by": BY, "beside": None, "session": f"{name}-{family}-{number}", "class": name, "split": split, "family": family, "condition": {}, "uid": APP, "made": {"pool": split},
             "plan": f"{name}-{family}-{number}", "from_ms": 0, "to_ms": seconds * 1000, "steady_ms": whole if steady else [], "audio_ms": whole if audio else [],
             "sends": {**dict.fromkeys(scoring.SENDS, 0), "received_pm": None}, "files": []}
    scoring.check_label(label)
    return scoring.Session(label, Trace(WALL, 0, packets, 0, split == "test"))


def even(step_ms, large_each=0, late=0.0, hole_ms=0, seconds=60):
    """A packet each `step_ms`: each `large_each`-th large, each fifth late by `late` of a step, and no packet in the first `hole_ms` of each 15 s."""
    out = []
    for i in range(int(seconds * 1000 / step_ms)):
        at = i * step_ms
        if at % 15_000 >= hole_ms:
            out.append((at + (late * step_ms if i % 5 == 4 else 0), 900 if large_each and i % large_each == 0 else 100))
    return out


def fitted(sessions):
    return fit2.Fit([fit2.prepare(s, R2()) for s in sessions], 30)


class Grid(unittest.TestCase):
    def test_every_point_is_the_rule_itself(self):
        # The grid's short way against the scorer's, on made-up sessions of the classes and on ones made at random, with two flows at times.
        r = random.Random(6)
        sessions = []
        for name in ("voice-20-dtx", "voice-60", "acks-quic", "stream-paused", "game-play"):
            trace, _, label = synthetic.make(name, 2, 70)
            sessions.append(scoring.Session(label, trace))
        for k in range(8):
            sends = []
            for flow in range(r.choice((1, 2))):
                step, blur, begin, end = r.choice((8, 20, 50, 100, 125)), r.choice((0.02, 0.1, 0.3)), r.choice((0, 0, 20_000)), r.choice((45_000, 70_000))
                at = begin
                while at < end:
                    sends.append((max(0, at + r.uniform(0, blur) * step), r.choice((100, 100, 100, 100, 900)), flow))
                    at += step * (r.choice((1, 1, 40)) if r.random() < 0.02 else 1)
            sessions.append(session(r.choice(("game-sync-30", "upload")), [s for s in sends if s[0] < 70_000], 70, number=k))
        begun = session("game-sync-30", even(20, seconds=70), 70, number=99)
        begun.label.update(from_ms=35_000, steady_ms=[[35_000, 70_000]])
        points, stated = fit.points(fit2.GRID), 0
        for s in [*sessions, begun]:
            some = r.sample(points, 20)
            false, missed, episodes = fit2.outcomes(fit2.prepare(s, R2()), 30, some)
            for i, point in enumerate(some):
                rule = R2(**{name: v[at] for (name, v, _), at in zip(fit2.GRID, point)})
                scored = scoring.score(s, rule, R0())
                stated += scored.statements
                self.assertEqual((false[i], missed[i], episodes), (scored.false, scored.missed, scored.episodes), (s.label["session"], rule))
        self.assertGreater(stated, 20)

    def test_windows_that_no_point_passes_part_the_ones_beside_them(self):
        # The same 40 s twice, a minute apart: the last window that a point passes before the silence and the first after it are alike.
        s = session("game-sync-30", [(ms + at, size) for at in (0, 100_000) for ms, size in even(20, seconds=40)], 140)
        kept = fit2.prepare(s, R2()).cells
        self.assertTrue(any(a[2] == b[2] and b[0] > a[1] + 60 for a, b in zip(kept, kept[1:])), kept)
        self.assertLess(sum(last - first + 1 for first, last, _ in kept), 60)

    def test_what_r1_has_too_is_tried_at_the_same_values(self):
        for name in ("small_share_pm", "min_per_s", "hold_s"):
            ours, = (axis for axis in fit2.GRID if axis[0] == name)
            for grid in fit.GRIDS.values():
                self.assertEqual([axis for axis in grid if axis[0] == name], [ours])
        self.assertEqual({name for name, source in R2.SOURCE.items() if source == "training"}, {name for name, _, _ in fit2.GRID})
        self.assertEqual({name for name, source in R2.SOURCE.items() if source == "r1"}, set(fit2.SHARED))
        for _, values, _ in fit2.GRID:
            self.assertEqual(list(values), sorted(values))


class Known(unittest.TestCase):
    """Sessions that leave one value of each constant but the hold possible."""

    # Step of 1/9 s must not be stated, 1/11 must. One in 6 large must not, one in 7 must. One in five late by 0.27 of a step must not, by 0.22 must.
    # 1.2 s of each 15 s without a packet (80 and more in 1,000) must not, 0.8 s (53, and the edges) must.
    BELOW = [("sensor-8", even(1000 / 9)), ("data-mixed", even(20, 6)), ("game-play", even(20, late=0.27)), ("stream-paused", even(20, hole_ms=1200))]
    ABOVE = [("sensor-12", even(1000 / 11)), ("game-snapshot", even(20, 7)), ("game-sync-60", even(20, late=0.22)), ("game-sync-30", even(20, hole_ms=800))]

    def sessions(self, *more):
        return [session(name, sends) for name, sends in self.BELOW + self.ABOVE] + list(more)

    def test_the_one_point_there_is(self):
        f = fitted(self.sessions())
        choice = f.choose()
        self.assertEqual(f.constants(choice.point), {"small_share_pm": 850, "near_pm": 250, "off_pm": 70, "min_per_s": 10, "hold_s": 0})
        self.assertEqual((choice.missed, choice.episodes, choice.kept), (0, 4, 6))
        rule = R2(**f.constants(choice.point))
        for s in self.sessions():
            scored = scoring.score(s, rule, R0())
            self.assertEqual((scored.false, scored.missed), (0, 0), s.label["session"])

    def test_what_bounds_each_constant(self):
        f = fitted(self.sessions())
        self.assertEqual(f.bounds(f.choose()), {
            "small_share_pm": [(800, ["data-mixed"], []), (900, [], ["game-snapshot"])], "near_pm": [(200, [], ["game-sync-60"]), (300, ["game-play"], [])],
            "off_pm": [(50, [], ["game-sync-30"]), (100, ["stream-paused"], [])], "min_per_s": [(9, ["sensor-8"], []), (12, [], ["sensor-12"])], "hold_s": [None, None]})

    def test_told_without_each(self):
        f, said = fitted(self.sessions(session("sensor-12", even(1000 / 11), family="other"))), []
        fit2.tell_without(f, f.choose(), said.append)
        line = next(line for line in said if "the class stream-paused" in line)
        self.assertIn("'off_pm'", line)
        self.assertIn("1 false statements", line)
        self.assertTrue(any("without own's steady senders" in line for line in said), said)
        # The other family's sender is one of two alike: without it nothing moves.
        self.assertFalse(any("without other's" in line for line in said), said)

    def test_quic_acknowledgements_rule_nothing_out(self):
        steady, quic = session("game-sync-30", even(20)), session("acks-quic", even(20))
        self.assertEqual(fitted([steady, quic]).choose().missed, 0)
        self.assertIsNone(fitted([steady, session("acks-tcp", even(20))]).choose())


class Classes(unittest.TestCase):
    """The plans of classes.py played by arithmetic."""

    @classmethod
    def setUpClass(cls):
        cls.scores = {}
        points = fit.points(fit2.GRID)
        cls.sessions = [scoring.Session(label, trace) for name in classes.CLASSES for trace, _, label in (synthetic.make(name, 1, 300),)]
        cls.prepared = [fit2.prepare(s, R2()) for s in cls.sessions]
        cls.fit = fit2.Fit(cls.prepared, 30)
        cls.points = points

    def test_every_class_that_should_be_is_stated_and_no_other(self):
        choice = self.fit.choose()
        self.assertEqual(choice.missed, 0)
        self.assertGreater(choice.episodes, 12)
        self.assertEqual(self.fit.stated(choice.point, lambda kind: not classes.CLASSES[kind][0]), {"acks-quic": 1})
        bounds = self.fit.bounds(choice)
        self.assertEqual([bounds["small_share_pm"][0][1], bounds["min_per_s"][0][1], bounds["off_pm"][1][1]], [["data-mixed"], ["sensor-8"], ["stream-paused"]])

    def test_a_zero_that_is_arithmetic_for_r1_is_for_r2_too(self):
        # The table's mark on these classes (scoring.cells) is about the constants of a grid: it must be true of this one.
        for p in self.prepared:
            if p.kind in classes.ARITHMETIC:
                self.assertFalse(any(fit2.outcomes(p, 30, self.points)[0]), p.kind)


class CommandLines(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = folder.name
        self.r1, self.both = os.path.join(self.folder, "r1.json"), os.path.join(self.folder, "both.json")

    def run_(self, tool, *args):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            status = tool.main(list(args))
        return status, out.getvalue(), err.getvalue()

    def keep(self, s, at=None):
        folder = os.path.join(at or self.folder, s.label["session"])
        os.makedirs(folder)
        blob = encode(s.trace)
        with open(os.path.join(folder, "t.bin"), "wb") as f:
            f.write(blob)
        with open(os.path.join(folder, "session.json"), "w", encoding="utf-8") as f:
            json.dump({**s.label, "files": [{"name": "t.bin", "sha256": hashlib.sha256(blob).hexdigest()}]}, f)
        return folder

    def training(self, without=()):
        """Folders of a set that both fits take: a session of every class, quiet or as steady as can be, and the sessions of Known, without the one of
        uneven gaps, which to R1 is as even as any and leaves it no point."""
        plain = [self.keep(session(name, even(1000 if fit.counted(name) or name in fit.EXEMPT else 20), number=9)) for name in classes.CLASSES if name not in without]
        return plain + [self.keep(session(name, sends)) for name, sends in Known.BELOW + Known.ABOVE if name != "game-play"]

    def test_from_r1s_fit_to_a_registration(self):
        lossy = session("telemetry", even(1000), family="lossy")
        lossy.trace.dropped = 2
        folders = [*self.training(), self.keep(lossy)]
        self.assertEqual(self.run_(fit, *folders, "--out", self.r1, "--least", "1")[0], 0)
        status, out, err = self.run_(fit2, *folders, "--beside", self.r1, "--out", self.both, "--jobs", "2")
        self.assertEqual((status, err), (0, ""))
        self.assertIn("# void: telemetry-lossy-0", out)
        with open(self.r1, encoding="utf-8") as f, open(self.both, encoding="utf-8") as g:
            before, after = json.load(f), json.load(g)
        r2 = rules.from_json(R2, after.pop("r2"))
        self.assertEqual(after, before)
        self.assertEqual((r2.small_share_pm, r2.near_pm, r2.off_pm, r2.min_per_s), (850, 300, 70, 10))
        # Nothing is written over, no R2 beside another one, and none from other sessions than R1's.
        self.assertIn("FileExistsError", self.run_(fit2, *folders, "--beside", self.r1, "--out", self.both)[2])
        self.assertIn("has an R2 already", self.run_(fit2, *folders, "--beside", self.both, "--out", self.both + "2")[2])
        more = self.keep(session("game-sync-30", even(20), family="new"))
        for other in ([*folders, more], [*folders[:-2], folders[-1]]):
            self.assertIn("not the sessions R1 was fitted on", self.run_(fit2, *other, "--beside", self.r1, "--out", self.both + "2")[2])
        self.assertIn("other sessions are void", self.run_(fit2, *folders[:-1], "--beside", self.r1, "--out", self.both + "2")[2])
        self.assertFalse(os.path.exists(self.both + "2"))
        # With its date it is a registration of both rules, and the only way to a held-out session.
        with open(self.both, encoding="utf-8") as f:
            data = json.load(f)
        held, of, path = self.held_out(data, scoring.FIRST_MS + 1)
        self.assertIn("only by registered rules", self.run_(compare2, held)[2])
        self.assertIn("only by registered rules", self.run_(compare2, held, "--rules", self.both)[2])
        self.assertIn("not the sessions that were registered", self.run_(compare2, held, "--registration", path)[2])
        status, out, err = self.run_(compare2, "--set", of, "--registration", path)
        self.assertEqual((status, err), (0, ""))
        self.assertIn("# Held-out sessions, by rules registered before them.", out)
        self.assertIn('"near_pm": 300, "off_pm": 70', out)
        self.assertIn("KeyError: 'r2'", self.run_(compare2, "--set", of, "--registration", self.registered({k: v for k, v in data.items() if k != "r2"}, scoring.FIRST_MS + 1))[2])
        self.assertIn("recorded before the registration", self.run_(compare2, "--set", of, "--registration", self.registered(data, scoring.FIRST_MS + 3000))[2])
        # Not before the last of them is in.
        with open(os.path.join(os.path.dirname(held), scoring.LEDGER), "w", encoding="utf-8") as f:
            f.write(f"{os.path.basename(held)}\tgame-sync-30\theldout\tnot played: time is up\n")
        status, out, err = self.run_(compare2, held, "--set", of, "--registration", self.registered(data, scoring.FIRST_MS + 1))
        self.assertEqual((status, out), (1, ""))
        self.assertIn("missing: game-sync-30 1", err)

    def registered(self, data, at):
        """The file of a registration of `data`, the held-out set's one session, made at `at`."""
        path = os.path.join(self.folder, "registration.json")
        with open(path, "w", encoding="utf-8") as f:
            json.dump({**data, "registered_ms": at, "sizes": [["game-sync-30", {"android": "34", "screen": "on", "via": "direct"}, 1]]}, f)
        return path

    def held_out(self, data, at):
        """(the folder of a held-out session, its set, which has no other, the file of a registration before it)."""
        rows = sets.make([{"classes": ["game-sync-30"], "sessions": 1, "seconds": 60, "conditions": [{}]}], 1, 1)
        of = os.path.join(self.folder, "set")
        sets.write(of, "heldout", rows, {"sessions": 1})
        s = session("game-sync-30", even(20), split="heldout")
        s.label["session"], s.trace.wall_start = rows[0].session, scoring.FIRST_MS + 2000
        held = self.keep(s, os.path.join(of, "runs", "api34-20270101T000000Z-5580", "sessions"))
        scoring.write_ledger(held, rows[0].session, "game-sync-30", "heldout", "whole")
        path = self.registered(data, at)
        with open(path, encoding="utf-8") as f:
            self.assertEqual(json.load(f)["sizes"], sets.registered(rows))
        return held, of, path

    def test_a_class_too_few_and_what_is_pooled(self):
        # R1's fit took what fit.py refuses now, and wrote it: R2's asks for the same by itself.
        folders = self.training()
        self.assertEqual(self.run_(fit, *folders, "--out", self.r1, "--least", "1")[0], 0)
        with open(self.r1, encoding="utf-8") as f:
            data = json.load(f)
        r1, both = os.path.join(self.folder, "changed.json"), ("--out", self.both)

        def beside(used, **change):
            on = [[label["session"], [x["sha256"] for x in label["files"]]] for label in map(scoring.load_label, used)]
            with open(r1, "w", encoding="utf-8") as f:
                json.dump({**data, "fitted_on": on, **change}, f)
            return "--beside", r1

        for more, words in (({"least": 2}, "fewer than 2 sessions that can be scored: voice-20 1, "), ({"least": 0}, "asks for --least N")):
            self.assertIn(words, self.run_(fit2, *folders, *beside(folders, **more), *both)[2])
        lacking = [folder for folder in folders if "data-mixed" not in folder]
        self.assertIn("fewer than 1 sessions that can be scored: data-mixed 0:", self.run_(fit2, *lacking, *beside(lacking), *both)[2])
        void = session("data-mixed", even(1000), family="void")
        void.trace.dropped = 1
        with_void = [*lacking, self.keep(void)]
        status, out, err = self.run_(fit2, *with_void, *beside(lacking, void=["data-mixed-void-0"]), *both)
        self.assertEqual((status, "data-mixed 0 (1)" in out), (1, True))
        self.assertIn("scored: data-mixed 0:", err)
        for change, words in (({"condition": {"link": "uplink-500"}}, "more than one condition (--mixed takes them together): -; link=uplink-500"),
                              ({"by": {**BY, "tools": "t2"}}, "more than one engine, sender or set of tools"), ({"by": {**BY, "tools": "-"}}, "do not say which engine")):
            other = session("game-sync-30", even(20), family="other")
            other.label.update(change)
            one = self.keep(other)
            used, known = [*folders, one], "do not" in words
            self.assertIn(words, self.run_(fit2, *used, *beside(used), *both, *["--mixed"] * known)[2])
            self.assertFalse(os.path.exists(self.both))
            if not known:
                self.assertEqual(self.run_(fit2, *used, *beside(used), *both, "--mixed")[0], 0)
                os.remove(self.both)
            if "by" in change:
                self.assertIn("more than one engine", self.run_(compare2, folders[0], one)[2])
                self.assertIn("# made by: engine e, sender s, tools t2" if not known else "# made by: engine e, sender s, tools -", self.run_(compare2, folders[0], one, "--mixed")[1])
            shutil.rmtree(one)

    def test_r1s_window_small_size_and_reading_are_taken_over(self):
        folders = self.training()
        self.assertEqual(self.run_(fit, *folders, "--out", self.r1, "--least", "1", "--window", "20", "--small", "250")[0], 0)
        self.assertEqual(self.run_(fit2, *folders, "--beside", self.r1, "--out", self.both)[0], 0)
        with open(self.both, encoding="utf-8") as f:
            data = json.load(f)
        self.assertEqual([data["r2"][k]["value"] for k in ("window_s", "small_max", "counting")], [20, 250, "payload"])
        data["r2"]["window_s"]["value"] = 30
        other = os.path.join(self.folder, "other.json")
        with open(other, "w", encoding="utf-8") as f:
            json.dump(data, f)
        self.assertIn("the rules differ in window_s", self.run_(compare2, folders[-1], "--rules", other)[2])

    def test_refused(self):
        steady = lambda family, split: self.keep(session("game-sync-30", even(20), family=family, split=split))
        made, real, held, trial = steady("made", "test"), steady("real", "training"), steady("held", "heldout"), steady("trial", "trial")
        ways = ["--beside", self.r1, "--out", self.both]
        with open(self.r1, "w", encoding="utf-8") as f:
            json.dump({"least": 1, "r1": rules.as_json(R1()), "limits": rules.as_json(scoring.Limits()), "fitted_on": [], "void": []}, f)
        for args, words in (((made,), "training sessions alone"), ((made, "--try", *ways), "fix no constant"), ((real, "--try"), "--try takes made-up ones"),
                            ((trial,), "training sessions alone"), ((trial, "--try"), "--try takes made-up ones"), ((held,), "training sessions alone"), ((held, "--try"), "--try takes made-up ones"),
                            ((held, real), "training sessions alone"), ((made, real), "one split at a time"), ((real, real), "given twice"),
                            ((real, "--out", self.both), "go together"), ((real, "--beside", self.r1), "go together"), ((real, *ways), "not the sessions R1 was fitted on")):
            status, out, err = self.run_(fit2, *args)
            self.assertEqual((status, out), (1, ""), args)
            self.assertIn(words, err)
        self.assertTrue(self.run_(fit2, "--try", made)[1].startswith("# Made-up sessions"))
        self.assertFalse(os.path.exists(self.both))

    def test_no_class_that_rules_a_point_out(self):
        # Every steady stretch under a window; then one that is not.
        folders = [self.keep(session(name, even(1000) if fit.counted(name) else even(20, seconds=20), 60 if fit.counted(name) else 20, number=9)) for name in classes.CLASSES]
        r1 = {"r1": rules.as_json(R1()), "r0": rules.as_json(R0()), "limits": rules.as_json(scoring.Limits()), "void": [], "least": 1}
        for more, words in ((None, "nothing to miss"), (self.keep(session("game-sync-30", even(20))), "no class rules out any point")):
            used = folders + [more] * bool(more)
            fitted_on = [[label["session"], [f["sha256"] for f in label["files"]]] for label in map(scoring.load_label, used)]
            with open(self.r1, "w", encoding="utf-8") as f:
                json.dump({**r1, "fitted_on": fitted_on}, f)
            self.assertIn(words, self.run_(fit2, *used, "--beside", self.r1, "--out", self.both)[2])
        self.assertFalse(os.path.exists(self.both))

    def test_beside_each_other(self):
        # Four kinds of session for the placeholders: 50 a second at random moments (R1 alone states it), even (both), a rhythm with bursts between that
        # R1's seconds feel (R2 alone), and one nobody states.
        r = random.Random(8)
        random_moments = [(1000 * s + r.uniform(0, 1000), 100) for s in range(60) for _ in range(50)]
        bursts = even(50) + [(5000 * k + 2010 + i, 100) for k in range(12) for i in range(30)]
        folders = [self.keep(session(name, sends, number=i)) for name in ("upload", "game-sync-30") for i, sends in enumerate((random_moments, even(20), bursts, even(1000)))]
        status, out, err = self.run_(compare2, *folders)
        self.assertEqual((status, err), (0, ""))
        first, second = out.split("\n\n")
        lines = [dict(zip(second.split("\n")[0].split("\t"), line.split("\t"))) for line in second.split("\n")[1:] if line.startswith("training\t")]
        got = {line["class"]: line for line in lines}
        self.assertEqual([got["game-sync-30"][k] for k in ("sessions", "episodes", "missed_r1_alone", "missed_r2_alone", "missed_both")], ["4", "4", "1", "1", "1"])
        self.assertEqual([got["upload"][k] for k in ("episodes", "false_sessions_r1_alone", "false_sessions_r2_alone", "false_sessions_both")], ["0", "1", "1", "1"])
        self.assertEqual([got["upload"][k] for k in ("r2_step_ms_least", "r2_step_ms_most")], ["20.0", "50.0"])
        # The table above has the scorer's own rows, one a rule.
        rows = [line.split("\t") for line in first.split("\n") if line.startswith("training\t")]
        self.assertEqual([(row[1], row[2]) for row in rows], [("r1", "game-sync-30"), ("r2", "game-sync-30"), ("r1", "upload"), ("r2", "upload")])
        for row, rule in zip(rows, (R1(), R2(), R1(), R2())):
            here = [scoring.load(folder) for folder in folders if os.path.basename(folder).startswith(row[2])]
            cells = scoring.cells(scoring.table(here, rule, R0())[0][0])
            self.assertEqual(row[2:], [c for name, c in zip(scoring.COLUMNS, cells) if not name.startswith("r0_")])


if __name__ == "__main__":
    unittest.main()
