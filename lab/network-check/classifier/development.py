#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The development set: the networks the rule is tuned on, and what is true of each.

    python3 -I development.py OUT        writes OUT/list.jsonl (run.py reads it) and OUT/truth.jsonl (score.py reads it)

They are the published modes (../modes), alone and beside confounders, and confounders with no blocking at all. The networks
the rule is judged on are others', written by someone who does not know it, and are not in this repository.

A mode's truth is written by hand from what the mode's file says (MODES): "acts", the kinds a right answer names; "may",
what is as true of it but not another act of the network (a server refused is also an encrypted resolver refused, when it
stands there). A mode's family is what is left out together when a threshold is tuned (tune.py)."""

import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.dont_write_bytecode = True

# mode: (its family, the kinds that act, what may be named beside them)
MODES = {
    "address-reset": ("address", ["address"], []),
    "address-silence": ("address", ["address"], []),
    "allow-address": ("address", ["address"], ["encrypted-dns"]),
    "allow-name": ("allowed", ["tls-other-names"], ["encrypted-dns", "tls-name"]),
    "allow-protocol": ("allowed", ["unknown-protocol"], []),
    "chance": ("by chance", ["tls-name"], []),
    "hours": ("by chance", ["tls-name"], []),
    "combined": ("combined", ["dns-address", "tls-name", "udp-port"], ["quic"]),
    "cut": ("transfer", ["cut-path"], []),
    "rate": ("transfer", ["slow-name"], []),
    "rate-hard": ("transfer", ["slow-name"], []),
    "rate-range": ("transfer", ["slow-path"], []),
    "dns-diverted": ("dns", ["dns-intercepted"], []),
    "dns-forged": ("dns", ["dns-address"], []),
    "dns-forged-race": ("dns", ["dns-address"], []),
    "dns-nxdomain": ("dns", ["dns-no-such-name"], []),
    "dns-nxdomain-race": ("dns", ["dns-no-such-name"], []),
    "dns-nxdomain-rewritten": ("dns", ["dns-made-up"], []),
    "dns-tcp-reset": ("dns", ["dns-tcp"], []),
    "doh-address": ("encrypted", ["encrypted-dns"], []),
    "doh-name": ("encrypted", ["encrypted-dns"], []),
    "ech": ("encrypted", ["tls-ech"], []),
    "ech-with-name": ("encrypted", ["tls-ech"], []),
    # No test sends a datagram in pieces: a link with a small largest packet loses them too.
    "fragments": ("unseen", [], []),
    "host-page": ("host", ["http-host"], []),
    "host-page-reset": ("host", ["http-host"], []),
    "host-reset": ("host", ["http-host"], []),
    "name-reset": ("name", ["tls-name"], []),
    "name-reset-partial": ("name", ["tls-name"], []),
    "name-reset-patient": ("name", ["tls-name"], []),
    "name-reset-reassembled": ("name", ["tls-name"], []),
    "name-reset-records": ("name", ["tls-name"], []),
    "name-silence": ("name", ["tls-name"], []),
    "name-silence-later": ("name", ["tls-name"], []),
    "name-turned": ("name", ["tls-name"], []),
    "pass": ("none", [], []),
    "port": ("address", ["port"], []),
    "portal": ("portal", ["http-any-host"], []),
    "quic": ("udp", ["quic"], []),
    "quic-name": ("udp", ["quic-name"], []),
    "quic-name-residual": ("residual", ["quic-name", "residual"], []),
    "residual": ("residual", ["tls-name", "residual"], []),
    "residual-refreshed": ("residual", ["tls-name"], []),
    "udp-all": ("udp", ["udp"], []),
    "udp-port": ("udp", ["udp-port"], ["quic"]),
}
# Networks of this set alone: what the published modes leave out and the review of the rule found it blind to. Each is a mode
# and what is true of it, as above.
LISTED = ["listed.lab.test"]
NEAR, FAR = ["198.51.100.0/24", "2001:db8:2::/64"], ["203.0.113.0/24", "2001:db8:3::/64"]
FORGED = {"action": "answer", "addresses": ["203.0.113.80", "2001:db8:3::80"], "ttl": 60}
LASTS = {"seconds": 180, "tuple": 3}
OWN = {
    "udp-far": (("udp", ["udp-address"], ["quic"]),
                {"when": {"proto": "udp", "not_port": [53], "address": FAR}, "do": {"action": "silence"}}),
    "udp-near": (("udp", ["udp-address"], ["quic"]),
                 {"when": {"proto": "udp", "not_port": [53], "address": NEAR}, "do": {"action": "silence"}}),
    "udp-chance": (("udp", ["udp"], ["quic", "udp-port"]),
                   {"when": {"proto": "udp", "not_port": [53]}, "do": {"action": "silence"}, "probability": 0.9}),
    "rate-chance": (("transfer", ["slow-name"], []),
                    {"when": {"proto": "tcp", "name": LISTED}, "do": {"action": "rate", "bits_per_second": 140_000,
                                                                      "burst_bytes": 10_000}, "probability": 0.5}),
    "dns-residual": (("residual", ["dns-address", "residual"], ["dns-no-answer"]),
                     {"when": {"dns": LISTED}, "do": FORGED, "residual": LASTS}),
    "cut-residual": (("residual", ["cut-name", "residual"], []),
                     {"when": {"proto": "tcp", "name": LISTED}, "do": {"action": "cut", "bytes": 16_384}, "residual": LASTS}),
}


def both(words):
    return ["--down", words, "--up", words]


# Confounders, in lab.sh's words. The values are the lab's: from a good link to one that is hardly of use.
CONFOUNDERS = {
    "loss-2": both("loss 2%"),
    "loss-5": both("delay 30ms loss 5%"),
    "loss-10": both("delay 20ms loss 10%"),
    "loss-20": both("loss 20%"),
    "bursts": both("delay 25ms loss gemodel 1% 20% 70% 0.1%"),
    "delay-300": both("delay 150ms 30ms"),
    "delay-600": both("delay 300ms"),
    "reordered": both("delay 20ms 15ms reorder 25% 50%"),
    "twice": both("delay 10ms duplicate 10%"),
    "broken": both("delay 10ms corrupt 3%"),
    "slow-1000": ["--down", "delay 30ms rate 1mbit limit 60", "--up", "delay 30ms rate 500kbit limit 60"],
    "slow-256": ["--down", "delay 40ms rate 256kbit limit 40", "--up", "rate 128kbit limit 40"],
    "slow-140": ["--down", "delay 40ms rate 140kbit limit 30", "--up", "rate 140kbit limit 30"],
    "shaped": ["--down", "tbf rate 2mbit burst 16kb latency 400ms", "--up", "tbf rate 500kbit burst 16kb latency 400ms"],
    "small": ["--mtu", "1280"],
    "small-mute": ["--mtu", "1280", "--mute"],
    "translated": ["--nat", "20", "60"],
    "split": ["--split"],
    "split-loss": ["--split", *both("delay 30ms loss 5%")],
    # Down for seconds at a time: few packets are sent then, and the path comes back after some of them.
    "outages": both("loss gemodel 0.5% 3% 100% 0%"),
    "radio": ["--nat", "30", "120", "--down", "delay 45ms 20ms loss 3% rate 4mbit limit 80", "--up",
              "delay 45ms 20ms loss 3% rate 1mbit limit 80"],
}
# Which confounders each mode is put beside: hard ones in turn, so that each family meets several.
BESIDE = ("loss-5", "radio", "split", "loss-10", "slow-256", "small-mute", "bursts", "delay-600", "slow-1000", "split-loss")


def networks():
    """(name, group, mode, confounder or None, seed)"""
    for mode in MODES:
        yield mode, "alone", mode, None, 1
    for name in CONFOUNDERS:
        for seed in (2, 3):
            yield f"pass+{name}+{seed}", "confounders alone", "pass", name, seed
    modes = [mode for mode, (family, *_) in MODES.items() if family != "none"]
    for place, mode in enumerate(modes):
        for step, seed in ((0, 4), (3, 5), (7, 6)):
            name = BESIDE[(place + step) % len(BESIDE)]
            yield f"{mode}+{name}", "beside confounders", mode, name, seed
    for name in OWN:
        yield name, "alone", name, None, 14
    for name in ("loss-5", "radio", "slow-1000"):
        yield f"udp-far+{name}", "beside confounders", "udp-far", name, 15
    # The published chance is where the number of tries is decided: once is too few to see it. The box draws by its policy's
    # own seed and the connection's number, so a second run of one policy is the same draw: each gets a seed of its own.
    for seed in range(7, 13):
        yield f"chance+{seed}", "alone", "chance", None, seed


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(out, "list.jsonl"), "w") as listed, open(os.path.join(out, "truth.jsonl"), "w") as truth:
        for name, group, mode, confounder, seed in networks():
            policy = os.path.join(HERE, "..", "modes", mode + ".json")
            truth_of, rule = OWN.get(mode, (MODES.get(mode), None))
            if rule:
                said = {"mode": mode, "seed": seed, "rules": [{"name": mode, **rule}]}
            else:
                with open(policy, encoding="utf-8") as file:
                    said = json.load(file)
            if rule or "seed" in said and name != mode:
                policy = os.path.join(out, "policies", name + ".json")
                os.makedirs(os.path.dirname(policy), exist_ok=True)
                with open(policy, "w", encoding="utf-8") as file:
                    json.dump({**said, "seed": seed}, file)
            policy = os.path.relpath(os.path.realpath(policy), os.path.realpath(out))
            print(json.dumps({"name": name, "policy": policy, "seed": seed, "lab": CONFOUNDERS.get(confounder, [])}),
                  file=listed)
            family, acts, may = truth_of
            print(json.dumps({"name": name, "family": group, "mode_family": family, "acts": acts, "may": may}), file=truth)


if __name__ == "__main__":
    main()
