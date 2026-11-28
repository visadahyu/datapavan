#!/usr/bin/env bash
# The identity unit's check on an emulator (ADR 0056): what Basic's audit says of the phone's identity, against what the
# identity lab's probe (scripts/identity-probe) reads apart from the app.
#
# 1. The probe's build lines give the system and vendor partitions' builds. The emulator's check is software, under a
#    root that vouches for nothing, so the hardware never says the boot is open, and the phone's page holds no card of
#    a system from another build, whatever they are (on Android 17's image the system partition names another
#    product, from the same build).
# 2. Developer options, set to 1, then 0, then deleted: the information card for 1 alone, its button opening Android's
#    Developer options; the setting as it was comes back at the end.
# 3. "About the phone's identity" on the phone's page opens the page, with its title and its six sections.
# 4. No line of the maker and model on the phone's page, since the first check is not confirmed; the probe's second
#    key fails with the keystore's code 8 (ERROR_ID_ATTESTATION_FAILURE), as the lab saw.
# 5. Where the keystore gives its numeric codes (Android 13 and later), the debug build's lab record (ADR 0040, its
#    switch on) runs the app's own second key on the unconfirmed check, for the record alone (the audit's M5): its
#    line says NotConfirmed with code 8 and that NotRun was kept, and no line of the app's log holds anything but the
#    record's own grammar, nor the package's name or the IDs the system sent, which Android 17's keystore echoes in its
#    message.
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
cleanup() {
    if [ "$DEVELOPER_BEFORE" = null ]; then
        adb shell settings delete global development_settings_enabled >/dev/null 2>&1 || true
    else
        adb shell settings put global development_settings_enabled "$DEVELOPER_BEFORE" >/dev/null 2>&1 || true
    fi
    [ -z "$LAB_ON" ] || adb shell run-as "$DATAPAVAN" rm -f files/attestation-lab >/dev/null 2>&1 || true
    adb uninstall "$PROBE" >/dev/null 2>&1 || true
    adb shell rm -f "$DUMP" >/dev/null 2>&1 || true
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

# The phone's page from its top to the identity button, its last item: every text on it, one per line.
PAGE_TEXTS=""
read_phone_page() {
    PAGE_TEXTS=""
    scroll_to_top
    for _ in $(seq 1 20); do
        dump_screen || fail "no screen dump of the phone's page"
        PAGE_TEXTS+=$(adb shell cat "$DUMP" | grep -o 'text="[^"]\+"' | sed 's/^text="//; s/"$//')$'\n'
        has_dumped_identity_button && return 0
        swipe_up
    done
    fail "the phone's page has no \"About the phone's identity\" after 20 half screens"
}
# Read whole, never with grep -q in a pipe, which under pipefail can fail the pipe by closing it early.
has_dumped_identity_button() { adb shell cat "$DUMP" | grep 'resource-id="identity-open"' >/dev/null; }
probe_done() { adb logcat -d -s "$PROBE_TAG:I" | grep ' done$' >/dev/null; }
lab_done() { adb logcat -d -s "$LAB_TAG:I" | grep ' end$' >/dev/null; }

# Fails when the phone's page, as read_phone_page read it, holds a text that starts with $1.
expect_absent() {
    if grep -q -F -x -e "$1" <<<"$PAGE_TEXTS" || grep -q "^$1" <<<"$PAGE_TEXTS"; then
        fail "\"$1\" is on the phone's page"
    fi
    echo "ok: no \"$1\""
}

phone_page() {
    start_audit || fail "the audit overview did not appear"
    open_tab phone || fail "no phone destination"
    read_phone_page
}

sdk=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
echo "== Identity verification on Android $(adb shell getprop ro.build.version.release | tr -d '\r') (API $sdk)"

# The probe, built with the SDK's tools alone and installed as the fixture of this check.
"$ROOT/scripts/identity-probe/build.sh" >/dev/null
adb uninstall "$PROBE" >/dev/null 2>&1 || true
adb install -r "$ROOT/build/identity-probe/identity-probe.apk" >/dev/null
adb logcat -c
adb shell am start -W -n "$PROBE/$PROBE.ProbeActivity" --es label verify-identity >/dev/null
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

# 4, the probe's half: its second key fails with code 8.
if [ "$sdk" -ge 31 ]; then
    grep -q '^key props generate failed .*\[numeric=8\]' <<<"$probe" ||
        fail "the probe's second key did not fail with code 8: $(grep '^key props' <<<"$probe" | head -2)"
    echo "ok: the probe's second key fails with code 8"
fi

# 2. Developer options: 1, then 0, then deleted.
adb shell settings put global development_settings_enabled 1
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
    adb logcat -c
    start_audit || fail "the audit overview did not appear with the lab record on"
    within 60 lab_done || fail "the lab record did not end in 60 s"
    record=$(adb logcat -d -s "$LAB_TAG:I" | sed -n "s/.*$LAB_TAG: //p" | tr -d '\r')
    ids=$(grep '^ids ' <<<"$record" || true)
    [[ $ids =~ ^ids\ outcome=NotConfirmed\ codes=(-?[0-9]+,)*8(,-?[0-9]+)*\ kept=NotRun$ ]] ||
        fail "the lab record's line of the second key is '${ids:-missing}', not NotConfirmed with code 8 and NotRun kept"
    echo "ok: $ids"
    strays=$(grep -v -E '^(check verdict=[A-Za-z_:() ]+ chain=[^ ]+ level=[^ ]+ certificates=[0-9]+|certificate [0-9]+/[0-9]+ part [0-9]+/[0-9]+ [A-Za-z0-9+/=]+|ids outcome=[A-Za-z]+ codes=[-0-9,]+ kept=[A-Za-z]+|end)$' <<<"$record" || true)
    [ -z "$strays" ] || fail "the lab record holds lines beside its grammar: $(head -3 <<<"$strays")"
    for sent in "$DATAPAVAN" "$(adb shell getprop ro.product.model | tr -d '\r')" "$(adb shell getprop ro.product.device | tr -d '\r')" \
        "Unable to attest" "CANNOT_ATTEST_IDS"; do
        [ -n "$sent" ] || continue
        ! grep -q -F -e "$sent" <<<"$record" || fail "the lab record holds \"$sent\""
    done
    echo "ok: the record holds no package name, no ID the system sent and no keystore message"
    adb shell run-as "$DATAPAVAN" rm -f files/attestation-lab
    LAB_ON=""
fi

echo "identity verification passed"
