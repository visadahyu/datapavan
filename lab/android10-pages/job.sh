#!/usr/bin/env bash
# One job of .github/workflows/android10-pages.yml on CI's emulator, with the builds in apks/apk-<build>/:
#
#   lab/android10-pages/job.sh check BUILD SETTING NAME OUT   the release check with the process's map beside it (run.sh)
#   lab/android10-pages/job.sh who BUILD OUT                  who holds the large native allocations (who.sh)
#   lab/android10-pages/job.sh cpu BUILD-A BUILD-B OUT        what B costs in CPU time over A (cpu.sh)
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
built() { echo "$ROOT/apks/apk-$1/app-release-unsigned.apk"; }
what=${1:?usage: $0 check|who|cpu ...}
shift
case $what in
    check)
        # Where the release check looks for the build it signs and measures.
        mkdir -p "$ROOT/android/app/build-advanced/outputs/apk/release"
        cp "$(built "$1")" "$ROOT/android/app/build-advanced/outputs/apk/release/app-release-unsigned.apk"
        exec "$HERE/run.sh" "$2" "$3" "$4"
        ;;
    who) exec "$HERE/who.sh" "$(built "$1")" "$2" ;;
    cpu) exec "$HERE/cpu.sh" "$(built "$1")" "$(built "$2")" "$3" ;;
    *) echo "no job $what" >&2; exit 2 ;;
esac
