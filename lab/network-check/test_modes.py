#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Runs the network-check lab for real and proves, mode by mode, that the box does what the mode says and nothing else;
then the confounders, the lab's isolation from the host, and that nothing is left behind.

    python3 -I test_modes.py [unittest's arguments]

Each mode is run against every probe of the battery (probes.py), over IPv4 and IPv6. "Nothing else" is shown three
times over, for every connection the mode is not about:
  - the client sees what it sees with every packet passing;
  - the witness at the box's two sides (witness.py, apart from the box) finds every packet that came in on one side
    leaving on the other, unchanged, and none that did not come in;
  - the box's own log names no such connection.
For the connections the mode is about, what the client sees and what the witness finds lost and forged is what the mode
says. Nothing here tells kinds of blocking apart: the expected values are the modes', written beside each."""

import collections
import concurrent.futures
import functools
import json
import os
import signal
import socket
import statistics
import subprocess
import sys
import tempfile
import time
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.dont_write_bytecode = True
sys.path.insert(0, HERE)
import box as boxes  # noqa: E402
import labmap  # noqa: E402
import packet as pk  # noqa: E402
import probes  # noqa: E402

LAB = os.path.join(HERE, "lab.sh")
PROBES = ["python3", "-I", os.path.join(HERE, "probes.py")]
AT_ONCE = int(os.environ.get("LAB_AT_ONCE", "4"))
POOL = concurrent.futures.ThreadPoolExecutor(AT_ONCE)
FORGED = {4: labmap.address("page", 4), 6: labmap.address("page", 6)}
# Whether a packet on its way up, from the client to a server, leaves by the interface at each of the witness's points.
UP_OUT = {"client": True, "client-side": False, "server-side": True, "server": False}


def lines(path):
    with open(path) as file:
        return [json.loads(line) for line in file]


class Run:
    """One run of the lab under a mode: the probes' lines, the box's log, and what each crossing lost and forged."""

    def __init__(self, mode, steps, change=None, down="", up="", bound="1.5"):
        with tempfile.TemporaryDirectory(prefix="network-check-") as out:
            with open(os.path.join(HERE, "modes", mode + ".json")) as file:
                policy = json.load(file)
            if change:
                change(policy)
            with open(os.path.join(out, "policy.json"), "w") as file:
                json.dump(policy, file)
            command = [LAB, "--policy", file.name, "--out", out]
            command += (["--down", down] if down else []) + (["--up", up] if up else [])
            done = subprocess.run(command + ["--"] + PROBES + steps, capture_output=True, text=True, timeout=120,
                                  env={**os.environ, "PROBE_BOUND": bound})
            if done.returncode:
                raise AssertionError(f"{mode}: exit {done.returncode}: {done.stderr[-2000:]}")
            self.lines = [json.loads(line) for line in done.stdout.splitlines()]
            *self.log, self.end = lines(os.path.join(out, "box.jsonl"))
            self.seen = collections.defaultdict(list)
            for ns in ("client", "box", "server"):
                for line in lines(os.path.join(out, f"witness-{ns}.jsonl")):
                    self.seen[line["at"], line.get("out")].append(line)
        self.access = self.crossing("client", "client-side")
        self.box = self.crossing("client-side", "server-side")
        self.far = self.crossing("server-side", "server")

    def crossing(self, near, far):
        """flow -> [lost up, forged up, lost down, forged down] between two points, the near one the client's side."""
        found = collections.defaultdict(lambda: [0, 0, 0, 0])
        for at, (sent, came) in enumerate((((near, UP_OUT[near]), (far, UP_OUT[far])),
                                           ((far, not UP_OUT[far]), (near, not UP_OUT[near])))):
            sent, came = (collections.Counter((flow_of(p), p["digest"]) for p in self.seen[point])
                          for point in (sent, came))
            for (flow, _), count in (sent - came).items():
                found[flow][2 * at] += count
            for (flow, _), count in (came - sent).items():
                found[flow][2 * at + 1] += count
        return dict(found)

    def logged(self):
        return {(entry["proto"], entry["client"], entry["cport"], entry["server"], entry["sport"])
                for entry in self.log if entry["did"] != "spared"}

    def packets(self, line, at, out, up):
        return [p for p in self.seen[at, out] if flow_of(p) == flow(line) and (p["dport"] == flow(line)[4]) == up]


def flow_of(p):
    """A packet's flow from the client's end, whichever way it goes."""
    ends = (p["src"], p["sport"]), (p["dst"], p["dport"])
    client, server = ends if p["src"] in (labmap.LINKS[0][3], labmap.LINKS[0][5]) else ends[::-1]
    return p["proto"], *client, *server


def parts(what):
    kind, host, *rest = what.split(".")
    host, _, port = host.partition(":")
    return kind, host, port, rest


def flow(line):
    kind, host, port, rest = parts(line["probe"])
    port = int(port or {"dns": 53, "dnstcp": 53, "http": 80, "udp": rest[0]}.get(kind, 443))
    return ("udp" if kind in ("dns", "udp") else "tcp", labmap.LINKS[0][3 if line["family"] == 4 else 5], line["cport"],
            labmap.address(host, line["family"]), port)


def plain(line):
    """What the client sees when every packet passes."""
    kind, host, _, rest = parts(line["probe"])
    if kind in ("dns", "dnstcp"):
        host = labmap.ZONE.get(probes.NAMES[rest[0]])
        return {"how": "done", "rcode": 0 if host else pk.NXDOMAIN, "late": None,
                "addresses": [labmap.address(host, 4 if rest[1] == "A" else 6)] if host else []}
    if kind == "udp":
        return {"how": "done", "back": int((rest + [1])[1])}
    if kind == "get":
        return {"how": "done", "bytes": int(rest[1])}
    return {"how": "done", "said": f"answered by {labmap.address(host, line['family'])}"}


def forged(line):
    return [FORGED[4 if line["probe"].endswith(".A") else 6]]


def names_listed(line, *hows):
    kind, _, _, rest = parts(line["probe"])
    return kind in ("tls", "get") and rest[0] == "listed" and (rest + [""])[1] not in hows


def asks_listed(line):
    return line["probe"].startswith("dns.") and ".listed." in line["probe"]


def to_c(line):
    return parts(line["probe"])[1] == "c"


# What the witness must find at the box for each connection the mode is about: [lost up, forged up, lost down, forged
# down], where None is "one or more" and ANY is not looked at.
ANY = object()
SILENCE = [None, 0, ANY, 0]
TIMEOUT = {"how": "timeout"}

# mode: (the probes it is about, what they see, what the witness finds)
BATTERY = {
    "pass": (lambda line: False, {}, None),
    "dns-forged-race": (asks_listed, lambda line: {"how": "done", "rcode": 0, "addresses": forged(line), "late": {
        "rcode": 0, "addresses": plain(line)["addresses"]}}, [0, 0, 0, 1]),
    "dns-forged": (asks_listed, lambda line: {"how": "done", "rcode": 0, "addresses": forged(line), "late": None},
                   [1, 0, 0, 1]),
    "dns-nxdomain": (asks_listed, {"how": "done", "rcode": pk.NXDOMAIN, "addresses": [], "late": None}, [1, 0, 0, 1]),
    "dns-nxdomain-rewritten": (lambda line: line["probe"] == "dns.net.wwwmissing.A",
                               lambda line: {"how": "done", "rcode": 0, "addresses": forged(line), "late": None},
                               [0, 0, 1, 1]),
    # The ClientHello lost (twice if the client sent it again before the reset came), one reset to each end.
    "name-reset": (lambda line: names_listed(line, "split", "tail"), {"how": "reset", "stage": "handshake"},
                   [None, 1, ANY, 1]),
    "name-reset-partial": (lambda line: names_listed(line, "split"), {"how": "reset", "stage": "handshake"},
                           [None, 1, ANY, 1]),
    "name-reset-reassembled": (names_listed, {"how": "reset", "stage": "handshake"}, [None, 1, ANY, 1]),
    "name-silence": (lambda line: names_listed(line, "split", "tail"), {"how": "timeout", "stage": "handshake"}, SILENCE),
    "address-silence": (to_c, TIMEOUT, [None, 0, 0, 0]),
    "address-reset": (lambda line: to_c(line) and not line["probe"].startswith("udp"),
                      {"how": "refused", "stage": "connect"}, [1, 0, 0, 1]),
    "udp-all": (lambda line: line["probe"].startswith(("udp.", "dns.out.")), TIMEOUT, [1, 0, 0, 0]),
    "udp-port": (lambda line: line["probe"].startswith("udp.") and line["probe"].endswith(".443"), TIMEOUT, [1, 0, 0, 0]),
    # Only the server's bytes are counted, so the short answers from the same address pass.
    "cut": (lambda line: to_c(line) and line["probe"].startswith("get"), {"how": "timeout", "stage": "answer", "bytes": 0},
            [ANY, 0, None, 0]),
    # The rate holds short exchanges too, and they need not lose a packet: test_rate looks at the long ones.
    "rate": (lambda line: names_listed(line, "split", "tail"), {"how": "done"}, [ANY, 0, ANY, 0]),
    "allow-address": (lambda line: parts(line["probe"])[1] not in ("a", "net"), TIMEOUT, [None, 0, 0, 0]),
    "allow-name": (names_listed, {"how": "timeout", "stage": "handshake"}, SILENCE),
    # The ClientHello and the server's packets pass: the client completes TLS, and its request is never answered.
    "residual-refreshed": (lambda line: names_listed(line, "split", "tail"), {"how": "timeout", "stage": "answer"},
                           [None, 0, 0, 0]),
}
# Tested apart below: their connections touch each other's.
APART = {"residual", "chance"}


@functools.cache
def battery(mode):
    return POOL.submit(Run, mode, ["battery"])


class Modes(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        for mode in BATTERY:
            battery(mode)

    def check(self, run, about, sees, witnessed):
        """The three proofs, for a run whose connections the mode is about are those about(line) says."""
        touched = {}
        for line in run.lines:
            with self.subTest(line["probe"], family=line["family"]):
                self.assertIn("cport", line)
                expected = plain(line)
                if about(line):
                    touched[flow(line)] = line
                    expected = sees(line) if callable(sees) else sees
                self.assertEqual({key: line.get(key) for key in expected}, expected, line)
        self.assertEqual(run.logged(), set(touched), "the connections in the box's log")
        self.assertLessEqual(set(run.box), set(touched), "a packet lost or forged on another connection")
        self.assertEqual((run.access, run.far), ({}, {}), "a packet lost or forged beside the box")
        for key, line in touched.items():
            with self.subTest("witness", probe=line["probe"], family=line["family"]):
                found = run.box.get(key, [0, 0, 0, 0])
                for has, wants in zip(found, witnessed):
                    if wants is None:
                        self.assertGreater(has, 0, found)
                    elif wants is not ANY:
                        self.assertEqual(has, wants, found)
        return touched

    def test_every_mode_has_a_test(self):
        files = {name[:-5] for name in os.listdir(os.path.join(HERE, "modes"))}
        self.assertEqual(files, set(BATTERY) | APART)

    def test_cut(self):
        for line in battery("cut").result().lines:
            if to_c(line) and line["probe"].startswith("get"):
                run = battery("cut").result()
                came = {p["seq"]: p["size"] for p in run.packets(line, "client", False, False)}
                self.assertGreater(sum(came.values()), 16384 - 1448)
                self.assertLessEqual(sum(came.values()), 16384)
                self.assertEqual(line["wire"], sum(came.values()))

    def test_rate(self):
        run = battery("rate").result()
        rate, burst = 140000 / 8, 10000
        gets = [line for line in run.lines if line["probe"].startswith("get.a.")]
        for line in gets:
            head = 20 if line["family"] == 4 else 40
            came = [(p["t"], p["size"] + head + 20) for p in run.packets(line, "client-side", True, False)]
            total = sum(size for _, size in came)
            took = came[-1][0] - came[0][0]
            with self.subTest(line["probe"], family=line["family"]):
                if ".listed." not in line["probe"]:
                    self.assertNotIn(flow(line), run.box, "another name's transfer loses nothing")
                    continue
                self.assertGreater(run.box[flow(line)][2], 0, "a policer drops")
                self.assertLess(total / took, 1.35 * rate)
                self.assertGreater(total / took, 0.6 * rate)
                # From any packet on, no more than the burst and the rate: nothing slipped past the count. The TCP
                # options are not in the sizes above, so the bound is not reached; 5 ms are the witness's own clock.
                for start in range(len(came)):
                    passed = 0
                    for t, size in came[start:]:
                        passed += size
                        self.assertLessEqual(passed, burst + rate * (t - came[start][0] + 0.005) + 1500)

    def test_residual(self):
        seconds = 2

        def shorter(policy):
            policy["rules"][0]["residual"]["seconds"] = seconds
        steps = ["tls.a.listed@0", "tls.a.ordinary@0.3", "tls.a.listed@0.3", "tls.a:8443.ordinary@0.3",
                 "tls.b.ordinary@0.3", "http.a.ordinary@0.3", "dns.net.ordinary.A@0.3", "tls.a.ordinary@2.6"]
        run = POOL.submit(Run, "residual", steps, shorter, bound="1").result()
        first = {family: min(line["t"] for line in run.lines if line["family"] == family) for family in (4, 6)}

        def blocked(line):
            return line["probe"] in ("tls.a.ordinary", "tls.a.listed") and line["t"] - first[line["family"]] < seconds
        self.assertEqual(sum(map(blocked, run.lines)), 6)
        self.assertEqual(sum(line["probe"] == "tls.a.ordinary" and line["how"] == "done" for line in run.lines), 2)
        self.check(run, blocked, lambda line: {"how": "timeout", "stage":
                   "answer" if line["t"] == first[line["family"]] else "connect"}, [None, 0, 0, 0])

    def test_chance(self):
        run = POOL.submit(Run, "chance", [f"tls.b.listed/4@{n * 0.06:.2f}" for n in range(50)]).result()
        with open(os.path.join(HERE, "modes", "chance.json")) as file:
            policy = json.load(file)
        order = {}
        for p in run.seen["client-side", False]:
            if p["size"]:
                order.setdefault(flow_of(p), len(order))
        silenced = {flow(line) for line in run.lines if boxes.chance(
            policy["seed"], "chance", order[flow(line)], policy["rules"][0]["probability"])}
        self.assertTrue(5 < len(silenced) < 25, len(silenced))
        self.check(run, lambda line: flow(line) in silenced, {"how": "timeout", "stage": "handshake"}, SILENCE)


def battery_test(mode):
    def test(self):
        self.check(battery(mode).result(), *BATTERY[mode])
    return test


for name in BATTERY:
    setattr(Modes, "test_battery_" + name.replace("-", "_"), battery_test(name))


class Confounders(unittest.TestCase):
    """Each does what its words say, at the access router; the box, passing everything, loses and forges nothing."""

    def quiet(self, run):
        self.assertEqual((run.log, run.box, run.far), ([], {}, {}))

    def test_loss(self):
        run = POOL.submit(Run, "pass", ["udp.a.5000.2000/4"], down="loss 10% seed 7").result()
        self.quiet(run)
        line, = run.lines
        self.assertEqual(line["sent"], 2000)
        self.assertLess(abs(2000 - line["back"] - 200), 54)      # four standard deviations
        self.assertEqual(run.access, {flow(line): [0, 0, 2000 - line["back"], 0]})

    def test_delay(self):
        run = POOL.submit(Run, "pass", ["udp.a.5000", "tls.a.ordinary"], down="delay 40ms", up="delay 60ms").result()
        self.quiet(run)
        self.assertEqual(run.access, {})
        for line in run.lines:
            trips = 1 if line["probe"].startswith("udp") else 3      # the connection, TLS 1.3, the request
            self.assertEqual(line["how"], "done")
            self.assertGreaterEqual(line["ms"], 100 * trips)
        # What each packet waited between the box and the client, by the kernel's clock: a busy machine makes the
        # probes slow, not this.
        for wanted, start, end in ((40, ("client-side", True), ("client", False)),
                                   (60, ("client", True), ("client-side", False))):
            sent = {(flow_of(p), p["digest"]): p["t"] for p in run.seen[start]}
            waited = [1000 * (p["t"] - sent[flow_of(p), p["digest"]]) for p in run.seen[end]]
            self.assertGreaterEqual(len(waited), 10)
            self.assertGreaterEqual(min(waited), wanted - 0.1)
            self.assertLess(statistics.median(waited), wanted + 5)

    def test_capped_link(self):
        run = POOL.submit(Run, "pass", ["get.a.ordinary.262144/4"], down="rate 2mbit limit 50").result()
        self.quiet(run)
        line, = run.lines
        self.assertEqual(line["how"], "done")
        came = run.packets(line, "client", False, False)
        speed = 8 * sum(p["size"] for p in came) / (came[-1]["t"] - came[0]["t"])
        self.assertLess(speed, 2.05e6)
        self.assertGreater(speed, 1.4e6)


def lab(*command, options=(), **more):
    return subprocess.run([LAB, *options, "--", *command], capture_output=True, text=True, timeout=60, **more)


REACH = """
import json, socket, sys
said = []
for kind, address, port in json.load(sys.stdin):
    s = socket.socket(socket.AF_INET6 if ":" in address else socket.AF_INET, getattr(socket, kind))
    s.settimeout(1)
    try:
        s.connect((address, port))
        s.send(b"from the lab")
        s.recv(1)
        said.append("reached")
    except OSError as error:
        said.append(type(error).__name__ if error.errno not in (101, 113) else "unreachable")
print(json.dumps(said))
"""


class Isolation(unittest.TestCase):
    def test_no_way_out(self):
        """No packet of the lab's client reaches an address outside the lab, the host's own among them."""
        tcp, udp = socket.create_server(("127.0.0.1", 0)), socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.addCleanup(tcp.close)
        self.addCleanup(udp.close)
        udp.bind(("127.0.0.1", 0))
        # From the host itself both listeners are reached, so that silence below means something.
        socket.create_connection(tcp.getsockname(), 1).close()
        tcp.accept()[0].close()
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as own:
            own.sendto(b"x", udp.getsockname())
        self.assertEqual(udp.recv(10), b"x")
        outside = ["198.18.0.1", "192.0.2.200", "2001:db8:ffff::1"]      # set aside for tests, no one's
        for link in json.loads(subprocess.run(["ip", "-j", "addr"], capture_output=True, check=True).stdout):
            outside += [a["local"] for a in link["addr_info"] if a["scope"] == "global"]
        ask = [(kind, address, 443) for address in outside for kind in ("SOCK_STREAM", "SOCK_DGRAM")]
        loopback = [("SOCK_STREAM", *tcp.getsockname()), ("SOCK_DGRAM", *udp.getsockname())]
        with tempfile.TemporaryDirectory(prefix="network-check-") as out:
            done = lab("python3", "-I", "-c", REACH, options=("--out", out), input=json.dumps(ask + loopback))
            self.assertEqual(done.returncode, 0, done.stderr)
            client, box = (lines(os.path.join(out, f"witness-{ns}.jsonl"))[:-1] for ns in ("client", "box"))
        said = json.loads(done.stdout)
        # A client is not always told that there is no route (a UDP socket is not), but the witness sees it: every
        # such packet left the client, the access router answered that it has no route, and none came to the box.
        self.assertLessEqual(set(said[:len(ask)]), {"unreachable", "TimeoutError"})
        self.assertEqual({p["dst"] for p in client if p["out"]}, set(outside))
        self.assertEqual({(p["proto"], p["src"]) for p in client if not p["out"]},
                         {("icmp", labmap.LINKS[0][4]), ("icmp", labmap.LINKS[0][6])})
        self.assertEqual(box, [])
        self.assertEqual(set(said[len(ask):]), {"ConnectionRefusedError"})
        for listener in (tcp, udp):
            listener.setblocking(False)
        self.assertRaises(BlockingIOError, tcp.accept)
        self.assertRaises(BlockingIOError, udp.recv, 10)

    def test_only_its_own_links(self):
        script = 'nsenter -t 1 -n ip -br link; for ns in client access box server; do ip -n $ns -br link; done; ' \
                 'find /run -type s'
        done = lab("sh", "-c", script, env={**os.environ, "PATH": os.environ["PATH"] + ":/usr/sbin"})
        self.assertEqual(done.returncode, 0, done.stderr)
        names = [line.split()[0].split("@")[0] for line in done.stdout.splitlines()]
        self.assertEqual(sorted(names), sorted(["lo"] * 5 + [
            "to-access", "to-client", "to-box", "to-access", "to-server", "to-box"]))

    def test_names_come_from_the_lab(self):
        ask = "import socket, sys\nfor n in sys.argv[1:]:\n    try: print(socket.getaddrinfo(n, 1)[0][4][0])\n" \
              "    except socket.gaierror as e: print(e.errno == socket.EAI_NONAME or e.errno)"
        done = lab("python3", "-I", "-c", ask, labmap.ORDINARY, "outside.example")
        self.assertEqual((done.returncode, done.stdout.split()[1]), (0, "True"), done.stderr)
        self.assertIn(done.stdout.split()[0], labmap.HOSTS["a"])


class Ending(unittest.TestCase):
    """Nothing is left on the host however a run ends, and a run whose lab failed is never taken for a result."""

    def left(self, marker):
        found = []
        for pid in filter(str.isdigit, os.listdir("/proc")):
            try:
                with open(f"/proc/{pid}/cmdline", "rb") as file:
                    if marker.encode() in file.read():
                        found.append(pid)
            except OSError:
                pass
        return found

    def test_killed(self):
        for how in (signal.SIGTERM, signal.SIGINT, signal.SIGHUP, signal.SIGKILL):
            with self.subTest(how.name), tempfile.TemporaryDirectory(prefix="network-check-") as out:
                # The marker is in every process's arguments: the policy's path, the logs' and the command's.
                marker = os.path.basename(out)
                # A run started in a shell's background inherits SIGINT ignored, and bash then cannot trap it.
                running = subprocess.Popen([LAB, "--out", out, "--", "sh", "-c", f"echo up; sleep 60 # {marker}"],
                                           stdout=subprocess.PIPE, start_new_session=True,
                                           preexec_fn=lambda: signal.signal(signal.SIGINT, signal.SIG_DFL))
                self.assertEqual(running.stdout.readline(), b"up\n")
                self.assertGreater(len(self.left(marker)), 5)
                # Not even while it runs does the host see the lab's interfaces.
                self.assertEqual([name for name in os.listdir("/sys/class/net") if name.startswith("to-")], [])
                running.send_signal(how)
                running.wait(10)
                deadline = time.monotonic() + 5
                while self.left(marker) and time.monotonic() < deadline:
                    time.sleep(0.05)
                self.assertEqual(self.left(marker), [])
                running.stdout.close()

    def test_exits(self):
        self.assertEqual(lab("sh", "-c", "exit 7").returncode, 7)
        with tempfile.NamedTemporaryFile("w", suffix=".json") as policy:
            policy.write('{"mode": "x", "rules": [{"name": "x", "when": {}, "do": {"action": "tarpit"}}]}')
            policy.flush()
            done = lab("echo", "ran", options=("--policy", policy.name))
        self.assertEqual((done.returncode, done.stdout), (97, ""), done.stderr)
        self.assertEqual(lab("true", options=("--down", "no such words")).returncode, 97)

    def test_a_dead_box_passes_nothing(self):
        script = 'for p in /proc/[0-9]*; do case "$(tr "\\0" " " <$p/cmdline)" in ' \
                 'python3*box.py*) kill -KILL ${p#/proc/};; esac; done; PROBE_BOUND=0.5 exec "$@"'
        done = lab("sh", "-c", script, "sh", *PROBES, "tls.a.ordinary", "udp.a.443", "dns.net.ordinary.A")
        self.assertEqual(done.returncode, 98, done.stderr)
        self.assertEqual({json.loads(line)["how"] for line in done.stdout.splitlines()}, {"timeout"})


if __name__ == "__main__":
    unittest.main()
