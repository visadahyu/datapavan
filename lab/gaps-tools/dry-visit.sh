#!/usr/bin/env bash
# The dry run of a visit (lab/run-phone-attended.sh) on one emulator of Android 11, before the first visit to a phone: all of it as on
# the phone, but for the person, whose taps and answers this test makes, five seconds after each is asked. Never counted (purpose smoke);
# its ledger is under build/.
#
#   lab/gaps-tools/dry-visit.sh emulator-PORT=AVD       (an AVD of its own, whose name begins with gaps-m6-, started already)
#
# It says at its end what a phone's visit rests on: that each run gave its row, the readings that fell inside the
# microphone's ten seconds, by which way the screen's dump came, that the guard started, and how long it all took. The words of
# appops-closed are judged against the emulator's published row, whose question named every app, by the row tools themselves: an answer that
# differs holds the run.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
ADB="$SDK/platform-tools/adb"
if [ "${1:-}" = tap ]; then
    # The tap on the fixture's "Confirm" on the emulator $2, at the middle of the button as the screen's dump places it.
    [[ ${2:-} =~ ^emulator-[0-9]{4,5}$ ]] || exit 2
    point=$("$ADB" -s "$2" shell "uiautomator dump /data/local/tmp/dry-tap.xml >/dev/null; cat /data/local/tmp/dry-tap.xml; rm -f /data/local/tmp/dry-tap.xml" </dev/null |
        grep -oE '<node [^>]*text="Confirm"[^>]*package="org\.visadahyu\.lab\.gapsfixture"[^>]*>' | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p' | sed -n 1p)
    read -r x1 y1 x2 y2 <<<"$point"
    exec "$ADB" -s "$2" shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2)) </dev/null
fi
[[ ${1:-} =~ ^emulator-[0-9]{4,5}=gaps-m6-[a-z0-9-]+$ ]] || { echo "usage: $0 emulator-PORT=AVD, an AVD whose name begins with gaps-m6-" >&2; exit 2; }
mkdir -p "$ROOT/build/gaps-out"
before=$(ls "$ROOT/build/gaps-out")
log="$ROOT/build/gaps-dry-visit.log"
began=$SECONDS
status=0
"$ROOT/lab/gaps-tools/attended-person.py" --pause 5 --log "$log" --tap "$(printf '%q' "${BASH_SOURCE[0]}") tap ${1%%=*}" -- \
    "$ROOT/lab/run-phone-attended.sh" visit --test-emulator "$1" --purpose smoke || status=$?
echo "== the visit ended with $status after $(((SECONDS - began) / 60)) min $(((SECONDS - began) % 60)) s; all its words: $log"
! grep -q "the guard on the phone did not start" "$log" || echo "!! the guard did not start in every session"
for run in "$ROOT"/build/gaps-out/*-test-emulator; do
    if [ ! -d "$run" ] || grep -qxF "$(basename "$run")" <<<"$before"; then continue; fi
    echo "== $(basename "$run"): $(cut -d, -f1,2,14 "$run/rows.csv" 2>/dev/null | paste -sd' ' - || true)"
    for session in "$run"/session-*; do
        awk -v n="$(basename "$session")" '/^started / { a = $2 } /^finished / { b = $2 } END { print "   " n ": " b - a " s" }' "$session/run.txt"
        [ ! -s "$session/observed.txt" ] || ! grep -q '^reading ' "$session/observed.txt" || awk '
            FNR == NR { if (/^fixture read kind=mic answer=read/) for (i = 1; i <= NF; i++) { split($i, p, "="); if (p[1] == "from") f = p[2]; if (p[1] == "to") t = p[2] } next }
            /^reading / { split("", k); for (i = 2; i <= NF; i++) { split($i, p, "="); k[p[1]] = p[2] } all[k["kind"] " " k["read"]]++; if (k["from"] >= f && k["to"] <= t && k["read"] == "yes") inside[k["kind"]]++ }
            END { print "      the microphone was open " t - f " ms; whole readings inside it: bar " inside["bar"] + 0 ", toasts " inside["toast"] + 0; for (x in all) print "      readings " x ": " all[x] }' \
            "$session/probe.log" "$session/observed.txt"
    done
done
exit "$status"
