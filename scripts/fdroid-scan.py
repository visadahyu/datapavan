#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Holds the source and the two F-Droid recipes (docs/fdroid) to F-Droid's scanner, which stops a build at a binary file that the recipe
neither deletes (scandelete) nor passes (scanignore): no container, seconds, on every push.

    scripts/fdroid-scan.py              the tracked files against the newest build item of each recipe
    scripts/fdroid-scan.py --self-test  the rules on made-up files

v0.2.2 was tagged with two files of the tests' data that no recipe named, and the build in F-Droid's image found it on the release's day.
The rules are scanner.py's, read at the fdroidserver commit that scripts/fdroid-image-build.sh pins: by the name's end, and for a name
that ends in nothing, .bin, .out or .exe by its first 1,024 bytes. What the scanner finds in a text (a library's name in a Gradle file, a
Maven repository, a package file without its lock) is left to the image. What it deletes by itself or only warns of is no fault.
"""
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RECIPES = ("org.visadahyu.datapavan", "org.visadahyu.datapavan.advanced")
ALONE = ("gradle-wrapper.jar", "gradlew", "gradlew.bat", "gradle-daemon-jvm.properties")  # The scanner deletes these by itself.
ENDS = (".a", ".aar", ".class", ".dex", ".gz", ".tgz", ".zip", ".jar", ".wasm")
TEXT = bytearray({7, 8, 9, 10, 12, 13, 27} | set(range(0x20, 0x100)) - {0x7F})


def binary(start):
    """scanner.py's is_binary, of a file's first 1,024 bytes."""
    return bool(start[:1024].translate(None, TEXT))


def suspect(path, start):
    """What the scanner would call the file, or None. `start` gives its first bytes, asked for only where the name does not decide."""
    name = os.path.basename(path)
    if name in ALONE or name.endswith(".apk") or "src/test" in path or "/test/" in path:
        return None
    if name.endswith(ENDS) or re.match(r".*\.so(\..+)*$", name):
        return "a file of its kind"
    if os.path.splitext(path)[1] in ("", ".bin", ".out", ".exe") and binary(start()):
        return "binary"
    return None


def newest(recipe):
    """The newest build item of a recipe: the paths it deletes, those it passes, and whether it takes the submodules."""
    item, key, lists, submodules = recipe[recipe.rindex("  - versionName:"):], None, {"scandelete": [], "scanignore": []}, False
    for line in item.splitlines():
        if line and not line.startswith(" "):
            break
        if field := re.fullmatch(r"    (\w+):(.*)", line):
            key = field[1]
            submodules |= key == "submodules" and field[2].strip() in ("true", "yes")
        elif (entry := re.fullmatch(r"      - (.+)", line)) and key in lists:
            lists[key].append(entry[1].strip())
    return lists["scandelete"], lists["scanignore"], submodules


def faults(recipe, files):
    """What stops the scanner, and what the recipe names in vain: `files` is {path: a function that gives its first bytes}."""
    deletes, passes, submodules = newest(recipe)
    found, used = [], set()
    for path, start in files.items():
        if path.startswith("data/asn-table/") and not submodules:
            continue
        kind = suspect(path, start)
        if kind is None:
            continue
        named = [p for p in deletes + passes if path.startswith(p)]
        used.update(named)
        if not named:
            found.append(f"{path} ({kind}) is neither deleted nor passed")
    return found + [f"{p} is named, and the scanner finds nothing there" for p in passes if p not in used]


def tracked():
    def names(folder):
        out = subprocess.run(["git", "-C", os.path.join(ROOT, folder), "ls-files", "-z"], capture_output=True, check=True).stdout
        return [os.path.join(folder, name) for name in out.decode().split("\0") if name]

    def start(path):
        with open(os.path.join(ROOT, path), "rb") as file:
            return file.read(1024)

    every = names("") + (names("data/asn-table") if os.path.exists(os.path.join(ROOT, "data/asn-table/.git")) else [])
    return {path: (lambda p=path: start(p)) for path in every
            if os.path.isfile(os.path.join(ROOT, path)) and not os.path.islink(os.path.join(ROOT, path))}


def self_test():
    recipe = """Builds:
  - versionName: 1
    scandelete:
      - old
  - versionName: 2
    submodules: true
    scandelete:
      - seeds
      - data/one.bin
    scanignore:
      - data/asn-table/asn.bin
    ndk: 1
Other:
      - not/this
"""
    assert newest(recipe) == (["seeds", "data/one.bin"], ["data/asn-table/asn.bin"], True)
    zero, text = (lambda: b"a\0b"), (lambda: "text, é\n".encode())
    whole = {"seeds/x": zero, "data/one.bin": zero, "data/asn-table/asn.bin": zero, "README": text, "a.png": zero, "gradlew": zero,
             "gradle/wrapper/gradle-wrapper.jar": zero, "app/src/test/x.bin": zero, "words.bin": text}
    assert faults(recipe, whole) == []
    for path in ("data/two.bin", "tool", "x.out", "lib/x.jar", "x.so", "x.so.1.2", "x.dex", "x.tar.gz", "old/x"):
        assert len(faults(recipe, {**whole, path: zero})) == 1, path
    assert faults(recipe, {k: v for k, v in whole.items() if "asn" not in k}) == ["data/asn-table/asn.bin is named, and the scanner finds nothing there"]
    basic = recipe.replace("    submodules: true\n", "").replace("    scanignore:\n      - data/asn-table/asn.bin\n", "")
    assert faults(basic, whole) == [], "a table that Basic does not take"
    assert not binary(b"") and not binary(bytes([7, 27, 0x80, 0xFF])) and binary(b"\x7f") and not binary(b"a" * 1024 + b"\0")
    print("fdroid-scan.py: the rules hold on made-up files")


def main():
    if sys.argv[1:] == ["--self-test"]:
        return self_test()
    if sys.argv[1:]:
        sys.exit(__doc__)
    files, bad = tracked(), 0
    for app in RECIPES:
        with open(os.path.join(ROOT, "docs/fdroid", app + ".yml"), encoding="utf-8") as file:
            for fault in faults(file.read(), files):
                print(f"docs/fdroid/{app}.yml: {fault}: F-Droid's scanner stops there", file=sys.stderr)
                bad = 1
    if bad:
        sys.exit(1)
    print(f"ok: F-Droid's scanner finds nothing in {len(files)} tracked files that the recipes do not name")


if __name__ == "__main__":
    main()
