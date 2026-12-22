#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""What each threshold of the rule rests on, on the development set alone.

    python3 -I tune.py thresholds TRUTH.jsonl RUNS    each threshold over a range of values: how the development set's
                                                      outcomes change, and which mode's family moves them
    python3 -I tune.py chance [RUNS_EACH]             how often lines whose tries fail by chance alone bring a finding, and
                                                      what the rule says of a name blocked by chance (made.py: no lab)

A threshold's reason stands beside it in rule.py and plan.py; it was not chosen by this table. The table shows where that
reason is the only thing that holds it. "Without a family": the value that would do best with one family of modes left out,
and what it then does to that family. Where it differs from the value in force, or the family left out comes out worse, the
threshold rests on that family.

Nothing here is an error of the rule: these are the networks it was written on."""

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
    "PART_CELL": (0.02, 0.05, 0.1, 0.25, 1.0),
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


def by_chance(rate, single, run):
    """Every try fails with this probability, a datagram that is not sent again with the other; transfers have rates that
    differ widely and stop anywhere."""
    chance = random.Random(f"{rate} {run}")

    def network(arm, _):
        if chance.random() < (single if arm.kind in ("udp", "dns") else rate):
            if arm.kind == "get":
                return {"how": "timeout", "ms": 12_000.0, "curve": made.curve(100, chance.randrange(3000, 150_000), 3000)}
            return {"how": "timeout", "stage": "answer"}
        return {"curve": made.curve(chance.lognormvariate(5, 1), plan.BYTES + 1700)} if arm.kind == "get" else None
    return network


def chance(each):
    print("Tries fail by chance alone: the share of tries lost, of single datagrams lost, of runs with any finding")
    for loss in (0, 0.01, 0.02, 0.05, 0.1, 0.2, 0.4):
        # A datagram and its answer cross twice; a connection's first packet has two chances in the silence.
        single = 1 - (1 - loss) ** 2
        found = collections.Counter()
        for run in range(each):
            kinds = {one.kind for one in rule.findings(made.run(by_chance(single ** 2, single, run), seed=run))
                     if one.verdict == rule.SEEN}
            found.update(kinds or ())
            found["any"] += bool(kinds)
        print(f"  {single ** 2:.3f}  {single:.3f}  " + ", ".join(f"{kind} {count / each:.4f}" for kind, count in
                                                                 found.most_common()))
    print("A name blocked in a share of its connections, each on its own: what is said of it")
    for share in (0.1, plan.LEAST_SHARE_OF_NAMES, 0.5, 0.8):
        for word, change in (("silence", made.SILENT), ("a reset", made.RESET)):
            found = collections.Counter()
            for run in range(each):
                chances = random.Random(f"{share} {run}")
                said = rule.findings(made.run(lambda arm, _: change if arm.kind == "tls" and arm.name == "x"
                                              and chances.random() < share else None, seed=run))
                found[next(one.verdict for one in said if one.kind == "tls-name")] += 1
            print(f"  {share:.3f} by {word}: " + ", ".join(f"{verdict} {count / each:.3f}" for verdict, count in
                                                          found.most_common()))


def main():
    words = sys.argv[1:]
    if words[:1] == ["thresholds"] and len(words) == 3:
        thresholds(*words[1:])
    elif words[:1] == ["chance"] and len(words) <= 2:
        chance(int(words[1]) if words[1:] else 1000)
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
