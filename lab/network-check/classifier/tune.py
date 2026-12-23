#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""What each threshold of the rule rests on, on the development set alone.

    python3 -I tune.py thresholds TRUTH.jsonl RUNS    each threshold over a range of values: how the development set's
                                                      outcomes change, and which mode's family moves them
    python3 -I tune.py chance [RUNS_EACH]             how often lines whose tries fail by chance alone, in silence or by a
                                                      reset, bring a finding, and what the rule says of a name blocked by
                                                      chance (made.py: no lab)
    python3 -I tune.py outages [RUNS_EACH]            the same where the path is down for seconds, at the client's own times

A threshold's reason stands beside it in rule.py and plan.py; it was not chosen by this table. The table shows where that
reason is the only thing that holds it. "Without a family": the value that would do best with one family of modes left out,
and what it then does to that family. Where it differs from the value in force, or the family left out comes out worse, the
threshold rests on that family.

Nothing here is an error of the rule: these are the networks it was written on."""

import bisect
import collections
import json
import os
import random
import sys

sys.dont_write_bytecode = True
sys.path[:0] = [os.path.dirname(os.path.abspath(__file__))]
import lines  # noqa: E402
import made  # noqa: E402
import plan  # noqa: E402
import rule  # noqa: E402
import score  # noqa: E402

VALUES = {
    "ALPHA_SILENT": (0.0005, 0.001, 0.002, 0.005, 0.01, 0.02, 0.05),
    "ALPHA_ACTIVE": (0.005, 0.01, 0.02, 0.05, 0.1, 0.2),
    "LEAST_FAILED": (1, 2, 3, 4),
    "BETA": (0.005, 0.01, 0.02, 0.05, 0.1),
    "LEAST_DEAD": (2, 3, 4, 5, 6),
    "PART_CELL": (0.002, 0.02, 0.2, 1.0),
    "PART_SERVER": (0.02, 0.08, 0.25, 1.0),
    "PART_RESIDUAL": (0.1, 0.33, 1.0),
    "PART_PATH": (0.05, 0.2, 1.0),
    "PART_SPLIT": (0.02, 0.16, 1.0),
    "MOMENT": (0, 500, 1500, 3000, 10_000),
    "HELD": (0.1, 0.25, 0.5, 0.75, 1.0),
    "AREA": (0.05, 0.1, 0.2, 0.5, 1.0, 2.0),
    "FAST": (125, 500, 1000, 2000, 5000),
    "ONE_SIZE": (0.01, 0.05, 0.1, 0.2, 0.5),
    "LEAST_SIZE": (1500, 6000, 12_000, 20_000),
}
# What an outcome costs. A false open weighs more than a false finding, and both more than no word; the figures are the
# lab's and serve this table alone: the rule does not know them.
OPEN_QUESTIONS = "questions without a word"
COST = {OPEN_QUESTIONS: 0, "false open": 5, "false finding": 3, "other": 1, "no word": 1, "no question": 0, "right": 0}


def outcomes(networks):
    """For each network, its outcomes as the rule stands now: a counter."""
    found = {}
    for name, (family, run, acts, may) in networks.items():
        findings = rule.Look(run).look()
        acted, false = score.held(findings, acts, may)
        counts = collections.Counter(outcome.what for outcome in acted)
        counts["false finding"] += len(false)
        counts[OPEN_QUESTIONS] += sum(one.verdict == rule.UNKNOWN for one in findings)
        found[name] = family, counts
    return found


def cost(found, keep=lambda family: True):
    return sum(COST[outcome] * count for family, counts in found.values() if keep(family) for outcome, count in counts.items())


def total(found, keep=lambda family: True):
    counts = collections.Counter()
    for family, own in found.values():
        if keep(family):
            counts += own
    return counts


def load(truths, runs):
    networks = {}
    with open(truths, encoding="utf-8") as file:
        for truth in map(json.loads, file):
            try:
                with open(os.path.join(runs, truth["name"], "client.jsonl"), encoding="utf-8") as said:
                    run = lines.read(said.read())
            except OSError:
                continue
            networks[truth["name"]] = truth["mode_family"], run, *score.meant(truth)
    return networks


def thresholds(truths, runs):
    networks = load(truths, runs)
    families = sorted({family for family, *_ in networks.values()})
    print(f"{len(networks)} networks of the development set; families: {', '.join(families)}")
    for name, values in VALUES.items():
        now = getattr(rule, name)
        found = {}
        for value in values:
            setattr(rule, name, value)
            found[value] = outcomes(networks)
        setattr(rule, name, now)
        print(f"\n{name}, in force {now}")
        for value in values:
            counts = total(found[value])
            print(f"  {value:>8}  cost {cost(found[value]):4}   " + ", ".join(
                f"{outcome} {counts[outcome]}" for outcome in COST) + ("   <" if value == now else ""))
        moved = collections.defaultdict(set)
        for value in values:
            for network, (family, counts) in found[value].items():
                if any(counts[outcome] != found[now][network][1][outcome] for outcome in COST if COST[outcome] or outcome == "right"):
                    moved[family].add((value, network))
        for family, where in sorted(moved.items()):
            print(f"  moved by {family}: " + ", ".join(f"{network} at {value}" for value, network in sorted(where)[:5])
                  + (f" and {len(where) - 5} more" if len(where) > 5 else ""))
        for left_out in families:
            costs = {value: cost(found[value], lambda family: family != left_out) for value in values}
            best = min(costs.values())
            if costs[now] > best:
                good = [value for value in values if costs[value] == best]
                own = {value: cost(found[value], lambda family: family == left_out) for value in (*good, now)}
                print(f"  without {left_out}: {', '.join(map(str, good))} would cost {best} and not {costs[now]}; "
                      f"to it {', '.join(str(own[value]) for value in good)} and not {own[now]}")


def by_chance(rate, single, run, change=None):
    """Every try fails with this probability, a datagram that is not sent again with the other; transfers have rates that
    differ widely and stop anywhere. With change given, connections alone fail, in that way."""
    chance = random.Random(f"{rate} {run}")

    def network(arm, _):
        datagram = arm.kind in ("udp", "dns", "quic") if change else arm.kind in ("udp", "dns")
        if chance.random() < (single if datagram else rate):
            if arm.kind == "get":
                size = chance.randrange(3000, 150_000)
                return {**(change or {"how": "timeout", "ms": 12_000.0}), "stage": "answer", "curve": made.curve(100, size, 3000)}
            return change or {"how": "timeout", "stage": "answer"}
        return {"curve": made.curve(chance.lognormvariate(5, 1), plan.BYTES + 1700)} if arm.kind == "get" else None
    return network


def findings_by_chance(network, each):
    """The share of runs with each finding, with any, and with any on transfers, where nothing acts on one thing alone."""
    found = collections.Counter()
    for run in range(each):
        kinds = {one.kind for one in rule.findings(made.run(network(run), seed=run)) if one.verdict == rule.SEEN}
        found.update(kinds)
        found["any"] += bool(kinds)
        found["any on transfers"] += any(kind.startswith(("cut-", "slow-")) for kind in kinds)
    return ", ".join(f"{kind} {count / each:.4f}" for kind, count in found.most_common())


def chance(each):
    print("Tries fail by chance alone: the share of tries lost, of single datagrams lost, of runs with any finding")
    for loss in (0, 0.01, 0.02, 0.05, 0.1, 0.2, 0.4):
        # A datagram and its answer cross twice; a connection's first packet has two chances in the silence.
        single = 1 - (1 - loss) ** 2
        print(f"  {single ** 2:.3f}  {single:.3f}  " + findings_by_chance(
            lambda run, single=single: by_chance(single ** 2, single, run), each), flush=True)
    print("Connections are reset by chance alone, whatever they are to and say: the share that is, of runs with any finding")
    for rate in (0.02, 0.05, 0.1, 0.2, 0.4):
        print(f"  {rate:.3f}  " + findings_by_chance(lambda run, rate=rate: by_chance(rate, 0, run, made.RESET), each), flush=True)
    print("A name blocked in a share of its connections, each on its own: what is said of it")
    for family in (None, 4):
        for share in (0.1, plan.LEAST_SHARE_OF_NAMES, 0.5, 0.8):
            for word, change in (("silence", made.SILENT), ("a reset", made.RESET)):
                found = collections.Counter()
                for run in range(each):
                    said = rule.findings(made.run(_blocked(share, change, family, run), seed=run))
                    found[next(one.verdict for one in said if one.kind == "tls-name")] += 1
                print(f"  {share:.3f} by {word}{' over IPv4 alone' if family else ''}: " + ", ".join(
                    f"{verdict} {count / each:.3f}" for verdict, count in found.most_common()), flush=True)


def _blocked(share, change, family, run):
    chances = random.Random(f"{share} {run}")
    return lambda arm, _: change if arm.kind == "tls" and arm.name == "x" and family in (None, arm.family) and \
        chances.random() < share else None


def down(spans):
    """A path over which every try alike is lost in these spans of time (ms), in their order."""
    begins = [begin for begin, _ in spans]

    def lost(at):
        place = bisect.bisect_right(begins, at) - 1
        return place >= 0 and at < spans[place][1]

    def path(arm, at):
        if arm.kind == "get":
            if all(map(lost, (at, at + 1000, at + 3000, at + 7000))):
                return {"how": "timeout", "stage": "connect", "ms": float(plan.TRANSFER_SILENCE), "curve": []}
            took = 4000.0 if lost(at) else 1000.0
            return {"ms": took, "curve": made.curve(1, plan.BYTES + 1700, took)}
        if not lost(at):
            return None
        if arm.kind in ("dns", "udp"):
            return {"how": "timeout", "stage": "answer"}
        # The first packet is sent again after a second.
        return made.NO_WAY_IN if lost(at + 1000) else {"ms": 1040.0}
    return path


def outages(each):
    def turns(chance, up, away):
        found, at = [], 0.0
        while at < 900_000:
            at += chance.expovariate(1 / (1000 * up))
            found.append((at, at + chance.expovariate(1 / (1000 * away))))
            at = found[-1][1]
        return found

    def say(what, spans):
        found = collections.Counter()
        for run in range(each):
            said = rule.findings(made.timed(down(spans(random.Random(run))), run))
            kinds = {one.kind for one in said if one.verdict == rule.SEEN}
            found.update(kinds)
            found["any"] += bool(kinds)
        print(f"  {what}: any {found.pop('any') / each:.4f}" + "".join(f", {kind} {count / each:.4f}" for kind, count in
                                                                       found.most_common()), flush=True)
    print("The path is down for every try alike, and nothing blocks: the share of runs with any finding")
    for seconds in (3, 5, 8, 12, 20, 40):
        say(f"once, for {seconds} s in the first 130 s",
            lambda chance, seconds=seconds: [(begin := chance.random() * 130_000, begin + 1000 * seconds)])
    for up, away in ((20, 2), (20, 4), (10, 4), (30, 8), (60, 20)):
        say(f"in turns up {up} s and down {away} s", lambda chance, up=up, away=away: turns(chance, up, away))


def main():
    words = sys.argv[1:]
    if words[:1] == ["thresholds"] and len(words) == 3:
        thresholds(*words[1:])
    elif words[:1] in (["chance"], ["outages"]) and len(words) <= 2:
        (chance if words[0] == "chance" else outages)(int(words[1]) if words[1:] else 1000)
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
