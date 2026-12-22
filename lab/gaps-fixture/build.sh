#!/usr/bin/env bash
# Builds the lab's gaps fixture (ADR 0048, decision 5) with the SDK's build tools only, as
# scripts/fixture-app/build.sh does, signed with a throwaway key made for each build. Output:
# build/gaps-fixture/gaps-fixture.apk under the repository root.
#
#   lab/gaps-fixture/build.sh [--lab-phone]
#
# Without --lab-phone the fixture stops on anything but an emulator before it reads anything. With it, another app is
# built, from phone/ alone (M6; ADR 0048's amendment of 2026-12-22), into build/gaps-fixture-lab-phone/: the same package and
# label, a manifest and sources of its own, no installee inside. It cannot read SMS, the call log or the clipboard, and asks for no contact or
# picture but the lab's; check-phone-build.py fails the build if it asks for another permission, calls a method that is not listed there, or puts
# its one question to a provider without the lab's own conditions. It waits for a person's tap; each phone and
# each visit needs the maintainer's consent.
#
# The build fails if the manifest, or the APK it makes, names the INTERNET permission: the fixture never
# uploads anything. scripts/check.sh checks the same.
#
# adb-trace (M3): the fixture carries the installee's APK as an asset (assets/gaps-installee.apk), which its own
# provider serves to the package installer in the user's way. So this script builds the installee first
# (lab/gaps-installee/build.sh), packs that APK, and leaves the same bytes beside the fixture's APK, as
# $OUT/gaps-installee.apk: the copy a run installs over adb in the shell's way, so that both ways install one APK
# signed by one key. The build fails if the packed asset and that copy differ.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
NAME=gaps-fixture
case "${1:-}" in
    "") ;;
    --lab-phone) NAME=gaps-fixture-lab-phone ;;
    *) echo "usage: $0 [--lab-phone]" >&2; exit 2 ;;
esac
OUT="$ROOT/build/$NAME"

MANIFEST="$HERE/AndroidManifest.xml"
SOURCES="$HERE/src"
if [ "$NAME" = gaps-fixture-lab-phone ]; then
    MANIFEST="$HERE/phone/AndroidManifest.xml"
    SOURCES="$HERE/phone/src"
fi
if grep -q 'android.permission.INTERNET' "$MANIFEST"; then
    echo "${MANIFEST#"$ROOT/"} names the INTERNET permission; the fixture must not hold it" >&2
    exit 1
fi
rm -rf "$OUT" && mkdir -p "$OUT/src" "$OUT/classes" "$OUT/dex" "$OUT/assets"
cp -r "$SOURCES/." "$OUT/src/"
ASSETS=()
if [ "$NAME" = gaps-fixture ]; then
    INSTALLEE_APK=$("$ROOT/lab/gaps-installee/build.sh" | tail -1)
    cp "$INSTALLEE_APK" "$OUT/assets/gaps-installee.apk"
    cp "$INSTALLEE_APK" "$OUT/gaps-installee.apk"
    ASSETS=(-A "$OUT/assets")
fi
javac --release 17 -XDsuppressNotes -cp "$PLATFORM" -d "$OUT/classes" $(find "$OUT/src" -name '*.java')
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
"$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$MANIFEST" "${ASSETS[@]}" \
    --min-sdk-version 29 --target-sdk-version 37 --version-code 1 --version-name lab -o "$OUT/unsigned.apk"
# Read whole: under pipefail, a grep -q that stops reading early would fail the pipe and hide a match.
if grep -q 'android.permission.INTERNET' <<<"$("$TOOLS/aapt2" dump permissions "$OUT/unsigned.apk")"; then
    echo "the fixture's APK holds the INTERNET permission" >&2
    exit 1
fi
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
"$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
# A throwaway key: the fixture is never distributed, and no build of it is published (ADR 0048, decision 1).
keytool -genkeypair -keystore "$OUT/lab.keystore" -storepass gapslab -keypass gapslab \
    -alias lab -keyalg EC -validity 1 -dname "CN=Datapavan lab gaps fixture" >/dev/null 2>&1
"$TOOLS/apksigner" sign 2>/dev/null --ks "$OUT/lab.keystore" --ks-pass pass:gapslab --out "$OUT/$NAME.apk" "$OUT/aligned.apk"
rm -f "$OUT/lab.keystore"
if [ "$NAME" = gaps-fixture-lab-phone ]; then
    "$TOOLS/aapt2" dump permissions "$OUT/$NAME.apk" >"$OUT/permissions.txt"
    "$TOOLS/dexdump" -d "$OUT/$NAME.apk" >"$OUT/code.txt"
    python3 -I "$HERE/check-phone-build.py" "$OUT/$NAME.apk" "$OUT/permissions.txt" "$OUT/code.txt" || { rm -f "$OUT/$NAME.apk"; exit 1; }
    echo "$OUT/$NAME.apk"
    exit 0
fi
# The installee the fixture carries is the copy beside it, byte for byte.
carried=$(unzip -p "$OUT/$NAME.apk" assets/gaps-installee.apk | sha256sum | cut -d' ' -f1)
beside=$(sha256sum "$OUT/gaps-installee.apk" | cut -d' ' -f1)
if [ "$carried" != "$beside" ]; then
    echo "the installee the fixture carries ($carried) is not the copy beside it ($beside)" >&2
    exit 1
fi
echo "$OUT/$NAME.apk"
