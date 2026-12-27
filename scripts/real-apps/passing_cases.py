#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The cases that the lab's rule of what passes through an app must answer alike in both its forms: features.py, the lab's own (its
bursts of 20 ms and 1 KiB, matched one to one by the `either` lag), and core/net/src/engine/passing.rs, the engine's
(core/net/testdata/passing-cases.txt, which `cargo test` reads).

    scripts/real-apps/passing_cases.py --write     writes the file from features.py's answers
    scripts/real-apps/passing_cases.py --check     fails where the file is not what features.py answers, or a named case is not
                                                   what was set down for it by hand
    scripts/real-apps/passing_cases.py --random SEED COUNT    prints made-up cases, with features.py's answers, for a longer comparison

A line each, times in milliseconds of the wall clock:

    constants ...                 the rule's numbers, which the engine holds to its own
    case NAME                     a new app
    f FLOW NAME ADDRESS           a connection of its, named so by a DNS answer, or - for none
    u AT FLOW BYTES               the app sent so many bytes on it
    d AT FLOW BYTES               the app received them
    e AT FLOW                     the connection ended
    look AT                       what waits is looked at, as at each reading of the apps' states: no answer changes by it
    r AT = PLACES ARRIVED PASSED  in the minute of AT and the 14 before it: the places that a connection reached, by its first answer or
                                  its end; the bursts that arrived; and those of them that were passed on

What the engine does otherwise, for want of room, is in no case: a burst that takes longer than 100 ms to have 1 KiB, more than 32
bursts that wait, and two bursts one way that begin in one millisecond, whose order it does not know.
"""
import pathlib
import random
import sys

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import features  # noqa: E402
from bursttrace import Event  # noqa: E402

FILE = HERE.parents[1] / "core/net/testdata/passing-cases.txt"
T = 1_800_000_000_000  # Each case begins at the beginning of a minute.
MINUTE = 60_000
WINDOW, GAP, LEAST = 15, 20, 1024
UID = 10_100
FILLED_IN = 100
SUFFIXES = features.Suffixes()


class Unfit(ValueError):
    """A case that asks what the engine is said to do otherwise."""


def flows_of(lines):
    flows = {}
    for kind, *of in lines:
        if kind == "f":
            n, name, address = of
            domain = SUFFIXES.registrable("" if name == "-" else name) or "-"
            flows[0, n] = features.Flow(0, n, "app", 6, 443, domain, features.prefix(address), 0, 0, False, 0, 0)
    return flows


def fit(events, bursts):
    """Refuses a case with a burst that fills late, or two that begin at once."""
    for b in bursts:
        size = 0
        for e in events:
            if (e.flow, e.down) == (b.flow, b.down) and b.start <= e.t <= b.end:
                size += e.bytes
                if size >= LEAST:
                    if e.t - b.start > FILLED_IN:
                        raise Unfit("a burst that fills late")
                    break
    starts = [(b.start, b.down) for b in bursts]
    if len(set(starts)) < len(starts):
        raise Unfit("two bursts begin at once")


def answer(lines, at):
    """The three numbers at `at`, of what the lines before say."""
    flows = flows_of(lines)
    events = [Event(t, 0, n, UID, kind == "d", False, size) for kind, t, n, size in (x for x in lines if x[0] in "ud")]
    bursts = [b for b in features.bursts(events, GAP) if b.bytes >= LEAST]
    fit(events, bursts)
    first = at // MINUTE - WINDOW + 1
    reached = {}
    for kind, t, n, *_ in (x for x in lines if x[0] in "de"):
        reached.setdefault(n, t)
    places = {flows[0, n].key for n, t in reached.items() if t // MINUTE >= first}
    arrived = sum(1 for b in bursts if b.down and b.start // MINUTE >= first)
    passed = sum(1 for a, _ in features.match(bursts, flows, "either") if a.start // MINUTE >= first)
    return f"{len(places)} {arrived} {passed}"


def played(name, lines):
    out = [f"case {name}"]
    for i, (kind, *of) in enumerate(lines):
        if kind == "f":
            out.append(" ".join(["f", *map(str, of)]))
            continue
        at, *more = of
        line = " ".join([kind, str(T + at), *map(str, more)])
        out.append(f"{line} = {answer(lines[:i], at)}" if kind == "r" else line)
    return out


GATE = ("f", 1, "gate.one.example", "198.51.100.1")
SITE = ("f", 2, "www.two.example", "203.0.113.1")
TWO = [GATE, SITE]


def at(gap, first=("d", 0, 1, 1500), second=2):
    """A burst on the first connection, and `gap` ms after its beginning one that leaves on another."""
    return [first, ("u", first[1] + gap, second, 1500), ("r", 5_000)]


# Each named case, and what it says at each reading, set down by hand from the rule's words.
NAMED = {
    "passed on at once": ([*TWO, *at(0)], ["1 1 1"]),
    "50 ms after": ([*TWO, *at(50)], ["1 1 1"]),
    "51 ms after": ([*TWO, *at(51)], ["1 1 0"]),
    "it left first": ([*TWO, ("u", 0, 2, 1500), ("d", 1, 1, 1500), ("r", 5_000)], ["1 1 0"]),
    "on the same connection": ([*TWO, *at(5, second=1)], ["1 1 0"]),
    "to the same site": ([GATE, ("f", 2, "cdn.one.example", "203.0.113.1"), *at(5)], ["1 1 0"]),
    "to two sites of a country's": ([("f", 1, "a.one.co.uk", "198.51.100.1"), ("f", 2, "b.two.co.uk", "198.51.100.2"), *at(5)], ["1 1 1"]),
    "to one site of a country's": ([("f", 1, "a.one.co.uk", "198.51.100.1"), ("f", 2, "b.one.co.uk", "203.0.113.1"), *at(5)], ["1 1 0"]),
    "with no name, to another network": ([GATE, ("f", 2, "-", "203.0.113.1"), *at(5)], ["1 1 1"]),
    "with no name, in the same network": ([GATE, ("f", 2, "-", "198.51.100.200"), *at(5)], ["1 1 0"]),
    "with no name, in another /48": ([("f", 1, "-", "2001:db8:1:ffff::1"), ("f", 2, "-", "2001:db8:2::1"), *at(5)], ["1 1 1"]),
    "with no name, in the same /48": ([("f", 1, "-", "2001:db8:1:ffff::1"), ("f", 2, "-", "2001:db8:1::1"), *at(5)], ["1 1 0"]),
    "a byte short to arrive": ([*TWO, *at(5, first=("d", 0, 1, 1023))], ["1 0 0"]),
    "just enough arrived": ([*TWO, *at(5, first=("d", 0, 1, 1024))], ["1 1 1"]),
    "a byte short to leave": ([*TWO, ("d", 0, 1, 1500), ("u", 5, 2, 1023), ("r", 5_000)], ["1 1 0"]),
    "enough by two that lie 20 ms apart": ([*TWO, ("d", 0, 1, 600), ("d", 20, 1, 600), ("u", 30, 2, 1500), ("r", 5_000)], ["1 1 1"]),
    "not by two that lie 21 ms apart": ([*TWO, ("d", 0, 1, 600), ("d", 21, 1, 600), ("u", 30, 2, 1500), ("r", 5_000)], ["1 0 0"]),
    # 40 packets 20 ms apart: from 0 to 780.
    "after its end": ([*TWO, *[("d", 20 * i, 1, 1500) for i in range(40)], ("u", 830, 2, 1500), ("r", 5_000)], ["1 1 1"]),
    "51 ms after its end": ([*TWO, *[("d", 20 * i, 1, 1500) for i in range(40)], ("u", 831, 2, 1500), ("r", 5_000)], ["1 1 0"]),
    "in the middle of it": ([*TWO, *[x for i in range(40) for x in ([("d", 20 * i, 1, 1500)] + ([("u", 405, 2, 1500)] if i == 20 else []))],
                             ("r", 5_000)], ["1 1 0"]),
    "one takes one": ([*TWO, ("d", 0, 1, 1500), ("d", 30, 1, 1500), ("u", 40, 2, 1500), ("u", 70, 2, 1500), ("r", 5_000)], ["1 2 2"]),
    "two arrived and one left": ([*TWO, ("d", 0, 1, 1500), ("d", 30, 1, 1500), ("u", 40, 2, 1500), ("r", 5_000)], ["1 2 1"]),
    # The first takes the earliest, though the second could have no other.
    "the first goes first": ([*TWO, ("f", 3, "-", "192.0.2.1"), ("d", 0, 1, 1500), ("d", 25, 3, 1500), ("u", 30, 2, 1500), ("u", 45, 3, 1500),
                              ("r", 5_000)], ["2 2 1"]),
    "one still going on is looked at when it ends": (
        [*TWO, *[("d", 20 * i, 1, 1500) for i in range(20)], ("d", 385, 2, 1500), ("d", 400, 1, 1500), ("u", 420, 2, 1500), ("r", 5_000)],
        ["2 2 1"]),
    "nothing yet": ([*TWO, ("d", 0, 1, 1500), ("r", 5_000)], ["1 1 0"]),
    "the window": ([*TWO, ("d", 59_990, 1, 1500), ("u", 60_010, 2, 1500), ("d", 60_500, 2, 10), ("r", 61_000), ("r", 15 * MINUTE - 1),
                    ("r", 15 * MINUTE), ("r", 16 * MINUTE - 1), ("r", 16 * MINUTE)],
                   ["2 1 1", "2 1 1", "1 0 0", "1 0 0", "0 0 0"]),
    "places": ([*TWO, ("f", 3, "cdn.two.example", "192.0.2.1"), ("f", 4, "-", "192.0.2.77"), ("f", 5, "-", "192.0.2.1"), ("d", 1, 1, 10),
                ("d", 2, 2, 10), ("r", 3), ("d", 4, 3, 10), ("r", 5), ("u", 6, 4, 10), ("r", 7), ("e", 8, 4), ("r", 9), ("d", 10, 5, 10),
                ("r", 11)], ["2 0 0", "2 0 0", "2 0 0", "3 0 0", "3 0 0"]),
}


def made_up(seed):
    """An app of a few connections, some of whose bursts follow others by about as long as the rule allows."""
    r = random.Random(seed)
    names = ["-", "-", "a.one.example", "b.one.example", "www.two.example", "x.three.co.uk", "y.four.co.uk"]
    count = r.randint(2, 5)
    lines = [("f", n, r.choice(names), f"{r.choice(['192.0.2', '198.51.100', '203.0.113'])}.{r.randint(1, 254)}") for n in range(1, count + 1)]
    events, now = [], 0
    for _ in range(r.randint(4, 14)):
        now += r.choice([r.randint(20, 200), r.randint(200, 3_000), r.randint(1, 40)])
        flow, packets, step = r.randint(1, count), r.randint(1, 12), r.randint(0, 20)
        size = r.choice([1500, 1500, 700, 300, 80])
        events += [("d", now + i * step, flow, size) for i in range(packets)]
        if r.random() < 0.7:
            begins = r.choice([now, now + (packets - 1) * step]) + r.randint(-3, 56)
            events += [("u", max(0, begins) + i * step, r.randint(1, count), r.choice([1500, 1200, 200])) for i in range(r.randint(1, 3))]
    events.sort(key=lambda e: e[1])
    end = events[-1][1]
    for i in sorted(r.sample(range(len(events)), 2), reverse=True):
        # Read at a moment when nothing waits, or in the midst of it, which changes nothing later.
        events.insert(i, ("look", events[i][1]))
    return [*lines, *events, ("r", end + 1_000)]


def made_ups(seeds):
    out = []
    for seed in seeds:
        try:
            out += played(f"made up {seed}", made_up(seed))
        except Unfit:
            continue
    return out


def constants():
    return (WINDOW, GAP, LEAST, features.MATCH_MS, FILLED_IN)


def file_text():
    out = ["# Written by scripts/real-apps/passing_cases.py --write, which says what each line is; not by hand.",
           " ".join(map(str, ("constants", *constants())))]
    for name, (lines, wanted) in NAMED.items():
        lines = played(name, lines)
        got = [line.split(" = ")[1] for line in lines if line.startswith("r ")]
        if got != wanted:
            raise SystemExit(f"{name}: " + "\n  ".join(["features.py answers", *got, "set down", *wanted]))
        out += lines
    out += made_ups(range(60))
    return "\n".join(out) + "\n"


def main():
    if sys.argv[1:] == ["--write"]:
        FILE.write_text(file_text())
    elif sys.argv[1:] == ["--check"]:
        if FILE.read_text() != file_text():
            raise SystemExit(f"{FILE} is not what features.py answers: passing_cases.py --write, and the engine's test reads it")
        print("ok: the cases of what passes through an app are what features.py answers")
    elif len(sys.argv) == 4 and sys.argv[1] == "--random":
        first, count = int(sys.argv[2]), int(sys.argv[3])
        print("\n".join(made_ups(range(first, first + count))))
    else:
        raise SystemExit(__doc__)


if __name__ == "__main__":
    main()
