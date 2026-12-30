#!/usr/bin/env bash
# Builds the app-state spike's two apps, .asker and .asked, from one source with the SDK's build tools only, as lab/opwatch-probe/build.sh does: no
# Gradle, platform APIs only, and a throwaway key made for each build. Output: build/app-state/app-state-asker.apk and app-state-asked.apk.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
OUT="$ROOT/build/app-state"

rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex"
javac --release 17 -XDsuppressNotes -cp "$PLATFORM" -d "$OUT/classes" "$HERE"/src/org/visadahyu/lab/appstate/*.java
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" "$OUT"/classes/org/visadahyu/lab/appstate/*.class
keytool -genkeypair -keystore "$OUT/lab.keystore" -storepass appstatelab -keypass appstatelab \
    -alias lab -keyalg EC -validity 1 -dname "CN=Datapavan lab app state" >/dev/null 2>&1
for role in asker asked; do
    # The instrumentation runs in the asker itself.
    sed "s/android:targetPackage=\"org.visadahyu.lab.appstate\"/android:targetPackage=\"org.visadahyu.lab.appstate.$role\"/" "$HERE/AndroidManifest.xml" >"$OUT/AndroidManifest.xml"
    "$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$OUT/AndroidManifest.xml" --rename-manifest-package "org.visadahyu.lab.appstate.$role" \
        --min-sdk-version 29 --target-sdk-version 37 --version-code 1 --version-name lab -o "$OUT/unsigned.apk"
    (cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
    "$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
    "$TOOLS/apksigner" sign 2>/dev/null --ks "$OUT/lab.keystore" --ks-pass pass:appstatelab --out "$OUT/app-state-$role.apk" "$OUT/aligned.apk"
    rm -f "$OUT/unsigned.apk" "$OUT/aligned.apk"
done
rm -f "$OUT/lab.keystore"
echo "$OUT/app-state-asker.apk"
echo "$OUT/app-state-asked.apk"
