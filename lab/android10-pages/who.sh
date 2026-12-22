#!/usr/bin/env bash
# Who holds the network process's large native memory on Android 10's emulator once its screens have closed: bionic's
# malloc debug (libc/malloc_debug/README.md) on that process alone, by its wrap property, which Android reads on a
# userdebug image; the release build as users get it. Each start opens the network screen, turns the tunnel on, waits,
# closes the screen and dumps the live allocations 30 s later with the code that made them (`am dumpheap -n`). The timings
# are no measure: malloc debug slows every allocation, and its headers move the sizes up a class.
#
#   lab/android10-pages/who.sh UNSIGNED OUT
#
# On CI's emulator only (its serial in ANDROID_SERIAL).
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
unsigned=${1:?usage: $0 UNSIGNED OUT} out=${2:?no folder}
[ "${GITHUB_ACTIONS:-}" = true ] || { echo "refused: this sets a property of the emulator, on CI only" >&2; exit 2; }
: "${ANDROID_SERIAL:?no emulator named}"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"
# shellcheck source=scripts/network-memory.sh
. "$ROOT/scripts/network-memory.sh"
mkdir -p "$out"
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

nm_sign_throwaway "$unsigned" "$WORK/release.apk"
adb shell svc power stayon true </dev/null
nm_setup "$WORK/release.apk"

# One start under malloc debug's options $1, named $2.
one() {
    local options=$1 name=$2 pid
    adb shell am force-stop "$NM_PKG" </dev/null
    adb shell "su 0 setprop wrap.$NM_PKG:network \"LIBC_DEBUG_MALLOC_OPTIONS=$options\"" </dev/null
    [ -n "$(adb shell getprop "wrap.$NM_PKG:network" </dev/null | tr -d '\r')" ] || { echo "$name: the property was not taken"; return 1; }
    start_audit "$NM_PKG" && open_tab network && tap_id open-network || { echo "$name: no way to the network screen"; return 1; }
    within 180 screen_has "Turn on" || { echo "$name: the network screen did not show"; return 1; }
    tap_text "Turn on" || { echo "$name: no button to turn it on"; return 1; }
    within 180 vpn_up || { echo "$name: the tunnel did not come up"; return 1; }
    sleep 20
    adb shell input keyevent KEYCODE_BACK </dev/null
    sleep 30
    pid=$(nm_pid "$NM_PKG:network")
    [ -n "$pid" ] || { echo "$name: no network process"; return 1; }
    { adb shell dumpsys meminfo -d "$pid" </dev/null || true; } | tr -d '\r' >"$out/$name.meminfo.txt"
    python3 -I "$HERE/pages.py" content "$pid" >"$out/$name.content.tsv"
    adb shell "am dumpheap -n $pid /data/local/tmp/datapavan-heap.txt" </dev/null >"$out/$name.said.txt" 2>&1 || true
    sleep 5
    adb exec-out "su 0 cat /data/local/tmp/datapavan-heap.txt" </dev/null >"$WORK/heap.txt" || true
    adb shell "su 0 rm -f /data/local/tmp/datapavan-heap.txt" </dev/null
    gzip -c "$WORK/heap.txt" >"$out/$name.heap.txt.gz"
    python3 -I "$HERE/pages.py" who "$WORK/heap.txt" --least 32 >"$out/$name.who.txt"
    echo "== $name: $(head -1 "$out/$name.who.txt")"
    sed -n 2,12p "$out/$name.who.txt" | cut -c1-600
    [ "$(wc -l <"$out/$name.who.txt")" -gt 1 ]
}

got=0
for start in 1 2 3; do ! one backtrace=24 "backtrace-$start" || got=$((got + 1)); done
# Slower by far, and through Java's frames and the functions' names (backtrace_full); its loss is no failure of the run.
for start in 1 2; do one "backtrace=24\\ backtrace_full" "full-$start" || true; done
adb shell "su 0 setprop wrap.$NM_PKG:network \"\"" </dev/null
[ "$got" -gt 0 ]
