#!/usr/bin/env bash
# Shows on an emulator that Android does not bring a VPN back after the VPN app's process died, though its service is
# started and sticky and it is the always-on VPN (https://issuetracker.google.com/issues/599500888), beside an ordinary
# started, sticky service, which it does start again. Films the screen and takes Android's bug report. "Block connections
# without VPN" is off throughout. The emulator is a fresh one with no account: nothing of anyone's is in the files.
#
#   lab/vpn-death/run.sh emulator-5554 OUT
#
# OUT holds video.mp4, bugreport.zip, log.txt (the sample's own lines and Android's on its services) and result.txt.
set -euo pipefail

SERIAL=${1:?usage: $0 emulator-NNNN OUT} OUT=${2:?usage: $0 emulator-NNNN OUT}
[[ "$SERIAL" == emulator-* ]] || { echo "refused: emulators only" >&2; exit 2; }
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
P=org.visadahyu.lab.vpndeath
WATCH=100
mkdir -p "$OUT"
ad() { timeout -k 5 60 adb -s "$SERIAL" "$@" </dev/null; }
say() { echo "== $(date -u +%H:%M:%S) $*"; }
within() { local left=$1; shift; until "$@"; do left=$((left - 1)); [ "$left" -gt 0 ] || return 1; sleep 1; done; }
booted() { [ "$(ad shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; }
pid() { ad shell pidof "$P:$1" | tr -d '\r'; }
there() { [ -n "$(pid "$1")" ]; }
tunnel() { ad shell ip -o addr show 2>/dev/null | grep -qF 10.111.0.2; }
awake() { ad shell input keyevent KEYCODE_WAKEUP; ad shell wm dismiss-keyguard; ad shell svc power stayon true; }
sample() { ad shell am start -n "$P/.MainActivity" >/dev/null; }
settings_page() { ad shell am start -a android.settings.VPN_SETTINGS >/dev/null; }

# Answers each connection of the sample with one byte: what it gets is what left outside the tunnel.
python3 -I -c '
import socket
s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind(("127.0.0.1", 8790)); s.listen(16)
while True:
    c, _ = s.accept()
    try: c.sendall(b"o")
    except OSError: pass
    c.close()' &
SERVER=$!
trap 'kill "$SERVER" 2>/dev/null || true' EXIT

say "the sample is installed, allowed to be the VPN, and made the always-on VPN"
ad install -r "$ROOT/build/vpn-death/vpn-death.apk"
ad shell appops set "$P" ACTIVATE_VPN allow
ad shell cmd appops write-settings >/dev/null 2>&1 || ad shell appops write-settings >/dev/null 2>&1 || true
ad shell settings put secure always_on_vpn_app "$P"
ad shell settings put secure always_on_vpn_lockdown 0
ad shell sync
# Android reads its always-on VPN when the user is unlocked.
ad reboot || true
sleep 20
timeout -k 5 240 adb -s "$SERIAL" wait-for-device </dev/null
within 240 booted || { echo "the emulator did not start again" >&2; exit 1; }
awake
within 120 tunnel || { echo "Android did not start its always-on VPN" >&2; exit 1; }
sleep 15
ad logcat -G 16M || true
sample
within 60 there control || { echo "the ordinary service did not start" >&2; exit 1; }
sleep 5

say "filming"
ad shell rm -f /sdcard/video.mp4
timeout -k 5 200 adb -s "$SERIAL" shell screenrecord --time-limit 170 --size 720x1600 --bit-rate 3000000 /sdcard/video.mp4 </dev/null >"$OUT/screenrecord.txt" 2>&1 &
FILM=$!
sleep 2
settings_page; sleep 5
sample; sleep 8
VPN=$(pid vpn) CONTROL=$(pid control)
say "both processes are killed at once: the VPN's $VPN, the ordinary service's $CONTROL"
KILLED=$(ad shell "date +%s.%3N; su 0 kill -9 $VPN $CONTROL" | tr -d '\r' | head -1)
SHOWN="no" CONTROL_BACK="no"
for _ in $(seq 1 "$WATCH"); do
    [ "$CONTROL_BACK" != no ] || ! there control || CONTROL_BACK=yes
    [ "$SHOWN" != no ] || ! tunnel || SHOWN=yes
    sleep 1
done
settings_page; sleep 5
sample; sleep 4
say "the film ends"
ad shell pkill -INT screenrecord || true
wait "$FILM" || true
sleep 3
ad pull /sdcard/video.mp4 "$OUT/video.mp4" || true
ad logcat -d -v threadtime | grep -E "VpnDeath|$P|ActivityManager: (Exception when unbinding|Scheduling restart|Process $P)| Vpn +:" >"$OUT/log.txt" || true
{
    echo "$(ad shell getprop ro.build.fingerprint | tr -d '\r'), Android $(ad shell getprop ro.build.version.release | tr -d '\r')"
    echo "always-on VPN: $(ad shell settings get secure always_on_vpn_app | tr -d '\r'), block connections without VPN: $(ad shell settings get secure always_on_vpn_lockdown | tr -d '\r')"
    echo "killed at $KILLED (device's clock): the VPN's process $VPN, the ordinary service's $CONTROL"
    echo "within ${WATCH} s and more: the VPN came back: $SHOWN; the ordinary service came back: $CONTROL_BACK"
} | tee "$OUT/result.txt"
say "Android's bug report"
timeout -k 10 420 adb -s "$SERIAL" bugreport "$OUT/bugreport.zip" </dev/null >"$OUT/bugreport.txt" 2>&1 || tail -3 "$OUT/bugreport.txt"
ls -l "$OUT"
# The sample's reason to be: shown, or the run says that it was not.
[ "$SHOWN" = no ] && [ "$CONTROL_BACK" = yes ] && [ -s "$OUT/video.mp4" ] && [ -s "$OUT/bugreport.zip" ]
