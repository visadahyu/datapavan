#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Reads what the client wrote of a run of the plan, and nothing else.

A run's file holds the lines of the client (client/src/bin/network-check.rs), part after part, as they are. Whatever is
not such a line, or not of this plan, is refused with its place: a key the client does not write (so nothing of the
lab's own truth can come in beside it: no mode, no policy, no box's or witness's line), numbers other than the plan's, an
arm the plan does not have, a try that is missing or there twice, an arm's rounds in another order of time. A run that the
caps or the user ended early is whole: what was not run is said so by the client, and the parts after it may be missing."""

import json
import os
import re
import sys

sys.dont_write_bytecode = True
sys.path[:0] = [os.path.dirname(os.path.abspath(__file__))]
import plan  # noqa: E402

LONGEST_LINE = 1 << 20
MOST_LINES = 5000
# No time, count or size of a run comes near it.
LARGEST = 1e15
WORDS = {"stage": ("connect", "handshake", "answer"), "why": ("bytes", "time", "stopped", "socket", "no way")}
TEXT, WHOLE, NUMBER = str, int, (int, float)
TRY = {"try": TEXT, "round": WHOLE, "at_ms": NUMBER, "how": TEXT, "family": WHOLE}
RAN = {"ms": NUMBER, "stage": TEXT, "cport": WHOLE, "sent": WHOLE, "wire": WHOLE}
MAYBE = {"after": TEXT, "bytes": WHOLE, "hello": WHOLE, "name_ends": (int, type(None)), "status": WHOLE, "said": TEXT,
         "rcode": WHOLE, "addresses": list, "late": dict, "garbled": WHOLE, "curve": list}
RUN = {"unix_ms": NUMBER, "seed": WHOLE, "tries": WHOLE, "spacing_ms": NUMBER, "at_once": WHOLE, "silence_ms": NUMBER,
       "longest_try_ms": NUMBER, "forbidden": (str, type(None)), "around": dict}
AROUND = ("captive_portal", "validated", "another_vpn", "metered", "roaming", "private_dns", "ipv4", "ipv6")
SUMMARY = {"label": TEXT, "tries": WHOLE, "done": WHOLE, "not_run": WHOLE, "ended": dict,
           "first_ms": (int, float, type(None)), "last_ms": (int, float, type(None))}


class Refused(ValueError):
    """The input is not a run of this plan as the client writes it."""


def _once(pairs):
    found = dict(pairs)
    if len(found) != len(pairs):
        raise Refused("a key twice in one object")
    return found


def _no_constant(word):
    raise Refused(f"{word} is no number")


def _fields(found, needs, maybe=None, what="line"):
    """Refuses an object with other keys than these, or values of another kind."""
    if type(found) is not dict:
        raise Refused(f"{what}: no object")
    maybe = maybe or {}
    for key in found:
        if key not in needs and key not in maybe:
            raise Refused(f"{what}: {key!r} is nothing the client writes there")
    for key in needs:
        if key not in found:
            raise Refused(f"{what}: no {key!r}")
    for key, value in found.items():
        kind = needs.get(key) or maybe[key]
        kinds = kind if isinstance(kind, tuple) else (kind,)
        if type(value) not in kinds or type(value) in (int, float) and not 0 <= value <= LARGEST:
            raise Refused(f"{what}: {key} cannot be {value!r}"[:200])


def _answer(found, what):
    _fields(found, {"rcode": WHOLE, "addresses": list}, what=what)
    if any(type(address) is not str or not re.fullmatch(r"[0-9a-f.:]{2,45}", address) for address in found["addresses"]):
        raise Refused(f"{what}: that is no list of addresses")


class Try:
    """One try of one arm."""

    def __init__(self, line, arm, unix):
        self.arm, self.round, self.how = arm, line["round"], line["how"]
        self.ran = "why" not in line
        self.why, self.stage = line.get("why"), line.get("stage")
        self.at, self.took = unix + line["at_ms"], line.get("ms")
        self.done = self.how == "done"
        self.said, self.status, self.wire = line.get("said"), line.get("status"), line.get("wire", 0)
        self.answer = (line["rcode"], frozenset(line["addresses"])) if "rcode" in line else None
        late = line.get("late")
        self.second = (late["rcode"], frozenset(late["addresses"])) if late else None
        self.curve = [tuple(point) for point in line.get("curve", [])]


def _try(line, part, unix):
    needs = TRY if "why" in line else {**TRY, **RAN}
    what = f"{part}: {str(line.get('try'))[:60]}"
    _fields(line, needs, {"why": TEXT, "after": TEXT} if "why" in line else MAYBE, what)
    label = line["try"]
    base = label.removesuffix(">c")
    if base not in plan.ARMS[part] or label != base and not plan.followed(base, part):
        raise Refused(f"{what}: the plan has no such arm")
    arm = plan.Arm(label, part)
    if line["family"] != arm.family or line.get("after") != (base if arm.after else None):
        raise Refused(f"{what}: not as the plan has it")
    if line["round"] >= (len(plan.AFTER) if arm.after else plan.ROUNDS[part]):
        raise Refused(f"{what}: there is no round {line['round']}")
    for key, words in WORDS.items():
        if key in line and line[key] not in words:
            raise Refused(f"{what}: {key} {line[key]!r}"[:200])
    if ("why" in line) != (line["how"] == "not run"):
        raise Refused(f"{what}: run, or not run?")
    if ("rcode" in line) != ("addresses" in line) or "late" in line and "rcode" not in line:
        raise Refused(f"{what}: half an answer")
    if "rcode" in line:
        _answer({"rcode": line["rcode"], "addresses": line["addresses"]}, what)
    if "late" in line:
        _answer(line["late"], what)
    before = (0, 0)
    for point in line.get("curve", []):
        if type(point) is not list or len(point) != 2 or \
                any(type(n) not in (int, float) or not n <= LARGEST for n in point) or \
                point[0] < before[0] or point[1] < before[1]:
            raise Refused(f"{what}: a curve that goes back")
        before = point
    return Try(line, arm, unix)


def _part(name, seed, lines):
    """One part: its head, its tries, its summaries and what it spent."""
    head = lines[0]
    _fields(head, {"run": dict}, what=f"{name}: the head")
    run = head["run"]
    _fields(run, RUN, what=f"{name}: the head")
    _fields(run["around"], dict.fromkeys(AROUND, (bool, type(None))), what=f"{name}: around")
    for key, value in plan.settings(name, seed).items():
        # The client's head does not say how long it waits for a second answer.
        if key != "second_answer_ms" and run[key] != value:
            raise Refused(f"{name}: {key} is {run[key]}, the plan's is {value}")
    if run["forbidden"] is not None:
        if len(lines) > 1:
            raise Refused(f"{name}: tries, though nothing was to be sent")
        return run["forbidden"], []
    tries, summaries, spent = [], {}, None
    for line in lines[1:]:
        if spent is not None:
            raise Refused(f"{name}: a line after the last")
        if "try" in line:
            if summaries:
                raise Refused(f"{name}: a try after the summaries")
            tries.append(_try(line, name, run["unix_ms"]))
        elif "summary" in line:
            _fields(line, {"summary": dict}, {"control": dict, "after": dict}, f"{name}: a summary")
            for found in line.values():
                _fields(found, SUMMARY, what=f"{name}: a summary")
            summaries[line["summary"]["label"]] = line
        else:
            _fields(line, {"spent": dict}, what=f"{name}: a line")
            _fields(line["spent"], dict.fromkeys(("dns", "name", "address", "udp", "transfer"), dict), what="spent")
            for cost in line["spent"].values():
                _fields(cost, {"bytes": WHOLE, "ms": NUMBER}, what="spent")
            spent = line["spent"]
    if spent is None:
        raise Refused(f"{name}: the client did not come to its end")
    _whole(name, tries, summaries)
    return None, tries


def _whole(name, tries, summaries):
    """Every try the plan asks for is there once, and the client's own counts agree."""
    seen = {}
    for went in tries:
        key = went.arm.label, went.round
        if key in seen:
            raise Refused(f"{name}: {key[0]}, round {key[1]}, twice")
        seen[key] = went
    labels = {went.arm.label.removesuffix(">c") for went in tries} | set(summaries)
    families = {plan.Arm(label).family for label in labels if label in plan.ARMS[name]}
    wanted = [label for label in plan.ARMS[name] if plan.Arm(label).family in families]
    if set(summaries) != set(wanted) or not wanted:
        raise Refused(f"{name}: the arms are not the plan's")
    for label in wanted:
        own = [seen.get((label, number)) for number in range(plan.ROUNDS[name])]
        if None in own:
            raise Refused(f"{name}: {label} has not all its tries")
        after = [number for number in range(len(plan.AFTER)) if (label + ">c", number) in seen]
        failed = plan.followed(label, name) and any(went.ran and not went.done for went in own)
        if len(after) != (len(plan.AFTER) if failed else 0):
            raise Refused(f"{name}: {label}: {len(after)} tries after its first failure")
        for those in (own, [seen[label + ">c", number] for number in after]):
            began = [went.at for went in those if went.ran]
            if began != sorted(began) or those is not own and began and began[0] < min(went.at for went in own if went.ran):
                raise Refused(f"{name}: {label}: its tries are not in the order of their rounds")
        found = summaries[label]["summary"]
        counts = sum(went.ran for went in own), sum(went.done for went in own), sum(not went.ran for went in own)
        if (found["tries"], found["done"], found["not_run"]) != counts:
            raise Refused(f"{name}: {label}: the summary counts other tries")


class Run:
    """A run: its seed, why it was forbidden (or None), the parts that are there, and its tries by arm."""

    def __init__(self, seed, forbidden, parts):
        self.seed, self.forbidden, self.parts = seed, forbidden, tuple(parts)
        self.tries = [went for tries in parts.values() for went in tries]


def read(text):
    """A run from the client's lines, or Refused."""
    lines = []
    for number, line in enumerate(text.splitlines(), 1):
        if number > MOST_LINES or len(line) > LONGEST_LINE:
            raise Refused("more than a run writes")
        try:
            found = json.loads(line, object_pairs_hook=_once, parse_constant=_no_constant)
        except (ValueError, RecursionError) as error:
            raise Refused(f"line {number}: {error}") from None
        if type(found) is not dict:
            raise Refused(f"line {number}: no object")
        lines.append(found)
    heads = [at for at, line in enumerate(lines) if "run" in line]
    if not heads or heads[0] != 0:
        raise Refused("it does not begin with a run's head")
    if len(heads) > len(plan.PARTS):
        raise Refused("more parts than the plan has")
    first = lines[0]["run"]
    if type(first) is not dict or type(first.get("seed")) is not int or first["seed"] % len(plan.PARTS):
        raise Refused("the first part's seed is not one of this plan's")
    seed, forbidden, parts = first["seed"] // len(plan.PARTS), None, {}
    for name, start, end in zip(plan.PARTS, heads, heads[1:] + [len(lines)]):
        if forbidden:
            raise Refused(f"{name}: it went on after it was forbidden")
        forbidden, parts[name] = _part(name, seed, lines[start:end])
    return Run(seed, forbidden, parts)
