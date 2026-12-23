#!/usr/bin/env bash
# Builds the handover fixture (lab/handover/fixture/AndroidManifest.xml says what it is) with the SDK's build tools only, as
# lab/sensor-fixture/build.sh does, under three packages, renamed by aapt2 from one source. Each build is signed with a
# throwaway key made for it, and refuses to run anywhere but an emulator. Output, under the repository root:
#
#   lab/handover/fixture/build.sh
#
#   build/handover-fixture/handover-fixture-routed.apk    ...handoverfixture.routed    through a tool that is not there
#   build/handover-fixture/handover-fixture-straight.apk  ...handoverfixture.straight  in the tunnel, passed straight on
#   build/handover-fixture/handover-fixture-other.apk     ...handoverfixture.other     left out and taken back
#
# The build fails if the manifest asks for a permission beyond the fixture's list.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
OUT="${ROOT:?}/build/handover-fixture"
PACKAGE=org.visadahyu.lab.handoverfixture
# What the fixture may ask for, and nothing else.
ALLOWED="android.permission.ACCESS_NETWORK_STATE android.permission.INTERNET"

rm -rf "${ROOT:?}/build/handover-fixture"
mkdir -p "$OUT/classes" "$OUT/dex"
# shellcheck disable=SC2046
javac --release 17 -cp "$PLATFORM" -d "$OUT/classes" $(find "$HERE/src" -name '*.java')
# shellcheck disable=SC2046
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
# A throwaway key: the fixture is never distributed, and no build of it is published.
keytool -genkeypair -keystore "$OUT/lab.keystore" -storepass handoverlab -keypass handoverlab \
    -alias lab -keyalg EC -validity 1 -dname "CN=Datapavan lab handover fixture" >/dev/null 2>&1
for app in routed straight other; do
    apk=handover-fixture-$app.apk want=$PACKAGE.$app
    "$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$HERE/AndroidManifest.xml" --rename-manifest-package "$want" \
        --min-sdk-version 29 --target-sdk-version 35 --version-code 1 --version-name lab -o "$OUT/unsigned.apk"
    # Read whole: under pipefail, a grep -q that stops reading early would fail the pipe and hide a match.
    asked=$("$TOOLS/aapt2" dump permissions "$OUT/unsigned.apk" | sed -n "s/^uses-permission: name='\([^']*\)'.*/\1/p" | sort)
    extra=$(comm -23 <(printf '%s\n' "$asked") <(tr ' ' '\n' <<<"$ALLOWED" | sort))
    [ -z "$extra" ] || { echo "the handover fixture asks for a permission beyond its list: $extra" >&2; exit 1; }
    got=$("$TOOLS/aapt2" dump packagename "$OUT/unsigned.apk")
    [ "$got" = "$want" ] || { echo "the handover fixture '$app' is $got, not $want" >&2; exit 1; }
    (cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
    "$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
    "$TOOLS/apksigner" sign 2>/dev/null --v4-signing-enabled false --ks "$OUT/lab.keystore" --ks-pass pass:handoverlab \
        --out "$OUT/$apk" "$OUT/aligned.apk"
    echo "$OUT/$apk"
done
rm -f "${OUT:?}/unsigned.apk" "${OUT:?}/aligned.apk" "${OUT:?}/lab.keystore"
rm -rf "${OUT:?}/classes" "${OUT:?}/dex"
