#!/usr/bin/env bash
# Builds the real-apps lab's traffic fixture with the SDK's build tools only, like scripts/blocking-fixture/build.sh.
# Output, under the repository root: build/lab-fixture/lab-fixture.apk, signed with a throwaway key.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
OUT="$ROOT/build/lab-fixture"

rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex"
javac --release 17 -cp "$PLATFORM" -d "$OUT/classes" $(find "$HERE/src" -name '*.java')
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
"$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$HERE/AndroidManifest.xml" \
    --min-sdk-version 29 --target-sdk-version 35 --version-code 1 --version-name lab -o "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
"$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
# A throwaway key: the fixture is never distributed.
keytool -genkeypair -keystore "$OUT/fixture.keystore" -storepass fixture -keypass fixture \
    -alias fixture -keyalg EC -validity 1 -dname "CN=Datapavan lab fixture" >/dev/null 2>&1
"$TOOLS/apksigner" sign 2>/dev/null --ks "$OUT/fixture.keystore" --ks-pass pass:fixture \
    --out "$OUT/lab-fixture.apk" "$OUT/aligned.apk"
rm -f "$OUT/unsigned.apk" "$OUT/aligned.apk"
echo "$OUT/lab-fixture.apk"
