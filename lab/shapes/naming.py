#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""With the microphone open, which app does each way of naming point at? Fourteen ways on the same sessions, none chosen.

    python3 -I lab/shapes/naming.py ways                  each way and its numbers
    python3 -I lab/shapes/naming.py predict [FOLDER]      situations by ways, from the plans alone: those that `situations.py make` wrote into FOLDER, or
                                                          else every session's with the kept minute of speech
    python3 -I lab/shapes/naming.py check SESSION...      the instrument alone, while a study goes on: bytes counted against bytes sent. It names no app
    python3 -I lab/shapes/naming.py table STUDY [--given-up SESSION]...
                                                          what each way named, beside what its plans foretold; refused before every session is there

**A session** is a stretch in which Android gave some recording sound. The network part's observer lists every recording there is, without its app's name
(lab/sensor-log, `sensor-session`); the stretches in which one was silenced are left out, and what then lies less than two seconds apart is one
session. **What an app sent** is the payload that the engine counted under its UID (tracefile.py), to the millisecond.

**The ways.** None was fitted to anything, and all are told:
- *bytes*: every app that sent in the session, at least so many kbit/s over the whole of it: any, 1, 2, 4, 6;
- *edges*: of those with 1 or 6 kbit/s, the ones whose upload also begins and ends with the session, within 5 or 30 s: ten seconds taken so long after
  its start, and its last ten, have at least half that rate, and the 30 s that end so long before it, and that begin so long after it, at most a quarter;
- *shape*: of those with 1 kbit/s, the ones of which a statement spans half a window of the session: P, even; K, kept up; L, K at its loosest (kept.py);
- *candidates*: the apps that Android's screens and services leave possible at the session's start (ADR 0060, decision 2). No traffic is looked at.
  Apps of the phone's own are among them and are shown as one, "+": its keyboard is always one while the screen is on (docs/spikes, BH2);
- *record*: the apps that Android's own record of use leaves possible, which needs a grant (ADR 0060, decision 4), by the rule of lab/sensor-log/check_ops.py.

**A way is wrong** in a session when it names an app that had no recording with sound in it. Four things can come out: the recorder alone, the recorder and
others, others alone, nobody. An app that sent is not said to have sent sound, by any of this.

The situations are chosen (situations.py), and in most of them the outcome follows from the plan. So nothing here is a rate, and no number is given over them but
how many of them there are.

**A played session** is a folder with the session's .cell file and its plans, and
    phone.tsv       `app LETTER UID PACKAGE`, a line an app; `counted FROM TO`, the wall clock in ms when the engine's trace began and when it was stopped
    engine-N.bin    the engine's packet trace of all these UIDs, its files in order
    observer.txt    the network part's `sensor-dump` after the session, started with `sensor-start ops` and with the grant given
    LETTER.log      the lab app's own log, for each app that plays its plan (applog.py): what it sent, and when it recorded and with sound
STUDY is a folder of such folders, each under its session's name.
"""
import argparse
import importlib.util
import os
import sys
from collections import Counter
from dataclasses import dataclass, field, replace

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import applog  # noqa: E402
import kept  # noqa: E402
import plans  # noqa: E402
import situations  # noqa: E402
import synthetic  # noqa: E402
import tracefile  # noqa: E402
from tracefile import Packet  # noqa: E402

_spec = importlib.util.spec_from_file_location("check_ops", os.path.join(HERE, "..", "sensor-log", "check_ops.py"))
ops = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(ops)

JOIN_MS = 2000  # stretches with sound less than this apart are one session
MARKS = {"any": 0, "1": 1000, "2": 2000, "4": 4000, "6": 6000}  # bits a second
EDGES = {f"edges {s} s, {mark}": (s, mark) for s in (5, 30) for mark in ("1", "6")}
SHAPES = {"P": kept.P, "K": kept.K, "L": kept.L}
SHAPE_MARK = "1"
BASE_S, LEAST_BASE_S = 30, 9  # how long the quiet around a session is looked at, and how much of that must have been counted
GLIMPSE_MS = 300  # sound that an app had for less in all is no recording of its own: Android may give the first moment before it silences
WAYS = (*MARKS, *EDGES, *SHAPES, "candidates", "record")
PHONE = "+"  # every app that is none of the situation's
ALONE, WITH, OTHERS, NOBODY = "the recorder alone", "the recorder and others", "others alone", "nobody"


class NamingError(ValueError):
    """A session that cannot be read as one of the study's."""


@dataclass
class Heard:
    """What a phone, or a plan, gives of one situation's session: `events`, the engine's packets; `uids`, the app of each UID; `stretches`, (from, to) of
    each time a recording had sound, ms of the wall clock; `span`, (from, to) of the time in which packets were counted; `candidates` and `record`,
    (when a recording with sound began, the apps that way names for it)."""

    events: list
    uids: dict
    stretches: list
    span: tuple
    candidates: list = field(default_factory=list)
    record: list = field(default_factory=list)


def sessions(stretches):
    """The sessions of these stretches with sound, whoever recorded, as (from, to) in ms."""
    out = []
    for a, b in sorted((a, b) for a, b in stretches if b > a):
        if out and a - out[-1][1] < JOIN_MS:
            out[-1][1] = max(out[-1][1], b)
        else:
            out.append([a, b])
    return [tuple(s) for s in out]


class Sent:
    """What one app sent: (ms of the wall clock, bytes of payload) of each packet that carries any."""

    def __init__(self, packets):
        self.packets = [(p.wall, p.payload) for p in packets if isinstance(p, Packet) and not p.down and p.payload]

    def bytes(self, a, b):
        """The bytes from `a` to just before `b`."""
        return sum(size for ms, size in self.packets if a <= ms < b)

    def reaches(self, a, b, bits, part=1):
        """Whether it sent at least `bits` a second over the time from a to b, times the fraction 1/`part`."""
        return self.bytes(a, b) * 8000 * part >= bits * (b - a)

    def passes(self, a, b, mark):
        return self.bytes(a, b) > 0 if not MARKS[mark] else self.reaches(a, b, MARKS[mark])


def at_the_edges(sent, session, span, near_s, mark):
    """Whether an upload begins and ends with the session, within `near_s` seconds. Of the quiet around it no more is looked at than was counted (`span`)."""
    a, b = session
    bits, near, base, ten = MARKS[mark], near_s * 1000, BASE_S * 1000, min(10_000, (b - a) // 2)
    late = a + min(near, (b - a) // 2)
    quiet = []
    for x, y in ((max(span[0], a - near - base), a - near), (b + near, min(span[1], b + near + base))):
        if y - x < LEAST_BASE_S * 1000:
            raise NamingError(f"{(y - x) / 1000:.1f} s counted where the edges of {near_s} s look for quiet: at least {LEAST_BASE_S}")
        quiet.append(sent.bytes(x, y) * 8000 * 4 <= bits * (y - x))
    return all(quiet) and sent.passes(a, b, mark) and sent.reaches(late, late + ten, bits, 2) and sent.reaches(b - ten, b, bits, 2)


def spans_half(statement, session, window_s):
    """Whether a statement spans at least half a window of the session."""
    shared = min(statement.end * 1000, session[1]) - max(statement.first * 1000, session[0])
    return 2 * shared >= window_s * 1000


def named(heard, session):
    """{way: the set of apps it names} for one session of `heard`."""
    a, b = session
    apps = set(heard.uids.values())
    sent = {app: Sent([e for e in heard.events if isinstance(e, Packet) and heard.uids.get(e.uid) == app]) for app in apps}
    out = {mark: {app for app in apps if sent[app].passes(a, b, mark)} for mark in MARKS}
    for way, (near_s, mark) in EDGES.items():
        out[way] = {app for app in apps if at_the_edges(sent[app], session, heard.span, near_s, mark)}
    for way, rule in SHAPES.items():
        stated = {heard.uids.get(s.uid) for s in rule.said(heard.events) if spans_half(s, session, rule.window_s)}
        out[way] = stated & out[SHAPE_MARK]
    out["candidates"], out["record"] = (set().union(*(apps for at, apps in found if a <= at < b)) for found in (heard.candidates, heard.record))
    return out


def outcome(apps, recorders):
    """Which of the four things a way said, where `recorders` had sound."""
    if not apps:
        return NOBODY
    if apps <= recorders:
        return ALONE
    return WITH if apps & recorders else OTHERS


# Predictions, from the plans alone.

START = 1_800_000_000_000
OP = "record_audio"


def by_the_record(session, held, opened, sdk):
    """The apps that Android's record of use leaves possible for one of the observer's sessions, once it has ended (check_ops.py's `rule_close`); none where
    it says that no sound was given."""
    said = ops.rule_close(held, session, opened, sdk)
    return set() if said == "silent" else set(said)


def foretold(cell):
    """What a cell's plans would give on a phone that sends each packet at its moment, lists each recording as it is, and keeps its record as lab/sensor-log found
    Android to: before 12 it holds a silenced recording too. A switch for every microphone silences those that are open."""
    sdk, uids = int(cell.android), {10_001 + i: a.letter for i, a in enumerate(cell.apps)}
    heard = Heard([], uids, [], (START, START + cell.seconds * 1000))
    off = min((us for us, what in cell.acts if what == "mic-off"), default=None)
    every = []  # the recordings as the observer's sessions: (app, session)
    for uid, a in zip(uids, cell.apps):
        trace, _ = synthetic.play(replace(a.plan, made={}))
        heard.events += [replace(p, uid=uid, flow=uid * 10 + p.flow, wall=START + p.us // 1000) for p in trace.events]
        for us, lasts in a.plan.records:
            begin, end = START + us // 1000, START + (us + lasts) // 1000
            silenced = [(begin, a.sound != "sound")] + ([(START + off // 1000, True)] if off is not None and us < off < us + lasts else [])
            every.append((a.letter, {"kind": "mic", "start": begin, "end": end, "silenced_list": silenced}))
    heard.events.sort(key=lambda p: p.us)
    candidates = {PHONE} | {a.letter for a in cell.apps if a.place == "front" or a.who != "luanti"}  # the others run a service of their own
    for _, s in every:
        sounds = ops.audible(s)
        if not sounds:
            continue
        heard.stretches += sounds
        held = {}
        for app, other in every:
            for x, y in ops.audible(other) if sdk >= 31 else [(other["start"], other["end"])]:
                entry = held.setdefault(app, {"running": False, "parts": []})
                if x <= s["end"]:
                    entry["running"] |= y > s["end"]
                    entry["parts"].append((x, min(y, s["end"]) - x))
        ran = [app for app, other in every if other["start"] <= s["start"] < other["end"]]
        heard.candidates.append((s["start"], candidates))
        heard.record.append((s["start"], by_the_record(s, held, (s["start"], ran), sdk)))
    return heard


def truth(cell):
    """The apps of a cell whose recording has sound."""
    return {a.letter for a in cell.apps if a.plan.records and a.sound == "sound"}


def predict(cell):
    """{way: apps} of a cell's one session, from its plans alone."""
    heard = foretold(cell)
    found = sessions(heard.stretches)
    if len(found) != 1:
        raise NamingError(f"{cell.session}: {len(found)} sessions, not one")
    return named(heard, found[0])


# What a plan cannot foretell: Luanti is a model from its source, and its own numbers stand on a rule's bound. Either outcome is foretold, with B or without.
OPEN = {(number, way): why for number in (16, 21) for way, why in (
    ("P", "Luanti sends its place 10.0 times a second, and P asks for 10"),
    ("K", "Luanti's packet is of 57 bytes, and two acknowledgements a second bring the mean under K's 50"))}


def may_be(cell):
    """{way: the outcomes that a cell's plans allow, the plain one first}."""
    return {way: [apps, apps ^ {"B"}] if (cell.number, way) in OPEN else [apps] for way, apps in predict(cell).items()}


def shown(cell):
    """{way: its outcomes, as a table shows what was foretold}."""
    return {way: " or ".join(letters(apps, truth(cell)) for apps in found) for way, found in may_be(cell).items()}


def together(cells, say):
    """{situation: {way: Counter of what `say` gives of each of its sessions}}."""
    out = {}
    for cell in cells:
        for way, what in say(cell).items():
            out.setdefault(cell.number, {}).setdefault(way, Counter())[what] += 1
    return out


def letters(apps, recorders):
    """The apps as a table shows them: the recorder, then the wrong ones in bold; nobody as a dash."""
    wrong = "".join(sorted(apps - recorders, key=lambda app: (app == PHONE, app)))
    return "".join(sorted(apps & recorders)) + (f"**{wrong}**" if wrong else "") or "–"


def markdown(rows, words):
    """A table of situations by ways. Where the sessions of a situation differ, each thing with how many of them."""
    lines = ["| | Situation | " + " | ".join(WAYS) + " |", "|---" * (len(WAYS) + 2) + "|"]
    for number, ways in sorted(rows.items()):
        cells = [next(iter(c)) if len(c) == 1 else ", ".join(f"{what} {n}" for what, n in c.most_common()) for c in (ways[w] for w in WAYS)]
        lines.append(f"| {number} | {words[number]} | " + " | ".join(cells) + " |")
    return "\n".join(lines)


# What a phone gave.

@dataclass
class Played:
    """A played session as read: its cell, what the phone gave, the apps whose recording had sound in its one session, and {app: (bytes counted, sent, the
    least and the most that a second at each edge allows)} of the apps that log what they send."""

    cell: situations.Cell
    heard: Heard
    session: tuple
    recorders: set
    counted: dict


def load(folder):
    """The played session in `folder`. Refused: what is not whole, a trace that lost packets, and anything but one session in Android's list."""
    name = os.path.basename(os.path.abspath(folder))
    at = lambda *part: os.path.join(folder, *part)
    cell = situations.read(at(name + ".cell"))
    letter_of, uids, span = {}, {}, None
    with open(at("phone.tsv"), encoding="utf-8") as f:
        for line in f:
            kind, *v = line.rstrip("\n").split("\t")
            if kind == "app":
                letter, uid, package = v
                uids[int(uid)], letter_of[package] = letter, letter
            elif kind == "counted":
                span = tuple(map(int, v))
            else:
                raise NamingError(f"{name}: phone.tsv: {kind}")
    if span is None or sorted(uids.values()) != sorted(a.letter for a in cell.apps) or len(letter_of) != len(uids):
        raise NamingError(f"{name}: phone.tsv has not each app of the session once, and when packets were counted")
    trace = tracefile.read([at(n) for n in sorted((n for n in os.listdir(folder) if n.startswith("engine-")), key=lambda n: (len(n), n))])
    if trace.dropped or any(not isinstance(e, Packet) for e in trace.events):
        raise NamingError(f"{name}: {trace.dropped} packets dropped, or the engine or the clock began afresh")
    seen, timeline = ops.base.read_observer(at("observer.txt"))
    seen = [s for s in seen if s["kind"] == "mic"]
    if any(s["end"] is None for s in seen):
        raise NamingError(f"{name}: a recording still open when the observer was read")
    heard = Heard(trace.events, uids, [x for s in seen for x in ops.audible(s)], span)
    found = sessions(heard.stretches)
    if len(found) != 1:
        raise NamingError(f"{name}: {len(found)} sessions in Android's list, not one")
    edges = {t["at"]: t for t in timeline if t["what"] == "sensor-ops-edge" and t.get("kind") == "mic" and t.get("read", "-").isdigit()}
    grants, record = [t for t in timeline if t["what"] == "sensor-ops-grant"], ops.Record(timeline)
    if not grants or grants[-1].get("granted") != "true":
        raise NamingError(f"{name}: without the grant Android's record says nothing")
    known = lambda apps: {letter_of.get(app, PHONE) for app in apps}
    for s in seen:
        if not ops.audible(s):
            continue
        heard.candidates.append((s["start"], known(c[0] for c in s["cands"])))
        read = int(edges[s["start"]]["read"]) if s["start"] in edges else None
        opened = None if read is None else (read, ops.fit(record.at(OP, read), lambda e: e["running"]))
        # A second after its end the record holds it (BH3's readings at the close).
        heard.record.append((s["start"], known(by_the_record(s, record.at(OP, s["end"] + ops.TOLERANCE_MS), opened, int(cell.android)))))
    logs = {}
    for a in cell.apps:
        if a.played:
            with open(at(a.letter + ".log"), encoding="ascii") as f:
                logs[a.letter] = applog.parse(f.read())
            applog.check(logs[a.letter], a.plan)
    for letter, log in logs.items():
        own = sound_of(log)
        if own and max(abs(own[0][0] - found[0][0]), abs(own[-1][1] - found[0][1])) > ops.TOLERANCE_MS:
            raise NamingError(f"{name}: Android's list and the log of {letter} are more than a second apart on when there was sound")
    # Who recorded: an app of the lab says it itself. Another maker's is known from Android's list, where nothing else in the session could record.
    recorders = {letter for letter, log in logs.items() if shared(sound_of(log), found[0]) >= GLIMPSE_MS}
    recorders |= {a.letter for a in cell.apps if a.plan.records and not a.played}
    if len(recorders) != 1:
        raise NamingError(f"{name}: {len(recorders)} apps recorded with sound: every situation has one")
    by_uid = {letter: Sent([e for e in trace.events if e.uid == uid]) for uid, letter in uids.items()}
    return Played(cell, heard, found[0], recorders, {a.letter: beside(by_uid[a.letter], logs[a.letter], a.plan, found[0]) for a in cell.apps if a.played})


def wall(log):
    """What turns the log's microseconds into ms of the wall clock."""
    return lambda us: log.clocks[0][0] + us / 1000


def sound_of(log):
    """The stretches in which the app's own recordings had sound, ms of the wall clock."""
    ms = wall(log)
    return [(ms(a), ms(b)) for one in log.recordings for a, b in one.heard()]


def shared(stretches, session):
    return sum(max(0, min(b, session[1]) - max(a, session[0])) for a, b in stretches)


def beside(sent, log, plan, session):
    """(the bytes counted in the session, those the app says it sent, the least and the most the count may be). A send and its count may fall on two sides
    of an edge: so up to what was sent within a second of each, two seconds' traffic."""
    ms = wall(log)
    out = [(ms(us), size, 0) for us, _, size in log.replies]
    for us, i in log.sent:
        s = plan.sends[i]
        tls = s.channel == "s"
        out.append((ms(us), s.size + applog.TLS_RECORD * tls, applog.TLS_PADDING * tls))
    a, b = session
    within = lambda x, y: [(size, more) for at, size, more in out if x <= at < y]
    said = sum(size for size, _ in within(a, b))
    return sent.bytes(a, b), said, sum(size for size, _ in within(a + 1000, b - 1000)), sum(size + more for size, more in within(a - 1000, b + 1000))


def whole_study(folder, given_up=()):
    """The folders of a study's sessions, in order. Refused while one is neither there nor given up by name: no table before the last is in."""
    names, there = situations.sessions(), set(os.listdir(folder))
    unknown = sorted((there | set(given_up)) - set(names))
    both = sorted(there & set(given_up))
    missing = [n for n in names if n not in there and n not in given_up]
    if unknown or both or missing:
        raise NamingError("; ".join(f"{what}: {', '.join(n[:5])}{f' and {len(n) - 5} more' if len(n) > 5 else ''}"
                                    for what, n in (("missing", missing), ("not of the study", unknown), ("there, and given up", both)) if n))
    return [os.path.join(folder, n) for n in names if n in there]


def tell(played, say):
    """The study's tables: what each way named, where that is not what the plans foretold, and by way in how many situations a wrong app was named."""
    rows, words, other, wrong, sized = {}, {}, [], {way: {} for way in WAYS}, []
    for p in played:
        got, plan = named(p.heard, p.session), may_be(p.cell)
        words[p.cell.number] = p.cell.words
        for way in WAYS:
            rows.setdefault(p.cell.number, {}).setdefault(way, Counter())[letters(got[way], p.recorders)] += 1
            wrong[way].setdefault(p.cell.number, []).append(bool(got[way] - p.recorders))
            if got[way] not in plan[way]:
                other.append(f"- {p.cell.session}, {way}: {letters(got[way], p.recorders)}, foretold {shown(p.cell)[way]}")
        sized += [(p.cell.session, app, *n) for app, n in p.counted.items()]
    say(markdown(rows, words))
    say(f"\nWhat the plans foretold did not come out {len(other)} times:" if other else "\nEverything came out as the plans foretold.")
    for line in other:
        say(line)
    say(f"\nSituations, of {len(rows)}, in which a way named an app that had no recording with sound: in every session; in some.")
    for way in WAYS:
        say(f"- {way}: {sum(1 for found in wrong[way].values() if all(found))}; {sum(1 for found in wrong[way].values() if any(found) and not all(found))}")
    off = [n for n in sized if not n[4] <= n[2] <= n[5]]
    say(f"\nThe instrument: of {len(sized)} counts, {len(off)} differ from what the app sent by more than two seconds' traffic.")
    for session, app, counted, said, _, _ in off:
        say(f"- {session}, {app}: {counted} bytes counted, {said} sent")


def cells_in(folder):
    """The cells of a folder that situations.py wrote; without one every session's, with the kept minute of speech."""
    if folder is None:
        return [situations.make(name) for name in situations.sessions()]
    found = [situations.read(os.path.join(folder, n)) for n in sorted(os.listdir(folder)) if n.endswith(".cell")]
    if not found:
        raise NamingError(f"no .cell file in {folder}")
    return found


def main(argv=None):
    parser = argparse.ArgumentParser(prog="naming.py", description="Which app each way of naming points at (lab/shapes/README.md).")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("ways")
    commands.add_parser("predict").add_argument("folder", nargs="?")
    commands.add_parser("check").add_argument("session", nargs="+")
    p = commands.add_parser("table")
    p.add_argument("study")
    p.add_argument("--given-up", action="append", default=[])
    args = parser.parse_args(argv)
    try:
        if args.command == "ways":
            for way in WAYS:
                print(way, ways_words(way), sep="\t")
        elif args.command == "predict":
            cells = cells_in(args.folder)
            print(markdown(together(cells, shown), {c.number: c.words for c in cells}))
            print("\nOpen, both outcomes named:")
            for (number, way), why in OPEN.items():
                print(f"- {number}, {way}: {why}")
        elif args.command == "check":
            print("session", "app", "counted", "sent", "within two seconds' traffic", sep="\t")
            for folder in args.session:
                p = load(folder)
                for app, (counted, said, least, most) in p.counted.items():
                    print(p.cell.session, app, counted, said, "yes" if least <= counted <= most else "NO", sep="\t")
        else:
            folders = whole_study(args.study, args.given_up)
            tell([load(folder) for folder in folders], print)
            for name in args.given_up:
                print(f"- given up: {name}")
    except (OSError, ValueError, KeyError) as e:
        print(f"naming.py: {type(e).__name__}: {e}", file=sys.stderr)
        return 1
    return 0


def ways_words(way):
    if way in MARKS:
        return "any byte" if not MARKS[way] else f"{MARKS[way]} bit/s"
    if way in EDGES:
        return f"within {EDGES[way][0]} s, {MARKS[EDGES[way][1]]} bit/s"
    return f"{MARKS[SHAPE_MARK]} bit/s, and {SHAPES[way]}" if way in SHAPES else {"candidates": "ADR 0060, decision 2", "record": "ADR 0060, decision 4"}[way]


if __name__ == "__main__":
    sys.exit(main())
