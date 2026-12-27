# SPDX-License-Identifier: Apache-2.0
"""What the runner reads of the phone, and what it lets through of an answer (reads.py), and the private check (private.py). The answers are in the words of a real Android 11, with made-up
names, numbers and addresses."""
import os
import subprocess
import sys
import tempfile
import unittest

import private
import reads
import tracefile

WIFI = '  NetworkAgentInfo{ ni{[type: WIFI[], state: CONNECTED/CONNECTED, extra: ]}  network{100}  nc{[ Transports: WIFI Capabilities: INTERNET&NOT_VPN SSID: "HomeWifi" ]}}'
# The other order of its parts, as study 1's emulator of Android 11 had it.
VPN = "  NetworkAgentInfo{network{102} handle{1} ni{[type: VPN[], state: CONNECTED/CONNECTED, extra: ]} lp{{InterfaceName: tun0 }} nc{[ Transports: WIFI|VPN OwnerUid: 10303 ]}}"
HOME = "Active default network: 100\n"


class Reads(unittest.TestCase):
    def test_networks(self):
        self.assertEqual(reads.networks(f"{HOME}{WIFI}\n", "10303"), ["wifi 100", "vpns 0"])
        self.assertEqual(reads.networks(f"{HOME}{WIFI}\n{VPN}\n", "10303"), ["wifi 100", "vpns 1", "vpn 102 ours"])
        self.assertEqual(reads.networks(f"{HOME}{WIFI}\n{VPN}\n", "10304"), ["wifi 100", "vpns 1", "vpn 102 other"])
        # Under the VPN Android may name the VPN itself as the default network.
        self.assertEqual(reads.networks(f"Active default network: 102\n{WIFI}\n{VPN}\n", "10303")[0], "wifi 100")
        for away in (WIFI.replace("CONNECTED/CONNECTED", "DISCONNECTED/DISCONNECTED"), WIFI.replace("WIFI[]", "MOBILE[LTE]"), WIFI.replace("network{100}", "network{99}")):
            self.assertEqual(reads.networks(f"{HOME}{away}\n", "1")[0], "wifi -")
        for nothing in ("", WIFI, HOME):
            self.assertRaises(ValueError, reads.networks, nothing, "1")

    def test_the_engine(self):
        text = """running true
            private-dns strict dns.example.net
            routes-held false
            addresses COMMON 10.1.10.1 192.168.7.23
            counters-since 36987
            running maybe com.example.bank
            flow-route 10301 direct 9
            flow-route 10302 tool 2
            flow-route 10302 to-192.168.7.9 1
            flow-route 10777 direct 14
            flow-route 1051 tool 3"""
        self.assertEqual(reads.engine(text, ("10301", "10302")), ["running true", "routes-held false", "counters-since 36987", "way 10301 direct 9", "way 10302 tool 2", "way 10302 another 1", "way-others 17"])

    def test_the_observer(self):
        change = "sensor-ops-change at=9 prev=- op=record_audio app={} uid={} mode=0 running=false fg=1:-1 bg=- states=200:1:2,400:3:4 parts=200/1/0:1:2"
        session = "sensor-session n=1 kind=mic key=33 source=MIC start=1 end=open silenced=1:false|2:true screen_start=on lock_start=unlocked mode_start=NORMAL candidates={}/fgs-typed+in-use/granted/1;{}/keyboard/denied/6"
        ours = "org.visadahyu.lab.recorder.a"
        text = "\n".join([session.format(ours, "com.example.keys"), change.format(ours, 10301), change.format("com.example.bank", 10777), change.format("com.example.keys", 10778), change.format("other3", "-"),
                          "sensor-ops-failed at=9 op=record_audio result=refused error=SecurityException:_uid_10777", "sensor-ops-change at=9 prev=8 op=record_audio app=com.example.bank gone=true",
                          "sensor-note HomeWifi", "sensor-session n=2 kind=camera key=0 start=1 end=2 screen_start=on lock_start=- mode_start=NORMAL screen_end=on lock_end=- mode_end=NORMAL candidates=- candidates_end=-",
                          "sensor-session n=3 kind=mic key=41 source=MIC start=1 end=2 silenced=1:- screen_start=on lock_start=unlocked mode_start=- screen_end=off lock_end=locked mode_end=- at_observer_start=true candidates=-", "sensor-mode at=9 mode=NORMAL by=192.168.7.23", "someone said sensor-mode at=9", session.format(ours, "com.example.keys/HomeWifi")])
        self.assertEqual(reads.observer(text), [
            session.format(ours, "other-1"), change.format(ours, 10301),
            # Two of them stay two, one stays itself, and the build's own stand-ins are as they were.
            change.format("other-2", "-"), change.format("other-1", "-"), change.format("other3", "-"),
            "sensor-ops-failed at=9 op=record_audio result=refused", "sensor-ops-change at=9 prev=8 op=record_audio app=other-2 gone=true",
            # A camera's, and one that was open when the observer began and of whose silence Android said nothing: all that SensorLog.kt may write.
            "sensor-session n=2 kind=camera key=0 start=1 end=2 screen_start=on lock_start=- mode_start=NORMAL screen_end=on lock_end=- mode_end=NORMAL candidates=- candidates_end=-",
            "sensor-session n=3 kind=mic key=41 source=MIC start=1 end=2 silenced=1:- screen_start=on lock_start=unlocked mode_start=- screen_end=off lock_end=locked mode_end=- at_observer_start=true candidates=-",
            "withheld 3"])

    def test_the_log(self):
        line = "         1798315625.424  6109  6140 I ShapesLab: session=c09-a30-1.A result="
        text = "\n".join([line + "begun", line + "ok sent=2400 late=0 failed=0", line + "failed error=ConnectException failed to connect to /192.168.7.5 (port 18850) from /192.168.7.23 (port 40000)",
                          line + "refused error=another-is-playing", "         1798315625.424  6109  6140 I OtherApp: session=x result=ok sent=1", "         1798315625.424  6109  6140 E AndroidRuntime: com.example.bank"])
        self.assertEqual([one.split(" ", 2)[2] for one in reads.log(text)], ["result=begun", "result=ok sent=2400 late=0 failed=0", "result=failed error=ConnectException", "result=refused error=another-is-playing"])

    def test_the_peers_words(self):
        for line, clean in (("peer ready on 192.168.7.5:18850", "peer ready on ADDRESS:18850"), ("session goes: c10-a30-1.B 1798315627720", None), ("session failed: c01-a30-1.A: TimeoutError: timed out", None),
                            ("x: OSError: fe80::1%wlan0: no", "x: OSError: ADDRESS: no"), ("at 12:30:01 02:11:22:33:44:55", "at 12:30:01 ADDRESS")):
            self.assertEqual(reads.clean(line), clean or line)

    def test_the_microphone(self):
        audio, record = "RecordActivityMonitor dump time: 3:12:11 PM\nriid 7; active? {}\n", "Current AppOps Service state:\n  Package x:\n      RECORD_AUDIO (allow):\n{}"
        read = lambda a, r: reads.microphone(f"{a}@record\n{r}")
        self.assertEqual(read(audio.format("false"), record.format("")), ["recording 0", "running 0"])
        self.assertEqual(read(audio.format("true"), record.format("        Running start at: +2s\n")), ["recording 1", "running 1"])
        # A dump that did not come is no word that nobody records.
        self.assertEqual(read("", ""), ["recording unread", "running unread"])

    def test_this_computers_address(self):
        mine = "1: lo    inet 127.0.0.1/8 scope host lo\n2: enp5s0    inet 192.168.7.5/24 brd 192.168.7.255 scope global\n3: docker0    inet 172.17.0.1/16 scope global\n4: x    inet 192.168.7.23/32 scope global"
        self.assertEqual(reads.own(f"192.168.7.23/24\n{mine}"), ["192.168.7.5"])
        for other in ("192.168.8.23/24", "10.0.0.7/8", ""):
            self.assertRaises(ValueError, reads.own, f"{other}\n{mine}")

    def test_an_error_says_nothing(self):
        done = subprocess.run([sys.executable, "-I", "-B", reads.__file__, "own"], input="192.168.7.23/x\nHomeWifi", capture_output=True, text=True)
        self.assertEqual((done.returncode, done.stdout, done.stderr), (1, "", "reads.py: a reading failed (NetmaskValueError)\n"))


class Private(unittest.TestCase):
    GIVEN = "\n".join(["@serial", "R00FAKE0XYZ", "@phone", "30: wlan0    inet 192.168.7.23/24 scope global", "30: wlan0    inet6 fe80::1234:56ff:fe78:9abc/64 scope link", "30: wlan0: mtu 1500 link/ether 02:11:22:33:44:55 brd ff",
                       "@here", "2: enp5s0    inet 192.168.7.5/24 scope global", "1: lo    inet 127.0.0.1/8", "@wifi", 'mWifiInfo SSID: "Home Wifi", BSSID: 0a:bb:cc:dd:ee:ff, MAC: 02:11:22:33:44:55', 'SSID: "Another", BSSID: x',
                       "@packages", "package:com.example.bank uid:10777", "package:org.visadahyu.lab.recorder.a uid:10301", "package:android uid:1000"])

    def test_what_it_comes_to_know(self):
        what, lacks = private.known(self.GIVEN)
        self.assertEqual(what, [("address", "192.168.7.23"), ("address", "192.168.7.5"), ("address", "fe80::1234:56ff:fe78:9abc"), ("mac", "02:11:22:33:44:55"), ("package", "com.example.bank"),
                                ("serial", "R00FAKE0XYZ"), ("wifi", "Home Wifi")])
        self.assertEqual(lacks, [])
        for written, name in (('"Home Wifi"', "Home Wifi"), ("Home Wifi", "Home Wifi"), ("<none>", None), ("<unknown ssid>", None), ('""', None)):
            given = private.known(self.GIVEN.replace('"Home Wifi"', written))
            self.assertEqual(([one for kind, one in given[0] if kind == "wifi"], given[1]), ([name], []) if name else ([], [private.NO_NAME]), written)
        # What was not read cannot be looked for, and that is no clean bill. Of the Wi-Fi's name it is said how this phone may write it, and what to do.
        for gone, words in (("R00FAKE0XYZ", "the serial"), ("Home Wifi", private.NO_NAME), ("com.example.bank", "the other apps' names"), ("link/ether 02:11:22:33:44:55", "the phone's own device address"),
                            ("inet 192.168.7.5/24", "this computer's addresses")):
            self.assertEqual(private.known(self.GIVEN.replace(gone, ""))[1], [words])

    def test_what_it_finds(self):
        what = private.known(self.GIVEN)[0]
        for text, kinds in (
            ("serial R00FAKE0XYZ", {"the serial"}), ("at 192.168.7.23:18850", {"an address"}), ("from /10.4.5.6", {"an address"}), ("x fe80::1234:56ff:fe78:9abc%wlan0", {"an address"}), ("2001:db8::7", {"an address"}),
            ("02:11:22:33:44:55", {"a device's own address"}), ("0a-bb-cc-dd-ee-ff", {"a device's own address"}), ("id 021122334455", {"a device's own address"}), ('on "Home Wifi"', {"the Wi-Fi's name"}),
            ("app=com.example.bank", {"another app's name"}), ("uid=10777", {"another app's UID"}), ("OwnerUid: 10777", {"another app's UID"}), ("u0a777", {"another app's UID"}), ("way 10777 direct 3", {"another app's UID"}),
            ("B 10777", {"another app's UID"}), (' "uids": {\n  "B": 10777,\n  "A": 10301\n }', {"another app's UID"}),
            # Their own numbers and names, and what only looks like one.
            ("A 10301\nuid=10301 way 10301 direct 3", set()), ("app=org.visadahyu.lab.recorder.a", set()), ("received u 3060 318455\ns\t60000077\t10777", set()), ("states=200:1798316237126:60031", set()),
            ("silenced=1798316423340:false|1798316423341:true 07:56:07 127.0.0.1", set()), ("com.example.banks", set()),
        ):
            self.assertEqual(private.found(text.encode(), what, {10301, 10302, 10303}), kinds, text)

    def test_a_trace_and_a_files_name(self):
        what = private.known(self.GIVEN)[0]
        with tempfile.TemporaryDirectory() as folder:
            for uid, finds in ((10301, []), (10777, [(os.path.join(os.path.basename(folder), "engine-0.bin"), "another app's UID")])):
                tracefile.write(os.path.join(folder, "engine-0.bin"), tracefile.Trace(1, 1, [tracefile.Packet(1, 1, 1, uid, False, 10, 38)]))
                self.assertEqual(private.look(what, {10301}, [folder]), finds)
            # One that was cut is told in words of its own, and not as an error without any.
            os.truncate(os.path.join(folder, "engine-0.bin"), 60)
            self.assertEqual(private.look(what, {10301}, [folder]), [(os.path.join(os.path.basename(folder), "engine-0.bin"), "a packet trace that is not whole, and so cannot be searched,")])
            os.remove(os.path.join(folder, "engine-0.bin"))
            with open(os.path.join(folder, "R00FAKE0XYZ.txt"), "w", encoding="ascii"):
                pass
            self.assertEqual(private.look(what, {10301}, [folder]), [(os.path.basename(folder), "the serial, as a file's name,")])


if __name__ == "__main__":
    unittest.main()
