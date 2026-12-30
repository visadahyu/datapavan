#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Reads a record of lab/app-state/run.sh: for each step, when the asked app's own code ran, and when an app with usage access could know of it.

    python3 -I lab/app-state/read.py RECORD...

Times are in milliseconds from the first thing the asked app did in that step (its process beginning, else its first call). "importance" is what the
question at any moment is answered with (100 on screen, 125 a foreground service, 200 visible, 230 perceptible, 300 a service, 325 on top with the
screen off, 400 cached, 1000 gone), "told" is Android's own message (the importance now), "event" the kind of usage event (1 resumed, 2 paused, 19 and 20
a foreground service begun and ended, 23 stopped), placed where it could be read, with how many milliseconds after its own moment that was. At the end, over
all the records given: how long after the app's own first line in a step the event of its screen could be read, and the importance said it.
"""
import sys


SHOWN = ("cold", "warm", "unshown", "pip", "screen-off", "screen-on")


def main():
    gaps = {"event": [], "importance": []}
    for path in sys.argv[1:]:
        lines = open(path, encoding="utf-8").read().splitlines()
        print(f"== {lines[0]}")
        step, zero, rows = "before", None, []

        def close():
            if rows and zero is not None and step in SHOWN:
                for kind, says in (("event", "event 1 "), ("importance", "importance 100")):
                    seen = [at for at, what in rows if what.startswith(says)]
                    if seen:
                        gaps[kind].append((min(seen) - zero) // 1000)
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
                rows.append((int(word[2]) + int(word[4]) * 1000, f"event {word[1]} (late {word[4]})"))
            elif word[0] in ("refused", "took"):
                print(line)
        close()
    for kind, all_of in gaps.items():
        if all_of:
            all_of.sort()
            n = len(all_of)
            print(f"{kind}: {n} times on screen, median {all_of[n // 2]} ms, 9 in 10 within {all_of[n * 9 // 10]} ms, the latest {all_of[-5:]}")


if __name__ == "__main__":
    main()
