#!/usr/bin/env bash
# Holds scripts/app-account.sh's reading of the page "This app does not work" (ADR 0073) to screens made up for it, with no phone: the page's own parts
# alone, in their order, each once over the dumps of a walk, a button's text from inside it, no isolates; and the judgements red where they should be.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
grep_whole() { local all; all=$(cat); grep "$@" <<<"$all"; }
# As in the check, where it ends it: each judgement runs in a shell of its own.
fail() { echo "$*" >"$T/said"; exit 1; }
red() { ! ("$@") >/dev/null; }
good() { ("$@") >/dev/null || bad "red on a good page: $(cat "$T/said")"; }
# shellcheck source=scripts/app-account.sh
. "$ROOT/scripts/app-account.sh"
bad() { echo "app-account-test.sh: $*" >&2; exit 1; }

screen() { printf '<hierarchy><node resource-id="history" text="">%s</node></hierarchy>' "$2" >"$T/$1.xml"; }
node() { printf '<node resource-id="%s" text="%s" />' "$1" "$2"; }
isolated=$'\u206814:12\u2069'
screen 1 "$(node "" "This app does not work")$(node saw-app "This app tried 2 places. No data came back from any of them.")$(node org.example:id/saw-app "Datapavan saw this from ${isolated} to ${isolated}.")"
screen 2 "$(node saw-app "Datapavan saw this from ${isolated} to ${isolated}.")$(node saw-app "The network, the app&apos;s server, a tool or the app itself can be the cause. Datapavan cannot tell which.")<node resource-id=\"saw-again\" text=\"\">$(node "" "Look again")</node>"
echo "<cut" >"$T/3.xml"
screen 4 "$(node not-working-says "Nothing.")$(node history-entry "blocked.example")"
ACCOUNT=$(account_lines "$T"/{1,2,3,4,5}.xml)
wanted="saw-app: This app tried 2 places. No data came back from any of them.
saw-app: Datapavan saw this from 14:12 to 14:12.
saw-app: $ACCOUNT_CANNOT
saw-again: Look again
not-working-says: Nothing."
[ "$ACCOUNT" = "$wanted" ] || bad "the page reads as: $ACCOUNT"
good account_first "This app tried 2 places. No data came back from any of them."
good account_begins "saw-app: *"
red account_begins "saw-phone: *" || bad "a page that begins with the app passes for one that begins with the phone"
good account_says "14:12"
good account_never_says "blocked.example"
good account_blames_nobody
red account_first "Datapavan saw this from 14:12 to 14:12." || bad "another sentence passes for the first"
red account_says "Nothing at all" || bad "what is not there is said"
red account_never_says "Look again" || bad "what is there is not said"
for word in "was blocked" "a Filter" "refused" "answers.account.home.arpa"; do
    ACCOUNT="$wanted
saw-phone: It $word."
    red account_blames_nobody || bad "\"$word\" passes"
done
ACCOUNT="saw-app: Something."
red account_blames_nobody || bad "a page that does not say that it cannot tell passes"
# The words that the steps look for stand in the app.
python3 -I - "$ROOT" "$ROOT/scripts/app-account.sh" <<'PY' || bad "the steps look for words that the app does not have"
import re, sys
import xml.etree.ElementTree as ET
values = sys.argv[1] + "/android/network/src/main/res/values/"
import os
texts = []
for name in ("strings.xml", "strings_untranslated.xml"):
    if os.path.exists(values + name):
        texts += ["".join(e.itertext()).replace("\\'", "'").replace('\\"', '"') for e in ET.parse(values + name).getroot().iter() if e.tag in ("string", "item")]
shown = [re.sub(r"%\d\$[ds]", "", t) for t in texts]
source = open(sys.argv[2], encoding="utf-8").read()
asked = re.findall(r'^ACCOUNT_(?:LATE|CANNOT|OFF)="(.*)"$', source, re.M) + re.findall(r'account_(?:first|says|never_says) "(?:[a-z-]+: )?([^"$]+)"', source)
assert len(asked) >= 11, asked
# Of two sentences that stand as one text, each.
missing = [s for a in asked for s in re.split(r"(?<=\.) ", a) if not any(re.sub(r"\d+", "", s) in t for t in shown)]
sys.exit(f"not in the app's words: {missing}" if missing else 0)
PY
echo "ok: app-account-test.sh"
