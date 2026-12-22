#!/usr/bin/env bash
# Builds what BH4's spike runs (lab/byte-count/run.sh): Advanced's debug build, unchanged, with the optimised engine, as the
# lab's runs take it, and the byte fixtures.
#
#   lab/byte-count/build.sh
#
#   build/byte-count/advanced.apk    Advanced's debug build
#   build/byte-fixture/*.apk         the three fixtures (lab/byte-count/fixture/build.sh)
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT="$ROOT/build/byte-count"

mkdir -p "$OUT"
(cd "$ROOT/android" && ./gradlew --no-daemon -Pdatapavan.edition=advanced -Pdatapavan.rustRelease=true \
    --project-cache-dir .gradle-advanced :app:assembleDebug)
cp "$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk" "$OUT/advanced.apk"
"$HERE/fixture/build.sh"
sha256sum "$OUT/advanced.apk" "$ROOT"/build/byte-fixture/*.apk
