# SPDX-License-Identifier: Apache-2.0
# What the shapes lab's runs on an emulator share (lab/shapes/README.md): sourced by smoke.sh and record.sh, never run by itself.
# One emulator of the run's own, in a folder of the run's own; the sender; the peer; the sessions one after another; and an end
# that every way out comes to once, so that whatever was played is labelled.
#
# The script that sources it sets API, SECONDS_EACH, CLASSES and KIND (its folder under build/), then calls prepare, start_emulator,
# its own set-up and play_all, and exits. What it may write anew: before NAME, during NAME, after NAME and put_back NAME around a try at a session,
# steady_state and mend, before_stop, clean_up and run_peer; and it must write label_all, which returns whether the run is a pass. A session is started
# `REACH` away from the phone. HALT, once set to words, ends the run after the session it was set in.
#
# Every command to the device has a time limit. No command is sent to an emulator this run did not start: before each, its process
# must live and the device at its port must bear its name.
set -uo pipefail

R="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOL=$R/lab/shapes
SENDER=org.visadahyu.lab.shapesapp
P=${ADB_PORT:-5580} PEER=${PEER_PORT:-18850}
S=emulator-$P
REACH=10.0.2.2
# Only the tests set it (test-smoke.sh, test-record.sh): stand-ins for the SDK, which need no image, no memory and little patience.
FAKE=${SHAPES_FAKE_SDK:-}
# How long it waits: seconds for a boot, for the emulator to end, tries at a quiet network at the start and before a session, seconds for a
# session to begin, seconds before a second try.
BOOT=900 END=30 AT_FIRST=60 SETTLE=45 BEGIN=60 AGAIN=10
[ -z "$FAKE" ] || BOOT=8 END=3 AT_FIRST=6 SETTLE=6 BEGIN=5 AGAIN=1
EMU='' PP='' FINISHED='' HALT=''

usage() { awk 'NR > 2 && !/^#/ { exit } NR > 2 { sub(/^# ?/, ""); print }' "$0" >&2; exit 2; }
refuse() { echo "refused: $*" >&2; exit 1; }
note() { echo "$*" | tee -a "$W/run.txt"; }
alive() { [ -n "$EMU" ] && kill -0 "$EMU" 2>/dev/null; }
bare() { timeout -k 5 "${LIMIT:-90}" "$SDK/platform-tools/adb" -s "$S" "$@" </dev/null; }
# This run's own emulator is at the port: its process lives, and the device bears its AVD's name.
mine() { alive && [ "$(LIMIT=20 bare emu avd name 2>/dev/null | head -1 | tr -d '\r')" = "$AVD" ]; }
a() { mine && bare "$@"; }

before() { :; }
during() { :; }
after() { :; }
put_back() { :; }
mend() { :; }
before_stop() { :; }
clean_up() { :; }

# Refuses what the run could not finish or would take from another; then its folder, the sender and the plans. $@: more ports it needs.
prepare() {
    local free port
    # The machine's rule for the lab's emulators (ADR 0048, decision 7): 14 GB free beside this one's 4.
    free=$(awk '/^MemAvailable/ {print int($2 / 1048576)}' /proc/meminfo)
    [ -n "$FAKE" ] || [ "$free" -ge 18 ] || refuse "$free GB of memory free, 18 needed"
    [ -n "$FAKE" ] || [ -d "$SDK/system-images/android-$API/google_apis/x86_64" ] || refuse "no google_apis image of API $API is installed"
    for port in "$P" "$((P + 1))" "$PEER" "$((PEER + 1))" "$((PEER + 2))" "$((PEER + 3))" "$@"; do
        [ -z "$(ss -Hltun "sport = :$port")" ] || refuse "port $port is taken"
    done
    ! timeout 20 "$SDK/platform-tools/adb" devices </dev/null 2>/dev/null | grep -q "^$S[[:space:]]" || refuse "adb already knows a device $S"

    STAMP=$(date -u +%Y%m%dT%H%M%SZ)
    W=$R/build/$KIND/api$API-$STAMP AVD=$KIND-$API-$STAMP-$$
    mkdir -p "$R/build/$KIND" && mkdir "$W" && mkdir "$W/avd" "$W/sessions" || refuse "no folder $W"
    export ANDROID_AVD_HOME=$W/avd
    echo "== this run's folder: $W"

    # The sender, always built anew: one run at a time builds it, whichever its kind, and each keeps its own APK.
    (
        flock 9
        { [ -n "$FAKE" ] || "$R/lab/shapes-app/build.sh" >/dev/null; } && { [ -n "$FAKE" ] || cp "$R/build/shapes-app/shapes-app.apk" "$W/"; }
    ) 9>"$R/build/shapes-sender.lock" || refuse "the sender was not built"
    [ -n "$FAKE" ] || (cd "$W" && sha256sum shapes-app.apk | tee sender.sha256)
    git -C "$R" rev-parse HEAD >"$W/commit.txt" 2>/dev/null
    python3 -I "$TOOL/shapes.py" plans "$W/plans" "${CLASSES[@]}" --pool "${POOL:-trial}" --seconds "$SECONDS_EACH" --sessions "${SESSIONS:-1}" \
        --seed "${SEED:-1}" ${FAKE:+--kept} >"$W/sessions.txt" || refuse "no plans"
    PLANNED=$(wc -l <"$W/sessions.txt")
}

stop_emulator() {
    [ -n "$EMU" ] || return 0
    ! mine || LIMIT=20 bare emu kill >/dev/null 2>&1
    for _ in $(seq "$END"); do alive || break; sleep 1; done
    ! alive || { kill "$EMU" 2>/dev/null; sleep 2; }
    ! alive || { note "the emulator did not end by itself: killed"; kill -9 "$EMU" 2>/dev/null; sleep 1; }
    EMU=''
}

# Every end comes here once: the emulator is stopped, so that its capture is whole, and what was played is labelled.
finish() {
    local code=$?
    [ -z "$FINISHED" ] || exit "$code"
    FINISHED=yes
    trap - EXIT
    trap '' TERM INT HUP
    if mine; then
        before_stop
        bare logcat -d -v raw -s ShapesLab:I AndroidRuntime:E >"$W/app.txt" 2>/dev/null
        bare shell dumpsys wifi 2>/dev/null >"$W/wifi.txt"
    fi
    stop_emulator
    [ -z "$PP" ] || { kill "$PP" 2>/dev/null; sleep 1; kill -9 "$PP" 2>/dev/null; wait "$PP" 2>/dev/null; }
    clean_up
    [ -f "$W/capture.pcap" ] || note "no capture"
    if label_all; then note "== PASS"; else note "== NOT A PASS: read labels.txt, run.txt and app.txt there"; code=1; fi
    exit "$code"
}

# The folders of the sessions that have a label, a line each.
labelled() {
    local folder
    for folder in "$W"/sessions/*/; do [ ! -f "${folder}session.json" ] || echo "${folder%/}"; done
}
# Labels the session in the folder $1 by `shapes.py label` with the rest of the words, where its network was right at both ends.
label_one() {
    local folder=$1 name
    shift
    name=$(basename "$folder")
    if ! grep -qx "$name network ok ok" "$W/network.txt" 2>/dev/null; then
        echo "$name: not labelled: its network was not Wi-Fi off and mobile data up before and after it"
    else
        timeout -k 5 600 python3 -I "$TOOL/shapes.py" label "$folder" "$@" --condition "android=$API" 2>&1 || echo "$name: not labelled"
    fi
}

# From here on every way out is an end of the run. Boots the emulator in the run's folder.
start_emulator() {
    trap finish EXIT
    trap 'note "stopped by a signal"; exit 143' TERM INT HUP
    local booted='' latest=$((SECONDS + BOOT))
    echo no | "$SDK/cmdline-tools/latest/bin/avdmanager" create avd -n "$AVD" -k "system-images;android-$API;google_apis;x86_64" -d pixel_7 >/dev/null ||
        { note "no AVD was made"; exit 1; }
    sed -i 's/^hw.ramSize=.*/hw.ramSize=4096/; s/^hw.cpu.ncore=.*/hw.cpu.ncore=4/' "$ANDROID_AVD_HOME/$AVD.avd/config.ini"
    # In UTC, as lab/run.sh runs its own.
    TZ=UTC nice -n 10 ${CORES:+taskset -c "$CORES"} "$SDK/emulator/emulator" -avd "$AVD" -port "$P" -no-snapshot -wipe-data -timezone Etc/UTC -tcpdump "$W/capture.pcap" \
        -no-window -gpu swiftshader_indirect -no-boot-anim -no-audio -camera-back none -camera-front none >"$W/emulator.log" 2>&1 &
    EMU=$!
    while [ "$SECONDS" -lt "$latest" ]; do
        alive || { note "the emulator ended before it booted; see $W/emulator.log"; exit 1; }
        [ "$(a shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" != 1 ] || { booted=yes; break; }
        sleep 2
    done
    [ -n "$booted" ] || { note "the emulator did not boot, or the device at $S is not this run's"; exit 1; }
}

# Installs the APK $1, called $2, or ends the run.
install_app() {
    local try
    for try in 1 2 3; do
        ! LIMIT=300 a install --no-incremental -r "$1" >"$W/install.txt" 2>&1 || return 0
        [ "$try" -lt 3 ] || { note "$2 was not installed: $(tail -1 "$W/install.txt")"; exit 1; }
        sleep "$AGAIN"
    done
}
# A service in the foreground may be started only from what is visible: the screen stays on.
screen() {
    a shell svc power stayon true
    a shell input keyevent KEYCODE_WAKEUP
    a shell wm dismiss-keyguard
} >/dev/null 2>&1

# The capture sees the cellular network only, never Wi-Fi, which Android may turn on again after a boot: lab/run.sh's own test.
cellular_alone() {
    local wifi networks LIMIT=30
    wifi=$(a shell dumpsys wifi 2>/dev/null | tr -d '\r') && networks=$(a shell dumpsys connectivity 2>/dev/null | tr -d '\r') || return 1
    grep -q '^Wi-Fi is disabled' <<<"$wifi" && ! grep -qE 'NetworkAgentInfo\{.*WIFI.*CONNECTED' <<<"$networks" &&
        grep -qE 'NetworkAgentInfo\{.*(MOBILE|CELLULAR).*CONNECTED' <<<"$networks"
}
# What must hold before and after a session.
steady_state() { cellular_alone; }
# Three good readings in a row, within so many tries.
settle() {
    local good=0
    for _ in $(seq "$1"); do
        alive || return 1
        if steady_state; then
            good=$((good + 1))
            [ "$good" -lt 3 ] || return 0
        else
            good=0
            a shell svc wifi disable >/dev/null 2>&1
            a shell svc data enable >/dev/null 2>&1
            mend
        fi
        sleep 2
    done
    return 1
}

# Becomes the peer: started in the background, so that PP is its own process and a kill reaches it.
run_peer() { exec python3 -I "$TOOL/peer.py" --plans "$W/plans" --out "$W/sessions" --port "$PEER"; }
start_peer() {
    run_peer >>"$W/peer.log" 2>&1 &
    PP=$!
    for _ in $(seq 40); do
        ! tail -1 "$W/peer.log" | grep -q '^peer ready' || return 0
        kill -0 "$PP" 2>/dev/null || return 1
        sleep 0.5
    done
    return 1
}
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
# One session: started, begun within a minute, whole within its time and a minute.
play() {
    local lines
    kill -0 "$PP" 2>/dev/null || start_peer || return 1
    lines=$(wc -l <"$W/peer.log")
    screen
    a shell am start -n $SENDER/.ShapesLabActivity --es peer "$REACH:$PEER" --es session "$1" ${AWAKE:+--ez awake true} >>"$W/starts.txt" 2>&1 || return 1
    says "session begun: $1" "$lines" "$BEGIN" || return 1
    during "$1"
    says "session whole: $1" "$lines" $((SECONDS_EACH + 60))
}
# One try at a session, with what the script does around it, and what the network was at both ends.
try() {
    local after=ok
    before "$1" && play "$1" && after "$1" || { put_back "$1"; return 1; }
    put_back "$1"
    steady_state || { sleep 2; steady_state; } || after=changed
    echo "$1 network ok $after" >>"$W/network.txt"
}

play_all() {
    # Twice the time the sessions take, and half an hour: whatever is not played by then is not.
    local name unsettled=0 deadline=$((SECONDS + PLANNED * 2 * (SECONDS_EACH + ${AROUND:-30}) + 1800))
    while read -r name <&3; do
        [ -z "$HALT" ] || { note "$HALT; what is left is not played"; break; }
        alive || { note "the emulator ended; what is left is not played"; break; }
        [ "$SECONDS" -lt "$deadline" ] || { note "out of time; what is left is not played"; break; }
        if ! steady_state && ! settle "$SETTLE"; then
            note "$name: not played: no network to capture"
            unsettled=$((unsettled + 1))
            [ "$unsettled" -lt 3 ] || { note "three sessions without a network: what is left is not played"; break; }
            continue
        fi
        unsettled=0
        if try "$name"; then
            note "$name: played; $(a shell dumpsys power 2>/dev/null | tr -d '\r' | grep -m1 -o 'mWakefulness=[A-Za-z]*')"
        elif [ -z "$HALT" ]; then
            note "$name: did not come whole; once more"
            a shell am force-stop $SENDER >/dev/null 2>&1
            sleep "$AGAIN"
            if alive && settle "$SETTLE" && try "$name"; then
                note "$name: played the second time"
            else
                note "$name: not whole$(alive || echo ': the emulator ended')"
                a shell am force-stop $SENDER >/dev/null 2>&1
            fi
        fi
    done 3<"$W/sessions.txt"
    [ -z "$HALT" ] || grep -qF "$HALT" "$W/run.txt" || note "$HALT"
}
