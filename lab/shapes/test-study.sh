#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The test of record.sh with the microphone's study (study.sh), with stand-ins as test-record.sh's: sessions of several apps at once, and each of
# the ends that keep the emulator deaf and its apps at home. No emulator, no microphone, no program of another maker's.
#
#   lab/shapes/test-study.sh [CASE...]
SCRIPT=record.sh KIND=shapes-record
. "$(dirname "${BASH_SOURCE[0]}")/standins.sh" || exit 1
cp "$HERE/standins/more.py" "$HERE/standins/program.py" "$HERE/standins/wrapped.py" "$T/"
. "$HERE/standins/servers.sh"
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
    [ ! -e "$RUN/capture.pcap" ] && [ ! -e "$STOP" ] && [ ! -e "$RUN/logs" ] || bad "a capture, a stop, or a log of a try that failed"
}
# What must never be: each ends the run, and the study with it.
ends() { code 1; says "$1"; grep -qF -- "$1" "$STOP" || bad "the study was not stopped"; [ -z "$(ls "$RUN"/sessions/*/session.json 2>/dev/null)" ] || bad "a session was kept"; }
HEARS='streams=[{"properties": {"application.name": "qemu-system-x86_64"}}]'
case_a_sound_stream() { PLAY="c07-a34-1 c01-a34-1" study put "$HEARS"; ends "a stream of the emulator's records on this computer"; told '^c01-a34-1\tc01\tstudy\tnot played: the study stops'; }
case_a_stream_within() {
    hear() { (for _ in $(seq 900); do ! grep -q "session goes: c07-a34-1" "$T"/root/build/$KIND/api34-*/peer.log 2>/dev/null || { put "$HEARS"; break; }; sleep 0.1; done) & }
    PLAY="c07-a34-1 c01-a34-1" study hear; ends "a stream of the emulator's records on this computer"
}
# The other emulator, whose night this file ends, breaks off its session too.
case_the_other_stops() {
    other() { (for _ in $(seq 900); do ! grep -q "session goes: c07-a34-1" "$T"/root/build/$KIND/api34-*/peer.log 2>/dev/null || { echo "a stream" >"$STOP"; break; }; sleep 0.1; done) & }
    PLAY="c07-a34-1 c01-a34-1" study other; code 1; told '^c07-a34-1\tc07\tstudy\tnot kept: the study stopped'; told '^c01-a34-1\tc01\tstudy\tnot played: the study stopped'
}
case_a_switch_that_does_nothing() { PLAY="c13-a34-1" study put switch-does-nothing; code 1; told '^c13-a34-1\tc13\tstudy\tnot kept: the switch for every microphone silenced none'; }
# Android gave silence where sound was meant: void at once, and not when the table is made.
case_silence() { PLAY="c08-a34-1" study put silences=c08-a34-1.A; code 1; told "^c08-a34-1\tc08\tstudy\tnot kept: 0 sessions in Android's list, not one"; }
case_no_observer() { PLAY="c07-a34-1" study put observer-gone; code 1; told "^c07-a34-1\tc07\tstudy\tnot played: Android's record of use is not open"; }
case_no_grant() { PLAY="c07-a34-1" study put no-grant; code 1; told "^c07-a34-1\tc07\tstudy\tnot played: Android's record of use is not open"; }
case_no_sound_server() { PLAY="c07-a34-1" study put no-sound-server; ends "cannot be asked"; }
# It is said whose they were, and what there is to read of it stays: the rules with their counts, the tool's own words, and the capture.
case_a_strangers_address() {
    PLAY="c01-a34-1 c07-a34-1" study put stranger; ends "6 packets for an address that is not the lab's (lab-a 6)"
    # An app's of the study's beside the tool: what there is to read of it stays.
    rm -rf "$ST"; PLAY="c14-a34-1 c07-a34-1" study put stranger=10240; ends "6 packets for an address that is not the lab's (lab-a 6)"
    grep -qE -- "--uid-owner 10240 -c 3 240 -j REJECT" "$RUN"/state/c14-a34-1.fence*.rules && grep -q "DatapavanTestTool: connect 192.0.2.53 443 refused" "$RUN"/logs/c14-a34-1-*.txt && [ -s "$RUN/capture.pcap" ] || bad "nothing left to read"
}
# The tool's own, as on a real Android 14 (2026-12-24, 36 and 33 of them): it goes wherever Advanced asks it to, its name servers among them. Refused like any, counted
# for the session and told; and no end of the study.
case_the_tools_own() {
    PLAY="c14-a34-1 c07-a34-1" study put stranger=10236; code 0; says "2 of 2 sessions whole"; [ ! -e "$STOP" ] || bad "the tool's own packets stopped the study"
    [ "$(one c14-a34-1 's["left"]["tool"]')" = 6 ] || bad "not the tool's packets of this session: $(one c14-a34-1 's["left"]')"
}
# B began first and had the microphone until A was there, for longer than the glimpse that is none: as the first real boot had it, twice over.
case_alone_for_a_while() { PLAY="c10-a34-1" study put alone-ms=480; code 1; told "^c10-a34-1\tc10\tstudy\tnot kept: 2 apps recorded with sound: every situation has one \(A [56]\.\d+ s, asked \d+ ms late; B 0\.\d+ s, asked \d+ ms late\)"; }
# Android gave A no recorder, as once on a real Android 11: the ledger says so, the log that says it stays, and the second try is whole. Where two tries failed in blocks
# before, that was the third, and there is no more.
case_not_opened() {
    PLAY="c10-a34-1" study put unopened=c10-a34-1.A; code 0; told "^c10-a34-1\tc10\tstudy\tnot kept: it did not come whole: c10-a34-1\.A: LogError: 0 recordings of the plan's 1, not-initialized$"; told '^c10-a34-1\tc10\tstudy\twhole$'
    grep -qP "^x\t\d+\tnot-initialized$" "$RUN"/refused/c10-a34-1.A-*.log || bad "its log was not kept"
    rm -rf "$ST"; printf 'c07-a34-1\t0\nc10-a34-1\t2\n' >"$T/tried"
    PLAY="c10-a34-1" MORE="TRIED=$T/tried" study put unopened=c10-a34-1.A; code 1; says "no more tries"; [ "$(grep -c "^c10-a34-1	" "$RUN/sessions/ledger.tsv")" = 1 ] || bad "a fourth try: $(cat "$RUN/sessions/ledger.tsv")"
}
case_other_words() { MORE="EMULATOR_ARGS='-audio pa'" PLAY="c07-a34-1" study put; code 1; says "the study's emulator gets no words but the study's own"; [ ! -f "$ST/pid" ] || bad "it was started"; }
case_no_fence() {
    for flag in no-fence jump-gone; do rm -rf "$ST"; PLAY="c07-a34-1" study put $flag; code 1; told '^c07-a34-1\tc07\tstudy\tnot played: the fence could not be read'; done
}

# The two programs, by stand-ins that ask what the real ones ask: a certificate nobody knows, a menu before the game, settings where they are read.
case_programs() {
    programs "$T/programs" "$T/root/lab/shapes/programs.tsv"
    PLAY="c15-a34-1 c16-a34-1 c21-a34-1 c17-a34-1" LIMIT=600 MORE="WITH_PROGRAMS=yes PROGRAMS=$T/programs" study put; code 0; says "4 of 4 sessions whole"
    [ "$(one c16-a34-1 'sorted(s["uids"].items())')" = "[('A', 10250), ('B', 10251)]" ] && [ "$(one c16-a34-1 'len(s["heard"]["A"])')" = 1 ] || bad "not both, or not what Android lists"
    [ "$(one c16-a34-1 's["beside"]')" = "nothing to compare" ] && [ "$(one c17-a34-1 's["beside"]')" = same ] || bad "not what the capture has to say"
    [ "$(grep "input tap" "$ST/adb.log" | grep -vc "tap 1843 830\$")" = 5 ] || bad "the certificate asked for more than once, or not: $(grep "input tap" "$ST/adb.log")"
    grep -q "input tap 1843 830\$" "$ST/adb.log" || bad "the game was not joined by its button"
    [ ! -e "$RUN/servers" ] && [ ! -e "$RUN/programs" ] && [ -z "$(pgrep -f "$RUN/servers")" ] || bad "servers or files of the programs left"
}
# One that cannot be played costs its own sessions, and those of the lab's app go on.
case_a_program_fails() {
    programs "$T/programs" "$T/root/lab/shapes/programs.tsv"
    echo another >"$T/programs/mumla/mumla.apk"
    PLAY="c15-a34-1 c07-a34-1" MORE="WITH_PROGRAMS=yes PROGRAMS=$T/programs" study put; code 1; says "mumla/mumla.apk is not the file it should be"; says "1 of 2 sessions whole"
    told '^c15-a34-1\tc15\tstudy\tnot played: mumla is not the file it should be'; ! grep -q "install .*mumla" "$ST/adb.log" || bad "it was installed"
    echo mumla >"$T/programs/mumla/mumla.apk"; rm -rf "$ST"
    PLAY="c15-a34-1 c07-a34-1" MORE="WITH_PROGRAMS=yes PROGRAMS=$T/programs" study put mumla-refused; code 1; says "1 of 2 sessions whole"; told '^c15-a34-1\tc15\tstudy\tnot played: mumla did not come to its server'
    rm -rf "$ST"
    PLAY="c21-a34-1 c07-a34-1" MORE="WITH_PROGRAMS=yes PROGRAMS=$T/programs" study put luanti-idles; code 1; says "1 of 2 sessions whole"; told "^c21-a34-1\\tc21\\tstudy\\tnot kept: (B's flows went no way|luanti was not in play)"
}

# Another screen in the app's place, or none: the ledger names it, which is what somebody has to know in the morning. That the app is in front, by a list as long as
# Android's and in pieces as adb gives it, every other case here asks (more.py, `activities`): on the code of the trial of 2026-12-24 each of them failed.
case_not_in_front() {
    PLAY="c07-a34-1" study put covered; code 1; told '^c07-a34-1\tc07\tstudy\tnot played: lab-a is not in front; in front: com.android.settings/.Settings$'
    # And Android's own log of it, of our apps alone and since the try began.
    local log; log=$(ls "$RUN"/logs/c07-a34-1-*.txt | head -1)
    [ "$(sed -E 's/^ *[0-9.]+ +546 +1244 //; s/ *:.*//' "$log" | paste -sd,)" = "I wm_set_resumed_activity,I ActivityManager,I am_kill,I DatapavanTestTool,I ShapesLab,E AndroidRuntime" ] && grep -q "has died: fore TOP" "$log" || bad "not what was asked of Android's log: $(cat "$log")"
    rm -rf "$ST"; PLAY="c07-a34-1" study put locked; code 1; told '^c07-a34-1\tc07\tstudy\tnot played: lab-a is not in front; in front: none$'
}

# What the peer says late of an earlier session ends no other's try; what it says of this one's does, whichever of its apps it is about.
case_whose_failure() {
    ST=$T/state-$NAME; mkdir "$ST"
    waits() { bash -c 'eval "$(sed -n "/^says()/,/^}/p" "$1/emulator.sh")"; alive() { :; }; W=$2; says "$3" 1 2; echo $?' sh "$HERE" "$ST" "$1"; }
    late() { printf '%s\n' "session failed: c10-a34-1.B: TimeoutError: timed out" "$@" >"$ST/peer.log"; }
    late "session failed: c06-a34-1.A: TimeoutError: timed out" "session begun: c12-a34-1.A"; [ "$(waits "session begun: c12-a34-1.A")" = 0 ] || bad "another's failure was taken for its own"
    late "session failed: c12-a34-10.A: TimeoutError: timed out" "gone before its turn: c12-a34-1.A"; [ "$(waits "session begun: c12-a34-1.A")" = 1 ] || bad "not waited for"
    late "session failed: c10-a34-1.B: Refused: no log came"; [ "$(waits "session whole: c10-a34-1.A")" = 2 ] || bad "its other app's failure was not taken for its own"
    late "session failed: mqtt-1: Refused: no log came"; [ "$(waits "session whole: mqtt-1")" = 2 ] || bad "its failure was not seen"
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
# A hard end while a program's server serves: --finish ends the servers too, whose ports the next block needs, and removes what was unpacked.
case_a_hard_end_with_servers() {
    programs "$T/programs" "$T/root/lab/shapes/programs.tsv"
    local at="$T/root/build/$KIND/api34-*/servers/mumble.log"
    # Its first line of somebody who is in is the meeting's before any session, its second the session's own.
    hard() { (for _ in $(seq 1800); do [ "$(cat $at 2>/dev/null | grep -c Authenticated)" -lt 2 ] || { sleep 1; pkill -KILL -f "^bash $T/root/lab/shapes/record.sh"; break; }; sleep 0.1; done) & }
    KEPT=yes PLAY="c16-a34-1" LIMIT=400 MORE="WITH_PROGRAMS=yes PROGRAMS=$T/programs" study hard
    [ "$(pgrep -fc "$RUN/servers/root")" = 2 ] || bad "not both servers were left, so this shows nothing: $(pgrep -af "$RUN/servers")"
    ANDROID_HOME=$T/sdk SHAPES_FAKE_SDK=$ST PATH=$T/bin:$PATH bash "$T/root/lab/shapes/record.sh" --finish "$RUN" >"$T/out" 2>&1; CODE=$?
    code 1; told '^c16-a34-1\tc16\tstudy\tnot played: the run broke off'; [ -f "$RUN/ended" ] || bad "not ended"
    [ -z "$(pgrep -f "$RUN/servers/root")" ] || { bad "a server runs on: $(pgrep -af "$RUN/servers/root")"; pkill -KILL -f "$RUN/servers/root"; }
    [ ! -e "$RUN/servers" ] && [ ! -e "$RUN/programs" ] || bad "what was unpacked stays"
}
# A hard end within a session: it is finished as any run is.
case_a_hard_end() {
    hard() { (for _ in $(seq 900); do ! grep -q "session goes: c07-a34-1" "$T"/root/build/$KIND/api34-*/peer.log 2>/dev/null || { sleep 1; pkill -KILL -f "^bash $T/root/lab/shapes/record.sh"; break; }; sleep 0.1; done) & }
    KEPT=yes PLAY="c01-a34-1 c07-a34-1" study hard
    ANDROID_HOME=$T/sdk SHAPES_FAKE_SDK=$ST PATH=$T/bin:$PATH bash "$T/root/lab/shapes/record.sh" --finish "$RUN" >"$T/out" 2>&1; CODE=$?
    code 1; told '^c01-a34-1\tc01\tstudy\twhole'; told '^c07-a34-1\tc07\tstudy\tnot played: the run broke off'; [ "$(one c01-a34-1 's["beside"]')" = same ] || bad "not compared"
}

cases "$@"
