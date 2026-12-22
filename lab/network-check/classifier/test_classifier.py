#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Tests the plan, the reader, the rule and its analysis, on lines that made.py writes: no lab, no network.

    python3 -I test_classifier.py [CLASS[.TEST] ...]"""

import contextlib
import io
import json
import math
import os
import random
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.dont_write_bytecode = True
sys.path[:0] = [HERE, os.path.dirname(HERE)]
import development  # noqa: E402
import exact  # noqa: E402
import labmap  # noqa: E402
import lines  # noqa: E402
import made  # noqa: E402
import plan  # noqa: E402
import rule  # noqa: E402
import score  # noqa: E402

# N4's caps for a network that is not metered: bytes and seconds of each tier, and of the whole.
N4 = ((200_000, 90), (1_500_000, 360), (200_000, 120), (150_000, 120), (20_000_000, 240))
N4_WHOLE = (22_000_000, 900)
UNKNOWN = "could not tell"


def looked(network=lambda arm, number: None, **more):
    return {one.kind: one for one in rule.findings(made.run(network, **more))}


def seen(network, **more):
    return {kind for kind, one in looked(network, **more).items() if one.verdict == rule.SEEN}


def of(change, *kinds, **wanted):
    """A network that changes the tries of these tests whose arm has these words (host="c")."""
    def network(arm, number):
        name = f"{arm.kind}-{arm.name}" if arm.name else arm.kind
        fits = (name in kinds or arm.kind in kinds) and all(getattr(arm, key) == value for key, value in wanted.items())
        return change if fits else None
    return network


def any_of(*networks):
    return lambda arm, number: next((found for found in (network(arm, number) for network in networks) if found), None)


class Exact(unittest.TestCase):
    def test_fisher(self):
        # Fisher's own tea: all four right of four, and three of four.
        self.assertAlmostEqual(exact.fisher(4, 4, 0, 4), 1 / 70)
        self.assertAlmostEqual(exact.fisher(3, 4, 1, 4), 17 / 70)
        self.assertEqual(exact.fisher(0, 5, 3, 5), 1)
        self.assertRaises(ValueError, exact.fisher, 5, 4, 0, 4)

    def test_so_few_failures(self):
        self.assertAlmostEqual(exact.at_most(0, 3, 0.5), 1 / 8)
        self.assertAlmostEqual(exact.at_most(1, 3, 0.5), 4 / 8)
        self.assertEqual(exact.at_most(3, 3, 0.5), 1)
        self.assertEqual((exact.tries_for(0.5, 0.02), exact.tries_for(0.263, 0.02)), (6, 13))

    def test_slower(self):
        self.assertAlmostEqual(exact.slower([1] * 6, [2] * 6), 1 / 924)
        self.assertAlmostEqual(exact.slower([1, 3], [2, 4]), 2 / 6)
        self.assertEqual(exact.slower([3, 4], [1, 2]), 1)
        # A tie counts as not slower.
        self.assertEqual(exact.slower([1], [1]), 1)
        self.assertEqual(exact.slower([], [1]), 1)

    def test_area(self):
        # Two sets that do not meet: the difference of their means over the smaller largest value.
        self.assertAlmostEqual(exact.area([1, 2], [5, 6]), 4 / 2)
        self.assertEqual(exact.area([1, 2], [2, 1]), 0)

    def test_interval(self):
        # Clopper and Pearson's closed ends: 1 - 0.025 ** (1/n).
        low, high = exact.interval(0, 46)
        self.assertEqual(low, 0)
        self.assertAlmostEqual(high, 1 - 0.025 ** (1 / 46), 6)
        low, high = exact.interval(5, 10)
        self.assertAlmostEqual(low, 0.18709, 4)
        self.assertAlmostEqual(high, 0.81291, 4)
        self.assertRaises(ValueError, exact.interval, 1, 0)


class Plan(unittest.TestCase):
    def test_within_the_caps(self):
        """All parts together, tier by tier and as a whole, whatever the network does."""
        for tier, (most_bytes, most_seconds) in enumerate(N4):
            self.assertLessEqual(sum(caps[tier][0] for caps in plan.CAPS.values()), most_bytes)
            self.assertLessEqual(sum(caps[tier][1] for caps in plan.CAPS.values()), most_seconds)
        for place, most in enumerate(N4_WHOLE):
            self.assertLessEqual(sum(cap[place] for caps in plan.CAPS.values() for cap in caps), most)

    def test_no_two_names_on_one_server(self):
        """Within a part, but for what follows a failure; and later parts keep off the ports a tested name has used, for as
        long as a residual block could last, but for the transfers, whose names have their own."""
        used = {}
        for part, labels in plan.ARMS.items():
            here = {}
            for label in labels:
                arm = plan.Arm(label)
                if arm.kind in ("tls", "http", "quic", "get"):
                    way = "udp" if arm.kind == "quic" else "tcp"
                    name = "c" if arm.name == "e" else arm.name
                    self.assertEqual(here.setdefault((arm.host, arm.port, arm.family, way), name), name, label)
                if arm.kind == "udp":
                    self.assertNotIn((arm.host, arm.port, arm.family, "udp"), used.get("x", ()))
            for key, name in here.items():
                used.setdefault(name, set()).add(key)
            if part in ("name", "shape"):
                self.assertFalse(used.get("x", set()) & used.get("c", set()))

    def test_a_name_a_server_and_a_port_are_crossed(self):
        for part, test in (("name", "tls"), ("transfer", "get")):
            arms = [plan.Arm(label) for label in plan.ARMS[part]]
            near = [(arm.name, arm.host, arm.port) for arm in arms if arm.kind == test and arm.host in "ab" and arm.family == 4]
            self.assertEqual(sorted(near), [("c", "a", 8443), ("c", "b", 443), ("x", "a", 443), ("x", "b", 8443)])

    def test_the_numbers_do_what_they_are_for(self):
        # Two servers, two families.
        self.assertLessEqual(exact.at_most(1, 4 * plan.NAME_ROUNDS, plan.LEAST_SHARE_OF_NAMES), rule.BETA)
        self.assertLessEqual(exact.at_most(0, 2 * plan.TCP_ROUNDS, plan.LEAST_SHARE), rule.BETA)
        self.assertLessEqual(exact.at_most(0, 2 * plan.TRANSFER_ROUNDS, plan.LEAST_SHARE), rule.BETA)
        self.assertLessEqual(exact.slower([1] * 2 * plan.TRANSFER_ROUNDS, [2] * 2 * plan.TRANSFER_ROUNDS), rule.ALPHA_SILENT)
        # The late tries after a failure begin when a block of 180 s, begun again by the last early one, is over.
        self.assertGreater(plan.AFTER[plan.EARLY], plan.AFTER[plan.EARLY - 1] + plan.SILENCE + 180_000)
        # Every transfer at 140 kbit/s, and the tier's time.
        self.assertLess(len(plan.ARMS["transfer"]) * plan.TRANSFER_ROUNDS * plan.BYTES / (140_000 / 8), 240)
        # A transfer at 650 bytes a second is not taken for one that stopped.
        self.assertGreater(plan.LONGEST_TRANSFER, 2 * plan.TRANSFER_SILENCE)

    def test_what_the_client_is_told(self):
        text = plan.written("name", 3)
        head, around, *arms = [line.split("\t") for line in text.splitlines()]
        self.assertIn(f"seed={3 * len(plan.PARTS) + 2}", head)
        self.assertEqual(around, ["around"])
        follows = [arm for arm in arms if any(word.startswith("follow=") for word in arm)]
        self.assertEqual(len(follows), 14)
        self.assertEqual(sum("only_after=true" in arm for arm in arms), 14)
        self.assertLessEqual(len(follows), plan.AT_ONCE["name"] - 4)
        ech = [line for line in plan.written("shape", 1).splitlines() if "ech_grease=true" in line]
        self.assertEqual(len(ech), 4)
        self.assertTrue(all("only_after" not in line for line in ech))
        self.assertNotIn("/6\t", plan.written("dns", 1, (4,)))

    def test_seeds(self):
        seeds = [plan.settings(part, seed)["seed"] for seed in range(5) for part in plan.PARTS]
        self.assertEqual(len(set(seeds)), len(seeds))


class Reader(unittest.TestCase):
    def setUp(self):
        self.lines = [json.loads(line) for line in made.run(of(made.SILENT, "tls-x")).splitlines()]

    def refused(self, found, words=""):
        text = found if isinstance(found, str) else "".join(json.dumps(line) + "\n" for line in found)
        with self.assertRaises(lines.Refused) as caught:
            lines.read(text)
        self.assertIn(words, str(caught.exception))

    def place(self, start):
        return next(at for at, line in enumerate(self.lines) if line.get("try", "").startswith(start))

    def changed(self, start, **more):
        at = self.place(start)
        return self.lines[:at] + [{**self.lines[at], **more}] + self.lines[at + 1:]

    def test_a_run_is_read(self):
        run = lines.read("".join(json.dumps(line) + "\n" for line in self.lines))
        self.assertEqual((run.seed, run.forbidden, run.parts), (1, None, plan.PARTS))
        self.assertEqual(sum(bool(went.arm.after) for went in run.tries), 4 * len(plan.AFTER))
        # A try's time is the part's own beginning and its own time in it.
        late = next(went for went in run.tries if (went.arm.label, went.round) == ("tls-c@b:443/4", 2))
        self.assertEqual(late.at, 2 * 300_000 + 2 * 3000)

    def test_the_labs_truth_is_refused(self):
        self.refused(self.changed("tls-c", mode="name-reset"), "mode")
        self.refused(self.changed("tls-c", policy="x"), "policy")
        self.refused(self.lines + [{"did": "silence", "proto": "tcp"}], "after the last")
        self.refused(self.lines[:-1] + [{"t": 1.0, "at": "client-side", "digest": "x"}] + self.lines[-1:], "nothing the client")
        for name in sorted(os.listdir(os.path.join(HERE, "..", "modes")))[:3]:
            with open(os.path.join(HERE, "..", "modes", name), encoding="utf-8") as file:
                self.refused(file.read())
                file.seek(0)
                self.refused(json.dumps(json.load(file)), "head")

    def test_another_plans_numbers_are_refused(self):
        for key, value in (("tries", 7), ("spacing_ms", 0), ("silence_ms", 1500), ("at_once", 100), ("longest_try_ms", 1)):
            head = json.loads(json.dumps(self.lines[0]))
            head["run"][key] = value
            self.refused([head] + self.lines[1:], key)
        head = json.loads(json.dumps(self.lines[0]))
        head["run"]["seed"] += 1
        self.refused([head] + self.lines[1:], "seed")
        # A part of another run.
        other = [json.loads(line) for line in made.run(seed=2).splitlines()]
        second = [at for at, line in enumerate(self.lines) if "run" in line][1]
        theirs = [at for at, line in enumerate(other) if "run" in line][1]
        self.refused(self.lines[:second] + other[theirs:], "seed")

    def test_tries_that_are_missing_or_too_many(self):
        at = self.place("tls-c")
        self.refused(self.lines[:at] + self.lines[at + 1:], "not all its tries")
        self.refused(self.lines[:at] + [self.lines[at]] + self.lines[at:], "twice")
        late = self.place("tls-x@a:443/4>c")
        self.refused(self.lines[:late] + self.lines[late + 1:], "after its first failure")
        self.refused(self.changed("tls-c", round=6), "no round")
        self.refused(self.changed("tls-c", **{"try": "tls-c@page:443/4"}), "no such arm")
        self.refused(self.changed("tls-c@b:443/4", family=6), "not as the plan")
        self.refused(self.changed("tls-c", after="tls-x@a:443/4"), "not as the plan")
        # An arm the client left out, summary and all.
        self.refused([line for line in self.lines if line.get("try") != "udp@c:443/4" and
                      line.get("summary", {}).get("label") != "udp@c:443/4"], "arms")
        self.refused(self.lines[:-1], "end")
        self.refused(self.lines[1:], "head")
        self.refused("", "head")

    def test_a_summary_that_counts_otherwise(self):
        at = next(at for at, line in enumerate(self.lines) if "summary" in line)
        found = json.loads(json.dumps(self.lines))
        found[at]["summary"]["done"] -= 1
        self.refused(found, "counts other")

    def test_broken_words(self):
        good = [json.dumps(line) for line in self.lines]
        for broken in ("{", "[]", "1", '{"try": NaN}', '{"run": 1, "run": 2}', "\x00", "[" * 100_000, '{"at_ms": 1e999}'):
            with self.subTest(broken[:20]):
                self.refused("\n".join(good[:3] + [broken] + good[3:]))
        self.refused("x" * (lines.LONGEST_LINE + 1), "more than")
        self.refused("{}\n" * (lines.MOST_LINES + 1), "more than")
        for key, value in (("how", None), ("how", 3), ("ms", "12"), ("ms", True), ("wire", -1), ("wire", 1.5), ("at_ms", -1),
                           ("stage", "elsewhere"), ("round", True), ("round", -1)):
            with self.subTest(key, value=value):
                self.refused(self.changed("tls-c", **{key: value}))
        self.refused(self.changed("tls-c", why="bytes"))
        self.refused(self.changed("tls-c", how="not run"), "run, or not run")
        self.refused(self.changed("dns-x", addresses="198.51.100.10"))
        self.refused(self.changed("dns-x", addresses=["<b>"]), "addresses")
        self.refused(self.changed("dns-x", late={"rcode": 0}), "addresses")
        self.refused(self.changed("tls-c", late={"rcode": 0, "addresses": []}), "half")
        for curve in ([[2, 1], [1, 2]], [[1, 2], [2, 1]], [[1]], ["x"], [[True, 1]]):
            self.refused(self.changed("get-c", curve=curve), "curve")

    def test_any_line_changed_is_read_or_refused(self):
        """Whatever a stranger wrote into one line, the reader and the rule end with a finding or a refusal."""
        chance = random.Random(5)
        values = (None, True, -1, 0, 3, 1e300, "", "done", "timeout", "reset", "x" * 300, [], [1], {}, {"rcode": 3}, [[0, 0]])
        read = 0
        for _ in range(150):
            found = json.loads(json.dumps(self.lines))
            line = chance.choice([one for one in found if "try" in one])
            line[chance.choice(list(line))] = chance.choice(values)
            try:
                rule.findings("".join(json.dumps(one) + "\n" for one in found))
                read += 1
            except lines.Refused:
                pass
        self.assertGreater(read, 5)

    def test_a_run_that_ended_early(self):
        """Fewer parts are a run; a run that was forbidden sent nothing."""
        self.assertEqual(lines.read(made.run(parts=plan.PARTS[:2])).parts, plan.PARTS[:2])
        head = json.loads(json.dumps(self.lines[0]))
        head["run"]["forbidden"] = "captive portal"
        found = rule.findings(json.dumps(head))
        self.assertEqual({one.verdict for one in found}, {UNKNOWN})
        self.assertIn("captive portal", found[0].why)
        self.refused([head] + self.lines[1:], "nothing was to be sent")
        self.refused([head] + self.lines[next(at for at, line in enumerate(self.lines) if at and "run" in line):], "forbidden")


class Rule(unittest.TestCase):
    def only(self, network, *kinds, **more):
        """These kinds are seen and no other."""
        found = looked(network, **more)
        self.assertEqual({kind for kind, one in found.items() if one.verdict == rule.SEEN}, set(kinds))
        return found

    def test_nothing_blocks(self):
        found = looked()
        self.assertEqual({one.verdict for one in found.values()}, {rule.NOT_SEEN})
        self.assertEqual(set(found), set(rule.KINDS))

    def test_a_name(self):
        for change, how in ((made.SILENT, "silence (handshake)"), (made.RESET, "reset (handshake)"),
                            ({"how": "closed", "stage": "answer"}, "closed (answer)"),
                            ({"how": "other key", "stage": "handshake"}, "another's answer (handshake)")):
            found = self.only(of(change, "tls-x"), "tls-name")["tls-name"].said()
            self.assertEqual((found["test"]["tries"], found["test"]["failed"], found["control"]["failed"]), (24, 24, 0))
            self.assertEqual(found["test"]["ends"], {how: 24})
            self.assertEqual(found["families"], [4, 6])
            self.assertNotIn("not_every_time", found)
            self.assertNotIn("not_told_apart_from", found)

    def test_a_name_over_one_family(self):
        self.assertEqual(self.only(of(made.SILENT, "tls-x", family=6), "tls-name")["tls-name"].families, (6,))

    def test_a_name_on_one_port(self):
        found = self.only(of(made.SILENT, "tls-x", port=443), "tls-name")["tls-name"]
        self.assertTrue(found.said()["not_every_time"])

    def chance(self, count, change):
        """The tested name fails in `count` of its 24 tries."""
        left = [count]

        def network(arm, number):
            if arm.kind == "tls" and arm.name == "x" and left[0]:
                left[0] -= 1
                return change
            return None
        return looked(network)["tls-name"].verdict

    def test_a_name_now_and_then(self):
        """The edges: one lost try of 24 is still "not seen", and a few are neither."""
        self.assertEqual([self.chance(count, made.SILENT) for count in (0, 1, 2, 3)],
                         [rule.NOT_SEEN, rule.NOT_SEEN, UNKNOWN, UNKNOWN])
        self.assertEqual([self.chance(count, made.RESET) for count in (1, 2)], [UNKNOWN, UNKNOWN])
        # The first six tries are one server's over IPv4, held against that family's control.
        self.assertEqual(self.chance(8, made.SILENT), rule.SEEN)
        self.assertEqual(self.chance(5, made.RESET), rule.SEEN)

    def test_a_single_reset_is_never_enough(self):
        def network(arm, number):
            return made.RESET if (arm.kind, arm.name, arm.host, number) == ("tls", "x", "a", 0) and arm.family == 4 else None
        self.only(network)

    def test_nothing_with_the_control_says_nothing_of_the_name(self):
        found = looked(of(made.SILENT, "tls"))
        self.assertEqual(found["tls-name"].verdict, UNKNOWN)
        self.assertEqual(found["tls-ech"].verdict, UNKNOWN)
        self.assertNotIn(rule.SEEN, {found[kind].verdict for kind in ("tls-name", "tls-other-names", "tls-ech", "http-host")})

    def test_other_names(self):
        found = self.only(of(made.SILENT, "tls-x", "tls-n"), "tls-other-names")
        self.assertEqual(found["tls-name"].verdict, UNKNOWN)
        self.assertEqual(self.only(of(made.SILENT, "tls-n"), "tls-other-names")["tls-name"].verdict, rule.NOT_SEEN)

    def test_a_name_where_the_third_was_not_reached(self):
        found = self.only(any_of(of(made.SILENT, "tls-x"), of(made.NO_WAY_IN, "tls", "http", "lines", "get", "udp", "quic",
                                                              host="c")), "tls-name", "address")
        self.assertEqual(found["tls-name"].instead, ("tls-other-names",))

    def test_ech(self):
        self.only(of(made.SILENT, "tls-e"), "tls-ech")
        self.only(of(made.SILENT, "tls-e", host="a"), "tls-ech")

    def test_host(self):
        for change in (made.RESET | {"stage": "answer"}, made.PAGE, {"how": "timeout", "stage": "answer"},
                       {"status": 451}, {"how": "an answer without its length", "status": 200}):
            self.only(of(change, "http-x"), "http-host")

    def test_every_host(self):
        """A sign-in page: nothing else is said of such a network."""
        away = of(made.NO_WAY_IN, "tls", "get", "udp", "quic", "doh")
        found = self.only(any_of(of({"status": 302}, "http", host="a"), of({"status": 302}, "http", host="b"),
                                 of({"status": 302}, "http", host="c"), away), "http-any-host")
        self.assertEqual(found["address"].verdict, UNKNOWN)
        self.assertEqual(self.only(of({"status": 302}, "http"), "http-any-host")["tls-name"].verdict, rule.NOT_SEEN)

    def test_a_server(self):
        gone = of(made.NO_WAY_IN, "tls", "http", "lines", "get", "udp", "quic", host="c")
        found = self.only(gone, "address")
        self.assertEqual(found["address"].about, ["c"])
        self.assertEqual(found["port"].verdict, rule.NOT_SEEN)
        # Refused over TCP alone; two servers; over one family.
        self.only(of(made.REFUSED, "tls", "http", "lines", "get", host="c"), "address")
        both = any_of(gone, of(made.NO_WAY_IN, "http", "lines", host="page"))
        self.assertEqual(self.only(both, "address")["address"].about, ["c", "page"])
        one = self.only(of(made.NO_WAY_IN, "tls", "http", "lines", "get", "udp", "quic", host="b", family=6), "address")
        self.assertEqual(one["address"].families, (6,))

    def test_a_server_with_tested_names(self):
        """Server a is asked with the tested name on two ports: what follows a failure tells its silence from the name's."""
        found = self.only(of(made.NO_WAY_IN, "tls", "http", "lines", "get", "udp", "quic", host="a"), "address")
        self.assertEqual(found["address"].about, ["a"])
        self.assertNotEqual(found["tls-name"].verdict, rule.SEEN)

    def test_all_but_one_server(self):
        away = any_of(*(of(made.NO_WAY_IN, "tls", "http", "lines", "get", "udp", "quic", host=host) for host in ("b", "c")),
                      of(made.NO_WAY_IN, "http", "lines", host="page"), of(made.NO_WAY_IN, "doh", "dns-who"))
        found = self.only(away, "address", "encrypted-dns")
        self.assertEqual(found["address"].about, ["b", "c", "out", "page"])

    def test_the_networks_resolver(self):
        found = looked(of({"how": "timeout", "stage": "answer"}, "dns-x", "dns-c", "dns-m", "dns-w", "dnst"))
        self.assertEqual((found["address"].verdict, found["address"].about), (rule.SEEN, ["net"]))
        self.assertEqual(found["dns-no-answer"].verdict, UNKNOWN)

    def test_a_port(self):
        found = self.only(of(made.NO_WAY_IN, "tls", "get", port=8443), "port")
        self.assertEqual((found["port"].about, found["port"].instead), (["8443"], ()))
        after = self.only(of(made.SILENT, "tls", "get", port=8443), "port")
        self.assertEqual(after["port"].instead, ("tls-other-names",))
        self.assertEqual(self.only(of(made.NO_WAY_IN, "http", "lines"), "port")["port"].about, ["80"])

    def test_a_server_whose_tries_a_cap_cut_short(self):
        """Two tries at each port are too few for a port, and enough for the server."""
        def network(arm, number):
            if arm.host != "c":
                return None
            return made.NO_WAY_IN if number < 2 or arm.kind == "udp" else made.SKIPPED
        found = self.only(network, "address")
        self.assertEqual((found["address"].about, found["udp-port"].verdict), (["c"], UNKNOWN))

        def fewer(arm, number):
            return network(arm, number) if arm.kind == "tls" or arm.host != "c" else made.SKIPPED
        self.assertEqual(looked(fewer)["address"].about, ["c"])

    def test_the_three_tries_at_once_never_make_a_dead_server(self):
        """At one server both ports are the tested name's here: only what follows its failures is the control's."""
        def network(arm, number):
            if arm.host != "c":
                return None
            if arm.after:
                return made.NO_WAY_IN if number < plan.EARLY else made.SKIPPED
            return made.SKIPPED if arm.name == "c" else made.SILENT
        self.assertEqual(looked(network)["address"].verdict, UNKNOWN)

    def test_a_server_that_was_not_tried(self):
        found = self.only(of(made.SKIPPED, "tls", "http", "lines", "get", host="page"))
        self.assertEqual((found["address"].verdict, found["port"].verdict), (UNKNOWN, UNKNOWN))

    def test_other_names_on_one_port(self):
        self.only(of(made.SILENT, "tls-x", "tls-n", port=443), "tls-other-names")

    def test_a_port_of_one_server(self):
        self.assertEqual(self.only(of(made.NO_WAY_IN, "tls", "get", host="b", port=443), "address")["address"].about, ["b:443"])

    def test_a_server_now_and_then(self):
        def network(arm, number):
            return made.NO_WAY_IN if arm.host == "c" and arm.kind == "tls" and arm.name == "c" and number % 2 else None
        found = self.only(network, "address")["address"].said()
        self.assertEqual((found["about"], found["not_every_time"]), (["c"], True))

    def test_nothing_comes_through(self):
        found = looked(lambda arm, number: {"how": "timeout", "stage": "connect", "ms": 3000.0})
        self.assertEqual({one.verdict for one in found.values()}, {UNKNOWN})

    def test_only_the_resolver_answers(self):
        found = self.only(of(made.NO_WAY_IN, "tls", "http", "lines", "get", "udp", "quic", "doh", "dns-who"),
                          "address", "encrypted-dns")
        self.assertEqual((found["address"].instead, found["udp"].verdict), (("port",), UNKNOWN))

    def test_unknown_protocol(self):
        self.only(of({"how": "timeout", "stage": "answer"}, "lines"), "unknown-protocol")

    def test_resolver_answers(self):
        page = [labmap.address("page", 4)]
        real = [labmap.address("a", 4)]
        self.only(of({"addresses": page}, "dns-x", type="A"), "dns-address")
        self.only(of({"rcode": 3, "addresses": []}, "dns-x"), "dns-no-such-name")
        self.only(of({"addresses": page, "late": {"rcode": 0, "addresses": real}}, "dns-x", type="A"), "dns-address")
        # The real answer first, and the forged one after it.
        self.only(of({"addresses": real, "late": {"rcode": 0, "addresses": page}}, "dns-x", type="A"), "dns-address")
        self.only(of({"rcode": 3, "addresses": [], "late": {"rcode": 0, "addresses": real}}, "dns-x", type="A"),
                  "dns-no-such-name")
        self.only(of({"addresses": real, "late": {"rcode": 3, "addresses": []}}, "dns-x", type="A"), "dns-no-such-name")
        # Two such answers are enough.
        self.only(lambda arm, number: {"addresses": page} if (arm.kind, arm.name, arm.type, arm.family) == ("dns", "x", "A", 6)
                  and number < 2 else None, "dns-address")
        # The same answer twice is a datagram that came twice.
        self.only(of({"addresses": real, "late": {"rcode": 0, "addresses": real}}, "dns-x", type="A"))
        self.only(of({"how": "timeout", "stage": "answer"}, "dns-x"), "dns-no-answer")
        self.only(of({"rcode": 0, "addresses": page}, "dns-w"), "dns-made-up")
        self.only(of({"addresses": [labmap.address("net", 4)]}, "dns-who"), "dns-intercepted")
        self.only(of(made.RESET | {"stage": "answer"}, "dnst-x"), "dns-tcp")
        self.only(of({"rcode": 3, "addresses": []}, "dnst-x"), "dns-tcp")

    def test_over_tcp_whatever_the_name(self):
        found = self.only(of(made.REFUSED, "dnst"), "dns-tcp")
        self.assertEqual(found["dns-tcp"].about, "every name")

    def test_one_wrong_answer_is_not_enough(self):
        def network(arm, number):
            wrong = (arm.kind, arm.name, arm.type, arm.family, number) == ("dns", "x", "A", 4, 0)
            return {"addresses": [labmap.address("page", 4)]} if wrong else None
        found = self.only(network)
        self.assertEqual(found["dns-address"].verdict, UNKNOWN)

    def test_without_the_encrypted_resolver(self):
        """Nothing to hold an answer against, but for two that differ."""
        away = of(made.SILENT, "doh")
        page, real = [labmap.address("page", 4)], [labmap.address("a", 4)]
        found = self.only(any_of(away, of({"addresses": page}, "dns-x", type="A")), "encrypted-dns")
        self.assertEqual(found["dns-address"].verdict, UNKNOWN)
        self.assertEqual(found["dns-no-such-name"].verdict, UNKNOWN)
        self.only(any_of(away, of({"addresses": page, "late": {"rcode": 0, "addresses": real}}, "dns-x", type="A")),
                  "encrypted-dns", "dns-address")

    def test_datagrams(self):
        self.assertEqual(self.only(of(made.SILENT, "udp", "quic", port=443), "udp-port")["udp-port"].about, 443)
        self.assertEqual(self.only(of(made.SILENT, "udp", port=5000), "udp-port")["udp-port"].about, 5000)
        self.only(of(made.SILENT, "udp", "quic"), "udp")
        self.assertEqual(self.only(of(made.SILENT, "quic"), "quic")["quic"].instead, ())
        self.only(of(made.SILENT, "quic-x"), "quic-name")
        self.assertEqual(self.only(of(made.SILENT, "udp", "quic", family=4), "udp")["udp"].families, (4,))

    def test_quic_where_no_datagram_was_asked(self):
        gone = of(made.NO_WAY_IN, "tls", "http", "lines", "get", "udp", "quic", host="c")
        found = self.only(any_of(gone, of(made.SILENT, "quic")), "address", "quic")
        self.assertEqual(found["quic"].instead, ("udp-port",))

    def after(self, kind, soon, later):
        """The tested name fails, and the control name after it in the first three tries and the last three."""
        def network(arm, number):
            if arm.kind != kind:
                return None
            if arm.after:
                return (soon if number < plan.EARLY else later) and made.NO_WAY_IN
            return made.SILENT if arm.name == "x" else None
        return network

    def test_residual(self):
        for kind, name in (("tls", "tls-name"), ("http", "http-host"), ("quic", "quic-name")):
            self.only(self.after(kind, True, False), name, "residual")
            self.assertEqual(self.only(self.after(kind, False, False), name)["residual"].verdict, rule.NOT_SEEN)

    def test_a_block_that_does_not_end(self):
        """It outlasts the last try after the failure. The name is told by where it was shown, not by what came after."""
        for kind, name in (("tls", "tls-name"), ("http", "http-host"), ("quic", "quic-name")):
            found = self.only(self.after(kind, True, True), name)
            self.assertEqual(found["residual"].verdict, UNKNOWN)
            self.assertEqual((found[name].test.failed, found[name].families), (24, (4, 6)))
        # The same two and a third are servers and ports.
        third = any_of(self.after("tls", True, True), of(made.NO_WAY_IN, "tls", "get", host="b", port=443))
        self.assertEqual(looked(third)["address"].verdict, rule.SEEN)

    def test_a_server_answered_for_by_another(self):
        self.assertEqual(self.only(of({"said": "answered by 203.0.113.80"}, "tls", host="c"), "address")["address"].about,
                         ["c:8443"])

    def test_residual_cut_off_by_a_cap(self):
        def network(arm, number):
            if arm.kind == "tls" and arm.after:
                return made.NO_WAY_IN if number < plan.EARLY else {"why": "time"}
            return made.SILENT if arm.kind == "tls" and arm.name == "x" else None
        found = self.only(network, "tls-name")
        self.assertEqual(found["residual"].verdict, UNKNOWN)

    def stop(self, *kinds, size=16_000, **wanted):
        return of({"how": "timeout", "ms": 8100.0, "curve": made.curve(100, size, 90)}, *kinds, **wanted)

    def slow(self, rate, *kinds, **wanted):
        return of({"curve": made.curve(rate, plan.BYTES + 1700)}, *kinds, **wanted)

    def test_transfers_that_stop(self):
        self.only(self.stop("get-x"), "cut-name")
        self.assertEqual(self.only(self.stop("get", host="c"), "cut-path")["cut-path"].about, "c")
        self.assertEqual(self.only(self.stop("get", host="a"), "cut-path")["cut-path"].about, "a")
        found = self.only(self.stop("get"), "cut-everywhere")
        self.assertIn("16000", found["cut-everywhere"].about)
        # Where even the first large packet is lost, and where they stop anywhere, nothing is named.
        self.only(self.stop("get", size=1100))
        chance = random.Random(3)
        self.only(lambda arm, number: self.stop("get", size=chance.randrange(6000, 90_000))(arm, number))

    def test_transfers_that_are_slow(self):
        self.only(self.slow(17.5, "get-x"), "slow-name")
        self.assertEqual(self.only(self.slow(17.5, "get", host="c"), "slow-path")["slow-path"].about, "c")
        self.assertEqual(self.only(self.slow(17.5, "get", host="b"), "slow-path")["slow-path"].about, "b")
        self.assertEqual(self.only(self.slow(17.5, "get", port=443), "slow-path")["slow-path"].about, "443")
        # All alike: no word of it. And one that is slower but fast enough.
        found = self.only(self.slow(17.5, "get"))
        self.assertEqual(found["slow-name"].verdict, rule.NOT_SEEN)
        self.only(self.slow(1500, "get-x"))
        # Slower by less than the area that counts, and by just more.
        self.only(any_of(self.slow(100, "get-x"), self.slow(119, "get-c")))
        self.only(any_of(self.slow(100, "get-x"), self.slow(122, "get-c")), "slow-name")

    def test_one_that_still_moves_has_not_stopped(self):
        trickle = {"how": "timeout", "ms": 20_000.0, "curve": made.curve(1, 21_000, 19_400)}
        self.only(of(trickle, "get-x"), "slow-name")

    def test_some_stop_and_some_trickle(self):
        """What a hard throttle does on a link that loses packets: half of each is one thing, slower."""
        def network(arm, number):
            return (self.stop("get-x") if number % 2 else self.slow(1, "get-x"))(arm, number)
        self.only(network, "slow-name")

    def test_a_try_that_was_not_run_counts_nowhere(self):
        found = looked(of(made.SKIPPED, "tls-x"))
        self.assertEqual((found["tls-name"].verdict, found["tls-name"].test), (UNKNOWN, None))

    def test_parts_that_are_missing(self):
        found = looked(parts=("dns", "dns-tcp"))
        self.assertEqual(found["dns-address"].verdict, rule.NOT_SEEN)
        self.assertEqual({found[kind].verdict for kind in ("tls-name", "address", "port", "udp", "residual", "cut-name",
                                                           "slow-path", "quic")}, {UNKNOWN})

    def test_one_family_alone(self):
        found = looked(families=(4,))
        self.assertNotIn(rule.SEEN, {one.verdict for one in found.values()})
        # Twelve tries let one block in four pass by once in 39 runs: too often.
        self.assertEqual(found["tls-name"].verdict, UNKNOWN)
        self.assertEqual(looked(of(made.SILENT, "tls-x"), families=(4,))["tls-name"].verdict, rule.SEEN)

    # --- The edges of each threshold ---
    @staticmethod
    def tried(four, six=(0, 0), change=None):
        """A side with so many failures of so many tries over each family."""
        label = {4: "tls-x@a:443/4", 6: "tls-x@a:443/6"}
        return rule.Side([lines.Try(made.went(label[family], 0, 0, change or made.SILENT if number < failed else {}),
                                    plan.Arm(label[family]), 0)
                          for family, (failed, tries) in ((4, four), (6, six)) for number in range(tries)])

    def test_a_difference(self):
        """By the numbers: one family alone has the whole threshold, of two each a quarter and both together a half."""
        def silent(four, six, others_four, others_six, part=1.0):
            return rule.differ(self.tried(four, six), self.tried(others_four, others_six), part)
        # 1/252 is 0.0040, 1/126 is 0.0079: against 0.005.
        self.assertEqual(silent((5, 5), (0, 0), (0, 5), (0, 0)), [4])
        self.assertEqual(silent((5, 5), (0, 0), (0, 4), (0, 0)), [])
        # One of two families: 1/924 is 0.00108, 1/792 0.00126, against 0.00125.
        self.assertEqual(silent((6, 6), (0, 9), (0, 6), (0, 9)), [4])
        self.assertEqual(silent((5, 5), (0, 30), (0, 7), (0, 30)), [])
        # Both together: 3 of 6 and 3 of 6 against none of 24 is 0.0005.
        self.assertEqual(silent((3, 6), (3, 6), (0, 12), (0, 12)), [4, 6])
        # 2 of 6 and 2 of 6 against none of 32 is 0.0036, more than the half of the threshold.
        self.assertEqual(silent((2, 6), (2, 6), (0, 16), (0, 16)), [])
        # A part of the threshold: 1/252 against 0.005 * 0.5.
        self.assertEqual(silent((5, 5), (0, 0), (0, 5), (0, 0), 0.5), [])
        self.assertEqual(silent((6, 6), (0, 0), (0, 6), (0, 0), 0.25), [4])
        # Nothing on one side is no difference.
        self.assertEqual(silent((5, 5), (0, 0), (0, 0), (0, 0)), [])
        self.assertEqual(silent((0, 0), (0, 0), (0, 5), (0, 0)), [])

    def test_a_difference_that_loss_does_not_make(self):
        def reset(four, others):
            return rule.differ(self.tried(four, change=made.RESET), self.tried(others))
        # 2 of 6 against none of 24 is 0.034; against none of 12, 0.098; one alone is never enough.
        self.assertEqual((reset((2, 6), (0, 24)), reset((2, 6), (0, 12)), reset((1, 1), (0, 200))), ([4], [], []))
        self.assertEqual(rule.differ(self.tried((2, 6)), self.tried((0, 24))), [])

    def test_so_few_failures_are_none(self):
        clear = rule.clear
        self.assertEqual([clear(self.tried((0, tries)), 0.5) for tries in (5, 6)], [False, True])
        self.assertEqual([clear(self.tried((failed, 12), (0, 12)), 0.263) for failed in (1, 2)], [True, False])
        self.assertFalse(clear(self.tried((0, 0)), 0.5))
        self.assertFalse(clear(self.tried((1, 1), (0, 200)), 0.5), "nothing over one of the families")
        self.assertFalse(clear(self.tried((1, 100), change=made.RESET), 0.5))

    def test_the_parts_of_the_threshold(self):
        """A question that looks at more things asks more of each: the shares add up to no more than what they divide."""
        self.assertLessEqual(4 * rule.PART_SERVER, 1)
        self.assertLessEqual(max(rule.PART_CELL, rule.PART_SERVER, rule.PART_RESIDUAL, rule.PART_PATH), 0.5)
        self.assertLessEqual(exact.fisher(6, 6, 0, 6), rule.ALPHA_SILENT * rule.PART_PATH)

    def test_a_server_that_fails_now_and_then_by_chance(self):
        """Three of server c's 24 tries, and nothing else: less than its part of the threshold."""
        found = looked(lambda arm, number: made.NO_WAY_IN if arm.host == "c" and arm.kind == "tls" and arm.name == "c" and
                       arm.family == 4 and number < 3 else None)
        self.assertEqual(found["address"].verdict, UNKNOWN)

    def test_a_transfer_that_never_began(self):
        found = looked(of({"how": "timeout", "stage": "answer", "ms": 8000.0, "curve": []}, "get-x"))
        self.assertEqual((found["cut-name"].verdict, found["slow-name"].verdict), (UNKNOWN, UNKNOWN))
        found = looked(of({"curve": [[0, 100]]}, "get-x"))
        self.assertEqual(found["slow-name"].verdict, UNKNOWN)

    def test_an_error_of_another_kind(self):
        """It fails, but not in a way that loss could not make."""
        def times(count, how):
            return looked(lambda arm, number: {"how": how, "stage": "handshake"} if (arm.kind, arm.name, arm.family) ==
                          ("tls", "x", 4) and arm.host == "a" and number < count else None)["tls-name"].said()
        found = times(6, "unreachable")
        self.assertEqual((found["verdict"], found["test"]["ends"]), (rule.SEEN, {"unreachable (handshake)": 6}))
        self.assertEqual(times(1, "unreachable")["verdict"], rule.NOT_SEEN)
        self.assertEqual(times(1, "received corrupt message")["test"]["ends"], {"an error (handshake)": 1})
        self.assertEqual(times(1, "closed")["verdict"], UNKNOWN)

    def test_the_network_that_gives_a_garbled_answer(self):
        found = looked(of({"how": "garbled", "garbled": 1, "stage": "answer"}, "dns-x"))
        self.assertEqual(found["dns-no-answer"].said()["test"]["ends"], {"another's answer (answer)": 24})
    def test_when_a_server_is_dead(self):
        """Four tries at least: the three at once after a failure and one late one, all failed."""
        def late(count):
            def network(arm, number):
                if (arm.kind, arm.host) not in (("tls", "a"), ("get", "a")) or arm.port != 443:
                    return None
                return made.SKIPPED if arm.after and number >= plan.EARLY + count else made.SILENT
            return looked(network)
        self.assertEqual(late(1)["address"].about, ["a:443"])
        found = late(0)
        self.assertEqual((found["address"].verdict, found["tls-name"].verdict), (UNKNOWN, rule.SEEN))

    def test_a_port_takes_two_servers(self):
        found = self.only(any_of(of(made.SKIPPED, "tls", "get", host="a", port=8443), of(made.SKIPPED, "tls", "get", host="c",
                                                                                         port=8443),
                                 of(made.NO_WAY_IN, "tls", "get", host="b", port=8443)), "address")
        self.assertEqual(found["address"].about, ["b:8443"])
        own = found["address"].said()
        self.assertEqual((own["test"]["tries"], own["test"]["failed"], own["control"]["failed"]), (12, 12, 0))

    def test_answers_for_names_that_do_not_exist(self):
        def times(count):
            return looked(lambda arm, number: {"rcode": 0, "addresses": [labmap.address("page", 4)]} if
                          (arm.kind, arm.name, arm.family) == ("dns", "w", 6) and number < count else None)["dns-made-up"]
        self.assertEqual((times(1).verdict, times(2).verdict, times(2).families), (UNKNOWN, rule.SEEN, (6,)))
        # An answer of no use is not one that was made up.
        self.assertNotIn("dns-made-up", seen(of({"rcode": 0, "addresses": []}, "dns-m")))

    def test_answers_in_anothers_place(self):
        def times(count):
            return looked(lambda arm, number: {"addresses": [labmap.address("net", 4)]} if
                          (arm.kind, arm.name, arm.family) == ("dns", "who", 4) and number < count else None)["dns-intercepted"]
        self.assertEqual((times(1).verdict, times(2).verdict, times(2).families), (UNKNOWN, rule.SEEN, (4,)))

    def test_answers_without_an_address(self):
        for code in (0, 2, 5):
            found = self.only(of({"rcode": code, "addresses": []}, "dns-x"), "dns-no-answer")
            self.assertEqual((found["dns-address"].verdict, found["dns-no-such-name"].verdict), (rule.NOT_SEEN, rule.NOT_SEEN))

    def test_a_page_for_every_host_twice(self):
        def times(count):
            return looked(lambda arm, number: made.PAGE if (arm.kind, arm.name, arm.host, arm.family) == ("http", "c", "b", 4)
                          and number < count else None)["http-any-host"]
        self.assertEqual((times(1).verdict, times(2).verdict, times(2).families), (UNKNOWN, rule.SEEN, (4,)))

    def test_when_a_block_outlasts_its_time(self):
        """At least half of the late tries must come through."""
        def later(right):
            def network(arm, number):
                if arm.kind != "tls" or arm.port != 443 or arm.host != "a":
                    return None
                if arm.after:
                    return None if number >= plan.EARLY + 3 - right else made.NO_WAY_IN
                return made.SILENT
            return looked(network)["residual"].verdict
        self.assertEqual([later(right) for right in (3, 2, 1)], [rule.SEEN, rule.SEEN, UNKNOWN])

    def test_sides_of_a_datagrams_finding(self):
        for port, tries in ((443, 16), (5000, 48)):
            found = looked(of(made.SILENT, "udp", port=port))["udp-port"].said()
            self.assertEqual((found["test"]["tries"], found["test"]["failed"], found["control"]["tries"],
                              found["control"]["failed"]), (tries, tries, 64 - tries, 0))

    def test_datagrams_that_are_lost(self):
        """Some are lost, none of the resolver's: no port is refused, and enough came back to say so."""
        found = looked(lambda arm, number: made.SILENT if arm.kind == "udp" and number % 3 == 0 else None)
        self.assertEqual((found["udp"].verdict, found["udp-port"].verdict), (rule.NOT_SEEN, UNKNOWN))
        found = looked(lambda arm, number: made.SILENT if arm.kind == "udp" and arm.port == 5000 else None, parts=plan.PARTS[:5])
        self.assertEqual((found["udp"].verdict, found["udp-port"].verdict), (rule.NOT_SEEN, rule.SEEN))

    def test_when_a_transfer_has_stopped(self):
        def still(milliseconds):
            curve = made.curve(100, 16_000, 90)
            return seen(of({"how": "timeout", "ms": 90 + milliseconds, "curve": curve}, "get-x"))
        self.assertEqual((still(0.9 * plan.TRANSFER_SILENCE), still(0.9 * plan.TRANSFER_SILENCE - 100)), ({"cut-name"}, {"slow-name"}))
        self.assertEqual(seen(of({"how": "reset", "ms": 100.0, "curve": made.curve(100, 16_000, 90)}, "get-x")), {"cut-name"})

    def test_when_transfers_stop_at_one_size(self):
        def sizes(low, high):
            return looked(lambda arm, number: self.stop("get", size=high if number == 2 else low)(arm, number))["cut-everywhere"]
        self.assertEqual(sizes(9000, 10_000).verdict, rule.SEEN)
        self.assertEqual(sizes(8900, 10_000).verdict, UNKNOWN)
        self.assertEqual((sizes(6000, 6000).verdict, sizes(5999, 5999).verdict), (rule.SEEN, UNKNOWN))

    def test_the_clearest_way_is_named(self):
        """Server c stops every transfer: port 443 stops half of its own, which is less clear."""
        found = looked(self.stop("get", host="c"))["cut-path"].said()
        self.assertEqual((found["about"], found["test"]["tries"], found["control"]["tries"]), ("c", 6, 6))

    def test_how_fast_is_fast_enough(self):
        self.assertEqual(seen(any_of(self.slow(990, "get-x"), self.slow(5000, "get-c"))), {"slow-name"})
        found = looked(any_of(self.slow(1010, "get-x"), self.slow(5000, "get-c")))
        self.assertEqual(found["slow-name"].verdict, rule.NOT_SEEN)

    def test_rates_that_say_nothing(self):
        """Slower in the middle, with one try among the fast ones: neither seen nor not seen."""
        rates = {("a", 0): 2000}
        found = looked(lambda arm, number: {"curve": made.curve(rates.get((arm.host, number), 50) if arm.name == "x" else 900,
                                                                plan.BYTES)} if arm.kind == "get" else None)
        self.assertEqual((found["slow-name"].verdict, found["slow-path"].verdict), (UNKNOWN, UNKNOWN))

    def test_sometimes(self):
        """Two tries that pass make it "not every time", one does not."""
        def passes(count):
            return looked(lambda arm, number: made.SILENT if (arm.kind, arm.name) == ("tls", "x") and
                          not (arm.host == "a" and arm.family == 4 and number < count) else None)["tls-name"].sometimes()
        self.assertEqual((passes(1), passes(2)), (False, True))

    def rates(self, test, control, tested):
        """Transfers at these rates, by turns, for the arms that are `tested` and for the others."""
        left = {True: list(test), False: list(control)}
        return looked(lambda arm, number: {"curve": made.curve(left[tested(arm)].pop(0), plan.BYTES)}
                      if arm.kind == "get" and left[tested(arm)] else None)

    def test_how_sharp_an_order_must_be(self):
        """One of 36 pairs the wrong way round is 2 in 924: enough for a name, not for one of five ways."""
        slow, fast = [10, 11, 12, 13, 14, 31], [30, 40, 41, 42, 43, 44]
        near = self.rates(slow, fast + [45] * 6, lambda arm: arm.name == "x")
        self.assertEqual((near["slow-name"].verdict, near["slow-path"].verdict), (rule.SEEN, UNKNOWN))
        # Three pairs the wrong way round are 7 in 924.
        near = self.rates([10, 11, 12, 13, 14, 41.5], fast + [45] * 6, lambda arm: arm.name == "x")
        self.assertEqual(near["slow-name"].verdict, UNKNOWN)
        # The tested name's come first in the plan, then the control's, which server c's are held against.
        far = [self.rates(slow, rest, lambda arm: arm.host == "c")["slow-path"].verdict
               for rest in ([2000] * 6 + fast, [2000] * 6 + fast[1:] + [32])]
        self.assertEqual(far, [UNKNOWN, rule.SEEN])

    def test_a_port_that_is_slow(self):
        for port in (443, 8443):
            self.assertEqual(self.only(self.slow(17.5, "get", port=port), "slow-path")["slow-path"].about, str(port))
            self.assertEqual(self.only(self.stop("get", port=port), "cut-path")["cut-path"].about, str(port))

    def test_transfers_of_one_server_that_were_not_run(self):
        """Every server's transfers must have come through for "not seen" of a path; the tested name's are apart."""
        found = looked(of(made.SKIPPED, "get", host="b"))
        self.assertEqual((found["cut-path"].verdict, found["slow-path"].verdict), (UNKNOWN, UNKNOWN))
        found = looked(of(made.SKIPPED, "get", host="c"))
        self.assertEqual((found["cut-path"].verdict, found["cut-name"].verdict, found["slow-name"].verdict),
                         (UNKNOWN, rule.NOT_SEEN, rule.NOT_SEEN))

    def test_the_encrypted_resolver_over_one_family(self):
        """Silent over IPv6 alone, its port 53 as well: that server, over that family."""
        found = self.only(of(made.NO_WAY_IN, "doh", "dns-who", family=6), "encrypted-dns", "address")
        self.assertEqual((found["address"].about, found["address"].families), (["out"], (6,)))
        # Its port 53 answers: not the server.
        self.only(of(made.NO_WAY_IN, "doh"), "encrypted-dns")

    def test_four_tries_are_enough_for_the_other_resolver(self):
        def network(arm, number):
            if arm.kind in ("doh", "dns") and arm.host == "out" and arm.family == 4:
                return made.NO_WAY_IN if arm.kind == "doh" or number < 4 else made.SKIPPED
            return None
        self.assertEqual(looked(network)["address"].about, ["out"])

    def test_requests_that_were_lost(self):
        """Some are lost, none is answered by another: enough came through to say that no page stands in every server's place."""
        def some(count):
            return looked(lambda arm, number: {"how": "timeout", "stage": "answer"} if arm.kind == "http" and arm.name == "c" and
                          number < count else None)["http-any-host"].verdict
        self.assertEqual((some(4), some(5), some(6)), (rule.NOT_SEEN, UNKNOWN, UNKNOWN))

    def test_datagrams_of_one_port_that_were_not_sent(self):
        found = looked(of(made.SKIPPED, "udp", port=443))
        self.assertEqual((found["udp"].verdict, found["udp-port"].verdict), (rule.NOT_SEEN, UNKNOWN))
        # Server c's datagrams alone are silent, on both ports: no word of a port.
        found = looked(of(made.SILENT, "udp", host="c"))
        self.assertEqual((found["udp-port"].verdict, found["udp"].verdict), (UNKNOWN, rule.NOT_SEEN))

    def test_quic_where_the_control_was_not_tried(self):
        found = looked(of(made.SKIPPED, "quic", host="c"))
        self.assertEqual((found["quic"].verdict, found["quic-name"].verdict), (rule.NOT_SEEN, rule.NOT_SEEN))
        found = looked(of(made.SKIPPED, "quic-x"))
        self.assertEqual((found["quic"].verdict, found["quic-name"].verdict), (rule.NOT_SEEN, UNKNOWN))

    def test_one_made_up_name_that_was_not_asked(self):
        self.assertEqual(looked(of(made.SKIPPED, "dns-m"))["dns-made-up"].verdict, UNKNOWN)
        self.assertEqual(looked(of(made.SKIPPED, "dns-w"))["dns-made-up"].verdict, UNKNOWN)

    def test_a_page_for_half_of_the_requests(self):
        """At one server, some requests for the control's Host are answered by another and the rest are lost."""
        def network(arm, number):
            if arm.kind in ("http", "lines") and arm.host == "b":
                return made.PAGE if number % 3 and arm.kind == "http" else {"how": "timeout", "stage": "answer"}
            return None
        found = looked(network)
        self.assertEqual((found["http-any-host"].verdict, found["address"].verdict), (rule.SEEN, UNKNOWN))

    def test_loss_alone(self):
        """Tries that fail by chance, at any rate, whatever the test: not more false findings than the threshold allows."""
        for rate in (0.05, 0.3, 0.6):
            wrong = 0
            for number in range(60):
                chance = random.Random(1000 * number + int(100 * rate))
                wrong += bool(seen(lambda arm, _: ({"how": "timeout", "stage": "answer"} if arm.kind != "get" else None)
                                   if chance.random() < rate else None, seed=number))
            self.assertLessEqual(wrong, 3, rate)

    def test_words(self):
        """A finding is what was tried and seen: no cause, nobody behind it, no score."""
        text = json.dumps([one.said() for one in looked(of(made.RESET, "tls-x")).values()]) + json.dumps(rule.KINDS)
        for word in ("censor", "tamper", "government", "score", "confidence", "congest", "attack"):
            self.assertNotIn(word, text.lower())
        self.assertLessEqual({word for word, _, _ in rule.NOT_TOLD_APART},
                             set(rule.KINDS) | {"slow everywhere", "nothing passes"})


class Score(unittest.TestCase):
    def score(self, truths, networks, words=None):
        with tempfile.TemporaryDirectory() as folder:
            for name, network in networks.items():
                os.makedirs(os.path.join(folder, name))
                with open(os.path.join(folder, name, "client.jsonl"), "w", encoding="utf-8") as file:
                    file.write(network if isinstance(network, str) else made.run(network))
            tallies, left_out = score.score(truths, folder, words or {})
        out = io.StringIO()
        score.show(tallies, left_out, out)
        return tallies, left_out, out.getvalue()

    def test_right_wrong_and_no_word(self):
        name = of(made.SILENT, "tls-x")
        truths = [{"name": "right", "family": "one", "acts": ["tls-name"]},
                  {"name": "open", "family": "one", "acts": ["tls-ech"]},
                  {"name": "none", "family": "one", "acts": ["tls-name"]},
                  {"name": "false", "family": "two", "acts": []},
                  {"name": "good", "family": "two", "acts": []},
                  {"name": "beside", "family": "two", "acts": [], "may": ["tls-name"]}]
        tallies, left_out, said = self.score(truths, {
            "right": name, "open": lambda arm, number: None, "none": of(made.SKIPPED, "tls-x"), "false": name,
            "good": lambda arm, number: None, "beside": name})
        self.assertEqual(left_out, [])
        self.assertEqual(dict(tallies["one"].acts["tls-name"]), {score.RIGHT: 1, score.NO_WORD: 1})
        self.assertEqual(dict(tallies["one"].acts["tls-ech"]), {score.OPEN: 1})
        self.assertEqual(tallies["one"].false, [])
        self.assertEqual((tallies["two"].false, tallies["two"].none), ([("false", False, ["tls-name"])], 3))
        self.assertIn("a false finding in networks without blocking: 1 of 3 (33 %; 1 to 91 %)", said)
        self.assertIn("a false finding in networks with blocking: 0 of 3 (0 %; 0 to 71 %)", said)
        self.assertIn("networks with a false open: 1 of 3 (33 %; 1 to 91 %)", said)
        self.assertIn("two: 3 networks, 3 without blocking", said)
        self.assertEqual(dict(tallies["one"].whole), {"with a false open": 1, "with all of it named": 1,
                                                      "with all of it named and nothing else": 1})

    def test_another_kind(self):
        """Named as something else: neither right, nor a false open."""
        truths = [{"name": "it", "family": "one", "acts": ["tls-name"]}]
        tallies, _, _ = self.score(truths, {"it": of(made.SILENT, "tls-x", "tls-n")})
        self.assertEqual(dict(tallies["one"].matrix["tls-name"]), {"tls-other-names": 1})
        self.assertEqual(dict(tallies["one"].acts["tls-name"]), {score.OTHER: 1})
        self.assertEqual(tallies["one"].false, [("it", True, ["tls-other-names"])])
        # What acts is named, and more beside it.
        tallies, _, _ = self.score(truths, {"it": any_of(of(made.SILENT, "tls-x"), of(made.PAGE, "http-x"))})
        self.assertEqual(dict(tallies["one"].whole), {"with a false open": 0, "with all of it named": 1,
                                                      "with all of it named and nothing else": 0})

    def test_what_cannot_be_told_apart(self):
        truths = [{"name": "it", "family": "one", "acts": [], "either": [["tls-name", "tls-other-names"]]}]
        for kinds in (("tls-x",), ("tls-x", "tls-n")):
            tallies, _, _ = self.score(truths, {"it": of(made.SILENT, *kinds)})
            self.assertEqual(list(tallies["one"].acts.values()), [{score.RIGHT: 1}])
            self.assertEqual(tallies["one"].false, [])

    def test_the_rules_own_not_told_apart(self):
        """QUIC refused where no other datagram was answered: the rule says that it may be the port."""
        gone = of(made.NO_WAY_IN, "tls", "http", "lines", "get", "udp", "quic", host="c")
        truths = [{"name": "it", "family": "one", "acts": ["address", "udp-port"]}]
        tallies, _, _ = self.score(truths, {"it": any_of(gone, of(made.SILENT, "quic"))})
        self.assertEqual({word: dict(counts) for word, counts in tallies["one"].acts.items()},
                         {"address": {score.RIGHT: 1}, "udp-port": {score.RIGHT: 1}})
        self.assertEqual(tallies["one"].false, [])

    def test_a_network_run_twice_counts_once_with_its_worst(self):
        truths = [{"name": "it", "run": f"it-{number}", "family": "one", "acts": ["tls-name"]} for number in (1, 2)]
        tallies, _, _ = self.score(truths, {"it-1": of(made.SILENT, "tls-x"), "it-2": lambda arm, number: None})
        self.assertEqual((tallies["one"].networks, dict(tallies["one"].acts["tls-name"])), (1, {score.OPEN: 1}))

    def test_another_authors_words(self):
        truths = [{"name": "it", "family": "one", "acts": ["sni reset"]}]
        tallies, _, _ = self.score(truths, {"it": of(made.SILENT, "tls-x")}, {"sni reset": ["tls-name"]})
        self.assertEqual(dict(tallies["one"].acts["tls-name"]), {score.RIGHT: 1})
        with self.assertRaises(ValueError):
            self.score(truths, {"it": of(made.SILENT, "tls-x")})
        with self.assertRaises(ValueError):
            self.score([{**truths[0], "acts": [], "kind": "x"}], {"it": of(made.SILENT, "tls-x")})

    def test_what_is_no_run_is_in_no_share(self):
        truths = [{"name": name, "family": "one", "acts": ["tls-name"]} for name in ("void", "broken")]
        tallies, left_out, said = self.score(truths, {"broken": "{}\n"})
        self.assertEqual((dict(tallies), len(left_out)), ({}, 2))
        self.assertIn("In no share: 2 runs", said)

    def test_how_often_it_could_not_tell(self):
        """Nothing was sent, and everything was seen to pass: all of the questions of one of two networks."""
        head = json.loads(made.run().splitlines()[0])
        head["run"]["forbidden"] = "another VPN"
        truths = [{"name": name, "family": "one", "acts": []} for name in ("sent", "not")]
        tallies, _, said = self.score(truths, {"sent": lambda arm, number: None, "not": json.dumps(head)})
        self.assertEqual(sorted(tallies["one"].unknown), [0, 1])
        self.assertIn('"could not tell": 50 % of the 25 questions', said)

    def test_the_command(self):
        with tempfile.TemporaryDirectory() as folder:
            os.makedirs(os.path.join(folder, "it"))
            for name, text in (("it/client.jsonl", made.run(of(made.SILENT, "tls-x"))), ("words", '{"sni": ["tls-name"]}'),
                               ("truth", json.dumps({"name": "it", "family": "one", "acts": ["sni"]}))):
                with open(os.path.join(folder, name), "w", encoding="utf-8") as file:
                    file.write(text)
            out, sys.argv = io.StringIO(), ["score.py", "--words", f"{folder}/words", f"{folder}/truth", folder]
            with contextlib.redirect_stdout(out):
                score.main()
            self.assertIn("tls-name: right 1 of 1", out.getvalue())
            out, sys.argv = io.StringIO(), ["rule.py", f"{folder}/it/client.jsonl"]
            with contextlib.redirect_stdout(out):
                rule.main()
            *found, last = map(json.loads, out.getvalue().splitlines())
            self.assertEqual([one["kind"] for one in found], list(rule.KINDS))
            self.assertEqual(set(last), {"not_told_apart", "not_looked_at"})
            for words in ([], [f"{folder}/truth"]):
                sys.argv = ["rule.py", *words]
                self.assertRaises(SystemExit, rule.main)

    def test_shares(self):
        self.assertEqual(score.share(0, 0), "none")
        self.assertEqual(score.share(200, 200), "200 of 200 (100 %; 98 to 100 %)")
        self.assertEqual(score.share(100, 200), "100 of 200 (50 %; 43 to 57 %)")
        self.assertTrue(math.isclose(exact.interval(0, 40)[1], 0.0881, abs_tol=1e-3))


class Development(unittest.TestCase):
    def test_every_mode_is_there(self):
        files = {name[:-5] for name in os.listdir(os.path.join(HERE, "..", "modes"))}
        self.assertEqual(files, set(development.MODES))
        for _, acts, may in development.MODES.values():
            self.assertLessEqual({*acts, *may}, set(rule.KINDS))

    def test_names_and_seeds(self):
        found = list(development.networks())
        self.assertEqual(len({name for name, *_ in found}), len(found))
        with tempfile.TemporaryDirectory() as folder:
            sys.argv = ["development.py", folder]
            development.main()
            with open(os.path.join(folder, "list.jsonl"), encoding="utf-8") as file:
                networks = {line["name"]: line for line in map(json.loads, file)}
            seeds = []
            for name, network in networks.items():
                with open(os.path.join(os.path.realpath(folder), network["policy"]), encoding="utf-8") as file:
                    policy = json.load(file)
                if name.startswith("chance"):
                    seeds.append(policy["seed"])
            self.assertEqual((len(seeds), len(set(seeds))), (10, 10), "each its own draw")


if __name__ == "__main__":
    unittest.main()
