#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Tests scripts/check-keys.py with a throwaway certificate for Datapavan Advanced (ADR 0049, decision 2).

    python3 -I scripts/check-keys-test.py

Datapavan Advanced's real certificate does not exist until the maintainer makes its key offline, so the check of
its places is tested on a copy of the files check-keys.py reads, in a temporary directory, with a certificate made
for the test and thrown away with it. The copy, with that certificate published in every place ADR 0049 lists, must
pass; then one place at a time is left out or changed, and the check must fail for that place. Part of
scripts/check.sh.
"""
import hashlib
import pathlib
import re
import shutil
import subprocess
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
CHECK = ROOT / "scripts/check-keys.py"
ADVANCED = "org.visadahyu.datapavan.advanced"
RECIPE = "docs/fdroid/org.visadahyu.datapavan.advanced.yml"
COPIED = ["README.md", "keys", "docs/RELEASE.md", "site/hugo.toml", "docs/fdroid", "data/app-signers", "data/PACK"]

failures = []


def run(root):
    result = subprocess.run([sys.executable, "-I", str(CHECK), "--root", str(root)], capture_output=True, text=True)
    return result.returncode, result.stdout + result.stderr


def copy_tree(target):
    for path in COPIED:
        source = ROOT / path
        if source.is_dir():
            shutil.copytree(source, target / path)
        else:
            (target / path).parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(source, target / path)
    for page in (ROOT / "docs/site").glob("**/index.html"):
        if page.parent == ROOT / "docs/site" or (page.parent.parent == ROOT / "docs/site" and len(page.parent.name) == 2):
            (target / page.relative_to(ROOT)).parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(page, target / page.relative_to(ROOT))


def publish(root, pem):
    """Publishes the throwaway certificate everywhere ADR 0049's decision 2 lists, as the release commit will."""
    der = subprocess.run(["openssl", "x509", "-in", str(pem), "-outform", "DER"], capture_output=True, check=True).stdout
    digest = hashlib.sha256(der).hexdigest()
    pairs = ":".join(digest[i:i + 2] for i in range(0, 64, 2)).upper()
    shutil.copy2(pem, root / "keys/datapavan-advanced-release.pem")
    # As the README prints Basic's: eight pairs to a line, each line but the last ending in a colon.
    block = "\n\nDatapavan Advanced's certificate:\n\n```\n" + ":\n".join(
        ":".join(pairs.split(":")[i:i + 8]) for i in range(0, 32, 8)) + "\n```\n"
    for path in ("README.md", "keys/README.md", "docs/RELEASE.md"):
        with open(root / path, "a", encoding="utf-8") as out:
            out.write(block)
    for page in (root / "docs/site").glob("**/index.html"):
        page.write_text(page.read_text(encoding="utf-8").replace("</main>", f"<p class=\"fp\">{pairs}</p></main>", 1)
                        if "</main>" in page.read_text(encoding="utf-8") else page.read_text(encoding="utf-8") + pairs,
                        encoding="utf-8")
    groups = ", ".join(f'"{":".join(pairs.split(":")[i:i + 8])}"' for i in range(0, 32, 8))
    with open(root / "site/hugo.toml", "a", encoding="utf-8") as out:
        out.write(f"\n[params.advanced]\nfingerprint = [{groups}]\n")
    (root / RECIPE).write_text(f"AutoName: Datapavan Advanced\n\nAllowedAPKSigningKeys: {digest}\n", encoding="utf-8")
    with open(root / "data/app-signers/apps.tsv", "a", encoding="utf-8") as out:
        out.write(f"{ADVANCED}\tDatapavan Advanced\tyes\tOne key on every channel (ADR 0049)\n")
    with open(root / "data/app-signers/signers.tsv", "a", encoding="utf-8") as out:
        out.write(f"{ADVANCED}\t{digest}\t1\tdeveloper\tgithub\tno\t2026-11-30\thttps://example.org\t-\n")
    with open(root / "data/app-signers/sources.tsv", "a", encoding="utf-8") as out:
        out.write(f"{ADVANCED}\tgithub\tdeveloper\tpublished\thttps://example.org\t{pairs}\n")
    return digest, pairs


def expect(name, root, passes):
    code, output = run(root)
    if (code == 0) != passes:
        failures.append(f"{name}: check-keys.py {'failed' if code else 'passed'}, expected it to "
                        f"{'pass' if passes else 'fail'}:\n{output.strip()}")
    else:
        print(f"ok: {name}")


def planted(base, name, change):
    """A fresh copy of base with one change, which check-keys.py must refuse."""
    with tempfile.TemporaryDirectory() as tmp:
        root = pathlib.Path(tmp) / "r"
        shutil.copytree(base, root)
        change(root)
        expect(name, root, passes=False)


def flipped(value):
    """value with its first character changed, so that a plant always changes something."""
    return ("1" if value[0] != "1" else "2") + value[1:]


def edit(root, path, old, new):
    text = (root / path).read_text(encoding="utf-8")
    if old not in text:
        failures.append(f"the test's own plant failed: {old!r} is not in {path}")
    (root / path).write_text(text.replace(old, new), encoding="utf-8")


def mark_row(root, package, digest, date):
    """Sets the compromised column of signers.tsv's row for package and digest to date."""
    path = root / "data/app-signers/signers.tsv"
    lines = path.read_text(encoding="utf-8").splitlines()
    hits = [i for i, line in enumerate(lines) if line.startswith(f"{package}\t{digest}\t")]
    if len(hits) != 1:
        failures.append(f"the test's own plant failed: {len(hits)} rows for {package} {digest}")
        return
    lines[hits[0]] = lines[hits[0]].rsplit("\t", 1)[0] + f"\t{date}"
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")


def marks_only(root):
    """Runs the copy's data/app-signers/update.py --marks-only, which reads and writes the copy's files only."""
    return subprocess.run([sys.executable, "-I", str(root / "data/app-signers/update.py"), "--marks-only"],
                          capture_output=True, text=True)


def shared_marks(base):
    """A leak belongs to a key (the review's K-2): a certificate that signs two packages is marked on both rows."""
    signers = [line.split("\t") for line in (base / "data/app-signers/signers.tsv").read_text(encoding="utf-8").splitlines()
               if line and not line.startswith("#")]
    digest = "b7dc883e7678d6c618569e48a1c8c267a134a75f8bcb763510c8bffb3b90b077"
    holders = sorted(r[0] for r in signers if r[1] == digest)
    if holders != ["com.v2ray.ang", "com.v2ray.ang.fdroid"]:
        failures.append(f"the test's own plant failed: v2rayNG's certificate is held by {holders}")
        return
    notice = f"com.v2ray.ang\t{digest}\t2026-12-01\thttps://example.org/notice\n"

    def listed(root):
        with open(root / "data/app-signers/compromised.tsv", "a", encoding="utf-8") as out:
            out.write(notice)

    planted(base, "a shared certificate marked on one package's row only", lambda r: (
        listed(r), mark_row(r, "com.v2ray.ang", digest, "2026-12-01")))
    planted(base, "a shared certificate listed twice in compromised.tsv", lambda r: (
        listed(r), open(r / "data/app-signers/compromised.tsv", "a").write(notice.replace("com.v2ray.ang\t", "com.v2ray.ang.fdroid\t")),
        mark_row(r, "com.v2ray.ang", digest, "2026-12-01"), mark_row(r, "com.v2ray.ang.fdroid", digest, "2026-12-01")))
    with tempfile.TemporaryDirectory() as tmp:
        root = pathlib.Path(tmp) / "r"
        shutil.copytree(base, root)
        listed(root)
        result = marks_only(root)
        rows = [line.split("\t") for line in (root / "data/app-signers/signers.tsv").read_text(encoding="utf-8").splitlines()
                if line and not line.startswith("#")]
        marked = sorted(r[0] for r in rows if r[8] == "2026-12-01")
        if result.returncode != 0 or marked != holders:
            failures.append(f"update.py --marks-only marked {marked}, not both holders of the certificate:\n{result.stderr}")
        else:
            print("ok: update.py --marks-only marks a shared certificate on both packages' rows")
        expect("a shared certificate marked by update.py --marks-only", root, passes=True)
        # A notice under a package that does not hold the certificate is refused, and nothing is written.
        before = (root / "data/app-signers/signers.tsv").read_bytes()
        with open(root / "data/app-signers/compromised.tsv", "a", encoding="utf-8") as out:
            out.write(f"org.example.none\t{'e' * 64}\t2026-12-01\thttps://example.org/notice\n")
        if marks_only(root).returncode == 0 or (root / "data/app-signers/signers.tsv").read_bytes() != before:
            failures.append("update.py --marks-only took a notice for a certificate its package does not hold")
        else:
            print("ok: update.py --marks-only refuses a notice for a certificate its package does not hold")


def main():
    with tempfile.TemporaryDirectory() as tmp:
        tmp = pathlib.Path(tmp)
        before = tmp / "before"
        copy_tree(before)
        expect("the repository's files as they are", before, passes=True)

        # Before the key exists, no place may name one for Advanced.
        planted(before, "an Advanced row before its certificate is in keys/", lambda r: open(
            r / "data/app-signers/apps.tsv", "a").write(f"{ADVANCED}\tDatapavan Advanced\tyes\tnote\n"))

        subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", str(tmp / "key.pem"),
                        "-out", str(tmp / "cert.pem"), "-days", "1", "-subj", "/CN=Datapavan Advanced test/O=Visadahyu"],
                       check=True, capture_output=True)
        after = tmp / "after"
        shutil.copytree(before, after)
        digest, pairs = publish(after, tmp / "cert.pem")
        expect("a throwaway Advanced certificate published in every place", after, passes=True)

        first_group = ":".join(pairs.split(":")[:8])
        for path in ("README.md", "keys/README.md", "docs/RELEASE.md"):
            planted(after, f"{path} without Advanced's fingerprint", lambda r, p=path: edit(r, p, first_group, flipped(first_group)))
        pages = sorted(p.relative_to(after).as_posix() for p in (after / "docs/site").glob("**/index.html"))
        for page in (pages[0], pages[-1]):
            planted(after, f"{page} without Advanced's fingerprint", lambda r, p=page: edit(r, p, pairs, flipped(pairs)))
        planted(after, "site/hugo.toml without Advanced's fingerprint", lambda r: edit(r, "site/hugo.toml", f'"{first_group}"', f'"{flipped(first_group)}"'))
        planted(after, "Advanced's recipe with another key", lambda r: edit(r, RECIPE, digest, flipped(digest)))
        planted(after, "no recipe for Advanced", lambda r: (r / RECIPE).unlink())
        planted(after, "signers.tsv's Advanced row at grade 2", lambda r: edit(r, "data/app-signers/signers.tsv", f"{digest}\t1\t", f"{digest}\t2\t"))
        planted(after, "signers.tsv's Advanced row marked compromised", lambda r: edit(
            r, "data/app-signers/signers.tsv", f"https://example.org\t-\n", "https://example.org\t2026-12-01\n"))
        planted(after, "sources.tsv without Advanced's published fingerprint", lambda r: edit(r, "data/app-signers/sources.tsv", pairs, flipped(pairs)))
        planted(after, "apps.tsv with Advanced's key set open", lambda r: edit(r, "data/app-signers/apps.tsv", "Datapavan Advanced\tyes", "Datapavan Advanced\tno"))
        planted(after, "both editions under one certificate", lambda r: shutil.copy2(r / "keys/datapavan-release.pem", r / "keys/datapavan-advanced-release.pem"))
        # The compromised marks (ADR 0049, decision 3) agree with compromised.tsv both ways.
        planted(after, "a mark that compromised.tsv does not list", lambda r: edit(
            r, "data/app-signers/signers.tsv", "https://github.com/visadahyu/datapavan#checking-a-copy\t-",
            "https://github.com/visadahyu/datapavan#checking-a-copy\t2026-12-01"))
        planted(after, "a certificate in compromised.tsv that signers.tsv does not mark", lambda r: open(
            r / "data/app-signers/compromised.tsv", "a").write(f"{ADVANCED}\t{digest}\t2026-12-01\thttps://example.org/notice\n"))
        planted(after, "a signers.tsv row without the compromised column", lambda r: edit(
            r, "data/app-signers/signers.tsv", f"https://example.org\t-\n", "https://example.org\n"))
        shared_marks(after)

        # The review's K-4: every fingerprint shown is a certificate kept in keys/, and an edition's earlier row has
        # its certificate there too.
        block = "\n```\n" + ":\n".join(":".join(pairs.split(":")[i:i + 8]) for i in range(0, 32, 8)) + "\n```\n"
        for path in ("README.md", "docs/RELEASE.md"):
            planted(before, f"Advanced's fingerprint in {path} before its certificate is in keys/", lambda r, p=path: open(
                r / p, "a", encoding="utf-8").write(block))
        planted(after, "a fingerprint in keys/README.md that is no certificate in keys/", lambda r: open(
            r / "keys/README.md", "a", encoding="utf-8").write(f"\nOld: `{flipped(pairs)}`\n"))
        pages = sorted(p.relative_to(after).as_posix() for p in (after / "docs/site").glob("**/index.html"))
        planted(after, "a site page with a fingerprint that is no certificate in keys/", lambda r: edit(
            r, pages[0], f"{pairs}</p>", f"{pairs}</p><p>code:{flipped(pairs)}</p>"))
        basic = "org.visadahyu.datapavan"
        planted(after, "an earlier Basic row whose certificate is not in keys/", lambda r: open(
            r / "data/app-signers/signers.tsv", "a").write(f"{basic}\t{flipped(digest)}\t1\tdeveloper\tgithub\tno\t2026-11-30\thttps://example.org\t-\n"))
        basic_digest = [line.split("\t")[1] for line in (after / "data/app-signers/signers.tsv").read_text().splitlines()
                        if line.startswith(f"{basic}\t")][0]
        planted(after, "Basic's certificate as an earlier row of Advanced", lambda r: open(
            r / "data/app-signers/signers.tsv", "a").write(f"{ADVANCED}\t{basic_digest}\t1\tdeveloper\tgithub\tno\t2026-11-30\thttps://example.org\t-\n"))
        subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", str(tmp / "old.key"),
                        "-out", str(tmp / "old.pem"), "-days", "1", "-subj", "/CN=Datapavan Advanced earlier test"],
                       check=True, capture_output=True)
        old_der = subprocess.run(["openssl", "x509", "-in", str(tmp / "old.pem"), "-outform", "DER"], capture_output=True, check=True).stdout
        old_digest = hashlib.sha256(old_der).hexdigest()
        earlier = tmp / "earlier"
        shutil.copytree(after, earlier)
        shutil.copy2(tmp / "old.pem", earlier / "keys/datapavan-advanced-release-1.pem")
        with open(earlier / "data/app-signers/signers.tsv", "a", encoding="utf-8") as out:
            out.write(f"{ADVANCED}\t{old_digest}\t1\tdeveloper\tgithub\tno\t2026-11-06\thttps://example.org\t-\n")
        expect("an earlier Advanced row whose certificate is kept in keys/", earlier, passes=True)

        # Basic's code transparency certificate on Google Play (ADR 0057): once in keys/, the READMEs show it.
        subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:3072", "-nodes", "-keyout", str(tmp / "t.key"),
                        "-out", str(tmp / "t.pem"), "-days", "1", "-subj", "/CN=Datapavan Play code transparency test"],
                       check=True, capture_output=True)
        der = subprocess.run(["openssl", "x509", "-in", str(tmp / "t.pem"), "-outform", "DER"], capture_output=True, check=True).stdout
        digest = hashlib.sha256(der).hexdigest()
        pairs = ":".join(digest[i:i + 2] for i in range(0, 64, 2)).upper()
        planted(after, "a code transparency certificate the READMEs do not show", lambda r: shutil.copy2(
            tmp / "t.pem", r / "keys/datapavan-play-transparency.pem"))
        shown = tmp / "shown"
        shutil.copytree(after, shown)
        shutil.copy2(tmp / "t.pem", shown / "keys/datapavan-play-transparency.pem")
        for path in ("README.md", "keys/README.md"):
            with open(shown / path, "a", encoding="utf-8") as out:
                out.write(f"\n```\n{pairs}\n```\n")
        expect("a code transparency certificate the READMEs show", shown, passes=True)
    if failures:
        sys.exit("\n".join(["CHECK-KEYS TEST FAILED:"] + failures))
    print("check-keys-test: every planted mismatch was caught")


main()
