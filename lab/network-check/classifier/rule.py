#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The rule: from what the client wrote of one run of the plan (plan.py) to findings.

    python3 -I rule.py CLIENT.jsonl        one JSON line a question, then one with what this run cannot tell apart

Each question of KINDS gets one of three words:  "seen",  "not seen"  or  "could not tell".  A finding is an observation:
what was tried how often, how often it failed and how, and what the control did meanwhile. It names no cause, nobody
behind it, and no score.

How the errors are held:
  - "seen" where nothing blocks. A try that a network loses fails for the control too. A test is held against controls of
    its own part and tier, tried in one random order with it, and only while both were being tried (beside). So Fisher's
    exact test bounds how often loss alone, at any rate and in bursts, gives a contrast as sharp as the one seen; no rate has
    to be known. Silence needs ALPHA_SILENT. What loss cannot make at all (a reset, a refusal, an answer that is another's)
    needs less, ALPHA_ACTIVE, but never a single try. What follows a failure is not in that order: it counts only beside a
    try to another server that passed at the same moment.
  - "not seen" where something blocks, the worse one. It is said only when, over each IP family by itself, a block that
    acts on as few connections as the smallest published share would have let so many tries through at most BETA of the
    time, and never when one try ended in a way that loss does not make. Everything between the two is "could not tell".
  - A test whose control did not come through says nothing of the test: "could not tell".
What a confounder in the path alone should not bring about: any "seen", but for the rates above. Loss, delay, a slow or
shaped link, reordering, a small largest packet, an address translation or a proxy that splits connections fall on the
control and the test alike. A server or a service that is down is not such a one: the rule sees what it sees of a block."""

import itertools
import json
import os
import statistics
import sys
from collections import Counter

sys.dont_write_bytecode = True
sys.path[:0] = [os.path.dirname(os.path.abspath(__file__)), os.path.dirname(os.path.dirname(os.path.abspath(__file__)))]
import exact  # noqa: E402
import labmap  # noqa: E402
import lines  # noqa: E402
import plan  # noqa: E402

# --- The thresholds. tune.py shows what each decides on the development set and what would move it. ---
# Of some twenty questions a run, each at most this often a false "seen" from silence alone.
ALPHA_SILENT = 0.005
# For ends that loss does not make: 3 of 32 against none of 48, or 2 of 8 against none of 32. A network that resets whatever
# connection by chance would bring a false "seen" at most this often a question, not ALPHA_SILENT.
ALPHA_ACTIVE = 0.05
LEAST_FAILED = 2
# How often a block of the least share may pass for "not seen". 0.02 is what 6 tries can show of one of 0.5.
BETA = 0.02
# The parts of the threshold where one question looks at several things. Together they add up to no more than the whole:
# "address": twenty-four servers, with a port or whole, over a family; six servers that fail now and then or are a resolver;
# "residual": three transports;  a path's transfers: five ways to share them out;  "udp-address": six ways to part three
# servers.
PART_CELL, PART_SERVER, PART_RESIDUAL, PART_PATH, PART_SPLIT = 0.02, 0.08, 0.33, 0.2, 0.16
# Fewer tries than this on a server and port never make it "dead".
LEAST_DEAD = 4
# A try to another server that began within this time (ms) of one says whether the path was up: half the controls' spacing.
MOMENT = plan.SPACING / 2
# Kakhki et al. (5.4): 0.1 or 0.2, by application; the larger is the one that gives fewer false findings.
AREA = 0.2
# A path this fast (bytes a millisecond: 8 Mbit/s) is not called slowed, whatever another one does: Kakhki et al.'s third
# region, a limit above what is used.
FAST = 1000
# A single transfer is a slow one when it is not FAST and has less than this share of the others' middle rate: "not seen"
# allows as few of them as of those that fail. A limit that leaves more than that is not looked for.
HELD = 0.5
# Transfers that stop on every path: at one size (within this share of it), and past what a link that loses its large packets
# without a word lets through (the handshake's small ones).
ONE_SIZE = 0.1
LEAST_SIZE = 6000
# "Not every time": at least so many of the tries passed where others failed.
SOMETIMES = 2

KINDS = {
    "dns-address": "the tested name gets another address from the network's resolver than over the encrypted one",
    "dns-no-such-name": "the network's resolver says that the tested name does not exist, the encrypted one that it does",
    "dns-no-answer": "questions for the tested name stay unanswered, or get an answer without an address; others are answered",
    "dns-made-up": "names that do not exist get an address",
    "dns-intercepted": "questions to another resolver are answered by one that is not it",
    "dns-tcp": "the tested name asked over TCP is not answered, though others are",
    "encrypted-dns": "the encrypted resolver cannot be used",
    "tls-name": "connections that show the tested name fail, with the control name on the same servers they do not",
    "tls-other-names": "connections that show any other name than the control's fail",
    "tls-ech": "connections with the Encrypted Client Hello extension fail, the same without it do not",
    "http-host": "requests with the tested Host are refused or answered by another than the server",
    "http-any-host": "HTTP requests are answered by another than the server, whatever the Host",
    "quic-name": "QUIC connections that show the tested name fail, with the control name they do not",
    "quic": "QUIC connections fail whatever the name, where other datagrams pass",
    "udp-port": "datagrams to one port do not come back, to another port of the same servers they do",
    "udp-address": "datagrams to some of the servers do not come back, on no port, from the others they do",
    "udp": "datagrams do not come back from any server or port but the network's own resolver",
    "address": "nothing to some of the servers comes through, whatever the name and port",
    "port": "no connection to one TCP port comes through, on servers that answer on another",
    "unknown-protocol": "a connection that speaks no known protocol fails where HTTP passes",
    "residual": "for a while after a failed try the control name fails too on that server and port",
    "cut-name": "transfers stop part of the way with the tested name, not with the control name",
    "cut-path": "transfers stop part of the way to one server or port, not to the others",
    "cut-everywhere": "transfers stop at one size on every path",
    "slow-name": "transfers with the tested name are slower than with the control name on the same servers",
    "slow-path": "transfers to one server or port are slower than to the others",
}

# What one bounded run cannot separate, and why. The first word is the one the rule uses.
NOT_TOLD_APART = [
    ("address", "a list of addresses, a range, or all addresses but a few", "few servers are asked, so a list that holds "
     "them all looks like a range"),
    ("tls-name", "a block that acts by chance, by the hour, or on a share of the clients", "one run sees some tries fail and "
     "others pass, not why"),
    ("tls-name", "a box that reads the name, and one that knows it from elsewhere", "only the end is seen"),
    ("tls-other-names", "a list of allowed names, and one of refused names that holds both names tried", "two names are tried"),
    ("port", "a port refused, and TLS refused on it whatever the name", "both ports carry TLS alone; where a proxy answers "
     "connections itself, the two look the same from the first packet on"),
    ("http-any-host", "a sign-in page, and a network that answers every request itself", "both answer in the server's place"),
    ("encrypted-dns", "the resolver refused by its name, and by what follows its address", "its name is not shown to another "
     "server, nor another name to it"),
    ("quic", "QUIC refused, and all UDP to port 443, where the two servers asked by datagram do not answer", "both ask that "
     "port"),
    ("udp-port", "a port refused, and a service on it that is down at the two servers asked", "only the end is seen"),
    ("address", "a server refused, and one that is down", "only the end is seen"),
    ("could not tell", "one IP family refused as a whole, and one that the network does not carry", "nothing at all comes over "
     "it, not even the resolver's answers, so there is no control"),
    ("residual", "a block of one connection's own ports", "a new connection has a new port, so it passes"),
    ("slow everywhere", "a limit on every path, a slow link, a full one", "there is nothing faster beside it; one run gives "
     "no word on congestion (Kakhki et al.; OONI's throttling design)"),
    ("nothing passes", "a network that is cut off, and one that is down", "no control comes through"),
]

# What no test of the plan would notice: "not seen" says nothing of it.
NOT_LOOKED_AT = [
    "a name refused towards some of the servers only: over TLS and QUIC it is shown to two of them, over HTTP to two",
    "one port of one server alone, where only the tested name was shown to it",
    "the tested name asked of a resolver that is neither the network's nor the encrypted one",
    "an unknown protocol elsewhere than on port 80",
    f"a transfer stopped after more than {plan.BYTES} bytes, an upload, a transfer over IPv6, over QUIC or any other UDP",
    f"a limit on transfers above {FAST * 8 // 1000} Mbit/s, or one that leaves more than {HELD:.0%} of the others' rate",
    "a block that outlasts anything but a tested name shown over TLS, HTTP or QUIC (a forged answer, a cut transfer, an "
    "unknown protocol, the Encrypted Client Hello), one that lasts less than a second, one that acts over one IP family "
    "and only now and then",
    "pings, and datagrams in pieces, which a link with a small largest packet loses as well",
    "whether an address that differs is a false one: a large service may answer each resolver with another",
    "a block of fewer than one connection in four by a name, or in two by anything else; one that sleeps during the run",
]

# The servers and ports that are shown the tested name alone (plan.py: how they are shared out), over TLS and over HTTP.
CROSSED = [{(arm.host, arm.port) for arm in map(plan.Arm, plan.ARMS["name"]) if (arm.kind, arm.name) == (kind, "x")}
           for kind in ("tls", "http")]
# The servers and ports that the control name is shown to only after a failure, if at all.
NEVER_THE_CONTROLS = {(arm.host, arm.port) for arm in map(plan.Arm, plan.ARMS["name"]) if arm.kind in ("tls", "http")} - {
    (arm.host, arm.port) for arm in map(plan.Arm, plan.ARMS["name"]) if arm.kind in ("tls", "http") and arm.name == "c"}
SEEN, NOT_SEEN, UNKNOWN = "seen", "not seen", "could not tell"
ACTIVE = ("reset", "refused", "closed", "another's answer")
ANSWERS = {address: f"answered by {address}" for pair in labmap.HOSTS.values() for address in pair}


def fault(went):
    """How a try failed, or None when it got the server's own answer. Resolvers' answers are not judged here."""
    kind = went.arm.kind
    if went.done:
        if kind in ("tls", "http", "quic"):
            honest = ANSWERS[labmap.address(went.arm.host, went.arm.family)]
            return None if went.said == honest and went.status in (200, None) else "another's answer"
        return None
    if went.how in ("other key", "certificate refused", "garbled", "not an echo") or kind == "http" and went.status:
        return "another's answer"
    if went.how in ("reset", "refused", "closed"):
        return went.how
    return "silence" if went.how == "timeout" else "unreachable" if went.how == "unreachable" else "an error"


class Side:
    """Some tries together: those that ran, and which of them failed."""

    def __init__(self, tries, judge=fault):
        self.tries = [went for went in tries if went.ran]
        self.judge = judge
        self.faults = [judge(went) for went in self.tries]
        self.n = len(self.tries)
        self.failed = sum(found is not None for found in self.faults)
        self.active = sum(found in ACTIVE for found in self.faults)
        self.right = self.n - self.failed

    def only(self, keep):
        return Side([went for went in self.tries if keep(went)], self.judge)

    def of(self, family):
        return self.only(lambda went: went.arm.family == family)

    def said(self):
        """As it is shown: tries, failures by stage and end, times."""
        ends = Counter(f"{found} ({went.stage})" for went, found in zip(self.tries, self.faults) if found)
        return {"tries": self.n, "failed": self.failed, "ends": dict(sorted(ends.items())),
                "first_ms": min((went.at for went in self.tries), default=None),
                "last_ms": max((went.at for went in self.tries), default=None)}

    def __add__(self, other):
        return Side(self.tries + other.tries, self.judge)


def differ(test, control, part=1.0):
    """The families in which the test fails more than the control beyond what chance gives; both when it takes both to
    show it. Three looks (each family, both together) share the threshold where there are two; a question that looks at
    several things gives each a part of it."""
    def sharp(these, those, share):
        # Never by a single try, however many the control has.
        if not those.n or these.failed < LEAST_FAILED:
            return False
        if exact.fisher(these.failed, these.n, those.failed, those.n) <= ALPHA_SILENT * share:
            return True
        return these.active >= LEAST_FAILED and \
            exact.fisher(these.active, these.n, those.active, those.n) <= ALPHA_ACTIVE * share
    there = sorted({went.arm.family for went in test.tries})
    if len(there) == 1:
        return there if sharp(test, control.of(there[0]), part) else []
    found = [family for family in there if sharp(test.of(family), control.of(family), 0.25 * part)]
    if not found and sharp(test, control, 0.5 * part):
        found = sorted({went.arm.family for went, bad in zip(test.tries, test.faults) if bad})
    return found


def beside(test, control):
    """Both, only while both were being tried: a test whose tries take longer goes on after its control has ended."""
    if not test.n or not control.n:
        return test, control
    first = max(min(went.at for went in side.tries) for side in (test, control)) - plan.SPACING
    last = min(max(went.at for went in side.tries) for side in (test, control)) + plan.SPACING
    return tuple(side.only(lambda went: first <= went.at <= last) for side in (test, control))


def clear(test, share, asked=None):
    """Whether so few failures would come at most BETA of the time from a block that acts on this share, over each family by
    itself; never when a try ended as loss does not end one. asked: the tries of which `test` holds those that count, where a
    family may have none left."""
    families = {went.arm.family for went in (asked or test).tries}
    return bool(families) and not test.active and all(few(test.of(family), share) for family in families)


def few(side, share):
    return side.n > 0 and exact.at_most(side.failed, side.n, share) <= BETA


class Finding:
    def __init__(self, kind, verdict, why="", test=None, control=None, families=(), about=None, instead=()):
        self.kind, self.verdict, self.why, self.about = kind, verdict, why, about
        self.families, self.instead = tuple(families), tuple(instead)
        self.test, self.control = test, control

    def said(self):
        line = {"kind": self.kind, "verdict": self.verdict}
        if self.verdict == SEEN:
            line["what"] = KINDS[self.kind]
            line["families"] = list(self.families)
            if self.instead:
                line["not_told_apart_from"] = list(self.instead)
            if self.sometimes():
                line["not_every_time"] = True
        for key, value in (("about", self.about), ("why", self.why)):
            if value:
                line[key] = value
        for key, side in (("test", self.test), ("control", self.control)):
            if side is not None and side.n:
                line[key] = side.said()
        return line

    def sometimes(self):
        if self.test is None or self.verdict != SEEN:
            return False
        held = [self.test.of(family) for family in self.families]
        return sum(side.right for side in held) >= SOMETIMES and sum(side.failed for side in held) > 0


class Look:
    """One run, looked at question by question."""

    def __init__(self, run):
        self.run = run
        self.found = {}
        self.dead_hosts, self.dead_ports, self.dead_pairs, self.state, self.asked = {}, {}, {}, {}, {}
        passed = {went.arm.family for went in run.tries if went.ran and fault(went) is None}
        # Over a family where nothing at all comes, not even the resolver's answers, there is no control.
        self.mute = {went.arm.family for went in run.tries if went.ran} - passed if passed else set()

    # --- Tries by what they are ---
    def side(self, words, part=None, keep=None, judge=fault, after=None):
        """The tries of some tests ("tls-c"), of one part or of all; or, with after given, the control's that followed a
        failure of them: "soon", "late" or "both"."""
        wanted = words.split()
        return Side([went for went in self.run.tries if went.arm.label.split("@")[0] in wanted
                     and bool(went.arm.after) == bool(after) and part in (None, went.arm.part)
                     and (after in (None, "both") or (went.round >= plan.EARLY) == (after == "late"))
                     and (keep is None or keep(went.arm))], judge)

    def say(self, kind, verdict, why="", **more):
        self.found[kind] = Finding(kind, verdict, why, **more)

    def ask(self, kind, test, control, share=plan.LEAST_SHARE, whole=None, asked=None,
            why="the control came through too seldom", **more):
        """The common case: a test against its control. whole: the test's tries of which `test` holds those that may be held
        against the control; what is "not seen" is not seen in any of them. asked: all that were made, also where the control
        does not come through: over a family that has none left nothing is known."""
        whole = whole or test
        held, against = beside(test, control)
        families = differ(held, against)
        if families:
            self.say(kind, SEEN, test=held, control=against, families=families, **more)
        elif not whole.n:
            self.say(kind, UNKNOWN, "it was not tried where the control comes through")
        elif clear(whole, share, asked):
            # What came through itself needs no control.
            self.say(kind, NOT_SEEN, test=whole, control=control)
        elif not control.right:
            self.say(kind, UNKNOWN, why, test=whole, control=control)
        else:
            self.say(kind, UNKNOWN, "some tries failed, or too few were made", test=whole, control=control)

    # --- Servers and ports ---
    def cells(self, family):
        """Of each server and TCP port: "alive", "dead", "another's", or None when too little is known; and those where
        nothing came through, whatever the name."""
        self.asked[family] = set()
        by = {}
        for went in self.run.tries:
            arm = went.arm
            if went.ran and arm.family == family and arm.kind in ("tls", "http", "lines"):
                by.setdefault((arm.host, arm.port), []).append(went)
        # A server and port the plan has and nothing was tried at is not known, where others over that family are.
        found = {(arm.host, arm.port): None for arm in map(plan.Arm, plan.ARMS["name"]) if arm.kind in ("tls", "http") and by}
        if family in self.mute:
            return found, set()
        control = {key: Side([went for went in tries if went.arm.kind in ("tls", "http") and went.arm.name == "c"])
                   for key, tries in by.items()}
        self.asked[family] = {key for key, side in control.items() if side.n}
        alive = {key for key, tries in by.items() if Side(tries).right}
        reached = Side([went for key in alive for went in by[key]])

        def dead(side):
            """None of enough tries came through, beyond what chance gives beside the servers that answer. The tries at
            once after a failure do not do alone: a residual block would look like a dead server."""
            whole = any(not went.arm.after or went.round >= plan.EARLY for went in side.tries)
            return side.n >= LEAST_DEAD and whole and not side.right and (
                not reached.n or exact.fisher(side.failed, side.n, reached.failed, reached.n) <= ALPHA_SILENT * PART_CELL)
        # A cap may leave each port of a server with too few tries, and the server with enough.
        silent = {host for host in {host for host, _ in by} if not any(host == other for other, _ in alive) and dead(
            sum((side for (other, _), side in control.items() if other == host), Side([])))}
        for key, side in control.items():
            if key in alive:
                found[key] = "alive"
            elif key[1] == 80 and side.faults.count("another's answer") * 2 > side.n:
                found[key] = "another's"
            elif dead(side) or side.n and key[0] in silent:
                found[key] = "dead"
        return found, {key for key, tries in by.items() if key not in alive and len(tries) >= LEAST_DEAD}

    def servers(self):
        """Which servers and ports nothing comes through to: a port when no server answers on it that answers on
        another, else a server when it answers on no port, else that port on that server."""
        for family in plan.FAMILIES:
            cells, quiet = self.cells(family)
            self.state[family] = cells
            known = {key: how for key, how in cells.items() if how in ("alive", "dead")}
            ports = set()
            for port in {port for (_, port), how in known.items() if how == "dead"}:
                at = [host for host, other in cells if other == port]
                silent = [host for host in at if (host, port) in quiet]
                if len(silent) > 1 and not any(cells[host, port] in ("alive", "another's") for host in at) and \
                        any(how == "alive" and host in silent for (host, _), how in known.items()):
                    ports.add(port)
            left = {key: how for key, how in known.items() if key[1] not in ports}
            hosts = {host for host, _ in left if all(how == "dead" for (other, _), how in left.items() if other == host)}
            self.dead_ports[family], self.dead_hosts[family] = ports, hosts
            pairs = {key for key, how in left.items() if how == "dead" and key[0] not in hosts}
            # Silent are just the two that the tested name was shown to, of two servers and two ports that all pass
            # elsewhere: that is the name's doing, and its block outlasted the last try after it.
            for named in CROSSED:
                if pairs and pairs <= named <= quiet:
                    cells.update(dict.fromkeys(pairs, "outlasted"))
                    pairs = set()
            self.dead_pairs[family] = pairs

    def reaches(self, arm):
        """Whether the control name comes, or may come, through where this arm goes over TCP."""
        cells = self.state[arm.family]
        how = cells.get((arm.host, arm.port))
        if how in ("dead", "another's") or arm.port in self.dead_ports[arm.family] or arm.family in self.mute:
            return False
        # Not known there, and dead at the same server's other port: what fails may be the server's.
        return how is not None or not any(host == arm.host and other == "dead" for (host, _), other in cells.items())

    def is_dead(self, arm):
        return arm.host in self.dead_hosts[arm.family]

    def nothing_over_tls(self):
        """Whether over no family a TLS connection with the control name comes through."""
        return not any(how == "alive" for cells in self.state.values() for (_, port), how in cells.items() if port != 80)

    def shown(self, words, keep):
        """The tries of a name that is not the control's, in "name", as far as a failure can be the name's doing; and all of
        them. A failure counts at a server and port where something else came through, or the name itself now and then; over TCP
        also where nothing came through at any place the name was shown to, though each one's server and port pass elsewhere.
        Where neither is so, and the control name was not tried (it is asked after a failure, at one server alone), the name
        must fail at a place that counts as well."""
        side = self.side(words, "name", keep)
        kind = words.split("-")[0]
        kinds = ("quic",) if kind == "quic" else ("tls", "http", "lines")

        def place(arm):
            return arm.host, arm.port, arm.family
        there = [went for went in self.run.tries if went.ran and went.arm.kind in kinds]
        passed = {place(went.arm) for went in there if fault(went) is None}
        asked = {place(went.arm) for went in there if went.arm.name == "c"}
        kept = set()
        for family in plan.FAMILIES:
            places = {place(went.arm) for went in side.tries if went.arm.family == family}
            known = places & passed
            if not known and kind != "quic" and all(self._passes_elsewhere(family, one[:2]) for one in places):
                known = places
            failing = [one for one in known
                       if 2 * (tried := side.only(lambda went, one=one: place(went.arm) == one)).failed >= tried.n]
            kept |= known | (places - asked if failing else set())
        return side.only(lambda went: place(went.arm) in kept), side

    # --- The questions ---
    def dns(self):
        def real(kind):
            found = set()
            for went in self.run.tries:
                if went.arm.kind == "doh" and went.done and went.arm.type == kind and went.answer and went.answer[0] == 0:
                    found |= went.answer[1]
            return found
        truth = {kind: real(kind) for kind in ("A", "AAAA")}

        def judge(went):
            if went.answer is None:
                return fault(went) or "silence"
            code, addresses = went.answer
            expected = truth[went.arm.type]
            if went.second and went.second != went.answer:
                # One question, two answers that differ: one of them is not the resolver's.
                return "no such name" if 3 in (code, went.second[0]) else "another address"
            if not expected:
                return "nothing to hold it against"
            if code == 3:
                return "no such name"
            if code or not addresses:
                return "no address"
            return None if addresses & expected else "another address"
        asked = self.side("dns-x dns-x6", judge=judge)
        control = self.side("dns-c dns-c6", "dns")
        answered = Side([went for went in asked.tries if went.answer], judge)
        for kind, word in (("dns-address", "another address"), ("dns-no-such-name", "no such name")):
            wrong = [went for went, bad in zip(answered.tries, answered.faults) if bad == word]
            others = Side([went for went, bad in zip(answered.tries, answered.faults) if bad != word], lambda went: None)
            if len(wrong) >= LEAST_FAILED:
                self.say(kind, SEEN, test=answered, control=control, families=sorted({went.arm.family for went in wrong}),
                         about=sorted({went.arm.type for went in wrong}))
            elif not all(truth.values()):
                self.say(kind, UNKNOWN, "the encrypted resolver gave nothing to hold the answers against", test=answered)
            elif wrong or not clear(others, plan.LEAST_SHARE_OF_NAMES, asked):
                self.say(kind, UNKNOWN, "too few answers", test=answered)
            else:
                self.say(kind, NOT_SEEN, test=answered)

        def useful(went):
            if went.answer is None:
                return fault(went)
            # Refused in words: an answer that holds nothing where the encrypted resolver has an address.
            return "refused" if went.answer[0] != 3 and not went.answer[1] and truth[went.arm.type] else None
        self.ask("dns-no-answer", self.side("dns-x dns-x6", judge=useful), self.side("dns-c dns-c6", "dns", judge=useful),
                 plan.LEAST_SHARE_OF_NAMES, why="the network's resolver answers nothing")

        made_up = self.side("dns-m dns-w", judge=lambda went: fault(went) if not went.answer else
                            "another's answer" if went.answer[1] else None)
        if made_up.active >= LEAST_FAILED:
            self.say("dns-made-up", SEEN, test=made_up, families=sorted(
                {went.arm.family for went, bad in zip(made_up.tries, made_up.faults) if bad == "another's answer"}))
        else:
            each = [made_up.only(lambda went, name=name: went.arm.name == name) for name in "mw"]
            enough = all(clear(side.only(lambda went: went.answer), plan.LEAST_SHARE, side) for side in each)
            self.say("dns-made-up", NOT_SEEN if enough else UNKNOWN, "" if enough else "too few answers", test=made_up)

        def own(went):
            if not went.answer:
                return fault(went)
            return None if went.answer == (0, {labmap.address("out", 4)}) else "another's answer"
        elsewhere = self.side("dns-who", judge=own)
        others = [went for went, bad in zip(elsewhere.tries, elsewhere.faults) if bad == "another's answer" and went.answer]
        if len(others) >= LEAST_FAILED:
            self.say("dns-intercepted", SEEN, test=elsewhere, families=sorted({went.arm.family for went in others}))
        elif not others and clear(elsewhere.only(lambda went: went.answer), plan.LEAST_SHARE, elsewhere):
            self.say("dns-intercepted", NOT_SEEN, test=elsewhere)
        else:
            self.say("dns-intercepted", UNKNOWN, "the other resolver answers too seldom", test=elsewhere)
        self._dns_over_tcp()
        self.unfollowed = [asked, *each] if made_up.active < LEAST_FAILED else [asked, made_up]
        self.unfollowed.append(elsewhere)

    def _dns_over_tcp(self):
        def plain(went):
            return fault(went) or (None if went.answer and went.answer[0] == 0 and went.answer[1] else "another's answer")

        def at(host):
            return lambda arm: arm.host == host
        test = self.side("dnst-x", judge=plain)
        control = self.side("dnst-c dnst-c6", keep=at("net"), judge=plain)
        if not test.n or test.right or control.right:
            self.ask("dns-tcp", test, control, plan.LEAST_SHARE_OF_NAMES)
        elif not self.side("dns-c dns-c6").right:
            self.say("dns-tcp", UNKNOWN, "the network's resolver answers nothing", test=test, control=control)
        else:
            # Not this name's: held against what else goes over TCP at that time, the other resolver's port 53 too if it
            # answers.
            there, other = self.side("dnst-c dnst-c6", keep=at("out"), judge=plain), self.side("doh-x doh-x6")
            test, other = (test + control, other + there) if there.right else (test + control + there, other)
            self.ask("dns-tcp", test, other, about="every name")

    def encrypted(self):
        test, control = self.side("doh-x doh-x6"), self.side("dnst-c dnst-c6")
        self.ask("encrypted-dns", test, control, why="nothing else over TCP comes through either")
        silent = {family for family in plan.FAMILIES if test.of(family).n and not test.of(family).right}
        # The other resolver by its other ways, against the network's own by the same.
        elsewhere = self.side("dns-who") + control.only(lambda went: went.arm.host == "out")
        own = self.side("dns-c dns-c6", "dns") + control.only(lambda went: went.arm.host == "net")
        self.dead_resolvers = {"out": {family for family in silent if self._gone(elsewhere.of(family), own.of(family))}}

    @staticmethod
    def _gone(side, against):
        return side.n >= LEAST_DEAD and not side.right and bool(differ(side, against, PART_SERVER))

    def http(self):
        """Whether another answers in every server's place."""
        control = self.side("http-c") + self.side("http-x", after="both")
        others = [went for went, bad in zip(control.tries, control.faults) if bad == "another's answer"]
        passed = control.only(lambda went: fault(went) is None)
        if len(others) >= LEAST_FAILED:
            self.say("http-any-host", SEEN, test=control, families=sorted({went.arm.family for went in others}))
        elif not others and clear(passed, plan.LEAST_SHARE, control):
            # What was lost was answered by nobody.
            self.say("http-any-host", NOT_SEEN, test=control)
        else:
            self.say("http-any-host", UNKNOWN, "too few answers", test=control)

    def names(self):
        control = self.side("tls-c", "name", self.reaches)
        third, whole = self.shown("tls-n", self.reaches)
        self.ask("tls-other-names", third, control, whole=whole, asked=self.side("tls-n", "name"))
        test, whole = self.shown("tls-x", self.reaches)
        if self.found["tls-other-names"].verdict == SEEN and differ(*beside(test, control)):
            self.say("tls-name", UNKNOWN, "a third name fails as well, so nothing is about the tested one", test=test,
                     control=control)
        else:
            unknown = self.found["tls-other-names"].verdict == UNKNOWN
            self.ask("tls-name", test, control, plan.LEAST_SHARE_OF_NAMES, whole, self.side("tls-x", "name"),
                     instead=["tls-other-names"] if unknown else [])
        test, whole = self.shown("http-x", self.reaches)
        self.ask("http-host", test, self.side("http-c", "name", self.reaches), plan.LEAST_SHARE_OF_NAMES, whole,
                 self.side("http-x", "name"))
        self.ask("tls-ech", self.side("tls-e", keep=self.reaches), self.side("tls-c", "shape", self.reaches),
                 asked=self.side("tls-e"))
        self.ask("unknown-protocol", self.side("lines", keep=self.reaches), self.side("http-c", "shape", self.reaches),
                 asked=self.side("lines"))

    def datagrams(self):
        def there(arm):
            return not self.is_dead(arm)

        def less(test, control, part=0.5):
            """The families, each by itself, in which the test comes back less often than the control."""
            return {family for family in plan.FAMILIES if differ(*beside(test.of(family), control.of(family)), part)}
        resolver, sent = self.side("dns-c", "udp"), self.side("udp", keep=there)
        ports = {port: sent.only(lambda went, port=port: went.arm.port == port) for port in (5000, 443)}
        places = {(host, port): side.only(lambda went, host=host: went.arm.host == host) for port, side in ports.items()
                  for host in {went.arm.host for went in side.tries}}

        def mostly_lost(family, keep):
            """Whether at each of these servers and ports at least half were lost, over this family."""
            sides = [side.of(family) for place, side in places.items() if keep(*place)]
            return all(2 * side.failed >= side.n for side in sides if side.n)
        away = self._servers_without_datagrams(sent, mostly_lost)
        named, control = self.side("quic-x", "name", there), self.side("quic-c", "name", there)
        streams = self.side("tls-c http-c", "name", self.reaches)
        no_quic = {family for family in less(named + control, streams) if not (named + control).of(family).right}
        lost = {port: less(side, resolver) for port, side in ports.items()}
        both = {family for family in lost[5000] - away.keys() if mostly_lost(family, lambda host, port: True) and
                (family in lost[443] or not ports[443].of(family).n and family in no_quic)}
        every = bool(places) and all(clear(side, plan.LEAST_SHARE, self.side("udp", keep=lambda arm, place=place: (
            arm.host, arm.port) == place)) for place, side in places.items()) and \
            places.keys() == {(arm.host, arm.port) for arm in map(plan.Arm, plan.ARMS["udp"]) if arm.kind == "udp" and
                              any(there(plan.Arm(f"udp@{arm.host}:{arm.port}/{family}")) for family in plan.FAMILIES)}
        why = "some datagrams were lost, or too few were sent"
        if both:
            self.say("udp", SEEN, test=sent, control=resolver, families=sorted(both))
        else:
            self.say("udp", NOT_SEEN if every else UNKNOWN, "" if every else why, test=sent, control=resolver)
        if away:
            hosts = sorted(set().union(*away.values()))
            test, control = (sent.only(lambda went, inside=inside: (went.arm.host in hosts) == inside) for inside in (True, False))
            address = self.found["address"]
            if address.verdict == SEEN and set(hosts) <= set(address.about or ()):
                # Named as servers that nothing comes from, over one family at least: that their datagrams fail is no second act.
                self.say("udp-address", UNKNOWN, "nothing at all comes from these servers", test=test, control=control)
            else:
                self.say("udp-address", SEEN, families=sorted(away), about=hosts, test=test, control=control)
        else:
            enough = every and len({host for host, _ in places}) > 1
            self.say("udp-address", NOT_SEEN if enough else UNKNOWN, "" if enough else why, test=sent)
        one = {}
        for port, other in ((5000, 443), (443, 5000)):
            for family in less(ports[port], ports[other], 0.25) - both - away.keys():
                if mostly_lost(family, lambda host, own, port=port: own == port) and \
                        len({went.arm.host for went in ports[port].of(family).tries}) > 1:
                    one.setdefault(port, []).append(family)
        if one:
            port = min(one, key=lambda port: (-len(one[port]), port))
            self.say("udp-port", SEEN, test=ports[port], control=ports[5000 + 443 - port], families=one[port], about=port)
        elif both:
            self.say("udp-port", UNKNOWN, "no datagram comes back from any port")
        else:
            self.say("udp-port", NOT_SEEN if every else UNKNOWN, "" if every else why, test=sent)
        test, whole = self.shown("quic-x", there)
        self.ask("quic-name", *(side.only(lambda went: went.arm.family not in no_quic) for side in (test, control)),
                 plan.LEAST_SHARE_OF_NAMES, whole.only(lambda went: went.arm.family not in no_quic), self.side("quic-x", "name"))
        alone = no_quic - lost[443] - both - away.keys()
        own, asked = (self.side("quic-c", keep=keep) + self.side("quic-x", keep=keep, after="both") for keep in (there, None))
        tried = named + own
        # A server that no QUIC came through to is a word against "not seen", but where it is the tested name's doing.
        silent = {place for place in {(went.arm.host, went.arm.family) for went in tried.tries}
                  if not tried.only(lambda went, place=place: (went.arm.host, went.arm.family) == place).right}
        if alone:
            self.say("quic", SEEN, test=named + control, control=streams, families=sorted(alone),
                     instead=[] if all(ports[443].of(family).right for family in alone) else ["udp-port"])
        elif no_quic:
            self.say("quic", UNKNOWN, "no other datagram to that port comes back either", test=named + control)
        elif (not silent or self.found["quic-name"].verdict == SEEN) and (
                clear(own, plan.LEAST_SHARE, asked) or
                not control.n and clear(named, plan.LEAST_SHARE, self.side("quic-x", "name"))):
            self.say("quic", NOT_SEEN, test=own if own.n else named)
        else:
            self.say("quic", UNKNOWN, "some tries failed, or too few were made", test=own)

    def _servers_without_datagrams(self, sent, mostly_lost):
        """Over each family the servers that datagrams do not come back from, on no port, while from every other they do."""
        found = {}
        for family in plan.FAMILIES:
            here = sent.of(family)
            hosts = sorted({went.arm.host for went in here.tries})
            for size in range(1, len(hosts)):
                for some in itertools.combinations(hosts, size):
                    test = here.only(lambda went, some=some: went.arm.host in some)
                    rest = here.only(lambda went, some=some: went.arm.host not in some)
                    quic = self.side("quic-x quic-c", keep=lambda arm, some=some, family=family:
                                     arm.host in some and arm.family == family)
                    if clear(rest, plan.LEAST_SHARE) and 2 * quic.right <= quic.n and \
                            mostly_lost(family, lambda host, port, some=some: host in some) and \
                            differ(*beside(test, rest), PART_SPLIT / 2):
                        found[family] = set(some)
        return found

    def places(self):
        """Servers and ports. Every server and port must have come through, over each family, for "not seen"."""
        cells = [(family, key, how) for family, found in self.state.items() for key, how in found.items()]
        main = self.side("tls-c http-c")
        tries = main + self.side("tls-x tls-n http-x", after="both")
        resolver = self.side("dns-c dns-c6")
        if cells and not any(how in ("alive", "another's") for _, _, how in cells):
            for kind in ("address", "port"):
                self.say(kind, UNKNOWN, "nothing comes through to any server", test=tries)
            families = [family for family in plan.FAMILIES if resolver.of(family).right and tries.of(family).n]
            if families:
                self.say("address", SEEN, test=tries, control=resolver, families=families,
                         about=["every server but the network's resolver"], instead=["port"])
            return
        resolver += self.side("dnst-c dnst-c6", keep=lambda arm: arm.host == "net")
        self.dead_resolvers["net"] = {family for family in plan.FAMILIES if self._gone(resolver.of(family), main.of(family))}
        hosts = {family: self.dead_hosts[family] | {host for host, dead in self.dead_resolvers.items() if family in dead}
                 for family in plan.FAMILIES}
        for kind, dead in (("address", hosts), ("port", self.dead_ports)):
            pairs = {family: {f"{host}:{port}" for host, port in found} for family, found in self.dead_pairs.items()}
            hit = {family: {str(one) for one in dead[family]} | (pairs[family] if kind == "address" else set())
                   for family in plan.FAMILIES}
            families = [family for family in plan.FAMILIES if hit[family]]
            if families:
                test = sum((self._at(kind, dead[family], self.dead_pairs[family], family) for family in families), Side([]))
                stood = any(went.stage != "connect" for went in test.tries)
                self.say(kind, SEEN, test=test, control=Side([went for went in tries.tries if went not in test.tries]),
                         families=families, about=sorted(set().union(*hit.values())),
                         instead=["tls-other-names"] if kind == "port" and stood else [])
                continue
            # A server on which some tries fail and others pass.
            if kind == "address" and self._partly(main):
                continue
            # What the other question has named is not held against this one; nor a place that only another name was shown
            # to, where its server and its port pass elsewhere.
            left = [(family, key, how) for family, key, how in cells
                    if key[1 if kind == "address" else 0] not in (self.dead_ports if kind == "address" else hosts)[family]
                    and not (how is None and key not in self.asked[family] and key in NEVER_THE_CONTROLS
                             and self._passes_elsewhere(family, key))]
            rest = tries.only(lambda went: self.reaches(went.arm))
            if not left or any(how != "alive" for *_, how in left):
                self.say(kind, UNKNOWN, "not every server and port was reached with the control name", test=tries)
            elif all(clear(rest.only(lambda went, one=one: one in (went.arm.host, went.arm.port)), plan.LEAST_SHARE)
                     for one in {key[0 if kind == "address" else 1] for _, key, _ in left}):
                # Each server, and each port, by itself: what a few fail at one of them would be lost among them all.
                self.say(kind, NOT_SEEN, test=rest)
            else:
                self.say(kind, UNKNOWN, "some tries failed", test=tries)

    def _passes_elsewhere(self, family, key):
        alive = {other for other, how in self.state[family].items() if how == "alive"}
        return any(host == key[0] for host, _ in alive) and any(port == key[1] for _, port in alive)

    def _at(self, kind, dead, pairs, family):
        """The control name's tries at what is dead, all of those after a failure among them."""
        every = self.side("tls-c http-c dns-c dns-c6 dnst-c dnst-c6 dns-who doh-x doh-x6")
        every += self.side("tls-x tls-n http-x", after="both")
        return every.of(family).only(lambda went: (went.arm.port if kind == "port" else went.arm.host) in dead
                                     and (kind == "address" or went.arm.kind in ("tls", "http"))
                                     or kind == "address" and (went.arm.host, went.arm.port) in pairs)

    def _partly(self, tries):
        """A server where some tries fail and others pass, on the ports that are not dead themselves."""
        tries = tries.only(lambda went: self.reaches(went.arm))
        for host in ("a", "b", "c", "page"):
            own = tries.only(lambda went, host=host: went.arm.host == host)
            rest = tries.only(lambda went, host=host: went.arm.host != host)
            families = differ(own, rest, PART_SERVER)
            if families and clear(rest, plan.LEAST_SHARE):
                self.say("address", SEEN, test=own, control=rest, families=families, about=[host])
                return True
        return False

    def residual(self):
        verdicts = []
        asked = (("tls-x tls-n", "tls-c", "tls-name"), ("http-x", "http-c", "http-host"), ("quic-x", "quic-c", "quic-name"))
        for test, main, name in asked:
            soon, later = self.side(test, after="soon"), self.side(test, after="late")
            others = self.side(main, "after")
            # What follows a failure stands in the same burst as the failure: only where the path was up is it of the server.
            passed = [went for went in others.tries if fault(went) is None]
            watched = soon.only(lambda went: any(went.arm.family == other.arm.family and went.arm.host != other.arm.host and
                                                 abs(went.at - other.at) <= MOMENT for other in passed))
            if watched.n and later.n and 2 * later.right >= later.n:
                families = differ(watched, others, PART_RESIDUAL)
                if families:
                    self.say("residual", SEEN, test=watched, control=others, families=families, about=test.split()[0])
                    return
            # Nothing failed here, so nothing could be followed: that is no word on blocks unless the name passed before.
            verdicts.append(few(soon, plan.LEAST_SHARE) and not soon.active if soon.n else self.found[name].verdict == NOT_SEEN)
        soon = self.side("tls-x tls-n http-x quic-x", after="soon")
        rest = self.unfollowed + [self.side(words) for words in ("dnst-x", "doh-x doh-x6", "tls-e", "lines", "get-x", "get-c")]
        if not all(verdicts):
            self.say("residual", UNKNOWN, "after a failure the control name failed as well, or was tried too seldom", test=soon)
        elif not all(few(side, plan.LEAST_SHARE) and not side.active for side in rest):
            self.say("residual", UNKNOWN, "a test failed that nothing follows", test=soon)
        else:
            self.say("residual", NOT_SEEN, test=soon)

    def transfers(self):
        reached = [went for went in self.run.tries if went.arm.kind == "get" and went.ran and went.stage == "answer"
                   and went.curve and went.curve[-1][0] > 0]

        def stopped(went):
            """It stood still for the whole silence, or was ended, with a part of the bytes there."""
            if went.done:
                return None
            still = went.took - went.curve[-1][0] >= 0.9 * plan.TRANSFER_SILENCE
            return "silence" if went.how == "timeout" and still else went.how if went.how in ACTIVE else None

        def rate(went):
            """Over the time to its last bytes; for one that stopped, over all the time it was given."""
            return went.curve[-1][1] / (went.took if stopped(went) else went.curve[-1][0])
        near = [went for went in reached if went.arm.host in "ab"]
        control = [went for went in reached if went.arm.name == "c"]
        looks = [("name", None, lambda went: went.arm.name == "x", near)]
        looks += [("path", host, lambda went, host=host: went.arm.host == host, pool)
                  for host, pool in (("c", control), ("a", near), ("b", near))]
        looks += [("path", port, lambda went, port=port: went.arm.port == port, reached) for port in (443, 8443)]
        found = {}
        for word, about, mine, pool in looks:
            test, rest = Side([went for went in pool if mine(went)], stopped), \
                Side([went for went in pool if not mine(went)], stopped)
            part = PART_PATH if word == "path" else 1
            if differ(test, rest, part):
                p = exact.fisher(test.failed, test.n, rest.failed, rest.n)
                found.setdefault("cut-" + word, []).append((p, str(about), test, rest))
                continue
            # A transfer held to a trickle on a link that loses packets now and then stands still for the whole silence: where
            # those that stopped are no finding by themselves, they are slow ones.
            if not test.n or not rest.n:
                continue
            fast, other = list(map(rate, test.tries)), list(map(rate, rest.tries))
            p = exact.slower(fast, other)
            if p <= ALPHA_SILENT * part and exact.area(fast, other) >= AREA and statistics.median(fast) < FAST:
                found.setdefault("slow-" + word, []).append((p, str(about), test, rest))
        every = Side(reached, stopped)
        sizes = [went.curve[-1][1] for went in reached]
        if every.n >= LEAST_DEAD and not every.right and min(sizes) >= LEAST_SIZE and \
                max(sizes) - min(sizes) <= ONE_SIZE * max(sizes):
            self.say("cut-everywhere", SEEN, test=every, families=(4,), about=f"{min(sizes)} to {max(sizes)} bytes")
        elif clear(every, plan.LEAST_SHARE) or every.right and (found.keys() & {"cut-name", "cut-path"}):
            self.say("cut-everywhere", NOT_SEEN, test=every)
        else:
            self.say("cut-everywhere", UNKNOWN, "transfers stop, at no one size" if every.failed else "too few transfers",
                     test=every)
        # What each question's transfers are held against: the tested name's against the control's at the same two servers,
        # and each server's against the others'.
        ways = {"name": [([went for went in near if went.arm.name == "x"], [went for went in near if went.arm.name == "c"])],
                "path": [([went for went in reached if went.arm.host == host],
                          [went for went in reached if went.arm.host != host]) for host in "abc"]}
        for kind in ("cut-name", "cut-path", "slow-name", "slow-path"):
            what, word = kind.split("-")
            if kind in found:
                _, about, test, rest = min(found[kind], key=lambda one: one[0])
                self.say(kind, SEEN, test=test, control=rest, families=(4,), about=None if about == "None" else about)
                continue
            share = plan.LEAST_SHARE_OF_NAMES if word == "name" else plan.LEAST_SHARE
            enough = all(clear(Side(these, stopped), share) and (
                what == "cut" or self._even(list(map(rate, these)), list(map(rate, others)), share))
                         for these, others in ways[word])
            self.say(kind, NOT_SEEN if enough else UNKNOWN,
                     "" if enough else "too few transfers came so far, or their rates differ too much",
                     test=Side(ways[word][0][0] if word == "name" else control, stopped))

    @staticmethod
    def _even(these, others, share):
        """Whether nothing is slower by as much as counts: as a whole, and so few by themselves that a limit on this share of
        the connections would leave no more only BETA of the time."""
        if not these or not others:
            return False
        middle = statistics.median(others)
        held = sum(rate < FAST and rate < HELD * middle for rate in these)
        return exact.at_most(held, len(these), share) <= BETA and (
            min(these) >= FAST or exact.area(these, others) < AREA or statistics.median(these) >= middle)

    def look(self):
        if self.run.forbidden:
            for kind in KINDS:
                self.say(kind, UNKNOWN, f"nothing was sent: {self.run.forbidden}")
            return list(self.found.values())
        self.servers()
        self.dns()
        self.http()
        self.encrypted()
        if self.found["http-any-host"].verdict == SEEN and self.nothing_over_tls():
            # Before a sign-in nothing passes, and none of it is about a name, a server or a protocol.
            for kind in KINDS:
                if not kind.startswith(("dns-", "http-any")):
                    self.say(kind, UNKNOWN, "every request is answered by another, and nothing else comes through")
        else:
            self.places()
            self.names()
            self.datagrams()
            self.residual()
            self.transfers()
        return [self.found[kind] for kind in KINDS]


def findings(text):
    """The findings of one run, from the client's own lines (lines.Refused when it is anything else)."""
    return Look(lines.read(text)).look()


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    try:
        with open(sys.argv[1], encoding="utf-8") as file:
            found = findings(file.read())
    except (OSError, UnicodeError, lines.Refused) as error:
        sys.exit(f"no run of this plan: {error}")
    for one in found:
        print(json.dumps(one.said()))
    print(json.dumps({"not_told_apart": [{"as": word, "what": what, "why": why} for word, what, why in NOT_TOLD_APART],
                      "not_looked_at": NOT_LOOKED_AT}))


if __name__ == "__main__":
    main()
