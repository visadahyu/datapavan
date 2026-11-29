#!/usr/bin/env bash
# Builds W9 part 1's PanicKit fixture with the SDK's build tools only, like scripts/blocking-fixture/build.sh. Output,
# under the repository root: build/panic-fixture/panic-fixture-a.apk (the trigger app the check connects),
# panic-fixture-b.apk (a stranger), and panic-fixture-a-impostor.apk (the same package as .a, signed with a second
# throwaway key). Each key is made here for this build and thrown away with it: the fixture is never distributed.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
OUT="$ROOT/build/panic-fixture"

rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex"
javac --release 17 -cp "$PLATFORM" -d "$OUT/classes" $(find "$HERE/src" -name '*.java')
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
for key in fixture impostor; do
    keytool -genkeypair -keystore "$OUT/$key.keystore" -storepass fixture -keypass fixture \
        -alias fixture -keyalg EC -validity 1 -dname "CN=Datapavan panic $key" >/dev/null 2>&1
done
# The package, the key, and the APK's name.
for build in "a fixture a" "b fixture b" "a impostor a-impostor"; do
    read -r role key name <<<"$build"
    "$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$HERE/AndroidManifest.xml" \
        --rename-manifest-package "org.visadahyu.datapavan.panicfixture.$role" \
        --min-sdk-version 29 --target-sdk-version 35 --version-code 1 --version-name test -o "$OUT/unsigned.apk"
    (cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
    "$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
    "$TOOLS/apksigner" sign 2>/dev/null --ks "$OUT/$key.keystore" --ks-pass pass:fixture \
        --out "$OUT/panic-fixture-$name.apk" "$OUT/aligned.apk"
    rm -f "$OUT/unsigned.apk" "$OUT/aligned.apk"
done
echo "$OUT/panic-fixture-a.apk"
