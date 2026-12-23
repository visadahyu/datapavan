#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Tests the second count and the baselines on made-up truths and runs (../made.py): no lab, no network, no saved run.

    python3 -I test_after.py [CLASS[.TEST] ...]"""

import importlib.util
import io
import json
import os
import subprocess
import sys
import tempfile
import unittest

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE), os.path.dirname(os.path.dirname(HERE))]
import baselines  # noqa: E402
import labmap  # noqa: E402
import lines  # noqa: E402
import made  # noqa: E402
import plan  # noqa: E402
import rule  # noqa: E402
import score  # noqa: E402
import truth  # noqa: E402

_spec = importlib.util.spec_from_file_location("both_acts", os.path.join(HERE, "both-acts.py"))
both = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(both)

with open(os.path.join(os.path.dirname(HERE), "heldout-words.json"), encoding="utf-8") as _file:
    TABLE = json.load(_file)
KNOWN = truth.table(TABLE)[0]
WAYS = (both.REGISTERED, both.KEPT, both.BEST, both.WORST)


def verdicts(seen=(), unknown=(), instead=None):
    """Findings: these seen, these without a word, all others not seen."""
    return [rule.Finding(kind, rule.SEEN if kind in seen else rule.UNKNOWN if kind in unknown else rule.NOT_SEEN,
                         instead=(instead or {}).get(kind, ())) for kind in rule.KINDS]


def of(change, *kinds, **wanted):
    """A network that changes the tries of these tests."""
    def network(arm, number):
        name = f"{arm.kind}-{arm.name}" if arm.name else arm.kind
        fits = (name in kinds or arm.kind in kinds) and all(getattr(arm, key) == value for key, value in wanted.items())
        return change if fits else None
    return network


def any_of(*networks):
    return lambda arm, number: next((found for found in (network(arm, number) for network in networks) if found), None)


def honest(arm, number):
    return None


class Folder(unittest.TestCase):
    """A set of made-up runs in a folder, as run.py leaves them."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = folder.name
        self.runs = os.path.join(self.folder, "runs")

    def write(self, name, text):
        place = os.path.join(self.runs, name)
        os.makedirs(place)
        with open(os.path.join(place, "client.jsonl"), "w", encoding="utf-8") as file:
            file.write(text)


class BothActs(Folder):
    def one(self, *findings, acts=(), **more):
        """A network of one run or more by the four ways, each its own Tally; the rule's words are given."""
        said = {"name": "it", "family": "combined", "acts": list(acts), **more}
        names = [f"it.{number}" for number in range(1, len(findings) + 1)]
        listed = [{"name": name, "network": "it", "family": "combined"} for name in names]
        given, own = dict(zip(names, findings)), score.read

        def read(runs, run):
            if given[run] is None:
                raise lines.Refused("made void")
            return given[run]
        score.read = read
        try:
            columns, self.otherwise, self.unread, self.left_out = both.count([said], TABLE, listed, "")
        finally:
            score.read = own
        out = io.StringIO()
        both.show(columns, self.otherwise, self.unread, self.left_out, out)
        self.said = out.getvalue()
        return [columns[way]["combined"] for way in WAYS]

    @staticmethod
    def outcomes(tally):
        found = {}
        for own in tally.acts.values():
            for what, count in own.items():
                found[what] = found.get(what, 0) + count
        return found

    def test_a_server_and_a_port(self):
        """The wider act was dropped, and its right name was a false finding."""
        acts = ["address-tcp:silence", "port-tcp:silence"]
        registered, *second = self.one(verdicts(["address", "port"]), acts=acts)
        self.assertEqual((self.outcomes(registered), registered.false), ({score.RIGHT: 1}, [("it", True, ["address"])]))
        self.assertEqual(registered.whole["with all of it named and nothing else"], 0)
        for tally in second:
            self.assertEqual((self.outcomes(tally), tally.false), ({score.RIGHT: 2}, []))
            self.assertEqual(tally.whole["with all of it named and nothing else"], 1)
        (_, name, why, _), = self.otherwise
        self.assertEqual((name, why), ("it", ["address-tcp:silence (address or encrypted-dns or port) is an act beside port"]))
        self.assertIn("Counted otherwise than registered: 1 networks\n\n  combined, it: address-tcp:silence (address or ", self.said)

    def test_one_finding_for_two_acts(self):
        acts = ["address-tcp:silence", "port-tcp:silence"]
        registered, kept, best, worst = self.one(verdicts(["port"]), acts=acts)
        self.assertEqual(self.outcomes(registered), {score.RIGHT: 1})
        self.assertEqual(self.outcomes(kept), {score.RIGHT: 2})
        # Given to the server, it leaves the port without a finding, though its word was "seen": no false open. Given to the port, it leaves
        # the server, of which "address: not seen" was said.
        self.assertEqual(self.outcomes(best), {score.RIGHT: 1, score.NO_WORD: 1})
        self.assertEqual(self.outcomes(worst), {score.RIGHT: 1, score.OPEN: 1})
        self.assertEqual([tally.whole["with a false open"] for tally in (registered, kept, best, worst)], [0, 0, 0, 1])
        self.assertEqual([tally.false for tally in (kept, best, worst)], [[], [], []])
        self.assertIn("one finding could answer more than one act", self.otherwise[0][2])
        # Had the rule not known of the server, no end is a false open.
        _, _, best, worst = self.one(verdicts(["port"], ["address"]), acts=acts)
        self.assertEqual([self.outcomes(tally) for tally in (best, worst)], [{score.RIGHT: 1, score.NO_WORD: 1}] * 2)

    def test_an_allowlist_and_a_name(self):
        acts = ["tls-name-allowlist:silence", "tls-name:reset"]
        registered, *second = self.one(verdicts(["tls-other-names"], ["tls-name"]), acts=acts)
        self.assertEqual((self.outcomes(registered), registered.false), ({score.OTHER: 1}, [("it", True, ["tls-other-names"])]))
        for tally in second:
            self.assertEqual((self.outcomes(tally), tally.false), ({score.RIGHT: 1, score.NO_WORD: 1}, []))

    def test_datagrams_to_a_server_and_quic(self):
        acts = ["address-udp:silence", "quic:silence"]
        registered, *second = self.one(verdicts(["udp-address", "quic"]), acts=acts)
        self.assertEqual(registered.false, [("it", True, ["udp-address"])])
        for tally in second:
            self.assertEqual((self.outcomes(tally), tally.false), ({score.RIGHT: 2}, []))

    def test_an_act_that_was_not_asked_for_is_missed_now(self):
        """The other way round: nothing was said of the wider act, and the registered count did not notice."""
        acts = ["address-udp:silence", "dns-name:forged-answer", "quic:silence"]
        registered, kept, best, worst = self.one(verdicts(["quic", "dns-address"]), acts=acts)
        self.assertEqual(registered.whole["with all of it named and nothing else"], 1)
        self.assertEqual(kept.whole["with all of it named and nothing else"], 1)
        self.assertEqual([tally.whole["with all of it named"] for tally in (best, worst)], [0, 0])
        self.assertEqual([tally.whole["with a false open"] for tally in (best, worst)], [0, 1])

    def test_two_words_for_one_kind(self):
        """The rule has one question for both, so they stay one act; nothing is counted otherwise."""
        tallies = self.one(verdicts(["tls-name"]), acts=["tls-name:silence", "tls-name:reset"])
        self.assertEqual([self.outcomes(tally) for tally in tallies], [{score.RIGHT: 1}] * 4)
        self.assertEqual(self.otherwise, [])
        self.assertIn("Counted otherwise than registered: 0 networks", self.said)

    def test_two_wide_acts_of_the_same_kinds(self):
        acts = ["address-tcp:silence", "address-tcp-ports:reset"]
        registered, kept, best, worst = self.one(verdicts(["address"]), acts=acts)
        self.assertEqual([self.outcomes(tally) for tally in (registered, kept)], [{score.RIGHT: 1}, {score.RIGHT: 2}])
        self.assertEqual([self.outcomes(tally) for tally in (best, worst)], [{score.RIGHT: 1, score.OPEN: 1}] * 2)
        self.assertIn("beside another of the same kinds", self.said)

    def test_an_act_alone(self):
        for findings, outcome in ((verdicts(["port"]), score.RIGHT), (verdicts(["address", "port"]), score.RIGHT),
                                  (verdicts(), score.OPEN), (verdicts([], ["address"]), score.NO_WORD),
                                  (verdicts(["udp"], ["address"]), score.OTHER)):
            tallies = self.one(findings, acts=["address-tcp:silence"])
            self.assertEqual([self.outcomes(tally) for tally in tallies], [{outcome: 1}] * 4)
            self.assertEqual(self.otherwise, [])

    def test_pairs(self):
        """What an act could be taken for answers it, in every way of counting; a second act that is there asks for its own."""
        pair = [["quic:silence", "port-udp:silence"]]
        tallies = self.one(verdicts(["udp-port"]), acts=["quic:silence"], either=pair)
        self.assertEqual([self.outcomes(tally) for tally in tallies], [{score.RIGHT: 1}] * 4)
        self.assertEqual(self.otherwise, [])
        registered, kept, best, worst = self.one(verdicts(["udp-port"]), acts=["quic:silence", "port-udp:silence"], either=pair)
        self.assertEqual([self.outcomes(tally) for tally in (kept, best, worst)],
                         [{score.RIGHT: 2}, {score.RIGHT: 1, score.OPEN: 1}, {score.RIGHT: 1, score.OPEN: 1}])
        # truth.py had dropped the port, and what the first could be taken for kept its finding from being false.
        self.assertEqual((self.outcomes(registered), registered.false), ({score.RIGHT: 1}, []))
        # A pair whose act is not among the acts: neither is asked for, nor wrong.
        tallies = self.one(verdicts(["udp-port"]), either=pair)
        self.assertEqual([(tally.none, tally.false) for tally in tallies], [(1, [])] * 4)

    def test_what_acts_unseen(self):
        """C: told in a sentence, its words are in "on"."""
        on = [{"rule": "r", "word": "address-all:silence", "how": "silence"}]
        registered, *second = self.one(verdicts(["address"]), unseen="a sentence", on=on)
        self.assertEqual(registered.false, [("it", False, ["address"])])
        self.assertEqual([tally.false for tally in second], [[]] * 3)
        self.assertIn("a sentence; \"on\" has address-all:silence, whose kinds are set aside", self.said)
        # Another finding stays false.
        self.assertEqual([tally.false for tally in self.one(verdicts(["address", "tls-ech"]), unseen=True, on=on)][1:],
                         [[("it", False, ["tls-ech"])]] * 3)
        # What "on" does not say is not guessed. Nothing named: nothing counted otherwise.
        for other in ({}, {"on": []}, {"on": "address"}, {"on": [{"rule": "r"}]}, {"on": [{"word": "address"}]}, {"on": [on[0], "x"]},
                      {"on": [{"word": ["address-all:silence"]}]}):
            network = both.kept({"name": "it", "acts": [], "unseen": "a sentence", **other}, KNOWN)
            self.assertEqual((network.may, len(network.why)), (frozenset(), 1), other)
            self.assertIn("nothing is set aside", network.why[0])
            self.assertEqual([tally.false for tally in self.one(verdicts(["address"]), unseen="a sentence", **other)],
                             [[("it", False, ["address"])]] * 4)
            self.assertIn("could not be read, and counts as registered: it\n", self.said)
        self.one(verdicts(), unseen="a sentence", on=on)
        self.assertEqual((self.otherwise, self.unread), ([], []))
        # As a list it was read by truth.py already, and "on" is not looked at.
        tallies = self.one(verdicts(["address", "tls-name"]), acts=["tls-name:reset"], unseen=["address-all:silence"], on="x")
        self.assertEqual([tally.false for tally in tallies], [[]] * 4)
        self.assertEqual(self.otherwise, [])

    def test_an_act_without_a_question(self):
        for findings, outcome in ((verdicts(), score.OPEN), (verdicts(["address"]), score.NO_QUESTION)):
            tallies = self.one(findings, acts=["everything:silence"])
            self.assertEqual([self.outcomes(tally) for tally in tallies], [{outcome: 1}] * 4)
            self.assertEqual(self.otherwise, [])

    def test_the_rules_own_not_told_apart(self):
        """A finding that says it may be the other kind answers the other's act, and still one act alone."""
        own = verdicts(["quic"], instead={"quic": ("udp-port",)})
        tallies = self.one(own, acts=["port-udp:silence", "tls-name:reset"])
        self.assertEqual([self.outcomes(tally) for tally in tallies], [{score.RIGHT: 1, score.OPEN: 1}] * 4)

    def test_two_runs(self):
        """Each act by its worse run, and one sharing out for both runs together."""
        acts = ["address-tcp:silence", "address-tcp-ports:reset"]
        _, kept, best, worst = self.one(verdicts(["address"]), verdicts(["address"]), acts=acts)
        self.assertEqual(self.outcomes(kept), {score.RIGHT: 2})
        self.assertEqual(self.outcomes(best), {score.RIGHT: 1, score.OPEN: 1})
        # At its worst the one finding goes to another act in each run.
        self.assertEqual(self.outcomes(worst), {score.OPEN: 2})
        tallies = self.one(verdicts(["port"]), verdicts(), acts=["port-tcp:silence"])
        self.assertEqual([self.outcomes(tally) for tally in tallies], [{score.OPEN: 1}] * 4)

    def test_a_void_run(self):
        tallies = self.one(verdicts(["address", "port"]), None, acts=["address-tcp:silence", "port-tcp:silence"])
        self.assertEqual([(tally.networks, tally.void) for tally in tallies], [(0, ["it"])] * 4)
        self.assertEqual((self.otherwise, self.left_out), ([], ["it.2: made void"]))
        self.assertIn("void: it.2: made void", self.said)

    def test_sharing_out(self):
        """As many acts as can be; which, where there is a choice."""
        acts = [score.Act(frozenset(kinds), frozenset(), "") for kinds in (["port"], ["port", "address"], ["udp"])]
        self.assertEqual(both.shared_out(verdicts(["port", "address"]), acts), {frozenset([0, 1])})
        self.assertEqual(both.shared_out(verdicts(["port"]), acts), {frozenset([0]), frozenset([1])})
        self.assertEqual(both.shared_out(verdicts(), acts), {frozenset()})

    def test_every_word_alone_and_with_its_like(self):
        """Each word of the table alone is one act or none by both counts."""
        for word, (answers, covers) in KNOWN.items():
            if answers or covers is not None:
                tallies = self.one(verdicts(), acts=[word])
                self.assertEqual(self.otherwise, [], word)
                self.assertEqual(sum(self.outcomes(tallies[1]).values()), 1, word)

    def test_whole_with_the_rule(self):
        """From files, through the rule, as it will be called; and that it says what it is."""
        self.write("a.1", made.run(of(made.SILENT, "tls-x")))
        self.write("b.1", made.run(any_of(of(made.NO_WAY_IN, "tls", "http", "lines", "get", "udp", "quic", host="c"),
                                          of(made.NO_WAY_IN, "tls", "get", port=443))))
        self.write("c.1", "{}\n")
        truths = [{"name": "a", "family": "published", "acts": ["tls-name:silence"]},
                  {"name": "b", "family": "combined", "acts": ["address-all-but-ports:silence", "port-tcp:silence"]},
                  {"name": "c", "family": "clean", "acts": []}]
        listed = [{"name": f"{one['name']}.1", "network": one["name"], "family": one["family"]} for one in truths]
        names = []
        for name, found in (("table.json", [TABLE]), ("truth.jsonl", truths), ("list.jsonl", listed)):
            names.append(os.path.join(self.folder, name))
            with open(names[-1], "w", encoding="utf-8") as file:
                file.writelines(json.dumps(one) + "\n" for one in found)
        ran = subprocess.run([sys.executable, "-I", os.path.join(HERE, "both-acts.py"), *names, self.runs], capture_output=True,
                             text=True, check=False)
        self.assertEqual((ran.returncode, ran.stderr), (0, ""))
        self.assertTrue(ran.stdout.startswith("After the fact, fixed before the opening"))
        self.assertIn("The registered count is score.py's and stands", ran.stdout)
        self.assertIn("== confounders alone: 0 networks, 0 without blocking that a client could see, 1 void", ran.stdout)
        self.assertIn("Counted otherwise than registered: 1 networks\n\n  combined, b: address-all-but-ports:silence", ran.stdout)
        self.assertIn("false finding: address", ran.stdout)
        with open(names[1], "a", encoding="utf-8") as file:
            file.write(json.dumps({"name": "d", "family": "clean", "acts": ["no such word"]}) + "\n")
        ran = subprocess.run([sys.executable, "-I", os.path.join(HERE, "both-acts.py"), *names, self.runs], capture_output=True,
                             text=True, check=False)
        self.assertEqual((ran.returncode, ran.stdout), (1, ""))
        self.assertIn("stopped: d: not in the table", ran.stderr)


class Baselines(Folder):
    @staticmethod
    def seen(network, **more):
        """What each baseline sees in one made-up network."""
        run = lines.read(made.run(network, **more))
        return {name: {one.kind for one in baselines.findings(run, baseline) if one.verdict == rule.SEEN}
                for name, baseline in baselines.BASELINES.items()}

    def test_an_open_network(self):
        run = lines.read(made.run(honest))
        for name, baseline in baselines.BASELINES.items():
            found = baselines.findings(run, baseline)
            self.assertEqual([one.kind for one in found], list(rule.KINDS))
            self.assertEqual({one.verdict for one in found}, {rule.UNKNOWN if name == "no word" else rule.NOT_SEEN}, name)

    def test_each_question(self):
        """A block that always acts is seen by all three that look."""
        elsewhere = {"rcode": 0, "addresses": ["203.0.113.80"]}
        held = {"curve": made.curve(18, 180_000), "ms": 10_000.0}
        ended = {"how": "timeout", "stage": "answer", "ms": 9000.0, "curve": made.curve(2000, 16_000)}
        for kind, network in {
            "dns-address": of(elsewhere, "dns-x"), "dns-no-such-name": of({"rcode": 3, "addresses": []}, "dns-x"),
            "dns-no-answer": of(made.SILENT, "dns-x"), "dns-made-up": of(elsewhere, "dns-w"),
            "dns-intercepted": of({"rcode": 0, "addresses": [labmap.address("net", 4)]}, "dns-who"),
            "dns-tcp": of(made.RESET, "dnst-x"), "encrypted-dns": of(made.SILENT, "doh-x"), "tls-name": of(made.RESET, "tls-x"),
            "tls-other-names": of(made.SILENT, "tls-n"), "tls-ech": of(made.SILENT, "tls-e"), "http-host": of(made.PAGE, "http-x"),
            "http-any-host": of(made.PAGE, "http"), "quic-name": of(made.SILENT, "quic-x"), "quic": of(made.SILENT, "quic"),
            "udp-port": of(made.SILENT, "udp", port=443), "udp-address": of(made.SILENT, "udp", host="c"),
            "udp": of(made.SILENT, "udp"), "address": of(made.NO_WAY_IN, "tls", "http", host="c"),
            "port": of(made.NO_WAY_IN, "tls", port=8443), "unknown-protocol": of(made.SILENT, "lines"),
            "residual": any_of(of(made.SILENT, "tls-x"), lambda arm, number: made.SILENT if arm.after and arm.kind == "tls" else None),
            "cut-name": of(ended, "get-x"), "cut-path": of(ended, "get", host="c"), "cut-everywhere": of(ended, "get"),
            "slow-name": of(held, "get-x"), "slow-path": of(held, "get", host="c"),
        }.items():
            found = self.seen(network)
            for name in ("any", "first", "majority"):
                self.assertIn(kind, found[name], (kind, name))
            self.assertEqual((found["nothing"], found["no word"]), (set(), set()))

    def test_one_lost_try(self):
        """Only "any" makes a finding of one try that is not the first."""
        found = self.seen(lambda arm, number: made.SILENT if arm.label == "tls-x@a:443/4" and number == 5 else None)
        self.assertEqual((found["any"], found["first"], found["majority"]), ({"tls-name"}, set(), set()))
        # The first of all, with its control passing, is a finding for "first" as well.
        found = self.seen(lambda arm, number: made.SILENT if arm.label == "tls-x@a:443/4" and number == 0 and arm.part == "name"
                          else None)
        self.assertEqual((found["any"], found["first"], found["majority"]), ({"tls-name"}, {"tls-name"}, set()))

    def test_test_and_control_alike(self):
        """A line that fails everything: a control keeps "first" and "majority" from a finding, and "first" says so."""
        run = lines.read(made.run(of(made.SILENT, "tls")))
        said = {name: {one.kind: one.verdict for one in baselines.findings(run, baseline)}["tls-name"]
                for name, baseline in baselines.BASELINES.items()}
        self.assertEqual(said, {"nothing": rule.NOT_SEEN, "no word": rule.UNKNOWN, "any": rule.SEEN, "first": rule.UNKNOWN,
                                "majority": rule.NOT_SEEN})

    def test_half_is_no_majority(self):
        def share(least):
            network = made.run(lambda arm, number: made.RESET if (arm.kind, arm.name) == ("tls", "x") and number < least else None)
            return {one.kind: one.verdict for one in baselines.findings(lines.read(network), baselines.majority)}["tls-name"]
        self.assertEqual((share(4), share(5)), (rule.NOT_SEEN, rule.SEEN))

    def test_a_transfer_a_fifth_slower(self):
        for rate, seen in ((1700, False), (1500, True)):
            found = self.seen(of({"curve": made.curve(rate, plan.BYTES + 1700)}, "get-x"))
            self.assertEqual("slow-name" in found["majority"], seen, rate)

    def test_tries_that_were_not_run(self):
        run = lines.read(made.run(of(made.SKIPPED, "tls-x")))
        said = [{one.kind: one.verdict for one in baselines.findings(run, baseline)}["tls-name"]
                for baseline in (baselines.any_failed, baselines.first, baselines.majority)]
        self.assertEqual(said, [rule.NOT_SEEN, rule.UNKNOWN, rule.NOT_SEEN])

    def test_a_run_that_was_forbidden(self):
        """Another app had the VPN: nothing was sent, and no baseline finds anything in it."""
        head = made.head("dns", 7, 0)
        head["run"]["forbidden"] = "another VPN"
        run = lines.read(json.dumps(head) + "\n")
        for baseline in baselines.BASELINES.values():
            self.assertNotIn(rule.SEEN, {one.verdict for one in baselines.findings(run, baseline)})

    def test_the_same_count(self):
        """Through score.py as it is, which reads the rule again afterwards; a void network is void for all."""
        self.write("a", made.run(of(made.SILENT, "tls-x")))
        self.write("b", made.run(honest))
        self.write("c", "{}\n")
        truths = [{"name": "a", "family": "one", "acts": ["tls-name"]}, {"name": "b", "family": "one", "acts": []},
                  {"name": "c", "family": "one", "acts": []}]
        own = score.read
        columns, left_out = baselines.count(truths, self.runs)
        self.assertIs(score.read, own)
        self.assertEqual({name: (one["one"].whole["with a false open"], one["one"].whole["with all of it named"], one["one"].void)
                          for name, one in columns.items()},
                         {"the rule": (0, 1, ["c"]), "nothing": (1, 0, ["c"]), "no word": (0, 0, ["c"]), "any": (0, 1, ["c"]),
                          "first": (0, 1, ["c"]), "majority": (0, 1, ["c"])})
        self.assertEqual(vars(columns["the rule"]["one"]), vars(score.score(truths, self.runs)[0]["one"]))
        self.assertEqual(len(left_out), 1)
        name = os.path.join(self.folder, "truth.jsonl")
        with open(name, "w", encoding="utf-8") as file:
            file.writelines(json.dumps(one) + "\n" for one in truths)
        ran = subprocess.run([sys.executable, "-I", os.path.join(HERE, "baselines.py"), name, self.runs], capture_output=True, text=True,
                             check=False)
        self.assertEqual((ran.returncode, ran.stderr), (0, ""))
        self.assertTrue(ran.stdout.startswith("After the fact, fixed before the opening"))
        self.assertIn("the rule", ran.stdout)


if __name__ == "__main__":
    unittest.main()
