#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Builds the shapes lab's sender (lab/shapes-app/AndroidManifest.xml says what it is) with the SDK's build tools only, as
# lab/gaps-probe/build.sh does: javac, d8, aapt2, apksigner, no Gradle, nothing fetched, and a throwaway key made for each
# build. Output: build/shapes-app/shapes-app.apk under the repository root.
#
# The build fails if the APK asks for a permission beyond INTERNET, the two a foreground service of the kind dataSync needs, and WAKE_LOCK,
# or if its code names what could record, wait on a name, or keep a file.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
OUT="$ROOT/build/shapes-app"
ALLOWED="android.permission.FOREGROUND_SERVICE
android.permission.FOREGROUND_SERVICE_DATA_SYNC
android.permission.INTERNET
android.permission.WAKE_LOCK"

if grep -rnE 'AudioRecord|MediaRecorder|getByName|getAllByName|FileOutputStream|openFileOutput|SharedPreferences' "$HERE/src"; then
    echo "the sender's code names what it must not use" >&2
    exit 1
fi
rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex"
javac --release 17 -XDsuppressNotes -cp "$PLATFORM" -d "$OUT/classes" $(find "$HERE/src" -name '*.java')
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
"$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$HERE/AndroidManifest.xml" \
    --min-sdk-version 29 --target-sdk-version 36 --version-code 1 --version-name lab -o "$OUT/unsigned.apk"
# Read whole: under pipefail, a grep -q that stops reading early would fail the pipe and hide a match.
asked=$("$TOOLS/aapt2" dump permissions "$OUT/unsigned.apk" | sed -n "s/^uses-permission: name='\([^']*\)'.*/\1/p" | LC_ALL=C sort)
[ "$asked" = "$ALLOWED" ] || { printf 'the sender asks for other permissions than its four:\n%s\n' "$asked" >&2; exit 1; }
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
"$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
# A throwaway key: the sender is never distributed, and no build of it is published.
keytool -genkeypair -keystore "$OUT/lab.keystore" -storepass shapeslab -keypass shapeslab \
    -alias lab -keyalg EC -validity 1 -dname "CN=Datapavan lab shapes sender" >/dev/null 2>&1
"$TOOLS/apksigner" sign 2>/dev/null --ks "$OUT/lab.keystore" --ks-pass pass:shapeslab --out "$OUT/shapes-app.apk" "$OUT/aligned.apk"
rm -rf "$OUT/lab.keystore" "$OUT/unsigned.apk" "$OUT/aligned.apk" "$OUT/shapes-app.apk.idsig" "$OUT/classes" "$OUT/dex"
echo "$OUT/shapes-app.apk"
