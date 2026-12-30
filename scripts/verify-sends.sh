#!/usr/bin/env bash
# End-to-end check of what Datapavan Advanced says of an app's sending (ADR 0061, decisions 1 to 4), on an emulator only: how much of
# it went to which kind of destination, in "Now" and in the app's history, and today beside the days before it, with what is marked.
# The app is adb's shell (UID 2000), which came with the emulator, so that with the clock moved on, where that is needed, its days can
# be compared, and which nobody uses, so that what it sends is sent in the background. It sends amounts that this script chose, for real, through the tunnel, to a
# server on this computer that takes them and answers nothing (scripts/sends-lab.py): a tracker's name and another one, each in a
# TLS hello as an app's own connection says it, and an address with no name. Nothing reaches a tracker. The days before today are
# made up, by a command of debug builds alone (LogFill), and lie in the log as real ones do. The check:
#   1. "Now" and the history each say how much went to the tracker's kind, to the other name and to no name, within 5 %; with
#      six earlier days that count nothing is marked, and the page says "6 so far";
#   2. with a seventh the first 12 kB to a kind of tracker are marked, in the history and on the row in "Now", and nothing else is;
#   3. a day of 9 kB before, and 9 kB today, are not marked; 900 kB more today are, with "at most 9 kB" beside them;
#   3b. the last seven days (ADR 0069) say for how many hours Datapavan saw anything and what was sent in each state, without today; with 7 days
#      kept there is no such week, and the page says why;
#   4. of 200,000 connections in the log the comparison is made, and it says how long the days' first and second reading take;
#   5. under "Keep nothing on this phone" no day is compared.
#
# It installs Advanced's debug build from where Gradle puts it, and no other:
#
#   scripts/verify-sends.sh
#
# SENDS_ROWS sets how many connections step 4 puts into the log (200000).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PKG=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
APP=com.android.shell
APP_UID=2000
HOST=10.0.2.2
# A name of the εxodus list with one kind, analytics, whose company is not Android's; and one that no list has.
TRACKER=api.mixpanel.com
OTHER=files.sends.example
ROWS=${SENDS_ROWS:-200000}
PIN=4826
CODE=482615
VALUES="$ROOT/android/network/src/main/res/values"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

is_emulator || {
    echo "verify-sends.sh runs on an emulator only: it fills the connection log with made-up days" >&2
    exit 2
}
SINK=""
CLOCK_MOVED=""
PIN_SET=""
SCREENS=$(mktemp -d)
# Its dumps of the screens, which a failure keeps (adb-ui.sh's keep_evidence).
CHECK_DUMPS=$SCREENS
cleanup() {
    rm -rf "$SCREENS"
    adb shell rm -f /data/local/tmp/sends.bin >/dev/null 2>&1 || true
    adb shell appops set "$PKG" GET_USAGE_STATS default >/dev/null 2>&1 || true
    adb shell svc power stayon false >/dev/null 2>&1 || true
    adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
    [ -z "$PIN_SET" ] || adb shell locksettings clear --old "$PIN" >/dev/null 2>&1 || true
    if [ -n "$CLOCK_MOVED" ]; then
        adb shell su 0 date "@$(date +%s)" >/dev/null 2>&1 || true
        adb shell settings put global auto_time 1 >/dev/null 2>&1 || true
    fi
    [ -z "$SINK" ] || kill "$SINK" 2>/dev/null || true
}
check_evidence_on cleanup
# It reads the connection log of the device's day: that day must not end while it runs.
check_day_guard

fail() {
    check_failed "$*"
    echo "SENDS CHECK FAILED: $*" >&2
    adb logcat -d -b crash 2>/dev/null | tail -40 >&2 || true
    exit 1
}

network_dump() {
    adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" "$@" </dev/null | tr -d '\r' | sed 's/^ *//'
}
# One of the dump's commands $2..., whose answer must hold the line $1.
asked() {
    local answer want=$1
    shift
    answer=$(network_dump "$@") || return 1
    grep -qxE "$want" <<<"$answer" || {
        echo "  $*: $(grep "^${1%%-*}-" <<<"$answer" | tr '\n' ';' | cut -c1-300)" >&2
        return 1
    }
}

# The device's local day, as days since 1970.
local_day() {
    python3 -I -c 'import sys; s, z = int(sys.argv[1]), sys.argv[2]; o = (1 if z[0] == "+" else -1) * (int(z[1:3]) * 3600 + int(z[3:5]) * 60); print((s + o) // 86400)' \
        "$(adb shell date +%s </dev/null | tr -d '\r')" "$(adb shell date +%z </dev/null | tr -d '\r')"
}

# Sends $1 bytes to the server in one connection that names $2 in its hello, or nothing for "-"; they arrived whole.
send() {
    local before
    before=$(wc -l <"$SCREENS/sink.log")
    python3 -I "$ROOT/scripts/sends-lab.py" send "$1" "$2" "$SCREENS/sends.bin"
    adb push "$SCREENS/sends.bin" /data/local/tmp/sends.bin >/dev/null
    timeout 60 adb shell "nc -w 10 $HOST $PORT </data/local/tmp/sends.bin" </dev/null >/dev/null || true
    arrived() { [ "$(wc -l <"$SCREENS/sink.log")" -gt "$before" ]; }
    within 20 arrived || fail "nothing of the $1 bytes for $2 arrived"
    [ "$(tail -1 "$SCREENS/sink.log")" = "$1" ] || fail "of $1 bytes for $2, $(tail -1 "$SCREENS/sink.log") arrived"
}

# What was sent is told with its state and lies in the log.
told() {
    sleep 4
    asked 'activity-read true' activity-read || fail "the tracker did not read the states"
    asked 'log-flushed' log-flush || fail "the log did not take the engine's records"
}

# The log with $1 earlier days that count and today, which counts too, and nothing else; $2... is what was sent on the day three days ago.
days_before() {
    local count=$1 day today
    shift
    today=$(local_day)
    asked 'log-wiped true' log-wipe || fail "the log could not be wiped"
    asked 'log-retention 30 set' log-retention 30 || fail "retention could not be set to 30 days"
    for day in $(seq $((today - count)) "$today"); do
        if [ "$day" = $((today - 3)) ]; then
            asked "log-sends $day hours 6 sends $#" log-sends "$day" 6 "$@" || fail "no made-up day $day"
        else
            asked "log-sends $day hours 6 sends 0" log-sends "$day" 6 || fail "no made-up day $day"
        fi
    done
}

# Reads the page shown whole into $SCREENS/$1.N.xml, from its top down by half screens, until one shows nothing new.
page() {
    local n file last=""
    rm -f "$SCREENS/$1".*.xml
    scroll_to_top
    for n in 01 02 03 04 05 06 07 08 09 10 11 12; do
        file="$SCREENS/$1.$n.xml"
        within 20 dump_screen || fail "the screen could not be read"
        adb shell cat "$DUMP" </dev/null >"$file"
        if [ -n "$last" ] && cmp -s "$file" "$last"; then
            rm "$file"
            break
        fi
        last=$file
        drag_up
    done
}
# The page $1's sentences that are the string $2, as numbers (sends-lab.py).
says() { python3 -I "$ROOT/scripts/sends-lab.py" says "$VALUES" "$2" "$SCREENS/$1".*.xml; }
# The page $1 says the string $2, with an amount within 5 % of $3, which is its last number.
says_about() {
    local said
    said=$(says "$1" "$2") || fail "$1 does not say $2, which is to be about $3 bytes"
    python3 -I -c 'import sys; want = int(sys.argv[1]); said = [int(l.split()[-1]) for l in sys.argv[2].splitlines()]; sys.exit(0 if any(abs(s - want) <= 0.05 * want for s in said) else 1)' "$3" "$said" ||
        fail "$1 says $2 of $(tr '\n' ' ' <<<"$said")bytes, not within 5 % of $3"
}
says_not() {
    local said
    said=$(says "$1" "$2") || return 0
    fail "$1 says $2 ($said), and is not to"
}
says_this() {
    local said
    said=$(says "$1" "$2") || said=""
    [ "$said" = "$3" ] || fail "$1 says $2 as '$(tr '\n' ';' <<<"$said")', not as '$3'"
}

# The app's row in "Now", read whole into the page $1.
now_page() {
    local read
    read=$(network_now "$PKG" "$APP" "$SCREENS/now.xml")
    grep -qx row <<<"$read" || fail "\"Now\" has no row of the shell: $(tr '\n' ';' <<<"$read" | cut -c1-600)"
    page "$1"
}
history_shown() { screen_has "History of"; }
read_whole() { ! says "$1" past_reading >/dev/null; }
# The app's history of today, opened by its row in "Now".
history_open() {
    network_now "$PKG" "$APP" "$SCREENS/now.xml" >/dev/null
    tap_holding "$APP" || fail "no row of the shell to tap in \"Now\""
    within 15 history_shown || fail "the shell's history did not open"
}
# The same, read whole into the page $1 once the other days are read.
history_page() {
    history_open
    for _ in 1 2 3 4 5; do
        page "$1"
        if read_whole "$1"; then break; fi
    done
    read_whole "$1" || fail "the other days were not read"
    says "$1" past_title >/dev/null || fail "the shell's history compares no days"
}

echo "== What an app sent, by kind and beside other days, on $(adb shell getprop ro.product.model </dev/null | tr -d '\r'), Android $(adb shell getprop ro.build.version.release </dev/null | tr -d '\r')"
: >"$SCREENS/sink.log"
python3 -I "$ROOT/scripts/sends-lab.py" sink "$SCREENS/sink.log" >"$SCREENS/sink.ready" &
SINK=$!
ready() { grep -q '^ready [0-9]' "$SCREENS/sink.ready"; }
within 10 ready || fail "the server on this computer did not start"
PORT=$(sed -n 's/^ready //p' "$SCREENS/sink.ready")

# The shell has to be older than the days compared: Android compares none from before an app's installation. An emulator's first boot
# is the date of its own apps on some images (Android 15's, run 52125395504), and that was minutes ago. Then its clock goes 40 days on,
# before Datapavan is installed, and back at the end.
installed_s() {
    local at
    at=$(adb shell dumpsys package "$APP" </dev/null | tr -d '\r' | sed -n 's/^.*firstInstallTime=\([-0-9]* [:0-9]*\).*/\1/p' | sed -n 1p)
    # Told in the device's zone.
    python3 -I -c 'import datetime, sys; print(int(datetime.datetime.strptime(" ".join(sys.argv[1:]), "%Y-%m-%d %H:%M:%S %z").timestamp()))' "$at" "$(adb shell date +%z </dev/null | tr -d '\r')"
}
since=$(installed_s)
[[ $since =~ ^[0-9]+$ ]] || fail "the emulator does not say since when it has its shell: '$since'"
if [ $(($(adb shell date +%s </dev/null | tr -d '\r') - since)) -lt $((31 * 86400)) ]; then
    CLOCK_MOVED=1
    adb shell settings put global auto_time 0 </dev/null
    adb shell su 0 date "@$(($(date +%s) + 40 * 86400))" </dev/null >/dev/null || true
    [ $(($(adb shell date +%s </dev/null | tr -d '\r') - since)) -gt $((39 * 86400)) ] || fail "the emulator's clock was not moved: $(adb shell date </dev/null)"
    # What Android had planned for these days begins now.
    sleep 10
fi
echo "  the shell is on this emulator since $(date -u -d "@$since" +%F), and its day is $(adb shell date +%F </dev/null | tr -d '\r')"
run_mark=$(log_mark)

(cd "$ROOT" && adb install -r android/app/build-advanced/outputs/apk/debug/app-debug.apk) >/dev/null
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
profile_off "$PKG"
sdk_below 37 || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK </dev/null
adb shell appops set "$PKG" GET_USAGE_STATS allow </dev/null
adb shell svc power stayon true </dev/null
adb shell input keyevent KEYCODE_WAKEUP </dev/null
adb shell wm dismiss-keyguard </dev/null >/dev/null 2>&1 || true
start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
tunnel_up() { vpn_is_up "$PKG"; }
within 25 tunnel_up || fail "the network part's tunnel did not come up: $VPN_READ"
routes_settled "$PKG" || fail "the tunnel's routes were not made whole"
echo "ok: the tunnel is up, with usage access"

days_before 6
send 12000 "$TRACKER"
send 40000 "$OTHER"
send 30000 -
told
now_page now-1
says_about now-1 split_analytics 12000
says_about now-1 split_other 40000
says_about now-1 split_no_name 30000
says now-1 split_background >/dev/null || fail "\"Now\" does not say that the shell sent it in the background"
says_not now-1 split_in_use
says_not now-1 past_today_analytics
echo "ok: \"Now\" says how much of what an app sent in the background went to analytics trackers, to another name and to none"
history_page history-1
says_about history-1 split_analytics 12000
says_about history-1 split_other 40000
says_about history-1 split_no_name 30000
says_about history-1 past_today 82000
says_about history-1 past_today_analytics 12000
says_this history-1 past_learning 6
says_not history-1 past_marked
echo "ok: the history says the same, and with six days that count marks nothing: \"6 so far\""

asked "log-sends [0-9]+ hours 6 sends 0" log-sends $(($(local_day) - 7)) 6 || fail "no seventh day"
# What was read of the days goes with the choice of a retention.
asked 'log-retention 30 set' log-retention 30 || fail "retention could not be set"
history_page history-2
says history-2 past_marked >/dev/null || fail "with seven days that count, a first 12 kB to a kind of tracker is not marked"
says_about history-2 past_today_analytics 12000
says_this history-2 past_nothing_there 7
says_not history-2 past_learning
says history-2 past_not_marked >/dev/null || fail "what is not marked stands under the mark's heading, with none of its own"
# How days are compared opens by one tap, and is not said before it; what a mark does not mean stands in sight.
says history-2 past_mark_means >/dev/null || fail "the history does not say what a mark does not mean"
says_not history-2 past_rule
tap_text "How days are compared" || fail "the history has no button that tells how days are compared"
page history-2-how
says history-2-how past_rule >/dev/null || fail "the button does not open how days are compared"
says history-2-how past_limits >/dev/null || fail "the button does not open the limits of the marks"
# The row's marks are read after the row shows.
for _ in 1 2 3; do
    now_page now-2
    if says now-2 past_today_analytics >/dev/null; then break; fi
done
says_about now-2 past_today_analytics 12000
says now-2 past_marked >/dev/null || fail "\"Now\" does not call the mark on the shell's row one"
says_not now-2 past_today
says_not now-2 past_today_off
echo "ok: with a seventh, the first 12 kB to analytics trackers are marked, in the history and in \"Now\", and nothing else is"

days_before 7 "$APP_UID:9000:background:$TRACKER"
send 9000 "$TRACKER"
told
history_page history-3
says_about history-3 past_today_analytics 9000
says_not history-3 past_marked
send 900000 "$TRACKER"
told
asked 'log-retention 30 set' log-retention 30 || fail "retention could not be set"
history_page history-4
says history-4 past_marked >/dev/null || fail "909 kB to a kind of tracker that had 9 kB in a day are not marked"
says_about history-4 past_today_analytics 909000
says_about history-4 past_most 9000
echo "ok: 9 kB on a day after one of 9 kB are not marked, and 909 kB are, with the 9 kB beside them"

# The page of the last seven days (ADR 0069): seven days that are over with six hours each, and what was sent on one of them in each state.
week_open() {
    adb shell am start -n "$PKG/$NETWORK_SCREEN" --activity-clear-top --ez now true </dev/null >/dev/null
    within 15 has_id now || fail "\"Now\" did not open"
    tap_text "The last seven days" || fail "\"Now\" has no button to the last seven days"
    within 15 has_id week || fail "the page of the last seven days did not open"
}
# Fourteen earlier days: the one with the sends has eleven before it, so that something could be marked.
days_before 14 "$APP_UID:9000:background:$TRACKER" "$APP_UID:4000000:notification:$OTHER"
send 700000 "$TRACKER"
told
week_open
for _ in 1 2 3 4 5; do
    page week-1
    if ! says week-1 week_reading >/dev/null; then break; fi
done
says_this week-1 week_seen_hours 42
says_about week-1 week_background 9000
says_about week-1 week_notification 4000000
says week-1 week_new_none >/dev/null || fail "the week does not say that no day of it is marked"
says week-1 week_not_spy >/dev/null || fail "the week does not say that it is no check for spying apps"
grep -qh 'text="Analytics trackers: on 1 day"' "$SCREENS"/week-1.*.xml || fail "the week does not say on how many days the shell sent to analytics trackers"
echo "ok: the last seven days say 42 hours, and what the shell sent in the background and with a notification on one of them, today's 700 kB not among it"
days_before 14 "$APP_UID:12000:background:$TRACKER"
week_open
for _ in 1 2 3 4 5; do
    page week-3
    if ! says week-3 week_reading >/dev/null; then break; fi
done
says week-3 week_new_marked >/dev/null || fail "a first 12 kB to a kind of tracker, three days ago, are not among what is new"
says_not week-3 week_new_none
echo "ok: a day that is marked stands under what is new"
asked 'log-retention 7 set' log-retention 7 || fail "retention could not be set to 7 days"
week_open
page week-2
says week-2 week_needs_30 >/dev/null || fail "with 7 days kept, the page does not say why there is no week"
says_not week-2 week_seen_hours
asked 'log-retention 30 set' log-retention 30 || fail "retention could not be set"
echo "ok: with 7 days kept there is no week, and the page says why"

days_before 7
# No screen of Datapavan's reads the days meanwhile: "Now" does as it opens.
adb shell input keyevent KEYCODE_HOME </dev/null
asked 'log-fill started' log-fill "$ROWS" "$APP_UID" || fail "the log was not filled"
filled() {
    FILLED=$(network_dump log-fill-result | sed -n 's/^log-fill done //p')
    [ -n "$FILLED" ]
}
within 900 filled || fail "the log was not filled: $(network_dump log-fill-result | grep '^log-fill')"
grep -q ' failures 0$' <<<"$FILLED" || fail "the log failed while it was filled: $FILLED"
# Reads every day kept, as the opt-in notice does and then as "Now" does twice, and leaves in DAYS_READ what it found and each time in milliseconds
# (`log-days-time`, LogFill.kt).
days_read() {
    asked 'log-days-time started' log-days-time || fail "the days were not read"
    timed() {
        DAYS_READ=$(network_dump log-days-time-result | sed -n 's/^log-days-time done //p')
        [ -n "$DAYS_READ" ]
    }
    within 180 timed || fail "the days were not read within 180 s"
}
for reading in "first reading, which counts every connection," "second reading, which reads each day's sums,"; do
    days_read
    read -r found once _ now _ next _ held <<<"$DAYS_READ"
    [ "$found" = days ] || fail "the days of a log with $ROWS connections were not read: $DAYS_READ"
    [ "$held" -ge 30 ] || fail "\"Now\" read $held days of a log that keeps 30: $DAYS_READ"
    echo "fact: a log with ${FILLED%% failures*}: the $reading took $once ms on this emulator, \"Now\"'s first look $now ms and the one a minute later $next ms"
done
send 1000 -
told
history_page history-5
# Each earlier day has a 29th of them, of 1,000 bytes each.
says_about history-5 past_most $((ROWS / 29 * 1000))
echo "ok: the days of a log with that many connections are compared"

# The switch asks for a code, whose key hangs on the phone's screen lock (scripts/verify-profile.sh checks both).
adb shell locksettings set-pin "$PIN" </dev/null >/dev/null
PIN_SET=1
profile_while_running "$PKG" on || fail "\"Keep nothing on this phone\" was not taken"
start_w -n "$PKG/$NETWORK_SCREEN" --activity-clear-top >/dev/null
within 15 has_id lock-set-code || fail "\"Keep nothing on this phone\" asked for no code"
tap_id lock-set-code || fail "no field for the code"
adb shell input text "$CODE" </dev/null
tap_id lock-set-again || fail "no second field for the code"
adb shell input text "$CODE" </dev/null
adb shell input keyevent KEYCODE_ESCAPE </dev/null >/dev/null 2>&1 || true
tap_id lock-set-save || fail "no button to set the code"
within 20 gone_id lock-set-code || fail "the code was not set"
# What "Now" holds of this run stays until the screen next goes off (ADR 0047), so it tells that the row was read; the days are gone.
send 50000 "$TRACKER"
sleep 4
now_page now-6
says now-6 split_analytics >/dev/null || fail "\"Now\" does not show what the shell sent under \"Keep nothing on this phone\""
says_not now-6 past_today_analytics
says_not now-6 past_today
says_not now-6 now_marked_yesterday
adb shell am start -n "$PKG/$NETWORK_SCREEN" --activity-clear-top --ez now true </dev/null >/dev/null
within 15 has_id now || fail "\"Now\" did not open for all apps"
! scroll_to "The last seven days" || fail "under \"Keep nothing on this phone\" \"Now\" offers the last seven days"
history_open
page history-6
says history-6 past_keep_nothing >/dev/null || fail "the history does not say that nothing is compared under \"Keep nothing on this phone\""
says_not history-6 past_marked
says_not history-6 past_today
days_read
read -r found _ _ _ _ _ _ held <<<"$DAYS_READ"
[ "$found" = none ] && [ "$held" = 0 ] || fail "under \"Keep nothing on this phone\" the days are read: $DAYS_READ"
echo "ok: under \"Keep nothing on this phone\" no day is compared"
no_crash_since "$run_mark" || fail "$(crash_said $? verify-sends.sh "$PKG")"
echo "ok: no crash"
echo "== What an app sent, by kind and beside other days: passed"
