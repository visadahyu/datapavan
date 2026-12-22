#!/usr/bin/env bash
# How the emulator's Wi-Fi comes up, boot after boot, each on fresh data as CI's emulators boot, with nothing of Datapavan's
# installed; and what scripts/verify-private-dns.sh says on the first boots whose Wi-Fi came up without IPv4 routes in the
# kernel ("dead") and on the first whose did not. The failures of its strict step had such a Wi-Fi (docs/ci-flakes.md); a
# round of rounds.sh makes one, this counts the emulator's own and keeps how each came to be: Android's log and the kernel's
# own notices of links, addresses and routes, both from before the Wi-Fi connects (read.py boots).
#
#   lab/strict-dns/boots.sh --out DIR [--avd NAME] [--until SECONDS] [--apk APK] -- EMULATOR-OPTIONS
#
#   --out     where the run's files go (made; an existing run there is refused)
#   --avd     the AVD the runner made ("test"); it is started with the options after --, and with its data wiped
#   --until   no boot is begun after this many seconds (1860)
#   --apk     Advanced's debug APK, for the check; the build's own by default
#
# On CI only, where the job's one emulator is emulator-5554 and this run's to stop and to start: it refuses anywhere else.
# Exit status: read.py's, 0 where the reading held, 1 where it did not, 2 where fewer than two boots could be told.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT="" AVD=test UNTIL=1860 APK="$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk"
usage() { sed -n '8,14p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2; exit 2; }
while [ $# -gt 0 ]; do
    case $1 in
        --out) OUT=${2:?}; shift 2 ;;
        --avd) AVD=${2:?}; shift 2 ;;
        --until) UNTIL=${2:?}; shift 2 ;;
        --apk) APK=${2:?}; shift 2 ;;
        --) shift; break ;;
        *) usage ;;
    esac
done
[ -n "$OUT" ] && [ $# -gt 0 ] || usage
[ "${GITHUB_ACTIONS:-}" = true ] || { echo "refused: this stops and starts CI's emulator only" >&2; exit 2; }
[ ! -e "$OUT/boots.log" ] || { echo "$OUT already holds a run" >&2; exit 2; }
mkdir -p "$OUT"
OUT="$(cd "$OUT" && pwd)"
export ANDROID_SERIAL=emulator-5554
EMULATOR=${STRICT_DNS_EMULATOR:-${ANDROID_HOME:?}/emulator/emulator}
# shellcheck source=scripts/emulator-networks.sh
. "$ROOT/scripts/emulator-networks.sh"
# shellcheck source=lab/strict-dns/observe.sh
. "$HERE/observe.sh"
UNTIL=$((SECONDS + UNTIL))
say() { echo "== $*" | tee -a "$OUT/boots.log"; }

FOLLOWED=()
unfollow() {
    local pid
    for pid in "${FOLLOWED[@]}"; do kill "$pid" 2>/dev/null || true; done
    FOLLOWED=()
}
trap unfollow EXIT

# The runner's own emulator and this run's alike, within a bound (scripts/emulator-stop.sh); the test names its own stop.
stop_emulator() { "${STRICT_DNS_STOP:-$ROOT/scripts/emulator-stop.sh}" "$ANDROID_SERIAL" >>"$OUT/stops.log" 2>&1; }
rooted() { [ "$(seen 5 shell id -u)" = 0 ]; }
root_adb() { seen 10 root >/dev/null; timeout 60 adb wait-for-device </dev/null >/dev/null 2>&1; rooted; }
booted() { [ "$(seen 10 shell getprop sys.boot_completed)" = 1 ]; }

# Starts the emulator on wiped data, and follows its log and the kernel's notices as soon as adb's shell is root, which is
# well before Android's Wi-Fi connects.
start_emulator() {
    local folder=$1
    shift
    nohup "$EMULATOR" -avd "$AVD" -port 5554 -wipe-data "$@" >"$folder/emulator.log" 2>&1 </dev/null &
    timeout 180 adb wait-for-device </dev/null >/dev/null 2>&1 || return 1
    within 60 root_adb || return 1
    adb logcat -v threadtime -b main,system,crash </dev/null >"$folder/logcat.txt" 2>/dev/null &
    FOLLOWED+=($!)
    adb shell ip -ts monitor link address route </dev/null >"$folder/monitor.txt" 2>/dev/null &
    FOLLOWED+=($!)
    within 240 booted || return 1
    # As the runner leaves its emulator, for the check.
    local setting
    for setting in window_animation_scale transition_animation_scale animator_duration_scale; do
        seen 10 shell settings put global "$setting" 0.0
    done
    seen 10 shell input keyevent 82
}

# The strict step's own check, on this boot: "passed", or "failed" where it said that the provider's name did not resolve;
# anything else it stopped on is no answer and is said as it is.
strict_step() {
    local folder=$1 status=0
    # The check takes root itself, after it gave the app the lab's files, which run-as cannot read where root pushed them.
    seen 10 unroot >/dev/null
    timeout 60 adb wait-for-device </dev/null >/dev/null 2>&1 || true
    DNSLAB_REQUIRED=1 EVIDENCE_DIR="$folder/evidence" timeout -k 30 420 "${STRICT_DNS_CHECK:-$ROOT/scripts/verify-private-dns.sh}" "$APK" >"$folder/step.log" 2>&1 || status=$?
    if [ "$status" = 0 ]; then
        echo passed
    elif grep -q 'PRIVATE DNS CHECK FAILED: under strict Private DNS with an app routed, probe.dnslab.test did not resolve' "$folder/step.log"; then
        echo failed
    else
        echo "not told, exit $status: $(grep -m1 'FAILED\|STOPPED' "$folder/step.log" | cut -c1-200)"
    fi >"$folder/step.txt"
}

within 60 root_adb || { say "adb could not run as root on this emulator"; exit 2; }
pinned_image_here || exit 2
say "Wi-Fi, boot after boot, on $(seen 10 shell getprop ro.build.fingerprint)"
number=0 dead=0 alive=0
while [ "$SECONDS" -lt "$UNTIL" ]; do
    number=$((number + 1))
    folder=$(printf '%s/boot-%02d' "$OUT" "$number")
    mkdir "$folder"
    began=$SECONDS
    # The first boot is the runner's own: its log is what the buffers still hold.
    if [ "$number" = 1 ]; then
        seen 30 logcat -d -v threadtime -b main,system,crash >"$folder/logcat.txt"
    elif ! { stop_emulator && start_emulator "$folder" "$@"; }; then
        say "boot $number did not come up; the next one is tried"
        unfollow
        continue
    fi
    within 90 up WIFI || true
    # Time for what follows the connection: its addresses, its routes, Android's first probes of it.
    sleep "${STRICT_DNS_SETTLE:-20}"
    observe "$folder/settled.txt"
    unfollow
    seen 10 shell dmesg | grep -iE 'wlan0|mac80211|virtio_wifi|dhcpclient' >"$folder/kernel.txt" || true
    case "$(fact "$folder/settled.txt" wifi) $(fact "$folder/settled.txt" wifi_v4_default)" in
        "- "*) state="no Wi-Fi" ;;
        *" true") state=alive ;;
        *" false") state=dead ;;
        *) state="not told" ;;
    esac
    say "boot $number, $((SECONDS - began)) s: Wi-Fi $state; $(fact "$folder/settled.txt" networks)"
    if [ "$state" = dead ] && [ "$dead" -lt 2 ]; then
        dead=$((dead + 1))
        seen 15 shell dumpsys connectivity >"$folder/connectivity.txt"
        seen 15 shell dumpsys network_stack >"$folder/network-stack.txt"
        seen 15 shell dumpsys netd >"$folder/netd.txt"
        strict_step "$folder"
        say "boot $number: the check of strict Private DNS: $(cat "$folder/step.txt")"
    elif [ "$state" = alive ] && [ "$alive" -lt 1 ]; then
        alive=1
        strict_step "$folder"
        say "boot $number: the check of strict Private DNS: $(cat "$folder/step.txt")"
    fi
done
judged=0
python3 -I "$HERE/read.py" boots "$OUT" || judged=$?
# Whole for a dead boot, the first of the others, for what differs; of the rest, the lines on Wi-Fi and the networks.
for folder in "$OUT"/boot-*; do
    if [ -e "$folder/step.txt" ] || ! grep -q "^$(basename "$folder"): Wi-Fi alive" "$OUT/summary.txt"; then
        gzip -9 -f "$folder"/logcat.txt
    elif [ -e "$folder/logcat.txt" ]; then
        grep -E 'wlan0|netd|Connectivity|NetworkMonitor|IpClient|Dhcp|dhcpclient' "$folder/logcat.txt" | gzip -9 >"$folder/logcat-networks.txt.gz" || true
        rm -f "$folder/logcat.txt"
    fi
done
exit "$judged"
