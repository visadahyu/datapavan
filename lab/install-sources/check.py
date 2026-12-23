#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""BH10's lab rows of ADR 0050, decision 5, item 1: the cases of run.sh, and the check of a run.

    lab/install-sources/check.py --cases emulator|phone   the cases run.sh runs, one a line: name, need, steps
    lab/install-sources/check.py --button UI.XML          "x y text" of the button the package installer's screen offers
                                                          to install or update the lab's app; fails where there is none,
                                                          or where the screen does not name that app
    lab/install-sources/check.py --pages                  the cases after which run.sh --basic opens Basic's page
    lab/install-sources/check.py --page UI.XML            which finding that page gives of the install (FINDINGS); fails
                                                          where its card is not on the screen
    lab/install-sources/check.py --line UI.XML            who that page's line says installed the app (LINES); fails
                                                          where the line is not on the screen
    lab/install-sources/check.py OUT                      checks the run in OUT, writes rows.tsv and summary.txt
    lab/install-sources/check.py --now DIR                checks now.sh's run in DIR, what Datapavan Advanced's "Now" and
                                                          an app's history say of how the app came; writes summary.txt
    lab/install-sources/check.py --markdown ROWS...       the rows.tsv files given as one table, the versions that
                                                          recorded the same on one line
    lab/install-sources/check.py --self-test

What Android records is what the run measures, so no value of it is judged: the rule of ADR 0050, decision 1, is fixed
against the rows afterwards. What is judged is whether each row is what it says it is:

  1. every case of the run has its file, whole, with the steps the case has;
  2. every step did its work in its own way: the version it installs is there after it; adb said "Success"; the store
     held "Install unknown apps", as Android read it back, and its session was asked about, confirmed by a tap on the package installer's screen and answered as installed; the APK
     handed over was opened and confirmed by a tap; the system fixture's session was answered as installed, and nobody
     was asked; the rename was made; the store fixture is gone;
  3. the reader answered with the version, the source (Android 11 and later) and the dates, and what it reads agrees
     with the privileged reader's, the originating package aside, and with the package service's own dump;
  4. the fixtures are what the rows call them: the store fixture an ordinary app without INSTALL_PACKAGES, the system
     fixture a system app that holds it, the preinstalled one a system app that does not, the phone's package installer
     found;
  5. each of the two dates falls within one step of the case, which the row names;
  6. in a run with Basic (run.sh --basic), its page gives the finding the rule means for each case of PAGES, its line
     names as the installer only the app that ran the install (PAGE_LINES), and the card of an app the phone's software
     installed has its button. The rules themselves are tested against the rows by android/app's PhoneInstallsTest and
     StoresTest; this is the same on a screen.

Of now.sh's run (--now) it is judged that each case of NOW is whole and what it says it is (the lab's app sent, as the
version with a screen, and Android names the installer the case has), that the app has its row in "Now" and its history
opened, and that each says the sentences of NOW and no other on how an app came: under the app's name, where they can be
seen, and nowhere else on that screen. The sentences are read from the network part's own strings.

Exit status: 0 when all of it holds, 3 when something does not, 2 when files are missing.
"""
import argparse
import csv
import os
import re
import sys
import tempfile
import xml.etree.ElementTree as ET

P = "org.visadahyu.lab.installsource."
APP, STORE, SYSTEM, READER, PREINSTALLED = P + "app", P + "store", P + "system", P + "reader", P + "preinstalled"
# The lab's app as the package installer's screens name it (app/AndroidManifest.xml).
APP_LABEL = "Install source app (lab)"

# Name, "system" where the case needs the system fixture ("-" otherwise), steps (run.sh says what each does), what it
# shows. In run.sh's order: the three ways every phone has first, then, once the system fixture is in place, the same
# three again with the privileged reader, and the rest.
CASES = [
    ("adb", "-", "adb:1", "an install over adb"),
    ("store", "-", "store:1", "a store that is an ordinary app: its session, confirmed by the person"),
    ("opened", "-", "open:1", "an APK a browser or a file manager opens: the phone's package installer"),
    ("store-renamed", "-", "store:1 rename", "the installer of record changed after the install"),
    ("store-gone", "-", "store:1 gone", "the store uninstalled after the install"),
    ("store-then-adb", "-", "store:1 adb:2", "installed by a store, updated over adb"),
    ("adb-then-store", "-", "adb:1 store:2", "installed over adb, updated by a store"),
    ("adb-names-store", "-", "adb-named:store", "an install over adb that names an ordinary app as its installer"),
    ("opened-names-reader", "-", "open-named:reader", "an opened APK, for which the app that opens it names another as the installer"),
    ("adb-again", "system", "adb:1", "an install over adb, read by the privileged reader too"),
    ("store-again", "system", "store:1", "a store's install, read by the privileged reader too"),
    ("opened-again", "system", "open:1", "an opened APK, read by the privileged reader too"),
    ("adb-names-system", "system", "adb-named:system", "an install over adb that names a system app as its installer"),
    ("system", "system", "system:1", "a store that came with the phone: its session, which nobody is asked about"),
    ("system-names-store", "system", "system-named:store", "the same, naming another app as the installer of record"),
    ("store-then-system", "system", "store:1 system:2", "installed by a store, updated by a system app"),
    ("system-then-store", "system", "system:1 store:2", "installed by a system app, updated by a store"),
    ("preinstalled", "system", "preinstalled:1", "a system app without INSTALL_PACKAGES, as a preinstalled browser: confirmed by the person"),
    # Last: the shell's own package is gone for the user in between.
    ("shell-hidden", "system", "adb-named:store hide-shell", "an install over adb whose shell is uninstalled for the user afterwards"),
]
# What Basic's card says of an install, by words only that card has (android/app's strings; an apostrophe either way): the
# first that the screen holds.
FINDINGS = [
    ("updated-by-phone", "installed the version you have now on"),
    ("installed-by-phone", "part of the phone's own software, installed this app on"),
    ("record-over-adb", "but the install was run through Android's debugging (adb)."),
    ("record-refuted", "as the installer, but also shows that"),
    ("over-adb", "This app was installed through Android's debugging (adb)."),
    ("on-record", "as this app's installer, but does not say which app ran the install."),
    ("unknown-source", "This app was not installed from a known app store."),
]
# The cases whose page is opened, with the finding the rule means: from Android 11 on, and on Android 10, which names no
# app that ran an install. An install over adb never gives the first two.
PAGES = {
    "adb-again": lambda sdk: "over-adb" if sdk >= 34 else "unknown-source",
    "opened-again": lambda sdk: "unknown-source",
    # From Android 14 on the shell is named; on 13 the package source shows that the app on record did not run it.
    "adb-names-system": lambda sdk: "record-over-adb" if sdk >= 34 else "record-refuted" if sdk == 33 else "on-record",
    "preinstalled": lambda sdk: "unknown-source",
    "system": lambda sdk: "installed-by-phone" if sdk >= 30 else "on-record",
    "system-names-store": lambda sdk: "installed-by-phone" if sdk >= 30 else "on-record",
    "store-then-system": lambda sdk: "updated-by-phone" if sdk >= 30 else "on-record",
}
# The page's line on who installed the app, in the same way.
LINES = [
    ("by-debugging", "Installed through Android's debugging (adb)"),
    ("on-record", "Android does not say which app ran the install, as for apps installed before Android 11."),
    ("by-system", "Installed by Install source system app (lab)"),
    ("by-installer", "packageinstaller)"),
    ("by-preinstalled", "Installed by Install source preinstalled app (lab)"),
    ("unknown", "Install source unknown"),
]
PAGE_LINES = {
    "adb-again": lambda sdk: "by-debugging" if sdk >= 34 else "unknown",
    "opened-again": lambda sdk: "by-installer" if sdk >= 30 else "on-record",
    "adb-names-system": lambda sdk: "by-debugging" if sdk >= 34 else "on-record",
    "preinstalled": lambda sdk: "by-preinstalled" if sdk >= 30 else "on-record",
    "system": lambda sdk: "by-system" if sdk >= 30 else "on-record",
    "system-names-store": lambda sdk: "by-system" if sdk >= 30 else "on-record",
    "store-then-system": lambda sdk: "by-system" if sdk >= 30 else "on-record",
}
# What "Now"'s row and the app's history say of how the app came, for each of now.sh's cases (ADR 0050, decision 4, amended on
# 2026-12-23): the version that names no app that ran an install, Android 10, has no line on one.
NOW = {
    "adb": lambda sdk: (set(), set()),
    "system": lambda sdk: ({"by-phone"}, {"by-phone", "record"}) if sdk >= 30 else (set(), set()),
    "shell": lambda sdk: (set(), {"came"}),
}
# Each case's package, and the start of its history's title: the lab's app by its label, the shell by whatever Android calls it.
NOW_APPS = {"adb": (APP, APP_LABEL), "system": (APP, APP_LABEL), "shell": ("com.android.shell", "")}
# The network part's strings for them. "by-app" is any other app's name before the same words as "by-phone"'s.
NOW_STRINGS = {
    "by-phone": "now_installed_by_phone",
    "by-work-setup": "now_installed_by_work_setup",
    "by-debugging": "history_installed_by_debugging",
    "by-app": "history_installed_by",
    "came": "history_came_with_phone",
    "all-came": "history_apps_came_with_phone",
    "record": "now_installed_record",
}
NETWORK_STRINGS = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "android/network/src/main/res/values")
COLUMNS = ["android", "sdk", "case", "steps", "installing", "installing_system", "installing_holds", "initiating",
           "initiating_system", "initiating_holds", "initiating_key_platform", "originating", "package_source", "owner",
           "reason", "first", "last", "package_installer", "run"]
# The package installers' screens, AOSP's, Google's and Samsung's, and what their positive button says.
INSTALLERS = re.compile(r"com\.(google\.|samsung\.|sec\.)?android\.packageinstaller$")
WORDS = {"install", "update", "install anyway", "update anyway"}


def cases_for(kind):
    return [c for c in CASES if kind == "emulator" or c[1] != "system"]


def button(text):
    """Where the package installer's screen offers to install or update the lab's app: "x y text", or None. A screen that
    does not name the app may be about another one, and is left alone."""
    try:
        root = ET.fromstring(text)
    except ET.ParseError:
        return None
    if not any(APP_LABEL in (n.get("text") or "") and INSTALLERS.match(n.get("package", "")) for n in root.iter("node")):
        return None
    parent = {child: node for node in root.iter() for child in node}
    for node in root.iter("node"):
        if (node.get("text") or "").strip().casefold() not in WORDS or not INSTALLERS.match(node.get("package", "")):
            continue
        target = node
        while target.get("clickable") != "true" and target in parent and parent[target].tag == "node":
            target = parent[target]
        bounds = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]$", target.get("bounds", ""))
        if target.get("clickable") != "true" or target.get("enabled", "true") != "true" or not bounds:
            continue
        left, top, right, bottom = map(int, bounds.groups())
        return f"{(left + right) // 2} {(top + bottom) // 2} {node.get('text').strip()}"
    return None


def page(text, words=FINDINGS):
    """Which of the words, of a card (FINDINGS) or of the page's line (LINES), the screen's texts hold, or None. The marks
    that isolate a name's direction are left out."""
    try:
        texts = [" ".join(re.sub("[\u2066-\u2069]", "", n.get("text") or "").replace("\u2019", "'").split()) for n in ET.fromstring(text).iter("node")]
    except ET.ParseError:
        return None
    return next((name for name, said in words if any(said in t for t in texts)), None)


def words(line):
    return dict(w.split("=", 1) for w in line.split() if "=" in w)


def read_case(text):
    """One case's file: its steps with their taps, adb's answers and the fixtures' lines, and what each reader said."""
    case = {"steps": {}, "taps": {}, "said": {}, "log": {}, "reader": {}, "privileged": {}, "dump": {}, "stored": {}, "end": False}
    for line in text.splitlines():
        head, _, rest = line.partition(" ")
        if head == "end":
            case["end"] = True
        elif head in ("page", "line", "button"):
            case[head] = rest
        elif head == "now":
            case.setdefault("now", []).append(rest)
        elif head == "step":
            number, _, facts = rest.partition(" ")
            case["steps"][int(number)] = words(facts)
        elif head in ("tap", "said", "log"):
            number, _, facts = rest.partition(" ")
            case[{"tap": "taps"}.get(head, head)].setdefault(int(number), []).append(facts)
        elif head in ("reader", "privileged"):
            kind, _, facts = rest.partition(" ")
            facts = words(facts)
            if kind == "named":
                case[head].setdefault("named", {})[facts.get("package")] = facts
            elif kind == "installer":
                case[head].setdefault("installer", {})[facts.get("by")] = facts
            else:
                case[head][kind] = facts
        elif head in ("dump", "stored"):
            key, _, value = rest.split(" ")[-1].partition("=")
            case[head].setdefault(key, value.strip('"'))
    return case


# What adb says of uninstalling the shell's own package for the user: done, and refused from Android 15 on (run 51052355263).
def hidden_says(sdk):
    return "Success" if sdk < 35 else "Failure [DELETE_FAILED_INTERNAL_ERROR]"


def judge_step(number, step, planned, case, sdk):
    """What of one step is not as the case plans it."""
    way, _, arg = planned.partition(":")
    out = []
    logs, taps, said = (case[k].get(number, []) for k in ("log", "taps", "said"))
    want = arg if arg in ("1", "2") else "1"
    if step.get("way") != way:
        return [f"step {number} is {step.get('way')}, not {way}"]
    if step.get("version") != want:
        out.append(f"step {number} ({planned}) left version {step.get('version') or 'none'}, not {want}")
    asked = any("result answer=asks" in line for line in logs)
    done = any("result answer=installed" in line for line in logs)
    if way.startswith("adb") and said != ["Success"]:
        out.append(f"step {number} ({planned}): adb said {said}")
    if way in ("store", "open", "open-named", "preinstalled") and step.get("op") != "allow":
        out.append(f"step {number} ({planned}): the installer's Install unknown apps was {step.get('op')}")
    if way in ("store", "preinstalled") and not (asked and done and taps):
        out.append(f"step {number} ({planned}): asked={asked} tapped={len(taps)} installed={done}")
    if way in ("open", "open-named") and not (any("open answer=opened" in line for line in logs) and taps):
        out.append(f"step {number} ({planned}): not opened and confirmed (taps {len(taps)})")
    if way in ("system", "system-named") and (not done or asked or taps):
        out.append(f"step {number} ({planned}): installed={done} asked={asked} tapped={len(taps)}")
    if way == "rename" and not any("rename answer=done" in line for line in logs):
        out.append(f"step {number} (rename) was not made: {logs}")
    if way in ("gone", "hide-shell") and said != ["Success" if way == "gone" else hidden_says(sdk)]:
        out.append(f"step {number} ({way}): adb said {said}")
    return out


def date_of(case, value):
    """The step whose time the date falls in, "step N", or None. The latest first: a step ends seconds after its install,
    and the next may start within the same second."""
    for number, step in sorted(case["steps"].items(), reverse=True):
        if int(step.get("start", 0)) * 1000 <= value <= (int(step.get("end", 0)) + 1) * 1000 - 1:
            return f"step {number}"
    return None


def judge(name, steps, case, sdk, basic=False):
    """What is wrong with a case, and its row."""
    out = []
    if basic and name in PAGES and case.get("page") != PAGES[name](sdk):
        out.append(f"Basic's page gives {case.get('page', 'nothing')}, not {PAGES[name](sdk)}")
    if basic and name in PAGES and case.get("line") != PAGE_LINES[name](sdk):
        out.append(f"Basic's page says it was installed {case.get('line', 'by nothing')}, not {PAGE_LINES[name](sdk)}")
    if basic and name in PAGES and PAGES[name](sdk).endswith("by-phone") and case.get("button", "0") == "0":
        out.append("the card has no button to the app's page in Android's settings")
    planned = steps.split()
    if not case["end"]:
        out.append("the file has no end")
    if sorted(case["steps"]) != list(range(1, len(planned) + 1)):
        return out + [f"its steps are {sorted(case['steps'])}, not 1 to {len(planned)}"], None
    for number, plan in enumerate(planned, 1):
        out += judge_step(number, case["steps"][number], plan, case, sdk)
    reader = case["reader"]
    app, source, record = reader.get("app", {}), reader.get("source", {}), reader.get("record", {}).get("installer")
    if "done" not in reader or app.get("answer") != "read" or record is None or (sdk >= 30 and source.get("answer") != "read"):
        return out + ["the reader did not answer"], None
    last_version = [s.partition(":")[2] for s in planned if s.partition(":")[2] in ("1", "2")][-1:] or ["1"]
    if app.get("version") != last_version[0]:
        out.append(f"the reader read version {app.get('version')}, not {last_version[0]}")
    installing = source.get("installing") if sdk >= 30 else record
    initiating = source.get("initiating") if sdk >= 30 else "unavailable"
    if installing != record:
        out.append(f"getInstallSourceInfo names {installing}, getInstallerPackageName {record}")
    if case["dump"].get("installerPackageName", "null") != record:
        # The dump keeps the name of an installer that is gone; an app is told nothing of it.
        if "gone" not in planned:
            out.append(f"the reader read the installer {record}, the package service holds {case['dump'].get('installerPackageName')}")
    privileged = case["privileged"]
    originating = "-"
    if privileged:
        for key in ("installing", "initiating", "owner", "package_source"):
            if sdk >= 30 and privileged.get("source", {}).get(key) != source.get(key):
                out.append(f"the readers differ on {key}: {source.get(key)}, {privileged.get('source', {}).get(key)}")
        for key in ("version", "first", "last"):
            if privileged.get("app", {}).get(key) != app.get(key):
                out.append(f"the readers differ on {key}: {app.get(key)}, {privileged.get('app', {}).get(key)}")
        originating = privileged.get("source", {}).get("originating", "-") if sdk >= 30 else "-"
    named = reader.get("named", {})
    for package, *planned_facts in ((STORE, "false", "false"), (SYSTEM, "true", "true"), (PREINSTALLED, "true", "false")):
        facts = named.get(package)
        if facts and [facts.get("system"), facts.get("holds_install")] != planned_facts:
            out.append(f"{package} is system={facts.get('system')} holds_install={facts.get('holds_install')}, not {' and '.join(planned_facts)}")
    found = reader.get("installer", {}).get("view", {}).get("package", "null")
    if found == "null":
        out.append("no package installer was found on the phone")
    dates = {}
    for key in ("first", "last"):
        dates[key] = date_of(case, int(app.get(key, "0")))
        if dates[key] is None:
            out.append(f"the {key} date, {app.get(key)}, falls in no step")
    # Stored for user 0; the dump of Android 13 and later prints the same, below that user's line.
    reason = case["stored"].get("install-reason") or case["dump"].get("installReason") or "-"
    row = {
        "case": name, "steps": steps, "installing": installing, "initiating": initiating, "originating": originating,
        "initiating_key_platform": reader.get("initiating-key", {}).get("platform_key", "-"),
        "package_source": source.get("package_source", "unavailable"), "owner": source.get("owner", "unavailable"),
        "reason": reason, "first": dates["first"] or "-", "last": dates["last"] or "-", "package_installer": found,
    }
    for role, package in (("installing", installing), ("initiating", initiating)):
        row[role + "_system"] = named.get(package, {}).get("system", "-")
        row[role + "_holds"] = named.get(package, {}).get("holds_install", "-")
    return out, row


def check(folder):
    def text(name):
        with open(os.path.join(folder, name), encoding="utf-8", errors="replace") as f:
            return f.read()

    run = {}
    listed = []
    for line in text("run.txt").splitlines():
        key, _, value = line.partition(" ")
        if key == "case":
            listed.append(value.split(" ", 2))
        else:
            run[key] = value
    sdk = int(run["sdk"])
    problems, rows = [], []
    if not listed:
        problems.append("the run lists no case")
    if any(need == "system" for _, need, _ in listed) and run.get("system-fixture") != "yes":
        problems.append(f"the system fixture was not in place ({run.get('system-fixture', 'never tried')})")
    for name, _, steps in listed:
        try:
            case = read_case(text(f"case-{name}.txt"))
        except FileNotFoundError:
            problems.append(f"{name}: not run")
            continue
        wrong, row = judge(name, steps, case, sdk, basic="basic" in run)
        problems += [f"{name}: {w}" for w in wrong]
        if row:
            rows.append({"android": run["android"], "sdk": sdk, "run": run.get("github-run", "local"), **row})
    with open(os.path.join(folder, "rows.tsv"), "w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, COLUMNS, delimiter="\t", lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)
    lines = [f"Android {run['android']} (API {sdk}), {run['fingerprint']}: {len(rows)} rows of {len(listed)} cases"]
    lines += [f"NOT AS PLANNED {p}" for p in problems] or ["every case is what it says it is"]
    summary = "\n".join(lines) + "\n"
    with open(os.path.join(folder, "summary.txt"), "w", encoding="utf-8") as f:
        f.write(summary)
    print(summary + "\n" + markdown(rows))
    return 3 if problems else 0


def plain(text):
    """A text without the marks that isolate a name's direction, with a plain apostrophe and single spaces."""
    return " ".join(re.sub("[\u2066-\u2069]", "", text).replace("\u2019", "'").split())


def network_strings(folder=NETWORK_STRINGS):
    """The network part's English strings by name, as a screen shows them."""
    found = {}
    for name in sorted(os.listdir(folder)):
        if name.startswith("strings") and name.endswith(".xml"):
            for node in ET.parse(os.path.join(folder, name)).getroot().iter("string"):
                found[node.get("name")] = plain("".join(node.itertext()).replace("\\'", "'").replace('\\"', '"'))
    return found


def sentences(text, strings):
    """Which of NOW_STRINGS' sentences the text holds."""
    found = set()
    for name in ("by-phone", "by-work-setup", "by-debugging", "came", "all-came", "record"):
        said = strings[NOW_STRINGS[name]]
        if said in text:
            found.add(name)
            text = text.replace(said, " ")
    if strings[NOW_STRINGS["by-app"]].partition("%1$s")[2].strip() in text:
        found.add("by-app")
    return found


def seen_texts(dump):
    """The texts of a screen's dump, in order, that have a place on it: a node with no area shows nothing."""
    out = []
    for node in ET.fromstring(dump).iter("node"):
        bounds = [int(n) for n in re.findall(r"-?\d+", node.get("bounds", ""))]
        if node.get("text") and len(bounds) == 4 and bounds[2] > bounds[0] and bounds[3] > bounds[1]:
            out.append(plain(node.get("text")))
    return "\n".join(out)


def judge_screen(where, dumps, begins, ends, planned, strings):
    """What is wrong with what a screen says of how the app came: the sentences between its name (begins, a pattern) and the
    words that follow them there (ends) are the planned ones, and no other place on the screen has any. Of a screen read twice,
    the second time scrolled, a dump that the edge cuts there tells nothing, and one of the two holds it whole."""
    head = re.compile(begins + ".*?" + re.escape(ends), re.S)
    try:
        texts = [text for text in map(seen_texts, dumps) if head.search(text)]
    except ET.ParseError:
        texts = []
    if not texts:
        return [f"{where} is not on the screen"]
    said, outside = (set().union(*(sentences(part(text), strings) for text in texts))
                     for part in (lambda text: "\n".join(head.findall(text)), lambda text: head.sub(" ", text)))
    out = [f"{where} does not say {name}" for name in sorted(planned - said)]
    out += [f"{where} says {name}" for name in sorted(said - planned)]
    return out + [f"{name} is on the screen outside {where}" for name in sorted(outside)]


def judge_now(name, case, row, history, sdk, strings):
    """What is wrong with one of now.sh's cases: its file, read, and the dumps of its two screens."""
    package, label = NOW_APPS[name]
    in_row, in_history = NOW[name](sdk)
    out = [] if case["end"] else ["the file has no end"]
    if package == APP:
        if not any("talk answer=sent " in line for line in case["log"].get(1, [])):
            out.append(f"the lab's app did not send: {case['log'].get(1, [])}")
        reader = case["reader"]
        if reader.get("app", {}).get("version") != "3":
            out.append(f"the lab's app is version {reader.get('app', {}).get('version')}, not 3")
        # Who ran the install, or on Android 10 who is on record; over adb nobody, or from Android 14 on the shell.
        by = reader.get("source", {}).get("initiating") if sdk >= 30 else reader.get("record", {}).get("installer")
        wanted = SYSTEM if name == "system" else "com.android.shell" if sdk >= 34 else "null"
        if by != wanted:
            out.append(f"Android names {by} for the install, not {wanted}")
    read = case.get("now", [])
    if "row" not in read or not any(line.startswith("bytes ") for line in read):
        out.append(f"\"Now\" has no row of the app with its bytes: {read}")
    named = r"(?<![\w.])" + re.escape(package) + r"(?!\w|\.\w)"
    title = re.escape(strings["history_title"].partition("%1$s")[0] + label)
    return out + judge_screen("the row", row, named, strings["now_state_now"].partition("%1$s")[0].strip(), in_row, strings) \
        + judge_screen("the history", history, title, strings["history_intro"], in_history, strings)


def check_now(folder):
    def text(name):
        with open(os.path.join(folder, name), encoding="utf-8", errors="replace") as f:
            return f.read()

    run = dict(line.partition(" ")[::2] for line in text("now.txt").splitlines())
    sdk, strings, problems = int(run["sdk"]), network_strings(), []
    lines = [f"Android {run['android']} (API {sdk}), {run['fingerprint']}: how an app came, in \"Now\" and in its history"]
    for name, planned in NOW.items():
        files = {}
        for key in (f"now-{name}.txt", f"row-{name}.xml", f"row-{name}.xml.more", f"history-{name}.xml"):
            if os.path.exists(os.path.join(folder, key)):
                files[key] = text(key)
        # A row that ran below the screen's edge was read from a second dump, further down (adb-ui.sh's network_now).
        row = [files[key] for key in (f"row-{name}.xml", f"row-{name}.xml.more") if key in files]
        history = [files[key] for key in (f"history-{name}.xml",) if key in files]
        wrong = judge_now(name, read_case(files.get(f"now-{name}.txt", "")), row, history, sdk, strings)
        problems += [f"{name}: {w}" for w in wrong]
        said = " / ".join(", ".join(sorted(part)) or "nothing" for part in planned(sdk))
        lines += [] if wrong else [f"{name}: the row and the history say what they should: {said}"]
    lines += [f"NOT AS PLANNED {p}" for p in problems] or ["every case is what it says it is"]
    summary = "\n".join(lines) + "\n"
    with open(os.path.join(folder, "summary.txt"), "w", encoding="utf-8") as f:
        f.write(summary)
    print(summary, end="")
    return 3 if problems else 0


def short(value):
    value = str(value).replace(P, "lab:").replace("com.google.android.packageinstaller", "g:packageinstaller")
    return value.replace("|", "/")


def markdown(rows):
    """One line a case and distinct record, with the Android versions that gave it."""
    seen = {}
    shown = ["installing", "initiating", "originating", "package_source", "reason", "first", "last"]
    for row in rows:
        key = (row["case"], *(short(row[c]) for c in shown))
        seen.setdefault(key, []).append(str(row["android"]))
    order = {c[0]: i for i, c in enumerate(CASES)}
    lines = ["| Case | Android | " + " | ".join(c.replace("_", " ") for c in shown) + " |", "|" + "---|" * (len(shown) + 2)]
    for key, versions in sorted(seen.items(), key=lambda item: (order.get(item[0][0], 99), int(item[1][0]))):
        lines.append(f"| {key[0]} | {', '.join(versions)} | " + " | ".join(key[1:]) + " |")
    return "\n".join(lines) + "\n"


# --- The self-test: a made-up run that passes, and each expectation broken once.

MADE = {"adb": 1_800_000_000, "store": 1_800_000_100, "opened": 1_800_000_200, "store-gone": 1_800_000_300,
        "store-then-system": 1_800_000_400, "system": 1_800_000_500, "preinstalled": 1_800_000_600}


def made_up():
    """The files of a small run on a made-up Android 14, as run.sh writes them."""
    installer = "com.google.android.packageinstaller"
    listed = [c for c in CASES if c[0] in MADE]
    files = {"run.txt": "kind emulator\nsdk 34\nandroid 14\nfingerprint made/up\ngithub-run 7\nbasic 0\n"
             + "".join(f"case {n} {need} {steps}\n" for n, need, steps, _ in listed) + "system-fixture yes\n"}
    facts = {STORE: "system=false updated=false enabled=true holds_install=false platform_key=false",
             SYSTEM: "system=true updated=false enabled=true holds_install=true platform_key=false",
             PREINSTALLED: "system=true updated=false enabled=true holds_install=false platform_key=false",
             installer: "system=true updated=false enabled=true holds_install=true platform_key=false",
             "com.android.shell": "system=true updated=false enabled=true holds_install=true platform_key=true"}
    sources = {"adb": (None, "com.android.shell", 1, 0), "store": (STORE, STORE, 2, 4), "opened": (installer, installer, 3, 4),
               "store-gone": (None, None, 2, 4), "store-then-system": (SYSTEM, SYSTEM, 0, 3), "system": (SYSTEM, SYSTEM, 0, 3),
               "preinstalled": (PREINSTALLED, PREINSTALLED, 0, 4)}
    for name, need, steps, _ in listed:
        at, lines, version = MADE[name], [], "1"
        for number, step in enumerate(steps.split(), 1):
            way, _, arg = step.partition(":")
            version = arg or version
            if way in ("adb", "gone"):
                lines.append(f"said {number} Success")
            if way in ("store", "open", "preinstalled"):
                lines.append(f"tap {number} 700 1400 Install")
            lines.append(f"step {number} way={way} arg={arg or '-'} op={'allow' if way in ('store', 'open', 'preinstalled') else '-'} version={version} start={at + 20 * (number - 1)} end={at + 20 * number}")
            if way == "open":
                lines.append(f"log {number} open answer=opened version=1")
            if way in ("store", "system", "preinstalled"):
                lines.append(f"log {number} session answer=committed version={version}")
                lines += [f"log {number} result answer=asks"] if way != "system" else []
                lines.append(f"log {number} result answer=installed")
        installing, initiating, source, reason = sources[name]
        # An update's time within the second the step before it ended in.
        last = at + (20 if len(steps.split()) > 1 and steps.split()[1] != "gone" else 3)
        for who in ("reader", "privileged") if need == "system" else ("reader",):
            lines += [f"{who} reader package={READER} sdk=34 holds_install=false",
                      f"{who} app answer=read version={version} system=false first={(at + 3) * 1000 + 250} last={last * 1000 + 250}",
                      f"{who} source answer=read installing={installing or 'null'} initiating={initiating or 'null'} "
                      f"originating=null owner=null package_source={source}",
                      f"{who} record installer={installing or 'null'}"]
            lines += [f"{who} named package={p} answer=read {facts[p]}" for p in dict.fromkeys((installing, initiating)) if p]
            lines += [f"{who} initiating-key answer=read platform_key={'true' if name == 'adb' else 'false'}",
                      f"{who} installer by=view package={installer} answer=read {facts[installer]}", f"{who} done"]
        lines += [f"page {PAGES[name](34)}", f"line {PAGE_LINES[name](34)}", "button 1"] if name in PAGES else []
        lines += [f"dump installerPackageName={installing or ('null' if name != 'store-gone' else STORE)}", f"dump installReason={reason}", "end"]
        files[f"case-{name}.txt"] = "\n".join(lines) + "\n"
    return files


def run_made_up(files):
    with tempfile.TemporaryDirectory() as folder:
        for name, content in files.items():
            with open(os.path.join(folder, name), "w", encoding="utf-8") as f:
                f.write(content)
        stdout, sys.stdout = sys.stdout, open(os.devnull, "w", encoding="utf-8")
        try:
            code = check(folder)
        finally:
            sys.stdout.close()
            sys.stdout = stdout
        with open(os.path.join(folder, "summary.txt"), encoding="utf-8") as f:
            summary = f.read()
        with open(os.path.join(folder, "rows.tsv"), encoding="utf-8") as f:
            return code, summary, {r["case"]: r for r in csv.DictReader(f, delimiter="\t")}


def made_up_now(sdk):
    """The files of now.sh's run on a made-up phone of that version, the screens' words from the network part's strings."""
    strings = network_strings()
    say = {name: strings[key] for name, key in NOW_STRINGS.items()}

    def screen(*texts):
        nodes = "".join(f'<node text="{t}" bounds="[42,{100 * i}][1038,{100 * i + 60}]"/>' for i, t in enumerate(texts, 1))
        return f"<hierarchy>{nodes}</hierarchy>"

    files = {"now.txt": f"sdk {sdk}\nandroid 0\nfingerprint made/up\n"}
    for name in NOW:
        package, label = NOW_APPS[name]
        label = label or "Shell"
        in_row, in_history = ([say[s] for s in ("came", "by-phone", "record") if s in part] for part in NOW[name](sdk))
        by = SYSTEM if name == "system" else "com.android.shell" if sdk >= 34 else "null"
        lines = [] if package != APP else [
            "reader app answer=read version=3 system=false first=1 last=1",
            f"reader source answer=read installing=null initiating={by}" if sdk >= 30 else "reader source answer=unavailable",
            f"reader record installer={by if sdk < 30 else 'null'}", "log 1 talk answer=sent count=10"]
        files[f"now-{name}.txt"] = "\n".join([*lines, "now row", "now now in use", "now bytes in-use 2000 0", "end"]) + "\n"
        files[f"row-{name}.xml"] = screen("Now", "Showing one app.", label, f"\u2066{package}\u2069", *in_row, "Now: in use",
                                          "Sent 2 kB and received 0 B while you were using it.", "What this view cannot see",
                                          strings["cannot_see_installed"].replace('"', "&quot;"))
        files[f"history-{name}.xml"] = screen("Back to Now", f"History of {label}", *in_history, strings["history_intro"], "Today")
    return files


def self_test_now():
    def run(files):
        with tempfile.TemporaryDirectory() as folder:
            for name, content in files.items():
                with open(os.path.join(folder, name), "w", encoding="utf-8") as f:
                    f.write(content)
            stdout, sys.stdout = sys.stdout, open(os.devnull, "w", encoding="utf-8")
            try:
                code = check_now(folder)
            finally:
                sys.stdout.close()
                sys.stdout = stdout
            with open(os.path.join(folder, "summary.txt"), encoding="utf-8") as f:
                return code, f.read()

    for sdk in (29, 30, 33, 34, 36):
        code, summary = run(made_up_now(sdk))
        assert code == 0 and "every case is what it says it is" in summary, summary

    def broken(sdk, name, old, new, *expected):
        files = made_up_now(sdk)
        assert old in files[name], f"self-test: {old!r} is not in {name}"
        files[name] = files[name].replace(old, new, 1)
        code, said = run(files)
        got = [line for line in said.splitlines() if line.startswith("NOT AS PLANNED ")]
        assert code == 3 and got == [f"NOT AS PLANNED {e}" for e in expected], f"self-test: {code}, {expected} is not what is said:\n{said}"

    strings = network_strings()
    say = {name: strings[key] for name, key in NOW_STRINGS.items()}
    assert all(len(s) > 20 for s in say.values()), say

    def node(text):
        """The sentence as made_up_now's screens have it, its place apart."""
        return f'text="{text}"'

    # The line left out by the product, on each screen, for each app; the control's screens are such a product's.
    for sdk in (30, 34):
        broken(sdk, "row-system.xml", node(say["by-phone"]), node(""), "system: the row does not say by-phone")
        broken(sdk, "history-system.xml", node(say["by-phone"]), node(""), "system: the history does not say by-phone")
        broken(sdk, "history-system.xml", node(say["record"]), node(""), "system: the history does not say record")
        files = made_up_now(sdk)
        for screen in ("row", "history"):
            files[f"{screen}-system.xml"] = files[f"{screen}-adb.xml"]
        code, said = run(files)
        assert code == 3 and "system: the row does not say by-phone" in said and "system: the history does not say by-phone" in said, said
    for sdk in (29, 34):
        broken(sdk, "history-shell.xml", node(say["came"]), node(""), "shell: the history does not say came")
    # A line that says something else, that has no place on the screen, or that is not under the app's name.
    broken(34, "row-system.xml", node(say["by-phone"]), node(say["by-work-setup"]),
           "system: the row does not say by-phone", "system: the row says by-work-setup")
    broken(34, "row-system.xml", node(say["by-phone"]), node(say["by-app"].replace("%1$s", "Some store")),
           "system: the row does not say by-phone", "system: the row says by-app")
    broken(34, "row-system.xml", node(say["by-phone"]) + ' bounds="[42,500][1038,560]"', node(say["by-phone"]) + ' bounds="[42,500][1038,500]"',
           "system: the row does not say by-phone")
    broken(34, "row-system.xml", node("Now: in use"), node("Now: in use") + ' bounds="[0,0][9,9]"/><node ' + node(say["by-phone"]),
           "system: by-phone is on the screen outside the row")
    broken(34, "history-system.xml", node("Today"), node(say["record"]), "system: record is on the screen outside the history")
    # The control, and Android 10, of which nothing is said; "came" never in a row, nor of an app the user has.
    for sdk, name in ((30, "adb"), (34, "adb"), (29, "adb"), (29, "system")):
        broken(sdk, f"row-{name}.xml", node("Now: in use"), node(say["by-phone"]) + ' bounds="[0,0][9,9]"/><node ' + node("Now: in use"),
               f"{name}: the row says by-phone")
        for wrong in ("by-phone", "by-debugging", "came", "all-came"):
            broken(sdk, f"history-{name}.xml", node(strings["history_intro"]), node(say[wrong]) + ' bounds="[0,0][9,9]"/><node ' + node(strings["history_intro"]),
                   f"{name}: the history says {wrong}")
    broken(34, "row-shell.xml", node("Now: in use"), node(say["came"]) + ' bounds="[0,0][9,9]"/><node ' + node("Now: in use"), "shell: the row says came")
    # The screens and the rows are there, of the app the case is of.
    broken(34, "row-adb.xml", f"\u2066{APP}\u2069", f"\u2066{APP}.other\u2069", "adb: the row is not on the screen")
    broken(34, "history-adb.xml", "History of Install", "History of Another", "adb: the history is not on the screen")
    broken(34, "row-adb.xml", "<hierarchy>", "", "adb: the row is not on the screen")
    broken(34, "now-shell.txt", "now row\n", "", "shell: \"Now\" has no row of the app with its bytes: ['now in use', 'bytes in-use 2000 0']")
    broken(34, "now-shell.txt", "now bytes in-use 2000 0\n", "", "shell: \"Now\" has no row of the app with its bytes: ['row', 'now in use']")
    broken(34, "now-shell.txt", "end\n", "", "shell: the file has no end")
    files = made_up_now(34)
    del files["history-shell.xml"]
    code, said = run(files)
    assert code == 3 and "shell: the history is not on the screen" in said, said
    # A row at the screen's edge, read further down too: cut before its state in the one dump, after its name in the other.
    whole = made_up_now(34)["row-system.xml"]
    upper = whole.partition('<node text="Now: in use"')[0] + "</hierarchy>"
    lower = "<hierarchy><node " + node(say["by-phone"]) + whole.partition(node(say["by-phone"]))[2]
    for first, more, right in ((upper, whole, 0), (whole, lower, 0), (upper, lower, 3)):
        code, said = run({**made_up_now(34), "row-system.xml": first, "row-system.xml.more": more})
        assert code == right and ("system: the row is not on the screen" in said) == (right == 3), said
    # The cases are what they say they are.
    broken(34, "now-adb.txt", "talk answer=sent count=10", "talk answer=failed count=0", "adb: the lab's app did not send: ['talk answer=failed count=0']")
    broken(34, "now-adb.txt", "version=3", "version=1", "adb: the lab's app is version 1, not 3")
    broken(34, "now-system.txt", f"initiating={SYSTEM}", "initiating=null", f"system: Android names null for the install, not {SYSTEM}")
    broken(34, "now-adb.txt", "initiating=com.android.shell", f"initiating={SYSTEM}", f"adb: Android names {SYSTEM} for the install, not com.android.shell")
    broken(33, "now-adb.txt", "initiating=null", f"initiating={SYSTEM}", f"adb: Android names {SYSTEM} for the install, not null")
    broken(29, "now-system.txt", f"installer={SYSTEM}", "installer=null", f"system: Android names null for the install, not {SYSTEM}")


def self_test():
    self_test_now()
    code, summary, rows = run_made_up(made_up())
    assert code == 0 and "every case is what it says it is" in summary, summary
    assert list(rows) == [c[0] for c in CASES if c[0] in MADE], list(rows)
    assert (rows["adb"]["installing"], rows["adb"]["initiating"], rows["adb"]["initiating_holds"]) == ("null", "com.android.shell", "true"), rows["adb"]
    assert (rows["store-then-system"]["first"], rows["store-then-system"]["last"]) == ("step 1", "step 2"), rows["store-then-system"]
    assert (rows["store"]["reason"], rows["store"]["package_source"], rows["store"]["installing_system"]) == ("4", "2", "false"), rows["store"]

    def broken(name, old, new, expected, count=1):
        files = made_up()
        assert old in files[name], f"self-test: {old!r} is not in {name}"
        files[name] = files[name].replace(old, new, count)
        got, said, _ = run_made_up(files)
        assert got == 3 and expected in said, f"self-test: {got}, {expected!r} not in:\n{said}"

    # 1. Every case, whole, with its steps.
    files = made_up()
    del files["case-store.txt"]
    code, summary, _ = run_made_up(files)
    assert code == 3 and "store: not run" in summary, summary
    broken("case-store.txt", "\nend\n", "\n", "store: the file has no end")
    broken("case-store-then-system.txt", "step 2 way=system", "said 2 x way=system", "its steps are [1], not 1 to 2")
    broken("run.txt", "system-fixture yes", "system-fixture failed", "the system fixture was not in place (failed)")
    broken("run.txt", "".join(f"case {c[0]} {c[1]} {c[2]}\n" for c in CASES if c[0] in MADE), "", "the run lists no case")
    # 2. Every step in its own way.
    broken("case-adb.txt", "step 1 way=adb arg=1 op=- version=1", "step 1 way=adb arg=1 op=- version=", "left version none, not 1")
    broken("case-adb.txt", "step 1 way=adb ", "step 1 way=store ", "step 1 is store, not adb")
    broken("case-adb.txt", "said 1 Success", "said 1 Failure", "adb said ['Failure']")
    broken("case-store.txt", "tap 1 700 1400 Install\n", "", "asked=True tapped=0 installed=True")
    broken("case-store.txt", "log 1 result answer=asks\n", "", "asked=False tapped=1 installed=True")
    broken("case-store.txt", "log 1 result answer=installed", "log 1 result answer=failed", "asked=True tapped=1 installed=False")
    broken("case-store.txt", "op=allow", "op=default", "the installer's Install unknown apps was default")
    broken("case-opened.txt", "op=allow", "op=ignore", "the installer's Install unknown apps was ignore")
    broken("case-preinstalled.txt", "log 1 result answer=asks\n", "", "step 1 (preinstalled:1): asked=False tapped=1")
    hidden = {"log": {}, "taps": {}, "said": {2: ["Success"]}}
    refused = {**hidden, "said": {2: ["Failure [DELETE_FAILED_INTERNAL_ERROR]"]}}
    for sdk, right, wrong in ((29, hidden, refused), (34, hidden, refused), (35, refused, hidden), (36, refused, hidden)):
        assert not judge_step(2, {"way": "hide-shell", "version": "1"}, "hide-shell", right, sdk), sdk
        assert judge_step(2, {"way": "hide-shell", "version": "1"}, "hide-shell", wrong, sdk), sdk
    assert judge_step(2, {"way": "hide-shell", "version": "none"}, "hide-shell", hidden, 34)
    opened = {"log": {1: ["open answer=opened version=1 record=x"]}, "taps": {1: ["1 1 Install"]}, "said": {}}
    assert not judge_step(1, {"way": "open-named", "version": "1", "op": "allow"}, "open-named:reader", opened, 34)
    assert judge_step(1, {"way": "open-named", "version": "1", "op": "allow"}, "open-named:reader", {**opened, "taps": {}}, 34)
    broken("case-opened.txt", "tap 1 700 1400 Install\n", "", "not opened and confirmed (taps 0)")
    broken("case-opened.txt", "open answer=opened", "open answer=refused", "not opened and confirmed (taps 1)")
    broken("case-system.txt", "log 1 result answer=installed", "log 1 result answer=asks\nlog 1 result answer=installed", "installed=True asked=True")
    broken("case-store-gone.txt", "said 2 Success", "said 2 Failure", "step 2 (gone): adb said ['Failure']")
    assert judge_step(1, {"way": "rename", "version": "1"}, "rename", {"log": {1: ["rename answer=refused"]}, "taps": {}, "said": {}}, 34)
    # The reason is user 0's, as stored; another user's line of the dump never stands for it.
    files = made_up()
    files["case-store.txt"] = files["case-store.txt"].replace("dump installReason=4", 'dump installReason=0\nstored package-restrictions.xml install-reason="4"')
    assert run_made_up(files)[2]["store"]["reason"] == "4"
    assert not judge_step(1, {"way": "rename", "version": "1"}, "rename", {"log": {1: ["rename answer=done record=x"]}, "taps": {}, "said": {}}, 34)
    # 3. The readers' answers.
    broken("case-store.txt", "reader done\n", "", "store: the reader did not answer")
    broken("case-store.txt", "reader source answer=read", "reader source answer=refused", "store: the reader did not answer")
    broken("case-store.txt", "app answer=read version=1", "app answer=read version=2", "the reader read version 2, not 1")
    broken("case-store.txt", f"reader record installer={STORE}", f"reader record installer={READER}", "getInstallerPackageName " + READER)
    broken("case-store.txt", f"dump installerPackageName={STORE}", "dump installerPackageName=null", "the package service holds null")
    broken("case-system.txt", f"privileged source answer=read installing={SYSTEM} initiating={SYSTEM}",
           f"privileged source answer=read installing={SYSTEM} initiating=null", "the readers differ on initiating")
    broken("case-system.txt", "privileged app answer=read version=1 system=false first=1", "privileged app answer=read version=1 system=false first=2",
           "the readers differ on first")
    # 4. The fixtures.
    broken("case-store.txt", f"named package={STORE} answer=read system=false", f"named package={STORE} answer=read system=true", f"{STORE} is system=true")
    broken("case-system.txt", f"named package={SYSTEM} answer=read system=true updated=false enabled=true holds_install=true",
           f"named package={SYSTEM} answer=read system=true updated=false enabled=true holds_install=false", f"{SYSTEM} is system=true holds_install=false")
    broken("case-preinstalled.txt", f"named package={PREINSTALLED} answer=read system=true updated=false enabled=true holds_install=false",
           f"named package={PREINSTALLED} answer=read system=true updated=false enabled=true holds_install=true", "holds_install=true, not true and false")
    broken("case-adb.txt", "installer by=view package=com.google.android.packageinstaller", "installer by=view package=null", "no package installer was found")
    # 5. The dates.
    broken("case-adb.txt", f"first={MADE['adb'] + 3}250", "first=1000", "the first date, 1000, falls in no step")
    # 6. Basic's page, by the rule's meaning, and nothing asked of it in a run without Basic.
    broken("case-system.txt", "page installed-by-phone", "page unknown-source", "system: Basic's page gives unknown-source, not installed-by-phone")
    broken("case-store-then-system.txt", "page updated-by-phone", "page installed-by-phone", "gives installed-by-phone, not updated-by-phone")
    broken("case-system.txt", "page installed-by-phone\n", "", "Basic's page gives nothing")
    broken("case-system.txt", "line by-system", "line by-debugging", "installed by-debugging, not by-system")
    broken("case-system.txt", "line by-system\n", "", "installed by nothing, not by-system")
    broken("case-system.txt", "button 1", "button 0", "the card has no button")
    files = made_up()
    files["run.txt"] = files["run.txt"].replace("basic 0\n", "")
    files["case-system.txt"] = files["case-system.txt"].replace("page installed-by-phone\nline by-system\nbutton 1\n", "")
    assert run_made_up(files)[0] == 0
    assert [PAGES["adb-names-system"](sdk) for sdk in (34, 33, 31, 29)] == ["record-over-adb", "record-refuted", "on-record", "on-record"]
    assert (PAGES["adb-again"](34), PAGES["adb-again"](33), PAGES["system"](29)) == ("over-adb", "unknown-source", "on-record")
    assert set(PAGES) <= {c[0] for c in CASES} and set(PAGES) == set(PAGE_LINES)
    assert (PAGE_LINES["adb-names-system"](34), PAGE_LINES["adb-names-system"](33), PAGE_LINES["system"](29)) == ("by-debugging", "on-record", "on-record")
    screen = '<hierarchy><node text="{}"/></hierarchy>'
    assert page(screen.format("Agent (a.b), part of the phone\u2019s own software, installed this app on 22 Dec 2026. It did")) == "installed-by-phone"
    assert page(screen.format("Agent (a.b), part of the phone's own software, installed the version you have now on 2 Jan. The")) == "updated-by-phone"
    assert page(screen.format("Android gives Agent as this app's installer, but does not say which app ran the install. Phone")) == "on-record"
    assert page(screen.format("Android's record names X as the installer, but the install was run through Android's debugging (adb). A")) == "record-over-adb"
    assert page(screen.format("Android's record names X as the installer, but also shows that X did not run the install.")) == "record-refuted"
    assert page(screen.format("This app was installed through Android's debugging (adb). A computer")) == "over-adb"
    assert page(screen.format("Contains trackers")) is None and page("") is None
    isolated = "Installed by \u2068Install source system app (lab)\u2069 (\u2066a.b\u2069)"
    assert page(screen.format(isolated), LINES) == "by-system" and page(screen.format("Installed by X (lab)"), LINES) is None
    assert page(screen.format("Installed by \u2068Package installer\u2069 (\u2066com.google.android.packageinstaller\u2069)"), LINES) == "by-installer"
    recorded = "Installer on Android's record: \u2068Install source system app (lab)\u2069. Android does not say which app ran the install, as for apps installed before Android 11. A"
    assert page(screen.format(recorded), LINES) == "on-record"
    # The words are the app's own: a change of its strings that this does not follow fails here, not on an emulator.
    root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "android/app/src/main/res/values")
    strings = ""
    for name in ("strings.xml", "strings_untranslated.xml"):
        if os.path.exists(os.path.join(root, name)):
            with open(os.path.join(root, name), encoding="utf-8") as f:
                strings += f.read().replace("\\'", "'")
    for name, said in FINDINGS + [w for w in LINES if not w[0].startswith("by-") or w[0] == "by-debugging"]:
        assert said in strings, f"self-test: no string of Basic's holds {name}'s words: {said!r}"
    # The installer's button, and what is not it.
    node = '<node text="{}" package="{}" clickable="{}" enabled="{}" bounds="[100,200][300,400]"/>'
    ours = "com.google.android.packageinstaller"
    name = f'<node text="{APP_LABEL}" package="{ours}" bounds="[0,0][9,9]"/>'
    assert button(f"<hierarchy>{name}{node.format('Install', ours, 'true', 'true')}</hierarchy>") == "200 300 Install"
    # A screen about another app, or that names the lab's app outside the package installer, is left alone.
    assert button(f"<hierarchy>{node.format('Install', ours, 'true', 'true')}</hierarchy>") is None
    assert button(f"<hierarchy>{name.replace(ours, 'com.example.app')}{node.format('Install', ours, 'true', 'true')}</hierarchy>") is None
    assert button(f'<hierarchy>{name}<node package="{ours}" text="" clickable="true" bounds="[0,0][10,20]">{node.format("UPDATE", ours, "false", "true")}</node></hierarchy>') == "5 10 UPDATE"
    for text, package, clickable, enabled in (("Cancel", ours, "true", "true"), ("Install", "com.example.app", "true", "true"),
                                              ("Install", ours, "false", "true"), ("Install", ours, "true", "false")):
        assert button(f"<hierarchy>{name}{node.format(text, package, clickable, enabled)}</hierarchy>") is None, (text, package, clickable, enabled)
    assert button("") is None
    names = [c[0] for c in CASES]
    assert len(names) == len(set(names))
    # A case that needs the system fixture says so, and the phone gets none of them.
    assert all(c[1] == "system" for c in CASES if re.search("system|preinstalled|hide-shell", c[2])) and CASES[-1][0] == "shell-hidden"
    assert "adb-names-store" in [c[0] for c in cases_for("phone")] and not [c for c in cases_for("phone") if c[1] == "system"]
    two = markdown([{**rows["store"], "android": v} for v in ("11", "12")] + [{**rows["store"], "android": "13", "reason": "0"}])
    assert "| store | 11, 12 | lab:store | lab:store |" in two and "| store | 13 |" in two, two
    print("== lab/install-sources/check.py's self-test passed")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("out", nargs="?")
    parser.add_argument("--cases", choices=["emulator", "phone"])
    parser.add_argument("--button")
    parser.add_argument("--pages", action="store_true")
    parser.add_argument("--page")
    parser.add_argument("--line")
    parser.add_argument("--now")
    parser.add_argument("--markdown", nargs="+")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return 0
    if args.cases:
        for name, need, steps, _ in cases_for(args.cases):
            print(name, need, steps)
        return 0
    if args.pages:
        print("\n".join(PAGES))
        return 0
    if args.page or args.line:
        with open(args.page or args.line, encoding="utf-8", errors="replace") as f:
            found = page(f.read(), LINES if args.line else FINDINGS)
        if found:
            print(found)
        return 0 if found else 1
    if args.now:
        if not os.path.exists(os.path.join(args.now, "now.txt")):
            print("no now.txt in the run's folder", file=sys.stderr)
            return 2
        return check_now(args.now)
    if args.button:
        with open(args.button, encoding="utf-8", errors="replace") as f:
            found = button(f.read())
        if found:
            print(found)
        return 0 if found else 1
    if args.markdown:
        rows = []
        for path in args.markdown:
            with open(path, encoding="utf-8") as f:
                rows += list(csv.DictReader(f, delimiter="\t"))
        print(markdown(rows), end="")
        return 0
    if not args.out or not os.path.exists(os.path.join(args.out, "run.txt")):
        print("no run.txt in the run's folder", file=sys.stderr)
        return 2
    return check(args.out)


if __name__ == "__main__":
    sys.exit(main())
