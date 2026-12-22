#!/usr/bin/env bash
# Builds the VPN death sample (AndroidManifest.xml says what it is) with the Android SDK's build tools alone, signed with a
# throwaway key made for it. Output: build/vpn-death/vpn-death.apk, under the repository's root.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
OUT="${ROOT:?}/build/vpn-death"

rm -rf "${ROOT:?}/build/vpn-death"
mkdir -p "$OUT/classes" "$OUT/dex"
# shellcheck disable=SC2046
javac --release 17 -cp "$PLATFORM" -d "$OUT/classes" $(find "$HERE/src" -name '*.java')
# shellcheck disable=SC2046
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
keytool -genkeypair -keystore "$OUT/lab.keystore" -storepass vpndeath -keypass vpndeath -alias lab -keyalg EC \
    -validity 365 -dname "CN=VPN death sample" >/dev/null 2>&1
"$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$HERE/AndroidManifest.xml" --min-sdk-version 29 --target-sdk-version 36 \
    --version-code 1 --version-name 1 -o "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
"$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
"$TOOLS/apksigner" sign --v4-signing-enabled false --ks "$OUT/lab.keystore" --ks-pass pass:vpndeath --out "$OUT/vpn-death.apk" "$OUT/aligned.apk"
rm -rf "${OUT:?}/unsigned.apk" "${OUT:?}/aligned.apk" "${OUT:?}/lab.keystore" "${OUT:?}/classes" "${OUT:?}/dex"
echo "$OUT/vpn-death.apk"
