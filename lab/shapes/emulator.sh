# SPDX-License-Identifier: Apache-2.0
# What the shapes lab's runs on an emulator share (lab/shapes/README.md): sourced by smoke.sh and record.sh, never run by itself.
# One emulator of the run's own, in a folder of the run's own; the sender; the peer; the sessions one after another; and an end
# that every way out comes to once, so that whatever was played is labelled.
#
# The script that sources it sets API, SECONDS_EACH, CLASSES and KIND (its folder under build/), then calls prepare, start_emulator,
# its own set-up and play_all, and exits. What it may write anew: before NAME, during NAME, after NAME and put_back NAME around a try at a session,
# steady_state and mend, before_stop, clean_up and run_peer; and it must write label_all, which returns whether the run is a pass. A session is started
# `REACH` away from the phone. HALT, once set to words, ends the run after the session it was set in; WHY is why a try failed. For the session being
# played LASTS, LINK, SCREEN and AWAKE are its own: its seconds, its link's level, "off" for a screen turned off, and a wake lock.
#
# The tools run from a copy in the run's folder, so that an edit of the worktree at night changes no session of it; `made.txt` there names the copy
# and the builds. Free disk is asked for before the run and before each session: FLOOR_GB (50, the machine's rule) must stay free. At the end the
# emulator's disk is removed, and the capture too once every session was compared with it. STOP_FILE: a file that ends the run after the session it is made in;
# EMULATOR_ARGS: more words for the emulator. UNTIL: no session is begun that would end after this second since 1970. NIGHT_LOG: a file that gets a line a session.
#
# Every command to the device has a time limit. No command is sent to an emulator this run did not start: before each, its process
# must live and the device at its port must bear its name.
set -uo pipefail

R="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOL=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
SENDER=org.visadahyu.lab.shapesapp
RUNS=${SHAPES_RUNS:-} FROZEN=${SHAPES_FROZEN:-}
P=${ADB_PORT:-5580} PEER=${PEER_PORT:-18850}
S=emulator-$P
REACH=10.0.2.2
# Only the tests set it (test-smoke.sh, test-record.sh): stand-ins for the SDK, which need no image, no memory and little patience.
FAKE=${SHAPES_FAKE_SDK:-}
# How long it waits: seconds for a boot, for the emulator to end, tries at a quiet network at the start and before a session, seconds for a
# session to begin, seconds before a second try, seconds that the network, or adb, may be away before the run ends.
BOOT=900 END=30 AT_FIRST=60 SETTLE=45 BEGIN=60 AGAIN=10 OUTAGE=1800
[ -z "$FAKE" ] || BOOT=8 END=3 AT_FIRST=6 SETTLE=6 BEGIN=5 AGAIN=1 OUTAGE=${SHAPES_FAKE_OUTAGE:-20}
EMU='' PP='' FINISHED='' HALT='' WHY='' WHOLE=0
FLOOR=${FLOOR_GB:-50}
# GB for the emulator's disk and the capture of a run, more than either took so far.
TAKES=8

usage() { awk 'NR > 2 && !/^#/ { exit } NR > 2 { sub(/^# ?/, ""); print }' "$0" >&2; exit 2; }
# A folder that a refused start has just made holds nothing yet.
refuse() { echo "refused: $*" >&2; [ -z "${W:-}" ] || [ -f "$W/how" ] || rm -rf "$W"; exit 1; }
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
# Whether the session $1 is no longer to be played; says why.
skip() { return 1; }
before_stop() { :; }
clean_up() { :; }
# What a study of another kind does its own way (study.sh): the app that sends, the plans, and a word in the ledger.
take_sender() {
    # The sender, a set's own (night.py), or built anew: one run at a time builds it, whichever its kind, and each keeps its own APK.
    if [ -n "$FROZEN" ]; then cp "$FROZEN/shapes-app.apk" "$W/" || refuse "no sender in $FROZEN"; else (
        flock 9
        { [ -n "$FAKE" ] || "$R/lab/shapes-app/build.sh" >/dev/null; } && cp "$R/build/shapes-app/shapes-app.apk" "$W/"
    ) 9>"$R/build/shapes-sender.lock" || refuse "the sender was not built"; fi
    echo "sender=$(sha256sum "$W/shapes-app.apk" | cut -c1-16)" >"$W/made.txt"
}
make_plans() {
    if [ -n "${ROWS:-}" ]; then
        python3 -I "$TOOL/shapes.py" plans "$W/plans" --list "$ROWS" --pool "$POOL" ${FAKE:+--kept} >"$W/sessions.txt" || refuse "no plans"
    else
        python3 -I "$TOOL/shapes.py" plans "$W/plans" "${CLASSES[@]}" --pool "${POOL:-trial}" --seconds "$SECONDS_EACH" --sessions "${SESSIONS:-1}" \
            --seed "${SEED:-1}" ${OVER:+--over "$OVER"} ${FAKE:+--kept} >"$W/names.txt" || refuse "no plans"
        sed "s/$/\t$SECONDS_EACH\t${LINK:--}\t${SCREEN:-on}\t${AWAKE:+yes}/; s/\t$/\t-/" "$W/names.txt" >"$W/sessions.txt" && rm "$W/names.txt"
    fi
}
tell() { python3 -I "$TOOL/shapes.py" failed "$W/sessions" "$W/plans/$1.plan" "$2"; }
# The packages that Android's own log is asked about when a try failed.
OURS='org[.]visadahyu[.]'
# The emulator's own sound: none, neither in nor out.
SOUND=(-no-audio)

free_disk() { if [ -n "$FAKE" ]; then cat "$FAKE/free" 2>/dev/null || echo 1000; else df --output=avail -BG "$1" | tail -1 | tr -dc 0-9; fi; }
# This process, so that nobody takes its number for it later: its own and when it began.
who() { [ -r "/proc/$1/stat" ] && echo "$1 $(sed 's/.*) //' "/proc/$1/stat" | cut -d' ' -f20)"; }
runs_still() { [ -f "$1/owner" ] && [ "$(cat "$1/owner")" = "$(who "$(cut -d' ' -f1 "$1/owner")")" ]; }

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
    RUNS=${RUNS:-$R/build/$KIND}
    mkdir -p "$RUNS" || refuse "no folder $RUNS"
    free=$(free_disk "$RUNS")
    [ "${free:-0}" -ge $((FLOOR + TAKES)) ] || refuse "$free GB of disk free: $FLOOR must stay free, and a run takes up to $TAKES"

    # The port is in the name: two runs may begin in one second.
    STAMP=$(date -u +%Y%m%dT%H%M%SZ)
    W=$RUNS/api$API-$STAMP-$P AVD=$KIND-$API-$STAMP-$P-$$
    mkdir "$W" && mkdir "$W/avd" "$W/sessions" || refuse "no folder $W"
    who $$ >"$W/owner"
    export ANDROID_AVD_HOME=$W/avd
    echo "== this run's folder: $W"
    mkdir "$W/tools" && (cd "$TOOL" && cp -r ./*.py ./*.sh programs.tsv speech "$W/tools/") && rm -rf "$W"/tools/test* "$W"/tools/standins* "$W/tools/speech/__pycache__" &&
        mkdir "$W/sensor-log" && cp "$TOOL/../sensor-log/check.py" "$TOOL/../sensor-log/check_ops.py" "$W/sensor-log/" || refuse "no copy of the tools"
    TOOL=$W/tools
    take_sender
    if [ -n "$FROZEN" ]; then cp "$FROZEN/commit.txt" "$W/"; else git -C "$R" rev-parse HEAD >"$W/commit.txt" 2>/dev/null; fi
    echo "tools=$(python3 -I "$TOOL/shapes.py" digest)" >>"$W/made.txt"
    make_plans
    PLANNED=$(wc -l <"$W/sessions.txt")
    [ "$PLANNED" -gt 0 ] || refuse "no sessions"
    # What a run that broke off is finished by (record.sh --finish).
    printf '%s\n' "KIND=$KIND" "API=$API" "P=$P" "PEER=$PEER" "AVD=$AVD" "STAMP=$STAMP" >"$W/how"
}
# A line of $W/how.
how() { sed -n "s/^$1=//p" "$W/how" | tail -1; }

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
        bare logcat -d -v epoch -s ShapesLab:I DatapavanTestTool:I AndroidRuntime:E >"$W/app.txt" 2>/dev/null
        bare shell dumpsys wifi 2>/dev/null >"$W/wifi.txt"
    fi
    stop_emulator
    [ -z "$PP" ] || { kill "$PP" 2>/dev/null; sleep 1; kill -9 "$PP" 2>/dev/null; wait "$PP" 2>/dev/null; }
    clean_up
    conclude || code=1
    exit "$code"
}
# The labels, and what need not stay: the emulator's disk, and the capture where no session is left to be looked at in it.
conclude() {
    local passed=yes
    [ -f "$W/capture.pcap" ] || note "no capture"
    label_all || passed=''
    rm -rf "$W/avd" "$HOME/.android/modem-nv-ram-$P"
    if [ -f "$W/capture.pcap" ] && no_need_of_capture; then rm -f "$W/capture.pcap"; else [ ! -f "$W/capture.pcap" ] || note "the capture stays: $W/capture.pcap"; fi
    rm -f "$W/owner"
    date -u +%FT%TZ >"$W/ended"
    if [ -n "$passed" ]; then note "== PASS"; else note "== NOT A PASS: read labels.txt, run.txt and app.txt there"; return 1; fi
}
no_need_of_capture() { [ "$WHOLE" -eq "$PLANNED" ]; }
# The sessions planned that have no line in the ledger get one; WHOLE is how many are whole.
close_ledger() { WHOLE=$(python3 -I "$TOOL/shapes.py" close "$W/sessions" "$W/plans" "${HALT:-the run ended before it}"); }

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
        tell "$name" "not labelled: its network, or the run, was not the same after it"
        echo "$name: not labelled: its network was not Wi-Fi off and mobile data up before and after it"
    else
        timeout -k 5 600 python3 -I "$TOOL/shapes.py" label "$folder" "$@" --condition "android=$API" $(sed 's/^/--by /' "$W/made.txt") 2>&1 || echo "$name: not labelled"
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
    local words=(-avd "$AVD" -port "$P" -no-snapshot -wipe-data -timezone Etc/UTC -tcpdump "$W/capture.pcap" -no-window -gpu swiftshader_indirect -no-boot-anim -no-metrics "${SOUND[@]}"
        -camera-back none -camera-front none ${EMULATOR_ARGS:-})
    # The one word that lets an emulator hear the room: never, whatever put it there.
    [[ "${words[*]}" != *host-audio* ]] || { note "refused: a word that lets the emulator hear this computer's microphone"; exit 1; }
    # In UTC, as lab/run.sh runs its own.
    TZ=UTC nice -n 10 ${CORES:+taskset -c "$CORES"} "$SDK/emulator/emulator" "${words[@]}" >"$W/emulator.log" 2>&1 &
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
# Whether a line $1 comes in the peer's log after its first $2 lines within $3 seconds; 2 where the peer said that this session, or another app's part of it,
# failed, and SAID has its words. What it says late of an earlier one is not this one's: for that alone, three tries of the trial of 2026-12-24 were given up.
SAID=''
says() {
    local name=${1#session *: }
    SAID=''
    name=${name%.[A-Z]}
    for _ in $(seq "$3"); do
        ! tail -n "+$(($2 + 1))" "$W/peer.log" | grep -qxF "$1" || return 0
        SAID=$(tail -n "+$(($2 + 1))" "$W/peer.log" | sed -nE "/^session failed: ${name//./\\.}(\.[A-Z])?: /{s/^session failed: //p;q}")
        [ -z "$SAID" ] || return 2
        alive || return 1
        sleep 1
    done
    return 1
}
# One session: started, begun within a minute, whole within its time and a minute.
play() {
    local lines
    WHY="not played: it did not begin"
    kill -0 "$PP" 2>/dev/null || start_peer || return 1
    lines=$(wc -l <"$W/peer.log")
    screen
    a shell am start -n $SENDER/.ShapesLabActivity --es peer "$REACH:$PEER" --es session "$1" ${AWAKE:+--ez awake true} ${SCREEN:+--ei wait 8} >>"$W/starts.txt" 2>&1 || return 1
    [ -z "$SCREEN" ] || a shell input keyevent KEYCODE_SLEEP
    says "session begun: $1" "$lines" "$BEGIN" || return 1
    WHY="not kept: it did not come whole"
    during "$1"
    says "session whole: $1" "$lines" $((LASTS + 60)) || { WHY+=${SAID:+": $SAID"}; return 1; }
}
# Whether the session $1, whose try just failed, is tried again in this run.
once_more() { :; }
# What Android's own log says of the lab's apps in the try at the session $1, since the phone's second $2: started, brought to the front, refused, killed, died,
# crashed; and what they said themselves, the test tool each address that it was asked for. Its last 400 lines, in seconds since 1970 as the peer's log is.
# An app that is gone, or never came, leaves nothing else to know why by: the trial of 2026-12-24 kept its apps' own words alone, without a time.
keep_log() {
    mkdir -p "$W/logs"
    a logcat -d -b main,system,crash,events -v epoch ${2:+-T "$2.000"} 2>/dev/null | tr -d '\r' | awk -v ours="$OURS" '
        { tag = $5; sub(/:$/, "", tag) }
        tag == "ShapesLab" || tag == "DatapavanTestTool" || tag == "AndroidRuntime" && $4 == "E" || $0 ~ ours && tag ~ /^((am|wm)_[a-z_]+|Activity(Task)?Manager|DEBUG|libc)$/' |
        cut -c1-400 | tail -n 400 >"$W/logs/$1-$(date -u +%H%M%S).txt"
}
# One try at a session, with what the script does around it, and what the network was at both ends. One that failed has a line in the
# ledger, and what it left is out of the way of the next: every try is told, whatever comes after it.
try() {
    local name=$1 good='' since
    since=$(a shell date +%s 2>/dev/null | tr -dc 0-9)
    WHY="not played: ${HALT:-the phone was not ready}"
    if before "$name" && play "$name" && after "$name"; then good=yes; fi
    # Before the runner ends anything itself.
    [ -n "$good" ] || keep_log "$name" "$since"
    put_back "$name"
    if [ -n "$good" ] && ! steady_state && { sleep 2; ! steady_state; }; then
        good='' WHY="not kept: its network was not the same after it"
        note "$name: its network was not Wi-Fi off and mobile data up after it"
    fi
    if [ -z "$good" ]; then
        tell "$name" "$WHY"
        mkdir -p "$W/broken"
        [ ! -d "$W/sessions/$name" ] || mv "$W/sessions/$name" "$W/broken/$name-$(date -u +%H%M%S)"
        return 1
    fi
    echo "$name network ok ok" >>"$W/network.txt"
}
# A line on the session for who watches the night.
line() { [ -z "${NIGHT_LOG:-}" ] || echo "$(date -u +%FT%TZ) $S $*" >>"$NIGHT_LOG"; }
# Whether the run ends before the session that LASTS so long; HALT says why.
enough() {
    [ -z "$HALT" ] || return 0
    if ! alive; then HALT="the emulator ended"
    elif [ -n "${STOP_FILE:-}" ] && [ -e "$STOP_FILE" ]; then HALT="stopped by the stop file"
    elif [ -n "${UNTIL:-}" ] && [ $(($(date +%s) + LASTS + 6)) -gt "$UNTIL" ]; then HALT="the time is up"
    elif [ "$SECONDS" -ge "$DEADLINE" ]; then HALT="out of time"
    elif [ "$(free_disk "$W")" -lt "$FLOOR" ]; then HALT="under $FLOOR GB of disk free"
    else return 1; fi
}
# Waits for the network, or for adb, as long as it may be away: a session is not lost to a pause of either.
reachable() {
    local since=$SECONDS
    steady_state && return 0
    until settle "$SETTLE"; do
        ! enough || return 1
        [ $((SECONDS - since)) -lt "$OUTAGE" ] || { HALT="no network to capture for $((OUTAGE / 60)) minutes"; return 1; }
    done
}

play_all() {
    # Twice the time the sessions take, and half an hour: whatever is not played by then is not.
    local name why
    DEADLINE=$((SECONDS + $(awk -F'\t' -v around="${AROUND:-30}" '{ s += 2 * ($2 + around) } END { print s }' "$W/sessions.txt") + 1800))
    while IFS=$'\t' read -r name LASTS LINK SCREEN AWAKE <&3; do
        [ "$LINK" != - ] || LINK=''
        [ "$SCREEN" = off ] || SCREEN=''
        [ "$AWAKE" != - ] || AWAKE=''
        if why=$(skip "$name"); then tell "$name" "not played: $why"; note "$name: not played: $why"; line "$name not played: $why"; continue; fi
        ! enough && reachable || { note "$HALT; what is left is not played"; line "$HALT"; break; }
        if try "$name"; then
            note "$name: played; $(a shell dumpsys power 2>/dev/null | tr -d '\r' | grep -m1 -o 'mWakefulness=[A-Za-z]*')"
            line "$name played"
        elif [ -z "$HALT" ] && ! once_more "$name"; then
            note "$name: $WHY; no more tries"
            line "$name failed: $WHY; no more tries"
        elif [ -z "$HALT" ]; then
            note "$name: did not come whole; once more"
            line "$name failed: $WHY"
            a shell am force-stop $SENDER >/dev/null 2>&1
            sleep "$AGAIN"
            if alive && reachable && try "$name"; then
                note "$name: played the second time"
                line "$name played the second time"
            else
                note "$name: not whole$(alive || echo ': the emulator ended')"
                line "$name failed again: $WHY"
                a shell am force-stop $SENDER >/dev/null 2>&1
            fi
        else
            line "$name failed: $WHY"
        fi
    done 3<"$W/sessions.txt"
    [ -z "$HALT" ] || grep -qF "$HALT" "$W/run.txt" || note "$HALT"
}
