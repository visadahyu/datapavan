#!/usr/bin/env bash
# Builds the recording fixture of W9's threat model's fixes (M8) with the SDK's build tools only, like
# scripts/panic-fixture/build.sh. Output, under the repository root: build/recording-fixture/recording-fixture.apk, signed
# with a key made here for this build and thrown away with it: the fixture is never distributed.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
OUT="$ROOT/build/recording-fixture"

rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex"
javac --release 17 -cp "$PLATFORM" -d "$OUT/classes" $(find "$HERE/src" -name '*.java')
"$TOOLS/d8" --min-api 34 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
keytool -genkeypair -keystore "$OUT/fixture.keystore" -storepass fixture -keypass fixture \
    -alias fixture -keyalg EC -validity 1 -dname "CN=Datapavan recording fixture" >/dev/null 2>&1
"$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$HERE/AndroidManifest.xml" \
    --min-sdk-version 34 --target-sdk-version 35 --version-code 1 --version-name test -o "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
"$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
"$TOOLS/apksigner" sign 2>/dev/null --ks "$OUT/fixture.keystore" --ks-pass pass:fixture \
    --out "$OUT/recording-fixture.apk" "$OUT/aligned.apk"
rm -f "$OUT/unsigned.apk" "$OUT/aligned.apk"
echo "$OUT/recording-fixture.apk"
