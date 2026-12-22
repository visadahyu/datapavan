#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The network-check lab's middle box: every packet between the client and the servers crosses it, and it does what
one policy says (modes/*.json). It has no thresholds of anyone's classifier: it is the ground truth, and its log says
what it did to which connection.

    python3 -I box.py POLICY LOG        lab.sh starts it in the box's network namespace; "ready" in LOG.ready.
                                        SIGHUP: it reads POLICY anew, then "read" in POLICY.read

A policy is JSON:
  mode, about, source   its name, what it does, and where its parameters were published
  seed                  for the rules with a probability
  fragments             "drop": no piece of an IP packet passes (default: they pass, unread)
  hello                 how it reads what the client says first over TCP. By default the first data packet alone, and
                        nothing of a TLS record cut short by the segment's end. {"reassemble": true} joins segments
                        until the record is whole; {"records": true}, with it, joins a ClientHello spread over several
                        records; {"partial": true} reads a record cut short as far as it goes; {"packets": N} goes on
                        reading, each packet by itself, up to the N-th, unless one it cannot read is longer than
                        "gives_up_over" bytes
  rules                 tried in order; the first that matches a connection holds for the rest of it

A rule has a name, "when" (all of these must hold) and "do":
  when.proto      "tcp", "udp" or "icmp" (pings)
  when.port       server ports;       when.not_port  the opposite
  when.address    server prefixes;    when.not_address  the opposite, for an allowlist
  when.name       TLS server names, as shell patterns;  when.not_name  the opposite (the client's first data was read,
                  and it is no ClientHello that names one of these)
  when.ech        true: the ClientHello has the Encrypted Client Hello extension
  when.host       the Host of an HTTP request, as patterns
  when.dns_tcp    names asked over TCP port 53
  when.quic_name  names in the ClientHello of a QUIC version 1 Initial, read from a flow's first datagram alone;
                  when.client_port_above  true: only where the client's port is larger than the server's
  when.quic_bytes a datagram of at least that many bytes with QUIC version 1's long header
  when.unknown_protocol  N: none of the client's first N data packets fits a known protocol (packet.known_protocol)
  when.dns        names asked over UDP port 53, as patterns;  when.dns_type  "A", "AAAA"
  when.nxdomain   true: the resolver's answer that such a name does not exist, not the question
  do.action       "silence"   drops the packet and what follows; "direction": "both" (default) or "to-server";
                              "after_packets": N lets N more packets of the connection pass first
                  "reset"     a forged TCP reset to each of "to" (default both ends); what follows is dropped
                  "turn"      lets the packet through and turns every packet of the server's that follows into a reset
                              with its payload gone
                  "page"      forges the server's answer, "body", with "flags" "fin" or "reset", then, with "then":
                              "reset", a reset; what follows is dropped
                  "answer"    forges a DNS answer: "addresses", "ttl", "authoritative"; "race": true lets the question
                              through as an on-path injector must, so that the real answer follows the forged one
                  "nxdomain"  forges the answer that the name does not exist ("race" as above)
                  "divert"    sends the connection to another server, "to" (an IPv4 and an IPv6 address), whose answers
                              come back as if from the one asked
                  "cut"       lets "bytes" of TCP payload from the server through, then silence both ways
                  "rate"      drops what exceeds "bits_per_second" with "burst_bytes", each direction on its own
  do.trigger_passes  silence and reset: the packet that triggered still goes on (default false)
  probability     of acting on a connection that matches, decided once per connection from the seed
  every           {"seconds", "of"}: the rule acts only in the first "seconds" of every "of" since the box began
  residual        after acting: {"seconds", "tuple": 3 or 4, "refresh", "after"}: every packet from the client to the
                  same server address and port (and from the same client port, for 4) is dropped until the time is over;
                  "refresh": true starts the time again at each packet dropped; "after" is how long the box takes to
                  begin (default 0). The connection that triggered it is dropped by the same time and no longer, unless
                  do.direction is "both"

What it does not read, and passes: IPv6 extension headers, ICMP that is no ping."""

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
ACTIONS = {"silence", "reset", "turn", "page", "answer", "nxdomain", "divert", "cut", "rate"}
# What a rule can only know once the client has said something, over TCP and over UDP.
SAID_TCP = {"name", "not_name", "ech", "host", "dns_tcp"}
SAID_UDP = {"quic_name"}
WHEN = {"proto", "port", "not_port", "address", "not_address", "dns", "dns_type", "nxdomain", "client_port_above",
        "quic_bytes", "unknown_protocol"} | SAID_TCP | SAID_UDP
DO = {"action", "direction", "after_packets", "to", "body", "flags", "then", "addresses", "ttl", "authoritative", "race",
      "bytes", "bits_per_second", "burst_bytes", "trigger_passes"}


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
        extra = set(spec) - {"name", "when", "do", "probability", "every", "residual"}
        extra |= set(spec["when"]) - WHEN | set(spec["do"]) - DO
        if extra or spec["do"]["action"] not in ACTIONS:
            raise ValueError(f"rule {spec.get('name')}: unknown {sorted(extra) or spec['do']['action']}")
        self.name, self.when, self.do = spec["name"], spec["when"], spec["do"]
        self.action = self.do["action"]
        self.probability, self.residual = spec.get("probability", 1), spec.get("residual")
        self.nets = [ipaddress.ip_network(n) for n in self.when.get("address", self.when.get("not_address", []))]
        self.every = spec.get("every")
        self.over_tcp, self.over_udp = SAID_TCP & set(self.when), SAID_UDP & set(self.when)
        self.about_dns = "dns" in self.when
        self.seen = 0
        if self.action in ("reset", "turn", "page") and not self.over_tcp and self.when.get("proto") != "tcp":
            raise ValueError(f"rule {self.name}: only TCP can be reset")
        if self.action == "page" and "host" not in self.when:
            raise ValueError(f"rule {self.name}: a page answers an HTTP request, so it needs when.host")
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

    def matches_said(self, flow):
        """Whether what the client said first, once read, is what the rule is about."""
        said, when = flow.said, self.when
        if not self.over_tcp and not self.over_udp:
            return True
        if said is None:
            return False
        kind, name, ech = said
        known = isinstance(name, str)
        return all((
            "name" not in when or kind == "tls" and known and named(name, when["name"]),
            "not_name" not in when or not (kind == "tls" and known and named(name, when["not_name"])),
            "ech" not in when or kind == "tls" and ech,
            "host" not in when or kind == "http" and known and named(name, when["host"]),
            "dns_tcp" not in when or kind == "dns" and known and named(name, when["dns_tcp"]),
            "quic_name" not in when or kind == "quic" and known and named(name, when["quic_name"]),
        ))

    def matches_packet(self, flow, p, up):
        when = self.when
        if "quic_bytes" in when and not (up and p.size >= when["quic_bytes"] and pk.is_quic_v1(p.payload)):
            return False
        if "client_port_above" in when and flow.cport <= flow.sport:
            return False
        return "unknown_protocol" not in when or up and not flow.fits and flow.spoke >= when["unknown_protocol"]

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
        self.said = None            # what the client said first, once read: (kind, name or NO_NAME, ech)
        self.spoke = 0              # the client's data packets
        self.fits = False           # whether one of them fitted a known protocol
        self.passes = 0             # packets that still pass before a silence
        self.diverted = None        # the server its packets go to instead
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
        extra = set(policy) - {"mode", "about", "source", "seed", "fragments", "hello", "rules"}
        extra |= set(policy.get("hello", {})) - {"reassemble", "records", "partial", "packets", "gives_up_over"}
        if extra:
            raise ValueError(f"unknown in the policy: {sorted(extra)}")
        self.seed = policy.get("seed", 0)
        self.fragments = policy.get("fragments", "pass")
        self.reads = {"reassemble": False, "records": False, "partial": False, "packets": 1, "gives_up_over": 0,
                      **policy.get("hello", {})}
        self.rules = [Rule(spec) for spec in policy["rules"]]
        if any(rule.residual and rule.residual["tuple"] not in (3, 4) for rule in self.rules):
            raise ValueError("a residual block's tuple is 3 or 4")
        self.log, self.inject, self.now = log, inject, now
        self.clients = [ipaddress.ip_network(net) for net in labmap.CLIENT_NETS]
        self.is_client = {}
        self.began = now()
        self.flows = {}
        self.diverted = {}          # (protocol, client, its port, the other server, port) -> the connection
        # Residual blocks: (client, client port or None, server, server port) -> [end, rule, begin].
        self.blocks = {}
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
        if flow.said and isinstance(flow.said[1], str):
            more["name"] = flow.said[1]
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
            verdict = not (self.fragments == "drop" and pk.is_fragment(raw))
        else:
            verdict = self.decide(p)
        self.counts["passed" if verdict else "dropped"] += 1
        return verdict

    def decide(self, p):
        up = self.from_client(p.src)
        ends = (p.src, p.sport, p.dst, p.dport) if up else (p.dst, p.dport, p.src, p.sport)
        key = (p.proto, *ends)
        if not up and key in self.diverted:
            self.send(pk.readdressed(p, self.diverted[key].server, p.dst))
            return False
        flow = self.flows.get(key)
        opens = p.proto == pk.TCP and up and p.flags & (pk.SYN | pk.ACK) == pk.SYN
        if flow is None or opens and flow.first_seq != p.seq:
            flow = self.flows[key] = Flow(*ends, pk.NAMES[p.proto], p.seq)
        if up and self.blocked(flow):
            return False
        if ("up" if up else "down") in flow.drops:
            return False
        if up and p.size:
            flow.spoke += 1
            flow.fits = flow.fits or pk.known_protocol(p.payload)
        if flow.rule is None:
            if p.proto == pk.UDP and flow.sport == labmap.DNS_PORT:
                message = pk.dns(p.payload)
                for rule in self.rules:
                    if rule.about_dns and self.on(rule) and rule.matches_flow(flow) and \
                            rule.matches_dns(message, up) and self.acts(rule, flow):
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

    def on(self, rule):
        """Whether a rule that keeps hours is on."""
        return not rule.every or (self.now() - self.began) % rule.every["of"] < rule.every["seconds"]

    def blocked(self, flow):
        for key in ((flow.client, None, flow.server, flow.sport), flow.key4()):
            block = self.blocks.get((flow.proto, *key))
            if block is None:
                continue
            if self.now() >= block[0]:
                del self.blocks[(flow.proto, *key)]
                continue
            if self.now() < block[2]:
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
        if up and flow.said is None and p.size:
            if flow.proto == "tcp":
                self.read_first(flow, p)
            elif flow.proto == "udp":
                hello = pk.quic_hello(p.payload) if any(rule.over_udp for rule in self.rules) else None
                flow.said = ("quic", hello.name, hello.ech) if hello else (None, pk.NO_NAME, False)
        for rule in self.rules:
            if not rule.about_dns and self.on(rule) and rule.matches_flow(flow) and rule.matches_said(flow) and \
                    rule.matches_packet(flow, p, up) and self.acts(rule, flow):
                return rule
        return None

    def read_first(self, flow, p):
        """Reads what the client says first over TCP, as far as the policy's box can."""
        data, nothing = p.payload, (None, pk.NO_NAME, False)
        if self.reads["reassemble"]:
            flow.hello.setdefault((p.seq - flow.first_seq - 1) & 0xFFFFFFFF, data)
            data = b""
            while len(data) in flow.hello and flow.hello[len(data)]:
                data += flow.hello[len(data)]
        if flow.sport == labmap.DNS_PORT:
            asked = pk.dns(data[2:])
            flow.said = ("dns", asked.name, False) if asked else nothing
            return
        host = pk.http_host(data)
        if host is not pk.NO_NAME:
            flow.said = ("http", host, False)
            return
        if self.reads["records"]:
            data = pk.joined_records(data)
        found = pk.client_hello(data, self.reads["partial"])
        if isinstance(found.name, str) or found.ech:
            flow.said = ("tls", found.name, found.ech)
        elif self.reads["reassemble"]:
            if found.name is not pk.MORE or len(data) > LONGEST_HELLO:
                flow.said = nothing
        elif flow.spoke >= self.reads["packets"] or p.size > self.reads["gives_up_over"]:
            flow.said = nothing

    def start(self, rule, flow, p):
        """The rule's first act on a connection; None when the packet still goes through the rule's own count."""
        passes = rule.do.get("trigger_passes", False)
        if rule.residual:
            cport = flow.cport if rule.residual["tuple"] == 4 else None
            begin = self.now() + rule.residual.get("after", 0)
            self.blocks[(flow.proto, flow.client, cport, flow.server, flow.sport)] = \
                [begin + rule.residual["seconds"], rule, begin]
        if rule.action == "silence" and "after_packets" in rule.do:
            flow.passes = rule.do["after_packets"]
            return True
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
        if rule.action == "page":
            self.page(rule, p)
            flow.drops = ("up", "down")
            self.note(flow, rule, "page")
            return False
        if rule.action == "divert":
            to, = (address for address in rule.do["to"] if (":" in address) == (":" in flow.server))
            flow.diverted = to
            self.diverted[(p.proto, flow.client, flow.cport, to, flow.sport)] = flow
            self.note(flow, rule, "divert", to=to)
        return None

    def page(self, rule, p):
        """The server's forged answer to the request in p, then, if the rule says so, a reset."""
        body, last = rule.do["body"].encode(), {"fin": pk.FIN | pk.PSH, "reset": pk.RST}[rule.do["flags"]]
        ends = (p.dst, p.dport, p.src, p.sport)
        self.send(pk.tcp_packet(*ends, p.ack, p.seq + p.size, last | pk.ACK, body))
        if rule.do.get("then") == "reset":
            self.send(pk.tcp_packet(*ends, p.ack + len(body) + 1, p.seq + p.size, pk.RST | pk.ACK))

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
            forged = pk.dns_answer(message, rule.do["addresses"], rule.do["ttl"],
                                   authoritative=rule.do.get("authoritative", False))
        self.note(flow, rule, "rewritten" if rule.when.get("nxdomain") else "forged", name=message.name)
        if rule.when.get("nxdomain"):
            self.send(pk.udp_packet(p.src, p.sport, p.dst, p.dport, forged))
            return False
        self.send(pk.udp_packet(p.dst, p.dport, p.src, p.sport, forged))
        return rule.do.get("race", False)

    def go_on(self, flow, p, up):
        do = flow.rule.do
        if flow.diverted:
            self.send(pk.readdressed(p, p.src, flow.diverted))
            return False
        if "after_packets" in do:
            if flow.passes == 0:
                flow.drops = ("up", "down")
                self.note(flow, flow.rule, "silence")
                return False
            flow.passes -= 1
        elif flow.rule.action == "turn" and not up:
            self.note(flow, flow.rule, "turn")
            self.send(pk.tcp_packet(p.src, p.sport, p.dst, p.dport, p.seq, p.ack, pk.RST | pk.ACK))
            return False
        elif flow.rule.action == "cut" and not up:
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
    signal.signal(signal.SIGHUP, lambda *_: theirs.send(b"p"))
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
            if ours.recv(1) == b"x":
                break
            # Another policy in the same file: everything the box knew of the connections so far is forgotten.
            with open(sys.argv[1]) as file:
                policy = json.load(file)
            box = Box(policy, box.log, inject)
            print(json.dumps({"did": "policy", "mode": policy["mode"], "wall": time.time()}), file=out)
            open(sys.argv[1] + ".read", "w").close()
    print(json.dumps({"did": "end", "mode": policy["mode"], "lost": queue.lost(), **box.counts}), file=out)


if __name__ == "__main__":
    main()
