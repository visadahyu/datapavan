# SPDX-License-Identifier: Apache-2.0
"""Tests of the phone's identity check, the call check (device.py's call_reading and adb-ui.sh's call_idle, one rule)
and the dumps' parsers (audit-T-plan C1, C-3, C-6, C-7, C-11; the review's R1 and R3). The call check is tested on
real excerpts of the Galaxy A40's and an API 35 emulator's dumps (testdata/), and on variants of them each changed in
one field; the bash side also through call_idle itself, with a fake adb that serves those dumps."""
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import device  # noqa: E402

PHONES = {"R0000LAB": "SM-A405FN"}


def testdata(name):
    """A saved dump, without its comment line."""
    with open(os.path.join(HERE, "testdata", name), encoding="utf-8") as f:
        return "".join(line for line in f if not line.startswith("# "))


TEL = testdata("telephony-android11-idle.txt")
AUDIO_A40 = testdata("audio-android11-idle.txt")
AUDIO_API35 = testdata("audio-api35-idle.txt")
POLICY_A40 = testdata("audio-policy-android11-idle.txt")
POLICY_API35 = testdata("audio-policy-api35-idle.txt")


def one(text, old, new, count=1):
    """`text` with one field changed; fails when the field is not there, so that a variant never tests nothing."""
    assert old in text, old
    return text.replace(old, new, count)


IDLE = {
    "the A40": (TEL, AUDIO_A40, POLICY_A40),
    "an API 35 emulator": (TEL, AUDIO_API35, POLICY_API35),
    "the A40, ringer on vibrate": (TEL, one(AUDIO_A40, "- mode (internal) = NORMAL", "- mode (internal) = VIBRATE"),
                                   POLICY_A40),
    "the emulator, ringer silent": (TEL, one(AUDIO_API35, "- mode (external) = NORMAL", "- mode (external) = SILENT"),
                                    POLICY_API35),
}
BUSY = {
    "ringing": (one(TEL, "mCallState=0", "mCallState=1"), AUDIO_A40, POLICY_A40),
    "off the hook on the second SIM": (TEL.replace("mCallState=0", "mCallState=2")
                                       .replace("mCallState=2", "mCallState=0", 1), AUDIO_A40, POLICY_A40),
    "no call state": ("", AUDIO_A40, POLICY_A40),
    "a call state that is no number": (one(TEL, "mCallState=0", "mCallState=x"), AUDIO_A40, POLICY_A40),
    "an empty call state": (one(TEL, "mCallState=0", "mCallState="), AUDIO_A40, POLICY_A40),
    "a VoIP call on the A40 (the policy)": (TEL, AUDIO_A40, one(POLICY_A40, "AUDIO_MODE_NORMAL",
                                                                 "AUDIO_MODE_IN_COMMUNICATION")),
    "a call on the A40 (the policy)": (TEL, AUDIO_A40, one(POLICY_A40, "AUDIO_MODE_NORMAL", "AUDIO_MODE_IN_CALL")),
    "ringing (the policy)": (TEL, AUDIO_API35, one(POLICY_API35, "AUDIO_MODE_NORMAL", "AUDIO_MODE_RINGTONE")),
    "no phone state": (TEL, AUDIO_A40, ""),
    "a VoIP call on the A40 (a mode owner)": (TEL, one(AUDIO_A40, "mModeOwnerPid: 0", "mModeOwnerPid: 4321"),
                                              POLICY_A40),
    "a mode owner that is no number": (TEL, one(AUDIO_A40, "mModeOwnerPid: 0", "mModeOwnerPid: x"), POLICY_A40),
    "the A40 without its mode owner line": (TEL, one(AUDIO_A40, "  mModeOwnerPid: 0\n", ""), POLICY_A40),
    "a VoIP call on the emulator (actual)": (TEL, one(AUDIO_API35, "- Actual mode = MODE_NORMAL",
                                                      "- Actual mode = MODE_IN_COMMUNICATION"), POLICY_API35),
    "a VoIP call on the emulator (requested)": (TEL, one(AUDIO_API35, "- Requested mode = MODE_NORMAL",
                                                         "- Requested mode = MODE_IN_COMMUNICATION"), POLICY_API35),
    "the emulator's section without its actual mode": (TEL, one(AUDIO_API35, "- Actual mode = MODE_NORMAL\n", ""),
                                                       POLICY_API35),
    "an empty actual mode": (TEL, one(AUDIO_API35, "- Actual mode = MODE_NORMAL", "- Actual mode = "), POLICY_API35),
    "ringtone (actual)": (TEL, one(AUDIO_API35, "- Actual mode = MODE_NORMAL", "- Actual mode = MODE_RINGTONE"),
                          POLICY_API35),
    "no audio dump": (TEL, "", POLICY_API35),
    # A VoIP call with the telephony registry idle: the case the first build let through.
    "a Meet call, every source in communication": (TEL, one(AUDIO_API35, "- Actual mode = MODE_NORMAL",
                                                            "- Actual mode = MODE_IN_COMMUNICATION"),
                                                   one(POLICY_API35, "AUDIO_MODE_NORMAL", "AUDIO_MODE_IN_COMMUNICATION")),
}


def bash_reading(telephony, audio, policy):
    script = f'. "{device.ADB_UI}"; call_idle_reading "$1" "$2" "$3"'
    return subprocess.run(["bash", "-c", script, "test", telephony, audio, policy]).returncode == 0


FAKE_ADB = r"""#!/usr/bin/env bash
# The lab tests' adb: serves saved dumps from $FAKE_DUMPS for the call check's one shell command, and logs each call.
[ "$1" = -s ] && shift 2
[ "$1" = shell ] || exit 1
shift
printf '%s\n' "$*" >>"$FAKE_DUMPS/commands.log"
[ -z "${FAKE_SLEEP:-}" ] || sleep "$FAKE_SLEEP"
cmd="$*"
case $cmd in *dumpsys*) ;; *) exit 0 ;; esac
cmd=${cmd//dumpsys telephony.registry/cat $FAKE_DUMPS/telephony.txt}
cmd=${cmd//dumpsys media.audio_policy/cat $FAKE_DUMPS/policy.txt}
cmd=${cmd//dumpsys audio/cat $FAKE_DUMPS/audio.txt}
exec bash -c "$cmd"
"""


class FakeAdb:
    """A folder with the fake adb and the dumps it serves; `env` puts it first on PATH."""

    def __init__(self, telephony, audio, policy, sleep=None):
        self.dir = tempfile.mkdtemp()
        os.makedirs(os.path.join(self.dir, "bin"))
        path = os.path.join(self.dir, "bin", "adb")
        with open(path, "w", encoding="utf-8") as f:
            f.write(FAKE_ADB)
        os.chmod(path, 0o755)
        for name, text in (("telephony", telephony), ("audio", audio), ("policy", policy)):
            with open(os.path.join(self.dir, f"{name}.txt"), "w", encoding="utf-8") as f:
                f.write(text)
        self.env = dict(os.environ, PATH=os.path.join(self.dir, "bin") + os.pathsep + os.environ["PATH"],
                        FAKE_DUMPS=self.dir, ANDROID_SERIAL="emulator-5554")
        if sleep:
            self.env["FAKE_SLEEP"] = str(sleep)

    def commands(self):
        path = os.path.join(self.dir, "commands.log")
        if not os.path.exists(path):
            return []
        with open(path, encoding="utf-8") as f:
            return f.read().splitlines()

    def close(self):
        shutil.rmtree(self.dir)

    def call_idle(self):
        r = subprocess.run(["bash", "-c", f'. "{device.ADB_UI}"; call_idle'], env=self.env, capture_output=True,
                           text=True, stdin=subprocess.DEVNULL)
        return r.returncode == 0

    def phone(self):
        phone = device.Phone.__new__(device.Phone)
        phone.serial, phone.env, phone.emulator = "emulator-5554", self.env, True
        return phone


class Identity(unittest.TestCase):
    def test_refusals(self):
        own = ("R0000LAB", "")
        self.assertIn("not set", device.judge_phone("", "", [], "", PHONES))
        self.assertIn("network", device.judge_phone("192.168.1.5:5555", "192.168.1.5:5555", [], "", PHONES))
        self.assertIn("network", device.judge_phone("adb-R0000LAB-abc._adb-tls-connect._tcp", "x", [], "", PHONES))
        self.assertIn("another device", device.judge_phone("R0000LAB", "R1111", [], "SM-A405FN", PHONES, own))
        self.assertIn("not listed", device.judge_phone("R2222", "R2222", [], "SM-A566B", PHONES, ("R2222", "")))
        self.assertIn("model", device.judge_phone("R0000LAB", "R0000LAB", [], "SM-A566B", PHONES, own))
        self.assertIn("emulator", device.judge_phone("emulator-5554", "emulator-5554", ["", "0"], "x", PHONES))
        # adb echoes the serial it was given: the phone's own property must say it too (review minor 2).
        self.assertIn("ro.serialno", device.judge_phone("R0000LAB", "R0000LAB", [], "SM-A405FN", PHONES, ("R9", "")))
        self.assertIn("ro.serialno", device.judge_phone("R0000LAB", "R0000LAB", [], "SM-A405FN", PHONES))

    def test_accepted(self):
        self.assertIsNone(device.judge_phone("R0000LAB", "R0000LAB", ["", ""], "SM-A405FN", PHONES, ("R0000LAB", "")))
        self.assertIsNone(device.judge_phone("R0000LAB", "R0000LAB", ["", ""], "SM-A405FN", PHONES, ("", "R0000LAB")))
        self.assertIsNone(device.judge_phone("emulator-5554", "emulator-5554", ["1"], "sdk", PHONES))

    def test_lab_phones_file(self):
        with tempfile.NamedTemporaryFile("w", delete=False) as f:
            f.write("# the lab's phones\nR0000LAB SM-A405FN  # the A40\n\n")
        try:
            self.assertEqual(device.listed_phones(f.name), {"R0000LAB": "SM-A405FN"})
        finally:
            os.unlink(f.name)

    def test_shared_uids_are_marked(self):
        text = "package:org.a uid:10100\npackage:com.x uid:10200\npackage:com.y uid:10200\n"
        self.assertEqual(device.uid_packages(text), {10100: "org.a", 10200: "shared:10200"})


class CallCheck(unittest.TestCase):
    def test_the_real_dumps_hold_what_the_rule_reads(self):
        self.assertNotIn("Audio mode:", AUDIO_A40)
        self.assertIn("mModeOwnerPid: 0", AUDIO_A40)
        self.assertIn("- Actual mode = MODE_NORMAL", AUDIO_API35)
        self.assertEqual(TEL.count("mCallState=0"), 2)

    def test_idle_phones_pass_in_both(self):
        for name, dumps in IDLE.items():
            with self.subTest(name):
                self.assertTrue(device.call_reading(*dumps)["idle"])
                self.assertTrue(bash_reading(*dumps))

    def test_every_variant_fails_in_both(self):
        for name, dumps in BUSY.items():
            with self.subTest(name):
                self.assertFalse(device.call_reading(*dumps)["idle"])
                self.assertFalse(bash_reading(*dumps))

    def test_the_ringer_is_not_the_audio_mode(self):
        # The first build read "- mode (internal|external)" as the audio mode: a ringer on NORMAL must not make a
        # VoIP call idle, and one on VIBRATE must not make an idle phone busy.
        voip = one(AUDIO_API35, "- Actual mode = MODE_NORMAL", "- Actual mode = MODE_IN_COMMUNICATION")
        self.assertIn("- mode (internal) = NORMAL", voip)
        self.assertFalse(device.call_reading(TEL, voip, POLICY_API35)["idle"])
        reading = device.call_reading(*IDLE["the A40, ringer on vibrate"])
        self.assertTrue(reading["idle"])
        self.assertEqual((reading["audio"]["section"], reading["audio"]["owners"]), (False, ["0"]))

    def test_the_reading_names_its_sources_and_no_pid(self):
        reading = device.call_reading(*BUSY["a VoIP call on the A40 (a mode owner)"])
        lines = "\n".join(device.describe_call_reading(dict(reading, took_ms=300)))
        self.assertIn("non-zero", lines)
        self.assertNotIn("4321", lines)
        self.assertIn("in a call", lines)
        unread = dict(device.call_reading("", "", ""), took_ms=10)
        self.assertIn("could not be read (telephony, policy, audio)", device.call_refusal(unread))
        self.assertIn("more than", device.call_refusal(dict(device.call_reading(*IDLE["the A40"]), took_ms=5000)))

    def test_bash_and_python_send_the_same_command(self):
        with open(device.ADB_UI, encoding="utf-8") as f:
            self.assertIn(f'adb shell "{device.CALL_COMMAND}"', f.read())

    def test_call_idle_through_a_fake_adb(self):
        for name, dumps, idle in [*((n, d, True) for n, d in IDLE.items()), *((n, d, False) for n, d in BUSY.items())]:
            with self.subTest(name):
                fake = FakeAdb(*dumps)
                try:
                    self.assertEqual(fake.call_idle(), idle)
                    self.assertEqual(fake.phone().call_idle(), idle)
                    self.assertEqual(len(fake.commands()), 2, "one adb call each")
                finally:
                    fake.close()

    def test_a_slow_reading_fails(self):
        fake = FakeAdb(*IDLE["the A40"], sleep=device.READ_BOUND_MS / 1000 + 0.3)
        try:
            self.assertFalse(fake.call_idle())
            self.assertFalse(fake.phone().call_idle())
        finally:
            fake.close()

    def test_input_waits_and_never_sends_in_a_call(self):
        fake = FakeAdb(*BUSY["a Meet call, every source in communication"])
        try:
            with self.assertRaises(device.Refused) as caught:
                fake.phone().input("input keyevent KEYCODE_HOME", wait=False, what="key")
            self.assertIn("in a call", str(caught.exception))
            self.assertFalse([c for c in fake.commands() if "input keyevent" in c])
        finally:
            fake.close()
        fake = FakeAdb(*IDLE["an API 35 emulator"])
        try:
            began = time.monotonic()
            fake.phone().input("input keyevent KEYCODE_HOME", wait=False)
            self.assertLess(time.monotonic() - began, 5)
            self.assertEqual(fake.commands()[-1], "input keyevent KEYCODE_HOME")
        finally:
            fake.close()

    def test_every_input_install_from_play_reaches_follows_a_call_check(self):
        # The review's R3: from install_from_play, every helper's input tap, key event, swipe or am start has a
        # call_idle earlier in its own function, or every call of that helper within reach has one earlier in its
        # caller (tap_dumped_id, reached from dump_screen's answer to Android's "not responding" dialog).
        with open(device.ADB_UI, encoding="utf-8") as f:
            text = f.read()
        bodies = {m.group(1): m.group(2).split("\n") for m in re.finditer(r"^(\w+)\(\) \{\n(.*?)\n\}$", text, re.M | re.S)}
        reached, todo = set(), ["install_from_play"]
        while todo:
            name = todo.pop()
            if name in reached:
                continue
            reached.add(name)
            todo += [f for f in bodies if f != name and any(re.search(rf"\b{f}\b", line) for line in bodies[name])]
        self.assertTrue({"tap_now_idle", "dump_screen", "tap_dumped_id", "call_idle"} <= reached)
        inputs = re.compile(r"adb shell (input (tap|keyevent|swipe)|am start)")

        def checked_before(lines, i):
            return any("call_idle" in line and not line.lstrip().startswith("#") for line in lines[:i])
        for name in sorted(reached):
            lines = bodies[name]
            for i, line in enumerate(lines):
                if not inputs.search(line) or "call_idle" in line or checked_before(lines, i):
                    continue
                calls = [(caller, j) for caller in reached for j, x in enumerate(bodies[caller])
                         if caller != name and re.search(rf"\b{name}\b", x)]
                self.assertTrue(calls, f"{name}: {line.strip()}")
                for caller, j in calls:
                    self.assertTrue(checked_before(bodies[caller], j), f"{caller} calls {name} without call_idle")
        body = "\n".join(bodies["install_from_play"])
        self.assertTrue(bodies["install_from_play"][0].strip().startswith("call_idle"))
        self.assertNotIn("tap_now ", body.replace("tap_now_idle", ""))
        self.assertIn("call_idle && adb shell input keyevent KEYCODE_BACK", body)


class Parsers(unittest.TestCase):
    def test_battery(self):
        plugged = "Current Battery Service state:\n  AC powered: false\n  USB powered: true\n  level: 81\n  Charge counter: 2812000\n"
        simulated = "Current Battery Service state:\n  (UPDATES STOPPED -- use 'reset' to restart)\n  USB powered: false\n  level: 81\n"
        self.assertEqual(device.battery(plugged), {"level": 81, "plugged": True, "charge_counter": 2812000, "simulated": False})
        self.assertTrue(device.battery(simulated)["simulated"])
        self.assertFalse(device.battery(simulated)["plugged"])

    def test_display_and_deviceidle(self):
        self.assertEqual(device.display("  mWakefulness=Asleep\nDisplay Power: state=OFF\n"), "off")
        self.assertEqual(device.display("Display Power: state=DOZE\n"), "doze")
        self.assertEqual(device.display("  mWakefulness=Awake\n"), "on")
        self.assertEqual(device.display("garbage"), "unknown")
        self.assertEqual(device.deviceidle("  mState=IDLE mLightState=OVERRIDE\n  mCharging=false\n"),
                         {"deep": "IDLE", "light": "OVERRIDE", "charging": "false"})

    def test_permissions_and_stopped(self):
        dump = ("    requested permissions:\n      android.permission.INTERNET\n      android.permission.READ_CONTACTS\n"
                "    install permissions:\n      android.permission.INTERNET: granted=true\n"
                "    User 0: ceDataInode=1 installed=true hidden=false suspended=false stopped=true notLaunched=true\n"
                "      runtime permissions:\n        android.permission.READ_CONTACTS: granted=true, flags=[ USER_SET ]\n"
                "        android.permission.CAMERA: granted=false, flags=[ ]\n")
        self.assertEqual(device.granted_runtime(dump), {"android.permission.READ_CONTACTS", "android.permission.INTERNET"})
        self.assertIn("android.permission.READ_CONTACTS", device.requested(dump))
        self.assertTrue(device.stopped(dump))

    def test_vpn_owners(self):
        text = ("  NetworkAgentInfo{network{100}  handle{1}  ni{VPN CONNECTED extra: } ... Transports: VPN ... OwnerUid: 10234 ...}\n"
                "  NetworkAgentInfo{network{101}  ni{WIFI CONNECTED} Transports: WIFI OwnerUid: 1000 }\n")
        self.assertEqual(device.connectivity_vpn_owners(text), {10234})
        # API 35 as the emulator printed it on 2026-11-28 (shortened): every other network's capabilities say NOT_VPN,
        # which must not make its owner a VPN's.
        api35 = ("  NetworkAgentInfo{network{100}  handle{1}  ni{MOBILE[HSPA] CONNECTED extra: x} nc{[ Transports: "
                 "CELLULAR Capabilities: INTERNET&NOT_VPN&VALIDATED OwnerUid: 1001 AdminUids: [] ]}}\n"
                 "  NetworkAgentInfo{network{102}  handle{3}  ni{VPN CONNECTED extra: VPN:org.visadahyu.datapavan.advanced} "
                 "nc{[ Transports: WIFI|VPN Capabilities: NOT_METERED&INTERNET OwnerUid: 10209 AdminUids: [] ]}}\n")
        self.assertEqual(device.connectivity_vpn_owners(api35), {10209})
        android11 = ("  NetworkAgentInfo{ ni{[type: WIFI[], state: CONNECTED/CONNECTED]} nc{[ Capabilities: NOT_VPN "
                     "OwnerUid: 1000 ]}}\n"
                     "  NetworkAgentInfo{ ni{[type: VPN[], state: CONNECTED/CONNECTED]} nc{[ Transports: VPN "
                     "OwnerUid: 10321 ]}}\n")
        self.assertEqual(device.connectivity_vpn_owners(android11), {10321})

    def test_batterystats_named_numbers_only(self):
        text = ("Estimated power use (mAh):\n    Capacity: 3100, Computed drain: 120.5, actual drain: 110-140\n"
                "  u0a234:\n    Total cpu time: u=1m 2s 30ms s=500ms \n    Wake lock sync account@example: 1s\n")
        stats = device.batterystats(text, 10234)
        self.assertEqual(stats, {"capacity_mah": 3100.0, "computed_drain_mah": 120.5, "actual_drain_mah": [110.0, 140.0],
                                 "cpu_ms": 62530})
        self.assertNotIn("account", repr(stats))

    def test_first_screen_reads_no_text(self):
        consent = ('<hierarchy><node package="org.example" class="android.widget.FrameLayout" resource-id="" text="Hello">'
                   '<node package="org.example" resource-id="org.example:id/ot_banner" class="com.onetrust.otpublishers.Banner" '
                   'text="We value your privacy, Jane"/></node></hierarchy>')
        seen = device.first_screen(consent, "org.example")
        self.assertEqual(seen["verdict"], "stopped at consent")
        self.assertEqual(seen["cmp"], ["com.onetrust"])
        self.assertNotIn("Jane", repr(seen))
        self.assertNotIn("Hello", repr(seen))
        plain = '<hierarchy><node package="org.example" resource-id="org.example:id/feed" class="android.view.View"/></hierarchy>'
        self.assertEqual(device.first_screen(plain, "org.example")["verdict"], "first screen unknown")
        self.assertEqual(device.first_screen("not xml", "org.example")["verdict"], "first screen unknown")


if __name__ == "__main__":
    unittest.main()
