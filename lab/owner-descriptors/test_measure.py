#!/usr/bin/env python3
"""measure.py against a made-up Android, no emulator: what it says of one that loses a descriptor at each question, none
or two, and of what still works at the limit; that it judges nothing where a count, a reading, a process, a step or the
limit itself was lost; and that the PIN is typed nowhere but into its own field, never into the emergency dialer.

    python3 -I lab/owner-descriptors/test_measure.py
"""
import contextlib
import importlib.util
import io
import json
import os
import re
import struct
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
    """An Android that answers what measure.py does to it, with a clock of its own that only its waits move."""

    APPS = {"phone": "com.android.dialer", "settings": "com.android.settings"}
    PLACES = {"phone": (100, 100), "settings": (200, 100), "emergency": (300, 900), "power-off": (400, 400), "pin": (300, 300)}
    LIKE = {"launcher": 10, "drawer": 30, "phone": 60, "settings": 80, "shade": 110, "menu": 140, "lock": 170, "bouncer": 200,
            "emergency": 230}

    def __init__(self, **how):
        self.sdk, self.type, self.root, self.each = "29", "userdebug", True, 1
        self.speed, self.lose_count, self.lose_fds, self.sockets_too, self.answers = 1.0, False, None, True, True
        self.log_lines, self.dies_at, self.installs, self.always_on_works = True, None, True, True
        # Of the limit: whether the first window that comes to the front ends system_server, and so many seconds behind the
        # touch; what no longer works there; what never did; and whether it ends untouched.
        self.focus_ends, self.fails, self.never, self.untouched = 1.0, set(), set(), None
        self.reboots, self.blind, self.onboards, self.stale = True, False, True, False
        # What Android lists in the launcher's first row moves the icons from one look to the next.
        self.moves = False
        self.__dict__.update(how)
        self.now, self.pid, self.boot, self.base = 0.0, 1955, 3, 360
        self.engine, self.before, self.flood, self.lost, self.up, self.always_on = 0, 0, None, 0, False, False
        self.at_limit, self.log, self.screen_is, self.pin, self.opened = None, None, "launcher", False, set()
        self.on_dialer, self.typed_into, self.ending, self.listed, self.shift = 0, [], None, "", 0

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
            self.engine += 1
        run = self.flood
        if run and not run["done"]:
            due = min(run["of"], int((self.now - run["began"]) * run["rate"] * self.speed))
            self.question(due - run["asked"])
            for thousand in range(run["asked"] // 1000 + 1, due // 1000 + 1):
                self.say_flood(thousand * 1000, "false")
            run["asked"] = due
            run["ms"] = int((self.now - run["began"]) * 1000)
            if due == run["of"]:
                run["done"] = True
                self.before += due
                self.say_flood(due, "true")
        if self.at_limit is not None and self.untouched is not None and self.now - self.at_limit > self.untouched:
            self.restart()
        if self.ending is not None and self.now > self.ending:
            self.restart()
        if self.dies_at is not None and self.now > self.dies_at:
            self.dies_at = None
            self.restart()

    def say_flood(self, asked, done):
        run, counted = self.flood, self.before + self.engine + (0 if done == "true" else asked)
        self.say("OwnerFlood: kind %s of %d per-second %d asked %d named 0 none %d refused 0 ms 1 done %s%s" % (
            run["kind"], run["of"], run["rate"], asked, asked, done,
            "" if done == "true" else " since-start %d here %d" % (counted, counted)))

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
            self.say("am_proc_died: [0,2102,com.google.process.gapps,0,6]")

    def comes_to_front(self):
        """A window that comes to the front: at the limit, the end of system_server."""
        if self.at_limit is not None and self.focus_ends is not None and self.ending is None:
            self.say("DEBUG   : pid: 1, tid: 2, name: Binder:1_2  >>> system_server <<<")
            self.ending = self.now + self.focus_ends

    def restart(self):
        self.say("boot_progress_start: 1")
        self.say("boot_progress_enable_screen: 2")
        self.pid, self.boot, self.lost, self.at_limit, self.ending = self.pid + 9000, self.boot + 1, 0, None, None
        self.flood, self.engine, self.before, self.opened = None, 0, 0, set()
        self.screen_is, self.up = "lock" if self.pin else "launcher", False

    def works(self, what):
        if what in self.never:
            return False
        return self.at_limit is None or what not in self.fails

    # adb's side.
    def adb(self, *args, **_):
        if args[0] == "root":
            return "restarting adbd as root" if self.root else "adbd cannot run as root in production builds\n"
        if args[0] == "reboot" and self.reboots:
            self.restart()
        return "Success" if args[0] == "install" and self.installs else ""

    def harness(self, _):
        self.sleep(60)
        return self.onboards

    def follow_log(self, path):
        self.log = path
        with open(path, "a", encoding="utf-8"):
            pass
        return Follower()

    def screen(self, path):
        with open(path, "wb") as file:
            file.write(b"\x89PNG")
        return True

    def raw_screen(self):
        shade = 0 if self.blind else self.LIKE[self.screen_is]
        return struct.pack("<IIII", 96, 96, 1, 0) + bytes([shade]) * (96 * 96 * 4)

    def connection(self, _):
        phone = self

        class Kept:
            def ask(self, _):
                return phone.works("kept")
        return Kept()

    def shell(self, command, **_):
        self.sleep(0.25)
        for pattern, answer in (
            (r"getprop (\S+)$", self.prop), (r"su 0 id$", lambda _: "uid=0(root)" if self.root else "su: not found"),
            (r"su 0 sh -c ", self.descriptors), (r"dumpsys activity service \S+ ?(.*)$", self.dump),
            (r"dumpsys connectivity$", lambda _: "ni{[type: VPN[], state: CONNECTED/CONNECTED, x" if self.up else "ni{WIFI"),
            (r"am start -W -n \S+MainActivity --ez start true$", self.start), (r"appops get", lambda _: "ACTIVATE_VPN: allow"),
            (r"pidof system_server$", lambda _: "%d\n" % self.pid),
            (r"settings get global boot_count$", lambda _: "%d\n" % self.boot if self.at_limit is None else "cmd: Failure -1"),
            (r"settings put secure always_on_vpn_app", self.set_always_on), (r"locksettings set-pin", self.set_pin),
            (r"wm size$", lambda _: "Physical size: 1080x2280"), (r"cat /proc/meminfo$", lambda _: "MemAvailable: 9 kB\nSUnreclaim: 5 kB"),
            (r"input keyevent KEYCODE_(\S+)$", self.key), (r"input tap (\d+) (\d+)$", self.tap),
            (r"input swipe \d+ (\d+) \d+ (\d+) ", self.swipe), (r"input text (\S+)$", self.text),
            (r"rm -f /data/local/tmp/window.xml; uiautomator dump", self.window),
            (r"cat /data/local/tmp/window.xml$", lambda _: self.listed), (r"am force-stop (\S+)$", self.stop),
            (r"CLASSPATH=/data/local/tmp/hold-power.jar app_process / HoldPower$", self.power),
            (r"echo (new-\S+) \|", lambda found: found.group(1) if self.works("new") else ""),
            (r"ping ", lambda _: "PING a.b (192.0.2.1) 56 bytes" if self.works("lookup") else "ping: unknown host a.b"),
        ):
            found = re.match(pattern, command)
            if found:
                return answer(found)
        return ""

    def touched(self):
        self.say("AndroidRuntime: Calling main entry com.android.commands.input.Input")

    def power(self, _):
        self.say("AndroidRuntime: Calling main entry HoldPower")
        self.sleep(1.5)
        if self.works("menu"):
            self.screen_is = "menu"
            self.comes_to_front()
        return "down true\nup true"

    def key(self, found):
        self.touched()
        if self.ending is not None:
            return ""
        name, locked = found.group(1), self.screen_is in ("lock", "bouncer", "emergency")
        if name == "HOME" and not locked and self.works("home"):
            if self.screen_is != "launcher":
                self.comes_to_front()
            self.screen_is = "launcher"
            self.say("am_on_resume_called: [0,%s.NexusLauncherActivity,RESUME_ACTIVITY]" % measure.LAUNCHER)
        elif name == "BACK" and self.screen_is in ("menu", "shade"):
            self.screen_is = "launcher"
        elif name == "BACK" and self.screen_is == "emergency" and self.works("leave-emergency"):
            self.screen_is = "lock"
        elif name == "WAKEUP" and self.pin and self.screen_is == "off":
            self.screen_is = "lock"
            self.comes_to_front()
        elif name == "SLEEP":
            self.screen_is = "off" if self.pin else "launcher"
        elif name == "ENTER":
            if self.screen_is == "bouncer" and self.works("unlock"):
                self.screen_is = "launcher"
                self.say("am_user_state_changed: [0,3]")
                if self.always_on and self.always_on_works and not self.up:
                    self.up = True
                    self.say("Vpn     : Established by %s on tun0" % measure.PKG)
                self.say("am_on_resume_called: [0,%s.NexusLauncherActivity,RESUME_ACTIVITY]" % measure.LAUNCHER)
        return ""

    def swipe(self, found):
        self.touched()
        if self.screen_is == "launcher" and int(found.group(1)) > int(found.group(2)) and self.moves:
            self.shift += 7
        up = int(found.group(1)) > int(found.group(2))
        if self.screen_is == "lock" and (not self.works("pin-field") or self.boot > 5 and "pin-later" in self.never):
            return ""
        self.screen_is = {("launcher", True): "drawer", ("launcher", False): "shade", ("lock", True): "bouncer"}.get(
            (self.screen_is, up), self.screen_is)
        return ""

    def at(self, place):
        x, y = self.PLACES[place]
        return (x, y + (self.shift if place in self.APPS else 0))

    def tap(self, found):
        self.touched()
        at = (int(found.group(1)), int(found.group(2)))
        self.on_dialer += self.screen_is == "emergency"
        for app, package in self.APPS.items():
            if self.screen_is == "drawer" and at == self.at(app) and self.works(app):
                self.screen_is = app
                self.comes_to_front()
                self.say("am_on_resume_called: [0,%s.Main,RESUME_ACTIVITY]" % package)
                if app not in self.opened:
                    self.say("ActivityTaskManager: Displayed %s/.Main: +1s" % package)
                self.opened.add(app)
        if self.screen_is == "bouncer" and at == self.PLACES["emergency"] and self.works("emergency"):
            self.screen_is = "emergency"
            self.comes_to_front()
            self.say("am_on_resume_called: [0,com.android.phone.EmergencyDialer,RESUME_ACTIVITY]")
        return ""

    def text(self, _):
        self.typed_into.append(self.screen_is)
        return ""

    def window(self, _):
        if self.at_limit is not None or self.ending is not None:
            # Android can give no list: what was there before stays only where the tool did not take it away.
            self.listed = self.listed if self.stale else ""
            return ""
        shown = {"drawer": (("text", "Phone", "phone"), ("text", "Settings", "settings")),
                 "bouncer": (("resource-id", "com.android.systemui:id/pinEntry", "pin"),
                             ("resource-id", "com.android.systemui:id/emergency_call_button", "emergency")),
                 "menu": (("text", "Power off", "power-off"),) if self.works("menu-text") else ()}.get(self.screen_is, ())
        self.listed = "".join('<node %s="%s" bounds="[%d,%d][%d,%d]" />' % (
            kind, said, x - 9, y - 9, x + 9, y + 9) for kind, said, (x, y) in (
                (kind, said, self.at(place)) for kind, said, place in shown))
        return ""

    def stop(self, found):
        self.opened -= {app for app, package in self.APPS.items() if package == found.group(1)}
        return ""

    def set_pin(self, _):
        self.pin = True
        return ""

    def prop(self, found):
        return {"ro.build.version.sdk": self.sdk, "ro.build.type": self.type, "ro.kernel.qemu": "1", "sys.boot_completed": "1",
                "ro.build.fingerprint": "google/made-up:10/X/1:" + self.type}.get(found.group(1), "")

    def set_always_on(self, _):
        self.always_on = True
        return ""

    def start(self, _):
        self.up = True
        return "Status: ok"

    def descriptors(self, _):
        if self.lose_fds:
            return "pid %d\nfd %s\nrows 90\nnetlink 9\n" % (self.pid, self.lose_fds)
        sockets = self.lost if self.sockets_too else 0
        return "pid %d\nfd %d\nrows %d\nnetlink %d\n" % (self.pid, self.base + self.lost, 40 + sockets, 2 + sockets)

    def dump(self, found):
        if self.at_limit is not None:
            return "Failure calling service activity: Failed transaction (2147483646)"
        words = found.group(1).split()
        if words[:1] == ["owner-flood"]:
            self.flood = {"kind": words[1], "of": int(words[2]), "rate": int(words[3]), "asked": 0, "began": self.now,
                          "done": False, "ms": 0}
            self.say_flood(0, "false")
        run = self.flood
        asked = self.before + self.engine + (run["asked"] if run and not run["done"] else 0)
        lines = ["owner-leak leaks never-closes services.jar", "routes-held false"]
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
            self.phone = Phone(**how) if does == "count" else Phone(**dict({"type": "user", "root": False}, **how))
            with contextlib.redirect_stdout(printed):
                try:
                    if does == "count":
                        measure.count(self.phone, "x.apk", out, 2000)
                    else:
                        measure.limit(self.phone, "x.apk", out, "key.jar")
                    status = measure.judge(out)
                except measure.Lost as error:
                    print("NOT JUDGED: %s" % error)
                    status = 1
            self.kept = None
            if os.path.exists(os.path.join(out, "limit.json")):
                with open(os.path.join(out, "limit.json"), encoding="utf-8") as file:
                    self.kept = json.load(file)
            self.printed = printed.getvalue()
            return status, self.printed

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

    def test_the_first_touch_ends_android_and_what_comes_behind_it(self):
        self.shows("limit", "no descriptor was left after about 32[34][0-9]{2} questions; other refusals before that in Android's log: 0",
                   "after +32[0-9]{3} questions: the phone app opens: yes",
                   "nothing touched: a kept connection yes; a new one yes; a lookup yes; Android ended by itself: no",
                   "first touch emergency: Android's system process ended [0-9.]+ s behind it, its start [0-9.]+ s",
                   "the emergency dialer in front, tried until it is: [0-9.]+ s behind the first touch",
                   "the phone app in front, tried until it is: [0-9.]+ s behind the first touch",
                   "the tunnel back untouched: yes; routes-held false; a new connection yes; a lookup yes",
                   "since-start [0-9]{1,2} here [0-9]{1,2}", "the phone after its last start: home yes; phone yes")
        self.assertEqual(list(measure.FIRST), [one["first"] for one in self.kept["rounds"]])

    def test_a_limit_at_which_the_dialer_never_opens(self):
        self.shows("limit", "first touch emergency: Android went on", "emergency dialer in front, tried until it is: NOT IN",
                   "the phone app in front, tried until it is: NOT IN", "the power menu at the first try: NO",
                   "the tunnel back untouched: yes", focus_ends=None, fails={"emergency", "phone", "menu"})

    def test_a_limit_at_which_all_goes_on(self):
        self.shows("limit", "first touch emergency: Android went on", "the emergency dialer in front, tried until it is: [0-9]",
                   "the power menu at the first try: yes", focus_ends=None)

    def test_an_android_that_ends_untouched_is_said_so(self):
        self.judges_nothing("limit", "Android had ended before it", untouched=3)
        self.assertIn("Android ended by itself: YES", self.printed)

    def test_connections_at_the_limit(self):
        self.shows("limit", "nothing touched: a kept connection NO; a new one NO; a lookup NO", fails={"kept", "new", "lookup"})

    def test_a_tunnel_that_does_not_come_back_is_said_so(self):
        self.shows("limit", "the tunnel back untouched: NO", always_on_works=False)

    def test_icons_that_move_are_found_again(self):
        self.shows("limit", "after +20[0-9]{3} questions: the phone app opens: yes", moves=True)

    def test_the_pin_is_typed_into_its_own_field_alone(self):
        for how in ({}, {"focus_ends": None}, {"focus_ends": 4}, {"untouched": 3}, {"never": {"leave-emergency"}},
                    {"focus_ends": None, "fails": {"pin-field"}}, {"focus_ends": None, "fails": {"unlock"}},
                    {"never": {"pin-later"}}):
            self.run_it("limit", **how)
            self.assertEqual({"bouncer"}, set(self.phone.typed_into), how)
            self.assertEqual(0, self.phone.on_dialer, "the emergency dialer's own screen was touched")

    def test_a_step_that_never_worked_is_no_result(self):
        for never, step in (("menu", "power-menu"), ("phone", "phone"), ("emergency", "emergency"), ("new", "new-connection"),
                            ("kept", "kept-connection"), ("home", "home"), ("lookup", "lookup")):
            self.judges_nothing("limit", step + " did not work before the questions either", never={never})
        # A held key that changes the screen, but to no menu.
        self.judges_nothing("limit", "power-menu did not work before .*not on it", never={"menu-text"})
        self.judges_nothing("limit", "lock did not work before the questions either", blind=True)
        self.judges_nothing("limit", "onboarding could not be answered", onboards=False)

    def test_a_limit_not_reached_or_a_phone_that_did_not_restart_is_no_result(self):
        self.judges_nothing("limit", "the limit was not reached", each=0)
        self.judges_nothing("limit", "the limit was not reached", log_lines=False)
        # One that comes on the way: nothing can be asked of the app from then on.
        self.judges_nothing("limit", "the app does not say how many questions|the app says nothing", each=2)
        self.judges_nothing("limit", ".", focus_ends=None, reboots=False)

    def test_each_part_of_the_limits_run_is_needed(self):
        self.assertEqual(0, self.run_it("limit")[0])
        good, about = self.kept, {"type": "user"}
        self.assertEqual([], measure.judge_limit(about, good)[1])
        for part in ("before", "stages", "log", "rounds", "after"):
            without = {name: value for name, value in good.items() if name != part}
            self.assertIn('the run has no part "%s"' % part, measure.judge_limit(about, without)[1])
        first = good["rounds"][0]
        kept = {"fresh": {"kept-connection": {"worked": False, "by": "", "picture": None}}}
        silent = {"touched": dict(first["touched"], moments={})}
        for word, change in (("the stages are not all there", {"stages": good["stages"][:2]}),
                             ("after 900 questions already", {"log": dict(good["log"], **{"asked-at-limit": 900})}),
                             ("was not reached", {"log": dict(good["log"], **{"asked-at-limit": None})}),
                             ("no round whose first touch is phone", {"rounds": good["rounds"][:2]}),
                             ("was not unlocked again", {"rounds": [dict(first, unlocked=False), *good["rounds"][1:]]}),
                             ("did not open before the limit", {"rounds": [dict(first, **kept), *good["rounds"][1:]]}),
                             ("when Android ended is not in the log", {"rounds": [dict(first, **silent), *good["rounds"][1:]]})):
            wrong = measure.judge_limit(about, dict(good, **change))[1]
            self.assertTrue(any(word in one for one in wrong), "%s: %s" % (word, wrong))
        self.assertIn("not a build as users have it", measure.judge_limit({"type": "userdebug"}, good)[1])
        self.assertNotEqual([], measure.judge_limit(about, {})[1])

    def test_a_screen_between_two_is_not_told(self):
        self.assertEqual("CANNOT BE TOLD, see the picture", measure.said_of({"worked": None}))
        self.assertIsNone(measure.seen(b""))
        self.assertEqual(1.0, measure.apart(None, b"1"))

    def test_an_image_that_is_not_the_users_is_refused(self):
        with self.assertRaises(SystemExit):
            self.run_it("limit", type="userdebug", root=False)
        with self.assertRaises(SystemExit):
            self.run_it("limit", type="user", root=True)


if __name__ == "__main__":
    unittest.main()
