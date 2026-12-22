#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""BH3's spike of Android's own record of use: the cases of run.sh --ops, and the check of such a run.

    lab/sensor-log/check_ops.py --cases emulator|phone    the cases run.sh --ops runs, one per line
    lab/sensor-log/check_ops.py OUT                       checks the run in OUT, writes its tables
    lab/sensor-log/check_ops.py --matrix [VERSION|all]    the versions .github/workflows/ops-spike.yml runs, as its
                                                          matrix: the one asked for by hand; else those the pushed
                                                          commit's message, on stdin, names in a line "Ops-spike-versions:
                                                          10, 12"; else every one
    lab/sensor-log/check_ops.py --self-test

The sessions are BH2's, run by BH2's fixture and logged by BH2's observer, whose check (check.py) runs first and joins
each use the fixture made to the observer's session (results.tsv); its criteria are BH2's and are not judged here. Beside
its files a run holds:

  observer.txt        `sensor-ops-change` (each change of an app's entry, between two readings), `sensor-ops-edge` (the
                      reading at a session's open or close), `sensor-ops-grant`, `sensor-ops-stats` (OpsSpike.kt)
  ops.txt             the one-off readings, each with its label: `sensor-ops-read` and `sensor-ops-entry`
  appops-OP.txt       what the shell's own dump lists for the operation, beside the reading labelled `all` (emulators)
  run.txt             `grant LABEL shell=... version=... stopped=...`, `control LABEL ...` (whether the fixtures, the
                      reset's control, still hold the microphone), `hibernation LABEL state=...`, `keyboard PKG`

What is judged is what the design states as an expectation (DESIGN §13.3, BH3; ADR 0060, decision 7; the brief):

  1. with the grant, the record answers for each operation asked with every app's entry: both fixtures' and every
     package the shell's dump lists; from Android 12 the calls' and the wake word's operations answer too;
  2. without it, Android 10 and 11 refuse, and 12 and later answer with the caller's own entries alone; the app tells the
     two apart by checkSelfPermission, never by the answer;
  3. the fixture's entry runs during each of its sessions, and matches it within a second after its end: its last access
     within the session and that access's end within 1 s of the session's. The record's time is the access's start from
     Android 11 on; Android 10 stamps an access that ended with its end (run 50950026321; AppOpsService.java
     android10-release, Op.finished), so there its start is the time less the duration;
  4. the clipboard: an entry after a read in front; after a read refused in the background and after asking whether
     there is a clip, an entry on Android 10 and none from 11 on;
  5. the grant holds across an update of the app and a restart of the phone.

Everything else is a fact the run reports and nothing fails on: how late the record shows a use, how often exactly one
app's entry fits a session (as the design has it, and by the sound: `fit_by_sound`), whether the record follows a silence
Android gives a recording, a change of the clip told to a listener, the keyboard after a copy, what the reset of unused
apps' permissions and hibernation do to the grant, who holds the calls' and the wake word's entries.

It writes `record.tsv` (one row per use), `fits.tsv` (one per session), `clip.tsv` and `ops-summary.txt`, and exits 0
when every expectation of the run's cases is met, 3 when one is not or was not measured, 2 when files are missing.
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

FIX, FIX2, TOLERANCE_MS = base.FIX, base.FIX2, base.TOLERANCE_MS
OP = {"mic": "record_audio", "camera": "camera"}
# How long after a session's open or close the fits are also told, beside the reading made at it (0).
DELAYS = (0, 250, 500, 1000)

# In run.sh's order: the grant's first cases, BH2's sessions (check.py's cases of the same name), the clipboard's, then
# every operation read once, and the grant's own (emulators only: each stops the network part, the last restarts the
# device).
CASES = [
    # name, devices, what it shows
    ("ops-ungranted", "emulator phone", "the record asked without the grant, by Advanced and by the fixture, after both fixtures recorded"),
    ("ops-grant", "emulator phone", "the grant given over adb, and the record asked again by the same process"),
    ("act-mic", "emulator phone", "a recording in an activity"),
    ("act-camera", "emulator phone", "a camera in an activity"),
    ("act-mic-camera", "emulator phone", "both at once"),
    ("act-mic-screenoff", "emulator phone", "a recording in an activity when the screen goes off"),
    ("fgs-mic-on", "emulator phone", "a foreground service's recording, screen on"),
    ("fgs-camera-on", "emulator phone", "a foreground service's camera, screen on"),
    ("fgs-mic-off", "emulator phone", "a foreground service's recording, screen off"),
    ("fgs-camera-off", "emulator phone", "a foreground service's camera, screen off"),
    ("bg-fgs-mic", "emulator phone", "a service started from the background, recording"),
    ("bg-fgs-camera", "emulator phone", "a service started from the background, a camera"),
    ("bg-mic", "emulator phone", "a recording from the background, no service"),
    ("bg-camera", "emulator phone", "a camera from the background, no service"),
    ("two-mic-on", "emulator phone", "two apps record at once, one in front"),
    ("two-mic-off", "emulator phone", "two apps' services record at once, screen off"),
    ("two-cam-mic", "emulator phone", "one app's camera in front, another's recording"),
    ("gsm-call-mic", "emulator", "a recording during the phone's own call"),
    ("own-two-mics", "emulator phone", "one app's two recordings, the first ending while the second runs"),
    ("own-two-mics-beside", "emulator phone", "the same beside the other app's use of 0.4 s, ending with the first"),
    ("two-cams", "emulator phone", "a camera opened while the other app already streams from the other one"),
    ("mic-masked", "emulator phone", "a recording whose app reports a short use of its own, beside an app that reports one and records nothing"),
    ("clip-read-front", "emulator phone", "a read of the clipboard in front"),
    ("clip-read-back", "emulator phone", "a read of the clipboard in the background"),
    ("clip-has-front", "emulator phone", "asking whether there is a clip, in front"),
    ("clip-has-back", "emulator phone", "asking whether there is a clip, in the background"),
    ("clip-change-front", "emulator phone", "a change of the clip, the fixture's listener registered, in front"),
    ("clip-change-back", "emulator phone", "a change of the clip, the fixture's listener registered, in the background"),
    ("clip-keyboard", "emulator phone", "a copy with the keyboard open: the keyboard's own entry"),
    ("ops-all", "emulator phone", "every operation of the list read once, beside the shell's dump"),
    ("grant-update", "emulator", "the grant after an update of Advanced"),
    ("grant-reset", "emulator", "the grant after Android's reset of unused apps' permissions (Android 11 and later)"),
    ("grant-hibernate", "emulator", "the grant after app hibernation (Android 12 and later)"),
    ("grant-reboot", "emulator", "the grant, and the record, after a restart"),
]

# The clipboard's cases: the act that may leave an entry, its app (None: the default keyboard), and whether an entry is
# expected on Android 10 and from 11 on; judged where the design states it (ADR 0060, decision 7), and otherwise what the
# ADR reads in the code, reported beside what was seen (None where it reads nothing).
CLIP = {
    "clip-read-front": ("read", FIX, True, True, True),
    "clip-read-back": ("read", FIX, True, False, True),
    "clip-has-front": ("has", FIX, True, False, True),
    "clip-has-back": ("has", FIX, True, False, True),
    "clip-change-front": ("listen", FIX, True, True, False),
    "clip-change-back": ("listen", FIX, True, False, False),
    "clip-keyboard": ("copy", None, None, None, False),
}


# The uses each case makes, by the fixture and what it uses: a case whose line is not there was not measured, unless Android
# refused its service. ops-ungranted's two recordings are made before the grant, for the fixture's own entry.
USES = {
    "ops-ungranted": [(FIX, "mic"), (FIX2, "mic")],
    "act-mic": [(FIX, "mic")], "act-camera": [(FIX, "camera")], "act-mic-camera": [(FIX, "mic"), (FIX, "camera")],
    "act-mic-screenoff": [(FIX, "mic")], "fgs-mic-on": [(FIX, "mic")], "fgs-camera-on": [(FIX, "camera")],
    "fgs-mic-off": [(FIX, "mic")], "fgs-camera-off": [(FIX, "camera")], "bg-fgs-mic": [(FIX, "mic")], "bg-fgs-camera": [(FIX, "camera")],
    "bg-mic": [(FIX, "mic")], "bg-camera": [(FIX, "camera")], "two-mic-on": [(FIX, "mic"), (FIX2, "mic")],
    "two-mic-off": [(FIX, "mic"), (FIX2, "mic")], "two-cam-mic": [(FIX, "camera"), (FIX2, "mic")], "gsm-call-mic": [(FIX, "mic")],
    "own-two-mics": [(FIX, "mic"), (FIX, "mic")], "own-two-mics-beside": [(FIX, "mic"), (FIX, "mic"), (FIX2, "mic")],
    "two-cams": [(FIX, "camera"), (FIX2, "camera")], "mic-masked": [(FIX, "mic"), (FIX, "report"), (FIX2, "report")],
}
# The cases of the proposed rule (docs/spikes/2026-12-bh3-ops-record.md, "The rule"): their sessions are facts, not judged by
# expectation 3, which speaks of BH2's: an app's entry cannot end with one recording while another of its own runs.
RULE_CASES = ("own-two-mics", "own-two-mics-beside", "two-cams", "mic-masked")

# Android 17's image is pinned with the others and not run: its emulator does not hold up on GitHub's runners (BH2).
NOT_RUN = {"17"}


def matrix(asked, message, table):
    """The workflow's matrix: each version to run with its API level, from the pinned images' table."""
    known = {f[0]: f[1] for f in (line.split("\t") for line in table.splitlines() if line and not line.startswith("#")) if f[0] not in NOT_RUN}
    named = re.search(r"^Ops-spike-versions: *(.+?) *$", message, re.M)
    wanted = [asked] if asked not in ("", "all") else re.split(r"[ ,]+", named.group(1)) if named and asked != "all" else list(known)
    unknown = [v for v in wanted if v not in known]
    if unknown:
        raise ValueError(f"no such version to run: {', '.join(unknown)} (of {', '.join(known)})")
    return json.dumps([{"android": v, "api": known[v]} for v in known if v in wanted])


def cases_for(kind):
    return [name for name, devices, _ in CASES if kind in devices.split()]


def entry_of(d):
    """An entry's fields as the check uses them: whether it runs, each state's last access (state, time, duration), and
    where the reader gave them (since 2026-12-22) the accesses apart, by state, flag and attribution tag (time, duration):
    Android answers "the last access of a state" with the one that began last, whatever it hides."""
    states, parts = [], []
    for part in d.get("states", "-").split(","):
        p = part.split(":")
        if len(p) == 3:
            states.append((int(p[0]), int(p[1]), int(p[2])))
    for part in d.get("parts", "-").split(","):
        p = part.split(":")
        if len(p) == 3:
            parts.append((int(p[1]), int(p[2])))
    return {"running": d.get("running") == "true", "states": states, "parts": parts or [(t, n) for _, t, n in states], "raw": d.get("states", "-")}


def newest(entry):
    """The newest access of any state as (time, duration), or None."""
    return max(((t, d) for _, t, d in entry["states"]), default=None)


class Record:
    """Android's record over the run, from the observer's changes: what it held for an operation at a moment, as the last
    reading before it found it."""

    def __init__(self, timeline):
        self.changes = {}
        for t in timeline:
            if t["what"] == "sensor-ops-change" and "at" in t and "op" in t:
                entry = None if t.get("gone") == "true" else entry_of(t)
                prev = int(t["prev"]) if t.get("prev", "-").isdigit() else None
                self.changes.setdefault(t["op"], []).append((t["at"], prev, t.get("app", ""), entry))
        for changes in self.changes.values():
            changes.sort(key=lambda c: c[0])

    def at(self, op, time):
        held = {}
        for at, _, app, entry in self.changes.get(op, []):
            if at > time:
                break
            held[app] = entry
        return {app: entry for app, entry in held.items() if entry is not None}

    def running(self, op, app, start, end):
        """The app's running stretches within [start, end], as the readings found them, each (from, the reading before it,
        until or None)."""
        out, since = [], None
        for at, prev, name, entry in self.changes.get(op, []):
            if name != app:
                continue
            on = entry is not None and entry["running"]
            if on and since is None:
                since = (at, prev)
            elif not on and since is not None:
                out.append((since[0], since[1], at))
                since = None
        if since is not None:
            out.append((since[0], since[1], None))
        return [(a, p, b) for a, p, b in out if a <= end and (b is None or b >= start)]


def stretch(entry, sdk):
    """An ended entry's newest access as (its start, its end). Android 10 stamps an access that ended with its end, later
    versions with its start (stated above). The one the record does not give is worked out from the duration, and is None
    where that is impossible: Android 10 gives a huge negative one once the app's state changed while the operation ran."""
    last = newest(entry) if entry else None
    if last is None:
        return None
    time, duration = last
    if sdk < 30:
        # 0 is as unknown as a negative one there: the third run's -1797912771543 came back from a restart as 0.
        return (time - duration if duration > 0 else None), time
    return time, (time + duration if duration >= 0 else None)


def matches(entry, start, end_lo, end_hi, sdk):
    """Whether an entry fits a session that ran from start to about end: it no longer runs, its last access is within the
    session, and that access ended within 1 s of the session's end. Android begins a new access when the app's state
    changes (an app leaves the screen, its service stays), so the last access may start later than the session."""
    a, b = stretch(entry, sdk) or (None, None)
    if a is None or b is None or entry["running"]:
        return False
    return start - TOLERANCE_MS <= a <= end_hi + TOLERANCE_MS and end_lo - TOLERANCE_MS <= b <= end_hi + TOLERANCE_MS


def matches_whole(entry, start, end, sdk):
    """The narrower reading of "last access and duration matching": the last access is the whole session."""
    a, b = stretch(entry, sdk) or (None, None)
    return a is not None and b is not None and not entry["running"] and abs(a - start) <= TOLERANCE_MS and abs((b - a) - (end - start)) <= TOLERANCE_MS


def audible(s):
    """The stretches of the observer's session in which Android gave it sound, by the silenced states Android told the
    observer; a camera's session is one stretch."""
    if s["kind"] != "mic" or not s["silenced_list"]:
        return [(s["start"], s["end"])]
    held = s["silenced_list"]
    out = [(t, held[i + 1][0] if i + 1 < len(held) else s["end"]) for i, (t, silent) in enumerate(held) if silent is not True]
    return [(a, b) for a, b in out if b > a]


def accesses(entry, sdk):
    """An entry's accesses, apart where the reader gave them so, as (start, end): the start None where Android 10 gives no
    duration it can be worked out from. An access with no duration is a moment: a note, or one of 0 ms."""
    if sdk < 30:
        return [(t - d if d > 0 else None, t) for t, d in entry["parts"]]
    return [(t, t + max(d, 0)) for t, d in entry["parts"]]


def reaches(entry, last, sdk):
    """Whether an app's entry leaves open that the app was still using the operation at `last`: it runs (its app may have
    closed one recording of two), or an access of it ended no more than a second before."""
    return entry["running"] or any(end >= last - TOLERANCE_MS for _, end in accesses(entry, sdk))


def ran_at(entry, moment, sdk):
    """Whether an entry read later leaves open that the app was using the operation at `moment`: Android keeps the last
    access of each of an app's states, so a use split by a change of state still shows its first part."""
    # The access that runs is the one that began last; those before it have ended.
    if entry["running"] and max((t for t, _ in entry["parts"]), default=0) <= moment:
        return True
    return any((begin is None or begin <= moment) and end >= moment for begin, end in accesses(entry, sdk))


def rule_open(held, s, at, first, sdk):
    """The proposed rule at a session's open, or later while it runs: the apps whose entry runs, where the access of one of
    them began with the session; none where none did, since the session's app may not be in the record yet. "silent" while
    Android silences the recording (Android 12 and later); "later" for a camera at its open itself, whose use begins with its
    stream; "over" where the session had ended by then."""
    if at > s["end"]:
        return "over"
    if s["kind"] == "camera" and first:
        return "later"
    if sdk >= 31 and not any(a <= at and (at < b or b == s["end"]) for a, b in audible(s)):
        return "silent"
    running = fit(held, lambda e: e["running"])
    begun = [app for app in running if any(t >= s["start"] - TOLERANCE_MS for t, _ in held[app]["parts"])]
    return running if begun else []


def rule_close(held, s, opened, sdk):
    """The proposed rule once a session has ended: every app the record does not rule out. One is ruled out where its last
    access ended more than a second before the session's last sound (Android 12 and later; before, before its end), and,
    of a recording that had sound at its open and kept it, where it did not run then, by that reading or by this one.
    `opened` is the reading made at the open: its time and the apps that ran. "silent" where Android gave no sound at all."""
    sounds = audible(s) if sdk >= 31 else [(s["start"], s["end"])]
    if not sounds:
        return "silent"
    a, b = sounds[-1]
    known = s["kind"] == "mic" and opened is not None and a <= opened[0] <= b
    out = []
    for app, entry in held.items():
        if reaches(entry, b, sdk) and not (known and app not in opened[1] and not ran_at(entry, opened[0], sdk)):
            out.append(app)
    return sorted(out)


def span(u):
    """A use's start and the bounds of its end, as the fixture logged them (check.py's own rule for a cut camera)."""
    def n(key):
        return int(u.get(key) or 0)
    if u["kind"] == "mic":
        return n("started") or n("start"), n("end"), n("stopped") or n("end")
    if n("cut_at") > 0:
        return n("open"), n("cut_at"), max(n("cut_at"), n("closed"))
    return n("open"), n("close"), n("closed") or n("close")


def silence(u):
    states = [x.split(":", 1)[1] for x in u.get("silenced", "").split("|") if ":" in x]
    if u["kind"] != "mic" or not states:
        return "-"
    return "all" if set(states) == {"true"} else ("some" if "true" in states else "none")


def fit(held, rule):
    return sorted(app for app, entry in held.items() if rule(entry))


def judge(apps, truth):
    """How a session's fitting entries read against the app that made it; a word for why no app was asked for stays."""
    if isinstance(apps, str):
        return apps
    if not apps:
        return "none"
    if truth is None:
        return "one" if len(apps) == 1 else "several"
    if len(apps) == 1:
        return "one-right" if apps[0] == truth else "one-wrong"
    return "several-with" if truth in apps else "several-without"


def read_ops(path):
    """The one-off readings: each label's answers by operation, and its entries by operation and app."""
    answers, entries = {}, {}
    if os.path.exists(path):
        with open(path, encoding="utf-8", errors="replace") as f:
            for line in f:
                line = line.strip()
                d = base.fields(line)
                key = (d.get("label", "-"), d.get("op", "-"))
                if line.startswith("sensor-ops-read "):
                    answers[key] = d
                    entries.setdefault(key, {})
                elif line.startswith("sensor-ops-entry "):
                    entries.setdefault(key, {})[d.get("app", "")] = entry_of(d)
    return answers, entries


def read_dump(path):
    """The packages the shell's own dump lists for one operation, or None where it was not kept or did not read."""
    if not os.path.exists(path):
        return None
    packages, current = set(), None
    with open(path, encoding="utf-8", errors="replace") as f:
        for line in f:
            m = re.match(r"\s+Package (\S+):\s*$", line)
            if m:
                current = m.group(1)
            elif current and re.match(r"\s+[A-Z][A-Z_0-9]+ \(", line):
                packages.add(current)
    return packages or None


def run_lines(out):
    """run.txt's lines of the grant's cases: {word: {label: fields}}, and the default keyboard."""
    found, keyboard = {"grant": {}, "control": {}, "hibernation": {}, "restart": {}}, None
    with open(os.path.join(out, "run.txt"), encoding="utf-8") as f:
        for line in f:
            p = line.split()
            if len(p) >= 2 and p[0] == "restart":
                found["restart"] = base.fields(line)
            elif len(p) >= 2 and p[0] in found:
                found[p[0]][p[1]] = base.fields(line)
            elif len(p) == 2 and p[0] == "keyboard":
                keyboard = p[1]
    return found, keyboard


def check(out, quiet=False):
    run = base.read_run(out)
    sdk = int(run.get("sdk", "0") or 0)
    advanced = run.get("advanced", "org.visadahyu.datapavan.advanced")
    phone = run.get("kind", "emulator") != "emulator"
    cases = set(run.get("cases", "").split(",")) - {""}
    uses = base.read_fixture(os.path.join(out, "fixture.log"), run.get("run", ""))
    sessions, timeline = base.read_observer(os.path.join(out, "observer.txt"))
    record = Record(timeline)
    answers, entries = read_ops(os.path.join(out, "ops.txt"))
    found, keyboard = run_lines(out)
    judged, facts, problems = {}, [], []
    with open(os.path.join(out, "run.txt"), encoding="utf-8") as f:
        # A phone's run without the maintainer skips the cases that lock it (run.sh).
        cases -= {line.split()[1] for line in f if line.startswith("skipped ")}

    def expect(key, ok, text):
        """One instance of an expectation: counted, and named where it is not met."""
        got = judged.setdefault(key, [0, 0])
        got[1] += 1
        if ok:
            got[0] += 1
        else:
            problems.append(f"{key}: {text}")

    def absent(case):
        """The uses of a case that no line of the fixture's tells of, neither made nor refused."""
        lines = [u for u in uses if u.get("case") == case]
        if any(u.get("kind") in ("fgs", "refused") and u.get("result", "refused") == "refused" for u in lines):
            return []
        missing = []
        for pkg, kind in sorted(set(USES[case])):
            wanted, logged = USES[case].count((pkg, kind)), sum(u.get("kind") == kind and u.get("pkg") == pkg for u in lines)
            missing += [f"{pkg} {kind}"] * (wanted - logged)
        return missing

    # 1 and 2: the answers with and without the grant.
    asked = ["record_audio", "camera", "read_clipboard"]
    if "ops-ungranted" in cases:
        for op in asked:
            a = answers.get(("ungranted", op))
            if a is None:
                for key in ("2 the app sees that it does not hold the grant", "2 refused without the grant, or own entries alone"):
                    expect(key, False, f"Advanced, {op}: not measured, no answer")
                continue
            expect("2 the app sees that it does not hold the grant", a.get("grant") == "false", f"{op}: grant={a.get('grant')}")
            others = sorted(set(entries.get(("ungranted", op), {})) - {advanced})
            if sdk < 31:
                expect("2 refused without the grant, or own entries alone", a.get("result") == "refused",
                       f"Advanced, {op}: {a.get('result')} on Android {run.get('release', '?')}, not refused")
            else:
                expect("2 refused without the grant, or own entries alone", a.get("result") == "ok" and not others,
                       f"Advanced, {op}: {a.get('result')}, entries of {len(others)} other apps")
            if not any(u.get("kind") == "ops" and u.get("op") == op for u in uses):
                expect("2 refused without the grant, or own entries alone", False, f"the fixture, {op}: not measured, no answer")
        for use in absent("ops-ungranted"):
            expect("2 refused without the grant, or own entries alone", False, f"{use}: not measured, so no entry of its own was there to be given")
        for u in uses:
            if u.get("kind") != "ops":
                continue
            own, others = int(u.get("own", "0")), int(u.get("others", "0"))
            facts.append(f"without the grant, the fixture asks {u.get('op')}: {u.get('result')} own={u.get('own', '-')} "
                         f"others={u.get('others', '-')} {u.get('error', '')}".rstrip())
            if sdk < 31:
                expect("2 refused without the grant, or own entries alone", u.get("result") == "refused", f"the fixture, {u.get('op')}: {u.get('result')}")
            else:
                # The fixture has recorded by then, so that its own entry is there to be given.
                needed = 1 if u.get("op") == "record_audio" else 0
                expect("2 refused without the grant, or own entries alone", u.get("result") == "ok" and own >= needed and others == 0,
                       f"the fixture, {u.get('op')}: {u.get('result')}, {own} own and {others} of other apps")
    if "ops-grant" in cases:
        a, before = answers.get(("granted", "record_audio")), answers.get(("ungranted", "record_audio"))
        if a is None:
            expect("1 the app sees the grant once adb gave it", False, "not measured, no answer")
        else:
            expect("1 the app sees the grant once adb gave it", a.get("grant") == "true" and a.get("result") == "ok",
                   f"grant={a.get('grant')} result={a.get('result')}")
            if before is not None:
                facts.append("the grant was seen by the running process, with no restart" if a.get("pid") == before.get("pid") else
                             "the process that saw the grant is another than the one before it")
    if "ops-all" in cases:
        for op in asked + ["phone_call_microphone", "phone_call_camera", "record_audio_hotword"]:
            a, held = answers.get(("all", op)), entries.get(("all", op), {})
            if a is None:
                if op in asked:
                    expect("1 with the grant each operation answers", False, f"{op}: not measured, no answer")
                    expect("1 every app's entry is there", False, f"{op}: not measured, no answer")
                elif sdk >= 31:
                    expect("1 the calls' and the wake word's operations answer (Android 12 and later)", False, f"{op}: not measured, no answer")
                continue
            with_access = {app: e for app, e in held.items() if newest(e)}
            facts.append(f"record of {op}: {a.get('result')} by {a.get('form')}, {a.get('entries')} entries, {len(with_access)} with an access, "
                         f"{sum(e['running'] for e in held.values())} running {a.get('error', '')}".rstrip())
            if op not in asked:
                if sdk >= 31:
                    expect("1 the calls' and the wake word's operations answer (Android 12 and later)", a.get("result") == "ok", f"{op}: {a.get('result')}")
                for app, e in sorted(with_access.items()):
                    facts.append(f"  {op}: {app} states={e['raw']} running={e['running']}")
                continue
            expect("1 with the grant each operation answers", a.get("result") == "ok" and a.get("grant") == "true", f"{op}: {a.get('result')} grant={a.get('grant')}")
            used = {"record_audio": {FIX, FIX2}, "camera": {FIX}, "read_clipboard": {FIX}}[op]
            # Only an app that did use the operation on this run is wanted there: a run of some cases, or one Android
            # refused, says nothing of it.
            if op == "read_clipboard":
                used = used if any(u.get("kind") == "clip" and u.get("act") == "read" and u.get("got") == "clip" for u in uses) else set()
            else:
                used = {app for app in used if any(u.get("kind") in OP and OP[u["kind"]] == op and u["pkg"] == app and u.get("result") == "ok" for u in uses)}
            for app in sorted(used):
                expect("1 every app's entry is there", bool(with_access.get(app)), f"{op}: no access of {app}")
            listed = read_dump(os.path.join(out, f"appops-{op}.txt"))
            if listed is None:
                if not phone:
                    expect("1 every app's entry is there", False, f"{op}: the shell's dump was not read, so nothing says which apps there are")
            else:
                missing = sorted(listed - set(held))
                expect("1 every app's entry is there", not missing, f"{op}: the shell's dump lists {', '.join(missing)}, the answer does not")
                facts.append(f"  {op}: the shell's dump lists {len(listed)} apps, {len(missing)} of them missing from the answer, "
                             f"{len(set(held) - listed)} in the answer alone")

    # 3: the record beside each use.
    mapped, rows = {}, []
    results = os.path.join(out, "results.tsv")
    if os.path.exists(results):
        with open(results, encoding="utf-8", newline="") as f:
            for r in csv.DictReader(f, delimiter="\t", quoting=csv.QUOTE_NONE):
                if r.get("observer") and r.get("result") == "ok":
                    mapped[r["observer"]] = r
    grants = sorted((t["at"], t.get("granted") == "true") for t in timeline if t["what"] == "sensor-ops-grant" and "at" in t)
    granted_from = next((at for at, held in grants if held), None)
    late = {"start": [], "end": []}
    for case in sorted((cases & set(USES)) - {"ops-ungranted"}):
        for use in absent(case):
            if case in RULE_CASES:
                expect("6 the rule's cases were measured", False, f"{case} {use}: not measured, no line of the fixture's")
                continue
            for key in ("3 the entry runs during each session", "3 the entry matches each session within 1 s after its end"):
                expect(key, False, f"{case} {use}: not measured, no line of the fixture's")
        if case in RULE_CASES and not absent(case):
            expect("6 the rule's cases were measured", True, "")
    for u in uses:
        if u.get("kind") not in OP or granted_from is None:
            continue
        op, pkg = OP[u["kind"]], u["pkg"]
        row = {"case": u.get("case", ""), "pkg": pkg, "where": u.get("where", ""), "kind": u["kind"], "result": u.get("result", ""), "silence": silence(u)}
        if u.get("result") != "ok":
            # A use Android refused: whether the record holds an access of it all the same.
            around = int(u.get("open") or 0) or u["logged"]
            if around < granted_from:
                continue
            last = newest(record.at(op, u["logged"] + TOLERANCE_MS).get(pkg, {"states": []}))
            row["note"] = "refused by Android, " + ("an access left" if last and last[0] >= around - 3 * TOLERANCE_MS else "no access left")
            rows.append(row)
            continue
        start, end_lo, end_hi = span(u)
        if start < granted_from:
            continue
        ran = record.running(op, pkg, start, end_hi)
        seen = bool(ran)
        what = f"{row['case']} {pkg} {u['kind']} (silence: {row['silence']})"
        is_judged = row["case"] not in RULE_CASES
        if is_judged:
            expect("3 the entry runs during each session", seen, f"{what}: never running in its {end_hi - start} ms")
        if seen:
            row["running_seen_ms"] = ran[0][0] - start
            row["running_not_yet_ms"] = "-" if ran[0][1] is None else ran[0][1] - start
            held_ms = sum(max(0, min(b if b is not None else end_hi, end_hi) - max(a, start)) for a, _, b in ran)
            row["running_share"] = round(held_ms / max(1, end_hi - start), 2)
            row["stretches"] = len(ran)
            late["start"].append(max(0, ran[0][0] - start))
        after = record.at(op, end_hi + TOLERANCE_MS).get(pkg)
        ok = matches(after, start, end_lo, end_hi, sdk) if after else False
        row["matched"], row["matched_whole"] = ok, matches_whole(after, start, end_lo, sdk) if after else False
        if after:
            row["states"] = after["raw"]
            a, b = stretch(after, sdk) or (None, None)
            row["last_access_ms"] = "-" if a is None else a - start
            row["last_end_ms"] = "-" if b is None else b - end_hi
            if newest(after) and newest(after)[1] < 0 and not after["running"]:
                row["note"] = f"impossible duration {newest(after)[1]} ms"
        if u["kind"] == "camera" and int(u.get("cut_at") or 0) > 0:
            row["note"] = f"cut by Android {int(u['cut_at']) - int(u['open'])} ms after its open"
        if is_judged:
            expect("3 the entry matches each session within 1 s after its end", ok,
               f"{what}: {'still running' if after and after['running'] else 'last access'} {row.get('last_access_ms', '-')} ms from its start, "
               f"ended {row.get('last_end_ms', '-')} ms from its end" + (f", {row['note']}" if row.get("note") else ""))
        if row["silence"] in ("some", "all"):
            # The sound Android gave it, by the fixture's own reading, against how long the record ran.
            own = [(int(x.split(":", 1)[0]), x.endswith(":true")) for x in u["silenced"].split("|") if ":" in x]
            sound = sum((own[i + 1][0] if i + 1 < len(own) else end_lo) - (t if i else start) for i, (t, silent) in enumerate(own) if not silent)
            ran_ms = held_ms if seen else 0
            row["follows"] = "sound" if abs(ran_ms - sound) <= 600 else ("session" if ran_ms >= end_lo - start - 600 else "neither")
        # When the ended use first read as ended: the first reading after its end in which the entry no longer runs.
        for at, prev, app, entry in record.changes.get(op, []):
            if app == pkg and at >= end_lo - 200 and entry is not None and matches(entry, start, end_lo, end_hi, sdk):
                row["ended_seen_ms"] = at - end_hi
                row["ended_not_yet_ms"] = "-" if prev is None else prev - end_hi
                late["end"].append(max(0, at - end_hi))
                break
        rows.append(row)
    for edge, what in (("start", "running after a use's start"), ("end", "ended, with its duration, after a use's end")):
        if late[edge]:
            v = sorted(late[edge])
            facts.append(f"how late the record shows a use {what}: median {v[len(v) // 2]} ms, most {v[-1]} ms, of {len(v)} (readings 50 to 500 ms apart)")

    # The sessions and the record side by side (question 5): facts alone.
    fits, alone = [], {c[0] for c in base.CASES if c[1]} | {"ops-ungranted"}
    edges = {(t.get("kind"), t["at"]): t for t in timeline if t["what"] == "sensor-ops-edge" and "at" in t}
    for s in sessions:
        opened, closed = edges.get((s["kind"], s["start"])), edges.get((s["kind"], s["end"]))
        if granted_from is None or s["start"] < granted_from or opened is None or s["end"] is None or closed is None:
            continue
        op, made = OP[s["kind"]], mapped.get(s["n"])
        truth = made["pkg"] if made else None
        row = {"session": s["n"], "kind": s["kind"], "case": made["case"] if made else "-", "app": truth or "-",
               "first_candidate": s["cands"][0][0] if s["cands"] else "-"}
        # A phone's dump keeps the record's changes only around the fixture's own uses (check.py's phone_filter), so an
        # app that ran since before is known from the reading's number alone: it counts, unnamed.
        shown = len(fit(record.at(op, int(opened["read"])), lambda e: e["running"])) if opened.get("read", "-").isdigit() else 0
        unseen = [f"unseen{i + 1}" for i in range(int(opened["running"]) - shown)] if opened.get("running", "-").isdigit() else []
        first = int(opened["read"]) if opened.get("read", "-").isdigit() else None
        ran = (first, fit(record.at(op, first), lambda e: e["running"])) if first is not None else None
        for delay in DELAYS:
            t_open = int(opened["read"]) if delay == 0 and opened.get("read", "-").isdigit() else s["start"] + delay
            t_close = int(closed["read"]) if delay == 0 and closed.get("read", "-").isdigit() else s["end"] + delay
            at_open = fit(record.at(op, t_open), lambda e: e["running"]) + unseen
            at_close = fit(record.at(op, t_close), lambda e: matches(e, s["start"], s["end"], s["end"], sdk))
            by_rule = {"open": rule_open(record.at(op, t_open), s, t_open, delay == 0, sdk), "close": rule_close(record.at(op, t_close), s, ran, sdk)}
            for edge, apps in by_rule.items():
                # An app that ran unseen since before cannot be ruled out: it counts wherever one is named.
                apps = apps + unseen if isinstance(apps, list) and apps else apps
                row[f"rule_{edge}_{delay}"], row[f"rule_{edge}_{delay}_apps"] = judge(apps, truth), "-" if isinstance(apps, str) else ",".join(apps) or "-"
            row[f"open_{delay}"], row[f"open_{delay}_apps"] = judge(at_open, truth), ",".join(at_open) or "-"
            row[f"close_{delay}"], row[f"close_{delay}_apps"] = judge(at_close, truth), ",".join(at_close) or "-"
        fits.append(row)
    for group, chosen in (("one app at a time", [r for r in fits if r["case"] in alone]),
                          ("two apps at once or a call", [r for r in fits if r["case"] not in alone and r["case"] not in RULE_CASES and r["case"] != "-"]),
                          ("the rule's own cases", [r for r in fits if r["case"] in RULE_CASES]),
                          ("sessions the fixture did not make", [r for r in fits if r["case"] == "-"])):
        if not chosen:
            continue
        for prefix, rule in (("", ""), ("rule_", " by the proposed rule")):
            for edge in ("open", "close"):
                for delay in DELAYS:
                    n = {}
                    for r in chosen:
                        n[r[f"{prefix}{edge}_{delay}"]] = n.get(r[f"{prefix}{edge}_{delay}"], 0) + 1
                    facts.append(f"fits{rule}, {group}, {edge} +{delay} ms: " + ", ".join(f"{k} {v}" for k, v in sorted(n.items())) + f", of {len(chosen)}")
        wrong = sorted({a for r in chosen for d in DELAYS for e in ("open", "close") for a in r[f"{e}_{d}_apps"].split(",")
                        if a != "-" and a != r["app"]})
        if wrong:
            facts.append(f"fits, {group}: other apps whose entry fitted a session: {', '.join(wrong)}")
    known = [r for r in fits if r["app"] != "-"]
    if known:
        told = [r[f"rule_{e}_{d}"] for r in known for e in ("open", "close") for d in DELAYS]
        facts.append(f"the proposed rule, over {len(known)} sessions at 8 moments each: another app named alone {told.count('one-wrong')}, "
                     f"apps named without the session's own {told.count('several-without')}")
        silent = sum(r["rule_close_1000"] == "silent" for r in known)
        facts.append(f"the proposed rule at the close (+1000 ms): the session's app alone {sum(r['rule_close_1000'] == 'one-right' for r in known)}, among several "
                     f"{sum(r['rule_close_1000'] == 'several-with' for r in known)}, none {sum(r['rule_close_1000'] == 'none' for r in known)}, silent throughout {silent}")
    for r in fits:
        if r["case"] in RULE_CASES:
            facts.append(f"  {r['case']}, {r['kind']} of {r['app']}: as written, open {r['open_0_apps']}, 1 s after {r['open_1000_apps']}, close {r['close_0_apps']}, "
                         f"1 s after {r['close_1000_apps']}; by the proposed rule, open {r['rule_open_0']} {r['rule_open_0_apps']}, 1 s after {r['rule_open_1000']} "
                         f"{r['rule_open_1000_apps']}, close {r['rule_close_0_apps']}, 1 s after {r['rule_close_1000']} {r['rule_close_1000_apps']}")
    for u in uses:
        if u.get("kind") == "report":
            facts.append(f"  {u.get('case')}: {u.get('pkg')} reports a use of its own ({u.get('act')}): {u.get('result')} mode={u.get('mode', '-')}")
    unread = sum(s["end"] is not None and granted_from is not None and s["start"] >= granted_from
                 and ((s["kind"], s["start"]) not in edges or (s["kind"], s["end"]) not in edges) for s in sessions)
    if unread:
        facts.append(f"sessions with no reading at their open or close, so not among the fits: {unread}")
    named = [r for r in fits if r["rule_close_1000"] == "one-right"]
    if named:
        facts.append(f"the inferred first candidate was the app the record named (by the proposed rule, the close, +1000 ms): "
                     f"{sum(r['first_candidate'] == r['app'] for r in named)} of {len(named)}")

    # 4: the clipboard.
    clip_rows = []
    for case, (act, app, on10, later, is_judged) in CLIP.items():
        if case not in cases:
            continue
        app = app or keyboard
        u = next((u for u in uses if u.get("case") == case and u.get("kind") == "clip" and u.get("act") == act), None)
        after = entries.get((f"{case}-after", "read_clipboard"))
        answered = answers.get((f"{case}-after", "read_clipboard"), {}).get("result") == "ok"
        expected = on10 if sdk < 30 else later
        row = {"case": case, "app": app or "-", "act": act, "expected": {True: "entry", False: "none", None: "-"}[expected], "judged": is_judged}
        key = "4 the clipboard's entries as the design states them"
        # What makes the case the one it is named: focus in front, none in the background, and what the clipboard gave.
        meant = u is not None and answered and u.get("result") == "ok"
        if meant and case.endswith("-front"):
            meant = u.get("focus") == "true" and (act != "read" or u.get("got") == "clip")
        elif meant and case == "clip-read-back":
            meant = u.get("got") == "none"
        if not meant:
            row["seen"] = "not measured"
            if is_judged:
                expect(key, False, f"{case}: not measured ({'no line of the act' if u is None else 'focus=' + u.get('focus', '-') + ' got=' + u.get('got', '-')}, "
                                   f"the record {'answered' if answered else 'not read'})")
        else:
            last = newest(after.get(app, {"states": []})) if after else None
            # Of this act, not of one before it: the fixture's times and Android's are of one clock.
            left = last is not None and int(u["at"]) <= last[0] <= int(u.get("end") or u["at"]) + 2000
            row["seen"], row["got"], row["changes"] = "entry" if left else "none", u.get("got", "-"), u.get("changes", "-")
            row["after_ms"] = last[0] - int(u["at"]) if left else "-"
            if is_judged:
                expect(key, left == expected, f"{case}: {row['seen']} for {app}, expected {row['expected']} on Android {run.get('release', '?')}")
        if case == "clip-keyboard" and meant and after:
            row["others"] = ",".join(sorted(name for name, e in after.items() if name != u["pkg"] and newest(e)
                                            and int(u["at"]) <= newest(e)[0] <= int(u.get("end") or u["at"]) + 2000)) or "-"
            facts.append(f"after the copy, every app with an entry of it: {row['others']}")
        clip_rows.append(row)
        facts.append(f"clipboard {case}: {row['seen']} for {row['app']} (got={row.get('got', '-')} changes={row.get('changes', '-')}), "
                     f"{'the design states' if is_judged else 'the code as read says'} {row['expected']}")

    # 5: the grant.
    before = found["grant"].get("granted", {})
    for label, case in (("update", "grant-update"), ("reset", "grant-reset"), ("hibernate", "grant-hibernate"), ("reboot", "grant-reboot")):
        if case not in cases:
            continue
        state, a = found["grant"].get(label), answers.get((label, "record_audio"))
        if state is None:
            if label in ("update", "reboot"):
                expect(f"5 the grant holds across {'an update' if label == 'update' else 'a restart'}", False, "not measured")
            elif sdk >= (30 if label == "reset" else 31):
                expect("5 the reset and hibernation were measured", False, f"{label}: not measured")
            else:
                facts.append(f"grant, {label}: not on this version")
            continue
        if label in ("reset", "hibernate"):
            expect("5 the reset and hibernation were measured", a is not None, f"{label}: not measured, the app gave no reading")
        read = f"{a.get('result')} with {a.get('entries')} entries, grant={a.get('grant')}" if a else "not read"
        control, asleep = found["control"].get(label, {}), found["hibernation"].get(label, {})
        facts.append(f"grant, {label}: {state.get('shell')} by Android's package service, version {state.get('version')}, "
                     f"stopped {state.get('stopped')}; the app reads {read}"
                     + (f"; the control's microphone: {control.get('first')}, {control.get('second')}" if control else "")
                     + (f"; hibernated: {asleep.get('state')}" if asleep else ""))
        # The app's own check and the record's answer decide; the package service must not say otherwise (`absent` where its
        # dump lists no line of the permission).
        holds = state.get("shell") != "denied" and a is not None and a.get("grant") == "true" and a.get("result") == "ok"
        if label == "update":
            raised = state.get("version", "0").isdigit() and before.get("version", "0").isdigit() and int(state["version"]) > int(before["version"])
            expect("5 the grant holds across an update", holds and raised, f"{state.get('shell')}, version {before.get('version')} to {state.get('version')}, the app reads {read}")
        elif label == "reboot":
            expect("5 the grant holds across a restart", holds,
                   f"{state.get('shell')}, the app reads {read}" if a else f"not measured: the app gave no reading (Android's package service says {state.get('shell')})")
            how = found["restart"]
            facts.append(f"the restart: {how.get('reason', 'by adb reboot, under Android')}; the VPN consent the run had given: {how.get('consent', 'not read')}")
            kept = entries.get(("reboot", "record_audio"), {})
            facts.append("the record after the restart: " + ", ".join(
                f"{app.rsplit('.', 1)[-1]} {'its last access kept' if newest(kept.get(app, {'states': []})) else 'no access'}" for app in (FIX, FIX2)))
        elif label == "reset":
            facts.append("grant, reset: " + ("the reset ran: the control lost its microphone permission" if "denied" in (control.get("first"), control.get("second"))
                                             else "the control kept its microphone permission, so nothing shows that the reset ran"))
        elif label == "hibernate" and asleep.get("state") != "true":
            facts.append("grant, hibernate: Android does not say the app was hibernated, so this says nothing of hibernation")

    for t in timeline:
        if t["what"] == "sensor-ops-stats":
            facts.append(f"readings of {t.get('op')}: {t.get('readings')}, {t.get('failed')} failed, median {t.get('median_us')} us, "
                         f"95 % within {t.get('p95_us')} us, most {t.get('max_us')} us")
    # An expectation whose cases ran and which counted nothing was not measured, and is not met.
    wanted = []
    if "ops-ungranted" in cases:
        wanted += ["2 the app sees that it does not hold the grant", "2 refused without the grant, or own entries alone"]
    if "ops-grant" in cases:
        wanted += ["1 the app sees the grant once adb gave it"]
    if "ops-all" in cases:
        wanted += ["1 with the grant each operation answers", "1 every app's entry is there"]
        wanted += ["1 the calls' and the wake word's operations answer (Android 12 and later)"] if sdk >= 31 else []
    if cases & {c[0] for c in base.CASES}:
        wanted += ["3 the entry runs during each session", "3 the entry matches each session within 1 s after its end"]
    for key in wanted:
        if key not in judged:
            judged[key] = [0, 0]
            problems.append(f"{key}: not measured")

    write = base.write_tsv
    write(os.path.join(out, "record.tsv"), rows, ["case", "pkg", "where", "kind", "result", "silence", "running_seen_ms", "running_not_yet_ms", "running_share",
          "stretches", "ended_seen_ms", "ended_not_yet_ms", "last_access_ms", "last_end_ms", "matched", "matched_whole", "follows", "states", "note"])
    write(os.path.join(out, "fits.tsv"), fits, ["session", "kind", "case", "app", "first_candidate"] +
          [f"{e}_{d}{x}" for e in ("open", "close") for d in DELAYS for x in ("", "_apps")] +
          [f"rule_{e}_{d}{x}" for e in ("open", "close") for d in DELAYS for x in ("", "_apps")])
    write(os.path.join(out, "clip.tsv"), clip_rows, ["case", "app", "act", "expected", "judged", "seen", "after_ms", "got", "changes", "others"])
    whole = [r for r in rows if "matched_whole" in r and r["case"] not in RULE_CASES]
    if whole:
        facts.append(f"the last access is the whole session, not its last part: {sum(r['matched_whole'] is True for r in whole)} of {len(whole)}")
    silent = [r for r in whole if r["silence"] == "all"]
    if silent:
        facts.append(f"of the {len(silent)} recordings Android gave silence throughout, {sum('running_seen_ms' in r for r in silent)} ran in the record "
                     f"and {sum(r['matched'] is True for r in silent)} matched after")
    refused = [r for r in rows if r.get("note", "").startswith("refused")]
    follows = [r["follows"] for r in rows if r.get("follows") and r["case"] not in RULE_CASES]
    if follows:
        facts.append(f"recordings Android silenced, in part or whole: {len(follows)}; the record ran with the sound {follows.count('sound')}, through the "
                     f"silence too {follows.count('session')}, neither {follows.count('neither')}")
    unmatched = [r for r in rows if r.get("matched") is False and r["case"] not in RULE_CASES]
    if unmatched:
        why = {"recordings Android silenced": lambda r: r["silence"] in ("some", "all"),
               "cameras Android cut": lambda r: r.get("note", "").startswith("cut by Android"),
               "with an impossible duration": lambda r: r.get("note", "").startswith("impossible")}
        facts.append(f"sessions the entry did not match: {len(unmatched)}, of which " + ", ".join(f"{k} {sum(map(f, unmatched))}" for k, f in why.items())
                     + f", none of these {sum(not any(f(r) for f in why.values()) for r in unmatched)}")
    if refused:
        facts.append(f"uses Android refused: {len(refused)}, of which the record holds an access for {sum(r['note'].endswith(', an access left') for r in refused)}")
    lines = [f"run {run.get('run', '')} kind {run.get('kind', '?')} sdk {run.get('sdk', '?')} release {run.get('release', '?')} model {run.get('model', '?')}",
             f"build {run.get('build', '?')}"]
    for key in sorted(judged):
        got, of = judged[key]
        lines.append(f"{'PASS' if of and got == of else 'FAIL'} {key}: {got} of {of}")
    lines += [f"fact {x}" for x in facts] + [f"problem {p}" for p in problems]
    with open(os.path.join(out, "ops-summary.txt"), "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    if not quiet:
        print("\n".join(lines))
    return 3 if problems else 0


# --- The self-test: a made-up run that meets every expectation, on Android 10 and on 15, and each expectation broken. ---

T0 = 1_766_000_000_000
ADVANCED = "org.visadahyu.datapavan.advanced"


# The cases of the made-up run: those whose lines it holds.
MADE = [c for c in cases_for("emulator") if c not in USES or c in ("ops-ungranted", "act-mic", "act-camera", "bg-camera", "two-mic-on")]


def made_up(sdk):
    """The files of a made-up run, by name, each a list of lines."""
    old = sdk < 30
    refuses = sdk < 31
    run = [f"run r1", "kind emulator", f"sdk {sdk}", f"release {10 if old else 15}", f"advanced {ADVANCED}", "uid_fixture 10100", "uid_second 10101",
           "uid_advanced 10050", "cases " + ",".join(MADE), "keyboard com.example.keys",
           "grant granted shell=granted version=2 stopped=false", "grant update shell=granted version=3 stopped=false",
           "control update first=granted second=granted", "grant reboot shell=granted version=3 stopped=false",
           "restart reason=reboot consent=allow"]
    if not old:
        run += ["grant reset shell=granted version=3 stopped=true", "control reset first=denied second=denied",
                "grant hibernate shell=granted version=3 stopped=true", "hibernation hibernate state=true"]

    def fx(text):
        return f"{T0 // 1000}.{T0 % 1000:03d}  100  101 I SensorFixture: fixture run=r1 {text}"

    def mic(case, pkg, session, start, end, silenced="false"):
        return fx(f"case={case} pkg={pkg} where=activity kind=mic source=MIC session={session} start={start - 10} started={start} end={end} "
                  f"stopped={end + 10} silenced={start + 100}:{silenced} bytes=1 nonzero=0 result=ok")

    fixture = [mic("ops-ungranted", FIX, 5, T0, T0 + 3000), mic("ops-ungranted", FIX2, 6, T0 + 5000, T0 + 8000)]
    for op in ("record_audio", "camera", "read_clipboard"):
        fixture.append(fx(f"case=ops-ungranted pkg={FIX} where=activity kind=ops op={op} holds=false at={T0 + 9000} " +
                          ("result=refused error=SecurityException:x" if refuses else f"result=ok own={int(op == 'record_audio')} others=0")))
    s1, s2, s3, s4 = T0 + 20_000, T0 + 40_000, T0 + 42_000, T0 + 60_000
    fixture += [mic("act-mic", FIX, 11, s1, s1 + 4000), mic("two-mic-on", FIX2, 12, s2, s2 + 6000, "true"), mic("two-mic-on", FIX, 13, s3, s3 + 2000),
                fx(f"case=act-camera pkg={FIX} where=activity kind=camera camera=0 open={s4} opened={s4 + 100} close={s4 + 4000} closed={s4 + 4100} "
                   f"cut=- cut_at=0 result=ok"),
                fx(f"case=bg-camera pkg={FIX} where=background kind=camera camera=0 open={T0 + 70_000} opened=0 close=0 closed=0 cut=- cut_at=0 "
                   f"result=refused error=x")]
    c = {name: T0 + 100_000 + 10_000 * i for i, name in enumerate(CLIP)}
    for case, (act, app, on10, later, _) in CLIP.items():
        pkg = FIX if app else FIX2
        got = {"clip-read-front": "clip", "clip-read-back": "none", "clip-has-front": "yes", "clip-has-back": "yes", "clip-change-front": "told",
               "clip-change-back": "not-told", "clip-keyboard": "set"}[case]
        fixture.append(fx(f"case={case} pkg={pkg} where=activity kind=clip act={act} focus={'false' if case.endswith('back') else 'true'} at={c[case]} "
                          f"end={c[case] + 1000} got={got} changes={int(got == 'told')} first_change=0 result=ok"))

    def ended(state, begin, duration):
        """An access that ended, as the version stamps it: Android 10 with its end, later ones with its start."""
        return f"{state}:{begin + duration if old else begin}:{duration}"

    def session(n, kind, key, start, end, app, silenced="false"):
        return (f"sensor-session n={n} kind={kind} key={key} source=MIC start={start} end={end} silenced={start}:{silenced} screen_start=on lock_start=unlocked "
                f"mode_start=NORMAL screen_end=on lock_end=unlocked mode_end=NORMAL candidates={app}/in-use/granted/2 candidates_end={app}/in-use/granted/2")

    def change(at, op, app, running, states, prev=100):
        return f"sensor-ops-change at={at} prev={at - prev} op={op} app={app} uid=1 mode=0 running={'true' if running else 'false'} fg=- bg=- states={states}"

    def edge(at, kind, running=0):
        return f"sensor-ops-edge at={at} kind={kind} read={at + 5} grant=true running={running} took_us=900"

    observer = [
        f"sensor-ops-grant at={T0 + 100} granted=false", f"sensor-ops-grant at={T0 + 10_000} granted=true",
        # act-mic: running 80 ms after its start; the app left the screen after 3 s, so its last access is the last second.
        session(1, "mic", 11, s1 + 20, s1 + 4020, FIX), edge(s1 + 20, "mic"), edge(s1 + 4020, "mic"),
        change(s1 + 80, "record_audio", FIX, True, f"200:{s1 + 5}:75"), change(s1 + 3100, "record_audio", FIX, True, f"{ended(200, s1 + 5, 2995)},400:{s1 + 3000}:100"),
        change(s1 + 4060, "record_audio", FIX, False, f"{ended(200, s1 + 5, 2995)},{ended(400, s1 + 3000, 1010)}"),
        # Two at once: both run while the second is open.
        session(2, "mic", 12, s2 + 20, s2 + 6020, FIX2, "true"), edge(s2 + 20, "mic", 1), edge(s2 + 6020, "mic"),
        session(3, "mic", 13, s3 + 20, s3 + 2020, FIX), edge(s3 + 20, "mic", 2), edge(s3 + 2020, "mic", 1),
        change(s2 + 22, "record_audio", FIX2, True, f"400:{s2 + 5}:17"), change(s3 + 22, "record_audio", FIX, True, f"200:{s3 + 5}:17"),
        change(s3 + 2022, "record_audio", FIX, False, ended(200, s3 + 5, 2005)), change(s2 + 6022, "record_audio", FIX2, False, ended(400, s2 + 5, 6005)),
        session(4, "camera", 0, s4 + 50, s4 + 4150, FIX), edge(s4 + 50, "camera"), edge(s4 + 4150, "camera"),
        change(s4 + 300, "camera", FIX, True, f"200:{s4 + 150}:150"), change(s4 + 4120, "camera", FIX, False, ended(200, s4 + 150, 3900)),
        "sensor-ops-stats op=record_audio readings=100 failed=0 median_us=900 p95_us=2000 max_us=9000",
    ]
    ops = []

    def answer(label, op, holds, result="ok", found=(), pid=7, error=""):
        ops.append(f"sensor-ops-read label={label} at={T0} pid={pid} grant={'true' if holds else 'false'} forced={'false' if holds else 'true'} op={op} "
                   f"result={result} form=String[] took_us=900 entries={len(found)}{error} sdk={sdk}")
        for app, states in found:
            ops.append(f"sensor-ops-entry label={label} at={T0} op={op} app={app} uid=1 mode=0 running=false fg=- bg=- states={states}")

    for op in ("record_audio", "camera", "read_clipboard"):
        answer("ungranted", op, False, "refused" if refuses else "ok", error=" error=SecurityException:x" if refuses else "")
    recorded = [(FIX, f"200:{T0}:3000"), (FIX2, f"200:{T0}:3000"), ("com.example.other", "-")]
    answer("granted", "record_audio", True, found=recorded)
    answer("all", "record_audio", True, found=recorded)
    answer("all", "camera", True, found=[(FIX, f"200:{T0}:3000")])
    answer("all", "read_clipboard", True, found=[(FIX, f"200:{T0}:-1")])
    for op in ("phone_call_microphone", "phone_call_camera", "record_audio_hotword"):
        answer("all", op, True, "unknown-op" if refuses else "ok")
    for case, (act, app, on10, later, _) in CLIP.items():
        left = on10 if old else later
        answer(f"{case}-after", "read_clipboard", True, found=[(app or "com.example.keys", f"200:{c[case] + (3 if left else -9000)}:-1")])
    for label in ("update", "reboot") + (() if old else ("reset", "hibernate")):
        answer(label, "record_audio", True, found=recorded)
    dump = ["Current AppOps Service state:"]
    for app in (FIX, FIX2, "com.example.other"):
        dump += ["  Uid u0a1:", "    state=cch", f"    Package {app}:", "      RECORD_AUDIO (allow): ", "        null=[", "          Access: [top-s] 2026"]
    one = ["Current AppOps Service state:", "  Uid u0a1:", f"    Package {FIX}:"]
    return {"run.txt": run, "fixture.log": fixture, "observer.txt": observer, "ops.txt": ops, "appops-record_audio.txt": dump,
            "appops-camera.txt": one + ["      CAMERA (allow): "], "appops-read_clipboard.txt": one + ["      READ_CLIPBOARD (allow): "]}


def run_made_up(files):
    with tempfile.TemporaryDirectory() as out:
        for name, lines in files.items():
            with open(os.path.join(out, name), "w", encoding="utf-8") as f:
                f.write("\n".join(lines) + "\n")
        base.check(out, quiet=True)
        code = check(out, quiet=True)
        with open(os.path.join(out, "ops-summary.txt"), encoding="utf-8") as f:
            summary = f.read()
        tables = {}
        for name in ("record.tsv", "fits.tsv", "clip.tsv"):
            with open(os.path.join(out, name), encoding="utf-8", newline="") as f:
                tables[name] = list(csv.DictReader(f, delimiter="\t", quoting=csv.QUOTE_NONE))
        return code, summary, tables


def self_test():
    for sdk in (29, 35):
        code, summary, tables = run_made_up(made_up(sdk))
        assert code == 0 and "FAIL" not in summary and "problem" not in summary, summary
        for line in ("PASS 1 every app's entry is there: 7 of 7", "PASS 2 refused without the grant, or own entries alone: 6 of 6",
                     "PASS 3 the entry runs during each session: 4 of 4", "PASS 3 the entry matches each session within 1 s after its end: 4 of 4",
                     "PASS 4 the clipboard's entries as the design states them: 4 of 4", "PASS 5 the grant holds across an update: 1 of 1",
                     "PASS 5 the grant holds across a restart: 1 of 1", "fact the grant was seen by the running process, with no restart",
                     "fact the last access is the whole session, not its last part: 3 of 4",
                     "fact of the 1 recordings Android gave silence throughout, 1 ran in the record and 1 matched after",
                     "fact uses Android refused: 1, of which the record holds an access for 0",
                     "fact fits, one app at a time, open +0 ms: none 2, of 2", "fact fits, one app at a time, open +250 ms: one-right 2, of 2",
                     "fact fits, one app at a time, close +1000 ms: one-right 2, of 2",
                     "fact fits, two apps at once or a call, open +0 ms: one-right 1, several-with 1, of 2",
                     "fact fits by the proposed rule, two apps at once or a call, close +1000 ms: " + ("one-right 1, several-with 1, of 2" if sdk < 31 else "several-with 1, silent 1, of 2"),
                     "fact the proposed rule, over 4 sessions at 8 moments each: another app named alone 0, apps named without the session's own 0",
                     "fact recordings Android silenced, in part or whole: 1; the record ran with the sound 0, through the silence too 1, neither 0",
                     "fact the restart: reboot; the VPN consent the run had given: allow"):
            assert line in summary, f"self-test: '{line}' not in:\n{summary}"
        assert ("the calls' and the wake word's operations answer" in summary) == (sdk >= 31), summary
        assert ("the reset ran: the control lost its microphone permission" in summary) == (sdk >= 30), summary
        first = next(r for r in tables["record.tsv"] if r["case"] == "act-mic")
        # The fixture's own start is 0 here: running was read 80 ms after it, and not yet 20 ms before.
        assert (first["running_seen_ms"], first["running_not_yet_ms"], first["matched"], first["matched_whole"]) == ("80", "-20", "True", "False"), first
        assert [r["seen"] for r in tables["clip.tsv"]][:4] == (["entry"] * 4 if sdk < 30 else ["entry", "none", "none", "none"]), tables["clip.tsv"]

    def broken(sdk, name, edit, expected):
        files = made_up(sdk)
        lines = "\n".join(files[name])
        changed = edit(lines)
        assert changed != lines, f"self-test: the mutation for '{expected}' changed nothing"
        files[name] = changed.split("\n")
        code, summary, _ = run_made_up(files)
        assert code == 3 and expected in summary, f"self-test: '{expected}' not in:\n{summary}"

    def without(pattern):
        return lambda text: "\n".join(l for l in text.split("\n") if not re.search(pattern, l))

    def swap(a, b, count=-1):
        return lambda text: text.replace(a, b, count)

    s1, s4 = T0 + 20_000, T0 + 60_000
    # Each expectation broken, one at a time.
    broken(35, "ops.txt", without(rf"label=all .*op=record_audio app={re.escape(FIX2)} "), "FAIL 1 every app's entry is there: 5 of 7")
    broken(35, "ops.txt", without(r"label=all .*app=com\.example\.other "), "record_audio: the shell's dump lists com.example.other, the answer does not")
    broken(35, "appops-camera.txt", lambda t: "Current AppOps Service state:", "camera: the shell's dump was not read")
    broken(35, "ops.txt", swap("grant=true forced=false op=camera result=ok", "grant=true forced=false op=camera result=hidden"), "FAIL 1 with the grant each operation answers: 2 of 3")
    broken(35, "ops.txt", swap("op=record_audio_hotword result=ok", "op=record_audio_hotword result=unknown-op"), "FAIL 1 the calls' and the wake word's operations answer (Android 12 and later): 2 of 3")
    broken(35, "ops.txt", swap("label=granted at=%d pid=7 grant=true" % T0, "label=granted at=%d pid=7 grant=false" % T0), "FAIL 1 the app sees the grant once adb gave it: 0 of 1")
    broken(35, "ops.txt", swap("grant=false forced=true op=camera", "grant=true forced=true op=camera"), "FAIL 2 the app sees that it does not hold the grant: 2 of 3")
    broken(29, "ops.txt", swap("op=record_audio result=refused", "op=record_audio result=ok"), "Advanced, record_audio: ok on Android 10, not refused")
    broken(35, "ops.txt", lambda t: t + f"\nsensor-ops-entry label=ungranted at={T0} op=camera app={FIX} uid=1 mode=0 running=false fg=- bg=- states=200:1:1",
           "Advanced, camera: ok, entries of 1 other apps")
    broken(35, "fixture.log", swap("own=1 others=0", "own=1 others=3"), "the fixture, record_audio: ok, 1 own and 3 of other apps")
    broken(35, "fixture.log", swap("own=1 others=0", "own=0 others=0"), "the fixture, record_audio: ok, 0 own and 0 of other apps")
    broken(29, "fixture.log", swap("op=camera holds=false at=%d result=refused" % (T0 + 9000), "op=camera holds=false at=%d result=ok" % (T0 + 9000)), "the fixture, camera: ok")
    broken(35, "observer.txt", without(r"^sensor-ops-change .* op=camera "), "FAIL 3 the entry runs during each session: 3 of 4")
    # An entry that ended two seconds before its session, one whose access is from before it, and one still running after.
    broken(35, "observer.txt", swap(f"200:{s4 + 150}:3900", f"200:{s4 + 150}:1900"), "FAIL 3 the entry matches each session within 1 s after its end: 3 of 4")
    broken(35, "observer.txt", swap(f"200:{s1 + 5}:2995,400:{s1 + 3000}:1010", f"200:{s1 - 1500}:5510"), "FAIL 3 the entry matches each session within 1 s after its end: 3 of 4")
    broken(35, "observer.txt", without(rf"at={s4 + 4120} "), "act-camera org.visadahyu.lab.sensorfixture camera (silence: -): still running")
    # Android 10 stamps an access that ended with its end, later versions with its start: the one read as the other is no
    # match, and a duration that cannot be is none either (the first run's act-mic-screenoff on Android 10).
    broken(29, "observer.txt", swap(f"200:{s4 + 4050}:3900", f"200:{s4 + 150}:3900"), "FAIL 3 the entry matches each session within 1 s after its end: 3 of 4")
    broken(35, "observer.txt", swap(f"200:{s4 + 150}:3900", f"200:{s4 + 4050}:3900"), "FAIL 3 the entry matches each session within 1 s after its end: 3 of 4")
    broken(29, "observer.txt", swap(f"200:{s4 + 4050}:3900", f"200:{s4 + 4050}:-1797905661277"),
           "act-camera org.visadahyu.lab.sensorfixture camera (silence: -): last access - ms from its start, ended -50 ms from its end, impossible duration -1797905661277 ms")
    # A record that ends where Android silenced the recording (Android 12 and later): the expectation is not met, and the
    # run says why.
    s2 = T0 + 40_000
    follows = lambda t: t.replace(f"at={s2 + 6022} prev={s2 + 5922}", f"at={s2 + 150} prev={s2 + 50}").replace(f"400:{s2 + 5}:6005", f"400:{s2 + 5}:100")
    broken(35, "observer.txt", follows, "FAIL 3 the entry matches each session within 1 s after its end: 3 of 4")
    broken(35, "observer.txt", follows, "fact recordings Android silenced, in part or whole: 1; the record ran with the sound 1, through the silence too 0, neither 0")
    broken(35, "observer.txt", follows, "fact sessions the entry did not match: 1, of which recordings Android silenced 1, cameras Android cut 0, with an impossible duration 0, none of these 0")
    # A camera Android cut before it streamed (Android 12, the second run): no entry, and the run says why; one it did not
    # cut is a miss nothing explains.
    files = made_up(35)
    files["fixture.log"] = [l.replace("cut=- cut_at=0 result=ok", f"cut=error-4 cut_at={s4 + 30} result=ok") for l in files["fixture.log"]]
    files["observer.txt"] = [l for l in files["observer.txt"] if " op=camera " not in l]
    code, summary, _ = run_made_up(files)
    assert code == 3 and "did not match: 1, of which recordings Android silenced 0, cameras Android cut 1, with an impossible duration 0, none of these 0" in summary, summary
    broken(35, "observer.txt", without(r"^sensor-ops-change .* op=camera "), "cameras Android cut 0, with an impossible duration 0, none of these 1")
    # The record late by more than the second allowed.
    broken(35, "observer.txt", swap(f"at={s4 + 4120} prev={s4 + 4020}", f"at={s4 + 5200} prev={s4 + 5100}"), "FAIL 3 the entry matches each session within 1 s after its end: 3 of 4")
    clip = {name: T0 + 100_000 + 10_000 * i for i, name in enumerate(CLIP)}
    broken(35, "ops.txt", swap(f"200:{clip['clip-read-front'] + 3}:-1", "-"), "clip-read-front: none for org.visadahyu.lab.sensorfixture, expected entry")
    for case in ("clip-read-back", "clip-has-front", "clip-has-back"):
        broken(35, "ops.txt", swap(f"200:{clip[case] - 9000}:-1", f"200:{clip[case] + 5}:-1"), f"{case}: entry for {FIX}, expected none")
        broken(29, "ops.txt", swap(f"200:{clip[case] + 3}:-1", f"200:{clip[case] - 9000}:-1"), f"{case}: none for {FIX}, expected entry")
    # The entry of an earlier act is no entry of this one.
    broken(35, "ops.txt", swap(f"200:{clip['clip-read-front'] + 3}:-1", f"200:{clip['clip-read-front'] - 1}:-1"), "clip-read-front: none for")
    broken(35, "fixture.log", swap("act=read focus=true", "act=read focus=false"), "clip-read-front: not measured (focus=false got=clip")
    broken(35, "fixture.log", swap(f"act=read focus=false at={clip['clip-read-back']} end={clip['clip-read-back'] + 1000} got=none",
                                   f"act=read focus=false at={clip['clip-read-back']} end={clip['clip-read-back'] + 1000} got=clip"), "clip-read-back: not measured")
    broken(35, "run.txt", swap("grant update shell=granted", "grant update shell=denied"), "FAIL 5 the grant holds across an update: 0 of 1")
    broken(35, "run.txt", swap("grant update shell=granted version=3", "grant update shell=granted version=2"), "FAIL 5 the grant holds across an update: 0 of 1")
    broken(35, "ops.txt", swap("label=reboot at=%d pid=7 grant=true" % T0, "label=reboot at=%d pid=7 grant=false" % T0), "FAIL 5 the grant holds across a restart: 0 of 1")
    broken(35, "run.txt", without("^grant reboot"), "5 the grant holds across a restart: not measured")
    broken(35, "ops.txt", without("label=reboot "), "5 the grant holds across a restart: not measured: the app gave no reading (Android's package service says granted)")
    broken(35, "ops.txt", without("label=all "), "1 every app's entry is there: record_audio: not measured, no answer")
    broken(35, "observer.txt", without("sensor-ops-grant .*granted=true"), "3 the entry runs during each session: not measured")

    # The proposed rule on made-up timelines. `held` is what the record held at a moment: app -> (running, accesses).
    def held(**apps):
        return {app: {"running": running, "states": [(200, *p) for p in parts], "parts": list(parts)} for app, (running, *parts) in apps.items()}

    def heard(start, end, *silenced, kind="mic"):
        return {"kind": kind, "start": start, "end": end, "silenced_list": list(silenced) or ([(start, False)] if kind == "mic" else [])}

    t = 1_000_000
    for sdk in (29, 30, 35):
        def ended(begin, end, old=sdk < 30):
            return (end if old else begin, end - begin)
        # One app's two recordings: at the first one's close its entry still runs, and names it; as ADR 0060 has it, none
        # fits, or, beside another app's short use that ended about then, that other app alone.
        a = heard(t, t + 4000)
        beside = held(a=(True, (t - 4, 4010)), b=(False, ended(t + 3400, t + 3800)))
        assert [app for app, e in beside.items() if matches(e, a["start"], a["end"], a["end"], sdk)] == ["b"], "the review's first finding"
        assert rule_close(beside, a, (t + 5, ["a"]), sdk) == ["a"], sdk
        assert rule_close(held(a=(True, (t - 4, 4010))), a, (t + 5, ["a"]), sdk) == ["a"]
        # The other way round, a's own second recording begun before the first: the access began long before the session.
        assert rule_close(held(a=(False, ended(t - 60_000, t + 4000))), a, (t + 5, ["a"]), sdk) == ["a"]
        # Another app that ran at the open too and still does cannot be ruled out: both are told.
        assert rule_close(held(a=(False, ended(t, t + 4000)), b=(True, (t - 9000, 13_000))), a, (t + 5, ["a", "b"]), sdk) == ["a", "b"]
        # One that ended before the session's last second, and one never there, are ruled out.
        assert rule_close(held(a=(False, ended(t, t + 4000)), b=(False, ended(t - 9000, t + 2900)), c=(False,)), a, (t + 5, ["a", "b"]), sdk) == ["a"]
        # Where the reading at the open was not made, or came late to the record, nothing is ruled out by it.
        assert rule_close(beside, a, None, sdk) == ["a", "b"]
        assert rule_close(held(a=(False, ended(t, t + 4000)), b=(True, (t - 9000, 13_000))), a, (t + 5, ["b"]), sdk) == ["a", "b"]
        # An app that runs now, and used the operation long ago, did not run at the open.
        assert rule_close(held(a=(False, ended(t, t + 4000)), b=(True, ended(t - 20_000, t - 18_000), (t + 3990, 900))), a, (t + 5, ["a"]), sdk) == ["a"]
        # The same where the app's state changed while it recorded: its last access began after the open, its first did not.
        assert rule_close(held(a=(False, ended(t, t + 1000), ended(t + 1000, t + 4000))), a, (t + 5, []), sdk) == ["a"]
        # A camera's open names no app: another one already streams, and the session's own is not in the record yet.
        c = heard(t, t + 5000, kind="camera")
        streaming = held(b=(True, (t - 9000, 9100)))
        assert fit(streaming, lambda e: e["running"]) == ["b"], "the review's second finding"
        assert rule_open(streaming, c, t + 10, True, sdk) == "later" and rule_open(streaming, c, t + 1000, False, sdk) == []
        assert rule_open(held(a=(True, (t + 400, 600))), c, t + 1000, False, sdk) == ["a"]
        assert rule_open(held(a=(True, (t + 400, 600)), b=(True, (t - 9000, 9100))), c, t + 1000, False, sdk) == ["a", "b"]
        assert rule_close(held(a=(False, ended(t + 400, t + 5000)), b=(True, (t - 9000, 14_000))), c, (t + 10, ["b"]), sdk) == ["a", "b"]
        assert rule_open(held(), heard(t, t + 300, kind="camera"), t + 1000, False, sdk) == "over"
        # A recording's open: its own access began with it; one that began long before says nothing yet.
        assert rule_open(held(a=(True, (t - 4, 9))), a, t + 5, True, sdk) == ["a"] and rule_open(held(b=(True, (t - 9000, 9005))), a, t + 5, True, sdk) == []
    # Android 10 by the end alone: a duration that is negative, or 0 after a restart, is unknown and rules nothing out.
    for unknown in (-1_797_905_661_277, 0):
        assert rule_close(held(a=(False, (t + 4000, unknown))), heard(t, t + 4000), (t + 5, ["a"]), 29) == ["a"]
        assert rule_close(held(a=(False, (t + 4000, unknown))), heard(t, t + 4000), (t + 5, []), 29) == ["a"], "an unknown start rules nothing out"
        assert not matches({"running": False, "states": [(200, t + 4000, unknown)], "parts": []}, t, t + 4000, t + 4000, 29)
    # By the sound, from Android 12: silenced, no app is asked for; the app that has the sound is not named for it, and the
    # close is judged at the last sound. Android 11's record runs through the silence.
    quiet = heard(t, t + 8000, (t, False), (t + 300, True))
    after = held(a=(False, (t - 3, 300)), b=(True, (t + 200, 7900)))
    assert rule_open(after, quiet, t + 1000, False, 35) == "silent" and rule_close(after, quiet, (t + 5, ["a"]), 35) == ["a"]
    assert rule_close(after, heard(t, t + 8000, (t, True)), (t + 5, []), 35) == "silent" and rule_close(after, quiet, (t + 5, ["a"]), 30) == []
    # A silence that ends within the session: the reading at the open says nothing of its last sound.
    assert rule_close(held(a=(False, (t + 3000, 5000)), b=(False, (t - 9, 3010))), heard(t, t + 8000, (t, True), (t + 3000, False)), (t + 5, ["b"]), 35) == ["a"]
    # Two stretches of sound: the last one counts.
    assert rule_close(held(a=(False, (t + 5000, 3000)), b=(False, (t, 1000))), heard(t, t + 8000, (t, False), (t + 1000, True), (t + 5000, False)), None, 35) == ["a"]
    # What an app writes into its own entry: with the accesses apart, a use it reports while it records does not hide the
    # recording; a use reported by an app that records nothing is told beside, not instead.
    masked = "running=false states=200:%d:200 parts=200/8/0:%d:4000,200/1/0:%d:200" % (t + 1000, t, t + 1000)
    hidden = entry_of(base.fields(masked.split(" parts=")[0]))
    assert not reaches(hidden, t + 4000, 35) and reaches(entry_of(base.fields(masked)), t + 4000, 35)
    assert rule_close({"a": entry_of(base.fields(masked)), **held(b=(True, (t - 2000, 6500)))}, heard(t, t + 4000), (t + 5, ["a", "b"]), 35) == ["a", "b"]
    assert judge(["a"], "b") == "one-wrong" and judge("silent", "b") == "silent"
    assert audible({"kind": "camera", "start": 1, "end": 5, "silenced_list": []}) == [(1, 5)]
    assert audible(quiet) == [(t, t + 300)]

    # What was not measured is not met, for each operation and each case (the review's fourth finding).
    for sdk in (29, 35):
        for op in ("record_audio", "camera", "read_clipboard"):
            broken(sdk, "ops.txt", without(rf"^sensor-ops-read label=all .* op={op} "), f"1 with the grant each operation answers: {op}: not measured, no answer")
            broken(sdk, "ops.txt", without(rf"^sensor-ops-read label=ungranted .* op={op} "), f"2 the app sees that it does not hold the grant: Advanced, {op}: not measured, no answer")
            broken(sdk, "fixture.log", without(rf"kind=ops op={op} "), f"2 refused without the grant, or own entries alone: the fixture, {op}: not measured, no answer")
        broken(sdk, "ops.txt", without(r"^sensor-ops-read label=granted "), "1 the app sees the grant once adb gave it: not measured, no answer")
        broken(sdk, "fixture.log", without(rf"case=ops-ungranted pkg={re.escape(FIX)} .*kind=mic "), f"{FIX} mic: not measured, so no entry of its own was there")
        for case, pkg, kind in (("act-mic", FIX, "mic"), ("act-camera", FIX, "camera"), ("two-mic-on", FIX, "mic"), ("two-mic-on", FIX2, "mic"), ("bg-camera", FIX, "camera")):
            broken(sdk, "fixture.log", without(rf"case={case} pkg={re.escape(pkg)} .*kind={kind} "),
                   f"3 the entry matches each session within 1 s after its end: {case} {pkg} {kind}: not measured, no line of the fixture's")
    for op in ("phone_call_microphone", "phone_call_camera", "record_audio_hotword"):
        broken(35, "ops.txt", without(rf"^sensor-ops-read label=all .* op={op} "), f"{op}: not measured, no answer")
    for label in ("reset", "hibernate"):
        broken(35, "run.txt", without(f"^grant {label} "), f"5 the reset and hibernation were measured: {label}: not measured")
        broken(35, "ops.txt", without(f"label={label} "), f"5 the reset and hibernation were measured: {label}: not measured, the app gave no reading")
    # The rule's own cases: a line that is missing, and the case whole, whose sessions expectation 3 does not judge.
    files = made_up(35)
    files["run.txt"] = [l.replace("cases ", "cases own-two-mics,") if l.startswith("cases ") else l for l in files["run.txt"]]
    s5 = T0 + 80_000
    line = (f"{T0 // 1000}.000  100  101 I SensorFixture: fixture run=r1 case=own-two-mics pkg={FIX} where=fgs-visible kind=mic source=MIC session=%d start=%d "
            f"started=%d end=%d stopped=%d silenced=%d:false bytes=1 nonzero=0 result=ok")
    first = line % (21, s5 - 10, s5, s5 + 4000, s5 + 4010, s5 + 100)
    files["fixture.log"].append(first)
    code, summary, _ = run_made_up(files)
    assert code == 3 and f"6 the rule's cases were measured: own-two-mics {FIX} mic: not measured" in summary and "FAIL 3" not in summary, summary
    files["fixture.log"].append(line % (22, s5 + 1990, s5 + 2000, s5 + 7000, s5 + 7010, s5 + 2100))
    shape = "screen_start=on lock_start=unlocked mode_start=NORMAL candidates=-"
    files["observer.txt"] += [
        f"sensor-session n=21 kind=mic key=21 source=MIC start={s5 + 20} end={s5 + 4020} silenced={s5 + 20}:false {shape}",
        f"sensor-session n=22 kind=mic key=22 source=MIC start={s5 + 2020} end={s5 + 7020} silenced={s5 + 2020}:false {shape}"]
    files["observer.txt"] += [f"sensor-ops-edge at={at} kind=mic read={at + 5} grant=true running=1 took_us=9" for at in (s5 + 20, s5 + 2020, s5 + 4020, s5 + 7020)]
    files["observer.txt"] += [f"sensor-ops-change at={s5 + 22} prev={s5} op=record_audio app={FIX} uid=1 mode=0 running=true fg=- bg=- states=400:{s5 - 2}:24",
                              f"sensor-ops-change at={s5 + 7022} prev={s5 + 6900} op=record_audio app={FIX} uid=1 mode=0 running=false fg=- bg=- states=400:{s5 - 2}:7008"]
    code, summary, tables = run_made_up(files)
    assert code == 0 and "PASS 6 the rule's cases were measured: 1 of 1" in summary, summary
    assert [(r["close_0"], r["rule_close_0"]) for r in tables["fits.tsv"] if r["case"] == "own-two-mics"] == [("none", "one-right"), ("none", "one-right")], tables["fits.tsv"][-2:]

    # What is a fact fails nothing: a listener's entry, the grant lost to a reset, another app that fits.
    def fact(sdk, name, edit, expected):
        files = made_up(sdk)
        lines = "\n".join(files[name])
        files[name] = edit(lines).split("\n")
        code, summary, _ = run_made_up(files)
        assert code == 0 and expected in summary, f"self-test: {code}, '{expected}' not in:\n{summary}"

    fact(35, "ops.txt", swap(f"200:{clip['clip-change-front'] + 3}:-1", "-"), "clipboard clip-change-front: none for")
    fact(35, "run.txt", swap("grant update shell=granted", "grant update shell=absent"), "grant, update: absent by Android's package service")
    broken(35, "ops.txt", swap("label=update at=%d pid=7 grant=true" % T0, "label=update at=%d pid=7 grant=false" % T0), "FAIL 5 the grant holds across an update: 0 of 1")
    fact(35, "ops.txt", lambda t: t + f"\nsensor-ops-entry label=clip-keyboard-after at={T0} op=read_clipboard app=com.android.systemui uid=1 mode=0 "
         f"running=false fg=- bg=- states=100:{clip['clip-keyboard'] + 9}:-1", "after the copy, every app with an entry of it: com.android.systemui")
    fact(35, "run.txt", swap("grant reset shell=granted", "grant reset shell=denied"), "grant, reset: denied by Android's package service")
    fact(35, "run.txt", swap("first=denied second=denied", "first=granted second=granted"), "so nothing shows that the reset ran")
    fact(35, "observer.txt", lambda t: t + f"\nsensor-ops-change at={s1 - 500} prev={s1 - 600} op=record_audio app=com.example.voice uid=2 mode=0 running=true "
         f"fg=- bg=- states=600:{s1 - 550}:50\nsensor-ops-change at={s1 + 9000} prev={s1 + 8900} op=record_audio app=com.example.voice uid=2 mode=0 "
         f"running=false fg=- bg=- states=600:{s1 - 550}:9500", "fits, one app at a time, open +0 ms: none 1, one-wrong 1, of 2")
    # A phone's dump, kept around the fixture's uses alone: the moment of the grant stays, another app's use elsewhere
    # does not, and one that ran since before a session is counted from the reading's number.
    files = made_up(30)
    files["run.txt"] = [l.replace("kind emulator", "kind phone").replace(",".join(MADE), ",".join(c for c in MADE if c in cases_for("phone")))
                        for l in files["run.txt"]]
    files["observer.txt"] = [l.replace(f"at={s1 + 20} kind=mic read={s1 + 25} grant=true running=0", f"at={s1 + 20} kind=mic read={s1 + 25} grant=true running=1")
                             for l in files["observer.txt"]]
    files["observer.txt"].append(f"sensor-ops-change at={T0 + 95_000} prev={T0 + 94_500} op=record_audio app=other1 uid=- mode=0 running=true fg=- bg=- states=600:1:1")
    with tempfile.TemporaryDirectory() as out:
        for name in ("run.txt", "fixture.log"):
            with open(os.path.join(out, name), "w", encoding="utf-8") as f:
                f.write("\n".join(files[name]) + "\n")
        base.phone_filter(out, "\n".join(files["observer.txt"]))
        with open(os.path.join(out, "observer.txt"), encoding="utf-8") as f:
            files["observer.txt"] = f.read().splitlines()
    assert not any("other1" in l for l in files["observer.txt"]) and any("sensor-ops-grant" in l for l in files["observer.txt"]), files["observer.txt"]
    code, summary, tables = run_made_up(files)
    assert code == 0 and "fits, one app at a time, open +0 ms: none 1, one-wrong 1, of 2" in summary, summary
    assert tables["fits.tsv"][0]["open_250_apps"] == f"{FIX},unseen1", tables["fits.tsv"][0]
    # The workflow's matrix: every version but 17, one by hand, those a pushed commit names; an unknown one is refused.
    table = "# a comment\n10\t29\tandroid-29\n13\t33\tandroid-33\n17\t37.0\tandroid-37.0\n"
    every, ten = [{"android": "10", "api": "29"}, {"android": "13", "api": "33"}], [{"android": "10", "api": "29"}]
    said = "A fix\n\nOps-spike-versions: 10\nAssisted-by: x\n"
    assert json.loads(matrix("", "A fix\n", table)) == every == json.loads(matrix("all", said, table))
    assert json.loads(matrix("10", "", table)) == ten == json.loads(matrix("", said, table))
    assert json.loads(matrix("", said.replace(" 10", " 13, 10"), table)) == every
    for asked, message in (("17", ""), ("", said.replace("10", "10; x")), ("9", said)):
        try:
            matrix(asked, message, table)
        except ValueError:
            continue
        raise AssertionError(f"self-test: the matrix took {asked!r} {message!r}")
    names = [c[0] for c in CASES]
    assert len(names) == len(set(names)) and cases_for("emulator")[:2] == ["ops-ungranted", "ops-grant"] and cases_for("emulator")[-1] == "grant-reboot"
    assert not [c for c in cases_for("phone") if c.startswith("grant-") or c.startswith("gsm-")]
    assert all(c in base.CASE or c in RULE_CASES or c.startswith(("ops-", "clip-", "grant-")) for c in names)
    # Every case that uses a sensor has its uses written down, so that a line that is missing is seen.
    assert set(USES) == {"ops-ungranted", *RULE_CASES, *(c for c in names if c in base.CASE)}
    print("== lab/sensor-log/check_ops.py's self-test passed")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("out", nargs="?")
    parser.add_argument("--cases", choices=["emulator", "phone"])
    parser.add_argument("--matrix", nargs="?", const="")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return 0
    if args.cases:
        print("\n".join(cases_for(args.cases)))
        return 0
    if args.matrix is not None:
        with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "emulator-images.tsv"), encoding="utf-8") as f:
            print(matrix(args.matrix, sys.stdin.read(), f.read()))
        return 0
    if not args.out or not os.path.exists(os.path.join(args.out, "run.txt")):
        print("no run.txt in the run's folder", file=sys.stderr)
        return 2
    return check(args.out)


if __name__ == "__main__":
    sys.exit(main())
