#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""What the study on the phone asks of a session once it is played (run.sh), its label, and the study's table beside study 1's.

    python3 -I lab/shapes/phone/study_phone.py label SESSION --by KEY=VALUE...   where the session in the folder stands and the peer's totals bear it out, writes its session.json and
                                                                           its line in the ledger beside it; else says why not, and ends 1
    python3 -I lab/shapes/phone/study_phone.py tell SESSIONS NAME WORDS    a line in the ledger of the folder SESSIONS
    python3 -I SET/frozen/shapes/phone/study_phone.py table SET --study STUDY    what each way named here, beside study 1's Android 11 (STUDY, the folder of its set); refused
                                                                           while a session is missing, but for a trial, and of any other copy than the set's own

**Whether a session stands** is said by study 1's `stands`, as it is, and what each way names by naming.py's `read` and `named`, as they are. `read` needs neither the firewall's counts
(left.txt), which a phone has not, nor the candidates: on a phone Advanced's lab build writes every other app as `other`, so how many they were is lost, and nothing is said of them.

**The second witness.** An emulator's capture stood beside each count of the engine's; a phone has none. The peer on this computer counts what reached it, by channel, without the greeting
and the marks (peer.py), and is held against what the app's log says was sent on that channel, never against the engine's count, which has more in it:
- datagrams: never more than were sent, nor more bytes; where fewer came, that is a loss on the air, and told; under nine in ten the try is void;
- a connection: the bytes that came, as they were before TLS, are those that were sent, to the last.

Totals say nothing on when a packet came. And a datagram that the engine missed and the air lost too is not seen by either. In no session are the two asked about anything else.

**A session's folder** is as study.py's head says it, without left.txt and with others.txt: "packets N", what the engine carried for other apps meanwhile. Its label, session.json:

    {"format": "study phone 1", "session", "cell", "android", "uids", "zero_ms", "heard", "by": as study.py has them,
     "came": {LETTER: {CHANNEL: [SENT, ITS BYTES, CAME, ITS BYTES]}}, "others": N, "files": [{"name", "sha256"}, ...]}
"""
import argparse
import json
import os
import re
import sys
from collections import Counter, defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]
import applog  # noqa: E402
import naming  # noqa: E402
import order  # noqa: E402
import scoring  # noqa: E402
import sets  # noqa: E402
import situations  # noqa: E402
import study  # noqa: E402
from naming import WAYS, letters  # noqa: E402
from study import StudyError  # noqa: E402

FORMAT = "study phone 1"
WITNESS = f"the peer {study.DIFFERS}"  # a try void for either count is one of those that end the study when three come running
LOST = "lost on the air"
LEAST_TENTHS = 9  # of ten datagrams sent, so many must come
DATAGRAMS = "u"
RECORD = "record"
ANOTHER = "another app of the phone"


# ---- The second witness.

def sent(log, plan):
    """{channel: (count, bytes)} of what the app's log says it handed to its sockets, its answers among it, and neither greeting nor marks."""
    out = {}
    for channel, size in [(plan.sends[i].channel, plan.sends[i].size) for _, i in log.sent] + [(channel, size) for _, channel, size in log.replies]:
        n, total = out.get(channel, (0, 0))
        out[channel] = (n + 1, total + size)
    return out


def came(text):
    """The same of what reached the peer, by its own word (peer.txt)."""
    return {words[1]: (int(words[2]), int(words[3])) for words in (line.split() for line in text.splitlines()) if words[:1] == ["received"]}


def witness(folder, cell):
    """{letter: {channel: [sent, its bytes, came, its bytes]}} of the apps of a session; raises StudyError where the two do not bear each other out."""
    out = {}
    for a in cell.apps:
        if not a.played:
            continue
        there = sent(applog.parse(study.text(folder, f"{a.letter}/app.log")), a.plan)
        here = came(study.text(folder, f"{a.letter}/peer.txt"))
        out[a.letter] = {channel: [*there.get(channel, (0, 0)), *here.get(channel, (0, 0))] for channel in sorted(there.keys() | here.keys())}
        for channel, (n, size, m, got) in out[a.letter].items():
            if channel != DATAGRAMS:
                if got != size:
                    raise StudyError(f"{WITNESS}: {a.letter}'s connection {channel} brought {got} bytes of {size}")
            elif m > n or got > size or m == n and got != size:
                raise StudyError(f"{WITNESS}: {m} datagrams of {got} bytes came of {a.letter}'s {n} of {size}")
            elif m * 10 < n * LEAST_TENTHS:
                raise StudyError(f"{a.letter}: {n - m} of its {n} datagrams, {(n - m) / n:.1%}, were {LOST}: at least {LEAST_TENTHS} in ten must come")
    return out


def withheld(folder):
    """How many lines of the observer's were of no shape that reads.py knows, and so are not kept: what they said nobody can say, and it may be what makes a session void."""
    return sum(int(line.split()[1]) for line in study.text(folder, "observer.txt").splitlines() if line.startswith("withheld "))


def judged(folder):
    if n := withheld(folder):
        raise StudyError(f"{n} lines of the observer's are of no known shape, and were not kept")
    stood = study.stands(folder)
    return stood, witness(folder, stood.cell)


# ---- Its label.

def label(folder, by):
    stood, totals = judged(folder)
    others = dict(line.split() for line in study.text(folder, "others.txt").splitlines())
    files = [{"name": os.path.relpath(path, folder), "sha256": study.digest(path)} for at, _, names in sorted(os.walk(folder)) for path in (os.path.join(at, name) for name in sorted(names))]
    made = {"format": FORMAT, "session": stood.cell.session, "cell": stood.cell.number, "android": stood.cell.android, "uids": stood.uids, "zero_ms": stood.zero, "heard": stood.heard,
            "by": {**dict.fromkeys(scoring.BY, "-"), **by}, "came": totals, "others": int(others["packets"]), "files": files}
    with open(os.path.join(folder, "session.json"), "x", encoding="utf-8") as f:
        json.dump(made, f, indent=1)
    return made


def load(folder):
    """(the played session as naming.py reads it, its label). Refused: one that does not stand, that the peer does not bear out, or whose files changed since."""
    p, name = naming.read(folder), os.path.basename(os.path.abspath(folder))
    with open(os.path.join(folder, "session.json"), encoding="utf-8") as f:
        made = json.load(f)
    files = {one["name"]: one["sha256"] for one in made.get("files", [])}
    if made.get("format") != FORMAT or made["session"] != p.cell.session or (made["heard"], made["zero_ms"]) != p.truth or made["came"] != witness(folder, p.cell) \
            or files != {one: study.digest(os.path.join(folder, one)) for one in files}:
        raise naming.NamingError(f"{name}: its files are not those it was labelled by")
    return p, made


# ---- The table.

def cells(played):
    """{situation: {way: [the apps it named, as a table shows them, of each session]}}."""
    out = defaultdict(lambda: defaultdict(list))
    for p in played:
        for way, apps in naming.named(p.heard, p.session).items():
            out[p.cell.number][way].append(letters(apps, p.recorders))
    return out


def counted(found):
    """What the sessions of a cell gave: one word where they agree, else each with how many of them."""
    many = Counter(found)
    return next(iter(many)) if len(many) == 1 else ", ".join(f"{what} {n}" for what, n in many.most_common()) or "none kept"


def verdict(here, there, due):
    """What is said of a cell of which `due` sessions were to be played here; nothing where it is "as on the emulators": all of them were kept, and every one here and every one there named
    the same apps. That asks for more than one outcome of naming.py's four: another wrong app in the place of one is not the same."""
    if not here or not there:
        return "none kept here" if not here else "none kept there"
    if len(here) < due:
        return f"only {len(here)} of {due} kept here"
    if len(set(here)) > 1:
        return "its sessions disagree here" + ("" if len(set(there)) == 1 else ", and there")
    if len(set(there)) > 1:
        return "its sessions disagree there"
    return "" if set(here) == set(there) else "another outcome"


def record_of(folder):
    """What Android's record and its list say of a session, by the observer's lines: its recordings, its timeline, and the record over time."""
    ops = study.record_rules()
    seen, timeline = ops.base.read_observer(os.path.join(folder, "observer.txt"))
    return ops, [s for s in seen if s["kind"] == "mic"], timeline


def openings(folder):
    """In words, for a try of situation 10, whole or void: which recording began first and by how much, by the logs and by Android's list; what Android's record had running when it was read at
    A's open, and when that was; what it left possible for A's recording by the rule of naming.py; and, where both had sound, for how long."""
    ops, seen, timeline = record_of(folder)
    cell, letter_of = situations.read(study.cell_file(folder)), {naming.PACKAGES[who]: letter for letter, who in (("A", "lab-a"), ("B", "lab-b"))}
    named = lambda apps: {letter_of.get(app, naming.PHONE) for app in apps}
    begun, listed, own, sound = {}, {}, {}, {}
    for a in cell.apps:
        log = applog.parse(study.text(folder, f"{a.letter}/app.log"))
        if log.recordings:
            first_one = log.recordings[0]
            begun[a.letter] = naming.wall(log)(first_one.begun)
            own[a.letter] = next((s for s in seen if int(s["key"]) == first_one.session), None)
            listed[a.letter] = own[a.letter] and own[a.letter]["start"]
            sound[a.letter] = sum(y - x for x, y in first_one.heard()) // 1000

    def first(times):
        if len(times) < 2 or None in times.values():
            return "not both there"
        (one, at), (_, after) = sorted(times.items(), key=lambda t: t[1])
        return f"{one} by {after - at:.0f} ms" if after != at else "both at once"

    said = [f"first by the logs: {first(begun)}", f"by Android's list: {first(listed)}"]
    both = [letter for letter, ms in sorted(sound.items()) if ms >= study.GLIMPSE_MS]
    if len(both) > 1:
        said.append("sound: " + ", ".join(f"{letter} {sound[letter] / 1000:.2f} s" for letter in both))
    record, session = ops.Record(timeline), own.get("A")
    edge = session and next((t for t in timeline if t["what"] == "sensor-ops-edge" and t.get("kind") == "mic" and t["at"] == session["start"] and t.get("read", "-").isdigit()), None)
    if not edge:
        return "; ".join([*said, "no reading of the record at A's open"])
    read = int(edge["read"])
    ran = ops.fit(record.at(naming.OP, read), lambda e: e["running"])
    said.append(f"at A's open the record, read {read - edge['at']} ms after it, had {edge.get('running')} running: {', '.join(sorted(named(ran))) or 'none by name'}")
    if session["end"] is not None:
        left = named(naming.by_the_record(session, record.at(naming.OP, session["end"] + ops.TOLERANCE_MS), (read, ran), int(cell.android)))
        said.append(f"it left {letters(left, set(both))} possible")
    return "; ".join(said)


def another(folder):
    """Whether an app that is none of the project's stood in Android's record as using the microphone: "before" the session's first recording, "meanwhile", or ""."""
    ops, seen, timeline = record_of(folder)
    start = min((s["start"] for s in seen), default=None)
    foreign = {c[2] for c in ops.Record(timeline).changes.get(naming.OP, []) if c[3] and c[3]["running"] and c[2].startswith("other") and (start is None or c[0] < start)}
    after = {c[2] for c in ops.Record(timeline).changes.get(naming.OP, []) if c[3] and c[3]["running"] and c[2].startswith("other")}
    return "before" if foreign else "meanwhile" if after else ""


def there(folder):
    """Study 1's sessions of Android 11 in the phone's situations: [(its folder, as naming.py loads it)]. Refused where one is missing."""
    facts, rows = sets.read(folder)
    want = [r.session for r in rows if r.condition[0] == order.API and int(r.name[1:]) in order.SITUATIONS]
    state = sets.became(folder, rows)
    lacks = [s for s in want if state[s][0] == "missing"]
    if facts["pool"] != "study" or not want or lacks:
        raise naming.NamingError(f"not study 1's set, or not all of its Android 11: {', '.join(lacks) or 'no sessions of it'}")
    return [(state[s][1], naming.load(state[s][1])) for s in want if state[s][0] == "kept"]


def tries(folder):
    """The folders of the tries that were not kept, by the session: a run puts them aside in broken/."""
    out = defaultdict(list)
    for run in order.runs(folder):
        at = os.path.join(run, "broken")
        for name in sorted(os.listdir(at)) if os.path.isdir(at) else ():
            if os.path.isdir(os.path.join(at, name)) and any(one.endswith(".cell") for one in os.listdir(os.path.join(at, name))):
                out[name.rpartition("-")[0]].append(os.path.join(at, name))
    return out


def which(folder, at):
    """How a try that was not kept is called: "c10-a30-2, number 3 of run 1"."""
    session, _, number = os.path.basename(at).rpartition("-")
    return f"{session}, number {number} of run {order.runs(folder).index(os.path.dirname(os.path.dirname(at))) + 1}"


def as_read(folder):
    """What a try that was not kept named, or why nobody can say."""
    try:
        p = naming.read(folder, counted=False)
        got, plan = naming.named(p.heard, p.session), naming.may_be(p.cell)
        other = [f"{way}: {letters(got[way], p.recorders)}, foretold {naming.shown(p.cell)[way]}" for way in WAYS if got[way] not in plan[way]]
        return "; ".join(other) or "as foretold"
    except (OSError, ValueError, KeyError) as e:
        return f"cannot be named: {e}"


def opened(folder):
    """The same of the openings of a try of situation 10: also of one in which both had sound, which no way can be asked about."""
    try:
        return openings(folder)
    except (OSError, ValueError, KeyError) as e:
        return f"its openings cannot be read: {type(e).__name__}"


def facts_of(folder, key):
    """Each run's word for a line of its run's facts (run.sh, `how`); None of a run that ended before it wrote any."""
    out = []
    for run in order.runs(folder):
        path = os.path.join(run, "how")
        lines = study.text(run, "how").splitlines() if os.path.exists(path) else []
        out.append(next((line.split("=", 1)[1] for line in lines if line.startswith(key + "=")), None))
    return out


def hours(folder):
    """[(when a run began, when it ended or None, how many lines its ledger has)], in UTC."""
    out = []
    for run in order.runs(folder):
        began = re.search(r"(\d{4})(\d\d)(\d\d)T(\d\d)(\d\d)", os.path.basename(run))
        ended = study.text(run, "ended").strip() if os.path.exists(os.path.join(run, "ended")) else None
        out.append(("{}-{}-{} {}:{}".format(*began.groups()) if began else os.path.basename(run), ended and ended[:16].replace("T", " "), len(scoring.ledger([os.path.join(run, "sessions", "x")]))))
    return out


def tell(folder, emulators, say):
    facts, rows = order.read(folder)
    state = order.became(folder, rows)
    kept = [(state[s][1], load(state[s][1])) for s, _ in rows if state[s][0] == "kept"]
    if facts["trial"] == "yes":
        say("**A trial of the runner, and no part of the study.**\n")
    here, over = cells([p for _, (p, _) in kept]), cells([p for _, p in emulators])
    words = {int(s[1:3]): situations.SITUATIONS[int(s[1:3])][0] for s, _ in rows}
    say(f"Each situation twice: what each way named on the phone ({facts['model']}, Android 11), and below it on study 1's emulators of Android 11. The recorder is A; an app in bold had no recording\n"
        f"with sound; **{naming.PHONE}** is {ANOTHER}. A number says how many of the sessions, where they differ.\n")
    say("| | Situation | Where | " + " | ".join(WAYS) + " |")
    say("|---" * (len(WAYS) + 3) + "|")
    for number in sorted(words):
        say(f"| {number} | {words[number]} | phone, {len(here[number][RECORD])} | " + " | ".join(counted(here[number][w]) for w in WAYS) + " |")
        say(f"| | | emulators, {len(over[number][RECORD])} | " + " | ".join(counted(over[number][w]) for w in WAYS) + " |")

    say("\n## Beside the emulators\n")
    due = Counter(int(s[1:3]) for s, _ in rows)
    said = {(number, way): verdict(here[number][way], over[number][way], due[number]) for number in sorted(words) for way in WAYS}
    say(f"Of {len(said)} cells, a situation by a way each, {sum(not v for v in said.values())} are as on the emulators: every session here and there named the same apps.")
    for (number, way), v in said.items():
        if v:
            say(f"- {number}, {way}: {v}: {counted(here[number][way])} here, {counted(over[number][way])} there")

    say("\n## Beside what the plans foretold\n")
    odd = []
    for _, (p, _) in kept:
        got, plan = naming.named(p.heard, p.session), naming.may_be(p.cell)
        odd += [f"- {p.cell.session}, {way}: {letters(got[way], p.recorders)}, foretold {naming.shown(p.cell)[way]}" for way in WAYS if got[way] not in plan[way]]
    say(f"What the plans foretold did not come out {len(odd)} times:" if odd else "Everything came out as the plans foretold.")
    for line in odd:
        say(line)
    differ = {int(line[3:5]) for line in odd}
    say(f"Of {len(words)} situations, {sum(number not in differ and bool(here[number][RECORD]) for number in words)} came out as foretold in every session kept and every way.")
    say(f"In {sum('**B' in what for what in here[order.TEN][RECORD])} of {len(here[order.TEN][RECORD])} sessions of situation {order.TEN} kept, Android's record left the silenced app possible.")

    say(f"\n## Each session of situation {order.TEN}\n")
    for at, (p, _) in kept:
        if p.cell.number == order.TEN:
            say(f"- {p.cell.session}: {openings(at)}")
    aside = tries(folder)
    for at in (at for session in sorted(aside) if int(session[1:3]) == order.TEN for at in aside[session]):
        say(f"- not kept, {which(folder, at)}: {opened(at)}")
    say("On study 1's emulators of Android 11:")
    for at, p in emulators:
        if p.cell.number == order.TEN:
            say(f"- {p.cell.session}: {openings(at)}")

    say("\n## The instrument\n\nWhat the engine counted of each app within the session's time against what the app sent in it, in bytes; and all that it sent in the session against what reached the peer.\n")
    say("| Session | App | counted | sent | within two seconds' traffic | datagrams: sent, came | connections: bytes sent, came |\n|---|---|---|---|---|---|---|")
    off = []
    for _, (p, made) in kept:
        for letter, (n, size, least, most) in p.counted.items():
            within = least <= n <= most
            off += [] if within else [p.cell.session]
            streams = [f"{channel} {v[1]}, {v[3]}" for channel, v in made["came"][letter].items() if channel != DATAGRAMS]
            air = made["came"][letter].get(DATAGRAMS)
            say(f"| {p.cell.session} | {letter} | {n} | {size} | {'yes' if within else '**no**'} | {f'{air[0]}, {air[2]}' if air else '–'} | {'; '.join(streams) or '–'} |")
    say(f"\nCounts further from what was sent than two seconds' traffic: {len(off)}" + (f", in {', '.join(off)}." if off else "."))

    say("\n## What else was there\n")
    foreign = [(p.cell.session, when) for at, (p, _) in kept if (when := another(at))]
    say(f"{ANOTHER[0].upper()}{ANOTHER[1:]} stood in Android's record as using the microphone in {len(foreign)} sessions" + ("." if not foreign else ": " + ", ".join(
        f"{s} ({'before it began' if when == 'before' else 'only meanwhile'})" for s, when in foreign) + ".")
        + f" The way by the record named one in {sum(naming.PHONE in what for found in here.values() for what in found[RECORD])}.")
    air = [(p.cell.session, letter, *made["came"][letter][DATAGRAMS]) for _, (p, made) in kept for letter in made["came"] if DATAGRAMS in made["came"][letter]]
    lost = [(session, letter, n, n - m) for session, letter, n, _, m, _ in air if m < n]
    say(f"Of {sum(n for _, _, n, *_ in air)} datagrams sent in the sessions kept, {sum(k for *_, k in lost)} were {LOST}, in {len({s for s, *_ in lost})} sessions" + ("." if not lost else ": " + ", ".join(
        f"{s} {letter} {k} of {n}" for s, letter, n, k in lost) + "."))
    others = [(p.cell.session, made["others"]) for _, (p, made) in kept]
    say(f"The engine carried {sum(n for _, n in others)} packets of the phone's other apps meanwhile" + (f", from {min(n for _, n in others)} to {max(n for _, n in others)} a session." if others else "."))
    say("The ways that count bytes are read before the air: they say nothing on Wi-Fi.")

    lines = order.told(folder)
    void = [(s, what) for _, s, what in lines if not scoring.is_kept(what) and not order.no_try(what)]
    broken = [(s, what) for _, s, what in lines if order.no_try(what)]
    given = [(s, state[s][1]) for s, _ in rows if state[s][0] == "given up"]
    say(f"\n## Sessions\n\nKept {len(kept)} of {len(rows)}; {len(void)} tries void; {len(broken)} broken off for no fault of theirs, and no tries; given up {len(given)}.")
    few = [number for number in sorted(words) if len(here[number][RECORD]) < 2]
    if few:
        say(f"With fewer than two kept, and so not shown to repeat: {', '.join(map(str, few))}.")
    for session, what in void:
        say(f"- void, {session}: {what}")
    for session in sorted(aside):
        for at in aside[session]:
            if any(s == session for s, _ in void):
                say(f"  - what was named in {which(folder, at)}, in no number above: {as_read(at)}")
    for session, what in broken:
        say(f"- {session}: {what}")
    for session, why in given:
        say(f"- given up, {session}: {why}")
    say("\nThe hours, in UTC: " + ("; ".join(f"{began} to {ended or 'no end that was told'}, {n} tries told" for began, ended, n in hours(folder)) or "no run") + ".")
    rooms = Counter(facts_of(folder, "ROOM"))
    say("The room, by the maintainer's word before each run: " + (", ".join(f"{room or 'no word kept'} in {n}" for room, n in rooms.items()) or "no run") + ".")
    path = os.path.join(folder, "deviations.txt")
    if os.path.exists(os.path.join(folder, "answer.txt")):
        say("What the phone refused at some time: " + "; ".join(study.text(folder, "answer.txt").strip().splitlines()) + ".")
    say("Study 1's outcome was known before any of these sessions was played. Not told apart here from the maker's hand: the processor, the package's name, another build of the recorder, Wi-Fi,\n"
        "what else ran on the phone, and what One UI does to services behind.")
    say("Deviations: " + (study.text(folder, "deviations.txt").strip() if os.path.exists(path) else "none was written down (deviations.txt in the set's folder)."))


def main(argv=None):
    parser = argparse.ArgumentParser(prog="study_phone.py", description="The microphone's study on one phone (lab/shapes/phone/README.md).")
    commands = parser.add_subparsers(dest="command", required=True)
    p = commands.add_parser("label")
    p.add_argument("session")
    p.add_argument("--by", action="append", default=[])
    p = commands.add_parser("tell")
    p.add_argument("sessions")
    p.add_argument("name")
    p.add_argument("words", nargs="+")
    p = commands.add_parser("table")
    p.add_argument("set")
    p.add_argument("--study", required=True)
    args = parser.parse_args(argv)
    try:
        if args.command == "label":
            at, name = os.path.split(os.path.abspath(args.session))
            label(args.session, dict(one.split("=", 1) for one in args.by))
            study.tell(at, name, "whole")
        elif args.command == "tell":
            study.tell(args.sessions, args.name, " ".join(args.words))
        else:
            if os.path.realpath(HERE) != os.path.realpath(os.path.join(args.set, "frozen", "shapes", "phone")):
                raise naming.NamingError(f"the table is made by the set's own copy: python3 -I {args.set}/frozen/shapes/phone/study_phone.py table {args.set} --study {args.study}")
            facts, rows = order.read(args.set)
            missing = [s for s, what in order.became(args.set, rows).items() if what[0] == "missing"]
            if missing and facts["trial"] != "yes":
                raise naming.NamingError(f"no table before the last session is in; missing: {', '.join(missing[:5])}" + (f" and {len(missing) - 5} more" if len(missing) > 5 else ""))
            tell(args.set, there(args.study), print)
    except (OSError, ValueError, KeyError) as e:
        print(f"{e}" if isinstance(e, StudyError | applog.LogError) else f"{type(e).__name__}: {e}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
