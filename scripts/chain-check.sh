#!/usr/bin/env bash
# What the two checks of the chain share (verify-chain.sh, verify-chain-off.sh), sourced by both: the test server, Datapavan
# Advanced installed afresh with its tunnel up for every app, the test tool listening with a password and the workload app beside
# it, and the hands and eyes on the chain screen and on "Now". One check until 2026-12-26, whose run 51979512863 was cut at the
# shard's 44 minutes on Android 10 with every step passing (docs/ci-flakes.md): two since, each on an emulator of its own.
#
# $1: the APK of Datapavan Advanced's debug build, when it is not the one at Gradle's output path.
# shellcheck disable=SC2034  # what is set here is read by the two checks
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="${1:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
PKG=org.visadahyu.datapavan.advanced
# The network screen in Datapavan Advanced (ADR 0045); debug builds export it for these checks.
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
TOOL=org.visadahyu.datapavan.testtool
WORKLOAD=org.visadahyu.datapavan.workload
TOOL_PORT=10870
# The test tool's STUN server for unit 9b's step, at 127.0.0.1 and 127.0.0.2 on the phone.
STUN_PORT=10871
SHELL_UID=2000
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

is_emulator || { echo "$(basename "$0") runs on an emulator only" >&2; exit 2; }
HOST=10.0.2.2
# The test server, started on ports of this computer found free and held until the check ends
# (scripts/host-ports.sh): NETWORK_TEST_PORT, or a base picked from 8790 up.
# shellcheck source=scripts/host-ports.sh
. "$ROOT/scripts/host-ports.sh"
PASSWORD="$(python3 -I -c 'import secrets;print(secrets.token_urlsafe(15))')"
WORK="$(mktemp -d)"
# The screens' dumps, apart from WORK and its password: a failure keeps them (adb-ui.sh's keep_evidence).
SCREENS=$(mktemp -d)
CHECK_DUMPS=$SCREENS
SERVER=""

cleanup() {
    # The switch and the tool's choice back off, whatever step failed (review D-rest m9): the next run starts from a
    # cleared app all the same.
    if [ -n "${TOOL_UID:-}" ]; then
        dump log-destinations off >/dev/null 2>&1 || true
        dump tool-log "$TOOL" off >/dev/null 2>&1 || true
        dump unchain >/dev/null 2>&1 || true
    fi
    adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
    adb shell am force-stop "$TOOL" >/dev/null 2>&1 || true
    adb uninstall "$TOOL" >/dev/null 2>&1 || true
    adb uninstall "$WORKLOAD" >/dev/null 2>&1 || true
    [ -z "$SERVER" ] || kill "$SERVER" 2>/dev/null || true
    rm -rf "$WORK" "$SCREENS"
}
check_evidence_on cleanup
# It reads the connection log of the device's day: that day must not end while it runs.
check_day_guard
host_server --sentinel "$WORK/sentinel.log" --tool || exit 1
# The tool's own server, which answers a line (unit D, D9), and the port of the request by a name only the tool resolves.
OWN_PORT=$((PORT + 4))
RESIDUAL_PORT=$((PORT + 5))

dump() { adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" "$@" | tr -d '\r'; }
# When the engine's counters began, then its counter at place $1, counting from 1, as the network part's dump prints
# them, from one dump: two reads with another beginning span an engine the network part started afresh, whose
# counters began again at 0 (unit 9b, fix round 2).
counter_since() { dump | awk -v n="$1" '/^ *counters-since /{since=$2} /^ *counters /{sub(/^ *counters /, ""); split($0, c, " ")} END{print since, c[n]}'; }
flows() { dump | sed -n 's/^ *flow //p'; }
tool_log() { tag_log DatapavanTestTool; }
workload_log() { tag_log DatapavanWorkload; }
# Runs a shell command on the device, killing it after $1 seconds: nc -u waits for more answers.
device() {
    local seconds=$1
    shift
    timeout "$seconds" adb shell "$@" 2>&1 | tr -d '\r' || true
}
ping_from_shell() { device 10 "printf 'GET /ping HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n' | toybox nc -w 6 $1 $PORT"; }
# Android 10 (ADR 0058): its resolver's lookups are no app's, and a name only the tool resolves does not resolve.
ANDROID_10=""
if sdk_below 30; then ANDROID_10=1; fi
# What a request through the tool names: network.test, which only the tool resolves, or on Android 10 the test server's
# address.
NAMED=network.test
# The engine's counts of the lookups Android names no app for (encrypted tool plain failed), and of the network's
# resolver's answers.
unnamed_counts() { dump | sed -n 's/^ *dns-unnamed encrypted \([0-9]*\) tool \([0-9]*\) plain \([0-9]*\) failed \([0-9]*\)$/\1 \2 \3 \4/p'; }
network_answers() { dump | sed -n 's/^ *dns-answers .* network \([0-9]*\) .*/\1/p'; }

fail() {
    check_failed "$*"
    echo "CHAIN CHECK FAILED: $*" >&2
    if dump_screen 2>/dev/null; then
        echo "On the screen:" >&2
        adb shell cat "$DUMP" 2>/dev/null | grep -o 'text="[^"]\+"' | head -20 >&2 || true
    fi
    echo "The tool's requests:" >&2
    tool_log | tail -20 >&2 || true
    echo "The flows of the shell and the tool:" >&2
    flows | grep -E " ($SHELL_UID|${TOOL_UID:-x}) " | tail -20 >&2 || true
    echo "the network part's searches for the tool (debug log):" >&2
    search_log | tail -20 >&2 || true
    adb logcat -d -b crash 2>/dev/null | tail -30 >&2 || true
    exit 1
}

# The steps of the network part's searches for the tool, which a debug build logs (Tools.search).
search_log() { tag_log NetworkChain; }

vpn_up() { vpn_is_up "$PKG"; }

"$ROOT/scripts/test-tool/build.sh" >/dev/null
"$ROOT/scripts/workload-app/build.sh" >/dev/null
# The device's time before the install: the log's scans below start from it, and a crash of the app from here on fails
# the check.
run_mark=$(log_mark)
adb install -r "$APK" >/dev/null
# A fresh start: the chain's settings of an earlier run would change what the screen offers.
clear_data "$PKG" || fail "the data of $PKG was not cleared"
adb uninstall "$WORKLOAD" >/dev/null 2>&1 || true
adb install "$ROOT/build/workload-app/workload-app.apk" >/dev/null
WORKLOAD_UID=$(adb shell cmd package list packages -U "$WORKLOAD" | tr -d '\r' | sed -n "s/^package:$WORKLOAD uid:\([0-9]*\)$/\1/p")
[ -n "$WORKLOAD_UID" ] || fail "the workload app did not install"
adb uninstall "$TOOL" >/dev/null 2>&1 || true
adb install "$ROOT/build/test-tool/test-tool.apk" >/dev/null
TOOL_UID=$(adb shell cmd package list packages -U "$TOOL" | tr -d '\r' | sed -n "s/^package:$TOOL uid:\([0-9]*\)$/\1/p")
[ -n "$TOOL_UID" ] || fail "the test tool did not install"
[ -z "$ANDROID_10" ] || NAMED=$HOST

clear_log
adb shell am start-foreground-service -n "$TOOL/.ToolService" --ei port "$TOOL_PORT" \
    --es user datapavan --es password "$PASSWORD" --es map "network.test=$HOST" >/dev/null
for _ in $(seq 1 10); do tool_log | grep_whole -q "^listening" && break; sleep 1; done
tool_log | grep_whole -q "^listening $TOOL_PORT" || fail "the test tool does not listen"

allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
# ADR 0047's switch as a user who answered "No" has it (W9, part 1; adb-ui.sh's profile_off).
profile_off "$PKG"
[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -lt 37 ] || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK
adb shell am force-stop "$PKG"
start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
within 25 vpn_up || fail "the network part's tunnel did not come up: $VPN_READ"
routes_settled "$PKG" || fail "the tunnel's routes were not made whole"
echo "ok: the tunnel is up for every app"

# The screen in front again, as a user brings it back: its search runs again. The search belongs to the screen's start, so
# the screen is opened again only once Android has stopped it, as in verify-tool-port.sh: on CI run 51647120277 (Android
# 10) the screen, brought back one second after Home, was still paused, so it resumed with no new start and never searched.
reopen_screen() {
    adb shell input keyevent KEYCODE_HOME </dev/null
    within 15 activity_stopped "$PKG/$NETWORK_SCREEN" || fail "the network screen did not stop within 15 s of Home"
    start_w -n "$PKG/$NETWORK_SCREEN" >/dev/null
}
# The user's own path, on the chain screen in English. The tool starts without a password; the network part finds it
# and offers its own user name and password, which go into the tool as a user would set them (tool_takes_password).
tool_without_password() {
    local listening
    adb shell cmd locale set-app-locales "$PKG" --locales en-US >/dev/null 2>&1 || true
    listening=$(tool_log | grep -c "^listening" || true)
    adb shell am start-foreground-service -n "$TOOL/.ToolService" --ei port "$TOOL_PORT" --es map "network.test=$HOST" >/dev/null
    for _ in $(seq 1 10); do [ "$(tool_log | grep -c "^listening" || true)" -gt "$listening" ] && break; sleep 1; done
    # Back to the network part as a user comes back to it, which makes it look for the tool again.
    reopen_screen
}
SWITCH="Send apps through Datapavan test tool"
# A search that missed the listening tool is a defect of the network part's, which a user sees as "not answering"
# (docs/ci-flakes.md, "Defects found by flakes"): the check looks once more, so that the rest of the screen
# is still checked, but every second look is a warning on the run and a line in its summary.
searched_again() {
    echo "::warning title=the network part's tool search::$1"
    [ -z "${GITHUB_STEP_SUMMARY:-}" ] || echo "- $(basename "$0"): $1 (a known defect, docs/ci-flakes.md)" >>"$GITHUB_STEP_SUMMARY"
    search_log | grep '^screen: ' | tail -3 | sed 's/^/    /' >&2 || true
}
# Waits for the chain screen's search to offer the tool. The search, and the first password after a fresh
# start (a new Keystore key), take a few seconds: they are waited for before scrolling, or the scroll moves
# the section off the screen before it is drawn. A search that missed the tool leaves "Look again" on the
# screen, which a user would tap; then it is tapped. The search runs again each time the screen comes back
# to the front, and it once missed the tool there, after the screen had first found it (CI, 2026-11-14:
# "ConnectException", then the tool found again a moment later), which took the user name and password off
# the screen.
search_offers_tool() {
    scroll_to_top
    within 30 screen_has "$SWITCH" && return 0
    screen_has "Look again" || return 1
    searched_again "the chain screen's search missed the listening tool; looking again"
    adb shell cat "$DUMP" 2>/dev/null | grep -o 'text="[^"]\+"' | sed -n '5,9p' | sed 's/^/    screen: /' >&2 || true
    echo "    the service's search now: $(dump find-tool | grep -E '^ *tool ' | sed 's/^ *//')" >&2
    tap_text "Look again" || true
    scroll_to_top
    within 30 screen_has "$SWITCH"
}
# True once the screen shows the text $1 from the tool's section, after at most one more search.
screen_says() {
    local try
    for try in 1 2; do
        search_offers_tool || true
        scroll_to "$1" && return 0
        [ "$try" = 2 ] && break
        searched_again "the chain screen did not say \"$1\"; bringing it back to search once more"
        reopen_screen
    done
    return 1
}
# The user name sits just above the password, and either can be at the screen's edge: each is read from
# a dump taken once it is on the screen. A text not found leaves its value empty, for the check below,
# instead of ending the script without a word under pipefail (CI, 2026-11-12).
read_shown() {
    scroll_to "$1" || return 0
    dump_screen || true
    { adb shell cat "$DUMP" | tr -d '\r' | grep -o "text=\"$1[^\"]*\"" | sed "s/^text=\"$1//; s/\"\$//" | head -1; } || true
}
# The user name and password that the screen offers, into `user` and `password`, and the tool started again with them and with the
# extras given. They show while the screen's last search found the tool: if they are missing, the search is run once more, as a
# user would by leaving the screen and coming back. What the screen must offer is unchanged.
tool_takes_password() {
    local try listening
    for try in 1 2; do
        user=$(read_shown "User name: ")
        password=$(read_shown "Password: ")
        [ -n "$user" ] && [ -n "$password" ] && break
        [ "$try" = 2 ] && break
        searched_again "the chain screen showed no user name and password; bringing it back to search once more"
        reopen_screen
        search_offers_tool || true
    done
    [ -n "$user" ] && [ -n "$password" ] || fail "the chain screen offered no user name and password for the tool"
    listening=$(tool_log | grep -c "^listening" || true)
    adb shell am force-stop "$TOOL"
    adb shell am start-foreground-service -n "$TOOL/.ToolService" --ei port "$TOOL_PORT" \
        --es user "$user" --es password "$password" "$@" >/dev/null
    for _ in $(seq 1 10); do [ "$(tool_log | grep -c "^listening" || true)" -gt "$listening" ] && break; sleep 1; done
    [ "$(tool_log | grep -c "^listening" || true)" -gt "$listening" ] || fail "the test tool did not listen again with the password the screen offered"
}
# The state of the row showing exactly the text $1 in the last dump: "chosen", "not chosen" or "absent".
# The row is the element with that text, or the nearest one around it that can be checked or selected.
row_state() {
    adb shell cat "$DUMP" | python3 -I -c '
import sys, xml.etree.ElementTree as ET
text = sys.argv[1]
root = ET.fromstring(sys.stdin.read())
parents = {child: parent for parent in root.iter() for child in parent}
state = "absent"
for node in root.iter("node"):
    if node.get("text") != text:
        continue
    state = "not chosen"
    while node is not None:
        if node.get("checked") == "true" or node.get("selected") == "true":
            print("chosen")
            sys.exit(0)
        if node.get("checkable") == "true":
            break
        node = parents.get(node)
print(state)' "$1"
}
# True when the row showing $1 is on the screen and chosen.
marked() {
    dump_screen || return 1
    [ "$(row_state "$1")" = chosen ]
}
# Taps the row showing $1 until it shows as chosen, and leaves it chosen if it already was. Each try
# looks for the row from the top of the screen, since scroll_to only looks further down and a tapped row
# may move up as the list around it changes. A tap can be lost while the screen moves (CI, 2026-11-13:
# the choice of apps stayed on every app, and the shell, not picked, went through the tool).
choose() {
    local try
    for try in 1 2 3; do
        scroll_to_top
        scroll_to "$1" || { echo "    \"$1\" not found on try $try" >&2; continue; }
        marked "$1" && return 0
        tap_text "$1" || { echo "    \"$1\" could not be tapped on try $try" >&2; continue; }
        for _ in 1 2 3; do
            sleep 1
            marked "$1" && return 0
        done
        echo "    \"$1\" was $(row_state "$1") after the tap of try $try" >&2
    done
    return 1
}
# Runs the workload app once with the extras given, and prints its log lines of that run.
work() {
    local runs
    runs=$(workload_log | grep -c "^done$" || true)
    start_w -n "$WORKLOAD/.WorkActivity" "$@" >/dev/null
    for _ in $(seq 1 "${WORK_WAIT:-30}"); do [ "$(workload_log | grep -c "^done$")" -gt "$runs" ] && break; sleep 1; done
    workload_log | awk -v runs="$runs" '$0 == "done" { done++; next } done == runs'
}
# Opens the tool's own connection to its server, or closes it, and waits for its line.
open_own() {
    local before
    before=$(tool_log | grep -c "^own $HOST $OWN_PORT open$" || true)
    adb shell am start-foreground-service -n "$TOOL/.ToolService" --es own "$HOST:$OWN_PORT" >/dev/null
    for _ in $(seq 1 15); do [ "$(tool_log | grep -c "^own $HOST $OWN_PORT open$" || true)" -gt "$before" ] && return 0; sleep 1; done
    return 1
}
close_own() {
    local before
    before=$(tool_log | grep -c "^own closed$" || true)
    adb shell am start-foreground-service -n "$TOOL/.ToolService" --ez stop-own true >/dev/null
    for _ in $(seq 1 10); do [ "$(tool_log | grep -c "^own closed$" || true)" -gt "$before" ] && return 0; sleep 1; done
    return 1
}
# The picked app asks the tool for $1 (HOST:PORT), and the tool is asked for it: by address, or by name.
ask_through_tool() {
    local asked log
    asked=$(tool_log | grep -c "^connect ${1%:*} ${1##*:}$" || true)
    log=$(work --es tcp "$1")
    grep -q "^tcp $1 pong$" <<<"$log" || fail "the picked app's request for $1 did not get through the tool: $log"
    [ "$(tool_log | grep -c "^connect ${1%:*} ${1##*:}$" || true)" -gt "$asked" ] || fail "the tool was not asked for $1"
}
activity_line() { grep "^activity-app $1 " <<<"$(dump | sed 's/^ *//')" || true; }
# A tool's own places as the dump gives them, one a line (audit-D M5): ADDRESS:PORT, `v` for shown there only or `-`,
# and the name; the places at the address $2 in the lines $1, whatever port they show; the debug engine's flows of the
# tool to the address and port $1, by their app end, which tell the ports apart; and whether it keeps one there now that
# was not among the ends $2 (it keeps 512 flows, the oldest out first, so a count could stand still).
tool_places() { dump | sed 's/^ *//' | awk -v uid="$TOOL_UID" '$1 == "activity-place" && $2 == uid { print $3, $4, $6 }'; }
places_at() { awk -v at="$2" '{ address = $1; sub(/:[0-9]+$/, "", address) } address == at' <<<"$1"; }
tool_flows_to() { flows | awk -v at="$1" -v uid="$TOOL_UID" '$1 == "tcp" && $3 == at && $4 == uid && $5 == "opened" { print $2 }'; }
new_tool_flow_to() { [ -n "$(awk 'NR == FNR { seen[$1] = 1; next } NF && !($1 in seen)' <(printf '%s\n' "$2") <(tool_flows_to "$1"))" ]; }
# Taps the first element tagged $1 ("Now" and the confirmation give their tags as resource ids), scrolling down to it,
# moved up first from the gesture bar when it lies there, and only once it is in the same place in two dumps a second
# apart, at the part of it that its list shows (shown_part): a list still moving after a swipe, or a row that changed
# between the dump and the tap, takes the tap elsewhere (CI run 47075547223, docs/ci-flakes.md). Says on stderr why it
# gave up.
# It scrolls by drag_up's half screens, which do not fling, never by swipe_up: on CI run 48520252798 one swipe_up flung
# "Now" from its top past the tool's row, drawn and expanded, to the list's end, where the link, the row's last line, lay
# just above the screen (the last dump: the row's bottom edge at the list's top, then "What this view cannot see";
# docs/ci-flakes.md), as scroll_to's own swipes once passed a row. Each dump of the search is kept, as
# $SCREENS/tap-TAG.N.xml, for the failure's evidence.
# Defined before now_row, whose pause of "Now" uses it: defined after now_row's first use, as until CI run 50055542414,
# bash found no tap_tag there ("tap_tag: command not found" on Android 12 and 14), and "Now" was never paused.
tap_tag() {
    local bounds previous="" height left top right bottom moved="" step
    for step in $(seq 1 20); do
        has_id "$1" && break
        adb shell cat "$DUMP" >"$SCREENS/tap-$1.$step.xml" 2>/dev/null || true
        drag_up
    done
    height=$(adb shell wm size | tr -d '\r' | sed -n 's/.*x\([0-9]*\)$/\1/p' | tail -1)
    for _ in 1 2 3 4 5 6; do
        has_id "$1" || { echo "tap_tag: no $1 on the screen, after $step dumps down from where it began" >&2; return 1; }
        bounds=$(adb shell cat "$DUMP" | grep -o "resource-id=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 |
            grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' ' | sed 's/ $//')
        [ -n "$bounds" ] || return 1
        read -r left top right bottom <<<"$bounds"
        if [ -z "$moved" ] && [ "$bottom" -gt $((height * 7 / 8)) ]; then
            moved=1
            previous=""
            drag_up
            continue
        fi
        if [ "$bounds" = "$previous" ]; then
            # shellcheck disable=SC2086 # the four numbers are shown_part's arguments
            bounds=$(shown_part $bounds) || { echo "tap_tag: $1 lies outside its list" >&2; return 1; }
            read -r left top right bottom <<<"$bounds"
            adb shell input tap $(((left + right) / 2)) $(((top + bottom) / 2))
            return 0
        fi
        previous=$bounds
        sleep 1
    done
    echo "tap_tag: $1 did not stay in one place over two dumps a second apart (at $bounds, before ${previous:-nowhere})" >&2
    return 1
}
# An app's row in "Now", read on until it ends, or with $3 until the place $3 shows: network_now stops at the row's bytes,
# and a tool's card (unit D's lines on its places and its choice) holds its places below the screen, ordered by their
# bytes, so the place wanted may come after others (on two local runs of 2026-11-27, the tool's connections to three
# encrypted DNS resolvers showed above the test server's address, and a read that stopped at the first place failed).
# Taps the app $1's button for the rest of its places in "Now", whatever count its words give: the network part's own
# exchanges through the tool add places while the check waits (gate2's CI run 50034320316, Android 15: "Show 1 more place"
# became "Show 2 more places", and tap_text, which waits for the exact words to stay, found them nowhere). It is found in
# the app's row on the screen, from the list's top down, by half screens, at most twelve (now-screen.py --more-at), and
# tapped once its bounds are the same in two dumps a second apart, at most five, at the part its list shows; it says on
# stderr why where it gives up. Each dump of the walk down is read after the ones above it, as one list: the tool's row
# can run past a screen, and on CI run 50055542414 (Android 12) the one dump that showed its button showed no package
# of the row's, so a dump read alone told the button as no one's. A dump that shares no line with the one above it
# starts the walk again from itself, said on stderr. The walk's dumps are kept as $SCREENS/more.N.xml.
tap_more_places() {
    # The app's package kept apart: `set -- $at` below gives the positional parameters to the button's bounds, and the
    # read after the move from the bottom edge took the bounds' first number for the package until CI run 50491569822
    # (Android 15 and 12: "the button went from the screen when it was moved up", the button in the moved dump).
    local app=$1 at="" previous="" step bounds height walk=() last="" gap
    more_in_walk() {
        at=$(python3 -I "$ROOT/scripts/now-screen.py" --more-at "${walk[@]}" "$1" 2>"$SCREENS/more.err") || at=""
        gap=$(sed -n 's/^gap //p' "$SCREENS/more.err")
        [ -z "$gap" ] || { echo "  note: tap_more_places: ${last##*/} shares no line with the dump above it: the walk goes on from it" >&2; walk=("$last"); }
    }
    for step in $(seq 0 12); do
        if [ "$step" = 1 ]; then scroll_to_top; walk=(); elif [ "$step" -gt 1 ]; then drag_up; fi
        dump_screen || continue
        last="$SCREENS/more.$step.xml"
        adb shell cat "$DUMP" >"$last" 2>/dev/null || continue
        walk+=("$last")
        more_in_walk "$app"
        [ -z "$at" ] || break
    done
    [ -n "$at" ] || { echo "tap_more_places: no button for more places in $app's row, from the list's top down" >&2; return 1; }
    # The same place read again, the walk's last dump replaced by a fresh one.
    for _ in 1 2 3 4 5; do
        [ "$at" = "$previous" ] && break
        previous=$at
        sleep 1
        dump_screen || continue
        adb shell cat "$DUMP" >"$last" 2>/dev/null || continue
        more_in_walk "$app"
    done
    if [ -z "$at" ] || [ "$at" != "$previous" ]; then
        echo "tap_more_places: $app's button for more places did not stay in one place over 5 dumps a second apart (at ${at:-nowhere}, before ${previous:-nowhere})" >&2
        return 1
    fi
    set -- $at
    # At the bottom edge the gesture bar takes the tap: moved up first by half a screen that does not fling, as tap_tag
    # moves a tag, and read again with the walk.
    height=$(adb shell wm size | tr -d '\r' | sed -n 's/.*x\([0-9]*\)$/\1/p' | tail -1)
    if [ "$4" -gt $((height * 7 / 8)) ]; then
        drag_up
        dump_screen || true
        last="$SCREENS/more.moved.xml"
        adb shell cat "$DUMP" >"$last" 2>/dev/null || true
        walk+=("$last")
        more_in_walk "$app"
        [ -n "$at" ] || { echo "tap_more_places: the button went from the screen when it was moved up from the bottom edge" >&2; return 1; }
        set -- $at
    fi
    bounds=$(shown_part "$@") || { echo "tap_more_places: the button lies outside its list" >&2; return 1; }
    set -- $bounds
    adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}

# A row shows its first five places, and the rest behind its button "Show N more places": on CI run 46052462725 the
# test server's address was the tool's sixth, below five such resolvers, and no scrolling reached it. Where the row
# offers the button and the place has not shown, it is tapped once, and the row read again from the list's top, so
# that the dumps read together are of one list. Up to sixteen steps, the tap or half a screen each, each dump read with
# those before it, as network_now reads its second dump; a row that ended without the place, or is still open after
# them, fails the caller's check, named. The dumps are kept in the files $2 and $2.N, then $2.all and $2.all.N.
# The button is tapped by where it is in the app's row, whatever count it shows (tap_more_places). "Now" is paused while
# the row is read, as a user would before reading a list that moves, and its updates resumed after: it reads the engine
# every second, and the network part's own exchanges through the tool added and reordered the tool's places between two
# dumps, which then shared no line (CI run 50034443557, Android 12: "a dump shares no line with the one before it"), and
# grew the button's count before its tap (gate2's CI run 50034320316). The row is read again from the list's top once
# paused; what it must show is unchanged.
now_paused() { scroll_to_top; tap_tag now-pause && within 10 screen_has "Resume updates"; }
now_resumed() { scroll_to_top; tap_tag now-pause && within 10 screen_has "Pause updates"; }
now_row() {
    local app=$1 file=$2 want=${3:-} also=${4:-} read i more="" expanded="" dumps=("$2") at=$2
    read=$(network_now "$PKG" "$app" "$file")
    if now_paused >&2; then
        dump_screen && adb shell cat "$DUMP" >"$file" 2>/dev/null &&
            read=$(python3 -I "$ROOT/scripts/now-screen.py" "$file" "$app") ||
            echo "  note: $app's row in \"Now\" could not be read again once paused" >&2
    else
        echo "  note: \"Now\" did not pause its updates for the reading of $app's row" >&2
    fi
    for i in $(seq 1 16); do
        [ -n "$want" ] && grep -qxF "place $want" <<<"$read" && { [ -z "$also" ] || grep_whole -qxF "$also" <<<"$read"; } && break
        more=$(sed -n 's/^more-places //p' <<<"$read" | head -1)
        if [ -n "$want" ] && [ -n "$more" ] && [ -z "$expanded" ]; then
            expanded=1
            echo "  note: $app's row in \"Now\" shows its first places only: \"$more\" tapped" >&2
            tap_more_places "$app" >&2 || break
            scroll_to_top
            at=$file.all
            dump_screen && adb shell cat "$DUMP" >"$at" 2>/dev/null || break
            dumps=("$at")
            read=$(python3 -I "$ROOT/scripts/now-screen.py" "${dumps[@]}" "$app") || break
            continue
        fi
        # Not on the screen yet is no end: "Now" may say first when apps were without the VPN, which takes most of a screen
        # (ADR 0044; CI run 51199169896).
        grep -qxE 'open|no-row' <<<"$read" || break
        # Dragged, not flung, so that each dump shares lines with the one before (CI run 46431536100); one that shares
        # none ends the reading, and the caller's check fails with now-screen.py's `gap` in what it prints.
        drag_up
        dump_screen || continue
        adb shell cat "$DUMP" >"$at.$i" 2>/dev/null || continue
        ! cmp -s "$at.$i" "${dumps[-1]}" || break
        dumps+=("$at.$i")
        read=$(python3 -I "$ROOT/scripts/now-screen.py" "${dumps[@]}" "$app") || continue
        if grep -q '^gap ' <<<"$read"; then
            echo "  note: $app's row in \"Now\": a dump shares no line with the one before it" >&2
            break
        fi
    done
    now_resumed >&2 || echo "  note: \"Now\" did not resume its updates after the reading of $app's row" >&2
    printf '%s\n' "$read"
}
tool_records() { dump log-today | sed -n "s/^ *log-record tcp $TOOL_UID //p"; }
stripped_records() { grep -cE '^[0.:]+ ' <<<"$1" || true; }
# True once the tools were read again with no chain's tool among them, the test tool still counted as one.
chain_off_read() { grep -qE "^proxy-tools read=[0-9]+ chosen=- (.* )?$TOOL_UID( |$)" <<<"$(dump | sed 's/^ *//')"; }
