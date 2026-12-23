#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Tests the tests: the client as the app would run it (client/), in the lab.

    python3 -I test_client.py [CLASS[.TEST] ...]

  Same      every mode gives it what it gives probes.py: the same expectations (test_modes.py's BATTERY), the same
            witness, over IPv4 and IPv6, for each of the battery's probes.
  Caps      no tier's bytes or time pass its cap, by the witness's count, whether the network answers or not.
  Hostile   servers that never stop, lie about lengths or answer what was not asked, and a phone that cannot send.
  Conduct   the order the seed gives, the spacing, the tries after a failure, what is refused before anything is sent.

It checks what the client sends and says. What a line means is nobody's business here."""

import collections
import functools
import json
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.dont_write_bytecode = True
sys.path.insert(0, HERE)
import hostile  # noqa: E402
import labmap  # noqa: E402
import probes  # noqa: E402
import test_modes as modes  # noqa: E402

TARGET = os.environ.get("CARGO_TARGET_DIR") or os.path.join(HERE, "client", "target")
CLIENT = os.environ.get("LAB_CLIENT") or os.path.join(TARGET, "release", "network-check")
TIERS = ("dns", "name", "address", "udp", "transfer")
# The lab's own numbers for a path of a millisecond or so: nobody's choice for a real one.
SETTINGS = {"seed": 1, "tries": 1, "spacing_ms": 0, "at_once": 100, "silence_ms": 1500, "second_answer_ms": 300,
            "longest_try_ms": 100_000, "arms_share_servers": True, "caps": [[10 ** 9, 600]] * 6}
CUTS = {"split": "inside-name", "tail": "after-name", "records": "records"}


def written(value):
    if isinstance(value, bool):
        return str(value).lower()
    if isinstance(value, list):
        return ",".join("/".join(map(str, item)) if isinstance(item, list) else str(item) for item in value)
    return str(value)


def plan(arms, settings=None, around=None):
    """The text the client reads: its settings, what is around it, its arms (client/src/bin/network-check.rs)."""
    lines = [("settings", {**SETTINGS, **(settings or {})}), ("around", around or {}), *(("arm", arm) for arm in arms)]
    return "".join("\t".join([what, *(f"{key}={written(value)}" for key, value in fields.items())]) + "\n"
                   for what, fields in lines)


def arm(label, family, **more):
    """The client's arm for one of probes.py's probes."""
    kind, host, port, rest = modes.parts(label)
    _, _, _, remote, number = modes.flow({"probe": label, "family": family, "cport": 0})
    if kind == "big":
        number = rest[0]
    said = {"label": f"{label}/{family}", "remote": f"[{remote}]:{number}" if family == 6 else f"{remote}:{number}"}
    if kind in ("dns", "dnstcp", "doh"):
        what = {"tier": "dns", "kind": {"dnstcp": "dns-tcp"}.get(kind, kind), "name": probes.NAMES[rest[0]], "type": rest[1]}
        if kind == "doh":
            what["resolver"] = labmap.RESOLVER
    elif kind in ("udp", "big", "late"):
        what = {"tier": "udp", "kind": "datagram", "bytes": 3000 if kind == "big" else 100,
                "late_seconds": int(rest[1]) if kind == "late" else 0}
    elif kind == "raw":
        what = {"tier": "address", "kind": "lines", "pause_ms": int(1000 * float(rest[0])) if rest else 0}
    elif kind == "ping":
        what = {"tier": "address", "kind": "ping"}
    else:
        what = {"tier": {"get": "transfer", "put": "transfer", "quic": "udp"}.get(kind, "name"),
                "kind": {"get": "down", "put": "up"}.get(kind, kind), "name": probes.NAMES[rest[0]]}
        if kind in ("get", "put", "quic") and rest[1:]:
            what["bytes"] = int(rest[1])
        elif rest[1:]:
            how = rest[1]
            what.update({"cut": CUTS[how]} if how in CUTS else {"ech_grease": True} if how == "ech" else
                        {"shares": "large"} if how == "stock" else {"preface": int(how.removeprefix("pad"))})
    return {**said, **what, **more}


class Checked(modes.Run):
    """One run of the client in the lab."""

    def __init__(self, mode, arms, change=None, around=None, access=(), down="", up="", **settings):
        super().__init__(mode, [], change, access=access, down=down, up=up, command=[CLIENT],
                         said=plan(arms, settings, around))
        all_lines = self.lines
        self.head, self.spent = all_lines[0]["run"], next((line["spent"] for line in all_lines if "spent" in line), None)
        self.summaries = {line["summary"]["label"]: line for line in all_lines if "summary" in line}
        self.tries = [line for line in all_lines if "try" in line]
        # As probes.py writes them, for the tables of test_modes.py.
        self.lines = [{**line, "probe": line["try"].rpartition("/")[0]} for line in self.tries]
        for line in self.lines:
            if line["probe"].startswith(("udp.", "big.", "late.")):
                line["back"] = int(line["how"] == "done")


@functools.cache
def battery(mode):
    return modes.POOL.submit(Checked, mode, [arm(label, family) for label in probes.BATTERY for family in (4, 6)])


class Same(modes.Checks):
    """And the modes that need more than one try of each: residual's is in Conduct."""

    def test_chance(self):
        self.check_chance(modes.POOL.submit(
            Checked, "chance", [arm("tls.b.listed", 4)], tries=50, spacing_ms=60).result())

    def test_hours(self):
        self.check_hours(modes.POOL.submit(
            Checked, "hours", [arm("tls.a.listed", 4)], tries=5, spacing_ms=1500, silence_ms=1000).result())

    def test_quic_residual(self):
        def sooner(policy):
            policy["rules"][0]["residual"].update(seconds=2, after=0)
        follow = {"follow": "quic.a.ordinary/6", "follow_ms": [100, 2500]}
        run = modes.POOL.submit(Checked, "quic-name-residual", [
            arm("quic.a.listed", 6, **follow), arm("quic.a.ordinary", 6, only_after=True),
            arm("quic.b.ordinary", 6),
            arm("tls.a.listed", 6)], sooner, silence_ms=700, arms_share_servers=False).result()
        self.assertEqual({(line["try"], line["round"]): line["how"] for line in run.tries}, {
            ("quic.a.listed/6", 0): "timeout", ("quic.a.ordinary/6", 0): "timeout", ("quic.a.ordinary/6", 1): "done",
            ("quic.b.ordinary/6", 0): "done", ("tls.a.listed/6", 0): "done"})


def same(mode):
    def test(self):
        run = battery(mode).result()
        self.assertEqual(len(run.lines), 2 * len(probes.BATTERY))
        self.check(run, *modes.BATTERY[mode])
    return test


for name in modes.BATTERY:
    setattr(Same, "test_battery_" + name.replace("-", "_"), same(name))


class Caps(unittest.TestCase):
    # Every kind of test, the ones that answer and the ones that do not.
    ARMS = [arm(label, family) for family in (4, 6) for label in (
        "dns.net.ordinary.A", "dnstcp.net.listed.A", "doh.out.listed.A", "tls.a.ordinary", "tls.a.listed",
        "tls.a.listed.stock", "http.a.listed", "raw.a", "tls.b.listed.split", "ping.a", "udp.a.5000", "big.a.5000",
        "quic.a.ordinary", "quic.a.listed", "get.a.listed.200000", "put.a.listed.200000")]

    def crossed(self, run):
        """The bytes each tier put on the client's link, both ways, headers and repeats included."""
        tiers = {arm["label"]: arm["tier"] for arm in self.ARMS}
        tier_of = {modes.flow(line): tiers[line["try"]] for line in run.lines if "cport" in line}
        crossed = collections.Counter()
        for out in (True, False):
            for p in run.seen["client", out]:
                key = modes.flow_of(p)
                # A piece of a packet and an error about a datagram have no ports; only the UDP tier brings any: its big
                # datagrams, and a QUIC server's last words to a socket already closed.
                tier = tier_of.get(key, "udp" if key[0] in ("fragment", "icmp") else "unknown")
                crossed[tier] += p["length"]
        return crossed

    # What the metered caps allow is a quarter of an hour's silence: where nothing answers, a tenth of them.
    TENTH = [[10_000, 90], [60_000, 360], [15_000, 120], [15_000, 120], [300_000, 240], [400_000, 900]]
    METERED = [[100_000, 90], [600_000, 360], [100_000, 120], [75_000, 120], [3_000_000, 240], [4_000_000, 900]]

    @classmethod
    def setUpClass(cls):
        def everything(policy):
            policy["rules"][0].update(when={})
        cls.runs = {}
        for name, mode, change, down, caps in (
                ("answers", "pass", None, "", cls.METERED),
                ("loses", "pass", None, "loss 5% seed 3", cls.METERED),
                ("loses much", "pass", None, "loss 15% seed 3", cls.METERED),
                ("held", "rate", None, "", cls.METERED),
                ("nothing", "address-silence", everything, "", cls.TENTH),
                *((mode, mode, None, "", cls.TENTH) for mode in ("name-silence", "name-reset", "residual-refreshed"))):
            whole = caps is cls.METERED
            # Held to a rate, a transfer is silent for longer, and few of them fill the cap.
            held = mode == "rate"
            cls.runs[name] = caps, modes.POOL.submit(
                Checked, mode, cls.ARMS, change, down=down, up=down, tries=8 if held else 60 if whole else 30, at_once=6,
                silence_ms=3000 if held else 400, caps="metered" if whole else caps)

    def kept(self, name):
        caps, run = self.runs[name][0], self.runs[name][1].result()
        crossed = self.crossed(run)
        self.assertNotIn("unknown", crossed)
        for tier, (limit, _) in zip(TIERS, caps):
            with self.subTest(name, tier=tier):
                self.assertLessEqual(crossed[tier], run.spent[tier]["bytes"], "more crossed than was charged")
                self.assertLessEqual(run.spent[tier]["bytes"], limit)
        self.assertIn("bytes", {line.get("why") for line in run.tries})
        return run

    def test_bytes_when_all_answers(self):
        run = self.kept("answers")
        # The caps are used, not only kept: most of each is spent.
        for tier, (limit, _) in zip(TIERS, self.METERED):
            self.assertGreater(run.spent[tier]["bytes"], 0.6 * limit, tier)

    def test_bytes_when_nothing_answers(self):
        self.kept("nothing")

    def test_bytes_when_names_are_refused(self):
        for mode in ("name-silence", "name-reset", "residual-refreshed"):
            self.kept(mode)

    def test_bytes_on_a_link_that_loses(self):
        self.kept("loses")
        self.kept("loses much")

    def test_bytes_when_what_exceeds_a_rate_is_dropped(self):
        """An upload crosses twice and more there: the system sends again what was dropped on the way."""
        run = self.kept("held")
        self.assertGreater(sum(line["how"] == "done" and line["probe"].startswith("put") for line in run.lines), 0)

    def test_time(self):
        caps = [[10 ** 9, 2]] * 5 + [[10 ** 9, 7]]
        run = modes.POOL.submit(Checked, "address-silence", self.ARMS, lambda policy: policy["rules"][0].update(when={}),
                                tries=60, at_once=6, silence_ms=900, caps=caps).result()
        for tier in TIERS:
            # A try begins inside the cap and waits no longer than it; the rest is a busy machine's.
            self.assertLess(run.spent[tier]["ms"], 2600, tier)
        self.assertLess(sum(run.spent[tier]["ms"] for tier in TIERS), 7900)
        self.assertEqual({line.get("why") for line in run.tries}, {None, "time"})
        self.assertGreater(sum(line.get("why") == "time" for line in run.tries), len(run.tries) / 2)


class Hostile(unittest.TestCase):
    maxDiff = None
    """What answers may be forged and may never stop: every try ends by itself, in bytes, in time and in memory."""

    def met(self, arms, **settings):
        """The tries against servers of hostile.py, by the server's name, and what the whole took."""
        arms = [{"label": name, "tier": tier, "remote": f"127.0.0.1:{hostile.PORTS[name]}", **more}
                for name, tier, more in arms]
        settings = {"silence_ms": 500, "longest_try_ms": 3000, "at_once": 20, "caps": [[2_000_000, 20]] * 6, **settings}
        done = modes.lab("python3", "-I", os.path.join(HERE, "hostile.py"), CLIENT, input=plan(arms, settings))
        self.assertEqual(done.returncode, 0, done.stderr)
        lines = [json.loads(line) for line in done.stdout.splitlines()]
        return {line["try"]: line for line in lines if "try" in line}, lines[-1], next(
            line["spent"] for line in lines if "spent" in line)

    def test_every_try_ends(self):
        name = {"name": labmap.ORDINARY}
        http, tls, dns = {"kind": "http", **name}, {"kind": "tls", **name}, {"kind": "dns", "type": "A", **name}
        down = {**tls, "kind": "down", "bytes": 1000}
        tries, whole, _ = self.met([
            ("http-endless-head", "name", http), ("http-endless-body", "name", http), ("http-drip", "name", http),
            ("http-crumbs", "name", http), ("http-page", "name", http), ("tls-after-the-end", "name", tls),
            ("tls-endless-body", "transfer", down), ("tls-another-length", "transfer", down),
            ("tls-endless-handshake", "name", tls), ("dns-strangers", "dns", dns), ("dns-flood", "dns", dns),
            ("dns-garbled", "dns", dns), ("dns-garbled-then-right", "dns", dns),
            ("dns-tcp-endless", "dns", {**dns, "kind": "dns-tcp"}), ("quic-strangers", "udp", {"kind": "quic", **name})])
        more = "more than asked"
        self.assertEqual({server: line["how"] for server, line in tries.items()}, {
            "http-endless-head": more, "http-endless-body": more, "http-drip": "timeout", "http-crumbs": more,
            "http-page": "done", "tls-after-the-end": "closed", "tls-endless-body": more,
            "tls-another-length": tries["tls-another-length"]["how"],
            "tls-endless-handshake": tries["tls-endless-handshake"]["how"],
            "dns-strangers": "timeout", "dns-flood": more, "dns-garbled": "garbled", "dns-garbled-then-right": "done",
            "dns-tcp-endless": more, "quic-strangers": "timeout"})
        # Whichever of two reasons to end is met first.
        self.assertIn(tries["tls-another-length"]["how"], (more, "an answer of another length"))
        self.assertNotIn(tries["tls-endless-handshake"]["how"], ("done", "timeout"))
        for server, line in tries.items():
            with self.subTest(server):
                self.assertLess(line["wire"], 20_100)
                self.assertLess(line["ms"], 3400)
        # A stranger's datagrams do not lengthen the silence, and are not the answer.
        self.assertLess(tries["dns-strangers"]["ms"], 900)
        self.assertLess(tries["quic-strangers"]["ms"], 2000)
        self.assertEqual(tries["dns-garbled-then-right"]["addresses"], ["192.0.2.9"])
        self.assertEqual((tries["dns-garbled-then-right"]["garbled"], tries["dns-garbled"]["garbled"]), (1, 1))
        self.assertEqual((tries["http-page"]["status"], tries["http-page"]["bytes"]), (403, 15000))
        self.assertLess(whole["seconds"], 15)
        self.assertLess(whole["megabytes"], 60)

    def test_a_flood_crosses_no_further_than_was_set_aside(self):
        """What the system takes in before the try has read it crosses too."""
        name = {"name": labmap.ORDINARY}
        for server, more in (("http-endless-body", {"kind": "http"}), ("http-endless-head", {"kind": "http"}),
                             ("dns-tcp-endless", {"kind": "dns-tcp", "type": "A"}), ("tls-another-length", {"kind": "tls"})):
            tries, whole, spent = self.met([(server, "name", {**name, **more})])
            self.assertNotEqual(tries[server]["how"], "done")
            self.assertLess(whole["crossed"], 40_000, server)

    def test_what_the_phone_cannot_do_is_no_failure_of_the_network(self):
        arms = [arm("tls.a.ordinary", 6, follow="after", follow_ms=[0]), {**arm("tls.b.ordinary", 6), "label": "after",
                "only_after": True}, arm("udp.a.5000", 6), arm("tls.a.ordinary", 4)]
        script = 'ip -6 route del default; exec "$0"'
        environment = {**os.environ, "PATH": os.environ["PATH"] + ":/usr/sbin:/sbin"}
        done = modes.lab("sh", "-c", script, CLIENT, input=plan(arms), env=environment)
        lines = [json.loads(line) for line in done.stdout.splitlines()]
        self.assertEqual({line["try"]: (line["how"], line.get("why")) for line in lines if "try" in line}, {
            "tls.a.ordinary/6": ("not run", "no way"), "udp.a.5000/6": ("not run", "no way"),
            "tls.a.ordinary/4": ("done", None)}, done.stderr)
        summary = next(line["summary"] for line in lines if line.get("summary", {}).get("label") == "tls.a.ordinary/6")
        self.assertEqual((summary["tries"], summary["not_run"], summary["ended"]), (0, 1, {}))


class Conduct(modes.Checks):
    def run_of(self, mode, arms, change=None, **settings):
        return modes.POOL.submit(Checked, mode, arms, change, **settings).result()

    def test_the_seed_gives_the_order(self):
        arms = [arm(label, 4) for label in ("udp.a.5000", "udp.b.443", "udp.c.5000", "udp.a.443", "ping.a")]
        orders = []
        for seed in (1, 1, 2):
            run = self.run_of("pass", arms, seed=seed, at_once=1, tries=6)
            tries = [(line["try"], line["round"]) for line in run.tries]
            self.assertEqual(sorted(tries), sorted((a["label"], n) for a in arms for n in range(6)))
            udp = [label for label, _ in tries if label != "ping.a/4"]
            # Every round holds every arm once.
            self.assertTrue(all(len(set(udp[at:at + 4])) == 4 for at in range(0, 24, 4)), udp)
            orders.append(tries)
        self.assertEqual(orders[0], orders[1])
        self.assertNotEqual(orders[0], orders[2])

    def test_a_follow_up_does_not_outlast_the_tier(self):
        arms = [arm("tls.c.ordinary", 4, follow="tls.c.ordinary/4", follow_ms=[100, 8000])]
        run = self.run_of("address-silence", arms, silence_ms=300, spacing_ms=5000, tries=9,
                          caps=[[10 ** 9, 2]] * 5 + [[10 ** 9, 9]])
        self.assertLess(run.spent["name"]["ms"], 2500)
        self.assertEqual([(line["round"], line.get("why")) for line in run.tries if "after" in line],
                         [(0, None), (1, "time")])
        self.assertEqual(sum(line.get("why") == "time" for line in run.tries), 9)

    def test_the_spacing_is_kept_at_each_server(self):
        arms = [arm("tls.a.ordinary", 4), arm("tls.a:8443.ordinary", 4), arm("tls.a.ordinary", 6)]
        run = self.run_of("pass", arms, tries=4, spacing_ms=300, at_once=3, arms_share_servers=False)
        for a in arms:
            at = [line["at_ms"] for line in run.tries if line["try"] == a["label"]]
            self.assertEqual(len(at), 4)
            self.assertTrue(all(later - before >= 299 for before, later in zip(at, at[1:])), at)
        self.assertLess(max(line["at_ms"] for line in run.tries), 3 * 300 + 900, "servers waited for each other")

    def test_what_follows_a_failure(self):
        def shorter(policy):
            policy["rules"][0]["residual"]["seconds"] = 2
        follow = {"follow": "tls.a.ordinary/4", "follow_ms": [100, 2500]}
        arms = [
            arm("tls.a.listed", 4, control="tls.a:8443.ordinary/4", **follow),
            arm("tls.a.ordinary", 4, only_after=True), arm("tls.a:8443.ordinary", 4), arm("tls.b.ordinary", 4)]
        run = self.run_of("residual", arms, shorter, tries=2, at_once=1, silence_ms=700, arms_share_servers=False)
        after = [line for line in run.tries if "after" in line]
        self.assertEqual([(line["try"], line["after"], line["round"], line["how"], line["stage"]) for line in after], [
            ("tls.a.ordinary/4", "tls.a.listed/4", 0, "timeout", "connect"),
            ("tls.a.ordinary/4", "tls.a.listed/4", 1, "done", "answer")])
        self.assertEqual(run.summaries["tls.a.listed/4"], {
            "summary": {**run.summaries["tls.a.listed/4"]["summary"], "tries": 2, "done": 0, "not_run": 0,
                        "ended": {"answer timeout": 2}},
            "control": {**run.summaries["tls.a.listed/4"]["control"], "tries": 2, "done": 2, "ended": {}},
            "after": {**run.summaries["tls.a.listed/4"]["after"], "tries": 2, "done": 1, "ended": {"connect timeout": 1}}})
        self.assertNotIn("tls.a.ordinary/4", run.summaries)

    def test_nothing_is_sent_where_it_must_not_be(self):
        arms = [arm("tls.a.ordinary", 4), arm("dns.net.ordinary.A", 4)]
        for around, why in (({"captive_portal": True}, "captive portal"), ({"another_vpn": True}, "another VPN")):
            run = self.run_of("pass", arms, around=around)
            self.assertEqual((run.head["forbidden"], run.tries, run.spent), (why, [], None))
            self.assertEqual(run.seen["client", True], [])
        run = self.run_of("pass", arms, around={"validated": False, "private_dns": True})
        self.assertEqual((run.head["forbidden"], len(run.tries)), (None, 2))
        self.assertEqual(run.head["around"]["validated"], False)

    def test_a_plan_that_cannot_be_meant_is_refused(self):
        tls, runs = arm("tls.a.listed", 4), []
        for arms, settings, words in (
                ([tls, arm("tls.a.ordinary", 4)], {"arms_share_servers": False}, "different names to one server"),
                ([tls, tls], {}, "one label"), ([{**tls, "control": "x"}], {}, "no arm x"),
                ([tls], {"tries": 0}, "nothing"), ([{**tls, "colour": 1}], {}, "unknown colour"),
                ([tls], {"spacing_ms": "soon"}, "spacing_ms=soon cannot be read"),
                ([{**tls, "name": "listed.lab.test."}], {}, "no name that can be shown"),
                ([{**tls, "name": "x" * 64}], {}, "no name that can be shown"),
                ([{**tls, "name": "192.0.2.1"}], {}, "no name that can be shown"),
                ([{**tls, "preface": 7}], {}, "8 to 999"),
                ([tls, {**arm("doh.out.listed.A", 4), "remote": tls["remote"]}], {"arms_share_servers": False},
                 "different names to one server")):
            runs.append((words, modes.POOL.submit(Checked, "pass", arms, **settings)))
        for words, run in runs:
            with self.subTest(words), self.assertRaisesRegex(AssertionError, words):
                run.result()

    def test_a_network_that_translates_shows_its_prefix(self):
        """The lab has no NAT64: only its resolver's part is made up, by the box."""
        def translating(policy):
            policy["rules"] = [{"name": "dns64", "when": {"dns": ["ipv4only.arpa"], "dns_type": ["AAAA"]}, "do": {
                "action": "answer", "addresses": ["64:ff9b::c000:aa", "64:ff9b::c000:ab"], "ttl": 60}}]
        ask = {**arm("dns.net.ordinary.AAAA", 4), "label": "nat64", "name": "ipv4only.arpa"}
        for change, prefix in ((translating, "64:ff9b::/96"), (None, None)):
            line, = self.run_of("pass", [ask], change).tries
            self.assertEqual((line["how"], line["nat64"]), ("done", prefix))

    def test_a_curve_of_each_transfer(self):
        arms = [arm(label, 4) for label in ("get.a.listed.49152", "get.a.ordinary.49152", "put.a.listed.49152")]
        run = self.run_of("rate", arms)
        for line in run.tries:
            curve = line["curve"]
            self.assertEqual(curve, sorted(curve))
            self.assertEqual([bytes_ for _, bytes_ in curve], sorted(bytes_ for _, bytes_ in curve))
            self.assertEqual(curve[-1][1], 49152 if line["try"].startswith("put") else line["wire"])
            if ".listed." in line["try"]:
                self.assertGreater(len(curve), 3)
                self.assertGreater(curve[-1][0] - curve[0][0], 1000)
        line, = self.run_of("cut", [arm("get.c.ordinary.49152", 4)]).tries
        self.assertEqual((line["how"], line["bytes"], line["curve"][-1][1]), ("timeout", 0, line["wire"]))
        self.assertGreater(line["wire"], 14000)

    def test_a_large_hello_is_cut_by_the_network_itself(self):
        """Of its own accord it takes two segments, so a box that joins none does not see the name, and one that reads a
        cut record sees it when it ends in the first: where that is, the client says."""
        for mode, seen in (("name-reset", lambda line: False), ("name-reset-reassembled", lambda line: True),
                           ("name-reset-partial", lambda line: line["name_ends"] <= 1448 - 20 * (line["family"] == 6))):
            run = self.run_of(mode, [arm("tls.a.listed.stock", family) for family in (4, 6)], tries=6)
            for line in run.tries:
                self.assertGreater(line["hello"], 1448)
                self.assertEqual(line["how"], "reset" if seen(line) else "done", (mode, line))
        # And a box that lets whole messages of known protocols pass takes it for none, whatever it names.
        run = self.run_of("allow-protocol", [arm("tls.a.ordinary.stock", 4), arm("tls.b.ordinary", 4)])
        self.assertEqual({line["try"]: line["how"] for line in run.tries},
                         {"tls.a.ordinary.stock/4": "timeout", "tls.b.ordinary/4": "done"})

    def test_another_key_is_said_to_be_one(self):
        """The same tests against a client told to trust a key that is not the server's: the authority's own."""
        arms = [arm("tls.a.ordinary", 4), arm("quic.a.ordinary", 4)]
        done = modes.lab("sh", "-c", 'LAB_CERTIFICATE="$LAB_CA" exec "$0"', CLIENT, input=plan(arms))
        lines = [json.loads(line) for line in done.stdout.splitlines()]
        self.assertEqual([(line["stage"], line["how"]) for line in lines if "try" in line],
                         [("handshake", "other key")] * 2, done.stderr)


if __name__ == "__main__":
    modes.main(sys.modules[__name__], battery)
