#!/usr/bin/env bash
# End-to-end check of ADR 0040 decision 4's calm signals on the page about Datapavan's own copy (W9's threat model's
# fixes, M8; the audit's m-f and m-g), on an emulator, with Basic's and Advanced's debug builds:
#
# - Basic finds none at first; a Java debugger attached over JDWP (scripts/jdwp-attach.py) shows "A debugger is
#   attached", seen as JDWP, and none once it left; a native tracer (strace, as root on the emulator's userdebug image)
#   shows it by the process's TracerPid;
# - from Android 14, a screenshot taken with the phone's screenshot key (KEYCODE_SYSRQ) is counted on the page, which
#   ScreenProtection.attach's callback hears; `adb shell screencap` reaches no callback, so it cannot stand in;
# - from Android 15, a recording by the project's MediaProjection fixture (scripts/recording-fixture), which the check
#   lets record without Android's question, shows "being recorded now", and the line goes when it stops;
# - Advanced's network part reads its own process when the page asks (each process reads its own /proc/self): none at
#   first, then its own debugger, while the audit's part stays clear; from Android 14, a screenshot of the network
#   screen is counted under the network part, not as the audit's.
#
# What no emulator shows here: an app cloner and a hooking framework, which are apps and tools this project did not
# build (lane 2, CLAUDE.md); their readers are tested over fixtures (HostReadersTest). A step an emulator cannot take
# says NOT RUN and why, and the check fails on it where OWN_COPY_REQUIRED=1, as on CI, unless the reason is the Android
# version itself, read from the device: Android tells apps of screenshots from 14 and of recordings from 15, so on CI's
# Android 10 and 12 those steps say NOT RUN and pass (BH1, unit 3).
#
# It installs Basic's debug APK with its question answered "No" (profile_off), and Advanced's, which it removes after.
#
#   scripts/verify-own-copy.sh [path/to/advanced-debug.apk]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PKG=org.visadahyu.datapavan
ADVANCED=org.visadahyu.datapavan.advanced
ADVANCED_APK="${1:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
BASIC_APK="$ROOT/android/app/build/outputs/apk/debug/app-debug.apk"
FIXTURE=org.visadahyu.datapavan.recordingfixture
JDWP_PORT=${JDWP_PORT:-8761}
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

holder=""
tracer=""
rooted=""
SESSION_LOG=$(mktemp)
cleanup() {
    rm -f "$SESSION_LOG"
    [ -z "$holder" ] || kill "$holder" 2>/dev/null || true
    adb forward --remove "tcp:$JDWP_PORT" >/dev/null 2>&1 || true
    [ -z "$tracer" ] || adb shell kill "$tracer" </dev/null >/dev/null 2>&1 || true
    if [ -n "$rooted" ]; then
        adb unroot >/dev/null 2>&1 || true
        adb wait-for-device >/dev/null 2>&1 || true
    fi
    adb uninstall "$FIXTURE" >/dev/null 2>&1 || true
    adb uninstall "$ADVANCED" >/dev/null 2>&1 || true
    adb shell rm -f "$DUMP" >/dev/null 2>&1 || true
}
check_evidence_on cleanup

fail() {
    check_failed "$*"
    echo "VERIFY FAILED: $*" >&2
    exit 1
}

not_run() {
    [ "${OWN_COPY_REQUIRED:-}" != 1 ] || fail "$1, and OWN_COPY_REQUIRED=1"
    echo "NOT RUN: $1"
}
# A step this Android version has no API for, read from the device ($sdk): NOT RUN and passing, OWN_COPY_REQUIRED or not.
not_on_version() {
    echo "NOT RUN on API level $sdk: $1"
}

# The texts of the dumped elements inside the element tagged $1, one per line, from a fresh dump.
texts_under() {
    dump_screen || return 1
    adb shell cat "$DUMP" </dev/null | python3 -I -c '
import sys, xml.etree.ElementTree as ET
root = ET.fromstring(sys.stdin.read())
for node in root.iter("node"):
    if node.get("resource-id") == sys.argv[1]:
        for inner in node.iter("node"):
            if inner.get("text"):
                print(inner.get("text"))
        break
' "$1"
}

# Waits up to $3 s for a line of the texts under the element tagged $1 that matches the extended pattern $2, scrolled to
# once: the section stays in its place while the page reads again.
section_has() {
    local tag=$1 pattern=$2 seconds=${3:-15}
    scroll_to_id "$tag" >/dev/null 2>&1 || true
    for _ in $(seq 1 "$seconds"); do
        texts_under "$tag" | grep -qE -- "$pattern" && return 0
        sleep 1
    done
    return 1
}

# The page about this copy of $1, opened from the audit's Settings.
open_own_copy() {
    start_audit "$1" || fail "the audit of $1 did not start"
    tap_id settings || fail "no settings button"
    sleep 1
    tap_text "Is this copy genuine?" || fail "no way to the page about this copy"
    within 10 screen_has "Is this copy genuine" || fail "the page about this copy did not open"
}

# True where that page is on the screen, wherever it stands scrolled to: its title, or one of its two long sections. Back
# comes to it where it was left, and since the public record's section stands on it (ADR 0062) that is below its title (CI
# run 51952541510: the title was not found, and one more Back left the page).
own_copy_open() { screen_has "Is this copy genuine" || has_id own-host || has_id record; }

network_runs() { [ -n "$(adb shell pidof "$ADVANCED:network" </dev/null | tr -d '\r')" ]; }

# Reads the page again ("Look again") and waits for the audit's part to read.
look_again() {
    tap_whole_id own-host-again || fail "no \"Look again\""
    sleep 1
    section_has own-host-audit . || fail "the page read nothing after \"Look again\""
}

# A JDWP session held on the process $1 of the app ($2 names it in messages), as a debugger's.
attach_debugger() {
    local pid
    pid=$(adb shell pidof "$1" </dev/null | tr -d '\r')
    [ -n "$pid" ] || fail "$2 does not run"
    adb forward "tcp:$JDWP_PORT" "jdwp:$pid" >/dev/null || fail "adb cannot reach $2's JDWP"
    python3 -I "$ROOT/scripts/jdwp-attach.py" "$JDWP_PORT" 300 >"$SESSION_LOG" 2>&1 &
    holder=$!
    for _ in $(seq 1 20); do
        grep -q attached "$SESSION_LOG" 2>/dev/null && return 0
        sleep 0.5
    done
    fail "no JDWP session with $2: $(cat "$SESSION_LOG")"
}

detach_debugger() {
    kill "$holder" 2>/dev/null || true
    wait "$holder" 2>/dev/null || true
    holder=""
    adb forward --remove "tcp:$JDWP_PORT" >/dev/null 2>&1 || true
}

sdk=$(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')
echo "== The page about this copy on Android $(adb shell getprop ro.build.version.release </dev/null | tr -d '\r') (API $sdk)"

# Basic: nothing found at first.
[ -f "$BASIC_APK" ] || fail "no Basic debug APK at $BASIC_APK"
# The device's time before the install: a crash of either edition from here on fails the check.
run_mark=$(log_mark)
adb install -r --no-incremental "$BASIC_APK" >/dev/null
profile_off "$PKG"
open_own_copy "$PKG"
section_has own-host-audit "^None of these signs was found" || fail "Basic's page did not say that it found nothing"
# The main profile's copy is told no plain fact of a space of its own (scripts/verify-private-space.sh checks the
# space's copy, which is).
! texts_under own-host | grep -q "runs in a space of its own" || fail "the main profile's page says that it runs in a space of its own"
echo "ok: nothing found in Basic's own process"

# A Java debugger, and none once it has left.
attach_debugger "$PKG" "Basic"
look_again
section_has own-host-audit "^A debugger is attached" 5 || fail "a debugger attached over JDWP is not on the page"
section_has own-host-audit "^Seen: .*JDWP" 5 || fail "the page does not say that JDWP showed the debugger"
detach_debugger
look_again
section_has own-host-audit "^None of these signs was found" 10 || fail "the debugger is still on the page after it left"
echo "ok: a Java debugger is shown while it is attached, and only then"

# A native tracer, as root: only the emulator's userdebug image lets adb trace an app.
if adb_as_root; then
    rooted=1
    # adbd starts anew as root. On Android 10 a process whose debugger has just left ends itself then: ART's JDWP transport asks
    # the new adbd for a connection, gets none and exits (CI run 51585185826, "Failed to receive fds", "exited cleanly (0)").
    # A user's app has no debugger and no such adbd; the page is opened again.
    pid=$(adb shell pidof "$PKG" </dev/null | tr -d '\r' || true)
    sleep 1
    [ -n "$pid" ] && [ "$(adb shell pidof "$PKG" </dev/null | tr -d '\r' || true)" = "$pid" ] || {
        echo "  note: Basic's process ended as adbd started anew; its page is opened again"
        open_own_copy "$PKG"
        pid=$(adb shell pidof "$PKG" </dev/null | tr -d '\r' || true)
    }
    [ -n "$pid" ] || fail "Basic does not run"
    adb shell "setsid strace -e trace=none -p $pid >/dev/null 2>&1 </dev/null &" </dev/null
    for _ in $(seq 1 10); do
        # pidof fails while strace has not started yet, which pipefail would make the check's own stop.
        tracer=$(adb shell pidof strace </dev/null | tr -d '\r' || true)
        [ -n "$tracer" ] && break
        sleep 0.5
    done
    [ -n "$tracer" ] || fail "strace did not start"
    look_again
    section_has own-host-audit "^Seen: .*TracerPid $tracer" 5 || fail "a native tracer (strace, $tracer) is not on the page"
    adb shell kill "$tracer" </dev/null
    tracer=""
    adb unroot >/dev/null 2>&1 || true
    adb wait-for-device
    rooted=""
    look_again
    section_has own-host-audit "^None of these signs was found" 10 || fail "the tracer is still on the page after it left"
    echo "ok: a native tracer is shown by its TracerPid while it traces"
else
    not_run "a native tracer: adb cannot run as root on this image"
fi

# A screenshot with the phone's screenshot key, from Android 14.
if [ "$sdk" -ge 34 ]; then
    adb shell input keyevent KEYCODE_SYSRQ </dev/null
    section_has own-host "^Android said a screenshot was taken while Datapavan.s audit was on screen, once since" 20 ||
        fail "a screenshot with the screenshot key is not on the page"
    echo "ok: a screenshot taken with the screenshot key is noticed"
else
    not_on_version "a screenshot: Android tells apps of screenshots from Android 14"
fi

# A recording through MediaProjection, from Android 15. The fixture's PROJECT_MEDIA app-op spares Android's question,
# so that the recording starts with no tap. On CI runs 49494248864 and 50055542414 (Android 15) Android showed its
# consent screen anyway (SystemUI's MediaProjectionPermissionActivity on top, logPermissionRequestDisplayed), so no
# recording began and the page, under the screen, was not read: the app-op had been written 20 ms after the install
# returned and never read back. Now it is written until Android reads it allowed, at most five times two seconds apart;
# where Android still shows its consent screen, the run says so, the screen is cancelled and the fixture asked once
# more, and a second consent screen fails the step naming it and the app-op as Android reads it. What the page must
# show is unchanged.
projection_op() { adb shell appops get "$FIXTURE" PROJECT_MEDIA </dev/null | tr -d '\r' | paste -sd' ' -; }
allow_projection() {
    local _
    for _ in 1 2 3 4 5; do
        adb shell appops set "$FIXTURE" PROJECT_MEDIA allow </dev/null
        sleep 2
        grep -q 'PROJECT_MEDIA: allow' <<<"$(projection_op)" && return 0
    done
    return 1
}
consent_on_top() {
    local activities
    activities=$(adb shell dumpsys activity activities </dev/null | tr -d '\r') || return 1
    grep -q 'ResumedActivity.*MediaProjectionPermissionActivity' <<<"$activities"
}
consent_gone() { ! consent_on_top; }
if [ "$sdk" -ge 35 ]; then
    "$ROOT/scripts/recording-fixture/build.sh" >/dev/null
    adb install -r --no-incremental "$ROOT/build/recording-fixture/recording-fixture.apk" >/dev/null
    allow_projection || fail "Android did not read the recording fixture's PROJECT_MEDIA app-op as allowed: $(projection_op)"
    adb shell am start -n "$FIXTURE/.Start" </dev/null >/dev/null
    if ! section_has own-host "^Android says this screen is being recorded now" 20; then
        consent_on_top || fail "a recording through MediaProjection is not on the page"
        said="Android showed its consent screen for the recording fixture, whose PROJECT_MEDIA app-op it read as: $(projection_op)"
        echo "::warning title=Android's consent screen for the recording fixture::$said; cancelled and asked once more (docs/ci-flakes.md, CI run 50055542414)"
        echo "  note: $said; cancelled and asked once more" >&2
        adb shell input keyevent KEYCODE_BACK </dev/null
        adb shell am force-stop "$FIXTURE" </dev/null
        within 10 consent_gone || fail "Android's consent screen for the recording fixture did not go after Back"
        allow_projection || fail "Android did not read the recording fixture's PROJECT_MEDIA app-op as allowed: $(projection_op)"
        adb shell am start -n "$FIXTURE/.Start" </dev/null >/dev/null
        if ! section_has own-host "^Android says this screen is being recorded now" 20; then
            ! consent_on_top || fail "a recording through MediaProjection is not on the page: Android showed its consent screen again, the fixture's PROJECT_MEDIA app-op reading $(projection_op)"
            fail "a recording through MediaProjection is not on the page"
        fi
    fi
    adb shell am force-stop "$FIXTURE" </dev/null
    for _ in $(seq 1 15); do
        texts_under own-host | grep -q "being recorded now" || break
        sleep 1
    done
    ! texts_under own-host | grep -q "being recorded now" || fail "the page still says the screen is recorded after the recording stopped"
    adb uninstall "$FIXTURE" >/dev/null
    echo "ok: a recording through MediaProjection is shown while it runs"
else
    not_on_version "a recording: Android tells apps of recordings from Android 15"
fi

# Advanced: its network part answers for itself, while it runs.
[ -f "$ADVANCED_APK" ] || fail "no Advanced debug APK at $ADVANCED_APK"
adb install -r --no-incremental "$ADVANCED_APK" >/dev/null
profile_off "$ADVANCED"
# A tile of Advanced's left in Quick Settings has SystemUI start its service, in the network part's process, which the
# page then rightly reads as running (dp-api34, 2026-12-17: the pause tile verify-onboarding.sh had added): said so.
qs_tiles=$(adb shell settings get secure sysui_qs_tiles </dev/null | tr -d '\r')
! grep -qF "custom($ADVANCED/" <<<"$qs_tiles" ||
    fail "a tile of Advanced is still in Quick Settings, so SystemUI may start the network part's process for it: $qs_tiles"
open_own_copy "$ADVANCED"
section_has own-host-network "^The network part is not running now" 10 || fail "Advanced's page did not say that its network part does not run"
# The network screen, opened on the audit's task, starts the network process; Back returns to the page, which asks it.
adb shell am start -n "$ADVANCED/org.visadahyu.datapavan.network.MainActivity" </dev/null >/dev/null
within 30 network_runs || fail "Advanced's network part did not start"
sleep 2
# From Android 14, a screenshot of the network screen is counted by the network process, and the page shows that count
# under the network part, never as the audit's (the fix round's review, O m3).
if [ "$sdk" -ge 34 ]; then
    adb shell input keyevent KEYCODE_SYSRQ </dev/null
    sleep 5
fi
# Back leaves the screenshot's preview first where it still shows.
for _ in 1 2 3; do
    adb shell input keyevent KEYCODE_BACK </dev/null
    within 4 own_copy_open && break
done
own_copy_open || fail "Back from the network screen did not return to the page about this copy"
look_again
section_has own-host-network "^None of these signs was found" 20 || fail "Advanced's network part did not answer that it found nothing"
# The debugger first, while the network process is awake from the page's ask: Android 15 freezes a cached process about
# ten seconds after it last worked, and a frozen one answers no JDWP handshake.
attach_debugger "$ADVANCED:network" "Advanced's network part"
look_again
section_has own-host-network "^Seen: .*JDWP" 20 || fail "a debugger on the network part is not on the page"
section_has own-host-audit "^None of these signs was found" 5 || fail "a debugger on the network part was shown as the audit's"
detach_debugger
echo "ok: Advanced's network part reads itself and answers the page"
# The last reading holds the network process's count of screenshots.
if [ "$sdk" -ge 34 ]; then
    section_has own-host-network "^Android said a screenshot was taken while the network part was on screen, once since" 10 ||
        fail "a screenshot of the network screen is not on the page under the network part"
    ! texts_under own-host | grep -q "while Datapavan.s audit was on screen" || fail "a screenshot of the network screen was counted as the audit's"
    echo "ok: a screenshot of the network part's screen is counted under the network part"
else
    not_on_version "a screenshot of the network part's screen: Android tells apps of screenshots from Android 14"
fi
no_crash_since "$run_mark" "$ADVANCED" || fail "$(crash_said $? verify-own-copy.sh "$ADVANCED")"
no_crash_since "$run_mark" || fail "$(crash_said $? verify-own-copy.sh "$PKG")"
echo "ok: no crash of either edition"

echo "== the page about this copy passed"
