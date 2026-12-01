#!/usr/bin/env bash
# Builds C1's port stranger (W9, the threat model's fixes) with the SDK's build tools only, like scripts/test-tool/build.sh.
# Output: build/port-stranger/port-stranger.apk under the repository root, signed with a throwaway key.
# It targets API 33, so that its foreground service needs no declared type.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
OUT="$ROOT/build/port-stranger"

rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex"
javac --release 17 -cp "$PLATFORM" -d "$OUT/classes" $(find "$HERE/src" -name '*.java')
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
"$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$HERE/AndroidManifest.xml" \
    --min-sdk-version 29 --target-sdk-version 33 --version-code 1 --version-name test -o "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
"$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
# A throwaway key: the stranger is never distributed.
keytool -genkeypair -keystore "$OUT/stranger.keystore" -storepass stranger -keypass stranger \
    -alias stranger -keyalg EC -validity 1 -dname "CN=Datapavan port stranger" >/dev/null 2>&1
"$TOOLS/apksigner" sign 2>/dev/null --ks "$OUT/stranger.keystore" --ks-pass pass:stranger --out "$OUT/port-stranger.apk" "$OUT/aligned.apk"
echo "$OUT/port-stranger.apk"
