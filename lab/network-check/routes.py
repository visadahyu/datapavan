#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The same tests of the network-check lab by three ways to the same box, side by side: what an emulator's way does to
them must be known before any result from an emulator is read.

    python3 -I routes.py run linux|tap|nat|stand-in OUT [--avd NAME] [--wifi] [--short]
    python3 -I routes.py table OUT

  linux      the client as it is, in the client's place: what the others are held against
  tap        an Android emulator there, whose own packets cross the box (a TAP device, behind the modem it makes up; the
             guest is given the link's address by hand, as root). --wifi: as its Wi-Fi, by DHCP. Emulator 37.3.10 takes
             -wifi-tap and does not use it (seen on Android 12 and 15): the run then stops, for want of an address
  nat        an Android emulator there, behind its own address translation
  --short    one try of each and none of the long waits: to try the program, not a result
  stand-in   tap without an emulator: a namespace in its place, to try the bridge, the addresses and this program

"run" writes OUT/ROUTE/tries.jsonl, each try with its mode and when that mode began, the lab's own logs and, last of all,
end.json: how the run ended. The emulator is started from a read-only copy of the AVD (-read-only), with an adb server of
its own that looks for no USB device, inside the lab's namespaces: it has no way out either, and ends with the lab.
Before anything is counted a datagram of each IP family must reach the access router from the address this route's
packets have (Guest.proof): otherwise the run stops, or goes on without IPv6 and says so.
"table" prints, for each mode and test, how each route's tries ended and what the witness saw of them at the client's side
of the box, for the routes that ended well; the others are named with what is wrong, and never shown as results."""

import collections
import ipaddress
import json
import os
import re
import shutil
import signal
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
BOOT_SECONDS = 720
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
CLIENT = {4: labmap.LINKS[0][3], 6: labmap.LINKS[0][5]}
# What a guest on the client's link is given: a range by DHCP, any address of the prefix by itself.
GIVEN = {4: ("192.0.2.3", "192.0.2.20"), 6: "2001:db8:1::/64"}
# The emulator's modem gives its link 10.0.2.15 and a way by 10.0.2.2, whatever is behind the TAP device, and asks no DHCP. This
# gives the link an address of the range and the lab's access router, in the table where Android looks the network up (a number to the
# shell's user, a name to root).
RENUMBER = r"""
table=$(ip route show table all | sed -n 's/^default via 10\.0\.2\.2 dev eth0 table \([^ ]*\).*/\1/p' | head -n 1)
old=$(ip -4 addr show dev eth0 | sed -n 's/^ *inet \(10\.0\.2\.15\/[0-9]*\) .*/\1/p' | head -n 1)
[ -n "$table" ] && [ -n "$old" ] || { echo "table: $table, address: $old"; exit 1; }
ip addr add GUEST/25 dev eth0 && ip addr del $old dev eth0 &&
    ip route replace 192.0.2.0/25 dev eth0 table $table && ip route replace default via GATEWAY dev eth0 table $table &&
    echo renumbered in table $table
""".replace("GUEST", GIVEN[4][0]).replace("GATEWAY", labmap.LINKS[0][4])
USB_OFF = {"ADB_USB": "0", "ADB_LIBUSB": "0", "ADB_MDNS": "0", "ADB_MDNS_AUTO_CONNECT": "0"}


def of_a_guest(address):
    """Whether an address is one the access router gave to a guest, not the client's own nor a router's."""
    at = ipaddress.ip_address(address)
    if at.version == 4:
        low, high = map(ipaddress.ip_address, GIVEN[4])
        return low <= at <= high
    return at in ipaddress.ip_network(GIVEN[6]) and address not in (CLIENT[6], labmap.LINKS[0][6])


def own_address(route, family, address):
    """Whether a packet from this address left as this route's packets must."""
    return of_a_guest(address) if route in ("tap", "stand-in") else address == CLIENT[family]


def arm(label, family):
    if label == "nowhere":
        return {"label": f"nowhere/{family}", "remote": NOWHERE[family], "tier": "address", "kind": "tls",
                "name": labmap.ORDINARY}
    return client.arm(label, family)


def in_access(*command):
    return ["nsenter", "--net=/run/netns/access", "--", *command]


# Says where the first datagram to an address's port 5000 comes from, within 4 s, on the access router's side of the
# client's link; an empty line first, when it listens.
LOOK = """
import socket, sys, time
sys.dont_write_bytecode = True
sys.path.insert(0, sys.argv[1])
import packet as pk
tap = socket.socket(socket.AF_PACKET, socket.SOCK_DGRAM, socket.htons(3))
tap.bind(("to-client", 3))
print(flush=True)
until = time.monotonic() + 4
while (left := until - time.monotonic()) > 0:
    tap.settimeout(left)
    try:
        raw, _ = tap.recvfrom(65535)
    except TimeoutError:
        break
    p = pk.parse(raw)
    if p and p.proto == pk.UDP and (p.dst, p.dport) == (sys.argv[2], 5000):
        print(p.src)
        break
"""


class Guest:
    """What runs the client: this machine, a stand-in for an emulator, or an emulator."""

    def __init__(self, route):
        self.route, self.running, self.phone = route, [], None
        self.log = open(os.path.join(os.environ["ROUTE_OUT"], "guest.txt"), "w")
        self.before, self.families = [], (4, 6)

    def begin(self, avd, wifi):
        if self.route in ("stand-in", "tap"):
            self.bridge()
        if self.route == "stand-in":
            self.stand_in()
        if self.route in ("tap", "nat"):
            self.emulator(avd, wifi)
        self.proof()

    def proof(self):
        """Sends a datagram of each family and looks, at the access router, whose address it has. A route whose IPv4 does
        not leave as it must is no such route; one without IPv6 goes on without it."""
        seen = {}
        for family in (4, 6):
            for _ in range(3):
                seen[family] = self.leaves_from(family)
                if seen[family]:
                    break
        print("== the datagrams came from", json.dumps(seen), file=self.log, flush=True)
        wrong = [address for family, address in seen.items()
                 if address and not own_address(self.route, family, address)]
        if wrong or not seen[4]:
            raise SystemExit(f"not the way of {self.route}: a datagram " +
                             (f"left from {', '.join(wrong)}" if wrong else "over IPv4 never came to the access router"))
        self.families = tuple(family for family in (4, 6) if seen[family])

    def leaves_from(self, family):
        """The source, at the access router, of one datagram the guest sends to the server; None when none comes."""
        look = subprocess.Popen(in_access("python3", "-I", "-c", LOOK, HERE, labmap.address("a", family)),
                                stdout=subprocess.PIPE, stderr=self.log, text=True)
        look.stdout.readline()
        settings = {**client.SETTINGS, "silence_ms": 2000}
        self.check(client.plan([client.arm("udp.a.5000", family)], settings))
        return look.communicate()[0].strip() or None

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

    def addressed(self, ask):
        """Waits until a guest on the client's link has the addresses given there: up to 2 min for IPv4's, and 20 s more
        for IPv6's, which a guest may do without."""
        begun, four = time.monotonic(), None
        while time.monotonic() - begun < 120 and not (four and time.monotonic() - four > 20):
            said = ask("ip -4 addr; ip -6 addr show scope global")
            given = [(address, "tentative" not in line) for line in said.splitlines()
                     for address in re.findall(r"inet6? ([0-9a-f.:]+)/", line)]
            ready = {ipaddress.ip_address(address).version for address, whole in given if whole and of_a_guest(address)}
            if 4 in ready:
                four = four or time.monotonic()
            if ready == {4, 6}:
                return
            time.sleep(0.5)
        if not four:
            raise SystemExit("the guest got no address on the client's link: see guest.txt")

    def emulator(self, avd, wifi):
        # Its temporary disks go beside the logs, not into memory as the rest of the lab does; run() removes them.
        disks = os.path.join(os.environ["ROUTE_OUT"], "tmp")
        os.environ.update({"XDG_RUNTIME_DIR": f"{WORK}/xdg", "ANDROID_TMP": disks, "TMPDIR": disks,
                           "ANDROID_ADB_SERVER_PORT": "5999", **USB_OFF})
        for folder in (f"{WORK}/xdg", disks):
            os.makedirs(folder, 0o700)
        more = []
        if self.route == "tap":
            subprocess.run(["ip", "tuntap", "add", "tap0", "mode", "tap"], check=True)
            subprocess.run(["ip", "link", "set", "tap0", "master", "br0", "up"], check=True)
            more = ["-wifi-tap" if wifi else "-net-tap", "tap0"]
        # Its own name service has nobody to ask but the lab's.
        self.phone = self.start(os.path.join(SDK, "emulator/emulator"), f"@{avd}", "-read-only", "-no-snapshot",
                                "-no-window", "-no-audio", "-no-boot-anim", "-no-metrics", "-gpu", "swiftshader",
                   "-memory", "3072", "-port", "5554",
                   "-dns-server", labmap.address("net", 4), *more)
        self.adb = [os.path.join(SDK, "platform-tools/adb"), "-s", "emulator-5554"]
        until = time.monotonic() + BOOT_SECONDS
        while self.shell("getprop sys.boot_completed", bound=20) != "1":
            if time.monotonic() > until or self.phone.poll() is not None:
                raise SystemExit("the emulator did not boot: see guest.txt")
            time.sleep(3)
        for local, name in ((os.environ["ANDROID_CLIENT"], ""), (os.environ["LAB_CA"], ".ca"),
                            (os.environ["LAB_CERTIFICATE"], ".pem")):
            subprocess.run([*self.adb, "push", local, ON_PHONE + name], check=True, timeout=60, stdout=self.log)
        self.shell(f"chmod 755 {ON_PHONE}")
        # A network with no way out would be left for another, or not joined: Android is told not to ask. In this copy
        # of the AVD alone, which is thrown away.
        self.shell("settings put global captive_portal_mode 0")
        if self.route == "tap":
            # The other interface has the emulator's own translation behind it.
            self.shell("svc data disable" if wifi else "svc wifi disable")
        try:
            if self.route == "tap":
                if not wifi:
                    self.renumber()
                self.addressed(self.shell)
        finally:
            for ask in ("getprop ro.build.fingerprint", "ip addr", "ip route show table all",
                        "ip -6 route show table all", "cmd wifi status", "dumpsys connectivity --short",
                        "sysctl net.ipv4.tcp_syn_retries net.ipv4.ping_group_range"):
                print("==", ask, self.shell(ask), sep="\n", file=self.log, flush=True)

    def renumber(self):
        """Gives the guest an address on the client's link, as root, and goes back to the shell's own user, as whom the client
        runs. Only an image that may be asked for root can (Google's "google_apis", not "playstore"). IPv6's comes by itself."""
        def become(who):
            for words in ([who], ["wait-for-device"]):
                subprocess.run([*self.adb, *words], timeout=60, stdout=self.log, stderr=self.log)
        become("root")
        said, until = "", time.monotonic() + 120
        while "renumbered" not in said and time.monotonic() < until:
            said = self.shell(f"({RENUMBER}) 2>&1")
            time.sleep(1)
        print("==", said or "the modem's link was not renumbered, and nothing said why", file=self.log, flush=True)
        become("unroot")
        if self.shell("id -u") == "0":
            raise SystemExit("the guest's shell stayed root: the client would not run as it does by the other route")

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
        done = subprocess.run(command, input=plan, capture_output=True, text=True, timeout=600)
        if done.returncode:
            print(done.stderr, file=self.log, flush=True)
            raise SystemExit(f"the client ended with {done.returncode}: {done.stderr[-300:]}")
        return [json.loads(line) for line in done.stdout.splitlines()]

    def end(self):
        """Ends what was started, the emulator by its own console first: it removes its locks on the AVD then."""
        if self.phone:
            for words, bound in (([*self.adb, "emu", "kill"], 30), ([self.adb[0], "kill-server"], 30)):
                try:
                    subprocess.run(words, timeout=bound, stdout=self.log, stderr=self.log)
                    if words[-1] == "kill" and self.phone.poll() is None:
                        self.phone.wait(30)
                except subprocess.TimeoutExpired:
                    pass
        for process in self.running:
            process.terminate()
        for process in self.running:
            try:
                process.wait(20)
            except subprocess.TimeoutExpired:
                process.kill()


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


def inside(route, avd, wifi, short):
    guest = Guest(route)
    folder = os.environ["ROUTE_OUT"]
    try:
        guest.begin(avd, wifi)
        with open(os.path.join(folder, "route.json"), "w") as file:
            json.dump({"families": guest.families}, file)
        with open(os.path.join(folder, "tries.jsonl"), "w") as file:
            for mode, labels in MODES:
                began = switch(mode)
                arms = [arm(label, family) for label in labels for family in guest.families
                        if not (short and label.startswith("late."))]
                settings = {**client.SETTINGS, "tries": 1 if short else TRIES, "at_once": 12, "silence_ms": 5000}
                for line in guest.check(client.plan(arms, settings)):
                    if "try" in line:
                        print(json.dumps({"mode": mode, "began": began, **line}), file=file, flush=True)
                print(f"{route}: {mode} after {time.time() - began:.0f} s", file=sys.stderr, flush=True)
    finally:
        guest.end()


def run(route, out, avd, wifi, short):
    folder = os.path.join(os.path.realpath(out), route)
    environment = {**os.environ, "ROUTE_OUT": folder, "PATH": os.environ["PATH"] + ":/usr/sbin:/sbin"}
    if route in ("tap", "nat"):
        android = os.path.join(client.TARGET, "x86_64-linux-android/release/network-check")
        if not os.path.exists(android):
            sys.exit("the client is not built for the emulator: cargo ndk -t x86_64 --platform 29 build --release --locked "
                     "--bin network-check, in client/")
        environment["ANDROID_CLIENT"] = android
    os.makedirs(folder)
    words = ["--inside", route, avd or "-", "wifi" if wifi else "-", "short" if short else "-"]
    how = {"exit": None, "wifi": wifi}

    def stopped(number, _):
        raise SystemExit(128 + number)
    # A route that `timeout` ends says that it did not finish; one ended by force says nothing, which means the same.
    for number in (signal.SIGTERM, signal.SIGINT, signal.SIGHUP):
        signal.signal(number, stopped)
    lab = None
    try:
        lab = subprocess.Popen([modes.LAB, "--out", folder, "--", "python3", "-I", os.path.join(HERE, "routes.py"),
                                *words], env=environment)
        how["exit"] = lab.wait()
    except SystemExit as end:
        how["exit"] = end.code
        lab.terminate()
        lab.wait()
    finally:
        shutil.rmtree(os.path.join(folder, "tmp"), ignore_errors=True)
        with open(os.path.join(folder, "end.json"), "w") as file:
            json.dump(how, file)
    sys.exit(how["exit"])


def trouble(folder):
    """Why a route's files are no result, or None."""
    try:
        with open(os.path.join(folder, "end.json")) as file:
            code = json.load(file)["exit"]
    except (OSError, ValueError, KeyError):
        return "it did not end"
    if code:
        return {98: "void: the box or a witness lost packets, or a part of the lab ended early (98)",
                97: "the lab did not come up (97)", 143: "stopped before its end (143)"}.get(
                    code, f"it ended with {code}: see guest.txt")
    missing = [name for name in ("tries.jsonl", "witness-box.jsonl", "route.json")
               if not os.path.exists(os.path.join(folder, name))]
    return f"no {', '.join(missing)}" if missing else None


class Seen:
    """One route's run: its tries, and the packets at the client's side of the box, by the mode's time."""

    def __init__(self, route, folder):
        self.route = route
        with open(os.path.join(folder, "route.json")) as file:
            self.families = json.load(file)["families"]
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
               if (line["mode"], line["try"]) == (mode, label) and line.get("cport")}
        translated = self.route == "nat" and proto != "fragment"
        for p in self.packets:
            up = own_address(self.route, ipaddress.ip_address(p["src"]).version, p["src"])
            if not translated and proto != "fragment" and (p["sport"] if up else p["dport"]) not in own:
                continue
            if not began <= p["t"] < end or p["proto"] != proto:
                continue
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
    routes, left_out = {}, {}
    for route in ROUTES:
        folder = os.path.join(out, route)
        if os.path.isdir(folder):
            left_out[route] = trouble(folder)
            if left_out[route] is None:
                routes[route] = Seen(route, folder)
    for route, why in left_out.items():
        print(f"{route}: " + (f"NOT A RESULT, left out: {why}" if why else "ended well" + (
            "" if 6 in routes[route].families else "; it had no IPv6, so none was tried")))
    if "linux" not in routes:
        sys.exit("there is no good linux run to hold the others against")
    for mode, labels in MODES:
        print(f"\n== {mode}")
        for label in (f"{label}/{family}" for label in labels for family in (4, 6)):
            held = routes["linux"].ends(mode, label)
            for route, seen in routes.items():
                if int(label[-1]) not in seen.families or not held:
                    continue
                ends = seen.ends(mode, label)
                same = " " if set(ends) == set(held) else "*"
                said = ", ".join(f"{how} {count}" for how, count in sorted(ends.items())) or "no try"
                print(f"{same} {label:32} {route:9} {said:34} {seen.times(mode, label) or '-':>6} ms  "
                      f"{seen.crossed(mode, label)}")


def main():
    words = sys.argv[1:]
    if words[:1] == ["--inside"]:
        inside(words[1], words[2], words[3] == "wifi", words[4] == "short")
    elif words[:1] == ["run"] and len(words) >= 3 and words[1] in ROUTES:
        avd = words[words.index("--avd") + 1] if "--avd" in words else None
        if words[1] in ("tap", "nat") and not (avd and re.fullmatch(r"[\w.-]+", avd)):
            sys.exit("name the AVD: --avd NAME")
        run(words[1], words[2], avd, "--wifi" in words, "--short" in words)
    elif words[:1] == ["table"] and len(words) == 2:
        table(words[1])
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
