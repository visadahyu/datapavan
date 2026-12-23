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
case_miscounts() { run put miscounts; code 1; says "2 of them whole, 1 as the capture has them"; says "datagrams came, "; labelled "$BOTH"; }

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
    WITH="ADVANCED_APK=$T/apk/changed.apk POOL=training" run put; refused "$T/apk/changed.apk was built from changes no commit holds"
    WITH="POOL=heldout" run put; refused "POOL=heldout"
    WITH="LINK=uplink-9" run put; refused "LINK=uplink-9 is no level"
    WITH="LINK=uplink-500" run put; refused "LINK=uplink-500 is not for telemetry, but for: voice-20 voice-60"
    WITH="VIA=wireguard" run put no-image; refused "no image datapavan-wglab-peer"
    WITH="VIA=wireguard" BEFORE="python3 -c 'import socket,time; s=socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.bind((\"127.0.0.1\",18854)); time.sleep(30)' & sleep 1" run put; refused "port 18854 is taken"
}
case_docker_fails() { WITH="VIA=wireguard" run put docker-fails; code 1; says "the lab's WireGuard peer did not start: docker: no"; labelled ""; }

cases "$@"
