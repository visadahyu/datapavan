#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Criterion 7 of the sensor log's run (run.sh, on an emulator): what the screen says, read by uiautomator.

    lab/sensor-log/check_pages.py PRODUCT      checks the stages in PRODUCT/pages (run.sh's product/), exits 0 or 3
    lab/sensor-log/check_pages.py --app-at DUMP.xml PACKAGE     where an app's own line in a list is, if the dump shows one
    lab/sensor-log/check_pages.py --self-test

Each stage is a folder with the dumps of a screen scrolled down it, `now/`, `microphone/` and `cameras/` (NN.xml, in order), and the
product's own dump just before and after them (`before.txt`, `after.txt`: `sensor-now`, `sensor-use`, `sensor-beside`, and the pieces
as Android told of them, `sensor-session`: ProductDump.kt), and by how much the log's clock was on (`ahead.txt`). One stage is of what
shows outside the app, read from Android's own list of notifications. The cards are held
**to the fixture's own log as well as to the product's dump**, and the dump's uses to its pieces, which criterion 1 holds to the
fixture, so that a wrong log and a wrong page do not agree: start and end to the minute, silence, pieces, the screen, the word on a
call, the apps and their group, and no card more. The stages (run.sh reads `pieces`, `outside` and `work` before `hour`):

  run      after the run's cases: every use the fixture made is on a card that names the fixture in the right group; "Now" counts
           the cards and names no app; the safety words are the first on each page, above its first button.
  kept     a made-up day, sealed by `sensor-made-day` and read back: its uses, its two groups and what stands without a time.
  left     the fixture left out of the VPN, its history opened from a list: it says so, above the day's word on connections.
  pieces   a recorder in ninety pieces with the screen off: one card, as long as all of them.
  outside  the summary and the notice after three recordings around a call: one through it counts whole, by its step and as one event, and
           stands so a minute later; one that ended in it and one that began in it change neither. The notice is quiet, names no app, and
           goes once "Now" was opened.
  work     the fixture in another profile records: its use is on a card, which does not name the fixture; and the limits say that
           such an app is never in the lists, as on every phone.
  hour     the log's clock an hour on (`sensor-ahead`): no card has an edge that lay in one of the run's calls or beside one, and
           the page, younger than six hours, says that it leaves such uses out.
  six      six hours on: those uses stand without their times, their apps alone.
  day      a day on: no use is left, and the page does not say that there was none.
  profile  "Keep nothing on this phone" turned on, then a recording with the screen on, one across a screen-off and one while it is
           off (ADR 0047, decision 11's scripted session): after the screen-on only what still runs shows, from then.
"""
import argparse
import contextlib
import importlib.util
import io
import os
import re
import sys
import tempfile
import xml.etree.ElementTree as ET

sys.dont_write_bytecode = True
_spec = importlib.util.spec_from_file_location("sensor_check", os.path.join(os.path.dirname(os.path.abspath(__file__)), "check.py"))
base = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(base)

KINDS = {"microphone": "mic", "cameras": "camera"}
TITLES = {"microphone": "Microphone", "cameras": "Cameras"}
# The isolates around a value go; Android writes a narrow space before AM and PM.
CLEAN = dict.fromkeys(map(ord, "⁦⁧⁨⁩")) | {0x202F: " ", 0xA0: " "}
SAFETY = ("Start here if someone else may have put an app on this phone.", "Someone can also know what you do without any app on this phone")
MEANS = "That does not mean that there was none."
BESIDE = "During phone calls, or close to one"
LIMITS = "What this page cannot see"
LEAVES = "Until this page holds six hours, it leaves such uses out after that hour."
WORK = "Apps in a work profile, a private space or another user of this phone are never in the lists."
ACTIVE_TOO = "One of these may have been active then too. Datapavan does not keep that."
SECOND = ("It can also be one of these. They ", "These can use ", "These could use ")
TIME = r"(\d{1,2}):(\d{2})(?: ([AP])M)?"
DATE = r"[A-Z][a-z]{2} \d{1,2}, \d{4}"
AT = rf"(?:(?:today|yesterday|{DATE}), )?{TIME}"
HEADINGS = {
    "whole": rf"(?:Today|Yesterday|{DATE}), {TIME} to (?:(?:today|yesterday|{DATE}), )?{TIME} \(.+\)",
    "running": rf"Since {AT}, still in use",
    "already": rf"In use already at {AT}, until {AT}",
    "already-running": rf"In use already at {AT}, and still in use",
    "until": rf"Until {AT}\. It began during a phone call or close to one\.",
    "from": rf"From {AT}\. It ended during a phone call or close to one\.",
    "running-since-call": r"In use now\. It began during a phone call or close to one\.",
}
PACKAGE = re.compile(r"(?:.* · )?([a-zA-Z]\w*(?:\.\w+)+)")
AFTER_CARDS = re.compile(rf"(?:Today|Yesterday|{DATE}|{re.escape(BESIDE)}|{LIMITS}|See the days you keep|\d+ short uses? (?:is|are) not shown.*|Still in use when the day ended)")
DURING = {"This was during a phone call.": "THROUGHOUT", "Part of this was during a phone call.": "PARTLY", "This may have been during a phone call.": "MAYBE"}
AT_ANY_TIME = {"accessibility", "assistant", "keyboard"}


def texts(path):
    """What one dump shows of Datapavan's own window, in the order of the page."""
    found = []
    for node in ET.parse(path).getroot().iter("node"):
        if not (node.get("package") or "").startswith("org.visadahyu.datapavan"):
            continue
        value = (node.get("text") or node.get("content-desc") or "").translate(CLEAN)
        if value:
            found.append(value)
    return found


def joined(dumps):
    """The lines of a screen from its dumps, each scrolled on from the last: every one begins with lines the last ended with. And
    how many did not, so that lines between them may be missing."""
    lines, gaps, last = [], 0, []
    for new in dumps:
        # Shared with the dump before and with no line of an earlier one: two cards that say the same, one after the other, else made a
        # whole dump look as if it had been read already, and one of them was lost (run 51827754786, Android 15).
        shared = next((k for k in range(min(len(last), len(new)), 0, -1) if last[-k:] == new[:k]), 0)
        gaps += bool(last) and not shared
        lines += new[shared:]
        last = new
    return lines, gaps


def minutes(parts):
    """Each time of a heading, as minutes of its day."""
    out = []
    for hour, minute, half in zip(parts[0::3], parts[1::3], parts[2::3]):
        hour = int(hour) % 12 + (12 if half == "P" else 0) if half else int(hour)
        out.append(hour * 60 + int(minute))
    return out


def cards(lines):
    """The cards of a page, in their order: what each heading says, its lines, and its apps in their two groups."""
    found, card = [], None
    for line in lines:
        kind, match = next(((k, m) for k, m in ((k, re.fullmatch(p, line)) for k, p in HEADINGS.items()) if m), (None, None))
        if kind:
            at = minutes(match.groups()) if match.groups() else []
            card = {"heading": line, "what": kind, "lines": [], "first": [], "second": [],
                    "start": at[0] if kind in ("whole", "running", "already", "already-running", "from") else None,
                    "end": at[-1] if kind in ("whole", "already", "until") else None}
            card["group"] = "first"
            found.append(card)
        elif AFTER_CARDS.fullmatch(line):
            card = None
        elif card is not None:
            if line.startswith(SECOND):
                card["group"] = "second"
            card["lines"].append(line)
            if PACKAGE.fullmatch(line):
                card[card["group"]].append(PACKAGE.fullmatch(line)[1])
    for card in found:
        said = card["lines"]
        card["silence"] = "THROUGHOUT" if any(x.startswith("Android gave the app silence all that time") for x in said) else \
            "PARTLY" if any(x.startswith("Android gave the app silence for") for x in said) else "NEVER"
        card["during"] = next((DURING[x] for x in said if x in DURING), "NO")
        card["pieces"] = next((int(m[1]) for m in (re.match(r"(?:In use )?(\d+) (?:recordings|times), one after another\.", x) for x in said) if m), 1)
    return found


def read_dump(path):
    """The product's dump: `sensor-now`, its uses, those with no time, and the pieces as Android told of them."""
    now, uses, beside, pieces = None, [], [], []
    with open(path, encoding="utf-8", errors="replace") as f:
        for line in f:
            line = line.strip()
            if line.startswith("sensor-now "):
                now = base.fields(line)
            elif line.startswith("sensor-use "):
                use = base.fields(line)
                for key in ("start", "end"):
                    use[key] = None if use[key] == "-" else int(use[key])
                use["cands"] = base.parse_candidates(use.get("candidates", "-"))
                uses.append(use)
            elif line.startswith("sensor-beside "):
                beside.append(dict(base.fields(line), cands=base.parse_candidates(base.fields(line).get("candidates", "-"))))
            elif line.startswith("sensor-session "):
                piece = base.fields(line)
                pieces.append({"use": piece.get("use"), "kind": piece["kind"], "sensor": piece["source"] if piece["kind"] == "mic" else piece["key"],
                               "start": int(piece["start"]), "end": None if piece["end"] == "open" else int(piece["end"])})
    return now, uses, beside, pieces


FOREVER = 1 << 62


def same_uses(before, after):
    """Whether two dumps hold the same uses. Each time is worked out from two clocks as it is asked for, so it can be off by a little."""
    def shape(uses):
        return [(u["n"], u["start"] is None, u["end"] is None, u["running"]) for u in uses]
    return shape(before) == shape(after) and all(
        abs(one[k] - other[k]) <= base.TOLERANCE_MS for one, other in zip(before, after) for k in ("start", "end") if one[k] is not None)


def log_faults(dump):
    """What the uses "Now" holds say otherwise than the pieces Android told of: each is as long as its own, one after another, and each
    piece is in one."""
    _, uses, _, pieces = dump
    faults, near = [], base.TOLERANCE_MS

    def span(one):
        return one["start"] or 0, one["end"] or FOREVER

    def holds(use, piece):
        return (use["kind"], use["sensor"]) == (piece["kind"], piece["sensor"]) and span(use)[0] - near <= span(piece)[0] and span(piece)[1] <= span(use)[1] + near
    for use in uses:
        if use["start"] is None or use["end"] is None and use["running"] != "true":
            continue
        mine = sorted(span(p) for p in pieces if holds(use, p))
        name = f"the log's use {use['n']} ({use['kind']})"
        if not mine:
            faults.append(f"{name} has no piece")
            continue
        if mine[0][0] - use["start"] > near:
            faults.append(f"{name} begins {(mine[0][0] - use['start']) // 1000} s before its first piece")
        if use["end"] is not None and use["end"] - max(end for _, end in mine) > near:
            faults.append(f"{name} ends {(use['end'] - max(end for _, end in mine)) // 1000} s after its last piece")
        reached = mine[0][1]
        for start, end in mine[1:]:
            if start > reached + base.NEAR_CALL_MS + near:
                faults.append(f"{name} joins pieces {(start - reached) // 1000} s apart")
            reached = max(reached, end)
    return faults + [f"a piece of the {p['kind']} is in no use of the log's: {p['start']} to {p['end']}" for p in pieces if not any(holds(u, p) for u in uses)]


def screen_line(use):
    """What a card says of the screen: nothing where its beginning is not told or was not seen."""
    if use["start"] is None or use.get("started_by") == "LOG":
        return None
    on, off_at_end = use.get("screen_start") == "on", use["end"] is not None and use.get("screen_end") == "off"
    if not on:
        return "The screen was off when it began and when it ended." if off_at_end else "The screen was off when it began."
    if off_at_end:
        return "The screen was on when it began and off when it ended."
    return "The screen was on and the phone was locked when it began." if use.get("lock_start") == "locked" else "The screen was on when it began."


def moment_line(use):
    """Over what the apps of the first group did: of which moment that is."""
    if use["start"] is None or not any(c[1] and not set(c[1]) <= AT_ANY_TIME for c in use["cands"]):
        return None
    return "As Datapavan first saw it, or later in it:" if use.get("started_by") == "LOG" else "As it began:" if use["pieces"] == "1" else "As it began, or later in it:"


def of_day(ms, offset):
    return (ms + offset) // 60_000 % 1440


def groups(cands):
    """The dump's apps in the page's two groups: those that anything they did names, and the others."""
    first = [c[0] for c in cands if not c[1] or not set(c[1]) <= AT_ANY_TIME]
    return first, [c[0] for c in cands if c[0] not in first]


def expected_heading(use):
    start, end, running = use["start"], use["end"], use["running"] == "true"
    if use["start"] is not None and use.get("started_by") == "LOG":
        return "already-running" if running else "already"
    if running:
        return "running-since-call" if start is None else "running"
    return "whole" if start is not None and end is not None else "until" if end is not None else "from"


def page_faults(page, lines, dump, offset):
    """What a page says otherwise than the product's own dump."""
    now, uses, beside, _ = dump
    kind, faults, shown = KINDS[page], [], cards(lines)
    head = lines[:3]
    if not (len(head) == 3 and head[0] == TITLES[page] and head[1].startswith(SAFETY[0]) and head[2].startswith(SAFETY[1])):
        faults.append(f"{page}: it does not begin with its title and the safety words: {[x[:40] for x in head]}")
    want = [u for u in uses if u["kind"] == kind][::-1]
    if len(shown) != len(want):
        faults.append(f"{page}: {len(shown)} cards, the log's uses {len(want)}")
    for card, use in zip(shown, want):
        name = f"{page}: \"{card['heading']}\""
        what = expected_heading(use)
        if card["what"] != what:
            faults.append(f"{name} is \"{card['what']}\", the log's use {use['n']} \"{what}\"")
        for key in ("start", "end"):
            if use[key] is not None and card[key] is not None and card[key] != of_day(use[key], offset):
                faults.append(f"{name}: its {key} is not the log's, {of_day(use[key], offset) // 60}:{of_day(use[key], offset) % 60:02}")
        for key in ("during", "pieces", "silence"):
            # Of one that lost an edge how many pieces it is of is not told.
            told = use[key] if key != "pieces" else 1 if use[key] == "-" else int(use[key])
            if card[key] != ("NEVER" if told == "-" else told):
                faults.append(f"{name}: {key} {card[key]}, the log's {told}")
        for told, begins in ((screen_line(use), "The screen was "), (moment_line(use), "As ")):
            said = [x for x in card["lines"] if x.startswith(begins)]
            if said != ([told] if told else []):
                faults.append(f"{name}: it says {said}, the log {told!r}")
        first, second = groups(use["cands"])
        # Of a long first group the rest waits for a tap; the second is always whole.
        if card["first"] != first[:5]:
            faults.append(f"{name}: active then {card['first']}, the log's {first[:5]}")
        if sorted(card["second"]) != sorted(second):
            faults.append(f"{name}: at any time {card['second']}, the log's {second}")
    timeless = [b for b in beside if b["kind"] == kind]
    if (BESIDE in lines) != bool(timeless):
        faults.append(f"{page}: the uses without times are {'' if BESIDE in lines else 'not '}there, the log has {len(timeless)}")
    elif timeless:
        block = lines[lines.index(BESIDE):lines.index(LIMITS) if LIMITS in lines else len(lines)]
        for one in timeless:
            missing = [c[0] for c in one["cands"] if c[0] not in {m[1] for m in map(PACKAGE.fullmatch, block) if m}]
            if missing:
                faults.append(f"{page}: {missing} not named among the uses without times")
        if any(groups(one["cands"])[1] for one in timeless) and ACTIVE_TOO not in block:
            faults.append(f"{page}: it does not say that one of the second group may have been active too")
    if not shown and not timeless and now[page if page == "cameras" else "microphone"] == "NO" and MEANS not in lines:
        faults.append(f"{page}: it shows no use, and does not say that this does not mean that there was none")
    if (int(now["held_ms"]) < 6 * 3_600_000) != (LEAVES in lines):
        faults.append(f"{page}: held for {int(now['held_ms']) // 60_000} min, and it {'says' if LEAVES in lines else 'does not say'} that it leaves such uses out")
    if any("robably" in x or "most likely" in x for x in lines):
        faults.append(f"{page}: it says how likely an app is")
    return faults


def now_faults(lines, dump, apps):
    """What the section of "Now" says otherwise: its numbers, and no app in it."""
    now, uses, _, _ = dump
    if "Microphone and cameras" not in lines:
        return ["Now: no section of the microphone and the cameras"]
    at = lines.index("Microphone and cameras")
    end = next((i for i in range(at + 1, len(lines)) if lines[i] in ("Show traffic of", "Showing one app.")), len(lines))
    section, faults = lines[at:end], []
    for page, title in TITLES.items():
        if title not in section:
            faults.append(f"Now: no way to the page \"{title}\"")
            continue
        own = section[section.index(title) + 1:]
        own = own[:own.index(TITLES["cameras"])] if page == "microphone" and TITLES["cameras"] in own else own
        count = sum(u["kind"] == KINDS[page] for u in uses)
        told = next((int(m[1]) for m in (re.match(r"(\d+) uses? (?:since|in the last)", x) for x in own) if m), 0)
        if told != count:
            faults.append(f"Now: {told} uses of the {page}, the log's {count}")
        if (now[page] != "NO") != any(x.startswith("In use now") for x in own):
            faults.append(f"Now: the {page} {'is' if now[page] != 'NO' else 'is not'} in use, and it does not say so")
    named = [x for x in section if x in apps or PACKAGE.fullmatch(x)]
    if named:
        faults.append(f"Now: its section names {named}")
    return faults


def fixture_uses(product, stage=""):
    """The uses the fixture made, by its own log: kind, app, start and end, and whether Android gave a recording silence throughout.
    Those of a [stage] after the cases are of a run of their own."""
    run = base.read_run(product)
    out = []
    for u in base.read_fixture(os.path.join(product, "fixture.log"), run.get("run", "") + stage):
        if u.get("kind") not in ("mic", "camera") or u.get("result") != "ok":
            continue
        if u["kind"] == "mic":
            start, end = int(u.get("started") or u.get("start") or 0), int(u.get("end") or 0)
            states = [x.split(":", 1)[1] == "true" for x in u.get("silenced", "").split("|") if ":" in x]
        else:
            start, end = int(u.get("opened") or u.get("open") or 0), int(u.get("cut_at") or 0) or int(u.get("close") or 0)
            states = []
        if start and end:
            out.append({"kind": u["kind"], "pkg": u["pkg"], "case": u.get("case"), "start": start, "end": end, "silent": bool(states) and all(states)})
    return out


def apart(one, other):
    """How far two minutes of the day are from each other."""
    return min((one - other) % 1440, (other - one) % 1440)


def within(card, use, offset):
    """Whether a card's time has the use's in it, to the minute; its open edges have anything."""
    start, end = of_day(use["start"], offset), of_day(use["end"], offset)
    if card["start"] is not None and (start - card["start"] + 1) % 1440 > 720:
        return False
    return card["end"] is None or (card["end"] - end + 1) % 1440 <= 720


def fixture_faults(pages, made, offset, logged=lambda use: True):
    """What the cards say otherwise than the fixture's own log: a use on no card, one whose card does not name the fixture among the apps
    active then, a recording that had no sound and whose card says nothing of it, and one with sound on a card that says it had none."""
    faults = []
    for use in made:
        page = next(p for p, kind in KINDS.items() if kind == use["kind"])
        mine = [c for c in pages[page] if within(c, use, offset)]
        name = f"{use['case']} {use['kind']} of {use['pkg']}"
        if not logged(use):
            continue
        if not mine:
            faults.append(f"{name}: on no card of \"{TITLES[page]}\"")
        elif not any(use["pkg"] in c["first"] for c in mine):
            faults.append(f"{name}: its card does not name it among those active then: {mine[0]['heading']}, {mine[0]['first']}")
        else:
            silences = {c["silence"] for c in mine if use["pkg"] in c["first"]}
            if use["kind"] == "mic" and use["silent"] and silences == {"NEVER"}:
                faults.append(f"{name}: Android gave it silence, and its card says nothing of it")
            elif use["kind"] == "mic" and not use["silent"] and silences == {"THROUGHOUT"}:
                faults.append(f"{name}: it had sound, and its card says that it had none")
    return faults


def pieces_faults(found, made, offset):
    """One recorder's pieces are one use: a single card from the first one's start to the last one's end, which says how many they were."""
    if len(made) < 60:
        return [f"the recorder in pieces made {len(made)}: it shows nothing"]
    first, last = of_day(made[0]["start"], offset), of_day(made[-1]["end"], offset)
    mine = [c for c in found if c["pieces"] > 1 and names_fixture(c) and all(within(c, u, offset) for u in made)]
    if len(mine) != 1:
        return [f"the {len(made)} pieces of one recorder are on {len(mine)} cards"]
    faults = [f"the recorder's card says {mine[0]['pieces']} recordings, the fixture made {len(made)}"] if abs(mine[0]["pieces"] - len(made)) > 2 else []
    if apart(first, mine[0]["start"]) > 1 or apart(mine[0]["end"], last) > 1:
        faults.append(f"the recorder's card is not from its first piece to its last: {mine[0]['heading']}")
    return faults


def names_fixture(card):
    return base.FIX in card["first"]


def work_faults(found, lines, made, offset):
    """A recording by an app of another profile: on a card, and the fixture, which this user has too, is not taken for it."""
    faults = [] if WORK in lines else ["the page does not say that apps of another profile are never in the lists"]
    if not made:
        return faults + ["the other profile's fixture made no recording: it shows nothing"]
    mine = [c for c in found if c["start"] is not None and apart(of_day(made[-1]["start"], offset), c["start"]) <= 1]
    if not mine:
        faults.append("the other profile's recording is on no card")
    elif names_fixture(mine[0]):
        faults.append(f"the card of the other profile's recording names this user's fixture as active then: {mine[0]['heading']}")
    return faults


SUMMARY, NOTICE = "7301", "7302"
CALLS = 'A use that began or ended in a phone call, or close to one, is not counted here, or only hours later. For one hour after a call, "Now" can show it.'
SENSORS = re.compile(r"Before you last unlocked the phone, its screen was off for (?:(\d+) h ?)?(?:(\d+) min)?\. In that time (?:the microphone|a camera) was in use for up to (?:(\d+) h ?)?(?:(\d+) min)?.*\.")


def notices(text):
    """Of each notification in Android's list, by its id: its text whole, its flags, its importance and whom it shows to."""
    found = {}
    for record in re.split(r"(?=NotificationRecord\()", text):
        head = re.match(r"NotificationRecord\(.*? id=(\d+) ", record)
        if not head or head[1] in found:
            continue
        shown = re.search(r"android\.bigText=(?:String|SpannableString) \((.*?)\)\n(?=\s*(?:android\.|[}\]]|\Z))", record, re.S) or re.search(r"android\.text=(?:String|SpannableString) \((.*?)\)\n", record, re.S)
        flags = re.search(r"flags=(\S+)", record)
        flags = flags[1].rstrip(")") if flags else ""
        found[head[1]] = {
            "text": [x.strip() for x in shown[1].translate(CLEAN).split("\n")] if shown else [],
            "local": "LOCAL_ONLY" in flags or flags.startswith("0x") and bool(int(flags, 16) & 0x100),
            "low": bool(re.search(r"importance=2\b", record)), "secret": bool(re.search(r"vis=(?:-1|SECRET)\b", record)),
        }
    return found


def outside_faults(readings, marks, pieces):
    """What the summary and the notice say otherwise after the three recordings around a call; [readings], by their names, Android's list."""
    faults, shown = [], {name: notices(text) for name, text in readings.items()}
    uses = {}
    for piece in pieces:
        if piece["kind"] == "mic" and piece["end"] is not None:
            start, end = uses.get(piece["use"], (piece["start"], piece["end"]))
            uses[piece["use"]] = min(start, piece["start"]), max(end, piece["end"])
    near = base.NEAR_CALL_MS
    fits = {
        "through": lambda s, e, rung, over: s < rung - near and e > over + near and e - s > 61_000 and e - s - (over - rung) < 60_000,
        "cut": lambda s, e, rung, over: s < rung - near and rung < e <= over + near,
        "begun": lambda s, e, rung, over: rung < s < over and over < e <= over + near,
    }
    for case, fit in fits.items():
        if case not in marks or not any(fit(s, e, *marks[case]) for s, e in uses.values()):
            faults.append(f"{case}: no recording lay to its call as it is to, so that it shows nothing: {sorted(uses.values())}, {marks.get(case)}")

    def line(name):
        """The summary's sentence on the sensors, with what stands after it; and its minutes."""
        text = shown[name].get(SUMMARY, {"text": []})["text"]
        at = next((i for i, x in enumerate(text) if SENSORS.fullmatch(x)), None)
        return (None, None) if at is None else (text[at:at + 2], [int(h or 0) * 60 + int(m or 0) for h, m in (SENSORS.fullmatch(text[at]).group(1, 2), SENSORS.fullmatch(text[at]).group(3, 4))])

    def number(name):
        return shown[name].get(NOTICE, {"text": None})["text"]
    said, minutes_ = line("through")
    if said is None:
        faults.append("through: the summary says nothing of the microphone just after the unlock")
    else:
        if minutes_[0] < 2 or minutes_[1] != min(5, minutes_[0]):
            faults.append(f"through: up to 5 min, and never above the time with the screen off, was to be said: {said[0]}")
        if said[1:] != [CALLS]:
            faults.append(f"through: the sentence on phone calls does not stand after it: {said[1:]}")
        if line("tick")[0] != said:
            faults.append(f"through: a minute later it says otherwise: {line('tick')[0]}")
    for case in ("cut", "begun"):
        if line(case)[0] is not None:
            faults.append(f"{case}: the summary tells of it: {line(case)[0][0]}")
    one = ["1 event to look at. Tap to see it."]
    for name, want in (("clean", None), ("through", one), ("tick", one), ("cut", one), ("begun", one), ("seen", None)):
        if number(name) != want:
            faults.append(f"{name}: the notice is to say {want}, and says {number(name)}")
    for name, all_ in shown.items():
        for which in (SUMMARY, NOTICE):
            notice = all_.get(which)
            if notice and not (notice["local"] and notice["low"] and notice["secret"]):
                faults.append(f"{name}: {which} is not of low importance, local only and hidden on the lock screen: {notice}")
            if notice and any(re.search(r"\b(?:org|com)\.\w+\.|[Ff]ixture", x) for x in notice["text"]):
                faults.append(f"{name}: {which} names an app: {notice['text']}")
    return faults


def left_faults(lines):
    """The history of an app outside the VPN: it says so before any word on its connections."""
    at = next((i for i, x in enumerate(lines) if x.startswith("This app is left out of Datapavan's VPN.")), None)
    if at is None:
        return ["the history does not say that the app is left out of the VPN"]
    said = next((i for i, x in enumerate(lines) if x == "No connections on this day."), None)
    return [] if said is None or at < said else ["the history says that there were no connections before it says that the app is left out"]


def app_at(path, package):
    """The middle of the first whole line of an app in a list, by its package."""
    for node in ET.parse(path).getroot().iter("node"):
        if node.get("resource-id") == "sensor-app" and any((" · " + (n.get("text") or "").translate(CLEAN)).endswith(" · " + package) for n in node.iter("node")):
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds") or "0 0 0 0"))
            if y2 - y1 >= 40:
                return f"{(x1 + x2) // 2} {(y1 + y2) // 2}"
    return ""


def calls_of(product):
    """The run's calls, each from its ring to its end; one that nobody took is none."""
    with open(os.path.join(product, "run.txt"), encoding="utf-8") as f:
        return [(int(p[2]), int(p[4])) for p in map(str.split, f) if len(p) == 5 and p[0] == "phone-call" and p[3] != "0"]


def dated(pages, made, calls, offset):
    """Of the uses that a call touched for sure, those whose card still has the edge that lay beside it."""
    faults = []
    for use in made:
        page = next(p for p, kind in KINDS.items() if kind == use["kind"])
        for edge, after in (("start", base.AFTER_CALL_MS), ("end", base.NEAR_CALL_MS)):
            if not any(rung - base.NEAR_CALL_MS + base.SURE_MS <= use[edge] <= over + after - base.SURE_MS for rung, over in calls):
                continue
            for card in pages[page]:
                # Its own minute on a card that names it, in one that no other use of the fixture's has too.
                if card[edge] == of_day(use[edge], offset) and use["pkg"] in card["first"] \
                        and not any(o is not use and o["kind"] == use["kind"] and of_day(o[edge], offset) == card[edge] for o in made):
                    faults.append(f"{use['case']}: an hour after the call its card still has the {edge} beside it: {card['heading']}")
    return faults


def hidden(use, calls, taken):
    """Whether a page younger than six hours may leave a use out: one with an edge in a call or beside it, the call's hour being over."""
    beside = (("start", base.AFTER_CALL_MS), ("end", base.NEAR_CALL_MS))
    return any(taken - over >= 3_600_000 - base.SURE_MS and any(
        rung - base.NEAR_CALL_MS - base.SURE_MS <= use[edge] <= over + after + base.SURE_MS for edge, after in beside) for rung, over in calls)


def kept_faults(lines):
    """The made-up day (SensorSpike.kt, `sensor-made-day`): its three uses, its record's two groups, and what ran as it ended."""
    want = (
        "During phone calls, or close to one", "2 uses during phone calls, 18 min in all.", "Outside phone calls: up to 1 h 0 min.",
        "org.visadahyu.datapavan.made.recorder", "It was the phone's assistant.", "org.visadahyu.datapavan.made.assistant", ACTIVE_TOO,
        "Still in use when the day ended", "It went on after midnight.", "It began before midnight.",
        "Android gave the app silence all that time, so this recording has no sound, unless it has some from a phone call.", "As it began, or later in it:",
    )
    faults = [f"kept: it does not say \"{x}\"" for x in want if x not in lines]
    at = [lines.index(x) for x in ("During phone calls, or close to one", "Still in use when the day ended", "It went on after midnight.") if x in lines]
    if at != sorted(at):
        faults.append("kept: what has no time does not stand above the uses that have one")
    if len(cards(lines)) != 3:
        faults.append(f"kept: {len(cards(lines))} uses with times, the made-up day has 3")
    return faults


def check(product):
    folder = os.path.join(product, "pages")
    offset = 0
    history = os.path.join(product, "history.txt")
    if os.path.exists(history):
        with open(history, encoding="utf-8", errors="replace") as f:
            offset = next((int(base.fields(line).get("offset_ms", 0)) for line in f if line.startswith("sensor-history open")), 0)
    made, calls, results = fixture_uses(product), calls_of(product), []

    def screens(stage):
        """Each screen of a stage, whole; and what of it could not be read."""
        found, faults = {}, []
        for screen in ("now", "microphone", "cameras", "history"):
            at = os.path.join(folder, stage, screen)
            if not os.path.isdir(at):
                continue
            lines, gaps = joined([texts(os.path.join(at, name)) for name in sorted(os.listdir(at)) if name.endswith(".xml")])
            found[screen] = lines
            if gaps or not lines:
                faults.append(f"{screen} was not read whole: {gaps} gaps, {len(lines)} lines")
        return found, faults

    for stage in ("run", "kept", "left", "hour", "pieces", "outside", "work", "six", "day", "profile"):
        if not os.path.isdir(os.path.join(folder, stage)):
            results.append((stage, ["it is not in the run"]))
            continue
        if stage == "outside":
            at = os.path.join(folder, stage)
            names = ("clean", "through", "tick", "cut", "begun", "seen")
            missing = [x for x in (*names, "marks", "after") if not os.path.exists(os.path.join(at, x + ".txt"))]
            if missing:
                results.append((stage, [f"it was not read whole: no {', '.join(missing)}"]))
                continue
            texts_ = {x: open(os.path.join(at, x + ".txt"), encoding="utf-8", errors="replace").read() for x in names}
            marks = {p[1]: (int(p[2]), int(p[4])) for p in map(str.split, open(os.path.join(at, "marks.txt"), encoding="utf-8")) if len(p) == 5 and p[0] == "call"}
            results.append((stage, outside_faults(texts_, marks, read_dump(os.path.join(at, "after.txt"))[3])))
            continue
        found, faults = screens(stage)
        if stage == "left":
            results.append((stage, faults + left_faults(found.get("history", []))))
            continue
        if stage == "kept":
            results.append((stage, faults + kept_faults(found.get("microphone", []))))
            continue
        before, after = (read_dump(os.path.join(folder, stage, name)) for name in ("before.txt", "after.txt"))
        if after[0] is None or before[0] is None:
            results.append((stage, faults + ["the product's log gave no dump beside it"]))
            continue
        if not same_uses(before[1], after[1]):
            faults.append("a use began or ended while the pages were read: the stage shows nothing")
        pages = {p: cards(found.get(p, [])) for p in KINDS}
        # What the log heard since its clock was set on has that clock's times, and the fixture's log the phone's.
        with open(os.path.join(folder, stage, "ahead.txt"), encoding="utf-8") as f:
            since = offset + int(f.read())
        for page in KINDS:
            faults += page_faults(page, found.get(page, []), after, offset)
        faults += now_faults(found.get("now", []), after, {c[0] for u in after[1] for c in u["cands"]})
        if stage == "run":
            # What Android listed nowhere is criterion 1's to judge: here a use of the fixture's that Android told the log of.
            # Once a call's hour is over the log's uses are to say otherwise.
            if all(int(after[0]["taken"]) - over < 3_600_000 - base.SURE_MS for _, over in calls):
                faults += log_faults(after)
            faults += fixture_faults(pages, made, offset, lambda use: not hidden(use, calls, int(after[0]["taken"])) and any(
                p["kind"] == use["kind"] and p["start"] - base.TOLERANCE_MS <= use["start"] <= (p["end"] or FOREVER) + base.TOLERANCE_MS for p in after[3]))
            if not made or not any(pages.values()):
                faults.append("the run made no use, or the pages have none: it shows nothing")
        if stage == "pieces":
            faults += pieces_faults(pages["microphone"], fixture_uses(product, "-pieces"), since)
        if stage == "work":
            faults += work_faults(pages["microphone"], found.get("microphone", []), fixture_uses(product, "-work"), since)
        if stage in ("hour", "six"):
            faults += dated(pages, made, calls, offset)
            if not calls:
                faults.append("the run had no call: it shows nothing")
        if stage == "six" and calls and not after[2]:
            faults.append("the log has no use without its times, though the run had calls")
        if stage == "day" and any(pages.values()):
            faults.append(f"a day on, {sum(map(len, pages.values()))} uses are left")
        if stage == "profile":
            on = next((int(line.split()[1]) for line in open(os.path.join(folder, stage, "marks.txt"), encoding="utf-8") if line.startswith("screen-on ")), None)
            mine = pages["microphone"]
            if len(mine) != 1 or mine[0]["what"] != "already-running" or on is None or apart(mine[0]["start"], of_day(on, since)) > 1:
                faults.append(f"after the screen-on the page is to hold the one recording that runs, from then: {[c['heading'] for c in mine]}")
            if not any(x.startswith("Only what was in use since the screen came on shows here.") for x in found.get("microphone", [])):
                faults.append("the page does not say that it holds this screen-on session alone")
        results.append((stage, faults))
    for stage, faults in results:
        print(f"{'FAIL' if faults else 'PASS'} 7 the screen, {stage}" + (f": {' | '.join(faults[:4])}" + (f" | and {len(faults) - 4} more" if len(faults) > 4 else "") if faults else ""))
    return 3 if any(faults for _, faults in results) else 0


def self_test():
    offset, minute = 0, 60_000
    ten = 10 * 60 * minute
    fix = base.FIX

    def use(n, start, end, kind="mic", cands=f"{fix}/fgs-typed/granted/1;com.example.keys/keyboard/granted/6", **more):
        return dict({"n": str(n), "kind": kind, "sensor": "MIC" if kind == "mic" else "0", "start": start, "end": end, "started_by": "SENSOR", "running": "false",
                     "pieces": "1", "during": "NO", "screen_start": "on", "screen_end": "on", "lock_start": "unlocked",
                     "silence": "NEVER" if kind == "mic" else "-", "cands": base.parse_candidates(cands)}, **more)

    def time(ms):
        hour, rest = divmod(of_day(ms, 0), 60)
        return f"{(hour - 1) % 12 + 1}:{rest:02} {'P' if hour >= 12 else 'A'}M"

    def page(which, uses, beside=(), held=3 * 3_600_000):
        lines = [TITLES[which], SAFETY[0] + " More.", SAFETY[1] + ". More.", "Back to Now", "Android's own list ...", "Today"]
        lines += [LEAVES] if held < 6 * 3_600_000 else []
        for u in reversed([u for u in uses if u["kind"] == KINDS[which]]):
            lines.append({
                "whole": lambda: f"Today, {time(u['start'])} to {time(u['end'])} (5 min)", "running": lambda: f"Since {time(u['start'])}, still in use",
                "already": lambda: f"In use already at {time(u['start'])}, until {time(u['end'])}", "from": lambda: f"From {time(u['start'])}. It ended during a phone call or close to one.",
                "already-running": lambda: f"In use already at {time(u['start'])}, and still in use", "until": lambda: f"Until {time(u['end'])}. It began during a phone call or close to one.",
                "running-since-call": lambda: "In use now. It began during a phone call or close to one."}[expected_heading(u)]())
            lines += [f"{u['pieces']} recordings, one after another. Datapavan shows them as one use."] if u["pieces"] != "1" else []
            lines += [k for k, v in DURING.items() if v == u["during"]]
            lines += {"THROUGHOUT": ["Android gave the app silence all that time, so this recording has no sound."], "PARTLY": ["Android gave the app silence for 1 min of that time."]}.get(u["silence"], [])
            first, second = groups(u["cands"])
            lines += [x for x in (screen_line(u),) if x]
            lines += ["Datapavan cannot tell which app it was. This app was active then."] + [x for x in (moment_line(u),) if x] + ["It was installed later."] + ["An app · " + x for x in first]
            lines += (["It can also be one of these. They can use it at any time."] + second) if second else []
        if beside:
            lines.append(BESIDE)
            for one in beside:
                first, second = groups(one["cands"])
                lines += first + (["These can use it at any time.", ACTIVE_TOO] + second if second else [])
        elif not any(u["kind"] == KINDS[which] for u in uses):
            lines.append(MEANS)
        return lines + [LIMITS, "The app is inferred."]
    now = {"held_ms": str(3 * 3_600_000), "microphone": "NO", "cameras": "NO"}
    uses = [use(1, ten, ten + 5 * minute), use(2, ten, ten + minute, "camera"), use(3, ten + 60 * minute, ten + 70 * minute, pieces="4", during="PARTLY", silence="PARTLY"),
            use(4, None, ten + 200 * minute), use(5, ten + 205 * minute, None, running="true", started_by="LOG", silence="THROUGHOUT")]
    pieces = [{"kind": u["kind"], "sensor": u["sensor"], "start": u["start"] or ten + 190 * minute, "end": u["end"]} for u in uses]
    dump = (now, uses, [], pieces)
    lines = page("microphone", uses)
    assert page_faults("microphone", lines, dump, offset) == [], page_faults("microphone", lines, dump, offset)
    assert page_faults("cameras", page("cameras", uses), dump, offset) == []
    assert cards(["Today, 10:00 AM to 10:05 AM (5 min)", "com.a.b · x · c.d", "e.f"])[0]["first"] == ["c.d", "e.f"]
    assert [c["what"] for c in cards(lines)] == ["already-running", "until", "whole", "whole"]
    assert cards(lines)[2]["start"] == 11 * 60 and cards(["Yesterday, 23:50 to today, 00:20 (30 min)"])[0]["end"] == 20

    def one_fault(changed, word, kind="microphone", of=dump):
        faults = page_faults(kind, changed, of, offset)
        assert any(word in f for f in faults), (word, faults)
    one_fault([x for x in lines if not x.startswith(SAFETY[0])], "safety words")
    one_fault([lines[0], "Back to Now"] + lines[1:], "safety words")
    one_fault([x for x in lines if "PM to" not in x and "AM to 10:05" not in x], "cards")
    one_fault([x.replace("10:05 AM", "10:06 AM") for x in lines], "its end")
    one_fault([x.replace("still in use", "until 2:00 PM").replace(", and until", ", until") for x in lines], "is \"already\"")
    one_fault([x for x in lines if x not in DURING], "during")
    one_fault([x for x in lines if "recordings, one after" not in x], "pieces")
    one_fault([x for x in lines if "silence for" not in x], "silence")
    one_fault([x for x in lines if not x.endswith(fix)], "active then")
    one_fault([x for x in lines if x != "com.example.keys"], "at any time")
    one_fault([x for x in lines if not x.startswith(SECOND)], "active then")
    one_fault([x for x in lines if x != LEAVES], "leaves such uses out")
    one_fault(lines + ["Inferred: probably one of these apps"], "how likely")
    one_fault([x.replace("The screen was on when it began.", "The screen was off when it began.") for x in lines], "the log 'The screen was on when it began.'")
    one_fault([x.replace("As it began, or later in it:", "As it began:") for x in lines], "or later in it:'")
    one_fault([x if "first saw" not in x else "As it began:" for x in lines], "first saw it")
    locked, off = use(1, ten, ten + minute, lock_start="locked"), use(1, ten, ten + minute, screen_start="off", screen_end="off")
    assert screen_line(locked).endswith("locked when it began.") and screen_line(off).endswith("when it ended.") and screen_line(dict(locked, started_by="LOG")) is None
    assert moment_line(use(1, ten, None, cands="com.example.keys/keyboard/granted/6")) is None

    # The log's uses beside the pieces that Android told of.
    assert log_faults(dump) == [], log_faults(dump)
    assert "in no use" in log_faults((now, uses[:1] + uses[2:], [], pieces))[0]
    assert "before its first piece" in log_faults((now, [dict(uses[0], start=ten - 5 * minute)] + uses[1:], [], pieces))[0]
    assert "after its last piece" in log_faults((now, [dict(uses[0], end=ten + 9 * minute)] + uses[1:], [], pieces))[0]
    assert "has no piece" in log_faults((now, uses, [], [p for p in pieces if p["kind"] == "mic"]))[0]
    assert "s apart" in log_faults((now, [dict(uses[0], end=uses[2]["end"])], [], [pieces[0], pieces[2]]))[0]
    assert same_uses(uses, [dict(u, start=u["start"] and u["start"] + 1) for u in uses])
    assert not same_uses(uses, uses[:-1]) and not same_uses(uses, [dict(uses[0], end=ten + 7 * minute)] + uses[1:]) and not same_uses([uses[4]], [dict(uses[4], running="false")])

    beside = [{"kind": "mic", "cands": base.parse_candidates(f"{fix}//granted/0;com.example.keys/keyboard/granted/6")}]
    six = dict(now, held_ms=str(7 * 3_600_000))
    block = page("microphone", uses, beside, held=7 * 3_600_000)
    assert page_faults("microphone", block, (six, uses, beside, pieces), offset) == []
    one_fault(lines, "without times are not there", of=(now, uses, beside, pieces))
    one_fault([x for x in block if x != ACTIVE_TOO], "active too", of=(six, uses, beside, pieces))
    one_fault(block[:block.index(BESIDE) + 1] + block[block.index(BESIDE) + 2:], "not named among", of=(six, uses, beside, pieces))
    empty = page("microphone", [])
    assert page_faults("microphone", empty, (now, [], [], []), offset) == []
    one_fault([x for x in empty if x != MEANS], "does not mean", of=(now, [], [], []))

    # "Now": its numbers, and no app.
    section = ["Now", "Microphone and cameras", "Microphone", "4 uses since 10:00 AM.", "Cameras", "1 use since 10:00 AM.", "Show traffic of", fix]
    assert now_faults(section, dump, {fix}) == [], now_faults(section, dump, {fix})
    for changed, word in ((section[:3] + ["3 uses since 10:00 AM."] + section[4:], "3 uses"), (section[:4] + [fix] + section[4:], "names"), (["Now"], "no section"),
                          (section[:3] + ["In use now."] + section[3:], "is not in use")):
        assert any(word in f for f in now_faults(changed, dump, {fix})), word

    # The fixture's own log.
    made = [{"kind": "mic", "pkg": fix, "case": "a", "start": ten + 1_000, "end": ten + 4 * minute, "silent": False},
            {"kind": "camera", "pkg": fix, "case": "b", "start": ten, "end": ten + minute, "silent": False}]
    pages = {"microphone": cards(lines), "cameras": cards(page("cameras", uses))}
    assert fixture_faults(pages, made, offset) == []
    assert "on no card" in fixture_faults(pages, [dict(made[1], start=ten + 300 * minute, end=ten + 301 * minute)], offset)[0]
    assert "does not name it" in fixture_faults(pages, [dict(made[1], pkg="org.visadahyu.lab.other")], offset)[0]
    alone = {"microphone": [c for c in pages["microphone"] if c["what"] == "whole"][-1:], "cameras": []}
    assert "gave it silence" in fixture_faults(alone, [dict(made[0], silent=True)], offset)[0]
    alone["microphone"][0]["silence"] = "THROUGHOUT"
    assert "it had sound" in fixture_faults(alone, made[:1], offset)[0]
    assert fixture_faults({"microphone": [], "cameras": []}, made, offset, logged=lambda use: False) == []

    # An hour after a call: an edge beside it is on no card.
    call = [(ten + 59 * minute, ten + 65 * minute)]
    touched = [dict(made[0], start=ten + 60 * minute, end=ten + 70 * minute)]
    assert "still has the start" in dated(pages, touched, call, offset)[0]
    assert dated(pages, touched, [(ten + 100 * minute, ten + 101 * minute)], offset) == []
    assert hidden(touched[0], call, ten + 126 * minute) and not hidden(touched[0], call, ten + 120 * minute) and not hidden(made[0], call, ten + 126 * minute)
    assert dated({"microphone": cards(page("microphone", [use(3, None, ten + 70 * minute)])), "cameras": []}, touched, call, offset) == []

    # A recorder in pieces, another profile's recording, and an app left out.
    many = [{"kind": "mic", "pkg": fix, "case": "pieces", "start": ten + i * 1_200, "end": ten + i * 1_200 + 1_000, "silent": False} for i in range(90)]
    whole = cards(page("microphone", [use(1, many[0]["start"], many[-1]["end"], pieces="90")]))
    assert pieces_faults(whole, many, offset) == [], pieces_faults(whole, many, offset)
    assert "shows nothing" in pieces_faults(whole, many[:5], offset)[0]
    assert "on 2 cards" in pieces_faults(whole * 2, many, offset)[0]
    assert "on 0 cards" in pieces_faults(cards(page("microphone", [use(i, u["start"], u["end"]) for i, u in enumerate(many)])), many, offset)[0]
    assert "says 30" in pieces_faults([dict(whole[0], pieces=30)], many, offset)[0]
    assert "not from its first" in pieces_faults([dict(whole[0], start=whole[0]["start"] - 30)], many, offset)[0]
    other = cards(page("microphone", [use(1, ten, ten + minute, cands="com.example.keys/keyboard/granted/6")]))
    assert work_faults(other, [WORK], made[:1], offset) == []
    assert "names this user's" in work_faults(cards(page("microphone", [use(1, ten, ten + minute)])), [WORK], made[:1], offset)[0]
    assert "on no card" in work_faults([], [WORK], made[:1], offset)[0] and "never in the lists" in work_faults(other, [], made[:1], offset)[0]
    assert "shows nothing" in work_faults(other, [WORK], [], offset)[0]

    # Outside the app: the summary and the notice after three recordings around a call, as Android 15 and Android 10 list them.
    def listed(ident, *lines, flags="LOCAL_ONLY|ONLY_ALERT_ONCE", more=""):
        return (f"    NotificationRecord(0x0a: pkg=org.visadahyu.datapavan.advanced user=UserHandle{{0}} id={ident} tag=null importance=2 key=0|a|{ident}|null|1: Notification(channel=c "
                f"flags={flags} color=0x00000000 category=status vis=SECRET))\n      flags={flags}\n      extras={{\n        android.title=null\n        android.text=String ({lines[0]})\n"
                + "        android.bigText=String (" + "\n".join(lines) + f")\n        android.showWhen=Boolean (false)\n      }}\n{more}")
    traffic, event = "In the last 10 minutes, no app you were not using sent data.", "1 event to look at. Tap to see it."
    night = "Before you last unlocked the phone, its screen was off for 2 min. In that time the microphone was in use for up to 2 min."
    good = {"clean": listed(SUMMARY, traffic), "seen": listed(SUMMARY, traffic)}
    good.update({x: listed(SUMMARY, night, CALLS, traffic) + listed(NOTICE, event, flags="0x108") for x in ("through", "tick")})
    good.update({x: listed(SUMMARY, traffic) + listed(NOTICE, event) for x in ("cut", "begun")})
    marks = {"through": (100_000, 120_000), "cut": (400_000, 418_000), "begun": (500_000, 523_000)}
    heard = [{"use": u, "kind": "mic", "start": s, "end": e} for u, s, e in (("1", 80_000, 100_000), ("1", 100_000, 120_000), ("1", 120_000, 151_000), ("2", 385_000, 410_000), ("3", 510_000, 527_000))]
    assert outside_faults(good, marks, heard) == [], outside_faults(good, marks, heard)
    assert notices(good["through"])[SUMMARY]["text"] == [night, CALLS, traffic]
    long = night.replace("for 2 min.", "for 8 h 5 min.", 1).replace("up to 2 min", "up to 5 min")
    assert outside_faults(dict(good, **{x: listed(SUMMARY, long, CALLS) + listed(NOTICE, event) for x in ("through", "tick")}), marks, heard) == [], "without the traffic's sentence"
    for name, changed, word in (
        ("through", listed(SUMMARY, traffic) + listed(NOTICE, event), "says nothing of the microphone"),
        ("through", good["through"].replace("up to 2 min", "up to 1 min"), "up to 5 min"),
        ("through", good["through"].replace(CALLS + "\n", ""), "sentence on phone calls"),
        ("tick", good["tick"].replace("up to 2 min", "up to 1 min"), "a minute later"),
        ("cut", good["through"], "cut: the summary tells of it"),
        ("begun", listed(SUMMARY, "Before you last unlocked the phone, its screen was off for 1 min. In that time a camera was in use for up to 1 min.", CALLS) + listed(NOTICE, event), "begun: the summary tells of it"),
        ("cut", good["cut"].replace(event, "2 events to look at. Tap to see them."), "cut: the notice"),
        ("clean", good["clean"] + listed(NOTICE, event), "clean: the notice"),
        ("seen", good["seen"] + listed(NOTICE, event), "seen: the notice"),
        ("through", listed(SUMMARY, night, CALLS, traffic), "through: the notice"),
        ("cut", good["cut"].replace("LOCAL_ONLY|", ""), "is not of low importance"),
        ("tick", good["tick"].replace("0x108", "0x8"), "is not of low importance"),
        ("cut", good["cut"].replace("importance=2", "importance=3"), "is not of low importance"),
        ("begun", good["begun"].replace("vis=SECRET", "vis=PRIVATE"), "is not of low importance"),
        ("begun", good["begun"].replace(event, f"{fix} used the microphone."), "names an app"),
    ):
        faults = outside_faults(dict(good, **{name: changed}), marks, heard)
        assert any(word in f for f in faults), (word, faults)
    for i, case in enumerate(("through", "cut", "begun")):
        assert outside_faults(good, marks, [h for h in heard if h["use"] != str(i + 1)])[0].startswith(f"{case}: no recording lay to its call")
    assert "through: no recording" in outside_faults(good, dict(marks, through=(100_000, 105_000)), heard)[0], "a call too short to change the step"

    left = ["History: Sensor fixture", "This app is left out of Datapavan's VPN. While it is, its connections do not show here, whatever it sends.", "No connections on this day."]
    assert left_faults(left) == [] and left_faults(left[:2]) == [] and left_faults(left[2:]) and left_faults([left[0], left[2], left[1]])

    # A run's files as run.sh and ProductDump.kt leave them, whole: the log's clock an hour on, and the other stages missing.
    with tempfile.TemporaryDirectory() as folder:
        def put(name, *lines):
            path = os.path.join(folder, name)
            os.makedirs(os.path.dirname(path), exist_ok=True)
            with open(path, "w", encoding="utf-8") as f:
                f.write("\n".join(lines) + "\n")

        def summary():
            said = io.StringIO()
            with contextlib.redirect_stdout(said):
                assert check(folder) == 3
            return dict((line.split(",", 1)[1].split(":")[0].strip(), line) for line in said.getvalue().splitlines())
        hour, end = 3_600_000, ten + 10 * 120 * 1_000
        put("run.txt", "run r1", "phone-call gsm-span 100000 105000 110000")
        put("fixture.log", f" {ten // 1000}.000 I SensorFixture: fixture run=r1 case=a pkg={fix} kind=mic session=17 start={ten} started={ten} end={end} silenced={ten}:false result=ok",
            f" {ten // 1000}.001 I SensorFixture: fixture run=r1-pieces case=pieces pkg={fix} kind=mic result=error")
        for stage, ahead in (("run", 0), ("pieces", hour)):
            shown = use(1, ten + ahead, end + ahead, cands=f"{fix}/fgs-typed/granted/1")
            for which in ("before", "after"):
                put(f"pages/{stage}/{which}.txt", f"sensor-session n=1 kind=mic key=17 source=MIC start={ten + ahead} end={end + ahead} silenced={ten}:false during_call=false use=1",
                    f"sensor-now taken={end + ahead} since={ten - hour} held_ms={2 * hour} microphone=NO cameras=NO dropped=0",
                    f"sensor-use n=1 kind=mic sensor=MIC start={ten + ahead} started_by=SENSOR screen_start=on lock_start=unlocked end={end + ahead} ended_by=SENSOR screen_end=on "
                    f"lock_end=unlocked running=false pieces=1 during=NO silence=NEVER silenced_ms=0 said=ONE_OF_THESE more=0 candidates={fix}/fgs-typed/granted/1")
            put(f"pages/{stage}/ahead.txt", str(ahead))
            screens = {"now": section[:3] + ["1 use since 9:00 AM.", "Cameras", "No use since 9:00 AM shows here.", "Show traffic of"], "microphone": page("microphone", [shown]), "cameras": page("cameras", [])}
            for screen, lines in screens.items():
                put(f"pages/{stage}/{screen}/000.xml", "<hierarchy>" + "".join(f'<node package="org.visadahyu.datapavan.advanced" text="{x}"/>' for x in lines) + "</hierarchy>")
        said = summary()
        assert said["run"].startswith("PASS"), said["run"]
        assert "not in the run" in said["hour"] and said["pieces"].startswith("FAIL") and "made 0" in said["pieces"] and "more" not in said["pieces"], said["pieces"]
        put("pages/run/after.txt", *(x for x in open(os.path.join(folder, "pages/run/after.txt"), encoding="utf-8").read().splitlines() if not x.startswith("sensor-use ")))
        assert "in no use of the log's" in summary()["run"] or "began or ended" in summary()["run"]

    # A screen read in parts, and one that was not.
    assert joined([["a", "b", "c"], ["b", "c", "d"], ["d", "e"]]) == (["a", "b", "c", "d", "e"], 0)
    assert joined([["a", "b"], ["c"]])[1] == 1
    # Two cards that say the same, "x y", stand one after the other: the last dump is no repetition of the lines before it.
    assert joined([["a", "x", "y"], ["y", "x"], ["x", "y", "x", "y", "b"]]) == (["a", "x", "y", "x", "y", "x", "y", "b"], 0)
    assert joined([["a", "x", "y", "x"], ["y", "x", "y"], ["x", "y", "b"]]) == (["a", "x", "y", "x", "y", "b"], 0)
    assert joined([["a", "b"], ["a", "b"]]) == (["a", "b"], 0), "the list's end, dumped twice"
    with tempfile.TemporaryDirectory() as folder:
        at = os.path.join(folder, "00.xml")
        with open(at, "w", encoding="utf-8") as f:
            f.write('<hierarchy><node package="com.android.systemui" text="9:41"/><node package="org.visadahyu.datapavan.advanced" text="Since \u206810:05\u202fAM\u2069, still in use" '
                    'content-desc="Today. Since"/><node package="org.visadahyu.datapavan.advanced" content-desc="1 new use is not shown yet."/></hierarchy>')
        assert texts(at) == ["Since 10:05 AM, still in use", "1 new use is not shown yet."]
        with open(at, "w", encoding="utf-8") as f:
            f.write('<hierarchy><node resource-id="sensor-app" bounds="[0,100][200,220]"><node text="a.b"/></node><node resource-id="sensor-app" bounds="[0,220][200,340]">'
                    '<node text="\u2068C · D\u2069 · \u2066c.d\u2069"/></node><node resource-id="sensor-app" bounds="[0,340][200,350]"><node text="e.f"/></node></hierarchy>')
        assert (app_at(at, "c.d"), app_at(at, "e.f"), app_at(at, "x.y")) == ("100 280", "", "")
    day = ["The microphone on Dec 21, 2026", BESIDE, "2 uses during phone calls, 18 min in all.", "Outside phone calls: up to 1 h 0 min.", "org.visadahyu.datapavan.made.recorder",
           "These could use the microphone at any time that day.", ACTIVE_TOO, "It was the phone's assistant.", "org.visadahyu.datapavan.made.assistant",
           "Still in use when the day ended", "Dec 21, 2026, 11:00 PM to 12:00 AM (1 h 0 min)", "It went on after midnight.", "Dec 21, 2026, 10:00 AM to 10:20 AM (20 min)",
           "Android gave the app silence all that time, so this recording has no sound, unless it has some from a phone call.", "As it began, or later in it:",
           "Dec 21, 2026, 12:00 AM to 1:00 AM (1 h 0 min)", "It began before midnight."]
    assert kept_faults(day) == [], kept_faults(day)
    for i in (1, 2, 4, 6, 7, 9, 10, 11, 13, 14):
        assert kept_faults(day[:i] + day[i + 1:]), day[i]
    print("check_pages: the check of the screen finds each of its faults on made-up pages")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("product", nargs="?")
    parser.add_argument("--self-test", action="store_true")
    parser.add_argument("--app-at", nargs=2, metavar=("DUMP", "PACKAGE"))
    args = parser.parse_args()
    if args.app_at:
        print(app_at(*args.app_at))
        return 0
    if args.self_test:
        self_test()
        return 0
    if not args.product or not os.path.isdir(os.path.join(args.product, "pages")):
        print("no pages in the run", file=sys.stderr)
        return 2
    return check(args.product)


if __name__ == "__main__":
    sys.exit(main())
