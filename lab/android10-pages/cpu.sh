#!/usr/bin/env bash
# What a build costs the network process in CPU time, against another, on Android 10's emulator: W2's measure
# (scripts/network-lab/measure.sh, utime and stime of the process around a fixed load) on two release builds in turn,
# judged as BH8's comparison is (pages.py cpu). The builds alternate in blocks, A B B A, each from a fresh install, as
# scripts/network-memory.sh --compare alternates them and with its own setup; each round of a block turns the tunnel on
# from its screen in a new process and carries the release check's own workload (16 flows, 64 MB) three times.
#
#   lab/android10-pages/cpu.sh A-UNSIGNED B-UNSIGNED OUT [rounds a block, default 4]
#
# On CI's emulator only (its serial in ANDROID_SERIAL).
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
a=${1:?usage: $0 A-UNSIGNED B-UNSIGNED OUT [rounds a block]} b=${2:?no B} out=${3:?no folder} rounds=${4:-4}
[ "${GITHUB_ACTIONS:-}" = true ] || { echo "refused: this measures on CI's emulator only" >&2; exit 2; }
: "${ANDROID_SERIAL:?no emulator named}"
HOST=10.0.2.2
# shellcheck source=scripts/host-ports.sh
. "$ROOT/scripts/host-ports.sh"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"
# shellcheck source=scripts/network-memory.sh
. "$ROOT/scripts/network-memory.sh"
mkdir -p "$out"
NM_OUT=$out
WORK=$(mktemp -d)
SERVER=""
trap '[ -z "$SERVER" ] || kill "$SERVER" 2>/dev/null || true; rm -rf "$WORK"' EXIT
host_server

nm_sign_throwaway "$a" "$WORK/a.apk"
nm_sign_throwaway "$b" "$WORK/b.apk"
adb shell svc power stayon true </dev/null
# The process's CPU time so far in ticks of 10 ms (utime and stime), and its minor faults.
spent() { adb shell cat "/proc/$1/stat" </dev/null | tr -d '\r' | sed 's/.*) //' | awk '{ print $12 + $13, $8 }'; }

printf 'round\tbuild\tstart\tload\tfaults\tseconds\n' >"$out/rounds.tsv"
n=0
for side in a b b a; do
    nm_setup "$WORK/$side.apk"
    for ((r = 0; r < rounds; r++)); do
        n=$((n + 1))
        adb shell am force-stop "$NM_PKG" </dev/null
        nm_turn_on || { echo "round $n: the tunnel did not come up" >&2; exit 1; }
        sleep 5
        pid=$(nm_pid "$NM_PKG:network")
        read -r before faults_before < <(spent "$pid")
        began=$SECONDS
        for load in 1 2 3; do nm_workload "$n.$load"; done
        took=$((SECONDS - began))
        read -r after faults_after < <(spent "$pid")
        [ "$(nm_pid "$NM_PKG:network")" = "$pid" ] || { echo "round $n: the process ended under the load" >&2; exit 1; }
        printf '%s\t%s\t%s\t%s\t%s\t%s\n' "$n" "${side^^}" "$before" $((after - before)) $((faults_after - faults_before)) "$took" >>"$out/rounds.tsv"
        tail -1 "$out/rounds.tsv"
    done
done
status=0
python3 -I "$HERE/pages.py" cpu "$out/rounds.tsv" | tee "$out/verdict.txt" || status=$?
[ -z "${GITHUB_STEP_SUMMARY:-}" ] || { echo '```'; cat "$out/verdict.txt"; echo '```'; } >>"$GITHUB_STEP_SUMMARY"
exit "$status"
