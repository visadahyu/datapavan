#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""What both-acts.py and baselines.py share: the head they print, and their tables, a column for each way of counting. The figures are
those of score.py's own Tally."""

import os
import sys

sys.dont_write_bytecode = True
sys.path[:0] = [os.path.dirname(os.path.dirname(os.path.abspath(__file__)))]
import score  # noqa: E402

HEAD = """After the fact, fixed before the opening: written on 2026-12-23, after the registration and before its test set was opened.
Not registered. The registered count is score.py's and stands, whatever is printed here (NOTE.md)."""


def rows(tally):
    """What is said of one family by one way of counting, in the words of score.py."""
    wrong = {blocked: sum(one[1] == blocked for one in tally.false) for blocked in (False, True)}
    counts = {what: sum(own[what] for own in tally.acts.values()) for what in reversed(score.WORST)}
    return {
        "acts": str(sum(counts.values())),
        **{f"  {what}": str(count) for what, count in counts.items()},
        **{f"networks {what}": score.share(count, tally.acting) for what, count in tally.whole.items()},
        "a false finding, without blocking": score.share(wrong[False], tally.none),
        "a false finding, with blocking": score.share(wrong[True], tally.acting),
        "\"could not tell\", of the questions": f"{100 * sum(tally.unknown) / len(tally.unknown):.0f} %" if tally.unknown else "none",
    }


def show(columns, out):
    """columns: {a way of counting: {family: Tally}}, all of the same families."""
    first = next(iter(columns.values()))
    for family, tally in first.items():
        print(f"\n== {family}: {tally.networks} networks, {tally.none} without blocking that a client could see, "
              f"{len(tally.void)} void", file=out)
        said = {name: rows(tallies[family]) for name, tallies in columns.items()}
        table = [["", *said], *([row, *(said[name][row] for name in said)] for row in next(iter(said.values())))]
        wide = [max(len(line[place]) for line in table) for place in range(len(table[0]))]
        for line in table:
            print("  " + "  ".join(word.ljust(width) for word, width in zip(line, wide)).rstrip(), file=out)
