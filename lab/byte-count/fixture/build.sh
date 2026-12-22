#!/usr/bin/env bash
# Builds BH4's byte fixture (lab/byte-count/fixture/AndroidManifest.xml says what it is) with the SDK's build tools only,
# as lab/sensor-fixture/build.sh does, under three packages, renamed by aapt2 from one source. Each build is signed with
# a throwaway key made for it. Output, under the repository root:
#
#   lab/byte-count/fixture/build.sh [--lab-phone]
#
#   build/byte-fixture/byte-fixture-in.apk       org.visadahyu.lab.bytefixture          stays inside the tunnel
#   build/byte-fixture/byte-fixture-out.apk      org.visadahyu.lab.bytefixture.out      Advanced leaves it out
#   build/byte-fixture/byte-fixture-reader.apk   org.visadahyu.lab.bytefixture.reader   only reads Android's counts
#
# Without --lab-phone each refuses to run anywhere but an emulator. With it the builds go to build/byte-fixture-lab-phone/
# and run on the lab's phone too (the A40), where lab/byte-count/run.sh names the phone by its serial.
#
# The build fails if the manifest asks for a permission beyond the fixture's list.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
NAME=byte-fixture
case "${1:-}" in
    "") ;;
    --lab-phone) NAME=byte-fixture-lab-phone ;;
    *) echo "usage: $0 [--lab-phone]" >&2; exit 2 ;;
esac
OUT="${ROOT:?}/build/${NAME:?}"
PACKAGE=org.visadahyu.lab.bytefixture
# What the fixture may ask for, and nothing else.
ALLOWED="android.permission.ACCESS_NETWORK_STATE android.permission.INTERNET android.permission.PACKAGE_USAGE_STATS android.permission.QUERY_ALL_PACKAGES"

rm -rf "${ROOT:?}/build/${NAME:?}"
mkdir -p "$OUT/src" "$OUT/classes" "$OUT/dex"
cp -r "$HERE/src/." "$OUT/src/"
if [ "$NAME" = byte-fixture-lab-phone ]; then
    flags="$OUT/src/org/visadahyu/lab/bytefixture/ByteFlags.java"
    sed -i 's/static final boolean LAB_PHONE = false;/static final boolean LAB_PHONE = true;/' "$flags"
    grep -q 'LAB_PHONE = true' "$flags"
fi
# shellcheck disable=SC2046
javac --release 17 -cp "$PLATFORM" -d "$OUT/classes" $(find "$OUT/src" -name '*.java')
# shellcheck disable=SC2046
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
# A throwaway key: the fixture is never distributed, and no build of it is published.
keytool -genkeypair -keystore "$OUT/lab.keystore" -storepass bytelab -keypass bytelab \
    -alias lab -keyalg EC -validity 1 -dname "CN=Datapavan lab byte fixture" >/dev/null 2>&1
for app in in out reader; do
    apk=$NAME-$app.apk want=$PACKAGE rename=()
    [ "$app" = in ] || { want=$PACKAGE.$app; rename=(--rename-manifest-package "$want"); }
    "$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$HERE/AndroidManifest.xml" "${rename[@]}" \
        --min-sdk-version 29 --target-sdk-version 35 --version-code 1 --version-name lab -o "$OUT/unsigned.apk"
    # Read whole: under pipefail, a grep -q that stops reading early would fail the pipe and hide a match.
    asked=$("$TOOLS/aapt2" dump permissions "$OUT/unsigned.apk" | sed -n "s/^uses-permission: name='\([^']*\)'.*/\1/p" | sort)
    extra=$(comm -23 <(printf '%s\n' "$asked") <(tr ' ' '\n' <<<"$ALLOWED" | sort))
    [ -z "$extra" ] || { echo "the byte fixture asks for a permission beyond its list: $extra" >&2; exit 1; }
    got=$("$TOOLS/aapt2" dump packagename "$OUT/unsigned.apk")
    [ "$got" = "$want" ] || { echo "the byte fixture '$app' is $got, not $want" >&2; exit 1; }
    (cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
    "$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
    "$TOOLS/apksigner" sign 2>/dev/null --v4-signing-enabled false --ks "$OUT/lab.keystore" --ks-pass pass:bytelab \
        --out "$OUT/$apk" "$OUT/aligned.apk"
    echo "$OUT/$apk"
done
rm -f "${OUT:?}/unsigned.apk" "${OUT:?}/aligned.apk" "${OUT:?}/lab.keystore"
rm -rf "${OUT:?}/src" "${OUT:?}/classes" "${OUT:?}/dex"
