#!/usr/bin/env bash
# W6's end-to-end check of chaining (docs/DESIGN.md, 13.2; docs/VPN.md; ADR 0038), on an emulator.
# The test tool (scripts/test-tool) runs a SOCKS5 proxy with a password on the phone's loopback, as a
# circumvention tool does in proxy mode. The network part must find it by itself: its package, its port, that
# Android names it as the port's owner, and that it wants a password. With adb's shell (UID 2000)
# chained through it, TCP reaches the test server on this computer by address and by a name only the
# tool can resolve (the shell gets a stand-in address for it), UDP goes through the tool's relay, the
# tool's own connections go directly and are counted under the tool, and a wrong password is refused.
# Then the tool stops: the shell's connections fail, and a sentinel on this computer, outside Android,
# sees none of them reach it directly, while it does see a control's direct connection. Last, the user's
# own path on the chain screen: the network part offers its password, which is set in the tool; one installed app
# (scripts/workload-app) is picked and the chain turned on; that app's lookup and TCP go through the
# tool under its own UID, its UDP goes nowhere until the user allows UDP on the screen and then through
# the tool, and adb's shell, not picked, goes directly. The screen says what the tool's proxy lets other
# apps do, without a password and then with one (ADR 0041, decision 5). Then the tool stops with the chain
# on: the screen says the apps wait, its switch still turns the chain off, and the picked app then goes
# directly. With UDP allowed, the picked app also sends STUN requests from one socket to two names on one
# port at once, and both answers must reach it (ADR 0044, unit 9b). On the way, the chain section links the test
# tool's guide (W8, part 3b), which quotes the label read from the installed tool's own resources. On the way too, the
# tool's own row (the proxy record's unit D, R10, as the maintainer decided on 2026-11-25, option (c)): with "Log where
# apps connect ..." off, every connection of the tool shows in "Now" there only, for its window, its own connection to a
# server of its own and those it makes directly for the picked app alike, and the log keeps none of their addresses;
# the tool's own choice logs its own connection with its address and never the one it made for the picked app's
# request by address, while one by a name only the tool resolves, which nothing ties to what the chain asked, is logged
# as its own, as the choice's words say; with the switch on, both are logged. Nothing
# is left running: the tunnel, the tool and the server stop at the end, and the tool is uninstalled.
# What holds while the chain is off, an app left out of the tunnel and the profile's step are verify-chain-off.sh's, and what
# both use is in chain-check.sh.
#
# The engine is handed every installed app's UID with the chain, as the store's routes hand them (ADR 0058's checks): the
# dump's chain through the debug builds' `known-apps-hand`, the chain screen's by the store itself. On Android 10, whose
# resolver sends every app's lookup from its own UID (1051), such a lookup goes by the network part's encrypted way, and
# through the tool when it does not answer, never as a chained app's (ADR 0058, decision 4): a name only the tool
# resolves does not resolve there until ADR 0058's B. There the name's step checks that the lookup went by the encrypted
# way, with no stand-in and nothing to the network's resolver; the requests through the tool go by the test server's
# address; and the steps that only a name behind a stand-in shows (the tool asked for a name, two STUN names) say NOT RUN.
#
#   scripts/verify-chain.sh [path/to/Datapavan-Advanced-debug.apk]
# shellcheck source=scripts/chain-check.sh
. "$(dirname "${BASH_SOURCE[0]}")/chain-check.sh"

expected="tool answering $TOOL 127.0.0.1:$TOOL_PORT uid $TOOL_UID password yes owner yes"
for attempt in 1 2 3 4 5; do
    found=$(dump find-tool | grep -E '^ *tool ' | sed 's/^ *//')
    [ "$found" = "$expected" ] && break
    echo "  search $attempt: $found" >&2
    sleep 2
done
[ "$found" = "$expected" ] || fail "the network part did not find the tool as expected: $found"
echo "ok: the network part found the tool, its port, its owner and that it wants a password"

chained=$(dump chain 127.0.0.1 "$TOOL_PORT" "$TOOL_UID" udp "$SHELL_UID" datapavan "$PASSWORD")
grep -q "chain on" <<<"$chained" || fail "the chain did not turn on; the network part's dump said: ${chained:-nothing}"
# Every installed app's UID with it, as the store's routes hand them (ADR 0058's checks).
grep -qE "known-apps-handed [1-9][0-9]*$" <<<"$(dump known-apps-hand on)" || fail "the engine was not handed the installed apps"

answer=$(ping_from_shell "$HOST")
grep -q pong <<<"$answer" || fail "TCP by address through the tool: no answer ($answer)"
log=$(tool_log)
grep -q "^connect $HOST $PORT$" <<<"$log" || fail "the tool was not asked for $HOST:$PORT"
list=$(flows)
grep -qE "^tcp [^ ]+ $HOST:$PORT $SHELL_UID opened" <<<"$list" || fail "the shell's flow is not listed"
grep -qE "^tcp [^ ]+ $HOST:$PORT $TOOL_UID opened" <<<"$list" || fail "the tool's own connection is not counted under the tool"
echo "ok: TCP by address through the tool; the tool's own connection went directly, counted under it"

if [ -n "$ANDROID_10" ]; then
    # Android 10 (ADR 0058, decision 4): the shell's lookup is its resolver's, which goes by the encrypted way, and
    # through the tool when that does not answer, with the real answer: no stand-in, never the network's resolver; the
    # name only the tool resolves does not resolve until ADR 0058's B.
    unnamed_before=$(unnamed_counts)
    network_before=$(network_answers)
    answer=$(ping_from_shell network.test)
    ! grep -q pong <<<"$answer" || fail "Android 10: TCP by a name only the tool resolves got through: the lookup was answered as a chained app's"
    ! grep -q "^connect network.test $PORT$" <<<"$(tool_log)" || fail "Android 10: the tool was given the name"
    ! grep -qE "^tcp [^ ]+ 198\.1[89]\.[0-9]+\.[0-9]+:$PORT " <<<"$(flows)" || fail "Android 10: the shell connected to a stand-in"
    unnamed_after=$(unnamed_counts)
    [ "$(awk '{ print $1 + $2 + $3 + $4 }' <<<"$unnamed_after")" -gt "$(awk '{ print $1 + $2 + $3 + $4 }' <<<"${unnamed_before:-0 0 0 0}")" ] ||
        fail "Android 10: the shell's lookup did not go by the encrypted way: $unnamed_before, then $unnamed_after"
    [ "$(awk '{ print $3 }' <<<"$unnamed_after")" = 0 ] || fail "Android 10: a lookup went to the network's resolver in plain: $unnamed_after"
    [ "$(network_answers)" = "$network_before" ] || fail "Android 10: the network's resolver answered a lookup ($network_before, then $(network_answers))"
    echo "ok: Android 10: the shell's lookup went by the encrypted way (encrypted tool plain failed: $unnamed_after), with no stand-in and nothing to the network's resolver; a name only the tool resolves does not resolve until ADR 0058's B"
else
    answer=$(ping_from_shell network.test)
    grep -q pong <<<"$answer" || fail "TCP by name through the tool: no answer ($answer)"
    grep -q "^connect network.test $PORT$" <<<"$(tool_log)" || fail "the tool was not given the name"
    grep -qE "^tcp [^ ]+ 198\.1[89]\.[0-9]+\.[0-9]+:$PORT $SHELL_UID opened dns .* network\.test$" <<<"$(flows)" ||
        fail "the shell did not connect to a stand-in named network.test"
    echo "ok: the shell's lookup got a stand-in, and its name went to the tool"
fi

echo=$(device 5 "echo chained-udp | toybox nc -u -w 2 $NAMED $((PORT + 1))")
grep -q chained-udp <<<"$echo" || fail "UDP through the tool's relay: no echo ($echo)"
grep -q "^associate$" <<<"$(tool_log)" || fail "the tool was not asked for a UDP relay"
echo "ok: UDP through the tool's relay, by $([ -n "$ANDROID_10" ] && echo "address (Android 10)" || echo name)"

chained=$(dump chain 127.0.0.1 "$TOOL_PORT" "$TOOL_UID" udp "$SHELL_UID" datapavan wrong-password)
grep -q "chain on" <<<"$chained" || fail "the chain with a wrong password did not turn on; the network part's dump said: ${chained:-nothing}"
grep -q pong <<<"$(ping_from_shell "$HOST")" && fail "a wrong password was let through"
grep -q "^password refused$" <<<"$(tool_log)" || fail "the tool did not see the wrong password"
echo "ok: a wrong password is refused, and nothing goes directly instead"

# The network part never logs SOCKS credentials (DESIGN.md, 13.2): neither password is in Android's log or in
# the network part's account of itself. (The passwords reached the network part only through the debug dump's command
# line.) The log read: the system and crash buffers since this check began, so that another check's lines in the same
# shard can neither fail nor pass it, and the main buffer since the clear_log before the tool started. adbd's own lines
# are left out: Android 17 logs each shell command adbd runs ("adbd service requested 'shell,v2,raw:dumpsys ... chain
# ... <password>'", seen on dp-api37-16k, 2026-12-09), which quote the check's own debug command, not the network part.
seen=$( (adb logcat -d -b main -b system -b crash -T "$run_mark" | grep -v ' adbd *: '; dump) 2>/dev/null | tr -d '\r')
grep -qF "$PASSWORD" <<<"$seen" && fail "the tool's password is in Android's log or the network part's dump"
grep -qF "wrong-password" <<<"$seen" && fail "a password the network part was given is in Android's log or the network part's dump"
echo "ok: no password in Android's log or in the network part's dump"

# The tool stops. A sentinel on this computer, outside Android, notes every TCP connection and UDP
# datagram that reaches its port: the emulator's own capture does not see what goes over its Wi-Fi.
# A control from the network part's own UID, which goes directly, shows that the sentinel sees what leaves.
chained=$(dump chain 127.0.0.1 "$TOOL_PORT" "$TOOL_UID" udp "$SHELL_UID" datapavan "$PASSWORD")
grep -q "chain on" <<<"$chained" || fail "the chain did not turn on again; the network part's dump said: ${chained:-nothing}"
adb shell am force-stop "$TOOL"
SENTINEL_PORT=$((PORT + 3))
# The test server's sentinel, held since the check began, writes a line for each connection and datagram;
# only those after this mark count.
SENTINEL_MARK=$(wc -l <"$WORK/sentinel.log")
sentinel_since() { tail -n +$((SENTINEL_MARK + 1)) "$WORK/sentinel.log"; }
sleep 1
grep -q pong <<<"$(ping_from_shell "$HOST")" && fail "with the tool stopped, the shell still reached the server"
device 6 "toybox nc -w 2 $HOST $SENTINEL_PORT </dev/null" >/dev/null
device 5 "echo stopped-udp | toybox nc -u -w 2 $HOST $SENTINEL_PORT" >/dev/null
sleep 1
[ -z "$(sentinel_since)" ] || fail "with the tool stopped, the shell reached this computer directly: $(sentinel_since | tr '\n' ' ')"
device 6 "run-as $PKG toybox nc -w 2 $HOST $SENTINEL_PORT </dev/null" >/dev/null
sleep 1
grep -q '^tcp$' <<<"$(sentinel_since)" || fail "the sentinel did not see the control's direct connection: the check proves nothing"
echo "ok: with the tool stopped, the shell's TCP and UDP failed, and a sentinel on this computer saw none of them, only the control's direct connection"

unchained=$(dump unchain)
grep -q "chain off" <<<"$unchained" || fail "the chain did not turn off; the network part's dump said: ${unchained:-nothing}"
grep -q "known-apps-handed none" <<<"$(dump known-apps-hand off)" || fail "the engine's known apps were not taken back"

# The user's own path, on the chain screen.
tool_without_password
screen_says "$SWITCH" || fail "the chain screen did not offer the test tool"
# The tool's proxy answered without asking for a password: the screen says what that lets other apps
# do (ADR 0041, decision 5). The test tool can take a password, so the screen does not say it has none.
screen_says "The proxy of Datapavan test tool asks for no password, so any app on this phone can use it." ||
    fail "the chain screen did not say that any app on the phone can use the tool's open proxy"
screen_has "Datapavan test tool has no setting for a password" && fail "the chain screen said the test tool takes no password"
echo "ok: the screen says that any app can use the tool's proxy while it asks for no password"
# W8, part 3b: the chain section links the guide of each tool of the table installed here, the test tool's among
# them (src/debug/assets/test-guides.tsv). The guide quotes the tool's label as the tool's own resources have it
# (scripts/test-tool/res), not as the data records it: the network part read it from the installed tool by its name.
GUIDE_LINK="Datapavan test tool in proxy mode"
# Read whole, then searched: under pipefail, a grep -q that stops reading early would fail the pipe.
guide_says() {
    local screen
    dump_screen || return 1
    screen=$(adb shell cat "$DUMP" 2>/dev/null) || return 1
    grep -qF "$1" <<<"$screen"
}
tap_text "$GUIDE_LINK" || fail "the chain section did not link the test tool's guide"
# The guide is longer than a screen: what it says further down is read after scrolling to it.
guide_scrolls_to() {
    for _ in 1 2 3 4 5 6; do
        guide_says "$1" && return 0
        guide_says "Recorded switch of the test tool" && return 1
        swipe_up
    done
    guide_says "$1"
}
within 10 guide_says "Proxy switch of the test tool" || fail "the test tool's guide did not quote the label read from the tool"
guide_says "Recorded switch of the test tool" && fail "the test tool's guide quoted the recorded label, not the tool's own"
guide_scrolls_to "are read from" || fail "the test tool's guide did not say its labels were read from the tool"
guide_says "Recorded switch of the test tool" && fail "the test tool's guide quoted the recorded label further down"
adb shell input keyevent KEYCODE_BACK
# Back in the chain section, which the guides' heading tells from the guide, the link can sit below the screen: the
# lines under the switch grew with unit D's, and the section keeps its place. So both are scrolled to.
within 10 scroll_to "How the tools on this phone run beside Datapavan:" || fail "Back from the guide did not return to the chain section"
scroll_to "$GUIDE_LINK" || fail "the chain section no longer links the test tool's guide after Back"
# The links are below the user name and password, which the next step reads scrolling down from the top.
scroll_to_top
echo "ok: the chain section links the installed tool's guide, which quotes the label read from the tool's own resources"
# The STUN server for unit 9b's step starts with the tool here, the only start that asks for it.
stun_listening=$(tool_log | grep -cE "^stun 127\.0\.0\.[12] $STUN_PORT$" || true)
tool_takes_password --ei stun "$STUN_PORT" --es map "network.test=$HOST,stun-a.test=127.0.0.1,stun-b.test=127.0.0.2"
# Its two lines are read now, not at the step near the end of the run, by when logcat's ring may have turned past
# them (unit 9b, fix round 2), and counted from before this start, so that lines of an earlier run cannot
# stand in for them.
stun_lines() { tool_log | grep -cE "^stun 127\.0\.0\.[12] $STUN_PORT$" || true; }
for _ in $(seq 1 10); do [ "$(stun_lines)" -ge $((stun_listening + 2)) ] && break; sleep 1; done
[ "$(stun_lines)" -ge $((stun_listening + 2)) ] ||
    fail "the test tool's STUN server does not listen at 127.0.0.1 and 127.0.0.2: $(tool_log | grep '^stun' | tail -4 | tr '\n' ' ')"
# The password is below the choice of apps, and scroll_to only looks further down: back to the top first.
scroll_to_top
choose "Only the apps I choose" || fail "the chain screen did not take the choice of apps"
# The other choice is then not marked: this also shows that marked tells the two apart.
marked "Every app" && fail "the chain screen shows both choices of apps as chosen"
# The list of apps loads in the background.
for _ in $(seq 1 15); do screen_has "Datapavan workload" && break; sleep 1; done
choose "Datapavan workload" || fail "the workload app could not be chosen"
# The list of apps pushed the switch up, off the screen.
scroll_to_top
choose "$SWITCH" || fail "the chain's switch did not turn on"
scroll_to_top
scroll_to "Only the apps I choose" && marked "Only the apps I choose" || fail "the choice of apps changed when the chain turned on"
scroll_to_top
# The chain the screen set reaches the engine only once the network part's search has confirmed that Android names the
# tool as its port's owner (C1); until then the picked app is held. On CI run 50483287424 (Android 10) its request, two
# seconds after the switch, met EHOSTUNREACH and its lookup no answer. Waited for, bounded and named, from the debug
# builds' `chain-tool`, which gives the tool's port once a search confirmed it.
chain_confirmed() { [[ "$(dump chain-tool | sed -n 's/^ *chain-tool //p')" =~ ^[0-9]+$ ]]; }
within 30 chain_confirmed ||
    fail "the network part's search did not confirm the tool within 30 s of the chain's switch: $(dump chain-tool | grep chain-tool)"
through=$(tool_log | grep -c "^connect $NAMED $PORT$" || true)
associations=$(tool_log | grep -c "^associate$" || true)
log=$(work --es name network.test --es tcp "$NAMED:$PORT" --es udp "$NAMED:$((PORT + 1))")
if [ -n "$ANDROID_10" ]; then
    # Android 10: the picked app's lookup is its resolver's, which gets no stand-in (ADR 0058, decision 4).
    ! grep -qE "^resolved network\.test 198\.1[89]\." <<<"$log" || fail "Android 10: the resolver's lookup got a stand-in: $log"
else
    grep -qE "^resolved network\.test 198\.1[89]\." <<<"$log" || fail "the workload app's lookup got no stand-in: $log"
fi
grep -q "^tcp $NAMED:$PORT pong$" <<<"$log" || fail "the workload app's TCP did not get through: $log"
# TCP only until the user allows UDP (ADR 0041, decision 5): the echo server on this computer would
# answer a datagram that went through the tool or directly, so no echo means it went nowhere.
grep -q "^udp $NAMED:$((PORT + 1)) echo$" <<<"$log" && fail "the workload app's UDP got through before the user allowed it"
[ "$(tool_log | grep -c "^associate$")" = "$associations" ] || fail "the tool was asked for a UDP relay before the user allowed it"
[ "$(tool_log | grep -c "^connect $NAMED $PORT$")" -gt "$through" ] || fail "the workload app's TCP did not go through the tool"
grep -qE "^tcp [^ ]+ (198\.1[89]\.[0-9]+\.[0-9]+|${HOST//./\\.}):$PORT $WORKLOAD_UID opened" <<<"$(flows)" ||
    fail "the workload app's flow is not listed under its own UID"
through=$(tool_log | grep -c "^connect $HOST $PORT$")
grep -q pong <<<"$(ping_from_shell "$HOST")" || fail "adb's shell, not picked, did not reach the server"
[ "$(tool_log | grep -c "^connect $HOST $PORT$")" = "$through" ] || fail "adb's shell, not picked, went through the tool"
echo "ok: on the chain screen: the network part's password set in the tool, one picked app's lookup and TCP through the tool, its UDP nowhere until allowed, the shell directly"

# The live view "Now" (ADR 0046, decision 6, item 5), with the tool's own row (the proxy record's unit D, R10, option (c)
# of 2026-11-25). With "Log where apps connect ..." off, it keeps no destination of the picked app, only its bytes, marked
# as through the tool; it marks the tool; and it keeps the destinations of the shell, which goes directly. Every
# connection of the tool shows under the tool's row, there only, for its window: its own connection to its server
# (D9), and those it makes directly for the picked app, by address and by a name only the tool resolves, each at a port of
# its own (audit-D M5). The log keeps no address of any of them. "Now" keys a place with no name by its address alone
# (`same_place`), so the three are one place at the test server's address, showing one of their ports: the live view
# is counted per address, and the ports are told apart by the debug engine's flows and by the log's records.
grep -q "log-retention 1 set" <<<"$(dump log-retention 1)" || fail "the log's retention was not set"
open_own || fail "the test tool did not open its own connection: $(tool_log | grep '^own' | tail -3 | tr '\n' ' ')"
ask_through_tool "$HOST:$PORT"
ask_through_tool "$NAMED:$RESIDUAL_PORT"
grep -q 'activity-read true' <<<"$(dump activity-read)" || fail "the tracker of the apps' states did not read"
chained=$(activity_line "$WORKLOAD_UID")
grep -q " through-tool=1 places=0 " <<<"$chained" || fail "the live view keeps a destination of the picked app: $chained"
grep -q " tool=1 through-tool=0 " <<<"$(activity_line "$TOOL_UID")" || fail "the live view does not mark the tool: $(activity_line "$TOOL_UID")"
grep -qE " places=[1-9]" <<<"$(activity_line 2000)" || fail "the live view keeps no destination of the shell: $(activity_line 2000)"
for at in "$HOST:$PORT" "$HOST:$OWN_PORT" "$HOST:$RESIDUAL_PORT"; do
    [ -n "$(tool_flows_to "$at")" ] || fail "the debug engine kept no flow of the tool to $at: its own connections are not counted under it"
done
places=$(tool_places)
at_host=$(places_at "$places" "$HOST")
[ -n "$at_host" ] || fail "the live view does not show where the tool connected: $(tr '\n' ';' <<<"$places")"
[ -z "$(awk '$2 != "v"' <<<"$at_host")" ] ||
    fail "a place of the tool is not shown there only, for its window, while the switch is off: $(tr '\n' ';' <<<"$places")"
[ -z "$(awk '$3 == "network.test"' <<<"$places")" ] || fail "the tool's place holds the name only the tool resolved: $(tr '\n' ';' <<<"$places")"
echo "ok: the live view keeps no destination of the picked app, marks the tool, and shows the tool's connections there only, for their window"
# The same from the screen (W5's third part): "Now" shows the picked app's bytes as sent through the tool, and no place
# it reached; and the tool's own row its place, the address the tool connected to, there only, for its window, never
# the name only the tool resolved. The run's names and addresses are looked for in every text of the picked app's screen
# too, so that a place read as something else still fails the check (review c1 of W5's third part, screens, M1).
chained_screen=$(now_row "$WORKLOAD" "$SCREENS/now.xml")
tool_screen=$(now_row "$TOOL" "$SCREENS/tool.xml" "$HOST" tool-live-only)
grep -qx through-tool <<<"$chained_screen" || fail "\"Now\" does not show the picked app as sent through the tool: $(tr '\n' ';' <<<"$chained_screen" | cut -c1-800)"
! grep -q '^place ' <<<"$chained_screen" || fail "\"Now\" names a place of the picked app: $(grep '^place ' <<<"$chained_screen")"
for name in network.test "$HOST"; do
    ! grep -qF "$name" <<<"$(grep '^texts ' <<<"$chained_screen")" || fail "\"Now\" shows $name on the picked app's row while it is not logged"
done
grep -qx tool <<<"$tool_screen" || fail "\"Now\" does not show the tool's row as the tool's: $(tr '\n' ';' <<<"$tool_screen" | cut -c1-800)"
grep -qx "place $HOST" <<<"$tool_screen" || fail "\"Now\" does not show where the tool connected: $(tr '\n' ';' <<<"$tool_screen" | cut -c1-800)"
grep -qx tool-live-only <<<"$tool_screen" ||
    fail "\"Now\" does not say that the tool's places are shown there only, for their window: $(tr '\n' ';' <<<"$tool_screen" | cut -c1-800)"
! grep -qF network.test <<<"$(grep '^texts ' <<<"$tool_screen")" || fail "\"Now\" shows on the tool's row the name only the tool resolved"
echo "ok: on the screen, \"Now\" shows the picked app through the tool with no place it reached, and the tool's place there only, for its window"
# The log keeps the tool's connections and the picked app's, with no address of either while the switch is off.
dump log-flush >/dev/null
records=$(tool_records)
[ "$(stripped_records "$records")" -ge 3 ] || fail "the log holds no record of each of the tool's three connections: the check proves nothing"
! grep -qF "$HOST:" <<<"$records" || fail "with the switch off, the log holds where the tool connected: $(grep -F "$HOST:" <<<"$records" | head -3 | tr '\n' ';')"
picked=$(dump log-today | sed -n "s/^ *log-record tcp $WORKLOAD_UID //p")
[ -n "$picked" ] || fail "the log holds no record of the picked app: the check proves nothing"
! grep -qE "$HOST:|network\.test" <<<"$picked" || fail "with the switch off, the log holds where the picked app connected"
echo "ok: with the switch off, the log keeps the tool's connections and the picked app's, with no address of either"

# The tool's own choice, "Log where TOOL connects for itself" (D7), the switch off, turned on on the tool's row in "Now" as
# a user does, through its link's and its confirmation's tags (review D-rest m9): from then on, the tool's own connection
# is logged with its address, and the one it makes for the picked app's request by address is not (what the chain asked
# the tool for). The request by a name only the tool resolves, sent with no hello Datapavan can read, cannot be tied to
# it, and is logged as the tool's own: the choice's confirmation says Datapavan cannot always tell them apart. "Now" then
# shows the tool's place in full.
tool_handed() { grep -qE "^proxy-logged-tools (.* )?$TOOL_UID( |$)" <<<"$(dump | sed 's/^ *//')"; }
tool_not_handed() { grep -qE "^proxy-logged-tools -$" <<<"$(dump | sed 's/^ *//')"; }
# The tool's row from its top, as network_now left it. "Now" reads the engine every second, and the tool's row changes
# with it: connections the tool makes add places, ordered by their bytes, each with its own link. On CI run 47075547223
# the network part's own encrypted DNS through the tool added five resolvers' places above the test server's while the
# link was looked for, and the tap, at the link's place in the dump before it, landed on the row, which opens the tool's
# history (docs/ci-flakes.md). So "Now" is paused first, as a user would before tapping a line that moves.
# The tool's places show for their window only: on CI run 48456443771, as on 46639384334's first attempt, the place read
# above had left "Now" by the time it was paused (the link in the last row's dump, gone from the screen that followed;
# docs/ci-flakes.md). So the tool's own connection is made anew first, and its place waited for, before the pause.
close_own || fail "the test tool did not close its own connection"
open_own || fail "the test tool did not open its own connection again"
own_place() { [ -n "$(places_at "$(tool_places)" "$HOST")" ]; }
within 10 own_place || fail "the tool's own connection, made anew, shows no place in \"Now\": $(tool_places | tr '\n' ';')"
scroll_to_top
tap_tag now-pause || fail "\"Now\" offers no pause of its updates"
within 10 screen_has "Resume updates" || fail "\"Now\" did not pause its updates for the tap on the tool's link"
tap_tag tool-log-link || fail "the tool's place in \"Now\" offers no link to log where the tool connects for itself"
within 10 has_id tool-log-yes || fail "the link did not ask for its confirmation"
tap_tag tool-log-yes || fail "the confirmation's yes could not be tapped"
# Back only once the confirmation has gone, or it closes the dialog and leaves "Now" in front of the network screen,
# which a later step then cannot bring back; and "Now" is checked gone, by its pause's tag, which it keeps paused.
now_gone() {
    local screen
    dump_screen || return 1
    screen=$(adb shell cat "$DUMP" 2>/dev/null) || return 1
    ! grep -qF 'resource-id="now-pause"' <<<"$screen"
}
within 10 gone_id tool-log-yes || fail "the confirmation did not close after its yes"
adb shell input keyevent KEYCODE_BACK
within 10 now_gone || fail "Back did not leave \"Now\" after the tool was chosen on its row"
within 10 tool_handed || fail "the hand-over did not give the engine the tool chosen on the screen: $(dump | sed 's/^ *//' | grep '^proxy-logged-tools')"
no_window() { [ -z "$(awk '$2 == "v"' <<<"$(tool_places)")" ]; }
within 10 no_window || fail "with the tool chosen, \"Now\" still shows its places only for their window: $(tool_places | tr '\n' ';')"
close_own || fail "the test tool did not close its own connection"
open_own || fail "the test tool did not open its own connection again"
dump log-flush >/dev/null
records=$(tool_records)
grep -qF "$HOST:$OWN_PORT " <<<"$records" || fail "with the tool chosen, the log does not hold the tool's own connection with its address"
# The request by address: the tool's flow there is born (the debug engine keeps it), and its record is kept with no
# address, where the choice keeps the own connection's: the positive control of the check that follows (n7).
flows_before=$(tool_flows_to "$HOST:$PORT")
stripped=$(stripped_records "$records")
ask_through_tool "$HOST:$PORT"
dump log-flush >/dev/null
records=$(tool_records)
new_tool_flow_to "$HOST:$PORT" "$flows_before" || fail "the debug engine kept no new flow of the tool to $HOST:$PORT"
[ "$(stripped_records "$records")" -gt "$stripped" ] || fail "with the tool chosen, the log holds no record of the tool's flow for the picked app's request by address"
! grep -qF "$HOST:$PORT " <<<"$records" ||
    fail "with the tool chosen, the log holds where the tool connected for the picked app's request by address: $(grep -F "$HOST:$PORT " <<<"$records" | head -2 | tr '\n' ';')"
if [ -n "$ANDROID_10" ]; then
    echo "ok: with the tool chosen on its row, its own connection is logged with its address, and the one for the picked app's request by address is not"
    echo "NOT RUN on Android 10: a request by a name only the tool resolves, logged as the tool's own: the name does not resolve there until ADR 0058's B"
else
    ask_through_tool "network.test:$RESIDUAL_PORT"
    dump log-flush >/dev/null
    grep -qF "$HOST:$RESIDUAL_PORT " <<<"$(tool_records)" ||
        fail "the request by a name only the tool resolves is not logged as the tool's own, as the choice's words say it may be"
    echo "ok: with the tool chosen on its row, its own connection is logged with its address, the one for the picked app's request by address is not, and the request by a name only the tool resolves is logged as its own"
fi
# The switch on, the choice off and no longer handed (n7): the tool's connections are logged with their addresses, the
# one for the picked app too.
grep -q "tool-log $TOOL off" <<<"$(dump tool-log "$TOOL" off)" || fail "the tool's own choice was not turned off"
within 10 tool_not_handed || fail "the hand-over still gives the engine the tool chosen: $(dump | sed 's/^ *//' | grep '^proxy-logged-tools')"
grep -q "log-destinations on" <<<"$(dump log-destinations on)" || fail "the switch \"Log where apps connect ...\" was not turned on"
sleep 2
close_own || fail "the test tool did not close its own connection"
dump log-flush >/dev/null
own_logged=$(grep -cF "$HOST:$OWN_PORT " <<<"$(tool_records)" || true)
open_own || fail "the test tool did not open its own connection again"
ask_through_tool "$HOST:$PORT"
dump log-flush >/dev/null
records=$(tool_records)
[ "$(grep -cF "$HOST:$OWN_PORT " <<<"$records" || true)" -gt "$own_logged" ] || fail "with the switch on, the log does not hold the tool's own connection with its address"
grep -qF "$HOST:$PORT " <<<"$records" || fail "with the switch on, the log does not hold where the tool connected for the picked app"
grep -q "log-destinations off" <<<"$(dump log-destinations off)" || fail "the switch \"Log where apps connect ...\" was not turned off again"
echo "ok: with the switch on, the tool's connections are logged with their addresses"

# Back on the screen, which looks for the tool again: its proxy now asks for a password. The user then
# allows UDP, and the picked app's datagrams go through the tool's relay.
start_w -n "$PKG/$NETWORK_SCREEN" >/dev/null
UDP_SWITCH="Send UDP through Datapavan test tool too"
screen_says "The proxy of Datapavan test tool asks for a password, so other apps on this phone cannot use it." ||
    fail "the chain screen did not say that the tool's proxy now asks for a password"
# Until it reads on: a tap can be lost, and the datagram then goes nowhere, as it should (CI run 51351879734, Android 12).
choose "$UDP_SWITCH" || fail "the switch for UDP did not come on, on the chain screen: it reads \"$(row_state "$UDP_SWITCH")\""
sleep 2
log=$(work --es udp "$NAMED:$((PORT + 1))")
grep -q "^udp $NAMED:$((PORT + 1)) echo$" <<<"$log" || fail "the workload app's UDP did not get through once allowed: $log"
[ "$(tool_log | grep -c "^associate$")" -gt "$associations" ] || fail "the tool was not asked for a UDP relay once UDP was allowed"
echo "ok: the screen says the proxy asks for a password; with UDP allowed, the picked app's UDP goes through the tool"

# Two names on one port, asked at once from one socket (ADR 0044, unit 9b). The tool resolves them to
# 127.0.0.1 and 127.0.0.2, where its STUN server answers on the same port, so the app's two stand-ins
# both wait on that port when the answers come back through the relay, each from an address the app
# never saw. Before unit 9b both were dropped, as either name's; now each reaches the app from its own
# stand-in, told by its transaction ID. The first answer must find both stand-ins waiting: the 48th counter,
# the answers told by an identifier where the address alone could not tell, must then grow by one at least
# (the second answer may find the first stand-in bound already). The emulator's first run of this step
# resolved the second name between the two sends, and passed with the counter at 0, as unit 9 would
# have: it showed nothing of unit 9b. The workload app resolves both names before it sends, and sends the
# two requests back to back; that is not enough, since the engine makes a new mapping's destinations
# stand-ins in whatever order its tasks run once the association is open, and in CI on 2026-11-27 the first
# answer came back before the second request had left the engine, both answered with the counter at 0
# (docs/ci-flakes.md). So the tool's STUN server holds its answers until both requests have come, at most
# 5 s, and says how each hold ended: this attempt's first hold must have had both, which a stand-in makes
# certain since it waits before its request leaves the engine; one that ended with one request only fails
# as that, never as unit 9b's failure. The app sends each request again until it is answered, with its
# transaction ID, as RFC 8489 6.2.1 has a client do, for up to 39.5 s (fix round 2). The counter is read
# with when the engine's counters began: an engine the network part started afresh between the two reads counted from
# 0 again, which says nothing of this step either way, so the step runs once more, and a second such
# start fails the run as that, never as a pass or as unit 9b's failure.
stun_holds() { tool_log | sed -n 's/^stun hold \([0-9]*\) ended: .*/\1/p' | tail -1; }
if [ -n "$ANDROID_10" ]; then
    echo "NOT RUN on Android 10: two STUN names on one port through the tool (unit 9b): the names behind stand-ins do not resolve there until ADR 0058's B"
else
for attempt in 1 2; do
    holds=$(stun_holds)
    before=$(counter_since 48)
    log=$(WORK_WAIT=45 work --es stun "stun-a.test,stun-b.test:$STUN_PORT")
    after=$(counter_since 48)
    [ "${before%% *}" = "${after%% *}" ] && break
    [ "$attempt" = 2 ] &&
        fail "the network part's engine started afresh during the STUN step, twice (counters since ${before%% *}, then ${after%% *}): whether unit 9b told the answers apart cannot be read"
    restarted="the network part's engine started afresh during the STUN step (counters since ${before%% *}, then ${after%% *}); the step runs once more"
    echo "::warning title=the network part's engine::$restarted"
    [ -z "${GITHUB_STEP_SUMMARY:-}" ] || echo "- verify-chain.sh: $restarted" >>"$GITHUB_STEP_SUMMARY"
done
hold=$(tool_log | grep -m1 "^stun hold $((${holds:-0} + 1)) ended: " || true)
grep -q " ended: both asked " <<<"$hold" ||
    fail "the tool's STUN server did not have both requests before its first answer (${hold:-no hold ended}): the stand-ins did not both wait, so the step cannot read unit 9b; the app: $log"
grep -qE "^stun stun-a\.test,stun-b\.test:$STUN_PORT both after [0-9]+ sendings$" <<<"$log" ||
    fail "two STUN requests to two names on one port, from one socket: not both answered: $log; $(tool_log | grep '^stun' | tail -4 | tr '\n' ' ')"
identified=${before#* }
told=${after#* }
[ "$told" -gt "$identified" ] ||
    fail "both STUN answers came, but none was told by its transaction ID (48th counter $identified, then $told, the engine's counters since ${after%% *}): the step did not reach unit 9b"
echo "ok: two STUN names asked at once on one port through the tool, each answered from its own stand-in, told by their IDs ($identified, then $told; $(sed -n 's/.* both after \([0-9]*\) sendings$/\1/p' <<<"$log") sendings; both at the tool before its first answer: $(sed -n 's/.* both asked (\(.*\))$/\1/p' <<<"$hold"))"
fi

# The screen looked for the tool again when the workload app left it. A search that says a listening
# tool does not answer is W6's open finding (CI, 2026-11-12): not a failure yet, but its steps are shown.
WAITING="Datapavan test tool does not answer"
if screen_has "$WAITING"; then
    echo "  note: the chain screen's search says the test tool does not answer" >&2
    echo "    the tool's process: $(adb shell pidof "$TOOL" | tr -d '\r' || true)" >&2
    search_log | tail -12 | sed 's/^/    search: /' >&2 || true
fi

# The tool stops while the chain is on: the screen says the apps wait, and its switch still turns the
# chain off, after which the picked app goes directly.
#
# The screen comes back where it was scrolled (scroll_to), down at the UDP switch of the tool's section, and the section
# is far shorter once the tool does not answer: the list keeps its offset, so the section's first lines can sit above the
# screen's place while its switch and what follows are on it. A dump lists only what is on the screen: in CI run
# 46373252641 the screen's own search had said "not answering", and the dump began at the chain's switch, with none of
# the three lines above it (the section's title, this line, "Look again"), for the whole wait. So the check waits for
# the screen's search after the stop to say so, by its debug line since the stop, and then looks for the line from where
# the screen is, then from its top down.
stopped_at=$(adb shell date +%s </dev/null | tr -d '\r')
screen_not_answering() {
    local log
    log=$(adb logcat -d -T "$stopped_at.000" -s NetworkChain </dev/null | tr -d '\r' | sed -n 's/.*NetworkChain: screen: not answering: //p')
    grep -qwF "$TOOL" <<<"$log"
}
adb shell am force-stop "$TOOL"
reopen_screen
within 30 screen_not_answering ||
    fail "with the tool stopped and the chain on, the screen's search did not say within 30 s that the tool does not answer: $(search_log | grep '^screen: ' | tail -3 | tr '\n' ' ')"
if ! screen_has "$WAITING"; then
    echo "  note: the screen came back with the line off its place; its first line: $(adb shell cat "$DUMP" </dev/null 2>/dev/null | grep -o 'text="[^"]\+"' | head -1)" >&2
fi
scroll_to "$WAITING" || fail "with the tool stopped and the chain on, the screen did not say that the tool does not answer"
scroll_to_top
tap_text "$SWITCH" || fail "with the tool stopped, the chain's switch was not on the screen to turn it off"
sleep 2
direct=$(workload_log | grep -c "^tcp $HOST:$PORT pong$" || true)
start_w -n "$WORKLOAD/.WorkActivity" --es tcp "$HOST:$PORT" >/dev/null
for _ in $(seq 1 20); do [ "$(workload_log | grep -c "^tcp $HOST:$PORT pong$" || true)" -gt "$direct" ] && break; sleep 1; done
[ "$(workload_log | grep -c "^tcp $HOST:$PORT pong$" || true)" -gt "$direct" ] ||
    fail "after the chain was turned off with the tool stopped, the picked app did not reach the server: $(workload_log | tail -3 | tr '\n' ' ')"
echo "ok: with the tool stopped, the screen says the apps wait, and its switch turns the chain off; the picked app then goes directly"

# The chain turned off through its settings, as the screen just did: the tools are read again with no chain's tool.
within 30 chain_off_read ||
    fail "the tools were not read again with the chain off, or the test tool is no tool by the debug rule: $(dump | sed 's/^ *//' | grep '^proxy-tools')"
no_crash_since "$run_mark" || fail "$(crash_said $? verify-chain.sh "$PKG")"
echo "ok: no crash"
echo "== chain check passed"
