#!/usr/bin/env python3
"""The software bill of materials of each edition, in CycloneDX 1.6 JSON (ADR 0039, gate 5: each release carries its
software bill of materials; ADR 0043). One file per edition, from what the build already pins and no new dependency:

  - the Java and Kotlin libraries of the edition's release APK: the build's own record of its resolved runtime
    classpath (android/app/build/reports/jvm-components/release.txt for Basic, build-advanced/... for Advanced,
    which android/app/build.gradle.kts's checkJvmComponents writes with each module's version), each with the SHA-256
    that android/gradle/verification-metadata.xml pins for its archive and the licence row of licences/jvm-components.tsv;
  - the Rust crates inside the edition's native libraries (licences/native-core.txt in both editions, native-network.txt
    in Advanced: the crates the build compiles in, from scripts/licences.py), each with the SHA-256 that
    core/Cargo.lock pins for its package.

    scripts/sbom.py --check                 both editions' bills against the build's classpath; fails on any problem
                                            (--classpath EDITION=FILE reads that edition's classpath from another report)
    scripts/sbom.py DIRECTORY               writes datapavan-basic-<version>.cdx.json and datapavan-advanced-<version>.cdx.json
    scripts/sbom.py --self-test             the check's own test on made-up inputs: a library added to one edition fails
                                            until it is listed

The check fails for a library on an edition's classpath that has no row of that edition in licences/jvm-components.tsv,
that verification-metadata.xml pins no archive for, or whose version the report and the metadata do not share; for a
row of an edition that covers no library of it; for a crate of a native library that Cargo.lock does not pin with a
checksum; and for a bill that does not hold the structure CycloneDX 1.6 asks of it. It needs the classpath reports of
a build (scripts/check.sh android runs it after the builds). A bill is the same on every run of one commit: its
timestamp is the commit's own date (or SOURCE_DATE_EPOCH) and its serial number is derived from its content.
"""

import hashlib
import json
import os
import re
import subprocess
import sys
import tomllib
import uuid
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
EDITIONS = ("basic", "advanced")
CLASSPATH = {
    "basic": "android/app/build/reports/jvm-components/release.txt",
    "advanced": "android/app/build-advanced/reports/jvm-components/release.txt",
}
CRATE_FILES = {"basic": ["licences/native-core.txt"], "advanced": ["licences/native-core.txt", "licences/native-network.txt"]}
NAMES = {"basic": "Datapavan Basic", "advanced": "Datapavan Advanced"}
APP_IDS = {"basic": "org.visadahyu.datapavan", "advanced": "org.visadahyu.datapavan.advanced"}
GRADLE_NS = {"v": "https://schema.gradle.org/dependency-verification"}
SBOM_VERSION_LINE = {
    "basic": re.compile(r'^ *versionName = "(.*)"$', re.M),
    "advanced": re.compile(r'^ *if \(advanced\) \{ versionCode = [0-9]*; versionName = "(.*)" \}$', re.M),
}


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


def bill(edition, version, modules, rows, pinned, native, locked, timestamp):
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
    components.sort(key=lambda c: c["bom-ref"])
    app_ref = f"pkg:generic/{APP_IDS[edition]}@{version}"
    document = {
        "bomFormat": "CycloneDX",
        "specVersion": "1.6",
        "serialNumber": "urn:uuid:" + str(uuid.uuid5(uuid.NAMESPACE_URL, f"datapavan-sbom:{edition}:{version}:" +
                                                      hashlib.sha256(json.dumps(components, sort_keys=True).encode()).hexdigest())),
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
    refs = [document["metadata"]["component"]["bom-ref"]]
    for component in document["components"]:
        for field in ("type", "bom-ref", "name", "version", "purl", "hashes"):
            if not component.get(field):
                problems.append(f"{component.get('bom-ref')}: no {field}")
        if not re.match(r"^[0-9a-f]{64}$", (component.get("hashes") or [{}])[0].get("content", "")):
            problems.append(f"{component.get('bom-ref')}: its hash is not a SHA-256")
        refs.append(component["bom-ref"])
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


def build_all(read=read_text, root=ROOT, classpath_files=None):
    """Both editions' documents from the files under root: {edition: (document, problems)}."""
    gradle_text = read(os.path.join(root, "android/app/build.gradle.kts"))
    pinned = verification_metadata(read(os.path.join(root, "android/gradle/verification-metadata.xml")))
    rows = table(read(os.path.join(root, "licences/jvm-components.tsv")))
    locked = lock(read(os.path.join(root, "core/Cargo.lock")))
    stamp = timestamp()
    result = {}
    for edition in EDITIONS:
        path = (classpath_files or {}).get(edition) or os.path.join(root, CLASSPATH[edition])
        try:
            modules = classpath(read(path))
        except FileNotFoundError:
            sys.exit(f"{path} is missing: it is written by the build (scripts/check.sh android runs this after it)")
        native = crates([read(os.path.join(root, f)) for f in CRATE_FILES[edition]])
        result[edition] = bill(edition, editions_version(gradle_text, edition), modules, rows, pinned, native, locked, stamp)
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
    # The structure's own check.
    document["components"][0]["hashes"][0]["content"] = "zz"
    assert structure(document), "a bad hash passed"
    print("sbom.py: self-test passed")


def main(args):
    if args == ["--self-test"]:
        self_test()
        return 0
    files = {}
    while "--classpath" in args:
        at = args.index("--classpath")
        edition, _, path = args[at + 1].partition("=")
        files[edition] = path
        del args[at:at + 2]
    results = build_all(classpath_files=files)
    failed = False
    for edition, (document, problems) in results.items():
        for problem in problems:
            print(problem, file=sys.stderr)
            failed = True
        print(f"{edition}: {len(document['components'])} components" + ("" if not problems else ", NOT ALL LISTED"))
    if failed:
        print("The software bill of materials does not match the build's classpath: list the library in licences/jvm-components.tsv "
              "(and pin it in android/gradle/verification-metadata.xml), then run the build again.", file=sys.stderr)
        return 1
    if args and args != ["--check"]:
        out = args[0]
        os.makedirs(out, exist_ok=True)
        gradle_text = read_text(os.path.join(ROOT, "android/app/build.gradle.kts"))
        for edition, (document, _) in results.items():
            path = os.path.join(out, f"datapavan-{edition}-{editions_version(gradle_text, edition)}.cdx.json")
            with open(path, "w", encoding="utf-8") as f:
                json.dump(document, f, indent=2, sort_keys=True)
                f.write("\n")
            print(f"wrote {path}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
