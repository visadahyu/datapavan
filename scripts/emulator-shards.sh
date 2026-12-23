#!/usr/bin/env bash
# Runs CI's emulator shards (scripts/emulator-shard.sh) on local emulators before a push, side by side
# within this machine's caps, which count every emulator running here, not only this script's: no
# count of emulators (the maintainer lifted the cap of three on 2026-11-24); four threads each (two cores
# and their siblings), pinned with taskset to threads no other emulator is pinned to, all of the machine's
# threads but four for all emulators together (one that is not pinned counts as four), so that the system,
# the builds and other projects keep four; and a new one only while at least 14 GB of memory would stay
# free beside it, checked again before each start. A shard's host-side work (adb, the test servers) is pinned to its
# emulator's threads, and a shard that runs past its time (45 minutes, SHARD_TIMEOUT) is stopped.
#
# Each emulator is a read-only instance of one AVD, so it boots clean and keeps nothing; it is named by
# its serial, every check runs with ANDROID_SERIAL set to it, and only emulators this script started are
# touched. Everything it started is stopped at the end, also on failure or Ctrl-C.
#
#   scripts/emulator-shards.sh [--alone] [--avd NAME] [shard[:check[,check...]]...]
#
# With no shard named, every shard runs; a shard named with checks after a colon runs only those, on an emulator of
# their own, as activity:verify-activity.sh (scripts/emulator-shard.sh), which is how one check is measured alone,
# each run on a freshly booted emulator. --alone runs them one after another, for timing-sensitive work
# on a busy machine (the network shard holds the chain check, the activity shard the release check and its memory). The
# AVD defaults to CI's image, dp-api35-ci, which has CI's hardware since 2026-12-02 (W9 part 4, the network part's
# memory): the pixel_7 profile (1080 x 2400 at 420 dpi, a Java heap of 228 MB), 4096 MB of memory and four cores, as
# ci.yml's emulator step makes its AVD. An emulator is resized (1080 x 2400 at 420 dpi) only where its AVD's own display
# is not that, as CI's never is; animations are off, as CI's runner leaves them. Build the APKs first:
#
#   (cd android && ./gradlew assembleDebug && ./gradlew -Pdatapavan.edition=advanced \
#       --project-cache-dir .gradle-advanced :app:assembleDebug :app:assembleRelease)
#
# Each emulator boots in the time zone that puts its local time nearest midday (scripts/emulator-shard.sh zone), so
# that no shard runs across the device's midnight; EMULATOR_TIMEZONE names another zone, for a try of the checks' guard
# against it.
#
# Each shard's output goes to build/emulator-shards/<shard>.log, with each check's time; a check that fails keeps its
# evidence in build/emulator-shards/evidence/<this run>/<shard>/, and the summary names this run's. The script fails if
# any shard failed.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
EMULATOR="$SDK/emulator/emulator"
AVD=dp-api35-ci
ALONE=""
THREADS_EACH=4
# Four of the machine's threads stay free of emulators; the rest may hold them, four each. The machine's online threads,
# as ALL_CPUS below reads them, not those this script may run on, which nproc counts under taskset or a cgroup
# (review A, rest, note 6).
MAX_THREADS=$(($(getconf _NPROCESSORS_ONLN) - 4))
MAX_EMULATORS=$((MAX_THREADS / THREADS_EACH))
FREE_FLOOR_KB=$((14 * 1024 * 1024))
# What one emulator with CI's 4 GB guest takes of the host's memory, about.
EMULATOR_KB=$((7 * 1024 * 1024))
SHARD_TIMEOUT=${SHARD_TIMEOUT:-45m}
# The first console port tried; each emulator takes the first free even port from it on, with the next one for adb, so
# that another runner's emulator on 5600 is left alone and does not fail this run. The emulator takes 5554 to 5682.
FIRST_PORT=5600
LAST_PORT=5682
OUT="$ROOT/build/emulator-shards"
# This run's name, for its evidence (scripts/emulator-shard.sh): the folders of earlier runs are left as they are.
RUN_STAMP=$(date -u +%Y%m%dT%H%M%SZ)

shards=()
while [ $# -gt 0 ]; do
    case $1 in
        --alone) ALONE=1 ;;
        --avd) AVD=$2; shift ;;
        -h | --help) awk 'NR > 1 && /^#/ { sub(/^# ?/, ""); print; next } NR > 1 { exit }' "$0"; exit 0 ;;
        -*) echo "unknown option $1" >&2; exit 2 ;;
        *) shards+=("$1") ;;
    esac
    shift
done
# Without a name, the shards of every version; the one of Android 10 alone by its name, on an AVD of that version.
known=$("$ROOT/scripts/emulator-shard.sh" list 10)
[ ${#shards[@]} -gt 0 ] || mapfile -t shards < <("$ROOT/scripts/emulator-shard.sh" list)
for shard in "${shards[@]}"; do
    grep -qx "${shard%%:*}" <<<"$known" || { echo "no shard named ${shard%%:*}; the shards are: $(echo $known)" >&2; exit 2; }
    case $shard in
        *:*)
            in_shard=$("$ROOT/scripts/emulator-shard.sh" checks "${shard%%:*}")
            IFS=, read -ra named <<<"${shard#*:}"
            [ ${#named[@]} -gt 0 ] || { echo "no check named after $shard" >&2; exit 2; }
            for check in "${named[@]}"; do
                grep -qx -- "$check" <<<"$in_shard" ||
                    { echo "no check $check in the shard ${shard%%:*}; its checks are: $(echo $in_shard)" >&2; exit 2; }
            done
            ;;
    esac
done
for apk in android/app/build/outputs/apk/debug/app-debug.apk android/app/build-advanced/outputs/apk/debug/app-debug.apk \
    android/app/build-advanced/outputs/apk/release/app-release-unsigned.apk; do
    [ -f "$ROOT/$apk" ] || { echo "no $apk: build the APKs first (see $0 --help)" >&2; exit 2; }
done
[ -x "$EMULATOR" ] || { echo "no emulator at $EMULATOR" >&2; exit 2; }
"$EMULATOR" -list-avds | grep -qx "$AVD" || { echo "no AVD named $AVD" >&2; exit 2; }
# Whether the AVD's own display is CI's (the pixel_7 profile's 1080 x 2400 at 420 dpi): then nothing resizes it.
AVD_CONFIG="${ANDROID_AVD_HOME:-$HOME/.android/avd}/$AVD.avd/config.ini"
CI_DISPLAY=""
if [ "$(sed -n 's/^hw\.lcd\.\(width\|height\|density\)=//p' "$AVD_CONFIG" 2>/dev/null | sort | paste -sd ' ' -)" = "1080 2400 420" ]; then
    CI_DISPLAY=1
fi

# The CPUs of a list such as "0-3,8,10-11", one per line.
expand_cpus() {
    local part
    for part in ${1//,/ }; do
        case $part in
            *-*) seq "${part%-*}" "${part#*-}" ;;
            *) echo "$part" ;;
        esac
    done
}
ALL_CPUS=$(expand_cpus "$(cat /sys/devices/system/cpu/online)" | wc -l)

# Every emulator running on this machine, this script's included: the emulators' virtual machines
# (qemu-system processes), as "<pid>" lines.
emulator_pids() { pgrep '^qemu-system' || true; }
# How many emulators run here: the virtual machines, or the emulator serials adb sees, whichever is more.
emulators_running() {
    local machines serials
    machines=$(emulator_pids | grep -c . || true)
    serials=$(adb devices | grep -cE '^emulator-[0-9]+[[:space:]]' || true)
    echo $((machines > serials ? machines : serials))
}
# The threads running emulators are pinned to, one per line, and a line "unpinned" for each emulator
# that may run on any thread.
emulator_threads() {
    local pid list
    for pid in $(emulator_pids); do
        list=$(taskset -pc "$pid" 2>/dev/null | sed -n 's/.*: *//p') || continue
        [ -n "$list" ] || continue
        if [ "$(expand_cpus "$list" | wc -l)" -ge "$ALL_CPUS" ]; then
            echo unpinned
        else
            expand_cpus "$list"
        fi
    done | sort -u
}
# Four free threads for one more emulator, two cores and their SMT siblings from the last cores down, as
# a taskset list; nothing when the caps leave no room.
free_cpu_set() {
    local threads busy unpinned used cpu siblings seen="" set="" count=0 taken
    threads=$(emulator_threads)
    unpinned=$(grep -c '^unpinned$' <<<"$threads" || true)
    busy=$(grep -v '^unpinned$' <<<"$threads" || true)
    used=$(( $(grep -c . <<<"$busy" || true) + unpinned * THREADS_EACH ))
    [ $((used + THREADS_EACH)) -le "$MAX_THREADS" ] || return 0
    for cpu in $(expand_cpus "$(cat /sys/devices/system/cpu/online)" | sort -rn); do
        siblings=$(cat "/sys/devices/system/cpu/cpu$cpu/topology/thread_siblings_list" 2>/dev/null) || continue
        case " $seen " in *" $siblings "*) continue ;; esac
        seen="$seen $siblings"
        taken=""
        for t in $(expand_cpus "$siblings"); do grep -qx "$t" <<<"$busy" && taken=1; done
        [ -z "$taken" ] || continue
        set="${set:+$set,}$siblings"
        count=$((count + $(expand_cpus "$siblings" | wc -l)))
        if [ "$count" -ge "$THREADS_EACH" ]; then
            echo "$set"
            return 0
        fi
    done
}

mem_available_kb() { sed -n 's/^MemAvailable: *\([0-9]*\) kB$/\1/p' /proc/meminfo; }

# Why one more emulator may not start now, or nothing when it may.
why_not_start() {
    local running
    running=$(emulators_running)
    if [ "$running" -ge "$MAX_EMULATORS" ]; then
        echo "$running emulators already run on this machine (at most $MAX_EMULATORS)"
    elif [ "$(mem_available_kb)" -lt $((FREE_FLOOR_KB + EMULATOR_KB)) ]; then
        echo "only $(($(mem_available_kb) / 1024 / 1024)) GB of memory available (14 GB must stay free beside one more emulator)"
    elif [ -z "$(free_cpu_set)" ]; then
        echo "no four threads free of other emulators within the $MAX_THREADS threads for all of them"
    fi
}

# Slot i: its CPU set, the emulator's PID, the shard, the shard's process group and the emulator's console port.
declare -a SLOT_PID SLOT_SHARD SLOT_RUN SLOT_CPUS SLOT_BEGAN SLOT_PORT
STARTED_PIDS=()

stop_slot() {
    local i=$1 serial=emulator-${SLOT_PORT[$1]:-} pid=${SLOT_PID[$1]:-}
    [ -n "$pid" ] || return 0
    adb -s "$serial" emu kill >/dev/null 2>&1 || true
    for _ in $(seq 1 30); do kill -0 "$pid" 2>/dev/null || break; sleep 1; done
    kill "$pid" 2>/dev/null || true
    SLOT_PID[$i]=""
}

cleanup() {
    local i pid
    # A shard runs in a process group of its own, with its checks and their test servers.
    for pid in ${SLOT_RUN[@]+"${SLOT_RUN[@]}"}; do [ -z "$pid" ] || kill -TERM -- "-$pid" 2>/dev/null || true; done
    for i in ${!SLOT_PID[@]}; do stop_slot "$i"; done
    # Anything this script started that is still there, by its own PID only.
    for pid in ${STARTED_PIDS[@]+"${STARTED_PIDS[@]}"}; do kill "$pid" 2>/dev/null || true; done
}
trap cleanup EXIT
trap 'exit 130' INT TERM

# The log of the shard $1 (with any checks named after it, as activity:verify-activity.sh).
log_of() { echo "$OUT/${1//[:,]/-}.log"; }

# The first even port from FIRST_PORT on whose pair no emulator, no listener and no other slot of this run holds.
# Both lists are read whole: under pipefail, a grep -q that stops reading early fails the pipe, read as free.
free_port() {
    local port j taken devices listening
    devices=$(adb devices)
    listening=$(ss -ltn 2>/dev/null || true)
    for ((port = FIRST_PORT; port <= LAST_PORT; port += 2)); do
        taken=""
        for j in "${!SLOT_PID[@]}"; do [ -z "${SLOT_PID[$j]}" ] || [ "${SLOT_PORT[$j]:-}" != "$port" ] || taken=1; done
        [ -z "$taken" ] || continue
        grep -q "^emulator-$port[[:space:]]" <<<"$devices" && continue
        grep -qE "[:.]($port|$((port + 1)))[[:space:]]" <<<"$listening" && continue
        echo "$port"
        return 0
    done
    return 1
}

# Boots a fresh emulator in slot $1, pinned to its CPU set, in the time zone $2; fails if the port is taken or it does
# not boot.
boot_slot() {
    local i=$1 port=${SLOT_PORT[$1]} zone=$2 serial pid
    serial=emulator-$port
    if adb devices | grep -q "^$serial[[:space:]]" || ss -ltn 2>/dev/null | grep -qE "[:.]($port|$((port + 1)))[[:space:]]"; then
        echo "port $port is in use, by an emulator this script did not start: not touching it" >&2
        return 1
    fi
    # The screen of CI's pixel_7 profile from the start, where the AVD's own display is smaller: "wm size 1080x2400"
    # below is held to the display's own shape, and gave 1080 x 1920 on a 320 x 640 one (seen 2026-11-22).
    local skin=()
    [ -n "$CI_DISPLAY" ] || skin=(-skin 1080x2400)
    taskset -c "${SLOT_CPUS[$i]}" "$EMULATOR" -avd "$AVD" -read-only -port "$port" -no-window -gpu swiftshader_indirect \
        -noaudio -no-boot-anim -camera-back none -no-snapshot -no-metrics "${skin[@]}" -timezone "$zone" \
        >"$OUT/emulator-$port.log" 2>&1 &
    pid=$!
    SLOT_PID[$i]=$pid
    STARTED_PIDS+=("$pid")
    timeout 300 adb -s "$serial" wait-for-device || return 1
    # Each read bounded, and the wait too: on the full F.2 run of 2026-12-09 one emulator of dp-api37-16k hung while it
    # booted, and an unbounded getprop held the whole run for 39 minutes, its other shards done and not collected.
    local until=$((SECONDS + 330))
    while [ "$SECONDS" -lt "$until" ]; do
        [ "$(timeout -k 5 20 adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null </dev/null | tr -d '\r')" = 1 ] && break
        sleep 2
    done
    [ "$(timeout -k 5 20 adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null </dev/null | tr -d '\r')" = 1 ] || return 1
    # As CI's runner leaves its emulator: a phone's size (the pixel_7 profile), set only where the AVD's display is not
    # already that, and no animations.
    if [ -z "$CI_DISPLAY" ]; then
        adb -s "$serial" shell wm size 1080x2400
        adb -s "$serial" shell wm density 420
    fi
    for setting in window_animation_scale transition_animation_scale animator_duration_scale; do
        adb -s "$serial" shell settings put global "$setting" 0.0
    done
    adb -s "$serial" shell input keyevent KEYCODE_WAKEUP
    adb -s "$serial" shell wm dismiss-keyguard >/dev/null 2>&1 || true
}

mkdir -p "$OUT"
pending=("${shards[@]}")
failed=()
passed=()
slots=$MAX_EMULATORS
[ -z "$ALONE" ] || slots=1

# Starts the next pending shard in the free slot $1 if the caps allow one more emulator now; returns 1,
# with the reason in WHY, when they do not.
WHY=""
start_next() {
    local i=$1 shard=${pending[0]} beside="" j serial zone
    WHY=$(why_not_start)
    [ -z "$WHY" ] || return 1
    SLOT_PORT[$i]=$(free_port) || { WHY="no free even port from $FIRST_PORT to $LAST_PORT for an emulator"; return 1; }
    SLOT_CPUS[$i]=$(free_cpu_set)
    pending=("${pending[@]:1}")
    serial=emulator-${SLOT_PORT[$i]}
    # Local time near midday at boot, read again for each emulator.
    zone=${EMULATOR_TIMEZONE:-$("$ROOT/scripts/emulator-shard.sh" zone)}
    for j in "${!SLOT_SHARD[@]}"; do [ -z "${SLOT_SHARD[$j]}" ] || beside="$beside ${SLOT_SHARD[$j]}"; done
    echo "== $shard: booting $serial on CPUs ${SLOT_CPUS[$i]} in the zone $zone, $(emulators_running) emulators running here"
    [ -z "$beside" ] || echo "   beside this run's$beside"
    if ! boot_slot "$i" "$zone"; then
        echo "!! $shard: the emulator did not boot (see $OUT/emulator-${SLOT_PORT[$i]}.log)" >&2
        stop_slot "$i"
        failed+=("$shard")
        return 0
    fi
    SLOT_SHARD[$i]=$shard
    SLOT_BEGAN[$i]=$SECONDS
    # Its own process group, pinned to its emulator's threads, and stopped after SHARD_TIMEOUT: a TERM to the group, and
    # a KILL 35 s later, in which the shard waits for its check to keep its evidence and clean up (adb-ui.sh's
    # check_exit).
    EVIDENCE_RUN=$RUN_STAMP ANDROID_SERIAL=$serial setsid taskset -c "${SLOT_CPUS[$i]}" timeout -k 35 "$SHARD_TIMEOUT" \
        "$ROOT/scripts/emulator-shard.sh" "$shard" >"$(log_of "$shard")" 2>&1 &
    SLOT_RUN[$i]=$!
    STARTED_PIDS+=("${SLOT_RUN[$i]}")
}

for i in $(seq 0 $((slots - 1))); do SLOT_SHARD[$i]=""; SLOT_RUN[$i]=""; SLOT_PID[$i]=""; SLOT_CPUS[$i]=""; SLOT_BEGAN[$i]=0; done
waiting=""
idle_without_room=0
while :; do
    for i in $(seq 0 $((slots - 1))); do
        # A finished shard frees its slot and its emulator.
        if [ -n "${SLOT_RUN[$i]}" ] && ! kill -0 "${SLOT_RUN[$i]}" 2>/dev/null; then
            status=0
            wait "${SLOT_RUN[$i]}" || status=$?
            # A shard the timeout stopped ended once its check had kept its evidence and cleaned up; what is still in
            # its group is given 35 s more, with its emulator. 137: the check outlasted the 35 s too, and the KILL took
            # the whole group, timeout included.
            if [ "$status" = 124 ] || [ "$status" = 137 ]; then
                for _ in $(seq 1 35); do pgrep -g "${SLOT_RUN[$i]}" >/dev/null || break; sleep 1; done
            fi
            # What the shard left behind in its group, test servers included.
            kill -TERM -- "-${SLOT_RUN[$i]}" 2>/dev/null || true
            took="$(( (SECONDS - SLOT_BEGAN[i]) / 60 )) min"
            log=$(log_of "${SLOT_SHARD[$i]}")
            if [ "$status" = 0 ]; then
                echo "ok: ${SLOT_SHARD[$i]}, $took (log: ${log#"$ROOT/"})"
                passed+=("${SLOT_SHARD[$i]}")
            else
                case $status in
                    124) echo "FAILED: ${SLOT_SHARD[$i]} ran past $SHARD_TIMEOUT and was stopped" >&2 ;;
                    137) echo "FAILED: ${SLOT_SHARD[$i]} ran past $SHARD_TIMEOUT, and its check past the 35 s after it: killed" >&2 ;;
                esac
                echo "FAILED: ${SLOT_SHARD[$i]}, after $took; its log ends:" >&2
                tail -15 "$log" | sed 's/^/    /' >&2
                failed+=("${SLOT_SHARD[$i]}")
            fi
            SLOT_RUN[$i]=""
            SLOT_SHARD[$i]=""
            stop_slot "$i"
        fi
        if [ -z "${SLOT_RUN[$i]}" ] && [ ${#pending[@]} -gt 0 ]; then
            if start_next "$i"; then
                waiting=""
            elif [ "$WHY" != "$waiting" ]; then
                echo "   waiting to start ${pending[*]}: $WHY"
                waiting=$WHY
            fi
        fi
    done
    busy=""
    for i in $(seq 0 $((slots - 1))); do [ -z "${SLOT_RUN[$i]}" ] || busy=1; done
    [ -n "$busy" ] || [ ${#pending[@]} -gt 0 ] || break
    # Nothing of this script's runs, and for a minute the caps have left no room: other work holds the
    # machine.
    if [ -z "$busy" ] && [ ${#pending[@]} -gt 0 ]; then
        idle_without_room=$((idle_without_room + 1))
        if [ "$idle_without_room" -ge 12 ]; then
            echo "!! not starting ${pending[*]}: $WHY" >&2
            failed+=("${pending[@]}")
            break
        fi
    else
        idle_without_room=0
    fi
    sleep 5
done

echo "== passed: ${passed[*]:-none}; failed: ${failed[*]:-none}"
if [ -d "$OUT/evidence/$RUN_STAMP" ]; then
    echo "== evidence of this run's failures:"
    find "$OUT/evidence/$RUN_STAMP" -mindepth 2 -maxdepth 2 -type d | sort | sed "s|^$ROOT/|    |"
fi
[ ${#failed[@]} -eq 0 ]
