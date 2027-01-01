#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Checks that every place that publishes Datapavan's keys matches the files in keys/ (ADR 0024, ADR 0049).

    scripts/check-keys.py [--root DIRECTORY]

People compare these fingerprints to tell a genuine copy from a fake, and the app's self-check reads
the same value from data/app-signers. A typing mistake in any of them would make a genuine copy look
fake, so each one is compared with the certificate itself. Part of scripts/check.sh.

Each edition has a signing key of its own (ADR 0049, decision 1), and decision 2 lists where both
fingerprints are published: the README's "Checking a copy", keys/ and keys/README.md, RELEASE.md, the
website's source (site/hugo.toml) and its built pages in every language (docs/site/), the edition's F-Droid
recipe (AllowedAPKSigningKeys), and data/app-signers (apps.tsv, signers.tsv and sources.tsv). Until
Datapavan Advanced's certificate is in keys/, no place may carry a fingerprint for it, so that nothing is
published that the check cannot compare. More generally, every fingerprint these places show must be a certificate
kept in keys/ (the review's K-4): the documents' and pages' fingerprints of 32 colon-separated pairs, the website's,
the recipes' AllowedAPKSigningKeys, and every row of data/app-signers for an edition's package. An edition's row
other than its current certificate's must be an earlier certificate kept in keys/, not another key of the project. The compromised marks in signers.tsv's last column must be the
ones compromised.tsv lists (ADR 0049, decision 3), each on every row that holds its certificate. Once keys/datapavan-play-transparency.pem exists, the
README and keys/README.md show its fingerprint (ADR 0057). Google's certificates for Basic on Google Play
(ADR 0031; three, since Play's "quantum-ready" signing pairs a classical and an ML-DSA key for Android 17 with another
classical key for older versions) are kept in keys/ too: all three or none; once there, both READMEs show each, and
data/app-signers records exactly those three for org.visadahyu.datapavan.lite, published, grade 1, Google's, in a
closed key set. --root runs the check on another copy of these files, which scripts/check-keys-test.py uses.
"""
import argparse
import base64
import hashlib
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
# Each edition: its package, its certificate in keys/, its F-Droid recipe and its name in apps.tsv.
EDITIONS = [
    ("Datapavan Basic", "org.visadahyu.datapavan", "keys/datapavan-release.pem",
     "docs/fdroid/org.visadahyu.datapavan.yml", "Datapavan"),
    ("Datapavan Advanced", "org.visadahyu.datapavan.advanced", "keys/datapavan-advanced-release.pem",
     "docs/fdroid/org.visadahyu.datapavan.advanced.yml", "Datapavan Advanced"),
]
# People read the fingerprints in these, in one line or in several.
DOCUMENTS = ("README.md", "keys/README.md", "docs/RELEASE.md")
# Basic's code transparency certificate on Google Play (ADR 0057), made offline with Play's upload key.
TRANSPARENCY = "keys/datapavan-play-transparency.pem"
# Google's certificates for Basic on Google Play (ADR 0031): the v3 block's, for Android 16 and lower, then the v3.2
# hybrid block's classical and ML-DSA-65 halves, for Android 17 and higher.
PLAY_PACKAGE, PLAY_LISTED = "org.visadahyu.datapavan.lite", "Datapavan Basic on Google Play"
PLAY_KEYS = ("keys/google-play-basic.pem", "keys/google-play-basic-hybrid-classical.pem",
             "keys/google-play-basic-hybrid-mldsa.pem")
RECORD_KEY = "keys/datapavan-record-1.pub"
GROUP = re.compile(r'"((?:[0-9A-F]{2}:){7}[0-9A-F]{2})"')
# A run of colon-separated pairs, once a line or a <br> that ends in a colon is joined to the next.
PAIRS = re.compile(r"(?<![0-9A-Fa-f])(?:[0-9A-Fa-f]{2}:)+[0-9A-Fa-f]{2}(?![0-9A-Fa-f])")

problems = []


def text(path):
    return (ROOT / path).read_text(encoding="utf-8")


def rows(path):
    return [line.split("\t") for line in text(path).splitlines() if line and not line.startswith("#")]


def public_key(path):
    """The second line of a signify public key file, which is the key itself."""
    lines = text(path).splitlines()
    if len(lines) != 2 or not lines[0].endswith("public key"):
        problems.append(f"{path} is not a signify public key file")
        return ""
    return lines[1]


def certificate_digest(path):
    pem = re.search(r"-----BEGIN CERTIFICATE-----(.*?)-----END CERTIFICATE-----", text(path), re.S)
    if not pem:
        sys.exit(f"{path} holds no certificate")
    return hashlib.sha256(base64.b64decode(pem.group(1))).hexdigest()


def site_pages():
    """The website's built front pages: English at the root, and one folder for each other language."""
    return sorted(p.relative_to(ROOT).as_posix() for p in (ROOT / "docs/site").glob("**/index.html")
                  if p.parent == ROOT / "docs/site" or (p.parent.parent == ROOT / "docs/site" and len(p.parent.name) == 2))


def hugo_fingerprints():
    """Every fingerprint site/hugo.toml gives, written there as four quoted groups of eight pairs each."""
    found = set()
    for line in text("site/hugo.toml").splitlines():
        groups = GROUP.findall(line)
        if len(groups) == 4:
            found.add(":".join(groups))
    return found


def kept_certificates():
    """Every certificate kept in keys/, as its SHA-256 -> its file."""
    return {certificate_digest(p.relative_to(ROOT).as_posix()): p.name for p in sorted((ROOT / "keys").glob("*.pem"))}


def shown_fingerprints(content):
    """The fingerprints a document or page shows: runs of 32 colon-separated pairs. A run of 33 may be a word's last
    two letters before a colon ("code:FA:6A:…"), so either end of it counts; a longer run is returned whole."""
    joined = re.sub(r":(?:\s|<br>)+", ":", content)
    for run in PAIRS.findall(joined):
        pairs = run.lower().split(":")
        if len(pairs) >= 32:
            yield ["".join(pairs[i:i + 32]) for i in range(len(pairs) - 31)] if len(pairs) <= 33 else ["".join(pairs)]


def check_shown(kept):
    """Every fingerprint the published places show is a certificate kept in keys/ (the review's K-4)."""
    for path in DOCUMENTS + tuple(site_pages()):
        for candidates in shown_fingerprints(text(path)):
            if not set(candidates) & set(kept):
                problems.append(f"{path} shows the fingerprint {candidates[0]}, which is no certificate in keys/")
    for pairs in sorted(hugo_fingerprints()):
        if pairs.replace(":", "").lower() not in kept:
            problems.append(f"site/hugo.toml gives the fingerprint {pairs}, which is no certificate in keys/")
    for _, _, _, recipe, _ in EDITIONS:
        if (ROOT / recipe).is_file():
            block = re.search(r"^AllowedAPKSigningKeys:(.*(?:\n\s+-.*)*)", text(recipe), re.M)
            for digest in re.findall(r"[0-9a-fA-F]{64}", block.group(1) if block else ""):
                if digest.lower() not in kept:
                    problems.append(f"{recipe}: AllowedAPKSigningKeys names {digest}, which is no certificate in keys/")
    packages = {package for _, package, _, _, _ in EDITIONS}
    for r in rows("data/app-signers/signers.tsv"):
        if r[0] in packages and r[1] not in kept:
            problems.append(f"data/app-signers/signers.tsv: {r[0]} {r[1]} is no certificate in keys/")
    for r in rows("data/app-signers/sources.tsv"):
        if r[0] in packages and len(r) > 5 and r[5].replace(":", "").lower() not in kept:
            problems.append(f"data/app-signers/sources.tsv: {r[0]} names {r[5]}, which is no certificate in keys/")


def check_edition(name, package, pem, recipe, listed, earlier):
    """The checks for an edition whose certificate is in keys/. Returns its digest. earlier: the certificates kept in
    keys/ that are no edition's current one and not the code transparency key's, which may be an earlier key's."""
    digest = certificate_digest(pem)
    pairs = ":".join(digest[i:i + 2] for i in range(0, 64, 2)).upper()
    for path in DOCUMENTS + tuple(site_pages()):
        if pairs not in re.sub(r"\s|<br>", "", text(path)):
            problems.append(f"{path} does not show {name}'s fingerprint {pairs}")
    if pairs not in hugo_fingerprints():
        problems.append(f"site/hugo.toml does not give {name}'s fingerprint {pairs}")
    if not (ROOT / recipe).is_file() or f"AllowedAPKSigningKeys: {digest}\n" not in text(recipe):
        problems.append(f"{recipe}: AllowedAPKSigningKeys is not {digest}")

    published = [r for r in rows("data/app-signers/sources.tsv") if r[0] == package and r[3] == "published"]
    if [(r[2], r[5].replace(":", "").lower()) for r in published] != [("developer", digest)]:
        problems.append(f"data/app-signers/sources.tsv needs one published developer row for {package} with {digest}")
    signers = [r for r in rows("data/app-signers/signers.tsv") if r[0] == package]
    current = [r for r in signers if r[1] == digest]
    if [(r[2], r[3], r[5], r[8] if len(r) > 8 else "") for r in current] != [("1", "developer", "no", "-")]:
        problems.append(f"data/app-signers/signers.tsv needs one grade 1 developer row for {package} with {digest}, "
                        "not marked compromised")
    # After a rotation, the older certificates of the lineage keep their rows (ADR 0049, decision 3), and their
    # certificates stay in keys/: a row with no certificate to compare is no proof of an earlier key (K-4).
    for r in signers:
        if r[1] != digest and ((r[2], r[3], r[5]) != ("1", "developer", "no") or r[1] not in earlier):
            problems.append(f"data/app-signers/signers.tsv: {package} {r[1]} is not an earlier developer key "
                            "whose certificate is kept in keys/")
    if [(r[1], r[2]) for r in rows("data/app-signers/apps.tsv") if r[0] == package] != [(listed, "yes")]:
        problems.append(f"data/app-signers/apps.tsv needs {package} named \"{listed}\" with a closed key set")
    return digest


def check_play():
    """Google's certificates for Basic on Google Play: all three in keys/ or none. Returns their digests."""
    present = [pem for pem in PLAY_KEYS if (ROOT / pem).is_file()]
    if not present:
        for path in ("apps.tsv", "signers.tsv", "sources.tsv"):
            if any(r[0] == PLAY_PACKAGE for r in rows(f"data/app-signers/{path}")):
                problems.append(f"data/app-signers/{path} has a row for {PLAY_PACKAGE}, whose certificates are not in keys/")
        return []
    if len(present) != len(PLAY_KEYS):
        problems.append("keys/ holds " + ", ".join(present) + " but not all of " + ", ".join(PLAY_KEYS))
    digests = [certificate_digest(pem) for pem in present]
    for digest in digests:
        pairs = ":".join(digest[i:i + 2] for i in range(0, 64, 2)).upper()
        for path in ("README.md", "keys/README.md"):
            if pairs not in re.sub(r"\s|<br>", "", text(path)):
                problems.append(f"{path} does not show Google's certificate {pairs} for Basic on Google Play")
    published = sorted((r[1], r[2], r[5].replace(":", "").lower()) for r in rows("data/app-signers/sources.tsv")
                       if r[0] == PLAY_PACKAGE and r[3] == "published")
    if published != sorted(("play", "google", d) for d in digests):
        problems.append(f"data/app-signers/sources.tsv needs one published Google row on play for {PLAY_PACKAGE} "
                        "with each certificate in keys/, and no other")
    signers = sorted((r[1], r[2], r[3], r[5], r[8] if len(r) > 8 else "") for r in rows("data/app-signers/signers.tsv")
                     if r[0] == PLAY_PACKAGE)
    if signers != sorted((d, "1", "google", "no", "-") for d in digests):
        problems.append(f"data/app-signers/signers.tsv needs a grade 1 Google row for {PLAY_PACKAGE} with each "
                        "certificate in keys/, not marked compromised, and no other")
    if [(r[1], r[2]) for r in rows("data/app-signers/apps.tsv") if r[0] == PLAY_PACKAGE] != [(PLAY_LISTED, "yes")]:
        problems.append(f"data/app-signers/apps.tsv needs {PLAY_PACKAGE} named \"{PLAY_LISTED}\" with a closed key set")
    return digests


def check_unpublished(name, package, recipe):
    """Before an edition's certificate is in keys/, nothing may publish a fingerprint for it."""
    for path in ("apps.tsv", "signers.tsv", "sources.tsv"):
        if any(r[0] == package for r in rows(f"data/app-signers/{path}")):
            problems.append(f"data/app-signers/{path} has a row for {package}, whose certificate is not in keys/ yet")
    if (ROOT / recipe).is_file() and re.search(r"^AllowedAPKSigningKeys:", text(recipe), re.M):
        problems.append(f"{recipe} names a signing key for {name}, whose certificate is not in keys/ yet")
    print(f"keys: {name}'s certificate is not in keys/ yet, and no place names one for it")


def check_marks():
    """signers.tsv's last column holds what compromised.tsv lists, and nothing else (ADR 0049, decision 3). A leak
    belongs to a key, so a certificate's mark is the same on every row that holds it, whatever the package."""
    listed = {}
    for r in rows("data/app-signers/compromised.tsv"):
        if r[1] in listed:
            problems.append(f"data/app-signers/compromised.tsv lists {r[1]} twice")
        listed[r[1]] = r[2]
    by_digest = {}
    for r in rows("data/app-signers/signers.tsv"):
        mark = r[8] if len(r) == 9 else None
        if mark is None or not (mark == "-" or re.fullmatch(r"[0-9]{4}-[0-9]{2}-[0-9]{2}", mark)):
            problems.append(f"data/app-signers/signers.tsv: {r[0]} {r[1]} has no compromised column (a date or -) last")
        else:
            by_digest.setdefault(r[1], set()).add(mark)
    for digest, marks in sorted(by_digest.items()):
        if len(marks) > 1:
            problems.append(f"data/app-signers/signers.tsv marks {digest} on some of its rows and not on others: "
                            "a leak belongs to the key, on every package it signs")
    marked = {d: m.pop() for d, m in by_digest.items() if len(m) == 1 and m != {"-"}}
    if marked != listed:
        problems.append("data/app-signers/signers.tsv's compromised marks are not compromised.tsv's: "
                        "run data/app-signers/update.py --marks-only")


def main():
    global ROOT
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--root", type=pathlib.Path, default=ROOT)
    ROOT = parser.parse_args().root.resolve()

    kept = kept_certificates()
    current = {certificate_digest(pem) for _, _, pem, _, _ in EDITIONS if (ROOT / pem).is_file()}
    if (ROOT / TRANSPARENCY).is_file():
        current.add(certificate_digest(TRANSPARENCY))
    current |= {certificate_digest(pem) for pem in PLAY_KEYS if (ROOT / pem).is_file()}
    earlier = set(kept) - current
    digests = []
    for name, package, pem, recipe, listed in EDITIONS:
        if (ROOT / pem).is_file():
            digests.append((name, check_edition(name, package, pem, recipe, listed, earlier)))
        elif package == EDITIONS[0][1]:
            sys.exit(f"{pem} is missing")
        else:
            check_unpublished(name, package, recipe)
    # The code transparency key of Basic on Google Play (ADR 0057), once its certificate is published.
    if (ROOT / TRANSPARENCY).is_file():
        digest = certificate_digest(TRANSPARENCY)
        pairs = ":".join(digest[i:i + 2] for i in range(0, 64, 2)).upper()
        for path in ("README.md", "keys/README.md"):
            if pairs not in re.sub(r"\s|<br>", "", text(path)):
                problems.append(f"{path} does not show the code transparency certificate's fingerprint {pairs}")
        digests.append(("the code transparency key", digest))
    digests += [(f"Google's {pathlib.Path(pem).stem}", d) for pem, d in zip(PLAY_KEYS, check_play())]
    # One key per edition (ADR 0049, decision 1), and the code transparency key apart from both (ADR 0057).
    if len({d for _, d in digests}) != len(digests):
        problems.append("two of Datapavan's keys in keys/ share one certificate")
    check_marks()
    check_shown(kept)

    data_key = public_key("keys/datapavan-data-1.pub")
    notes_key = public_key("keys/datapavan-notes-1.pub")
    if f"key {data_key}\n" not in text("data/PACK"):
        problems.append(f"data/PACK does not name the data-signing key {data_key}")
    shown = [("data-signing", data_key), ("release notes", notes_key)]
    # The public record's submit key (ADR 0062), once it is published; check-published.py holds the app's pin to it.
    if (ROOT / RECORD_KEY).is_file():
        shown.append(("public record's", public_key(RECORD_KEY)))
    for path in ("README.md", "keys/README.md"):
        for key_name, key in shown:
            if key not in text(path):
                problems.append(f"{path} does not show the {key_name} key {key}")

    if problems:
        sys.exit("\n".join(problems))
    print("keys: every published copy matches keys/ (" + "; ".join(f"{n} {d[:16]}…" for n, d in digests) + ")")


main()
