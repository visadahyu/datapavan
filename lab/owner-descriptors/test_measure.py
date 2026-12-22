#!/usr/bin/env python3
"""measure.py against a made-up Android, no emulator: what it says of one that loses a descriptor at each question, none
or two; and that it judges nothing where a count, a reading, a process or the limit itself was lost.

    python3 -I lab/owner-descriptors/test_measure.py
"""
import contextlib
import importlib.util
import io
import json
import os
import re
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SPEC = importlib.util.spec_from_file_location("measure", os.path.join(HERE, "measure.py"))
measure = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(measure)


class Follower:
    def terminate(self):
        pass


class Phone:
    """An Android that answers the commands measure.py gives, with a clock of its own that only its waits move."""

    def __init__(self, **how):
        self.sdk, self.type, self.root, self.each = "29", "userdebug", True, 1
        # Of the limit: when system_server starts again, "itself" (after this many seconds at the limit), "used" or None.
        self.ends, self.boots_again = "itself", 12
        self.speed, self.lose_count, self.lose_fds, self.sockets_too, self.answers = 1.0, False, None, True, True
        self.log_lines, self.always_on_works, self.dies_at, self.installs = True, True, None, True
        self.__dict__.update(how)
        self.now, self.pid, self.boot, self.base = 0.0, 1955, 3, 700
        self.asked_by_engine, self.flood, self.lost, self.up, self.always_on = 0, None, 0, False, False
        self.at_limit = self.log = None

    # The clock, and what happens as it moves.
    def clock(self):
        return self.now

    def sleep(self, seconds):
        until = self.now + seconds
        while self.now < until:
            self.now += 0.25
            self.turn()

    def turn(self):
        if self.up and self.now % 5 == 0:
            self.question(1)
            self.asked_by_engine += 1
        run = self.flood
        if run and not run["done"]:
            due = min(run["of"], int((self.now - run["began"]) * run["rate"] * self.speed))
            self.question(due - run["asked"])
            for thousand in range(run["asked"] // 1000 + 1, due // 1000 + 1):
                self.say("OwnerFlood: kind %s of %d per-second %d asked %d named 0 none %d refused 0 ms 1 done false "
                         "since-start %d here %d" % (run["kind"], run["of"], run["rate"], thousand * 1000, thousand * 1000,
                                                     thousand * 1000, thousand * 1000 + self.asked_by_engine))
            run["asked"] = due
            run["done"] = due == run["of"]
            run["ms"] = int((self.now - run["began"]) * 1000)
        if self.at_limit is not None and self.ends == "itself" and self.now - self.at_limit > self.boots_again:
            self.restart()
        if self.dies_at is not None and self.now > self.dies_at:
            self.dies_at = None
            self.restart()

    def say(self, line):
        if self.log and self.log_lines:
            with open(self.log, "a", encoding="utf-8") as file:
                file.write("  %.3f  1  2 I %s\n" % (1797938000 + self.now, line))

    def question(self, times):
        self.lost += times * self.each
        if self.base + self.lost >= measure.LIMIT:
            self.lost = measure.LIMIT - self.base
            if self.at_limit is None:
                self.at_limit = self.now
            self.say("InetDiagMessage: android.system.ErrnoException: socket failed: EMFILE (Too many open files)")
            self.say("am_crash: [0,2102,com.google.android.gms.persistent,1,x]")

    def restart(self):
        self.pid, self.boot, self.lost, self.at_limit = self.pid + 9000, self.boot + 1, 0, None
        self.flood, self.asked_by_engine = None, 0
        self.up = self.always_on and self.always_on_works

    # adb's side.
    def adb(self, *args, **_):
        if args[0] == "root":
            return "restarting adbd as root" if self.root else "adbd cannot run as root in production builds\n"
        return "Success" if args[0] == "install" and self.installs else ""

    def follow_log(self, path):
        self.log = path
        with open(path, "w", encoding="utf-8"):
            pass
        return Follower()

    def screen(self, path):
        with open(path, "wb") as file:
            file.write(b"\x89PNG")
        return True

    def shell(self, command, **_):
        self.sleep(0.25)
        for pattern, answer in (
            (r"getprop (\S+)$", self.prop), (r"su 0 id$", lambda _: "uid=0(root)" if self.root else "su: not found"),
            (r"su 0 sh -c ", self.descriptors), (r"dumpsys activity service \S+ ?(.*)$", self.dump),
            (r"dumpsys connectivity$", lambda _: "ni{[type: VPN[], state: CONNECTED/CONNECTED, x" if self.up else "ni{WIFI"),
            (r"am start -W -n \S+MainActivity --ez start true$", self.start), (r"am start -W -n com.android.settings", self.settings),
            (r"appops get", lambda _: "ACTIVATE_VPN: allow"), (r"pidof system_server$", lambda _: "%d\n" % self.pid),
            (r"settings get global boot_count$", lambda _: "%d\n" % self.boot),
            (r"settings put secure always_on_vpn_app", self.set_always_on),
            (r"dumpsys window$", lambda _: "  mCurrentFocus=Window{1 u0 com.android.settings/.Settings}"),
        ):
            found = re.match(pattern, command)
            if found:
                return answer(found)
        return ""

    def prop(self, found):
        return {"ro.build.version.sdk": self.sdk, "ro.build.type": self.type, "ro.kernel.qemu": "1",
                "ro.build.fingerprint": "google/made-up:10/X/1:" + self.type}.get(found.group(1), "")

    def set_always_on(self, _):
        self.always_on = True
        return ""

    def start(self, _):
        self.up = True
        return "Status: ok"

    def settings(self, _):
        if self.at_limit is not None:
            if self.ends == "used":
                self.restart()
            return ""
        return "Status: ok"

    def descriptors(self, _):
        if self.lose_fds:
            return "pid %d\nfd %s\nrows 90\nnetlink 9\n" % (self.pid, self.lose_fds)
        sockets = self.lost if self.sockets_too else 0
        return "pid %d\nfd %d\nrows %d\nnetlink %d\n" % (self.pid, self.base + self.lost, 40 + sockets, 2 + sockets)

    def dump(self, found):
        words = found.group(1).split()
        if words[:1] == ["owner-flood"]:
            self.flood = {"kind": words[1], "of": int(words[2]), "rate": int(words[3]), "asked": 0, "began": self.now,
                          "done": False, "ms": 0}
        lines = ["owner-leak leaks never-closes services.jar"]
        run = self.flood
        asked = self.asked_by_engine + (run["asked"] if run else 0)
        if run and words[:1] != ["owner-flood"] and run["done"]:
            # The app's count goes on over the floods, as its own does.
            self.asked_by_engine, run["counted"] = self.asked_by_engine + (0 if run.get("counted") else run["asked"]), True
            asked = self.asked_by_engine
        if not self.lose_count:
            lines.append("owner-questions since-start %d here %d" % (asked, asked))
        if run:
            named = run["asked"] if run["kind"] != "none" and self.answers else 0
            lines.append("owner-flood kind %s of %d per-second %d asked %d named %d none %d refused 0 ms %d done %s" % (
                run["kind"], run["of"], run["rate"], run["asked"], named, run["asked"] - named, run["ms"],
                "true" if run["done"] else "false"))
        return "\n".join("  " + line for line in lines)


class Measuring(unittest.TestCase):
    def run_it(self, does, **how):
        """The run's verdict and what it printed."""
        with tempfile.TemporaryDirectory() as out:
            printed = io.StringIO()
            with contextlib.redirect_stdout(printed):
                try:
                    if does == "count":
                        measure.count(Phone(**how), "x.apk", out, 2000)
                    else:
                        measure.limit(Phone(**dict({"type": "user", "root": False}, **how)), "x.apk", out)
                    status = measure.judge(out)
                except measure.Lost as error:
                    print("NOT JUDGED: %s" % error)
                    status = 1
            self.rounds = None
            if os.path.exists(os.path.join(out, "rounds.json")):
                with open(os.path.join(out, "rounds.json"), encoding="utf-8") as file:
                    self.rounds = json.load(file)
            return status, printed.getvalue()

    def shows(self, does, *words, **how):
        status, said = self.run_it(does, **how)
        self.assertEqual(0, status, said)
        self.assertNotIn("NOT JUDGED", said)
        for word in words:
            self.assertRegex(said, word)

    def judges_nothing(self, does, word, **how):
        status, said = self.run_it(does, **how)
        self.assertEqual(1, status, said)
        self.assertRegex(said, "NOT JUDGED: .*" + word)
        self.assertNotIn("SHOWN", said)

    def test_one_none_or_two_descriptors_are_told_apart(self):
        self.shows("count", "SHOWN on Android API 29: one descriptor lost at each question")
        self.shows("count", "SHOWN on Android API 30: no descriptor lost", sdk="30", each=0)
        self.shows("count", "SHOWN on Android API 29: neither one nor none", each=2)

    def test_a_lost_count_or_reading_is_no_result(self):
        self.judges_nothing("count", "does not say how many questions", lose_count=True)
        self.judges_nothing("count", "descriptors could not be read", lose_fds=" ")
        # What `ls` gives of a process it may not read: its error's one line, or none.
        self.judges_nothing("count", "descriptors could not be read", lose_fds="1")

    def test_readings_that_disagree_are_no_result(self):
        self.judges_nothing("count", "of the sockets such questions open", sockets_too=False)

    def test_another_rate_answer_or_process_is_no_result(self):
        self.judges_nothing("count", "asked 5[0-9] a second", speed=0.5)
        self.judges_nothing("count", "answered as this kind is", answers=False)
        self.judges_nothing("count", "system_server ended meanwhile", dies_at=60)

    def test_an_app_that_does_not_install_is_no_result(self):
        self.judges_nothing("count", "did not install", installs=False)

    def test_an_image_without_root_is_refused(self):
        with self.assertRaises(SystemExit):
            self.run_it("count", root=False)

    def test_each_part_of_a_count_is_needed(self):
        with tempfile.TemporaryDirectory() as out:
            with contextlib.redirect_stdout(io.StringIO()):
                measure.count(Phone(), "x.apk", out, 2000)
            rows = measure.read_rows(os.path.join(out, "rows.tsv"))
        self.assertEqual([], measure.judge_count({"sdk": "29"}, rows)[1])
        self.assertIn("the rows are not all there", measure.judge_count({"sdk": "29"}, rows[:-1])[1])
        for word, change in (("1999 of 2000 asked", {"asked": 1999}), ("3 refused", {"refused": 3}),
                             ("2 of 2 asked", {"of": 2, "asked": 2, "none": 2}),
                             # More questions than were asked for: someone else's, whose descriptors would pass for ours.
                             ("the app counted 9000", {"here1": rows[1]["here0"] + 9000, "fd1": rows[1]["fd0"] + 9000,
                                                       "netlink1": rows[1]["netlink0"] + 9000}),
                             ("the app counted 100 ", {"here1": rows[1]["here0"] + 100, "fd1": rows[1]["fd0"] + 100,
                                                       "netlink1": rows[1]["netlink0"] + 100})):
            wrong = measure.judge_count({"sdk": "29"}, [rows[0], dict(rows[1], **change), *rows[2:]])[1]
            self.assertTrue(any(word in one for one in wrong), "%s: %s" % (word, wrong))
        gone = dict(rows[0], here1=rows[0]["here0"] - 5)
        self.assertRegex(" ".join(measure.judge_count({"sdk": "29"}, [gone, *rows[1:]])[1]), "the app's process ended")
        # Descriptors that come by themselves would be counted as the questions'.
        idle = dict(rows[0], fd1=rows[0]["fd0"] + 500, netlink1=rows[0]["netlink0"] + 500)
        self.assertRegex(" ".join(measure.judge_count({"sdk": "29"}, [idle, *rows[1:]])[1]), "by themselves")

    def test_each_part_of_a_round_is_needed(self):
        self.assertEqual(0, self.run_it("limit")[0])
        good, about = self.rounds, {"type": "user"}
        self.assertEqual([], measure.judge_limit(about, good)[1])
        for word, change in (("no screen was kept", {"screens": [{"at": 1, "file": None}]}),
                             ("after 900 questions already", {"asked-at-limit": [900, 1900]}),
                             ("did not open before the questions either", {"before": dict(good[0]["before"], opened=False)}),
                             ("neither a refused descriptor nor a restart", {"asked-at-limit": None, "restarted": None,
                                                                             "asked-last": 33000})):
            wrong = measure.judge_limit(about, [dict(good[0], **change), *good[1:]])[1]
            self.assertTrue(any(word in one for one in wrong), "%s: %s" % (word, wrong))
        self.assertIn("no round", measure.judge_limit(about, [])[1])
        self.assertIn("not a build as users have it", measure.judge_limit({"type": "userdebug"}, good)[1])

    def test_android_that_starts_again_by_itself(self):
        self.shows("limit", "by-hand: no descriptor left after 32[0-9]{3} to 33[0-9]{3} questions; system_server started again: by itself",
                   "by-hand: the tunnel came back by itself: no", "always-on: the tunnel came back by itself: yes",
                   "com.google.android.gms.persistent")
        self.assertEqual(["by-hand", "always-on"], [one["round"] for one in self.rounds])

    def test_the_count_starts_anew_with_android(self):
        self.shows("limit", "count then: owner-questions since-start [0-9]{1,2} here [0-9]{1,2}")

    def test_android_that_starts_again_once_used_or_never(self):
        self.shows("limit", "started again: once the phone was used", ends="used")
        self.shows("limit", "started again: never, in the time watched", "Android's settings opened 0 of", ends=None)
        self.assertEqual(["by-hand"], [one["round"] for one in self.rounds])

    def test_an_android_that_loses_nothing_is_said_so(self):
        self.shows("limit", "more questions than the limit has descriptors, and none was refused", each=0)

    def test_a_limit_not_reached_or_not_seen_is_no_result(self):
        self.judges_nothing("limit", "of the flood's lines in the log", log_lines=False)
        self.judges_nothing("limit", "far from the limit", speed=0.05, ends=None)

    def test_an_image_that_is_not_the_users_is_refused(self):
        with self.assertRaises(SystemExit):
            self.run_it("limit", type="userdebug", root=False)
        with self.assertRaises(SystemExit):
            self.run_it("limit", type="user", root=True)


if __name__ == "__main__":
    unittest.main()
