#!/usr/bin/env python3
"""The page "Is this VPN app genuine?" (/genuine-vpn/): the signing certificates that the app itself compares with (ADR 0018),
for people who look for them without the app.

  scripts/genuine-page.py               the check (scripts/check.sh data runs it)
  scripts/genuine-page.py --site DIR    the check, then the page's rows into DIR/data/signers.json and a page for each language
                                        into DIR/content/genuine-vpn (scripts/build-site.sh; DIR is site/)
  scripts/genuine-page.py --self-test   the check's own test, on broken copies

The rows come from data/app-signers (apps.tsv, signers.tsv, sources.tsv), never from a copy of them; the words are `genuine`
in site/data/text. An app whose every row was read only once goes to a table of its own. What it holds:
- every app of apps.tsv has at least one row, or is left out below, by its package and for a reason;
- a certificate signed with a build's debug key is never shown, since its key can change with any release; a key held to have
  leaked stops the build, since the page has no words for one yet;
- a row said to be published by its developer links the page of the developer's that prints that very fingerprint;
- the page is never older than the six months after which the app itself no longer calls a copy modified (ADR 0018,
  decision 6): it names that day, and the check fails from thirty days before it, as check-site.py does for security.txt;
- every channel, grade and note that a row uses has its words in every language, each with English's placeholders;
- the sentences whose loss could cost a reader an account, their messages or their only connection (KEEPS).
"""
import datetime
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DATA = ROOT / "data/app-signers"
TEXT = ROOT / "site/data/text"
LANGS = ("en", "fr", "de", "es", "ru", "zh", "ar", "fa")
SHA256 = re.compile(r"[0-9a-f]{64}")
# Channels with a name of their own, the same in every language; the others are words in site/data/text.
NAMES = {"github": "GitHub", "play": "Google Play", "fdroid": "F-Droid", "izzy": "IzzyOnDroid", "guardian": "Guardian Project"}
# The apps the page leaves out: package, why.
LEFT_OUT = {
    "org.getlantern.lantern": "its developer also gives out disguised builds, and a page that search engines read would name one "
                              "by its certificate (ADR 0018, decision 7)",
    "xyz.dnstt.app": "its releases are signed with a debug key, which can change from one release to the next (apps.tsv)",
}

# The apps of whose notes in apps.tsv a reader needs one, in the site's words; where the note names another genuine key, how
# to find it there.
NOTES = {"org.bepass.oblivion": r"carry another key, ([0-9a-f]{64})", "moe.nb4a": None, "com.v2ray.ang": None, "app.slipnet": None,
         # Until Basic is on Google Play for everyone (docs/RELEASE.md, step 9).
         "org.visadahyu.datapavan.lite": None}
MONTHS, WARN = 6, 30
PLACE = re.compile(r"\{[a-z]+\}")
# English's words that have to stay: where, what.
KEEPS = {
    "how_note": ["all 64 characters", "every row of the app"],
    "means": ["not a warning by itself", "do not know every key", "Save them first", "another way to connect", "does not say"],
    "how": ["make sure that Datapavan itself is genuine", "not the one that says"],
    "once_note": ["nothing else confirms"],
    "limits": ["browser’s history"],
}


def table(path):
    """The rows of a TSV, comments and blank lines skipped."""
    return [line.split("\t") for line in path.read_text(encoding="utf-8").splitlines() if line and not line.startswith("#")]


def plain(fingerprint):
    return fingerprint.replace(":", "").strip().lower()


def rows(apps, signers, sources):
    """The page's rows, in apps.tsv's order, and what is wrong with them."""
    bad, out = [], []
    published = {(c[0], plain(c[5])): c[4] for c in sources if c[3] == "published" and len(c) > 5}
    by_app = {}
    for c in signers:
        by_app.setdefault(c[0], []).append(c)
    for package in LEFT_OUT:
        if package not in {c[0] for c in apps}:
            bad.append(f"LEFT_OUT names {package}, which apps.tsv does not have")
    for package, name, closed, *rest in apps:
        if package in LEFT_OUT:
            continue
        shown = [c for c in by_app.get(package, []) if c[5] == "no"]
        bad += [f"{package}: the key of {c[1]} is held to have leaked: give the page words for it first" for c in shown if c[8] != "-"]
        if not shown:
            bad.append(f"{package} has no certificate to show: leave it out by name, with the reason")
        note, key = package in NOTES, None
        if note and NOTES[package]:
            said = re.search(NOTES[package], rest[0] if rest else "")
            key = said[1] if said else None
            if not said:
                bad.append(f"{package}: its note in apps.tsv no longer names the key that the page quotes")
        once = bool(shown) and all(c[2] == "5" for c in shown)
        for c in sorted(shown, key=lambda c: (int(c[2]), c[1])):
            sha, grade, channels, checked = c[1], int(c[2]), c[4].split(","), c[6]
            if not SHA256.fullmatch(sha):
                bad.append(f"{package}: {sha} is not a SHA-256")
            row = {"name": name, "package": package, "sha256": sha, "grade": grade, "channels": channels, "checked": checked,
                   "closed": closed == "yes", "once": once, "note": note, "key": key}
            link = published.get((package, sha))
            if grade == 1 and link:
                if not link.startswith("https://"):
                    bad.append(f"{package}: the developer's page is not https: {link}")
                row["published"] = link
            elif grade == 1 and "org.visadahyu." not in package:
                bad.append(f"{package}: grade 1, but sources.tsv has no page of the developer's with {sha}")
            out.append(row)
    return out, bad


def until(found):
    """The day after which nobody should rely on the page: six months from the oldest reading."""
    year, month, day = map(int, min(r["checked"] for r in found).split("-"))
    year, month = year + (month + MONTHS - 1) // 12, (month + MONTHS - 1) % 12 + 1
    while True:
        try:
            return datetime.date(year, month, day)
        except ValueError:  # the 31st of a shorter month
            day -= 1


def places(value):
    """A text's placeholders, whatever its shape."""
    if isinstance(value, dict):
        return {k: places(v) for k, v in value.items()}
    if isinstance(value, list):
        return [places(v) for v in value]
    return sorted(PLACE.findall(value))


def words(found, texts, today=None):
    """What the rows need of each language's words, and whether they are fresh enough to show."""
    bad, day = [], until(found)
    if (today or datetime.date.today()) > day - datetime.timedelta(days=WARN):
        bad.append(f"the oldest certificate on the page is relied on until {day}: read them again (data/app-signers/update.py)")
    for where, phrases in KEEPS.items():
        said = json.dumps(texts["en"]["genuine"].get(where, ""), ensure_ascii=False)
        bad += [f"site/data/text/en.json: genuine.{where} does not say \"{phrase}\"" for phrase in phrases if phrase not in said]
    noted = {r["package"] for r in found if r["note"]}
    channels = {c for r in found for c in r["channels"]} - set(NAMES)
    for lang, text in texts.items():
        said = text.get("genuine", {})
        bad += [f"site/data/text/{lang}.json: genuine.channels has no word for {c}" for c in sorted(channels - set(said.get("channels", {})))]
        bad += [f"site/data/text/{lang}.json: genuine.grades has no words for grade {g}"
                for g in sorted({str(r["grade"]) for r in found} - set(said.get("grades", {})))]
        bad += [f"site/data/text/{lang}.json: genuine.notes has no words for {p}" for p in sorted(noted - set(said.get("notes", {})))]
        if places(said) != places(texts["en"]["genuine"]):
            bad.append(f"site/data/text/{lang}.json: genuine has other placeholders than English's")
    return bad


def load():
    texts = {lang: json.loads((TEXT / f"{lang}.json").read_text(encoding="utf-8")) for lang in LANGS}
    return table(DATA / "apps.tsv"), table(DATA / "signers.tsv"), table(DATA / "sources.tsv"), texts


def write(site, found, texts):
    days = [r["checked"] for r in found]
    data = {"apps": len({r["package"] for r in found}), "certificates": len(found), "oldest": min(days), "until": until(found).isoformat(),
            "names": NAMES, "rows": found}
    (site / "data/signers.json").write_text(json.dumps(data, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    pages = site / "content/genuine-vpn"
    pages.mkdir(parents=True, exist_ok=True)
    for lang, text in texts.items():
        said = text["genuine"]
        head = {"title": said["title"], "description": said["desc"], "layout": "genuine"}
        body = "\n".join(f"{key}: {json.dumps(value, ensure_ascii=False)}" for key, value in head.items())
        (pages / f"index.{lang}.md").write_text(f"---\n{body}\n---\n", encoding="utf-8")


def self_test():
    apps, signers, sources, texts = load()
    package = "com.psiphon3"

    def signer(change):
        return [change(list(c)) if c[0] == package else c for c in signers]

    def put(at, value):
        def change(c):
            c[at] = value
            return c
        return change

    cases = {
        "an app with no certificate": ("com.psiphon3 has no certificate", apps, [c for c in signers if c[0] != package], sources),
        "only a debug certificate": ("com.psiphon3 has no certificate", apps, signer(put(5, "yes")), sources),
        "a leaked key": ("is held to have leaked", apps, signer(put(8, "2026-12-01")), sources),
        "a fingerprint cut short": ("is not a SHA-256", apps, signer(put(1, "76dbef15")), sources),
        "a published row with no page": ("no page of the developer's", apps, signers, [c for c in sources if c[0] != package]),
        "a published page over http": ("is not https", apps, signers,
                                       [[*c[:4], c[4].replace("https:", "http:"), *c[5:]] if c[0] == package else c for c in sources]),
        "a note that lost its key": ("no longer names the key", [[*c[:3], ""] if c[0] == "org.bepass.oblivion" else c for c in apps],
                                     signers, sources),
        "an app left out that is gone": ("which apps.tsv does not have", [c for c in apps if c[0] not in LEFT_OUT], signers, sources),
    }
    failed = []
    for name, (said, *inputs) in cases.items():
        if not any(said in line for line in rows(*inputs)[1]):
            failed.append(f"{name}: not caught")
    found, bad = rows(apps, signers, sources)
    if bad:
        failed.append(f"the data as it is: {bad}")
    fresh = until(found) - datetime.timedelta(days=WARN)

    def broken(lang, change):
        copy = json.loads(json.dumps(texts))
        change(copy[lang]["genuine"])
        return copy

    says = {
        "a grade without words": ("no words for grade 5", broken("fa", lambda g: g["grades"].pop("5")), fresh),
        "a channel without words": ("no word for website", broken("ar", lambda g: g["channels"].pop("website")), fresh),
        "a note without words": ("no words for moe.nb4a", broken("de", lambda g: g["notes"].pop("moe.nb4a")), fresh),
        "a placeholder lost": ("other placeholders", broken("ru", lambda g: g.update(table_note=g["table_note"].replace("{until}", ""))), fresh),
        "a page too old": ("is relied on until", texts, fresh + datetime.timedelta(days=1)),
    }
    for where, phrases in KEEPS.items():
        for phrase in phrases:
            says[f"English without \"{phrase}\""] = (
                f"genuine.{where} does not say", broken("en", lambda g, w=where, p=phrase: g.update(
                    {w: json.loads(json.dumps(g[w], ensure_ascii=False).replace(p, ""))})), fresh)
    for name, (said, copy, day) in says.items():
        if not any(said in line for line in words(found, copy, day)):
            failed.append(f"{name}: not caught")
    if words(found, texts, fresh):
        failed.append(f"the words as they are: {words(found, texts, fresh)}")
    if failed:
        sys.exit("genuine-page.py self-test: " + "; ".join(failed))
    print(f"genuine-page.py self-test: {len(cases) + len(says)} broken copies caught")


def main(argv):
    if argv == ["--self-test"]:
        return self_test()
    apps, signers, sources, texts = load()
    found, bad = rows(apps, signers, sources)
    bad += words(found, texts)
    if bad:
        sys.exit("\n".join(bad))
    if len(argv) == 2 and argv[0] == "--site":
        write(Path(argv[1]), found, texts)
    elif argv:
        sys.exit(__doc__)
    print(f"genuine-page.py: {len({r['package'] for r in found})} apps, {len(found)} certificates, {len(LEFT_OUT)} left out")


if __name__ == "__main__":
    main(sys.argv[1:])
