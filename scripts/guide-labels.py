#!/usr/bin/env python3
"""The tools' own words in the seven languages of the website's translated guides (ADR 0041, "Limits": a translated page quotes
each tool's labels in its language from the tool's own files).

  scripts/guide-labels.py           reads them and writes site/guide-labels.tsv (network: GitHub, through gh)
  scripts/guide-labels.py --check   the same, and compares with the file instead of writing it

Run by hand when a guide is read again at a new version: CI has no need of it, and scripts/guides.py checks the file. A
label whose English is an Android string resource (guide-labels.tsv) is looked up by that resource's name in the tool's own
translation, at the guide's commit. Nothing is translated here: where the tool has no word of its own in a language, there
is no row, and the page quotes the English one, as the tool itself shows it. Labels that are not Android resources have
their translations in guide-labels.tsv already.
"""
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DATA = ROOT / "data/tools"
# Beside the website and not in data/tools: every file there goes into both editions and into the data pack.
OUT = ROOT / "site/guide-labels.tsv"
# The languages of the translated guides, each with the folders of an Android app's translation into it, the first that has a
# word winning, and the letters its words must have where they are not Latin.
LANGS = {
    "fr": ("fr|fr-rFR|b\\+fr", None),
    "de": ("de|de-rDE", None),
    "es": ("es|es-rES", None),
    "ru": ("ru|ru-rRU", re.compile("[\u0400-\u04ff]")),
    "zh": ("zh-rCN|b\\+zh\\+Hans|b\\+zh\\+Hans\\+CN|zh", re.compile("[\u4e00-\u9fff]")),
    "ar": ("ar|ar-r[A-Z]{2}", re.compile("[\u0600-\u06ff]")),
    "fa": ("fa|fa-rIR", re.compile("[\u0600-\u06ff]")),
}
SOURCE = re.compile(r"^https://github\.com/([^/]+/[^/]+)/blob/([0-9a-f]{40})/(.+)/values(-en)?/([^/]+\.xml)#L\d+")
HEAD = """# SPDX-License-Identifier: CC0-1.0
# The labels of guide-labels.tsv in the languages of the website's translated guides, as each tool's own translation has
# them at guides.tsv's commit: written by scripts/guide-labels.py, never by hand and never translated by the project. The app
# does not carry this file: it reads a label from the installed tool. The words are the tools' authors', as data/tools/LICENSE
# says of guide-labels.tsv, and the project claims no right in them. No row: the tool has no such word in that language, and
# the page quotes the English one.
# Columns: guide, key, lang and text as in guide-labels.tsv; source, the line that holds the text.
"""


def table(path):
    return [line.split("\t") for line in path.read_text(encoding="utf-8").splitlines() if line and not line.startswith("#")]


def gh(*args):
    """What GitHub's API answers, or None where it has no such thing; any other failure stops the run."""
    run = subprocess.run(["gh", "api", *args], capture_output=True, text=True)
    if run.returncode and "HTTP 404" not in run.stderr:
        raise SystemExit(f"gh api {args[0]}: {run.stderr.strip()}")
    return None if run.returncode else run.stdout


def unescape(text):
    """An Android string as the phone shows it: one line, its escapes undone."""
    text = re.sub(r"\s+", " ", text).strip()
    if len(text) > 1 and text[0] == text[-1] == '"':
        text = text[1:-1]
    text = re.sub(r"\\u([0-9a-fA-F]{4})", lambda m: chr(int(m[1], 16)), text)
    return re.sub(r"\\(.)", lambda m: " " if m[1] in "nt" else m[1], text).strip()


class Resources:
    """The string resources of one file: the text and the line of each name."""

    def __init__(self, xml):
        self.lines = xml.split("\n")
        self.strings, self.arrays = {}, {}
        for element in ET.fromstring(xml):
            if element.tag == "string":
                self.strings[element.get("name")] = "".join(element.itertext())
            elif element.tag == "string-array":
                self.arrays[element.get("name")] = ["".join(item.itertext()) for item in element]

    def line(self, tag, name, text):
        start = next(n for n, line in enumerate(self.lines) if re.search(rf"<{tag}\b[^>]*\bname=\"{re.escape(name)}\"", line))
        if tag == "string":
            return start + 1
        return next(n for n in range(start, len(self.lines)) if text.strip() in self.lines[n]) + 1

    def get(self, resource):
        """The text and the line of "string/NAME" or "array/NAME/INDEX", or None."""
        kind, name, *index = resource.split("/")
        if kind == "string":
            return (self.strings[name], self.line("string", name, "")) if name in self.strings else None
        items = self.arrays.get(name, [])
        if int(index[0]) >= len(items):
            return None
        text = items[int(index[0])]
        if text.strip().startswith("@string/"):
            return self.get(text.strip()[1:])
        return text, self.line("string-array", name, text)


def read():
    guides = {g[0]: g for g in table(DATA / "guides.tsv")}
    wanted = []
    for guide, key, lang, text, resource, source in table(DATA / "guide-labels.tsv"):
        if lang == "en" and resource != "-" and guides[guide][2] == "proxy":
            m = SOURCE.match(source)
            if not m:
                raise SystemExit(f"{guide} {key}: {source} is not a string resource's file")
            wanted.append((guide, key, text, resource, m[1], m[2], m[3], bool(m[4])))
    repositories = sorted({(w[4], w[5]) for w in wanted})
    with ThreadPoolExecutor(6) as pool:
        trees = dict(zip(repositories, pool.map(
            lambda r: gh(f"repos/{r[0]}/git/trees/{r[1]}?recursive=1", "--jq", ".tree[].path").split("\n"), repositories)))

    def files(w, lang):
        """The tool's files of [lang] beside the English one, in LANGS' order; where English is itself a translation
        (values-en), the default files too, if their letters can tell that they are in that language."""
        folder, (names, letters) = re.escape(w[6]), LANGS[lang]
        found = [p for name in names.split("|") for p in trees[w[4], w[5]] if re.fullmatch(rf"{folder}/values-{name}/[^/]+\.xml", p)]
        return found + ([p for p in trees[w[4], w[5]] if re.fullmatch(rf"{folder}/values/[^/]+\.xml", p)] if w[7] and letters else [])

    needed = sorted({(w[4], w[5], p) for w in wanted for lang in LANGS for p in files(w, lang)})
    with ThreadPoolExecutor(6) as pool:
        texts = dict(zip(needed, pool.map(
            lambda n: gh(f"repos/{n[0]}/contents/{n[2]}?ref={n[1]}", "-H", "Accept: application/vnd.github.raw"), needed)))
    parsed = {n: Resources(t) for n, t in texts.items() if "<resources" in t}
    rows = []
    for w in wanted:
        for lang, (_, letters) in LANGS.items():
            for path in files(w, lang):
                found = parsed[w[4], w[5], path].get(w[3]) if (w[4], w[5], path) in parsed else None
                text = unescape(found[0]) if found else ""
                if not text or text == w[2] or letters and not letters.search(text):
                    continue
                if len(text) > 80 or "\t" in text:
                    raise SystemExit(f"{w[0]} {w[1]} {lang}: '{text}' is not a label")
                rows.append("\t".join((w[0], w[1], lang, text, f"https://github.com/{w[4]}/blob/{w[5]}/{path}#L{found[1]}")))
                break
    return HEAD + "\n".join(rows) + "\n"


def main(argv):
    if argv[1:] not in ([], ["--check"]):
        print(__doc__, file=sys.stderr)
        return 2
    new = read()
    if argv[1:]:
        if OUT.read_text(encoding="utf-8") != new:
            print(f"{OUT.relative_to(ROOT)} is not what the tools' sources say: run scripts/guide-labels.py", file=sys.stderr)
            return 1
    else:
        OUT.write_text(new, encoding="utf-8")
    print(f"{OUT.relative_to(ROOT)}: {len(table(OUT))} labels")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
