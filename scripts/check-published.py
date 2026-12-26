#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Checks the project's own list of the files it entered in the public record, and writes the list a data pack carries.

transparency/published.tsv is what the monitor compares the public logs with (ADR 0062, decision 7), and
transparency/proofs/ holds the whole proof of each file published. data/transparency/proofs.txt is what the phone reads:
the proofs of every file published in the two years before the pack, each with its policy's witnesses alone.

    scripts/check-published.py                          the table, the proofs, the policies and the pack's list (check.sh data)
    scripts/check-published.py --write                  writes data/transparency/proofs.txt again
    scripts/check-published.py --release 0.3.0 OUT      one release's proofs in one file, to publish beside its files
    scripts/check-published.py --short NAME IN OUT      a whole proof IN as it is published: the policy NAME's witnesses alone
    scripts/check-published.py --since REF              the table against REF's: no row gone, no state turned back
    scripts/check-published.py --sums SHA256SUMS 0.3.0  the release's rows against its SHA256SUMS
    scripts/check-published.py --self-test              each rule, by breaking it (check.sh data)

A pack whose list lacks a published file could make the phone say that a genuine version is not one of the project's, so
the check refuses such a list.
"""
import argparse
import base64
import datetime
import pathlib
import re
import shutil
import subprocess
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts"))
import sigsum_ref as ref  # noqa: E402

TABLE, PROOFS = "transparency/published.tsv", "transparency/proofs"
PINS = "android/app/src/main/java/org/visadahyu/datapavan/audit/SubmitKeys.kt"
LIST, POLICIES = "data/transparency/proofs.txt", "data/transparency/policies.tsv"
VERSION = r"(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)"
APK = re.compile(rf"datapavan-(basic|advanced)-({VERSION})\.apk")
PACK = re.compile(r"datapavan-data-([1-9][0-9]*)\.pack")
STATES = ("published", "withdrawn", "unpublished", "unsent")
# A row is written as published before its file is entered. What became of it is said once.
LATER = {"published": {"withdrawn", "unpublished", "unsent"}}
# From this version on every published file is entered.
FIRST = (0, 3, 0)


class Bad(Exception):
    pass


class Row:
    def __init__(self, fields):
        if len(fields) != 6:
            raise Bad(f"{len(fields)} columns for 6: {fields}")
        self.name, self.sha256, self.release, self.date, self.policy, self.state = fields
        if not re.fullmatch(r"[0-9a-f]{64}", self.sha256):
            raise Bad(f"{self.name}: {self.sha256!r} is no SHA-256 in lowercase hex")
        if not re.fullmatch(rf"{VERSION}|pack-[1-9][0-9]*", self.release):
            raise Bad(f"{self.name}: {self.release!r} is neither a release nor a pack")
        apk, pack = APK.fullmatch(self.name), PACK.fullmatch(self.name)
        if not apk and not pack and self.name != "notes.txt":
            raise Bad(f"{self.name!r} is no file that is entered")
        if (apk and apk[2] != self.release) or (pack and self.release.startswith("pack-") and self.release != f"pack-{pack[1]}"):
            raise Bad(f"{self.name} is not of {self.release}")
        if not pack and self.release.startswith("pack-"):
            raise Bad(f"{self.name}: a pack between releases is entered alone")
        if not self.release.startswith("pack-") and tuple(map(int, self.release.split("."))) < FIRST:
            raise Bad(f"{self.name}: nothing before 0.3.0 was entered")
        try:
            self.day = datetime.date.fromisoformat(self.date)
        except ValueError:
            self.day = None
        if not self.day or self.date != self.day.isoformat():
            raise Bad(f"{self.name}: {self.date!r} is no day")
        if self.state not in STATES:
            raise Bad(f"{self.name}: the state {self.state!r} is none of {STATES}")

    @property
    def listed(self):
        """The name on the phone's list, where each file has its own."""
        return f"datapavan-notes-{self.release}.txt" if self.name == "notes.txt" else self.name

    @property
    def is_out(self):
        return self.state in ("published", "withdrawn")


def read_rows(text):
    rows = [Row(line.split("\t")) for line in text.splitlines() if line and not line.startswith("#")]
    for before, after in zip(rows, rows[1:]):
        if after.day < before.day:
            raise Bad(f"{after.name} of {after.date} stands under {before.date}")
    seen = set()
    for row in rows:
        if row.sha256 in seen:
            raise Bad(f"{row.name}: its SHA-256 stands in the table twice")
        seen.add(row.sha256)
    out = [row.listed for row in rows if row.is_out]
    for name in set(out):
        if out.count(name) > 1:
            raise Bad(f"{name} is published twice: the first one's row says what became of it")
    # A phone warns about a version that lies between the oldest and the newest of its list and is not on it (ADR 0062). So an
    # edition's versions only go up: a lower one published after a higher would be warned about wherever the list is older
    # than it, and the higher one everywhere, once its own two years on the list are over.
    newest = {}
    for row in rows:
        apk = APK.fullmatch(row.name)
        if apk and row.is_out:
            version = tuple(map(int, apk[2].split(".")))
            if version < newest.get(apk[1], version):
                raise Bad(f"{row.name} comes after a higher version: phones would warn about it")
            newest[apk[1]] = version
    return rows


def submit_keys(root):
    """Every submit key there ever was, from keys/, as signify writes a key."""
    keys = []
    for path in sorted((root / "keys").glob("datapavan-record-*.pub")):
        raw = base64.b64decode(path.read_text().splitlines()[1], validate=True)
        if len(raw) != 42 or raw[:2] != b"Ed":
            raise Bad(f"{path.name} is no signify key")
        keys.append(raw[10:])
    return keys


def read_policies(root):
    """The dataset's policies: name -> (Policy, its last day or None)."""
    found = {}
    folder = (root / POLICIES).parent
    for line in (root / POLICIES).read_text().splitlines():
        if not line or line.startswith("#"):
            continue
        name, sha256, until = line.split("\t")
        if not re.fullmatch(r"[a-z0-9][a-z0-9-]*", name) or name in found:
            raise Bad(f"policies.tsv: {name!r} is no name, or stands there twice")
        text = (folder / f"policy-{name}.txt").read_bytes()
        if ref.sha256(text).hex() != sha256:
            raise Bad(f"policy-{name}.txt is not the file that policies.tsv names: a named policy never changes")
        try:
            found[name] = (ref.Policy(text), None if until == "-" else datetime.date.fromisoformat(until))
        except (ref.Refused, ValueError) as refused:
            raise Bad(f"policy-{name}.txt: {refused}") from None
        if until != "-" and (until != found[name][1].isoformat() or not until.startswith("20")):
            raise Bad(f"policies.tsv: {until!r} is a day that the phone does not read, so that {name} would have no end there")
    files = {path.name for path in folder.glob("policy-*.txt")}
    if files != {f"policy-{name}.txt" for name in found}:
        raise Bad(f"policies.tsv names {sorted(found)}, and the folder holds {sorted(files)}")
    return found


def short(text, policy):
    """A proof with the lines of [policy]'s witnesses alone, which every verifier still takes."""
    def keep(line):
        return not line.startswith(b"cosignature=") or bytes.fromhex(line[len(b"cosignature="):].split(b" ")[0].decode()) in policy.witnesses
    return b"".join(line for line in text.splitlines(keepends=True) if keep(line))


def record(root, row, keys, policies):
    """[row]'s proof, shortened and checked for the row's own hash under the policy it names."""
    path = root / PROOFS / f"{row.listed}.proof"
    if not path.is_file():
        raise Bad(f"{row.name} of {row.release} is {row.state}, and {PROOFS}/{path.name} is not there")
    if row.policy not in policies:
        raise Bad(f"{row.name}: no policy {row.policy!r} in the dataset")
    policy, until = policies[row.policy]
    last = until and int(datetime.datetime.combine(until, datetime.time(23, 59, 59), datetime.timezone.utc).timestamp())
    whole = path.read_bytes()
    text = short(whole, policy)
    try:
        ref.verify(whole, [bytes.fromhex(row.sha256)], keys, [(policy, last)])
        ref.verify(text, [bytes.fromhex(row.sha256)], keys, [(policy, last)])
    except ref.Refused as refused:
        raise Bad(f"{path.name}: {refused}") from None
    return f"file {row.listed} {row.sha256} {row.policy} {len(text)}\n".encode() + text


def list_of(root, rows):
    keys, policies = submit_keys(root), read_policies(root)
    records = [record(root, row, keys, policies) for row in sorted(rows, key=lambda row: row.listed)]
    return b"datapavan-proofs 1\n" + b"".join(records) + b"end\n"


def pack_date(root):
    return datetime.date.fromisoformat(re.search(r"^date (\S+)$", (root / "data/PACK").read_text(), re.M)[1])


def due(rows, made):
    """The rows that a pack made on [made] must carry: published in the two years before that day."""
    start = made.replace(year=made.year - 2, day=min(made.day, 28))
    return [row for row in rows if row.is_out and start <= row.day < made]


def check(root):
    rows = read_rows((root / TABLE).read_text())
    # What the apps pin is what keys/ publishes and the monitor watches, every key there ever was.
    pinned = re.findall(r'\bSubmitKey\("([0-9a-f]*)"', (root / PINS).read_text())
    if sorted(pinned) != sorted(key.hex() for key in submit_keys(root)):
        raise Bad(f"{PINS} pins {pinned}, and keys/ holds other keys in datapavan-record-N.pub")
    if rows and not submit_keys(root):
        raise Bad("the table has rows, and keys/ holds no datapavan-record-N.pub")
    made, out = pack_date(root), [row for row in rows if row.is_out]
    must = due(rows, made)
    # Files of the pack's own day may be on it or not, but only from the first on: with one left out between two others,
    # the phone would take a published version for one that is not the project's.
    today = [row for row in out if row.day == made]
    allowed = [list_of(root, must + today[:count]) for count in range(len(today) + 1)]
    if (root / LIST).read_bytes() not in allowed:
        raise Bad(f"{LIST} is not the proofs of the {len(must)} files published in the two years before data/PACK's date "
                  "(scripts/check-published.py --write)")
    # A proof is read whole, and kept for every file that is out, the newest too.
    list_of(root, [row for row in out if (root / PROOFS / f"{row.listed}.proof").exists() or row.day < made])
    names = {f"{row.listed}.proof" for row in out}
    strange = {path.name for path in (root / PROOFS).glob("*")} - names if (root / PROOFS).is_dir() else set()
    if strange:
        raise Bad(f"{PROOFS} holds {sorted(strange)}, of no file that is out")
    return rows, must


def since(old, new):
    """What [new] lost or turned back against [old], two lists of rows: the table only grows at its end."""
    for before, after in zip(old, new):
        same = ("name", "sha256", "release", "date", "policy")
        if any(getattr(before, name) != getattr(after, name) for name in same):
            raise Bad(f"the row of {before.name} {before.release} was changed or taken out")
        if before.state != after.state and after.state not in LATER.get(before.state, ()):
            raise Bad(f"{before.name} {before.release} was {before.state} and is {after.state}")
    if len(new) < len(old):
        raise Bad(f"{len(old) - len(new)} rows are gone from the table's end")


def against_sums(rows, sums, release):
    """The rows of [release] are the files of its SHA256SUMS that are entered: each APK, the pack and the notes."""
    files = {name: digest for digest, name in (line.split("  ", 1) for line in sums.splitlines())}
    wanted = {name: digest for name, digest in files.items() if APK.fullmatch(name) or PACK.fullmatch(name) or name == "notes.txt"}
    got = {row.name: row.sha256 for row in rows if row.release == release and row.state == "published"}
    if len(wanted) != 4 or got != wanted:
        raise Bad(f"the rows of {release} are {got}, and SHA256SUMS has {wanted}")


def self_test():
    made = ref.Made()
    with tempfile.TemporaryDirectory() as folder:
        root = pathlib.Path(folder)

        def write(path, content):
            (root / path).parent.mkdir(parents=True, exist_ok=True)
            (root / path).write_bytes(content if isinstance(content, bytes) else content.encode())

        def lay_out():
            for name in ("keys", "transparency", "data"):
                shutil.rmtree(root / name, ignore_errors=True)
            write(PINS, f'listOf(SubmitKey("{made.keys["submit"][1].hex()}"))')
            write("keys/datapavan-record-1.pub", "untrusted comment: a test\n" + base64.b64encode(b"Ed12345678" + made.keys["submit"][1]).decode() + "\n")
            write("data/PACK", "sequence 9\ndate 2027-06-01\n")
            policy = ref.policies()["test"]
            write("data/transparency/policy-test.txt", policy)
            write(POLICIES, f"# a comment\ntest\t{ref.sha256(policy).hex()}\t-\n")
            rows = []
            for name, release, day, state in (
                    ("datapavan-basic-0.3.0.apk", "0.3.0", "2027-01-20", "published"),
                    ("datapavan-advanced-0.3.0.apk", "0.3.0", "2027-01-20", "withdrawn"),
                    ("datapavan-data-4.pack", "0.3.0", "2027-01-20", "published"),
                    ("notes.txt", "0.3.0", "2027-01-20", "published"),
                    ("datapavan-basic-0.3.1.apk", "0.3.1", "2027-03-02", "unpublished"),
                    ("datapavan-advanced-0.3.1.apk", "0.3.1", "2027-03-02", "unsent"),
                    ("datapavan-basic-0.3.1.apk", "0.3.1", "2027-03-04", "published"),
                    ("datapavan-data-5.pack", "pack-5", "2027-06-01", "published"),
                    ("datapavan-data-6.pack", "pack-6", "2027-06-01", "published")):
                sha256 = ref.sha256(f"{name} {day}".encode())
                rows.append("\t".join((name, sha256.hex(), release, day, "test", state)))
                if state in ("published", "withdrawn"):
                    listed = "datapavan-notes-0.3.0.txt" if name == "notes.txt" else name
                    write(f"{PROOFS}/{listed}.proof", made.proof(sha256, seen=(("w1", ref.T1), ("stranger1", ref.T1), ("w2", ref.T2))))
            write(TABLE, "# a comment\n" + "\n".join(rows) + "\n")
            write(LIST, list_of(root, due(read_rows((root / TABLE).read_text()), pack_date(root))))

        lay_out()
        rows, must = check(root)
        whole = (root / LIST).read_bytes()
        assert len(rows) == 9 and len(must) == 5 and whole.count(b"\nfile ") + whole.startswith(b"file ") == 5, (len(rows), len(must))
        assert whole.count(b"cosignature=") == 10, "a stranger's line went onto the pack's list"
        out = [row for row in rows if row.is_out]
        # The day's own files: none, the first, or both; never the second alone.
        for count, passes in (((), True), ((0,), True), ((0, 1), True), ((1,), False)):
            write(LIST, list_of(root, out[:5] + [out[5 + at] for at in count]))
            try:
                check(root)
                assert passes, count
            except Bad:
                assert not passes, count

        def edit(path, old, new):
            def do():
                text = (root / path).read_text()
                assert old in text, (path, old)
                write(path, text.replace(old, new, 1))
            return do

        first = ref.sha256(b"datapavan-basic-0.3.0.apk 2027-01-20").hex()
        other = ref.sha256(b"datapavan-advanced-0.3.0.apk 2027-01-20").hex()
        broken = {
            "no key": lambda: ((root / "keys/datapavan-record-1.pub").unlink(), write(PINS, "emptyList()")),
            "a key that no app pins": lambda: write(PINS, "emptyList()"),
            "an app that pins a key not published": lambda: (root / "keys/datapavan-record-1.pub").unlink(),
            "another key": lambda: (write("keys/datapavan-record-1.pub", "x\n" + base64.b64encode(b"Ed12345678" + made.keys["other-submit"][1]).decode() + "\n"),
                                    write(PINS, f'listOf(SubmitKey("{made.keys["other-submit"][1].hex()}"))')),
            "a file left out of the list": lambda: write(LIST, list_of(root, out[1:5])),
            "an empty list": lambda: write(LIST, b"datapavan-proofs 1\nend\n"),
            "a file never published on the list": edit(TABLE, "\tpublished", "\tunpublished"),
            "a hash changed": edit(TABLE, first, "0" + first[1:]),
            "a hash twice": edit(TABLE, first, other),
            "a hash in capitals": edit(TABLE, first, first.upper()),
            "an unknown state": edit(TABLE, "\twithdrawn", "\tgone"),
            "an unknown policy": edit(TABLE, "\ttest\t", "\tother\t"),
            "a day out of order": edit(TABLE, "2027-03-04", "2027-02-04"),
            "a day that is none": edit(TABLE, "2027-03-04", "2027-02-30"),
            "a day written otherwise": edit(TABLE, "2027-03-04", "20270304"),
            "a file of another release": edit(TABLE, "\t0.3.0\t", "\t0.3.1\t"),
            "a file that is not entered": edit(TABLE, "notes.txt\t", "notes.txt.sig\t"),
            "a release before the first": edit(TABLE, "datapavan-basic-0.3.0.apk\t" + first + "\t0.3.0", "datapavan-basic-0.2.2.apk\t" + first + "\t0.2.2"),
            "a file out twice": edit(TABLE, "\tunpublished", "\tpublished"),
            "a column too few": edit(TABLE, "\ttest\tpublished", "\tpublished"),
            "no proof": lambda: (root / PROOFS / "datapavan-basic-0.3.0.apk.proof").unlink(),
            "another file's proof": lambda: shutil.copy(root / PROOFS / "datapavan-advanced-0.3.0.apk.proof", root / PROOFS / "datapavan-basic-0.3.0.apk.proof"),
            "a proof of nothing": lambda: write(f"{PROOFS}/datapavan-basic-0.9.0.apk.proof", b"x"),
            "a policy changed": edit("data/transparency/policy-test.txt", "record.example", "record2.example"),
            "a policy without its row": lambda: write("data/transparency/policy-other.txt", ref.policies()["nested"]),
            "a policy that ended before": edit(POLICIES, "\t-", "\t2026-12-22"),
            "an end written otherwise": edit(POLICIES, "\t-", "\t20271231"),
            "an end by its week": edit(POLICIES, "\t-", "\t2027-W52-5"),
            "an end that is no day": edit(POLICIES, "\t-", "\tnever"),
        }
        for what, breaks in broken.items():
            lay_out()
            breaks()
            try:
                check(root)
            except Bad:
                continue
            sys.exit(f"check-published.py --self-test: {what} passes")
        lay_out()
        table = (root / TABLE).read_text()
        rows = read_rows(table)
        fine = [table, table.replace("\tpublished", "\twithdrawn", 1), table + "datapavan-data-7.pack\t" + "1" * 64 + "\tpack-7\t2027-06-02\ttest\tpublished\n"]
        wrong = [table.replace("\twithdrawn", "\tpublished"), table.replace("\tunsent", "\tunpublished"), table[:table.rindex("datapavan-data-6")],
                 table.replace(first, "0" + first[1:]), "\n".join(table.splitlines()[:1] + table.splitlines()[2:]) + "\n"]
        for passes, texts in ((True, fine), (False, wrong)):
            for text in texts:
                try:
                    since(rows, read_rows(text))
                    assert passes, "a row turned back passes"
                except Bad as bad:
                    assert not passes, bad
        # In the rows alone, before any proof is read.
        fifth, sixth = (line for line in table.splitlines() if "0.3.1.apk" in line and "\t2027-03-02\t" in line)
        for text in (table.replace("\tunpublished", "\tpublished"), table.replace(sixth.split("\t")[1], fifth.split("\t")[1])):
            try:
                read_rows(text)
            except Bad as bad:
                assert "twice" in str(bad), bad
                continue
            sys.exit("check-published.py --self-test: a file or a hash twice passes")
        # A version published after a higher one, of one edition; the other edition's own go by themselves.
        higher = lambda edition, digest: table.replace(f"datapavan-{edition}-0.3.0.apk\t{digest}\t0.3.0", f"datapavan-{edition}-0.10.0.apk\t{digest}\t0.10.0")
        read_rows(higher("advanced", other))
        try:
            read_rows(higher("basic", first))
            sys.exit("check-published.py --self-test: a version after a higher one passes")
        except Bad as bad:
            assert "higher version" in str(bad), bad
        sums = "".join(f"{row.sha256}  {row.name}\n" for row in rows[:4]).encode().decode() + "0" * 64 + "  notes.txt.sig\n"
        lay_out()
        edit(TABLE, "\twithdrawn", "\tpublished")()
        rows = read_rows((root / TABLE).read_text())
        against_sums(rows, sums, "0.3.0")
        for text, release in ((sums.replace(first, other[::-1]), "0.3.0"), (sums, "0.3.1"), (sums.split("\n", 1)[1], "0.3.0")):
            try:
                against_sums(rows, text, release)
            except Bad:
                continue
            sys.exit("check-published.py --self-test: other sums pass")
        print(f"ok: each of {len(broken)} faults of the list of published files is refused")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    what = parser.add_mutually_exclusive_group()
    what.add_argument("--write", action="store_true")
    what.add_argument("--release", nargs=2, metavar=("VERSION", "OUT"))
    what.add_argument("--short", nargs=3, metavar=("NAME", "IN", "OUT"))
    what.add_argument("--since", metavar="REF")
    what.add_argument("--sums", nargs=2, metavar=("SHA256SUMS", "VERSION"))
    what.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        return self_test()
    try:
        rows = read_rows((ROOT / TABLE).read_text())
        if args.write:
            (ROOT / LIST).write_bytes(list_of(ROOT, due(rows, pack_date(ROOT))))
        if args.release:
            files = [row for row in rows if row.release == args.release[0] and row.state == "published"]
            if not files:
                raise Bad(f"no file of {args.release[0]} is published")
            pathlib.Path(args.release[1]).write_bytes(list_of(ROOT, files))
            print(f"ok: the proofs of {len(files)} files are in {args.release[1]}")
        elif args.short:
            name, whole, out = args.short
            pathlib.Path(out).write_bytes(short(pathlib.Path(whole).read_bytes(), read_policies(ROOT)[name][0]))
        elif args.since:
            old = subprocess.run(["git", "-C", str(ROOT), "show", f"{args.since}:{TABLE}"], capture_output=True, text=True, check=True).stdout
            since(read_rows(old), rows)
            print(f"ok: the table has every row of {args.since}, and none turned back")
        elif args.sums:
            against_sums(rows, pathlib.Path(args.sums[0]).read_text(), args.sums[1])
            print(f"ok: the rows of {args.sums[1]} are the files of its SHA256SUMS")
        else:
            rows, must = check(ROOT)
            print(f"ok: {len(rows)} files entered in the public record, {len(must)} of them on the pack's list")
    except Bad as bad:
        sys.exit(f"check-published.py: {bad}")


if __name__ == "__main__":
    main()
