#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The rule: from what the client wrote of one run of the plan (plan.py) to findings.

    python3 -I rule.py CLIENT.jsonl        one JSON line a question, then one with what this run cannot tell apart

Each question of KINDS gets one of three words:  "seen",  "not seen"  or  "could not tell".  A finding is an observation:
what was tried how often, how often it failed and how, and what the control did meanwhile. It names no cause, nobody
behind it, and no score.

How the errors are held:
  - "seen" where nothing blocks. A try that a network loses fails for the control too. Tests and controls run in one
    random order, so Fisher's exact test bounds how often loss alone, at any rate, gives a contrast as sharp as the one
    seen; no rate has to be known. Silence needs ALPHA_SILENT. What loss cannot make at all (a reset, a refusal, an answer
    that is another's) needs less, ALPHA_ACTIVE, but never a single try.
  - "not seen" where something blocks, the worse one. It is said only when a block that acts on as few connections as the
    smallest published share would have let so many tries through at most BETA of the time, and never when one try ended in
    a way that loss does not make. Everything between the two is "could not tell".
  - A test whose control did not come through says nothing of the test: "could not tell".
What a confounder alone may never bring about: any "seen". Loss, delay, a slow or shaped link, reordering, a small largest
packet, an address translation or a proxy that splits connections fall on the control and the test alike."""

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
# For ends that loss does not make: 3 of 24 against none of 48, or 2 of 6 against none of 24.
ALPHA_ACTIVE = 0.05
LEAST_FAILED = 2
# How often a block of the least share may pass for "not seen". 0.02 is what 6 tries can show of one of 0.5.
BETA = 0.02
# The parts of the threshold where one question looks at several things: some ten servers with a port over each family, four
# servers, four transports, five ways to share out the transfers. The last leaves only the sharpest order of six against six,
# which comes by chance once in 924.
PART_CELL, PART_SERVER, PART_RESIDUAL, PART_PATH = 0.1, 0.25, 0.5, 0.25
# Fewer tries than this on a server and port never make it "dead": with the three tries at once after a failure alone, a
# residual block would look like one.
LEAST_DEAD = 4
# Kakhki et al. (5.4): 0.1 or 0.2, by application; the larger is the one that gives fewer false findings.
AREA = 0.2
# A path this fast (bytes a millisecond: 8 Mbit/s) is not called slowed, whatever another one does: Kakhki et al.'s third
# region, a limit above what is used.
FAST = 1000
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
    "udp-port": "no datagram to one port comes back, to another port they do",
    "udp": "no datagram comes back but the network's own resolver's",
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
    ("quic", "QUIC refused, and all UDP to port 443, where the one server asked by datagram does not answer", "that "
     "server is the only one whose port 443 no tested name has used"),
    ("residual", "a block of one connection's own ports", "a new connection has a new port, so it passes"),
    ("slow everywhere", "a limit on every path, a slow link, a full one", "there is nothing faster beside it; one run gives "
     "no word on congestion (Kakhki et al.; OONI's throttling design)"),
    ("nothing passes", "a network that is cut off, and one that is down", "no control comes through"),
]

# What no test of the plan would notice: "not seen" says nothing of it.
NOT_LOOKED_AT = [
    "a name refused towards some of the servers only: over TLS and QUIC it is shown to two of them, over HTTP to two",
    "the tested name asked of a resolver that is neither the network's nor the encrypted one",
    "an unknown protocol elsewhere than on port 80",
    f"a transfer stopped after more than {plan.BYTES} bytes, an upload, a transfer over IPv6, over QUIC or any other UDP",
    "pings, and datagrams in pieces, which a link with a small largest packet loses as well",
    "whether an address that differs is a false one: a large service may answer each resolver with another",
    "a block of fewer than one connection in four by a name, or in two by anything else; one that sleeps during the run",
]

# The servers and ports that are shown the tested name alone (plan.py: how they are shared out), over TLS and over HTTP.
CROSSED = [{(arm.host, arm.port) for arm in map(plan.Arm, plan.ARMS["name"]) if (arm.kind, arm.name) == (kind, "x")}
           for kind in ("tls", "http")]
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

    def of(self, family):
        return Side([went for went in self.tries if went.arm.family == family], self.judge)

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
    show it. Three looks (each family, both together) share the threshold where there are two; a question that looks at several things gives
    each a part of it."""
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


def clear(test, share):
    """Whether so few failures would come at most BETA of the time from a block that acts on this share; never when a try
    ended as loss does not end one, or when nothing at all came through over one of the families."""
    if not test.n or test.active or any(test.of(family).n and not test.of(family).right for family in plan.FAMILIES):
        return False
    return exact.at_most(test.failed, test.n, share) <= BETA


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
        self.dead_hosts, self.dead_ports, self.dead_pairs = {}, {}, {}

    # --- Tries by what they are ---
    def side(self, words, late=None, keep=None, judge=fault):
        """The tries of some tests ("tls-c"), or with late given (True, False) those after a failure of them."""
        wanted = words.split()
        return Side([went for went in self.run.tries if went.arm.label.split("@")[0] in wanted
                     and (bool(went.arm.after) if late is not None else not went.arm.after)
                     and (late is None or (went.round >= plan.EARLY) == late)
                     and (keep is None or keep(went.arm))], judge)

    def say(self, kind, verdict, why="", **more):
        self.found[kind] = Finding(kind, verdict, why, **more)

    def ask(self, kind, test, control, share=plan.LEAST_SHARE, about=None, instead=(), why="the control came through too seldom"):
        """The common case: a test against its control."""
        families = differ(test, control)
        if families:
            self.say(kind, SEEN, test=test, control=control, families=families, about=about, instead=instead)
        elif not test.n:
            self.say(kind, UNKNOWN, "it was not tried where the control comes through")
        elif clear(test, share):
            # What came through itself needs no control.
            self.say(kind, NOT_SEEN, test=test, control=control)
        elif not control.right:
            self.say(kind, UNKNOWN, why, test=test, control=control)
        else:
            self.say(kind, UNKNOWN, "some tries failed, or too few were made", test=test, control=control)

    # --- Servers and ports ---
    def cells(self, family):
        """Of each server and TCP port: "alive", "dead", "another's", or None when too little is known."""
        by = {}
        for went in self.run.tries:
            arm = went.arm
            if went.ran and arm.family == family and arm.kind in ("tls", "http", "lines"):
                by.setdefault((arm.host, arm.port), []).append(went)
        control = {key: Side([went for went in tries if went.arm.kind in ("tls", "http") and went.arm.name == "c"])
                   for key, tries in by.items()}
        alive = {key for key, tries in by.items() if Side(tries).right}
        reached = Side([went for key in alive for went in by[key]])

        def dead(side):
            """None of enough tries came through, beyond what chance gives beside the servers that answer. The three tries at
            once after a failure do not do alone: a residual block would look like a dead server."""
            whole = any(not went.arm.after or went.round >= plan.EARLY for went in side.tries)
            return side.n >= LEAST_DEAD and whole and not side.right and (
                not reached.n or exact.fisher(side.failed, side.n, reached.failed, reached.n) <= ALPHA_SILENT * PART_CELL)
        # A cap may leave each port of a server with too few tries, and the server with enough.
        silent = {host for host in {host for host, _ in by} if not any(host == other for other, _ in alive) and dead(
            sum((side for (other, _), side in control.items() if other == host), Side([])))}
        # A server and port the plan has and nothing was tried at is not known, where others over that family are.
        found = {(arm.host, arm.port): None for arm in map(plan.Arm, plan.ARMS["name"]) if arm.kind in ("tls", "http") and by}
        for key, side in control.items():
            if key in alive:
                found[key] = "alive"
            elif key[1] == 80 and side.faults.count("another's answer") * 2 > side.n:
                found[key] = "another's"
            elif dead(side) or side.n and key[0] in silent:
                found[key] = "dead"
            else:
                found[key] = None
        return found

    def servers(self):
        """Which servers and ports nothing comes through to: a port when no server answers on it that answers on
        another, else a server when it answers on no port, else that port on that server."""
        self.state = {}
        for family in plan.FAMILIES:
            cells = self.state[family] = self.cells(family)
            known = {key: how for key, how in cells.items() if how in ("alive", "dead")}
            ports = set()
            for port in {port for _, port in known}:
                hosts = [host for host, other in known if other == port]
                if len(hosts) > 1 and all(known[host, port] == "dead" for host in hosts) and \
                        any(how == "alive" for (host, _), how in known.items() if host in hosts):
                    ports.add(port)
            left = {key: how for key, how in known.items() if key[1] not in ports}
            hosts = {host for host, _ in left if all(how == "dead" for (other, _), how in left.items() if other == host)}
            self.dead_ports[family], self.dead_hosts[family] = ports, hosts
            pairs = {key for key, how in left.items() if how == "dead" and key[0] not in hosts}
            # Dead are just the two that the tested name was shown to, of two servers and two ports that all pass elsewhere:
            # that is the name's doing, and its block outlasted the last try after it.
            for named in CROSSED:
                if pairs == named:
                    cells.update(dict.fromkeys(named, "outlasted"))
                    pairs = set()
            self.dead_pairs[family] = pairs

    def reaches(self, arm):
        """Whether the control name comes, or may come, through where this arm goes over TCP."""
        cells = self.state[arm.family]
        how = cells.get((arm.host, arm.port))
        # Not known there, and dead at the same server's other port: what fails may be the server's.
        return how not in ("dead", "another's") and not (
            how is None and any(host == arm.host and other == "dead" for (host, _), other in cells.items()))

    def outlasted(self, arm):
        return self.state[arm.family].get((arm.host, arm.port)) == "outlasted"

    def controls(self, arm):
        """Whether a control's try there, late after a failure, may be held against the test's."""
        return self.reaches(arm) and not self.outlasted(arm)

    def is_dead(self, arm):
        return arm.host in self.dead_hosts[arm.family]

    def nothing_over_tls(self):
        """Whether over no family a TLS connection with the control name comes through."""
        return not any(how == "alive" for cells in self.state.values() for (_, port), how in cells.items() if port != 80)

    # --- The questions ---
    def dns(self):
        def real(kind):
            found = set()
            for went in self.run.tries:
                if went.arm.kind == "doh" and went.done and went.arm.type == kind and went.answer[0] == 0:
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
        control = self.side("dns-c dns-c6")
        answered = Side([went for went in asked.tries if went.answer], judge)
        for kind, word in (("dns-address", "another address"), ("dns-no-such-name", "no such name")):
            wrong = [went for went, bad in zip(answered.tries, answered.faults) if bad == word]
            others = Side([went for went, bad in zip(answered.tries, answered.faults) if bad != word], lambda went: None)
            if len(wrong) >= LEAST_FAILED:
                self.say(kind, SEEN, test=answered, control=control, families=sorted({went.arm.family for went in wrong}),
                         about=sorted({went.arm.type for went in wrong}))
            elif not all(truth.values()):
                self.say(kind, UNKNOWN, "the encrypted resolver gave nothing to hold the answers against", test=answered)
            elif wrong or not clear(others, plan.LEAST_SHARE_OF_NAMES):
                self.say(kind, UNKNOWN, "too few answers", test=answered)
            else:
                self.say(kind, NOT_SEEN, test=answered)

        def useful(went):
            if went.answer is None:
                return fault(went)
            # Refused in words: an answer that holds nothing where the encrypted resolver has an address.
            return "refused" if went.answer[0] != 3 and not went.answer[1] and truth[went.arm.type] else None
        self.ask("dns-no-answer", self.side("dns-x dns-x6", judge=useful), self.side("dns-c dns-c6", judge=useful),
                 plan.LEAST_SHARE_OF_NAMES, why="the network's resolver answers nothing")

        made_up = self.side("dns-m dns-w", judge=lambda went: fault(went) if not went.answer else
                            "another's answer" if went.answer[1] else None)
        if made_up.active >= LEAST_FAILED:
            self.say("dns-made-up", SEEN, test=made_up, families=sorted(
                {went.arm.family for went, bad in zip(made_up.tries, made_up.faults) if bad == "another's answer"}))
        else:
            enough = all(clear(Side([went for went in made_up.tries if went.answer and went.arm.name == name], made_up.judge),
                               plan.LEAST_SHARE) for name in "mw")
            self.say("dns-made-up", NOT_SEEN if enough else UNKNOWN, "" if enough else "too few answers", test=made_up)

        def own(went):
            if not went.answer:
                return fault(went)
            return None if went.answer == (0, {labmap.address("out", 4)}) else "another's answer"
        elsewhere = self.side("dns-who", judge=own)
        others = [went for went, bad in zip(elsewhere.tries, elsewhere.faults) if bad == "another's answer" and went.answer]
        if len(others) >= LEAST_FAILED:
            self.say("dns-intercepted", SEEN, test=elsewhere, families=sorted({went.arm.family for went in others}))
        elif not others and clear(Side([went for went in elsewhere.tries if went.answer], own), plan.LEAST_SHARE):
            self.say("dns-intercepted", NOT_SEEN, test=elsewhere)
        else:
            self.say("dns-intercepted", UNKNOWN, "the other resolver answers too seldom", test=elsewhere)

        def plain(went):
            return fault(went) or (None if went.answer and went.answer[0] == 0 and went.answer[1] else "another's answer")
        test, over_tcp = self.side("dnst-x", judge=plain), self.side("dnst-c", judge=plain)
        if test.n and not test.right and not over_tcp.right:
            # Not this name's: held against the same resolver over UDP, which loss hurts more.
            self.ask("dns-tcp", test + over_tcp, control, about="every name")
        else:
            self.ask("dns-tcp", test, over_tcp)

    def encrypted(self):
        test = self.side("doh-x doh-x6")
        control = self.side("tls-c", keep=self.reaches) + self.side("dnst-c")
        self.ask("encrypted-dns", test, control, why="nothing else over TCP comes through either")
        nothing = {family for family in plan.FAMILIES if test.of(family).n >= LEAST_DEAD and not test.of(family).right}
        elsewhere, own = self.side("dns-who"), self.side("dns-c dns-c6")
        for family in nothing:
            there, here = elsewhere.of(family), own.of(family)
            if there.n >= LEAST_DEAD and not there.right and differ(there, here):
                self.dead_hosts[family].add("out")

    def http(self):
        """Whether another answers in every server's place."""
        control = self.side("http-c") + self.side("http-x http-c", late=True) + self.side("http-x", late=False)
        others = [went for went, bad in zip(control.tries, control.faults) if bad == "another's answer"]
        if len(others) >= LEAST_FAILED:
            self.say("http-any-host", SEEN, test=control, families=sorted({went.arm.family for went in others}))
        elif clear(control, plan.LEAST_SHARE) or not others and control.right >= exact.tries_for(plan.LEAST_SHARE, BETA):
            self.say("http-any-host", NOT_SEEN, test=control)
        else:
            self.say("http-any-host", UNKNOWN, "too few answers", test=control)

    def names(self):
        control = self.side("tls-c", keep=self.reaches) + self.side("tls-x tls-n", late=True, keep=self.controls)
        third = self.side("tls-n", keep=self.reaches)
        self.ask("tls-other-names", third, control)
        test = self.side("tls-x", keep=self.reaches)
        if self.found["tls-other-names"].verdict == SEEN and differ(test, control):
            self.say("tls-name", UNKNOWN, "a third name fails as well, so nothing is about the tested one", test=test,
                     control=control)
        else:
            unknown = self.found["tls-other-names"].verdict == UNKNOWN
            self.ask("tls-name", test, control, plan.LEAST_SHARE_OF_NAMES, instead=["tls-other-names"] if unknown else [])
        self.ask("tls-ech", self.side("tls-e", keep=self.reaches), self.side("tls-c", keep=self.reaches) +
                 self.side("tls-e", late=False, keep=self.reaches))
        self.ask("http-host", self.side("http-x", keep=self.reaches), self.side("http-c", keep=self.reaches) +
                 self.side("http-x", late=True, keep=self.controls), plan.LEAST_SHARE_OF_NAMES)
        self.ask("unknown-protocol", self.side("lines", keep=self.reaches), self.side("http-c", keep=self.reaches))

    def datagrams(self):
        def there(arm):
            return not self.is_dead(arm)
        resolver = self.side("dns-c dns-c6")
        high = self.side("udp", keep=lambda arm: there(arm) and arm.port == 5000)
        low = self.side("udp", keep=lambda arm: there(arm) and arm.port == 443)
        named = self.side("quic-x", keep=there)
        control = self.side("quic-c", keep=there) + self.side("quic-x", late=True, keep=there)
        streams = self.side("tls-c", keep=self.reaches) + self.side("http-c", keep=self.reaches)

        def dead(side, against):
            """The families in which nothing at all comes back, beyond what chance gives."""
            return {family for family in plan.FAMILIES if side.of(family).n >= LEAST_DEAD and not side.of(family).right
                    and family in differ(side, against)}
        # The one server whose port 443 is asked: where its other port is silent too, it is the server's silence.
        beside = self.side("udp", keep=lambda arm: arm.host == "c" and arm.port == 5000)
        # A datagram is held against one question to the resolver, which is lost as easily.
        no_high, no_low = dead(high, resolver + low), dead(low, resolver + high)
        no_quic = dead(named + control, streams)
        both = no_high & (no_low | no_quic)
        if both:
            self.say("udp", SEEN, test=high + low, control=resolver, families=sorted(both))
        elif clear(high + low, plan.LEAST_SHARE) or (high.right and low.right and clear(low, plan.LEAST_SHARE)):
            self.say("udp", NOT_SEEN, test=high + low, control=resolver)
        elif high.right or low.right:
            self.say("udp", NOT_SEEN, "some port's datagrams come back", test=high + low, control=resolver)
        else:
            self.say("udp", UNKNOWN, "no datagram came back, nor enough of the control's", test=high + low, control=resolver)
        one = (no_high ^ no_low) - both
        one -= {family for family in one & no_low if not beside.of(family).right}
        if one:
            port = 5000 if no_high & one else 443
            self.say("udp-port", SEEN, test=high if port == 5000 else low, control=low if port == 5000 else high,
                     families=sorted(one), about=port)
        elif both:
            self.say("udp-port", UNKNOWN, "no datagram comes back from any port")
        elif clear(high, plan.LEAST_SHARE) and clear(low, plan.LEAST_SHARE):
            self.say("udp-port", NOT_SEEN, test=high + low)
        else:
            self.say("udp-port", UNKNOWN, "some datagrams were lost, or too few were sent", test=high + low)
        alone = no_quic - no_low - both
        if alone:
            self.say("quic", SEEN, test=named + control, control=low if low.right else streams, families=sorted(alone),
                     instead=[] if all(low.of(family).right for family in alone) else ["udp-port"])
        elif no_quic:
            self.say("quic", UNKNOWN, "no other datagram to that port comes back either", test=named + control)
        elif clear(control, plan.LEAST_SHARE) or clear(named, plan.LEAST_SHARE):
            self.say("quic", NOT_SEEN, test=control if control.n else named)
        else:
            self.say("quic", UNKNOWN, "some tries failed, or too few were made", test=control)
        named, control = (Side([went for went in side.tries if went.arm.family not in no_quic]) for side in (named, control))
        self.ask("quic-name", named, control, plan.LEAST_SHARE_OF_NAMES)

    def places(self):
        """Servers and ports. Every server and port must have come through, over each family, for "not seen"."""
        cells = [(family, key, how) for family, found in self.state.items() for key, how in found.items()]
        tries = self.side("tls-c http-c") + self.side("tls-x tls-n http-x", late=True)
        if cells and not any(how in ("alive", "another's") for _, _, how in cells):
            for kind in ("address", "port"):
                self.say(kind, UNKNOWN, "nothing comes through to any server", test=tries)
            if self.side("dns-c dns-c6").right:
                self.say("address", SEEN, test=tries, control=self.side("dns-c dns-c6"), families=sorted(
                    {family for family, _, _ in cells}), about=["every server but the network's resolver"], instead=["port"])
            return
        resolver = self.side("dns-c dns-c6") + self.side("dnst-c")
        for family in plan.FAMILIES:
            own = resolver.of(family)
            if own.n >= LEAST_DEAD and not own.right and differ(own, tries.of(family)):
                self.dead_hosts[family].add("net")
        for kind, dead in (("address", self.dead_hosts), ("port", self.dead_ports)):
            pairs = {family: {f"{host}:{port}" for host, port in found} for family, found in self.dead_pairs.items()}
            hit = {family: {str(one) for one in dead[family]} | (pairs[family] if kind == "address" else set())
                   for family in plan.FAMILIES}
            families = [family for family in plan.FAMILIES if hit[family]]
            of = {family: self._at(kind, dead[family], self.dead_pairs[family], family) for family in families}
            if families:
                test = sum((side for side in of.values()), Side([]))
                stood = any(went.stage != "connect" for went in test.tries)
                self.say(kind, SEEN, test=test, control=Side([went for went in tries.tries if went not in test.tries]),
                         families=families, about=sorted(set().union(*hit.values())),
                         instead=["tls-other-names"] if kind == "port" and stood else [])
                continue
            # A server or a port on which some tries fail and others pass.
            part = kind == "address" and self._partly(tries)
            if part:
                continue
            # What the other question has named is not held against this one.
            left = [(family, key, how) for family, key, how in cells
                    if key[1 if kind == "address" else 0] not in (self.dead_ports if kind == "address" else self.dead_hosts)[family]]
            rest = Side([went for went in tries.tries if self.reaches(went.arm)])
            if not left or any(how != "alive" for *_, how in left):
                self.say(kind, UNKNOWN, "not every server and port was reached with the control name", test=tries)
            elif all(clear(Side([went for went in rest.tries if one in (went.arm.host, went.arm.port)]), plan.LEAST_SHARE)
                     for one in {key[0 if kind == "address" else 1] for _, key, _ in left}):
                # Each server, and each port, by itself: what a few fail at one of them would be lost among them all.
                self.say(kind, NOT_SEEN, test=rest)
            else:
                self.say(kind, UNKNOWN, "some tries failed", test=tries)

    def _at(self, kind, dead, pairs, family):
        """The control name's tries at what is dead, all of those after a failure among them."""
        every = self.side("tls-c http-c dns-c dns-c6 dnst-c dns-who doh-x doh-x6")
        every += self.side("tls-x tls-n http-x", late=False) + self.side("tls-x tls-n http-x", late=True)
        own = every.of(family)
        return Side([went for went in own.tries if (went.arm.port if kind == "port" else went.arm.host) in dead
                     and (kind == "address" or went.arm.kind in ("tls", "http"))
                     or kind == "address" and (went.arm.host, went.arm.port) in pairs])

    def _partly(self, tries):
        """A server where some tries fail and others pass, on the ports that are not dead themselves."""
        tries = Side([went for went in tries.tries if self.reaches(went.arm)])
        for host in ("a", "b", "c", "page"):
            own = Side([went for went in tries.tries if went.arm.host == host])
            rest = Side([went for went in tries.tries if went.arm.host != host])
            families = differ(own, rest, PART_SERVER)
            if families and clear(rest, plan.LEAST_SHARE):
                self.say("address", SEEN, test=own, control=rest, families=families, about=[host])
                return True
        return False

    def residual(self):
        verdicts = []
        for test, main in (("tls-x tls-n", "tls-c"), ("tls-e", "tls-c"), ("http-x", "http-c"), ("quic-x", "quic-c")):
            soon, later = self.side(test, late=False), self.side(test, late=True)
            control = later + self.side(main)
            if soon.n and later.n and 2 * later.right >= later.n:
                families = differ(soon, control, PART_RESIDUAL)
                if families:
                    self.say("residual", SEEN, test=soon, control=control, families=families, about=test.split()[0])
                    return
            verdicts.append(soon.n == 0 or clear(soon, plan.LEAST_SHARE))
        soon = self.side("tls-x tls-n tls-e http-x quic-x", late=False)
        # Nothing failed, so nothing could be followed: that is no word on blocks unless the names passed.
        names = [self.found[kind].verdict == NOT_SEEN for kind in ("tls-name", "http-host", "quic-name")]
        if soon.n and all(verdicts) or not soon.n and all(names):
            self.say("residual", NOT_SEEN, test=soon)
        else:
            self.say("residual", UNKNOWN, "after a failure the control name failed as well, and did not come back, or was "
                     "tried too seldom", test=soon)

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
            on, beside = test.tries, rest.tries
            if not on or not beside:
                continue
            fast, other = list(map(rate, on)), list(map(rate, beside))
            p = exact.slower(fast, other)
            if p <= ALPHA_SILENT * part and exact.area(fast, other) >= AREA and statistics.median(fast) < FAST:
                found.setdefault("slow-" + word, []).append((p, str(about), Side(on, stopped), Side(beside, stopped)))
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
        pools = {"name": [went for went in near if went.arm.name == "x"], "path": control}
        for what in ("cut", "slow"):
            for word, tries in pools.items():
                kind = f"{what}-{word}"
                if kind in found:
                    _, about, test, rest = min(found[kind], key=lambda one: one[0])
                    self.say(kind, SEEN, test=test, control=rest, families=(4,), about=None if about == "None" else about)
                    continue
                side = Side(tries, stopped)
                rest = [went for went in near if went.arm.name == "c"] if word == "name" else near
                enough = clear(side, plan.LEAST_SHARE) and all(
                    clear(Side([went for went in reached if went.arm.host == host], stopped), plan.LEAST_SHARE)
                    for host in ("abc" if word == "path" else ""))
                if what == "slow":
                    # A limit shows in the slowest server's transfers; each is held against the others as above.
                    enough = enough and self._even(tries if word == "name" else reached, rest, rate, word)
                self.say(kind, NOT_SEEN if enough else UNKNOWN,
                         "" if enough else "too few transfers came so far, or their rates differ too much", test=side)

    @staticmethod
    def _even(tries, rest, rate, word):
        """Whether nothing is slower by as much as counts: fast enough by itself, or no slower than the others."""
        def even(these, others):
            these, others = list(map(rate, these)), list(map(rate, others))
            if not these or not others:
                return False
            return statistics.median(these) >= FAST or exact.area(these, others) < AREA or \
                statistics.median(these) >= statistics.median(others)
        if word == "name":
            return even(tries, rest)
        return all(even([went for went in tries if went.arm.host == host], [went for went in tries if went.arm.host != host])
                   for host in "abc")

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
