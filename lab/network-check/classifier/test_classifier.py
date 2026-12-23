#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Tests the plan, the reader, the rule and its analysis, on lines that made.py writes: no lab, no network.

    python3 -I test_classifier.py [CLASS[.TEST] ...]"""

import contextlib
import hashlib
import io
import json
import math
import os
import random
import shutil
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
LAB = os.path.dirname(HERE)
sys.dont_write_bytecode = True
sys.path[:0] = [HERE, os.path.dirname(HERE)]
import development  # noqa: E402
import exact  # noqa: E402
import heldout  # noqa: E402
import labmap  # noqa: E402
import lines  # noqa: E402
import made  # noqa: E402
import plan  # noqa: E402
import predict  # noqa: E402
import rule  # noqa: E402
import score  # noqa: E402
import truth  # noqa: E402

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
        """Within a part, but for what follows a failure; and "shape", in which each control stands where its test does, keeps
        off the ports a tested name has used, for as long as a residual block could last."""
        used = {}
        for part, labels in plan.ARMS.items():
            here = {}
            for label in labels:
                arm = plan.Arm(label)
                if arm.kind in ("tls", "http", "quic", "get"):
                    way = "udp" if arm.kind == "quic" else "tcp"
                    name = "c" if arm.name == "e" else arm.name
                    self.assertEqual(here.setdefault((arm.host, arm.port, arm.family, way), name), name, label)
            for key, name in here.items():
                used.setdefault(name, set()).add(key)
            if part in ("name", "shape"):
                self.assertFalse(used.get("x", set()) & used.get("c", set()))

    def test_a_name_a_server_and_a_port_are_crossed(self):
        for part, test in (("name", "tls"), ("transfer", "get")):
            arms = [plan.Arm(label) for label in plan.ARMS[part]]
            near = [(arm.name, arm.host, arm.port) for arm in arms if arm.kind == test and arm.host in "ab" and arm.family == 4]
            self.assertEqual(sorted(near), [("c", "a", 8443), ("c", "b", 443), ("x", "a", 443), ("x", "b", 8443)])

    def test_a_control_stands_in_its_tests_part_and_tier(self):
        """The client runs the tiers one after the other, so no other is tried in one order with the test."""
        for part, test, control in (("name", "tls-x", "tls-c"), ("name", "tls-n", "tls-c"), ("name", "http-x", "http-c"),
                                    ("name", "quic-x", "quic-c"), ("shape", "tls-e", "tls-c"), ("shape", "lines", "http-c"),
                                    ("dns-tcp", "doh-x", "dnst-c"), ("dns-tcp", "dnst-x", "dnst-c"), ("dns", "dns-x", "dns-c"),
                                    ("udp", "udp", "dns-c"), ("transfer", "get-x", "get-c"), ("after", "tls-x", "tls-c"),
                                    ("after", "http-x", "http-c"), ("after", "quic-x", "quic-c")):
            tiers = {word: {plan.line(label, part)["tier"] for label in plan.ARMS[part] if label.split("@")[0] == word}
                     for word in (test, control)}
            self.assertEqual((len(tiers[test]), tiers[test]), (1, tiers[control]), (part, test))
        # In "shape", on the same servers and ports.
        for test, control in (("tls-e", "tls-c"), ("lines", "http-c")):
            where = [{label.split("@")[1] for label in plan.ARMS["shape"] if label.split("@")[0] == word}
                     for word in (test, control)]
            self.assertEqual(where[0], where[1])
        # Nothing holds a server back while tests are held against controls.
        self.assertEqual({part for part, labels in plan.ARMS.items() for label in labels if plan.followed(label, part)}, {"after"})

    def test_the_numbers_do_what_they_are_for(self):
        # Over each family by itself: a name at two servers, a question for two kinds of address; and fewer are too few.
        self.assertLessEqual(exact.at_most(0, 2 * plan.NAME_ROUNDS, plan.LEAST_SHARE_OF_NAMES), rule.BETA)
        self.assertLessEqual(exact.at_most(0, 2 * plan.DNS_ROUNDS, plan.LEAST_SHARE_OF_NAMES), rule.BETA)
        self.assertGreater(exact.at_most(0, 2 * 6, plan.LEAST_SHARE_OF_NAMES), rule.BETA)
        self.assertLessEqual(exact.at_most(0, 2 * plan.TRANSFER_ROUNDS, plan.LEAST_SHARE_OF_NAMES), rule.BETA)
        self.assertGreater(exact.at_most(0, 2 * (plan.TRANSFER_ROUNDS - 1), plan.LEAST_SHARE_OF_NAMES), rule.BETA)
        self.assertLessEqual(exact.at_most(0, 2 * plan.TCP_ROUNDS, plan.LEAST_SHARE), rule.BETA)
        self.assertLessEqual(exact.at_most(0, 2 * plan.SHAPE_ROUNDS, plan.LEAST_SHARE), rule.BETA)
        self.assertLessEqual(exact.at_most(2, plan.UDP_ROUNDS, plan.LEAST_SHARE), rule.BETA)
        self.assertLessEqual(exact.slower([1] * 2 * plan.TRANSFER_ROUNDS, [2] * 2 * plan.TRANSFER_ROUNDS), rule.ALPHA_SILENT)
        # The late tries after a failure begin when a block of 180 s, begun again by the last early one, is over.
        self.assertGreater(plan.AFTER[plan.EARLY], plan.AFTER[plan.EARLY - 1] + plan.SILENCE + 180_000)
        # At 140 kbit/s the tier's time holds three whole rounds.
        self.assertLess(len(plan.ARMS["transfer"]) * 3 * plan.BYTES / (140_000 / 8), plan.CAPS["transfer"][4][1])
        # A transfer at 650 bytes a second is not taken for one that stopped.
        self.assertGreater(plan.LONGEST_TRANSFER, 2 * plan.TRANSFER_SILENCE)

    def test_what_the_client_is_told(self):
        text = plan.written("after", 3)
        head, around, *arms = [line.split("\t") for line in text.splitlines()]
        self.assertIn(f"seed={3 * len(plan.PARTS) + 6}", head)
        self.assertEqual(around, ["around"])
        follows = [arm for arm in arms if any(word.startswith("follow=") for word in arm)]
        self.assertEqual(len(follows), 8)
        self.assertEqual(sum("only_after=true" in arm for arm in arms), 8)
        self.assertLessEqual(len(follows), plan.AT_ONCE["after"] - 4)
        self.assertNotIn("follow", plan.written("name", 3))
        ech = [line for line in plan.written("shape", 1).splitlines() if "ech_grease=true" in line]
        self.assertEqual(len(ech), 4)
        self.assertTrue(all("only_after" not in line for line in ech))
        self.assertNotIn("/6\t", plan.written("dns", 1, (4,)))

    def test_the_whole_plan(self):
        """Every word the client is told, as registered. One that changes is another plan: its runs cannot be put to these."""
        said = subprocess.run([sys.executable, "-I", os.path.join(HERE, "plan.py"), "1"], capture_output=True, check=False).stdout
        self.assertEqual(hashlib.sha256(said).hexdigest(), "6addf112614c3539b20df8e19f172f1c23bf303a9471c0b81075334eace565c6")
        self.assertEqual(plan.AT_ONCE["transfer"], 1)
        for words in ([], ["x"], ["1", "2"]):
            self.assertNotEqual(subprocess.run([sys.executable, "-I", os.path.join(HERE, "plan.py"), *words], capture_output=True,
                                               check=False).returncode, 0)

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
        self.assertEqual(sum(bool(went.arm.after) for went in run.tries), 2 * len(plan.AFTER))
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
        self.refused(self.changed("tls-c", round=plan.NAME_ROUNDS), "no round")
        self.refused(self.changed("tls-c", **{"try": "tls-c@page:443/4"}), "no such arm")
        self.refused(self.changed("tls-c@b:443/4", family=6), "not as the plan")
        self.refused(self.changed("tls-c", after="tls-x@a:443/4"), "not as the plan")
        # An arm the client left out, summary and all.
        self.refused([line for line in self.lines if line.get("try") != "udp@c:443/4" and
                      line.get("summary", {}).get("label") != "udp@c:443/4"], "arms")
        self.refused(self.lines[:-1], "end")
        self.refused(self.lines[1:], "head")
        self.refused("", "head")

    def test_an_order_that_is_not_the_plans(self):
        """An arm's rounds follow one another in time, and what follows a failure comes after it."""
        self.refused(self.changed("tls-c@b:443/4", at_ms=3001), "order")
        at = self.place("tls-x@a:443/4>c")
        self.refused(self.lines[:at - 1] + [{**self.lines[at - 1], "at_ms": 5000}] + self.lines[at:], "order")
        self.refused(self.lines[:at + 1] + [{**self.lines[at + 1], "at_ms": 3999}] + self.lines[at + 2:], "order")

    def test_a_summary_that_counts_otherwise(self):
        at = next(at for at, line in enumerate(self.lines) if "summary" in line)
        found = json.loads(json.dumps(self.lines))
        found[at]["summary"]["done"] -= 1
        self.refused(found, "counts other")

    def test_broken_words(self):
        good = [json.dumps(line) for line in self.lines]
        for broken in ("{", "[]", "1", '{"try": NaN}', '{"run": 1, "run": 2}', "\x00", "[" * 100_000, '{"at_ms": 1e999}',
                       '{"at_ms": ' + "9" * 5000 + "}"):
            with self.subTest(broken[:20]):
                self.refused("\n".join(good[:3] + [broken] + good[3:]))
        self.refused("x" * (lines.LONGEST_LINE + 1), "more than")
        self.refused("{}\n" * (lines.MOST_LINES + 1), "more than")
        for key, value in (("how", None), ("how", 3), ("ms", "12"), ("ms", True), ("ms", 1e16), ("wire", 10 ** 400), ("wire", -1), ("wire", 1.5), ("at_ms", -1),
                           ("stage", "elsewhere"), ("round", True), ("round", -1)):
            with self.subTest(key, value=value):
                self.refused(self.changed("tls-c", **{key: value}))
        self.refused(self.changed("tls-c", why="bytes"))
        self.refused(self.changed("tls-c", how="not run"), "run, or not run")
        self.refused(self.changed("dns-x", addresses="198.51.100.10"))
        self.refused(self.changed("dns-x", addresses=["<b>"]), "addresses")
        self.refused(self.changed("dns-x", late={"rcode": 0}), "addresses")
        self.refused(self.changed("tls-c", late={"rcode": 0, "addresses": []}), "half")
        for curve in ([[2, 1], [1, 2]], [[1, 2], [2, 1]], [[1]], ["x"], [[True, 1]], [[1, 10 ** 400]]):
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
        """Eight tries of the tested name over TCP to the resolver are too few to say that no box refuses one in four."""
        for text in (made.run(), made.timed(lambda arm, at: None)):
            found = {one.kind: one for one in rule.findings(text)}
            self.assertEqual({kind for kind, one in found.items() if one.verdict != rule.NOT_SEEN}, {"dns-tcp"})
            self.assertEqual(found["dns-tcp"].verdict, UNKNOWN)
        self.assertEqual(set(found), set(rule.KINDS))

    def test_a_name(self):
        for change, how in ((made.SILENT, "silence (handshake)"), (made.RESET, "reset (handshake)"),
                            ({"how": "closed", "stage": "answer"}, "closed (answer)"),
                            ({"how": "other key", "stage": "handshake"}, "another's answer (handshake)")):
            found = self.only(of(change, "tls-x"), "tls-name")["tls-name"].said()
            self.assertEqual((found["test"]["tries"], found["test"]["failed"], found["control"]["failed"]), (32, 32, 0))
            self.assertEqual(found["test"]["ends"], {how: 32})
            self.assertEqual(found["families"], [4, 6])
            self.assertNotIn("not_every_time", found)
            self.assertNotIn("not_told_apart_from", found)

    def test_servers_where_a_name_is_refused(self):
        """Where only the tested name was shown, its silence is no word against a server that passes elsewhere."""
        found = looked(of(made.SILENT, "tls-x"))
        self.assertEqual((found["address"].verdict, found["port"].verdict), (rule.NOT_SEEN, rule.NOT_SEEN))

    def test_a_name_where_its_places_pass_nowhere_else(self):
        """Nothing followed the failure, and one place's port, or its server, was not seen to pass: it may be that."""
        name = any_of(of(made.SILENT, "tls-x"), of(made.SKIPPED, "tls", "http", "quic", "lines", part="after"))
        self.only(name, "tls-name")
        for more in (of(made.SKIPPED, "tls-c", "tls-e", port=8443), of(made.SKIPPED, "tls-c", "tls-e", "http-x", host="a")):
            self.assertEqual(looked(any_of(more, name))["tls-name"].verdict, UNKNOWN)

    def test_a_name_over_one_family(self):
        self.assertEqual(self.only(of(made.SILENT, "tls-x", family=6), "tls-name")["tls-name"].families, (6,))

    def test_a_name_on_one_port(self):
        found = self.only(of(made.SILENT, "tls-x", port=443), "tls-name")["tls-name"]
        self.assertTrue(found.said()["not_every_time"])

    def chance(self, count, change):
        """The tested name fails in the first `count` of its 32 tries."""
        left = [count]

        def network(arm, number):
            if arm.kind == "tls" and arm.name == "x" and arm.part == "name" and left[0]:
                left[0] -= 1
                return change
            return None
        return looked(network)["tls-name"].verdict

    def test_a_name_now_and_then(self):
        """The edges: of the 16 over one family not one may be lost for "not seen", and a few are neither."""
        self.assertEqual([self.chance(count, made.SILENT) for count in (0, 1, 2, 3)],
                         [rule.NOT_SEEN, UNKNOWN, UNKNOWN, UNKNOWN])
        self.assertEqual([self.chance(count, made.RESET) for count in (1, 2)], [UNKNOWN, UNKNOWN])
        # The first eight tries are one server's over IPv4, held against that family's control.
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
                      of(made.NO_WAY_IN, "http", "lines", host="page"), of(made.NO_WAY_IN, "doh", "dns", "dnst", host="out"))
        found = self.only(away, "address", "encrypted-dns")
        self.assertEqual(found["address"].about, ["b", "c", "out", "page"])

    def test_the_networks_resolver(self):
        found = looked(of({"how": "timeout", "stage": "answer"}, "dns", "dnst", host="net"))
        self.assertEqual((found["address"].verdict, found["address"].about), (rule.SEEN, ["net"]))
        self.assertEqual(found["dns-no-answer"].verdict, UNKNOWN)

    def test_a_port(self):
        found = self.only(of(made.NO_WAY_IN, "tls", "get", port=8443), "port")
        self.assertEqual((found["port"].about, found["port"].instead), (["8443"], ()))
        after = self.only(of(made.SILENT, "tls", "get", port=8443), "port")
        self.assertEqual(after["port"].instead, ("tls-other-names",))
        self.assertEqual(self.only(of(made.NO_WAY_IN, "http", "lines"), "port")["port"].about, ["80"])

    def test_a_server_whose_ports_have_too_few_tries_each(self):
        """Two at one port and two at the other: too few for a port, enough for the server; and three are not."""
        def network(least):
            def of_b(arm, number):
                if arm.host != "b" or arm.kind not in ("tls", "http", "lines", "get"):
                    return None
                few = arm.part == "name" and arm.name == "c" and number < (2 if arm.port == 443 else least)
                return made.NO_WAY_IN if few else made.SKIPPED
            look = rule.Look(lines.read(made.run(of_b)))
            look.servers()
            return look.dead_hosts
        self.assertEqual((network(2), network(1)), ({4: {"b"}, 6: {"b"}}, {4: set(), 6: set()}))

    def test_a_server_whose_tries_a_cap_cut_short(self):
        """Two tries at each port are too few for a port, and enough for the server."""
        def network(arm, number):
            if arm.host != "c":
                return None
            return made.NO_WAY_IN if number < 2 or arm.kind == "udp" else made.SKIPPED
        found = self.only(network, "address")
        self.assertEqual(found["address"].about, ["c"])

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
        for where in ({}, {"host": "net"}):
            found = self.only(of(made.REFUSED, "dnst", **where), "dns-tcp")
            self.assertEqual(found["dns-tcp"].about, "every name")
        # The other resolver's port 53 is no word on the tested name at the network's own.
        self.only(any_of(of(made.REFUSED, "dnst-x"), of(made.REFUSED, "dnst", host="out")), "dns-tcp")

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

    def test_datagrams_to_some_servers(self):
        """UDP refused by address: one server or two, over one family, and with the QUIC of any name."""
        def away(*hosts, **more):
            return any_of(*(of(made.SILENT, "udp", "quic", host=host, **more) for host in hosts))
        for hosts in ("a", "b", "c", "ab", "ac", "bc"):
            for text in (made.run(away(*hosts)), made.timed(lambda arm, at, hosts=hosts: away(*hosts)(arm, 0))):
                found = {one.kind: one for one in rule.findings(text)}
                self.assertEqual({kind for kind, one in found.items() if one.verdict == rule.SEEN}, {"udp-address"}, hosts)
                self.assertEqual(found["udp-address"].about, sorted(hosts))
                self.assertEqual({found[kind].verdict for kind in ("udp", "quic", "udp-port")}, {UNKNOWN}, hosts)
        self.assertEqual(self.only(away("c", family=6), "udp-address")["udp-address"].families, (6,))
        # On one of its ports alone, or where QUIC comes through, it is not the server.
        self.only(of(made.SILENT, "udp", host="b", port=5000))
        self.only(of(made.SILENT, "udp", host="a"))
        own = self.only(away("a", "b"), "udp-address")["udp-address"].said()
        self.assertEqual((own["test"]["tries"], own["test"]["failed"], own["control"]["tries"], own["control"]["failed"]),
                         (72, 72, 48, 0))
        # A server that nothing comes from over one family is named as that: its datagrams over the other are no second act, and
        # nothing is said to be there of them. Beside another server's they are named.
        server = of(made.SILENT, "tls", "http", "get", "udp", "quic", host="c", family=6)
        over4 = of(made.SILENT, "udp", "quic", host="c", family=4)
        found = self.only(any_of(server, over4), "address")
        self.assertEqual((found["address"].about, found["udp-address"].verdict), (["c"], UNKNOWN))
        self.only(any_of(server, over4, away("a", family=4)), "address", "udp-address")

    def test_all_datagrams_where_one_port_was_not_asked(self):
        """QUIC's silence stands for port 443's."""
        away = any_of(of(made.SKIPPED, "udp", port=443), of(made.SILENT, "udp"))
        self.only(any_of(away, of(made.SILENT, "quic")), "udp")
        self.assertNotEqual(looked(away)["udp"].verdict, rule.SEEN)

    def test_datagrams_that_mostly_fail(self):
        """Nine in ten lost, everywhere but at the resolver: never "not seen", and more often than not seen."""
        words = []
        for number in range(30):
            chance = random.Random(number)
            found = looked(lambda arm, _, chance=chance: made.SILENT if arm.kind in ("udp", "quic") and chance.random() < 0.9
                           else None)
            words.append(found["udp"].verdict)
            self.assertNotIn(rule.NOT_SEEN, {found[kind].verdict for kind in ("udp", "udp-port", "udp-address", "quic")})
        self.assertGreater(words.count(rule.SEEN), 25)

    def test_quic_where_no_datagram_was_asked(self):
        gone = of(made.NO_WAY_IN, "tls", "http", "lines", "get", "udp", "quic", host="c")
        found = self.only(any_of(gone, of(made.SILENT, "quic"), of(made.SKIPPED, "udp", port=443)), "address", "quic")
        self.assertEqual(found["quic"].instead, ("udp-port",))

    def test_quic_to_some_servers(self):
        """The control's server alone, or the tested name's two: neither "not seen" nor the name's doing."""
        self.assertEqual(self.only(of(made.SILENT, "quic", host="c"))["quic"].verdict, UNKNOWN)
        found = self.only(any_of(of(made.SILENT, "quic", host="a"), of(made.SILENT, "quic", host="b")))
        self.assertEqual((found["quic"].verdict, found["quic-name"].verdict), (UNKNOWN, UNKNOWN))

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
        """It outlasts the last try after the failure. Over TCP the name is told by where it was shown, over QUIC not at all."""
        for kind, name in (("tls", "tls-name"), ("http", "http-host")):
            found = self.only(self.after(kind, True, True), name)
            self.assertEqual(found["residual"].verdict, UNKNOWN)
            self.assertEqual((found[name].test.failed, found[name].families), (32, (4, 6)))
        self.assertEqual(self.only(self.after("quic", True, True))["quic-name"].verdict, UNKNOWN)
        # The same two and a third are servers and ports.
        third = any_of(self.after("tls", True, True), of(made.NO_WAY_IN, "tls", "get", host="b", port=443))
        self.assertEqual(looked(third)["address"].verdict, rule.SEEN)

    def test_a_block_that_outlasts_what_nothing_follows(self):
        """A forged answer, a cut transfer, then silence: "not seen" would be said of what no test asks."""
        page, silent = {"addresses": [labmap.address("page", 4)]}, {"how": "timeout", "stage": "answer"}

        def forged(arm, number):
            if (arm.kind, arm.host, arm.part) != ("dns", "net", "dns"):
                return None
            return page if (arm.name, arm.type, number) == ("x", "A", 0) else silent
        found = looked(forged)
        self.assertEqual((found["dns-address"].verdict, found["residual"].verdict), (rule.SEEN, UNKNOWN))
        for change in (self.stop("get-x"), of(silent, "lines"), of(made.SILENT, "tls-e"), of(made.RESET, "dnst-x")):
            self.assertEqual(looked(change)["residual"].verdict, UNKNOWN)

    def test_what_follows_a_failure_with_nothing_beside_it(self):
        """The controls of that part ended before two of the three tries: those two say nothing."""
        blocked = self.after("tls", True, False)
        self.only(blocked, "tls-name", "residual")
        cut = any_of(lambda arm, number: made.SKIPPED if arm.part == "after" and arm.label[-2:] in ("#3", "#4") else None, blocked)
        self.assertEqual(self.only(cut, "tls-name")["residual"].verdict, UNKNOWN)

    def test_what_follows_a_failure_in_a_burst(self):
        """The tries after a failure are lost with it, and so is what is tried elsewhere at that time: no block outlasts."""
        *_, begins = (line["run"]["unix_ms"] for line in map(json.loads, made.timed(lambda arm, at: None).splitlines())
                      if "run" in line)

        def network(arm, at, lasts=12_000):
            # TLS alone, since all the others' failures besides would use up the cap.
            down = begins <= at < begins + lasts and arm.kind == "tls"
            return made.NO_WAY_IN if down or (arm.kind, arm.name) == ("tls", "x") else None
        text = made.timed(network)
        self.assertEqual(rule.Look(lines.read(text)).side("tls-x", after="soon").failed, 6)
        self.assertEqual({one.kind for one in rule.findings(text) if one.verdict == rule.SEEN}, {"tls-name"})

    @staticmethod
    def down(begins, seconds):
        """A path over which every try alike is lost for some seconds."""
        ends = begins + 1000 * seconds

        def path(arm, at):
            if not begins <= at < ends:
                return None
            if arm.kind in ("dns", "udp"):
                return {"how": "timeout", "stage": "answer"}
            if arm.kind == "get":
                return {"how": "timeout", "stage": "connect", "ms": 8000.0, "curve": []} if at + 7000 < ends else {"ms": 8000.0}
            # The first packet is sent again after a second.
            return made.NO_WAY_IN if at + 1000 < ends else {"ms": 1040.0}
        return path

    def test_an_outage(self):
        """Nothing is blocked and the path is down for some seconds, at any moment. The client's own times."""
        wrong = []
        for seconds in (3, 6, 12, 25):
            for number in range(14):
                begins = random.Random(1000 * seconds + number).random() * 130_000
                wrong += [(seconds, number, one.kind) for one in
                          rule.findings(made.timed(self.down(begins, seconds), number)) if one.verdict == rule.SEEN]
        self.assertEqual(wrong, [])

    def test_an_outage_of_a_part(self):
        """The worst moment: just while one part runs, or one tier of it, and no other."""
        starts = [line["run"]["unix_ms"] for line in map(json.loads, made.timed(lambda arm, at: None).splitlines()) if "run" in line]
        spans = [(begins, (ends - begins) / 1000) for begins, ends in zip(starts, [*starts[1:], starts[-1] + 12_000])]
        begins, length = spans[plan.PARTS.index("shape")]
        spans += [(begins, length / 2), (begins + 500 * length, length / 2)]
        for begins, seconds in spans:
            found = rule.findings(made.timed(self.down(begins, seconds)))
            self.assertEqual({one.kind for one in found if one.verdict == rule.SEEN}, set(), (begins, seconds))

    def test_one_family_that_nothing_comes_over(self):
        """The network may not carry it: no word of servers, and no "not seen" that would hold for it as well."""
        for family in plan.FAMILIES:
            silent = {"how": "timeout", "stage": "connect", "ms": 3000.0}
            found = self.only(lambda arm, number, family=family: silent | {"curve": []} if arm.family == family else None)
            self.assertEqual({found[kind].verdict for kind in ("address", "port", "udp", "udp-address", "quic", "tls-name",
                                                               "dns-address", "encrypted-dns")} - {UNKNOWN}, set())
            # The resolver answers over it: then it is the servers.
            found = looked(lambda arm, number, family=family: silent | {"curve": []} if arm.family == family and
                           arm.host != "net" else None)
            self.assertEqual((found["address"].verdict, found["address"].families), (rule.SEEN, (family,)))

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
        # Where the network carries one alone, "not seen" is of that one.
        self.assertEqual(found["tls-name"].verdict, rule.NOT_SEEN)
        self.assertEqual(looked(of(made.SILENT, "tls-x"), families=(4,))["tls-name"].verdict, rule.SEEN)

    def test_the_registered_numbers(self):
        """As the registration's table has them."""
        self.assertEqual({name: getattr(rule, name) for name in (
            "ALPHA_SILENT", "ALPHA_ACTIVE", "LEAST_FAILED", "BETA", "LEAST_DEAD", "MOMENT", "AREA", "FAST", "HELD", "ONE_SIZE",
            "LEAST_SIZE", "SOMETIMES", "PART_CELL", "PART_SERVER", "PART_RESIDUAL", "PART_PATH", "PART_SPLIT")}, {
                "ALPHA_SILENT": 0.005, "ALPHA_ACTIVE": 0.05, "LEAST_FAILED": 2, "BETA": 0.02, "LEAST_DEAD": 4, "MOMENT": 1500,
                "AREA": 0.2, "FAST": 1000, "HELD": 0.5, "ONE_SIZE": 0.1, "LEAST_SIZE": 6000, "SOMETIMES": 2, "PART_CELL": 0.02,
                "PART_SERVER": 0.08, "PART_RESIDUAL": 0.33, "PART_PATH": 0.2, "PART_SPLIT": 0.16})
        self.assertEqual((plan.LEAST_SHARE_OF_NAMES, plan.LEAST_SHARE), (0.263, 0.5))
        # Over TCP alone: that QUIC's control is asked on the same number says nothing of server c's port 443 there.
        self.assertEqual(rule.NEVER_THE_CONTROLS, {("a", 443), ("b", 8443), ("c", 443), ("a", 80), ("c", 80)})
        self.assertIn("a limit on transfers above 8 Mbit/s, or one that leaves more than 50% of the others' rate", rule.NOT_LOOKED_AT)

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

    def test_only_while_both_were_tried(self):
        """A test that goes on after its control ended is held against it only as long as that ran, and a spacing more."""
        def at(*seconds, change):
            return rule.Side([lines.Try(made.went("tls-x@a:443/4", 0, 1000 * second, change), plan.Arm("tls-x@a:443/4"), 0)
                              for second in seconds])
        test, control = rule.beside(at(0, 9, 14, 40, 60, change=made.SILENT), at(5, 8, 12, change={}))
        self.assertEqual(([went.at for went in test.tries], control.n), ([9000, 14_000], 3))
        test, control = rule.beside(at(20, 23, change=made.SILENT), at(5, 16, 17, 26, 27, change={}))
        self.assertEqual((test.n, [went.at for went in control.tries]), (2, [17_000, 26_000]))

    def test_a_difference_that_loss_does_not_make(self):
        def reset(four, others):
            return rule.differ(self.tried(four, change=made.RESET), self.tried(others))
        # 2 of 6 against none of 24 is 0.034; against none of 12, 0.098; one alone is never enough.
        self.assertEqual((reset((2, 6), (0, 24)), reset((2, 6), (0, 12)), reset((1, 1), (0, 200))), ([4], [], []))
        self.assertEqual(rule.differ(self.tried((2, 6)), self.tried((0, 24))), [])

    def test_so_few_failures_are_none(self):
        clear = rule.clear
        self.assertEqual([clear(self.tried((0, tries)), 0.5) for tries in (5, 6)], [False, True])
        # Each family by itself: 13 without a failure, 20 with one.
        self.assertEqual([clear(self.tried((failed, 20), (0, 13)), 0.263) for failed in (0, 1, 2)], [True, True, False])
        self.assertFalse(clear(self.tried((0, 200), (0, 12)), 0.263), "too few over one of the families")
        self.assertFalse(clear(self.tried((0, 12)), 0.5, self.tried((0, 12), (12, 12))), "no answer over one of the families")
        self.assertFalse(clear(self.tried((0, 0)), 0.5))
        self.assertFalse(clear(self.tried((1, 1), (0, 200)), 0.5), "nothing over one of the families")
        self.assertFalse(clear(self.tried((1, 100), change=made.RESET), 0.5))

    def test_the_parts_of_the_threshold(self):
        """A question that looks at more things asks more of each: the shares add up to no more than what they divide."""
        places = {(arm.host, arm.port) for part, labels in plan.ARMS.items() for label in labels for arm in [plan.Arm(label)]
                  if arm.kind in ("tls", "http") and (arm.name == "c" or plan.followed(label, part))}
        self.assertEqual(len(places), 8)
        self.assertLessEqual(2 * (len(places) + 4) * rule.PART_CELL + 6 * rule.PART_SERVER, 1)
        self.assertLessEqual(3 * rule.PART_RESIDUAL, 1)
        self.assertLessEqual(5 * rule.PART_PATH, 1)
        self.assertLessEqual(6 * rule.PART_SPLIT, 1)
        # And each part leaves something that can be seen: all of a server's transfers, what follows one failure over each family.
        self.assertLessEqual(exact.fisher(7, 7, 0, 7), rule.ALPHA_SILENT * rule.PART_PATH)
        self.assertLessEqual(exact.fisher(6, 6, 0, 8), rule.ALPHA_SILENT * rule.PART_RESIDUAL / 2)

    def test_a_server_that_fails_now_and_then_by_chance(self):
        """Three of server c's tries, and nothing else: less than its part of the threshold."""
        found = looked(lambda arm, number: made.NO_WAY_IN if arm.host == "c" and arm.kind == "tls" and arm.name == "c" and
                       arm.part == "name" and arm.family == 4 and number < 3 else None)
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
        found = times(8, "unreachable")
        self.assertEqual((found["verdict"], found["test"]["ends"]), (rule.SEEN, {"unreachable (handshake)": 8}))
        self.assertEqual(times(1, "unreachable")["verdict"], UNKNOWN)
        self.assertEqual(times(1, "received corrupt message")["test"]["ends"], {"an error (handshake)": 1})
        self.assertEqual(times(1, "closed")["verdict"], UNKNOWN)

    def test_the_network_that_gives_a_garbled_answer(self):
        found = looked(of({"how": "garbled", "garbled": 1, "stage": "answer"}, "dns-x"))
        self.assertEqual(found["dns-no-answer"].said()["test"]["ends"], {"another's answer (answer)": 32})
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
        # The name passed at the other server, and nothing came through at this one but in no late try: whose doing is not known.
        self.assertEqual((found["address"].verdict, found["tls-name"].verdict), (UNKNOWN, UNKNOWN))

    def test_a_port_takes_two_servers(self):
        found = self.only(any_of(of(made.SKIPPED, "tls", "get", host="b", port=443), of(made.SKIPPED, "tls", "get", host="c",
                                                                                        port=443),
                                 of(made.NO_WAY_IN, "tls", "get", host="a", port=443)), "address")
        self.assertEqual(found["address"].about, ["a:443"])
        own = found["address"].said()
        self.assertEqual((own["test"]["tries"], own["test"]["failed"], own["control"]["failed"]), (10, 10, 0))

    def test_a_port_where_only_the_tested_name_was_shown(self):
        """At server b's 8443 the control name was never tried: a failure there alone is nobody's in particular."""
        found = self.only(of(made.SILENT, "tls-x", port=8443))
        self.assertEqual(found["tls-name"].verdict, UNKNOWN)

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
            return looked(lambda arm, number: made.PAGE if (arm.part, arm.kind, arm.name, arm.host, arm.family) ==
                          ("name", "http", "c", "b", 4) and number < count else None)["http-any-host"]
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
        # One of the four, over both families.
        found = looked(lambda arm, number: None if arm.kind != "tls" or (arm.host, arm.port) != ("a", 443) or
                       arm.after and (arm.family, number) == (4, plan.EARLY) else made.NO_WAY_IN if arm.after else made.SILENT)
        self.assertEqual(found["residual"].verdict, UNKNOWN)

    def test_sides_of_a_datagrams_finding(self):
        for port, tries in ((443, 48), (5000, 72)):
            found = looked(of(made.SILENT, "udp", port=port))["udp-port"].said()
            self.assertEqual((found["test"]["tries"], found["test"]["failed"], found["control"]["tries"],
                              found["control"]["failed"]), (tries, tries, 120 - tries, 0))

    def test_datagrams_that_are_lost(self):
        """A third are lost, none of the resolver's: neither a block nor none. Up to two of a server's and port's twelve may be."""
        def some(count):
            found = looked(lambda arm, number: made.SILENT if arm.kind == "udp" and number < count else None)
            return [found[kind].verdict for kind in ("udp", "udp-port", "udp-address")]
        self.assertEqual((some(2), some(3)), ([rule.NOT_SEEN] * 3, [UNKNOWN] * 3))
        found = looked(lambda arm, number: made.SILENT if arm.kind == "udp" and arm.port == 5000 else None, parts=plan.PARTS[:5])
        self.assertEqual((found["udp"].verdict, found["udp-port"].verdict), (UNKNOWN, rule.SEEN))
        # One datagram that comes back is no word on the others.
        found = looked(lambda arm, number: made.SILENT if arm.kind == "udp" and (arm.host, number) != ("a", 0) else None)
        self.assertEqual(found["udp"].verdict, rule.SEEN)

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
        self.assertEqual((found["about"], found["test"]["tries"], found["control"]["tries"]), ("c", 14, 14))

    def test_how_fast_is_fast_enough(self):
        self.assertEqual(seen(any_of(self.slow(990, "get-x"), self.slow(5000, "get-c"))), {"slow-name"})
        found = looked(any_of(self.slow(1010, "get-x"), self.slow(5000, "get-c")))
        self.assertEqual(found["slow-name"].verdict, rule.NOT_SEEN)

    def test_some_transfers_are_slow(self):
        """A limit on a share of the connections: as few as one of the tested name's fourteen, or three of a server's, forbid
        "not seen", however fast the others are."""
        def held(count, *kinds, rate=17.5, **wanted):
            left = [count]

            def network(arm, number):
                found = self.slow(rate, *kinds, **wanted)(arm, number)
                if found:
                    left[0] -= 1
                return found if left[0] >= 0 else None
            return looked(network)
        self.assertEqual([held(count, "get-x")["slow-name"].verdict for count in (0, 1, 3, 7)], [rule.NOT_SEEN] + [UNKNOWN] * 3)
        self.assertEqual([held(count, "get", host="c")["slow-path"].verdict for count in (2, 3, 7)],
                         [rule.NOT_SEEN, UNKNOWN, UNKNOWN])
        # A server's transfers are held against the other servers', not against its own.
        near = looked(any_of(lambda arm, number: self.slow(17.5 if number < 4 else 300, "get", host="c")(arm, number),
                             self.slow(300, "get")))
        self.assertNotEqual(near["slow-path"].verdict, rule.NOT_SEEN)
        # Half of the others' rate is the edge; what is fast by itself is not held.
        self.assertEqual([held(1, "get-x", rate=rate)["slow-name"].verdict for rate in (999, 1001)], [UNKNOWN, rule.NOT_SEEN])
        others = any_of(self.slow(300, "get-c"))
        for rate, verdict in ((149, UNKNOWN), (151, rule.NOT_SEEN)):
            found = looked(any_of(lambda arm, number, rate=rate: self.slow(rate if (arm.host, number) == ("a", 0) else 300,
                                                                           "get-x")(arm, number), others))
            self.assertEqual(found["slow-name"].verdict, verdict)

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
        """Fourteen against fourteen: 45 pairs the wrong way round are 0.0068 by chance, 42 are 0.0045."""
        slow, fast = list(range(20, 34)), list(range(100, 114))

        def crossed(pairs):
            # The last of the slow ones passes over so many of the fast; each whole passage is fourteen pairs.
            mine = slow[:14 - pairs // 14 - (pairs % 14 > 0)] + [99.5 + pairs % 14] * (pairs % 14 > 0) + [200] * (pairs // 14)
            near = self.rates(mine, fast + [500] * 14, lambda arm: arm.name == "x")
            return near["slow-name"].verdict
        self.assertLess(exact.slower([0] * 11 + [200] * 3, fast), rule.ALPHA_SILENT)
        self.assertGreater(exact.slower([0] * 10 + [200] * 4, fast), rule.ALPHA_SILENT)
        self.assertEqual((crossed(42), crossed(56)), (rule.SEEN, UNKNOWN))
        # Of a path a fifth of that is asked.
        self.assertGreater(exact.slower([0] * 11 + [200] * 3, fast), rule.ALPHA_SILENT * rule.PART_PATH)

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
        found = self.only(of(made.NO_WAY_IN, "doh", "dns", "dnst", host="out", family=6), "address")
        self.assertEqual((found["address"].about, found["address"].families), (["out"], (6,)))
        # Its port 53 answers: not the server.
        self.only(of(made.NO_WAY_IN, "doh"), "encrypted-dns")

    def test_four_tries_are_enough_for_the_other_resolver(self):
        def network(arm, number):
            if arm.host == "out" and arm.family == 4:
                return made.NO_WAY_IN if arm.kind == "doh" or arm.kind == "dns" and number < 4 else made.SKIPPED
            return None
        self.assertEqual(looked(network)["address"].about, ["out"])

    def test_requests_that_were_lost(self):
        """Some are lost, none is answered by another: enough came through to say that no page stands in every server's place."""
        def some(count):
            return looked(lambda arm, number: {"how": "timeout", "stage": "answer"} if arm.kind == "http" and arm.name == "c" and
                          number < count else None)["http-any-host"].verdict
        # Of 16 for the control's Host in "name", 8 in "shape" and 4 in "after" over each family six must have been answered.
        self.assertEqual((some(4), some(6)), (rule.NOT_SEEN, UNKNOWN))

    def test_datagrams_of_one_port_that_were_not_sent(self):
        found = looked(of(made.SKIPPED, "udp", port=443))
        self.assertEqual({found[kind].verdict for kind in ("udp", "udp-port", "udp-address")}, {UNKNOWN})

    def test_quic_where_the_control_was_not_tried(self):
        found = looked(of(made.SKIPPED, "quic", host="c"))
        self.assertEqual((found["quic"].verdict, found["quic-name"].verdict), (rule.NOT_SEEN, rule.NOT_SEEN))
        found = looked(of(made.SKIPPED, "quic-x"))
        self.assertEqual((found["quic"].verdict, found["quic-name"].verdict), (rule.NOT_SEEN, UNKNOWN))

    def test_a_name_over_tcp_to_the_resolver_and_in_a_transfer(self):
        """A name's share is asked there too: eight tries never say "not seen", fourteen transfers do."""
        self.assertEqual(looked()["dns-tcp"].verdict, UNKNOWN)
        found = looked(lambda arm, number: made.SKIPPED if arm.kind == "get" and arm.name == "x" and number == 6 else None)
        self.assertEqual((found["cut-name"].verdict, found["slow-name"].verdict, found["cut-path"].verdict),
                         (UNKNOWN, UNKNOWN, rule.NOT_SEEN))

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
                             set(rule.KINDS) | {"slow everywhere", "nothing passes", UNKNOWN})


class Runner(unittest.TestCase):
    """run.py with something else in the lab's place, which says what it is told to and ends as it is told to."""

    LAB = """#!/usr/bin/env python3
import os, sys
folder = os.path.dirname(os.path.abspath(__file__))
turn = os.path.basename(sys.argv[sys.argv.index("--out") + 1])
with open(os.path.join(folder, "asked"), "a") as file:
    print(turn, sys.argv[sys.argv.index("--inside") + 1], file=file)
said, code = open(os.path.join(folder, "plays", turn)).read().split("\\n", 1)
print(open(os.path.join(folder, "lines", said)).read(), end="")
sys.exit(int(code))
"""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = folder.name
        for name in ("classifier", "plays", "lines"):
            os.makedirs(os.path.join(self.folder, name))
        for name in ("run.py", "plan.py", "lines.py"):
            shutil.copy(os.path.join(HERE, name), os.path.join(self.folder, "classifier"))
        shutil.copy(os.path.join(LAB, "labmap.py"), self.folder)
        self.write("lab.sh", self.LAB)
        os.chmod(os.path.join(self.folder, "lab.sh"), 0o755)
        self.write("policy.json", "{}")
        self.write("list", json.dumps({"name": "it", "policy": "policy.json", "seed": 7, "lab": ["--split"]}) + "\n")
        for name, text in (("whole", made.run(seed=7)), ("other", made.run(seed=8)), ("part", made.run(seed=7, parts=plan.PARTS[:3])),
                           ("broken", "{}\n")):
            self.write("lines/" + name, text)

    def write(self, name, text):
        with open(os.path.join(self.folder, name), "w", encoding="utf-8") as file:
            file.write(text)

    def read(self, name):
        with open(os.path.join(self.folder, name), encoding="utf-8") as file:
            return file.read()

    def start(self, *plays, more=()):
        """One start of the runner; what the lab does the first, the second time ... it is asked, over all starts."""
        for turn, (said, code) in enumerate(plays, 1):
            self.write(f"plays/{turn}", f"{said}\n{code}")
        return subprocess.run([sys.executable, "-I", os.path.join(self.folder, "classifier", "run.py"),
                               os.path.join(self.folder, "list"), os.path.join(self.folder, "out"), *more],
                              capture_output=True, text=True, timeout=60, check=False).stdout.strip()

    def ends(self):
        out = os.path.join(self.folder, "out", "it")
        return [json.loads(self.read(f"out/it/{turn}/end.json"))["how"] for turn in sorted(os.listdir(out)) if turn.isdigit()
                and os.path.exists(os.path.join(out, turn, "end.json"))]

    def test_a_run_that_is_one(self):
        self.assertEqual(self.start(("whole", 0)), "it done")
        self.assertEqual(self.read("out/it/client.jsonl"), made.run(seed=7))
        self.assertEqual(self.start(("whole", 0)), "it there already")
        self.assertEqual(self.read("asked").split(), ["1", "7"])

    def test_what_is_void(self):
        """The lab's own word, a client that did not come to its end, another's lines, and lines that are no run."""
        for said, code, why in (("whole", 98, "exit 98"), ("whole", 96, "exit 96"), ("part", 0, "not the whole run"),
                                ("other", 0, "not the whole run"), ("broken", 0, "no run of the plan")):
            shutil.rmtree(os.path.join(self.folder, "out"), ignore_errors=True)
            with self.subTest(said, code=code):
                self.assertEqual(self.start((said, code), ("whole", 0)), "it done")
                first, second = self.ends()
                self.assertTrue(first.startswith(why) and second == "done", first)
                # What was void is kept beside it.
                self.assertEqual(self.read("out/it/1/client.jsonl"), self.read("lines/" + said))

    def test_three_times_in_all(self):
        void = ("whole", 98)
        self.assertIn("VOID", self.start(void, void, void, ("whole", 0)))
        self.assertIn("VOID", self.start(void, void, void, ("whole", 0)))
        self.assertEqual((len(self.read("asked").split()) // 2, self.ends()), (3, ["exit 98"] * 3))
        self.assertFalse(os.path.exists(os.path.join(self.folder, "out", "it", "client.jsonl")))

    def test_a_time_that_was_cut_off(self):
        """It has no end: it is kept, and is not one of the three."""
        os.makedirs(os.path.join(self.folder, "out", "it", "1"))
        self.write("out/it/1/client.jsonl", "{")
        void = ("whole", 98)
        self.assertEqual(self.start(void, void, void, ("whole", 0)), "it done")
        self.assertEqual((self.read("out/it/1/client.jsonl"), self.ends()), ("{", ["exit 98", "exit 98", "done"]))

    def inside(self, *words, families=None):
        """What stands in the client's place in the lab: the client itself, or a guest that has these IP families."""
        self.write("client", "#!/bin/sh\nhead -n 1 | cut -f 1,2\n")
        os.chmod(os.path.join(self.folder, "client"), 0o755)
        self.write("routes.py", f"""
class Guest:
    def __init__(self, route):
        self.route, self.families = route, {families}
    def begin(self, avd, wifi):
        print("begin", self.route, avd, wifi)
    def check(self, text):
        return [text.count("/6")]
    def end(self):
        print("end")
""")
        return subprocess.run([sys.executable, "-I", os.path.join(self.folder, "classifier", "run.py"), "--inside", *words],
                              capture_output=True, text=True, check=False,
                              env={**os.environ, "LAB_CLIENT": os.path.join(self.folder, "client")})

    def test_in_the_clients_place(self):
        """Every part in its turn, with the run's seed; a guest with one IP family is no run."""
        self.assertEqual(self.inside("7", "-", "-").stdout.splitlines(),
                         [f"settings\tseed={7 * len(plan.PARTS) + place}" for place in range(len(plan.PARTS))])
        said = self.inside("7", "tap-wifi", "avd", families=(4, 6))
        self.assertEqual((said.returncode, said.stdout.splitlines()[0], said.stdout.splitlines()[-1], len(said.stdout.splitlines())),
                         (0, "begin tap avd True", "end", 2 + len(plan.PARTS)))
        self.assertIn("begin tap avd False", self.inside("7", "tap", "avd", families=(4, 6)).stdout)
        for families in ((4,), (6,)):
            said = self.inside("7", "tap", "avd", families=families)
            self.assertEqual((said.returncode, said.stdout), (96, "begin tap avd False\nend\n"))

    def test_words_that_are_no_route(self):
        for more in (("--route", "x"), ("--route", "tap"), ("--route", "nat", "--avd", "-x"), ("more",)):
            self.assertEqual(self.start(("whole", 0), more=more), "", more)
        self.assertEqual(self.start(("whole", 0), more=("--route", "tap", "--avd", "dp-api31")), "it done")

    def test_no_time_is_left(self):
        self.assertEqual(self.start(("whole", 0), more=("--for", "0")), "it LEFT")
        self.assertFalse(os.path.exists(os.path.join(self.folder, "asked")))


class Score(unittest.TestCase):
    def score(self, truths, networks):
        with tempfile.TemporaryDirectory() as folder:
            for name, network in networks.items():
                os.makedirs(os.path.join(folder, name))
                with open(os.path.join(folder, name, "client.jsonl"), "w", encoding="utf-8") as file:
                    file.write(network if isinstance(network, str) else made.run(network))
            tallies, left_out = score.score(truths, folder)
        out = io.StringIO()
        score.show(tallies, left_out, out)
        return tallies, left_out, out.getvalue()

    NAME, OPEN = staticmethod(of(made.SILENT, "tls-x")), staticmethod(lambda arm, number: None)

    def test_right_wrong_and_no_word(self):
        truths = [{"name": "right", "family": "one", "acts": ["tls-name"]},
                  {"name": "open", "family": "one", "acts": ["tls-ech"]},
                  {"name": "none", "family": "one", "acts": ["tls-name"]},
                  {"name": "false", "family": "two", "acts": []},
                  {"name": "good", "family": "two", "acts": []},
                  {"name": "beside", "family": "two", "acts": [], "may": ["tls-name"]}]
        tallies, left_out, said = self.score(truths, {
            "right": self.NAME, "open": self.OPEN, "none": of(made.SKIPPED, "tls-x"), "false": self.NAME, "good": self.OPEN,
            "beside": self.NAME})
        self.assertEqual(left_out, [])
        self.assertEqual(dict(tallies["one"].acts["tls-name"]), {score.RIGHT: 1, score.NO_WORD: 1})
        self.assertEqual(dict(tallies["one"].acts["tls-ech"]), {score.OPEN: 1})
        self.assertEqual(tallies["one"].false, [])
        self.assertEqual((tallies["two"].false, tallies["two"].none), ([("false", False, ["tls-name"])], 3))
        self.assertIn("a false finding in networks without blocking: 1 of 3 (33 %; 1 to 91 %)", said)
        self.assertIn("a false finding in networks with blocking: 0 of 3 (0 %; 0 to 71 %)", said)
        self.assertIn("networks with a false open: 1 of 3 (33 %; 1 to 91 %)", said)
        self.assertIn("two: 3 networks, 3 without blocking", said)
        self.assertEqual(tallies["one"].whole, {"with a false open": 1, "with all of it named": 1,
                                                "with all of it named and nothing else": 1})

    def test_another_kind(self):
        """Named as something else: neither right, nor a false open."""
        truths = [{"name": "it", "family": "one", "acts": ["tls-name"]}]
        tallies, _, _ = self.score(truths, {"it": of(made.SILENT, "tls-x", "tls-n")})
        self.assertEqual(dict(tallies["one"].matrix["tls-name"]), {"tls-other-names": 1})
        self.assertEqual(dict(tallies["one"].acts["tls-name"]), {score.OTHER: 1})
        self.assertEqual(tallies["one"].false, [("it", True, ["tls-other-names"])])
        # What acts is named, and more beside it.
        tallies, _, _ = self.score(truths, {"it": any_of(self.NAME, of(made.PAGE, "http-x"))})
        self.assertEqual(tallies["one"].whole, {"with a false open": 0, "with all of it named": 1,
                                                "with all of it named and nothing else": 0})

    def test_what_cannot_be_told_apart(self):
        truths = [{"name": "it", "family": "one", "acts": [], "either": [["tls-name", "tls-other-names"]]}]
        for kinds in (("tls-x",), ("tls-x", "tls-n")):
            tallies, _, _ = self.score(truths, {"it": of(made.SILENT, *kinds)})
            self.assertEqual(list(tallies["one"].acts.values()), [{score.RIGHT: 1}])
            self.assertEqual((tallies["one"].false, tallies["one"].by_its_word), ([], []))
        # Open only when no one of them is in doubt.
        for kinds, outcome in ((("udp", "quic-name"), score.OPEN), (("udp", "dns-tcp"), score.NO_WORD)):
            tallies, _, _ = self.score([{**truths[0], "either": [list(kinds)]}], {"it": self.OPEN})
            self.assertEqual(list(tallies["one"].acts.values()), [{outcome: 1}])

    def test_the_rules_own_not_told_apart(self):
        """QUIC refused where no other datagram was answered: the rule says that it may be the port."""
        gone = of(made.NO_WAY_IN, "tls", "http", "lines", "get", "udp", "quic", host="c")
        truths = [{"name": "it", "family": "one", "acts": ["address", "udp-port"]}]
        tallies, _, said = self.score(truths, {"it": any_of(gone, of(made.SILENT, "quic"), of(made.SKIPPED, "udp", port=443))})
        self.assertEqual({word: dict(counts) for word, counts in tallies["one"].acts.items()},
                         {"address": {score.RIGHT: 1}, "udp-port": {score.RIGHT: 1}})
        self.assertEqual((tallies["one"].false, tallies["one"].by_its_word), ([], [("it", "udp-port")]))
        self.assertIn("right only by what the rule says it cannot tell apart: 1\n      it: udp-port", said)

    def test_an_act_without_a_question(self):
        """Never named, so its network is not one with all of it named; open only where a kind that covers it is "not seen"."""
        def one(covers, network, **more):
            truth = {"name": "it", "family": "one", "acts": [], "no_question": [{"word": "pings", "covers": covers}], **more}
            tallies, _, said = self.score([truth], {"it": network})
            return tallies["one"], said
        for covers, network, outcome in (([], self.OPEN, score.NO_QUESTION), (["udp"], self.OPEN, score.OPEN),
                                         (["dns-tcp"], self.OPEN, score.NO_QUESTION),
                                         (["udp", "tls-name"], self.NAME, score.NO_QUESTION)):
            tally, said = one(covers, network)
            self.assertEqual({word: dict(counts) for word, counts in tally.acts.items()}, {"pings (no question)": {outcome: 1}})
            self.assertEqual((tally.none, tally.whole["with all of it named"], tally.whole["with a false open"], tally.false),
                             (0, 0, outcome == score.OPEN, []), covers)
        self.assertIn("no question 1", said)
        # Beside an act that is named, and with a finding that covers nothing.
        tally, _ = one([], any_of(self.NAME, of(made.PAGE, "http-x")), acts=["tls-name"])
        self.assertEqual((tally.whole["with all of it named"], tally.false), (0, [("it", True, ["http-host"])]))

    def twice(self, first, second, acts=("tls-name",)):
        truths = [{"name": "it", "run": f"it.{number}", "family": "one", "acts": list(acts)} for number in (1, 2)]
        return self.score(truths, {"it.1": first, "it.2": second})

    def test_a_network_run_twice_counts_once_with_its_worst(self):
        """Whichever run is the worse, in each line that is printed."""
        both = any_of(self.NAME, of(made.PAGE, "http-x"))
        for pair in ((self.NAME, self.OPEN), (self.OPEN, self.NAME)):
            tallies, _, said = self.twice(*pair)
            self.assertEqual((tallies["one"].networks, dict(tallies["one"].acts["tls-name"])), (1, {score.OPEN: 1}))
            self.assertEqual(tallies["one"].whole, {"with a false open": 1, "with all of it named": 0,
                                                    "with all of it named and nothing else": 0})
            self.assertIn("tls-name: right 0 of 1", said)
            self.assertIn("networks with a false open: 1 of 1", said)
            self.assertIn("networks with all of it named: 0 of 1", said)
        for pair in ((self.NAME, both), (both, self.NAME)):
            tallies, _, said = self.twice(*pair)
            self.assertEqual((tallies["one"].false, tallies["one"].whole), ([("it", True, ["http-host"])], {
                "with a false open": 0, "with all of it named": 1, "with all of it named and nothing else": 0}))
            self.assertIn("a false finding in networks with blocking: 1 of 1", said)
        for pair in ((self.OPEN, self.NAME), (self.NAME, self.OPEN)):
            tallies, _, said = self.twice(*pair, acts=())
            self.assertEqual(tallies["one"].false, [("it", False, ["tls-name"])])
            self.assertIn("a false finding in networks without blocking: 1 of 1", said)
        # Right in one run by the rule's own word alone.
        tallies, _, _ = self.twice(self.NAME, any_of(of(made.SKIPPED, "tls-n"), self.NAME), acts=("tls-other-names",))
        self.assertEqual(dict(tallies["one"].acts["tls-other-names"]), {score.OPEN: 1})

    def test_a_family_with_and_without_blocking(self):
        """Each share is of the networks it can be true of."""
        truths = [{"name": str(number), "family": "one", "acts": ["tls-name"] if number < 3 else []} for number in range(5)]
        tallies, _, said = self.score(truths, {str(number): self.NAME if number < 2 else self.OPEN for number in range(5)})
        self.assertEqual((tallies["one"].acting, tallies["one"].none), (3, 2))
        self.assertIn("networks with a false open: 1 of 3", said)
        self.assertIn("a false finding in networks without blocking: 0 of 2", said)

    def test_a_network_counts_with_both_its_runs(self):
        for second in ("{}\n", None):
            truths = [{"name": "it", "run": f"it.{number}", "family": "one", "acts": ["tls-name"]} for number in (1, 2)]
            truths += [{"name": "other", "family": "one", "acts": []}]
            networks = {"it.1": self.NAME, "other": self.OPEN} | ({"it.2": second} if second else {})
            tallies, left_out, said = self.score(truths, networks)
            self.assertEqual((tallies["one"].networks, dict(tallies["one"].acts), tallies["one"].void), (1, {}, ["it"]))
            self.assertEqual([line.split(":")[0] for line in left_out], ["it.2"])
            self.assertIn("Void: 1 of 2 networks, more than one in twenty: NOT TO BE READ", said)
        truths = [{"name": str(number), "family": "one", "acts": []} for number in range(20)]
        _, _, said = self.score(truths, {str(number): self.OPEN for number in range(19)})
        self.assertIn("Void: 1 of 20 networks\n", said)

    def test_what_is_no_truth(self):
        good = {"name": "it", "family": "one", "acts": ["tls-name"]}
        for bad in ({"name": "it", "family": "one"}, {**good, "kind": "x"}, {**good, "acts": ["sni"]}, {**good, "acts": "port"},
                    {**good, "acts": ["port", "port"]}, {**good, "either": [[]]}, {**good, "either": [["tls-name"]]},
                    {**good, "may": ["x"]}, {**good, "no_question": [{"word": "x", "covers": ["y"]}]}):
            with self.assertRaises(ValueError, msg=bad):
                self.score([bad], {"it": self.NAME})
        for second in ({**good, "acts": [], "run": "2"}, {**good, "family": "two", "run": "2"}, good):
            with self.assertRaises(ValueError, msg=second):
                self.score([good, second], {"it": self.NAME, "2": self.NAME})

    def test_how_often_it_could_not_tell(self):
        """Nothing was sent, and everything was seen to pass: all of the questions of one of two networks."""
        head = json.loads(made.run().splitlines()[0])
        head["run"]["forbidden"] = "another VPN"
        truths = [{"name": name, "family": "one", "acts": []} for name in ("sent", "not")]
        tallies, _, said = self.score(truths, {"sent": self.OPEN, "not": json.dumps(head)})
        self.assertEqual(sorted(tallies["one"].unknown), [1 / 26, 1])
        self.assertIn('"could not tell": 52 % of the 26 questions', said)

    def test_the_command(self):
        with tempfile.TemporaryDirectory() as folder:
            os.makedirs(os.path.join(folder, "it"))
            for name, text in (("it/client.jsonl", made.run(self.NAME)),
                               ("truth", json.dumps({"name": "it", "family": "one", "acts": ["tls-name"]}))):
                with open(os.path.join(folder, name), "w", encoding="utf-8") as file:
                    file.write(text)
            out, sys.argv = io.StringIO(), ["score.py", f"{folder}/truth", folder]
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
            sys.argv = ["score.py", folder]
            self.assertRaises(SystemExit, score.main)

    def test_shares(self):
        self.assertEqual(score.share(0, 0), "none")
        self.assertEqual(score.share(200, 200), "200 of 200 (100 %; 98 to 100 %)")
        self.assertEqual(score.share(100, 200), "100 of 200 (50 %; 43 to 57 %)")
        self.assertTrue(math.isclose(exact.interval(0, 40)[1], 0.0881, abs_tol=1e-3))


class Truth(unittest.TestCase):
    """Another author's words, by a table."""

    TABLE = {"words": {"sni": "tls-name", "list": ["tls-name", "tls-other-names"], "sni and host": {"all": ["tls-name", "http-host"]},
                       "pings": {"no question": []}, "sctp": {"no question": ["unknown-protocol"]}, "loss": {"no act": "a link"},
                       "udp by range": "udp-address", "port": "udp-port"},
             "notes": ["how", "confounders"], "families": {"Published": "published kinds"}}

    def turned(self, **more):
        return truth.turned({"name": "it", "family": "Published", "acts": [], **more}, truth.table(self.TABLE))

    def test_words(self):
        line = self.turned(acts=["sni", "pings", "sctp"], may=["udp by range"], how="reset")
        self.assertEqual(line, {"name": "it", "family": "published kinds", "acts": ["tls-name"], "either": [], "may": [
            "udp-address"], "no_question": [{"word": "pings", "covers": []}, {"word": "sctp", "covers": ["unknown-protocol"]}]})
        self.assertEqual(self.turned(acts=["list"])["either"], [["tls-name", "tls-other-names"]])
        self.assertEqual(truth.entry("sni", ["tls-name"]), truth.entry("sni", "tls-name"))
        self.assertEqual(self.turned(acts=["sni and host"])["acts"], ["http-host", "tls-name"])
        # The author's word is not the rule's of the same spelling.
        self.assertEqual(self.turned(acts=["port"])["acts"], ["udp-port"])
        # Two words for one kind are one act.
        self.assertEqual({key: self.turned(acts=["sni", "list"])[key] for key in ("acts", "either")}, {"acts": ["tls-name"],
                                                                                                      "either": []})
        self.assertEqual(self.turned(unseen="a rule for another client")["acts"], [])
        line = self.turned(acts=["sni"], unseen=["pings", "udp by range"])
        self.assertEqual((line["no_question"], line["may"]), ([], ["udp-address"]))

    def test_what_an_act_could_be_taken_for(self):
        def turned(**more):
            line = self.turned(**more)
            return line["acts"], line["either"], line["may"], line["no_question"]
        # Either word is a whole answer to the first, over all its pairs; to a second that acts too, only its own is.
        self.assertEqual(turned(acts=["sni"], either=[["sni", "udp by range"]]), ([], [["tls-name", "udp-address"]], [], []))
        self.assertEqual(turned(acts=["sni"], either=[["sni", "udp by range"], ["sni", "port"]]),
                         ([], [["tls-name", "udp-address", "udp-port"]], [], []))
        self.assertEqual(turned(acts=["sni", "port"], either=[["sni", "port"]]), (["udp-port"], [["tls-name", "udp-port"]], [], []))
        # What only looks like a block names no kind, so the act's own word is asked for.
        self.assertEqual(turned(acts=["sni"], either=[["sni", "loss"]]), (["tls-name"], [], [], []))
        # An act that no client is expected to name: neither word is asked for, nor wrong.
        for more in ({}, {"unseen": "it looks like a server that is down"}):
            self.assertEqual(turned(either=[["port", "loss"], ["sni", "udp by range"]], **more),
                             ([], [], ["tls-name", "udp-address", "udp-port"], []))
        # An act without a question: to say that what it looks like is not there covers it.
        self.assertEqual(turned(acts=["pings"], either=[["pings", "sni"]])[3], [{"word": "pings", "covers": ["tls-name"]}])

    def test_what_stops(self):
        for more in ({"acts": ["tls-name"]}, {"acts": ["quic"]}, {"acts": "sni"}, {"acts": ["loss"]}, {"kind": 1}, {"family": "x"},
                     {"acts": ["sni", "sni"]}, {"acts": ["sni"], "may": ["sni"]}, {"either": [["sni"]]}, {"either": ["sni"]},
                     {"acts": ["sni"], "unseen": True}, {"either": [["sni", "port", "pings"]]}, {"either": [["sni", "sni"]]},
                     {"may": ["sni"], "either": [["sni", "port"]]}, {"unseen": ["sni"], "either": [["sni", "port"]]},
                     {"either": [["sni", "other"]]},
                     {"acts": ["pings"], "unseen": ["pings"]}, {"unseen": ["other"]}):
            with self.assertRaises(truth.Stop, msg=more):
                self.turned(**more)
        with self.assertRaises(truth.Stop):
            truth.turned({"name": "it", "family": "Published"}, truth.table(self.TABLE))
        for found in ([], {"words": {}}, {**self.TABLE, "more": 1}):
            with self.assertRaises(truth.Stop, msg=found):
                truth.table(found)
        for said in ("sni", [], ["tls-name", "x"], ["tls-name", "tls-name"], {"all": ["tls-name"]}, {"no act": ""}, {"x": 1}, None):
            with self.assertRaises(truth.Stop, msg=said):
                truth.table({**self.TABLE, "words": {"w": said}})
        with self.assertRaises(truth.Stop):
            truth.table({**self.TABLE, "notes": ["acts"]})

    def test_the_table_has_every_word(self):
        words = list(self.TABLE["words"])
        truth.check(self.TABLE, words)
        for wrong in (words[1:], [*words, "new"], [*words, words[0]]):
            with self.assertRaises(truth.Stop):
                truth.check(self.TABLE, wrong)
        # With the author's fields and families, both ways too; a field's own fields have a dot and are read by people.
        fields = {"name": "", "family": "", "acts": "", "either": "", "may": "", "unseen": "", "how": "", "how.long": "", "confounders": ""}
        whole = {"words": dict.fromkeys(words, ""), "fields": fields, "families": {"Published": ""}}
        truth.check(self.TABLE, whole)
        for wrong in ({"fields": {**fields, "new": ""}}, {"fields": {key: "" for key in fields if key != "how"}}, {"families": {"Hard": ""}},
                      {"families": {"Published": "", "Hard": ""}}, {"words": dict.fromkeys(words[1:], "")}):
            with self.assertRaises(truth.Stop, msg=wrong):
                truth.check(self.TABLE, {**whole, **wrong})

    def test_the_command(self):
        with tempfile.TemporaryDirectory() as folder:
            def put(name, *said):
                with open(os.path.join(folder, name), "w", encoding="utf-8") as file:
                    file.write("".join(json.dumps(one) + "\n" for one in said))
                return os.path.join(folder, name)

            def ask(*words):
                return subprocess.run([sys.executable, "-I", os.path.join(HERE, "truth.py"), *words], capture_output=True, text=True,
                                      check=False)
            table, words = put("table", self.TABLE), put("words", dict.fromkeys(self.TABLE["words"], "a sentence"))
            self.assertEqual(ask("--check", table, words).returncode, 0)
            self.assertIn("not in the author's list", ask("--check", table, put("few", ["sni"])).stderr)
            one = {"family": "Published", "acts": ["sni"]}
            truths = put("truth", {"name": "a", **one}, {"name": "b", **one})
            runs = [{"name": f"{name}.{run}", "network": name, "family": "Published"} for name in "ab" for run in (1, 2)]
            out = os.path.join(folder, "out")
            self.assertIn("4 runs of 2 networks", ask(table, truths, put("list", *runs), out).stdout)
            self.assertEqual([(line["name"], line["run"]) for line in score.load(out)],
                             [("a", "a.1"), ("a", "a.2"), ("b", "b.1"), ("b", "b.2")])
            score.networks(score.load(out))
            os.remove(out)
            self.assertIn("not in the truth", ask(table, put("one", {"name": "a", **one}), os.path.join(folder, "list"), out).stderr)
            self.assertFalse(os.path.exists(out))


class HeldOut(unittest.TestCase):
    """What is to be run of a sealed set follows from its files and one text."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = os.path.join(folder.name, "sealed")
        os.makedirs(self.folder)
        self.out = os.path.join(folder.name, "out")
        self.networks = [{"name": f"{family}-{number}", "family": family, "file": f"{family}-{number}.json",
                          "lab": ["--down", "loss 2%", "--mute"]} for family in ("one", "two") for number in range(15)]
        del self.networks[3]["lab"]

    def seal(self, **more):
        """The set's files and their sums; more: files with other contents, None for one left out of the sums."""
        policy = json.dumps({"mode": "pass", "rules": []})
        files = {network["file"]: policy for network in self.networks}
        files["networks.jsonl"] = "".join(json.dumps(network) + "\n" for network in self.networks)
        files |= {name: text for name, text in more.items() if text is not None}
        sums = ""
        for name, text in files.items():
            with open(os.path.join(self.folder, name), "w", encoding="utf-8") as file:
                file.write(text)
            if name not in more or more[name] is not None:
                sums += f"{hashlib.sha256(text.encode()).hexdigest()}  ./{name}\n"
        with open(os.path.join(self.folder, "SHA256SUMS"), "w", encoding="utf-8") as file:
            file.write(sums)
        return hashlib.sha256(sums.encode()).hexdigest()

    def test_what_is_run(self):
        networks = heldout.opened(self.folder, self.seal())
        linux, emulator = heldout.runs(networks, "text", "linux"), heldout.runs(heldout.drawn(networks, "text"), "text", "emulator")
        self.assertEqual((len(linux), len({one["name"] for one in linux}), len({one["seed"] for one in linux})), (60, 60, 60))
        self.assertEqual({family: sum(one["family"] == family for one in emulator) for family in ("one", "two")},
                         {"one": 12, "two": 12})
        own = hashlib.sha256(b"text:one-3:linux:2").hexdigest()
        self.assertEqual(next(one for one in linux if one["name"] == "one-3.2"), {
            "name": "one-3.2", "network": "one-3", "family": "one", "policy": "policies/one-3.json", "seed": int(own[:7], 16),
            "lab": []})
        # In the order of the hashes, whose beginnings the seeds are.
        for route in (linux, emulator):
            self.assertEqual([one["seed"] for one in route], sorted(one["seed"] for one in route))
        first = sorted(range(15), key=lambda number: hashlib.sha256(f"text:two-{number}".encode()).hexdigest())[:12]
        self.assertEqual({one["network"] for one in emulator if one["family"] == "two"}, {f"two-{number}" for number in first})
        # The same text gives the same, another another; the order the set is written in changes nothing.
        self.assertEqual(heldout.runs(networks[::-1], "text", "linux"), linux)
        self.assertNotEqual([one["name"] for one in heldout.runs(networks, "other", "linux")], [one["name"] for one in linux])
        self.assertNotEqual({one["name"] for one in heldout.drawn(networks, "text")},
                            {one["name"] for one in heldout.drawn(networks, "other")})

    def test_what_is_not_what_was_sealed(self):
        good = self.seal()
        with self.assertRaises(heldout.Stop):
            heldout.opened(self.folder, "0" * 64)
        with open(os.path.join(self.folder, "one-1.json"), "a", encoding="utf-8") as file:
            file.write(" ")
        with self.assertRaises(heldout.Stop):
            heldout.opened(self.folder, good)
        self.assertEqual(heldout.CONFOUNDERS, {"--down": 1, "--up": 1, "--mtu": 1, "--mute": 0, "--nat": 2, "--split": 0})
        for changed in ({"one-1.json": None}, {"networks.jsonl": None}, {"one-1.json": '{"mode": "x"}'}):
            with self.assertRaises(heldout.Stop, msg=changed):
                heldout.opened(self.folder, self.seal(**changed))
        for change in ({"lab": ["--policy", "x"]}, {"lab": ["--out", "x"]}, {"lab": ["--nat", "20"]}, {"lab": ["loss 2%"]},
                       {"lab": "--split"}, {"lab": [1]}, {"name": "../x"}, {"name": "two-1"}, {"truth": "x"}, {"file": "none"}):
            self.networks[0] = {"name": "one-0", "family": "one", "file": "one-0.json", **change}
            sealed = self.seal()
            with self.assertRaises(heldout.Stop, msg=change):
                if change.get("file"):
                    sealed = self.seal(none=None)
                heldout.opened(self.folder, sealed)

    def test_the_command(self):
        def ask(*words):
            return subprocess.run([sys.executable, "-I", os.path.join(HERE, "heldout.py"), self.folder, *words], capture_output=True,
                                  text=True, check=False)
        sealed = self.seal()
        self.assertIn("the families have", ask(sealed, "text", self.out, "--counts", "one=15", "two=14").stderr)
        self.assertFalse(os.path.exists(self.out))
        self.assertEqual(ask(sealed, "text", self.out, "--counts", "one=15", "two=15").stdout,
                         "linux: 30 networks, 60 runs\nemulator: 24 networks, 24 runs\n")
        for one in score.load(os.path.join(self.out, "linux.jsonl")):
            self.assertTrue(os.path.exists(os.path.join(self.out, one["policy"])))


class Predictions(unittest.TestCase):
    def tallies(self, **more):
        """The five families as large as they are registered, and nothing wrong; more: what is, by the family's first word."""
        found = {}
        for family, of, acts in ((predict.PUBLISHED, 43, 1), (predict.UNDER, 40, 1), (predict.ALONE, 46, 0), (predict.HARDEST, 31, 1)):
            tally, own = score.Tally(), more.get(family.split()[0], {})
            for number in range(own.get("of", of)):
                acting = [score.Act(frozenset(["tls-name"]), frozenset(), "tls-name")] * acts
                what = score.OPEN if number < own.get("open", 0) else score.NO_WORD if number < own.get("unnamed", 0) else score.RIGHT
                false = own.get("kinds", ["port"]) if number < own.get("false", 0) else []
                outcome = [score.Outcome(what, [], False)] * acts
                tally.add(str(number), acting, [(outcome, false)], own.get("unknown", 0.1))
            found[family] = tally
        return found

    def held(self, **more):
        return {one.what.split(".")[0]: one.held for one in predict.predictions(self.tallies(**more))}

    def test_each_bound(self):
        good = {"under": {"unknown": 0.2}, "hardest": {"unnamed": 1}}
        self.assertEqual(self.held(**good), dict.fromkeys(("1", "2a", "2b", "3", "4", "5", "6"), True))
        for name, most, more in (("1", 4, lambda n: {"confounders": {"false": n}}), ("2a", 3, lambda n: {"published": {"open": n}}),
                                 ("2b", 4, lambda n: {"under": {"open": n, "unknown": 0.2}}),
                                 ("3", 9, lambda n: {"published": {"unnamed": n}}),
                                 ("5", 3, lambda n: {"confounders": {"false": n, "kinds": ["slow-path"]}})):
            self.assertEqual([self.held(**{**good, **more(count)})[name] for count in (most, most + 1)], [True, False], name)
        self.assertFalse(self.held(**{**good, "under": {"unknown": 0.1}})["4"])
        self.assertFalse(self.held(**{**good, "hardest": {}})["6"])
        # A finding on something else is no word on transfers; and a false one beside an act is none on networks without.
        self.assertTrue(self.held(**{**good, "confounders": {"false": 4}})["5"])
        self.assertTrue(self.held(**{**good, "published": {"false": 20}})["1"])

    def test_the_registered_bounds(self):
        """As the registration has them: a bound and the networks it is for."""
        self.assertEqual([(one.what.split(".")[0], one.bound) for one in predict.predictions(self.tallies())
                          if one.bound.startswith("at most")],
                         [("1", "at most 4 of 46"), ("2a", "at most 3 of 43"), ("2b", "at most 4 of 40"), ("3", "at most 9 of 43"),
                          ("5", "at most 3 of 46")])
        self.assertEqual((predict.OTHERWISE, predict.OF_EMULATOR, predict.ENOUGH), (6, 60, 0.9))
        # Nine tenths are enough, and no fewer.
        self.assertEqual([predict.at_most("", 0, of, 1, 50).held for of in (45, 44)], [True, None])

    def test_one_family_without_the_other(self):
        """Two families are compared only where both have networks."""
        whole = self.tallies()
        for family in (predict.PUBLISHED, predict.UNDER, predict.HARDEST):
            found = {one.what.split(".")[0]: one.held for one in predict.predictions(
                {name: tally for name, tally in whole.items() if name != family})}
            self.assertEqual((found["4"] is None, found["6"] is None),
                             (family != predict.HARDEST, family != predict.UNDER), family)

    def test_what_is_nothing_to_judge_by(self):
        self.assertEqual([self.held(confounders={"of": of})["1"] for of in (42, 41, 0)], [True, None, None])
        numbers = {one.what.split(".")[0]: (one.number, one.of) for one in predict.predictions(self.tallies(
            confounders={"of": 41, "false": 2}, under={"unknown": 0.25}, hardest={"unnamed": 4}))}
        self.assertEqual(numbers, {"1": (2, 41), "2a": (0, 43), "2b": (0, 40), "3": (0, 43), "4": (260, 1040), "5": (0, 41),
                                   "6": (27, 31)})
        self.assertEqual({one.held for one in predict.predictions({})}, {None})

    def test_two_routes(self):
        """The emulator's word beside the worse of Linux's two, by what is true of the network."""
        name = of(made.SILENT, "tls-x")

        def both(acts, linux, emulator):
            with tempfile.TemporaryDirectory() as folder:
                for run, network in (*zip(("it.1", "it.2"), linux), ("emulator/it.1", emulator)):
                    os.makedirs(os.path.join(folder, run))
                    with open(os.path.join(folder, run, "client.jsonl"), "w", encoding="utf-8") as file:
                        file.write(network if isinstance(network, str) else made.run(network))
                truth = {"name": "it", "family": "one", "acts": acts}
                found, count = predict.beside(predict.words([{**truth, "run": "it.1"}, {**truth, "run": "it.2"}], folder),
                                              predict.words([{**truth, "run": "it.1"}], os.path.join(folder, "emulator")))
            return {kind: own[0][1:] for kind, own in found.items() if own}, count
        nothing, unknown = (lambda arm, number: None), of(made.SKIPPED, "tls-x")
        self.assertEqual(both(["tls-name"], (name, name), name), ({}, 1))
        # It acts: "not seen" is the worse word. It does not: "seen" is.
        for acts, worse, better in ((["tls-name"], nothing, name), ([], name, nothing)):
            for linux in ((worse, better), (better, worse)):
                self.assertEqual(both(acts, linux, worse)[0].get("tls-name"), None)
                self.assertEqual(both(acts, linux, better)[0]["tls-name"][1], rule.SEEN if better is name else rule.NOT_SEEN)
            self.assertEqual(both(acts, (unknown, better), better)[0]["tls-name"][0], UNKNOWN)
        # A network without all its runs is in no comparison.
        self.assertEqual(both([], (nothing, "{}\n"), nothing), ({kind: [] for kind in ()}, 0))

    def test_the_command(self):
        with tempfile.TemporaryDirectory() as folder:
            os.makedirs(os.path.join(folder, "it"))
            for name, text in (("it/client.jsonl", made.run(of(made.SILENT, "tls-x"))),
                               ("truth", json.dumps({"name": "it", "family": predict.ALONE, "acts": []}))):
                with open(os.path.join(folder, name), "w", encoding="utf-8") as file:
                    file.write(text)
            out, sys.argv = io.StringIO(), ["predict.py", *[f"{folder}/truth", folder] * 2]
            with contextlib.redirect_stdout(out):
                predict.main()
            said = out.getvalue()
            self.assertIn("networks with a false finding: 1 of 1; foreseen at most 4 of 46: nothing to judge it by", said)
            self.assertIn("The emulator beside Linux's worse run: 1 networks", said)
            self.assertIn("7. the emulator", said)
            sys.argv = ["predict.py", folder]
            self.assertRaises(SystemExit, predict.main)


class Development(unittest.TestCase):
    def test_every_mode_is_there(self):
        files = {name[:-5] for name in os.listdir(os.path.join(HERE, "..", "modes"))}
        self.assertEqual(files, set(development.MODES))
        for _, acts, may in [*development.MODES.values(), *(truth for truth, _ in development.OWN.values())]:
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
            self.assertEqual(len(networks), 234)
            # The box takes what this set writes itself.
            own = [os.path.join(folder, "policies", name) for name in os.listdir(os.path.join(folder, "policies"))]
            said = subprocess.run([sys.executable, "-I", os.path.join(LAB, "box.py"), "--check", *own], capture_output=True,
                                  text=True, check=False).stdout
            self.assertEqual(said.count(": taken"), len(own))


if __name__ == "__main__":
    unittest.main()
