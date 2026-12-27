#!/usr/bin/env bash
# Builds what lab/ops-watch/run.sh installs, with the SDK's build tools only (javac, d8, aapt2, apksigner), no Gradle:
#
#   lab/ops-watch/build.sh
#
#   build/ops-watch/ops-watch.apk                the watcher, an app with no permission at all (app/)
#   build/opwatch-probe-peer/...-peer.apk        the other app, whose special access changes (lab/opwatch-probe, --peer)
#   build/install-sources/store.apk              the app that opens an APK without being allowed to (lab/install-sources)
#
# The build fails if the watcher asks for a permission. Each APK is signed with a throwaway key made for the build.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
OUT="$ROOT/build/ops-watch"

rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex"
javac --release 17 -XDsuppressNotes -cp "$PLATFORM" -d "$OUT/classes" $(find "$HERE/app/src" -name '*.java')
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
"$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$HERE/app/AndroidManifest.xml" \
    --min-sdk-version 29 --target-sdk-version 37 --version-code 1 --version-name lab -o "$OUT/unsigned.apk"
asked=$("$TOOLS/aapt2" dump permissions "$OUT/unsigned.apk")
! grep -q 'uses-permission' <<<"$asked" || { echo "the watcher asks for a permission: $asked" >&2; exit 1; }
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
"$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
keytool -genkeypair -keystore "$OUT/lab.keystore" -storepass opswatchlab -keypass opswatchlab \
    -alias lab -keyalg EC -validity 1 -dname "CN=Datapavan lab ops watch" >/dev/null 2>&1
"$TOOLS/apksigner" sign 2>/dev/null --ks "$OUT/lab.keystore" --ks-pass pass:opswatchlab --out "$OUT/ops-watch.apk" "$OUT/aligned.apk"
rm -rf "$OUT/lab.keystore" "$OUT/unsigned.apk" "$OUT/aligned.apk" "$OUT/ops-watch.apk.idsig" "$OUT/classes" "$OUT/dex"
echo "$OUT/ops-watch.apk"
"$ROOT/lab/opwatch-probe/build.sh" --peer
"$ROOT/lab/install-sources/build.sh" | grep '/store\.apk$'
