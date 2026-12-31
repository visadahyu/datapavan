#!/usr/bin/env bash
# Builds the app that nobody opens with the SDK's build tools only, like scripts/panic-fixture/build.sh. Output, under the repository root:
# build/new-app/new-app-1.apk and new-app-2.apk, its update, signed with one throwaway key that is made here and never distributed.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
OUT="$ROOT/build/new-app"

rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex"
javac --release 17 -cp "$PLATFORM" -d "$OUT/classes" $(find "$HERE/src" -name '*.java')
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
keytool -genkeypair -keystore "$OUT/key.keystore" -storepass fixture -keypass fixture -alias fixture -keyalg EC -validity 1 -dname "CN=Datapavan new app" >/dev/null 2>&1
for version in 1 2; do
    "$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$HERE/AndroidManifest.xml" --min-sdk-version 29 --target-sdk-version 35 \
        --version-code "$version" --version-name "test$version" -o "$OUT/unsigned.apk"
    (cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
    "$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
    "$TOOLS/apksigner" sign 2>/dev/null --ks "$OUT/key.keystore" --ks-pass pass:fixture --out "$OUT/new-app-$version.apk" "$OUT/aligned.apk"
    rm -f "$OUT/unsigned.apk" "$OUT/aligned.apk"
done
echo "$OUT/new-app-1.apk"
