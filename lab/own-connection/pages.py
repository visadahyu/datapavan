#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Checks what a run of BH7's lab read from the screen (lab/own-connection/run.sh, the visits' plan): that "Now" says of the lab's apps
what the engine stated of them, in the words of its strings; that under "Keep nothing on this phone" it says nothing of before the screen
came on; and that the card "Push messages and battery" says in both editions what the lab's fixture declares (DESIGN §13.3, BH7).

    lab/own-connection/pages.py DIR              the run's pages/ checked against its kept.txt; the verdicts printed
    lab/own-connection/pages.py --apps           the lab's apps whose rows are read, one per line
    lab/own-connection/pages.py --at DUMP TEXT   where the element of that text stands in a dump, "X Y", or nothing
    lab/own-connection/pages.py --id DUMP ID     the same for the element of that resource-id
    lab/own-connection/pages.py --self-test      a made-up run passes, and each expectation, broken once, fails by its own name

pages/ holds a folder for each reading, its uiautomator dumps one screen on from the other: now-APP, clear-APP (under the profile, right
after the screen came on again), later-APP (twelve minutes after that), audit-advanced and audit-basic; zone.txt, the device's offset from
UTC; and screen-on.txt, when the screen came on, in seconds since 1970.

    said      an app that the engine stated at its last reading is stated on its row: for as long, to within three minutes, with the
              rhythm and whose it is; and one it did not state is not
    noted     whether the app's notification could show is said as the engine has it; a foreground service is said of the apps that ran one
              and may not show notifications (Android 13 and later); and "while you were not using the app" only where neither is
    meaning   every row with a statement says what such a connection can be, once, and no other does
    cleared   under the profile nothing is stated right after the screen came on, and twelve minutes later no more than since then
    push      the fixture that declares the components of UnifiedPush, Huawei, Amazon and Xiaomi is said to be built for these and no
              other, in both editions; that its battery use is unrestricted, as the run made it; and Basic says that it cannot see more

Exit: 0 passes, 1 fails, 2 the pages were not read whole.
"""
import pathlib
import re
import sys
import tempfile
import xml.etree.ElementTree as ET
from xml.sax.saxutils import quoteattr

APPS = ("fgs", "player", "heart", "returns", "pool", "syncs")  # Whose rows are read; under the profile the first two.
PROFILE = ("fgs", "player")
LAB = "org.visadahyu.lab.connfixture"
CLEAN = dict.fromkeys(map(ord, "\u2066\u2067\u2068\u2069\u200e\u200f")) | {0x202F: " ", 0xA0: " "}
KEPT = re.compile(r"Kept a connection open for (?:(\d+) h )?(\d+) min while (you were not using the app|the app was not on your screen), "
                  r"until (\d{1,2}):(\d\d)(?: ([AP])M)?\.")
NOTED = "Its notification could show in that time."
RHYTHMS = (("a", re.compile(r"A little data passed about every (\d+) (seconds?|min)\.")),
           ("s+", re.compile(r"The server sent a little data about every (\d+) (seconds?|min)\. The app sent data now and then\.")),
           ("s-", re.compile(r"The server sent a little data about every (\d+) (seconds?|min)\. The app sent nothing back\.")))
UNEVEN = "A little data passed at uneven times, and the server began some of it."
SERVICE = "In that time the app ran a foreground service. It is not allowed to show notifications."
MEANING = "Messengers, push services you chose, players, calls, maps and open web pages can do this."
BUILT = "Built for push services that you choose (UnifiedPush), Huawei's push service, Amazon's push service, Xiaomi's push service."
BATTERY = "\"Unrestricted battery use\" is on for this app:"
END = "What this view cannot see"  # The heading of the last thing in "Now".
OWN = {"advanced": "Datapavan looks for such connections and shows them in \"Now\", but it can miss some.", "basic": "Datapavan Basic cannot see such connections."}


class NotWhole(Exception):
    """The pages do not hold what the check needs."""


def elements(path):
    try:
        return ET.parse(path).getroot().iter("node")
    except ET.ParseError as e:
        raise NotWhole(f"{path} is no dump: {e}") from e


def nodes(path):
    for node in elements(path):
        text = (node.get("text") or node.get("content-desc") or "").translate(CLEAN)
        if text:
            yield text, node.get("bounds") or ""


def joined(folder):
    """The lines of one reading: each dump begins with lines that the last ended with."""
    dumps = [[text for text, _ in nodes(path)] for path in sorted(folder.glob("*.xml"))]
    if not dumps:
        raise NotWhole(f"no dump in {folder.name}")
    lines = []
    for new in dumps:
        shared = next((k for k in range(min(len(lines), len(new)), 0, -1) if lines[-k:] == new[:k]), 0)
        # The bars of the system stand in every dump: without a line in common, what stood between is missing.
        if lines and not shared and not set(lines) & set(new):
            raise NotWhole(f"{folder.name}: two dumps share no line")
        lines += [line for line in new if line not in lines] if not shared else new[shared:]
    return lines


def view(folder):
    """The lines of "Now" for one app: whole only where it shows its end, which the screen that asks for the lock's code does not."""
    lines = joined(folder)
    if END not in lines:
        raise NotWhole(f"{folder.name}: \"Now\" was not read to its end; the last line is {lines[-1]!r}" if lines else f"{folder.name}: the screen is empty")
    return lines


def middle(bounds):
    n = list(map(int, re.findall(r"\d+", bounds)))
    return ((n[0] + n[2]) // 2, (n[1] + n[3]) // 2) if len(n) == 4 and n[3] - n[1] > 20 else None


def at(path, wanted):
    return next((where for text, bounds in nodes(path) if text == wanted and (where := middle(bounds))), None)


def tagged(path, wanted):
    return next((where for node in elements(path) if node.get("resource-id") == wanted and (where := middle(node.get("bounds") or ""))), None)


def statement(lines):
    """The statement of a row, or None; more than one, as of two destinations, gives the longest."""
    found = []
    for i, line in enumerate(lines):
        if not (m := KEPT.fullmatch(line)):
            continue
        hour = int(m[4]) % 12 + (12 if m[6] == "P" else 0) if m[6] else int(m[4])
        said = {"minutes": 60 * int(m[1] or 0) + int(m[2]), "until": 60 * hour + int(m[5]), "unused": m[3].startswith("you"), "noted": False, "by": None, "every": 0}
        for line in lines[i + 1:i + 6]:
            if KEPT.fullmatch(line):
                break
            said["noted"] |= line == NOTED
            said["service"] = said.get("service", False) or line == SERVICE
            said["bytes"] = said.get("bytes", False) or bool(re.fullmatch(r"In that time: \S+ \S+ sent, \S+ \S+ received\.", line))
            if line == UNEVEN:
                said["by"] = "-"
            for by, pattern in RHYTHMS:
                if r := pattern.fullmatch(line):
                    said |= {"by": by, "every": int(r[1]) * (60 if r[2] == "min" else 1)}
        found.append(said)
    longest = max(found, key=lambda said: said["minutes"], default=None)
    # "Now" is read anew each second: a row that said "16 min" in one dump says "17 min" in the next, and joined() leaves out the lines under it that
    # did not change (run 52027631048). One that began in the same minute is the same statement, and has them.
    for other in found:
        if other is not longest and abs((longest["until"] - other["until"]) % 1_440 - (longest["minutes"] - other["minutes"])) <= 1:
            longest = {**other, **{name: longest[name] for name in ("minutes", "until", "unused")},
                       **{name: longest.get(name, False) or other.get(name, False) for name in ("noted", "service", "bytes")},
                       **({"by": longest["by"], "every": longest["every"]} if longest["by"] else {})}
    return longest


class Run:
    def __init__(self, folder):
        self.pages = folder / "pages"
        info = {w[0]: w[1:] for w in (line.split() for line in (folder / "run.txt").read_text().splitlines()) if w}
        self.uids = {w[1]: int(w[2]) for w in (line.split() for line in (folder / "run.txt").read_text().splitlines()) if w[:1] == ["uid"]}
        self.sdk = int(info["sdk"][0])
        self.roles = {w[0]: w for w in (line.split() for line in (folder / "roles.txt").read_text().splitlines()) if w}
        lines = [line.split() for line in (folder / "kept.txt").read_text().splitlines()]
        reads = [w for w in lines if w[0] == "kept-read"]
        if not reads:
            raise NotWhole("the engine stated nothing: no reading in kept.txt")
        boot, wall = int(reads[-1][1]), int(reads[-1][2])
        zone = re.fullmatch(r"([+-])(\d\d)(\d\d)", self.text("zone.txt"))
        if not zone:
            raise NotWhole("the device's time zone is not known")
        self.offset = (60 * int(zone[2]) + int(zone[3])) * (-1 if zone[1] == "-" else 1)
        self.stated = {}
        for w in lines:
            if w[0] == "kept" and int(w[1]) == boot:
                begun, until, seconds = map(int, w[5:8])
                one = {"until": self.minute(until + wall - boot), "seconds": seconds, "every": 0 if w[10] == "-" else int(w[10]), "noted": w[15] == "1",
                       "by": {"-": "-", "a": "a", "s": "s+" if w[16] == "1" else "s-"}[w[11]]}
                if seconds > self.stated.get(int(w[2]), {"seconds": 0})["seconds"]:
                    self.stated[int(w[2])] = one

    def minute(self, seconds):
        return (seconds // 60 + self.offset) % 1_440

    def text(self, name):
        path = self.pages / name
        if not path.is_file():
            raise NotWhole(f"pages/{name} is missing")
        return path.read_text().strip()


def row_faults(run, app, lines):
    """What is wrong in the row of [app], by the name of what is broken."""
    faults, engine, page = [], run.stated.get(run.uids[app]), statement(lines)
    meanings = sum(line.startswith(MEANING) for line in lines)
    if meanings != (page is not None):
        faults.append(("meaning", f"what such a connection can be is said {meanings} times"))
    if (engine is None) != (page is None):
        return [*faults, ("said", "the row states a connection, and the engine did not" if engine is None else "the engine stated a connection, and the row does not")]
    if engine is None:
        return faults
    later = (page["until"] - engine["until"]) % 1_440
    if later > 30 or abs(page["minutes"] - engine["seconds"] / 60 - later) > 3:
        faults.append(("said", f"{page['minutes']} min until {page['until']}, and the engine had {engine['seconds'] // 60} min until {engine['until']}"))
    if page["by"] != engine["by"] or abs(page["every"] - engine["every"]) > max(2, 0.05 * engine["every"], 30 if engine["every"] >= 180 else 0):
        faults.append(("said", f"the rhythm {page['by']} {page['every']} s, and the engine had {engine['by']} {engine['every']} s"))
    if not page.get("bytes"):
        faults.append(("said", "no bytes are said"))
    if page["noted"] != engine["noted"]:
        faults.append(("noted", f"that the notification could show is {'said' if page['noted'] else 'not said'}, and the engine had it {'so' if engine['noted'] else 'not so'}"))
    role = run.roles[app]
    service = role[1] == "fgs" and run.sdk >= 33 and "notify" not in role[2:4]
    if page["unused"] == (engine["noted"] or service):
        faults.append(("noted", f"\"while you were not using the app\" is {'said' if page['unused'] else 'not said'}"))
    if not engine["noted"] and page.get("service", False) != service:
        faults.append(("noted", f"a foreground service is {'said' if page.get('service') else 'not said'}"))
    return faults


def check(folder):
    run, faults, told = Run(folder), [], []
    for app in APPS:
        found = row_faults(run, app, view(run.pages / f"now-{app}"))
        faults += [(name, f"{app}: {what}") for name, what in found]
        told.append(f"{app}: {'stated' if run.uids[app] in run.stated else 'not stated'} by the engine")
    on = run.minute(int(run.text("screen-on.txt")))
    for app in PROFILE:
        if statement(view(run.pages / f"clear-{app}")):
            faults.append(("cleared", f"{app}: a connection is stated right after the clear"))
        page = statement(view(run.pages / f"later-{app}"))
        if page is None:
            faults.append(("cleared", f"{app}: nothing is stated twelve minutes after the clear"))
        elif page["minutes"] < 10 or page["minutes"] > (page["until"] - on) % 1_440:
            faults.append(("cleared", f"{app}: {page['minutes']} min are stated until {page['until']}, and the screen came on at {on}"))
    for edition in OWN:
        lines = joined(run.pages / f"audit-{edition}")
        for wanted in ("Push messages and battery", BUILT, OWN[edition], BATTERY):
            if not any(line.startswith(wanted) for line in lines):
                faults.append(("push", f"{edition}: the page does not say: {wanted}"))
        faults += [("push", f"{edition}: the page says too: {other}") for key, other in OWN.items() if key != edition and other in lines]
    return faults, told


def main(folder):
    try:
        faults, told = check(folder)
    except (NotWhole, OSError, KeyError, ValueError, IndexError) as e:
        print(f"missing: the pages: {type(e).__name__}: {e}")
        return 2
    for name in ("said", "noted", "meaning", "cleared", "push"):
        broken = [what for of, what in faults if of == name]
        print("\n".join(f"FAIL pages {name}: {what}" for what in broken) if broken else f"ok   pages {name}")
    print("     pages: " + "; ".join(told))
    return 1 if faults else 0


# --- The self-test ----------------------------------------------------------------------------------------------------


def dump(path, lines):
    path.parent.mkdir(parents=True, exist_ok=True)
    text = "".join(f'<node text={quoteattr(line)} bounds="[0,{100 * i}][900,{100 * i + 90}]" />' for i, line in enumerate(lines))
    path.write_text(f"<?xml version='1.0' encoding='UTF-8'?><hierarchy rotation=\"0\">{text}</hierarchy>", encoding="utf-8")


def made_up(folder):
    """A run whose pages say what the engine stated: at 12:00 by UTC, 14:00 on the device, whose clock is of 12 hours."""
    noon = 1_797_940_800
    apps = {name: 10_200 + i for i, name in enumerate(APPS)}
    (folder / "run.txt").write_text("plan visits\nsdk 35\n" + "".join(f"uid {name} {uid}\n" for name, uid in apps.items()))
    (folder / "roles.txt").write_text("fgs fgs - notify do=ws\nplayer fgs - notify do=ws\nheart fgs - - do=ws\nreturns fgs - - do=ws\npool fgs - - do=pool\nsyncs fgs - - do=syncs\n")
    kept = [f"kept-read 100 {noon - 9_900}", f"kept 100 {apps['pool']} 443 pool.bh7.invalid 0 90 700 1 9 30 a 0 1 1 0 1", f"kept-read 10000 {noon}"]
    for name, begun, seconds, lines, every, by, noted, answered in (
            ("fgs", 6_000, 3_900, 9, 31, "a", 1, 1), ("player", 7_000, 2_980, 1, 60, "a", 1, 1), ("heart", 7_000, 2_960, 1, 45, "s", 0, 1), ("returns", 9_000, 970, 1, 55, "a", 0, 1)):
        kept.append(f"kept 10000 {apps[name]} 443 {name}.bh7.invalid {begun} 9980 {seconds} {lines} 40 {every} {by} 0 900 800 {noted} {answered}")
    (folder / "kept.txt").write_text("\n".join(kept) + "\n")
    pages = folder / "pages"
    said = {
        "fgs": ["Kept a connection open for 1 h 6 min while the app was not on your screen, until 2:01\u202fPM.",
                "It used 9 connections for this.", "A little data passed about every \u206831 seconds\u2069.", "In that time: 3.4 kB sent, 2.9 kB received.", NOTED],
        "player": ["Kept a connection open for 51 min while the app was not on your screen, until 2:01 PM.",
                   "A little data passed about every 60 seconds.", "In that time: 1.4 kB sent, 4.0 MB received.", NOTED],
        "heart": ["Kept a connection open for 50 min while the app was not on your screen, until 2:01 PM.", "The server sent a little data about every 45 seconds. The app sent data now and then.",
                  "In that time: 1.4 kB sent, 900 B received.", SERVICE],
        "returns": ["Kept a connection open for 17 min while the app was not on your screen, until 2:01 PM.", "A little data passed about every 55 seconds.",
                    "In that time: 1.4 kB sent, 900 B received.", SERVICE],
        "pool": [], "syncs": []}
    for name, lines in said.items():
        whole = ["Now", f"Connection fixture, {name}", f"{LAB}.{name}", f"{name}.bh7.invalid", "Sent 5 kB and received 6 kB.", *lines, *([MEANING + " More."] if lines else []), "What this view cannot see"]
        dump(pages / f"now-{name}/00.xml", whole[:5])
        dump(pages / f"now-{name}/01.xml", whole[3:])
    for name in PROFILE:
        dump(pages / f"clear-{name}/00.xml", ["Now", f"{name}.bh7.invalid", "What this view cannot see"])
        dump(pages / f"later-{name}/00.xml", ["Now", "Kept a connection open for 11 min while the app was not on your screen, until 2:17 PM.", NOTED, "What this view cannot see"])
    (pages / "zone.txt").write_text("+0200\n")
    (pages / "screen-on.txt").write_text(f"{noon + 5 * 60 + 20}\n")
    for edition, own in OWN.items():
        dump(pages / f"audit-{edition}/00.xml", ["Network", "Push messages and battery", BUILT, "A push service keeps one connection open.", own, BATTERY + " Android does not hold back its network."])


def self_test():
    def edit(name, change):
        def broken(folder):
            for path in sorted((folder / "pages" / name).glob("*.xml")):
                lines = [text for text, _ in nodes(path)]
                dump(path, change(lines))
        return broken

    swap = lambda old, new: lambda lines: [line.replace(old, new) for line in lines]
    drop = lambda start: lambda lines: [line for line in lines if not line.startswith(start)]
    cases = [
        ("said", edit("now-fgs", swap("1 h 6 min", "1 h 12 min"))), ("said", edit("now-fgs", swap("1 h 6 min", "2 h 6 min"))), ("said", edit("now-player", swap("60 seconds", "70 seconds"))),
        ("said", edit("now-heart", swap("sent data now and then", "sent nothing back"))), ("said", edit("now-returns", drop(("Kept", MEANING)))), ("said", edit("now-returns", drop("In that time: "))),
        ("said", edit("now-pool", lambda lines: [*lines, "Kept a connection open for 12 min while you were not using the app, until 2:00 PM.", MEANING])),
        ("noted", edit("now-heart", swap(SERVICE, NOTED))), ("noted", edit("now-fgs", drop(NOTED))), ("noted", edit("now-fgs", swap("the app was not on your screen", "you were not using the app"))),
        ("noted", edit("now-heart", drop(SERVICE))), ("noted", edit("now-heart", swap("the app was not on your screen", "you were not using the app"))),
        ("meaning", edit("now-fgs", drop(MEANING))), ("meaning", edit("now-syncs", lambda lines: [*lines, MEANING])),
        ("cleared", edit("clear-fgs", lambda lines: [*lines, "Kept a connection open for 1 h 6 min while you were not using the app, until 2:05 PM."])),
        ("cleared", edit("later-player", swap("11 min", "13 min"))), ("cleared", edit("later-player", swap("11 min", "9 min"))), ("cleared", edit("later-fgs", drop("Kept"))),
        ("push", edit("audit-basic", swap("Amazon's push service, ", ""))), ("push", edit("audit-advanced", drop(BATTERY))), ("push", edit("audit-basic", lambda lines: [*lines, OWN["advanced"]])),
        ("push", edit("audit-basic", drop(OWN["basic"]))),
    ]
    with tempfile.TemporaryDirectory() as made:
        whole = pathlib.Path(made, "whole")
        whole.mkdir()
        made_up(whole)
        assert check(whole)[0] == [], check(whole)[0]
        assert main(whole) == 0
        for i, (name, broken) in enumerate(cases):
            folder = pathlib.Path(made, str(i))
            folder.mkdir()
            made_up(folder)
            broken(folder)
            found = {of for of, _ in check(folder)[0]}
            assert found == {name}, f"case {i}, {name}: {check(folder)[0]}"
        # The minute passed between two dumps of a row: the second says one more, and the lines that did not change stand once in the reading. What
        # neither says is missed all the same, and so is what a statement of another beginning would have to say itself.
        def minute_passed(folder, end="2:02"):
            folder.mkdir()
            made_up(folder)
            path = folder / "pages/now-returns/01.xml"
            lines = [text for text, _ in nodes(path)]
            dump(path.with_name("02.xml"), ["Sent 6 kB and received 7 kB."] + [line.replace("17 min", "18 min").replace("2:01 PM", f"{end} PM") for line in lines])
            return {of for of, _ in check(folder)[0]}
        assert minute_passed(pathlib.Path(made, "minute")) == set(), check(pathlib.Path(made, "minute"))[0]
        assert "17 min" in " ".join(view(pathlib.Path(made, "minute/pages/now-returns"))) and "18 min" in " ".join(view(pathlib.Path(made, "minute/pages/now-returns")))
        assert statement([line for line in view(pathlib.Path(made, "minute/pages/now-returns")) if not line.startswith("A little")])["by"] is None
        assert "said" in minute_passed(pathlib.Path(made, "minute-other"), end="2:09")
        # On Android 12 no permission stands between a service and its notification: nothing is said of the service.
        old = pathlib.Path(made, "old")
        old.mkdir()
        made_up(old)
        (old / "run.txt").write_text((old / "run.txt").read_text().replace("sdk 35", "sdk 31"))
        assert {of for of, _ in check(old)[0]} == {"noted"}
        for gone in ("zone.txt", "screen-on.txt", "now-fgs/00.xml"):
            folder = pathlib.Path(made, "gone-" + gone.replace("/", "-"))
            folder.mkdir()
            made_up(folder)
            path = folder / "pages" / gone
            path.unlink()
            for other in path.parent.glob("*.xml"):
                other.unlink()
            assert main(folder) == 2, gone
        # The screen that asks for the lock's code states nothing, and is not "Now": such a reading is not judged.
        folder = pathlib.Path(made, "locked")
        folder.mkdir()
        made_up(folder)
        dump(folder / "pages/clear-fgs/00.xml", ["Set a code", "Code", "Save"])
        assert main(folder) == 2
        tags = pathlib.Path(made, "tags.xml")
        tags.write_text('<hierarchy><node resource-id="lock-code" text="" bounds="[0,100][900,190]" /><node resource-id="lock-open" bounds="[0,200][900,210]" /></hierarchy>')
        assert (tagged(tags, "lock-code"), tagged(tags, "lock-open"), tagged(tags, "lock")) == ((450, 145), None, None)
        assert at(whole / "pages/audit-basic/00.xml", "Network") == (450, 45) and at(whole / "pages/audit-basic/00.xml", "Networ") is None
    print("== lab/own-connection/pages.py's self-test passed")


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    elif sys.argv[1:] == ["--apps"]:
        print("\n".join(APPS))
    elif len(sys.argv) == 4 and sys.argv[1] == "--at":
        print(*(at(sys.argv[2], sys.argv[3]) or ()))
    elif len(sys.argv) == 4 and sys.argv[1] == "--id":
        print(*(tagged(sys.argv[2], sys.argv[3]) or ()))
    elif len(sys.argv) == 2 and not sys.argv[1].startswith("-"):
        sys.exit(main(pathlib.Path(sys.argv[1])))
    else:
        sys.exit(__doc__)
