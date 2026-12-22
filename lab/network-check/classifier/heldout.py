#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Writes what run.py is to run of a sealed set of networks: which, how often, with which seeds and in which order. Nobody
chooses any of it: all follows from one text, the hash of the registration's commit.

    python3 -I heldout.py FOLDER SEALED SEED-TEXT OUT [--counts FAMILY=N ...]

FOLDER is the sealed folder, SEALED the SHA-256 of its SHA256SUMS as it was registered. The sums must hold for every file, and
networks.jsonl in it has a line a network:

  name, family, file       the network, the author's name for its family, its policy's file
  lab                      lab.sh's words for its confounders, one by one, or none

OUT gets linux.jsonl (every network twice) and emulator.jsonl (PER_FAMILY networks of each family once), as run.py reads them,
and the policies. A run's seed is the first 7 hexadecimal digits of SHA-256 of "SEED-TEXT:NAME:ROUTE:RUN"; the runs of a route
stand in the order of those hashes, so that a stop leaves a fair part of each family; the emulator's networks are the first
of each family by SHA-256 of "SEED-TEXT:NAME"."""

import collections
import hashlib
import json
import os
import re
import shutil
import sys

sys.dont_write_bytecode = True
sys.path[:0] = [os.path.dirname(os.path.dirname(os.path.abspath(__file__)))]
import policy as policies  # noqa: E402

RUNS = {"linux": 2, "emulator": 1}
PER_FAMILY = 12
# lab.sh's words for a confounder, and how many each takes. Any other would be the lab's own: a policy, a folder.
CONFOUNDERS = {"--down": 1, "--up": 1, "--mtu": 1, "--mute": 0, "--nat": 2, "--split": 0}


class Stop(ValueError):
    """The set is not what was sealed, or cannot be run."""


def digest(*words):
    return hashlib.sha256(":".join(map(str, words)).encode()).hexdigest()


def opened(folder, sealed):
    """The sealed set's networks, once every sum holds."""
    def sum_of(name):
        with open(os.path.join(folder, name), "rb") as file:
            return hashlib.sha256(file.read()).hexdigest()
    if sum_of("SHA256SUMS") != sealed:
        raise Stop("SHA256SUMS is not the one that was registered")
    with open(os.path.join(folder, "SHA256SUMS"), encoding="utf-8") as file:
        sums = {name.lstrip("*").removeprefix("./"): own for own, name in (line.rstrip("\n").split(maxsplit=1) for line in file)}
    for name, own in sums.items():
        if sum_of(name) != own:
            raise Stop(f"{name}: not as it was sealed")
    if "networks.jsonl" not in sums:
        raise Stop("networks.jsonl was not sealed")
    with open(os.path.join(folder, "networks.jsonl"), encoding="utf-8") as file:
        networks = [json.loads(line) for line in file]
    for network in networks:
        name = network.get("name")
        if set(network) - {"lab"} != {"name", "family", "file"} or not re.fullmatch(r"\w[\w+-]*", str(name)):
            raise Stop(f"{name}: no name, family and file, or more than those and lab")
        if network["file"] not in sums:
            raise Stop(f"{name}: {network['file']} was not sealed")
        _confounders(name, network.get("lab", []))
        with open(os.path.join(folder, network["file"]), encoding="utf-8") as file:
            try:
                policies.check(json.load(file))
            except ValueError as error:
                raise Stop(f"{name}: the box refuses it: {error}") from None
    if len({network["name"] for network in networks}) < len(networks):
        raise Stop("two networks of one name")
    return networks


def _confounders(name, words):
    if not isinstance(words, list) or any(not isinstance(word, str) for word in words):
        raise Stop(f"{name}: lab is no list of words")
    left = list(words)
    while left:
        word = left.pop(0)
        if word not in CONFOUNDERS or len(left) < CONFOUNDERS[word]:
            raise Stop(f"{name}: {word} is no confounder of lab.sh's")
        del left[:CONFOUNDERS[word]]


def drawn(networks, text):
    """The emulator's networks: the first of each family by their own hash."""
    families = collections.defaultdict(list)
    for network in networks:
        families[network["family"]].append(network)
    return [network for own in families.values()
            for network in sorted(own, key=lambda one: digest(text, one["name"]))[:PER_FAMILY]]


def runs(networks, text, route):
    """A route's runs, in their order."""
    found = []
    for network in networks:
        for run in range(1, RUNS[route] + 1):
            own = digest(text, network["name"], route, run)
            found.append((own, {"name": f"{network['name']}.{run}", "network": network["name"], "family": network["family"],
                                "policy": f"policies/{network['name']}.json", "seed": int(own[:7], 16),
                                "lab": network.get("lab", [])}))
    return [line for _, line in sorted(found, key=lambda one: one[0])]


def main():
    words, counts = sys.argv[1:], None
    if "--counts" in words:
        place = words.index("--counts")
        counts = {family: int(count) for family, _, count in (word.rpartition("=") for word in words[place + 1:])}
        del words[place:]
    if len(words) != 4:
        sys.exit(__doc__)
    folder, sealed, text, out = words
    try:
        networks = opened(folder, sealed)
        found = collections.Counter(network["family"] for network in networks)
        if counts is not None and found != counts:
            raise Stop(f"the families have {dict(found)}")
        os.makedirs(os.path.join(out, "policies"))
        for network in networks:
            shutil.copyfile(os.path.join(folder, network["file"]), os.path.join(out, "policies", network["name"] + ".json"))
        for route, own in (("linux", networks), ("emulator", drawn(networks, text))):
            with open(os.path.join(out, route + ".jsonl"), "w", encoding="utf-8") as file:
                file.writelines(json.dumps(line) + "\n" for line in runs(own, text, route))
            print(f"{route}: {len(own)} networks, {len(own) * RUNS[route]} runs")
    except (Stop, OSError, KeyError, ValueError) as error:
        sys.exit(f"stopped: {error}")


if __name__ == "__main__":
    main()
