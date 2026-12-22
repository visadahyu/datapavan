#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The shapes lab's offline tools (F2; lab/shapes/README.md): from a packet trace to counts per second, to statements, to
a score table. Python alone, no device.

    python3 -I lab/shapes/shapes.py counts TRACE...              the counts per app and second, as TSV
    python3 -I lab/shapes/shapes.py statements TRACE...          R1's statements
    python3 -I lab/shapes/shapes.py score SESSION...             the score table of labelled sessions (folders)
    python3 -I lab/shapes/shapes.py rules                        the rules' constants and where each comes from, as JSON
    python3 -I lab/shapes/shapes.py plans OUT CLASS... [--seconds N] [--seed N] [--sessions N] [--over tcp|tls] [--speech DIR]
                                                                 plans for the shell app and its peer, one file a session
    python3 -I lab/shapes/shapes.py label SESSION [--capture FILE [--port N] | --trace FILE...] [--split training]
                                    [--condition KEY=VALUE]...   sets a played session's log beside its packets, and writes its
                                                                 session.json and trace-0.bin beside the log
    python3 -I lab/shapes/shapes.py synthetic OUT [--seed N] [--sessions N] [--seconds N]
                                                                 made-up sessions of every class, to try the tools

TRACE...: one trace's files, in order. `counts` and `statements` print seconds since the trace's first, never a time of day.
--rules FILE: other constants for R1 and R0, as `rules` prints them. --registration FILE: a registration's, the only way
held-out and external sessions are read; not with --rules.
plans: CLASS is one of classes.py's, or `all`. --speech: the folder speech/speech.py made; by default the first minute kept here.
label: SESSION is the folder peer.py made. --capture is an emulator's -tcpdump file, --trace the files of the engine's.
"""
import argparse
import hashlib
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import applog  # noqa: E402
import capture  # noqa: E402
import classes  # noqa: E402
import counters  # noqa: E402
import peer  # noqa: E402
import plans  # noqa: E402
import rules  # noqa: E402
import scoring  # noqa: E402
import synthetic  # noqa: E402
import tracefile  # noqa: E402


def tsv(*cells):
    print("\t".join(str(c) for c in cells))


def chosen(args):
    """(registered_ms or None, R1, R0) of the arguments."""
    if args.registration:
        return scoring.registration(args.registration)
    if args.rules:
        with open(args.rules, encoding="utf-8") as f:
            data = json.load(f)
        return None, rules.from_json(rules.R1, data["r1"]), rules.from_json(rules.R0, data["r0"])
    return None, rules.R1(), rules.R0()


def counts(args):
    _, r1, _ = chosen(args)
    trace = tracefile.read(args.trace)
    tsv("run", "second", "uid", "up", "small", "down", "up_bytes", "down_bytes", "up_wire", "down_wire")
    for i, run in enumerate(counters.derive(trace.events, r1.small_max, r1.counting)):
        for uid in sorted(run.apps, key=lambda u: -1 if u is None else u):
            for second, c in sorted(run.apps[uid].items()):
                tsv(i, second - run.first, "-" if uid is None else uid, c.up, c.small, c.down, c.up_bytes, c.down_bytes, c.up_wire, c.down_wire)


def statements(args):
    _, r1, _ = chosen(args)
    trace = tracefile.read(args.trace)
    tsv("run", "uid", "first", "stated", "end", "packets_per_s", "kbit_per_s")
    for i, run in enumerate(counters.derive(trace.events, r1.small_max, r1.counting)):
        for s in rules.statements(run, r1):
            seconds = s.end - s.first
            tsv(i, s.uid, s.first - run.first, s.stated - run.first, s.end - run.first, round(s.packets / seconds), round(s.bytes * 8 / 1000 / seconds))


def score(args):
    registered, r1, r0 = chosen(args)
    split = scoring.may_score([scoring.load_label(folder) for folder in args.session], registered)
    # One trace at a time in memory: a night's are gigabytes.
    rows, voids = scoring.table((scoring.recorded_after(scoring.load(folder), registered) for folder in args.session), r1, r0)
    if split == "test":
        print("# Made-up sessions: this table tests the tools. It measures no rule.")
    elif split == "training":
        print("# Training sessions: the rules' constants may have been fitted to them. Not an error to cite.")
    print(f"# split={split} r1={json.dumps(rules.asdict(r1))} r0={json.dumps(rules.asdict(r0))}")
    tsv("split", *scoring.COLUMNS)
    for row in rows:
        tsv(split, *scoring.cells(row))
    for name, why in voids:
        print(f"# void: {name}: {why}")


def print_rules(args):
    _, r1, r0 = chosen(args)
    print(json.dumps({"r1": rules.as_json(r1), "r0": rules.as_json(r0)}, indent=2))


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


def make_plans(args):
    os.makedirs(args.out, exist_ok=True)
    over = {None: None, "tcp": "t", "tls": "s"}[args.over]
    for name in classes.CLASSES if args.classes == ["all"] else args.classes:
        if name not in classes.CLASSES:
            raise plans.PlanError(f"unknown class {name}")
        if over and name.startswith("acks-"):
            print(f"{name}: it has a transport of its own, no plan over {args.over}")
            continue
        for seed in range(args.seed, args.seed + args.sessions):
            session = f"{name}{'-' + args.over if over else ''}-{seed}"
            plan = plans.make(name, seed, args.seconds, session, over, args.speech or plans.speech.TABLES)
            with open(os.path.join(args.out, session + ".plan"), "x", encoding="ascii") as f:
                f.write(plan.text())
            print(session)


def label(args):
    def text(name):
        with open(os.path.join(args.session, name), encoding="ascii") as f:
            return f.read()

    plan, log = plans.parse(text("session.plan")), applog.parse(text("app.log"))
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
    keep(args.session, trace, applog.label(log, plan, fit, args.split, args.uid, [], dict(c.split("=", 1) for c in args.condition)))
    print(f"{plan.session}: {'fits, but ' + ', '.join(short) if short else 'whole'}")


def main(argv=None):
    parser = argparse.ArgumentParser(prog="shapes.py", description="The shapes lab's offline tools (lab/shapes/README.md).")
    commands = parser.add_subparsers(dest="command", required=True)
    for name, run, what in (("counts", counts, "trace"), ("statements", statements, "trace"), ("score", score, "session"), ("rules", print_rules, None)):
        p = commands.add_parser(name)
        given = p.add_mutually_exclusive_group()
        given.add_argument("--rules")
        given.add_argument("--registration")
        if what:
            p.add_argument(what, nargs="+")
        p.set_defaults(run=run)
    p = commands.add_parser("synthetic")
    p.add_argument("out")
    p.add_argument("--seed", type=int, default=1)
    p.add_argument("--sessions", type=int, default=3)
    p.add_argument("--seconds", type=int, default=120)
    p.set_defaults(run=make)
    p = commands.add_parser("plans")
    p.add_argument("out")
    p.add_argument("classes", nargs="+")
    p.add_argument("--seconds", type=int, default=300)
    p.add_argument("--seed", type=int, default=1)
    p.add_argument("--sessions", type=int, default=1)
    p.add_argument("--over", choices=("tcp", "tls"))
    p.add_argument("--speech")
    p.set_defaults(run=make_plans)
    p = commands.add_parser("label")
    p.add_argument("session")
    given = p.add_mutually_exclusive_group(required=True)
    given.add_argument("--capture")
    given.add_argument("--trace", nargs="+")
    p.add_argument("--port", type=int, default=peer.PORT)
    p.add_argument("--uid", type=int, default=synthetic.APP)
    p.add_argument("--split", choices=scoring.SPLITS[:3], default="training")
    p.add_argument("--condition", action="append", default=[])
    p.set_defaults(run=label)
    args = parser.parse_args(argv)
    try:
        args.run(args)
    except (scoring.SessionError, OSError, KeyError, ValueError) as e:
        print(f"shapes.py: {type(e).__name__}: {e}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
