#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Holds a set of runs against what is true of their networks, family by family.

    python3 -I score.py TRUTH.jsonl RUNS

RUNS/RUN/client.jsonl is a run (run.py), TRUTH.jsonl one line a run (truth.py writes it from another author's words):

  name, family          the network; the family it is counted in. Families are never put together.
  run                   the run's folder, the network's name where it is left out. A network that is run twice has two lines,
                        alike but for this.
  acts                  the kinds (rule.KINDS) that a whole answer names, each once; empty where nothing acts
  either                lists of kinds that no client can tell apart here: naming one of a list is the whole answer to it
  may                   kinds that are as true of the network, but follow from the others: neither right nor wrong
  no_question           acts that the rule has no question for: {"word", "covers"}, the kinds whose text would cover it

What is counted, for each family and each act:
  right        it was named, or one of its "either" was, or the rule named a kind with the acting one among those it says it
               cannot tell apart from it; how often it was right in that last way alone is said beside it
  no question  the rule has none for it: never named, so its network is not one "with all of it named"
  no word      "could not tell"
  other        "could not tell", and another kind was named; its cell of the matrix says which
  false open   "not seen", though it acts: the error that weighs most. Of "either", when no one of them is "could not tell";
               of an act without a question, when a kind that covers it is "not seen" and none of them is seen
and in each network the kinds that were named and are neither acting nor "may" nor cover an act without a question: false
findings, apart for the networks without any blocking. Then three shares of whole networks: with a false open among what
acts; with everything that acts named; and that with no false finding either. Each share has Clopper and Pearson's interval of
95 %, with the network as the unit, since the kinds of one network and its runs are not independent: a network run more than
once counts once, each act with its worst run. A network of which one run is void, refused or missing is listed as void and
is in no share."""

import collections
import json
import os
import sys

sys.dont_write_bytecode = True
sys.path[:0] = [os.path.dirname(os.path.abspath(__file__))]
import exact  # noqa: E402
import lines  # noqa: E402
import rule  # noqa: E402

RIGHT, NO_QUESTION, NO_WORD, OTHER, OPEN = "right", "no question", "no word", "other", "false open"
WORST = (OPEN, OTHER, NO_WORD, NO_QUESTION, RIGHT)
# With more of a route's networks void than this, its result is not read until the reason is known.
MOST_VOID = 0.05
KEYS = {"name", "family", "acts", "may", "either", "no_question", "mode_family", "run"}

# One act: the kinds that are its right answer; or, where the rule has no question for it, those that cover it; its name.
Act = collections.namedtuple("Act", "kinds covers word")
# What one run said of one act: the outcome, the kinds that were named, whether it was right by the rule's own word alone.
Outcome = collections.namedtuple("Outcome", "what named by_its_word")


def meant(truth):
    """A network's truth in this rule's kinds: (its acts, what may be named besides)."""
    def kinds(found, least=1):
        if not isinstance(found, list) or len(set(found)) < max(least, len(found)) or set(found) - set(rule.KINDS):
            raise ValueError(f"{truth.get('name')}: {found!r} is no list of the rule's kinds, each once")
        return frozenset(found)
    if missing := {"name", "family", "acts"} - set(truth):
        raise ValueError(f"{truth.get('name')}: no {', '.join(sorted(missing))}")
    if set(truth) - KEYS:
        raise ValueError(f"{truth['name']}: unknown {', '.join(sorted(set(truth) - KEYS))}")
    acts = [frozenset([kind]) for kind in sorted(kinds(truth["acts"], 0))] + [kinds(group) for group in truth.get("either", [])]
    if len(set(acts)) < len(acts):
        raise ValueError(f"{truth['name']}: one act twice")
    found = [Act(act, frozenset(), " or ".join(sorted(act))) for act in acts]
    for other in truth.get("no_question", []):
        found.append(Act(frozenset(), kinds(other["covers"], 0), f"{other['word']} (no question)"))
    return found, kinds(truth.get("may", []), 0)


def held(findings, acts, may):
    """How one run's findings stand to the truth: (for each act its outcome, the false findings)."""
    verdict = {one.kind: one.verdict for one in findings}
    seen = {one.kind: set(one.instead) for one in findings if one.verdict == rule.SEEN}
    outcomes, used = [], set()
    others = sorted(set(seen) - may - set().union(*(act.kinds | act.covers for act in acts)))
    for act in acts:
        if not act.kinds:
            named = sorted(act.covers & set(seen))
            used |= set(named)
            passed = not named and any(verdict[kind] == rule.NOT_SEEN for kind in act.covers)
            outcomes.append(Outcome(OPEN if passed else NO_QUESTION, named, False))
            continue
        named = {kind for kind, instead in seen.items() if kind in act.kinds or instead & act.kinds}
        used |= named
        if named:
            outcomes.append(Outcome(RIGHT, sorted(named), not named & act.kinds))
        elif any(verdict[kind] == rule.UNKNOWN for kind in act.kinds):
            outcomes.append(Outcome(OTHER if others else NO_WORD, others, False))
        else:
            outcomes.append(Outcome(OPEN, others, False))
    return outcomes, sorted(set(seen) - used - may)


class Tally:
    """One family's counts, a network at a time."""

    def __init__(self):
        self.acts = collections.defaultdict(collections.Counter)
        self.matrix = collections.defaultdict(collections.Counter)
        self.false, self.networks, self.none, self.unknown, self.void = [], 0, 0, [], []
        self.by_its_word = []
        self.whole = dict.fromkeys(("with a false open", "with all of it named", "with all of it named and nothing else"), 0)

    def add(self, name, acts, runs, share):
        """runs: what held() gave for each of the network's runs."""
        self.networks += 1
        self.none += not acts
        worst = [min((outcomes[place] for outcomes, _ in runs), key=lambda found: WORST.index(found.what))
                 for place in range(len(acts))]
        false = sorted({kind for _, wrong in runs for kind in wrong})
        if acts:
            named = all(found.what == RIGHT for found in worst)
            self.whole["with a false open"] += any(found.what == OPEN for found in worst)
            self.whole["with all of it named"] += named
            self.whole["with all of it named and nothing else"] += named and not false
        for act, found in zip(acts, worst):
            self.acts[act.word][found.what] += 1
            if found.what == RIGHT and any(outcomes[acts.index(act)].by_its_word for outcomes, _ in runs):
                self.by_its_word.append((name, act.word))
            for kind in found.named or [found.what]:
                self.matrix[act.word][kind] += 1
        if false:
            self.false.append((name, bool(acts), false))
        self.unknown.append(share)

    @property
    def acting(self):
        return self.networks - self.none


def share(count, of):
    if not of:
        return "none"
    low, high = exact.interval(count, of)
    return f"{count} of {of} ({100 * count / of:.0f} %; {100 * low:.0f} to {100 * high:.0f} %)"


def networks(truths):
    """The truths by their network: each with its runs. Two lines of one network say the same."""
    found = {}
    for truth in truths:
        said = {key: value for key, value in truth.items() if key != "run"}
        meant(truth)
        same, own = found.setdefault(truth["name"], (said, []))
        run = truth.get("run", truth["name"])
        if same != said or run in own:
            raise ValueError(f"{truth['name']}: two lines that are not two runs of one network")
        own.append(run)
    return found


def read(runs, run):
    with open(os.path.join(runs, run, "client.jsonl"), encoding="utf-8") as file:
        return rule.findings(file.read())


def score(truths, runs):
    """Each family's tally, and each run that is void with the reason."""
    tallies, left_out = collections.defaultdict(Tally), []
    for name, (truth, own) in networks(truths).items():
        acts, may = meant(truth)
        found = []
        for run in own:
            try:
                found.append(read(runs, run))
            except (OSError, UnicodeError, lines.Refused) as error:
                left_out.append(f"{run}: {error}")
        tally = tallies[truth["family"]]
        if len(found) < len(own):
            tally.void.append(name)
            continue
        unknown = [sum(one.verdict == rule.UNKNOWN for one in findings) / len(findings) for findings in found]
        tally.add(name, acts, [held(findings, acts, may) for findings in found], sum(unknown) / len(unknown))
    return tallies, left_out


def show(tallies, left_out, out):
    def say(*said):
        print(*said, file=out)
    for family, tally in tallies.items():
        say(f"\n== {family}: {tally.networks} networks, {tally.none} without blocking that a client could see")
        for word, counts in sorted(tally.acts.items()):
            of = sum(counts.values())
            say(f"  {word}: right {share(counts[RIGHT], of)}, false open {share(counts[OPEN], of)}, no word "
                f"{counts[NO_WORD]}, other {counts[OTHER]}, no question {counts[NO_QUESTION]}")
            say(f"      named: {', '.join(f'{kind} {count}' for kind, count in tally.matrix[word].most_common())}")
        for word, count in tally.whole.items():
            say(f"  networks {word}: {share(count, tally.acting)}")
        for blocked, what in ((False, "without blocking"), (True, "with blocking")):
            wrong = [one for one in tally.false if one[1] == blocked]
            say(f"  a false finding in networks {what}: {share(len(wrong), tally.acting if blocked else tally.none)}")
            for name, _, kinds in wrong:
                say(f"      {name}: {', '.join(kinds)}")
        say(f"  right only by what the rule says it cannot tell apart: {len(tally.by_its_word)}"
            + "".join(f"\n      {name}: {word}" for name, word in tally.by_its_word))
        if tally.unknown:
            say(f"  \"could not tell\": {100 * sum(tally.unknown) / len(tally.unknown):.0f} % of the {len(rule.KINDS)} questions")
        if tally.void:
            say(f"  void, and in no share: {len(tally.void)} networks: {', '.join(tally.void)}")
    void, every = (sum(count(tally) for tally in tallies.values()) for count in (
        lambda tally: len(tally.void), lambda tally: tally.networks + len(tally.void)))
    if void:
        say(f"\nVoid: {void} of {every} networks" + (", more than one in twenty: NOT TO BE READ before the reason is known"
                                                     if void > MOST_VOID * every else ""))
        for one in left_out:
            say(f"  {one}")


def load(name):
    with open(name, encoding="utf-8") as file:
        return [json.loads(line) for line in file]


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    show(*score(load(sys.argv[1]), sys.argv[2]), sys.stdout)


if __name__ == "__main__":
    main()
