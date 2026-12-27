#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The cases that the product's rule of apps that keep sending must answer alike in both its forms: kept.py's `E`, the lab's, and
core/net/src/engine/sending.rs, the engine's (core/net/testdata/sending-cases.txt, which `cargo test` reads).

    lab/shapes/sending_cases.py --write     writes the file from kept.py's answers
    lab/shapes/sending_cases.py --check     fails where the file is not what kept.py answers, or a named case is not what was set
                                            down for it by hand
    lab/shapes/sending_cases.py --random SEED COUNT    prints made-up cases, with kept.py's answers, for a longer comparison

A line each, times in whole seconds of the wall clock:

    constants ...                                the rule's numbers, which each form holds to its own
    case NAME                                    a new app
    o AT                                         the screen came on
    s AT COUNT PACKETS SMALL BYTES STATE         COUNT seconds one after another from AT, each with so many packets sent, so many of
                                                 them small, and bytes; the app in the background (b), with its notification (n), or
                                                 in use or not known (-)
    r UNTIL = TEN, HOUR, SCREEN / TEN, HOUR, SCREEN    once every second before UNTIL was counted: the longest statement that reaches
                                                 the last ten minutes, the hour, and the time since the screen came on; then the same of
                                                 those in some of which the app was not used. Each: - for none, or its seconds, packets,
                                                 bytes, seconds in the background and with its notification, and how many reach there
"""
import pathlib
import random
import sys

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import kept  # noqa: E402
from counters import Second  # noqa: E402

FILE = HERE.parents[1] / "core/net/testdata/sending-cases.txt"
T = 1_800_000_000  # Each case begins at the beginning of a minute.
MINUTE = 60
# What the engine keeps at the most of statements each longer than all after it; a case with more would be answered with a shorter one.
FRONT = 4


def constants(rule=kept.E):
    return (rule.window_s, rule.min_per_s, rule.LEAST, rule.in_ten_s, rule.small_max, rule.small_share_pm, rule.least_mean, rule.most_kbit, rule.full)


def longest(statements, first):
    """The longest of the statements that reach the second `first`, the latest of two alike, and how many do."""
    reach = [s for s in statements if s.last >= first]
    if not reach:
        return "-"
    s = max(reach, key=lambda s: (s.seconds, s.last))
    return f"{s.seconds} {s.packets} {s.bytes} {s.background} {s.notification} {len(reach)}"


def front(statements):
    """How many of the statements are each longer than all after them."""
    return sum(1 for i, s in enumerate(statements) if all(s.seconds > x.seconds for x in statements[i + 1:]))


def answer(seconds, states, until, on):
    before = {s: c for s, c in seconds.items() if s < until}
    statements = kept.told(before, states, until) if before else []
    if front(statements) > FRONT:
        raise ValueError("more statements than the engine keeps")
    minute = until // MINUTE
    out = []
    for those in (statements, [s for s in statements if s.background or s.notification]):
        firsts = ((minute - 9) * MINUTE, (minute - 59) * MINUTE, on)
        out.append(", ".join("-" if first is None else longest(those, first) for first in firsts))
    return " / ".join(out)


def played(name, events):
    """A case's lines, with kept.py's answer at each reading. `events` are lines without their answers, times from `T`."""
    seconds, states, on, out = {}, {}, None, [f"case {name}"]
    for kind, at, *more in events:
        at += T
        if kind == "o":
            on = at
            out.append(f"o {at}")
        elif kind == "s":
            count, packets, small, size, state = more
            for s in range(at, at + count):
                assert s not in seconds
                seconds[s], states[s] = Second(packets, 0, small, size), state
            out.append(f"s {at} {count} {packets} {small} {size} {state}")
        else:
            out.append(f"r {at} = {answer(seconds, states, at, on)}")
    return out


# Fifty packets a second of 60 bytes, as a voice sends them.
VOICE = (50, 50, 3_000)


def voice(at, count, state="b"):
    return ("s", at, count, *VOICE, state)


def one(seconds, packets, size, background=None, notification=0, times=1):
    return f"{seconds} {packets} {size} {seconds if background is None else background} {notification} {times}"


def both(said, on="-"):
    """The answer where every statement was of an app not used, and each window but the last says `said`."""
    return f"{said}, {said}, {on} / {said}, {said}, {on}"


NONE = both("-")
# Each named case, and what it says at each reading, set down by hand from the ADR's words.
NAMED = {
    # A window that began before the app did holds once 24 of its 30 seconds are filled.
    "half a minute": ([voice(0, 30), ("r", 23), ("r", 24), ("r", 30), ("r", 300)],
                      [NONE, both(one(24, 1_200, 72_000)), both(one(30, 1_500, 90_000)), both(one(30, 1_500, 90_000))]),
    "five a second": ([("s", 0, 40, 5, 5, 285, "b"), ("r", 29), ("r", 30), ("r", 60)],
                      [NONE, both(one(30, 150, 8_550)), both(one(40, 200, 11_400))]),
    "one packet fewer": ([("s", 0, 29, 5, 5, 285, "b"), ("s", 29, 1, 4, 4, 228, "b"), ("r", 30), ("r", 90)], [NONE, NONE]),
    "seconds with one packet fill nothing": ([("s", 0, 23, 10, 10, 600, "b"), ("s", 23, 7, 1, 1, 60, "b"), ("r", 90)], [NONE]),
    "seconds with two do": ([("s", 0, 23, 10, 10, 600, "b"), ("s", 23, 1, 2, 2, 120, "b"), ("s", 24, 6, 1, 1, 60, "b"), ("r", 90)],
                            [both(one(30, 238, 14_280))]),
    "three small of four": ([("s", 0, 30, 8, 6, 800, "b"), ("r", 90)], [both(one(30, 240, 24_000))]),
    "one small packet fewer": ([("s", 0, 10, 8, 6, 800, "b"), ("s", 10, 1, 8, 5, 800, "b"), ("s", 11, 19, 8, 6, 800, "b"), ("r", 90)], [NONE]),
    "57 bytes a packet": ([("s", 0, 30, 10, 10, 570, "b"), ("r", 90)], [both(one(30, 300, 17_100))]),
    "one byte fewer": ([("s", 0, 10, 10, 10, 570, "b"), ("s", 10, 1, 10, 10, 569, "b"), ("s", 11, 19, 10, 10, 570, "b"), ("r", 90)], [NONE]),
    "a download's acknowledgements": ([("s", 0, 600, 50, 50, 50 * 47, "b"), ("r", 600)], [NONE]),
    "a game": ([("s", 0, 600, 10, 10, 529, "-"), ("r", 600)], [NONE]),
    "the quietest half minute of a call": ([("s", 0, 60, 7, 7, 434, "b"), ("r", 60)], [both(one(60, 420, 26_040))]),
    "128 kbit a second": ([("s", 0, 60, 50, 50, 16_000, "b"), ("r", 90)], [both(one(60, 3_000, 960_000))]),
    # The windows that hold fewer seconds of it than 30 stay under the bound: its first 29 and its last.
    "more is told at its edges alone": ([("s", 0, 60, 50, 50, 16_001, "b"), ("r", 90)], [both(one(29, 1_450, 464_029, times=2))]),
    "as many packets as a mark counts": ([voice(0, 10), ("s", 10, 1, 4_095, 4_095, 245_700, "b"), voice(11, 19), ("r", 90)], [NONE]),
    "one packet under that": ([voice(0, 10), ("s", 10, 1, 4_094, 4_094, 245_640, "b"), voice(11, 19), ("r", 90)],
                              [both(one(30, 5_544, 332_640))]),
    # The last window that holds ends at 36, and the first after twelve quiet seconds begins there.
    "windows that touch are one": ([voice(0, 30), voice(42, 30), ("r", 120)], [both(one(72, 3_000, 180_000))]),
    "a second more between them makes two": ([voice(0, 30), voice(43, 30), ("r", 120)], [both(one(30, 1_500, 90_000, times=2))]),
    "states": ([voice(0, 20, "b"), voice(20, 25, "n"), voice(45, 15, "-"), ("r", 90)], [both(one(60, 3_000, 180_000, 20, 25))]),
    "quiet between two states is of none": ([voice(0, 20, "b"), voice(24, 20, "b"), voice(48, 12, "n"), ("r", 90)],
                                            [both(one(60, 2_600, 156_000, 44, 12))]),
    "one in use hides none in the background": (
        [voice(0, 100, "-"), voice(200, 30, "b"), voice(300, 40, "-"), voice(400, 25, "n"), ("r", 460)],
        [", ".join([one(100, 5_000, 300_000, 0, 0, 4)] * 2) + ", - / " + ", ".join([one(30, 1_500, 90_000, 30, 0, 2)] * 2) + ", -"]),
    "each window has its own longest": (
        [voice(0, 100), voice(1_200, 40), ("o", 1_230), voice(1_320, 35), ("r", 1_400), ("r", 1_800), ("r", 1_920), ("r", 3_540), ("r", 3_600), ("r", 3_660), ("r", 4_920)],
        [f"{a}, {b}, {c} / {a}, {b}, {c}" for a, b, c in (
            (one(40, 2_000, 120_000, times=2), one(100, 5_000, 300_000, times=3), one(40, 2_000, 120_000, times=2)),
            (one(35, 1_750, 105_000), one(100, 5_000, 300_000, times=3), one(40, 2_000, 120_000, times=2)),
            ("-", one(100, 5_000, 300_000, times=3), one(40, 2_000, 120_000, times=2)),
            ("-", one(100, 5_000, 300_000, times=3), one(40, 2_000, 120_000, times=2)),
            ("-", one(100, 5_000, 300_000, times=3), one(40, 2_000, 120_000, times=2)),
            ("-", one(40, 2_000, 120_000, times=2), one(40, 2_000, 120_000, times=2)),
            ("-", "-", one(40, 2_000, 120_000, times=2)))]),
    # A direct TCP connection's bytes are counted as the relay reads them: those before its first packet and after its last are not told.
    "bytes with no packet": (
        [("s", 0, 1, 0, 0, 500, "b"), ("s", 1, 1, 50, 50, 0, "b"), ("s", 2, 1, 0, 0, 3_000, "b"), voice(3, 30), ("s", 33, 1, 0, 0, 900, "b"), ("r", 90)],
        [both(one(32, 1_550, 93_000))]),
    "years later": ([voice(0, 30), voice(100_000_020, 30), ("r", 100_000_060)], [both(one(30, 1_500, 90_000))]),
}


def made_up(seed):
    """A case of stretches about the rule's edges."""
    draw = random.Random(seed)
    events, at = [], draw.randrange(120)
    if draw.random() < 0.3:
        events.append(("o", at))
    for _ in range(draw.randrange(3, 14)):
        packets = draw.choice((1, 2, 5, 6, 8, 10, 50, 50))
        small = packets if draw.random() < 0.7 else max(0, packets - draw.randrange(3))
        size = packets * draw.choice((40, 56, 57, 58, 60, 100, 319, 320, 321, 500))
        for _ in range(draw.choice((1, 1, 1, 4, 12))):
            count = draw.choice((1, 3, 10, 24, 30, 45, 120))
            events.append(("s", at, count, packets, small, size, draw.choice("bbn-")))
            at += count + draw.choice((0, 0, 1, 2, 6, 7, 12, 13))
        at += draw.choice((0, 5, 12, 13, 40, 300, 700))
        if draw.random() < 0.5:
            events.append(("r", at))
        if draw.random() < 0.15:
            events.append(("o", at))
    events.append(("r", at + draw.choice((0, 30, 500, 3_000))))
    return events


def made_ups(seeds):
    for seed in seeds:
        try:
            yield from played(f"made up {seed}", made_up(seed))
        except ValueError:
            continue


def file_text():
    out = ["# Written by lab/shapes/sending_cases.py --write, which says what each line is; not by hand.",
           "constants " + " ".join(map(str, constants()))]
    for name, (events, wanted) in NAMED.items():
        lines = played(name, events)
        got = [line.split(" = ")[1] for line in lines if line.startswith("r ")]
        if got != wanted:
            raise SystemExit(f"{name}: " + "\n  ".join(["kept.py answers", *got, "set down", *wanted]))
        out += lines
    out += made_ups(range(150))
    return "\n".join(out) + "\n"


def main():
    if sys.argv[1:] == ["--write"]:
        FILE.write_text(file_text())
    elif sys.argv[1:] == ["--check"]:
        if FILE.read_text() != file_text():
            raise SystemExit(f"{FILE} is not what kept.py answers: sending_cases.py --write, and the engine's test reads it")
        print("ok: the cases of apps that keep sending are what kept.py answers")
    elif len(sys.argv) == 4 and sys.argv[1] == "--random":
        first, count = int(sys.argv[2]), int(sys.argv[3])
        print("\n".join(made_ups(range(first, first + count))))
    else:
        raise SystemExit(__doc__)


if __name__ == "__main__":
    main()
