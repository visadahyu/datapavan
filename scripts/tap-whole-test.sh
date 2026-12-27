#!/usr/bin/env bash
# The test of adb-ui.sh's tap_whole_id: no device, adb stubbed, a screen of 1080 by 2400. The element stands whole on the screen, or
# only its top pixels do (CI runs 51631735068 and 51668848340), or it is just below the screen's foot, where the dump has it with an
# empty place: in CI run 52101487227 (Android 12) that counted as whole, and there was nothing to tap.
#
#   scripts/tap-whole-test.sh [path/to/adb-ui.sh]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/adb-ui.sh
. "${1:-$ROOT/scripts/adb-ui.sh}"
sleep() { :; }
dump_screen() { :; }
DONE=$(mktemp)
trap 'rm -f "$DONE"' EXIT
# The element's place in the first dump and after one swipe.
FIRST="" THEN='[63,1520][506,1646]'
adb() {
    case "$*" in
        "shell cat $DUMP") echo "<node text=\"\" resource-id=\"item\" bounds=\"$(if grep -q '^swipe' "$DONE"; then echo "$THEN"; else echo "$FIRST"; fi)\" />" ;;
        "shell wm size") echo "Physical size: 1080x2400" ;;
        "shell input swipe "*) echo "swipe" >>"$DONE" ;;
        "shell input tap "*) echo "tap $4 $5" >>"$DONE" ;;
        *) echo "tap-whole-test.sh: adb was asked for: $*" >&2; exit 2 ;;
    esac
}
failed=0
does() { # $1 what the case is, $2 its first place, $3 what is to be done, one word a line
    local got status=0
    : >"$DONE"
    FIRST=$2
    tap_whole_id item || status=$?
    got=$(paste -sd' ' "$DONE")
    if [ "$status" != 0 ] || [ "$got" != "$3" ]; then
        echo "tap-whole-test.sh: $1: status $status, '$got', not '$3'" >&2
        failed=1
    fi
}
does "whole on the screen" '[63,1797][383,1923]' "tap 223 1860"
does "its top alone at the foot" '[63,2259][383,2274]' "swipe tap 284 1583"
does "just below the foot, with an empty place" '[0,0][0,0]' "swipe tap 284 1583"
[ "$failed" = 0 ] || exit 1
echo "tap-whole-test.sh: an element is tapped once it is whole on the screen, in 3 cases"
