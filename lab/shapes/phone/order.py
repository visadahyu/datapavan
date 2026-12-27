#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The microphone's study on one phone of the lab (README.md): its sessions, their order, the set that holds them, and what became of each.

    python3 -I lab/shapes/phone/order.py list                          the 48 sessions in their order: place, round, session, seconds
    python3 -I lab/shapes/phone/order.py freeze SET --study STUDY      the set: STUDY is study 1's, whose frozen copies are taken as they are. --trial: six
                                                                       sessions of it, to try the runner; no part of the study
    python3 -I lab/shapes/phone/order.py whole SET                     ends 0 where every file of the set's copies is the one it was made with; else names them
    python3 -I lab/shapes/phone/order.py registered SET                what a registration must hold: the SHA-256 of frozen/SUMS
    python3 -I lab/shapes/phone/order.py next SET                      "SESSION SECONDS" of the first that is still missing; nothing where none is
    python3 -I lab/shapes/phone/order.py status SET                    each session, and what became of it
    python3 -I lab/shapes/phone/order.py same [FOLDER]                 whether study 1's files and functions in FOLDER (lab/) are still those of its study

**The sessions.** Situations 1 to 12 and 25, three each: 39, which are study 1's own for Android 11, `c01-a30-1` and on. Their files are copied from its frozen set, byte for
byte, and held against its SUMS; that file's own sum is in study1.tsv, and in study 1's registration. So beside each stands the emulator's session of the same plan. And
situation 10 nine times more, `c10-a30-4` to `-12`, made by study 1's copy of situations.py: 12 in all.

**Each of the nine is made in a process of its own.** The program that speaks keeps something from one conversation to the next: made alone, `c10-a30-1` comes out otherwise than in study 1's set, where 94
sessions were made before it. So only the first that a process speaks is the same whenever it is made. Study 1's own first is made again before the nine, and must come out as it was: else this
computer's encoder is another, and the nine would be of another make.

**The order** is three rounds. Each has every situation once and three more sessions of 10, one of the four in each quarter of the round, at a place drawn by lot.

**A set** is a folder. All that a session is made of is in frozen/, and none of it is made or fetched later:

    frozen/list.tsv         the list
    frozen/sessions/        its sessions' files
    frozen/shapes/          study 1's own copy of its tools, and phone/ in it, this folder
    frozen/sensor-log/      study 1's own copy of check.py and check_ops.py
    frozen/*.apk            Advanced and the two recorders, as the maintainer installs them (install.sh)
    frozen/phone-lib.sh, phone-checks.py, device.py, check-lab-privacy.py     what the lab's runners share of that phone
    frozen/made.txt         the digests that each session's label names; commit.txt, the commit this folder was of
    frozen/SUMS             the SHA-256 of each of them
    runs/                   a folder for each time the runner ran (run.sh)

**What became of a session** is read from the ledgers of the runs. It is kept once a try is whole. It is given up after three tries that `stands` (study.py) or the peer's count
(study_phone.py) refused, or after five that broke off for no fault of theirs, "interrupted" or "not begun" in the ledger; these are told apart, and are no tries.
And a situation ends, as in study 1, once a recording was missing twice in it from Android's list: what is left of it is given up.
"""
import argparse
import ast
import hashlib
import os
import random
import shutil
import subprocess
import sys
import tempfile
from collections import Counter

HERE = os.path.dirname(os.path.abspath(__file__))
SHAPES = os.path.dirname(HERE)
LAB = os.path.dirname(SHAPES)
ROOT = os.path.dirname(LAB)
sys.path.insert(0, SHAPES)
import scoring  # noqa: E402
import sets  # noqa: E402
import situations  # noqa: E402

MODEL, API = "SM-A405FN", "30"
SITUATIONS, TEN, ROUNDS, MORE = (*range(1, 13), 25), 10, 3, range(4, 13)
TRIAL = ("c01-a30-1", "c03-a30-1", "c05-a30-1", "c10-a30-1", "c10-a30-2", "c10-a30-3")
TRIES, BROKEN, UNLISTED = 3, 5, 2
INTERRUPTED, NOT_BEGUN = "interrupted", "not begun"  # how the ledger's words on a try that is none begin
ENGINE = "e37c18d6b7034c67e3caeecb8730c092891557d3"  # study 1's Advanced
SAME = os.path.join(HERE, "study1.tsv")
LIST = "list.tsv"
SPEAK = ("voice-20", "signal")  # what is sent as a conversation has it (situations.py, `make`)
SHARED = ("lab/phone-lib.sh", "lab/phone-checks.py", "scripts/real-apps/device.py", "scripts/check-lab-privacy.py")


class SetError(ValueError):
    """A set that cannot be made, or is not whole."""


# ---- The list.

def order():
    """[(round, session)], in the order they are played."""
    name = lambda number, k: situations.name(number, API, k)
    lot, out = random.Random("the phone's order"), []
    more = [name(TEN, k) for k in MORE]
    lot.shuffle(more)
    for k in range(1, ROUNDS + 1):
        others = [name(n, k) for n in SITUATIONS if n != TEN]
        tens = [name(TEN, k), *more[3 * (k - 1) : 3 * k]]
        lot.shuffle(others)
        lot.shuffle(tens)
        for quarter, ten in enumerate(tens):
            part = others[3 * quarter : 3 * quarter + 3]
            part.insert(lot.randrange(4), ten)
            out += [(k, session) for session in part]
    return out


def seconds(session):
    return situations.length(int(session[1:3]))[2]


def write_list(path, rows, trial, lasts=seconds):
    with open(path, "x", encoding="ascii") as f:
        f.write(f"# shapes-phone 1\n# model {MODEL}\n# android {API}\n# sessions {len(rows)}\n# trial {'yes' if trial else 'no'}\n")
        f.write("place\tround\tsession\tseconds\n")
        for place, (k, session) in enumerate(rows):
            f.write(f"{place}\t{k}\t{session}\t{lasts(session)}\n")


def read(folder):
    """(what the list's head says, [(session, seconds)] in order)."""
    with open(os.path.join(folder, "frozen", LIST), encoding="ascii") as f:
        lines = f.read().split("\n")
    if lines[0] != "# shapes-phone 1" or lines[-1] != "":
        raise SetError("not a list of the phone's sessions")
    facts = dict(line[2:].split(" ", 1) for line in lines[1:-1] if line.startswith("# "))
    rows = [(v[2], int(v[3])) for v in (line.split("\t") for line in lines[1:-1] if not line.startswith(("# ", "place\t")))]
    if facts.get("model") != MODEL or facts.get("sessions") != str(len(rows)) or len({s for s, _ in rows}) != len(rows):
        raise SetError("a list cut short, or of another phone, or with one session twice")
    return facts, rows


# ---- What must be as study 1 had it.

def digest(data):
    return hashlib.sha256(data).hexdigest()


def digest_of(path):
    with open(path, "rb") as f:
        return digest(f.read())


def text_of(path, names):
    """The text of these functions, classes and constants of a module, and of all in it that they name, in the module's order."""
    with open(path, encoding="utf-8") as f:
        source = f.read()
    lines, at = source.splitlines(keepends=True), {}
    for node in ast.parse(source).body:
        for name in [node.name] if hasattr(node, "name") else [n.id for t in getattr(node, "targets", ()) for n in ast.walk(t) if isinstance(n, ast.Name)]:
            at[name] = node
    missing = set(names) - set(at)
    if missing:
        raise SetError(f"{path} has no {', '.join(sorted(missing))}")
    wanted, due = set(), list(names)
    while due:
        name = due.pop()
        if name in at and name not in wanted:
            wanted.add(name)
            due += [n.id for n in ast.walk(at[name]) if isinstance(n, ast.Name)]
    spans = sorted({(min([node.lineno, *(d.lineno for d in getattr(node, "decorator_list", ()))]), node.end_lineno) for node in (at[name] for name in wanted)})
    return "".join("".join(lines[a - 1 : b]) for a, b in spans)


def table():
    """study1.tsv: {"sums": the sum of its SUMS, "list": of its list, "file": {name: sum}, "text": {name: (sum, the names)}}."""
    out = {"sums": "", "list": "", "file": {}, "text": {}}
    with open(SAME, encoding="ascii") as f:
        for line in f:
            if line.startswith("#"):
                continue
            kind, value, *rest = line.rstrip("\n").split("\t")
            if kind in ("sums", "list"):
                out[kind] = value
            elif kind == "file":
                out["file"][rest[0]] = value
            else:
                out["text"][rest[0]] = (value, rest[1].split())
    return out


def changed(folder):
    """What of study 1's files and functions under `folder` (lab/, or a set's copies) is not as its study had it, in words."""
    want, out = table(), []
    for name, value in want["file"].items():
        if digest_of(os.path.join(folder, name)) != value:
            out.append(f"{name} is not study 1's")
    for name, (value, names) in want["text"].items():
        if digest(text_of(os.path.join(folder, name), names).encode()) != value:
            out.append(f"{name}: the text of {', '.join(names)}, or of what they call, is not study 1's")
    return out


# ---- The set.

def sums(folder):
    names = sorted(os.path.relpath(os.path.join(at, name), folder) for at, _, files in os.walk(folder) for name in files if "__pycache__" not in at and name != "SUMS")
    return {name: digest_of(os.path.join(folder, name)) for name in names}


def read_sums(path):
    with open(path, encoding="ascii") as f:
        return {name: value for value, name in (line.rstrip("\n").split("  ", 1) for line in f)}


def differing(folder):
    """The files of the set's copies that are not as SUMS has them, missing or more."""
    at = os.path.join(folder, "frozen")
    was, now = read_sums(os.path.join(at, "SUMS")), sums(at)
    return sorted(name for name in was.keys() | now.keys() if was.get(name) != now.get(name))


def make(python, folder, names, *words):
    """These sessions' files, made by the copy of situations.py in `folder`."""
    out = tempfile.mkdtemp(dir=os.path.dirname(folder))
    said = subprocess.run([*python, os.path.join(folder, "situations.py"), "make", out, *names, *words], capture_output=True, text=True, stdin=subprocess.DEVNULL)
    if said.returncode:
        raise SetError(f"no sessions made: {said.stderr.strip()[-200:]}")
    return out


def first_spoken(study):
    """The first session of study 1's list in which somebody speaks."""
    return next(r.session for r in sets.read(study)[1] if any(does.sends in SPEAK for does in situations.SITUATIONS[int(r.name[1:])][1]))


def take(study, want, made):
    """Study 1's copies into the folder `made`: its tools, and its files of the sessions of `want` that it has. Each is held against its SUMS."""
    at = os.path.join(study, "frozen")
    listed = read_sums(os.path.join(at, "SUMS"))
    for name, value in listed.items():
        session = os.path.basename(name).split(".")[0]
        if not (name.startswith(("shapes/", "sensor-log/")) or name.startswith("sessions/") and session in want):
            continue
        to = os.path.join(made, name)
        os.makedirs(os.path.dirname(to), exist_ok=True)
        shutil.copy(os.path.join(at, name), to)
        if digest_of(to) != value:
            raise SetError(f"{name} of study 1's set is not the one its SUMS name")
    have = {name.split(".")[0] for name in os.listdir(os.path.join(made, "sessions"))}
    lacks = {s for s in want if int(s.split("-")[2]) <= situations.EACH} - have
    if lacks:
        raise SetError(f"study 1's set has no {', '.join(sorted(lacks))}")
    return have


def builds(root, made, trial):
    """The three APKs into `made`; returns what each session's label names of them. Refused: another Advanced than study 1's, or a recorder that is not this phone's."""
    advanced = os.path.join(root, "build/shapes-phone/advanced-lab.apk")
    with open(advanced + ".built-from", encoding="ascii") as f:
        of = dict(line.split(" ", 1) for line in f.read().splitlines())
    if (of.get("commit"), of.get("dirty"), of.get("lab_trace"), of.get("lab_package"), of.get("apk_sha256")) != (ENGINE, "no", "yes", "yes", digest_of(advanced)):
        raise SetError("advanced-lab.apk is not study 1's Advanced under the lab's package, or not the file its record names")
    recorder = os.path.join(root, "build/shapes-recorder-phone")
    with open(os.path.join(recorder, "built-from"), encoding="ascii") as f:
        lines = f.read().splitlines()
    if "dirty no" not in lines and not trial:
        raise SetError("the recorder was built from changes that no commit holds")
    shutil.copy(advanced, os.path.join(made, "advanced.apk"))
    shutil.copy(advanced + ".built-from", os.path.join(made, "advanced.apk.built-from"))
    shutil.copy(os.path.join(recorder, "built-from"), os.path.join(made, "recorder.built-from"))
    both = b""
    for name in ("recorder-a.apk", "recorder-b.apk"):
        path = os.path.join(recorder, name)
        if f"sha256 {name} {digest_of(path)}" not in lines:
            raise SetError(f"{name} is not the file its record names")
        said = subprocess.run([sys.executable, "-I", "-B", os.path.join(root, "lab/shapes-recorder/named.py"), path], capture_output=True, text=True).stdout
        if said.split()[1:] != ["phone", MODEL]:
            raise SetError(f"{name} is not the build for {MODEL}: lab/shapes-recorder/build-phone.sh")
        shutil.copy(path, made)
        with open(path, "rb") as f:
            both += f.read()
    return [f"sender={digest(both)[:16]}", f"engine={ENGINE[:12]}/{of['apk_sha256'][:16]}"]


def freeze(folder, study, trial=False, root=ROOT):
    if os.path.exists(folder):
        raise SetError(f"{folder} is there already: one set, one make")
    if digest_of(os.path.join(study, "frozen", "SUMS")) != table()["sums"] or digest_of(os.path.join(study, sets.LIST)) != table()["list"]:
        raise SetError("not study 1's registered set: its SUMS or its list is another")
    git = lambda *words: subprocess.run(["git", "-C", root, *words], capture_output=True, text=True, check=True).stdout.strip()
    if not trial and git("status", "--porcelain", "--", "lab/shapes", "lab/shapes-app", "lab/shapes-recorder", "lab/sensor-log", *SHARED):
        raise SetError("lab/shapes, the recorder or what the lab's phone runners share has changes that no commit holds")
    rows = [(1, s) for s in TRIAL] if trial else order()
    os.makedirs(folder)
    new, python = os.path.join(folder, "frozen.new"), [sys.executable, "-I", "-B"]
    try:
        have = take(study, {s for _, s in rows}, new)
        wrong = changed(new) + changed(os.path.join(root, "lab"))
        if wrong:
            raise SetError("; ".join(wrong))
        more = sorted({s for _, s in rows} - have)
        if more:
            listed = read_sums(os.path.join(study, "frozen", "SUMS"))
            for session in (first_spoken(study), *more):
                out = make(python, os.path.join(new, "shapes"), [session])
                for name in sorted(os.listdir(out)):
                    if session in more:
                        shutil.copy(os.path.join(out, name), os.path.join(new, "sessions"))
                    elif digest_of(os.path.join(out, name)) != listed.get(f"sessions/{name}"):
                        raise SetError(f"{name} does not come out as study 1 had it: this computer's encoder is another")
                shutil.rmtree(out)
        shutil.copytree(HERE, os.path.join(new, "shapes", "phone"), ignore=shutil.ignore_patterns("test*", "standins*", "__pycache__"))
        for name in SHARED:
            shutil.copy(os.path.join(root, name), new)
        made = builds(root, new, trial)
        tools = subprocess.run([*python, os.path.join(new, "shapes", "shapes.py"), "digest"], capture_output=True, text=True, check=True).stdout.strip()
        put(new, "made.txt", "\n".join([*made, f"tools={tools}"]) + "\n")
        put(new, "commit.txt", git("rev-parse", "HEAD") + "\n")
        write_list(os.path.join(new, LIST), rows, trial)
        seal(folder)
    except BaseException:
        shutil.rmtree(folder)
        raise


def put(folder, name, text):
    with open(os.path.join(folder, name), "w", encoding="ascii") as f:
        f.write(text)


def seal(folder):
    """The last step: frozen.new, with its SUMS, becomes frozen."""
    new = os.path.join(folder, "frozen.new")
    put(new, "SUMS", "".join(f"{value}  {name}\n" for name, value in sums(new).items()))
    os.rename(new, os.path.join(folder, "frozen"))


# ---- What became of each.

def runs(folder):
    at = os.path.join(folder, "runs")
    return [os.path.join(at, name) for name in sorted(os.listdir(at))] if os.path.isdir(at) else []


def told(folder):
    """[(the run's folder, session, what the ledger says of it)] of every line of the set's runs, in the order they were begun."""
    return [(run, name, what) for run in runs(folder) for _, name, _, _, what in scoring.ledger([os.path.join(run, "sessions", "x")])]


def no_try(what):
    return what.startswith((INTERRUPTED, NOT_BEGUN))


def became(folder, rows):
    """By session: ("kept", its folder), ("given up", why), or ("missing", tries that failed, tries that broke off)."""
    out, lines = {}, told(folder)
    situation = lambda session: session.split("-")[0]
    unlisted = Counter(situation(session) for _, session, what in lines if scoring.UNLISTED in what)
    for session, _ in rows:
        failed = broken = 0
        out[session] = None
        for run, _, what in (line for line in lines if line[1] == session):
            if scoring.is_kept(what):
                # Told whole, and its folder is not there: then it is not, and is played again.
                if os.path.exists(os.path.join(run, "sessions", session, "session.json")):
                    out[session] = ("kept", os.path.join(run, "sessions", session))
            elif no_try(what):
                broken += 1
            else:
                failed += 1
            if out[session] is None and failed >= TRIES:
                out[session] = ("given up", f"{TRIES} tries, the last: {what}")
            elif out[session] is None and broken >= BROKEN:
                out[session] = ("given up", f"broken off {BROKEN} times, the last: {what}")
            if out[session]:
                break
        if out[session] is None:
            out[session] = ("given up", f"its situation ended: recordings {scoring.UNLISTED}") if unlisted[situation(session)] >= UNLISTED else ("missing", failed, broken)
    return out


def main(argv=None):
    parser = argparse.ArgumentParser(prog="order.py", description="The sessions of the study on one phone (lab/shapes/phone/README.md).")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("list")
    p = commands.add_parser("freeze")
    p.add_argument("set")
    p.add_argument("--study", required=True)
    p.add_argument("--trial", action="store_true")
    for name in ("whole", "registered", "next", "status"):
        commands.add_parser(name).add_argument("set")
    commands.add_parser("same").add_argument("folder", nargs="?", default=LAB)
    args = parser.parse_args(argv)
    try:
        if args.command == "list":
            for place, (k, session) in enumerate(order()):
                print(place, k, session, seconds(session), sep="\t")
        elif args.command == "freeze":
            freeze(args.set, args.study, args.trial)
            rows = read(args.set)[1]
            print(f"{len(rows)} sessions, {sum(s for _, s in rows) / 60:.0f} minutes of them; frozen/SUMS {digest_of(os.path.join(args.set, 'frozen', 'SUMS'))}")
        elif args.command in ("whole", "same"):
            wrong = differing(args.set) if args.command == "whole" else changed(args.folder)
            if wrong:
                print("not as it was made: " + ", ".join(wrong[:5]) + (f" and {len(wrong) - 5} more" if len(wrong) > 5 else ""))
            return int(bool(wrong))
        elif args.command == "registered":
            print("frozen/SUMS", digest_of(os.path.join(args.set, "frozen", "SUMS")))
        else:
            _, rows = read(args.set)
            state = became(args.set, rows)
            missing = [row for row in rows if state[row[0]][0] == "missing"]
            if args.command == "next":
                print(*(missing[0] if missing else ()))
                return 0
            for session, _ in rows:
                what, *more = state[session]
                print(session, what, *([f"{more[0]} tries failed, {more[1]} broken off"] if what == "missing" else more[:1] if what == "given up" else ()), sep="\t")
            count = [sum(s[0] == what for s in state.values()) for what in ("kept", "given up", "missing")]
            print(f"# {len(rows)} sessions: {count[0]} kept, {count[1]} given up, {count[2]} missing: {sum(s for _, s in missing) / 60:.0f} minutes of them")
    except (OSError, ValueError, KeyError, subprocess.SubprocessError) as e:
        print(f"order.py: {type(e).__name__}: {e}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
