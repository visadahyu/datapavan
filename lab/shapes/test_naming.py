# SPDX-License-Identifier: Apache-2.0
"""Naming by a microphone session (naming.py): the study's table out of its plans, what defeats each way on made-up sessions, the edges of each number, and
a played session's folder read back."""
import contextlib
import io
import json
import os
import shutil
import tempfile
import unittest
from dataclasses import replace

import applog
import naming
import sets
import situations
import study
import synthetic
from naming import ALONE, NOBODY, OTHERS, PHONE, WITH, Heard, named, outcome, sessions
from tracefile import SET_BACK, TCP, UDP, Marker, Packet, Trace, encode

A, B, T = 10001, 10002, 10003
START = 1_800_000_000_000
TRAFFIC = (*naming.MARKS, *naming.EDGES, *naming.SHAPES)
EDGES = tuple(naming.EDGES)


def sent(uid, step_ms, size, begin, end, down=False, protocol=UDP):
    """A packet of `size` bytes each `step_ms` from `begin` to `end`, in seconds of the session's clock: the microphone opens at 60."""
    n = round((end - begin) * 1000 / step_ms)
    return [Packet(us, START + us // 1000, uid, uid, down, size, size + 28, protocol) for us in (round((begin * 1000 + i * step_ms) * 1000) for i in range(n))]


def voice(uid, begin=60, end=120):
    return sent(uid, 20, 110, begin, end)


def heard(*streams, sound=((60, 120),), seconds=180, **more):
    ms = lambda s: START + round(s * 1000)
    events = sorted((p for s in streams for p in s), key=lambda p: p.us)
    return Heard(events, {A: "A", B: "B", T: "T"}, [(ms(a), ms(b)) for a, b in sound], (START, ms(seconds)), **more)


def ways(h):
    session, = sessions(h.stretches)
    return named(h, session)


class Table(unittest.TestCase):
    """The table of the study's plan, out of the 25 plans. A = the recorder."""

    # any; 1 and 2; 4; 6 kbit/s; edges; P; K; L
    PLAN = {
        1: "A A A A A A A A", 2: "A A A A A - A A", 3: "A A A A A - - -", 4: "- - - - - - - -", 5: "- - - - - - - -", 6: "A - - - - - - -", 7: "- - - - - - - -",
        8: "B B B B - B B B", 9: "B B B B B B B B", 10: "AB AB AB AB AB AB AB AB", 11: "AB AB AB AB A A A A", 12: "A A A A A A A A", 13: "A A A A A A A A",
        14: "AT AT AT AT AT AT AT AT", 15: "A A A A A A A A", 16: "AB AB AB A A AB AB AB", 17: "AB A A A A A A A", 18: "AB AB AB AB A A A A",
        19: "AB AB AB AB A AB A AB", 20: "- - - - - - - -", 21: "B B B - - B B B", 22: "B - - - - - - -", 23: "B B B B - - - -", 24: "B B B B - B - B",
        25: "A A A A A A A A",
    }
    # What the plan's page had otherwise, and what its plans give.
    OTHERWISE = {(13, "edges 5 s, 1"): "", (13, "edges 5 s, 6"): ""}

    def columns(self, number):
        any_, low, four, six, edges, p, k, l = ("" if x == "-" else x for x in self.PLAN[number].split())
        return {"any": any_, "1": low, "2": low, "4": four, "6": six, **dict.fromkeys(EDGES, edges), "P": p, "K": k, "L": l}

    def test_the_table_comes_out_of_the_plans(self):
        self.assertEqual(set(self.PLAN), set(situations.SITUATIONS))
        for number in self.PLAN:
            names = [n for n in situations.sessions() if int(n[1:3]) == number]
            for name in (names[0], names[-1]):
                got = naming.predict(situations.make(name))
                for way, apps in self.columns(number).items():
                    self.assertEqual("".join(sorted(got[way])), self.OTHERWISE.get((number, way), apps), (name, way))
                self.assertEqual(got["record"], {"A", "B"} if name.startswith("c10-a30") else {"A"}, name)
                self.assertEqual(naming.foretold(situations.make(name)).candidates, {a.letter for a in situations.make(name).apps} | {PHONE})

    def test_nine_is_named_wrongly_by_every_way_of_traffic(self):
        for name in situations.sessions():
            if name.startswith("c09"):
                cell = situations.make(name)
                got = naming.predict(cell)
                self.assertEqual({way: outcome(got[way], naming.truth(cell)) for way in TRAFFIC}, dict.fromkeys(TRAFFIC, OTHERS))
                self.assertEqual(outcome(got["record"], naming.truth(cell)), ALONE)

    def test_silences_at_the_edges_and_long_turns(self):
        # Why situation 2's minute is drawn as one of turns: P hangs on who speaks when. Both outcomes come about, on made-up turns of 268 bytes each 60 ms, and in
        # silence each 420.
        turns = lambda *spoken: ways(heard(*(sent(A, 60 if talks else 420, 268, a, b) for a, b, talks in spoken)))
        talk = turns((60, 100, True), (100, 105, False), (105, 120, True))
        self.assertEqual([talk[w] for w in ("P", *EDGES)], [{"A"}] * 5)
        rest = turns((60, 80, True), (80, 90, False), (90, 108, True), (108, 120, False))
        self.assertEqual([rest[w] for w in ("P", *EDGES)], [set(), {"A"}, {"A"}, {"A"}, {"A"}])
        still = turns((60, 80, False), (80, 105, True), (105, 120, False))
        self.assertEqual([len(still[w]) for w in ("K", "L")], [1, 1])

    def test_open_cells_name_both_outcomes(self):
        cell = situations.make("c21-a34-1")
        self.assertEqual(set(naming.OPEN), {*((number, way) for number in (16, 21) for way in ("4", "P", "K")), (10, "record")})
        self.assertEqual([naming.shown(situations.make(f"c10-a{v}-1"))["record"] for v in ("30", "31")], ["A**B** or A", "A"])
        for way in ("4", "P", "K"):
            self.assertEqual({frozenset(x) for x in naming.may_be(cell)[way]}, {frozenset("B"), frozenset()})
            self.assertEqual(sorted(naming.shown(cell)[way].split(" or ")), ["**B**", "–"])
        self.assertEqual([len(naming.may_be(cell)[way]) for way in ("2", "6", "L")], [1, 1, 1])

    def test_android_s_record_holds_a_silenced_recording_before_12_alone(self):
        for name, apps in (("c10-a30-1", {"A", "B"}), ("c10-a31-1", {"A"})):
            cell = situations.make(name)
            b, = (a for a in cell.apps if a.letter == "B")
            self.assertEqual(naming.predict(cell)["record"], apps)
            # One that begins just after the other's open was read, or ends over a second before it does, is ruled out.
            for us, lasts in ((60_050_000, 59_950_000), (60_000_000, 58_900_000)):
                b.plan.records = [(us, lasts)]
                self.assertEqual(naming.predict(cell)["record"], {"A"})


class Defeats(unittest.TestCase):
    """A made-up session for each case that defeats a way (the desk study's table 1.2)."""

    def names(self, *streams, marks, edges, shapes, **more):
        got = ways(heard(*streams, **more))
        self.assertEqual({w: "".join(sorted(got[w])) for w in TRAFFIC}, {**marks, **dict(zip(EDGES, edges)), **dict(zip(naming.SHAPES, shapes))})

    def all_(self, apps):
        return dict.fromkeys(naming.MARKS, apps)

    def test_kept_and_sent_later(self):
        self.names(sent(A, 4, 1200, 152, 153, protocol=TCP), marks=self.all_(""), edges=[""] * 4, shapes=[""] * 3)

    def test_turned_to_text(self):
        self.names(sent(A, 5000, 75, 60, 120), marks={**self.all_(""), "any": "A"}, edges=[""] * 4, shapes=[""] * 3)

    def test_two_apps_send_at_once(self):
        # A game that began before parts from the voice by its edges and not by its shape; a backup by both.
        self.names(voice(A), sent(B, 33, 80, 0, 180), marks=self.all_("AB"), edges=["A"] * 4, shapes=["AB"] * 3)
        self.names(voice(A), sent(B, 10, 1200, 0, 180), marks=self.all_("AB"), edges=["A"] * 4, shapes=["A"] * 3)

    def test_the_recorder_and_the_sender_are_two_apps(self):
        h = heard(voice(B), record=[(START + 60_000, {"A"})])
        got = ways(h)
        self.assertEqual({outcome(got[w], {"A"}) for w in TRAFFIC}, {OTHERS})
        self.assertEqual(outcome(got["record"], {"A"}), ALONE)

    def test_no_session_in_android_s_list(self):
        # The system's own recording, a capture of what plays, a wearable that sends sound to its app, a USB microphone driven by an app: whatever is sent, there is
        # nothing to name it by.
        for stream in (voice(A, 0, 180), []):
            self.assertEqual(sessions(heard(stream, sound=()).stretches), [])

    def test_a_headset_is_a_session_like_any(self):
        self.names(voice(A), marks=self.all_("A"), edges=["A"] * 4, shapes=["A"] * 3)

    def test_a_tool_in_between(self):
        # It joins what it carries into larger packets: bytes and edges name both, the shape the app alone.
        self.names(voice(A), sent(T, 200, 1140, 60, 120, protocol=TCP), marks=self.all_("AT"), edges=["AT"] * 4, shapes=["A"] * 3)

    def test_outside_the_tunnel(self):
        self.names(marks=self.all_(""), edges=[""] * 4, shapes=[""] * 3)

    def test_muted_with_the_recorder_open(self):
        # One that stops when muted, after 35 s: its end is missed, and what it sent names it still.
        self.names(voice(A, 60, 95), marks=self.all_("A"), edges=[""] * 4, shapes=["A"] * 3)
        # One that sends on: as if somebody spoke.
        self.names(sent(A, 20, 73, 60, 120), marks=self.all_("A"), edges=["A"] * 4, shapes=["A"] * 3)

    def test_an_app_that_sends_anyway(self):
        burst = [p for at in range(3, 180, 20) for p in sent(B, 5, 1200, at, at + 1.5, protocol=TCP)]
        self.names(burst, marks=self.all_("B"), edges=[""] * 4, shapes=[""] * 3)


class Numbers(unittest.TestCase):
    def test_stretches_joined_and_not(self):
        self.assertEqual(sessions([(0, 1000), (2999, 5000)]), [(0, 5000)])
        self.assertEqual(sessions([(3000, 5000), (0, 1000)]), [(0, 1000), (3000, 5000)])
        self.assertEqual(sessions([(0, 9000), (1000, 2000), (10_999, 12_000), (4000, 4000)]), [(0, 12_000)])

    def test_the_marks(self):
        for mark, bits in naming.MARKS.items():
            if bits:
                # A packet a second: so many bytes in 60 s.
                size = bits // 8
                self.assertEqual([bool(ways(heard(sent(A, 1000, n, 60, 120)))[mark]) for n in (size, size - 1)], [True, False], mark)
        self.assertEqual(ways(heard(sent(A, 1000, 1, 70, 71)))["any"], {"A"})
        # What is received is nothing sent, and neither is a packet without payload.
        self.assertEqual(ways(heard(sent(A, 20, 900, 60, 120, down=True), sent(A, 20, 0, 60, 120)))["any"], set())

    def test_edges_at_half_a_second(self):
        # Of a session from 60.5 to 120.5 s nothing before or after counts, to the millisecond.
        half = ((60.5, 120.5),)
        self.assertEqual(ways(heard(voice(A, 50, 60.5), voice(B, 120.5, 130), sound=half))["any"], set())
        got = ways(heard(sent(A, 1000, 10, 60.499, 61), sent(B, 1000, 10, 120.499, 121), sound=half))
        self.assertEqual(got["any"], {"B"})
        got = ways(heard(voice(A, 60.5, 120.5), sound=half))
        self.assertEqual({"".join(got[w]) for w in TRAFFIC}, {"A"})

    def test_what_the_edges_ask(self):
        near = lambda *streams, **more: ["A" in ways(heard(*streams, **more))[w] for w in ("edges 5 s, 1", "edges 30 s, 1")]
        # 1 kbit/s is 125 bytes a second: in the quiet a quarter of that is allowed, at the session's start and end a half is asked.
        steady = sent(A, 1000, 250, 60, 120)
        self.assertEqual(near(steady), [True, True])
        self.assertEqual(near(steady, sent(A, 1000, 31, 0, 60)), [True, True])
        self.assertEqual(near(steady, sent(A, 1000, 32, 0, 60)), [False, False])
        self.assertEqual(near(steady, sent(A, 1000, 32, 120, 180)), [False, False])
        # An upload that began 20 s before, or ends 20 s after, is within 30 s and not within 5; one 40 s off is in neither.
        self.assertEqual(near(sent(A, 1000, 250, 40, 120)), [False, True])
        self.assertEqual(near(sent(A, 1000, 250, 60, 140)), [False, True])
        self.assertEqual(near(sent(A, 1000, 250, 20, 120)), [False, False])
        # One that begins 14 s late.
        self.assertEqual(near(sent(A, 1000, 250, 74, 120)), [False, True])
        # The last ten seconds: 62 bytes a second are under a half, 63 not.
        self.assertEqual([near(sent(A, 1000, 250, 60, 110), sent(A, 1000, n, 110, 120))[0] for n in (62, 63)], [False, True])

    def test_quiet_that_was_not_counted(self):
        # The edges of 30 s need 60 s on either side; one less is let pass, since a recording may end up to a second late.
        long = lambda quiet: heard(voice(A, quiet, quiet + 60), sound=((quiet, quiet + 60),), seconds=2 * quiet + 60)
        self.assertEqual(ways(long(59))["edges 30 s, 1"], {"A"})
        with self.assertRaisesRegex(study.StudyError, "edges of 30 s look for quiet"):
            ways(long(58))

    def test_half_a_window_of_a_statement(self):
        # A stream that goes on from long before and stops 15 s into the session, or a second sooner.
        for stops, apps in ((75, {"B"}), (74, set())):
            self.assertEqual(ways(heard(sent(B, 20, 110, 0, stops)))["L"], apps, stops)

    def test_a_shape_under_its_mark(self):
        # Three packets of 30 bytes a second, 720 bit/s: L states it, and names nobody by it.
        h = heard(sent(A, 1000 / 3, 30, 60, 120))
        self.assertEqual(len(naming.kept.L.said(h.events)), 1)
        self.assertEqual((ways(h)["any"], ways(h)["L"]), ({"A"}, set()))

    def test_the_outcomes(self):
        self.assertEqual([outcome(set(x), {"A"}) for x in ("A", "AB", "B", "")], [ALONE, WITH, OTHERS, NOBODY])


class Folder(unittest.TestCase):
    """A played session's files, written from its plans as study.sh leaves them, and labelled by study.py."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = folder.name

    def play(self, name, at=None, lose=None, shift_ms=0, edit=None, marker=False, label=True, compared=True):
        """Writes the session `name`. `lose`: (letter, from, to) in seconds, packets that the engine did not count; `edit`: {file: a change of its text}."""
        cell, folder = situations.make(name), os.path.join(at or self.folder, name)
        shutil.rmtree(folder, ignore_errors=True)
        situations.write(folder, cell)
        sdk, uid_of = int(cell.android), {a.letter: 10_100 + i for i, a in enumerate(cell.apps)}
        ms = lambda us: START + us // 1000
        events, observer, files = [], [f"sensor-recordings at={START - 5000} list=-", f"sensor-ops-grant at={START - 5000} granted=true"], {}
        off = next((us for us, _ in cell.acts), None)
        for n, a in enumerate(cell.apps):
            uid, package = uid_of[a.letter], naming.PACKAGES[a.who]
            trace, log = synthetic.play(a.plan)
            marks = list(zip((-250_000, cell.seconds * 1_000_000 + 250_000), applog.mark_sizes(a.plan.sha256()))) if a.played else []
            packets = [Packet(p.us, ms(p.us) + shift_ms, uid, uid, p.down, p.payload, p.wire, p.protocol) for p in trace.events]
            packets += [Packet(us, ms(us) + shift_ms, uid, uid, False, size, size + 28) for us, size in marks]
            if lose and lose[0] == a.letter:
                packets = [p for p in packets if not lose[1] * 1_000_000 <= p.us < lose[2] * 1_000_000]
            events += packets
            lines = ["shapes-log\t1", f"session\t{a.plan.session}", f"plan\t{a.plan.sha256()}", "family\tshell", f"clock\t{START}\t1", "w\t0\t0\t1\t0"]
            lines += [f"m\t{us}\t{size}" for us, size in marks] + [f"s\t{us}\t{i}" for us, i in log.sent]
            come = {c: [s.us for s in a.plan.sends if s.side == "p" and s.channel == c] for c, _, _ in a.plan.replies}
            lines += [f"r\t{us}\t{c}\t{size}" for c, every, size in a.plan.replies for us in come[c][every - 1 :: every]]
            for k, (us, lasts) in enumerate(a.plan.records):
                session, silent, end = 100 * n + k + 1, a.sound != "sound", us + lasts
                states = [(us, silent)] + ([(off, True)] if off and us < off < end else [])
                lines += [f"o\t{us}\t{session}", *(f"i\t{at}\t{session}\t{int(s)}" for at, s in states), f"c\t{end}\t{session}", f"n\t{session}\t1"]
                others = ";".join(f"{naming.PACKAGES[x.who]}/fgs/granted/3" for x in cell.apps if x.place == "front" or x.who != "luanti")
                observer.append(f"sensor-session n={session} kind=mic key={session} source=MIC start={ms(us)} end={ms(end)} silenced="
                                + "|".join(f"{ms(at)}:{str(s).lower()}" for at, s in states) + f" candidates={others};com.keys/keyboard/denied/6 candidates_end=-")
                observer += [f"sensor-ops-edge at={ms(at)} kind=mic read={ms(at) + 5} grant=true running=1 took_us=9" for at in (us, end)]
                entry = lambda at, running, d: f"sensor-ops-change at={at} prev={at - 50} op=record_audio app={package} uid=1 mode=0 running={running} fg=- bg=- states=200:{ms(us)}:{d}"
                if sdk < 31 or not silent:
                    observer += [entry(ms(us) + 2, "true", 2), entry(ms(end) + 40, "false", lasts // 1000)]
            if a.played:
                files[f"{a.letter}/app.log"] = "\n".join(lines + [f"clock\t{START + cell.seconds * 1000}\t2", f"w\t{cell.seconds * 1_000_000}\t0\t1\t0", f"end\t{len(lines) + 2}"]) + "\n"
        observer.append("sensor-ops-stats op=record_audio readings=9 failed=0 median_us=9 p95_us=9 max_us=9")
        files.update({"uids.txt": "".join(f"{letter} {uid}\n" for letter, uid in uid_of.items()), "observer.txt": "\n".join(observer) + "\n", "left.txt": "packets 3\nbytes 240\ntool 5\n"})
        if not any(a.played for a in cell.apps):
            files["zero.txt"] = f"{START}\n"
        for file, text in files.items():
            os.makedirs(os.path.dirname(os.path.join(folder, file)), exist_ok=True)
            with open(os.path.join(folder, file), "w", encoding="utf-8") as f:
                f.write((edit or {}).get(file, str)(text))
        # Microseconds run from the trace's own start, a second before the plans' zero.
        whole = [replace(p, us=p.us + 1_000_000) for p in sorted(events, key=lambda p: p.us)]
        with open(os.path.join(folder, "engine-0.bin"), "wb") as f:
            f.write(encode(Trace(START - 1000, 0, whole + [Marker(whole[-1].us, whole[-1].wall, SET_BACK)] * marker)))
        if label:
            study.label(folder, {})
            if compared:
                study.compared(folder, "same")
        return folder

    def run_(self, *args):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            status = naming.main(list(args))
        return status, out.getvalue(), err.getvalue()

    def test_a_phone_that_does_as_planned_gives_the_prediction(self):
        for number in situations.SITUATIONS:
            name = next(n for n in situations.sessions() if int(n[1:3]) == number)
            p = naming.load(self.play(name))
            self.assertEqual(named(p.heard, p.session), naming.predict(p.cell), name)
            self.assertEqual(p.recorders, {"A"}, name)
            for app, (counted, said, least, most) in p.counted.items():
                self.assertEqual(counted, said, (name, app))
                self.assertTrue(least <= counted <= most)

    def test_the_instrument(self):
        # A second's sends at an edge uncounted, and counts that come 0.9 s late, are within two seconds' traffic. Three seconds are more, and study.py keeps no such session.
        for more in ({"lose": ("A", 60, 60.9)}, {"shift_ms": 900}, {}):
            status, out, _ = self.run_("check", self.play("c01-a34-1", **more))
            self.assertEqual((status, out.splitlines()[1].split("\t")[-1]), (0, "yes"), more)
        with self.assertRaisesRegex(study.StudyError, study.DIFFERS):
            self.play("c01-a34-1", lose=("A", 80, 83.1))
        # What was sent up to a second before the session may be counted in it, and no more.
        log = lambda us: applog.Log(clocks=[(START, 0)], replies=[(us, "u", 900)])
        for us, most in ((59_100_000, 900), (58_900_000, 0)):
            self.assertEqual(naming.beside(naming.Sent(sent(A, 1000, 900, 60, 61)), log(us), None, (START + 60_000, START + 120_000)), (900, 0, 0, most))
        # In the middle a second lost is too much where the edges are quiet.
        many = applog.Log(clocks=[(START, 0)], replies=[(us * 1_000_000, "u", 900) for us in range(70, 100)])
        counted, said, least, most = naming.beside(naming.Sent(sent(A, 1000, 900, 70, 99)), many, None, (START + 60_000, START + 120_000))
        self.assertEqual((counted, said, least, most), (26_100, 27_000, 27_000, 27_000))

    def test_refused(self):
        over = lambda a, b: lambda text: text.replace(a, b)
        end = START + 120_000
        for file, change, words in (
            ("observer.txt", over("granted=true", "granted=false"), "without the grant"),
            ("observer.txt", over(":false candidates", f":false|{START + 80_000}:true|{START + 90_000}:false candidates"), "2 sessions in Android's list"),
            ("observer.txt", lambda t: t + f"sensor-session n=9 kind=mic key=9 source=MIC start={end + 9000} end=open silenced={end + 9000}:false candidates=-\n", "still open"),
            ("A/app.log", over("\t0\nc\t", "\t1\nc\t"), "0 apps recorded with sound"),
        ):
            # The runner and the table say it by one function, and so alike.
            folder = self.play("c01-a34-1", edit={file: change}, label=False)
            for ask in (study.stands, naming.read, lambda at: study.label(at, {})):
                with self.assertRaisesRegex(study.StudyError, words):
                    ask(folder)
        with self.assertRaisesRegex(study.StudyError, "afresh"):
            naming.read(self.play("c07-a34-1", marker=True, label=False))
        # The capture has it otherwise, or it could not be compared, as where a packet left that the engine did not count; one that nobody set beside it; and a label that
        # is another's.
        folder = self.play("c01-a34-1", compared=False)
        self.assertRaisesRegex(naming.NamingError, "never set beside the capture", naming.load, folder)
        for words, fine in (("A: 40 packets more", False), ("A: cannot be compared: a mark was lost", False), ("same", True), (study.NOTHING, True)):
            study.compared(folder, words)
            if fine:
                naming.load(folder)
            else:
                self.assertRaisesRegex(naming.NamingError, "not the capture's", naming.load, folder)
        path = os.path.join(folder, "session.json")
        with open(path, encoding="utf-8") as f:
            label = json.load(f)
        with open(path, "w", encoding="utf-8") as f:
            json.dump({**label, "heard": {"A": [[START, START + 5]]}}, f)
        self.assertRaisesRegex(naming.NamingError, "not those it was labelled by", naming.load, folder)
        with open(path, "w", encoding="utf-8") as f:
            json.dump(label, f)
        naming.load(folder)
        with open(os.path.join(folder, "observer.txt"), "a", encoding="utf-8") as f:
            f.write("sensor-screen at=1 event=on\n")
        self.assertRaisesRegex(naming.NamingError, "not those it was labelled by", naming.load, folder)

    def test_two_recordings_that_begin_together(self):
        # B's is there 40 ms before A's and has the microphone for that moment: it is no recorder, and Android's record of its use is not asked.
        def first(text):
            key = next(line for line in text.split("\n") if ":true candidates" in line).split("key=")[1].split()[0]
            return "\n".join(line.replace(f"start={START + 60_000}", f"start={START + 59_960}").replace(f"silenced={START + 60_000}:true", f"silenced={START + 59_960}:false|{START + 60_000}:true")
                             if f" key={key} " in line else line for line in text.split("\n"))
        for name, record in (("c10-a34-1", {"A"}), ("c10-a30-1", {"A", "B"})):
            p = naming.load(self.play(name, edit={"observer.txt": first}))
            self.assertEqual((p.recorders, p.session[0], named(p.heard, p.session)["record"]), ({"A"}, START + 60_000, record))

    def test_a_record_that_comes_late(self):
        # Android's record shows the use only half a second after the session's end: it is read a second after.
        late = lambda t: "\n".join(line.replace(f"at={START + 120_040}", f"at={START + 120_500}") for line in t.split("\n") if "running=true" not in line)
        p = naming.load(self.play("c01-a34-1", edit={"observer.txt": late}))
        self.assertEqual(named(p.heard, p.session)["record"], {"A"})

    def listed(self, of, trial="no"):
        """A study's list of the sessions `of`, with one run; the run's folder of sessions."""
        rows = [r for r in sets.make(None, 2, 9, back_pm=50, seed="study", many=sets.study()) if r.session in of]
        folder = tempfile.mkdtemp(dir=self.folder)
        sets.write(os.path.join(folder, "set"), "study", rows, {"sessions": len(rows), "trial": trial})
        at = os.path.join(folder, "set", "runs", "api34-20270101T000000Z-5580", "sessions")
        os.makedirs(at)
        # The table is made by the set's own copy of the tools, and here that is these.
        os.makedirs(os.path.join(folder, "set", "frozen"))
        os.symlink(naming.HERE, os.path.join(folder, "set", "frozen", "shapes"))
        return os.path.join(folder, "set"), at

    def test_no_table_before_the_last_session(self):
        names = situations.sessions()
        for of, trial in ((names[:9], "no"), (names, "yes")):
            self.assertIn("not the whole study's list", self.run_("table", self.listed(of, trial)[0])[2])
        study_set, at = self.listed(names)
        # All but two given up; of those one kept, and the other missing, then in.
        for name in names[2:]:
            for _ in range(sets.TRIES):
                study.tell(at, name, "void: made up")
        self.play(names[0], at)
        study.tell(at, names[0], "whole")
        study.tell(at, names[1], "not played: time is up")
        status, out, err = self.run_("table", study_set)
        self.assertEqual((status, out), (1, ""))
        self.assertIn(f"missing: {names[1]}", err)
        study.tell(at, names[1], f"not kept: A was {study.DIFFERS}: 200 of its datagrams are not in the trace")
        self.play(names[1], at)
        study.tell(at, names[1], "whole")
        # What the first try left, put aside: four seconds that the engine did not count break evenness, and nothing else. It is told, and is in no number.
        aside = os.path.join(os.path.dirname(at), "broken")
        self.play(names[1], aside, lose=("A", 88, 92), label=False)
        os.rename(os.path.join(aside, names[1]), os.path.join(aside, names[1] + "-101010"))
        # One of another fault is not of these; nor is what the apps of a try left that did not come whole.
        self.play(names[0], aside, edit={"observer.txt": lambda text: ""}, label=False)
        os.makedirs(os.path.join(aside, names[1] + "-apps", "A-101010"))
        status, out, err = self.run_("table", study_set)
        self.assertEqual((status, err), (0, ""))
        self.assertIn("Everything came out as the plans foretold.", out)
        self.assertIn(f"Tries void for their count alone: 1. What each way named in them, beside the table and in no number of it:\n- {names[1]}: P: –, foretold A\n", out)
        self.assertIn("Situations, of 25, in which a way", out)
        self.assertIn("With no session kept, and so in no number below: 2, 3, 4,", out)
        self.assertIn("the phone's own sent 6 packets, 480 bytes, to others", out)
        self.assertIn("The firewall refused 10 packets of the lab's tool, in 2 sessions", out)
        self.assertIn(f"Given up: {len(names) - 2}.", out)
        self.assertIn(f"- {names[-1]}: void: made up", out)
        self.assertIn("it was why in 1.", out)
        self.assertIn("Sessions kept, of those registered: 1: 2 of 12, 2: 0 of 12", out)
        self.assertIn("With fewer than two kept, and so not shown to repeat there: ", out)
        self.assertIn("Set beside the emulator's capture, and the same: 2 sessions of 2.", out)
        self.assertIn("In 0 of them Android did not let an app open or begin its recording.", out)
        # Another copy of the tools makes no table.
        os.remove(os.path.join(study_set, "frozen", "shapes"))
        os.makedirs(os.path.join(study_set, "frozen", "shapes"))
        self.assertIn("the table is made by the set's own copy", self.run_("table", study_set)[2])
        # One kept that the capture has otherwise is void too, and told so.
        folder = os.path.join(at, names[0])
        study.compared(folder, "A: 40 packets more")
        self.assertEqual([(name, isinstance(p, naming.Played)) for name, p in naming.voided(study_set)], [(names[1], True), (names[0], True)])

    def test_what_a_table_tells(self):
        # Nine as planned; one with B's upload uncounted for its first half, so that no edge is there; and the open cell either way.
        played = [naming.load(self.play(name)) for name in ("c09-a30-1", "c09-a30-2", "c21-a34-1")]
        gone = lambda p: p.uid == 10_101 and START + 60_000 <= p.wall < START + 90_000
        played[1].heard.events = [p for p in played[1].heard.events if not gone(p)]
        played[1].counted = {"B": (5, 10, 9, 11)}
        played[2].heard.events = [p for p in played[2].heard.events if (p.us // 90_000) % 5]  # a fifth of Luanti's packets gone: under P's ten a second
        said = []
        naming.tell(played, said.append)
        text = "\n".join(said)
        self.assertIn("- c09-a30-2, edges 5 s, 1: –, foretold **B**", text)
        self.assertNotIn("c21-a34-1, P", text)
        self.assertIn("- any: 2; 0; 2", text)
        self.assertIn("- edges 5 s, 1: 0; 1; 0", text)
        self.assertIn("- record: 0; 0; 0", text)
        self.assertNotIn("- candidates", text)
        self.assertIn("no way of naming: 3 to 3 apps, 3 in the middle session; the recorder among them in 3 of 3 sessions.", text)
        played[0].heard.candidates = {"B", "com.keys", "x", "y"}
        said.clear()
        naming.tell(played, said.append)
        self.assertIn("3 to 4 apps, 3 in the middle session; the recorder among them in 2 of 3 sessions, not in c09-a30-1.", "\n".join(said))
        self.assertIn("1 differ from what the app sent by more than two seconds' traffic", text)
        # What the lab left listed from an earlier session is told apart; a try that Android let no app record in is told by itself; and what was not compared.
        played[0].heard.candidates = {"A", "B", "com.keys", naming.PACKAGES["tool"]}
        said.clear()
        naming.tell([*played[:2], replace(played[2], compared=False)], said.append, failed=[("c10-a30-1", "not kept: it did not come whole: c10-a30-1.A: LogError: 0 recordings of the plan's 1, not-initialized"), ("c01-a30-1", "x")])
        text = "\n".join(said)
        self.assertIn("3 to 4 apps, 3 in the middle session; the recorder among them in 3 of 3 sessions.\nWithout the lab's own apps that took no part in the session: 3 to 3, 3 in the middle session.", text)
        self.assertIn("In 1 of them Android did not let an app open or begin its recording: c10-a30-1 (not-initialized).", text)
        self.assertIn("the same: 2 sessions of 3; with no app of the lab's that sent straight on, and so not compared: situations 21.", text)
        self.assertIn("With fewer than two kept, and so not shown to repeat there: c01-a30, ", text)
        self.assertNotIn("c09-a30,", text)

    def test_predict(self):
        for name in ("c09-a30-1", "c21-a34-1", "c02-a30-1", "c02-a30-2"):
            situations.write(self.folder, situations.make(name))
        status, out, err = self.run_("predict", self.folder)
        self.assertEqual((status, err), (0, ""))
        row = next(line for line in out.split("\n") if line.startswith("| 9 |"))
        self.assertEqual(row.split(" | ")[2:], ["**B**"] * 12 + ["A |"])
        self.assertIn(" or ", next(line for line in out.split("\n") if line.startswith("| 21 |")))
        self.assertIn("no .cell file", self.run_("predict", os.path.dirname(os.path.abspath(__file__)))[2])


if __name__ == "__main__":
    unittest.main()
