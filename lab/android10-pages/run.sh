#!/usr/bin/env bash
# What Android 10's emulator keeps of the network part's memory, and why (docs/network-memory.md, "Freed pages given
# back"; docs/ci-flakes.md, run 50988501718): the release check as CI runs it, unchanged
# (scripts/emulator-shard.sh activity:verify-network-release.sh, its five cycles and its own reads), with the network
# process's map read beside it (lab/android10-pages/pages.py), under one setting of the kernel's transparent huge pages:
#
#   as-is         the image as CI boots it: Android 10's kernel gives every process huge pages unasked ("always")
#   never         none from now on, written before the app's first start; what Android's zygote holds in them already
#                 stays, and each app's process begins as a copy of the zygote
#   never-zygote  none, and Android's zygote started again under that, so that no process has any
#
#   lab/android10-pages/run.sh SETTING NAME OUT
#
# NAME is the arm's (the build and the setting), for the report. On CI's emulator only (its serial in ANDROID_SERIAL):
# it changes the kernel's setting. A footprint over its budget is a result here, not a failure: the run fails only where
# the cycles were not all measured or the setting did not hold.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
setting=${1:?usage: $0 as-is|never|never-zygote NAME OUT} name=${2:?no name} out=${3:?no folder}
[ "${GITHUB_ACTIONS:-}" = true ] || { echo "refused: this changes the emulator's kernel setting, on CI only" >&2; exit 2; }
: "${ANDROID_SERIAL:?the emulator\'s serial}"
PKG=org.visadahyu.datapavan.advanced
THP=/sys/kernel/mm/transparent_hugepage

mkdir -p "$out/pages"
out="$(cd "$out" && pwd)"
echo "$name" >"$out/arm"
on_device() { adb shell "$1" </dev/null | tr -d '\r'; }
# The kernel's settings as they stand: enabled, defrag and khugepaged's.
settings() { on_device "su 0 sh -c 'cd $THP && for f in enabled defrag use_zero_page khugepaged/*; do echo \$f: \$(cat \$f); done'" || true; }
booted() {
    local _
    for _ in $(seq 90); do
        [ "$(on_device 'getprop sys.boot_completed')" = 1 ] && [ -n "$(on_device 'pidof com.android.systemui')" ] && return 0
        sleep 2
    done
    echo "Android did not start again within 180 s" >&2
    return 1
}

settings | tee "$out/thp-before.txt"
# What the kernel's setting must read all through the run: as it was, or "never". A kernel built without huge pages, as
# Android 11's, has no such file and reads as nothing.
of() { sed -n 's/^enabled: .*\[\([a-z]*\)\].*/\1/p' <<<"$1"; }
want=$(of "$(cat "$out/thp-before.txt")")
case $setting in
    as-is) ;;
    never | never-zygote)
        want=never
        on_device "su 0 sh -c 'echo never > $THP/enabled'"
        if [ "$setting" = never-zygote ]; then
            on_device "su 0 stop"
            on_device "su 0 setprop sys.boot_completed 0"
            sleep 5
            on_device "su 0 start"
            booted
            adb shell input keyevent KEYCODE_WAKEUP </dev/null
            adb shell wm dismiss-keyguard </dev/null >/dev/null 2>&1 || true
            sleep 60
        fi
        ;;
    *) echo "no setting $setting" >&2; exit 2 ;;
esac
[ "$(of "$(settings)")" = "$want" ] || { echo "the kernel's huge pages are not \"$want\": $(settings | head -1)" >&2; exit 1; }
echo "== the kernel's huge pages: ${want:-none in this kernel}"

export NETWORK_MEMORY_OUT="$out/memory"
python3 -I "$HERE/pages.py" sample "$out/pages" --memory "$out/memory" --package "$PKG" 2>"$out/pages/sampler.log" &
sampler=$!
status=0
"$ROOT/scripts/emulator-shard.sh" activity:verify-network-release.sh || status=$?
echo "$status" >"$out/check-status"
kill -TERM "$sampler" 2>/dev/null || true
wait "$sampler" || { echo "the sampler ended with an error:" >&2; tail -5 "$out/pages/sampler.log" >&2; exit 1; }
settings >"$out/thp-after.txt"
[ "$(of "$(cat "$out/thp-after.txt")")" = "$want" ] || { echo "the kernel's setting changed during the run" >&2; exit 1; }

read_at=$(awk -F'\t' '$2 == "alone" && $3 == "footprint"' "$out/memory/cycles.tsv" 2>/dev/null | wc -l)
beside=$(awk -F'\t' '$3 ~ /-alone$/' "$out/pages/series.tsv" | wc -l)
echo "== $name: the release check ended with $status; $read_at cycles read at alone, $beside with the process's map"
[ "$read_at" -ge 5 ] && [ "$beside" -ge 5 ]
