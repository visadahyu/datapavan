#!/usr/bin/env bash
# Builds the lab's reference observer (ADR 0048; M1's pre-registration) with the SDK's build tools only (javac,
# d8, aapt2, apksigner), as lab/gaps-probe/build.sh does: no Gradle, platform APIs only, nothing of Datapavan
# Advanced's code, and a throwaway key made for each build. Output: build/gaps-observer/gaps-observer.apk under the
# repository root.
#
#   lab/gaps-observer/build.sh [--peer]
#
# --peer builds the same code as a second VPN app, org.visadahyu.lab.gapsobserver.peer, labelled "Gaps observer B
# (lab)", into build/gaps-observer-peer/ (M2, ADR 0048's one-vpn): two VPNs of the lab's own take the slot from each
# other. The code gives the peer its own session name, tunnel addresses, DNS address and MTU by its package
# (ObserverService.Tunnel); the first build's stay as they were.
#
# The build fails if the manifest, or the APK it makes, names the INTERNET permission: the observer forwards
# nothing and opens no socket. scripts/check.sh checks the same.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
NAME=gaps-observer
case "${1:-}" in
    "") [ $# -eq 0 ] || { echo "usage: $0 [--peer]" >&2; exit 2; } ;;
    --peer) [ $# -eq 1 ] || { echo "usage: $0 [--peer]" >&2; exit 2; }; NAME=gaps-observer-peer ;;
    *) echo "usage: $0 [--peer]" >&2; exit 2 ;;
esac
OUT="$ROOT/build/$NAME"

if grep -q 'android.permission.INTERNET' "$HERE/AndroidManifest.xml"; then
    echo "lab/gaps-observer/AndroidManifest.xml names the INTERNET permission; the observer must not hold it" >&2
    exit 1
fi
rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex"
if [ "$NAME" = gaps-observer-peer ]; then
    sed 's/android:label="Gaps observer (lab)"/android:label="Gaps observer B (lab)"/' "$HERE/AndroidManifest.xml" >"$OUT/AndroidManifest.xml"
    grep -q 'android:label="Gaps observer B (lab)"' "$OUT/AndroidManifest.xml" || { echo "the peer's label was not set" >&2; exit 1; }
    RENAME=(--rename-manifest-package org.visadahyu.lab.gapsobserver.peer)
else
    cp "$HERE/AndroidManifest.xml" "$OUT/AndroidManifest.xml"
    RENAME=()
fi
javac --release 17 -XDsuppressNotes -cp "$PLATFORM" -d "$OUT/classes" $(find "$HERE/src" -name '*.java')
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
"$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$OUT/AndroidManifest.xml" \
    --min-sdk-version 29 --target-sdk-version 37 --version-code 1 --version-name lab "${RENAME[@]}" -o "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
"$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
if "$TOOLS/aapt2" dump permissions "$OUT/aligned.apk" | grep -q 'android.permission.INTERNET'; then
    echo "the observer's APK names the INTERNET permission" >&2
    exit 1
fi
# A throwaway key: the observer is never distributed, and no build of it is published (ADR 0048, decision 1).
keytool -genkeypair -keystore "$OUT/lab.keystore" -storepass gapslab -keypass gapslab \
    -alias lab -keyalg EC -validity 1 -dname "CN=Datapavan lab gaps observer" >/dev/null 2>&1
"$TOOLS/apksigner" sign 2>/dev/null --ks "$OUT/lab.keystore" --ks-pass pass:gapslab --out "$OUT/$NAME.apk" "$OUT/aligned.apk"
rm -f "$OUT/lab.keystore"
echo "$OUT/$NAME.apk"
