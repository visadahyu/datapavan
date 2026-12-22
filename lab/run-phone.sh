#!/usr/bin/env bash
# Runs one behaviour of the lab's probe of Android's platform gaps on the lab's own phone (M6: ADR 0048's amendment of
# 2026-12-21, docs/platform-gaps/M6-PREREGISTRATION.md), a session at a time. lab/run.sh runs the emulators and touches no
# phone; this script touches one phone, which its command line names:
#
#   lab/run-phone.sh <behaviour> --phone MODEL [--sessions N] [--trials N] [--now N] [--purpose m6|smoke]
#   lab/run-phone.sh --continue RUN [--now N]
#   lab/run-phone.sh --recover --phone MODEL [--accept]
#
#   behaviour    proc-net, vpn-seen, loopback, short-lived, or carried-by-system (its resolver's part alone, at the
#                phone's own Private DNS setting)
#   --phone      the phone's model, as Android names it. Its serial comes from the lab phones' file, outside every
#                repository (scripts/real-apps/device.py), and is never printed or recorded
#   --sessions   the sessions the run is made of (default 5 for short-lived and carried-by-system, 2 for the others; 1 for
#                a smoke run)
#   --trials     the trials of a timing behaviour in each session (default 20)
#   --now        how many of the run's sessions this command makes, 10 minutes or more apart (default 1). The others are
#                made later, on other days or at other hours, with --continue
#   --continue   makes the next sessions of a run under build/gaps-out/, with the tools and the apps the run was started with
#   --purpose    m6 (the default), or smoke (a test of the tools on the phone: never promoted)
#   --recover    removes the lab's three apps from the phone after a session that could not (a cable pulled, a script
#                killed), and reads the phone back against what that session found. --accept closes such a session although
#                something still differs, once a person has read what does
#
# A session installs the lab's apps the behaviour needs, runs its steps, removes them, and reads the phone back. What it
# changes, whole: those apps (org.visadahyu.lab.gapsprobe, .gapsprobe.peer and .gapsobserver), installed and removed; the VPN
# consent of the lab's observer (the app-op ACTIVATE_VPN), which goes with it; one wake and one "wm dismiss-keyguard" at its
# start; and the screens of those apps. It changes no setting, grants no permission, restarts nothing, clears no log, takes no
# picture of the screen, and answers no dialog: a dialog, Play Protect's or another, ends it.
#
# It refuses to start when the device is not the phone named, a call rings or runs or the audio is not at rest, a keyguard
# stays, any VPN is up or set always-on, a lab app is installed already, the battery is under 40 %, a setting opens hidden
# APIs, the phone's own network has a route that covers 10.0.2.2 (the address the probe sends to, which the observer's
# tunnel takes), an earlier session did not end clean, another run holds the phone's lock, or the day is not in a batch the
# maintainer agreed to (docs/platform-gaps/m6-consent.txt).
#
# The phone's traffic stays its own: the observer's tunnel takes the lab's apps alone and forwards nothing. Nothing is meant
# to leave the phone; a payload of 16 bytes, a connection's first packet, or a name under .example could, if the tunnel fell
# within a trial. The observer's
# tunnel ends by itself 10 minutes after its start, with nobody there.
#
# Nothing unredacted is written, on failure either: every dump is read on the stream, and only a verdict, a count or a
# redacted line of it is kept (lab/phone-checks.py, lab/redact-phone.awk, scripts/check-lab-privacy.py). Why the phone was not
# free is said on the terminal alone, never in the ledger, which is public.
#
# A dry run of the whole path (never promoted, its ledger under build/) takes one emulator, started by the person who runs
# it, whose AVD's name begins with gaps-m6-, in place of --phone:
#
#   lab/run-phone.sh <behaviour> --test-emulator emulator-PORT=AVD
#
# Exit: 0 done, 1 a session failed or is void, 2 refused, 3 held (a registered trigger), 4 the phone is not as it was found.
set -euo pipefail
# A reader of this script's words that goes away (a closed terminal, a pipe) ends none of it: the phone is put back first.
trap : PIPE

ROOT=${GAPS_ROOT:-"$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"}
TOOLS=${GAPS_TOOLS:-}
# shellcheck source=lab/gaps-lib.sh
. "${TOOLS:-$ROOT/lab}/gaps-lib.sh"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
ADB="$SDK/platform-tools/adb"
CHECKS="${TOOLS:-$ROOT/lab}/phone-checks.py"
PROBE=org.visadahyu.lab.gapsprobe
PEER=org.visadahyu.lab.gapsprobe.peer
OBSERVER_PKG=org.visadahyu.lab.gapsobserver
OBSERVER_SERVICE=$OBSERVER_PKG/org.visadahyu.lab.gapsobserver.ObserverService
# The order they are stopped and removed in: the probe and its peer before the observer, so that nothing of theirs is still
# sending when the tunnel goes.
LAB_APPS=("$PROBE" "$PEER" "$OBSERVER_PKG")
SERVER=10.0.2.2
API=30
LIFETIME_S=600
BATTERY_MIN=40
# The gap between two sessions, how long a phone that left adb is waited for, and one adb call's bound, in seconds. The
# tests shorten them; the row tools read the gap again from the sessions themselves.
GAP_S=${GAPS_PHONE_GAP_S:-600}
WAIT_S=${GAPS_PHONE_WAIT_S:-180}
BOUND_S=${GAPS_PHONE_BOUND_S:-60}
SETTLE_S=${GAPS_PHONE_SETTLE_S:-3}
# How long one install may take, Android's weighing of it included; and the span of a counted timing run's sessions, from the
# first one's start to the last one's, which the row tools ask for (GapsPhone.SPAN_S).
INSTALL_S=${GAPS_PHONE_INSTALL_S:-180}
SPAN_S=21600

usage() {
    awk 'NR >= 6 { if (/^# A session installs/) exit; print }' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2
    exit 2
}

BEHAVIOUR="" MODEL="" SESSIONS="" TRIALS="" NOW=1 PURPOSE="" CONTINUE="" RECOVER=no ACCEPT=no TEST=""
while [ $# -gt 0 ]; do
    case $1 in
        --phone | --sessions | --trials | --now | --purpose | --continue | --test-emulator) [ $# -ge 2 ] || usage ;;
    esac
    case $1 in
        --phone) MODEL=$2; shift 2 ;;
        --sessions) SESSIONS=$2; shift 2 ;;
        --trials) TRIALS=$2; shift 2 ;;
        --now) NOW=$2; shift 2 ;;
        --purpose) PURPOSE=$2; shift 2 ;;
        --continue) CONTINUE=$2; shift 2 ;;
        --test-emulator) TEST=$2; shift 2 ;;
        --recover) RECOVER=yes; shift ;;
        --accept) ACCEPT=yes; shift ;;
        -*) usage ;;
        *) [ -z "$BEHAVIOUR" ] || usage; BEHAVIOUR=$1; shift ;;
    esac
done
[ -z "$MODEL" ] || [ -z "$TEST" ] || { echo "--phone names a phone and --test-emulator an emulator: one of them" >&2; exit 2; }
[[ $NOW =~ ^[1-9][0-9]?$ ]] || usage
[ "$ACCEPT" = no ] || [ "$RECOVER" = yes ] || usage
[ -z "$MODEL" ] || [[ $MODEL =~ ^[A-Za-z0-9_-]{2,40}$ ]] || usage
if [ "$RECOVER" = yes ]; then
    [ -z "$BEHAVIOUR$CONTINUE$SESSIONS$TRIALS$PURPOSE" ] && [ -n "$MODEL$TEST" ] || usage
elif [ -n "$CONTINUE" ]; then
    [ -z "$BEHAVIOUR$SESSIONS$TRIALS$PURPOSE$MODEL" ] || usage
else
    [ -n "$MODEL$TEST" ] || usage
    case $BEHAVIOUR in proc-net | vpn-seen | loopback | short-lived | carried-by-system) ;; *) usage ;; esac
fi

# --- the device ------------------------------------------------------------------------------------------------------
DEVICE=""
SERIAL=""
AVD=""
# Which device, by its serial, kept in this shell's memory alone. The dry run's emulator is named whole on the command line;
# a phone's serial is looked up, and never printed: no message of adb's reaches the terminal (adb names the serial in them).
name_device() {
    if [ -n "$TEST" ]; then
        SERIAL=${TEST%%=*}
        AVD=${TEST#*=}
        [[ $SERIAL =~ ^emulator-[0-9]{4,5}$ ]] && [[ $AVD =~ ^gaps-m6-[a-z0-9-]+$ ]] ||
            { echo "--test-emulator takes emulator-PORT=AVD, an AVD of this dry run's own whose name begins with gaps-m6-" >&2; exit 2; }
        DEVICE=test-emulator
    else
        DEVICE=$MODEL
        SERIAL=$(python3 -I "$CHECKS" serial "$MODEL") || exit 2
        [ -n "$SERIAL" ] && [[ $SERIAL != emulator-* ]] || { echo "no serial for $MODEL" >&2; exit 2; }
    fi
}

# One adb call, bounded, without its messages. Descriptor 7, the phone's lock, is not handed on: an adb server that a call
# starts would keep the lock after this script.
a_once() { timeout --foreground -k 5 "${A_BOUND:-$BOUND_S}" "$ADB" -s "$SERIAL" "$@" </dev/null 2>/dev/null 7>&-; }
# Whether adb sees the device now.
device_there() { [ "$(A_BOUND=10 a_once get-state | tr -d '\r' || true)" = device ]; }
# Waits for a device that left adb: a phone may leave it for a while when it is unlocked, or stay listed with a shell that no
# longer answers. At most WAIT_S seconds.
device_wait() {
    local until=$((SECONDS + WAIT_S))
    while :; do
        ! device_there || return 0
        [ "$SECONDS" -lt "$until" ] || return 1
        sleep 3
    done
}
# A call that may be made twice (a read, a stop, a removal): tried again, twice at most, when the device had gone or the call
# hung; a call that fails with the device there has failed. What starts a step (am start, an install) is never sent twice.
a() {
    local out code try
    for try in 1 2 3; do
        code=0
        out=$(a_once "$@") || code=$?
        if [ "$code" -eq 0 ]; then
            [ -z "$out" ] || printf '%s\n' "$out"
            return 0
        fi
        if [ "$code" -eq 124 ] || [ "$code" -eq 137 ]; then
            A_BOUND=20 a_once reconnect >/dev/null || true
        elif device_there; then
            return "$code"
        fi
        device_wait || return 1
    done
    return 1
}
prop() { a shell getprop "$1" | tr -d '\r'; }
checks() { python3 -I "$CHECKS" "$@"; }

identify() {
    device_wait || { echo "the device is not there, or adb may not use it" >&2; return 1; }
    local said qemu model why
    said=$(a get-serialno | tr -d '\r')
    qemu="$(prop ro.boot.qemu) $(prop ro.kernel.qemu)"
    model=$(prop ro.product.model)
    why=$(GAPS_SERIAL=$SERIAL checks identity "$([ -n "$TEST" ] && echo - || echo "$MODEL")" "$said" "$qemu" "$model" "$(prop ro.serialno)" "$(prop ro.boot.serialno)")
    [ "$why" = ok ] || { echo "not the device named: $why" >&2; return 1; }
    [ -z "$TEST" ] || [ "$(a_once emu avd name | sed -n 1p | tr -d '\r')" = "$AVD" ] || { echo "the emulator does not run the AVD $AVD" >&2; return 1; }
}

# --- the phone's lock and its open session, outside every repository, so that every lane's checkout sees the same --------
STATE=""
lock_phone() {
    STATE="${XDG_STATE_HOME:-$HOME/.local/state}/datapavan/lab-phones/$DEVICE"
    mkdir -p "$STATE"
    # Opened for appending, so that a run that does not get the lock leaves the holder's line as it is.
    exec 7>>"$STATE/lock"
    if ! flock -n 7; then
        echo "the phone is in use: $(sed -n 1p "$STATE/holder" 2>/dev/null || echo "another run holds its lock")" >&2
        return 1
    fi
    echo "gaps M6, $(basename "$ROOT"), process $$, since $(date -u +%Y-%m-%dT%H:%M:%SZ)" >"$STATE/holder"
}

# --- what the phone is, before and after -----------------------------------------------------------------------------
digest() { sha256sum | cut -d' ' -f1; }
SETTINGS="secure:always_on_vpn_app secure:always_on_vpn_lockdown secure:lockdown_vpn global:private_dns_mode global:private_dns_default_mode
    global:private_dns_specifier global:hidden_api_policy global:hidden_api_policy_pre_p_apps global:hidden_api_policy_p_apps global:wifi_on global:mobile_data
    global:airplane_mode_on global:stay_on_while_plugged_in system:screen_off_timeout global:window_animation_scale global:transition_animation_scale
    global:animator_duration_scale global:verifier_verify_adb_installs global:package_verifier_enable secure:enabled_accessibility_services"
# The state a session could move, a line each, as digests: never a list of packages, a setting's value or a network's name.
# Fails when any of it cannot be read.
snapshot() {
    local list name value networks
    list=$(a shell pm list packages) && [ -n "$list" ] || return 1
    echo "packages $(printf '%s\n' "$list" | tr -d '\r' | LC_ALL=C sort | digest)"
    list=$(a shell cmd appops query-op --user 0 ACTIVATE_VPN allow) && [ -n "$list" ] || return 1
    echo "vpn-consents $(printf '%s\n' "$list" | tr -d '\r' | LC_ALL=C sort | digest)"
    networks=$(a shell dumpsys connectivity | checks networks 0) || return 1
    [[ $networks == vpns=* ]] || return 1
    echo "vpns ${networks%% *}"
    echo "default-network $(printf '%s\n' "${networks##*default=}" | digest)"
    for name in $SETTINGS; do
        value=$(a shell settings get "${name%%:*}" "${name#*:}") || return 1
        echo "setting-${name#*:} $(printf '%s\n' "$value" | digest)"
    done
}
# The names of what differs between two snapshots, never a value.
differs() { LC_ALL=C comm -3 <(LC_ALL=C sort "$1") <(LC_ALL=C sort "$2") | awk '{ print $1 }' | sort -u | paste -sd' ' -; }

# Whether the app $1 is on the phone: 0 when it is, 1 when a list that was read does not hold it, 2 when none was read.
installed() {
    local list
    list=$(a shell pm list packages "$1" | tr -d '\r') || return 2
    [[ $'\n'$list$'\n' == *$'\n'"package:$1"$'\n'* ]]
}
gone() {
    local code=0
    installed "$1" || code=$?
    [ "$code" -eq 1 ]
}
# The lab's three apps stopped and removed, by name, whatever is left of them; tried again while the phone comes and goes.
INSTALL_CUT=no
INSTALL_PID=""
INSTALL_BEGAN=0
remove_apps() {
    local app try left=yes until
    device_wait || return 1
    for app in "${LAB_APPS[@]}"; do a shell am force-stop "$app" >/dev/null || true; done
    for try in 1 2 3; do
        left=no
        for app in "${LAB_APPS[@]}"; do
            gone "$app" || a shell pm uninstall "$app" >/dev/null || true
        done
        device_wait || return 1
        for app in "${LAB_APPS[@]}"; do gone "$app" || left=yes; done
        [ "$left" = yes ] || break
        sleep 2
    done
    # An install that was cut off while Android still weighed it may end later: it is watched for a minute, and at least until the
    # time the install itself was given is over, and removed.
    if [ "$INSTALL_CUT" = yes ]; then
        until=$((SECONDS + ${GAPS_PHONE_CUT_S:-60}))
        [ "$until" -ge $((INSTALL_BEGAN + INSTALL_S)) ] || until=$((INSTALL_BEGAN + INSTALL_S))
        while [ "$SECONDS" -lt "$until" ]; do
            for app in "${LAB_APPS[@]}"; do
                gone "$app" || a shell pm uninstall "$app" >/dev/null || true
            done
            sleep 5
        done
        for app in "${LAB_APPS[@]}"; do gone "$app" || left=yes; done
    fi
    [ "$left" = no ]
}
# Reads the phone back against $STATE/open, for up to half a minute while its network settles; says what differs.
read_back() {
    local try found=""
    for try in 1 2 3 4 5 6 7 8 9 10; do
        if snapshot >"$STATE/now"; then
            found=$(differs "$STATE/open" "$STATE/now")
            [ -n "$found" ] || { rm -f "$STATE/now"; return 0; }
        else
            found="unread"
        fi
        sleep "$SETTLE_S"
    done
    echo "$found"
    return 1
}

# --- --recover -------------------------------------------------------------------------------------------------------
if [ "$RECOVER" = yes ]; then
    name_device
    lock_phone || exit 2
    trap 'rm -f "$STATE/holder" "$STATE/now"' EXIT
    identify || exit 2
    remove_apps || { echo "the lab's apps could not all be removed; look at the phone, and run --recover again" >&2; exit 4; }
    echo "the lab's three apps are not on the phone"
    if [ ! -s "$STATE/open" ]; then
        echo "no session was left open: nothing to compare the phone with"
        exit 0
    fi
    if left=$(read_back); then
        rm -f "$STATE/open"
        echo "the phone is as the session found it"
        exit 0
    fi
    echo "the phone differs from what the session found, in: $left" >&2
    if [ "$ACCEPT" = yes ]; then
        rm -f "$STATE/open"
        echo "closed at a person's word (--accept)"
        exit 0
    fi
    echo "read each on the phone; then --recover --accept closes the session" >&2
    exit 4
fi

# --- a new run: its directory, and its own copy of the tools and the apps -----------------------------------------------
tools_digest() { (cd "$1" && find . -type f -print0 | LC_ALL=C sort -z | xargs -0 sha256sum) | digest; }
run_ledger() { if [ -n "$TEST" ]; then echo "$ROOT/build/gaps-phone-dry/ledger.csv"; else echo "$ROOT/docs/platform-gaps/ledger.csv"; fi; }
ATTEMPT=""
# One line of the ledger, as lab/run.sh's: the event $1, its detail $2, the file $3.
ledger() {
    local file=${3:-$(run_ledger)} detail
    detail=$(printf '%s' "$2" | tr ',"\n' ';  ' | cut -c1-200)
    mkdir -p "$ROOT/build" "$(dirname "$file")"
    (
        flock 8
        [ -s "$file" ] || echo "when,attempt,behaviour,api,parts,purpose,network_apk_sha256,event,detail" >"$file"
        echo "$(date -u +%Y-%m-%dT%H:%M:%SZ),$ATTEMPT,$BEHAVIOUR,$API,$([ "$BEHAVIOUR" = carried-by-system ] && echo resolver || echo -),$PURPOSE,-,$1,${detail:--}" >>"$file"
    ) 8>"$ROOT/build/gaps-ledger.lock"
}
if [ -z "$CONTINUE" ]; then
    case $BEHAVIOUR in short-lived | carried-by-system) TIMING=yes ;; *) TIMING=no ;; esac
    # The dry run is a smoke run whatever is asked: it is never counted.
    [ -z "$TEST" ] || PURPOSE=${PURPOSE:-smoke}
    PURPOSE=${PURPOSE:-m6}
    case $PURPOSE in m6 | smoke) ;; *) usage ;; esac
    [ -z "$TEST" ] || [ "$PURPOSE" = smoke ] || { echo "a dry run on an emulator is never counted: its purpose is smoke" >&2; exit 2; }
    SESSIONS=${SESSIONS:-$([ "$PURPOSE" = smoke ] && echo 1 || { [ "$TIMING" = yes ] && echo 5 || echo 2; })}
    TRIALS=${TRIALS:-$([ "$TIMING" = yes ] && echo 20 || echo 1)}
    [[ $SESSIONS =~ ^[1-9][0-9]?$ ]] && [[ $TRIALS =~ ^[1-9][0-9]{0,2}$ ]] || usage
    [ "$TIMING" = yes ] || [ "$TRIALS" = 1 ] || { echo "$BEHAVIOUR has one trial in a session" >&2; exit 2; }
    if [ "$PURPOSE" = m6 ]; then
        [ "$SESSIONS" -ge "$([ "$TIMING" = yes ] && echo 5 || echo 2)" ] || { echo "a counted run of $BEHAVIOUR has at least $([ "$TIMING" = yes ] && echo 5 || echo 2) sessions (M6's pre-registration)" >&2; exit 2; }
        [ "$TIMING" = no ] || [ $((SESSIONS * TRIALS)) -ge 100 ] || { echo "a timing behaviour needs at least 100 trials over its sessions (ADR 0048, decision 2)" >&2; exit 2; }
    fi
    [ "$TRIALS" -le 100 ] || { echo "at most 100 trials in a session: its steps must end well within the observer's 10 minutes" >&2; exit 2; }
    name_device
    DATE=$(date -u +%Y-%m-%dT%H:%M:%SZ)
    ATTEMPT="$(date -u +%Y%m%dT%H%M%SZ)-$BEHAVIOUR-api$API-$DEVICE"
    OUT=$ROOT/build/gaps-out/$ATTEMPT
    KEEP=$ROOT/build/gaps-runs/$ATTEMPT
    [ ! -e "$OUT" ] || { echo "$OUT exists already" >&2; exit 2; }
    mkdir -p "$KEEP/apks" "$KEEP/tools"
    commit=$(git -C "$ROOT" rev-parse --short=12 HEAD)
    [ -z "$(git -C "$ROOT" status --porcelain -- lab scripts/real-apps/device.py scripts/check-lab-privacy.py docs/platform-gaps/M6-PREREGISTRATION.md \
        docs/platform-gaps/m6-consent.txt)" ] || commit="$commit-dirty"
    # Before anything is built or touched: a counted session runs committed tools alone (the rows refuse others too).
    if [ "$PURPOSE" = m6 ] && [[ $commit == *-dirty ]]; then
        rm -rf "$KEEP"
        ledger refused "the tools had changes not committed"
        echo "lab/, the pre-registration or its consent has changes not committed: a counted run needs a clean commit" >&2
        exit 2
    fi
    (
        flock 9
        cp "$("$ROOT/lab/gaps-probe/build.sh" | tail -1)" "$KEEP/apks/gaps-probe.apk"
        cp "$("$ROOT/lab/gaps-probe/build.sh" --peer | tail -1)" "$KEEP/apks/gaps-probe-peer.apk"
        cp "$("$ROOT/lab/gaps-observer/build.sh" | tail -1)" "$KEEP/apks/gaps-observer.apk"
        "$ROOT/lab/gaps-tools/build.sh" >/dev/null
        cp -a "$ROOT/build/gaps-tools/classes" "$KEEP/tools/classes"
    ) 9>"$ROOT/build/gaps-build.lock" 2>"$KEEP/build.log" || { echo "the lab's apps or tools did not build; see $KEEP/build.log" >&2; exit 1; }
    cp "$ROOT/lab/run-phone.sh" "$ROOT/lab/gaps-lib.sh" "$ROOT/lab/phone-checks.py" "$ROOT/lab/redact-phone.awk" \
        "$ROOT/scripts/real-apps/device.py" "$ROOT/scripts/check-lab-privacy.py" "$KEEP/tools/"
    mkdir -p "$OUT"
    {
        printf 'behaviour %s\nandroid 11\napi %s\ndate %s\nprobe_commit %s\n' "$BEHAVIOUR" "$API" "$DATE" "$commit"
        echo "tools_sha256 $(tools_digest "$KEEP/tools")"
        printf 'purpose %s\ntrials %s\ndevice %s\n' "$PURPOSE" "$TRIALS" "$DEVICE"
        [ -z "$TEST" ] || echo "test_emulator yes"
        echo "sessions $SESSIONS"
        echo "observers $(observer_plan "$([ "$BEHAVIOUR" = proc-net ] && echo none || echo reference)" "$SESSIONS")"
        [ "$BEHAVIOUR" != carried-by-system ] || echo "parts resolver"
        for apk in gaps-probe gaps-probe-peer gaps-observer; do echo "lab_apk_sha256 $apk.apk $(digest <"$KEEP/apks/$apk.apk")"; done
        [ "$BEHAVIOUR" = proc-net ] || echo "observer_apk_sha256 $(digest <"$KEEP/apks/gaps-observer.apk")"
        echo "run runs/$ATTEMPT"
    } >"$OUT/run.txt"
    echo "== $BEHAVIOUR on $DEVICE: a run of $SESSIONS session(s), $OUT"
    CONTINUE=$OUT
fi

# --- a run's next sessions, always by the run's own copy of its tools --------------------------------------------------
OUT=$(cd "$CONTINUE" 2>/dev/null && pwd) || { echo "no run at $CONTINUE" >&2; exit 2; }
case $OUT/ in "$ROOT"/build/gaps-out/*) ;; *) echo "$OUT is not a run under $ROOT/build/gaps-out" >&2; exit 2 ;; esac
ATTEMPT=$(basename "$OUT")
KEEP=$ROOT/build/gaps-runs/$ATTEMPT
fact() { sed -n "s/^$1 //p" "$OUT/run.txt" | sed -n 1p; }
[ -s "$OUT/run.txt" ] && [ -n "$(fact device)" ] || { echo "$OUT is not a run of lab/run-phone.sh" >&2; exit 2; }
if [ "$(fact test_emulator)" = yes ]; then
    [ -n "$TEST" ] || { echo "this run is a dry run: name its emulator again with --test-emulator" >&2; exit 2; }
else
    [ -z "$TEST" ] || { echo "this run is a phone's: --test-emulator is not its device" >&2; exit 2; }
    MODEL=$(fact device)
fi
[ "$(tools_digest "$KEEP/tools")" = "$(fact tools_sha256)" ] || { echo "the run's copy of its tools is gone or changed ($KEEP/tools): start a new run" >&2; exit 2; }
if [ "$TOOLS" != "$KEEP/tools" ]; then
    GAPS_ROOT=$ROOT GAPS_TOOLS="$KEEP/tools" exec "$KEEP/tools/run-phone.sh" --continue "$OUT" --now "$NOW" ${TEST:+--test-emulator "$TEST"}
fi
BEHAVIOUR=$(fact behaviour)
PURPOSE=$(fact purpose)
TRIALS=$(fact trials)
SESSIONS=$(fact sessions)
OBSERVED=$([ "$BEHAVIOUR" = proc-net ] && echo no || echo yes)
case $BEHAVIOUR in
    proc-net) NEEDS=("$PROBE") ;;
    vpn-seen | loopback) NEEDS=("$PROBE" "$PEER" "$OBSERVER_PKG") ;;
    *) NEEDS=("$PROBE" "$OBSERVER_PKG") ;;
esac
apk_of() { case $1 in "$PROBE") echo gaps-probe ;; "$PEER") echo gaps-probe-peer ;; *) echo gaps-observer ;; esac; }

# --- how a session ends ------------------------------------------------------------------------------------------------
STAGE=start
EVENT=""
DETAIL=""
SESSION_OPEN=no
LOG_PID=""
DIR=""
N=0
RESTORED=no
# Ends the session: the event $1 (refused, failed or void), what the public ledger says $2, and what the terminal says $3. The
# ledger never says why the phone was not free (a call, its owner, its networks): that would tell of its owner's day.
stop() {
    EVENT=$1
    DETAIL=$2
    echo "== stopped at $STAGE: ${3:-$2}" >&2 || true
    case $1 in refused) exit 2 ;; *) exit 1 ;; esac
}
not_free() { stop "$([ "$SESSION_OPEN" = yes ] && echo failed || echo refused)" "the phone was not free" "$1"; }
# Leaves the phone as it was found: an install still under way ended, the log's stream ended, the three apps removed, and
# everything read back. It runs to its end whatever fails in it, a word that cannot be written among them: "set -e" is off from
# here, and the caller that goes on sets it again.
leave_phone() {
    set +e
    [ "$SESSION_OPEN" = yes ] || return 0
    local left pid
    for pid in $INSTALL_PID $LOG_PID; do
        kill "$pid" 2>/dev/null
        wait "$pid" 2>/dev/null
    done
    INSTALL_PID=""
    LOG_PID=""
    if ! remove_apps; then
        RESTORED=no
        echo "!! the lab's apps could not all be removed, or the phone is not there: run lab/run-phone.sh --recover ${MODEL:+--phone $MODEL}${TEST:+--test-emulator $TEST} once it is" >&2
    elif left=$(read_back); then
        RESTORED=yes
        rm -f "$STATE/open"
    else
        RESTORED=no
        echo "!! the phone is not as the session found it: $left. The next session does not start until --recover has read it back" >&2
    fi
    SESSION_OPEN=no
    date +%s >"$STATE/last"
}
# The stop rule (ADR 0048, decision 4): the whole run into build/gaps-hold/, with no row, and its line in that ledger alone.
hold() {
    rm -f "$OUT/rows.csv" "$OUT"/session-*/rows.csv
    mkdir -p "$ROOT/build/gaps-hold"
    mv "$OUT" "$ROOT/build/gaps-hold/$ATTEMPT"
    ledger held "decision 4: $1; the run is in build/gaps-hold/$ATTEMPT" "$ROOT/build/gaps-hold/ledger.csv"
    echo "== held: a registered trigger ($1). The run is in build/gaps-hold/$ATTEMPT, with no row; read it privately (ADR 0048, decision 4)" >&2
}
# Sets the session in $DIR apart: it did not end as it should. Its triggers are read on what it wrote, before any line of the
# public ledger; one that holds takes the whole run to the hold (status 3). Otherwise the session is kept beside the run's
# tools, never counted. A file of it that the privacy check refuses goes at once.
set_apart() {
    local check=0
    python3 -I "$TOOLS/check-lab-privacy.py" --phone "$DIR" 2>"$KEEP/privacy.err" || drop_unclean
    java -cp "$TOOLS/classes" org.visadahyu.lab.gapstools.GapsRows triggers "$DIR" >/dev/null 2>"$KEEP/triggers.err" || check=$?
    if [ "$check" -eq 3 ]; then
        hold "session $N of $SESSIONS, which ended part-way: $(tail -1 "$KEEP/triggers.err")"
        return 3
    fi
    mv "$DIR" "$KEEP/not-counted/session-$N-$(date -u +%Y%m%dT%H%M%SZ)"
}
on_exit() {
    local status=$?
    # The way out is neither interrupted nor ended by a word that cannot be written: the phone is put back first. The adb calls
    # it makes ignore the same signals; their bound ends them.
    set +e
    trap '' INT TERM HUP PIPE
    trap - EXIT
    # A command that failed where none should: the terminal says at least where.
    [ "$status" -eq 0 ] || [ -n "$EVENT" ] || echo "== ended at $STAGE (exit $status)" >&2
    leave_phone
    if [ -n "$DIR" ] && [ -d "$DIR" ]; then
        set_apart
        if [ $? -eq 3 ]; then
            rm -f "$STATE/holder" "$STATE/now"
            exit 3
        fi
        if [ "$RESTORED" != yes ]; then
            [ "$EVENT" = not-restored ] || DETAIL="${DETAIL:-ended at $STAGE}; the phone was not read back as it was found"
            EVENT=not-restored
            status=4
        fi
    fi
    if [ "$status" -ne 0 ] || [ -n "$EVENT" ]; then
        [ "$N" -eq 0 ] || DETAIL="session $N of $SESSIONS: ${DETAIL:-ended at $STAGE}"
        ledger "${EVENT:-failed}" "${DETAIL:-ended at $STAGE}"
    fi
    rm -f "$STATE/holder" "$STATE/now"
    exit "$status"
}
# A file of a session that the privacy check refuses is not kept, whatever the session showed.
drop_unclean() {
    local file
    sed -n 's/^\(.*\/session-[0-9]*\/[^:]*\):.*/\1/p' "$KEEP/privacy.err" | sort -u | while IFS= read -r file; do
        case $file in /*) ;; *) file=$ROOT/$file ;; esac
        case $file in "$DIR"/*) rm -f "$file" ;; esac
    done
    echo "!! a file of the session held something the privacy check refuses: it was deleted, and the session is not counted" >&2
}

name_device
[ "$DEVICE" = "$(fact device)" ] || { echo "this run is of $(fact device)" >&2; exit 2; }
lock_phone || { ledger refused "the phone's lock is held by another run"; exit 2; }
trap on_exit EXIT
trap 'exit 130' INT
trap 'exit 143' TERM HUP

# --- what is read before anything is done ------------------------------------------------------------------------------
CALL_COMMAND=$(checks call-command)
# The call state and the audio mode, read in one adb call and judged by the real-apps lab's rule (device.py): anything but a
# phone at rest stops the session at once. A reading that was slow or empty is made again, twice, and then stops it too.
call_guard() {
    local began text verdict try
    for try in 1 2 3; do
        began=$(date +%s%3N)
        text=$(A_BOUND=10 a_once shell "$CALL_COMMAND") || text=""
        verdict=$(printf '%s\n' "$text" | checks call $(($(date +%s%3N) - began)))
        case $verdict in
            idle) return 0 ;;
            *"is in a call"*) not_free "$verdict" ;;
        esac
        device_wait || stop failed "the phone left adb" "the phone left adb, and did not come back within $WAIT_S s"
        sleep 1
    done
    not_free "$verdict"
}
keyguard() { { a shell dumpsys window policy; a shell dumpsys activity activities; } | checks keyguard; }
# The phone's own networks alone are judged: what the observer's own interface ($1, "-" while it has none) routes is the lab's
# tunnel, which takes the lab's address by design. Another VPN is no part of this: the check of the VPNs finds it.
route_guard() {
    local verdict
    verdict=$(a shell ip -4 route show table all | checks route "$SERVER" "${1:--}" "$([ -n "$TEST" ] && echo emulator || echo phone)") || verdict=unread
    [ "$verdict" = clear ] || not_free "the phone's own network has a route that covers $SERVER, or its routes could not be read ($verdict): a payload could reach a neighbour"
}
# The app on top of the screen, and the one with the focus: read into memory, compared, and named only when it is one of the
# screens that weigh an install.
on_top() {
    { a shell dumpsys activity activities; a shell dumpsys window; } | tr -d '\r' | awk '
        !r && match($0, /(topResumedActivity=|mResumedActivity: )ActivityRecord\{[^ ]* [^ ]* [^ \/]*\//) { r = substr($0, RSTART, RLENGTH); sub(/\/$/, "", r); sub(/.* /, "", r) }
        /mCurrentFocus=/ && !f { f = $0; sub(/.*mCurrentFocus=/, "", f); sub(/^Window\{[^ ]* [^ ]* /, "", f); sub(/[\/}].*/, "", f) }
        END { print (r == "" ? "-" : r) " " (f == "" ? "-" : f) }'
}
INSTALL_SCREENS=' (com\.android\.vending|com\.google\.android\.gms|com\.(google\.|samsung\.)?android\.packageinstaller|android) '
weighs() { [[ " $1 " =~ $INSTALL_SCREENS ]]; }
dialog_guard() {
    local top
    top=$(on_top) || top="- -"
    if weighs "$top"; then
        stop failed "a dialog came up on the phone" "a dialog came up on the phone (Play Protect's, or Android's): it is not answered. Look at the phone"
    fi
}
vpns() { a shell dumpsys connectivity | checks networks "${1:-0}"; }
setting() { a shell settings get "$1" "$2" | tr -d '\r'; }

preflight() {
    STAGE="the checks before session $N"
    if [ -z "$TEST" ]; then
        local today
        today=$(date -u +%Y-%m-%d)
        awk -v model="$MODEL" -v today="$today" '$1 == "consent" && $2 == model && $3 <= today && today <= $4 { found = 1 } END { exit !found }' \
            "$ROOT/docs/platform-gaps/m6-consent.txt" 2>/dev/null ||
            stop refused "no batch agreed for this day" "today ($today, UTC) is in no batch of sessions the maintainer agreed to for $MODEL (docs/platform-gaps/m6-consent.txt)"
    fi
    [ ! -e "$STATE/open" ] || stop refused "an earlier session did not end clean" "an earlier session on this phone did not end clean: run lab/run-phone.sh --recover first"
    identify || stop refused "not the device named, or not there"
    [ "$(prop ro.build.version.sdk)" = "$API" ] || stop refused "not Android 11" "M6 registers Android 11 (API $API) alone"
    call_guard
    local level value name networks
    level=$(a shell dumpsys battery | tr -d '\r' | sed -n 's/^ *level: *\([0-9]*\)$/\1/p' | sed -n 1p)
    [[ $level =~ ^[0-9]+$ ]] && [ "$level" -ge "$BATTERY_MIN" ] || not_free "the battery is at ${level:-an unread level} %, under $BATTERY_MIN %"
    networks=$(vpns) || networks=unread
    [[ $networks == "vpns=0 "* ]] || not_free "a VPN is up on the phone, or its networks could not be read"
    for name in secure:always_on_vpn_app global:hidden_api_policy global:hidden_api_policy_pre_p_apps global:hidden_api_policy_p_apps; do
        value=$(setting "${name%%:*}" "${name#*:}") || value=unread
        case $value in null | "") ;; *) not_free "the setting ${name#*:} is set, or could not be read" ;; esac
    done
    value=$(a shell pm list packages org.visadahyu.lab) || not_free "the phone's packages could not be read"
    [ -z "$value" ] || not_free "an app of the lab is on the phone already; if it was left by a session, run --recover"
    route_guard
    private_dns
    [ "$BEHAVIOUR" != carried-by-system ] || [ "$DNS_EFFECTIVE" = opportunistic ] ||
        not_free "the phone's Private DNS is $DNS_EFFECTIVE: M6 measures the automatic mode, and changes no setting"
    # One wake and one dismissal of a keyguard that asks for nothing; a secure one stays, and the session is refused.
    a_once shell input keyevent KEYCODE_WAKEUP >/dev/null || true
    sleep 1
    a_once shell wm dismiss-keyguard >/dev/null || true
    sleep 2
    value=$(keyguard) || value=unread
    [ "$value" = off ] || not_free "the keyguard shows, or could not be read ($value): unlock the phone first"
}
# The phone's own Private DNS mode, which no session changes: the two settings, and what Android takes from them (unset is
# automatic). The provider's name is never read.
private_dns() {
    local mode default
    mode=$(setting global private_dns_mode) || mode=unread
    default=$(setting global private_dns_default_mode) || default=unread
    DNS_EFFECTIVE=opportunistic
    case $default in off | opportunistic | hostname) DNS_EFFECTIVE=$default ;; null | "") default=unset ;; *) DNS_EFFECTIVE=unread ;; esac
    case $mode in off | opportunistic | hostname) DNS_EFFECTIVE=$mode ;; null | "") mode=unset ;; *) DNS_EFFECTIVE=unread ;; esac
    DNS_WORDS="private-dns mode=$mode default=$default effective=$DNS_EFFECTIVE"
}

# --- a session's parts ---------------------------------------------------------------------------------------------------
phone_now() {
    local load level temperature screen thermal
    load=$(a shell cat /proc/loadavg | awk '{ print $1 }')
    level=$(a shell dumpsys battery | tr -d '\r' | awk '$1 == "level:" && l == "" { l = $2 } $1 == "temperature:" && t == "" { t = $2 / 10 } END { print l + 0, t + 0 }')
    temperature=${level#* }
    screen=$(a shell dumpsys power | tr -d '\r' | awk '/mWakefulness=/ && s == "" { s = /=Awake/ ? "on" : "off" } END { print (s == "" ? "off" : s) }')
    thermal=$(a shell dumpsys thermalservice | tr -d '\r' | awk '/Thermal Status:/ && s == "" { s = $NF } END { print (s ~ /^[0-9]$/ ? s : "unread") }')
    echo "phone_$1 load1=$load battery=${level% *} temperature_c=$temperature screen=$screen thermal=$thermal"
}
one_ui() {
    # Samsung's own version: One UI's, or, where the phone does not name it, its platform's, which is 90000 above.
    local v
    v=$(prop ro.build.version.oneui)
    if ! [[ $v =~ ^[0-9]{5,6}$ ]]; then
        v=$(prop ro.build.version.sep)
        if [[ $v =~ ^[0-9]{5,6}$ ]] && [ "$v" -gt 90000 ]; then v=$((v - 90000)); else v=""; fi
    fi
    if [ -z "$v" ]; then echo none; return 0; fi
    local patch=$((v % 100))
    echo "One UI $((v / 10000)).$((v / 100 % 100))$([ "$patch" -eq 0 ] || echo ".$patch")"
}
identity_facts() {
    local play resolver
    echo "maker $(prop ro.product.manufacturer)"
    echo "maker_version $(one_ui)"
    echo "fingerprint $(prop ro.build.fingerprint)"
    echo "security_patch $(prop ro.build.version.security_patch)"
    play=$(a shell dumpsys package com.google.android.modulemetadata | tr -d '\r' | sed -n 's/^ *versionName=\([0-9]\{4\}-[0-9]\{2\}\).*/\1/p' | sed -n 1p)
    echo "play_update ${play:-none}"
    resolver=$(a shell pm list packages --apex-only --show-versioncode | tr -d '\r' | sed -n 's/^package:\(com\.[a-z.]*resolv\) versionCode:\([0-9]*\)$/\1@\2/p' | sed -n 1p)
    echo "resolver ${resolver:-none}"
}
# One of the lab's apps, installed for the phone's first user alone. While Android weighs it, the screen is watched: whatever
# comes up over what was there ends the session, and is never answered.
install() {
    local app=$1 before now pid code=0 out changed=0
    STAGE="the install of $(apk_of "$app") in session $N"
    call_guard
    dialog_guard
    before=$(on_top) || before="- -"
    out=$KEEP/install.out
    INSTALL_CUT=yes
    INSTALL_BEGAN=$SECONDS
    # What adb says of it is read by the checks alone, which keep "Success" or Android's code; ending them ends adb.
    GAPS_ADB=$ADB GAPS_SERIAL=$SERIAL python3 -I "$CHECKS" install "$KEEP/apks/$(apk_of "$app").apk" "$INSTALL_S" </dev/null >"$out" 2>/dev/null 7>&- &
    pid=$!
    INSTALL_PID=$pid
    while kill -0 "$pid" 2>/dev/null; do
        sleep 1
        now=$(on_top) || now=$before
        if weighs "$now"; then
            kill "$pid" 2>/dev/null || true
            stop failed "a dialog came up on the phone" "a dialog came up while Android weighed the install (Play Protect's, or Android's): it is not answered. Look at the phone"
        fi
        # The activity on top, or the focus where one is named, twice in a row: a focus is nobody's while a screen changes.
        if [ "${now%% *}" != "${before%% *}" ] || { [ "${now#* }" != "${before#* }" ] && [ "${now#* }" != null ] && [ "${now#* }" != - ]; }; then changed=$((changed + 1)); else changed=0; fi
        if [ "$changed" -ge 2 ] && kill -0 "$pid" 2>/dev/null; then
            kill "$pid" 2>/dev/null || true
            stop failed "a screen came up during an install" "a screen came up while Android weighed the install: it is not answered. Look at the phone"
        fi
    done
    wait "$pid" || code=$?
    INSTALL_PID=""
    dialog_guard
    if [ "$code" -ne 0 ] || ! grep -q '^Success' "$out"; then
        code=$(grep -oE 'INSTALL_[A-Z_]+' "$out" | sed -n 1p || true)
        rm -f "$out"
        stop failed "an install was refused${code:+ ($code)}" "the phone refused the install${code:+: $code}, or it did not end in time"
    fi
    rm -f "$out"
    INSTALL_CUT=no
    installed "$app" || stop failed "an install was not found" "the app is not on the phone after its install"
}
UID_OBSERVER=0
LAB_UIDS=""
lab_uids() {
    a shell cmd package list packages -U org.visadahyu.lab | tr -d '\r' | grep -E '^package:org\.visadahyu\.lab\.(gapsprobe|gapsprobe\.peer|gapsobserver) uid:[0-9]+$' | LC_ALL=C sort >"$DIR/uids.txt"
    LAB_UIDS=$(sed 's/.* uid://' "$DIR/uids.txt" | paste -sd' ' -)
    UID_OBSERVER=$(sed -n "s/^package:$OBSERVER_PKG uid://p" "$DIR/uids.txt")
    [ -n "$LAB_UIDS" ] && { [ "$OBSERVED" = no ] || [ -n "$UID_OBSERVER" ]; } || stop failed "the lab's apps have no UID"
}
kv() { sed -n "s/.*\(^\| \)$1=\([^ ]*\).*/\2/p" <<<"$2"; }
observer_state() { a shell dumpsys activity service "$OBSERVER_SERVICE" | checks observer; }
# Reads the VPNs into $networks: none, or the observer's alone, and no app set always-on; else the session ends here.
no_other_vpn() {
    local always
    always=$(setting secure always_on_vpn_app) || always=unread
    case $always in null | "") ;; *) not_free "an app is set as the phone's always-on VPN, or that could not be read" ;; esac
    networks=$(vpns "$UID_OBSERVER") || networks=unread
    [[ $networks == "vpns=0 "* ]] || [[ $networks =~ ^vpns=1\ ours=(yes|late)\  ]] ||
        not_free "a VPN that is not the lab's observer's is up on the phone, or its networks could not be read: it is left alone"
}
# The observer's tunnel up, with the routes $1 and the apps $2, and an end of its own: its consent is the app-op that an
# uninstall takes away, its start is the lab's own screen, and the tunnel must be the phone's only VPN and the observer's.
observer_start() {
    local state="" networks try _
    STAGE="the observer's start in session $N"
    a shell appops set --user 0 "$OBSERVER_PKG" ACTIVATE_VPN allow >/dev/null
    a shell appops get --user 0 "$OBSERVER_PKG" ACTIVATE_VPN | tr -d '\r' | grep 'allow' >/dev/null || stop failed "the observer has no VPN consent"
    # Its start prepares it as Android's VPN app, which takes the slot from a VPN that is up: so none may be, just before each
    # start, and no app may be set always-on. One that is up and is not the observer's ends the session, and nothing is tried
    # again; the observer's own, come up late, is waited for and not started twice. (The observer looks once more itself.)
    for try in 1 2; do
        no_other_vpn
        route_guard "$(kv iface "$networks")"
        call_guard
        dialog_guard
        no_other_vpn
        [[ $networks == "vpns=1 "* ]] ||
            a_once shell am start -n "$OBSERVER_PKG/$OBSERVER_PKG.GapsObserver" --es routes "$1" --es apps "$2" --ez phone true --ei lifetime_s "$LIFETIME_S" >/dev/null || true
        for _ in $(seq 1 15); do
            sleep 1
            no_other_vpn
            [[ $networks == "vpns=1 ours=yes "* ]] || continue
            state=$(observer_state) || state=""
            [ "$(kv running "$state")" != true ] || break 2
        done
        state=""
    done
    [ -n "$state" ] || stop failed "the observer's tunnel did not come up"
    # What was asked for: a tunnel without its end, or with an app in it that is not the lab's, is no tunnel for a phone. The
    # observer names every lab app it would take, whether it is there or not (Android 11 refuses none that is missing).
    local list app
    list=$(kv list "$state")
    case $2 in
        peer) [ "$list" = "$PEER" ] || list="" ;;
        *) for app in "${NEEDS[@]}"; do [ "$app" = "$OBSERVER_PKG" ] || [[ ",$list," == *",$app,"* ]] || list=""; done ;;
    esac
    [[ $list =~ ^org\.visadahyu\.lab\.[a-z0-9.]+(,org\.visadahyu\.lab\.[a-z0-9.]+)*$ ]] && [ "$(kv routes "$state")" = "$1" ] &&
        [ "$(kv apps "$state")" = "$2" ] && [ "$(kv lifetime_s "$state")" = "$LIFETIME_S" ] || stop failed "the observer's tunnel is not the one asked for"
}
observer_stop() {
    local networks _
    a shell am force-stop "$PROBE" >/dev/null
    # The stop is asked by a screen of the observer's, which no call may find on it. A call ends the session here, and the way
    # out stops the observer without a screen.
    call_guard
    a_once shell am start -n "$OBSERVER_PKG/$OBSERVER_PKG.GapsObserver" --es action stop >/dev/null || true
    for _ in $(seq 1 15); do
        sleep 1
        networks=$(vpns) || networks=""
        [[ $networks != "vpns=0 "* ]] || return 0
        [ "$_" != 8 ] || a shell am force-stop "$OBSERVER_PKG" >/dev/null
    done
    stop failed "the observer's tunnel did not go down"
}
# The observer's flows now, redacted on the stream (lab/redact-phone.awk).
flows() { a shell dumpsys activity service "$OBSERVER_SERVICE" | tr -d '\r' | sed -n 's/^ *flow //p' | awk -v lab="$LAB_UIDS" -f "$TOOLS/redact-phone.awk"; }
SINCE=""
# The observer's tunnel read at the step $1, "before" or "after" ($2), into observed.txt: a tunnel that is not up, or not the
# one the step began with, voids the session.
observer_read() {
    local state since same=yes
    state=$(observer_state) || state="running=no-dump"
    since=$(kv since "$state")
    if [ "$2" = before ]; then SINCE=$since; elif [ "$since" != "$SINCE" ]; then same=no; fi
    since=${since:-0}
    echo "observer step=$1 at=$2 running=$(kv running "$state") since=${since:0:10} same=$same starts=$(kv starts "$state") routes=$(kv routes "$state") apps=$(kv apps "$state") lifetime_s=$(kv lifetime_s "$state") overflow=$(kv overflow "$state")" >>"$DIR/observed.txt"
    [ "$(kv running "$state")" = true ] && [ "$same" = yes ] && [ "$(kv overflow "$state")" = 0 ] ||
        stop void "the observer's tunnel changed over a step" "the observer's tunnel was not the same around $1: the session is void"
    [ "$2" = after ] || [ "$(kv left_s "$state")" -ge "${GAPS_PHONE_LEFT_S:-150}" ] || stop failed "the observer's tunnel had too little time left"
}
said() { grep -qF -- "$1" "$DIR/probe.log"; }
# Waits up to $2 seconds for the probe's line $1, reading the call state meanwhile: a call stops the session at once.
wait_line() {
    local until=$((SECONDS + $2))
    while [ "$SECONDS" -lt "$until" ]; do
        ! said "$1" || return 0
        call_guard
        sleep 1
    done
    ! said "$1" || return 0
    stop failed "a step of the probe did not end" "no line '$1' after $2 s"
}
# The step $1 counts only when the probe ran it whole: no error of its own, no line withheld, and, for a timing step ($2, its
# trials), one line for each trial. A step cut short by an error ends with "done" too.
step_whole() {
    ! said "$BEHAVIOUR $1 error" && ! said "withheld:" ||
        stop failed "a step of the probe ended in an error, or a line of it was withheld" "the probe's step $1 ended in an error, or logged something the privacy check does not allow, which was not written"
    [ -z "${2:-}" ] || [ "$(sed -n "s/^$BEHAVIOUR $1 trial=\([0-9]*\) .*/\1/p" "$DIR/probe.log" | sort -n | uniq | wc -l)" -eq "$2" ] ||
        stop failed "a step of the probe has not all its trials"
}
# Starts the probe ($1: its package) for the behaviour's step $2, once: a start sent twice would be two steps. Before it, the
# phone is read again: at rest, no dialog, its routes clear of the lab's address, and the VPN the step needs.
probe() {
    local app=$1 step=$2 want=$3 networks
    shift 3
    STAGE="$step in session $N"
    dialog_guard
    networks=$(vpns "$UID_OBSERVER") || networks=unread
    case $want in
        none) [[ $networks == "vpns=0 "* ]] || stop void "a VPN was up in a step without one" ;;
        *) [[ $networks == "vpns=1 ours=yes "* ]] || stop void "the observer's tunnel was not the phone's only VPN" ;;
    esac
    route_guard "$(kv iface "$networks")"
    call_guard
    a_once shell am start -f 0x10008000 -n "$app/$PROBE.GapsProbe" --es behaviour "$BEHAVIOUR" --es step "$step" --ez phone true "$@" >/dev/null ||
        stop failed "the probe did not start"
}
# One timing step: the flows that are new over it, and a count of the others.
timed_step() {
    local step=$1 before others
    observer_read "$step" before
    before=$KEEP/flows-before
    flows >"$before"
    probe "$PROBE" "$step" ours --ei trials "$TRIALS"
    wait_line "$BEHAVIOUR $step done" $((TRIALS * 6 + 60))
    sleep "$SETTLE_S"
    flows >"$KEEP/flows-after"
    others=$(($(sed -n 's/^others //p' "$KEEP/flows-after") - $(sed -n 's/^others //p' "$before")))
    { new_flows "$before" <"$KEEP/flows-after"; echo "others $((others < 0 ? 0 : others))"; } >"$DIR/flows-$step.txt"
    rm -f "$before" "$KEEP/flows-after"
    observer_read "$step" after
    ! said "$BEHAVIOUR $step stopped" || stop void "the probe found itself outside the tunnel" "the probe's network was no VPN at a trial of $step, and it sent no more: the session is void"
    step_whole "$step" "$TRIALS"
}

proc_net() {
    probe "$PROBE" once none
    wait_line "proc-net once done" 30
    step_whole once
}
vpn_seen() {
    probe "$PROBE" none none
    wait_line "vpn-seen none done" 30
    step_whole none
    local phase
    for phase in inside left-out; do
        observer_start lab "$([ "$phase" = inside ] && echo lab || echo peer)"
        observer_read "$phase" before
        probe "$PROBE" "$phase" ours
        wait_line "vpn-seen $phase done" 30
        step_whole "$phase"
        observer_read "$phase" after
        observer_stop
    done
}
loopback() {
    observer_start all lab
    observer_read exchange before
    flows >"$DIR/flows-before.txt"
    probe "$PROBE" listen ours
    wait_line "loopback listen ready" 30
    probe "$PEER" connect ours
    wait_line "loopback connect done" 40
    wait_line "loopback listen done" 70
    step_whole listen
    step_whole connect
    sleep "$SETTLE_S"
    flows >"$DIR/flows-after.txt"
    observer_read exchange after
}
short_lived() {
    observer_start lab lab
    local step
    for step in udp-closed udp-open tcp-closed tcp-open; do timed_step "$step"; done
}
carried_by_system() {
    observer_start lab lab
    timed_step resolve-opportunistic
}

session() {
    local app since
    preflight
    STAGE="what the phone is before session $N"
    snapshot >"$STATE/now" || stop refused "the phone could not be read whole before the session"
    INSTALL_CUT=no
    RESTORED=no
    DIR=$OUT/session-$N
    mkdir "$DIR"
    # From here the phone may be changed: what it was is on this computer first, for whoever puts it back.
    mv "$STATE/now" "$STATE/open"
    SESSION_OPEN=yes
    {
        grep -E '^(behaviour|android|api) ' "$OUT/run.txt"
        echo "date $(date -u +%Y-%m-%dT%H:%M:%SZ)"
        grep -E '^(probe_commit|tools_sha256|purpose|trials|device|test_emulator|parts|lab_apk_sha256|observer_apk_sha256) ' "$OUT/run.txt"
        echo "session $N/$SESSIONS"
        if [ "$OBSERVED" = yes ]; then
            echo "observer reference"
            echo "observer_routes $([ "$BEHAVIOUR" = loopback ] && echo all || echo lab)"
            echo "observer_apps $([ "$BEHAVIOUR" = vpn-seen ] && echo lab,peer || echo lab)"
        fi
        echo "capture none"
        echo "started $(date +%s)"
        phone_now before
        echo "run runs/$ATTEMPT/session-$N"
    } >"$DIR/run.txt"
    identity_facts >"$DIR/image.txt"
    : >"$DIR/probe.log"
    [ "$BEHAVIOUR" != carried-by-system ] || echo "$DNS_WORDS" >"$DIR/observed.txt"
    for app in "${NEEDS[@]}"; do install "$app"; done
    lab_uids
    since=$(a shell date +%s | tr -d '\r')
    [[ $since =~ ^[0-9]{10}$ ]] || stop failed "the phone's clock was not read"
    GAPS_ADB=$ADB GAPS_SERIAL=$SERIAL python3 -I "$CHECKS" log "$DIR/probe.log" "$since.000" </dev/null >/dev/null 2>&1 7>&- &
    LOG_PID=$!
    "${BEHAVIOUR//-/_}"
    phone_now after >>"$DIR/run.txt"
    sleep 1
    ! said "withheld:" || stop failed "a line of the probe was withheld"
    echo "ended yes" >>"$DIR/run.txt"
    STAGE="the end of session $N"
    leave_phone
    set -e
    [ "$RESTORED" = yes ] || { EVENT=not-restored; DETAIL="the phone was not read back as it was found"; exit 4; }
    echo "restored yes" >>"$DIR/run.txt"
    echo "finished $(date +%s)" >>"$DIR/run.txt"
    if ! python3 -I "$TOOLS/check-lab-privacy.py" --phone "$DIR" 2>"$KEEP/privacy.err"; then
        cat "$KEEP/privacy.err" >&2
        stop failed "the privacy check refused the session"
    fi
    # The session's own rows: a registered trigger holds the whole run at once.
    local status=0
    java -cp "$TOOLS/classes" org.visadahyu.lab.gapstools.GapsRows row "$DIR" >"$DIR/rows.csv" 2>"$KEEP/rows.err" || status=$?
    if [ "$status" -eq 3 ]; then
        DIR=""
        hold "session $N of $SESSIONS: $(tail -1 "$KEEP/rows.err")"
        trap - EXIT
        rm -f "$STATE/holder"
        exit 3
    fi
    [ "$status" -eq 0 ] || stop failed "the session gives no row" "$(tail -1 "$KEEP/rows.err")"
    DIR=""
    ledger session "session $N of $SESSIONS done"
    echo "== session $N of $SESSIONS done, and the phone read back as it was found"
}

mkdir -p "$KEEP/not-counted"
# What a killed script left: a session that never said how it ended. It is set apart as any that failed, and has its line now.
for left in "$OUT"/session-*; do
    if [ ! -d "$left" ] || { [ -s "$left/rows.csv" ] && grep -qxF "restored yes" "$left/run.txt"; }; then continue; fi
    N=${left##*-}
    DIR=$left
    if ! set_apart; then
        trap - EXIT
        rm -f "$STATE/holder"
        exit 3
    fi
    DIR=""
    ledger failed "session $N of $SESSIONS: the script was killed; the session was set apart at the next start"
done
made=0
while [ "$made" -lt "$NOW" ]; do
    N=1
    while [ -d "$OUT/session-$N" ]; do N=$((N + 1)); done
    [ "$N" -le "$SESSIONS" ] || break
    # A session that failed or is void is made again, twice at most, whatever it showed (M6's pre-registration).
    tries=$(find "$KEEP/not-counted" -maxdepth 1 -name "session-$N-*" | wc -l)
    [ "$tries" -lt 3 ] || stop refused "the session failed three times: the run ends" "session $N failed three times: this run ends here; start a new one after reading why"
    # The last session of a counted timing run starts 6 hours or more after the first one did, or the run could never give its
    # row: made too early, it would spend a session on the phone for nothing.
    if [ "$PURPOSE" = m6 ] && [ "$N" -eq "$SESSIONS" ] && [ "$N" -gt 1 ]; then
        case $BEHAVIOUR in
            short-lived | carried-by-system)
                due=$(($(sed -n 's/^started //p' "$OUT/session-1/run.txt") + SPAN_S))
                [ "$(date +%s)" -ge "$due" ] ||
                    stop refused "the last session comes 6 hours or more after the first" "a timing run's last session starts 6 hours or more after its first (M6's pre-registration): --continue it from $(date -u -d "@$due" +%Y-%m-%dT%H:%M:%SZ)" ;;
        esac
    fi
    last=$(cat "$STATE/last" 2>/dev/null || echo 0)
    rest=$((last + GAP_S - $(date +%s)))
    if [ "$rest" -gt 0 ]; then
        echo "== waiting $rest s: two sessions on the phone are at least $GAP_S s apart"
        sleep "$rest"
    fi
    echo "== session $N of $SESSIONS: $BEHAVIOUR on $DEVICE"
    session
    made=$((made + 1))
done
N=1
while [ -d "$OUT/session-$N" ]; do N=$((N + 1)); done
if [ "$N" -le "$SESSIONS" ]; then
    echo "== $((N - 1)) of $SESSIONS sessions made; the next: lab/run-phone.sh --continue $OUT${TEST:+ --test-emulator $TEST}"
    N=0
    exit 0
fi
N=0
STAGE=rows
status=0
java -cp "$TOOLS/classes" org.visadahyu.lab.gapstools.GapsRows row "$OUT" >"$OUT/rows.csv" 2>"$KEEP/rows.err" || status=$?
if [ "$status" -eq 3 ]; then
    hold "the run's rows: $(tail -1 "$KEEP/rows.err")"
    trap - EXIT
    rm -f "$STATE/holder"
    exit 3
fi
[ "$status" -eq 0 ] || { rm -f "$OUT/rows.csv"; stop failed "the run gives no row" "$(tail -1 "$KEEP/rows.err")"; }
ledger "done" "rows in build"
cat "$OUT/rows.csv"
echo "== done: $OUT, $SESSIONS session(s)"
[ "$PURPOSE" = smoke ] || echo "   promote it after reading its rows: lab/promote.sh $OUT"
