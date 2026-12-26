# SPDX-License-Identifier: Apache-2.0
"""The scorer (scoring.py) on sessions worked out by hand, and the command line (shapes.py) end to end on made-up ones."""
import contextlib
import dataclasses
import hashlib
import io
import json
import os
import shutil
import tempfile
import unittest

import applog
import classes
import intervals
import plans
import rules
import scoring
import sets
import shapes
import synthetic
from rules import R0, R1
from scoring import Scored, SessionError
from tracefile import FRESH_ENGINE, Marker, Packet, Trace, encode

APP = 10001
WALL = 1_000_000_000_000
BY = {"engine": "e", "sender": "s", "tools": "t"}
SENDS = {**dict.fromkeys(scoring.SENDS, 0), "received_pm": None}
RULE = R1(window_s=4, spread_pm=100, min_per_s=10)


def packets(spans, down=False, uid=APP, size=100, start=WALL):
    """20 packets in each second of each of `spans`, (from, to) in seconds."""
    return [Packet(ms * 1000, start + ms, 1, uid, down, size, size + 28)
            for a, b in spans for s in range(a, b) for ms in range(s * 1000 + 25, s * 1000 + 1000, 50)]


def session(name, events, steady=(), audio=(), to=40, split="training", start=WALL, dropped=0, **more):
    label = {"format": 3, "by": BY, "beside": None, "session": "s", "class": name, "split": split, "family": "own", "condition": {}, "made": {"pool": split}, "plan": "p", "uid": APP, "from_ms": 0,
             "to_ms": to * 1000, "steady_ms": [[a * 1000, b * 1000] for a, b in steady], "audio_ms": [[a * 1000, b * 1000] for a, b in audio],
             "sends": SENDS, "files": [], **more}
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
            s = session("game-sync-30", packets([(10, 20)]), [(0, steady_to)])
            self.assertEqual((score(s).statements, score(s).false), (1, false))

        # Of five seconds, two are under half and three over: for a statement, and for an episode it spans.
        rule = R1(window_s=5, spread_pm=100, min_per_s=10)
        for steady_to, false, missed in ((12, 1, 1), (13, 0, 0)):
            s = session("game-sync-30", packets([(10, 20)]), [(0, steady_to)])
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
        s = session("game-sync-30", [p for p in packets([(0, 30)]) if p.us >= 200_000], [(0, 30)], from_ms=0)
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
            s = session("game-sync-30", packets([(a, 30)]), [(0, 10)])
            self.assertEqual(score(s).missed, missed)

    def test_an_episode_of_one_window(self):
        for length, episodes in ((3, 0), (4, 1)):
            self.assertEqual(score(session("game-sync-30", [], [(0, length)])).episodes, episodes)

    def test_times_within_a_second(self):
        # Steady from 0.5 s: its whole seconds are 1 to 9, and the first time is from 0.5 s.
        s = session("game-sync-30", packets([(1, 10)]), [(0, 1)])
        s.label["steady_ms"] = [[500, 10_400]]
        got = score(s)
        self.assertEqual((got.episode_seconds, got.outside, got.first), (9, 31, 4.5))
        # The trace began 0.3 s into a second of the wall clock: 0.5 s in is 0.8 s, still before second 1.
        moved = session("game-sync-30", packets([(1, 10)], start=WALL + 300), [(0, 1)], start=WALL + 300)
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
        r, = self.row(*(session("sensor-5", packets(spans[:n]), to=2400) for n in (1, 2, 3)))
        self.assertEqual((r["sessions"], r["statements"], r["outside_hours"], r["false"], r["false_per_hour"]), ("3", "6", "2.00", "6", "3.000"))
        self.assertEqual((r["poisson_low"][:4], r["poisson_high"][:4]), ("1.10", "6.53"))
        _, _, low, high = intervals.negative_binomial([1, 2, 3], [2 / 3] * 3)
        self.assertEqual((r["nb_low"], r["nb_high"]), (f"{low:.3f}", f"{high:.3f}"))
        self.assertEqual((r["episodes"], r["miss_share"], r["first_median_s"], r["steady"], r["audio"]), ("0", "-", "-", "no", "no"))
        self.assertEqual(r["outside_shown_share"], f"{6 * 7 / 7200:.3f}")
        self.assertEqual((r["sessions_stated"], r["stated_low"]), ("3", "0.439"))  # 3 of 3: 3 / (3 + 3.8415)

    def test_none_false_has_the_poisson_bound_alone(self):
        r, = self.row(session("sensor-8", [], to=7200), session("sensor-8", [], to=3600))
        self.assertEqual((r["false_per_hour"], r["poisson_low"], r["poisson_high"], r["nb_low"], r["nb_high"]), ("0.000", "0.000", "1.230", "-", "-"))

    def test_misses_are_clustered_by_session(self):
        # Two sessions of 10 and 30 episodes, 3 and 9 missed: the gaps lab's own example gives 0.020 to 0.901, and two sessions
        # with none missed bound the share at 0.988, so no more than that is claimed where some are.
        def one(episodes, missed):
            at = [(20 * i, 20 * i + 10) for i in range(episodes)]
            return session("voice-20-dtx", packets(at[missed:]), at, [(0, 600)], to=600)

        r, = self.row(one(10, 3), one(30, 9))
        self.assertEqual([r[k] for k in ("episodes", "missed", "miss_share", "miss_low", "miss_high")], ["40", "12", "0.300", "0.012", "0.988"])

    def test_one_session_has_no_interval_over_sessions(self):
        r, = self.row(session("game-sync-30", packets([(0, 40)]), [(0, 40)]))
        self.assertEqual([r[k] for k in ("miss_share", "miss_low", "outside_hours", "false_per_hour", "nb_high", "outside_shown_share")], ["0.000", "-", "0.00", "-", "-", "-"])
        self.assertEqual((r["first_median_s"], r["shown_share"]), ("4.0", "0.900"))

    def test_the_two_way_rule_beside(self):
        s = lambda n: session("voice-message", packets([(0, 40)]) + packets([(0, n)], down=True), audio=[(0, 40)])
        r, = self.row(s(20), s(10))
        low, high = intervals.cluster_wilson([4, 2], [8, 8])
        self.assertEqual([r[k] for k in ("r0_windows", "r0_held", "r0_share", "r0_low", "r0_high")], ["16", "6", "0.375", f"{low:.3f}", f"{high:.3f}"])

    def test_the_shares_of_sends(self):
        r, = self.row(session("mqtt", [], sends=dict(made=960, late=35, failed=5, uncounted=50, received_pm=990, resent_pm=30, lag_ms=2.5, behind_ms=7.0)),
                      session("mqtt", [], sends=dict(made=1000, late=0, failed=0, uncounted=10, received_pm=None, resent_pm=0, lag_ms=9.5, behind_ms=0.5)),
                      session("mqtt", [], sends=SENDS | {"received_pm": 1000}))
        self.assertEqual((r["late_share"], r["failed_share"], r["uncounted_share"]), ("0.0175", "0.0025", "0.0300"))
        self.assertEqual((r["received_least"], r["resent_most"], r["lag_most_ms"], r["behind_most_ms"]), ("0.990", "0.030", "9.5", "7.0"))
        self.assertEqual(self.row(session("mqtt", []))[0]["late_share"], "-")

    def test_the_first_times(self):
        late = lambda a: session("game-sync-30", packets([(a, 40)]), [(0, 40)])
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

    def test_a_class_that_did_not_happen_is_void(self):
        # Quiet hours are the best evidence there is against false statements, so nobody may have them for nothing.
        why = lambda name, limits=scoring.Limits(), **sends: scoring.void(session(name, [], [(0, 40)] if name == "game-sync-30" else (), sends={**SENDS, **sends}), limits)
        self.assertIsNone(why("upload", made=950, late=50))
        self.assertIn("949 of 1000 sends made", why("upload", made=949, late=51))
        self.assertIsNone(why("acks-quic", received_pm=950))
        self.assertIn("949 in a thousand of the peer's bytes", why("acks-quic", received_pm=949))
        # A steady stretch has its label cut by a pause, and stays.
        self.assertIsNone(why("game-sync-30", made=10, late=990, received_pm=0))
        # What the socket refused voids either.
        for name in ("upload", "game-sync-30"):
            self.assertIsNone(why(name, made=990, failed=10))
            self.assertIn("11 of 1000 sends failed", why(name, made=989, failed=11))
        self.assertIsNone(why("upload", scoring.Limits(least_made_pm=100), made=100, late=900))
        with self.assertRaises(ValueError):
            scoring.Limits(least_made_pm=1001)

    def test_a_count_that_the_capture_contradicts_is_void(self):
        why = lambda beside, **condition: scoring.void(session("telemetry", [], beside=beside, condition=condition))
        self.assertIn("the engine's count is not the capture's: 90 datagrams came, 89 counted", why("90 datagrams came, 89 counted", via="direct"))
        for fine in (why(None), why("same"), why("cannot be compared: no mark"), why("9 of 90 datagrams counted never left", link="uplink-500")):
            self.assertIsNone(fine)
        # How many of a row the capture agrees with is told: one that nobody compared is not among them.
        r, = self.row(session("telemetry", [], beside="same"), session("telemetry", []), session("telemetry", [], beside="cannot be compared: no mark"))
        self.assertEqual((r["sessions"], r["same_as_capture"]), ("3", "1"))

    def test_the_sessions_that_miss_beside_the_episodes(self):
        # One session broken in three, all missed, and one found: three of four episodes, one of two sessions.
        r, = self.row(session("game-sync-30", [], [(0, 10), (12, 22), (24, 40)]), session("game-sync-30", packets([(0, 40)]), [(0, 40)]))
        self.assertEqual([r[k] for k in ("episodes", "missed", "episode_sessions", "missed_sessions")], ["4", "3", "2", "1"])

    def test_a_class_that_could_not_be_stated_has_no_bound(self):
        r, = self.row(session("upload", [], to=7200), session("upload", [], to=3600))
        self.assertEqual([r[k] for k in ("basis", "outside_hours", "false_per_hour", "poisson_high", "cited_high", "false_sessions_high")], ["arithmetic", "3.00", "0.000", "-", "-", "-"])
        # Where it was stated all the same, arithmetic was wrong, and it counts as any other.
        r, = self.row(session("upload", packets([(5, 15)])))
        self.assertEqual((r["basis"], r["false"]), ("tried", "1"))
        self.assertNotEqual(r["cited_high"], "-")

    def test_what_is_cited_is_the_worse_at_each_end(self):
        r, = self.row(*(session("remote-input", packets([(100 * i, 100 * i + 10) for i in range(n)]), to=2400) for n in (0, 0, 9)))
        ends = {k: float(r[k]) for k in ("poisson_low", "poisson_high", "nb_low") }
        self.assertEqual((float(r["cited_low"]), r["cited_high"]), (min(ends["poisson_low"], ends["nb_low"]), r["nb_high"]))
        self.assertEqual((r["basis"], r["false_sessions"]), ("tried", "1"))
        low, high = intervals.wilson(1, 3)
        self.assertEqual((r["false_sessions_low"], r["false_sessions_high"]), (f"{low:.3f}", f"{high:.3f}"))
        # With none, the rate stands on every statement falling by itself; the share of sessions is beside it.
        r, = self.row(*(session("remote-input", [], to=3600) for _ in range(30)))
        self.assertEqual((r["cited_high"], r["false_sessions"], r["false_sessions_high"]), ("0.123", "0", "0.114"))

    def test_a_plans_own_choice_is_no_condition(self):
        # Three plans of one class that chance made differently are one row.
        made = [synthetic.make("location", seed, 60) for seed in (1, 2, 3)]
        self.assertEqual(len({plan.made["step_ms"] for _, plan, _ in made}), 3)
        rows, _ = scoring.table([scoring.Session(label, trace) for trace, _, label in made], RULE, R0())
        self.assertEqual([len(row.sessions) for row in rows], [3])


class Labels(unittest.TestCase):
    def test_a_label_its_class_contradicts(self):
        for bad in (
            lambda: session("telemetry", [], [(0, 10)]),
            lambda: session("telemetry", [], [], [(0, 10)]),
            lambda: session("voice-20", [], [(0, 40)]),
            lambda: session("voice-20", [], [], [(0, 40)]),
            lambda: session("game-sync-30", [], [(0, 41)]),
            lambda: session("game-sync-30", [], [(10, 20), (15, 30)]),
            lambda: session("game-sync-30", [], [(10, 10)]),
            lambda: session("walkie", []),
            lambda: session("mqtt", [], split="both"),
            lambda: session("mqtt", [], to=0),
            lambda: session("mqtt", [], extra=1),
            lambda: session("mqtt", [], sends={"made": 1}),
            lambda: session("mqtt", [], sends={**SENDS, "uncounted": -1}),
            lambda: session("mqtt", [], sends={**SENDS, "made": None}),
            lambda: session("mqtt", [], split="heldout", made={"pool": "training"}),
            lambda: session("mqtt", [], split="training", made={"pool": "trial"}),
            lambda: session("mqtt", [], by={"engine": "e", "sender": "s"}),
            lambda: session("mqtt", [], by={**BY, "tools": ""}),
            lambda: session("mqtt", [], beside=1),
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
        label = lambda split, n=0: session("mqtt", [], split=split, session=f"s{n}", plan=f"p{n}").label
        registered = scoring.Registration(WALL, RULE, R0(), scoring.Limits(), frozenset(["abc"]))
        self.assertEqual(scoring.may_read([label("training"), label("training", 1)], None), "training")
        self.assertEqual(scoring.may_read([label("trial")], None), "trial")
        self.assertEqual(scoring.may_read([label("heldout")], registered), "heldout")
        for labels in ([], [label("training"), label("trial", 1)], [label("heldout")], [label("training"), label("training")],
                       [label("training"), {**label("training"), "session": "again"}], [label("training"), {**label("training"), "plan": "other"}]):
            with self.assertRaises(SessionError):
                scoring.may_read(labels, None)
        held = lambda start, sha="def": session("mqtt", [], split="heldout", start=start, files=[{"name": "t", "sha256": sha}])
        self.assertEqual(scoring.after(held(WALL + 1), registered).label["split"], "heldout")
        for bad in (held(WALL), held(WALL + 1, "abc")):
            with self.assertRaises(SessionError):
                scoring.after(bad, registered)
        self.assertEqual(scoring.after(session("mqtt", [], files=[{"name": "t", "sha256": "abc"}]), None).label["split"], "training")

    def test_a_registrations_date(self):
        now = scoring.FIRST_MS + 1000
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, "r.json")
            good = {"registered_ms": now, "r1": rules.as_json(R1()), "r0": rules.as_json(R0()), "limits": rules.as_json(scoring.Limits(least_made_pm=900)), "fitted_on": [["a", ["x", "y"]], ["b", ["z"]]],
                    "sizes": [["mqtt", {"android": "34"}, 4]]}

            def read(**change):
                with open(path, "w", encoding="utf-8") as f:
                    json.dump({**good, **change}, f)
                return scoring.registration(path, now)

            got = read()
            self.assertEqual(got.sizes, (("mqtt", {"android": "34"}, 4),))
            self.assertEqual((got.registered_ms, got.r1, got.limits.least_made_pm, got.fitted_on), (now, R1(), 900, {"x", "y", "z"}))
            for bad in ({"registered_ms": 0}, {"registered_ms": None}, {"registered_ms": True}, {"registered_ms": float(now)}, {"registered_ms": str(now)}, {"registered_ms": now + 1},
                        {"registered_ms": scoring.FIRST_MS - 1}, {"fitted_on": []}, {"limits": {}}, {"sizes": []}, {"sizes": [["walkie", {}, 1]]}, {"sizes": [["mqtt", {}, 0]]}):
                with self.assertRaises(ValueError):
                    read(**bad)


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
        self.assertIn("a plan of the pool trial in the split training", err)
        label["made"]["pool"] = "training"
        with open(path, "w", encoding="utf-8") as f:
            json.dump(label, f)
        self.assertIn("synthetic traces are for the split test", self.run_("score", os.path.join(made, "mqtt-2"))[2])

    def held_out(self):
        """A held-out session's folder in a run of its set, which has no other, and a registration one second before it."""
        start = scoring.FIRST_MS + 5000
        blob = encode(Trace(start, 0, packets([(0, 40)], start=start)))
        rows = sets.make([{"classes": ["game-sync-30"], "sessions": 1, "seconds": 40, "conditions": [{}]}], 1, 1)
        self.set = os.path.join(self.folder, "set")
        sets.write(self.set, "heldout", rows, {"sessions": 1})
        folder = os.path.join(self.set, "runs", "api34-20270101T000000Z-5580", "sessions", rows[0].session)
        os.makedirs(folder)
        scoring.write_ledger(folder, rows[0].session, "game-sync-30", "heldout", "whole")
        with open(os.path.join(folder, "t.bin"), "wb") as f:
            f.write(blob)
        s = session("game-sync-30", [], [(0, 40)], split="heldout", session=rows[0].session, files=[{"name": "t.bin", "sha256": hashlib.sha256(blob).hexdigest()}])
        with open(os.path.join(folder, "session.json"), "w", encoding="utf-8") as f:
            json.dump(s.label, f)
        registered = {"registered_ms": start - 1000, **json.loads(self.run_("rules")[1]), "fitted_on": [["a", ["0"]]], "sizes": sets.registered(rows)}
        registered["r1"]["window_s"]["value"] = 4
        path = os.path.join(self.folder, "registration.json")
        with open(path, "w", encoding="utf-8") as f:
            json.dump(registered, f)
        return folder, path, start

    def test_a_held_out_session_needs_a_registration(self):
        folder, path, _ = self.held_out()
        self.assertIn("--registration", self.run_("score", folder)[2])
        self.assertIn("--registration", self.run_("score", "--rules", path, folder)[2])
        # Named by itself it is no set, and nobody says that it is all of one.
        self.assertIn("not the sessions that were registered", self.run_("score", "--registration", path, folder)[2])
        status, out, _ = self.run_("score", "--registration", path, "--set", self.set)
        self.assertEqual((status, out.splitlines()[0]), (0, "# Held-out sessions, by rules registered before them."))
        self.assertIn('"window_s": 4', out)
        row = dict(zip(scoring.COLUMNS, next(line for line in out.splitlines() if line.startswith("heldout\t")).split("\t")[1:]))
        self.assertEqual((row["first_median_s"], row["missed"]), ("4.0", "0"))
        self.assertIn("given twice", self.run_("score", "--registration", path, folder, folder)[2])

    def test_nothing_is_read_before_all_are_in(self):
        folder, path, _ = self.held_out()
        ledger = os.path.join(os.path.dirname(folder), scoring.LEDGER)
        name = os.path.basename(folder)
        for what, said in (("not played: time is up", "missing: game-sync-30 1"), ("void: 2 packets dropped", "missing: game-sync-30 1")):
            with open(ledger, "w", encoding="utf-8") as f:
                f.write(f"{name}\tgame-sync-30\theldout\t{what}\n")
            for args in (("score",), ("counts", os.path.join(folder, "t.bin"))):
                status, out, err = self.run_(args[0], "--registration", path, "--set", self.set, *args[1:])
                self.assertEqual((status, out), (1, ""))
                self.assertIn(said if args[0] == "counts" else "", err)
        # Another number than was registered, more or fewer.
        with open(path, encoding="utf-8") as f:
            data = json.load(f)
        with open(ledger, "w", encoding="utf-8") as f:
            f.write(f"{name}\tgame-sync-30\theldout\twhole\n")
        for sizes in ([[*data["sizes"][0][:2], 2]], [*data["sizes"], ["mqtt", {}, 1]], [["game-sync-30", {"android": "30"}, 1]]):
            with open(path, "w", encoding="utf-8") as f:
                json.dump({**data, "sizes": sizes}, f)
            self.assertIn("not the sessions that were registered", self.run_("score", "--registration", path, "--set", self.set)[2])

    def test_no_command_reads_a_held_out_trace_without_one(self):
        folder, path, start = self.held_out()
        trace = os.path.join(folder, "t.bin")
        for command in ("counts", "statements"):
            for args in ((), ("--rules", path)):
                status, out, err = self.run_(command, *args, trace)
                self.assertEqual((status, out), (1, ""))
                self.assertIn("read only by rules registered before it", err)
            self.assertEqual(self.run_(command, "--registration", path, "--set", self.set, trace)[0], 0)
            self.assertEqual(self.run_(command, "--registration", path, trace)[0], 1)
        # Played and not labelled yet: its plan says what it is.
        os.remove(os.path.join(folder, "session.json"))
        with open(os.path.join(folder, "session.plan"), "w", encoding="ascii") as f:
            f.write(plans.make("mqtt", 1, 40, pool="heldout").text())
        self.assertIn("read only by rules registered before it", self.run_("counts", trace)[2])
        # A registration made after it does not open it.
        with open(path, encoding="utf-8") as f:
            data = json.load(f)
        with open(path, "w", encoding="utf-8") as f:
            json.dump({**data, "registered_ms": start}, f)
        self.assertIn("read only by rules registered before it", self.run_("counts", "--registration", path, trace)[2])

    def test_plans_and_a_played_sessions_label(self):
        out = os.path.join(self.folder, "plans")
        self.assertEqual(self.run_("plans", out, "all", "--pool", "training", "--kept", "--seconds", "5", "--over", "tls")[0], 0)
        with self.assertRaises(SystemExit):
            self.run_("plans", out, "mqtt")  # no pool: nothing is taken for training unsaid
        self.assertEqual(len(os.listdir(out)), len(classes.CLASSES) - 2)
        status, said, _ = self.run_("plans", out, "game-sync-30", "--pool", "training", "--seconds", "40", "--seed", "3", "--sessions", "2")
        self.assertEqual((status, said.split()), (0, ["game-sync-30-3", "game-sync-30-4"]))
        self.assertIn("FileExistsError", self.run_("plans", out, "game-sync-30", "--pool", "training", "--seed", "3")[2])
        self.assertIn("unknown class", self.run_("plans", out, "walkie", "--pool", "trial")[2])

        with open(os.path.join(out, "game-sync-30-3.plan"), encoding="ascii") as f:
            plan = plans.parse(f.read())
        trace, log = synthetic.play(plan)
        trace.synthetic = False
        lines = ["shapes-log\t1", f"session\t{plan.session}", f"plan\t{plan.sha256()}", "family\tshell", "clock\t1\t1", "clock\t2\t2", "w\t0\t0\t1\t0", "w\t9\t0\t1\t0",
                 f"d\tu\t9\t{sum(s.size for s in plan.sends if s.side == 'p')}"]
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
        status, said, err = self.run_("label", folder, "--trace", whole, "--condition", "network=wifi")
        self.assertEqual((status, err), (0, ""))
        self.assertTrue(said.endswith("game-sync-30-3: whole\n"), said)
        status, table, _ = self.run_("score", folder)
        self.assertTrue(table.startswith("# Training sessions"))
        row = dict(zip(scoring.COLUMNS, table.splitlines()[-1].split("\t")[1:]))
        self.assertEqual((row["class"], row["condition"], row["family"], row["missed"], row["false"]), ("game-sync-30", "network=wifi,screen=on", "shell", "0", "0"))
        # What a void session is void for stands in the ledger; and who made one, in its label.
        empty = os.path.join(self.folder, "void")
        shutil.copytree(folder, empty)
        for name in ("session.json", "trace-0.bin"):
            os.remove(os.path.join(empty, name))
        lossy = os.path.join(self.folder, "lossy.bin")
        with open(lossy, "wb") as f:
            f.write(encode(Trace(trace.wall_start, 0, trace.events, 2)))
        self.assertTrue(self.run_("label", empty, "--trace", lossy, "--by", "engine=abc")[1].endswith("game-sync-30-3: void: 2 packets dropped\n"))
        self.assertEqual(scoring.load_label(empty)["by"], {"engine": "abc", "sender": "-", "tools": "-"})
        with open(os.path.join(self.folder, scoring.LEDGER), encoding="utf-8") as f:
            self.assertIn("void: 2 packets dropped", f.read())
        os.remove(os.path.join(self.folder, scoring.LEDGER))
        scoring.write_ledger(folder, plan.session, plan.name, "training", "whole")
        # A second label would hide the first.
        self.assertIn("FileExistsError", self.run_("label", folder, "--trace", whole)[2])
        with open(whole, "wb") as f:
            f.write(encode(Trace(WALL, 0, trace.events[1:])))
        self.assertIn("not in the trace", self.run_("label", folder, "--trace", whole)[2])
        # Every session played has its line, one that fits no trace too, and a table says what it leaves out.
        other = os.path.join(self.folder, "other")
        shutil.copytree(folder, other)
        with open(os.path.join(self.folder, scoring.LEDGER), encoding="utf-8") as f:
            self.assertEqual([line.split("\t")[0:3] for line in f], [["game-sync-30-3", "game-sync-30", "training"]] * 3)
        scoring.write_ledger(folder, "mqtt-9", "mqtt", "training", "no label:\nthe log\tis cut")
        self.assertIn("# played and not in this table: mqtt-9: mqtt training no label: the log is cut", self.run_("score", folder)[1].splitlines())

    def keep(self, run, name, what="whole", **more):
        """A session's folder in the folder of a run, and its line in the run's ledger."""
        folder = os.path.join(self.folder, run, name)
        os.makedirs(folder)
        trace = Trace(WALL, 0, packets([(0, 40)]))
        blob = encode(trace)
        with open(os.path.join(folder, "t.bin"), "wb") as f:
            f.write(blob)
        s = session("game-sync-30", [], [(0, 40)], **{"session": name, "plan": name, "files": [{"name": "t.bin", "sha256": hashlib.sha256(blob).hexdigest()}], **more})
        with open(os.path.join(folder, "session.json"), "w", encoding="utf-8") as f:
            json.dump(s.label, f)
        scoring.write_ledger(folder, name, "game-sync-30", "training", what)
        return folder

    def test_every_try_is_told(self):
        # One that failed and came whole the second time; one that never got a label; and one played whole in another night too.
        one = os.path.join(self.folder, "a", "s-1")
        scoring.write_ledger(one, "s-1", "game-sync-30", "training", "not kept: the engine started afresh")
        self.keep("a", "s-1")
        scoring.write_ledger(one, "s-2", "game-sync-30", "training", "not labelled: its network changed")
        self.keep("b", "s-1")
        self.keep("b", "s-3")
        out = self.run_("score", one, os.path.join(self.folder, "b", "s-3"))[1].splitlines()
        self.assertEqual([line for line in out if "another try" in line or "not in this" in line], [
            "# another try of one in this table: s-1: game-sync-30 training not kept: the engine started afresh",
            "# played and not in this table: s-2: game-sync-30 training not labelled: its network changed",
            "# another try of one in this table: s-1: game-sync-30 training whole"])
        # The ledger lies among the sessions' folders: SESSIONS/* is taken for what it means.
        self.assertEqual(self.run_("score", one, os.path.join(self.folder, "a", scoring.LEDGER))[0], 0)
        self.assertIn("FileNotFoundError", self.run_("score", one, os.path.join(self.folder, "a", "s-9"))[2])

    def test_two_makes_are_not_read_together_unsaid(self):
        one, other = self.keep("a", "s-1"), self.keep("a", "s-2", by={**BY, "engine": "e2"})
        status, out, err = self.run_("score", one, other)
        self.assertEqual((status, out), (1, ""))
        self.assertIn("more than one engine, sender or set of tools", err)
        out = self.run_("score", "--mixed", one, other)[1].splitlines()
        self.assertEqual([line for line in out if line.startswith("# made by")], ["# made by: engine e, sender s, tools t", "# made by: engine e2, sender s, tools t"])
        # The first trials' labels said neither, and are read as what they are.
        path = os.path.join(one, "session.json")
        with open(path, encoding="utf-8") as f:
            label = json.load(f)
        del label["by"], label["beside"]
        for split, status in (("trial", 0), ("training", 1)):
            with open(path, "w", encoding="utf-8") as f:
                json.dump({**label, "format": 2, "split": split, "made": {"pool": split}}, f)
            self.assertEqual(self.run_("score", one)[0], status)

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
