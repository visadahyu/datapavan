#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Reads the network part's view "Now", or an app's history, from one uiautomator dump, for the emulator checks
(scripts/verify-activity.sh, verify-chain.sh; ADR 0046, decision 6): what the screen says of one app,
found by its package name, which each row shows under the app's label.

    python3 -I scripts/now-screen.py DUMP.xml [DUMP.xml...] PACKAGE
    python3 -I scripts/now-screen.py --more-at DUMP.xml [DUMP.xml...] PACKAGE

--more-at prints the bounds, "LEFT TOP RIGHT BOTTOM", of the button for the rest of PACKAGE's places in the last dump,
whatever count its words give, or nothing where that dump shows no such button in the app's row: the count can grow
while a check waits to tap it (gate2's CI run 50034320316: "Show 1 more place" became "Show 2 more places"). The dumps
before the last are of the same list scrolled down to it, read with it as one, so that the button is told as the app's
where the app's label has left the screen above it (CI run 50055542414, Android 12: the tool's row ran past a screen,
and the one dump that showed its button showed no package); dumps that share no line say nothing, and `gap N` goes to
stderr.

PACKAGE `-` reads the whole screen as one row, as for an app's history. Several dumps, as of a screen and
then of it scrolled, are read as one, in order.

Prints, one a line: `row` or `no-row`; `now STATE` (its words); for each state with traffic,
`bytes STATE SENT RECEIVED` in bytes (STATE one of background, notification, in-use, none, not-yet); `why
TEXT` for each reason bytes have no state; `through-tool`, `tool` (the chain's tool), `tool-unchained` (another tool),
`tool-left-out` (some of a tool's connections no longer shown) and `tool-live-only` (a tool's place shown there only,
for its window; the proxy record's unit D) where the row says so; `place NAME` for
each destination shown; `more-places TEXT` where the row shows only its first places and offers the rest behind a
button, TEXT the button's words; `gap N...` first when a dump repeats no line of the ones before it (N its number,
from 1; the list may have moved past lines that no dump showed); `state STATE` for each entry of a history; `off APPS
BYTES` for the line on the window while the screen was off, `off 0 0` where it says that no app sent, or none in the
background that was seen, with `off-unnamed BYTES` after it where it says how much was sent with no app's name; and `texts` with every text of the screen, joined by ` | `. Sizes are read
as Android writes them in English (SI units: 1 kB = 1,000 bytes); the isolates around them are dropped.
"""
import os
import re
import sys
import xml.etree.ElementTree as ET

UNITS = {"B": 1, "kB": 1_000, "MB": 1_000_000, "GB": 1_000_000_000}
SIZE = r"([0-9][0-9.,]*) (B|kB|MB|GB)"
STATES = {
    "while you were not using it": "background",
    "while its notification could show": "notification",
    "while you were using it": "in-use",
    "with no state": "none",
    "state not known yet": "not-yet",
}
ISOLATES = dict.fromkeys(map(ord, "⁦⁧⁨⁩"))


def size(number, unit):
    return round(float(number.replace(",", "")) * UNITS[unit])


def texts(path):
    root = ET.parse(path).getroot()
    found = []
    for node in root.iter("node"):
        for attribute in ("text", "content-desc"):
            value = (node.get(attribute) or "").translate(ISOLATES)
            if value:
                found.append(value)
    return found


# The button for a row's other places, whatever its count (NowScreen's FIRST_PLACES).
MORE = re.compile(r"^Show [0-9]+ more places?$")


def nodes_with_bounds(path):
    """Each text as texts() reads them, in the same order, with its node's bounds as four numbers."""
    root = ET.parse(path).getroot()
    found = []
    for node in root.iter("node"):
        numbers = re.findall(r"[0-9]+", node.get("bounds") or "")
        for attribute in ("text", "content-desc"):
            value = (node.get(attribute) or "").translate(ISOLATES)
            if value:
                found.append((value, numbers))
    return found


def more_at(paths, package, gaps=None):
    """The bounds of the button for the rest of the package's places in the last of the dumps at paths, the ones before
    it read with it as one list scrolled down, or None (--more-at); a gap between them, whose number goes into `gaps`,
    gives None, since the app's row cannot then be followed down to the button."""
    found = [nodes_with_bounds(path) for path in paths]
    seen = []
    lines = joined([[value for value, _ in dump] for dump in found], seen)
    if gaps is not None:
        gaps.extend(seen)
    if seen or not found:
        return None
    # The last dump's texts are the last of the joined ones, the lines it repeats of the dumps before it included.
    last = found[-1]
    start = len(lines) - len(last)
    named = re.compile(r"(?<![\w.])" + re.escape(package) + r"(?!\w|\.\w)")
    at = [i for i, line in in_rows(lines) if named.search(line)]
    if not at:
        return None
    first = at[-1]
    for i in range(max(first, start), row_end(lines, first, False)):
        value, numbers = last[i - start]
        if MORE.match(value) and len(numbers) == 4:
            return " ".join(numbers)
    return None


# Where a destination's name came from: the line under each destination's own.
NAMED = ("name the connection sent", "name from a DNS answer", "owner of the network", "no name known")


# What comes after the apps' rows: the section on the apps that the user left out of the tunnel, where there is one, and the last.
OUTSIDE = "Outside Datapavan's VPN, by your choice"
CANNOT_SEE = "What this view cannot see"


def in_rows(lines):
    """Each line with its place, but those of the section on the apps left out, which names apps that have no row there."""
    outside = False
    for i, line in enumerate(lines):
        outside = line == OUTSIDE or (outside and not line.startswith(CANNOT_SEE))
        if not outside:
            yield i, line


def row_end(lines, first, whole):
    """Where the row that holds lines[first] ends: before the next app's label, the line before the line
    before the next "Now: ...", since each row is its label, its package line and its state now; or at the
    section after the rows. A destination's name, however much it looks like a package, ends nothing (review
    c1 of W5's third part, screens, M1: a row ended at `network.test`, so a chained app's place went unseen)."""
    for i in range(first + 1, len(lines)):
        if lines[i].startswith((OUTSIDE, CANNOT_SEE)):
            return i
        # The row's own state line is the one after its package line; a later one is the next row's.
        if not whole and lines[i].startswith("Now: ") and i - 2 > first:
            return i - 2
    return len(lines)


def self_test():
    """The reader against dumps it must read, among them a row whose destination looks like a package."""
    import tempfile

    # Every dump goes in one folder, and it goes away with the test: a folder for each stayed in /tmp.
    with tempfile.TemporaryDirectory() as folder:
        self_test_in(folder)


def self_test_in(folder):
    import itertools

    number = itertools.count(1)

    def dump(texts, bounds=None):
        nodes = "".join(f'<node text="{t}" content-desc="" bounds="{(bounds or {}).get(t, "[0,0][1,1]")}"/>' for t in texts)
        path = os.path.join(folder, f"dump-{next(number)}.xml")
        with open(path, "w", encoding="utf-8") as f:
            f.write(f"<hierarchy>{nodes}</hierarchy>")
        return path

    def read(paths, package):
        import contextlib
        import io

        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            main(paths, package)
        return [line for line in out.getvalue().splitlines() if not line.startswith("texts ")]

    chained = ["Now", "Workload", "org.example.w", "Now: in use", "Sent 22 B and received 142 B while you were using it.",
               "Sent through your circumvention tool. Where it connected is not shown, because x is off."]
    # A chained app's row that shows a place named like a package: the check of item 5 must see it.
    shown = read([dump(chained + ["network.test", "name the connection sent", "Sent 1 B, received 2 B"])], "org.example.w")
    assert "place network.test" in shown, shown
    assert "through-tool" in shown and "bytes in-use 22 142" in shown, shown
    # The same row with no place: none read.
    assert not any(line.startswith("place ") for line in read([dump(chained)], "org.example.w"))
    # A row of more places than it shows first: its button is read with its words, so that the reader can tap it (CI run
    # 46052462725: the test server's address was the tool's sixth place, behind "Show 1 more place"); none without it.
    more = read([dump(chained + ["example.org", "name from a DNS answer", "Show 1 more place", "What this view cannot see"])],
                "org.example.w")
    assert "more-places Show 1 more place" in more and "open" not in more, more
    assert "more-places Show 3 more places" in read([dump(chained + ["Show 3 more places"])], "org.example.w")
    assert not any(line.startswith("more-places ") for line in shown), shown
    # --more-at: the app's own button, by where it is, whatever count it shows, and none of another row's.
    two_more = chained + ["example.org", "name from a DNS answer", "Show 2 more places", "Maps", "org.example.maps",
                          "Now: in the background", "maps.example", "name the connection sent", "Show 1 more place"]
    at_bounds = {"Show 2 more places": "[42,1700][1038,1810]", "Show 1 more place": "[42,2100][1038,2210]"}
    assert more_at([dump(two_more, at_bounds)], "org.example.w") == "42 1700 1038 1810"
    assert more_at([dump(two_more, at_bounds)], "org.example.maps") == "42 2100 1038 2210"
    assert more_at([dump(chained)], "org.example.w") is None and more_at([dump(chained)], "org.example.x") is None
    # A row taller than the screen (CI run 50055542414, Android 12): the dump that shows the app's button shows its places
    # only, its label scrolled off above. Read after the dumps above it, the button is the app's; alone it is no one's,
    # and after a dump it shares no line with, no one's either, the gap said.
    tall = chained + [f"place{n}.example" for n in range(1, 6)] + ["Show 1 more place", "What this view cannot see"]
    top, bottom = tall[:9], tall[6:]
    assert more_at([dump(top), dump(bottom, {"Show 1 more place": "[42,1900][1038,2010]"})], "org.example.w") == "42 1900 1038 2010"
    assert more_at([dump(bottom, {"Show 1 more place": "[42,1900][1038,2010]"})], "org.example.w") is None
    flung_gaps = []
    assert more_at([dump(top[:4]), dump(tall[10:])], "org.example.w", flung_gaps) is None and flung_gaps == [1], flung_gaps
    # The next row's button, below the app's row in the last dump, is never the app's.
    below = chained + ["example.org", "name from a DNS answer", "Maps", "org.example.maps", "Now: in the background",
                       "maps.example", "Show 1 more place"]
    assert more_at([dump(below[:6]), dump(below[3:])], "org.example.w") is None
    assert more_at([dump(below[:6]), dump(below[3:])], "org.example.maps") == "0 0 1 1"
    # A tool's row (the proxy record's unit D): another tool's, with a place shown there only, and connections no
    # longer shown; the chain's tool says only that it is.
    tool = ["Tool", "org.example.t", "Now: in the background", "A circumvention tool. Datapavan does not send apps through it.",
            "Some of its connections are not shown here. While x is off, Now shows where a circumvention tool connects.",
            "10.0.2.2", "no name known", "Sent 1 B, received 2 B",
            "Tool connected here, for itself or for an app that uses it. Now shows this while the connection is open."]
    read_tool = read([dump(tool)], "org.example.t")
    for line in ("tool-unchained", "tool-left-out", "tool-live-only", "place 10.0.2.2"):
        assert line in read_tool, read_tool
    assert "tool" not in read_tool, read_tool
    chained_tool = read([dump(["Tool", "org.example.t", "Now: in use", "Your circumvention tool. Its traffic includes x."])], "org.example.t")
    assert "tool" in chained_tool and "tool-unchained" not in chained_tool and "tool-live-only" not in chained_tool, chained_tool
    # Two rows: the first's places are its own, the second's not among them.
    two = chained + ["example.org", "name from a DNS answer", "Maps", "org.example.maps", "Now: in the background",
                     "maps.example", "name the connection sent", "What this view cannot see"]
    first = read([dump(two)], "org.example.w")
    assert "place example.org" in first and "place maps.example" not in first, first
    second = read([dump(two)], "org.example.maps")
    assert "place maps.example" in second and "now in the background" in second, second
    # A package whose name begins another's: each row is its own (the workload apps are w, w.b and w.c).
    prefix = chained + ["B", "org.example.w.b", "Now: in the background", "Sent 3 B and received 4 B while you were not using it."]
    assert "now in use" in read([dump(prefix)], "org.example.w"), read([dump(prefix)], "org.example.w")
    assert "now in the background" in read([dump(prefix)], "org.example.w.b")
    assert "no-row" in read([dump(chained)], "org.example")
    # The section on the apps left out of the tunnel comes after the rows and names apps too (BH4): it ends the last row, and is no
    # row, also where it has the only name of the app.
    left = ["Outside Datapavan's VPN, by your choice", "You left these apps out.", "Workload", "Counted together: org.example.w, org.example.o",
            "Sent 5 B and received 6 B. Counted from 9:00 to 9:05.", "What this view cannot see"]
    beside = read([dump(chained + left)], "org.example.w")
    assert "through-tool" in beside and "now in use" in beside and "open" not in beside, beside
    assert "no-row" in read([dump(chained + left)], "org.example.o")
    assert more_at([dump(chained + ["Show 1 more place"] + left)], "org.example.w") == "0 0 1 1"
    # Two dumps of one list scrolled half a page: the lines both show are read once, so the row's bytes are one line.
    upper = ["Now", "Showing one app."] + chained[1:5]
    lower = chained[3:] + ["What this view cannot see"]
    once = read([dump(upper), dump(lower)], "org.example.w")
    assert [line for line in once if line.startswith("bytes ")] == ["bytes in-use 22 142"], once
    assert "through-tool" in once and "open" not in once, once
    assert not any(line.startswith("gap ") for line in once), once
    # Two dumps that share no line, as after a swipe that flung the list past the lines between them: the gap is said,
    # with the number of the dump after it (CI run 46431536100).
    flung = read([dump(upper[:4]), dump(chained[5:] + ["What this view cannot see"])], "org.example.w")
    assert "gap 1" in flung, flung
    # Two dumps whose shared lines' numbers moved on between them, as "Now" goes on counting: one reading, no gap, the
    # row's bytes once, as the first dump read them.
    counted = [line.replace("22 B", "31 B").replace("142 B", "160 B") for line in lower]
    moving = read([dump(upper), dump(counted)], "org.example.w")
    assert not any(line.startswith("gap ") for line in moving), moving
    assert [line for line in moving if line.startswith("bytes ")] == ["bytes in-use 22 142"], moving
    # The line on the window while the screen was off: how many apps sent and how much; that none did, or that none was seen
    # to in the background; or, where data was sent under no app's name, how much that was, with the apps counted or none.
    off = "While the screen was off (2 h 10 min), "
    lines = {
        off + "2 apps you were not using sent 6.3 MB.": ["off 2 6300000"],
        off + "1 app you were not using sent 2.1 MB. Another 40 MB was sent with no app name.":
        ["off 1 2100000", "off-unnamed 40000000"],
        off + "no app you were not using sent data.": ["off 0 0"],
        off + "Datapavan saw no app send data in the background. Apps whose notification could show are not counted.":
        ["off 0 0"],
        off + "3.2 kB was sent for which Android named no app. Short connections often have no name.":
        ["off 0 0", "off-unnamed 3200"],
        off + "3.2 kB was sent with no app name. Until the phone restarts, Datapavan does not ask Android which app a "
        "connection belongs to.": ["off 0 0", "off-unnamed 3200"],
    }
    for line, wanted in lines.items():
        found = [said for said in read([dump(["Now", line] + chained[1:])], "org.example.w") if said.startswith("off")]
        assert found == wanted, (line, found)
    # A row that runs to the end of the texts read is open, as it may go on below the screen; one the next row or the
    # section after the rows ends is not.
    assert "open" in read([dump(chained)], "org.example.w"), read([dump(chained)], "org.example.w")
    assert "open" not in first and "open" not in read([dump(prefix)], "org.example.w")
    print("now-screen.py: self-test passed")
    return 0


def joined(dumps, gaps=None):
    """The texts of dumps of one list scrolled down between them, in order: of each dump after the first, what it
    repeats of the one before (the longest run that ends the one and begins the other) is read once, so that no line of
    a row that both show counts twice (unit D's activity check: a row's bytes read twice summed as two numbers).

    A dump that repeats nothing of the texts before it may follow lines that neither showed: the list moved by more
    than a screen between them (CI run 46431536100: a flung swipe moved "Now" to its end, and the tool's place was in
    neither dump). Its number, from 1, goes into `gaps`, so that a reader does not take a row as whole.

    Lines are matched with their numbers set aside: "Now" goes on counting between two dumps, so a line both show can
    read "Sent 48 B" in the one and "Sent 24 B" in the other (a local run of 2026-11-30, whose two dumps shared twelve
    lines that way and were taken for a gap). The earlier dump's words are kept."""
    def key(line):
        return re.sub(r"[0-9][0-9.,]*", "#", line)

    every = []
    for number, found in enumerate(dumps):
        seen = [key(line) for line in every]
        new = [key(line) for line in found]
        overlap = next((k for k in range(min(len(seen), len(new)), 0, -1) if seen[-k:] == new[:k]), 0)
        if gaps is not None and number and every and found and not overlap:
            gaps.append(number)
        every += found[overlap:]
    return every


def main(paths, package):
    gaps = []
    every = joined([texts(path) for path in paths], gaps)
    text = "\n".join(every)
    out = []
    if gaps:
        out.append("gap " + " ".join(str(number) for number in gaps))
    off = re.search(r"While the screen was off \(([^)]*)\), (\d+) apps? you were not using sent " + SIZE, text)
    if off:
        out.append(f"off {off.group(2)} {size(off.group(3), off.group(4))}")
        also = re.match(r"\. Another " + SIZE + r" was sent with no app name\.", text[off.end():])
        if also:
            out.append(f"off-unnamed {size(also.group(1), also.group(2))}")
    elif re.search(r"While the screen was off \([^)]*\), (no app you were not using sent data|Datapavan saw no app send data)", text):
        out.append("off 0 0")
    else:
        # Where data was sent under no app's name in that time, the line says so in place of "no app ... sent data".
        unnamed = re.search(r"While the screen was off \([^)]*\), " + SIZE + " was sent (for which Android named no app|with no app name)", text)
        if unnamed:
            out.append("off 0 0")
            out.append(f"off-unnamed {size(unnamed.group(1), unnamed.group(2))}")
    # "-": the whole screen, as an app's history, which names the app in its title. Of a screen read twice, the
    # second time scrolled, the row is read from the last dump that names the app.
    lines = every
    if package == "-":
        first = 0
    else:
        # The package as a whole name: org.example.w is not in org.example.w.b's row.
        named = re.compile(r"(?<![\w.])" + re.escape(package) + r"(?!\w|\.\w)")
        at = [i for i, line in in_rows(lines) if named.search(line)]
        first = at[-1] if at else -1
    if first < 0:
        out.append("no-row")
    else:
        out.append("row")
        end = row_end(lines, first, package == "-")
        # A row that runs to the last text read may go on below the screen's edge: the reader then reads further.
        if end == len(lines):
            out.append("open")
        row = "\n".join(lines[first:end])
        now = re.search(r"Now: ([a-z ]+)", row)
        if now:
            out.append(f"now {now.group(1).strip()}")
        for match in re.finditer(r"Sent " + SIZE + r" and received " + SIZE + r",? ([a-z ]+[a-z])", row):
            for words, state in STATES.items():
                if match.group(5).startswith(words):
                    out.append(f"bytes {state} {size(match.group(1), match.group(2))} {size(match.group(3), match.group(4))}")
        for match in re.finditer(r"with no state\. ([^\n,]*\.)", row):
            out.append(f"why {match.group(1)}")
        if "Sent through your circumvention tool" in row:
            out.append("through-tool")
        if "Your circumvention tool." in row:
            out.append("tool")
        if "A circumvention tool. Datapavan does not send apps through it." in row:
            out.append("tool-unchained")
        if "Some of its connections are not shown here." in row:
            out.append("tool-left-out")
        if "connected here, for itself or for an app that uses it." in row:
            out.append("tool-live-only")
        for match in re.finditer(r"(?:\n|, )([^\n,]+)(?:\n|, )(" + "|".join(NAMED) + ")", "\n" + row):
            out.append(f"place {match.group(1)}")
        # A row of more places than it shows first ends them with a button for the rest (NowScreen's FIRST_PLACES).
        for match in re.finditer(r"^(Show [0-9]+ more places?)$", row, re.MULTILINE):
            out.append(f"more-places {match.group(1)}")
        for match in re.finditer(r"State: ([a-z ]+)", row):
            out.append(f"state {match.group(1).strip()}")
    out.append("texts " + " | ".join(every))
    print("\n".join(out))
    return 0


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        sys.exit(self_test())
    if len(sys.argv) >= 4 and sys.argv[1] == "--more-at":
        gaps = []
        found = more_at(sys.argv[2:-1], sys.argv[-1], gaps)
        if gaps:
            print("gap " + " ".join(str(number) for number in gaps), file=sys.stderr)
        if found:
            print(found)
        sys.exit(0)
    sys.exit(main(sys.argv[1:-1], sys.argv[-1]))
