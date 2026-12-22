#!/usr/bin/env bash
# Strict Private DNS set and unset many times on one emulator, on the footing of scripts/verify-private-dns.sh, and why each
# round went as it did (lab/strict-dns/rounds.sh, read.py: the question, the kinds of round, the causes told apart).
#
#   ANDROID_SERIAL=emulator-NNNN lab/strict-dns/run.sh --out DIR [--apk APK]
#
#   --out   where the run's files go (made; an existing run there is refused); summary.txt is what it came to
#   --apk   Advanced's debug APK; the build's own by default
#
# Exit status: read.py's, 0 where every kind of round ran and the reading held in each, 1 where it did not hold, 2 where the
# run is not whole. How a dead Wi-Fi comes to be is boots.sh's to say.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT="" APK="$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk"
usage() { sed -n '5,8p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2; exit 2; }
while [ $# -gt 0 ]; do
    case $1 in
        --out) OUT=${2:?}; shift 2 ;;
        --apk) APK=${2:?}; shift 2 ;;
        *) usage ;;
    esac
done
[ -n "$OUT" ] || usage
[ ! -e "$OUT/run.txt" ] || { echo "$OUT already holds a run" >&2; exit 2; }
mkdir -p "$OUT"
OUT="$(cd "$OUT" && pwd)"

"$ROOT/scripts/emulator-shard.sh" check
# shellcheck source=lab/strict-dns/observe.sh
. "$HERE/observe.sh"
pinned_image_here || exit 2
status=0
STRICT_DNS_OUT="$OUT" PRIVATE_DNS_ROUNDS="$HERE/rounds.sh" DNSLAB_REQUIRED=1 EVIDENCE_DIR="$OUT/evidence" \
    "$ROOT/scripts/verify-private-dns.sh" "$APK" 2>&1 | tee "$OUT/run.log" || status=$?
[ "$status" = 0 ] || echo "the check the rounds stand on ended with $status" | tee -a "$OUT/run.log" >&2
judged=0
python3 -I "$HERE/read.py" rounds "$OUT" || judged=$?
[ "$status" = 0 ] || exit 2
exit "$judged"
