#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The watcher of the ops (ADR 0059's later step): the cases of lab/ops-watch/run.sh, and the check of a run.

    lab/ops-watch/check.py --cases SDK      the cases run.sh brings about, one a line: name, step, what is set before it
    lab/ops-watch/check.py OUT              checks the run in OUT, writes rows.tsv and summary.txt
    lab/ops-watch/check.py --markdown ROWS  a run's rows.tsv as a table for the record
    lab/ops-watch/check.py --self-test

The question: on Android 10, where the audit cannot read another app's special access, is an app with no permission told
that it changed? Two apps play it: the watcher (app/, no permission, no service) and the other app, whose access changes.
Every case has a witness beside the watcher: the shell's own reading of each op before and after it (appops get). So "it was
told nothing" is said only where something did change, and "it was told" only of a change that was there.

What is judged (EXPECTED holds the names; --self-test breaks each one at least once, and fails if one is left unbroken):

On both versions
  whole       the run ended, and each of its cases has its file and its log, from mark to mark;
  brought     each case a version needs did what it is called: the shell's modes went from what the case says to what it says.
              A case marked "try" that did not is told, and is not a failure: it was not measured;
On Android 10, the question
  plain       the watcher asks for no permission, targets Datapavan's API level, and Android registered it for each of the four ops;
  told        each change is told once, with the op's and the package's name;
  only        nothing is told of an op that did not change, whether it was set again, the app was updated, or nothing was done;
  missed      an uninstall, an install after it, and what changed while the watcher had no process are told neither then nor later;
  alive       a case ends in the process it began in; where the process was ended it was gone while the change was made, and the
              next one finds in its own storage that there was one before it;
  proven      each silence of a live watcher stands between two callbacks to the same process;
  behind      every callback came while no screen of the watcher was in front;
  modeless    the watcher's read of another app's mode is refused, after a callback and when asked; its own op it reads as it is;
  guided      the page of Android's opened from the watcher: a change there is told before the user is back, and no change is not;
  dated       the first install's time changes with a reinstall, which nothing else tells, and not with an update;
On Android 11, the control
  unwatched   the app registered no watcher and none of its lines is a callback's: there it reads the ops, as the audit does;
  agrees      its read of each op of each lab app is what the shell reads: so on Android 10 it is Android that refuses.

The rest is told as facts: what a registration takes, the process's memory, its processor time in a minute of nothing, how
many callbacks named apps that are not the lab's.

Exit status: 0 when all of it holds, 3 when something does not, 2 when files are missing.
"""
import argparse
import collections
import copy
import pathlib
import re
import sys
import tempfile

ROLES = {"peer": "org.visadahyu.lab.opwatch.peer", "own": "org.visadahyu.lab.opswatch", "store": "org.visadahyu.lab.installsource.store"}
NAMES = {package: role for role, package in ROLES.items()}
OVERLAY, USAGE, INSTALL, VPN = "SYSTEM_ALERT_WINDOW", "GET_USAGE_STATS", "REQUEST_INSTALL_PACKAGES", "ACTIVATE_VPN"
OPS = (OVERLAY, USAGE, INSTALL, VPN)
TARGET = 37

EXPECTED = {
    29: ("whole", "brought", "plain", "told", "only", "missed", "alive", "proven", "behind", "modeless", "guided", "dated"),
    30: ("whole", "brought", "unwatched", "agrees"),
}

# name; run.sh's step; what is set before it; the modes the shell must read before and after ("|" between modes that serve as
# well); what the watcher is told: "each" change, or "nothing"; who needs the case: "all", "10" (Android 11's Settings may differ:
# tried there), or "try" on both; what it is.
Case = collections.namedtuple("Case", "name step before change tells need what")


def appops_cases():
    cases = []
    for op, word, off in ((OVERLAY, "overlay", "default"), (USAGE, "usage", "default"), (INSTALL, "install-apps", "default"), (VPN, "vpn", "ignore")):
        cases += [
            Case(f"{word}-allowed", f"set:{op}:allow", f"peer.{op}={off}", f"peer.{op}={off}>allow", "each", "all", "allowed over adb (appops set)"),
            Case(f"{word}-again", f"set:{op}:allow", f"peer.{op}=allow", f"peer.{op}=allow>allow", "nothing", "all", "allowed again, as it was"),
            Case(f"{word}-back", f"set:{op}:{off}", f"peer.{op}=allow", f"peer.{op}=allow>{off}", "each", "all", "set back over adb"),
        ]
    return cases


CASES = [
    Case("own-allowed", "own:allow", f"own.{USAGE}=default", f"own.{USAGE}=default>allow", "each", "all", "the canary: the watcher's own usage access allowed"),
    *appops_cases(),
    Case("uid-allowed", "uid:allow", f"peer.{OVERLAY}=default", f"peer.{OVERLAY}=default>allow", "each", "try", "allowed for the app's UID (appops set --uid)"),
    Case("uid-back", "uid:default", "-", f"peer.{OVERLAY}=allow>default", "each", "try", "set back for the UID"),
    Case("overlay-on", f"switch:{OVERLAY}", f"peer.{OVERLAY}=default", f"peer.{OVERLAY}=default>allow", "each", "10", "display over other apps switched on in Settings"),
    Case("overlay-off", f"switch:{OVERLAY}", f"peer.{OVERLAY}=allow", f"peer.{OVERLAY}=allow>deny|ignore", "each", "10", "switched off in Settings"),
    Case("usage-on", f"switch:{USAGE}", f"peer.{USAGE}=default", f"peer.{USAGE}=default>allow", "each", "10", "usage access switched on in Settings"),
    Case("usage-off", f"switch:{USAGE}", f"peer.{USAGE}=allow", f"peer.{USAGE}=allow>deny|ignore", "each", "10", "switched off in Settings"),
    Case("install-apps-on", f"switch:{INSTALL}", f"peer.{INSTALL}=default", f"peer.{INSTALL}=default>allow", "each", "10", "install unknown apps switched on in Settings"),
    Case("install-apps-off", f"switch:{INSTALL}", f"peer.{INSTALL}=allow", f"peer.{INSTALL}=allow>deny|ignore", "each", "10", "switched off in Settings"),
    Case("guided-change", "guided:change", f"peer.{USAGE}=default", f"peer.{USAGE}=default>allow", "each", "10", "the watcher opens Android's page of the app, the user switches it on and comes back"),
    Case("guided-nothing", "guided:nothing", f"peer.{USAGE}=allow", f"peer.{USAGE}=allow>allow", "nothing", "10", "the same, and the user changes nothing"),
    Case("vpn-consent", "consent", f"peer.{VPN}=ignore", f"peer.{VPN}=ignore>allow", "each", "10", "Android's question whether the app may be a VPN, answered OK"),
    Case("vpn-forgotten", "forget", f"peer.{VPN}=allow", f"peer.{VPN}=allow>ignore|deny|default", "each", "try", "the VPN app forgotten in Settings"),
    Case("install-asked", "ask-install", "-", f"store.{INSTALL}=default>deny|ignore", "each", "try", "an app not allowed to install apps opens an APK; nobody answers"),
    Case("reset", "reset", f"peer.{OVERLAY}=allow,peer.{INSTALL}=allow", f"peer.{OVERLAY}=allow>default,peer.{INSTALL}=allow>default", "each", "10", "Reset app preferences in Settings"),
    Case("own-again", "own:allow", f"own.{USAGE}=default", f"own.{USAGE}=default>allow", "each", "all", "the canary again"),
    Case("updated", "update", f"peer.{OVERLAY}=allow", f"peer.{OVERLAY}=allow>allow", "nothing", "all", "the app updated in place, its access kept"),
    Case("uninstalled", "uninstall", f"peer.{OVERLAY}=allow,peer.{USAGE}=allow", f"peer.{OVERLAY}=allow>absent,peer.{USAGE}=allow>absent", "nothing", "all", "the app uninstalled, its access gone with it"),
    Case("installed", "install", "-", f"peer.{OVERLAY}=absent>default,peer.{USAGE}=absent>default", "nothing", "all", "the app installed again"),
    Case("installed-then", f"set:{OVERLAY}:allow", "-", f"peer.{OVERLAY}=default>allow", "each", "all", "a change after the reinstall"),
    Case("quiet", "quiet", "-", f"peer.{OVERLAY}=allow>allow", "nothing", "all", "a minute in which nothing is done"),
    Case("quiet-then", f"set:{OVERLAY}:default", "-", f"peer.{OVERLAY}=allow>default", "each", "all", "a change after that minute"),
    Case("killed", "killed", f"peer.{OVERLAY}=default", f"peer.{OVERLAY}=default>allow", "nothing", "all", "changed while the watcher's process was gone, as Android ends one it needs the memory of; then the watcher opened"),
    Case("killed-then", f"set:{OVERLAY}:default", "-", f"peer.{OVERLAY}=allow>default", "each", "all", "a change after the watcher was opened again"),
    Case("restarted", "reboot", f"peer.{USAGE}=allow,peer.{OVERLAY}=default", f"peer.{USAGE}=allow>allow,peer.{OVERLAY}=default>allow", "nothing", "all", "the phone restarted, a change made after it, then the watcher opened"),
    Case("restarted-then", f"set:{OVERLAY}:default", "-", f"peer.{OVERLAY}=allow>default", "each", "all", "a change after the watcher was opened again"),
]
BY_NAME = {case.name: case for case in CASES}
# The cases whose step ends the watcher's process, and those that change nothing by what the watcher must show for it.
ENDED = ("killed", "restarted")
# The four whose install dates are compared.
DATED = ("own-again", "updated", "uninstalled", "installed")


def changes(case):
    """The case's changes: (role, op) to (modes before, modes after)."""
    out = {}
    for part in case.change.split(","):
        where, modes = part.split("=")
        role, op = where.split(".")
        before, after = modes.split(">")
        out[role, op] = (before.split("|"), after.split("|"))
    return out


def shell_mode(op, said):
    """The mode `appops get PACKAGE OP` says, its lines joined by "|": the UID's, which comes before the package's, the package's,
    or the op's default where nothing is stored; "absent" where the package is not installed; "unread" otherwise."""
    lines = [line.strip() for line in said.split("|")]
    for prefix in ("Uid mode: ", ""):
        for line in lines:
            found = re.match(re.escape(prefix + op) + r": ([a-z]+)", line)
            if found:
                return found.group(1)
    if any(re.search(r"No UID for|Unknown package|Failed to find", line) for line in lines):
        return "absent"
    for line in lines:
        found = re.match(r"Default mode: ([a-z]+)", line)
        if found:
            return found.group(1)
    return "unread"


def words(line):
    return dict(part.split("=", 1) for part in line.split() if "=" in part)


class Run:
    """A run's files, read."""

    def __init__(self, out):
        self.facts, self.costs, self.cases, self.missing = {}, {}, {}, []
        text = (out / "run.txt").read_text(encoding="utf-8")
        for line in text.splitlines():
            key, _, value = line.partition(" ")
            self.facts.setdefault(key, value)
        self.sdk = int(self.facts.get("sdk", "0"))
        self.start = (out / "start.log").read_text(encoding="utf-8").splitlines()
        for case in CASES:
            try:
                file = (out / "cases" / f"{case.name}.txt").read_text(encoding="utf-8").splitlines()
                log = (out / "cases" / f"{case.name}.log").read_text(encoding="utf-8").splitlines()
            except FileNotFoundError:
                self.missing.append(case.name)
                continue
            self.cases[case.name] = Result(case, file, log)


class Result:
    """One case, as its file and its log hold it."""

    def __init__(self, case, file, log):
        self.case, self.modes, self.pid, self.adj = case, {"before": {}, "after": {}}, {}, {}
        self.did, self.why, self.gone, self.cost, self.ended = False, "", None, {}, False
        for line in file:
            key, _, rest = line.partition(" ")
            if key == "mode":
                when, role, op, *said = rest.split(" ", 3)
                self.modes[when][role, op] = shell_mode(op, said[0] if said else "")
            elif key == "pid":
                when, pid, *adj = rest.split()
                self.pid[when], self.adj[when] = pid, adj[0] if adj else ""
            elif key == "did":
                answer, _, self.why = rest.partition(" ")
                self.did = answer == "yes"
            elif key == "gone":
                self.gone = rest
            elif key == "cost":
                self.cost = words(rest)
            elif key == "end":
                self.ended = True
        self.log = log
        begin, end = (f"mark case={case.name} at={when}" for when in ("begin", "end"))
        self.marked = begin in log and end in log and log.index(begin) < log.index(end)
        self.inside = log[log.index(begin) + 1:log.index(end)] if self.marked else []

    def lines(self, word, inside=False):
        return [words(line) for line in (self.inside if inside else self.log) if line.split(" ", 1)[0] == word]

    def heard(self):
        """What the watcher was told of the lab's apps during the case: (role, op) for each callback."""
        return [(NAMES[line["pkg"]], short(line["op"])) for line in self.lines("heard", inside=True) if line["pkg"] in NAMES]

    def changed(self):
        """What changed, by the shell: an op read before and after, with another mode. An app that came or went is not one."""
        out = set()
        for key, before in self.modes["before"].items():
            after = self.modes["after"].get(key, "unread")
            if before != after and not {before, after} & {"absent", "unread"}:
                out.add(key)
        return out

    def brought(self):
        """Why the case did not do what it is called, or None."""
        if not self.did:
            return self.why or "its step did not end"
        for key, (before, after) in changes(self.case).items():
            was, now = self.modes["before"].get(key, "unread"), self.modes["after"].get(key, "unread")
            if was not in before or now not in after:
                return f"{key[0]}'s {key[1]} went from {was} to {now}, not from {'|'.join(before)} to {'|'.join(after)}"
        return None


def short(op):
    return op.removeprefix("android:").upper()


def needed(case, sdk):
    return case.need == "all" or (case.need == "10" and sdk == 29)


def check(run):
    """What does not hold, as (expectation, words); what was tried and not measured."""
    wrong, untried = [], []

    def say(name, text):
        assert name in EXPECTED[run.sdk], name
        wrong.append((name, text))

    if run.sdk not in EXPECTED:
        return [("whole", f"the run is of API level {run.sdk}, not 29 or 30")], untried
    for name in run.missing:
        say("whole", f"{name}: no file or no log")
    if "ended" not in run.facts:
        say("whole", "the run did not end")
    done = {}
    for name, result in run.cases.items():
        if not result.ended or not result.marked:
            say("whole", f"{name}: its file or its log stops short")
            continue
        why = result.brought()
        if why is None:
            done[name] = result
        elif needed(result.case, run.sdk):
            say("brought", f"{name}: {why}")
        else:
            untried.append(f"{name}: {why}")
    (check_ten if run.sdk == 29 else check_eleven)(run, done, say)
    return wrong, untried


def check_ten(run, done, say):
    everything = [line for log in (run.start, *(r.log for r in run.cases.values())) for line in log]
    processes = {w["pid"]: w for w in (words(x) for x in everything if x.startswith("process "))}
    registered = collections.defaultdict(set)
    for w in (words(x) for x in everything if x.startswith("registered ")):
        registered[w["pid"]].add(short(w["op"]))
    if not processes:
        say("plain", "the watcher never said that it runs")
    for pid, process in processes.items():
        if process["permissions"] != "0" or process["target"] != str(TARGET) or process["watches"] != "true":
            say("plain", f"process {pid}: permissions {process['permissions']}, target {process['target']}, watches {process['watches']}")
        if registered[pid] != set(OPS):
            say("plain", f"process {pid}: registered for {', '.join(sorted(registered[pid])) or 'nothing'}")
    for name, result in done.items():
        case, heard, changed = result.case, collections.Counter(result.heard()), result.changed()
        if case.tells == "each":
            for role, op in sorted(changed):
                if heard[role, op] != 1:
                    say("told", f"{name}: {role}'s {op} changed and was told {heard[role, op]} times")
        for role, op in sorted(set(heard) - (changed if case.tells == "each" else set())):
            if (role, op) in changed or "absent" in (result.modes["before"].get((role, op)), result.modes["after"].get((role, op))):
                say("missed", f"{name}: {role}'s {op} was told, where a change was expected to go untold")
            else:
                say("only", f"{name}: {role}'s {op} was told and did not change")
        for line in result.lines("heard", inside=True):
            if line["front"] != "false":
                say("behind", f"{name}: a callback came with the watcher in front")
        if name in ENDED:
            new = processes.get(result.pid.get("after"), {})
            if result.gone != "none":
                say("alive", f"{name}: the watcher's process was there while the change was made ({result.gone})")
            elif result.pid["after"] == result.pid["before"] or new.get("last_pid") != result.pid["before"]:
                say("alive", f"{name}: the process after it ({result.pid['after']}) does not know the one before ({result.pid['before']})")
        elif result.pid.get("before") in (None, "none") or result.pid["before"] != result.pid.get("after"):
            say("alive", f"{name}: it began in process {result.pid.get('before')} and ended in {result.pid.get('after')}")
    order = [case.name for case in CASES if case.name in done]
    for i, name in enumerate(order):
        if done[name].case.tells != "nothing" or name in ENDED:
            continue
        pid = done[name].pid["before"]
        sides = [any(done[other].heard() and done[other].pid["before"] == pid and other not in ENDED for other in part) for part in (order[:i], order[i + 1:])]
        if not all(sides):
            say("proven", f"{name}: nothing was told {'before' if not sides[0] else 'after'} it to the process {pid}, so its silence says nothing")
    for name, result in done.items():
        for line in result.lines("read"):
            role, op = NAMES.get(line["pkg"]), short(line["op"])
            if role is None:
                continue
            if role != "own":
                if line["mode"] not in ("refused:SecurityException", "absent"):
                    say("modeless", f"{name}: {role}'s {op} was read as {line['mode']}")
            elif line["why"] == "asked" and (role, op) in result.modes["after"] and line["mode"] != result.modes["after"][role, op]:
                say("modeless", f"{name}: the watcher reads its own {op} as {line['mode']}, the shell as {result.modes['after'][role, op]}")
        if not any(line["why"] == "asked" and NAMES.get(line["pkg"]) == "own" for line in result.lines("read")):
            say("modeless", f"{name}: the watcher read nothing when asked")
    for name in ("guided-change", "guided-nothing"):
        if name not in done:
            continue
        order = [x.split(" ", 1)[0] if not x.startswith("front ") else "front-" + words(x)["now"] for x in done[name].inside]
        order = order[order.index("opened"):] if "opened" in order else []
        back = len(order) - 1 - order[::-1].index("front-yes") if "front-yes" in order else -1
        away = order.index("front-no") if "front-no" in order else len(order)
        if not away < back:
            say("guided", f"{name}: the watcher was not left for Android's page and come back to")
        elif name == "guided-change" and "heard" not in order[away:back]:
            say("guided", f"{name}: the change was not told before the user was back")
    dates = {}
    for name in DATED:
        if name in done:
            dates[name] = next(((w["first"], w["updated"]) for w in done[name].lines("installed") if NAMES.get(w["pkg"]) == "peer"), (None, None))
    if len(dates) == 4:
        old, updated, gone, new = (dates[n] for n in DATED)
        if None in (old[0], updated[0], new[0]) or updated[0] != old[0] or updated[1] == old[1] or gone[0] != "absent" or new[0] in (old[0], "absent"):
            say("dated", f"first install and update: {old} before, {updated} after the update, {gone} once uninstalled, {new} after the install")


def check_eleven(run, done, say):
    everything = [line for log in (run.start, *(r.log for r in run.cases.values())) for line in log]
    processes = [words(x) for x in everything if x.startswith("process ")]
    if not processes or any(p["watches"] != "false" or p["permissions"] != "0" for p in processes):
        say("unwatched", "the control's app does not say that it has no permission and watches nothing")
    if any(x.split(" ", 1)[0] in ("registered", "refused", "heard") for x in everything):
        say("unwatched", "the control holds a watcher's line")
    for name, result in done.items():
        read = {(NAMES[w["pkg"]], short(w["op"])): w["mode"] for w in result.lines("read") if w["why"] == "asked" and w["pkg"] in NAMES}
        for key, mode in result.modes["after"].items():
            if read.get(key, "nothing") != mode:
                say("agrees", f"{name}: {key[0]}'s {key[1]} is {mode} to the shell, {read.get(key, 'nothing')} to the app")


def asking(name, sdk):
    """The cases that ask for an expectation, so that one no case asked is not said to hold."""
    return [case.name for case in CASES if {
        "brought": needed(case, sdk),
        "told": case.tells == "each",
        "behind": case.tells == "each",
        "only": case.tells == "nothing" and case.name not in (*ENDED, "uninstalled", "installed"),
        "missed": case.name in (*ENDED, "uninstalled", "installed"),
        "proven": case.tells == "nothing" and case.name not in ENDED,
        "guided": case.name.startswith("guided-"),
        "dated": case.name in DATED,
    }.get(name, True)]


def verdict(name, sdk, done, broken):
    """What a run says of one expectation: that it holds only of the cases that were brought about."""
    if broken:
        return "DOES NOT HOLD"
    cases = asking(name, sdk)
    ran = sum(case in done for case in cases)
    if ran == 0 or (name == "dated" and ran < len(cases)):
        return f"NOT ASKED ({ran} of its {len(cases)} cases brought about)"
    return "holds" if ran == len(cases) else f"holds in {ran} of its {len(cases)} cases, the others not brought about"


def rows(run):
    out = []
    for name, result in run.cases.items():
        why = result.brought()
        spec = changes(result.case)
        shown = sorted(set(spec) | result.changed(), key=lambda key: (list(ROLES).index(key[0]), OPS.index(key[1])))
        modes = "; ".join(f"{role} {op}: {result.modes['before'].get((role, op), 'unread')} to {result.modes['after'].get((role, op), 'unread')}" for role, op in shown)
        told = "; ".join(f"{role} {op}" for role, op in result.heard()) or "nothing"
        out.append((name, result.case.what, modes, "not brought about" if why else told if run.sdk == 29 else "not watched"))
    return out


def facts(run):
    """What the run tells that nothing fails on."""
    out = []
    everything = [line for log in (run.start, *(r.log for r in run.cases.values())) for line in log]
    if run.sdk == 29:
        took = [int(words(x)["us"]) for x in everything if x.startswith("registered ")]
        if took:
            out.append(f"registering for one op took {min(took)} to {max(took)} microseconds ({len(took)} registrations)")
        heard = [words(x)["pkg"] for x in everything if x.startswith("heard ")]
        out.append(f"callbacks kept: {len(heard)}, of which {sum(p not in NAMES for p in heard)} named apps that are not the lab's")
        adj = sorted({int(r.adj["before"]) for r in run.cases.values() if r.adj.get("before", "").isdigit() and r.heard()})
        if adj:
            out.append(f"where something was told, Android's score of the watcher's process (oom_score_adj) was {', '.join(map(str, adj))}; from 700 on it is one the user left, with no service")
    cost = run.cases["quiet"].cost if "quiet" in run.cases else {}
    if cost:
        out.append(f"in {cost.get('seconds')} s with nothing done: {cost.get('ticks')} ticks of processor time (100 a second), {cost.get('pss_kb')} kB of memory (PSS)")
    out.append("not measured: a maker's Settings, how long a real phone keeps the process of an app the user left, the battery")
    return out


def report(out):
    try:
        run = Run(out)
    except FileNotFoundError as error:
        print(f"no such run: {error}", file=sys.stderr)
        return 2
    wrong, untried = check(run)
    table = rows(run)
    done = {name for name, result in run.cases.items() if result.ended and result.marked and result.brought() is None}
    (out / "rows.tsv").write_text("".join("\t".join(row) + "\n" for row in table), encoding="utf-8")
    lines = [f"Android {run.facts.get('android', '?')} (API {run.sdk}), {run.facts.get('fingerprint', '?')}, commit {run.facts.get('commit', '?')}"]
    for name in EXPECTED.get(run.sdk, ()):
        broken = [text for n, text in wrong if n == name]
        lines += [f"{name}: {verdict(name, run.sdk, done, broken)}", *(f"  {text}" for text in broken)]
    if run.sdk not in EXPECTED:
        lines += [text for _, text in wrong]
    lines += [f"not measured: {text}" for text in untried] + [f"fact: {text}" for text in facts(run)]
    lines += [f"case {name}: {modes}; told: {told}" for name, _, modes, told in table]
    text = "\n".join(lines) + "\n"
    (out / "summary.txt").write_text(text, encoding="utf-8")
    print(text, end="")
    return 3 if wrong else 0


def markdown(path):
    print("| Case | What was done | The shell's modes | The watcher was told |\n|---|---|---|---|")
    for line in path.read_text(encoding="utf-8").splitlines():
        print("| " + " | ".join(line.split("\t")) + " |")


# --- The self-test: a made-up run that holds, and each expectation broken in it. ---

class Made:
    """A run made up from CASES as Android would leave it, kept as data so that a test can break one thing."""

    def __init__(self, sdk):
        self.sdk, self.run = sdk, {"sdk": str(sdk), "android": "10" if sdk == 29 else "11", "fingerprint": "made-up", "commit": "0" * 40, "ended": "yes"}
        self.pid, self.n, self.first, self.updated = 4000, 0, 100, 100
        self.start = self.process(0)
        self.cases = {}
        state = {("peer", OVERLAY): "default", ("peer", USAGE): "default", ("peer", INSTALL): "default", ("peer", VPN): "ignore",
                 ("own", USAGE): "default", ("store", INSTALL): "default"}
        for case in CASES:
            self.add(case, state)

    def process(self, last):
        lines = [f"process pid={self.pid} sdk={self.sdk} target={TARGET} permissions=0 watches={'true' if self.sdk == 29 else 'false'} at=5 boot=1 last_pid={last} last_at=1 last_boot=1"]
        if self.sdk == 29:
            lines += [f"registered op=android:{op.lower()} us=200 pid={self.pid}" for op in OPS]
        return lines + [f"ready pid={self.pid}"]

    def add(self, case, state):
        if case.before != "-":
            for part in case.before.split(","):
                where, mode = part.split("=")
                state[tuple(where.split("."))] = mode
        before = dict(state)
        for key, (_, after) in changes(case).items():
            state[key] = after[0]
        if case.name == "reset":
            state.update({("own", USAGE): "default", ("store", INSTALL): "default"})
        if case.name in ("uninstalled", "installed"):
            state.update({("peer", op): "absent" if case.name == "uninstalled" else "ignore" if op == VPN else "default" for op in OPS})
        if case.name == "updated":
            self.updated += 1
        if case.name == "installed":
            self.first = self.updated = 900
        old, log = self.pid, [f"mark case={case.name} at=begin"]
        if case.name in ENDED:
            self.pid += 100
            log += self.process(old)
        if case.step.startswith("guided"):
            log += [f"opened case={case.name} at=1", f"front now=yes at=2 pid={self.pid}", f"front now=no at=3 pid={self.pid}"]
        told = [k for k in state if before[k] != state[k] and case.tells == "each"] if self.sdk == 29 else []
        for role, op in told:
            self.n += 1
            log.append(f"heard n={self.n} op=android:{op.lower()} pkg={ROLES[role]} at=4 front=false pid={self.pid}")
            log.append(f"read why=heard-{self.n} op=android:{op.lower()} pkg={ROLES[role]} mode={state[role, op] if role == 'own' else 'refused:SecurityException'}")
        if case.step.startswith("guided"):
            log.append(f"front now=yes at=9 pid={self.pid}")
        log.append(f"mark case={case.name} at=end")
        for role, op in state:
            seen = state[role, op] if self.sdk != 29 or role == "own" or state[role, op] == "absent" else "refused:SecurityException"
            log.append(f"read why=asked op=android:{op.lower()} pkg={ROLES[role]} mode={seen}")
        here = state["peer", OVERLAY] != "absent"
        log.append(f"installed pkg={ROLES['peer']} first={self.first if here else 'absent'} updated={self.updated if here else 'absent'}")
        log.append(f"done case={case.name} act=read")

        def said(op, mode):
            return f"Error: No UID for {ROLES['peer']} in user 0" if mode == "absent" else f"{op}: {mode}; time=+1s ago"

        file = [f"case {case.name}", f"pid before {old} 700", *(f"mode before {role} {op} {said(op, mode)}|" for (role, op), mode in before.items()), "did yes"]
        if case.name in ENDED:
            file.append("gone none")
        if case.name == "quiet":
            file.append("cost seconds=60 ticks=1 pss_kb=20000")
        file += [*(f"mode after {role} {op} {said(op, mode)}|" for (role, op), mode in state.items()), f"pid after {self.pid} 700", "end"]
        self.cases[case.name] = [file, log]

    def write(self, out):
        (out / "cases").mkdir(parents=True)
        (out / "run.txt").write_text("".join(f"{k} {v}\n" for k, v in self.run.items()), encoding="utf-8")
        (out / "start.log").write_text("\n".join(self.start) + "\n", encoding="utf-8")
        for name, (file, log) in self.cases.items():
            (out / "cases" / f"{name}.txt").write_text("\n".join(file) + "\n", encoding="utf-8")
            (out / "cases" / f"{name}.log").write_text("\n".join(log) + "\n", encoding="utf-8")


def drop(lines, start):
    kept = [line for line in lines if not line.startswith(start)]
    assert kept != lines, f"nothing starts with {start!r}"
    lines[:] = kept


def swap(lines, old, new):
    changed = [line.replace(old, new) for line in lines]
    assert changed != lines, f"nothing holds {old!r}"
    lines[:] = changed


def insert(lines, before, line):
    lines.insert(lines.index(before), line)


HEARD = f"heard n=99 op=android:{OVERLAY.lower()} pkg={ROLES['peer']} at=4 front=false pid="


def breaks(sdk):
    """(expectation, words its failure must hold, what breaks it)."""
    file, log = 0, 1

    def told_in(name, pid=None):
        def act(made):
            here = next(words(x)["pid"] for x in made.cases[name][log] if x.startswith("process ")) if pid else "4000"
            insert(made.cases[name][log], f"mark case={name} at=end", HEARD + here)
        return act

    both = [
        ("whole", "no file or no log", lambda m: m.cases.pop("quiet")),
        ("whole", "the run did not end", lambda m: m.run.pop("ended")),
        ("whole", "stops short", lambda m: drop(m.cases["reset"][file], "end")),
        ("whole", "stops short", lambda m: drop(m.cases["reset"][log], "mark case=reset at=end")),
        ("brought", "went from allow to allow", lambda m: swap(m.cases["overlay-allowed"][file], "SYSTEM_ALERT_WINDOW: default", "SYSTEM_ALERT_WINDOW: allow")),
        ("brought", "went from default to default", lambda m: swap(m.cases["killed"][file], "SYSTEM_ALERT_WINDOW: allow", "SYSTEM_ALERT_WINDOW: default")),
        ("brought", "went from unread to allow", lambda m: drop(m.cases["usage-allowed"][file], f"mode before peer {USAGE}")),
        ("brought", "adb refused", lambda m: swap(m.cases["updated"][file], "did yes", "did no adb refused")),
        ("brought", "its step did not end", lambda m: drop(m.cases["updated"][file], "did yes")),
    ]
    ten = [
        ("brought", "overlay-on: no switch", lambda m: swap(m.cases["overlay-on"][file], "did yes", "did no no switch")),
        ("plain", "permissions 1", lambda m: swap(m.start, "permissions=0", "permissions=1")),
        ("plain", "target 29", lambda m: swap(m.start, f"target={TARGET}", "target=29")),
        ("plain", "watches false", lambda m: swap(m.start, "watches=true", "watches=false")),
        ("plain", "registered for ACTIVATE_VPN, GET_USAGE_STATS, SYSTEM_ALERT_WINDOW", lambda m: drop(m.start, "registered op=android:request_install_packages")),
        ("plain", "never said", lambda m: [drop(x, "process ") for x in (m.start, m.cases["killed"][log], m.cases["restarted"][log])]),
        ("told", "vpn-consent: peer's ACTIVATE_VPN changed and was told 0 times", lambda m: drop(m.cases["vpn-consent"][log], "heard ")),
        ("told", "told 2 times", told_in("overlay-allowed")),
        ("told", "usage-on: peer's GET_USAGE_STATS changed and was told 0 times", lambda m: swap(m.cases["usage-on"][log], "heard n=", "heard-not n=")),
        ("told", "reset: store's REQUEST_INSTALL_PACKAGES changed and was told 0 times", lambda m: drop_told(m.cases["reset"][log], "store")),
        # Told of the right op for the wrong app: untold for the one, and told of nothing for the other.
        ("told", "own-allowed: own's GET_USAGE_STATS changed and was told 0 times", lambda m: swap(m.cases["own-allowed"][log], ROLES["own"], ROLES["peer"])),
        ("only", "overlay-again: peer's SYSTEM_ALERT_WINDOW was told and did not change", told_in("overlay-again")),
        ("only", "updated: peer's", told_in("updated")),
        ("only", "quiet: peer's", told_in("quiet")),
        ("only", "vpn-allowed: peer's SYSTEM_ALERT_WINDOW", told_in("vpn-allowed")),
        ("missed", "uninstalled: peer's", told_in("uninstalled")),
        ("missed", "installed: peer's", told_in("installed")),
        ("missed", "killed: peer's", told_in("killed", True)),
        ("missed", "restarted: peer's", told_in("restarted", True)),
        ("alive", "began in process 4000 and ended in 4001", lambda m: swap(m.cases["quiet"][file], "pid after 4000", "pid after 4001")),
        ("alive", "began in process none", lambda m: swap(m.cases["quiet"][file], "pid before 4000 700", "pid before none")),
        ("alive", "was there while the change was made", lambda m: swap(m.cases["killed"][file], "gone none", "gone 4000 900")),
        ("alive", "was there while the change was made", lambda m: drop(m.cases["restarted"][file], "gone")),
        ("alive", "does not know the one before", lambda m: swap(m.cases["killed"][log], "last_pid=4000", "last_pid=0")),
        ("alive", "does not know the one before", lambda m: swap(m.cases["restarted"][file], "pid after 4200", "pid after 4100")),
        # The silences of the first process, with every callback after them taken away, and those before.
        ("proven", "quiet: nothing was told after it", lambda m: drop(m.cases["quiet-then"][log], "heard ")),
        ("proven", "overlay-again: nothing was told before it", lambda m: [drop(m.cases[n][log], "heard ") for n in ("own-allowed", "overlay-allowed")]),
        ("behind", "with the watcher in front", lambda m: swap(m.cases["overlay-on"][log], "front=false", "front=true")),
        ("modeless", "peer's SYSTEM_ALERT_WINDOW was read as allow", lambda m: swap(m.cases["overlay-on"][log], "mode=refused:SecurityException", "mode=allow")),
        ("modeless", "reads its own GET_USAGE_STATS as default, the shell as allow", lambda m: swap(m.cases["own-allowed"][log], "mode=allow", "mode=default")),
        ("modeless", "read nothing when asked", lambda m: drop(m.cases["quiet"][log], "read why=asked")),
        ("guided", "not told before the user was back", lambda m: late(m.cases["guided-change"][log])),
        ("guided", "guided-nothing: the watcher was not left", lambda m: drop(m.cases["guided-nothing"][log], "front now=no")),
        ("guided", "guided-change: the watcher was not left", lambda m: drop(m.cases["guided-change"][log], "front now=yes at=9")),
        ("guided", "guided-change: the watcher was not left", lambda m: drop(m.cases["guided-change"][log], "opened")),
        ("dated", "after the install", lambda m: swap(m.cases["installed"][log], "first=900", "first=100")),
        ("dated", "after the update", lambda m: swap(m.cases["updated"][log], "first=100", "first=101")),
        ("dated", "after the update", lambda m: swap(m.cases["updated"][log], "updated=101", "updated=100")),
    ]
    eleven = [
        ("unwatched", "watches nothing", lambda m: swap(m.start, "watches=false", "watches=true")),
        ("unwatched", "watches nothing", lambda m: swap(m.start, "permissions=0", "permissions=2")),
        ("unwatched", "a watcher's line", lambda m: m.start.append("registered op=android:activate_vpn us=1 pid=4000")),
        ("agrees", "peer's SYSTEM_ALERT_WINDOW is allow to the shell, default to the app", lambda m: swap(m.cases["overlay-allowed"][log], "mode=allow", "mode=default")),
        ("agrees", "nothing to the app", lambda m: drop(m.cases["quiet"][log], "read why=asked")),
    ]
    return both + (ten if sdk == 29 else eleven)


def drop_told(lines, role):
    gone = [line for line in lines if line.startswith("heard ") and f"pkg={ROLES[role]} " in line]
    assert gone
    lines[:] = [line for line in lines if line not in gone]


def late(lines):
    """The callback after the user's return."""
    heard = next(line for line in lines if line.startswith("heard "))
    lines.remove(heard)
    insert(lines, "mark case=guided-change at=end", heard)


def self_test():
    failed = []

    def judged(made):
        with tempfile.TemporaryDirectory() as folder:
            out = pathlib.Path(folder) / "run"
            made.write(out)
            return check(Run(out))

    for sdk in EXPECTED:
        whole = Made(sdk)
        wrong, untried = judged(copy.deepcopy(whole))
        if wrong or untried:
            failed.append(f"API {sdk}: the made-up run does not hold: {wrong} {untried}")
        broken = set()
        for name, text, act in breaks(sdk):
            made = copy.deepcopy(whole)
            act(made)
            found = [t for n, t in judged(made)[0] if n == name]
            if not any(text in t for t in found):
                failed.append(f"API {sdk}: {name}: broken ({text!r}) and not found: {found}")
            broken.add(name)
        if broken != set(EXPECTED[sdk]):
            failed.append(f"API {sdk}: no test breaks {sorted(set(EXPECTED[sdk]) - broken)}")
        # A case that is only tried, and Android 11's Settings: told, and no failure.
        for name in [case.name for case in CASES if not needed(case, sdk)]:
            made = copy.deepcopy(whole)
            swap(made.cases[name][0], "did yes", "did no nothing to tap")
            wrong, untried = judged(made)
            if untried != [f"{name}: nothing to tap"] or [w for w in wrong if w[0] == "brought"]:
                failed.append(f"API {sdk}: {name} not brought about: {wrong} {untried}")
        # A tried case that was brought about is held to the same rule.
        if sdk == 29:
            made = copy.deepcopy(whole)
            drop(made.cases["install-asked"][1], "heard ")
            if not any(n == "told" and t.startswith("install-asked: ") for n, t in judged(made)[0]):
                failed.append("install-asked: a change that was not told passed")
    # What is said of an expectation whose cases did not run, or not all of them.
    every = {case.name for case in CASES}
    for name, done, said in (
        ("guided", every, "holds"),
        ("guided", every - {"guided-change", "guided-nothing"}, "NOT ASKED (0 of its 2 cases brought about)"),
        ("dated", every - {"updated"}, "NOT ASKED (3 of its 4 cases brought about)"),
        ("missed", {"own-allowed"}, "NOT ASKED (0 of its 4 cases brought about)"),
        ("missed", every - {"killed"}, "holds in 3 of its 4 cases, the others not brought about"),
    ):
        if verdict(name, 29, done, []) != said:
            failed.append(f"{name}: said {verdict(name, 29, done, [])!r}, not {said!r}")
    if verdict("told", 29, every, ["one"]) != "DOES NOT HOLD":
        failed.append("told: broken and not said so")
    other = Made(29)
    other.run["sdk"] = "31"
    if not judged(other)[0]:
        failed.append("a run of another version passed")
    # The shell's words, as Android 10 and 11 write them.
    for op, said, mode in (
        (OVERLAY, "SYSTEM_ALERT_WINDOW: allow; time=+3m0s1ms ago|", "allow"),
        (OVERLAY, "SYSTEM_ALERT_WINDOW: deny|", "deny"),
        (OVERLAY, "Uid mode: SYSTEM_ALERT_WINDOW: allow|SYSTEM_ALERT_WINDOW: default|", "allow"),
        (OVERLAY, "SYSTEM_ALERT_WINDOW: ignore|Uid mode: SYSTEM_ALERT_WINDOW: allow|", "allow"),
        (VPN, "No operations.|Default mode: ignore|", "ignore"),
        (USAGE, "Error: No UID for org.example in user 0|", "absent"),
        (USAGE, "GET_USAGE_STATS_OTHER: allow|", "unread"),
        (USAGE, "", "unread"),
    ):
        if shell_mode(op, said) != mode:
            failed.append(f"{said!r} is read as {shell_mode(op, said)}, not {mode}")
    names = [case.name for case in CASES]
    if len(set(names)) != len(names) or any(not re.fullmatch(r"[a-z-]+", n) for n in names):
        failed.append("the cases' names are not each its own, or do not serve as files")
    for text in failed:
        print(f"self-test: {text}", file=sys.stderr)
    if failed:
        return 1
    print(f"ok: {len(CASES)} cases; " + "; ".join(f"API {sdk}: {len(breaks(sdk))} faults found, each of {len(EXPECTED[sdk])} expectations broken" for sdk in EXPECTED))
    return 0


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--cases", metavar="SDK", type=int)
    parser.add_argument("--markdown", metavar="ROWS", type=pathlib.Path)
    parser.add_argument("--self-test", action="store_true")
    parser.add_argument("out", nargs="?", type=pathlib.Path)
    args = parser.parse_args()
    if args.self_test:
        return self_test()
    if args.cases:
        if args.cases not in EXPECTED:
            print(f"no cases for API level {args.cases}: 29 (the question) and 30 (the control)", file=sys.stderr)
            return 2
        for case in CASES:
            print(case.name, case.step, case.before)
        return 0
    if args.markdown:
        markdown(args.markdown)
        return 0
    if not args.out:
        parser.error("a run's folder, --cases, --markdown or --self-test")
    return report(args.out)


if __name__ == "__main__":
    sys.exit(main())
