#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The shapes lab's offline tools (F2; lab/shapes/README.md): from a packet trace to counts per second, to statements, to
a score table. Python alone, no device.

    python3 -I lab/shapes/shapes.py counts TRACE...              the counts per app and second, as TSV
    python3 -I lab/shapes/shapes.py statements TRACE...          R1's statements
    python3 -I lab/shapes/shapes.py score SESSION...             the score table of labelled sessions (folders)
    python3 -I lab/shapes/shapes.py rules                        the rules' constants and where each comes from, as JSON
    python3 -I lab/shapes/shapes.py synthetic OUT [--seed N] [--sessions N] [--seconds N]
                                                                 made-up sessions of every class, to try the tools

TRACE...: one trace's files, in order. `counts` and `statements` print seconds since the trace's first, never a time of day.
--rules FILE: other constants for R1 and R0, as `rules` prints them. --registration FILE: a registration's, the only way
held-out and external sessions are read; not with --rules.
"""
import argparse
import hashlib
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import classes  # noqa: E402
import counters  # noqa: E402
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
    sessions = [scoring.load(folder) for folder in args.session]
    split = scoring.may_score(sessions, registered)
    if split == "test":
        print("# Made-up sessions: this table tests the tools. It measures no rule.")
    elif split == "training":
        print("# Training sessions: the rules' constants may have been fitted to them. Not an error to cite.")
    print(f"# split={split} r1={json.dumps(rules.asdict(r1))} r0={json.dumps(rules.asdict(r0))}")
    rows, voids = scoring.table(sessions, r1, r0)
    tsv("split", *scoring.COLUMNS)
    for row in rows:
        tsv(split, *scoring.cells(row))
    for name, why in voids:
        print(f"# void: {name}: {why}")


def print_rules(args):
    _, r1, r0 = chosen(args)
    print(json.dumps({"r1": rules.as_json(r1), "r0": rules.as_json(r0)}, indent=2))


def make(args):
    os.makedirs(args.out)
    for number, name in enumerate(classes.CLASSES):
        for i in range(args.sessions):
            trace, steady, audio = synthetic.make(name, args.seed + 1000 * number + i, args.seconds)
            folder = os.path.join(args.out, f"{name}-{i}")
            os.makedirs(folder)
            blob = tracefile.encode(trace)
            with open(os.path.join(folder, "trace-0.bin"), "wb") as f:
                f.write(blob)
            label = {
                "format": 1, "session": f"{name}-{i}", "class": name, "split": "test", "family": "synthetic", "condition": {},
                "uid": synthetic.APP, "from_ms": 0, "to_ms": args.seconds * 1000, "steady_ms": steady, "audio_ms": audio,
                "files": [{"name": "trace-0.bin", "sha256": hashlib.sha256(blob).hexdigest()}],
            }
            with open(os.path.join(folder, "session.json"), "w", encoding="utf-8") as f:
                json.dump(label, f, indent=1)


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
    args = parser.parse_args(argv)
    try:
        args.run(args)
    except (scoring.SessionError, tracefile.TraceError, OSError, KeyError, ValueError) as e:
        print(f"shapes.py: {type(e).__name__}: {e}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
