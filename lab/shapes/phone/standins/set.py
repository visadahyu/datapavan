# SPDX-License-Identifier: Apache-2.0
"""A set for the tests of run.sh: `set.py SET [--study] SESSION...`. The copies are this worktree's, the three APKs a word each, and the sessions study 1's situations with a recording of one
second between two of quiet: 3 s each. --study: a list that is no trial."""
import os
import shutil
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
PHONE = os.path.dirname(HERE)
sys.path.insert(0, PHONE)
import order  # noqa: E402
import situations  # noqa: E402

SECONDS = 3


def main(folder, names):
    trial = "--study" not in names
    names = [name for name in names if name != "--study"]
    new = os.path.join(folder, "frozen.new")
    os.makedirs(new)
    shutil.copytree(os.path.dirname(PHONE), os.path.join(new, "shapes"), ignore=shutil.ignore_patterns("test*", "standins*", "__pycache__", "engine-tie", "speech"))
    os.mkdir(os.path.join(new, "sensor-log"))
    for name in ("check.py", "check_ops.py"):
        shutil.copy(os.path.join(order.LAB, "sensor-log", name), os.path.join(new, "sensor-log"))
    # plans.py reads the kept minute of speech from there, and nothing else is needed of it.
    shutil.copytree(os.path.join(order.SHAPES, "speech"), os.path.join(new, "shapes", "speech"), ignore=shutil.ignore_patterns("__pycache__"))
    for name in order.SHARED:
        shutil.copy(os.path.join(order.ROOT, name), new)
    for name in ("recorder-a", "recorder-b", "advanced"):
        order.put(new, name + ".apk", name + "\n")
    situations.SHORT, situations.QUIET = 1, 1
    for name in names:
        situations.write(os.path.join(new, "sessions"), situations.make(name))
    order.put(new, "made.txt", "sender=s\nengine=e\ntools=t\n")
    order.write_list(os.path.join(new, order.LIST), [(1, name) for name in names], trial, lambda _: SECONDS)
    order.seal(folder)


main(sys.argv[1], sys.argv[2:])
