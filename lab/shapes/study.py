#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""What the microphone's study asks of a session once it is played (record.sh, study.sh): whether it is whole, by the apps' own logs, the engine's
trace and Android's list of recordings; and that the emulator hears nothing meanwhile. It names no app by any rule: naming.py does, once all are in.

    python3 -I lab/shapes/study.py silence PID                     ends 0 where nothing of the emulator with this process records on this
                                                                   computer, 1 where something does, 2 where that cannot be asked
    python3 -I lab/shapes/study.py judge SESSION                   ends 0 where the session in the folder is whole; else says why not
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
    session.json    {"format": "study 1", "session", "cell", "android", "uids": {LETTER: UID}, "zero_ms", "heard": {LETTER: [[FROM_MS, TO_MS], ...]},
                    "by": {...}, "beside": ..., "files": [{"name", "sha256"}, ...]}

`heard` is the truth of who recorded: where Android itself said that it gave the app's recording sound, in ms of the phone's wall clock. For the lab's
app that is its own recording's flag; for another program, Android's list, where only that program may record. Never the samples: on an
emulator they are nought, or a tone that Android makes, whatever is given.
"""
import argparse
import hashlib
import json
import os
import re
import statistics
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import applog  # noqa: E402
import beside  # noqa: E402
import capture  # noqa: E402
import scoring  # noqa: E402
import situations  # noqa: E402
import tracefile  # noqa: E402

# In the words of a try that failed, for sets.py: two of them end a situation.
UNLISTED = "not in Android's list of recordings"
DIFFERS = "counted otherwise than sent"
APART_MS = 500  # how far the zeros of two apps of one session may be apart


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


def uids(folder):
    return {letter: int(uid) for letter, uid in (line.split() for line in text(folder, "uids.txt").splitlines())}


def judged(folder):
    """(the session, its zero in ms, who heard what); raises StudyError with why it is not whole."""
    cell = situations.read(os.path.join(folder, os.path.basename(os.path.abspath(folder)) + ".cell"))
    of, trace, android = uids(folder), tracefile.read([os.path.join(folder, "engine-0.bin")]), listed(text(folder, "observer.txt"))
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
            sent_as_counted(a, log, trace, of[a.letter])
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
                near = [one for one in android if one[0] == r.session and one[2] is not None and abs(one[1] - ms(r.begun)) <= applog.RECORD_US // 1000 and abs(one[2] - ms(r.closed)) <= applog.RECORD_US // 1000]
                if not near:
                    raise StudyError(f"a recording of {a.letter} is {UNLISTED}")
        else:
            others = [one for one in android if one[0] not in known and one[2] is not None]
            heard[a.letter] = [list(span) for one in others for span in sounding(one)]
            due = sum(lasts for _, lasts in a.plan.records) // 1000
            if sum(y - x for x, y in heard[a.letter]) < due * 0.9:
                raise StudyError(f"a recording of {a.letter} is {UNLISTED}, or was cut")
    return cell, zero, heard


def sent_as_counted(a, log, trace, uid):
    """Refuses an app whose traffic the engine counted otherwise than its log has it, by more than two seconds of it; or that did not send its plan."""
    due = len(log.sent) + len(log.late) + len(log.failed)
    left = len(log.late) + len(log.failed) + log.refused
    if left * 100 > due + log.refused:
        raise StudyError(f"{a.letter} left out {left} of {due} sends")
    fit = applog.match(log, a.plan, trace, uid)
    if fit.problems:
        raise StudyError(f"{a.letter} was {DIFFERS}: {'; '.join(fit.problems)}")
    datagrams = applog.datagrams_of(log, a.plan)
    each = len(datagrams) / len({us // 1_000_000 for us, _ in datagrams})  # a second, of those in which it sent
    if fit.uncounted > max(1, 2 * each):
        raise StudyError(f"{a.letter} was {DIFFERS}: {fit.uncounted} of its datagrams are not in the trace")


def label(folder, by):
    cell, zero, heard = judged(folder)
    files = []
    for at, _, names in sorted(os.walk(folder)):
        for name in sorted(names):
            path = os.path.join(at, name)
            with open(path, "rb") as f:
                files.append({"name": os.path.relpath(path, folder), "sha256": hashlib.sha256(f.read()).hexdigest()})
    made = {"format": "study 1", "session": cell.session, "cell": cell.number, "android": cell.android, "uids": uids(folder), "zero_ms": zero, "heard": heard,
            "by": {**dict.fromkeys(scoring.BY, "-"), **by}, "beside": None, "files": files}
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
    """A line a session: the last word on each app of the lab's that sent straight on, or "same" where all agree. Through the tool its own
    connections stand between the two, and are not compared."""
    with open(args.capture, "rb") as f:
        blob = f.read()
    ports = dict(one.split("=", 1) for one in args.port)
    for folder in args.session:
        cell = situations.read(os.path.join(folder, os.path.basename(os.path.abspath(folder)) + ".cell"))
        said, of = [], uids(folder)
        for a in cell.apps:
            if not a.played or cell.via != "direct":
                continue
            try:
                log = applog.parse(text(folder, f"{a.letter}/app.log"))
                got = beside.compare(tracefile.read([os.path.join(folder, "engine-0.bin")]), log, a.plan, of[a.letter], capture.trace(blob, int(ports[a.letter]), of[a.letter]))
                said += [f"{a.letter}: {why}" for why in got.why]
            except (OSError, ValueError) as e:
                said.append(f"{a.letter}: {scoring.NOT_COMPARED}: {e}")
        words = " ".join("; ".join(said).split()) or "same"
        compared(folder, words)
        if words != "same" and any(scoring.NOT_COMPARED not in one for one in said):
            tell(os.path.dirname(os.path.abspath(folder)), cell.session, f"void: the engine's count is not the capture's: {words}")
        print(cell.session, words, sep="\t")


def main(argv=None):
    parser = argparse.ArgumentParser(prog="study.py", description="The sessions of the microphone's study (lab/shapes/README.md).")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("silence").add_argument("pid", type=int)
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
        if args.command == "judge":
            judged(args.session)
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
    except (OSError, ValueError, KeyError) as e:
        print(f"{e}" if isinstance(e, StudyError | applog.LogError) else f"{type(e).__name__}: {e}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
