# SPDX-License-Identifier: Apache-2.0
"""The phone's list, what it keeps of study 1 as it was, the set made from study 1's, and what became of a session (order.py)."""
import collections
import os
import shutil
import tempfile
import unittest
from unittest import mock

import order
import scoring
import sets
import situations


class List(unittest.TestCase):
    def test_three_rounds(self):
        rows = order.order()
        self.assertEqual(rows, order.order())
        names = [s for _, s in rows]
        self.assertEqual((len(names), len(set(names))), (48, 48))
        # The 39 of study 1's own list for Android 11, but for the tool's situation; and nine more of 10, which its list has not.
        own = {s for s in situations.sessions() if s.split("-")[1] == "a30" and not s.startswith("c14-")}
        self.assertEqual(len(own), 39)
        self.assertEqual(set(names) - own, {f"c10-a30-{k}" for k in range(4, 13)})
        for k in (1, 2, 3):
            part = [s for r, s in rows if r == k]
            count = collections.Counter(int(s[1:3]) for s in part)
            self.assertEqual(count, {n: 4 if n == 10 else 1 for n in (*range(1, 13), 25)})
            self.assertTrue(all(s.endswith(f"-{k}") for s in part if not s.startswith("c10-")))
            # One of the four in each quarter.
            self.assertEqual([sum(s.startswith("c10-") for s in part[q : q + 4]) for q in (0, 4, 8, 12)], [1, 1, 1, 1])


class AsItWas(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.lab = folder.name
        for name in ("shapes", "sensor-log"):
            os.mkdir(os.path.join(self.lab, name))
        want = order.table()
        self.files = [*want["file"], *want["text"]]
        for name in self.files:
            shutil.copy(os.path.join(order.LAB, name), os.path.join(self.lab, name))

    def change(self, name, old, new):
        path = os.path.join(self.lab, name)
        with open(path, encoding="utf-8") as f:
            text = f.read()
        self.assertEqual(text.count(old), 1, old)
        with open(path, "w", encoding="utf-8") as f:
            f.write(text.replace(old, new))

    def test_this_worktree(self):
        self.assertEqual(order.changed(order.LAB), [])
        # The whole of what the plan of the study names, and the sums that study 1's registration has.
        self.assertEqual({os.path.basename(name) for name in order.table()["file"]}, {"kept.py", "rules.py", "counters.py", "tracefile.py", "applog.py", "plans.py", "shapes.py", "scoring.py",
                                                                                     "peer.py", "check.py", "check_ops.py"})
        with open(os.path.join(order.SHAPES, "REGISTRATION.md"), encoding="utf-8") as f:
            text = f.read()
        for one in ("sums", "list"):
            self.assertIn(f"`{order.table()[one]}`", text)

    def test_a_byte_of_a_file(self):
        for name in order.table()["file"]:
            with open(os.path.join(self.lab, name), "a", encoding="utf-8") as f:
                f.write("\n")
            self.assertEqual(order.changed(self.lab), [f"{name} is not study 1's"])
            shutil.copy(os.path.join(order.LAB, name), os.path.join(self.lab, name))

    def test_the_text_of_the_functions(self):
        # What they are, what they call, and the numbers these go by.
        for name, old, new in (
            ("shapes/study.py", "if len(recorders) != 1:", "if len(recorders) > 2:"),
            ("shapes/study.py", "GLIMPSE_MS = 300", "GLIMPSE_MS = 600"),
            ("shapes/study.py", "if left * 100 > due + log.refused:", "if left * 50 > due + log.refused:"),
            ("shapes/study.py", "@functools.cache\n", ""),
            ("shapes/naming.py", "return ALONE\n", "return WITH\n"),
            ("shapes/naming.py", '"1": 1000,', '"1": 1001,'),
            ("shapes/naming.py", "# A second after its end the record holds it (BH3's readings at the close).", "# Later."),
        ):
            shutil.copy(os.path.join(order.LAB, name), os.path.join(self.lab, name))
            self.change(name, old, new)
            self.assertEqual([words.split(":")[0] for words in order.changed(self.lab)], [name], old)
            shutil.copy(os.path.join(order.LAB, name), os.path.join(self.lab, name))
        # Elsewhere in the two files study 1's code may go on.
        self.change("shapes/naming.py", 'say(f"\\nGiven up: {len(given_up)}.")', 'say(f"\\nThose given up: {len(given_up)}.")')
        self.change("shapes/study.py", '"""The process and all that came of it."""', '"""A process and all that came of it."""')
        self.assertEqual(order.changed(self.lab), [])


class Freeze(unittest.TestCase):
    """The set made from a study 1 of this test's own: its tools as they are here, its sessions with the kept minute of speech."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.at = folder.name
        self.study = os.path.join(self.at, "study1")
        frozen = os.path.join(self.study, "frozen")
        # Its list: one that nobody speaks in, then the first conversation, of another version of Android.
        rows = [sets.Row(i, 0, 0, s, s[:3], 1, 200, sets.whole({"android": s[5:7]})) for i, s in enumerate(("c03-a34-1", "c10-a34-1", "c10-a30-1", "c01-a30-1"))]
        sets.write(self.study, "study", rows, {"sessions": len(rows)})
        shutil.copytree(order.SHAPES, os.path.join(frozen, "shapes"), ignore=shutil.ignore_patterns("test*", "standins*", "__pycache__", "engine-tie", "phone"))
        shutil.copytree(os.path.join(order.LAB, "sensor-log"), os.path.join(frozen, "sensor-log"), ignore=shutil.ignore_patterns("__pycache__", "*.sh", "*.tsv", "*.gradle", "peer.py"))
        for s in ("c01-a30-1", "c03-a30-1", "c05-a30-1", "c10-a30-1", "c10-a30-2", "c10-a30-3", "c10-a34-1"):
            situations.write(os.path.join(frozen, "sessions"), situations.make(s))
        order.put(frozen, "SUMS", "".join(f"{value}  {name}\n" for name, value in order.sums(frozen).items()))
        # Of its sum and of the builds other tests ask; the encoder's place is taken by the kept minute.
        table, make = order.table(), order.make
        self.patch("table", lambda: {**table, "sums": order.digest_of(os.path.join(frozen, "SUMS")), "list": order.digest_of(os.path.join(self.study, sets.LIST))})
        self.patch("builds", lambda *_: ["sender=s", "engine=e"])
        self.asked = []
        self.patch("make", lambda python, folder, names: self.asked.append(names) or make(python, folder, names, "--kept"))
        self.frozen = frozen

    def patch(self, name, other):
        patcher = mock.patch.object(order, name, other)
        patcher.start()
        self.addCleanup(patcher.stop)

    def freeze(self, trial=True):
        folder = os.path.join(self.at, "set")
        shutil.rmtree(folder, ignore_errors=True)
        order.freeze(folder, self.study, trial)
        return folder

    def test_a_trial(self):
        folder = self.freeze()
        facts, rows = order.read(folder)
        self.assertEqual((facts["trial"], rows), ("yes", [("c01-a30-1", 180), ("c03-a30-1", 180), ("c05-a30-1", 360), ("c10-a30-1", 180), ("c10-a30-2", 180), ("c10-a30-3", 180)]))
        self.assertEqual(sorted({name.split(".")[0] for name in os.listdir(os.path.join(folder, "frozen", "sessions"))}), [s for s, _ in rows])
        for name in os.listdir(os.path.join(folder, "frozen", "sessions")):
            self.assertEqual(order.digest_of(os.path.join(folder, "frozen", "sessions", name)), order.digest_of(os.path.join(self.frozen, "sessions", name)))
        for name in ("shapes/phone/run.sh", "shapes/phone/study1.tsv", "shapes/study.py", "sensor-log/check_ops.py", "phone-lib.sh", "phone-checks.py", "device.py", "made.txt", "commit.txt", "list.tsv"):
            self.assertTrue(os.path.exists(os.path.join(folder, "frozen", name)), name)
        self.assertFalse(os.path.exists(os.path.join(folder, "frozen", "shapes", "phone", "standins")))
        self.assertTrue(os.access(os.path.join(folder, "frozen", "shapes", "phone", "run.sh"), os.X_OK))
        self.assertEqual(order.differing(folder), [])
        with open(os.path.join(folder, "frozen", "shapes", "applog.py"), "a", encoding="utf-8") as f:
            f.write("#\n")
        self.assertEqual(order.differing(folder), ["shapes/applog.py"])
        with self.assertRaisesRegex(order.SetError, "one set, one make"):
            order.freeze(folder, self.study, True)

    def test_the_nine_more(self):
        self.patch("order", lambda: [(1, s) for s in ("c10-a30-1", "c10-a30-4", "c10-a30-12")])
        folder = self.freeze(trial=False) if not self.dirty() else None
        if folder is None:  # a worktree in the making: the same but for the word that asks whether it is one
            with mock.patch.object(order, "SHARED", ()), mock.patch.object(order.subprocess, "run", self.clean):
                folder = self.freeze(trial=False)
        self.assertEqual({name.split(".")[0] for name in os.listdir(os.path.join(folder, "frozen", "sessions"))}, {"c10-a30-1", "c10-a30-4", "c10-a30-12"})
        want = situations.make("c10-a30-4")
        self.assertEqual(situations.read(os.path.join(folder, "frozen", "sessions", "c10-a30-4.cell")).text(), want.text())
        self.assertEqual(self.asked, [["c10-a34-1"], ["c10-a30-12"], ["c10-a30-4"]])
        # An encoder that makes study 1's first conversation otherwise makes another nine: refused, and nothing is left. It is in no list of the phone's, and is asked for this alone.
        with open(os.path.join(self.frozen, "sessions", "c10-a34-1.A.plan"), "a", encoding="ascii") as f:
            f.write("\n")
        order.put(self.frozen, "SUMS", "".join(f"{value}  {name}\n" for name, value in order.sums(self.frozen).items()))
        with mock.patch.object(order.subprocess, "run", self.clean), self.assertRaisesRegex(order.SetError, "c10-a34-1.A.plan does not come out as study 1 had it"):
            self.freeze(trial=False)
        self.assertFalse(os.path.exists(os.path.join(self.at, "set")))

    def test_a_file_that_was_changed(self):
        with open(os.path.join(self.frozen, "sessions", "c10-a30-1.A.plan"), "a", encoding="ascii") as f:
            f.write("\n")
        with self.assertRaisesRegex(order.SetError, "c10-a30-1.A.plan of study 1's set is not the one its SUMS name"):
            self.freeze()

    @staticmethod
    def clean(words, *args, run=order.subprocess.run, **more):
        out = run(words, *args, **more)
        if "status" in words:
            out.stdout = ""
        return out

    @staticmethod
    def dirty():
        return bool(order.subprocess.run(["git", "-C", order.ROOT, "status", "--porcelain", "--", "lab/shapes"], capture_output=True, text=True).stdout)

    def test_what_it_refuses(self):
        was = order.table()
        for one in ("sums", "list"):
            with mock.patch.object(order, "table", lambda one=one: {**was, one: "0" * 64}), self.assertRaisesRegex(order.SetError, "not study 1's registered set"):
                self.freeze()

    def test_a_session_that_study_1_has_not(self):
        self.patch("TRIAL", ("c01-a30-1", "c02-a30-1"))
        with self.assertRaisesRegex(order.SetError, "study 1's set has no c02-a30-1"):
            self.freeze()


class Builds(unittest.TestCase):
    def test_which_are_taken(self):
        with tempfile.TemporaryDirectory() as root:
            for name in ("build/shapes-phone", "build/shapes-recorder-phone", "lab/shapes-recorder", "made"):
                os.makedirs(os.path.join(root, name))
            advanced, recorder = os.path.join(root, "build/shapes-phone"), os.path.join(root, "build/shapes-recorder-phone")
            # In the reader's place one that takes the file at its word.
            order.put(os.path.join(root, "lab/shapes-recorder"), "named.py", "import sys\nprint(sys.argv[1], open(sys.argv[1]).read().strip())\n")
            order.put(advanced, "advanced-lab.apk", "advanced\n")
            right = [f"commit {order.ENGINE}", "dirty no", f"apk_sha256 {order.digest(b'advanced' + bytes([10]))}", "lab_trace yes", "lab_package yes"]

            def made(record=right, words=f"phone {order.MODEL}", dirty="no", trial=False):
                order.put(advanced, "advanced-lab.apk.built-from", "\n".join(record) + "\n")
                lines = ["commit x", f"dirty {dirty}"]
                for one in "ab":
                    order.put(recorder, f"recorder-{one}.apk", words + "\n")
                    lines.append(f"sha256 recorder-{one}.apk {order.digest(words.encode() + bytes([10]))}")
                order.put(recorder, "built-from", "\n".join(lines) + "\n")
                return order.builds(root, os.path.join(root, "made"), trial)

            self.assertEqual([line.split("=")[0] for line in made()], ["sender", "engine"])
            made(dirty="yes", trial=True)
            for more in ({"record": [line.replace("e37c", "e37d") for line in right]}, {"record": [line for line in right if "package" not in line]}, {"record": [line.replace("sha256 ", "sha256 0") for line in right]},
                         {"words": "emulator"}, {"words": "phone SM-A999X"}, {"dirty": "yes"}):
                with self.assertRaises(order.SetError, msg=str(more)):
                    made(**more)


class Became(unittest.TestCase):
    def became(self, *lines, gone=False):
        """What became of c01-a30-1 after these words of the ledger, a run each where a line begins with "|". `gone`: of a whole one no folder is there."""
        with tempfile.TemporaryDirectory() as folder:
            run = 0
            for line in lines:
                run += line.startswith("|")
                at = os.path.join(folder, "runs", f"a40-{run}", "sessions", "c01-a30-1")
                scoring.write_ledger(at, "c01-a30-1", "c01", "study", line.lstrip("|"))
                if line.endswith("whole") and not gone:
                    os.makedirs(at)
                    order.put(at, "session.json", "{}")
            state = order.became(folder, [("c01-a30-1", 180), ("c02-a30-1", 180)])
        self.assertEqual(state["c02-a30-1"], ("missing", 0, 0))
        return state["c01-a30-1"]

    def test_tries_and_what_is_none(self):
        off, void = "interrupted: adb was away", "not kept: 2 apps recorded with sound"
        self.assertEqual(self.became(void, off, "|not begun: A did not begin", off, void), ("missing", 2, 3))
        self.assertEqual(self.became(off, void, "|whole")[0], "kept")
        self.assertEqual(self.became(void, off, off, void, "|" + void), ("given up", f"3 tries, the last: {void}"))
        self.assertEqual(self.became(off, off, void, off, off, "not begun: x"), ("given up", "broken off 5 times, the last: not begun: x"))
        # One that was told whole and whose folder is not there is played again.
        self.assertEqual(self.became(void, "whole", gone=True), ("missing", 1, 0))
        # What was given up is not kept by a try that should not have been.
        self.assertEqual(self.became(void, void, void, "whole")[0], "given up")

    def test_a_situation_ends(self):
        # As in study 1: twice missing from Android's list, in whichever of its sessions, and what is left of the situation is given up; what was kept of it stays, and the others go on.
        void, names = "not kept: a recording of A is not in Android's list of recordings", ["c01-a30-1", "c01-a30-2", "c01-a30-3", "c02-a30-1"]
        with tempfile.TemporaryDirectory() as folder:
            at = lambda name: os.path.join(folder, "runs", "a40-1", "sessions", name)
            tell = lambda name, words: scoring.write_ledger(at(name), name, name[:3], "study", words)
            os.makedirs(at("c01-a30-3"))
            order.put(at("c01-a30-3"), "session.json", "{}")
            tell("c01-a30-3", "whole")
            tell("c01-a30-1", void)
            state = lambda: {name: what[0] for name, what in order.became(folder, [(name, 180) for name in names]).items()}
            self.assertEqual(state(), {"c01-a30-1": "missing", "c01-a30-2": "missing", "c01-a30-3": "kept", "c02-a30-1": "missing"})
            tell("c01-a30-2", void)
            self.assertEqual(state(), {"c01-a30-1": "given up", "c01-a30-2": "given up", "c01-a30-3": "kept", "c02-a30-1": "missing"})


if __name__ == "__main__":
    unittest.main()
