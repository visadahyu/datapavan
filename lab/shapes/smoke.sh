#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The shapes lab's smoke run on one emulator of its own (lab/shapes/README.md): the sender plays one session of each class, and
# each is labelled from its log and the emulator's own capture, and scored. No VPN and nothing of Datapavan's runs: it tries
# the chain from the app to the table on Android, and measures no rule and no engine.
#
#   lab/shapes/smoke.sh API [SECONDS [CLASS...]]        by default 300 seconds of every class, about four hours
#
# API: of an installed google_apis x86_64 image. Each run makes its own folder, build/shapes-smoke/apiAPI-TIME, which its first
# line names, and its own emulator there, with 4 GB, stopped at the end. ADB_PORT (5580, and the one after it) and PEER_PORT (18850,
# and the three after it) move its ports, for two at once; CORES, as "0-5", keeps the emulator to those CPUs; AWAKE=1 has the sender
# hold a wake lock.
#
# Whatever breaks, what was played is labelled and scored: every command to the device has a time limit, a session that does not
# come is tried once more, and an error, an emulator that ends or a TERM goes on to the labels. No command is sent to an emulator
# this run did not start: before each, its process must live and the device at its port must bear its name. Its last line says
# PASS or not, and it ends by itself.
. "$(dirname "${BASH_SOURCE[0]}")/emulator.sh" || exit 1
[[ ${1:-} =~ ^[0-9]+$ ]] && [[ ${2:-300} =~ ^[1-9][0-9]*$ ]] || usage
API=$1 SECONDS_EACH=${2:-300} KIND=shapes-smoke; shift; [ $# -eq 0 ] || shift
CLASSES=("$@"); [ $# -gt 0 ] || CLASSES=(all)

label_all() {
    local folder done whole
    for folder in "$W"/sessions/*/; do
        [ ! -d "$folder" ] || [ -f "$folder/session.json" ] || label_one "${folder%/}" --capture "$W/capture.pcap" --port "$PEER"
    done | tee "$W/labels.txt"
    mapfile -t done < <(labelled)
    close_ledger
    whole=$WHOLE
    [ "${#done[@]}" -eq 0 ] || timeout -k 5 1800 python3 -I "$TOOL/shapes.py" score "${done[@]}" >"$W/table.tsv" || note "no table"
    note "== ${#done[@]} of $PLANNED sessions fit their capture, $whole of them whole; $W"
    [ "$whole" -eq "$PLANNED" ]
}

prepare
start_emulator
install_app "$W/shapes-app.apk" "the sender"
screen
settle "$AT_FIRST" || { note "Wi-Fi did not stay off, or mobile data did not come up: a capture would miss the sessions"; exit 1; }
start_peer || { note "the peer did not start; see $W/peer.log"; exit 1; }
play_all
exit 0
