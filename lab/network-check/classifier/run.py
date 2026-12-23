#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Runs the plan in the lab, against one network, and keeps what the client said apart from what the network was.

    python3 -I run.py LIST OUT [--at-once N] [--for MINUTES] [--route ROUTE [--avd NAME]]

LIST is a file of JSON lines, a network each:  {"name", "policy", "seed", "lab": [...]}  the policy's file (from the list's
own folder) and the words for lab.sh that make the confounders ("--down", "loss 2%", "--split" ...). For each one:

  OUT/NAME/client.jsonl    the client's lines, part after part: all that rule.py is given
  OUT/NAME/TURN/           a folder for each time it was run: the policy, the words and the seed, the box's log and the
                           witnesses' lines, what the client said, and how it ended (end.json)

A run is void when the lab lost packets or died (lab.sh: 97, 98), when the client did not come to its end, when its lines are
not a run of the plan (lines.py), and over an emulator when one IP family did not come. Then it is run again with the same
seed, three times in all, however often this command is started; each time is kept. One that was cut off by the end of this
command has no end.json: it is kept as well, and is not one of the three. What is there already is not run again; with
--for no run is begun after so many minutes, and the same words go on with it.

--route tap or nat puts an Android emulator in the client's place, as ../routes.py does and with its checks of the way
(--avd: which one; "tap-wifi" as its Wi-Fi), stand-in its stand-in. One emulator is started for each network, one at a
time. Without it the client runs in the client's place itself."""

import concurrent.futures
import json
import os
import re
import shutil
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
LAB = os.path.dirname(HERE)
sys.dont_write_bytecode = True
sys.path[:0] = [HERE, LAB]
import lines  # noqa: E402
import plan  # noqa: E402

TARGET = os.environ.get("CARGO_TARGET_DIR") or os.path.join(LAB, "client", "target")
CLIENT = os.environ.get("LAB_CLIENT") or os.path.join(TARGET, "release", "network-check")
AGAIN = 3
# How the lab's command ends when an emulator has not both IP families: not half a run, but none.
ONE_FAMILY = 96
# N4's 900 s, and what raising and ending the lab takes; an emulator's boot besides.
LONGEST, BOOT = 1200, 900


def inside(seed, route, avd):
    """In the client's place in the lab: every part, in turn."""
    if route == "-":
        for part in plan.PARTS:
            subprocess.run([CLIENT], input=plan.written(part, seed), text=True, check=True)
        return
    import routes
    guest = routes.Guest(route.removesuffix("-wifi"))
    try:
        guest.begin(avd, route.endswith("-wifi"))
        if set(guest.families) != set(plan.FAMILIES):
            print(f"no run: only IPv{guest.families} came", file=sys.stderr)
            sys.exit(ONE_FAMILY)
        for part in plan.PARTS:
            for line in guest.check(plan.written(part, seed, guest.families)):
                print(json.dumps(line), flush=True)
    finally:
        guest.end()


def ended(place):
    """How each finished time ended, by its number; and the number of the next."""
    turns = sorted(int(name) for name in os.listdir(place) if name.isdigit()) if os.path.isdir(place) else []
    found = {}
    for turn in turns:
        try:
            with open(os.path.join(place, str(turn), "end.json"), encoding="utf-8") as file:
                found[turn] = json.load(file)["how"]
        except (OSError, ValueError):
            pass
    return found, max(turns, default=0) + 1


def once(network, policy, lab, route, avd):
    """One time in the lab: how it ended, "done" or why it is void."""
    os.makedirs(lab)
    shutil.copy(policy, os.path.join(lab, "policy.json"))
    with open(os.path.join(lab, "network.json"), "w") as file:
        json.dump(network, file)
    environment = {**os.environ, "PATH": os.environ["PATH"] + ":/usr/sbin:/sbin", "ROUTE_OUT": lab,
                   "ANDROID_CLIENT": os.path.join(TARGET, "x86_64-linux-android/release/network-check")}
    said = os.path.join(lab, "client.jsonl")
    with open(said, "w") as out, open(os.path.join(lab, "errors.txt"), "w") as errors:
        try:
            # The lab ends with this command, however that ends.
            code = subprocess.run(["setpriv", "--pdeathsig", "TERM", os.path.join(LAB, "lab.sh"), "--policy", policy, "--out",
                                   lab, *network["lab"], "--", "python3", "-I", os.path.abspath(__file__), "--inside",
                                   str(network["seed"]), route, avd], stdout=out, stderr=errors, stdin=subprocess.DEVNULL,
                                  env=environment, timeout=LONGEST + (BOOT if route != "-" else 0)).returncode
        except subprocess.TimeoutExpired:
            code = "too long"
    shutil.rmtree(os.path.join(lab, "tmp"), ignore_errors=True)
    if code != 0:
        return f"exit {code}"
    try:
        with open(said, encoding="utf-8") as file:
            run = lines.read(file.read())
    except (UnicodeError, lines.Refused) as error:
        return f"no run of the plan: {error}"
    if run.seed != network["seed"] or run.parts != plan.PARTS:
        return "not the whole run, or another's"
    return "done"


def one(network, folder, out, until, route, avd):
    name = network["name"]
    place = os.path.join(out, name)
    kept = os.path.join(place, "client.jsonl")
    if os.path.exists(kept):
        return name, "there already"
    while True:
        before, turn = ended(place)
        done = [number for number, how in before.items() if how == "done"]
        if not done and len(before) >= AGAIN:
            return name, "VOID: " + "; ".join(before.values())
        if not done:
            if time.monotonic() > until:
                return name, "LEFT"
            lab = os.path.join(place, str(turn))
            how = once(network, os.path.join(folder, network["policy"]), lab, route, avd)
            with open(os.path.join(lab, "end.json"), "w") as file:
                json.dump({"how": how}, file)
            if how != "done":
                continue
            done = [turn]
        shutil.copy(os.path.join(place, str(done[0]), "client.jsonl"), kept + ".part")
        os.rename(kept + ".part", kept)
        return name, "done"


def main():
    words = sys.argv[1:]
    if words[:1] == ["--inside"] and len(words) == 4:
        return inside(int(words[1]), words[2], words[3])
    options = {"--at-once": 4, "--for": 10 ** 6, "--route": "-", "--avd": "-"}
    for option in options:
        if option in words:
            place = words.index(option)
            options[option] = type(options[option])(words[place + 1])
            del words[place:place + 2]
    route, avd = options["--route"], options["--avd"]
    if len(words) != 2 or route not in ("-", "stand-in", "tap", "tap-wifi", "nat") or \
            route[:3] in ("tap", "nat") and not re.fullmatch(r"[\w.]+[\w.-]*", avd):
        sys.exit(__doc__)
    if route[:3] in ("tap", "nat"):
        options["--at-once"] = 1
    listed, out = words
    with open(listed) as file:
        networks = [json.loads(line) for line in file]
    void, until = 0, time.monotonic() + 60 * options["--for"]
    with concurrent.futures.ThreadPoolExecutor(options["--at-once"]) as pool:
        waiting = [pool.submit(one, network, os.path.dirname(os.path.abspath(listed)), os.path.abspath(out), until, route, avd)
                   for network in networks]
        for finished in concurrent.futures.as_completed(waiting):
            name, how = finished.result()
            void += how.startswith("VOID")
            print(name, how, flush=True)
    return min(void, 100)


if __name__ == "__main__":
    sys.exit(main())
