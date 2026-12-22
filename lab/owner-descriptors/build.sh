#!/usr/bin/env bash
# Builds what lab/owner-descriptors/measure.py runs: Advanced's debug build, with the engine as it ships, whose dump takes
# `owner-flood` and says `owner-questions` (network/src/debug, OwnerFlood; network.owner).
#
#   lab/owner-descriptors/build.sh        makes build/owner-descriptors/advanced.apk
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
(cd "$ROOT/android" && ./gradlew --no-daemon -Pdatapavan.edition=advanced -Pdatapavan.rustRelease=true \
    --project-cache-dir .gradle-advanced :app:assembleDebug)
mkdir -p "$ROOT/build/owner-descriptors"
cp "$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk" "$ROOT/build/owner-descriptors/advanced.apk"
sha256sum "$ROOT/build/owner-descriptors/advanced.apk"
