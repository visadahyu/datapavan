#!/usr/bin/env bash
# Builds the lab's installee (M3, ADR 0048's adb-trace) with the SDK's build tools only (javac, d8, aapt2, apksigner),
# as lab/gaps-probe/build.sh does: no Gradle, platform APIs only, and a throwaway key made for each build. Output:
# build/gaps-installee/gaps-installee.apk under the repository root.
#
#   lab/gaps-installee/build.sh
#
# lab/gaps-fixture/build.sh runs this script first and carries its APK as an asset, and leaves the same bytes beside
# the fixture's APK (build/gaps-fixture/gaps-installee.apk): a run installs that copy over adb, so that both ways
# install one APK, signed by one key. A later build of this script alone makes another key, and so another APK.
#
# The build fails if the manifest, or the APK it makes, names the INTERNET permission: the installee only reads its
# own install. scripts/check.sh checks the same.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
NAME=gaps-installee
[ $# -eq 0 ] || { echo "usage: $0" >&2; exit 2; }
OUT="$ROOT/build/$NAME"

if grep -q 'android.permission.INTERNET' "$HERE/AndroidManifest.xml"; then
    echo "lab/gaps-installee/AndroidManifest.xml names the INTERNET permission; the installee must not hold it" >&2
    exit 1
fi
rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex"
javac --release 17 -XDsuppressNotes -cp "$PLATFORM" -d "$OUT/classes" $(find "$HERE/src" -name '*.java')
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
"$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$HERE/AndroidManifest.xml" \
    --min-sdk-version 29 --target-sdk-version 37 --version-code 1 --version-name lab -o "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
"$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
# Read whole: under pipefail, a grep -q that stops reading early would fail the pipe and hide a match.
if grep -q 'android.permission.INTERNET' <<<"$("$TOOLS/aapt2" dump permissions "$OUT/aligned.apk")"; then
    echo "the installee's APK names the INTERNET permission" >&2
    exit 1
fi
# A throwaway key: the installee is never distributed, and no build of it is published (ADR 0048, decision 1).
keytool -genkeypair -keystore "$OUT/lab.keystore" -storepass gapslab -keypass gapslab \
    -alias lab -keyalg EC -validity 1 -dname "CN=Datapavan lab gaps installee" >/dev/null 2>&1
"$TOOLS/apksigner" sign 2>/dev/null --ks "$OUT/lab.keystore" --ks-pass pass:gapslab --out "$OUT/$NAME.apk" "$OUT/aligned.apk"
rm -f "$OUT/lab.keystore"
echo "$OUT/$NAME.apk"
