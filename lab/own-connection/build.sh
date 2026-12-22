#!/usr/bin/env bash
# Builds what BH7's spike runs (lab/own-connection/run.sh): Advanced's debug build with the optimised engine and the lab's
# burst trace, which only a debug build can carry (android/network/build.gradle.kts), and the connection fixtures. No
# product code is the spike's own, so no released APK changes.
#
#   lab/own-connection/build.sh
#
#   build/own-connection/advanced.apk    Advanced's debug build, with the trace
#   build/connection-fixture/            the fixtures and the server's certificate (lab/own-connection/fixture/build.sh)
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT="$ROOT/build/own-connection"

mkdir -p "$OUT"
(cd "$ROOT/android" && ./gradlew --no-daemon -Pdatapavan.edition=advanced -Pdatapavan.rustRelease=true -Pdatapavan.labTrace=true \
    --project-cache-dir .gradle-advanced :app:assembleDebug)
cp "$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk" "$OUT/advanced.apk"
"$HERE/fixture/build.sh"
sha256sum "$OUT/advanced.apk" "$ROOT"/build/connection-fixture/*.apk
