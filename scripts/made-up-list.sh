#!/usr/bin/env bash
# A made-up scrolling list behind a stubbed adb, for the tests of what finds an element on a screen and taps it
# (tap-tag-test.sh, tap-holding-test.sh). Sourced once adb-ui.sh is, with a scratch folder in $T.
# The screen is 1080 x 2400 and shows the list from 136 to 2337. $T/list has a line "TAG TOP BOTTOM" for each button, in
# the list's own pixels, shown with its TAG as resource-id and as text, between the isolates a package name has; $T/at is where the list stands, $T/long its length, $T/fails how many dumps are not written from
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
        printf '<node text="\xe2\x81\xa6%s\xe2\x81\xa9" resource-id="%s" bounds="[%s,%s][%s,%s]" />' "$tag" "$tag" $((bottom ? 63 : 0)) "$top" $((bottom ? 600 : 0)) "$bottom"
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
        *) echo "$(basename "$0"): adb was asked for \"$*\"" >&2; return 1 ;;
    esac
}
sleep() { :; }
# The list of the length $1 with the lines after it, at the place $START (its top), nothing done to it yet; FAIL_FROM, FAILS
# and LOSE are set for the call.
list_is() {
    echo "$1" >"$T/long"
    shift
    printf '%s\n' "$@" >"$T/list"
    echo "${START:-0}" >"$T/at"
    echo 0 >"$T/looks"
    echo 0 >"$T/moves"
    echo "${LOSE:-0}" >"$T/lose"
    echo "${FAIL_FROM:-0}" >"$T/fail_from"
    echo "${FAILS:-0}" >"$T/fails"
    : >"$T/taps"
}
