#!/usr/bin/env bash
# The study of Android 10's lookups that ADR 0058's point 9 asks for before option B. This script runs the part that needs
# no stand-ins yet: experiments 1, 2, 3 and 9 of the frontier research of 2026-12-10, section 1. The first half of
# experiment 8 is scripts/verify-private-dns.sh, run on the same image.
#
# It runs on an emulator of Android 10 (dp-api29) started with `-dns-server 10.153.53.1`, against the DNS lab
# (scripts/dnslab.sh), which answers every name with TTL 0. The Advanced debug build's tunnel is up, and the workload app
# is sent through the test tool by the chain's stored setting, as in verify-private-dns.sh. Because one app is routed,
# the engine receives the lookups that Android names no app for, ADR 0058's flows. The script measures:
#   1. The resolver module's version, and which UID owns Android's lookups: plain ones to the network part's DNS
#      address on port 53, and encrypted ones on port 853.
#   2. Answers with TTL 0. Each lookup is of a fresh name, and each case counts how often the name reached the engine and
#      the lab:
#      - one app twice, three seconds apart;
#      - two apps, three seconds apart;
#      - two lookups at the same moment.
#   3. Whether Android asks AAAA through the tunnel, and whether the tunnel has an IPv6 route.
#   9. Opportunistic Private DNS: whether Android tries port 853 at the network part's DNS address, what the engine does
#      with it, and how long a fresh name takes, against Private DNS off.
# Each finding is printed on a "result" line. The script fails only where its setup fails. It keeps nothing on the
# emulator: it removes the apps and puts the settings back.
#
#   lab/android10-dns/run.sh [path/to/Datapavan-Advanced-debug.apk]      (with ANDROID_SERIAL set)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
APK="${1:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
# shellcheck source=lab/android10-dns/lib.sh
. "$ROOT/lab/android10-dns/lib.sh"

[ -n "${ANDROID_SERIAL:-}" ] || { echo "set ANDROID_SERIAL to the emulator's serial" >&2; exit 2; }
is_emulator || { echo "this study runs on an emulator only" >&2; exit 2; }
sdk_below 30 || echo "  note: this is not Android 10 (SDK $(adb shell getprop ro.build.version.sdk | tr -d '\r')): the study is for Android 10"
WORK="$(mktemp -d)"
PRIVATE_MODE=""

cleanup() {
    [ -z "$PRIVATE_MODE" ] || adb shell settings put global private_dns_mode "${PRIVATE_MODE/null/off}" >/dev/null 2>&1 || true
    dump chain-stored off >/dev/null 2>&1 || true
    adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
    adb shell am force-stop "$TOOL" >/dev/null 2>&1 || true
    adb uninstall "$TOOL" >/dev/null 2>&1 || true
    adb uninstall "$WORKLOAD" >/dev/null 2>&1 || true
    adb shell run-as "$PKG" rm -rf files/dnslab >/dev/null 2>&1 || true
    rm -rf "$WORK"
}
trap cleanup EXIT

dnslab_up "$WORK"
echo "ok: the DNS lab runs"

"$ROOT/scripts/workload-app/build.sh" >/dev/null
[ -f "$ROOT/build/test-tool/test-tool.apk" ] || "$ROOT/scripts/test-tool/build.sh" >/dev/null
adb install -r "$APK" >/dev/null
adb shell pm clear "$PKG" >/dev/null
adb uninstall "$WORKLOAD" >/dev/null 2>&1 || true
adb install "$ROOT/build/workload-app/workload-app.apk" >/dev/null
adb uninstall "$TOOL" >/dev/null 2>&1 || true
adb install "$ROOT/build/test-tool/test-tool.apk" >/dev/null
dnslab_push "$WORK"
PRIVATE_MODE=$(adb shell settings get global private_dns_mode | tr -d '\r')
adb shell settings put global private_dns_mode off

# The emulator's own resolver is the lab's, before the tunnel: the lab's network resolver answers probe.dnslab.test with
# 10.53.5.5.
before_vpn=$(workload_lookup probe.dnslab.test)
[ "${before_vpn% *}" = 10.53.5.5 ] || fail "the emulator's resolver is not the lab's (probe.dnslab.test: $before_vpn): start it with -dns-server 10.153.53.1"

tool_start
tunnel_start
dns_lab_apply
grep -q "chain-stored on" <<<"$(dump chain-stored on "$WORKLOAD")" || fail "the chain's stored setting could not be turned on"
within 40 chained || fail "the service's search did not chain through the tool"
own_dns=$(sed -n 's/^ *addresses [^ ]* [^ ]* \([^ ]*\) .*/\1/p' <<<"$(dump)")
[ -n "$own_dns" ] || fail "the network part's DNS address was not in its dump"
echo "ok: the tunnel is up, the workload app goes through the tool, and the network part's DNS address is $own_dns"

# 1. The resolver module, and the owners of Android's lookups.
# Android 10's pm lists no modules and its shell may not list /apex, but the module's manifest is readable.
module=$(adb shell cat /apex/com.android.resolv/apex_manifest.json </dev/null 2>/dev/null | tr -d '\r' | grep -o '"version": *[0-9]*' | grep -o '[0-9]*$' || true)
result "1 resolver-module com.android.resolv ${module:-unknown}, security patch $(adb shell getprop ro.build.version.security_patch </dev/null | tr -d '\r')"
name=$(fresh)
shell_lookup "$name"
workload_lookup "$name" >/dev/null
owners=$(flows | awk -v at="$own_dns:53" '$3 == at { print $1, $4 }' | sort | uniq -c | tr '\n' ';' || true)
result "1 plain-owners to $own_dns:53 (count protocol uid): ${owners:-none}"

# 2 and 3. Answers with TTL 0, and AAAA, each case with a fresh name.
vpn_routes=$(adb shell dumpsys connectivity </dev/null | tr -d '\r' | grep -m1 'InterfaceName: tun' | grep -o 'Routes: \[[^]]*\]' | head -1 || true)
result "3 vpn-routes ${vpn_routes:-unknown}"
case_run() {
    local label=$1 name engine_before engine_after
    name=$(fresh)
    settle
    engine_before=$(unnamed_total)
    case $label in
        one-app-twice) shell_lookup "$name"; sleep 3; shell_lookup "$name" ;;
        two-apps) shell_lookup "$name"; sleep 3; workload_lookup "$name" >/dev/null ;;
        at-once) adb shell "ping -c 1 -W 1 $name >/dev/null 2>&1 & ping -c 1 -W 1 $name >/dev/null 2>&1 & wait; true" </dev/null ;;
        one) shell_lookup "$name" ;;
    esac
    sleep 2
    engine_after=$(unnamed_total)
    result "2 $label: the engine got $((engine_after - engine_before)) unnamed lookups; the lab got A $(lab_count "$name" A), AAAA $(lab_count "$name" AAAA) for $name"
}
for label in one one-app-twice two-apps at-once; do case_run "$label"; done

# 9. Opportunistic Private DNS against off: Android's tries of port 853 at the network part's address, and a fresh name's
# time from the workload app, three each way.
times_of() {
    local i got out=""
    for i in 1 2 3; do
        got=$(workload_lookup "$(fresh)")
        out="$out ${got#* }ms"
    done
    echo "$out"
}
result "9 off: fresh names took$(times_of)"
adb shell settings put global private_dns_mode opportunistic
sleep 10
result "9 opportunistic: fresh names took$(times_of)"
tries=$(flows | awk -v at="$own_dns:853" '$3 == at { print $1, $4, $5 }' | sort | uniq -c | tr '\n' ';' || true)
result "9 opportunistic: flows to $own_dns:853 (count protocol uid state): ${tries:-none}"
other=$(flows | awk '$3 ~ /:853$/ { print $1, $3, $4, $5 }' | sort | uniq -c | tr '\n' ';' || true)
result "9 opportunistic: every flow to a port 853 (count protocol to uid state): ${other:-none}"
validated=$(adb shell dumpsys connectivity </dev/null 2>/dev/null | tr -d '\r' | grep -oE 'PrivateDnsServerName: [^ ]*|ValidatedPrivateDnsServers: \[[^]]*\]|Private DNS [^,]*' | sort | uniq -c | tr '\n' ';' || true)
result "9 opportunistic: Android says ${validated:-nothing}"
echo "== the study's part without stand-ins ran"
