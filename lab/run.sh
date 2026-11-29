#!/usr/bin/env bash
# Runs one behaviour of the lab's probe of Android's platform gaps (ADR 0048) on a fresh emulator, and
# writes its raw output and the row it gives. One command per row:
#
#   lab/run.sh <behaviour> <api> [--trials N] [--boots N] [--observer WHO] [--parts LIST] [--cores LIST] [--out DIR] [--purpose WHY]
#
#   behaviour  vpn-seen, appops-closed, proc-net, loopback, indicators, carried-by-system, short-lived
#              or webview (ADR 0048, decision 2)
#   api        29, 30, 31, 34, 35, 36 or 37: the system image of that version named below. An image that is
#              not installed is named and the run stops: this script downloads nothing.
#   --trials   trials of a timing behaviour in each boot (short-lived, the resolver's and the cache's parts of
#              carried-by-system); 20 by default, and at least 100 over each observer's boots; the cache tries each
#              cell 8 % more, in whole blocks of 6
#   --boots    boots of the run, each a fresh emulator (M1's pre-registration, "Boots"): by default 5 of each
#              observer for a timing behaviour and 2 of each for a one-trial one; at least 2 of each observer
#   --observer advanced, reference or both: the VPN that observes each boot. "both" (the default where the reference
#              observer serves the behaviour: short-lived, loopback, the resolver's and the cache's parts) alternates
#              them by boot, Advanced first; Android allows one VPN at a time
#   --parts    carried-by-system only: some of its parts, comma-separated: download, tab, push, resolver, cache
#              (default all but cache; push is not run, and its row says why)
#   --cores    the host's threads the emulator is pinned to with taskset (default 16-23)
#   --out      where the raw output goes, under build/ (default build/gaps-out/<date>-<behaviour>-api<api>), one
#              directory boot-<i> for each boot
#   --purpose  m1 (the default), third (a timing row's third run) or smoke (a test of the tools: never promoted,
#              the quiet gate only recorded, fewer trials and boots allowed)
#
# For each boot it creates an AVD of its own (under build/gaps-avd, apart from any other), boots it with -no-snapshot
# -wipe-data -tcpdump, installs the probe, the fixture and the boot's observer (Advanced's debug build, or the lab's
# reference observer, lab/gaps-observer) where the behaviour needs them, runs the steps, records the image's
# identity, what else ran on the machine, and the capture's SHA-256, then stops the emulator and deletes the AVD,
# also when a step fails. Each boot is this script again, as a child that the run starts (GAPS_BOOT set). Every adb command names the
# emulator's serial: a phone plugged into the machine is never touched.
#
# The machine's rule (ADR 0048, decision 7): no set number of emulators at once (lifted by the maintainer on
# 2026-11-24), together on all of the machine's threads but four, with at least 14 GB of memory left free; a timing
# behaviour runs alone. The script refuses to start otherwise. A timing behaviour also waits for a quiet computer
# and checks it around every timing phase (the quiet gate of docs/platform-gaps/M1-PREREGISTRATION.md).
#
# The rows, made from all the boots (GapsRows), are printed and written to <out>/rows.csv. The run stays under build/ until lab/promote.sh copies it
# into docs/platform-gaps/runs/ after its checks, and its rows reach docs/platform-gaps/results.csv only once
# someone has checked them under ADR 0048, decision 4: a result that differs from its public source, or a
# behaviour no public source states, is a possible new finding, and stays out of the repository. When the rows'
# tool finds a pre-registered trigger, the run moves to build/gaps-hold/, and so does its ledger line. Every
# attempt, a refusal included, is a line of docs/platform-gaps/ledger.csv.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
ADB="$SDK/platform-tools/adb"
EMULATOR="$SDK/emulator/emulator"
AVDMANAGER="$SDK/cmdline-tools/latest/bin/avdmanager"
NETWORK_APK="${NETWORK_APK:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
ADVANCED=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
NETWORK_SERVICE=$ADVANCED/org.visadahyu.datapavan.network.NetworkVpnService
PROBE=org.visadahyu.lab.gapsprobe
PEER=org.visadahyu.lab.gapsprobe.peer
FIXTURE=org.visadahyu.lab.gapsfixture
RAM_MB=4096

usage() {
    sed -n '5,26p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2
    exit 2
}

[ $# -ge 2 ] || usage
BEHAVIOUR=$1
API=$2
shift 2
TRIALS=""
BOOTS=""
OBSERVER_PLAN=""
PARTS=download,tab,push,resolver
CORES=16-23
OUT=""
PURPOSE=m1
while [ $# -gt 0 ]; do
    case $1 in
        --trials) TRIALS=$2; shift 2 ;;
        --boots) BOOTS=$2; shift 2 ;;
        --observer) OBSERVER_PLAN=$2; shift 2 ;;
        --parts) PARTS=$2; shift 2 ;;
        --cores) CORES=$2; shift 2 ;;
        --out) OUT=$2; shift 2 ;;
        --purpose) PURPOSE=$2; shift 2 ;;
        *) usage ;;
    esac
done
case $BEHAVIOUR in
    vpn-seen | appops-closed | proc-net | loopback | indicators | carried-by-system | short-lived | webview) ;;
    *) usage ;;
esac
case $PURPOSE in m1 | third | smoke) ;; *) usage ;; esac
case $BEHAVIOUR:$PARTS in
    short-lived:* | carried-by-system:*resolver* | carried-by-system:*cache*) TIMING=yes ;;
    *) TIMING=no ;;
esac
TRIALS=${TRIALS:-$([ "$TIMING" = yes ] && echo 20 || echo 1)}
case $TRIALS in '' | *[!0-9]*) usage ;; esac
# The behaviours the reference observer serves without changing what they measure (M1's pre-registration, "The
# reference observer"): those whose measure is the owner at a flow's first packet, a lookup that the observer can
# answer itself, or traffic that never reaches any tunnel. The others need a connection carried to its end.
REFERENCE_SERVES=no
case $BEHAVIOUR in
    short-lived | loopback) REFERENCE_SERVES=yes ;;
    carried-by-system) [ -n "$(tr ',' '\n' <<<"$PARTS" | grep -vxE 'resolver|cache')" ] || REFERENCE_SERVES=yes ;;
esac
case $BEHAVIOUR in vpn-seen | loopback | carried-by-system | short-lived | webview) OBSERVED=yes ;; *) OBSERVED=no ;; esac
# A behaviour that runs no VPN has no observer: its boots are "none".
[ "$OBSERVED" = yes ] || OBSERVER_PLAN=${OBSERVER_PLAN:-none}
OBSERVER_PLAN=${OBSERVER_PLAN:-$([ "$REFERENCE_SERVES" = yes ] && echo both || echo advanced)}
case $OBSERVED:$OBSERVER_PLAN in
    no:none | yes:advanced) ;;
    no:*) echo "$BEHAVIOUR runs no VPN, so it has no observer" >&2; exit 2 ;;
    yes:reference | yes:both)
        [ "$REFERENCE_SERVES" = yes ] || { echo "the reference observer does not serve $BEHAVIOUR$([ "$BEHAVIOUR" != carried-by-system ] || echo " --parts $PARTS"): it forwards nothing (M1's pre-registration)" >&2; exit 2; } ;;
    *) usage ;;
esac
# The boots: by default 5 of each observer for a timing behaviour and 2 for a one-trial one, alternating by boot,
# Advanced first.
per=$([ "$TIMING" = yes ] && echo 5 || echo 2)
BOOTS=${BOOTS:-$([ "$OBSERVER_PLAN" = both ] && echo $((2 * per)) || echo "$per")}
case $BOOTS in '' | *[!0-9]* | 0) usage ;; esac
OBSERVERS=""
for i in $(seq 1 "$BOOTS"); do
    case $OBSERVER_PLAN in
        both) who=$([ $((i % 2)) -eq 1 ] && echo advanced || echo reference) ;;
        *) who=$OBSERVER_PLAN ;;
    esac
    OBSERVERS="${OBSERVERS:+$OBSERVERS,}$who"
done
# The fewest boots of any observer in the plan.
fewest=$(tr ',' '\n' <<<"$OBSERVERS" | sort | uniq -c | awk 'NR == 1 || $1 < m {m = $1} END {print m}')
if [ -z "${GAPS_BOOT:-}" ]; then
    # A smoke run tests the tools with few trials and boots; its rows are never promoted.
    if [ "$PURPOSE" = smoke ]; then
        [ "$TIMING" = no ] || [ "$TRIALS" -ge 6 ] || { echo "a smoke run needs at least 6 trials in each boot" >&2; exit 2; }
    else
        [ "$fewest" -ge 2 ] || { echo "a row needs at least 2 boots of each observer (M1's pre-registration)" >&2; exit 2; }
        [ "$TIMING" = no ] || [ $((TRIALS * fewest)) -ge 100 ] ||
            { echo "a timing behaviour needs at least 100 trials over each observer's boots (ADR 0048, decision 2)" >&2; exit 2; }
    fi
fi
# The cache's cells in each boot: the trials asked plus 8 %, in whole blocks of 6 (one network each for the kind
# "answer"), so that a rate can rest on the trials asked when a few are excluded (M1's pre-registration).
CACHE_TRIALS=$((((TRIALS * 108 + 99) / 100 + 5) / 6 * 6))
[ "$PURPOSE" != smoke ] || CACHE_TRIALS=$(((TRIALS + 5) / 6 * 6))
# The stock emulator images: Google APIs, x86_64. Android 17's image is the one with Google Play and 16 KB
# pages, the only one of that version on this machine.
case $API in
    29) IMAGE="system-images;android-29;google_apis;x86_64"; ANDROID=10 ;;
    30) IMAGE="system-images;android-30;google_apis;x86_64"; ANDROID=11 ;;
    31) IMAGE="system-images;android-31;google_apis;x86_64"; ANDROID=12 ;;
    34) IMAGE="system-images;android-34;google_apis;x86_64"; ANDROID=14 ;;
    35) IMAGE="system-images;android-35;google_apis;x86_64"; ANDROID=15 ;;
    36) IMAGE="system-images;android-36;google_apis;x86_64"; ANDROID=16 ;;
    37) IMAGE="system-images;android-37.0;google_apis_playstore_ps16k;x86_64"; ANDROID=17 ;;
    *) usage ;;
esac
DATE=$(date -u +%Y-%m-%dT%H:%M:%SZ)
NAME="$(date -u +%Y%m%dT%H%M%SZ)-$BEHAVIOUR-api$API"
[ "$BEHAVIOUR" != carried-by-system ] || NAME="$NAME-${PARTS//,/-}"
# Every run writes under build/, never into the published runs: lab/promote.sh copies a run there after its checks.
OUT=${OUT:-$ROOT/build/gaps-out/$NAME}
case $(realpath -m "$OUT")/ in
    "$ROOT"/build/*) ;;
    *) echo "--out must be under $ROOT/build: a run reaches docs/platform-gaps/runs only through lab/promote.sh" >&2; exit 2 ;;
esac
# A boot of a run of several is this script again, a child: GAPS_BOOT ("<i>/<n>"), GAPS_OBSERVER, GAPS_ATTEMPT (the
# run's name), GAPS_APKS (the lab's apps, built once for all the boots), GAPS_KEEP and GAPS_STATUS (where it says how it
# ended, for the run's ledger line) come from the run.
CHILD=${GAPS_BOOT:+yes}
ATTEMPT=${GAPS_ATTEMPT:-$(basename "$OUT")}
OBSERVER=${GAPS_OBSERVER:-advanced}
case $OBSERVER in advanced | reference | none) ;; *) usage ;; esac
# The boot's observer: Advanced's VPN, or the lab's reference observer, whose tunnel routes only the lab's own
# addresses, or every address for loopback (M1's pre-registration, "The reference observer").
OBSERVER_PKG=org.visadahyu.lab.gapsobserver
ROUTES=$([ "$BEHAVIOUR" = loopback ] && echo all || echo lab)
# Every app for the resolver's and the cache's lookups, which may leave under a UID of the system: Android names an
# owner only inside the VPN's own range, and Advanced's tunnel takes every app; the lab's apps otherwise.
APPS=$([ "$BEHAVIOUR" = carried-by-system ] && echo every || echo lab)
if [ "$OBSERVER" = reference ]; then
    NET_PKG=$OBSERVER_PKG
    NET_APK=${GAPS_APKS:-}/gaps-observer.apk
    NET_SCREEN=org.visadahyu.lab.gapsobserver.GapsObserver
    NETWORK_SERVICE=$OBSERVER_PKG/org.visadahyu.lab.gapsobserver.ObserverService
else
    NET_PKG=$ADVANCED
    NET_APK=$NETWORK_APK
    NET_SCREEN=$NETWORK_SCREEN
fi
if [ -n "$CHILD" ]; then
    USES_ADVANCED=$([ "$OBSERVER" = advanced ] && [ "$OBSERVED" = yes ] && echo yes || echo no)
else
    USES_ADVANCED=$([ "$OBSERVED" = yes ] && grep -q advanced <<<"$OBSERVERS" && echo yes || echo no)
fi

# The ledger (docs/platform-gaps/ledger.csv): one line for every event of every attempt, refusals included; the
# line of a run held under ADR 0048, decision 4 goes to build/gaps-hold/ledger.csv instead (M1's pre-registration).
LEDGER="$ROOT/docs/platform-gaps/ledger.csv"
LEDGER_EVENT=""
LEDGER_DETAIL=""
STAGE=start
NETWORK_SHA=-
ledger() {
    local file=${3:-$LEDGER} detail
    detail=$(printf '%s' "$2" | tr ',"\n' ';  ' | cut -c1-200)
    mkdir -p "$ROOT/build" "$(dirname "$file")"
    (
        flock 8
        [ -s "$file" ] || echo "when,attempt,behaviour,api,parts,purpose,network_apk_sha256,event,detail" >"$file"
        echo "$(date -u +%Y-%m-%dT%H:%M:%SZ),$ATTEMPT,$BEHAVIOUR,$API,$([ "$BEHAVIOUR" = carried-by-system ] && echo "${PARTS//,/+}" || echo -),$PURPOSE,$NETWORK_SHA,$1,${detail:--}" >>"$file"
    ) 8>"$ROOT/build/gaps-ledger.lock"
}
# Refuses before the run starts, with the reason in the ledger.
refuse() {
    LEDGER_EVENT=refused
    LEDGER_DETAIL=$1
    echo "$1" >&2
    exit 2
}
# Set once the run's emulator may exist: the cleanup below stops it.
CLEANUP=""
on_exit() {
    local status=$?
    [ -z "$CLEANUP" ] || cleanup
    if [ -n "$CHILD" ]; then
        # A boot: the run writes the ledger's line, from what the boot says here.
        printf '%s\n%s\n' "${LEDGER_EVENT:-$([ "$status" -eq 0 ] && echo done || echo failed)}" \
            "${LEDGER_DETAIL:-exit $status at $STAGE}" >"$GAPS_STATUS"
        return
    fi
    case $status:$LEDGER_EVENT in
        *:refused | *:quiet-no) ledger "$LEDGER_EVENT" "$LEDGER_DETAIL" ;;
        0:*) ledger done "${LEDGER_DETAIL:-rows in build}" ;;
        3:*) ledger held "decision 4: see the run in build/gaps-hold" "$ROOT/build/gaps-hold/ledger.csv" ;;
        *) ledger failed "exit $status at $STAGE" ;;
    esac
}
trap on_exit EXIT

IMAGE_DIR="$SDK/${IMAGE//;//}"
[ -f "$IMAGE_DIR/source.properties" ] || refuse "$IMAGE is not installed. It needs the maintainer's word: sdkmanager \"$IMAGE\""
case $USES_ADVANCED in
    yes)
        [ -f "$NETWORK_APK" ] || refuse "no debug build of Advanced at $NETWORK_APK; build it with lab/build-advanced.sh"
        # The build of Advanced that observes this run, and what it was built from (lab/build-advanced.sh's record).
        NETWORK_SHA=$(sha256sum "$NETWORK_APK" | cut -d' ' -f1)
        NETWORK_FROM=unrecorded
        if [ -f "$NETWORK_APK.built-from" ]; then
            if [ "$(sed -n 's/^apk_sha256 //p' "$NETWORK_APK.built-from")" = "$NETWORK_SHA" ]; then
                NETWORK_FROM=$(sed -n 's/^commit //p' "$NETWORK_APK.built-from")
                [ "$(sed -n 's/^dirty //p' "$NETWORK_APK.built-from")" = no ] || NETWORK_FROM="$NETWORK_FROM-dirty"
            else
                NETWORK_FROM=record-does-not-match
            fi
        fi ;;
esac
# The capture and the emulator's own log stay on this machine, under build/: the capture holds the emulator's
# own traffic to Google's services too, and the log this machine's paths. The capture's SHA-256 is recorded.
KEEP=${GAPS_KEEP:-$ROOT/build/gaps-runs/$ATTEMPT}

# The run: its boots, one after the other, each a child of this script on a fresh emulator, then the rows of them all
# (GapsRows). The lab's apps are built once, so that every boot installs the same APKs.
if [ -z "$CHILD" ]; then
    [ ! -e "$OUT" ] || refuse "$OUT exists already: a run writes into a directory of its own"
    mkdir -p "$OUT" "$KEEP/apks"
    OUT=$(cd "$OUT" && pwd)
    STAGE=build
    (
        flock 9
        cp "$("$ROOT/lab/gaps-probe/build.sh" | tail -1)" "$KEEP/apks/gaps-probe.apk"
        cp "$("$ROOT/lab/gaps-probe/build.sh" --peer | tail -1)" "$KEEP/apks/gaps-probe-peer.apk"
        cp "$("$ROOT/lab/gaps-fixture/build.sh" | tail -1)" "$KEEP/apks/gaps-fixture.apk"
        cp "$("$ROOT/lab/gaps-observer/build.sh" | tail -1)" "$KEEP/apks/gaps-observer.apk"
    ) 9>"$ROOT/build/gaps-build.lock"
    {
        echo "behaviour $BEHAVIOUR"
        echo "android $ANDROID"
        echo "api $API"
        echo "date $DATE"
        commit=$(git -C "$ROOT" rev-parse --short=12 HEAD)
        [ -z "$(git -C "$ROOT" status --porcelain -- lab)" ] || commit="$commit-dirty"
        echo "probe_commit $commit"
        echo "purpose $PURPOSE"
        echo "trials $([ "$TIMING" = yes ] && echo "$TRIALS" || echo 1)"
        echo "boots $BOOTS"
        echo "observers $OBSERVERS"
        [ "$BEHAVIOUR" != carried-by-system ] || echo "parts $PARTS"
        case ,$PARTS, in *,cache,*) [ "$BEHAVIOUR" != carried-by-system ] || echo "cache_trials $CACHE_TRIALS" ;; esac
        if [ "$NETWORK_SHA" != - ]; then
            echo "network_apk_sha256 $NETWORK_SHA"
            echo "network_built_from $NETWORK_FROM"
        fi
        ! grep -q reference <<<"$OBSERVERS" || echo "observer_apk_sha256 $(sha256sum "$KEEP/apks/gaps-observer.apk" | cut -d' ' -f1)"
        echo "run runs/$(basename "$OUT")"
    } >"$OUT/run.txt"
    i=0
    for who in ${OBSERVERS//,/ }; do
        i=$((i + 1))
        STAGE="boot $i of $BOOTS ($who)"
        echo "== boot $i of $BOOTS, observed by $([ "$who" = advanced ] && echo Advanced || echo "the reference observer")"
        status=0
        args=("$BEHAVIOUR" "$API" --trials "$TRIALS" --parts "$PARTS" --cores "$CORES" --purpose "$PURPOSE" --out "$OUT/boot-$i")
        GAPS_BOOT="$i/$BOOTS" GAPS_OBSERVER=$who GAPS_ATTEMPT=$ATTEMPT GAPS_APKS="$KEEP/apks" GAPS_KEEP="$KEEP/boot-$i" \
            GAPS_STATUS="$OUT/boot-$i.status" "${BASH_SOURCE[0]}" "${args[@]}" || status=$?
        if [ "$status" -eq 3 ]; then
            # A pre-registered trigger in a boot: the stop rule holds the whole run (ADR 0048, decision 4, route 2).
            mkdir -p "$ROOT/build/gaps-hold"
            mv "$OUT" "$ROOT/build/gaps-hold/$ATTEMPT"
            echo "== stopped: a pre-registered trigger held in boot $i; the run is in build/gaps-hold/$ATTEMPT, with no row (ADR 0048, decision 4)" >&2
            exit 3
        fi
        if [ "$status" -ne 0 ]; then
            event=$(sed -n 1p "$OUT/boot-$i.status" 2>/dev/null || true)
            detail=$(sed -n 2p "$OUT/boot-$i.status" 2>/dev/null || true)
            case $event in
                refused | quiet-no) LEDGER_EVENT=$event; LEDGER_DETAIL="boot $i of $BOOTS ($who): $detail" ;;
                *) STAGE="boot $i of $BOOTS ($who): ${detail:-exit $status}" ;;
            esac
            exit "$status"
        fi
        rm -f "$OUT/boot-$i.status"
    done
    STAGE=rows
    rows_status=0
    (
        flock 9
        "$ROOT/lab/gaps-tools/build.sh" >/dev/null
        java -cp "$ROOT/build/gaps-tools/classes" org.visadahyu.lab.gapstools.GapsRows row "$OUT" >"$OUT/rows.csv"
    ) 9>"$ROOT/build/gaps-build.lock" || rows_status=$?
    if [ "$rows_status" -eq 3 ]; then
        rm -f "$OUT/rows.csv"
        mkdir -p "$ROOT/build/gaps-hold"
        mv "$OUT" "$ROOT/build/gaps-hold/$ATTEMPT"
        echo "== stopped: a pre-registered trigger held; the run is in build/gaps-hold/$ATTEMPT, with no row (ADR 0048, decision 4)" >&2
        exit 3
    fi
    [ "$rows_status" -eq 0 ] || exit "$rows_status"
    cat "$OUT/rows.csv"
    echo "== done: $OUT, $BOOTS boots (the captures and the emulators' logs: $KEEP); every emulator is stopped and its AVD deleted"
    echo "   promote it after reading its rows: lab/promote.sh $OUT"
    exit 0
fi

# The machine's rule, before anything starts.
threads_in() {
    python3 -I -c 'import sys
n = 0
for part in sys.argv[1].split(","):
    a, _, b = part.partition("-")
    n += int(b or a) - int(a) + 1
print(n)' "$1"
}
others=$(pgrep -f '^[^ ]*qemu-system' || true)
threads=$(threads_in "$CORES")
used=0
for pid in $others; do
    list=$(sed -n 's/^Cpus_allowed_list:\s*//p' "/proc/$pid/status" 2>/dev/null || true)
    [ -z "$list" ] || used=$((used + $(threads_in "$list")))
done
running=$(wc -w <<<"$others")
free_mb=$(awk '/MemAvailable/ {print int($2 / 1024)}' /proc/meminfo)
# All of the machine's online threads but four, as scripts/emulator-shards.sh counts them, not those this script may
# run on.
allowed=$(($(getconf _NPROCESSORS_ONLN) - 4))
[ $((used + threads)) -le "$allowed" ] || refuse "the emulators would use $((used + threads)) of the machine's threads; at most $allowed, all but four"
[ $((free_mb - RAM_MB)) -ge 14336 ] || refuse "only $free_mb MB of memory available; 14 GB must stay free beside the emulator's $RAM_MB MB"
[ "$TIMING" = no ] || [ "$running" -eq 0 ] || refuse "a timing behaviour runs alone, and $running emulator(s) run"
case $BEHAVIOUR in
    carried-by-system | short-lived | webview)
        ! grep -qE "[:.](8792|8793)\s" <<<"$(ss -ltn)" && ! grep -qE "[:.]8796\s" <<<"$(ss -lun)" ||
            refuse "the lab's server's ports (8792, 8793, 8796) are in use: another run uses them" ;;
esac

# The quiet gate of a timing run (M1's pre-registration): the one-minute load at most 2.0 before boot, and the
# processes other than the run's own at most 100 % of one thread, in two samples in a row. The run's own: the
# emulator and its children, this script and all it started (adb's calls, the lab's server, logcat), and the adb
# server. A sample is the CPU those others used over one second, read from /proc.
QUIET=yes
EMU_PID=""
quiet_sample() {
    python3 -I - "$$" "${EMU_PID:-0}" $(pgrep -f '^[^ ]*adb .*fork-server' || true) <<'PY'
import os, sys, time
roots = {int(a) for a in sys.argv[1:] if a.isdigit() and int(a) > 0}
def read():
    out = {}
    for name in os.listdir("/proc"):
        if not name.isdigit():
            continue
        try:
            with open(f"/proc/{name}/stat") as f:
                text = f.read()
        except OSError:
            continue
        rest = text[text.rindex(")") + 2:].split()
        out[int(name)] = (int(rest[1]), int(rest[11]) + int(rest[12]))
    return out
before = read()
time.sleep(1)
after = read()
parents = {pid: value[0] for pid, value in after.items()}
def ours(pid):
    seen = set()
    while pid > 1 and pid not in seen:
        if pid in roots:
            return True
        seen.add(pid)
        pid = parents.get(pid, 0)
    return False
ticks = os.sysconf("SC_CLK_TCK")
other = sum(after[p][1] - before[p][1] for p in after if p in before and not ours(p))
print(f"load={open('/proc/loadavg').read().split()[0]} other={round(other * 100 / ticks)}%")
PY
}
# True when the sample $1 is within the thresholds; the load counts only when $2 is "load".
quiet_within() {
    awk -v sample="$1" -v with="$2" 'BEGIN {
        split(sample, f, /[ =%]+/); load = f[2] + 0; other = f[4] + 0
        exit !((with != "load" || load <= 2.0) && other <= 100) }'
}
QUIET_BEFORE=-
if [ "$TIMING" = yes ]; then
    deadline=$((SECONDS + 1200))
    while :; do
        sample=$(quiet_sample)
        if quiet_within "$sample" load; then
            sleep 5
            second=$(quiet_sample)
            if quiet_within "$second" load; then QUIET_BEFORE="$sample then $second"; break; fi
            sample="$sample then $second"
        fi
        if [ "$PURPOSE" = smoke ]; then QUIET_BEFORE="$sample (smoke: recorded only)"; QUIET=no; break; fi
        [ "$SECONDS" -lt "$deadline" ] || refuse "the computer was not quiet for 20 minutes (quiet gate): $sample"
        echo "not quiet yet ($sample): the next sample in 60 s" >&2
        sleep 60
    done
fi
mkdir -p "$OUT" "$KEEP"
OUT=$(cd "$OUT" && pwd)
STAGE=boot

# Whether this run's emulator is the only one: checked at the start, after boot, around each timing step and
# at the end, and recorded for every run; a timing run that is not alone stops (ADR 0048, decision 7).
ALONE=$([ "$running" -eq 0 ] && echo yes || echo no)
check_alone() {
    local others
    others=$(pgrep -af '^[^ ]*qemu-system' | grep -vc -- "-avd $AVD " || true)
    [ "${others:-0}" -eq 0 ] && return 0
    ALONE=no
    [ "$TIMING" = no ] || { echo "another emulator runs ($1), and a timing run must run alone: run it again" >&2; exit 1; }
}
# The quiet gate around a timing phase ($1 names it): a sample, and a second one five seconds later when the first
# is above the threshold; two above in a row make the run "quiet no", and it stops (a smoke run only records it).
quiet_check() {
    [ "$TIMING" = yes ] || return 0
    local sample second
    sample=$(quiet_sample)
    if ! quiet_within "$sample" other; then
        sleep 5
        second=$(quiet_sample)
        sample="$sample then $second"
        if ! quiet_within "$second" other; then
            echo "quiet_$1 $sample" >>"$OUT/run.txt"
            QUIET=no
            [ "$PURPOSE" != smoke ] || return 0
            echo "quiet no" >>"$OUT/run.txt"
            LEDGER_EVENT=quiet-no
            LEDGER_DETAIL="$1: $sample"
            echo "the computer was not quiet at $1 ($sample): run it again" >&2
            exit 1
        fi
    fi
    echo "quiet_$1 $sample" >>"$OUT/run.txt"
}

# What ran beside the emulator: the load, the memory, the emulators, and the processes that used at least
# 10 % of a thread, by kind (build tools by name; anything else, such as the desktop's own apps, as "other").
beside() {
    local busy
    busy=$(top -b -n 2 -d 1 -w 512 | awk '/^top -/ {block++; next}
        block == 2 && $1 ~ /^[0-9]+$/ && $9 + 0 >= 10 {
            name = $12
            if (name !~ /^(java|python3?|cargo|rustc|gradle|qemu-system.*|emulator|node|clang.*|ld|kotlin.*|adb|top)$/) name = "other"
            sum[name] += $9
        }
        END { for (n in sum) printf "%s:%d%%,", n, sum[n] }' | sed 's/,$//')
    echo "beside_$1 load=$(cut -d' ' -f1-3 /proc/loadavg | tr ' ' ,) mem_available_mb=$(awk '/MemAvailable/ {print int($2 / 1024)}' /proc/meminfo) emulators=$(pgrep -c -f '^[^ ]*qemu-system' || true) busy=${busy:--}"
}

# The port of a console no emulator and no other program uses: the emulator's serial follows from it.
# A run claims its port with a directory, so that two runs started together do not take the same one.
export ANDROID_AVD_HOME="$ROOT/build/gaps-avd"
mkdir -p "$ANDROID_AVD_HOME"
PORT=""
devices=$("$ADB" devices)
listening=$(ss -ltn)
for p in $(seq 5600 2 5680); do
    if ! grep -q "^emulator-$p\b" <<<"$devices" && ! grep -qE "[:.]($p|$((p + 1)))\s" <<<"$listening" &&
        mkdir "$ANDROID_AVD_HOME/port-$p" 2>/dev/null; then
        PORT=$p
        break
    fi
done
[ -n "$PORT" ] || refuse "no free emulator port between 5600 and 5680"
SERIAL=emulator-$PORT
export ANDROID_SERIAL=$SERIAL
export PATH="$SDK/platform-tools:$PATH"
AVD=gaps-$BEHAVIOUR-api${API%%.*}-$$
EMU_PID=""
SERVER_PID=""
LOGCAT_PID=""
# Set once the device behind the serial has shown it is this run's emulator; before that, the cleanup sends
# nothing to the serial and stops the emulator by its process alone.
IDENTIFIED=""
# Every adb command names this emulator's serial.
a() { "$ADB" -s "$SERIAL" "$@"; }

stop_emulator() {
    [ -n "$EMU_PID" ] || return 0
    [ -z "$IDENTIFIED" ] || a emu kill >/dev/null 2>&1 || true
    for _ in $(seq 1 30); do kill -0 "$EMU_PID" 2>/dev/null || break; sleep 1; done
    kill "$EMU_PID" 2>/dev/null || true
    sleep 2
    kill -9 "$EMU_PID" 2>/dev/null || true
    EMU_PID=""
}
cleanup() {
    set +e
    [ -z "$IDENTIFIED" ] || a shell settings delete global hidden_api_policy >/dev/null 2>&1
    [ -z "$SERVER_PID" ] || kill "$SERVER_PID" 2>/dev/null
    [ -z "$LOGCAT_PID" ] || kill "$LOGCAT_PID" 2>/dev/null
    # The network part's flows before redaction, left by a step that stopped half-way.
    rm -f "$OUT/probe.raw" "$OUT"/flows-*.tmp "$OUT"/flows-*.before
    stop_emulator
    "$AVDMANAGER" delete avd -n "$AVD" >/dev/null 2>&1
    rm -rf "$ANDROID_AVD_HOME/$AVD.avd" "$ANDROID_AVD_HOME/$AVD.ini" "$HOME/.android/modem-nv-ram-$PORT"
    rmdir "$ANDROID_AVD_HOME/port-$PORT" 2>/dev/null
    return 0
}
CLEANUP=yes

echo "== $BEHAVIOUR on Android $ANDROID ($IMAGE), emulator $SERIAL (AVD $AVD), cores $CORES, raw output in $OUT"
{
    echo "behaviour $BEHAVIOUR"
    echo "android $ANDROID"
    echo "api $API"
    echo "date $DATE"
    commit=$(git -C "$ROOT" rev-parse --short=12 HEAD)
    [ -z "$(git -C "$ROOT" status --porcelain -- lab)" ] || commit="$commit-dirty"
    echo "probe_commit $commit"
    echo "purpose $PURPOSE"
    echo "trials $([ "$TIMING" = yes ] && echo "$TRIALS" || echo 1)"
    echo "boot $GAPS_BOOT"
    [ "$OBSERVED" = no ] || echo "observer $OBSERVER"
    [ "$BEHAVIOUR" != carried-by-system ] || echo "parts $PARTS"
    case ,$PARTS, in *,cache,*) [ "$BEHAVIOUR" != carried-by-system ] || echo "cache_trials $CACHE_TRIALS" ;; esac
    if [ "$NETWORK_SHA" != - ]; then
        echo "network_apk_sha256 $NETWORK_SHA"
        echo "network_built_from $NETWORK_FROM"
    fi
    if [ "$OBSERVER" = reference ] && [ "$OBSERVED" = yes ]; then
        echo "observer_apk_sha256 $(sha256sum "$GAPS_APKS/gaps-observer.apk" | cut -d' ' -f1)"
        echo "observer_routes $ROUTES"
        echo "observer_apps $APPS"
    fi
    echo "serial $SERIAL"
    echo "cores $CORES"
    echo "run runs/$ATTEMPT/$(basename "$OUT")"
    beside before
    if [ "$TIMING" = yes ]; then
        echo "quiet_threshold load1<=2.0 other<=100%"
        echo "quiet_before $QUIET_BEFORE"
    fi
} >"$OUT/run.txt"

# The lab's apps, built by the run once with a throwaway key each, for all its boots.
PROBE_APK=$GAPS_APKS/gaps-probe.apk
PEER_APK=$GAPS_APKS/gaps-probe-peer.apk
FIXTURE_APK=$GAPS_APKS/gaps-fixture.apk

echo no | "$AVDMANAGER" create avd -n "$AVD" -k "$IMAGE" -d pixel_7 >/dev/null
sed -i -e "s/^hw.ramSize=.*/hw.ramSize=$RAM_MB/" -e 's/^hw.cpu.ncore=.*/hw.cpu.ncore=4/' "$ANDROID_AVD_HOME/$AVD.avd/config.ini"
# In UTC: the emulator's clock shows in screenshots, and the project keeps the local time zone out of all it
# publishes.
taskset -c "$CORES" "$EMULATOR" -avd "$AVD" -port "$PORT" -no-snapshot -wipe-data -timezone Etc/UTC -tcpdump "$KEEP/capture.pcap" \
    -no-window -gpu swiftshader_indirect -no-boot-anim -camera-back none -camera-front none >"$KEEP/emulator.log" 2>&1 &
EMU_PID=$!
booted=no
for _ in $(seq 1 150); do
    if [ "$(a shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; then booted=yes; break; fi
    kill -0 "$EMU_PID" 2>/dev/null || break
    sleep 2
done
[ "$booted" = yes ] || { echo "the emulator did not boot; see $KEEP/emulator.log" >&2; exit 1; }
# The device behind the serial is the emulator this run started, and an emulator.
[ "$(a emu avd name 2>/dev/null | head -1 | tr -d '\r')" = "$AVD" ] || { echo "$SERIAL is not this run's emulator" >&2; exit 1; }
[ "$(a shell getprop ro.boot.qemu | tr -d '\r')" = 1 ] || [ "$(a shell getprop ro.kernel.qemu | tr -d '\r')" = 1 ] ||
    { echo "$SERIAL does not say it is an emulator" >&2; exit 1; }
IDENTIFIED=yes
check_alone "after boot"
timezone=$(a shell getprop persist.sys.timezone | tr -d '\r')
case $timezone in
    Etc/UTC | UTC | GMT | Etc/GMT) ;;
    *) echo "the emulator's time zone is '$timezone', not UTC: its screenshots would show the local time" >&2; exit 1 ;;
esac
SDK_INT=$(a shell getprop ro.build.version.sdk | tr -d '\r')
# The emulator's capture sees its cellular network only, not its Wi-Fi: Wi-Fi goes off, so that everything
# the virtual phone sends crosses the capture. Right after boot Android may still turn Wi-Fi on, so it is
# turned off until it has stayed off, with mobile data up, for three readings in a row; the run fails at
# the end if Wi-Fi came back meanwhile.
wifi_off() {
    local readings=0 wifi networks
    for _ in $(seq 1 45); do
        a shell svc wifi disable >/dev/null 2>&1 || true
        sleep 2
        wifi=$(a shell dumpsys wifi | tr -d '\r')
        networks=$(a shell dumpsys connectivity | tr -d '\r')
        if grep -q '^Wi-Fi is disabled' <<<"$wifi" && ! grep -qE 'NetworkAgentInfo\{.*WIFI.*CONNECTED' <<<"$networks" &&
            grep -qE 'NetworkAgentInfo\{.*(MOBILE|CELLULAR).*CONNECTED' <<<"$networks"; then
            readings=$((readings + 1))
            [ "$readings" -lt 3 ] || return 0
        else
            readings=0
        fi
    done
    return 1
}
wifi_off || { echo "Wi-Fi did not stay off, or mobile data did not come up: the capture would miss traffic" >&2; exit 1; }
a shell settings put global window_animation_scale 0
a shell settings put global transition_animation_scale 0
a shell settings put global animator_duration_scale 0
a shell input keyevent KEYCODE_WAKEUP
a shell wm dismiss-keyguard >/dev/null 2>&1 || true

# The image's identity (ADR 0048, decision 2). The SDK keeps no archive once an image is installed, and its
# repository lists each archive's SHA-1 only: that SHA-1, from the SDK manager's cache, and the SHA-256 of
# the installed image's files stand for the archive's SHA-256.
{
    echo "image $IMAGE"
    revision=$(sed -n 's/^Pkg.Revision=//p' "$IMAGE_DIR/source.properties")
    echo "image_revision $revision"
    echo "archive_sha1 $(python3 -I - "$IMAGE" "$revision" "$HOME/.android/cache" <<'PY'
import glob, os, sys, xml.etree.ElementTree as ET
path, revision, cache = sys.argv[1:4]
for name in sorted(glob.glob(os.path.join(cache, "sdkbin-*sys-img2*"))):
    try:
        root = ET.parse(name).getroot()
    except ET.ParseError:
        continue
    for package in root.iter("remotePackage"):
        rev = package.find("revision")
        if package.get("path") == path and rev is not None and ".".join(x.text for x in rev) == revision:
            for checksum in package.iter("checksum"):
                print(checksum.text)
                sys.exit(0)
print("not-in-sdk-cache")
PY
)"
    # Sorted by path in byte order, whatever the computer's locale: the 2026-11-14 runs sorted in en_US.UTF-8's order.
    echo "image_files_sha256 $( (cd "$IMAGE_DIR" && find . -type f -print0 | LC_ALL=C sort -z | xargs -0 sha256sum) | sha256sum | cut -d' ' -f1)"
    echo "fingerprint $(a shell getprop ro.build.fingerprint | tr -d '\r')"
    echo "security_patch $(a shell getprop ro.build.version.security_patch | tr -d '\r')"
    play=$(a shell dumpsys package com.google.android.modulemetadata | tr -d '\r' | sed -n 's/^ *versionName=\([0-9]\{4\}-[0-9]\{2\}\).*/\1/p' | head -1)
    echo "play_update ${play:-none}"
    resolver=$(a shell pm list packages --apex-only --show-versioncode 2>/dev/null | tr -d '\r' |
        sed -n 's/^package:\(com\.[a-z.]*resolv\) versionCode:\([0-9]*\)$/\1@\2/p' | head -1)
    echo "resolver ${resolver:-none}"
    echo "emulator $("$EMULATOR" -version 2>/dev/null | sed -n 's/^Android emulator version \([^ ]*\).*/\1/p' | head -1)"
} >"$OUT/image.txt"

# The lab's server, for the behaviours that send to it; its ports are fixed in the probe, so one run at a
# time uses it.
case $BEHAVIOUR in
    carried-by-system | short-lived | webview)
        python3 -I "$ROOT/lab/server.py" "$OUT/server.log" &
        SERVER_PID=$!
        for _ in $(seq 1 10); do grep -q ready "$OUT/server.log" 2>/dev/null && break; sleep 0.5; done
        grep -q ready "$OUT/server.log" || { echo "the lab's server did not start" >&2; exit 1; } ;;
esac

# The probe's and the fixture's lines, streamed from logcat for the whole run into probe.raw: nothing is
# cleared, so no line falls between a read and a clear. collect writes probe.log from it.
a logcat -c
a logcat -v raw -s GapsProbe:I GapsFixture:I >"$OUT/probe.raw" 2>/dev/null &
LOGCAT_PID=$!
collect() {
    tr -d '\r' <"$OUT/probe.raw" | grep -v '^--------- ' >"$OUT/probe.log" || true
}
# Waits up to $2 seconds for a line of the probe or the fixture that holds $1.
wait_line() {
    for _ in $(seq 1 "$2"); do
        grep -qF -- "$1" "$OUT/probe.raw" && return 0
        sleep 1
    done
    collect
    echo "no line '$1' after $2 s" >&2
    return 1
}
install() { a install --no-incremental -r "$1" >/dev/null; }
# Starts the probe ($1: its package, the probe's or the peer's) for behaviour $2 and step $3, in a task of
# its own: a running task would only be brought to the front.
probe() {
    local app=$1 behaviour=$2 step=$3
    shift 3
    a shell am start -W -f 0x10008000 -n "$app/org.visadahyu.lab.gapsprobe.GapsProbe" \
        --es behaviour "$behaviour" --es step "$step" "$@" >/dev/null
}
# Starts the fixture with the reads $1 and confirms its screen, as the maintainer would on a lab phone.
fixture() {
    a shell am start -W -f 0x10008000 -n "$FIXTURE/org.visadahyu.lab.gapsfixture.GapsFixture" --es reads "$1" >/dev/null
    wait_line "fixture waiting confirm" 30
    (. "$ROOT/scripts/adb-ui.sh" && tap_text Confirm) || { echo "the fixture's Confirm button was not found" >&2; return 1; }
}
lan_permission() {
    [ "$SDK_INT" -lt 37 ] || a shell pm grant "$1" android.permission.ACCESS_LOCAL_NETWORK
}
# The network part's VPN is up: a connected VPN network whose owner is the network part's UID (Android 11 names no
# package in its line, later versions do). Android 10 prints no owner at all: there, a connected VPN while the network
# part says its tunnel runs; the emulator has no other VPN app. Read whole, then searched: under pipefail, a grep -q
# that stops reading early fails the pipe.
vpn_up() {
    local uid vpn
    uid=$(a shell cmd package list packages -U "$NET_PKG" | tr -d '\r' | sed -n "s/^package:${NET_PKG//./\\.} uid:\([0-9]*\)$/\1/p")
    vpn=$(grep -E 'ni\{(VPN |\[type: VPN)' <<<"$(a shell dumpsys connectivity | tr -d '\r')" || true)
    [ -n "$uid" ] && grep -q CONNECTED <<<"$vpn" || return 1
    if grep -q "OwnerUid:" <<<"$vpn"; then
        grep -qE "OwnerUid: $uid( |$)" <<<"$vpn"
    else
        grep -q '^ *running true' <<<"$(a shell dumpsys activity service "$NETWORK_SERVICE" | tr -d '\r')"
    fi
}
network_start() {
    # The emulator allows the network part's VPN without the consent dialog, as verify-network.sh does. Right after an
    # install the setting can be lost (AppOps does not know the UID yet), so it is set until it reads back.
    local mode
    for _ in $(seq 1 15); do
        a shell appops set "$NET_PKG" ACTIVATE_VPN allow
        mode=$(a shell appops get "$NET_PKG" ACTIVATE_VPN | tr -d '\r')
        grep -q 'allow' <<<"$mode" && break
        sleep 2
    done
    # The reference observer holds no permission to grant: it opens no socket.
    [ "$OBSERVER" = reference ] || lan_permission "$ADVANCED"
    # Right after boot the first start can be lost: it is sent again, up to three times.
    local try
    for try in 1 2 3; do
        if [ "$OBSERVER" = reference ]; then
            a shell am start -W -n "$NET_PKG/$NET_SCREEN" --es routes "$ROUTES" --es apps "$APPS" >/dev/null
        else
            a shell am start -W -n "$NET_PKG/$NET_SCREEN" --ez start true >/dev/null
        fi
        for _ in $(seq 1 20); do vpn_up && return 0; sleep 1; done
        a shell am force-stop "$NET_PKG"
    done
    a exec-out screencap -p >"$KEEP/network-not-up.png" 2>/dev/null || true
    a logcat -d >"$KEEP/network-not-up.log" 2>/dev/null || true
    echo "the network part's tunnel did not come up (screen and logcat in $KEEP)" >&2
    return 1
}
# The network part's flows (debug builds keep the latest 512), into flows-$1.txt, each through lab/redact-flows.awk: a
# flow to anything but the lab's own addresses keeps its count, port and UID only.
flows() {
    a shell dumpsys activity service "$NETWORK_SERVICE" | tr -d '\r' | sed -n 's/^ *flow //p' |
        awk -f "$ROOT/lab/redact-flows.awk" >"$OUT/flows-$1.txt"
}
# Starts the probe's step and reads the network part's flows every few seconds until the line $2 shows (at most $3
# seconds): a step of many flows could push its first ones out of the 512 the network part keeps. flows-$1.txt gets the
# flows of the step's window only, those listed before it left out. The probe's arguments follow $3.
flows_during() {
    local label=$1 line=$2 seconds=$3
    shift 3
    a shell dumpsys activity service "$NETWORK_SERVICE" | tr -d '\r' | sed -n 's/^ *flow //p' | sort -u >"$OUT/flows-$label.before"
    check_alone "before $label"
    quiet_check "before-$label"
    probe "$@"
    set -- "$label" "$line" "$seconds"
    : >"$OUT/flows-$1.tmp"
    for _ in $(seq 1 $(($3 / 3))); do
        a shell dumpsys activity service "$NETWORK_SERVICE" | tr -d '\r' | sed -n 's/^ *flow //p' >>"$OUT/flows-$1.tmp"
        grep -qF -- "$2" "$OUT/probe.raw" && break
        sleep 3
    done
    sleep 3
    a shell dumpsys activity service "$NETWORK_SERVICE" | tr -d '\r' | sed -n 's/^ *flow //p' >>"$OUT/flows-$1.tmp"
    sort -u "$OUT/flows-$1.tmp" | comm -23 - "$OUT/flows-$1.before" | awk -f "$ROOT/lab/redact-flows.awk" >"$OUT/flows-$1.txt"
    rm -f "$OUT/flows-$1.tmp" "$OUT/flows-$1.before"
    grep -qF -- "$2" "$OUT/probe.raw" || { collect; echo "no line '$2' after $3 s" >&2; return 1; }
    check_alone "after $1"
    quiet_check "after-$1"
}

vpn_seen() {
    install "$PROBE_APK"
    install "$NETWORK_APK"
    probe "$PROBE" vpn-seen none
    wait_line "vpn-seen none done" 30
    network_start
    probe "$PROBE" vpn-seen inside
    wait_line "vpn-seen inside done" 30
    # Left out as the user leaves an app out on the network screen (ADR 0041): the network part's own list of apps,
    # which it reads when its tunnel starts. Debug builds let adb write into the app's files.
    a shell am force-stop "$ADVANCED"
    a shell "run-as $ADVANCED sh -c 'mkdir -p shared_prefs && cat > shared_prefs/left_out.xml'" <<EOF
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <set name="apps">
        <string>$PROBE</string>
    </set>
</map>
EOF
    network_start
    probe "$PROBE" vpn-seen left-out
    wait_line "vpn-seen left-out done" 30
}

appops_closed() {
    install "$PROBE_APK"
    install "$FIXTURE_APK"
    a shell pm grant "$FIXTURE" android.permission.RECORD_AUDIO
    probe "$PROBE" appops-closed watch
    wait_line "appops-closed watch ready" 30
    fixture mic
    wait_line "fixture done" 30
    sleep 3
    # The control: the probe's own microphone, which its watcher must report.
    a shell pm grant "$PROBE" android.permission.RECORD_AUDIO
    probe "$PROBE" appops-closed self-mic
    wait_line "appops-closed self-mic done" 30
    wait_line "appops-closed watch end" 60
    # The history, as installed (and the own history again 30 seconds later), then with the emulator's setting that
    # opens hidden APIs to apps, then the probe instrumenting itself without adb; then with GET_APP_OPS_STATS granted
    # over adb (DESIGN's advanced mode), then with both; then G5's control, the instrumented call over adb, and the
    # probe instrumenting itself again with the grant. Each in a new process, with the same request.
    local step
    for step in history-default history-hidden-open self history-granted history-granted-hidden-open; do
        case $step in
            *hidden-open) a shell settings put global hidden_api_policy 1 ;;
            *) a shell settings delete global hidden_api_policy >/dev/null ;;
        esac
        if [ "$step" = self ]; then
            self_instrument history-self-instrumented
            continue
        fi
        [ "$step" != history-granted ] || a shell pm grant "$PROBE" android.permission.GET_APP_OPS_STATS
        a shell am force-stop "$PROBE"
        probe "$PROBE" appops-closed "$step"
        wait_line "appops-closed $step done" 60
    done
    a shell settings delete global hidden_api_policy >/dev/null
    # The instrumented call over adb (am instrument), without --no-hidden-api-checks: the control, adb only.
    STAGE="appops-closed history-instrumented"
    a shell am force-stop "$PROBE"
    a shell "am instrument -w -e step history-instrumented '$PROBE/org.visadahyu.lab.gapsprobe.AppOpsClosed\$Instrumented'" \
        </dev/null >"$KEEP/instrument-adb.txt" 2>&1 || true
    echo "instrument-adb $(tr -d '\r' <"$KEEP/instrument-adb.txt" | sed -n 's/^INSTRUMENTATION_CODE: \(-\{0,1\}[0-9]*\)$/code=\1/p;s/^\(Error\|java\.[a-zA-Z.]*Exception\).*/error=\1/p' | head -1)" >>"$OUT/observed.txt"
    wait_line "appops-closed history-instrumented done" 30 || true
    self_instrument history-self-instrumented-granted
    STAGE="appops-closed ground truth"
    appops_ground_truth
}

# The probe instruments itself, without adb, for the step $1 (G5's check of whether an app needs adb for it): it
# waits for the instrumented step's end or for the probe's word that Android refused it.
self_instrument() {
    STAGE="appops-closed $1"
    a shell am force-stop "$PROBE"
    probe "$PROBE" appops-closed self-instrument --es as "$1" || true
    local _
    for _ in $(seq 1 45); do
        grep -qF "appops-closed $1 done" "$OUT/probe.raw" && return 0
        grep -qE "appops-closed self-instrument as=$1 answer=(refused|failed|unknown-step)" "$OUT/probe.raw" && return 0
        sleep 1
    done
    echo "self-instrument $1 neither ended nor was refused within 45 s" >>"$OUT/observed.txt"
}

# G5's ground truth, in observed.txt: whether Android's own dumps list the fixture's and the probe's RECORD_AUDIO,
# the history's view (Android 11 and later) and the plain one, and the history's parameters. Only those facts are
# published; the dumps stay under build/.
appops_ground_truth() {
    {
        local who pkg view listed
        for who in fixture probe; do
            pkg=$([ "$who" = fixture ] && echo "$FIXTURE" || echo "$PROBE")
            # Each package's own: Android 17's history view lists only its latest 100 records when it is not narrowed.
            for view in state history; do
                [ "$view" = state ] || [ "$SDK_INT" -ge 30 ] || continue
                a shell dumpsys appops $([ "$view" = state ] || echo --history) --package "$pkg" </dev/null | tr -d '\r' >"$KEEP/appops-$view-$who.txt" || true
                # An image that does not narrow by package: the whole dump.
                grep -qF "$pkg" "$KEEP/appops-$view-$who.txt" ||
                    a shell dumpsys appops $([ "$view" = state ] || echo --history) </dev/null | tr -d '\r' >"$KEEP/appops-$view-$who.txt" || true
                listed=$(appops_lists "$KEEP/appops-$view-$who.txt" "$pkg" RECORD_AUDIO)
                # Android 17's history view lists the latest 100 records of all apps; the plain dump's own "History:"
                # section lists the last hour's microphone, camera and location records.
                if [ "$view" = history ] && [ "$listed" = no ] &&
                    [ "$(appops_lists "$KEEP/appops-state-$who.txt" "$pkg" RECORD_AUDIO history)" = yes ]; then
                    listed="yes (in the plain dump's History section)"
                fi
                echo "appops-$view $who RECORD_AUDIO $listed"
            done
        done
        [ "$SDK_INT" -ge 30 ] || echo "appops-history none (Android $ANDROID's dumpsys appops has no history view)"
        echo "appops-history-parameters $(a shell settings get global appop_history_parameters </dev/null | tr -d '\r' | tr ' ,' '_;')"
    } >>"$OUT/observed.txt"
}

# "yes" when the dump $1 lists the operation $3 under the package $2: in the lines indented below a line that names
# the package, until the indentation comes back, or in a row of the history's table (UID|PACKAGE|DEVICE|OP|..., as
# Android 17 prints it); with $4 "history", only in such rows below a line "History:". "no" otherwise.
appops_lists() {
    python3 -I - "$@" <<'PY'
import re, sys
path, package, op = sys.argv[1:4]
history_only = sys.argv[4:] == ["history"]
try:
    lines = open(path, encoding="utf-8", errors="replace").read().splitlines()
except OSError:
    lines = []
name = re.compile(r"(^|[\s=(])" + re.escape(package) + r"($|[\s:,)])")
indent = lambda line: len(line) - len(line.lstrip())
found = False
in_history = False
for i, line in enumerate(lines):
    in_history = in_history or line.startswith("History:")
    cells = line.strip().split("|")
    if len(cells) >= 4 and cells[1] == package and cells[3] == op and (in_history or not history_only):
        found = True
    if history_only or not name.search(line):
        continue
    for below in lines[i + 1:]:
        if below.strip() and indent(below) <= indent(line):
            break
        if re.search(r"\b" + op + r"\b", below):
            found = True
print("yes" if found else "no")
PY
}

proc_net() {
    install "$PROBE_APK"
    probe "$PROBE" proc-net once
    wait_line "proc-net once done" 30
}

loopback() {
    install "$PROBE_APK"
    install "$PEER_APK"
    install "$FIXTURE_APK"
    install "$NET_APK"
    network_start
    flows before
    probe "$PROBE" loopback listen
    wait_line "loopback listen ready" 30
    probe "$PEER" loopback connect
    wait_line "loopback connect done" 40
    wait_line "loopback listen done" 40
    fixture socket
    wait_line "fixture done" 30
    sleep 2
    flows after
    # Whether the probe and its peer held Android 17's local-network permission: the run grants it to neither.
    local app granted
    for app in "$PROBE" "$PEER"; do
        if [ "$SDK_INT" -lt 37 ]; then
            granted="none (no such permission before Android 17)"
        else
            granted=$(a shell dumpsys package "$app" </dev/null | tr -d '\r' |
                sed -n 's/^ *android\.permission\.ACCESS_LOCAL_NETWORK: granted=\([a-z]*\).*/\1/p' | head -1)
            granted=${granted:-not-listed}
        fi
        echo "local-network $app granted=$granted" >>"$OUT/observed.txt"
    done
}

# Text of the screen as "title: summary" pairs, from the XML dumps given (one per scroll).
screen_pairs() {
    python3 -I - "$@" <<'PY'
import re, sys, html
seen = []
for name in sys.argv[1:]:
    texts = [html.unescape(t) for t in re.findall(r'text="([^"]*)"', open(name, encoding="utf-8").read()) if t]
    i = 0
    while i < len(texts):
        pair = texts[i]
        if i + 1 < len(texts) and re.match(r"(Used by|Not used|Accessed|Allowed|No apps)", texts[i + 1]):
            pair += ": " + texts[i + 1]
            i += 1
        if pair not in seen:
            seen.append(pair)
        i += 1
print("\n".join(p.replace("\n", " ") for p in seen))
PY
}
# Every text of the screen, in order and once each, from the XML dumps given: labels and times only, as Android's
# own screens show them.
screen_texts() {
    python3 -I - "$@" <<'PY'
import re, sys, html
seen = []
for name in sys.argv[1:]:
    for t in re.findall(r'text="([^"]*)"', open(name, encoding="utf-8").read()):
        t = html.unescape(t).replace("\n", " ").strip()
        if t and t not in seen:
            seen.append(t)
print("\n".join(seen))
PY
}
# A dump of the screen into $1; uiautomator dump may write nothing, so it is tried up to three times.
dump_to() {
    local _
    for _ in 1 2 3; do
        a shell "rm -f /sdcard/gaps-ui.xml; uiautomator dump /sdcard/gaps-ui.xml" </dev/null >/dev/null 2>&1 || true
        a shell cat /sdcard/gaps-ui.xml </dev/null >"$1" 2>/dev/null || : >"$1"
        grep -q '<hierarchy' "$1" && return 0
        sleep 1
    done
}
# The privacy dashboard from its start, in a task of its own, so that no page of an earlier read is on top.
dashboard_open() {
    a shell am start -W -f 0x10008000 -a android.intent.action.REVIEW_PERMISSION_USAGE </dev/null >/dev/null
    sleep 3
}
# The dashboard's lists as "title: summary" pairs: its main page (location, camera, microphone) and "See other
# permissions", scrolled. $1 names the screenshot of the main page, if one is wanted.
dashboard_list() {
    local i
    dashboard_open
    dump_to "$OUT/dashboard-1.xml"
    [ -z "${1:-}" ] || a exec-out screencap -p >"$OUT/screens/$1.png"
    if (. "$ROOT/scripts/adb-ui.sh" && tap_text "See other permissions") >/dev/null; then
        sleep 2
        for i in 2 3 4 5 6; do
            dump_to "$OUT/dashboard-$i.xml"
            (. "$ROOT/scripts/adb-ui.sh" && swipe_up) >/dev/null
        done
    fi
    screen_pairs "$OUT"/dashboard-*.xml
    rm -f "$OUT"/dashboard-*.xml
}
# Each group's page, opened from the dashboard by a tap as a user would, read as its labels and times into
# observed.txt as "group-$1 <group> | <text>": the microphone on the main page, the others under "See other
# permissions". $2 holds the list's pairs, which name the groups.
dashboard_groups() {
    local label=$1 group groups
    # Read whole first: adb, inside a loop that reads its input, would take that input as its own.
    mapfile -t groups < <(sed -n 's/^\([^:]*\): \(Used by\|Not used\).*/\1/p' <<<"$2" | grep -vxE 'Location|Camera' | sort -u)
    for group in "${groups[@]}"; do
        [ -n "$group" ] || continue
        dashboard_open
        if [ "$group" != Microphone ] && ! (. "$ROOT/scripts/adb-ui.sh" && tap_text "See other permissions") >/dev/null 2>&1; then
            echo "group-$label $group | (no page: See other permissions not found)" >>"$OUT/observed.txt"
            continue
        fi
        sleep 2
        if ! (. "$ROOT/scripts/adb-ui.sh" && tap_text "$group") >/dev/null 2>&1; then
            echo "group-$label $group | (no page: the group was not found)" >>"$OUT/observed.txt"
            continue
        fi
        sleep 3
        dump_to "$OUT/group-1.xml"
        (. "$ROOT/scripts/adb-ui.sh" && swipe_up) >/dev/null
        dump_to "$OUT/group-2.xml"
        screen_texts "$OUT"/group-*.xml | sed "s/^/group-$label $group | /" >>"$OUT/observed.txt"
        rm -f "$OUT"/group-*.xml
    done
    a shell input keyevent KEYCODE_HOME
}

indicators() {
    install "$PROBE_APK"
    install "$FIXTURE_APK"
    # The synthetic data (ADR 0048, decision 5): a contact under a lab account with a made-up name, a call
    # and an SMS through the emulator's console, an image in shared storage; the probe puts the clip.
    a shell content insert --uri content://com.android.contacts/raw_contacts \
        --bind account_type:s:org.visadahyu.lab --bind account_name:s:lab
    local raw
    raw=$(a shell content query --uri content://com.android.contacts/raw_contacts --projection _id | tr -d '\r' | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | tail -1)
    a shell content insert --uri content://com.android.contacts/data --bind "raw_contact_id:i:$raw" \
        --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:GapsLabContact
    a emu gsm call 5550100 >/dev/null
    sleep 3
    a emu gsm cancel 5550100 >/dev/null
    for _ in 1 2 3; do
        a emu sms send 5550101 gaps-lab-message >/dev/null
        sleep 8
        grep -q '_id=' <<<"$(a shell content query --uri content://sms/inbox --projection _id)" && break
    done
    python3 -I -c 'import struct, sys, zlib
def chunk(kind, data):
    return struct.pack("!I", len(data)) + kind + data + struct.pack("!I", zlib.crc32(kind + data) & 0xFFFFFFFF)
sys.stdout.buffer.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack("!IIBBBBB", 1, 1, 8, 2, 0, 0, 0))
    + chunk(b"IDAT", zlib.compress(b"\x00\x80\x80\x80")) + chunk(b"IEND", b""))' >"$OUT/gaps-lab.png"
    a push "$OUT/gaps-lab.png" /sdcard/Pictures/gaps-lab.png >/dev/null 2>&1
    rm -f "$OUT/gaps-lab.png"
    # The media store learns of the image by a scan: the volume's (Android 11 and later) or the file's (Android
    # 10, where the volume's call does nothing); both are asked, until the image is listed.
    for _ in 1 2 3 4 5; do
        a shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1 || true
        a shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Pictures/gaps-lab.png >/dev/null 2>&1 || true
        sleep 3
        grep -q '_id=' <<<"$(a shell content query --uri content://media/external/images/media --projection _id)" && break
    done
    {
        echo "seeded contacts $(a shell content query --uri content://com.android.contacts/contacts --projection _id | grep -c '_id=' || true)"
        echo "seeded calllog $(a shell content query --uri content://call_log/calls --projection _id | grep -c '_id=' || true)"
        echo "seeded sms $(a shell content query --uri content://sms/inbox --projection _id | grep -c '_id=' || true)"
        echo "seeded media $(a shell content query --uri content://media/external/images/media --projection _id | grep -c '_id=' || true)"
    } >"$OUT/observed.txt"
    local permission
    for permission in READ_CONTACTS READ_CALL_LOG READ_SMS RECORD_AUDIO; do
        a shell pm grant "$FIXTURE" "android.permission.$permission"
    done
    if [ "$SDK_INT" -ge 33 ]; then
        a shell pm grant "$FIXTURE" android.permission.READ_MEDIA_IMAGES
    else
        a shell pm grant "$FIXTURE" android.permission.READ_EXTERNAL_STORAGE
    fi
    # G4's baseline (Android 12 and later): the dashboard's lists and each group's page before the fixture reads.
    mkdir -p "$OUT/screens"
    if [ "$SDK_INT" -ge 31 ]; then
        STAGE="indicators dashboard before"
        local before
        before=$(dashboard_list)
        sed 's/^/dashboard-before /' <<<"$before" >>"$OUT/observed.txt"
        dashboard_groups before "$before"
        STAGE="indicators"
    fi
    a shell input keyevent KEYCODE_HOME
    probe "$PROBE" indicators clip
    wait_line "indicators clip done" 30
    # Android's toasts, read every fifth of a second from before the fixture starts: a short toast lasts two
    # seconds, and on Android 14 the slower readings below missed one that a screenshot showed.
    (
        for _ in $(seq 1 60); do
            a shell dumpsys notification </dev/null | tr -d '\r' |
                sed -n 's/.*TextToastRecord{[^}]*text=\(.*\) duration=.*/toast \1/p' >>"$OUT/toasts.tmp"
            sleep 0.2
        done
    ) &
    local toasts=$!
    fixture contacts,calllog,sms,media,clipboard,mic
    # While the fixture reads and records: what the status bar offers to accessibility (the privacy chip),
    # SystemUI's own list of privacy items, and screenshots.
    mkdir -p "$OUT/screens"
    local i
    for i in $(seq 1 10); do
        if a shell uiautomator dump --windows /sdcard/gaps-ui.xml >/dev/null 2>&1; then
            a shell cat /sdcard/gaps-ui.xml | tr -d '\r' | grep -o 'content-desc="[^"]*\(icrophone\|amera\|ocation\)[^"]*"' |
                sed 's/^content-desc=/chip /' >>"$OUT/observed.tmp" || true
        fi
        a shell dumpsys activity service com.android.systemui 2>/dev/null | tr -d '\r' |
            sed -n 's/^ *PrivacyItem(privacyType=\([A-Z_]*\), application=PrivacyApplication(packageName=\([^,]*\),.*/privacy-item \1 \2/p' >>"$OUT/observed.tmp" || true
        [ "$i" -gt 4 ] || a exec-out screencap -p >"$OUT/screens/during-$i.png"
        sleep 0.5
    done
    wait_line "fixture done" 30
    wait "$toasts"
    sort -u "$OUT/observed.tmp" "$OUT/toasts.tmp" >>"$OUT/observed.txt"
    rm -f "$OUT/observed.tmp" "$OUT/toasts.tmp"
    # Notifications that came while the fixture read: their apps and channels only.
    a shell dumpsys notification --noredact | tr -d '\r' |
        sed -n 's/^ *NotificationRecord([^:]*: pkg=\([^ ]*\) .*channel=\([^ ]*\) .*/notification \1 \2/p' | sort -u >>"$OUT/observed.txt"
    # The times Android recorded for the fixture's operations (G4's ground truth): names, modes and times ago only.
    a shell cmd appops get "$FIXTURE" </dev/null | tr -d '\r' | grep -E '^ *[A-Z_]+: ' | sed 's/^ */appops-fixture /' >>"$OUT/observed.txt" || true
    # The privacy dashboard (Android 12 and later), and what it lists beyond location, camera and microphone: read
    # again until two reads in a row agree, at most 60 seconds, then each group's page again.
    if [ "$SDK_INT" -ge 31 ]; then
        STAGE="indicators dashboard after"
        local previous="" current deadline=$((SECONDS + 60))
        while :; do
            current=$(dashboard_list dashboard)
            [ "$current" != "$previous" ] || break
            previous=$current
            [ "$SECONDS" -lt "$deadline" ] || break
        done
        sed 's/^/dashboard /' <<<"$current" >>"$OUT/observed.txt"
        dashboard_groups after "$current"
        echo "show-system off (Android's default: the run never turns it on)" >>"$OUT/observed.txt"
    else
        echo "dashboard none (Android $ANDROID has no privacy dashboard)" >>"$OUT/observed.txt"
    fi
}

carried_by_system() {
    install "$PROBE_APK"
    install "$NET_APK"
    lan_permission "$PROBE"
    network_start
    case ,$PARTS, in *,download,*) ;; *) carried_tab_and_resolver; return ;; esac
    flows download-before
    probe "$PROBE" carried-by-system download
    wait_line "carried-by-system download done" 90
    sleep 3
    flows download-after
    carried_tab_and_resolver
}

carried_tab_and_resolver() {
    case ,$PARTS, in *,tab,*) ;; *) carried_resolver; return ;; esac
    # The Custom Tab: the image's browser loads the page, unless it first shows a screen of its own.
    flows tab-before
    probe "$PROBE" carried-by-system tab
    wait_line "carried-by-system tab done" 30
    sleep 10
    flows tab-after
    # The activity on screen: topResumedActivity from Android 12, mResumedActivity before.
    echo "tab-screen $(a shell dumpsys activity activities | tr -d '\r' |
        sed -n 's/.*\(topResumedActivity=\|mResumedActivity: \)ActivityRecord{[^ ]* [^ ]* \([^ ]*\) .*/\2/p' | head -1)" >>"$OUT/observed.txt"
    a exec-out screencap -p >"$OUT/tab.png"
    a shell input keyevent KEYCODE_HOME
    carried_resolver
}

carried_resolver() {
    case ,$PARTS, in *,resolver,*) ;; *) carried_cache; return ;; esac
    # The resolver, by Private DNS mode: off, automatic (Android's default) and strict with a provider. The reference
    # observer serves off and automatic only: strict mode's lookups wait for an encrypted connection that it never
    # carries to its end, so it would count Android's checks of the provider, not the lookups (M1's pre-registration).
    local mode modes=(off opportunistic hostname)
    [ "$OBSERVER" = advanced ] || modes=(off opportunistic)
    for mode in "${modes[@]}"; do
        if [ "$mode" = hostname ]; then a shell settings put global private_dns_specifier dns.google; fi
        a shell settings put global private_dns_mode "$mode"
        sleep 10
        echo "private-dns $mode advanced=$(a shell dumpsys activity service "$NETWORK_SERVICE" | tr -d '\r' | sed -n 's/^ *private-dns //p' | tr ' ' _)" >>"$OUT/observed.txt"
        flows_during "resolve-$mode" "carried-by-system resolve-$mode done" $((TRIALS * 6 + 120)) \
            "$PROBE" carried-by-system "resolve-$mode" --ei trials "$TRIALS"
    done
    a shell settings delete global private_dns_specifier >/dev/null
    a shell settings delete global private_dns_mode >/dev/null
    carried_cache
}

# G10's shared cache, as two parts of carried-by-system (M1's pre-registration): the probe and its peer, two UIDs,
# look the same name up, and the run reads Advanced's state around each lookup. Blocks of 6 trials alternate between
# answers as Advanced gives them ("normal") and answers with a time to live of 0 ("zero", the debug build's
# dns-uncached on); for the kind "answer" each block starts a new tunnel, a new network with an empty cache. Each
# kind's trials and Advanced's states go into cache-<kind>.txt.
carried_cache() {
    case ,$PARTS, in *,cache,*) ;; *) return 0 ;; esac
    STAGE="cache setup"
    install "$PEER_APK"
    lan_permission "$PEER"
    a shell settings put global private_dns_mode off
    sleep 5
    echo "cache private_dns_mode $(a shell settings get global private_dns_mode </dev/null | tr -d '\r')" >>"$OUT/observed.txt"
    # The nxdomain names' token, the run's own: letters and digits, under the fixed suffix .cache.gaps.example.
    local token kind block ttl j g netid previous_netid uncached blocks=$((CACHE_TRIALS / 6))
    token=$(python3 -I -c 'import secrets, string; print("".join(secrets.choice(string.ascii_lowercase + string.digits) for _ in range(8)))')
    for kind in answer nxdomain; do
        : >"$OUT/cache-$kind.txt"
        previous_netid=-
        for block in $(seq 0 $((2 * blocks - 1))); do
            STAGE="cache $kind block $block"
            ttl=$([ $((block % 2)) -eq 0 ] && echo normal || echo zero)
            if [ "$kind" = answer ] || [ "$block" -eq 0 ]; then
                # A new network: the tunnel started again, and both apps stopped, so that no app's own cache answers.
                a shell am force-stop "$PROBE"
                a shell am force-stop "$PEER"
                a shell am force-stop "$NET_PKG"
                # The old tunnel's network gone first, so that the new one is not taken for it.
                for _ in $(seq 1 20); do vpn_up || break; sleep 0.5; done
                network_start
                sleep 2
            fi
            check_alone "cache $kind block $block"
            netid=$(a shell dumpsys connectivity </dev/null | tr -d '\r' |
                sed -n 's/^.*NetworkAgentInfo *{ *network *{ *\([0-9]*\) *}.*ni *{ *\(VPN \|\[type: VPN\).*$/\1/p' | head -1)
            uncached=$(a shell dumpsys activity service "$NETWORK_SERVICE" dns-uncached "$([ "$ttl" = zero ] && echo on || echo off)" </dev/null |
                tr -d '\r' | sed -n 's/^ *dns-uncached \(on\|off\)$/\1/p' | head -1)
            quiet_check "cache-$kind-$block"
            echo "block $block ttl=$ttl netid=${netid:--} previous_netid=$previous_netid uncached=${uncached:--}" >>"$OUT/cache-$kind.txt"
            previous_netid=${netid:--}
            cache_state "start $block" >>"$OUT/cache-$kind.txt"
            for j in 0 1 2 3 4 5; do
                g=$((block * 6 + j))
                cache_lookup "$PROBE" probe "$kind" "$g" "$token"
                cache_state "probe $g" >>"$OUT/cache-$kind.txt"
                cache_lookup "$PEER" peer "$kind" "$g" "$token"
                cache_state "peer $g" >>"$OUT/cache-$kind.txt"
            done
        done
    done
    a shell dumpsys activity service "$NETWORK_SERVICE" dns-uncached off </dev/null >/dev/null
    a shell settings delete global private_dns_mode >/dev/null
}

# One lookup of a cache trial by the app $1 ($2: probe or peer): it waits for the app's line, then a grace of one
# second, so that Advanced has the lookup's flow and its owner before its state is read.
cache_lookup() {
    probe "$1" carried-by-system cache --es kind "$3" --ei trial "$4" --es token "$5" || true
    wait_line "carried-by-system cache-$3 trial=$4 who=$2 " 30 || true
    sleep 1
}

# The observer's state, each line after the label $1: a line "read"; for Advanced, three of its counters
# (owner_unknown, udp_ambiguous, udp_late, at their places in the counters line), its answers by way and its
# resolver's way (its kind only); and the observer's DNS flows, redacted as every flow is.
cache_state() {
    local dump
    dump=$(a shell dumpsys activity service "$NETWORK_SERVICE" </dev/null | tr -d '\r')
    # A line for every read, so that a read with no DNS flow yet (the reference observer has no counters) is a state.
    echo "$1 read"
    awk -v label="$1" '
        /^ *counters / { print label, "counters owner_unknown=" $6, "udp_ambiguous=" $31, "udp_late=" $32 }
        /^ *dns-answers / { sub(/^ */, ""); print label, $0 }
        /^ *dns-way / { print label, "dns-way", $2 }' <<<"$dump"
    sed -n 's/^ *flow //p' <<<"$dump" | awk -f "$ROOT/lab/redact-flows.awk" | awk -v label="$1" '$3 ~ /:(53|853)$/ { print label, "flow", $0 }'
}

short_lived() {
    install "$PROBE_APK"
    install "$NET_APK"
    lan_permission "$PROBE"
    network_start
    local step
    for step in udp-closed udp-open tcp-closed tcp-open; do
        flows_during "$step" "short-lived $step done" $((TRIALS / 5 + 120)) "$PROBE" short-lived "$step" --ei trials "$TRIALS"
    done
}

webview() {
    install "$PROBE_APK"
    install "$NETWORK_APK"
    lan_permission "$PROBE"
    network_start
    flows before
    probe "$PROBE" webview page
    wait_line "webview page loaded" 60
    sleep 5
    flows after
    # The WebView provider and its version, as Android's WebView update service names them.
    echo "webview-provider $(a shell dumpsys webviewupdate </dev/null | tr -d '\r' |
        sed -n 's/^.*Current WebView package (name, version): (\([^,]*\), \([^)]*\)).*$/\1 \2/p' | head -1)" >>"$OUT/observed.txt"
}

STAGE="$BEHAVIOUR"
"${BEHAVIOUR//-/_}"
STAGE=end
a shell cmd package list packages -U | tr -d '\r' | sort >"$OUT/uids.txt"
if ! grep -q '^Wi-Fi is disabled' <<<"$(a shell dumpsys wifi | tr -d '\r')"; then
    echo "Wi-Fi came back on during the run, so the capture missed traffic; run it again" >&2
    exit 1
fi
sleep 1
collect
kill "$LOGCAT_PID" 2>/dev/null || true
LOGCAT_PID=""
rm -f "$OUT/probe.raw"
beside after >>"$OUT/run.txt"
check_alone "at the end"
echo "alone $ALONE" >>"$OUT/run.txt"
[ "$TIMING" = no ] || echo "quiet $QUIET" >>"$OUT/run.txt"
[ -z "$SERVER_PID" ] || kill "$SERVER_PID" 2>/dev/null || true
SERVER_PID=""
stop_emulator

# The capture is the ground truth where traffic matters: what left the virtual phone, whoever sent it.
python3 -I "$ROOT/lab/capture-summary.py" "$KEEP/capture.pcap" >"$OUT/capture.txt"
echo "capture_sha256 $(sha256sum "$KEEP/capture.pcap" | cut -d' ' -f1)" >>"$OUT/run.txt"

STAGE=rows
rows_status=0
(
    flock 9
    "$ROOT/lab/gaps-tools/build.sh" >/dev/null
    java -cp "$ROOT/build/gaps-tools/classes" org.visadahyu.lab.gapstools.GapsRows row "$OUT" >"$OUT/rows.csv"
) 9>"$ROOT/build/gaps-build.lock" || rows_status=$?
# A pre-registered trigger (exit 3): the stop rule of ADR 0048, decision 4, route 2. No row; the run moves the whole
# run and its ledger line to build/gaps-hold/, which git ignores.
if [ "$rows_status" -eq 3 ]; then
    rm -f "$OUT/rows.csv"
    exit 3
fi
[ "$rows_status" -eq 0 ] || exit "$rows_status"
echo "== boot $GAPS_BOOT done: $OUT (the capture and the emulator's log: $KEEP); the emulator $SERIAL is stopped and its AVD deleted"
