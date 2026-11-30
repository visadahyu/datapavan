#!/usr/bin/env python3
"""The makers' battery guides of Advanced's setup checklist (W9, part 2): data/battery/steps.tsv.

  scripts/battery-guides.py               the data check (scripts/check.sh data runs it)
  scripts/battery-guides.py --self-test   the check's own test, on broken copies of the data

What it holds the data to (the brief's data check: every step with its source line and licence):
- every row has its eight columns: a maker as Build.MANUFACTURER gives it in lower case, an Android range, its place,
  the network part's string (battery_step_*, which must exist in its English strings with as many places as the row
  fills), the labels, the source, the licence and whether a phone showed it;
- the source is an https page that data/battery/SOURCE lists: for a row under CC BY 4.0, dontkillmyapp.com's own page
  for the maker, the licence its repository's LICENCE names (data/battery/LICENSE and SOURCE's licence-statement say
  so, and NOTICE credits it); for a maker's row, a page on the maker's own site (BatteryGuides.SITES, the list the app
  holds the rows to as well), never dontkillmyapp.com;
- checked is device:MODEL BUILD, unchecked, or confirm:A56 on a Samsung row of Android 15 or later only;
- within a maker and range the steps are numbered 1 to n with no gap, and no two ranges of a maker overlap;
- the makers are those the checklist names (BatteryGuides.NAMES), and the file's own licence line is CC BY 4.0; a
  BatteryGuides.kt whose names or sites this check cannot read is a failure, never a check skipped.
"""
import re
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DATA = ROOT / "data/battery/steps.tsv"
LICENSE = ROOT / "data/battery/LICENSE"
SOURCE = ROOT / "data/battery/SOURCE"
NOTICE = ROOT / "NOTICE"
STRINGS = ROOT / "android/network/src/main/res/values/strings_untranslated.xml"
GUIDES_KT = ROOT / "android/network/src/main/java/org/visadahyu/datapavan/network/setup/BatteryGuides.kt"

DKMA = "https://dontkillmyapp.com/"
API = re.compile(r"(\d{2})-(\d{0,2})")


def strings(text):
    """The network part's battery_step_* strings and their places."""
    found = {}
    for name, body in re.findall(r'<string name="(battery_step_[a-z_]+)">(.*?)</string>', text):
        found[name] = len(re.findall(r"%\d\$s", body))
    return found


def sites(guides_kt):
    """BatteryGuides.SITES: each maker's own hosts, as the app holds a maker's row to them."""
    block = re.search(r"val SITES = mapOf\((.*?)\n    \)", guides_kt, re.S)
    if not block:
        return {}
    return {maker: set(re.findall(r'"([a-z0-9.-]+)"', hosts)) for maker, hosts in re.findall(r'"([a-z]+)" to setOf\(([^)]*)\)', block.group(1))}


def check(data, license_text, notice, strings_text, guides_kt, source_text):
    problems = []
    places = strings(strings_text)
    block = re.search(r"val NAMES = mapOf\((.*?)\n    \)", guides_kt, re.S)
    names = set(re.findall(r'"([a-z]+)" to "', block.group(1))) if block else set()
    maker_sites = sites(guides_kt)
    if not names:
        problems.append("BatteryGuides.kt: no maker's name read from NAMES")
    if not maker_sites:
        problems.append("BatteryGuides.kt: no maker's site read from SITES")
    listed = set(re.findall(r"https://\S+?(?=[,)\s]|$)", source_text))
    if "licence-statement:" not in source_text or "CC BY 4.0" not in source_text:
        problems.append("data/battery/SOURCE has no licence-statement naming CC BY 4.0")
    if not data.startswith("# SPDX-License-Identifier: CC-BY-4.0"):
        problems.append("steps.tsv's first line is not its CC BY 4.0 licence")
    if "Attribution 4.0 International" not in license_text or "dontkillmyapp.com" not in license_text:
        problems.append("data/battery/LICENSE does not name CC BY 4.0 and dontkillmyapp.com")
    if "dontkillmyapp.com" not in notice or "CC BY 4.0" not in notice:
        problems.append("NOTICE does not credit dontkillmyapp.com under CC BY 4.0")
    ranges = {}
    for number, line in enumerate(data.splitlines(), 1):
        if not line.strip() or line.startswith("#"):
            continue
        cells = line.split("\t")
        where = f"steps.tsv:{number}"
        if len(cells) != 8:
            problems.append(f"{where}: {len(cells)} columns, not 8")
            continue
        maker, api, order, string, labels, source, licence, checked = cells
        if maker not in maker_sites:
            problems.append(f"{where}: maker {maker!r} has no site of its own in BatteryGuides.SITES")
        if maker not in names:
            problems.append(f"{where}: maker {maker!r} has no name in BatteryGuides.NAMES")
        match = API.fullmatch(api)
        if not match:
            problems.append(f"{where}: Android range {api!r}")
            continue
        low = int(match.group(1))
        high = int(match.group(2)) if match.group(2) else 99
        if low < 29 or high < low:
            problems.append(f"{where}: Android range {api!r} out of Advanced's (29 and later)")
        if not order.isdigit():
            problems.append(f"{where}: place {order!r}")
            continue
        if string not in places:
            problems.append(f"{where}: {string} is not one of the network part's battery_step_* strings")
        else:
            filled = 0 if labels == "-" else len(labels.split("|"))
            if filled != places[string]:
                problems.append(f"{where}: {string} takes {places[string]} labels, the row fills {filled}")
            if labels != "-" and any(not part.strip() for label in labels.split("|") for part in label.split(" > ")):
                problems.append(f"{where}: an empty label")
        if not source.startswith("https://"):
            problems.append(f"{where}: no https source")
        elif source not in listed:
            problems.append(f"{where}: the source {source} is not one data/battery/SOURCE lists")
        if licence == "CC-BY-4.0":
            if source != DKMA + maker:
                problems.append(f"{where}: a CC BY 4.0 row's source must be {DKMA + maker}, not {source}")
        elif licence == "maker":
            host = source.split("/")[2] if source.count("/") >= 2 else ""
            if host not in maker_sites.get(maker, ()):
                problems.append(f"{where}: a maker's row's source {host!r} is not {maker}'s own site")
        else:
            problems.append(f"{where}: licence {licence!r}, not maker or CC-BY-4.0")
        if checked.startswith("device:"):
            if len(checked) <= len("device:"):
                problems.append(f"{where}: device: names no phone")
        elif checked == "confirm:A56":
            if maker != "samsung" or low < 35:
                problems.append(f"{where}: confirm:A56 is for Samsung's rows of Android 15 and later")
        elif checked != "unchecked":
            problems.append(f"{where}: checked {checked!r}")
        ranges.setdefault((maker, low, high), []).append(int(order))
    for (maker, low, high), orders in ranges.items():
        if sorted(orders) != list(range(1, len(orders) + 1)):
            problems.append(f"{maker} {low}-{high}: steps {sorted(orders)}, not 1 to {len(orders)}")
    by_maker = {}
    for maker, low, high in ranges:
        by_maker.setdefault(maker, []).append((low, high))
    for maker, spans in by_maker.items():
        spans.sort()
        for (a_low, a_high), (b_low, b_high) in zip(spans, spans[1:]):
            if b_low <= a_high:
                problems.append(f"{maker}: ranges {a_low}-{a_high} and {b_low}-{b_high} overlap")
    return problems, sum(len(o) for o in ranges.values()), len(by_maker)


def run(data=None, guides_kt=None, source=None):
    problems, steps, makers = check(
        data if data is not None else DATA.read_text(encoding="utf-8"),
        LICENSE.read_text(encoding="utf-8"),
        NOTICE.read_text(encoding="utf-8"),
        STRINGS.read_text(encoding="utf-8"),
        guides_kt if guides_kt is not None else GUIDES_KT.read_text(encoding="utf-8"),
        source if source is not None else SOURCE.read_text(encoding="utf-8"),
    )
    return problems, steps, makers


def self_test():
    good = DATA.read_text(encoding="utf-8")
    problems, _, _ = run(good)
    assert not problems, problems
    listed = "https://www.samsung.com/us/support/answer/ANS00088422/"
    row = f"samsung\t30-34\t1\tbattery_step_open\tBattery\t{listed}\tmaker\tunchecked"
    header = "# SPDX-License-Identifier: CC-BY-4.0\n"
    problems, _, _ = run(header + row + "\n")
    assert not problems, problems
    broken = {
        "no source": row.replace(listed, "-"),
        "another site": row.replace("www.samsung.com", "example.com"),
        "a page SOURCE does not list": row.replace("ANS00088422", "ANS00000000"),
        "a maker's licence on dontkillmyapp": row.replace(listed, "https://dontkillmyapp.com/samsung"),
        "dontkillmyapp's licence on a maker's page": row.replace("\tmaker\t", "\tCC-BY-4.0\t"),
        "no licence": row.replace("\tmaker\t", "\t-\t"),
        "a guessed string": row.replace("battery_step_open", "battery_step_guess"),
        "too many labels": row.replace("\tBattery\t", "\tBattery|More\t"),
        "a step missing": row.replace("\t1\t", "\t2\t"),
        "an A56 row below 15": row.replace("unchecked", "confirm:A56"),
        "seven columns": row.rsplit("\t", 1)[0],
    }
    for why, line in broken.items():
        problems, _, _ = run(header + line + "\n")
        assert problems, f"the check let {why} through"
    overlap = header + row + "\n" + row.replace("30-34", "33-") + "\n"
    assert any("overlap" in p for p in run(overlap)[0]), "the check let overlapping ranges through"
    # The app's lists unreadable: a failure, never the makers' check skipped.
    kt = GUIDES_KT.read_text(encoding="utf-8")
    assert run(header + row + "\n", guides_kt=kt.replace("val NAMES = mapOf(", "val NAMES = listOf("))[0], "the check passed with no names"
    assert run(header + row + "\n", guides_kt=kt.replace("val SITES = mapOf(", "val SITES = listOf("))[0], "the check passed with no sites"
    assert run(header + row + "\n", source=SOURCE.read_text(encoding="utf-8").replace("licence-statement:", "licence:"))[0], \
        "the check passed with no licence statement in SOURCE"
    print("battery guides: self-test passed")


def main():
    if sys.argv[1:] == ["--self-test"]:
        self_test()
        return 0
    if sys.argv[1:]:
        print(__doc__, file=sys.stderr)
        return 2
    problems, steps, makers = run()
    for problem in problems:
        print(problem, file=sys.stderr)
    print(f"battery guides: {makers} makers, {steps} steps, {len(problems)} problems")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
