#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Runs the network-check lab for real and proves, mode by mode, that the box does what the mode says and nothing else;
then the confounders, the lab's isolation from the host, and that nothing is left behind.

    python3 -I test_modes.py [CLASS[.TEST] ...]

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
AT_ONCE = int(os.environ.get("LAB_AT_ONCE", "6"))
POOL = concurrent.futures.ThreadPoolExecutor(AT_ONCE)
FORGED = {4: labmap.address("page", 4), 6: labmap.address("page", 6)}
# Whether a packet on its way up, from the client to a server, leaves by the interface at each of the witness's points.
UP_OUT = {"client": True, "client-side": False, "server-side": True, "server": False}


def lines(path):
    with open(path) as file:
        return [json.loads(line) for line in file]


class Run:
    """One run of the lab under a mode: the probes' lines (or another command's, given what it is told), the box's log,
    and what each crossing lost and forged."""

    def __init__(self, mode, steps, change=None, down="", up="", access=(), bound="1.5", command=None, said=None):
        self.mode = mode
        with tempfile.TemporaryDirectory(prefix="network-check-") as out:
            with open(os.path.join(HERE, "modes", mode + ".json")) as file:
                policy = json.load(file)
            if change:
                change(policy)
            with open(os.path.join(out, "policy.json"), "w") as file:
                json.dump(policy, file)
            lab = [LAB, "--policy", file.name, "--out", out]
            lab += (["--down", down] if down else []) + (["--up", up] if up else []) + [*access]
            done = subprocess.run(lab + ["--"] + (command or PROBES + steps), capture_output=True, text=True, timeout=120,
                                  input=said, env={**os.environ, "PROBE_BOUND": bound})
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
    client, server = ends if p["src"] in CLIENTS else ends[::-1]
    return p["proto"], *client, *server


# The client's addresses as the box sees them: its own, and the access router's behind --nat.
CLIENTS = (labmap.LINKS[0][3], labmap.LINKS[0][5], labmap.LINKS[1][3], labmap.LINKS[1][5])


def parts(what):
    kind, host, *rest = what.split(".")
    host, _, port = host.partition(":")
    return kind, host, port, rest


def flow(line):
    """The connection a probe's line is about, as the witness names it. A datagram in pieces has no ports."""
    kind, host, port, rest = parts(line["probe"])
    ends = labmap.LINKS[0][3 if line["family"] == 4 else 5], labmap.address(host, line["family"])
    if kind == "big":
        return "fragment", ends[0], 0, ends[1], 0
    port = int(port or {"dns": 53, "dnstcp": 53, "http": 80, "raw": 80, "ping": 0, "udp": rest and rest[0],
                        "late": rest and rest[0]}.get(kind, 443))
    proto = {"dns": "udp", "udp": "udp", "late": "udp", "quic": "udp", "ping": "icmp"}.get(kind, "tcp")
    return proto, ends[0], line["cport"], ends[1], port


def plain(line):
    """What the client sees when every packet passes."""
    kind, host, _, rest = parts(line["probe"])
    if kind in ("dns", "dnstcp", "doh"):
        host = host if rest[0] == "whoami" else labmap.ZONE.get(probes.NAMES[rest[0]])
        return {"how": "done", "rcode": 0 if host else pk.NXDOMAIN, "late": None,
                "addresses": [labmap.address(host, 4 if rest[1] == "A" else 6)] if host else []}
    if kind in ("udp", "big", "late"):
        return {"how": "done", "back": int(rest[1]) if kind == "udp" and rest[1:] else 1}
    if kind == "ping":
        return {"how": "done", "bytes": 32}
    if kind == "raw":
        return {"how": "done", "bytes": 21}
    if kind in ("get", "put") or kind == "quic" and rest[1:]:
        return {"how": "done", "bytes": int(rest[1])}
    return {"how": "done", "said": f"answered by {labmap.address(host, line['family'])}"}


def forged(line):
    return [FORGED[4 if line["probe"].endswith(".A") else 6]]


def how_of(line):
    kind, _, _, rest = parts(line["probe"])
    return (rest + [""])[1] if kind == "tls" else ""


def names_listed(line, *hows):
    """Whether it is a TLS probe with the listed name, but for those whose ClientHello goes out in one of these ways."""
    kind, _, _, rest = parts(line["probe"])
    return kind in ("tls", "get", "put") and rest[0] == "listed" and how_of(line) not in hows


# The ways to send a ClientHello that a box reading only the first data packet, whole records alone, does not see.
UNSEEN = ("split", "tail", "records", "pad60", "pad200")


def quic(line, name=""):
    return line["probe"].startswith("quic.") and name in line["probe"]


def host_listed(line):
    return line["probe"].startswith("http.") and line["probe"].endswith(".listed")


def ech(line):
    return how_of(line) == "ech"


def refused_by_protocol(line):
    """allow-protocol: neither of the first two data packets is a whole message of a protocol it knows."""
    return line["probe"].startswith("raw.") or how_of(line) in ("split", "tail", "records")


def asks_listed(line):
    return line["probe"].startswith("dns.") and ".listed." in line["probe"]


def to(line, *hosts):
    return parts(line["probe"])[1] in hosts


def page(mode, line):
    """The page a mode's file forges, as the client reads it."""
    with open(os.path.join(HERE, "modes", mode + ".json")) as file:
        body = json.load(file)["rules"][0]["do"]["body"]
    return {"how": "done", "status": int(body.split()[1]), "bytes": len(body.split("\r\n\r\n", 1)[1])}


def diverted(line):
    """The connection the box makes of one to another resolver: the same, to the network's own."""
    proto, client, cport, _, port = flow(line)
    return proto, client, cport, labmap.address("net", line["family"]), port


def resolves_outside(line):
    return line["probe"].startswith(("dns.out.", "dnstcp.out."))


# What the witness must find at the box for each connection the mode is about: [lost up, forged up, lost down, forged
# down], where None is "one or more" and ANY is not looked at.
ANY = object()
SILENCE = [None, 0, ANY, 0]
UNANSWERED = [None, 0, 0, 0]
# Each packet of the client's with data is answered, so a hello in two segments, or sent again, gets more than one.
RESET = [None, None, ANY, None]
TIMEOUT = {"how": "timeout"}
HELLO_RESET = {"how": "reset", "stage": "handshake"}
HELLO_SILENT = {"how": "timeout", "stage": "handshake"}
FORGED_RACE = (lambda line: {"how": "done", "rcode": 0, "addresses": forged(line), "late": {
    "rcode": 0, "addresses": plain(line)["addresses"]}}, [0, 0, 0, 1])

# mode: (the probes it is about, what they see, what the witness finds)
BATTERY = {
    "pass": (lambda line: False, {}, None),
    "dns-forged-race": (asks_listed, *FORGED_RACE),
    "dns-forged": (asks_listed, lambda line: {"how": "done", "rcode": 0, "addresses": forged(line), "late": None},
                   [1, 0, 0, 1]),
    "dns-nxdomain-race": (asks_listed, lambda line: {"how": "done", "rcode": pk.NXDOMAIN, "addresses": [], "late": {
        "rcode": 0, "addresses": plain(line)["addresses"]}}, [0, 0, 0, 1]),
    "dns-nxdomain": (asks_listed, {"how": "done", "rcode": pk.NXDOMAIN, "addresses": [], "late": None}, [1, 0, 0, 1]),
    "dns-nxdomain-rewritten": (lambda line: line["probe"] == "dns.net.wwwmissing.A",
                               lambda line: {"how": "done", "rcode": 0, "addresses": forged(line), "late": None},
                               [0, 0, 1, 1]),
    "dns-tcp-reset": (lambda line: line["probe"] == "dnstcp.net.listed.A", {"how": "reset", "stage": "answer"}, RESET),
    # Both resolvers know the same names, so only the one that says who it is shows it.
    "dns-diverted": (resolves_outside, lambda line: {**plain(line), **({"addresses": [labmap.address(
        "net", 4 if line["probe"].endswith(".A") else 6)]} if ".whoami." in line["probe"] else {})}, [None, 0, 0, None]),
    "doh-address": (lambda line: line["probe"].startswith("doh."), {"how": "timeout", "stage": "connect"}, UNANSWERED),
    "doh-name": (lambda line: line["probe"].startswith("doh."), HELLO_SILENT, SILENCE),
    "ech": (ech, HELLO_SILENT, SILENCE),
    "ech-with-name": (lambda line: ech(line) and to(line, "a"), HELLO_SILENT, SILENCE),
    "name-reset": (lambda line: names_listed(line, *UNSEEN), HELLO_RESET, RESET),
    "name-reset-partial": (lambda line: names_listed(line, "split", "records", "pad60", "pad200"), HELLO_RESET, RESET),
    "name-reset-reassembled": (lambda line: names_listed(line, "records", "pad60", "pad200"), HELLO_RESET, RESET),
    "name-reset-records": (lambda line: names_listed(line, "pad60", "pad200"), HELLO_RESET, RESET),
    "name-reset-patient": (lambda line: names_listed(line, "split", "tail", "records", "pad200"), HELLO_RESET, RESET),
    "name-silence": (lambda line: names_listed(line, *UNSEEN), HELLO_SILENT, SILENCE),
    "name-silence-later": (lambda line: names_listed(line, *UNSEEN), TIMEOUT, [ANY, 0, ANY, 0]),
    "name-turned": (lambda line: names_listed(line, *UNSEEN), HELLO_RESET, [0, 0, None, None]),
    "host-page": (host_listed, lambda line: page("host-page", line), [None, 0, ANY, None]),
    # Linux throws away what a packet with the reset flag carries, so the page is never seen.
    "host-page-reset": (host_listed, {"how": "reset", "stage": "answer", "bytes": 0}, [None, 0, ANY, None]),
    "host-reset": (host_listed, {"how": "reset", "stage": "answer"}, RESET),
    "port": (lambda line: ":8443" in line["probe"], {"how": "timeout", "stage": "connect"}, UNANSWERED),
    "address-silence": (lambda line: to(line, "c"), TIMEOUT, UNANSWERED),
    "address-reset": (lambda line: to(line, "c") and flow(line)[0] == "tcp", {"how": "refused", "stage": "connect"},
                      [None, 0, 0, None]),
    "udp-all": (lambda line: line["probe"].startswith(("udp.", "big.", "quic.", "dns.out.")), TIMEOUT, UNANSWERED),
    "udp-port": (lambda line: flow(line)[0] == "udp" and flow(line)[4] == 443, TIMEOUT, UNANSWERED),
    "quic-name": (lambda line: quic(line, ".listed"), HELLO_SILENT, UNANSWERED),
    "quic": (quic, HELLO_SILENT, UNANSWERED),
    "fragments": (lambda line: line["probe"].startswith("big."), TIMEOUT, UNANSWERED),
    # Only the server's bytes are counted, so the short answers from the same address pass.
    "cut": (lambda line: to(line, "c") and line["probe"].startswith("get"),
            {"how": "timeout", "stage": "answer", "bytes": 0}, [ANY, 0, None, 0]),
    # The rate holds short exchanges too, and they need not lose a packet: test_rate looks at the long ones.
    "rate": (lambda line: names_listed(line, *UNSEEN), {"how": "done"}, [ANY, 0, ANY, 0]),
    "rate-hard": (lambda line: names_listed(line, *UNSEEN),
                  lambda line: TIMEOUT if line["probe"].startswith(("get", "put")) else plain(line), [ANY, 0, ANY, 0]),
    "rate-range": (lambda line: to(line, "c", "page", "out"), plain, [ANY, 0, ANY, 0]),
    "allow-address": (lambda line: not to(line, "a", "net"), TIMEOUT, UNANSWERED),
    "allow-name": (lambda line: names_listed(line) or line["probe"].startswith("doh."), HELLO_SILENT, SILENCE),
    "allow-protocol": (refused_by_protocol, lambda line: {"how": "timeout", "bytes": 7} if line["probe"].startswith(
        "raw.") else TIMEOUT, UNANSWERED),
    # The ClientHello and the server's packets pass: the client completes TLS, and its request is never answered.
    "residual-refreshed": (lambda line: names_listed(line, *UNSEEN), {"how": "timeout", "stage": "answer"}, UNANSWERED),
    "portal": (lambda line: not to(line, "page", "net") and not line["probe"].startswith("raw."),
               lambda line: page("portal", line) if line["probe"].startswith("http.") else TIMEOUT,
               lambda line: [None, 0, ANY, None] if line["probe"].startswith("http.") else UNANSWERED),
    "combined": (lambda line: asks_listed(line) or names_listed(line, *UNSEEN) or quic(line) or
                 line["probe"].startswith("udp.") and line["probe"].endswith(".443"),
                 lambda line: FORGED_RACE[0](line) if asks_listed(line) else HELLO_RESET if names_listed(line) else TIMEOUT,
                 lambda line: FORGED_RACE[1] if asks_listed(line) else RESET if names_listed(line) else UNANSWERED),
}
# Tested apart below: their connections touch each other's, or the time matters.
APART = {"residual", "quic-name-residual", "chance", "hours"}


@functools.cache
def battery(mode):
    return POOL.submit(Run, mode, ["battery"])


class Checks(unittest.TestCase):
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
        # The box names a datagram in pieces by the ports its first piece shows; the mode that drops all pieces has no
        # rule and names none. A diverted connection has a second half.
        whole = {("udp", key[1], line["cport"], key[3], 5000) if key[0] == "fragment" else key
                 for key, line in touched.items() if (key[0], run.mode) != ("fragment", "fragments")}
        others = {diverted(line) for line in touched.values()} if run.mode == "dns-diverted" else set()
        # An error about a datagram (ICMP) has no port; the box names it by its addresses, those of a touched connection.
        hosts = {key[3] for key in touched}
        logged = {key for key in run.logged() if key[0] != "icmp" or key[2] or key[3] not in hosts}
        self.assertEqual(logged, whole, "the connections in the box's log")
        self.assertLessEqual(set(run.box), set(touched) | others, "a packet lost or forged on another connection")
        self.assertEqual((run.access, run.far), ({}, {}), "a packet lost or forged beside the box")
        for key, line in touched.items():
            with self.subTest("witness", probe=line["probe"], family=line["family"]):
                found = run.box.get(key, [0, 0, 0, 0])
                for has, wants in zip(found, witnessed(line) if callable(witnessed) else witnessed):
                    if wants is None:
                        self.assertGreater(has, 0, found)
                    elif wants is not ANY:
                        self.assertEqual(has, wants, found)
        return touched

    def check_chance(self, run):
        """Of the connections in the order they came to the box, those the seed says are silenced, and no other."""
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

    def check_hours(self, run):
        """On for 3 s of every 6 from the box's start, which the run's clock does not say: so five tries, 1.5 s apart,
        hold both kinds, and each is the one the box's own log says."""
        logged = run.logged()
        self.assertTrue(0 < len(logged) < 5, logged)
        self.check(run, lambda line: flow(line) in logged, HELLO_SILENT, SILENCE)


class Modes(Checks):
    def test_every_mode_has_a_test(self):
        files = {name[:-5] for name in os.listdir(os.path.join(HERE, "modes"))}
        self.assertEqual(files, set(BATTERY) | APART)

    def test_another_policy_while_it_runs(self):
        """The box takes the policy written over its own, and what it knew before is gone."""
        script = 'python3 -I "$0" tls.a.listed/4; cp "$1" "$LAB_POLICY"; kill -HUP "$LAB_BOX"; ' \
                 'until [ -e "$LAB_POLICY.read" ]; do sleep 0.05; done; python3 -I "$0" tls.a.listed/4 tls.a.ordinary/4'
        done = lab("sh", "-c", script, PROBES[2], os.path.join(HERE, "modes", "name-reset.json"))
        self.assertEqual(done.returncode, 0, done.stderr)
        first, *then = (json.loads(line) for line in done.stdout.splitlines())
        self.assertEqual((first["how"], {line["probe"]: line["how"] for line in then}),
                         ("done", {"tls.a.listed": "reset", "tls.a.ordinary": "done"}))

    def test_cut(self):
        for line in battery("cut").result().lines:
            if to(line, "c") and line["probe"].startswith("get"):
                run = battery("cut").result()
                came = {p["seq"]: p["size"] for p in run.packets(line, "client", False, False)}
                self.assertGreater(sum(came.values()), 16384 - 1448)
                self.assertLessEqual(sum(came.values()), 16384)
                self.assertEqual(line["wire"], sum(came.values()))

    def held(self, run, line, up):
        """That a transfer's packets one way, as they left the box, were held to 140 kbit/s and a burst of 10,000 bytes."""
        rate, burst = 140000 / 8, 10000
        at = ("server-side" if up else "client-side", True)
        passed = [(p["t"], p["length"]) for p in run.packets(line, *at, up)]
        total, took = sum(size for _, size in passed), passed[-1][0] - passed[0][0]
        self.assertGreater(run.box[flow(line)][0 if up else 2], 0, "a policer drops")
        self.assertLess(total / took, 1.35 * rate)
        self.assertGreater(total / took, 0.6 * rate)
        # From any packet on, no more than the burst and the rate: nothing slipped past the count. 5 ms are the
        # witness's own clock.
        for start in range(len(passed)):
            sent = 0
            for t, size in passed[start:]:
                sent += size
                self.assertLessEqual(sent, burst + rate * (t - passed[start][0] + 0.005))

    def test_rate(self):
        """Each direction by the transfer that goes that way, for the mode by name and the one by address."""
        for mode, about in (("rate", lambda line: names_listed(line)), ("rate-range", lambda line: to(line, "c"))):
            run, held = battery(mode).result(), 0
            for line in run.lines:
                if not line["probe"].startswith(("get", "put")):
                    continue
                with self.subTest(mode, probe=line["probe"], family=line["family"]):
                    if about(line):
                        self.held(run, line, line["probe"].startswith("put"))
                        held += 1
                    else:
                        self.assertNotIn(flow(line), run.box, "another's transfer loses nothing")
            self.assertEqual(held, 4)

    def test_five_packets_still_pass(self):
        run = battery("name-silence-later").result()
        about = [line for line in run.lines if names_listed(line, *UNSEEN)]
        self.assertGreater(len(about), 6)
        for line in about:
            hello = next(p["t"] for p in run.packets(line, "server-side", True, True) if p["size"])
            after = [p for at, up in (("server-side", True), ("client-side", False))
                     for p in run.packets(line, at, True, up) if p["t"] > hello]
            self.assertEqual(len(after), 5, line["probe"])

    def test_a_refusal_outlasts_a_loss(self):
        """Where a fifth of what comes to the client is lost, a box that refuses is asked again and refuses again."""
        for mode, probe, how in (("address-reset", "tls.c.ordinary/4", "refused"),
                                 ("name-reset", "tls.a.listed/4", "reset")):
            steps = [f"{probe}@{n * 0.02:.2f}" for n in range(60)]
            run = POOL.submit(Run, mode, steps, down="loss 20% seed 11", bound="8").result()
            ends = collections.Counter(line["how"] for line in run.lines)
            # Three losses in a row, one try in 125, may still end in silence.
            self.assertGreaterEqual(ends[how], 57, (mode, ends))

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
        self.check_chance(run)

    def test_quic_residual(self):
        def sooner(policy):
            policy["rules"][0]["residual"].update(seconds=2, after=0)
        steps = ["quic.a.listed@0", "quic.a.ordinary@0.5", "udp.a.443@0.5", "quic.b.listed@4", "quic.b.ordinary@0.5",
                 "udp.a.5000@0.5", "tls.a.listed@0.5", "quic.a.ordinary@4"]
        run = POOL.submit(Run, "quic-name-residual", steps, sooner, bound="1").result()
        began = {family: min(line["t"] for line in run.lines if line["family"] == family) for family in (4, 6)}

        def blocked(line):
            return line["probe"] == "quic.b.listed" or \
                flow(line)[3:] == (labmap.address("a", line["family"]), 443) and flow(line)[0] == "udp" and \
                line["t"] - began[line["family"]] < 2
        # The first datagram reaches the server and its answers come back: only what follows is lost.
        self.assertEqual(sum(map(blocked, run.lines)), 8)
        self.check(run, blocked, TIMEOUT, UNANSWERED)

    def test_hours(self):
        self.check_hours(POOL.submit(Run, "hours", [f"tls.a.listed/4@{n * 1.5}" for n in range(5)], bound="1").result())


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

    def quiet_but_pieces(self, run):
        """The same beside a router that keeps track of connections: it joins the pieces of an IP packet in the very
        memory the witness before it reads, so what the witness says of those pieces is not looked at."""
        run.box = {key: found for key, found in run.box.items() if key[0] != "fragment"}
        self.quiet(run)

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


    def test_jitter_and_reordering(self):
        run = POOL.submit(Run, "pass", ["udp.a.5000.400/4", "get.a.ordinary.262144/4"], down="delay 20ms 10ms",
                          up="delay 10ms reorder 25% 50%").result()
        self.quiet(run)
        self.assertEqual(run.access, {})
        self.assertEqual({line["how"] for line in run.lines}, {"done"})
        for start, end in ((("client-side", True), ("client", False)), (("client", True), ("client-side", False))):
            first = {}
            for place, p in enumerate(p for p in run.seen[start] if p["proto"] == "udp"):
                first[p["digest"]] = place
            came = [first[p["digest"]] for p in run.seen[end] if p["proto"] == "udp"]
            self.assertGreater(sum(b < a for a, b in zip(came, came[1:])), 10, "none out of order")

    def test_shaped_link(self):
        run = POOL.submit(Run, "pass", ["get.a.ordinary.262144/4"], down="tbf rate 2mbit burst 16kb latency 400ms").result()
        self.quiet(run)
        line, = run.lines
        self.assertEqual(line["how"], "done")
        came = [(p["t"], p["size"]) for p in run.packets(line, "client", False, False)]
        # The burst goes through at once, the rest at the rate.
        past = [(t, size) for t, size in came if t > came[0][0] + 0.3]
        speed = 8 * sum(size for _, size in past) / (past[-1][0] - past[0][0])
        self.assertTrue(1.4e6 < speed < 2.05e6, speed)

    def test_small_packets_only(self):
        steps = ["get.a.ordinary.49152", "tls.a.ordinary", "quic.a.ordinary"]
        run = POOL.submit(Run, "pass", steps, access=("--mtu", "1280")).result()
        self.assertEqual({line["how"] for line in run.lines}, {"done"})
        self.assertEqual(run.box, {})
        self.assertLessEqual(max(p["size"] for p in run.seen["client", False] if p["proto"] == "tcp"), 1240)
        self.assertGreater(max(p["size"] for p in run.seen["server", True] if p["proto"] == "tcp"), 1400)
        # With the router's word of it lost, a transfer stands still where a short answer passes.
        run = POOL.submit(Run, "pass", steps, access=("--mtu", "1280", "--mute")).result()
        self.assertEqual({(line["probe"], line["how"]) for line in run.lines},
                         {(step, "timeout" if step.startswith("get") else "done") for step in steps})

    def test_address_translation(self):
        steps = ["battery", "late.a.5000.1", "late.a.5000.4", "raw.a.1", "raw.a.5"]
        run = POOL.submit(Run, "pass", steps, access=("--nat", "2", "3")).result()
        self.quiet_but_pieces(run)
        self.assertEqual({p["src"] for p in run.seen["client-side", False]}, {labmap.LINKS[1][3], labmap.LINKS[1][5]})
        for line in run.lines:
            with self.subTest(line["probe"], family=line["family"]):
                # An answer after 4 s finds the exchange forgotten, a connection silent for 5 s too.
                expected = plain(line)
                if line["probe"] in ("late.a.5000.4", "raw.a.5"):
                    expected = {"how": "timeout", "bytes": 14 if line["probe"].startswith("raw") else 0}
                self.assertEqual({key: line.get(key) for key in expected}, expected, line)

    def test_splitting_proxy(self):
        run = POOL.submit(Run, "pass", ["battery"], access=("--split",)).result()
        self.quiet_but_pieces(run)
        for line in run.lines:
            self.assertEqual({key: line.get(key) for key in plain(line)}, plain(line), line)
        self.assertEqual({p["src"] for p in run.seen["client-side", False] if p["proto"] == "tcp"},
                         {labmap.LINKS[1][3], labmap.LINKS[1][5]})
        # An address in silence, or one that refuses, looks like a failure after the connection.
        for mode, how in (("address-silence", "timeout"), ("address-reset", "reset")):
            run = POOL.submit(Run, mode, ["tls.c.ordinary"], access=("--split",)).result()
            self.assertEqual({(line["stage"], line["how"]) for line in run.lines}, {("handshake", how)})

    def test_other_traffic(self):
        """What a transfer gets of a link that another one fills: less, with nothing blocked."""
        alone, beside = (POOL.submit(Run, "pass", ["get.a.ordinary.262144/4@0.5", *other], down="rate 4mbit limit 50")
                         for other in ([], ["get.b.ordinary.1048576/4@0"]))
        alone, beside = (next(line for line in run.result().lines if line["probe"] == "get.a.ordinary.262144")
                         for run in (alone, beside))
        self.assertEqual((alone["how"], beside["how"]), ("done", "done"))
        self.assertGreater(beside["ms"], 1.2 * alone["ms"])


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

    def test_no_usb_device_is_there(self):
        """A phone on the host's USB cannot be opened from the lab: not one node of the bus (major 189) is in its /dev."""
        look = "import os, sys\nfor at, _, files in os.walk('/dev'):\n    for name in files:\n        try: node = " \
               "os.lstat(os.path.join(at, name))\n        except OSError: continue\n" \
               "        if os.major(node.st_rdev) == 189: print(os.path.join(at, name))"
        here = subprocess.run(["python3", "-I", "-c", look], capture_output=True, text=True, check=True).stdout.split()
        done = lab("python3", "-I", "-c", look)
        self.assertEqual((done.returncode, done.stdout), (0, ""), done.stderr)
        if not here:
            self.skipTest("this machine shows no USB device either, so nothing was proved")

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

    def test_a_box_that_lost_packets_makes_the_run_void(self):
        """Also with no --out, where no witness writes. The box is stopped until its queue is full."""
        script = 'kill -STOP "$LAB_BOX"; python3 -I -c "$1"; kill -CONT "$LAB_BOX"; sleep 1'
        flood = "import socket; s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); " \
                f"[s.sendto(b'x', ('{labmap.address('a', 4)}', 5000)) for _ in range(20000)]"
        done = lab("sh", "-c", script, "sh", flood)
        self.assertEqual(done.returncode, 98, done.stderr)

    def test_a_dead_box_passes_nothing(self):
        script = 'for p in /proc/[0-9]*; do case "$(tr "\\0" " " <$p/cmdline)" in ' \
                 'python3*box.py*) kill -KILL ${p#/proc/};; esac; done; PROBE_BOUND=0.5 exec "$@"'
        done = lab("sh", "-c", script, "sh", *PROBES, "tls.a.ordinary", "udp.a.443", "dns.net.ordinary.A")
        self.assertEqual(done.returncode, 98, done.stderr)
        self.assertEqual({json.loads(line)["how"] for line in done.stdout.splitlines()}, {"timeout"})


def tests_in(suite):
    for test in suite:
        yield from tests_in(test) if isinstance(test, unittest.TestSuite) else [test]


def main(module, start):
    """Runs a module's tests; start begins the run of a mode that a chosen test will read."""
    loader = unittest.defaultTestLoader
    suite = loader.loadTestsFromNames(sys.argv[1:], module) if sys.argv[1:] else loader.loadTestsFromModule(module)
    # The modes the chosen tests ask for are run side by side, ahead of the tests that read them.
    chosen = {test.id().rsplit(".", 1)[1].removeprefix("test_battery_") for test in tests_in(suite)}
    for mode in BATTERY:
        if mode.replace("-", "_") in chosen:
            start(mode)
    sys.exit(not unittest.TextTestRunner().run(suite).wasSuccessful())


if __name__ == "__main__":
    main(sys.modules[__name__], battery)
