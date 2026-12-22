#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Writes a run's lines as the client would, for a network that is only described: for the rule's own tests, and for
counting how often chance alone would mislead it (tune.py). No packet is sent, and nothing here is a result of the lab.

run() makes the tries of a round at one moment. timed() makes them when the client would (client/src/run.rs): tier after tier,
in a random order a round, a server and port at a time, what follows a failure before anything else there, until a cap is
met; for networks that change while the run lasts."""

import heapq
import itertools
import json
import os
import random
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


def went(label, number, at, change, part=None):
    """One try's line: the honest one, with what the network changes of it."""
    arm = plan.Arm(label, part)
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


def head(name, seed, unix):
    words = plan.settings(name, seed)
    return {"run": {"unix_ms": unix, **{key: words[key] for key in ("seed", "tries", "spacing_ms", "at_once", "silence_ms",
                                                                   "longest_try_ms")},
                    "forbidden": None, "around": dict.fromkeys(("captive_portal", "validated", "another_vpn", "metered",
                                                                "roaming", "private_dns", "ipv4", "ipv6"))}}


def told(name, seed, unix, tries):
    """A part's lines: its head, its tries by their arms, the summaries and what was spent."""
    said, summaries = [head(name, seed, unix)], []
    for label, (own, after) in tries.items():
        said += own + after
        line = {"summary": summary(label, own)}
        if plan.followed(label, name):
            line["after"] = summary(label + ">c", after)
        summaries.append(line)
    spent = dict.fromkeys(("dns", "name", "address", "udp", "transfer"), {"bytes": 0, "ms": 0.0})
    return said + summaries + [{"spent": spent}]


def part(name, seed, network, families=plan.FAMILIES, unix=0):
    """A part's lines, as objects. network(arm, number) gives what it changes of the honest line, or nothing."""
    tries = {}
    for label in plan.ARMS[name]:
        if plan.Arm(label).family not in families:
            continue
        # One that stands there more than once has its times one after the other.
        place = int(label.partition("#")[2] or 1) - 1
        own = [went(label, number, (number + place) * 3000, network(plan.Arm(label, name), number) or {}, name)
               for number in range(plan.ROUNDS[name])]
        failed = [one for one in own if one["how"] not in ("done", "not run")]
        after = [went(label + ">c", number, failed[0]["at_ms"] + failed[0]["ms"] + delay,
                      network(plan.Arm(label + ">c", name), number) or {}, name)
                 for number, delay in enumerate(plan.AFTER)] if failed and plan.followed(label, name) else []
        tries[label] = own, after
    return told(name, seed, unix, tries)


def run(network=lambda arm, number: None, seed=1, families=plan.FAMILIES, parts=plan.PARTS):
    """A whole run's text."""
    found = [line for place, name in enumerate(parts) for line in part(name, seed, network, families, 300_000 * place)]
    return "".join(json.dumps(line) + "\n" for line in found)


# What the client charges for a try that passes (measured in the lab), and besides for one that fails (client/src/budget.rs).
COST = {"dns": 280, "dnst": 1300, "doh": 3500, "tls": 3300, "http": 1400, "lines": 1250, "quic": 5900, "udp": 400,
        "get": 225_000}
FAILS = {"dns": 0, "udp": 0, "quic": 19_000}
ASIDE = {"dns": 3600, "udp": 500, "http": 39_000, "doh": 30_000, "quic": 30_000, "get": 260_000}
TIERS = ("dns", "name", "address", "udp", "transfer")


def timed(path, seed=1, parts=plan.PARTS):
    """A whole run's text, each try when the client would make it. path(arm, at) says what becomes of a try that begins at this
    millisecond of the run."""
    chance, clock, found = random.Random(f"order {seed}"), 0.0, []
    for name in parts:
        tries = {label: ([None] * plan.ROUNDS[name], []) for label in plan.ARMS[name]}
        began = clock
        for place, tier in enumerate(TIERS):
            words = {label: plan.line(label, name) for label in plan.ARMS[name]}
            labels = [label for label in plan.ARMS[name] if words[label]["tier"] == tier]
            clock = _tier(path, name, plan.CAPS[name][place], labels, words, tries, chance, began, clock)
        found += told(name, seed, round(began, 1), tries)
        clock += 100
    return "".join(json.dumps(line) + "\n" for line in found)


def _tier(path, name, cap, labels, words, tries, chance, clock_zero, clock):
    """One tier of a part, from `clock` on; when it ended."""
    waiting, events, busy, free = [], [(clock, 0, None)], set(), {}
    for number in range(plan.ROUNDS[name]):
        chance.shuffle(labels)
        waiting += [(label, number) for label in labels]
    spent, idle, order, ended = 0, plan.AT_ONCE[name], itertools.count(1), clock

    def once(label, number, at):
        nonlocal spent
        arm = plan.Arm(label, name)
        why = "time" if at >= clock + cap[1] * 1000 else "bytes" if spent + ASIDE.get(arm.kind, 25_000) > cap[0] else None
        line = went(label, number, at - clock_zero, {"why": why} if why else path(arm, at) or {}, name)
        spent += 0 if why else COST[arm.kind] + (FAILS.get(arm.kind, 15_000) if line["how"] != "done" else 0)
        return line, at + line.get("ms", 0)

    def later(at, then=None):
        heapq.heappush(events, (at, next(order), then))

    def leave(place, at):
        nonlocal idle
        busy.discard(place)
        idle += 1
        later(max(at, free[place]))

    def follow(label, number, failed, now):
        """The number-th try after a failure, at its time or when the one before has ended."""
        place = _place(words, label)
        line, end = once(label + ">c", number, now)
        tries[label][1].append(line)
        free[place] = now + plan.SPACINGS[name]
        if number + 1 < len(plan.AFTER):
            # One that a cap forbids is given at once.
            due = max(end, failed + plan.AFTER[number + 1]) if "why" not in line else now
            later(due, lambda at: follow(label, number + 1, failed, at))
        else:
            later(end, lambda at: leave(place, at))

    def finish(label, line, now):
        place = _place(words, label)
        if plan.followed(label, name) and line["how"] not in ("done", "not run") and not tries[label][1]:
            later(now + plan.AFTER[0], lambda at: follow(label, 0, now, at))
        else:
            leave(place, now)
    while events:
        now, _, then = heapq.heappop(events)
        ended = max(ended, now)
        if then:
            then(now)
        while idle:
            turn = next((turn for turn in waiting if (place := _place(words, turn[0])) not in busy
                         and free.get(place, 0) <= now), None)
            if turn is None:
                break
            waiting.remove(turn)
            label, number = turn
            line, end = once(label, number, now)
            tries[label][0][number] = line
            idle -= 1
            busy.add(_place(words, label))
            free[_place(words, label)] = now + plan.SPACINGS[name] if "why" not in line else now
            later(end, lambda at, label=label, line=line: finish(label, line, at))
    return ended


def _place(words, label):
    return words[label]["remote"], label.startswith(("dns-", "udp", "quic"))
