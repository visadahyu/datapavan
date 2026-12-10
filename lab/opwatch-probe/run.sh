#!/usr/bin/env bash
# Runs the nine experiments of ADR 0059's later step (the research of 2026-12-10, "Experiments on dp-api29 with the
# fixture") on an Android 10 emulator, and prints one result line per experiment.
#
#   ANDROID_SERIAL=emulator-NNNN lab/opwatch-probe/run.sh
#
# It needs the dp-api29 emulator booted (read-only, as scripts/emulator-shards.sh boots its emulators) and the three
# APKs built: lab/opwatch-probe/build.sh, lab/opwatch-probe/build.sh --peer and scripts/fixture-app/build.sh. It
# installs them afresh (each build has its own throwaway key, so the old one is removed first), then runs:
#   1. appops set on each of the four ops for the fixture: a callback each time, none when the same mode is set again;
#   2. Settings' three per-app switches for the peer, "Reset app preferences" and the VPN consent dialog;
#   3. an uninstall and reinstall of the fixture: no callback, while getChangedPackages sees it;
#   5. the canary: the probe's own usage access, set by appops, and its read of its own mode;
#   7. startWatchingActive and startWatchingNoted for another app's ops;
#   8. usage events after the peer sends the user to Settings' three per-app pages;
#   9. the peer's overlay over Settings' pages and the VPN dialog: drawn on top, or hidden;
#   6. GET_APP_OPS_STATS granted with pm grant, then getPackagesForOps, before and after a reboot;
#   4. a force-stop and a reboot: a change made meanwhile is missed, and nothing is replayed.
# 4 and 6 share the one reboot, so they run last. The emulator is read-only: nothing stays after it stops.
#
# Its logs, the window dumps and the screen captures go to build/opwatch-run/<time>/ under the repository root. Only an
# emulator of Android 10 is accepted: Settings is driven by taps, and a phone's screen is not this script's.
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
# shellcheck source=../../scripts/adb-ui.sh
source "$ROOT/scripts/adb-ui.sh"

: "${ANDROID_SERIAL:?set ANDROID_SERIAL to the dp-api29 emulator}"
export ANDROID_SERIAL
is_emulator || { echo "$ANDROID_SERIAL is not an emulator" >&2; exit 2; }
[ "$(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')" = 29 ] || { echo "$ANDROID_SERIAL is not Android 10" >&2; exit 2; }

P=org.visadahyu.lab.opwatch
PEER=org.visadahyu.lab.opwatch.peer
FIX=org.visadahyu.datapavan.fixture
SVC=org.visadahyu.lab.opwatch.Watcher
ACT=org.visadahyu.lab.opwatch.OpWatch
PROBE_APK=$ROOT/build/opwatch-probe/opwatch-probe.apk
PEER_APK=$ROOT/build/opwatch-probe-peer/opwatch-probe-peer.apk
FIXTURE_APK=$ROOT/build/fixture/fixture.apk
for apk in "$PROBE_APK" "$PEER_APK" "$FIXTURE_APK"; do
    [ -f "$apk" ] || { echo "no $apk: build it first (see the header)" >&2; exit 2; }
done
OUT=$ROOT/build/opwatch-run/$(date -u +%Y%m%dT%H%M%SZ)
mkdir -p "$OUT"

# The PID of Android's system server: a change between two experiments means Android restarted under the run.
ss_pid() { adb shell pidof system_server </dev/null 2>/dev/null | tr -d '\r'; }
SYSTEM_PID=$(ss_pid)
# The result line of one experiment, on stdout and in results.txt, marked when the system server restarted during it.
result() {
    local now note=""
    now=$(ss_pid)
    if [ "$now" != "$SYSTEM_PID" ]; then
        note=" [the system server restarted during this experiment: pid $SYSTEM_PID, now ${now:-none}; its log in $OUT]"
        adb logcat -d -b all -v epoch </dev/null >"$OUT/system-restart-$1.log" 2>&1 || true
        SYSTEM_PID=$now
    fi
    echo "experiment $1: $2$note" | tee -a "$OUT/results.txt"
}
# The probe's lines (both apps write under the tag OpWatch) since the last clear_log. As tag_log, but logcat pads a tag
# shorter than eight letters ("OpWatch :"), which tag_log's pattern does not take.
lines() {
    local log
    log=$(adb logcat -d -v epoch -s OpWatch </dev/null) || return
    tr -d '\r' <<<"$log" | awk -v mark="${LOG_CLEARED_AT:-0}" '$1 ~ /^[0-9]+\.[0-9]+$/ && $1 + 0 > mark + 0' |
        sed -n 's/.* OpWatch *: //p'
}
# How many of those lines match the extended regular expression $1.
count() { lines | grep -cE -- "$1" || true; }
# Keeps the lines of experiment $1 in its log file.
keep() { lines >"$OUT/experiment-$1.log"; }

# Runs the step $2 in the service of the app $1, with the extras after them, and waits up to 30 s for its done line.
step() {
    local app=$1 name=$2 before
    shift 2
    before=$(count "^$name done pkg=$app\$")
    adb shell am start-foreground-service -n "$app/$SVC" --es step "$name" "$@" </dev/null >/dev/null
    for _ in $(seq 1 30); do
        [ "$(count "^$name done pkg=$app\$")" -gt "$before" ] && return 0
        sleep 1
    done
    echo "step $name of $app: no done line within 30 s" >&2
    return 1
}

# The watcher's callbacks for the op $1 (as android:...) of the package $2.
callbacks() { count "^watch callback op=$1 pkg=$2 "; }

# Sets an op with appops and gives the callback two seconds to arrive. A check that a callback does not come keeps
# this fixed window.
appops_set() {
    adb shell appops set "$@" </dev/null >/dev/null
    sleep 2
}

# True when the switch of the per-app page on screen is on.
switch_on() {
    dump_screen || return 1
    adb shell cat "$DUMP" </dev/null 2>/dev/null | grep -qE 'resource-id="android:id/switch_widget"[^>]*checked="true"'
}

home() {
    adb shell input keyevent KEYCODE_HOME </dev/null
    sleep 1
}

# Waits up to 5 minutes for the emulator to come back from a reboot, each read bounded.
wait_boot() {
    timeout 300 adb wait-for-device </dev/null || return 1
    for _ in $(seq 1 100); do
        [ "$(timeout -k 5 20 adb shell getprop sys.boot_completed </dev/null 2>/dev/null | tr -d '\r')" = 1 ] && break
        sleep 3
    done
    [ "$(timeout -k 5 20 adb shell getprop sys.boot_completed </dev/null 2>/dev/null | tr -d '\r')" = 1 ] || return 1
    adb shell input keyevent KEYCODE_WAKEUP </dev/null
    adb shell wm dismiss-keyguard </dev/null >/dev/null 2>&1 || true
    sleep 5
}

op_of() {
    case $1 in
        SYSTEM_ALERT_WINDOW) echo android:system_alert_window ;;
        GET_USAGE_STATS) echo android:get_usage_stats ;;
        REQUEST_INSTALL_PACKAGES) echo android:request_install_packages ;;
        ACTIVATE_VPN) echo android:activate_vpn ;;
    esac
}

# --- Set-up: the three apps afresh, the animations off, the watcher started. ---
for setting in window_animation_scale transition_animation_scale animator_duration_scale; do
    adb shell settings put global "$setting" 0.0 </dev/null
done
adb shell input keyevent KEYCODE_WAKEUP </dev/null
adb shell wm dismiss-keyguard </dev/null >/dev/null 2>&1 || true
for app in $P $PEER $FIX; do adb uninstall "$app" </dev/null >/dev/null 2>&1 || true; done
for apk in "$PROBE_APK" "$PEER_APK" "$FIXTURE_APK"; do
    adb install --no-incremental "$apk" </dev/null >/dev/null || { echo "install of $apk failed" >&2; exit 1; }
done
home
clear_log
step $P watch
step $P changed-packages --es pkg $FIX
grep -q '^watch ready' <<<"$(lines)" || { echo "the watcher did not register" >&2; exit 1; }

# --- 1. appops set on the four ops of the fixture. ---
clear_log
summary=""
for name in SYSTEM_ALERT_WINDOW GET_USAGE_STATS REQUEST_INSTALL_PACKAGES ACTIVATE_VPN; do
    op=$(op_of $name)
    c0=$(callbacks "$op" $FIX)
    appops_set $FIX $name allow
    c1=$(callbacks "$op" $FIX)
    appops_set $FIX $name allow
    c2=$(callbacks "$op" $FIX)
    appops_set $FIX $name default
    c3=$(callbacks "$op" $FIX)
    summary="$summary $name:set=$((c1 - c0)),same=$((c2 - c1)),back=$((c3 - c2))"
done
# The UID's mode, as setUidMode sets it, for one op.
c0=$(callbacks android:system_alert_window $FIX)
appops_set --uid $FIX SYSTEM_ALERT_WINDOW allow
c1=$(callbacks android:system_alert_window $FIX)
appops_set --uid $FIX SYSTEM_ALERT_WINDOW default
reads=$(lines | grep -E "^watch read .* pkg=$FIX " | sed 's/.* check=\([^ ]*\) raw=\([^ ]*\)/\1|\2/' | sort | uniq -c | tr -s ' ' | paste -sd, -)
keep 1
result 1 "callbacks per change:$summary uid_mode:set=$((c1 - c0)); the read of each callback: $reads"

# --- 2. Settings' per-app switches, Reset app preferences, the VPN consent. All for the peer. ---
clear_log
summary=""
while IFS='|' read -r action title name; do
    op=$(op_of "$name")
    adb shell am start -a "$action" -d "package:$PEER" </dev/null >/dev/null
    sleep 3
    c0=$(callbacks "$op" $PEER)
    tap_text "$title" </dev/null >/dev/null 2>&1
    sleep 2
    on=no
    switch_on </dev/null && on=yes
    c1=$(callbacks "$op" $PEER)
    tap_text "$title" </dev/null >/dev/null 2>&1
    sleep 2
    off=yes
    switch_on </dev/null && off=no
    c2=$(callbacks "$op" $PEER)
    summary="$summary $name:on=$((c1 - c0))(switch_on=$on),off=$((c2 - c1))(switch_off=$off)"
    home
done <<'PAGES'
android.settings.action.MANAGE_OVERLAY_PERMISSION|Allow display over other apps|SYSTEM_ALERT_WINDOW
android.settings.USAGE_ACCESS_SETTINGS|Permit usage access|GET_USAGE_STATS
android.settings.MANAGE_UNKNOWN_APP_SOURCES|Allow from this source|REQUEST_INSTALL_PACKAGES
PAGES
# Reset app preferences, with something to reset: the peer's overlay and the fixture's install unknown apps allowed.
appops_set $PEER SYSTEM_ALERT_WINDOW allow
appops_set $FIX REQUEST_INSTALL_PACKAGES allow
before=$(count '^watch callback ')
adb shell am start -a android.settings.MANAGE_APPLICATIONS_SETTINGS </dev/null >/dev/null
sleep 3
reset=no
if tap_desc "More options" && sleep 2 && tap_text "Reset app preferences" && sleep 2 && tap_text "Reset apps"; then reset=yes; fi
# Settings resets in the background: up to 15 s for the first callback, then 3 s for the rest.
for _ in $(seq 1 15); do
    [ "$(count '^watch callback ')" -gt "$before" ] && break
    sleep 1
done
sleep 3
after=$(lines | grep -E '^watch callback ' | tail -n +$((before + 1)) | sed 's/^watch callback op=\([^ ]*\) pkg=\([^ ]*\).*/\1@\2/' | sort -u | paste -sd, -)
modes="peer_saw=$(adb shell appops get $PEER SYSTEM_ALERT_WINDOW </dev/null | tr -d '\r' | sed -n 's/.*: \([a-z]*\).*/\1/p' | head -1)"
modes="$modes fixture_install=$(adb shell appops get $FIX REQUEST_INSTALL_PACKAGES </dev/null | tr -d '\r' | sed -n 's/.*: \([a-z]*\).*/\1/p' | head -1)"
home
# The VPN consent dialog, asked by the peer, answered OK.
c0=$(callbacks android:activate_vpn $PEER)
adb shell am start -n "$PEER/$ACT" --es step vpn-prepare </dev/null >/dev/null
sleep 3
vpn_tap=no
tap_text "OK" </dev/null >/dev/null 2>&1 && vpn_tap=yes
sleep 3
c1=$(callbacks android:activate_vpn $PEER)
answer=$(lines | sed -n 's/^vpn-prepare \(answer=[a-z-]*\).*/\1/p' | tail -1)
home
keep 2
result 2 "switches:$summary; reset_app_preferences: tapped=$reset callbacks=${after:-none} then $modes; vpn_consent: tapped=$vpn_tap ${answer:-answer=none} callbacks=$((c1 - c0))"

# --- 3. Uninstall and reinstall of the fixture, its install unknown apps allowed before. ---
clear_log
appops_set $FIX REQUEST_INSTALL_PACKAGES allow
step $P changed-packages --es pkg $FIX
before=$(count "^watch callback op=[^ ]* pkg=$FIX ")
adb uninstall $FIX </dev/null >/dev/null
sleep 3
adb install --no-incremental "$FIXTURE_APK" </dev/null >/dev/null
sleep 3
after=$(count "^watch callback op=[^ ]* pkg=$FIX ")
mode=$(adb shell appops get $FIX REQUEST_INSTALL_PACKAGES </dev/null | tr -d '\r' | sed -n 's/.*: \([a-z]*\).*/\1/p' | head -1)
step $P changed-packages --es pkg $FIX
changed=$(lines | grep '^changed-packages since=' | tail -1 | cut -d' ' -f2-)
installed=$(lines | grep '^changed-packages installed ' | sed 's/^changed-packages installed //' | paste -sd'>' -)
keep 3
result 3 "callbacks_on_uninstall_and_reinstall=$((after - before)) install_unknown_apps_after=${mode:-unread}; getChangedPackages: $changed; first_install: $installed"

# --- 5. The canary: the probe's own usage access. ---
clear_log
c0=$(callbacks android:get_usage_stats $P)
appops_set $P GET_USAGE_STATS allow
c1=$(callbacks android:get_usage_stats $P)
step $P read --es pkg $P
own=$(lines | grep -E "^read read op=android:get_usage_stats pkg=$P " | tail -1 | sed 's/.*who=//')
cb_read=$(lines | grep -E "^watch read op=android:get_usage_stats pkg=$P " | tail -1 | sed 's/.*who=//')
keep 5
result 5 "own_change_callbacks=$((c1 - c0)); the callback's read: ${cb_read:-none}; a read of its own op: ${own:-none}"

# --- 7. The active and noted watchers, for another app's ops. ---
clear_log
step $P watch-active
step $PEER self-ops
sleep 2
step $P self-ops
sleep 2
reg=$(lines | grep -E '^watch-active (registered|refused|hidden)' | sed 's/^watch-active //' | sed 's/ interface=[^ ]*//' | paste -sd, -)
forms=$(lines | grep -E '^watch-active form ' | sed 's/^watch-active form //' | sort -u | paste -sd' ' -)
own=$(count '^watch-active callback .* who=own')
other=$(count '^watch-active callback .* who=other')
keep 7
result 7 "registration: $reg; callbacks own=$own other=$other (the peer noted and started its microphone and camera ops); forms on this Android: $forms"

# --- 8. Usage events after the peer sends the user to Settings' pages. ---
clear_log
appops_set $P GET_USAGE_STATS allow
since=$(( $(adb shell date +%s </dev/null | tr -d '\r') * 1000 - 1000 ))
for action in android.settings.action.MANAGE_OVERLAY_PERMISSION android.settings.USAGE_ACCESS_SETTINGS \
    android.settings.MANAGE_UNKNOWN_APP_SOURCES; do
    # A task of its own each time: the page opens in the peer's task, which a second start would only bring back.
    adb shell am start --activity-clear-task -n "$PEER/$ACT" --es step open-settings --es action "$action" --es target $PEER </dev/null >/dev/null
    sleep 3
    home
done
step $P usage-events --el since "$since"
classes=$(lines | grep '^usage-events event type=1 ' | sed 's/.* pkg=\([^ ]*\) class=\([^ ]*\).*/\1\/\2/' | paste -sd' ' -)
keep 8
result 8 "resumed in order: ${classes:-none}"

# --- 9. The peer's overlay over Settings' pages and the VPN dialog. ---
clear_log
appops_set $PEER SYSTEM_ALERT_WINDOW allow
step $PEER overlay-on
overlay_state() {
    local dump
    dump=$(adb shell dumpsys window windows </dev/null | tr -d '\r')
    printf '%s\n' "$dump" >"$OUT/experiment-9-$1-windows.txt"
    adb exec-out screencap -p </dev/null >"$OUT/experiment-9-$1.png"
    local shown visible hides top
    shown=$(awk '/Window #/{p=0} /OpWatchLabOverlay}:/{p=1} p' <<<"$dump" | sed -n 's/.*Surface: shown=\([a-z]*\).*/\1/p' | head -1)
    visible=$(awk '/Window #/{p=0} /OpWatchLabOverlay}:/{p=1} p' <<<"$dump" | sed -n 's/^ *isVisible=\([a-z]*\).*/\1/p' | head -1)
    hides=no
    grep -q 'HIDE_NON_SYSTEM_OVERLAY' <<<"$dump" && hides=yes
    # The private flags of the first window of Settings or the VPN dialogs, the screen under the overlay.
    top=$(awk '/Window #/{p=0} /Window #.*(com\.android\.settings\/|com\.android\.vpndialogs\/)/{n++; p=(n==1)} p' <<<"$dump" |
        sed -n 's/^ *pfl=\([A-Z_ ]*\).*/\1/p' | head -1 | tr ' ' '+')
    echo "$1:shown=${shown:-absent},visible=${visible:-absent},hide_flag_anywhere=$hides,under_pfl=${top:-none}"
}
summary=$(overlay_state home)
for action in android.settings.action.MANAGE_OVERLAY_PERMISSION android.settings.USAGE_ACCESS_SETTINGS \
    android.settings.MANAGE_UNKNOWN_APP_SOURCES; do
    # Again before each page: a no-op while the band is up, and it comes back if the peer's process was ended.
    step $PEER overlay-on
    adb shell am start -a "$action" -d "package:$P" </dev/null >/dev/null
    sleep 3
    summary="$summary $(overlay_state "${action##*.}")"
    home
done
step $PEER overlay-on
adb shell am start -n "$P/$ACT" --es step vpn-prepare </dev/null >/dev/null
sleep 3
summary="$summary $(overlay_state vpn-dialog)"
tap_text "Cancel" </dev/null >/dev/null 2>&1 || adb shell input keyevent KEYCODE_BACK </dev/null
home
step $PEER overlay-off
keep 9
result 9 "$summary (screen captures in $OUT)"

# --- 6, before the reboot: GET_APP_OPS_STATS. ---
clear_log
# Something for the answer to name: the fixture's install unknown apps allowed. Ops left at their default are not listed.
appops_set $FIX REQUEST_INSTALL_PACKAGES allow
step $P packages-for-ops
adb shell pm grant $P android.permission.GET_APP_OPS_STATS </dev/null
step $P packages-for-ops
step $P read --es pkg $FIX
before_reboot=$(lines | grep -E '^packages-for-ops (permission|answer|refused|hidden)' | sed 's/^packages-for-ops //' | paste -sd, -)
fixture_entries=$(lines | grep "^packages-for-ops entry pkg=$FIX " | sed 's/.* op=//' | paste -sd, -)
fixture_read=$(lines | grep -E "^read read op=android:request_install_packages pkg=$FIX " | tail -1 | sed 's/.*check=//')
keep 6-before-reboot
# Android 10 writes the package settings about ten seconds after a change: a reboot sooner can lose the grant (seen
# in this lab's first try, 2026-12-10). Thirty seconds, to read the grant across a reboot, not that delay.
sleep 30

# --- 4, part one: a force-stop of the probe while the fixture's overlay changes. ---
clear_log
step $P watch
adb shell am force-stop $P </dev/null
sleep 2
appops_set $FIX SYSTEM_ALERT_WINDOW allow
step $P watch
sleep 3
replayed=$(callbacks android:system_alert_window $FIX)
gap=$(lines | grep '^watch previous ' | tail -1 | sed 's/^watch previous //')
appops_set $FIX SYSTEM_ALERT_WINDOW ignore
alive=$(($(callbacks android:system_alert_window $FIX) - replayed))
keep 4-force-stop

# --- The reboot, and 4's part two: a change made before the watcher registers again. ---
# And one made a moment before the reboot, which Android writes to disk only some seconds later.
adb shell appops set $FIX GET_USAGE_STATS allow </dev/null >/dev/null
adb reboot </dev/null
sleep 10
wait_boot || { echo "the emulator did not come back from the reboot" >&2; exit 1; }
# The reboot's own new system server is not a restart under the run.
SYSTEM_PID=$(ss_pid)
clear_log
last_moment=$(adb shell appops get $FIX GET_USAGE_STATS </dev/null | tr -d '\r' | sed -n 's/.*GET_USAGE_STATS: \([a-z]*\).*/\1/p' | head -1)
appops_set $FIX REQUEST_INSTALL_PACKAGES allow
step $P watch
sleep 3
replayed_boot=$(callbacks android:request_install_packages $FIX)
gap_boot=$(lines | grep '^watch previous ' | tail -1 | sed 's/^watch previous //')
created=$(lines | grep '^service created ' | tail -1 | sed 's/^service created //')
appops_set $FIX REQUEST_INSTALL_PACKAGES default
alive_boot=$(($(callbacks android:request_install_packages $FIX) - replayed_boot))
keep 4-reboot
result 4 "force-stop: replayed=$replayed then live=$alive, last registration seen: $gap; reboot: replayed=$replayed_boot then live=$alive_boot, last registration: $gap_boot, new process: $created; a change set just before the reboot reads after it: ${last_moment:-default}"

# --- 6, after the reboot. ---
clear_log
grant=$(adb shell dumpsys package $P </dev/null | tr -d '\r' | grep -E 'GET_APP_OPS_STATS: granted=' | head -1 | tr -d ' ')
step $P packages-for-ops
after_reboot=$(lines | grep -E '^packages-for-ops (permission|answer|refused|hidden)' | sed 's/^packages-for-ops //' | paste -sd, -)
fixture_after=$(lines | grep "^packages-for-ops entry pkg=$FIX " | sed 's/.* op=//' | paste -sd, -)
keep 6-after-reboot
result 6 "before the reboot: $before_reboot, fixture: ${fixture_entries:-none}, unsafeCheckOpNoThrow_for_the_fixture=${fixture_read:-none}; after: ${grant:-no_grant_line}, $after_reboot, fixture: ${fixture_after:-none}"

echo "logs, window dumps and screen captures: $OUT"
