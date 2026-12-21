#!/usr/bin/env bash
# Builds BH2's sensor fixture (lab/sensor-fixture/AndroidManifest.xml says what it is) with the SDK's build tools only,
# as lab/gaps-fixture/build.sh does, twice: under its own package and, renamed by aapt2, as a second app, so that two
# apps of the project's can record at once. Each build is signed with a throwaway key made for it. Output, under the
# repository root:
#
#   lab/sensor-fixture/build.sh [--lab-phone]
#
#   build/sensor-fixture/sensor-fixture.apk          org.visadahyu.lab.sensorfixture
#   build/sensor-fixture/sensor-fixture-second.apk   org.visadahyu.lab.sensorfixture.second
#
# Without --lab-phone each app refuses to run anywhere but an emulator. With it the builds go to
# build/sensor-fixture-lab-phone/ and run on the lab's phone too (the A40), where lab/sensor-log/run.sh names the phone
# by its serial; the lab phone's rules apply (docs/spikes/2026-12-bh2-sensor-log.md, "The A40").
#
# The build fails if the manifest asks for a permission beyond the fixture's list, or if SensorTraffic.java, which makes
# the traffic of the communication cases, names a recording class: the traffic carries made-up bytes only.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
NAME=sensor-fixture
case "${1:-}" in
    "") ;;
    --lab-phone) NAME=sensor-fixture-lab-phone ;;
    *) echo "usage: $0 [--lab-phone]" >&2; exit 2 ;;
esac
OUT="$ROOT/build/$NAME"
PACKAGE=org.visadahyu.lab.sensorfixture
SECOND=org.visadahyu.lab.sensorfixture.second
# What the fixture may ask for, and nothing else.
ALLOWED="android.permission.ACCESS_LOCAL_NETWORK android.permission.CAMERA android.permission.FOREGROUND_SERVICE
android.permission.FOREGROUND_SERVICE_CAMERA android.permission.FOREGROUND_SERVICE_MICROPHONE android.permission.INTERNET
android.permission.MODIFY_AUDIO_SETTINGS android.permission.POST_NOTIFICATIONS android.permission.RECORD_AUDIO"

if grep -qE 'AudioRecord|MediaRecorder|SensorWork\.record' "$HERE/src/org/visadahyu/lab/sensorfixture/SensorTraffic.java"; then
    echo "SensorTraffic.java names a recording class: the traffic must carry made-up bytes only" >&2
    exit 1
fi
rm -rf "$OUT" && mkdir -p "$OUT/src" "$OUT/classes" "$OUT/dex"
cp -r "$HERE/src/." "$OUT/src/"
if [ "$NAME" = sensor-fixture-lab-phone ]; then
    sed -i 's/static final boolean LAB_PHONE = false;/static final boolean LAB_PHONE = true;/' \
        "$OUT/src/org/visadahyu/lab/sensorfixture/SensorFlags.java"
    grep -q 'LAB_PHONE = true' "$OUT/src/org/visadahyu/lab/sensorfixture/SensorFlags.java"
fi
javac --release 17 -XDsuppressNotes -cp "$PLATFORM" -d "$OUT/classes" $(find "$OUT/src" -name '*.java')
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
# A throwaway key: the fixture is never distributed, and no build of it is published.
keytool -genkeypair -keystore "$OUT/lab.keystore" -storepass sensorlab -keypass sensorlab \
    -alias lab -keyalg EC -validity 1 -dname "CN=Datapavan lab sensor fixture" >/dev/null 2>&1
for app in first second; do
    apk=$NAME.apk
    rename=()
    if [ "$app" = second ]; then
        apk=$NAME-second.apk
        rename=(--rename-manifest-package "$SECOND")
    fi
    "$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$HERE/AndroidManifest.xml" "${rename[@]}" \
        --min-sdk-version 29 --target-sdk-version 37 --version-code 1 --version-name lab -o "$OUT/unsigned.apk"
    # Read whole: under pipefail, a grep -q that stops reading early would fail the pipe and hide a match.
    asked=$("$TOOLS/aapt2" dump permissions "$OUT/unsigned.apk" | sed -n "s/^uses-permission: name='\([^']*\)'.*/\1/p" | sort)
    extra=$(comm -23 <(printf '%s\n' "$asked") <(tr ' ' '\n' <<<"$ALLOWED" | grep . | sort))
    [ -z "$extra" ] || { echo "the sensor fixture asks for a permission beyond its list: $extra" >&2; exit 1; }
    want=$PACKAGE
    [ "$app" = first ] || want=$SECOND
    got=$("$TOOLS/aapt2" dump packagename "$OUT/unsigned.apk")
    [ "$got" = "$want" ] || { echo "the $app sensor fixture is $got, not $want" >&2; exit 1; }
    (cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
    "$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
    "$TOOLS/apksigner" sign 2>/dev/null --ks "$OUT/lab.keystore" --ks-pass pass:sensorlab --out "$OUT/$apk" "$OUT/aligned.apk"
    rm -f "$OUT/unsigned.apk" "$OUT/aligned.apk" "$OUT/$apk.idsig"
done
rm -f "$OUT/lab.keystore"
rm -rf "$OUT/src" "$OUT/classes" "$OUT/dex"
echo "$OUT/$NAME.apk"
echo "$OUT/$NAME-second.apk"
