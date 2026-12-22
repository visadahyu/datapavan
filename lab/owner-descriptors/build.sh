#!/usr/bin/env bash
# Builds what lab/owner-descriptors/measure.py runs: Advanced's debug build, with the engine as it ships, whose dump takes
# `owner-flood` and says `owner-questions` (network/src/debug, OwnerFlood; network.owner), and the held power key
# (HoldPower.java).
#
#   lab/owner-descriptors/build.sh        makes build/owner-descriptors/advanced.apk and hold-power.jar
#   lab/owner-descriptors/build.sh key    makes hold-power.jar alone, with the SDK's tools
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
OUT="$ROOT/build/owner-descriptors"
mkdir -p "$OUT"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
javac -nowarn --release 8 -Xlint:-options -cp "$SDK/platforms/android-37.0/android.jar" -d "$WORK" "$HERE/HoldPower.java"
"$SDK/build-tools/37.0.0/d8" --min-api 29 --lib "$SDK/platforms/android-37.0/android.jar" --output "$OUT/hold-power.jar" \
    "$WORK/HoldPower.class"
[ "${1:-}" != key ] || exit 0
(cd "$ROOT/android" && ./gradlew --no-daemon -Pdatapavan.edition=advanced -Pdatapavan.rustRelease=true \
    --project-cache-dir .gradle-advanced :app:assembleDebug)
cp "$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk" "$OUT/advanced.apk"
sha256sum "$OUT"/*
