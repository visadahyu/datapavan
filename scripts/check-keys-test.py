#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Tests scripts/check-keys.py on copies of the files it reads (ADR 0049, decision 2).

    python3 -I scripts/check-keys-test.py

The check is tested on copies of the files check-keys.py reads, in a temporary directory. The repository's files as
they are must pass, with Datapavan Advanced's certificate, made on 2026-12-08, published in every place ADR 0049
lists; then one place at a time is left out or changed, and the check must fail for that place. A copy with Advanced's
certificate taken out, as the files were before its key was made, must pass too, and must fail if any place names a
key for Advanced; the same copy with a certificate made for the test and thrown away with it, published in every
place as a first key's commit does, must pass. The code transparency certificate of Basic on Google Play, made on
2026-12-08 (ADR 0057), is tested the same way: as it is, taken out, and replaced by one made for the test; and Google's
three certificates for Basic on Google Play (ADR 0031): as they are, one place at a time changed, and all taken out.
Part of scripts/check.sh.
"""
import base64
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
TRANSPARENCY = "keys/datapavan-play-transparency.pem"
PLAY = "org.visadahyu.datapavan.lite"
PLAY_KEYS = ("keys/google-play-basic.pem", "keys/google-play-basic-hybrid-classical.pem",
             "keys/google-play-basic-hybrid-mldsa.pem")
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


def certificate(pem):
    """The SHA-256 of a certificate, and the same as 32 colon-separated pairs. Read in Python, as check-keys.py reads
    it: an OpenSSL without ML-DSA (before 3.5) may refuse the ML-DSA certificate in keys/."""
    body = re.search(r"-----BEGIN CERTIFICATE-----(.*?)-----END CERTIFICATE-----", pathlib.Path(pem).read_text(), re.S)
    digest = hashlib.sha256(base64.b64decode(body.group(1))).hexdigest()
    return digest, ":".join(digest[i:i + 2] for i in range(0, 64, 2)).upper()


def groups_of(pairs):
    """The four groups of eight pairs in which the READMEs, the website's source and its pages print a fingerprint."""
    return [":".join(pairs.split(":")[i:i + 8]) for i in range(0, 32, 8)]


def unpublish(root, pairs):
    """Takes Advanced's certificate out of a copy, as the files were before its key was made: no certificate in keys/,
    no row in data/app-signers, no key in its recipe, and its fingerprint in no document, page or website source."""
    (root / "keys/datapavan-advanced-release.pem").unlink()
    for name in ("apps.tsv", "signers.tsv", "sources.tsv"):
        path = root / "data/app-signers" / name
        lines = path.read_text(encoding="utf-8").splitlines(keepends=True)
        path.write_text("".join(line for line in lines if not line.startswith(f"{ADVANCED}\t")), encoding="utf-8")
    recipe = root / RECIPE
    recipe.write_text(re.sub(r"^AllowedAPKSigningKeys:.*\n", "", recipe.read_text(encoding="utf-8"), flags=re.M),
                      encoding="utf-8")
    pages = [p.relative_to(root).as_posix() for p in (root / "docs/site").glob("**/index.html")]
    for path in ["README.md", "keys/README.md", "docs/RELEASE.md", "site/hugo.toml"] + pages:
        text = (root / path).read_text(encoding="utf-8")
        for value in [pairs] + groups_of(pairs):
            text = text.replace(value, "")
        (root / path).write_text(text, encoding="utf-8")


def publish(root, pem):
    """Publishes a throwaway certificate everywhere ADR 0049's decision 2 lists, as a first key's commit does."""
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
    """Sets the compromised column of signers.tsv's row for package and digest to date, or drops it if date is None."""
    path = root / "data/app-signers/signers.tsv"
    lines = path.read_text(encoding="utf-8").splitlines()
    hits = [i for i, line in enumerate(lines) if line.startswith(f"{package}\t{digest}\t")]
    if len(hits) != 1:
        failures.append(f"the test's own plant failed: {len(hits)} rows for {package} {digest}")
        return
    lines[hits[0]] = lines[hits[0]].rsplit("\t", 1)[0] + (f"\t{date}" if date else "")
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
    digest, pairs = certificate(ROOT / "keys/datapavan-advanced-release.pem")
    basic_digest, _ = certificate(ROOT / "keys/datapavan-release.pem")
    groups = groups_of(pairs)
    first_group = groups[0]
    block = "\n```\n" + ":\n".join(groups) + "\n```\n"
    with tempfile.TemporaryDirectory() as tmp:
        tmp = pathlib.Path(tmp)
        after = tmp / "after"
        copy_tree(after)
        expect("the repository's files as they are", after, passes=True)

        # As the files were before Advanced's key was made: no place may name a key for Advanced.
        before = tmp / "before"
        shutil.copytree(after, before)
        unpublish(before, pairs)
        expect("the files with Advanced's certificate taken out", before, passes=True)
        planted(before, "an Advanced row before its certificate is in keys/", lambda r: open(
            r / "data/app-signers/apps.tsv", "a").write(f"{ADVANCED}\tDatapavan Advanced\tyes\tnote\n"))
        planted(before, "a key in Advanced's recipe before its certificate is in keys/", lambda r: open(
            r / RECIPE, "a").write(f"\nAllowedAPKSigningKeys: {digest}\n"))
        # The review's K-4: every fingerprint shown is a certificate kept in keys/.
        for path in ("README.md", "docs/RELEASE.md"):
            planted(before, f"Advanced's fingerprint in {path} before its certificate is in keys/", lambda r, p=path: open(
                r / p, "a", encoding="utf-8").write(block))

        # A first key's commit: a certificate made for the test, published in every place.
        subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", str(tmp / "key.pem"),
                        "-out", str(tmp / "cert.pem"), "-days", "1", "-subj", "/CN=Datapavan Advanced test/O=Visadahyu"],
                       check=True, capture_output=True)
        fresh = tmp / "fresh"
        shutil.copytree(before, fresh)
        publish(fresh, tmp / "cert.pem")
        expect("a throwaway Advanced certificate published in every place", fresh, passes=True)

        # The published certificate: one place at a time left out or changed.
        for path in ("README.md", "keys/README.md", "docs/RELEASE.md"):
            planted(after, f"{path} without Advanced's fingerprint", lambda r, p=path: edit(r, p, first_group, flipped(first_group)))
        pages = sorted(p.relative_to(after).as_posix() for p in (after / "docs/site").glob("**/index.html"))
        for page in (pages[0], pages[-1]):
            planted(after, f"{page} without Advanced's fingerprint", lambda r, p=page: edit(r, p, first_group, flipped(first_group)))
        record = (after / "keys/datapavan-record-1.pub").read_text(encoding="utf-8").splitlines()[1]
        for path in ("README.md", "keys/README.md"):
            planted(after, f"{path} without the public record's key", lambda r, p=path: edit(r, p, record, record[:-4] + "AAAA"))
        planted(after, "site/hugo.toml without Advanced's fingerprint", lambda r: edit(r, "site/hugo.toml", f'"{first_group}"', f'"{flipped(first_group)}"'))
        planted(after, "Advanced's recipe with another key", lambda r: edit(r, RECIPE, digest, flipped(digest)))
        planted(after, "no recipe for Advanced", lambda r: (r / RECIPE).unlink())
        planted(after, "signers.tsv's Advanced row at grade 2", lambda r: edit(r, "data/app-signers/signers.tsv", f"{digest}\t1\t", f"{digest}\t2\t"))
        planted(after, "signers.tsv's Advanced row marked compromised", lambda r: mark_row(r, ADVANCED, digest, "2026-12-01"))
        planted(after, "sources.tsv without Advanced's published fingerprint", lambda r: edit(r, "data/app-signers/sources.tsv", pairs, flipped(pairs)))
        planted(after, "apps.tsv with Advanced's key set open", lambda r: edit(r, "data/app-signers/apps.tsv", "Datapavan Advanced\tyes", "Datapavan Advanced\tno"))
        planted(after, "both editions under one certificate", lambda r: shutil.copy2(r / "keys/datapavan-release.pem", r / "keys/datapavan-advanced-release.pem"))
        # The compromised marks (ADR 0049, decision 3) agree with compromised.tsv both ways.
        basic = "org.visadahyu.datapavan"
        planted(after, "a mark that compromised.tsv does not list", lambda r: mark_row(r, basic, basic_digest, "2026-12-01"))
        planted(after, "a certificate in compromised.tsv that signers.tsv does not mark", lambda r: open(
            r / "data/app-signers/compromised.tsv", "a").write(f"{ADVANCED}\t{digest}\t2026-12-01\thttps://example.org/notice\n"))
        planted(after, "a signers.tsv row without the compromised column", lambda r: mark_row(r, ADVANCED, digest, None))
        shared_marks(after)

        # The review's K-4: every fingerprint shown is a certificate kept in keys/, and an edition's earlier row has
        # its certificate there too.
        planted(after, "a fingerprint in keys/README.md that is no certificate in keys/", lambda r: open(
            r / "keys/README.md", "a", encoding="utf-8").write(f"\nOld: `{flipped(pairs)}`\n"))
        planted(after, "a site page with a fingerprint that is no certificate in keys/", lambda r: edit(
            r, pages[0], f"{groups[-1]}</p>", f"{groups[-1]}</p><p>code:{flipped(pairs)}</p>"))
        planted(after, "an earlier Basic row whose certificate is not in keys/", lambda r: open(
            r / "data/app-signers/signers.tsv", "a").write(f"{basic}\t{flipped(digest)}\t1\tdeveloper\tgithub\tno\t2026-11-30\thttps://example.org\t-\n"))
        planted(after, "Basic's certificate as an earlier row of Advanced", lambda r: open(
            r / "data/app-signers/signers.tsv", "a").write(f"{ADVANCED}\t{basic_digest}\t1\tdeveloper\tgithub\tno\t2026-11-30\thttps://example.org\t-\n"))
        subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", str(tmp / "old.key"),
                        "-out", str(tmp / "old.pem"), "-days", "1", "-subj", "/CN=Datapavan Advanced earlier test"],
                       check=True, capture_output=True)
        old_digest, _ = certificate(tmp / "old.pem")
        earlier = tmp / "earlier"
        shutil.copytree(after, earlier)
        shutil.copy2(tmp / "old.pem", earlier / "keys/datapavan-advanced-release-1.pem")
        with open(earlier / "data/app-signers/signers.tsv", "a", encoding="utf-8") as out:
            out.write(f"{ADVANCED}\t{old_digest}\t1\tdeveloper\tgithub\tno\t2026-11-06\thttps://example.org\t-\n")
        expect("an earlier Advanced row whose certificate is kept in keys/", earlier, passes=True)

        # Basic's code transparency certificate on Google Play (ADR 0057), made on 2026-12-08: the READMEs show it.
        _, ct_pairs = certificate(ROOT / TRANSPARENCY)
        ct_first = groups_of(ct_pairs)[0]
        for path in ("README.md", "keys/README.md"):
            planted(after, f"{path} without the code transparency fingerprint", lambda r, p=path: edit(
                r, p, ct_first, flipped(ct_first)))
        subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:3072", "-nodes", "-keyout", str(tmp / "t.key"),
                        "-out", str(tmp / "t.pem"), "-days", "1", "-subj", "/CN=Datapavan Play code transparency test"],
                       check=True, capture_output=True)
        _, t_pairs = certificate(tmp / "t.pem")
        planted(after, "another code transparency certificate in keys/", lambda r: shutil.copy2(tmp / "t.pem", r / TRANSPARENCY))
        planted(after, "the code transparency certificate equal to Basic's APK certificate", lambda r: shutil.copy2(
            r / "keys/datapavan-release.pem", r / TRANSPARENCY))
        # As the files were before its key was made: no certificate in keys/ and its fingerprint in no README.
        untold = tmp / "untold"
        shutil.copytree(after, untold)
        (untold / TRANSPARENCY).unlink()
        for path in ("README.md", "keys/README.md"):
            text = (untold / path).read_text(encoding="utf-8")
            for value in [ct_pairs] + groups_of(ct_pairs):
                text = text.replace(value, "")
            (untold / path).write_text(text, encoding="utf-8")
        expect("the files with the code transparency certificate taken out", untold, passes=True)
        planted(untold, "the code transparency fingerprint shown before its certificate is in keys/", lambda r: open(
            r / "README.md", "a", encoding="utf-8").write("\n```\n" + ":\n".join(groups_of(ct_pairs)) + "\n```\n"))
        # A first code transparency certificate's commit, with one made for the test.
        planted(untold, "a code transparency certificate the READMEs do not show", lambda r: shutil.copy2(
            tmp / "t.pem", r / TRANSPARENCY))
        shown = tmp / "shown"
        shutil.copytree(untold, shown)
        shutil.copy2(tmp / "t.pem", shown / TRANSPARENCY)
        for path in ("README.md", "keys/README.md"):
            with open(shown / path, "a", encoding="utf-8") as out:
                out.write(f"\n```\n{t_pairs}\n```\n")
        expect("a code transparency certificate the READMEs show", shown, passes=True)

        # Google's three certificates for Basic on Google Play (ADR 0031), read on 2026-12-09: all three or none.
        play = [certificate(ROOT / pem) for pem in PLAY_KEYS]
        mldsa_first = groups_of(play[2][1])[0]
        for path in ("README.md", "keys/README.md"):
            planted(after, f"{path} without Google's ML-DSA certificate", lambda r, p=path: edit(
                r, p, mldsa_first, flipped(mldsa_first)))
        planted(after, "one of Google's three certificates missing from keys/", lambda r: (r / PLAY_KEYS[1]).unlink())
        planted(after, "a Google row for Basic on Google Play at grade 2", lambda r: edit(
            r, "data/app-signers/signers.tsv", f"{play[0][0]}\t1\t", f"{play[0][0]}\t2\t"))
        planted(after, "Basic on Google Play's key set open", lambda r: edit(
            r, "data/app-signers/apps.tsv", "Datapavan Basic on Google Play\tyes", "Datapavan Basic on Google Play\tno"))
        planted(after, "a fourth key recorded for Basic on Google Play", lambda r: open(
            r / "data/app-signers/signers.tsv", "a").write(f"{PLAY}\t{'e' * 64}\t1\tgoogle\tplay\tno\t2026-12-09\thttps://example.org\t-\n"))
        planted(after, "a published Google row on another channel", lambda r: edit(
            r, "data/app-signers/sources.tsv", f"{PLAY}\tplay\tgoogle\tpublished", f"{PLAY}\tgithub\tgoogle\tpublished"))
        # As the files were before 2026-12-09: no certificate, no row, no fingerprint.
        unplayed = tmp / "unplayed"
        shutil.copytree(after, unplayed)
        for pem in PLAY_KEYS:
            (unplayed / pem).unlink()
        for name in ("apps.tsv", "signers.tsv", "sources.tsv", "play.tsv"):
            path = unplayed / "data/app-signers" / name
            lines = path.read_text(encoding="utf-8").splitlines(keepends=True)
            path.write_text("".join(line for line in lines if not line.startswith(f"{PLAY}\t")), encoding="utf-8")
        for path in ("README.md", "keys/README.md"):
            text = (unplayed / path).read_text(encoding="utf-8")
            for _, pairs_ in play:
                for value in [pairs_] + groups_of(pairs_):
                    text = text.replace(value, "")
            (unplayed / path).write_text(text, encoding="utf-8")
        expect("the files with Google's certificates for Basic on Google Play taken out", unplayed, passes=True)
        planted(unplayed, "a row for Basic on Google Play before its certificates are in keys/", lambda r: open(
            r / "data/app-signers/apps.tsv", "a").write(f"{PLAY}\tDatapavan Basic on Google Play\tyes\tnote\n"))
    if failures:
        sys.exit("\n".join(["CHECK-KEYS TEST FAILED:"] + failures))
    print("check-keys-test: every planted mismatch was caught")


main()
