#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""A night of recording: several emulators side by side, each taking from one set's list (sets.py) what is still missing.

    python3 -I lab/shapes/night.py freeze SET             once: the set's own copy of the tools, the sender and Advanced, from commits alone; the study's sessions too
    python3 -I lab/shapes/night.py registered SET         what the study's registration must hold: the SHA-256 of set.tsv and of frozen/SUMS, the phones, and the table foretold
    python3 -I lab/shapes/night.py run SET --cores 0-3 --cores 4-7 ...  [--hours 9] [--port 5580] [--peer 18850] [--apart 180] [--block 180]
                                   [--registration FILE] [--with-programs] [--new-night]
    python3 -I lab/shapes/night.py stop SET               each emulator ends after the session it plays; `run` takes the file away again, but not
                                                          one with words in it: a study that had to stop goes on once somebody has read why

One emulator for each --cores, on those CPUs, started --apart seconds after one another. Emulator k has the ports --port + 2k and the one after it, and
--peer + 10k and the four after it. An emulator plays in blocks of at most --block minutes, each a run of record.sh with a folder of its own
in SET/runs: so what was played is labelled, compared and freed of its capture several times a night, and an emulator that dies costs its block's
rest, which the next block takes up again.

**Going on.** The same command goes on wherever the last one ended. What a crash or a loss of power left is finished first (record.sh --finish), then
what is missing is played: a night whose time is not over keeps its number and its end, and else a new one begins. --new-night begins one all the same.
Two drivers of one set refuse each other.

**--with-programs:** the maintainer's word that the study may install its two programs of other makers, by their hash, on these emulators (programs.sh).
Without it the situations that need them are left out of the night, which says so, and stay missing. With it each of their files is checked before the night
begins, and both servers are started once and stopped again.

**A registration** of the study is held to its set: --registration FILE must have both sums of `registered` and each row of its table, or the night does not begin. Nor does it
with another emulator or system image than the set was made with.

**What it tells.** SET/night.log has a line for each session as it was played, and for each block's begin and end. `sets.py status SET` says what is kept,
void and missing. An emulator whose blocks kept nothing three times in a row ends its night, and says so: nothing that would fail all night runs all
night. A start that is refused (too little memory or disk, a port taken by another lane) costs nothing, and is tried again every ten minutes.
"""
import argparse
import hashlib
import json
import os
import re
import shutil
import signal
import subprocess
import sys
import threading
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import scoring  # noqa: E402
import sets  # noqa: E402
import situations  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(HERE))
APK = os.path.join(ROOT, "android/app/build-advanced/outputs/apk/debug/app-debug.apk")
FAILS = 3
# Only the tests set it: stand-ins for the SDK, and no builds.
FAKE = os.environ.get("SHAPES_FAKE_SDK")


class NightError(ValueError):
    """A night that cannot begin."""


def said(*command, **more):
    return subprocess.run(command, check=True, capture_output=True, text=True, stdin=subprocess.DEVNULL, **more).stdout


def cpus(words):
    """The CPUs in a list as taskset reads it."""
    out = set()
    for part in words.split(","):
        first, _, last = part.partition("-")
        out |= set(range(int(first), int(last or first) + 1))
    return out


def freeze(folder, apk=APK, root=ROOT):
    """The set's own copy of what records its sessions, so that a change of the worktree in the weeks between changes none of them."""
    facts, rows = sets.read(folder)
    at = os.path.join(folder, "frozen")
    if os.path.exists(at):
        raise NightError(f"{at} is there already: one set, one make")
    git = lambda *words: said("git", "-C", root, *words).strip()
    tried = facts["pool"] == "trial" or facts.get("trial") == "yes"
    if not tried and git("status", "--porcelain", "--", "lab/shapes", "lab/shapes-app", "lab/shapes-recorder", "lab/sensor-log"):
        raise NightError("lab/shapes, lab/shapes-app, lab/shapes-recorder or lab/sensor-log has changes that no commit holds")
    with open(apk + ".built-from", encoding="ascii") as f:
        built = dict(line.split(" ", 1) for line in f.read().splitlines())
    if built.get("lab_trace") != "yes" or (not tried and built.get("dirty") != "no"):
        raise NightError(f"{apk} is not built from a commit with the lab's traces: lab/build-advanced.sh --lab-trace")
    made = at + ".new"
    shutil.rmtree(made, ignore_errors=True)
    shutil.copytree(HERE, os.path.join(made, "shapes"), ignore=shutil.ignore_patterns("test*", "standins*", "__pycache__", "engine-tie"))
    os.mkdir(os.path.join(made, "sensor-log"))
    for name in ("check.py", "check_ops.py"):
        shutil.copy(os.path.join(HERE, "..", "sensor-log", name), os.path.join(made, "sensor-log"))
    with open(os.path.join(made, "commit.txt"), "w", encoding="ascii") as f:
        f.write(git("rev-parse", "HEAD") + "\n")
    app, apks = ("shapes-recorder", ("recorder-a.apk", "recorder-b.apk")) if facts["pool"] == "study" else ("shapes-app", ("shapes-app.apk",))
    build = lambda name: None if FAKE else said(os.path.join(root, name))  # under stand-ins, what a build leaves is there already
    build(f"lab/{app}/build.sh")
    for name in apks:
        shutil.copy(os.path.join(root, f"build/{app}", name), made)
    if any(r.setup[1] == "chain" or r.name == "c14" for r in rows):
        build("scripts/test-tool/build.sh")
        shutil.copy(os.path.join(root, "build/test-tool/test-tool.apk"), made)
    if facts["pool"] == "study":
        with open(os.path.join(made, "phones.tsv"), "w", encoding="ascii") as f:
            f.write(phones({r.setup[0] for r in rows}))
        # Its sessions' files are made here and once: an encoder of another version would make others.
        said(sys.executable, "-I", "-B", os.path.join(made, "shapes", "situations.py"), "make", os.path.join(made, "sessions"), *(r.session for r in rows), *(("--kept", "--short") if FAKE else ()))
    shutil.copy(apk, os.path.join(made, "advanced.apk"))
    shutil.copy(apk + ".built-from", os.path.join(made, "advanced.apk.built-from"))
    with open(os.path.join(made, "SUMS"), "w", encoding="ascii") as f:
        f.write(sums(made))
    os.rename(made, at)
    return at


def sums(folder):
    names = sorted(os.path.relpath(os.path.join(at, name), folder) for at, _, files in os.walk(folder) for name in files if "__pycache__" not in at and name != "SUMS")
    return said("sha256sum", "--", *names, cwd=folder)


def digest(path):
    with open(path, "rb") as f:
        return hashlib.sha256(f.read()).hexdigest()


def phones(versions):
    """The emulator and each version's system image as they are installed: "emulator REVISION", "API REVISION FINGERPRINT". An update between two nights would make
    phones of two makes, and nothing else would tell."""
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or os.path.expanduser("~/Android/sdk")

    def of(name, key):
        with open(os.path.join(sdk, name), encoding="utf-8") as f:
            found = [line.split("=", 1)[1].strip() for line in f if line.startswith(key + "=")]
        if len(found) != 1:
            raise NightError(f"{sdk}/{name} says {key} {len(found)} times")
        return found[0]

    image = lambda api: f"system-images/android-{api}/google_apis/x86_64/"
    return "".join(f"{line}\n" for line in [f"emulator\t{of('emulator/source.properties', 'Pkg.Revision')}"] + [
        f"{api}\t{of(image(api) + 'source.properties', 'Pkg.Revision')}\t{of(image(api) + 'build.prop', 'ro.system.build.fingerprint')}" for api in sorted(versions)])


def same_phones(folder, rows):
    with open(os.path.join(is_frozen(folder), "phones.tsv"), encoding="ascii") as f:
        was, now = f.read(), phones({r.setup[0] for r in rows})
    if was != now:
        raise NightError("the emulator or a system image is not the one the set was made with: " + "; ".join(sorted(set(now.splitlines()) - set(was.splitlines()))))


def foretold(folder):
    """The rows of the table that the set's own sessions foretell, by its own copy of the tools: the registration must have them to the letter."""
    at = is_frozen(folder)
    # Under stand-ins the set's sessions are of seconds, and foretell nothing: whole ones of the test's own.
    sessions = os.path.join(FAKE, "whole") if FAKE else os.path.join(at, "sessions")
    said_so = said(sys.executable, "-I", "-B", os.path.join(at, "shapes", "naming.py"), "predict", sessions)
    return [line for line in said_so.splitlines() if re.match(r"\| \d", line)]


def registered(folder):
    """What the study's registration must hold: which sessions there are, and with what they are made and recorded."""
    return [f"set.tsv {digest(os.path.join(folder, sets.LIST))}", f"frozen/SUMS {digest(os.path.join(is_frozen(folder), 'SUMS'))}"]


def try_programs(frozen):
    """Refuses a night with programs of other makers whose files are not those named, or whose servers do not start."""
    at = os.environ.get("PROGRAMS", os.path.expanduser("~/.cache/datapavan/study1"))
    with open(os.path.join(frozen, "shapes", "programs.tsv"), encoding="ascii") as f:
        for want, name in (line.rstrip("\n").split("\t") for line in f):
            if not os.path.isfile(os.path.join(at, name)) or digest(os.path.join(at, name)) != want:
                raise NightError(f"{name} in {at} is not the file it should be")
    done = subprocess.run(["bash", os.path.join(frozen, "shapes", "programs-check.sh")], capture_output=True, text=True, stdin=subprocess.DEVNULL)
    if done.returncode:
        raise NightError(f"the programs' servers: {(done.stdout + done.stderr).strip()[-300:]}")


def is_frozen(folder):
    """The set's copy, refused where it is not what it was."""
    at = os.path.join(folder, "frozen")
    if not os.path.isdir(at):
        raise NightError(f"no {at}: night.py freeze SET")
    with open(os.path.join(at, "SUMS"), encoding="ascii") as f:
        if f.read() != sums(at):
            raise NightError(f"{at} is not what it was made: its sessions would be of two makes")
    return at


def owner(run):
    """The process that plays this run, or None: its number, and that it began when it says (emulator.sh, `who`)."""
    try:
        with open(os.path.join(run, "owner"), encoding="ascii") as f:
            pid, began = f.read().split()
        with open(f"/proc/{pid}/stat", encoding="ascii", errors="replace") as f:
            return int(pid) if f.read().rpartition(")")[2].split()[19] == began else None
    except (OSError, ValueError, IndexError):
        return None


class Night:
    """One night of one set. `folder` the set's; `slots` the CPUs of each emulator."""

    def __init__(self, folder, slots, hours, port, peer, apart, block, registration=None, new=False, programs=False):
        self.folder, self.slots, self.port, self.peer, self.apart, self.block, self.registration = os.path.abspath(folder), slots, port, peer, apart, block, registration
        self.facts, self.rows = sets.read(folder)
        self.frozen = is_frozen(self.folder)
        self.programs = programs
        self.left_out = set() if programs else {r.session for r in self.rows if self.facts["pool"] == "study" and situations.others(r.name)}
        self.log, self.stop_file = os.path.join(self.folder, "night.log"), os.path.join(self.folder, "stop")
        self.lock, self.taken, self.running, self.ending = threading.Lock(), set(self.left_out), {}, False
        self.number, self.until = self.begin(hours, new)

    def begin(self, hours, new):
        """The night's number and its end: the last one's where that is not over."""
        path = os.path.join(self.folder, "night.json")
        last = {"night": -1, "until": 0}
        if os.path.exists(path):
            with open(path, encoding="ascii") as f:
                last = json.load(f)
        if new or last["until"] <= time.time():
            last = {"night": last["night"] + 1, "until": int(time.time() + hours * 3600)}
            with open(path + ".new", "w", encoding="ascii") as f:
                json.dump(last, f)
            os.replace(path + ".new", path)
        return last["night"], last["until"]

    def say(self, words):
        with self.lock, open(self.log, "a", encoding="utf-8") as f:
            f.write(f"{time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime())} {words}\n")

    def record(self, *words, env=None, slot=None):
        """record.sh of the set's own copy, its words into a file of the slot's; its exit code."""
        with open(os.path.join(self.folder, f"slot-{slot if slot is not None else 'finish'}.log"), "a", encoding="utf-8") as f:
            child = subprocess.Popen(["bash", os.path.join(self.frozen, "shapes", "record.sh"), *words], env={**os.environ, **(env or {})}, stdin=subprocess.DEVNULL, stdout=f,
                                     stderr=subprocess.STDOUT, start_new_session=True)
            with self.lock:
                self.running[child.pid] = child
            code = child.wait()
            with self.lock:
                del self.running[child.pid]
        return code

    def finish_the_broken(self):
        for run in sets.runs(self.folder):
            pid = owner(run)
            if pid:  # its driver is gone, and it is not: it ends as by a signal, and labels what it played
                self.say(f"{os.path.basename(run)} went on without its driver: ended")
                os.kill(pid, signal.SIGTERM)
                latest = time.time() + 3600
                while owner(run) and time.time() < latest:
                    time.sleep(0.5)
            if os.path.exists(run) and not os.path.exists(os.path.join(run, "ended")):
                if not os.path.exists(os.path.join(run, "how")):
                    self.say(f"{os.path.basename(run)} broke off before it began: removed")
                    shutil.rmtree(run)
                    continue
                code = self.record("--finish", run)
                self.say(f"{os.path.basename(run)} had broken off: finished, exit {code}")
                if not os.path.exists(os.path.join(run, "ended")):
                    raise NightError(f"{run} broke off and could not be finished: see {self.folder}/slot-finish.log")

    def last_word(self, slot):
        with open(os.path.join(self.folder, f"slot-{slot}.log"), encoding="utf-8", errors="replace") as f:
            return (f.read().splitlines() or ["no word"])[-1]

    def take(self, slot):
        """The next block for the slot, taken from all others."""
        with self.lock:
            block = sets.next_block(self.rows, sets.became(self.folder, self.rows), self.taken, self.number, slot, self.until - time.time(), self.block * 60)
            self.taken |= {r.session for r in block}
        return block

    def over(self):
        return self.ending or os.path.exists(self.stop_file) or time.time() >= self.until

    def play(self, slot):
        wait, failed = time.time() + slot * self.apart, 0
        while time.time() < wait and not self.over():
            time.sleep(0.2)
        while not self.over():
            block = self.take(slot)
            if not block:
                self.say(f"emulator {slot}: nothing left that the time holds")
                return
            rows, tried = (os.path.join(self.folder, f"slot-{slot}.{what}") for what in ("rows", "tried"))
            with open(rows, "w", encoding="ascii") as f:
                f.writelines(sets.text(r) + "\n" for r in block)
            # How many tries of each failed before: three in all, whatever block they were in.
            before = sets.became(self.folder, self.rows)
            with open(tried, "w", encoding="ascii") as f:
                f.writelines(f"{r.session}\t{before[r.session][1]}\n" for r in block)
            api, via = block[0].setup
            self.say(f"emulator {slot}: {len(block)} sessions, Android API {api}, {via}, {sum(sets.cost(r.seconds) for r in block) // 60} minutes")
            env = {"SHAPES_FROZEN": self.frozen, "SHAPES_RUNS": os.path.join(self.folder, "runs"), "ADVANCED_APK": os.path.join(self.frozen, "advanced.apk"), "POOL": self.facts["pool"],
                   "WITH_PROGRAMS": "yes" if self.programs else "", "ROWS": rows, "TRIED": tried, "VIA": via, "ADB_PORT": str(self.port + 2 * slot), "PEER_PORT": str(self.peer + 10 * slot), "CORES": self.slots[slot], "UNTIL": str(self.until),
                   "STOP_FILE": self.stop_file, "NIGHT_LOG": self.log, **({"REGISTRATION": os.path.abspath(self.registration)} if self.registration else {})}
            code = self.record(api, env=env, slot=slot)
            state = sets.became(self.folder, block)
            kept = sum(1 for what, _ in state.values() if what == "kept")
            with self.lock:
                # What was not kept is anyone's again.
                self.taken -= {r.session for r in block if state[r.session][0] != "kept"}
            self.say(f"emulator {slot}: {kept} of {len(block)} kept, exit {code}" + ("" if kept else f": {self.last_word(slot)}"))
            refused = not kept and self.last_word(slot).startswith("refused:")
            failed = 0 if kept else failed + (not refused)
            if failed == FAILS and not self.over():
                self.say(f"emulator {slot}: {FAILS} blocks in a row kept nothing: it ends; see slot-{slot}.log")
                return
            pause = time.time() + (0 if kept else 1 if FAKE else 600 if refused else 120)
            while time.time() < pause and not self.over():
                time.sleep(0.2)

    def end(self, *_):
        """A signal: each run ends as by one of its own, and labels what it played."""
        self.ending = True
        for child in list(self.running.values()):
            child.terminate()

    def run(self):
        if os.path.exists(self.stop_file) and os.path.getsize(self.stop_file):
            with open(self.stop_file, encoding="utf-8") as f:
                raise NightError(f"it stopped, and not by hand: {f.read().strip()}. Remove {self.stop_file} once that is read and settled")
        if os.path.exists(self.stop_file):
            os.remove(self.stop_file)
        for number in (signal.SIGTERM, signal.SIGINT, signal.SIGHUP):
            signal.signal(number, self.end)
        if self.registration:
            with open(self.registration, "rb") as f:
                self.say(f"registration {hashlib.sha256(f.read()).hexdigest()}")
        self.say(f"night {self.number}, {len(self.slots)} emulators, until {time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime(self.until))}")
        if self.left_out:
            self.say(f"{len(self.left_out)} sessions with programs of other makers are left out: no --with-programs")
        self.finish_the_broken()
        slots = [threading.Thread(target=self.play, args=(k,)) for k in range(len(self.slots))]
        for s in slots:
            s.start()
        for s in slots:
            while s.is_alive():  # a join without a bound would keep the signal waiting
                s.join(0.5)
        state = sets.became(self.folder, self.rows)
        kept = sum(1 for what, _ in state.values() if what == "kept")
        missing = sum(1 for what, _ in state.values() if what == "missing")
        self.say(f"night {self.number} ended: {kept} of {len(self.rows)} kept, {missing} missing")
        return missing


def alone(folder):
    """Holds the set against a second driver until this process ends. No run inherits it: a run that outlives its driver is found by its own folder."""
    import fcntl

    held = open(os.path.join(folder, "lock"), "a", encoding="ascii")
    try:
        fcntl.flock(held, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except BlockingIOError:
        raise NightError("another night.py runs this set") from None
    return held


def main(argv=None):
    parser = argparse.ArgumentParser(prog="night.py", description="A night of recording from a set's list (lab/shapes/README.md).")
    commands = parser.add_subparsers(dest="command", required=True)
    p = commands.add_parser("freeze")
    p.add_argument("set")
    p.add_argument("--apk", default=os.environ.get("ADVANCED_APK", APK))
    commands.add_parser("stop").add_argument("set")
    commands.add_parser("registered").add_argument("set")
    p = commands.add_parser("run")
    p.add_argument("set")
    p.add_argument("--cores", action="append", required=True)
    p.add_argument("--hours", type=float, default=9)
    p.add_argument("--port", type=int, default=5580)
    p.add_argument("--peer", type=int, default=18850)
    p.add_argument("--apart", type=int, default=180)
    p.add_argument("--block", type=int, default=sets.BLOCK_MIN)
    p.add_argument("--registration")
    p.add_argument("--with-programs", action="store_true")
    p.add_argument("--new-night", action="store_true")
    args = parser.parse_args(argv)
    try:
        if args.command == "freeze":
            print(freeze(args.set, args.apk))
        elif args.command == "registered":
            with open(os.path.join(is_frozen(args.set), "phones.tsv"), encoding="ascii") as f:
                print(*registered(args.set), "", f.read(), *foretold(args.set), sep="\n")
        elif args.command == "stop":
            sets.read(args.set)
            open(os.path.join(args.set, "stop"), "w").close()
        else:
            each = [cpus(words) for words in args.cores]
            if sum(map(len, each)) != len(set().union(*each)):
                raise NightError("two emulators on one CPU: each --cores has its own")
            if args.port % 2 or args.apart < 0 or args.block < 1 or args.hours <= 0:
                raise NightError("--port is even, and --apart, --block and --hours are times")
            facts, _ = sets.read(args.set)
            if facts["pool"] == "heldout":
                scoring.registration(args.registration or "none")
            if facts["pool"] == "study" and facts["trial"] != "yes":
                if not os.path.isfile(args.registration or ""):
                    raise NightError("the study is registered before its night: --registration FILE")
                with open(args.registration, encoding="utf-8") as f:
                    text = f.read()
                lacking = [line for line in registered(args.set) if not all(word in text for word in line.split())]
                lacking += [f"the row {row}" for row in foretold(args.set) if row not in text][:1]
                if lacking:
                    raise NightError(f"{args.registration} is not this set's registration: it lacks {'; '.join(lacking)}")
            if facts["pool"] == "study":
                same_phones(args.set, sets.read(args.set)[1])
            if args.with_programs:
                try_programs(is_frozen(args.set))
            held = alone(args.set)
            left = Night(args.set, args.cores, args.hours, args.port, args.peer, args.apart, args.block, args.registration, args.new_night, args.with_programs).run()
            held.close()
            return 0 if not left else 3
    except (OSError, ValueError, KeyError, subprocess.CalledProcessError) as e:
        print(f"night.py: {type(e).__name__}: {e}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
