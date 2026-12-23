#!/usr/bin/env python3
"""What the card of the SIM has to say of the SIM that Android describes, and whether it does (ADR 0050, decision 1).

scripts/verify-sim.sh reads Android's own properties and the screen, and leaves the judgement to this script:

  scripts/sim-card.py --states S --names N --codes C --countries I --default SLOT --lists L --airplane 0|1 DUMP...
      the card in uiautomator's dumps, read from its top down, against every line expected of that SIM, in order. S, N, C and
      I are the properties gsm.sim.state, gsm.sim.operator.alpha, .numeric and .iso-country, one value for each slot; SLOT
      is the default SIM's slot, counted from 0, or empty; L is the operator's name in Android's own list, one value for
      each slot, or empty where the phone does not say it: that line is then printed as seen and not checked.
  scripts/sim-card.py --filter ID WIDTH DUMP
      what to do next to choose the filter whose chip is ID, in the row that scrolls sideways: "chosen" where the chip says
      so, "tap X Y", or "swipe X Y TO" where too little of the chip is clear of the screen's edges. At an edge Android
      takes a touch for its Back gesture, a tap too: on Android 14 a tap on the 46 pixels of a chip that showed there
      chose nothing (CI run 51278494701)
  scripts/sim-card.py --self-test
      right cards that pass and wrong ones that do not (scripts/check.sh data)

The expected lines are the app's own strings, so a change of words needs none here.
"""
import re
import sys
import xml.etree.ElementTree as ET
from html import escape
from pathlib import Path

VALUES = Path(__file__).resolve().parent.parent / "android/app/src/main/res/values"
ISOLATES = re.compile("[\u2066-\u2069]")
# Countries as Android names them in English; an emulator's SIM is of the first. Another one is added here, not passed over.
COUNTRIES = {"us": "United States", "be": "Belgium", "de": "Germany", "fr": "France", "gb": "United Kingdom", "nl": "Netherlands"}
READY = {"LOADED", "READY"}
LOCKED = {"PIN_REQUIRED", "PUK_REQUIRED"}


def strings():
    out = {}
    for name in ("strings.xml", "strings_untranslated.xml"):
        if (VALUES / name).exists():
            for element in ET.parse(VALUES / name).getroot():
                if element.tag == "string":
                    out[element.get("name")] = "".join(element.itertext()).replace("\\'", "'").replace('\\"', '"')
    return out


WORDS = strings()


def say(name, *values):
    text = WORDS[name]
    for i, value in enumerate(values, 1):
        text = text.replace(f"%{i}$s", value)
    return text


def slots(value):
    """One value for each slot, from Android's list: a comma in a value stands behind a backslash."""
    return [v.replace("\\,", ",") for v in re.split(r"(?<!\\),", value)]


def at(values, slot):
    return values[slot].strip() if slot < len(values) else ""


def expected(states, names, codes, countries, default, lists, airplane):
    """The card's lines, in order, and the place of the one that is seen and not checked, or None. A ValueError says why the
    check cannot tell."""
    states = slots(states)
    if default is None:
        ready = [i for i, state in enumerate(states) if state in READY]
        if len(ready) > 1:
            raise ValueError("two SIMs are ready, and Android does not say which is the default")
        default = ready[0] if ready else 0 if len(states) == 1 else None
    # With no default SIM Android says that there is none only where every slot is empty (TelephonyManager.getSimState).
    state = states[default] if default is not None else "ABSENT" if set(states) == {"ABSENT"} else "UNKNOWN"
    lines, unchecked = [say("sim_title")], None
    if state in READY:
        name, code, country, listed = (at(slots(v), default) for v in (names, codes, countries, lists))
        if not re.fullmatch("[0-9]{5,6}", code):
            raise ValueError(f"Android's properties hold no operator's code of a SIM that is {state}: '{code}'")
        if name:
            lines.append(say("sim_operator", name))
        if lists == "":
            unchecked = len(lines)
        elif listed and listed != "null":
            lines.append(say("sim_carrier", listed))
        lines.append(say("sim_codes", code[:3], code[3:]))
        if country:
            if country not in COUNTRIES:
                raise ValueError(f"the country {country} is not in this script's list: add its English name")
            lines.append(say("sim_country", COUNTRIES[country]))
    elif state == "ABSENT":
        lines.append(say("sim_absent"))
    elif state in LOCKED:
        lines.append(say("sim_locked"))
    else:
        lines.append(say("sim_unreadable_airplane" if airplane else "sim_unreadable"))
    if state in READY or state == "ABSENT":
        lines.append(say("sim_privileges_none"))
    return lines + [say("sim_limits")], unchecked


def bounds(node):
    found = re.fullmatch(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", node.get("bounds", ""))
    return tuple(map(int, found.groups())) if found else None


def card(dump):
    """The texts inside the card's bounds, from the top down, without the marks that hold each value's direction."""
    nodes = list(ET.fromstring(dump).iter("node"))
    frame = next((bounds(n) for n in nodes if n.get("resource-id") == "sim-card"), None)
    if frame is None:
        return []
    inside = []
    for node in nodes:
        box = bounds(node)
        if node.get("text") and box and box[0] >= frame[0] and box[1] >= frame[1] and box[2] <= frame[2] and box[3] <= frame[3]:
            inside.append((box[1], ISOLATES.sub("", node.get("text"))))
    return [text for _, text in sorted(inside, key=lambda line: line[0])]


def joined(parts):
    """The card's lines from dumps taken while it scrolls: each begins with some of the lines the one before ended with."""
    out = []
    for part in parts:
        shared = next(k for k in range(min(len(out), len(part)), -1, -1) if k == 0 or out[-k:] == part[:k])
        out += part[shared:]
    return out


def judge(lines, wanted, unchecked):
    """What is wrong with the card's lines, and the line seen and not checked."""
    seen, lines = None, list(lines)
    if unchecked is not None and unchecked < len(lines):
        prefix = say("sim_carrier", "")
        if lines[unchecked].startswith(prefix):
            seen = lines.pop(unchecked)
    if lines == wanted:
        return None, seen
    return "the card says\n  " + "\n  ".join(lines or ["(nothing)"]) + "\nand should say\n  " + "\n  ".join(wanted), seen


# How much of a chip, in pixels, has to be clear of the edges to be tapped.
CLEAR = 40


def choose(name, width, dump):
    """The next step to choose the filter [name], or None where the row is not on the screen. No touch begins or ends in the
    outer fifths of the width."""
    chips = {n.get("resource-id"): (bounds(n), "true" in (n.get("checked"), n.get("selected")))
             for n in ET.fromstring(dump).iter("node") if n.get("resource-id", "").startswith("filter-") and bounds(n)}
    if not chips:
        return None
    low, high = width // 5, width * 4 // 5
    if name in chips:
        (left, top, right, bottom), chosen = chips[name]
        if chosen:
            return "chosen"
        if min(right, high) - max(left, low) >= CLEAR:
            return f"tap {(max(left, low) + min(right, high)) // 2} {(top + bottom) // 2}"
        back = right < low + CLEAR
    else:
        back = False
    _, top, _, bottom = max((box for box, _ in chips.values()), key=lambda box: box[2])
    return "swipe {} {} {}".format(*((low, (top + bottom) // 2, high) if back else (high, (top + bottom) // 2, low)))


def self_test():
    def node(text, box, name=""):
        return f'<node text="{escape(text)}" resource-id="{name}" bounds="[{box[0]},{box[1]}][{box[2]},{box[3]}]" />'

    def dump(lines, outside=()):
        inside = "".join(node(re.sub(r"(?<=: )(.+)$", "\u2068\\1\u2069", t), (40, 510 + 50 * i, 900, 550 + 50 * i)) for i, t in enumerate(lines))
        frame = node("", (20, 500, 1060, 520 + 50 * len(lines)), "sim-card") if lines else ""
        return "<hierarchy>" + node("Apps", (0, 0, 1080, 100)) + frame + inside + "".join(node(t, (20, 1900, 900, 1950)) for t in outside) + "</hierarchy>"

    title, none, limits = say("sim_title"), say("sim_privileges_none"), say("sim_limits")
    absent, unread, flight = say("sim_absent"), say("sim_unreadable"), say("sim_unreadable_airplane")

    def ready(name="T-Mobile", listed="T-Mobile - US", mcc="310", mnc="260", country="United States"):
        lines = [say("sim_operator", name)] if name else []
        lines += [say("sim_carrier", listed)] if listed else []
        lines.append(say("sim_codes", mcc, mnc))
        return [title, *lines, *([say("sim_country", country)] if country else []), none, limits]

    us = dict(states="LOADED", names="T-Mobile", codes="310260", countries="us", default=0, lists="T-Mobile - US", airplane=False)
    nl = {**us, "names": "Example", "codes": "20499", "countries": "nl", "lists": "Example NL"}
    off = {**us, "states": "NOT_READY", "default": None, "airplane": True}
    gone = {**us, "states": "ABSENT", "default": None}
    two = {**us, "states": "LOADED,LOADED", "names": "T-Mobile,Example", "codes": "310260,20499", "countries": "us,nl", "lists": "T-Mobile - US,Example NL", "default": 1}
    dutch = ready("Example", "Example NL", "204", "99", "Netherlands")
    right = {
        "a SIM that is ready": (us, ready()),
        "a ready SIM with no name of its operator": ({**us, "names": ""}, ready(name=None)),
        "a name of the list not told by the phone": ({**us, "lists": ""}, ready(listed="Whatever")),
        "an operator Android's list does not know": ({**us, "lists": "null"}, ready(listed=None)),
        "two ready SIMs, the second the default": (two, dutch),
        "the only ready SIM in the second slot": ({**two, "states": "ABSENT,LOADED", "default": None}, dutch),
        "a comma in an operator's name": ({**us, "names": "One\\, Two"}, ready(name="One, Two")),
        "a SIM not ready in airplane mode": (off, [title, flight, limits]),
        "a SIM ready in airplane mode": ({**us, "airplane": True}, ready()),
        "a SIM not ready": ({**off, "airplane": False}, [title, unread, limits]),
        "an empty slot beside an eSIM chip": ({**gone, "states": "ABSENT,NOT_READY"}, [title, unread, limits]),
        "every slot empty": ({**gone, "states": "ABSENT,ABSENT"}, [title, absent, none, limits]),
        "a locked SIM": ({**us, "states": "PUK_REQUIRED"}, [title, say("sim_locked"), limits]),
    }
    # The first seven passed the check that the unit's review read.
    wrong = {
        "another name in Android's list": (us, ready(listed="Another")),
        "a name where Android gives none": ({**us, "names": ""}, ready()),
        "Belgium for nl": (nl, ready("Example", "Example NL", "204", "99", "Belgium")),
        "no SIM said of one not ready in airplane mode": (off, [title, absent, limits]),
        "airplane mode not said": (off, [title, unread, limits]),
        "a name and a country of a SIM not ready": (off, [title, flight, say("sim_operator", "T-Mobile"), say("sim_country", "United States"), limits]),
        "a country of no SIM, and no self-check": (gone, [title, absent, say("sim_country", "United States"), limits]),
        "the first of two SIMs where the second is the default": (two, ready()),
        "a name of one SIM and the codes of the other": (two, ready("T-Mobile", "Example NL", "204", "99", "Netherlands")),
        "another operator's name": (us, ready(name="Another")),
        "another code": (us, ready(mnc="26")),
        "no country": (us, ready(country=None)),
        "no self-check": (us, [line for line in ready() if line != none]),
        "no limits": (us, ready()[:-1]),
        "a line twice": (us, [*ready()[:2], *ready()[1:]]),
        "lines out of order": (us, [title, *reversed(ready()[1:3]), *ready()[3:]]),
        "a list's name of a phone that tells none, in another place": ({**us, "lists": ""}, [*ready(listed=None)[:-1], say("sim_carrier", "x"), limits]),
        "airplane mode said with it off": ({**off, "airplane": False}, [title, flight, limits]),
        "nothing": (us, []),
    }
    failed = []
    for name, (phone, lines) in right.items():
        fault, _ = judge(card(dump(lines)), *expected(**phone))
        if fault:
            failed.append(f"{name}: refused: {fault}")
    for name, (phone, lines) in wrong.items():
        if judge(card(dump(lines)), *expected(**phone))[0] is None:
            failed.append(f"{name}: not refused")
    # A missing line does not count because another part of the screen says it.
    part = [line for line in ready() if line != none]
    if judge(card(dump(part, outside=[none])), *expected(**us))[0] is None:
        failed.append("a line outside the card counted")
    # Across a scroll: overlapping dumps join, and a gap shows.
    whole = ready()
    if joined([card(dump(whole[:4])), card(dump(whole[2:])), card(dump([]))]) != whole or joined([whole[:2], whole[4:]]) == whole:
        failed.append("the dumps of a scroll are not joined as one card")
    if judge(ready(listed="Seen"), *expected(**{**us, "lists": ""})) != (None, say("sim_carrier", "Seen")):
        failed.append("the line that is not checked is not given back")
    for name, phone in {"which of two SIMs is the default": {**two, "default": None}, "a country not in the list": {**us, "countries": "zz"},
                        "a ready SIM without a code": {**us, "codes": ""}}.items():
        try:
            expected(**phone)
            failed.append(f"{name}: not said")
        except ValueError:
            pass
    # The filter's chip, "x", beside others: how it shows and what is done. The first is the row of CI run 51278494701.
    def chip(name, box, chosen=""):
        return node("", box, f"filter-{name}").replace(" />", f' checkable="true" {chosen} />')

    steps = {
        "a sliver at the right edge": ([("a", (664, 514, 1013, 640)), ("x", (1034, 514, 1080, 640))], "swipe 864 577 216"),
        "a sliver at the left edge": ([("x", (0, 514, 60, 640)), ("a", (81, 514, 700, 640))], "swipe 216 577 864"),
        "a chip off the screen": ([("a", (664, 514, 1013, 640))], "swipe 864 577 216"),
        "a whole chip": ([("x", (400, 514, 700, 640))], "tap 550 577"),
        "a chip half off the right edge": ([("x", (700, 514, 1080, 640))], "tap 782 577"),
        "a chip that ends past the left fifth": ([("x", (0, 514, 400, 640))], "tap 308 577"),
        "a chip as wide as the screen": ([("x", (0, 514, 1080, 640))], "tap 540 577"),
        "a chosen chip": ([("x", (1034, 514, 1080, 640), 'checked="true"')], "chosen"),
        "a chosen chip that says selected": ([("x", (400, 514, 700, 640), 'selected="true"')], "chosen"),
        "a chip not chosen beside a chosen one": ([("a", (42, 514, 300, 640), 'checked="true"'), ("x", (400, 514, 700, 640), 'checked="false"')], "tap 550 577"),
        "no row of filters": ([], None),
    }
    for name, (chips, step) in steps.items():
        done = choose("filter-x", 1080, "<hierarchy>" + "".join(chip(*c) for c in chips) + "</hierarchy>")
        if done != step:
            failed.append(f"{name}: {done}, not {step}")
    if failed:
        sys.exit("sim-card.py self-test: " + "; ".join(failed))
    print(f"sim-card.py self-test: {len(right)} right cards pass, {len(wrong)} wrong ones do not, {len(steps)} rows of filters")


def main(argv):
    if argv == ["--self-test"]:
        return self_test()
    if len(argv) == 4 and argv[0] == "--filter":
        step = choose(argv[1], int(argv[2]), Path(argv[3]).read_text(encoding="utf-8"))
        if step is None:
            sys.exit("no filter on the screen")
        return print(step)
    keys = ["states", "names", "codes", "countries", "default", "lists", "airplane"]
    given = dict(zip(argv[0:14:2], argv[1:14:2]))
    if list(given) != [f"--{key}" for key in keys] or len(argv) < 15:
        sys.exit(__doc__)
    phone = {key: given[f"--{key}"] for key in keys}
    phone["default"] = int(phone["default"]) if phone["default"] else None
    phone["airplane"] = phone["airplane"] == "1"
    try:
        wanted, unchecked = expected(**phone)
    except ValueError as error:
        sys.exit(str(error))
    fault, seen = judge(joined(card(Path(f).read_text(encoding="utf-8")) for f in argv[14:]), wanted, unchecked)
    if fault:
        sys.exit(fault)
    print(f"{len(wanted)} lines as Android's properties have them" + (f"; seen, not checked: \"{seen}\"" if seen else ""))


if __name__ == "__main__":
    main(sys.argv[1:])
