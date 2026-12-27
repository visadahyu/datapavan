#!/usr/bin/env bash
# Is an ordinary app told, on Android 10, that another app's special access changed? (ADR 0059's later step, "a watcher of the
# ops".) Brings each change about on an emulator, over adb, by taps in Android's own Settings, by an update, an uninstall and an
# install, with the watcher's process ended, and over a restart, and keeps beside it what the watcher was told and what the
# shell reads of every op before and after. check.py holds the cases and the check; lab/opwatch-probe is the first look at the
# same question (2026-12-10), whose other app this run uses.
#
#   lab/ops-watch/build.sh
#   lab/ops-watch/run.sh --serial emulator-NNNN --out DIR
#
# Android 10 is the question. Android 11 is the control: there the audit reads the ops, so the watcher's app registers nothing
# and only reads, and its reads must be the shell's. No other version, and never a phone: Settings is driven by taps, app
# preferences are reset and the device is restarted.
#
# The steps (check.py's CASES):
#   own:MODE, set:OP:MODE, uid:MODE   appops set, on the watcher's own usage access, the other app's op, the other app's UID
#   switch:OP                         Settings' page of the other app for that op, its switch tapped
#   guided:change|nothing             the watcher opens Settings' page of usage access; the switch is tapped, or not; Back
#   consent, forget                   Android's question for a VPN app, OK; the VPN app forgotten in Settings
#   ask-install                       an app whose "install unknown apps" was never set opens an APK; Back
#   reset                             Reset app preferences
#   update, uninstall, install        the other app, over adb
#   quiet                             a minute of nothing, with the watcher's memory and processor time
#   killed, reboot                    a change made while the watcher has no process, then the watcher opened
#
# DIR/run.txt what ran; DIR/cases/NAME.txt and NAME.log each case; DIR/summary.txt and rows.tsv the check's; DIR/screens what was
# on the screen where a tap found nothing. Exit status: check.py's.
set -uo pipefail
# Nothing here reads the script's own input, and the shared helpers' `adb shell` takes all it finds there: in the first run it
# was the list of the cases, and the run ended after the first case that tapped (GitHub's run 52087220282).
exec </dev/null

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
# shellcheck source=../../scripts/adb-ui.sh
source "$ROOT/scripts/adb-ui.sh"

SERIAL="" OUT=""
usage() { sed -n '9,10p' "${BASH_SOURCE[0]}" | sed 's/^# *//' >&2; exit 2; }
while [ $# -gt 0 ]; do
    case $1 in
        --serial) SERIAL=${2:-}; shift 2 || usage ;;
        --out) OUT=${2:-}; shift 2 || usage ;;
        *) usage ;;
    esac
done
[ -n "$SERIAL" ] && [ -n "$OUT" ] || usage
export ANDROID_SERIAL=$SERIAL

WATCHER=org.visadahyu.lab.opswatch
PEER=org.visadahyu.lab.opwatch.peer
STORE=org.visadahyu.lab.installsource.store
PEER_LABEL="Op watch peer (lab)"
TAG=OpsWatchLab
OPS="SYSTEM_ALERT_WINDOW GET_USAGE_STATS REQUEST_INSTALL_PACKAGES ACTIVATE_VPN"
WATCHER_APK=$ROOT/build/ops-watch/ops-watch.apk
PEER_APK=$ROOT/build/opwatch-probe-peer/opwatch-probe-peer.apk
STORE_APK=$ROOT/build/install-sources/store.apk

# adb, bounded, with nothing on its input: a loop's own input is not adb's to read.
ad() { timeout -k 5 90 adb "$@" </dev/null; }
sh_() { ad shell "$1" 2>/dev/null | tr -d '\r'; }
say() { echo "== $*" | tee -a "$OUT/run.log"; }
die() { echo "!! $*" | tee -a "$OUT/run.log" >&2; exit 1; }

[ "$(ad get-state 2>/dev/null)" = device ] || { echo "no device $SERIAL" >&2; exit 2; }
is_emulator || { echo "$SERIAL is not an emulator" >&2; exit 2; }
SDK_INT=$(sh_ 'getprop ro.build.version.sdk')
CASES=$(python3 -I "$HERE/check.py" --cases "${SDK_INT:-0}") || exit 2
for apk in "$WATCHER_APK" "$PEER_APK" "$STORE_APK"; do
    [ -f "$apk" ] || { echo "no $apk: lab/ops-watch/build.sh" >&2; exit 2; }
done
[ ! -e "$OUT/run.txt" ] || { echo "$OUT already holds a run" >&2; exit 2; }
mkdir -p "$OUT/cases" "$OUT/screens"
: >"$OUT/run.log"

# On CI, the image is the one pinned for its version, as scripts/emulator-shard.sh requires of the shards.
if [ "${GITHUB_ACTIONS:-}" = true ]; then
    expected=$(EMULATOR_IMAGES="${EMULATOR_IMAGES:-$ROOT/lab/sensor-log/emulator-images.tsv}" "$ROOT/scripts/emulator-image.sh" fingerprint "$SDK_INT")
    got=$(sh_ 'getprop ro.build.fingerprint')
    [ "$got" = "$expected" ] || die "the emulator booted $got, not the pinned $expected"
fi
{
    echo "sdk $SDK_INT"
    echo "android $(sh_ 'getprop ro.build.version.release')"
    echo "fingerprint $(sh_ 'getprop ro.build.fingerprint')"
    echo "commit ${GITHUB_SHA:-$(git -C "$ROOT" rev-parse HEAD)}"
    echo "date $(date -u +%Y-%m-%d)"
    [ -z "${GITHUB_RUN_ID:-}" ] || echo "github-run $GITHUB_RUN_ID"
    sha256sum "$WATCHER_APK" "$PEER_APK" "$STORE_APK" | sed 's/ .*\// /; s/^/apk /'
} >"$OUT/run.txt"

# --- What the cases are made of. FILE is the case's file, NAME its name; a step that could not be done says why in WHY. ---
home() { ad shell input keyevent KEYCODE_HOME >/dev/null 2>&1; sleep 1; }
mark() { ad shell "log -p i -t $TAG 'mark case=$NAME at=$1'"; }
appops() { ad shell appops set "$@" >>"$OUT/run.log" 2>&1; }
watcher_pid() { sh_ "pidof $WATCHER"; }
# The watcher's process and Android's score of it, or "none".
process() {
    sh_ "p=\$(pidof $WATCHER); if [ -n \"\$p\" ]; then echo \"$1 \$p \$(cat /proc/\$p/oom_score_adj)\"; else echo '$1 none'; fi" | sed 's/^/pid /' >>"$FILE"
}
# Every op of the three apps as the shell reads it, each on one line.
modes() {
    sh_ "for p in peer:$PEER own:$WATCHER store:$STORE; do for o in $OPS; do echo \"mode $1 \${p%%:*} \$o \$(appops get \${p#*:} \$o 2>&1 | tr '\\n' '|')\"; done; done" >>"$FILE"
}
# Opens the watcher's screen with an act; for "read", waits until it has read everything.
watcher() {
    local act=$1
    shift
    ad shell am start -f 0x10008000 -n "$WATCHER/$WATCHER.OpsWatchAct" --es act "$act" --es case "$NAME" "$@" >>"$OUT/run.log" 2>&1
}
watcher_read() {
    local _
    watcher read --es packages "$PEER,$WATCHER,$STORE"
    for _ in $(seq 1 20); do
        ! grep_whole -q "^done case=$NAME act=read" <<<"$(sh_ "logcat -d -v raw -s $TAG:I")" || return 0
        sleep 1
    done
    say "$NAME: the watcher did not read within 20 s"
}
keep_screen() {
    ad exec-out cat "$DUMP" >"$OUT/screens/$NAME-$1.xml" 2>/dev/null
    ad exec-out screencap -p >"$OUT/screens/$NAME-$1.png" 2>/dev/null
}
# Taps the text, or with "desc" the description, that is on the screen within some 20 s. No list is scrolled: every screen here
# shows what is tapped, and a scroll through a page that lacks it takes minutes.
tap() {
    local kind=$1 text at left top right bottom _
    shift
    for _ in $(seq 1 6); do
        dump_screen || true
        for text in "$@"; do
            at=$(ad shell cat "$DUMP" 2>/dev/null | tr -d '\r' | grep -o "$kind=\"$text\"[^>]*bounds=\"[^\"]*\"" | sed -n 1p |
                sed 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]"/\1 \2 \3 \4/')
            [ -n "$at" ] || continue
            read -r left top right bottom <<<"$at"
            ad shell input tap $(((left + right) / 2)) $(((top + bottom) / 2))
            return 0
        done
        sleep 2
    done
    keep_screen tap
    WHY="no \"$1\" on the screen"
    return 1
}
# Android's page of an op for one app, and its switch's title (AOSP's Settings; seen on Android 10, 2026-12-10).
page() {
    case $1 in
        SYSTEM_ALERT_WINDOW) echo "android.settings.action.MANAGE_OVERLAY_PERMISSION|Allow display over other apps" ;;
        GET_USAGE_STATS) echo "android.settings.USAGE_ACCESS_SETTINGS|Permit usage access" ;;
        REQUEST_INSTALL_PACKAGES) echo "android.settings.MANAGE_UNKNOWN_APP_SOURCES|Allow from this source" ;;
    esac
}
# In a task of its own, begun anew: a page opened before would only be brought back as it was.
start_page() { ad shell am start -f 0x10008000 "$@" >>"$OUT/run.log" 2>&1; sleep 3; }
boot_id() { timeout -k 5 20 adb shell cat /proc/sys/kernel/random/boot_id </dev/null 2>/dev/null | tr -d '\r'; }

step_switch() {
    local action title
    IFS='|' read -r action title <<<"$(page "$1")"
    start_page -a "$action" -d "package:$PEER"
    # Android 11 opens the list of the apps for this one, whichever app is asked for.
    if [ "$1" = SYSTEM_ALERT_WINDOW ] && [ "$SDK_INT" -ge 30 ]; then
        tap text "$PEER_LABEL" || return 1
        sleep 2
    fi
    tap text "$title"
}
step_guided() {
    local action title
    IFS='|' read -r action title <<<"$(page GET_USAGE_STATS)"
    watcher open --es action "$action" --es target "$PEER"
    sleep 4
    [ "$1" = nothing ] || tap text "$title" || return 1
    sleep 2
    back_to "$WATCHER/$WATCHER.OpsWatchAct" 15 2>>"$OUT/run.log" || { WHY="Back did not return to the watcher"; keep_screen back; return 1; }
}
step_consent() {
    start_page -n "$PEER/org.visadahyu.lab.opwatch.OpWatch" --es step vpn-prepare
    tap text OK
}
step_forget() {
    start_page -a android.settings.VPN_SETTINGS
    tap content-desc Settings && sleep 2 && tap text "Forget VPN" && sleep 2 && tap text Forget FORGET
}
step_ask() {
    start_page -n "$STORE/org.visadahyu.lab.installsource.InstallSourceAct" --es case "$NAME" --es act open --ei version 1
    sleep 2
    dump_screen || true
    keep_screen asked
    ad shell input keyevent KEYCODE_BACK
}
step_reset() {
    local _
    start_page -a android.settings.MANAGE_APPLICATIONS_SETTINGS
    tap content-desc "More options" && sleep 2 && tap text "Reset app preferences" && sleep 2 && tap text "Reset apps" || return 1
    # Settings resets in the background, some seconds after the tap.
    for _ in $(seq 1 20); do
        ! grep_whole -q 'REQUEST_INSTALL_PACKAGES: allow' <<<"$(sh_ "appops get $PEER REQUEST_INSTALL_PACKAGES")" || { sleep 1; continue; }
        return 0
    done
    WHY="nothing was reset within 20 s"
    return 1
}
adb_did() {
    local said
    said=$(ad "$@" 2>&1)
    echo "$said" >>"$OUT/run.log"
    grep -q Success <<<"$said" || { WHY="adb $1: $(tail -n 1 <<<"$said" | tr -d '\r')"; return 1; }
}
# The minute of nothing, and what the watcher's process takes in it: its processor time (clock ticks) and its memory.
step_quiet() {
    local pid from to pss
    pid=$(watcher_pid)
    from=$(sh_ "cat /proc/$pid/stat" | awk '{print $14 + $15}')
    sleep 60
    to=$(sh_ "cat /proc/$pid/stat" | awk '{print $14 + $15}')
    pss=$(sh_ "dumpsys meminfo $WATCHER" | awk '$1 == "TOTAL" && $2 ~ /^[0-9]+$/ && !n++ {print $2}')
    echo "cost seconds=60 ticks=$((${to:-0} - ${from:-0})) pss_kb=${pss:-unread}" >>"$FILE"
}
# The watcher's process ended as Android ends the process of an app the user left (am kill does it to no other); a change made
# meanwhile; the watcher opened again.
step_killed() {
    local pid how=kill i
    for i in $(seq 1 10); do
        ad shell am kill "$WATCHER"
        sleep 2
        pid=$(watcher_pid)
        [ -n "$pid" ] || break
    done
    if [ -n "$pid" ]; then
        how=force-stop
        ad shell am force-stop "$WATCHER"
        sleep 2
    fi
    echo "how $how" >>"$FILE"
    unseen_change
}
unseen_change() {
    appops "$PEER" SYSTEM_ALERT_WINDOW allow
    sleep 3
    # Read after the change: a process that came back by itself in between would be here.
    echo "gone $(sh_ "p=\$(pidof $WATCHER); echo \${p:-none}")" >>"$FILE"
    watcher none
    sleep 3
}
# A restart as a user makes one, through Android's power service, half a minute after the last change, so that Android has
# written it (docs/spikes/2026-12-bh3-ops-record.md, "The grant"). Android 10's shell may not ask for it: its root does.
# The log begins anew with the boot, so the case's mark is set after it.
step_reboot() {
    local before now="" up="" ask="svc power reboot" i
    [ "$SDK_INT" -ge 30 ] || ask="su 0 svc power reboot"
    before=$(boot_id)
    [ -n "$before" ] || { WHY="the boot's id was not read"; return 1; }
    sleep 30
    timeout -k 5 60 adb shell "$ask" </dev/null >>"$OUT/run.log" 2>&1
    for i in $(seq 1 150); do
        now=$(boot_id)
        if [ -n "$now" ] && [ "$now" != "$before" ]; then
            up=$(sh_ 'getprop sys.boot_completed')
            [ "$up" != 1 ] || break
        elif [ -n "$now" ] && [ "$i" -ge 45 ]; then
            break
        fi
        sleep 2
    done
    mark begin
    [ "$up" = 1 ] || { WHY="the emulator did not come back from its restart"; return 1; }
    awake
    for i in $(seq 1 30); do
        ! grep_whole -q RUNNING_UNLOCKED <<<"$(sh_ 'dumpsys user')" || break
        sleep 2
    done
    unseen_change
}
awake() {
    ad shell input keyevent KEYCODE_WAKEUP
    ad shell wm dismiss-keyguard >/dev/null 2>&1
    ad shell settings put system screen_off_timeout 1800000
    ad shell logcat -G 8M >/dev/null 2>&1
}

# Sets what the case begins from ("role.OP=mode,..." or "-"), where the op is not at it: the same mode again changes nothing.
prepare() {
    local part where mode package
    [ "$1" != - ] || return 0
    for part in ${1//,/ }; do
        where=${part%%=*} mode=${part#*=} package=$PEER
        [ "${where%%.*}" != own ] || package=$WATCHER
        appops "$package" "${where#*.}" "$mode"
    done
    sleep 2
}
one_case() {
    local step=$2 argument="" did=yes
    NAME=$1 FILE="$OUT/cases/$1.txt" WHY=""
    say "$NAME ($step)"
    echo "case $NAME" >"$FILE"
    home
    prepare "$3"
    process before
    modes before
    [ "$step" = reboot ] || mark begin
    case $step in *:*) argument=${step#*:} ;; esac
    case $step in
        own:*) appops "$WATCHER" GET_USAGE_STATS "$argument" ;;
        set:*) appops "$PEER" "${argument%%:*}" "${argument#*:}" ;;
        uid:*) appops --uid "$PEER" SYSTEM_ALERT_WINDOW "$argument" ;;
        switch:*) step_switch "$argument" ;;
        guided:*) step_guided "$argument" ;;
        consent) step_consent ;;
        forget) step_forget ;;
        ask-install) step_ask ;;
        reset) step_reset ;;
        update) adb_did install -r "$PEER_APK" ;;
        uninstall) adb_did uninstall "$PEER" ;;
        install) adb_did install "$PEER_APK" ;;
        quiet) step_quiet ;;
        killed) step_killed ;;
        reboot) step_reboot ;;
        *) WHY="no such step"; false ;;
    esac || did="no ${WHY:-the step failed}"
    echo "did $did" >>"$FILE"
    [ "$did" = yes ] || say "$NAME was not brought about: ${WHY:-the step failed}"
    # A callback comes within milliseconds; that none comes is asked of this window.
    sleep 4
    mark end
    modes after
    process after
    watcher_read
    sh_ "logcat -d -v raw -s $TAG:I" >"$OUT/log.txt"
    sed -n "/^mark case=$NAME at=begin\$/,\$p" "$OUT/log.txt" >"$OUT/cases/$NAME.log"
    echo end >>"$FILE"
}

# --- The run. ---
for setting in window_animation_scale transition_animation_scale animator_duration_scale; do ad shell settings put global "$setting" 0; done
awake
for package in $WATCHER $PEER $STORE; do ad uninstall "$package" >/dev/null 2>&1; done
for apk in "$PEER_APK" "$STORE_APK" "$WATCHER_APK"; do adb_did install "$apk" || die "$WHY"; done
NAME=start FILE=/dev/null
watcher_read
sh_ "logcat -d -v raw -s $TAG:I" >"$OUT/start.log"
grep_whole -q '^ready ' <"$OUT/start.log" || die "the watcher did not start"
while read -r -u 3 name step before; do
    one_case "$name" "$step" "$before" 3<&-
done 3<<<"$CASES"
home
for package in $WATCHER $PEER $STORE; do ad uninstall "$package" >/dev/null 2>&1; done
echo "ended $(date -u +%H:%M:%SZ)" >>"$OUT/run.txt"
python3 -I "$HERE/check.py" "$OUT"
