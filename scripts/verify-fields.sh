#!/usr/bin/env bash
# A text field stays in view while its user types in it, in Datapavan Advanced's network screen, the longest page with fields: the two fields of the
# user's own resolver.
# - They are tapped by turns, so that each tap gives the focus anew with the keyboard away: with the field across the keyboard's edge to be, just under
#   it, further under, and at the page's lowest; each with Android's animations off, as "Remove animations" and GitHub's emulators have them, and on.
#   After each tap, and again after a word is typed, the whole field is on the page above the keyboard, with the word in it. Every place is tried before
#   the check says which failed.
# - What stands above the field grows, and shrinks again, after the last letter, and the field stays where it was (`heldWhileTyped`): on Android 15 a
#   text that grew by itself a second after the tap had pushed it under the keyboard (docs/ci-flakes.md, 2026-12-28). The VPN is on for this part, and
#   Android's strict Private DNS, set and taken off, is what changes the text, which the check then finds on the page.
# Nothing is saved: the resolver is never tested.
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
had_dns_mode=$(adb shell settings get global private_dns_mode </dev/null | tr -d '\r')
had_dns_host=$(adb shell settings get global private_dns_specifier </dev/null | tr -d '\r')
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
    put_back global private_dns_mode "$had_dns_mode" 2>/dev/null || true
    put_back global private_dns_specifier "$had_dns_host" 2>/dev/null || true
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
moved=()
rounds=0
changes=0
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

# Android's Private DNS as the network part has it: $1, "strict dns.google" or "plain", with its text on the network screen, which is drawn from it.
private_dns_is() { [ "$(network_service_says "$PKG" | sed -n 's/^ *private-dns //p')" = "$1" ]; }
private_dns_set() {
    if [ "$1" = plain ]; then
        adb shell settings put global private_dns_mode off </dev/null
    else
        adb shell settings put global private_dns_specifier "${1#strict }" </dev/null
        adb shell settings put global private_dns_mode hostname </dev/null
    fi
    # Android itself has named a provider for up to a minute after the setting was gone (scripts/verify-network.sh).
    within 75 private_dns_is "$1" || fail "the network part does not read Private DNS as $1 but as '$(network_service_says "$PKG" | sed -n 's/^ *private-dns //p')'; Android names '$(adb shell dumpsys connectivity </dev/null | tr -d '\r' | grep -oE 'PrivateDnsServerName: [^ ]+' | paste -sd ' ')'"
}
# What the names' section says of where names go, in SAYS: strict (Private DNS takes them) or plain (one of its own lines); and in ROOM how many px that
# takes, from the section's title down to the choice of a resolver under it. Fails where one screen never held both.
names_say() {
    local read _
    scroll_to "How apps that go directly look up names" || fail "the names' section was not found"
    for _ in 1 2 3 4; do
        if dump_screen && read=$(adb shell cat "$DUMP" </dev/null | python3 -I -c '
import re, sys
from xml.etree import ElementTree
texts = [(n.get("text"), int(re.findall(r"-?\d+", n.get("bounds"))[1])) for n in ElementTree.fromstring(sys.stdin.read()).iter("node") if n.get("text")]
at = dict(reversed(texts))
top, end = at["How apps that go directly look up names"], at["Where names go:"]
said = " ".join(t for t, y in texts if top < y < end)
own = "No app has looked up a name|Names now go|does not answer on this network|No encrypted way answers"
print("strict" if "names to dns.google, past Datapavan" in said else "plain" if re.search(own, said) else "nothing", end - top)' 2>/dev/null); then
            read -r SAYS ROOM <<<"$read"
            return 0
        fi
        drag_up
    done
    fail "the names' section was not read whole"
}
# Goes down the page by half screens, which do not fling, until the field $1 is on it.
down_to() {
    for _ in $(seq 1 25); do
        has_id "$1" && return 0
        drag_up
    done
    return 1
}
# Chooses another service than Quad9, with Private DNS off, and waits until what the names' section says takes another room than $1 px. While the chosen
# service does not answer, the section says so and where names go instead, in as many lines as on strict Private DNS, to the pixel (run 52930137799).
other_service() {
    local _
    private_dns_set plain
    { scroll_to "Cloudflare, standard" && tap_text "Cloudflare, standard"; } || fail "no second service could be chosen"
    { scroll_to "Your own resolver" && tap_text "Your own resolver"; } || fail "the user's own resolver could not be opened after the second service"
    for _ in $(seq 1 12); do
        names_say
        [ "$SAYS" = plain ] && { [ $((ROOM - $1)) -ge 40 ] || [ $((ROOM - $1)) -le -40 ]; } && return 0
        sleep 5
    done
    fail "with a second service too what the names' section says takes $ROOM px, as on strict Private DNS: neither answers here, and nothing can be asked"
}
# Types a word in the field $1, makes what stands above it change by setting Private DNS to $2, and looks where the field stands before and after; then
# goes up the page and reads that the text did change, and its height with it: a page on which nothing moved asked nothing. Then it is asked once more
# with another service ($4 is "again" that time).
change_above() {
    local field=$1 to=$2 where=$3 before word room=$ROOM
    changes=$((changes + 1))
    word=c$changes
    down_to "$field" || fail "$field was not found ($where)"
    put_at "$field" $((KEYBOARD + 20)) || fail "$field could not be put under the keyboard's edge ($where)"
    adb shell input tap "$X" $(((TOP + BOTTOM) / 2)) </dev/null
    within 10 keyboard_shows "$field" || fail "the keyboard did not come for $field ($where)"
    adb shell input text "$word" </dev/null
    sleep 1
    look "$field" || fail "the screen could not be read after a word was typed ($where)"
    { whole && [[ $TEXT == *"$word"* ]]; } || fail "$field is not in view with the word typed in it ($where): $(where_now), holding '$TEXT'"
    before=$TOP
    private_dns_set "$to"
    # The screen draws what the network part says within a second or two.
    sleep 3
    look "$field" || fail "the screen could not be read after the page changed ($where)"
    if whole && [ $((TOP - before)) -le 4 ] && [ $((TOP - before)) -ge -4 ]; then
        echo "  $field, $where: held at $TOP"
    else
        echo "  $field, $where: moved from $before, now $(where_now)"
        moved+=("$field, $where: from $before, now $(where_now)")
    fi
    adb shell input keyevent KEYCODE_BACK </dev/null
    within 10 keyboard_away "$field" || fail "the keyboard did not go ($where)"
    names_say
    [ "$SAYS" = "${to%% *}" ] || fail "the names' section says '$SAYS' and not '${to%% *}': what changed above the field is not known ($where)"
    echo "    the text above it took $room px before and takes $ROOM"
    if [ $((ROOM - room)) -lt 40 ] && [ $((ROOM - room)) -gt -40 ]; then
        [ "${4:-}" != again ] || fail "the text above the field changed and took no other room: nothing was asked ($where)"
        echo "    so nothing was asked: the chosen service does not answer here. With another service, once more"
        changes=$((changes - 1))
        other_service "$ROOM"
        if [ "$to" = plain ]; then
            private_dns_set "strict dns.google"
            names_say
            [ "$SAYS" = strict ] || fail "the names' section says '$SAYS' and not 'strict' before the text goes once more ($where)"
        fi
        change_above "$field" "$to" "$where, with another service" again
    fi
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

echo "== what stands above the field changes"
adb shell settings put global private_dns_mode off </dev/null
# With a service chosen, its line on where names go now is one line, against the five on strict Private DNS. Under Oblivious DoH the two can take the
# same room to the pixel: the first form of this step moved nothing in 15 of 16 changes, and passed with the field not held (run 52484464786).
{ scroll_to "Quad9, blocks harmful sites" && tap_text "Quad9, blocks harmful sites"; } || fail "no service could be chosen"
{ scroll_to "Your own resolver" && tap_text "Your own resolver"; } || fail "the user's own resolver could not be opened again"
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
scroll_to_top
tap_text "Turn on" || fail "no button to turn the network part on"
within 40 vpn_is_up "$PKG" || fail "the tunnel did not come up: $VPN_READ"
within 30 private_dns_is plain || fail "the network part does not read Private DNS as plain once it is off"
names_say
[ "$SAYS" = plain ] || fail "the names' section says '$SAYS' before anything was changed"
for scale in 0 1; do
    scales "$scale"
    change_above dns-custom-addresses "strict dns.google" "a text grown above it, animations $scale"
    change_above dns-custom-at plain "the text gone above it, animations $scale"
done
[ ${#missed[@]} -eq 0 ] || fail "${#missed[@]} of $rounds taps left the field out of view: $(printf '%s | ' "${missed[@]}")"
[ ${#moved[@]} -eq 0 ] || fail "in ${#moved[@]} of $changes changes above it the field did not stay in its place: $(printf '%s | ' "${moved[@]}")"
no_crash_since "$run_mark" || fail "$(crash_said $? verify-fields.sh "$PKG")"
ok "in $rounds taps the field stood whole above the keyboard with what was typed in it, at every place, with Android's animations on and off"
ok "in $changes changes of the text above it, grown and gone, the field that was typed in stayed in its place"
