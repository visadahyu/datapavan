#!/usr/bin/env bash
# Builds BH7's connection fixtures (lab/own-connection/fixture/AndroidManifest.xml says what they are) with the SDK's build
# tools only, as lab/sensor-fixture/build.sh does: the same code under one package for each role of check.py's table,
# renamed by aapt2, and with the manifests of fixture/push, fixture/pushes and fixture/reader. Each build is signed with a
# throwaway key made for it, and carries a throwaway certificate that the lab's server alone answers with.
#
#   lab/own-connection/fixture/build.sh [--lab-phone]
#
#   build/connection-fixture/connection-fixture-ROLE.apk   org.visadahyu.lab.connfixture.ROLE
#   build/connection-fixture/server.pem                    the server's key and certificate (server.py --pem)
#
# Without --lab-phone each refuses to run anywhere but an emulator. With it the builds go to
# build/connection-fixture-lab-phone/ and run on the lab's phone too (the A40), where run.sh names the phone by its serial.
#
# The build fails if a manifest asks for a permission beyond its list, or if the reader could reach the network.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
NAME=connection-fixture
case "${1:-}" in
    "") ;;
    --lab-phone) NAME=connection-fixture-lab-phone ;;
    *) echo "usage: $0 [--lab-phone]" >&2; exit 2 ;;
esac
OUT="${ROOT:?}/build/${NAME:?}"
PACKAGE=org.visadahyu.lab.connfixture
# What each manifest may ask for, and nothing else.
KEEPS="android.permission.FOREGROUND_SERVICE android.permission.FOREGROUND_SERVICE_DATA_SYNC android.permission.INTERNET android.permission.POST_NOTIFICATIONS android.permission.WAKE_LOCK"
PUSH="android.permission.INTERNET android.permission.WAKE_LOCK com.google.android.c2dm.permission.RECEIVE"
PUSHES="android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS com.amazon.device.messaging.permission.RECEIVE"
READER="android.permission.PACKAGE_USAGE_STATS android.permission.QUERY_ALL_PACKAGES"

rm -rf "${ROOT:?}/build/${NAME:?}"
mkdir -p "$OUT/src" "$OUT/classes" "$OUT/dex" "$OUT/assets"
openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 -nodes -days 60 -subj "/CN=Datapavan lab connection server" \
    -addext "subjectAltName=DNS:*.bh7.invalid" -keyout "$OUT/server.key" -out "$OUT/assets/lab.crt" 2>/dev/null
cat "$OUT/server.key" "$OUT/assets/lab.crt" >"$OUT/server.pem"
cp -r "$HERE/src/." "$OUT/src/"
if [ "$NAME" = connection-fixture-lab-phone ]; then
    flags="$OUT/src/org/visadahyu/lab/connfixture/ConnFlags.java"
    sed -i 's/static final boolean LAB_PHONE = false;/static final boolean LAB_PHONE = true;/' "$flags"
    grep -q 'LAB_PHONE = true' "$flags"
fi
# shellcheck disable=SC2046
javac --release 17 -cp "$PLATFORM" -d "$OUT/classes" $(find "$OUT/src" -name '*.java')
# shellcheck disable=SC2046
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
# A throwaway key: the fixture is never distributed, and no build of it is published.
keytool -genkeypair -keystore "$OUT/lab.keystore" -storepass connlab -keypass connlab \
    -alias lab -keyalg EC -validity 1 -dname "CN=Datapavan lab connection fixture" >/dev/null 2>&1

make() { # $1 the role, $2 its manifest, $3 what it may ask for
    local role=$1 manifest=$2 allowed=$3 apk=$OUT/$NAME-$1.apk want=$PACKAGE.$1 asked extra got rename=()
    [ "$manifest" != "$HERE/AndroidManifest.xml" ] || rename=(--rename-manifest-package "$want")
    "$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$manifest" "${rename[@]}" -A "$OUT/assets" \
        --min-sdk-version 29 --target-sdk-version 35 --version-code 1 --version-name lab -o "$OUT/unsigned.apk"
    # Read whole: under pipefail, a grep -q that stops reading early would fail the pipe and hide a match.
    asked=$("$TOOLS/aapt2" dump permissions "$OUT/unsigned.apk" | sed -n "s/^uses-permission: name='\([^']*\)'.*/\1/p" | sort)
    extra=$(comm -23 <(printf '%s\n' "$asked") <(tr ' ' '\n' <<<"$allowed" | sort))
    [ -z "$extra" ] || { echo "the connection fixture '$role' asks for a permission beyond its list: $extra" >&2; exit 1; }
    got=$("$TOOLS/aapt2" dump packagename "$OUT/unsigned.apk")
    [ "$got" = "$want" ] || { echo "the connection fixture '$role' is $got, not $want" >&2; exit 1; }
    (cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
    "$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
    "$TOOLS/apksigner" sign 2>/dev/null --v4-signing-enabled false --ks "$OUT/lab.keystore" --ks-pass pass:connlab \
        --out "$apk" "$OUT/aligned.apk"
    echo "$apk"
}
roles=$(python3 -I "$HERE/../check.py" --roles all 0 | cut -d' ' -f1)
for role in $roles; do
    case $role in
        push) make push "$HERE/push/AndroidManifest.xml" "$PUSH" ;;
        *) make "$role" "$HERE/AndroidManifest.xml" "$KEEPS" ;;
    esac
done
make pushes "$HERE/pushes/AndroidManifest.xml" "$PUSHES"
make reader "$HERE/reader/AndroidManifest.xml" "$READER"
rm -f "${OUT:?}/unsigned.apk" "${OUT:?}/aligned.apk" "${OUT:?}/lab.keystore" "${OUT:?}/server.key"
rm -rf "${OUT:?}/src" "${OUT:?}/classes" "${OUT:?}/dex" "${OUT:?}/assets"
