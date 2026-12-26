#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""With the microphone open, which app does each way of naming point at? Thirteen ways on the same sessions, none chosen.

    python3 -I lab/shapes/naming.py ways                  each way and its numbers
    python3 -I lab/shapes/naming.py predict [FOLDER]      situations by ways, from the plans alone: those that `situations.py make` wrote into FOLDER, or
                                                          else every session's with the kept minute of speech
    python3 -I lab/shapes/naming.py check SESSION...      the instrument alone, while a study goes on: bytes counted against bytes sent. It names no app
                                                          and refuses what `table` would refuse
    python3 -I SET/frozen/shapes/naming.py table SET      what each way named, beside what its plans foretold; refused while a session is missing, and of any
                                                          other copy of these tools than the set's own

**A session** is a stretch in which Android gave some recording sound. The network part's observer lists every recording there is, without its app's name
(lab/sensor-log, `sensor-session`); the stretches in which one was silenced are left out, and what then lies less than two seconds apart is one
session. **What an app sent** is the payload that the engine counted under its UID (tracefile.py), to the millisecond.

**The ways.** None was fitted to this study's sessions, and all are told. The marks, the edges, K and L are conventions, and P is the product's form of December 2026; the rule
for Android's record was made and corrected on recordings of this lab (BH3, ADR 0060), and then held on others:
- *bytes*: every app that sent in the session, at least so many kbit/s over the whole of it: any, 1, 2, 4, 6;
- *edges*: of those with 1 or 6 kbit/s, the ones whose upload also begins and ends with the session, within 5 or 30 s: ten seconds taken so long after
  its start, and its last ten, have at least half that rate, and the 30 s that end so long before it, and that begin so long after it, at most a quarter;
- *shape*: of those with 1 kbit/s, the ones of which a statement spans half a window of the session: P, even; K, kept up; L, K at its loosest (kept.py);
- *record*: the apps that Android's own record of use leaves possible, which needs a grant (ADR 0060, decision 4), by the rule of lab/sensor-log/check_ops.py.

**The candidates** (ADR 0060, decision 2), the apps that Android's screens and services leave possible at the session's start, are no way of naming: the keyboard is
one while the screen is on, so "wrong" would be true by construction. Of them it is told how many are listed, and whether the recorder is among them.

**A way is wrong** in a session when it names an app that had no recording with sound in it. Four things can come out: the recorder alone, the recorder and
others, others alone, nobody. An app that sent is not said to have sent sound, by any of this.

**A try void for its count alone** is played again, and told all the same: what each way named in it, by the same code, beside the table and in no number of it.
A lost count breaks evenness first, so its absence would flatter the ways that hang on evenness.

The situations are chosen (situations.py), and in most of them the outcome follows from the plan. So nothing here is a rate, and no number is given over them but
how many of them there are.

**A played session** is a folder as study.py's head says it: the session's plans, the apps' own logs, the engine's trace, what the observer kept, and session.json, whose
`heard` is who recorded with sound. SET is the study's list with its runs (sets.py), which says what became of each session.
"""
import argparse
import json
import os
import sys
from collections import Counter
from dataclasses import dataclass, field, replace

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import applog  # noqa: E402
import kept  # noqa: E402
import scoring  # noqa: E402
import sets  # noqa: E402
import situations  # noqa: E402
import study  # noqa: E402
import synthetic  # noqa: E402
from study import GLIMPSE_MS, LEAST_BASE_S, StudyError, quiet, sessions, shared, sound  # noqa: E402, F401
from tracefile import Packet  # noqa: E402

ops = study.record_rules()
MARKS = {"any": 0, "1": 1000, "2": 2000, "4": 4000, "6": 6000}  # bits a second
EDGES = {f"edges {s} s, {mark}": (s, mark) for s in study.NEAR_S for mark in ("1", "6")}
SHAPES = {"P": kept.P, "K": kept.K, "L": kept.L}
SHAPE_MARK = "1"
WAYS = (*MARKS, *EDGES, *SHAPES, "record")
PACKAGES = {"lab-a": "org.visadahyu.lab.recorder.a", "lab-b": "org.visadahyu.lab.recorder.b", "mumla": "se.lublin.mumla", "luanti": "net.minetest.minetest",
            "tool": "org.visadahyu.datapavan.testtool"}  # as study.sh starts them
PHONE = "+"  # every app that is none of the situation's
ALONE, WITH, OTHERS, NOBODY = "the recorder alone", "the recorder and others", "others alone", "nobody"


class NamingError(StudyError):
    """A session that cannot be read as one of the study's."""


@dataclass
class Heard:
    """What a phone, or a plan, gives of one situation's session: `events`, the engine's packets; `uids`, the app of each UID; `stretches`, (from, to) of
    each time a recording had sound, ms of the wall clock; `span`, (from, to) of the time in which packets were counted; `record`: (when a
    recording with sound began, the apps that Android's record names for it); `candidates`: the apps listed at the first one's start."""

    events: list
    uids: dict
    stretches: list
    span: tuple
    candidates: set = field(default_factory=set)
    record: list = field(default_factory=list)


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
    bits, ten = MARKS[mark], min(10_000, (b - a) // 2)
    late = a + min(near_s * 1000, (b - a) // 2)
    still = [sent.bytes(x, y) * 8000 * 4 <= bits * (y - x) for x, y in quiet(session, span, near_s)]
    return all(still) and sent.passes(a, b, mark) and sent.reaches(late, late + ten, bits, 2) and sent.reaches(b - ten, b, bits, 2)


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
    out["record"] = set().union(*(apps for at, apps in heard.record if a <= at < b))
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
    heard.candidates = {PHONE} | {a.letter for a in cell.apps if a.place == "front" or a.who != "luanti"}  # the others run a service of their own
    for _, s in every:
        if not sound(s):
            continue
        heard.stretches += ops.audible(s)
        held = {}
        for app, other in every:
            for x, y in ops.audible(other) if sdk >= 31 else [(other["start"], other["end"])]:
                entry = held.setdefault(app, {"running": False, "parts": []})
                if x <= s["end"]:
                    entry["running"] |= y > s["end"]
                    entry["parts"].append((x, min(y, s["end"]) - x))
        ran = [app for app, other in every if other["start"] <= s["start"] < other["end"]]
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


# What a plan cannot foretell, and on which versions of Android. Either outcome is foretold, with B or without. Luanti is a model from its source, and its own numbers
# stand on a rule's bound: in the trial of 2026-12-25 it sent 10.08 packets a second, 52.6 bytes on average, 4.24 kbit/s. And Android 11's record names a silenced recording too, if it was there when the record was read at the other's open.
OPEN = {**{(number, way): (situations.VERSIONS, why) for number in (16, 21) for way, why in (
    ("4", "Luanti's place alone is 4.6 kbit/s, and a session in which it sent in nine of ten seconds stands"),
    ("P", "Luanti sends its place 10.0 times a second, and P asks for 10"),
    ("K", "Luanti's packet is of 57 bytes, and two acknowledgements a second bring the mean under K's 50"))},
    (10, "record"): (("30",), "on Android 11, whose record holds silenced recordings: without B where A's began first, by as much as its open takes to be read")}


def may_be(cell):
    """{way: the outcomes that a cell's plans allow, the plain one first}."""
    is_open = lambda way: cell.android in OPEN.get((cell.number, way), ((),))[0]
    return {way: [apps, apps ^ {"B"}] if is_open(way) else [apps] for way, apps in predict(cell).items()}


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
    truth: tuple = ()  # who heard what, and the plans' zero, as study.py has them
    compared: bool = True  # set beside the emulator's capture, or nothing of it could be
    left: tuple = (0, 0, 0)  # (packets, bytes) of the phone's other apps to elsewhere meanwhile, and the tool's own packets for elsewhere, all refused


def read(folder, counted=True):
    """The played session in `folder`, where study.py says that it stands. `counted=False`: a try that is void for its count alone."""
    stood = study.stands(folder, counted)
    cell, found = stood.cell, stood.session
    heard = Heard(stood.trace.events, {uid: letter for letter, uid in stood.uids.items()}, [x for s in stood.seen if sound(s) for x in ops.audible(s)], stood.span)
    edges = {t["at"]: t for t in stood.timeline if t["what"] == "sensor-ops-edge" and t.get("kind") == "mic" and t.get("read", "-").isdigit()}
    record, letter_of = ops.Record(stood.timeline), {PACKAGES[a.who]: a.letter for a in cell.apps}
    # Any other app is one of the phone's own.
    known = lambda apps: {letter_of.get(app, PHONE) for app in apps}
    with_sound = sorted((s for s in stood.seen if sound(s)), key=lambda s: s["start"])
    heard.candidates = {letter_of.get(c[0], c[0]) for c in with_sound[0]["cands"]}
    for s in with_sound:
        at = int(edges[s["start"]]["read"]) if s["start"] in edges else None
        opened = None if at is None else (at, ops.fit(record.at(OP, at), lambda e: e["running"]))
        # A second after its end the record holds it (BH3's readings at the close).
        heard.record.append((s["start"], known(by_the_record(s, record.at(OP, s["end"] + ops.TOLERANCE_MS), opened, int(cell.android)))))
    counts = {}
    for a in cell.apps:
        if a.played:
            uid = stood.uids[a.letter]
            counts[a.letter] = beside(Sent([e for e in stood.trace.events if e.uid == uid]), applog.parse(study.text(folder, f"{a.letter}/app.log")), a.plan, found)
    return Played(cell, heard, found, stood.recorders, counts, (stood.heard, stood.zero))


def load(folder):
    """The played session in `folder`, as it was labelled. Refused: one that does not stand (study.py, `stands`), one whose files changed since, and one that the
    capture has otherwise."""
    p, name = read(folder), os.path.basename(os.path.abspath(folder))
    with open(os.path.join(folder, "session.json"), encoding="utf-8") as f:
        label = json.load(f)
    files = {one["name"]: one["sha256"] for one in label.get("files", [])}
    if label["format"] != "study 1" or label["session"] != p.cell.session or (label["heard"], label["zero_ms"]) != p.truth or files != {one: study.digest(os.path.join(folder, one)) for one in files}:
        raise NamingError(f"{name}: its files are not those it was labelled by")
    if label["beside"] is None:
        raise NamingError(f"{name}: it was never set beside the capture (study.py, `beside`)")
    if differs(label):
        raise NamingError(f"{name}: the engine's count is not the capture's: {label['beside']}")
    return replace(p, left=(label["left"]["packets"], label["left"]["bytes"], label["left"]["tool"]), compared=label["beside"] == "same")


def differs(label):
    """Whether the capture has the session otherwise than the engine counted it, or cannot be compared: so it is where a packet left that nobody counted."""
    return label["beside"] not in (None, "same", study.NOTHING)


def wall(log):
    """What turns the log's microseconds into ms of the wall clock."""
    return lambda us: log.clocks[0][0] + us / 1000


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


def whole_study(folder):
    """(the folders of the study's sessions kept, [(session, why)] of those given up, [(session, words)] of every try that was not kept). Refused while a session is
    missing, and for a list that is not the whole study's: no table before the last is in."""
    facts, rows = sets.read(folder)
    if facts["pool"] != "study" or facts.get("trial") != "no" or {r.session for r in rows} != set(situations.sessions()):
        raise NamingError("not the whole study's list")
    state = sets.became(folder, rows)
    missing = [r.session for r in rows if state[r.session][0] == "missing"]
    if missing:
        raise NamingError(f"no table before the last session is in; missing: {', '.join(missing[:5])}" + (f" and {len(missing) - 5} more" if len(missing) > 5 else ""))
    failed = [(name, what) for _, name, _, _, what in scoring.ledger([], [os.path.join(run, "sessions") for run in sets.runs(folder)]) if not scoring.is_kept(what)]
    inside = lambda which: [(name, state[name][1]) for name in situations.sessions() if state[name][0] == which]
    return [path for _, path in inside("kept")], inside("given up"), failed


def voided(folder):
    """[(session, the try as read, or why it cannot be)] of every try in the study's runs that is void for its count alone: the engine counted it otherwise than
    its apps sent, or than the capture has it. A lost count breaks evenness before all else, so leaving such tries unsaid would favour the ways that hang on it."""
    out = []
    for run in sets.runs(folder):
        for at in sorted(os.path.join(run, kind, name) for kind in ("sessions", "broken") if os.path.isdir(os.path.join(run, kind)) for name in os.listdir(os.path.join(run, kind))):
            try:
                why = ""
                study.stands(at)
                if os.path.exists(os.path.join(at, "session.json")):
                    with open(os.path.join(at, "session.json"), encoding="utf-8") as f:
                        why = study.DIFFERS if differs(json.load(f)) else ""
            except (OSError, ValueError, KeyError) as e:
                why = str(e)
            if study.DIFFERS not in why:
                continue
            name = situations.read(study.cell_file(at)).session
            try:
                p = read(at, counted=False)
                named(p.heard, p.session)
                out.append((name, p))
            except (OSError, ValueError, KeyError) as e:
                out.append((name, str(e)))
    return out


def tell(played, say, given_up=(), failed=(), void=()):
    """The study's tables: what each way named, where that is not what the plans foretold, and by way in how many situations a wrong app was named. `void`: the tries
    void for their count alone (voided), told beside and in no number of the table."""
    rows, words, other, wrong, sized = {}, {}, [], {way: {} for way in WAYS}, []
    for p in played:
        got, plan = named(p.heard, p.session), may_be(p.cell)
        words[p.cell.number] = p.cell.words
        for way in WAYS:
            rows.setdefault(p.cell.number, {}).setdefault(way, Counter())[letters(got[way], p.recorders)] += 1
            wrong[way].setdefault(p.cell.number, []).append(outcome(got[way], p.recorders))
            if got[way] not in plan[way]:
                other.append(f"- {p.cell.session}, {way}: {letters(got[way], p.recorders)}, foretold {shown(p.cell)[way]}")
        sized += [(p.cell.session, app, *n) for app, n in p.counted.items()]
    say(markdown(rows, words))
    say(f"\nWhat the plans foretold did not come out {len(other)} times:" if other else "\nEverything came out as the plans foretold.")
    for line in other:
        say(line)
    planned, stood = Counter(name.rsplit("-", 1)[0] for name in situations.sessions()), Counter(p.cell.session.rsplit("-", 1)[0] for p in played)
    say("\nSessions kept, of those registered: " + ", ".join(f"{n}: {sum(stood[k] for k in planned if int(k[1:3]) == n)} of {sum(m for k, m in planned.items() if int(k[1:3]) == n)}" for n in situations.SITUATIONS) + ".")
    few = [k for k in planned if stood[k] < 2]
    if few:
        say(f"With fewer than two kept, and so not shown to repeat there: {', '.join(few)}.")
    absent = [n for n in situations.SITUATIONS if n not in rows]
    if absent:
        say(f"\nWith no session kept, and so in no number below: {', '.join(map(str, absent))}.")
    say(f"\nSituations, of {len(situations.SITUATIONS)}, in which a way named an app that had no recording with sound: in every session kept; in some; and in every one that app and not the recorder.")
    for way in WAYS:
        each = [{one in (WITH, OTHERS) for one in found} for found in wrong[way].values()]
        say(f"- {way}: {each.count({True})}; {each.count({True, False})}; {sum(set(found) == {OTHERS} for found in wrong[way].values())}")
    listed = sorted(len(p.heard.candidates) for p in played)
    # An app of the lab's from an earlier session, still listed: that hangs on the runner's order, not on the phone.
    apart = sorted(len(p.heard.candidates - set(PACKAGES.values())) for p in played)
    without = [p.cell.session for p in played if not p.recorders <= p.heard.candidates]
    say(f"\nThe candidates by Android's screens and services, no way of naming: {listed[0]} to {listed[-1]} apps, {listed[len(listed) // 2]} in the middle session; "
        f"the recorder among them in {len(played) - len(without)} of {len(played)} sessions" + (f", not in {', '.join(without)}." if without else "."))
    say(f"Without the lab's own apps that took no part in the session: {apart[0]} to {apart[-1]}, {apart[len(apart) // 2]} in the middle session.")
    off = [n for n in sized if not n[4] <= n[2] <= n[5]]
    say(f"\nThe instrument: of {len(sized)} counts, {len(off)} differ from what the app sent by more than two seconds' traffic.")
    for session, app, counted, said, _, _ in off:
        say(f"- {session}, {app}: {counted} bytes counted, {said} sent")
    beside_it = sorted({p.cell.number for p in played if not p.compared})
    say(f"Set beside the emulator's capture, and the same: {sum(p.compared for p in played)} sessions of {len(played)}" + (f"; with no app of the lab's that sent straight on, and so not compared: situations {', '.join(map(str, beside_it))}." if beside_it else "."))
    say(f"Of the {len(sized)} counts, {sum(1 for n in sized if n[2] or n[3])} are of an app that sent something within the session.")
    # One counted otherwise than sent is not kept and is played again, so the line above would be right by construction: those tries belong to it.
    say(f"Of the tries that were not kept, {len(failed)}, it was why in {sum(study.DIFFERS in what for _, what in failed)}.")
    for session, what in failed:
        say(f"- {session}: {what}")
    unopened = [f"{session} ({what.rpartition(', ')[2]})" for session, what in failed if (n := study.UNOPENED.search(what)) and int(n[1]) < int(n[2])]
    say(f"In {len(unopened)} of them Android did not let an app open or begin its recording" + (f": {', '.join(unopened)}." if unopened else "."))
    said = [(name, p, named(p.heard, p.session)) for name, p in void if isinstance(p, Played)]
    say(f"\nTries void for their count alone: {len(void)}. What each way named in them, beside the table and in no number of it:")
    for name, p, got in said:
        otherwise = [f"{way}: {letters(got[way], p.recorders)}, foretold {shown(p.cell)[way]}" for way in WAYS if got[way] not in may_be(p.cell)[way]]
        say(f"- {name}: " + ("; ".join(otherwise) or "as foretold"))
    for name, why in ((name, p) for name, p in void if not isinstance(p, Played)):
        say(f"- {name}: cannot be named: {why}")
    if said:
        say("A wrong app was named in them by " + ", ".join(f"{way} {sum(bool(got[way] - p.recorders) for _, p, got in said)}" for way in WAYS) + f", of {len(said)}.")
    say(f"\nBeside the study's apps, which the phone's firewall keeps from every address but this computer's, the phone's own sent {sum(p.left[0] for p in played)} packets, "
        f"{sum(p.left[1] for p in played)} bytes, to others during these sessions.")
    if any(p.left[2] for p in played):
        say(f"The firewall refused {sum(p.left[2] for p in played)} packets of the lab's tool, in {sum(p.left[2] > 0 for p in played)} sessions: through it Datapavan asks its own name servers too. None got out.")
    say(f"\nGiven up: {len(given_up)}.")
    for session, why in given_up:
        say(f"- {session}: {why}")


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
    commands.add_parser("table").add_argument("set")
    args = parser.parse_args(argv)
    try:
        if args.command == "ways":
            for way in WAYS:
                print(way, ways_words(way), sep="\t")
        elif args.command == "predict":
            cells = cells_in(args.folder)
            print(markdown(together(cells, shown), {c.number: c.words for c in cells}))
            print("\nOpen, both outcomes named:")
            for (number, way), (_, why) in OPEN.items():
                print(f"- {number}, {way}: {why}")
        elif args.command == "check":
            print("session", "app", "counted", "sent", "within two seconds' traffic", sep="\t")
            for folder in args.session:
                p = load(folder)
                for app, (counted, said, least, most) in p.counted.items():
                    print(p.cell.session, app, counted, said, "yes" if least <= counted <= most else "NO", sep="\t")
        else:
            if os.path.realpath(HERE) != os.path.realpath(os.path.join(args.set, "frozen", "shapes")):
                raise NamingError(f"the table is made by the set's own copy: python3 -I {args.set}/frozen/shapes/naming.py table {args.set}")
            folders, given_up, failed = whole_study(args.set)
            tell([load(folder) for folder in folders], print, given_up, failed, voided(args.set))
    except (OSError, ValueError, KeyError) as e:
        print(f"naming.py: {type(e).__name__}: {e}", file=sys.stderr)
        return 1
    return 0


def ways_words(way):
    if way in MARKS:
        return "any byte" if not MARKS[way] else f"{MARKS[way]} bit/s"
    if way in EDGES:
        return f"within {EDGES[way][0]} s, {MARKS[EDGES[way][1]]} bit/s"
    return f"{MARKS[SHAPE_MARK]} bit/s, and {SHAPES[way]}" if way in SHAPES else "ADR 0060, decision 4"


if __name__ == "__main__":
    sys.exit(main())
