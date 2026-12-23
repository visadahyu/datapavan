# SPDX-License-Identifier: Apache-2.0
"""What the study asks of a session (study.py), on sessions played by arithmetic; and the check that an emulator hears nothing, on processes made up."""
import dataclasses
import json
import os
import shutil
import tempfile
import unittest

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
    events, lines, key = [], [], 40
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
            own += [f"o\t{us + 20_000}\t{key}", f"i\t{us + 120_000}\t{key}\t{silent}", f"c\t{us + lasts + 30_000}\t{key}", f"n\t{key}\t{lasts // 1000 * 32}"]
            begun, closed = WALL + shift + us // 1000 + 60, WALL + shift + (us + lasts) // 1000 + 70
            lines.append(f"sensor-session n={key} kind=mic key={key} source=mic start={begun} end={closed} silenced={begun}:{'false' if silent == '0' else 'true'} candidates=-")
        if a.played:
            os.makedirs(os.path.join(at, a.letter))
            text = ["shapes-log\t1", f"session\t{a.plan.session}", f"plan\t{a.plan.sha256()}", "family\tshell", f"clock\t{WALL + shift}\t1", "clock\t2\t2"] + ["w\t0\t0\t1\t0"] * 2
            text += [f"m\t{us}\t{size}" for us, size in marks] + [f"s\t{us}\t{i}" for us, i in log.sent] + own
            text += [f"r\t{us}\tu\t{size}" for us, size in situations.sends(a.plan)] if a.plan.replies else []
            with open(os.path.join(at, a.letter, "app.log"), "w", encoding="ascii") as f:
                f.write("\n".join([*text, f"end\t{len(text)}"]) + "\n")
    put(at, "observer.txt", "\n".join(["sensor-mode at=1 mode=normal by=start", *lines]) + "\n")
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
        with self.assertRaisesRegex(ValueError, words):
            study.judged(at)

    def test_every_situation_whole(self):
        for number in situations.SITUATIONS:
            at = played(number, self.folder)
            cell, zero, heard = study.judged(at)
            self.assertEqual((cell.number, zero), (number, WALL))
            quiet, record, _ = situations.length(number)
            spoke = sum(y - x for x, y in heard["A"])
            self.assertAlmostEqual(spoke, (record - (number == 12)) * 1000, delta=50, msg=number)
            self.assertAlmostEqual(heard["A"][0][0], WALL + quiet * 1000, delta=100)
            if number == 10:
                self.assertEqual(heard["B"], [])  # it recorded, and was given silence
            shutil.rmtree(at)

    def test_what_android_gives_is_told_and_no_fault(self):
        # A silenced where sound was meant: the session is whole, and the truth is that nobody heard.
        _, _, heard = study.judged(played(8, self.folder, sound="1"))
        self.assertEqual(heard, {"A": []})

    def test_a_recording_android_does_not_list(self):
        at = played(12, self.folder)
        whole = study.text(at, "observer.txt")
        for bad in (whole.replace(" key=42 ", " key=52 "), "\n".join(whole.splitlines()[:-1]), whole.replace(f"start={WALL + 60_060}", f"start={WALL + 61_100}")):
            self.assertNotEqual(bad, whole)
            put(at, "observer.txt", bad)
            self.refused(at, "a recording of A is " + study.UNLISTED)
        # Of a silenced one it is no fault.
        at = played(10, self.folder)
        put(at, "observer.txt", "\n".join(line for line in study.text(at, "observer.txt").splitlines() if ":true" not in line))
        self.assertEqual(study.judged(at)[2]["B"], [])
        # Of another program: Android's list is all there is, and it must hold nearly the whole.
        at = played(15, self.folder)
        self.change(at, "observer.txt", (f"end={WALL + 320_070}", f"end={WALL + 280_000}"))
        self.refused(at, study.UNLISTED)

    def test_counted_otherwise_than_sent(self):
        at = played(1, self.folder)
        trace = tracefile.read([os.path.join(at, "engine-0.bin")])
        up = [e for e in trace.events if not e.down]
        for lost, whole in ((60, True), (300, False)):  # two seconds of the session's mean, and more
            gone = set(map(id, up[200 : 200 + lost]))
            tracefile.write(os.path.join(at, "engine-0.bin"), Trace(trace.wall_start, 0, [e for e in trace.events if id(e) not in gone]))
            if whole:
                study.judged(at)
            else:
                self.refused(at, f"A was {study.DIFFERS}: 300 of its datagrams")
        tracefile.write(os.path.join(at, "engine-0.bin"), Trace(trace.wall_start, 0, [dataclasses.replace(e, uid=1) for e in trace.events]))
        self.refused(at, study.DIFFERS)
        tracefile.write(os.path.join(at, "engine-0.bin"), Trace(trace.wall_start, 0, trace.events, 1))
        self.refused(at, "dropped 1 packets")

    def test_apps_apart_and_without_a_uid(self):
        self.refused(played(9, self.folder, late=501), "began 501 ms apart")
        at = played(11, self.folder, late=400)
        study.judged(at)
        put(at, "uids.txt", "A 10234\n")
        self.refused(at, "not every app has its UID")

    def test_its_label_and_its_line(self):
        at = played(10, self.folder)
        self.assertEqual(study.main(["label", at, "--by", "engine=e"]), 0)
        with open(os.path.join(at, "session.json"), encoding="utf-8") as f:
            made = json.load(f)
        self.assertEqual((made["cell"], made["uids"], made["by"], made["heard"]["B"]), (10, {"A": 10234, "B": 10235}, {"engine": "e", "sender": "-", "tools": "-"}, []))
        self.assertIn("A/app.log", [f["name"] for f in made["files"]])
        bad = played(7, self.folder)
        put(bad, "observer.txt", "")
        self.assertEqual(study.main(["label", bad]), 1)
        put(self.folder, "planned", "c10-a34-1\t1\nc07-a34-1\t1\nc09-a34-1\t1\n")
        self.assertEqual(study.main(["close", self.folder, os.path.join(self.folder, "planned"), "the time is up"]), 0)
        self.assertEqual([line[1:] for line in scoring.ledger([at])], [
            ("c10-a34-1", "c10", "study", "whole"), ("c07-a34-1", "c07", "study", f"no label: a recording of A is {study.UNLISTED}"), ("c09-a34-1", "c09", "study", "not played: the time is up")])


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
