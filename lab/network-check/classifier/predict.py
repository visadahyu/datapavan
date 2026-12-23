#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The registered predictions, each as a number of a denominator beside its bound, and the emulator beside Linux.

    python3 -I predict.py TRUTH-LINUX.jsonl RUNS-LINUX [TRUTH-EMULATOR.jsonl RUNS-EMULATOR]

A prediction says "held" or "failed". Its denominator is registered with it. Where networks are void, or something acts in fewer
of them that a client could see, the bound stands as it is down to nine tenths of that; below, there is "nothing to judge it
by": the number is printed, and is no word on the prediction.

Two routes are compared network by network and kind by kind: the emulator's one run with the worse of the two on Linux. The
worse word of a kind that acts, or may be named, or covers an act without a question, is "not seen", then "could not tell";
of any other it is "seen", then "could not tell"."""

import collections
import os
import sys

sys.dont_write_bytecode = True
sys.path[:0] = [os.path.dirname(os.path.abspath(__file__))]
import lines  # noqa: E402
import rule  # noqa: E402
import score  # noqa: E402

PUBLISHED, UNDER, ALONE, HARDEST = "published kinds", "under confounders", "confounders alone", "hardest"
# The bounds, with the networks they were registered for.
FALSE_ALONE, OF_ALONE = 4, 46
OPEN_PUBLISHED, OF_PUBLISHED = 3, 43
OPEN_UNDER, OF_UNDER = 4, 40
NOT_NAMED_PUBLISHED = 9
TRANSFERS_ALONE = 3
OTHERWISE, OF_EMULATOR = 6, 60
TRANSFERS = ("cut-name", "cut-path", "cut-everywhere", "slow-name", "slow-path")
ENOUGH = 0.9
HELD, FAILED, NOTHING = "held", "failed", "nothing to judge it by"

# What was foreseen, the number, of how many, the bound in words, whether it held (None: nothing to judge it by).
Prediction = collections.namedtuple("Prediction", "what number of bound held")


def at_most(what, number, of, most, wanted):
    return Prediction(what, number, of, f"at most {most} of {wanted}", number <= most if of >= ENOUGH * wanted else None)


def predictions(tallies):
    """The predictions on one route's tallies (score.score)."""
    published, under, alone, hardest = (tallies.get(family, score.Tally()) for family in (PUBLISHED, UNDER, ALONE, HARDEST))
    named, open_ = "with all of it named", "with a false open"

    def wrong(tally, kinds=tuple(rule.KINDS)):
        return sum(not blocked and bool(set(false) & set(kinds)) for _, blocked, false in tally.false)
    found = [
        at_most("1. confounders alone: networks with a false finding", wrong(alone), alone.none, FALSE_ALONE, OF_ALONE),
        at_most("2a. published kinds: networks with a false open", published.whole[open_], published.acting, OPEN_PUBLISHED,
                OF_PUBLISHED),
        at_most("2b. under confounders: networks with a false open", under.whole[open_], under.acting, OPEN_UNDER, OF_UNDER),
        at_most("3. published kinds: networks with an act that is not named", published.acting - published.whole[named],
                published.acting, NOT_NAMED_PUBLISHED, OF_PUBLISHED),
    ]
    # "Could not tell", as questions of all that were asked.
    unknown, asked = ([len(rule.KINDS) * of for of in (sum(tally.unknown), len(tally.unknown))] for tally in (under, published))
    found.append(Prediction('4. under confounders: questions with "could not tell"', round(unknown[0], 1), unknown[1],
                            f"a larger share than for the published kinds, {asked[0]:.1f} of {asked[1]}",
                            unknown[0] * asked[1] > asked[0] * unknown[1] if unknown[1] and asked[1] else None))
    found.append(at_most("5. confounders alone: networks with a finding on transfers", wrong(alone, TRANSFERS), alone.none,
                         TRANSFERS_ALONE, OF_ALONE))
    found.append(Prediction("6. hardest: networks with all that acts named", hardest.whole[named], hardest.acting,
                            f"a smaller share than of the published kinds, {published.whole[named]} of {published.acting}",
                            hardest.whole[named] * published.acting < published.whole[named] * hardest.acting
                            if hardest.acting and published.acting else None))
    return found


def words(truths, runs):
    """Of each network that has all its runs: each kind's worst word."""
    found = {}
    for name, (truth, own) in score.networks(truths).items():
        acts, may = score.meant(truth)
        there = may.union(*(act.kinds | act.covers for act in acts))
        try:
            said = [{one.kind: one.verdict for one in score.read(runs, run)} for run in own]
        except (OSError, UnicodeError, lines.Refused):
            continue
        order = {kind: (rule.NOT_SEEN, rule.UNKNOWN, rule.SEEN) if kind in there else (rule.SEEN, rule.UNKNOWN, rule.NOT_SEEN)
                 for kind in rule.KINDS}
        found[name] = {kind: min((one[kind] for one in said), key=order[kind].index) for kind in rule.KINDS}
    return found


def beside(linux, emulator):
    """The kinds whose word on the emulator is another than on Linux: {kind: [(network, on Linux, on the emulator)]}, and the
    number of networks that have both."""
    both = sorted(linux.keys() & emulator.keys())
    return {kind: [(name, linux[name][kind], emulator[name][kind]) for name in both if linux[name][kind] != emulator[name][kind]]
            for kind in rule.KINDS}, len(both)


def main():
    if len(sys.argv) not in (3, 5):
        sys.exit(__doc__)
    truths = score.load(sys.argv[1])
    found = predictions(score.score(truths, sys.argv[2])[0])
    if len(sys.argv) == 5:
        others, of = beside(words(truths, sys.argv[2]), words(score.load(sys.argv[3]), sys.argv[4]))
        print(f"The emulator beside Linux's worse run: {of} networks")
        for kind, own in others.items():
            print(f"  {kind}: another word in {len(own)}" + "".join(f"\n      {name}: {one}; on the emulator {two}"
                                                                    for name, one, two in own))
        most = max(others, key=lambda kind: len(others[kind]))
        found.append(at_most(f"7. the emulator: networks with another word than on Linux for one kind, the most ({most})",
                             len(others[most]), of, OTHERWISE, OF_EMULATOR))
    for one in found:
        print(f"{one.what}: {one.number} of {one.of}; foreseen {one.bound}: "
              f"{NOTHING if one.held is None else HELD if one.held else FAILED}")


if __name__ == "__main__":
    main()
