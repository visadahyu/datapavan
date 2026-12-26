#!/usr/bin/env bash
# The network part's memory (W9 part 4, docs/network-memory.md): Datapavan Advanced's release build measured as the best
# projects measure memory, at settled points, over cycles, against a budget and a baseline.
#
# - The measure: the private footprint, Private Dirty + SwapPss Dirty of `dumpsys meminfo -d`'s TOTAL line, the memory
#   that is the process's own and that no other process would free (the audit of 2026-12-02, finding 2). PSS, Private
#   Clean, RSS and the App Summary's parts are reported beside it.
# - The points, in each cycle: `open`, the network screen open, 5 s after it showed "Turn off" and once its Java heap has
#   settled: it holds no more than 2 MB beyond its own size, or what it holds fell less than 1 MB in 4 s, or 60 s have
#   passed since the screen showed (BH1: the pages freed after the network part's start, which ART gave back within 2 s
#   of the look at 5 s on Android 15 and 11; each look in open-heap.tsv, the report's table and the verdicts, which
#   warn on a wait past 15 s or a first look over 30 MB); `alone`, the service alone, 60 s after the screen closed,
#   unforced (finding 4); `load`, 5 s after a fixed workload (16 flows at once,
#   64 MB in all, from the shell through the tunnel to the check's test server) with "Now" open; `after`, 60 s after
#   "Now" and the network screen closed, once the workload ended (finding 5); `trim`, 10 s after a forced
#   `am send-trim-memory RUNNING_LOW`, reported apart with the command's output and never gated.
# - The audit's state at `alone` and `after` is fixed: its screen in front and its process alive, read with pidof,
#   and recorded in audit.tsv (finding 3).
# - `alone` and `after` are read once none of the resolver's threads is left (2026-12-26, "A name asked before the read"
#   in the document): another app's name asked in the minute before leaves 1.5 to 2 MB in the network process for a while,
#   and the read then took a second state of it. Where a name came after the app gave its pages back, the screen is opened
#   and closed again and the read comes 60 s after that, at most three times (six a run), then as it is; each look in
#   quiet.tsv, the thread names at every point in dumps/. No cycle is left out for what it reads, and no gate moved.
# - Five cycles, each from a force-stop; the medians across them and their spread (finding 6). On an emulator a cycle
#   whose screen-open read a burst (more than 1.5 times the run's median at `alone`, its Java heap still holding over 2 MB
#   beyond its size when the wait at `open` ended) runs once again, at most two a run,
#   said in reruns.txt (the review of 2026-12-03, minor 3). The rule is unchanged by the wait at `open`, which leaves it
#   only a heap still holding them at the wait's end.
#
# Sourced by scripts/verify-network-release.sh, which runs the cycles on the emulator after its own checks and gates
# them (CI's activity shard). Run by itself:
#
#   ANDROID_SERIAL=<serial> NETWORK_TEST_HOST=<this computer on the phone's Wi-Fi> scripts/network-memory.sh [APK]
#   ANDROID_SERIAL=<serial> NETWORK_TEST_HOST=<...> scripts/network-memory.sh --signed datapavan-advanced-<version>.apk
#       a phone: Advanced's release, signed here with a throwaway key (APK, by default Gradle's unsigned release) or
#       as given, installed in place of the Advanced there, which is uninstalled before and after with its log; the
#       same cycles and points. The results go to build/network-memory/<time>-<model>/; the verdicts are reported and
#       not gated, since the budget and the baseline are the emulator's. It touches no other app: before every input
#       it reads the call state (adb-ui.sh's call_idle) and sends nothing during a call. It reads `dumpsys meminfo -d`
#       only: no showmap, which needs root (finding 10). The phone stays awake while charging ("Stay awake").
#   ANDROID_SERIAL=emulator-NNNN scripts/network-memory.sh --compare UNSIGNED.apk SIGNED.apk
#       an emulator only: the same commit's unsigned release (A, signed here with a throwaway key) and its signed
#       release (B) in turn, A B B A, NETWORK_MEMORY_BLOCK_CYCLES cycles each (5), each block from a fresh install;
#       fails when B's footprint is higher by the relative gate of scripts/network-memory.py (an exact one-sided
#       rank-sum p-value at `open`, `alone` and `after`, adjusted by Holm's method to 0.05 for the run, and a rise of
#       5 % or more; the review of 2026-12-03, major 2). Five cycles a block keep a false failure of identical builds
#       to about 1 run in 100 and catch a 10 % rise at each of the three points in 96 runs of 100 or more
#       (docs/network-memory.md). scripts/verify-signed-release.sh advanced runs it after the signed APK's own release
#       check, which gates it absolutely, by the budget and the baseline: the two together.
#
#   scripts/network-memory.sh --self-test
#       the wait at `open`'s loop, on made-up dumps and no device: given back, steady, its bound, and a dump with no
#       Java heap's row (a failure on an emulator, a verdict on a phone); the wait before `alone` and `after`, on made-up
#       thread names; and that both waits' numbers are still the app's (Exchanger.kt, FreedPages.kt).
#
# NETWORK_MEMORY_OUT names the results' folder; NETWORK_MEMORY_CYCLES the cycles (5); NETWORK_MEMORY_COMMIT the
# commit recorded where git cannot say it; NETWORK_MEMORY_OPEN_WAIT_S the wait at `open`'s bound in whole seconds from
# the screen's start (60), for a try of the bound only.
set -euo pipefail

ROOT=${ROOT:-"$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"}
NM_PKG=org.visadahyu.datapavan.advanced
NM_AUDIT="$NM_PKG/org.visadahyu.datapavan.MainActivity"
NM_NETWORK_SCREEN="$NM_PKG/org.visadahyu.datapavan.network.MainActivity"
NM_NOW="$NM_PKG/org.visadahyu.datapavan.network.NowActivity"
NM_CYCLES=${NETWORK_MEMORY_CYCLES:-5}
NM_BLOCK_CYCLES=${NETWORK_MEMORY_BLOCK_CYCLES:-5}
NM_SETTLE_S=60
NM_OPEN_SETTLE_S=5
# The read at `open` waits, at most NM_OPEN_HEAP_WAIT_S from the screen's "Turn off", looking every NM_OPEN_HEAP_EVERY_S,
# until the Java heap has settled (network-memory.py look: its margin of 2 MB and its rule of 1 MB in 4 s): pages its
# collector freed after the screen's start and has given back, or holds (BH1; docs/network-memory.md, "The points").
NM_OPEN_HEAP_WAIT_S=${NETWORK_MEMORY_OPEN_WAIT_S:-60}
NM_OPEN_HEAP_EVERY_S=2
case $NM_OPEN_HEAP_WAIT_S in
    '' | *[!0-9]*)
        echo "NETWORK_MEMORY_OPEN_WAIT_S is \"$NM_OPEN_HEAP_WAIT_S\": the wait at open's bound in whole seconds (60)" >&2
        return 2 2>/dev/null || exit 2
        ;;
esac
NM_TRIM_SETTLE_S=10
# How many times the screen is opened and closed again before a read at `alone` or `after` that a name came before
# (nm_settled). On a phone never, whose own apps ask names all the time and whose verdicts gate nothing.
NM_QUIET_REOPEN=3
NM_LOAD_FLOWS=16
NM_LOAD_MB=64
# The budget, on the footprint's median at `open` and at `alone`, in MB: 36, set by the maintainer on 2026-12-03 from
# ten runs of main (28.2 at `open`, about 1.25 times it; Android 17 with 16 KB pages read 33.1) (docs/network-memory.md).
NETWORK_FOOTPRINT_BUDGET_MB=${NETWORK_FOOTPRINT_BUDGET_MB:-36}
# How far over its value before the load the footprint may stay 60 s after it: the median of the cycles' differences,
# in percent of the median before. Ten runs of main read 1.8 to 8.3 % (docs/network-memory.md), so 15.
NM_LOAD_SLACK_PCT=15
NM_BASELINE="$ROOT/scripts/testdata/network-memory-baseline.tsv"
NM_PHONE=""
# Whether the cycles take the load and after-load points: left out only on a phone that cannot reach this computer's
# test server (its firewall), and said so.
NM_LOAD=1

# shellcheck source=scripts/adb-ui.sh
declare -F tap_text >/dev/null || . "$ROOT/scripts/adb-ui.sh"

# The pid of the process named $1, or nothing.
nm_pid() {
    { adb shell pidof "$1" </dev/null 2>/dev/null || true; } | tr -d '\r' | awk '{ print $1 }'
}

# The window in front, as package/activity.
nm_focus() {
    window_dump_now | sed -n '/mCurrentFocus=Window{/ { s/.*mCurrentFocus=Window{[^ ]* [^ ]* \([^}]*\)}.*/\1/p; q; }'
}
nm_front_is() { [ "$(nm_focus)" = "$1" ]; }

# Whether Android holds a VPN owned by the network part.
vpn_up() { vpn_is_up "$NM_PKG"; }

# The network screen opened as users open it, from the audit's network page, and the tunnel turned on there, with a
# second try if the first tap did nothing (CI, 2026-11-11). The screen stays open.
nm_turn_on() {
    local attempt
    for attempt in 1 2; do
        start_audit "$NM_PKG" || return 1
        open_tab network || return 1
        tap_id open-network || return 1
        within 15 screen_has "Turn on" || true
        tap_text "Turn on" || [ "$attempt" = 1 ] || return 1
        within 20 vpn_up && return 0
        echo "the tunnel was not up 20 s after \"Turn on\": $VPN_READ" >&2
    done
    return 1
}

# Sleeps until $2 seconds have passed since $1 (a value of SECONDS).
nm_wait_from() {
    local left=$(($2 - (SECONDS - $1)))
    [ "$left" -le 0 ] || sleep "$left"
}

# The names of the threads of process $1, one a line, as the kernel keeps them (at most 15 letters); a thread that ends
# meanwhile is left out. It reads /proc alone: nothing runs in the process, where `dumpsys meminfo` has the app collect its
# Java heap (AOSP's ActivityThread.dumpMemInfo).
nm_thread_names() {
    { adb shell "cat /proc/$1/task/*/comm" </dev/null 2>/dev/null || true; } | tr -d '\r'
}

# The network process's memory at point $2 of cycle $1: the dump kept, its measures added to the run's cycles.tsv, and the
# names of its threads beside it.
nm_read() {
    local pid dump
    pid=$(nm_pid "$NM_PKG:network")
    [ -n "$pid" ] || { echo "no network process at $2 of cycle $1" >&2; return 1; }
    dump="$NM_OUT/dumps/cycle$1-$2.txt"
    { adb shell dumpsys meminfo -d "$pid" </dev/null || true; } | tr -d '\r' >"$dump"
    python3 -I "$ROOT/scripts/network-memory.py" read "$dump" >"$dump.kb" || return 1
    awk -v c="$1" -v p="$2" '{ printf "%s\t%s\t%s\t%s\n", c, p, $1, $2 }' "$dump.kb" >>"$NM_OUT/cycles.tsv"
    awk -v c="$1" -v p="$2" -v pid="$pid" '{ v[$1] = $2 } END {
        printf "  cycle %s, %s: footprint %.1f MB, PSS %.1f MB, Private Clean %.1f MB, RSS %.1f MB (pid %s)\n",
            c, p, v["footprint"] / 1024, v["pss"] / 1024, v["private_clean"] / 1024, v["rss"] / 1024, pid }' "$dump.kb"
    nm_thread_names "$pid" >"${dump%.txt}.threads"
}

# The network screen closed over the audit, by Back: NM_CLOSED is then when (SECONDS).
nm_close_screen() {
    adb shell input keyevent KEYCODE_BACK </dev/null
    NM_CLOSED=$SECONDS
    within 10 nm_front_is "$NM_AUDIT" || { echo "the audit was not in front once the network screen closed (cycle $1)" >&2; return 1; }
}

# The wait before the read at point $2 of cycle $1: 60 s from the screen's close (NM_CLOSED), then until the network process
# has none of its resolver's threads, which live 60 s after the last exchange (network-memory.py quiet decides). A name asked
# after the app gave its freed pages back, 5 s after the close, left what nothing collected since: the network screen is
# then opened and closed again, as a user does, for the app to give its pages back once more, and the wait begins anew, at
# most NM_QUIET_REOPEN times, and six in the run. A list with no thread in it is a defect of the reading, as a dump with no Java heap's row is.
nm_settled() {
    local c=$1 point=$2 reopen=$NM_QUIET_REOPEN reopened=0 pid names said
    [ -z "$NM_PHONE" ] || reopen=0
    names="$NM_OUT/dumps/cycle$c-$point-look.threads"
    while :; do
        nm_wait_from "$NM_CLOSED" "$NM_SETTLE_S"
        pid=$(nm_pid "$NM_PKG:network")
        [ -n "$pid" ] || { echo "no network process before $point of cycle $c" >&2; return 1; }
        nm_thread_names "$pid" >"$names"
        said=$(python3 -I "$ROOT/scripts/network-memory.py" quiet "$NM_OUT" "$c" "$point" "$reopened" $((SECONDS - NM_CLOSED)) \
            "$names" --reopen "$reopen") || return 1
        [ "${said#* }" = "$said" ] || echo "  ${said#* }"
        case ${said%% *} in
            wait) sleep 1 ;;
            again)
                tap_id open-network || { echo "no way back to the network screen before $point of cycle $c" >&2; return 1; }
                within 15 screen_has "Turn off" || { echo "the network screen did not open again before $point of cycle $c" >&2; return 1; }
                nm_close_screen "$c" || return 1
                reopened=$((reopened + 1))
                ;;
            none)
                [ -n "$NM_PHONE" ] || { echo "no thread of the network process could be read before $point of cycle $c: the wait cannot look" >&2; return 1; }
                break
                ;;
            *) break ;;
        esac
    done
    rm -f "$names"
}

# The wait before the read at `open` in cycle $1, from $2 (SECONDS when the screen showed "Turn off"): the network
# process's Java heap looked at every NM_OPEN_HEAP_EVERY_S until it has settled (network-memory.py look decides: no more
# than 2 MB beyond its size, less than 1 MB fewer in 4 s, or NM_OPEN_HEAP_WAIT_S from the screen's start), and said. Each
# look goes to open-heap.tsv (cycle, seconds, the heap's rows in KB as network-memory.py held reads them, the decision);
# the first look's dump is kept beside the cycle's. A heap still holding pages at the end is read as it is, and the burst
# rule (network-memory.py rerun) decides. A dump with no Java heap's row is a defect of the reading: it fails on an
# emulator, whose gate would otherwise read the bursts again; on a phone, whose verdicts gate nothing, the read goes on
# and the verdicts say it.
nm_open_settle() {
    local c=$1 since=$2 pid look said first=1
    pid=$(nm_pid "$NM_PKG:network")
    [ -n "$pid" ] || { echo "no network process at open of cycle $c" >&2; return 1; }
    look="$NM_OUT/dumps/cycle$c-open-look.txt"
    while :; do
        { adb shell dumpsys meminfo -d "$pid" </dev/null || true; } | tr -d '\r' >"$look"
        said=$(python3 -I "$ROOT/scripts/network-memory.py" look "$NM_OUT" "$c" $((SECONDS - since)) "$look" \
            --bound-s "$NM_OPEN_HEAP_WAIT_S") || return 1
        if [ -n "$first" ]; then
            first=""
            mv "$look" "$NM_OUT/dumps/cycle$c-open-first.txt"
        fi
        [ "${said#* }" = "$said" ] || echo "  ${said#* }"
        case ${said%% *} in
            wait) sleep "$NM_OPEN_HEAP_EVERY_S" ;;
            none)
                [ -n "$NM_PHONE" ] || { echo "the network process's dump at open of cycle $c has no Java heap's row (dumps/cycle$c-open-first.txt or the last look): the wait cannot look" >&2; return 1; }
                break
                ;;
            *) break ;;
        esac
    done
    rm -f "$look"
}

# The audit's state at point $2 of cycle $1, fixed: its screen in front and its process alive (pidof), recorded.
nm_audit_state() {
    local main network focus
    main=$(nm_pid "$NM_PKG")
    network=$(nm_pid "$NM_PKG:network")
    focus=$(nm_focus)
    printf '%s\t%s\t%s\t%s\t%s\n' "$1" "$2" "${main:-none}" "${network:-none}" "${focus:-none}" >>"$NM_OUT/audit.tsv"
    if [ -z "$main" ] || [ "$focus" != "$NM_AUDIT" ]; then
        echo "the audit's state at $2 of cycle $1 is not the fixed one: its process ${main:-not running}, in front ${focus:-nothing}" >&2
        return 1
    fi
}

# The fixed workload of cycle $1: NM_LOAD_FLOWS connections at once from the shell, through the tunnel, to the test
# server's /bytes, NM_LOAD_MB MB in all. Every flow must bring its whole answer, head and body, as many bytes as the
# same request to the server from this computer; a short one is named with its bytes and time, and each flow's bytes
# and seconds go to workload.tsv.
#
# Each nc's input stays open until its own flow has ended. Toybox 0.8.3's netcat (Android 11) half-closes once its input
# ends, and when the server's close then comes with the flow's tail still unread, it can quit before reading it: on the A40
# on 2026-12-03, `printf ... | nc` lost 1 to 46 KB at the end of 14 of 96 flows with the tunnel off and 1 of 96 with
# it on, and none of 80 with the input held open, either way. nc's -W ends a flow that brings nothing for 60 s, never a
# live one; the input is held 180 s at most, and the whole workload 240 s.
nm_workload() {
    local each=$((NM_LOAD_MB * 1048576 / NM_LOAD_FLOWS)) whole said dir=/data/local/tmp/datapavan-workload
    whole=$(python3 -I - "$PORT" "$each" <<'PY'
import socket, sys
s = socket.create_connection(("127.0.0.1", int(sys.argv[1])), timeout=30)
s.sendall(f"GET /bytes/{sys.argv[2]} HTTP/1.0\r\n\r\n".encode())
n = 0
while True:
    got = s.recv(1 << 20)
    if not got:
        break
    n += len(got)
print(n)
PY
    ) || { echo "the test server did not answer this computer's own request for /bytes/$each" >&2; return 1; }
    said=$({ timeout 240 adb shell "D=$dir; rm -rf \$D; mkdir -p \$D; i=0
        while [ \$i -lt $NM_LOAD_FLOWS ]; do
            ( cut -d' ' -f1 /proc/uptime >\$D/\$i.start
              ( printf 'GET /bytes/$each HTTP/1.0\r\n\r\n'; n=0
                while [ ! -e \$D/\$i.end ] && [ \$n -lt 1800 ]; do sleep 0.1; n=\$((n + 1)); done ) |
                { nc -w 15 -W 60 $HOST $PORT | wc -c >\$D/\$i.bytes; cut -d' ' -f1 /proc/uptime >\$D/\$i.end; } ) &
            i=\$((i + 1))
        done
        wait
        i=0
        while [ \$i -lt $NM_LOAD_FLOWS ]; do echo flow \$i \$(cat \$D/\$i.bytes \$D/\$i.start \$D/\$i.end 2>/dev/null); i=\$((i + 1)); done
        rm -rf \$D" </dev/null 2>&1 || true; } | tr -d '\r')
    awk -v whole="$whole" -v flows="$NM_LOAD_FLOWS" -v c="$1" -v out="$NM_OUT/workload.tsv" '
        $1 == "flow" && NF == 5 { n++; t = $5 - $4; printf "%s\t%s\t%s\t%.2f\n", c, $2, $3, t >>out
            if (tmin == "" || t < tmin) tmin = t
            if (t > tmax) tmax = t
            if ($3 != whole) { bad++; printf "the workload'"'"'s flow %s brought %s of %s bytes in %.2f s\n", $2, $3, whole, t >"/dev/stderr" } }
        $1 == "flow" && NF != 5 { bad++; printf "the workload'"'"'s flow %s left no count or time: %s\n", $2, $0 >"/dev/stderr" }
        END {
            if (n + bad < flows) { printf "the workload reported %d of its %d flows\n", n + bad, flows >"/dev/stderr"; exit 1 }
            if (bad) exit 1
            printf "  the workload: %d flows at once, each its whole %d bytes (the answer'"'"'s head too), in %.1f to %.1f s\n", n, whole, tmin, tmax }' <<<"$said" ||
        { grep -v '^flow ' <<<"$said" | head -5 | sed 's/^/  adb said: /' >&2; return 1; }
}

# One cycle, numbered $1, from a force-stop: the five points.
nm_cycle() {
    local c=$1 shown
    nm_turn_on || { echo "the tunnel did not come up in cycle $c" >&2; return 1; }
    within 15 screen_has "Turn off" || { echo "the network screen did not show \"Turn off\" in cycle $c" >&2; return 1; }
    shown=$SECONDS
    sleep "$NM_OPEN_SETTLE_S"
    nm_open_settle "$c" "$shown" || return 1
    nm_read "$c" open || return 1
    nm_close_screen "$c" || return 1
    nm_settled "$c" alone || return 1
    nm_audit_state "$c" alone || return 1
    nm_read "$c" alone || return 1
    [ -n "$NM_LOAD" ] || { nm_trim "$c"; return; }
    # The load, with "Now" open over the network screen.
    tap_id open-network || { echo "no way back to the network screen in cycle $c" >&2; return 1; }
    within 15 screen_has "Turn off" || { echo "the network screen did not open again in cycle $c" >&2; return 1; }
    tap_text "See what apps send now" || { echo "no way to \"Now\" in cycle $c" >&2; return 1; }
    within 15 nm_front_is "$NM_NOW" || { echo "\"Now\" did not open in cycle $c" >&2; return 1; }
    nm_workload "$c" || return 1
    sleep "$NM_OPEN_SETTLE_S"
    nm_read "$c" load || return 1
    adb shell input keyevent KEYCODE_BACK </dev/null
    within 10 nm_front_is "$NM_NETWORK_SCREEN" || { echo "the network screen was not in front once \"Now\" closed (cycle $c)" >&2; return 1; }
    nm_close_screen "$c" || return 1
    nm_settled "$c" after || return 1
    nm_audit_state "$c" after || return 1
    nm_read "$c" after || return 1
    nm_trim "$c"
}

# The forced trim in cycle $1, apart: its command's own words are kept, since it may do nothing (finding 4); then the
# app stopped.
nm_trim() {
    local c=$1 pid said
    pid=$(nm_pid "$NM_PKG:network")
    said=$({ adb shell am send-trim-memory "$pid" RUNNING_LOW </dev/null 2>&1 || true; } | tr -d '\r' | tr '\n' ' ')
    printf 'cycle %s: am send-trim-memory %s RUNNING_LOW: %s\n' "$c" "$pid" "${said:-(no output)}" >>"$NM_OUT/trim.txt"
    sleep "$NM_TRIM_SETTLE_S"
    nm_read "$c" trim || return 1
    adb shell am force-stop "$NM_PKG" </dev/null
}

# Cycles $1 to $2, each from a force-stop.
nm_cycles() {
    local c
    for ((c = $1; c <= $2; c++)); do
        adb shell am force-stop "$NM_PKG" </dev/null
        nm_cycle "$c" || return 1
    done
}

# A run's NM_CYCLES cycles; then, on an emulator, each cycle whose screen-open read a burst once again, at most two
# (scripts/network-memory.py rerun, the review of 2026-12-03, minor 3). Not on a phone, whose screen-open reads its GPU's
# buffers too (the A40's is three times its `alone`) and whose verdicts gate nothing.
nm_measure() {
    local again c
    nm_cycles 1 "$NM_CYCLES" || return 1
    [ -z "$NM_PHONE" ] || return 0
    again=$(python3 -I "$ROOT/scripts/network-memory.py" rerun "$NM_OUT") || return 1
    for c in $again; do
        echo "  a screen-open burst: cycle $c runs in its place (reruns.txt)"
        nm_cycles "$c" "$c" || return 1
    done
}

# The emulator's version into NM_EMULATOR, as `emulator -version` prints it ("37.3.10.0 (build_id 16970787)"); "none"
# on a phone. It is read first from the SDK emulator's source.properties, which every emulator package carries and which
# the emulator CI's step pins writes too: Pkg.Revision, the release's first three numbers (a stable release's fourth,
# which -version adds, is 0), and Pkg.BuildId. CI's runner cannot run `emulator -version` at all: the windowed qemu it
# starts for it lacks libpulse.so.0 there (CI run 47065913502), while the headless one runs the checks. Without the file,
# `emulator -version`'s line is read, on whichever line it prints it (the review of 2026-12-03, critical 1). "unknown"
# when neither says it, with the file's and the tool's first lines kept in NM_EMULATOR_SAID for env.tsv.
nm_emulator_version() {
    local sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}} props rev id out
    NM_EMULATOR=none NM_EMULATOR_SAID=""
    is_emulator </dev/null || return 0
    props="$sdk/emulator/source.properties"
    rev=$(sed -n 's/^Pkg\.Revision=\([0-9]*\.[0-9]*\.[0-9]*\)[[:space:]]*$/\1/p' "$props" 2>/dev/null || true)
    id=$(sed -n 's/^Pkg\.BuildId=\([0-9]*\)[[:space:]]*$/\1/p' "$props" 2>/dev/null || true)
    if [ -n "$rev" ] && [ -n "$id" ]; then
        NM_EMULATOR="$rev.0 (build_id $id)"
        return 0
    fi
    out=$("$sdk/emulator/emulator" -version </dev/null 2>&1 || true)
    NM_EMULATOR=$(sed -n '/Android emulator version [0-9.]* (build_id [0-9]*)/ { s/.*Android emulator version \([0-9.]*\) (build_id \([0-9]*\)).*/\1 (build_id \2)/p; q; }' <<<"$out")
    if [ -z "$NM_EMULATOR" ]; then
        NM_EMULATOR=unknown
        NM_EMULATOR_SAID=$({ sed -n '1,5p' "$props" 2>/dev/null || echo "no $props"; sed -n '1,3p' <<<"$out"; } |
            cut -c1-300 | tr '\t\r' '  ' | paste -sd '|' -)
    fi
}

# The run's folder $1 begun: what it was measured on, in env.tsv, kept when the folder already has it (a block of
# --compare). $2 is the APK measured, as built: an unsigned release's hash, not that of its copy signed for the run.
nm_begin() {
    local commit mem size density
    NM_OUT=$1
    mkdir -p "$NM_OUT/dumps"
    touch "$NM_OUT/cycles.tsv"
    [ ! -s "$NM_OUT/env.tsv" ] || return 0
    commit=${NETWORK_MEMORY_COMMIT:-$(git -C "$ROOT" rev-parse --short=8 HEAD 2>/dev/null || echo unknown)}
    mem=$(adb shell cat /proc/meminfo </dev/null | tr -d '\r' | awk '/^MemTotal:/ { print int(($2 / 1024 + 511) / 512) * 512 }')
    size=$(adb shell wm size </dev/null | tr -d '\r' | awk -F': ' '{ s = $2 } END { print s }')
    density=$(adb shell wm density </dev/null | tr -d '\r' | awk -F': ' '{ d = $2 } END { print d }')
    {
        printf 'commit\t%s\n' "$commit"
        printf 'apk\t%s %s\n' "$(basename "$2")" "$(sha256sum "$2" | cut -c1-16)"
        printf 'fingerprint\t%s\n' "$(adb shell getprop ro.build.fingerprint </dev/null | tr -d '\r')"
        nm_emulator_version
        printf 'emulator\t%s\n' "$NM_EMULATOR"
        [ -z "$NM_EMULATOR_SAID" ] || printf 'emulator_said\t%s\n' "$NM_EMULATOR_SAID"
        printf 'device\t%s MB, %s, %s dpi\n' "$mem" "$size" "$density"
        printf 'model\t%s, Android %s\n' "$(adb shell getprop ro.product.model </dev/null | tr -d '\r')" \
            "$(adb shell getprop ro.build.version.release </dev/null | tr -d '\r')"
        printf 'audit\tits screen in front and its process alive (pidof) at alone and after\n'
        printf 'workload\t%s flows at once, %s MB\n' "$NM_LOAD_FLOWS" "$NM_LOAD_MB"
    } >"$NM_OUT/env.tsv"
}

# The run's report (report.md) and verdicts (verdicts.txt), written to the job summary on CI; with $1 "gate", fails as
# the verdicts do (the budget, the return after the load, the baseline, an environment value not read), otherwise
# reports only. NM_NOT_COMPARED is set to what of the baseline was not compared, and why, or to nothing: on GitHub each
# reason is also a warning on the run's page and a line at the top of the job summary, and the job does not fail on it
# (a new image is not a regression, but the baseline must follow it: docs/network-memory.md, "A baseline not compared").
nm_finish() {
    local status=0
    python3 -I "$ROOT/scripts/network-memory.py" summary "$NM_OUT" >"$NM_OUT/summary.tsv"
    python3 -I "$ROOT/scripts/network-memory.py" report "$NM_OUT" >"$NM_OUT/report.md"
    python3 -I "$ROOT/scripts/network-memory.py" gate "$NM_OUT" --baseline "$NM_BASELINE" \
        --budget-mb "$NETWORK_FOOTPRINT_BUDGET_MB" --load-slack-pct "$NM_LOAD_SLACK_PCT" >"$NM_OUT/verdicts.txt" || status=$?
    NM_NOT_COMPARED=$(sed -n 's/^note: baseline not compared //p' "$NM_OUT/verdicts.txt" | paste -sd ';' - | sed 's/;/; /g')
    [ ! -s "$NM_OUT/trim.txt" ] || { echo; echo "The forced trim, apart (never gated):"; sed 's/^/    /' "$NM_OUT/trim.txt"; } >>"$NM_OUT/verdicts.txt"
    sed 's/^/  /' "$NM_OUT/verdicts.txt"
    echo "  the results: ${NM_OUT#"$ROOT/"}/ (report.md, cycles.tsv, summary.tsv, audit.tsv, trim.txt, workload.tsv, dumps/)"
    if [ -n "${GITHUB_ACTIONS:-}" ] && [ -n "$NM_NOT_COMPARED" ] && [ -z "$NM_PHONE" ]; then
        # The baseline is Android 15's image: on the versions lane's other Android versions nothing is compared by
        # design, which a notice says, so that the warning keeps its meaning, a new baseline needed, for Android 15's
        # (BH1 unit 3's review, nit 15).
        local base_version device_version
        base_version=$(awk -F'\t' '!/^#/ && $7 ~ /:[0-9]+\// { split($7, a, ":"); split(a[2], b, "/"); print b[1]; exit }' "$NM_BASELINE")
        device_version=$(adb shell getprop ro.build.version.release </dev/null 2>/dev/null | tr -d '\r' || true)
        if [ -n "$base_version" ] && [ -n "$device_version" ] && [ "$device_version" != "$base_version" ]; then
            echo "::notice title=Network memory baseline not compared::the baseline is Android $base_version's image, so on Android $device_version (the versions lane) only the budget gates, as docs/network-memory.md says; no new baseline is needed"
        else
            sed -n 's/^note: baseline not compared //p' "$NM_OUT/verdicts.txt" | sed 's/%/%25/g' |
                sed 's/^/::warning title=Network memory baseline not compared::baseline not compared /'
        fi
    fi
    # The waits' warnings (at `open`, a wait past 15 s or a first look over 30 MB; at `alone` and `after`, a read taken with
    # the resolver's threads there, or a wait that cannot see them): on the run's page and at the top of the job summary,
    # never a failure (BH1's review, finding 1).
    if [ -n "${GITHUB_ACTIONS:-}" ] && [ -z "$NM_PHONE" ]; then
        sed -n 's/^warn: //p' "$NM_OUT/verdicts.txt" | sed 's/%/%25/g' |
            sed 's/^/::warning title=Network memory, the waits::/'
    fi
    if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
        {
            if grep -q '^warn: ' "$NM_OUT/verdicts.txt"; then
                echo "**The network part's memory, the waits before its reads:** $(sed -n 's/^warn: //p' "$NM_OUT/verdicts.txt" | paste -sd ' ' -)"
                echo "What it means: docs/network-memory.md, \"The points\" and \"A name asked before the read\"."
                echo
            fi
            if [ -n "$NM_NOT_COMPARED" ]; then
                echo "**The network part's memory was not compared with its baseline:** $NM_NOT_COMPARED. What it means"
                echo "and what to do: docs/network-memory.md, \"A baseline not compared\"."
                echo
            fi
            cat "$NM_OUT/report.md"; echo; echo '```'; cat "$NM_OUT/verdicts.txt"; echo '```'
        } >>"$GITHUB_STEP_SUMMARY"
    fi
    [ "$status" -le 1 ] || return "$status"
    [ "${1:-}" != gate ] || return "$status"
}

# A release APK $1 signed with a key made for this run and thrown away, never the project's, written to $2.
nm_sign_throwaway() {
    local tools work
    tools=$(find "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}/build-tools" -maxdepth 1 -mindepth 1 -type d | sort -V | tail -1)
    work=$(mktemp -d)
    keytool -genkeypair -keystore "$work/throwaway.jks" -storepass throwaway -keypass throwaway -alias throwaway \
        -keyalg RSA -keysize 2048 -validity 1 -dname "CN=Advanced release check" >/dev/null 2>&1
    "$tools/zipalign" -f -p 16 "$1" "$work/aligned.apk"
    "$tools/apksigner" sign --ks "$work/throwaway.jks" --ks-pass pass:throwaway --out "$2" "$work/aligned.apk" 2>/dev/null
    rm -rf "$work"
}

# Advanced's APK $1 installed in place of the one there, its VPN consent given, its onboarding answered by taps as a
# user who answers "No" does, the tunnel turned on and the log set to keep 30 days, as the release check does; then
# stopped.
nm_setup() {
    adb uninstall "$NM_PKG" >/dev/null 2>&1 </dev/null || true
    adb install "$1" >/dev/null </dev/null || { echo "Android did not install $1" >&2; return 1; }
    allow_vpn "$NM_PKG" || { echo "Android did not take the VPN consent" >&2; return 1; }
    profile_off_by_taps "$NM_PKG" || { echo "the onboarding and the switch could not be answered by taps" >&2; return 1; }
    [ "$(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')" -lt 37 ] ||
        adb shell pm grant "$NM_PKG" android.permission.ACCESS_LOCAL_NETWORK </dev/null
    nm_turn_on || { echo "the tunnel did not come up" >&2; return 1; }
    scroll_to "30 days" && tap_text "30 days" || { echo "no choice of 30 days for the log" >&2; return 1; }
    sleep 2
    adb shell am force-stop "$NM_PKG" </dev/null
}

# On a phone, every input waits for the call check first (adb-ui.sh's call_idle): adb itself, wrapped, refuses an
# input, an activity start or a stop while a line is in a call.
nm_phone_guard() {
    NM_PHONE=1
    adb() {
        case " $* " in
            *" input "* | *" am start "* | *" am force-stop "* | *" install "* | *" uninstall "*)
                call_idle || { echo "the phone is in a call, or its state could not be read: stopped" >&2; return 1; }
                ;;
        esac
        command adb "$@"
    }
}

nm_main() {
    local signed="" apk unsigned built run answer status=0
    case ${1:-} in
        --compare) nm_compare "${2:?usage: scripts/network-memory.sh --compare UNSIGNED.apk SIGNED.apk}" "${3:?}"; return ;;
        --signed) signed=${2:?usage: scripts/network-memory.sh --signed datapavan-advanced-<version>.apk}; shift 2 ;;
    esac
    unsigned=${1:-$ROOT/android/app/build-advanced/outputs/apk/release/app-release-unsigned.apk}
    [ -n "${ANDROID_SERIAL:-}" ] || { echo "set ANDROID_SERIAL: this script installs Advanced on the device it names" >&2; return 2; }
    if ! is_emulator </dev/null; then
        nm_phone_guard
        HOST=${NETWORK_TEST_HOST:?set NETWORK_TEST_HOST to the address of this computer on the Wi-Fi of the phone}
        HOST_PORTS_FIXED=1
        [ "$(adb shell settings get global stay_on_while_plugged_in </dev/null | tr -d '\r')" != 0 ] ||
            { echo "the phone's screen would sleep in the 60 s waits: turn on Stay awake in its developer options" >&2; return 2; }
    else
        HOST=10.0.2.2
        adb shell svc power stayon true </dev/null
    fi
    # shellcheck source=scripts/host-ports.sh
    . "$ROOT/scripts/host-ports.sh"
    NM_WORK=$(mktemp -d)
    SERVER=""
    trap 'adb uninstall "$NM_PKG" >/dev/null 2>&1 </dev/null || true; [ -z "$SERVER" ] || kill "$SERVER" 2>/dev/null || true; rm -rf "$NM_WORK"' EXIT
    host_server || return 1
    answer=pong
    [ -z "$NM_PHONE" ] || answer=$({ timeout 15 adb shell "printf 'GET /ping HTTP/1.0\r\n\r\n' | nc -w 5 $HOST $PORT" </dev/null 2>/dev/null || true; } | tr -d '\r')
    if ! grep -qx pong <<<"$answer"; then
        NM_LOAD=""
        echo "!! the phone does not reach this computer's test server at $HOST:$PORT (its firewall, opened for 8790 and 8791?): the load and after-load points are left out" >&2
    fi
    if [ -n "$signed" ]; then apk=$signed; else
        [ -f "$unsigned" ] || { echo "no release APK at $unsigned" >&2; return 1; }
        apk="$NM_WORK/advanced.apk"
        nm_sign_throwaway "$unsigned" "$apk"
    fi
    built=${signed:-$unsigned}
    run=${NETWORK_MEMORY_OUT:-$ROOT/build/network-memory/$(date -u +%Y%m%dT%H%M%SZ)-$(adb shell getprop ro.product.model </dev/null | tr -d '\r' | tr -c 'A-Za-z0-9\n' '-')}
    echo "== the network part's memory on $(adb shell getprop ro.product.model </dev/null | tr -d '\r'), Android $(adb shell getprop ro.build.version.release </dev/null | tr -d '\r'): $NM_CYCLES cycles"
    nm_setup "$apk" || return 1
    nm_begin "$run" "$built"
    nm_measure || return 1
    nm_finish report || status=$?
    cat "$NM_OUT/report.md"
    [ -z "$NM_PHONE" ] || echo "  on a phone the verdicts are reported, not gated: the budget and the baseline are the emulator's"
    return "$status"
}

# --compare: A (the unsigned release, signed here) and B (the signed release) in turn, A B B A; screen-open bursts are
# not run again here, but left out of the gate at `open` (scripts/network-memory.py compare).
nm_compare() {
    local unsigned=$1 signed=$2 base block apk dir from status=0 began=$SECONDS
    is_emulator </dev/null || { echo "--compare runs on an emulator only: it installs and uninstalls Advanced" >&2; return 2; }
    [ -f "$unsigned" ] && [ -f "$signed" ] || { echo "no APK at $unsigned or $signed" >&2; return 1; }
    HOST=10.0.2.2
    adb shell svc power stayon true </dev/null
    # shellcheck source=scripts/host-ports.sh
    . "$ROOT/scripts/host-ports.sh"
    NM_WORK=$(mktemp -d)
    SERVER=""
    trap 'adb uninstall "$NM_PKG" >/dev/null 2>&1 </dev/null || true; [ -z "$SERVER" ] || kill "$SERVER" 2>/dev/null || true; rm -rf "$NM_WORK"' EXIT
    host_server || return 1
    nm_sign_throwaway "$unsigned" "$NM_WORK/unsigned.apk"
    base=${NETWORK_MEMORY_OUT:-$ROOT/build/network-memory/$(date -u +%Y%m%dT%H%M%SZ)-compare}
    echo "== the signed release's memory against the same commit's unsigned release, A B B A, $NM_BLOCK_CYCLES cycles each"
    for block in A B B A; do
        if [ "$block" = A ]; then apk="$NM_WORK/unsigned.apk" dir="$base/unsigned"; else apk=$signed dir="$base/signed"; fi
        echo "  block $block: $(basename "$apk")"
        nm_setup "$apk" || return 1
        if [ "$block" = A ]; then nm_begin "$dir" "$unsigned"; else nm_begin "$dir" "$signed"; fi
        from=$(awk -F'\t' 'BEGIN { m = 0 } $1 > m { m = $1 } END { print m + 1 }' "$dir/cycles.tsv")
        nm_cycles "$from" $((from + NM_BLOCK_CYCLES - 1)) || return 1
    done
    for dir in "$base/unsigned" "$base/signed"; do
        NM_OUT=$dir
        python3 -I "$ROOT/scripts/network-memory.py" report "$dir" >"$dir/report.md"
    done
    python3 -I "$ROOT/scripts/network-memory.py" compare "$base/unsigned" "$base/signed" >"$base/verdicts.txt" || status=$?
    sed 's/^/  /' "$base/verdicts.txt"
    if [ "$status" != 0 ]; then
        if grep -q '^FAIL' "$base/verdicts.txt"; then
            echo "the signed release's memory is higher than the unsigned's (${base#"$ROOT/"}/; RELEASE.md step 7 says what to do)" >&2
        else
            echo "the signed and unsigned releases' memory could not be compared (above)" >&2
        fi
        return 1
    fi
    echo "ok: the signed release's memory is the unsigned release's, by the relative gate, in $(((SECONDS - began) / 60)) min (${base#"$ROOT/"}/)"
}

# The self-test of the two waits' loops, adb, sleep and the screen's steps stubbed. At `open`: made-up dumps of the network
# process's Java heap whose held pages (Private Dirty less Heap Size, Heap Size 12 MB) follow a list in KB, one a look; "x"
# is a dump with no Java heap's row. Before `alone` and `after`: names asked at the seconds of a list, from the first close
# on, each keeping two of the resolver's threads for 60 s, as its pool does.
nm_self_test() {
    local failed=0 out
    # A clock of the test's own: unset, SECONDS is an ordinary variable that the stubbed sleep alone moves. The shell's
    # own went on beside it, and a runner slow by a second read "at 6 s" for 5 (CI run 51913199221).
    unset SECONDS
    SECONDS=0
    NM_OUT=$(mktemp -d)
    mkdir -p "$NM_OUT/dumps"
    NM_HELD_FILE="$NM_OUT/held.list"
    adb() {
        local held
        case "$*" in
            *pidof*) echo 4242 ;;
            *meminfo*)
                held=$(head -1 "$NM_HELD_FILE")
                sed -i 1d "$NM_HELD_FILE"
                if [ "$held" = x ]; then echo "Applications Memory Usage (in Kilobytes):"; return 0; fi
                printf '%s\n' "** MEMINFO in pid 4242 [$NM_PKG:network] **" \
                    "                   Pss  Private  Private  SwapPss      Rss     Heap     Heap     Heap" \
                    "                 Total    Dirty    Clean    Dirty    Total     Size    Alloc     Free" \
                    "                ------   ------   ------   ------   ------   ------   ------   ------" \
                    "  Dalvik Heap $((12288 + held)) $((12288 + held))        0       20     6000    12288     6000     6288" \
                    "         .LOS     9700     9700        0        0     9700"
                ;;
            *task*)
                [ "$NM_ASKED" != x ] || return 0
                printf '%s\n' network-engine network-dns-tim network-dns-pro
                for held in $NM_ASKED; do
                    [ "$SECONDS" -lt "$held" ] || [ "$SECONDS" -ge $((held + 60)) ] || printf '%s\n' network-dns network-dns
                done
                ;;
        esac
    }
    sleep() { SECONDS=$((SECONDS + $1)); }
    # $1 the case, $2 the held list, $3 what the run's output must say (a grep pattern), $4 the decision of the last
    # look, $5 the looks; NM_PHONE, NM_OPEN_HEAP_WAIT_S and NM_TRY_STATUS (the loop's status, 0) set for the call.
    nm_try() {
        local want_status=${NM_TRY_STATUS:-0} status=0
        tr ' ' '\n' <<<"$2" >"$NM_HELD_FILE"
        rm -f "$NM_OUT/open-heap.tsv"
        SECONDS=0
        out=$(nm_open_settle 1 -5 2>&1) || status=$?
        if [ "$status" != "$want_status" ] || ! grep -q -- "$3" <<<"$out" ||
            [ "$(awk -F'\t' 'END { print $4 }' "$NM_OUT/open-heap.tsv")" != "$4" ] ||
            [ "$(grep -c . "$NM_OUT/open-heap.tsv")" != "$5" ]; then
            echo "network-memory.sh self-test: $1: status $status, said: $out; open-heap.tsv:" >&2
            sed 's/^/    /' "$NM_OUT/open-heap.tsv" >&2
            failed=1
        fi
    }
    NM_PHONE=""
    nm_try "settled at once" "-7000" "^$" settled 1
    nm_try "given back after one look" "23900 -7000" "waited [0-9]* s .* 23.3 MB held beyond its size at 5 s" settled 2
    nm_try "a heap that holds 13 MB steady" "13000 12950 12900" "12.7 MB .* at 5 s and 12.6 MB at [0-9]* s" steady 3
    NM_OPEN_HEAP_WAIT_S=13 nm_try "still falling until the bound" "40000 38000 36000 34000 32000 30000" \
        "still held 31.2 MB beyond its size [0-9]* s .* the wait's bound" bound 5
    NM_TRY_STATUS=1 nm_try "no Java heap's row on an emulator fails" "x" "has no Java heap's row" none 1
    NM_PHONE=1 nm_try "no Java heap's row on a phone goes on" "x" "gives no Java heap's row" none 1
    tap_id() { NM_OPENED=$((NM_OPENED + 1)); SECONDS=$((SECONDS + 4)); }
    screen_has() { :; }
    nm_front_is() { :; }
    # $1 the case, $2 the seconds at which names are asked, $3 what the run's output must say ("" for nothing), $4 the last
    # decision, $5 when the read comes (seconds from the first close), $6 how many times the screen was opened again.
    nm_try_quiet() {
        local want_status=${NM_TRY_STATUS:-0} status=0
        NM_ASKED=$2 NM_OPENED=0
        rm -f "$NM_OUT/quiet.tsv"
        SECONDS=0 NM_CLOSED=0
        nm_settled 1 after >"$NM_OUT/said" 2>&1 || status=$?
        if [ "$status" != "$want_status" ] || ! grep -q -- "${3:-^\$}" <<<"$(cat "$NM_OUT/said")" || [ "$NM_OPENED" != "$6" ] ||
            [ "$SECONDS" != "$5" ] ||
            [ "$(awk -F'\t' 'END { print $7 }' "$NM_OUT/quiet.tsv")" != "$4" ]; then
            echo "network-memory.sh self-test: $1: status $status at $SECONDS s, opened again $NM_OPENED times, said: $(cat "$NM_OUT/said"); quiet.tsv:" >&2
            sed 's/^/    /' "$NM_OUT/quiet.tsv" >&2
            failed=1
        fi
    }
    : >"$NM_OUT/said"
    nm_try_quiet "no name asked: read at 60 s" "" "" quiet 60 0
    nm_try_quiet "a name before the app gave its pages back: read once its threads end" "3" "read 63 s after the screen closed" quiet 63 0
    nm_try_quiet "a name after it: the screen opened and closed again, read 60 s later" "40" "2 of the resolver's threads 65 s after" quiet 129 1
    nm_try_quiet "one more name in the second wait" "40 100" "opened and closed again" quiet 198 2
    nm_try_quiet "names all along: read as it is after three times" "$(seq -s ' ' 1 20 400)" "after 3 more times .* read as it is" bound 272 3
    NM_TRY_STATUS=1 nm_try_quiet "no thread read on an emulator fails" x "the wait cannot look" none 60 0
    NM_PHONE=1 nm_try_quiet "no thread read on a phone goes on" x "no thread of the network process could be read" none 60 0
    NM_PHONE=1 nm_try_quiet "on a phone the screen is not opened again" "40" "read as it is" bound 65 0
    # What the wait takes from the app's code: the resolver's threads by their name, in a cached pool (60 s after their last
    # work, Executors.newCachedThreadPool), warmed as the tunnel starts; and the give-back 5 s after the screens closed.
    local code="$ROOT/android/network/src/main/java/org/visadahyu/datapavan/network"
    grep -q 'val work = Executors.newCachedThreadPool { task -> Thread(task, "network-dns")' "$code/dns/Exchanger.kt" &&
        grep -q 'const val AFTER_MS = 5_000L' "$code/FreedPages.kt" ||
        { echo "network-memory.sh self-test: the resolver's pool (Exchanger.kt) or the give-back's time (FreedPages.kt) changed: the wait before alone and after counts on them (network-memory.py, RESOLVER_THREAD)" >&2; failed=1; }
    rm -rf "$NM_OUT"
    unset -f adb sleep tap_id screen_has nm_front_is
    [ "$failed" = 0 ] || { echo "network-memory.sh: self-test FAILED" >&2; return 1; }
    echo "network-memory.sh: self-test passed"
}

if [ "${BASH_SOURCE[0]}" = "$0" ]; then
    case ${1:-} in
        --self-test) nm_self_test ;;
        *) nm_main "$@" ;;
    esac
fi
