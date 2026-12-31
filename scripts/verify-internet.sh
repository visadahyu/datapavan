#!/usr/bin/env bash
# Guard's emulator check (ADR 0067): internet per app on a real Android, through its own resolver and TCP stack, against the blocking
# lab on this computer (scripts/blocklab.py, on its loopback alone, which the emulator reaches as 10.0.2.2). The project's own fixture
# (scripts/blocking-fixture), installed as two apps, A and B, looks up and reaches the lab. The lab is the witness of what left: it
# writes down every question, connection, byte and datagram. Every choice is made by taps on an app's page. The check:
#   1. "No internet" for A: its lookup gets no address, its connection is refused and its datagram "port unreachable", at once; the lab
#      hears nothing of them, no handshake either; B, beside it, reaches all. "Now" says so, with how often A tried, and A's history;
#   2. for B while it runs on in the background: what it has open ends as the choice is made, idle as it is, and its next connection is
#      refused; "Allow internet for an hour" lets it through, and "End the hour now" ends that;
#   3. "Internet only while you use it" for B: it goes on on the screen and some 30 seconds after, though it runs a foreground service,
#      which is no use; then it is refused, and nothing of it reaches the lab; on the screen again it goes at once;
#   4. "Also while it shows a notification": it then goes on in the background;
#   5. "Not on Wi-Fi": refused there, let through on mobile data, and refused again back on Wi-Fi;
#   6. A, left out of the VPN, then "No internet" on its page: it is taken back in and refused, and the page, still open, says no more that it is outside;
#   7. no notification of Datapavan's names an app, and nothing crashed.
# On Android 10 its resolver sends every app's lookup from its own UID (1051), so that A's lookup is answered there as one of no app
# (ADR 0067, decision 2 (e)): the step reads it so.
# There too an app that is refused again and again gets its resets later and later, since each try costs a question to Android (decision
# 2 (g)): from the sixth on they come after the five seconds that B waits, which then says "silent". What tells a cut from a loss is the lab,
# which must hear nothing.
# Where the lab cannot start here (no python3), the check is skipped, with a line that says so; with BLOCKING_REQUIRED=1, which CI
# sets, that fails.
#
#   scripts/verify-internet.sh [path/to/Datapavan-Advanced-debug.apk]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="${1:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
PKG=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
FIXTURE=org.visadahyu.datapavan.blockfixture
A=$FIXTURE.a
B=$FIXTURE.b
HOST=10.0.2.2
PLAIN=plain.blocklab.home.arpa
# One that nobody on the phone asked for before: Android keeps an answer for all apps together, and gives it to a cut one too.
FRESH=fresh.blocklab.home.arpa
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"
# shellcheck source=scripts/emulator-networks.sh
. "$ROOT/scripts/emulator-networks.sh"

[ -n "${ANDROID_SERIAL:-}" ] || { echo "set ANDROID_SERIAL to the emulator's serial" >&2; exit 2; }
is_emulator || { echo "verify-internet.sh runs on an emulator only" >&2; exit 2; }
WORK="$(mktemp -d)"
LAB=""
DATA_ALWAYS_ON=""

cleanup() {
    local status=$?
    case $DATA_ALWAYS_ON in
        "") ;;
        null) adb shell settings delete global mobile_data_always_on >/dev/null 2>&1 || true ;;
        *) adb shell settings put global mobile_data_always_on "$DATA_ALWAYS_ON" >/dev/null 2>&1 || true ;;
    esac
    adb shell svc wifi enable >/dev/null 2>&1 || true
    adb shell appops set "$PKG" GET_USAGE_STATS default >/dev/null 2>&1 || true
    adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
    for app in "$A" "$B"; do adb uninstall "$app" >/dev/null 2>&1 || true; done
    if [ -n "$LAB" ]; then kill "$LAB" 2>/dev/null || true; fi
    if [ "$status" != 0 ] && [ -f "$WORK/events.log" ]; then
        mkdir -p "$ROOT/build/blocklab"
        cp "$WORK/events.log" "$ROOT/build/blocklab/events-verify-internet.log" || true
    fi
    rm -rf "$WORK"
}
check_evidence_on cleanup

dump() { adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" "$@" | tr -d '\r'; }
fixture_log() { tag_log DatapavanBlockingFixture; }
fail() {
    check_failed "$*"
    echo "INTERNET CHECK FAILED: $*" >&2
    echo "the choices, as the network part holds them:" >&2
    dump | grep -E '^ *internet' >&2 || true
    echo "the engine's flows of A and B (UIDs ${A_UID:-?} and ${B_UID:-?}) and of no app:" >&2
    dump | grep -E "^ *flow (tcp|udp) [^ ]+ [^ ]+ (${A_UID:-none}|${B_UID:-none}|-) " | tail -20 >&2 || true
    echo "The lab's last events:" >&2
    tail -20 "$WORK/events.log" >&2 || true
    echo "The fixture's lines:" >&2
    fixture_log | tail -30 >&2 || true
    adb logcat -d -b crash 2>/dev/null | tail -30 >&2 || true
    exit 1
}
ok() { echo "ok: $*"; }
vpn_up() { vpn_is_up "$PKG"; }
uid_of() { adb shell cmd package list packages -U "$1" | tr -d '\r' | sed -n "s/^package:$1 uid:\([0-9]*\)$/\1/p"; }

# Starts the fixture $1 afresh with the action $2 and the extras after, a new process each time.
start_fixture() {
    local package=$1 action=$2
    shift 2
    adb shell am force-stop "$package"
    adb shell am start -n "$package/$FIXTURE.BlockActivity" --es action "$action" "$@" >/dev/null
}
run_fixture() {
    local line=""
    clear_log
    start_fixture "$@"
    for _ in $(seq 1 30); do
        line=$(fixture_log | grep -E "^$2 " | tail -1 || true)
        [ -n "$line" ] && break
        sleep 0.5
    done
    printf '%s\n' "${line#"$2 "}"
}
lookup() { run_fixture "$1" lookup --es name "${2:-$PLAIN}"; }
hello() { run_fixture "$1" hello --es name "$PLAIN" --es host "$HOST" --es port "$TCP_PORT"; }
quic() { run_fixture "$1" quic --es host "$HOST" --es port "$UDP_PORT" --es first "$QUIC_FIRST" --es second "$QUIC_SECOND"; }
# How many lines of the lab's events match the pattern $1.
events() { grep -cE "$1" "$WORK/events.log" || true; }
# What the fixtures alone can have brought about: the lab's own name, and any connection or datagram. Another app's lookup, for a name of its own, can fall to
# the lab too, which stands for the network's resolver.
OURS="^(dns (plain|fresh)\\.blocklab\\.home\\.arpa |tcp-|udp )"

# The page of the app $1, by a tap on its row in "Now", which its traffic put there.
page_of() {
    network_now "$PKG" "$1" "$WORK/now.xml" >/dev/null
    tap_holding "$1" || fail "no row of $1 to tap in \"Now\""
    within 15 screen_has "History of" || fail "the page of $1 did not open"
}
# Taps "$2" on the page of the app $1, and waits for the network part to hold the choice "$3" for it.
holds() { grep -qE "^ *internet $1 $2\$" <<<"$(dump)"; }
choose() {
    page_of "$1"
    tap_text "$2" || fail "the page of $1 has no \"$2\""
    within 10 holds "$1" "$3" || fail "\"$2\" on the page of $1 did not reach the network part as \"$3\""
}
# The last thing B's service said of its connection of each second.
kept() { fixture_log | sed -n 's/^keep [0-9]* //p' | tail -1; }
kept_is() { [ "$(kept)" = "$1" ]; }
# B was refused: at once, or on Android 10 with its reset held back.
cut_off() { kept_is refused || { sdk_below 30 && kept_is silent; }; }
# No connection reaches the lab for $1 seconds.
lab_quiet() {
    local before
    before=$(events '^tcp-open ')
    sleep "$1"
    [ "$(events '^tcp-open ')" = "$before" ]
}
# B's service in the background: $1 connections, a second apart.
keep_b() {
    clear_log
    start_fixture "$B" keep --es host "$HOST" --es port "$TCP_PORT" --es times "$1"
}
# B on the screen, to stay. The screen that started its service must be gone first: a start that comes while it closes is handed to it, and
# nothing stays (30 December 2026, Android 14).
b_on_top() { [ "$(resumed_and_focused | sed -n 1p)" = "$B/$FIXTURE.BlockActivity" ]; }
b_gone() { fixture_log | grep_whole "^done$" >/dev/null && ! b_on_top; }
show_b() {
    within 15 b_gone || fail "the screen that started B's service did not close"
    adb shell am start -n "$B/$FIXTURE.BlockActivity" --es action stay >/dev/null
    within 10 b_on_top || fail "B did not come on the screen: $(resumed_and_focused | paste -sd ' ')"
}

if ! command -v python3 >/dev/null 2>&1; then
    if [ "${BLOCKING_REQUIRED:-}" = 1 ]; then
        echo "INTERNET CHECK FAILED: BLOCKING_REQUIRED=1, and the lab cannot start here (no python3)" >&2
        exit 1
    fi
    echo "SKIPPED verify-internet.sh: the lab cannot start here (no python3); nothing of ADR 0067 was checked on the emulator"
    exit 0
fi
# B holds a connection open for minutes, on which nothing is said: the lab must not be the one that ends it.
python3 -I "$ROOT/scripts/blocklab.py" "$WORK/events.log" 900 >"$WORK/lab.out" 2>"$WORK/lab.err" &
LAB=$!
for _ in $(seq 1 20); do grep -q '^BLOCKLAB ' "$WORK/lab.out" && break; sleep 0.25; done
read -r DNS_PORT TCP_PORT UDP_PORT < <(sed -n 's/^BLOCKLAB dns=\([0-9]*\) tcp=\([0-9]*\) udp=\([0-9]*\)$/\1 \2 \3/p' "$WORK/lab.out")
[ -n "${UDP_PORT:-}" ] || { cat "$WORK/lab.err" >&2; fail "the lab did not start"; }
{ read -r QUIC_FIRST; read -r QUIC_SECOND; } <"$ROOT/scripts/blocking-fixture/quic-hello.hex"

"$ROOT/scripts/blocking-fixture/build.sh" >/dev/null
run_mark=$(log_mark)
adb install -r "$APK" >/dev/null
clear_data "$PKG" || fail "the data of $PKG was not cleared"
for role in a b; do
    adb uninstall "$FIXTURE.$role" >/dev/null 2>&1 || true
    adb install "$ROOT/build/blocking-fixture/blocking-fixture-$role.apk" >/dev/null
done
A_UID=$(uid_of "$A")
B_UID=$(uid_of "$B")
[ -n "$A_UID" ] && [ -n "$B_UID" ] || fail "the fixtures did not install"
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
adb shell appops set "$PKG" GET_USAGE_STATS allow
profile_off "$PKG"
sdk_below 37 || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK
# Mobile data stays up beside Wi-Fi, as on most phones, for the choice by the kind of network (5): Android 15's emulator lets it go else.
DATA_ALWAYS_ON=$(adb shell settings get global mobile_data_always_on | tr -d '\r')
adb shell settings put global mobile_data_always_on 1
start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
within 25 vpn_up || fail "the network part's tunnel did not come up: $VPN_READ"
routes_settled "$PKG" || fail "the tunnel's routes were not made whole"
# With no log, as Datapavan comes, an app's page has no connections to show.
grep -q '^ *log-retention 7 set' <<<"$(dump log-retention 7)" || fail "the log could not be set to 7 days"
set_resolver=$(sed -n 's/^ *dns-network-resolver-set //p' <<<"$(dump dns-network-resolver "$HOST:$DNS_PORT")")
[ "$set_resolver" = "/$HOST:$DNS_PORT" ] || fail "the network part did not take the lab as the network's resolver: '$set_resolver'"
for app in "$A" "$B"; do
    [ "$(lookup "$app")" = "ok $HOST" ] || fail "$app's lookup did not go through before any choice"
    [[ $(hello "$app") == ok\ * ]] || fail "$app's connection did not go through before any choice"
    [[ $(quic "$app") == ok\ * ]] || fail "$app's datagrams did not go through before any choice"
done
ok "before any choice, both apps reach the lab: a lookup, a connection and datagrams"

# 1. "No internet" for A, and B beside it.
choose "$A" "No internet" "never .*"
before=$(events "$OURS")
if sdk_below 30; then
    [ "$(lookup "$A")" = "ok $HOST" ] || fail "Android 10: A's lookup, its resolver's, was not answered as one of no app"
    before=$(events "$OURS")
else
    [ "$(lookup "$A" "$FRESH")" = none ] || fail "A's lookup got an address"
fi
[ "$(hello "$A")" = refused ] || fail "A's connection was not refused"
[ "$(quic "$A")" = unreachable ] || fail "A's datagram did not get \"port unreachable\""
sleep 1
after=$(events "$OURS")
[ "$after" = "$before" ] || fail "the lab heard something of A: $(grep -E "$OURS" "$WORK/events.log" | tail -n "$((after - before))" | paste -sd ';')"
tries=$(dump | sed -n "s/^ *internet-tries $A_UID //p")
[ "${tries:-0}" -ge 2 ] || fail "the network part counted '$tries' tries of A"
ok "A has no internet: no address, a refusal, \"port unreachable\", and the lab heard nothing, no handshake either ($tries tries counted)"
[ "$(lookup "$B" "$FRESH")" = "ok $HOST" ] && [[ $(hello "$B") == ok\ * ]] && [[ $(quic "$B") == ok\ * ]] || fail "B lost something of its internet beside A's"
ok "B, beside it, has all of its own"
# The history reads the log, which takes the engine's records now and then.
dump log-flush >/dev/null
page_of "$A"
scroll_to "Refused: you limited this app" || fail "A's history does not say that its connection was refused by the user's choice"
ok "A's history says that it was refused, and by whose choice"

# 2. What B has open ends at the choice; the hour, and its end.
keep_b 240
within 15 kept_is ok || fail "B's service did not reach the lab: '$(kept)'"
held_open() { fixture_log | grep_whole '^held open$'; }
within 10 held_open || fail "B's idle connection did not open"
choose "$B" "No internet" "never .*"
within 5 cut_off || fail "B's connections were not refused once it was cut: '$(kept)'"
held_reset() { fixture_log | grep_whole '^held reset '; }
within 5 held_reset || fail "B's idle connection was not ended by the cut: $(fixture_log | grep '^held' | paste -sd ';')"
lab_quiet 5 || fail "a connection of B reached the lab after the cut"
ok "what B had open ended at the choice, idle as it was, and nothing of it reached the lab after"
tap_text "Allow internet for an hour" || fail "B's page has no \"Allow internet for an hour\""
within 10 kept_is ok || fail "the hour did not let B through: '$(kept)'"
tap_text "End the hour now" || fail "B's page has no \"End the hour now\""
within 10 cut_off || fail "\"End the hour now\" did not end the hour: '$(kept)'"
lab_quiet 3 || fail "a connection of B reached the lab after \"End the hour now\""
ok "\"Allow internet for an hour\" lets it through, and \"End the hour now\" ends that"

# 3. "Internet only while you use it".
tap_text "Internet only while you use it" || fail "B's page has no \"Internet only while you use it\""
within 10 holds "$B" "in-use .*" || fail "\"Internet only while you use it\" did not reach the network part"
keep_b 240
show_b
within 10 kept_is ok || fail "B, on the screen, did not get its internet: '$(kept)'"
sleep 35
b_on_top || fail "B did not stay on the screen: $(resumed_and_focused | paste -sd ' ')"
kept_is ok || fail "B lost its internet while it was on the screen: '$(kept)'"
adb shell input keyevent KEYCODE_HOME
left=$SECONDS
sleep 12
kept_is ok || fail "B lost its internet $((SECONDS - left)) s after it left the screen: '$(kept)'"
within 40 cut_off || fail "B still has its internet $((SECONDS - left)) s after it left the screen"
gone=$((SECONDS - left))
[ "$gone" -ge 25 ] || fail "B lost its internet $gone s after it left the screen, before its 30 seconds were over"
lab_quiet 8 || fail "a connection of B reached the lab while it was not in use"
show_b
# On Android 10 the try before it may still wait for its reset.
within "$(sdk_below 30 && echo 14 || echo 8)" kept_is ok || fail "B, on the screen again, did not get its internet back: '$(kept)'"
ok "in use alone: B goes on on the screen, was refused $gone s after it left it, though its service ran on, and goes again on the screen"

# 4. Also while it shows a notification: on Android 13 and later only where it may.
choose "$B" "Also while it shows a notification, such as music, directions or a call" "in-use .*shown=true"
sdk_below 33 || adb shell pm grant "$B" android.permission.POST_NOTIFICATIONS
keep_b 90
within 10 kept_is ok || fail "B, just opened, did not get its internet: '$(kept)'"
adb shell input keyevent KEYCODE_HOME
sleep 45
kept_is ok || fail "B shows its notification and lost its internet: '$(kept)'"
ok "with the switch, B goes on in the background while it shows its notification"

# 5. Wi-Fi and mobile data. Mobile data need not stand beside Wi-Fi: Android 15's emulator lets it go at times, for minutes, though it is told to keep it (31 December 2026), and brings it up once
# Wi-Fi is gone, which is what the step turns off.
page_of "$B"
tap_text "Internet allowed" || fail "B's page has no \"Internet allowed\""
tap_text "Not on Wi-Fi" || fail "B's page has no \"Not on Wi-Fi\""
within 10 holds "$B" "[a-z-]* wifi=false .*" || fail "\"Not on Wi-Fi\" did not reach the network part"
up WIFI || fail "the emulator is not on Wi-Fi ($(networks))"
keep_b 300
within 10 cut_off || fail "B was let through on Wi-Fi: '$(kept)'"
lab_quiet 3 || fail "a connection of B reached the lab on Wi-Fi"
adb shell svc wifi disable
mobile_up() { up MOBILE; }
# The emulator's modem at times does not come by itself (runs 52930117356 and 52951399778, Android 15: none after 60 s, nor 90 s after it was told to register again). So it is told to
# register, and then the radios are restarted with airplane mode, as mobile_again does before the network part starts. The network part loses its networks for a moment by that, not the user's
# choice of internet, which is what this step asks about. Wi-Fi stays off through it, as it was turned off.
modem_told() {
    echo "  no mobile data yet ($(networks)): registering the emulator's modem again"
    adb emu gsm voice home >/dev/null 2>&1 || true
    adb emu gsm data home >/dev/null 2>&1 || true
    adb shell svc data disable
    sleep 2
    adb shell svc data enable
}
radios_again() {
    echo "  still no mobile data ($(networks)): restarting the radios with airplane mode"
    adb shell cmd connectivity airplane-mode enable
    sleep 5
    adb shell cmd connectivity airplane-mode disable
    sleep 2
    adb shell svc wifi disable
    adb emu gsm data home >/dev/null 2>&1 || true
    adb shell svc data enable
}
if within 60 mobile_up || { modem_told; within 40 mobile_up; } || { radios_again; within 90 mobile_up; }; then
    within 40 kept_is ok || fail "B did not get its internet on mobile data: '$(kept)' ($(networks))"
    adb shell svc wifi enable
    wifi_back() { up WIFI && cut_off; }
    within 60 wifi_back || fail "B was let through on Wi-Fi again: '$(kept)' ($(networks))"
    lab_quiet 3 || fail "a connection of B reached the lab on Wi-Fi again"
    ok "\"Not on Wi-Fi\": refused on it, let through on mobile data, refused on it again"
else
    adb shell svc wifi enable
    [ "${BLOCKING_REQUIRED:-}" != 1 ] || fail "the emulator has no mobile data with Wi-Fi off, with BLOCKING_REQUIRED=1 ($(networks))"
    ok "\"Not on Wi-Fi\": refused on it"
    echo "NOT RUN: that it goes on mobile data, since the emulator has none ($(networks))"
    wifi_again() { up WIFI; }
    within 60 wifi_again || fail "Wi-Fi did not come back ($(networks))"
fi

# 6. An app that was left out of the VPN and is limited (decision 6): it is taken back in at once, and refused; and its page, open all the while, no longer says that it is outside.
list_taken() { grep_whole -q '^ *left-out-turn none waits false$' <<<"$(dump)"; }
free_a() { ! holds "$A" ".*"; }
page_of "$A"
tap_text "Internet allowed" || fail "A's page has no \"Internet allowed\""
within 10 free_a || fail "\"Internet allowed\" on A's page did not reach the network part"
grep -q "^ *left-out-set $A on$" <<<"$(dump left-out-set "$A" on now)" || fail "A could not be left out of the VPN"
sleep 1
within 15 list_taken || fail "the tunnel did not take the list with A left out"
within 25 vpn_up || fail "the tunnel did not come back after A was left out: $VPN_READ"
[[ $(hello "$A") == ok\ * ]] || fail "A, left out, did not reach the lab"
page_of "$A"
within 10 screen_has "This app is left out of Datapavan" || fail "A's page does not say that it is left out"
tap_text "No internet" || fail "A's page has no \"No internet\" while it is left out"
within 15 holds "$A" "never .*" || fail "\"No internet\" on the page of A, left out, did not reach the network part"
within 15 list_taken || fail "A was limited, and the tunnel still leaves it out"
within 25 vpn_up || fail "the tunnel did not come back after A was taken back: $VPN_READ"
scroll_to_top
within 5 screen_has "History of" || fail "A's page is not at its top"
said_in() { ! screen_has "This app is left out of Datapavan" && ! screen_has "Your choice does not hold yet"; }
within 10 said_in || fail "A's page, still open, says that A is left out, or that the choice does not hold yet"
before=$(events "$OURS")
[ "$(hello "$A")" = refused ] || fail "A, taken back for its choice, was not refused"
sleep 1
[ "$(events "$OURS")" = "$before" ] || fail "the lab heard something of A after it was taken back"
ok "an app left out of the VPN is taken back in by \"No internet\", and refused; its page says so while it is open"

# 7. Nothing outside the app names an app of the run; and no crash.
notifications=$(adb shell dumpsys notification --noredact 2>/dev/null | tr -d '\r' | awk '/NotificationRecord/ { ours = index($0, "'"$PKG"'") } ours' | grep -iE "tickerText|android.text|android.title" || true)
for leak in "$A" "$B" "blocking fixture"; do
    ! grep -qiF "$leak" <<<"$notifications" || fail "a notification of Datapavan's names '$leak'"
done
no_crash_since "$run_mark" || fail "$(crash_said $? verify-internet.sh "$PKG")"
ok "no notification names an app, and nothing crashed"
echo "== the check of internet per app passed"
