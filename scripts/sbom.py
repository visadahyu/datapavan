#!/usr/bin/env python3
"""The software bill of materials of each edition, in CycloneDX 1.6 JSON (ADR 0039, gate 5: each release carries its
software bill of materials; ADR 0043). One file per edition (Basic, Advanced, and Basic for Google Play), from what the
build already pins and no new dependency:

  - the Java and Kotlin libraries of the edition's release build: the build's own record of its resolved runtime
    classpath (android/app/build/reports/jvm-components/release.txt for Basic and for the Play edition, which shares
    Basic's build directory, build-advanced/... for Advanced, which android/app/build.gradle.kts's checkJvmComponents
    writes with each module's version), each with the SHA-256 that android/gradle/verification-metadata.xml pins for
    its archive and the licence row of licences/jvm-components.tsv;
  - the Rust crates inside the edition's native libraries (licences/native-core.txt in every edition,
    native-network.txt in Advanced: the crates the build compiles in, from scripts/licences.py), each with the SHA-256
    that core/Cargo.lock pins for its package;
  - the toolchain parts linked into the native libraries: Rust's standard library (std, core, alloc,
    compiler_builtins) at the version rust-toolchain.toml pins, and the Android NDK at the version
    android/app/build.gradle.kts pins, whose libunwind Rust's std links in. Neither has a hash here: the pins are
    version numbers;
  - the data each edition bundles: every dataset of the data pack (each folder of data/ but dbip-asn, asn-table,
    resolvers and messengers, with the files the build takes), and in Advanced the organisation table
    (data/asn-table/asn.bin, at the commit the tree pins) and the files compiled into the network part's engine.
    A dataset's hash is the SHA-256 of its sha256sum lines, sorted by path; a file's is its own.

Written for a release (scripts/release-build.sh), a bill also names the commit (a vcs reference) and the unsigned file
it describes, with that file's SHA-256 and the SHA-256 of each native library inside it, which signing leaves as they
are.

    scripts/sbom.py --check                 every edition's bill against the build's classpath; fails on any problem
                                            (--classpath EDITION=FILE reads that edition's classpath from another report)
    scripts/sbom.py DIRECTORY --file EDITION=FILE ...
                                            writes datapavan-basic-<version>.cdx.json, datapavan-advanced-<version>.cdx.json
                                            and datapavan-basic-play-<version>.cdx.json, each describing its edition's
                                            unsigned APK or bundle FILE (every edition's FILE is needed)
    scripts/sbom.py --self-test             the check's own test on made-up inputs: a library added to one edition fails
                                            until it is listed

The check fails for a library on an edition's classpath that has no row of that edition in licences/jvm-components.tsv,
that verification-metadata.xml pins no archive for, or whose version the report and the metadata do not share; for a
row of an edition that covers no library of it; for a crate of a native library that Cargo.lock does not pin with a
checksum; for a missing organisation table; and for a bill that does not hold the structure CycloneDX 1.6 asks of it.
It needs the classpath reports of a build (scripts/check.sh android runs it after the builds). A bill is the same on
every run of one commit: its timestamp is the commit's own date (or SOURCE_DATE_EPOCH) and its serial number is derived
from its content.
"""

import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile
import tomllib
import uuid
import xml.etree.ElementTree as ET
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
EDITIONS = ("basic", "advanced", "play")
CLASSPATH = {
    "basic": "android/app/build/reports/jvm-components/release.txt",
    "advanced": "android/app/build-advanced/reports/jvm-components/release.txt",
    "play": "android/app/build/reports/jvm-components/release.txt",
}
CRATE_FILES = {
    "basic": ["licences/native-core.txt"],
    "advanced": ["licences/native-core.txt", "licences/native-network.txt"],
    "play": ["licences/native-core.txt"],
}
NAMES = {"basic": "Datapavan Basic", "advanced": "Datapavan Advanced", "play": "Datapavan Basic for Google Play"}
APP_IDS = {"basic": "org.visadahyu.datapavan", "advanced": "org.visadahyu.datapavan.advanced", "play": "org.visadahyu.datapavan.lite"}
FILE_NAMES = {"basic": "datapavan-basic", "advanced": "datapavan-advanced", "play": "datapavan-basic-play"}
REPOSITORY = "https://github.com/visadahyu/datapavan"
GRADLE_NS = {"v": "https://schema.gradle.org/dependency-verification"}
SBOM_VERSION_LINE = {
    "basic": re.compile(r'^ *versionName = "(.*)"$', re.M),
    "advanced": re.compile(r'^ *if \(advanced\) \{ versionCode = [0-9]*; versionName = "(.*)" \}$', re.M),
    "play": re.compile(r'^ *if \(play\) \{ versionCode = [0-9]*; versionName = "(.*)" \}$', re.M),
}
NDK_LINE = re.compile(r'^ *ndkVersion = "(.*)"$', re.M)
# Datasets the data pack leaves out (android/app/build.gradle.kts, BundledDataTask): only the network part uses them.
NOT_IN_PACK = ("dbip-asn", "asn-table", "resolvers", "messengers")
# What Advanced's network part takes from data/ beside the pack (android/network/build.gradle.kts): the organisation
# table into its assets, and the tables compiled into its engine.
ADVANCED_FILES = ("data/resolvers/resolvers.tsv", "data/owners/asns.tsv", "data/owners/entities.tsv",
                  "data/messengers/clients.tsv", "data/messengers/names.tsv", "data/messengers/telegram-cidr.txt")
TABLE = "data/asn-table/asn.bin"


def read_text(path):
    with open(path, encoding="utf-8") as f:
        return f.read()


def verification_metadata(text):
    """(group, name, version) -> {artifact file name: sha256}."""
    found = {}
    for component in ET.fromstring(text).find("v:components", GRADLE_NS):
        key = (component.get("group"), component.get("name"), component.get("version"))
        found[key] = {
            a.get("name"): a.find("v:sha256", GRADLE_NS).get("value")
            for a in component.findall("v:artifact", GRADLE_NS)
            if a.find("v:sha256", GRADLE_NS) is not None
        }
    return found


def classpath(text):
    """The report's modules: [(group, artifact, version, name, licence)]."""
    modules = []
    for line in text.splitlines():
        if not line.strip():
            continue
        match = re.match(r"^OK ([^:\s]+):([^:\s]+):([^:\s]+): (.*), ([^,]+)$", line)
        if not match:
            raise ValueError(f"not a line of the classpath report: {line!r}")
        modules.append(match.groups())
    return modules


def table(text):
    """The rows of licences/jvm-components.tsv: [(pattern, name, licence, editions)]."""
    rows = []
    for line in text.splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        fields = line.split("\t")
        if len(fields) != 5:
            raise ValueError(f"not five fields by tabs: {line!r}")
        editions = {"basic", "play", "advanced"} if fields[3] == "all" else set(fields[3].split(","))
        rows.append((fields[0], fields[1], fields[2], editions))
    return rows


def covers(pattern, module):
    group = module.split(":")[0]
    if ":" in pattern:
        return module == pattern
    if pattern.endswith(".*"):
        base = pattern[:-2]
        return group == base or group.startswith(base + ".")
    return group == pattern


def crates(texts):
    """The crates the native licence files list: {(name, version): licence}."""
    found = {}
    for text in texts:
        for line in text.splitlines():
            match = re.match(r"^- (\S+) (\S+): ([^;]*)", line)
            if match:
                found[(match.group(1), match.group(2))] = match.group(3).strip()
    return found


def lock(text):
    """(name, version) -> checksum or None, from Cargo.lock."""
    return {(p["name"], p["version"]): p.get("checksum") for p in tomllib.loads(text)["package"]}


def spdx(expression):
    """Cargo's older "A/B" is "A OR B"; anything that is not an expression is left out."""
    expression = expression.replace("/", " OR ").strip()
    return expression if expression and expression != "no licence named" else None


def archive_of(artifacts, name, version):
    """The hash of the library's own archive, else of its Gradle module metadata (a Kotlin Multiplatform library's
    umbrella module holds no code; its platform module, which is also on the classpath, does)."""
    for candidate in (f"{name}-{version}.aar", f"{name}-{version}.jar"):
        if candidate in artifacts:
            return candidate, artifacts[candidate]
    archives = sorted(a for a in artifacts if a.endswith((".aar", ".jar")) and "-sources" not in a and "-javadoc" not in a)
    if len(archives) == 1:
        return archives[0], artifacts[archives[0]]
    if f"{name}-{version}.module" in artifacts:
        return f"{name}-{version}.module", artifacts[f"{name}-{version}.module"]
    return None


def sha256_bytes(data):
    return hashlib.sha256(data).hexdigest()


def sha256_file(path):
    digest = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def licence_of(root, folder):
    """The SPDX expression of a dataset's LICENSE (data/<folder>/LICENSE), or None."""
    try:
        text = read_text(os.path.join(root, "data", folder, "LICENSE"))
    except FileNotFoundError:
        return None
    match = re.search(r"SPDX-License-Identifier:\s*(\S.*)", text)
    return match.group(1).strip() if match else None


def pack_files(root):
    """The data pack's datasets as the build takes them (BundledDataTask): {folder: [path under data/]}: every file
    below data/'s own level but those whose name starts with a dot or ends in .py or .sh, outside NOT_IN_PACK."""
    data = os.path.join(root, "data")
    found = {}
    for folder in sorted(os.listdir(data)):
        if folder in NOT_IN_PACK or not os.path.isdir(os.path.join(data, folder)):
            continue
        files = []
        for where, _, names in os.walk(os.path.join(data, folder)):
            for name in names:
                extension = name.rsplit(".", 1)[1] if "." in name else ""
                if name.startswith(".") or extension in ("py", "sh"):
                    continue
                files.append(os.path.relpath(os.path.join(where, name), data).replace(os.sep, "/"))
        if files:
            found[folder] = sorted(files)
    return found


def data_component(ref, name, digest, licence, properties, version=None):
    component = {"type": "data", "bom-ref": ref, "name": name, "hashes": [{"alg": "SHA-256", "content": digest}],
                 "properties": [{"name": k, "value": v} for k, v in properties]}
    if version:
        component["version"] = version
    if licence:
        component["licenses"] = [{"expression": licence}]
    return component


def data_components(edition, root, sequence, table_commit):
    """The data the edition bundles, as CycloneDX components, and the problems found."""
    components, problems = [], []
    data = os.path.join(root, "data")
    for folder, files in pack_files(root).items():
        lines = "".join(f"{sha256_file(os.path.join(data, f))}  {f}\n" for f in files)
        components.append(data_component(
            f"datapavan-data:{folder}", f"data/{folder}", sha256_bytes(lines.encode()), licence_of(root, folder),
            [("datapavan:origin", "data pack"), ("datapavan:hash-of", "the dataset's sha256sum lines, sorted by path"),
             ("datapavan:files", str(len(files)))],
            version=f"pack {sequence}" if sequence else None))
    if edition != "advanced":
        return components, problems
    table = os.path.join(root, TABLE)
    if not os.path.isfile(table):
        problems.append(f"advanced: {TABLE} is missing: git submodule update --init data/asn-table")
    else:
        components.append(data_component(
            "datapavan-data:asn-table", TABLE, sha256_file(table), licence_of(root, "asn-table"),
            [("datapavan:origin", "organisation table, the submodule data/asn-table"), ("datapavan:hash-of", "the file")],
            version=table_commit))
    for path in ADVANCED_FILES:
        full = os.path.join(root, path)
        if not os.path.isfile(full):
            problems.append(f"advanced: {path} is missing")
            continue
        components.append(data_component(
            f"datapavan-file:{path}", path, sha256_file(full), licence_of(root, path.split("/")[1]),
            [("datapavan:origin", "compiled into the network part's engine"), ("datapavan:hash-of", "the file")]))
    return components, problems


def toolchain_components(rust_version, ndk_version):
    """The toolchain parts linked into the native libraries. Their pins are versions, so they carry no hash."""
    rust = f"pkg:generic/rust-std@{rust_version}"
    ndk = f"pkg:generic/android-ndk@{ndk_version}"
    return [
        {"type": "library", "bom-ref": rust, "name": "rust-std", "version": rust_version, "purl": rust,
         "scope": "required", "licenses": [{"expression": "MIT OR Apache-2.0"}],
         "properties": [{"name": "datapavan:origin", "value": "toolchain"},
                        {"name": "datapavan:pinned-by", "value": "rust-toolchain.toml"},
                        {"name": "datapavan:holds", "value": "std, core, alloc and compiler_builtins, linked statically into each native library"}]},
        {"type": "library", "bom-ref": ndk, "name": "android-ndk", "version": ndk_version, "purl": ndk,
         "scope": "required",
         "properties": [{"name": "datapavan:origin", "value": "toolchain"},
                        {"name": "datapavan:pinned-by", "value": "android/app/build.gradle.kts (ndkVersion)"},
                        {"name": "datapavan:holds", "value": "libunwind, which Rust's std links statically, and each shared library's start and end objects"}]},
    ]


def file_components(path):
    """The release file's native libraries, each with its SHA-256 (signing leaves them as they are)."""
    components = []
    with zipfile.ZipFile(path) as archive:
        for entry in sorted(archive.namelist()):
            if re.match(r"^(base/)?lib/[^/]+/[^/]+\.so$", entry):
                components.append({
                    "type": "file", "bom-ref": f"datapavan-file:{entry}", "name": entry,
                    "hashes": [{"alg": "SHA-256", "content": sha256_bytes(archive.read(entry))}],
                    "properties": [{"name": "datapavan:origin", "value": "native library in the release file"}],
                })
    return components


def subject_of(path, commit):
    """metadata.component's hash of the release file and the commit it was built from."""
    subject = {}
    if path:
        subject["hashes"] = [{"alg": "SHA-256", "content": sha256_file(path)}]
        subject["properties"] = [{"name": "datapavan:hash-of",
                                  "value": f"{os.path.basename(path)}, the unsigned file; the signed file a user gets differs"}]
    if commit:
        subject["externalReferences"] = [{"type": "vcs", "url": REPOSITORY, "comment": f"commit {commit}"}]
    return subject


def bill(edition, version, modules, rows, pinned, native, locked, timestamp, extra=(), subject=None):
    """The edition's CycloneDX document and the problems found building it."""
    problems = []
    rows = [r for r in rows if edition in r[3]]
    components = []
    for group, artifact, module_version, name, licence in modules:
        coordinates = f"{group}:{artifact}"
        row = next((r for r in rows if covers(r[0], coordinates)), None)
        if row is None:
            problems.append(f"{edition}: the library {coordinates} is on the classpath but has no row for the edition in licences/jvm-components.tsv")
            continue
        artifacts = pinned.get((group, artifact, module_version))
        found = archive_of(artifacts, artifact, module_version) if artifacts else None
        if found is None:
            problems.append(f"{edition}: {coordinates}:{module_version} has no archive pinned in android/gradle/verification-metadata.xml")
            continue
        archive, sha256 = found
        purl = f"pkg:maven/{group}/{artifact}@{module_version}"
        component = {
            "type": "library",
            "bom-ref": purl,
            "group": group,
            "name": artifact,
            "version": module_version,
            "purl": purl,
            "scope": "required",
            "hashes": [{"alg": "SHA-256", "content": sha256}],
            "properties": [
                {"name": "datapavan:hash-of", "value": archive},
                {"name": "datapavan:origin", "value": "gradle runtime classpath"},
            ],
        }
        expression = spdx(row[2])
        if expression:
            component["licenses"] = [{"expression": expression}]
        components.append(component)
    for row in rows:
        if not any(covers(row[0], f"{g}:{a}") for g, a, *_ in modules):
            problems.append(f"{edition}: the row {row[0]} of licences/jvm-components.tsv covers no library of the edition's classpath")
    for (name, crate_version), licence in sorted(native.items()):
        checksum = locked.get((name, crate_version))
        if not checksum:
            problems.append(f"{edition}: the crate {name} {crate_version} has no checksum pinned in core/Cargo.lock")
            continue
        purl = f"pkg:cargo/{name}@{crate_version}"
        component = {
            "type": "library",
            "bom-ref": purl,
            "name": name,
            "version": crate_version,
            "purl": purl,
            "scope": "required",
            "hashes": [{"alg": "SHA-256", "content": checksum}],
            "properties": [
                {"name": "datapavan:hash-of", "value": "crate package (Cargo.lock)"},
                {"name": "datapavan:origin", "value": "native library"},
            ],
        }
        expression = spdx(licence)
        if expression:
            component["licenses"] = [{"expression": expression}]
        components.append(component)
    components += list(extra)
    components.sort(key=lambda c: c["bom-ref"])
    subject = subject or {}
    app_ref = f"pkg:generic/{APP_IDS[edition]}@{version}"
    content = json.dumps([components, subject], sort_keys=True).encode()
    document = {
        "bomFormat": "CycloneDX",
        "specVersion": "1.6",
        "serialNumber": "urn:uuid:" + str(uuid.uuid5(uuid.NAMESPACE_URL, f"datapavan-sbom:{edition}:{version}:" +
                                                      hashlib.sha256(content).hexdigest())),
        "version": 1,
        "metadata": {
            "tools": {"components": [{"type": "application", "name": "scripts/sbom.py", "group": "org.visadahyu.datapavan"}]},
            "component": {
                "type": "application",
                "bom-ref": app_ref,
                "name": NAMES[edition],
                "version": version,
                "purl": app_ref,
                "licenses": [{"expression": "Apache-2.0"}],
                "supplier": {"name": "Visadahyu", "url": ["https://datapavan.org"]},
                **subject,
            },
        },
        "components": components,
        "dependencies": [{"ref": app_ref, "dependsOn": [c["bom-ref"] for c in components]}]
        + [{"ref": c["bom-ref"]} for c in components],
    }
    if timestamp:
        document["metadata"]["timestamp"] = timestamp
    problems += structure(document)
    return document, problems


def structure(document):
    """What CycloneDX 1.6 asks of the parts this script writes."""
    problems = []
    if document.get("bomFormat") != "CycloneDX" or document.get("specVersion") != "1.6":
        problems.append("not a CycloneDX 1.6 document")
    if not re.match(r"^urn:uuid:[0-9a-f-]{36}$", document.get("serialNumber", "")):
        problems.append("the serial number is not a urn:uuid")
    subject = document["metadata"]["component"]
    refs = [subject["bom-ref"]]
    for digest in subject.get("hashes", []):
        if not re.match(r"^[0-9a-f]{64}$", digest.get("content", "")):
            problems.append("the release file's hash is not a SHA-256")
    for component in document["components"]:
        toolchain = {"name": "datapavan:origin", "value": "toolchain"} in component.get("properties", [])
        fields = ["type", "bom-ref", "name"]
        if component.get("type") in ("library", "application"):
            fields += ["version", "purl"]
        if not toolchain:
            fields.append("hashes")
        for field in fields:
            if not component.get(field):
                problems.append(f"{component.get('bom-ref')}: no {field}")
        if not toolchain and not re.match(r"^[0-9a-f]{64}$", (component.get("hashes") or [{}])[0].get("content", "")):
            problems.append(f"{component.get('bom-ref')}: its hash is not a SHA-256")
        refs.append(component.get("bom-ref"))
    if len(refs) != len(set(refs)):
        problems.append("a bom-ref is used twice")
    for dependency in document["dependencies"]:
        for ref in [dependency["ref"]] + dependency.get("dependsOn", []):
            if ref not in refs:
                problems.append(f"the dependency {ref} is no component")
    return problems


def editions_version(gradle_text, edition):
    match = SBOM_VERSION_LINE[edition].search(gradle_text)
    if not match:
        raise ValueError(f"android/app/build.gradle.kts has no versionName for {edition}")
    return match.group(1)


def timestamp():
    epoch = os.environ.get("SOURCE_DATE_EPOCH")
    if epoch:
        return subprocess.run(["date", "-u", "-d", f"@{epoch}", "+%Y-%m-%dT%H:%M:%SZ"], capture_output=True, text=True, check=True).stdout.strip()
    done = subprocess.run(["git", "-C", ROOT, "log", "-1", "--format=%cI"], capture_output=True, text=True)
    return done.stdout.strip() if done.returncode == 0 and done.stdout.strip() else None


def git_out(*args):
    done = subprocess.run(["git", "-C", ROOT, *args], capture_output=True, text=True)
    return done.stdout.strip() if done.returncode == 0 else ""


def build_all(read=read_text, root=ROOT, classpath_files=None, release_files=None):
    """Every edition's document from the files under root: {edition: (document, problems)}."""
    gradle_text = read(os.path.join(root, "android/app/build.gradle.kts"))
    pinned = verification_metadata(read(os.path.join(root, "android/gradle/verification-metadata.xml")))
    rows = table(read(os.path.join(root, "licences/jvm-components.tsv")))
    locked = lock(read(os.path.join(root, "core/Cargo.lock")))
    rust_version = tomllib.loads(read(os.path.join(root, "rust-toolchain.toml")))["toolchain"]["channel"]
    ndk = NDK_LINE.search(gradle_text)
    if not ndk:
        sys.exit("android/app/build.gradle.kts has no ndkVersion")
    sequence = re.search(r"^sequence ([0-9]+)$", read(os.path.join(root, "data/PACK")), re.M)
    table_commit = next((f.split()[1] for f in git_out("ls-files", "-s", "--", "data/asn-table").splitlines()
                         if f.startswith("160000 ")), None)
    commit = git_out("rev-parse", "HEAD") or None
    stamp = timestamp()
    result = {}
    for edition in EDITIONS:
        path = (classpath_files or {}).get(edition) or os.path.join(root, CLASSPATH[edition])
        try:
            modules = classpath(read(path))
        except FileNotFoundError:
            sys.exit(f"{path} is missing: it is written by the build (scripts/check.sh android runs this after it)")
        native = crates([read(os.path.join(root, f)) for f in CRATE_FILES[edition]])
        extra, problems = data_components(edition, root, sequence and sequence.group(1), table_commit)
        extra += toolchain_components(rust_version, ndk.group(1))
        release_file = (release_files or {}).get(edition)
        if release_file:
            extra += file_components(release_file)
        document, more = bill(edition, editions_version(gradle_text, edition), modules, rows, pinned, native, locked, stamp,
                              extra, subject_of(release_file, commit))
        result[edition] = (document, problems + more)
    return result


def self_test():
    """The check on made-up inputs: a made-up build whose classpath, table, pins and lock are right passes, and each
    way of adding a library to one edition fails until the library is listed."""
    sha = "a" * 64
    pinned = {
        ("org.example", "lib", "1.0"): {"lib-1.0.aar": sha, "lib-1.0.module": "b" * 64},
        ("org.example", "umbrella", "1.0"): {"umbrella-1.0.module": "c" * 64},
        ("org.other", "extra", "2.0"): {"extra-2.0.jar": "d" * 64},
    }
    rows = table("org.example\tExample\tApache-2.0\tall\tLICENSE\norg.other:extra\tExtra\tMIT\tadvanced\tLICENSE\n")
    native = {("serde", "1.0.0"): "MIT/Apache-2.0"}
    locked = {("serde", "1.0.0"): "e" * 64, ("nosum", "1.0.0"): None}
    base = classpath("OK org.example:lib:1.0: Example, Apache-2.0\nOK org.example:umbrella:1.0: Example, Apache-2.0\n")
    extra = classpath("OK org.other:extra:2.0: Extra, MIT\n")

    def run(edition, modules, rows=rows, native=native, pins=pinned):
        return bill(edition, "0.2.0", modules, rows, pins, native, locked, "2026-11-30T00:00:00Z")

    document, problems = run("basic", base)
    assert not problems, problems
    assert document["specVersion"] == "1.6" and len(document["components"]) == 3
    assert {c["name"]: c["hashes"][0]["content"] for c in document["components"]}["umbrella"] == "c" * 64
    assert [c for c in document["components"] if c["name"] == "serde"][0]["licenses"] == [{"expression": "MIT OR Apache-2.0"}]
    # Advanced's own library is listed for Advanced alone: Advanced passes, Basic fails until it is.
    _, problems = run("advanced", base + extra)
    assert not problems, problems
    _, problems = run("basic", base + extra)
    assert len(problems) == 1 and "org.other:extra" in problems[0] and "no row" in problems[0], problems
    # A library no row covers.
    _, problems = run("advanced", base + classpath("OK com.new:thing:1.0: New, MIT\n"))
    assert any("com.new:thing" in p and "no row" in p for p in problems), problems
    # A library whose archive the metadata does not pin.
    _, problems = run("advanced", base + classpath("OK org.example:other:3.0: Example, Apache-2.0\n"))
    assert any("other:3.0" in p and "verification-metadata" in p for p in problems), problems
    # A row that covers nothing.
    _, problems = run("basic", base, rows=rows + table("com.gone\tGone\tMIT\tbasic\tLICENSE\n"))
    assert any("com.gone" in p and "covers no library" in p for p in problems), problems
    # A crate the lock does not pin.
    _, problems = run("basic", base, native={("nosum", "1.0.0"): "MIT"})
    assert any("nosum" in p for p in problems), problems
    _, problems = run("basic", base, native={("missing", "9.9.9"): "MIT"})
    assert any("missing" in p for p in problems), problems
    # The Play edition has a bill of its own, from Basic's classpath.
    document, problems = run("play", base)
    assert not problems and document["metadata"]["component"]["purl"] == "pkg:generic/org.visadahyu.datapavan.lite@0.2.0", problems
    # The structure's own check.
    document["components"][0]["hashes"][0]["content"] = "zz"
    assert structure(document), "a bad hash passed"
    # The data each edition bundles, the toolchain and the release file, on a made-up tree and APK.
    with tempfile.TemporaryDirectory() as root:
        def put(path, content):
            os.makedirs(os.path.dirname(os.path.join(root, path)), exist_ok=True)
            with open(os.path.join(root, path), "wb") as f:
                f.write(content if isinstance(content, bytes) else content.encode())

        put("data/CORRECTIONS.md", "not a dataset")
        put("data/blocking/LICENSE", "SPDX-License-Identifier: CC0-1.0\n")
        put("data/blocking/hosts.tsv", "a\n")
        put("data/blocking/sub/deep.tsv", "b\n")
        put("data/blocking/update.py", "left out")
        put("data/blocking/.hidden", "left out")
        put("data/dbip-asn/SOURCE", "not in the pack")
        put("data/asn-table/LICENSE", "SPDX-License-Identifier: CC-BY-4.0\n")
        for path in ADVANCED_FILES:
            put(path, path)
        expected = "".join(f"{sha256_bytes(t.encode())}  {p}\n" for p, t in (
            ("blocking/LICENSE", "SPDX-License-Identifier: CC0-1.0\n"), ("blocking/hosts.tsv", "a\n"), ("blocking/sub/deep.tsv", "b\n")))
        found, problems = data_components("basic", root, "7", "f" * 40)
        assert not problems and [c["name"] for c in found] == ["data/blocking", "data/owners"], (found, problems)
        assert found[0]["hashes"][0]["content"] == sha256_bytes(expected.encode()), found[0]
        assert found[0]["licenses"] == [{"expression": "CC0-1.0"}] and found[0]["version"] == "pack 7", found[0]
        # Advanced without its table fails; with it, the table and the engine's files are listed.
        _, problems = data_components("advanced", root, "7", "f" * 40)
        assert any("asn-table/asn.bin is missing" in p for p in problems), problems
        put(TABLE, b"\x00table")
        found, problems = data_components("advanced", root, "7", "f" * 40)
        names = {c["name"]: c for c in found}
        assert not problems and TABLE in names and all(p in names for p in ADVANCED_FILES), (sorted(names), problems)
        assert names[TABLE]["version"] == "f" * 40 and names[TABLE]["hashes"][0]["content"] == sha256_bytes(b"\x00table")
        assert names[TABLE]["licenses"] == [{"expression": "CC-BY-4.0"}]
        apk = os.path.join(root, "app.apk")
        with zipfile.ZipFile(apk, "w") as archive:
            archive.writestr("lib/arm64-v8a/libdatapavan.so", b"elf")
            archive.writestr("classes.dex", b"dex")
        files = file_components(apk)
        assert [c["name"] for c in files] == ["lib/arm64-v8a/libdatapavan.so"] and files[0]["hashes"][0]["content"] == sha256_bytes(b"elf")
        document, problems = bill("advanced", "0.2.0", base + extra, rows, pinned, native, locked, "2026-11-30T00:00:00Z",
                                  found + toolchain_components("1.99.1", "30.0.1") + files, subject_of(apk, "c" * 40))
        assert not problems, problems
        subject = document["metadata"]["component"]
        assert subject["hashes"][0]["content"] == sha256_file(apk), subject
        assert subject["externalReferences"] == [{"type": "vcs", "url": REPOSITORY, "comment": "commit " + "c" * 40}], subject
        # The toolchain carries no hash and passes; data without a hash fails.
        assert any(c["name"] == "rust-std" and "hashes" not in c for c in document["components"])
        del [c for c in document["components"] if c["name"] == TABLE][0]["hashes"]
        assert any("asn-table" in p and "no hashes" in p for p in structure(document)), structure(document)
    print("sbom.py: self-test passed")


def main(args):
    if args == ["--self-test"]:
        self_test()
        return 0
    options = {"--classpath": {}, "--file": {}}
    for option, found in options.items():
        while option in args:
            at = args.index(option)
            edition, _, path = args[at + 1].partition("=") if at + 1 < len(args) else ("", "", "")
            if edition not in EDITIONS or not path or edition in found:
                sys.exit(f"{option} takes EDITION=FILE, once per edition, with EDITION one of " + ", ".join(EDITIONS))
            found[edition] = path
            del args[at:at + 2]
    files = options["--file"]
    if args and args != ["--check"]:
        if len(args) != 1 or sorted(files) != sorted(EDITIONS):
            sys.exit("a bill to publish names the file it describes: scripts/sbom.py DIRECTORY --file basic=APK "
                     "--file advanced=APK --file play=AAB")
    results = build_all(classpath_files=options["--classpath"], release_files=files)
    failed = False
    for edition, (document, problems) in results.items():
        for problem in problems:
            print(problem, file=sys.stderr)
            failed = True
        print(f"{edition}: {len(document['components'])} components" + ("" if not problems else ", NOT ALL LISTED"))
    if failed:
        print("The software bill of materials does not match the build: list a library in licences/jvm-components.tsv "
              "(and pin it in android/gradle/verification-metadata.xml), check out data/asn-table, then run the build again.",
              file=sys.stderr)
        return 1
    if args and args != ["--check"]:
        out = args[0]
        os.makedirs(out, exist_ok=True)
        gradle_text = read_text(os.path.join(ROOT, "android/app/build.gradle.kts"))
        for edition, (document, _) in results.items():
            path = os.path.join(out, f"{FILE_NAMES[edition]}-{editions_version(gradle_text, edition)}.cdx.json")
            with open(path, "w", encoding="utf-8") as f:
                json.dump(document, f, indent=2, sort_keys=True)
                f.write("\n")
            print(f"wrote {path}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
