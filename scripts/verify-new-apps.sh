#!/usr/bin/env bash
# Apps installed from now on (ADR 0070), on a real Android: the setting is made by taps on the network screen, and the project's own fixture (scripts/blocking-fixture) is then installed as a user installs
# an app. The blocking lab on this computer (scripts/blocklab.py, which the emulator reaches as 10.0.2.2) is the witness of what left. The check:
#   1. with "No internet" for new apps, B, which was there before, goes on as it was;
#   2. A, installed then, is refused at its first try, the lab hears nothing of it, and one notification says that a new app tried, without its name;
#   3. A, removed, installed again and opened in the same breath, before Android's word of its installation was handled, sends nothing either;
#   4. "Allow internet for all" on the network screen lets it through, and the notification goes;
#   5. with "Internet only while you use it", A installed again is a new app again, and goes as it is opened;
#   6. turned off, no list of the apps is kept; no notification named an app, and nothing crashed.
# Where the lab cannot start here (no python3), the check is skipped, with a line that says so; with BLOCKING_REQUIRED=1, which CI sets, that fails.
#
#   scripts/verify-new-apps.sh [path/to/Datapavan-Advanced-debug.apk]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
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
is_emulator || { echo "verify-new-apps.sh runs on an emulator only" >&2; exit 2; }
WORK="$(mktemp -d)"
LAB=""

cleanup() {
    local status=$?
    adb shell appops set "$PKG" GET_USAGE_STATS default >/dev/null 2>&1 || true
    adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
    for app in "$A" "$B"; do adb uninstall "$app" >/dev/null 2>&1 || true; done
    if [ -n "$LAB" ]; then kill "$LAB" 2>/dev/null || true; fi
    if [ "$status" != 0 ] && [ -f "$WORK/events.log" ]; then
        mkdir -p "$ROOT/build/blocklab"
        cp "$WORK/events.log" "$ROOT/build/blocklab/events-verify-new-apps.log" || true
    fi
    rm -rf "$WORK"
}
check_evidence_on cleanup

dump() { adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" "$@" | tr -d '\r'; }
fixture_log() { tag_log DatapavanBlockingFixture; }
fail() {
    check_failed "$*"
    echo "NEW APPS CHECK FAILED: $*" >&2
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

if ! command -v python3 >/dev/null 2>&1; then
    if [ "${BLOCKING_REQUIRED:-}" = 1 ]; then
        echo "NEW APPS CHECK FAILED: BLOCKING_REQUIRED=1, and the lab cannot start here (no python3)" >&2
        exit 1
    fi
    echo "SKIPPED verify-new-apps.sh: the lab cannot start here (no python3); nothing of ADR 0070 was checked on the emulator"
    exit 0
fi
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
for app in "$A" "$B"; do adb uninstall "$app" >/dev/null 2>&1 || true; done
# The two builds of scripts/blocking-fixture/build.sh, each by its name.
install_a() { adb install build/blocking-fixture/blocking-fixture-a.apk </dev/null >/dev/null; }
adb install build/blocking-fixture/blocking-fixture-b.apk </dev/null >/dev/null
B_UID=$(uid_of "$B")
[ -n "$B_UID" ] || fail "B did not install"
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
adb shell appops set "$PKG" GET_USAGE_STATS allow
sdk_below 33 || adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
profile_off "$PKG"
sdk_below 37 || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK
start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
within 25 vpn_up || fail "the network part's tunnel did not come up: $VPN_READ"
routes_settled "$PKG" || fail "the tunnel's routes were not made whole"
set_resolver=$(sed -n 's/^ *dns-network-resolver-set //p' <<<"$(dump dns-network-resolver "$HOST:$DNS_PORT")")
[ "$set_resolver" = "/$HOST:$DNS_PORT" ] || fail "the network part did not take the lab as the network's resolver: '$set_resolver'"

events() { grep -cE "$1" "$WORK/events.log" || true; }
OURS="^(dns (plain|fresh)\\.blocklab\\.home\\.arpa |tcp-|udp )"
says() { grep_whole -qE "^ *$1\$" <<<"$(dump)"; }
# The setting on the network screen: the choice "$1", held as "$2".
setting() {
    start_w -n "$PKG/$NETWORK_SCREEN" >/dev/null
    scroll_to_top
    scroll_to "Apps installed from now on" || fail "the network screen has no \"Apps installed from now on\""
    scroll_to "$1" && tap_text "$1" || fail "\"Apps installed from now on\" has no \"$1\""
    within 15 says "internet-new $2 there .*" || fail "\"$1\" for new apps did not reach the network part"
}
new_a() { says "internet-newcomer $A limited" && says "internet $A $1 .*"; }
notice() { adb shell dumpsys notification --noredact 2>/dev/null </dev/null | tr -d '\r' | awk '/NotificationRecord/ { ours = index($0, "'"$PKG"'") } ours' | grep_whole -qE "new app tried to reach the internet"; }

# 1. The setting, and an app that was there.
setting "No internet" never
says "internet-new never there [1-9][0-9]* waits none" || fail "no list of the apps that are there was kept: $(dump | grep internet-new)"
[ "$(lookup "$B")" = "ok $HOST" ] && [[ $(hello "$B") == ok\ * ]] || fail "B, which was there before, lost its internet"
ok "with \"No internet\" for new apps, one that was there goes on as it was"

# 2. A new app.
install_a
within 20 new_a never || fail "A, installed, did not get the choice for new apps: $(dump | grep -E '^ *internet' | paste -sd ';')"
A_UID=$(uid_of "$A")
says "internet-new never there .* waits (.*,)?$A_UID(,.*)?" || fail "A does not wait for its first try: $(dump | grep internet-new)"
! notice || fail "a notification says that a new app tried before it did"
# On Android 10 its resolver sends every app's lookup under its own UID, so that A's is answered there (ADR 0067, decision 2 (e)).
if sdk_below 30; then heard="^tcp-|^udp "; else heard=$OURS; fi
before=$(events "$heard")
[ "$(hello "$A")" = refused ] || fail "A's first connection was not refused"
sdk_below 30 || [ "$(lookup "$A" "$FRESH")" = none ] || fail "A's lookup got an address"
sleep 1
[ "$(events "$heard")" = "$before" ] || fail "the lab heard something of A: $(grep -E "$heard" "$WORK/events.log" | tail -n 5 | paste -sd ';')"
says "internet-new never there .* waits none" || fail "A's first try was not told: $(dump | grep internet-new)"
within 10 notice || fail "no notification says that a new app tried"
ok "a new app is refused from its first packet, and one notification says so without its name"

# 3. Installed again and opened at once.
adb uninstall "$A" >/dev/null 2>&1
within 15 says "internet-new never there .*" || fail "the network part did not go on after A was removed"
before=$(events "^tcp-")
clear_log
install_a
adb shell am start -n "$A/$FIXTURE.BlockActivity" --es action hello --es name "$PLAIN" --es host "$HOST" --es port "$TCP_PORT" >/dev/null
said() { fixture_log | grep_whole -E "^hello " >/dev/null; }
within 20 said || fail "A, opened at once, said nothing"
[ "$(events "^tcp-")" = "$before" ] || fail "A, opened as it was installed, reached the lab"
within 20 new_a never || fail "A, installed again, is no new app"
ok "opened in the moment of its installation, it sends nothing either"

# 4. Internet for all of the new ones.
start_w -n "$PKG/$NETWORK_SCREEN" >/dev/null
scroll_to_top
scroll_to "1 new app got your choice for new apps:" || fail "the network screen does not name the new app"
scroll_to "Allow internet for all" && tap_text "Allow internet for all" || fail "the network screen has no \"Allow internet for all\""
none_new() { ! says "internet-newcomer .*" && ! says "internet $A .*"; }
within 10 none_new || fail "\"Allow internet for all\" did not reach the network part"
[[ $(hello "$A") == ok\ * ]] || fail "A was not let through"
no_notice() { ! notice; }
within 10 no_notice || fail "the notification stayed after its app was allowed"
ok "\"Allow internet for all\" lets it through, and the notification goes"

# 5. Only while it is used.
setting "Internet only while you use it" in-use
adb uninstall "$A" >/dev/null 2>&1
install_a
within 20 new_a in-use || fail "A, installed again, did not get \"Internet only while you use it\""
[[ $(hello "$A") == ok\ * ]] || fail "A was refused while it is on the screen"
no_notice || fail "a notification came under \"Internet only while you use it\""
ok "with \"Internet only while you use it\", an app installed again is new again, and goes as it is opened"

# 6. Off, and what is left.
setting "Internet allowed" always
says "internet-new always there none waits off" || fail "a list of the apps is still kept: $(dump | grep internet-new)"
notifications=$(adb shell dumpsys notification --noredact 2>/dev/null </dev/null | tr -d '\r' | awk '/NotificationRecord/ { ours = index($0, "'"$PKG"'") } ours' | grep -iE "tickerText|android.text|android.title" || true)
for leak in "$A" "$B" "blocking fixture"; do
    ! grep -qiF "$leak" <<<"$notifications" || fail "a notification of Datapavan's names '$leak'"
done
no_crash_since "$run_mark" || fail "$(crash_said $? verify-new-apps.sh "$PKG")"
ok "turned off, no list of the apps is kept; no notification named an app, and nothing crashed"
echo "== the check of apps installed from now on passed"
