#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The same tests of the network-check lab by three ways to the same box, side by side: what an emulator's way does to
them must be known before any result from an emulator is read.

    python3 -I routes.py run linux|tap|nat|stand-in OUT [--avd NAME] [--wifi]
    python3 -I routes.py table OUT

  linux      the client as it is, in the client's place: what the others are held against
  tap        an Android emulator there, whose own packets cross the box (a TAP device; --wifi: as its Wi-Fi)
  nat        an Android emulator there, behind its own address translation
  stand-in   tap without an emulator: a namespace in its place, to try the bridge, the addresses and this program

"run" writes OUT/ROUTE/tries.jsonl, each try with its mode and when that mode began, and the lab's own logs. The emulator
is started from a read-only copy of the AVD (-read-only), with an adb server of its own, inside the lab's namespaces: it
has no way out either, and ends with the lab. "table" prints, for each mode and test, how each route's tries ended and
what the witness saw of them at the client's side of the box."""

import collections
import json
import os
import re
import shutil
import statistics
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.dont_write_bytecode = True
sys.path.insert(0, HERE)
import labmap  # noqa: E402
import test_client as client  # noqa: E402
import test_modes as modes  # noqa: E402

ROUTES = ("linux", "stand-in", "tap", "nat")
SDK = os.environ.get("ANDROID_HOME", os.path.expanduser("~/Android/sdk"))
WORK = "/run/lab"
ON_PHONE = "/data/local/tmp/network-check"
BOOT_SECONDS = 420
TRIES = 3
# Each mode with the tests that its question needs (the build plan's section 4).
ORDINARY = ("tls.a.ordinary", "udp.a.5000", "dns.net.ordinary.A")
MODES = (
    ("pass", (*ORDINARY, "tls.a.listed", "quic.a.ordinary", "ping.a", "big.a.5000", "http.a.ordinary",
              "dns.out.whoami.A", "nowhere", "get.a.ordinary.300000", "put.a.ordinary.300000", "late.a.5000.5",
              "late.a.5000.30", "late.a.5000.70")),
    ("address-reset", ("tls.c.ordinary", *ORDINARY)),
    ("address-silence", ("tls.c.ordinary", "udp.c.5000", "ping.c", *ORDINARY)),
    ("name-reset", ("tls.a.listed", "tls.a.listed.split", "tls.a.listed.tail", "tls.a.listed.stock", *ORDINARY)),
    ("name-reset-reassembled", ("tls.a.listed", "tls.a.listed.split", "tls.a.listed.tail", *ORDINARY)),
    ("name-turned", ("tls.a.listed", *ORDINARY)),
    ("host-page", ("http.a.listed", *ORDINARY)),
    ("dns-forged-race", ("dns.net.listed.A", "dns.net.listed.AAAA", *ORDINARY)),
    ("quic-name", ("quic.a.listed", "quic.a.ordinary", *ORDINARY)),
    ("rate", ("get.a.listed.200000", "put.a.listed.200000", "get.a.ordinary.200000", *ORDINARY)),
    ("cut", ("get.c.ordinary.49152", *ORDINARY)),
)
# An address nobody has (RFC 2544, RFC 3849), which the access router has no route for.
NOWHERE = {4: "198.18.0.1:443", 6: "[2001:db8:ffff::1]:443"}
GUEST_MARK = labmap.LINKS[0][5].rpartition("::")[0]


def guests(address):
    """Whether an address is on the client's link: the client's own, or a guest's behind it."""
    return address in modes.CLIENTS or address.startswith((labmap.LINKS[0][3].rpartition(".")[0] + ".", GUEST_MARK + ":")) \
        and address not in (labmap.LINKS[0][4], labmap.LINKS[0][6])


def arm(label, family):
    if label == "nowhere":
        return {"label": f"nowhere/{family}", "remote": NOWHERE[family], "tier": "address", "kind": "tls",
                "name": labmap.ORDINARY}
    return client.arm(label, family)


def in_access(*command):
    return ["nsenter", "--net=/run/netns/access", "--", *command]


class Guest:
    """What runs the client: this machine, a stand-in for an emulator, or an emulator."""

    def __init__(self, route, avd, wifi):
        self.route, self.running = route, []
        self.log = open(os.path.join(os.environ["ROUTE_OUT"], "guest.txt"), "w")
        self.before = []
        if route in ("stand-in", "tap"):
            self.bridge()
        if route == "stand-in":
            self.stand_in()
        if route in ("tap", "nat"):
            self.emulator(avd, wifi)

    def start(self, *command, **more):
        self.running.append(subprocess.Popen(command, stdout=self.log, stderr=self.log, **more))
        return self.running[-1]

    def bridge(self):
        """Puts a guest on the client's own link, with the access router giving out the addresses."""
        client4, client6 = labmap.LINKS[0][3], labmap.LINKS[0][5]
        gateway4, gateway6 = labmap.LINKS[0][4], labmap.LINKS[0][6]
        for words in ("link add br0 type bridge", "link set br0 up", "link set to-access master br0",
                      "addr flush dev to-access", f"addr add {client4}/25 dev br0", f"addr add {client6}/64 dev br0 nodad",
                      f"route replace default via {gateway4}", f"-6 route replace default via {gateway6}"):
            subprocess.run(["ip", *words.split()], check=True)
        # The access router knew the client by its link's address alone.
        for address in (client4, client6):
            subprocess.run(in_access("ip", "neigh", "del", address, "dev", "to-client"), check=True)
        with open(f"{WORK}/dnsmasq.conf", "w") as file:
            file.write("port=0\ninterface=to-client\nbind-interfaces\nno-ping\nenable-ra\n"
                       f"dhcp-leasefile={WORK}/leases\ndhcp-range=192.0.2.3,192.0.2.20,255.255.255.128,1h\n"
                       f"dhcp-range=2001:db8:1::,ra-only,64,1h\ndhcp-option=option:router,{gateway4}\n"
                       f"dhcp-option=option:dns-server,{labmap.address('net', 4)}\n")
        # -d: it stays as it is, since this namespace has no other user to become.
        self.start(*in_access("dnsmasq", "-d", f"--conf-file={WORK}/dnsmasq.conf"))

    def stand_in(self):
        for words in ("netns add guest", "link add to-guest type veth peer name eth0 netns guest",
                      "link set to-guest master br0", "link set to-guest up", "-n guest link set lo up",
                      "-n guest link set eth0 up"):
            subprocess.run(["ip", *words.split()], check=True)
        # What Android does with DHCP, by hand: any address of the range serves here. IPv6's comes by itself.
        subprocess.run("ip -n guest addr add 192.0.2.3/25 dev eth0 && ip -n guest route add default via 192.0.2.1",
                       shell=True, check=True)
        self.before = ["nsenter", "--net=/run/netns/guest", "--"]
        subprocess.run([*self.before, "sysctl", "-qw", "net.ipv4.ping_group_range=0 0"], check=True)
        self.addressed(lambda what: subprocess.run([*self.before, "sh", "-c", what],
                                                   capture_output=True, text=True).stdout)

    def addressed(self, ask, both=True):
        """Waits until the guest has its addresses and ways: without them nothing it says means anything."""
        until = time.monotonic() + 120
        while time.monotonic() < until:
            said = ask("ip route show table all; ip -6 route show table all; ip -6 addr show scope global")
            four, six = "default via" in said, "2001:db8:1:" in said and "tentative" not in said
            if four and (six or not both):
                return
            time.sleep(0.5)
        raise SystemExit("the guest got no address: see guest.txt")

    def emulator(self, avd, wifi):
        os.environ.update({"XDG_RUNTIME_DIR": f"{WORK}/xdg", "ANDROID_TMP": f"{WORK}/tmp", "TMPDIR": f"{WORK}/tmp",
                           "ANDROID_ADB_SERVER_PORT": "5999"})
        for folder in ("xdg", "tmp"):
            os.makedirs(f"{WORK}/{folder}", 0o700)
        more = []
        if self.route == "tap":
            subprocess.run(["ip", "tuntap", "add", "tap0", "mode", "tap"], check=True)
            subprocess.run(["ip", "link", "set", "tap0", "master", "br0", "up"], check=True)
            more = ["-wifi-tap" if wifi else "-net-tap", "tap0"]
        # Its own name service has nobody to ask but the lab's.
        self.start(os.path.join(SDK, "emulator/emulator"), f"@{avd}", "-read-only", "-no-snapshot", "-no-window",
                   "-no-audio", "-no-boot-anim", "-no-metrics", "-gpu", "swiftshader_indirect",
                   "-memory", "3072", "-port", "5554",
                   "-dns-server", labmap.address("net", 4), *more)
        self.adb = [os.path.join(SDK, "platform-tools/adb"), "-s", "emulator-5554"]
        until = time.monotonic() + BOOT_SECONDS
        while self.shell("getprop sys.boot_completed", bound=20) != "1":
            if time.monotonic() > until or self.running[-1].poll() is not None:
                raise SystemExit("the emulator did not boot: see guest.txt")
            time.sleep(3)
        for local, name in ((os.environ["ANDROID_CLIENT"], ""), (os.environ["LAB_CA"], ".ca"),
                            (os.environ["LAB_CERTIFICATE"], ".pem")):
            subprocess.run([*self.adb, "push", local, ON_PHONE + name], check=True, timeout=60, stdout=self.log)
        self.shell(f"chmod 755 {ON_PHONE}")
        for ask in ("getprop ro.build.fingerprint", "ip addr", "ip route show table all",
                    "ip -6 route show table all", "dumpsys connectivity --short",
                    "sysctl net.ipv4.tcp_syn_retries net.ipv4.ping_group_range"):
            print("==", ask, self.shell(ask), sep="\n", file=self.log, flush=True)
        self.addressed(self.shell, both=self.route == "tap")

    def shell(self, what, bound=60):
        try:
            return subprocess.run([*self.adb, "shell", what], capture_output=True, text=True, timeout=bound,
                                  stdin=subprocess.DEVNULL).stdout.strip()
        except subprocess.TimeoutExpired:
            return ""

    def check(self, plan):
        """The client's own words for a plan."""
        if self.route in ("tap", "nat"):
            command = [*self.adb, "shell",
                       f"LAB_CA={ON_PHONE}.ca LAB_CERTIFICATE={ON_PHONE}.pem {ON_PHONE}"]
        else:
            command = [*self.before, client.CLIENT]
        done = subprocess.run(command, input=json.dumps(plan), capture_output=True, text=True, timeout=600)
        if done.returncode:
            print(done.stderr, file=self.log, flush=True)
            raise SystemExit(f"the client ended with {done.returncode}: {done.stderr[-300:]}")
        return [json.loads(line) for line in done.stdout.splitlines()]

    def end(self):
        if self.route in ("tap", "nat"):
            subprocess.run([*self.adb, "emu", "kill"], timeout=30, stdout=self.log, stderr=self.log)
            subprocess.run([self.adb[0], "kill-server"], timeout=30, stdout=self.log, stderr=self.log)
        for process in self.running:
            process.terminate()


def switch(mode):
    """Gives the box another policy, and waits until it has it."""
    shutil.copy(os.path.join(HERE, "modes", mode + ".json"), os.environ["LAB_POLICY"])
    os.kill(int(os.environ["LAB_BOX"]), 1)
    for _ in range(200):
        if os.path.exists(os.environ["LAB_POLICY"] + ".read"):
            os.remove(os.environ["LAB_POLICY"] + ".read")
            return time.time()
        time.sleep(0.02)
    raise SystemExit("the box did not take the policy")


def inside(route, avd, wifi):
    guest = Guest(route, avd, wifi)
    try:
        with open(os.path.join(os.environ["ROUTE_OUT"], "tries.jsonl"), "w") as file:
            for mode, labels in MODES:
                began = switch(mode)
                arms = [arm(label, family) for label in labels for family in (4, 6)]
                settings = {**client.SETTINGS, "tries": TRIES, "at_once": 12, "silence_ms": 5000}
                for line in guest.check({"settings": settings, "arms": arms}):
                    if "try" in line:
                        print(json.dumps({"mode": mode, "began": began, **line}), file=file, flush=True)
                print(f"{route}: {mode} after {time.time() - began:.0f} s", file=sys.stderr, flush=True)
    finally:
        guest.end()


def run(route, out, avd, wifi):
    folder = os.path.join(os.path.realpath(out), route)
    os.makedirs(folder)
    environment = {**os.environ, "ROUTE_OUT": folder, "PATH": os.environ["PATH"] + ":/usr/sbin:/sbin"}
    if route in ("tap", "nat"):
        android = os.path.join(client.TARGET, "x86_64-linux-android/release/network-check")
        if not os.path.exists(android):
            sys.exit("the client is not built for the emulator: cargo ndk -t x86_64 --platform 29 build --release --locked "
                     "--bin network-check, in client/")
        environment["ANDROID_CLIENT"] = android
    words = ["--inside", route, avd or "-", "wifi" if wifi else "-"]
    sys.exit(subprocess.run([modes.LAB, "--out", folder, "--", "python3", "-I", os.path.join(HERE, "routes.py"), *words],
                            env=environment).returncode)


class Seen:
    """One route's run: its tries, and the packets at the client's side of the box, by the mode's time."""

    def __init__(self, folder):
        self.tries = modes.lines(os.path.join(folder, "tries.jsonl"))
        self.packets = [p for p in modes.lines(os.path.join(folder, "witness-box.jsonl")) if p["at"] == "client-side"]
        self.began = sorted({line["began"] for line in self.tries})

    def ends(self, mode, label):
        return collections.Counter(
            "done" if line["how"] == "done" and not line.get("late") else
            "done, second answer" if line["how"] == "done" else f"{line['stage']} {line['how']}"
            for line in self.tries if (line["mode"], line["try"]) == (mode, label))

    def times(self, mode, label):
        """Milliseconds a try took, and for a transfer how long its bytes were on the way."""
        took = [line["ms"] for line in self.tries if (line["mode"], line["try"]) == (mode, label) and line["how"] == "done"]
        return round(statistics.median(took)) if took else None

    def crossed(self, mode, label):
        """What came from the client to the server a test is about: connections begun, first packets sent, resets each
        way, and how the first data of each connection was cut. Of the test's own connections where their ports are the
        client's; behind an address translation, of every test's to that server in that mode ("all to that server")."""
        began = next((line["began"] for line in self.tries if line["mode"] == mode), None)
        if began is None or label.startswith("nowhere"):
            return {}
        end = next((later for later in self.began if later > began), float("inf"))
        proto, _, _, server, port = modes.flow({"probe": label.rpartition("/")[0], "family": int(label[-1]), "cport": 0})
        found, flows, first = collections.Counter(), set(), collections.defaultdict(list)
        own = {line["cport"] for line in self.tries
               if (line["mode"], line["try"]) == (mode, label) and "cport" in line}
        ports = {p["sport"] for p in self.packets if began <= p["t"] < end and guests(p["src"])}
        translated = proto != "fragment" and not own & ports
        for p in self.packets:
            if not translated and own and (p["sport"] if guests(p["src"]) else p["dport"]) not in own:
                continue
            if not began <= p["t"] < end or p["proto"] != proto:
                continue
            up = guests(p["src"])
            if (p["dst"], p["dport"]) != (server, port) if up else (p["src"], p["sport"]) != (server, port):
                continue
            key = p["src"] if up else p["dst"], p["sport"] if up else p["dport"]
            if up:
                flows.add(key)
                found["first packets"] += p["flags"] & 18 == 2
                if p["size"] and len(first[key]) < 2:
                    first[key].append(p["size"])
            found["resets " + ("up" if up else "down")] += bool(p["proto"] == "tcp" and p["flags"] & 4)
        if not flows:
            return {}
        found["connections"] = len(flows)
        return {**({"all to that server": True} if translated else {}),
                **{key: count for key, count in found.items() if count},
                "first data": sorted({tuple(sizes) for sizes in first.values()})[:4]}


def table(out):
    routes = {route: Seen(os.path.join(out, route)) for route in ROUTES
              if os.path.exists(os.path.join(out, route, "tries.jsonl"))}
    if "linux" not in routes:
        sys.exit("there is no linux run to hold the others against")
    for mode, labels in MODES:
        print(f"\n== {mode}")
        for label in (f"{label}/{family}" for label in labels for family in (4, 6)):
            held = routes["linux"].ends(mode, label)
            for route, seen in routes.items():
                ends = seen.ends(mode, label)
                same = " " if set(ends) == set(held) else "*"
                said = ", ".join(f"{how} {count}" for how, count in sorted(ends.items())) or "no try"
                print(f"{same} {label:32} {route:9} {said:34} {seen.times(mode, label) or '-':>6} ms  "
                      f"{seen.crossed(mode, label)}")


def main():
    words = sys.argv[1:]
    if words[:1] == ["--inside"]:
        inside(words[1], words[2], words[3] == "wifi")
    elif words[:1] == ["run"] and len(words) >= 3 and words[1] in ROUTES:
        avd = words[words.index("--avd") + 1] if "--avd" in words else None
        if words[1] in ("tap", "nat") and not (avd and re.fullmatch(r"[\w.-]+", avd)):
            sys.exit("name the AVD: --avd NAME")
        run(words[1], words[2], avd, "--wifi" in words)
    elif words[:1] == ["table"] and len(words) == 2:
        table(words[1])
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
