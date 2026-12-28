#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""BH3's build: whose each use was by Android's own record, as the product's sensor log tells it (ADR 0060, decision 4).

    lab/sensor-log/check_record.py --cases emulator|phone    the cases run.sh --record runs, one per line
    lab/sensor-log/check_record.py OUT                       checks the run in OUT, writes its table
    lab/sensor-log/check_record.py --matrix [VERSION|all]    the versions .github/workflows/record-check.yml runs, as its matrix; those a
                                                             pushed commit's message, on stdin, names in a line "Record-check-versions: 10, 12"
    lab/sensor-log/check_record.py --keep OUT NAME           the run's events as one small file, which the JVM tests replay (KeptRunsTest)
    lab/sensor-log/check_record.py --text-at DUMP.xml TEXT   where a screen's dump shows this text, if it does (run.sh)
    lab/sensor-log/check_record.py --self-test

What is held to what: the product's own dumps (`sensor-use`: ProductDump.kt), to the fixtures' own lines, which say who used the microphone or a
camera, from when to when, and whether Android gave it silence. Nothing here reads Android's record, so that a wrong reader and a wrong rule
cannot agree with each other. Beside the fixtures' log a run holds, in product/: `ungranted.txt` and `granted.txt`, `profile.txt`,
`record.txt` (the sessions with the mode on), `later.txt` (the same log, its clock set on by more than an hour) and `revoked.txt`.

  1. nothing is read without the grant, nothing before the yes, and nothing after the grant was taken back; and the yes goes with the grant;
  2. a use that one app alone made is told as that app's (ALONE), on every version. A recorder in pieces too: that the next piece has begun as the
     record is read, some hundredths of a second after the last one's end, is no reason to lose its name, and "for a part" would hang on chance;
  3. no use is told as another app's alone, nor as beside an app that did not use the sensor within a second of it. A recording is found by its own
     number (`sensor-session key=`), not by its times: two at once are else taken for each other. And on Android 10, whose list leaves out a recording
     that begins while another runs, no card stands for one app alone over a recording that it does not know of. The cards are gone through too: none
     names a fixture for a time in which that did not use the sensor, nor alone where no fixture made the use;
  4. from Android 12 a use that Android gave silence throughout names no app: by Android's own list, which says it at once, while the fixture first looks a
     tenth of a second after its start. One that had sound for its first moment is its app's, and one silent piece of a use takes no name from the others;
  5. a camera that never streams names no app from Android 12 on;
  6. the second fixture's copy in the work profile is named in no answer;
  7. an hour after the calls each use that has its times is told as before, or not settled;
  8. each card of the pages "Microphone" and "Cameras" says what the log holds of the record, names those apps and no other in that place,
     and then has the log's own list (product/pages/record);
  9. the first fixture's own page tells its last use of the microphone, from Android 12 on with its time, and in Advanced on 10 and 11 with
     the day alone; and the page about the record says that it is on (product/pages/app and guide).

It writes `record-check.tsv`, one row per use, and `record-summary.txt`, which names what an emulator could not ask (NOT ASKED); exits 0 when every expectation of the run's cases is met, 3 when one is
not or was not measured, 2 when files are missing.
"""
import argparse
import csv
import importlib.util
import json
import os
import re
import sys
import tempfile

sys.dont_write_bytecode = True
_spec = importlib.util.spec_from_file_location("sensor_check", os.path.join(os.path.dirname(os.path.abspath(__file__)), "check.py"))
base = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(base)
_spec = importlib.util.spec_from_file_location("sensor_pages", os.path.join(os.path.dirname(os.path.abspath(__file__)), "check_pages.py"))
pages = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(pages)

FIX, FIX2, NEAR_MS = base.FIX, base.FIX2, base.TOLERANCE_MS
SOUND_ONLY = 31  # Android 12: the record holds a recording only while it has sound, a camera only while it streams.
BOTH, EMULATOR = "emulator phone", "emulator"
CLOCKS_MS = 50  # The log works out a time from two clocks as it is asked for it, so that one moment is told a few ms apart.

# In run.sh's order: name, devices, the uses it makes by app and sensor, what it shows.
CASES = [
    # The Google app's own listening is a use of the microphone on Android 10: with it no use there is one app's alone.
    ("hotword-off", EMULATOR, [], "the Google app disabled, for the run"),
    ("rec-ungranted", BOTH, [(FIX, "mic")], "a recording before the grant"),
    ("rec-granted", BOTH, [(FIX, "mic")], "one after the grant and before the yes"),
    ("rec-yes", BOTH, [], "the yes"),
    ("act-mic", BOTH, [(FIX, "mic")], "a recording in an activity"),
    ("act-camera", BOTH, [(FIX, "camera")], "a camera in an activity"),
    ("act-mic-camera", BOTH, [(FIX, "mic"), (FIX, "camera")], "both at once"),
    ("act-mic-screenoff", BOTH, [(FIX, "mic")], "a recording in an activity when the screen goes off"),
    ("fgs-mic-on", BOTH, [(FIX, "mic")], "a foreground service's recording, screen on"),
    ("fgs-camera-on", BOTH, [(FIX, "camera")], "a foreground service's camera, screen on"),
    ("fgs-mic-off", BOTH, [(FIX, "mic")], "a foreground service's recording, screen off"),
    ("rec-short", BOTH, [(FIX, "mic")], "a recording of less than a second"),
    ("rec-pieces", BOTH, [(FIX, "mic")] * 5, "a recorder in five pieces"),
    ("two-mic-on", BOTH, [(FIX, "mic"), (FIX2, "mic")], "two apps record at once, one in front"),
    ("two-mic-off", BOTH, [(FIX, "mic"), (FIX2, "mic")], "two apps' services record at once, screen off"),
    ("two-cam-mic", BOTH, [(FIX, "camera"), (FIX2, "mic")], "one app's camera in front, another's recording"),
    ("rec-at-once", BOTH, [(FIX, "mic"), (FIX2, "mic")], "two apps' recordings begun within a tenth of a second"),
    ("own-two-mics", BOTH, [(FIX, "mic"), (FIX, "mic")], "one app's two recordings, the first ending while the second runs"),
    ("own-two-mics-beside", BOTH, [(FIX, "mic"), (FIX, "mic"), (FIX2, "mic")], "the same beside the other app's use of 0.4 s"),
    ("two-cams", BOTH, [(FIX, "camera"), (FIX2, "camera")], "a camera opened while the other app already streams from the other one"),
    ("rec-cam-idle", BOTH, [(FIX, "camera"), (FIX2, "camera")], "a camera held open and idle at its end, the other app's streaming"),
    ("rec-cam-silent", BOTH, [(FIX, "camera"), (FIX2, "camera")], "a camera that never streams, the other app's streaming"),
    ("rec-cam-alone", BOTH, [(FIX, "camera")], "a camera that never streams, alone"),
    ("rec-own-cams", BOTH, [(FIX, "camera"), (FIX, "camera")], "one app's two cameras at once"),
    ("mic-masked", BOTH, [(FIX, "mic")], "a recording beside an app that says it uses the microphone and does not"),
    ("rec-profile", EMULATOR, [(FIX2, "mic")], "a recording in a work profile, and one of it beside the first fixture's"),
    ("gsm-call-mic", EMULATOR, [(FIX, "mic")], "a recording during the phone's own call"),
    ("gsm-span", EMULATOR, [(FIX, "mic")], "a recording that runs on both sides of a call"),
    ("gsm-pieces", EMULATOR, [(FIX, "mic")] * 12, "a recorder in pieces, some of them in a call"),
    ("rec-pages", EMULATOR, [], "the pages, with the record on"),
    ("rec-later", EMULATOR, [], "the same log more than an hour later"),
    ("rec-revoked", BOTH, [(FIX, "mic")], "a recording after the grant was taken back"),
]
USES = {name: uses for name, _, uses, _ in CASES} | {"rec-profile-beside": [(FIX, "mic"), (FIX2, "mic")]}
# One app alone used that sensor then: it is named, whatever the version.
ALONE = {"act-mic", "act-camera", "act-mic-camera", "act-mic-screenoff", "fgs-mic-on", "fgs-camera-on", "fgs-mic-off", "rec-short", "rec-pieces", "two-cam-mic"}
PROFILE = {"rec-profile", "rec-profile-beside"}
# Two apps' cameras at once, which no emulator's Android lets be: the app behind is refused (run 51979513584, each version). There what the case is for is not
# asked, and the summary says so; only a phone whose cameras can run together asks it. The Galaxy A40's cannot, not even one app's two (2026-12-28):
# there Android says "too many cameras in use" (error-2), and that word alone is taken for it.
TWO_CAMERAS = {"rec-cam-idle", "rec-cam-silent"}
OWN_CAMERAS = {"rec-own-cams"}
# Which dump tells of a case's uses: the others are in record.txt.
DUMP = {"rec-ungranted": "ungranted.txt", "rec-granted": "granted.txt", "rec-revoked": "revoked.txt", "rec-profile": "profile.txt", "rec-profile-beside": "profile.txt"}
UNREAD = {"rec-ungranted", "rec-granted", "rec-revoked"}
NOT_RUN = {"17"}

# How a card's sentence on the record begins, by the log's answer (network/src/main/res/values/strings.xml), and what follows it.
SAID = {
    "ONE": "As Android recorded it, this app ", "PART": "As Android recorded it, this app was the one for a part of this use.",
    "SEVERAL": "Android's record does not settle which app it was. It has these apps using ", "BESIDE": "Android's record has this app using ",
    "SILENT": "Android gave this recording silence, so its record cannot tell whose it was.", "UNSETTLED": "Android's record does not settle which app it was.",
}
WAITS, OWN, CANNOT = "Android's record may name the app once this use is over.", "Datapavan's own list, made without that record", "Datapavan cannot tell which app it was."
GUIDE_ON = "Datapavan shows Android's record on each app's page."
LAST = re.compile(r"Microphone: last use (began|on) (.*), as Android recorded it\.")


def cases_for(kind):
    return [name for name, devices, _, _ in CASES if kind in devices.split()]


def versions(asked, message, table):
    """The workflow's matrix: each version to run with its API level, from the pinned images' table."""
    known = {f[0]: f[1] for f in (line.split("\t") for line in table.splitlines() if line and not line.startswith("#")) if f[0] not in NOT_RUN}
    named = re.search(r"^Record-check-versions: *(.+?) *$", message, re.M)
    wanted = [asked] if asked not in ("", "all") else re.split(r"[ ,]+", named.group(1)) if named and asked != "all" else list(known)
    unknown = [v for v in wanted if v not in known]
    if unknown:
        raise ValueError(f"no such version to run: {', '.join(unknown)} (of {', '.join(known)})")
    return json.dumps([{"android": v, "api": known[v]} for v in known if v in wanted])


def span(use):
    """A use's start and the bounds of its end, as the fixture logged them."""
    def n(key):
        return int(use.get(key) or 0)
    if use["kind"] == "mic":
        return n("started") or n("start"), n("end"), n("stopped") or n("end")
    if n("cut_at") > 0:
        return n("open"), n("cut_at"), max(n("cut_at"), n("closed"))
    return n("open"), n("close"), n("closed") or n("close")


def silent(use):
    """Whether Android gave the fixture's own recording silence at every look."""
    states = [x.split(":", 1)[1] for x in use.get("silenced", "").split("|") if ":" in x]
    return use["kind"] == "mic" and bool(states) and set(states) == {"true"}


class Dump(list):
    """The uses "Now" holds; and beside them each recording and camera as Android told the log of it."""
    def __init__(self):
        super().__init__()
        self.sessions = []


def read_dump(path):
    """The uses "Now" holds, as the product dumped them, or None where the dump is not there or holds no log."""
    if not os.path.exists(path):
        return None
    cards, seen = Dump(), False
    with open(path, encoding="utf-8", errors="replace") as f:
        for line in f:
            seen = seen or line.startswith("sensor-now ")
            if line.startswith("sensor-session "):
                d = base.fields(line.strip())
                cards.sessions.append(d | {"start": int(d["start"]), "end": int(d["end"]) if d["end"].isdigit() else None})
            if line.startswith("sensor-use "):
                d = base.fields(line.strip())
                for key in ("start", "end"):
                    d[key] = int(d[key]) if d.get(key, "-").isdigit() else None
                d["apps"] = [a for a in d.get("record_apps", "-").split(";") if a != "-"]
                cards.append(d)
    return cards if seen else None


def cards_of(cards, use):
    """The cards that hold the fixture's [use]: of its sensor, begun no later than a second after it and over no sooner than a second before."""
    start, end, _ = span(use)
    return [c for c in cards if c["kind"] == use["kind"] and c["start"] is not None and c["start"] <= start + NEAR_MS and
            (c["end"] is None and c.get("running") == "true" or c["end"] is not None and c["end"] >= end - NEAR_MS) and
            (c["kind"] == "mic" or c.get("sensor") == use.get("camera"))]


def best(cards, use):
    """Of the cards that hold it the one nearest to its times: two at once of one sensor each have their own."""
    start, end, _ = span(use)
    return min(cards, key=lambda c: abs(c["start"] - start) + abs((c["end"] or end) - end), default=None)


def listed(dump, use):
    """The parts of the fixture's own recording in the log, by its audio session's number, which Android gives again to later ones."""
    start, _, end = span(use)
    return [s for s in dump.sessions if s["kind"] == "mic" and s["key"] == use.get("session") and s["start"] <= end + NEAR_MS and (s["end"] or s["start"]) >= start - NEAR_MS]


def card_of(dump, use):
    """The card that holds the fixture's [use]: of a recording by what Android told of it, of a camera by its id and times."""
    if use["kind"] == "camera":
        return best(cards_of(dump, use), use)
    parts = listed(dump, use)
    if not parts:
        return None
    start, end = parts[0]["start"], parts[-1]["end"]
    whole = [c for c in dump if c["kind"] == "mic" and c["start"] is not None and c["start"] <= start + CLOCKS_MS and (c["end"] is None or end is not None and c["end"] >= end - CLOCKS_MS)]
    return min(whole, key=lambda c: abs(start - c["start"]) + (abs(c["end"] - end) if c["end"] and end else 0), default=None)


def silent_use(dump, card):
    """Whether Android's list had silence for all of the recordings of a [card], from the first moment to the last."""
    parts = [s for s in dump.sessions if s["kind"] == "mic" and s["start"] >= card["start"] - CLOCKS_MS and
             (card["end"] is None or s["end"] is not None and s["end"] <= card["end"] + CLOCKS_MS)]
    return bool(parts) and all("false" not in s.get("silenced", "false") for s in parts)


def text_at(path, text):
    """Where the middle of [text] is on a dumped screen, or None."""
    for node in pages.ET.parse(path).getroot().iter("node"):
        if (node.get("text") or "").translate(pages.CLEAN) == text:
            x1, y1, x2, y2 = map(int, re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds")).groups())
            if y2 - y1 > 20:
                return (x1 + x2) // 2, (y1 + y2) // 2
    return None


def read_screen(folder):
    """The lines of a page from its dumps, or None where it was not read whole."""
    if not os.path.isdir(folder):
        return None
    lines, gaps = pages.joined([pages.texts(os.path.join(folder, name)) for name in sorted(os.listdir(folder)) if name.endswith(".xml")])
    return lines if lines and not gaps else None


def answer_of(line):
    """Which answer a line of a card tells, if any: the longest beginning that fits, since one is the beginning of another."""
    return max((k for k, begins in SAID.items() if line.startswith(begins)), key=lambda k: len(SAID[k]), default=None)


def card_faults(card, use):
    """What a page's card says of the record otherwise than the log's own dump of that use."""
    lines, told, faults = card["lines"], use.get("recorded", "-"), []
    said = [(i, answer_of(line)) for i, line in enumerate(lines) if answer_of(line)]
    if [a for _, a in said] != ([] if told == "-" else [told]):
        faults.append(f"it says {[a for _, a in said]}, the log {told}")
    if (use.get("record_waits") == "true") != (WAITS in lines):
        faults.append(f"it {'says' if WAITS in lines else 'does not say'} that the record may still tell")
    own = next((i for i, line in enumerate(lines) if line.startswith(OWN)), None)
    # Of one that lost an edge to a call the record's one app stands alone.
    alone = told == "ONE" and (use["start"] is None or use["end"] is None and use.get("running") != "true")
    if (own is not None) != (bool(use["apps"]) and not alone):
        faults.append(f"the log's own list is {'' if own is not None else 'not '}said to be made without the record")
    if use["apps"]:
        named = [m[1] for m in (pages.PACKAGE.fullmatch(x) for x in lines[said[0][0] if said else 0:own]) if m]
        if named != use["apps"]:
            faults.append(f"by the record it names {named}, the log {use['apps']}")
        if any(x.startswith(CANNOT) for x in lines):
            faults.append("it has an app and says that Datapavan cannot tell which it was")
    return faults


def screen_faults(folder):
    """The two pages of the log against its dump beside them (8)."""
    faults, uses = [], read_dump(os.path.join(folder, "before.txt"))
    if not uses:
        return ["the log gave no dump beside its pages"]
    for page, kind in pages.KINDS.items():
        lines = read_screen(os.path.join(folder, page))
        if lines is None:
            faults.append(f"{page}: it was not read whole")
            continue
        shown, want = pages.cards(lines), [u for u in uses if u["kind"] == kind][::-1]
        if len(shown) != len(want):
            faults.append(f"{page}: {len(shown)} cards, the log's uses {len(want)}")
            continue
        for card, use in zip(shown, want):
            faults += [f"{page}, \"{card['heading']}\": {x}" for x in card_faults(card, use)]
    return faults


def audit_faults(folder, sdk, last):
    """The page about the record, and the first fixture's own (9): [last], when its last recording began."""
    faults = []
    guide, app = read_screen(os.path.join(folder, "guide")), read_screen(os.path.join(folder, "app"))
    if guide is None or GUIDE_ON not in guide:
        faults.append("the page about the record was not read whole" if guide is None else "the page about the record does not say that it is on")
    if app is None:
        return faults + ["the fixture's page was not read whole"]
    told = next((m for m in map(LAST.fullmatch, app) if m), None)
    if told is None:
        return faults + [f"the fixture's page tells no last use of the microphone: {[x for x in app if x.startswith('Microphone')]}"]
    times = [int(m[2]) for m in re.finditer(pages.TIME, told[2])]
    if sdk < SOUND_ONLY:
        if times or told[1] != "on":
            faults.append(f"on Android 10 and 11 Advanced's page has more than the day: {told[0]}")
    elif not times or min((times[0] - last // 60_000) % 60, (last // 60_000 - times[0]) % 60) > 1:
        # By the minute alone: the phone's hour is of its own zone.
        faults.append(f"the page's time is not the fixture's last recording's, {last // 60_000 % 60} past the hour: {told[0]}")
    return faults


def word(card):
    return "-" if card is None else " ".join([card.get("recorded", "?")] + card["apps"]) + (" (waits)" if card.get("record_waits") == "true" else "")


def check(out, quiet=False):
    run = base.read_run(out)
    sdk = int(run.get("sdk", "0") or 0)
    cases = [c for c in run.get("cases", "").split(",") if c]
    choices, skipped, ahead = {}, set(), {}
    with open(os.path.join(out, "run.txt"), encoding="utf-8") as f:
        for line in f:
            p = line.split()
            if len(p) >= 2 and p[0] == "choice":
                choices[p[1]] = " ".join(p[2:])
            elif len(p) == 3 and p[0] == "ahead":
                ahead[p[1]] = int(p[2])
            elif len(p) == 2 and p[0] == "skipped":
                skipped.add(p[1])
    cases = [c for c in cases if c not in skipped]
    if "rec-profile" in cases:
        cases.insert(cases.index("rec-profile") + 1, "rec-profile-beside")
    made = [u for u in base.read_fixture(os.path.join(out, "fixture.log"), run.get("run", "")) if u.get("kind") in ("mic", "camera")]
    dumps = {name: read_dump(os.path.join(out, "product", name)) for name in ("ungranted.txt", "granted.txt", "profile.txt", "record.txt", "later.txt", "revoked.txt")}
    # The log's clock may still be on from the hour that rec-later set; the fixtures' is the phone's.
    for label, by in ahead.items():
        dump = dumps.get(f"{label}.txt") or Dump()
        for one in (*dump, *dump.sessions):
            one.update({key: one[key] - by for key in ("start", "end") if one[key] is not None})
    judged, problems, rows, whose, unasked = {}, [], [], set(), []

    def expect(key, ok, text):
        got = judged.setdefault(key, [0, 0])
        got[1] += 1
        got[0] += bool(ok)
        if not ok:
            problems.append(f"{key}: {text}")

    one = "1 nothing is read without the grant, before the yes or after the grant was taken back"
    for case in cases:
        name = DUMP.get(case, "record.txt")
        if not USES.get(case):
            continue
        uses = [u for u in made if u.get("case") == case]
        used = [u for u in uses if u.get("result") == "ok" or base.cut_short(u)]
        for use in (u for u in uses if u not in used):
            what = f"{case}: {use.get('pkg')}'s {use['kind']} was {use.get('result')} ({use.get('error', '-')[:60]})"
            at_once = case in TWO_CAMERAS and run.get("kind") == EMULATOR or case in TWO_CAMERAS | OWN_CAMERAS and run.get("kind") != EMULATOR and use.get("error") == "error-2"
            if use["kind"] == "camera" and at_once:
                unasked.append(what)
            else:
                expect("0 each case's uses were made and logged", False, what)
        for pkg, kind in sorted(set(USES[case])):
            lacking = USES[case].count((pkg, kind)) - sum(u.get("pkg") == pkg and u["kind"] == kind for u in uses)
            if lacking > 0:
                expect("0 each case's uses were made and logged", False, f"{case}: {lacking} of {pkg} {kind} not told of by the fixture")
        if dumps[name] is None:
            expect("0 each case's uses were made and logged", False, f"{case}: no log in product/{name}")
            continue
        for use in used:
            who, card = use.get("pkg", "?"), card_of(dumps[name], use)
            rows.append({"case": case, "app": who, "kind": use["kind"], "camera": use.get("camera", "-"), "start": span(use)[0], "end": span(use)[1],
                         "silent": silent(use), "told": word(card), "pieces": card.get("pieces", "-") if card else "-"})
            if card is None:
                # On Android 10 its own list leaves some recordings out (BH2's spike), so that the log has no card of it: but one that it has of the same
                # time is not to stand for another app alone.
                if not (run.get("sdk") == base.ANDROID_10 and use["kind"] == "mic"):
                    expect("0 each case's uses were made and logged", False, f"{case}: the log has no use of {who}'s {use['kind']} at {span(use)[0]}")
                    continue
                for over in (c for c in dumps[name] if c["kind"] == "mic" and c["start"] is not None and c["start"] < span(use)[1] and (c["end"] is None or c["end"] > span(use)[0])):
                    expect("3 none stands alone over a recording that Android's list left out", not over["apps"] or who in over["apps"] or case in PROFILE,
                           f"{case}, {who}'s {use['kind']} from {span(use)[0]} is in no list, and the card of that time is told as {word(over)}")
                continue
            # One moment is told a few ms apart by two dumps.
            whose.update((card["kind"], card.get("sensor"), card["start"] + by) for by in range(-CLOCKS_MS, CLOCKS_MS + 1))
            told, apps = card.get("recorded", "?"), card["apps"]
            here = f"{case}, {who}'s {use['kind']}: told as {word(card)}"
            if case in UNREAD:
                expect(one, told == "-", here)
                continue
            expect("0 each case's uses were made and logged", card.get("record_waits") == "false", here + ", and still waits")
            if case in ALONE and not silent(use):
                expect("2 a use that one app alone made is told as that app's", (told, apps) == ("ONE", [who]), here)
            near = {u.get("pkg") for u in made if u["kind"] == use["kind"] and span(u)[0] <= span(use)[1] + NEAR_MS and span(u)[2] >= span(use)[0] - NEAR_MS}
            expect("3 no use is told as another app's alone", told not in ("ONE", "PART") or apps == [who], here)
            if told == "BESIDE":
                expect("3 none is told beside an app that did not use it then", set(apps) <= near, here)
            if sdk >= SOUND_ONLY and use["kind"] == "mic" and silent_use(dumps[name], card):
                expect("4 a use with silence throughout names no app", not apps, here)
            if case == "rec-cam-alone":
                expect("5 a camera that never streams names no app from Android 12 on, and its app before", (told == "UNSETTLED") if sdk >= SOUND_ONLY else (told, apps) == ("ONE", [who]), here)
            if case in PROFILE:
                expect("6 the app in the work profile is named in no answer", FIX2 not in apps and (who != FIX2 or told in ("UNSETTLED", "SILENT")), here)

    # The other way about: from the log's cards to the fixtures' lines, since a card of no fixture's use is met by none of the above. The dump made in the
    # work profile's case has the cards of the cases before it too. An app that says of itself that it uses the microphone is in Android's record.
    says = [u for u in base.read_fixture(os.path.join(out, "fixture.log"), run.get("run", "")) if u.get("kind") == "report" and u.get("at") and u.get("end")]
    for name in ("record.txt", "profile.txt"):
        for card in dumps[name] or []:
            start, end = card["start"] or 0, card["end"] or float("inf")
            used = {u.get("pkg") for u in made if u["kind"] == card["kind"] and span(u)[0] <= end + NEAR_MS and span(u)[2] >= start - NEAR_MS}
            used |= {u.get("pkg") for u in says if card["kind"] == "mic" and card.get("recorded") == "SEVERAL" and int(u["at"]) <= end + NEAR_MS and int(u["end"]) >= start - NEAR_MS}
            told, here = {FIX, FIX2} & set(card["apps"]), f"{name}, the {card['kind']} from {card['start']} to {card['end']}: told as {word(card)}"
            if told:
                expect("3 no app is told of a time in which it did not use the sensor", told <= used, here)
            if (card["kind"], card.get("sensor"), card["start"]) not in whose:
                expect("3 a use that no fixture made is told as neither's", not told or card.get("recorded") not in ("ONE", "PART"), here)

    for label, wanted in (("granted", ""), ("yes", "yes seen"), ("revoked", "none seen")):
        if f"rec-{label}" in cases:
            # Before the yes nobody has written it yet, or the app has noted that the permission was there.
            got = choices.get(label)
            expect(one, got in (wanted, "none seen") if label == "granted" else got == wanted, f"after rec-{label} the app keeps '{got}', not '{wanted}'")

    if "rec-later" in cases:
        seven = "7 an hour after the calls each use that has its times is told as before, or not settled"
        before, after = dumps["record.txt"], dumps["later.txt"]
        if not before or not after:
            expect(seven, False, "not measured: no log in product/record.txt or product/later.txt")
        else:
            kept = 0
            for card in (c for c in after if c["start"] is not None and c["end"] is not None and c.get("recorded") != "-"):
                was = next((c for c in before if c["kind"] == card["kind"] and c.get("sensor") == card.get("sensor") and c["start"] is not None and c["end"] is not None
                            and abs(c["start"] - card["start"]) <= 50 and abs(c["end"] - card["end"]) <= 50), None)
                if was is None:
                    expect(seven, False, f"the {card['kind']} from {card['start']} to {card['end']} was in no dump before")
                    continue
                kept += 1
                expect(seven, card["recorded"] == "UNSETTLED" or (card["recorded"], card["apps"]) == (was["recorded"], was["apps"]),
                       f"the {card['kind']} from {card['start']} is told as {word(card)}, before as {word(was)}")
            expect(seven, kept > 0, "no use has its times after the hour")

    if "rec-pages" in cases:
        folder = os.path.join(out, "product", "pages")
        faults = screen_faults(os.path.join(folder, "record"))
        expect("8 the two pages say of each use what the log holds of the record", not faults, "; ".join(faults[:12]))
        last = max((span(u)[0] for u in made if u["kind"] == "mic" and u.get("pkg") == FIX and u.get("case") in cases[:cases.index("rec-pages")]), default=0)
        faults = audit_faults(folder, sdk, last)
        expect("9 the fixture's own page and the page about the record", not faults, "; ".join(faults))

    if not rows:
        expect("0 each case's uses were made and logged", False, "no use was told of at all")
    with open(os.path.join(out, "record-check.tsv"), "w", encoding="utf-8", newline="") as f:
        columns = ["case", "app", "kind", "camera", "start", "end", "silent", "told", "pieces"]
        writer = csv.DictWriter(f, columns, delimiter="\t", lineterminator="\n", quoting=csv.QUOTE_NONE, escapechar="\\")
        writer.writeheader()
        writer.writerows(rows)
    lines = [f"BH3's names in the sensor log, Android {run.get('release', '?')} (API {sdk}), {run.get('kind', '?')}: {len(rows)} uses"]
    lines += [f"{'PASS' if met == of else 'FAIL'} {key}: {met} of {of}" for key, (met, of) in sorted(judged.items())]
    lines += [f"  {p}" for p in problems]
    lines += [f"NOT ASKED {x}" for x in unasked]
    answers = {}
    for row in rows:
        if row["case"] not in UNREAD:
            answers[row["told"].split(" ")[0]] = answers.get(row["told"].split(" ")[0], 0) + 1
    lines.append("told: " + ", ".join(f"{k} {n}" for k, n in sorted(answers.items())))
    lines += [f"  {r['case']}: {r['app'].rsplit('.', 1)[-1]}'s {r['kind']}{' (silent)' if r['silent'] else ''}: {r['told']}" for r in rows]
    with open(os.path.join(out, "record-summary.txt"), "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    if not quiet:
        print("\n".join(lines))
    return 3 if problems else 0


def kept_run(out, name):
    """What Android told in a run and what the fixtures did, from the yes to the revoke, for a replay of the product's log (KeptRunsTest.kt): Android's list of
    recordings, its word on cameras and the audio mode, as the observer beside the log heard them (observer.txt); and each use by the fixtures' own lines.
    Android's record itself is in no file of a run: the replay makes it from these uses. Times are in ms from the first line's."""
    run = base.read_run(out)
    cases = [c for c in run.get("cases", "").split(",") if c]
    of = cases[cases.index("rec-yes") + 1:cases.index("rec-later") if "rec-later" in cases else None]
    made = [u for u in base.read_fixture(os.path.join(out, "fixture.log"), run.get("run", "")) if u.get("kind") in ("mic", "camera", "report")
            and (u.get("case") in of or u.get("case") == "rec-profile-beside")]
    first = min(int(u.get("start") or u.get("open") or u["at"]) for u in made) - 5_000
    last = max(int(u.get("stopped") or u.get("closed") or u["at"]) for u in made) + 5_000
    with open(os.path.join(out, "run.txt"), encoding="utf-8") as f:
        told = [line.split() for line in f if line.strip()]
    user = next((p[1] for p in told if p[0] == "profile" and len(p) == 2), "10")
    lines, mode, used = [], None, set()
    with open(os.path.join(out, "observer.txt"), encoding="utf-8", errors="replace") as f:
        for line in f:
            d = base.fields(line.strip())
            at = int(d["at"]) - first if d.get("at", "").isdigit() else None
            if at is None or not 0 <= at <= last - first:
                continue
            if line.startswith("sensor-recordings "):
                lines.append((at, f"list {at} {d['list']}"))
            elif line.startswith("sensor-camera ") and (d["available"] == "false") != (d["camera"] in used):
                used ^= {d["camera"]}
                lines.append((at, f"camera {at} {d['camera']} {'used' if d['camera'] in used else 'free'}"))
            elif line.startswith("sensor-mode ") and d["mode"] != mode:
                mode = d["mode"]
                lines.append((at, f"mode {at} {mode}"))
    for p in told:
        if p[0] == "phone-call" and p[2].isdigit():
            lines += [(int(p[2]) - first, f"call {int(p[2]) - first} up"), (int(p[4]) - first, f"call {int(p[4]) - first} over")]
    for u in made:
        here = user if u["case"] in PROFILE and u["pkg"] == FIX2 else "0"
        head = f"{u['case']} {u['pkg']} {here}"
        if u["kind"] == "mic" and u.get("result") == "ok":
            times = [int(u[k]) - first for k in ("started", "stopped")]
            lines.append((times[0], f"mic {head} {u['session']} {times[0]} {times[1]}"))
        elif u["kind"] == "camera" and int(u.get("opened") or 0) > 0:
            cut = int(u.get("cut_at") or 0)
            closed = min(int(u["closed"]) or cut, cut or int(u["closed"]))
            stream, idle = int(u.get("streaming") or 0), int(u.get("idle") or 0)
            lines.append((int(u["open"]) - first, f"cam {head} {u['camera']} {int(u['open']) - first} {closed - first} "
                                                  f"{stream - first if stream else '-'} {(idle or closed) - first if stream else '-'}"))
        elif u["kind"] == "report" and u.get("result") == "ok":
            lines.append((int(u["at"]) - first, f"says {head} {int(u['at']) - first} {int(u['end']) - first}"))
    return "\n".join([f"run {name} android {run['release']} sdk {run['sdk']} from {first}"] + [text for _, text in sorted(lines, key=lambda x: x[0])]) + "\n"


T0 = 1_798_000_000_000


def drawn(lines):
    """A made-up screen's dump with these lines."""
    root = pages.ET.Element("hierarchy")
    for i, line in enumerate(lines):
        pages.ET.SubElement(root, "node", {"package": "org.visadahyu.datapavan.advanced", "text": line, "bounds": f"[0,{i * 50}][900,{i * 50 + 40}]"})
    return [pages.ET.tostring(root, encoding="unicode")]


def drawn_card(use):
    """A card as the product draws it for a line of its dump."""
    told, waits = use["recorded"], [WAITS] if use.get("record_waits") == "true" else []
    clock = [f"{(use[k] // 60_000 // 60 % 24 + 11) % 12 + 1}:{use[k] // 60_000 % 60:02} {'PM' if use[k] // 3_600_000 % 24 >= 12 else 'AM'}" for k in ("start", "end")]
    lines = [f"Today, {clock[0]} to {clock[1]} (1 min)", "The screen was on when it began."] + ([SAID[told] + ("the microphone at about that time:" if told == "SEVERAL" else "")] if told != "-" else []) + waits
    lines += [x for app in use["apps"] for x in ("It was installed later.", "Sensor fixture · " + app)]
    return lines + ([OWN + ". These apps were active then:"] if use["apps"] else [CANNOT + " This app was active then."]) + ["As it began:", "It was on the screen.", "Sensor fixture · " + FIX]


def made_up(sdk):
    """The files of a made-up run in which every expectation is met: a list of lines each, by name."""
    run = ["run r1", "kind emulator", f"sdk {sdk}", "release X", "cases " + ",".join(cases_for("emulator")), "choice granted", "choice yes yes seen", "choice revoked none seen"]
    fixture, dumps, n = [], {name: [f"sensor-now taken={T0} since={T0} held_ms=1"] for name in ("ungranted.txt", "granted.txt", "profile.txt", "record.txt", "revoked.txt")}, 0
    at = T0
    for case in [x for c in cases_for("emulator") if USES[c] for x in ([c, "rec-profile-beside"] if c == "rec-profile" else [c])]:
        at += 100_000
        for i, (pkg, kind) in enumerate(USES[case]):
            n += 1
            start, end = at + (2_500 * i if len(USES[case]) > 3 else 1_000 * i), at + 5_000 + 1_000 * i
            if len(USES[case]) > 3:
                end = start + 2_000
            hushed = case == "two-mic-off" and pkg == FIX2 and sdk >= SOUND_ONLY
            head = f"{start // 1000}.{start % 1000:03d}  100  101 I SensorFixture: fixture run=r1 case={case} pkg={pkg} where=activity"
            if kind == "mic":
                fixture.append(f"{head} kind=mic source=MIC session={n} start={start - 10} started={start} end={end} stopped={end + 10} "
                               f"silenced={start + 100}:{'true' if hushed else 'false'} bytes=64000 nonzero=1 result=ok")
            else:
                fixture.append(f"{head} kind=camera camera={i % 2} open={start} opened={start + 90} close={end} closed={end + 40} cut=- cut_at=0 result=ok")
            unsettled = case in PROFILE or case == "rec-cam-alone" and sdk >= SOUND_ONLY
            told, apps = ("-", "-") if case in UNREAD else ("SILENT", "-") if hushed else ("UNSETTLED", "-") if unsettled else ("ONE", pkg)
            if case in ("rec-at-once", "own-two-mics") and i:
                told, apps = ("SEVERAL", f"{FIX};{FIX2}") if case == "rec-at-once" else ("BESIDE", FIX)
            if kind == "mic":
                dumps[DUMP.get(case, "record.txt")].append(
                    f"sensor-session n={n} kind=mic key={n} source=MIC start={start + 5} end={end + 5} silenced={start + 5}:{'true' if hushed else 'false'} use={n}")
            dumps[DUMP.get(case, "record.txt")].append(
                f"sensor-use n={n} kind={kind} sensor={'MIC' if kind == 'mic' else i % 2} start={start + 5} end={end + 5} running=false pieces=1 "
                f"recorded={told} record_apps={apps} record_waits=false said=ONE_OF_THESE more=0 candidates=-")
    dumps["later.txt"] = [line for line in dumps["record.txt"]]
    screens = {"record/before.txt": dumps["record.txt"]}
    uses = [base.fields(line) for line in dumps["record.txt"] if line.startswith("sensor-use ")]
    uses = [u | {"start": int(u["start"]), "end": int(u["end"]), "apps": [a for a in u["record_apps"].split(";") if a != "-"]} for u in uses]
    for page, kind in pages.KINDS.items():
        shown = [x for u in reversed(uses) if u["kind"] == kind for x in drawn_card(u)]
        # In two dumps, each scrolled on from the last.
        screens |= {f"record/{page}/00.xml": drawn([pages.TITLES[page], "Today"] + shown[:-10]), f"record/{page}/01.xml": drawn(shown[-20:] + [pages.LIMITS])}
    last = [u for u in uses if u["kind"] == "mic"][-1]["start"] // 60_000
    told = f"began December 23, 2026 at {(last // 60 % 24 + 11) % 12 + 1}:{last % 60:02} PM and lasted at least 2 sec" if sdk >= SOUND_ONLY else "on December 23, 2026"
    screens |= {"guide/00.xml": drawn(["Android's record of last use", GUIDE_ON]), "app/00.xml": drawn(["Access and permissions", f"Microphone: last use {told}, as Android recorded it."])}
    return {"run.txt": run, "fixture.log": fixture} | {f"product/{name}": lines for name, lines in dumps.items()} | {f"product/pages/{name}": lines for name, lines in screens.items()}


def run_made_up(files):
    with tempfile.TemporaryDirectory() as out:
        for name, lines in files.items():
            os.makedirs(os.path.dirname(os.path.join(out, name)), exist_ok=True)
            with open(os.path.join(out, name), "w", encoding="utf-8") as f:
                f.write("\n".join(lines) + "\n")
        code = check(out, quiet=True)
        with open(os.path.join(out, "record-summary.txt"), encoding="utf-8") as f:
            return code, f.read()


def self_test():
    for sdk in (29, 30, 31, 34, 36):
        code, summary = run_made_up(made_up(sdk))
        assert code == 0 and "FAIL" not in summary, f"{sdk}:\n{summary}"

    def broken(what, sdk, change, key):
        files = made_up(sdk)
        change(files)
        code, summary = run_made_up(files)
        failed = [line for line in summary.splitlines() if line.startswith("FAIL")]
        assert code == 3 and any(line.startswith(f"FAIL {key}") for line in failed), f"unseen: {what} on {sdk}:\n{summary}"
        print(f"ok: caught {what}")

    def told(case, app, answer, apps, dump=None):
        """The answer of the use of [app] in [case] put otherwise."""
        def change(files):
            line = next(x for x in files["fixture.log"] if f"case={case} pkg={app} " in x)
            n = base.fields(line.split("fixture ", 1)[1])
            start = int(n.get("started") or n.get("open")) + 5
            name = f"product/{dump or DUMP.get(case, 'record.txt')}"
            changed = [re.sub(r"recorded=\S+ record_apps=\S+", f"recorded={answer} record_apps={apps}", x) if f" start={start} " in x else x for x in files[name]]
            assert changed != files[name], (case, app)
            files[name] = changed
        return change

    def lines(name, keep):
        def change(files):
            files[name] = [x for x in files[name] if keep(x)]
        return change

    broken("an answer without the grant", 34, told("rec-ungranted", FIX, "UNSETTLED", "-"), 1)
    broken("a name before the yes", 34, told("rec-granted", FIX, "ONE", FIX), 1)
    broken("a name after the grant was taken back", 29, told("rec-revoked", FIX, "ONE", FIX), 1)
    broken("a yes that outlives the grant", 34, lambda f: f.update({"run.txt": [x.replace("revoked none", "revoked yes") for x in f["run.txt"]]}), 1)
    broken("a use of one app alone that is not settled", 30, told("act-mic", FIX, "UNSETTLED", "-"), 2)
    broken("a use of one app alone told as several", 34, told("fgs-camera-on", FIX, "SEVERAL", f"{FIX};{FIX2}"), 2)
    broken("the other app named for a camera that is idle", 34, told("rec-cam-idle", FIX, "ONE", FIX2), 3)
    broken("the other app named for a part", 34, told("two-mic-on", FIX, "PART", FIX2), 3)
    broken("an app among several that did not use it then", 34, told("fgs-mic-on", FIX, "SEVERAL", f"{FIX};{FIX2}"), 3)
    broken("a card of no fixture's use that names one", 34, lambda f: f["product/record.txt"].append(
        next(x for x in f["product/record.txt"] if "sensor-use" in x and "kind=mic" in x).replace("sensor-use n=", "sensor-use n=9").replace("sensor=MIC", "sensor=CAMCORDER")), 3)
    broken("an app that only says it used it, beside", 34, told("mic-masked", FIX, "BESIDE", FIX2), 3)

    def left_out(answer, apps):
        """Android 10's list has the first app's recording alone of the two at once, whose card is told so."""
        def change(files):
            if (answer, apps) != ("ONE", FIX):  # As it is made up already.
                told("two-mic-off", FIX, answer, apps)(files)
            line = next(x for x in files["fixture.log"] if f"case=two-mic-off pkg={FIX2} " in x)
            key = base.fields(line.split("fixture ", 1)[1])["session"]
            files["product/record.txt"] = [x for x in files["product/record.txt"] if f" key={key} " not in x and f"sensor-use n={key} " not in x]
        return change

    broken("one app alone over a recording that is in no list", 29, left_out("ONE", FIX), 3)
    broken("the same for a part", 29, left_out("PART", FIX), 3)
    for right in (("SEVERAL", f"{FIX};{FIX2}"), ("UNSETTLED", "-")):
        files = made_up(29)
        left_out(*right)(files)
        code, summary = run_made_up(files)
        assert not any(line.startswith(("FAIL 0", "FAIL 3")) for line in summary.splitlines()), summary
    broken("a recording that is in no list on Android 11", 30, left_out("SEVERAL", f"{FIX};{FIX2}"), 0)
    broken("two at once, each told as the other's", 34, lambda f: (told("rec-at-once", FIX, "ONE", FIX2)(f), told("rec-at-once", FIX2, "ONE", FIX)(f)), 3)
    broken("a name for a silent recording", 31, told("two-mic-off", FIX2, "SEVERAL", f"{FIX};{FIX2}"), 4)
    broken("a name for a camera that never streams", 34, told("rec-cam-alone", FIX, "ONE", FIX), 5)
    broken("none for it on Android 11, where it is open", 30, told("rec-cam-alone", FIX, "UNSETTLED", "-"), 5)
    broken("the work profile's app among several", 34, told("rec-profile-beside", FIX, "SEVERAL", f"{FIX};{FIX2}"), 6)
    broken("the work profile's app named", 29, told("rec-profile", FIX2, "ONE", FIX2), 6)
    broken("another answer an hour later", 34, told("gsm-span", FIX, "PART", FIX, dump="later.txt"), 7)
    broken("no log an hour later", 34, lines("product/later.txt", lambda x: False), 7)
    broken("a use that the log lacks", 34, lines("product/record.txt", lambda x: " n=4 " not in x), 0)
    def refused(case, pkg):
        """Android refuses the use of [pkg] in [case], which the log then lacks."""
        def change(files):
            line = next(x for x in files["fixture.log"] if f"case={case} pkg={pkg} " in x)
            start = int(base.fields(line.split("fixture ", 1)[1]).get("started") or base.fields(line.split("fixture ", 1)[1])["open"]) + 5
            files["fixture.log"] = [x.replace("result=ok", "result=refused error=error-2") if x == line else x for x in files["fixture.log"]]
            files["product/record.txt"] = [x for x in files["product/record.txt"] if f" start={start} " not in x]
        return change

    broken("a use that Android refused", 34, refused("fgs-mic-on", FIX), 0)
    files = made_up(34)
    refused("rec-cam-idle", FIX2)(files)
    files = {name: lines for name, lines in files.items() if not name.startswith("product/pages/")}
    code, summary = run_made_up(files)
    assert f"NOT ASKED rec-cam-idle: {FIX2}'s camera was refused" in summary and not any(line.startswith("FAIL 0") for line in summary.splitlines()), summary
    # A phone whose cameras cannot run together says so by that one word; by any other the use was refused, and is one that is lacking.
    for word, lacking in (("error-2", False), ("error-4", True)):
        files = made_up(34)
        refused("rec-own-cams", FIX)(files)
        files = {name: [x.replace("error=error-2", f"error={word}").replace("kind emulator", "kind phone") for x in lines] for name, lines in files.items() if not name.startswith("product/pages/")}
        _, summary = run_made_up(files)
        assert (f"NOT ASKED rec-own-cams: {FIX}'s camera was refused ({word})" in summary) != lacking, (word, summary)
        assert (f"rec-own-cams: {FIX}'s camera was refused ({word})" in "\n".join(x for x in summary.splitlines() if x.startswith("  0 "))) == lacking, (word, summary)
    broken("a use the fixture did not make", 34, lines("fixture.log", lambda x: "case=rec-short " not in x), 0)
    def clock_on(told):
        """The log's clock an hour on as the last recording is made, and the run's word of it."""
        def change(files):
            files["product/revoked.txt"] = [re.sub(r"\b(start|end)=(\d+)", lambda m: f"{m[1]}={int(m[2]) + 4_200_000}", x) for x in files["product/revoked.txt"]]
            files["run.txt"] = files["run.txt"] + ([f"ahead revoked {4_200_000}"] if told else [])
        return change

    files = made_up(34)
    clock_on(True)(files)
    code, summary = run_made_up(files)
    assert code == 0, summary
    broken("a log whose clock is on, and nothing says so", 34, clock_on(False), 0)
    broken("a part of the run that was not kept", 34, lines("product/profile.txt", lambda x: False), 0)
    broken("an answer that never came", 34, lambda f: f.update({"product/record.txt": [x.replace("record_waits=false", "record_waits=true", 1) for x in f["product/record.txt"]]}), 0)

    def drawn_otherwise(name, old, new):
        def change(files):
            text = files[f"product/pages/{name}"][0]
            assert old in text, (name, old)
            files[f"product/pages/{name}"] = [text.replace(old, new, 1)]
        return change

    first = "record/microphone/00.xml"
    broken("a card with another app by the record", 34, drawn_otherwise(first, f"Sensor fixture · {FIX}", f"Sensor fixture · {FIX2}"), 8)
    broken("a card that says less than the log", 34, drawn_otherwise(first, SAID["ONE"], SAID["UNSETTLED"]), 8)
    broken("a card with an app that says it cannot tell", 30, drawn_otherwise(first, OWN + ". These apps were active then:", CANNOT), 8)
    broken("a page that lacks a card", 34, drawn_otherwise("record/cameras/00.xml", "Today, ", "Then, "), 8)
    broken("a page that was not read", 34, lambda f: f.pop("product/pages/record/cameras/00.xml") and f.pop("product/pages/record/cameras/01.xml"), 8)
    broken("a page with a gap", 34, lambda f: f.update({"product/pages/record/microphone/01.xml": drawn(["Something else", pages.LIMITS])}), 8)
    broken("a guide that does not say it is on", 34, drawn_otherwise("guide/00.xml", GUIDE_ON, "Datapavan does not have this permission."), 9)
    broken("an app's page without its last use", 34, drawn_otherwise("app/00.xml", "last use", "Android has recorded no use"), 9)
    broken("a time in Advanced on Android 11", 30, drawn_otherwise("app/00.xml", "on December 23, 2026", "on December 23, 2026 at 10:05 AM"), 9)
    broken("another time than the fixture's", 34, lambda f: f.update({"product/pages/app/00.xml": [re.sub(r":(\d\d) PM", lambda m: f":{(int(m[1]) + 5) % 60:02} PM", f["product/pages/app/00.xml"][0])]}), 9)
    with tempfile.TemporaryDirectory() as folder:
        at = os.path.join(folder, "a.xml")
        with open(at, "w", encoding="utf-8") as f:
            f.write(drawn(["One", "Two"])[0])
        assert text_at(at, "Two") == (450, 70) and text_at(at, "Three") is None
    assert cases_for("emulator")[:2] == ["hotword-off", "rec-ungranted"] and cases_for("phone")[0] == "rec-ungranted" and cases_for("emulator")[-1] == "rec-revoked" and "gsm-span" not in cases_for("phone")
    table = "# android\tapi\n10\t29\tx\n12\t31\tx\n17\t37.0\tx\n"
    assert json.loads(versions("", "a message\nRecord-check-versions: 12\n", table)) == [{"android": "12", "api": "31"}]
    assert [v["android"] for v in json.loads(versions("all", "Record-check-versions: 12", table))] == ["10", "12"]
    for wrong in ("17", "9"):
        try:
            versions(wrong, "", table)
        except ValueError:
            continue
        raise AssertionError(f"version {wrong} was taken")
    print("== lab/sensor-log/check_record.py's self-test passed")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("out", nargs="?")
    parser.add_argument("--cases", choices=["emulator", "phone"])
    parser.add_argument("--matrix", metavar="ASKED")
    parser.add_argument("--keep", nargs=2, metavar=("OUT", "NAME"))
    parser.add_argument("--text-at", nargs=2, metavar=("DUMP", "TEXT"))
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return 0
    if args.keep:
        sys.stdout.write(kept_run(*args.keep))
        return 0
    if args.text_at:
        at = text_at(*args.text_at)
        if at:
            print(*at)
        return 0
    if args.matrix is not None:
        with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "emulator-images.tsv"), encoding="utf-8") as f:
            print(versions(args.matrix, sys.stdin.read(), f.read()))
        return 0
    if args.cases:
        print("\n".join(cases_for(args.cases)))
        return 0
    if not args.out or not os.path.exists(os.path.join(args.out, "run.txt")):
        print("no run.txt in the run's folder", file=sys.stderr)
        return 2
    return check(args.out)


if __name__ == "__main__":
    sys.exit(main())
