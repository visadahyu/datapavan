#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Turns another author's truth into what score.py reads, by a table that is written before any network is opened.

    python3 -I truth.py --check TABLE.json WORDS.json              before the opening: whether the table has every word of the
                                                                   author's list, and no other
    python3 -I truth.py TABLE.json TRUTH.jsonl LIST.jsonl OUT      after it: OUT has a line for each run in LIST (heldout.py)

WORDS.json is the author's list: {"words": {"word": "a sentence on it", ...}, "fields": {...}, "families": {...}}, where the
fields and the families are those of the author's truth, or the words alone. TRUTH.jsonl has one object a network:

  name, family     the network's, as LIST has them
  acts             the words of what a client could notice, each once; there also when it is empty
  either           pairs of words, an act of the network's and what a client could take it for: either word is a whole answer to the
                   act, and no answer to the second word where that acts too. An act that is not in "acts" is one that no
                   client is expected to name: neither of the two is then asked for, nor wrong
  may              words that are as true of it, but only follow from another act
  unseen           true or a sentence: something acts that no client could notice, and "acts" is empty; or a list of words of
                   such acts, which stand in none of the other three. To name them is not wrong either

TABLE.json: {"words": {...}, "notes": [...], "families": {...}}. "notes" are the names of what the author says besides, which is
not read; any other name is refused. "families" are the author's names for them, with those they are counted in. Each word is
one of
  "kind"                           this kind of the rule's
  ["kind", "kind"]                 any of these is the whole answer
  {"all": ["kind", "kind"]}        two acts of the rule's, each to be named
  {"no question": ["kind", ...]}   the rule has none for it; these are the kinds whose text would cover it, or []
  {"no act": "why"}                a confounder's word: nothing that blocks

Whatever is not so stops the program with its place, and nothing is written: no word is guessed, none is left out."""

import json
import os
import sys

sys.dont_write_bytecode = True
sys.path[:0] = [os.path.dirname(os.path.abspath(__file__))]
import rule  # noqa: E402
import score  # noqa: E402

NEEDS, MAYBE = {"name", "family", "acts"}, {"either", "may", "unseen"}


class Stop(ValueError):
    """What cannot be turned into the rule's words as it stands."""


def _kinds(word, found, least):
    if not isinstance(found, list) or len(found) < least or len(set(found)) < len(found) or set(found) - set(rule.KINDS):
        raise Stop(f"{word}: {found!r} is no list of the rule's kinds")
    return found


def entry(word, said):
    """A word of the table: (its acts, each a list of kinds of which any is the answer; the kinds that cover it, or None)."""
    if isinstance(said, str):
        return [_kinds(word, [said], 1)], None
    if isinstance(said, list):
        return [_kinds(word, said, 1)], None
    if isinstance(said, dict) and len(said) == 1:
        (how, what), = said.items()
        if how == "all":
            return [[kind] for kind in _kinds(word, what, 2)], None
        if how == "no question":
            return [], _kinds(word, what, 0)
        if how == "no act" and isinstance(what, str) and what:
            return [], None
    raise Stop(f"{word}: {said!r} is nothing the table can say")


def table(found):
    if not isinstance(found, dict) or set(found) != {"words", "notes", "families"}:
        raise Stop('the table has "words", "notes" and "families"')
    if set(found["notes"]) & (NEEDS | MAYBE):
        raise Stop("what the truth is read from cannot be a note")
    return {word: entry(word, said) for word, said in found["words"].items()}, set(found["notes"]), found["families"]


def check(found, said):
    """The table against the author's list: its words, and where it names them its fields and families."""
    known, notes, families = table(found)
    whole = isinstance(said, dict) and isinstance(said.get("words"), dict)
    for what, own, theirs in (("word", set(known), list(said["words"] if whole else said)),
                              *((("field", notes | NEEDS | MAYBE, list(said["fields"])),
                                 ("family", set(families), list(said["families"]))) if whole else ())):
        # A name with a dot is of a field's own fields.
        theirs = [name for name in theirs if what != "field" or "." not in name]
        if len(set(theirs)) < len(theirs):
            raise Stop(f"a {what} twice in the author's list")
        if missing := set(theirs) - own:
            raise Stop(f"{what} not in the table: {', '.join(sorted(missing))}")
        if more := own - set(theirs):
            raise Stop(f"{what} not in the author's list: {', '.join(sorted(more))}")


def turned(truth, found):
    """One network's truth as score.py reads it, without its runs."""
    known, notes, families = found
    name = truth.get("name") if isinstance(truth, dict) else None

    def stop(why):
        raise Stop(f"{name}: {why}")
    if not isinstance(truth, dict) or not NEEDS <= set(truth):
        stop(f"it has not {', '.join(sorted(NEEDS))}")
    if more := set(truth) - NEEDS - MAYBE - notes:
        stop(f"the table does not say what {', '.join(sorted(more))} is")
    if truth["family"] not in families:
        stop(f"the table has no family {truth['family']!r}")
    acts, groups, may, unseen = truth["acts"], truth.get("either", []), truth.get("may", []), truth.get("unseen", False)
    hidden = unseen if isinstance(unseen, list) else []
    if any(not isinstance(words, list) for words in (acts, groups, may, *groups)) or any(len(group) != 2 for group in groups):
        stop("acts and may are lists of words, and each group of either is a pair of them")
    every = [*acts, *may, *hidden]
    if unknown := [word for word in [*every, *(word for group in groups for word in group)] if word not in known]:
        stop(f"not in the table: {', '.join(map(str, unknown))}")
    if len(set(every)) < len(every) or any(act == other or act in may or act in hidden for act, other in groups):
        stop("a word in two places")
    if unseen and not hidden and acts:
        stop("something acts unseen beside what is seen: unseen must name it")
    line = {"name": name, "family": families[truth["family"]], "acts": [], "either": [], "no_question": [], "may": []}
    # What each act could be taken for: the kinds of its pairs' second words.
    def of(word):
        answers, covers = known[word]
        return {kind for kinds in answers for kind in kinds} | set(covers or [])
    taken = {word: set().union(*(of(other) for act, other in groups if act == word)) for word in {act for act, _ in groups}}
    answered = {}
    for word in acts:
        answers, covers = known[word]
        if covers is not None:
            line["no_question"].append({"word": word, "covers": sorted({*covers, *taken.get(word, ())})})
        elif not answers:
            stop(f"{word} is no act by the table")
        for kinds in answers:
            answered.setdefault(frozenset(kinds), set()).update(taken.get(word, ()))
    # Two words for one kind are one act for a client, and the narrower answer holds.
    single = {kind for kinds in answered if len(kinds) == 1 for kind in kinds}
    whole = {frozenset(kinds | more) for kinds, more in answered.items() if len(kinds) == 1 or not kinds & single}
    line["acts"] = sorted(kind for kinds in whole if len(kinds) == 1 for kind in kinds)
    line["either"] = sorted(sorted(kinds) for kinds in whole if len(kinds) > 1)
    unasked = {*may, *hidden, *(word for group in groups if group[0] not in acts for word in group)}
    line["may"] = sorted({kind for word in unasked for kind in of(word)})
    try:
        score.meant(line)
    except ValueError as error:
        raise Stop(str(error)) from None
    return line


def turn(truths, found, listed):
    """The lines for every run in the list, which has the same networks as the truth."""
    found, runs, out = table(found), {}, []
    lines = {truth["name"]: turned(truth, found) for truth in truths}
    if len(lines) < len(truths):
        raise Stop("a network twice in the truth")
    for one in listed:
        if one["network"] not in lines:
            raise Stop(f"in the list and not in the truth: {one['network']}")
        if found[2].get(one["family"]) != lines[one["network"]]["family"]:
            raise Stop(f"{one['network']}: another family in the list than in the truth")
        runs.setdefault(one["network"], []).append(one["name"])
    for name, line in lines.items():
        out += [{**line, "run": run} for run in sorted(runs.get(name, []))]
    return out


def main():
    def load(name):
        with open(name, encoding="utf-8") as file:
            return json.load(file)
    words = sys.argv[1:]
    try:
        if len(words) == 3 and words[0] == "--check":
            said = load(words[2])
            check(load(words[1]), said)
            print(f"the table has all {len(said['words'] if 'fields' in said else said)} words")
        elif len(words) == 4:
            lines = turn(score.load(words[1]), load(words[0]), score.load(words[2]))
            with open(words[3], "w", encoding="utf-8") as file:
                file.writelines(json.dumps(line) + "\n" for line in lines)
            print(f"{len(lines)} runs of {len({line['name'] for line in lines})} networks")
        else:
            sys.exit(__doc__)
    except (Stop, OSError, ValueError, KeyError) as error:
        sys.exit(f"stopped: {error}")


if __name__ == "__main__":
    main()
