#!/usr/bin/env bash
# Option B's runs on GitHub's emulator (.github/workflows/standins-spike.yml; ADR 0058, point 9; DESIGN §13.3, BH8): one
# job's experiments on the emulator in ANDROID_SERIAL, by lab/android10-dns/b-run.sh, judged by b_check.py. Each job has an
# emulator of its own, since experiments 5 and 4's way direct-censored need a network Android validates, and the others the
# DNS lab as the emulator's resolver.
#
#   ANDROID_SERIAL=emulator-5554 lab/android10-dns/b-job.sh JOB
#
#   first-byte   experiment 4 but for direct-censored     (the emulator with -dns-server 10.153.53.1)
#   breakage     experiment 5, then 4's direct-censored   (without)
#   restart      experiments 6 and 7                      (with)
#   reconnect    experiment 10, then 11's CPU part        (with)
#   memory       the release build's own memory gate (scripts/verify-network-release.sh), then 11's memory part
#                                                         (without, as CI's own memory check has it)
#   memory-no-huge-pages  the same with the kernel's transparent huge pages set to "never" by the image's root before
#                either app starts (without). Android 10's image has them "always", which adds some 10 MB to the footprint
#                for the same live memory: this arm judges the map's cap, and the other reports it
#   strict       Android's Private DNS in strict mode, its provider at a public address, under A and under B
#                (scripts/verify-private-dns.sh; without)
#   matrix JOB|all   the jobs as the workflow's matrix reads them, in JSON: each job's name, whether its emulator's resolver
#                    is the DNS lab's (dns), and whether it needs the WireGuard lab's peers (peers)
#
# The builds are this tree's own, where Gradle leaves them: Advanced's lab build (-Pdatapavan.standInsB=true
# -Pdatapavan.rustRelease=true) and Advanced's unsigned release of the same commit. The results go to build/standins/JOB/,
# the verdicts to verdicts.txt there, and on GitHub to the job's summary. It installs and uninstalls Advanced: an emulator
# only.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT"
# Each job, its emulator's resolver, and its peers.
JOBS="first-byte:dns:peers breakage:-:peers restart:dns:- reconnect:dns:- memory:-:- memory-no-huge-pages:-:- strict:-:-"
usage() { sed -n '2,/^set -euo/p' "$0" | sed '$d' >&2; exit 2; }
named() { [ -n "${1:-}" ] && [[ " $JOBS" == *" $1:"* ]]; }
job=${1:-}
if [ "$job" = matrix ]; then
    [ "${2:-}" = all ] || named "${2:-}" || usage
    tr ' ' '\n' <<<"$JOBS" | awk -F: -v only="$2" 'only == "all" || $1 == only {
        printf "%s{\"job\":\"%s\",\"dns\":%s,\"peers\":%s}", (n++ ? "," : "["), $1, ($2 == "dns" ? "true" : "false"), ($3 == "peers" ? "true" : "false") }
        END { print "]" }'
    exit 0
fi
named "$job" || usage
[ -n "${ANDROID_SERIAL:-}" ] || { echo "set ANDROID_SERIAL: this script never guesses the device" >&2; exit 2; }

OUT="$ROOT/build/standins/$job"
PKG=org.visadahyu.datapavan.advanced
mkdir -p "$OUT"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"
is_emulator || { echo "b-job.sh runs on an emulator only: it installs and uninstalls Advanced" >&2; exit 2; }

# On GitHub, the image the emulator booted is the one pinned for Android 10 (scripts/emulator-images.tsv), as
# scripts/emulator-shard.sh's pinned_image checks it for CI's shards: the pin's mark, and the device's fingerprint.
fingerprint=$(adb shell getprop ro.build.fingerprint </dev/null | tr -d '\r')
echo "== the emulator's image: $fingerprint"
if [ "${GITHUB_ACTIONS:-}" = true ]; then
    [ -s "${PIN_MARK:-${RUNNER_TEMP:-/tmp}/emulator-image-pinned}" ] || { echo "the AVD was not set on the pinned image (scripts/emulator-image.sh pin, above)" >&2; exit 1; }
    [ "$fingerprint" = "$(scripts/emulator-image.sh fingerprint 29)" ] || { echo "the emulator booted $fingerprint, not Android 10's pinned image" >&2; exit 1; }
fi

status=0
# The run's own failure and the criteria's are both kept: a run cut short is judged too, for what it holds.
experiments() { B_OUT="$OUT/$1" lab/android10-dns/b-run.sh "${@:2}" || { echo "== b-run.sh ${*:2} ended with $?"; status=1; }; }
judge() { python3 -I lab/android10-dns/b_check.py "$@" | tee -a "$OUT/verdicts.txt" || status=1; }
lab_build() {
    adb uninstall "$PKG" >/dev/null 2>&1 || true
    adb install android/app/build-advanced/outputs/apk/debug/app-debug.apk >/dev/null
}

case $job in
    first-byte)
        ways="direct-enc direct-tunnel tunnel tool"
        lab_build
        B_WAYS=$ways experiments 4 4
        judge "$OUT/4" --expect 4 --ways "${ways// /,}"
        ;;
    breakage)
        lab_build
        experiments 5 5
        judge "$OUT/5" --expect 5
        B_WAYS=direct-censored experiments 4-censored 4
        judge "$OUT/4-censored" --expect 4 --ways direct-censored
        ;;
    restart)
        lab_build
        experiments 6-7 6 7
        judge "$OUT/6-7" --expect 6,7
        ;;
    reconnect)
        lab_build
        experiments 10 10
        judge "$OUT/10" --expect 10
        B_NO_CARGO=1 B_PARTS=cpu experiments 11-cpu 11
        judge "$OUT/11-cpu" --expect 11-cpu
        ;;
    memory | memory-no-huge-pages)
        if [ "$job" = memory-no-huge-pages ]; then
            adb shell "su 0 sh -c 'echo never > /sys/kernel/mm/transparent_hugepage/enabled'" </dev/null
            adb shell su 0 cat /sys/kernel/mm/transparent_hugepage/enabled </dev/null | grep -q '\[never\]' ||
                { echo "the image's huge pages could not be set to never" >&2; exit 1; }
        fi
        echo "== the kernel's huge pages: $(adb shell su 0 cat /sys/kernel/mm/transparent_hugepage/enabled </dev/null | tr -d '\r')"
        adb uninstall "$PKG" >/dev/null 2>&1 || true
        NETWORK_MEMORY_OUT="$OUT/release" scripts/verify-network-release.sh || { echo "== the release build's own check ended with $?"; status=1; }
        lab_build
        B_NO_CARGO=1 B_PARTS=memory experiments 11-memory 11
        judge "$OUT/11-memory" --expect 11-memory --release "$OUT/release"
        ;;
    strict)
        # Under A first: the same provider at the same public address, so that what B adds is B's.
        [ "${DNSLAB_RESOLVER_ADDR:-}" = 198.51.100.1 ] || { echo "the strict job needs DNSLAB_RESOLVER_ADDR=198.51.100.1 (scripts/verify-private-dns.sh says why)" >&2; exit 2; }
        for mode in A B; do
            said=met
            PRIVATE_DNS_STANDINS_B=$([ "$mode" = A ] && echo off || echo auto) DNSLAB_REQUIRED=1 \
                scripts/verify-private-dns.sh 2>&1 | tee "$OUT/$mode.txt" || { said="NOT met"; status=1; }
            echo "strict Private DNS under $mode: $said" | tee -a "$OUT/verdicts.txt"
        done
        ;;
esac

if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
    { echo "## Option B, $job"; echo '```'; cat "$OUT/verdicts.txt" 2>/dev/null || echo "no verdict"; echo '```'; } >>"$GITHUB_STEP_SUMMARY"
fi
if [ "$status" = 0 ]; then echo "== $job: every criterion met"; else echo "== $job: NOT every criterion met, or a run was cut short (above)"; fi
exit "$status"
