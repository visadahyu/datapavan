#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Holds a set of runs against what is true of their networks, family by family.

    python3 -I score.py TRUTH.jsonl RUNS [--words WORDS.json]

RUNS/NAME/client.jsonl is a run (run.py), TRUTH.jsonl one line a network:

  name, family          the run's folder; the family it is counted in. Families are never put together.
  acts                  the kinds (rule.KINDS) that a whole answer names, each once
  may                   kinds that are as true of the network, but follow from the others: neither right nor wrong
  either                lists of kinds that no client can tell apart here: naming one of a list is the whole answer to it
  unseen                true: something acts that no client could see from its place (then "acts" is empty of it)

--words turns another author's names for kinds into this rule's: {"their word": ["kind", ...]}; several mean "either".

What is counted, for each family and each kind that acts:
  right       it was named, or one of its "either" was, or the rule named a kind with the acting one among those it
              says it cannot tell apart from it
  no word     "could not tell"
  false open  "not seen", though it acts: the error that weighs most
  other       nothing of the above: another kind was named and this one is "could not tell"; its cell of the matrix says which
and in each network the kinds that were named and are neither acting nor "may": false findings, apart for the networks
without any blocking. Then three shares of whole networks: with a false open among what acts; with everything that acts
named; and that with no false finding either. Each share has Clopper and Pearson's interval of 95 %, with the network as
the unit, since the kinds of one network and its runs are not independent: a network run more than once counts once, with
its worst run. A run that is void, refused or missing is listed and in no share."""

import collections
import json
import os
import sys

sys.dont_write_bytecode = True
sys.path[:0] = [os.path.dirname(os.path.abspath(__file__))]
import exact  # noqa: E402
import lines  # noqa: E402
import rule  # noqa: E402

RIGHT, NO_WORD, OTHER, OPEN = "right", "no word", "other", "false open"
WORST = (OPEN, OTHER, NO_WORD, RIGHT)


def meant(truth, words):
    """A network's truth in this rule's kinds: (each act as the set of kinds that are its right answer, what may be named)."""
    def kinds(word):
        found = words.get(word, [word])
        unknown = set(found) - set(rule.KINDS)
        if unknown:
            raise ValueError(f"{truth['name']}: no kind {', '.join(sorted(unknown))}")
        return set(found)
    known = {"name", "family", "acts", "may", "either", "unseen", "mode_family", "run"}
    if set(truth) - known:
        raise ValueError(f"{truth['name']}: unknown {', '.join(sorted(set(truth) - known))}")
    acts = [kinds(word) for word in truth.get("acts", [])]
    acts += [set().union(*map(kinds, group)) for group in truth.get("either", [])]
    return acts, set().union(set(), *map(kinds, truth.get("may", [])))


def held(findings, acts, may):
    """How one run's findings stand to the truth: (for each act its outcome and the kinds named, the false findings)."""
    verdict = {one.kind: one.verdict for one in findings}
    seen = {one.kind: set(one.instead) for one in findings if one.verdict == rule.SEEN}
    outcomes, used = [], set()
    for act in acts:
        named = {kind for kind, instead in seen.items() if kind in act or instead & act}
        used |= named
        others = sorted(set(seen) - may - set().union(*acts))
        if named:
            outcomes.append((RIGHT, sorted(named)))
        elif any(verdict[kind] == rule.UNKNOWN for kind in act):
            outcomes.append((OTHER if others else NO_WORD, others))
        else:
            outcomes.append((OPEN, others))
    return outcomes, sorted(set(seen) - used - may)


class Tally:
    """One family's counts, a network at a time."""

    def __init__(self):
        self.acts = collections.defaultdict(collections.Counter)
        self.matrix = collections.defaultdict(collections.Counter)
        self.false, self.networks, self.none, self.unknown = [], 0, 0, []
        self.whole = collections.Counter()

    def add(self, name, acts, runs, share):
        self.networks += 1
        self.none += not acts
        worst = [min((outcomes[place][0] for outcomes, _ in runs), key=WORST.index) for place in range(len(acts))]
        if acts:
            self.whole["with a false open"] += OPEN in worst
            self.whole["with all of it named"] += set(worst) == {RIGHT}
            self.whole["with all of it named and nothing else"] += set(worst) == {RIGHT} and not any(wrong for _, wrong in runs)
        for place, act in enumerate(acts):
            word = " or ".join(sorted(act))
            outcome = min((outcomes[place] for outcomes, _ in runs), key=lambda found: WORST.index(found[0]))
            self.acts[word][outcome[0]] += 1
            for kind in outcome[1] or [outcome[0]]:
                self.matrix[word][kind] += 1
        false = sorted({kind for _, wrong in runs for kind in wrong})
        if false:
            self.false.append((name, bool(acts), false))
        self.unknown.append(share)


def share(count, of):
    if not of:
        return "none"
    low, high = exact.interval(count, of)
    return f"{count} of {of} ({100 * count / of:.0f} %; {100 * low:.0f} to {100 * high:.0f} %)"


def score(truths, runs, words):
    tallies, left_out = collections.defaultdict(Tally), []
    networks = collections.defaultdict(list)
    for truth in truths:
        networks[truth["name"]].append(truth)
    for name, same in networks.items():
        acts, may = meant(same[0], words)
        found, unknown = [], []
        for truth in same:
            try:
                with open(os.path.join(runs, truth.get("run", name), "client.jsonl"), encoding="utf-8") as file:
                    findings = rule.findings(file.read())
            except (OSError, UnicodeError, lines.Refused) as error:
                left_out.append(f"{truth.get('run', name)}: {error}")
                continue
            found.append(held(findings, acts, may))
            unknown.append(sum(one.verdict == rule.UNKNOWN for one in findings) / len(findings))
        if found:
            tallies[same[0]["family"]].add(name, acts, found, sum(unknown) / len(unknown))
    return tallies, left_out


def show(tallies, left_out, out):
    def say(*said):
        print(*said, file=out)
    for family, tally in tallies.items():
        say(f"\n== {family}: {tally.networks} networks, {tally.none} without blocking that a client could see")
        for word, counts in sorted(tally.acts.items()):
            of = sum(counts.values())
            say(f"  {word}: right {share(counts[RIGHT], of)}, false open {share(counts[OPEN], of)}, no word "
                f"{counts[NO_WORD]}, other {counts[OTHER]}")
            say(f"      named: {', '.join(f'{kind} {count}' for kind, count in tally.matrix[word].most_common())}")
        for word, count in tally.whole.items():
            say(f"  networks {word}: {share(count, tally.networks - tally.none)}")
        for blocked, what in ((False, "without blocking"), (True, "with blocking")):
            wrong = [one for one in tally.false if one[1] == blocked]
            of = tally.networks - tally.none if blocked else tally.none
            say(f"  a false finding in networks {what}: {share(len(wrong), of)}")
            for name, _, kinds in wrong:
                say(f"      {name}: {', '.join(kinds)}")
        say(f"  \"could not tell\": {100 * sum(tally.unknown) / len(tally.unknown):.0f} % of the {len(rule.KINDS)} questions")
    if left_out:
        say(f"\nIn no share: {len(left_out)} runs")
        for one in left_out:
            say(f"  {one}")


def main():
    arguments, words = sys.argv[1:], {}
    if "--words" in arguments:
        place = arguments.index("--words")
        with open(arguments[place + 1], encoding="utf-8") as file:
            words = json.load(file)
        del arguments[place:place + 2]
    if len(arguments) != 2:
        sys.exit(__doc__)
    with open(arguments[0], encoding="utf-8") as file:
        truths = [json.loads(line) for line in file]
    show(*score(truths, arguments[1], words), sys.stdout)


if __name__ == "__main__":
    main()
