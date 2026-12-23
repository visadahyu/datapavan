#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Fixes the free constants of R2 (rule2.py), the research rule on packets, on the training sessions R1's were fixed on.

    python3 -I lab/shapes/fit2.py SESSION... [--jobs N]                      what the fit says; writes nothing
    python3 -I lab/shapes/fit2.py SESSION... --beside FIT --out FILE         and R1's fit (fit.py --out) with R2's constants added
    python3 -I lab/shapes/fit2.py --try SESSION...                           made-up sessions, to try the tool: writes nothing

The principle is R1's and so is the code of the choice (fit.py): a point of the grid is admissible when it makes no false statement in any
class that is not steady and small, the acknowledgements over QUIC apart; of those the fewest missed episodes; of those the point
furthest from any worse one. What the two rules share has the same values in both grids. As there, it is told what bounds each constant,
and what the choice is without each class, and without each family's steady senders.

A comparison of the rules is one of what they see only if all else is the same. So --beside gives R1's window, small size, reading of a
packet and limits, and the sessions must be the very ones R1 was fitted on, by the hashes of their traces. FILE is then what `shapes.py --rules` and
compare2.py read, and with its date a registration of both.

Refused as in fit.py: held-out sessions always; trial sessions, which are there to try the chain and fix nothing; with --out, a set that
lacks a class the first condition is about, one with nothing to miss, and one in which no class rules out any point.
"""
import argparse
import json
import multiprocessing
import os
import sys
from dataclasses import dataclass

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import classes  # noqa: E402
import fit  # noqa: E402
import rule2  # noqa: E402
import rules  # noqa: E402
import scoring  # noqa: E402
from rule2 import R2  # noqa: E402

# As fit.py's: each constant's values, in order, and whether its first and its last are where it can go no further. The three R1 has too are R1's.
NEAR = ("near_pm", (50, 100, 150, 200, 250, 300, 400), (False, False))
OFF = ("off_pm", (10, 20, 30, 50, 70, 100, 150, 200, 300), (False, False))
GRID = (fit.SHARE, NEAR, OFF, fit.RATE, fit.HOLD)
SHARED = ("window_s", "small_max", "counting")  # R1's, taken over


@dataclass
class Prepared:
    """A session with nothing of its trace left but what the grid needs: runs of windows with equal cells. A cell holds, for each flow
    that some point of the grid passes, how many of the shares and of the rates it passes, and for each `near_pm` the first `off_pm`."""

    name: str
    kind: str
    family: str
    whole: range
    steady: list
    cells: list  # [(first start, last start, cell)]


def flow_cell(sent, window_s):
    """What of the grid one flow's window passes, or None where no point does."""
    moments = [us for us, _ in sent]
    small, total = sum(1 for _, s in sent if s), len(sent)
    share = fit._passed(fit.SHARE[1], lambda v: small * 1000 >= v * total)
    if not share:
        return None
    t = rule2.step(moments)
    rate = fit._passed(fit.RATE[1], lambda v: rule2.slow_enough(t, v))
    if not rate:
        return None
    off = []
    for near in NEAR[1]:
        covered = rule2.in_rhythm(moments, t, near)
        off.append(fit._passed(OFF[1], lambda v: not rule2.few_off(window_s, covered, v)))
    return (share, rate, tuple(off)) if min(off) < len(OFF[1]) else None


def prepare(session, like):
    """What the grid needs of a session; `like`, an R2, has the constants that are not fitted."""
    label = session.label
    whole, steady = scoring.times(label, session.trace.wall_start)
    kept = []
    for run in rule2.derive(session.trace.events, like.small_max, like.counting):
        at = {}  # a window's first second: its flows' cells
        for flow in run.apps.get(label["uid"], ()):
            for start in rule2.starts(run, label["uid"], flow, like.window_s):
                cell = flow_cell(run.sent(label["uid"], flow, start, like.window_s), like.window_s)
                if cell:
                    at.setdefault(start, set()).add(cell)
        for start in sorted(at):
            cell = tuple(sorted(at[start]))
            if kept and kept[-1][1] == start - 1 and kept[-1][2] == cell:
                kept[-1][1] = start
            else:
                kept.append([start, start, cell])
    return Prepared(label["session"], label["class"], label["family"], whole, steady, kept)


def outcomes(session, window_s, points):
    """(false statements, missed episodes, episodes) of the session: the first two as lists over the grid's points."""
    kinds = sorted({cell for _, _, cell in session.cells})
    episodes = [s for s in session.steady if len(s) >= window_s]
    known, false, missed = {}, [], []
    for share, near, off, rate, hold in points:
        passes = tuple(any(share < s and rate < r and off >= o[near] for s, r, o in cell) for cell in kinds)
        if (passes, hold) not in known:
            passing = {cell for cell, yes in zip(kinds, passes) if yes}
            held = []
            for first, last, cell in session.cells:
                if cell in passing:
                    if held and held[-1][1] == first - 1:
                        held[-1][1] = last
                    else:
                        held.append([first, last])
            said = [s for s in rules.spans(held, window_s, fit.HOLD[1][hold]) if scoring.raised_within(s[1], session.whole)]
            known[passes, hold] = (sum(1 for first, stated, _ in said if scoring.is_false(first, stated, session.steady, window_s)),
                                   sum(1 for e in episodes if not any(scoring.finds(first, end, e, window_s) for first, _, end in said)))
        n, m = known[passes, hold]
        false.append(n)
        missed.append(m)
    return false, missed, len(episodes)


class Fit(fit.Fit):
    """The grid's scores of a set of prepared sessions, by class and family. The choice and what is told of it are R1's (fit.py)."""

    def __init__(self, sessions, window_s):
        self.grid, self.window_s, self.statistic = GRID, window_s, "rhythm"
        self.points = fit.points(GRID)
        self.scores = {}
        for s in sessions:
            false, missed, episodes = outcomes(s, window_s, self.points)
            kept = self.scores.setdefault((s.kind, s.family), [[0] * len(self.points), [0] * len(self.points), 0])
            kept[0] = [a + b for a, b in zip(kept[0], false)]
            kept[1] = [a + b for a, b in zip(kept[1], missed)]
            kept[2] += episodes


def tell_without(f, choice, say):
    """Prints the choice made again without each class, and without each family's steady senders, scored on what was left out."""
    pairs = sorted(f.scores)
    steady = lambda kind: classes.CLASSES[kind][0]
    families = sorted({family for kind, family in pairs if steady(kind)})
    ways = [(f"the class {name}", lambda k, _, name=name: k == name) for name in sorted({kind for kind, _ in pairs})]
    if len(families) > 1:
        ways += [(f"{name}'s steady senders", lambda k, g, name=name: g == name and steady(k)) for name in families]
    else:
        say("  one family of steady senders: none to leave out")
    here, still = f.constants(choice.point), 0
    for words, out in ways:
        used = lambda k, g: not out(k, g)
        if not any(steady(k) and used(k, g) for k, g in pairs):
            continue
        again = f.choose(used)  # fewer sessions rule out fewer points: there is one
        false, missed, episodes = f.at(again.point, out)
        moved = {k: v for k, v in f.constants(again.point).items() if here[k] != v}
        if moved or false or missed:
            say(f"  without {words}: " + (f"moves to {moved}" if moved else "does not move")
                + f"; it then has {false} false statements, {missed} of {episodes} episodes missed")
        else:
            still += 1
    say(f"  without each of {still} others nothing moves, and nothing is wrong on what was left out")


def beside(path, labels):
    """(R1's fit in `path`, an R2 with what it takes over from it, its limits). Refused: other sessions than those R1 was fitted on, or left
    out as void, and one that has an R2 already."""
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    if "r2" in data:
        raise scoring.SessionError(f"{path} has an R2 already")
    r1 = rules.from_json(rules.R1, data["r1"])
    given = {label["session"]: sorted(f["sha256"] for f in label["files"]) for label in labels}
    fitted = {name: sorted(files) for name, files in data["fitted_on"]}
    other = sorted(name for name in set(given) | set(fitted) if given.get(name) != fitted.get(name) and not (name in given and name in data["void"]))
    if other:
        raise scoring.SessionError(f"not the sessions R1 was fitted on: {', '.join(other[:5])}{' and more' if len(other) > 5 else ''}")
    return data, R2(**{name: getattr(r1, name) for name in SHARED}), rules.from_json(scoring.Limits, data["limits"])


def prepared(job):
    """(the name, why it is void or None, what the grid needs, the traces' hashes) of one session."""
    folder, like, limits = job
    session = scoring.load(folder)
    why = scoring.void(session, limits)
    return session.label["session"], why, None if why else prepare(session, like), [f["sha256"] for f in session.label["files"]]


def main(argv=None):
    parser = argparse.ArgumentParser(prog="fit2.py", description="Fixes R2's free constants on training sessions (lab/shapes/README.md).")
    parser.add_argument("session", nargs="+")
    parser.add_argument("--try", dest="trying", action="store_true")
    parser.add_argument("--beside")
    parser.add_argument("--out")
    parser.add_argument("--jobs", type=int, default=1)
    args = parser.parse_args(argv)
    try:
        return run(args)
    except (scoring.SessionError, OSError, KeyError, ValueError) as e:
        print(f"fit2.py: {type(e).__name__}: {e}", file=sys.stderr)
        return 1


def run(args):
    labels = [scoring.load_label(folder) for folder in args.session]
    split = "heldout" if any(label["split"] == "heldout" for label in labels) else scoring.may_read(labels, None)
    if split != ("test" if args.trying else "training"):
        raise scoring.SessionError(f"sessions of the split {split}: " + ("--try takes made-up ones" if args.trying else "constants are fitted on training sessions alone"))
    if args.trying and (args.out or args.beside):
        raise scoring.SessionError("made-up sessions fix no constant: --try writes nothing and reads no fit")
    if bool(args.out) != bool(args.beside):
        raise scoring.SessionError("--out and --beside go together: R2 is registered beside R1 or not at all")
    if args.out:
        lacking = sorted({kind for kind in classes.CLASSES if fit.counted(kind)} - {label["class"] for label in labels})
        if lacking:
            raise scoring.SessionError(f"no session of {', '.join(lacking)}: what is not tried cannot rule a point out")
    data, like, limits = beside(args.beside, labels) if args.beside else (None, R2(), scoring.Limits())
    if args.trying:
        print("# Made-up sessions: this tries the tool. It fixes no constant.")
    jobs = [(folder, like, limits) for folder in args.session]
    if args.jobs > 1:
        with multiprocessing.Pool(args.jobs) as pool:
            done = pool.map(prepared, jobs, chunksize=1)
    else:
        done = [prepared(job) for job in jobs]
    voids = [(name, why) for name, why, _, _ in done if why]
    sessions = [p for _, why, p, _ in done if not why]
    for name, why in voids:
        print(f"# void: {name}: {why}")
    if not sessions:
        raise scoring.SessionError("no session that can be scored")
    if data and sorted(name for name, _ in voids) != sorted(data["void"]):
        raise scoring.SessionError("other sessions are void than in R1's fit")
    if args.out and not any(len(stretch) >= like.window_s for p in sessions for stretch in p.steady):
        raise scoring.SessionError("no steady stretch of a window's length: nothing to miss, so nothing to fit")
    f = Fit(sessions, like.window_s)
    choice = fit.tell(f, print)
    if not choice:
        print("no constant is fixed: no point is admissible")
        return 1
    tell_without(f, choice, print)
    if args.out:
        if not any(f.total(lambda kind, _: fit.counted(kind), 0)):
            raise scoring.SessionError("no class rules out any point: the constants would be the grid's middle, not the traffic's")
        fixed = R2(**{name: getattr(like, name) for name in SHARED}, **f.constants(choice.point))
        with open(args.out, "x", encoding="utf-8") as out:
            json.dump({**data, "r2": rules.as_json(fixed)}, out, indent=1)
            out.write("\n")
        print(f"written: {args.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
