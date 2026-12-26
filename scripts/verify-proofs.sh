#!/usr/bin/env bash
# End-to-end check of the public record of releases on "Is this copy genuine?" (ADR 0062, decision 5), on an emulator, with
# Basic's debug build as scripts/smoke.sh left it there. Debug builds trust a made-up log whose keys are public
# (scripts/sigsum_ref.py --prove):
#
# - Android keeps an app's file byte for byte: on each version, base.apk on the emulator has the SHA-256 of the build's own
#   file. Everything the page says of a copy rests on it;
# - without a proof the page says so; a damaged file and another file's proof are refused in their own words, and change
#   nothing; this copy's proof makes "a sign", with the limits under it, and is still there after a restart;
# - the other edition, seen from outside: Advanced's debug build is put beside Basic while the page is open behind Android's
#   documents screen, and the page says so as it comes back;
# - a part (a split) added to a copy under the copy's own signing key: its main file stays as it was and its proof still
#   fits, and the page confirms nothing of it. Whoever holds a signing key can do this to an installed app, and the part's
#   code then runs in it. The build's debug key is not where CI runs this, so the copy is Basic's debug build signed again
#   here with a key made for this run and thrown away; the part holds no code and no resource.
#
# Emulator only: it takes Basic off with its data, twice, and leaves the build's own there as smoke.sh does; Advanced is off
# after it.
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

is_emulator || {
    echo "verify-proofs.sh runs on an emulator only: it takes Datapavan Basic off with its data" >&2
    exit 2
}

WORK=$(mktemp -d)
proofs_away() {
    local name
    for name in own other stranger damaged again; do
        adb shell rm -f "$DOWNLOADS/datapavan-test-$name.proof" </dev/null >/dev/null 2>&1 || true
    done
}
cleanup() {
    proofs_away
    adb uninstall "$ADVANCED" </dev/null >/dev/null 2>&1 || true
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

# A text under the page's part tagged $1 holds $2. What is said of this copy (record-own) and of the other edition
# (record-other) is read apart, since the same sentence can stand under both. The page keeps what it said until its files are
# read again, after an import or a return to it: so each place is read for some seconds before the page is moved on.
said_under() {
    local texts=""
    scroll_to_id_from_top "$1" || fail "the page has no part $1"
    for _ in 1 2 3; do
        for _ in 1 2 3 4; do
            texts=$(texts_under "$1") || texts=""
            if grep -qF -- "$2" <<<"$texts"; then
                echo "ok: $1: $2"
                return 0
            fi
            sleep 1
        done
        drag_up
    done
    fail "under $1 the page does not say \"$2\": $(tr '\n' '|' <<<"$texts")"
}

# The paths of the app $1 on the emulator, one per line; none where it is not there.
paths_of() { adb shell pm path "$1" </dev/null | tr -d '\r' | sed -n 's/^package://p'; }

# base.apk of $1 is the file $2 of this computer, byte for byte, and one of $3 files (1 where not said).
same_file() {
    local paths base there wanted
    paths=$(paths_of "$1")
    [ "$(grep -c . <<<"$paths")" = "${3:-1}" ] || fail "$1 has not ${3:-1} file(s): $paths"
    base=$(grep '/base\.apk$' <<<"$paths") || fail "$1 has no base.apk: $paths"
    there=$(adb shell sha256sum "$base" </dev/null | cut -d' ' -f1)
    wanted=$(sha256sum "$2" | cut -d' ' -f1)
    [ "$there" = "$wanted" ] || fail "the main file of $1 on the emulator is $there, and this computer's is $wanted"
    echo "ok: the main file of $1 on the emulator is this computer's, byte for byte, and one of ${3:-1}"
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

# Basic's debug build signed again with a key made here ($WORK/again.apk), and a part for it under the same key
# ($WORK/part.apk): a manifest that names a split, no code, no resource. The key's certificate says "Android Debug", as
# every debug key's does, by which a debug build takes the copy for a test build, whose proofs count in it alone; under
# another name the page would stop at the key, before it comes to the parts.
make_copy_and_part() {
    local sdk tools version
    sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}
    tools=$(find "$sdk/build-tools" -maxdepth 1 -mindepth 1 -type d | sort -V | tail -1)
    keytool -genkeypair -keystore "$WORK/again.jks" -storepass throwaway -keypass throwaway -alias throwaway \
        -keyalg RSA -keysize 2048 -validity 1 -dname "C=US, O=Android, CN=Android Debug" >/dev/null 2>&1
    "$tools/apksigner" sign --ks "$WORK/again.jks" --ks-pass pass:throwaway --out "$WORK/again.apk" "$APK" 2>/dev/null
    version=$("$tools/aapt2" dump badging "$WORK/again.apk" | sed -n "s/^package: .*versionCode='\([0-9]*\)'.*/\1/p")
    [ -n "$version" ] || fail "aapt2 reads no version code from the copy"
    cat >"$WORK/AndroidManifest.xml" <<MANIFEST
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$PKG" split="part">
    <application android:hasCode="false" />
</manifest>
MANIFEST
    "$tools/aapt2" link -I "$sdk/platforms/android-37.0/android.jar" --manifest "$WORK/AndroidManifest.xml" \
        --min-sdk-version 29 --version-code "$version" -o "$WORK/part-unsigned.apk"
    "$tools/zipalign" -f 4 "$WORK/part-unsigned.apk" "$WORK/part-aligned.apk"
    "$tools/apksigner" sign --ks "$WORK/again.jks" --ks-pass pass:throwaway --out "$WORK/part.apk" "$WORK/part-aligned.apk" 2>/dev/null
}

# Basic taken off with its data, and the APK $1 put there, ADR 0047's question answered as smoke.sh answers it.
basic_from() {
    adb uninstall "$PKG" </dev/null >/dev/null || fail "Android did not take $PKG off"
    adb install "$1" </dev/null >/dev/null || fail "Android did not install $(basename "$1")"
    profile_off "$PKG"
}

echo "== The public record of releases on Android $(adb shell getprop ro.build.version.release </dev/null | tr -d '\r')"
adb shell run-as "$PKG" rm -rf no_backup/datapack </dev/null >/dev/null 2>&1 || true
same_file "$PKG" "$APK"
[ -f "$ADVANCED_APK" ] || fail "no debug build of Advanced at $ADVANCED_APK"
adb uninstall "$ADVANCED" </dev/null >/dev/null 2>&1 || true

python3 -I "$ROOT/scripts/sigsum_ref.py" --prove "$APK" >"$WORK/datapavan-test-own.proof"
python3 -I "$ROOT/scripts/sigsum_ref.py" --prove "$ADVANCED_APK" >"$WORK/datapavan-test-other.proof"
python3 -I "$ROOT/scripts/sigsum_ref.py" --prove "$ROOT/scripts/sigsum_ref.py" >"$WORK/datapavan-test-stranger.proof"
head -c 700 "$WORK/datapavan-test-own.proof" >"$WORK/datapavan-test-damaged.proof"
for proof in "$WORK"/*.proof; do adb push "$proof" "$DOWNLOADS/" </dev/null >/dev/null; done

none=$(without_proof "$PKG" "No proof for this copy has come yet")
open_own_copy
said_under record-own "$none"
said_under record-other "Datapavan Advanced is not on this phone"
# The page itself sends its reader away, to a proof or to the other edition, so it is read again at each return: the other
# edition is put there while Android's documents screen stands in front of the page, and Back comes to the same page.
tap_text "Import a proof file" || fail "no way to import a proof"
within 10 gone_id record || fail "Android's documents screen did not open over the page"
adb install -r "$ADVANCED_APK" </dev/null >/dev/null || fail "Android did not install Advanced's debug build"
for _ in 1 2 3; do
    adb shell input keyevent KEYCODE_BACK </dev/null
    within 5 has_id record && break
done
has_id record || fail "Back from Android's documents screen did not return to the page about this copy"
same_file "$ADVANCED" "$ADVANCED_APK"
said_under record-other "$(without_proof "$ADVANCED" "No proof for the Datapavan Advanced on this phone")"
echo "ok: the page came back with the other edition that was put there meanwhile"
import_proof datapavan-test-damaged.proof
expect "This is not a proof file, or it was changed on its way"
import_proof datapavan-test-stranger.proof
expect "This proof is for another file"
said_under record-own "$none"

import_proof datapavan-test-own.proof
expect "The proof fits a file on this phone"
said_under record-own "A sign that this copy is in the public record of releases"
# The made-up witnesses' times: 1798000000 and a minute later, of which the second completes the quorum. The day stands
# between marks of direction, so it is looked for by itself.
said_under record-own "2 witnesses outside the project had seen it by"
said_under record-own "2026-12-23"
said_under record-own "This does not say that the version is safe"
said_under record-own "This copy checks itself here"
import_proof datapavan-test-other.proof
said_under record-other "The Datapavan Advanced on this phone is in the public record of releases"
said_under record-own "A sign that this copy is in the public record of releases"

open_own_copy
said_under record-own "A sign that this copy is in the public record of releases"
said_under record-other "The Datapavan Advanced on this phone is in the public record of releases"
echo "ok: both proofs are kept over a restart"

echo "== a part added to a copy under the copy's own signing key"
proofs_away
adb uninstall "$ADVANCED" </dev/null >/dev/null || fail "Android did not take Advanced off"
make_copy_and_part
python3 -I "$ROOT/scripts/sigsum_ref.py" --prove "$WORK/again.apk" >"$WORK/datapavan-test-again.proof"
adb push "$WORK/datapavan-test-again.proof" "$DOWNLOADS/" </dev/null >/dev/null
basic_from "$WORK/again.apk"
same_file "$PKG" "$WORK/again.apk"
open_own_copy
said_under record-own "$none"
said_under record-other "Datapavan Advanced is not on this phone"
# First without the part, so that what the page says next comes of the part alone.
import_proof datapavan-test-again.proof
expect "The proof fits a file on this phone"
said_under record-own "A sign that this copy is in the public record of releases"
adb install-multiple -r -p "$PKG" "$WORK/part.apk" </dev/null >/dev/null || fail "Android did not add the part to $PKG"
same_file "$PKG" "$WORK/again.apk" 2
open_own_copy
said_under record-own "This copy has more parts than its main file"
grep -qF "A sign that" <<<"$(texts_under record-own)" && fail "the page confirms a copy that has a part, by the proof of its main file"
echo "ok: with a part added, the same main file and the same proof confirm nothing"
basic_from "$APK"
same_file "$PKG" "$APK"

no_crash_since "$run_mark" || fail "$(crash_said $? verify-proofs.sh "$PKG")"
echo "ok: no crash"
echo "== the public record's check passed"
