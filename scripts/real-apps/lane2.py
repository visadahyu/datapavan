# SPDX-License-Identifier: Apache-2.0
"""The real-apps lab's lane-2 gate (audit C2 and C3 of its tooling plan), run on the workstation before an app is ever
launched.

An app that carries a traffic-sharing SDK is suspect, and suspect apps are lane 2 (CLAUDE.md, ADR 0051). The gate reads
every row of data/sdks/signatures.tsv, of every grade (Bright's and Honeygain's rows are grade 4, which the phone's own
matcher leaves out), for each SDK whose category in data/sdks/sdks.tsv is traffic-sharing, and all four match types:
- class: a class the app's DEX files define, by its exact name;
- class-prefix: a defined class whose name starts with the prefix;
- manifest-component: an activity, activity alias, service, receiver or provider the manifest declares, by its full
  class name (a name starting with a dot is the manifest's package followed by it);
- native-lib: a file lib/<abi>/<name> in an APK, by its name.
The classes come from core/engine/examples/dex_classes.rs, the manifest from `aapt2 dump xmltree`, the libraries from
the APKs' own entries. The same matcher over every category gives the scan's list of data/sdks SDKs.
"""
import os
import re
import shutil
import subprocess
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
SDKS = os.path.join(ROOT, "data", "sdks", "sdks.tsv")
SIGNATURES = os.path.join(ROOT, "data", "sdks", "signatures.tsv")
DEX_CLASSES = os.path.join(ROOT, "core", "target", "release", "examples", "dex_classes")
COMPONENTS = {"activity", "activity-alias", "service", "receiver", "provider"}
MATCH_TYPES = ("class", "class-prefix", "manifest-component", "native-lib")


def rows(path):
    with open(path, encoding="utf-8") as f:
        return [line.rstrip("\n").split("\t") for line in f if line.strip() and not line.startswith("#")]


def signatures(category="traffic-sharing", sdks=SDKS, table=SIGNATURES):
    """The (sdk, match type, identifier) rows of the SDKs of one category, or of every category with None; every grade.
    An unknown match type fails, so that a new one in the table cannot pass the gate unread."""
    wanted = {r[0] for r in rows(sdks) if category is None or (len(r) > 3 and r[3] == category)}
    out = []
    for r in rows(table):
        if r[0] not in wanted:
            continue
        if r[1] not in MATCH_TYPES:
            raise ValueError(f"{table}: unknown match type {r[1]!r} for {r[0]}")
        out.append((r[0], r[1], r[2]))
    return out


def match(table, classes, components, libraries):
    """The rows of `table` the app's defined classes, manifest components and native libraries meet, sorted."""
    classes = set(classes)
    components = set(components)
    libraries = set(libraries)
    found = set()
    for sdk, kind, ident in table:
        if kind == "class" and ident in classes:
            found.add((sdk, kind, ident))
        elif kind == "class-prefix" and any(c.startswith(ident) for c in classes):
            found.add((sdk, kind, ident))
        elif kind == "manifest-component" and ident in components:
            found.add((sdk, kind, ident))
        elif kind == "native-lib" and ident in libraries:
            found.add((sdk, kind, ident))
    return sorted(found)


def manifest_components(xmltree):
    """The full class names of the components in the text of `aapt2 dump xmltree --file AndroidManifest.xml`: each
    element line `E: NAME`, each attribute line `A: ...:name(0x01010003)="VALUE"` of the element above it at a lesser
    indent, the manifest's `package` for names that start with a dot."""
    package = ""
    stack = []  # (indent, element)
    names = []
    for line in xmltree.splitlines():
        indent = len(line) - len(line.lstrip(" "))
        text = line.strip()
        m = re.match(r"E: ([\w:.-]+)", text)
        if m:
            while stack and stack[-1][0] >= indent:
                stack.pop()
            stack.append((indent, m.group(1)))
            continue
        m = re.match(r'A: (?:[^=]*:)?(\w+)(?:\(0x[0-9a-f]+\))?="([^"]*)"', text)
        if not m or not stack:
            continue
        attribute, value = m.groups()
        element = stack[-1][1]
        if element == "manifest" and attribute == "package":
            package = value
        elif element in COMPONENTS and attribute == "name":
            names.append(value)
    return sorted({package + n if n.startswith(".") else (f"{package}.{n}" if "." not in n else n) for n in names})


def native_libraries(apk):
    with zipfile.ZipFile(apk) as z:
        return sorted({os.path.basename(n) for n in z.namelist() if n.startswith("lib/") and n.count("/") == 2 and not n.endswith("/")})


def extract_dex(apk, into):
    """Writes the APK's classes*.dex into the folder `into` and returns their paths."""
    out = []
    os.makedirs(into, exist_ok=True)
    with zipfile.ZipFile(apk) as z:
        for n in z.namelist():
            if re.fullmatch(r"classes\d*\.dex", n):
                path = os.path.join(into, n)
                with z.open(n) as src, open(path, "wb") as dst:
                    shutil.copyfileobj(src, dst)
                out.append(path)
    return sorted(out)


def aapt2_path(root=ROOT):
    """aapt2 from the Android SDK that android/local.properties names in sdk.dir, else ANDROID_HOME, the newest build
    tools first; else the one on PATH."""
    sdk = None
    props = os.path.join(root, "android", "local.properties")
    if os.path.exists(props):
        with open(props, encoding="utf-8") as f:
            for line in f:
                if line.startswith("sdk.dir="):
                    sdk = line.split("=", 1)[1].strip().replace("\\:", ":")
    sdk = sdk or os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if sdk and os.path.isdir(os.path.join(sdk, "build-tools")):
        for version in sorted(os.listdir(os.path.join(sdk, "build-tools")), reverse=True):
            path = os.path.join(sdk, "build-tools", version, "aapt2")
            if os.access(path, os.X_OK):
                return path
    found = shutil.which("aapt2")
    if not found:
        raise FileNotFoundError("no aapt2: set sdk.dir in android/local.properties or ANDROID_HOME")
    return found


def dex_classes_path(build=True):
    """The dex_classes example, built in the release profile when it is missing."""
    if not os.access(DEX_CLASSES, os.X_OK) and build:
        subprocess.run(["cargo", "build", "-q", "--release", "--example", "dex_classes", "--manifest-path",
                        os.path.join(ROOT, "core", "engine", "Cargo.toml")], check=True)
    return DEX_CLASSES


def read_apks(apks, work):
    """The defined classes, manifest components and native libraries of an app's APKs (base and splits), its DEX files
    extracted under `work`, which the caller deletes; and the APKs whose manifest aapt2 could not dump. A manifest the
    gate cannot read is a gate that did not run (the review's R12): Android may accept what aapt2 rejects, and a
    hostile APK can carry one on purpose, so the caller treats any such APK as the verdict `gate-unreadable`."""
    classes, components, libraries, unreadable = set(), set(), set(), []
    tool = dex_classes_path()
    aapt2 = aapt2_path()
    for i, apk in enumerate(apks):
        dexes = extract_dex(apk, os.path.join(work, f"dex-{i}"))
        if dexes:
            out = subprocess.run([tool, *dexes], check=True, capture_output=True, text=True).stdout
            classes.update(line for line in out.splitlines() if line)
        tree = subprocess.run([aapt2, "dump", "xmltree", "--file", "AndroidManifest.xml", apk], capture_output=True, text=True)
        if tree.returncode == 0 and re.search(r"^\s*E: manifest\b", tree.stdout, re.M):
            components.update(manifest_components(tree.stdout))
        else:
            unreadable.append(apk)
        libraries.update(native_libraries(apk))
    return classes, components, libraries, unreadable


def queue_line(path, date, package, version_code, sdk):
    """Appends one line, tab-separated, to the lane-2 queue: date, package, version code, and the SDK's id, or the
    ids of every SDK matched, joined by commas (FORMAT.md 3): one line per package."""
    os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
    sdks = sdk if isinstance(sdk, str) else ",".join(sorted(set(sdk)))
    with open(path, "a", encoding="utf-8") as f:
        f.write(f"{date}\t{package}\t{version_code}\t{sdks}\n")


def queued(path):
    """The packages the lane-2 queue lists: never installed, scanned or launched by the lab again (the review's R2)."""
    if not path or not os.path.exists(path):
        return set()
    with open(path, encoding="utf-8") as f:
        return {v[1] for v in (line.rstrip("\n").split("\t") for line in f) if len(v) >= 4}
