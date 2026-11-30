"""Checks a release's signed files on the main system, from the published keys only (docs/RELEASE.md,
"Every release", step 7). It needs no secret and trusts nothing that came back from the offline system
except through a signature or a hash that the notes name.

    python3 -I scripts/verify-signed.py DIRECTORY [COMMIT] [EDITION] [--keys KEYS]

DIRECTORY holds what the offline steps wrote: notes.txt and notes.txt.sig, the signed APKs and the data pack
that the notes name, and the tag's SHA256SUMS. COMMIT, by default HEAD, is the release commit.

From 0.2.0 one tag holds both editions with one notes file (ADR 0049, decision 6). Its first line is
"Datapavan Basic and Datapavan Advanced <version>"; the commit, the data pack and its fingerprint follow once,
then one block for each edition: its name ("Datapavan Basic"), "APK:", "APK SHA-256:", "Signing certificate
SHA-256:" and, after a rotation (decision 3), "Rotated from:". Each block's APK is checked against the edition's
certificate in keys/ (datapavan-release.pem, datapavan-advanced-release.pem). EDITION, basic or advanced,
checks that edition's block alone, as a rehearsal of one edition writes it ("Datapavan Advanced <version>",
with one block). The tag's SHA256SUMS, written offline and not signed, must list exactly the tag's files, with
the hashes the notes give for the APKs. Releases up to 0.1.2, before the editions, began "Datapavan <version>",
named datapavan-<version>.apk and had no blocks; they are checked as before.

--keys reads the certificates and public keys from another folder than keys/, for a rehearsal with throwaway
keys (scripts/release-rehearsal.sh): what it checks is then a rehearsal, never a release.

Needs openssl and apksigner (the newest build-tools under ANDROID_HOME), not signify, which the main system
lacks: signify's signatures are Ed25519, which openssl checks.
"""

import base64
import hashlib
import os
import pathlib
import re
import subprocess
import sys
import tempfile
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
KEYS = ROOT / "keys"
EDITIONS = {"basic": "Datapavan Basic", "advanced": "Datapavan Advanced"}
CERTIFICATES = {"basic": "datapavan-release.pem", "advanced": "datapavan-advanced-release.pem"}
BOTH = "Datapavan Basic and Datapavan Advanced"
# The DER prefix of an Ed25519 public key (RFC 8410), followed by its 32 bytes.
ED25519_DER_PREFIX = bytes.fromhex("302a300506032b6570032100")


def fail(message):
    print(f"VERIFY FAILED: {message}", file=sys.stderr)
    sys.exit(1)


def ok(message):
    print(f"ok: {message}")


def sha256_file(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def signify_verify(signed, purpose):
    """Checks a file in signify's embedded format (`signify -S -e`) and returns the signed bytes. The
    key is the one in keys/ whose key number the signature names, and it must be a key for `purpose`
    ("notes" or "data"), so that a data key cannot vouch for release notes or the other way round."""
    if not signed.is_file():
        fail(f"no {signed.name}")
    lines = signed.read_bytes().split(b"\n", 2)
    if len(lines) < 3 or not lines[0].startswith(b"untrusted comment: "):
        fail(f"{signed.name} is not in signify's embedded format")
    signature = base64.b64decode(lines[1], validate=True)
    if len(signature) != 74 or signature[:2] != b"Ed":
        fail(f"{signed.name} has no Ed25519 signature")
    matches = []
    for pub in sorted(KEYS.glob("*.pub")):
        key = base64.b64decode(pub.read_text().splitlines()[1], validate=True)
        if len(key) == 42 and key[:2] == b"Ed" and key[2:10] == signature[2:10]:
            matches.append((pub, key))
    if len(matches) != 1:
        fail(f"{signed.name}: {len(matches)} keys in {KEYS} have its key number")
    pub, key = matches[0]
    if not pub.name.startswith(f"datapavan-{purpose}-"):
        fail(f"{signed.name} is signed with {pub.name}, which is not a {purpose} key")
    with tempfile.TemporaryDirectory() as tmp:
        tmp = pathlib.Path(tmp)
        (tmp / "pub.der").write_bytes(ED25519_DER_PREFIX + key[10:])
        (tmp / "message").write_bytes(lines[2])
        (tmp / "signature").write_bytes(signature[10:])
        result = subprocess.run(
            ["openssl", "pkeyutl", "-verify", "-rawin", "-pubin", "-keyform", "DER",
             "-inkey", tmp / "pub.der", "-in", tmp / "message", "-sigfile", tmp / "signature"],
            capture_output=True, text=True, check=False,
        )
    if result.returncode != 0:
        fail(f"{signed.name}: the signature does not match ({(result.stdout + result.stderr).strip()})")
    ok(f"{signed.name} is signed with {pub.name} in {KEYS}")
    return lines[2]


def apksigner():
    home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or str(pathlib.Path.home() / "Android/sdk")
    tools = sorted((pathlib.Path(home) / "build-tools").glob("*/apksigner"), key=lambda p: [int(n) for n in re.findall(r"\d+", p.parent.name)])
    if not tools:
        fail(f"no apksigner under {home}/build-tools")
    return str(tools[-1])


def certificate_of(edition):
    pem = KEYS / CERTIFICATES[edition]
    if not pem.is_file():
        fail(f"no {pem}: {EDITIONS[edition]}'s certificate is not published")
    out = subprocess.run(["openssl", "x509", "-in", pem, "-noout", "-fingerprint", "-sha256"],
                         capture_output=True, text=True, check=True).stdout
    return out.split("=", 1)[1].strip().replace(":", "").lower()


def fields_of(lines, where):
    """The "Name: value" lines of a block, each name once."""
    fields = {}
    for line in lines:
        name, sep, value = line.partition(": ")
        if not sep:
            fail(f"{where}: \"{line}\" is not a field")
        if name in fields:
            fail(f"{where} has two lines for {name}")
        fields[name] = value
    return fields


def check_apk(out, edition, block, payload, label):
    """One edition's block: the APK's hash, its signature schemes and its certificate, and the data it carries."""
    for name in ("APK", "APK SHA-256", "Signing certificate SHA-256"):
        if name not in block:
            fail(f"{label}: no line for {name}")
    unknown = set(block) - {"APK", "APK SHA-256", "Signing certificate SHA-256", "Rotated from"}
    if unknown:
        fail(f"{label}: unknown lines {sorted(unknown)}")
    apk = out / block["APK"]
    if not apk.is_file():
        fail(f"no signed APK {apk.name} for {label}")
    if sha256_file(apk) != block["APK SHA-256"]:
        fail(f"{apk.name}'s SHA-256 is not the one in the notes")
    ok(f"{apk.name}'s SHA-256 is the one in the notes")

    # apksigner checks every scheme's signature over the whole file; --min-sdk-version 24 makes it
    # report v2 too, which it otherwise skips for minSdk 29 (docs/RELEASE.md, step 5).
    verified = subprocess.run([apksigner(), "verify", "--verbose", "--print-certs", "--min-sdk-version", "24", apk],
                              capture_output=True, text=True, check=False)
    rotated = "Rotated from" in block
    if verified.returncode != 0 and not rotated:
        fail(f"apksigner rejects {apk.name}: {verified.stdout}{verified.stderr}")
    if rotated:
        # A rotated release has no v2 signature (ADR 0049, decision 3), so apksigner checks it from Android 10 on.
        verified = subprocess.run([apksigner(), "verify", "--verbose", "--print-certs", "--min-sdk-version", "29", apk],
                                  capture_output=True, text=True, check=False)
        if verified.returncode != 0:
            fail(f"apksigner rejects {apk.name}: {verified.stdout}{verified.stderr}")
    report = verified.stdout
    schemes = {s: bool(re.search(rf"^Verified using {s} scheme \(APK Signature Scheme {s}\): true$", report, re.M))
               for s in ("v2", "v3")}
    if not schemes["v3"] or schemes["v2"] == rotated:
        fail(f"{apk.name} is not signed with {'v3 alone' if rotated else 'v2 and v3'}")
    if re.search(r"^Number of signers: (\d+)$", report, re.M).group(1) != "1":
        fail(f"{apk.name} has more than one signer")
    # With --verbose each scheme's signer has its lines ("V3.0 Signer: certificate SHA-256 digest: ...").
    certificates = set(re.findall(r"^[^\n]*Signer[^\n:]*: certificate SHA-256 digest: ([0-9a-f]{64})$", report, re.M))
    if len(certificates) != 1:
        fail(f"{apk.name} names {len(certificates)} signing certificates")
    certificate = certificates.pop()
    ok(f"{apk.name} is signed with {'v3 alone' if rotated else 'v2 and v3'} by one certificate")
    if block["Signing certificate SHA-256"].replace(":", "").lower() != certificate:
        fail(f"{label}: the notes name another certificate than the APK's")
    if certificate_of(edition) != certificate:
        fail(f"{apk.name}'s certificate is not {CERTIFICATES[edition]} in {KEYS}")
    ok(f"{apk.name}'s certificate is {CERTIFICATES[edition]}, as the notes say")
    if rotated:
        lineage = subprocess.run([apksigner(), "lineage", "--in", apk, "--print-certs"], capture_output=True, text=True, check=False)
        chain = re.findall(r"SHA-256 digest: ([0-9a-f]{64})", lineage.stdout)
        old = block["Rotated from"].replace(":", "").lower()
        if lineage.returncode != 0 or len(chain) < 2 or chain[-1] != certificate or chain[-2] != old:
            fail(f"{apk.name}'s lineage does not end in the certificate the notes rotated from, then its signer")
        ok(f"{apk.name}'s lineage rotates from {old[:16]}… to its signer")

    with zipfile.ZipFile(apk) as zipped:
        if zipped.read("assets/data/bundled.payload") != payload:
            fail(f"the data pack holds other data than {apk.name} carries")
    ok(f"{apk.name} carries the data pack's data")
    return apk


def check_sums(out, expected):
    """The tag's SHA256SUMS (decision 6): every file of the tag but itself, with the hashes the notes give."""
    sums = out / "SHA256SUMS"
    if not sums.is_file():
        fail("no SHA256SUMS: the tag lists every file it holds")
    listed = {}
    for line in sums.read_text().splitlines():
        digest, name = line.split(maxsplit=1)
        listed[name.lstrip("*")] = digest
    if set(listed) != set(expected):
        fail(f"SHA256SUMS lists {sorted(listed)}, not the tag's files {sorted(expected)}")
    for name, digest in listed.items():
        if digest != sha256_file(out / name):
            fail(f"SHA256SUMS: {name} differs")
        if expected[name] and digest != expected[name]:
            fail(f"SHA256SUMS: {name}'s hash is not the one in the notes")
    ok("SHA256SUMS lists exactly the tag's files, with the hashes the notes give")


def main():
    global KEYS
    args = sys.argv[1:]
    if "--keys" in args:
        at = args.index("--keys")
        if at + 1 >= len(args):
            fail("--keys needs a folder")
        KEYS = pathlib.Path(args[at + 1]).resolve()
        del args[at:at + 2]
        print(f"!! keys from {KEYS}, not keys/: a rehearsal, never a release")
    editions = [a for a in args[1:] if a in EDITIONS]
    commits = [a for a in args[1:] if a not in EDITIONS]
    if not args or len(editions) > 1 or len(commits) > 1:
        fail("usage: python3 -I scripts/verify-signed.py DIRECTORY [COMMIT] [basic|advanced] [--keys KEYS]")
    only = editions[0] if editions else None
    out = pathlib.Path(args[0])
    commit = subprocess.run(["git", "-C", ROOT, "rev-parse", commits[0] if commits else "HEAD"],
                            capture_output=True, text=True, check=True).stdout.strip()

    notes = signify_verify(out / "notes.txt.sig", "notes")
    if notes != (out / "notes.txt").read_bytes():
        fail("the signed notes differ from notes.txt")
    ok("notes.txt is what was signed")
    text = notes.decode()
    if "@@" in text:
        fail("the notes still hold a placeholder")
    title = text.splitlines()[0]

    gradle = subprocess.run(["git", "-C", ROOT, "show", f"{commit}:android/app/build.gradle.kts"],
                            capture_output=True, text=True, check=True).stdout
    version = re.search(r'^\s*versionName = "(.+)"$', gradle, re.M).group(1)
    # Advanced's version is on a line of its own (app/build.gradle.kts), and is Basic's.
    line = re.search(r'^\s*if \(advanced\) \{ versionCode = \d+; versionName = "(.+)" \}$', gradle, re.M)
    if line and line.group(1) != version:
        fail(f"the commit gives Advanced version {line.group(1)}, Basic {version}")

    # Before the editions (ADR 0045), up to 0.1.2: no blocks, one APK without the edition in its name.
    if tuple(int(n) for n in version.split(".")) <= (0, 1, 2):
        legacy(out, text, commit, version, only)
        return

    paragraphs = [p.splitlines() for p in text.split("\n\n")]
    if paragraphs[0] == [f"{BOTH} {version}"]:
        named = ["basic", "advanced"]
    elif only and paragraphs[0] == [f"{EDITIONS[only]} {version}"]:
        named = [only]
    else:
        fail(f"the notes begin \"{title}\", not \"{BOTH} {version}\"")
    ok(f"the notes are for {title}, the commit's version")
    header = fields_of(paragraphs[1], "the notes' header")
    if set(header) != {"Commit", "Data pack", "Data pack fingerprint"}:
        fail(f"the notes' header has {sorted(header)}, not the commit, the data pack and its fingerprint")
    if header["Commit"] != commit:
        fail(f"the notes name commit {header['Commit']}, not {commit}")
    ok(f"the notes name the release commit {commit[:12]}")
    blocks = {}
    for paragraph in paragraphs[2:]:
        for edition, name in EDITIONS.items():
            if paragraph and paragraph[0] == name:
                if edition in blocks:
                    fail(f"the notes have two blocks for {name}")
                blocks[edition] = fields_of(paragraph[1:], f"{name}'s block")
    if sorted(blocks) != sorted(named):
        fail(f"the notes have blocks for {sorted(blocks)}, not {named}")
    for edition in named:
        expected = f"datapavan-{edition}-{version}.apk"
        if blocks[edition].get("APK") != expected:
            fail(f"{EDITIONS[edition]}'s block names {blocks[edition].get('APK')}, not {expected}")

    pack = out / header["Data pack"]
    if not re.fullmatch(r"datapavan-data-[1-9][0-9]*\.pack", pack.name):
        fail(f"the notes name the data pack {pack.name}")
    payload = signify_verify(pack, "data")
    if hashlib.sha256(payload).hexdigest() != header["Data pack fingerprint"]:
        fail(f"{pack.name}'s fingerprint is not the one in the notes")
    ok(f"{pack.name}'s fingerprint is the one in the notes")

    checked = only and [only] or named
    for edition in checked:
        check_apk(out, edition, blocks[edition], payload, f"{EDITIONS[edition]}'s block")
    if not only:
        tag = {blocks[e]["APK"]: blocks[e]["APK SHA-256"] for e in named}
        tag.update({pack.name: "", "notes.txt": "", "notes.txt.sig": ""})
        check_sums(out, tag)
    elif (out / "SHA256SUMS").is_file():
        print("!! one edition checked: SHA256SUMS is checked when both editions are")
    print(f"== the signed files of {title} check out" + (f" ({EDITIONS[only]} only)" if only else ""))


def legacy(out, text, commit, version, only):
    """Notes of 0.1.2 and earlier: "Datapavan <version>" and one APK, signed with Basic's key."""
    if only == "advanced":
        fail(f"{version} is before Datapavan Advanced")
    if text.splitlines()[0] != f"Datapavan {version}":
        fail(f"the notes begin \"{text.splitlines()[0]}\", not \"Datapavan {version}\"")
    fields = {}
    for line in text.splitlines():
        name, sep, value = line.partition(": ")
        if sep and name in ("Commit", "APK", "APK SHA-256", "Signing certificate SHA-256", "Data pack", "Data pack fingerprint"):
            if name in fields:
                fail(f"the notes have two lines for {name}")
            fields[name] = value
    if fields.get("Commit") != commit:
        fail(f"the notes name commit {fields.get('Commit')}, not {commit}")
    ok(f"the notes are for Datapavan {version} and name the release commit {commit[:12]}")
    if fields.get("APK") != f"datapavan-{version}.apk":
        fail(f"no signed APK datapavan-{version}.apk")
    pack = out / fields["Data pack"]
    payload = signify_verify(pack, "data")
    if hashlib.sha256(payload).hexdigest() != fields["Data pack fingerprint"]:
        fail(f"{pack.name}'s fingerprint is not the one in the notes")
    ok(f"{pack.name}'s fingerprint is the one in the notes")
    block = {k: fields[k] for k in ("APK", "APK SHA-256", "Signing certificate SHA-256")}
    check_apk(out, "basic", block, payload, "the notes")
    sums = out / "SHA256SUMS"
    if sums.is_file():
        for line in sums.read_text().splitlines():
            digest, name = line.split(maxsplit=1)
            name = name.lstrip("*")
            if (out / name).is_file() and sha256_file(out / name) != digest:
                fail(f"SHA256SUMS: {name} differs")
        ok("SHA256SUMS agrees with the files it names that are here")
    print(f"== the signed files of Datapavan {version} check out")


if __name__ == "__main__":
    main()
