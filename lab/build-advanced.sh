#!/usr/bin/env bash
# Builds Datapavan Advanced's debug APK, the VPN under test of the gaps lab (ADR 0048, decision 1), once for a
# set of runs, and records what it was built from beside it, so that every run names the build that observed it
# (lab/run.sh writes network_apk_sha256 and network_built_from into run.txt):
#
#   lab/build-advanced.sh
#   lab/build-advanced.sh --lab-trace    with the engine as it ships and the lab's traces in it, for the shapes lab
#                                        (lab/shapes/record.sh); the record says so with a line "lab_trace yes"
#
# Gradle runs offline and without a daemon, so that nothing is fetched and no daemon stays behind. The record,
# android/app/build-advanced/outputs/apk/debug/app-debug.apk.built-from, holds the commit, whether android/, core/
# or data/ had changes not committed (a dirty build is named so), and the APK's SHA-256. A run whose APK has no
# record, or whose APK no longer matches its record, says so in run.txt.
set -euo pipefail

case "${1:-}" in
    "") trace=() ;;
    --lab-trace) trace=(-Pdatapavan.labTrace=true -Pdatapavan.rustRelease=true) ;;
    *) echo "usage: lab/build-advanced.sh [--lab-trace]" >&2; exit 2 ;;
esac
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk"
commit=$(git -C "$ROOT" rev-parse HEAD)
dirty=no
[ -z "$(git -C "$ROOT" status --porcelain -- android core data)" ] || dirty=yes
(cd "$ROOT/android" && ./gradlew --offline --no-daemon -Pdatapavan.edition=advanced "${trace[@]}" --project-cache-dir .gradle-advanced :app:assembleDebug)
{
    echo "commit $commit"
    echo "dirty $dirty"
    echo "apk_sha256 $(sha256sum "$APK" | cut -d' ' -f1)"
    [ "${#trace[@]}" = 0 ] || echo "lab_trace yes"
} >"$APK.built-from"
cat "$APK.built-from"
