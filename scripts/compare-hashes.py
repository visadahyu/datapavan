#!/usr/bin/env python3
"""Lists the SHA-256 of each unsigned release file from every builder side by side, and fails on any difference
(ADR 0043, decision 1; ADR 0039, gate 2: the hash built in CI and the hash built from F-Droid's build image match
before anything is signed).

    scripts/compare-hashes.py --release ci=FILE local=FILE image=FILE
    scripts/compare-hashes.py NAME=FILE NAME=FILE ...
    scripts/compare-hashes.py --self-test

Each FILE is in sha256sum's format, one "hash  name" line per file:
  ci     SHA256SUMS of CI's release job on the release tag (scripts/release-build.sh), downloaded from the tag's run;
  local  the development computer's scripts/reproducible.sh (its fifth argument writes this file; scripts/prepare-signing.sh
         keeps it as SHA256SUMS.local);
  image  scripts/fdroid-image-build.sh's SHA256SUMS.
A file is told by its name: "advanced" is Datapavan Advanced's APK, an ".aab" the Play bundle of Basic, any other ".apk"
Basic's. Other lines (the SBOMs' .cdx.json) are read and left out.

--release is the release's gate: the APKs must come from ci, local and image, the Play bundle from ci and local (F-Droid
builds no bundle), and no other builder is named. Without it any two or more builders may be compared, and a bundle
that only one of them has is listed as not compared. Either way it fails when a builder name repeats, when a builder
lacks a file it must have, when two builders' hashes of one file differ, when the builders name one file differently
(the name carries the version, so this holds every builder to one version), and when a file name repeats in one list.
"""

import re
import sys

FILES = [("basic", "Basic APK"), ("advanced", "Advanced APK"), ("play", "Play bundle")]
LINE = re.compile(r"^([0-9a-f]{64}) [ *](.+)$")
# The release's builders, by file: who must have built it (ADR 0043, decision 1).
RELEASE = {"basic": ("ci", "local", "image"), "advanced": ("ci", "local", "image"), "play": ("ci", "local")}


def kind(name):
    base = name.rsplit("/", 1)[-1]
    if base.endswith(".aab"):
        return "play"
    if base.endswith(".apk"):
        return "advanced" if "advanced" in base else "basic"
    return None


def read(text, where):
    """The files of one builder: kind -> (hash, file name). Raises ValueError on a line that is not sha256sum's."""
    found = {}
    for number, line in enumerate(text.splitlines(), 1):
        if not line.strip():
            continue
        match = LINE.match(line)
        if not match:
            raise ValueError(f"{where}:{number}: not a sha256sum line: {line!r}")
        which = kind(match.group(2))
        if which is None:
            continue
        if which in found:
            raise ValueError(f"{where}:{number}: two files of one kind ({which}): {match.group(2)}")
        found[which] = (match.group(1), match.group(2).rsplit("/", 1)[-1])
    return found


def compare(builders, release=False):
    """builders: name -> {kind: (hash, file name)}. Returns (table lines, problems)."""
    names = list(builders)
    lines = []
    problems = []
    if release:
        wanted = sorted({b for required in RELEASE.values() for b in required})
        if sorted(names) != wanted:
            problems.append("--release compares exactly the builders " + ", ".join(wanted) + ", not " + ", ".join(names))
    width = max(len(n) for n in names + ["builder"])
    for which, label in FILES:
        lines.append(f"{label}")
        values = {n: builders[n].get(which) for n in names}
        for n in names:
            value = values[n]
            lines.append(f"  {n:<{width}}  " + (f"{value[0]}  {value[1]}" if value else "(none)"))
        have = [n for n in names if values[n]]
        if release:
            required = RELEASE[which]
        elif which == "play":
            required = have if len(have) > 1 else ()
        else:
            required = names
        missing = [n for n in required if not builders.get(n, {}).get(which)]
        if missing:
            problems.append(f"{label}: no hash from " + ", ".join(missing))
        if len({values[n][1] for n in have}) > 1:
            problems.append(f"{label}: the builders name it differently (" + ", ".join(f"{n} {values[n][1]}" for n in have) + ")")
        if len({values[n][0] for n in have}) > 1:
            problems.append(f"{label}: the builders' hashes differ")
        elif missing:
            pass
        elif which == "play" and len(have) == 1 and not release:
            lines.append("  not compared: one builder only (F-Droid builds no bundle)")
        elif not have:
            lines.append("  built by none of these builders")
        else:
            lines.append("  the same from " + ", ".join(have))
    return lines, problems


def main(args):
    release = bool(args) and args[0] == "--release"
    if release:
        args = args[1:]
    pairs = [a.split("=", 1) for a in args]
    if len(pairs) < 2 or any(len(p) != 2 or not p[0] or not p[1] for p in pairs):
        sys.exit(__doc__)
    named = [name for name, _ in pairs]
    for name in named:
        if named.count(name) > 1:
            sys.exit(f"HASHES NOT COMPARED: the builder {name} is named twice")
    builders = {}
    for name, path in pairs:
        try:
            with open(path, encoding="utf-8") as f:
                builders[name] = read(f.read(), path)
        except (OSError, ValueError) as error:
            sys.exit(f"HASHES NOT COMPARED: {error}")
    lines, problems = compare(builders, release)
    print("\n".join(lines))
    if problems:
        print("\nHASHES DIFFER, the release stops:\n  " + "\n  ".join(problems), file=sys.stderr)
        return 1
    if release:
        print("\nHASHES MATCH: each APK is the same from CI, this computer and F-Droid's image, the bundle from CI and this computer")
    else:
        print("\nHASHES MATCH: every APK is the same from every builder")
    return 0


def self_test():
    a, b, c, d = ("a" * 64, "b" * 64, "c" * 64, "d" * 64)

    def sums(basic, advanced, play=None, version="0.2.0"):
        text = f"{basic}  datapavan-basic-{version}-unsigned.apk\n{advanced}  datapavan-advanced-{version}-unsigned.apk\n"
        if play:
            text += f"{play} *datapavan-basic-play-{version}-unsigned.aab\n"
        text += f"{d}  datapavan-basic-{version}.cdx.json\n"
        return read(text, "test")

    same = {"ci": sums(a, b, c), "local": sums(a, b, c), "image": sums(a, b)}
    for release in (False, True):
        _, problems = compare(same, release)
        assert not problems, problems
    # A planted difference in one APK of one builder fails, naming the file.
    for planted in ({"ci": sums(a, b, c), "local": sums(a, b, c), "image": sums(d, b)},
                    {"ci": sums(a, b, c), "local": sums(a, d, c), "image": sums(a, b)}):
        for release in (False, True):
            _, problems = compare(planted, release)
            assert len(problems) == 1 and "differ" in problems[0], problems
    # A builder with no hash of an APK fails.
    _, problems = compare({"ci": sums(a, b), "local": read(f"{a}  datapavan-basic-0.2.0-unsigned.apk\n", "t"), "image": sums(a, b)})
    assert problems and "Advanced APK" in problems[0], problems
    # The bundle, without --release: one builder alone is not a failure; two that differ are.
    _, problems = compare({"ci": sums(a, b, c), "local": sums(a, b), "image": sums(a, b)})
    assert not problems
    _, problems = compare({"ci": sums(a, b, c), "local": sums(a, b, d), "image": sums(a, b)})
    assert problems and "Play bundle" in problems[0], problems
    # --release: the bundle must come from ci and local both, and every APK from all three.
    _, problems = compare({"ci": sums(a, b, c), "local": sums(a, b), "image": sums(a, b)}, True)
    assert problems == ["Play bundle: no hash from local"], problems
    _, problems = compare({"ci": sums(a, b), "local": sums(a, b), "image": sums(a, b)}, True)
    assert problems == ["Play bundle: no hash from ci, local"], problems
    # --release: two builders only, or another builder's name, fail.
    _, problems = compare({"ci": sums(a, b, c), "local": sums(a, b, c)}, True)
    assert any("exactly the builders" in p for p in problems) and any("no hash from image" in p for p in problems), problems
    _, problems = compare({"ci": sums(a, b, c), "local": sums(a, b, c), "other": sums(a, b)}, True)
    assert any("exactly the builders" in p for p in problems), problems
    # The same hashes under another version's names fail: every builder built one version.
    for release in (False, True):
        _, problems = compare({"ci": sums(a, b, c), "local": sums(a, b, c), "image": sums(a, b, version="0.1.9")}, release)
        assert len(problems) == 2 and all("name it differently" in p for p in problems), problems
    # A builder named twice is refused before anything is read.
    try:
        main(["--release", "ci=/nonexistent", "ci=/nonexistent", "image=/nonexistent"])
    except SystemExit as stop:
        assert "named twice" in str(stop.code), stop.code
    else:
        raise AssertionError("accepted a builder named twice")
    for bad in ("nothing", f"{a} datapavan.apk", f"{a[:-1]}  x.apk"):
        try:
            read(bad, "t")
        except ValueError:
            continue
        raise AssertionError(f"accepted {bad!r}")
    try:
        read(f"{a}  one-basic.apk\n{b}  two-basic.apk\n", "t")
    except ValueError:
        pass
    else:
        raise AssertionError("accepted two Basic APKs in one list")
    print("compare-hashes.py: self-test passed")


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    else:
        sys.exit(main(sys.argv[1:]))
