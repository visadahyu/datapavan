#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The test of smoke.sh's ways and ends, with no emulator: stand-ins for the SDK's adb, emulator and avdmanager, each made to fail in
# a way of its own, and the sender's own code on this computer's JVM in the app's place. Everything runs in network namespaces of
# its own, so that no port of the computer is taken.
#
#   lab/shapes/test-smoke.sh [CASE...]
SCRIPT=smoke.sh KIND=shapes-smoke
. "$(dirname "${BASH_SOURCE[0]}")/standins.sh" || exit 1
BOTH="game-sync-30-1/session.json telemetry-1/session.json "

case_well() { run put; code 0; says "== 2 of 2 sessions fit their capture, 2 of them whole"; says "== PASS"; labelled "$BOTH"; [ "$(grep -c "game-sync-30" "$RUN/table.tsv")" = 1 ] || bad "no table"; }
# One command that fails, once each: Wi-Fi's, the install, the first start.
case_one_failure() { run put svc-fails wifi-on install-fails start-fails; code 0; says "game-sync-30-1: did not come whole; once more"; says "== PASS"; labelled "$BOTH"; }
case_the_wrong_word() { WITH="EMULATOR_ARGS=-allow-host-audio" run put; code 1; says "a word that lets the emulator hear this computer's microphone"; [ ! -f "$ST/pid" ] || bad "it was started"; }
case_never_begins() { run put never-begins=game-sync-30-1; code 1; says "game-sync-30-1: not whole"; says "== NOT A PASS"; labelled "telemetry-1/session.json "; }
case_emulator_never_ends() { run put never-ends; code 0; says "killed"; labelled "$BOTH"; }
case_emulator_dies() {
    LIMIT=100 run eval '(for _ in $(seq 600); do ! grep -q "session whole: game-sync-30-1" "$T"/root/build/shapes-smoke/api34-*/peer.log 2>/dev/null || { sleep 1; touch "$ST/dies"; break; }; sleep 0.1; done) &'
    code 1; says "the emulator ended"; says "== NOT A PASS"; labelled "game-sync-30-1/session.json "
}
case_wifi_returns() {
    run put wifi-returns-in=game-sync-30-1; code 1; says "game-sync-30-1: its network was not Wi-Fi off"; says "game-sync-30-1: not whole"; labelled "telemetry-1/session.json "
    [ "$(grep -c "^game-sync-30-1.*not kept: its network was not the same after it" "$RUN/sessions/ledger.tsv")" = 2 ] || bad "the ledger: $(cat "$RUN/sessions/ledger.tsv")"
}
case_a_signal() {
    run eval '(for _ in $(seq 600); do ! grep -q "session whole: game-sync-30-1" "$T"/root/build/shapes-smoke/api34-*/peer.log 2>/dev/null || { sleep 2; pkill -TERM -f "^bash $T/root/lab/shapes/smoke.sh"; break; }; sleep 0.1; done) &'
    code 1; says "stopped by a signal"; labelled "game-sync-30-1/session.json "
}
# Another lane's emulator answers at the port: it is asked its name and nothing else, whether this run's own ended or lives.
nothing_but_its_name() { [ -z "$(grep -vx 'emu avd name' "$ST/adb.log" 2>/dev/null)" ] || bad "sent to another's: $(grep -vx 'emu avd name' "$ST/adb.log" | sort -u | tr '\n' ';')"; }
case_anothers_and_ours_ended() { run put ends-at-once other-name=another; code 1; says "the emulator ended before it booted"; nothing_but_its_name; }
case_anothers_and_ours_lives() { run put other-name=another; code 1; says "is not this run's"; nothing_but_its_name; }
case_a_port_taken() {
    for port in 5580 5581 18850 18853; do
        BEFORE="python3 -c 'import socket,time; s=socket.socket(); s.bind((\"127.0.0.1\",$port)); s.listen(); time.sleep(30)' & sleep 1"
        run put; code 1; says "port $port is taken"; [ ! -f "$ST/adb.log" ] || bad "sent a command"; rm -rf "$ST"
    done
    BEFORE=''
}
case_a_device_known() { run put known; code 1; says "adb already knows"; [ ! -f "$ST/adb.log" ] || bad "sent a command"; }

cases "$@"
