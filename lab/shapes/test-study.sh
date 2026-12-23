#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The test of record.sh with the microphone's study (study.sh), with stand-ins as test-record.sh's: sessions of several apps at once, and each of
# the ends that keep the emulator deaf and its apps at home. No emulator, no microphone, no program of another maker's.
#
#   lab/shapes/test-study.sh [CASE...]
SCRIPT=record.sh KIND=shapes-record
. "$(dirname "${BASH_SOURCE[0]}")/standins.sh" || exit 1
cp "$HERE/standins/more.py" "$HERE/standins/wrapped.py" "$T/"
export SHAPES_TOOLS=$HERE
mkdir "$T/apk"; echo a >"$T/apk/a.apk"
printf '%s\n' "commit 0123" "dirty no" "apk_sha256 $(sha256sum "$T/apk/a.apk" | cut -d' ' -f1)" "lab_trace yes" >"$T/apk/a.apk.built-from"
export ADVANCED_APK=$T/apk/a.apk
told() { grep -qP -- "$1" "$RUN/sessions/ledger.tsv" || bad "the ledger does not tell: $1: $(cat "$RUN/sessions/ledger.tsv")"; }
one() { python3 -I -c 'import json,sys; print(eval(sys.argv[2], {"s": json.load(open(sys.argv[1]))}))' "$RUN/sessions/$1/session.json" "$2"; }
STOP=$T/stop
study() { rm -f "$STOP"; WITH="POOL=study STOP_FILE=$STOP ${MORE:-}" run "$@"; }

# One app; two, the one behind recording too; a gap; a switch half way; and through a tool.
case_whole() {
    PLAY="c01-a34-1 c10-a34-1 c12-a34-1 c13-a34-1 c14-a34-1 c07-a34-1" LIMIT=400 study put; code 0; says "== PASS"; says "6 of 6 sessions whole"
    [ "$(one c10-a34-1 'sorted(s["uids"].items())')" = "[('A', 10240), ('B', 10241)]" ] || bad "not both UIDs"
    [ "$(one c10-a34-1 'len(s["heard"]["A"])')" = 1 ] && [ "$(one c12-a34-1 'len(s["heard"]["A"])')" = 2 ] || bad "not what was recorded"
    [ "$(one c10-a34-1 's["beside"]')" = same ] || bad "not the capture's word"
    grep -q "lab-packets start 10241,10240 " "$ST/adb.log" && grep -q "lab-packets start 10240 " "$ST/adb.log" || bad "not the UIDs of each session's apps"
    # B is started before A, which is then in front; only who records is said to, and may.
    [ "$(grep -oE "session c10-a34-1.[AB]" "$ST/adb.log" | sed 's/.*\.//' | paste -sd' ')" = "B A" ] || bad "not in its order"
    grep -q "session c10-a34-1.B --ez records true" "$ST/adb.log" || bad "B was not told to record"
    grep -q "cmd sensor_privacy enable 0 microphone" "$ST/adb.log" && [ "$(grep "cmd sensor_privacy" "$ST/adb.log" | tail -1 | cut -d' ' -f4)" = disable ] || bad "the microphones' switch"
    [ "$(grep -c "activity service .* chain 127.0.0.1" "$ST/adb.log")" = 1 ] || bad "the tool was not on for its one session alone"
    grep -q "^iptables -A shapes_lab -m owner --uid-owner 10241 -j REJECT" "$ST/root.log" && grep -q "^ip6tables -A shapes_lab -m owner --uid-owner 10240 -j REJECT" "$ST/root.log" || bad "no fence"
    [ ! -e "$RUN/capture.pcap" ] && [ ! -e "$STOP" ] || bad "a capture or a stop left"
}
# What must never be: each ends the run, and the study with it.
ends() { code 1; says "$1"; grep -qF -- "$1" "$STOP" || bad "the study was not stopped"; [ -z "$(ls "$RUN"/sessions/*/session.json 2>/dev/null)" ] || bad "a session was kept"; }
HEARS='streams=[{"properties": {"application.name": "qemu-system-x86_64"}}]'
case_a_sound_stream() { PLAY="c07-a34-1 c01-a34-1" study put "$HEARS"; ends "a stream of the emulator's records on this computer"; told '^c01-a34-1\tc01\tstudy\tnot played: the study stops'; }
case_a_stream_within() {
    hear() { (for _ in $(seq 900); do ! grep -q "session goes: c07-a34-1" "$T"/root/build/$KIND/api34-*/peer.log 2>/dev/null || { put "$HEARS"; break; }; sleep 0.1; done) & }
    PLAY="c07-a34-1 c01-a34-1" study hear; ends "a stream of the emulator's records on this computer"
}
case_no_sound_server() { PLAY="c07-a34-1" study put no-sound-server; ends "cannot be asked"; }
case_a_strangers_address() { PLAY="c01-a34-1 c07-a34-1" study put stranger; ends "6 packets for an address that is not the lab's"; }
case_the_wrong_word() { MORE="EMULATOR_ARGS=-allow-host-audio" PLAY="c07-a34-1" study put; code 1; says "a word that lets the emulator hear this computer's microphone"; [ ! -f "$ST/pid" ] || bad "it was started"; }
case_no_fence() {
    for flag in no-fence jump-gone; do rm -rf "$ST"; PLAY="c07-a34-1" study put $flag; code 1; told '^c07-a34-1\tc07\tstudy\tnot played: the fence could not be read'; done
}

case_unlisted() { PLAY="c01-a34-1" study put unlisted; code 1; [ "$(grep -c "not in Android's list of recordings" "$RUN/sessions/ledger.tsv")" = 2 ] || bad "$(cat "$RUN/sessions/ledger.tsv")"; }
# Its third session is told, and not played.
case_a_situation_ends() { PLAY="c01-a34-1 c01-a34-2 c07-a34-1" study put unlisted; told '^c01-a34-2\tc01\tstudy\tnot played: its situation ended'; ! grep -q "session c01-a34-2" "$ST/adb.log" || bad "it was played"; }
case_refused() {
    PLAY="c01-a30-1" study put; code 1; says "c01-a30-1 is not of API 34"
    [ ! -f "$ST/adb.log" ] || bad "sent a command"
    rm -rf "$ST"; PLAY="c07-a34-1 c15-a34-1" study put; code 1; says "only by the maintainer's word"; [ ! -f "$ST/adb.log" ] || bad "sent a command"
    rm -rf "$ST"; PLAY="c01-a34-1" MORE="SCREEN=off" study put; code 1; says "says its own way"
}
# A hard end within a session: it is finished as any run is.
case_a_hard_end() {
    hard() { (for _ in $(seq 900); do ! grep -q "session goes: c07-a34-1" "$T"/root/build/$KIND/api34-*/peer.log 2>/dev/null || { sleep 1; pkill -KILL -f "^bash $T/root/lab/shapes/record.sh"; break; }; sleep 0.1; done) & }
    KEPT=yes PLAY="c01-a34-1 c07-a34-1" study hard
    ANDROID_HOME=$T/sdk SHAPES_FAKE_SDK=$ST PATH=$T/bin:$PATH bash "$T/root/lab/shapes/record.sh" --finish "$RUN" >"$T/out" 2>&1; CODE=$?
    code 1; told '^c01-a34-1\tc01\tstudy\twhole'; told '^c07-a34-1\tc07\tstudy\tnot played: the run broke off'; [ "$(one c01-a34-1 's["beside"]')" = same ] || bad "not compared"
}

cases "$@"
