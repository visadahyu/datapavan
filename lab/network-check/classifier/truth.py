#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Turns another author's truth into what score.py reads, by a table that is written before any network is opened.

    python3 -I truth.py --check TABLE.json WORDS.json              before the opening: whether the table has every word of the
                                                                   author's list, and no other
    python3 -I truth.py TABLE.json TRUTH.jsonl LIST.jsonl OUT      after it: OUT has a line for each run in LIST (heldout.py)

WORDS.json is the author's list: {"word": "a sentence on it", ...}, or a list of words. TRUTH.jsonl has one object a network:

  name, family     the network's, as LIST has them
  acts             the words of what a client could notice, each once; there also when it is empty
  either           groups of words that no client could tell apart in this network
  may              words that are as true of it, but only follow from another act
  unseen           true or a sentence: something acts that no client could notice, and "acts" and "either" are empty; or a list
                   of words of such acts, which stand in none of the other three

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


def check(found, words):
    """The table against the author's list of words."""
    known, _, _ = table(found)
    if len(set(words)) < len(words):
        raise Stop("a word twice in the author's list")
    if missing := set(words) - set(known):
        raise Stop(f"not in the table: {', '.join(sorted(missing))}")
    if more := set(known) - set(words):
        raise Stop(f"not in the author's list: {', '.join(sorted(more))}")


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
    if any(not isinstance(words, list) for words in (acts, groups, may, *groups)) or any(len(group) < 2 for group in groups):
        stop("acts, may and each group of either are lists of words, a group of two or more")
    every = [*acts, *may, *hidden, *(word for group in groups for word in group)]
    if unknown := [word for word in every if word not in known]:
        stop(f"not in the table: {', '.join(map(str, unknown))}")
    if len(set(every)) < len(every):
        stop("a word in two places")
    if unseen and not hidden and (acts or groups):
        stop("something acts unseen beside what is seen: unseen must name it")
    line = {"name": name, "family": families[truth["family"]], "acts": [], "either": [], "no_question": [], "may": []}
    for word in acts:
        answers, covers = known[word]
        for kinds in answers:
            line["acts" if len(kinds) == 1 else "either"].append(kinds[0] if len(kinds) == 1 else kinds)
        if covers is not None:
            line["no_question"].append({"word": word, "covers": covers})
        if not answers and covers is None:
            stop(f"{word} is no act by the table")
    for group in groups:
        # Naming what any of its words means is the whole answer to it.
        kinds = sorted({kind for word in group for answer in known[word][0] for kind in answer})
        covers = sorted({kind for word in group for kind in known[word][1] or []})
        if kinds:
            line["either"].append(kinds)
        else:
            line["no_question"].append({"word": " or ".join(group), "covers": covers})
    line["may"] = sorted({kind for word in may for answer in known[word][0] for kind in answer} |
                         {kind for word in may for kind in known[word][1] or []})
    # A kind that two of its acts have in common is one act for a client: the narrower answer holds.
    line["acts"] = sorted(set(line["acts"]))
    line["either"] = [kinds for kinds in line["either"] if not set(kinds) & set(line["acts"])]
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
            check(load(words[1]), list(said))
            print(f"the table has all {len(said)} words")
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
