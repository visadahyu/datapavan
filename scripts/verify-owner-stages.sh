#!/usr/bin/env bash
# ADR 0066's emulator check: what Datapavan still asks a phone whose Android 10 loses a descriptor at each question whose a
# connection is. The debug build takes any emulator for such a phone while its bounds are lowered (`owner-bounds`), so that
# every stage is walked in minutes, on any version:
#   1. as the phone is: only Android 10 is taken for one that loses descriptors, or may;
#   2. the first stage: no question for lookups while no app is routed;
#   3. the second, with no rule: nothing is asked, connections go on, and the user is told once; with tracker blocking on,
#      flows are asked about again;
#   4. the third: nothing is asked with blocking on either, and a tracker's connection from adb's shell, which blocking does
#      not cover by its name, is blocked once it has none, and counted for "Now";
#   5. the third with the lab's test tool: the tool is left out of the tunnel, adb's shell, which went directly, goes through
#      it, each connection once (no loop), and its UDP, which the tool is not allowed, goes nowhere; with the tool stopped
#      nothing of it leaves, which a sentinel on this computer sees; with the tool started again it goes through it again;
#      Before it, "Only Oblivious DoH" (ADR 0042; scripts/only-odoh.sh): between the set-up that leaves the tool out and the stop
#      the switch's row on the screen says that the tool is out and that the switch does not hold for its names;
#   6. the third with a WireGuard configuration beside the tool: the tool is in the tunnel again and the shell goes nowhere,
#      neither by the tool nor by the configuration nor directly, which the sentinel sees; without it, through the tool again;
#   7. the bounds as they were: the tool is in the tunnel again, and the shell goes directly.
# Not walked: Datapavan's own process ending while stopped, since the lowered bounds end with it; and Android's "Block
# connections without VPN", under which the tool stays inside (OwnerStagesTest).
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
# shellcheck source=scripts/only-odoh.sh
. "$ROOT/scripts/only-odoh.sh"
is_emulator || { echo "verify-owner-stages.sh runs on an emulator only" >&2; exit 2; }
HOST=10.0.2.2
# shellcheck source=scripts/host-ports.sh
. "$ROOT/scripts/host-ports.sh"
WORK="$(mktemp -d)"
SERVER=""
dump() { adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" "$@" </dev/null | tr -d '\r' | sed 's/^ *//'; }
fail() { check_failed "$1"; echo "FAIL: $1" >&2; exit 1; }
ok() { echo "ok: $1"; }
cleanup() {
    dump dns-only-odoh off >/dev/null 2>&1 || true
    dump owner-bounds off >/dev/null 2>&1 || true
    dump chain-stored off >/dev/null 2>&1 || true
    dump blocking-set off >/dev/null 2>&1 || true
    adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
    adb shell am force-stop "$TOOL" >/dev/null 2>&1 || true
    adb uninstall "$TOOL" >/dev/null 2>&1 || true
    adb uninstall "$WORKLOAD" >/dev/null 2>&1 || true
    [ -z "$SERVER" ] || kill "$SERVER" 2>/dev/null || true
    rm -rf "$WORK"
    adb shell pm clear "$PKG" >/dev/null 2>&1 || true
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
stage() { dump | sed -n "s/^owner-stage \(.* \)\{0,1\}$1 \([a-z-]*\).*/\2/p"; }
stage_is() { [ "$(stage "$1")" = "$2" ]; }
says() { grep -qE "$1" <<<"$(dump)"; }
# A request to the test server whose host is a tracker's, from the shell: blocking reads the host, and covers no shell.
tracker_pongs() {
    grep -q pong <<<"$(device 10 "printf 'GET /ping HTTP/1.1\r\nHost: app-measurement.com\r\nConnection: close\r\n\r\n' | toybox nc -w 6 $HOST $PORT")"
}
tool_connects() { tag_log DatapavanTestTool | grep -c "^connect $HOST $PORT$" || true; }
sentinel_lines() { wc -l <"$WORK/sentinel.log"; }
vpn_up() { vpn_is_up "$PKG"; }
start_tool() {
    adb shell am start-foreground-service -n "$TOOL/.ToolService" --ei port "$TOOL_PORT" </dev/null >/dev/null
}

"$ROOT/scripts/test-tool/build.sh" >/dev/null
"$ROOT/scripts/workload-app/build.sh" >/dev/null
# The device's time before the install: a crash of the app from here on fails the check.
run_mark=$(log_mark)
adb install -r "$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk" >/dev/null
clear_data "$PKG" || fail "the data of $PKG was not cleared"
for app in "$TOOL" "$WORKLOAD"; do adb uninstall "$app" >/dev/null 2>&1 || true; done
adb install "$ROOT/build/test-tool/test-tool.apk" >/dev/null
adb install "$ROOT/build/workload-app/workload-app.apk" >/dev/null
clear_log
start_tool
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
profile_off "$PKG"
sdk=$(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')
[ "$sdk" -lt 37 ] || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK
adb shell am force-stop "$PKG"
start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
within 20 vpn_up || fail "the network part's tunnel did not come up: $VPN_READ"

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
says '^owner-lines WHY(_MAYBE)? .*(BY|TODAY|SOON) .*CURE left' || fail "the lines are not why, the restart and last the newer Android: $(dump | grep '^owner-lines')"
before=$(asked)
for _ in $(seq 5); do pongs || fail "no answer in the second stage"; done
[ "$(asked)" = "$before" ] || fail "with no rule, $(($(asked) - before)) questions were asked in the second stage"
dump blocking-set on >/dev/null
within 10 says '^blocking on ' || fail "blocking did not turn on"
before=$(asked)
for _ in $(seq 5); do pongs || fail "no answer with blocking on"; done
[ $(($(asked) - before)) -ge 5 ] || fail "with blocking on, flows were not asked about in the second stage"
tracker_pongs || fail "a tracker's host was blocked in the shell, which has a name and is not covered: step 4 proves nothing"
echo "ok: told once, the restart first and the newer Android last; nothing asked without a rule, flows asked about with blocking on"

echo "== 4. the third stage"
dump owner-bounds 1 2 3 0 >/dev/null
within 10 stage_is stage stopped || fail "not the third stage: $(dump | grep '^owner-stage')"
within 15 stage_is covered true || fail "blocking does not cover flows without a name: $(dump | grep '^owner-stage')"
before=$(asked)
for _ in $(seq 5); do pongs || fail "no answer in the third stage"; done
[ "$(asked)" = "$before" ] || fail "$(($(asked) - before)) questions were asked in the third stage"
! tracker_pongs || fail "a tracker's connection without a name was not blocked"
says '^blocked -1 app-measurement.com ' || fail "what was blocked in flows without a name is not counted: $(dump blocking | grep '^blocked')"
dump blocking-set off >/dev/null
echo "ok: nothing asked, connections go on, and a tracker's without a name is blocked and counted"

echo "== 5. the third stage with a tool"
dump owner-bounds off >/dev/null
dump chain-stored on "$WORKLOAD" >/dev/null
tool_found() { [[ "$(dump chain-tool | sed -n 's/^chain-tool //p')" =~ ^[0-9]+$ ]]; }
within 60 tool_found || fail "the tool was not confirmed"
only_odoh_with_the_tool_out
within 60 tool_found || fail "the tool was not confirmed once it was in the VPN again"
connects=$(tool_connects)
within 10 pongs || fail "the shell has no answer while another app is chained"
[ "$(tool_connects)" = "$connects" ] || fail "the shell, not chained, went through the tool before the stop"
dump owner-bounds 1 2 1000000 0 >/dev/null
unnamed_to_tool() { stage_is tool-out true && stage_is unnamed tool; }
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

echo "== 6. a WireGuard configuration beside the tool"
# A configuration of this run alone, whose server is nowhere: nothing is to reach it.
key() { head -c 32 /dev/urandom | base64; }
adb shell run-as "$PKG" sh -c "'mkdir -p files && cat > files/beside.conf'" <<<"[Interface]
PrivateKey = $(key)
Address = 10.77.0.2/32
[Peer]
PublicKey = $(key)
AllowedIPs = 0.0.0.0/0, ::/0
Endpoint = 192.0.2.1:51820"
kept=$(dump tunnel-store-add beside.conf local - | grep -E '^tunnel-store-(added|refused)' || true)
adb shell run-as "$PKG" rm -f files/beside.conf </dev/null
[ "$kept" = "tunnel-store-added 1" ] || fail "the configuration was not kept: ${kept:-no answer}"
dump tunnel-store-route "$WORKLOAD" 1 >/dev/null
nowhere() { stage_is tool-out false && stage_is unnamed nowhere; }
within 30 nowhere || fail "the tool stayed out, or flows without a name have a way: $(dump | grep '^owner-stage')"
seen=$(sentinel_lines)
connects=$(tool_connects)
for _ in $(seq 3); do
    ! pongs || fail "with a tool and a configuration both in use, the shell got through"
    device 6 "echo leak | toybox nc -w 3 $HOST $SENTINEL_PORT" >/dev/null
done
[ "$(sentinel_lines)" = "$seen" ] || fail "with both in use, the shell reached the sentinel: $(tail -3 "$WORK/sentinel.log")"
[ "$(tool_connects)" = "$connects" ] || fail "with both in use, the shell went through the tool"
dump tunnel-store-route "$WORKLOAD" 0 >/dev/null
dump tunnel-store-remove 1 >/dev/null
within 30 unnamed_to_tool || fail "without the configuration, the tool was not left out again: $(dump | grep '^owner-stage')"
within 20 pongs || fail "without the configuration, the shell has no answer through the tool"
echo "ok: with both in use, nothing by either nor directly; through the tool again without the configuration"

echo "== 7. as before"
dump owner-bounds off >/dev/null
as_before() { stage_is tool-out false && stage_is unnamed as-before; }
within 30 as_before || fail "the tool stayed out: $(dump | grep '^owner-stage')"
connects=$(tool_connects)
within 20 pongs || fail "the shell has no answer once all is as before"
[ "$(tool_connects)" = "$connects" ] || fail "the shell still goes through the tool"
device 6 "echo control | toybox nc -w 3 $HOST $SENTINEL_PORT" >/dev/null
[ "$(sentinel_lines)" -gt "$seen" ] || fail "the sentinel sees no direct connection either: steps 5 and 6 prove nothing"
no_crash_since "$run_mark" || fail "$(crash_said $? verify-owner-stages.sh "$PKG")"
echo "Android asked by stages: every stage walked"
