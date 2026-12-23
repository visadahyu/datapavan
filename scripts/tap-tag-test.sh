#!/usr/bin/env bash
# The test of verify-wireguard-import.sh's tap_tag, which finds a button on the network screen and taps it: no device, adb
# stubbed over a made-up list. A swipe shorter than a second flings the list by three times the finger's way, as a slow
# emulator did on CI run 51278494701; a drag that stands still before it lifts moves it by the finger's way alone. The
# function is taken from the check itself, or from the file $1, so that an older one can be tried.
#
#   scripts/tap-tag-test.sh [path/to/verify-wireguard-import.sh]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CHECK="${1:-$ROOT/scripts/verify-wireguard-import.sh}"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"
for name in tap_tag id_bounds; do
    body=$(sed -n "/^$name() {\$/,/^}\$/p" "$CHECK")
    [ -n "$body" ] || { echo "tap-tag-test.sh: no $name in $CHECK" >&2; exit 1; }
    eval "$body"
done
T=$(mktemp -d)
trap 'rm -rf "${T:?}"' EXIT
CHECK_DUMPS=$T/dumps
mkdir "$CHECK_DUMPS"
SEARCHES=0
LAST_TAP=""

# shellcheck source=scripts/made-up-list.sh
. "$ROOT/scripts/made-up-list.sh"

failed=0
# $1 the case, $2 the tag, $3 the list's length, $4 what the taps must have met ("" for no tap), $5 the status wanted, $6
# the most dumps it may ask for, then the list's lines; FAIL_FROM, FAILS and LOSE set for the call.
try() {
    local name=$1 tag=$2 want=$4 want_status=$5 most=$6 status=0 left
    local long=$3
    shift 6
    list_is "$long" "$@"
    rm -f "${CHECK_DUMPS:?}"/*.xml
    tap_tag "$tag" 2>"$T/said" || status=$?
    left=$(find "$CHECK_DUMPS" -name '*.xml' | wc -l)
    if [ "$status" != "$want_status" ] || [ "$(paste -sd ' ' "$T/taps")" != "$want" ] || [ "$(cat "$T/looks")" -gt "$most" ] ||
        { [ "$want_status" = 0 ] && [ "$left" != 0 ]; } || { [ "$want_status" != 0 ] && [ "$left" = 0 ]; }; then
        echo "tap-tag-test.sh: $name: status $status (wanted $want_status), tapped \"$(paste -sd ' ' "$T/taps")\" (wanted \"$want\")," \
            "$(cat "$T/looks") dumps (at most $most), $left kept; it said: $(cat "$T/said")" >&2
        failed=1
    fi
}
# Run 51278494701's: the first configuration's Remove between two places a fling stops at, the second's further down.
try "a button a fling passes" remove-1 20000 remove-1 0 40 "remove-1 6000 6126" "remove-2 7300 7426"
try "a button on the first screen" add-file 20000 add-file 0 1 "add-file 900 1026"
try "a button under the gesture bar" way 20000 way 0 2 "way 2060 2186"
try "a button listed with empty bounds" let-go 20000 let-go 0 3 "again 2060 2186" "let-go 2210 2336"
try "the list's last button" allow 5000 allow 0 6 "allow 4600 4726"
try "the list's last button, which cannot be moved up" allow 5000 allow 0 6 "allow 4687 4813"
LOSE=2 try "a move that was lost" remove-1 20000 remove-1 0 40 "remove-1 6000 6126"
# Seen from the fifth and the sixth place alone; three dumps in a row not written must not carry the list past it.
FAIL_FROM=5 FAILS=3 try "dumps that were not written" remove-1 20000 remove-1 0 40 "remove-1 6300 6426"
try "no such button, to the foot and no further" remove-9 9000 "" 1 10 "remove-1 6000 6126"
[ "$failed" = 0 ] || { echo "tap-tag-test.sh: FAILED" >&2; exit 1; }
echo "tap-tag-test.sh: passed"
