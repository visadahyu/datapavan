#!/usr/bin/env bash
# End-to-end check of the public record of releases on "Is this copy genuine?" (ADR 0062, decision 5), on an emulator, with
# Basic's debug build as scripts/smoke.sh left it there. Debug builds trust a made-up log whose keys are public
# (scripts/sigsum_ref.py --prove):
#
# - Android keeps an app's file byte for byte: on each version, base.apk on the emulator has the SHA-256 of the build's own
#   file. Everything the page says of a copy rests on it;
# - without a proof the page says so; a damaged file and another file's proof are refused in their own words, and change
#   nothing; this copy's proof makes "a sign", with the limits under it, and is still there after a restart;
# - the other edition, seen from outside, where Advanced's debug build is on the emulator too; else NOT RUN. This check puts
#   no app on the emulator.
#
# Not checked here: a copy with a part (a split) added under its own signing key, of which the page must confirm nothing.
# ReleaseProofsTest and InstalledFileTest hold the rule; no phone has shown it yet.
#
#   scripts/verify-proofs.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="$ROOT/android/app/build/outputs/apk/debug/app-debug.apk"
ADVANCED_APK="$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk"
PKG=org.visadahyu.datapavan
ADVANCED=org.visadahyu.datapavan.advanced
DOWNLOADS=/sdcard/Download
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

WORK=$(mktemp -d)
cleanup() {
    local name
    for name in own other stranger damaged; do
        adb shell rm -f "$DOWNLOADS/datapavan-test-$name.proof" </dev/null >/dev/null 2>&1 || true
    done
    adb shell run-as "$PKG" rm -rf no_backup/datapack </dev/null >/dev/null 2>&1 || true
    adb shell rm -f "$DUMP" </dev/null >/dev/null 2>&1 || true
    rm -rf "$WORK"
}
check_evidence_on cleanup
run_mark=$(log_mark)

fail() {
    check_failed "$*"
    echo "VERIFY FAILED: $*" >&2
    exit 1
}

expect() {
    scroll_to "$1" || fail "expected \"$1\" on the page"
    echo "ok: $1"
}

# The paths of the app $1 on the emulator, one per line; none where it is not there.
paths_of() { adb shell pm path "$1" </dev/null | tr -d '\r' | sed -n 's/^package://p'; }

# base.apk of $1 is the build's file $2, byte for byte, and its only one.
same_file() {
    local paths there wanted
    paths=$(paths_of "$1")
    [ "$(grep -c . <<<"$paths")" = 1 ] || fail "$1 has not one file: $paths"
    there=$(adb shell sha256sum "$paths" </dev/null | cut -d' ' -f1)
    wanted=$(sha256sum "$2" | cut -d' ' -f1)
    [ "$there" = "$wanted" ] || fail "the file of $1 on the emulator is $there, and the build's is $wanted"
    echo "ok: the file of $1 on the emulator is the build's, byte for byte"
}

open_own_copy() {
    start_audit || fail "the audit overview did not appear"
    tap_id settings || fail "no settings button"
    within 10 gone_id settings || fail "the settings did not open within 10 s"
    tap_text "Is this copy genuine?" || fail "no way to the page about this copy"
    within 10 screen_has "Is this copy genuine" || fail "the page about this copy did not open"
    expect "In the public record of releases"
}

# Picks the documents screen's item whose text is exactly $1: verify-datapack.sh's way, with its reason.
documents_tap_text() {
    local bounds
    if is_emulator && sdk_below 31 && ! sdk_below 30; then
        screen_has "$1" || return 1
        bounds=$(text_bounds "$1")
        [ -n "$bounds" ] || return 1
        set -- $bounds
        adb emu event mouse $((($1 + $3) / 2)) $((($2 + $4) / 2)) 0 1 >/dev/null &&
            adb emu event mouse $((($1 + $3) / 2)) $((($2 + $4) / 2)) 0 0 >/dev/null
    else
        tap_text "$1"
    fi
}

# Imports $1 from Downloads through Android's documents screen.
import_proof() {
    local tapped=""
    for _ in 1 2 3; do
        tap_text "Import a proof file" && tapped=1 && break
    done
    [ -n "$tapped" ] || fail "no way to import a proof"
    for _ in $(seq 1 10); do
        screen_has "Recent" || screen_has "Downloads" || screen_has "$1" && break
        sleep 1
    done
    if ! screen_has "$1"; then
        tap_desc "Show roots" || fail "the documents screen has no list of places"
        within 10 screen_has "Downloads" || fail "the documents screen's list of places showed no Downloads within 10 s"
        tap_text "Downloads" || fail "the documents screen shows no Downloads"
        within 10 screen_has "$1" || echo "  the documents screen did not show $1 within 10 s of opening Downloads"
    fi
    documents_tap_text "$1" || fail "the documents screen does not show $1"
    sleep 2
}

# What the page says of the app $1 without a proof, $2 from 0.3.0 on: before it, that it is not in the record.
without_proof() {
    local version
    version=$(adb shell dumpsys package "$1" </dev/null | tr -d '\r' | sed -n 's/^ *versionName=\([^ ]*\).*/\1/p' | head -1)
    [ -n "$version" ] || fail "Android gives $1 no version"
    if [ "$version" != 0.3.0 ] && [ "$(printf '%s\n' "$version" 0.3.0 | sort -V | head -1)" = "$version" ]; then
        echo "Versions before 0.3.0 are not in the record"
    else
        echo "$2"
    fi
}

echo "== The public record of releases on Android $(adb shell getprop ro.build.version.release </dev/null | tr -d '\r')"
adb shell run-as "$PKG" rm -rf no_backup/datapack </dev/null >/dev/null 2>&1 || true
same_file "$PKG" "$APK"

python3 -I "$ROOT/scripts/sigsum_ref.py" --prove "$APK" >"$WORK/datapavan-test-own.proof"
python3 -I "$ROOT/scripts/sigsum_ref.py" --prove "$ROOT/scripts/sigsum_ref.py" >"$WORK/datapavan-test-stranger.proof"
head -c 700 "$WORK/datapavan-test-own.proof" >"$WORK/datapavan-test-damaged.proof"
other=""
if [ -n "$(paths_of "$ADVANCED")" ]; then
    other=1
    same_file "$ADVANCED" "$ADVANCED_APK"
    python3 -I "$ROOT/scripts/sigsum_ref.py" --prove "$ADVANCED_APK" >"$WORK/datapavan-test-other.proof"
fi
for proof in "$WORK"/*.proof; do adb push "$proof" "$DOWNLOADS/" </dev/null >/dev/null; done

none=$(without_proof "$PKG" "No proof for this copy has come yet")
open_own_copy
expect "$none"
if [ -n "$other" ]; then
    expect "$(without_proof "$ADVANCED" "No proof for the Datapavan Advanced on this phone")"
else
    expect "Datapavan Advanced is not on this phone"
fi
import_proof datapavan-test-damaged.proof
expect "This is not a proof file, or it was changed on its way"
import_proof datapavan-test-stranger.proof
expect "This proof is for another file"
scroll_to_top
expect "$none"

import_proof datapavan-test-own.proof
expect "The proof fits a file on this phone"
scroll_to_top
expect "A sign that this copy is in the public record of releases"
# The made-up witnesses' times: 1798000000 and a minute later, of which the second completes the quorum.
screen_has "2 witnesses outside the project had seen it by .*2026-12-23" || fail "the page does not say who saw the entry, and by when"
expect "This does not say that the version is safe"
expect "This copy checks itself here"
if [ -n "$other" ]; then
    import_proof datapavan-test-other.proof
    scroll_to_top
    expect "The Datapavan Advanced on this phone is in the public record of releases"
fi

open_own_copy
expect "A sign that this copy is in the public record of releases"
echo "ok: the proof is kept over a restart"
if [ -n "$other" ]; then
    expect "The Datapavan Advanced on this phone is in the public record of releases"
else
    echo "NOT RUN: the other edition seen from outside: Advanced's debug build is not on the emulator"
fi

no_crash_since "$run_mark" || fail "$(crash_said $? verify-proofs.sh "$PKG")"
echo "ok: no crash"
echo "== the public record's check passed"
