#!/usr/bin/env bash
# The second of the chain's two checks (docs/VPN.md; ADR 0038; the first is verify-chain.sh, whose header says what the test tool
# and the workload app are), on an emulator: what holds while the chain is off, and under the profile.
# First the tool's own row in "Now" with the chain off, the test tool counted as a tool by debug builds' rule alone: its own
# connection shows there only, for its window, and is logged with its address only with "Log where apps connect ..." on. Then an
# app is left out of the tunnel on the screen (ADR 0041): the network part sets its tunnel up again, the app reaches the server and
# the network part no longer sees it; taken back, the network part sees it again. Last ADR 0047's profile, turned on while the
# chain is on and that switch stored on. Before all of it, and once an app goes through the tool, the page "This app does not work"
# and what it says that Datapavan saw (ADR 0073, scripts/app-account.sh). Nothing is left running, and the tool is uninstalled.
#
#   scripts/verify-chain-off.sh [path/to/Datapavan-Advanced-debug.apk]
# shellcheck source=scripts/chain-check.sh
. "$(dirname "${BASH_SOURCE[0]}")/chain-check.sh"
# shellcheck source=scripts/app-account.sh
. "$ROOT/scripts/app-account.sh"

# The screens in English, as every step below reads them.
adb shell cmd locale set-app-locales "$PKG" --locales en-US >/dev/null 2>&1 || true
# First, while nothing else has passed: it counts an app's places. It ends with the VPN off and on again.
account_of_four_servers
grep -q "log-retention 1 set" <<<"$(dump log-retention 1)" || fail "the log's retention was not set"
grep -q 'activity-read true' <<<"$(dump activity-read)" || fail "the tracker of the apps' states did not read"
# The tool's own row while it is not chained (the proxy record's unit D, R10; audit-D m14): no chain is on, and the test tool
# still counts as a tool, by debug builds' rule alone (its package under this project's own prefix). Its own connection shows in
# "Now" there only, for its window; the log keeps no address of it; with the switch on, it does.
within 30 chain_off_read ||
    fail "the tools were not read again with the chain off, or the test tool is no tool by the debug rule: $(dump | sed 's/^ *//' | grep '^proxy-tools')"
dump log-flush >/dev/null
records=$(tool_records)
own_logged=$(grep -cF "$HOST:$OWN_PORT " <<<"$records" || true)
stripped=$(stripped_records "$records")
flows_before=$(tool_flows_to "$HOST:$OWN_PORT")
open_own || fail "the test tool, not chained, did not open its own connection"
new_tool_flow_to "$HOST:$OWN_PORT" "$flows_before" || fail "the debug engine kept no new flow of the tool, not chained, to $HOST:$OWN_PORT"
# Its place, at the test server's address, shown there only: a tool not chained that the debug rule did not count, or
# whose window the engine did not keep, would show it in full.
own_shown_only() {
    local at
    at=$(places_at "$(tool_places)" "$HOST")
    [ -n "$at" ] && [ -z "$(awk '$2 != "v"' <<<"$at")" ]
}
within 10 own_shown_only || fail "the tool's own connection, not chained, is not shown there only, for its window: $(tool_places | tr '\n' ';')"
grep -q " tool=0 through-tool=0 " <<<"$(activity_line "$TOOL_UID")" || fail "the live view marks the tool as chained: $(activity_line "$TOOL_UID")"
tool_screen=$(now_row "$TOOL" "$SCREENS/tool-unchained.xml" "$HOST" tool-live-only)
adb shell input keyevent KEYCODE_BACK
for line in tool-unchained tool-live-only "place $HOST"; do
    grep -qx "$line" <<<"$tool_screen" || fail "\"Now\" does not show the tool, not chained, as such ($line): $(tr '\n' ';' <<<"$tool_screen" | cut -c1-800)"
done
! grep -qx tool <<<"$tool_screen" || fail "\"Now\" shows the tool, not chained, as the chain's"
# Its window after it ends is the engine's tests' to prove (tests 1, 4 and 5): the place it shares with the tool's
# earlier connections to that address stays for theirs too, so no check here could fail for its own.
close_own || fail "the test tool did not close its own connection"
dump log-flush >/dev/null
records=$(tool_records)
[ "$(grep -cF "$HOST:$OWN_PORT " <<<"$records" || true)" -eq "$own_logged" ] ||
    fail "with the switch off, the log holds where the tool, not chained, connected for itself"
[ "$(stripped_records "$records")" -gt "$stripped" ] || fail "the log holds no new record of the tool's own connection: the check proves nothing"
grep -q "log-destinations on" <<<"$(dump log-destinations on)" || fail "the switch \"Log where apps connect ...\" was not turned on"
sleep 2
open_own || fail "the test tool, not chained, did not open its own connection again"
close_own || fail "the test tool did not close its own connection"
dump log-flush >/dev/null
[ "$(grep -cF "$HOST:$OWN_PORT " <<<"$(tool_records)" || true)" -gt "$own_logged" ] ||
    fail "with the switch on, the log does not hold where the tool, not chained, connected for itself"
grep -q "log-destinations off" <<<"$(dump log-destinations off)" || fail "the switch \"Log where apps connect ...\" was not turned off again"
adb shell am force-stop "$TOOL"
echo "ok: the tool, not chained, counted by its package alone in a debug build: its own connection shown there only, for its window, and logged with its address only with the switch on"

# An app left out of the tunnel (ADR 0041), chosen on the screen as a user would: the network part sets its tunnel up
# again, the app still reaches the server, and the network part sees no new traffic of it. Taken back, the network part
# sees it again. Whichever way the setup went, a new engine (the apps left out changed, so Android brings up a new VPN
# network, ADR 0044, unit 12b) or the running one keeping its flows, only a flow that was not there before
# counts, by its protocol, the app's end and the destination, so that a UDP socket reused toward another
# destination counts too.
workload_flows_now() { flows | grep " $WORKLOAD_UID " || true; }
# The workload's flows now that were not among $1.
new_workload_flows() {
    local now
    now=$(workload_flows_now)
    awk 'NR == FNR { seen[$1 " " $2 " " $3] = 1; next } NF && !(($1 " " $2 " " $3) in seen)' <(printf '%s\n' "$1") <(printf '%s\n' "$now")
}
workload_reaches() {
    local before
    before=$(workload_log | grep -c "^tcp $HOST:$PORT pong$" || true)
    start_w -n "$WORKLOAD/.WorkActivity" --es tcp "$HOST:$PORT" >/dev/null
    for _ in $(seq 1 20); do [ "$(workload_log | grep -c "^tcp $HOST:$PORT pong$" || true)" -gt "$before" ] && return 0; sleep 1; done
    return 1
}
# A change of the list is made at its end, "Done", or as the screen is left (ADR 0041, amended on 2026-12-22): the app's own start
# would else race with it (Android 14, CI run 51209061008).
left_out_made() { adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" </dev/null | tr -d '\r' | grep_whole -q '^ *left-out-turn none waits false$'; }
left_out_done() {
    # The button that opened the list, above it.
    scroll_to_top
    scroll_to "Done" && tap_text "Done" || fail "the list of apps to leave out has no Done"
    # No app goes through the tool here, so the change waits until every app has been quiet for some seconds, the emulator's own
    # among them: where they are not, by the user's own word on the screen.
    if ! within 30 left_out_made; then
        echo "  no quiet moment within 30 s: \"Change it now\""
        scroll_to_top
        scroll_to "Change it now" && tap_text "Change it now" || left_out_made || fail "the screen offers no \"Change it now\" while the change waits"
        within 10 left_out_made || fail "the change of the apps left out was not made"
    fi
}
start_w -n "$PKG/$NETWORK_SCREEN" >/dev/null
seen=$(workload_flows_now)
tap_text "Choose apps to leave out" || fail "the screen has no button to leave apps out"
tap_text "Datapavan workload" || fail "the workload app is not in the list of apps to leave out"
left_out_done
within 25 vpn_up || fail "the network part's tunnel did not come back after an app was left out: $VPN_READ"
scroll_to_top
scroll_to "1 app is left out." || fail "the screen does not say that one app is left out"
workload_reaches || fail "the app left out did not reach the server"
fresh=$(new_workload_flows "$seen")
[ -z "$fresh" ] || fail "the network part still saw the left-out app's traffic: $(head -3 <<<"$fresh" | tr '\n' ';')"
echo "ok: an app left out on the screen reaches the server without the network part seeing it"
seen=$(workload_flows_now)
scroll_to_top
scroll_to "Choose apps to leave out" && tap_text "Choose apps to leave out" || fail "the screen has no button to open the list again"
tap_text "Datapavan workload" || fail "the workload app could not be taken back"
left_out_done
within 25 vpn_up || fail "the network part's tunnel did not come back after the app was taken back: $VPN_READ"
scroll_to_top
scroll_to "No app is left out." || fail "the screen does not say that no app is left out"
workload_reaches || fail "the app taken back did not reach the server"
for _ in $(seq 1 10); do [ -n "$(new_workload_flows "$seen")" ] && break; sleep 1; done
[ -n "$(new_workload_flows "$seen")" ] || fail "the network part did not see the app's traffic after it was taken back"
echo "ok: taken back, the app passes through the network part again"

# The chain on for the profile's step, which reads a chained app's flows. The tool is set up on the screen as a user does it, the
# workload app is chosen and the switch turns the chain on, and its request goes through the tool.
tool_without_password
screen_says "$SWITCH" || fail "the chain screen did not offer the test tool for the profile's step"
scroll_to_top
tool_takes_password --es map "network.test=$HOST"
reopen_screen
screen_says "$SWITCH" || fail "the chain screen did not offer the test tool again for the profile's step"
# The app is chosen again: left out of the tunnel above, it was no longer the chain's, and taking it back did not make it
# so (the first Android 15 run of this step, 2026-11-30).
scroll_to_top
choose "Only the apps I choose" || fail "the chain screen did not take the choice of apps again"
for _ in $(seq 1 15); do screen_has "Datapavan workload" && break; sleep 1; done
choose "Datapavan workload" || fail "the workload app could not be chosen again for the profile's step"
scroll_to_top
choose "$SWITCH" || fail "the chain's switch did not turn on again for the profile's step"
# The network part hands the chain to the engine after the tap, as it does at the first turn on, which waits too: the
# workload app's request is made again until the tool is asked for it.
chained_again() {
    local asked
    asked=$(tool_log | grep -c "^connect $HOST $PORT$" || true)
    grep -q "^tcp $HOST:$PORT pong$" <<<"$(work --es tcp "$HOST:$PORT")" &&
        [ "$(tool_log | grep -c "^connect $HOST $PORT$" || true)" -gt "$asked" ]
}
within 30 chained_again || fail "with the chain on again, the workload app's request did not go through the tool"
echo "ok: the chain is on again, the workload app's request going through the tool"
account_beside_the_tool

# ADR 0047's profile (W9, part 3; ADR 0046 decision 3, ADR 0052 R3), turned on while the tunnel runs with "Log where apps
# connect ..." stored on (the audit's critical 1): the switch is handed as off at once, so that no chained destination is
# in the live view, its dump lines or the network part's own lines in Android's log; the test tool's own connection is in
# "Now" under the tool's row, and gone after a screen-off and on.
grep -q "log-destinations on" <<<"$(dump log-destinations on)" || fail "the switch \"Log where apps connect ...\" could not be turned on"
switch_in_effect() { grep -qE "^ *log-switch $1 stored $2$" <<<"$(dump)"; }
within 10 switch_in_effect on on || fail "the switch is not on before the profile: $(dump | grep -E '^ *log-switch' || echo none)"
profile_while_running "$PKG" on || fail "the profile could not be turned on in the running network process"
within 15 switch_in_effect off off || fail "turned on while the tunnel runs, the profile did not hand the switch as off: $(dump | grep -E '^ *log-switch' || echo none)"
# The network part's lines from here on: main cleared, and the other buffers read from this time.
profile_mark=$(log_mark)
clear_log
open_own || fail "under the profile the test tool did not open its own connection"
ask_through_tool "$HOST:$PORT"
grep -q 'activity-read true' <<<"$(dump activity-read)" || fail "the tracker of the apps' states did not read"
[ -n "$(places_at "$(tool_places)" "$HOST")" ] || fail "under the profile \"Now\" does not show where the tool connects for itself: $(tool_places | tr '\n' ';')"
chained=$(activity_line "$WORKLOAD_UID")
grep -q " through-tool=1 places=0 " <<<"$chained" || fail "under the profile with the switch stored on, the live view keeps a destination of the chained app: $chained"
network_pid=$(adb shell pidof "$PKG:network" </dev/null | tr -d '\r' || true)
! grep -qF "$HOST" <<<"$(adb logcat -d -T "$profile_mark" --pid="$network_pid" </dev/null | tr -d '\r')" ||
    fail "under the profile the network part's own lines in Android's log name the server's address"
close_own || fail "the test tool did not close its own connection"
screen_off_on
no_tool_place() { [ -z "$(places_at "$(tool_places)" "$HOST")" ]; }
within 10 no_tool_place || fail "after the screen-off and on under the profile, the tool's places stayed in \"Now\": $(tool_places | tr '\n' ';')"
profile_while_running "$PKG" off || fail "the profile could not be turned off in the running network process"
dump log-destinations off >/dev/null
# The chain off again through its switch, as the steps before the profile's left it for the next check.
start_w -n "$PKG/$NETWORK_SCREEN" >/dev/null
scroll_to_top
scroll_to "$SWITCH" || fail "the chain's switch is not on the screen after the profile's step"
switch_off() { ! marked "$SWITCH"; }
switch_off || tap_text "$SWITCH" || fail "the chain's switch could not be tapped after the profile's step"
within 10 switch_off || fail "the chain's switch did not turn off after the profile's step"
echo "ok: under the profile the switch stored on is handed as off at once, no chained destination shows, and the tool's own connection is in \"Now\" until the screen turns off"
no_crash_since "$run_mark" || fail "$(crash_said $? verify-chain-off.sh "$PKG")"
echo "ok: no crash"
echo "== chain-off check passed"
