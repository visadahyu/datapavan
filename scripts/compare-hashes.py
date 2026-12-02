#!/usr/bin/env python3
"""Lists the SHA-256 of each unsigned release file from every builder side by side, and fails on any difference
(ADR 0043, decision 1; ADR 0039, gate 2: the hash built in CI and the hash built from F-Droid's build image match
before anything is signed).

    scripts/compare-hashes.py ci=FILE local=FILE image=FILE
    scripts/compare-hashes.py --self-test

Each FILE is in sha256sum's format, one "hash  name" line per file:
  ci     SHA256SUMS of CI's release job (scripts/release-build.sh), read on the phone from the job's summary;
  local  the development computer's scripts/reproducible.sh (its fifth argument writes this file);
  image  scripts/fdroid-image-build.sh's SHA256SUMS.
Any builders may be named (name=FILE, two or more); these three are the release's. A file is told by its name:
"advanced" is Datapavan Advanced's APK, an ".aab" the Play bundle of Basic, any other ".apk" Basic's.

Fails when a builder lacks an APK, when two builders' hashes of one file differ, and when a file name repeats in
one list. The Play bundle is built by CI and by reproducible.sh when asked, never by F-Droid: where only one builder
has it, it is listed as not compared, which is not a failure; where two have it, they must agree.
"""

import re
import sys

FILES = [("basic", "Basic APK"), ("advanced", "Advanced APK"), ("play", "Play bundle")]
LINE = re.compile(r"^([0-9a-f]{64}) [ *](.+)$")


def kind(name):
    base = name.rsplit("/", 1)[-1]
    if base.endswith(".aab"):
        return "play"
    if base.endswith(".apk"):
        return "advanced" if "advanced" in base else "basic"
    return None


def read(text, where):
    """The hashes of one builder: kind -> hash. Raises ValueError on a line that is not sha256sum's."""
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
        found[which] = match.group(1)
    return found


def compare(builders):
    """builders: name -> {kind: hash}. Returns (table lines, problems)."""
    names = list(builders)
    lines = []
    problems = []
    width = max(len(n) for n in names + ["builder"])
    for which, label in FILES:
        lines.append(f"{label}")
        values = {n: builders[n].get(which) for n in names}
        for n in names:
            lines.append(f"  {n:<{width}}  {values[n] or '(none)'}")
        present = {v for v in values.values() if v}
        if which == "play":
            if len(present) > 1:
                problems.append(f"{label}: the builders' hashes differ")
            elif sum(1 for v in values.values() if v) == 1:
                lines.append("  not compared: one builder only (F-Droid builds no bundle)")
            elif not present:
                lines.append("  built by none of these builders")
        else:
            missing = [n for n in names if not values[n]]
            if missing:
                problems.append(f"{label}: no hash from " + ", ".join(missing))
            elif len(present) > 1:
                problems.append(f"{label}: the builders' hashes differ")
            else:
                lines.append("  the same from every builder")
    return lines, problems


def main(args):
    pairs = [a.split("=", 1) for a in args]
    if len(pairs) < 2 or any(len(p) != 2 or not p[0] or not p[1] for p in pairs):
        sys.exit(__doc__)
    builders = {}
    for name, path in pairs:
        try:
            with open(path, encoding="utf-8") as f:
                builders[name] = read(f.read(), path)
        except (OSError, ValueError) as error:
            sys.exit(f"HASHES NOT COMPARED: {error}")
    lines, problems = compare(builders)
    print("\n".join(lines))
    if problems:
        print("\nHASHES DIFFER, the release stops:\n  " + "\n  ".join(problems), file=sys.stderr)
        return 1
    print("\nHASHES MATCH: every APK is the same from every builder")
    return 0


def self_test():
    a, b, c, d = ("a" * 64, "b" * 64, "c" * 64, "d" * 64)

    def sums(basic, advanced, play=None):
        text = f"{basic}  datapavan-basic-0.2.0-unsigned.apk\n{advanced}  datapavan-advanced-0.2.0-unsigned.apk\n"
        if play:
            text += f"{play} *datapavan-basic-play-0.2.0-unsigned.aab\n"
        return read(text, "test")

    same = {"ci": sums(a, b, c), "local": sums(a, b), "image": sums(a, b)}
    _, problems = compare(same)
    assert not problems, problems
    # A planted difference in one APK of one builder fails, naming the file.
    for planted in ({"ci": sums(a, b, c), "local": sums(a, b), "image": sums(d, b)},
                    {"ci": sums(a, b, c), "local": sums(a, d), "image": sums(a, b)}):
        _, problems = compare(planted)
        assert len(problems) == 1 and "differ" in problems[0], problems
    # A builder with no hash of an APK fails.
    _, problems = compare({"ci": sums(a, b), "local": read(f"{a}  datapavan-basic-0.2.0-unsigned.apk\n", "t"), "image": sums(a, b)})
    assert problems and "Advanced APK" in problems[0], problems
    # The bundle: one builder alone is not a failure; two that differ are.
    _, problems = compare({"ci": sums(a, b, c), "local": sums(a, b), "image": sums(a, b)})
    assert not problems
    _, problems = compare({"ci": sums(a, b, c), "local": sums(a, b, d), "image": sums(a, b)})
    assert problems and "Play bundle" in problems[0], problems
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
