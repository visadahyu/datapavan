#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""One list of a whole set of sessions, made once and before the first of them, from which every night of recording takes what is still
missing (night.py). No seed is typed at night, so none is played twice, and what a night did not play is known.

    python3 -I lab/shapes/sets.py sizes training|heldout > SIZES.json       the sizes as proposed, to be changed and accepted
    python3 -I lab/shapes/sets.py reckon SIZES.json [--hours 9] [--emulators 4]     the hours, nights and disk they cost; writes nothing
    python3 -I lab/shapes/sets.py make SET SIZES.json --pool training|heldout --emulators N --hours H [--nights N] [--keep-back PER_MILLE]
    python3 -I lab/shapes/sets.py study SET --emulators N --hours H [--only c01,c08] [--android 34] [--each N] [--trial]
                                                         the list of the microphone's study: its sessions are situations.py's own. --trial: a part
                                                         of it, to try the runner, which needs no registration and is no part of the study
    python3 -I lab/shapes/sets.py status SET             what is kept, void, given up and missing, by class and condition
    python3 -I lab/shapes/sets.py folders SET            the folders of the sessions kept, a line each
    python3 -I lab/shapes/sets.py registered SET         the sizes as a registration holds them ("sizes" of registration.json)

SET is a folder, made anew: set.tsv in it is the list. SIZES.json: [{"classes": ["voice-20", ...], "sessions": 20, "seconds": 300,
"conditions": [{"android": "14"}]}, ...]; a condition's keys are those of CONDITION, and what it leaves out is the base's. --nights: refused where
the sessions need more; without it as many as they need. --keep-back: the part of each night left for sessions made again, a tenth.

**Seeds.** Each class counts its own through the whole set, over all its conditions, and goes on from the sets of the same pool that lie beside this
one: no two sessions have one plan, whichever nights and emulators play them.

**Order.** Each class and condition is spread evenly over the whole set, one session in each of as many equal parts as it has sessions, at a place in
that part drawn by lot. So a night cut short, wherever it is cut, leaves about the same share of each, and no class is played in one hour of
one night, beside whatever the computer did then. Within a night an emulator plays the sessions of one Android version and one way
together, since another asks for another start; which of them comes first changes from night to night.

**What a session became** is read from the ledgers of the runs in SET/runs. A session is kept once a try gave one that can be scored; it is given up
after TRIES tries that did not, and then stays listed. A try that never began is none. In the study a situation ends, on its Android version, once a
recording was missing twice from Android's list: what is left of it is given up.
"""
import argparse
import json
import math
import os
import random
import sys
from collections import Counter, defaultdict
from dataclasses import dataclass

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import classes  # noqa: E402
import scoring  # noqa: E402
import situations  # noqa: E402

LIST = "set.tsv"
TRIES = 3  # the first, and made again at most twice
# A condition's keys, each with the base's value; android is the API level in a row and the label, as record.sh takes it.
CONDITION = {"android": "34", "via": "direct", "link": "-", "over": "-", "screen": "on", "awake": "-"}
VERSIONS = {"11": "30", "12": "31", "14": "34", "16": "36"}
# Measured on 2026-12-22: 5 s around a session of 300; and what a block takes before its first session, in s, rather more than less: its plans, 2 to 5
# minutes, since every conversation is spoken and encoded, and the emulator's start, 3 to 6. BLOCK_MIN: night.py's blocks.
AROUND, START, BLOCK_MIN = 6, 600, 180
# A session of the study has more around it: its apps started and stopped, permissions, the observer's lists, a game that joins its server. Reckoned.
STUDY_AROUND = 20
KEPT_MB = 31  # an hour of sessions, their traces, logs and plans, in the mix of all classes (107 MB for 44 of 5 minutes)
COLUMNS = ("place", "night", "emulator", "session", "class", "seed", "seconds", *CONDITION)
STEADY = ("voice-20", "voice-40", "voice-60", "voice-tls", "game-sync-20", "game-sync-30", "game-sync-60", "game-input-60", "game-input-125", "datachannel-15",
          "datachannel-40", "sensor-12", "game-snapshot")
TWINS = ("liveroom-speaker", "dictation-opus")  # their uplink is another class's
PAUSING = ("voice-20-dtx", "voice-40-dtx", "voice-60-dtx")
FIVE = ("voice-20", "voice-60", "game-sync-30", "sensor-8", "stream-paused")


class SetError(ValueError):
    """A set that cannot be made or read."""


@dataclass(frozen=True)
class Row:
    """One session of the set, and where it was meant to be played."""

    place: int
    night: int
    emulator: int
    session: str
    name: str
    seed: int
    seconds: int
    condition: tuple  # the values of CONDITION's keys, in order

    @property
    def setup(self):
        """What a run of an emulator is started for: the Android version and the way."""
        return self.condition[0], self.condition[1]


def sizes(pool):
    """The sizes as proposed, not decided (the pre-registration's sections 5 and 7, open numbers 14, 18 to 21 and 28)."""
    part = lambda names, sessions, seconds, *conditions: {"classes": list(names), "sessions": sessions, "seconds": seconds, "conditions": list(conditions) or [{}]}
    if pool == "training":
        return [part([c for c in classes.CLASSES if c not in PAUSING], 20, 300), part(PAUSING, 20, 600)]
    link = lambda *names: [{"link": name} for name in names]
    return [
        part(STEADY, 75, 300), part(TWINS, 10, 300), part(PAUSING, 75, 600), part(classes.BORDER, 75, 600), part(("acks-quic",), 10, 300), part(classes.ARITHMETIC, 4, 900),
        part(("voice-20", "voice-60-dtx", "sensor-8", "stream-paused", "acks-quic"), 20, 300, {"android": "11"}, {"android": "16"}),
        part(("voice-20", "game-sync-30", "datachannel-40"), 20, 300, {"over": "tls"}, {"over": "tcp"}),
        part(("voice-tls", "upload", "backup", "acks-tcp"), 20, 300, {"via": "wireguard", "link": "loss-10"}),
        part(("voice-tls", "backup"), 20, 300, {"via": "wireguard", "link": "loss-30"}),
        part(("voice-20", "voice-60", "game-sync-30", "game-input-125", "datachannel-40", "acks-quic", "videocall", "screen-share-15", "sensor-8"), 20, 300, *link("uplink-800", "uplink-500")),
        part(("voice-20", "game-input-125", "datachannel-40", "acks-quic", "videocall", "screen-share-15"), 20, 300, *link("stall")),
        part(("voice-20", "game-sync-30"), 20, 300, {"via": "wireguard", "link": "uplink-800"}, {"via": "wireguard", "link": "uplink-500"}),
        part(FIVE, 20, 300, {"screen": "off"}),
        part(("voice-20", "game-sync-30", "acks-quic"), 20, 300, {"via": "wireguard"}, {"via": "chain"}),
    ]


def whole(condition):
    """The condition's values, the base's where it has none, refused where it names what no runner makes."""
    unknown = set(condition) - set(CONDITION)
    if unknown:
        raise SetError(f"no condition {', '.join(sorted(unknown))}")
    out = {**CONDITION, **{k: str(v) for k, v in condition.items()}}
    out["android"] = VERSIONS.get(out["android"], out["android"])
    may = {"android": VERSIONS.values(), "via": ("direct", "wireguard", "chain"), "over": ("-", "tcp", "tls"), "screen": ("on", "off"), "awake": ("-", "yes")}
    for key, values in may.items():
        if out[key] not in values:
            raise SetError(f"no {key} {out[key]}")
    if out["link"] != "-":
        import link
        if out["link"] not in link.LEVELS:
            raise SetError(f"no link {out['link']}")
    return tuple(out.values())


def streams(parts):
    """Each class and condition with its sessions' number and length; refused where one is there twice."""
    out = {}
    for part in parts:
        for name in part["classes"]:
            if name not in classes.CLASSES:
                raise SetError(f"unknown class {name}")
            for condition in part["conditions"]:
                key = (name, whole(condition))
                if key in out:
                    raise SetError(f"{name} twice in one condition")
                if not (type(part["sessions"]) is int and type(part["seconds"]) is int and part["sessions"] > 0 and part["seconds"] > 0):
                    raise SetError(f"{name}: sessions and seconds are whole numbers above 0")
                out[key] = (part["sessions"], part["seconds"])
    return out


def study(only=None, android=None, each=None):
    """The microphone's study as streams: (situation, condition): (sessions, seconds)."""
    out = {}
    for session in situations.sessions():
        name, api, k = session.split("-")
        if (not only or name in only) and (not android or api[1:] in android) and (not each or int(k) <= each):
            key = (name, whole({"android": api[1:]}))
            out[key] = (out.get(key, (0,))[0] + 1, situations.length(int(name[1:]))[2] + STUDY_AROUND - AROUND)
    return out


def spread(many, lot):
    """Every session of the streams in the set's order, as (class, condition, seconds): the k-th of n in the k-th of n equal parts."""
    out = []
    for (name, condition), (n, seconds) in many.items():
        out += [((k + lot.random()) / n, name, condition, seconds) for k in range(n)]
    return [row[1:] for row in sorted(out)]


def cost(seconds):
    return seconds + AROUND


def deal(sessions, night, emulators):
    """The night's sessions dealt to its emulators: (emulator, session) in the order each plays them. Those of one version and way stay together;
    a kind of start longer than an emulator's share goes on with the next one."""
    groups = defaultdict(list)
    for s in sessions:
        groups[s[1][:2]].append(s)
    total = sum(cost(s[2]) for s in sessions)
    share = total / emulators
    # The groups laid end to end and cut into equal shares: the seconds each emulator has of each.
    parts, at = defaultdict(dict), 0.0
    for setup in sorted(groups, key=lambda g: (-sum(cost(s[2]) for s in groups[g]), g)):
        left = sum(cost(s[2]) for s in groups[setup])
        while left > 1e-6:
            e = min(emulators - 1, int(at / share + 1e-9))
            take = left if e == emulators - 1 else min(left, (e + 1) * share - at)
            parts[setup][e] = parts[setup].get(e, 0) + take
            at, left = at + take, left - take
    hands = defaultdict(list)
    for setup, has in parts.items():
        used = dict.fromkeys(has, 0.0)
        for s in groups[setup]:
            # To the one that has had the least of its part: in turn, so that a class does not stay with one emulator.
            e = min(used, key=lambda e: ((used[e] + cost(s[2]) / 2) / has[e], (e + night) % emulators))
            used[e] += cost(s[2])
            hands[(e, setup)].append(s)
    out = []
    for e in range(emulators):
        setups = sorted(setup for at, setup in hands if at == e)
        for k in range(len(setups)):
            out += [((e + night) % emulators, s) for s in hands[(e, setups[(k + night) % len(setups)])]]
    return out


def make(parts, emulators, hours, nights=None, first=None, back_pm=100, seed="set", many=None):
    """The rows of a set. `first`: by class, the seed its sessions begin at. `many`: the study's streams in place of parts."""
    first, order = first or {}, spread(many or streams(parts), random.Random(f"{seed}"))
    room = (hours * 3600 - START * math.ceil(hours * 60 / BLOCK_MIN)) * (1000 - back_pm) / 1000 * emulators
    if room <= 0 or not order:
        raise SetError("no time, or no sessions")
    cut, used = [[]], 0
    for s in order:
        if used + cost(s[2]) > room and cut[-1]:
            cut.append([])
            used = 0
        cut[-1].append(s)
        used += cost(s[2])
    if nights and len(cut) > nights:
        raise SetError(f"the sessions need {len(cut)} nights of {hours:g} hours with {emulators} emulators, not {nights}")
    rows, seeds = [], Counter()
    for night, sessions in enumerate(cut):
        for e, (name, condition, seconds) in deal(sessions, night, emulators):
            if many:
                seeds[(name, condition[0])] += 1
                number = seeds[(name, condition[0])]
                rows.append(Row(len(rows), night, e, f"{name}-a{condition[0]}-{number}", name, number, seconds, condition))
                continue
            number = first.get(name, 1) + seeds[name]
            seeds[name] += 1
            over = dict(zip(CONDITION, condition))["over"]
            rows.append(Row(len(rows), night, e, f"{name}{'' if over == '-' else '-' + over}-{number}", name, number, seconds, condition))
    return rows


def write(folder, pool, rows, facts):
    os.makedirs(folder)
    with open(os.path.join(folder, LIST), "x", encoding="ascii") as f:
        f.write("# shapes-set 1\n" + "".join(f"# {k} {v}\n" for k, v in {"pool": pool, **facts}.items()) + "\t".join(COLUMNS) + "\n")
        for r in rows:
            f.write(text(r) + "\n")


def text(r):
    return "\t".join(map(str, (r.place, r.night, r.emulator, r.session, r.name, r.seed, r.seconds, *r.condition)))


def row(line):
    """The row a line of the list holds."""
    v = line.split("\t")
    if len(v) != len(COLUMNS):
        raise SetError(f"not a row of a set: {line}")
    return Row(int(v[0]), int(v[1]), int(v[2]), v[3], v[4], int(v[5]), int(v[6]), tuple(v[7:]))


def read(folder):
    """(what the list's head says, its rows)."""
    with open(os.path.join(folder, LIST), encoding="ascii") as f:
        lines = f.read().split("\n")
    facts, rows = {}, []
    if lines[0] != "# shapes-set 1" or lines[-1] != "":
        raise SetError("not a version-1 set")
    for line in lines[1:-1]:
        if line.startswith("# "):
            key, value = line[2:].split(" ", 1)
            facts[key] = value
        elif line != "\t".join(COLUMNS):
            rows.append(row(line))
    if facts.get("pool") not in (*scoring.SPLITS, "study") or int(facts.get("sessions", -1)) != len(rows) or len({r.session for r in rows}) != len(rows):
        raise SetError("a set cut short, or of no pool, or with one session twice")
    return facts, rows


def seeds_beside(folder, pool):
    """By class, the first seed that no set of the pool beside `folder` has."""
    root, out = os.path.dirname(os.path.abspath(folder)), {}
    for name in sorted(os.listdir(root)) if os.path.isdir(root) else ():
        if os.path.exists(os.path.join(root, name, LIST)):
            facts, rows = read(os.path.join(root, name))
            for r in rows if facts["pool"] == pool else ():
                out[r.name] = max(out.get(r.name, 1), r.seed + 1)
    return out


def runs(folder):
    """The folders of the set's runs, in the order they were begun."""
    at = os.path.join(folder, "runs")
    return sorted((os.path.join(at, name) for name in os.listdir(at)), key=lambda path: (os.path.basename(path).split("-", 1)[-1], path)) if os.path.isdir(at) else []


# What tells of no try of its own: a session never begun, one that a broken run left without a label, and the peer's word on one that the runner's
# line tells of too.
NO_TRY = ("not played", "not labelled", "not whole")


def became(folder, rows):
    """By session: ("kept", its folder), ("given up", the last word), or ("missing", how many tries failed)."""
    words, out = defaultdict(list), {}
    for run in runs(folder):
        for at, name, _, _, what in scoring.ledger([os.path.join(run, "sessions", "x")]):
            words[name].append((at, what))
    unlisted = Counter((r.name, r.condition[0]) for r in rows for _, what in words[r.session] if scoring.UNLISTED in what)
    for r in rows:
        last = {}
        failed = 0
        for at, what in words[r.session]:
            # A fourth try is none, whatever came of it.
            if failed >= TRIES:
                break
            last[at] = what
            failed += not scoring.is_kept(what) and not what.startswith(NO_TRY)
        kept = [at for at, what in last.items() if scoring.is_kept(what) and os.path.exists(os.path.join(at, r.session, "session.json"))]
        if kept:
            out[r.session] = ("kept", os.path.join(kept[0], r.session))
        elif failed >= TRIES:
            out[r.session] = ("given up", words[r.session][-1][1])
        elif unlisted[(r.name, r.condition[0])] >= 2:
            out[r.session] = ("given up", f"its situation ended: recordings {scoring.UNLISTED}")
        else:
            out[r.session] = ("missing", failed)
    return out


def next_block(rows, state, taken, night, emulator, seconds, longest):
    """The next sessions for one emulator, all of one setup, that fit in so many seconds, `longest` of them at the most: its own of this night and
    of the nights before, then what the others have of them, then what the nights after have. Left out: what is `taken`, kept or given up."""
    due = [r for r in rows if r.session not in taken and state[r.session][0] == "missing"]
    turn = lambda r: (r.night > night, r.night <= night and r.emulator != emulator)
    due.sort(key=lambda r: (turn(r), r.place))
    out, used, room = [], START, min(seconds, longest)
    for r in due:
        # Never its own and another's in one block: the other may be about to take them.
        if out and (r.setup != out[0].setup or turn(r) != turn(out[0])):
            continue
        if used + cost(r.seconds) <= room:
            out.append(r)
            used += cost(r.seconds)
    return out


def label_condition(row):
    """The condition the session's label has."""
    c = dict(zip(CONDITION, row.condition))
    return {k: v for k, v in c.items() if v != "-"}


def registered(rows):
    """[[class, condition, sessions], ...]: what a registration names."""
    count = Counter((r.name, tuple(sorted(label_condition(r).items()))) for r in rows)
    return [[name, dict(condition), n] for (name, condition), n in count.items()]


def finished(folders, sizes):
    """The folders of the sessions kept in these sets, where the sets together are what was registered (`sizes`) and none of their sessions is
    still missing. No score is computed before the last session of a class is in, and none on a set that nobody registered."""
    count, kept, missing = Counter(), [], Counter()
    for folder in folders:
        facts, rows = read(folder)
        for name, condition, n in registered(rows):
            count[(name, tuple(sorted(condition.items())))] += n
        state = became(folder, rows)
        kept += [state[r.session][1] for r in rows if state[r.session][0] == "kept"]
        missing.update(r.name for r in rows if state[r.session][0] == "missing")
    want = Counter({(name, tuple(sorted(condition.items()))): n for name, condition, n in sizes})
    if count != want:
        other = sorted({name for name, _ in (count - want) + (want - count)})
        raise SetError(f"not the sessions that were registered: {', '.join(other)}")
    if missing:
        raise SetError("held-out sessions are read once all are in; missing: " + ", ".join(f"{name} {n}" for name, n in sorted(missing.items())))
    return kept


def kept(folder):
    """The folders of the set's sessions that can be scored."""
    _, rows = read(folder)
    return [path for what, path in became(folder, rows).values() if what == "kept"]


def reckon(parts, hours, emulators, back_pm=100):
    many = streams(parts)
    sessions, seconds = sum(n for n, _ in many.values()), sum(n * cost(s) for n, s in many.values())
    nights = len({r.night for r in make(parts, emulators, hours, back_pm=back_pm)})
    return sessions, sum(n * s for n, s in many.values()) / 3600, seconds / 3600, nights


def main(argv=None):
    parser = argparse.ArgumentParser(prog="sets.py", description="One list of a whole set of sessions (lab/shapes/README.md).")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("sizes").add_argument("pool", choices=("training", "heldout"))
    for name in ("make", "reckon"):
        p = commands.add_parser(name)
        if name == "make":
            p.add_argument("set")
        p.add_argument("sizes")
        p.add_argument("--emulators", type=int, default=4)
        p.add_argument("--hours", type=float, default=9)
        p.add_argument("--keep-back", type=int, default=100)
        if name == "make":
            p.add_argument("--pool", choices=("training", "heldout", "trial"), required=True)
            p.add_argument("--nights", type=int)
    p = commands.add_parser("study")
    p.add_argument("set")
    p.add_argument("--emulators", type=int, default=2)
    p.add_argument("--hours", type=float, default=9)
    p.add_argument("--only")
    p.add_argument("--android")
    p.add_argument("--each", type=int)
    p.add_argument("--trial", action="store_true")
    for name in ("status", "folders", "registered"):
        commands.add_parser(name).add_argument("set")
    args = parser.parse_args(argv)
    try:
        if args.command == "sizes":
            print(json.dumps(sizes(args.pool), indent=1))
        elif args.command == "study":
            part = args.only or args.android or args.each
            if part and not args.trial:
                raise SetError("a part of the study is a trial: --trial")
            many = study(args.only and args.only.split(","), args.android and args.android.split(","), args.each)
            rows = make(None, args.emulators, args.hours, back_pm=50, seed="study", many=many)
            nights = rows[-1].night + 1
            write(args.set, "study", rows, {"sessions": len(rows), "nights": nights, "emulators": args.emulators, "hours": f"{args.hours:g}", "trial": "yes" if args.trial else "no"})
            print(f"{len(rows)} sessions, {sum(cost(r.seconds) for r in rows) / 3600:.1f} hours with what is around them: {nights} nights of {args.hours:g} hours with {args.emulators} emulators")
        elif args.command in ("make", "reckon"):
            with open(args.sizes, encoding="utf-8") as f:
                parts = json.load(f)
            n, hours, about, nights = reckon(parts, args.hours, args.emulators, args.keep_back)
            if args.command == "make":
                if args.pool == "training":
                    lacking = [c for c in classes.CLASSES if not any(c in part["classes"] for part in parts)]
                    if lacking:
                        raise SetError(f"no session of {', '.join(lacking)}: the fit asks for every class")
                rows = make(parts, args.emulators, args.hours, args.nights, seeds_beside(args.set, args.pool), args.keep_back, os.path.basename(os.path.abspath(args.set)))
                write(args.set, args.pool, rows, {"sessions": len(rows), "nights": nights, "emulators": args.emulators, "hours": f"{args.hours:g}"})
            print(f"{n} sessions, {hours:.0f} hours of them, {about:.0f} with what is around them: {nights} nights of {args.hours:g} hours with {args.emulators} emulators; "
                  f"kept about {about * KEPT_MB / 1000:.1f} GB")
        else:
            facts, rows = read(args.set)
            state = became(args.set, rows)
            if args.command == "folders":
                for r in rows:
                    if state[r.session][0] == "kept":
                        print(state[r.session][1])
            elif args.command == "registered":
                print(json.dumps(registered(rows)))
            else:
                tell(facts, rows, state)
    except (OSError, ValueError, KeyError, TypeError) as e:
        print(f"sets.py: {type(e).__name__}: {e}", file=sys.stderr)
        return 1
    return 0


def tell(facts, rows, state):
    by = defaultdict(Counter)
    for r in rows:
        by[(r.name, ",".join(f"{k}={v}" for k, v in label_condition(r).items()))][state[r.session][0]] += 1
    print("class\tcondition\tplanned\tkept\tgiven up\tmissing")
    for (name, condition), n in by.items():
        print(name, condition, sum(n.values()), n["kept"], n["given up"], n["missing"], sep="\t")
    all_ = Counter(what for what, _ in state.values())
    left = sum(cost(r.seconds) for r in rows if state[r.session][0] == "missing")
    print(f"# {facts['pool']}: {len(rows)} sessions, {all_['kept']} kept, {all_['given up']} given up, {all_['missing']} missing: "
          f"{math.ceil(left / 3600)} hours of one emulator")
    for r in rows:
        if state[r.session][0] == "given up":
            print(f"# given up: {r.session}: {state[r.session][1]}")


if __name__ == "__main__":
    sys.exit(main())
