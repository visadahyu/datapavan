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
# shellcheck source=lab/phone-lib.sh
. "${TOOLS:-$ROOT/lab}/phone-lib.sh"

RUNNER=run-phone.sh
# The probe and its peer before the observer, so that nothing of theirs is still sending when the tunnel goes.
LAB_APPS=("$PROBE" "$PEER" "$OBSERVER_PKG")
usage() {
    awk 'NR >= 6 { if (/^# A session installs/) exit; print }' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2
    exit 2
}
serves() { case $1 in proc-net | vpn-seen | loopback | short-lived | carried-by-system) ;; *) return 1 ;; esac; }
parts_of() { [ "$1" != carried-by-system ] || echo resolver; }
observed() { if [ "$1" = proc-net ]; then echo no; else echo yes; fi; }
needs_of() {
    case $1 in
        proc-net) NEEDS=("$PROBE") ;;
        vpn-seen | loopback) NEEDS=("$PROBE" "$PEER" "$OBSERVER_PKG") ;;
        *) NEEDS=("$PROBE" "$OBSERVER_PKG") ;;
    esac
}
apk_of() { case $1 in "$PROBE") echo gaps-probe ;; "$PEER") echo gaps-probe-peer ;; *) echo gaps-observer ;; esac; }
build_apps() {
    cp "$("$ROOT/lab/gaps-probe/build.sh" | tail -1)" "$1/gaps-probe.apk"
    cp "$("$ROOT/lab/gaps-probe/build.sh" --peer | tail -1)" "$1/gaps-probe-peer.apk"
    cp "$("$ROOT/lab/gaps-observer/build.sh" | tail -1)" "$1/gaps-observer.apk"
}
agreed() {
    awk -v model="$1" -v today="$2" '$1 == "consent" && $2 == model && $3 <= today && today <= $4 { found = 1 } END { exit !found }' "$3" 2>/dev/null
}
# Two sessions on the phone are 10 minutes apart or more, whatever they run.
rest_before() {
    local last rest
    last=$(cat "$STATE/last" 2>/dev/null || echo 0)
    rest=$((last + GAP_S - $(date +%s)))
    if [ "$rest" -gt 0 ]; then
        echo "== waiting $rest s: two sessions on the phone are at least $GAP_S s apart"
        sleep "$rest"
    fi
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
short_lived() {
    observer_start lab lab
    local step
    for step in udp-closed udp-open tcp-closed tcp-open; do timed_step "$step"; done
}
carried_by_system() {
    observer_start lab lab
    timed_step resolve-opportunistic
}

phone_main "$@"
