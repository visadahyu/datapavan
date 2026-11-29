#!/usr/bin/env bash
# Promotes one run of lab/run.sh from build/ into the published runs, docs/platform-gaps/runs/, after its checks
# (M1's pre-registration, docs/platform-gaps/M1-PREREGISTRATION.md):
#
#   lab/promote.sh build/gaps-out/<run>
#
# - the run is not a smoke run, and its raw output is whole (run.txt, image.txt, capture.txt, uids.txt; in a run of
#   several boots, in each boot's directory, beside the run's own run.txt and rows.csv);
# - it ran the registered code on the registered build, in its run.txt and every boot's: its tools from a commit
#   without changes not committed (probe_commit without "-dirty"), at or after the last commit of the
#   pre-registration (docs/platform-gaps/M1-PREREGISTRATION.md), so never tools older than the rules they apply; and
#   Advanced's APK is M1's build, the one docs/platform-gaps/m1-build.txt pins by its SHA-256, with
#   lab/build-advanced.sh's record of a commit without changes (network_built_from neither "unrecorded",
#   "record-does-not-match" nor "-dirty");
# - its rows, made again from the raw output by GapsRows, give no pre-registered trigger, and a timing run says
#   "quiet yes" and "alone yes" (GapsRows refuses it otherwise);
# - the privacy check (scripts/check-lab-privacy.py) passes on the run alone;
# - no published run has its name.
# Then the run is copied into docs/platform-gaps/runs/<run>, and the ledger says "promoted"; a run that fails a
# check stays where it is, and the ledger says "not-promoted" with the reason. Its rows reach results.csv only by
# GapsRows add or repeat, a person's step after reading them (ADR 0048, decision 4).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
[ $# -eq 1 ] && [ -d "$1" ] || { echo "usage: $0 RUN_DIR (a run of lab/run.sh under build/)" >&2; exit 2; }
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
    detail=$(printf '%s' "$2" | tr ',"\n' ';  ' | cut -c1-200)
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
if [ -n "$(fact boots)" ]; then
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
case $(fact purpose) in
    m1 | third) ;;
    smoke) refuse "a smoke run tests the tools and is never promoted" ;;
    *) refuse "the run names no purpose of M1's tools" ;;
esac
[ "$(fact run)" = "runs/$NAME" ] || refuse "run.txt names $(fact run), not runs/$NAME"
[ ! -e "$DOCS/runs/$NAME" ] || refuse "a published run is named $NAME already"

# The registered code and build, in the run's run.txt and in every boot's.
PIN="$DOCS/m1-build.txt"
pinned=$(sed -n 's/^network_apk_sha256 \([0-9a-f]\{64\}\)$/\1/p' "$PIN" 2>/dev/null | head -1)
prereg=$(git -C "$ROOT" log -1 --format=%H -- docs/platform-gaps/M1-PREREGISTRATION.md)
[ -n "$prereg" ] || refuse "no commit of the pre-registration in this repository"
texts=("$RUN/run.txt")
if [ -n "$(fact boots)" ]; then
    for i in $(seq 1 "$(fact boots)"); do texts+=("$RUN/boot-$i/run.txt"); done
fi
for text in "${texts[@]}"; do
    where=${text#"$RUN/"}
    commit=$(fact_of probe_commit "$text")
    case $commit in
        "") refuse "$where names no probe_commit" ;;
        *-dirty) refuse "$where: its tools had changes not committed ($commit)" ;;
    esac
    git -C "$ROOT" cat-file -e "$commit^{commit}" 2>/dev/null || refuse "$where: its tools' commit $commit is not in this repository"
    git -C "$ROOT" merge-base --is-ancestor "$prereg" "$commit" ||
        refuse "$where: its tools ($commit) are older than the pre-registration's last commit (${prereg:0:12})"
    sha=$(fact_of network_apk_sha256 "$text")
    from=$(fact_of network_built_from "$text")
    if [ -n "$sha" ] && [ "$sha" != - ]; then
        case $from in
            "" | unrecorded) refuse "$where: Advanced's build has no record of what it was built from" ;;
            record-does-not-match) refuse "$where: Advanced's APK is not the one its record names" ;;
            *-dirty) refuse "$where: Advanced was built with changes not committed ($from)" ;;
        esac
        [ -n "$pinned" ] || refuse "$PIN pins no build of Advanced (network_apk_sha256)"
        [ "$sha" = "$pinned" ] || refuse "$where: Advanced's build $sha is not M1's, $pinned ($PIN)"
    fi
done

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
echo "promoted: docs/platform-gaps/runs/$NAME; its rows reach results.csv with GapsRows add (a first M1 run) or repeat (the second)"
