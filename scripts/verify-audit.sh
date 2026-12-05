#!/usr/bin/env bash
# End-to-end check of the audit's findings (milestone M2) on an emulator. A test fixture app (see
# scripts/fixture-app) is installed and given risky access over adb, and, where adb can become root,
# the device gets a user-installed certificate authority. Datapavan must then report each of them,
# and the USB debugging that every emulator has on. Last, the fixture is installed again under the
# package name of Exclave, whose official keys data/app-signers records completely (ADR 0018), and it
# must be reported as a modified copy. Where the emulator has Google Play services, it is turned off
# for a moment, and the fixture's class that reads Google's advertising ID must then be marked as
# needing it (ADR 0021). Usage access is checked both ways: without it, the overview asks for it;
# with it, the overview shows network use, and the fixture's page its use and that it was never
# opened (ADR 0022). Last, the fixture is signed with AOSP's public platform test key and must be
# reported as signed with a key that cannot be trusted (ADR 0023). Everything is undone afterwards.
#
# Wireless debugging cannot be checked here: Android switches it straight back off without a Wi-Fi
# network that allows it. The unit tests cover that rule.
#
# Only for emulators: it changes device settings. Run scripts/smoke.sh first, which installs the
# debug APK.
#
#   scripts/verify-audit.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
FIXTURE=org.visadahyu.datapavan.fixture
IMPOSTOR=com.github.dyhkwong.sagernet
DATAPAVAN=org.visadahyu.datapavan
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

if [ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" != "1" ] && [ "$(adb shell getprop ro.boot.qemu | tr -d '\r')" != "1" ]; then
    echo "verify-audit.sh changes device settings and runs on emulators only" >&2
    exit 2
fi

CA_FILE=""
ROOTED=""
GMS=com.google.android.gms
GMS_TURNED_OFF=""
cleanup() {
    [ -z "$GMS_TURNED_OFF" ] || adb shell pm enable "$GMS" >/dev/null 2>&1 || true
    adb shell appops set "$DATAPAVAN" GET_USAGE_STATS default >/dev/null 2>&1 || true
    adb shell settings delete secure enabled_accessibility_services >/dev/null 2>&1 || true
    adb uninstall "$FIXTURE" >/dev/null 2>&1 || true
    adb uninstall "$IMPOSTOR" >/dev/null 2>&1 || true
    if [ -n "$CA_FILE" ]; then
        adb shell rm -f "/data/misc/user/0/cacerts-added/$CA_FILE" >/dev/null 2>&1 || true
    fi
    if [ -n "$ROOTED" ]; then
        adb unroot >/dev/null 2>&1 || true
        adb wait-for-device
    fi
    adb shell rm -f "$DUMP" >/dev/null 2>&1 || true
}
check_evidence_on cleanup
# The device's time at the check's start: a crash of the app from here on fails the check.
run_mark=$(log_mark)

fail() {
    check_failed "$*"
    echo "VERIFY FAILED: $*" >&2
    # What was on screen, in the log and as files that CI keeps with the screenshots.
    local out="$ROOT/build/screenshots"
    mkdir -p "$out"
    adb exec-out screencap -p >"$out/verify-failure.png" 2>/dev/null || true
    echo "Accessibility setting: $(adb shell settings get secure enabled_accessibility_services | tr -d '\r')" >&2
    adb shell dumpsys accessibility 2>/dev/null | grep -i -E 'fixture|enabled services|bound services|crashed' | head -10 >&2 || true
    if adb shell uiautomator dump "$DUMP" >&2; then
        adb shell cat "$DUMP" >"$out/verify-failure.xml"
        echo "On screen:" >&2
        grep -o 'text="[^"]\+"' "$out/verify-failure.xml" | head -40 >&2 || true
    fi
    exit 1
}

# True when the fixture's own page shows, not another app's: its name above the plain-language card
# (ADR 0027).
fixture_page() { screen_has "In plain words" && screen_has "Datapavan test fixture"; }

# Looks below the current position first, then once more from the top: on a tall screen an item can
# already be above the place where the previous one was found.
expect() {
    scroll_to "$1" || { scroll_to_top; scroll_to "$1"; } || fail "expected \"$1\" on screen"
    echo "ok: $1"
}

# Enables the fixture's accessibility service. While Android is still processing the fresh install,
# it can write its own list of enabled services back over the setting and drop the fixture (seen on
# CI's slower emulator). So the setting is written until Android reports the service as enabled in
# two checks two seconds apart.
enable_fixture_accessibility() {
    local streak=0
    for _ in $(seq 1 20); do
        if adb shell dumpsys accessibility | grep -q "Enabled services:{.*$FIXTURE/"; then
            streak=$((streak + 1))
            [ "$streak" -ge 2 ] && return 0
        else
            streak=0
            adb shell settings put secure enabled_accessibility_services "$FIXTURE/$FIXTURE.FixtureAccessibilityService"
            adb shell settings put secure accessibility_enabled 1
        fi
        sleep 2
    done
    return 1
}

echo "== Audit verification on Android $(adb shell getprop ro.build.version.release | tr -d '\r')"

# The fixture: a VPN app with an enabled accessibility service, microphone, camera and location,
# allowed to install apps, installed over adb rather than from a store, and with classes that match
# a tracker signature (Sentry) and a traffic-sharing SDK (Pawns, data/sdks).
fixture_apk=$("$ROOT/scripts/fixture-app/build.sh" | tail -1)
# Each build signs with a new throwaway key, so a fixture left behind would block the install.
adb uninstall "$FIXTURE" >/dev/null 2>&1 || true
adb install -r -g "$fixture_apk" >/dev/null
adb shell appops set "$FIXTURE" REQUEST_INSTALL_PACKAGES allow

# A user-installed certificate authority needs root to place; Google APIs emulator images allow it.
adb root >/dev/null 2>&1 || true
adb wait-for-device
if [ "$(adb shell id -u | tr -d '\r')" = "0" ]; then
    ROOTED=1
    work=$(mktemp -d)
    openssl req -x509 -newkey rsa:2048 -nodes -keyout "$work/ca.key" -out "$work/ca.pem" \
        -subj "/CN=Datapavan verification CA" -days 1 2>/dev/null
    CA_FILE="$(openssl x509 -subject_hash_old -in "$work/ca.pem" -noout).0"
    openssl x509 -in "$work/ca.pem" -outform DER -out "$work/$CA_FILE"
    adb shell mkdir -p /data/misc/user/0/cacerts-added
    adb push "$work/$CA_FILE" /data/misc/user/0/cacerts-added/ >/dev/null 2>&1
    adb shell "chown -R system:system /data/misc/user/0/cacerts-added; chmod 644 /data/misc/user/0/cacerts-added/*; restorecon -R /data/misc/user/0/cacerts-added" >/dev/null 2>&1
    rm -rf "$work"
else
    echo "skip: adb cannot become root here, so no certificate authority is installed"
fi

enable_fixture_accessibility || fail "Android does not keep the fixture's accessibility service enabled"

# Without usage access, the overview asks for it.
adb shell appops set "$DATAPAVAN" GET_USAGE_STATS default
start_audit || fail "the audit overview did not appear"
open_tab network || fail "no network destination"
expect "Allow usage access"

adb shell appops set "$DATAPAVAN" GET_USAGE_STATS allow
start_audit || fail "the audit overview did not appear with usage access"
open_tab phone || fail "no phone destination"
expect "USB debugging is on"
[ -z "$CA_FILE" ] || expect "Extra certificate authority installed"
expect "No hardware check on an emulator"
open_tab network || fail "no network destination"
expect "Data use"
expect "Show the last 7 days"
wait_for_tracker_scan || fail "the tracker scan did not finish"

open_tab apps || fail "no apps destination"
tap_text "Datapavan test fixture" || fail "the fixture app is not listed"
within 15 fixture_page || fail "the fixture's page did not open within 15 s"
scroll_to_top
expect "VPN app that can control the phone"
expect "Can install other apps"
expect "Microphone, camera or location"
expect "Not from a known app store"
expect "Contains trackers"
open_sections
expect "Sentry (crash reporting)"
# Above the tracker list: the finding card, then the SDK section.
scroll_to_top
expect "Can share your internet connection"
expect "Pawns SDK by IPRoyal"
# Installed a moment ago and never opened; a VPN app, so its page explains proxy counting.
expect "Not opened since"
expect "If other apps use this app as a proxy"

# Google Play services on: no capability is marked. Turned off: the advertising-ID class is.
if adb shell pm list packages -e "$GMS" | tr -d '\r' | grep -q "^package:$GMS\$"; then
    if scroll_to "Needs a service this phone lacks"; then
        fail "a capability is marked although Google Play services is on"
    fi
    adb shell pm disable-user "$GMS" >/dev/null && GMS_TURNED_OFF=1
    start_audit || fail "the audit overview did not appear with Google Play services off"
    wait_for_tracker_scan || fail "the tracker scan did not finish with Google Play services off"
    open_tab apps || fail "no apps destination with Google Play services off"
    tap_text "Datapavan test fixture" || fail "the fixture app is not listed with Google Play services off"
    within 15 fixture_page || fail "the fixture's page did not open within 15 s with Google Play services off"
    open_sections
    expect "Needs a service this phone lacks"
    expect "Reading Google"
    adb shell pm enable "$GMS" >/dev/null && GMS_TURNED_OFF=""
else
    echo "skip: no Google Play services here, so the capability check has nothing to turn off"
fi

# A known app signed by someone else.
impostor_apk=$("$ROOT/scripts/fixture-app/build.sh" "$IMPOSTOR" | tail -1)
adb uninstall "$FIXTURE" >/dev/null 2>&1 || true
adb uninstall "$IMPOSTOR" >/dev/null 2>&1 || true
adb install -r "$impostor_apk" >/dev/null
start_audit || fail "the audit overview did not appear with the impostor installed"
open_tab apps || fail "no apps destination with the impostor installed"
tap_text "Datapavan test fixture" || fail "the impostor is not listed"
within 15 fixture_page || fail "the impostor's page did not open within 15 s"
open_sections
expect "Modified copy"
expect "This copy of Exclave is not signed by its developer."

# An app signed with AOSP's public platform test key and installed over adb (ADR 0023).
public_key_apk=$(FIXTURE_KEY=aosp-platform "$ROOT/scripts/fixture-app/build.sh" | tail -1)
adb uninstall "$IMPOSTOR" >/dev/null 2>&1 || true
adb install -r "$public_key_apk" >/dev/null
start_audit || fail "the audit overview did not appear with the public-key fixture installed"
open_tab apps || fail "no apps destination with the public-key fixture installed"
tap_text "Datapavan test fixture" || fail "the public-key fixture is not listed"
within 15 fixture_page || fail "the public-key fixture's page did not open within 15 s"
open_sections
expect "Signed with a leaked or public system key"
expect "Its key is one of Android"

no_crash_since "$run_mark" "$DATAPAVAN" || fail "verify-audit.sh: $DATAPAVAN crashed during the check"
echo "ok: no crash"
echo "== audit verification passed"
