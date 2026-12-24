#!/usr/bin/env python3
"""The page "Your number and your SIM" (ADR 0050, decision 3): one text for the app and the website, each claim with its source.

The words are the app's number_* strings, the order is NUMBER_SECTIONS in NumberScreen.kt, and the sources are the tables of
docs/YOUR-NUMBER.md.

  scripts/number-page.py               the check (scripts/check.sh data runs it)
  scripts/number-page.py --site DIR    the check, then the website's page into DIR, in each language (scripts/build-site.sh)
  scripts/number-page.py --screen DUMP...
                                       the page as uiautomator's dumps show it, one after another down the screen, against the
                                       app's list: every title, line and button, in order (scripts/verify-sim.sh)
  scripts/number-page.py --self-test   the check's own test, on broken copies

What it holds:
- every number_* string is on the page, once, and every string the page names exists;
- every paragraph and line of the page has a row in the record with its sources, or says that it claims nothing; no row is
  left of a string that went;
- every source has an https address and the day it was read, none still to come, each once, and is used;
- each messenger's help page in the app is one of the sources of the text before it, read on the day the page shows;
- no country in any of the page's strings or its sources' names and addresses;
- none of ADR 0025's words that judge, in any of these strings or the SIM's (sim_*);
- the address the app gives for the sources is the page the site's build writes, and the release opens it once it is live;
- in every other language, each string of the page exists, and a messenger's text begins with its name, which the website links;
- the care a line takes, where losing it can cost someone an account or their safety: its phrases, in their order (KEEPS).
"""
import datetime
import json
import re
import sys
import xml.etree.ElementTree as ET
from html import escape
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SCREEN = ROOT / "android/app/src/main/java/org/visadahyu/datapavan/ui/NumberScreen.kt"
RECORD = ROOT / "docs/YOUR-NUMBER.md"
RELEASE = ROOT / "docs/RELEASE.md"
BUILD = ROOT / "scripts/build-site.sh"
VALUES = ROOT / "android/app/src/main/res/values"

# Countries by their English names: on a phone that may be searched, no line or link of the page names one (ADR 0047).
COUNTRIES = re.compile(r"(?<![a-z])(" + "|".join("""
    afghanistan albania algeria andorra angola argentina armenia australia austria azerbaijan bahamas bahrain bangladesh barbados
    belarus belgium belize benin bhutan bolivia bosnia botswana brazil britain brunei bulgaria burkina burma burundi cambodia
    cameroon canada chad chile china colombia comoros congo croatia cuba cyprus czechia denmark djibouti dominica ecuador egypt
    eritrea estonia eswatini ethiopia fiji finland france gabon gambia georgia germany ghana greece grenada guatemala guinea guyana
    haiti honduras hungary iceland india indonesia iran iraq ireland israel italy jamaica japan jordan kazakhstan kenya kiribati
    korea kosovo kuwait kyrgyzstan laos latvia lebanon lesotho liberia libya liechtenstein lithuania luxembourg madagascar malawi
    malaysia maldives mali malta mauritania mauritius mexico micronesia moldova monaco mongolia montenegro morocco mozambique
    myanmar namibia nauru nepal netherlands nicaragua niger nigeria norway oman pakistan palau palestine panama paraguay peru
    philippines poland portugal qatar romania russia rwanda samoa senegal serbia seychelles singapore slovakia slovenia somalia
    spain sudan suriname sweden switzerland syria taiwan tajikistan tanzania thailand togo tonga tunisia turkey turkmenistan tuvalu
    uganda ukraine uruguay uzbekistan vanuatu vatican venezuela vietnam yemen zambia zimbabwe""".split()) +
    r"|côte d.ivoire|türkiye|united states|united kingdom|emirates|saudi arabia|south africa|sri lanka|new zealand|costa rica"
    r"|el salvador|sierra leone|hong kong)(?![a-z])", re.I)

# The strings the page shows outside its sections, and those that name a button or a date: no claim of their own.
FRAME = {"number_open", "number_title", "number_intro", "number_help_page", "number_sources"}
CLAIMS_OF_FRAME = {"number_intro"}
# ADR 0025, decision 4: words that judge or imply intent or content.
JUDGING = re.compile(
    r"\b(suspicious|unusual|abnormal|excessive|leaks?|spying|secretly|malicious|threats?|risks?|normal|expected|safe|safer)\b", re.I)
# What a line keeps when its words change, in this order (the unit's one review). The English is held; the translations
# follow it (ADR 0030).
KEEPS = {
    # Said of a SIM not ready, and as well of a phone with an eSIM chip and no eSIM in use, whose state Android calls unknown.
    "sim_unreadable": ["shows no SIM that it can read now", "may have none in use"],
    "sim_unreadable_airplane": ["Airplane mode is on", "shows no SIM that it can read now", "may have none in use"],
    # Of one SIM alone, and with a way out where the PIN is blocked.
    "sim_privileges_none": ["names none", "default SIM"],
    "sim_locked": ["once it is unlocked", "PUK", "your operator"],
    # Another way in comes before one is taken away.
    "number_instead_after": ["First save the backup codes", "Then turn off SMS codes", "lock you out, leave SMS codes on"],
    "number_accounts_recovery": ["First set another way back", "Then remove your phone number"],
    "number_messengers_body": ["recovery e-mail address", "keep you out for days"],
    "number_signal": ["ends after seven days", "get it back within seven days"],
    # The PIN and the PUK in hand before the lock, and the operator's PIN not kept.
    "number_pin_care": ["get the PIN and the PUK", "write both down", "Do not guess it", "three wrong tries"],
    "number_pin_after": ["change the PIN to one of your own", "each time it starts", "no calls and no SMS until you enter it"],
    # Airplane mode alone does not end the phone's contact with its operator: Wi-Fi calling goes on.
    "number_signs_airplane": ["mobile radio", "Wi-Fi can still go through your operator", "turn Wi-Fi off"],
}
PART = re.compile(
    r"NumberSection\(\s*R\.string\.(?P<section>\w+)"
    r"|NumberPart\.(?P<kind>Paragraph|Item|ReadOn)\(R\.string\.(?P<text>\w+)"
    r'|NumberPart\.HelpPage\("(?P<name>[^"]+)", "(?P<address>[^"]+)"\)'
    r"|NumberPart\.(?P<settings>SecuritySettings)\b")
# The website's languages and the app's folder of each. English is the source; the page's few words of its own, its description
# and "Sources:", are `number` in site/data/text.
TRANSLATED = {"fr": "values-fr", "de": "values-de", "es": "values-es", "ru": "values-ru", "zh": "values-zh-rCN", "ar": "values-ar",
              "fa": "values-fa"}
TEXT = ROOT / "site/data/text"


def strings(texts):
    """The app's English strings by name, Android's escapes undone, from the files' texts."""
    out = {}
    for text in texts:
        for element in ET.fromstring(text):
            if element.tag == "string":
                out[element.get("name")] = "".join(element.itertext()).replace("\\'", "'").replace('\\"', '"').replace("\\n", "\n")
    return out


def rows(record, heading, width):
    """The rows of the table under a "## " heading of the record, its header and rule left out."""
    match = re.search(rf"^## {re.escape(heading)}$(.*?)(?=^## |\Z)", record, re.M | re.S)
    lines = [line for line in (match[1] if match else "").splitlines() if line.startswith("|")][2:]
    cells = [[cell.strip() for cell in line.strip().strip("|").split("|")] for line in lines]
    return [c for c in cells if len(c) == width], [c for c in cells if len(c) != width]


class Page:
    def __init__(self, screen, record, words):
        self.words = words
        listed = re.search(r"^internal val NUMBER_SECTIONS = listOf\((.*?)^\)$", screen, re.M | re.S)
        self.parts = [m.groupdict() for m in PART.finditer(listed[1])] if listed else []
        # Every string the list names, so that a part this script does not know is not passed over.
        self.named = re.findall(r"R\.string\.(\w+)", listed[1]) if listed else []
        read = re.search(r'^internal const val HELP_PAGES_READ = "([^"]+)"$', screen, re.M)
        self.read = read[1] if read else ""
        self.claims, bad_claims = rows(record, "The page's claims", 2)
        self.sources, bad_sources = rows(record, "The sources", 4)
        self.malformed = bad_claims + bad_sources

    @staticmethod
    def load():
        files = [VALUES / "strings.xml", VALUES / "strings_untranslated.xml"]
        return Page(SCREEN.read_text(encoding="utf-8"), RECORD.read_text(encoding="utf-8"),
                    strings([f.read_text(encoding="utf-8") for f in files if f.exists()]))

    def cited(self):
        """Each claim's sources by its string; none where the record says it claims nothing."""
        return {name.strip("`"): [] if keys.startswith("none:") else [k.strip() for k in keys.split(",")] for name, keys in self.claims}


def day(text):
    try:
        return datetime.date.fromisoformat(text)
    except ValueError:
        return None


def check(page):
    bad = [f"docs/YOUR-NUMBER.md: a row with the wrong number of cells: {row}" for row in page.malformed]
    if not page.parts:
        return ["NumberScreen.kt: no NUMBER_SECTIONS found"]
    known = [p["section"] or p["text"] for p in page.parts if p["section"] or p["text"]]
    if known != page.named:
        bad.append(f"NumberScreen.kt: NUMBER_SECTIONS names strings this script does not read: {sorted(set(page.named) - set(known))}")
    own = {name for name in page.words if name.startswith("number_")}
    for name in sorted({n for n in known if known.count(n) > 1}):
        bad.append(f"{name} is on the page twice")
    for name in sorted((set(known) | FRAME) - own):
        bad.append(f"{name} is on the page and in no strings file")
    for name in sorted(own - set(known) - FRAME):
        bad.append(f"{name} is not on the page")
    cited, sources = page.cited(), {key: (title, address, read) for key, title, address, read in page.sources}
    if len(cited) != len(page.claims) or len(sources) != len(page.sources):
        bad.append("docs/YOUR-NUMBER.md: a string or a source twice")
    wanted = {p["text"] for p in page.parts if p["kind"] in ("Paragraph", "Item")} | CLAIMS_OF_FRAME
    bad += [f"docs/YOUR-NUMBER.md: no sources for {name}" for name in sorted(wanted - set(cited))]
    bad += [f"docs/YOUR-NUMBER.md: a row for {name}, which the page does not show" for name in sorted(set(cited) - wanted)]
    used = {key for keys in cited.values() for key in keys}
    bad += [f"docs/YOUR-NUMBER.md: the source {key} is not listed" for key in sorted(used - set(sources))]
    bad += [f"docs/YOUR-NUMBER.md: no claim uses the source {key}" for key in sorted(set(sources) - used)]
    for key, (title, address, read) in sources.items():
        if not title or not re.fullmatch(r"https://[^\s|()]+", address):
            bad.append(f"docs/YOUR-NUMBER.md: the source {key} has no title or no https address")
        if day(read) is None:
            bad.append(f"docs/YOUR-NUMBER.md: the source {key} has no day it was read")
        elif day(read) > datetime.date.today() + datetime.timedelta(days=1):
            bad.append(f"docs/YOUR-NUMBER.md: the source {key} is read on {read}, which is still to come")
        if country := COUNTRIES.search(f"{title} {address}"):
            bad.append(f"docs/YOUR-NUMBER.md: the source {key} names {country[0]}")
    if day(page.read) is None:
        bad.append("NumberScreen.kt: HELP_PAGES_READ is no day")
    before = None
    for part in page.parts:
        if part["address"]:
            mine = [sources[key] for key in cited.get(before, []) if key in sources]
            if not any(address == part["address"] and read == page.read for _, address, read in mine):
                bad.append(f"{part['name']}'s help page is not among the sources of {before}, read on {page.read}")
            if not page.words.get(before or "", "").startswith(part["name"] + ":"):
                bad.append(f"{before} does not begin with {part['name']}")
        before = part["text"] or before
    for name, text in sorted(page.words.items()):
        if name.startswith(("number_", "sim_")) and (word := JUDGING.search(text)):
            bad.append(f"{name} says \"{word[0]}\", which ADR 0025 leaves out")
        if name.startswith("number_") and (country := COUNTRIES.search(text)):
            bad.append(f"{name} names {country[0]}")
        bad += keeps(name, text)
    bad += [f"{name} is held to its words and is no string" for name in sorted(set(KEEPS) - set(page.words))]
    return bad


def address(screen, build, release):
    """The one address of the page's copy on the web, in the app, in the site's build and in the release's steps."""
    # The app puts its own language's folder before it (Release.homePage); NumberSectionsTest holds each language to its page.
    named = re.search(r'Release\.homePage\(.*\+ "([a-z-]+)/"', screen)
    if not named:
        return ["NumberScreen.kt: no address of the page's copy on the web"]
    bad = []
    if f"site/content/{named[1]}\"" not in build:
        bad.append(f"scripts/build-site.sh does not write the page the app names, /{named[1]}/")
    if f"https://datapavan.org/{named[1]}/" not in release:
        bad.append(f"docs/RELEASE.md does not open /{named[1]}/ after the deploy")
    return bad


def keeps(name, text):
    """What of KEEPS the string does not say, or says out of order."""
    at = 0
    for phrase in KEEPS.get(name, []):
        found = text.find(phrase, at)
        if found < 0:
            return [f"{name} does not say \"{phrase}\" in its place"]
        at = found + len(phrase)
    return []


def translated(page, folder):
    """The app's words in another language, and what of them the website's page cannot be written from."""
    words = strings([(VALUES.parent / folder / "strings.xml").read_text(encoding="utf-8")])
    names = [p["section"] or p["text"] for p in page.parts if p["section"] or p["text"]] + ["number_title", "number_intro"]
    bad = [f"{folder}: no {name}" for name in names if name not in words]
    for part, after in zip(page.parts, page.parts[1:]):
        if after["address"] and not words.get(part["text"], after["name"]).startswith(after["name"]):
            bad.append(f"{folder}: {part['text']} does not begin with {after['name']}")
    return words, bad


def site(page, words, lang):
    """The website's page: the app's words in the app's order, each messenger's name linking to its help page, and under
    each section the sources of what it says."""
    own, cited = json.loads((TEXT / f"{lang}.json").read_text(encoding="utf-8")), page.cited()
    comma = own["genuine"]["comma"] + ("" if lang == "zh" else " ")
    sources = {key: (title, address) for key, title, address, _ in page.sources}

    def cite(keys):
        links = comma.join(f"[{sources[key][0]}]({sources[key][1]})" for key in dict.fromkeys(keys))
        return [f"{own['number']['sources']}{links}。" if lang == "zh" else f"{own['number']['sources']} {links}."] if links else []

    out, keys = [words["number_intro"], *cite(cited["number_intro"])], []
    for i, part in enumerate(page.parts):
        if part["section"]:
            out += cite(keys) + [f"## {words[part['section']]}"]
            keys = []
        elif part["text"]:
            text = words[part["text"]]
            after = page.parts[i + 1] if i + 1 < len(page.parts) else {}
            if after.get("address"):
                text = f"[{after['name']}]({after['address']})" + text.removeprefix(after["name"])
            if part["kind"] == "ReadOn":
                read = day(page.read)
                # Another language's day is written by the site, in that language's words and digits (_shortcodes/day.html).
                text = text.replace("%1$s", f"{read.day} {read:%B %Y}" if lang == "en" else f'{{{{< day "{read}" >}}}}')
            out.append(f"- {text}" if part["kind"] == "Item" else text)
            keys += cited.get(part["text"], [])
    out += cite(keys)
    # Items that follow each other are one list.
    body = re.sub(r"(?m)^(- .*)\n\n(?=- )", r"\1\n", "\n\n".join(out))
    if lang == "fr":
        body = re.sub(r" (?=[:;?!»])|(?<=«) ", "\u00a0", body)
    return f'---\ntitle: "{words["number_title"]}"\ndescription: "{own["number"]["desc"]}"\n---\n\n{body}\n'


def on_screen(page, dumps):
    """What of the page the dumps do not show in its order. A text the screen fills in, a date or an address, is told by the
    words around it. Each dump is read from its top; one that shows nothing of what the one before showed left a gap."""
    wanted = [page.words["number_title"], page.words["number_intro"]]
    for part in page.parts:
        if part["section"] or part["text"]:
            wanted.append(page.words[part["section"] or part["text"]])
        elif part["name"]:
            wanted.append(page.words["number_help_page"].replace("%1$s", part["name"]))
        else:
            wanted.append(page.words["action_security_settings"])
    wanted.append(page.words["number_sources"])
    forms = [re.compile(".+".join(re.escape(piece) for piece in re.split(r"%\d\$s", text))) for text in wanted]
    shown, before, bad = [], [], []
    for n, dump in enumerate(dumps, 1):
        texts = [re.sub("[\u2066-\u2069]", "", node.get("text", "")) for node in ET.fromstring(dump).iter("node")]
        here = [i for text in texts for i, form in enumerate(forms) if form.fullmatch(text)]
        if before and not set(here) & set(before):
            bad.append(f"screen {n} shares no line with the one before it")
        before = here
        shown += here
    first = list(dict.fromkeys(shown))
    if first != sorted(first):
        bad.append(f"the lines are out of order: {[wanted[i][:40] for i in first]}")
    return bad + [f"the page does not show \"{wanted[i]}\"" for i in range(len(wanted)) if i not in shown], len(wanted)


def self_test():
    """Each thing the check holds, broken once: the check has to say so, and to pass the page as it is."""
    screen, record = SCREEN.read_text(encoding="utf-8"), RECORD.read_text(encoding="utf-8")
    words = Page.load().words

    def swap(text, old, new):
        assert text.count(old) >= 1, old
        return text.replace(old, new, 1)

    item = "            NumberPart.Item(R.string.number_can_cell),\n"
    row = "| `number_can_cell` | eff-location |\n"
    cases = {
        "a line taken off the page": ("is not on the page", swap(screen, item, ""), record, words),
        "a line twice": ("on the page twice", swap(screen, item, item * 2), record, words),
        "a part this script does not know": ("does not read", swap(screen, item, "            NumberPart.Quote(R.string.number_can_cell),\n"), record, words),
        "a string that is gone": ("in no strings file", screen, record, {k: v for k, v in words.items() if k != "number_can_cell"}),
        "a claim with no row": ("no sources for number_can_cell", screen, swap(record, row, ""), words),
        "a row of a string that went": ("which the page does not show", screen, swap(record, row, row + "| `number_gone` | eff-location |\n"), words),
        "a row twice": ("a string or a source twice", screen, swap(record, row, row * 2), words),
        "a row with a cell too many": ("wrong number of cells", screen, swap(record, row, row + "| `number_can_cell` | a | b |\n"), words),
        "a source not listed": ("eff-nowhere is not listed", screen, swap(record, row, "| `number_can_cell` | eff-location, eff-nowhere |\n"), words),
        "a source no claim uses": ("no claim uses the source eff-location", screen, swap(record, row, "| `number_can_cell` | eff-others |\n"), words),
        "a source over http": ("no https address", screen, swap(record, "| https://ssd.eff.org/module/mobile", "| http://ssd.eff.org/module/mobile"), words),
        "a source with no day": ("no day it was read", screen, swap(record, "location-tracking | 2026-12-23", "location-tracking | lately"), words),
        "a source read on a day to come": ("still to come", screen, swap(record, "location-tracking | 2026-12-23", "location-tracking | 2999-01-01"), words),
        "a country in a source's address": ("names Iran", screen, swap(record, "module/communicating-others", "module/The-Iran-Papers"), words),
        "a country in a line": ("number_can_cell names Germany", screen, record, {**words, "number_can_cell": "In Germany the operator can tell."}),
        "a help page that is no source": ("Signal's help page", swap(screen, "360007059792-Signal-PIN", "360007059792"), record, words),
        "a help page read on another day": ("read on 2027-01-05", swap(screen, 'HELP_PAGES_READ = "2026-12-23"', 'HELP_PAGES_READ = "2027-01-05"'), record, words),
        "a messenger's text under another's name": ("does not begin with Signal", screen, record, {**words, "number_signal": "Another: a lock."}),
        "a word that judges": ('says "risk"', screen, record, {**words, "sim_absent": "No SIM, no risk."}),
        "airplane mode said to end the contact": ("number_signs_airplane does not say", screen, record,
                                                  {**words, "number_signs_airplane": "Airplane mode stops the phone's contact with the mobile network."}),
        "a way in taken away before another is there": (
            "number_instead_after does not say", screen, record,
            {**words, "number_instead_after": "Then turn off SMS codes. First save the backup codes, or leave SMS codes on."}),
        "no list at all": ("no NUMBER_SECTIONS", swap(screen, "internal val NUMBER_SECTIONS", "internal val OTHER"), record, words),
    }
    # The page on a phone's screen: made-up dumps of it, whole and broken.
    page = Page(screen, record, words)

    def dumps(lines, size=6, step=4):
        node = "".join
        return ["<hierarchy>" + node(f'<node text="{escape(t)}" />' for t in ["10:42", *lines[i:i + size]]) + "</hierarchy>"
                for i in range(0, max(1, len(lines) - size + step), step)]

    lines = [words["number_title"], words["number_intro"]]
    for part in page.parts:
        lines.append(words[part["section"] or part["text"]].replace("%1$s", "\u2068Dec 23, 2026\u2069") if part["section"] or part["text"] else
                     words["number_help_page"].replace("%1$s", f"\u2066{part['name']}\u2069") if part["name"] else words["action_security_settings"])
    lines.append(words["number_sources"].replace("%1$s", "\u2066datapavan.org/your-number/\u2069"))
    third = lines.index(words["number_can_cell"])
    screens = {
        "a line missing": dumps(lines[:third] + lines[third + 1:]),
        "a heading missing": dumps([line for line in lines if line != words["number_signs_title"]]),
        "a button missing": dumps([line for line in lines if line != words["action_security_settings"]]),
        "a line cut short": dumps([line[:-5] if line == words["number_can_cell"] else line for line in lines]),
        "two lines the other way round": dumps(lines[:third] + [lines[third + 1], lines[third]] + lines[third + 2:]),
        "a screen skipped": [d for i, d in enumerate(dumps(lines)) if i != 3],
        "nothing": dumps([]),
    }
    # Each phrase a line has to keep, taken out of it in turn.
    for name, phrases in KEEPS.items():
        for phrase in phrases:
            cases[f"{name} without \"{phrase}\""] = (f"{name} does not say", screen, record, {**words, name: words[name].replace(phrase, "")})
    build, release = BUILD.read_text(encoding="utf-8"), RELEASE.read_text(encoding="utf-8")
    links = {"another address in the app": (swap(screen, '"your-number/"', '"your-sim/"'), build, release),
             "no address in the app": (swap(screen, '"your-number/"', '""'), build, release),
             "a page the build does not write": (screen, swap(build, "content/your-number", "content/number"), release),
             "a release that does not open the page": (screen, build, swap(release, "datapavan.org/your-number/", "datapavan.org/"))}
    failed = [f"the page as it is: {check(Page(screen, record, words))}"] if check(Page(screen, record, words)) else []
    for name, (said, *inputs) in cases.items():
        found = check(Page(*inputs))
        if not any(said in line for line in found):
            failed.append(f"{name}: not caught ({found})")
    failed += [f"{name}: not caught" for name, texts in links.items() if not address(*texts)]
    failed += [f"on the screen, {name}: not caught" for name, seen in screens.items() if not on_screen(page, seen)[0]]
    if on_screen(page, dumps(lines))[0] or on_screen(page, dumps(lines, size=len(lines)))[0]:
        failed.append(f"the page on the screen as it is: {on_screen(page, dumps(lines))[0]}")
    if failed:
        sys.exit("number-page.py self-test: " + "; ".join(failed))
    print(f"number-page.py self-test: {len(cases) + len(links) + len(screens)} broken copies caught")


def main(argv):
    if argv == ["--self-test"]:
        return self_test()
    page = Page.load()
    if len(argv) > 1 and argv[0] == "--screen":
        bad, lines = on_screen(page, [Path(f).read_text(encoding="utf-8") for f in argv[1:]])
        if bad:
            sys.exit("; ".join(bad))
        return print(f"the page shows its {lines} lines in order, on {len(argv) - 1} screens")
    others = {lang: translated(page, folder) for lang, folder in TRANSLATED.items()}
    bad = check(page) + [line for _, lines in others.values() for line in lines] + address(*(f.read_text(encoding="utf-8") for f in (SCREEN, BUILD, RELEASE)))
    if bad:
        sys.exit("\n".join(bad))
    if len(argv) == 2 and argv[0] == "--site":
        out = Path(argv[1])
        out.mkdir(parents=True, exist_ok=True)
        (out / "index.en.md").write_text(site(page, page.words, "en"), encoding="utf-8")
        for lang, (words, _) in others.items():
            (out / f"index.{lang}.md").write_text(site(page, words, lang), encoding="utf-8")
    elif argv:
        sys.exit(__doc__)
    print(f"number-page.py: {len(page.claims)} claims, {len(page.sources)} sources: the record holds")


if __name__ == "__main__":
    main(sys.argv[1:])
