#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Tests of routes.py that need no emulator: what it takes for a result, whose packets it takes for a route's, and, for
real, the two routes without an emulator side by side.

    python3 -I test_routes.py [CLASS[.TEST] ...]"""

import contextlib
import io
import json
import os
import signal
import subprocess
import sys
import tempfile
import time
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.dont_write_bytecode = True
sys.path.insert(0, HERE)
import routes  # noqa: E402

# An SDK whose emulator is a namespace (with a TAP device) or nothing at all (without), and whose adb runs what it is told
# there: the way through routes.py is the real one, the phone is not.
EMULATOR = """#!/bin/sh
echo "emulator $*" >>"$ROUTE_OUT/told.txt"
case "$*" in *tap0*)
    ip netns add guest
    ip link add to-guest type veth peer name eth0 netns guest
    ip link set to-guest master br0; ip link set to-guest up
    ip -n guest link set lo up; ip -n guest link set eth0 up
    case "$*" in *-wifi-tap*) ip -n guest addr add 192.0.2.9/25 dev eth0; ip -n guest route add default via 192.0.2.1 ;;
        # The modem's link: its own address and way, in a table of its own as Android has it, a moment after the boot.
        *) (sleep 2; ip -n guest addr add 10.0.2.15/8 dev eth0; ip -n guest rule add lookup 1015 pref 1000
            ip -n guest route add 10.0.2.0/24 dev eth0 table 1015
            ip -n guest route add default via 10.0.2.2 dev eth0 table 1015) & ;; esac
    nsenter --net=/run/netns/guest sysctl -qw net.ipv4.ping_group_range="0 0" ;;
esac
touch "$ROUTE_OUT/booted"
while [ ! -e "$ROUTE_OUT/killed" ]; do sleep 0.1; done
echo "emulator ended by itself" >>"$ROUTE_OUT/told.txt"
"""
ADB = """#!/bin/bash
echo "adb USB=$ADB_USB LIBUSB=$ADB_LIBUSB MDNS=$ADB_MDNS PORT=$ANDROID_ADB_SERVER_PORT $*" >>"$ROUTE_OUT/told.txt"
[ "$1" != -s ] || shift 2
place="$ROUTE_OUT/phone"; mkdir -p "$place"
getprop() { [ ! -e "$ROUTE_OUT/booted" ] || echo 1; }
settings() { :; }; svc() { :; }; cmd() { :; }; dumpsys() { :; }
id() { [ -e "$ROUTE_OUT/root" ] && echo 0 || echo 2000; }
export -f getprop settings svc cmd dumpsys id
case "$1" in
    push) cp "$2" "$place/${3##*/}" ;;
    root) touch "$ROUTE_OUT/root" ;;
    unroot) rm "$ROUTE_OUT/root" ;;
    shell) words="${2//\\/data\\/local\\/tmp/$place}"
        if [ -e /run/netns/guest ]; then exec nsenter --net=/run/netns/guest -- bash -c "$words"; fi
        exec bash -c "$words" ;;
    emu) touch "$ROUTE_OUT/killed" ;;
esac
"""
ROUTES = ["python3", "-I", os.path.join(HERE, "routes.py")]


def printed(out):
    said = io.StringIO()
    with contextlib.redirect_stdout(said):
        try:
            routes.table(out)
        except SystemExit as end:
            print("END", end.code)
    return said.getvalue()


class Results(unittest.TestCase):
    def setUp(self):
        self.out = tempfile.mkdtemp(prefix="network-check-")
        self.addCleanup(subprocess.run, ["rm", "-r", self.out], check=True)

    def route(self, name, code, families=(4, 6), without=()):
        folder = os.path.join(self.out, name)
        os.makedirs(folder)
        tries = "".join(json.dumps({"mode": "pass", "began": 1.0, "try": f"tls.a.ordinary/{family}", "how": "done",
                                    "stage": "answer", "ms": 5, "cport": 7}) + "\n" for family in families)
        for file, text in (("tries.jsonl", tries), ("witness-box.jsonl", '{"at": "end", "missed": 0}\n'),
                           ("route.json", json.dumps({"families": families})), ("end.json", json.dumps({"exit": code}))):
            if file not in without and not (file == "end.json" and code is None):
                with open(os.path.join(folder, file), "w") as out:
                    out.write(text)

    def test_only_a_route_that_ended_well_is_shown(self):
        self.route("linux", 0)
        self.route("stand-in", 98)
        self.route("tap", None, without=("witness-box.jsonl",))
        self.route("nat", 143, without=("witness-box.jsonl",))
        said = printed(self.out)
        self.assertIn("linux: ended well", said)
        for route, why in (("stand-in", "void"), ("tap", "did not end"), ("nat", "stopped")):
            self.assertRegex(said, f"(?m)^{route}: NOT A RESULT, left out: .*{why}")
            self.assertNotRegex(said, f"(?m)^[ *] .* {route} ")

    def test_nothing_is_held_against_a_bad_run(self):
        self.route("linux", 98)
        self.route("tap", 0)
        said = printed(self.out)
        self.assertIn("linux: NOT A RESULT", said)
        self.assertIn("END there is no good linux run", said)
        self.assertNotIn("== pass", said)

    def test_a_missing_family_is_said_and_not_shown(self):
        self.route("linux", 0)
        self.route("nat", 0, families=(4,))
        said = printed(self.out)
        self.assertRegex(said, "(?m)^nat: ended well; it had no IPv6")
        self.assertRegex(said, r"(?m)^  tls.a.ordinary/4 +nat ")
        self.assertNotRegex(said, r"(?m)tls.a.ordinary/6 +nat ")

    def test_whose_packets_are_a_routes(self):
        for route, family, address, is_its in (
                ("tap", 4, "192.0.2.3", True), ("tap", 4, "192.0.2.2", False), ("tap", 4, "192.0.2.1", False),
                ("tap", 4, "192.0.2.130", False), ("tap", 6, "2001:db8:1::5", True), ("tap", 6, "2001:db8:1::2", False),
                ("tap", 6, "2001:db8:a::1", False), ("nat", 4, "192.0.2.2", True), ("nat", 4, "192.0.2.3", False),
                ("linux", 6, "2001:db8:1::2", True)):
            self.assertIs(routes.own_address(route, family, address), is_its, (route, address))


class Real(unittest.TestCase):
    def test_a_guest_sends_as_the_client_does(self):
        with tempfile.TemporaryDirectory(prefix="network-check-") as out:
            running = [subprocess.Popen([*ROUTES, "run", route, out, "--short"], stderr=subprocess.PIPE, text=True)
                       for route in ("linux", "stand-in")]
            for run in running:
                said = run.communicate(timeout=300)[1]
                self.assertEqual(run.returncode, 0, said)
            said = printed(out)
        self.assertIn("linux: ended well\nstand-in: ended well\n", said)
        self.assertEqual([line for line in said.splitlines() if line.startswith("*")], [])
        self.assertGreater(said.count(" stand-in "), 80)

    def test_the_emulators_two_routes_with_a_made_up_one(self):
        """All that routes.py does with an emulator, but for the emulator: what it tells it and its adb, how it waits, proves
        the way, runs the client, and ends it."""
        with tempfile.TemporaryDirectory(prefix="network-check-") as place:
            for name, text in (("emulator/emulator", EMULATOR), ("platform-tools/adb", ADB)):
                os.makedirs(os.path.dirname(os.path.join(place, "sdk", name)))
                with open(os.path.join(place, "sdk", name), "w") as file:
                    file.write(text)
                os.chmod(file.name, 0o755)
            for folder in ("release", "x86_64-linux-android/release"):
                os.makedirs(os.path.join(place, "target", folder))
                for name in ("network-check", "lab-peer"):
                    os.symlink(os.path.join(routes.client.TARGET, "release", name),
                               os.path.join(place, "target", folder, name))
            out, modem = os.path.join(place, "out"), os.path.join(place, "modem")
            environment = {**os.environ, "ANDROID_HOME": os.path.join(place, "sdk"),
                           "CARGO_TARGET_DIR": os.path.join(place, "target")}
            running = [subprocess.Popen([*ROUTES, "run", *words, "--short"], stderr=subprocess.PIPE, text=True,
                                        env=environment)
                       for words in (["linux", out], ["nat", out, "--avd", "a"], ["tap", out, "--avd", "a", "--wifi"],
                                     ["linux", modem], ["tap", modem, "--avd", "a"])]
            for run in running:
                said = run.communicate(timeout=300)[1]
                self.assertEqual(run.returncode, 0, said)
            # Behind the modem the guest gets the link's address by hand, as root, and the client does not run as root.
            said = printed(modem)
            self.assertIn("linux: ended well\ntap: ended well\n", said)
            self.assertEqual([line for line in said.splitlines() if line.startswith("*")], [])
            with open(os.path.join(modem, "tap", "guest.txt")) as file:
                guest = file.read()
            self.assertIn("== renumbered in table 1015", guest)
            self.assertIn('"4": "192.0.2.3"', guest)
            with open(os.path.join(modem, "tap", "told.txt")) as file:
                told = [line.split("emulator-5554 ", 1)[-1] for line in file.read().splitlines()]
            self.assertTrue(any("-net-tap tap0" in line for line in told), told)
            self.assertLess(told.index("root"), told.index("unroot"))
            client = [n for n, line in enumerate(told) if "network-check.ca LAB_CERTIFICATE" in line]
            self.assertTrue(client and min(client) > told.index("unroot"), told)
            said = printed(out)
            self.assertIn("linux: ended well\ntap: ended well\nnat: ended well\n", said)
            self.assertEqual([line for line in said.splitlines() if line.startswith("*")], [])
            for route in ("tap", "nat"):
                with open(os.path.join(out, route, "told.txt")) as file:
                    told = file.read().splitlines()
                # The emulator and the first adb begin at once: whose line comes first is chance.
                first = next(line for line in told if line.startswith("emulator @"))
                self.assertIn("@a -read-only", first)
                self.assertEqual("-wifi-tap tap0" in first, route == "tap")
                self.assertTrue(all(line.startswith("adb USB=0 LIBUSB=0 MDNS=0 PORT=5999 ") for line in told
                                    if line.startswith("adb")), told)
                self.assertIn("emulator ended by itself", told)
                self.assertFalse(os.path.exists(os.path.join(out, route, "tmp")))

    def test_a_route_that_is_not_the_one_named_stops(self):
        """The client's own packets offered as a guest's: what would happen if an emulator's Wi-Fi went round the TAP."""
        with tempfile.TemporaryDirectory(prefix="network-check-") as out:
            script = "import sys; sys.dont_write_bytecode = True; sys.path.insert(0, sys.argv[1]); import routes; " \
                     "guest = routes.Guest('stand-in'); guest.proof()"
            done = subprocess.run([routes.modes.LAB, "--", "python3", "-I", "-c", script, HERE], capture_output=True,
                                  text=True, timeout=60, env={**os.environ, "ROUTE_OUT": out})
            self.assertEqual(done.returncode, 1)
            self.assertIn("not the way of stand-in: a datagram left from 192.0.2.2", done.stderr)

    def test_a_route_out_of_time_says_so(self):
        with tempfile.TemporaryDirectory(prefix="network-check-") as out:
            run = subprocess.Popen(["timeout", "20m", *ROUTES, "run", "linux", out], stderr=subprocess.PIPE, text=True)
            tries = os.path.join(out, "linux", "tries.jsonl")
            until = time.monotonic() + 60
            while not os.path.exists(tries) and time.monotonic() < until:
                time.sleep(0.1)
            run.send_signal(signal.SIGTERM)
            run.communicate(timeout=60)
            self.assertIn("linux: NOT A RESULT, left out: stopped before its end", printed(out))


if __name__ == "__main__":
    unittest.main()
