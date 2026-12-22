#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Runs the plan in the lab, against one network, and keeps what the client said apart from what the network was.

    python3 -I run.py LIST OUT [--at-once N] [--for MINUTES] [--route ROUTE [--avd NAME]]

LIST is a file of JSON lines, a network each:  {"name", "policy", "seed", "lab": [...]}  the policy's file (from the list's
own folder) and the words for lab.sh that make the confounders ("--down", "loss 2%", "--split" ...). For each one:

  OUT/NAME/client.jsonl    the client's lines, part after part: all that rule.py is given
  OUT/NAME/lab/            the policy, the words and the seed, the box's log and the witnesses' lines, and how it ended

A run whose lab lost packets or died (lab.sh: 97, 98) leaves no client.jsonl; it is tried again, three times in all. What
is there already is not run again; with --for no run is begun after so many minutes, and the same words go on with it.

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
import plan  # noqa: E402

TARGET = os.environ.get("CARGO_TARGET_DIR") or os.path.join(LAB, "client", "target")
CLIENT = os.environ.get("LAB_CLIENT") or os.path.join(TARGET, "release", "network-check")
AGAIN = 3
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
        for part in plan.PARTS:
            for line in guest.check(plan.written(part, seed, guest.families)):
                print(json.dumps(line), flush=True)
    finally:
        guest.end()


def one(network, folder, out, until, route, avd):
    name = network["name"]
    place = os.path.join(out, name)
    done = os.path.join(place, "client.jsonl")
    if os.path.exists(done):
        return name, "there already"
    if time.monotonic() > until:
        return name, "LEFT"
    policy = os.path.join(folder, network["policy"])
    environment = {**os.environ, "PATH": os.environ["PATH"] + ":/usr/sbin:/sbin",
                   "ROUTE_OUT": os.path.join(os.path.abspath(place), "lab"),
                   "ANDROID_CLIENT": os.path.join(TARGET, "x86_64-linux-android/release/network-check")}
    for turn in range(AGAIN):
        shutil.rmtree(place, ignore_errors=True)
        lab = os.path.join(place, "lab")
        os.makedirs(lab)
        shutil.copy(policy, os.path.join(lab, "policy.json"))
        with open(os.path.join(lab, "network.json"), "w") as file:
            json.dump(network, file)
        with open(done + ".part", "w") as said, open(os.path.join(lab, "errors.txt"), "w") as errors:
            try:
                code = subprocess.run([os.path.join(LAB, "lab.sh"), "--policy", policy, "--out", lab, *network["lab"], "--",
                                       "python3", "-I", os.path.abspath(__file__), "--inside", str(network["seed"]), route,
                                       avd], stdout=said, stderr=errors, stdin=subprocess.DEVNULL, env=environment,
                                      timeout=LONGEST + (BOOT if route != "-" else 0)).returncode
            except subprocess.TimeoutExpired:
                code = "too long"
        shutil.rmtree(os.path.join(lab, "tmp"), ignore_errors=True)
        with open(os.path.join(lab, "end.json"), "w") as file:
            json.dump({"exit": code, "turn": turn}, file)
        if code == 0:
            os.rename(done + ".part", done)
            return name, "done"
    return name, f"VOID: {code}, {AGAIN} times"


def main():
    words = sys.argv[1:]
    if words[:1] == ["--inside"]:
        words += ["-", "-"][:4 - len(words)]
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
        for ended in concurrent.futures.as_completed(waiting):
            name, how = ended.result()
            void += how.startswith("VOID")
            print(name, how, flush=True)
    return min(void, 100)


if __name__ == "__main__":
    sys.exit(main())
