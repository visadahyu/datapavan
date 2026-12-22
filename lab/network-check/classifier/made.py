#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Writes a run's lines as the client would, for a network that is only described: for the rule's own tests, and for
counting how often chance alone would mislead it (tune.py). No packet is sent, and nothing here is a result of the lab."""

import json
import os
import sys

sys.dont_write_bytecode = True
sys.path[:0] = [os.path.dirname(os.path.abspath(__file__)), os.path.dirname(os.path.dirname(os.path.abspath(__file__)))]
import labmap  # noqa: E402
import plan  # noqa: E402

SILENT = {"how": "timeout", "stage": "handshake"}
RESET = {"how": "reset", "stage": "handshake"}
NO_WAY_IN = {"how": "timeout", "stage": "connect"}
REFUSED = {"how": "refused", "stage": "connect"}
PAGE = {"said": "<html>not here</html>"}
SKIPPED = {"why": "bytes"}


def answer(name, kind, host):
    if name == labmap.WHOAMI:
        return 0, [labmap.address(host, 4 if kind == "A" else 6)]
    if name not in labmap.ZONE:
        return 3, []
    return 0, [labmap.address(labmap.ZONE[name], 4 if kind == "A" else 6)]


def curve(rate, size, took=None):
    """A transfer at so many bytes a millisecond, up to `size`."""
    total = took or size / rate
    return [[round(total * part / 10, 1), int(size * part / 10)] for part in range(1, 11)]


def went(label, number, at, change):
    """One try's line: the honest one, with what the network changes of it."""
    arm = plan.Arm(label)
    line = {"try": label, "round": number, "at_ms": round(at, 1), "how": "done", "family": arm.family}
    if arm.after:
        line["after"] = arm.after
    if "why" in change:
        return {**line, "how": "not run", "why": change["why"]}
    line |= {"ms": 40.0, "stage": "answer", "cport": 40000, "sent": 400, "wire": 1400}
    done = change.get("how", "done") == "done"
    if arm.kind in ("dns", "dnst", "doh"):
        if done:
            line["rcode"], line["addresses"] = answer(plan.NAMES[arm.name], arm.type, arm.host)
    elif arm.kind == "get" and not arm.after:
        line |= {"bytes": plan.BYTES, "status": 200, "curve": curve(2000, plan.BYTES + 1700)}
    elif arm.kind in ("tls", "http") and done:
        line |= {"bytes": 26, "status": 200, "said": f"answered by {labmap.address(arm.host, arm.family)}"}
    elif arm.kind == "quic" and done:
        line |= {"bytes": 26, "said": f"answered by {labmap.address(arm.host, arm.family)}"}
    if not done and "ms" not in change:
        line["ms"] = float(plan.SILENCE) if change["how"] == "timeout" else 30.0
    return {**line, **change}


def summary(label, tries):
    ran = [line for line in tries if "why" not in line]
    ended = {}
    for line in ran:
        if line["how"] != "done":
            key = f"{line['stage']} {line['how']}"
            ended[key] = ended.get(key, 0) + 1
    at = [line["at_ms"] for line in ran]
    return {"label": label, "tries": len(ran), "done": sum(line["how"] == "done" for line in ran),
            "not_run": len(tries) - len(ran), "ended": ended, "first_ms": min(at, default=None), "last_ms": max(at, default=None)}


def part(name, seed, network, families=plan.FAMILIES, unix=0):
    """A part's lines, as objects. network(arm, number) gives what it changes of the honest line, or nothing."""
    words = plan.settings(name, seed)
    head = {"unix_ms": unix, **{key: words[key] for key in ("seed", "tries", "spacing_ms", "at_once", "silence_ms",
                                                            "longest_try_ms")},
            "forbidden": None, "around": dict.fromkeys(("captive_portal", "validated", "another_vpn", "metered", "roaming",
                                                        "private_dns", "ipv4", "ipv6"))}
    said, summaries = [{"run": head}], []
    for label in plan.ARMS[name]:
        if plan.Arm(label).family not in families:
            continue
        own = [went(label, number, number * 3000, network(plan.Arm(label), number) or {})
               for number in range(plan.ROUNDS[name])]
        said += own
        line = {"summary": summary(label, own)}
        if plan.followed(label):
            failed = [one for one in own if one["how"] not in ("done", "not run")]
            after = [went(label + ">c", number, failed[0]["at_ms"] + delay, network(plan.Arm(label + ">c"), number) or {})
                     for number, delay in enumerate(plan.AFTER)] if failed else []
            said += after
            line["after"] = summary(label + ">c", after)
        summaries.append(line)
    spent = dict.fromkeys(("dns", "name", "address", "udp", "transfer"), {"bytes": 0, "ms": 0.0})
    return said + summaries + [{"spent": spent}]


def run(network=lambda arm, number: None, seed=1, families=plan.FAMILIES, parts=plan.PARTS):
    """A whole run's text."""
    found = [line for place, name in enumerate(parts) for line in part(name, seed, network, families, 300_000 * place)]
    return "".join(json.dumps(line) + "\n" for line in found)
