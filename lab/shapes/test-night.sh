#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The test of night.py, the night's driver, with two emulators side by side, all of them stand-ins (standins.sh): every session of a small set kept
# once, whatever stops the night on the way.
#
#   lab/shapes/test-night.sh [CASE...]
SCRIPT=night.py KIND=shapes-sets
. "$(dirname "${BASH_SOURCE[0]}")/standins.sh" || exit 1
cp "$HERE/standins/more.py" "$HERE/standins/wrapped.py" "$T/"
export SHAPES_TOOLS=$HERE HOME=$T GIT_CONFIG_GLOBAL=/dev/null
mkdir "$T/apk"; echo advanced >"$T/apk/a.apk"
printf '%s\n' "commit 0123" "dirty no" "apk_sha256 $(sha256sum "$T/apk/a.apk" | cut -d' ' -f1)" "lab_trace yes" >"$T/apk/a.apk.built-from"
(cd "$T/root" && git init -q && git add lab && git -c user.name=a -c user.email=a@b -c commit.gpgsign=false commit -q -m a) || exit 1
echo '[{"classes": ["mqtt", "telemetry", "game-sync-30"], "sessions": 2, "seconds": 3, "conditions": [{}]}]' >"$T/sizes.json"

# A set of six sessions of the case's own, frozen, and the stand-ins' folders of its two emulators.
begin() {
    ST=$T/state-$NAME SET=$T/root/build/shapes-sets/$NAME
    mkdir -p "$ST/5580" "$ST/5582" "$T/root/build/shapes-sets"; echo 18850 >"$ST/5580/peer"; echo 18860 >"$ST/5582/peer"
    export ANDROID_HOME=$T/sdk SHAPES_FAKE_SDK=$ST
    python3 -I -B "$T/root/lab/shapes/sets.py" make "$SET" "$T/sizes.json" --pool trial --emulators 2 --hours 1 >"$T/out" 2>&1 &&
        python3 -I -B "$T/root/lab/shapes/night.py" freeze "$SET" --apk "$T/apk/a.apk" >>"$T/out" 2>&1 || bad "no set"
}
# The driver's process, and none that started it.
DRIVER="^python3 -I -B $T/root/lab/shapes/night.py run "
# The night's command, in a network of its own, for 200 s at the most.
night() {
    unshare --user --map-root-user --net bash -c 'ip link set lo up; exec timeout -k 5 200 python3 -I -B "$@"' sh "$T/root/lab/shapes/night.py" run "$SET" --cores 0-1 --cores 2-3 --hours 1 --apart 1 "$@" >"$T/out" 2>&1
    CODE=$?
}
status() { python3 -I -B "$T/root/lab/shapes/sets.py" status "$SET"; }
all_kept() {
    status >"$T/out"; says "# trial: 6 sessions, 6 kept, 0 given up, 0 missing"
    # Each was kept once: nothing was played that was there.
    [ "$(cat "$SET"/runs/*/sessions/ledger.tsv | awk -F'\t' '$4 == "whole"' | cut -f1 | sort | uniq -c | awk '{ print $1 }' | sort -u)" = 1 ] || bad "played twice: $(cat "$SET"/runs/*/sessions/ledger.tsv)"
    [ -z "$(pgrep -f "$SET")" ] || { bad "left running: $(pgrep -af "$SET")"; pkill -KILL -f "$SET"; }
    [ -z "$(ls -d "$SET"/runs/*/avd "$SET"/runs/*/capture.pcap 2>/dev/null)" ] || bad "disks or captures left"
}
log() { grep -qE -- "$1" "$SET/night.log" || { bad "the night's log does not say: $1"; cat "$SET/night.log"; }; }
once_begun() { (for _ in $(seq 900); do ! grep -q "session begun" "$SET"/runs/*/peer.log 2>/dev/null || { sleep 1; "$@"; break; }; sleep 0.1; done) & }

case_a_night() {
    begin; night; code 0; all_kept
    [ "$(grep -cE "emulator-558[02] [a-z0-9-]+ played$" "$SET/night.log")" = 6 ] || bad "not a line a session: $(cat "$SET/night.log")"
    log "night 0, 2 emulators, until "; log "emulator 1: 3 sessions, Android API 34, direct"; log "emulator 0: 3 of 3 kept, exit 0"; log "night 0 ended: 6 of 6 kept, 0 missing"
    # The scorer takes the set whole, and every session says the same make.
    python3 -I -B "$T/root/lab/shapes/shapes.py" score --set "$SET" >"$T/out" 2>&1; CODE=$?; code 0; [ "$(grep -c "^trial" "$T/out")" = 3 ] && [ "$(grep -c "^# made by" "$T/out")" = 1 ] || bad "the table"
    night; code 0; log "emulator 0: nothing left"
}
case_stopped_and_gone_on() {
    begin; once_begun python3 -I -B "$T/root/lab/shapes/night.py" stop "$SET"; night; code 3
    log "stopped by the stop file"; night; code 0; all_kept; [ "$(grep -c "night 0, " "$SET/night.log")" = 2 ] || bad "another night"
}
case_a_signal() {
    begin; stop() { pkill -TERM -f "$DRIVER"; }; once_begun stop; night; wait; code 3
    ! ls "$SET"/runs/*/how >/dev/null 2>&1 || [ "$(ls "$SET"/runs/*/how | wc -l)" = "$(ls "$SET"/runs/*/ended | wc -l)" ] || bad "a run that did not end"
    night; code 0; all_kept
}
# As a loss of power leaves it: the driver, the runners and the emulators gone at once, and nothing labelled.
case_a_hard_end() {
    begin; hard() { pkill -KILL -f "$DRIVER"; pkill -KILL -f "$SET"; pkill -KILL -f "$T/classes"; }; once_begun hard; night; wait
    [ -z "$(ls "$SET"/runs/*/ended 2>/dev/null)" ] || bad "it ended well"
    night; code 0; log "had broken off: finished"; all_kept
}
# The driver alone gone: its runs go on, and the next one ends them first.
case_the_driver_gone() {
    begin; hard() { pkill -KILL -f "$DRIVER"; }
    # In one network, which goes with its last process.
    once_begun hard
    unshare --user --map-root-user --net bash -c 'ip link set lo up; for _ in 1 2; do timeout -k 5 200 python3 -I -B "$@"; done' sh "$T/root/lab/shapes/night.py" run "$SET" --cores 0-1 --cores 2-3 --hours 1 --apart 1 >"$T/out" 2>&1
    CODE=$?; wait; code 0; log "went on without its driver: ended"; all_kept
}
case_nothing_works() {
    begin; touch "$ST/5580/trace-absent" "$ST/5582/trace-absent"; night; code 3
    log "emulator 0: 3 blocks in a row kept nothing: it ends"; log "emulator 1: 3 blocks in a row kept nothing: it ends"
}
# No room on the disk for a while: it waits, and plays when there is.
case_a_refused_start() {
    begin; echo 57 >"$ST/free"; (sleep 9; rm "$ST/free") & night; wait; code 0; all_kept
    [ "$(grep -c "exit 1: refused: 57 GB of disk free" "$SET/night.log")" -ge 4 ] || bad "not refused, or given up: $(cat "$SET/night.log")"
}
# The microphone's study: a part of it on two versions side by side; and one that had to stop is not begun again before somebody read why.
case_the_study() {
    ST=$T/state-$NAME SET=$T/root/build/shapes-sets/$NAME
    mkdir -p "$ST/5580" "$ST/5582" "$T/root/build/shapes-sets"; echo 18850 >"$ST/5580/peer"; echo 18860 >"$ST/5582/peer"
    export ANDROID_HOME=$T/sdk SHAPES_FAKE_SDK=$ST
    python3 -I -B "$T/root/lab/shapes/sets.py" study "$SET" --only c07,c10,c15 --android 31,34 --each 1 --trial --emulators 2 --hours 1 >"$T/out" 2>&1 && python3 -I -B "$T/root/lab/shapes/night.py" freeze "$SET" --apk "$T/apk/a.apk" >>"$T/out" 2>&1 || bad "no set"
    night; code 3; status >"$T/out"; says "# study: 5 sessions, 4 kept, 0 given up, 1 missing"; log "1 sessions with programs of other makers are left out"
    echo "a stream of the emulator's records" >"$SET/stop"; night; code 1; says "it stopped, and not by hand: a stream of the emulator's records"
    sed -i 's/^# trial yes/# trial no/' "$SET/set.tsv"; rm "$SET/stop"; night; code 1; says "the study is registered before its night"
    python3 -I -B "$T/root/lab/shapes/situations.py" make "$ST/whole" c07-a34-1 c10-a34-1 --kept >/dev/null || bad "no whole sessions"
    # The set's own sessions are what its nights play; and a registration of another set, or of none, begins no night.
    [ "$(ls "$SET/frozen/sessions" | grep -c '[.]cell$')" = 5 ] && cmp -s "$SET/frozen/sessions/c07-a34-1.A.plan" "$(ls "$SET"/runs/api34-*/sessions/c07-a34-1/c07-a34-1.A.plan | head -1)" || bad "not the sessions that were made with the set"
    echo "words" >"$T/registration"; night --registration "$T/registration"; code 1; says "is not this set's registration: it lacks set.tsv"
    python3 -I -B "$T/root/lab/shapes/night.py" registered "$SET" | grep -v '^| 10 ' >"$T/registration"; night --registration "$T/registration"; code 1; says "is not this set's registration: it lacks the row | 10 |"
    # An image of another make is another phone.
    grep -q "^34	7	stand/in/34$" "$T/registration" || bad "the phones are not told"
    echo "Pkg.Revision=8" >"$T/sdk/system-images/android-34/google_apis/x86_64/source.properties"
    python3 -I -B "$T/root/lab/shapes/night.py" registered "$SET" >"$T/registration"; night --registration "$T/registration"; code 1; says "is not the one the set was made with: 34	8	stand/in/34"
    echo "Pkg.Revision=7" >"$T/sdk/system-images/android-34/google_apis/x86_64/source.properties"
    # With both lines and the table it is let through, and here to the next refusal: files that are none of the programs'.
    python3 -I -B "$T/root/lab/shapes/night.py" registered "$SET" >>"$T/registration"; PROGRAMS=$T/none night --registration "$T/registration" --with-programs; code 1; says "is not the file it should be"
}
case_refused() {
    begin
    no() { [ "$CODE" = 1 ] || bad "exit $CODE"; says "$1"; }
    night --cores 3-4; no "two emulators on one CPU"
    exec 7>>"$SET/lock"; flock 7; night; no "another night.py runs this set"; exec 7>&-
    python3 -I -B "$T/root/lab/shapes/night.py" freeze "$SET" --apk "$T/apk/a.apk" >"$T/out" 2>&1; CODE=$?; no "one set, one make"
    echo "# changed" >>"$SET/frozen/shapes/plans.py"; night; no "is not what it was made"
    rm -rf "$SET/frozen"; night; no "night.py freeze SET"
    # A set for training is made from commits alone.
    python3 -I -B "$T/root/lab/shapes/sets.py" sizes training >"$T/training.json"
    python3 -I -B "$T/root/lab/shapes/sets.py" make "$SET-t" "$T/training.json" --pool training --emulators 4 --hours 9 >/dev/null
    echo >>"$T/root/lab/shapes/plans.py"
    python3 -I -B "$T/root/lab/shapes/night.py" freeze "$SET-t" --apk "$T/apk/a.apk" >"$T/out" 2>&1; CODE=$?; no "has changes that no commit holds"
    git -C "$T/root" checkout -q -- lab
    sed 's/dirty no/dirty yes/' "$T/apk/a.apk.built-from" >"$T/apk/b.apk.built-from"; cp "$T/apk/a.apk" "$T/apk/b.apk"
    python3 -I -B "$T/root/lab/shapes/night.py" freeze "$SET-t" --apk "$T/apk/b.apk" >"$T/out" 2>&1; CODE=$?; no "is not built from a commit"
}

cases "$@"
