#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Fixes R1's free constants on the training sessions, before the registration (rules.py marks them "training").

    python3 -I lab/shapes/fit.py SESSION... [--out FILE] [--counting payload|all] [--window N] [--small N]
    python3 -I lab/shapes/fit.py --try SESSION...        made-up sessions, to try the tool: writes nothing

Every point of a grid over the constants is scored on every session. A point is admissible when it makes no false statement in any
class that is not steady and small (classes.py), the acknowledgements over QUIC apart, which R1 as the ADR words it cannot
tell (EXEMPT). Of those, the points with the fewest missed episodes are kept; of those, the one furthest from any point that is not
kept, so that a small change of the traffic does not undo the choice. A distance is the largest number of grid steps along one
constant. The grid's own edge counts as a point not kept, since what lies past it was not tried, but where a constant can go no
further (no hold, all packets small).

It is done for both statistics of the spread and both readings of a packet. The deviation, the ADR's "spread" at its plainest, is
taken unless it has no admissible point or misses more episodes than the median's: that choice is made here, on training
sessions alone. The reading of a packet is no free constant: --counting says which is registered, and the other is told beside it.

Then the choice is made again without each family of senders, and scored on that family: how far it moves, and what it would
have got wrong, says how much it rests on who made the traffic.

--out writes the constants, with the sessions they came from, in the form `shapes.py --rules` reads. It is a registration only once its
date is added and it is committed. Refused with --out: made-up sessions, a set that lacks a class
the first condition is about, and one with no steady stretch to miss.
"""
import argparse
import itertools
import json
import os
import sys
from dataclasses import dataclass

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import classes  # noqa: E402
import counters  # noqa: E402
import rules  # noqa: E402
import scoring  # noqa: E402
from rules import DEVIATION, MEDIAN  # noqa: E402

EXEMPT = ("acks-quic",)
# Each constant's values, in order, and whether its first and its last are where it can go no further.
SHARE = ("small_share_pm", (510, 600, 700, 800, 850, 900, 950, 1000), (False, True))
RATE = ("min_per_s", (4, 6, 8, 10, 12, 15, 20), (False, False))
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
                if not rate or not total:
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


def outcomes(session, statistic, window_s, grid):
    """(false statements, missed episodes, episodes) of the session at every point of the grid, by point: a point is the places of its
    values along the grid's constants."""
    names = [name for name, _, _ in grid]
    values = {name: v for name, v, _ in grid}
    runs = session.cells[statistic]
    kinds = sorted({cell for _, _, cell in runs})
    episodes = [s for s in session.steady if len(s) >= window_s]
    known, out = {}, {}

    def holds(cell, place):
        share, rate, spread = cell
        if place["small_share_pm"] >= share or place["min_per_s"] >= rate:
            return False
        if statistic == DEVIATION:
            return place["spread_pm"] >= spread
        return spread[place["spread_pm"]] <= values["off_s"][place["off_s"]]

    for point in itertools.product(*(range(len(v)) for _, v, _ in grid)):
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
            false = sum(1 for first, stated, _ in said if scoring.is_false(first, stated, session.steady, window_s))
            missed = sum(1 for e in episodes if not any(scoring.finds(first, end, e, window_s) for first, _, end in said))
            known[key] = (false, missed, len(episodes))
        out[point] = known[key]
    return out


@dataclass(frozen=True)
class Choice:
    """The point chosen: the misses it has, how many steps it lies from a point not kept, and how many points were kept."""

    point: tuple
    missed: int
    episodes: int
    margin: int
    kept: int


def choose(false, missed, episodes, grid):
    """The choice among points with these false statements and misses, or None where no point is admissible."""
    admissible = [p for p in false if not false[p]]
    if not admissible:
        return None
    fewest = min(missed[p] for p in admissible)
    kept = {p for p in admissible if missed[p] == fewest}
    far = margins(kept, grid)
    margin = max(far.values())
    furthest = [p for p in kept if far[p] == margin]
    # Still tied: the one in their middle, by the steps to all the others; then the strictest, which is a fixed order.
    middle = lambda p: sum(abs(a - b) for q in furthest for a, b in zip(p, q))
    return Choice(min(furthest, key=lambda p: (middle(p), _strict(p, grid))), fewest, episodes, margin, len(kept))


def _strict(point, grid):
    """Orders points from the strictest: a larger share and rate, a tighter spread, a shorter hold."""
    return tuple(-i if name in ("small_share_pm", "min_per_s") else i for (name, _, _), i in zip(grid, point))


def margins(kept, grid):
    """Each kept point's distance to the nearest point not kept, the grid's open edges among those."""
    out, layer, left = {}, 1, set(kept)
    steps = [s for s in itertools.product((-1, 0, 1), repeat=len(grid)) if any(s)]

    def bare(point):
        for step in steps:
            other = tuple(a + b for a, b in zip(point, step))
            past = [0 if i < 0 else 1 for i, (_, values, _) in zip(other, grid) if not 0 <= i < len(values)]
            closed = [ends[0 if i < 0 else 1] for i, (_, values, ends) in zip(other, grid) if not 0 <= i < len(values)]
            if past and all(closed):
                continue  # the constant can go no further: nothing lies there
            if past or other not in left:
                return True
        return False

    while left:
        edge = {p for p in left if bare(p)}
        if not edge:  # every point of a grid closed on all sides
            edge = set(left)
        out.update(dict.fromkeys(edge, layer))
        left -= edge
        layer += 1
    return out


class Fit:
    """The grid's scores of a set of sessions for one statistic, kept by family so that each can be left out."""

    def __init__(self, sessions, statistic, window_s, grids=GRIDS):
        self.grid, self.window_s, self.statistic = grids[statistic], window_s, statistic
        self.sums = {}  # family: [false by point, missed by point, episodes]
        self.wrong = {}  # class: false by point
        for s in sessions:
            got = outcomes(s, statistic, window_s, self.grid)
            false, missed, total = self.sums.setdefault(s.family, [dict.fromkeys(got, 0), dict.fromkeys(got, 0), [0]])
            by_class = self.wrong.setdefault(s.kind, dict.fromkeys(got, 0))
            counts = counted(s.kind)
            for point, (f, m, _) in got.items():
                by_class[point] += f
                missed[point] += m
                if counts:
                    false[point] += f
            total[0] += next(iter(got.values()))[2]

    def choose(self, without=None):
        used = [v for family, v in self.sums.items() if family != without]
        add = lambda k: {p: sum(v[k][p] for v in used) for p in used[0][k]}
        return choose(add(0), add(1), sum(v[2][0] for v in used), self.grid)

    def constants(self, point):
        return {name: values[i] for (name, values, _), i in zip(self.grid, point)}

    def nearest(self):
        """Where no point is admissible: a point with the fewest false statements, and the classes that have them there."""
        total = {p: sum(v[0][p] for v in self.sums.values()) for p in next(iter(self.sums.values()))[0]}
        point = min(total, key=lambda p: (total[p], _strict(p, self.grid)))
        return point, {kind: by[point] for kind, by in self.wrong.items() if counted(kind) and by[point]}


def counted(kind):
    """Whether a false statement of this class rules a point out."""
    return not classes.CLASSES[kind][0] and kind not in EXEMPT


def better(deviation, median):
    """Which statistic is taken, by their choices: the deviation, unless it has none or misses more."""
    if median and (not deviation or median.missed < deviation.missed):
        return MEDIAN
    return DEVIATION if deviation else None


def tell(fit, say):
    """Prints one statistic's fit, its choice made again without each family; the choice."""
    choice = fit.choose()
    if not choice:
        point, wrong = fit.nearest()
        say(f"  {fit.statistic}: no point without a false statement; the fewest, at {fit.constants(point)}: "
            + ", ".join(f"{kind} {n}" for kind, n in sorted(wrong.items())))
        return None
    say(f"  {fit.statistic}: {fit.constants(choice.point)}: {choice.missed} of {choice.episodes} episodes missed; "
        f"{choice.kept} points as good, this one {choice.margin} steps from any other")
    also = {kind: by[choice.point] for kind, by in sorted(fit.wrong.items()) if by[choice.point]}
    if also:
        say("    false statements that ruled nothing out: " + ", ".join(f"{kind} {n}" for kind, n in also.items()))
    if len(fit.sums) < 2:
        say("    one family of senders: nothing to leave out")
    for family in sorted(fit.sums) if len(fit.sums) > 1 else ():
        again = fit.choose(without=family)
        if not again:
            say(f"    without {family}: no point without a false statement")
            continue
        false, missed, total = fit.sums[family]
        moved = {name: b - a for (name, _, _), a, b in zip(fit.grid, choice.point, again.point) if a != b}
        say(f"    without {family}: " + (f"moves by {moved} steps" if moved else "does not move")
            + f"; on {family} it then has {false[again.point]} false, {missed[again.point]} of {total[0]} episodes missed")
    return choice


def main(argv=None):
    parser = argparse.ArgumentParser(prog="fit.py", description="Fixes R1's free constants on training sessions (lab/shapes/README.md).")
    parser.add_argument("session", nargs="+")
    parser.add_argument("--try", dest="trying", action="store_true")
    parser.add_argument("--out")
    parser.add_argument("--counting", choices=(counters.PAYLOAD, counters.ALL), default=counters.PAYLOAD)
    parser.add_argument("--window", type=int, default=rules.R1.window_s)
    parser.add_argument("--small", type=int, default=rules.R1.small_max)
    args = parser.parse_args(argv)
    try:
        return run(args)
    except (scoring.SessionError, OSError, KeyError, ValueError) as e:
        print(f"fit.py: {type(e).__name__}: {e}", file=sys.stderr)
        return 1


def run(args):
    labels = [scoring.load_label(folder) for folder in args.session]
    split = scoring.may_score(labels, None)
    if split != ("test" if args.trying else "training"):
        raise scoring.SessionError(f"sessions of the split {split}: " + ("--try takes made-up ones" if args.trying else "constants are fitted on training sessions alone"))
    if args.trying and args.out:
        raise scoring.SessionError("made-up sessions fix no constant: --try writes nothing")
    names = [label["session"] for label in labels]
    if len(set(names)) != len(names):
        raise scoring.SessionError("a session given twice")
    if args.out:
        lacking = sorted({kind for kind in classes.CLASSES if counted(kind)} - {label["class"] for label in labels})
        if lacking:
            raise scoring.SessionError(f"no session of {', '.join(lacking)}: what is not tried cannot rule a point out")
    if args.trying:
        print("# Made-up sessions: this tries the tool. It fixes no constant.")
    prepared, voids, files = {counters.PAYLOAD: [], counters.ALL: []}, [], []
    for folder in args.session:
        session = scoring.load(folder)
        why = scoring.void(session.trace)
        if why:
            voids.append((session.label["session"], why))
            continue
        files.append([session.label["session"], [f["sha256"] for f in session.label["files"]]])
        for counting, kept in prepared.items():
            kept.append(prepare(session, args.window, args.small, counting))
    for name, why in voids:
        print(f"# void: {name}: {why}")
    if not files:
        raise scoring.SessionError("no session that can be scored")
    taken = {}
    for counting, sessions in prepared.items():
        print(f"packets with payload alone ({counting}):" if counting == counters.PAYLOAD else f"every packet ({counting}):")
        fits = {statistic: Fit(sessions, statistic, args.window) for statistic in GRIDS}
        choices = {statistic: tell(fit, print) for statistic, fit in fits.items()}
        statistic = better(choices[DEVIATION], choices[MEDIAN])
        print(f"  taken: {statistic or 'none'}")
        if statistic:
            taken[counting] = rules.R1(window_s=args.window, small_max=args.small, counting=counting, spread=statistic,
                                       **fits[statistic].constants(choices[statistic].point))
    if args.counting not in taken:
        print("no constant is fixed: no point is admissible")
        return 1
    if args.out:
        if not any(any(len(s) >= args.window for s in p.steady) for p in prepared[args.counting]):
            raise scoring.SessionError("no steady stretch of a window's length: nothing to miss, so nothing to fit")
        data = {"r1": rules.as_json(taken[args.counting]), "r0": rules.as_json(rules.R0()), "fitted_on": sorted(files), "void": sorted(v[0] for v in voids)}
        with open(args.out, "x", encoding="utf-8") as f:
            json.dump(data, f, indent=1)
            f.write("\n")
        print(f"written: {args.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
