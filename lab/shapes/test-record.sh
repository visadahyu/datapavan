#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The test of record.sh's ways and ends, with no emulator, no Docker and nothing of Datapavan's: stand-ins as test-smoke.sh's (standins.sh), and one for
# Advanced with the lab's traces (standins/more.py), which gives a session's trace from what the stand-in emulator saw of it. It shows what the runner does with
# each answer and each failure, and nothing of what the engine, Android or its tc do.
#
#   lab/shapes/test-record.sh [CASE...]
SCRIPT=record.sh KIND=shapes-record
. "$(dirname "${BASH_SOURCE[0]}")/standins.sh" || exit 1
cp "$HERE/standins/more.py" "$HERE/standins/wrapped.py" "$T/" && cp "$HERE/standins/docker" "$T/bin/"
export SHAPES_TOOLS=$HERE
told() { grep -qF -- "$(printf '%b' "$1")" "$RUN/sessions/ledger.tsv" || bad "the ledger does not tell: $1: $(cat "$RUN/sessions/ledger.tsv")"; }
BOTH="game-sync-30-1/session.json telemetry-1/session.json "
FIRST=game-sync-30-1

# A build of Advanced as its record tells of it.
built() { mkdir -p "$T/apk"; echo "$1" >"$T/apk/$1.apk"; printf '%s\n' "commit 0123" "dirty ${2:-no}" "apk_sha256 ${3:-$(sha256sum "$T/apk/$1.apk" | cut -d' ' -f1)}" ${4-"lab_trace yes"} >"$T/apk/$1.apk.built-from"; }
built good && export ADVANCED_APK=$T/apk/good.apk
beside() { local got; got=$(awk -F'\t' 'NR > 1 { print $1 "=" $NF }' "$RUN/beside.tsv" | tr '\n' ' '); [[ $got == $1 ]] || bad "beside the capture: $got, not $1"; }
# No try left the emulator's network limited, or a trace that ran on.
tidy() { [ "$(tail -1 "$ST/root.log" 2>/dev/null | cut -d' ' -f1-5)" = "${1:-}" ] || bad "the last word to tc: $(tail -1 "$ST/root.log")"; ! grep -q '"on": true' "$ST/engine.json" || bad "the trace runs on"; }

case_direct() {
    run put; code 0; says "== PASS"; labelled "$BOTH"; beside "game-sync-30-1=same telemetry-1=same "; tidy
    says "== 2 of 2 sessions fit the engine's trace, 2 of them whole, 2 as the capture has them"
    grep -q '"via": "direct"' "$RUN/sessions/$FIRST/session.json" && grep -q '"uid": 10234' "$RUN/sessions/$FIRST/session.json" || bad "not the condition or the UID"
    [ "$(wc -l <"$RUN/sessions/$FIRST/seconds.tsv")" -ge 4 ] || bad "no seconds"
    [ -z "$(ls "$ST" | grep '^packets-')" ] || bad "a trace left on the phone"
    [ ! -e "$RUN/avd" ] && [ ! -e "$RUN/capture.pcap" ] && [ ! -e "$RUN/owner" ] && [ -f "$RUN/ended" ] || bad "what need not stay: $(ls "$RUN")"
    grep -q '"beside": "same"' "$RUN/sessions/$FIRST/session.json" || bad "not what the capture has"
    grep -q "\"tools\": \"$(python3 -I "$T/root/lab/shapes/shapes.py" digest)\"" "$RUN/sessions/$FIRST/session.json" && grep -q '"engine": "0123/' "$RUN/sessions/$FIRST/session.json" || bad "not who made it"
    [ "$(cut -f1,3 "$RUN/sessions/ledger.tsv" | tr '\n\t' ';=')" = "game-sync-30-1=trial;telemetry-1=trial;" ] || bad "the ledger: $(cat "$RUN/sessions/ledger.tsv")"
}
case_wireguard() {
    WITH=VIA=wireguard run put wireguard; code 0; says "== PASS"; labelled "$BOTH"; beside "game-sync-30-1=same telemetry-1=same "
    grep -q '"via": "wireguard"' "$RUN/sessions/$FIRST/session.json" || bad "not the condition"
    grep -q "^Endpoint = 10.0.2.2:18854" "$ST/shapes.conf" && grep -q "^PrivateKey = made-up-key=" "$ST/shapes.conf" || bad "not the tunnel's configuration"
    grep -q "^run -d .*-p 127.0.0.1:18854:51820/udp" "$ST/docker.log" && grep -q "^run --rm .*--cap-drop ALL" "$ST/docker.log" || bad "not the containers"
    ! grep "^run" "$ST/docker.log" | grep -qv -- "--pull never" || bad "a container that may be fetched"
    grep -q "^rm -f shapes-" "$ST/docker.log" || bad "the containers were left"
    [ -z "$(grep -r made-up-key "$RUN" 2>/dev/null)" ] || bad "a key in the run's folder"
}
case_chain() { WITH=VIA=chain run put; code 0; says "== PASS"; beside "*same *same "; grep -q '"via": "chain"' "$RUN/sessions/$FIRST/session.json" || bad "not the condition"; }

# What would be the same for every session ends the run at once.
case_trace_absent() { run put trace-absent; code 1; says "the trace was not started with room for 262144: lab-packets absent; what is left is not played"; labelled ""; }
case_other_room() { run put room-wrong; code 1; says "the trace was not started with room for 262144: lab-packets started 262143"; labelled ""; }
case_another_uid() { run put other-uid; code 1; says "under UID 10234 the engine counted 0 packets, and"; says "what is left is not played"; labelled ""; }
case_no_tc() { PLAY=game-sync-30 WITH="LINK=uplink-500" run put tc-fails; code 1; says "the phone did not take the link's limits: $FIRST on: failed: tc qdisc replace dev eth0 root handle 1: htb"; labelled ""; }

# What may befall one session: it is played once more, and what the first try left is kept apart.
again() { code 0; says "$FIRST: $1"; says "$FIRST: played the second time"; says "== PASS"; labelled "$BOTH"; [ "$(ls "$RUN/broken")" != "" ] || bad "nothing in broken/"; grep -q "$FIRST.*not kept: $1" "$RUN/sessions/ledger.tsv" || bad "not in the ledger"; }
case_engine_restarts() { run put restarts; again "the engine started afresh"; }
case_trace_drops() { run put drops; again "its trace dropped 3 packets"; }
case_no_file() { run put no-file; again "the trace's file did not come"; }
case_one_failure() { run put svc-fails wifi-on install-fails start-fails; code 0; says "$FIRST: did not come whole; once more"; says "== PASS"; labelled "$BOTH"; }
case_tunnel_down() {
    run eval '(for _ in $(seq 900); do ! grep -q "session begun: game-sync-30-1" "$T"/root/build/$KIND/api34-*/peer.log 2>/dev/null || { sleep 1; rm "$ST/vpn"; break; }; sleep 0.1; done) &'
    code 0; says "Advanced's tunnel is down: started again"; says "$FIRST: played the second time"; labelled "$BOTH"
}
case_another_way() { WITH=VIA=chain run put went-direct; code 1; says "its flows went direct, not tool"; says "$FIRST: not whole"; labelled ""; }

# The engine's count is not the capture's: whole sessions, and no pass.
case_miscounts() {
    run put miscounts; code 1; says "1 of them whole, 1 as the capture has them"; says "datagrams came, "; labelled "$BOTH"
    told "$FIRST\tgame-sync-30\ttrial\tvoid: the engine's count is not the capture's"; [ -f "$RUN/capture.pcap" ] || bad "the capture that shows it is gone"
}
# Every session played or meant to be has its line, whatever became of it.
case_never_begins() { run put never-begins=$FIRST; code 1; says "$FIRST: not whole"; told "$FIRST\tgame-sync-30\ttrial\tnot played: it did not begin"; labelled "telemetry-1/session.json "; }
case_wifi_returns() { run put wifi-returns-in=$FIRST; code 1; told "$FIRST\tgame-sync-30\ttrial\tnot kept: its network was not the same after it"; [ "$(ls "$RUN/broken" | wc -l)" = 2 ] || bad "in broken/: $(ls "$RUN/broken")"; labelled "telemetry-1/session.json "; }
case_a_late_file() { run put late-file; code 0; says "the trace's file did not come"; labelled "$BOTH"; [ -z "$(ls "$ST" | grep 'packets-')" ] || bad "the file that came late is still there"; }

# adb away for a while costs no session; away for long, it ends the run.
away() { (for _ in $(seq 900); do ! grep -q "session whole: $FIRST" "$T"/root/build/$KIND/api34-*/peer.log 2>/dev/null || { sleep "$1"; echo another >"$ST/other-name"; sleep "$2"; rm -f "$ST/other-name"; break; }; sleep 0.1; done) & }
case_an_outage() { WITH="SESSIONS=2 SHAPES_FAKE_OUTAGE=60" LIMIT=200 run away 0 25; labelled "game-sync-30-1/session.json game-sync-30-2/session.json telemetry-1/session.json telemetry-2/session.json "; }
case_a_long_outage() { WITH="SHAPES_FAKE_OUTAGE=5" LIMIT=200 KEPT=yes run away 0 60; code 1; says "no network to capture for 0 minutes"; ! grep -q "tunnel is down" "$T/out" || bad "a tunnel mended that nobody could ask of"; told "telemetry-1\ttelemetry\ttrial\tnot played: no network"; }

# The disk, the clock and the stop file end a run between two sessions, and what is left is told.
case_little_disk() { run put free=57; code 1; says "refused: 57 GB of disk free: 50 must stay free"; [ ! -f "$ST/adb.log" ] || ! grep -q install "$ST/adb.log" || bad "it began"; [ -z "$(ls "$T/root/build/$KIND" 2>/dev/null)" ] || bad "a folder left"; }
soon() { (for _ in $(seq 900); do ! grep -q "session begun: $FIRST" "$T"/root/build/$KIND/api34-*/peer.log 2>/dev/null || { "$@"; break; }; sleep 0.1; done) & }
between() { code 1; says "$1; what is left is not played"; told "telemetry-1\ttelemetry\ttrial\tnot played: $1"; labelled "$FIRST/session.json "; }
case_the_disk_fills() { fill() { echo 49 >"$ST/free"; }; run soon fill; between "under 50 GB of disk free"; }
case_the_stop_file() { WITH="STOP_FILE=$T/stop NIGHT_LOG=$T/night.log" run soon touch "$T/stop"; between "stopped by the stop file"; [ "$(cut -d' ' -f2- "$T/night.log" | tr '\n' ';')" = "emulator-5580 $FIRST played;emulator-5580 stopped by the stop file;" ] || bad "the night's log: $(cat "$T/night.log")"; }
case_the_time_is_up() { WITH="UNTIL=$(($(date +%s) + 5))" run put; code 1; says "the time is up; what is left is not played"; told "$FIRST\tgame-sync-30\ttrial\tnot played: the time is up"; labelled ""; }

# A hard end: nothing is labelled, the emulator and the peer go on. --finish ends them and labels what was played; a second one does nothing.
case_a_hard_end() {
    hard() { sleep 1; pkill -KILL -f "^bash $T/root/lab/shapes/record.sh"; }
    second() { (for _ in $(seq 900); do ! grep -q "session begun: telemetry-1" "$T"/root/build/$KIND/api34-*/peer.log 2>/dev/null || { hard; break; }; sleep 0.1; done) & }
    KEPT=yes run second
    labelled ""
    HOME=$T ANDROID_HOME=$T/sdk SHAPES_FAKE_SDK=$ST PATH=$T/bin:$PATH bash "$T/root/lab/shapes/record.sh" --finish "$RUN" >"$T/out" 2>&1; CODE=$?
    code 1; labelled "$FIRST/session.json "; beside "game-sync-30-1=same "; told "$FIRST\tgame-sync-30\ttrial\twhole"; told "telemetry-1\ttelemetry\ttrial\tnot played: the run broke off"
    [ ! -e "$RUN/avd" ] && [ -f "$RUN/ended" ] || bad "not ended: $(ls "$RUN")"
    HOME=$T ANDROID_HOME=$T/sdk SHAPES_FAKE_SDK=$ST bash "$T/root/lab/shapes/record.sh" --finish "$RUN" >"$T/out" 2>&1; CODE=$?; code 0; says "ended already"
}

# A set's rows: each session with its own seconds, link and screen, in the pool of the set; and none without them.
case_a_sets_rows() {
    mkdir "$T/frozen"; echo sender >"$T/frozen/shapes-app.apk"; echo 0123 >"$T/frozen/commit.txt"
    printf '%s\t0\t0\t%s\t%s\t7\t%s\t34\tdirect\t%s\t%s\t%s\t-\n' 0 game-sync-30-7 game-sync-30 4 uplink-500 - on 1 telemetry-tls-7 telemetry 3 - tls on 2 mqtt-7 mqtt 3 - - off >"$T/rows"
    WITH="POOL=training ROWS=$T/rows SHAPES_FROZEN=$T/frozen" run put; labelled "game-sync-30-7/session.json mqtt-7/session.json telemetry-tls-7/session.json "
    code 0; says "3 as the capture has them or told apart from it"
    local at=$RUN/sessions
    grep -q '"link": "uplink-500"' "$at/game-sync-30-7/session.json" && ! grep -q '"link"' "$at/mqtt-7/session.json" && grep -q '"over": "tls"' "$at/telemetry-tls-7/session.json" || bad "not each session's own condition"
    grep -q "^seconds.4$" "$at/game-sync-30-7/session.plan" && grep -q '"split": "training"' "$at/mqtt-7/session.json" || bad "not its seconds or its pool"
    grep -qx "mWakefulness=Asleep" "$RUN/state/mqtt-7.after" && grep -qx "mWakefulness=Awake" "$RUN/state/mqtt-7.before" && grep -qx "mWakefulness=Awake" "$RUN/state/game-sync-30-7.after" || bad "not its screen"
    grep -q "session mqtt-7 --ei wait 8" "$ST/adb.log" && ! grep -q "session game-sync-30-7 --ei" "$ST/adb.log" || bad "not told to wait"
    tidy "tc qdisc del dev eth0"
    ST=$T/again; WITH="POOL=training ROWS=$T/rows SHAPES_FROZEN=$T/frozen VIA=chain" NAME=again run put; code 1; says "refused: $T/rows holds no rows, or some of another version or way"
}
# Two runs that begin in one second, each on ports of its own.
case_two_at_once() {
    ST=$T/state-$NAME; mkdir "$ST"
    unshare --user --map-root-user --net bash -c "ip link set lo up; export HOME=$T ANDROID_HOME=$T/sdk SHAPES_FAKE_SDK=$ST/ PATH=$T/bin:$PATH; for i in 0 1; do ADB_PORT=\$((5580 + 2 * i)) PEER_PORT=\$((18850 + 10 * i)) UNTIL=1 timeout 60 bash $T/root/lab/shapes/record.sh 34 3 telemetry >$T/two-\$i 2>&1 & done; wait"
    [ "$(cat "$T"/two-? | grep -c "^== this run's folder")" = 2 ] || bad "not both began: $(cat "$T"/two-?)"
}

case_uplink() {
    PLAY=game-sync-30 WITH="LINK=uplink-500" run put; code 0; says "== PASS"; tidy "tc qdisc del dev eth0"
    grep -q "^tc class add .* rate [0-9]*bit " "$ST/root.log" && grep -q "^tc class change .* rate 1000000000bit " "$ST/root.log" || bad "not the limit, or never lifted"
    labelled "$FIRST/session.json "; grep -q '"link": "uplink-500"' "$RUN/sessions/$FIRST/session.json" || bad "not the condition"
}
case_a_signal() {
    run eval '(for _ in $(seq 900); do ! grep -q "session begun: telemetry-1" "$T"/root/build/$KIND/api34-*/peer.log 2>/dev/null || { sleep 1; pkill -TERM -f "^bash $T/root/lab/shapes/record.sh"; break; }; sleep 0.1; done) &'
    code 1; says "stopped by a signal"; labelled "$FIRST/session.json "; beside "game-sync-30-1=same "; tidy
}
case_emulator_dies() {
    run eval '(for _ in $(seq 900); do ! grep -q "session begun: telemetry-1" "$T"/root/build/$KIND/api34-*/peer.log 2>/dev/null || { sleep 1; touch "$ST/dies"; break; }; sleep 0.1; done) &'
    code 1; says "the emulator ended"; labelled "$FIRST/session.json "; beside "game-sync-30-1=same "
}
# Refused before anything starts.
case_refused() {
    refused() { code 1; says "refused: $1"; [ ! -f "$ST/adb.log" ] || bad "sent a command"; rm -rf "$ST"; }
    built untraced no "" ""; built changed yes; built other no 0123
    WITH="ADVANCED_APK=$T/apk/none.apk" run put; refused "no Advanced with a record"
    WITH="ADVANCED_APK=$T/apk/untraced.apk" run put; refused "$T/apk/untraced.apk was built without the lab's traces"
    WITH="ADVANCED_APK=$T/apk/other.apk" run put; refused "$T/apk/other.apk is not the build its record names"
    printf '0\t0\t0\tmqtt-1\tmqtt\t1\t3\t34\tdirect\t-\t-\ton\t-\n' >"$T/some-rows"
    WITH="ADVANCED_APK=$T/apk/changed.apk POOL=training ROWS=$T/some-rows SHAPES_FROZEN=$T" run put; refused "$T/apk/changed.apk was built from changes no commit holds"
    WITH="POOL=training" run put; refused "training sessions are recorded from a set's list"
    WITH="POOL=heldout ROWS=$T/some-rows SHAPES_FROZEN=$T" run put; refused "a held-out session waits for its registration"
    WITH="OVER=quic" run put; code 2; rm -rf "$ST"
    WITH="LINK=uplink-9" run put; refused "LINK=uplink-9 is no level"
    WITH="LINK=uplink-500" run put; refused "LINK=uplink-500 is not for telemetry, but for: voice-20 voice-60"
    WITH="VIA=wireguard" run put no-image; refused "no image datapavan-wglab-peer"
    WITH="VIA=wireguard" BEFORE="python3 -c 'import socket,time; s=socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.bind((\"127.0.0.1\",18854)); time.sleep(30)' & sleep 1" run put; refused "port 18854 is taken"
}
case_docker_fails() { WITH="VIA=wireguard" run put docker-fails; code 1; says "the lab's WireGuard peer did not start: docker: no"; labelled ""; }

cases "$@"
