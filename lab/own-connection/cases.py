#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The cases that BH7's rule must answer alike in both its forms: rule.py, the lab's, and core/net/src/engine/standing.rs, the
product's (core/net/testdata/standing-cases.txt, which `cargo test` reads).

    lab/own-connection/cases.py --write     writes the file from rule.py's answers
    lab/own-connection/cases.py --check     fails where the file is not what rule.py answers
    lab/own-connection/cases.py --random SEED COUNT    prints made-up cases, with rule.py's answers, for a longer comparison

A line each, times in whole seconds since the phone started:

    case NAME KEPT FULL                          a new list: the seconds a stretch lasts at least, and the signs a list holds
    o LINE AT                                    the connection LINE opened
    s LINE AT UP DOWN FIRST LAST ACKED NOTED     a second of it: its bytes, who spoke first and last (a, s, or - for none), whether
                                                 packets of the app's went out beyond its bytes, whether its notification could show
    c LINE AT                                    its first side closed
    u FROM UNTIL                                 the app was in use, or its state not known
    n FROM UNTIL                                 its notification could show
    r AT = ANSWER                                what is stated at AT: - for nothing, or begun, until, seconds, connections, signs of
                                                 life, rhythm (-), whose beat (a, s, -), begun by the server, sent, received, noted,
                                                 answered
"""
import importlib.util
import pathlib
import random
import sys

HERE = pathlib.Path(__file__).resolve().parent
FILE = HERE.parents[1] / "core/net/testdata/standing-cases.txt"
spec = importlib.util.spec_from_file_location("rule", HERE / "rule.py")
rule = importlib.util.module_from_spec(spec)
sys.modules["rule"] = rule
spec.loader.exec_module(rule)

SIDE = {"a": rule.APP, "s": rule.SERVER, "-": None}
WORD = {v: k for k, v in SIDE.items()}
T = 100_000  # The phone has been on for a day as each case begins.


def answer(said):
    if said is None:
        return "-"
    return " ".join(str(int(x) if isinstance(x, bool) else x) for x in (
        said.begun, said.until, said.seconds, said.lines, said.signs, said.rhythm or "-", WORD[said.by], said.server, said.sent, said.received,
        said.noted, said.answered))


def played(name, events, kept=rule.KEPT, full=rule.FULL):
    """A case's lines, with rule.py's answer at each reading. `events` are (time, kind, ...), put in the order of time."""
    place, out = rule.Place(kept, full), [f"case {name} {kept} {full}"]
    order = {"u": 0, "n": 0, "o": 1, "s": 2, "c": 3, "r": 4}
    for at, kind, *more in sorted(events, key=lambda e: (e[0], order[e[1]])):
        at += T
        if kind == "o":
            place.opened(more[0], at)
            out.append(f"o {more[0]} {at}")
        elif kind == "s":
            line, up, down, first, last, acked, noted = more
            place.second(line, at, up, down, SIDE[first], SIDE[last], bool(acked), bool(noted))
            out.append(f"s {line} {at} {up} {down} {first} {last} {int(acked)} {int(noted)}")
        elif kind == "c":
            place.closed(more[0], at)
            out.append(f"c {more[0]} {at}")
        elif kind in "un":
            (place.used if kind == "u" else place.noted)(at, more[0] + T)
            out.append(f"{kind} {at} {more[0] + T}")
        else:
            out.append(f"r {at} = {answer(place.read(at))}")
    return out


# --- What the cases are made of ---------------------------------------------------------------------------------------

def beats(line, times, up=28, down=24, first="a", noted=0):
    """Exchanges within one second each: the app's, answered; or the server's, answered by the app."""
    return [(t, "s", line, up, down, first, "s" if first == "a" else "a", 1, noted) for t in times]


def alone(line, times, down=24, acked=1):
    """What the server alone says, acknowledged by the app's network stack or not."""
    return [(t, "s", line, 0, down, "s", "s", acked, 0) for t in times]


def reads(until, every=300, begun=300):
    return [(t, "r") for t in range(begun, until + 1, every)]


def opening(line, at=0, up=1500, down=2500):
    return [(at, "o", line), (at, "s", line, up, down, "a", "s", 1, 0)]


def made_up(seed):
    """A random history of one place: a few connections that beat, ask at random, are spoken to, drop and come back, an app that comes
    to the screen, a full list now and then."""
    r = random.Random(seed)
    end, events, line = r.choice((1500, 3600, 7200)), [], 0
    for _ in range(r.choice((1, 1, 1, 2, 3))):
        t = r.randrange(0, 200)
        every, jitter = r.choice((6, 15, 30, 45, 60, 120, 240, 600)), r.choice((0, 0, 0, 1, 5, 20))
        kind = r.choice(("beat", "beat", "beat", "random", "server", "mixed", "slows"))
        drop = r.choice((0, 0, 0, 300, 420, 900))
        size = r.choice((28, 28, 28, 200, 1500, 5000))
        while t < end:
            line += 1
            events += opening(line, t)
            stop = min(end, t + drop) if drop else end
            at, gap = t, every
            while True:
                if kind == "random":
                    at += max(1, round(r.expovariate(1 / every)))
                else:
                    at += max(1, gap + r.randint(-jitter, jitter))
                if at >= stop:
                    break
                if kind == "server":
                    events += alone(line, [at], acked=r.random() < 0.95) if r.random() < 0.8 else beats(line, [at], size, 60)
                elif r.random() < 0.95:
                    events += beats(line, [at], size, r.choice((24, 24, 300)))
                else:  # An answer that comes late, with or without the next request behind it.
                    late = at + r.randrange(6, 20)
                    events += [(at, "s", line, size, 0, "a", "a", 1, 0), (late, "s", line, 40 * r.randrange(2), 90, "s", r.choice("sa"), 1, 0)]
                if kind == "mixed" and r.random() < 0.3:
                    events += beats(line, [at + r.randrange(0, max(1, gap))], 44, 68, "s")
                if r.random() < 0.05:
                    events.append((at + 1, "s", line, 0, 0, "-", "-", 1, 0))
                if kind == "slows" and r.random() < 0.05:
                    gap = min(1200, gap * 2)
            if drop and r.random() < 0.9:
                events.append((stop, "s", line, 24, 24, "a", "s", 1, 0))
                events.append((stop, "c", line))
            t = stop + r.choice((1, 2, 60, 700)) if drop else end
    for _ in range(r.choice((0, 0, 1, 2))):
        a = r.randrange(0, end)
        events.append((a, "u", a + r.choice((30, 32, 200))))
    for _ in range(r.choice((0, 0, 1))):
        a = r.randrange(0, end)
        events.append((a, "n", a + r.choice((10, 300))))
    seen, once = set(), []
    for e in events:  # A second of a connection is told once.
        if e[1] == "s":
            if (e[0], e[2]) in seen:
                continue
            seen.add((e[0], e[2]))
        once.append(e)
    return once + reads(end + 1200, r.choice((60, 300))), r.choice((rule.KEPT, rule.KEPT, 300)), r.choice((rule.FULL, rule.FULL, 64, 24))


# --- The named cases: what must be stated, by hand, not from the rule -------------------------------------------------

def after(minute, /, **fields):
    """At `minute` minutes and 6 s after the case's begin, so that an exchange of the minute's own second is over: a statement
    with these fields, its times in seconds after the begin."""
    return minute * 60 + 6, fields


def none(minute):
    return minute * 60 + 6, None


def every(gap, end, begun=None):
    return range(gap if begun is None else begun, end, gap)


def split(times, by):
    """The messages of the other side at `by`, those less than GAP from a beat left out."""
    return [t for t in by if all(abs(t - b) >= rule.GAP for b in times)]


def exchange(line, at, lasts, up=28, down=24):
    """One exchange that lasts so many seconds, its bytes at its two ends and no more than 4 s apart."""
    marks = sorted({*range(at, at + lasts, 4), at + lasts})
    return [(t, "s", line, up if t == at else 0, down if t == at + lasts else 1, "a" if t == at else "s", "a" if t == at < at + lasts else "s", 1, 0) for t in marks]


HOUR = 3_600
STEADY = [*opening(1), *beats(1, every(30, HOUR))]
DROPS = [e for n in range(8) for e in [*opening(n + 1, 422 * n), *beats(n + 1, every(30, 422 * n + 420, 422 * n + 30)),
                                       (422 * n + 420, "s", n + 1, 24, 24, "a", "s", 1, 0), (422 * n + 420, "c", n + 1)]]
MESSAGES = split(every(60, HOUR), [97, 205, 391, 512, 655, 700, 988, 1090, 1333, 1487, 1512, 1702, 2041, 2229, 2380, 2611, 2950, 3170])
POOL = [0, 41, 95, 101, 250, 263, 391, 402, 455, 660, 700, 812, 1003, 1031, 1040, 1290]
CASES = [
    # name, why, events, what must be stated at which minute, and the list's bounds where they are not the rule's
    ("steady", "a beat each 30 s, on one connection", STEADY,
     [none(9), after(11, begun=0, until=660, seconds=660, lines=1, rhythm=30, by="app", server=0, sent=1500 + 22 * 28, received=2500 + 22 * 24, noted=False),
      after(59, until=3540, seconds=3540, signs=118)]),
    ("drops", "the server drops it each seven minutes: one stretch, the time it was open alone", DROPS,
     [after(20, lines=3, rhythm=30, seconds=390 + 390 + 330), after(48, lines=7)]),
    ("messages", "the server's messages split no gap of the app's own beat", [*opening(1), *beats(1, every(60, HOUR), 45, 39), *beats(1, MESSAGES, 44, 68, "s")],
     [after(55, rhythm=60, by="app", server=17)]),
    ("hidden", "a message together with the second beat hides it, and the stretch begins at the opening all the same",
     [*opening(1), *beats(1, [t for t in every(80, HOUR) if t != 160]), *beats(1, [158], 89, 107, "s")], [none(13), after(16, begun=0, seconds=960, rhythm=80), after(40, begun=0)]),
    ("fast", "a beat each 5 s, the fastest there is", [*opening(1), *beats(1, every(5, HOUR))], [after(11, rhythm=5), after(50, seconds=3000)]),
    ("faster", "each 4 s is one exchange without an end, and is not told", [*opening(1), *beats(1, every(4, HOUR))], [none(11), none(50)]),
    ("just-ten", "a stretch of ten minutes", [*opening(1), *beats(1, every(60, 601))], [none(9), after(20, seconds=600, until=600)]),
    ("under-ten", "and of a second less", [*opening(1), *beats(1, [*every(60, 541), 599])], [none(20)]),
    ("three-times", "a gap that came three times is no rhythm, four times is one", [*opening(1), *beats(1, every(240, HOUR))],
     [none(18), after(21, rhythm=240, signs=5)]),
    ("fills", "a gap that came eight times fills 480 of the 680 s between the beats", [*opening(1), *beats(1, [20, 80, 140, 200, 260, 360, 420, 480, 540, 600, 700])],
     [none(9), after(12, rhythm=60, seconds=700)]),
    ("fills-less", "and of 691 s, less than seven tenths", [*opening(1), *beats(1, [20, 80, 140, 200, 260, 360, 420, 480, 540, 600, 711])], [none(12)]),
    ("few", "one that came five times fills 500 of 550 s", [*opening(1), *beats(1, [60, 160, 260, 360, 460, 560, 610])], [after(11, rhythm=100, seconds=610)]),
    ("few-less", "and of 560 s, less than nine tenths", [*opening(1), *beats(1, [60, 160, 260, 360, 460, 560, 620])], [none(11)]),
    ("own-choice", "a beat that came seven times since requests at random, the connection open all the while: chosen by the rule, so not told yet; eight times",
     [*opening(1), *beats(1, [31, 160, 208, 498, 540, 700, 735, *range(900, 1701, 100)], 216, 520)], [none(28), after(29, rhythm=100, begun=900, seconds=800, lines=1)]),
    ("many-small", "a gap that fills the time by a few long ones among many short is no rhythm: at least half of the gaps",
     [*opening(1), *beats(1, [100 * n + d for n in range(1, 30) for d in (0, 5, 10, 15)])], [none(20), none(45)]),
    ("nearly", "gaps a tenth apart are one rhythm: 100, 110, 90", [*opening(1), *beats(1, [30, 130, 240, 330, 430, 540, 630, 730])], [after(20, rhythm=100, until=730)]),
    ("apart", "gaps more than a tenth apart are none: 100, 112, 88 in turn", [*opening(1), *beats(1, [30 + 300 * n + d for n in range(8) for d in (0, 100, 212)])],
     [none(20), none(40)]),
    ("small", "half of them at most 2 kB both ways together", [*opening(1), *beats(1, every(30, HOUR), 1000, 1048)], [after(20, rhythm=30)]),
    ("large", "and a byte more", [*opening(1), *beats(1, every(30, HOUR), 1000, 1049)], [none(20)]),
    ("quiet", "each lasts 3 s of 32", [*opening(1), *[e for t in every(32, HOUR) for e in exchange(1, t, 3)]], [after(20, rhythm=32)]),
    ("busy", "each lasts 4 s of 32, so that it is not quiet for nine tenths", [*opening(1), *[e for t in every(32, HOUR) for e in exchange(1, t, 4)]], [none(20), none(50)]),
    ("early", "what comes in a connection's first ten seconds is no sign of life", [e for n in range(60) for e in [*opening(n + 1, 40 * n), *beats(n + 1, [40 * n + 5, 40 * n + 9, 40 * n + 15]),
                                                                                    (40 * n + 38, "c", n + 1)]], [none(30)]),
    ("silence", "two and a half gaps of silence are one stretch", [*opening(1), *beats(1, [*every(30, 901), *every(30, 1900, 975)])], [after(30, begun=0, until=1785, seconds=1785)]),
    ("longer", "a second more, and what is told is the new one, once it lasts ten minutes; the old one until then",
     [*opening(1), *beats(1, [*every(30, 901), *every(30, 1900, 976)])], [after(20, begun=0, until=900), after(25, begun=0, until=900), after(28, begun=976, until=1666, seconds=690)]),
    ("slower", "a beat three times as slow: its first gap is of the new stretch, since the connection was open in it",
     [*opening(1), *beats(1, [*every(30, 901), *every(90, 3601, 990)])], [after(16, begun=0, until=900), after(20, begun=0, until=900), after(27, begun=900, until=1620, seconds=720, rhythm=90, sent=8 * 28)]),
    ("visit", "the app comes to the screen for three minutes: two stretches, the newest told once it lasts", [*STEADY, (1200, "u", 1410)],
     [after(19, begun=0), after(24, begun=0, until=1170), after(29, begun=0, until=1170), after(35, begun=1410, seconds=690)]),
    ("moment", "it comes for a moment between two beats, its grace over before the next: two stretches all the same",
     [*opening(1), *beats(1, every(240, 2 * HOUR)), (1930, "u", 1961)], [after(32, begun=0, until=1920), after(40, begun=0, until=1920), after(60, begun=1961)]),
    ("two-rhythms", "forty minutes at 30 s, a visit, then 60 s: the newest stretch's own rhythm", [*opening(1), *beats(1, [*every(30, 2401), *every(60, 3600, 2520)]), (2405, "u", 2500)],
     [after(39, rhythm=30), after(48, rhythm=30, until=2400), after(56, rhythm=60, begun=2500, seconds=860)]),
    ("changes", "the same with no visit: the part with the newest rhythm", [*opening(1), *beats(1, [*every(30, 2401), *every(60, 3600, 2460)])],
     [after(39, rhythm=30, seconds=2340), after(55, rhythm=60, begun=2400, seconds=900)]),
    ("turns", "ten minutes at 30 s, then an hour at 70: the new rhythm fills most of the time from the opening on, and is told of its own part alone",
     [*opening(1), *beats(1, [*every(30, 601), *every(70, 2 * HOUR, 670)])], [after(80, rhythm=70, begun=600)]),
    ("turns-and-pauses", "ten minutes at 30 s, then at 70 with a pause of 160 s, which the new rhythm goes on over and the old one would not",
     [*opening(1), *beats(1, [*every(30, 601), *every(70, 2_631, 670), *every(70, HOUR, 2_790)])], [after(59, rhythm=70, begun=600, seconds=2_890)]),
    ("slows", "60, 120, 240, 480 s: the newest rhythm, told once it came seven times", [*opening(1), *beats(1, [*every(60, 1201), *every(120, 2401, 1320), *every(240, 4801, 2640), *every(480, 9601, 5280)])],
     [after(19, rhythm=60), after(38, rhythm=120, begun=1200), after(75, rhythm=240, begun=2400), after(150, rhythm=480, begun=4800)]),
    ("server-alone", "the server alone speaks each 45 s, and the app's stack acknowledges it", [*opening(1), *alone(1, every(45, HOUR))],
     [after(11, rhythm=45, by="server", answered=False, server=0, sent=1500), after(50, rhythm=45)]),
    ("cut-off", "acknowledged for 21 minutes and no more: told up to there", [*opening(1), *alone(1, every(45, 1261)), *alone(1, every(45, HOUR, 1305), acked=0)],
     [after(20), after(50, until=1260)]),
    ("unacknowledged", "and never acknowledged", [*opening(1), *alone(1, every(45, HOUR), acked=0)], [none(50)]),
    ("server-and-requests", "the server's beat with eight requests of the app's between: the app did send",
     [*opening(1), *alone(1, every(45, HOUR)), *beats(1, split(every(45, HOUR), [160, 420, 900, 1210, 1630, 2101, 2590, 3001]), 400, 900)],
     [after(50, rhythm=45, by="server", answered=True)]),
    ("server-pings", "a server that pings an idle connection, which the app's library answers", [*opening(1), *beats(1, every(45, HOUR), 39, 39, "s")],
     [after(20, rhythm=45, by="server", answered=True)]),
    ("uneven", "the server speaks at uneven times and the app answers", [*opening(1), *beats(1, [35, 160, 208, 518, 540, 635, 895, 965], 44, 68, "s")],
     [after(20, rhythm=None, server=8, seconds=965)]),
    ("begun-once", "the app at uneven times, and the server began one", [*opening(1), *beats(1, POOL[1:]), *beats(1, [340], 44, 68, "s")], [none(30)]),
    ("begun-twice", "and two", [*opening(1), *beats(1, POOL[1:]), *beats(1, [340, 760], 44, 68, "s")], [after(30, rhythm=None, server=2)]),
    ("uneven-silence", "more than ten minutes of silence end a stretch with no rhythm", [*opening(1), *beats(1, [35, 160, 208, 518, 635, 1236, 1300, 1400], 44, 68, "s")],
     [after(20, until=635, seconds=635), after(35, until=635)]),
    ("requests", "requests at uneven times", [*opening(1), *beats(1, POOL[1:], 216, 520)], [none(10), none(15), none(20), none(30)]),
    ("late-answers", "the same, and the server late with four answers, twice with the next request behind it",
     [*opening(1), *beats(1, [t for t in POOL[1:] if t not in (95, 263, 660, 1040)], 216, 520),
      *[e for t in (95, 263, 660, 1040) for e in [(t, "s", 1, 216, 0, "a", "a", 1, 0), (t + 14, "s", 1, 216 * (t in (263, 1040)), 520, "s", "a" if t in (263, 1040) else "s", 1, 0)]]],
     [none(15), none(20), none(30)]),
    ("syncs", "a minute of small exchanges each ten minutes, on a new connection each time",
     [e for n in range(12) for e in [*opening(n + 1, 600 * n), *beats(n + 1, every(12, 600 * n + 61, 600 * n + 12)), (600 * n + 66, "c", n + 1)]], [none(m) for m in (15, 30, 60, 90, 120)]),
    ("closing", "the exchange that ends the connection is no sign of life", [*opening(1), *beats(1, every(60, 601)), (604, "s", 1, 24, 0, "a", "a", 1, 0), (604, "c", 1)], [none(20)]),
    ("closed-later", "one five seconds before the end is", [*opening(1), *beats(1, every(60, 601)), (605, "c", 1)], [after(20, seconds=600)]),
    ("packets", "packets without a byte lengthen no exchange and begin none", [*opening(1), *beats(1, every(30, HOUR)), *[(t + d, "s", 1, 0, 0, "-", "-", 1, 0) for t in every(30, HOUR) for d in (3, 6, 9, 12)]],
     [after(20, rhythm=30, signs=40, until=1200)]),
    ("next-second", "the acknowledgement falls in the second after the data", [*opening(1), *alone(1, every(45, HOUR), acked=0), *[(t + 1, "s", 1, 0, 0, "-", "-", 1, 0) for t in every(45, HOUR)]],
     [after(20, rhythm=45, by="server")]),
    ("both", "two connections at once: the time counts once", [*opening(1), *opening(2, 7), *beats(1, every(30, HOUR)), *beats(2, every(30, HOUR, 47))], [after(20, seconds=1200, lines=2, rhythm=30)]),
    ("beside-a-download", "a large transfer to the same place beside it: the beat is told, the bytes are all of them",
     [*opening(1), *beats(1, every(30, HOUR)), *opening(2, 3), *[(t, "s", 2, 0, 50_000, "s", "s", 1, 0) for t in range(4, 1000)]], [after(20, rhythm=30, received=5000 + 40 * 24 + 996 * 50_000)]),
    ("downloads-after", "the beat stops and large transfers to the same place go on: what was told stays, and a beat after them is a stretch of its own",
     [*opening(1), *beats(1, every(30, 901)), *[e for n in range(2) for e in [*opening(n + 2, 3), *[(t, "s", n + 2, 400, 50_000, "a", "s", 1, 0) for t in range(910 + n % 5, 2400, 6)]]], *opening(30, 2420), *beats(30, every(30, HOUR, 2450))],
     [after(14, begun=0, rhythm=30), after(39, begun=0, until=900, seconds=900, rhythm=30), after(55, begun=2420, rhythm=30, seconds=870)]),
    ("bridge", "another connection to the place speaks last in a pause of the beat, and then no more: the pause is the time since it spoke",
     [*opening(1), *beats(1, [*every(100, 901), *every(100, 2_400, 1_200)]), *opening(2, 904), *beats(2, [915, 920, 1_040])], [after(40, begun=0, rhythm=100, lines=2, until=2_300)]),
    ("bridge-opens", "the same, where the beat goes on as the first word on a connection opened before",
     [*opening(1), *beats(1, every(100, 901)), (950, "c", 1), *opening(3, 904), *beats(3, [915, 920, 1_040]), (1_185, "o", 2), *beats(2, every(100, 2_400, 1_200))],
     [after(20, until=1_040), after(40, begun=0, rhythm=100, lines=3, until=2_300)]),
    ("used-bytes", "what is sent while the app is in use is not of the stretch", [*opening(1), *beats(1, every(30, HOUR)), (300, "s", 1, 90_000, 5, "a", "s", 1, 0), (290, "u", 340)],
     [after(20, begun=340, sent=29 * 28)]),
    ("notified", "its notification could show at a sign of life", [*opening(1), *beats(1, [t for t in every(30, HOUR) if t != 300]), *beats(1, [300], noted=1)], [after(11, noted=True), after(50, noted=True)]),
    ("notified-between", "or for ten seconds between two", [*opening(1), *beats(1, every(30, HOUR)), (605, "n", 615)], [none(9), after(12, noted=True)]),
    ("notified-aside", "or for ten seconds before a message that the server alone sent between them", [*opening(1), *beats(1, every(60, HOUR)), *alone(1, every(60, HOUR, 30)), (605, "n", 615)],
     [none(9), after(12, rhythm=60, by="app", noted=True), after(50, noted=True)]),
    ("notified-elsewhere", "or before one on another connection to the place", [*opening(1), *beats(1, [35, 160, 208, 518, 540, 635, 895, 965], 44, 68, "s"), *opening(2, 640), *beats(2, [700, 800]), (690, "n", 695)],
     [after(15, rhythm=None, lines=1, until=895, noted=True)]),
    ("notified-after", "nor in one that was over before it, though the app came to the screen with it", [*opening(1), *beats(1, every(240, HOUR)), (1210, "n", 1500), (1210, "u", 1500)],
     [after(24, until=1200, noted=False)]),
    ("notified-before", "but not in the stretch before", [*opening(1), *beats(1, every(30, HOUR)), (605, "n", 615), (1000, "u", 1100)], [after(16, noted=True), after(35, noted=False)]),
    ("notified-first", "in the very second in which the stretch begins", [*opening(1), *beats(1, every(60, HOUR, 760)), *beats(1, [700], noted=1)], [after(30, begun=700, noted=True)]),
    ("notified-later", "nor after its end, though another connection to the place spoke since", [*opening(1), *beats(1, every(60, 901)), (906, "c", 1), *opening(2, 940), *beats(2, [1_000, 1_100]), (960, "n", 970)],
     [after(20, until=900, noted=False)]),
    ("together", "two that speak in the same seconds: the bytes are both's to the last", [*opening(1), *opening(2, 7), *beats(1, every(30, HOUR)), *beats(2, every(30, HOUR))],
     [after(20, lines=2, sent=2 * (1500 + 40 * 28), received=2 * (2500 + 40 * 24))]),
    ("full", "a full list keeps the whole time and all of the bytes", [*opening(1), *beats(1, every(30, 4 * HOUR))],
     [after(m, begun=0, seconds=60 * m, signs=2 * m, sent=1500 + 56 * m, received=2500 + 48 * m) for m in (31, 32, 33, 100, 239)], rule.KEPT, 64),
    ("full-fast", "one so small that its half is under ten minutes too", [*opening(1), *beats(1, every(6, HOUR))], [after(m, begun=0, seconds=60 * m) for m in (11, 20, 59)], rule.KEPT, 64),
    ("full-drops", "and one of many connections", DROPS, [after(33, lines=5, rhythm=30), after(48, lines=7)], rule.KEPT, 32),
    ("full-changes", "a rhythm that changed after a fold is told alone", [*opening(1), *beats(1, [*every(30, 2401), *every(60, 2 * HOUR, 2460)])], [after(39, rhythm=30, begun=0), after(110, rhythm=60, begun=2400)], rule.KEPT, 64),
    ("full-uneven", "one connection's with no rhythm", [*opening(1), *beats(1, [round(37 * n + 11 * (n % 3) + 23 * (n % 5 == 0)) + 11 for n in range(1, 90)], 44, 68, "s")],
     [after(50, begun=0, signs=79)], rule.KEPT, 64),
    ("quiet-edge", "each lasts 3 s of 31: with its twenty-eighth, a tenth of the time to the second", [*opening(1), *[e for t in every(31, HOUR) for e in exchange(1, t, 3)]],
     [none(14), after(15, rhythm=31, signs=28)]),
    ("half-large", "small and large in turn: as many of the one as of the other", [*opening(1), *beats(1, every(60, HOUR, 30)), *beats(1, every(60, HOUR), 2_000, 3_000)], [none(20)]),
    ("half-short", "long gaps that are half of all are a rhythm", [*opening(1), *beats(1, [100 * n + d for n in range(1, 30) for d in (0, 10)])], [after(15, rhythm=90)]),
    ("uneven-long", "ten minutes of silence are one stretch of a connection with no rhythm", [*opening(1), *beats(1, [35, 160, 208, 518, 635, 1235], 44, 68, "s")], [after(25, until=1235, seconds=1235)]),
    ("silence-edge", "a beat each 240 s, and a silence of 601 s", [*opening(1), *beats(1, [*every(240, 1921), 2521, 2761])], [after(46, until=1920), after(48, until=1920)]),
    ("opening-edge", "a first beat ten seconds after the opening counts", [*opening(1), *beats(1, [10, 160, 310, 460, 610])], [after(11, rhythm=150, signs=5)]),
    ("opening-early", "and nine seconds after it does not", [*opening(1), *beats(1, [9, 159, 309, 459, 609])], [none(11)]),
    ("grace-edge", "a beat in the very second in which the app's grace is over counts, with its bytes", [*opening(1), *beats(1, every(40, HOUR)), (100, "u", 160)],
     [after(20, begun=160, signs=27, sent=27 * 28)]),
    ("server-first", "a server that speaks first, before the app ever asked", [(0, "o", 1), *beats(1, [35, 160, 208, 518, 540, 635, 895, 965], 44, 68, "s")], [after(20, rhythm=None, server=8)]),
    ("late-packets", "packets five seconds after the server's message do not acknowledge it", [*opening(1), *alone(1, every(45, HOUR), acked=0), *[(t + 5, "s", 1, 0, 0, "-", "-", 1, 0) for t in every(45, HOUR)]],
     [none(20)]),
    ("two-seconds", "a message in two parts, the first alone acknowledged, or shown beside the notification",
     [*opening(1), *[e for t in every(45, HOUR) for e in [(t, "s", 1, 0, 24, "s", "s", 1, int(t == 900)), (t + 2, "s", 1, 0, 24, "s", "s", 0, 0), (t + 3, "s", 1, 0, 0, "-", "-", 0, 0)]]],
     [after(14, by="server", noted=False), after(20, by="server", noted=True)]),
    ("half-closed", "what a server goes on sending once the app closed its side is no sign of life", [*opening(1), *beats(1, every(60, 601)), (608, "c", 1), *beats(1, every(60, HOUR, 660))], [after(40, until=600)]),
    ("anew", "a connection that opens long after the last counts from its opening",
     [*opening(1), *beats(1, every(30, 901)), (906, "c", 1), *opening(2, 1000), *beats(2, every(30, HOUR, 1030))], [after(20, until=900), after(29, begun=1000, seconds=720, lines=1, sent=1500 + 24 * 28)]),
    ("three-before", "three gaps of requests as the app is left, then its beat: the stretch begins at the opening", [*opening(1), *beats(1, [12, 32, 77, *range(122, HOUR, 60)])], [after(40, begun=0, rhythm=60)]),
    ("four-before", "and four, which could have a rhythm of their own: at its first beat", [*opening(1), *beats(1, [12, 32, 77, 94, *range(139, HOUR, 60)])], [after(40, begun=139, rhythm=60)]),
    ("full-answered", "the app sent in the part that was folded away, and not since", [*opening(1), *alone(1, every(45, 2 * HOUR)), *beats(1, [100, 330], 400, 900)],
     [after(110, by="server", answered=True, begun=0)], rule.KEPT, 64),
    ("five", "a bound of five minutes", [*opening(1), *beats(1, every(60, HOUR))], [none(4), after(5, seconds=300)], 300, rule.FULL),
]


def holds(said, wanted):
    if said is None or wanted is None:
        return said is wanted
    # `after` alone asks for a statement, whatever it says.
    return all((getattr(said, k) - T if k in ("begun", "until") else getattr(said, k)) == v for k, v in wanted.items())


def file_text():
    """The file's text, once each named case says by hand what the rule answers."""
    out, wrong = ["# Written by lab/own-connection/cases.py --write, which says what each line is; not by hand."], []
    for name, why, events, wanted, *bounds in CASES:
        place = None
        for minute, fields in wanted:
            place = rule.Place(*(bounds or (rule.KEPT, rule.FULL)))
            said = replay(place, events, minute)
            if not holds(said, fields):
                wrong.append(f"{name} ({why}), at minute {minute // 60}: wanted {fields}, not {said and said._replace(begun=said.begun - T, until=said.until - T)}")
        out += played(name, [*events, *((m, "r") for m, _ in wanted)], *(bounds or ()))
    for seed in range(1, 41):
        events, kept, full = made_up(seed)
        out += played(f"random-{seed}", events, kept, full)
    return "\n".join(out) + "\n", wrong


def replay(place, events, until):
    """The statement at `until`, the events up to then told in the order of time and nothing read before."""
    order = {"u": 0, "n": 0, "o": 1, "s": 2, "c": 3}
    for at, kind, *more in sorted((e for e in events if e[0] <= until), key=lambda e: (e[0], order[e[1]])):
        if kind == "s":
            line, up, down, first, last, acked, noted = more
            place.second(line, at + T, up, down, SIDE[first], SIDE[last], bool(acked), bool(noted))
        elif kind in "un":
            (place.used if kind == "u" else place.noted)(at + T, more[0] + T)
        else:
            (place.opened if kind == "o" else place.closed)(more[0], at + T)
    return place.read(until + T)


def main():
    if sys.argv[1:2] == ["--random"]:
        for seed in range(int(sys.argv[2]), int(sys.argv[2]) + int(sys.argv[3])):
            events, kept, full = made_up(seed)
            print("\n".join(played(f"random-{seed}", events, kept, full)))
        return 0
    if sys.argv[1:] not in (["--write"], ["--check"]):
        print(__doc__, file=sys.stderr)
        return 2
    text, wrong = file_text()
    for line in wrong:
        print(line, file=sys.stderr)
    if wrong:
        return 1
    if sys.argv[1] == "--write":
        FILE.write_text(text, encoding="ascii")
    elif not FILE.is_file() or FILE.read_text(encoding="ascii") != text:
        print(f"{FILE.relative_to(HERE.parents[1])} is not what the rule answers: lab/own-connection/cases.py --write", file=sys.stderr)
        return 1
    print(f"== the rule's {len(CASES)} named cases and 40 made-up ones hold, and the product's fixture is theirs")
    return 0


if __name__ == "__main__":
    sys.exit(main())
