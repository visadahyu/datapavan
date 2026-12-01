#!/usr/bin/env bash
# C1's emulator check (W9, the threat model's fixes; the plan's BRIEF-threat-model.md and its audit's K1, K2, J1 to J3,
# m-b): no SOCKS5 handshake, password or destination goes to an app that holds the tool's port. The project's port
# stranger (scripts/port-stranger) takes the test tool's port while the test tool is stopped, and counts what reaches it.
# With adb's shell chained to that port as to the test tool (the debug builds' `chain`, the test tool's UID and a
# password), the shell's TCP, its UDP through a relay and the network part's own search reach the port as connections,
# which the stranger accepts, and not one byte follows: the engine's sessions are refused before their first byte and
# counted as another owner's, and the search greets no port whose owner is not the tool's while the VPN is up. Then the
# test tool listens on the port again and the same chain carries the shell's connection with nothing changed: the hold
# was the refusals alone. Last, the test tool left out of the VPN (the debug builds' `left-out-set`, as before the screen
# kept the chain's tool in): Android names no owner, so the tool is asked for nothing, each session counted as no owner;
# taken back in, the shell goes through it again. The Kotlin side's own client of the tool (ODoH through it, ToolSocket)
# is held by the JVM tests, not here. Nothing is left running: the tunnel, the stranger and the tool stop, and both are
# uninstalled.
#
#   scripts/verify-tool-port.sh [path/to/Datapavan-Advanced-debug.apk]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="${1:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
PKG=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
TOOL=org.visadahyu.datapavan.testtool
STRANGER=org.visadahyu.datapavan.stranger
# The test tool's port in its row of the debug builds' table (src/debug/assets/tools-test.tsv), which the search greets.
TOOL_PORT=10870
SHELL_UID=2000
# A destination nothing answers at (TEST-NET-1): only what reaches the tool's port counts here.
TARGET=192.0.2.1
# The engine's counters of C1, by their place counting from 1 as the dump prints them: TOOL_PORT_STRANGER (86) and the
# one after it (core/net/src/engine.rs).
STRANGER_PLACE=87
UNKNOWN_PLACE=88
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

is_emulator || { echo "verify-tool-port.sh runs on an emulator only" >&2; exit 2; }
PASSWORD="$(python3 -I -c 'import secrets;print(secrets.token_urlsafe(15))')"

dump() { adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" "$@" </dev/null | tr -d '\r'; }
counter() { dump | awk -v n="$1" '/^ *counters /{sub(/^ *counters /, ""); split($0, c, " ")} END{print c[n] + 0}'; }
uid_of() { adb shell cmd package list packages -U "$1" </dev/null | tr -d '\r' | sed -n "s/^package:$1 uid:\([0-9]*\)$/\1/p"; }
stranger_log() { adb logcat -d -s DatapavanStranger </dev/null | tr -d '\r' | sed -n 's/.*DatapavanStranger: //p'; }
tool_log() { adb logcat -d -s DatapavanTestTool </dev/null | tr -d '\r' | sed -n 's/.*DatapavanTestTool: //p'; }
tool_asked() { grep -qE "^connect $TARGET 9( |$)" <<<"$(tool_log)"; }
device() {
    local seconds=$1
    shift
    timeout "$seconds" adb shell "$@" </dev/null 2>&1 | tr -d '\r' || true
}
vpn_up() {
    local uid vpns
    uid=$(uid_of "$PKG")
    vpns=$(adb shell dumpsys connectivity </dev/null | tr -d '\r')
    [ -n "$uid" ] && grep -qE "OwnerUid: $uid " <<<"$vpns"
}
fail() {
    check_failed "$*"
    echo "TOOL PORT CHECK FAILED: $*" >&2
    echo "The stranger's log:" >&2
    stranger_log | tail -20 >&2 || true
    echo "The tool's log:" >&2
    tool_log | tail -20 >&2 || true
    adb logcat -d -b crash </dev/null 2>/dev/null | tail -30 >&2 || true
    exit 1
}
cleanup() {
    dump unchain >/dev/null 2>&1 || true
    dump left-out-set "$TOOL" off >/dev/null 2>&1 || true
    adb shell am start -n "$PKG/$NETWORK_SCREEN" --ez stop true >/dev/null 2>&1 </dev/null || true
    adb shell am force-stop "$PKG" >/dev/null 2>&1 </dev/null || true
    adb shell am force-stop "$STRANGER" >/dev/null 2>&1 </dev/null || true
    adb shell am force-stop "$TOOL" >/dev/null 2>&1 </dev/null || true
    adb uninstall "$STRANGER" >/dev/null 2>&1 </dev/null || true
    adb uninstall "$TOOL" >/dev/null 2>&1 </dev/null || true
}
check_evidence_on cleanup

"$ROOT/scripts/test-tool/build.sh" >/dev/null
"$ROOT/scripts/port-stranger/build.sh" >/dev/null
adb install -r "$APK" >/dev/null </dev/null
adb shell pm clear "$PKG" >/dev/null </dev/null
adb uninstall "$TOOL" >/dev/null 2>&1 </dev/null || true
adb uninstall "$STRANGER" >/dev/null 2>&1 </dev/null || true
adb install "$ROOT/build/test-tool/test-tool.apk" >/dev/null </dev/null
adb install "$ROOT/build/port-stranger/port-stranger.apk" >/dev/null </dev/null
TOOL_UID=$(uid_of "$TOOL")
STRANGER_UID=$(uid_of "$STRANGER")
[ -n "$TOOL_UID" ] && [ -n "$STRANGER_UID" ] || fail "the test tool or the stranger did not install"

allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
profile_off "$PKG"
[ "$(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')" -lt 37 ] ||
    adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK </dev/null
adb shell am force-stop "$PKG" </dev/null
adb shell am start -W -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null </dev/null
for _ in $(seq 1 20); do vpn_up && break; sleep 1; done
vpn_up || fail "the network part's tunnel did not come up"
adb logcat -c </dev/null

# The stranger takes the tool's port; the tool is not running.
adb shell am start-foreground-service -n "$STRANGER/.StrangerService" --ei port "$TOOL_PORT" >/dev/null </dev/null
for _ in $(seq 1 10); do stranger_log | grep -q "^listening $TOOL_PORT$" && break; sleep 1; done
stranger_log | grep -q "^listening $TOOL_PORT$" || fail "the stranger does not hold the port"
before=$(counter "$STRANGER_PLACE")
chained=$(dump chain 127.0.0.1 "$TOOL_PORT" "$TOOL_UID" udp "$SHELL_UID" datapavan "$PASSWORD")
grep -q "chain on" <<<"$chained" || fail "the chain did not turn on: ${chained:-nothing}"

answer=$(device 10 "printf 'hello' | toybox nc -w 4 $TARGET 9")
device 8 "echo chained-udp | toybox nc -u -w 3 $TARGET 9" >/dev/null
found=$(dump find-tool | grep -E '^ *tool ' | sed 's/^ *//')
sleep 6
log=$(stranger_log)
accepted=$(grep -c '^accepted ' <<<"$log" || true)
[ "$accepted" -ge 2 ] || fail "the stranger accepted $accepted connections, not the shell's TCP and the relay's"
received=$(grep -E '^bytes [0-9]+ [1-9]' <<<"$log" || true)
[ -z "$received" ] || fail "the stranger received bytes: $received"
# adbd's own lines, which Android 17 writes for each shell command, quote the debug command that handed the password:
# the check's own words, not the app's.
seen=$( (adb logcat -d </dev/null | grep -v ' adbd *: '; dump) 2>/dev/null | tr -d '\r')
grep -qF "$PASSWORD" <<<"$seen" && fail "the password is in the log or the dump"
refused=$(( $(counter "$STRANGER_PLACE") - before ))
[ "$refused" -ge 2 ] || fail "the engine counted $refused sessions refused for another owner, not the TCP's and the relay's"
grep -q "pong\|hello" <<<"$answer" && fail "the shell's connection was answered: $answer"
case $found in "tool answering"*) fail "the search found the stranger's port as the tool: $found" ;; esac
echo "ok: the stranger accepted $accepted connections and received no byte; $refused sessions refused for another owner (UID $STRANGER_UID); the search did not take its port ($found)"

# The tool comes back on its port: the same chain carries the shell, with nothing to lift.
adb shell am force-stop "$STRANGER" </dev/null
adb shell am start-foreground-service -n "$TOOL/.ToolService" --ei port "$TOOL_PORT" \
    --es user datapavan --es password "$PASSWORD" >/dev/null </dev/null
for _ in $(seq 1 10); do tool_log | grep -q "^listening $TOOL_PORT" && break; sleep 1; done
tool_log | grep -q "^listening $TOOL_PORT" || fail "the test tool does not listen"
device 10 "printf 'hello' | toybox nc -w 4 $TARGET 9" >/dev/null
within 10 tool_asked || fail "the tool was not asked for the shell's destination once back on its port"
echo "ok: the tool back on its port carries the shell through the same chain"

# The tool left out of the VPN, as before the screen kept the chain's tool in: Android names no owner, nothing is sent.
grep -q "left-out-set $TOOL on" <<<"$(dump left-out-set "$TOOL" on)" || fail "the tool could not be left out"
sleep 6
for _ in $(seq 1 20); do vpn_up && break; sleep 1; done
chained=$(dump chain 127.0.0.1 "$TOOL_PORT" "$TOOL_UID" udp "$SHELL_UID" datapavan "$PASSWORD")
grep -q "chain on" <<<"$chained" || fail "the chain did not turn on again: ${chained:-nothing}"
adb logcat -c </dev/null
before=$(counter "$UNKNOWN_PLACE")
device 10 "printf 'hello' | toybox nc -w 4 $TARGET 9" >/dev/null
sleep 2
tool_asked && fail "the tool left out of the VPN was asked for the shell's destination"
unknown=$(( $(counter "$UNKNOWN_PLACE") - before ))
[ "$unknown" -ge 1 ] || fail "the engine counted no session refused for want of an owner while the tool was left out"
echo "ok: the tool left out of the VPN is asked for nothing; $unknown sessions refused with no owner named"
grep -q "left-out-set $TOOL off" <<<"$(dump left-out-set "$TOOL" off)" || fail "the tool could not be taken back in"
sleep 6
for _ in $(seq 1 20); do vpn_up && break; sleep 1; done
chained=$(dump chain 127.0.0.1 "$TOOL_PORT" "$TOOL_UID" udp "$SHELL_UID" datapavan "$PASSWORD")
grep -q "chain on" <<<"$chained" || fail "the chain did not turn on once the tool was back in: ${chained:-nothing}"
device 10 "printf 'hello' | toybox nc -w 4 $TARGET 9" >/dev/null
within 10 tool_asked || fail "the tool taken back in was not asked for the shell's destination"
echo "ok: taken back in, the tool carries the shell again"
echo "== tool port check passed"
