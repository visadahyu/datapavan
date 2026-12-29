#!/usr/bin/env bash
# A text field stands clear of the keyboard while its user types in it (`ui.clearOfKeyboard`): on Android 15 the custom resolver's address stayed under
# the keyboard once it was tapped, and what was typed could not be seen (docs/ci-flakes.md, 2026-12-28). In Datapavan Advanced's network screen, the
# longest page with fields, the two fields of the user's own resolver are tapped by turns, so that each tap gives the focus anew with the keyboard away:
# with the field across the keyboard's edge to be, just under it, further under, and at the page's lowest; each with Android's animations off, as "Remove
# animations" and GitHub's emulators have them, and on. After each tap, and again after a word is typed, the whole field is on the page above the keyboard, with the word in it.
# Every place is tried before the check says which failed. Nothing is saved: the resolver is never tested.
#
# It tests the Advanced that smoke-network.sh, before it in the network shard, installed, and installs nothing itself.
#
#   scripts/verify-fields.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PKG=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
SCALES="window_animation_scale transition_animation_scale animator_duration_scale"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

[ -n "${ANDROID_SERIAL:-}" ] || { echo "set ANDROID_SERIAL to the emulator's serial" >&2; exit 2; }
is_emulator || { echo "verify-fields.sh runs on an emulator only" >&2; exit 2; }
installed "$PKG" || { echo "verify-fields.sh: $PKG is not installed; run smoke-network.sh first" >&2; exit 2; }

declare -A had
for key in $SCALES; do had[$key]=$(adb shell settings get global "$key" </dev/null | tr -d '\r'); done
had_keyboard=$(adb shell settings get secure show_ime_with_hard_keyboard </dev/null | tr -d '\r')
scales() {
    local key
    for key in $SCALES; do adb shell settings put global "$key" "$1" </dev/null; done
}
# Puts back the setting $2 of the namespace $1 as it was: $3, or nothing where Android said "null".
put_back() {
    if [ "$3" = null ]; then adb shell settings delete "$1" "$2" </dev/null >/dev/null; else adb shell settings put "$1" "$2" "$3" </dev/null; fi
}
cleanup() {
    local key
    adb shell am force-stop "$PKG" </dev/null >/dev/null 2>&1 || true
    for key in $SCALES; do put_back global "$key" "${had[$key]}" 2>/dev/null || true; done
    put_back secure show_ime_with_hard_keyboard "$had_keyboard" 2>/dev/null || true
    adb shell pm clear "$PKG" </dev/null >/dev/null 2>&1 || true
}
check_evidence_on cleanup
fail() {
    check_failed "$*"
    echo "FIELDS CHECK FAILED: $*" >&2
    adb logcat -d -b crash </dev/null 2>/dev/null | tail -30 >&2 || true
    exit 1
}
ok() { echo "ok: $*"; }

# A new dump read whole: PAGE_TOP and PAGE_BOTTOM of the scrolling page, which ends at the keyboard while it shows, and for the field tagged $1 its
# middle across (X), TOP, BOTTOM and TEXT, all empty where the dump does not hold it.
look() {
    local read
    dump_screen || return 1
    read=$(adb shell cat "$DUMP" </dev/null | python3 -I -c '
import re, sys
page, field = None, ()
for node in re.findall(r"<node [^>]*>", sys.stdin.read()):
    left, top, right, bottom = map(int, re.findall(r"-?\d+", re.search(r" bounds=\"([^\"]*)\"", node)[1]))
    if " scrollable=\"true\"" in node and (page is None or bottom - top > page[1] - page[0]):
        page = (top, bottom)
    if " resource-id=\"%s\"" % sys.argv[1] in node:
        field = ((left + right) // 2, top, bottom, re.sub(r"\s", "_", re.search(r" text=\"([^\"]*)\"", node)[1]))
if page is None:
    sys.exit(1)
print(*page, *field)' "$1") || return 1
    read -r PAGE_TOP PAGE_BOTTOM X TOP BOTTOM TEXT <<<"$read"
}
# Drags the page by $1 px, down, or up where negative, 500 at most; the first 21 px are Android's touch slop. It may glide some px further, which
# put_at reads and mends.
drag() {
    local by=$1 middle=$(((PAGE_TOP + PAGE_BOTTOM) / 2))
    [ "$by" -le 500 ] || by=500
    [ "$by" -ge -500 ] || by=-500
    if [ "$by" -gt 0 ]; then by=$((by + 21)); else by=$((by - 21)); fi
    adb shell input swipe 540 $((middle - by / 2)) 540 $((middle + by / 2)) 700 </dev/null
    sleep 0.5
}
# Puts the top of the field $1 at $2 px, within 12, the keyboard away.
put_at() {
    local _
    for _ in $(seq 1 12); do
        look "$1" || return 1
        if [ -z "$TOP" ]; then
            drag -400
            continue
        fi
        [ $((TOP - $2)) -gt 12 ] || [ $((TOP - $2)) -lt -12 ] || return 0
        drag $(($2 - TOP))
    done
    return 1
}
keyboard_shows() { look "$1" && [ "$PAGE_BOTTOM" -lt $((FULL - 300)) ]; }
keyboard_away() { look "$1" && [ "$PAGE_BOTTOM" -eq "$FULL" ]; }
# The field as last looked at is on the page in its whole height.
whole() { [ -n "$TOP" ] && [ "$TOP" -ge "$PAGE_TOP" ] && [ "$BOTTOM" -le "$PAGE_BOTTOM" ] && [ $((BOTTOM - TOP)) -ge "$HEIGHT" ]; }
where_now() { if [ -n "$TOP" ]; then echo "at $TOP to $BOTTOM"; else echo "not on the page"; fi; }

missed=()
rounds=0
# Taps the field $1 with its top at $2 px, which $3 names, and types a word in it; the keyboard is away before and after.
try() {
    local field=$1 place=$2 where=$3 word at said=""
    rounds=$((rounds + 1))
    word=w$rounds
    put_at "$field" "$place" || fail "$field could not be put at $place ($where)"
    at="$TOP to $BOTTOM"
    adb shell input tap "$X" $(((TOP + BOTTOM) / 2)) </dev/null
    within 10 keyboard_shows "$field" || fail "the keyboard did not come for $field ($where)"
    KEYBOARD=$PAGE_BOTTOM
    # The page has a second more to come to rest.
    if ! whole; then
        sleep 1
        look "$field" || fail "the screen could not be read after the tap ($where)"
        whole || said="after the tap $(where_now)"
    fi
    adb shell input text "$word" </dev/null
    sleep 1
    look "$field" || fail "the screen could not be read after a word was typed ($where)"
    { whole && [[ $TEXT == *"$word"* ]]; } || said+="${said:+, }with a word typed $(where_now), holding '$TEXT'"
    echo "  $field, $where: tapped at $at, the keyboard from $KEYBOARD: ${said:-in view}"
    [ -z "$said" ] || missed+=("$field, $where: $said")
    adb shell input keyevent KEYCODE_BACK </dev/null
    within 10 keyboard_away "$field" || fail "the keyboard did not go ($where)"
}

run_mark=$(log_mark)
clear_data "$PKG" || fail "the data of $PKG was not cleared"
profile_off "$PKG"
adb shell settings put secure show_ime_with_hard_keyboard 1 </dev/null
adb shell input keyevent KEYCODE_WAKEUP </dev/null
start_w -n "$PKG/$NETWORK_SCREEN" >/dev/null
tap_text "Your own resolver" || fail "the user's own resolver could not be chosen"
within 10 scroll_to_id dns-custom-at || fail "no field for the resolver's address"
look dns-custom-at || fail "the network screen could not be read"
FULL=$PAGE_BOTTOM
HIGH=$((PAGE_TOP + (FULL - PAGE_TOP) / 5))
put_at dns-custom-at "$HIGH" || fail "the resolver's field could not be put high on the page"
HEIGHT=$((BOTTOM - TOP))
for scale in 0 1; do
    scales "$scale"
    echo "== Android's animations at $scale"
    # Nine taps and nine for the two fields by turns: the first of the second nine is of the field that was not tapped last.
    fields=(dns-custom-at dns-custom-addresses)
    [ "$scale" = 0 ] || fields=(dns-custom-addresses dns-custom-at)
    try "${fields[0]}" "$HIGH" "high on the page, animations $scale"
    for place in edge near under lowest; do
        for field in "${fields[1]}" "${fields[0]}"; do
            case $place in
                edge) try "$field" $((KEYBOARD - HEIGHT / 2)) "across the keyboard's edge, animations $scale" ;;
                near) try "$field" $((KEYBOARD + 20)) "just under the keyboard's edge, animations $scale" ;;
                under) try "$field" $((KEYBOARD + 120)) "under the keyboard, animations $scale" ;;
                lowest) try "$field" $((FULL - HEIGHT - 40)) "at the page's lowest, animations $scale" ;;
            esac
        done
    done
done
[ ${#missed[@]} -eq 0 ] || fail "${#missed[@]} of $rounds taps left the field out of view: $(printf '%s | ' "${missed[@]}")"
no_crash_since "$run_mark" || fail "$(crash_said $? verify-fields.sh "$PKG")"
ok "in $rounds taps the field stood whole above the keyboard with what was typed in it, at every place, with Android's animations on and off"
