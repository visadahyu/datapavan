#!/usr/bin/env bash
# The test of adb-ui.sh's questions to a screen (screen_has, screen_has_holding, has_id, selected_id) and of `installed`: no device, adb stubbed. The
# stub writes its answer in two parts with a moment between them, as adb does with one longer than it takes at once, and what is
# asked for stands in the first: a `grep -q` that ends there closes the pipe under the second part, and pipefail calls the find a
# failure. And a text with a quotation mark in it stands between single quotes in Android 15's dumps: in CI runs 51873124287 and
# 51879649557 such a sentence, which was on the screen, was not found in forty swipes.
#
#   scripts/screen-has-test.sh [path/to/adb-ui.sh]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/adb-ui.sh
. "${1:-$ROOT/scripts/adb-ui.sh}"
dump_screen() { [ "$SCREEN" != none ]; }
FILL=$(head -c 90000 /dev/zero | tr '\0' a)
adb() {
    case "$*" in
        "shell cat $DUMP") echo '<node text="Names get no answer now" resource-id="names" checked="false" selected="true" />' ;;
        "shell pm path here") echo "package:/data/app/base.apk" ;;
        "shell pm path away") return 1 ;;
        *) echo "screen-has-test.sh: adb was asked for: $*" >&2; exit 2 ;;
    esac
    echo "<node text='A \"switch\" is on now' resource-id=\"quoted\" selected=\"false\" />"
    sleep 0.05
    echo "<node text=\"$FILL\" resource-id=\"end\" selected=\"false\" />"
}
failed=0
asks() { # $1 the status wanted, then the question
    local want=$1 got=0
    shift
    "$@" || got=$?
    [ "$got" = "$want" ] || { echo "screen-has-test.sh: \"$*\" ended with $got, not $want" >&2; failed=1; }
}
# A find in the first part of what a slow writer sends, and no find: through the pipe, as the checks ask it.
slow() { echo "left-out-turn none waits false"; sleep 0.05; echo "$FILL"; }
piped() { slow | tr -d '\r' | grep_whole "$@"; }
asks 0 piped -q '^left-out-turn none'
asks 0 piped -qxF 'left-out-turn none waits false'
asks 1 piped -q '^routes'
SCREEN=shown
asks 0 screen_has "Names get no answer"
asks 1 screen_has "get no answer"
asks 0 screen_has 'A "switch" is on'
asks 1 screen_has '"switch" is on'
asks 0 screen_has_holding "no answer now"
asks 0 screen_has_holding 'switch" is on now'
asks 0 screen_has_holding '\(no such words\|is on now\)'
asks 1 screen_has_holding "no such words"
asks 0 has_id names
asks 1 has_id name
asks 0 selected_id names
asks 1 selected_id end
asks 0 installed here
asks 1 installed away
SCREEN=none
asks 1 screen_has "Names get no answer"
asks 1 has_id names
asks 1 selected_id names
# No check that sources adb-ui.sh pipes into a `grep -q` of its own, but in a `sh -c`, which has no pipefail.
while IFS= read -r file; do
    if found=$(grep -nE '\| *grep -[a-zA-Z]*q' "$file" | grep -vE '^[0-9]+: *#|sh -c "'); then
        echo "screen-has-test.sh: $file pipes into grep -q, which can call a find none: use grep_whole" >&2
        echo "$found" | cut -c1-160 >&2
        failed=1
    fi
done < <(grep -lE '^[^#]*(\.|source) .*adb-ui\.sh' "$ROOT"/scripts/*.sh)
[ "$failed" = 0 ] || exit 1
echo "ok: a screen's texts, tags and tabs are read whole before they are searched"
