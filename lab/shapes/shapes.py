#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The shapes lab's offline tools (F2; lab/shapes/README.md): from a packet trace to counts per second, to statements, to
a score table. Python alone, no device.

    python3 -I lab/shapes/shapes.py counts TRACE...              the counts per app and second, as TSV
    python3 -I lab/shapes/shapes.py statements TRACE...          R1's statements
    python3 -I lab/shapes/shapes.py score SESSION... [--mixed]   the score table of labelled sessions (folders; what else lies beside them
                                                                 is passed over). --mixed: sessions of more than one engine, sender or
                                                                 set of tools together, which the table then says
    python3 -I lab/shapes/shapes.py rules                        the rules' constants and where each comes from, as JSON
    python3 -I lab/shapes/shapes.py plans OUT CLASS... --pool training|heldout|trial [--seconds N] [--seed N] [--sessions N]
                                    [--over tcp|tls] [--kept]    plans for the shell app and its peer, one file a session
    python3 -I lab/shapes/shapes.py plans OUT --list ROWS --pool ...     the same for rows of a set's list (sets.py); prints for each session its
                                                                 name, seconds, link, screen and wake lock, tab-separated
    python3 -I lab/shapes/shapes.py label SESSION [--capture FILE [--port N] | --trace FILE...] [--condition KEY=VALUE]... [--by KEY=VALUE]...
                                                                 sets a played session's log beside its packets, and writes its
                                                                 session.json and trace-0.bin beside the log, and its line in the
                                                                 ledger beside its folder
    python3 -I lab/shapes/shapes.py beside SESSION... --capture FILE --uid UID [--port N | --wireguard N]
                                                                 the engine's trace of each session (engine-0.bin in its folder)
                                                                 beside the run's capture, a row a session, and by second in the
                                                                 session's seconds.tsv; its last word goes into the session's label.
                                                                 Of a held-out session that word alone is given
    python3 -I lab/shapes/shapes.py head FILE...                 of one trace's files: records and packets dropped
    python3 -I lab/shapes/shapes.py room PLAN                    the capacity a trace of the plan's session needs
    python3 -I lab/shapes/shapes.py digest                       of the files here that record and label a session, as one word
    python3 -I lab/shapes/shapes.py failed SESSIONS PLAN WORDS   a try's line in the ledger of the folder SESSIONS
    python3 -I lab/shapes/shapes.py close SESSIONS PLANS WORDS   at a run's end: "not played: WORDS" for each session planned that has no line
                                                                 there; prints how many are whole
    python3 -I lab/shapes/shapes.py synthetic OUT [--seed N] [--sessions N] [--seconds N]
                                                                 made-up sessions of every class, to try the tools

TRACE...: one trace's files, in order. `counts` and `statements` print seconds since the trace's first, never a time of day.
--rules FILE: other constants for R1 and R0, as `rules` prints them. --registration FILE: a registration's, the only way a held-out
session is read by any of these commands; not with --rules. **--set SET,** as often as there are sets (sets.py): `score` takes the sessions kept in
them. Of held-out sessions nothing is read before all that were registered are in, so there the sets must be named, by `counts` and
`statements` too.
plans: CLASS is one of classes.py's, or `all`. The pool is the split its sessions will have. Each session has a conversation of its own,
from its seed; --kept takes the first minute of one kept here, for every session, to try the tools where the encoder is missing.
label: SESSION is the folder peer.py made. --by: engine, sender and tools, who made it. --capture is an emulator's -tcpdump file, --trace the files of the engine's.
"""
import argparse
import hashlib
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import applog  # noqa: E402
import beside  # noqa: E402
import capture  # noqa: E402
import classes  # noqa: E402
import counters  # noqa: E402
import peer  # noqa: E402
import plans  # noqa: E402
import rules  # noqa: E402
import scoring  # noqa: E402
import sets  # noqa: E402
import synthetic  # noqa: E402
import tracefile  # noqa: E402


def tsv(*cells):
    print("\t".join(str(c) for c in cells))


def chosen(args):
    """(the registration or None, R1, R0, the limits) of the arguments."""
    if args.registration:
        r = scoring.registration(args.registration)
        return r, r.r1, r.r0, r.limits
    if args.rules:
        with open(args.rules, encoding="utf-8") as f:
            data = json.load(f)
        return None, rules.from_json(rules.R1, data["r1"]), rules.from_json(rules.R0, data["r0"]), rules.from_json(scoring.Limits, data["limits"])
    return None, rules.R1(), rules.R0(), scoring.Limits()


def opened(paths, registered, of=()):
    """The trace in `paths`; refused where a session's folder holds it and the session is held out, but for registered rules and
    once the sets `of` which it is one are whole."""
    pools = set()
    for folder in {os.path.dirname(os.path.abspath(path)) for path in paths}:
        if os.path.exists(os.path.join(folder, "session.json")):
            pools.add(scoring.load_label(folder)["split"])
        if os.path.exists(os.path.join(folder, "session.plan")):
            with open(os.path.join(folder, "session.plan"), encoding="ascii") as f:
                pools.add(plans.parse(f.read()).made["pool"])
    trace = tracefile.read(paths)
    if "heldout" in pools and (registered is None or trace.wall_start <= registered.registered_ms):
        raise scoring.SessionError("a held-out trace is read only by rules registered before it (--registration)")
    if "heldout" in pools and not {os.path.dirname(os.path.realpath(path)) for path in paths} <= {os.path.realpath(f) for f in sets.finished(of, registered.sizes)}:
        raise scoring.SessionError("a held-out trace of no set that is named (--set)")
    return trace


def counts(args):
    registered, r1, _, _ = chosen(args)
    trace = opened(args.trace, registered, args.set)
    tsv("run", "second", "uid", "up", "small", "down", "up_bytes", "down_bytes", "up_wire", "down_wire")
    for i, run in enumerate(counters.derive(trace.events, r1.small_max, r1.counting)):
        for uid in sorted(run.apps, key=lambda u: -1 if u is None else u):
            for second, c in sorted(run.apps[uid].items()):
                tsv(i, second - run.first, "-" if uid is None else uid, c.up, c.small, c.down, c.up_bytes, c.down_bytes, c.up_wire, c.down_wire)


def statements(args):
    registered, r1, _, _ = chosen(args)
    trace = opened(args.trace, registered, args.set)
    tsv("run", "uid", "first", "stated", "end", "packets_per_s", "kbit_per_s")
    for i, run in enumerate(counters.derive(trace.events, r1.small_max, r1.counting)):
        for s in rules.statements(run, r1):
            seconds = s.end - s.first
            tsv(i, s.uid, s.first - run.first, s.stated - run.first, s.end - run.first, round(s.packets / seconds), round(s.bytes * 8 / 1000 / seconds))


WORDS = {
    "test": "# Made-up sessions: this table tests the tools. It measures no rule.",
    "trial": "# Trial sessions: played to try the chain. No figure of them is an error.",
    "training": "# Training sessions: the rules' constants may have been fitted to them. Not an error to cite.",
    "heldout": "# Held-out sessions, by rules registered before them.",
}


def gathered(args, registered):
    """(the labels, their split, their makes) of the sessions a table is asked of, `args.session` and those of `args.set`, whose folders are then all in
    `args.session`. Refused: what may not be read, held-out sessions but as the whole sets registered, and two makes unsaid."""
    # `SESSIONS/*` holds the ledger too.
    args.session = [folder for folder in args.session if os.path.isdir(folder) or not os.path.exists(folder)] + [folder for one in args.set for folder in sets.kept(one)]
    labels = [scoring.load_label(folder) for folder in args.session]
    split = scoring.may_read(labels, registered)
    if split == "heldout" and sorted(map(os.path.realpath, args.session)) != sorted(map(os.path.realpath, sets.finished(args.set, registered.sizes))):
        raise scoring.SessionError("held-out sessions are scored as whole sets, all of them (--set)")
    return labels, split, scoring.one_make(labels, args.mixed or split in ("trial", "test"))


def score(args):
    registered, r1, r0, limits = chosen(args)
    labels, split, made = gathered(args, registered)
    # One trace at a time in memory: a night's are gigabytes.
    rows, voids = scoring.table((scoring.after(scoring.load(folder), registered) for folder in args.session), r1, r0, limits)
    print(WORDS[split])
    print(f"# split={split} r1={json.dumps(rules.asdict(r1))} r0={json.dumps(rules.asdict(r0))} limits={json.dumps(rules.asdict(limits))}")
    tsv("split", *scoring.COLUMNS)
    for row in rows:
        tsv(split, *scoring.cells(row))
    not_shown(args, labels, made, voids)


def not_shown(args, labels, made, voids):
    """What stands under a table: the sessions void, who made them all, and every try that the table does not show."""
    for name, why in voids:
        print(f"# void: {name}: {why}")
    for m in made:
        if set(m) != {"-"}:
            print("# made by: " + ", ".join(f"{k} {v}" for k, v in zip(scoring.BY, m)))
    given = [label["session"] for label in labels]
    beside_them = scoring.also_played(args.session, given, [os.path.join(run, "sessions") for one in args.set for run in sets.runs(one)])
    for _, name, *rest in beside_them:
        print(f"# {'another try of one in this table' if name in given else 'played and not in this table'}: {name}: {' '.join(rest)}")


def print_rules(args):
    _, r1, r0, limits = chosen(args)
    print(json.dumps({"r1": rules.as_json(r1), "r0": rules.as_json(r0), "limits": rules.as_json(limits)}, indent=2))


def keep(folder, trace, label):
    """Writes a session's trace and its label into its folder, neither over an older one."""
    blob = tracefile.encode(trace)
    label["files"] = [{"name": "trace-0.bin", "sha256": hashlib.sha256(blob).hexdigest()}]
    scoring.check_label(label)
    with open(os.path.join(folder, "trace-0.bin"), "xb") as f:
        f.write(blob)
    with open(os.path.join(folder, "session.json"), "x", encoding="utf-8") as f:
        json.dump(label, f, indent=1)


def make(args):
    os.makedirs(args.out)
    for name in classes.CLASSES:
        for seed in range(args.seed, args.seed + args.sessions):
            trace, plan, label = synthetic.make(name, seed, args.seconds)
            folder = os.path.join(args.out, plan.session)
            os.makedirs(folder)
            keep(folder, trace, label)


SPOKEN = {name for name in classes.CLASSES if name.startswith(("voice-", "liveroom-")) or name in ("dictation-opus", "videocall", "push-to-talk")} - {"voice-message"}


TRANSPORT = {None: None, "-": None, "tcp": "t", "tls": "s"}


def make_plan(args, name, seed, seconds, session, over):
    voice = None if args.kept or name not in SPOKEN else plans.speech.Conversation(args.pool, f"{name} {seed}", seconds)
    plan = plans.make(name, seed, seconds, session, over, args.pool, voice)
    with open(os.path.join(args.out, session + ".plan"), "x", encoding="ascii") as f:
        f.write(plan.text())


def make_plans(args):
    os.makedirs(args.out, exist_ok=True)
    if bool(args.classes) == bool(args.list):
        raise plans.PlanError("classes, or a list's rows")
    if args.list:
        with open(args.list, encoding="ascii") as f:
            rows = [sets.row(line) for line in f.read().splitlines()]
        for r in rows:
            c = dict(zip(sets.CONDITION, r.condition))
            make_plan(args, r.name, r.seed, r.seconds, r.session, TRANSPORT[c["over"]])
            print(r.session, r.seconds, c["link"], c["screen"], c["awake"], sep="\t")
        return
    over = TRANSPORT[args.over]
    for name in classes.CLASSES if args.classes == ["all"] else args.classes:
        if name not in classes.CLASSES:
            raise plans.PlanError(f"unknown class {name}")
        if over and name.startswith("acks-"):
            print(f"{name}: it has a transport of its own, no plan over {args.over}", file=sys.stderr)
            continue
        for seed in range(args.seed, args.seed + args.sessions):
            session = f"{name}{'-' + args.over if over else ''}-{seed}"
            make_plan(args, name, seed, args.seconds, session, over)
            print(session)


def label(args):
    def text(name):
        with open(os.path.join(args.session, name), encoding="ascii") as f:
            return f.read()

    plan = plans.parse(text("session.plan"))
    told = lambda what: scoring.write_ledger(args.session, plan.session, plan.name, plan.made["pool"], what)
    try:
        log = applog.parse(text("app.log"))
        applog.check(log, plan)
        if args.capture:
            with open(args.capture, "rb") as f:
                trace = capture.trace(f.read(), args.port, args.uid)
        else:
            trace = tracefile.read(args.trace)
        fit = applog.match(log, plan, trace, args.uid)
        print(f"{plan.session}: sends: {len(log.sent)} made, {len(log.late)} left out for lateness, {len(log.failed)} failed; {fit.datagrams} datagrams matched, "
              f"{fit.uncounted} not counted, counted within {fit.lag_us / 1000:.1f} ms")
        if fit.problems:
            raise applog.LogError(f"{plan.session}: {'; '.join(fit.problems)}")
        short = applog.shortfalls(log, plan, fit)
        trace, fit = applog.within(trace, fit, plan)
        made = applog.label(log, plan, fit, args.uid, [], dict(c.split("=", 1) for c in args.condition), by=dict(b.split("=", 1) for b in args.by))
        keep(args.session, trace, made)
        void = scoring.void(scoring.Session(made, trace))
    except (OSError, ValueError) as e:
        told(f"no label: {e}")
        raise
    what = f"void: {void}" if void else "fits, but " + ", ".join(short) if short else "whole"
    told(what)
    print(f"{plan.session}: {what}")


def print_beside(args):
    with open(args.capture, "rb") as f:
        blob = f.read()
    captured = capture.tunnelled(blob, args.wireguard, args.uid) if args.wireguard else capture.trace(blob, args.port, args.uid)
    tsv(*beside.COLUMNS)
    for folder in args.session:
        with open(os.path.join(folder, "session.plan"), encoding="ascii") as f:
            plan = plans.parse(f.read())
        try:
            with open(os.path.join(folder, "app.log"), encoding="ascii") as f:
                log = applog.parse(f.read())
            applog.check(log, plan)
            b = beside.compare(tracefile.read([os.path.join(folder, "engine-0.bin")]), log, plan, args.uid, captured, bool(args.wireguard))
        except (OSError, ValueError) as e:
            tsv(plan.session, plan.name, *["-"] * (len(beside.COLUMNS) - 3), f"{scoring.NOT_COMPARED}: {e}")
            compared(folder, f"{scoring.NOT_COMPARED}: {e}")
            continue
        compared(folder, "; ".join(b.why) or "same")
        if plan.made["pool"] == "heldout":
            # Whether the engine counted rightly must be known before any score; how much was counted in which second is not to be seen yet.
            tsv(plan.session, plan.name, *["-"] * (len(beside.COLUMNS) - 3), "; ".join(b.why) or "same")
            continue
        tsv(*beside.cells(plan, b))
        with open(os.path.join(folder, "seconds.tsv"), "w", encoding="ascii") as f:
            f.writelines("\t".join(map(str, line)) + "\n" for line in beside.by_second(b))


def compared(folder, words):
    """Writes into the session's label, if it has one, what the capture has beside it; and into the ledger where that voids it."""
    path = os.path.join(folder, "session.json")
    if not os.path.exists(path):
        return
    label = scoring.load_label(folder)
    label["beside"] = " ".join(words.split())
    scoring.check_label(label)
    with open(path + ".new", "w", encoding="utf-8") as f:
        json.dump(label, f, indent=1)
    os.replace(path + ".new", path)
    if scoring.differs(label):
        scoring.write_ledger(folder, label["session"], label["class"], label["split"], f"void: the engine's count is not the capture's: {label['beside']}")


def digest(args):
    """The SHA-256 of these files' names and hashes, its first 16 digits: every program here but the tests and their stand-ins."""
    names = [n for n in os.listdir(HERE) if (n.endswith((".py", ".sh")) or n == "programs.tsv") and not n.startswith(("test", "standins"))]
    names += [f"../sensor-log/{n}" for n in ("check.py", "check_ops.py")]  # study.py reads the observer's lines by them
    names += [f"speech/{n}" for n in os.listdir(os.path.join(HERE, "speech")) if n.endswith((".py", ".tsv", ".sha256"))]
    whole = hashlib.sha256()
    for name in sorted(names):
        with open(os.path.join(HERE, name), "rb") as f:
            whole.update(f"{hashlib.sha256(f.read()).hexdigest()} {name}\n".encode("ascii"))
    print(whole.hexdigest()[:16])


def failed(args):
    with open(args.plan, encoding="ascii") as f:
        plan = plans.parse(f.read())
    scoring.write_ledger(os.path.join(args.sessions, plan.session), plan.session, plan.name, plan.made["pool"], " ".join(args.words))


def close(args):
    last = {}
    for _, name, _, _, what in scoring.ledger([os.path.join(args.sessions, "x")]):
        last[name] = what
    for name in sorted(os.listdir(args.plans)):
        with open(os.path.join(args.plans, name), encoding="ascii") as f:
            plan = plans.parse(f.read())
        if plan.session not in last:
            scoring.write_ledger(os.path.join(args.sessions, plan.session), plan.session, plan.name, plan.made["pool"], "not played: " + " ".join(args.words))
    print(sum(1 for what in last.values() if what == "whole"))


def head(args):
    trace = tracefile.read(args.trace)
    tsv(len(trace.events), trace.dropped)


MOST_ROOM, LEAST_ROOM = 1_048_576, 262_144


def room(plan, text):
    """How many records a trace of the plan's session may take, more rather than less: a packet a datagram; on a connection each
    1,000 bytes, acknowledged; the plan itself and the log, which is as long again; a quarter more, and what opens and closes."""
    due = sum(1 if s.channel == "u" else 2 * (s.size // 1000 + 1) for s in plan.sends)
    due += sum(1 for s in plan.sends if s.side == plans.PEER and s.channel == "u") // min((every for _, every, _ in plan.replies), default=1 << 60)
    return max(LEAST_ROOM, (due + 4 * len(text) // 1000) * 5 // 4 + 2000)


def print_room(args):
    with open(args.plan, encoding="ascii") as f:
        text = f.read()
    n = room(plans.parse(text), text)
    if n > MOST_ROOM:
        raise plans.PlanError(f"its trace may need {n} records, and the engine's most is {MOST_ROOM}: a shorter session")
    print(n)


def main(argv=None):
    parser = argparse.ArgumentParser(prog="shapes.py", description="The shapes lab's offline tools (lab/shapes/README.md).")
    commands = parser.add_subparsers(dest="command", required=True)
    for name, run, what in (("counts", counts, "trace"), ("statements", statements, "trace"), ("score", score, "session"), ("rules", print_rules, None)):
        p = commands.add_parser(name)
        given = p.add_mutually_exclusive_group()
        given.add_argument("--rules")
        given.add_argument("--registration")
        if what:
            p.add_argument(what, nargs="*" if name == "score" else "+")
            p.add_argument("--set", action="append", default=[])
        if name == "score":
            p.add_argument("--mixed", action="store_true")
        p.set_defaults(run=run)
    p = commands.add_parser("synthetic")
    p.add_argument("out")
    p.add_argument("--seed", type=int, default=1)
    p.add_argument("--sessions", type=int, default=3)
    p.add_argument("--seconds", type=int, default=120)
    p.set_defaults(run=make)
    p = commands.add_parser("plans")
    p.add_argument("out")
    p.add_argument("classes", nargs="*")
    p.add_argument("--list")
    p.add_argument("--seconds", type=int, default=300)
    p.add_argument("--seed", type=int, default=1)
    p.add_argument("--sessions", type=int, default=1)
    p.add_argument("--over", choices=("tcp", "tls"))
    p.add_argument("--pool", choices=plans.POOLS, required=True)
    p.add_argument("--kept", action="store_true")
    p.set_defaults(run=make_plans)
    p = commands.add_parser("label")
    p.add_argument("session")
    given = p.add_mutually_exclusive_group(required=True)
    given.add_argument("--capture")
    given.add_argument("--trace", nargs="+")
    p.add_argument("--port", type=int, default=peer.PORT)
    p.add_argument("--uid", type=int, default=synthetic.APP)
    p.add_argument("--condition", action="append", default=[])
    p.add_argument("--by", action="append", default=[])
    p.set_defaults(run=label)
    p = commands.add_parser("beside")
    p.add_argument("session", nargs="+")
    p.add_argument("--capture", required=True)
    p.add_argument("--uid", type=int, required=True)
    p.add_argument("--port", type=int, default=peer.PORT)
    p.add_argument("--wireguard", type=int)
    p.set_defaults(run=print_beside)
    p = commands.add_parser("head")
    p.add_argument("trace", nargs="+")
    p.set_defaults(run=head)
    p = commands.add_parser("digest")
    p.set_defaults(run=digest)
    for name, run, other in (("failed", failed, "plan"), ("close", close, "plans")):
        p = commands.add_parser(name)
        p.add_argument("sessions")
        p.add_argument(other)
        p.add_argument("words", nargs="+")
        p.set_defaults(run=run)
    p = commands.add_parser("room")
    p.add_argument("plan")
    p.set_defaults(run=print_room)
    args = parser.parse_args(argv)
    try:
        args.run(args)
    except (scoring.SessionError, OSError, KeyError, ValueError) as e:
        print(f"shapes.py: {type(e).__name__}: {e}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
