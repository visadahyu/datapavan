#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The network-check lab's middle box: every packet between the client and the servers crosses it, and it does what
one policy says (modes/*.json). It has no thresholds of anyone's classifier: it is the ground truth, and its log says
what it did to which connection.

    python3 -I box.py POLICY LOG        lab.sh starts it in the box's network namespace; "ready" in LOG.ready

A policy is JSON:
  mode, about, source   its name, what it does, and where its parameters were published
  seed                  for the rules with a probability
  hello                 how it reads a ClientHello: {"reassemble": true} joins segments until the record is whole;
                        without it only the client's first data packet is read, and {"partial": true} says whether a
                        record cut short by the segment's end is still read as far as it goes
  rules                 tried in order; the first that matches a connection holds for the rest of it

A rule has a name, "when" (all of these must hold) and "do":
  when.proto      "tcp" or "udp"
  when.port       server ports;       when.not_port  the opposite
  when.address    server prefixes;    when.not_address  the opposite, for an allowlist
  when.name       TLS server names, as shell patterns;  when.not_name  the opposite (a ClientHello was read, and it
                  names no server or none of these)
  when.dns        names asked over UDP port 53, as patterns;  when.dns_type  "A", "AAAA"
  when.nxdomain   true: the resolver's answer that such a name does not exist, not the question
  do.action       "silence"   drops the packet and what follows; "direction": "both" (default) or "to-server"
                  "reset"     a forged TCP reset to each of "to" (default both ends); what follows is dropped
                  "answer"    forges a DNS answer: "addresses", "ttl"; "race": true lets the question through as an
                              on-path injector must, so that the real answer follows the forged one
                  "nxdomain"  forges the answer that the name does not exist ("race" as above)
                  "cut"       lets "bytes" of TCP payload from the server through, then silence both ways
                  "rate"      drops what exceeds "bits_per_second" with "burst_bytes", each direction on its own
  do.trigger_passes  silence and reset: the packet that triggered still goes on (default false)
  probability     of acting on a connection that matches, decided once per connection from the seed
  residual        after acting: {"seconds", "tuple": 3 or 4, "refresh"}: every packet from the client to the same
                  server address and port (and from the same client port, for 4) is dropped until the time is over;
                  "refresh": true starts the time again at each packet dropped. The connection that triggered it is
                  dropped by the same time and no longer, unless do.direction is "both"

What it does not read, and passes: IP fragments, IPv6 extension headers, ICMP."""

import fnmatch
import hashlib
import ipaddress
import json
import os
import selectors
import signal
import socket
import sys
import time

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import labmap  # noqa: E402
import nfqueue  # noqa: E402
import packet as pk  # noqa: E402

QUEUE = 0
LONGEST_HELLO = 16384 + 5
ACTIONS = {"silence", "reset", "answer", "nxdomain", "cut", "rate"}
WHEN = {"proto", "port", "not_port", "address", "not_address", "name", "not_name", "dns", "dns_type", "nxdomain"}
DO = {"action", "direction", "to", "addresses", "ttl", "race", "bytes", "bits_per_second", "burst_bytes",
      "trigger_passes"}


def chance(seed, rule, ordinal, probability):
    """Whether a rule acts on the ordinal-th connection that matches it (from 0): the same for the same seed."""
    digest = hashlib.sha256(f"{seed}/{rule}/{ordinal}".encode()).digest()
    return int.from_bytes(digest[:8], "big") / 2 ** 64 < probability


def named(name, patterns):
    return any(fnmatch.fnmatchcase(name, pattern) for pattern in patterns)


class Bucket:
    """A policer: what exceeds the rate and the burst is dropped, nothing is delayed."""

    def __init__(self, bits_per_second, burst_bytes, now):
        self.rate, self.burst = bits_per_second / 8, burst_bytes
        self.tokens, self.at = burst_bytes, now

    def takes(self, size, now):
        self.tokens = min(self.burst, self.tokens + (now - self.at) * self.rate)
        self.at = now
        if self.tokens < size:
            return False
        self.tokens -= size
        return True


class Rule:
    def __init__(self, spec):
        extra = set(spec) - {"name", "when", "do", "probability", "residual"}
        extra |= set(spec["when"]) - WHEN | set(spec["do"]) - DO
        if extra or spec["do"]["action"] not in ACTIONS:
            raise ValueError(f"rule {spec.get('name')}: unknown {sorted(extra) or spec['do']['action']}")
        self.name, self.when, self.do = spec["name"], spec["when"], spec["do"]
        self.action = self.do["action"]
        self.probability, self.residual = spec.get("probability", 1), spec.get("residual")
        self.nets = [ipaddress.ip_network(n) for n in self.when.get("address", self.when.get("not_address", []))]
        self.needs_name = "name" in self.when or "not_name" in self.when
        self.about_dns = "dns" in self.when
        self.seen = 0
        if self.action == "reset" and not self.needs_name and self.when.get("proto") != "tcp":
            raise ValueError(f"rule {self.name}: only TCP can be reset")
        if self.about_dns != (self.action in ("answer", "nxdomain")):
            raise ValueError(f"rule {self.name}: a DNS rule answers or says nxdomain, and no other does")

    def matches_flow(self, flow):
        when = self.when
        if "proto" in when and when["proto"] != flow.proto:
            return False
        if "port" in when and flow.sport not in when["port"] or flow.sport in when.get("not_port", []):
            return False
        if self.nets:
            server = ipaddress.ip_address(flow.server)
            if any(server in net for net in self.nets) != ("address" in when):
                return False
        return True

    def matches_name(self, name):
        if "name" in self.when:
            return name is not pk.NO_NAME and named(name, self.when["name"])
        return name is pk.NO_NAME or not named(name, self.when["not_name"])

    def matches_dns(self, message, from_client):
        nxdomain = self.when.get("nxdomain", False)
        if message is None or message.response == from_client or from_client == nxdomain:
            return False
        if nxdomain and message.rcode != pk.NXDOMAIN:
            return False
        if message.type not in [{"A": pk.A, "AAAA": pk.AAAA}[t] for t in self.when.get("dns_type", ["A", "AAAA"])]:
            return False
        return named(message.name, self.when["dns"])


class Flow:
    """One connection, or one client port's UDP exchange with one server port."""

    def __init__(self, client, cport, server, sport, proto, first_seq):
        self.client, self.cport, self.server, self.sport, self.proto = client, cport, server, sport, proto
        self.first_seq = first_seq
        self.name = None            # the ClientHello's, once read; NO_NAME when there is none to read
        self.hello = {}             # segments of the client's first data, by their place in the stream
        self.rule = None            # the rule that holds for this connection
        self.spared = set()         # rules whose probability spared it
        self.drops = ()             # directions dropped from now on
        self.buckets = None
        self.from_server = 0        # TCP payload let through from the server
        self.logged = set()

    def key4(self):
        return self.client, self.cport, self.server, self.sport


class Box:
    def __init__(self, policy, log, inject, now=time.monotonic):
        extra = set(policy) - {"mode", "about", "source", "seed", "hello", "rules"}
        if extra:
            raise ValueError(f"unknown in the policy: {sorted(extra)}")
        self.seed = policy.get("seed", 0)
        self.reassemble = policy.get("hello", {}).get("reassemble", False)
        self.partial = policy.get("hello", {}).get("partial", False)
        self.rules = [Rule(spec) for spec in policy["rules"]]
        if any(rule.residual and rule.residual["tuple"] not in (3, 4) for rule in self.rules):
            raise ValueError("a residual block's tuple is 3 or 4")
        self.log, self.inject, self.now = log, inject, now
        self.clients = [ipaddress.ip_network(net) for net in labmap.CLIENT_NETS]
        self.is_client = {}
        self.flows = {}
        self.blocks = {}            # residual blocks: (client, client port or None, server, server port) -> [end, rule]
        self.counts = dict.fromkeys(("packets", "unknown", "passed", "dropped", "injected"), 0)

    def from_client(self, address):
        if address not in self.is_client:
            self.is_client[address] = any(ipaddress.ip_address(address) in net for net in self.clients)
        return self.is_client[address]

    def note(self, flow, rule, what, **more):
        """One line a connection and kind of act: the ground truth of the run."""
        if (rule.name, what) in flow.logged:
            return
        flow.logged.add((rule.name, what))
        if isinstance(flow.name, str):
            more["name"] = flow.name
        self.log({"t": round(self.now(), 4), "did": what, "rule": rule.name, "proto": flow.proto,
                  "client": flow.client, "cport": flow.cport, "server": flow.server, "sport": flow.sport, **more})

    def send(self, raw):
        self.counts["injected"] += 1
        self.inject(raw)

    def handle(self, raw):
        """Whether the packet passes, always as it came: what the box changes, it drops and forges anew."""
        self.counts["packets"] += 1
        p = pk.parse(raw)
        if p is None:
            self.counts["unknown"] += 1
            verdict = True
        else:
            verdict = self.decide(p)
        self.counts["passed" if verdict else "dropped"] += 1
        return verdict

    def decide(self, p):
        up = self.from_client(p.src)
        ends = (p.src, p.sport, p.dst, p.dport) if up else (p.dst, p.dport, p.src, p.sport)
        key = (p.proto, *ends)
        flow = self.flows.get(key)
        opens = p.proto == pk.TCP and up and p.flags & (pk.SYN | pk.ACK) == pk.SYN
        if flow is None or opens and flow.first_seq != p.seq:
            flow = self.flows[key] = Flow(*ends, "tcp" if p.proto == pk.TCP else "udp", p.seq)
        if up and self.blocked(flow):
            return False
        if ("up" if up else "down") in flow.drops:
            return False
        if flow.rule is None:
            if p.proto == pk.UDP and flow.sport == labmap.DNS_PORT:
                message = pk.dns(p.payload)
                for rule in self.rules:
                    if rule.about_dns and rule.matches_flow(flow) and rule.matches_dns(message, up) and \
                            self.acts(rule, flow):
                        return self.answer(rule, flow, p, message)
            rule = self.match(flow, p, up)
            if rule:
                flow.rule = rule
                verdict = self.start(rule, flow, p)
                if verdict is not None:
                    return verdict
        if flow.rule is not None:
            return self.go_on(flow, p, up)
        return True

    def blocked(self, flow):
        for key in ((flow.client, None, flow.server, flow.sport), flow.key4()):
            block = self.blocks.get((flow.proto, *key))
            if block is None:
                continue
            if self.now() >= block[0]:
                del self.blocks[(flow.proto, *key)]
                continue
            if block[1].residual.get("refresh"):
                block[0] = self.now() + block[1].residual["seconds"]
            self.note(flow, block[1], "residual")
            return True
        return False

    def acts(self, rule, flow):
        """Whether the rule acts on this connection, which matches it: decided once."""
        if rule.name in flow.spared:
            return False
        ordinal = rule.seen
        rule.seen += 1
        if chance(self.seed, rule.name, ordinal, rule.probability):
            return True
        flow.spared.add(rule.name)
        self.note(flow, rule, "spared", ordinal=ordinal)
        return False

    def match(self, flow, p, up):
        if up and flow.proto == "tcp" and flow.name is None and p.size:
            self.read_hello(flow, p)
        for rule in self.rules:
            if rule.about_dns or not rule.matches_flow(flow):
                continue
            if rule.needs_name and (flow.name is None or not rule.matches_name(flow.name)):
                continue
            if self.acts(rule, flow):
                return rule
        return None

    def read_hello(self, flow, p):
        if not self.reassemble:
            found = pk.client_hello(p.payload, self.partial)
            flow.name = pk.NO_NAME if found is pk.MORE else found
            return
        flow.hello.setdefault((p.seq - flow.first_seq - 1) & 0xFFFFFFFF, p.payload)
        data = b""
        while len(data) in flow.hello and flow.hello[len(data)]:
            data += flow.hello[len(data)]
        found = pk.client_hello(data)
        if found is not pk.MORE:
            flow.name = found
        elif len(data) > LONGEST_HELLO:
            flow.name = pk.NO_NAME
        if flow.name is not None:
            flow.hello = {}

    def start(self, rule, flow, p):
        """The rule's first act on a connection; None when the packet still goes through the rule's own count."""
        passes = rule.do.get("trigger_passes", False)
        if rule.residual:
            cport = flow.cport if rule.residual["tuple"] == 4 else None
            self.blocks[(flow.proto, flow.client, cport, flow.server, flow.sport)] = \
                [self.now() + rule.residual["seconds"], rule]
        if rule.action == "silence":
            if rule.do.get("direction", "both") == "both":
                flow.drops = ("up", "down")
            elif not rule.residual:
                flow.drops = ("up",)
            self.note(flow, rule, "silence")
            return passes
        if rule.action == "reset":
            self.reset(rule, flow, p, passes)
            flow.drops = ("up", "down")
            self.note(flow, rule, "reset")
            return passes
        return None

    def reset(self, rule, flow, p, passes):
        """Forged resets either end accepts: each carries the number that end expects next."""
        length = p.size + bool(p.flags & pk.SYN) + bool(p.flags & pk.FIN)
        ends = rule.do.get("to", ["client", "server"])
        if "client" in ends:
            self.send(pk.tcp_packet(p.dst, p.dport, p.src, p.sport, p.ack, p.seq + length, pk.RST | pk.ACK))
        if "server" in ends and not p.flags & pk.SYN:
            self.send(pk.tcp_packet(p.src, p.sport, p.dst, p.dport, p.seq + (length if passes else 0), p.ack,
                                    pk.RST | pk.ACK))

    def answer(self, rule, flow, p, message):
        if rule.action == "nxdomain":
            forged = pk.dns_answer(message, [], 0, pk.NXDOMAIN)
        else:
            forged = pk.dns_answer(message, rule.do["addresses"], rule.do["ttl"])
        self.note(flow, rule, "rewritten" if rule.when.get("nxdomain") else "forged", name=message.name)
        if rule.when.get("nxdomain"):
            self.send(pk.udp_packet(p.src, p.sport, p.dst, p.dport, forged))
            return False
        self.send(pk.udp_packet(p.dst, p.dport, p.src, p.sport, forged))
        return rule.do.get("race", False)

    def go_on(self, flow, p, up):
        do = flow.rule.do
        if flow.rule.action == "cut" and not up:
            if flow.from_server + p.size > do["bytes"]:
                flow.drops = ("up", "down")
                self.note(flow, flow.rule, "cut", passed=flow.from_server)
                return False
            flow.from_server += p.size
        elif flow.rule.action == "rate":
            now = self.now()
            if flow.buckets is None:
                flow.buckets = [Bucket(do["bits_per_second"], do["burst_bytes"], now) for _ in range(2)]
                self.note(flow, flow.rule, "rate")
            return flow.buckets[up].takes(len(p.raw), now)
        return True


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    with open(sys.argv[1]) as file:
        policy = json.load(file)
    out = open(sys.argv[2], "w", buffering=1)
    four = socket.socket(socket.AF_INET, socket.SOCK_RAW, socket.IPPROTO_RAW)
    six = socket.socket(socket.AF_INET6, socket.SOCK_RAW, socket.IPPROTO_RAW)

    def inject(raw):
        if raw[0] >> 4 == 4:
            four.sendto(raw, (socket.inet_ntoa(raw[16:20]), 0))
        else:
            six.sendto(raw, (socket.inet_ntop(socket.AF_INET6, raw[24:40]), 0))

    box = Box(policy, lambda line: print(json.dumps(line), file=out), inject)
    queue = nfqueue.Queue(QUEUE)
    # A signal wakes the selector through this pair, so that the last lines are written on the way out.
    ours, theirs = socket.socketpair()
    signal.signal(signal.SIGTERM, lambda *_: theirs.send(b"x"))
    selector = selectors.DefaultSelector()
    selector.register(queue, selectors.EVENT_READ)
    selector.register(ours, selectors.EVENT_READ)
    open(sys.argv[2] + ".ready", "w").close()
    while True:
        ready = [key.fileobj for key, _ in selector.select()]
        if queue in ready:
            for ident, raw in queue.packets():
                queue.verdict(ident, box.handle(raw))
        elif ours in ready:
            break
    print(json.dumps({"did": "end", "mode": policy["mode"], "lost": queue.lost(), **box.counts}), file=out)


if __name__ == "__main__":
    main()
