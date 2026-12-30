#!/usr/bin/env bash
# The letter to an app's maker (ADR 0068) on a real Android: from an app's page by taps, against the blocking lab on this computer
# (scripts/blocklab.py, on its loopback alone, which the emulator reaches as 10.0.2.2). The project's own fixture
# (scripts/blocking-fixture) says a tracker's name in its hello to the lab; nothing of the run leaves this computer. The check:
#   1. an app that Datapavan saw contact no tracker: the page says so and offers no letter;
#   2. once it contacted one: the page names it, says what the letter costs, and only then shows the letter, which holds the app's
#      package and the tracker's name;
#   3. "Copy the letter" says that it did;
#   4. "What came back?" is there, and nothing crashed.
# Where the lab cannot start here (no python3), the check is skipped, with a line that says so; with BLOCKING_REQUIRED=1, which CI
# sets, that fails.
#
#   scripts/verify-maker-letter.sh [path/to/Datapavan-Advanced-debug.apk]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="${1:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
PKG=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
FIXTURE=org.visadahyu.datapavan.blockfixture
A=$FIXTURE.a
HOST=10.0.2.2
PLAIN=plain.blocklab.home.arpa
# A tracker of the public list, by a name of its that the fixture says to the lab.
SERVICE=Adjust
SERVICE_NAME=app.adjust.com
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

[ -n "${ANDROID_SERIAL:-}" ] || { echo "set ANDROID_SERIAL to the emulator's serial" >&2; exit 2; }
is_emulator || { echo "verify-maker-letter.sh runs on an emulator only" >&2; exit 2; }
WORK="$(mktemp -d)"
LAB=""

cleanup() {
    local status=$?
    adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
    adb uninstall "$A" >/dev/null 2>&1 || true
    if [ -n "$LAB" ]; then kill "$LAB" 2>/dev/null || true; fi
    if [ "$status" != 0 ] && [ -f "$WORK/events.log" ]; then
        mkdir -p "$ROOT/build/blocklab"
        cp "$WORK/events.log" "$ROOT/build/blocklab/events-verify-maker-letter.log" || true
    fi
    rm -rf "$WORK"
}
check_evidence_on cleanup

dump() { adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" "$@" | tr -d '\r'; }
fixture_log() { tag_log DatapavanBlockingFixture; }
fail() {
    check_failed "$*"
    echo "MAKER LETTER CHECK FAILED: $*" >&2
    echo "the engine's flows of A (UID ${A_UID:-?}):" >&2
    dump | grep -E "^ *flow (tcp|udp) [^ ]+ [^ ]+ ${A_UID:-none} " | tail -20 >&2 || true
    echo "The fixture's lines:" >&2
    fixture_log | tail -20 >&2 || true
    adb logcat -d -b crash 2>/dev/null | tail -30 >&2 || true
    exit 1
}
ok() { echo "ok: $*"; }
vpn_up() { vpn_is_up "$PKG"; }

# The fixture's connection to the lab, with the name $1 in its hello: "ok ..." once the lab answered.
hello() {
    local line=""
    clear_log
    adb shell am force-stop "$A"
    adb shell am start -n "$A/$FIXTURE.BlockActivity" --es action hello --es name "$1" --es host "$HOST" --es port "$TCP_PORT" >/dev/null
    for _ in $(seq 1 30); do
        line=$(fixture_log | grep -E "^hello " | tail -1 || true)
        [ -n "$line" ] && break
        sleep 0.5
    done
    [[ ${line#hello } == ok\ * ]]
}

# The page of A, by a tap on its row in "Now", and from there the letter's first page.
ask() {
    network_now "$PKG" "$A" "$WORK/now.xml" >/dev/null
    tap_holding "$A" || fail "no row of $A to tap in \"Now\""
    within 15 screen_has "History of" || fail "the page of $A did not open"
    tap_text "Ask the maker what was sent" || fail "the page of $A has no \"Ask the maker what was sent\""
    within 15 screen_has "You can ask the people who make this app" || fail "the letter's first page did not open"
}
screen() { dump_screen && adb shell cat "$DUMP" | tr -d '\r'; }

if ! command -v python3 >/dev/null 2>&1; then
    if [ "${BLOCKING_REQUIRED:-}" = 1 ]; then
        echo "MAKER LETTER CHECK FAILED: BLOCKING_REQUIRED=1, and the lab cannot start here (no python3)" >&2
        exit 1
    fi
    echo "SKIPPED verify-maker-letter.sh: the lab cannot start here (no python3); nothing of ADR 0068 was checked on the emulator"
    exit 0
fi
python3 -I "$ROOT/scripts/blocklab.py" "$WORK/events.log" >"$WORK/lab.out" 2>"$WORK/lab.err" &
LAB=$!
for _ in $(seq 1 20); do grep -q '^BLOCKLAB ' "$WORK/lab.out" && break; sleep 0.25; done
TCP_PORT=$(sed -n 's/^BLOCKLAB dns=[0-9]* tcp=\([0-9]*\) udp=[0-9]*$/\1/p' "$WORK/lab.out")
[ -n "$TCP_PORT" ] || { cat "$WORK/lab.err" >&2; fail "the lab did not start"; }

"$ROOT/scripts/blocking-fixture/build.sh" >/dev/null
run_mark=$(log_mark)
adb install -r "$APK" >/dev/null
clear_data "$PKG" || fail "the data of $PKG was not cleared"
adb uninstall "$A" >/dev/null 2>&1 || true
adb install "$ROOT/build/blocking-fixture/blocking-fixture-a.apk" >/dev/null
A_UID=$(adb shell cmd package list packages -U "$A" | tr -d '\r' | sed -n "s/^package:$A uid:\([0-9]*\)$/\1/p")
[ -n "$A_UID" ] || fail "the fixture did not install"
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
profile_off "$PKG"
sdk_below 37 || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK
start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
within 25 vpn_up || fail "the network part's tunnel did not come up: $VPN_READ"
routes_settled "$PKG" || fail "the tunnel's routes were not made whole"

# 1. Nobody to name yet.
hello "$PLAIN" || fail "the fixture's connection did not go through"
ask
within 20 scroll_to "Datapavan has not seen " || fail "the page does not say that no tracker was seen"
! screen_has "Show the letter" || fail "a letter is offered with nobody to name in it"
ok "with no tracker seen, the page says so and offers no letter"

# 2. The tracker's name, what the letter costs, and the letter.
hello "$SERVICE_NAME" || fail "the fixture's connection by the tracker's name did not go through"
ask
within 20 scroll_to "$SERVICE" || fail "the page does not name $SERVICE"
for words in "The letter stays in your mail app" "The maker learns" "The letter rests on a law" "Many makers do not answer"; do
    scroll_to "$words" || fail "the page before the letter does not say \"$words\""
done
tap_text "Show the letter" || fail "no way to the letter"
within 10 scroll_to "Request under Article 15 of the GDPR" || fail "the letter did not open, or has no subject"
scroll_to "Hello," || fail "the letter does not begin"
letter=$(screen)
for words in "$A" "- $SERVICE" "Article 15 of the General Data Protection Regulation"; do
    grep -qF -e "$words" <<<"$letter" || fail "the letter does not hold \"$words\""
done
ok "the page names $SERVICE and says what the letter costs, and the letter holds the app and the tracker"

# 3. The copy.
tap_text "Copy the letter" || fail "no \"Copy the letter\""
within 5 scroll_to "Copied" || fail "nothing says that the letter was copied"
ok "the letter can be copied"

# 4. What came back.
tap_text "What came back?" || fail "no \"What came back?\" under the letter"
within 5 screen_has "Datapavan does not know whether you wrote" || fail "\"What came back?\" did not open"
scroll_to "No answer after a month" || fail "\"What came back?\" says nothing of an answer that does not come"
no_crash_since "$run_mark" || fail "$(crash_said $? verify-maker-letter.sh "$PKG")"
ok "\"What came back?\" is there, and nothing crashed"
echo "== the check of the letter to an app's maker passed"
