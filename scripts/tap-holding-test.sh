#!/usr/bin/env bash
# The test of adb-ui.sh's tap_holding, which finds a row of the network part's "Now" by a text it holds and taps it: no
# device, adb stubbed over a made-up list (made-up-list.sh). On CI run 51326479041 the row stood one screen down.
#
#   scripts/tap-holding-test.sh [path/to/adb-ui.sh]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/adb-ui.sh
. "${1:-$ROOT/scripts/adb-ui.sh}"
T=$(mktemp -d)
trap 'rm -rf "${T:?}"' EXIT
# shellcheck source=scripts/made-up-list.sh
. "$ROOT/scripts/made-up-list.sh"

failed=0
# $1 the case, $2 the list's length, $3 what the taps must have met ("" for no tap), $4 the status wanted, $5 the most dumps
# it may ask for, then the list's lines; START, FAIL_FROM, FAILS and LOSE set for the call.
try() {
    local name=$1 long=$2 want=$3 want_status=$4 most=$5 status=0
    shift 5
    list_is "$long" "$@"
    tap_holding com.android.shell 2>"$T/said" || status=$?
    if [ "$status" != "$want_status" ] || [ "$(paste -sd ' ' "$T/taps")" != "$want" ] || [ "$(cat "$T/looks")" -gt "$most" ] ||
        { [ "$want_status" != 0 ] && ! grep -q 'nothing that holds com.android.shell' "$T/said"; }; then
        echo "tap-holding-test.sh: $name: status $status (wanted $want_status), tapped \"$(paste -sd ' ' "$T/taps")\" (wanted \"$want\")," \
            "$(cat "$T/looks") dumps (at most $most); it said: $(cat "$T/said")" >&2
        failed=1
    fi
}
ROW=com.android.shell
try "a row on the first screen" 20000 $ROW 0 1 "$ROW 900 942"
# The run's: 2,320 pixels down a screen that shows 2,201.
try "a row one screen down" 4000 $ROW 0 4 "other 900 942" "$ROW 2320 2362"
try "a row a fling passes" 20000 $ROW 0 12 "$ROW 6000 6042"
try "a row at the list's foot" 5000 $ROW 0 8 "$ROW 4600 4726"
try "a row at the list's foot, which cannot be moved up" 5000 $ROW 0 8 "$ROW 4687 4813"
try "a row under the gesture bar" 20000 $ROW 0 2 "$ROW 2100 2186"
try "a row listed with empty bounds" 20000 $ROW 0 4 "$ROW 2210 2336"
START=3000 try "a row above where the list stands" 9000 $ROW 0 3 "$ROW 900 942"
LOSE=20 try "a move that was lost" 20000 $ROW 0 14 "$ROW 6000 6042"
FAIL_FROM=3 FAILS=3 try "dumps that were not written" 20000 $ROW 0 12 "$ROW 2320 2362"
try "no such row, to the foot and no further" 9000 "" 1 12 "com.android.shel 900 942"
[ "$failed" = 0 ] || { echo "tap-holding-test.sh: FAILED" >&2; exit 1; }
echo "tap-holding-test.sh: passed"
