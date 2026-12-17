#!/usr/bin/env bash
# The identity unit's check on an emulator (ADR 0056): what Basic's audit says of the phone's identity, against what the
# identity lab's probe (scripts/identity-probe) reads apart from the app.
#
# 1. The probe's build lines give the system and vendor partitions' builds. The emulator's check is software, under a
#    root that vouches for nothing, so the hardware never says the boot is open, and the phone's page holds no card of
#    a system from another build, whatever they are (on Android 17's image the system partition names another
#    product, from the same build).
# 2. Developer options, set to 1, then 0, then deleted: the information card for 1 alone, its button opening Android's
#    Developer options; the setting as it was comes back at the end. It changes only while that page of Android's is
#    stopped: while the page is started, Settings watches the setting and, when it goes off, turns Developer options off
#    as its own switch does, USB debugging with them, and adb loses the emulator ("device offline").
# 3. "About the phone's identity" on the phone's page opens the page, with its title and its six sections.
# 4. No line of the maker and model on the phone's page, since the first check is not confirmed; the probe's second
#    key fails with the keystore's code 8 (ERROR_ID_ATTESTATION_FAILURE), as the lab saw.
# 5. Where the keystore gives its numeric codes (Android 13 and later), the debug build's lab record (ADR 0040, its
#    switch on) runs the app's own second key on the unconfirmed check, for the record alone (the audit's M5): its
#    line says NotConfirmed with code 8 and that NotRun was kept, and the record holds nothing but its own grammar.
#    Then the app's whole log for the run, every line of each of its processes under any tag (the framework's code
#    runs in the app's process), holds none of what Android 17's keystore echoes in its exception's message: the
#    names of its parameters (KeyParameter, ATTESTATION_ID_..., ATTESTATION_CHALLENGE, ATTESTATION_APPLICATION_ID),
#    CANNOT_ATTEST_IDS, "Unable to attest", an ID the system sent, as text or as the keystore's decimal bytes, or the
#    package's name as those bytes (as text, Android's loader and AndroidX's profile installer name it in the app's
#    own lines, with its APK's path: no sign of the echo, which carries it inside the attestation application ID's
#    bytes). The IDs sent are read as Android 14 and later sends them: ro.product.<id>_for_attestation, else
#    ro.product.vendor.<id>, else ro.product.<id> (the product's property is "name"). What Android's own processes
#    log of it (keystore2, the system) is printed as a note, not judged: it is out of the app's reach (ADR 0056).
#
# CI's emulator runs Android 15 (API 35), whose keystore message carries only the cause chain, so the echo itself is
# met only where this runs on Android 17, locally:
#
#   scripts/emulator-shards.sh --alone --avd dp-api37-16k audit:smoke.sh,verify-identity.sh
#
# Only for emulators: it changes a device setting. Run scripts/smoke.sh first, which installs the debug APK.
#
#   scripts/verify-identity.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DATAPAVAN=org.visadahyu.datapavan
PROBE=org.visadahyu.datapavan.identityprobe
PROBE_TAG=DatapavanIdentityProbe
LAB_TAG=DatapavanAttestationLab
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

if [ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" != "1" ] && [ "$(adb shell getprop ro.boot.qemu | tr -d '\r')" != "1" ]; then
    echo "verify-identity.sh changes a device setting and runs on emulators only" >&2
    exit 2
fi

# Developer options as they were: "null" when the setting was never written, as on a fresh emulator.
DEVELOPER_BEFORE=$(adb shell settings get global development_settings_enabled | tr -d '\r')
LAB_ON=""
# Whether the check had Settings bring its Developer options page in line with the setting (settings_in_line), which the
# cleanup then does again once the setting is as it was.
SETTINGS_ALIGNED=""
# The activity that answers Developer options' intent first, its class in full.
developer_page() {
    local list
    list=$(adb shell cmd package query-activities -a android.settings.APPLICATION_DEVELOPMENT_SETTINGS </dev/null |
        tr -d '\r') || return 1
    awk '/name=/ { sub(/.*name=/, ""); print; exit }' <<<"$list"
}
developer_page_is() { [ "$(developer_page)" = "$1" ]; }
# Android 10's and 11's Settings answers Developer options' intent with its page of them only once one of its own pages
# resumed after the setting turned on, which brings that page's component in line with the setting; before, a page that
# says Developer options are not available answers and closes at once (DevelopmentSettingsDisabledActivity), and the
# card's button opened nothing (2026-12-09, seen on dp-api29; dp-api30 answers so too). A user turns them on inside
# Settings, on its "About phone", and the page answers there; the setting written by adb alone leaves Settings behind.
# So where that page still answers after the setting changed, Settings' "About phone" is opened, as the user's way
# passes it, until Settings' answer is the one the setting calls for ($1), and Settings is then stopped, before
# Developer options are opened by the card.
settings_in_line() {
    start_w -a android.settings.DEVICE_INFO_SETTINGS >/dev/null
    within 10 developer_page_is "$1"
    local in_line=$?
    adb shell am force-stop com.android.settings </dev/null
    return $in_line
}
DISABLED_PAGE=com.android.settings.development.DevelopmentSettingsDisabledActivity
# The check's dumps of the phone's page and of the card's button, kept on this computer, which a failure keeps
# (adb-ui.sh's keep_evidence): when the device no longer answers adb, its own last dump cannot be read.
SCREENS=$(mktemp -d)
CHECK_DUMPS=$SCREENS
cleanup() {
    # Settings ends first, so that no page of Developer options left started by a failure turns USB debugging off with
    # the setting below (2. in the header).
    adb shell am force-stop com.android.settings >/dev/null 2>&1 || true
    if [ "$DEVELOPER_BEFORE" = null ]; then
        adb shell settings delete global development_settings_enabled >/dev/null 2>&1 || true
    else
        adb shell settings put global development_settings_enabled "$DEVELOPER_BEFORE" >/dev/null 2>&1 || true
    fi
    if [ -n "$SETTINGS_ALIGNED" ]; then
        start_w -a android.settings.DEVICE_INFO_SETTINGS >/dev/null 2>&1 || true
        sleep 2
        adb shell am force-stop com.android.settings >/dev/null 2>&1 || true
    fi
    [ -z "$LAB_ON" ] || adb shell run-as "$DATAPAVAN" rm -f files/attestation-lab >/dev/null 2>&1 || true
    adb uninstall "$PROBE" >/dev/null 2>&1 || true
    adb shell rm -f "$DUMP" >/dev/null 2>&1 || true
    rm -rf "$SCREENS"
}
check_evidence_on cleanup

fail() {
    check_failed "$*"
    echo "VERIFY FAILED: $*" >&2
    if adb shell uiautomator dump "$DUMP" >&2; then
        echo "On screen:" >&2
        adb shell cat "$DUMP" | grep -o 'text="[^"]\+"' | head -40 >&2 || true
    fi
    exit 1
}

expect() {
    scroll_to "$1" || { scroll_to_top; scroll_to "$1"; } || fail "expected \"$1\" on screen"
    echo "ok: $1"
}

# The phone's page from its top to the identity button, its last item: every text on it, one per line. Each dump is
# kept in $SCREENS, as phone-<reading>-<half screen>.xml.
PAGE_TEXTS=""
PAGE_READINGS=0
read_phone_page() {
    local n=0 screen
    PAGE_TEXTS=""
    PAGE_READINGS=$((PAGE_READINGS + 1))
    scroll_to_top
    for _ in $(seq 1 20); do
        dump_screen || fail "no screen dump of the phone's page"
        n=$((n + 1))
        screen="$SCREENS/phone-$PAGE_READINGS-$n.xml"
        adb shell cat "$DUMP" >"$screen" || fail "the phone's page's dump could not be read"
        PAGE_TEXTS+=$(grep -o 'text="[^"]\+"' "$screen" | sed 's/^text="//; s/"$//')$'\n'
        grep 'resource-id="identity-open"' "$screen" >/dev/null && return 0
        swipe_up
    done
    fail "the phone's page has no \"About the phone's identity\" after 20 half screens"
}
probe_done() { adb logcat -d -s "$PROBE_TAG:I" | grep ' done$' >/dev/null; }
lab_done() { adb logcat -d -s "$LAB_TAG:I" | grep ' end$' >/dev/null; }

# True when the activity $1, "package/class" with the class in full, is stopped or gone: the activity manager's history
# holds it only as stopped or being destroyed. Read whole: under pipefail, a grep -q that stops reading early fails the
# pipe.
activity_stopped() {
    local pkg=${1%%/*} class=${1#*/} activities
    case $class in "$pkg".*) class=${class#"$pkg"} ;; esac
    activities=$(adb shell dumpsys activity activities | tr -d '\r') || return 1
    [ -n "$activities" ] || return 1
    awk -v want=" $pkg/$class " '
        /\* Hist +#[0-9]+: ActivityRecord\{/ { mine = index($0, want) > 0; next }
        mine && $1 ~ /^state=/ {
            if ($1 != "state=STOPPED" && $1 != "state=DESTROYING" && $1 != "state=DESTROYED") started = 1
            mine = 0
        }
        END { exit started }' <<<"$activities"
}

# Fails when the phone's page, as read_phone_page read it, holds a text that starts with $1.
expect_absent() {
    if grep -q -F -x -e "$1" <<<"$PAGE_TEXTS" || grep -q "^$1" <<<"$PAGE_TEXTS"; then
        fail "\"$1\" is on the phone's page"
    fi
    echo "ok: no \"$1\""
}

# The ID $1 (brand, device, name, manufacturer, model) as the system sends it for attestation: from Android 14,
# ro.product.$1_for_attestation, else ro.product.vendor.$1; else, and before Android 14, ro.product.$1.
sent_id() {
    local value=""
    if [ "$sdk" -ge 34 ]; then
        value=$(adb shell getprop "ro.product.$1_for_attestation" | tr -d '\r')
        [ -n "$value" ] || value=$(adb shell getprop "ro.product.vendor.$1" | tr -d '\r')
    fi
    [ -n "$value" ] || value=$(adb shell getprop "ro.product.$1" | tr -d '\r')
    printf '%s' "$value"
}

# $1 as the keystore's message writes a byte string: its bytes in decimal, joined by ", " (Blob([115, 100, 107])).
as_blob() { printf '%s' "$1" | od -An -tu1 -v | tr -s ' \n' ' ' | sed 's/^ //; s/ $//; s/ /, /g'; }

phone_page() {
    start_audit || fail "the audit overview did not appear"
    open_tab phone || fail "no phone destination"
    read_phone_page
}

sdk=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
echo "== Identity verification on Android $(adb shell getprop ro.build.version.release | tr -d '\r') (API $sdk)"

# The device's time before the probe's install: a crash of the app from here on fails the check.
run_mark=$(log_mark)
# The probe, built with the SDK's tools alone and installed as the fixture of this check.
"$ROOT/scripts/identity-probe/build.sh" >/dev/null
adb uninstall "$PROBE" >/dev/null 2>&1 || true
adb install -r "$ROOT/build/identity-probe/identity-probe.apk" >/dev/null
clear_log
start_w -n "$PROBE/$PROBE.ProbeActivity" --es label verify-identity >/dev/null
within 60 probe_done || fail "the probe did not finish in 60 s"
probe=$(adb logcat -d -s "$PROBE_TAG:I" | sed -n "s/.*$PROBE_TAG: //p" | tr -d '\r')

# 1. The partitions' builds as the probe reads them, and no card of another build.
build_of() {
    local fingerprint
    fingerprint=$(sed -n "s/^build partition name=$1 .* fingerprint=//p" <<<"$probe" | head -1)
    awk -F: 'NF == 3 { n = split($2, b, "/"); if (n == 3) print b[2] "/" b[3] }' <<<"$fingerprint"
}
system_build=$(build_of system)
vendor_build=$(build_of vendor)
[ -n "$system_build" ] && [ -n "$vendor_build" ] || fail "the probe read no system or vendor build (system '$system_build', vendor '$vendor_build')"
echo "ok: the probe reads system $system_build and vendor $vendor_build"
[ "${system_build#*/}" = "${vendor_build#*/}" ] || echo "note: the system's incremental is not the vendor's on this image"

# 4, the probe's half: its second key fails with code 8. Android 12 has the second key (setDevicePropertiesAttestationIncluded,
# API 31) but gives apps no numeric code (KeyStoreException.getNumericErrorCode, API 33): there the key must fail in the
# keystore for KeyMint's CANNOT_ATTEST_IDS, as the probe's message names it ([km=CANNOT_ATTEST_IDS]) or else the
# keystore's own line since the check began ("ErrorCode(-66)", KeyMint's number for it), never for any other keystore
# error; and the code says NOT RUN (dp-api31, 2026-12-15, BH1 unit 3; its review's minor 9).
if [ "$sdk" -ge 33 ]; then
    grep -q '^key props generate failed .*\[numeric=8\]' <<<"$probe" ||
        fail "the probe's second key did not fail with code 8: $(grep '^key props' <<<"$probe" | head -2)"
    echo "ok: the probe's second key fails with code 8"
elif [ "$sdk" -ge 31 ]; then
    grep -q '^key props generate failed .*KeyStoreException' <<<"$probe" ||
        fail "the probe's second key did not fail in the keystore: $(grep '^key props' <<<"$probe" | head -2)"
    keystore_log=$(adb logcat -d -T "$run_mark" -s keystore2 </dev/null 2>/dev/null | tr -d '\r' || true)
    if grep -q '^key props generate failed .*\[km=CANNOT_ATTEST_IDS\]' <<<"$probe"; then
        echo "ok: the probe's second key fails in the keystore, its message naming CANNOT_ATTEST_IDS"
    elif grep -q 'ErrorCode(-66)' <<<"$keystore_log"; then
        echo "ok: the probe's second key fails in the keystore, whose own line names KeyMint's CANNOT_ATTEST_IDS (-66)"
    else
        fail "the probe's second key failed in the keystore, and neither its message nor the keystore's lines name CANNOT_ATTEST_IDS: $(grep '^key props' <<<"$probe" | head -2); $(grep -E 'ErrorCode|Error::' <<<"$keystore_log" | sort -u | head -3 | tr '\n' ' ')"
    fi
    echo "NOT RUN on API level $sdk: its code 8, which the keystore gives apps from Android 13 (API 33)"
fi

# 2. Developer options: 1, then 0, then deleted.
adb shell settings put global development_settings_enabled 1
if [ "$(developer_page)" = "$DISABLED_PAGE" ]; then
    SETTINGS_ALIGNED=1
    settings_in_line 'com.android.settings.Settings$DevelopmentSettingsDashboardActivity' ||
        fail "Settings' About phone did not bring its Developer options page in line with the setting at 1: $(developer_page)"
    echo "  note: Settings answered Developer options' intent with $DISABLED_PAGE until its About phone was opened"
fi
phone_page
grep -q -x 'Developer options are on' <<<"$PAGE_TEXTS" || fail "no \"Developer options are on\" with the setting at 1"
echo "ok: Developer options are on"
expect_absent "The system comes from another build than the vendor part"
expect_absent "The secure hardware confirms"
expect_absent "The secure hardware could not confirm"
expect_absent "Confirming the maker and model"
# Its button, the third text of its card (title, body, button), opens Android's Developer options.
scroll_to "Developer options are on" || fail "the card of developer options went from the screen"
dump_screen || fail "no screen dump of the card"
dumped=$(adb shell cat "$DUMP")
printf '%s\n' "$dumped" >"$SCREENS/developer-card.xml"
button=$(grep -o 'text="[^"]*"[^>]*bounds="[^"]*"' <<<"$dumped" | awk '
    /^text="Developer options are on"/ { found = 1 }
    found { n++ }
    found && n == 3 { print }')
bounds=$(grep -o 'bounds="[^"]*"' <<<"$button" | grep -o '[0-9]\+' | tr '\n' ' ')
[ -n "$bounds" ] || fail "the card of developer options has no button on screen"
set -- $bounds
adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
opened=""
for _ in $(seq 1 10); do
    # The resumed activity, the first of the two lines; read whole, since head would close the pipe early.
    opened=$(resumed_and_focused) || opened=""
    opened=${opened%%$'\n'*}
    case $opened in com.android.settings/*Development* | com.android.settings/*SubSettings*) break ;; esac
    sleep 1
done
case $opened in
    com.android.settings/*Development* | com.android.settings/*SubSettings*) echo "ok: its button opens $opened" ;;
    *) fail "the card's button opened ${opened:-nothing}, not Android's Developer options" ;;
esac
back_to "$DATAPAVAN/$DATAPAVAN.MainActivity" || fail "Back did not return to Datapavan from Developer options"
# The page left by Back stops only once Datapavan's screen has settled, seconds later under load (3.6 s on an idle
# emulator back to its launcher): the setting changes after that (2. in the header; the audit shard, 2026-11-28, where
# the next start of the audit found the emulator offline).
within 30 activity_stopped "$opened" || fail "Android's Developer options page did not stop within 30 s of Back"

adb shell settings put global development_settings_enabled 0
phone_page
expect_absent "Developer options are on"
adb shell settings delete global development_settings_enabled >/dev/null
phone_page
expect_absent "Developer options are on"

# 3. The identity page, from the phone's page.
tap_id identity-open || fail "no \"About the phone's identity\" on the phone's page"
within 10 has_id identity-page || fail "the identity page did not open"
for section in "The IMEI" "What Datapavan can see" "What Datapavan cannot see" "What you can check" "Bringing back the maker" \
    "Datapavan keeps none of this and sends nothing."; do
    expect "$section"
done
scroll_to_top
expect "The phone"
adb shell input keyevent KEYCODE_BACK

# 5. The lab record of the app's own second key (M5): only names and numbers.
if [ "$sdk" -ge 33 ]; then
    LAB_ON=1
    adb shell run-as "$DATAPAVAN" touch files/attestation-lab
    # The log from here on, so that the processes the activity manager starts from here on are this run's alone: main
    # cleared, and every buffer read from this time (the crash buffer is never cleared: adb-ui.sh's clear_log).
    lab_mark=$(log_mark)
    clear_log
    start_audit || fail "the audit overview did not appear with the lab record on"
    within 60 lab_done || fail "the lab record did not end in 60 s"
    record=$(adb logcat -d -s "$LAB_TAG:I" | sed -n "s/.*$LAB_TAG: //p" | tr -d '\r')
    ids=$(grep '^ids ' <<<"$record" || true)
    [[ $ids =~ ^ids\ outcome=NotConfirmed\ codes=(-?[0-9]+,)*8(,-?[0-9]+)*\ kept=NotRun$ ]] ||
        fail "the lab record's line of the second key is '${ids:-missing}', not NotConfirmed with code 8 and NotRun kept"
    echo "ok: $ids"
    strays=$(grep -v -E '^(check verdict=[A-Za-z_:() ]+ chain=[^ ]+ level=[^ ]+ certificates=[0-9]+|certificate [0-9]+/[0-9]+ part [0-9]+/[0-9]+ [A-Za-z0-9+/=]+|ids outcome=[A-Za-z]+ codes=[-0-9,]+ kept=[A-Za-z]+|end)$' <<<"$record" || true)
    [ -z "$strays" ] || fail "the lab record holds lines beside its grammar: $(head -3 <<<"$strays")"
    # The app's processes in this run: those alive now, and those the activity manager started since the log was
    # marked (the parsers' isolated process ends after its work).
    pids=$( {
        adb shell ps -A -o PID,NAME | tr -d '\r' | awk -v p="$DATAPAVAN" '$2 == p || index($2, p ":") == 1 { print $1 }'
        adb logcat -d -b main,system,events -T "$lab_mark" | tr -d '\r' |
            sed -n -E "s/.*Start proc ([0-9]+):$DATAPAVAN([:\/].*)?$/\1/p; s/.*am_proc_start: \[[0-9]+,([0-9]+),[0-9]+,$DATAPAVAN(:[^,]*)?,.*/\1/p"
    } | sort -u)
    [ -n "$pids" ] || fail "no process of the app found for the run"
    whole=$(adb logcat -d -b main,system,crash -v threadtime -T "$lab_mark" | tr -d '\r')
    app_log=$(awk -v pids=" $(tr '\n' ' ' <<<"$pids")" 'index(pids, " " $3 " ") > 0' <<<"$whole")
    echo "ok: the app's whole log for the run: $(wc -l <<<"$app_log") lines of processes $(tr '\n' ' ' <<<"$pids")"
    markers=(KeyParameter ATTESTATION_ID_ ATTESTATION_CHALLENGE ATTESTATION_APPLICATION_ID CANNOT_ATTEST_IDS "Unable to attest")
    for marker in "${markers[@]}"; do
        ! grep -q -F -e "$marker" <<<"$app_log" || fail "the app's log holds \"$marker\": $(grep -F -e "$marker" <<<"$app_log" | head -1 | cut -c1-200)"
    done
    for id in brand device name manufacturer model; do
        value=$(sent_id "$id")
        [ -n "$value" ] || continue
        for form in "$value" "$(as_blob "$value")"; do
            ! grep -q -F -e "$form" <<<"$app_log" || fail "the app's log holds the $id sent, \"$form\": $(grep -F -e "$form" <<<"$app_log" | head -1 | cut -c1-200)"
        done
    done
    form=$(as_blob "$DATAPAVAN")
    ! grep -q -F -e "$form" <<<"$app_log" || fail "the app's log holds its package as the keystore's bytes: $(grep -F -e "$form" <<<"$app_log" | head -1 | cut -c1-200)"
    echo "ok: the record and the app's whole log hold no package name, no ID the system sent and no keystore message"
    # What Android's own processes logged of the second key, as a note: out of the app's reach (ADR 0056).
    android=$(awk -v pids=" $(tr '\n' ' ' <<<"$pids")" 'index(pids, " " $3 " ") == 0' <<<"$whole" |
        grep -F -e KeyParameter -e ATTESTATION_ -e CANNOT_ATTEST_IDS || true)
    if [ -n "$android" ]; then
        holds=""
        ! grep -q -F CANNOT_ATTEST_IDS <<<"$android" || holds+=", the code CANNOT_ATTEST_IDS"
        ! grep -q -F -e KeyParameter -e ATTESTATION_ID_ <<<"$android" || holds+=", the parameters' names"
        for id in brand device name manufacturer model; do
            value=$(sent_id "$id")
            [ -z "$value" ] || ! grep -q -F -e "$value" -e "$(as_blob "$value")" <<<"$android" || holds+=", the $id sent"
        done
        ! grep -q -F -e "$(as_blob "$DATAPAVAN")" -e "$DATAPAVAN" <<<"$android" || holds+=", the package"
        echo "note: Android's own log holds, in $(wc -l <<<"$android") lines under $(awk '{ tag = $6; sub(/:$/, "", tag); print tag }' <<<"$android" | sort -u | tr '\n' ' ' | sed 's/ $//'): ${holds#, }"
    else
        echo "note: Android's own log holds nothing of the second key"
    fi
    adb shell run-as "$DATAPAVAN" rm -f files/attestation-lab
    LAB_ON=""
fi

no_crash_since "$run_mark" "$DATAPAVAN" || fail "$(crash_said $? verify-identity.sh "$DATAPAVAN")"
echo "ok: no crash"
echo "identity verification passed"
