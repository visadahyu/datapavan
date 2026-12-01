#!/usr/bin/env bash
# Builds M1's local-network probe (W9, the threat model's fixes) with the SDK's build tools only, like
# scripts/test-tool/build.sh, under the package named and targeting the API given:
#   scripts/local-probe/build.sh PACKAGE TARGET [split]
# Output: build/local-probe/PACKAGE.apk under the repository root, signed with a throwaway key.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
PACKAGE=$1
TARGET=$2
SPLIT=${3:-}
OUT="$ROOT/build/local-probe/$PACKAGE"

rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex"
javac --release 17 -cp "$PLATFORM" -d "$OUT/classes" $(find "$HERE/src" -name '*.java')
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
# With "split" the app does not ask for the permission itself, as one written before it existed: Android 17 gives an app
# targeting 36 or lower the permission as a split of INTERNET.
MANIFEST="$OUT/AndroidManifest.xml"
if [ "$SPLIT" = split ]; then
    grep -v 'android.permission.ACCESS_LOCAL_NETWORK' "$HERE/AndroidManifest.xml" >"$MANIFEST"
else
    cp "$HERE/AndroidManifest.xml" "$MANIFEST"
fi
"$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$MANIFEST" --rename-manifest-package "$PACKAGE" \
    --min-sdk-version 29 --target-sdk-version "$TARGET" --version-code 1 --version-name test -o "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
"$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
# A throwaway key: the probe is never distributed.
keytool -genkeypair -keystore "$OUT/probe.keystore" -storepass localprobe -keypass localprobe \
    -alias probe -keyalg EC -validity 1 -dname "CN=Datapavan local probe" >/dev/null 2>&1
"$TOOLS/apksigner" sign 2>/dev/null --ks "$OUT/probe.keystore" --ks-pass pass:localprobe --out "$ROOT/build/local-probe/$PACKAGE.apk" "$OUT/aligned.apk"
echo "$ROOT/build/local-probe/$PACKAGE.apk"
