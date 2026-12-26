#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Fixes R1's free constants on the training sessions, before the registration (rules.py marks them "training").

    python3 -I lab/shapes/fit.py SESSION... [--out FILE --least N] [--counting payload|all] [--window N] [--small N]
    python3 -I lab/shapes/fit.py --set SET ...           the sessions kept in a set (sets.py), with the same words after them
    python3 -I lab/shapes/fit.py --try SESSION...        made-up sessions, to try the tool: writes nothing

Every point of a grid over the constants is scored on every session. A point is admissible when it makes no false statement in any
class that is not steady and small (classes.py), the acknowledgements over QUIC apart, which R1 as the ADR words it cannot
tell (EXEMPT). Of those, the points with the fewest missed episodes are kept; of those, the one furthest from any point that is not
kept, so that a small change of the traffic does not undo the choice. A distance is the largest number of grid steps along one
constant. The grid's own edge counts as a point not kept, since what lies past it was not tried, but where a constant can go no
further (no hold, all packets small). A constant whose first value means "none" (the hold, the seconds that may be far) takes that value
where every value of it does as well: what no class asks for is not added, and the grid's middle would be nobody's finding.

It is done for both statistics of the spread and both readings of a packet. The deviation, the ADR's "spread" at its plainest, is
taken unless it has no admissible point or misses more episodes than the median's: that choice is made here, on training
sessions alone. The reading of a packet is no free constant: --counting says which is registered, and the other is told beside it.

**What the choice rests on.** The whole choice, statistic included, is made again without each class, and scored on that class: a class that
is stated falsely when it was not there to forbid it is one the constants hold for only because it was tried, and stands for others
that were not. It is made again without each family of senders of steady classes too, always with every class that is not
steady: without those nothing forbids any point, and a choice that does not move would say nothing. For each constant the classes are
named that bound it: those stated falsely one step looser, and those missed one step tighter.

--out writes the constants, with the sessions they came from, in the form `shapes.py --rules` reads. It is a registration only once its
date is added and it is committed. Refused with --out: made-up and trial sessions, a set in which any class has fewer than --least sessions
that can be scored, void ones apart, one with no steady stretch to miss, and one in which no class rules out any point. How many
sessions each class had, scored and void, is printed first and written beside the constants. So are the conditions and who made them: with --out
sessions of two conditions, or of two engines, senders or sets of tools, are refused, since a slow uplink's misses, or a fault mended
half-way, would pull the constants; --mixed takes them together, and what was written says so.
"""
import argparse
import itertools
import json
import math
import os
import sys
from collections import Counter
from dataclasses import dataclass

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import classes  # noqa: E402
import counters  # noqa: E402
import rules  # noqa: E402
import scoring  # noqa: E402
import sets  # noqa: E402
from rules import DEVIATION, MEDIAN  # noqa: E402

EXEMPT = ("acks-quic",)
# Each constant's values, in order, and whether its first and its last are where it can go no further.
SHARE = ("small_share_pm", (510, 600, 700, 800, 850, 900, 950, 1000), (False, True))
# The definition's own 10 (classes.MIN_PER_S) has a value on either side that is no sender's rate or is the next class's: 9, between it and the
# fastest class that is too slow (8), and 12, the slowest steady one. So where both classes hold it the choice is 10 and never 12, where a
# single packet left out would end a statement. 11 is left out on purpose: it would tie with 10, and a rule that asks for more than 10 misses senders
# that the definition calls steady.
RATE = ("min_per_s", (4, 6, 8, 9, 10, 12, 15, 20), (False, False))
HOLD = ("hold_s", (0, 1, 2, 3, 5, 10), (True, False))
GRIDS = {
    DEVIATION: (SHARE, ("spread_pm", (50, 100, 150, 200, 250, 300, 350, 400, 500), (False, False)), RATE, HOLD),
    MEDIAN: (SHARE, ("spread_pm", (100, 200, 300, 400), (False, False)), ("off_s", (0, 1, 2, 3, 5, 8), (True, False)), RATE, HOLD),
}


@dataclass
class Prepared:
    """A session with nothing of its trace left but what the grid needs: its windows as runs of equal cells, for each statistic.
    A cell says, for each constant, which of its values the window passes."""

    name: str
    kind: str
    family: str
    whole: range
    steady: list
    cells: dict  # statistic: [(first start, last start, cell)]


def _passed(values, test):
    """How many of `values`, taken in order, pass `test`, which none does after one that does not."""
    return next((i for i, v in enumerate(values) if not test(v)), len(values))


def prepare(session, window_s, small_max, counting, grids=GRIDS):
    """What the grid needs of a session."""
    label = session.label
    whole, steady = scoring.times(label, session.trace.wall_start)
    cells = {statistic: [] for statistic in grids}
    axes = {statistic: {name: values for name, values, _ in grid} for statistic, grid in grids.items()}
    for run in counters.derive(session.trace.events, small_max, counting):
        if label["uid"] not in run.apps:
            continue
        for start in rules.starts(run, label["uid"], window_s):
            window = run.window(label["uid"], start, window_s)
            ups = [s.up for s in window]
            total, small = sum(ups), sum(s.small for s in window)
            squares = ordered = None
            for statistic, axis in axes.items():
                rate = _passed(axis["min_per_s"], lambda v: total >= v * window_s)
                if not rate:
                    continue  # no point of the grid holds here
                share = _passed(axis["small_share_pm"], lambda v: small * 1000 >= v * total)
                if statistic == DEVIATION:
                    squares = sum(x * x for x in ups) if squares is None else squares
                    fails = _passed(axis["spread_pm"], lambda v: not rules.below_deviation(window_s, total, squares, v))
                    cell = (share, rate, fails)
                else:
                    ordered = sorted(ups) if ordered is None else ordered
                    cell = (share, rate, tuple(rules.far_from_median(ordered, v) for v in axis["spread_pm"]))
                kept = cells[statistic]
                if kept and kept[-1][1] == start - 1 and kept[-1][2] == cell:
                    kept[-1][1] = start
                else:
                    kept.append([start, start, cell])
    return Prepared(label["session"], label["class"], label["family"], whole, steady, cells)


def points(grid):
    """Every point of the grid, in the order all scores are kept in: a point is the places of its values along the constants."""
    return list(itertools.product(*(range(len(v)) for _, v, _ in grid)))


def outcomes(session, statistic, window_s, grid):
    """(false statements, missed episodes, episodes) of the session: the first two as lists over the grid's points."""
    names = [name for name, _, _ in grid]
    values = {name: v for name, v, _ in grid}
    runs = session.cells[statistic]
    kinds = sorted({cell for _, _, cell in runs})
    episodes = [s for s in session.steady if len(s) >= window_s]
    known, false, missed = {}, [], []

    def holds(cell, place):
        share, rate, spread = cell
        if place["small_share_pm"] >= share or place["min_per_s"] >= rate:
            return False
        if statistic == DEVIATION:
            return place["spread_pm"] >= spread
        return spread[place["spread_pm"]] <= values["off_s"][place["off_s"]]

    for point in points(grid):
        place = dict(zip(names, point))
        key = (tuple(holds(cell, place) for cell in kinds), place["hold_s"])
        if key not in known:
            passing = {cell for cell, passes in zip(kinds, key[0]) if passes}
            held = []
            for first, last, cell in runs:
                if cell in passing:
                    if held and held[-1][1] == first - 1:
                        held[-1][1] = last
                    else:
                        held.append([first, last])
            said = [s for s in rules.spans(held, window_s, values["hold_s"][place["hold_s"]]) if scoring.raised_within(s[1], session.whole)]
            known[key] = (sum(1 for first, stated, _ in said if scoring.is_false(first, stated, session.steady, window_s)),
                          sum(1 for e in episodes if not any(scoring.finds(first, end, e, window_s) for first, _, end in said)))
        false.append(known[key][0])
        missed.append(known[key][1])
    return false, missed, len(episodes)


@dataclass(frozen=True)
class Choice:
    """The point chosen: the misses it has, how many steps it lies from a point not kept, and how many points were kept."""

    point: tuple
    missed: int
    episodes: int
    margin: int
    kept: int


def choose(false, missed, episodes, grid):
    """The choice among the grid's points with these false statements and misses, or None where no point is admissible."""
    admissible = [m for f, m in zip(false, missed) if not f]
    if not admissible:
        return None
    fewest = min(admissible)
    kept = [not f and m == fewest for f, m in zip(false, missed)]
    far = margins(kept, grid)
    margin = max(far)
    furthest = [p for p, d in zip(points(grid), far) if d == margin]
    # Still tied: the one in their middle, by the steps to all the others; then the strictest, which is a fixed order.
    along = [sorted(p[k] for p in furthest) for k in range(len(grid))]
    middle = lambda p: sum(sum(abs(p[k] - v) * n for v, n in Counter(along[k]).items()) for k in range(len(grid)))
    point = min(furthest, key=lambda p: (middle(p), _strict(p, grid)))
    at = {p: i for i, p in enumerate(points(grid))}
    for k, (_, values, (none, _)) in enumerate(grid):
        if none and all(kept[at[(*point[:k], i, *point[k + 1 :])]] for i in range(len(values))):
            point = (*point[:k], 0, *point[k + 1 :])
    return Choice(point, fewest, episodes, far[at[point]], sum(kept))


def _strict(point, grid):
    """Orders points from the strictest: a larger share and rate, a tighter spread, a shorter hold."""
    return tuple(-i if name in ("small_share_pm", "min_per_s") else i for (name, _, _), i in zip(grid, point))


def margins(kept, grid):
    """For each point, in order, its distance to the nearest one not kept, 0 where it is not kept itself. Layer by layer: what has every
    neighbour kept, along each constant in turn, stays. Past an open end of a constant nothing is kept; a closed end has
    nothing past it."""
    sizes = [len(values) for _, values, _ in grid]
    strides = [math.prod(sizes[k + 1 :]) for k in range(len(sizes))]
    far, left = [int(k) for k in kept], list(kept)
    while any(left):
        inner = left
        for size, stride, (_, _, (first, last)) in zip(sizes, strides, grid):
            now = []
            for i, here in enumerate(inner):
                at = i // stride % size
                now.append(here and (inner[i - stride] if at else first) and (inner[i + stride] if at < size - 1 else last))
            inner = now
        if inner == left:  # a grid closed on every side, all of it kept
            break
        for i, stays in enumerate(inner):
            far[i] += stays
        left = inner
    return far


class Fit:
    """The grid's scores of a set of sessions for one statistic, kept by class and family so that each can be left out."""

    def __init__(self, sessions, statistic, window_s, grids=GRIDS):
        self.grid, self.window_s, self.statistic = grids[statistic], window_s, statistic
        self.points = points(self.grid)
        self.scores = {}  # (class, family): [false, missed, episodes], the first two over the points
        for s in sessions:
            false, missed, episodes = outcomes(s, statistic, window_s, self.grid)
            kept = self.scores.setdefault((s.kind, s.family), [[0] * len(self.points), [0] * len(self.points), 0])
            kept[0] = [a + b for a, b in zip(kept[0], false)]
            kept[1] = [a + b for a, b in zip(kept[1], missed)]
            kept[2] += episodes

    def total(self, used, which):
        """The sum over the (class, family) pairs that `used` passes: 0, false statements; 1, misses."""
        out = [0] * len(self.points)
        for key, scores in self.scores.items():
            if used(*key):
                out = [a + b for a, b in zip(out, scores[which])]
        return out

    def choose(self, used=lambda kind, family: True):
        return choose(self.total(lambda k, f: used(k, f) and counted(k), 0), self.total(used, 1),
                      sum(s[2] for key, s in self.scores.items() if used(*key)), self.grid)

    def at(self, point, used):
        """(false statements, misses, episodes) at a point, of the pairs that `used` passes."""
        i = self.points.index(point)
        kept = [s for key, s in self.scores.items() if used(*key)]
        return sum(s[0][i] for s in kept), sum(s[1][i] for s in kept), sum(s[2] for s in kept)

    def constants(self, point):
        return {name: values[i] for (name, values, _), i in zip(self.grid, point)}

    def nearest(self):
        """Where no point is admissible: a point with the fewest false statements, and the classes that have them there."""
        total = self.total(lambda kind, _: counted(kind), 0)
        i = min(range(len(total)), key=lambda i: (total[i], _strict(self.points[i], self.grid)))
        return self.points[i], self.stated(self.points[i], counted)

    def stated(self, point, which):
        """The classes that `which` passes with false statements at a point, and how many."""
        kinds = sorted({kind for kind, _ in self.scores if which(kind)})
        out = {kind: self.at(point, lambda k, _, kind=kind: k == kind)[0] for kind in kinds}
        return {kind: n for kind, n in out.items() if n}

    def bounds(self, choice):
        """What holds each constant where it is: along it from the choice, both ways, the first value at which a class is stated falsely or
        more is missed, and which classes those are; None where the grid's end comes first."""
        out = {}
        for k, (name, values, _) in enumerate(self.grid):
            ways = []
            for step in (-1, 1):
                found, i = None, choice.point[k] + step
                while found is None and 0 <= i < len(values):
                    point = (*choice.point[:k], i, *choice.point[k + 1 :])
                    false = self.stated(point, counted)
                    missed = [kind for kind in sorted({kind for kind, _ in self.scores})
                              if self.at(point, lambda q, _, kind=kind: q == kind)[1] > self.at(choice.point, lambda q, _, kind=kind: q == kind)[1]]
                    if false or missed:
                        found = (values[i], sorted(false), missed)
                    i += step
                ways.append(found)
            out[name] = ways
        return out


def counted(kind):
    """Whether a false statement of this class rules a point out."""
    return not classes.CLASSES[kind][0] and kind not in EXEMPT


def better(deviation, median):
    """Which statistic is taken, by their choices: the deviation, unless it has none or misses more."""
    if median and (not deviation or median.missed < deviation.missed):
        return MEDIAN
    return DEVIATION if deviation else None


def taken(fits, used=lambda kind, family: True):
    """(the statistic, its choice) made on the pairs that `used` passes; (None, None) where neither has an admissible point."""
    choices = {statistic: fit.choose(used) for statistic, fit in fits.items()}
    statistic = better(choices[DEVIATION], choices[MEDIAN])
    return statistic, choices.get(statistic)


def tell(fit, say):
    """Prints one statistic's fit; its choice."""
    choice = fit.choose()
    if not choice:
        point, wrong = fit.nearest()
        say(f"  {fit.statistic}: no point without a false statement; the fewest, at {fit.constants(point)}: "
            + ", ".join(f"{kind} {n}" for kind, n in wrong.items()))
        return None
    say(f"  {fit.statistic}: {fit.constants(choice.point)}: {choice.missed} of {choice.episodes} episodes missed; "
        f"{choice.kept} points as good, this one {choice.margin} steps from any other")
    also = fit.stated(choice.point, lambda kind: not counted(kind))
    if also:
        say("    false statements that ruled nothing out: " + ", ".join(f"{kind} {n}" for kind, n in also.items()))
    for name, ways in fit.bounds(choice).items():
        for way, found in zip(("down", "up"), ways):
            if found:
                value, false, missed = found
                say(f"    {name} {way} to {value}: " + "; ".join([f"false: {', '.join(false)}"] * bool(false) + [f"missed: {', '.join(missed)}"] * bool(missed)))
            else:
                say(f"    {name} {way}: nothing within the grid holds it")
    return choice


def tell_without(fits, statistic, choice, say):
    """Prints the whole choice made again without each class, and without each family's steady senders, scored on what was left out."""
    pairs = sorted({key for fit in fits.values() for key in fit.scores})
    steady = lambda kind: classes.CLASSES[kind][0]
    families = sorted({family for kind, family in pairs if steady(kind)})
    ways = [(f"the class {name}", lambda k, f, name=name: k == name) for name in sorted({kind for kind, _ in pairs})]
    if len(families) > 1:
        ways += [(f"{name}'s steady senders", lambda k, f, name=name: f == name and steady(k)) for name in families]
    else:
        say("  one family of steady senders: none to leave out")
    here = {**fits[statistic].constants(choice.point), "spread": statistic}
    still = 0
    for words, out in ways:
        used = lambda k, f: not out(k, f)
        if not any(steady(k) and used(k, f) for k, f in pairs):
            continue
        other, again = taken(fits, used)
        there = {**fits[other].constants(again.point), "spread": other}  # fewer sessions rule out fewer points: there is one
        false, missed, episodes = fits[other].at(again.point, out)
        moved = {k: v for k, v in there.items() if here.get(k) != v}
        still += not (moved or false or missed)
        if moved or false or missed:
            say(f"  without {words}: " + (f"moves to {moved}" if moved else "does not move")
                + f"; it then has {false} false statements, {missed} of {episodes} episodes missed")
    say(f"  without each of {still} others nothing moves, and nothing is wrong on what was left out")


def main(argv=None):
    parser = argparse.ArgumentParser(prog="fit.py", description="Fixes R1's free constants on training sessions (lab/shapes/README.md).")
    parser.add_argument("session", nargs="*")
    parser.add_argument("--set", action="append", default=[])
    parser.add_argument("--try", dest="trying", action="store_true")
    parser.add_argument("--out")
    parser.add_argument("--least", type=int, default=0)
    parser.add_argument("--mixed", action="store_true")
    parser.add_argument("--counting", choices=(counters.PAYLOAD, counters.ALL), default=counters.PAYLOAD)
    parser.add_argument("--window", type=int, default=rules.R1.window_s)
    parser.add_argument("--small", type=int, default=rules.R1.small_max)
    args = parser.parse_args(argv)
    try:
        return run(args)
    except (scoring.SessionError, OSError, KeyError, ValueError) as e:
        print(f"fit.py: {type(e).__name__}: {e}", file=sys.stderr)
        return 1


def admitted(args):
    """(the labels, their makes, how many of each condition) of the sessions that constants may be fitted on, `args.session` and those of
    `args.set`, whose folders are then all in `args.session`. The refusals before any trace is read, for every rule that is fitted here."""
    args.session += [folder for one in args.set for folder in sets.kept(one)]
    labels = [scoring.load_label(folder) for folder in args.session]
    split = scoring.may_read(labels, None) if not any(label["split"] == "heldout" for label in labels) else "heldout"
    if split != ("test" if args.trying else "training"):
        raise scoring.SessionError(f"sessions of the split {split}: " + ("--try takes made-up ones" if args.trying else "constants are fitted on training sessions alone"))
    if args.trying and args.out:
        raise scoring.SessionError("made-up sessions fix no constant: --try writes nothing")
    if args.out and args.least < 1:
        raise scoring.SessionError("--out asks for --least N, the sessions each class must have: a class that is missing must not go unseen")
    made, conditions = scoring.makes(labels), Counter(scoring.condition(label) for label in labels)
    if args.out:
        scoring.one_make(labels, args.mixed)
        if any("-" in m for m in made):
            raise scoring.SessionError("sessions that do not say which engine, sender and tools made them")
        if len(conditions) > 1 and not args.mixed:
            raise scoring.SessionError("sessions of more than one condition (--mixed takes them together): " + "; ".join(sorted(conditions)))
    return labels, made, conditions


def enough(args, labels, made, conditions, voids, scored, steady, window_s):
    """Prints what a fit rests on, and refuses one that rests on too little: `scored`, how many sessions of each class can be scored; `steady`, the
    steady stretches of them all."""
    for name, why in voids:
        print(f"# void: {name}: {why}")
    given = Counter(label["class"] for label in labels)
    print("# conditions: " + "; ".join(f"{name} {n}" for name, n in sorted(conditions.items())))
    for m in made:
        print("# made by: " + ", ".join(f"{k} {v}" for k, v in zip(scoring.BY, m)))
    print("# sessions scored, and void: " + ", ".join(f"{kind} {scored[kind]}" + (f" ({given[kind] - scored[kind]})" if given[kind] > scored[kind] else "") for kind in classes.CLASSES))
    if not scored:
        raise scoring.SessionError("no session that can be scored")
    few = [f"{kind} {scored[kind]}" for kind in classes.CLASSES if scored[kind] < args.least]
    if args.out and few:
        raise scoring.SessionError(f"fewer than {args.least} sessions that can be scored: {', '.join(few)}: what is not tried rules no point out, and is missed by none")
    if args.out and not any(len(stretch) >= window_s for stretch in steady):
        raise scoring.SessionError("no steady stretch of a window's length: nothing to miss, so nothing to fit")


def run(args):
    labels, made, conditions = admitted(args)
    if args.trying:
        print("# Made-up sessions: this tries the tool. It fixes no constant.")
    prepared, voids, files = {counters.PAYLOAD: [], counters.ALL: []}, [], []
    for folder in args.session:
        session = scoring.load(folder)
        why = scoring.void(session)
        if why:
            voids.append((session.label["session"], why))
            continue
        files.append([session.label["session"], [f["sha256"] for f in session.label["files"]]])
        for counting, kept in prepared.items():
            kept.append(prepare(session, args.window, args.small, counting))
    scored = Counter(p.kind for p in prepared[args.counting])
    enough(args, labels, made, conditions, voids, scored, [stretch for p in prepared[args.counting] for stretch in p.steady], args.window)
    fixed = {}
    for counting, sessions in prepared.items():
        print(f"packets with payload alone ({counting}):" if counting == counters.PAYLOAD else f"every packet ({counting}):")
        fits = {statistic: Fit(sessions, statistic, args.window) for statistic in GRIDS}
        for fit in fits.values():
            tell(fit, print)
        statistic, choice = taken(fits)
        print(f"  taken: {statistic or 'none'}")
        if statistic:
            tell_without(fits, statistic, choice, print)
            fixed[counting] = rules.R1(window_s=args.window, small_max=args.small, counting=counting, spread=statistic,
                                       **fits[statistic].constants(choice.point))
            forbids = any(fits[statistic].total(lambda kind, _: counted(kind), 0))
            if args.out and counting == args.counting and not forbids:
                raise scoring.SessionError("no class rules out any point: the constants would be the grid's middle, not the traffic's")
    if args.counting not in fixed:
        print("no constant is fixed: no point is admissible")
        return 1
    if args.out:
        data = {"r1": rules.as_json(fixed[args.counting]), "r0": rules.as_json(rules.R0()), "limits": rules.as_json(scoring.Limits()), "fitted_on": sorted(files), "void": sorted(v[0] for v in voids),
                "conditions": sorted(conditions), "by": [dict(zip(scoring.BY, m)) for m in made], "least": args.least, "sessions": {kind: scored[kind] for kind in classes.CLASSES}}
        with open(args.out, "x", encoding="utf-8") as f:
            json.dump(data, f, indent=1)
            f.write("\n")
        print(f"written: {args.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
