#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""A second count of the registered runs, beside the registered one: every act of a network is kept.

    python3 -I both-acts.py TABLE.json TRUTH.jsonl LIST.jsonl RUNS       the first three as truth.py takes them, RUNS as score.py

Why: truth.py makes one act of two whose words share a kind ("Two words for one kind are one act for a client, and the narrower
answer holds"). Of a server refused over TCP (address, port or encrypted-dns) and a port refused (port) only the second is left. Nobody
asks whether the first was named, and if the rule names it, by its right name "address", that counts as a false finding. This was
found after the registration and before the opening. The registered figures stand; these are beside them.

A. Every act is kept. Each word of "acts" is an act of its own, with the kinds the table gives it and those of its pairs in "either".
   One exception: words that the table gives the same single kind are one act, since the rule has one question for them and can
   answer it once.
B. One finding answers one act. Who is told "a port" where a port and a server are refused was told of one of the two. Which act
   it answers, where it could answer several, is not written anywhere, so both ends are shown. In both, each run's findings answer
   as many acts as they can, so nobody loses an act that was named; which acts these are is chosen as is best for the rule (the
   fewest acts with a false open, then the most right) and as is worst. An act left without a finding is a false open when one of
   its kinds is "not seen" and none is "could not tell"; else it has no word (its only word may have gone to another act). A
   finding left over is not false: two names for one act are one right answer (the registration, section 7). Before these two
   stands the count in which one finding may answer several acts, as in score.py: it shows what A does alone.
C. An act that no client could notice, alone in its network, is told by the author in a sentence. The registration (section 8) says that
   to name such an act is not wrong; truth.py cannot read the sentence, so a finding there is a false one. Here the words of that
   network's "on" are read, the author's list of what the box does, and their kinds are set aside. Where "on" does not give words of the
   table, nothing is set aside, and the network is named at the end.

truth.py, score.py and the rule are called as they are. The registered column is score.py's own; this program also counts it by its
own loop, and stops if the two differ. A network is void here when it is void there. At the end stands every network that is counted
otherwise, with the reason."""

import collections
import itertools
import json
import os
import sys

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]
import beside  # noqa: E402
import lines  # noqa: E402
import rule  # noqa: E402
import score  # noqa: E402
import truth  # noqa: E402

REGISTERED, KEPT, BEST, WORST = "registered", "every act kept", "one finding, one act: best", "one finding, one act: worst"

# A network as this program counts it: its acts (score.Act), what may be named besides, and why it is not as truth.py has it.
Network = collections.namedtuple("Network", "acts may why")


def kept(said, known):
    """A network's acts, each by itself. said: the author's line, which truth.turned has taken; known: the table's words."""
    def of(word):
        answers, covers = known[word]
        return frozenset(kind for kinds in answers for kind in kinds) | frozenset(covers or ())
    groups = said.get("either", [])
    acts, single, why = [], {}, []
    for word in said["acts"]:
        answers, covers = known[word]
        taken = frozenset().union(*(of(other) for act, other in groups if act == word))
        if covers is not None:
            acts.append(score.Act(frozenset(), frozenset(covers) | taken, f"{word} (no question)"))
        for kinds in map(frozenset, answers):
            if len(kinds) == 1:
                more, words = single.get(kinds, (frozenset(), []))
                single[kinds] = more | taken, [*words, word]
            else:
                acts.append(score.Act(kinds | taken, frozenset(), word))
    own = {kind for kinds in single for kind in kinds}
    wide = collections.Counter(frozenset(kinds) for word in said["acts"] for kinds in known[word][0] if len(kinds) > 1)
    for word in said["acts"]:
        for kinds in map(frozenset, known[word][0]):
            if len(kinds) > 1 and kinds & own:
                why.append(f"{word} ({_or(kinds)}) is an act beside {', '.join(sorted(kinds & own))}")
            elif len(kinds) > 1 and wide[kinds] > 1:
                why.append(f"{word} ({_or(kinds)}) is an act beside another of the same kinds")
    acts += [score.Act(kinds | more, frozenset(), f"{next(iter(kinds))} ({', '.join(words)})")
             for kinds, (more, words) in sorted(single.items(), key=lambda one: sorted(one[0]))]
    may = {kind for word in [*said.get("may", []), *_hidden(said), *(word for group in groups if group[0] not in said["acts"]
                                                                   for word in group)] for kind in of(word)}
    if _sentence(said):
        words = _on(said, known)
        if words is None:
            why.append("what acts unseen is a sentence, and \"on\" does not give its words: nothing is set aside")
        else:
            may |= {kind for word in words for kind in of(word)}
            why.append(f"what acts unseen is a sentence; \"on\" has {', '.join(words)}, whose kinds are set aside")
    return Network(acts, frozenset(may), why)


def _or(kinds):
    return " or ".join(sorted(kinds))


def _hidden(said):
    return said["unseen"] if isinstance(said.get("unseen"), list) else []


def _sentence(said):
    return bool(said.get("unseen")) and not isinstance(said["unseen"], list)


def _on(said, known):
    """The words of what the box does, or None where they are not all words of the table."""
    found = said.get("on")
    if not isinstance(found, list) or not found or any(not isinstance(one, dict) for one in found):
        return None
    words = [one.get("word") for one in found]
    return sorted(set(words)) if all(isinstance(word, str) and word in known for word in words) else None


def shared_out(findings, acts):
    """The sets of acts, by their places, that can have a finding when each answers one and as many acts as possible have one."""
    states = {frozenset()}
    for one in findings:
        if one.verdict != rule.SEEN:
            continue
        could = frozenset(place for place, act in enumerate(acts) if one.kind in act.kinds or set(one.instead) & act.kinds)
        if could:
            states |= {answered | {place} for answered in states for place in could - answered}
    most = max(map(len, states))
    return {answered for answered in states if len(answered) == most}


def without(findings, acts, may, answered):
    """score.held, but of the acts that a finding could answer only these have one."""
    verdict = {one.kind: one.verdict for one in findings}
    seen = {one.kind for one in findings if one.verdict == rule.SEEN}
    others = sorted(seen - may - set().union(*(act.kinds | act.covers for act in acts)))
    outcomes, false = score.held(findings, acts, may)
    for place, act in enumerate(acts):
        if outcomes[place].what == score.RIGHT and place not in answered:
            said = {verdict[kind] for kind in act.kinds}
            what = score.OPEN if rule.NOT_SEEN in said and rule.UNKNOWN not in said else score.OTHER if others else score.NO_WORD
            outcomes[place] = score.Outcome(what, others, False)
    return outcomes, false


def ends(runs, acts, may):
    """The best and the worst sharing out, over all of a network's runs together, since each act counts by its worse run."""
    each = [[without(findings, acts, may, answered) for answered in sorted(shared_out(findings, acts), key=sorted)]
            for findings in runs]

    def bad(choice):
        worse = [min((outcomes[place].what for outcomes, _ in choice), key=score.WORST.index) for place in range(len(acts))]
        return worse.count(score.OPEN), len(worse) - worse.count(score.RIGHT)
    choices = list(itertools.product(*each))
    return min(choices, key=bad), max(choices, key=bad)


def count(truths, table, listed, runs):
    """({a way of counting: {family: Tally}}, [(family, network, the reasons, {a way: the network's own Tally})], the networks whose
    sentence could not be read, runs left out)."""
    registered_lines = truth.turn(truths, table, listed)
    known = truth.table(table)[0]
    author = {one["name"]: one for one in truths}
    registered, left_out = score.score(registered_lines, runs)
    columns = {way: collections.defaultdict(score.Tally) for way in (REGISTERED, KEPT, BEST, WORST)}
    otherwise = []
    for name, (line, own) in score.networks(registered_lines).items():
        try:
            found = [score.read(runs, run) for run in own]
        except (OSError, UnicodeError, lines.Refused):
            for tallies in columns.values():
                tallies[line["family"]].void.append(name)
            continue
        share = [sum(one.verdict == rule.UNKNOWN for one in findings) / len(findings) for findings in found]
        acts, may = score.meant(line)
        network = kept(author[name], known)
        best, worst = ends(found, network.acts, network.may)
        ways = {REGISTERED: (acts, [score.held(findings, acts, may) for findings in found]),
                KEPT: (network.acts, [score.held(findings, network.acts, network.may) for findings in found]),
                BEST: (network.acts, list(best)), WORST: (network.acts, list(worst))}
        alone = {}
        for way, (its, said) in ways.items():
            alone[way] = score.Tally()
            for tally in (columns[way][line["family"]], alone[way]):
                tally.add(name, its, said, sum(share) / len(share))
        figures = {way: beside.rows(tally) for way, tally in alone.items()}
        if any(one != figures[REGISTERED] for one in figures.values()):
            why = list(network.why)
            if figures[WORST] != figures[KEPT]:
                why.append("one finding could answer more than one act")
            otherwise.append((line["family"], name, why, alone))
    if {family: vars(tally) for family, tally in columns[REGISTERED].items()} != {
            family: vars(tally) for family, tally in registered.items()}:
        raise truth.Stop("this program's loop does not give score.py's figures")
    columns[REGISTERED] = registered
    unread = [name for name, one in author.items() if _sentence(one) and _on(one, known) is None]
    return columns, otherwise, unread, left_out


def told(tally):
    """One network by one way of counting, in a line."""
    acts = [f"{act}: {what}" for act, own in sorted(tally.acts.items()) for what in own]
    false = [f"false finding: {', '.join(kinds)}" for _, _, kinds in tally.false]
    return "; ".join([*(acts or ["nothing acts that a client could see"]), *false])


def show(columns, otherwise, unread, left_out, out):
    print(beside.HEAD, file=out)
    print("\"No word\" is \"could not tell\"; in the last two columns also an act whose only word went to another.", file=out)
    beside.show(columns, out)
    print(f"\nCounted otherwise than registered: {len(otherwise)} networks", file=out)
    for family, name, why, alone in otherwise:
        print(f"\n  {family}, {name}: {'; '.join(why)}", file=out)
        before = None
        for way in (REGISTERED, KEPT, BEST, WORST):
            said = told(alone[way])
            print(f"    {way}: {'the same' if said == before else said}", file=out)
            before = said
    if unread:
        print(f"\nWhat acts unseen could not be read, and counts as registered: {', '.join(unread)}", file=out)
    for one in left_out:
        print(f"void: {one}", file=out)


def main():
    if len(sys.argv) != 5:
        sys.exit(__doc__)
    try:
        with open(sys.argv[1], encoding="utf-8") as file:
            table = json.load(file)
        found = count(score.load(sys.argv[2]), table, score.load(sys.argv[3]), sys.argv[4])
    except (truth.Stop, OSError, ValueError, KeyError) as error:
        sys.exit(f"stopped: {error}")
    show(*found, sys.stdout)


if __name__ == "__main__":
    main()
