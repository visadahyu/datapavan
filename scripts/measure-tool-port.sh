#!/usr/bin/env bash
# C1's step 1 (W9, the threat model's fixes; the plan's BRIEF-threat-model.md and its audit's J1, J2, m-a): whether Android
# names the listening app as the owner of the network part's own loopback connection to a tool's port, with the VPN up,
# for the project's test tool and for the project's port stranger (scripts/port-stranger), each inside the VPN and left
# out of it, and how often the first answer is root's 0, with how long the lookups take. A measurement, not a check: it
# prints the debug builds' `owner-probe` lines (OwnerProbe.kt) for each case and passes or fails nothing. It installs
# Advanced's debug build, the test tool and the stranger, starts the tunnel, and leaves the device as it found it: the
# tunnel stopped, the two apps uninstalled, the apps left out taken back. On an emulator, or on the lab's A40 (ADR 0048)
# with the project's own builds only; ANDROID_SERIAL must name the device.
#
#   ANDROID_SERIAL=emulator-NNNN scripts/measure-tool-port.sh [N] [path/to/Datapavan-Advanced-debug.apk]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
N="${1:-30}"
APK="${2:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
PKG=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
SERVICE="$PKG/org.visadahyu.datapavan.network.NetworkVpnService"
TOOL=org.visadahyu.datapavan.testtool
STRANGER=org.visadahyu.datapavan.stranger
PORT=10870
[ -n "${ANDROID_SERIAL:-}" ] || { echo "ANDROID_SERIAL must name the device" >&2; exit 2; }
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

dump() { adb shell dumpsys activity service "$SERVICE" "$@" </dev/null | tr -d '\r'; }
uid_of() { adb shell cmd package list packages -U "$1" </dev/null | tr -d '\r' | sed -n "s/^package:$1 uid:\([0-9]*\)$/\1/p"; }
vpn_up() {
    local uid vpns
    uid=$(uid_of "$PKG")
    # Read whole first: grep -q under pipefail would fail the pipe it closes early.
    vpns=$(adb shell dumpsys connectivity </dev/null | tr -d '\r')
    [ -n "$uid" ] && grep -qE "OwnerUid: $uid " <<<"$vpns"
}
probe() {
    local lines
    echo "== $1"
    lines=$(dump owner-probe 127.0.0.1 "$PORT" "$N")
    grep -E '^ *owner-probe ' <<<"$lines" | sed 's/^ *//' || echo "no answer: $lines"
}
leave_out() {
    local said
    said=$(dump left-out-set "$1" "$2")
    grep -q "left-out-set $1 $2" <<<"$said" || echo "left-out-set $1 $2 not taken: $said"
    sleep 6
    for _ in $(seq 1 20); do vpn_up && break; sleep 1; done
}
cleanup() {
    adb shell am start -n "$PKG/$NETWORK_SCREEN" --ez stop true >/dev/null 2>&1 </dev/null || true
    dump left-out-set "$TOOL" off >/dev/null 2>&1 || true
    dump left-out-set "$STRANGER" off >/dev/null 2>&1 || true
    sleep 2
    adb shell am force-stop "$PKG" </dev/null || true
    adb uninstall "$TOOL" >/dev/null 2>&1 </dev/null || true
    adb uninstall "$STRANGER" >/dev/null 2>&1 </dev/null || true
}
trap cleanup EXIT

# Built once beforehand when several devices are measured at once: each build begins by removing the last.
[ -f "$ROOT/build/test-tool/test-tool.apk" ] || "$ROOT/scripts/test-tool/build.sh" >/dev/null
[ -f "$ROOT/build/port-stranger/port-stranger.apk" ] || "$ROOT/scripts/port-stranger/build.sh" >/dev/null
adb install -r "$APK" >/dev/null </dev/null
adb shell pm clear "$PKG" >/dev/null </dev/null
adb uninstall "$TOOL" >/dev/null 2>&1 </dev/null || true
adb uninstall "$STRANGER" >/dev/null 2>&1 </dev/null || true
adb install "$ROOT/build/test-tool/test-tool.apk" >/dev/null </dev/null
adb install "$ROOT/build/port-stranger/port-stranger.apk" >/dev/null </dev/null
sdk=$(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')
echo "device $(adb shell getprop ro.product.model </dev/null | tr -d '\r') sdk $sdk own $(uid_of "$PKG") tool $(uid_of "$TOOL") stranger $(uid_of "$STRANGER")"

allow_vpn "$PKG"
profile_off "$PKG"
[ "$sdk" -lt 37 ] || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK </dev/null || true
adb shell am force-stop "$PKG" </dev/null
adb shell am start-foreground-service -n "$TOOL/.ToolService" --ei port "$PORT" >/dev/null </dev/null
sleep 2
adb shell am start -W -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null </dev/null
for _ in $(seq 1 20); do vpn_up && break; sleep 1; done
vpn_up || { echo "the tunnel did not come up" >&2; exit 1; }
sleep 2

probe "the test tool in the VPN"
leave_out "$TOOL" on
probe "the test tool left out of the VPN"
leave_out "$TOOL" off
probe "the test tool taken back"
adb shell am force-stop "$TOOL" </dev/null
sleep 1
adb shell am start-foreground-service -n "$STRANGER/.StrangerService" --ei port "$PORT" >/dev/null </dev/null
sleep 2
probe "the stranger in the VPN"
leave_out "$STRANGER" on
probe "the stranger left out of the VPN"
leave_out "$STRANGER" off
adb shell am force-stop "$STRANGER" </dev/null
# What the stranger received: the probe writes nothing.
adb logcat -d -s DatapavanStranger </dev/null | tr -d '\r' | grep -E 'bytes [0-9]+ [1-9]' && echo "the stranger received bytes" || echo "the stranger received no byte"
