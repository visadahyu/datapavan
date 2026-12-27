# SPDX-License-Identifier: Apache-2.0
"""The second witness, a session's label, and the table beside study 1's (study_phone.py), on sessions made by arithmetic."""
import json
import os
import shutil
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "standins"))
import made  # noqa: E402
import naming  # noqa: E402
import order  # noqa: E402
import scoring  # noqa: E402
import situations  # noqa: E402
import study  # noqa: E402
import study_phone  # noqa: E402
import tracefile  # noqa: E402

ZERO = 1_800_000_000_000


def session(name, folder, first=made.FIRST_MS, others=(), at=None, **peer):
    """A session's folder as run.sh leaves it. `first`: B's recording begins so many ms before A's; `peer`: how the peer's count of A differs."""
    cell = situations.make(name)
    at = os.path.join(folder, at or name)
    situations.write(at, cell)
    packets, recordings = [], []
    for a in cell.apps:
        text, mine, own = made.played(a.plan, a.letter, ZERO, a.sound, first)
        packets += mine
        recordings += [(a.letter, *r) for r in own]
        made.write(os.path.join(at, a.letter, "app.log"), text)
        made.write(os.path.join(at, a.letter, "peer.txt"), made.peers_word(a.plan, **(peer if a.letter == "A" else {})))
    made.write(os.path.join(at, "observer.txt"), made.observer(recordings, ZERO - 9000, others))
    made.write(os.path.join(at, "uids.txt"), "".join(f"{a.letter} {made.UIDS[a.letter]}\n" for a in cell.apps))
    made.write(os.path.join(at, "others.txt"), "packets 12\n")
    began = ZERO - 5000
    tracefile.write(os.path.join(at, "engine-0.bin"), tracefile.Trace(began, 1, [tracefile.Packet((ZERO - began) * 1000 + p.us, p.wall, p.flow, p.uid, p.down, p.payload, p.wire, p.protocol)
                                                                              for p in sorted(packets, key=lambda p: p.us)]))
    return at


class Case(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = folder.name


class Witness(Case):
    def judged(self, name, **peer):
        at = session(name, self.folder, **peer)
        try:
            return study_phone.judged(at)[1]
        finally:
            shutil.rmtree(at)

    def refused(self, words, name, **peer):
        with self.assertRaisesRegex(study.StudyError, words) as raised:
            self.judged(name, **peer)
        return str(raised.exception)

    def test_every_situation_borne_out(self):
        for number in order.SITUATIONS:
            totals = self.judged(situations.name(number, "30", 1))
            for channels in totals.values():
                for n, size, m, got in channels.values():
                    self.assertEqual((n, size), (m, got))

    def test_the_air(self):
        # Of 3,060 datagrams: a loss of 5 % is told; one in ten may be lost and no more.
        n, size, m, got = self.judged("c01-a30-1", lost=153)["A"]["u"]
        self.assertEqual((n, n - m), (3060, 153))
        self.assertLess(got, size)
        self.judged("c01-a30-1", lost=306)
        said = self.refused(r"A: 307 of its 3060 datagrams, 10\.0%, were lost on the air", "c01-a30-1", lost=307)
        said = self.refused(r"A: 337 of its 3060 datagrams, 11\.0%, were lost on the air: at least 9 in ten must come", "c01-a30-1", lost=337)
        # That is the air's, and no miscount: it does not go towards the study's end.
        self.assertNotIn(study.DIFFERS, said)

    def test_never_more_than_were_sent(self):
        self.assertIn(study.DIFFERS, self.refused("the peer counted otherwise than sent: 3061 datagrams of ", "c01-a30-1", more=1))
        at = session("c01-a30-1", self.folder)
        # As many as were sent, and a byte more, or less.
        for change in (1, -1):
            text = study.text(at, "A/peer.txt")
            received, _, rest = text.partition("\n")
            kind, channel, n, size = received.split()
            made.write(os.path.join(at, "A/peer.txt"), f"{kind} {channel} {n} {int(size) + change}\n{rest}")
            with self.assertRaisesRegex(study.StudyError, study_phone.WITNESS):
                study_phone.judged(at)
            made.write(os.path.join(at, "A/peer.txt"), text)

    def test_a_connection_to_the_last_byte(self):
        for name, channel in (("c03-a30-1", "s"), ("c04-a30-1", "s")):
            at = session(name, self.folder)
            text = study.text(at, "A/peer.txt")
            size = study_phone.came(text)[channel][1]
            for other in (size - 1, size + 1):
                made.write(os.path.join(at, "A/peer.txt"), text.replace(f" {size}\n", f" {other}\n"))
                with self.assertRaisesRegex(study.StudyError, f"the peer counted otherwise than sent: A's connection s brought {other} bytes of {size}"):
                    study_phone.judged(at)
            # Nothing of it came at all; and a channel that the log knows nothing of.
            made.write(os.path.join(at, "A/peer.txt"), "late 0\nsends 0\n")
            self.assertRaises(study.StudyError, study_phone.judged, at)
        at = session("c07-a30-1", self.folder)
        made.write(os.path.join(at, "A/peer.txt"), "received t 1 10\nlate 0\nsends 0\n")
        self.assertRaises(study.StudyError, study_phone.judged, at)

    def test_study_1s_judge_is_asked_first(self):
        at = session("c01-a30-1", self.folder)
        made.write(os.path.join(at, "observer.txt"), study.text(at, "observer.txt").replace("granted=true", "granted=false"))
        with self.assertRaisesRegex(study.StudyError, "without the grant"):
            study_phone.judged(at)


class Label(Case):
    def test_its_label(self):
        at = session("c10-a30-4", self.folder, lost=100)
        self.assertEqual(study_phone.main(["label", at, "--by", "engine=e"]), 0)
        p, made_ = study_phone.load(at)
        self.assertEqual((made_["format"], made_["session"], made_["by"], made_["others"], made_["came"]["A"]["u"][0] - made_["came"]["A"]["u"][2]),
                         ("study phone 1", "c10-a30-4", {"engine": "e", "sender": "-", "tools": "-"}, 12, 100))
        self.assertEqual(p.recorders, {"A"})
        self.assertEqual(scoring.ledger([at])[0][1:], ("c10-a30-4", "c10", "study", "whole"))
        # What was kept is what is read.
        for name in ("B/peer.txt", "others.txt", "observer.txt"):
            path = os.path.join(at, name)
            text = study.text(at, name)
            made.write(path, text + "late 1\n")
            with self.assertRaises(ValueError):
                study_phone.load(at)
            made.write(path, text)
        study_phone.load(at)


class Table(Case):
    def setUp(self):
        super().setUp()
        self.set, self.run = os.path.join(self.folder, "set"), os.path.join(self.folder, "set", "runs", "a40-1")
        os.makedirs(os.path.join(self.set, "frozen"))
        made.write(os.path.join(self.run, "how"), "ROOM=empty\nBUILD=x\n")

    def listed(self, *names, trial=False):
        path = os.path.join(self.set, "frozen", order.LIST)
        if os.path.exists(path):
            os.remove(path)
        order.write_list(path, [(1, name) for name in names], trial)

    def play(self, name, **more):
        at = session(name, os.path.join(self.run, "sessions"), **more)
        self.assertEqual(study_phone.main(["label", at]), 0)
        return at

    def told(self, emulators=()):
        out = []
        study_phone.tell(self.set, emulators, out.append)
        return "\n".join(out)

    def there(self, name, **more):
        at = session(name, os.path.join(self.folder, "there"), **more)
        return at, naming.read(at)

    def test_beside_the_emulators(self):
        names = ["c06-a30-1", "c06-a30-2", "c10-a30-1", "c10-a30-2"]
        self.listed(*names)
        self.play(names[0])
        self.play(names[1], others=[f"sensor-ops-change at={ZERO - 8000} prev=- op=record_audio app=other1 uid=- mode=0 running=true fg={ZERO - 8100}:9 bg=- states=200:{ZERO - 8100}:9 parts=200/1/0:{ZERO - 8100}:9"])
        self.play(names[2])
        self.play(names[3], first=-25, lost=60)
        text = self.told([self.there("c06-a30-1"), self.there("c06-a30-2"), self.there("c10-a30-1"), self.there("c10-a30-2")])
        # The phone's row, and the emulators' below it.
        self.assertIn("| 6 | A sends 15 bytes a second, as the text of speech | phone, 2 | A | – |", text)
        self.assertRegex(text, r"\| 10 \| .* \| phone, 2 \|.*\| A\*\*B\*\* 1, A 1 \|\n\| \| \| emulators, 2 \|.*\| A\*\*B\*\* \|\n")
        # Of the 26 cells two differ, each told with its numbers: the record names another app of the phone's, and its sessions of 10 disagree.
        self.assertIn("Of 26 cells, a situation by a way each, 24 are as on the emulators", text)
        self.assertIn("- 6, record: its sessions disagree here: ", text)
        self.assertRegex(text, r"- 10, record: its sessions disagree here: A(\*\*B\*\*)? 1, A(\*\*B\*\*)? 1 here, A\*\*B\*\* there")
        self.assertIn("- c06-a30-2, record: A**+**, foretold A", text)
        self.assertIn("Another app of the phone stood in Android's record as using the microphone in 1 sessions: c06-a30-2 (before it began).", text)
        # Who began first, by both, and the reading at A's open.
        self.assertIn("- c10-a30-1: first by the logs: B by 19 ms; by Android's list: B by 19 ms; at A's open read=1 ms after, running=2; the record left A**B**", text)
        self.assertIn("- c10-a30-2: first by the logs: A by 25 ms; by Android's list: A by 25 ms; at A's open read=1 ms after, running=1; the record left A", text)
        self.assertIn(", 60 were lost on the air, in 1 sessions: c10-a30-2 A 60 of 3060.", text)
        self.assertIn("The engine carried 48 packets of the phone's other apps meanwhile, from 12 to 12 a session.", text)
        self.assertIn("The room, by the maintainer's word before each run: empty in 1.", text)

    def test_as_on_the_emulators(self):
        # Only where all of a cell's sessions here and there were kept, and named the same.
        for here, there, due, words in ((["A"] * 3, ["A"] * 3, 3, ""), (["A"] * 2, ["A"] * 3, 3, "only 2 of 3 kept here"), (["A"] * 3, ["–"] * 3, 3, "another outcome"), (["A", "A", "–"], ["A"] * 3, 3, "its sessions disagree here"),
                                        (["A"] * 3, ["A", "–", "A"], 3, "its sessions disagree there"), (["A", "–"], ["A", "–"], 2, "its sessions disagree here, and there"), (["A**B**"] * 3, ["A**+**"] * 3, 3, "another outcome"),
                                        ([], ["A"], 3, "none kept here"), (["A"], [], 1, "none kept there")):
            self.assertEqual(study_phone.verdict(here, there, due), words)

    def test_every_try_is_told(self):
        self.listed("c10-a30-1", "c10-a30-2", "c07-a30-1")
        self.play("c10-a30-1")
        lost = session("c10-a30-2", os.path.join(self.run, "sessions"), lost=400)
        os.makedirs(os.path.join(self.run, "broken"))
        for time in ("100000", "100500", "101000"):
            shutil.copytree(lost, os.path.join(self.run, "broken", f"c10-a30-2-{time}"))
            scoring.write_ledger(lost, "c10-a30-2", "c10", "study", "not kept: A: 400 of its 3060 datagrams, 13.1%, were lost on the air")
        for _ in range(5):
            scoring.write_ledger(lost, "c07-a30-1", "c07", "study", "interrupted: another screen was in front")
        shutil.rmtree(lost)
        text = self.told()
        self.assertIn("Kept 1 of 3; 3 tries void; 5 broken off for no fault of theirs, and no tries; given up 2.", text)
        self.assertEqual(text.count("- void, c10-a30-2: not kept: A: 400 of its 3060 datagrams"), 3)
        self.assertIn("  - what was named in c10-a30-2-100500, in no number above: as foretold. first by the logs: B by 19 ms", text)
        self.assertEqual(text.count("- c07-a30-1: interrupted: another screen was in front"), 5)
        self.assertIn("- given up, c07-a30-1: broken off 5 times, the last: interrupted: another screen was in front", text)
        self.assertIn("- 7, any: none kept here", text)

    def test_refused_while_one_is_missing(self):
        self.listed("c01-a30-1", "c07-a30-1")
        self.play("c01-a30-1")
        # By the set's own copy alone; here in its place this one.
        os.makedirs(os.path.join(self.set, "frozen", "shapes"))
        os.symlink(HERE, os.path.join(self.set, "frozen", "shapes", "phone"))
        import contextlib
        import io
        said = io.StringIO()
        with contextlib.redirect_stdout(said):
            self.assertEqual(study_phone.main(["table", self.set, "--study", self.folder]), 1)
        self.assertIn("no table before the last session is in; missing: c07-a30-1", said.getvalue())
        os.remove(os.path.join(self.set, "frozen", "shapes", "phone"))
        with contextlib.redirect_stdout(said):
            self.assertEqual(study_phone.main(["table", self.set, "--study", self.folder]), 1)
        self.assertIn("the table is made by the set's own copy", said.getvalue())


class SameReading(Case):
    def test_the_filter_changes_no_reading(self):
        """What the runner lets through of the observer's dump gives the same names by every way as the dump does whole."""
        import reads

        for name in ("c10-a30-1", "c08-a30-1", "c12-a30-2"):
            at = session(name, self.folder)
            before = naming.read(at)
            made.write(os.path.join(at, "observer.txt"), "\n".join(reads.observer(study.text(at, "observer.txt"))) + "\n")
            after = naming.read(at)
            self.assertEqual(naming.named(before.heard, before.session), naming.named(after.heard, after.session))
            self.assertEqual(json.dumps(before.truth), json.dumps(after.truth))


if __name__ == "__main__":
    unittest.main()
