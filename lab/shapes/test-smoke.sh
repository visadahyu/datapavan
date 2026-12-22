#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The test of smoke.sh's ways and ends, with no emulator: stand-ins for the SDK's adb, emulator and avdmanager, each made to fail in
# a way of its own, and the sender's own code on this computer's JVM in the app's place. Everything runs in network namespaces of
# its own, so that no port of the computer is taken.
#
#   lab/shapes/test-smoke.sh [CASE...]
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
why=$(unshare --user --map-root-user --net sh -c 'ip link set lo up' 2>&1) || { echo "smoke.sh's test: NOT RUN: no network namespace here: $why"; exit 0; }
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/sdk/platform-tools" "$T/sdk/emulator" "$T/sdk/cmdline-tools/latest/bin" "$T/classes" "$T/root/build"
# A root of its own, so that nothing is written in the repository's build folder.
mkdir "$T/root/lab" && cp -r "$HERE" "$T/root/lab/shapes" && mkdir "$T/root/build/shapes-speech" && cp "$HERE"/speech/tables/* "$T/root/build/shapes-speech/"
for table in "$T"/root/build/shapes-speech/opus-*; do cp "$table" "${table%-?.txt}-fec-${table: -5}"; done
touch "$T/root/build/shapes-speech/whole"
javac --release 17 -XDsuppressNotes -d "$T/classes" $(find "$ROOT/lab/shapes-app/src" "$ROOT/lab/shapes-app/test" -name '*.java' \
    ! -name ShapesLabActivity.java ! -name ShapesLabService.java) || exit 1

cat >"$T/sdk/cmdline-tools/latest/bin/avdmanager" <<'E2'
#!/usr/bin/env bash
mkdir -p "$ANDROID_AVD_HOME/$4.avd"; printf 'hw.ramSize=1\nhw.cpu.ncore=1\n' >"$ANDROID_AVD_HOME/$4.avd/config.ini"; echo "$4" >"$SHAPES_FAKE_SDK/avd"
E2
# The emulator: a capture of the loopback, written as it comes.
cat >"$T/sdk/emulator/emulator" <<E2
#!/usr/bin/env python3
import os, signal, sys, time
sys.dont_write_bytecode = True
sys.path[:0] = ["$ROOT/lab/shapes-app", "$HERE"]
state = os.environ["SHAPES_FAKE_SDK"]
if os.path.exists(state + "/ends-at-once"):
    sys.exit("the port is in use")
import chain
capture = chain.Capture()
over = []
signal.signal(signal.SIGTERM, lambda *_: over.append(1))
with open(state + "/pid", "w") as f:
    f.write(str(os.getpid()))
capture.start()
with open(sys.argv[sys.argv.index("-tcpdump") + 1], "wb") as out:
    while not over or os.path.exists(state + "/never-ends"):
        time.sleep(0.1)
        while capture.parts:
            out.write(capture.parts.pop(0))
        out.flush()
        if os.path.exists(state + "/dies"):
            os._exit(1)
os._exit(0)
E2
cat >"$T/sdk/platform-tools/adb" <<E2
#!/usr/bin/env bash
S=\$SHAPES_FAKE_SDK
[ "\$1" != devices ] || { echo "List of devices attached"; [ ! -e "\$S/known" ] || printf 'emulator-5580\tdevice\n'; exit 0; }
shift 2; echo "\$*" >>"\$S/adb.log"
once() { [ -e "\$S/\$1" ] && rm "\$S/\$1"; }
case "\$*" in
    "emu avd name") cat "\$S/other-name" 2>/dev/null || cat "\$S/avd"; echo OK ;;
    "emu kill") [ -e "\$S/never-ends" ] || kill "\$(cat "\$S/pid")"; echo "OK: killing emulator, bye bye" ;;
    "shell getprop sys.boot_completed") echo 1 ;;
    "install"*) ! once install-fails || { echo "adb: device offline" >&2; exit 1; } ;;
    "shell svc wifi disable") ! once svc-fails || { echo "Can't find service: wifi" >&2; exit 1; }; rm -f "\$S/wifi-on" ;;
    "shell dumpsys wifi") if [ -e "\$S/wifi-on" ]; then echo "Wi-Fi is enabled"; else echo "Wi-Fi is disabled"; fi ;;
    "shell dumpsys connectivity") echo "  NetworkAgentInfo{network{100} ni{[type: MOBILE[LTE], state: CONNECTED/CONNECTED]}}" ;;
    "shell dumpsys power") echo "  mWakefulness=Awake" ;;
    "shell am start"*)
        ! once start-fails || { echo "adb: device offline" >&2; exit 1; }
        args=("\$@"); name=\${args[10]}
        [ "\$name" != "\$(cat "\$S/wifi-returns-in" 2>/dev/null)" ] || touch "\$S/wifi-on"
        [ "\$name" != "\$(cat "\$S/never-begins" 2>/dev/null)" ] || exit 0
        setsid java -cp $T/classes org.visadahyu.lab.shapesapp.ShapesLabHost "127.0.0.1:\${args[7]#*:}" "\$name" >>"\$S/host.log" 2>&1 & ;;
esac
exit 0
E2
chmod +x "$T/sdk/platform-tools/adb" "$T/sdk/emulator/emulator" "$T/sdk/cmdline-tools/latest/bin/avdmanager"

failed=0
bad() { echo "FAILED: $NAME: $*"; tail -15 "$T/out" | sed 's/^/    /'; failed=1; }
# Runs smoke.sh on two sessions of 3 s in a namespace of its own, for 100 s at the most, with the flags of the case in the stand-ins' folder.
run() {
    ST=$T/state-$NAME; mkdir "$ST"; rm -rf "$T/root/build/shapes-smoke"
    "$@"
    unshare --user --map-root-user --net bash -c "ip link set lo up; ${BEFORE:-:}; ANDROID_HOME=$T/sdk SHAPES_FAKE_SDK=$ST timeout -k 5 ${LIMIT:-100} bash $T/root/lab/shapes/smoke.sh 34 3 game-sync telemetry" >"$T/out" 2>&1
    CODE=$?
    # A sender or an emulator left by a run would hold nothing else: the namespace goes with its last process.
    [ ! -f "$ST/pid" ] || ! kill -0 "$(cat "$ST/pid")" 2>/dev/null || { [ -n "${KEPT:-}" ] || bad "its emulator still runs"; kill -9 "$(cat "$ST/pid")"; }
    RUN=$(echo "$T"/root/build/shapes-smoke/api34-*)
}
put() { while [ $# -gt 0 ]; do echo "${1#*=}" >"$ST/${1%%=*}"; shift; done; }
code() { [ "$CODE" = "$1" ] || bad "exit $CODE, not $1"; }
says() { grep -qF -- "$1" "$T/out" || bad "does not say: $1"; }
labelled() { local got; got=$(cd "$RUN/sessions" 2>/dev/null && ls -d */session.json 2>/dev/null | tr '\n' ' '); [ "$got" = "$1" ] || bad "labelled: $got, not $1"; }
BOTH="game-sync-1/session.json telemetry-1/session.json "

case_well() { run put; code 0; says "== 2 of 2 sessions fit their capture, 2 of them whole"; says "== PASS"; labelled "$BOTH"; [ "$(grep -c game-sync "$RUN/table.tsv")" = 1 ] || bad "no table"; }
# One command that fails, once each: Wi-Fi's, the install, the first start.
case_one_failure() { run put svc-fails wifi-on install-fails start-fails; code 0; says "game-sync-1: did not come whole; once more"; says "== PASS"; labelled "$BOTH"; }
case_never_begins() { run put never-begins=game-sync-1; code 1; says "game-sync-1: not whole"; says "== NOT A PASS"; labelled "telemetry-1/session.json "; }
case_emulator_never_ends() { run put never-ends; code 0; says "killed"; labelled "$BOTH"; }
case_emulator_dies() {
    LIMIT=100 run eval '(for _ in $(seq 600); do ! grep -q "session whole: game-sync-1" "$T"/root/build/shapes-smoke/api34-*/peer.log 2>/dev/null || { sleep 1; touch "$ST/dies"; break; }; sleep 0.1; done) &'
    code 1; says "the emulator ended"; says "== NOT A PASS"; labelled "game-sync-1/session.json "
}
case_wifi_returns() { run put wifi-returns-in=game-sync-1; code 1; says "game-sync-1: not labelled: its network"; labelled "telemetry-1/session.json "; }
case_a_signal() {
    run eval '(for _ in $(seq 600); do ! grep -q "session whole: game-sync-1" "$T"/root/build/shapes-smoke/api34-*/peer.log 2>/dev/null || { sleep 2; pkill -TERM -f "^bash $T/root/lab/shapes/smoke.sh"; break; }; sleep 0.1; done) &'
    code 1; says "stopped by a signal"; labelled "game-sync-1/session.json "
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

[ $# -gt 0 ] || set -- $(declare -F | sed -n 's/^declare -f case_//p')
for NAME in "$@"; do
    "case_$NAME"
    echo "$NAME: done"
done
[ "$failed" = 0 ] || exit 1
echo "smoke.sh's test passed: $# cases"
