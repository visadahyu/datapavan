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
# taken back in, the shell goes through it again. Then the chain as the screen's switch sets it, found by the service's
# own search: the tool moves to a second port and the stranger takes its first, and the refusal wakes a search that
# finds the tool where it now listens, with no restart; the chain section says that another app held the tool's port
# (the review's E9 and E10). The Kotlin side's own client of the tool (ODoH through it, ToolSocket)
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
stranger_log() { tag_log DatapavanStranger; }
tool_log() { tag_log DatapavanTestTool; }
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
    [ -n "$uid" ] && vpn_owned_by "$uid" "$vpns"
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
    dump chain-stored off >/dev/null 2>&1 || true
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
# The device's time before the install: the log's scan below starts from it, and a crash of the app from here on fails
# the check.
run_mark=$(log_mark)
adb install -r "$APK" >/dev/null </dev/null
clear_data "$PKG" || fail "the data of $PKG was not cleared"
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
start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null </dev/null
for _ in $(seq 1 20); do vpn_up && break; sleep 1; done
vpn_up || fail "the network part's tunnel did not come up"
clear_log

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
# the check's own words, not the app's. The log read: the system and crash buffers since this check began, so that
# another check's lines in the same shard can neither fail nor pass it, and the main buffer since its last clear_log.
seen=$( (adb logcat -d -T "$run_mark" </dev/null | grep -v ' adbd *: '; dump) 2>/dev/null | tr -d '\r')
grep -qF "$PASSWORD" <<<"$seen" && fail "the password is in the log or the dump"
refused=$(( $(counter "$STRANGER_PLACE") - before ))
[ "$refused" -ge 2 ] || fail "the engine counted $refused sessions refused for another owner, not the TCP's and the relay's"
grep -q "pong\|hello" <<<"$answer" && fail "the shell's connection was answered: $answer"
# The search ends with the tool installed and not answering: a search still running when the command stopped waiting
# ("tool searching") shows nothing, and fails, as the stranger's port taken as the tool's does (the claims review, m-4).
case $found in
    "tool answering"*) fail "the search found the stranger's port as the tool: $found" ;;
    "tool installed "*"$TOOL"*" not-answering") ;;
    *) fail "the search did not end with the tool not answering: ${found:-nothing}" ;;
esac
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
clear_log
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

# The search a refusal wakes (the review's E10; C1's J3) and the chain section's line (E9): the chain as the screen's
# switch sets it, for every app (the debug builds' `chain-stored`), which the service's own search chains through the
# tool; then the tool moves to its second port in the debug builds' table and the stranger takes its first. The next
# connection of any app reaches the stranger, which receives no byte; the engine's refusal wakes a search, which finds the
# tool on its new port, and the shell's next connection goes through it, with no restart. With every app chained, the
# first connection refused need not be the shell's: on CI run 50055542414 (Android 14) two connections of other apps
# reached the stranger half a second after it listened, before the check had read the engine's count, and the search
# they woke had moved the chain before the shell asked. So the count of refusals for the stranger is read before the
# stranger takes the port, while no app listens there, so that only a refusal for the stranger can grow it, and it must
# have grown once the chain moved, with the stranger's own log showing a connection it accepted. The test tool takes no
# password here: the engine offers SOCKS5's no-password way beside the network part's own password, and the tool takes
# the first.
NEW_PORT=10871
chain_port() { [ "$(dump chain-tool | sed -n 's/^ *chain-tool //p')" = "$1" ]; }
tool_listening() { grep -q "^listening $1" <<<"$(tool_log)"; }
stranger_listening() { grep -q "^listening $1$" <<<"$(stranger_log)"; }
dump unchain >/dev/null
adb shell am force-stop "$TOOL" </dev/null
clear_log
adb shell am start-foreground-service -n "$TOOL/.ToolService" --ei port "$TOOL_PORT" >/dev/null </dev/null
within 10 tool_listening "$TOOL_PORT" || fail "the test tool does not listen on its port"
grep -q "chain-stored on" <<<"$(dump chain-stored on)" || fail "the chain's stored setting could not be turned on"
within 30 chain_port "$TOOL_PORT" || fail "the service's search did not chain through the tool: $(dump chain-tool | grep chain-tool)"
device 10 "printf 'hello' | toybox nc -w 4 $TARGET 9" >/dev/null
within 10 tool_asked || fail "the stored chain did not carry the shell through the tool"
adb shell am force-stop "$TOOL" </dev/null
clear_log
before=$(counter "$STRANGER_PLACE")
moved=$SECONDS
adb shell am start-foreground-service -n "$STRANGER/.StrangerService" --ei port "$TOOL_PORT" >/dev/null </dev/null
adb shell am start-foreground-service -n "$TOOL/.ToolService" --ei port "$NEW_PORT" >/dev/null </dev/null
within 10 stranger_listening "$TOOL_PORT" || fail "the stranger does not hold the tool's first port"
within 10 tool_listening "$NEW_PORT" || fail "the test tool does not listen on its second port"
device 10 "printf 'hello' | toybox nc -w 4 $TARGET 9" >/dev/null
within 30 chain_port "$NEW_PORT" || fail "the refusal woke no search that found the tool on its second port: $(dump chain-tool | grep chain-tool)"
woke=$((SECONDS - moved))
refused=$(( $(counter "$STRANGER_PLACE") - before ))
[ "$refused" -ge 1 ] || fail "the engine counted no session refused for the stranger"
accepted=$(grep -c '^accepted ' <<<"$(stranger_log)" || true)
[ "$accepted" -ge 1 ] || fail "the engine counted $refused sessions refused for the stranger, and the stranger accepted none"
device 10 "printf 'hello' | toybox nc -w 4 $TARGET 9" >/dev/null
within 10 tool_asked || fail "the tool on its second port was not asked for the shell's destination"
received=$(grep -E '^bytes [0-9]+ [1-9]' <<<"$(stranger_log)" || true)
[ -z "$received" ] || fail "the stranger on the tool's first port received bytes: $received"
echo "ok: with the stranger on the tool's first port, $refused sessions refused for it woke a search that found the tool on its second port within ${woke} s of the move, and the shell went through it; the stranger accepted $accepted connections and received no byte"
# E9: the chain section says, in one calm line, that another app held the tool's port. The screen, in front since the
# start, read the chain's setting before `chain-stored` changed it: it is left and opened again, as it reads its
# settings at each start. Opened again only once Android has stopped it: Android stops the screen under the launcher
# only once the launcher is idle, and on CI run 50055542414 (Android 10) the screen, brought back one second after Home,
# was still paused, so it resumed with no new start and showed the setting it had read before.
adb shell input keyevent KEYCODE_HOME </dev/null
within 15 activity_stopped "$PKG/$NETWORK_SCREEN" || fail "the network screen did not stop within 15 s of Home"
start_w -n "$PKG/$NETWORK_SCREEN" >/dev/null </dev/null
# Looked for from the list's top down, in half screens that do not fling: the screen comes back where it was scrolled,
# and on CI run 50523083300 (Android 15) scroll_to_id's flinging swipes, which go only down, ended at the list's foot.
scroll_to_id_from_top chain-port-stranger || fail "the chain section does not say that another app held the tool's port"
echo "ok: the chain section says that another app held the tool's port"
grep -q "chain-stored off" <<<"$(dump chain-stored off)" || fail "the chain's stored setting could not be turned off"
no_crash_since "$run_mark" || fail "$(crash_said $? verify-tool-port.sh "$PKG")"
echo "ok: no crash"
echo "== tool port check passed"
