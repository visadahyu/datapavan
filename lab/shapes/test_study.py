# SPDX-License-Identifier: Apache-2.0
"""What the study asks of a session (study.py), on sessions played by arithmetic; and the check that an emulator hears nothing, on processes made up."""
import argparse
import contextlib
import dataclasses
import io
import json
import os
import shutil
import tempfile
import unittest
from unittest import mock

import applog
import plans
import scoring
import situations
import study
import synthetic
import tracefile
from study import StudyError
from tracefile import Packet, Trace

WALL = synthetic.WALL
UIDS = {"A": 10234, "B": 10235, "T": 10236}


def played(number, folder, late=0, sound=None):
    """A session of a situation as study.sh leaves it, with nothing wrong: B's zero `late` ms after A's. `sound`: another word of Android's on a recording."""
    cell = situations.make(situations.name(number, "34", 1))
    at = os.path.join(folder, cell.session)
    situations.write(at, cell)
    events, lines, key, off = [], [], 40, next((us for us, _ in cell.acts), None)
    for a in cell.apps:
        shift = late if a.letter == "B" else 0
        trace, log = synthetic.play(a.plan)
        marks = list(zip((-250_000, cell.seconds * 1_000_000 + 250_000), applog.mark_sizes(a.plan.sha256())))
        mine = [Packet(us, 0, 1, UIDS[a.letter], False, size, size + 28) for us, size in marks] if a.played else []
        mine += [dataclasses.replace(p, uid=UIDS[a.letter]) for p in trace.events]
        events += [dataclasses.replace(p, us=p.us + 5_000_000 + shift * 1000, wall=WALL + p.us // 1000 + shift) for p in mine]
        own = []
        for us, lasts in a.plan.records:
            key += 1
            silent = sound or {"sound": "0", "silenced": "1"}[a.sound]
            begun, closed = WALL + shift + us // 1000 + 60, WALL + shift + (us + lasts) // 1000 + 70
            # The phone's switch, where the situation has one, silences what is open.
            switched = off is not None and us < off < us + lasts
            own += [f"a\t{us - 4_900_000}\t{us + 5_000}", f"o\t{us + 20_000}\t{key}", f"i\t{us + 120_000}\t{key}\t{silent}", *([f"i\t{off + 300_000}\t{key}\t1"] if switched else []),
                    f"c\t{us + lasts + 30_000}\t{key}", f"n\t{key}\t{lasts // 1000 * 32}"]
            states = f"{begun}:{'false' if silent == '0' else 'true'}" + (f"|{WALL + off // 1000 + 250}:true" if switched else "")
            lines.append(f"sensor-session n={key} kind=mic key={key} source=mic start={begun} end={closed} silenced={states} candidates=-")
        if a.played:
            os.makedirs(os.path.join(at, a.letter))
            text = ["shapes-log\t1", f"session\t{a.plan.session}", f"plan\t{a.plan.sha256()}", "family\tshell", f"clock\t{WALL + shift}\t1", "clock\t2\t2"] + ["w\t0\t0\t1\t0"] * 2
            text += [f"m\t{us}\t{size}" for us, size in marks] + [f"s\t{us}\t{i}" for us, i in log.sent] + own
            text += [f"r\t{us}\tu\t{size}" for us, size in situations.sends(a.plan)] if a.plan.replies else []
            with open(os.path.join(at, a.letter, "app.log"), "w", encoding="ascii") as f:
                f.write("\n".join([*text, f"end\t{len(text)}"]) + "\n")
    # As the observer's dump has it: the sessions, its timeline, and last how long its readings of Android's record took.
    timeline = [f"sensor-mode at={WALL - 9000} mode=NORMAL by=start", f"sensor-recordings at={WALL - 9000} list=-", f"sensor-ops-grant at={WALL - 9000} granted=true"]
    put(at, "observer.txt", "\n".join([*lines, *timeline, "sensor-ops-stats op=record_audio readings=9 failed=0 median_us=9 p95_us=9 max_us=9"]) + "\n")
    put(at, "left.txt", "packets 12\nbytes 900\ntool 6\n")
    put(at, "uids.txt", "".join(f"{a.letter} {UIDS[a.letter]}\n" for a in cell.apps))
    if not any(a.played for a in cell.apps):
        put(at, "zero.txt", f"{WALL}\n")
    tracefile.write(os.path.join(at, "engine-0.bin"), Trace(WALL - 5000, 0, sorted(events, key=lambda p: p.us)))
    return at


def put(folder, name, text):
    with open(os.path.join(folder, name), "w", encoding="ascii") as f:
        f.write(text)


class Session(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = folder.name

    def change(self, at, name, *pairs):
        text = study.text(at, name)
        for old, new in pairs:
            self.assertIn(old, text)
            text = text.replace(old, new, 1)
        put(at, name, text)

    def refused(self, at, words):
        with self.assertRaisesRegex(study.StudyError, words):
            study.stands(at)

    def test_every_situation_whole(self):
        for number in situations.SITUATIONS:
            at = played(number, self.folder)
            stood = study.stands(at)
            heard = stood.heard
            self.assertEqual((stood.cell.number, stood.zero, stood.recorders), (number, WALL, {"A"}))
            quiet, record, _ = situations.length(number)
            spoke = sum(y - x for x, y in heard["A"])
            self.assertAlmostEqual(spoke, {12: 59_000, 13: 30_250}.get(number, record * 1000), delta=60, msg=number)
            self.assertAlmostEqual(heard["A"][0][0], WALL + quiet * 1000, delta=100)
            if number == 10:
                self.assertEqual(heard["B"], [])  # it recorded, and was given silence
            shutil.rmtree(at)

    def test_what_the_table_would_refuse_is_void_at_once(self):
        added = lambda *lines: lambda text: "\n".join(lines) + "\n" + text
        other = f"sensor-session n=9 kind=mic key=9 source=mic start={WALL + 3000} end={WALL + 9000} silenced={WALL + 3000}:false candidates=-"
        beside = other.replace(str(WALL + 3000), str(WALL + 70_000)).replace(str(WALL + 9000), str(WALL + 80_000))
        for change, words in (
            (added(other), "2 sessions in Android's list|an app of the phone's own recorded"),
            (added(beside), "an app of the phone's own recorded meanwhile"),
            (added(other.replace(f"end={WALL + 9000}", "end=open")), "a recording still open"),
            (lambda text: text.replace("granted=true", "granted=false"), "without the grant"),
            (lambda text: "\n".join(line for line in text.splitlines() if "sensor-ops-grant" not in line) + "\n", "without the grant"),
        ):
            at = played(7, self.folder)
            put(at, "observer.txt", change(study.text(at, "observer.txt")))
            self.refused(at, words)
            shutil.rmtree(at)
        # Beside a program that keeps no log another's recording cannot be told from its own.
        at = played(15, self.folder)
        put(at, "observer.txt", added(beside)(study.text(at, "observer.txt")))
        self.refused(at, "a recording more than the program's own")
        shutil.rmtree(at)
        # Android gave the recorder silence all along: nobody recorded, and the situation did not happen.
        self.refused(played(8, self.folder, sound="1"), "0 sessions in Android's list, not one")
        # A recording that ends so late that too little quiet was counted after it.
        for late, whole in ((900, True), (1200, False)):
            at = played(15, self.folder)
            self.change(at, "observer.txt", (f"end={WALL + 320_070}", f"end={WALL + 320_070 + late}"))
            if whole:
                study.stands(at)
            else:
                self.refused(at, "28.7 s counted where the edges of 30 s look for quiet: at least 29")
            shutil.rmtree(at)
        # A switch that was taken and did nothing.
        at = played(13, self.folder)
        self.change(at, "A/app.log", (f"i\t{90_300_000}\t41\t1\n", ""), ("end\t", "end\t-"))
        text = study.text(at, "A/app.log").rpartition("end\t-")[0]
        put(at, "A/app.log", text + f"end\t{text.count(chr(10))}\n")
        self.change(at, "observer.txt", (f"|{WALL + 90_250}:true", ""))
        self.refused(at, "the switch for every microphone silenced none within 2 s")
        # The clock set back, or the engine begun afresh, within it.
        at = played(7, self.folder)
        trace = tracefile.read([os.path.join(at, "engine-0.bin")])
        last = trace.events[-1]
        tracefile.write(os.path.join(at, "engine-0.bin"), Trace(trace.wall_start, 0, [*trace.events, tracefile.Marker(last.us, last.wall, tracefile.SET_BACK)]))
        self.refused(at, "began afresh")

    def test_two_that_begin_together(self):
        # B's recording is there first and has the microphone alone until A's: for a moment that is no recording, and for longer both recorded.
        for alone, whole in ((250, True), (350, False)):
            at = played(10, self.folder)
            self.change(at, "B/app.log", ("i\t60120000\t41\t1\n", f"i\t60120000\t41\t0\ni\t{60_020_000 + alone * 1000}\t41\t1\n"))
            text = study.text(at, "B/app.log").rpartition("end\t")[0]
            put(at, "B/app.log", text + f"end\t{text.count(chr(10))}\n")
            if whole:
                self.assertEqual(study.stands(at).recorders, {"A"})
            else:
                # With how long each had it, and how late it asked: a real one of 475 ms was read by that (2026-12-24).
                self.refused(at, r"2 apps recorded with sound: every situation has one \(A 59\.97 s, asked 5 ms late; B 0\.31 s, asked 5 ms late\)")
            shutil.rmtree(at)

    def test_the_other_had_the_sound(self):
        # Android gave the sound to B behind, and silence to A in front: one app recorded, and not the one of the plan.
        at = played(10, self.folder)
        for letter, now in (("A", "1"), ("B", "0")):
            text = study.text(at, f"{letter}/app.log")
            put(at, f"{letter}/app.log", "\n".join(line.rpartition("\t")[0] + "\t" + now if line.startswith("i\t") else line for line in text.splitlines()) + "\n")
        text = study.text(at, "observer.txt")
        put(at, "observer.txt", text.replace(":false ", ":x ").replace(":true ", ":false ").replace(":x ", ":true "))
        self.refused(at, "Android gave the sound to B, not to the plan's recorder")

    def test_beside_the_capture(self):
        # What left the phone and the engine did not count: beside the capture that is "cannot be compared", and the session is void. The log alone lets it stand.
        at = played(1, self.folder)
        path = os.path.join(at, "engine-0.bin")
        whole = tracefile.read([path])
        args = argparse.Namespace(capture=os.devnull, port=["A=1", "B=2"], session=[at])
        for lost, words, line in ((0, "same", None), (50, "A: cannot be compared: ", "void: the engine's count is not the capture's: A: cannot be compared")):
            gone = set(map(id, [e for e in whole.events if not e.down][200 : 200 + lost]))
            tracefile.write(path, Trace(whole.wall_start, 0, [e for e in whole.events if id(e) not in gone]))
            study.stands(at)
            study.label(at, {})
            with mock.patch.object(study.capture, "trace", lambda *_: whole), contextlib.redirect_stdout(io.StringIO()):
                study.set_beside(args)
            with open(os.path.join(at, "session.json"), encoding="utf-8") as f:
                self.assertTrue(json.load(f)["beside"].startswith(words))
            said = [what for *_, what in scoring.ledger([at])]
            self.assertEqual(len(said), int(bool(line)))
            self.assertTrue(not line or said[0].startswith(line))
            os.remove(os.path.join(at, "session.json"))

    def test_a_program_that_was_not_in_play(self):
        for number, letter, words in ((16, "B", "luanti was not in play: it sent in 0%"), (21, "B", "luanti was not in play: it sent in 0%"), (14, "T", "tool was not in play")):
            at = played(number, self.folder)
            trace = tracefile.read([os.path.join(at, "engine-0.bin")])
            tracefile.write(os.path.join(at, "engine-0.bin"), Trace(trace.wall_start, 0, [e for e in trace.events if e.uid != UIDS[letter]]))
            self.refused(at, words)
            shutil.rmtree(at)

    def test_a_fault_of_the_tool_is_no_word_of_androids(self):
        for number in (7, 15):
            at = played(number, self.folder)
            whole = study.text(at, "observer.txt")
            for text in ("", "sensor-not-running\n", whole.rpartition("sensor-ops-stats")[0]):
                put(at, "observer.txt", text)
                self.refused(at, "the observer's list did not come whole")
        # Mumla that did not connect neither records nor sends. One that sent all the time, and is not in the list, is Android's.
        put(at, "observer.txt", "\n".join(line for line in whole.splitlines() if "sensor-session" not in line) + "\n")
        self.refused(at, study.UNLISTED)
        trace = tracefile.read([os.path.join(at, "engine-0.bin")])
        tracefile.write(os.path.join(at, "engine-0.bin"), Trace(trace.wall_start, 0, trace.events[:1]))
        self.refused(at, r"mumla recorded 0 s of 260, and sent in 0% of them")

    def test_a_recording_android_does_not_list(self):
        at = played(12, self.folder)
        whole = study.text(at, "observer.txt")
        for bad, words in (
            (whole.replace(" key=42 ", " key=52 "), study.UNLISTED),
            ("\n".join(line for line in whole.splitlines() if " key=42 " not in line), study.UNLISTED),
            # One that is there and off, or without an end, is not missing: twice missing ends a situation, and is told as a finding of Android's.
            (whole.replace(f"start={WALL + 60_060}", f"start={WALL + 61_100}"), study.OTHERWISE + ": it begins 1080 ms after it there, and ends 40 ms after"),
            (whole.replace(f"end={WALL + 120_070}", "end=open"), "still open when the observer was read"),
        ):
            self.assertNotEqual(bad, whole)
            put(at, "observer.txt", bad)
            self.refused(at, "a recording of A (is|was) " + words)
            with self.assertRaises(study.StudyError) as raised:
                study.stands(at)
            self.assertEqual(study.UNLISTED in str(raised.exception), words == study.UNLISTED)
        # Of a silenced one it is no fault.
        at = played(10, self.folder)
        put(at, "observer.txt", "\n".join(line for line in study.text(at, "observer.txt").splitlines() if ":true" not in line))
        self.assertEqual(study.judged(at)[2]["B"], [])
        # Of another program: Android's list is all there is, and it must hold nearly the whole.
        at = played(15, self.folder)
        self.change(at, "observer.txt", (f"end={WALL + 320_070}", f"end={WALL + 280_000}"))
        self.refused(at, "mumla recorded 220 s of 260, and sent in 100% of them")

    def test_counted_otherwise_than_sent(self):
        at = played(1, self.folder)
        trace = tracefile.read([os.path.join(at, "engine-0.bin")])
        up = [e for e in trace.events if not e.down]
        for lost, whole in ((60, True), (300, False)):  # two seconds of the session's mean, and more
            gone = set(map(id, up[200 : 200 + lost]))
            tracefile.write(os.path.join(at, "engine-0.bin"), Trace(trace.wall_start, 0, [e for e in trace.events if id(e) not in gone]))
            if whole:
                study.stands(at)
            else:
                self.refused(at, f"A was {study.DIFFERS}: 300 of its datagrams")
        tracefile.write(os.path.join(at, "engine-0.bin"), Trace(trace.wall_start, 0, [dataclasses.replace(e, uid=1) for e in trace.events]))
        self.refused(at, study.DIFFERS)
        tracefile.write(os.path.join(at, "engine-0.bin"), Trace(trace.wall_start, 0, trace.events, 1))
        self.refused(at, "dropped 1 packets")

    def test_apps_apart_and_without_a_uid(self):
        self.refused(played(9, self.folder, late=501), "began 501 ms apart")
        at = played(11, self.folder, late=400)
        study.stands(at)
        put(at, "uids.txt", "A 10234\n")
        self.refused(at, "not every app has its UID")

    def test_its_label_and_its_line(self):
        at = played(10, self.folder)
        self.assertEqual(study.main(["label", at, "--by", "engine=e"]), 0)
        with open(os.path.join(at, "session.json"), encoding="utf-8") as f:
            made = json.load(f)
        self.assertEqual((made["cell"], made["uids"], made["by"], made["heard"]["B"]), (10, {"A": 10234, "B": 10235}, {"engine": "e", "sender": "-", "tools": "-"}, []))
        self.assertIn("A/app.log", [f["name"] for f in made["files"]])
        self.assertEqual(made["left"], {"packets": 12, "bytes": 900, "tool": 6})
        bad = played(7, self.folder)
        put(bad, "observer.txt", "\n".join(line for line in study.text(bad, "observer.txt").splitlines() if "sensor-session" not in line) + "\n")
        self.assertEqual(study.main(["label", bad]), 1)
        put(self.folder, "planned", "c10-a34-1\t1\nc07-a34-1\t1\nc09-a34-1\t1\n")
        self.assertEqual(study.main(["close", self.folder, os.path.join(self.folder, "planned"), "the time is up"]), 0)
        self.assertEqual([line[1:] for line in scoring.ledger([at])], [
            ("c10-a34-1", "c10", "study", "whole"), ("c07-a34-1", "c07", "study", f"no label: a recording of A is {study.UNLISTED}"), ("c09-a34-1", "c09", "study", "not played: the time is up")])


class Button(unittest.TestCase):
    SCREEN = """<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0"><node text="Connect to server" class="android.widget.TextView" enabled="true"
        bounds="[0,0][900,100]"><node text="CANCEL" class="android.widget.Button" enabled="true" bounds="[500,900][700,1000]" /><node text="Connect"
        class="android.widget.Button" enabled="true" bounds="[720,900][921,1001]" /></node></hierarchy>"""

    def test_where_it_is(self):
        self.assertEqual(study.button(self.SCREEN, "Connect"), (820, 950))
        self.assertEqual(study.button(self.SCREEN, "Cancel"), (600, 950))
        for screen, label in ((self.SCREEN, "Allow"), (self.SCREEN, "Connect to server"), (self.SCREEN.replace('enabled="true" bounds="[720', 'enabled="false" bounds="[720'), "Connect"),
                              (self.SCREEN.replace("CANCEL", "Connect"), "Connect")):
            self.assertIsNone(study.button(screen, label))
        # The trial of 2026-12-25: a list that is not there was told as an error, and the error's words were tapped.
        for nothing in ("", "ERROR: null root node returned by UiTestAutomationBridge.\n", "<hierarchy>"):
            self.assertIsNone(study.button(nothing, "Connect"))


class Silence(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.proc = folder.name
        self.process(10, 1, "emulator", "-audio", "none")
        self.process(11, 10, "qemu-system-x86_64-headless")
        self.process(12, 1, "firefox")

    def process(self, pid, parent, *words):
        os.makedirs(f"{self.proc}/{pid}/fd")
        put(f"{self.proc}/{pid}", "stat", f"{pid} (a) b) S {parent} 0 0")
        put(f"{self.proc}/{pid}", "cmdline", "\0".join(words) + "\0")

    def stream(self, **of):
        return json.dumps([{"index": 1, "properties": {k.replace("_", "."): v for k, v in of.items()}}])

    def test_quiet(self):
        self.assertIsNone(study.loud(10, self.proc, "[]"))
        # Another program of this computer may record: the maintainer's own call is nobody's business here.
        self.assertIsNone(study.loud(10, self.proc, self.stream(application_process_id="12", application_process_binary="firefox")))
        os.symlink("/dev/snd/pcmC0D0c", f"{self.proc}/12/fd/3")
        self.assertIsNone(study.loud(10, self.proc, "[]"))

    def test_a_stream_of_the_emulators(self):
        self.assertIn("a stream", study.loud(10, self.proc, self.stream(application_process_id="11")))
        self.assertIn("a stream", study.loud(10, self.proc, self.stream(application_name="qemu-system-x86_64")))

    def test_a_sound_device_open(self):
        os.symlink("/dev/snd/pcmC0D0c", f"{self.proc}/11/fd/7")
        self.assertIn("/dev/snd/pcmC0D0c open", study.loud(10, self.proc, "[]"))

    def test_the_wrong_word(self):
        self.process(13, 11, "qemu", "-allow-host-audio")
        self.assertIn("-allow-host-audio", study.loud(10, self.proc, "[]"))

    def test_what_cannot_be_asked_is_no_silence(self):
        with self.assertRaises(OSError):
            study.loud(99, self.proc, "[]")
        with self.assertRaises(ValueError):
            study.loud(10, self.proc, "not json")


if __name__ == "__main__":
    unittest.main()
