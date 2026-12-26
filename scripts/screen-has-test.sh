#!/usr/bin/env bash
# The test of adb-ui.sh's questions to a screen (screen_has, has_id, selected_id) and of `installed`: no device, adb stubbed. The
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
SCREEN=shown
asks 0 screen_has "Names get no answer"
asks 1 screen_has "get no answer"
asks 0 screen_has 'A "switch" is on'
asks 1 screen_has '"switch" is on'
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
[ "$failed" = 0 ] || exit 1
echo "ok: a screen's texts, tags and tabs are read whole before they are searched"
