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

# The screen is 1080 x 2400 and shows the list from 136 to 2337. $T/list has a line "TAG TOP BOTTOM" for each button, in
# the list's own pixels; $T/at is where the list stands, $T/long its length, $T/fails how many dumps are not written from
# the dump numbered $T/fail_from on, $T/looks how many were asked for, $T/lose which of the list's moves is lost, $T/moves
# how many were made, $T/taps what each tap met.
TOP=136
FOOT=2337
move() {
    local at end moves
    moves=$(($(cat "$T/moves") + 1))
    echo "$moves" >"$T/moves"
    [ "$moves" != "$(cat "$T/lose")" ] || return 0
    end=$(($(cat "$T/long") - (FOOT - TOP)))
    at=$(($(cat "$T/at") + $1))
    [ "$at" -le "$end" ] || at=$end
    [ "$at" -ge 0 ] || at=0
    echo "$at" >"$T/at"
}
draw() {
    local at tag top bottom
    at=$(cat "$T/at")
    printf '<hierarchy><node scrollable="true" bounds="[0,%s][1080,%s]" />' "$TOP" "$FOOT"
    # A text that names the list's place, so that two places of it never read the same.
    printf '<node text="line %s" bounds="[63,%s][500,%s]" />' "$at" "$TOP" "$((TOP + 50))"
    while read -r tag top bottom; do
        top=$((top - at + TOP))
        bottom=$((bottom - at + TOP))
        if [ "$bottom" -le "$TOP" ] || [ "$top" -ge $((FOOT + 126)) ]; then continue; fi
        # One just under the list's edge is listed with empty bounds, as on Android 10.
        if [ "$top" -ge "$FOOT" ]; then top=0 bottom=0; fi
        [ "$bottom" = 0 ] || [ "$bottom" -le "$FOOT" ] || bottom=$FOOT
        [ "$bottom" = 0 ] || [ "$top" -ge "$TOP" ] || top=$TOP
        printf '<node resource-id="%s" bounds="[%s,%s][%s,%s]" />' "$tag" $((bottom ? 63 : 0)) "$top" $((bottom ? 600 : 0)) "$bottom"
    done <"$T/list"
    printf '</hierarchy>'
}
tapped() {
    local at y=$1 tag top bottom
    at=$(cat "$T/at")
    # The gesture bar takes a tap at the screen's bottom edge.
    if [ "$y" -gt 2200 ]; then echo "bar" >>"$T/taps"; return; fi
    while read -r tag top bottom; do
        if [ $((top - at + TOP)) -le "$y" ] && [ $((bottom - at + TOP)) -ge "$y" ]; then echo "$tag" >>"$T/taps"; return; fi
    done <"$T/list"
    echo "nothing" >>"$T/taps"
}
adb() {
    local looks way
    [ "$1" = shell ] && shift
    case "$*" in
        "wm size") echo "Physical size: 1080x2400" ;;
        "getprop ro.build.version.sdk") echo 35 ;;
        "input") echo "motionevent <DOWN|UP|MOVE|CANCEL> <x> <y>" ;;
        "rm -f "*"uiautomator dump"*)
            looks=$(($(cat "$T/looks") + 1))
            echo "$looks" >"$T/looks"
            : >"$T/screen"
            if [ "$looks" -ge "$(cat "$T/fail_from")" ] && [ "$looks" -lt $(($(cat "$T/fail_from") + $(cat "$T/fails"))) ]; then return 1; fi
            draw >"$T/screen"
            ;;
        "cat $DUMP") cat "$T/screen" ;;
        "input swipe "*)
            # shellcheck disable=SC2086 # the words of the command are its arguments
            set -- $*
            way=$(($4 - $6))
            [ "${7:-300}" -ge 1000 ] || way=$((way * 3))
            move "$way"
            ;;
        "input motionevent DOWN"*)
            way=$(sed 's/.*DOWN [0-9]* \([0-9]*\);.*UP [0-9]* \([0-9]*\)$/\1 - \2/' <<<"$*")
            move $((way))
            ;;
        "input tap "*) tapped "${!#}" ;;
        *) echo "tap-tag-test.sh: adb was asked for \"$*\"" >&2; return 1 ;;
    esac
}
sleep() { :; }

failed=0
# $1 the case, $2 the tag, $3 the list's length, $4 what the taps must have met ("" for no tap), $5 the status wanted, $6
# the most dumps it may ask for, then the list's lines; FAIL_FROM, FAILS and LOSE set for the call.
try() {
    local name=$1 tag=$2 want=$4 want_status=$5 most=$6 status=0 left
    echo "$3" >"$T/long"
    shift 6
    printf '%s\n' "$@" >"$T/list"
    echo 0 >"$T/at"
    echo 0 >"$T/looks"
    echo 0 >"$T/moves"
    echo "${LOSE:-0}" >"$T/lose"
    echo "${FAIL_FROM:-0}" >"$T/fail_from"
    echo "${FAILS:-0}" >"$T/fails"
    : >"$T/taps"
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
