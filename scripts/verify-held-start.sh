#!/usr/bin/env bash
# N5's emulator check (ADR 0047, decision 7, the maintainer's decision of 2026-11-30; docs/VPN.md, "Advanced must not
# become the leak"): a start of the tunnel that the user did not make, before onboarding has run to its end, as Android's
# always-on VPN after a wipe, holds every app but Datapavan Advanced's own until onboarding's start step is passed. In the
# profile shard, after verify-profile.sh. Nothing names a real app or server: the formerly chained app is the project's
# workload app (scripts/workload-app), its tool the project's test tool (scripts/test-tool), the app never chained adb's
# shell, and the server and its sentinel are the test server on this computer (scripts/host-ports.sh).
#   1. the user's own start: ADR 0047's switch on and onboarding run to its end, by their files (debug builds), the
#      workload app chained, the tunnel started from the network screen, Advanced's own code set at its first gate, and
#      the test tool found in memory; the tunnel holds nothing (`routes-held false`, a debug build's dump line);
#   2. "Delete everything now" on the network screen while the tunnel runs (Wipe.Kind.FULL, the wipe the connected
#      PanicKit app's trigger runs too, without the fixture's connection): onboarding's file and the chain's go, the
#      running tunnel keeps its frozen copy and still holds nothing;
#   2b. the network process dies after the wipe (the maintainer's decision of 2026-12-22, ADR 0047 decision 7 as amended): the
#      tunnel comes back by itself with the wipe's copy, kept by a job in Android's own memory; the workload app goes through
#      the test tool again and nothing of it directly, no file says so, and Android's dump gives the job one size before the
#      wipe and after;
#   2c. the same with that job taken away: the tunnel comes back holding every app, and writes no file;
#   3. the network process ended, Android's always-on VPN set for Advanced through secure settings, without lockdown,
#      and the emulator restarted, so that Android itself starts the tunnel at the unlock as it starts a user's
#      always-on VPN, with `android.net.VpnService` (AOSP's Vpn.startAlwaysOnVpn): the tunnel runs, reads always-on,
#      holds every app (`routes-held true`) with the stores empty, and the ongoing notification says nothing of it;
#   4. held: the workload app's TCP and adb's shell's TCP to the test server fail, none of their flows direct
#      (`flow-route UID direct`), and a sentinel on this computer sees no connection or datagram of theirs, while a
#      control from Advanced's own UID reaches it directly (Advanced's own traffic aside);
#   5. onboarding, behind the code: the lock screen shows nothing of the hold; once the code is typed, onboarding opens
#      at its start step (the steps before it passed by its file, as a user who answered them has it) with its first
#      line saying that every app is held (`held-start`); "Start" there releases both apps, which then reach the server
#      directly, nothing being chained after the wipe, and the line goes.
# Android's always-on VPN is set through secure settings and a restart, as verify-onboarding.sh's step 10 does on the
# same emulators: Android reads `always_on_vpn_app` when the user starts, and adb's shell holds WRITE_SECURE_SETTINGS;
# the service itself cannot be started from adb (BIND_VPN_SERVICE guards it, and the lab's Play images refuse
# `adb root`), and a debug hook in the app could not run once its process is gone, nor would it be Android's start. The
# setting is cleared after and the emulator restarted again, so that no always-on VPN outlives the check.
#
#   scripts/verify-held-start.sh [Advanced's debug APK]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="${1:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
PKG=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
SERVICE=org.visadahyu.datapavan.network.NetworkVpnService
TOOL=org.visadahyu.datapavan.testtool
WORKLOAD=org.visadahyu.datapavan.workload
TOOL_PORT=10870
SHELL_UID=2000
CODE=246813
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

[ -n "${ANDROID_SERIAL:-}" ] || { echo "set ANDROID_SERIAL to the emulator's serial" >&2; exit 2; }
is_emulator || { echo "verify-held-start.sh runs on an emulator only" >&2; exit 2; }
SDK=$(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')
HOST=10.0.2.2
# The test server on ports of this computer found free and held until the check ends, with its sentinel at PORT+3.
# shellcheck source=scripts/host-ports.sh
. "$ROOT/scripts/host-ports.sh"
WORK="$(mktemp -d)"
CHAIN_XML="$WORK/chain.xml"
SERVER=""
ALWAYS_ON_SET=""

cleanup() {
    adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
    if [ -n "$ALWAYS_ON_SET" ]; then
        adb shell settings delete secure always_on_vpn_app >/dev/null 2>&1 || true
        adb shell settings put secure always_on_vpn_lockdown 0 >/dev/null 2>&1 || true
    fi
    adb shell am force-stop "$TOOL" >/dev/null 2>&1 || true
    adb uninstall "$TOOL" >/dev/null 2>&1 || true
    adb uninstall "$WORKLOAD" >/dev/null 2>&1 || true
    [ -z "$SERVER" ] || kill "$SERVER" 2>/dev/null || true
    rm -rf "$WORK"
    adb shell pm clear "$PKG" >/dev/null 2>&1 || true
}
check_evidence_on cleanup
host_server --sentinel "$WORK/sentinel.log" || exit 1
SENTINEL_PORT=$((PORT + 3))

dump() { adb shell dumpsys activity service "$PKG/$SERVICE" "$@" </dev/null | tr -d '\r'; }
running() { grep -q '^ *running true$' <<<"$(dump 2>/dev/null)"; }
held() { grep -q '^ *routes-held true$' <<<"$(dump 2>/dev/null)"; }
not_held() { grep -q '^ *routes-held false$' <<<"$(dump 2>/dev/null)"; }
state_of() { sed -n "s/^ *$1 //p" <<<"$(dump profile-state)"; }
tool_in_memory() { [ "$(state_of profile-tool)" = "memory chain true" ]; }
# How many of the flows the engine kept went the way $2 (direct, tool, tunnel:N) for the UID $1 (Engine.nativeFlowRoutes).
route_count() {
    local count
    count=$(awk -v uid="$1" -v route="$2" '$1 == "flow-route" && $2 == uid && $3 == route { print $4 }' <<<"$(dump)")
    echo "${count:-0}"
}
workload_log() { tag_log DatapavanWorkload; }
# Runs the workload app once with the extras given, and prints its log lines of that run (as verify-chain.sh's work).
work() {
    local runs
    runs=$(workload_log | grep -c "^done$" || true)
    start_w -n "$WORKLOAD/.WorkActivity" "$@" >/dev/null </dev/null
    for _ in $(seq 1 30); do [ "$(workload_log | grep -c "^done$")" -gt "$runs" ] && break; sleep 1; done
    workload_log | awk -v runs="$runs" '$0 == "done" { done++; next } done == runs'
}
# Runs a shell command on the device, killing it after $1 seconds: nc -u waits for more answers.
device() {
    local seconds=$1
    shift
    timeout "$seconds" adb shell "$@" </dev/null 2>&1 | tr -d '\r' || true
}
ping_from_shell() { device 10 "printf 'GET /ping HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n' | toybox nc -w 6 $1 $PORT"; }
reaches_server() { grep -q pong <<<"$(ping_from_shell "$HOST")"; }
# The app's files under no_backup and shared_prefs, as find names them from its data folder.
files_of() {
    adb shell run-as "$PKG" sh -c "'cd /data/data/$PKG && find no_backup shared_prefs -type f 2>/dev/null'" </dev/null | tr -d '\r' | sort
}
has_file() { grep -qx "$1" <<<"$(files_of)"; }
# Whether Android lists the package's VPN as the one up: Android names its owner, as OwnerUid from Android 11 on and as
# EstablishingAppUid on Android 10 (vpn_owner_pattern; 2026-12-09, seen on dp-api29).
vpn_up() { vpn_is_up "$PKG"; }
locked_screen() { dump_screen && has_id lock-code; }
# Types the code into the field tagged $1 and taps the button tagged $2, as verify-profile.sh does.
type_code() {
    tap_id "$1" || fail "no field $1 on the screen"
    sleep 1
    adb shell input text "$3" </dev/null
    adb shell input keyevent KEYCODE_ESCAPE >/dev/null 2>&1 </dev/null || true
    tap_id "$2" || fail "no button $2 on the screen"
}
# Restarts the emulator and waits until its user is unlocked; the emulator has no PIN here.
reboot_and_unlock() {
    # A restart empties the crash buffer: a crash before it is read now.
    no_crash_since "$run_mark" || fail "$(crash_said $? verify-held-start.sh "$PKG"), before a restart"
    adb shell sync </dev/null
    adb reboot </dev/null
    sleep 20
    timeout 300 adb wait-for-device </dev/null
    for _ in $(seq 1 120); do
        [ "$(adb shell getprop sys.boot_completed </dev/null 2>/dev/null | tr -d '\r')" = 1 ] && break
        sleep 2
    done
    sleep 5
    for _ in 1 2 3; do
        adb shell input keyevent KEYCODE_WAKEUP </dev/null
        adb shell wm dismiss-keyguard </dev/null >/dev/null 2>&1 || true
        sleep 3
        grep -q 'RUNNING_UNLOCKED' <<<"$(adb shell dumpsys user </dev/null | tr -d '\r')" && { home_settled; return 0; }
    done
    fail "the emulator did not unlock after its restart"
}

fail() {
    check_failed "$*"
    echo "HELD START CHECK FAILED: $*" >&2
    echo "the service's lines:" >&2
    dump 2>/dev/null | grep -E '^ *(running|always-on|routes-held|flow-route) ' >&2 || true
    echo "the app's files: $(files_of 2>/dev/null | paste -sd ' ' -)" >&2
    if adb shell uiautomator dump "$DUMP" >/dev/null 2>&1 </dev/null; then
        echo "On screen:" >&2
        adb shell cat "$DUMP" </dev/null | grep -o 'text="[^"]\+"' | head -20 >&2 || true
    fi
    adb logcat -d -b crash </dev/null 2>/dev/null | tail -30 >&2 || true
    exit 1
}
ok() { echo "ok: $*"; }

"$ROOT/scripts/test-tool/build.sh" >/dev/null
"$ROOT/scripts/workload-app/build.sh" >/dev/null
# The device's time before the install: a crash of the app from here on, across the restarts too, fails the check.
run_mark=$(log_mark)
adb install -r "$APK" >/dev/null
clear_data "$PKG" || fail "the data of $PKG was not cleared"
for app in "$TOOL" "$WORKLOAD"; do adb uninstall "$app" >/dev/null 2>&1 || true; done
adb install "$ROOT/build/test-tool/test-tool.apk" >/dev/null
adb install "$ROOT/build/workload-app/workload-app.apk" >/dev/null
WORKLOAD_UID=$(adb shell cmd package list packages -U "$WORKLOAD" </dev/null | tr -d '\r' | sed -n "s/^package:$WORKLOAD uid:\([0-9]*\)$/\1/p")
[ -n "$WORKLOAD_UID" ] || fail "the workload app did not install"
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
# Onboarding's start asks for notifications on Android 13 and later: granted here, so that "Start" asks nothing.
[ "$SDK" -lt 33 ] || adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
[ "$SDK" -lt 37 ] || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK
adb shell cmd locale set-app-locales "$PKG" --locales en >/dev/null 2>&1 </dev/null || true

echo "== 1. the user's own start, with the workload app chained"
adb shell am force-stop "$PKG"
# The switch on, as a user who answered "Yes" has it, and onboarding run to its end (adb-ui.sh's setup_done).
adb shell run-as "$PKG" sh -c "'mkdir -p /data/data/$PKG/no_backup && printf on > /data/data/$PKG/no_backup/profile'" </dev/null
setup_done "$PKG"
printf '%s\n' "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>" "<map>" "<boolean name='on' value='true' />" \
    "<boolean name='all_apps' value='false' />" "<set name='apps'>" "<string>$WORKLOAD</string>" "</set>" "</map>" >"$CHAIN_XML"
adb exec-in "run-as $PKG sh -c 'mkdir -p /data/data/$PKG/shared_prefs && cat > /data/data/$PKG/shared_prefs/chain.xml'" <"$CHAIN_XML"
# The phone reaches the test server before any tunnel is up: what the apps reach below then tells of the tunnel alone. On CI run
# 51458051099 (Android 15) the emulator's Wi-Fi had carried nothing since its boot, Android having never validated it, and the
# step after the wipe blamed the tool's way. There Wi-Fi is turned off and on once.
if ! within 20 reaches_server; then
    if [ "$HOST" = 10.0.2.2 ]; then
        echo "  note: the emulator does not reach this computer's test server; its Wi-Fi is turned off and on" >&2
        adb shell svc wifi disable </dev/null
        sleep 3
        adb shell svc wifi enable </dev/null
    fi
    within 60 reaches_server ||
        fail "the phone does not reach this computer's test server at $HOST:$PORT with no tunnel up: its own network, not Advanced"
fi
clear_log
adb shell am start-foreground-service -n "$TOOL/.ToolService" --ei port "$TOOL_PORT" --es user datapavan --es password lab --ez any true >/dev/null </dev/null
# The network screen's debug extra starts the tunnel with the user's own action, before the lock (as verify-profile.sh's
# start_tunnel), bounded: `am start -W` can wait for ever.
timeout -k 5 60 adb shell am start -W -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null </dev/null || true
within 20 vpn_up || fail "the user's own start did not bring the tunnel up: $VPN_READ"
within 15 has_id lock-set-code || fail "under the profile, the network screen did not ask for a code first"
tap_id lock-set-code
adb shell input text "$CODE" </dev/null
tap_id lock-set-again
adb shell input text "$CODE" </dev/null
adb shell input keyevent KEYCODE_ESCAPE >/dev/null 2>&1 </dev/null || true
tap_id lock-set-save || fail "no button to set the code"
within 20 gone_id lock-set-code || fail "the code was not set"
within 60 tool_in_memory || fail "the service did not find the test tool for the chained app: $(state_of profile-tool)"
not_held || fail "the user's own start holds the apps"
# What Android's dump says of the job that keeps a wipe's copy (Carried.kt): the size of its extras, never what they hold.
job_size() {
    adb shell dumpsys jobscheduler "$PKG" </dev/null | tr -d '\r' | grep -A60 CarriedJob |
        sed -n 's/.*Transient extras: mParcelledData.dataSize=\([0-9]*\).*/\1/p' | head -1 || true
}
within 10 sh -c "adb shell dumpsys jobscheduler $PKG </dev/null | grep -q CarriedJob" || fail "no job of the running tunnel's is there"
size_before=$(job_size)
[ -n "$size_before" ] || fail "Android's dump gives no size for the job's extras"
ok "the user's own start holds nothing; the workload app is chained through the test tool, found in memory"

echo "== 2. Delete everything now while the tunnel runs"
within 15 tap_id wipe-now || fail "the network screen shows no Delete everything now under the profile"
# The confirmation's button, by its exact words: Android's dialog window carries no test tags.
within 10 tap_text "Delete everything" || fail "Delete everything now asked for no confirmation"
within 30 sh -c "! adb shell run-as $PKG ls no_backup </dev/null | tr -d '\r' | grep -q '^wipe-'" || fail "the wipe's markers stayed"
sleep 3
has_file no_backup/setup && fail "the wipe left onboarding's file"
has_file shared_prefs/chain.xml && fail "the wipe left the chain's settings"
# The chain's settings are a section of the file sealed under key A, which chain.xml above was read into (W9, part 3b).
has_file no_backup/network-settings && fail "the wipe left the sealed settings"
[ "$(state_of profile-frozen)" = true ] || fail "the running tunnel's chain was not frozen at the wipe"
vpn_still_up "$PKG" || fail "the tunnel stopped at the wipe: $VPN_READ"
not_held || fail "the tunnel that runs through the wipe holds the apps: its frozen copy must keep working"
ok "the wipe took onboarding's file and the chain; the running tunnel keeps its frozen copy and holds nothing"

echo "== 2b. the network process dies after the wipe: the tunnel goes on as it was"
[ "$(job_size)" = "$size_before" ] || fail "the wipe changed the job's size: $size_before before it, $(job_size) after"
# No file of a run after the wipe: it would say that the tunnel went on.
no_trace() { ! grep -qE '^no_backup/(setup|network-settings)$' <<<"$(files_of)"; }
# The tool takes any user name and password here, and says a hash of what it was given: the ones after the return must be those
# before it. (With a password of the check's own, which Advanced never had, no session was let in: CI runs 51194020534 and
# 51199169896, the first in which this step ran.)
tool_login() { adb logcat -d -s DatapavanTestTool </dev/null | tr -d '\r' | sed -n 's/.*password any \([0-9a-f]*\)$/\1/p' | tail -1; }
log=$(work --es tcp "$HOST:$PORT")
grep -q "^tcp $HOST:$PORT pong$" <<<"$log" || fail "after the wipe the chained app did not reach the server through the tool: $log"
login=$(tool_login)
[ -n "$login" ] || fail "the tool was given no user name and password"
end_network_process "$PKG" || fail "the network process could not be ended"
within 30 vpn_up || fail "the tunnel did not come back after the wipe and its process's death: $VPN_READ"
within 20 running || fail "the network part's service does not answer after its return"
[ "$(state_of profile-frozen)" = true ] || fail "the tunnel came back without the wipe's copy"
not_held || fail "the tunnel came back with the wipe's copy and holds the apps"
# The tool is searched for again first, and the app held until its port's owner is confirmed.
log=""
for _ in $(seq 1 12); do
    log=$(work --es tcp "$HOST:$PORT")
    ! grep -q "^tcp $HOST:$PORT pong$" <<<"$log" || break
    sleep 3
done
grep -q "^tcp $HOST:$PORT pong$" <<<"$log" || fail "after its return the chained app did not reach the server through the tool: $log"
[ "$(tool_login)" = "$login" ] || fail "after its return the tool was given another user name or password: $(tool_login), $login before"
[ "$(route_count "$WORKLOAD_UID" tool)" -gt 0 ] || fail "after its return no flow of the chained app went through the tool"
[ "$(route_count "$WORKLOAD_UID" direct)" = 0 ] || fail "after its return a flow of the chained app went directly"
no_trace || fail "the return after the wipe left a file: $(files_of | paste -sd ' ' -)"
[ "$(job_size)" = "$size_before" ] || fail "the return changed the job's size: $size_before, now $(job_size)"
ok "after the wipe and a death the tunnel came back as it was: the chained app through the tool, nothing directly, no file, the job of one size"

echo "== 2c. the same with the copy gone from Android's memory: every app is held"
adb shell cmd jobscheduler cancel "$PKG" 7300 </dev/null >/dev/null || fail "Android did not cancel the job"
end_network_process "$PKG" || fail "the network process could not be ended a second time"
within 30 vpn_up || fail "without the copy the tunnel did not come back: $VPN_READ"
within 20 running || fail "the network part's service does not answer after its second return"
held || fail "the tunnel came back with no copy and does not hold the apps"
[ "$(state_of profile-frozen)" = false ] || fail "a copy came back from a job that was cancelled"
log=$(work --es tcp "$HOST:$PORT")
! grep -q "^tcp $HOST:$PORT pong$" <<<"$log" || fail "the formerly chained app reached the server while every app is held: $log"
[ "$(route_count "$WORKLOAD_UID" direct)" = 0 ] || fail "a flow of the formerly chained app went directly while every app is held"
no_trace || fail "the held return left a file: $(files_of | paste -sd ' ' -)"
ok "with no copy the tunnel came back holding every app, and left no file"

echo "== 3. Android's always-on VPN starts the tunnel again after a restart"
adb shell am force-stop "$PKG"
adb shell am force-stop "$TOOL"
adb shell settings put secure always_on_vpn_app "$PKG"
adb shell settings put secure always_on_vpn_lockdown 0
ALWAYS_ON_SET=1
sleep 3
reboot_and_unlock
within 90 running || fail "Android did not start the always-on tunnel after the restart"
grep -q '^ *always-on true lockdown false' <<<"$(dump)" || fail "the tunnel did not read always-on: $(dump | grep always-on)"
held || fail "Android's own start before onboarding is done does not hold the apps"
[ "$(state_of profile-tool)" = "none chain false" ] || fail "the stores are not empty after the wipe: $(state_of profile-tool)"
has_file no_backup/setup && fail "onboarding's file came back"
# Read whole: under pipefail, a grep -q that stops reading early fails the pipe, and the match would pass unseen.
grep -qF "Your apps cannot connect" <<<"$(adb shell dumpsys notification --noredact </dev/null | tr -d '\r')" &&
    fail "a notification says that the apps are held, which only the screens behind the code say"
ok "Android's always-on start holds every app, the stores empty; no notification says so"

echo "== 4. the formerly chained app and an app never chained are held, Advanced's own aside"
SENTINEL_MARK=$(wc -l <"$WORK/sentinel.log")
sentinel_since() { tail -n +$((SENTINEL_MARK + 1)) "$WORK/sentinel.log"; }
log=$(work --es tcp "$HOST:$PORT")
grep -q "^tcp $HOST:$PORT pong$" <<<"$log" && fail "the formerly chained app reached the server while every app is held: $log"
grep -q pong <<<"$(ping_from_shell "$HOST")" && fail "adb's shell, never chained, reached the server while every app is held"
work --es tcp "$HOST:$SENTINEL_PORT" >/dev/null
device 6 "toybox nc -w 2 $HOST $SENTINEL_PORT </dev/null" >/dev/null
device 5 "echo held-udp | toybox nc -u -w 2 $HOST $SENTINEL_PORT" >/dev/null
sleep 1
[ -z "$(sentinel_since)" ] || fail "while every app is held, a connection reached this computer directly: $(sentinel_since | tr '\n' ' ')"
# The engine keeps no flow of a held app to count on the held way (part 3b's run of this check, 2026-11-30): the hold is
# proved by what did not arrive, the server's answer and the sentinel's lines, against the control below, and by no flow
# of theirs gone directly.
for uid in "$WORKLOAD_UID" "$SHELL_UID"; do
    [ "$(route_count "$uid" direct)" = 0 ] || fail "a flow of $uid went directly while every app is held"
done
# A control from Advanced's own UID, outside the hold, which goes directly: the sentinel sees what leaves.
device 6 "run-as $PKG toybox nc -w 2 $HOST $SENTINEL_PORT </dev/null" >/dev/null
sleep 1
grep -q '^tcp$' <<<"$(sentinel_since)" || fail "Advanced's own connection did not reach the sentinel: its own traffic is held, or the check proves nothing"
ok "both apps' TCP and UDP held: no answer, no flow direct, the sentinel saw nothing of them, only Advanced's own control"

echo "== 5. onboarding, behind the code, says so, and its start step releases the apps"
# The steps before the start passed, as a user who answered them has them, by onboarding's file while the tunnel runs:
# the start step is what releases.
adb shell run-as "$PKG" sh -c "'printf \"seen=what,profile,retention,tool\nsummary=off\n\" > /data/data/$PKG/no_backup/setup'" </dev/null
adb shell input keyevent KEYCODE_WAKEUP </dev/null
adb shell wm dismiss-keyguard </dev/null >/dev/null 2>&1 || true
adb shell am start -n "$PKG/$NETWORK_SCREEN" >/dev/null </dev/null
within 20 locked_screen || fail "after the restart, Advanced opened without its code"
gone_id held-start || fail "the lock screen says that the apps are held, before the code"
type_code lock-code lock-open "$CODE"
within 20 has_id setup-start || fail "onboarding did not open at its start step after the code"
has_id held-start || fail "onboarding's first line does not say that every app is held"
screen_has "Your apps cannot connect for now" || fail "onboarding's first line is not held_start's words"
held || fail "opening onboarding released the apps before its start step"
tap_id setup-start-button || fail "no Start on onboarding's start step"
within 20 not_held || fail "onboarding's start step did not release the apps"
within 15 gone_id held-start || fail "the held line stayed after the start step"
grep -q '^seen=.*start' <<<"$(adb shell run-as "$PKG" cat no_backup/setup </dev/null | tr -d '\r')" || fail "the start step was not passed"
log=$(work --es tcp "$HOST:$PORT")
grep -q "^tcp $HOST:$PORT pong$" <<<"$log" || fail "the formerly chained app did not reach the server after the start step: $log"
grep -q pong <<<"$(ping_from_shell "$HOST")" || fail "adb's shell did not reach the server after the start step"
for uid in "$WORKLOAD_UID" "$SHELL_UID"; do
    [ "$(route_count "$uid" direct)" -gt 0 ] || fail "no flow of $uid went directly after the start step, with nothing chained"
done
ok "the code first; then onboarding's first line says the apps are held, and Start releases both, nothing chained after the wipe"

adb shell input keyevent KEYCODE_HOME </dev/null
adb shell am force-stop "$PKG"
adb shell settings delete secure always_on_vpn_app >/dev/null
adb shell settings put secure always_on_vpn_lockdown 0
sleep 3
reboot_and_unlock
ALWAYS_ON_SET=""
no_crash_since "$run_mark" || fail "$(crash_said $? verify-held-start.sh "$PKG")"
ok "no crash"
echo "HELD START CHECK PASSED (Android $SDK)"
