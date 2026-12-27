#!/usr/bin/env bash
# Builds what lab/handover/run.sh runs: Advanced's debug build, unchanged, with the optimised engine, as the lab's runs take
# it, the handover fixture under its three packages, the lab's own VPN, which takes the slot in one case, and the project's test
# tool, through which one of the fixtures downloads in some.
#
#   lab/handover/build.sh
#
#   build/handover/advanced.apk     Advanced's debug build
#   build/handover-fixture/*.apk    the three fixtures (lab/handover/fixture/build.sh)
#   build/test-tool/test-tool.apk   the tool (scripts/test-tool/build.sh)
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT="$ROOT/build/handover"

mkdir -p "$OUT"
(cd "$ROOT/android" && ./gradlew --no-daemon -Pdatapavan.edition=advanced -Pdatapavan.rustRelease=true \
    --project-cache-dir .gradle-advanced :app:assembleDebug)
cp "$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk" "$OUT/advanced.apk"
"$HERE/fixture/build.sh"
"$ROOT/lab/gaps-observer/build.sh"
"$ROOT/scripts/test-tool/build.sh"
sha256sum "$OUT/advanced.apk" "$ROOT"/build/handover-fixture/*.apk
