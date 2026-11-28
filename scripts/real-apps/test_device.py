# SPDX-License-Identifier: Apache-2.0
"""Tests of the phone's identity check, adb-ui.sh's call check and the dumps' parsers, on synthetic dumps: a phone in
a call, one idle, one ringing and ones that cannot be parsed (audit-T-plan C1, C-3, C-6, C-7, C-11)."""
import os
import subprocess
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import device  # noqa: E402

PHONES = {"R0000LAB": "SM-A405FN"}
IDLE_TELEPHONY = "  Phone Id=0\n  mCallState=0\n  mRingingCallState=0\n  Phone Id=1\n  mCallState=0\n"
IN_CALL_TELEPHONY = "  Phone Id=0\n  mCallState=2\n  Phone Id=1\n  mCallState=0\n"
RINGING_TELEPHONY = "  mCallState=1\n"
AUDIO_11 = "\nAudio mode: \n- mode (internal) = NORMAL\n- mode (external) = NORMAL\n"
AUDIO_12 = "\nAudio mode: \n- requested mode = NORMAL\n- actual mode = NORMAL\n- mode owner: none\n"
AUDIO_CALL = "\nAudio mode: \n- requested mode = IN_CALL\n- actual mode = IN_CALL\n"
AUDIO_VOIP = "\nAudio mode: \n- requested mode = NORMAL\n- actual mode = IN_COMMUNICATION\n"


def call_idle_reading(telephony, audio):
    script = f'. "{device.ADB_UI}"; call_idle_reading "$1" "$2"'
    return subprocess.run(["bash", "-c", script, "test", telephony, audio]).returncode == 0


class Identity(unittest.TestCase):
    def test_refusals(self):
        self.assertIn("not set", device.judge_phone("", "", [], "", PHONES))
        self.assertIn("network", device.judge_phone("192.168.1.5:5555", "192.168.1.5:5555", [], "", PHONES))
        self.assertIn("network", device.judge_phone("adb-R0000LAB-abc._adb-tls-connect._tcp", "x", [], "", PHONES))
        self.assertIn("another device", device.judge_phone("R0000LAB", "R1111", [], "SM-A405FN", PHONES))
        self.assertIn("not listed", device.judge_phone("R2222", "R2222", [], "SM-A566B", PHONES))
        self.assertIn("model", device.judge_phone("R0000LAB", "R0000LAB", [], "SM-A566B", PHONES))
        self.assertIn("emulator", device.judge_phone("emulator-5554", "emulator-5554", ["", "0"], "x", PHONES))

    def test_accepted(self):
        self.assertIsNone(device.judge_phone("R0000LAB", "R0000LAB", ["", ""], "SM-A405FN", PHONES))
        self.assertIsNone(device.judge_phone("emulator-5554", "emulator-5554", ["1"], "sdk", PHONES))

    def test_lab_phones_file(self):
        import tempfile
        with tempfile.NamedTemporaryFile("w", delete=False) as f:
            f.write("# the lab's phones\nR0000LAB SM-A405FN  # the A40\n\n")
        try:
            self.assertEqual(device.listed_phones(f.name), {"R0000LAB": "SM-A405FN"})
        finally:
            os.unlink(f.name)


class CallCheck(unittest.TestCase):
    def test_idle_passes(self):
        self.assertTrue(call_idle_reading(IDLE_TELEPHONY, AUDIO_11))
        self.assertTrue(call_idle_reading(IDLE_TELEPHONY, AUDIO_12))
        self.assertTrue(call_idle_reading("mCallState=0", "  mMode=MODE_NORMAL\n"))

    def test_in_a_call_or_ringing_fails(self):
        self.assertFalse(call_idle_reading(IN_CALL_TELEPHONY, AUDIO_12))
        self.assertFalse(call_idle_reading(RINGING_TELEPHONY, AUDIO_12))
        self.assertFalse(call_idle_reading(IDLE_TELEPHONY, AUDIO_CALL))
        self.assertFalse(call_idle_reading(IDLE_TELEPHONY, AUDIO_VOIP))  # a messenger's call

    def test_unparsable_fails_closed(self):
        self.assertFalse(call_idle_reading("", AUDIO_12))
        self.assertFalse(call_idle_reading("no call state here", AUDIO_12))
        self.assertFalse(call_idle_reading("mCallState=", AUDIO_12))
        self.assertFalse(call_idle_reading("mCallState=x", AUDIO_12))
        self.assertFalse(call_idle_reading(IDLE_TELEPHONY, ""))
        self.assertFalse(call_idle_reading(IDLE_TELEPHONY, "Audio mode:\n- actual mode = \n"))

    def test_install_from_play_checks_before_each_input(self):
        with open(device.ADB_UI, encoding="utf-8") as f:
            text = f.read()
        body = text[text.index("install_from_play() {"):]
        body = body[:body.index("\n}\n")]
        self.assertTrue(body.split("\n")[1].strip().startswith("call_idle"))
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
