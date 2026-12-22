#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The shapes lab's smoke run on one emulator of its own (lab/shapes/README.md): the sender plays one session of each class, and
# each is labelled from its log and the emulator's own capture, and scored. No VPN and nothing of Datapavan's runs: it tries
# the chain from the app to the table on Android, and measures no rule and no engine.
#
#   lab/shapes/smoke.sh API [SECONDS [CLASS...]]        by default 300 seconds of every class, about three hours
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
set -uo pipefail

usage() { awk 'NR > 2 && !/^#/ { exit } NR > 2 { sub(/^# ?/, ""); print }' "${BASH_SOURCE[0]}" >&2; exit 2; }
[[ ${1:-} =~ ^[0-9]+$ ]] && [[ ${2:-300} =~ ^[1-9][0-9]*$ ]] || usage
R="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
API=$1 SECONDS_EACH=${2:-300}; shift; [ $# -eq 0 ] || shift
CLASSES=("$@"); [ $# -gt 0 ] || CLASSES=(all)
P=${ADB_PORT:-5580} PEER=${PEER_PORT:-18850}
S=emulator-$P
TOOL=$R/lab/shapes
# Only lab/shapes/test-smoke.sh sets it: stand-ins for the SDK, which need no image, no memory and little patience.
FAKE=${SHAPES_FAKE_SDK:-}
# How long it waits: seconds for a boot, for the emulator to end, tries at a quiet network at the start and before a session, seconds for a
# session to begin, seconds before a second try.
BOOT=900 END=30 AT_FIRST=60 SETTLE=45 BEGIN=60 AGAIN=10
[ -z "$FAKE" ] || BOOT=8 END=3 AT_FIRST=6 SETTLE=6 BEGIN=5 AGAIN=1
refuse() { echo "refused: $*" >&2; exit 1; }

# The machine's rule for the lab's emulators (ADR 0048, decision 7): 14 GB free beside this one's 4.
free=$(awk '/^MemAvailable/ {print int($2 / 1048576)}' /proc/meminfo)
[ -n "$FAKE" ] || [ "$free" -ge 18 ] || refuse "$free GB of memory free, 18 needed"
[ -n "$FAKE" ] || [ -d "$SDK/system-images/android-$API/google_apis/x86_64" ] || refuse "no google_apis image of API $API is installed"
for port in "$P" "$((P + 1))" "$PEER" "$((PEER + 1))" "$((PEER + 2))" "$((PEER + 3))"; do
    [ -z "$(ss -Hltun "sport = :$port")" ] || refuse "port $port is taken"
done
! timeout 20 "$SDK/platform-tools/adb" devices </dev/null 2>/dev/null | grep -q "^$S[[:space:]]" || refuse "adb already knows a device $S"

STAMP=$(date -u +%Y%m%dT%H%M%SZ)
W=$R/build/shapes-smoke/api$API-$STAMP AVD=shapes-smoke-$API-$STAMP-$$
mkdir -p "$R/build/shapes-smoke" && mkdir "$W" && mkdir "$W/avd" "$W/sessions" || refuse "no folder $W"
export ANDROID_AVD_HOME=$W/avd
echo "== this run's folder: $W"

# The sender, always built anew, and the speech tables: one run at a time makes them, and each keeps its own APK.
(
    flock 9
    { [ -n "$FAKE" ] || "$R/lab/shapes-app/build.sh" >/dev/null; } && { [ -n "$FAKE" ] || cp "$R/build/shapes-app/shapes-app.apk" "$W/"; } || exit 1
    [ -f "$R/build/shapes-speech/whole" ] || {
        rm -rf "$R/build/shapes-speech"
        python3 -I "$TOOL/speech/speech.py" make "$R/build/shapes-speech" >/dev/null && touch "$R/build/shapes-speech/whole"
    }
) 9>"$R/build/shapes-smoke/lock" || refuse "the sender or the speech tables were not made"
[ -n "$FAKE" ] || (cd "$W" && sha256sum shapes-app.apk | tee sender.sha256)
git -C "$R" rev-parse HEAD >"$W/commit.txt" 2>/dev/null
python3 -I "$TOOL/shapes.py" plans "$W/plans" "${CLASSES[@]}" --seconds "$SECONDS_EACH" --speech "$R/build/shapes-speech" >"$W/sessions.txt" || refuse "no plans"
PLANNED=$(wc -l <"$W/sessions.txt")

EMU='' PP='' FINISHED=''
note() { echo "$*" | tee -a "$W/run.txt"; }
alive() { [ -n "$EMU" ] && kill -0 "$EMU" 2>/dev/null; }
bare() { timeout -k 5 "${LIMIT:-90}" "$SDK/platform-tools/adb" -s "$S" "$@" </dev/null; }
# This run's own emulator is at the port: its process lives, and the device bears its AVD's name.
mine() { alive && [ "$(LIMIT=20 bare emu avd name 2>/dev/null | head -1 | tr -d '\r')" = "$AVD" ]; }
a() { mine && bare "$@"; }

stop_emulator() {
    [ -n "$EMU" ] || return 0
    ! mine || LIMIT=20 bare emu kill >/dev/null 2>&1
    for _ in $(seq "$END"); do alive || break; sleep 1; done
    ! alive || { kill "$EMU" 2>/dev/null; sleep 2; }
    ! alive || { note "the emulator did not end by itself: killed"; kill -9 "$EMU" 2>/dev/null; sleep 1; }
    EMU=''
}

label_all() {
    local folder name
    [ -f "$W/capture.pcap" ] || note "no capture: nothing can be labelled"
    for folder in "$W"/sessions/*/; do
        [ -d "$folder" ] || continue
        name=$(basename "$folder")
        if ! grep -qx "$name network ok ok" "$W/network.txt" 2>/dev/null; then
            echo "$name: not labelled: its network was not Wi-Fi off and mobile data up before and after it"
        else
            timeout -k 5 600 python3 -I "$TOOL/shapes.py" label "${folder%/}" --capture "$W/capture.pcap" --port "$PEER" --condition "android=$API" 2>&1 ||
                echo "$name: not labelled"
        fi
    done | tee "$W/labels.txt"
    local labelled=() whole
    for folder in "$W"/sessions/*/; do [ ! -f "${folder}session.json" ] || labelled+=("${folder%/}"); done
    whole=$(grep -c ': whole$' "$W/labels.txt")
    [ "${#labelled[@]}" -eq 0 ] || timeout -k 5 1800 python3 -I "$TOOL/shapes.py" score "${labelled[@]}" >"$W/table.tsv" || note "no table"
    note "== ${#labelled[@]} of $PLANNED sessions fit their capture, $whole of them whole; $W"
    if [ "$whole" -eq "$PLANNED" ]; then note "== PASS"; return 0; fi
    note "== NOT A PASS: read labels.txt, run.txt and app.txt there"
    return 1
}

# Every end comes here once: the emulator is stopped, so that its capture is whole, and what was played is labelled.
finish() {
    local code=$?
    [ -z "$FINISHED" ] || exit "$code"
    FINISHED=yes
    trap - EXIT
    trap '' TERM INT HUP
    if mine; then
        bare logcat -d -v raw -s ShapesLab:I AndroidRuntime:E >"$W/app.txt" 2>/dev/null
        bare shell dumpsys wifi 2>/dev/null >"$W/wifi.txt"
    fi
    stop_emulator
    [ -z "$PP" ] || { kill "$PP" 2>/dev/null; sleep 1; kill -9 "$PP" 2>/dev/null; wait "$PP" 2>/dev/null; }
    label_all || code=1
    exit "$code"
}
trap finish EXIT
trap 'note "stopped by a signal"; exit 143' TERM INT HUP

echo no | "$SDK/cmdline-tools/latest/bin/avdmanager" create avd -n "$AVD" -k "system-images;android-$API;google_apis;x86_64" -d pixel_7 >/dev/null ||
    { note "no AVD was made"; exit 1; }
sed -i 's/^hw.ramSize=.*/hw.ramSize=4096/; s/^hw.cpu.ncore=.*/hw.cpu.ncore=4/' "$ANDROID_AVD_HOME/$AVD.avd/config.ini"
# In UTC, as lab/run.sh runs its own.
TZ=UTC nice -n 10 ${CORES:+taskset -c "$CORES"} "$SDK/emulator/emulator" -avd "$AVD" -port "$P" -no-snapshot -wipe-data -timezone Etc/UTC -tcpdump "$W/capture.pcap" \
    -no-window -gpu swiftshader_indirect -no-boot-anim -no-audio -camera-back none -camera-front none >"$W/emulator.log" 2>&1 &
EMU=$!
booted='' LATEST=$((SECONDS + BOOT))
while [ "$SECONDS" -lt "$LATEST" ]; do
    alive || { note "the emulator ended before it booted; see $W/emulator.log"; exit 1; }
    [ "$(a shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" != 1 ] || { booted=yes; break; }
    sleep 2
done
[ -n "$booted" ] || { note "the emulator did not boot, or the device at $S is not this run's"; exit 1; }

for try in 1 2 3; do
    ! LIMIT=300 a install --no-incremental -r "$W/shapes-app.apk" >"$W/install.txt" 2>&1 || break
    [ "$try" -lt 3 ] || { note "the sender was not installed: $(tail -1 "$W/install.txt")"; exit 1; }
    sleep 10
done
# A service in the foreground may be started only from what is visible: the screen stays on.
screen() {
    a shell svc power stayon true
    a shell input keyevent KEYCODE_WAKEUP
    a shell wm dismiss-keyguard
} >/dev/null 2>&1
screen

# The capture sees the cellular network only, never Wi-Fi, which Android may turn on again after a boot: lab/run.sh's own test.
cellular_alone() {
    local wifi networks LIMIT=30
    wifi=$(a shell dumpsys wifi 2>/dev/null | tr -d '\r') && networks=$(a shell dumpsys connectivity 2>/dev/null | tr -d '\r') || return 1
    grep -q '^Wi-Fi is disabled' <<<"$wifi" && ! grep -qE 'NetworkAgentInfo\{.*WIFI.*CONNECTED' <<<"$networks" &&
        grep -qE 'NetworkAgentInfo\{.*(MOBILE|CELLULAR).*CONNECTED' <<<"$networks"
}
# Three good readings in a row, within so many tries.
settle() {
    local good=0
    for _ in $(seq "$1"); do
        alive || return 1
        if cellular_alone; then
            good=$((good + 1))
            [ "$good" -lt 3 ] || return 0
        else
            good=0
            a shell svc wifi disable >/dev/null 2>&1
            a shell svc data enable >/dev/null 2>&1
        fi
        sleep 2
    done
    return 1
}
settle "$AT_FIRST" || { note "Wi-Fi did not stay off, or mobile data did not come up: a capture would miss the sessions"; exit 1; }

start_peer() {
    python3 -I "$TOOL/peer.py" --plans "$W/plans" --out "$W/sessions" --port "$PEER" >>"$W/peer.log" 2>&1 &
    PP=$!
    for _ in $(seq 40); do
        ! tail -1 "$W/peer.log" | grep -q '^peer ready' || return 0
        kill -0 "$PP" 2>/dev/null || return 1
        sleep 0.5
    done
    return 1
}
start_peer || { note "the peer did not start; see $W/peer.log"; exit 1; }

# Whether a line $1 comes in the peer's log after its first $2 lines within $3 seconds; 2 where the peer said the session failed.
says() {
    for _ in $(seq "$3"); do
        ! tail -n "+$(($2 + 1))" "$W/peer.log" | grep -qxF "$1" || return 0
        ! tail -n "+$(($2 + 1))" "$W/peer.log" | grep -q '^session failed' || return 2
        alive || return 1
        sleep 1
    done
    return 1
}
# One try at a session: started, begun within a minute, whole within its time and a minute.
play() {
    local lines
    kill -0 "$PP" 2>/dev/null || start_peer || return 1
    lines=$(wc -l <"$W/peer.log")
    screen
    a shell am start -n org.visadahyu.lab.shapesapp/.ShapesLabActivity --es peer "10.0.2.2:$PEER" --es session "$1" ${AWAKE:+--ez awake true} >>"$W/starts.txt" 2>&1 || return 1
    says "session begun: $1" "$lines" "$BEGIN" || return 1
    says "session whole: $1" "$lines" $((SECONDS_EACH + 60))
}

# Twice the time the sessions take, and half an hour: whatever is not played by then is not.
DEADLINE=$((SECONDS + PLANNED * 2 * (SECONDS_EACH + 30) + 1800))
unsettled=0
while read -r name <&3; do
    alive || { note "the emulator ended; what is left is not played"; break; }
    [ "$SECONDS" -lt "$DEADLINE" ] || { note "out of time; what is left is not played"; break; }
    if ! cellular_alone && ! settle "$SETTLE"; then
        note "$name: not played: no network to capture"
        unsettled=$((unsettled + 1))
        [ "$unsettled" -lt 3 ] || { note "three sessions without a network: what is left is not played"; break; }
        continue
    fi
    unsettled=0
    if play "$name"; then
        cellular_alone || sleep 2
        cellular_alone && after=ok || after=changed
        echo "$name network ok $after" >>"$W/network.txt"
        note "$name: played; $(a shell dumpsys power 2>/dev/null | tr -d '\r' | grep -m1 -o 'mWakefulness=[A-Za-z]*')"
    else
        note "$name: did not come whole; once more"
        a shell am force-stop org.visadahyu.lab.shapesapp >/dev/null 2>&1
        sleep "$AGAIN"
        if alive && settle "$SETTLE" && play "$name"; then
            cellular_alone && after=ok || after=changed
            echo "$name network ok $after" >>"$W/network.txt"
            note "$name: played the second time"
        else
            note "$name: not whole$(alive || echo ': the emulator ended')"
            a shell am force-stop org.visadahyu.lab.shapesapp >/dev/null 2>&1
        fi
    fi
done 3<"$W/sessions.txt"
exit 0
