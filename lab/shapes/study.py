#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""What the microphone's study asks of a session once it is played (record.sh, study.sh): whether it stands, by the apps' own logs, the engine's
trace and Android's list of recordings; and that the emulator hears nothing meanwhile. It names no app by any rule: naming.py does, once all are in.

**Whether a session stands is said by one function, `stands`,** which the runner asks after each session and naming.py asks again before its table: what the
table would refuse is played again the same night, and not found out once nothing can be. What makes a session void is all in it and in what it calls.

    python3 -I lab/shapes/study.py silence PID                     ends 0 where nothing of the emulator with this process records on this
                                                                   computer, 1 where something does, 2 where that cannot be asked
    python3 -I lab/shapes/study.py button LABEL                    "X Y", the middle of the button with this label in the screen's list on the standard
                                                                   input (uiautomator's); ends 1 where there is none
    python3 -I lab/shapes/study.py judge SESSION                   ends 0 where the session in the folder stands; else says why not
    python3 -I lab/shapes/study.py label SESSION --by KEY=VALUE... writes its session.json, and its line in the ledger beside it
    python3 -I lab/shapes/study.py beside SESSION... --capture FILE --port LETTER=PORT...
                                                                   sets each app's traffic beside the run's capture (beside.py)
    python3 -I lab/shapes/study.py tell SESSIONS NAME WORDS        a line in the ledger of the folder SESSIONS
    python3 -I lab/shapes/study.py close SESSIONS PLANNED WORDS    "not played: WORDS" for each session planned that has no line; prints how many are whole

**A session's folder** NAME/ has its files of situations.py (NAME.cell, NAME.A.plan ...), and what came of it:

    uids.txt        LETTER UID, a line for each app of the session, by Android
    A/, B/          of each app that played its plan: app.log, as applog.py has it, with its recordings
    engine-0.bin    the engine's packet trace of all these UIDs together (tracefile.py)
    observer.txt    the network part's observer: Android's list of recordings, its record of use, the candidates
    zero.txt        the plans' zero on the phone's wall clock in ms, where no app of the lab's played
    left.txt        what other apps of the phone's sent elsewhere meanwhile, by the phone's firewall: "packets N", "bytes N"; and "tool N", the tool's
                    own packets for elsewhere, which it refused
    session.json    {"format": "study 1", "session", "cell", "android", "uids": {LETTER: UID}, "zero_ms", "heard": {LETTER: [[FROM_MS, TO_MS], ...]},
                    "by": {...}, "left": {"packets", "bytes", "tool"}, "beside": ..., "files": [{"name", "sha256"}, ...]}

`heard` is the truth of who recorded: where Android itself said that it gave the app's recording sound, in ms of the phone's wall clock. For the lab's
app that is its own recording's flag; for another program, Android's list, where only that program may record. Never the samples: on an
emulator they are nought, or a tone that Android makes, whatever is given.
"""
import argparse
import functools
import hashlib
import importlib.util
import json
import os
import re
import statistics
import subprocess
import sys
from dataclasses import dataclass

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import applog  # noqa: E402
import beside  # noqa: E402
import capture  # noqa: E402
import scoring  # noqa: E402
import situations  # noqa: E402
import tracefile  # noqa: E402

UNLISTED = scoring.UNLISTED
DIFFERS = "counted otherwise than sent"
OTHERWISE = "in Android's list otherwise than in its log"  # there, and so no finding that the list lacks it
NOTHING = "nothing to compare"  # beside the capture: a session in which no app of the lab's sent straight on
APART_MS = 500  # how far the zeros of two apps of one session may be apart
JOIN_MS = 2000  # stretches with sound less than this apart are one session
GLIMPSE_MS = 300  # sound that a recording had for less in all is none: of two that begin together the first has the microphone until the other is there
NEAR_S, BASE_S, LEAST_BASE_S = (5, 30), 30, 29  # the edges asked about; how long the quiet beyond them is looked at, and how much of that must have been counted
SWITCH_MS = 2000  # how soon after the phone's switch for every microphone its silence must be there
UNOPENED = re.compile(r"\b(\d+) recordings of the plan's (\d+), \S")  # applog.check: Android gave the app no recorder, or did not let it begin
PLAYING = 0.9  # of a session's seconds, those in which a program that no log tells of must have sent something: else it was not in play


class StudyError(ValueError):
    """A session that is not whole."""


# ---- Silence.

def family(pid, proc="/proc"):
    """The process and all that came of it."""
    parents = {}
    for name in os.listdir(proc):
        if name.isdigit():
            try:
                with open(f"{proc}/{name}/stat", encoding="utf-8", errors="replace") as f:
                    parents[int(name)] = int(f.read().rpartition(")")[2].split()[1])
            except (OSError, ValueError, IndexError):
                continue
    out, more = set(), {pid}
    while more:
        out |= more
        more = {child for child, parent in parents.items() if parent in more} - out
    return out


def loud(pid, proc="/proc", asked=None):
    """What of the emulator `pid` listens on this computer, in words, or None. Raises OSError where the sound server does not answer: a silence that
    nobody can see is none."""
    mine = family(pid, proc)
    for one in sorted(mine):
        try:
            with open(f"{proc}/{one}/cmdline", "rb") as f:
                words = f.read().split(b"\0")
            files = os.listdir(f"{proc}/{one}/fd")
        except OSError:
            if one == pid:
                raise
            continue
        if any(b"allow-host-audio" in w for w in words):
            return "the emulator's command has -allow-host-audio"
        for fd in files:
            try:
                to = os.readlink(f"{proc}/{one}/fd/{fd}")
            except OSError:
                continue
            if to.startswith("/dev/snd"):
                return f"the emulator has {to} open"
    if asked is None:
        done = subprocess.run(["pactl", "-f", "json", "list", "source-outputs"], capture_output=True, text=True, timeout=10, stdin=subprocess.DEVNULL)
        if done.returncode:
            raise OSError(f"the sound server does not answer: {done.stderr.strip()[:80]}")
        asked = done.stdout
    for stream in json.loads(asked or "[]"):
        of = stream.get("properties", {})
        by, name = str(of.get("application.process.id", "")), f"{of.get('application.process.binary', '')} {of.get('application.name', '')}"
        # A stream that says no process of its own counts where its name is an emulator's: another lane's too, since nobody can tell them apart.
        if by.isdigit() and int(by) in mine or not by.isdigit() and re.search("qemu|emulator", name, re.IGNORECASE):
            return "a stream of the emulator's records on this computer"
    return None


# ---- The screen.

def button(screen, label):
    """The middle of the one button with this label in uiautomator's list of the screen, or None: also where the phone gave no list, as it does while a screen still moves."""
    import xml.etree.ElementTree as tree

    try:
        nodes = list(tree.fromstring(screen).iter("node"))
    except tree.ParseError:
        return None
    found = [node.get("bounds", "") for node in nodes
             if node.get("text", "").casefold() == label.casefold() and node.get("class", "").endswith("Button") and node.get("enabled") == "true"]
    spots = [re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", one) for one in found]
    if len(spots) != 1 or not spots[0]:
        return None
    x1, y1, x2, y2 = map(int, spots[0].groups())
    return (x1 + x2) // 2, (y1 + y2) // 2


# ---- A session.

def listed(text):
    """Android's list of recordings as the observer kept it: [(audio session, from, to or None, [(at, silenced)])], ms of the phone's wall clock."""
    out = []
    for line in text.splitlines():
        if line.startswith("sensor-session ") and " kind=mic " in line:
            of = dict(part.split("=", 1) for part in line.split()[1:] if "=" in part)
            word = {"true": True, "false": False}
            out.append((int(of["key"]), int(of["start"]), None if of["end"] == "open" else int(of["end"]),
                        [(int(at), word.get(silent)) for at, silent in (one.split(":") for one in of["silenced"].split("|"))]))
    return out


def sounding(one):
    """[(from, to)] where Android's list says that a recording was given sound."""
    _, _, end, silenced = one
    ends = [at for at, _ in silenced[1:]] + [end]
    return [(at, until) for (at, silent), until in zip(silenced, ends) if silent is False]


def text(folder, name):
    with open(os.path.join(folder, name), encoding="utf-8", errors="replace") as f:
        return f.read()


@functools.cache
def record_rules():
    """lab/sensor-log's reading of the observer's lines, and its rule for Android's record of use."""
    spec = importlib.util.spec_from_file_location("check_ops", os.path.join(HERE, "..", "sensor-log", "check_ops.py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def sessions(stretches):
    """The sessions of these stretches with sound, whoever recorded, as (from, to) in ms."""
    out = []
    for a, b in sorted((a, b) for a, b in stretches if b > a):
        if out and a - out[-1][1] < JOIN_MS:
            out[-1][1] = max(out[-1][1], b)
        else:
            out.append([a, b])
    return [tuple(s) for s in out]


def sound(one):
    """Whether one of the observer's sessions had sound, for more than a glimpse."""
    return sum(b - a for a, b in record_rules().audible(one)) >= GLIMPSE_MS


def shared(stretches, session):
    return sum(max(0, min(b, session[1]) - max(a, session[0])) for a, b in stretches)


def quiet(session, span, near_s):
    """The two stretches of quiet that the edges `near_s` seconds beyond a session are held against, before it and after it. Of `span`, the time in which
    packets were counted, no more is looked at than there is; refused where that is less than LEAST_BASE_S."""
    (a, b), near, base = session, near_s * 1000, BASE_S * 1000
    out = (max(span[0], a - near - base), a - near), (b + near, min(span[1], b + near + base))
    for x, y in out:
        if y - x < LEAST_BASE_S * 1000:
            raise StudyError(f"{(y - x) / 1000:.1f} s counted where the edges of {near_s} s look for quiet: at least {LEAST_BASE_S}")
    return out


def cell_file(folder):
    """The session's .cell file: a try that was put aside has a folder of another name."""
    found = [name for name in os.listdir(folder) if name.endswith(".cell")]
    if len(found) != 1:
        raise StudyError(f"{len(found)} sessions in one folder")
    return os.path.join(folder, found[0])


def uids(folder):
    return {letter: int(uid) for letter, uid in (line.split() for line in text(folder, "uids.txt").splitlines())}


@dataclass
class Stood:
    """A session that stands: its cell, its plans' zero in ms, who heard what, its trace, each app's UID; the observer's recordings and timeline; and its one
    session, (from, to) in ms, with the apps that recorded with sound in it."""

    cell: situations.Cell
    zero: int
    heard: dict
    trace: tracefile.Trace
    uids: dict
    seen: list
    timeline: list
    session: tuple
    recorders: set

    @property
    def span(self):
        """The time in which packets were counted."""
        return self.trace.wall_start, self.zero + self.cell.seconds * 1000


def stands(folder, counted=True):
    """The session in the folder, where it stands; raises StudyError with why it is void. `counted=False`: what the engine counted otherwise than the apps sent
    is let pass, for a try that is void for that alone."""
    cell, zero, heard = judged(folder, counted)
    of, trace = uids(folder), tracefile.read([os.path.join(folder, "engine-0.bin")])
    seen, timeline = record_rules().base.read_observer(os.path.join(folder, "observer.txt"))
    seen = [s for s in seen if s["kind"] == "mic"]
    if any(not isinstance(e, tracefile.Packet) for e in trace.events):
        raise StudyError("the engine or the clock began afresh")
    if any(s["end"] is None for s in seen):
        raise StudyError("a recording still open when the observer was read")
    logged = {r.session for a in cell.apps if a.played for r in applog.parse(text(folder, f"{a.letter}/app.log")).recordings}
    if all(a.played for a in cell.apps if a.sound != "-") and any(sound(s) for s in seen if int(s["key"]) not in logged):
        raise StudyError("an app of the phone's own recorded meanwhile")
    # Of another program's recording Android's list is all there is, and it names no app: one more than the plan's may be anybody's.
    due = sum(len(a.plan.records) for a in cell.apps if not a.played and a.sound == "sound")
    if due and sum(sound(s) for s in seen if int(s["key"]) not in logged) > due:
        raise StudyError("a recording more than the program's own: whose it is nobody can say")
    grants = [t for t in timeline if t["what"] == "sensor-ops-grant"]
    if not grants or grants[-1].get("granted") != "true":
        raise StudyError("without the grant Android's record says nothing")
    found = sessions(x for s in seen if sound(s) for x in record_rules().audible(s))
    if len(found) != 1:
        raise StudyError(f"{len(found)} sessions in Android's list, not one")
    recorders = {letter for letter, stretches in heard.items() if shared(stretches, found[0]) >= GLIMPSE_MS}
    if len(recorders) != 1:
        raise StudyError(f"{len(recorders)} apps recorded with sound: every situation has one ({who_sounded(folder, cell, heard, found[0])})")
    if recorders != {a.letter for a in cell.apps if a.sound == "sound"}:
        raise StudyError(f"Android gave the sound to {min(recorders)}, not to the plan's recorder ({who_sounded(folder, cell, heard, found[0])})")
    out = Stood(cell, zero, heard, trace, of, seen, timeline, found[0], recorders)
    # One made short, to try a runner (situations.py --short), has no such quiet; no table takes it, since named() asks again.
    for near_s in NEAR_S if cell.seconds >= situations.length(cell.number)[2] else ():
        quiet(out.session, out.span, near_s)
    for us, what in cell.acts:
        off = zero + us // 1000
        if what == "mic-off" and not off - 500 <= out.session[1] <= off + SWITCH_MS:
            raise StudyError(f"the switch for every microphone silenced none within {SWITCH_MS // 1000} s")
    for a in cell.apps:
        if not a.played and playing(trace, of[a.letter], out.session) < PLAYING:
            raise StudyError(f"{a.who} was not in play: it sent in {playing(trace, of[a.letter], out.session):.0%} of the session's seconds")
    return out


def who_sounded(folder, cell, heard, session):
    """How long each app of a session had sound and, of the lab's, how late after its plan it asked for its first recording: what somebody has to know who reads
    that two had some. The one that asks first has the microphone alone until the other's turn comes."""
    out = []
    for a in cell.apps:
        if a.sound == "-":
            continue
        words = f"{a.letter} {shared(heard[a.letter], session) / 1000:.2f} s"
        first = applog.parse(text(folder, f"{a.letter}/app.log")).recordings[0].asked if a.played else None
        out.append(words + (f", asked {(first - a.plan.records[0][0]) / 1000:.0f} ms late" if first is not None else ""))
    return "; ".join(sorted(out))


def playing(trace, uid, session):
    """The share of a stretch's whole seconds in which the app sent something."""
    a, n = session[0], (session[1] - session[0]) // 1000
    return len({(e.wall - a) // 1000 for e in trace.events if isinstance(e, tracefile.Packet) and e.uid == uid and not e.down and e.payload and a <= e.wall < a + n * 1000}) / max(1, n)


def judged(folder, counted=True):
    """(the session, its zero in ms, who heard what) by the apps' logs and Android's list; raises StudyError with why it is not whole. `stands` asks the rest."""
    cell = situations.read(cell_file(folder))
    of, trace, kept = uids(folder), tracefile.read([os.path.join(folder, "engine-0.bin")]), text(folder, "observer.txt")
    # A list that did not come, or not to its end, is a fault of the tool's and no word of Android's.
    if not all(re.search(rf"^{word} ", kept, re.MULTILINE) for word in ("sensor-recordings", "sensor-ops-stats")):
        raise StudyError("the observer's list did not come whole")
    android = listed(kept)
    if trace.dropped:
        raise StudyError(f"its trace dropped {trace.dropped} packets")
    if set(of) != {a.letter for a in cell.apps}:
        raise StudyError("not every app has its UID")
    logs, zeros, heard, known = {}, [], {}, set()
    for a in cell.apps:
        if a.played:
            logs[a.letter] = log = applog.parse(text(folder, f"{a.letter}/app.log"))
            applog.check(log, a.plan)
            zeros.append(log.clocks[0][0])
            known |= {r.session for r in log.recordings}
            sent_as_counted(a, log, trace, of[a.letter], counted)
    if zeros and max(zeros) - min(zeros) > APART_MS:
        raise StudyError(f"its apps began {max(zeros) - min(zeros)} ms apart")
    zero = int(statistics.median_low(zeros)) if zeros else int(text(folder, "zero.txt"))
    for a in cell.apps:
        if a.sound == "-":
            continue
        if a.played:
            log = logs[a.letter]
            ms = lambda us: log.clocks[0][0] + us // 1000
            heard[a.letter] = [[ms(x), ms(y)] for r in log.recordings for x, y in r.heard()]
            # One that Android silences may be missing from its list, by its version: that is something to be told, and no fault of the session.
            for r in log.recordings if a.sound == "sound" else ():
                same = [one for one in android if one[0] == r.session]
                if not same:
                    raise StudyError(f"a recording of {a.letter} is {UNLISTED}")
                if any(end is None for _, _, end, _ in same):
                    raise StudyError(f"a recording of {a.letter} was still open when the observer was read")
                if not any(max(abs(begun - ms(r.begun)), abs(end - ms(r.closed))) <= applog.RECORD_US // 1000 for _, begun, end, _ in same):
                    raise StudyError(f"a recording of {a.letter} is {OTHERWISE}: it begins {same[0][1] - ms(r.begun)} ms after it there, and ends {same[0][2] - ms(r.closed)} ms after")
        else:
            others = [one for one in android if one[0] not in known and one[2] is not None]
            heard[a.letter] = [list(span) for one in others for span in sounding(one)]
            due, had = sum(lasts for _, lasts in a.plan.records) // 1000, sum(y - x for x, y in heard[a.letter])
            if had < due * 0.9:
                # It records for as long as it sends. One that did neither did not play; Android's list lacks one that sent.
                planned = [(zero + us // 1000, zero + (us + lasts) // 1000) for us, lasts in a.plan.records]
                sent = min(playing(trace, of[a.letter], span) for span in planned)
                raise StudyError(f"a recording of {a.letter} is {UNLISTED}" if all(one[0] in known for one in android) and sent >= PLAYING / 2 else
                                 f"{a.who} recorded {had / 1000:.0f} s of {due // 1000}, and sent in {sent:.0%} of them")
    return cell, zero, heard


def sent_as_counted(a, log, trace, uid, counted=True):
    """Refuses an app whose traffic the engine counted otherwise than its log has it, by more than two seconds of it; or that did not send its plan."""
    due = len(log.sent) + len(log.late) + len(log.failed)
    left = len(log.late) + len(log.failed) + log.refused
    if left * 100 > due + log.refused:
        raise StudyError(f"{a.letter} left out {left} of {due} sends")
    if not counted:
        return
    fit = applog.match(log, a.plan, trace, uid)
    if fit.problems:
        raise StudyError(f"{a.letter} was {DIFFERS}: {'; '.join(fit.problems)}")
    datagrams = applog.datagrams_of(log, a.plan)
    each = len(datagrams) / len({us // 1_000_000 for us, _ in datagrams})  # a second, of those in which it sent
    if fit.uncounted > max(1, 2 * each):
        raise StudyError(f"{a.letter} was {DIFFERS}: {fit.uncounted} of its datagrams are not in the trace")


def digest(path):
    with open(path, "rb") as f:
        return hashlib.sha256(f.read()).hexdigest()


def label(folder, by):
    stood = stands(folder)
    cell, zero, heard = stood.cell, stood.zero, stood.heard
    left = dict(line.split() for line in text(folder, "left.txt").splitlines())
    files = []
    for at, _, names in sorted(os.walk(folder)):
        for name in sorted(names):
            path = os.path.join(at, name)
            files.append({"name": os.path.relpath(path, folder), "sha256": digest(path)})
    made = {"format": "study 1", "session": cell.session, "cell": cell.number, "android": cell.android, "uids": uids(folder), "zero_ms": zero, "heard": heard,
            "by": {**dict.fromkeys(scoring.BY, "-"), **by}, "left": {k: int(left[k]) for k in ("packets", "bytes", "tool")}, "beside": None, "files": files}
    with open(os.path.join(folder, "session.json"), "x", encoding="utf-8") as f:
        json.dump(made, f, indent=1)
    return made


def compared(folder, words):
    path = os.path.join(folder, "session.json")
    with open(path, encoding="utf-8") as f:
        made = json.load(f)
    made["beside"] = words
    with open(path + ".new", "w", encoding="utf-8") as f:
        json.dump(made, f, indent=1)
    os.replace(path + ".new", path)


def tell(sessions, name, words):
    scoring.write_ledger(os.path.join(sessions, name), name, name.split("-")[0], "study", words)


def set_beside(args):
    """A line a session: the last word on each app of the lab's that sent straight on, "same" where all agree, or NOTHING where there is none. Through the tool
    its own connections stand between the two, and are not compared. Any other word makes the session void, that it cannot be compared too: so it is where a
    packet left that the engine did not count."""
    with open(args.capture, "rb") as f:
        blob = f.read()
    ports = dict(one.split("=", 1) for one in args.port)
    for folder in args.session:
        cell = situations.read(cell_file(folder))
        said, of, some = [], uids(folder), False
        for a in cell.apps:
            if not a.played or cell.via != "direct":
                continue
            some = True
            try:
                log = applog.parse(text(folder, f"{a.letter}/app.log"))
                got = beside.compare(tracefile.read([os.path.join(folder, "engine-0.bin")]), log, a.plan, of[a.letter], capture.trace(blob, int(ports[a.letter]), of[a.letter]))
                said += [f"{a.letter}: {why}" for why in got.why]
            except (OSError, ValueError) as e:
                said.append(f"{a.letter}: {scoring.NOT_COMPARED}: {e}")
        words = " ".join("; ".join(said).split()) or ("same" if some else NOTHING)
        compared(folder, words)
        if said:
            tell(os.path.dirname(os.path.abspath(folder)), cell.session, f"void: the engine's count is not the capture's: {words}")
        print(cell.session, words, sep="\t")


def main(argv=None):
    parser = argparse.ArgumentParser(prog="study.py", description="The sessions of the microphone's study (lab/shapes/README.md).")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("silence").add_argument("pid", type=int)
    commands.add_parser("button").add_argument("label")
    commands.add_parser("judge").add_argument("session")
    p = commands.add_parser("label")
    p.add_argument("session")
    p.add_argument("--by", action="append", default=[])
    p = commands.add_parser("beside")
    p.add_argument("session", nargs="+")
    p.add_argument("--capture", required=True)
    p.add_argument("--port", action="append", default=[])
    for name, other in (("tell", "name"), ("close", "planned")):
        p = commands.add_parser(name)
        p.add_argument("sessions")
        p.add_argument(other)
        p.add_argument("words", nargs="+")
    args = parser.parse_args(argv)
    if args.command == "silence":
        try:
            words = loud(args.pid)
        except (OSError, ValueError, subprocess.SubprocessError) as e:
            print(f"what listens on this computer cannot be asked: {e}")
            return 2
        if words:
            print(words)
        return int(bool(words))
    try:
        if args.command == "button":
            at = button(sys.stdin.read(), args.label)
            print(*(at or ()))
            return int(at is None)
        if args.command == "judge":
            stands(args.session)
        elif args.command == "label":
            at, name = os.path.split(os.path.abspath(args.session))
            try:
                label(args.session, dict(one.split("=", 1) for one in args.by))
            except (OSError, ValueError) as e:
                tell(at, name, f"no label: {e}")
                raise
            tell(at, name, "whole")
            print(f"{name}: whole")
        elif args.command == "beside":
            set_beside(args)
        elif args.command == "tell":
            tell(args.sessions, args.name, " ".join(args.words))
        else:
            last = {name: what for _, name, _, _, what in scoring.ledger([os.path.join(args.sessions, "x")])}
            for line in text(".", args.planned).splitlines():
                if line.split("\t")[0] not in last:
                    tell(args.sessions, line.split("\t")[0], "not played: " + " ".join(args.words))
            print(sum(1 for what in last.values() if what == "whole"))
    except (OSError, ValueError, KeyError, SyntaxError) as e:
        print(f"{e}" if isinstance(e, StudyError | applog.LogError) else f"{type(e).__name__}: {e}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
