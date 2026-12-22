#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The shapes lab's smoke run on one emulator of its own (lab/shapes/README.md): the sender plays one session of each class, and
# each is labelled from its log and the emulator's own capture, and scored. No VPN and nothing of Datapavan's runs: it tries
# the chain from the app to the table on Android, and measures no rule and no engine.
#
#   lab/shapes/smoke.sh API [SECONDS [CLASS...]]        by default 300 seconds of every class, about two and a half hours
#
# API: of an installed google_apis x86_64 image. The emulator is made anew, with 4 GB, under build/shapes-smoke/apiAPI, and
# stopped at the end; an earlier run there is refused. ADB_PORT (5580) and PEER_PORT (18850, and the three after it) move its
# ports, for two at once; CORES, as "0-5", keeps the emulator to those CPUs; AWAKE=1 has the sender hold a wake lock.
set -euo pipefail

[[ ${1:-} =~ ^[0-9]+$ ]] || { sed -n '3,11p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2; exit 2; }
R="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
API=$1 SECONDS_EACH=${2:-300}; shift; [ $# -eq 0 ] || shift
CLASSES=("$@"); [ $# -gt 0 ] || CLASSES=(all)
P=${ADB_PORT:-5580} PEER=${PEER_PORT:-18850}
S=emulator-$P
# The machine's rule for the lab's emulators (ADR 0048, decision 7): 14 GB free beside this one's 4.
free=$(awk '/^MemAvailable/ {print int($2 / 1048576)}' /proc/meminfo)
[ "$free" -ge 18 ] || { echo "$free GB of memory free, 18 needed" >&2; exit 1; }
W=$R/build/shapes-smoke/api$API; AVD=shapes-smoke-$API
[ ! -e "$W" ] || { echo "$W holds an earlier run" >&2; exit 1; }
[ -d "$SDK/system-images/android-$API/google_apis/x86_64" ] || [ -n "${SHAPES_FAKE_SDK:-}" ] || { echo "no google_apis image of API $API is installed" >&2; exit 1; }
mkdir -p "$W/avd"; export ANDROID_AVD_HOME=$W/avd
[ -f "$R/build/shapes-app/shapes-app.apk" ] || "$R/lab/shapes-app/build.sh"
[ -d "$R/build/shapes-speech" ] || python3 -I "$R/lab/shapes/speech/speech.py" make "$R/build/shapes-speech" >/dev/null
python3 -I "$R/lab/shapes/shapes.py" plans "$W/plans" "${CLASSES[@]}" --seconds "$SECONDS_EACH" --speech "$R/build/shapes-speech" >"$W/sessions.txt"

EMU='' PP=''
cleanup() {
    [ -z "$PP" ] || kill "$PP" 2>/dev/null || true
    [ -z "$EMU" ] || { "$SDK/platform-tools/adb" -s "$S" emu kill </dev/null >/dev/null 2>&1 || kill "$EMU" 2>/dev/null || true; wait "$EMU" 2>/dev/null || true; }
}
trap cleanup EXIT
a() { timeout -k 5 90 "$SDK/platform-tools/adb" -s "$S" "$@" </dev/null; }

IMAGE="system-images;android-$API;google_apis;x86_64"
echo no | "$SDK/cmdline-tools/latest/bin/avdmanager" create avd -n "$AVD" -k "$IMAGE" -d pixel_7 >/dev/null
sed -i 's/^hw.ramSize=.*/hw.ramSize=4096/; s/^hw.cpu.ncore=.*/hw.cpu.ncore=4/' "$ANDROID_AVD_HOME/$AVD.avd/config.ini"
# In UTC, as lab/run.sh runs its own.
TZ=UTC nice -n 10 ${CORES:+taskset -c "$CORES"} "$SDK/emulator/emulator" -avd "$AVD" -port "$P" -no-snapshot -wipe-data -timezone Etc/UTC -tcpdump "$W/capture.pcap" \
    -no-window -gpu swiftshader_indirect -no-boot-anim -no-audio -camera-back none -camera-front none >"$W/emulator.log" 2>&1 &
EMU=$!
for _ in $(seq 150); do
    [ "$(a shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" != 1 ] || break
    kill -0 "$EMU" 2>/dev/null || { echo "the emulator stopped; see $W/emulator.log" >&2; exit 1; }
    sleep 2
done
[ "$(a shell getprop sys.boot_completed | tr -d '\r')" = 1 ] || { echo "the emulator did not boot; see $W/emulator.log" >&2; exit 1; }
# The capture sees the cellular network only (lab/run.sh).
for _ in 1 2 3 4 5; do a shell svc wifi disable; sleep 3; done
a install --no-incremental -r "$R/build/shapes-app/shapes-app.apk" >/dev/null

python3 -I "$R/lab/shapes/peer.py" --plans "$W/plans" --out "$W/sessions" --port "$PEER" >"$W/peer.log" 2>&1 &
PP=$!
for _ in $(seq 20); do ! grep -q 'peer ready' "$W/peer.log" || break; sleep 0.5; done
grep 'peer ready' "$W/peer.log"

while read -r name <&3; do
    a shell am start -n org.visadahyu.lab.shapesapp/.ShapesLabActivity --es peer "10.0.2.2:$PEER" --es session "$name" ${AWAKE:+--ez awake true} >/dev/null
    for _ in $(seq $((SECONDS_EACH + 60))); do
        ! grep -qxF "session whole: $name" "$W/peer.log" || break
        sleep 1
    done
    grep -xF "session whole: $name" "$W/peer.log" || echo "no whole session: $name"
done 3<"$W/sessions.txt"
a logcat -d -v raw -s ShapesLab:I >"$W/app.txt" || true
a shell dumpsys wifi >"$W/wifi.txt" || true
grep -m1 '^Wi-Fi is' "$W/wifi.txt" || true
cleanup; EMU='' PP=''

for folder in "$W"/sessions/*/; do
    python3 -I "$R/lab/shapes/shapes.py" label "${folder%/}" --capture "$W/capture.pcap" --port "$PEER" --condition "android=$API" || echo "not labelled: $folder"
done | tee "$W/labels.txt"
# A session is labelled only where its log fits its capture; a datagram the app sent and the capture lacks is told apart.
shopt -s nullglob
labelled=("$W"/sessions/*/session.json)
echo "== ${#labelled[@]} of $(wc -l <"$W/sessions.txt") sessions fit their capture, $(grep -c ' 0 not counted' "$W/labels.txt" || true) of them whole"
[ "${#labelled[@]}" -gt 0 ] || exit 1
python3 -I "$R/lab/shapes/shapes.py" score "${labelled[@]%/session.json}" >"$W/table.tsv"
echo "== $W/table.tsv"
