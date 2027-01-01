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
# reported as signed with a key that cannot be trusted (ADR 0023), and installed once more over adb with
# a store's name on Android's record, which must not be believed. Everything is undone afterwards.
#
# Android 10 lets no ordinary app read another app's app-ops (ADR 0059): there the fixture's install
# unknown apps and its VPN permission, which it holds, must be said to be unreadable on its page and
# its plain card, never absent, and the phone's page must say that some access cannot be read. On
# Android 11 and later every check stays as it was, and neither page may say that anything cannot be
# read.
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
STORE=org.fdroid.basic
STORE_PUT=""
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
    [ -z "$STORE_PUT" ] || adb uninstall "$STORE" >/dev/null 2>&1 || true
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
# The window with the focus, as "package/class", and whether it is one of Android's settings.
focused() { resumed_and_focused | sed -n 2p; }
settings_in_front() { case $(focused) in com.android.settings/*) ;; *) return 1 ;; esac; }

# Looks below the current position first, then once more from the top: on a tall screen an item can
# already be above the place where the previous one was found.
expect() {
    scroll_to "$1" || { scroll_to_top; scroll_to "$1"; } || fail "expected \"$1\" on screen"
    echo "ok: $1"
}

# Like expect, for a text that holds $1 anywhere, with the isolates around Android's labels dropped
# (screen_has_holding): a label read from the phone begins or ends these lines (ADR 0054), and
# scroll_to matches a text's start. Half a screen at a time from the top, as scroll_to goes.
expect_holding() {
    scroll_to_top
    for _ in $(seq 1 40); do
        screen_has_holding "$1" && { echo "ok: $1"; return 0; }
        drag_up
    done
    screen_has_holding "$1" || fail "expected a text holding \"$1\" on screen"
    echo "ok: $1"
}

# True when no text of the list holds $1, in any case, from the list's top to its end, the isolates
# around Android's labels dropped. Half a screen at a time, as scroll_to goes; the list ends where a
# drag leaves the dump as it was, which holds on these pages, whose rows are none of them taller than
# the screen (scroll_to's note). A dump that cannot be read is not taken as the text's absence.
nowhere_holding() {
    local screen previous=""
    scroll_to_top
    for _ in $(seq 1 40); do
        dump_screen || { echo "nowhere_holding: no dump of the screen" >&2; return 1; }
        # Read whole: under pipefail, a grep -q that stops reading early fails the pipe.
        screen=$(adb shell cat "$DUMP" 2>/dev/null | LC_ALL=C sed 's/\xe2\x81[\xa6-\xa9]//g') || return 1
        if grep -qi "text=\"[^\"]*$1" <<<"$screen"; then
            echo "nowhere_holding: \"$1\" is on screen" >&2
            return 1
        fi
        [ "$screen" = "$previous" ] && return 0
        previous=$screen
        drag_up
    done
    return 0
}

# Enables the fixture's accessibility service. While Android is still processing the fresh install,
# it can write its own list of enabled services back over the setting and drop the fixture (seen on
# CI's slower emulator). So the setting is written until Android reports the service as enabled in
# two checks two seconds apart.
enable_fixture_accessibility() {
    local streak=0
    for _ in $(seq 1 20); do
        if adb shell dumpsys accessibility | grep_whole -q "Enabled services:{.*$FIXTURE/"; then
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

# The fixture: a VPN app allowed to start a VPN, with an enabled accessibility service, microphone,
# camera and location, allowed to install apps, installed over adb rather than from a store, and with
# classes that match a tracker signature (Sentry) and a traffic-sharing SDK (Pawns, data/sdks).
fixture_apk=$("$ROOT/scripts/fixture-app/build.sh" | tail -1)
# Each build signs with a new throwaway key, so a fixture left behind would block the install.
adb uninstall "$FIXTURE" >/dev/null 2>&1 || true
adb install -r -g "$fixture_apk" >/dev/null
adb shell appops set "$FIXTURE" REQUEST_INSTALL_PACKAGES allow
# Its VPN permission, which Android 10 does not show Datapavan either (ADR 0059, point 6).
allow_vpn "$FIXTURE" || fail "Android did not take the VPN consent for the fixture"
# Android 10 refuses another app's app-ops to an ordinary app (ADR 0059); Android 11 and later show them.
ANDROID_10=""
if sdk_below 30; then ANDROID_10=1; fi

# A user-installed certificate authority needs root to place; Google APIs emulator images allow it.
if adb_as_root; then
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
if [ -n "$ANDROID_10" ]; then
    # The phone's item for the access Android refused to show (ADR 0059, point 4); its counts depend on
    # the image's apps, so none is matched.
    expect_holding "access cannot be read on this phone"
    expect_holding "not preinstalled"
else
    nowhere_holding "cannot be read" || fail "the phone's page says that some access cannot be read on Android 11 or later"
    echo "ok: nothing on the phone's page cannot be read"
fi
open_tab network || fail "no network destination"
expect "Data use"
expect "Show the last 7 days"
wait_for_tracker_scan || fail "the tracker scan did not finish"

open_tab apps || fail "no apps destination"
tap_text "Datapavan test fixture" || fail "the fixture app is not listed"
within 15 fixture_page || fail "the fixture's page did not open within 15 s"
scroll_to_top
expect "VPN app that can control the phone"
if [ -n "$ANDROID_10" ]; then
    # Its install unknown apps, which it holds, cannot be read: its plain card says so by Android's
    # label (ADR 0059, point 3).
    expect_holding "Cannot be read on this phone: Install unknown apps"
else
    expect "Can install other apps"
fi
expect "Microphone, camera or location"
# Installed over adb, which Android 14 and later record as run by the shell, a system app that may install others: still an
# unknown source, never "Installed by the phone's own software" (ADR 0050, decision 1).
expect "Not from a known app store"
# And from Android 14 on it says how: through Android's debugging, not "from its official website".
sdk_below 34 || expect "This app was installed through Android"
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
if [ -n "$ANDROID_10" ]; then
    # The Access section: install unknown apps beside Android's label, and the VPN permission allowed
    # above, which Android 10 does not show either, as one that may still be allowed (points 3 and 6).
    expect_holding "Install unknown apps: cannot be read on this phone"
    # Android's own page of it, opened from here: Android 10 tells that something changed there, and not what (ADR 0059, amended
    # 2026-12-27). First a visit in which nothing changes, of which nothing is said; then one in which it is turned off.
    for change in none deny; do
        tap_text "Install unknown apps" || fail "the fixture's page has no button to Android's page for installing unknown apps"
        # The fixture can control the phone, so the words of care stand before Android's page (ADR 0026, point 6).
        within 10 has_id care-continue || fail "the words of care did not come before Android's page for installing unknown apps"
        tap_id care-continue || fail "the words of care have no way on"
        within 15 settings_in_front || fail "Android's page for installing unknown apps did not open: $(focused)"
        [ "$change" = none ] || adb shell appops set "$FIXTURE" REQUEST_INSTALL_PACKAGES "$change" </dev/null
        sleep 1
        back_to "$DATAPAVAN/org.visadahyu.datapavan.MainActivity" 15 || fail "Back from Android's page did not return to the fixture's page"
        # The word on a change comes with the return, or not at all.
        sleep 3
        if [ "$change" = none ]; then
            ! screen_has "Android noted a change" || fail "a visit in which nothing changed is said to have changed something"
        else
            within 10 screen_has "Android noted a change while you were on its page" || fail "Android's word on the change is not said"
        fi
    done
    adb shell appops set "$FIXTURE" REQUEST_INSTALL_PACKAGES allow </dev/null
    echo "ok: a change on Android's own page is said after the return, and a visit without one is not"
    expect_holding "may still be allowed"
else
    nowhere_holding "cannot be read" || fail "the fixture's page says that some access cannot be read on Android 11 or later"
    echo "ok: nothing on the fixture's page cannot be read"
fi

# Google Play services on: no capability is marked. Turned off: the advertising-ID class is.
if adb shell pm list packages -e "$GMS" | tr -d '\r' | grep_whole -q "^package:$GMS\$"; then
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

# The same app installed over adb with a store's name on Android's record: the store is not believed (ADR 0050's lab rows,
# docs/spikes/2026-12-bh10-install-sources.md). The store is the fixture again, under F-Droid Basic's package name. From
# Android 14 on Android names the shell as the app that ran the install, and the page says so; before, it names none, and
# the page says that and gives no finding. The key's warning stands either way: F-Droid vouches for no system key.
if adb shell pm path "$STORE" >/dev/null 2>&1; then fail "$STORE is on this emulator already: this check puts a stand-in there"; fi
store_apk=$("$ROOT/scripts/fixture-app/build.sh" "$STORE" | tail -1)
adb uninstall "$FIXTURE" >/dev/null 2>&1 || true
STORE_PUT=1
adb install -r "$store_apk" >/dev/null
adb install -i "$STORE" "$public_key_apk" >/dev/null
adb shell am force-stop "$DATAPAVAN"
# Opened by its package: the stand-in store has the same name on the list.
start_w -n "$DATAPAVAN/org.visadahyu.datapavan.MainActivity" --es screen_for_tests "app:$FIXTURE" >/dev/null
within 60 fixture_page || fail "the fixture's page did not open with a store on its record"
scroll_to_top
if sdk_below 34; then
    expect_holding "Android does not say which app ran the install"
    # Android 13 names no app either, but the package's source, which an install over adb does not give as a store's: the finding rests on that (Refuted.BY_SOURCE).
    if sdk_below 33; then
        nowhere_holding "The installer on record did not install this app" || fail "a finding is given where Android names no app that ran the install"
    else
        expect "The installer on record did not install this app"
    fi
else
    expect "Installed through Android"
    expect "The installer on record did not install this app"
    expect_holding "but the install was run through Android"
fi
nowhere_holding "Installed from F-Droid" || fail "the page says that the store installed an app that was installed over adb"
expect "Signed with a leaked or public system key"

no_crash_since "$run_mark" "$DATAPAVAN" || fail "$(crash_said $? verify-audit.sh "$DATAPAVAN")"
echo "ok: no crash"
echo "== audit verification passed"
