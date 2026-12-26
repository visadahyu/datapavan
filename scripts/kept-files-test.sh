#!/usr/bin/env bash
# The test of what a failed check keeps of its own files (adb-ui.sh's keep_evidence, CHECK_KEEPS), and of verify-proxies.sh's
# word on what reached the lab's recorder: no device, adb stubbed. A fetch is made to fail by calling that script's own fail.
#
#   scripts/kept-files-test.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"
T=$(mktemp -d)
trap 'rm -rf "${T:?}"' EXIT
mkdir "$T/bin" "$T/work"
printf '#!/bin/sh\nexit 0\n' >"$T/bin/adb"
chmod +x "$T/bin/adb"
PATH="$T/bin:$PATH"
# The names verify-proxies.sh's fail uses, and that fail itself.
PKG=org.example HOST=10.0.2.2 WORK=$T/work
# shellcheck disable=SC2034 # fail's functions and keep_evidence read these
CHECK_EVIDENCE=1 EVIDENCE_DIR=$T/kept
proxies() { :; }
dump() { :; }
fixture_log() { echo "get failed ConnectException"; }
. <(sed -n '/^fail() {$/,/^}$/p' "$ROOT/scripts/verify-proxies.sh")
keeps=$(grep -c '^CHECK_KEEPS=("$WORK/recorder.tsv" "$WORK/recorder.out"' "$ROOT/scripts/verify-proxies.sh" || true)
failed=0
# $1 the case, $2 what the failure must say (a pattern), $3 what it must not (a pattern).
try() {
    local said
    said=$( (fail "the fixture's get through the lab: get failed") 2>&1 || true)
    grep -qE -- "$2" <<<"$said" && ! grep -qE -- "$3" <<<"$said" ||
        { echo "kept-files-test.sh: $1: the failure said: $said" >&2; failed=1; }
}
[ "$keeps" = 1 ] || { echo "kept-files-test.sh: verify-proxies.sh does not name the recorder's files in CHECK_KEEPS" >&2; failed=1; }
try "the recorder never ran" "PROXIES CHECK FAILED" "recorder's last lines"
: >"$WORK/recorder.tsv"
try "nothing reached the recorder" "none: nothing reached it" "TUNNEL"
seq 1 30 | sed 's/$/\tproxy\tCONNECT 192.0.2.1:443 HTTP\/1.1/' >"$WORK/recorder.tsv"
printf '31\tproxy-tunnel\tTUNNEL 192.0.2.1:443 TimeoutError\n' >>"$WORK/recorder.tsv"
try "a connection the recorder could not open" "TUNNEL 192.0.2.1:443 TimeoutError" "^11\b"
CHECK_KEEPS=("$WORK/recorder.tsv" "$WORK/no such file")
keep_evidence a-fetch-failed 1 2>/dev/null || true
kept=$(zcat "$EVIDENCE_DIR"/*/recorder.tsv.gz | wc -l)
[ "$kept" = 31 ] || { echo "kept-files-test.sh: the evidence holds $kept of the recorder's 31 lines" >&2; failed=1; }
# A check that names no file of its own keeps the rest as before.
unset CHECK_KEEPS CHECK_KEEPING
keep_evidence no-files 1 2>/dev/null || true
[ -f "$(echo "$EVIDENCE_DIR"/*-2-no-files/what.txt)" ] || { echo "kept-files-test.sh: without files of its own nothing was kept" >&2; failed=1; }
[ "$failed" = 0 ] && echo "ok: what a failed check keeps of its own files, and what the proxies check says of the recorder"
exit "$failed"
