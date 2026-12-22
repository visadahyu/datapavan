#!/usr/bin/env bash
# ADR 0066's emulator check: what Datapavan still asks a phone whose Android 10 loses a descriptor at each question whose a
# connection is. The debug build takes any emulator for such a phone while its bounds are lowered (`owner-bounds`), so that
# every stage is walked in minutes, on any version:
#   1. as the phone is: only Android 10 is taken for one that loses descriptors, or may;
#   2. the first stage: no question for lookups while no app is routed;
#   3. the second, with no rule: nothing is asked, connections go on, and the user is told once; with tracker blocking on,
#      flows are asked about again;
#   4. the third: nothing is asked with blocking on either, and flows without a name are covered;
#   5. the third with the lab's test tool: the tool is left out of the tunnel, adb's shell, which went directly, goes through
#      it, each connection once (no loop), and its UDP, which the tool is not allowed, goes nowhere; with the tool stopped
#      nothing of it leaves, which a sentinel on this computer sees; with the tool started again it goes through it again;
#   6. the bounds as they were: the tool is in the tunnel again, and the shell goes directly.
# Not walked: Datapavan's own process ending while stopped, since the lowered bounds end with it.
#
# It puts no app on the emulator: Advanced's debug build, the test tool and the workload app are to be there before it.
#
#   scripts/verify-owner-stages.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PKG=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
TOOL=org.visadahyu.datapavan.testtool
WORKLOAD=org.visadahyu.datapavan.workload
TOOL_PORT=10870
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"
is_emulator || { echo "verify-owner-stages.sh runs on an emulator only" >&2; exit 2; }
for app in "$PKG" "$TOOL" "$WORKLOAD"; do
    adb shell cmd package list packages "$app" </dev/null | tr -d '\r' | grep -qx "package:$app" ||
        { echo "verify-owner-stages.sh needs $app on the emulator before it starts" >&2; exit 2; }
done
HOST=10.0.2.2
# shellcheck source=scripts/host-ports.sh
. "$ROOT/scripts/host-ports.sh"
WORK="$(mktemp -d)"
SERVER=""
dump() { adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" "$@" </dev/null | tr -d '\r' | sed 's/^ *//'; }
fail() { echo "FAIL: $1" >&2; exit 1; }
cleanup() {
    dump owner-bounds off >/dev/null 2>&1 || true
    dump chain-stored off >/dev/null 2>&1 || true
    dump blocking-set off >/dev/null 2>&1 || true
    adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
    adb shell am force-stop "$TOOL" >/dev/null 2>&1 || true
    [ -z "$SERVER" ] || kill "$SERVER" 2>/dev/null || true
    rm -rf "$WORK"
}
check_evidence_on cleanup
host_server --sentinel "$WORK/sentinel.log" || exit 1
SENTINEL_PORT=$((PORT + 3))

device() {
    local seconds=$1
    shift
    timeout "$seconds" adb shell "$@" </dev/null 2>&1 | tr -d '\r' || true
}
ping_from_shell() { device 10 "printf 'GET /ping HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n' | toybox nc -w 6 $HOST $PORT"; }
pongs() { grep -q pong <<<"$(ping_from_shell)"; }
# This process's questions so far, and the word behind $1 in the stage's line.
asked() { dump | sed -n 's/^owner-questions .* here \([0-9]*\)$/\1/p'; }
stage() { dump | sed -n "s/^owner-stage \(.* \)\{0,1\}$1 \([a-z]*\).*/\2/p"; }
stage_is() { [ "$(stage "$1")" = "$2" ]; }
says() { grep -qE "$1" <<<"$(dump)"; }
covered() { dump | sed -n 's/^blocking on .* covered \([0-9]*\).*/\1/p'; }
tool_connects() { tag_log DatapavanTestTool | grep -c "^connect $HOST $PORT$" || true; }
sentinel_lines() { wc -l <"$WORK/sentinel.log"; }
vpn_up() {
    local uid
    uid=$(adb shell cmd package list packages -U "$PKG" </dev/null | tr -d '\r' | sed -n "s/^package:$PKG uid:\([0-9]*\)$/\1/p")
    [ -n "$uid" ] && vpn_owned_by "$uid" "$(adb shell dumpsys connectivity </dev/null | tr -d '\r')"
}
start_tool() {
    adb shell am start-foreground-service -n "$TOOL/.ToolService" --ei port "$TOOL_PORT" </dev/null >/dev/null
}

clear_data "$PKG" || fail "the data of $PKG was not cleared"
clear_log
start_tool
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
profile_off "$PKG"
sdk=$(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')
[ "$sdk" -lt 37 ] || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK
adb shell am force-stop "$PKG"
start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
within 20 vpn_up || fail "the network part's tunnel did not come up"

echo "== 1. as the phone is"
within 20 says '^owner-leak (leaks|closes|cannot-tell) ' || fail "the phone's own code was not read"
[ "$(stage losing)" = "$([ "$sdk" = 29 ] && echo true || echo false)" ] || fail "API $sdk is taken for the wrong kind: $(dump | grep '^owner-')"
within 10 pongs || fail "no answer from the test server"
echo "ok: API $sdk: losing $(stage losing), $(dump | grep '^owner-leak ')"

echo "== 2. the first stage: a lookup costs no question"
dump owner-bounds 1000000 2000000 3000000 0 >/dev/null
within 5 stage_is stage all || fail "not the first stage: $(dump | grep '^owner-stage')"
before=$(asked)
for i in $(seq 20); do device 5 "ping -c 1 -W 1 owner$i.invalid" >/dev/null; done
lookups=$(($(asked) - before))
# Each name is asked for as A and AAAA: 40 questions and more, had they been asked; the phone's own flows go on beside.
[ "$lookups" -lt 30 ] || fail "20 lookups cost $lookups questions"
before=$(asked)
for _ in $(seq 5); do pongs || fail "no answer in the first stage"; done
[ $(($(asked) - before)) -ge 5 ] || fail "five connections were not asked about in the first stage"
echo "ok: $lookups questions of the whole phone's in 20 lookups; five connections were asked about"

echo "== 3. the second stage"
dump owner-bounds 1 1000000 2000000 0 >/dev/null
within 10 stage_is stage needed || fail "not the second stage: $(dump | grep '^owner-stage')"
within 10 says '^owner-notice true$' || fail "the user was not told"
says '^owner-lines CURE ' || fail "the repair is not the first line: $(dump | grep '^owner-lines')"
before=$(asked)
for _ in $(seq 5); do pongs || fail "no answer in the second stage"; done
[ "$(asked)" = "$before" ] || fail "with no rule, $(($(asked) - before)) questions were asked in the second stage"
dump blocking-set on >/dev/null
within 10 says '^blocking on ' || fail "blocking did not turn on"
named=$(covered)
before=$(asked)
for _ in $(seq 5); do pongs || fail "no answer with blocking on"; done
[ $(($(asked) - before)) -ge 5 ] || fail "with blocking on, flows were not asked about in the second stage"
echo "ok: told once, the repair first; nothing asked without a rule, flows asked about with blocking on"

echo "== 4. the third stage"
dump owner-bounds 1 2 3 0 >/dev/null
within 10 stage_is stage stopped || fail "not the third stage: $(dump | grep '^owner-stage')"
covers_unnamed() { [ "$(covered)" = $((named + 1)) ]; }
within 15 covers_unnamed || fail "blocking does not cover flows without a name: $(dump | grep '^blocking ')"
before=$(asked)
for _ in $(seq 5); do pongs || fail "no answer in the third stage"; done
[ "$(asked)" = "$before" ] || fail "$(($(asked) - before)) questions were asked in the third stage"
dump blocking-set off >/dev/null
echo "ok: nothing asked, connections go on, and blocking covers flows without a name"

echo "== 5. the third stage with a tool"
dump owner-bounds off >/dev/null
dump chain-stored on "$WORKLOAD" >/dev/null
tool_found() { [[ "$(dump chain-tool | sed -n 's/^chain-tool //p')" =~ ^[0-9]+$ ]]; }
within 60 tool_found || fail "the tool was not confirmed"
connects=$(tool_connects)
within 10 pongs || fail "the shell has no answer while another app is chained"
[ "$(tool_connects)" = "$connects" ] || fail "the shell, not chained, went through the tool before the stop"
dump owner-bounds 1 2 1000000 0 >/dev/null
unnamed_to_tool() { stage_is tool-out true && stage_is unnamed-to-tool true; }
within 30 unnamed_to_tool || fail "the tool was not left out, or unnamed flows do not go to it: $(dump | grep '^owner-stage')"
within 20 pongs || fail "the shell has no answer through the tool"
sleep 2
once=$(tool_connects)
[ "$once" -gt "$connects" ] || fail "the shell's connection did not go through the tool"
pongs || fail "the shell has no second answer through the tool"
sleep 2
[ $(($(tool_connects) - once)) = 1 ] || fail "one connection of the shell's was $(($(tool_connects) - once)) at the tool: a loop, or a way past it"
! grep -q owner-udp <<<"$(device 5 "echo owner-udp | toybox nc -u -w 2 $HOST $((PORT + 1))")" || fail "UDP the tool is not allowed got through"
adb shell am force-stop "$TOOL"
seen=$(sentinel_lines)
for _ in $(seq 5); do device 6 "echo leak | toybox nc -w 3 $HOST $SENTINEL_PORT" >/dev/null; done
[ "$(sentinel_lines)" = "$seen" ] || fail "with the tool stopped, the shell reached the sentinel: $(tail -3 "$WORK/sentinel.log")"
start_tool
within 120 pongs || fail "the shell has no answer after the tool started again"
echo "ok: through the tool, each connection once; no UDP; nothing past a stopped tool; again once it is back"

echo "== 6. as before"
dump owner-bounds off >/dev/null
as_before() { stage_is tool-out false && stage_is unnamed-to-tool false; }
within 30 as_before || fail "the tool stayed out: $(dump | grep '^owner-stage')"
connects=$(tool_connects)
within 20 pongs || fail "the shell has no answer once all is as before"
[ "$(tool_connects)" = "$connects" ] || fail "the shell still goes through the tool"
device 6 "echo control | toybox nc -w 3 $HOST $SENTINEL_PORT" >/dev/null
[ "$(sentinel_lines)" -gt "$seen" ] || fail "the sentinel sees no direct connection either: step 5 proves nothing"
echo "Android asked by stages: every stage walked"
