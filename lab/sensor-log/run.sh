#!/usr/bin/env bash
# BH2's spike of the sensor log (DESIGN §13.3, BH2; ADR 0060, decision 7): runs the scripted sessions on one device and
# checks them (lab/sensor-log/check.py); docs/spikes/2026-12-bh2-sensor-log.md says how, where, and what came out.
#
#   lab/sensor-log/run.sh --serial SERIAL --out DIR [--peer HOST:PORT] [--cases LIST] [--package PKG]
#                         [--phone (--fixture-only | --with-advanced [--attended] | --calls)] [--advanced APK] [--installed]
#                         [--ops [--update APK] | --record] [--no-check]
#
#   --serial     the device: an emulator (emulator-NNNN), or with --phone the lab's phone; every adb command names it
#   --out        where the run's files go (made; an existing run there is refused)
#   --peer       the lab's peer (lab/sensor-log/peer.py) as the device reaches it: 10.0.2.2:PORT from an emulator; needed
#                by the cases with traffic
#   --cases      some of the cases, comma-separated (check.py --cases lists them); by default all of the device's
#   --phone      the device is the lab's phone, not an emulator; then one of:
#     --fixture-only   the fixture's own outcomes, with no observer: Advanced on the phone is left as it is
#     --with-advanced  installs Advanced's debug build over the edition on the phone, at the maintainer's word only
#     --attended       the maintainer is at the phone and unlocks it after each screen-off; without it the cases that
#                      turn the screen off are skipped, since the phone has a PIN, which this script never enters
#     --calls          the maintainer's own phone (the Galaxy A56, 2026-12-21): the maintainer's real calls only (check.py
#                      --cases phone-calls), with no fixture, and Advanced's lab build, installed by the maintainer beside
#                      the released Advanced (--installed and --package are required). The run sends no key, tap or
#                      setting to the phone: it reads the call state and the audio mode before each step, starts the
#                      lab build's tunnel only once its preflight has read that no VPN is on and none is always-on, starts
#                      and stops the observer and the trace, reads the audio mode while the maintainer calls, and stops
#                      the lab build's tunnel at its end (never during a call)
#   --package    the package of the Advanced build to observe: org.visadahyu.datapavan.advanced by default; the lab's
#                build beside a released Advanced is org.visadahyu.datapavan.advanced.lab (-Pdatapavan.labPackage=true)
#   --advanced   Advanced's debug APK, built with the lab's trace (-Pdatapavan.labTrace=true -Pdatapavan.rustRelease=true);
#                by default android/app/build-advanced/outputs/apk/debug/app-debug.apk
#   --installed  the fixtures, and with --with-advanced Advanced's debug build, are installed already, by the maintainer
#                from their terminal (the lab's phone; the lane guard reads each install's path): the run checks that
#                they are there and installs nothing
#   --ops        BH3's spike instead: Android's own record of use, read with GET_APP_OPS_STATS granted over adb, beside
#                BH2's sessions, and the clipboard's and the grant's cases (check_ops.py --cases; "BH3's spike" below)
#   --update     with --ops, the same build with a higher version code, for the case grant-update
#                (lab/sensor-log/build-ops.sh makes both); by default build/ops-spike/advanced-update.apk
#   --record     BH3's build instead: whose each use was by Android's own record, as the product's log tells it with the mode
#                on, held to the fixtures' own lines (check_record.py --cases; "BH3's build" below)
#   --no-check   leaves the check to a later `lab/sensor-log/check.py DIR` (with --ops, then check_ops.py DIR; with --record,
#                check_record.py DIR alone)
#
# On an emulator it installs Advanced's debug build and the two fixtures, grants the VPN, usage access and the
# fixtures' permissions with adb, starts the tunnel, starts the network part's observer (`sensor-start`) and the
# engine's trace, runs each case (one per line of `check.py --cases`), then keeps the observer's dump, the trace, the
# fixture's lines and the log of the emulator. The product's own sensor log runs with the tunnel: its dump (`sensor-log`)
# is kept in product/ beside the run's other files, held to the same criteria, and what the run is judged by. On the lab's phone it keeps only the fixture's lines, the observer's
# sessions within the fixture's own uses (check.py --phone-filter), never the phone's log, and every package that is not
# the project's shows as "other" in the observer's dump (SensorSpike.kt); it checks the call state before each step
# that drives the screen and stops if a call is up; it changes no setting of the phone.
#
# BH3's spike (--ops; DESIGN §13.3, BH3; ADR 0060, decision 4; docs/spikes/2026-12-bh3-ops-record.md): the same fixtures
# and observer, no traffic and no trace. The record is asked without the grant, then `pm grant` gives it and the
# observer reads the record beside each session (OpsSpike.kt); the fixture then acts on the clipboard, each act followed
# by one reading of the clipboard's operation; every operation of the list is read once beside the shell's own dump; and,
# on emulators only, Advanced is updated, Android's reset of unused apps' permissions and hibernation are forced as
# Android's documentation says, and the device restarts, the grant read after each. On a phone it changes no setting: it
# grants the permission to the debug build and replaces the clipboard's clip, nothing else.
#
# BH3's build (--record; ADR 0060, decision 4): the product's own log, no trace and no reading of the spike's. A recording is made
# before the grant, one after it and before the yes in the app, and then, with the yes, the sessions that could make the rule
# name another app than the one that used the sensor: cameras held open and idle, two apps at once, two uses of one app, an app
# that only says it used the microphone, a copy of the second fixture in a work profile (on emulators, made and removed by
# the run), and recordings around a phone call. The log's dump is kept after each part; its two pages, the page about the record and the
# first fixture's own are read from the screen, on emulators; and the dump once more with the log's clock set on by more than an hour,
# and once after the grant was taken back. On a phone it leaves the debug build without the grant.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
ADB=$(command -v adb || echo "$SDK/platform-tools/adb")
ADVANCED=org.visadahyu.datapavan.advanced
# The released Advanced's package, which a lab build beside it (--package) must leave as it is.
RELEASED=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
FIX=org.visadahyu.lab.sensorfixture
FIX2=org.visadahyu.lab.sensorfixture.second
ACT=org.visadahyu.lab.sensorfixture.SensorFixture
RCV=org.visadahyu.lab.sensorfixture.SensorCommand
# The development permission that opens Android's record of use to an app that declares it (BH3's spike).
GRANT=android.permission.GET_APP_OPS_STATS
# The phone number the emulator's modem calls from (adb emu gsm): made up.
CALLER=5551234

SERIAL="" OUT="" PEER="" CASES="" PHONE=0 MODE="" ATTENDED=0 CHECK=1 INSTALLED=0 OPS=0 RECORD=0
UPDATE_APK="$ROOT/build/ops-spike/advanced-update.apk"
ADVANCED_APK="$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk"
usage() { sed -n '4,40p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2; exit 2; }
while [ $# -gt 0 ]; do
    case $1 in
        --serial) SERIAL=$2; shift 2 ;;
        --out) OUT=$2; shift 2 ;;
        --peer) PEER=$2; shift 2 ;;
        --cases) CASES=$2; shift 2 ;;
        --phone) PHONE=1; shift ;;
        --fixture-only) MODE=fixture-only; shift ;;
        --with-advanced) MODE=with-advanced; shift ;;
        --calls) MODE=calls; shift ;;
        --package) ADVANCED=$2; shift 2 ;;
        --attended) ATTENDED=1; shift ;;
        --advanced) ADVANCED_APK=$2; shift 2 ;;
        --installed) INSTALLED=1; shift ;;
        --ops) OPS=1; shift ;;
        # As the spike's run in what it installs, grants and leaves behind.
        --record) OPS=1 RECORD=1; shift ;;
        --update) UPDATE_APK=$2; shift 2 ;;
        --no-check) CHECK=0; shift ;;
        *) usage ;;
    esac
done
[ -n "$SERIAL" ] && [ -n "$OUT" ] || usage
[[ $ADVANCED =~ ^org\.visadahyu\.datapavan\.advanced(\.[a-z]+)?$ ]] || { echo "--package names an Advanced build of the project's" >&2; exit 2; }
NETWORK_SERVICE=$ADVANCED/org.visadahyu.datapavan.network.NetworkVpnService
# The call apps a run on the A56 names in the observer's dump and the trace (`sensor-start named=`): the two messengers
# whose calls it measures, and the phone's own call screens; every other app stays `other`.
CALL_APPS=com.whatsapp,com.imo.android.imoim,com.samsung.android.incallui,com.samsung.android.dialer,com.android.server.telecom

# adb with the device's serial, each command bounded at 90 s. Where a command fails and adb no longer sees the device,
# or hangs, it waits up to 3 min for the device (after `adb reconnect` for a hang) and tries once more: the A40 leaves
# adb for a while when it is unlocked, or stays listed while its shell no longer answers (its USB configuration changes
# as its storage is opened to the computer), which stopped its runs of 2026-12-21 at their unlocks. A command that fails
# with the device there (a permission Android 11 does not know, 255) is not tried again.
ad() {
    local code=0
    timeout -k 5 90 "$ADB" -s "$SERIAL" "$@" </dev/null || code=$?
    [ "$code" != 0 ] || return 0
    if [ "$code" != 124 ] && [ "$code" != 137 ]; then
        [ "$("$ADB" -s "$SERIAL" get-state </dev/null 2>/dev/null)" != device ] || return "$code"
    else
        timeout 20 "$ADB" -s "$SERIAL" reconnect </dev/null >/dev/null 2>&1 || true
    fi
    [ ! -d "${OUT:-}" ] || echo "== adb lost the device at: $1 ${2:-} ${3:-} ($code); waiting up to 3 min" >>"$OUT/run.log"
    timeout 180 "$ADB" -s "$SERIAL" wait-for-device </dev/null >/dev/null 2>&1 || true
    sleep 2
    timeout -k 5 90 "$ADB" -s "$SERIAL" "$@" </dev/null
}
say() { echo "== $*" | tee -a "$OUT/run.log"; }
die() { echo "!! $*" | tee -a "$OUT/run.log" >&2; exit 1; }

[ "$(ad get-state 2>/dev/null)" = device ] || { echo "no device $SERIAL" >&2; exit 1; }
qemu=$(ad shell getprop ro.kernel.qemu | tr -d '\r')$(ad shell getprop ro.boot.qemu | tr -d '\r')
if [[ $qemu == *1* ]]; then
    [ "$PHONE" = 0 ] || { echo "$SERIAL is an emulator; --phone is for the lab's phone" >&2; exit 2; }
    KIND=emulator
else
    [ "$PHONE" = 1 ] || { echo "$SERIAL is not an emulator: this runs on a phone only with --phone, the lab's phone" >&2; exit 2; }
    case $MODE in
        fixture-only) KIND=phone-fixture-only ;;
        with-advanced) KIND=phone ;;
        calls)
            KIND=phone-calls ATTENDED=1
            [ "$INSTALLED" = 1 ] && [ "$ADVANCED" != "$RELEASED" ] ||
                { echo "--calls observes the lab's build beside the released Advanced, installed by the maintainer: --installed --package $RELEASED.lab" >&2; exit 2; }
            ;;
        *) echo "on the lab's phone: --fixture-only, or --with-advanced at the maintainer's word" >&2; exit 2 ;;
    esac
fi
# BH3's spike reads the record through the observer in Advanced: not with the fixture alone, and not in the calls' session.
[ "$OPS" = 0 ] || [ "$KIND" = emulator ] || [ "$KIND" = phone ] || { echo "--ops runs on an emulator, or with --phone --with-advanced" >&2; exit 2; }
[ ! -e "$OUT/run.txt" ] || { echo "$OUT already holds a run" >&2; exit 2; }
mkdir -p "$OUT"
: >"$OUT/run.log"
RUN=r$(date -u +%Y%m%d%H%M%S)
SDK_INT=$(ad shell getprop ro.build.version.sdk | tr -d '\r')
CASE_LIST=check.py
[ "$OPS" = 0 ] || CASE_LIST=check_ops.py
[ "$RECORD" = 0 ] || CASE_LIST=check_record.py
[ -n "$CASES" ] || CASES=$(python3 -I "$HERE/$CASE_LIST" --cases "$KIND" | paste -sd, -)
case ,$CASES, in *,grant-update,*) [ -f "$UPDATE_APK" ] || die "no update of Advanced at $UPDATE_APK: lab/sensor-log/build-ops.sh" ;; esac
if [ "$KIND" = emulator ]; then
    FIXTURES="$ROOT/build/sensor-fixture"
    APK1="$FIXTURES/sensor-fixture.apk" APK2="$FIXTURES/sensor-fixture-second.apk"
else
    FIXTURES="$ROOT/build/sensor-fixture-lab-phone"
    APK1="$FIXTURES/sensor-fixture-lab-phone.apk" APK2="$FIXTURES/sensor-fixture-lab-phone-second.apk"
fi
# The maintainer's own phone (--calls) gets no fixture.
if [ "$KIND" != phone-calls ]; then
    [ -f "$APK1" ] && [ -f "$APK2" ] || die "the fixture is not built: lab/sensor-fixture/build.sh$([ "$KIND" = emulator ] || echo ' --lab-phone')"
fi
case ,$CASES, in *,comm-echo*|*,comm-sparse*|*,comm-upload*|*,comm-camera-echo*|*,comm-burst*|*,echo-*|*,comm-ack*)
    [ -n "$PEER" ] || die "the cases with traffic need --peer HOST:PORT" ;;
esac

# On CI, the image is the one pinned for its version (lab/sensor-log/emulator-images.tsv; scripts/emulator-image.sh pin
# leaves its mark before the emulator starts), as scripts/emulator-shard.sh requires of the shards.
if [ "${GITHUB_ACTIONS:-}" = true ] && [ "$KIND" = emulator ]; then
    mark=${PIN_MARK:-${RUNNER_TEMP:-/tmp}/emulator-image-pinned}
    [ -s "$mark" ] || die "the AVD was not set on the pinned image (scripts/emulator-image.sh pin's lines above)"
    expected=$(EMULATOR_IMAGES="$HERE/emulator-images.tsv" "$ROOT/scripts/emulator-image.sh" fingerprint "$SDK_INT")
    fingerprint=$(ad shell getprop ro.build.fingerprint | tr -d '\r')
    [ "$fingerprint" = "$expected" ] || die "the emulator booted $fingerprint, not the pinned $expected"
    say "the image is the one pinned for API level $SDK_INT ($(cat "$mark"))"
fi

# The phone's audio mode as its audio policy states it (AUDIO_MODE_NORMAL, AUDIO_MODE_IN_COMMUNICATION, ...): read only.
# A number is read as its mode's name (audio.h's audio_mode_t); where the audio policy's dump has no phone state, the
# audio service's own line is read (`mode (external) = IN_CALL`, or the internal one).
phone_mode() {
    local mode
    mode=$(ad shell dumpsys media.audio_policy | tr -d '\r' | sed -n 's/^ *Phone state: *//p' | head -1)
    if [ -z "$mode" ]; then
        mode=$(ad shell dumpsys audio | tr -d '\r' | sed -n 's/^.*mode (external) *= *\([A-Z_]*\).*$/\1/p; s/^.*mode (internal) *= *\([A-Z_]*\).*$/\1/p' | head -1)
    fi
    case $mode in
        0) mode=NORMAL ;; 1) mode=RINGTONE ;; 2) mode=IN_CALL ;; 3) mode=IN_COMMUNICATION ;;
        4) mode=CALL_SCREENING ;; 5) mode=CALL_REDIRECT ;; 6) mode=COMMUNICATION_REDIRECT ;;
    esac
    case $mode in "" | AUDIO_MODE_*) echo "$mode" ;; *) echo "AUDIO_MODE_$mode" ;; esac
}
# The phone's own call state, before each step that drives its screen: never during a call (the lab phone's rules). On
# the maintainer's own phone (--calls) before every step that changes anything, with its audio mode normal too: an
# app's call (a messenger's) leaves the call state idle and sets the mode.
idle() {
    [ "$KIND" = emulator ] && return 0
    local states mode
    states=$(ad shell dumpsys telephony.registry | tr -d '\r' | sed -n 's/.*mCallState=\([0-9]*\).*/\1/p' | sort -u | paste -sd, -) ||
        states="unread"
    [ "$states" = 0 ] || die "the phone's call state is '$states', not idle: the run stops and drives nothing"
    [ "$KIND" = phone-calls ] || return 0
    mode=$(phone_mode) || mode=""
    [ "$mode" = AUDIO_MODE_NORMAL ] || die "the phone's audio mode is '${mode:-unread}', not normal: the run stops and drives nothing"
}
# The same, as a test that stops nothing: no call and, on the maintainer's own phone, the audio mode normal.
phone_quiet() {
    local states
    states=$(ad shell dumpsys telephony.registry | tr -d '\r' | sed -n 's/.*mCallState=\([0-9]*\).*/\1/p' | sort -u | paste -sd, -) ||
        return 1
    [ "$states" = 0 ] || return 1
    [ "$KIND" != phone-calls ] || [ "$(phone_mode)" = AUDIO_MODE_NORMAL ]
}
# The phone unlocked, read only: the run waits for the maintainer, and presses nothing (--calls).
unlocked() {
    local i
    for i in $(seq 1 300); do
        grep -q 'isKeyguardShowing=true' <<<"$(ad shell dumpsys window | tr -d '\r')" || return 0
        [ "$i" != 1 ] || say "the phone is locked: unlock it, please (waiting up to 5 min; the run presses nothing)"
        sleep 1
    done
    die "the phone stayed locked"
}
# The VPNs Android has up now, one line each, read from its networks: "OWNER_UID" (or "?"); fails where the networks
# cannot be read.
vpns_up() {
    local dump
    dump=$(ad shell dumpsys connectivity | tr -d '\r' | grep 'NetworkAgentInfo' || true)
    [ -n "$dump" ] || return 1
    grep 'Transports: VPN' <<<"$dump" | sed -n 's/.*OwnerUid: \([0-9]*\).*/\1/p; t; s/.*/?/p' || true
}
# The preflight of the maintainer's own phone (--calls), all read, nothing changed: no call, the audio mode normal, the
# lab's build installed as a debug build beside the released Advanced, no VPN always-on, and no VPN up: only one VPN can
# be active at a time, and the lab build's tunnel would take the place of the released Advanced's (or of any other app's)
# and, where that one is always-on, could not start. The maintainer switches them off; the run never does.
calls_preflight() {
    local always up released_uid own_uid
    idle
    grep -q 'DEBUGGABLE' <<<"$(ad shell dumpsys package "$ADVANCED" | tr -d '\r' | grep -m1 'pkgFlags=' || true)" ||
        die "$ADVANCED is not installed as a debug build: install the lab's build first (from your terminal)"
    released_uid=$(uid_of "$RELEASED")
    always=$(ad shell settings get secure always_on_vpn_app | tr -d '\r')
    case $always in
        "" | null) ;;
        "$RELEASED") die "Datapavan Advanced 0.2.1 is the always-on VPN: in Settings, Connections, More connection settings, VPN, Datapavan Advanced's gear, switch Always-on VPN off and its tunnel off, then run again (the run changes no setting)" ;;
        *) die "another app is the always-on VPN: switch its Always-on VPN and its tunnel off in Settings, VPN, for the session, then run again (the run changes no setting)" ;;
    esac
    up=$(vpns_up) || die "Android's networks could not be read (dumpsys connectivity): the run cannot tell whether a VPN is on, and stops"
    # The lab build's own tunnel, left on by a run stopped during a call, is the run's own.
    own_uid=$(uid_of "$ADVANCED")
    up=$(grep -vx "$own_uid" <<<"$up" || true)
    if [ -n "$up" ]; then
        if [ -n "$released_uid" ] && grep -qx "$released_uid" <<<"$up"; then
            die "Datapavan Advanced 0.2.1's VPN is on: switch its tunnel off in the app (and keep Always-on VPN off), then run again (the run changes no setting)"
        fi
        die "a VPN is on ($(wc -l <<<"$up") of them, not the released Advanced's): switch it off for the session, then run again (the run changes no setting)"
    fi
    say "preflight: no call, the audio mode normal, $ADVANCED a debug build, no VPN on and none always-on$([ -z "$released_uid" ] || echo ", $RELEASED installed and left as it is")"
}
screen_on() {
    idle
    ad shell input keyevent KEYCODE_WAKEUP
    sleep 1
    if [ "$KIND" = emulator ]; then
        ad shell wm dismiss-keyguard >/dev/null 2>&1 || true
        sleep 1
    else
        local i
        for i in $(seq 1 300); do
            grep -q 'isKeyguardShowing=true' <<<"$(ad shell dumpsys window | tr -d '\r')" || return 0
            [ "$i" != 1 ] || say "the phone is locked: unlock it, please (waiting up to 5 min)"
            sleep 1
        done
        die "the phone stayed locked"
    fi
}
screen_off() {
    idle
    ad shell input keyevent KEYCODE_SLEEP
    sleep 1
}
home() {
    idle
    ad shell input keyevent KEYCODE_HOME
    sleep 1
}
# The case $2's activity of the fixture $1 in front, with the rest as extras.
front() {
    local pkg=$1 name=$2
    shift 2
    idle
    ad shell am start -n "$pkg/$ACT" --es run "$RUN" --es case "$name" "$@" >/dev/null
}
# The case $2 sent to the fixture $1's receiver, while it is not on screen.
send() {
    local pkg=$1 name=$2
    shift 2
    ad shell am broadcast -n "$pkg/$RCV" --es run "$RUN" --es case "$name" "$@" >/dev/null
}
# Waits up to $3 s until the case $1 has said done $2 times, in the fixture's own lines of the device's log.
wait_done() {
    local name=$1 count=$2 bound=$3 i n=0 log
    for i in $(seq 1 "$bound"); do
        log=$(ad logcat -d -v epoch -s SensorFixture:I 2>/dev/null || true)
        # Kept as read: the streamed log ends where adb loses the device.
        grep " run=$RUN " <<<"$log" >>"$OUT/fixture-cases.log" || true
        n=$(grep -c " run=$RUN case=$name .*kind=done" <<<"$log" || true)
        [ "$n" -ge "$count" ] && return 0
        sleep 1
    done
    say "the case $name did not end within $bound s ($n of $count)"
    return 1
}
net() { ad shell dumpsys activity service "$NETWORK_SERVICE" "$@" | tr -d '\r' | sed 's/^ *//'; }
uid_of() { ad shell cmd package list packages -U "$1" | tr -d '\r' | sed -n "s/^package:$1 uid:\([0-9]*\)$/\1/p"; }
device_ms() { echo $(( $(ad shell date +%s | tr -d '\r') * 1000 )); }
# Quick Settings' torch tile, tapped: the panel's dump is read in memory, never kept, and removed from the phone.
torch_tap() {
    idle
    ad shell cmd statusbar expand-settings >/dev/null
    sleep 2
    # The shell's own folder, not shared storage, where another app could read the panel's text (review, finding 15).
    ad shell uiautomator dump /data/local/tmp/sensor-qs.xml >/dev/null 2>&1 || true
    local at
    at=$(ad shell cat /data/local/tmp/sensor-qs.xml | python3 -I -c '
import re, sys
xml = sys.stdin.read()
for node in re.findall(r"<node [^>]*>", xml):
    label = " ".join(re.findall(r"(?:text|content-desc)=\"([^\"]*)\"", node)).lower()
    if re.search(r"\b(flashlight|torch)\b", label):
        b = re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", node)
        if b:
            x1, y1, x2, y2 = map(int, b.groups())
            print((x1 + x2) // 2, (y1 + y2) // 2)
            break')
    ad shell rm -f /data/local/tmp/sensor-qs.xml
    [ -n "$at" ] || { ad shell cmd statusbar collapse >/dev/null; say "no torch tile found in Quick Settings"; return 1; }
    ad shell input tap $at
    sleep 1
    ad shell cmd statusbar collapse >/dev/null
}

# Installs an APK (-g: with its runtime permissions) once Android's package service answers, at most 5 tries 10 s apart:
# on Android 17's image the system server started again after boot and the install met no package service (the spike
# workflow's run 50771873617). Each failure's words go to the run's log.
install_apk() {
    local grant="" apk out try
    [ "$1" != -g ] || { grant=-g; shift; }
    apk=$1
    for try in 1 2 3 4 5; do
        if grep -q 'Service package: found' <<<"$(ad shell service check package 2>/dev/null | tr -d '\r')" &&
            out=$(ad install -r $grant "$apk" 2>&1) && grep -q Success <<<"$out"; then
            return 0
        fi
        echo "== install of $(basename "$apk") failed (try $try of 5): $(tr '\n' ' ' <<<"${out:-no package service}" | cut -c1-200)" >>"$OUT/run.log"
        out=""
        sleep 10
    done
    return 1
}

# The VPN consent, given to the Advanced build as the user's tap gives it, at most ten tries a second apart.
allow_vpn() {
    for _ in $(seq 1 10); do
        ad shell appops set "$ADVANCED" ACTIVATE_VPN allow >/dev/null 2>&1 || true
        grep -q 'ACTIVATE_VPN: allow' <<<"$(ad shell appops get "$ADVANCED" ACTIVATE_VPN | tr -d '\r')" && break
        sleep 1
    done
}

# The network part's tunnel started through its screen's debug start, waited for at most 30 s; fails where it is not up.
start_tunnel() {
    local uid
    timeout -k 5 60 "$ADB" -s "$SERIAL" shell am start -W -n "$ADVANCED/$NETWORK_SCREEN" --ez start true </dev/null >/dev/null || true
    uid=$(uid_of "$ADVANCED")
    for _ in $(seq 1 30); do
        grep -qE "(OwnerUid|EstablishingAppUid): $uid[] ]" <<<"$(ad shell dumpsys connectivity | tr -d '\r')" && return 0
        sleep 1
    done
    grep -qE "(OwnerUid|EstablishingAppUid): $uid[] ]" <<<"$(ad shell dumpsys connectivity | tr -d '\r')"
}

# The lab build's tunnel stopped at the run's end (--calls), never during a call: its screen's debug stop, then the app
# closed; the released Advanced is left as it is, for the maintainer to switch on again.
stop_tunnel() {
    [ "${TUNNEL:-0}" = 1 ] || return 0
    if ! phone_quiet; then
        say "a call is up: the lab build's tunnel stays on; stop it in Datapavan Advanced lab after the call, or remove the app"
        return 0
    fi
    timeout -k 5 60 "$ADB" -s "$SERIAL" shell am start -W -n "$ADVANCED/$NETWORK_SCREEN" --ez stop true </dev/null >/dev/null 2>&1 || true
    sleep 3
    ad shell am force-stop "$ADVANCED" >/dev/null 2>&1 || true
    TUNNEL=0
    local uid
    uid=$(uid_of "$ADVANCED")
    if grep -qx "$uid" <<<"$(vpns_up 2>/dev/null || true)"; then
        say "the lab build's tunnel is still up: stop it in Datapavan Advanced lab, or remove the app"
    else
        say "the lab build's tunnel is off; switch Datapavan Advanced 0.2.1 on again when you want it"
    fi
}

cleanup() {
    [ -z "${LOGCAT:-}" ] || kill "$LOGCAT" 2>/dev/null || true
    [ -z "${PROFILE_USER:-}" ] || ad shell pm remove-user "$PROFILE_USER" >/dev/null 2>&1 || true
    if [ "$KIND" != phone-calls ]; then
        for pkg in "$FIX" "$FIX2"; do ad shell am broadcast -n "$pkg/$RCV" --es cmd stop >/dev/null 2>&1 || true; done
    fi
    if [ "$KIND" = emulator ]; then
        ad emu gsm cancel "$CALLER" >/dev/null 2>&1 || true
        ad shell pm enable com.google.android.googlequicksearchbox >/dev/null 2>&1 || true
        # A run that stopped early keeps the emulator's log for its reason.
        [ -s "$OUT/logcat.txt" ] || ad logcat -d -v epoch >"$OUT/logcat.txt" 2>/dev/null || true
    else
        # A phone run that stops early stops the observer and the trace too, and removes the trace's files, which hold
        # every app's flow events (review, finding 14).
        if [ "${OBSERVED:-0}" = 1 ]; then
            ad shell dumpsys activity service "$NETWORK_SERVICE" sensor-stop >/dev/null 2>&1 || true
            ad shell dumpsys activity service "$NETWORK_SERVICE" lab-trace stop >/dev/null 2>&1 || true
            ad shell run-as "$ADVANCED" sh -c "'rm -f no_backup/lab/trace-*.bin'" >/dev/null 2>&1 || true
        fi
        [ "$KIND" = phone-calls ] || ad shell rm -f /data/local/tmp/sensor-qs.xml >/dev/null 2>&1 || true
        # BH3's grant is the run's own: the phone's debug build is left without it.
        [ "$OPS" = 0 ] || ad shell pm revoke "$ADVANCED" "$GRANT" >/dev/null 2>&1 || true
        stop_tunnel
        # The phone keeps none of the apps this run installed; those the maintainer installed stay for the next run.
        if [ "$INSTALLED" = 0 ]; then
            for pkg in "$FIX" "$FIX2"; do ad uninstall "$pkg" >/dev/null 2>&1 || true; done
        fi
    fi
}
trap cleanup EXIT

{
    echo "run $RUN"
    echo "kind $KIND"
    echo "sdk $SDK_INT"
    echo "release $(ad shell getprop ro.build.version.release | tr -d '\r')"
    echo "model $(ad shell getprop ro.product.model | tr -d '\r' | tr ' ' _)"
    if [ "$KIND" = emulator ]; then
        echo "build $(ad shell getprop ro.build.fingerprint | tr -d '\r')"
    else
        # The firmware's build and security patch: the same on every phone of the model, never a device's own identifier.
        echo "build $(ad shell getprop ro.build.display.id | tr -d '\r' | tr ' ' _) patch $(ad shell getprop ro.build.version.security_patch | tr -d '\r')"
    fi
    [ "$KIND" = phone-calls ] || echo "fixture_sha256 $(sha256sum "$APK1" | cut -d' ' -f1)"
    echo "advanced $ADVANCED"
    echo "cases $CASES"
} >"$OUT/run.txt"
say "$([ "$OPS" = 0 ] && echo "BH2's sensor log spike" || { [ "$RECORD" = 0 ] && echo "BH3's spike of Android's record of use" || echo "the sensor log's names from Android's record"; }): run $RUN, $KIND, API $SDK_INT"

if [ "$KIND" = emulator ]; then
    ad logcat -G 16M >/dev/null 2>&1 || true
    ad logcat -c >/dev/null 2>&1 || true
    ad shell svc power stayon true
    ad shell settings put system screen_off_timeout 1800000
fi
# The fixture's lines only, under its own tag; on the phone nothing else of its log is read. The maintainer's own phone
# (--calls) has no fixture, and its log is not read at all.
if [ "$KIND" != phone-calls ]; then
    "$ADB" -s "$SERIAL" logcat -v epoch -s SensorFixture:I >"$OUT/fixture.log" 2>/dev/null </dev/null &
    LOGCAT=$!
fi

if [ "$KIND" = phone-calls ]; then
    calls_preflight
elif [ "$INSTALLED" = 1 ]; then
    for pkg in "$FIX" "$FIX2"; do [ -n "$(uid_of "$pkg")" ] || die "$pkg is not installed (--installed)"; done
    for pkg in "$FIX" "$FIX2"; do
        for permission in RECORD_AUDIO CAMERA POST_NOTIFICATIONS; do
            ad shell pm grant "$pkg" "android.permission.$permission" >/dev/null 2>&1 || true
        done
    done
else
    for apk in "$APK1" "$APK2"; do install_apk -g "$apk" || die "the fixture $apk did not install"; done
fi
if [ "$KIND" != phone-calls ]; then
    if [ "$SDK_INT" -ge 37 ]; then
        for pkg in "$FIX" "$FIX2"; do ad shell pm grant "$pkg" android.permission.ACCESS_LOCAL_NETWORK >/dev/null 2>&1 || true; done
    fi
    echo "uid_fixture $(uid_of "$FIX")" >>"$OUT/run.txt"
    echo "uid_second $(uid_of "$FIX2")" >>"$OUT/run.txt"
else
    for pkg in ${CALL_APPS//,/ }; do
        uid=$(uid_of "$pkg")
        [ -z "$uid" ] || echo "uid_named $pkg $uid" >>"$OUT/run.txt"
    done
fi

OBSERVED=0 RESTARTED=0
if [ "$KIND" != phone-fixture-only ]; then
    if [ "$INSTALLED" = 1 ]; then
        grep -q 'DEBUGGABLE' <<<"$(ad shell dumpsys package "$ADVANCED" | tr -d '\r' | grep -m1 'pkgFlags=')" ||
            die "the Advanced on the device is not a debug build (--installed)"
    else
        [ -f "$ADVANCED_APK" ] || die "no Advanced debug build at $ADVANCED_APK"
        install_apk "$ADVANCED_APK" || die "Advanced's debug build did not install"
        echo "advanced_sha256 $(sha256sum "$ADVANCED_APK" | cut -d' ' -f1)" >>"$OUT/run.txt"
    fi
    echo "uid_advanced $(uid_of "$ADVANCED")" >>"$OUT/run.txt"
    # On the maintainer's own phone, each of these is the lab build's own state (its VPN consent, its usage access, its
    # files), gone with the app: nothing of the released Advanced or of the phone's settings.
    idle
    allow_vpn
    # The profile off and the first start's screens seen, as a user who answered them has it (adb-ui.sh's profile_off).
    ad shell am force-stop "$ADVANCED"
    ad shell run-as "$ADVANCED" sh -c "'mkdir -p /data/data/$ADVANCED/no_backup && printf off > /data/data/$ADVANCED/no_backup/profile'"
    ad shell run-as "$ADVANCED" sh -c "'echo seen=what,profile,retention,tool,start > /data/data/$ADVANCED/no_backup/setup && echo summary=off >> /data/data/$ADVANCED/no_backup/setup'"
    [ "$SDK_INT" -lt 37 ] || ad shell pm grant "$ADVANCED" android.permission.ACCESS_LOCAL_NETWORK
    ad shell appops set "$ADVANCED" GET_USAGE_STATS allow
    if [ "$KIND" = phone-calls ]; then
        unlocked
        idle
        TUNNEL=1
    else
        screen_on
    fi
    start_tunnel || die "the network part's tunnel did not come up"
    say "the tunnel is up"
    # The history the product's log is held to (check.py, criterion 6): an emulator's alone, since a phone's is its user's.
    [ "$KIND" != emulator ] || grep -q '^log-retention 30 set$' <<<"$(net log-retention 30)" || die "the log did not take its retention"
    # Only the commands' own lines: the rest of the service's dump names the phone's networks and other apps' UIDs.
    if [ "$KIND" = phone-calls ]; then
        # Room for a run of calls (the engine's most, 1048576 events, 24 MiB): the trace is drained after each call too.
        trace=$(net lab-trace start 1048576 | grep '^lab-trace' || true)
        named="named=$CALL_APPS"
    elif [ "$OPS" = 1 ]; then
        trace="none, not asked for"
        named=$([ "$RECORD" = 1 ] || echo ops)
        # A run on a phone may find the grant of the run before.
        ad shell pm revoke "$ADVANCED" "$GRANT" >/dev/null 2>&1 || true
    else
        trace=$(net lab-trace start | grep '^lab-trace' || true)
        named=""
    fi
    say "the engine's trace: ${trace:-no answer}"
    net sensor-start $named | grep '^sensor-' >"$OUT/observer-start.txt" || true
    say "the observer: $(paste -sd' ' "$OUT/observer-start.txt")"
    OBSERVED=1
    [ "$KIND" = phone-calls ] || home
fi

# The cases. Each starts with the screen on, unlocked, at the home screen, and leaves it so.
case_act_mic() { front "$FIX" act-mic --es do mic --es source mic; wait_done act-mic 1 20; }
case_act_voice() { front "$FIX" act-voice --es do mic --es source voice; wait_done act-voice 1 20; }
case_act_camcorder() { front "$FIX" act-camcorder --es do mic --es source camcorder; wait_done act-camcorder 1 20; }
case_act_camera() { front "$FIX" act-camera --es do camera; wait_done act-camera 1 30; }
case_act_mic_camera() { front "$FIX" act-mic-camera --es do mic,camera; wait_done act-mic-camera 1 30; }
case_act_mic_screenoff() {
    front "$FIX" act-mic-screenoff --es do mic --es seconds 9
    sleep 3
    screen_off
    wait_done act-mic-screenoff 1 25
}
fgs() { # $1 case, $2 do, the rest extras; a service started while the fixture is visible, then Home
    local name=$1 uses=$2
    shift 2
    front "$FIX" "$name" --ez fgs true --es do "$uses" "$@"
    sleep 1
    home
}
case_fgs_mic_on() { fgs fgs-mic-on mic --es delay 3000; wait_done fgs-mic-on 1 25; }
case_fgs_camera_on() { fgs fgs-camera-on camera --es delay 3000; wait_done fgs-camera-on 1 30; }
off_fgs() { # $1 case, $2 do, the rest extras; the same, then the screen off
    local name=$1
    fgs "$@" --es delay 4000
    screen_off
    wait_done "$name" 1 30
}
case_fgs_mic_off() { off_fgs fgs-mic-off mic --es source mic; }
case_fgs_voice_off() { off_fgs fgs-voice-off mic --es source voice; }
case_fgs_camcorder_off() { off_fgs fgs-camcorder-off mic --es source camcorder; }
case_fgs_camera_off() { off_fgs fgs-camera-off camera; }
from_background() { # $1 case, the rest extras; sent once the fixture's screen has been stopped a while
    local name=$1
    shift
    front "$FIX" "$name-ready"
    home
    sleep 4
    send "$FIX" "$name" "$@"
    wait_done "$name" 1 30
}
case_bg_fgs_mic() { from_background bg-fgs-mic --ez fgs true --es do mic; }
case_bg_fgs_camera() { from_background bg-fgs-camera --ez fgs true --es do camera; }
case_bg_mic() { from_background bg-mic --es do mic; }
# The window of "just left": the same recording 30 s and 90 s after the fixture's screen was left (review, finding 5).
case_bg_mic_after_30s() {
    front "$FIX" bg-mic-after-30s-ready
    home
    sleep 30
    send "$FIX" bg-mic-after-30s --es do mic
    wait_done bg-mic-after-30s 1 30
}
case_bg_mic_after_90s() {
    front "$FIX" bg-mic-after-90s-ready
    home
    sleep 90
    send "$FIX" bg-mic-after-90s --es do mic
    wait_done bg-mic-after-90s 1 30
}
case_bg_camera() { from_background bg-camera --es do camera; }
case_two_mic_on() {
    front "$FIX2" two-mic-on --ez fgs true --es do mic --es delay 5000 --es seconds 6
    sleep 1
    front "$FIX" two-mic-on --es do mic --es delay 3000 --es seconds 4
    wait_done two-mic-on 2 30
}
case_two_mic_off() {
    front "$FIX2" two-mic-off --ez fgs true --es do mic --es delay 6000 --es seconds 6
    sleep 1
    front "$FIX" two-mic-off --ez fgs true --es do mic --es delay 5000 --es seconds 6
    sleep 1
    home
    screen_off
    wait_done two-mic-off 2 30
}
case_two_cam_mic() {
    front "$FIX2" two-cam-mic --ez fgs true --es do mic --es delay 4000 --es seconds 6
    sleep 1
    front "$FIX" two-cam-mic --es do camera --es delay 2000 --es seconds 5
    wait_done two-cam-mic 2 30
}
# The phone's own call from the emulator's modem, rung for $2 s, answered and kept for $3 s ($3 0: never answered), and its
# times noted by the device's clock for the check, to the second: from the ring, or 0 from the answer, to the end.
ring_and_end() { # $1 case
    local rung taken=0
    rung=$(device_ms)
    ad emu gsm call "$CALLER" >/dev/null
    sleep "$2"
    if [ "$3" -gt 0 ]; then
        ad emu gsm accept "$CALLER" >/dev/null
        taken=$(device_ms)
        sleep 1
        echo "call $1 $(ad shell dumpsys telephony.registry | tr -d '\r' | sed -n 's/.*mCallState=\([0-9]*\).*/\1/p' | sort -u | paste -sd, -)" >>"$OUT/run.txt"
        sleep "$3"
    fi
    ad emu gsm cancel "$CALLER" >/dev/null
    echo "phone-call $1 $rung $taken $(device_ms)" >>"$OUT/run.txt"
}
gsm_call() { # $1 case, $2 source: the phone's own call from the emulator's modem, answered, the screen off
    fgs "$1" mic --es source "$2" --es delay 8000 --es seconds 5
    local rung
    rung=$(device_ms)
    ad emu gsm call "$CALLER" >/dev/null
    sleep 2
    ad emu gsm accept "$CALLER" >/dev/null
    sleep 2
    # Whether the call came up (2, off the hook), for the check: a call that did not is no case of a call.
    echo "call $1 $(ad shell dumpsys telephony.registry | tr -d '\r' | sed -n 's/.*mCallState=\([0-9]*\).*/\1/p' | sort -u | paste -sd, -)" >>"$OUT/run.txt"
    screen_off
    wait_done "$1" 1 30 || true
    ad emu gsm cancel "$CALLER" >/dev/null
    echo "phone-call $1 $rung $rung $(device_ms)" >>"$OUT/run.txt"
    sleep 2
}
case_gsm_call_voice() { gsm_call gsm-call-voice voice; }
case_gsm_call_mic() { gsm_call gsm-call-mic mic; }
# What the sealed history must not tell (check.py, criterion 6; the review of the history, 2026-12-23): a recording that runs on
# both sides of a call; a recorder in pieces of five seconds, some of them in the call; and one recording that ends seconds
# before a call and one that begins seconds after it.
# Each waits first until the last call lies so far back that it touches nothing of it: two minutes, and the seconds by which the
# run's times can be off (check.py, SURE_MS). In run 51299149039 they did not, and none of the three showed anything. And the last
# waits at its end too, until the next case's call can be none of its second recording's: ten seconds, those same three, and one for
# the second a ring is noted to. In run 51315879941 it did not, and the next rang 7 to 8 s after that recording's end.
after_calls() {
    local last
    last=$(awk '$1 == "phone-call" { print $5 }' "$OUT/run.txt" | tail -n 1)
    [ -n "$last" ] || return 0
    while [ $(($(device_ms) - last)) -lt 126000 ]; do sleep 2; done
}
case_gsm_span() {
    after_calls
    fgs gsm-span mic --es seconds 60
    sleep 17
    ring_and_end gsm-span 2 10
    wait_done gsm-span 1 60
}
case_gsm_pieces() {
    after_calls
    fgs gsm-pieces mic --es millis 5000 --es pieces 12
    sleep 17
    ring_and_end gsm-pieces 2 10
    wait_done gsm-pieces 1 70
}
case_gsm_near() {
    after_calls
    fgs gsm-near mic --es seconds 12
    wait_done gsm-near 1 30
    sleep 2
    ring_and_end gsm-near 2 8
    sleep 3
    fgs gsm-near mic --es seconds 12
    wait_done gsm-near 2 30
    sleep 16
}
# What the phone's own apps connect to around a call from a number that is in no contacts, taken and not taken, beside a quiet
# stretch as long (ADR 0060, decision 3, amended 2026-12-23; check.py --call-network): no recording, and the home screen.
NETWORK_STRETCH=80
network_stretch() { # $1 case, the rest what happens in it
    local name=$1 from
    shift
    from=$(device_ms)
    "$@"
    while [ $(($(device_ms) - from)) -lt $((NETWORK_STRETCH * 1000)) ]; do sleep 1; done
    echo "stretch $name $from $((from + NETWORK_STRETCH * 1000))" >>"$OUT/run.txt"
}
case_net_quiet() { network_stretch net-quiet true; }
case_net_taken() { network_stretch net-taken ring_and_end net-taken 5 14; }
case_net_missed() { network_stretch net-missed ring_and_end net-missed 20 0; }
comm() { # $1 case, $2 traffic, $3 mode, $4 screen (on|off), the rest extras
    local name=$1 traffic=$2 mode=$3 screen=$4
    shift 4
    fgs "$name" "${USES:-mic}" --es source voice --es mode "$mode" --es traffic "$traffic" --es peer "$PEER" \
        --es delay 4000 --es seconds 12 "$@"
    [ "$screen" = on ] || screen_off
    wait_done "$name" 1 45
}
case_comm_none_off() { comm comm-none-off none communication off; }
case_comm_echo_off() { comm comm-echo-off echo communication off; }
case_comm_echo_on() { comm comm-echo-on echo communication on; }
case_comm_sparse_off() { comm comm-sparse-off sparse communication off; }
case_comm_upload_udp_off() { comm comm-upload-udp-off upload-udp communication off; }
case_comm_upload_tcp_off() { comm comm-upload-tcp-off upload-tcp communication off; }
case_echo_normal_off() { comm echo-normal-off echo none off; }
case_comm_camera_echo_off() { USES=camera comm comm-camera-echo-off echo communication off; }
case_comm_burst_off() { comm comm-burst-off burst communication off; }
# Uploads as real ones are, with the other end's acknowledgements coming back (review, finding 2).
case_comm_ack_udp_off() { comm comm-ack-udp-off upload-udp-acks communication off; }
case_comm_ack_tcp_off() { comm comm-ack-tcp-off upload-tcp-acks communication off; }
# The control of Android 10's missing recordings (emulators only): the Google app, whose wake-word listening holds the
# microphone, disabled for four cases, then enabled again.
case_hotword_off() {
    [ "$KIND" = emulator ] || return 0
    echo "hotword-off $(ad shell pm disable-user --user 0 com.google.android.googlequicksearchbox 2>&1 | tr -d '\r' | tr ' ' _)" >>"$OUT/run.txt"
    sleep 3
}
case_nohw_act_voice() { front "$FIX" nohw-act-voice --es do mic --es source voice; wait_done nohw-act-voice 1 20; }
case_nohw_act_mic_camera() { front "$FIX" nohw-act-mic-camera --es do mic,camera; wait_done nohw-act-mic-camera 1 30; }
case_nohw_fgs_mic_on() { fgs nohw-fgs-mic-on mic --es delay 3000; wait_done nohw-fgs-mic-on 1 25; }
case_nohw_mode_in_call() { fgs nohw-mode-in-call mic --es mode in_call --es delay 2000; wait_done nohw-mode-in-call 1 25; }
case_hotword_on() {
    [ "$KIND" = emulator ] || return 0
    echo "hotword-on $(ad shell pm enable com.google.android.googlequicksearchbox 2>&1 | tr -d '\r' | tr ' ' _)" >>"$OUT/run.txt"
}
case_mode_screening() { fgs mode-screening mic --es mode screening --es delay 2000; wait_done mode-screening 1 25; }
case_mode_in_call() { fgs mode-in-call mic --es mode in_call --es delay 2000; wait_done mode-in-call 1 25; }
case_watch_torch() {
    front "$FIX" watch-torch --es do watch --es seconds 25
    sleep 4
    torch_tap || true
    sleep 5
    torch_tap || true
    wait_done watch-torch 1 40
}
# Face unlock (the maintainer at the phone, face recognition enrolled): the screen off, then woken at the lock screen,
# which the maintainer unlocks by looking at it; the window is the case's mark (run.txt), for the observer's sessions.
case_manual_face() {
    local start end unlocked=no
    [ "$ATTENDED" = 1 ] || { say "manual-face needs the maintainer (--attended): skipped"; return 0; }
    [ "$OBSERVED" = 1 ] || front "$FIX" manual-face --es do watch --es seconds 150
    screen_off
    sleep 5
    idle
    ad shell input keyevent KEYCODE_WAKEUP
    start=$(device_ms)
    for _ in $(seq 1 120); do
        grep -q 'isKeyguardShowing=true' <<<"$(ad shell dumpsys window | tr -d '\r')" || { unlocked=yes; break; }
        sleep 1
    done
    sleep 5
    end=$(device_ms)
    echo "mark manual-face $start $end" >>"$OUT/run.txt"
    echo "face unlocked $unlocked" >>"$OUT/run.txt"
    say "manual-face: unlocked $unlocked"
}
# A real call through Jitsi or Meet between the project's own ends (the maintainer): the run waits up to 5 min for the
# phone's audio mode to become a call's, then, driving nothing on the phone while the call is up, for it to be normal
# again (at most 15 min); the window is the case's mark.
case_manual_call() {
    local start end mode seen=""
    [ "$ATTENDED" = 1 ] || { say "manual-call needs the maintainer (--attended): skipped"; return 0; }
    [ "$OBSERVED" = 1 ] || front "$FIX" manual-call --es do watch --es seconds 900
    home
    start=$(device_ms)
    say "manual-call: waiting for the call (up to 5 min)"
    for _ in $(seq 1 300); do
        mode=$(phone_mode)
        case $mode in *IN_COMMUNICATION* | *IN_CALL*) seen=$mode; break ;; esac
        sleep 1
    done
    [ -n "$seen" ] || { say "manual-call: no call came up within 5 min"; echo "call manual-call none" >>"$OUT/run.txt"; return 1; }
    say "manual-call: the call is up ($seen); waiting for its end (up to 15 min), driving nothing"
    for _ in $(seq 1 900); do
        [ "$(phone_mode)" != AUDIO_MODE_NORMAL ] || break
        sleep 1
    done
    sleep 5
    end=$(device_ms)
    echo "mark manual-call $start $end" >>"$OUT/run.txt"
    echo "call manual-call 2 $seen" >>"$OUT/run.txt"
    say "manual-call: ended"
}

# --- BH3's spike (--ops): Android's own record of use, the clipboard's entries, and what becomes of the grant. ---

# One reading of the record through the network part, kept under the label $1; the rest are the dump's arguments (op=...,
# forced: OpsSpike.kt).
ops_read() {
    local label=$1
    shift
    net sensor-ops-read "label=$label" "$@" | grep '^sensor-ops-' >>"$OUT/ops.txt" || say "the record was not read ($label)"
}
# A runtime or development permission $2 of the package $1 as Android's package service says it: granted, denied, or
# absent where it lists none. Read whole: under pipefail a reader that stops early fails the pipe.
permission_of() {
    local held
    held=$(ad shell dumpsys package "$1" | tr -d '\r' | sed -n "s/^ *android\.permission\.$2: granted=\(true\|false\).*/\1/p" | sort | tail -n 1)
    case $held in true) echo granted ;; false) echo denied ;; *) echo absent ;; esac
}
# The grant after the step $1, for run.txt: as the package service says it, with Advanced's version and whether Android
# holds it stopped; and the control, whether the two fixtures still hold the microphone's permission.
grant_state() {
    local dump version stopped
    dump=$(ad shell dumpsys package "$ADVANCED" | tr -d '\r')
    version=$(sed -n 's/^ *versionCode=\([0-9]*\).*/\1/p' <<<"$dump" | sed -n 1p)
    stopped=$(sed -n 's/^ *User 0:.* stopped=\(true\|false\).*/\1/p' <<<"$dump" | sed -n 1p)
    echo "grant $1 shell=$(permission_of "$ADVANCED" GET_APP_OPS_STATS) version=${version:-?} stopped=${stopped:-?}" >>"$OUT/run.txt"
    echo "control $1 first=$(permission_of "$FIX" RECORD_AUDIO) second=$(permission_of "$FIX2" RECORD_AUDIO)" >>"$OUT/run.txt"
    say "$(tail -n 2 "$OUT/run.txt" | paste -sd' ' -)"
}
# Advanced started again after a step that stopped it, and the record read by it.
read_again() {
    screen_on
    start_tunnel || say "the network part's tunnel did not come up after the step $1"
    ops_read "$1" op=record_audio
}
case_ops_ungranted() {
    front "$FIX" ops-ungranted --es do mic --es seconds 3
    wait_done ops-ungranted 1 20
    front "$FIX2" ops-ungranted --es do mic --es seconds 3
    wait_done ops-ungranted 2 20
    front "$FIX" ops-ungranted --es do ops
    wait_done ops-ungranted 3 20
    ops_read ungranted forced op=record_audio,camera,read_clipboard
}
case_ops_grant() {
    ad shell pm grant "$ADVANCED" "$GRANT"
    # The same process, not started again: whether the app sees the grant at once.
    ops_read granted op=record_audio
    grant_state granted
    # The observer's next readings see it too, before the first session.
    sleep 2
}
# The cases of the rule that names a session's app from the record: what could make it name another app than the one that
# recorded, or none. Two apps' uses are set beside each other by the device's own clock ($1 ms from now), since a command
# over adb takes up to a second.
soon() { echo $(($(device_ms) + $1)); }
# One app, two recordings that overlap: at the first one's end its entry still runs.
case_own_two_mics() {
    fgs own-two-mics mic,mic2 --es delay 3000 --es seconds 4 --es second 2000 --es second_seconds 5
    wait_done own-two-mics 1 30
}
# The same, and the other app's use of 0.4 s that ends about when the first recording does.
case_own_two_mics_beside() {
    local at
    at=$(soon 12000)
    fgs own-two-mics-beside mic,mic2 --es at "$at" --es seconds 4 --es second 2000 --es second_seconds 5
    front "$FIX2" own-two-mics-beside --es do mic --es at $((at + 3400)) --es millis 400
    wait_done own-two-mics-beside 2 40
}
# A camera opened while the other app already streams from the other one, where the device allows both.
case_two_cams() {
    local at
    at=$(soon 10000)
    front "$FIX2" two-cams --ez fgs true --es do camera --es camera 1 --es at "$at" --es seconds 8
    sleep 1
    front "$FIX" two-cams --es do camera --es camera 0 --es at $((at + 3000)) --es seconds 3
    wait_done two-cams 2 40
}
# What an app may write into its own entry: the first fixture reports a short use of its own while it records, which hides
# the recording behind it in Android's one answer for a state; the second reports a use with no recording throughout.
case_mic_masked() {
    local at
    at=$(soon 10000)
    front "$FIX2" mic-masked --ez fgs true --es do hold --es at "$at" --es seconds 8
    sleep 1
    front "$FIX" mic-masked --es do mic,mask --es at $((at + 2000)) --es seconds 4
    wait_done mic-masked 2 40
}
# A clip of the lab's own words, set by the second fixture in front, so that the first reads another app's.
COPIES=0
clip_copy() {
    COPIES=$((COPIES + 1))
    front "$FIX2" clip-copy --es do clip --es clip copy --es delay 1500
    wait_done clip-copy "$COPIES" 20
}
# The same from the background: Android lets an app out of sight set the clip.
clip_change() {
    COPIES=$((COPIES + 1))
    send "$FIX2" clip-copy --es do clip --es clip copy
}
clip_read() { sleep 1; ops_read "$1-after" op=read_clipboard; }
clip_front() { # $1 case, $2 act; the delay lets the window have the focus, which Android asks of a reader
    clip_copy
    front "$FIX" "$1" --es do clip --es clip "$2" --es delay 2500
    wait_done "$1" 1 20
    clip_read "$1"
}
clip_back() { # $1 case, $2 act
    clip_copy
    from_background "$1" --es do clip --es clip "$2"
    clip_read "$1"
}
case_clip_read_front() { clip_front clip-read-front read; }
case_clip_read_back() { clip_back clip-read-back read; }
case_clip_has_front() { clip_front clip-has-front has; }
case_clip_has_back() { clip_back clip-has-back has; }
case_clip_change_front() {
    front "$FIX" clip-change-front --es do clip --es clip listen --es seconds 7 --es delay 2500
    sleep 5
    clip_change
    wait_done clip-change-front 1 25
    clip_read clip-change-front
}
case_clip_change_back() {
    front "$FIX" clip-change-back --es do clip --es clip listen --es seconds 9 --es delay 1000
    sleep 2
    home
    sleep 1
    clip_change
    wait_done clip-change-back 1 30
    clip_read clip-change-back
}
case_clip_keyboard() {
    local keyboard
    keyboard=$(ad shell settings get secure default_input_method | tr -d '\r')
    [ "$KIND" != emulator ] || echo "keyboard ${keyboard%%/*}" >>"$OUT/run.txt"
    front "$FIX2" clip-keyboard --ez field true --es do clip --es clip copy --es delay 5000
    wait_done clip-keyboard 1 30
    clip_read clip-keyboard
}
# Every operation of the list, once; on an emulator beside what the shell's own dump lists for the operation now: its
# apps and operations, cut before any history of theirs, which this spike reads nowhere.
case_ops_all() {
    ops_read all
    [ "$KIND" = emulator ] || return 0
    local op
    for op in RECORD_AUDIO CAMERA READ_CLIPBOARD; do
        ad shell dumpsys appops --op "$op" | tr -d '\r' | sed '/[Hh]istor/,$d' >"$OUT/appops-${op,,}.txt" || true
    done
}
case_grant_update() {
    finish_observer
    install_apk "$UPDATE_APK" || { say "the update did not install"; return 1; }
    grant_state update
    read_again update
}
# Whether Android says Advanced is hibernated, for run.txt.
hibernation_state() {
    [ "$SDK_INT" -ge 31 ] || return 0
    echo "hibernation $1 state=$(ad shell cmd app_hibernation get-state "$ADVANCED" 2>&1 | tr -d '\r' | tr ' ' _ | sed -n 1p)" >>"$OUT/run.txt"
}
# Android's reset of unused apps' permissions, forced as its documentation says (developer.android.com, "App
# hibernation", "Manually invoke hibernation behavior"): unused after a second, then the permission controller's job. The
# job skips its first run after it was scheduled, and skips an app that runs: so the three apps are stopped first, and
# the job runs up to three times, until the control, the fixtures' microphone permission, is gone.
case_grant_reset() {
    finish_observer
    [ "$SDK_INT" -ge 30 ] || { say "the reset of unused apps' permissions: not in this version of Android (from 11 on)"; return 0; }
    local controller threshold pkg
    controller=$(ad shell cmd package list packages | tr -d '\r' | sed -n 's/^package:\(com\.\(google\.\)\?android\.permissioncontroller\)$/\1/p' | sort | tail -n 1)
    [ -n "$controller" ] || { say "no permission controller found: the reset cannot be forced"; return 1; }
    threshold=$(ad shell device_config get permissions auto_revoke_unused_threshold_millis2 | tr -d '\r')
    [ "$SDK_INT" -lt 31 ] || ad shell device_config put app_hibernation app_hibernation_enabled true
    ad shell device_config put permissions auto_revoke_unused_threshold_millis2 1000
    home
    for pkg in "$ADVANCED" "$FIX" "$FIX2"; do ad shell am force-stop "$pkg"; done
    sleep 10
    timeout -k 5 60 "$ADB" -s "$SERIAL" shell am wait-for-broadcast-idle </dev/null >/dev/null 2>&1 || true
    for _ in 1 2 3; do
        echo "reset job $(ad shell cmd jobscheduler run -u 0 -f "$controller" 2 2>&1 | tr -d '\r' | tr ' ' _ | sed -n 1p)" >>"$OUT/run.txt" || true
        for _ in $(seq 1 10); do
            [ "$(permission_of "$FIX" RECORD_AUDIO)$(permission_of "$FIX2" RECORD_AUDIO)" != denieddenied ] || break 2
            sleep 2
        done
    done
    # Advanced comes in the same run of the job as the control: a moment for it, then the state.
    sleep 5
    case $threshold in
        "" | null) ad shell device_config delete permissions auto_revoke_unused_threshold_millis2 >/dev/null ;;
        *) ad shell device_config put permissions auto_revoke_unused_threshold_millis2 "$threshold" ;;
    esac
    hibernation_state reset
    grant_state reset
    read_again reset
}
case_grant_hibernate() {
    finish_observer
    [ "$SDK_INT" -ge 31 ] || { say "app hibernation: not in this version of Android (from 12 on)"; return 0; }
    ad shell device_config put app_hibernation app_hibernation_enabled true
    ad shell am force-stop "$ADVANCED"
    ad shell cmd app_hibernation set-state --user 0 "$ADVANCED" true
    ad shell cmd app_hibernation set-state --global "$ADVANCED" true
    sleep 3
    hibernation_state hibernate
    grant_state hibernate
    read_again hibernate
}
# The restart, the run's last case, as a user makes one: through Android's power service (`svc power reboot`), which has
# every service write what it holds. `adb reboot`, which the first run took (50950026321), restarts the device under
# Android, as a crash would: the record's accesses since its last write, half an hour apart, were gone, and on Android 14
# the VPN consent with them. The new system is told by its boot's id, since the old one answers adb while it shuts down.
boot_id() { timeout -k 5 20 "$ADB" -s "$SERIAL" shell cat /proc/sys/kernel/random/boot_id </dev/null 2>/dev/null | tr -d '\r' || true; }
case_grant_reboot() {
    finish_observer
    ad logcat -d -v epoch >"$OUT/logcat.txt" 2>/dev/null || true
    ad logcat -d -v epoch -s SensorFixture:I >"$OUT/fixture-dump.log" 2>/dev/null || true
    local before now="" up="" consent i ask="svc power reboot"
    # Android 10's shell does not hold REBOOT, and the power service refused it (run 50958187184: the device never went
    # down); the emulator's own root asks there, for the same clean restart.
    [ "$SDK_INT" -ge 30 ] || ask="su 0 svc power reboot"
    before=$(boot_id)
    [ -n "$before" ] || { say "the boot's id was not read: the restart could not be told from the system before it"; return 1; }
    RESTARTED=1
    timeout -k 5 60 "$ADB" -s "$SERIAL" shell "$ask" </dev/null >/dev/null 2>&1 || true
    for i in $(seq 1 180); do
        now=$(boot_id)
        if [ -n "$now" ] && [ "$now" != "$before" ]; then
            up=$(timeout -k 5 20 "$ADB" -s "$SERIAL" shell getprop sys.boot_completed </dev/null 2>/dev/null | tr -d '\r' || true)
            [ "$up" != 1 ] || break
        elif [ -n "$now" ] && [ "$i" -ge 60 ]; then
            say "the device did not restart: the system of before still answers, two minutes after '$ask'"
            RESTARTED=0
            return 1
        fi
        sleep 2
    done
    [ "$up" = 1 ] || { say "the emulator did not come back from its restart"; return 1; }
    sleep 5
    screen_on
    for _ in $(seq 1 30); do
        grep -q 'RUNNING_UNLOCKED' <<<"$(ad shell dumpsys user | tr -d '\r')" && break
        sleep 2
    done
    grant_state reboot
    # The VPN consent is the run's own, given over adb, and not what is asked here: whether it lasted is said, and it is
    # given again, so that its loss does not hide what the app reads of the grant.
    consent=$(ad shell appops get "$ADVANCED" ACTIVATE_VPN | tr -d '\r' | sed -n 's/^.*ACTIVATE_VPN: \([a-z]*\).*/\1/p' | sed -n 1p)
    echo "restart reason=$(ad shell getprop sys.boot.reason | tr -d '\r' | tr ' ' _) consent=${consent:-none}" >>"$OUT/run.txt"
    allow_vpn
    read_again reboot
}

# A real call on the maintainer's own phone (--calls): the run says what the case asks, waits up to 10 min for the audio
# mode of a call, then, reading only the mode and driving nothing, for it to be normal again (at most 20 min). A call
# already up when the case begins is the case's call: in the A56's first session (2026-12-21) an IMO call began as the
# one before ended and lasted 14 min, while the run waited for the phone to be idle with no window set, so that its
# traffic was not kept. The case's window (its mark) runs from 10 s before the call's mode was first read (or from the
# last case's end, if later) to 5 s after its end, so that the call app's recording, which may start a moment before the
# mode, is in it, and little else is.
LAST_END=0
call_case() {
    local name=$1 what=$2 up="" seen="" mode end states
    say "$name: $what"
    mode=$(phone_mode)
    case $mode in
        *IN_COMMUNICATION* | *IN_CALL* | *CALL_SCREENING* | *CALL_REDIRECT*)
            say "$name: a call is up already ($mode): it is this case's (the run reads only the audio mode, and drives nothing)" ;;
        *) say "$name: make the call now (the run waits up to 10 min for it, reads only the audio mode, and drives nothing)" ;;
    esac
    for _ in $(seq 1 600); do
        mode=$(phone_mode)
        case $mode in *IN_COMMUNICATION* | *IN_CALL* | *CALL_SCREENING* | *CALL_REDIRECT*) seen=$mode; up=$(device_ms); break ;; esac
        sleep 1
    done
    [ -n "$seen" ] || { say "$name: no call came up within 10 min"; echo "call $name none" >>"$OUT/run.txt"; return 1; }
    states=$(ad shell dumpsys telephony.registry | tr -d '\r' | sed -n 's/.*mCallState=\([0-9]*\).*/\1/p' | sort -u | paste -sd, -) || states=unread
    say "$name: the call is up ($seen); hang up when the case is done (the run waits up to 20 min)"
    for _ in $(seq 1 1200); do
        [ "$(phone_mode)" != AUDIO_MODE_NORMAL ] || break
        sleep 1
    done
    sleep 5
    end=$(device_ms)
    echo "mark $name $(( up - 10000 > LAST_END ? up - 10000 : LAST_END + 1 )) $end" >>"$OUT/run.txt"
    LAST_END=$end
    echo "call $name 2 $seen telephony=$states" >>"$OUT/run.txt"
    say "$name: ended after $(( (end - up) / 1000 )) s"
}
case_call_wa_voice() { call_case call-wa-voice "a WhatsApp voice call to your other phone or a person: both sides talk for about 1 min, then hang up"; }
case_call_wa_silent() { call_case call-wa-silent "a WhatsApp voice call: both sides talk about 20 s; then this side (the A56) says nothing, in a quiet room, for 30 s while the other side talks; then the other side says nothing for 30 s while this side talks; then both talk 10 s, and hang up"; }
case_call_wa_muted() { call_case call-wa-muted "a WhatsApp voice call: both sides talk about 20 s; then tap Mute on the A56 for 30 s while the other side talks; unmute, talk 10 s, and hang up"; }
case_call_wa_video() { call_case call-wa-video "a WhatsApp video call: both cameras on for 30 s, then turn the A56's camera off for 30 s (the call's camera button), then on again for 20 s, and hang up"; }
case_call_imo_voice() { call_case call-imo-voice "an IMO voice call to your other phone or a person: both sides talk for about 1 min, then hang up"; }
case_call_imo_silent() { call_case call-imo-silent "an IMO voice call: both sides talk about 20 s; then this side (the A56) says nothing, in a quiet room, for 30 s while the other side talks; then the other side says nothing for 30 s while this side talks; then both talk 10 s, and hang up"; }
case_call_imo_muted() { call_case call-imo-muted "an IMO voice call: both sides talk about 20 s; then tap Mute on the A56 for 30 s while the other side talks; unmute, talk 10 s, and hang up"; }
case_call_imo_video() { call_case call-imo-video "an IMO video call: both cameras on for 30 s, then turn the A56's camera off for 30 s (the call's camera button), then on again for 20 s, and hang up"; }
case_call_carrier() { call_case call-carrier "an ordinary phone call through the carrier (the Phone app, not a messenger): both sides talk for about 1 min, then hang up"; }

# The engine's trace since its last drain, kept as the run's rules say: on an emulator whole; on a phone only the
# fixtures' traffic and, within the manual cases' marks, every app's, other apps' UIDs replaced (check.py --phone-trace,
# from a base of its own for each drain); the trace's own files removed from the phone. $1 says when, for run.txt.
DRAINS=0
drain_trace() {
    local drain n
    drain=$(net lab-trace drain | grep '^lab-trace' || true)
    n=$(sed -n 's/^lab-trace drain-started \([0-9]*\) .*/\1/p' <<<"$drain")
    if [ -z "$n" ]; then
        say "the engine's trace: ${drain:-no answer} (no trace: the rule of ADR 0060 decision 1 is not measured on this run)"
        return 0
    fi
    for _ in $(seq 1 30); do grep -q "^lab-trace drained $n " <<<"$(net lab-trace poll "$n")" && break; sleep 1; done
    if [ "$KIND" = emulator ]; then
        "$ADB" -s "$SERIAL" exec-out run-as "$ADVANCED" cat "no_backup/lab/trace-$n.bin" >"$OUT/trace.bin" </dev/null
    else
        "$ADB" -s "$SERIAL" exec-out run-as "$ADVANCED" cat "no_backup/lab/trace-$n.bin" </dev/null |
            python3 -I "$HERE/check.py" --phone-trace "$OUT" --base $((1000000 + 1000 * DRAINS))
        ad shell run-as "$ADVANCED" rm -f "no_backup/lab/trace-$n.bin"
    fi
    DRAINS=$((DRAINS + 1))
    echo "trace ${1:-end} $drain" >>"$OUT/run.txt"
    say "the engine's trace: $drain"
}

# The product's own sensor log of the same run (`sensor-log`), in product/ with the files check.py reads beside it: the
# last session's apps are told by a reading of the usage events a few seconds after its start (ADR 0046's rates), and its
# row is due once ten seconds have shown that no call began beside its end.
PRODUCT="$OUT/product"
# Which of the phone's own apps opened connections around the calls, by the connection log: read straight into the check, which
# keeps the app, the time and the number of them, and never where to.
call_network() {
    local pkg uid
    grep -q '^stretch ' "$OUT/run.txt" || return 0
    for pkg in $(ad shell cmd package list packages | tr -d '\r' | sed -n 's/^package:\(.*\(dialer\|telecom\|incallui\).*\)$/\1/p') com.google.android.gms com.android.phone; do
        uid=$(uid_of "$pkg")
        [ -z "$uid" ] || echo "phone-app $pkg $uid" >>"$OUT/run.txt"
    done
    net log-flush >/dev/null
    net log-today | python3 -I "$HERE/check.py" --call-network "$OUT"
}
# What the screen says of that log (check_pages.py, criterion 7), read with uiautomator: "Now" and its two pages, each scrolled
# down, with the log's own dump just before and after. Then a made-up day of the history; the log's clock an hour, six hours and a
# day on, which only the debug build's `sensor-ahead` can do; and "Keep nothing on this phone". Each stage in a folder of its own.
PAGES_LEFT=1
ui_dump() { # $1 the file the screen's dump goes to
    local try
    for try in 1 2 3 4 5; do
        ad shell rm -f /data/local/tmp/sensor-page.xml
        ad shell uiautomator dump /data/local/tmp/sensor-page.xml >/dev/null 2>&1 || true
        ad shell cat /data/local/tmp/sensor-page.xml 2>/dev/null | tr -d '\r' >"$1"
        ! grep -q '</hierarchy>' "$1" || return 0
        sleep 1
    done
    say "the screen gave no dump, five times"
    return 1
}
ui_at() { # $1 a dump, $2 a tag: where its element is, if it is on the screen
    python3 -I -c '
import re, sys
for node in re.findall(r"<node [^>]*>", open(sys.argv[1], encoding="utf-8").read()):
    if f"resource-id=\"{sys.argv[2]}\"" in node:
        x1, y1, x2, y2 = map(int, re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", node).groups())
        if y2 - y1 > 20:
            print((x1 + x2) // 2, (y1 + y2) // 2)
            break' "$1" "$2"
}
# Three fifths of a screen, slowly, so that it does not fling past a line: what two dumps share joins them (check_pages.py, joined).
UI_SIZE=""
ui_down() { ui_swipe 8 2; }
ui_up() { ui_swipe 2 8; }
ui_swipe() { # from $1 tenths of the screen's height to $2
    local width height
    [ -n "$UI_SIZE" ] || UI_SIZE=$(ad shell wm size | tr -d '\r' | sed -n 's/.*: \([0-9]*x[0-9]*\)$/\1/p' | tail -n 1)
    width=${UI_SIZE%x*} height=${UI_SIZE#*x}
    ad shell input swipe $((width / 2)) $((height * $1 / 10)) $((width / 2)) $((height * $2 / 10)) 1500
}
# How many of those a page may be long: after the cases "Microphone" has some 45 cards of half a screen and more each.
UI_MOST=120
# Whether the dump $1 is a screen of Datapavan's. Another in front is told at once, not swiped through: in the first run on an emulator
# (51775421164) the launcher was, and each stage went down its list of apps for eight minutes.
ours() {
    ! grep -qF "package=\"$ADVANCED\"" "$1" || return 0
    say "Datapavan is not in front ($2): $(ad shell dumpsys activity activities 2>/dev/null | tr -d '\r' | sed -n 's/^ *\(topResumedActivity\|mResumedActivity\)[=:] *//p' | head -n 1)"
    return 1
}
# Looks down the screen, to its end at most, for what the command given finds in a dump (its place, "X Y"), and taps it. $1 says what.
# Not found, the screen is looked down once more from its top: a page that opens a moment late stands at its top under the swipe meant for
# the one before, and what stands first in it is passed by (inferred of run 51827754786, Android 15: "no sensor-earlier on the screen").
# What a search in vain saw last is kept.
tap_found() {
    local what=$1 at look n last now dump="$PRODUCT/pages/tap.xml"
    shift
    for look in 1 2; do
        last=
        for _ in $(seq 1 "$UI_MOST"); do
            ui_dump "$dump" && ours "$dump" "$what" || return 1
            at=$("$@" "$dump")
            if [ -n "$at" ]; then
                # shellcheck disable=SC2086 # two numbers
                ad shell input tap $at
                sleep 2
                return 0
            fi
            now=$(md5sum <"$dump")
            [ "$last" != "$now" ] || break
            last=$now
            ui_down
        done
        [ "$look" = 1 ] || break
        n=0 last=
        while [ "$n" -lt "$UI_MOST" ]; do
            ui_up
            ui_dump "$dump" && ours "$dump" "$what" || return 1
            now=$(md5sum <"$dump")
            [ "$last" != "$now" ] || break
            last=$now n=$((n + 1))
        done
    done
    say "no $what on the screen"
    cp "$dump" "$PRODUCT/pages/none-${what//[^a-z-]/_}.xml"
    return 1
}
tag_in() { ui_at "$2" "$1"; }
app_in() { python3 -I "$HERE/check_pages.py" --app-at "$2" "$1"; }
ui_tap() { tap_found "$1" tag_in "$1"; } # $1 a tag
read_down() { # $1 the folder of the screen's dumps, from where it stands to its end, or $2 a text after which no more is wanted
    local n last=
    mkdir -p "$1"
    for n in $(seq -w 0 "$UI_MOST"); do
        ui_dump "$1/$n.xml" && ours "$1/$n.xml" "${1#"$PRODUCT/pages/"}" || return 1
        [ "$last" != "$(md5sum <"$1/$n.xml")" ] || { rm -f "$1/$n.xml"; return 0; }
        [ -z "${2:-}" ] || ! grep -qF "text=\"$2\"" "$1/$n.xml" || return 0
        last=$(md5sum <"$1/$n.xml")
        ui_down
    done
    say "$1 did not end within $UI_MOST swipes"
    return 1
}
# "Now" opened anew through the network part's screen, which debug builds export: NowActivity itself is not exported, and Android
# refuses it to adb's shell. The task is cleared first, so that no screen is brought back as it stood. Its own tag is waited for; then a
# moment more, since its sections come as they are read. Under "Keep nothing on this phone" the lock's code is asked for first (ADR 0047;
# run 51811550521 stood before it): set at the first screen, and typed at each after it, since the lock closes as the screen is left.
LOCK_CODE=271828 # The run's own, on an emulator.
tap_tag() { # $1 a tag, on the screen as it stands
    local at
    ui_dump "$PRODUCT/pages/tap.xml" || return 1
    at=$(ui_at "$PRODUCT/pages/tap.xml" "$1")
    [ -n "$at" ] || return 1
    # shellcheck disable=SC2086 # two numbers
    ad shell input tap $at
    sleep 1
}
type_code() {
    ad shell input text "$LOCK_CODE"
    sleep 1
}
open_lock() {
    if tap_tag lock-set-code; then
        type_code
        tap_tag lock-set-again || return 1
        type_code
        ad shell input keyevent KEYCODE_ESCAPE
        tap_tag lock-set-save || return 1
    else
        tap_tag lock-code || return 1
        type_code
        ad shell input keyevent KEYCODE_ESCAPE
        tap_tag lock-open || return 1
    fi
    sleep 3
}
open_now() {
    local said try
    ad shell am force-stop com.android.settings
    for try in 1 2; do
        ad shell input keyevent KEYCODE_HOME
        said=$(ad shell am start -f 0x10008000 -n "$ADVANCED/$NETWORK_SCREEN" --ez now true --ez screenshots_for_tests true 2>&1 | tr -d '\r' | paste -sd ' ') || true
        for _ in $(seq 1 10); do
            sleep 2
            ui_dump "$PRODUCT/pages/tap.xml" || continue
            if grep -qF 'resource-id="now"' "$PRODUCT/pages/tap.xml"; then
                sleep 3
                return 0
            fi
            if grep -qE 'resource-id="lock-(set-)?code"' "$PRODUCT/pages/tap.xml"; then
                open_lock || { say "the lock did not take its code"; return 1; }
            fi
        done
        say "\"Now\" did not open ($said)"
        ours "$PRODUCT/pages/tap.xml" "\"Now\"" || true
        # Once more where Android took the start and shows another app all the same: on Android 16 the launcher, once in nine stages.
        case $said in *Exception* | *Error*) return 1 ;; esac
        [ "$try" = 2 ] || say "asked for once more"
    done
    return 1
}
# --- BH3's build (--record): whose each use was, as the product's own log tells it from Android's record. ---

# The product's log as it stands, kept as $1 beside the run's other files: a use is told a second after the last reading of it.
record_dump() {
    mkdir -p "$PRODUCT"
    sleep 4
    if [ "$KIND" = emulator ]; then
        net sensor-log | grep '^sensor-' >"$PRODUCT/$1" || true
    else
        product_files
        net sensor-log | python3 -I "$HERE/check.py" --phone-filter "$PRODUCT"
        mv "$PRODUCT/observer.txt" "$PRODUCT/$1"
    fi
    say "the product's log ($1) holds $(grep -c '^sensor-use ' "$PRODUCT/$1" || true) uses"
}
# What the app keeps of the yes and of the permission having been held (record/RecordChoice.kt), for the check.
choice_now() {
    echo "choice $1 $(ad shell run-as "$ADVANCED" cat "/data/data/$ADVANCED/no_backup/record" 2>/dev/null | tr -d '\r' || true)" >>"$OUT/run.txt"
}
record_mic() { # $1 case, the rest extras
    local name=$1
    shift
    front "$FIX" "$name" --es do mic "$@"
    wait_done "$name" 1 25
}
case_rec_ungranted() { record_mic rec-ungranted; record_dump ungranted.txt; }
# The permission alone shows nothing: the log reads nothing before the yes.
case_rec_granted() {
    ad shell pm grant "$ADVANCED" "$GRANT"
    record_mic rec-granted
    grant_state granted
    record_dump granted.txt
    choice_now granted
}
# The yes, as the app's page will write it: both processes read the file at each look.
case_rec_yes() {
    ad shell run-as "$ADVANCED" sh -c "'printf \"yes seen\" > /data/data/$ADVANCED/no_backup/record'"
    choice_now yes
}
case_rec_short() { record_mic rec-short --es millis 700; }
case_rec_pieces() { record_mic rec-pieces --es millis 2000 --es pieces 5; }
# A camera that streams for two seconds and is then held open, the other fixture's streaming as it closes; one that never
# streams, beside the other's and alone; and two cameras of one app.
camera_beside() { # $1 case, $2 how long the first streams
    local at
    at=$(soon 12000)
    front "$FIX2" "$1" --ez fgs true --es do camera --es camera 1 --es at $((at + 4000)) --es seconds 9
    sleep 1
    front "$FIX" "$1" --es do camera --es camera 0 --es at "$at" --es seconds 9 --es stream "$2"
    wait_done "$1" 2 50
}
case_rec_cam_idle() { camera_beside rec-cam-idle 2000; }
case_rec_cam_silent() { camera_beside rec-cam-silent 0; }
case_rec_cam_alone() { front "$FIX" rec-cam-alone --es do camera --es seconds 5 --es stream 0; wait_done rec-cam-alone 1 30; }
case_rec_own_cams() {
    local at
    at=$(soon 12000)
    front "$FIX" rec-own-cams --ez fgs true --es do camera --es camera 1 --es at "$at" --es seconds 9
    sleep 1
    front "$FIX" rec-own-cams --es do camera --es camera 0 --es at $((at + 3000)) --es seconds 3
    wait_done rec-own-cams 2 50
}
# Two apps' recordings begun within a tenth of a second.
case_rec_at_once() {
    local at
    at=$(soon 12000)
    front "$FIX2" rec-at-once --ez fgs true --es do mic --es at "$at" --es seconds 6
    sleep 1
    front "$FIX" rec-at-once --es do mic --es at $((at + 60)) --es seconds 3
    wait_done rec-at-once 2 50
}
# The second fixture's copy in a work profile, alone and beside the first fixture: an app of another of the phone's users, which the
# log may never list. The profile is made for this and removed after it.
PROFILE_USER=""
case_rec_profile() {
    local at permission
    PROFILE_USER=$(ad shell pm create-user --profileOf 0 --managed sensorlab | tr -d '\r' | sed -n 's/^Success: created user id \([0-9]*\)$/\1/p')
    [ -n "$PROFILE_USER" ] || { say "Android made no work profile"; return 1; }
    ad shell am start-user -w "$PROFILE_USER" >/dev/null
    ad shell cmd package install-existing --user "$PROFILE_USER" "$FIX2" >/dev/null
    for permission in RECORD_AUDIO CAMERA POST_NOTIFICATIONS; do
        ad shell pm grant --user "$PROFILE_USER" "$FIX2" "android.permission.$permission" >/dev/null 2>&1 || true
    done
    echo "profile $PROFILE_USER" >>"$OUT/run.txt"
    in_profile() { local name=$1; shift; ad shell am start --user "$PROFILE_USER" -n "$FIX2/$ACT" --es run "$RUN" --es case "$name" "$@" >/dev/null; }
    in_profile rec-profile --es do mic
    wait_done rec-profile 1 30 || return 1
    home
    sleep 12
    at=$(soon 12000)
    in_profile rec-profile-beside --ez fgs true --es do mic --es at "$at" --es seconds 7
    sleep 1
    front "$FIX" rec-profile-beside --es do mic --es at $((at + 3000)) --es seconds 3
    wait_done rec-profile-beside 2 50 || return 1
    home
    sleep 1
    record_dump profile.txt
    ad shell pm remove-user "$PROFILE_USER" >/dev/null
    PROFILE_USER=""
}
# The screen, while every use still has its answer: the two pages of the log, the page about the record, and the first fixture's own page,
# its access opened (check_record.py, 8 and 9). A page that was not read is the check's to tell, so that the cases after it are run all the same.
audit_page() { # $1 the folder of its dumps, $2 the screen, as MainActivity's debug build takes it, $3 a text at its top, $4 one to tap first, further down
    local _
    ad shell am start -f 0x10008000 -n "$ADVANCED/org.visadahyu.datapavan.MainActivity" --ez screenshots_for_tests true --es screen_for_tests "$2" >/dev/null
    for _ in $(seq 1 20); do
        sleep 3
        ui_dump "$PRODUCT/pages/tap.xml" || continue
        [ -n "$(text_in "$3" "$PRODUCT/pages/tap.xml")" ] || continue
        [ -z "${4:-}" ] || tap_found "$4" text_in "$4" || return 1
        read_down "$1"
        return
    done
    ours "$PRODUCT/pages/tap.xml" "$2" || true
    say "the page $2 did not open"
    return 1
}
text_in() { python3 -I "$HERE/check_record.py" --text-at "$2" "$1"; }
case_rec_pages() {
    mkdir -p "$PRODUCT/pages"
    pages_of record || say "the log's pages were not read whole"
    audit_page "$PRODUCT/pages/guide" settings:record "Android's record of last use" || say "the page about the record was not read"
    audit_page "$PRODUCT/pages/app" "app:$FIX" "$FIX" "Access and permissions" || say "the fixture's page was not read"
    rm -f "$PRODUCT/pages/tap.xml"
    ad shell rm -f /data/local/tmp/sensor-page.xml
    home
}
# The log's clock set on by more than an hour, on an emulator: what a call touched is told by what is left of it then.
case_rec_later() {
    record_dump record.txt
    ahead_by 4200000 || return 1
    record_dump later.txt
}
# The permission taken back: what is used from then on is not read, and the yes went with it.
case_rec_revoked() {
    [ -s "$PRODUCT/record.txt" ] || record_dump record.txt
    ad shell pm revoke "$ADVANCED" "$GRANT"
    grant_state revoked
    start_tunnel || say "the network part's tunnel did not come up after the grant was taken back"
    screen_on
    home
    record_mic rec-revoked
    record_dump revoked.txt
    # By how much this log's clock is on: from Android 11 the revoke leaves its process alive, with the hour that rec-later set.
    [ "$KIND" != emulator ] || { ahead_by 1 && echo "ahead revoked $((AHEAD - 1))" >>"$OUT/run.txt"; }
    choice_now revoked
}

# How far on the lab has set the log's clock (`sensor-ahead`): what it logs since then has that clock's times, the fixture's log the phone's.
AHEAD=0
ahead_by() { # $1 ms more
    local now
    now=$(net "sensor-ahead=$1" | sed -n 's/^sensor-ahead \([0-9]*\)$/\1/p')
    [ -n "$now" ] || { say "the log's clock did not go on"; return 1; }
    AHEAD=$now
}
# The stage $1: the log's dump, "Now", each page, and the dump again. "Now" is paused first, since its rows change each second, and
# read to the end of the sensors' section. A screen that was not read whole does not keep the others from being read.
pages_of() {
    local at="$PRODUCT/pages/$1" page whole=0
    mkdir -p "$at"
    echo "$AHEAD" >"$at/ahead.txt"
    net sensor-log >"$at/before.txt"
    open_now && ui_tap now-pause && read_down "$at/now" "Show traffic of" || whole=1
    for page in microphone cameras; do
        open_now && ui_tap "now-$page" && read_down "$at/$page" || whole=1
    done
    net sensor-log >"$at/after.txt"
    return "$whole"
}
kept_pages() {
    grep -q '^sensor-made-day ' <<<"$(net sensor-made-day)" || { say "no made-up day was sealed"; return 1; }
    # Each of the last three brings the page to the day it asks for: the made-up one is two days ago.
    open_now && ui_tap now-microphone && ui_tap sensor-see-days && ui_tap sensor-earlier && ui_tap sensor-earlier || return 1
    read_down "$PRODUCT/pages/kept/microphone"
}
# A recorder in ninety pieces of a second, the screen off: one use, whatever the bound of the pieces.
# The fixture as if never started: minutes after its last case Android has its process frozen, and Android 12 killed it as a stage started
# it, made its screen again by the command of the run's first case, and the stage's own was lost (run 51827754786: "act-mic" once more).
fresh_fixture() { ad shell am force-stop "$FIX"; }
pieces_pages() {
    local RUN="$RUN-pieces"
    fresh_fixture
    fgs pieces mic --es millis 1000 --es pieces 90 --es delay 3000
    screen_off
    wait_done pieces 1 180
    screen_on
    pages_of pieces
}
# What shows of a recording outside the app, in the summary and the notice, after three recordings around a call (BH2's unit 3; check_pages.py,
# `outside`), each with the screen off and read once the phone is unlocked: one that runs through the call and is just over a step of the
# summary's, so that a call taken off it would give the step before; one that the call finds and that ends in it; and one that begins in
# the call and ends seconds after it. After the first, once more a minute on, when the summary was read anew. At the start and the end "Now" is
# opened down to its section on the sensors, a look that takes the notice away. Android's own list of what it shows is kept, of Datapavan's alone.
notices_to() { # $1 the file
    ad shell dumpsys notification --noredact | tr -d '\r' | awk -v pkg="pkg=$ADVANCED " 'index($0, "NotificationRecord(") { mine = index($0, pkg) > 0 } mine' >"$1"
}
OUTSIDE_OVER=0
outside_call() { # $1 the case, $2 how long the call goes on, in seconds, after a ring of two
    local rung taken
    rung=$(device_ms)
    ad emu gsm call "$CALLER" >/dev/null
    sleep 2
    ad emu gsm accept "$CALLER" >/dev/null
    taken=$(device_ms)
    # The ringing phone lights its screen; it goes off again as at an ear.
    screen_off
    sleep "$2"
    ad emu gsm cancel "$CALLER" >/dev/null
    OUTSIDE_OVER=$(device_ms)
    echo "call $1 $rung $taken $OUTSIDE_OVER" >>"$PRODUCT/pages/outside/marks.txt"
}
outside_choices() { # $1 more lines of the answers' file, as the set-up checklist writes them
    ad shell run-as "$ADVANCED" sh -c "'printf \"seen=what,profile,retention,tool,start\\n$1\" > /data/data/$ADVANCED/no_backup/setup'"
}
# The phone has a PIN in this stage and is unlocked by it alone: with no lock Android takes the screen's coming on for the unlock, and a
# ringing phone lights its screen, so that what is told at an unlock was told at each ring (run 51850042356).
OUTSIDE_PIN=2718 # The run's own, on an emulator.
# By the first word on it, the main screen's, as scripts/adb-ui.sh's keyguard_state reads it.
keyguard_shows() {
    [ "$(ad shell dumpsys activity activities | tr -d '\r' | awk 'match($0, /mKeyguardShowing=(true|false)/) && !says { says = substr($0, RSTART + 17, RLENGTH - 17) } END { print says }')" = true ]
}
outside_unlock() {
    local try
    for try in 1 2 3; do
        ad shell input keyevent KEYCODE_WAKEUP
        sleep 1
        ad shell wm dismiss-keyguard >/dev/null 2>&1 || true
        sleep "$try"
        keyguard_shows || return 0
        ad shell input text "$OUTSIDE_PIN"
        ad shell input keyevent KEYCODE_ENTER
        sleep 3
        keyguard_shows || return 0
    done
    say "the phone did not take its PIN"
    return 1
}
outside_pages() {
    local whole=0
    ad shell locksettings set-pin "$OUTSIDE_PIN" >/dev/null || { say "the phone took no PIN"; return 1; }
    outside_read || whole=1
    outside_unlock || whole=1
    ad shell locksettings clear --old "$OUTSIDE_PIN" >/dev/null || { say "the phone's PIN could not be taken away"; whole=1; }
    return "$whole"
}
outside_read() {
    local at="$PRODUCT/pages/outside" whole=0 RUN="$RUN-outside"
    mkdir -p "$at"
    : >"$at/marks.txt"
    [ "$SDK_INT" -lt 33 ] || ad shell pm grant "$ADVANCED" android.permission.POST_NOTIFICATIONS
    outside_choices "summary=on\\nsensors=on\\nevents=on\\n"
    after_calls
    open_now && read_down "$at/looked-first" "Show traffic of" || whole=1
    home
    notices_to "$at/clean.txt"
    # The recording from the twelfth second on, the call in its middle, and the screen off for more than two minutes in all: the step before
    # is one minute, and no step is told above that time.
    fresh_fixture
    fgs through mic --es delay 12000 --es seconds 70
    screen_off
    sleep 28
    outside_call through 18
    wait_done through 1 90 || whole=1
    sleep 60
    outside_unlock || whole=1
    sleep 3
    notices_to "$at/through.txt"
    sleep 65
    notices_to "$at/tick.txt"
    while [ $(($(device_ms) - OUTSIDE_OVER)) -lt 126000 ]; do sleep 2; done
    fgs cut mic --es delay 8000 --es seconds 27
    screen_off
    sleep 20
    outside_call cut 16
    wait_done cut 1 60 || whole=1
    sleep 14
    outside_unlock || whole=1
    sleep 3
    notices_to "$at/cut.txt"
    fgs begun mic --es delay 16000 --es seconds 22
    screen_off
    sleep 5
    outside_call begun 21
    wait_done begun 1 60 || whole=1
    sleep 14
    outside_unlock || whole=1
    sleep 3
    notices_to "$at/begun.txt"
    net sensor-log >"$at/after.txt"
    open_now && read_down "$at/looked-last" "Show traffic of" || whole=1
    home
    notices_to "$at/seen.txt"
    outside_choices "summary=off\\n"
    return "$whole"
}
# The fixture in another profile of the phone's user records: its use is on the page, and the lists, which know this user's apps
# alone, name no fixture for it. By now the fixture of this user has not been on the screen for longer than an app just left is told.
work_pages() {
    local user permission whole=0 RUN="$RUN-work"
    sleep 125
    user=$(ad shell pm create-user --profileOf 0 --managed sensor-lab | tr -d '\r' | sed -n 's/.*created user id \([0-9]*\).*/\1/p')
    [ -n "$user" ] || { say "Android made no other profile"; return 1; }
    ad shell am start-user "$user" >/dev/null
    ad shell cmd package install-existing --user "$user" "$FIX" >/dev/null
    for permission in RECORD_AUDIO CAMERA POST_NOTIFICATIONS; do
        ad shell pm grant --user "$user" "$FIX" "android.permission.$permission" >/dev/null 2>&1 || true
    done
    sleep 3
    ad shell am start --user "$user" -n "$FIX/$ACT" --es run "$RUN" --es case work --es do mic --es seconds 6 >/dev/null
    wait_done work 1 30 || true
    home
    pages_of work || whole=1
    ad shell pm remove-user "$user" >/dev/null
    return "$whole"
}
# The history of an app left out of the VPN, opened from a list as any app of one: it says so, over a day with no connections.
left_out_pages() {
    local whole=0
    grep -q '^left-out-set ' <<<"$(net left-out-set "$FIX" on now)" || { say "the fixture was not left out"; return 1; }
    sleep 5
    open_now && ui_tap now-microphone && tap_found "app of the fixture's in a list" app_in "$FIX" && sleep 1 &&
        read_down "$PRODUCT/pages/left/history" || whole=1
    net left-out-set "$FIX" off now >/dev/null
    sleep 5
    return "$whole"
}
profile_pages() {
    local at="$PRODUCT/pages/profile" whole=0
    # A run of its own in the fixture's log: the criteria on the cases know nothing of these three.
    local RUN="$RUN-profile"
    mkdir -p "$at"
    ad shell run-as "$ADVANCED" sh -c "'printf on > /data/data/$ADVANCED/no_backup/profile'"
    grep -q 'profile-applied true' <<<"$(net profile-apply)" || { say "the profile was not applied"; return 1; }
    screen_on
    home
    fresh_fixture
    fgs profile-on mic --es seconds 5
    wait_done profile-on 1 20
    fgs profile-across mic --es seconds 600
    sleep 5
    screen_off
    sleep 3
    send "$FIX2" profile-off --es do mic --es seconds 5
    wait_done profile-off 1 20 || true
    screen_on
    echo "screen-on $(device_ms)" >"$at/marks.txt"
    sleep 3
    pages_of profile || whole=1
    send "$FIX" "-" --es cmd stop || true
    ad shell run-as "$ADVANCED" sh -c "'printf off > /data/data/$ADVANCED/no_backup/profile'"
    net profile-apply >/dev/null
    return "$whole"
}
read_pages() {
    [ "$KIND" = emulator ] && [ "$PAGES_LEFT" = 1 ] || return 0
    PAGES_LEFT=0
    say "the screen of the product's log"
    mkdir -p "$PRODUCT/pages"
    pages_of run || say "the pages were not read whole"
    kept_pages || say "the made-up day was not read"
    left_out_pages || say "the history of an app left out was not read"
    # The stages that record come before the log's clock is set on: Android tells of the apps by its own clock, so that a use after
    # it would wait for its apps for as long as the clocks differ (run 51811550521: the sixty pieces named no app, and stayed a day on).
    pieces_pages || say "the recorder in pieces was not read"
    outside_pages || say "what shows outside the app was not read whole"
    work_pages || say "the other profile's recording was not read"
    # A call's hour; then the six hours after which a page tells what a call touched without its times, then the day.
    ahead_by 3660000 && pages_of hour || say "the pages were not read whole (hour)"
    ahead_by 18000000 && pages_of six || say "the pages were not read whole (six)"
    ahead_by 90000000 && pages_of day || say "the pages were not read whole (day)"
    profile_pages || say "the profile's session was not read"
    rm -f "$PRODUCT/pages/tap.xml"
    ad shell rm -f /data/local/tmp/sensor-page.xml
    home
}
product_files() { cp "$OUT/run.txt" "$OUT"/fixture*.log "$PRODUCT/"; }
product_log() {
    sleep 16
    mkdir -p "$PRODUCT"
    product_files
    if [ "$KIND" = emulator ]; then
        net sensor-log >"$PRODUCT/observer.txt"
        # The same log's sealed history, written and read back (check.py, criterion 6).
        net sensor-history >"$PRODUCT/history.txt"
        call_network
    else
        net sensor-log | python3 -I "$HERE/check.py" --phone-filter "$PRODUCT"
    fi
    say "the product's log holds $(grep -c '^sensor-session ' "$PRODUCT/observer.txt" || true) sessions"
}

# The observer's sessions and timeline kept, the trace drained and both stopped: at the run's end, or before the first of
# BH3's cases that stop the network part.
FINISHED=0
finish_observer() {
    [ "$OBSERVED" = 1 ] && [ "$FINISHED" = 0 ] || return 0
    FINISHED=1
    if [ "$KIND" = emulator ]; then
        net sensor-dump >"$OUT/observer.txt"
    else
        net sensor-dump | python3 -I "$HERE/check.py" --phone-filter "$OUT"
    fi
    say "the observer logged $(grep -c '^sensor-session ' "$OUT/observer.txt" || true) sessions"
    [ "$KIND" = phone-calls ] || [ "$OPS" = 1 ] || product_log
    [ "$KIND" = phone-calls ] || [ "$OPS" = 1 ] || drain_trace end
    [ "$OPS" = 1 ] || read_pages
    net sensor-stop >/dev/null
    net lab-trace stop >/dev/null
}

if [ "$KIND" != phone-calls ]; then
    screen_on
    home
fi
failed=0
for name in ${CASES//,/ }; do
    fn=case_${name//-/_}
    declare -F "$fn" >/dev/null || die "no case $name in run.sh"
    if [ "$KIND" != emulator ] && [ "$ATTENDED" = 0 ] && declare -f "$fn" | grep -qE 'screen_off|off_fgs|gsm_call|comm .* off'; then
        say "$name turns the screen off, which locks the phone: skipped without --attended"
        echo "skipped $name" >>"$OUT/run.txt"
        continue
    fi
    say "case $name"
    "$fn" || failed=1
    if [ "$KIND" = phone-calls ]; then
        # Each call's traffic drained at once: a video call fills the trace's room in minutes.
        drain_trace "$name"
        continue
    fi
    for pkg in "$FIX" "$FIX2"; do send "$pkg" "-" --es cmd stop || true; done
    screen_on
    home
    # With --record each case's uses are cards of their own: the log joins what follows within ten seconds.
    sleep $([ "$RECORD" = 1 ] && echo 12 || echo 2)
done

finish_observer
# After BH3's restart the device's log no longer holds the run: it was kept before it.
[ "$KIND" = phone-calls ] || [ "$RESTARTED" = 1 ] || ad logcat -d -v epoch -s SensorFixture:I >"$OUT/fixture-dump.log" 2>/dev/null || true
[ -z "${LOGCAT:-}" ] || kill "$LOGCAT" 2>/dev/null || true
LOGCAT=""
stop_tunnel
[ "$KIND" != emulator ] || ad logcat -d -v epoch >"$OUT/logcat$([ "$RESTARTED" = 0 ] || echo -after-restart).txt" 2>/dev/null || true
[ "$failed" = 0 ] || say "a case did not end in time (above)"
[ "$CHECK" = 1 ] || exit "$failed"
code=0
if [ "$OPS" = 1 ]; then
    if [ "$RECORD" = 1 ]; then
        python3 -I "$HERE/check_record.py" "$OUT" || code=$?
        [ "$code" != 0 ] || [ "$failed" = 0 ] || code=1
        exit "$code"
    fi
    # BH2's check joins each use to the observer's session (results.tsv); its criteria are BH2's, and only reported here.
    bh2=0
    python3 -I "$HERE/check.py" "$OUT" >/dev/null || bh2=$?
    say "BH2's own criteria on these sessions: $([ "$bh2" = 0 ] && echo met || echo "not all met (summary.txt; exit $bh2)"), not judged by this run"
    python3 -I "$HERE/check_ops.py" "$OUT" || code=$?
else
    python3 -I "$HERE/check.py" "$OUT" || code=$?
    if [ -d "$PRODUCT" ]; then
        # The run is the product's log's. The spike's observer beside it is reported: it reads its candidates once, at the
        # session's open, when Android may not have written yet that the recorder's screen came up (act-mic, on Android 11
        # on 2026-12-21 and on 14 in run 51009849916), which the product's log asks a moment later.
        say "the spike's observer: $([ "$code" = 0 ] && echo "every criterion met" || echo "not every criterion met (summary.txt; exit $code)"), reported and not judged"
        product_files
        say "the product's own log, by the same criteria:"
        code=0
        python3 -I "$HERE/check.py" "$PRODUCT" || code=$?
        if [ -d "$PRODUCT/pages" ]; then
            say "what the screen says of it:"
            python3 -I "$HERE/check_pages.py" "$PRODUCT" | tee "$PRODUCT/pages-summary.txt"
            [ "${PIPESTATUS[0]}" = 0 ] || code=1
        fi
    fi
fi
[ "$code" != 0 ] || [ "$failed" = 0 ] || code=1
exit "$code"
