#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""BH3's build: whose each use was by Android's own record, as the product's sensor log tells it (ADR 0060, decision 4).

    lab/sensor-log/check_record.py --cases emulator|phone    the cases run.sh --record runs, one per line
    lab/sensor-log/check_record.py OUT                       checks the run in OUT, writes its table
    lab/sensor-log/check_record.py --matrix [VERSION|all]    the versions .github/workflows/record-check.yml runs, as its matrix; those a
                                                             pushed commit's message, on stdin, names in a line "Record-check-versions: 10, 12"
    lab/sensor-log/check_record.py --self-test

What is held to what: the product's own dumps (`sensor-use`: ProductDump.kt), to the fixtures' own lines, which say who used the microphone or a
camera, from when to when, and whether Android gave it silence. Nothing here reads Android's record, so that a wrong reader and a wrong rule
cannot agree with each other. Beside the fixtures' log a run holds, in product/: `ungranted.txt` and `granted.txt`, `profile.txt`,
`record.txt` (the sessions with the mode on), `later.txt` (the same log, its clock set on by more than an hour) and `revoked.txt`.

  1. nothing is read without the grant, nothing before the yes, and nothing after the grant was taken back; and the yes goes with the grant;
  2. a use that one app alone made is told as that app's (ALONE), on every version;
  3. no use is told as another app's alone, nor as beside an app that did not use the sensor within a second of it;
  4. from Android 12 a recording that Android gave silence throughout names no app;
  5. a camera that never streams names no app from Android 12 on;
  6. the second fixture's copy in the work profile is named in no answer;
  7. an hour after the calls each use that has its times is told as before, or not settled.

It writes `record-check.tsv`, one row per use, and `record-summary.txt`; exits 0 when every expectation of the run's cases is met, 3 when one is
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

FIX, FIX2, NEAR_MS = base.FIX, base.FIX2, base.TOLERANCE_MS
SOUND_ONLY = 31  # Android 12: the record holds a recording only while it has sound, a camera only while it streams.
BOTH, EMULATOR = "emulator phone", "emulator"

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
    ("rec-later", EMULATOR, [], "the same log more than an hour later"),
    ("rec-revoked", BOTH, [(FIX, "mic")], "a recording after the grant was taken back"),
]
USES = {name: uses for name, _, uses, _ in CASES} | {"rec-profile-beside": [(FIX, "mic"), (FIX2, "mic")]}
# One app alone used that sensor then: it is named, whatever the version.
ALONE = {"act-mic", "act-camera", "act-mic-camera", "act-mic-screenoff", "fgs-mic-on", "fgs-camera-on", "fgs-mic-off", "rec-short", "rec-pieces", "two-cam-mic"}
PROFILE = {"rec-profile", "rec-profile-beside"}
# Which dump tells of a case's uses: the others are in record.txt.
DUMP = {"rec-ungranted": "ungranted.txt", "rec-granted": "granted.txt", "rec-revoked": "revoked.txt", "rec-profile": "profile.txt", "rec-profile-beside": "profile.txt"}
UNREAD = {"rec-ungranted", "rec-granted", "rec-revoked"}
NOT_RUN = {"17"}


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


def read_dump(path):
    """The uses "Now" holds, as the product dumped them, or None where the dump is not there or holds no log."""
    if not os.path.exists(path):
        return None
    cards, seen = [], False
    with open(path, encoding="utf-8", errors="replace") as f:
        for line in f:
            seen = seen or line.startswith("sensor-now ")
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


def word(card):
    return "-" if card is None else " ".join([card.get("recorded", "?")] + card["apps"]) + (" (waits)" if card.get("record_waits") == "true" else "")


def check(out, quiet=False):
    run = base.read_run(out)
    sdk = int(run.get("sdk", "0") or 0)
    cases = [c for c in run.get("cases", "").split(",") if c]
    choices, skipped = {}, set()
    with open(os.path.join(out, "run.txt"), encoding="utf-8") as f:
        for line in f:
            p = line.split()
            if len(p) >= 2 and p[0] == "choice":
                choices[p[1]] = " ".join(p[2:])
            elif len(p) == 2 and p[0] == "skipped":
                skipped.add(p[1])
    cases = [c for c in cases if c not in skipped]
    if "rec-profile" in cases:
        cases.insert(cases.index("rec-profile") + 1, "rec-profile-beside")
    made = [u for u in base.read_fixture(os.path.join(out, "fixture.log"), run.get("run", "")) if u.get("kind") in ("mic", "camera")]
    dumps = {name: read_dump(os.path.join(out, "product", name)) for name in ("ungranted.txt", "granted.txt", "profile.txt", "record.txt", "later.txt", "revoked.txt")}
    judged, problems, rows = {}, [], []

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
        for pkg, kind in sorted(set(USES[case])):
            lacking = USES[case].count((pkg, kind)) - sum(u.get("pkg") == pkg and u["kind"] == kind for u in uses)
            if lacking > 0:
                expect("0 each case's uses were made and logged", False, f"{case}: {lacking} of {pkg} {kind} not told of by the fixture")
        if dumps[name] is None:
            expect("0 each case's uses were made and logged", False, f"{case}: no log in product/{name}")
            continue
        for use in used:
            who, card = use.get("pkg", "?"), best(cards_of(dumps[name], use), use)
            rows.append({"case": case, "app": who, "kind": use["kind"], "camera": use.get("camera", "-"), "start": span(use)[0], "end": span(use)[1],
                         "silent": silent(use), "told": word(card), "pieces": card.get("pieces", "-") if card else "-"})
            if card is None:
                # On Android 10 its own list leaves some recordings out (BH2's spike): nothing the log could tell of.
                if not (run.get("sdk") == base.ANDROID_10 and use["kind"] == "mic"):
                    expect("0 each case's uses were made and logged", False, f"{case}: the log has no use of {who}'s {use['kind']} at {span(use)[0]}")
                continue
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
            if sdk >= SOUND_ONLY and silent(use):
                expect("4 a recording with silence throughout names no app", not apps, here)
            if case == "rec-cam-alone":
                expect("5 a camera that never streams names no app from Android 12 on, and its app before", (told == "UNSETTLED") if sdk >= SOUND_ONLY else (told, apps) == ("ONE", [who]), here)
            if case in PROFILE:
                expect("6 the app in the work profile is named in no answer", FIX2 not in apps and (who != FIX2 or told in ("UNSETTLED", "SILENT")), here)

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


T0 = 1_798_000_000_000


def made_up(sdk):
    """The files of a made-up run in which every expectation is met: a list of lines each, by name."""
    run = ["run r1", "kind emulator", f"sdk {sdk}", "release X", "cases " + ",".join(cases_for("emulator")), "choice granted", "choice yes yes seen", "choice revoked none seen"]
    fixture, dumps, n = [], {name: [f"sensor-now taken={T0} since={T0} held_ms=1"] for name in ("ungranted.txt", "granted.txt", "profile.txt", "record.txt", "revoked.txt")}, 0
    at = T0
    for case in [c for c in cases_for("emulator") if USES[c]] + ["rec-profile-beside"]:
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
            dumps[DUMP.get(case, "record.txt")].append(
                f"sensor-use n={n} kind={kind} sensor={'MIC' if kind == 'mic' else i % 2} start={start + 5} end={end + 5} running=false pieces=1 "
                f"recorded={told} record_apps={apps} record_waits=false said=ONE_OF_THESE more=0 candidates=-")
    dumps["later.txt"] = [line for line in dumps["record.txt"]]
    return {"run.txt": run, "fixture.log": fixture} | {f"product/{name}": lines for name, lines in dumps.items()}


def run_made_up(files):
    with tempfile.TemporaryDirectory() as out:
        os.makedirs(os.path.join(out, "product"))
        for name, lines in files.items():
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
    broken("an app that only says it used it, beside", 34, told("mic-masked", FIX, "BESIDE", FIX2), 3)
    broken("a name for a silent recording", 31, told("two-mic-off", FIX2, "SEVERAL", f"{FIX};{FIX2}"), 4)
    broken("a name for a camera that never streams", 34, told("rec-cam-alone", FIX, "ONE", FIX), 5)
    broken("none for it on Android 11, where it is open", 30, told("rec-cam-alone", FIX, "UNSETTLED", "-"), 5)
    broken("the work profile's app among several", 34, told("rec-profile-beside", FIX, "SEVERAL", f"{FIX};{FIX2}"), 6)
    broken("the work profile's app named", 29, told("rec-profile", FIX2, "ONE", FIX2), 6)
    broken("another answer an hour later", 34, told("gsm-span", FIX, "PART", FIX, dump="later.txt"), 7)
    broken("no log an hour later", 34, lines("product/later.txt", lambda x: False), 7)
    broken("a use that the log lacks", 34, lines("product/record.txt", lambda x: " n=4 " not in x), 0)
    broken("a use the fixture did not make", 34, lines("fixture.log", lambda x: "case=rec-short " not in x), 0)
    broken("a part of the run that was not kept", 34, lines("product/profile.txt", lambda x: False), 0)
    broken("an answer that never came", 34, lambda f: f.update({"product/record.txt": [x.replace("record_waits=false", "record_waits=true", 1) for x in f["product/record.txt"]]}), 0)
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
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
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
