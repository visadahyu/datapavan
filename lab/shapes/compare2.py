#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""R1 (rules.py) and R2 (rule2.py) on the same labelled sessions, beside each other: what counts per second lose against packets.

    python3 -I lab/shapes/compare2.py SESSION... [--rules FILE | --registration FILE]

First the score table (scoring.py) with a row for each rule, by the same code, labels, limits and intervals. Then a row for each class, condition
and family that sets the rules against each other session by session: the episodes that one alone missed, the sessions that one alone stated
falsely, and the step R2 found, which describes a sender and says nothing about what it carries. No difference is tested, and no row
stands for several classes.

FILE is fit2.py's --out, and as a registration the same with its date; without one the rules have the values that only let the tools run.
Held-out sessions are read by a registration that has both rules, and by nothing else, under shapes.py's conditions.
"""
import argparse
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import rules  # noqa: E402
import scoring  # noqa: E402
from rule2 import R2  # noqa: E402

SHARED = ("window_s", "small_max", "counting")
WORDS = {
    "test": "# Made-up sessions: this table tests the tools. It measures no rule.",
    "trial": "# Trial sessions: played to try the chain. No figure of them is an error.",
    "training": "# Training sessions: the rules' constants may have been fitted to them. Not an error to cite.",
    "heldout": "# Held-out sessions, by rules registered before them.",
}
BESIDE = ("class", "condition", "family", "sessions", "episodes", "missed_r1_alone", "missed_r2_alone", "missed_both",
          "false_sessions_r1_alone", "false_sessions_r2_alone", "false_sessions_both", "r2_step_ms_least", "r2_step_ms_most")
KEPT = [i for i, name in enumerate(scoring.COLUMNS) if not name.startswith("r0_")]


class Said:
    """A rule that has read one session, so that it is read once: what scoring.py asks of a rule."""

    def __init__(self, rule, session):
        self.window_s, self.hold_s, self._said = rule.window_s, rule.hold_s, rule.said(session.trace.events)

    def said(self, _events):
        return self._said


def chosen(args):
    """(the registration or None, R1, R2, R0, the limits)."""
    registered = scoring.registration(args.registration) if args.registration else None
    if not (args.registration or args.rules):
        return None, rules.R1(), R2(), rules.R0(), scoring.Limits()
    with open(args.registration or args.rules, encoding="utf-8") as f:
        data = json.load(f)
    r1, r2 = rules.from_json(rules.R1, data["r1"]), rules.from_json(R2, data["r2"])
    differ = [name for name in SHARED if getattr(r1, name) != getattr(r2, name)]
    if differ:
        raise scoring.SessionError(f"the rules differ in {', '.join(differ)}: then they are not compared by what they see")
    return registered, r1, r2, rules.from_json(rules.R0, data["r0"]), rules.from_json(scoring.Limits, data["limits"])


def missed(session, said):
    """For each episode of the session, whether the statements `said` miss it: as scoring.score counts it."""
    whole, steady = scoring.times(session.label, session.trace.wall_start)
    ours = [s for s in said.said(None) if s.uid == session.label["uid"] and scoring.raised_within(s.stated, whole)]
    return [not any(scoring.finds(s.first, s.end, e, said.window_s) for s in ours) for e in steady if len(e) >= said.window_s]


def alone(pairs):
    """Of pairs of yes and no, how many are yes at the first alone, at the second alone, at both."""
    pairs = list(pairs)
    return [sum(1 for a, b in pairs if a and not b), sum(1 for a, b in pairs if b and not a), sum(1 for a, b in pairs if a and b)]


def compare(sessions, r1, r2, r0, limits):
    """({key: (R1's Row, R2's Row, [each session's episodes missed, by both], the steps)}, voids), one session at a time as they come."""
    rows, voids = {}, []
    for session in sessions:
        why = scoring.void(session, limits)
        if why:
            voids.append((session.label["session"], why))
            continue
        said = [Said(rule, session) for rule in (r1, r2)]
        (one,), (two,) = (scoring.table([session], s, r0, limits)[0] for s in said)
        kept = rows.setdefault(one.key, (scoring.Row(one.key), scoring.Row(one.key), [], []))
        kept[0].sessions.extend(one.sessions)
        kept[1].sessions.extend(two.sessions)
        kept[2].extend(zip(*(missed(session, s) for s in said)))
        whole, _ = scoring.times(session.label, session.trace.wall_start)
        kept[3].extend(s.step_us for s in said[1].said(None) if s.uid == session.label["uid"] and scoring.raised_within(s.stated, whole))
    return rows, voids


def beside(key, kept):
    """The row that sets the rules against each other."""
    one, two, episodes, steps = kept
    falsely = alone((a.false > 0, b.false > 0) for a, b in zip(one.sessions, two.sessions))
    ms = [f"{f(steps) / 1000:.1f}" for f in (min, max)] if steps else ["-", "-"]
    return [*key, len(one.sessions), len(episodes), *alone(episodes), *falsely, *ms]


def tsv(*cells):
    print("\t".join(str(c) for c in cells))


def run(args):
    registered, r1, r2, r0, limits = chosen(args)
    split = scoring.may_read([scoring.load_label(folder) for folder in args.session], registered)
    rows, voids = compare((scoring.after(scoring.load(folder), registered) for folder in args.session), r1, r2, r0, limits)
    print(WORDS[split])
    print(f"# split={split} r1={json.dumps(rules.asdict(r1))} r2={json.dumps(rules.asdict(r2))} limits={json.dumps(rules.asdict(limits))}")
    order = list(scoring.classes.CLASSES)
    ordered = sorted(rows.items(), key=lambda row: (order.index(row[0][0]), row[0][1:]))
    tsv("split", "rule", *(scoring.COLUMNS[i] for i in KEPT))
    for _, kept in ordered:
        for name, row in zip(("r1", "r2"), kept):
            cells = scoring.cells(row)
            tsv(split, name, *(cells[i] for i in KEPT))
    print()
    tsv("split", *BESIDE)
    for key, kept in ordered:
        tsv(split, *beside(key, kept))
    for name, why in voids:
        print(f"# void: {name}: {why}")
    given = {scoring.load_label(folder)["session"] for folder in args.session}
    for name, rest in sorted(scoring.ledger(args.session).items()):
        if name not in given:
            print(f"# played and not in this table: {name}: {' '.join(rest)}")


def main(argv=None):
    parser = argparse.ArgumentParser(prog="compare2.py", description="R1 and R2 on the same sessions (lab/shapes/README.md).")
    parser.add_argument("session", nargs="+")
    given = parser.add_mutually_exclusive_group()
    given.add_argument("--rules")
    given.add_argument("--registration")
    args = parser.parse_args(argv)
    try:
        run(args)
    except (scoring.SessionError, OSError, KeyError, ValueError) as e:
        print(f"compare2.py: {type(e).__name__}: {e}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
