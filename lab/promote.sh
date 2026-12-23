#!/usr/bin/env bash
# Promotes one run of lab/run.sh from build/ into the published runs, docs/platform-gaps/runs/, after its checks
# (M1's pre-registration, docs/platform-gaps/M1-PREREGISTRATION.md; for one-vpn, M2's,
# docs/platform-gaps/M2-PREREGISTRATION.md; for adb-trace, M3's, docs/platform-gaps/M3-PREREGISTRATION.md; for lockdown,
# M4's, docs/platform-gaps/M4-PREREGISTRATION.md; for a run on the lab's phone, M6's, docs/platform-gaps/M6-PREREGISTRATION.md):
#
#   lab/promote.sh build/gaps-out/<run>
#
# - the run is not a smoke run, and its raw output is whole (run.txt, image.txt, capture.txt, uids.txt; in a run of
#   several boots, in each boot's directory, beside the run's own run.txt and rows.csv);
# - its purpose names the pre-registration it is counted under: one-vpn's runs are M2's ("m2"), adb-trace's M3's
#   ("m3"), lockdown's M4's ("m4"), every other behaviour's M1's ("m1", or "third" for a timing row's third run); a run of
#   lab/run-phone.sh, whose run.txt names a device, is M6's ("m6"), whatever its behaviour, and no other run is;
# - it ran the registered code on the registered build, in its run.txt and every boot's: its tools from a commit
#   without changes not committed (probe_commit without "-dirty"), at or after the last commit of its
#   pre-registration (M1-PREREGISTRATION.md for an M1 run, M2-PREREGISTRATION.md for an M2 run, M3-PREREGISTRATION.md
#   for an M3 run), so never tools older than the rules they apply; and Advanced's APK is that step's build, the one
#   docs/platform-gaps/m1-build.txt pins by its SHA-256 for M1 (m2-build.txt for M2 and for M3, which runs M2's build,
#   whose parts advanced must name it), with lab/build-advanced.sh's record of a commit without changes
#   (network_built_from neither "unrecorded", "record-does-not-match" nor "-dirty"); M4 pins no build: lockdown's VPN is
#   the reference observer alone (its rows' "observers" says why), and a lockdown run that names a build of Advanced is
#   refused; each of its boots holds lockdown.txt and lockdown-flows.txt;
# - an M2 or M3 run's every boot records its grants and that no reader had special access: its "special_access" line
#   lists every grant its steps made (run_grants, recorded, never refused), and must say hidden_api_policy unset
#   ("null") and "get_app_ops_stats_granted=none";
# - an M6 run's every session (session-<i>/, in place of a boot) says "capture none", which stands for the capture.txt that
#   every emulator's boot must have, "ended yes" and "restored yes"; none names a build of Advanced, a serial or the dry
#   run's emulator, and each was made on a day of a batch that docs/platform-gaps/m6-consent.txt records for that phone ("consent"
#   for sessions with nobody there; "attended", with its behaviours, for a run of lab/run-phone-attended.sh, which says so);
# - its rows, made again from the raw output by GapsRows, give no pre-registered trigger, and a timing run says
#   "quiet yes" and "alone yes" (GapsRows refuses it otherwise);
# - the privacy check (scripts/check-lab-privacy.py) passes on the run alone;
# - no published run has its name.
# Then the run is copied into docs/platform-gaps/runs/<run>, and the ledger says "promoted"; a run that fails a
# check stays where it is, and the ledger says "not-promoted" with the reason. Its rows reach results.csv only by
# GapsRows add or repeat, a person's step after reading them (ADR 0048, decision 4).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
[ $# -eq 1 ] && [ -d "$1" ] || { echo "usage: $0 RUN_DIR (a run of lab/run.sh or lab/run-phone.sh under build/)" >&2; exit 2; }
RUN=$(cd "$1" && pwd)
NAME=$(basename "$RUN")
DOCS="$ROOT/docs/platform-gaps"
LEDGER="$DOCS/ledger.csv"
mkdir -p "$ROOT/build"
fact() { sed -n "s/^$1 //p" "$RUN/run.txt" | head -1; }
# The same fact of another run.txt ($2).
fact_of() { sed -n "s/^$1 //p" "$2" | head -1; }

# One line of the ledger ($LEDGER, the public one unless the caller names the hold's): the event $1, its detail $2.
ledger() {
    local parts detail
    parts=$(fact parts)
    parts=${parts:--}
    detail=$(printf '%s' "${2//"$ROOT"\//}" | tr ',"\n' ';  ' | cut -c1-200)
    (
        flock 8
        [ -s "$LEDGER" ] || echo "when,attempt,behaviour,api,parts,purpose,network_apk_sha256,event,detail" >"$LEDGER"
        echo "$(date -u +%Y-%m-%dT%H:%M:%SZ),$NAME,$(fact behaviour),$(fact api),${parts//,/+},$(fact purpose),$(fact network_apk_sha256 | grep . || echo -),$1,${detail:--}" >>"$LEDGER"
    ) 8>"$ROOT/build/gaps-ledger.lock"
}
refuse() {
    echo "not promoted: $1" >&2
    ledger not-promoted "$1"
    exit 1
}

case $RUN/ in "$ROOT"/build/*) ;; *) echo "$RUN is not under $ROOT/build" >&2; exit 2 ;; esac
DEVICE=$(fact device)
if [ -n "$DEVICE" ]; then
    # A run on a phone (M6): its sessions, each with no capture and saying so.
    for file in run.txt rows.csv; do
        [ -s "$RUN/$file" ] || refuse "no $file in the run"
    done
    [ -z "$(fact test_emulator)" ] || refuse "a dry run on an emulator tests the tools and is never promoted"
    [[ $(fact sessions) =~ ^[1-9][0-9]?$ ]] || refuse "a run on a phone names no sessions"
    for i in $(seq 1 "$(fact sessions)"); do
        for file in run.txt image.txt uids.txt probe.log; do
            [ -s "$RUN/session-$i/$file" ] || refuse "no session-$i/$file in the run"
        done
        [ "$(fact_of device "$RUN/session-$i/run.txt")" = "$DEVICE" ] || refuse "session-$i is not of $DEVICE"
        for want in "capture none" "ended yes" "restored yes"; do
            grep -qxF "$want" "$RUN/session-$i/run.txt" || refuse "session-$i/run.txt does not say \"$want\""
        done
        ! grep -qE '^(serial|test_emulator) ' "$RUN/session-$i/run.txt" || refuse "session-$i/run.txt names a serial or the dry run's emulator"
        # The maintainer's word for the day it was made (ADR 0048's amendment of 2026-12-21, "Consent"); a session that a person
        # confirmed has a word of its own, for a visit and its behaviours (the amendment of 2026-12-22), and neither covers the other.
        [ "$(fact_of attended "$RUN/session-$i/run.txt")" = "$(fact attended)" ] || refuse "session-$i and the run do not say the same of a person beside the phone"
        awk -v model="$DEVICE" -v day="$(fact_of date "$RUN/session-$i/run.txt" | cut -c1-10)" -v behaviour="$(fact behaviour)" \
            -v kind="$([ "$(fact attended)" = yes ] && echo attended || echo consent)" \
            '$1 == kind && $2 == model && $3 <= day && day <= $4 && (kind == "consent" || index("," $7 ",", "," behaviour ",")) { found = 1 } END { exit !found }' \
            "$DOCS/m6-consent.txt" 2>/dev/null ||
            refuse "session-$i was made on a day of no batch agreed for $DEVICE (m6-consent.txt)"
    done
elif [ -n "$(fact boots)" ]; then
    for file in run.txt rows.csv; do
        [ -s "$RUN/$file" ] || refuse "no $file in the run"
    done
    for i in $(seq 1 "$(fact boots)"); do
        for file in run.txt image.txt capture.txt uids.txt; do
            [ -s "$RUN/boot-$i/$file" ] || refuse "no boot-$i/$file in the run"
        done
    done
else
    for file in run.txt image.txt capture.txt uids.txt rows.csv; do
        [ -s "$RUN/$file" ] || refuse "no $file in the run"
    done
fi
# The pre-registration the run is counted under: M2's for one-vpn, M3's for adb-trace, M1's for every other behaviour.
case $(fact behaviour):$(fact purpose) in
    *:smoke) refuse "a smoke run tests the tools and is never promoted" ;;
    *:m6)
        [ -n "$DEVICE" ] || refuse "the purpose m6 is a phone's (M6's pre-registration), and the run names no device"
        STEP=M6 ;;
    one-vpn:m2) STEP=M2 ;;
    one-vpn:m1 | one-vpn:third | one-vpn:m3 | one-vpn:m4) refuse "a one-vpn run is counted under M2's pre-registration: its purpose is m2, not $(fact purpose)" ;;
    adb-trace:m3) STEP=M3 ;;
    adb-trace:m1 | adb-trace:third | adb-trace:m2 | adb-trace:m4) refuse "an adb-trace run is counted under M3's pre-registration: its purpose is m3, not $(fact purpose)" ;;
    lockdown:m4) STEP=M4 ;;
    lockdown:*) refuse "a lockdown run is counted under M4's pre-registration: its purpose is m4, not $(fact purpose)" ;;
    *:m2) refuse "the purpose m2 is one-vpn's (M2's pre-registration), not $(fact behaviour)'s" ;;
    *:m3) refuse "the purpose m3 is adb-trace's (M3's pre-registration), not $(fact behaviour)'s" ;;
    *:m4) refuse "the purpose m4 is lockdown's (M4's pre-registration), not $(fact behaviour)'s" ;;
    *:m1 | *:third) STEP=M1 ;;
    *) refuse "the run names no purpose of M1's, M2's, M3's, M4's or M6's tools" ;;
esac
[ -z "$DEVICE" ] || [ "$STEP" = M6 ] || refuse "a run on a phone is counted under M6's pre-registration: its purpose is m6, not $(fact purpose)"
[ "$(fact run)" = "runs/$NAME" ] || refuse "run.txt names $(fact run), not runs/$NAME"
# lockdown's own raw output (M4), in each boot: its facts and the capture's summary by window.
if [ "$STEP" = M4 ] && [ -n "$(fact boots)" ]; then
    for i in $(seq 1 "$(fact boots)"); do
        for file in lockdown.txt lockdown-flows.txt; do
            [ -s "$RUN/boot-$i/$file" ] || refuse "no boot-$i/$file in the run"
        done
    done
fi
[ ! -e "$DOCS/runs/$NAME" ] || refuse "a published run is named $NAME already"

# The registered code and build, in the run's run.txt and in every boot's: the step's own pre-registration and pin.
# M3 runs M2's build of Advanced (M3's pre-registration): its pin is m2-build.txt.
PINNED=$([ "$STEP" = M3 ] && echo M2 || echo "$STEP")
PIN="$DOCS/$(tr '[:upper:]' '[:lower:]' <<<"$PINNED")-build.txt"
# M4 and M6 pin no build (their VPN is the reference observer alone), so they have no pin file to read.
pinned=""
[ "$STEP" = M4 ] || [ "$STEP" = M6 ] || pinned=$(sed -n 's/^network_apk_sha256 \([0-9a-f]\{64\}\)$/\1/p' "$PIN" 2>/dev/null | head -1)
prereg=$(git -C "$ROOT" log -1 --format=%H -- "docs/platform-gaps/$STEP-PREREGISTRATION.md")
[ -n "$prereg" ] || refuse "no commit of $STEP's pre-registration ($STEP-PREREGISTRATION.md) in this repository"
texts=("$RUN/run.txt")
if [ -n "$(fact boots)" ]; then
    for i in $(seq 1 "$(fact boots)"); do texts+=("$RUN/boot-$i/run.txt"); done
fi
[ -z "$DEVICE" ] || for i in $(seq 1 "$(fact sessions)"); do texts+=("$RUN/session-$i/run.txt"); done
for text in "${texts[@]}"; do
    where=${text#"$RUN/"}
    commit=$(fact_of probe_commit "$text")
    case $commit in
        "") refuse "$where names no probe_commit" ;;
        *-dirty) refuse "$where: its tools had changes not committed ($commit)" ;;
    esac
    git -C "$ROOT" cat-file -e "$commit^{commit}" 2>/dev/null || refuse "$where: its tools' commit $commit is not in this repository"
    git -C "$ROOT" merge-base --is-ancestor "$prereg" "$commit" ||
        refuse "$where: its tools ($commit) are older than the pre-registration's last commit (${prereg:0:12}, $STEP-PREREGISTRATION.md)"
    sha=$(fact_of network_apk_sha256 "$text")
    from=$(fact_of network_built_from "$text")
    # M4 runs no build of Advanced: the reference observer alone is lockdown's VPN (ADR 0048's lockdown amendment).
    if [ "$STEP" = M4 ] && [ -n "$sha" ] && [ "$sha" != - ]; then
        refuse "$where: a lockdown run names a build of Advanced ($sha); its VPN is the reference observer alone (M4's pre-registration)"
    fi
    # Nor does a phone: the reference observer is its only VPN (ADR 0048's amendment of 2026-12-21).
    if [ "$STEP" = M6 ] && [ -n "$sha$from" ]; then
        refuse "$where: a run on a phone names a build of Advanced; its only VPN is the reference observer (M6's pre-registration)"
    fi
    # M2's part advanced runs Advanced's build as its first VPN, and M3's reads Advanced's audit: the run and every boot
    # must name it.
    if { [ "$STEP" = M2 ] || [ "$STEP" = M3 ]; } && [ "$(fact parts)" = advanced ] && { [ -z "$sha" ] || [ "$sha" = - ]; }; then
        refuse "$where: a run of $(fact behaviour)'s part advanced names no build of Advanced (network_apk_sha256)"
    fi
    if [ -n "$sha" ] && [ "$sha" != - ]; then
        case $from in
            "" | unrecorded) refuse "$where: Advanced's build has no record of what it was built from" ;;
            record-does-not-match) refuse "$where: Advanced's APK is not the one its record names" ;;
            *-dirty) refuse "$where: Advanced was built with changes not committed ($from)" ;;
        esac
        [ -n "$pinned" ] || refuse "$PIN pins no build of Advanced (network_apk_sha256)"
        [ "$sha" = "$pinned" ] || refuse "$where: Advanced's build $sha is not $PINNED's, $pinned ($PIN)"
    fi
done
# M2 and M3: no reader had special access in any boot, as its run.txt reads it at the boot's end (lab/run.sh): no
# GET_APP_OPS_STATS granted, no hidden_api_policy set. The grants its steps made (run_grants) are recorded, not refused.
if [ "$STEP" = M2 ] || [ "$STEP" = M3 ]; then
    boots=("$RUN/run.txt")
    if [ -n "$(fact boots)" ]; then
        boots=()
        for i in $(seq 1 "$(fact boots)"); do boots+=("$RUN/boot-$i/run.txt"); done
    fi
    for text in "${boots[@]}"; do
        where=${text#"$RUN/"}
        access=$(fact_of special_access "$text")
        [ -n "$access" ] || refuse "$where records no special_access line"
        for want in hidden_api_policy=null get_app_ops_stats_granted=none; do
            case " $access " in
                *" $want "*) ;;
                *) refuse "$where: a reader may have had special access ($access)" ;;
            esac
        done
    done
fi

mkdir -p "$ROOT/build"
(
    flock 9
    "$ROOT/lab/gaps-tools/build.sh" >/dev/null
) 9>"$ROOT/build/gaps-build.lock"
status=0
# The rows alone: GapsRows's words on stderr go to a file, never into the rows compared below.
errors="$ROOT/build/gaps-promote.err"
rows=$(java -cp "$ROOT/build/gaps-tools/classes" org.visadahyu.lab.gapstools.GapsRows row "$RUN" 2>"$errors") || status=$?
# A trigger here means the run was not stopped when it ran: it goes to the hold now, with no row.
if [ "$status" -eq 3 ]; then
    mkdir -p "$ROOT/build/gaps-hold"
    LEDGER="$ROOT/build/gaps-hold/ledger.csv" ledger held "decision 4: found at promotion; the run is in build/gaps-hold/$NAME"
    mv "$RUN" "$ROOT/build/gaps-hold/$NAME"
    echo "stopped: a pre-registered trigger holds; the run is in build/gaps-hold/$NAME (ADR 0048, decision 4)" >&2
    exit 3
fi
[ "$status" -eq 0 ] || refuse "GapsRows refuses its rows: $(tail -1 "$errors")"
[ "$rows" = "$(cat "$RUN/rows.csv")" ] || refuse "its rows.csv is not what GapsRows makes of its raw output now"

stage="$ROOT/build/gaps-promote"
rm -rf "$stage" && mkdir -p "$stage/runs"
cp -a "$RUN" "$stage/runs/$NAME"
python3 -I "$ROOT/scripts/check-lab-privacy.py" "$stage" || refuse "the privacy check failed"
rm -rf "$stage"

cp -a "$RUN" "$DOCS/runs/$NAME"
ledger promoted "runs/$NAME"
echo "promoted: docs/platform-gaps/runs/$NAME; its rows reach results.csv with GapsRows add (a first $STEP run) or repeat (the second)"
