#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The split of W8 part 2b's negative apps into calibration and held-out (PREREG-2b section 5).

  split.py --list APPROVED.tsv --out SPLIT.tsv [--addition K]

APPROVED.tsv has one app a line, `package<TAB>class`, the class written on the list before the draw: one of section 2's
classes, by these keys in its order, or `own-group` for the apps left out by identity (section 2: measured, reported as
their own group, neither calibrating nor held out):
  calls, games, browsers-news, messengers-media, backup-sync, live-video, casting, navigation-podcasts
One instance random.Random(20261128), or 20261128 + K for the K-th addition, takes the classes in that order; each
class's packages are sorted by code point and shuffled by it. A class of n apps holds out h = 0 if n = 1, else
h = max(1, round(n / 3)): the last h of its shuffled list; the rest calibrate. The output, `package<TAB>class<TAB>side`
with side calibrate, holdout or own-group, is written once (never over an existing file), with its SHA-256 beside it
in OUT.sha256. The draw is never rerun.
"""
import argparse
import hashlib
import os
import random
import sys

SEED = 20261128
CLASSES = ("calls", "games", "browsers-news", "messengers-media", "backup-sync", "live-video", "casting",
           "navigation-podcasts")
OWN = "own-group"


def read_list(path):
    apps = {}
    with open(path, encoding="utf-8") as f:
        for number, line in enumerate(f, 1):
            if not line.strip() or line.startswith("#"):
                continue
            v = line.rstrip("\n").split("\t")
            if len(v) != 2 or v[1] not in CLASSES + (OWN,):
                raise SystemExit(f"{path}:{number}: not 'package<TAB>class' with one of the classes {CLASSES + (OWN,)}")
            if v[0] in apps:
                raise SystemExit(f"{path}:{number}: {v[0]} is listed twice; each app carries exactly one class")
            apps[v[0]] = v[1]
    return apps


def held_out(n):
    return 0 if n == 1 else max(1, round(n / 3))


def draw(apps, addition=0):
    """The sides: package -> (class, side), by section 5's draw."""
    rng = random.Random(SEED + addition)
    sides = {}
    for kind in CLASSES:
        packages = sorted(p for p, c in apps.items() if c == kind)
        if not packages:
            continue
        rng.shuffle(packages)
        h = held_out(len(packages))
        for i, p in enumerate(packages):
            sides[p] = (kind, "holdout" if i >= len(packages) - h else "calibrate")
    for p, c in apps.items():
        if c == OWN:
            sides[p] = (OWN, OWN)
    return sides


def read_split(paths):
    """package -> side, from a split's outputs: the first draw and each addition's (seed 20261128 + k), each checked
    against the SHA-256 written beside it in PATH.sha256 (the review's minor 20); a package in two of them is refused.
    None for no file (every app is then treated as held out)."""
    if not paths:
        return None
    sides = {}
    for path in [paths] if isinstance(paths, str) else paths:
        with open(path, "rb") as f:
            data = f.read()
        try:
            with open(path + ".sha256", encoding="utf-8") as f:
                pinned = f.read().split()[0]
        except (OSError, IndexError):
            raise SystemExit(f"refused: {path} has no {os.path.basename(path)}.sha256 beside it")
        if hashlib.sha256(data).hexdigest() != pinned:
            raise SystemExit(f"refused: {path} is not the split its .sha256 records")
        for line in data.decode("utf-8").splitlines():
            v = line.split("\t")
            if len(v) == 3 and v[2] in ("calibrate", "holdout", OWN):
                if v[0] in sides:
                    raise SystemExit(f"refused: {v[0]} is in two splits")
                sides[v[0]] = v[2]
    return sides


def readable(sides, package):
    """Whether an app's 2b features may go into the private record or a printed summary (section 7a): only calibrating
    apps and those of their own group; held-out apps, apps the split does not list, and every app when there is no
    split, go to the kept folder only."""
    return sides is not None and sides.get(package) in ("calibrate", OWN)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--list", required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--addition", type=int, default=0)
    args = parser.parse_args(argv)
    if os.path.exists(args.out):
        raise SystemExit(f"refused: {args.out} exists; the draw is never rerun")
    sides = draw(read_list(args.list), args.addition)
    text = "".join(f"{p}\t{c}\t{s}\n" for p, (c, s) in sorted(sides.items()))
    with open(args.out, "x", encoding="utf-8") as f:
        f.write(text)
    digest = hashlib.sha256(text.encode()).hexdigest()
    with open(args.out + ".sha256", "w", encoding="utf-8") as f:
        f.write(f"{digest}  {os.path.basename(args.out)}\n")
    print(digest, args.out)
    return 0


if __name__ == "__main__":
    sys.exit(main())
