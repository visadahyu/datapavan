# SPDX-License-Identifier: Apache-2.0
# Stand-ins for the SDK's adb, emulator and avdmanager, and how a runner is run with them (sourced by test-smoke.sh and test-record.sh, which set
# SCRIPT, the runner's name, and KIND, its folder under build/). No emulator: the sender's own code runs on this computer's JVM in the app's
# place, and everything runs in network namespaces of its own, so that no port of the computer is taken.
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
why=$(unshare --user --map-root-user --net sh -c 'ip link set lo up' 2>&1) || { echo "$SCRIPT's test: NOT RUN: no network namespace here: $why"; exit 0; }
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/sdk/platform-tools" "$T/sdk/emulator" "$T/sdk/cmdline-tools/latest/bin" "$T/classes" "$T/root/build" "$T/bin"
# A root of its own, so that nothing is written in the repository's build folder.
mkdir "$T/root/lab" && cp -r "$HERE" "$T/root/lab/shapes" && cp -r "$HERE/../sensor-log" "$T/root/lab/sensor-log"
# What the builds leave there: a runner under stand-ins builds nothing, and copies what it would copy.
mkdir -p "$T/root/build/shapes-app" "$T/root/build/shapes-recorder" "$T/root/build/test-tool"
for apk in shapes-app/shapes-app shapes-recorder/recorder-a shapes-recorder/recorder-b test-tool/test-tool; do echo "$apk" >"$T/root/build/$apk.apk"; done
javac --release 17 -XDsuppressNotes -d "$T/classes" $(find "$ROOT/lab/shapes-app/src" "$ROOT/lab/shapes-app/test" -name '*.java' \
    ! -name ShapesLabActivity.java ! -name ShapesLabService.java) || exit 1

# What the SDK says of its emulator and its images (night.py, `phones`).
echo "Pkg.Revision=1.2.3" >"$T/sdk/emulator/source.properties"
for api in 30 31 34 36; do
    mkdir -p "$T/sdk/system-images/android-$api/google_apis/x86_64"
    echo "Pkg.Revision=7" >"$T/sdk/system-images/android-$api/google_apis/x86_64/source.properties"
    echo "ro.system.build.fingerprint=stand/in/$api" >"$T/sdk/system-images/android-$api/google_apis/x86_64/build.prop"
done
cat >"$T/sdk/cmdline-tools/latest/bin/avdmanager" <<'E2'
#!/usr/bin/env bash
mkdir -p "$ANDROID_AVD_HOME/$4.avd"; printf 'hw.ramSize=1\nhw.cpu.ncore=1\n' >"$ANDROID_AVD_HOME/$4.avd/config.ini"; S=$SHAPES_FAKE_SDK; port=$(cut -d- -f5 <<<"$4"); [ ! -d "$S/$port" ] || S=$S/$port; echo "$4" >"$S/avd"
E2
# The emulator: a capture of the loopback, written as it comes.
cat >"$T/sdk/emulator/emulator" <<E2
#!/usr/bin/env python3
import os, signal, sys, time
sys.dont_write_bytecode = True
sys.path[:0] = ["$ROOT/lab/shapes-app", "$HERE", "$T"]
state = os.environ["SHAPES_FAKE_SDK"]
own = os.path.join(state, sys.argv[sys.argv.index("-port") + 1])
state = own if os.path.isdir(own) else state
path = sys.argv[sys.argv.index("-tcpdump") + 1]
if os.path.exists(state + "/ends-at-once"):
    sys.exit("the port is in use")
import chain
if os.path.exists(state + "/wireguard"):
    import wrapped
    shown = wrapped.frame
else:
    shown = lambda part: part
capture = chain.Capture()
over = []
signal.signal(signal.SIGTERM, lambda *_: over.append(1))
with open(state + "/pid", "w") as f:
    f.write(str(os.getpid()))
capture.start()
# What it shows of the network goes where it was asked, and as it was to plain.pcap, for a stand-in of the engine.
with open(path, "wb") as out, open(state + "/plain.pcap", "wb") as plain:
    while not over or os.path.exists(state + "/never-ends"):
        time.sleep(0.1)
        while capture.parts:
            part = capture.parts.pop(0)
            plain.write(part)
            out.write(shown(part))
        plain.flush()
        out.flush()
        if os.path.exists(state + "/dies"):
            os._exit(1)
os._exit(0)
E2
cat >"$T/sdk/platform-tools/adb" <<E2
#!/usr/bin/env bash
S=\$SHAPES_FAKE_SDK
[ "\$1" != devices ] || { echo "List of devices attached"; [ ! -e "\$S/known" ] || printf 'emulator-5580\tdevice\n'; exit 0; }
# Several emulators at once: each has a folder of its own there, named by its port.
[ ! -d "\$S/\${2#emulator-}" ] || S=\$S/\${2#emulator-}
shift 2; echo "\$*" >>"\$S/adb.log"
once() { [ -e "\$S/\$1" ] && rm "\$S/\$1"; }
case "\$*" in
    "emu avd name") cat "\$S/other-name" 2>/dev/null || cat "\$S/avd"; echo OK ;;
    "emu kill") [ -e "\$S/never-ends" ] || kill "\$(cat "\$S/pid")"; echo "OK: killing emulator, bye bye" ;;
    "shell getprop sys.boot_completed") echo 1 ;;
    # As adb: a file that is not there goes nowhere. Android has an app from then on.
    "install"*) ! once install-fails || { echo "adb: device offline" >&2; exit 1; }
        apk=\${@: -1}; [ -f "\$apk" ] || { echo "adb: failed to stat \$apk: No such file or directory" >&2; exit 1; }
        basename "\$apk" >>"\$S/installed" ;;
    "shell svc wifi disable") ! once svc-fails || { echo "Can't find service: wifi" >&2; exit 1; }; rm -f "\$S/wifi-on" ;;
    "shell dumpsys wifi") if [ -e "\$S/wifi-on" ]; then echo "Wi-Fi is enabled"; else echo "Wi-Fi is disabled"; fi ;;
    "shell dumpsys connectivity") echo "  NetworkAgentInfo{network{100} ni{[type: MOBILE[LTE], state: CONNECTED/CONNECTED]} lp{{InterfaceName: eth0 LinkAddresses: [ 10.0.2.15/24 ]}}}"
        [ ! -e "\$S/vpn" ] || echo "  NetworkAgentInfo{network{101} ni{VPN CONNECTED extra: } lp{{InterfaceName: tun0 }} nc{[ Transports: CELLULAR|VPN OwnerUid: 10235 AdminUids: [10235]]}}" ;;
    "shell wm size") echo "Physical size: 1080x2400" ;;
    "shell dumpsys power") if [ -e "\$S/asleep" ]; then echo "  mWakefulness=Asleep"; else echo "  mWakefulness=Awake"; fi ;;
    "shell input keyevent KEYCODE_SLEEP") touch "\$S/asleep" ;;
    "shell input keyevent KEYCODE_WAKEUP") rm -f "\$S/asleep" ;;
    # Whatever a runner asks beyond the smoke run's words, the test's own stand-in answers.
    "shell am start -n org.visadahyu.datapavan"* | "shell am start-foreground-service"* | "shell am wait"* | "shell pm"* | "shell appops"* | "shell su"* | "shell date"* | \\
        "shell cat"* | "shell dumpsys activity"* | "shell dumpsys deviceidle"* | "shell run-as"* | "exec-out"* | "logcat"* | "shell cmd sensor_privacy"* | "shell am force-stop"*)
        [ ! -e $T/more.py ] || exec python3 -I -B $T/more.py "\$S" "\$@" ;;
    # The two programs of the microphone's study, and what is done at the screen for them.
    "shell am start "*" se.lublin.mumla/"* | "shell am start "*" net.minetest.minetest/"* | "shell uiautomator"* | "shell input tap"* | \\
        "shell input keyevent KEYCODE_F" | "shell rm -f /data/local/tmp/"*)
        exec python3 -I -B $T/more.py "\$S" "\$@" ;;
    "shell am start"*)
        ! once start-fails || { echo "adb: device offline" >&2; exit 1; }
        args=("\$@"); name=\${args[10]}
        [ "\$name" != "\$(cat "\$S/wifi-returns-in" 2>/dev/null)" ] || touch "\$S/wifi-on"
        [ "\$name" != "\$(cat "\$S/never-begins" 2>/dev/null)" ] || exit 0
        # The phone gives a recording silence where the app in front records too: situation 10's B. Another word where a case asks for it.
        records=; case "\$*" in *" --ez records true"*) records=sound ;; esac
        # On a real one (Android 14, 2026-12-24) B, begun a moment before A, had sound until A was there: for so many ms where a case says so.
        [[ -z "\$records" || "\$name" != c10-*.B ]] || records=silenced:\$(cat "\$S/alone-ms" 2>/dev/null || echo 0)
        [ -z "\$records" ] || [ "\$name" != "\$(cat "\$S/silences" 2>/dev/null)" ] || records=silenced
        # Android gives the recording no recorder, once (Android 11, 2026-12-24).
        [ -z "\$records" ] || [ "\$name" != "\$(cat "\$S/unopened" 2>/dev/null)" ] || { records=unopened; rm "\$S/unopened"; }
        echo "\${args[4]%%/*}" >"\$S/front"
        setsid java -Dapp="\$S:\$(cat "\$S/front")" -cp $T/classes org.visadahyu.lab.shapesapp.ShapesLabHost "127.0.0.1:\${args[7]#*:}" "\$name" \$records \${records:+"\$S/mic-off"} >>"\$S/host.log" 2>&1 & ;;
esac
exit 0
E2
# This computer's sound server: no stream records but the one a case puts there.
printf '#!/usr/bin/env bash\n[ ! -e "$SHAPES_FAKE_SDK/no-sound-server" ] || exit 1\ncat "$SHAPES_FAKE_SDK/streams" 2>/dev/null || echo "[]"\n' >"$T/bin/pactl"; chmod +x "$T/bin/pactl"
chmod +x "$T/sdk/platform-tools/adb" "$T/sdk/emulator/emulator" "$T/sdk/cmdline-tools/latest/bin/avdmanager"

failed=0
bad() { echo "FAILED: $NAME: $*"; tail -15 "$T/out" | sed 's/^/    /'; failed=1; }
# Runs the runner on two sessions of 3 s in a namespace of its own, for 240 s at the most, with the flags of the case in the stand-ins' folder.
run() {
    ST=$T/state-$NAME; mkdir "$ST"; rm -rf "$T/root/build/$KIND"
    export HOME=$T  # what an emulator leaves in it is removed by its port, and must not be another's
    "$@"
    unshare --user --map-root-user --net bash -c "ip link set lo up; ${BEFORE:-:}; ANDROID_HOME=$T/sdk SHAPES_FAKE_SDK=$ST PATH=$T/bin:$PATH ${WITH:-} timeout -k 5 ${LIMIT:-240} bash $T/root/lab/shapes/$SCRIPT 34 3 ${PLAY-game-sync-30 telemetry}" >"$T/out" 2>&1
    CODE=$?
    # A sender or an emulator left by a run would hold nothing else: the namespace goes with its last process.
    [ ! -f "$ST/pid" ] || ! kill -0 "$(cat "$ST/pid")" 2>/dev/null || { [ -n "${KEPT:-}" ] || bad "its emulator still runs"; kill -9 "$(cat "$ST/pid")"; }
    # Nor the peer: it is the run's own to end.
    ! pgrep -f "^python3 -I $T/root/.*/peer.py" >/dev/null || { [ -n "${KEPT:-}" ] || bad "its peer still runs"; pkill -f "^python3 -I $T/root/.*/peer.py"; }
    RUN=$(echo "$T"/root/build/$KIND/api34-*)
}
put() { while [ $# -gt 0 ]; do echo "${1#*=}" >"$ST/${1%%=*}"; shift; done; }
code() { [ "$CODE" = "$1" ] || bad "exit $CODE, not $1"; }
says() { grep -qF -- "$1" "$T/out" || bad "does not say: $1"; }
labelled() { local got; got=$(cd "$RUN/sessions" 2>/dev/null && ls -d */session.json 2>/dev/null | tr '\n' ' '); [ "$got" = "$1" ] || bad "labelled: $got, not $1"; }
# Runs the cases named, or all: then side by side, in JOBS parts (4), each with stand-ins of its own.
cases() {
    if [ $# -eq 0 ]; then
        local k part status=0 parts=()
        set -- $(declare -F | sed -n 's/^declare -f case_//p')
        for k in $(seq "${JOBS:-4}"); do
            part=$(for n in $(seq "$k" "${JOBS:-4}" $#); do echo "${!n}"; done)
            [ -n "$part" ] || continue
            bash "$HERE/$(basename "$0")" $part & parts+=($!)
        done
        for k in "${parts[@]}"; do wait "$k" || status=1; done
        [ "$status" = 0 ] && echo "$SCRIPT's test passed, all $# cases"
        exit "$status"
    fi
    for NAME in "$@"; do
        "case_$NAME"
        echo "$NAME: done"
    done
    [ "$failed" = 0 ] || exit 1
    echo "$SCRIPT's test passed: $# cases"
}
