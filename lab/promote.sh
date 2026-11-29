#!/usr/bin/env bash
# Promotes one run of lab/run.sh from build/ into the published runs, docs/platform-gaps/runs/, after its checks
# (M1's pre-registration, docs/platform-gaps/M1-PREREGISTRATION.md):
#
#   lab/promote.sh build/gaps-out/<run>
#
# - the run is not a smoke run, and its raw output is whole (run.txt, image.txt, capture.txt, uids.txt; in a run of
#   several boots, in each boot's directory, beside the run's own run.txt and rows.csv);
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
fact() { sed -n "s/^$1 //p" "$RUN/run.txt" | head -1; }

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

"$ROOT/lab/gaps-tools/build.sh" >/dev/null
status=0
rows=$(java -cp "$ROOT/build/gaps-tools/classes" org.visadahyu.lab.gapstools.GapsRows row "$RUN" 2>&1) || status=$?
# A trigger here means the run was not stopped when it ran: it goes to the hold now, with no row.
if [ "$status" -eq 3 ]; then
    mkdir -p "$ROOT/build/gaps-hold"
    mv "$RUN" "$ROOT/build/gaps-hold/$NAME"
    echo "stopped: a pre-registered trigger holds; the run is in build/gaps-hold/$NAME (ADR 0048, decision 4)" >&2
    exit 3
fi
[ "$status" -eq 0 ] || refuse "GapsRows refuses its rows: $(tail -1 <<<"$rows")"
[ "$rows" = "$(cat "$RUN/rows.csv")" ] || refuse "its rows.csv is not what GapsRows makes of its raw output now"

stage="$ROOT/build/gaps-promote"
rm -rf "$stage" && mkdir -p "$stage/runs"
cp -a "$RUN" "$stage/runs/$NAME"
python3 -I "$ROOT/scripts/check-lab-privacy.py" "$stage" || refuse "the privacy check failed"
rm -rf "$stage"

cp -a "$RUN" "$DOCS/runs/$NAME"
ledger promoted "runs/$NAME"
echo "promoted: docs/platform-gaps/runs/$NAME; its rows reach results.csv with GapsRows add (a first M1 run) or repeat (the second)"
