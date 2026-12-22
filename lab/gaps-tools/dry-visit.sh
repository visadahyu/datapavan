#!/usr/bin/env bash
# The dry run of a visit (lab/run-phone-attended.sh) on one emulator of Android 11, before the first visit to a phone: all of it as on
# the phone, but for the person, whose taps and answers this test makes, five seconds after each is asked. Never counted (purpose smoke);
# its ledger is under build/.
#
#   lab/gaps-tools/dry-visit.sh emulator-PORT=AVD       (an AVD of its own, whose name begins with gaps-m6-, started already)
#
# Four steps, each only while there is time for it in the hour:
# 1. the visit, whole. It says what a phone's visit rests on: that each run gave its row, the readings that fell inside the
#    microphone's ten seconds, by which way the screen's dump came, how long the call state took to read, that the guard started, and how
#    long it all took. The words of appops-closed are judged against the emulator's published row, whose question named every app, by the
#    row tools themselves: an answer that differs holds the run;
# 2. Ctrl-C once, at a question, while the lab's contact, picture and apps are on the phone: nothing of them may be left;
# 3. the computer dies there (the script killed, its cable's calls with it): ten minutes later the process that the lab left on the phone
#    must have removed all of it by itself, and --recover must find the phone as it was;
# 4. indicators once more, with the screen's dump by a file, where the visit had it through a pipe.
# Its last line says each step's end. Exit: the visit's, or 1 when another step failed.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
ADB="$SDK/platform-tools/adb"
if [ "${1:-}" = tap ]; then
    # The tap on the fixture's "Confirm" on the emulator $2, at the middle of the button as the screen's dump places it: a dump may come
    # before the screen has settled, or write nothing.
    [[ ${2:-} =~ ^emulator-[0-9]{4,5}$ ]] || exit 2
    for _ in 1 2 3 4 5; do
        point=$(timeout 30 "$ADB" -s "$2" shell "uiautomator dump /data/local/tmp/dry-tap.xml >/dev/null; cat /data/local/tmp/dry-tap.xml; rm -f /data/local/tmp/dry-tap.xml" </dev/null |
            grep -oiE '<node [^>]*text="Confirm"[^>]*package="org\.visadahyu\.lab\.gapsfixture"[^>]*>' | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p' | sed -n 1p) || point=""
        [ -z "$point" ] || break
        sleep 1
    done
    [ -n "$point" ] || exit 1
    read -r x1 y1 x2 y2 <<<"$point"
    exec "$ADB" -s "$2" shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2)) </dev/null
fi
[[ ${1:-} =~ ^emulator-[0-9]{4,5}=gaps-m6-[a-z0-9-]+$ ]] || { echo "usage: $0 emulator-PORT=AVD, an AVD whose name begins with gaps-m6-" >&2; exit 2; }
DEVICE=$1
SERIAL=${1%%=*}
RUNNER="$ROOT/lab/run-phone-attended.sh"
LOGS="$ROOT/build/gaps-dry-visit"
# The minutes after which step 2, 3 or 4 is not begun any more: with its own time each ends within the hour.
LAST_CTRL_C=55 LAST_DIES=42 LAST_FILE=54
mkdir -p "$ROOT/build/gaps-out" "$LOGS"
rm -f "${LOGS:?}"/*.log

# The runner at a terminal with the person played: the log's name, the person's own arguments up to "--", then the runner's.
person() {
    local log=$1 own=()
    shift
    while [ "$1" != -- ]; do own+=("$1"); shift; done
    shift
    "$ROOT/lab/gaps-tools/attended-person.py" --pause "${GAPS_DRY_PAUSE_S:-5}" "${own[@]}" --log "$LOGS/$log.log" --tap "$(printf '%q' "${BASH_SOURCE[0]}") tap $SERIAL" -- "$RUNNER" "$@"
}
on_phone() { timeout 60 "$ADB" -s "$SERIAL" shell "$@" </dev/null 2>/dev/null | tr -d '\r'; }
# What of the lab's is on the phone, a count each: its apps, its contact, its picture, and the shells of its guard; "?" for what was not read.
left() {
    local apps contact picture guard
    apps=$(on_phone pm list packages org.visadahyu.lab) && apps=$(grep -c '^package:' <<<"$apps" || true) || apps='?'
    contact=$(rows "content query --uri content://com.android.contacts/raw_contacts --projection _id --where \"account_type='org.visadahyu.lab'\"")
    picture=$(rows "content query --uri content://media/external/images/media --projection _id --where \"_display_name='gaps-lab-m6b.png'\"")
    guard=$(on_phone "pgrep -f 'gaps-m6b-[g]uard'; echo end") || guard=""
    case $guard in *end) guard=$(grep -c '^[0-9]' <<<"$guard" || true) ;; *) guard='?' ;; esac
    echo "apps=$apps contact=$contact picture=$picture guard=$guard"
}
rows() {
    local said
    said=$(on_phone "$1") || said=""
    case $said in "No result found."*) echo 0 ;; "Row: "*) grep -c '^Row: ' <<<"$said" ;; *) echo '?' ;; esac
}
NOTHING="apps=0 contact=0 picture=0 guard=0"
# The runs that are not in the list $1: each row's result, each session's time, and its readings.
new_runs() {
    local run session
    for run in "$ROOT"/build/gaps-out/*-test-emulator; do
        if [ ! -d "$run" ] || grep -qxF "$(basename "$run")" <<<"$1"; then continue; fi
        echo "== $(basename "$run"): $(cut -d, -f1,2,14 "$run/rows.csv" 2>/dev/null | paste -sd' ' - || true)"
        for session in "$run"/session-*; do
            [ -s "$session/run.txt" ] || continue
            awk -v n="$(basename "$session")" '/^started / { a = $2 } /^finished / { b = $2 } END { print "   " n ": " (b ? b - a " s" : "not ended") }' "$session/run.txt"
            [ -s "$session/observed.txt" ] && grep -q '^reading ' "$session/observed.txt" || continue
            awk '
                FNR == NR { if (/^fixture read kind=mic answer=read/) for (i = 1; i <= NF; i++) { split($i, p, "="); if (p[1] == "from") f = p[2]; if (p[1] == "to") t = p[2] } next }
                /^reading / { split("", k); for (i = 2; i <= NF; i++) { split($i, p, "="); k[p[1]] = p[2] } all[k["kind"] " " k["read"]]++; if (k["from"] >= f && k["to"] <= t && k["read"] == "yes") inside[k["kind"]]++
                    if (k["kind"] == "bar" && k["to"] - k["from"] > slow) slow = k["to"] - k["from"] }
                END { print "      the microphone was open " t - f " ms; whole readings inside it: bar " inside["bar"] + 0 ", toasts " inside["toast"] + 0 "; the longest reading of the bar " slow + 0 " ms"; for (x in all) print "      readings " x ": " all[x] }' \
                "$session/probe.log" "$session/observed.txt"
        done
    done
}
minutes() { echo $(((SECONDS - BEGAN) / 60)); }
BEGAN=$SECONDS

# --- 1. the visit ----------------------------------------------------------------------------------------------------------------------
before=$(ls "$ROOT/build/gaps-out")
status=0
person visit -- visit --test-emulator "$DEVICE" --purpose smoke || status=$?
visit="visit exit $status in $(((SECONDS - BEGAN) / 60)) min $(((SECONDS - BEGAN) % 60)) s"
echo "== the $visit; all its words: $LOGS/visit.log"
! grep -q "the guard on the phone did not start" "$LOGS/visit.log" || echo "!! the guard did not start in every session"
echo "== the longest reading of the call state: $(sed -n 's/^== the longest reading of the call state took \([0-9]*\) ms.*/\1/p' "$LOGS/visit.log" | sort -n | tail -1) ms (over 2000 none is taken)"
bar=$(sed -n "s/^== the status bar's description leaves the phone \(through a pipe\|by a file\).*/\1/p" "$LOGS/visit.log" | sort -u | paste -sd, -)
echo "== the status bar's description came ${bar:-not at all}"
new_runs "$before"
[ "$status" -ne 4 ] || "$RUNNER" --recover --test-emulator "$DEVICE" </dev/null 2>&1 | tail -2 || true
worst=0

# --- 2. Ctrl-C once ----------------------------------------------------------------------------------------------------------------------
ctrl_c="not begun"
if [ "$(minutes)" -lt "$LAST_CTRL_C" ]; then
    code=0
    person ctrl-c --interrupt "CLEAR ALL NOTIFICATIONS" -- indicators --test-emulator "$DEVICE" --purpose smoke || code=$?
    after=$(left)
    ctrl_c="failed (exit $code, left $after)"
    if { [ "$code" -eq 130 ] || [ "$code" -eq 143 ]; } && [ "$after" = "$NOTHING" ]; then ctrl_c=clean; else worst=1; fi
    echo "== Ctrl-C at a question: exit $code; on the phone after it: $after"
fi

# --- 3. the computer dies ------------------------------------------------------------------------------------------------------------------
dies="not begun"
if [ "$(minutes)" -lt "$LAST_DIES" ]; then
    code=0
    person dies --kill 'TAP "Confirm"' -- indicators --test-emulator "$DEVICE" --purpose smoke || code=$?
    after=$(left)
    began=$SECONDS
    echo "== the script killed (exit $code); on the phone after it: $after; waiting for the guard's 10 minutes"
    dies="failed: nothing was left for the guard ($after)"
    if [[ $after =~ ^apps=[1-9]\ contact=1\ picture=1\ guard=[1-9]$ ]]; then
        while after=$(left); [ "$after" != "$NOTHING" ] && [ $((SECONDS - began)) -lt 780 ]; do sleep 15; done
        code=0
        text=$("$RUNNER" --recover --test-emulator "$DEVICE" 2>&1 </dev/null) || code=$?
        echo "== $((SECONDS - began)) s later: $after; then --recover: exit $code: $(tail -1 <<<"$text")"
        dies="failed ($after, --recover exit $code)"
        if [ "$after" = "$NOTHING" ] && [ "$code" -eq 0 ] && grep -qxF "the phone is as the session found it" <<<"$text"; then dies="the guard did its work"; fi
    fi
    [ "$dies" = "the guard did its work" ] || { worst=1; "$RUNNER" --recover --test-emulator "$DEVICE" </dev/null 2>&1 | tail -2; }
fi

# --- 4. the other way out of the phone -------------------------------------------------------------------------------------------------------
file="not begun"
if [ "$bar" = "by a file" ]; then
    file="not needed"
elif [ "$(minutes)" -lt "$LAST_FILE" ]; then
    before=$(ls "$ROOT/build/gaps-out")
    code=0
    GAPS_ATTENDED_BAR=file person file -- indicators --test-emulator "$DEVICE" --purpose smoke || code=$?
    new_runs "$before"
    file="exit $code"
    if [ "$code" -ne 0 ] || ! grep -q "leaves the phone by a file" "$LOGS/file.log"; then worst=1; file="failed ($file)"; fi
fi
echo "== the dry run: $visit; the bar ${bar:-not read}; Ctrl-C: $ctrl_c; a computer that dies: $dies; the bar by a file: $file; $(minutes) min in all"
[ "$status" -ne 0 ] || status=$worst
exit "$status"
