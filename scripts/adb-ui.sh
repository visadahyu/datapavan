# Shared helpers for the adb-driven checks and the Google Play readers. Sourced, not executed.
# They read the screen through uiautomator, so they need no test framework in the app.

# The real-apps lab (scripts/real-apps/device.py) names /data/local/tmp, which no app can read, in DATAPAVAN_UI_DUMP.
DUMP=${DATAPAVAN_UI_DUMP:-/sdcard/datapavan-ui.xml}

# True on an emulator, which holds nothing of anyone's.
is_emulator() {
    [ "$(adb shell getprop ro.boot.qemu | tr -d '\r')" = 1 ] || [ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1 ]
}

# The device's API level (ro.build.version.sdk), read once per device and kept in DEVICE_SDK, for the helpers below that
# read Android 10 and 11 apart where they print what the harness reads in another form (2026-12-09, seen on
# dp-api29/dp-api30). Called in the script's own shell, not inside $(...), the read is kept for the next call.
device_sdk_read() {
    [ -n "${DEVICE_SDK:-}" ] && [ "${DEVICE_SDK_SERIAL-}" = "${ANDROID_SERIAL:-}" ] && return 0
    DEVICE_SDK=$(adb shell getprop ro.build.version.sdk </dev/null 2>/dev/null | tr -d '\r') || DEVICE_SDK=""
    [[ $DEVICE_SDK =~ ^[0-9]+$ ]] || { DEVICE_SDK=""; return 1; }
    DEVICE_SDK_SERIAL=${ANDROID_SERIAL:-}
}

# True when the device's API level is below $1. False where it cannot be read: the harness then reads Android as it
# does on Android 12 and later.
sdk_below() {
    device_sdk_read || return 1
    [ "$DEVICE_SDK" -lt "$1" ]
}

# Waits up to $1 seconds for the device to answer adb again after it dropped off ("adb: device offline", CI,
# 2026-11-19, docs/ci-flakes.md), and says how long it has been up, so that a run tells a dropped connection
# from a restart of the emulator.
device_back() {
    timeout "$1" adb wait-for-device >/dev/null 2>&1 || return 1
    echo "  the device answers again; up $(adb shell cat /proc/uptime 2>/dev/null | cut -d' ' -f1 | cut -d. -f1) s"
    device_story
}

# What the device was doing when it dropped off, told on the run: its memory, and the crashes, kills and hangs
# Android logged last. The emulator's own logs, never a phone's: there they name other apps, so a phone tells its memory
# only (verify-network.sh, which runs on phones too, reads through adb_again).
device_story() {
    echo "  memory: $(adb shell cat /proc/meminfo 2>/dev/null | tr -d '\r' |
        awk '/^(MemTotal|MemAvailable|SwapFree):/ {printf "%s %s kB; ", $1, $2}')"
    is_emulator || return 0
    adb shell logcat -d -b crash -t 20 2>/dev/null | tr -d '\r' | sed 's/^/  crash: /' || true
    adb shell logcat -d -b main,system -t 2000 2>/dev/null | tr -d '\r' |
        grep -E 'lowmemorykiller|Watchdog|ANR in|FATAL EXCEPTION|Kill .*adj|Killing ' | tail -15 | sed 's/^/  log: /' || true
}

# Runs adb with its arguments; when the device stopped answering, waits for it, says what it was doing, and runs
# the command once more, so that a dropped connection is waited for and told instead of ending a check that runs
# under set -e without a word (CI, 2026-11-19, docs/ci-flakes.md). What it tells goes to stderr, so that its output
# is the command's alone, as a read into a variable or a file needs, and is not lost where that output is discarded.
adb_again() {
    adb "$@" && return 0
    echo "  adb $* got no answer from the device: waiting for it" >&2
    device_back 120 >&2 || { echo "the device did not answer adb again within 120 s" >&2; return 1; }
    adb "$@"
}

# True when adb's shell answered as root twice, a second apart. On both of the runs below the connection to the new adbd
# was made, dropped and made again half a second later (its log: "host-14", then "host-20: already offline"), so one
# answer can come just before a drop.
adb_root_answers() {
    [ "$(timeout 10 adb shell id -u </dev/null 2>/dev/null | tr -d '\r')" = 0 ] || return 1
    sleep 1
    [ "$(timeout 10 adb shell id -u </dev/null 2>/dev/null | tr -d '\r')" = 0 ]
}

# Has the device's adbd run as root, on an image that allows it, and returns once its shell answers as root: asked up to
# three times, 20 s of waiting each. What `adb root` itself returns decides nothing: adbd ends its own connection to
# start anew, and the client can meet that end as an error while adbd does as asked (CI runs 51237755030 and
# 51278494701, Android 15: "adbd restarting as root" in the log, and the check ended on the client's status before the
# new adbd was connected). A build that says it cannot run adbd as root is refused at once. The client's last word is kept
# in ADB_ROOT_SAID, for the caller's failure.
ADB_ROOT_SAID=""
adb_as_root() {
    local status
    for _ in 1 2 3; do
        status=0
        ADB_ROOT_SAID=$(timeout 30 adb root </dev/null 2>&1 | tr -d '\r' | paste -sd ' ') || status=$?
        case $ADB_ROOT_SAID in *"cannot run as root in production builds"*) return 1 ;; esac
        if within 20 adb_root_answers; then
            [ "$status" = 0 ] || echo "  note: adb root returned $status (\"$ADB_ROOT_SAID\"), and adbd runs as root all the same" >&2
            return 0
        fi
    done
    return 1
}

# Runs the command after $1 until it succeeds, once a second for up to $1 seconds, and fails if it never
# does: a check reads a state only once it has had time to arrive, instead of after a fixed sleep. The
# caller's failure message names what was waited for. Only for what must become true: a check that
# something must not happen keeps its fixed window.
within() {
    local deadline=$((SECONDS + $1))
    shift
    until "$@"; do
        [ "$SECONDS" -lt "$deadline" ] || return 1
        sleep 1
    done
}

# Ends the process $2 of the package $1 with SIGKILL, as Android's low-memory killer ends a process: through run-as, as
# the app itself; where SELinux refuses run-as that signal, through su, which the userdebug images have. Android 10 and
# 11 refuse it ("avc: denied { sigkill } ... scontext=u:r:runas_app tcontext=u:r:untrusted_app", 2026-12-09, seen on
# dp-api30); 12 and later allow it. Fails where neither may.
kill_app_process() {
    adb shell run-as "$1" kill -9 "$2" </dev/null 2>/dev/null && return 0
    adb shell su 0 kill -9 "$2" </dev/null 2>/dev/null
}

# Whether the process $2 of the package $1 is gone for Android too: out of the list of processes, and out of the activity manager's own. It hears of a
# death some 50 ms after the process went, and a screen started in between is sent to the dead process twice and then given up, its task with it, so that
# the home screen stays ("Second failure launching ..., giving up", Android 10, CI run 53196155096). A dump that was not written says nothing.
process_over() {
    local known
    [ "$(adb shell pidof "$1" </dev/null | tr -d '\r')" != "$2" ] || return 1
    known=$(adb shell dumpsys activity processes </dev/null | tr -d '\r')
    [ -n "$known" ] && ! grep_whole -qF " $2:$1" <<<"$known"
}

# Ends the network process of Datapavan Advanced ($1) the same way and waits until it is gone, its tunnel with it. A tunnel that
# was meant to run is back in a new process a second or two later (ADR 0034, amended on 2026-12-22), so the moment without the
# VPN may pass between two looks, and is not waited for.
end_network_process() {
    local pid
    pid=$(adb shell pidof "$1:network" </dev/null | tr -d '\r')
    [ -n "$pid" ] || { echo "end_network_process: no process of the network part's" >&2; return 1; }
    kill_app_process "$1" "$pid" || { echo "end_network_process: the process $pid could not be killed" >&2; return 1; }
    within 20 network_process_other "$1" "$pid" || { echo "end_network_process: the process $pid is still there" >&2; return 1; }
}
network_process_other() { [ "$(adb shell pidof "$1:network" </dev/null | tr -d '\r')" != "$2" ]; }

# `adb shell am start -W` with the arguments given, bounded at 60 s: on Android 11 a start that drew no window, and so
# wrote no "Displayed" line, waited for ever (2026-12-09, seen on dp-api30). After 60 s it says so on stderr and returns 0:
# each caller then waits for what the start was for (a fixture's "done", a screen's id, the tunnel). Otherwise its
# status is the start's.
start_w() {
    local status=0 arg component="" next=""
    timeout -k 5 60 adb shell am start -W "$@" </dev/null || status=$?
    case $status in
        124 | 137)
            # The component alone: the extras can hold a lab's password.
            for arg in "$@"; do
                [ "$next" = 1 ] && { component=$arg; break; }
                [ "$arg" = -n ] && next=1
            done
            echo "am start -W ${component:-(an action)} did not return within 60 s; going on" >&2
            return 0
            ;;
    esac
    return "$status"
}

# The log a check clears, and the crashes it reads (docs/ci-flakes.md, "A check keeps the crash buffer"). adb logcat -c
# with no buffer named clears main, system and crash: a crash before the clear is gone, from the check and from its
# evidence, and a check that reads only its own tags never sees it. On 2026-12-03 the network part crashed in
# verify-dns.sh, whose lookups then ran a bare logcat -c: the crash's stack was lost, and the crash was found only from
# the activity manager's am_crash line in the evidence's events buffer (CI run 47075547223); clearing main alone was
# the fix.
#
# Clears the main buffer, where the apps' own tags write, or the buffers named in $1 (as main,system); never crash, nor
# the lists that hold it (all, default), for which it says so and returns 2. scripts/check.sh fails on any other
# logcat -c in scripts/.
#
# A cleared buffer is not always empty: on the Android 11 image `logcat -b main -c` left its last 1-2 s of lines, and a
# fixture's "done" or "lookup" line of the step before was read as this step's (2026-12-09, seen on dp-api30). So before
# it clears main, it keeps in LOG_CLEARED_AT the time of the newest line main holds (log_newest), and tag_log reads only
# the lines after it.
clear_log() {
    local buffers=${1:-main} buffer
    for buffer in ${buffers//,/ }; do
        case $buffer in
            crash | all | default)
                echo "clear_log: the crash buffer is never cleared ('$buffers'); read it from a mark (log_mark, crashes_since)" >&2
                return 2
                ;;
        esac
    done
    case ,$buffers, in *,main,*) LOG_CLEARED_AT=$(log_newest main) ;; esac
    # Android 10's logd refuses a clear now and then ("failed to clear the 'main' log", exit 1; 2026-12-09, dp-api29's
    # profile shard): one more try, and then the lines stay, which tag_log leaves out by the mark above. Only main is
    # cleared in scripts/, so that mark always stands.
    adb logcat -b "$buffers" -c </dev/null 2>/dev/null || adb logcat -b "$buffers" -c </dev/null 2>/dev/null || true
}

# The time of the newest of the last 200 lines of the buffer $1, as logcat -v epoch writes it (seconds.milliseconds), or 0
# when it holds none or cannot be read. A line written after it is later than it; the newest of 200, not the last line,
# since writers' lines can reach the buffer a little out of their order.
log_newest() {
    local log
    log=$(adb logcat -d -b "$1" -v epoch -t 200 </dev/null 2>/dev/null) || log=""
    tr -d '\r' <<<"$log" | awk '$1 ~ /^[0-9]+\.[0-9]+$/ && (newest == "" || $1 + 0 > newest + 0) { newest = $1 }
        END { print (newest == "" ? 0 : newest) }'
}

# The messages the tag $1 wrote since this shell's last clear_log (LOG_CLEARED_AT, all of them when there was none), one
# a line, the tag and what precedes it dropped: a fixture's lines of this step alone, also where the clear left lines
# of the step before (clear_log).
tag_log() {
    local log
    log=$(adb logcat -d -v epoch -s "$1" </dev/null) || return
    tr -d '\r' <<<"$log" | awk -v mark="${LOG_CLEARED_AT:-0}" '$1 ~ /^[0-9]+\.[0-9]+$/ && $1 + 0 > mark + 0' |
        sed -n "s/.*$1: //p"
}

# The isolated parser processes (ADR 0045, decision 9) of the package $1 that Android started since the mark $2
# (log_mark), as "pid uid" lines, from the activity manager's am_proc_start lines in the events buffer ([user, pid, uid,
# process name, ...]), which every version writes alike. `dumpsys activity exit-info` does not serve: Android 10 has
# none, and Android 11 prints each of its fields on a line of its own (2026-12-09, seen on dp-api29/dp-api30). Only
# $1's own process $1:parser, not another package's whose name starts with $1's. Returns 2 when the buffer cannot be
# read.
parser_starts() {
    local log name=${1//./\\.}
    log=$(adb_again logcat -d -b events -T "$2" </dev/null 2>/dev/null) || return 2
    # An isolated service's process is named "<package>:parser:<the service's class>" (seen on Android 10, 2026-12-09).
    tr -d '\r' <<<"$log" | sed -n "s/.* am_proc_start: \[[0-9]*,\([0-9]*\),\([0-9]*\),$name:parser\(:[^,]*\)\{0,1\},.*/\1 \2/p" | sort -u
}

# The device's time now, in the form logcat -T takes and CHECK_SINCE has with .000 (seconds since 1970; toybox's date
# has whole seconds): a read from it holds the lines since then, with those of the mark's own second, which only makes
# a check stricter. A time rather than a count of lines: it holds across a restart of the device, whose buffers start
# empty, and across a full crash buffer that drops its oldest lines.
log_mark() {
    local now
    now=$(adb shell date +%s </dev/null 2>/dev/null | tr -d '\r') || now=""
    [[ $now =~ ^[0-9]+$ ]] || { echo "log_mark: the device's clock could not be read ('$now')" >&2; return 1; }
    printf '%s.000\n' "$now"
}

# The lines of a crash of package $1's own processes, $1 itself or one of its own as $1:network, and of no other
# package's, though its name starts with $1's (Advanced's starts with Basic's, the fixtures' with both): Java's
# "Process: <name>, PID: n" and a native crash's ">>> <name> <<<", the name's dots taken as dots.
crash_pattern() {
    local name=${1//./\\.}
    printf 'Process: %s(:[^,]*)?, PID|>>> %s(:[^ ]*)? <<<\n' "$name" "$name"
}

# The crash buffer since the mark $1 (log_mark), through adb_again, which waits once for a device that stopped
# answering; returns 2 when it still cannot be read, so that a device that does not answer is not read as one with no
# crash.
crash_log_since() {
    local log
    log=$(adb_again logcat -d -b crash -T "$1" </dev/null 2>/dev/null) ||
        { echo "the crash buffer could not be read" >&2; return 2; }
    tr -d '\r' <<<"$log"
}

# The crash buffer's lines since the mark $1 that name a crashing process of the package $2 ($PKG by default)
# (crash_pattern); nothing when there are none; 2 when the buffer cannot be read.
crashes_since() {
    local mark=${1:-} pkg=${2:-${PKG:-}} log
    [ -n "$mark" ] && [ -n "$pkg" ] || { echo "crashes_since: no mark or no package" >&2; return 2; }
    log=$(crash_log_since "$mark") || return 2
    grep -E -- "$(crash_pattern "$pkg")" <<<"$log" || true
}

# Whether the package $2 ($PKG by default) did not crash since the mark $1. When it did, prints each crash's block on
# stderr and returns 1. Returns 2, saying why, when its crashes cannot be read: no mark, the device's clock not read or
# now before the mark (one restarted with a wrong clock), or the buffer not read. crash_said words the failure.
no_crash_since() {
    local mark=${1:-} pkg=${2:-${PKG:-}} now log
    [[ $mark =~ ^[0-9]+\.[0-9]{3}$ ]] || { echo "no_crash_since: no mark from log_mark ('$mark')" >&2; return 2; }
    now=$(adb_again shell date +%s </dev/null 2>/dev/null | tr -d '\r') || now=""
    if ! [[ $now =~ ^[0-9]+$ ]] || [ "$now" -lt "${mark%%.*}" ]; then
        echo "no_crash_since: the device's clock ('$now') is not after the mark ($mark): its crashes cannot be read from it" >&2
        return 2
    fi
    log=$(crash_log_since "$mark") || return 2
    grep -qE -- "$(crash_pattern "$pkg")" <<<"$log" || return 0
    echo "$pkg crashed since the device's time ${mark%%.*} ($(date -u -d "@${mark%%.*}" '+%T UTC' 2>/dev/null || echo "$mark")):" >&2
    grep -E -B 2 -A 8 -- "$(crash_pattern "$pkg")" <<<"$log" | head -40 | sed 's/^/  crash: /' >&2 || true
    return 1
}

# Whether Android ended no process of the package $2 ($PKG by default), itself or one of its own as $2:network, for a
# synchronous binder call that reached it while Android's freezer held it, since the mark $1 (log_mark). AOSP's
# CachedAppOptimizer ends such a process at its next thaw from Android 12, where the freezer runs, with the reason
# "Sync transaction while in frozen state", and, by default in Android 14's newest release and in 15, 16 and 17, also while
# it is still frozen, looked for every ten seconds at most, with "Sync transaction while frozen": either is the
# events buffer's am_kill. The network part once read the audit's scan by such a call (ScanShare, BH1 unit 3); it asks
# one way now. Returns 1 naming each end and the binder errors Android logged with the caller's name, 2 saying so where
# the events buffer could not be read, which says nothing either way (BH1 unit 3's review, major 2).
no_frozen_sync_kill_since() {
    local mark=${1:-} pkg=${2:-${PKG:-}} events ends name
    [[ $mark =~ ^[0-9]+\.[0-9]{3}$ ]] || { echo "no_frozen_sync_kill_since: no mark from log_mark ('$mark')" >&2; return 2; }
    events=$(adb_again logcat -d -b events -T "$mark" </dev/null 2>/dev/null) ||
        { echo "the events buffer could not be read, so an end of $pkg for a call while frozen cannot be ruled out" >&2; return 2; }
    name=${pkg//./\\.}
    ends=$(tr -d '\r' <<<"$events" | grep -E "am_kill *: \[[0-9]+,[0-9]+,$name(:[^,]*)?," |
        grep -E 'Sync transaction while (in )?frozen' | sed 's/^[0-9-]* //' | cut -c1-160 || true)
    [ -z "$ends" ] && return 0
    echo "Android ended a process of $pkg for a synchronous call that reached it while frozen: $(tr '\n' ';' <<<"$ends") callers: $(adb logcat -d -b system -T "$mark" </dev/null 2>/dev/null | tr -d '\r' | grep -E 'sent binder code [0-9]+ with flags [0-9]+ and got error -2147483646' | sed 's/.*ActivityManager: //' | cut -c1-160 | tr '\n' ';' || true)" >&2
    return 1
}

# Whether, since the mark $1 (log_mark), Android's Keystore refused to make a key that needs an unlocked phone
# (setUnlockedDeviceRequired) because the phone has no screen lock: Android 12 to 14 encrypt such a key under the user's
# screen-lock key, which exists only while a screen lock does, and keystore2 then logs "User ECDH key missing" (CI's
# Android 12 and 14 images, run 49556583015: the connection log's key and the configurations' key B). Android 15 made such
# keys work with no screen lock. Only on API levels 31 to 34, as Android's own line says it; false anywhere else.
keystore_refused_unlocked_key_since() {
    local sdk log
    sdk=$(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')
    [ "$sdk" -ge 31 ] && [ "$sdk" -le 34 ] || return 1
    log=$(adb logcat -d -T "$1" </dev/null 2>/dev/null | tr -d '\r') || return 1
    grep -q 'keystore2.*User ECDH key missing' <<<"$log"
}

# Whether Android lists no screen of the package $1 ($PKG by default) in any task. The dump is read whole before it is
# searched: under pipefail, a grep -q that stops at its first match ends the pipe's writer with SIGPIPE, and the pipe's
# failure then read as "none listed" (BH1 unit 3's review, minor 10). Only the tasks' own lists count, their
# "* Hist #N: ActivityRecord{...}" lines: the same dump keeps the screens of a rotation in its RotationHistory
# ("source=ActivityRecord{...}") long after they are gone, which on gate2's run 50513032917 (Android 14 and 15) held
# clear_data 10 s after verify-activity.sh's and verify-onboarding.sh's rotations and failed it.
no_screen_listed() {
    local dump
    dump=$(adb shell dumpsys activity activities </dev/null 2>/dev/null | tr -d '\r') || return 1
    ! grep -qE "\* Hist +#[0-9]+: ActivityRecord\{[0-9a-f]+ u0 ${1:-$PKG}/" <<<"$dump"
}

# Before a screen of the package $1 ($PKG by default) is started after a force-stop or a clear: while no process of it
# runs, waits at most 10 s until Android lists no screen of it. Android ends the old tasks a moment after a force-stop,
# and on Android 14 a removal that timed out killed the process just started for the new task ("Destroy timeout of
# remove-task", "Killing ... remove task"), so that the new screen stayed on its splash with no process (dp-api34 and
# CI's Android 14, 2026-12-15: verify-profile.sh's start, verify-onboarding.sh's start after a clear). That removal was a
# clear's, whose kill can come up to a second after the old screens have gone, which no wait here sees: the checks clear
# through clear_data, below, so that a clear arms no such kill (CI run 50500354366).
old_screens_gone() {
    local pkg=${1:-$PKG}
    [ -z "$(adb shell pidof "$pkg" "$pkg:network" </dev/null | tr -d '\r')" ] || return 0
    within 10 no_screen_listed "$pkg" || echo "note: Android still lists a screen of $pkg 10 s after its processes ended" >&2
}

# Whether Android lists a task of the package $1 in Recents that is not excluded.
in_recents() {
    local line flags
    # Each task's base intent, "intent={flg=0x... cmp=PACKAGE/...}" on Android 10 to 17, with "act=... cat=[...]" before the flags
    # where the launcher's icon began the task: a task of the package counts unless its flags hold
    # FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS (0x00800000), which setExcludeFromRecents sets (scripts/in-recents-test.sh).
    while IFS= read -r line; do
        case $line in *"intent={"*"cmp=$1/"*) ;; *) continue ;; esac
        flags=$(sed -n 's/.*intent={\([^}]* \)\{0,1\}flg=\(0x[0-9a-f]*\) .*/\2/p' <<<"$line")
        [ -z "$flags" ] && return 0
        [ $((flags & 0x00800000)) -eq 0 ] && return 0
    done < <(adb shell dumpsys activity recents </dev/null | tr -d '\r')
    return 1
}

# The screen's broadcasts Android holds for a process of the package $1, one line "PID:PROCESS ACTION" each (SCREEN_OFF or
# SCREEN_ON), as its activity manager's per-process queues list them (`dumpsys activity broadcasts`; "DEFERRED" there).
# From Android 14 on, Android holds them for a cached process until the process is active again, a process of its UID in
# front, or until a dump of a service lifts its freezer for a moment (logged as "freezer override"); this read lifts
# nothing (seen on dp-api35-ci, 2026-12-13). Releases before 14 hold none, and list no such queues. Fails where the dump
# cannot be read, which is never read as nothing held.
held_screen_broadcasts() {
    local queues
    queues=$(adb shell dumpsys activity broadcasts </dev/null) && [ -n "$queues" ] || return 1
    tr -d '\r' <<<"$queues" | awk -v pkg="$1" '
        /^  .*Per-process queues:$/ { queues = 1; next }
        queues && /^  [^ ]/ { queues = 0 }
        queues && /^    [0-9a-f]+ [0-9]+:/ { split($2, path, "/"); process = path[1]; split(process, name, ":"); mine = name[2] == pkg }
        queues && mine && match($0, /android\.intent\.action\.SCREEN_(ON|OFF)/) { print process " " substr($0, RSTART + 22, RLENGTH - 22) }'
}
# Whether Android's freezer holds the process $1 (a pid) now, as its activity manager's list of processes says; a read
# that lifts nothing, as a dump of a service would.
frozen() {
    adb shell dumpsys activity processes </dev/null | tr -d '\r' |
        awk -v pid="$1" '/^  [^ ]/ { mine = 0 } /^  \*[A-Z]+\* UID / { mine = index($0, " " pid ":") > 0 } mine && /isFrozen=true/ { found = 1 } END { exit !found }'
}

# Clears the data of the package $1 ($PKG by default) only once Android lists no screen of it: the package is
# force-stopped, its screens let go (no_screen_listed, at most 10 s), then cleared. A clear removes the package's tasks
# and ends its processes, and where a task's top screen is still closing, finishing and never stopped, as the screen in
# front is for a moment after a force-stop or an install, Android puts the kill off for one second and then ends every
# process of the package that runs (AOSP's ActivityTaskSupervisor.cleanUpRemovedTask, KILL_TASK_PROCESSES_TIMEOUT_MS
# 1000, "Destroy timeout of remove-task"), a process started for a new screen in that second among them, also once the
# old task has gone, so that no wait before the start can see it. On CI run 50500354366 (Android 14) verify-profile.sh's
# clear came at 12:28:58.037 while the network screen force-stopped at 57.907 was still closing, the task left at
# 58.234, the next start came at 58.988 with no screen of the app listed, and at 59.040 Android killed the network
# process started 22 ms before. With no screen listed, the clear's removal finds none and ends the processes at once,
# and none runs. Returns 1, saying why on stderr, where a screen stays listed or the clear fails. Called in a condition,
# so each step's status is read here: set -e does not reach inside it.
clear_data() {
    local pkg=${1:-$PKG}
    adb shell am force-stop "$pkg" </dev/null || { echo "clear_data: the force-stop of $pkg failed" >&2; return 1; }
    within 10 no_screen_listed "$pkg" ||
        { echo "clear_data: Android still lists a screen of $pkg 10 s after its force-stop; its data is not cleared" >&2; return 1; }
    adb shell pm clear "$pkg" >/dev/null </dev/null || { echo "clear_data: pm clear $pkg failed" >&2; return 1; }
}

# The window manager's dump as it stands now: `dumpsys window` with its first section left out, the window state Android
# saved at its last ANR ("WINDOW MANAGER LAST ANR"), which holds the mCurrentFocus= of that moment. After any ANR since
# the boot, the first mCurrentFocus= of the whole dump is that one, a window that may no longer exist: on CI run
# 50055542414 (Android 14) the memory measure read a launcher's window that neither the windows' list nor the check's log
# held, for 10 s after the audit had taken the focus, and failed. Every reading of the window in front goes through it.
# The saved state holds a header of its own, "WINDOW MANAGER DISPLAY CONTENTS", above its displays' dump with their
# focus of then (AOSP's saveANRStateLocked ends with RootWindowContainer.dumpDisplayContents), so only another section's
# header ends it, the policy's, which comes next: on CI run 50472434552 (Android 14) a skip that ended at that header read
# the launcher's focus of the ANR for 10 s while SetupActivity had held the focus since 12:17:09.911.
window_dump_now() {
    { adb shell dumpsys window </dev/null 2>/dev/null || true; } | tr -d '\r' |
        awk '/^WINDOW MANAGER LAST ANR/ { skip = 1; next }
            skip && /^WINDOW MANAGER / && !/^WINDOW MANAGER DISPLAY CONTENTS/ { skip = 0 }
            !skip'
}

# True when the activity $1, "package/class" with the class in full, is stopped or gone: the activity manager's history
# holds it only as stopped or being destroyed. Read whole: under pipefail, a grep -q that stops reading early fails the
# pipe. Android stops the screen under a new one only once the new one is idle, so a screen left by Home or by another
# app's screen can stay started, paused, for seconds; one brought back before its stop resumes with no new start
# (verify-identity.sh, verify-tool-port.sh: CI run 50055542414, Android 10, a screen back one second after Home).
activity_stopped() {
    local pkg=${1%%/*} class=${1#*/} activities
    case $class in "$pkg".*) class=${class#"$pkg"} ;; esac
    activities=$(adb shell dumpsys activity activities </dev/null | tr -d '\r') || return 1
    [ -n "$activities" ] || return 1
    awk -v want=" $pkg/$class " '
        /\* Hist +#[0-9]+: ActivityRecord\{/ { mine = index($0, want) > 0; next }
        mine && $1 ~ /^state=/ {
            if ($1 != "state=STOPPED" && $1 != "state=DESTROYING" && $1 != "state=DESTROYED") started = 1
            mine = 0
        }
        END { exit started }' <<<"$activities"
}

# A check's failure for no_crash_since's status $1, the check $2 and the package $3: a crash, or a crash buffer that
# could not be read, which says nothing either way.
crash_said() {
    if [ "$1" = 2 ]; then
        echo "$2: the crash buffer could not be read, so a crash of $3 during the check cannot be ruled out"
    else
        echo "$2: $3 crashed during the check"
    fi
}

# The evidence of a failure (docs/ci-flakes.md, "What a failed check keeps"). An emulator check of the shards opts in by
# calling check_evidence_on CLEANUP where it set "trap CLEANUP EXIT" before. Nothing of it runs when this file is
# sourced, so the scripts that only source these helpers (the Google Play readers, the measures, the labs) keep their
# own shell as it was. The call first waits for the device, at most 60 s, so that whether it is an emulator, and its
# clock, are read once it answers (several checks, as smoke.sh, wait for it only later). From that call on:
# - a stop under set -e that no fail reached prints "CHECK STOPPED: <script>:<line>: <command> (exit n)" and the call
#   stack, once, at the command that stopped the check (the network shard's first run on 2026-11-26 ended with no word).
#   With set -E, bash runs the ERR trap also inside $(...), <<<, a pipeline or ( ... ), and inside a condition's
#   subshells, where nothing stops: the trap returns at once unless it runs in the check's own shell, with errexit on,
#   before the check exits, so a failure that is waited for or handled prints nothing;
# - every end but a pass (a fail, such a stop, a direct exit, set -u, an arithmetic error, a TERM or an INT) keeps the
#   evidence of the device's state at that moment (keep_evidence); the check's cleanup runs after it, and the check
#   exits with the status it had.
# A check that reads the device's day calls check_day_guard right after it.
check_evidence_on() {
    CHECK_CLEANUP=${1:-}
    CHECK_SCRIPT="$(cd "$(dirname "$0")" && pwd)/$(basename "$0")"
    CHECK_SCRIPT=${CHECK_SCRIPT#"${ROOT:-}/"}
    CHECK_BEGAN=$SECONDS
    # A device that does not answer within 60 s is left to the check's own wait or failure.
    timeout 60 adb wait-for-device </dev/null >/dev/null ||
        echo "adb found no single device to wait for, or it did not answer within 60 s; the check goes on" >&2
    # What it keeps, it keeps on an emulator only, which holds nothing of anyone's: on a phone, the log, the windows and
    # the screen hold other apps' data.
    CHECK_EVIDENCE=""
    if is_emulator; then CHECK_EVIDENCE=1; fi
    # The device's clock at the start, for the log's lines since then; toybox's date has whole seconds.
    CHECK_SINCE=$(adb shell date +%s </dev/null 2>/dev/null | tr -d '\r') || CHECK_SINCE=""
    [[ $CHECK_SINCE =~ ^[0-9]+$ ]] || CHECK_SINCE=""
    set -E
    trap 'check_stopped $? "$LINENO" "$BASH_COMMAND"' ERR
    trap 'CHECK_SIGNAL=TERM; exit 143' TERM
    trap 'CHECK_SIGNAL=INT; exit 130' INT
    trap 'check_exit $?' EXIT
}

# The device's day must not end while the check runs: the connection log files its records by the device's local day,
# and an app's history opens at it, so a check whose flow crosses the device's midnight cannot be read (the network
# shard, 2026-11-27, run across local midnight: one record of a connection, not two). The runner and CI boot the
# emulator in the zone that puts its local time near midday (scripts/emulator-shard.sh zone); a check run on another
# device fails here, named, rather than falsely later. Called right after check_evidence_on by the checks that read the
# device's day (verify-activity.sh, verify-log.sh, verify-chain.sh, verify-proxies.sh: the log's today); the others
# run at any hour.
check_day_guard() {
    local clock left
    clock=$(adb shell date +%H:%M:%S </dev/null 2>/dev/null | tr -d '\r') || clock=""
    if ! [[ $clock =~ ^([0-9][0-9]):([0-9][0-9]):([0-9][0-9])$ ]]; then
        CHECK_FAILED=no-clock
        echo "CHECK FAILED: $CHECK_SCRIPT: the device's clock could not be read ('$clock')" >&2
        exit 1
    fi
    left=$((86400 - 10#${BASH_REMATCH[1]} * 3600 - 10#${BASH_REMATCH[2]} * 60 - 10#${BASH_REMATCH[3]}))
    if [ "$left" -lt 7200 ]; then
        CHECK_FAILED=day-ends
        echo "CHECK FAILED: $CHECK_SCRIPT: the device's day ends in $((left / 60)) minutes: a run across it cannot be read (it is $clock there; scripts/emulator-shards.sh boots an emulator at its midday)" >&2
        exit 1
    fi
}

# The path $1 of a script as this run prints it: from the repository's root, so that no machine's path appears.
check_where() {
    case $1 in
        "$0") printf '%s\n' "${CHECK_SCRIPT:-$1}" ;;
        "${ROOT:-/nowhere}"/*) printf '%s\n' "${1#"$ROOT/"}" ;;
        *) printf '%s\n' "$1" ;;
    esac
}

# The ERR trap: says where a stop under set -e happened, with its status $1, line $2 and command $3, and the functions
# it was in. Only in the check's own shell, with errexit on, before it exits; it does not exit itself.
check_stopped() {
    [ "$BASHPID" = "$$" ] && [[ $- == *e* ]] && [ -z "${CHECK_EXITING:-}" ] || return 0
    local i
    CHECK_STOP="$(check_where "${BASH_SOURCE[1]}"):$2: $3 (exit $1)"
    echo "CHECK STOPPED: $CHECK_STOP" >&2
    for ((i = 1; i < ${#FUNCNAME[@]} - 1; i++)); do
        echo "  in ${FUNCNAME[i]}, called at $(check_where "${BASH_SOURCE[i + 1]}"):${BASH_LINENO[i]}" >&2
    done
}

# Called first by a check's fail with its message: the evidence's label (the message's first words) and where the
# check failed.
check_failed() {
    CHECK_FAILED_MESSAGE=$*
    CHECK_FAILED_AT="$(check_where "${BASH_SOURCE[2]:-$0}"):${BASH_LINENO[1]:-?}"
    CHECK_FAILED=$(printf '%s' "$*" | tr 'A-Z' 'a-z' | tr -cs 'a-z0-9' '-' | cut -c1-40 | sed 's/^-*//; s/-*$//') || CHECK_FAILED=""
    CHECK_FAILED=${CHECK_FAILED:-failed}
}

# The EXIT trap, with the check's status $1: keeps the evidence of anything but a pass, then runs the check's cleanup
# (CHECK_CLEANUP, which a check whose cleanup grows on the way sets anew), then exits with that status.
check_exit() {
    local status=$1
    CHECK_EXITING=1
    [ -z "${CHECK_SIGNAL:-}" ] || [ "$status" != 0 ] || status=143
    if [ "$status" != 0 ]; then
        # A second signal while the evidence is kept does not cut it short: its 25 s are bounded.
        trap 'CHECK_SIGNAL=${CHECK_SIGNAL:-TERM}' TERM
        trap 'CHECK_SIGNAL=${CHECK_SIGNAL:-INT}' INT
        keep_evidence "${CHECK_FAILED:-${CHECK_SIGNAL:-stopped}}" "$status" || true
        trap 'exit 143' TERM
        trap 'exit 130' INT
    fi
    if [ -n "${CHECK_CLEANUP:-}" ]; then "$CHECK_CLEANUP"; fi
    exit "$status"
}

# adb with its arguments, given at most $1 seconds and no more than is left of keep_evidence's time.
evidence_adb() {
    local most=$1 left=$((CHECK_KEEP_UNTIL - SECONDS))
    shift
    [ "$left" -gt 0 ] || return 1
    if [ "$left" -lt "$most" ]; then most=$left; fi
    timeout -k 1 "$most" adb "$@" </dev/null 2>/dev/null
}

# Keeps the evidence of the check's failure, labelled $1, with its status $2, in $EVIDENCE_DIR/<script>-<n>-<label>/:
# what ended it and where (what.txt); the check's last screen dump and a fresh one; a screencap (black where a protected
# window is on top, which shows that too); the task stack with the resumed activity, and the windows with the focus
# (focus.txt holds their lines); the network part's own dump, when Advanced is installed; the log since the check began,
# with the events buffer, which records each activity resumed and finished; the device's memory and last crashes
# (device_story); the check's own folder of screen dumps, if it named one in CHECK_DUMPS, its dumps only; and the files of
# its own that it named in the array CHECK_KEEPS, the last 2 MB of each, as what a server of the lab recorded. Only on an
# emulator, only with EVIDENCE_DIR set (scripts/emulator-shard.sh sets it), at most five failures of a script in one
# folder, gzipped (the log cut at 6 MB before gzip, a screencap about 1.5 MB, the dumps' folder about 3 MB at worst). It
# never stops the check: it runs as "|| true", once, with nothing piped into grep -q, and each adb call is bounded, the
# whole within 25 s, so that it ends inside the 35 s the runner gives a shard it stopped before it kills its group.
keep_evidence() {
    [ -z "${CHECK_KEEPING:-}" ] || return 0
    CHECK_KEEPING=1
    [ -n "${CHECK_EVIDENCE:-}" ] && [ -n "${EVIDENCE_DIR:-}" ] || return 0
    local label=$1 status=$2 name dir n file advanced=org.visadahyu.datapavan.advanced
    CHECK_KEEP_UNTIL=$((SECONDS + 25))
    name=$(basename "${CHECK_SCRIPT:-$0}")
    mkdir -p "$EVIDENCE_DIR" || return 0
    n=$(find "$EVIDENCE_DIR" -mindepth 1 -maxdepth 1 -type d -name "$name-*" | wc -l)
    if [ "$n" -ge 5 ]; then
        echo "evidence: five failures of $name are kept in $(check_where "$EVIDENCE_DIR") already; not this one" >&2
        return 0
    fi
    dir="$EVIDENCE_DIR/$name-$((n + 1))-$label"
    mkdir -p "$dir" || return 0
    {
        echo "check: ${CHECK_SCRIPT:-$0}"
        echo "end: $label, exit $status${CHECK_SIGNAL:+, after a $CHECK_SIGNAL}"
        [ -z "${CHECK_FAILED_MESSAGE:-}" ] || echo "failed: $CHECK_FAILED_MESSAGE"
        [ -z "${CHECK_FAILED_AT:-}" ] || echo "failed at: $CHECK_FAILED_AT"
        [ -z "${CHECK_STOP:-}" ] || echo "stopped at: $CHECK_STOP"
        echo "the check ran: $((SECONDS - ${CHECK_BEGAN:-0})) s"
        echo "this computer's time: $(date -u '+%F %T UTC')"
    } >"$dir/what.txt" 2>/dev/null
    if [ -n "${CHECK_DUMPS:-}" ] && [ -d "$CHECK_DUMPS" ]; then
        mkdir -p "$dir/dumps"
        for file in "$CHECK_DUMPS"/*.xml*; do
            [ -f "$file" ] && cp "$file" "$dir/dumps/"
        done
    fi
    for file in ${CHECK_KEEPS[@]+"${CHECK_KEEPS[@]}"}; do
        [ ! -s "$file" ] || tail -c 2000000 "$file" >"$dir/$(basename "$file")"
    done
    # The screen first, as it was at the end, then how Android holds it.
    evidence_adb 5 exec-out cat "$DUMP" >"$dir/last-dump.xml"
    evidence_adb 8 exec-out screencap -p >"$dir/screen.png"
    evidence_adb 10 shell "rm -f /sdcard/datapavan-evidence.xml; uiautomator dump /sdcard/datapavan-evidence.xml" >/dev/null &&
        evidence_adb 5 exec-out cat /sdcard/datapavan-evidence.xml >"$dir/screen.xml"
    evidence_adb 3 shell rm -f /sdcard/datapavan-evidence.xml
    evidence_adb 6 shell dumpsys activity activities | tr -d '\r' >"$dir/activities.txt"
    evidence_adb 6 shell dumpsys window windows | tr -d '\r' >"$dir/windows.txt"
    grep -hE 'topResumedActivity=|ResumedActivity:|mCurrentFocus=|mFocusedApp=|mFocusedWindow=' \
        "$dir/activities.txt" "$dir/windows.txt" >"$dir/focus.txt"
    evidence_adb 8 logcat -d -b main,system,crash,events ${CHECK_SINCE:+-T "$CHECK_SINCE.000"} | tail -c 6000000 >"$dir/logcat.txt"
    if evidence_adb 5 shell pm path "$advanced" | grep '^package:' >/dev/null; then
        evidence_adb 6 shell dumpsys activity service "$advanced/org.visadahyu.datapavan.network.NetworkVpnService" |
            tr -d '\r' >"$dir/network.txt"
        keep_filter "$advanced" "$dir"
        keep_networks "$dir"
    fi
    {
        echo "device: ${ANDROID_SERIAL:-the only one}, adb says $(evidence_adb 3 get-state || echo nothing)"
        echo "its time: $(evidence_adb 3 shell date | tr -d '\r'), up $(evidence_adb 3 shell cat /proc/uptime | cut -d' ' -f1) s"
        if [ $((CHECK_KEEP_UNTIL - SECONDS)) -gt 1 ]; then
            timeout -k 1 $((CHECK_KEEP_UNTIL - SECONDS)) bash -c "$(declare -f is_emulator device_story); device_story" </dev/null
        fi
    } >"$dir/device.txt" 2>&1
    find "$dir" -mindepth 1 -empty -delete
    find "$dir" -type f ! -name '*.png' ! -name what.txt ! -name focus.txt ! -name device.txt -exec gzip -9 {} +
    echo "evidence kept: $(check_where "$dir")/ ($(du -sk "$dir" | cut -f1) kB: $(cd "$dir" && find . -type f | sed 's|^\./||' | sort | paste -sd ' ' -))" >&2
}

# Keeps in the folder $1 what Android's networks were, in networks.txt: the kernel's rules, routes and neighbours, as root where
# the image has "su 0" (the userdebug images), and the connectivity service's own account of each network. On CI run
# 51033554064 (Android 14), as on 50458609334 (Android 12), every TCP connection the network part made after strict Private
# DNS began was unreachable, and nothing kept told whether a route was missing or its gateway silent (docs/ci-flakes.md).
keep_networks() {
    local asked='for of in "rule" "-6 rule" "route show table all" "-6 route show table all" "neigh"; do echo "== ip $of"; ip $of 2>&1; done'
    {
        if [ "$(evidence_adb 3 shell su 0 id -u | tr -d '\r')" = 0 ]; then
            evidence_adb 4 shell "su 0 sh -c '$asked'"
        else
            evidence_adb 4 shell "$asked"
        fi
        echo "== dumpsys connectivity --short"
        evidence_adb 5 shell dumpsys connectivity --short | head -c 200000
    } | tr -d '\r' >"$1/networks.txt"
}

# Says in the evidence's what.txt, in the folder $2, whether Android holds the app $1 itself under its VPN's ingress
# filter (ingress_filter_line), and on stderr where it does: that failure is then Android's and has a name, whatever the
# check asserted.
keep_filter() {
    local uid sdk map line
    # Android's firewall map by UID: the connectivity service prints it from Android 13, netd before, whom Android's policy
    # seems to let root alone ask, not the shell ("su 0", which the userdebug images have; seen with lab/handover).
    local ask=(dumpsys connectivity trafficcontroller)
    sdk=$(evidence_adb 3 shell getprop ro.build.version.sdk | tr -d '\r')
    if [[ $sdk =~ ^[0-9]+$ ]] && [ "$sdk" -lt 33 ]; then ask=(su 0 dumpsys netd trafficcontroller); fi
    uid=$(evidence_adb 3 shell cmd package list packages -U "$1" | tr -d '\r' | sed -n "s/^package:$1 uid:\([0-9]*\).*/\1/p")
    map=$(evidence_adb 6 shell "${ask[@]}")
    if [ -z "$uid" ] || ! grep 'UidOwnerMap' <<<"$map" >/dev/null; then
        echo "Android's ingress filter: its map by UID could not be read" >>"$2/what.txt"
    elif line=$(ingress_filter_line "$uid" <<<"$map"); then
        echo "Android's ingress filter HOLDS Datapavan's own UID ($line): no answer from the network reaches the network part (docs/ci-flakes.md, \"Known failures of Android\")" |
            tee -a "$2/what.txt" >&2
    else
        echo "Android's ingress filter does not hold Datapavan's own UID ($uid)" >>"$2/what.txt"
    fi
}

# The window Android's window manager asked the focus for and its input has not had yet, as "SECONDS WINDOW", the whole
# seconds it has waited first, from the device's own record (the events buffer's input_focus lines, from Android 12 on), or
# nothing. No tap and no key reaches an app then, though its screen is shown and can be read.
input_waits() {
    local now
    sdk_below 31 && return 0
    now=$(adb shell date +%s </dev/null 2>/dev/null | tr -d '\r')
    [[ $now =~ ^[0-9]+$ ]] || return 0
    input_focus_lines | focus_waits "$now"
}
input_focus_lines() { { adb logcat -b events -v epoch -d -s input_focus </dev/null 2>/dev/null || true; } | tr -d '\r'; }
# The same window once it has waited seven seconds, its name alone: Android's input has lost it. Seen on CI's Android 15
# five times (docs/ci-flakes.md, 2026-12-22 to 2026-12-28). A window has the focus within 0.8 s on a phone at work, and took
# 6.3 s at the longest in the first seconds after a boot, in the logs read.
input_without_window() { input_waits | awk '$1 >= 7 { sub(/^[^ ]* /, ""); print }'; }
# The reading of those lines, on its own so that scripts/input-focus-test.sh holds it to kept logs: $1 is now, in whole
# seconds, so a window asked for in this second has waited 0.
focus_waits() {
    awk -v now="$1" '
        match($0, /Focus request [0-9a-f]+ /) { asked = substr($0, RSTART + 14, RLENGTH - 15); name = $0
            sub(/.*Focus request [0-9a-f]+ /, "", name); sub(/,reason=.*/, "", name); at = $1; came = (has == asked); next }
        match($0, /Focus entering [0-9a-f]+ /) { has = substr($0, RSTART + 15, RLENGTH - 16); if (has == asked) came = 1; next }
        /Focus leaving / { has = "" }
        /Requesting to set focus to null window/ { asked = "" }
        END { if (asked != "" && !came) printf "%d %s\n", (now > at ? now - at : 0), name }'
}
# For how many whole seconds the window asked for has had the focus with no change in the record, on its own for the same
# test: 0 while it has not, and while Android's own stand-in for the home screen (FallbackHome, before the first unlock) has it.
focus_quiet() {
    awk -v now="$1" '
        { last = $1 }
        match($0, /Focus request [0-9a-f]+ /) { asked = substr($0, RSTART + 14, RLENGTH - 15); fallback = /FallbackHome/; next }
        match($0, /Focus entering [0-9a-f]+ /) { has = substr($0, RSTART + 15, RLENGTH - 16); next }
        /Focus leaving / { has = "" }
        /Requesting to set focus to null window/ { asked = "" }
        END { print (asked != "" && has == asked && !fallback && now > last) ? int(now - last) : 0 }'
}
# After a restart, waits until the home screen stands: Android's launcher was made for the second time, and has had the input for
# five seconds with no change since; a minute at most. Google's launcher is made anew once or twice some six to fifteen seconds
# after the boot (in all 35 boots read), and an app's screen that is opened and closed as that happens falls into the launcher's
# own transitions: on Android 15 the launcher then never comes back into sight for Android's input, nor does the screen opened
# next. Of 10 losses of the input 8 came where the workload app's screen was opened 0.3 to 2 seconds after the launcher had been
# made, one where it was 5 seconds, one just before (docs/ci-flakes.md, 2026-12-28). Quiet alone does not tell it: a launcher that
# hangs is quiet too. Where no second one comes, twenty seconds of waiting do. It makes the loss rarer; wake_input is for the rest.
home_settled() {
    local now made began=$SECONDS
    sdk_below 31 && return 0
    while [ $((SECONDS - began)) -lt 60 ]; do
        now=$(adb shell date +%s </dev/null 2>/dev/null | tr -d '\r')
        made=$({ adb logcat -b events -d -s wm_on_create_called </dev/null 2>/dev/null || true; } | grep -ci launcher || true)
        if [[ $now =~ ^[0-9]+$ ]] && { [ "$made" -ge 2 ] || [ $((SECONDS - began)) -ge 20 ]; } &&
            [ "$(input_focus_lines | focus_quiet "$now")" -ge 5 ]; then
            return 0
        fi
        sleep 1
    done
    echo "  note: the home screen did not stand still within a minute after the restart; going on" >&2
}
# Before a screen is read to be tapped or typed into: a window that still waits for Android's input is waited for until it
# has it, or until it counts as lost, and is then woken (wake_input). On CI run 52267445475 (Android 15) the check looked five
# to six seconds after the window had asked and then typed; the "isn't responding" dialog which that brought up had the
# focus, and the loss no longer showed. On the kept logs' 3,878 readings of a screen this waits 24 times, 21 s in all, and
# finds a loss in the five runs that had one and in no other.
wait_for_input() {
    local waits deadline=$((SECONDS + 15))
    while :; do
        waits=$(input_waits) || return 0
        [ -n "$waits" ] || return 0
        [ "${waits%% *}" -lt 7 ] && [ "$SECONDS" -lt "$deadline" ] || break
        sleep 0.5
    done
    wake_input
}
# Where Android's input has no window (above), says so once and brings it back: the phone's screen off and on, which did it in
# each of the seven losses brought about on purpose on Android 15 (2026-12-28, docs/ci-flakes.md), where leaving the screen and
# opening it again did it in none; that comes after it, for a loss of another kind.
wake_input() {
    local lost
    [ -z "${INPUT_WOKEN:-}" ] || return 0
    lost=$(input_without_window) || return 0
    [ -n "$lost" ] || return 0
    # On an emulator alone, and never during a call: what follows turns the screen off and leaves the screen in front.
    is_emulator || return 0
    call_idle || return 0
    INPUT_WOKEN=1
    echo "::warning title=no window in Android's input::$lost is shown and Android's input has not had it; the phone's screen is turned off and on" >&2
    adb shell input keyevent KEYCODE_SLEEP </dev/null || true
    sleep 2
    adb shell input keyevent KEYCODE_WAKEUP </dev/null || true
    adb shell wm dismiss-keyguard </dev/null >/dev/null 2>&1 || true
    sleep 8
    lost=$(input_without_window) || return 0
    [ -n "$lost" ] || { echo "  note: Android's input has the window again" >&2; return 0; }
    echo "  note: still none; it is left and opened again" >&2
    adb shell input keyevent KEYCODE_HOME </dev/null || true
    sleep 3
    timeout 30 adb shell am start -W -n "$lost" </dev/null >/dev/null 2>&1 || true
    sleep 8
    lost=$(input_without_window) || return 0
    echo "  note: Android's input ${lost:+still }has ${lost:+no window}${lost:-the window again}" >&2
}
# Reads the screen into $DUMP. On a slow emulator Android can put an "isn't responding" dialog over
# anything: on CI the launcher hangs behind the app in about half the runs. For another app's process
# that says nothing about ours, so the dialog is answered and the screen read again. Wait only closes
# the dialog: a process that stays hung brings it back within seconds, and it can take a tap meant for
# the app. So on an emulator the hung process is closed and starts afresh; on a phone, someone's app is
# left running. A dialog for one of our own processes, or for one that cannot be named, stays on screen,
# so that the check waiting for the app fails and shows it. The resource id and the window title are the
# same in every language.
#
# Each dump removes the last one first and counts only if it wrote a file: AOSP's uiautomator that "could not get idle
# state" exits 0 and writes nothing, and every helper would then read the screen before (2026-11-27, the audit of the
# checks' robustness, H3).
dump_screen() {
    local screen owner button kind
    wait_for_input
    for _ in 1 2 3; do
        fresh_dump || return 1
        screen=$(adb shell cat "$DUMP" 2>/dev/null) || return 1
        case $screen in
            *'resource-id="android:id/aerr_wait"'*) kind=anr ;;
            *'resource-id="android:id/aerr_close"'*) kind=crash ;;
            *) return 0 ;;
        esac
        if [ "$kind" = anr ]; then
            owner=$(window_dump_now | sed -n 's/.*mCurrentFocus=.*Application Not Responding: \([^}]*\)}.*/\1/p' | head -1) ||
                owner=""
        else
            # Another app's crash dialog, closed on an emulator and the screen read again: on CI run 50491569822
            # (Android 12) SystemUI crashed twice in its own navigation bar (a NullPointerException in
            # NavigationBar.updateAccessibilityServicesState) and its "System UI keeps stopping" covered the app
            # (docs/ci-flakes.md). A crash of Datapavan's is never closed here: the check's crash scan fails on it.
            owner=$(window_dump_now | sed -n 's/.*mCurrentFocus=.*Application Error: \([^}]*\)}.*/\1/p' | head -1) ||
                owner=""
        fi
        case $owner in
            "" | org.visadahyu.datapavan*) return 0 ;;
        esac
        # On a phone the tap waits for the call check (the real-apps lab's review, R3): an emulator holds no call. A
        # crash dialog on a phone is left to its user.
        if is_emulator; then
            button=close
        else
            [ "$kind" = anr ] || return 0
            button=wait
            call_idle || return 1
        fi
        echo "Answering $button to Android's $kind dialog for $owner" >&2
        tap_dumped_id "android:id/aerr_$button" || return 0
        sleep 1
    done
    fresh_dump
}

# A new dump of the screen in $DUMP, the last one removed first: true only when the new one was written.
fresh_dump() {
    adb shell "rm -f $DUMP; uiautomator dump $DUMP >/dev/null 2>&1; [ -s $DUMP ]" </dev/null >/dev/null 2>&1
}

# The attributes of the package $1's window, as Android's window manager lists them: from "mAttrs={" to
# its closing brace, over several lines on recent versions. The dump is read whole, and nothing below stops
# reading early: under pipefail, a command cut off by SIGPIPE would fail the check while the flag is there
# (CI, 2026-11-12, where the dump outgrows a pipe's buffer).
window_attrs() {
    local dump
    dump=$(adb shell dumpsys window windows 2>/dev/null | tr -d '\r') || return 1
    awk -v app="$1/" 'done { next }
        index($0, "Window{") { inside = index($0, app) > 0 }
        inside && /mAttrs=/ { attrs = 1 }
        inside && attrs { print; if (/}$/) done = 1 }' <<<"$dump"
}

# True when the package $1's window is protected from screenshots and screen recording (FLAG_SECURE,
# ADR 0040): SECURE among the window's flags (fl=).
window_secure() {
    local attrs
    attrs=$(window_attrs "$1") || return 1
    grep -o -E '(^|[^p])fl=[A-Z_ ]+' <<<"$attrs" | grep -w SECURE >/dev/null
}

# True when Android lists a window of the package $1: its flags can be read.
window_listed() {
    local attrs
    attrs=$(window_attrs "$1") || return 1
    [ -n "$attrs" ]
}

# True when the package $1's window is listed and not protected from screenshots. A window that is not
# listed yet is not counted as unprotected.
window_unprotected() {
    window_listed "$1" && ! window_secure "$1"
}

# True when Android hides other apps' overlays over the package $1's window (Android 12 and later,
# ADR 0040): HIDE_NON_SYSTEM_OVERLAY_WINDOWS among its private flags (pfl=).
window_hides_overlays() {
    local attrs
    attrs=$(window_attrs "$1") || return 1
    grep -o -E 'pfl=[A-Z_ ]+' <<<"$attrs" | grep -w HIDE_NON_SYSTEM_OVERLAY_WINDOWS >/dev/null
}

# Whether what comes through the pipe holds a line of the pattern: grep's arguments, with -q. The answer is read whole first: a
# `grep -q` ends at its first find, what is still writing (adb, tr) dies of the closed pipe, and pipefail then calls the find a
# failure, so that a check of what must not be there passes (CI run 51916465891, and the finds of 2026-12-25).
grep_whole() {
    local all
    all=$(cat)
    grep "$@" <<<"$all"
}

# True when an element whose text starts with $1 is on screen. The dump is read whole and then searched, here and below: a
# grep -q at a pipe's end stops at the first find, and where adb had more to write then, pipefail made "found" a failure
# (scripts/screen-has-test.sh). A text with a quotation mark in it stands between single quotes in Android 15's dumps.
screen_has() {
    local screen
    dump_screen || return 1
    screen=$(adb shell cat "$DUMP" 2>/dev/null) || return 1
    grep -q "text=[\"']$1" <<<"$screen"
}

# Scrolls the list down by about half a screen. With $1 "dumped", from a caller whose last dump is of this screen: where
# the swipe's start, three quarters down the screen, lies in no scrolling element of that dump, the swipe runs over the
# largest one instead, from three quarters to a quarter of its height. On Android 10's set-up screen that point fell in an
# empty band below the scrolling column, and the column never scrolled (2026-12-09, seen on dp-api29). Where it lies in
# one, or the dump lists none, the swipe is the screen's.
swipe_up() {
    local size width height x from to inside
    size=$(adb shell wm size | tr -d '\r' | sed -n 's/.*: \([0-9]*\)x\([0-9]*\)$/\1 \2/p' | tail -1)
    width=${size% *}
    height=${size#* }
    x=$((width / 2))
    from=$((height * 3 / 4))
    to=$((height / 4))
    if [ "${1:-}" = dumped ]; then
        inside=$(adb shell cat "$DUMP" </dev/null 2>/dev/null | grep -o '<node [^>]*scrollable="true"[^>]*>' |
            grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | paste -d' ' - - - - |
            awk -v x="$x" -v y="$from" 'NF == 4 {
                    if (x >= $1 && x <= $3 && y >= $2 && y <= $4) { hit = 1 }
                    area = ($3 - $1) * ($4 - $2)
                    if (area > best) { best = area; l = $1; t = $2; r = $3; b = $4 }
                }
                END { if (!hit && best > 0) print int((l + r) / 2), int(t + (b - t) * 3 / 4), int(t + (b - t) / 4) }' || true)
        [ -z "$inside" ] || read -r x from to <<<"$inside"
    fi
    adb shell input swipe "$x" "$from" "$x" "$to" 300
    sleep 1
}

# Scrolls the list down by about half a screen with no fling, for a reader that joins a dump with the one before it
# (now-screen.py's joined), which needs the two to share lines. swipe_up's 300 ms swipe flings: on CI run 46431536100
# one moved "Now" by more than a screen, to its end, and the tool's place, between the two dumps verify-chain.sh
# joined, was in neither (docs/ci-flakes.md). Here the finger goes down, moves up half the screen in four steps and
# is lifted only after it has stood still, so the list moves by the finger's way alone and stops. Android 10's input
# has no motionevent, and Android 11's starts a Java process for each event, so its finger stands still about 0.7 s
# after it goes down: a long press, which on text in a SelectionContainer selects instead of scrolling (the data
# sources' licences, 2026-12-09: three times 40 drags left the list at its top). Before Android 12 (where input is
# cmd input, with no process to start), a swipe of three seconds, whose fling is short beside the half screen the
# dumps share.
drag_up() {
    local size width height x from to step
    size=$(adb shell wm size </dev/null | tr -d '\r' | sed -n 's/.*: \([0-9]*\)x\([0-9]*\)$/\1 \2/p' | tail -1)
    width=${size% *}
    height=${size#* }
    x=$((width / 2))
    from=$((height * 3 / 4))
    to=$((height / 4))
    step=$(((from - to) / 4))
    # Read whole, then searched: under pipefail, a grep -q that stops reading early would fail the pipe.
    if [ -z "${DRAG_MOTION:-}" ]; then
        local usage
        usage=$(adb shell input </dev/null 2>&1 || true)
        DRAG_MOTION=no
        if grep -q 'motionevent' <<<"$usage" && ! sdk_below 31; then DRAG_MOTION=yes; fi
    fi
    if [ "$DRAG_MOTION" = yes ]; then
        adb shell "input motionevent DOWN $x $from; input motionevent MOVE $x $((from - step));" \
            "input motionevent MOVE $x $((from - 2 * step)); input motionevent MOVE $x $((from - 3 * step));" \
            "input motionevent MOVE $x $to; sleep 0.3; input motionevent MOVE $x $to; sleep 0.3;" \
            "input motionevent UP $x $to" </dev/null >/dev/null 2>&1
    else
        adb shell input swipe "$x" "$from" "$x" "$to" 3000 </dev/null
    fi
    sleep 1
}

# Lists only compose what is on screen, so scroll down until the text shows, up to 40 half screens. A count, not
# "until the screen stops changing": a text taller than the screen (a licence) dumps the same visible bounds after
# a swipe, so an unchanged dump does not mean the list's end (CI run 44910873200). Thirty since W8 part 3b, whose
# guides' links, like part 3a's blocking section, put the switch "Log where apps connect ..." past the six this was.
#
# A screen brought back by an intent that reaches its running instance keeps where it was scrolled (Android: "intent
# has been delivered to currently running top-most instance"), so a text above the screen's place is never found by
# scrolling down (CI run 44926633095): when the text is not on the screen, the list goes back to its top first.
#
# Each step is drag_up's half screen with no fling, never swipe_up: on a slow emulator swipe_up's 300 ms swipe flings
# the list by more than a screen, past a row between two dumps (CI run 47102262718: the settings' "Allow screenshots
# for one minute", just below the first screen, was never on a dump, and the scroll went on to the list's end). Forty
# half screens are twenty screens, which every shard's lists were run against when this changed.
scroll_to() {
    screen_has "$1" && return 0
    scroll_to_top
    for _ in $(seq 1 40); do
        screen_has "$1" && return 0
        drag_up
    done
    screen_has "$1"
}

# Scrolls back to the top of a list: as many flings as scroll_to may have gone down in half screens, halved.
scroll_to_top() {
    local size width height
    size=$(adb shell wm size </dev/null | tr -d '\r' | sed -n 's/.*: \([0-9]*\)x\([0-9]*\)$/\1 \2/p' | tail -1)
    width=${size% *}
    height=${size#* }
    for _ in $(seq 1 16); do
        adb shell input swipe $((width / 2)) $((height / 4)) $((width / 2)) $((height * 3 / 4)) 200 </dev/null
    done
}

# Bounds of the first element whose text is exactly $1 in the last dump, as "left top right bottom".
text_bounds() {
    adb shell cat "$DUMP" | grep -o "text=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' '
}

# Taps the centre of the first element whose text is exactly $1, scrolling to it first. A list can
# still be moving after a swipe, and a tap would then hit another row, so it taps only once the
# element is in the same place in two dumps a second apart. When it gives up, it says why on stderr: the text not
# found from the list's top down, or found but not in one place (H4 of the audit of the checks' robustness).
tap_text() {
    local text=$1
    scroll_to "$text" || { echo "tap_text: no \"$text\" on the screen, from the list's top down" >&2; return 1; }
    local bounds previous=""
    for _ in 1 2 3 4 5; do
        bounds=$(text_bounds "$text")
        [ -n "$bounds" ] && [ "$bounds" = "$previous" ] && break
        previous=$bounds
        sleep 1
        dump_screen || true
    done
    if [ -z "$bounds" ] || [ "$bounds" != "$previous" ]; then
        echo "tap_text: \"$text\" did not stay in one place over 5 dumps a second apart (at ${bounds:-nowhere}, before ${previous:-nowhere})" >&2
        return 1
    fi
    set -- $bounds
    # An element at the bottom edge lies under the gesture bar, which takes the tap: move it up first.
    local height
    height=$(adb shell wm size | tr -d '\r' | sed -n 's/.*x\([0-9]*\)$/\1/p' | tail -1)
    if [ "$4" -gt $((height * 7 / 8)) ]; then
        adb shell input swipe $(( ($1 + $3) / 2 )) $((height * 3 / 5)) $(( ($1 + $3) / 2 )) $((height * 2 / 5)) 300
        sleep 1
        dump_screen || true
        bounds=$(text_bounds "$text")
        [ -n "$bounds" ] || { echo "tap_text: \"$text\" went from the screen when it was moved up from the bottom edge" >&2; return 1; }
        set -- $bounds
    fi
    # And an element that the list's top edge cuts is tapped where the list shows it (shown_part).
    bounds=$(shown_part "$@") || { echo "tap_text: \"$text\" lies outside its list" >&2; return 1; }
    set -- $bounds
    adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}

# The activity resumed on top and the window with the focus, as "package/class" each on a line of its own, the class
# in full, from Android's activity manager (on Android 15 its dump holds both). Android 10 and 11 read apart
# (resumed_and_focused_before_12), and so does Android 12, whose dump has no topResumedActivity= either, only
# "mResumedActivity:" (dp-api31, 2026-12-15, verify-plan.sh's way back from Android's settings).
resumed_and_focused() {
    local dump line name
    dump=$(adb shell dumpsys activity activities </dev/null 2>/dev/null | tr -d '\r') || return 1
    # Android 12 prints no topResumedActivity= at all; later versions print it as null while nothing is on top, as during
    # a transition, which is "none" there, not Android 12's way (BH1 unit 3's review, nit 14).
    if sdk_below 31 || ! grep -q 'topResumedActivity=' <<<"$dump"; then
        resumed_and_focused_before_12 "$dump"
        return
    fi
    for line in topResumedActivity=ActivityRecord mCurrentFocus=Window; do
        name=$(sed -n "/$line{/{s/.*$line{[^ ]* [^ ]* \([^ }]*\).*/\1/p;q}" <<<"$dump")
        case $name in */.*) name="${name%%/*}/${name%%/*}${name#*/}" ;; esac
        echo "${name:-none}"
    done
}

# resumed_and_focused on Android 10 and 11, from the activity manager's dump $1. Neither prints topResumedActivity= nor
# mCurrentFocus= there (2026-12-09, seen on dp-api29/dp-api30): the resumed activity is its "mResumedActivity:" line,
# and the focus is read from the whole of `dumpsys window`, whose display part prints mCurrentFocus= on these versions;
# `dumpsys window windows` may leave it out on Android 10. Not seen on a device here: where the window manager prints
# no mCurrentFocus= at all, not even "null", the resumed activity stands for the focus.
resumed_and_focused_before_12() {
    local resumed focus windows
    resumed=$(record_named topResumedActivity=ActivityRecord "$1")
    [ -n "$resumed" ] || resumed=$(record_named 'mResumedActivity: ActivityRecord' "$1")
    echo "${resumed:-none}"
    focus=$(record_named mCurrentFocus=Window "$1")
    if [ -z "$focus" ]; then
        windows=$(window_dump_now) || return 1
        focus=$(record_named mCurrentFocus=Window "$windows")
        [[ -n $focus || $windows == *mCurrentFocus=* ]] || focus=$resumed
    fi
    echo "${focus:-none}"
}

# The component of the first record "$1{hash user component ...}" in the dump $2, as "package/class" with the class in
# full; nothing when there is none.
record_named() {
    local name
    name=$(sed -n "/$1{/{s/.*$1{[^ ]* [^ ]* \([^ }]*\).*/\1/p;q}" <<<"$2")
    case $name in */.*) name="${name%%/*}/${name%%/*}${name#*/}" ;; esac
    printf '%s\n' "$name"
}

# Presses Back and waits up to $2 seconds (default 10) until the activity $1, "package/class" with the class in full,
# is the one resumed on top and its window has the focus. A screen in another activity is known so, not by a text:
# a text depends on the list's place and the language, and the screen being closed can still show one (run 3 of the
# network shard, 2026-11-27, H1 and H2). Inside one activity a screen's own text or id stays the marker. Says on stderr
# what was on top instead.
back_to() {
    local want=$1 deadline=$((SECONDS + ${2:-10})) now=""
    # Read here, in this shell, so that resumed_and_focused, read inside $(...), finds it kept.
    device_sdk_read || true
    adb shell input keyevent KEYCODE_BACK </dev/null
    while :; do
        now=$(resumed_and_focused) || now=""
        [ "$now" = "$want"$'\n'"$want" ] && return 0
        [ "$SECONDS" -lt "$deadline" ] || break
        sleep 1
    done
    echo "back_to: after Back, resumed and focused: $(paste -sd ' ' - <<<"${now:-nothing read}"), not $want" >&2
    return 1
}

# Taps the centre of the first element whose content description is exactly $1: icons have no text.
tap_desc() {
    dump_screen || return 1
    local bounds
    bounds=$(adb shell cat "$DUMP" | grep -o "content-desc=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' ')
    [ -n "$bounds" ] || return 1
    set -- $bounds
    adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}

# Taps the centre of the first element whose resource-id is $1. The app names its navigation with
# Compose test tags shown as resource ids (ADR 0027), so a script can move around in any language.
tap_id() {
    dump_screen || return 1
    tap_dumped_id "$1"
}

# The part of the element at $1 $2 $3 $4 (left top right bottom, from the last dump) that its list shows, in the same
# form. Compose gives an item that its list's edge cuts the bounds it has on the screen, not within the list: a row half
# under the status bar reports a top of 0 while the list begins below the bar, so the centre of its bounds can lie above
# the list, where a tap reaches nothing (CI run 46410284508: Basic's switch, tapped at its centre, asked for nothing;
# reproduced on dp-api35-ci, docs/ci-flakes.md). The innermost scrollable node of the last dump that holds the
# element's centre across and overlaps it clips it; with none, the bounds stay. Fails when no part of it is in the list.
shown_part() {
    local lists
    lists=$(adb shell cat "$DUMP" 2>/dev/null | grep -o '<node [^>]*scrollable="true"[^>]*>' | grep -o 'bounds="[^"]*"' |
        grep -o '[0-9]\+' | paste -d' ' - - - - || true)
    awk -v l="$1" -v t="$2" -v r="$3" -v b="$4" '
        NF == 4 {
            cx = (l + r) / 2
            if (cx >= $1 && cx <= $3 && t < $4 && b > $2) {
                area = ($3 - $1) * ($4 - $2)
                if (!found || area < best) { best = area; top = $2; bottom = $4; found = 1 }
            }
        }
        END {
            if (found) { if (top > t) t = top; if (bottom < b) b = bottom }
            if (b <= t) exit 1
            print l, t, r, b
        }' <<<"$lists"
}

# Taps the centre of the shown part (shown_part) of the first element whose resource-id is $1 in the last dump.
tap_dumped_id() {
    local bounds
    bounds=$(adb shell cat "$DUMP" | grep -o "resource-id=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' ')
    [ -n "$bounds" ] || return 1
    bounds=$(shown_part $bounds) || return 1
    set -- $bounds
    adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}

# True when the element whose resource-id is $1 is on screen and selected, as a navigation tab is.
selected_id() {
    local screen
    dump_screen || return 1
    screen=$(adb shell cat "$DUMP" 2>/dev/null) || return 1
    grep -q "resource-id=\"$1\"[^>]*selected=\"true\"" <<<"$screen"
}

# Opens a destination of the navigation bar: summary, apps, phone or network. The bar is missing
# while the audit loads, also when the activity restarts because the app's language arrived late, so
# it is waited for. A tap can be lost to a dialog that appears at that moment, so it counts only once
# the tab shows as selected.
open_tab() {
    for _ in $(seq 1 60); do
        if tap_id "nav-$1"; then
            sleep 1
            selected_id "nav-$1" && return 0
        fi
        sleep 1
    done
    return 1
}

# Opens every section of an app's page (ADR 0027), from the top each time, as opening one moves the
# others down.
open_sections() {
    local section
    for section in "Access and permissions" "Trackers and SDKs" "Network" "Signature and keys"; do
        scroll_to_top
        tap_text "$section" >/dev/null 2>&1 && sleep 1
    done
    scroll_to_top
}

# Gives package $1 the VPN consent through appops, as an emulator allows, and waits until Android holds
# it. Right after an install, appops can still know the package under its earlier UID and refuse the
# change ("Specified package ... under uid ... but it is not", CI and the emulator, 2026-11-13); the
# consent dialog then stays over every screen. Read whole: under pipefail, a grep -q that stops reading
# early fails the pipe. Then it waits until Android has told of the install (install_told), since every check that
# starts a tunnel calls this after its installs and before the start.
allow_vpn() {
    for _ in $(seq 1 10); do
        adb shell appops set "$1" ACTIVATE_VPN allow >/dev/null 2>&1 || true
        if grep -q 'ACTIVATE_VPN: allow' <<<"$(adb shell appops get "$1" ACTIVATE_VPN 2>/dev/null | tr -d '\r')"; then
            install_told
            return 0
        fi
        sleep 1
    done
    return 1
}

# Waits until Android has delivered the broadcasts sent so far, those of the installs above it among them, at most
# $1 seconds (60 by default). For a check that starts a tunnel: an app that is told installed while its own VPN is up
# has its own sockets cut off from every answer (ingress_filter_line), and in the minutes after a boot Android 14 held
# the "package added" back 6 to 23 s behind BOOT_COMPLETED's receivers, so that it came 2 to 14 s after the tunnel's
# start (CI runs 49556583015, 50905375817 and 51002815193). On a settled phone it returns at once. Android 14 waits for
# the broadcasts sent before the call ("wait-for-broadcast-barrier"), an earlier one until none is left
# ("wait-for-broadcast-idle"). Where Android does not say so in time, the check goes on, and says it: nothing is
# decided by it, and a check that then fails for it names it (keep_evidence).
install_told() {
    local began=$SECONDS wait=wait-for-broadcast-barrier
    if sdk_below 34; then wait=wait-for-broadcast-idle; fi
    timeout -k 1 "${1:-60}" adb shell am "$wait" </dev/null >/dev/null 2>&1 ||
        echo "  Android did not say within ${1:-60} s that it had told the apps and itself of the installs ($wait)" >&2
    [ $((SECONDS - began)) -lt 5 ] || echo "  waited $((SECONDS - began)) s for Android to deliver the installs' broadcasts" >&2
}

# Has the network part of the debug build $1 make its tunnel's routes whole now, and waits for it, at most 20 s. Below Android 17
# a tunnel started within five minutes of an install has them in halves, and makes them whole by a setup of its own some minutes
# later (ADR 0034). That can cut an app's open connection, in whatever step of a check is under way then: verify-activity.sh on
# Android 14 and 15, CI runs 51209061008 and 51237755030. So a check that goes on for that long calls this once its tunnel is up,
# before it opens a connection that it keeps. Android has told of the installs by then (allow_vpn), which is all that the network
# part waits for. What such a setup costs an app is lab/handover's to measure. A release build takes no such word.
routes_settled() {
    grep -q '^ *routes-whole asked$' <<<"$(network_service_says "$1" routes-whole)" && within 20 routes_whole "$1"
}
routes_whole() { grep -q '^ *routes whole$' <<<"$(network_service_says "$1")"; }
network_service_says() {
    adb shell dumpsys activity service "$1/org.visadahyu.datapavan.network.NetworkVpnService" "${@:2}" </dev/null | tr -d '\r'
}

# Reads Android's firewall map by UID on its input (keep_filter) and prints the UID $1's line where a VPN's ingress
# filter holds it: "10192 IIF_MATCH 48", the last word the one interface what reaches the app's sockets may come from.
# Fails where the filter does not hold it. Android puts the apps inside a VPN under the filter, but not the VPN's own
# app, whose sockets reach the network beneath. Its "package added" puts that app under it too, when it comes while the
# app's tunnel is up: AOSP's PermissionMonitor.onPackageAdded leaves out no VPN's own app, where onVpnUidRangesAdded does
# (Android 10, 11, 12, 14 and main, read on 2026-12-22). From then on everything the network part sends leaves and no answer reaches
# it, for TCP, UDP and its own resolver alike, until the phone restarts: the filter's removal leaves the VPN's own app
# out again. The interface 0 is none: Android 13 and later give a VPN without a default route such an entry, from which "allowed
# interface=0 is a wildcard and does not drop packets" (netd.c), and Advanced has it too where Android tells of an update while its
# routes are in halves (run 51171190050, Android 15, 5 of 5 answered). It stays so as the routes are made whole, since that setup
# leaves the VPN's own app out.
ingress_filter_line() {
    local lines
    lines=$(tr -d '\r' | grep -E "^ *$1 .*IIF_MATCH" | grep -vE ' 0 *$') || return 1
    sed 's/^ *//;q' <<<"$lines"
}

# A VPN's owner with the UID $1 as `dumpsys connectivity` names it, as an extended regular expression: Android 11 and
# later write "OwnerUid: N " in the network's capabilities; Android 10 writes no OwnerUid, and "EstablishingAppUid: N]"
# there instead (2026-12-09, seen on dp-api29/dp-api30).
vpn_owner_pattern() { printf '(OwnerUid|EstablishingAppUid): %s[] ]\n' "$1"; }

# True when the text $2, from `dumpsys connectivity`, names the UID $1 as a VPN's owner (vpn_owner_pattern); false when
# $1 is no UID.
vpn_owned_by() {
    [[ ${1:-} =~ ^[0-9]+$ ]] || return 1
    grep -qE -- "$(vpn_owner_pattern "$1")" <<<"$2"
}

# Whether Android lists a VPN of the package $1's, from one look at the phone: 0 where it does; 1 where it was read and
# lists none; 2 where it could not be read, for want of the package's UID or of a dump that says its default network.
# Only the lines of the VPNs' own networks are looked at. What was read stays in $VPN_READ, for the failure to say.
# One look decides: a wait is `within SECONDS vpn_up || fail "...: $VPN_READ"`, never a loop that ends on one look and a
# second look straight after it. On CI run 51326479041 (Android 14) the loop had seen the tunnel, the look after it had
# not, and nothing said what either had read. scripts/vpn-up-test.sh holds every script to this.
VPN_READ="nothing yet"
vpn_is_up() {
    local listed uid dumped vpns
    listed=$(adb shell cmd package list packages -U "$1" </dev/null 2>&1 | tr -d '\r') || true
    uid=$(sed -n "s/^package:$1 uid:\([0-9]*\)$/\1/p" <<<"$listed")
    dumped=$(adb shell dumpsys connectivity </dev/null 2>&1 | tr -d '\r') || true
    vpns=$(grep -E 'ni\{(VPN |\[type: VPN)' <<<"$dumped" || true)
    VPN_READ="$1 has the UID ${uid:-none, from \"$(head -c 200 <<<"$listed" | tr '\n' ' ')\"}; dumpsys connectivity gave $(grep -c . <<<"$dumped" || true) lines"
    if grep -q '^Active default network: ' <<<"$dumped"; then
        VPN_READ+=", the default network $(sed -n 's/^Active default network: //p' <<<"$dumped" | sed -n 1p), VPNs: "
        VPN_READ+=$(grep -oE 'network\{[0-9]+\}|ni\{[^}]{0,80}\}?|(OwnerUid|EstablishingAppUid): [0-9]+' <<<"$vpns" | paste -sd ' ' || true)
        [ -n "$vpns" ] || VPN_READ+=none
    else
        VPN_READ+=" and no default network's, the last \"$(tail -n 1 <<<"$dumped" | cut -c1-200)\""
    fi
    if vpn_owned_by "$uid" "$vpns"; then return 0; fi
    if [ -n "$uid" ] && grep -q '^Active default network: ' <<<"$dumped"; then return 1; fi
    return 2
}

# True when the phone was read and lists no VPN of the package $1's: a look that read nothing is not one that saw it gone.
vpn_is_down() {
    local status=0
    vpn_is_up "$1" || status=$?
    [ "$status" = 1 ]
}

# True when the VPN of the package $1, seen up before, still is: for a check that wants the tunnel to stay. The first look
# that was read decides, so a tunnel that went is not waited for; a look that read nothing is made again, twice at most.
vpn_still_up() {
    local status
    for _ in 1 2 3; do
        status=0
        vpn_is_up "$1" || status=$?
        [ "$status" = 2 ] || return "$status"
        sleep 1
    done
    return 2
}

# What `adb shell cmd wifi status` prints. Android 10 has no `cmd wifi status` (2026-12-09, seen on dp-api29): there the
# two lines the checks read are made from `dumpsys wifi`, "Wifi is enabled" (or disabled) from its first line, and
# 'Wifi is connected to "SSID"' from mWifiInfo's SSID once its supplicant state is COMPLETED.
wifi_status() {
    if sdk_below 30; then
        local dumped
        dumped=$(adb shell dumpsys wifi </dev/null | tr -d '\r') || return 1
        sed -n '/^Wi-Fi is \(enabled\|disabled\)$/{s/^Wi-Fi /Wifi /p;q}' <<<"$dumped"
        # Android 10 writes the SSID unquoted ("mWifiInfo SSID: AndroidWifi, ...", 2026-12-09, seen on dp-api29): either
        # form is read, and printed quoted, as `cmd wifi status` prints it.
        sed -n '/^ *mWifiInfo SSID: "\{0,1\}[^",]*"\{0,1\},.* Supplicant state: COMPLETED,/{s/^ *mWifiInfo SSID: "\{0,1\}\([^",]*\)"\{0,1\},.*/Wifi is connected to "\1"/p;q}' <<<"$dumped"
        return 0
    fi
    adb shell cmd wifi status </dev/null
}

# Datapavan Advanced reads ADR 0047's switch, never answered, as on (W9, part 1): the checks of ordinary use turn it off,
# as a user who answered "No" has it, by its file, in a debug build, with no process of the app running. Basic asks its
# own question first while it is unanswered (W9, part 3); scripts/verify-profile.sh checks the switch and the question. In
# Advanced such a user has also run onboarding to its end (setup_done).
profile_off() {
    adb shell am force-stop "$1" </dev/null
    adb shell run-as "$1" sh -c "'mkdir -p /data/data/$1/no_backup && printf off > /data/data/$1/no_backup/profile'" </dev/null
    case $1 in *.advanced) setup_done "$1" ;; esac
}

# Datapavan Advanced's onboarding as run to its end, with the summary off (W9, part 2), by its file, in a debug build,
# with no process of the app running: the network screen and the audit's launcher open onboarding until then.
# scripts/verify-onboarding.sh checks onboarding itself.
setup_done() {
    adb shell am force-stop "$1" </dev/null
    adb shell run-as "$1" sh -c "'mkdir -p /data/data/$1/no_backup && echo seen=what,profile,retention,tool,start > /data/data/$1/no_backup/setup && echo summary=off >> /data/data/$1/no_backup/setup'" </dev/null
}

# ADR 0047's switch set to $2 (on or off) by its file in Datapavan Advanced ($1, a debug build) while its network process
# runs, and that process brought into line as the switch's own write has its receiver do it (W9, part 3): the running
# tunnel follows it without a restart. The receiver is not exported and Android refuses a shell's broadcast to it, even
# through run-as, so the debug builds' dump applies it (`profile-apply`); false where it did not within its 4 s.
profile_while_running() {
    adb shell run-as "$1" sh -c "'mkdir -p /data/data/$1/no_backup && printf $2 > /data/data/$1/no_backup/profile'" </dev/null
    grep -q "profile-applied true" <<<"$(adb shell dumpsys activity service "$1/org.visadahyu.datapavan.network.NetworkVpnService" profile-apply </dev/null | tr -d '\r')"
}

# Android's own keyguard, as its activity manager says: whether it shows and whether it is on its way out, "true false" and
# the like; "unsaid" for a line the release does not have.
keyguard_state() {
    adb shell dumpsys activity activities </dev/null | tr -d '\r' | awk '
        match($0, /mKeyguardShowing=(true|false)/) && !shows { shows = substr($0, RSTART + 17, RLENGTH - 17) }
        match($0, /mKeyguardGoingAway=(true|false)/) && !leaves { leaves = substr($0, RSTART + 19, RLENGTH - 19) }
        END { print (shows ? shows : "unsaid"), (leaves ? leaves : "unsaid") }'
}

# Unlocks the phone with its PIN $1, and sees it unlocked: up to three tries, nothing typed once the keyguard is gone.
# - A PIN typed before the bouncer is up reaches nothing, on a slow runner a second after the wake (docs/ci-flakes.md,
#   2026-12-01): each try waits longer for it, and types again.
# - Android can take the PIN and never finish its keyguard's leaving: on CI run 51297487823 (Android 15) it folded the
#   leaving into a transition of the launcher's that was under way, which the launcher played, so that nothing ended it.
#   mKeyguardGoingAway then stays true with the keyguard still up, no PIN typed after it is read, and Android has no
#   timeout for it: the screen is turned off, at which Android shows its keyguard anew, and the next try begins.
# A release that does not say whether its keyguard shows keeps one try, unseen. Each further try is said on stderr. Fails
# where the keyguard stays; what it last said is keyguard_state's.
unlock_by_pin() {
    local try state
    for try in 1 2 3; do
        adb shell input keyevent KEYCODE_WAKEUP </dev/null
        sleep 1
        adb shell wm dismiss-keyguard </dev/null >/dev/null 2>&1 || true
        sleep "$try"
        state=$(keyguard_state) || state="unsaid unsaid"
        case $state in false*) return 0 ;; esac
        adb shell input text "$1" </dev/null
        adb shell input keyevent KEYCODE_ENTER </dev/null
        for _ in 1 2 3 4 5; do
            sleep 2
            state=$(keyguard_state) || state="unsaid unsaid"
            case $state in false* | unsaid*) return 0 ;; esac
        done
        if [ "$state" = "true true" ]; then
            echo "  note: Android's keyguard is still on its way out 10 s after its PIN (try $try of 3)" >&2
            # Not after the last try: the failure's evidence is to show the phone as it was left.
            if [ "$try" -lt 3 ]; then
                echo "  the screen is turned off and on" >&2
                adb shell input keyevent KEYCODE_SLEEP </dev/null
                sleep 2
            fi
        else
            echo "  note: the phone's keyguard still shows 10 s after its PIN (try $try of 3)" >&2
        fi
    done
    return 1
}

# The phone's screen turned off and on again, the keyguard dismissed where it has no PIN: under ADR 0047's profile the
# network part clears its live view at both (W9, part 3).
screen_off_on() {
    adb shell input keyevent KEYCODE_SLEEP </dev/null
    sleep 3
    adb shell input keyevent KEYCODE_WAKEUP </dev/null
    sleep 1
    adb shell wm dismiss-keyguard </dev/null >/dev/null 2>&1 || true
    sleep 3
}

# The same in a release build, which has no run-as, by taps. Advanced's first start opens onboarding (W9, part 2), which
# is outside the lock while the switch is unasked, and it is answered as such a user answers it: "No", the log keeping
# nothing, and "Not now" at the start, so that a check starts the tunnel itself. Where onboarding has run already, the
# switch is turned off on the network part's screen, reached from the audit's settings: never answered, it reads as on
# in Advanced, so that screen asks for a code first (W9, part 1, review K1): a code is set, the switch turned off, and
# the code removed again, which only the switch off allows. Either way it fails unless the switch then reads off on that
# screen (review K12). The app's process is stopped after.
profile_off_by_taps() {
    local code=246813 first='' summary=0
    adb shell input keyevent KEYCODE_WAKEUP </dev/null
    adb shell wm dismiss-keyguard >/dev/null 2>&1 </dev/null || true
    adb shell cmd locale set-app-locales "$1" --locales en >/dev/null 2>&1 </dev/null || true
    adb shell am force-stop "$1" </dev/null
    adb shell am start -n "$1/org.visadahyu.datapavan.MainActivity" >/dev/null </dev/null
    # Onboarding opens over the audit's first frame: the audit counts as first only once its summary stays three reads.
    for _ in $(seq 1 40); do
        if has_id setup-what; then first=onboarding; break; fi
        if has_id nav-summary; then summary=$((summary + 1)); else summary=0; fi
        if [ "$summary" -ge 3 ]; then first=audit; break; fi
        sleep 1
    done
    [ -n "$first" ] || { echo "profile_off_by_taps: neither onboarding nor the audit showed" >&2; return 1; }
    if [ "$first" = onboarding ]; then onboard_by_taps || return 1; fi
    start_audit "$1" || return 1
    tap_id settings || return 1
    within 30 tap_text "Keep nothing on this phone" || return 1
    if [ "$first" = audit ]; then
        if within 15 has_id lock-set-code; then
            tap_id lock-set-code || return 1
            adb shell input text "$code" </dev/null
            tap_id lock-set-again || return 1
            adb shell input text "$code" </dev/null
            adb shell input keyevent KEYCODE_ESCAPE >/dev/null 2>&1 </dev/null || true
            tap_id lock-set-save || return 1
        fi
        within 15 tap_id profile-switch || return 1
    else
        within 15 has_id profile-switch || return 1
    fi
    within 10 switch_reads_off || return 1
    if has_id lock-remove; then
        tap_id lock-remove || return 1
        within 10 has_id lock-set || return 1
    fi
    adb shell am force-stop "$1" </dev/null
}

# Answers Advanced's onboarding on the screen as a user who answers "No" does, from its first step to the checklist:
# the summary as its switch is ($1, "keep" by default, "off" to turn it off), the log keeping nothing, and "Not now" at
# the start. Each step is found by its screen's tag.
onboard_by_taps() {
    within 30 has_id setup-what || { echo "onboard_by_taps: onboarding's first step did not show" >&2; return 1; }
    scroll_to_id setup-next && tap_id setup-next || return 1
    within 15 has_id setup-profile || { echo "onboard_by_taps: the question did not show" >&2; return 1; }
    choose_answer no || return 1
    if [ "${1:-keep}" = off ]; then scroll_to_id setup-summary-switch && tap_id setup-summary-switch || return 1; fi
    tap_last_id profile-question-continue || return 1
    within 15 has_id setup-retention || { echo "onboard_by_taps: the retention did not show" >&2; return 1; }
    tap_id setup-retention-0 || return 1
    scroll_to_id setup-next && tap_id setup-next || return 1
    within 15 has_id setup-tool || { echo "onboard_by_taps: the tool's step did not show" >&2; return 1; }
    within 30 has_id setup-tool-found || return 1
    scroll_to_id setup-next && tap_id setup-next || return 1
    within 15 has_id setup-start || { echo "onboard_by_taps: the start did not show" >&2; return 1; }
    scroll_to_id setup-skip && tap_id setup-skip || return 1
    within 15 has_id setup-checklist || { echo "onboard_by_taps: the checklist did not show" >&2; return 1; }
}

# Scrolls down until an element whose resource-id is $1 is on screen, as scroll_to does for a text. Each swipe runs over
# the scrolling element of the dump has_id just read (swipe_up's "dumped").
scroll_to_id() {
    has_id "$1" && return 0
    for _ in $(seq 1 30); do
        swipe_up dumped
        has_id "$1" && return 0
    done
    return 1
}

# The texts of the dumped elements inside the element tagged $1, one per line, from a fresh dump.
texts_under() {
    dump_screen || return 1
    adb shell cat "$DUMP" </dev/null | python3 -I -c '
import sys, xml.etree.ElementTree as ET
root = ET.fromstring(sys.stdin.read())
for node in root.iter("node"):
    if node.get("resource-id") == sys.argv[1]:
        for inner in node.iter("node"):
            if inner.get("text"):
                print(inner.get("text"))
        break
' "$1"
}

# Scrolls a list until the element tagged $1 is on the screen, as scroll_to does for a text: on the screen as it is, else
# from the list's top down in half screens that do not fling (drag_up), at most 40. For a long list whose place is not
# known: scroll_to_id's swipes fling and go only down, the two ways scroll_to and tap_tag lost a row before (CI runs
# 47102262718 and 48520252798), and on CI run 50523083300 (Android 15) verify-tool-port.sh's search for the chain
# section's line about the tool's port ended at the network screen's foot with no sight of it.
scroll_to_id_from_top() {
    has_id "$1" && return 0
    scroll_to_top
    for _ in $(seq 1 40); do
        has_id "$1" && return 0
        drag_up
    done
    has_id "$1"
}

# Taps the element tagged $1 that ends a scrolling column (a Continue at a screen's foot): scrolled to, then the column
# taken to its end, so that the element is whole on the screen and not cut by its edge, where a tap at its centre can land
# on the navigation bar (the profile check on Android 17, W9 part 3).
tap_last_id() {
    scroll_to_id "$1" || return 1
    swipe_up dumped
    tap_id "$1"
}

# Taps the element tagged $1 once it is whole on the screen: scrolled to, then moved up by short swipes while its foot
# is in the screen's last tenth, where uiautomator lists a row cut by the screen's edge and a tap at its centre can land
# on the navigation bar (the onboarding check on Android 15, W9 part 3).
tap_whole_id() {
    local size width height bounds
    scroll_to_id "$1" || return 1
    size=$(adb shell wm size </dev/null | tr -d '\r' | sed -n 's/.*: \([0-9]*\)x\([0-9]*\)$/\1 \2/p' | tail -1)
    width=${size% *}
    height=${size#* }
    for _ in 1 2 3 4; do
        dump_screen || return 1
        bounds=$(adb shell cat "$DUMP" </dev/null | grep -o "resource-id=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 |
            grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' ')
        [ -n "$bounds" ] || return 1
        set -- "$1" $bounds
        # An element just below the foot is in the dump with an empty place: it is moved up as one that is cut there (CI run
        # 52101487227; scripts/tap-whole-test.sh).
        if [ "$5" -gt "$3" ] && [ "$5" -lt $((height * 9 / 10)) ]; then
            tap_dumped_id "$1"
            return
        fi
        adb shell input swipe $((width / 2)) $((height * 6 / 10)) $((width / 2)) $((height * 4 / 10)) 300 </dev/null
        sleep 1
    done
    tap_id "$1"
}

# Waits, for at most six dumps, until the element tagged $1 stands in the same place in two dumps one after the other. A page that still fills moves
# what stands below: on "Now" the words on a time without the VPN came above the line between the dump and the tap, which then reached the row that
# had taken its place (docs/ci-flakes.md, 2026-12-29). Never fails: where the element goes on moving, the tap after it says so.
at_rest() {
    local place before="" _
    for _ in 1 2 3 4 5 6; do
        dump_screen || return 0
        place=$(adb shell cat "$DUMP" </dev/null | grep -o "resource-id=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -o 'bounds="[^"]*"' || true)
        [ -n "$place" ] && [ "$place" = "$before" ] && return 0
        before=$place
    done
    echo "at_rest: $1 did not stand still over 6 dumps (${before:-not on the screen})" >&2
}

# Taps the line "Did Datapavan get something wrong?" on the page in front (ADR 0039, gate 7), runs what else it is given on the page that opens, such
# as a capture, and goes back by that page's own button. True once the line shows again without a scroll: back leads to where it was tapped, not to
# the top of a page or to another. When it gives up, it says why on stderr.
say_wrong_and_back() {
    scroll_to_id_from_top say-wrong || { echo "say_wrong_and_back: no line on the page in front, down to its end" >&2; return 1; }
    at_rest say-wrong
    tap_whole_id say-wrong || { echo "say_wrong_and_back: the line could not be tapped" >&2; return 1; }
    within 10 has_id say-wrong-page || { echo "say_wrong_and_back: the line opened no page within 10 s" >&2; return 1; }
    if [ $# -gt 0 ]; then "$@" || return 1; fi
    tap_id say-wrong-back || { echo "say_wrong_and_back: the page has no way back at its top" >&2; return 1; }
    within 10 has_id say-wrong || { echo "say_wrong_and_back: back from the page, the line does not show where it was tapped" >&2; return 1; }
}

# Chooses the answer $1 (yes, no or unsure) of ADR 0047's question: scrolled to by its tag, tapped, and read back as
# chosen, up to three times, since a tap made while a fling still moves the list can miss its row (the onboarding check
# on Android 15, 2026-11-30, once W9 part 3 made the question longer).
choose_answer() {
    local node
    for _ in 1 2 3; do
        tap_whole_id "profile-answer-$1" || continue
        sleep 1
        dump_screen || continue
        node=$(adb shell cat "$DUMP" 2>/dev/null </dev/null | grep -o "resource-id=\"profile-answer-$1\"[^>]*" || true)
        [[ $node == *'checked="true"'* ]] && return 0
    done
    return 1
}

# Whether the screen's switch tagged profile-switch reads off (its row is the control, checkable and not checked).
switch_reads_off() {
    local node
    dump_screen || return 1
    # Read whole into a variable: under pipefail, a grep -q that stops reading early would fail the pipe.
    node=$(adb shell cat "$DUMP" 2>/dev/null </dev/null | grep -o 'resource-id="profile-switch"[^>]*' || true)
    [ -n "$node" ] && [[ $node == *'checked="false"'* ]]
}

# What the lab's server at $HOST:$PORT answers a request over TCP made from the shell, "pong" where all is well: through the
# network part's tunnel where that is on. The connecting may take 12 s, not 5: while an emulator's Wi-Fi searches for networks it
# carries nothing, and where the first packet or its answer was lost in that time, the connection beneath opened only some 7 s after
# the request, 2 s after `nc -w 5` had given up (CI runs 52084617522 and 52147373519, Android 12; docs/ci-flakes.md). The app's own
# connection opens with the one beneath, in the same moment (core/net/tests/netlab/standstill.rs). One that took longer than 5 s is
# said, so that a slow way of the network part's own does not hide here.
tcp_answer() {
    local began=$SECONDS answer
    answer=$(timeout 20 adb shell "printf 'GET /ping HTTP/1.0\r\n\r\n' | nc -w 12 $HOST $PORT" </dev/null 2>&1 | tr -d '\r' || true)
    [ $((SECONDS - began)) -le 5 ] || echo "  note: the test server's answer over TCP took $((SECONDS - began)) s" >&2
    echo "$answer"
}

# Wakes the screen, starts Datapavan in English and waits for the summary's navigation bar: Basic, or the
# edition whose package is $1. The audit's screen keeps its class name in every edition (ADR 0045).
start_audit() {
    local pkg=${1:-org.visadahyu.datapavan}
    adb shell input keyevent KEYCODE_WAKEUP
    adb shell wm dismiss-keyguard >/dev/null 2>&1 || true
    # App-specific locales exist from Android 13; older emulators default to English anyway.
    adb shell cmd locale set-app-locales "$pkg" --locales en >/dev/null 2>&1 || true
    adb shell am force-stop "$pkg"
    adb shell am start -n "$pkg/org.visadahyu.datapavan.MainActivity" >/dev/null
    for _ in $(seq 1 60); do
        has_id nav-summary && return 0
        sleep 1
    done
    return 1
}

# True when an element whose resource-id is $1 is on screen; the navigation bar always is (ADR 0027).
has_id() {
    local screen
    dump_screen || return 1
    screen=$(adb shell cat "$DUMP" 2>/dev/null) || return 1
    grep -q "resource-id=\"$1\"" <<<"$screen"
}

# True when the screen was read and holds no element whose resource-id is $1: the screen that had it
# has been left.
gone_id() {
    local screen
    dump_screen || return 1
    # Read whole: under pipefail, a grep -q that stops reading early fails the pipe, which the negation
    # would turn into "gone".
    screen=$(adb shell cat "$DUMP" 2>/dev/null) && [ -n "$screen" ] || return 1
    ! grep -q "resource-id=\"$1\"" <<<"$screen"
}

# The network part's view "Now" (ADR 0046) in the edition $1, a debug build, for the app $2 alone, opened through the
# network part's screen and read from a uiautomator dump, kept in the file $3, by now-screen.py: its output once the
# app's row shows with bytes, or the last reading after 20 s.
network_now() {
    local read=""
    adb shell am start -n "$1/org.visadahyu.datapavan.network.MainActivity" --activity-clear-top --ez now true --es now_package "$2" >/dev/null
    for _ in $(seq 1 20); do
        sleep 1
        dump_screen || continue
        adb shell cat "$DUMP" >"$3" 2>/dev/null || continue
        read=$(python3 -I "$(dirname "${BASH_SOURCE[0]}")/now-screen.py" "$3" "$2") || continue
        # Read whole: the row's bytes shown, and the row ended on the screen.
        grep -qx row <<<"$read" && grep -q '^bytes ' <<<"$read" && ! grep -qx open <<<"$read" && break
        # The row may run below the screen's edge: its bytes, or a line under them (seconds not told yet, "through your
        # tool", a tool's own lines), out of this dump, as on CI for unit D (run 45824380227). The screen scrolled half
        # a page is read with the top, and the list goes back to its top. Dragged, not flung, so that the two dumps
        # share lines; a reading whose dumps share none (now-screen.py's `gap`) is not taken.
        drag_up
        dump_screen || { scroll_to_top; continue; }
        adb shell cat "$DUMP" >"$3.more" 2>/dev/null || { scroll_to_top; continue; }
        read=$(python3 -I "$(dirname "${BASH_SOURCE[0]}")/now-screen.py" "$3" "$3.more" "$2") || { scroll_to_top; continue; }
        scroll_to_top
        grep -q '^gap ' <<<"$read" && continue
        grep -qx row <<<"$read" && grep -q '^bytes ' <<<"$read" && break
    done
    printf '%s\n' "$read"
}

# True when an element of a new dump holds $1 in its text, the isolates around a package name dropped.
screen_has_holding() {
    local screen
    dump_screen || return 1
    # Read whole: under pipefail, a grep -q that stops reading early fails the pipe.
    screen=$(adb shell cat "$DUMP" 2>/dev/null | LC_ALL=C sed 's/\xe2\x81[\xa6-\xa9]//g') || return 1
    # A text with a quotation mark in it stands between single quotes in Android 15's dumps (screen_has).
    grep -q -e "text=\"[^\"]*$1" -e "text='[^']*$1" <<<"$screen"
}

# Taps the element whose text holds $1, as a row of the network part's "Now", whose texts the screen may read as one; the
# isolates around a package name are dropped first. scripts/tap-holding-test.sh holds it to what follows.
# - Where the screen does not show it, it is looked for from the list's top down, by drag_up's half screens, which do not
#   fling: what "Now" says above its rows pushes them below the first screen (CI run 51326479041, Android 12: the section
#   "Without the VPN" and the line on usage access), and network_now leaves the list at its top.
# - No step is made on a dump that was not written, and the search ends where two half screens in a row changed nothing,
#   the list's foot, or after 40.
# - An element in the screen's lowest eighth, where the gesture bar takes a tap, is moved up first, once; one that the
#   list's edge cuts is tapped where it shows (shown_part); one listed with empty bounds is scrolled to.
tap_holding() {
    local bounds height screen last="" same=0 raised="" top="" read=0
    height=$(adb shell wm size </dev/null | tr -d '\r' | sed -n 's/.*x\([0-9]*\)$/\1/p' | tail -1)
    for _ in $(seq 1 40); do
        if ! dump_screen || ! screen=$(adb shell cat "$DUMP" </dev/null 2>/dev/null) || [ -z "$screen" ]; then
            sleep 1
            continue
        fi
        read=$((read + 1))
        bounds=$(LC_ALL=C sed 's/\xe2\x81[\xa6-\xa9]//g' <<<"$screen" | grep -o -e "text=\"[^\"]*$1[^\"]*\"[^>]*bounds=\"[^\"]*\"" -e "text='[^']*$1[^']*'[^>]*bounds=\"[^\"]*\"" | sed -n 1p |
            grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | paste -sd ' ') || bounds=""
        # shellcheck disable=SC2086 # the bounds are four words
        [ -z "$bounds" ] || bounds=$(shown_part $bounds) || bounds=""
        if [ -n "$bounds" ]; then
            if [ -z "$raised" ] && [ "${bounds##* }" -gt $((height * 7 / 8)) ]; then
                raised=1
                drag_up
                continue
            fi
            # shellcheck disable=SC2086 # as above
            set -- $bounds
            adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 )) </dev/null
            return
        fi
        if [ -z "$top" ]; then
            top=1
            scroll_to_top
            sleep 1
            continue
        fi
        if [ "$screen" = "$last" ]; then same=$((same + 1)); else same=0; fi
        [ "$same" -lt 2 ] || break
        last=$screen
        drag_up
    done
    echo "tap_holding: nothing that holds $1 to tap in $read dumps, from the list's top down$([ "$same" -lt 2 ] || echo " to its foot")" >&2
    return 1
}

# Waits until the audit overview shows, in any language, past its loading screen.
wait_for_overview() {
    local screen
    for _ in $(seq 1 60); do
        # Something to tap, and at least three texts: the loading screen ("Checking your phone…", one text beside a
        # progress bar) has a tap target of its own too, and a capture of it left the large-text check with no text to
        # compare (local runs of the screens shard beside three other emulators, 2026-11-25).
        if dump_screen && screen=$(adb shell cat "$DUMP") &&
            grep -q 'clickable="true"' <<<"$screen" &&
            [ "$(grep -o 'text="[^"][^"]*"' <<<"$screen" | wc -l)" -ge 3 ]; then
            return 0
        fi
        sleep 1
    done
    return 1
}

# Waits (up to $1 seconds, default 300) until the tracker scan has finished: the summary's line for
# the apps says so. The first scan of a phone reads every app's code; later ones reuse the results of
# unchanged apps. Each try opens the summary and starts from its top.
wait_for_tracker_scan() {
    local deadline=$((SECONDS + ${1:-300}))
    while [ "$SECONDS" -lt "$deadline" ]; do
        open_tab summary >/dev/null 2>&1 || true
        scroll_to_top
        scroll_to "The tracker check is done" && return 0
        sleep 3
    done
    return 1
}

# The call check of the real-apps lab (scripts/real-apps, audit C1 of its tooling plan, the review's R1): true only
# when the phone is known to be out of any call, on the text of `dumpsys telephony.registry` ($1), `dumpsys audio` ($2)
# and `dumpsys media.audio_policy` ($3), whole or only the lines call_idle keeps. All must hold:
# - the telephony registry prints at least one mCallState= line and every one is 0 (1 rings, 2 is off the hook);
# - the audio policy prints at least one "Phone state:" line and every one is AUDIO_MODE_NORMAL;
# - the audio service prints an "Audio mode:" section (Android 12 on) or an "mModeOwnerPid:" line (the Galaxy A40's
#   Android 11 prints no section), and in the section every "- Actual mode =" line (at least one) and every
#   "- Requested mode =" line is MODE_NORMAL, and every mModeOwnerPid is 0.
# The "Ringer mode:" section's "- mode (internal|external)" lines are the ringer, never the audio mode, and are not
# read. Anything missing, unparsable or different fails closed, so that a VoIP call (MODE_IN_COMMUNICATION, a mode
# owner) with mCallState 0 is a call. scripts/real-apps/device.py's call_reading is the same rule; the lab's tests hold
# the two to it on real dumps of the A40 and an emulator (scripts/real-apps/testdata) and on variants of them.
call_idle_reading() {
    local states value line lower section=no inside=no actual=no owners=no phone=no
    states=$(grep -oE 'mCallState=[^[:space:],]*' <<<"$1" | cut -d= -f2) || states=""
    [ -n "$states" ] || return 1
    while IFS= read -r value; do
        [ "$value" = 0 ] || return 1
    done <<<"$states"
    while IFS= read -r line; do
        [[ $line =~ Phone\ state:[[:blank:]]*([^[:space:]]*) ]] || continue
        phone=yes
        [ "${BASH_REMATCH[1]}" = AUDIO_MODE_NORMAL ] || return 1
    done <<<"$3"
    [ $phone = yes ] || return 1
    while IFS= read -r line; do
        line=${line%$'\r'}
        line=${line#"${line%%[![:space:]]*}"}
        line=${line%"${line##*[![:space:]]}"}
        lower=${line,,}
        if [ "$lower" = "audio mode:" ]; then
            section=yes
            inside=yes
            continue
        fi
        if [ $inside = yes ]; then
            if [[ $lower =~ ^-\ (requested|actual)\ mode\ =\ ([^[:space:]]*)$ ]]; then
                [ "${BASH_REMATCH[1]}" = actual ] && actual=yes
                case ${BASH_REMATCH[2]^^} in
                    MODE_NORMAL | NORMAL) ;;
                    *) return 1 ;;
                esac
                continue
            fi
            [[ $line == "- "* ]] || inside=no
        fi
        if [[ $line =~ ^mModeOwnerPid:[[:blank:]]*([^[:space:]]*)$ ]]; then
            owners=yes
            [ "${BASH_REMATCH[1]}" = 0 ] || return 1
        fi
    done <<<"$2"
    [ $section = yes ] || [ $owners = yes ] || return 1
    [ $section = no ] || [ $actual = yes ] || return 1
}

# True when the phone is out of any call (call_idle_reading), read afresh in one adb call; the lab calls it right before
# every input it sends: each key event, am start, pm clear and tap (audit C1). The audio service is read first and the
# telephony registry last, nearest the input, and only the lines the rule reads cross the cable (the command is
# scripts/real-apps/device.py's CALL_COMMAND). Says why on stderr when it fails; a reading that takes more than two
# seconds fails too, since it would no longer be a reading of the moment (device.py's READ_BOUND_MS).
call_idle() {
    local began=${EPOCHREALTIME//[.,]/} reading took
    reading=$(adb shell "echo @audio; dumpsys audio | grep -iE '^[[:space:]]*audio mode:|^[[:space:]]*- (requested|actual) mode =|mModeOwnerPid:'; echo @policy; dumpsys media.audio_policy | grep 'Phone state:'; echo @telephony; dumpsys telephony.registry | grep mCallState" </dev/null 2>/dev/null | tr -d '\r') || true
    took=$(((${EPOCHREALTIME//[.,]/} - began) / 1000))
    if ! call_idle_reading "$(sed -n '/^@telephony$/,$ { /^@/!p; }' <<<"$reading")" \
        "$(sed -n '/^@audio$/,/^@policy$/ { /^@/!p; }' <<<"$reading")" \
        "$(sed -n '/^@policy$/,/^@telephony$/ { /^@/!p; }' <<<"$reading")"; then
        echo "call_idle: the phone is in a call, or its call state could not be read: no input is sent" >&2
        return 1
    fi
    if [ "$took" -gt 2000 ]; then
        echo "call_idle: reading the call state took $took ms, more than two seconds: no input is sent" >&2
        return 1
    fi
}

# Taps the element whose text is exactly $1 on the current screen, without scrolling, as tap_now does, with the call
# check (call_idle) between reading where it is and the tap.
tap_now_idle() {
    dump_screen || return 1
    local bounds
    bounds=$(text_bounds "$1")
    [ -n "$bounds" ] || return 1
    call_idle || return 1
    set -- $bounds
    adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}

# Google Play on a test device or emulator on which someone has signed in by hand
# (data/app-signers/from-play.sh, compare-exodus.sh).

# True when package $1 is installed.
installed() {
    local paths
    paths=$(adb shell pm path "$1" 2>/dev/null) || return 1
    grep -q '^package:' <<<"$paths"
}

# Taps the element whose text is exactly $1 on the current screen, without scrolling.
tap_now() {
    dump_screen || return 1
    local bounds
    bounds=$(text_bounds "$1")
    [ -n "$bounds" ] || return 1
    set -- $bounds
    adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}

# Opens the Play listing of $1, taps Install and waits up to seven minutes for the app. Fails when
# the listing offers no Install button: the app is not listed, not in the account's country, or not
# for this device. Offers Play shows on the way, such as payment set-up, are declined; the app is
# never opened. Every input it sends (the listing's start, each tap, the Back key) comes within a second after the call
# check (call_idle), and none is sent while the phone is in a call or its call state cannot be read (the real-apps lab,
# audit C1): the listing is then not opened, or the taps wait.
install_from_play() {
    call_idle || return 1
    adb shell am start -a android.intent.action.VIEW -d "market://details?id=$1" com.android.vending >/dev/null
    local tapped=no
    for _ in $(seq 1 10); do
        sleep 2
        tap_now_idle Install && { tapped=yes; break; }
    done
    if [ $tapped = no ]; then
        call_idle && adb shell input keyevent KEYCODE_BACK
        return 1
    fi
    for _ in $(seq 1 200); do
        installed "$1" && return 0
        tap_now_idle Skip || tap_now_idle "Not now" || true
        sleep 2
    done
    return 1
}
