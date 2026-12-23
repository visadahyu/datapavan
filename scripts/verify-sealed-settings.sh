#!/usr/bin/env bash
# W9, part 3b's emulator check (ADR 0047's threat 3, a file-system extraction of a phone after its first unlock; the
# audit's major 9): the network part's seven small settings (the chain's, the apps left out, blocking's, the choices for a
# network's own proxy, the names' and the apps chosen one by one, and since W9's threat model's fixes, m2, Android's VPN
# settings as last read with the slot taken and the tiles) live in one file sealed under key A
# (`network.SealedSettings`), never in a plain file. In the profile shard, with the switch off, as a user who answered
# "No" has it. Nothing names a real app or server: every value planted carries the word "sealedcheck", the server and its
# sentinel are the test server on this computer (scripts/host-ports.sh), and the app whose traffic is watched is adb's
# shell.
#   1. the migration: the seven plain preference files an earlier build wrote, put in place while no process of the app
#      runs, are read into their sections at the network process's start, sealed, and deleted; the sealed file's bytes,
#      and every file of the app, hold none of the values planted; the dump reads each back, from memory and from the
#      file opened again (`settings-state`, a debug build's);
#   2. a restart: the network process killed and the tunnel started again, every setting reads as before;
#   3. key A deleted through the debug dump, as a reset of the phone's Keystore would, and the process killed: at the
#      next start the file cannot be opened, the settings go (the file deleted, every section empty), the process lives,
#      the loss is marked, one notification says that Datapavan holds the apps and names nothing, and every app is held:
#      adb's shell reaches neither the server nor the sentinel, none of its flows direct;
#   4. the network screen's card says so; its button lets the apps go their way: the hold, the marker and the
#      notification go, and adb's shell reaches the server directly again.
#
#   scripts/verify-sealed-settings.sh [Advanced's debug APK]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="${1:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
PKG=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
SERVICE=org.visadahyu.datapavan.network.NetworkVpnService
SHELL_UID=2000
WORD=sealedcheck
CHAT=org.visadahyu.datapavan.$WORD.chat
BANK=org.visadahyu.datapavan.$WORD.bank
TRACKER=$WORD-tracker.example
PROXY_KEY="1 $WORD-proxy.home.arpa 3128"
RESOLVER="doh https://$WORD.example/dns-query 192.0.2.53"
LINE="future	$CHAT	1000"
SECTIONS="chain left_out blocking network_proxy network-dns logged_proxies network_state"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

[ -n "${ANDROID_SERIAL:-}" ] || { echo "set ANDROID_SERIAL to the emulator's serial" >&2; exit 2; }
is_emulator || { echo "verify-sealed-settings.sh runs on an emulator only" >&2; exit 2; }
SDK=$(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')
HOST=10.0.2.2
# The test server on ports of this computer found free and held until the check ends, with its sentinel at PORT+3.
# shellcheck source=scripts/host-ports.sh
. "$ROOT/scripts/host-ports.sh"
WORK="$(mktemp -d)"
SERVER=""

cleanup() {
    adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
    [ -z "$SERVER" ] || kill "$SERVER" 2>/dev/null || true
    rm -rf "$WORK"
    adb shell pm clear "$PKG" >/dev/null 2>&1 || true
}
check_evidence_on cleanup
host_server --sentinel "$WORK/sentinel.log" || exit 1
SENTINEL_PORT=$((PORT + 3))

dump() { adb shell dumpsys activity service "$PKG/$SERVICE" "$@" </dev/null | tr -d '\r'; }
running() { grep -q '^ *running true$' <<<"$(dump 2>/dev/null)"; }
settings() { dump settings-state | sed 's/^ *//'; }
settings_held() { grep -qx "settings-held $1" <<<"$(dump 2>/dev/null | sed 's/^ *//')"; }
# How many of the flows the engine kept went the way $2 (direct, tool) for the UID $1 (Engine.nativeFlowRoutes).
route_count() {
    local count
    count=$(awk -v uid="$1" -v route="$2" '$1 == "flow-route" && $2 == uid && $3 == route { print $4 }' <<<"$(dump)")
    echo "${count:-0}"
}
# Runs a shell command on the device, killing it after $1 seconds.
device() {
    local seconds=$1
    shift
    timeout "$seconds" adb shell "$@" </dev/null 2>&1 | tr -d '\r' || true
}
ping_from_shell() { device 10 "printf 'GET /ping HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n' | toybox nc -w 6 $HOST $PORT"; }
files_of() {
    adb shell run-as "$PKG" sh -c "'cd /data/data/$PKG && find no_backup shared_prefs -type f 2>/dev/null'" </dev/null | tr -d '\r' | sort
}
has_file() { grep -qx "$1" <<<"$(files_of)"; }
# Whether the plain file of the section $1 on the device is the local one, whole.
same_file() {
    [ "$(adb shell run-as "$PKG" md5sum "shared_prefs/$1.xml" </dev/null 2>/dev/null | tr -d '\r' | cut -d' ' -f1)" = \
        "$(md5sum <"$WORK/$1.xml" | cut -d' ' -f1)" ]
}
vpn_up() {
    local uid
    uid=$(adb shell cmd package list packages -U "$PKG" </dev/null | tr -d '\r' | sed -n "s/^package:$PKG uid:\([0-9]*\)$/\1/p")
    [ -n "$uid" ] && vpn_owned_by "$uid" "$(adb shell dumpsys connectivity </dev/null | tr -d '\r')"
}
# The network screen's debug extra starts the tunnel with the user's own action, bounded: `am start -W` can wait for ever.
start_tunnel() { timeout -k 5 60 adb shell am start -W -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null </dev/null || true; }
# Kills the network process, as Android ends it. Its tunnel comes back by itself, or by the start that follows, whichever is first.
kill_network() { end_network_process "$PKG" || fail "the network process could not be ended"; }
# The settings in memory, but for what moves by itself: the count of the tunnel's own returns (ADR 0034), which a kill is meant to
# change, and the count of the questions to Android (ADR 0066), which a debug build keeps on every version. What the phone's own code
# says (`owner_leak`) is to stay.
remembered() { sed -n 's/^settings-memory //p' <<<"$1" | grep -vE '^network_state (returns|owner_questions[a-z_]*) ' || true; }
# The notification of the sealed settings' loss (Notices.Kind.SETTINGS_LOST), as the notification service holds it.
notice() {
    adb shell dumpsys notification --noredact </dev/null | tr -d '\r' |
        awk -v pkg="$PKG" '/NotificationRecord/ { inside = ($0 ~ ("pkg=" pkg) && $0 ~ /id=7204/) } inside'
}
notice_shown() { [ -n "$(notice)" ]; }
notice_gone() { [ -z "$(notice)" ]; }
# The app's files that hold $1, searched on the device from its data folder, as verify-wireguard-import.sh searches them.
files_holding() { adb shell run-as "$PKG" sh -c "'grep -rlF -- \"$1\" . 2>/dev/null'" </dev/null | tr -d '\r' || true; }

fail() {
    check_failed "$*"
    echo "SEALED SETTINGS CHECK FAILED: $*" >&2
    echo "the store's lines:" >&2
    settings 2>/dev/null | grep -v '^settings-\(memory\|disk\) ' >&2 || true
    dump 2>/dev/null | grep -E '^ *(running|routes-held|settings-held) ' >&2 || true
    echo "the app's files: $(files_of 2>/dev/null | paste -sd ' ' -)" >&2
    adb logcat -d -s NetworkSettings:* </dev/null 2>/dev/null | tail -20 >&2 || true
    adb logcat -d -b crash </dev/null 2>/dev/null | tail -30 >&2 || true
    exit 1
}
ok() { echo "ok: $*"; }

# The device's time before the install: a crash of the app from here on fails the check.
run_mark=$(log_mark)
adb install -r "$APK" >/dev/null
clear_data "$PKG" || fail "the data of $PKG was not cleared"
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
[ "$SDK" -lt 33 ] || adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
[ "$SDK" -lt 37 ] || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK
adb shell cmd locale set-app-locales "$PKG" --locales en >/dev/null 2>&1 </dev/null || true

echo "== 1. the plain files of an earlier build are read once, sealed and deleted"
# The switch off and onboarding run to its end, by their files (adb-ui.sh), as a user who answered "No" has them.
profile_off "$PKG"
today=$(($(date -u +%s) / 86400))
# Written whole from local files, their XML as Android's own preferences write it.
xml() { printf '%s\n' "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>" "<map>" "$@" "</map>"; }
xml "<boolean name=\"on\" value=\"false\" />" "<boolean name=\"all_apps\" value=\"false\" />" "<boolean name=\"udp_chosen\" value=\"true\" />" \
    "<set name=\"apps\">" "<string>$CHAT</string>" "</set>" >"$WORK/chain.xml"
xml "<set name=\"apps\">" "<string>$BANK</string>" "</set>" >"$WORK/left_out.xml"
xml "<boolean name=\"browsers\" value=\"true\" />" "<set name=\"entries_allowed\">" "<string>$CHAT&#9;$TRACKER</string>" "</set>" >"$WORK/blocking.xml"
xml "<set name=\"through\">" "<string>$PROXY_KEY</string>" "</set>" "<long name=\"seen $PROXY_KEY\" value=\"$today\" />" >"$WORK/network_proxy.xml"
xml "<string name=\"choice\">$RESOLVER</string>" "<boolean name=\"strict\" value=\"false\" />" >"$WORK/network-dns.xml"
xml "<set name=\"lines\">" "<string>future&#9;$CHAT&#9;1000</string>" "</set>" >"$WORK/logged_proxies.xml"
# The network part's state (m2): a tile added and the slot taken from an earlier run, which the user's own start clears.
xml "<boolean name=\"tile_network\" value=\"true\" />" "<boolean name=\"slot_taken\" value=\"true\" />" >"$WORK/network_state.xml"
for section in $SECTIONS; do
    adb exec-in "run-as $PKG sh -c 'mkdir -p /data/data/$PKG/shared_prefs && cat > /data/data/$PKG/shared_prefs/$section.xml'" <"$WORK/$section.xml"
    # adb's exec-in can return before the device's side has written the file whole.
    within 10 same_file "$section" || fail "the plain file $section.xml could not be put in place"
done
start_tunnel
within 20 vpn_up || fail "the tunnel did not come up"
within 20 running || fail "the network part's service does not answer"
for section in $SECTIONS; do
    within 10 sh -c "! adb shell run-as $PKG ls shared_prefs </dev/null 2>/dev/null | tr -d '\r' | grep -qx '$section.xml'" ||
        fail "the plain file $section.xml stayed after the start"
done
has_file no_backup/network-settings || fail "no sealed file after the migration"
state=$(settings)
grep -qx "settings-store open lost false" <<<"$state" || fail "the store did not open: $(grep '^settings-store' <<<"$state")"
grep -qx "settings-file sealed" <<<"$state" || fail "the file does not open as sealed: $(grep '^settings-file' <<<"$state")"
expected=$(printf '%s\n' \
    "chain all_apps false" "chain apps $CHAT" "chain on false" "chain udp_chosen true" \
    "left_out apps $BANK" \
    "blocking browsers true" "blocking entries_allowed $CHAT	$TRACKER" \
    "network_proxy seen $PROXY_KEY $today" "network_proxy through $PROXY_KEY" \
    "network-dns choice $RESOLVER" "network-dns strict false" \
    "logged_proxies lines $LINE" | sort)
for where in memory disk; do
    # The network part's state is written again at each start (always-on, lockdown, the boot), so only what was planted
    # is compared: the tile kept, the slot taken cleared by the user's own start.
    found=$(sed -n "s/^settings-$where //p" <<<"$state" | grep -v '^network_state ' | sort)
    [ "$found" = "$expected" ] || fail "the settings in $where after the migration differ: $(diff <(echo "$expected") <(echo "$found") | tr '\n' ' ')"
    grep -qx "settings-$where network_state tile_network true" <<<"$state" || fail "the tile's state was not migrated into $where"
    ! grep -q "^settings-$where network_state slot_taken " <<<"$state" || fail "the user's own start left the slot taken in $where"
done
adb exec-out run-as "$PKG" cat no_backup/network-settings </dev/null >"$WORK/sealed.bin"
[ "$(head -c 1 "$WORK/sealed.bin")" = a ] || fail "the sealed file does not begin with key A's mark"
[ "$(stat -c %s "$WORK/sealed.bin")" -gt 40 ] || fail "the sealed file is too short to hold the settings"
for word in "$WORD" chain apps through choice lines; do
    ! grep -aq -- "$word" "$WORK/sealed.bin" || fail "the sealed file shows $word"
done
# A control first: the search sees a file of the app's that holds the word, else it would prove nothing.
adb shell run-as "$PKG" sh -c "'echo $WORD > files/$WORD-control'" </dev/null
grep -qx "./files/$WORD-control" <<<"$(files_holding "$WORD")" || fail "the search cannot see a file it put among the app's: it would prove nothing"
adb shell run-as "$PKG" rm files/"$WORD-control" </dev/null
for word in "$WORD" "$PROXY_KEY" "$RESOLVER"; do
    found=$(files_holding "$word")
    [ -z "$found" ] || fail "a file of the app's shows a value planted in the settings ($word): $found"
done
ok "the seven plain files were read into the sealed store and deleted; no file of the app's shows a value of theirs"

echo "== 2. the settings survive the network process's end"
before=$(remembered "$state")
kill_network
start_tunnel
within 20 vpn_up || fail "the tunnel did not come up again"
within 20 running || fail "the network part's service does not answer after the restart"
state=$(settings)
grep -qx "settings-store open lost false" <<<"$state" || fail "the store did not open after the restart: $(grep '^settings-store' <<<"$state")"
[ "$(remembered "$state")" = "$before" ] || fail "a restart changed the settings: $(remembered "$state" | tr '\n' ' ')"
settings_held false || fail "the tunnel holds the apps for the settings, which opened"
grep -q pong <<<"$(ping_from_shell)" || fail "adb's shell did not reach the server directly: the hold below proves nothing"
ok "after the network process's end every setting reads as before, and nothing is held"

echo "== 3. key A lost for good: the settings go, the process lives, the user is told, and every app is held"
# The sealed file's bytes before the key goes, to tell the file that cannot be opened from the one written anew after.
sealed_sum() {
    adb shell "run-as $PKG sha256sum no_backup/network-settings 2>/dev/null" </dev/null | tr -d '\r' | grep -oE '^[0-9a-f]{64}' || true
}
old_sum=$(sealed_sum)
[ -n "$old_sum" ] || fail "no sealed file before the key's loss: the step proves nothing"
grep -qE "^ *tunnel-key-deleted a$" <<<"$(dump tunnel-key-delete a)" || fail "key A could not be deleted"
kill_network
start_tunnel
within 20 vpn_up || fail "the tunnel did not come up with key A gone"
within 20 running || fail "the network part's service does not answer with key A gone: the process did not live"
state=$(settings)
grep -qx "settings-store open lost true" <<<"$state" || fail "with key A gone the store is not lost: $(grep '^settings-store' <<<"$state")"
# The start after the loss writes the network part's state anew (m2): a new file with that alone, never the old one's,
# told apart by its bytes (the review's E10: "sealed" alone said it of either). There too stand whether Android took the running tunnel's job (ADR 0034) and how many
# questions Android 10, and a debug build's any Android, was asked, and what the phone's own code says (ADR 0066): no settings.
grep -qxE "settings-file (absent|sealed)" <<<"$state" || fail "the file that cannot be opened stayed: $(grep '^settings-file' <<<"$state")"
[ "$(sealed_sum)" != "$old_sum" ] || fail "the file that cannot be opened stayed: its bytes are the same"
! grep -E '^settings-(memory|disk) ' <<<"$state" | grep -qvE '^settings-(memory|disk) network_state (always_on|lockdown|boot|returns|job|owner_(questions(_boot|_began|_until|_started|_missed|_a_day|_told)?|leak(_why|_of)?)) ' ||
    fail "a setting outlived its key: $(grep -E '^settings-(memory|disk) ' <<<"$state" | tr '\n' ' ')"
has_file no_backup/network-settings.lost || fail "the loss was not marked"
within 10 settings_held true || fail "the tunnel does not hold the apps after the loss"
within 10 notice_shown || fail "no notification says that Datapavan holds the apps"
record=$(notice)
grep -qF "Datapavan is holding your apps" <<<"$record" || fail "the notification does not say that the apps are held"
for word in "$WORD" chain resolver proxy; do
    ! grep -qiF -- "$word" <<<"$record" || fail "the notification names a setting ($word)"
done
SENTINEL_MARK=$(wc -l <"$WORK/sentinel.log")
sentinel_since() { tail -n +$((SENTINEL_MARK + 1)) "$WORK/sentinel.log"; }
! grep -q pong <<<"$(ping_from_shell)" || fail "adb's shell reached the server while every app is held"
device 6 "toybox nc -w 2 $HOST $SENTINEL_PORT </dev/null" >/dev/null
device 5 "echo held-udp | toybox nc -u -w 2 $HOST $SENTINEL_PORT" >/dev/null
sleep 1
[ -z "$(sentinel_since)" ] || fail "while every app is held, a connection reached this computer directly: $(sentinel_since | tr '\n' ' ')"
[ "$(route_count "$SHELL_UID" direct)" = 0 ] || fail "a flow of adb's shell went directly while every app is held"
# The engine keeps no flow of a held app's address to count on the held way (Android 15, 2026-11-30: none of the shell's,
# as verify-held-start.sh's step 4 found of its apps): what leaves the phone is the proof, above.
ok "with key A gone the settings went, the process lived, one notification names nothing, and every app is held"

echo "== 4. the network screen says so, and its button lets the apps go their way"
adb shell input keyevent KEYCODE_WAKEUP </dev/null
adb shell wm dismiss-keyguard </dev/null >/dev/null 2>&1 || true
adb shell am start -n "$PKG/$NETWORK_SCREEN" >/dev/null </dev/null
within 20 has_id settings-lost || fail "the network screen does not say that the settings were lost"
tap_id settings-lost-seen || fail "the card has no button to let the apps go their way"
within 10 settings_held false || fail "the apps are still held after the user read of the loss"
within 10 notice_gone || fail "the notification stayed after the user read of the loss"
has_file no_backup/network-settings.lost && fail "the loss's marker stayed after the user read of it"
within 10 gone_id settings-lost || fail "the card stayed after its button"
within 10 sh -c "adb shell 'printf \"GET /ping HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n\" | toybox nc -w 6 $HOST $PORT' </dev/null 2>&1 | grep -q pong" ||
    fail "after the button adb's shell did not reach the server directly"
ok "the card's button ends the hold, the marker and the notification, and the apps go their way"
no_crash_since "$run_mark" || fail "$(crash_said $? verify-sealed-settings.sh "$PKG")"
ok "no crash"
echo "SEALED SETTINGS CHECK PASSED"
