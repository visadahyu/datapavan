#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Reads a record of lab/app-state/run.sh: for each step, when the asked app's own code ran, and when an app with usage access could know of it.

    python3 -I lab/app-state/read.py RECORD...

Times are in milliseconds from the first thing the asked app did in that step (its process beginning, else its first call). "importance" is what the
question at any moment is answered with (100 on screen, 125 a foreground service, 200 visible, 230 perceptible, 300 a service, 325 on top with the
screen off, 400 cached, 1000 gone), "told" is Android's own message (True: on screen), "event" the kind of usage event (1 resumed, 2 paused, 19 and 20
a foreground service begun and ended, 23 stopped) and how many milliseconds after its moment it could be read.
"""
import sys


def main():
    for path in sys.argv[1:]:
        lines = open(path, encoding="utf-8").read().splitlines()
        print(f"== {lines[0]}")
        step, zero, rows = "before", None, []

        def close():
            if rows:
                base = zero if zero is not None else min(at for at, _ in rows)
                print(f"{step}: " + "; ".join(f"{(at - base) / 1000:.0f} {what}" for at, what in sorted(rows)))

        for line in lines[1:]:
            word = line.split()
            if not word:
                continue
            if word[0] == "step":
                close()
                step, zero, rows = word[1], None, []
            elif word[0] == "own":
                at = int(word[2])
                zero = at if zero is None else zero
                rows.append((at, f"[{word[1]}]"))
            elif word[0] == "importance":
                # Between the question before, 3 ms earlier or so, and this answer.
                rows.append((int(word[4]), f"importance {word[2]}"))
            elif word[0] == "told":
                rows.append((int(word[2]), f"told {word[1]}"))
            elif word[0] == "event":
                rows.append((int(word[2]), f"event {word[1]} (late {word[4]})"))
            elif word[0] in ("refused", "took"):
                print(line)
        close()


if __name__ == "__main__":
    main()
