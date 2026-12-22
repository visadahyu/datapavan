#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The plan of one run: which tests, against which servers, how often, how far apart, in what order, and when to stop.
rule.py reads what comes of exactly this plan and of no other.

    python3 -I plan.py SEED           the parts of a run, as the client (client/) reads them

A run has parts, one after the other, each a run of the client with its own numbers. An arm is one test against one
server, tried once a round; its name says all of it:  TEST@HOST:PORT/FAMILY,  and TEST@HOST:PORT/FAMILY>c  is the control
name on the same server and port after that arm's first failure.

  dns-x, dns-x6, dns-c, dns-c6     the tested name and the control name, A and AAAA (6), over UDP
  dns-m, dns-w                     two names that do not exist, the second begins with www
  dns-who                          a name each resolver answers with its own address
  dnst-x, dnst-c; doh-x, doh-x6    over TCP; from a resolver over HTTPS
  tls-x, tls-c, tls-n              a TLS connection that shows the tested name, the control name, a third name
  tls-e                            the control name with the Encrypted Client Hello extension
  http-x, http-c                   an HTTP request with that Host
  quic-x, quic-c                   a QUIC connection with that name
  lines                            three lines of no known protocol
  udp                              a datagram, sent back
  get-x, get-c                     a TLS connection with that name and a transfer of BYTES from the server

How the servers are shared out, so that no name's block falls on another name's try (the client refuses anything else),
and still a name, a server and a port are told apart: the tested and the control name change places over two servers and
two ports, so that each server and each port has both; what follows the first failure puts both on one server and port."""

import os
import sys

sys.dont_write_bytecode = True
sys.path[:0] = [os.path.dirname(os.path.abspath(__file__)), os.path.dirname(os.path.dirname(os.path.abspath(__file__)))]
import labmap  # noqa: E402

# --- What is looked for, from which the numbers of tries follow (exact.py: tries_for) ---
# The smallest share of connections a published box is seen to block, each on its own: Wu et al., USENIX Security 2023, 6.3.
LEAST_SHARE_OF_NAMES = 0.263
# Everything that is not blocked by a name: no box is published that does so to only a part. One in two is the lab's.
LEAST_SHARE = 0.5

# --- Rounds: tries of each arm. With two servers and two IP families an arm of a name has 24 tries in 6 rounds: a box that
# blocks 26.3 % would let all of them pass once in 1,500 runs, all but one once in 160. ---
DNS_ROUNDS = 6
NAME_ROUNDS = 6
# 8 tries of each over both families, 16 where two servers are asked: one of 0.5 passes all 8 once in 256 runs. More would
# not fit the tier's bytes, since the client charges 16 kB for each try that fails.
TCP_ROUNDS = 4
SHAPE_ROUNDS = 4
# A lost datagram is not sent again, so more of them.
UDP_ROUNDS = 8
# Three rounds as N4 has them; two servers or two ports in each make 6 transfers against 6: the slowest six are the same
# six by chance once in 924. Kakhki et al. (5.5) see no gain past 2 or 3 repeats.
TRANSFER_ROUNDS = 3

# --- Times, in milliseconds ---
# From one try's start to the next one's to the same server and port. Two tries in one burst of loss say one thing twice;
# bursts on radio links last well under a second. No source gives a better number; longer does not fit the tier's time.
SPACING = 3000
DNS_SPACING = 700
TCP_SPACING = 1500
UDP_SPACING = 1500
# The longest silence. TCP sends its first packet again after 1 s and its data after 0.2, 0.4, 0.8 and 1.6 s: with 3 s the
# loss of one first packet, or of three packets with data, does not end a try. A fourth second would be charged a fifth more.
SILENCE = 3000
# A transfer held to 650 bytes a second (Xue et al., IMC 2022, 5.2) still moves within the sender's longest pause of 6.4 s,
# where one that was cut never does again. Between the two lies what the word "stopped" means here.
TRANSFER_SILENCE = 8000
LONGEST_TRY = 12_000
LONGEST_TRANSFER = 20_000
# A forged answer comes before the real one by up to the way to the resolver and back; the lab's is a millisecond.
SECOND_ANSWER = 500
# After the first failure of an arm whose name is in question: the control name at once, three times, and again when a
# residual block of 180 s (Wu et al., 4.4; Zohaib et al., USENIX Security 2025) is over. The first three may start its time
# again, the last at 11 s and what TCP sends again 3 s later: so 205 s, which is 14 s past that.
AFTER = (1000, 6000, 11_000, 205_000, 208_000, 211_000)
EARLY = 3

# --- Bytes ---
# At 140 kbit/s (Xue et al., IMC 2021: 130 to 150) it takes 11 s; past every reported cut (15 to 20 kB) and past the bursts
# most policers let through (30 kB or more in 90 % of the traces, Flach et al., SIGCOMM 2016). 18 of them fit the tier's time
# even when each is held to that rate.
BYTES = 196_608
DATAGRAM = 100

# --- Tries at once ---
# Arms that wait for 205 s hold one each (14 at most in "name", 4 in "shape"), and a few more go on beside them.
AT_ONCE = {"dns": 4, "dns-tcp": 4, "name": 20, "shape": 8, "udp": 8, "transfer": 1}

# --- Caps: bytes and seconds of the tiers dns, name, address, udp, transfer in each part. Their sums are within N4's
# caps for a network that is not metered: 200 kB and 90 s, 1.5 MB and 360 s, 200 kB and 120 s, 150 kB and 120 s, 20 MB and
# 240 s; 22 MB and 900 s in all. There is no plan for a metered network: its caps do not hold these numbers of tries. ---
NONE = (0, 0)
CAPS = {
    "dns": ((50_000, 55), NONE, NONE, NONE, NONE),
    "dns-tcp": ((150_000, 35), NONE, NONE, NONE, NONE),
    "name": (NONE, (1_200_000, 300), NONE, NONE, NONE),
    "shape": (NONE, (300_000, 60), (100_000, 40), NONE, NONE),
    "udp": (NONE, NONE, NONE, (100_000, 60), NONE),
    "transfer": (NONE, NONE, NONE, NONE, (8_000_000, 240)),
}
PARTS = tuple(CAPS)

# --- Names and servers: the lab's (labmap.py). ---
NAMES = {"x": labmap.LISTED, "c": labmap.ORDINARY, "n": "third." + labmap.DOMAIN, "e": labmap.ORDINARY,
         "m": labmap.MISSING, "w": labmap.WWW_MISSING, "who": labmap.WHOAMI}
FAMILIES = (4, 6)


class Arm:
    """One arm, from its name."""

    def __init__(self, label):
        self.label = label
        self.after = label.removesuffix(">c") if label.endswith(">c") else None
        test, where = (self.after or label).split("@")
        self.kind, _, name = test.partition("-")
        self.type = "AAAA" if name.endswith("6") else "A"
        self.name = "c" if self.after else name.removesuffix("6")
        self.host, where = where.split(":")
        port, family = where.split("/")
        self.port, self.family = int(port), int(family)


def _over(words, families=FAMILIES):
    return [f"{word}/{family}" for word in words.split() for family in families]


ARMS = {
    "dns": _over("dns-x@net:53 dns-x6@net:53 dns-c@net:53 dns-c6@net:53 dns-m@net:53 dns-w@net:53 dns-who@out:53"),
    "dns-tcp": _over("dnst-x@net:53 dnst-c@net:53") + ["doh-x@out:443/4", "doh-x6@out:443/4", "doh-x@out:443/6",
                                                      "doh-x6@out:443/6"],
    "name": _over("tls-x@a:443 tls-x@b:8443 tls-c@b:443 tls-c@a:8443 tls-n@c:443 tls-c@c:8443 "
                  "http-x@a:80 http-x@c:80 http-c@b:80 http-c@page:80 quic-x@a:443 quic-x@b:443 quic-c@c:443"),
    "shape": _over("tls-e@a:8443 tls-e@b:443 lines@b:80 lines@page:80"),
    "udp": _over("udp@a:5000 udp@b:5000 udp@c:5000 udp@c:443"),
    # One IP family, as N4 has it; the other's transfers are not looked at.
    "transfer": _over("get-x@a:443 get-x@b:8443 get-c@b:443 get-c@a:8443 get-c@c:443 get-c@c:8443", (4,)),
}
# The arms whose failure calls for the control name on the same server and port.
FOLLOWED = ("tls-x", "tls-n", "tls-e", "http-x", "quic-x")
TIER = {"dns": "dns", "dnst": "dns", "doh": "dns", "lines": "address", "udp": "udp", "get": "transfer"}
KIND = {"dnst": "dns-tcp", "get": "down", "udp": "datagram"}
ROUNDS = {"dns": DNS_ROUNDS, "dns-tcp": TCP_ROUNDS, "name": NAME_ROUNDS, "shape": SHAPE_ROUNDS, "udp": UDP_ROUNDS,
          "transfer": TRANSFER_ROUNDS}
SPACINGS = {"dns": DNS_SPACING, "dns-tcp": TCP_SPACING, "name": SPACING, "shape": SPACING, "udp": UDP_SPACING, "transfer": 0}


def followed(label):
    return label.split("@")[0] in FOLLOWED


def settings(part, seed):
    """A part's numbers. Its own seed comes from the run's, so that no two parts share an order."""
    long = part == "transfer"
    return {"seed": seed * len(PARTS) + PARTS.index(part), "tries": ROUNDS[part], "spacing_ms": SPACINGS[part],
            "at_once": AT_ONCE[part], "silence_ms": TRANSFER_SILENCE if long else SILENCE, "second_answer_ms": SECOND_ANSWER,
            "longest_try_ms": LONGEST_TRANSFER if long else LONGEST_TRY}


def line(label):
    """What the client is told of an arm."""
    arm = Arm(label)
    address = labmap.address(arm.host, arm.family)
    kind = "tls" if arm.kind == "get" and arm.after else arm.kind
    said = {"label": label, "tier": TIER.get(kind, "name"), "kind": KIND.get(kind, kind),
            "remote": f"{address}:{arm.port}" if arm.family == 4 else f"[{address}]:{arm.port}"}
    if kind in ("dns", "dnst", "doh", "tls", "http", "quic", "get"):
        said["name"] = NAMES[arm.name]
    if kind in ("dns", "dnst", "doh"):
        said["type"] = arm.type
    if kind == "doh":
        said["resolver"] = labmap.RESOLVER
    said |= {"get": {"bytes": BYTES}, "udp": {"bytes": DATAGRAM, "late_seconds": 0}, "lines": {"pause_ms": 0}}.get(kind, {})
    if arm.name == "e":
        said["ech_grease"] = "true"
    if arm.after:
        said["only_after"] = "true"
    elif followed(label):
        said |= {"follow": label + ">c", "follow_ms": ",".join(map(str, AFTER))}
    return said


def written(part, seed, families=FAMILIES):
    """The text the client reads. Without a family its arms are left out, and rule.py is told so."""
    caps = CAPS[part]
    whole = tuple(map(sum, zip(*caps)))
    words = {**settings(part, seed), "caps": ",".join(f"{size}/{seconds}" for size, seconds in (*caps, whole))}
    arms = [label for label in ARMS[part] if Arm(label).family in families]
    arms += [label + ">c" for label in arms if followed(label)]
    lines = [("settings", words), ("around", {}), *(("arm", line(label)) for label in arms)]
    return "".join("\t".join([what, *(f"{key}={value}" for key, value in fields.items())]) + "\n" for what, fields in lines)


if __name__ == "__main__":
    if len(sys.argv) != 2 or not sys.argv[1].isdigit():
        sys.exit(__doc__)
    for part in PARTS:
        print(f"== {part}")
        print(written(part, int(sys.argv[1])), end="")
