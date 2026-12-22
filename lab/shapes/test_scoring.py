# SPDX-License-Identifier: Apache-2.0
"""The scorer (scoring.py) on sessions worked out by hand, and the command line (shapes.py) end to end on made-up ones."""
import contextlib
import dataclasses
import hashlib
import io
import json
import os
import tempfile
import unittest

import applog
import classes
import intervals
import plans
import scoring
import shapes
import synthetic
from rules import R0, R1
from scoring import Scored, SessionError
from tracefile import FRESH_ENGINE, Marker, Packet, Trace, encode

APP = 10001
WALL = 1_000_000_000_000
RULE = R1(window_s=4, spread_pm=100, min_per_s=10)


def packets(spans, down=False, uid=APP, size=100, start=WALL):
    """20 packets in each second of each of `spans`, (from, to) in seconds."""
    return [Packet(ms * 1000, start + ms, 1, uid, down, size, size + 28)
            for a, b in spans for s in range(a, b) for ms in range(s * 1000 + 25, s * 1000 + 1000, 50)]


def session(name, events, steady=(), audio=(), to=40, split="training", start=WALL, dropped=0, **more):
    label = {"format": 1, "session": "s", "class": name, "split": split, "family": "own", "condition": {}, "uid": APP, "from_ms": 0,
             "to_ms": to * 1000, "steady_ms": [[a * 1000, b * 1000] for a, b in steady], "audio_ms": [[a * 1000, b * 1000] for a, b in audio],
             "sends": dict.fromkeys(scoring.SENDS, 0), "files": [], **more}
    scoring.check_label(label)
    return scoring.Session(label, Trace(start, 0, sorted(events, key=lambda e: e.us), dropped))


def score(s, rule=RULE):
    return scoring.score(s, rule, R0())


class OneSession(unittest.TestCase):
    def test_right_statements(self):
        # Steady 0 to 10, 20 to 23 (under a window) and 25 to 40; the app sent from 0 to 10, 20 to 23 and 30 to 40.
        # Stated at 4, ended by the check at 11; and at 34, held to the end. Outside: 10 to 20 and 23 to 25, 12 s, of which
        # second 10 still showed. Shown in the two episodes: 4 to 9 and 34 to 39.
        s = session("voice-20-dtx", packets([(0, 10), (20, 23), (30, 40)]), [(0, 10), (20, 23), (25, 40)], [(0, 40)])
        self.assertEqual(score(s), Scored(12, 1, 2, 0, 2, 0, 4.0, 25, 12, 8, 0))

    def test_a_false_statement(self):
        s = session("telemetry", packets([(5, 15)]))
        self.assertEqual(score(s), Scored(outside=40, outside_shown=7, statements=1, false=1, windows=8))

    def test_right_from_half_the_window(self):
        # The window that raises it is 10 to 14.
        for steady_to, false in ((12, 0), (11, 1)):
            s = session("game-sync", packets([(10, 20)]), [(0, steady_to)])
            self.assertEqual((score(s).statements, score(s).false), (1, false))

        # Of five seconds, two are under half and three over: for a statement, and for an episode it spans.
        rule = R1(window_s=5, spread_pm=100, min_per_s=10)
        for steady_to, false, missed in ((12, 1, 1), (13, 0, 0)):
            s = session("game-sync", packets([(10, 20)]), [(0, steady_to)])
            self.assertEqual((score(s, rule).false, score(s, rule).missed), (false, missed))

    def test_stated_as_the_session_ends(self):
        for to, statements in ((8, 0), (9, 1)):
            self.assertEqual(score(session("telemetry", packets([(5, 12)]), to=to)).statements, statements)

    def test_a_session_that_begins_within_its_trace(self):
        # What was stated before it began is not its own; the two-way windows begin with it.
        events = packets([(0, 20), (22, 27)]) + packets([(22, 27)], down=True)
        s = session("telemetry", events, from_ms=22_000)
        self.assertEqual(score(s), Scored(outside=18, outside_shown=2, statements=1, false=1, windows=3, held=1))

    def test_a_session_that_begins_within_a_second(self):
        # It sends from 0.2 s on, so second 0 holds 16 packets, near enough to 20 for a spread of a tenth: the window that raises
        # the statement begins in it, before the session's first whole second, and the statement is the session's still.
        s = session("game-sync", [p for p in packets([(0, 30)]) if p.us >= 200_000], [(0, 30)], from_ms=0)
        s.label.update(from_ms=200, to_ms=30_000, steady_ms=[[200, 30_000]])
        got = score(s)
        self.assertEqual((got.statements, got.false, got.missed, got.first), (1, 0, 0, 3.8))
        # One raised as the session's first whole second begins was raised by what came before it.
        for stated_at, statements in ((4, 0), (3, 1)):
            s = session("telemetry", packets([(0, 20)]))
            s.label.update(from_ms=stated_at * 1000)
            self.assertEqual(score(s).statements, statements)

    def test_missed(self):
        # The first episode is quiet; the statement of the second does not count for it, nor give a first time.
        s = session("voice-20-dtx", packets([(20, 40)]), [(0, 10), (20, 40)], [(0, 40)])
        got = score(s)
        self.assertEqual((got.episodes, got.missed, got.first), (2, 1, None))
        # A statement that spans 2 s of an episode, half a window, finds it; one that spans 1 s does not.
        for a, missed in ((8, 0), (9, 1)):
            s = session("game-sync", packets([(a, 30)]), [(0, 10)])
            self.assertEqual(score(s).missed, missed)

    def test_an_episode_of_one_window(self):
        for length, episodes in ((3, 0), (4, 1)):
            self.assertEqual(score(session("game-sync", [], [(0, length)])).episodes, episodes)

    def test_times_within_a_second(self):
        # Steady from 0.5 s: its whole seconds are 1 to 9, and the first time is from 0.5 s.
        s = session("game-sync", packets([(1, 10)]), [(0, 1)])
        s.label["steady_ms"] = [[500, 10_400]]
        got = score(s)
        self.assertEqual((got.episode_seconds, got.outside, got.first), (9, 31, 4.5))
        # The trace began 0.3 s into a second of the wall clock: 0.5 s in is 0.8 s, still before second 1.
        moved = session("game-sync", packets([(1, 10)], start=WALL + 300), [(0, 1)], start=WALL + 300)
        moved.label["steady_ms"] = [[500, 10_400]]
        self.assertEqual(score(moved).episode_seconds, 9)

    def test_another_app_is_not_scored(self):
        self.assertEqual(score(session("telemetry", packets([(0, 20)], uid=APP + 1))).statements, 0)

    def test_a_hold_shows_on(self):
        rule = R1(window_s=4, spread_pm=100, min_per_s=10, hold_s=2)
        self.assertEqual(score(session("telemetry", packets([(5, 15)])), rule).outside_shown, 9)

    def test_two_way(self):
        s = session("voice-20", packets([(0, 40)]) + packets([(0, 21)], down=True), [(0, 40)], [(0, 40)])
        self.assertEqual((score(s).windows, score(s).held), (8, 5))  # 20 packets and 2,000 bytes in second 20: the fifth


class Table(unittest.TestCase):
    def row(self, *sessions, rule=RULE):
        rows, voids = scoring.table(sessions, rule, R0())
        self.assertEqual(voids, [])
        return [dict(zip(scoring.COLUMNS, scoring.cells(r))) for r in rows]

    def test_a_row_of_false_statements(self):
        # Three sessions of 40 minutes, two hours in all, and 6 false statements: 2.20 to 13.06 (Hanley) in two hours.
        spans = [(100 * i, 100 * i + 10) for i in range(6)]
        r, = self.row(*(session("telemetry", packets(spans[:n]), to=2400) for n in (1, 2, 3)))
        self.assertEqual((r["sessions"], r["statements"], r["outside_hours"], r["false"], r["false_per_hour"]), ("3", "6", "2.00", "6", "3.000"))
        self.assertEqual((r["poisson_low"][:4], r["poisson_high"][:4]), ("1.10", "6.53"))
        _, _, low, high = intervals.negative_binomial([1, 2, 3], [2 / 3] * 3)
        self.assertEqual((r["nb_low"], r["nb_high"]), (f"{low:.3f}", f"{high:.3f}"))
        self.assertEqual((r["episodes"], r["miss_share"], r["first_median_s"], r["steady"], r["audio"]), ("0", "-", "-", "no", "no"))
        self.assertEqual(r["outside_shown_share"], f"{6 * 7 / 7200:.3f}")
        self.assertEqual((r["sessions_stated"], r["stated_low"]), ("3", "0.439"))  # 3 of 3: 3 / (3 + 3.8415)

    def test_none_false_has_the_poisson_bound_alone(self):
        r, = self.row(session("mqtt", [], to=7200), session("mqtt", [], to=3600))
        self.assertEqual((r["false_per_hour"], r["poisson_low"], r["poisson_high"], r["nb_low"], r["nb_high"]), ("0.000", "0.000", "1.230", "-", "-"))

    def test_misses_are_clustered_by_session(self):
        # Two sessions of 10 and 30 episodes, 3 and 9 missed: the gaps lab's own example, 0.020 to 0.901.
        def one(episodes, missed):
            at = [(20 * i, 20 * i + 10) for i in range(episodes)]
            return session("voice-20-dtx", packets(at[missed:]), at, [(0, 600)], to=600)

        r, = self.row(one(10, 3), one(30, 9))
        self.assertEqual([r[k] for k in ("episodes", "missed", "miss_share", "miss_low", "miss_high")], ["40", "12", "0.300", "0.020", "0.901"])

    def test_one_session_has_no_interval_over_sessions(self):
        r, = self.row(session("game-sync", packets([(0, 40)]), [(0, 40)]))
        self.assertEqual([r[k] for k in ("miss_share", "miss_low", "outside_hours", "false_per_hour", "nb_high", "outside_shown_share")], ["0.000", "-", "0.00", "-", "-", "-"])
        self.assertEqual((r["first_median_s"], r["shown_share"]), ("4.0", "0.900"))

    def test_the_two_way_rule_beside(self):
        s = lambda n: session("voice-message", packets([(0, 40)]) + packets([(0, n)], down=True), audio=[(0, 40)])
        r, = self.row(s(20), s(10))
        low, high = intervals.cluster_wilson([4, 2], [8, 8])
        self.assertEqual([r[k] for k in ("r0_windows", "r0_held", "r0_share", "r0_low", "r0_high")], ["16", "6", "0.375", f"{low:.3f}", f"{high:.3f}"])

    def test_the_shares_of_sends(self):
        r, = self.row(session("mqtt", [], sends=dict(made=60, late=30, failed=10, uncounted=5)), session("mqtt", [], sends=dict(made=100, late=0, failed=0, uncounted=1)))
        self.assertEqual((r["late_share"], r["failed_share"], r["uncounted_share"]), ("0.1500", "0.0500", "0.0300"))
        self.assertEqual(self.row(session("mqtt", []))[0]["late_share"], "-")

    def test_the_first_times(self):
        late = lambda a: session("game-sync", packets([(a, 40)]), [(0, 40)])
        r, = self.row(late(0), late(1), late(4), late(9))
        self.assertEqual((r["first_median_s"], r["first_max_s"]), ("6.5", "13.0"))
        r, = self.row(late(0), late(1), late(9))
        self.assertEqual(r["first_median_s"], "5.0")

    def test_never_pooled(self):
        a = session("telemetry", [], condition={"screen": "on", "network": "wifi"})
        b = session("telemetry", [], condition={"screen": "off", "network": "wifi"})
        c = session("telemetry", [], condition={"screen": "off", "network": "wifi"}, family="other")
        d = session("voice-message", [], audio=[(0, 1)])
        rows = self.row(a, b, c, d)
        self.assertEqual({(r["r0_windows"], r["r0_held"], r["r0_share"]) for r in rows}, {("8", "0", "0.000")})
        self.assertEqual([(r["class"], r["condition"], r["family"], r["sessions"]) for r in rows], [
            ("voice-message", "-", "own", "1"), ("telemetry", "network=wifi,screen=off", "other", "1"),
            ("telemetry", "network=wifi,screen=off", "own", "1"), ("telemetry", "network=wifi,screen=on", "own", "1")])

    def test_a_void_session_is_listed_and_not_scored(self):
        moved = packets([(0, 1)]) + [Packet(2_000_000, WALL + 2_600, 1, APP, False, 1, 29)]
        sessions = [session("mqtt", [], dropped=2), session("mqtt", moved), session("mqtt", [Marker(0, WALL, FRESH_ENGINE)])]
        rows, voids = scoring.table(sessions, RULE, R0())
        self.assertEqual((rows, [why.split()[0] for _, why in voids]), ([], ["2", "the", "the"]))


class Labels(unittest.TestCase):
    def test_a_label_its_class_contradicts(self):
        for bad in (
            lambda: session("telemetry", [], [(0, 10)]),
            lambda: session("telemetry", [], [], [(0, 10)]),
            lambda: session("voice-20", [], [(0, 40)]),
            lambda: session("voice-20", [], [], [(0, 40)]),
            lambda: session("game-sync", [], [(0, 41)]),
            lambda: session("game-sync", [], [(10, 20), (15, 30)]),
            lambda: session("game-sync", [], [(10, 10)]),
            lambda: session("walkie", []),
            lambda: session("mqtt", [], split="both"),
            lambda: session("mqtt", [], to=0),
            lambda: session("mqtt", [], extra=1),
            lambda: session("mqtt", [], sends={"made": 1}),
            lambda: session("mqtt", [], sends=dict(made=1, late=0, failed=0, uncounted=-1)),
        ):
            with self.assertRaises(SessionError):
                bad()
        session("voice-20-dtx", [], [], [(0, 40)])  # silence throughout

    def test_every_class_has_a_generator_and_a_label(self):
        for name in classes.CLASSES:
            trace, plan, label = synthetic.make(name, 5, 60)
            self.assertTrue(trace.synthetic and trace.events, name)
            self.assertEqual((label["class"], label["split"], label["condition"]), (name, "test", plan.detail))
            scoring.check_label(label)

    def test_which_sessions_may_be_read(self):
        s = lambda split: session("mqtt", [], split=split)
        may = lambda splits, registered: scoring.may_score([s(split).label for split in splits], registered)
        self.assertEqual(may(["training", "training"], None), "training")
        self.assertEqual(may(["external"], WALL), "external")
        self.assertEqual(may(["heldout"], WALL), "heldout")
        for splits in ([], ["training", "test"], ["heldout"], ["external"]):
            with self.assertRaises(SessionError):
                may(splits, None)
        self.assertEqual(scoring.recorded_after(s("heldout"), WALL - 1).label["split"], "heldout")
        self.assertEqual(scoring.recorded_after(s("external"), WALL).label["split"], "external")  # others recorded it, years before
        with self.assertRaises(SessionError):
            scoring.recorded_after(s("heldout"), WALL)


class CommandLine(unittest.TestCase):
    def run_(self, *args):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            status = shapes.main(list(args))
        return status, out.getvalue(), err.getvalue()

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = folder.name

    def test_from_traces_to_a_table(self):
        made = os.path.join(self.folder, "made")
        self.assertEqual(self.run_("synthetic", made, "--sessions", "2", "--seconds", "60")[0], 0)
        folders = sorted(os.path.join(made, f) for f in os.listdir(made))
        self.assertEqual(len(folders), 2 * len(classes.CLASSES))
        status, out, _ = self.run_("score", *folders)
        lines = out.splitlines()
        self.assertEqual((status, lines[0]), (0, "# Made-up sessions: this table tests the tools. It measures no rule."))
        table = [dict(zip(lines[2].split("\t"), line.split("\t"))) for line in lines[3:]]
        self.assertEqual(list(dict.fromkeys(r["class"] for r in table)), list(classes.CLASSES))
        self.assertEqual({r["split"] for r in table}, {"test"})
        by = {r["class"]: r for r in table}
        self.assertEqual((by["voice-20"]["missed"], by["telemetry"]["statements"], by["acks-quic"]["false"]), ("0", "0", "2"))

        trace = os.path.join(made, "voice-20-1", "trace-0.bin")
        status, out, _ = self.run_("counts", trace)
        first = dict(zip(*(line.split("\t") for line in out.splitlines()[:2])))
        self.assertEqual((first["run"], first["second"], first["uid"]), ("0", "0", "10001"))
        self.assertEqual(first["up"], "51")  # 50 frames and one control datagram
        status, out, _ = self.run_("statements", trace)
        said = out.splitlines()[1].split("\t")
        self.assertEqual((said[:4], said[5]), (["0", "10001", "0", "30"], "51"))

        # A file that is not the one the label names; and a synthetic trace said to be training.
        with open(os.path.join(made, "mqtt-1", "trace-0.bin"), "ab") as f:
            f.write(b"\0")
        self.assertIn("is not the file the label names", self.run_("score", os.path.join(made, "mqtt-1"))[2])
        path = os.path.join(made, "mqtt-2", "session.json")
        with open(path, encoding="utf-8") as f:
            label = json.load(f)
        label["split"] = "training"
        with open(path, "w", encoding="utf-8") as f:
            json.dump(label, f)
        status, out, err = self.run_("score", os.path.join(made, "mqtt-2"))
        self.assertEqual((status, out), (1, ""))
        self.assertIn("synthetic traces are for the split test", err)

    def test_a_held_out_session_needs_a_registration(self):
        blob = encode(Trace(WALL, 0, packets([(0, 40)])))
        os.makedirs(os.path.join(self.folder, "s"))
        with open(os.path.join(self.folder, "s", "t.bin"), "wb") as f:
            f.write(blob)
        s = session("game-sync", [], [(0, 40)], split="heldout", files=[{"name": "t.bin", "sha256": hashlib.sha256(blob).hexdigest()}])
        with open(os.path.join(self.folder, "s", "session.json"), "w", encoding="utf-8") as f:
            json.dump(s.label, f)
        status, out, _ = self.run_("rules")
        registered = {"registered_ms": WALL - 1, **json.loads(out)}
        registered["r1"]["window_s"]["value"] = 4
        path = os.path.join(self.folder, "registration.json")
        with open(path, "w", encoding="utf-8") as f:
            json.dump(registered, f)
        folder = os.path.join(self.folder, "s")
        self.assertIn("--registration", self.run_("score", folder)[2])
        self.assertIn("--registration", self.run_("score", "--rules", path, folder)[2])
        status, out, _ = self.run_("score", "--registration", path, folder)
        self.assertEqual(status, 0)
        self.assertIn('"window_s": 4', out)
        row = dict(zip(scoring.COLUMNS, out.splitlines()[-1].split("\t")[1:]))
        self.assertEqual((row["first_median_s"], row["missed"]), ("4.0", "0"))

    def test_plans_and_a_played_sessions_label(self):
        out = os.path.join(self.folder, "plans")
        self.assertEqual(self.run_("plans", out, "all", "--seconds", "5", "--over", "tls")[0], 0)
        self.assertEqual(len(os.listdir(out)), len(classes.CLASSES) - 2)
        status, said, _ = self.run_("plans", out, "game-sync", "--seconds", "40", "--seed", "3", "--sessions", "2")
        self.assertEqual((status, said.split()), (0, ["game-sync-3", "game-sync-4"]))
        self.assertIn("FileExistsError", self.run_("plans", out, "game-sync", "--seed", "3")[2])
        self.assertIn("unknown class", self.run_("plans", out, "walkie")[2])

        with open(os.path.join(out, "game-sync-3.plan"), encoding="ascii") as f:
            plan = plans.parse(f.read())
        trace, log = synthetic.play(plan)
        trace.synthetic = False
        lines = ["shapes-log\t1", f"session\t{plan.session}", f"plan\t{plan.sha256()}", "family\tshell", "clock\t1\t1", "clock\t2\t2", "w\t0\t0", "w\t9\t0"]
        marks = list(zip((-100, 40_100_000), applog.mark_sizes(plan.sha256())))
        lines += [f"m\t{us}\t{size}" for us, size in marks] + [f"s\t{us}\t{i}" for us, i in log.sent]
        before, after = (Packet(us + 1000, trace.wall_start + us // 1000, 1, APP, False, size, size + 28) for us, size in marks)
        trace.events = [before] + [dataclasses.replace(p, us=p.us + 1000) for p in trace.events] + [after]
        folder = os.path.join(self.folder, "played")
        os.makedirs(folder)
        for name, content in (("session.plan", plan.text()), ("app.log", "\n".join(lines) + f"\nend\t{len(lines)}\n")):
            with open(os.path.join(folder, name), "w", encoding="ascii") as f:
                f.write(content)
        whole = os.path.join(self.folder, "whole.bin")
        with open(whole, "wb") as f:
            f.write(encode(trace))
        status, said, err = self.run_("label", folder, "--trace", whole, "--condition", "screen=off")
        self.assertEqual((status, err), (0, ""))
        status, table, _ = self.run_("score", folder)
        self.assertTrue(table.startswith("# Training sessions"))
        row = dict(zip(scoring.COLUMNS, table.splitlines()[-1].split("\t")[1:]))
        self.assertEqual((row["class"], row["condition"], row["family"], row["missed"], row["false"]), ("game-sync", f"hz={plan.detail['hz']},screen=off", "shell", "0", "0"))
        # A second label would hide the first.
        self.assertIn("FileExistsError", self.run_("label", folder, "--trace", whole)[2])
        with open(whole, "wb") as f:
            f.write(encode(Trace(WALL, 0, trace.events[1:])))
        self.assertIn("not in the trace", self.run_("label", folder, "--trace", whole)[2])

    def test_a_file_outside_the_sessions_folder(self):
        s = session("mqtt", [], files=[{"name": "../t.bin", "sha256": ""}])
        with open(os.path.join(self.folder, "session.json"), "w", encoding="utf-8") as f:
            json.dump(s.label, f)
        self.assertIn("a file outside its folder", self.run_("score", self.folder)[2])

    def test_a_file_that_is_no_trace(self):
        path = os.path.join(self.folder, "x")
        with open(path, "wb") as f:
            f.write(b"DPLT")
        status, _, err = self.run_("counts", path)
        self.assertEqual((status, err), (1, "shapes.py: TraceError: file 0: shorter than a header\n"))


if __name__ == "__main__":
    unittest.main()
