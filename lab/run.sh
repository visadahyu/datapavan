#!/usr/bin/env bash
# Runs one behaviour of the lab's probe of Android's platform gaps (ADR 0048) on a fresh emulator, and
# writes its raw output and the row it gives. One command per row:
#
#   lab/run.sh <behaviour> <api> [--trials N] [--boots N] [--observer WHO] [--parts LIST] [--cores LIST] [--out DIR] [--purpose WHY]
#
#   behaviour  vpn-seen, appops-closed, proc-net, loopback, indicators, carried-by-system, short-lived,
#              webview (ADR 0048, decision 2) or one-vpn (M2, ADR 0048's amendment of 2026-12-11)
#   api        29, 30, 31, 34, 35, 36 or 37: the system image of that version named below. An image that is
#              not installed is named and the run stops: this script downloads nothing.
#   --trials   trials of a timing behaviour in each boot (short-lived, the resolver's and the cache's parts of
#              carried-by-system); 20 by default, and at least 100 over each observer's boots; the cache tries each
#              cell 8 % more, in whole blocks of 6
#   --boots    boots of the run, each a fresh emulator (M1's pre-registration, "Boots"): by default 5 of each
#              observer for a timing behaviour and 2 of each for a one-trial one; at least 2 of each observer
#   --observer advanced, reference or both: the VPN that observes each boot. "both" (the default where the reference
#              observer serves the behaviour: short-lived, loopback, the resolver's and the cache's parts) alternates
#              them by boot in the order A, R, R, A, A, R, R, A, ...; Android allows one VPN at a time
#   --parts    carried-by-system: some of its parts, comma-separated: download, tab, push, resolver, cache
#              (default all but cache; push is not run, and its row says why); one-vpn: one of slot, owner or
#              advanced, which it needs
#   --cores    the host's threads the emulator is pinned to with taskset (default 16-23)
#   --out      where the raw output goes, under build/ (default build/gaps-out/<date>-<behaviour>-api<api>), one
#              directory boot-<i> for each boot
#   --purpose  m1 (the default; m2 for one-vpn, M2's), third (a timing row's third run) or smoke (a test of the
#              tools: never promoted, the quiet gate only recorded, fewer trials and boots allowed)
#
# For each boot it creates an AVD of its own (under build/gaps-avd, apart from any other), boots it with -no-snapshot
# -wipe-data -tcpdump, installs the probe, the fixture and the boot's observer (Advanced's debug build, or the lab's
# reference observer, lab/gaps-observer) where the behaviour needs them, runs the steps, records the image's
# identity, what else ran on the machine, and the capture's SHA-256, then stops the emulator and deletes the AVD,
# also when a step fails. Each boot is this script again, as a child that the run starts (GAPS_BOOT set). Every adb command names the
# emulator's serial: a phone plugged into the machine is never touched.
#
# The run's code is fixed at its start (M1's pre-registration, "Rules for every run"): the script, its helpers and the
# built gaps tools are copied into the run's own directory under build/gaps-runs/<run>/tools, and the run, every boot
# and the rows run from that copy, whatever happens to the working tree meanwhile; run.txt records the commit
# (probe_commit, "-dirty" when lab/ had changes not committed) and the copy's digest (tools_sha256), which every boot
# records too.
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

# The repository; a run's copy of this script (below) is told it, since the copy lives under build/.
ROOT=${GAPS_ROOT:-"$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"}
# The run's copy of its tools, once it is made; the helpers come from it, or from lab/ before it exists.
TOOLS=${GAPS_TOOLS:-}
# shellcheck source=lab/gaps-lib.sh
. "${TOOLS:-$ROOT/lab}/gaps-lib.sh"
ARGS=("$@")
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
    sed -n '5,27p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2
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
PURPOSE=""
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
    one-vpn) case $PARTS in slot | owner | advanced) ;; *) usage ;; esac ;;
    *) usage ;;
esac
# The pre-registration a run is counted under: one-vpn's runs are M2's (docs/platform-gaps/M2-PREREGISTRATION.md),
# every other behaviour's M1's.
PURPOSE=${PURPOSE:-$([ "$BEHAVIOUR" = one-vpn ] && echo m2 || echo m1)}
case $BEHAVIOUR:$PURPOSE in
    one-vpn:m2 | one-vpn:smoke) ;;
    one-vpn:* | *:m2) usage ;;
    *:m1 | *:third | *:smoke) ;;
    *) usage ;;
esac
case $BEHAVIOUR:$PARTS in
    short-lived:* | carried-by-system:*resolver* | carried-by-system:*cache*) TIMING=yes ;;
    *) TIMING=no ;;
esac
# A timing behaviour runs alone, and so do indicators, a toast missed under load would read as a result, and one-vpn,
# which drives Settings and reads the notification shade.
MUST_ALONE=$TIMING
case $BEHAVIOUR in indicators | one-vpn) MUST_ALONE=yes ;; esac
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
# The boots: by default 5 of each observer for a timing behaviour and 2 for a one-trial one, alternating by boot in
# the order A, R, R, A, ...
per=$([ "$TIMING" = yes ] && echo 5 || echo 2)
BOOTS=${BOOTS:-$([ "$OBSERVER_PLAN" = both ] && echo $((2 * per)) || echo "$per")}
case $BOOTS in '' | *[!0-9]* | 0) usage ;; esac
# The order A, R, R, A, ... (lab/gaps-lib.sh), Advanced first.
OBSERVERS=$(observer_plan "$OBSERVER_PLAN" "$BOOTS")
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
DATE=${GAPS_DATE:-$(date -u +%Y-%m-%dT%H:%M:%SZ)}
NAME="$(date -u +%Y%m%dT%H%M%SZ)-$BEHAVIOUR-api$API"
case $BEHAVIOUR in carried-by-system | one-vpn) NAME="$NAME-${PARTS//,/-}" ;; esac
# Every run writes under build/, never into the published runs: lab/promote.sh copies a run there after its checks.
OUT=${OUT:-$ROOT/build/gaps-out/$NAME}
case $(realpath -m "$OUT")/ in
    "$ROOT"/build/*) ;;
    *) echo "--out must be under $ROOT/build: a run reaches docs/platform-gaps/runs only through lab/promote.sh" >&2; exit 2 ;;
esac
# A boot of a run of several is this script again, a child: GAPS_BOOT ("<i>/<n>"), GAPS_OBSERVER, GAPS_ATTEMPT (the
# run's name), GAPS_APKS (the lab's apps, built once for all the boots), GAPS_TOOLS and GAPS_ROOT (the run's copy of its
# tools, and the repository), GAPS_KEEP and GAPS_STATUS (where it says how it ended: done, failed, refused, quiet-no
# or held, and why, for the run's ledger line and its stop rule) come from the run.
CHILD=${GAPS_BOOT:+yes}
[ -z "$CHILD" ] || [ -n "$TOOLS" ] || { echo "a boot runs from its run's copy of the tools (GAPS_TOOLS)" >&2; exit 2; }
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
# one-vpn's part advanced: the pinned Advanced build is the first VPN, not an observer.
[ "$BEHAVIOUR:$PARTS" != one-vpn:advanced ] || USES_ADVANCED=yes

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
        echo "$(date -u +%Y-%m-%dT%H:%M:%SZ),$ATTEMPT,$BEHAVIOUR,$API,$(case $BEHAVIOUR in carried-by-system | one-vpn) echo "${PARTS//,/+}" ;; *) echo - ;; esac),$PURPOSE,$NETWORK_SHA,$1,${detail:--}" >>"$file"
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
    # A boot that ends part-way leaves what it wrote readable for the run's trigger check (M1's pre-registration, "The
    # stop rule"): the probe's lines, the apps' UIDs and the window of flows it was reading, before the cleanup.
    [ "$status" -eq 0 ] || [ -z "$CHILD" ] || [ -z "$CLEANUP" ] || partial_output
    [ -z "$CLEANUP" ] || cleanup
    if [ -n "$CHILD" ]; then
        # A boot: the run writes the ledger's line, and holds the run, from what the boot says here.
        printf '%s\n%s\n' "${LEDGER_EVENT:-$([ "$status" -eq 0 ] && echo done || echo failed)}" \
            "${LEDGER_DETAIL:-exit $status at $STAGE}" >"$GAPS_STATUS"
        return
    fi
    case $status:$LEDGER_EVENT in
        *:refused | *:quiet-no) ledger "$LEDGER_EVENT" "$LEDGER_DETAIL" ;;
        *:held | 3:*) ledger held "decision 4: ${LEDGER_DETAIL:-see the run in build/gaps-hold}" "$ROOT/build/gaps-hold/ledger.csv" ;;
        0:*) ledger done "${LEDGER_DETAIL:-rows in build}" ;;
        *) ledger failed "exit $status at $STAGE${LEDGER_DETAIL:+; $LEDGER_DETAIL}" ;;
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

# The digest of a copy of the tools ($1): the SHA-256 of its files' sums, in byte order of their paths.
tools_digest() {
    (cd "$1" && find . -type f -print0 | LC_ALL=C sort -z | xargs -0 sha256sum) | sha256sum | cut -d' ' -f1
}
# The commit the run's tools came from, "-dirty" when lab/, the UI helpers or a pre-registration (M1's, M2's) had
# changes not committed.
probe_commit() {
    local commit
    commit=$(git -C "$ROOT" rev-parse --short=12 HEAD)
    [ -z "$(git -C "$ROOT" status --porcelain -- lab scripts/adb-ui.sh docs/platform-gaps/M1-PREREGISTRATION.md \
        docs/platform-gaps/M2-PREREGISTRATION.md)" ] || commit="$commit-dirty"
    echo "$commit"
}

# one-vpn's lab apps, as run.txt records them: "lab_apk_sha256 <file> <sha256>" for each APK the run built (M2).
lab_apks() {
    local apk
    for apk in gaps-probe gaps-probe-reader29 gaps-probe-visible gaps-observer gaps-observer-peer; do
        [ ! -f "$1/$apk.apk" ] || echo "lab_apk_sha256 $apk.apk $(sha256sum "$1/$apk.apk" | cut -d' ' -f1)"
    done
}

# The run's first step: the lab's apps and the gaps tools built once, under the build lock, and copied with this script
# and its helpers into the run's own tools; then the run starts again from that copy, which every boot runs too.
if [ -z "$CHILD" ] && [ -z "$TOOLS" ]; then
    [ ! -e "$OUT" ] || refuse "$OUT exists already: a run writes into a directory of its own"
    STAGE=build
    mkdir -p "$KEEP/apks" "$KEEP/tools"
    (
        flock 9
        cp "$("$ROOT/lab/gaps-probe/build.sh" | tail -1)" "$KEEP/apks/gaps-probe.apk"
        cp "$("$ROOT/lab/gaps-probe/build.sh" --peer | tail -1)" "$KEEP/apks/gaps-probe-peer.apk"
        cp "$("$ROOT/lab/gaps-fixture/build.sh" | tail -1)" "$KEEP/apks/gaps-fixture.apk"
        cp "$("$ROOT/lab/gaps-observer/build.sh" | tail -1)" "$KEEP/apks/gaps-observer.apk"
        if [ "$BEHAVIOUR" = one-vpn ]; then
            # M2's second lab VPN and the probe's two readers.
            cp "$("$ROOT/lab/gaps-observer/build.sh" --peer | tail -1)" "$KEEP/apks/gaps-observer-peer.apk"
            cp "$("$ROOT/lab/gaps-probe/build.sh" --reader29 | tail -1)" "$KEEP/apks/gaps-probe-reader29.apk"
            cp "$("$ROOT/lab/gaps-probe/build.sh" --visible | tail -1)" "$KEEP/apks/gaps-probe-visible.apk"
        fi
        "$ROOT/lab/gaps-tools/build.sh" >/dev/null
        rm -rf "$KEEP/tools/classes"
        cp -a "$ROOT/build/gaps-tools/classes" "$KEEP/tools/classes"
    ) 9>"$ROOT/build/gaps-build.lock"
    cp "$ROOT/lab/run.sh" "$ROOT/lab/gaps-lib.sh" "$ROOT/lab/redact-flows.awk" "$ROOT/lab/server.py" "$ROOT/lab/capture-summary.py" \
        "$ROOT/scripts/adb-ui.sh" "$KEEP/tools/"
    trap - EXIT
    GAPS_ROOT=$ROOT GAPS_TOOLS="$KEEP/tools" GAPS_DATE=$DATE exec "$KEEP/tools/run.sh" "${ARGS[@]}" --out "$OUT"
fi

# The run: its boots, one after the other, each a child of this script's copy on a fresh emulator, then the rows of
# them all (GapsRows). The lab's apps were built once, so that every boot installs the same APKs.
if [ -z "$CHILD" ]; then
    [ ! -e "$OUT" ] || refuse "$OUT exists already: a run writes into a directory of its own"
    mkdir -p "$OUT"
    OUT=$(cd "$OUT" && pwd)
    TOOLS_SHA=$(tools_digest "$TOOLS")
    {
        echo "behaviour $BEHAVIOUR"
        echo "android $ANDROID"
        echo "api $API"
        echo "date $DATE"
        echo "probe_commit $(probe_commit)"
        echo "tools_sha256 $TOOLS_SHA"
        echo "purpose $PURPOSE"
        echo "trials $([ "$TIMING" = yes ] && echo "$TRIALS" || echo 1)"
        echo "boots $BOOTS"
        echo "observers $OBSERVERS"
        case $BEHAVIOUR in carried-by-system | one-vpn) echo "parts $PARTS" ;; esac
        case ,$PARTS, in *,cache,*) [ "$BEHAVIOUR" != carried-by-system ] || echo "cache_trials $CACHE_TRIALS" ;; esac
        if [ "$NETWORK_SHA" != - ]; then
            echo "network_apk_sha256 $NETWORK_SHA"
            echo "network_built_from $NETWORK_FROM"
        fi
        ! grep -q reference <<<"$OBSERVERS" || echo "observer_apk_sha256 $(sha256sum "$KEEP/apks/gaps-observer.apk" | cut -d' ' -f1)"
        [ "$BEHAVIOUR" != one-vpn ] || lab_apks "$KEEP/apks"
        echo "run runs/$(basename "$OUT")"
    } >"$OUT/run.txt"
    # The stop rule (ADR 0048, decision 4, route 2; M1's pre-registration): the whole run, with no row, into
    # build/gaps-hold/, and its ledger line there, never in the public ledger.
    hold() {
        rm -f "$OUT/rows.csv"
        mkdir -p "$ROOT/build/gaps-hold"
        mv "$OUT" "$ROOT/build/gaps-hold/$ATTEMPT"
        LEDGER_EVENT=held
        LEDGER_DETAIL="$1; the run is in build/gaps-hold/$ATTEMPT"
        echo "== stopped: a pre-registered trigger held ($1); the run is in build/gaps-hold/$ATTEMPT, with no row (ADR 0048, decision 4)" >&2
        exit 3
    }
    i=0
    for who in ${OBSERVERS//,/ }; do
        i=$((i + 1))
        try=0
        while :; do
            try=$((try + 1))
            STAGE="boot $i of $BOOTS ($who)"
            echo "== boot $i of $BOOTS, observed by $(observer_words "$who")$([ "$try" -eq 1 ] || echo ", made again ($try)")"
            status=0
            rm -f "$OUT/boot-$i.status"
            args=("$BEHAVIOUR" "$API" --trials "$TRIALS" --parts "$PARTS" --cores "$CORES" --purpose "$PURPOSE" --out "$OUT/boot-$i")
            GAPS_BOOT="$i/$BOOTS" GAPS_OBSERVER=$who GAPS_ATTEMPT=$ATTEMPT GAPS_APKS="$KEEP/apks" GAPS_KEEP="$KEEP/boot-$i" \
                GAPS_ROOT=$ROOT GAPS_TOOLS=$TOOLS GAPS_STATUS="$OUT/boot-$i.status" "$TOOLS/run.sh" "${args[@]}" || status=$?
            event=$(sed -n 1p "$OUT/boot-$i.status" 2>/dev/null || true)
            detail=$(sed -n 2p "$OUT/boot-$i.status" 2>/dev/null || true)
            rm -f "$OUT/boot-$i.status"
            if [ "$status" -eq 0 ] && [ "$event" != held ]; then break; fi
            [ "$status" -ne 0 ] || status=3
            # A trigger in the boot's rows: the boot says so in its status, and with exit 3.
            [ "$event" != held ] && [ "$status" -ne 3 ] || hold "boot $i of $BOOTS ($who): ${detail:-its rows}"
            # A boot that ended part-way: the triggers of what it wrote, before any line of the public ledger.
            if [ -d "$OUT/boot-$i" ]; then
                check=0
                java -cp "$TOOLS/classes" org.visadahyu.lab.gapstools.GapsRows triggers "$OUT/boot-$i" >/dev/null 2>"$KEEP/boot-$i.triggers" || check=$?
                [ "$check" -ne 3 ] || hold "boot $i of $BOOTS ($who), which ended part-way: $(tail -1 "$KEEP/boot-$i.triggers")"
                [ "$check" -eq 0 ] || detail="$detail; what it wrote could not all be read for triggers"
            fi
            # A boot that was not quiet is made again, at most twice (M1's pre-registration, "The quiet gate"): the
            # boot that was not quiet stays under build/gaps-runs, out of the run, and has its ledger line.
            if [ "$event" = quiet-no ] && [ "$try" -lt 3 ]; then
                ledger quiet-no "boot $i of $BOOTS ($who): $detail; made again"
                mkdir -p "$KEEP/not-quiet"
                mv "$OUT/boot-$i" "$KEEP/not-quiet/boot-$i-try-$try"
                [ ! -d "$KEEP/boot-$i" ] || mv "$KEEP/boot-$i" "$KEEP/not-quiet/boot-$i-try-$try-kept"
                continue
            fi
            case $event in
                refused | quiet-no) LEDGER_EVENT=$event; LEDGER_DETAIL="boot $i of $BOOTS ($who): $detail" ;;
                *) STAGE="boot $i of $BOOTS ($who): ${detail:-exit $status}" ;;
            esac
            exit "$status"
        done
    done
    STAGE=rows
    rows_status=0
    java -cp "$TOOLS/classes" org.visadahyu.lab.gapstools.GapsRows row "$OUT" >"$OUT/rows.csv" 2>"$KEEP/rows.err" || rows_status=$?
    cat "$KEEP/rows.err" >&2
    [ "$rows_status" -ne 3 ] || hold "the run's rows: $(tail -1 "$KEEP/rows.err")"
    if [ "$rows_status" -ne 0 ]; then
        # The rows refused (a gate, the boots' bookkeeping): the triggers of what the boots wrote all the same.
        check=0
        java -cp "$TOOLS/classes" org.visadahyu.lab.gapstools.GapsRows triggers "$OUT" >/dev/null 2>"$KEEP/run.triggers" || check=$?
        [ "$check" -ne 3 ] || hold "the run's boots: $(tail -1 "$KEEP/run.triggers")"
        rm -f "$OUT/rows.csv"
        LEDGER_DETAIL="the rows refused: $(tail -1 "$KEEP/rows.err")"
        exit "$rows_status"
    fi
    cat "$OUT/rows.csv"
    echo "== done: $OUT, $BOOTS boots (the captures, the emulators' logs and the run's tools: $KEEP); every emulator is stopped and its AVD deleted"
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
[ "$MUST_ALONE" = no ] || [ "$running" -eq 0 ] || refuse "$([ "$TIMING" = yes ] && echo "a timing behaviour" || echo "$BEHAVIOUR") runs alone, and $running emulator(s) run"
case $BEHAVIOUR in
    carried-by-system | short-lived | webview)
        ! grep -qE "[:.](8792|8793)\s" <<<"$(ss -ltn)" && ! grep -qE "[:.]8796\s" <<<"$(ss -lun)" ||
            refuse "the lab's server's ports (8792, 8793, 8796) are in use: another run uses them" ;;
esac

# The quiet gate of a timing run (M1's pre-registration): the one-minute load at most 2.0 before boot, and the
# processes other than the run's own at most 100 % of one thread, in two samples in a row. The run's own: the
# emulator and its children, this script and all it started (adb's calls, the lab's server, logcat). The adb server is
# not: it serves every device on the machine, another lane's phone too, so its use counts as the others'. A sample is
# the CPU those others used over one second, read from /proc.
QUIET=yes
EMU_PID=""
quiet_sample() {
    python3 -I - "$$" "${EMU_PID:-0}" <<'PY'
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
# quiet_within, the thresholds, is lab/gaps-lib.sh's.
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
# at the end, and recorded for every run; a timing run, or one of indicators, that is not alone stops (ADR 0048,
# decision 7; M1's pre-registration).
ALONE=$([ "$running" -eq 0 ] && echo yes || echo no)
check_alone() {
    local others
    others=$(pgrep -af '^[^ ]*qemu-system' | grep -vc -- "-avd $AVD " || true)
    [ "${others:-0}" -eq 0 ] && return 0
    ALONE=no
    [ "$MUST_ALONE" = no ] || { echo "another emulator runs ($1), and this run must run alone: run it again" >&2; exit 1; }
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
# "am start -W" on this emulator, bounded at 120 s (lab/gaps-lib.sh's start_w_within): past it the step fails, as any
# failed step does, and the boot with it.
start_w() { start_w_within 120 "$ADB" "$SERIAL" "$@"; }

stop_emulator() {
    [ -n "$EMU_PID" ] || return 0
    [ -z "$IDENTIFIED" ] || a emu kill >/dev/null 2>&1 || true
    for _ in $(seq 1 30); do kill -0 "$EMU_PID" 2>/dev/null || break; sleep 1; done
    kill "$EMU_PID" 2>/dev/null || true
    sleep 2
    kill -9 "$EMU_PID" 2>/dev/null || true
    EMU_PID=""
}
# What a boot that ends part-way leaves for the run's trigger check: the probe's lines so far, the apps' UIDs while
# the emulator still answers, and each window of flows it was reading, redacted as every flow is. Best effort: nothing
# here may stop the cleanup that follows.
partial_output() {
    set +e
    [ ! -f "$OUT/probe.raw" ] || ! declare -F collect >/dev/null || collect
    if [ ! -s "$OUT/uids.txt" ] && [ -n "$IDENTIFIED" ] && [ -n "$EMU_PID" ]; then
        timeout 20 "$ADB" -s "$SERIAL" shell cmd package list packages -U </dev/null 2>/dev/null | tr -d '\r' | sort >"$OUT/uids.tmp"
        if [ -s "$OUT/uids.tmp" ]; then mv "$OUT/uids.tmp" "$OUT/uids.txt"; else rm -f "$OUT/uids.tmp"; fi
    fi
    local tmp label
    for tmp in "$OUT"/flows-*.tmp; do
        [ -f "$tmp" ] || continue
        label=${tmp##*/flows-}
        label=${label%.tmp}
        [ -f "$OUT/flows-$label.before" ] && [ ! -f "$OUT/flows-$label.txt" ] || continue
        new_flows "$OUT/flows-$label.before" <"$tmp" | awk -f "$TOOLS/redact-flows.awk" >"$OUT/flows-$label.txt"
    done
    set -e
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
    echo "probe_commit $(probe_commit)"
    echo "tools_sha256 $(tools_digest "$TOOLS")"
    echo "purpose $PURPOSE"
    echo "trials $([ "$TIMING" = yes ] && echo "$TRIALS" || echo 1)"
    echo "boot $GAPS_BOOT"
    [ "$OBSERVED" = no ] || echo "observer $OBSERVER"
    case $BEHAVIOUR in carried-by-system | one-vpn) echo "parts $PARTS" ;; esac
    case ,$PARTS, in *,cache,*) [ "$BEHAVIOUR" != carried-by-system ] || echo "cache_trials $CACHE_TRIALS" ;; esac
    [ "$BEHAVIOUR" != one-vpn ] || lab_apks "$GAPS_APKS"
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
# The Connectivity module's package and version code (its APEX, com.android.tethering or Google's
# com.google.android.tethering, from Android 11; "none" before), and the build id: M2's covariates, for every boot. A read
# that fails records "none" and never fails the boot: they are covariates, not gates (an M1 boot runs this too).
{
    module=$(a shell pm list packages --apex-only --show-versioncode </dev/null 2>/dev/null | tr -d '\r' |
        sed -n 's/^package:\(com\.[a-z.]*tethering\) versionCode:\([0-9]*\)$/\1@\2/p' | sed -n 1p) || module=""
    echo "connectivity_module ${module:-none}"
    build_id=$(a shell getprop ro.build.id </dev/null 2>/dev/null | tr -d '\r') || build_id=""
    echo "build_id ${build_id:-none}"
} >>"$OUT/run.txt"

# The lab's server, for the behaviours that send to it; its ports are fixed in the probe, so one run at a
# time uses it.
case $BEHAVIOUR in
    carried-by-system | short-lived | webview)
        python3 -I "$TOOLS/server.py" "$OUT/server.log" &
        SERVER_PID=$!
        for _ in $(seq 1 10); do grep -q ready "$OUT/server.log" 2>/dev/null && break; sleep 0.5; done
        grep -q ready "$OUT/server.log" || { echo "the lab's server did not start" >&2; exit 1; } ;;
esac

# The probe's and the fixture's lines, streamed from logcat for the whole run into probe.raw: nothing is
# cleared, so no line falls between a read and a clear. collect writes probe.log from it. one-vpn also streams the lab
# VPNs' lines (GapsObserver) and the readers' start lines (GapsReader); each tag's lines are told apart by how they begin
# (the probe's by its behaviour, the observers' by "vpn pkg=" or "observer ", the readers' by "package=").
LOG_TAGS=(GapsProbe:I GapsFixture:I)
[ "$BEHAVIOUR" != one-vpn ] || LOG_TAGS+=(GapsObserver:I GapsReader:I)
a logcat -b main -c
a logcat -v raw -s "${LOG_TAGS[@]}" >"$OUT/probe.raw" 2>/dev/null &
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
    start_w -f 0x10008000 -n "$app/org.visadahyu.lab.gapsprobe.GapsProbe" \
        --es behaviour "$behaviour" --es step "$step" "$@" >/dev/null
}
# The same, without waiting for the screen: for a step whose process may end before its screen is drawn.
probe_nowait() {
    local app=$1 behaviour=$2 step=$3
    shift 3
    a shell am start -f 0x10008000 -n "$app/org.visadahyu.lab.gapsprobe.GapsProbe" \
        --es behaviour "$behaviour" --es step "$step" "$@" >/dev/null
}
# Starts the fixture with the reads $1 and confirms its screen, as the maintainer would on a lab phone.
fixture() {
    start_w -f 0x10008000 -n "$FIXTURE/org.visadahyu.lab.gapsfixture.GapsFixture" --es reads "$1" >/dev/null
    wait_line "fixture waiting confirm" 30
    tap_on "${FIXTURE//./\\.}" Confirm || { echo "the fixture's Confirm button was not found" >&2; return 1; }
}
# The screens the run drives by a tap: Android's Settings and PermissionController (M1's pre-registration, "G4's
# groups"), and the fixture's own.
SETTINGS_SCREENS='com\.android\.settings|com\.(google\.)?android\.permissioncontroller'
# Taps the text $2, only while the app on top of the screen is one of $1 (an extended regular expression of
# packages): a tap never reaches another app's screen, such as a dialog that came up meanwhile.
tap_on() {
    local dump top
    dump=$(a shell dumpsys activity activities </dev/null | tr -d '\r') || dump=""
    top=$(resumed_package <<<"$dump")
    if ! grep -qxE "$1" <<<"$top"; then
        echo "tap_on: the screen on top is ${top:-nobody}'s, not one of $1: \"$2\" was not tapped" >&2
        return 1
    fi
    (. "$TOOLS/adb-ui.sh" && tap_text "$2")
}
# Every grant the boot's steps make, "<package>:<what>" each time it is made, in order (a permission, or a VPN app's
# ACTIVATE_VPN consent), which one-vpn's special_access line lists at the boot's end (M2's pre-registration).
RUN_GRANTS=()
run_grant() {
    RUN_GRANTS+=("$1:$2")
}
lan_permission() {
    [ "$SDK_INT" -lt 37 ] || { a shell pm grant "$1" android.permission.ACCESS_LOCAL_NETWORK; run_grant "$1" ACCESS_LOCAL_NETWORK; }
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
    run_grant "$NET_PKG" ACTIVATE_VPN
    # The reference observer holds no permission to grant: it opens no socket.
    [ "$OBSERVER" = reference ] || lan_permission "$ADVANCED"
    # Right after boot the first start can be lost: it is sent again, up to three times.
    local try
    for try in 1 2 3; do
        if [ "$OBSERVER" = reference ]; then
            # Without -W: its screen finishes before it draws, and on Android 11 "am start -W" then waits for ever
            # (the smoke run of 2026-11-29); the loop below waits for the tunnel instead.
            a shell am start -n "$NET_PKG/$NET_SCREEN" --es routes "$ROUTES" --es apps "$APPS" >/dev/null
        else
            start_w -n "$NET_PKG/$NET_SCREEN" --ez start true >/dev/null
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
        awk -f "$TOOLS/redact-flows.awk" >"$OUT/flows-$1.txt"
}
# Starts the probe's step and reads the network part's flows every few seconds until the line $2 shows (at most $3
# seconds): a step of many flows could push its first ones out of the 512 the network part keeps. flows-$1.txt gets the
# flows of the step's window only, those listed before it left out. The probe's arguments follow $3. A caller may name
# a function in WINDOW_OPEN, run inside the window before the probe's step: what it makes the system do is in the window.
flows_during() {
    local label=$1 line=$2 seconds=$3
    shift 3
    a shell dumpsys activity service "$NETWORK_SERVICE" | tr -d '\r' | sed -n 's/^ *flow //p' >"$OUT/flows-$label.before"
    check_alone "before $label"
    quiet_check "before-$label"
    "${WINDOW_OPEN:-true}"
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
    # New by identity, not by whole line: a flow whose outcome or count moved over the window is not a new flow.
    new_flows "$OUT/flows-$1.before" <"$OUT/flows-$1.tmp" | awk -f "$TOOLS/redact-flows.awk" >"$OUT/flows-$1.txt"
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
    # which it reads when its tunnel starts. Debug builds let adb write into the app's files: an earlier build's plain
    # file, which the network process reads into its section of the settings sealed under key A (W9, part 3b).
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
    # Without -W: the probe's startInstrumentation stops its own process, at times before its screen is drawn (the
    # hang above); the loop below waits for the step's word instead.
    probe_nowait "$PROBE" appops-closed self-instrument --es as "$1" || true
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
                [ "$view" = state ] || [ "$SDK_INT" -ge 31 ] || continue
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
        [ "$SDK_INT" -ge 31 ] || echo "appops-history none (Android $ANDROID's dumpsys appops has no history view: --history comes in Android 12)"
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
# A dump of the screen into $1; uiautomator dump may write nothing, so it is tried up to three times, and it fails
# after the third: the caller records the screen as unknown, "(no dump)", which GapsRows never reads as a page.
dump_to() {
    local _
    for _ in 1 2 3; do
        a shell "rm -f /sdcard/gaps-ui.xml; uiautomator dump /sdcard/gaps-ui.xml" </dev/null >/dev/null 2>&1 || true
        a shell cat /sdcard/gaps-ui.xml </dev/null >"$1" 2>/dev/null || : >"$1"
        grep -q '<hierarchy' "$1" && return 0
        sleep 1
    done
    return 1
}
# The privacy dashboard from its start, in a task of its own, so that no page of an earlier read is on top.
dashboard_open() {
    start_w -f 0x10008000 -a android.intent.action.REVIEW_PERMISSION_USAGE </dev/null >/dev/null
    sleep 3
}
# The dashboard's lists as "title: summary" pairs: its main page (location, camera, microphone) and "See other
# permissions", scrolled. $1 names the screenshot of the main page, if one is wanted.
dashboard_list() {
    local i failed=no
    dashboard_open
    dump_to "$OUT/dashboard-1.xml" || failed=yes
    [ -z "${1:-}" ] || a exec-out screencap -p >"$OUT/screens/$1.png"
    if tap_on "$SETTINGS_SCREENS" "See other permissions" >/dev/null; then
        sleep 2
        for i in 2 3 4 5 6; do
            dump_to "$OUT/dashboard-$i.xml" || failed=yes
            (. "$TOOLS/adb-ui.sh" && swipe_up) >/dev/null
        done
    fi
    screen_pairs "$OUT"/dashboard-*.xml
    # A list whose dump failed is read as far as it went, and says so.
    [ "$failed" = no ] || echo "(no dump)"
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
        if [ "$group" != Microphone ] && ! tap_on "$SETTINGS_SCREENS" "See other permissions" >/dev/null 2>&1; then
            echo "group-$label $group | (no page: See other permissions not found, or not on Android's screens)" >>"$OUT/observed.txt"
            continue
        fi
        sleep 2
        if ! tap_on "$SETTINGS_SCREENS" "$group" >/dev/null 2>&1; then
            echo "group-$label $group | (no page: the group was not found, or not on Android's screens)" >>"$OUT/observed.txt"
            continue
        fi
        sleep 3
        local dumped=yes
        dump_to "$OUT/group-1.xml" || dumped=no
        (. "$TOOLS/adb-ui.sh" && swipe_up) >/dev/null
        dump_to "$OUT/group-2.xml" || dumped=no
        if [ "$dumped" = yes ]; then
            screen_texts "$OUT"/group-*.xml | sed "s/^/group-$label $group | /" >>"$OUT/observed.txt"
        else
            # A page only half read could miss the fixture's name: the whole page is unknown.
            echo "group-$label $group | (no dump)" >>"$OUT/observed.txt"
        fi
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

# Sets Private DNS to RESOLVE_MODE (strict mode with dns.google, which the lab never serves), waits for it to settle,
# and records what Advanced reads of it.
private_dns_set() {
    if [ "$RESOLVE_MODE" = hostname ]; then a shell settings put global private_dns_specifier dns.google; fi
    a shell settings put global private_dns_mode "$RESOLVE_MODE"
    sleep 10
    echo "private-dns $RESOLVE_MODE advanced=$(a shell dumpsys activity service "$NETWORK_SERVICE" | tr -d '\r' | sed -n 's/^ *private-dns //p' | tr ' ' _)" >>"$OUT/observed.txt"
}

carried_resolver() {
    case ,$PARTS, in *,resolver,*) ;; *) carried_cache; return ;; esac
    # The resolver, by Private DNS mode: off, automatic (Android's default) and strict with a provider. The reference
    # observer serves off and automatic only: strict mode's lookups wait for an encrypted connection that it never
    # carries to its end, so it would count Android's checks of the provider, not the lookups (M1's pre-registration).
    # Strict mode is set inside its window (M1's pre-registration, correction of 2026-12-13): the system then tries its
    # provider in the window, the control its row reads. Set before, as until then, the try could end before the window
    # opened, and Android tries a failed provider again on its own schedule. The probe's lookups start after it, as before.
    local mode modes=(off opportunistic hostname) WINDOW_OPEN RESOLVE_MODE
    [ "$OBSERVER" = advanced ] || modes=(off opportunistic)
    for mode in "${modes[@]}"; do
        RESOLVE_MODE=$mode
        WINDOW_OPEN=
        if [ "$mode" = hostname ]; then WINDOW_OPEN=private_dns_set; else private_dns_set; fi
        flows_during "resolve-$mode" "carried-by-system resolve-$mode done" $((TRIALS * 6 + 120)) \
            "$PROBE" carried-by-system "resolve-$mode" --ei trials "$TRIALS"
    done
    a shell settings delete global private_dns_specifier >/dev/null
    a shell settings delete global private_dns_mode >/dev/null
    carried_cache
}

# Asks Advanced's debug build for answers with a time to live of 0 ($1 zero) or as it gives them ($1 normal), and
# prints its echo, on or off, or - with none.
uncached_set() {
    local echoed
    echoed=$(a shell dumpsys activity service "$NETWORK_SERVICE" dns-uncached "$([ "$1" = zero ] && echo on || echo off)" </dev/null |
        tr -d '\r' | sed -n 's/^ *dns-uncached \(on\|off\)$/\1/p' | head -1)
    echo "${echoed:--}"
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
    # A gate of the part (M1's pre-registration): Private DNS off, read back, so that every lookup goes to the observer's
    # DNS address; otherwise the boot fails here, before any trial.
    local mode
    mode=$(a shell settings get global private_dns_mode </dev/null | tr -d '\r')
    echo "cache private_dns_mode $mode" >>"$OUT/observed.txt"
    [ "$mode" = off ] || { echo "Private DNS reads '$mode', not off: the cache part does not run" >&2; return 1; }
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
            # The VPN's network, as Android 12 and later and as Android 10 and 11 print it (lab/gaps-lib.sh).
            netid=$(a shell dumpsys connectivity </dev/null | tr -d '\r' | vpn_netid)
            uncached=$(uncached_set "$ttl")
            quiet_check "cache-$kind-$block"
            echo "block $block ttl=$ttl netid=${netid:--} previous_netid=$previous_netid uncached=${uncached:--}" >>"$OUT/cache-$kind.txt"
            previous_netid=${netid:--}
            cache_state "start $block" >>"$OUT/cache-$kind.txt"
            for j in 0 1 2 3 4 5; do
                g=$((block * 6 + j))
                # The time to live asked again before each trial, its echo with the trial (M1's pre-registration,
                # correction of 2026-12-13): Advanced's own settings (the network beneath's proxy, the tunnels, a chain)
                # set it again when they change, as when a new network settles, which once undid a block's setting.
                echo "probe $g uncached $(uncached_set "$ttl")" >>"$OUT/cache-$kind.txt"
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
# (owner_unknown, udp_ambiguous, udp_late, at their places 4, 29 and 30 of the 86 that core/net's engine lists, read
# only from a counters line of that length, and its length always), its answers by way and its resolver's way (its kind
# only); for the reference observer, its tunnel's liveness ("running" and the "since" of its start); and the observer's
# DNS flows, redacted as every flow is.
COUNTERS_LEN=86
cache_state() {
    local dump
    dump=$(a shell dumpsys activity service "$NETWORK_SERVICE" </dev/null | tr -d '\r')
    # A line for every read, so that a read with no DNS flow yet (the reference observer has no counters) is a state.
    echo "$1 read"
    awk -v label="$1" -v want="$COUNTERS_LEN" '
        /^ *counters / {
            if (NF - 1 == want) print label, "counters length=" NF - 1, "owner_unknown=" $6, "udp_ambiguous=" $31, "udp_late=" $32
            else print label, "counters length=" NF - 1
        }
        /^ *dns-answers / { sub(/^ */, ""); print label, $0 }
        /^ *dns-way / { print label, "dns-way", $2 }
        /^ *running (true|false)$/ { running = $2 }
        /^ *observer .*since=/ { if (match($0, /since=[0-9]+/)) since = substr($0, RSTART + 6, RLENGTH - 6) }
        END { if (running != "") print label, "observer running=" running, "since=" (since == "" ? "-" : since) }' <<<"$dump"
    sed -n 's/^ *flow //p' <<<"$dump" | awk -f "$TOOLS/redact-flows.awk" | awk -v label="$1" '$3 ~ /:(53|853)$/ { print label, "flow", $0 }'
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

# --- one-vpn (M2: ADR 0048's amendment of 2026-12-11) ------------------------------------------------------------------
# Two VPNs of the lab's own, A (lab/gaps-observer) and B (its peer, build.sh --peer), and the probe as the app whose
# lookups show which tunnel carries it, in three parts, each a run of its own and each part in boots of its own:
# - slot: steps 1 to 7 (A up; B prepares; B establishes; B stops; A always-on, then B prepares, establishes and stops;
#   the same with lockdown; the user moving always-on from A to B, without and with lockdown), in two variants, B given
#   consent at the start (bstart) and only at step 2 (blater), while the probe's watcher of consent changes runs;
#   between them always-on is turned off on the same screen and B's consent set back to the default;
# - owner: what the probe (target 37), its reader built for target 29 and the control reader that names both lab VPNs
#   in its <queries> read of the VPN's owner, with no VPN, then A alone, then with B installed and consented, A's tunnel
#   taking the lab's apps and then every app, then A's consent set back to the default and given again while the
#   probe's watcher runs (B still installed and consented), then A always-on without and with lockdown;
# - advanced: the pinned Advanced build, its onboarding run to its end and its lock open (the debug builds' files, as the
#   project's own checks set them: scripts/adb-ui.sh's profile_off, recorded), as the first VPN, and B taking the slot
#   from it; then B stopped, so that no other VPN is up, Advanced's screen opened again as the user opens it, its Start
#   ("Turn on") tapped, and the dialog that follows read by its test tag and its words.
# Always-on is set as a user sets it, on Android's own VPN screen (the gear of the app's row, then its switches), tapping
# only Settings' screens and accepting only Settings' own confirmations (an AlertDialog's positive button); where that
# screen cannot be driven, "settings put secure" and a reboot without wipe instead, recorded so. The run grants no
# special access: no GET_APP_OPS_STATS, no hidden_api_policy; run.txt's "special_access" line reads both at the end,
# and lists every grant the boot's steps made, each time it was made (run_grants: the probe's ACCESS_LOCAL_NETWORK on
# Android 17 in the part slot, Advanced's on 17 in the part advanced, and each VPN app's ACTIVATE_VPN consent).
# The probe's watcher (vpn-watch: VPN consent changes by package, VPN networks' availability) runs from the boot's start
# to its end, started again after a reboot. The device's time is recorded at each step's start and end ("time"), so
# that GapsOneVpn places each of the watcher's lines in a window by its own time=, not by when it was collected.
#
# Output: one-vpn-<part>.txt in the boot's directory, one fact per line, written as the boot goes, so that a boot that
# ends part-way keeps what it read. Each line is "<label> <kind> <fields>"; a field is key=value with no space, except
# that the last field of a "log-*", "shade-text", "shade-desc", "screen-text" and "dialog-text" line is the rest of the
# line as read.
#   <label>  the read or step it belongs to, [a-z0-9-]+: "boot" for the boot's set-up; slot's "<variant>-s<n>-<what>"
#            (variant bstart or blater, n 0 to 7, "s7l" for step 7 with lockdown, "reset" between variants); owner's
#            "o<n>-<set-up>"; advanced's "a<n>-<what>"; "end" for the lines after the last read
#   setup <what> <key=value...>   what the run did: install, consent, grant, watch, start, prepare, establish, stop,
#            screen (a switch on Android's VPN page: app, switch, want, before, after), dialog (title, message, the
#            positive button tapped), page (Android's VPN page not reached: why), always-on (app, lockdown,
#            method=screen|settings-put), always-off, reboot, reader (a reader's step that did not end); in the part
#            advanced: advanced-ready (onboarding and the lock, how and as read back), advanced-screen (onboarding=,
#            lock= on Advanced's screen), before-start (the VPN networks up before Start: vpn=none or their holders),
#            tap (Advanced's Start: answer=tapped|not-tapped)
#   time start=<ms|-> res=<ms|s|none>, time end=...   the device's time at the step's start and at its end (lab/gaps-lib.sh's
#            device_ms), "boot" ending before the first step
#   settings always_on_vpn_app=<v> always_on_vpn_lockdown=<v>   read back over adb ("null" when unset)
#   dumpsys-vpn netid=<n> state=<s> owner=<uid|-> extra=<w|->   each VPN NetworkAgentInfo of dumpsys connectivity
#            (lab/gaps-lib.sh's vpn_agents), or "dumpsys-vpn none"; uids.txt maps a UID to its package
#   observer-state pkg=<p> running=<true|false|absent> fd_open=<true|false|->   the lab VPN's own dump
#   log-probe|log-watch|log-observer|log-reader|log-lookup|log-other <line>   the apps' lines logged since the previous
#            read, as logged: the readers' vpn-owner lines (their step "<label>.<probe|reader29|visible>"), the watcher's,
#            the lab VPNs' ("vpn pkg=<package> ..."), the readers' start lines, the probe's lookups
#   lookup trial=<n> name=<name> reached=<package,...|none> answer=<address|none|refused|-> ms=<m|-> error=<word|->
#            the probe's lookup of a fresh reserved name, the lab VPNs whose flows hold it, and the probe's own answer,
#            its time and its error (the resolver's exception, as one word)
#   lookup-flow pkg=<package> <flow>   such a flow, redacted as every flow is (lab/redact-flows.awk)
#   shade-text <text>   a text of the notification shade, Android's own screen, as a dump shows it (slot, advanced)
#   notification pkg=<p> channel=<c>   a notification Android holds (dumpsys notification)
#   shade-desc <text>   a content description of the shade's dump (an icon's, as a screen reader reads it: the VPN's
#            icon is read here)
#   screen-text <text>   a text of Advanced's screen at its next start (advanced)
#   dialog tag=<other-vpn-maybe|other-vpn-up|none> answer=<dumped|no-dump>   the dialog after Advanced's Start, by its
#            test tag; dialog-text <text>, each of its texts (advanced)
#   capture state=<empty|black|black-but-bars|content> bytes=<n> file=<name>   a screen capture's state (lab/gaps-lib.sh's
#            png_state): a window that FLAG_SECURE protects, as Advanced's are, is captured black, but for the system
#            bars Android may draw over it
# The raw dumps a fact was read from (dumpsys connectivity, the screens' XML) stay under the run's build/gaps-runs.
OBSERVER_A=$OBSERVER_PKG
OBSERVER_B=$OBSERVER_PKG.peer
READER29=$PROBE.reader29
VISIBLE=$PROBE.visible
LABEL_A="Gaps observer (lab)"
LABEL_B="Gaps observer B (lab)"
OBSERVER_SCREEN=org.visadahyu.lab.gapsobserver.GapsObserver
OBSERVER_SERVICE=org.visadahyu.lab.gapsobserver.ObserverService
VPN_FILE=$OUT/one-vpn-$PARTS.txt
VPN_UI=$KEEP/vpn-ui.xml
declare -A UIDS=()
READERS=()
LOG_CURSOR=0
LOOKUP_TRIAL=0
WATCHING=no
TOKEN=""

vpn_fact() { echo "$*" >>"$VPN_FILE"; }
# The device's time at the start ($2 = start) or the end (end) of the step $1, as the apps' time= reads it.
step_time() {
    vpn_fact "$1 time $2=$(device_ms "$(a shell date +%s:%N </dev/null 2>/dev/null || true)" "$2")"
}
# The lines of probe.raw so far; and a wait of at most $3 seconds for a line holding $2 among those after line $1. Read
# whole, then searched: under pipefail, a grep -q that stops reading early fails the pipe.
raw_mark() { wc -l <"$OUT/probe.raw"; }
wait_new() {
    local _
    for _ in $(seq 1 "$3"); do
        grep -qF -- "$2" <<<"$(sed -n "$(($1 + 1)),\$p" "$OUT/probe.raw")" && return 0
        sleep 1
    done
    return 1
}
# The apps' lines logged since the last call, under the label $1, each by the tag that wrote it.
vpn_log() {
    local total
    total=$(raw_mark)
    [ "$total" -gt "$LOG_CURSOR" ] || return 0
    sed -n "$((LOG_CURSOR + 1)),${total}p" "$OUT/probe.raw" | tr -d '\r' | awk -v label="$1" '
        /^--------- / { next }
        {
            source = "other"
            if ($0 ~ /^vpn-owner /) source = "probe"
            else if ($0 ~ /^vpn-watch /) source = "watch"
            else if ($0 ~ /^(vpn pkg=|observer )/) source = "observer"
            else if ($0 ~ /^package=/) source = "reader"
            else if ($0 ~ /^carried-by-system /) source = "lookup"
            print label, "log-" source, $0
        }' >>"$VPN_FILE"
    LOG_CURSOR=$total
}
uid_of() {
    a shell cmd package list packages -U "$1" </dev/null | tr -d '\r' | sed -n "s/^package:${1//./\\.} uid:\([0-9]*\)$/\1/p"
}
# Installs the lab app $2 (an APK under the run's apks) as package $3; with $1 "may-fail", a refusal is recorded and
# the boot goes on without it (the reader for target 29, should a version refuse its target).
install_lab() {
    # The label of the install's lines: "boot", or the set-up's own ($4) for an app installed within one.
    local mode=$1 apk=$GAPS_APKS/$2.apk pkg=$3 label=${4:-boot}
    if a install --no-incremental -r "$apk" </dev/null >"$KEEP/install-$2.txt" 2>&1; then
        UIDS[$pkg]=$(uid_of "$pkg")
        vpn_fact "$label setup install pkg=$pkg uid=${UIDS[$pkg]:--}"
        return 0
    fi
    vpn_fact "$label setup install pkg=$pkg answer=refused reason=$(tr -d '\r' <"$KEEP/install-$2.txt" | tail -1 | tr ' ' _ | cut -c1-160)"
    [ "$mode" = may-fail ] || { echo "$pkg did not install (see $KEEP/install-$2.txt)" >&2; return 1; }
}
# The lab VPN $2's consent (ACTIVATE_VPN) set to $3, allow or default, as M1 gives it; read back.
consent() {
    local mode=""
    for _ in $(seq 1 10); do
        a shell appops set "$2" ACTIVATE_VPN "$3" </dev/null >/dev/null 2>&1 || true
        mode=$(a shell appops get "$2" ACTIVATE_VPN </dev/null | tr -d '\r' | sed -n 1p)
        [ "$3" != allow ] || ! grep -q 'allow' <<<"$mode" || break
        [ "$3" != default ] || grep -q 'allow' <<<"$mode" || break
        sleep 1
    done
    [ "$3" != allow ] || run_grant "$2" ACTIVATE_VPN
    vpn_fact "$1 setup consent pkg=$2 want=$3 mode=$(tr ' ' _ <<<"${mode:-none}")"
}
# The watcher of the probe, started at the boot's start and after a reboot; stopped at the boot's end.
watch_start() {
    local mark
    mark=$(raw_mark)
    probe "$PROBE" vpn-watch start || true
    if wait_new "$mark" "vpn-watch start ready" 30; then WATCHING=yes; vpn_fact "$1 setup watch answer=ready"
    else vpn_fact "$1 setup watch answer=none"; fi
}
watch_stop() {
    local mark
    [ "$WATCHING" = yes ] || return 0
    mark=$(raw_mark)
    probe "$PROBE" vpn-watch stop || true
    wait_new "$mark" "vpn-watch stop end" 30 || vpn_fact "end setup watch answer=no-end"
    WATCHING=no
}
# The lab VPN $1's screen, with the action $2 and the extras that follow; without -W: it finishes before it draws.
observer_do() {
    local pkg=$1 action=$2
    shift 2
    a shell am start -n "$pkg/$OBSERVER_SCREEN" --es action "$action" "$@" </dev/null >/dev/null
}
# Up to $2 seconds for a connected VPN network whose owner is the UID $1 (dumpsys connectivity).
vpn_owned() {
    local _
    [[ ${1:-} =~ ^[0-9]+$ ]] || return 1
    for _ in $(seq 1 "$2"); do
        grep -q "state=CONNECTED owner=$1 " <<<"$(a shell dumpsys connectivity </dev/null | tr -d '\r' | vpn_agents)" && return 0
        sleep 1
    done
    return 1
}
# The lab VPN $2 started (prepare, then establish) with its tunnel taking the apps $3 (lab or every), under the label $1.
observer_start() {
    local mark up=no
    mark=$(raw_mark)
    observer_do "$2" start --es routes lab --es apps "$3"
    wait_new "$mark" "vpn pkg=$2 establish=" 20 || true
    ! vpn_owned "${UIDS[$2]:-}" 20 || up=yes
    vpn_fact "$1 setup start pkg=$2 apps=$3 up=$up"
    [ "$up" = yes ]
}
# The lab VPN $2's VpnService.prepare, alone (it starts nothing).
observer_prepare() {
    local mark answer
    mark=$(raw_mark)
    observer_do "$2" prepare
    wait_new "$mark" "vpn pkg=$2 action=prepare prepare=" 15 || true
    answer=$(sed -n "$((mark + 1)),\$p" "$OUT/probe.raw" | tr -d '\r' | sed -n "s/^vpn pkg=${2//./\\.} action=prepare prepare=\([a-z-]*\) .*/\1/p" | tail -1)
    vpn_fact "$1 setup prepare pkg=$2 answer=${answer:-none}"
    sleep 3
}
# The lab VPN $2's establish, without prepare before it.
observer_establish() {
    local mark answer up=no
    mark=$(raw_mark)
    observer_do "$2" establish --es routes lab --es apps lab
    wait_new "$mark" "vpn pkg=$2 establish=" 20 || true
    answer=$(sed -n "$((mark + 1)),\$p" "$OUT/probe.raw" | tr -d '\r' | sed -n "s/^vpn pkg=${2//./\\.} establish=\([a-z]*\) .*/\1/p" | tail -1)
    ! vpn_owned "${UIDS[$2]:-}" 10 || up=yes
    vpn_fact "$1 setup establish pkg=$2 answer=${answer:-none} up=$up"
}
# The lab VPN $2 stopped by closing its tunnel's descriptor; then up to 10 s for its network to go.
observer_stop() {
    local mark gone=no
    mark=$(raw_mark)
    observer_do "$2" stop
    wait_new "$mark" "vpn pkg=$2 stopped" 15 || true
    for _ in $(seq 1 10); do
        vpn_owned "${UIDS[$2]:-}" 1 || { gone=yes; break; }
    done
    vpn_fact "$1 setup stop pkg=$2 gone=$gone"
}
observer_state() {
    local dump running fd
    if [ -z "${UIDS[$2]:-}" ]; then vpn_fact "$1 observer-state pkg=$2 running=absent fd_open=-"; return 0; fi
    dump=$(a shell dumpsys activity service "$2/$OBSERVER_SERVICE" </dev/null | tr -d '\r') || dump=""
    running=$(sed -n 's/^ *running \(true\|false\)$/\1/p' <<<"$dump" | head -1)
    fd=$(sed -n 's/^ *vpn pkg=[^ ]* fd_open=\(true\|false\)$/\1/p' <<<"$dump" | head -1)
    vpn_fact "$1 observer-state pkg=$2 running=${running:-false} fd_open=${fd:--}"
}
vpn_ground() {
    local dump agents app lockdown
    dump=$(a shell dumpsys connectivity </dev/null | tr -d '\r') || dump=""
    printf '%s\n' "$dump" >"$KEEP/connectivity-$1.txt"
    agents=$(vpn_agents <<<"$dump")
    if [ -n "$agents" ]; then sed "s/^/$1 dumpsys-vpn /" <<<"$agents" >>"$VPN_FILE"; else vpn_fact "$1 dumpsys-vpn none"; fi
    app=$(a shell settings get secure always_on_vpn_app </dev/null | tr -d '\r')
    lockdown=$(a shell settings get secure always_on_vpn_lockdown </dev/null | tr -d '\r')
    vpn_fact "$1 settings always_on_vpn_app=${app:-null} always_on_vpn_lockdown=${lockdown:-null}"
}
# The probe's lookup of a fresh name under the reserved suffix, and the lab VPNs whose flows hold it.
vpn_lookup() {
    local mark name pkg flows reached="" said answer ms error
    LOOKUP_TRIAL=$((LOOKUP_TRIAL + 1))
    name="c$LOOKUP_TRIAL-$TOKEN.cache.gaps.example"
    mark=$(raw_mark)
    probe "$PROBE" carried-by-system cache --es kind nxdomain --ei trial "$LOOKUP_TRIAL" --es token "$TOKEN" || true
    wait_new "$mark" "carried-by-system cache-nxdomain trial=$LOOKUP_TRIAL who=probe " 45 || true
    # The probe's own answer, its time and its error (the resolver's exception), from its line.
    said=$(sed -n "$((mark + 1)),\$p" "$OUT/probe.raw" | tr -d '\r' | grep -F -- "carried-by-system cache-nxdomain trial=$LOOKUP_TRIAL who=probe " | tail -1 || true)
    sleep 1
    for pkg in "$OBSERVER_A" "$OBSERVER_B"; do
        [ -n "${UIDS[$pkg]:-}" ] || continue
        flows=$(a shell dumpsys activity service "$pkg/$OBSERVER_SERVICE" </dev/null | tr -d '\r' | sed -n 's/^ *flow //p' |
            awk -f "$TOOLS/redact-flows.awk" | grep -F -- " $name " || true)
        [ -n "$flows" ] || continue
        reached="${reached:+$reached,}$pkg"
        sed "s/^/$1 lookup-flow pkg=$pkg /" <<<"$flows" >>"$VPN_FILE"
    done
    answer=$(sed -n 's/.* answer=\([^ ]*\).*/\1/p' <<<"$said")
    ms=$(sed -n 's/.* ms=\([^ ]*\).*/\1/p' <<<"$said")
    error=$(sed -n 's/.* error=\([^ ]*\).*/\1/p' <<<"$said")
    vpn_fact "$1 lookup trial=$LOOKUP_TRIAL name=$name reached=${reached:-none} answer=${answer:--} ms=${ms:--} error=${error:--}"
}
# The notification shade as a user pulls it down, read from a dump of the screen: its texts, and its content
# descriptions, by which the VPN's icon is read (it has no text); and the notifications Android holds. A dump of the
# screen with the shade up holds the shade; one without it holds the app on top, not the status bar, so none is read.
vpn_shade() {
    a shell cmd statusbar expand-notifications </dev/null >/dev/null 2>&1 || true
    sleep 2
    if dump_to "$KEEP/shade-$1.xml"; then
        screen_texts "$KEEP/shade-$1.xml" | sed "s/^/$1 shade-text /" >>"$VPN_FILE"
        ui_descs "$KEEP/shade-$1.xml" | sed "s/^/$1 shade-desc /" >>"$VPN_FILE"
    else
        vpn_fact "$1 shade-text (no dump)"
    fi
    a shell cmd statusbar collapse </dev/null >/dev/null 2>&1 || true
    a shell dumpsys notification --noredact </dev/null | tr -d '\r' |
        sed -n "s/^ *NotificationRecord([^:]*: pkg=\([^ ]*\) .*channel=\([^ ]*\) .*/$1 notification pkg=\1 channel=\2/p" | sort -u >>"$VPN_FILE" || true
}
# One read under the label $1: the platform's state and the lab VPNs'; in the part owner each lab VPN's self-read and
# then each reader's vpn-owner, given the lab VPNs' UIDs; in the part slot the probe's vpn-owner and lookup; in slot and
# advanced the shade; then the apps' lines.
vpn_read() {
    local label=$1 pkg who mark extras=()
    STAGE="one-vpn $label"
    vpn_ground "$label"
    for pkg in "$OBSERVER_A" "$OBSERVER_B"; do observer_state "$label" "$pkg"; done
    if [ "$PARTS" = owner ]; then
        for pkg in "$OBSERVER_A" "$OBSERVER_B"; do
            [ -n "${UIDS[$pkg]:-}" ] || continue
            mark=$(raw_mark)
            observer_do "$pkg" self-read
            wait_new "$mark" "vpn pkg=$pkg self-read vpn_networks=" 15 || vpn_fact "$label setup self-read pkg=$pkg answer=none"
        done
    fi
    [ -z "${UIDS[$OBSERVER_A]:-}" ] || extras+=(--ei uid_observer "${UIDS[$OBSERVER_A]}")
    [ -z "${UIDS[$OBSERVER_B]:-}" ] || extras+=(--ei uid_peer "${UIDS[$OBSERVER_B]}")
    for pkg in "${READERS[@]}"; do
        who=$([ "$pkg" = "$PROBE" ] && echo probe || echo "${pkg##*.}")
        mark=$(raw_mark)
        probe "$pkg" vpn-owner "$label.$who" "${extras[@]}" || true
        wait_new "$mark" "vpn-owner $label.$who done" 90 || vpn_fact "$label setup reader who=$who done=no"
    done
    [ "$PARTS" != slot ] || vpn_lookup "$label"
    [ "$PARTS" = owner ] || vpn_shade "$label"
    a shell input keyevent KEYCODE_HOME </dev/null
    sleep 1
    # The read's end on the device's clock: the watcher's lines of a later time belong to the next step, whenever the
    # log stream delivers them.
    step_time "$label" end
    vpn_log "$label"
}

# Android's own VPN screens. The screen on top is Settings' (or its permission controller's).
on_settings() {
    local dump
    dump=$(a shell dumpsys activity activities </dev/null | tr -d '\r') || dump=""
    grep -qxE "$SETTINGS_SCREENS" <<<"$(resumed_package <<<"$dump")"
}
# The page of the lab VPN $2 (its row's label $3), opened from Android's VPN screen by its row's gear, under the label $1.
vpn_page() {
    local at
    start_w -f 0x10008000 -a android.settings.VPN_SETTINGS >/dev/null || true
    sleep 2
    on_settings || { vpn_fact "$1 setup page app=$2 answer=not-settings"; return 1; }
    dump_to "$VPN_UI" || { vpn_fact "$1 setup page app=$2 answer=no-dump"; return 1; }
    cp "$VPN_UI" "$KEEP/vpn-screen-$1.xml"
    at=$(ui_find gear "$VPN_UI" "$3") || { vpn_fact "$1 setup page app=$2 answer=no-gear-in-row"; return 1; }
    on_settings || { vpn_fact "$1 setup page app=$2 answer=not-settings"; return 1; }
    a shell input tap $at </dev/null
    sleep 2
    if ! on_settings || ! dump_to "$VPN_UI" || ! ui_find switch "$VPN_UI" "Always-on VPN" >/dev/null; then
        vpn_fact "$1 setup page app=$2 answer=no-always-on-switch"
        return 1
    fi
    cp "$VPN_UI" "$KEEP/vpn-page-$1.xml"
}
# On the open page, the switch titled $4 ("Always-on VPN" or "Block connections without VPN", recorded as $3) set to
# $5 (on or off), accepting each confirmation Settings asks; true when it reads $5 afterwards.
vpn_switch() {
    local label=$1 app=$2 name=$3 title=$4 want=$5 found state enabled x y line after i
    dump_to "$VPN_UI" || return 1
    found=$(ui_find switch "$VPN_UI" "$title") || { vpn_fact "$label setup screen app=$app switch=$name answer=no-switch"; return 1; }
    read -r state enabled x y <<<"$found"
    if [ "$state" != "$want" ]; then
        [ "$enabled" = true ] || { vpn_fact "$label setup screen app=$app switch=$name want=$want before=$state answer=disabled"; return 1; }
        on_settings || return 1
        a shell input tap "$x" "$y" </dev/null
        sleep 2
        for i in 1 2 3; do
            dump_to "$VPN_UI" || break
            line=$(ui_find dialog "$VPN_UI") || break
            on_settings || { vpn_fact "$label setup dialog app=$app switch=$name answer=not-settings"; return 1; }
            cp "$VPN_UI" "$KEEP/vpn-dialog-$label-$name-$i.xml"
            vpn_fact "$label setup dialog app=$app switch=$name title=$(cut -f2 <<<"$line" | tr ' ' _) message=$(cut -f3 <<<"$line" | tr ' ' _ | cut -c1-200) tapped=button1"
            a shell input tap $(cut -f1 <<<"$line") </dev/null
            sleep 2
        done
    fi
    after=unknown
    ! dump_to "$VPN_UI" || after=$(ui_find switch "$VPN_UI" "$title" | cut -d' ' -f1) || after=unknown
    vpn_fact "$label setup screen app=$app switch=$name want=$want before=$state after=${after:-unknown}"
    [ "$after" = "$want" ]
}
# A reboot without wipe, for the settings' fallback (Android reads always-on at its start): the logcat stream and the
# watcher started again after it.
reboot_keep() {
    local booted=no
    vpn_log "$1"
    a reboot </dev/null >/dev/null 2>&1 || true
    sleep 15
    for _ in $(seq 1 150); do
        if [ "$(a shell getprop sys.boot_completed </dev/null 2>/dev/null | tr -d '\r')" = 1 ]; then booted=yes; break; fi
        sleep 2
    done
    [ "$booted" = yes ] || { echo "the emulator did not come back from a reboot ($1)" >&2; return 1; }
    [ -z "$LOGCAT_PID" ] || kill "$LOGCAT_PID" 2>/dev/null || true
    a logcat -v raw -s "${LOG_TAGS[@]}" >>"$OUT/probe.raw" 2>/dev/null &
    LOGCAT_PID=$!
    a shell input keyevent KEYCODE_WAKEUP </dev/null
    a shell wm dismiss-keyguard </dev/null >/dev/null 2>&1 || true
    sleep 5
    vpn_fact "$1 setup reboot wipe=no"
    [ "$WATCHING" != yes ] || { WATCHING=no; watch_start "$1"; }
}
# The secure settings read back: true when always-on names $1 ("null" for none) with lockdown $2 (on or off).
always_on_reads() {
    local app lockdown
    app=$(a shell settings get secure always_on_vpn_app </dev/null | tr -d '\r')
    lockdown=$(a shell settings get secure always_on_vpn_lockdown </dev/null | tr -d '\r')
    [ "${app:-null}" = "$1" ] || { [ "$1" = null ] && [ -z "${app// /}" ]; } || return 1
    case $2:${lockdown:-null} in on:1 | off:0 | off:null) return 0 ;; esac
    return 1
}
# Always-on VPN set to the lab VPN $2 with "Block connections without VPN" $3 (on or off), on Android's VPN screen; the
# fallback, recorded, when the screen cannot be driven: the settings put and a reboot without wipe.
always_on() {
    local label=$1 pkg=$2 lockdown=$3 row
    row=$([ "$pkg" = "$OBSERVER_A" ] && echo "$LABEL_A" || echo "$LABEL_B")
    if vpn_page "$label" "$pkg" "$row" && vpn_switch "$label" "$pkg" always-on "Always-on VPN" on &&
        vpn_switch "$label" "$pkg" lockdown "Block connections without VPN" "$lockdown"; then
        a shell input keyevent KEYCODE_HOME </dev/null
        sleep 3
        if always_on_reads "$pkg" "$lockdown"; then
            vpn_fact "$label setup always-on app=$pkg lockdown=$lockdown method=screen"
            return 0
        fi
    fi
    a shell input keyevent KEYCODE_HOME </dev/null
    a shell settings put secure always_on_vpn_app "$pkg" </dev/null
    a shell settings put secure always_on_vpn_lockdown "$([ "$lockdown" = on ] && echo 1 || echo 0)" </dev/null
    vpn_fact "$label setup always-on app=$pkg lockdown=$lockdown method=settings-put reboot=yes"
    reboot_keep "$label"
}
# Always-on turned off on the lab VPN $2's page; the same fallback.
always_off() {
    local label=$1 pkg=$2 row
    row=$([ "$pkg" = "$OBSERVER_A" ] && echo "$LABEL_A" || echo "$LABEL_B")
    if vpn_page "$label" "$pkg" "$row" && vpn_switch "$label" "$pkg" always-on "Always-on VPN" off; then
        a shell input keyevent KEYCODE_HOME </dev/null
        sleep 3
        if always_on_reads null off; then
            vpn_fact "$label setup always-off app=$pkg method=screen"
            return 0
        fi
    fi
    a shell input keyevent KEYCODE_HOME </dev/null
    a shell settings delete secure always_on_vpn_app </dev/null >/dev/null
    a shell settings put secure always_on_vpn_lockdown 0 </dev/null
    vpn_fact "$label setup always-off app=$pkg method=settings-put reboot=yes"
    reboot_keep "$label"
}
# Up to 30 s for the lab VPN $2, made always-on, to come up by itself, recorded under the label $1.
always_on_up() {
    local up=no
    ! vpn_owned "${UIDS[$2]:-}" 30 || up=yes
    vpn_fact "$1 setup up pkg=$2 up=$up"
}
# The start of the step $1: its stage, and the device's time.
step_begin() {
    STAGE="one-vpn $1"
    step_time "$1" start
}
# B's prepare, establish and stop, each read, under the labels' prefix $1.
b_tries() {
    step_begin "$1-b-prepare"
    observer_prepare "$1-b-prepare" "$OBSERVER_B"
    vpn_read "$1-b-prepare"
    step_begin "$1-b-establish"
    observer_establish "$1-b-establish" "$OBSERVER_B"
    vpn_read "$1-b-establish"
    step_begin "$1-b-stop"
    observer_stop "$1-b-stop" "$OBSERVER_B"
    sleep 5
    vpn_read "$1-b-stop"
}

one_vpn_slot() {
    local v
    for v in bstart blater; do
        STAGE="one-vpn slot $v"
        consent "$v-s0" "$OBSERVER_B" "$([ "$v" = bstart ] && echo allow || echo default)"
        vpn_log "$v-s0"
        # Step 1, the control that A carries the probe's traffic: a boot where A does not come up stops here.
        step_begin "$v-s1-a-up"
        observer_start "$v-s1-a-up" "$OBSERVER_A" lab || { vpn_read "$v-s1-a-up"; echo "A did not come up at step 1 ($v)" >&2; return 1; }
        vpn_read "$v-s1-a-up"
        step_begin "$v-s2-b-prepare"
        [ "$v" != blater ] || consent "$v-s2-b-prepare" "$OBSERVER_B" allow
        observer_prepare "$v-s2-b-prepare" "$OBSERVER_B"
        vpn_read "$v-s2-b-prepare"
        step_begin "$v-s3-b-establish"
        observer_establish "$v-s3-b-establish" "$OBSERVER_B"
        vpn_read "$v-s3-b-establish"
        step_begin "$v-s4-b-stop"
        observer_stop "$v-s4-b-stop" "$OBSERVER_B"
        sleep 5
        vpn_read "$v-s4-b-stop"
        step_begin "$v-s5-a-always-on"
        always_on "$v-s5-a-always-on" "$OBSERVER_A" off
        always_on_up "$v-s5-a-always-on" "$OBSERVER_A"
        vpn_read "$v-s5-a-always-on"
        b_tries "$v-s5"
        step_begin "$v-s6-a-lockdown"
        always_on "$v-s6-a-lockdown" "$OBSERVER_A" on
        always_on_up "$v-s6-a-lockdown" "$OBSERVER_A"
        vpn_read "$v-s6-a-lockdown"
        b_tries "$v-s6"
        # Step 7: the user moves always-on from A to B, without lockdown, then with it.
        step_begin "$v-s7-a-always-on"
        always_on "$v-s7-a-always-on" "$OBSERVER_A" off
        always_on_up "$v-s7-a-always-on" "$OBSERVER_A"
        vpn_read "$v-s7-a-always-on"
        step_begin "$v-s7-b-always-on"
        always_on "$v-s7-b-always-on" "$OBSERVER_B" off
        always_on_up "$v-s7-b-always-on" "$OBSERVER_B"
        vpn_read "$v-s7-b-always-on"
        step_begin "$v-s7l-a-lockdown"
        always_on "$v-s7l-a-lockdown" "$OBSERVER_A" on
        always_on_up "$v-s7l-a-lockdown" "$OBSERVER_A"
        vpn_read "$v-s7l-a-lockdown"
        step_begin "$v-s7l-b-lockdown"
        always_on "$v-s7l-b-lockdown" "$OBSERVER_B" on
        always_on_up "$v-s7l-b-lockdown" "$OBSERVER_B"
        vpn_read "$v-s7l-b-lockdown"
        # Back to no always-on and no VPN, before the next variant.
        step_begin "$v-reset"
        always_off "$v-reset" "$OBSERVER_B"
        observer_stop "$v-reset" "$OBSERVER_B"
        observer_stop "$v-reset" "$OBSERVER_A"
        vpn_read "$v-reset"
    done
}

one_vpn_owner() {
    step_begin o0-none
    vpn_read o0-none
    step_begin o1-a-alone-lab
    observer_start o1-a-alone-lab "$OBSERVER_A" lab || { vpn_read o1-a-alone-lab; echo "A did not come up (o1)" >&2; return 1; }
    vpn_read o1-a-alone-lab
    step_begin o2-a-alone-every
    observer_stop o2-a-alone-every "$OBSERVER_A"
    observer_start o2-a-alone-every "$OBSERVER_A" every || true
    vpn_read o2-a-alone-every
    # B, a second VPN app installed and consented, as a distractor: installed only now, after A alone was read.
    step_begin o3-a-b-lab
    install_lab must "gaps-observer-peer" "$OBSERVER_B" o3-a-b-lab
    consent o3-a-b-lab "$OBSERVER_B" allow
    observer_stop o3-a-b-lab "$OBSERVER_A"
    observer_start o3-a-b-lab "$OBSERVER_A" lab || true
    vpn_read o3-a-b-lab
    step_begin o4-a-b-every
    observer_stop o4-a-b-every "$OBSERVER_A"
    observer_start o4-a-b-every "$OBSERVER_A" every || true
    vpn_read o4-a-b-every
    # o5: B still installed and consented; A stopped, its ACTIVATE_VPN set back to the default and then allowed while the
    # probe's watcher runs, A started again (the lab's apps), then read as every set-up is. A's first consent was given
    # at the boot's start, before o0.
    step_begin o5-a-consent-again
    observer_stop o5-a-consent-again "$OBSERVER_A"
    consent o5-a-consent-again "$OBSERVER_A" default
    consent o5-a-consent-again "$OBSERVER_A" allow
    observer_start o5-a-consent-again "$OBSERVER_A" lab || true
    vpn_read o5-a-consent-again
    # Always-on starts A itself, its tunnel taking the lab's apps (its default).
    step_begin o6-a-always-on
    observer_stop o6-a-always-on "$OBSERVER_A"
    always_on o6-a-always-on "$OBSERVER_A" off
    always_on_up o6-a-always-on "$OBSERVER_A"
    vpn_read o6-a-always-on
    step_begin o7-a-lockdown
    always_on o7-a-lockdown "$OBSERVER_A" on
    always_on_up o7-a-lockdown "$OBSERVER_A"
    vpn_read o7-a-lockdown
}

# Advanced's onboarding run to its end and its lock left open, as a user who answered ADR 0047's question "No" has
# them, by the debug build's own files, with no process of the app running: scripts/adb-ui.sh's profile_off and
# setup_done, as the project's checks set them. With ADR 0047's switch off and no code set, Advanced's lock asks for
# nothing (its gate is open). Read back and recorded under the label $1.
advanced_ready() {
    local profile setup summary
    a shell am force-stop "$ADVANCED" </dev/null
    a shell run-as "$ADVANCED" sh -c "'mkdir -p /data/data/$ADVANCED/no_backup && printf off > /data/data/$ADVANCED/no_backup/profile && echo seen=what,profile,retention,tool,start > /data/data/$ADVANCED/no_backup/setup && echo summary=off >> /data/data/$ADVANCED/no_backup/setup'" </dev/null >/dev/null 2>&1 || true
    profile=$(a shell run-as "$ADVANCED" cat "/data/data/$ADVANCED/no_backup/profile" </dev/null 2>/dev/null | tr -d '\r' | head -1)
    setup=$(a shell run-as "$ADVANCED" cat "/data/data/$ADVANCED/no_backup/setup" </dev/null 2>/dev/null | tr -d '\r') || setup=""
    summary=$(sed -n 's/^summary=//p' <<<"$setup" | head -1)
    setup=$(sed -n 's/^seen=//p' <<<"$setup" | head -1)
    vpn_fact "$1 setup advanced-ready method=debug-files profile=${profile:-none} setup_seen=${setup:-none} summary=${summary:-none}"
}
# Advanced's screen as the dump $2 shows it, onboarding's and the lock's, under the label $1.
advanced_screen_fact() {
    local seen
    seen=$(advanced_screen "$2") || seen="onboarding=unknown lock=unknown"
    vpn_fact "$1 setup advanced-screen $seen"
}

one_vpn_advanced() {
    local before shown=no
    STAGE="one-vpn advanced up"
    install "$NETWORK_APK"
    UIDS[$ADVANCED]=$(uid_of "$ADVANCED")
    vpn_fact "boot setup install pkg=$ADVANCED uid=${UIDS[$ADVANCED]:--}"
    install_lab must "gaps-observer-peer" "$OBSERVER_B"
    advanced_ready boot
    step_time boot end
    step_begin a1-advanced-up
    network_start
    vpn_fact "a1-advanced-up setup start pkg=$ADVANCED up=yes"
    sleep 2
    if dump_to "$KEEP/advanced-up.xml"; then advanced_screen_fact a1-advanced-up "$KEEP/advanced-up.xml"
    else vpn_fact "a1-advanced-up setup advanced-screen onboarding=unknown lock=unknown"; fi
    vpn_read a1-advanced-up
    step_begin a2-b-took-slot
    consent a2-b-took-slot "$OBSERVER_B" allow
    observer_start a2-b-took-slot "$OBSERVER_B" lab || true
    sleep 5
    vpn_read a2-b-took-slot
    # B stopped, so that no other VPN is up when Advanced comes back; then Advanced's next start: its process ended, its
    # screen opened again as the user opens it, and its Start tapped as the user taps it.
    step_begin a3-advanced-next-start
    observer_stop a3-advanced-next-start "$OBSERVER_B"
    before=$(a shell dumpsys connectivity </dev/null | tr -d '\r' | vpn_agents | sed -n 's/.* state=CONNECTED owner=\([^ ]*\) .*/\1/p' | sort -u | paste -sd, -) || before=unread
    vpn_fact "a3-advanced-next-start setup before-start vpn=${before:-none}"
    a shell am force-stop "$ADVANCED"
    start_w -f 0x10008000 -n "$ADVANCED/$NETWORK_SCREEN" >/dev/null || true
    sleep 5
    if dump_to "$KEEP/advanced-next-start.xml"; then
        screen_texts "$KEEP/advanced-next-start.xml" | sed 's/^/a3-advanced-next-start screen-text /' >>"$VPN_FILE"
        advanced_screen_fact a3-advanced-next-start "$KEEP/advanced-next-start.xml"
    else
        vpn_fact "a3-advanced-next-start screen-text (no dump)"
        vpn_fact "a3-advanced-next-start setup advanced-screen onboarding=unknown lock=unknown"
    fi
    if tap_on "${ADVANCED//./\\.}" "Turn on" >/dev/null 2>"$KEEP/advanced-start-tap.txt"; then
        vpn_fact "a3-advanced-next-start setup tap what=start answer=tapped"
        shown=yes
    else
        vpn_fact "a3-advanced-next-start setup tap what=start answer=not-tapped"
    fi
    sleep 3
    # The dialog that follows, by its test tag (OtherVpnDialog's text: other-vpn-maybe, or other-vpn-up when another VPN
    # is seen) and its words; captured as it shows. It is dismissed, never confirmed: nothing is started.
    if [ "$shown" = yes ] && dump_to "$KEEP/advanced-dialog.xml"; then
        local tag=none
        if grep -q 'resource-id="other-vpn-maybe"' "$KEEP/advanced-dialog.xml"; then tag=other-vpn-maybe
        elif grep -q 'resource-id="other-vpn-up"' "$KEEP/advanced-dialog.xml"; then tag=other-vpn-up; fi
        vpn_fact "a3-advanced-next-start dialog tag=$tag answer=dumped"
        screen_texts "$KEEP/advanced-dialog.xml" | sed 's/^/a3-advanced-next-start dialog-text /' >>"$VPN_FILE"
    else
        vpn_fact "a3-advanced-next-start dialog tag=none answer=no-dump"
    fi
    a exec-out screencap -p >"$KEEP/advanced-next-start.png" 2>/dev/null || true
    vpn_fact "a3-advanced-next-start capture $(sed 's/^/state=/' <<<"$(png_state "$KEEP/advanced-next-start.png")") file=advanced-next-start.png"
    a shell input keyevent KEYCODE_BACK </dev/null
    sleep 1
    vpn_read a3-advanced-next-start
}

one_vpn() {
    : >"$VPN_FILE"
    TOKEN=$(python3 -I -c 'import secrets, string; print("".join(secrets.choice(string.ascii_lowercase + string.digits) for _ in range(8)))')
    if [ "$PARTS" = advanced ]; then
        one_vpn_advanced
    else
        # Every reader and the lab VPNs installed before any VPN establishes: A's tunnel takes the lab's apps that are
        # installed when it establishes. In the part owner B comes later, as a distractor, after A alone was read.
        STAGE="one-vpn installs"
        install_lab must gaps-probe "$PROBE"
        install_lab may-fail gaps-probe-reader29 "$READER29"
        install_lab must gaps-probe-visible "$VISIBLE"
        install_lab must gaps-observer "$OBSERVER_A"
        [ "$PARTS" != slot ] || install_lab must gaps-observer-peer "$OBSERVER_B"
        if [ "$PARTS" = owner ]; then
            READERS=("$PROBE")
            [ -z "${UIDS[$READER29]:-}" ] || READERS+=("$READER29")
            READERS+=("$VISIBLE")
        else
            READERS=("$PROBE")
            # The probe's lookups reach the lab VPNs' DNS address, on the local network for Android 17.
            if [ "$SDK_INT" -ge 37 ]; then lan_permission "$PROBE"; vpn_fact "boot setup grant pkg=$PROBE permission=ACCESS_LOCAL_NETWORK"; fi
        fi
        # The watcher started before any consent is given.
        watch_start boot
        consent boot "$OBSERVER_A" allow
        vpn_log boot
        # The boot's set-up ends here: a watcher's line of a time up to this one is the boot's, outside every step.
        step_time boot end
        "one_vpn_$PARTS"
        watch_stop
    fi
    vpn_log end
}

STAGE="$BEHAVIOUR"
"${BEHAVIOUR//-/_}"
STAGE=end
# one-vpn's record of the boot's grants and of special access (M2's pre-registration): every grant its steps made, the
# setting that opens hidden APIs, and every reader that holds GET_APP_OPS_STATS, as Android reads them now.
if [ "$BEHAVIOUR" = one-vpn ]; then
    granted=""
    for pkg in "$PROBE" "$READER29" "$VISIBLE"; do
        grep -q 'GET_APP_OPS_STATS: granted=true' <<<"$(a shell dumpsys package "$pkg" </dev/null | tr -d '\r')" && granted="${granted:+$granted,}$pkg"
    done
    grants=$(IFS=,; echo "${RUN_GRANTS[*]}")
    echo "special_access run_grants=${grants:-none} hidden_api_policy=$(a shell settings get global hidden_api_policy </dev/null | tr -d '\r') get_app_ops_stats_granted=${granted:-none}" >>"$OUT/run.txt"
fi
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
python3 -I "$TOOLS/capture-summary.py" "$KEEP/capture.pcap" >"$OUT/capture.txt"
echo "capture_sha256 $(sha256sum "$KEEP/capture.pcap" | cut -d' ' -f1)" >>"$OUT/run.txt"

STAGE=rows
rows_status=0
java -cp "$TOOLS/classes" org.visadahyu.lab.gapstools.GapsRows row "$OUT" >"$OUT/rows.csv" 2>"$KEEP/rows.err" || rows_status=$?
cat "$KEEP/rows.err" >&2
# A pre-registered trigger (exit 3): the stop rule of ADR 0048, decision 4, route 2. No row; the boot says "held" in its
# status, and the run moves the whole run and its ledger line to build/gaps-hold/, which git ignores.
if [ "$rows_status" -eq 3 ]; then
    rm -f "$OUT/rows.csv"
    LEDGER_EVENT=held
    LEDGER_DETAIL=$(tail -1 "$KEEP/rows.err")
    exit 3
fi
[ "$rows_status" -eq 0 ] || exit "$rows_status"
echo "== boot $GAPS_BOOT done: $OUT (the capture and the emulator's log: $KEEP); the emulator $SERIAL is stopped and its AVD deleted"
