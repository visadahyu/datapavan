#!/usr/bin/env bash
# Builds what BH3's spike of Android's record of use runs (lab/sensor-log/run.sh --ops): Advanced's debug build twice,
# the second with its version code raised by one (raise-version.init.gradle) for the case of an update, and the sensor
# fixtures. The engine is the optimised one, as the lab's runs take it; no trace, since the spike reads no traffic.
#
#   lab/sensor-log/build-ops.sh [--no-update]     --no-update: without the second build, for run.sh --record
#
#   build/ops-spike/advanced.apk          Advanced's debug build
#   build/ops-spike/advanced-update.apk   the same, one version code later, by the same key
#   build/sensor-fixture/*.apk            the two fixtures (lab/sensor-fixture/build.sh)
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
TOOLS="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}/build-tools/37.0.0"
OUT="$ROOT/build/ops-spike"
BUILT="$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk"

advanced() { # the APK to make, then further arguments of Gradle's
    local apk=$1
    shift
    (cd "$ROOT/android" && ./gradlew --no-daemon -Pdatapavan.edition=advanced -Pdatapavan.rustRelease=true \
        --project-cache-dir .gradle-advanced "$@" :app:assembleDebug)
    cp "$BUILT" "$OUT/$apk"
}
code_of() { "$TOOLS/aapt2" dump badging "$1" | sed -n "s/^package: .* versionCode='\([0-9]*\)'.*/\1/p"; }
signer_of() { "$TOOLS/apksigner" verify --print-certs "$1" | sed -n 's/^.*certificate SHA-256 digest: //p' | sort -u; }

rm -rf "$OUT" && mkdir -p "$OUT"
advanced advanced.apk
if [ "${1:-}" = --no-update ]; then
    "$ROOT/lab/sensor-fixture/build.sh"
    sha256sum "$OUT"/*.apk
    exit 0
fi
advanced advanced-update.apk --init-script "$HERE/raise-version.init.gradle"
first=$(code_of "$OUT/advanced.apk") second=$(code_of "$OUT/advanced-update.apk")
[ -n "$first" ] && [ "$second" = "$((first + 1))" ] || { echo "the update's version code is '$second', the first's '$first'" >&2; exit 1; }
[ -n "$(signer_of "$OUT/advanced.apk")" ] && [ "$(signer_of "$OUT/advanced.apk")" = "$(signer_of "$OUT/advanced-update.apk")" ] ||
    { echo "the two builds are not signed by one key: the second would be no update of the first" >&2; exit 1; }
# The run needs the permission declared in both (app/src/grant/AndroidManifest.xml).
for apk in "$OUT"/advanced*.apk; do
    asked=$("$TOOLS/aapt2" dump permissions "$apk")
    grep -q "uses-permission: name='android.permission.GET_APP_OPS_STATS'" <<<"$asked" || { echo "$apk does not declare GET_APP_OPS_STATS" >&2; exit 1; }
done
"$ROOT/lab/sensor-fixture/build.sh"
sha256sum "$OUT"/*.apk
