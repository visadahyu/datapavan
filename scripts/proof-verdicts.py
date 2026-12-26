#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Holds the engine's reading of Sigsum's proofs to the two tools of others: sigsum-verify (Go) and sigsum-c-verify (C).

Each proof and policy of core/engine/testdata/transparency is given to both tools, and what they answer is recorded in
verdicts.tsv there, by the vector's SHA-256. The engine's tests and scripts/sigsum_ref.py read expected.tsv, which is
written by hand; this script holds expected.tsv to the tools, and allows a difference only where the row names one.

    scripts/proof-verdicts.py --recorded         with no tool: the record is of today's vectors, and agrees with the tables
                                                 (check.sh data)
    scripts/proof-verdicts.py --check            asks both tools again: their answers are the recorded ones
    scripts/proof-verdicts.py --write            records them
    scripts/proof-verdicts.py --random N [--engine PROGRAM]
                                                 N made-up trees, some damaged, through both tools, scripts/sigsum_ref.py
                                                 and the engine (its example `proof`): all must agree

The tools are Debian's packages sigsum-go and sigsum-c.
"""
import argparse
import hashlib
import pathlib
import random
import subprocess
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts"))
import sigsum_ref as ref  # noqa: E402

VECTORS, RECORD = ref.VECTORS, ref.VECTORS / "verdicts.tsv"
TOOLS = ("sigsum-verify", "sigsum-c-verify")
# Where a tool answers otherwise than the tables on purpose, by the word in their "tools" column: what the tools do.
PROOF_DIFFERENCES = {"moved": ("no", "no"), "limit": ("yes", "any"), "ended": ("yes", "yes"),
                     "c-length": ("yes", "no"), "c-empty-line": ("no", "yes")}
POLICY_DIFFERENCES = {"two-witnesses": ("yes", "yes"), "limit": ("yes", "any"), "line": ("yes", "any"),
                      "number": ("yes", "any"), "weak-key": ("yes", "any")}


def ask(tool, work, key, policy, proof, file_hash):
    """Whether [tool] takes the proof. A tool that ends by a signal is a failure of its own."""
    (work / "key").write_text("ssh-ed25519 " + ref.base64.b64encode(b"\0\0\0\x0bssh-ed25519\0\0\0\x20" + key).decode() + " a\n")
    (work / "policy").write_bytes(policy)
    (work / "proof").write_bytes(proof)
    done = subprocess.run([tool, "--raw-hash", "-k", work / "key", "-p", work / "policy", work / "proof"],
                          input=file_hash, capture_output=True)
    if done.returncode not in (0, 1):
        sys.exit(f"{tool} ended with {done.returncode}: {done.stderr.decode(errors='replace')[-300:]}")
    return "yes" if done.returncode == 0 else "no"


def expected():
    """(kind, name, content's SHA-256, what to ask, the tables' answer, the difference named) of every row. The tools are
    asked of one file and one policy at a time, so a row is one question for each pair, and yes where any is."""
    made = ref.Made()
    for row in ref.read_table(VECTORS / "expected.tsv", 11):
        name, asked, keys, about, verdict, tools = *row[:5], row[9]
        text = (VECTORS / "proofs" / f"{name}.proof").read_bytes()
        keys = [made.keys[key][1] if key in made.keys else bytes.fromhex(key) for key in keys.split(",")]
        questions = [(key, ref.policy_of(policy.split("@")[0]), text, ref.file_hash_of(file))
                     for policy in asked.split(",") for file in about.split(",") for key in keys]
        yield "proof", f"{name} {asked} {about} {len(keys)}", ref.sha256(text).hex(), questions, verdict == "OK", tools
    # A policy is asked with a proof that five witnesses saw: only one it cannot read, or that wants others, refuses it.
    text = (VECTORS / "proofs/seen-by-all.proof").read_bytes()
    this = ref.file_hash_of("this.bin")
    for name, verdict, tools, _ in ref.read_table(VECTORS / "policies.tsv", 4):
        policy = ref.policy_of(name)
        reads = verdict == "READ" and name != "sigsum-go"
        yield "policy", name, ref.sha256(policy).hex(), [(made.keys["submit"][1], policy, text, this)], reads, tools


def answers():
    """The tools' answers to every row, and their versions."""
    versions = [subprocess.run([tool, "--version"], capture_output=True, text=True) for tool in TOOLS]
    versions = [(done.stdout + done.stderr).split("\n")[0].strip() for done in versions]
    rows = []
    with tempfile.TemporaryDirectory() as work:
        for kind, name, content, questions, _, _ in expected():
            told = [max(ask(tool, pathlib.Path(work), *question) for question in questions) for tool in TOOLS]
            rows.append([kind, name, content, *told])
    return versions, rows


def wants(kind, taken, difference):
    """What the two tools are to answer: "any" where only the first one's answer is part of the difference."""
    return (PROOF_DIFFERENCES if kind == "proof" else POLICY_DIFFERENCES).get(difference) or ("yes" if taken else "no",) * 2


def judge(rows, wanted=None):
    """The rows against the tables: each answer the tables', or the difference its row names."""
    failures, wanted = [], wanted or list(expected())
    if [(row[0], row[1], row[2]) for row in rows] != [(row[0], row[1], row[2]) for row in wanted]:
        gone = {tuple(row[:3]) for row in rows} ^ {tuple(row[:3]) for row in wanted}
        return [f"the record is not of today's vectors: {sorted(gone)[:3]}"]
    for (kind, name, _, *told), (*_, taken, difference) in zip(rows, wanted):
        want = wants(kind, taken, difference)
        if any(answer != one and one != "any" for answer, one in zip(told, want)):
            failures.append(f"{kind} {name}: the tables say {'yes' if taken else 'no'} ({difference}), the tools {told}")
        if difference != "-" and all(answer == ("yes" if taken else "no") for answer in told):
            failures.append(f"{kind} {name}: names the difference {difference!r}, and there is none")
    return failures


def read_record():
    return ref.read_table(RECORD, 5)


HEAD = """# SPDX-License-Identifier: CC0-1.0
# What two tools of others answer for each vector (scripts/proof-verdicts.py --write). Not written by hand.
# {}
# {}
# kind\tvector and what was asked\tits SHA-256\tsigsum-verify\tsigsum-c-verify
"""


def damaged(chance, text):
    """[text] with one thing about it changed, or as it is."""
    lines, how = text.split("\n"), chance.randrange(9)
    if how == 0:
        at = chance.randrange(len(text))
        return text[:at] + chance.choice("0123456789abcdef \n=") + text[at + 1:]
    if how == 1:
        at = chance.randrange(len(lines))
        return "\n".join(lines[:at] + lines[at + 1:])
    if how == 2:
        one, two = chance.randrange(len(lines)), chance.randrange(len(lines))
        lines[one], lines[two] = lines[two], lines[one]
        return "\n".join(lines)
    if how == 3:
        at = chance.randrange(len(lines))
        return "\n".join(lines[:at] + [lines[at]] + lines[at:])
    return text


def at_random(count, engine, seed):
    chance, made, failures, taken, known = random.Random(seed), ref.Made(), [], 0, 0
    policies = {name: ref.policy_of(name) for name in ("test", "nested", "all", "two-logs")}
    print(f"seed {seed}")
    with tempfile.TemporaryDirectory() as folder:
        work = pathlib.Path(folder)
        for at in range(count):
            file_hash = ref.sha256(b"file %d %d" % (seed, at))
            size = chance.choice((chance.randint(1, 9), chance.randint(1, 300)))
            seen = [(name, chance.randint(ref.FIRST_TIME, ref.LAST_TIME)) for name in ("w1", "w2", "w3", "w4", "w5", "stranger1") if chance.random() < 0.7]
            chance.shuffle(seen)
            text = damaged(chance, made.proof(file_hash, size, chance.randrange(size), seen=seen, log=chance.choice(("log", "log", "log", "other-log")))).encode()
            name = chance.choice(sorted(policies))
            asked = file_hash if chance.random() < 0.95 else ref.sha256(b"another")
            told = {tool: ask(tool, work, made.keys["submit"][1], policies[name], text, asked) for tool in TOOLS}

            def read(proof):
                try:
                    found = ref.verify(proof, [asked], [made.keys["submit"][1]], [(ref.Policy(policies[name]), None)])
                    return "yes", f"OK 0 0 {found[3] or '-'} {found[4]}"
                except ref.Refused as refused:
                    return "no", str(refused)
            told["sigsum_ref.py"], line = read(text)
            if told["sigsum-c-verify"] == "yes" and line == "DAMAGED" and text.endswith(b"\n\n") and read(text[:-1])[0] == "yes":
                # The one difference that damage can make here: "c-empty-line", an empty line after a tree of one.
                known, told["sigsum-c-verify"] = known + 1, "no"
            if engine:
                (work / "proof").write_bytes(text)
                (work / "policy").write_bytes(policies[name])
                done = subprocess.run([engine, work / "proof", asked.hex(), made.keys["submit"][1].hex(), work / "policy"], capture_output=True, text=True, check=True)
                told["engine"] = "yes" if done.stdout.startswith("OK ") else "no"
                if done.stdout.strip() != line:
                    failures.append(f"{at}: the engine says {done.stdout.strip()!r}, sigsum_ref.py {line!r}")
            taken += told["sigsum_ref.py"] == "yes"
            if len(set(told.values())) != 1:
                failures.append(f"{at} under {name}: {told}\n{text.decode(errors='replace')}")
    # A run in which nearly all pass, or none, asked little.
    if not count // 5 < taken < count * 9 // 10:
        failures.append(f"{taken} of {count} were taken: this run asked too little")
    return failures, taken, known


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    what = parser.add_mutually_exclusive_group(required=True)
    what.add_argument("--recorded", action="store_true")
    what.add_argument("--check", action="store_true")
    what.add_argument("--write", action="store_true")
    what.add_argument("--random", type=int, metavar="N")
    parser.add_argument("--engine")
    parser.add_argument("--seed", type=int, default=None)
    args = parser.parse_args()
    if args.random:
        failures, taken, known = at_random(args.random, args.engine, args.seed if args.seed is not None else random.SystemRandom().randrange(1 << 32))
        said = f"{args.random} made-up trees, {taken} of them taken, and every reading agrees" + (f", but for sigsum-c-verify's empty line in {known}" if known else "")
    elif args.recorded:
        rows, wanted = read_record(), list(expected())
        # The judge itself: with any one answer turned round, it must fail.
        for at, row in enumerate(rows):
            for tool, want in enumerate(wants(row[0], *wanted[at][4:]), 3):
                turned = [*row[:tool], "no" if row[tool] == "yes" else "yes", *row[tool + 1:]]
                if want != "any" and not judge(rows[:at] + [turned] + rows[at + 1:], wanted):
                    sys.exit(f"proof-verdicts.py: the judge does not see {row[1]} turned round")
        failures, said = judge(rows), f"the tables agree with what two tools of others answered for {len(rows)} vectors"
    else:
        versions, rows = answers()
        failures = judge(rows)
        if args.write and not failures:
            RECORD.write_text(HEAD.format(*versions) + "".join("\t".join(row) + "\n" for row in rows))
        elif args.check and rows != read_record():
            failures.append("the tools answer otherwise than recorded")
        said = f"{', '.join(versions)}: {len(rows)} vectors asked"
    for failure in failures:
        print(f"proof-verdicts.py: {failure}", file=sys.stderr)
    if failures:
        sys.exit(1)
    print(f"ok: {said}")


if __name__ == "__main__":
    main()
