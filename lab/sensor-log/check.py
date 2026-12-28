#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""BH2's spike of the sensor log: the cases, and the check of a run against the spike's pass criteria.

    lab/sensor-log/check.py --cases emulator|phone|phone-fixture-only|phone-calls   the cases run.sh runs, one per line
    lab/sensor-log/check.py OUT                                          checks the run in OUT, writes its tables
    lab/sensor-log/check.py --phone-filter OUT < raw-dump                keeps the fixture's sessions of a phone's dump
    lab/sensor-log/check.py --phone-trace OUT [--base N] < raw-trace     adds to OUT/trace.bin the run's traffic of a
                                                                         phone's trace drain (other apps' UIDs from N)
    lab/sensor-log/check.py --call-network OUT < log-dump                writes OUT/call-network.tsv: when the phone's own apps
                                                                         opened connections around the run's calls
    lab/sensor-log/check.py --matrix ASKED < commit-message              the workflow's versions, as JSON: ASKED is one version or
                                                                         "all"; empty, those of a line "Sensor-versions: 14" in the
                                                                         message, and none where it has no such line
    lab/sensor-log/check.py --self-test

A run (lab/sensor-log/run.sh) leaves in OUT: `run.txt` (key value lines: run, kind, sdk, the package of the Advanced
build observed (`advanced`, run.sh --package; by default org.visadahyu.datapavan.advanced), the fixtures' and Advanced's
UIDs, the named call apps' UIDs (`uid_named PKG UID`, run.sh --calls), the device's build), `fixture.log` (the fixture's logcat lines, lab/sensor-fixture), `observer.txt` (the network
part's dump, `sensor-session` and the timeline: android/network/src/debug/.../SensorSpike.kt), and `trace.bin` (the
engine's lab trace, scripts/real-apps/FORMAT.md section 1), where the build has it. Beside them, `product/` holds the
same run with the product's own log (`sensor-log`, android/network/src/main/.../sensors/) in place of the spike's
observer, held to the same criteria, and it is what the run is judged by; its sessions say themselves whether they ran
during the phone's own call.

On an emulator product/ also holds `history.txt`, what the same log had sealed into the history by then, read back
(`sensor-history`), which criterion 6 holds to its sessions.

The criteria (DESIGN §13.3, BH2; ADR 0060, decision 7), each over every use the fixture logged:
  1. every recording and camera session the fixture made is logged, its start and end within 1 s of the fixture's own
     (a camera Android opened and then cut: of its cut);
  2. its silenced states are the ones Android gave the fixture's own recording, compared over time (silence_matches);
  3. the fixture is among the candidates read at the open, and first where it was the only app of the run using a
     sensor; an app just left and an accessibility service, in one tier, are equal; the close's reading is reported;
  4. no session during a call is logged as use while the screen was off without a call: a call is the phone's own, from
     Android's report of one of the phone's call modes to the next normal mode, whatever modes come between (ADR 0060
     decision 1, amended 2026-12-21, after the Galaxy A56's calls); a session under an app's own MODE_IN_COMMUNICATION
     is no call, whatever its traffic;
  5. no session of a case without the phone's own call is logged as a call, not even in part (the stalkerware case,
     ADR 0060 decision 8; added after the spike's review), an app's communication mode with two-way traffic included;
  6. (the product's log) the history holds a row for each use no call touched, the pieces of one recorder as one, with its
     times, day, edges, sensor, silence and candidates, and none for any other, nor a day's record of a run this short (ADR
     0060 decision 3): `history_faults`.
  7. (the product's screen, on an emulator) "Now" and its two pages say what the fixture's own log and the product's dump say, and no
     more: check_pages.py, over product/pages/.
What the phone's own apps connect to around a call from an unknown number, beside a quiet stretch as long, is reported and not
judged (`call-network.tsv`: the app, the time and the number of them, never where to).
Android 10's own list of recordings, the only word any app has of them, leaves some out while the Google app listens for
its wake word (the spike's record, "Android 10 fails criterion 1"). Such a one is named and counted apart, never judged,
only where the run itself shows that it is Android's own (`androids_own`); any other the log lacks is a failure.
The traffic rule the spike first proposed (RULE) is reported beside the verdict, never judged: `rule_verdict`, rule.tsv
and sweep.tsv. A manual case is a call where the phone's own call mode was seen within its window (run.txt's marks),
whatever the case planned, since the maintainer's calls need not follow the plan.
A use Android refused must leave no session. Sessions the fixture did not make are listed apart.

It writes `results.tsv` (one row per use), `rule.tsv` (each window of each session under a call mode or with traffic),
`sweep.tsv` (the rule's verdicts under other thresholds) and `summary.txt`, and exits 0 when every criterion is met,
3 when one is not, 2 when the run's files are missing.
"""
import argparse
import json
import math
import os
import re
import struct
import sys
import tempfile

FIX = "org.visadahyu.lab.sensorfixture"
FIX2 = "org.visadahyu.lab.sensorfixture.second"
PHONE_MODES = {"IN_CALL", "CALL_SCREENING", "CALL_REDIRECT"}
COMM_MODES = {"IN_COMMUNICATION", "COMMUNICATION_REDIRECT"}
TOLERANCE_MS = 1000
ANDROID_10 = "29"
WINDOW_MS = 5000
# ADR 0060 decision 1's rule as BH2's spike sets it: in each 5 s window, one app other than Advanced sent and received at
# least 10 packets and 1 KB each way, and did both in at least 80 % of the window's seconds (a call's media flows every
# second; an app's exchange comes in bursts: the case comm-burst-off). Proposed by the spike, provisional until real
# calls are measured (the Galaxy A56). What a packet and a byte are for the rule: a UDP datagram and a TCP segment that
# carries payload, and their payload bytes; a TCP segment that only acknowledges is not counted. The trace counts the
# engine's datagrams and payload reads and writes (scripts/real-apps/FORMAT.md, section 1), which is that unit for UDP
# and close to it for TCP (a read or a write may span segments). RULE_PROPOSED is the ADR's first proposal, with no
# steadiness, which the sweep keeps beside it.
RULE = (10, 1024, 0.8)
RULE_PROPOSED = (10, 1024, 0.0)
# Since ADR 0060's amendment of 2026-12-21 the rule is reported, not judged; the sweep holds it to the cases whose
# traffic is a call's (the fixture's synthetic call), as the spike set it.
TRAFFIC_CALLS = {"comm-echo-off", "comm-echo-on", "comm-camera-echo-off"}

# The cases, in the order run.sh runs them. alone: the fixture was the only app of the run using a sensor or in a call,
# so it must be first among the candidates (not so in a phone call, whose call app is a candidate by right); call: the
# sessions are during the phone's own call (ADR 0060 decision 1, amended 2026-12-21: the fixture's synthetic call and a
# messenger's are an app's communication mode, no call); for a manual case the window decides (check()); devices:
# emulator, phone (with the network part's observer), fixture (the phone without it), manual and calls (the
# maintainer's).
CASES = [
    # name, alone, call, devices, what it shows
    ("act-mic", True, False, "emulator phone fixture", "recording in an activity, MIC"),
    ("act-voice", True, False, "emulator phone fixture", "recording in an activity, VOICE_COMMUNICATION"),
    ("act-camcorder", True, False, "emulator phone fixture", "recording in an activity, CAMCORDER"),
    ("act-camera", True, False, "emulator phone fixture", "a camera in an activity"),
    ("act-mic-camera", True, False, "emulator phone fixture", "both sensors from one app in an activity"),
    ("act-mic-screenoff", True, False, "emulator phone", "a recording in an activity when the screen goes off"),
    ("fgs-mic-on", True, False, "emulator phone fixture", "a service started while visible, MIC, screen on"),
    ("fgs-camera-on", True, False, "emulator phone fixture", "a service started while visible, a camera, screen on"),
    ("fgs-mic-off", True, False, "emulator phone", "a service started while visible, MIC, screen off"),
    ("fgs-voice-off", True, False, "emulator phone", "the same, VOICE_COMMUNICATION"),
    ("fgs-camcorder-off", True, False, "emulator phone", "the same, CAMCORDER"),
    ("fgs-camera-off", True, False, "emulator phone", "a service started while visible, a camera, screen off"),
    ("bg-fgs-mic", True, False, "emulator phone fixture", "a service started from the background, MIC"),
    ("bg-fgs-camera", True, False, "emulator phone fixture", "a service started from the background, a camera"),
    ("bg-mic", True, False, "emulator phone fixture", "a recording from the background with no service"),
    ("bg-camera", True, False, "emulator phone fixture", "a camera from the background with no service"),
    ("bg-mic-after-30s", True, False, "emulator", "a recording from the background, no service, 30 s after leaving"),
    ("bg-mic-after-90s", True, False, "emulator", "a recording from the background, no service, 90 s after leaving"),
    ("two-mic-on", False, False, "emulator phone fixture", "two apps record at once, one in front"),
    ("two-mic-off", False, False, "emulator phone", "two apps' services record at once, screen off"),
    ("two-cam-mic", False, False, "emulator phone fixture", "one app's camera in front, another's recording"),
    # Before any call of the run, so that none is behind what it shows.
    ("net-quiet", False, False, "emulator", "nothing, beside net-taken and net-missed: the phone's own apps' connections (traffic)"),
    # The sealed history's cases (its review, 2026-12-23): what a recording is written as that lies on both sides of a call, that
    # is made in pieces, and that ends just before a call or begins just after one. The run waits before each until no call before it can touch it (run.sh, after_calls).
    ("gsm-span", False, True, "emulator", "a recording that begins before the phone's own call and ends after it, screen on"),
    ("gsm-pieces", False, True, "emulator", "a recorder in pieces of five seconds, some of them in the phone's own call"),
    ("gsm-near", False, False, "emulator", "a recording that ends seconds before the phone's own call, and one that begins seconds after it"),
    ("gsm-call-voice", False, True, "emulator", "the phone's own call (adb emu gsm), VOICE_COMMUNICATION, screen off"),
    ("gsm-call-mic", False, True, "emulator", "the phone's own call, MIC, screen off"),
    ("net-taken", False, False, "emulator", "a call from an unknown number, taken: the phone's own apps' connections (traffic)"),
    ("net-missed", False, False, "emulator", "a call from an unknown number, not taken: the same (traffic)"),
    ("comm-none-off", True, False, "emulator phone", "MODE_IN_COMMUNICATION and a recording, no traffic, screen off"),
    ("comm-echo-off", True, False, "emulator phone", "MODE_IN_COMMUNICATION, two-way traffic as a call's, screen off"),
    ("comm-echo-on", True, False, "emulator phone", "the same, screen on"),
    ("comm-sparse-off", True, False, "emulator phone", "MODE_IN_COMMUNICATION, two-way traffic too sparse for a call"),
    ("comm-upload-udp-off", True, False, "emulator phone", "MODE_IN_COMMUNICATION, a one-way upload over UDP"),
    ("comm-upload-tcp-off", True, False, "emulator phone", "MODE_IN_COMMUNICATION, a one-way upload over TCP"),
    ("echo-normal-off", True, False, "emulator phone", "two-way traffic with no call mode"),
    ("comm-camera-echo-off", True, False, "emulator phone", "MODE_IN_COMMUNICATION, a camera and two-way traffic"),
    ("comm-burst-off", True, False, "emulator phone", "MODE_IN_COMMUNICATION, two-way traffic in one burst each 5 s"),
    ("comm-ack-udp-off", True, False, "emulator phone", "MODE_IN_COMMUNICATION, an upload over UDP, every third datagram acknowledged (traffic)"),
    ("comm-ack-tcp-off", True, False, "emulator phone", "MODE_IN_COMMUNICATION, an upload over TCP, acknowledged each second (traffic)"),
    ("mode-screening", True, False, "emulator phone fixture", "the fixture asks for MODE_CALL_SCREENING"),
    ("mode-in-call", True, False, "emulator phone fixture", "the fixture asks for MODE_IN_CALL"),
    # A control, after Android 10's runs of 2026-12-21 left some recordings out of Android's own list: the same cases with
    # the Google app, whose wake-word listening holds the microphone on the emulators, disabled, then enabled again.
    ("hotword-off", True, False, "emulator", "the Google app disabled, its wake word no longer listening"),
    ("nohw-act-voice", True, False, "emulator", "act-voice with the Google app disabled"),
    ("nohw-act-mic-camera", True, False, "emulator", "act-mic-camera with the Google app disabled"),
    ("nohw-fgs-mic-on", True, False, "emulator", "fgs-mic-on with the Google app disabled"),
    ("nohw-mode-in-call", True, False, "emulator", "mode-in-call with the Google app disabled"),
    ("hotword-on", True, False, "emulator", "the Google app enabled again"),
    ("watch-torch", True, False, "phone fixture", "the torch from Quick Settings, watched"),
    ("manual-face", True, False, "manual", "face unlock, by the maintainer"),
    ("manual-call", False, False, "manual", "a call through Jitsi or Meet between the project's own ends, by the maintainer"),
    # The maintainer's Galaxy A56 (run.sh --phone --calls, 2026-12-21): real calls, each made by the maintainer, with no
    # fixture; the run reads the audio mode and drives nothing on the phone. The record's A56 cases: an ordinary call,
    # one side silent for over 10 s, one side muted, video on and off, in each of two messengers, and one ordinary call
    # through the carrier.
    ("call-wa-voice", False, False, "calls", "a WhatsApp voice call, both sides talking"),
    ("call-wa-silent", False, False, "calls", "a WhatsApp voice call, this side silent 30 s, then the other side 30 s"),
    ("call-wa-muted", False, False, "calls", "a WhatsApp voice call, this side muted 30 s while the other talks"),
    ("call-wa-video", False, False, "calls", "a WhatsApp video call, this side's camera on 30 s, off 30 s, on again"),
    ("call-imo-voice", False, False, "calls", "an IMO voice call, both sides talking"),
    ("call-imo-silent", False, False, "calls", "an IMO voice call, this side silent 30 s, then the other side 30 s"),
    ("call-imo-muted", False, False, "calls", "an IMO voice call, this side muted 30 s while the other talks"),
    ("call-imo-video", False, False, "calls", "an IMO video call, this side's camera on 30 s, off 30 s, on again"),
    ("call-carrier", False, True, "calls", "an ordinary phone call through the carrier, both sides talking"),
]
CASE = {c[0]: c for c in CASES}


def cases_for(kind):
    key = {"emulator": "emulator", "phone": "phone", "phone-fixture-only": "fixture", "phone-calls": "calls"}[kind]
    return [c[0] for c in CASES if key in c[3].split()]


def fields(text):
    return dict(f.split("=", 1) for f in text.split() if "=" in f)


def named_uids(out):
    """The call apps a phone run names (run.txt's `uid_named PKG UID`), by UID."""
    named = {}
    with open(os.path.join(out, "run.txt"), encoding="utf-8") as f:
        for line in f:
            p = line.split()
            if len(p) == 3 and p[0] == "uid_named" and p[2].isdigit():
                named[int(p[2])] = p[1]
    return named


def app_of(uid, uid_of, named):
    """An app of the rule's table: the fixtures, a named call app, another app by its UID's stand-in on a phone
    (phone_trace's, from 1000000), or `other`."""
    if uid == uid_of.get(FIX):
        return "fixture"
    if uid == uid_of.get(FIX2):
        return "second"
    if uid in named:
        return named[uid]
    return f"other-{uid}" if uid >= 1_000_000 else "other"


def read_run(out):
    run = {}
    with open(os.path.join(out, "run.txt"), encoding="utf-8") as f:
        for line in f:
            if " " in line.strip():
                k, v = line.strip().split(" ", 1)
                run[k] = v
    return run


def read_fixture(path, run_id):
    """The fixture's lines of this run, from the log streamed during the run, the lines read at each case's wait
    (fixture-cases.log) and the dump read at its end (fixture-dump.log), each line once, by its time and its text, since two recordings Android
    refused say the same: each a dict of its fields, with `logged` the logcat epoch in ms."""
    uses, seen = [], set()
    lines = []
    for name in (path, os.path.join(os.path.dirname(path), "fixture-dump.log"),
                 os.path.join(os.path.dirname(path), "fixture-cases.log")):
        if os.path.exists(name):
            with open(name, encoding="utf-8", errors="replace") as f:
                lines += f.readlines()
    for line in lines:
        m = re.match(r"\s*(\d+)\.(\d+).*?SensorFixture: fixture (.*)$", line.rstrip("\r\n"))
        if not m or m.groups() in seen:
            continue
        seen.add(m.groups())
        d = fields(m.group(3))
        if d.get("run") != run_id:
            continue
        d["logged"] = int(m.group(1)) * 1000 + int(m.group(2)[:3].ljust(3, "0"))
        uses.append(d)
    return uses


def read_observer(path):
    sessions, timeline = [], []
    if not os.path.exists(path):
        return sessions, timeline
    with open(path, encoding="utf-8", errors="replace") as f:
        for line in f:
            line = line.strip()
            if line.startswith("sensor-session "):
                d = fields(line)
                d["start"] = int(d["start"])
                d["end"] = None if d["end"] == "open" else int(d["end"])
                d["silenced_list"] = [
                    (int(t), {"true": True, "false": False}.get(v)) for t, v in (x.split(":", 1) for x in d.get("silenced", "").split("|") if ":" in x)
                ]
                d["cands"] = parse_candidates(d.get("candidates", "-"))
                d["cands_end"] = parse_candidates(d.get("candidates_end", "-"))
                sessions.append(d)
            elif line.startswith("sensor-"):
                word = line.split()[0]
                d = fields(line)
                d["what"] = word
                if "at" in d:
                    d["at"] = int(d["at"])
                timeline.append(d)
    return sessions, timeline


# The candidates' tiers (SensorLog.kt, Candidates.Reason): an app just left and an accessibility service share the equal
# tier. A dump of before the tiers (no fourth field) is read by the reasons.
TIERS = {"fgs-typed": 1, "in-use": 2, "fgs": 3, "recently-used": 4, "accessibility": 4, "assistant": 5, "keyboard": 6}
EQUAL_TIER = 4


def parse_candidates(text):
    """Each candidate as (app, reasons, granted, tier)."""
    if text in ("", "-"):
        return []
    out = []
    for part in text.split(";"):
        app, reasons, granted, tier = (part.split("/") + ["", "", ""])[:4]
        reasons = reasons.split("+") if reasons else []
        tier = int(tier) if tier.isdigit() else min((TIERS.get(r, 9) for r in reasons), default=9)
        out.append((app, reasons, granted, tier))
    return out


def first_of(cands, app):
    """Whether app is first among the candidates: listed first, or in the first candidate's tier and grant where that tier's
    members are equal (an app just left, an accessibility service)."""
    if not cands:
        return False
    if cands[0][0] == app:
        return True
    mine = next((c for c in cands if c[0] == app), None)
    return mine is not None and mine[3] == cands[0][3] == EQUAL_TIER and mine[2] == cands[0][2]


def read_trace(path):
    """The trace's events as (wall ms, uid, down, bytes); nothing where there is no trace."""
    if not os.path.exists(path):
        return None
    data = open(path, "rb").read()
    events = []
    offset = 0
    while offset + 32 <= len(data):
        magic, version, _flags, wall, _boot, _dropped, count = struct.unpack_from("<4sHHQQII", data, offset)
        if magic != b"DPLT" or version != 1:
            break
        offset += 32
        for _ in range(count):
            ms, flow, uid, bits = struct.unpack_from("<IQII", data, offset)
            offset += 20
            if flow == 0xFFFFFFFFFFFFFFFF:
                continue
            events.append((wall + ms, uid, bool(bits & (1 << 31)), bits & ((1 << 30) - 1)))
    return events


def modes_within(timeline, start, end, session):
    """The audio modes seen over a session: at its start and end, and any change the timeline holds within it."""
    seen = []
    for m in (session.get("mode_start"), session.get("mode_end")):
        if m and m != "-":
            seen.append(m)
    last_before = None
    for t in timeline:
        if t["what"] != "sensor-mode" or "at" not in t:
            continue
        if t["at"] <= start:
            last_before = t.get("mode")
        elif end is None or t["at"] <= end:
            seen.append(t.get("mode"))
    if last_before:
        seen.append(last_before)
    return set(seen)


def meets(c, rule=RULE, window=WINDOW_MS):
    """Whether one app's counts in a window (windows' [up packets, down packets, up bytes, down bytes, seconds with
    both]) meet the rule."""
    need = math.ceil(rule[2] * window / 1000) if len(rule) > 2 and rule[2] else 0
    return c[0] >= rule[0] and c[1] >= rule[0] and c[2] >= rule[1] and c[3] >= rule[1] and c[4] >= need


def episodes(timeline):
    """The phone's own calls (ADR 0060 decision 1, amended 2026-12-21): from each report of one of the phone's call modes
    to the next normal mode, whatever modes come between (on the Galaxy A56, Android 17, a carrier call showed IN_CALL
    for its first second, then IN_COMMUNICATION). Each as (begin, end), end None while it lasts. Before Android 12 there
    is no listener of the mode: it is read at each recording's change (`by=read`), so a reading of any mode not the phone's
    ends the call there, since a normal mode between may not have been read."""
    out, begin = [], None
    for t in sorted((t for t in timeline if t["what"] == "sensor-mode" and "at" in t), key=lambda t: t["at"]):
        if t.get("mode") in PHONE_MODES and begin is None:
            begin = t["at"]
        elif begin is not None and (t.get("mode") == "NORMAL" or (t.get("by") == "read" and t.get("mode") not in PHONE_MODES)):
            out.append((begin, t["at"]))
            begin = None
    if begin is not None:
        out.append((begin, None))
    return out


def call_verdict(session, timeline):
    """The judged verdict: call where the session lies within the phone's own call (within 1 s), split where it does in
    part, else no-call, a session under an app's own communication mode included."""
    if "during_call" in session:
        # The product's log splits a session where the call begins and ends, and each part says which it is.
        return {"true": "call", "partly": "split"}.get(session["during_call"], "no-call")
    start = session["start"]
    end = session["end"] if session["end"] is not None else start
    inside = 0
    for b, e in episodes(timeline):
        if end == start and b <= start and (e is None or start <= e):
            return "call"
        inside += max(0, min(end, e if e is not None else end) - max(start, b))
    if end > start and (end - start) - inside <= TOLERANCE_MS and inside > 0:
        return "call"
    return "split" if inside > 0 else "no-call"


def windows(events, start, end, exclude, rule=RULE, window=WINDOW_MS):
    """Each whole window of [start, end): its index, per UID (other than exclude) its counts each way and the seconds in
    which it both sent and received, and whether the rule holds in it."""
    out = []
    if end is None or events is None:
        return out
    n = max(1, (end - start) // window)
    for i in range(n):
        lo, hi = start + i * window, start + (i + 1) * window
        per, seconds = {}, {}
        for t, uid, down, size in events:
            if lo <= t < hi and uid not in exclude and uid != 0xFFFFFFFF:
                c = per.setdefault(uid, [0, 0, 0, 0, 0])
                c[1 if down else 0] += 1
                c[3 if down else 2] += size
                seconds.setdefault(uid, ({}, {}))[1 if down else 0][(t - lo) // 1000] = True
        for uid, c in per.items():
            ups, downs = seconds[uid]
            c[4] = len(set(ups) & set(downs))
        holds = any(meets(c, rule, window) for c in per.values())
        out.append((i, per, holds))
    return out


def verdict(session, timeline, events, exclude, rule=RULE, window=WINDOW_MS):
    """call, split, no-call or unknown (a communication mode with no trace), and the call mode seen."""
    modes = modes_within(timeline, session["start"], session["end"], session)
    if modes & PHONE_MODES:
        return "call", "phone"
    if modes & COMM_MODES:
        if events is None:
            return "unknown", "communication"
        ws = windows(events, session["start"], session["end"], exclude, rule, window)
        held = sum(1 for w in ws if w[2])
        if ws and held == len(ws):
            return "call", "communication"
        return ("split" if held else "no-call"), "communication"
    return "no-call", "none"


def silence_matches(own, observed, near=TOLERANCE_MS, glimpse=300, sound=None, held=0):
    """Whether the log's silenced states are the ones Android gave the fixture's own recording: each state the fixture
    read is the log's within 1 s of when it read it, and each state of the log the fixture could have read is one it
    read within 1 s. The fixture reads its state after each 100 ms chunk, the first a little later still, so a state
    the log holds for less than `glimpse` ms before that first read is one the fixture could not see (two apps at once:
    Android gives the first app audio until the second's recording starts). Android 11 can hold the fixture's first read back for
    seconds while a call silences it: a silence that the log ends before that read is one the fixture's samples must bear out,
    none of them having had sound (`sound` False), or by the samples that it never got, `held` ms of them. A fixture that never found
    its recording in Android's list (Android 12, run 51827754786) has its samples alone: sound in them is no silence throughout."""
    own = [(t, s) for t, s in own if s is not None]
    observed = [(t, s) for t, s in observed if s is not None]
    if observed and not own:
        return bool(sound) and any(s is False for _, s in observed)
    if not observed:
        return False

    def around(timeline, t):
        found, holding = set(), None
        for ti, si in timeline:
            if ti <= t - near:
                holding = si
            elif ti <= t + near:
                found.add(si)
        if holding is not None:
            found.add(holding)
        return found

    if any(s not in around(observed, t) for t, s in own):
        return False
    first_read = own[0][0]
    for i, (t, s) in enumerate(observed):
        until = observed[i + 1][0] if i + 1 < len(observed) else None
        if t < first_read and until is not None and until - t < glimpse:
            continue
        if until is not None and until <= first_read and (s is True and sound is False or held and until - t <= held + glimpse):
            continue
        if s not in around(own, max(t, first_read)):
            return False
    return True


def held_back(use):
    """How many ms of a recording's time Android gave the fixture no samples for, at 16 kHz of 16 bits; 0 where it gave none at all,
    since such a count would bear out any silence."""
    got = int(use.get("bytes") or 0) // 32
    return max(0, int(use.get("end") or 0) - int(use.get("started") or 0) - got) if got else 0


def cut_short(use):
    """Whether Android ended a recording that had run: samples were read, and then a read failed. It is a use, logged as any other, and
    none that Android refused (run 51827754786, Android 10: two and a half seconds of one, as a phone call was taken)."""
    return use.get("kind") == "mic" and (use.get("error") or "").startswith("read-") and int(use.get("started") or 0) > 0 and \
        int(use.get("bytes") or 0) >= 3200


def first_listed(use):
    """When the fixture first found its own recording in Android's list (its silenced states' first time), or None."""
    first = use.get("silenced", "-").split(":", 1)[0]
    return int(first) if first.isdigit() else None


def androids_own(run, uses, sessions):
    """Whether this run shows that a recording Android listed nowhere, or late, is Android's own omission and not the
    log's: on Android 10 alone, with the control run in it: the Google app disabled, at least one recording made then
    (`nohw-*`), and every one of those listed by Android at once and logged."""
    control = [u for u in uses if u.get("case", "").startswith("nohw-") and u.get("kind") == "mic" and u.get("result") == "ok"]
    logged = {s["key"] for s in sessions if s["kind"] == "mic"}
    return run.get("sdk") == ANDROID_10 and "disabled" in run.get("hotword-off", "") and bool(control) and all(
        first_listed(u) is not None and first_listed(u) - int(u.get("started") or 0) <= TOLERANCE_MS and u.get("session") in logged
        for u in control)


# What the sealed history holds of a use, in this check's own words (ADR 0060, decision 3). A use whose edge lies between ten
# seconds before the ring and ten after the call's end, or begun within two minutes after it, has no time; SURE_MS is how far the
# run's own times of a call can be from Android's, over which the check does not say. Uses of one sensor that follow each other
# within ten seconds are one where one app made them; two apps' may be one, since the log cannot know, but then the row names both.
# A gap within a second of the ten may be read either way.
NEAR_CALL_MS = 10_000
AFTER_CALL_MS = 120_000
SURE_MS = 3_000
# The cases made for this criterion, and how many recordings each is: the first two one row each, the third none.
SPAN_CASES = {"gsm-span": 1, "gsm-pieces": 12}
NEAR_CASE = "gsm-near"


def whole_uses(sessions):
    """The product's sessions, a use that a call split into parts whole again: its first part's start, its last one's end."""
    uses = {}
    for s in sorted(sessions, key=lambda s: int(s["n"])):
        first = uses.setdefault(s.get("use", s["n"]), s)
        if first is s:
            s["parts"] = [s]
            continue
        whole = dict(first, parts=first["parts"] + [s], silenced_list=first["silenced_list"] + s["silenced_list"])
        for key in ("end", "screen_end", "lock_end", "mode_end", "ended_by"):
            if key in s or key in whole:
                whole[key] = s.get(key)
        if first.get("during_call") != s.get("during_call"):
            whole["during_call"] = "partly"
        whole["silenced"] = "|".join(x for x in (first.get("silenced"), s.get("silenced")) if x)
        uses[s.get("use", s["n"])] = whole
    return list(uses.values())


def first_app(use):
    return next((c[0] for c in use["cands"] if c[2] == "granted"), None)


def link(one, then):
    """Whether `then` goes on from `one` in the history: `must`, `may` or None."""
    gap = then["start"] - (one["end"] or 0)
    if (one["kind"], one["sensor"]) != (then["kind"], then["sensor"]) or then["start"] < one["start"] or then["n"] == one["n"] \
            or (then["end"] or 0) < (one["end"] or 0) or not -2000 <= gap <= NEAR_CALL_MS + 1000:
        return None
    same = one["made_by"] == then["made_by"] if one["made_by"] and then["made_by"] else first_app(one) == first_app(then)
    return "must" if same and -900 <= gap <= NEAR_CALL_MS - 1000 else "may"


def paths(uses, start, end):
    """Every run of uses, each going on from the last, that begins at start and ends at end: the nearest to both first."""
    found = []

    def walk(path):
        if abs(path[-1]["end"] - end) <= TOLERANCE_MS:
            found.append(path)
        for then in uses:
            if then["end"] <= end + TOLERANCE_MS and link(path[-1], then):
                walk(path + [then])
    for use in uses:
        if abs(use["start"] - start) <= TOLERANCE_MS:
            walk([use])
    # The history has the very moments of the log's sessions, so of two at once the row is the one's whose they are.
    off = [(abs(p[0]["start"] - start) + abs(p[-1]["end"] - end)) // 20 for p in found]
    found = [p for p, far in zip(found, off) if far == min(off)]
    # And then those that one app made, so that a row is taken for two apps' only where it must be.
    return sorted(found, key=lambda p: (-sum(link(a, b) == "must" for a, b in zip(p, p[1:])), -len(p)))


def in_a_call(start, end, calls):
    """Whether a use from start to end has no time in the history: yes, no, or None where the run's times do not say."""
    verdict = False
    for rung, over in calls:
        for edge, after in ((start, AFTER_CALL_MS), (end, NEAR_CALL_MS)):
            if rung - NEAR_CALL_MS + SURE_MS <= edge <= over + after - SURE_MS:
                return True
            if rung - NEAR_CALL_MS - SURE_MS <= edge <= over + after + SURE_MS:
                verdict = None
    return verdict


def held_away(start, end, calls, margin):
    """Whether any of the time from start to end lies further than margin from every call, before its ring and after its end."""
    for rung, over in sorted(calls):
        if start < min(rung - margin, end):
            return True
        start = max(start, over + margin)
    return start < end


def silences(path, calls):
    """What a row of these uses may say of their silence: what held away from every call, since Android silences a recording as a
    call begins and that would tell of it. The log's own states are asked, not taken to have been sound away from a call: Android
    10 silences a recording whose call is far off too, while the Google app listens (run 51315879941). A state that held only
    where the run's times do not say whether it lay near a call, or for no time at all, may be told of or not."""
    sure, may = set(), set()
    for use in path:
        told = [(t, state) for t, state in use["silenced_list"] if state is not None]
        for (t, state), until in zip(told, [t for t, _ in told[1:]] + [use["end"]]):
            if held_away(t, until, calls, NEAR_CALL_MS + SURE_MS):
                sure.add(state)
            if held_away(t, until, calls, NEAR_CALL_MS - SURE_MS) or t >= until and not in_a_call(t, t, calls):
                may.add(state)
    words = ((set(), "NEVER"), ({False}, "NEVER"), ({True}, "THROUGHOUT"), ({False, True}, "PARTLY"))
    return {word for states, word in words if sure <= states <= may | sure}


def history_faults(sessions, rows, calls, today, offset, made=None):
    """What the history's rows have wrong against the log's own sessions and the run's calls (each from its ring to its end): a
    use with no row that should have one; a row that is no use's, or one's that a call touches; a recorder's pieces in more rows
    than one, or some left out; a row's day, edges, silence or apps; and any record of a day, which is not over, nor did the log
    run for six hours of it. `made`: which app made a session, by its number, where the fixture says so."""
    faults, made = [], made or {}
    for row in rows:
        if row.get("what") != "session":
            faults.append(f"a day's record ({row.get('what')}, day {row.get('day')}), though the log ran for less than six hours of a day"
                          + (" and the day is not over" if int(row.get("day", today)) >= today else ""))
    timed = []
    for row in sorted((r for r in rows if r.get("what") == "session"), key=lambda r: int(r["start"])):
        row = dict(row, start=int(row["start"]), end=int(row["end"]))
        if (row["start"] + offset) // 86_400_000 != int(row["day"]) or (max(row["start"], row["end"] - 1) + offset) // 86_400_000 != int(row["day"]):
            faults.append(f"a row lies outside its day: {row['day']}, {row['start']} to {row['end']}")
        # Cut at a midnight: one use still.
        same = next((r for r in timed if r["ended_by"] == "-" and r["end"] == row["start"] and row["started_by"] == "-"
                     and all(r[k] == row[k] for k in ("kind", "sensor", "silence", "candidates"))), None)
        if same is None:
            timed.append(row)
        else:
            same.update({k: row[k] for k in ("end", "ended_by", "screen_end", "lock_end")})
    uses = [dict(u, sensor=u["key"] if u["kind"] == "camera" else u.get("source"), made_by=made.get(u["n"], (None,))[0])
            for u in whole_uses(sessions) if u["end"] is not None]
    uses.sort(key=lambda u: u["start"])
    row_of = {}

    def told(path):
        return f"{path[0]['kind']} {path[0]['sensor']} {path[0]['start']} to {path[-1]['end']}" + (f", in {len(path)} pieces" if len(path) > 1 else "")

    def wrong(row, path):
        """What the row says otherwise than the uses it would be of."""
        first, last, name, out = path[0], path[-1], told(path), []
        for key in ("started_by", "screen_start", "lock_start"):
            if row.get(key) != first.get(key):
                out.append(f"{name}: {key} is {row.get(key)}, the log's {first.get(key)}")
        for key in ("ended_by", "screen_end", "lock_end"):
            if row.get(key) != last.get(key):
                out.append(f"{name}: {key} is {row.get(key)}, the log's {last.get(key)}")
        allowed = {"-"} if first["kind"] == "camera" else silences(path, calls)
        if row["silence"] not in allowed:
            out.append(f"{name}: its silence is {row['silence']}, the log's {' or '.join(sorted(allowed))}")
        apps = [c[0] for c in parse_candidates(row["candidates"])]
        if len(path) == 1:
            if row["candidates"] != first.get("candidates"):
                out.append(f"{name}: its apps are {row['candidates']}, the log's {first.get('candidates')}")
            return out
        firsts = {first_app(u) for u in path}
        if len(firsts) == 1 and firsts != {None} and apps[:1] != list(firsts):
            out.append(f"{name}: its first app is {apps[:1]}, the log's {first_app(first)}")
        for u in path:
            # The app that made a piece away from any call is named, whoever made the others.
            if u["made_by"] and u["made_by"] not in apps and in_a_call(u["start"], u["start"], calls) is False:
                out.append(f"{name}: {u['made_by']}, which made a piece of it, is not among its apps")
        return out

    for row in timed:
        free = [u for u in uses if (u["kind"], u["sensor"]) == (row["kind"], row["sensor"]) and u["n"] not in row_of]
        fits = paths(free, row["start"], row["end"])
        if not fits:
            faults.append(f"a row is no use's: {row['kind']} {row['sensor']} {row['start']} to {row['end']}")
            continue
        path = next((p for p in fits if not wrong(row, p)), fits[0])
        for u in path:
            row_of[u["n"]] = row
        if in_a_call(path[0]["start"], path[-1]["end"], calls):
            faults.append(f"{told(path)}, which a call touches, is in the history with its times")
        else:
            faults += wrong(row, path)
    # One app's pieces are in one row, or a call touches the whole of them and none is.
    for one in uses:
        then = next((u for u in uses if link(one, u) == "must"), None)
        if then is not None and row_of.get(one["n"]) is not row_of.get(then["n"]):
            faults.append(f"the pieces of one recorder are apart in the history: {told([one])}, and {told([then])}")
    left = [u for u in uses if u["n"] not in row_of]
    while left:
        path = [left.pop(0)]
        while True:
            then = next((u for u in left if link(path[-1], u) == "must"), None)
            if then is None:
                break
            left.remove(then)
            path.append(then)
        # With another that may go on from it, or it from that, a call may touch the two.
        beside = [u for u in uses if u["n"] not in row_of and (link(path[-1], u) or link(u, path[0]))]
        if in_a_call(path[0]["start"], path[-1]["end"], calls) is False and all(in_a_call(u["start"], u["end"], calls) is False for u in beside):
            faults.append(f"no row like {told(path)}")
    return faults


def cases_that_show(sessions, calls, made, lacking=None):
    """The cases made for the history that show nothing, since another call lies too near them or too far, each with why; and what
    each of the others showed. `calls`: each by its case, its ring and its end; `lacking`: why the log lacks a case's recordings,
    each with how many."""
    faults, shown, lacking = [], [], lacking or {}

    def near(use_start, use_end, those):
        """Which of those calls touch a use, or may, by their cases."""
        return ", ".join(f"{c}'s, rung {rung - use_end:+} ms from its end" for c, rung, over in those if in_a_call(use_start, use_end, [(rung, over)]) is not False)
    uses = {u["n"]: u for u in whole_uses(sessions) if u["end"] is not None}
    for case in (*SPAN_CASES, NEAR_CASE):
        mine = sorted((uses[n] for n, (_, c) in made.items() if c == case and n in uses), key=lambda u: u["start"])
        own = [(rung, over) for c, rung, over in calls if c == case]
        others = [call for call in calls if call[0] != case]
        if not mine:
            continue
        if not own:
            faults.append(f"{case} shows nothing: its call is not in the run")
        elif case in SPAN_CASES:
            start, end = mine[0]["start"], mine[-1]["end"]
            if len(mine) < SPAN_CASES[case]:
                why = ", ".join(f"{n} {what}" for what, n in lacking.get(case, {}).items())
                shown.append(f"{case} not judged as a whole, {len(mine)} of its {SPAN_CASES[case]} recordings being logged" + (f" ({why})" if why else ""))
            elif near(start, end, calls):
                faults.append(f"{case} shows nothing: a call lies at its edge, or ended less than two minutes before it: {near(start, end, calls)}")
            elif not (start < own[0][0] and own[0][1] < end):
                faults.append(f"{case} shows nothing: its call is not within it")
            else:
                shown.append(f"{case} across its call")
        else:
            for u in mine:
                if in_a_call(u["start"], u["end"], own) is not True:
                    faults.append(f"{case} shows nothing of the recording at {u['start']}: its own call is not near it")
                elif near(u["start"], u["end"], others):
                    faults.append(f"{case} shows nothing of the recording at {u['start']}: its own call alone is to touch it, and another does or may: "
                                  + near(u["start"], u["end"], others))
            if not any(f.startswith(case) for f in faults):
                shown.append(f"{case}, {len(mine)} beside its call")
    return faults, shown


def call_network(out, raw):
    """The connections the phone's own apps opened in each of the run's stretches (run.txt's `stretch CASE FROM TO`), from the
    connection log's dump, read and not kept: of each only the app, when, and how many. A flow that a segment goes on with was
    opened before."""
    apps, stretches, opened = {}, [], {}
    with open(os.path.join(out, "run.txt"), encoding="utf-8") as f:
        for line in f:
            p = line.split()
            if len(p) == 3 and p[0] == "phone-app":
                apps.setdefault(p[2], []).append(p[1])
            elif len(p) == 4 and p[0] == "stretch":
                stretches.append((p[1], int(p[2]), int(p[3])))
            elif len(p) == 5 and p[0] == "phone-call":
                # Each call of the run, whatever its case: what opened within ten seconds of its ring.
                stretches.append((f"ring:{p[1]}", int(p[2]), int(p[2]) + 10_000))
    for line in raw.splitlines():
        p = line.split()
        flow, at = (next((x.split("=", 1)[1] for x in p if x.startswith(k)), None) for k in ("flow=", "at="))
        if len(p) > 3 and p[0] == "log-record" and p[1] in ("tcp", "udp") and flow and at:
            known = opened.get(flow)
            if known is None or int(at.split("-")[0]) < known[0]:
                opened[flow] = (int(at.split("-")[0]), p[2])
    rows = []
    if opened:
        # The whole of the log, the control: that an app opened none in a stretch says something only where it opened some in the run.
        stretches.append(("whole-log", min(at for at, _ in opened.values()), max(at for at, _ in opened.values()) + 1))
    for case, start, end in stretches:
        inside = [(at, uid) for at, uid in opened.values() if start <= at < end]
        for uid, names in sorted(apps.items(), key=lambda a: a[1]):
            seconds = sorted((at - start) / 1000 for at, u in inside if u == uid)
            rows.append({"stretch": case, "seconds": (end - start) // 1000, "app": "+".join(sorted(set(names))), "connections": len(seconds),
                         "opened_at_s": ",".join(f"{s:.1f}" for s in seconds) if seconds and case != "whole-log" else "-"})
        others = [uid for _, uid in inside if uid not in apps]
        rows.append({"stretch": case, "seconds": (end - start) // 1000, "app": f"{len(set(others))} others", "connections": len(others), "opened_at_s": "-"})
    write_tsv(os.path.join(out, "call-network.tsv"), rows, ["stretch", "seconds", "app", "connections", "opened_at_s"])
    return rows


def silenced_summary(pairs):
    states = [s for _, s in pairs if s is not None]
    if not states:
        return None, None
    return states[0], any(states)


def check(out, quiet=False):
    run = read_run(out)
    run_id = run.get("run", "")
    kind = run.get("kind", "emulator")
    uses = read_fixture(os.path.join(out, "fixture.log"), run_id)
    parts, timeline = read_observer(os.path.join(out, "observer.txt"))
    # The product splits a use where a call begins and ends: its parts are one use of the fixture's.
    sessions = whole_uses(parts)
    events = read_trace(os.path.join(out, "trace.bin"))
    advanced_uid = int(run.get("uid_advanced", "-1") or -1)
    uid_of = {FIX: int(run.get("uid_fixture", "-1") or -1), FIX2: int(run.get("uid_second", "-1") or -1)}
    named = named_uids(out)
    exclude = {advanced_uid}
    observed = kind != "phone-fixture-only"
    # The phone's own calls the run made, and whether each came up (run.sh: `call CASE STATES`, 2 off the hook).
    calls_up = {}
    with open(os.path.join(out, "run.txt"), encoding="utf-8") as f:
        for line in f:
            p = line.split()
            if len(p) >= 2 and p[0] == "call":
                calls_up[p[1]] = len(p) > 2 and "2" in p[2].split(",")
    rows, rule_rows, problems, notes = [], [], [], []
    matched = set()
    # Which app made each session, and in which case, by the fixture's own word.
    made = {}
    counts = {k: [0, 0] for k in ("logged", "times", "silenced", "candidates", "first", "calls", "no_false_call", "refused")}
    # Why a recording was not logged, reported beside criterion 1, which counts it either way: Android's own list held it
    # nowhere where the fixture's reading of its own recording's configuration found none (Android 10's emulator image,
    # while the Google app listened for its wake word); one the fixture did read is the log's to answer for.
    unlisted, unanswered = [], []
    # Of the first, and of those listed late, the ones this run shows to be Android's own: named, not judged.
    own_list = observed and androids_own(run, uses, sessions)
    apart, late = [], []
    # Why the log lacks a case's recordings, by the case: how many Android refused, and how many it listed nowhere.
    lacking = {}
    # Reported, not judged: the candidates read at the close (the record judges the open's).
    at_close = {"among": [0, 0], "first": [0, 0]}

    def fail(criterion, text):
        problems.append(f"{criterion}: {text}")

    for u in uses:
        if u.get("kind") not in ("mic", "camera"):
            continue
        case = u.get("case", "")
        meta = CASE.get(case, (case, True, False, "", ""))
        row = {k: u.get(k, "") for k in ("case", "pkg", "where", "kind", "source", "camera", "session", "result", "error")}
        row["fixture_silenced"] = u.get("silenced", "")
        refused = u.get("result") != "ok" and not cut_short(u)
        if not observed:
            rows.append(row)
            continue
        if u["kind"] == "mic":
            candidates = [s for s in sessions if s["kind"] == "mic" and s["key"] == u.get("session") and s["n"] not in matched]
            lo, hi = int(u.get("start") or 0), int(u.get("started") or 0)
            end_lo, end_hi = int(u.get("end") or 0), int(u.get("stopped") or 0)
        else:
            lo, hi = int(u.get("open") or 0), int(u.get("opened") or u.get("open") or 0)
            # The end: where Android cut a camera it had opened, its cut and the close's answer (the review's finding 6);
            # otherwise the fixture's close and the close's answer.
            cut_at, closed = int(u.get("cut_at") or 0), int(u.get("closed") or 0)
            if cut_at > 0:
                end_lo, end_hi = cut_at, max(cut_at, closed)
            else:
                end_lo, end_hi = int(u.get("close") or 0), closed or int(u.get("close") or 0)
            candidates = [s for s in sessions if s["kind"] == "camera" and s["key"] == u.get("camera") and s["n"] not in matched
                          and lo - TOLERANCE_MS <= s["start"] <= max(hi, lo) + TOLERANCE_MS]
        if refused:
            # A refused use must leave no session: a recording's own session, or its camera opened in its window.
            counts["refused"][1] += 1
            if u["kind"] == "mic":
                phantom = [s for s in sessions if s["kind"] == "mic" and s["key"] == u.get("session")
                           and u.get("session") not in ("-1", "", None)]
            else:
                phantom = [s for s in sessions if s["kind"] == "camera" and s["key"] == u.get("camera")
                           and lo - TOLERANCE_MS <= s["start"] <= lo + 10 * TOLERANCE_MS]
            if phantom:
                for s in phantom:
                    matched.add(s["n"])
                row["observer"] = ",".join(s["n"] for s in phantom)
                row["note"] = "refused by Android, yet a session was logged"
                fail("refused", f"{case} {u['pkg']} {u['kind']}: Android refused it ({u.get('error')}) and session {row['observer']} was logged")
            else:
                counts["refused"][0] += 1
                row["note"] = "refused by Android, no session logged"
                why = lacking.setdefault(case, {})
                why["refused by Android"] = why.get("refused by Android", 0) + 1
            rows.append(row)
            continue
        # Never one of the control's: left out or late with the Google app disabled, it makes `own_list` false.
        excusable = own_list and u["kind"] == "mic" and int(u.get("bytes") or 0) > 0
        if excusable and not candidates and first_listed(u) is None:
            apart.append(case)
            why = lacking.setdefault(case, {})
            why["listed nowhere by Android"] = why.get("listed nowhere by Android", 0) + 1
            row["note"] = "not logged: Android listed it nowhere, its own omission"
            rows.append(row)
            continue
        counts["logged"][1] += 1
        if not candidates:
            listed = u["kind"] != "mic" or first_listed(u) is not None
            (unanswered if listed else unlisted).append(case)
            row["note"] = "not logged" if listed else "not logged: Android listed it nowhere"
            fail("1 logged", f"{case} {u['pkg']} {u['kind']} {u.get('session', u.get('camera'))}: no session")
            rows.append(row)
            continue
        s = min(candidates, key=lambda s: abs(s["start"] - lo))
        matched.add(s["n"])
        made[s["n"]] = (u["pkg"], case)
        counts["logged"][0] += 1
        row["observer"] = s["n"]
        if excusable and first_listed(u) is not None and first_listed(u) - hi > TOLERANCE_MS:
            # Android listed it only then, for the fixture that made it too.
            late.append(f"{case}:{first_listed(u) - lo}ms")
            lo = hi = first_listed(u)
            row["note"] = "listed late by Android, its own omission: the start is measured from there"
        start_d = s["start"] - lo
        end_d = (s["end"] - end_lo) if s["end"] is not None else None
        row["start_delta_ms"] = start_d
        row["end_delta_ms"] = "open" if end_d is None else end_d
        times_ok = (lo - TOLERANCE_MS <= s["start"] <= hi + TOLERANCE_MS) and s["end"] is not None and \
            (end_lo - TOLERANCE_MS <= s["end"] <= end_hi + TOLERANCE_MS)
        counts["times"][1] += 1
        if times_ok:
            counts["times"][0] += 1
        else:
            fail("1 times", f"{case} {u['pkg']} {u['kind']}: start {start_d:+} ms, end {row['end_delta_ms']} ms from the fixture's")
        row["times_ok"] = times_ok
        if u["kind"] == "mic":
            own = [(int(t), {"true": True, "false": False}.get(v)) for t, v in
                   (x.split(":", 1) for x in u.get("silenced", "").split("|") if ":" in x)]
            f_first, f_ever = silenced_summary(own)
            o_first, o_ever = silenced_summary(s["silenced_list"])
            row["observer_silenced"] = s.get("silenced", "")
            counts["silenced"][1] += 1
            ok = silence_matches(own, s["silenced_list"], sound=int(u.get("nonzero") or 0) > 0, held=held_back(u))
            row["silenced_ok"] = ok
            if ok:
                counts["silenced"][0] += 1
            else:
                fail("2 silenced", f"{case} {u['pkg']}: the fixture's own {f_first}/{f_ever}, the log's {o_first}/{o_ever}")
        names = [c[0] for c in s["cands"]]
        names_end = [c[0] for c in s["cands_end"]]
        row["candidates"] = s.get("candidates", "-")
        row["candidates_end"] = s.get("candidates_end", "-")
        rank = names.index(u["pkg"]) + 1 if u["pkg"] in names else None
        row["rank"] = rank if rank else "-"
        # Judged at the open, the moment the log reads its candidates for the session; the close's reading is reported.
        counts["candidates"][1] += 1
        at_close["among"][1] += 1
        at_close["among"][0] += u["pkg"] in names_end
        if u["pkg"] in names:
            counts["candidates"][0] += 1
        else:
            fail("3 candidates", f"{case} {u['pkg']} {u['kind']}: not among the open's {row['candidates']} (the close's: {row['candidates_end']})")
        if meta[1]:
            counts["first"][1] += 1
            at_close["first"][1] += 1
            at_close["first"][0] += first_of(s["cands_end"], u["pkg"])
            if first_of(s["cands"], u["pkg"]):
                counts["first"][0] += 1
            else:
                fail("3 first", f"{case} {u['pkg']} {u['kind']}: alone, ranked {row['rank']} at the open in {row['candidates']}")
        rule_v, mode = verdict(s, timeline, events, exclude)
        v = call_verdict(s, timeline)
        row["call_mode"] = "phone" if v != "no-call" else mode
        row["verdict"] = v
        row["rule_verdict"] = rule_v
        row["screen"] = s.get("screen_start", "-") + "/" + s.get("screen_end", "-")
        screen_off = "off" in (s.get("screen_start"), s.get("screen_end"))
        logged_as = "call" if v == "call" else ("screen-off-without-call" if screen_off else "no-call")
        if v == "split":
            logged_as = "partly-screen-off-without-call" if screen_off else "partly-call"
        row["logged_as"] = logged_as
        if meta[2] and calls_up.get(case, True) is False:
            row["note"] = "the phone's call did not come up: not a case of a call"
            notes.append(f"{case}: the emulator's call did not come up, so the case says nothing of calls")
        elif meta[2]:
            counts["calls"][1] += 1
            if logged_as.endswith("screen-off-without-call") or (v in ("no-call", "unknown") and screen_off):
                fail("4 calls", f"{case} {u['pkg']} {u['kind']}: during a call, logged as {logged_as} (mode {mode}, rule {rule_v})")
            else:
                counts["calls"][0] += 1
        else:
            # Criterion 5 (the review's finding 3): a session of a case without a call is not logged as a call, not even
            # in part: the stalkerware case, a recorder that claims a call (ADR 0060, decision 8).
            counts["no_false_call"][1] += 1
            if logged_as in ("call", "partly-call", "partly-screen-off-without-call"):
                fail("5 no false call", f"{case} {u['pkg']} {u['kind']}: no call, logged as {logged_as} (mode {mode}, rule {rule_v})")
            else:
                counts["no_false_call"][0] += 1
        if mode == "communication" or (events is not None and CASE.get(case, ("", True, False, "", ""))[4].find("traffic") >= 0):
            proposed = {i: h for i, _, h in windows(events, s["start"], s["end"], exclude, RULE_PROPOSED)}
            for i, per, holds in windows(events, s["start"], s["end"], exclude):
                for uid, c in sorted(per.items()):
                    who = app_of(uid, uid_of, named)
                    rule_rows.append({"case": case, "session": s["n"], "window": i, "app": who, "up_packets": c[0],
                                      "down_packets": c[1], "up_bytes": c[2], "down_bytes": c[3], "seconds_both": c[4],
                                      "holds_proposed": proposed.get(i), "holds": holds})
        rows.append(row)

    # The manual cases' sessions (run.txt's marks: face unlock, the real call), which the fixture did not make: each
    # with its call mode and verdict, a call's counted in criterion 4, its windows in the rule's table.
    marks = []
    with open(os.path.join(out, "run.txt"), encoding="utf-8") as f:
        for line in f:
            p = line.split()
            if len(p) == 4 and p[0] == "mark":
                marks.append((p[1], int(p[2]), int(p[3])))
    manual = []
    for s in sessions:
        if s["n"] in matched:
            continue
        # The mark that holds the session's start, else one within 2 s of it.
        case = next((c for c, lo, hi in marks if lo <= s["start"] <= hi), None) or \
            next((c for c, lo, hi in marks if lo - 2000 <= s["start"] <= hi + 2000), None)
        if case is None:
            continue
        matched.add(s["n"])
        # On a phone the trace is kept only within the marks (phone_trace), so a session's traffic is judged over the
        # part inside its case's window only, and the rest is reported as untraced: the A56's first session judged an
        # IMO call that outlasted its window on windows with no trace kept, and read it as no call.
        judged, untraced = s, 0
        if kind != "emulator" and s["end"] is not None:
            lo, hi = next((lo, hi) for c, lo, hi in marks if c == case)
            a, b = max(s["start"], lo), min(s["end"], hi)
            untraced = (s["end"] - s["start"]) - max(0, b - a)
            if untraced > 0:
                judged = dict(s, start=a, end=max(a, b))
        # The verdict is the phone's own call (ADR 0060, amended 2026-12-21), over the whole session; the traffic rule is
        # reported over its traced part only.
        v = call_verdict(s, timeline)
        rule_v, mode = verdict(judged, timeline, events, exclude)
        screen_off = "off" in (s.get("screen_start"), s.get("screen_end"))
        logged_as = "call" if v == "call" else ("screen-off-without-call" if screen_off else "no-call")
        if v == "split":
            logged_as = "partly-screen-off-without-call" if screen_off else "partly-call"
        if judged is not s and mode == "communication" and judged["end"] - judged["start"] < WINDOW_MS:
            # Less than a window of it was traced: the rule has no verdict.
            rule_v = "untraced"
        ws = windows(events, judged["start"], judged["end"], exclude) if mode == "communication" and rule_v != "untraced" else []
        held = [w[2] for w in ws]
        # Which apps met the rule in the windows that held: the rule takes any app but Advanced, not the one recording.
        held_by = sorted({app_of(uid, uid_of, named) for _, per, h in ws if h for uid, c in per.items() if meets(c)})
        extra = f"rule_verdict={rule_v} untraced_s={max(0, untraced) // 1000} held_by={','.join(held_by) or '-'}"
        if ws:
            # Reported, not judged: the windows held at other byte terms, and on the first candidate's own traffic only
            # (where the run names it), for the record's reading of the real calls.
            def held_at(rule, skip=exclude):
                w2 = windows(events, judged["start"], judged["end"], skip, rule)
                return f"{sum(1 for w in w2 if w[2])}/{len(w2)}"
            extra += " bytes_sweep=" + ",".join(f"{b}:{held_at((RULE[0], b, RULE[2]))}" for b in (256, 512, 768, 1024, 1536))
            uid = next((u for u, name in named.items() if s["cands"] and name == s["cands"][0][0]), None)
            if uid is not None:
                extra += f" own_app_held={held_at(RULE, {e[1] for e in events} - {uid})}"
        if judged is not s:
            extra += f" judged={judged['start']}-{judged['end']}"
        manual.append((case, s, "phone" if v != "no-call" else mode, v, logged_as, f"{sum(held)}/{len(held)}" if held else "-", extra))
        s = judged
        # A manual case is a call where the phone's own call mode was seen within its window, whatever it planned.
        lo, hi = next((lo, hi) for c, lo, hi in marks if c == case)
        phone_call = any(t["what"] == "sensor-mode" and t.get("mode") in PHONE_MODES and "at" in t and lo <= t["at"] <= hi
                         for t in timeline)
        if phone_call:
            counts["calls"][1] += 1
            if logged_as.endswith("screen-off-without-call") or (v == "no-call" and screen_off):
                fail("4 calls", f"{case} session {s['n']} ({s['kind']}): in a window with the phone's call, logged as {logged_as}")
            else:
                counts["calls"][0] += 1
        else:
            counts["no_false_call"][1] += 1
            if logged_as in ("call", "partly-call", "partly-screen-off-without-call"):
                fail("5 no false call", f"{case} session {s['n']} ({s['kind']}): no phone call, logged as {logged_as}")
            else:
                counts["no_false_call"][0] += 1
        if mode == "communication" and rule_v != "untraced":
            proposed = {i: h for i, _, h in windows(events, s["start"], s["end"], exclude, RULE_PROPOSED)}
            for i, per, holds in windows(events, s["start"], s["end"], exclude):
                for uid, c in sorted(per.items()):
                    who = app_of(uid, uid_of, named)
                    rule_rows.append({"case": case, "session": s["n"], "window": i, "app": who, "up_packets": c[0],
                                      "down_packets": c[1], "up_bytes": c[2], "down_bytes": c[3], "seconds_both": c[4],
                                      "holds_proposed": proposed.get(i), "holds": holds})
    unexplained = [s for s in sessions if s["n"] not in matched]
    sweep = []
    if events is not None:
        communication = [(row["case"], next(x for x in sessions if x["n"] == row["observer"])) for row in rows
                         if row.get("call_mode") == "communication" and row.get("observer")]
        for steady in (0.0, 0.8):
            for packets in (3, 5, 10, 20, 40):
                for size in (256, 1024, 4096):
                    for window in (2000, 5000, 10000):
                        verdicts = {}
                        for case, s in communication:
                            v, _ = verdict(s, timeline, events, exclude, (packets, size, steady), window)
                            verdicts[case] = v if verdicts.get(case, v) == v else "mixed"
                        right = sum(1 for c, v in verdicts.items() if (v == "call") == (c in TRAFFIC_CALLS))
                        sweep.append({"packets": packets, "bytes": size, "window_ms": window, "steady": steady, "right": right,
                                      "of": len(verdicts), "verdicts": " ".join(f"{c}={v}" for c, v in sorted(verdicts.items()))})

    write_tsv(os.path.join(out, "results.tsv"), rows, ["case", "pkg", "where", "kind", "source", "camera", "session", "result",
              "error", "observer", "start_delta_ms", "end_delta_ms", "times_ok", "fixture_silenced", "observer_silenced",
              "silenced_ok", "rank", "candidates", "candidates_end", "screen", "call_mode", "verdict", "rule_verdict", "logged_as", "note"])
    write_tsv(os.path.join(out, "rule.tsv"), rule_rows, ["case", "session", "window", "app", "up_packets", "down_packets",
              "up_bytes", "down_bytes", "seconds_both", "holds_proposed", "holds"])
    write_tsv(os.path.join(out, "sweep.tsv"), sweep, ["packets", "bytes", "window_ms", "steady", "right", "of", "verdicts"])
    lines = [f"run {run_id} kind {kind} sdk {run.get('sdk', '?')} release {run.get('release', '?')} model {run.get('model', '?')}",
             f"build {run.get('build', '?')}", f"advanced {run.get('advanced', 'org.visadahyu.datapavan.advanced')}",
             f"trace {'yes' if events is not None else 'no'} events {len(events or [])}"]
    if observed:
        names = {"logged": "1 every session logged", "times": "1 start and end within 1 s", "silenced": "2 silenced state right",
                 "candidates": "3 the fixture among the candidates", "first": "3 first where it was the only one",
                 "calls": "4 no call logged as screen off without a call",
                 "no_false_call": "5 no session without a call logged as a call",
                 "refused": "a use Android refused left no session"}
        criteria = {"logged": "1 logged", "times": "1 times", "silenced": "2 silenced", "candidates": "3 candidates", "first": "3 first",
                    "calls": "4 calls", "no_false_call": "5 no false call", "refused": "refused"}

        def at_fault(criterion):
            """What a criterion's FAIL line says is wrong: its first faults, each whole; every one has its line further down (`problem`)."""
            mine = [text for c, text in (p.split(": ", 1) for p in problems) if c == criterion]
            return f"; at fault: {' | '.join(mine[:3])}" + (f" | and {len(mine) - 3} more (problem lines)" if len(mine) > 3 else "") if mine else ""
        for key, label in names.items():
            got, of = counts[key]
            lines.append(f"{'PASS' if got == of else 'FAIL'} {label}: {got} of {of}{at_fault(criteria[key]) if got != of else ''}")
        history = os.path.join(out, "history.txt")
        if os.path.exists(history):
            with open(history, encoding="utf-8", errors="replace") as f:
                told = [line.strip() for line in f if line.startswith("sensor-row ") or line.startswith("sensor-history ")]
            rows_read = [fields(line) for line in told if line.startswith("sensor-row ")]
            head = next((fields(line) for line in told if line.startswith("sensor-history open")), None)
            calls = []
            with open(os.path.join(out, "run.txt"), encoding="utf-8") as f:
                for line in f:
                    p = line.split()
                    # One that nobody took is no call (ADR 0060, decision 8), and has no time of an answer.
                    if len(p) == 5 and p[0] == "phone-call" and p[3] != "0":
                        calls.append((p[1], int(p[2]), int(p[4])))
            shown = []
            if head is None:
                faults = ["the history did not open"]
            else:
                faults = history_faults(parts, rows_read, [(rung, over) for _, rung, over in calls], int(head["today"]), int(head["offset_ms"]), made)
                nothing, shown = cases_that_show(parts, calls, made, lacking)
                faults += nothing
            for fault in faults:
                fail("6 history", fault)
            lines.append(f"{'FAIL' if faults else 'PASS'} 6 the history holds the uses no call touched, each once, and no other: "
                         f"{sum(row.get('what') == 'session' for row in rows_read)} rows with times, {len(calls)} calls of the phone's"
                         + at_fault("6 history") + (f"; {'shown all the same: ' if faults else ''}{'; '.join(shown)}" if shown else ""))
        network = os.path.join(out, "call-network.tsv")
        if os.path.exists(network):
            with open(network, encoding="utf-8") as f:
                for line in f.read().splitlines()[1:]:
                    stretch, seconds, app, count, at = line.split("\t")
                    lines.append(f"network {stretch} ({seconds} s, reported and not judged): {app} opened {count} connections" + (f", at {at} s" if at != "-" else ""))
        if apart or late:
            lines.append(f"Android 10's own list, not judged: held nowhere {len(apart)}{' ' + ','.join(apart) if apart else ''}; "
                         f"held late {len(late)}{' ' + ','.join(late) if late else ''}")
        if unlisted or unanswered:
            lines.append(f"not logged, Android's own list having held it nowhere: {len(unlisted)}{' ' + ','.join(unlisted) if unlisted else ''}; "
                         f"though Android listed it: {len(unanswered)}{' ' + ','.join(unanswered) if unanswered else ''}")
        lines.append(f"at the close (reported, not judged): among the candidates {at_close['among'][0]} of {at_close['among'][1]}, "
                     f"first where alone {at_close['first'][0]} of {at_close['first'][1]}")
        for case, s, mode, v, logged_as, held, extra in manual:
            lines.append(f"manual {case} n={s['n']} kind={s['kind']} key={s['key']} source={s.get('source', '-')} start={s['start']} "
                         f"end={s['end']} screen={s.get('screen_start', '-')}/{s.get('screen_end', '-')} mode={mode} verdict={v} "
                         f"windows_held={held} {extra} logged_as={logged_as} candidates={s.get('candidates', '-')}")
        # Each manual case's window (run.txt's marks): its sessions, and the audio modes the observer saw in it, so that
        # a call with no session (the carrier's, whose audio no app records) still shows its mode.
        # What each window shows, whatever the case planned (the maintainer's calls need not follow the plan): the
        # phone's own call mode, and the first candidate of each recording and camera session.
        for case, lo, hi in marks:
            seen = [t.get("mode") for t in timeline if t["what"] == "sensor-mode" and "at" in t and lo <= t["at"] <= hi]
            mine = [m[1] for m in manual if m[0] == case]
            first = {k: sorted({x["cands"][0][0] for x in mine if x["kind"] == k and x["cands"]}) for k in ("mic", "camera")}
            lines.append(f"mark {case} start={lo} end={hi} sessions={len(mine)} "
                         f"modes={','.join(dict.fromkeys(m for m in seen if m)) or '-'} "
                         f"phone_mode={'yes' if set(seen) & PHONE_MODES else 'no'} "
                         f"recording_first={','.join(first['mic']) or '-'} camera_first={','.join(first['camera']) or '-'}")
        lines.append(f"sessions the fixture did not make: {len(unexplained)}")
        for s in unexplained:
            lines.append(f"  unexplained n={s['n']} kind={s['kind']} key={s['key']} source={s.get('source', '-')} "
                         f"start={s['start']} end={s['end']} candidates={s.get('candidates', '-')}")
    else:
        lines.append("the phone without the network part's observer: the fixture's own outcomes only")
    for u in uses:
        if u.get("kind") in ("fgs", "mode", "traffic", "refused", "case"):
            lines.append("fixture " + " ".join(f"{k}={u[k]}" for k in ("case", "pkg", "where", "kind", "result", "set", "got",
                                                                       "way", "sent", "received", "error", "why") if k in u))
    lines += [f"problem {p}" for p in problems]
    lines += [f"note {n}" for n in notes]
    with open(os.path.join(out, "summary.txt"), "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    if not quiet:
        print("\n".join(lines))
    return 3 if problems else 0


def write_tsv(path, rows, columns):
    with open(path, "w", encoding="utf-8") as f:
        f.write("\t".join(columns) + "\n")
        for r in rows:
            f.write("\t".join(str(r.get(c, "")) for c in columns) + "\n")


def phone_filter(out, raw):
    """A phone's dump, kept only where it is the fixture's: sessions within 2 s of a use the fixture logged or of a
    manual case's marks (run.txt's `mark CASE START END`), the timeline within the same windows; the rest counted."""
    run = read_run(out)
    spans = []
    for u in read_fixture(os.path.join(out, "fixture.log"), run.get("run", "")):
        a = [int(u.get(k, "0")) for k in ("start", "open", "at") if u.get(k, "0").isdigit() and int(u.get(k, "0")) > 0]
        b = [int(u.get(k, "0")) for k in ("stopped", "closed", "at", "end") if u.get(k, "0").isdigit() and int(u.get(k, "0")) > 0]
        if a and b:
            spans.append((min(a), max(b)))
    with open(os.path.join(out, "run.txt"), encoding="utf-8") as f:
        for line in f:
            p = line.split()
            if len(p) == 4 and p[0] == "mark":
                spans.append((int(p[2]), int(p[3])))
    # A recorder in pieces is one use, longer than any piece: uses that follow each other within half a second count as one window too (the
    # Galaxy A40, 2026-12-28, whose one card of five pieces was dropped, and the check then missed it).
    joined = []
    for lo, hi in sorted(spans):
        if joined and lo - joined[-1][1] <= 500:
            joined[-1] = (joined[-1][0], max(hi, joined[-1][1]))
        else:
            joined.append((lo, hi))
    spans = [(lo - 2000, hi + 2000) for lo, hi in spans + joined]
    kept, dropped = [], 0
    for line in raw.splitlines():
        line = line.strip()
        d = fields(line)
        if line.startswith(("sensor-session ", "sensor-use ")):
            # What "Now" holds of a use joins the pieces of it, and only one with both its ends in the fixture's own is the fixture's.
            start = int(d["start"]) if d.get("start", "").isdigit() else 0
            end = int(d["end"]) if d.get("end", "").isdigit() else start
            either = any if line.startswith("sensor-session ") else all
            if any(either(lo <= edge <= hi for edge in (start, end)) for lo, hi in spans):
                kept.append(line)
            else:
                dropped += 1
        elif line.startswith("sensor-beside "):
            # No time to tell whose it is.
            dropped += 1
        elif line.startswith("sensor-ops-grant "):
            # BH3's spike (check_ops.py): when the observer saw the grant, a time and a yes or no, outside any use.
            kept.append(line)
        elif line.startswith("sensor-") and "at" in d:
            if any(lo <= int(d["at"]) <= hi for lo, hi in spans):
                kept.append(line)
            else:
                dropped += 1
        elif line.startswith("sensor-"):
            kept.append(line)
    kept.append(f"sensor-filtered dropped={dropped}")
    with open(os.path.join(out, "observer.txt"), "w", encoding="utf-8") as f:
        f.write("\n".join(kept) + "\n")


def phone_trace(out, raw, base=1_000_000):
    """A phone's trace drain, kept only where it is the run's: the fixtures' events, and within a manual case's marks
    every app's, Advanced's own and the named call apps' (run.txt's `uid_named`) by their UIDs, each other app's UID
    replaced by base and its rank; added to trace.bin as one drain (a run on the Galaxy A56 drains after each call, each
    drain with a base of its own)."""
    run = read_run(out)
    own = {int(run.get("uid_fixture", "-1") or -1), int(run.get("uid_second", "-1") or -1)}
    kept_uids = set(named_uids(out)) | {int(run.get("uid_advanced", "-1") or -1)}
    marks = []
    with open(os.path.join(out, "run.txt"), encoding="utf-8") as f:
        for line in f:
            p = line.split()
            if len(p) == 4 and p[0] == "mark":
                marks.append((int(p[2]), int(p[3])))
    if len(raw) < 32:
        return
    wall0 = struct.unpack_from("<4sHHQQII", raw, 0)[3]
    kept, others, offset = [], {}, 0
    while offset + 32 <= len(raw):
        magic, version, _flags, wall, _boot, _dropped, count = struct.unpack_from("<4sHHQQII", raw, offset)
        if magic != b"DPLT" or version != 1:
            break
        offset += 32
        for _ in range(count):
            ms, flow, uid, bits = struct.unpack_from("<IQII", raw, offset)
            offset += 20
            if flow == 0xFFFFFFFFFFFFFFFF:
                continue
            t = wall + ms
            if uid in own:
                kept.append((t - wall0, flow, uid, bits))
            elif any(lo <= t <= hi for lo, hi in marks):
                kept.append((t - wall0, flow, uid if uid in kept_uids else others.setdefault(uid, base + len(others)), bits))
    with open(os.path.join(out, "trace.bin"), "ab") as f:
        f.write(struct.pack("<4sHHQQII", b"DPLT", 1, 0, wall0, 0, 0, len(kept)))
        for ms, flow, uid, bits in kept:
            f.write(struct.pack("<IQII", ms, flow, uid, bits))


VERSIONS = ("10", "11", "12", "14", "15", "16")  # Of the table's: 13 is BH3's spike's, 17 does not hold up on GitHub's runners.


def matrix(asked, message, table):
    """The workflow's matrix: each version to run with its API level, from the table of pinned images (emulator-images.tsv)."""
    known = dict(line.split("\t")[:2] for line in table.splitlines() if line and not line.startswith("#"))
    named = re.search(r"^Sensor-versions: *(.+?) *$", message, re.M)
    wanted = list(VERSIONS) if asked == "all" else [asked] if asked else re.split(r"[ ,]+", named[1]) if named else []
    if unknown := [v for v in wanted if v not in VERSIONS]:
        raise ValueError(f"no such version to run: {', '.join(unknown)} (of {', '.join(VERSIONS)})")
    return json.dumps([{"android": v, "api": known[v]} for v in VERSIONS if v in wanted])


def matrix_test():
    with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "emulator-images.tsv"), encoding="utf-8") as f:
        table = f.read()
    said = "The pages open\n\nSensor-versions: 14, 12\nSigned-off-by: a\n"
    assert [r["android"] for r in json.loads(matrix("all", said, table))] == list(VERSIONS)
    assert json.loads(matrix("", "A fix\n", table)) == []
    assert json.loads(matrix("", said, table)) == [{"android": "12", "api": "31"}, {"android": "14", "api": "34"}]
    assert json.loads(matrix("15", said, table)) == [{"android": "15", "api": "35"}]
    for asked, message in (("17", ""), ("13", ""), ("", said.replace("12", "12; x"))):
        try:
            matrix(asked, message, table)
        except ValueError:
            continue
        raise AssertionError(f"the matrix took {asked!r} {message!r}")


def self_test():
    matrix_test()
    t0 = 1_766_000_000_000
    with tempfile.TemporaryDirectory() as out:
        with open(os.path.join(out, "run.txt"), "w") as f:
            f.write("run r1\nkind emulator\nsdk 35\nuid_fixture 10100\nuid_second 10101\nuid_advanced 10050\n")

        def fx(t, text):
            return f"{t // 1000}.{t % 1000:03d}  100  101 I SensorFixture: fixture run=r1 {text}\n"

        log = [
            fx(t0, f"case=act-mic pkg={FIX} where=activity kind=mic source=MIC session=11 start={t0} started={t0 + 20} "
                   f"end={t0 + 4000} stopped={t0 + 4010} silenced={t0 + 120}:false bytes=1 nonzero=0 result=ok"),
            fx(t0, f"case=bg-mic pkg={FIX} where=background kind=mic source=MIC session=12 start={t0 + 10000} "
                   f"started={t0 + 10010} end={t0 + 14000} stopped={t0 + 14005} silenced={t0 + 10100}:true bytes=1 nonzero=0 result=ok"),
            fx(t0, f"case=bg-fgs-mic pkg={FIX} where=fgs-background kind=mic source=MIC session=-1 start=0 started=0 end=0 "
                   f"stopped=0 silenced=- bytes=0 nonzero=0 result=refused error=SecurityException:x"),
            fx(t0, f"case=comm-echo-off pkg={FIX} where=fgs-visible kind=mic source=VOICE_COMMUNICATION session=13 "
                   f"start={t0 + 20000} started={t0 + 20010} end={t0 + 32000} stopped={t0 + 32010} silenced={t0 + 20100}:false "
                   f"bytes=1 nonzero=0 result=ok"),
            fx(t0, f"case=comm-none-off pkg={FIX} where=fgs-visible kind=mic source=VOICE_COMMUNICATION session=14 "
                   f"start={t0 + 40000} started={t0 + 40010} end={t0 + 52000} stopped={t0 + 52010} silenced={t0 + 40100}:false "
                   f"bytes=1 nonzero=0 result=ok"),
            fx(t0, f"case=act-camera pkg={FIX} where=activity kind=camera camera=0 open={t0 + 60000} opened={t0 + 60300} "
                   f"streaming={t0 + 60500} first_frame={t0 + 60600} close={t0 + 64000} closed={t0 + 64100} frames=40 result=ok"),
            fx(t0, f"case=bg-camera pkg={FIX} where=background kind=camera camera=0 open={t0 + 80000} opened={t0 + 80030} "
                   f"streaming={t0 + 80040} first_frame={t0 + 80100} close={t0 + 84000} closed={t0 + 80310} frames=3 stream=ok "
                   f"cut=error-3 cut_at={t0 + 80300} result=ok"),
            fx(t0, f"case=gsm-call-voice pkg={FIX} where=fgs-visible kind=mic source=VOICE_COMMUNICATION session=15 "
                   f"start={t0 + 90000} started={t0 + 90010} end={t0 + 94000} stopped={t0 + 94010} silenced={t0 + 90100}:true "
                   f"bytes=1 nonzero=0 result=ok"),
            "1.000 1 1 I SensorFixture: fixture run=r0 case=act-mic pkg=x where=activity kind=mic session=99 result=ok\n",
        ]
        with open(os.path.join(out, "fixture.log"), "w") as f:
            f.writelines(log)
        good = f"{FIX}/fgs-typed/granted"
        obs = [
            f"sensor-session n=1 kind=mic key=11 source=MIC start={t0 + 30} end={t0 + 4020} silenced={t0 + 30}:false "
            f"screen_start=on lock_start=unlocked mode_start=NORMAL screen_end=on lock_end=unlocked mode_end=NORMAL "
            f"candidates={FIX}/in-use/granted;launcher/in-use/denied candidates_end={FIX}/in-use/granted",
            f"sensor-session n=2 kind=mic key=12 source=MIC start={t0 + 10020} end={t0 + 14010} silenced={t0 + 10020}:true "
            f"screen_start=on lock_start=unlocked mode_start=NORMAL screen_end=on lock_end=unlocked mode_end=NORMAL "
            f"candidates=launcher/in-use/granted;{FIX}/fgs/granted candidates_end=-",
            f"sensor-session n=3 kind=mic key=13 source=VOICE_COMMUNICATION start={t0 + 20020} end={t0 + 32020} "
            f"silenced={t0 + 20020}:false screen_start=off lock_start=locked mode_start=IN_COMMUNICATION screen_end=off "
            f"lock_end=locked mode_end=IN_COMMUNICATION candidates={good} candidates_end={good}",
            f"sensor-session n=4 kind=mic key=14 source=VOICE_COMMUNICATION start={t0 + 40020} end={t0 + 52020} "
            f"silenced={t0 + 40020}:false screen_start=off lock_start=locked mode_start=IN_COMMUNICATION screen_end=off "
            f"lock_end=locked mode_end=IN_COMMUNICATION candidates={good} candidates_end={good}",
            f"sensor-session n=5 kind=camera key=0 start={t0 + 60200} end={t0 + 64050} screen_start=on lock_start=unlocked "
            f"mode_start=NORMAL screen_end=on lock_end=unlocked mode_end=NORMAL candidates={FIX}/in-use/granted candidates_end=-",
            f"sensor-session n=6 kind=camera key=1 start={t0 + 70000} end={t0 + 71000} screen_start=on lock_start=unlocked "
            f"mode_start=NORMAL candidates=-",
            f"sensor-session n=8 kind=camera key=0 start={t0 + 80032} end={t0 + 80305} screen_start=on lock_start=unlocked "
            f"mode_start=NORMAL screen_end=on lock_end=unlocked mode_end=NORMAL candidates={FIX}/recently-used/granted candidates_end=-",
            f"sensor-mode at={t0 + 19000} mode=IN_COMMUNICATION by=listener",
            # The phone's own call (ADR 0060, amended 2026-12-21): IN_CALL for a moment, then IN_COMMUNICATION, as the
            # Galaxy A56 reported its carrier calls, to the next normal mode.
            f"sensor-session n=11 kind=mic key=15 source=VOICE_COMMUNICATION start={t0 + 90020} end={t0 + 94020} "
            f"silenced={t0 + 90020}:true screen_start=off lock_start=locked mode_start=IN_COMMUNICATION screen_end=off "
            f"lock_end=locked mode_end=IN_COMMUNICATION candidates={good} candidates_end={good}",
            f"sensor-mode at={t0 + 89000} mode=IN_CALL by=listener",
            f"sensor-mode at={t0 + 89900} mode=IN_COMMUNICATION by=listener",
            f"sensor-mode at={t0 + 95000} mode=NORMAL by=listener",
        ]
        with open(os.path.join(out, "observer.txt"), "w") as f:
            f.write("\n".join(obs) + "\n")
        # The trace: two-way traffic of the fixture over session 3, none over session 4.
        records = []
        for k in range(0, 12000, 20):
            records.append((20020 + k, 7, 10100, 160))
            records.append((20025 + k, 7, 10100, (1 << 31) | 160))
        body = b"".join(struct.pack("<IQII", ms, flow, uid, bits) for ms, flow, uid, bits in records)
        header = struct.pack("<4sHHQQII", b"DPLT", 1, 0, t0, 0, 0, len(records))
        with open(os.path.join(out, "trace.bin"), "wb") as f:
            f.write(header + body)
        code = check(out, quiet=True)
        summary = open(os.path.join(out, "summary.txt")).read()
        expect = [
            "PASS 1 every session logged: 7 of 7",
            "PASS 1 start and end within 1 s: 7 of 7",
            "PASS 2 silenced state right: 5 of 5",
            "PASS 3 the fixture among the candidates: 7 of 7",
            "FAIL 3 first where it was the only one: 5 of 6",
            "PASS 4 no call logged as screen off without a call: 1 of 1",
            "PASS 5 no session without a call logged as a call: 6 of 6",
            "PASS a use Android refused left no session: 1 of 1",
            "sessions the fixture did not make: 1",
        ]
        for e in expect:
            assert e in summary, f"self-test: '{e}' not in:\n{summary}"
        assert code == 3, code
        results = open(os.path.join(out, "results.tsv")).read()
        # The fixture's synthetic call is an app's communication mode: no call, whatever the traffic rule says of it.
        assert "comm-echo-off" in results and "\tcommunication\tno-call\tcall\tscreen-off-without-call\t" in results, results
        assert "gsm-call-voice" in results and "\tphone\tcall\tno-call\tcall\t" in results, results
        assert "comm-none-off" in results and "screen-off-without-call" in results, results
        rule = open(os.path.join(out, "rule.tsv")).read().splitlines()
        assert any("comm-echo-off\t3\t0\tfixture\t250\t250" in r for r in rule), rule[:3]
        assert "r0" not in results and "session=99" not in results
        # Mutations that must fail (the review's findings 3 and 6): a phone's call mode inside the no-call
        # communication session; a cut camera's end moved 4.85 s past its cut.
        obs_text = open(os.path.join(out, "observer.txt")).read()
        with open(os.path.join(out, "observer.txt"), "w") as f:
            f.write(obs_text + f"sensor-mode at={t0 + 41000} mode=IN_CALL by=listener\n"
                    f"sensor-mode at={t0 + 53000} mode=NORMAL by=listener\n")
        check(out, quiet=True)
        mutated = open(os.path.join(out, "summary.txt")).read()
        assert "FAIL 5 no session without a call logged as a call: 5 of 6" in mutated, mutated
        with open(os.path.join(out, "observer.txt"), "w") as f:
            f.write(obs_text.replace(f"start={t0 + 80032} end={t0 + 80305}", f"start={t0 + 80032} end={t0 + 85150}"))
        check(out, quiet=True)
        mutated = open(os.path.join(out, "summary.txt")).read()
        assert "FAIL 1 start and end within 1 s: 6 of 7" in mutated, mutated
        with open(os.path.join(out, "observer.txt"), "w") as f:
            f.write(obs_text)
        # The product's log (run.sh, product/), whose sessions say themselves whether a call was up: the same criteria, with
        # no timeline of the modes; one that says so wrongly fails, each way.
        product = [line + (" during_call=true" if "key=15 " in line else " during_call=false") for line in obs if line.startswith("sensor-session")]
        for wrong, right, expected in ((None, None, ("PASS 4 no call logged as screen off without a call: 1 of 1",
                                                     "PASS 5 no session without a call logged as a call: 6 of 6")),
                                       ("key=15 ", "during_call=false", ("FAIL 4 no call logged as screen off without a call: 0 of 1",)),
                                       ("key=14 ", "during_call=true", ("FAIL 5 no session without a call logged as a call: 5 of 6",))):
            told = [re.sub(r"during_call=\w+", right, line) if wrong and wrong in line else line for line in product]
            with open(os.path.join(out, "observer.txt"), "w") as f:
                f.write("\n".join(told + ["sensor-off from=1 until=2 microphone_ms=3"]) + "\n")
            check(out, quiet=True)
            mutated = open(os.path.join(out, "summary.txt")).read()
            for e in expected + ("PASS 1 every session logged: 7 of 7", "PASS 2 silenced state right: 5 of 5"):
                assert e in mutated, f"self-test: '{e}' not in the product's:\n{mutated}"
        # A recording the log lacks: whose it is to answer for, by the fixture's own reading, and a failure either way.
        fixture_text = open(os.path.join(out, "fixture.log")).read()
        lacking = "\n".join(line for line in obs_text.splitlines() if "key=14 " not in line) + "\n"
        for own, expected in ((None, "nowhere: 0; though Android listed it: 1 comm-none-off"),
                              ("-", "nowhere: 1 comm-none-off; though Android listed it: 0")):
            with open(os.path.join(out, "observer.txt"), "w") as f:
                f.write(lacking)
            with open(os.path.join(out, "fixture.log"), "w") as f:
                f.write(fixture_text if own is None else fixture_text.replace(f"silenced={t0 + 40100}:false", f"silenced={own}"))
            assert check(out, quiet=True) == 3
            mutated = open(os.path.join(out, "summary.txt")).read()
            assert expected in mutated and "FAIL 1 every session logged: 6 of 7" in mutated, mutated
        # The history against the product's sessions: right as it is, and each way it can be wrong.
        run_text_now = open(os.path.join(out, "run.txt")).read()
        fixture_text_now = open(os.path.join(out, "fixture.log")).read()
        def logged(n, key, start, end, in_call="NO", use=None, silenced="false", kind="mic", apps=good, by=("SENSOR", "SENSOR"), source="MIC"):
            return (f"sensor-session n={n} kind={kind} key={key} " + (f"source={source} silenced={start}:{silenced} " if kind == "mic" else "") +
                    f"start={start} end={end} screen_start=on lock_start=unlocked screen_end=off lock_end=locked during_call={'false' if in_call == 'NO' else 'true'} "
                    f"in_call={in_call} use={use or n} started_by={by[0]} ended_by={by[1]} candidates={apps}")

        def sealed(sensor, start, end, kind="mic", silence="NEVER", apps=good, **other):
            row = dict(day=(start + 3_600_000) // 86_400_000, started_by="SENSOR", screen_start="on", lock_start="unlocked", ended_by="SENSOR", screen_end="off",
                       lock_end="locked", **other)
            return f"sensor-row what=session kind={kind} sensor={sensor} start={start} end={end} silence={silence} candidates={apps} " + " ".join(
                f"{k}={v}" for k, v in row.items())

        call = (t0 + 700_000, t0 + 712_000)
        in_log = [logged(1, 11, t0, t0 + 4000), logged(2, 0, t0 + 10000, t0 + 14000, kind="camera"),
                  logged(3, 15, t0 + 100000, t0 + 104000, silenced="true"), logged(4, 16, t0 + 1_600_000, "open"),
                  # A recorder in pieces, two of them in the call, one split where it began.
                  logged(5, 21, t0 + 680_000, t0 + 690_000), logged(6, 22, t0 + 690_200, t0 + 702_000, by=("SENSOR", "CALL")),
                  logged(7, 22, t0 + 702_000, t0 + 705_000, "YES", use=6, silenced="true", by=("CALL", "SENSOR")),
                  logged(8, 23, t0 + 705_200, t0 + 712_000, "YES", silenced="true", by=("SENSOR", "CALL")),
                  logged(9, 23, t0 + 712_000, t0 + 718_000, use=8, by=("CALL", "SENSOR")), logged(10, 24, t0 + 718_200, t0 + 730_000),
                  # One that ends four seconds before the call, and one that begins five after it.
                  logged(11, 31, t0 + 650_000, t0 + 696_000, source="CAMCORDER"), logged(12, 32, t0 + 717_000, t0 + 760_000, source="CAMCORDER"),
                  # Another app's, seconds after the first; and one that starts as the two minutes end.
                  logged(13, 33, t0 + 6000, t0 + 9000, apps="x/fgs/granted"), logged(14, 34, t0 + 832_000, t0 + 850_000, source="CAMCORDER")]
        rows_right = [sealed("MIC", t0 + 3, t0 + 4001), sealed("0", t0 + 10000, t0 + 14000, "camera", "-"), sealed("MIC", t0 + 100000, t0 + 104000, silence="THROUGHOUT"),
                      sealed("MIC", t0 + 680_000, t0 + 730_000), sealed("MIC", t0 + 6000, t0 + 9000, apps="x/fgs/granted")]
        no_fault = "PASS 6 the history holds the uses no call touched, each once, and no other: "
        edge = rows_right[0].replace
        for what, rows_now, right in (
                ("as it is", rows_right, no_fault + "5 rows with times, 1 calls"),
                ("one at the two minutes' end may have its times or not", rows_right + [sealed("CAMCORDER", t0 + 832_000, t0 + 850_000)], no_fault + "6 rows"),
                ("a row lost", rows_right[1:], "problem 6 history: no row like mic MIC"),
                ("a camera's lost", rows_right[:1] + rows_right[2:], "problem 6 history: no row like camera 0"),
                ("the pieces' lost", rows_right[:3] + rows_right[4:], f"problem 6 history: no row like mic MIC {t0 + 680_000} to {t0 + 730_000}, in 4 pieces"),
                ("the pieces apart, with a gap where the call was", rows_right[:3] + [sealed("MIC", t0 + 680_000, t0 + 690_000)] + rows_right[4:],
                 "problem 6 history: the pieces of one recorder are apart in the history: mic MIC"),
                ("one that ends seconds before the call, with its times", rows_right + [sealed("CAMCORDER", t0 + 650_000, t0 + 696_000)],
                 "which a call touches, is in the history with its times"),
                ("one that begins seconds after it", rows_right + [sealed("CAMCORDER", t0 + 717_000, t0 + 760_000)], "which a call touches, is in the history with its times"),
                ("one that is no use's", rows_right + [sealed("MIC", t0 + 900_000, t0 + 910_000)], "problem 6 history: a row is no use's: mic MIC"),
                ("one twice", rows_right + rows_right[:1], "problem 6 history: a row is no use's: mic MIC"),
                ("a time 2 s off", [sealed("MIC", t0 + 2000, t0 + 4000)] + rows_right[1:], "problem 6 history: no row like mic MIC"),
                ("another silence", rows_right[:2] + [sealed("MIC", t0 + 100000, t0 + 104000)] + rows_right[3:], "its silence is NEVER, the log's THROUGHOUT"),
                ("the call's silence", rows_right[:3] + [sealed("MIC", t0 + 680_000, t0 + 730_000, silence="PARTLY")] + rows_right[4:], "its silence is PARTLY, the log's NEVER"),
                ("other apps", [sealed("MIC", t0, t0 + 4000, apps="x/fgs/granted")] + rows_right[1:], "its apps are x/fgs/granted"),
                ("another app first, of pieces", rows_right[:3] + [sealed("MIC", t0 + 680_000, t0 + 730_000, apps=f"x/fgs/granted;{good}")] + rows_right[4:], "its first app is ['x']"),
                ("another source", [sealed("CAMCORDER", t0, t0 + 4000)] + rows_right[1:], "problem 6 history: no row like mic MIC"),
                ("another start's reason", [edge("started_by=SENSOR", "started_by=LOG")] + rows_right[1:], "started_by is LOG, the log's SENSOR"),
                ("another screen at its end", [edge("screen_end=off", "screen_end=on")] + rows_right[1:], "screen_end is on, the log's off"),
                ("another lock at its start", [edge("lock_start=unlocked", "lock_start=locked")] + rows_right[1:], "lock_start is locked, the log's unlocked"),
                ("another day", [re.sub(r"day=\d+", "day=1", rows_right[0])] + rows_right[1:], "problem 6 history: a row lies outside its day: 1,"),
                ("a day's record", rows_right + [f"sensor-row what=day day={t0 // 86_400_000} recordings=1"], "problem 6 history: a day's record (day, day"),
                ("a use without times by itself", rows_right + [f"sensor-row what=touched day={t0 // 86_400_000 - 1} kind=mic"], "problem 6 history: a day's record (touched, day"),
                ("it did not open", None, "problem 6 history: the history did not open")):
            for name, text in (("run.txt", run_text_now + f"phone-call gsm-pieces {call[0]} {call[0] + 2000} {call[1]}\nphone-call net-missed {t0 - 3000} 0 {t0 + 1000}\n"), ("observer.txt", "\n".join(in_log) + "\n"),
                               ("history.txt", "\n".join(["sensor-history locked"] if rows_now is None else
                                                         [f"sensor-history open today={t0 // 86_400_000} offset_ms=3600000"] + rows_now) + "\n")):
                with open(os.path.join(out, name), "w") as f:
                    f.write(text)
            check(out, quiet=True)
            mutated = open(os.path.join(out, "summary.txt")).read()
            assert right in mutated and ("FAIL 6" in mutated) == (no_fault not in right), f"{what}:\n{mutated}"
        os.remove(os.path.join(out, "history.txt"))
        # By who made them, as the fixture says, over run 51299149039's own shapes: gaps of 9.05 and 8.8 s; two apps at once, then one
        # of them again 9.8 s later, which the log cannot tell from the other's.
        two = f"{FIX}/fgs-typed/granted;{FIX2}/fgs-typed/granted"
        back = f"{FIX2}/fgs-typed/granted;{FIX}/in-use/granted"

        def of(lines):
            with open(os.path.join(out, "observer.txt"), "w") as f:
                f.write("\n".join(lines) + "\n")
            return read_observer(os.path.join(out, "observer.txt"))[0]

        def judged(lines, rows_now, made, calls=()):
            return history_faults(of(lines), [fields(x) for x in rows_now], list(calls), t0 // 86_400_000, 3_600_000, made)
        three = [logged(1, 11, t0, t0 + 4000), logged(2, 12, t0 + 13_050, t0 + 17_000), logged(3, 13, t0 + 25_800, t0 + 29_800)]
        one = {n: (FIX, "x") for n in "123"}
        assert judged(three, [sealed("MIC", t0, t0 + 29_800)], one) == []
        assert judged(three, [sealed("MIC", t0, t0 + 4000), sealed("MIC", t0 + 13_050, t0 + 29_800)], one) == []
        assert "apart" in judged(three, [sealed("MIC", t0, t0 + 17_000), sealed("MIC", t0 + 25_800, t0 + 29_800)], one)[0]
        assert "apart" in judged(three, [sealed("MIC", t0, t0 + 17_000)], one)[0]
        assert "no row like" in judged(three, [sealed("MIC", t0 + 13_050, t0 + 29_800)], one)[0]
        far = [logged(1, 11, t0, t0 + 4000), logged(2, 12, t0 + 15_100, t0 + 19_000)]
        assert "a row is no use's" in judged(far, [sealed("MIC", t0, t0 + 19_000)], one)[0]
        both = [logged(1, 11, t0, t0 + 6000, apps=back), logged(2, 12, t0 + 80, t0 + 6100, apps=two), logged(3, 13, t0 + 15_850, t0 + 21_800, apps=back)]
        whose = {"1": (FIX, "x"), "2": (FIX2, "x"), "3": (FIX2, "y")}
        for joined, alone in ((sealed("MIC", t0, t0 + 21_800, apps=back), sealed("MIC", t0 + 80, t0 + 6100, apps=two)),
                              (sealed("MIC", t0 + 80, t0 + 21_800, apps=two), sealed("MIC", t0, t0 + 6000, apps=back))):
            assert judged(both, [joined, alone], whose) == [], judged(both, [joined, alone], whose)
        lost = judged(both, [sealed("MIC", t0, t0 + 21_800, apps=f"{FIX2}/fgs-typed/granted"), sealed("MIC", t0 + 80, t0 + 6100, apps=two)], whose)
        assert len(lost) == 1 and f"{FIX}, which made a piece of it, is not among its apps" in lost[0], lost
        # Two apps' at once, seconds apart, and one app's whose apps are ranked otherwise: the first may be apart, the second not.
        near = [logged(1, 11, t0, t0 + 6000, apps=two), logged(2, 12, t0 + 8000, t0 + 9000, apps=back)]
        rows_now = [sealed("MIC", t0, t0 + 6000, apps=two), sealed("MIC", t0 + 8000, t0 + 9000, apps=back)]
        assert judged(near, rows_now, {"1": (FIX, "x"), "2": (FIX2, "x")}) == []
        assert "apart" in judged(near, rows_now, {"1": (FIX, "x"), "2": (FIX, "x")})[0]
        # Where the fixture does not say who, the first of the apps does.
        assert judged([near[0], logged(2, 12, t0 + 8000, t0 + 9000, apps="x/fgs/granted")], [rows_now[0], sealed("MIC", t0 + 8000, t0 + 9000, apps="x/fgs/granted")], {}) == []
        assert "apart" in judged([near[0], logged(2, 12, t0 + 8000, t0 + 9000, apps=two)], [rows_now[0], sealed("MIC", t0 + 8000, t0 + 9000, apps=two)], {})[0]
        # Two of the same moments, whichever row comes first.
        twins = [logged(1, 11, t0, t0 + 6000, apps=two), logged(2, 12, t0, t0 + 6000, apps=back)]
        for turned in (1, -1):
            assert judged(twins, [sealed("MIC", t0, t0 + 6000, apps=apps) for apps in (two, back)[::turned]], {}) == []
        # A use that another call may touch through one that may go on from it is not missed; without the call it is.
        assert judged(far[:1] + [logged(2, 12, t0 + 14_500, t0 + 60_000)], [], one, [(t0 + 58_000, t0 + 70_000)]) == []
        assert len(judged(far[:1] + [logged(2, 12, t0 + 14_500, t0 + 60_000)], [], one)) == 2
        after = [logged(1, 11, t0 - 15_000, t0 + 150_000), logged(2, 12, t0 + 160_500, t0 + 170_000)]
        assert judged(after, [], one, [(t0 - 20_000, t0 - 10_000)]) == []
        assert len(judged(after[1:], [], one, [(t0 - 20_000, t0 - 10_000)])) == 1
        # Silence: Android 10's shape (run 51315879941), a recording silenced a second after its start and to its end, across a call twenty
        # seconds on: its own silence is told, though it held in the call too. What the call alone silenced is not, however the row says
        # it; and where the run's times do not say on which side of the ten seconds a silence lay, either will do.
        def silent(*told, start=t0, end=t0 + 60_000):
            line = logged(1, 11, start, end)
            return [re.sub(r"silenced=\S+", "silenced=" + "|".join(f"{start + at}:{state}" for at, state in told), line)]
        own_call = [(t0 + 18_000, t0 + 31_000)]
        for told, calls_now, words in (
                (((0, "false"), (1_200, "true")), own_call, {"PARTLY"}),
                (((0, "true"),), own_call, {"THROUGHOUT"}),
                (((0, "false"), (20_000, "true"), (32_000, "false")), own_call, {"NEVER"}),
                (((0, "false"), (12_000, "true"), (37_000, "false")), own_call, {"NEVER"}),
                (((0, "false"), (9_000, "true"), (32_000, "false")), own_call, {"NEVER", "PARTLY"}),
                (((0, "false"), (4_000, "true"), (32_000, "false")), own_call, {"PARTLY"}),
                (((0, "false"), (20_000, "true"), (40_000, "false")), own_call, {"NEVER", "PARTLY"}),
                (((0, "false"), (20_000, "true"), (45_000, "false")), own_call, {"PARTLY"}),
                (((0, "false"), (20_000, "true"), (32_000, "false")), [], {"PARTLY"}),
                (((0, "true"), (0, "false")), [], {"NEVER", "PARTLY"})):
            for word in ("NEVER", "THROUGHOUT", "PARTLY"):
                got = judged(silent(*told), [sealed("MIC", t0, t0 + 60_000, silence=word)], {}, calls_now)
                assert (got == []) == (word in words), (told, word, got)
                assert word in words or f"its silence is {word}, the log's {' or '.join(sorted(words))}" in got[0], got
        # A recorder's pieces, in run 51315879941's own shape on Android 11: one row to the last piece's end, and the fault it had.
        starts = [0, 5047, 10095, 15139, 20259, 25293, 30348, 36093, 41317, 46361, 52082, 57138]
        ends = [5040, 10087, 15130, 20251, 25285, 30341, 36044, 41309, 46354, 52076, 57118, 62817]
        eleven = [logged(i + 1, 100 + i, t0 + a, t0 + b) for i, (a, b) in enumerate(zip(starts, ends))]
        by_one = {str(i): (FIX, "gsm-pieces") for i in range(1, 13)}
        ring = [(t0 + 18_600, t0 + 32_600)]
        assert judged(eleven, [sealed("MIC", t0, t0 + 62_817)], by_one, ring) == []
        cut = judged(eleven, [sealed("MIC", t0, t0 + 57_118)], by_one, ring)
        assert len(cut) == 1 and f"apart in the history: mic MIC {t0 + 52_082} to {t0 + 57_118}, and mic MIC {t0 + 57_138} to {t0 + 62_817}" in cut[0], cut
        # The cases made for the history must show something: their own call where it is to be, and no other near.
        pieces = [logged(i, 100 + i, t0 + 5200 * i, t0 + 5200 * i + 5000) for i in range(1, 13)]
        mine = {str(i): (FIX, "gsm-pieces") for i in range(1, 13)}
        call_in = ("gsm-pieces", t0 + 20_000, t0 + 33_000)
        assert cases_that_show(of(pieces), [call_in], mine) == ([], ["gsm-pieces across its call"])
        assert "less than two minutes before" in cases_that_show(of(pieces), [("gsm-span", t0 - 60_000, t0 - 40_000), call_in], mine)[0][0]
        assert "its call is not in the run" in cases_that_show(of(pieces), [], mine)[0][0]
        assert "not within it" in cases_that_show(of(pieces), [("gsm-pieces", t0 + 90_000, t0 + 100_000)], mine)[0][0]
        assert cases_that_show(of(pieces[:3]), [call_in], mine)[1] == ["gsm-pieces not judged as a whole, 3 of its 12 recordings being logged"]
        assert cases_that_show(of(pieces[:3]), [call_in], mine, {"gsm-pieces": {"refused by Android": 2, "listed nowhere by Android": 7}})[1] == [
            "gsm-pieces not judged as a whole, 3 of its 12 recordings being logged (2 refused by Android, 7 listed nowhere by Android)"]
        beside = [logged(1, 11, t0, t0 + 12_000), logged(2, 12, t0 + 30_000, t0 + 42_000)]
        of_near = {n: (FIX, "gsm-near") for n in "12"}
        assert cases_that_show(of(beside), [("gsm-near", t0 + 16_000, t0 + 26_000)], of_near) == ([], ["gsm-near, 2 beside its call"])
        assert len(cases_that_show(of(beside), [("gsm-pieces", t0 - 60_000, t0 - 30_000), ("gsm-near", t0 + 16_000, t0 + 26_000)], of_near)[0]) == 2
        assert len(cases_that_show(of(beside), [("gsm-near", t0 + 40_000, t0 + 50_000)], of_near)[0]) == 1
        # The next case's call, seven seconds after the second recording's end (run 51315879941), is named; sixteen after it is none of it.
        for after, expected in ((7_200, [f"gsm-near shows nothing of the recording at {t0 + 30_000}: its own call alone is to touch it, and another does or may: "
                                         "gsm-call-voice's, rung +7200 ms from its end"]), (16_000, [])):
            assert cases_that_show(of(beside), [("gsm-near", t0 + 16_000, t0 + 26_000), ("gsm-call-voice", t0 + 42_000 + after, t0 + 70_000)], of_near)[0] == expected
        # And the whole of the check says so, by the fixture's own case.
        with open(os.path.join(out, "fixture.log"), "w") as f:
            f.write(fixture_text_now + fx(t0, f"case=gsm-span pkg={FIX} where=fgs-visible kind=mic source=MIC session=90 start={t0 + 200_000} started={t0 + 200_010} "
                                          f"end={t0 + 260_000} stopped={t0 + 260_010} silenced={t0 + 200_100}:false bytes=1 nonzero=1 result=ok"))
        for before, right in (("", no_fault + "1 rows with times, 1 calls of the phone's; gsm-span across its call"),
                              (f"phone-call gsm-near {t0 + 150_000} {t0 + 151_000} {t0 + 160_000}\n",
                               "0 rows with times, 2 calls of the phone's; at fault: gsm-span shows nothing: a call lies at its edge")):
            for name, text in (("run.txt", run_text_now + before + f"phone-call gsm-span {t0 + 215_000} {t0 + 217_000} {t0 + 230_000}\n"),
                               ("observer.txt", logged(1, 90, t0 + 200_005, t0 + 260_005) + "\n"),
                               ("history.txt", f"sensor-history open today={t0 // 86_400_000} offset_ms=3600000\n" +
                                ("" if before else sealed("MIC", t0 + 200_005, t0 + 260_005) + "\n"))):
                with open(os.path.join(out, name), "w") as f:
                    f.write(text)
            check(out, quiet=True)
            mutated = open(os.path.join(out, "summary.txt")).read()
            assert right in mutated, mutated
        os.remove(os.path.join(out, "history.txt"))
        with open(os.path.join(out, "fixture.log"), "w") as f:
            f.write(fixture_text_now)
        # What the phone's own apps connected to around the calls: the app, when and how many, and no address in any file.
        with open(os.path.join(out, "run.txt"), "w") as f:
            f.write(run_text_now + f"stretch net-quiet {t0} {t0 + 80000}\nstretch net-taken {t0 + 100000} {t0 + 180000}\n"
                    f"phone-call net-taken {t0 + 100_200} {t0 + 105_000} {t0 + 119_000}\n"
                    "phone-app com.example.dialer 10077\nphone-app com.google.android.gms 10066\nphone-app com.google.android.gsf 10066\n")

        def record(protocol, uid, flow, at, name="secret.example"):
            return f"log-record {protocol} {uid} 203.0.113.9:443 up=1 down=2 ended wire=3/4 {name} flow={flow} state=in-use at={at}-{at + 500}"
        call_network(out, "\n".join([
            record("tcp", 10066, 1, t0 + 1000), record("udp", 10077, 2, t0 + 101_200), record("udp", 10077, 2, t0 + 130_000), record("tcp", 10066, 3, t0 + 103_000),
            record("tcp", 10099, 4, t0 + 104_000), record("tcp", 10066, 5, t0 + 99_000), record("tcp", 10066, 5, t0 + 105_000), "log-record lookups 10077 3 wire=1/2 state=in-use"]))
        kept = open(os.path.join(out, "call-network.tsv")).read()
        assert "net-quiet\t80\tcom.google.android.gms+com.google.android.gsf\t1\t1.0\n" in kept, kept
        assert "net-taken\t80\tcom.example.dialer\t1\t1.2\n" in kept and "net-taken\t80\tcom.google.android.gms+com.google.android.gsf\t1\t3.0\n" in kept, kept
        assert "ring:net-taken\t10\tcom.example.dialer\t1\t1.0\n" in kept and "ring:net-taken\t10\tcom.google.android.gms+com.google.android.gsf\t1\t2.8\n" in kept, kept
        assert "whole-log\t103\tcom.google.android.gms+com.google.android.gsf\t3\t-\n" in kept, kept
        assert "net-taken\t80\t1 others\t1\t-\n" in kept and "203.0" not in kept and "secret" not in kept, kept
        check(out, quiet=True)
        summary = open(os.path.join(out, "summary.txt")).read()
        assert "network net-taken (80 s, reported and not judged): com.example.dialer opened 1 connections, at 1.2 s" in summary, summary
        os.remove(os.path.join(out, "call-network.tsv"))
        with open(os.path.join(out, "run.txt"), "w") as f:
            f.write(run_text_now)
        # Android 10's own list: a recording it held nowhere, and one it held late, are named and not judged where the run
        # shows them to be Android's; each part of what shows it, broken, makes the first a failure again.
        run_text = open(os.path.join(out, "run.txt")).read()
        ten = run_text.replace("sdk 35", "sdk 29") + "hotword-off Package_x_new_state:_disabled-user\n"
        control = fx(t0, f"case=nohw-act-voice pkg={FIX} where=activity kind=mic source=MIC session=30 start={t0 + 200000} "
                         f"started={t0 + 200010} end={t0 + 204000} stopped={t0 + 204010} silenced={t0 + 200110}:false bytes=1 nonzero=1 result=ok")
        listed = f"sensor-session n=30 kind=mic key=30 source=MIC start={t0 + 200010} end={t0 + 204000} silenced={t0 + 200010}:false candidates={good}\n"
        nowhere = fixture_text.replace(f"silenced={t0 + 40100}:false", "silenced=-") + control
        apart = "Android 10's own list, not judged: held nowhere 1 comm-none-off; held late 0"
        for what, run_now, fixture_now, observer_now, excused in (
                ("Android's own", ten, nowhere, lacking + listed, True),
                ("another version", ten.replace("sdk 29", "sdk 30"), nowhere, lacking + listed, False),
                ("the control not run", ten, nowhere.replace(control, ""), lacking + listed, False),
                ("the Google app not disabled", run_text.replace("sdk 35", "sdk 29"), nowhere, lacking + listed, False),
                ("the control not logged", ten, nowhere, lacking, False),
                ("the control listed nowhere", ten, nowhere.replace(f"silenced={t0 + 200110}:false", "silenced=-"), lacking, False),
                ("the control listed late", ten, nowhere.replace(f"silenced={t0 + 200110}", f"silenced={t0 + 202000}"), lacking + listed, False),
                ("the fixture found it listed", ten, fixture_text + control, lacking + listed, False),
                ("nothing was recorded", ten, re.sub(r"(case=comm-none-off .*)bytes=1", r"\1bytes=0", nowhere), lacking + listed, False)):
            for name, text in (("run.txt", run_now), ("fixture.log", fixture_now), ("observer.txt", observer_now)):
                with open(os.path.join(out, name), "w") as f:
                    f.write(text)
            check(out, quiet=True)
            mutated = open(os.path.join(out, "summary.txt")).read()
            assert (apart in mutated) == excused and ("problem 1 logged: comm-none-off" in mutated) != excused, f"{what}:\n{mutated}"
            assert ("PASS 1 every session logged: 7 of 7" in mutated) == excused, f"{what}:\n{mutated}"
        # Held late, by 3 s: the start is measured from when Android listed it, for a log that is within 1 s of that alone.
        held_late = fixture_text.replace(f"silenced={t0 + 40100}:false", f"silenced={t0 + 43000}:false") + control
        for start, sdk, right in ((43020, "29", True), (44100, "29", False), (40020, "29", False), (43020, "30", False)):
            for name, text in (("run.txt", ten.replace("sdk 29", f"sdk {sdk}")), ("fixture.log", held_late),
                               ("observer.txt", obs_text.replace(f"start={t0 + 40020} ", f"start={t0 + start} ") + listed)):
                with open(os.path.join(out, name), "w") as f:
                    f.write(text)
            check(out, quiet=True)
            mutated = open(os.path.join(out, "summary.txt")).read()
            assert ("problem 1 times: comm-none-off" in mutated) != right, f"held late, logged at {start}, sdk {sdk}:\n{mutated}"
            assert ("held late 1 comm-none-off:3000ms" in mutated) == (sdk == "29"), mutated
        with open(os.path.join(out, "run.txt"), "w") as f:
            f.write(run_text)
        with open(os.path.join(out, "fixture.log"), "w") as f:
            f.write(fixture_text)
        with open(os.path.join(out, "observer.txt"), "w") as f:
            f.write(obs_text)
        # The equal tier: an app just left and an accessibility service, either first.
        equal = parse_candidates("aa.reader/accessibility/granted/4;zz.left/recently-used/granted/4;launcher/in-use/denied/2")
        assert first_of(equal, "zz.left") and first_of(equal, "aa.reader") and not first_of(equal, "launcher")
        ranked = parse_candidates("aa.svc/fgs/granted/3;zz.left/recently-used/granted/4")
        assert first_of(ranked, "aa.svc") and not first_of(ranked, "zz.left")
        old_dump = parse_candidates("x/assistant/granted;y/recently-used/granted")
        assert old_dump[0][3] == 5 and old_dump[1][3] == 4
        # The rule: a call's steady two-way traffic holds it, as proposed and as set; one burst each window holds the
        # proposed rule only.
        steady = [(t0 + k, 5, 10100, 160) for k in range(0, 5000, 20)] + \
            [(t0 + k + 3, 5, 10100, (1 << 31) | 160) for k in range(0, 5000, 20)]
        burst = [(t0 + 100 + 5 * k, 6, 10100, 160) for k in range(30)] + \
            [(t0 + 102 + 5 * k, 6, 10100, (1 << 31) | 160) for k in range(30)]
        def ev(records):
            return [(t, uid, bool(bits & (1 << 31)), bits & ((1 << 30) - 1)) for t, _f, uid, bits in records]
        assert windows(ev(steady), t0, t0 + 5000, set())[0][2] and windows(ev(steady), t0, t0 + 5000, set(), RULE_PROPOSED)[0][2]
        assert not windows(ev(burst), t0, t0 + 5000, set())[0][2] and windows(ev(burst), t0, t0 + 5000, set(), RULE_PROPOSED)[0][2]
        assert windows(ev(burst), t0, t0 + 5000, set())[0][1][10100][4] == 1
        # Silence: a state the log held 132 ms before the fixture's first read (A40, two-mic-off) is one it could not
        # see; a state the fixture read that the log never held, or a long one it never read, is a fault.
        assert silence_matches([(4773, True)], [(4591, False), (4723, True)])
        assert silence_matches([(3755, True), (6851, False)], [(3670, True), (6776, False)])
        assert not silence_matches([(4773, True)], [(4591, False)])
        assert not silence_matches([(4773, True)], [(4000, False), (4723, True)])
        assert not silence_matches([(1000, False)], [(1000, False), (3000, True)])
        # Android 11 held the first read back for 5.7 s of a call's silence (run 51299149039): borne out by samples without sound alone.
        late = ([(5698, False)], [(2, True), (5601, False)])
        assert silence_matches(*late, sound=False) and not silence_matches(*late, sound=True) and not silence_matches(*late)
        assert not silence_matches([(5698, False)], [(2, False), (4000, True), (6900, False)], sound=False)
        assert not silence_matches([(5698, True)], [(2, False), (5601, True)], sound=False), "a sound that the samples do not have"
        assert not silence_matches([(1000, False)], [(900, False), (3000, True), (6000, False)], sound=False), "a silence while the fixture read"
        # Run 51827754786, Android 11: the first read held back by 1.1 s of a call's silence, the samples of that time never given.
        held = ([(16974, False)], [(15778, True), (16897, False)])
        assert held_back({"started": "15778", "end": "20875", "bytes": "128000"}) == 1097
        assert held_back({"started": "15778", "end": "20875", "bytes": "0"}) == 0 and held_back({"started": "10", "end": "5010", "bytes": "160000"}) == 0
        assert silence_matches(*held, sound=True, held=1097) and not silence_matches(*held, sound=True, held=8)
        assert not silence_matches([(16974, False)], [(14000, True), (16897, False)], sound=True, held=1097), "longer than what was held back"
        assert not silence_matches([(16974, True)], [(15778, False), (15900, True), (16897, False)], sound=True, held=1097)
        # Run 51849411391, Android 12: the first read held back as the call began, and with it the moment before the silence.
        begins = ([(38765, True)], [(37273, False), (38654, False), (38654, True)])
        assert held_back({"started": "37272", "end": "42348", "bytes": "118400"}) == 1376
        assert silence_matches(*begins, sound=False, held=1376) and not silence_matches(*begins, sound=False, held=8)
        assert not silence_matches([(38765, True)], [(37273, False)], sound=False, held=1376), "a silence the log never had"
        # Android 12, the same run: the fixture never found its recording in Android's list; its samples had sound.
        assert silence_matches([], [(9247, False)], sound=True) and not silence_matches([], [(9247, True)], sound=True)
        assert not silence_matches([], [(9247, False)], sound=False) and not silence_matches([], [], sound=True)
        # Android 10, the same run: a recording that ran and was cut is none that was refused.
        cut = {"kind": "mic", "started": "853", "bytes": "32160", "result": "refused", "error": "read--3"}
        assert cut_short(cut) and not cut_short({**cut, "bytes": "0"}) and not cut_short({**cut, "error": "SecurityException:x"})
        assert not cut_short({**cut, "started": "0"}) and not cut_short({**cut, "kind": "camera"})
        # A manual call's session: the screen off, MODE_IN_COMMUNICATION, another app's two-way traffic in its windows.
        with open(os.path.join(out, "run.txt"), "a") as f:
            f.write(f"mark manual-call {t0 + 100000} {t0 + 112000}\n")
        with open(os.path.join(out, "observer.txt"), "a") as f:
            f.write(f"sensor-session n=7 kind=mic key=20 source=VOICE_COMMUNICATION start={t0 + 100500} end={t0 + 111000} "
                    f"silenced={t0 + 100500}:false screen_start=off lock_start=locked mode_start=IN_COMMUNICATION screen_end=off "
                    f"lock_end=locked mode_end=IN_COMMUNICATION candidates=other/fgs-typed/granted\n")
        extra = []
        for k in range(0, 10500, 20):
            extra.append((100500 + k, 9, 10555, 120))
            extra.append((100505 + k, 9, 10555, (1 << 31) | 120))
        with open(os.path.join(out, "trace.bin"), "wb") as f:
            f.write(struct.pack("<4sHHQQII", b"DPLT", 1, 0, t0, 0, 0, len(records) + len(extra)) + body +
                    b"".join(struct.pack("<IQII", *r) for r in extra))
        check(out, quiet=True)
        summary = open(os.path.join(out, "summary.txt")).read()
        # A manual call through an app (no phone call mode in its window): no call, the rule reported beside it.
        assert "PASS 4 no call logged as screen off without a call: 1 of 1" in summary, summary
        assert "PASS 5 no session without a call logged as a call: 7 of 7" in summary, summary
        assert "manual manual-call n=7 " in summary and "verdict=no-call windows_held=2/2 rule_verdict=call" in summary, summary
        assert "logged_as=screen-off-without-call" in summary, summary
        assert "sessions the fixture did not make: 1" in summary, summary
        # The phone's filter keeps the fixture's sessions and drops a session far from any use.
        with open(os.path.join(out, "run.txt"), "a") as f:
            f.write(f"mark manual-face {t0 + 90000} {t0 + 91000}\n")
            f.write(f"mark piece-1 {t0 + 300000} {t0 + 306000}\nmark piece-2 {t0 + 306060} {t0 + 312000}\n")
        raw = "\n".join(obs + [f"sensor-session n=9 kind=camera key=1 start={t0 + 500000} end={t0 + 501000} candidates=other/fgs/-",
                               f"sensor-session n=10 kind=camera key=1 start={t0 + 90500} end={t0 + 90800} candidates=-",
                               f"sensor-torch at={t0 + 900000} camera=0 state=on",
                               f"sensor-use n=21 kind=camera sensor=1 start={t0 + 500000} end={t0 + 501000} candidates=other/fgs/-",
                               f"sensor-use n=12 kind=camera sensor=1 start={t0 + 90500} end=- running=true candidates=-",
                               f"sensor-use n=13 kind=camera sensor=1 start={t0 + 90500} end={t0 + 700000} candidates=other/fgs/-",
                               f"sensor-use n=14 kind=camera sensor=1 start=- end={t0 + 90500} candidates=other/fgs/-",
                               # One use of the two pieces; and one that goes on after them.
                               f"sensor-use n=15 kind=mic sensor=MIC start={t0 + 300000} end={t0 + 312010} pieces=2 candidates=-",
                               f"sensor-use n=16 kind=mic sensor=MIC start={t0 + 300000} end={t0 + 315000} candidates=other/fgs/-",
                               "sensor-beside kind=mic candidates=other/fgs/-", "sensor-now taken=1 since=1 held_ms=1"])
        phone_filter(out, raw)
        kept = open(os.path.join(out, "observer.txt")).read()
        assert "n=9 " not in kept and "n=10 " in kept and "n=1 " in kept and "sensor-torch" not in kept, kept
        assert "n=12 " in kept and "n=15 " in kept and not any(f"n={n} " in kept for n in (21, 13, 14, 16)) and "sensor-beside" not in kept and "sensor-now " in kept, kept
        assert "sensor-filtered dropped=8" in kept, kept
        # The phone's trace keeps the fixture's events and, within the manual case's marks, another app's, renamed.
        other = [(91000 - 0, 8, 10999, 160), (95000, 8, 10999, 160)]
        raw = struct.pack("<4sHHQQII", b"DPLT", 1, 0, t0, 0, 0, len(records) + len(other)) + body + \
            b"".join(struct.pack("<IQII", *r) for r in other)
        os.remove(os.path.join(out, "trace.bin"))
        phone_trace(out, raw)
        kept = read_trace(os.path.join(out, "trace.bin"))
        assert len(kept) == len(records) + 1 and kept[-1][1] == 1_000_000 and kept[0][1] == 10100, kept[-1]
        # A second drain (the A56's, after each call) is added, its other apps from its own base; a named call app keeps
        # its UID, and the rule's table names it.
        with open(os.path.join(out, "run.txt"), "a") as f:
            f.write("uid_named com.example.calls 10555\n")
        second = [(90200, 8, 10555, 160), (90300, 8, 10998, 160), (200000, 8, 10998, 160)]
        phone_trace(out, struct.pack("<4sHHQQII", b"DPLT", 1, 0, t0, 0, 0, len(second)) + b"".join(struct.pack("<IQII", *r) for r in second),
                    base=1_001_000)
        kept = read_trace(os.path.join(out, "trace.bin"))
        assert len(kept) == len(records) + 3 and [k[1] for k in kept[-2:]] == [10555, 1_001_000], kept[-2:]
        assert app_of(10555, {FIX: 10100, FIX2: 10101}, named_uids(out)) == "com.example.calls"
        assert app_of(1_001_000, {}, {}) == "other-1001000" and app_of(10998, {}, {}) == "other"
    # A phone's call (run.sh --calls): a session that outlasts its window is judged within it only, the app that met
    # the rule is named, and a carrier call's IN_CALL second before its IN_COMMUNICATION makes a phone-call episode.
    with tempfile.TemporaryDirectory() as out:
        t0 = 1_800_000_000_000
        with open(os.path.join(out, "run.txt"), "w") as f:
            f.write(f"run r2\nkind phone-calls\nsdk 37\nuid_advanced 10050\nuid_named com.example.calls 10555\n"
                    f"mark call-x {t0} {t0 + 10000}\nmark call-y {t0 + 100000} {t0 + 120000}\n")
        with open(os.path.join(out, "observer.txt"), "w") as f:
            f.write(f"sensor-session n=1 kind=mic key=5 source=VOICE_COMMUNICATION start={t0 + 1000} end={t0 + 60000} "
                    f"screen_start=on mode_start=IN_COMMUNICATION screen_end=on mode_end=IN_COMMUNICATION "
                    f"candidates=com.example.calls/fgs-typed+in-use/granted/1\n"
                    f"sensor-mode at={t0 - 5000} mode=NORMAL by=listener\nsensor-mode at={t0 + 500} mode=IN_CALL by=listener\n"
                    f"sensor-mode at={t0 + 900} mode=IN_COMMUNICATION by=listener\n"
                    f"sensor-mode at={t0 + 61000} mode=NORMAL by=listener\n"
                    # A messenger's call: the app's own communication mode and its two-way traffic, no phone call.
                    f"sensor-session n=2 kind=mic key=6 source=VOICE_COMMUNICATION start={t0 + 101000} end={t0 + 110000} "
                    f"screen_start=on mode_start=IN_COMMUNICATION screen_end=on mode_end=IN_COMMUNICATION "
                    f"candidates=com.example.calls/fgs-typed+in-use/granted/1\n"
                    f"sensor-mode at={t0 + 100500} mode=IN_COMMUNICATION by=listener\n"
                    f"sensor-mode at={t0 + 111000} mode=NORMAL by=listener\n")
        ev = [(1000 + k, 9, 10555, 120) for k in range(0, 9000, 20)] + [(1005 + k, 9, 10555, (1 << 31) | 120) for k in range(0, 9000, 20)]
        ev += [(101000 + k, 10, 10555, 120) for k in range(0, 9000, 20)] + [(101005 + k, 10, 10555, (1 << 31) | 120) for k in range(0, 9000, 20)]
        with open(os.path.join(out, "trace.bin"), "wb") as f:
            f.write(struct.pack("<4sHHQQII", b"DPLT", 1, 0, t0, 0, 0, len(ev)) + b"".join(struct.pack("<IQII", *r) for r in ev))
        check(out, quiet=True)
        summary = open(os.path.join(out, "summary.txt")).read()
        assert "verdict=call windows_held=1/1 rule_verdict=call untraced_s=50 held_by=com.example.calls" in summary, summary
        assert "PASS 4 no call logged as screen off without a call: 1 of 1" in summary, summary
        assert "phone_mode=yes recording_first=com.example.calls camera_first=-" in summary, summary
        assert "bytes_sweep=256:1/1,512:1/1,768:1/1,1024:1/1,1536:1/1 own_app_held=1/1" in summary, summary
        assert "PASS 5 no session without a call logged as a call: 1 of 1" in summary, summary
        assert "manual call-y n=2 " in summary and "verdict=no-call windows_held=1/1 rule_verdict=call" in summary, summary
        assert "mark call-y " in summary and "phone_mode=no recording_first=com.example.calls" in summary, summary
    assert cases_for("emulator")[0] == "act-mic" and "gsm-call-voice" in cases_for("emulator")
    assert "gsm-call-voice" not in cases_for("phone") and "watch-torch" in cases_for("phone-fixture-only")
    assert "manual-call" not in cases_for("phone")
    assert cases_for("phone-calls")[0] == "call-wa-voice" and cases_for("phone-calls")[-1] == "call-carrier"
    # Only the carrier's call is a call (ADR 0060, amended 2026-12-21); a messenger's is an app's communication mode.
    assert len(cases_for("phone-calls")) == 9 and [c for c in cases_for("phone-calls") if CASE[c][2]] == ["call-carrier"]
    print("== lab/sensor-log/check.py's self-test passed")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("out", nargs="?")
    parser.add_argument("--cases", choices=["emulator", "phone", "phone-fixture-only", "phone-calls"])
    parser.add_argument("--phone-filter", action="store_true")
    parser.add_argument("--phone-trace", action="store_true")
    parser.add_argument("--call-network", action="store_true")
    parser.add_argument("--matrix", metavar="ASKED")
    parser.add_argument("--base", type=int, default=1_000_000)
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return 0
    if args.matrix is not None:
        with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "emulator-images.tsv"), encoding="utf-8") as f:
            print(matrix(args.matrix, sys.stdin.read(), f.read()))
        return 0
    if args.cases:
        print("\n".join(cases_for(args.cases)))
        return 0
    if not args.out or not os.path.exists(os.path.join(args.out, "run.txt")):
        print("no run.txt in the run's folder", file=sys.stderr)
        return 2
    if args.phone_filter:
        phone_filter(args.out, sys.stdin.read())
        return 0
    if args.call_network:
        call_network(args.out, sys.stdin.read())
        return 0
    if args.phone_trace:
        phone_trace(args.out, sys.stdin.buffer.read(), args.base)
        return 0
    return check(args.out)


if __name__ == "__main__":
    sys.exit(main())
