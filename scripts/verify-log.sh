#!/usr/bin/env bash
# End-to-end check of the network part's connection log, milestone W4 (docs/DESIGN.md 13.2, ADR 0037), on an
# emulator only: it sets a screen-lock PIN and locks the screen, which a phone's owner would not want.
# It starts the test server (scripts/network-lab/server.py), carries a TCP and a UDP flow of adb's shell
# (UID 2000) through the network part, has the engine hand over its records at once (a debug command), and checks:
# that the log holds both flows with their bytes; that the database files hold no destination in the
# clear; that the network part's log output names no destination; that an earlier day cannot be opened while the
# phone is locked and can once it is unlocked; that the wipe leaves no file and no key; that over a
# scripted session the shell's bytes in the log are within 5 % of Android's own count (M4's bar), both
# counted as IP packets on the tunnel; that expiry does not wait for traffic (a day past retention is
# never read, and leaves the file when the network part starts again; a shorter retention deletes at once; "none"
# leaves no file and no key); that on the screen a shorter retention asks before it deletes days; and then runs the
# log's model test (LogModel, debug builds) inside the network part.
#
#   scripts/verify-log.sh [path/to/Datapavan-Advanced-debug.apk]
#
# LOG_MODEL_SEED repeats a model run that failed (each run draws a seed and prints it); LOG_MODEL_STEPS
# sets its length (300).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="${1:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
PKG=org.visadahyu.datapavan.advanced
# The network screen in Datapavan Advanced (ADR 0045); debug builds export it for these checks.
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
SHELL_UID=2000
PIN=4826
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

is_emulator || {
    echo "verify-log.sh runs on an emulator only: it sets a PIN and locks the screen" >&2
    exit 2
}
HOST=10.0.2.2
# The test server, started on ports of this computer found free and held until the check ends
# (scripts/host-ports.sh): NETWORK_TEST_PORT, or a base picked from 8790 up.
# shellcheck source=scripts/host-ports.sh
. "$ROOT/scripts/host-ports.sh"

SERVER=""
PIN_SET=""
cleanup() {
    [ -z "$PIN_SET" ] || adb shell locksettings clear --old "$PIN" >/dev/null 2>&1 || true
    adb shell cmd locale set-app-locales "$PKG" --locales "" >/dev/null 2>&1 || true
    adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
    [ -z "$SERVER" ] || kill "$SERVER" 2>/dev/null || true
}
check_evidence_on cleanup
# It reads the connection log of the device's day: that day must not end while it runs.
check_day_guard
host_server || exit 1

fail() {
    check_failed "$*"
    echo "LOG CHECK FAILED: $*" >&2
    adb logcat -d -b crash 2>/dev/null | tail -40 >&2 || true
    # A process Android ended leaves no crash: how the network part's last ones ended, with no destination.
    echo "How the network process last ended:" >&2
    adb shell dumpsys activity exit-info "$PKG" 2>/dev/null | tr -d '\r' | grep -E 'timestamp=|reason=' | head -6 >&2 || true
    exit 1
}

# The network part's own account, with debug commands (NetworkVpnService.debugLog).
network_dump() {
    adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" "$@" | tr -d '\r' | sed 's/^ *//'
}

log_line() {
    network_dump | sed -n 's/^log retention //p'
}

# The days of the log's rows ("records") or key rows ("keys") as the file holds them, one per line,
# read before anything runs expiry.
raw_days() {
    network_dump log-raw | sed -n 's/^log-raw //p' | python3 -I -c '
import sys
fields = sys.stdin.read().split()
table = fields[fields.index(sys.argv[1]) + 1] if sys.argv[1] in fields else "-"
print("\n".join(day.split(":")[0] for day in table.split(",") if day != "-"))' "$1"
}

# What the network screen says of the log's earlier days now: the sentence after "the network part keeps a record of
# each connection", or "none". The screen is in English for the test (set below).
lock_sentence() {
    local said
    adb shell input keyevent KEYCODE_WAKEUP
    scroll_to "Datapavan keeps a record of each connection" >/dev/null || true
    # Half a screen at a time: one swipe flings past it since the choice below it has a section of its own (CI run 52116933521).
    for _ in 1 2 3 4; do
        dump_screen >/dev/null
        # A text that holds a double quote is written in single quotes from Android 16, and with &quot; before.
        said=$(adb shell cat "$DUMP" | grep -oE "text=(\"[^\"]*\"|'[^']*')" | sed "s/^text=.//; s/.\$//; s/&quot;/\"/g; s/&apos;/'/g" |
            grep -E '^(Records of earlier days|This phone has no PIN, pattern or password|This phone did not let Datapavan)' | head -1 || true)
        [ -z "$said" ] || { echo "$said"; return; }
        drag_up
    done
    echo none
}

# Starts the network part's tunnel and waits for it, at most 20 s. Where no network process of the app runs, as after a
# force-stop, it first waits, at most 10 s, until Android no longer lists the VPN of the process that ended: Android keeps
# it until its agent disconnects, a moment after the process went, and on CI run 50533802716 (Android 10) the wait took
# that one for the new tunnel (the force-stop at 12:05:17.289, the old VPN disconnected at 17.520), stopped waiting, and
# its last reading, between the two, found none.
start_network() {
    if [ -z "$(adb shell pidof "$PKG:network" </dev/null | tr -d '\r')" ]; then
        within 10 vpn_down || fail "Android still lists the VPN of $PKG 10 s after its network process ended: $VPN_READ"
    fi
    start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
    within 20 vpn_up || fail "the network part's tunnel did not come up: $VPN_READ"
}
vpn_down() { vpn_is_down "$PKG"; }

vpn_up() { vpn_is_up "$PKG"; }

# Android's own count of the shell's traffic through the VPN, as "up down": the entries of the VPN's
# network for UID 2000 (printed "type=17" from Android 12, "type=VPN" before), every bucket, all tags
# together (tag 0x0). Android 11 also repeats that traffic under the network beneath; those entries are
# left out. Android is made to count first: by the shell, or by the image's own root where the image refuses the shell, as
# those of Android 11 and 12 do (BH4's spike, docs/spikes/2026-12-bh4-byte-count.md). Unasked, it counts when it sees fit,
# and two reads two seconds apart are alike while a megabyte is still to come: CI run 51002815193, Android 12, 908,605
# bytes sent of an upload of 1,000,000.
android_counts_now() {
    grep -q '^Forced poll' <<<"$(adb shell "$@" dumpsys netstats --poll </dev/null 2>&1 | tr -d '\r')"
}
android_bytes() {
    android_counts_now || { is_emulator && android_counts_now su 0; } ||
        echo "  Android refused to count now: its count may be behind" >&2
    adb shell dumpsys netstats --uid | tr -d '\r' | python3 -I -c '
import re, sys
uid, up, down, on = sys.argv[1], 0, 0, False
for line in sys.stdin:
    if "ident=" in line:
        on = re.search(r"type=(17|VPN)\b", line) is not None and f" uid={uid} " in line and "tag=0x0" in line
    elif on and (m := re.search(r" rb=(\d+) .* tb=(\d+)", line)):
        down, up = down + int(m.group(1)), up + int(m.group(2))
print(up, down)' "$SHELL_UID"
}

# The log's count of the same, as "up down": every record of the shell today, as the tunnel carried it.
log_bytes() {
    network_dump log-flush >/dev/null
    network_dump log-today | sed -n 's/^log-record //p' | python3 -I -c '
import re, sys
uid, up, down = sys.argv[1], 0, 0
for line in sys.stdin:
    fields = line.split()
    m = re.search(r" wire=(\d+)/(\d+)", line)
    if m and len(fields) > 1 and fields[1] == uid:
        up, down = up + int(m.group(1)), down + int(m.group(2))
print(up, down)' "$SHELL_UID"
}

# The phone's local day, as days since 1970, as the network part counts it.
local_day() {
    python3 -I -c 'import sys; s, z = int(sys.argv[1]), sys.argv[2]; o = (1 if z[0] == "+" else -1) * (int(z[1:3]) * 3600 + int(z[3:5]) * 60); print((s + o) // 86400)' \
        "$(adb shell date +%s | tr -d '\r')" "$(adb shell date +%z | tr -d '\r')"
}

echo "== The network part's connection log, end to end, on $(adb shell getprop ro.product.model | tr -d '\r'), Android $(adb shell getprop ro.build.version.release | tr -d '\r')"
adb wait-for-device
# The device's time before the install: the log's scan below starts from it, and a crash of the app from here on fails
# the check.
run_mark=$(log_mark)
adb install -r "$APK" >/dev/null
# As a new install, then ADR 0047's switch as a user who answered "No" has it (W9, part 1; adb-ui.sh's profile_off):
# the log's default is then what such a user gets (ADR 0040). A new install whose switch was never answered reads it as
# on and keeps nothing, which verify-profile.sh's first step checks.
clear_data "$PKG" || fail "the data of $PKG was not cleared"
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
profile_off "$PKG"
[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -lt 37 ] || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK
adb shell am force-stop "$PKG"
# The screen checks read English. Android 13 and later can set the network part's language alone; before, the
# phone's own language must be English, or the screen checks are skipped.
english=""
if adb shell cmd locale set-app-locales "$PKG" --locales en-US >/dev/null 2>&1; then
    english=1
else
    case "$(adb shell getprop persist.sys.locale | tr -d '\r')$(adb shell getprop ro.product.locale | tr -d '\r')" in en*) english=1 ;; esac
fi
clear_log
start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
within 25 vpn_up || fail "the network part's tunnel did not come up: $VPN_READ"
echo "ok: the tunnel is up"
# The network part's debug commands need its service running; the test starts from an empty log.
network_dump log-wipe | grep_whole -q '^log-wiped true$' || fail "the log could not be wiped before the test"
# The log keeps nothing until the user chooses (ADR 0040). The checks below keep 30 days.
log_line | grep_whole -qE '^0 days ' || fail "a new install's log keeps records: $(log_line)"
network_dump log-retention 30 | grep_whole -q '^log-retention 30 set$' || fail "retention could not be set to 30 days"
# The screen reads the retention when it opens: it opens afresh, as after the user chose 30 days there.
start_w -n "$PKG/$NETWORK_SCREEN" -f 0x10008000 >/dev/null
echo "ok: a new install's log keeps nothing until the user chooses"

answer=$(tcp_answer)
grep -q '^pong$' <<<"$answer" || fail "no answer over TCP from the test server"
answer=$(timeout 8 adb shell "echo probe-log | nc -u -w 3 $HOST $((PORT + 1))" | tr -d '\r' || true)
grep -q '^probe-log$' <<<"$answer" || fail "no UDP echo"

# The TCP flow has ended, but its rewriting stays for half a minute, for what Android's stack still
# sends, and the UDP flow stays open for a minute: the log gets each one's segment so far.
network_dump log-flush | grep_whole -q '^log-flushed$' || fail "the log did not take the engine's records"
today=$(network_dump log-today | sed -n 's/^log-record //p')
grep -qE "^tcp $SHELL_UID $HOST:$PORT up=22 down=[1-9][0-9]* (continues|ended) " <<<"$today" ||
    fail "the log has no TCP flow of the shell with its 22 bytes up: $(grep -c . <<<"$today") records"
# A network change, as on a freshly started emulator, ends UDP flows: then the segment is the whole flow.
grep -qE "^udp $SHELL_UID $HOST:$((PORT + 1)) up=10 down=10 (continues|ended) " <<<"$today" ||
    fail "the log has no segment of the shell's UDP flow with 10 bytes each way; the shell's records: $(grep "^[a-z]* $SHELL_UID " <<<"$today" | tr '\n' ';')"
echo "ok: the log holds the shell's TCP flow and its UDP flow so far, with their bytes"

# Whether Android refused the log's key tied to the screen lock, so that the log made it without the tie: the network
# part's own state and Android's line (the known failure below, Android 12 to 14 with no screen lock).
log_key_refused() {
    grep -qE '^ *log .* lock any-time ' <<<"$(network_dump)" && keystore_refused_unlocked_key_since "$run_mark"
}

# The screen says of earlier days only what holds: this emulator has no screen lock, so they can be
# opened at any time, and the screen does not say "only while the phone is unlocked". Android 12 to 14 refuse the log's
# key tied to the screen lock while the phone has none (adb-ui.sh's keystore_refused_unlocked_key_since, Android's own
# "User ECDH key missing"; CI's Android 12 and 14, run 49556583015): the log then makes its key without that tie (ADR
# 0037, "Keystore behaviour") and the screen says that the phone did not let it, which is as true. That is a known
# failure of Android's, printed as such and never as an ok, read from the network part's own state and Android's line;
# anywhere else that sentence fails the check (docs/ci-flakes.md, "Known failures of Android").
if [ -n "$english" ]; then
    adb shell wm dismiss-keyguard
    said=$(lock_sentence)
    # The setting's name is Android's, read from the phone (ADR 0054).
    case "$said" in
        "This phone has no PIN, pattern or password set under the \""*)
            echo "ok: with no screen lock, the screen says that earlier days can be opened at any time"
            ;;
        "This phone did not let Datapavan tie the records to its screen lock"*)
            grep -qE '^ *log .* lock any-time ' <<<"$(network_dump)" ||
                fail "the screen says that the phone refused the log's key tied to the screen lock, and the network part does not: $(network_dump | grep -E '^ *log ' | head -1)"
            log_key_refused ||
                fail "with no screen lock, the screen said: $said, and Android logged no refusal of a key tied to the screen lock on API level $(adb shell getprop ro.build.version.sdk | tr -d '\r')"
            echo "KNOWN FAILURE (Android's, API level $(adb shell getprop ro.build.version.sdk | tr -d '\r')): with no screen lock, the Keystore refused the log's key tied to the screen lock (\"User ECDH key missing\"); the log made its key without that tie, and the screen says that records of earlier days can be opened at any time"
            ;;
        *) fail "with no screen lock, the screen said: $said" ;;
    esac
else
    echo "skipped: the screen checks, as the phone's language is not English"
fi

# A flow open when the tunnel stops still reaches the log: the engine hands over its last records. The
# tunnel stops once the network part lists the new connection, which stays open for 8 s.
shell_tcp_flows() { network_dump </dev/null | grep -cE "^flow tcp [^ ]+ ${HOST//./\\.}:$PORT $SHELL_UID opened " || true; }
flows_before=$(shell_tcp_flows)
more_tcp_flows() { [ "$(shell_tcp_flows)" -gt "$flows_before" ]; }
timeout 20 adb shell "sleep 8 | nc -w 10 $HOST $PORT" </dev/null >/dev/null 2>&1 &
talking=$!
within 6 more_tcp_flows || fail "the network part did not list the shell's open connection within 6 s, before the tunnel was to stop"
start_w -n "$PKG/$NETWORK_SCREEN" --ez stop true >/dev/null
within 25 vpn_down || fail "the tunnel did not stop: $VPN_READ"
wait "$talking" 2>/dev/null || true
start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
within 25 vpn_up || fail "the network part's tunnel did not come up again: $VPN_READ"
stopped_flow_logged() { grep -qE "^log-record tcp $SHELL_UID $HOST:$PORT up=0 down=0 ended " <<<"$(network_dump log-today)"; }
within 15 stopped_flow_logged || fail "a flow open when the tunnel stopped did not reach the log within 15 s"
echo "ok: a flow open when the tunnel stops reaches the log"

# Over a scripted session, the log's bytes for the shell match Android's own count within 5 %: downloads,
# an upload, small UDP flows, and names looked up (no ping: the network part does not carry ICMP yet).
read -r android_up0 android_down0 <<<"$(android_bytes)"
read -r log_up0 log_down0 <<<"$(log_bytes)"
for _ in 1 2 3; do
    timeout 60 adb shell "printf 'GET /bytes/2000000 HTTP/1.0\r\n\r\n' | nc -w 10 $HOST $PORT > /dev/null" || true
done
timeout 60 adb shell "(printf 'POST /sink HTTP/1.0\r\nContent-Length: 1000000\r\n\r\n'; head -c 1000000 /dev/zero) | nc -w 10 $HOST $PORT > /dev/null" || true
for i in 1 2 3 4 5; do
    timeout 10 adb shell "echo probe-$i | nc -u -q 1 $HOST $((PORT + 1))" >/dev/null || true
done
for name in example.com example.org example.net; do
    timeout 10 adb shell "echo probe | nc -u -q 1 $name 9" >/dev/null 2>&1 || true
done
# Both counts are read once they have stopped growing, two reads two seconds apart the same, for up to
# 30 s: Android's statistics and the engine's last records both arrive a moment after the traffic.
previous=""
for _ in $(seq 1 15); do
    sleep 2
    read -r android_up1 android_down1 <<<"$(android_bytes)"
    read -r log_up1 log_down1 <<<"$(log_bytes)"
    counts="$android_up1 $android_down1 $log_up1 $log_down1"
    [ "$counts" = "$previous" ] && break
    previous=$counts
done
[ "$counts" = "$previous" ] || echo "  the counts were still growing after 30 s: compared as they stand"
python3 -I - "$((android_up1 - android_up0))" "$((android_down1 - android_down0))" \
    "$((log_up1 - log_up0))" "$((log_down1 - log_down0))" <<'PY' || fail "the log's bytes are not within 5 % of Android's count"
import sys
android_up, android_down, log_up, log_down = map(int, sys.argv[1:])
ok = True
for way, android, log in (("up", android_up, log_up), ("down", android_down, log_down)):
    off = abs(log - android) / android if android else 1.0
    print(f"  {way}: Android {android} bytes, the log {log} bytes, {off * 100:.2f} % apart")
    ok = ok and android > 0 and off <= 0.05
sys.exit(0 if ok else 1)
PY
echo "ok: over a scripted session the log's bytes are within 5 % of Android's own count"
# Each download's packets on the tunnel hold at least its payload: none of them was counted after the
# flow's last segment was written (as before 2026-11-10, when a download lost up to a quarter).
network_dump log-flush >/dev/null
network_dump log-today | sed -n 's/^log-record //p' | python3 -I -c '
import collections, re, sys
down, wire = collections.Counter(), collections.Counter()
for line in sys.stdin:
    fields = line.split()
    flow = re.search(r" flow=(\d+)", line)
    if fields[:3] == ["tcp", sys.argv[1], sys.argv[2]] and flow:
        down[flow.group(1)] += int(re.search(r" down=(\d+)", line).group(1))
        wire[flow.group(1)] += int(re.search(r" wire=\d+/(\d+)", line).group(1))
short = [f"flow {f}: {wire[f]} on the tunnel for {down[f]} received" for f in down if down[f] >= 1_000_000 and wire[f] < down[f]]
if short:
    print("\n".join(short))
sys.exit(1 if short or len([f for f in down if down[f] >= 1_000_000]) < 3 else 0)' "$SHELL_UID" "$HOST:$PORT" ||
    fail "a download's packets on the tunnel are fewer than its payload"
echo "ok: each download's packets on the tunnel hold its whole payload"

# The database and its journal, read as the network part itself could, hold no destination in the clear.
files=$(mktemp -d)
for file in log.db log.db-journal log.db-wal; do
    adb exec-out run-as "$PKG" cat "databases/$file" >"$files/$file" 2>/dev/null || true
done
[ -s "$files/log.db" ] || fail "no log database"
if grep -aqE "10\.0\.2\.2|network\.test|example\.(com|org)|8\.8\.8\.8" "$files"/*; then
    fail "a destination is in the log's files in the clear"
fi
# As bytes too (bash cannot hold the zero byte, so Python looks).
if python3 -I -c 'import sys; sys.exit(0 if any(bytes([10, 0, 2, 2]) in open(f, "rb").read() for f in sys.argv[1:]) else 1)' "$files"/*; then
    fail "the test server's address is in the log's files as bytes"
fi
rm -rf "$files"
echo "ok: the log's files hold no destination in the clear"

uid=$(adb shell cmd package list packages -U "$PKG" | tr -d '\r' | sed -n "s/^package:$PKG uid:\([0-9]*\)$/\1/p")
# The log read: the system and crash buffers since this check began, so that another check's lines in the same shard
# can neither fail nor pass it, and the main buffer since the check's clear_log before the tunnel started.
if adb logcat -d -T "$run_mark" --uid="$uid" 2>/dev/null | grep_whole -qE "10\.0\.2\.2|network\.test|example\.(com|org)|8\.8\.8\.8"; then
    fail "a destination reached logcat"
fi
echo "ok: no destination in the network part's logcat"

# An earlier day opens only on an unlocked phone. Only today's day key stays in memory.
earlier=$(($(local_day) - 3))
network_dump log-test-day "$earlier" | grep_whole -q "^log-test-day $earlier written$" || fail "no test record for an earlier day"
network_dump log-day "$earlier" | grep_whole -q "^log-day $earlier open 1$" || fail "the earlier day did not open on an unlocked phone"
adb shell locksettings set-pin "$PIN" >/dev/null
PIN_SET=1
adb shell input keyevent KEYCODE_SLEEP
earlier_day() { network_dump log-day "$earlier" | sed -n "s/^log-day $earlier //p"; }
earlier_is() { result=$(earlier_day); [ "$result" = "$1" ]; }
if log_key_refused; then
    # The known failure above: the key made without the tie to the screen lock opens the earlier day at any time, as
    # the screen says, also once a screen lock is set later (CI run 50013518656, Android 12 and 14). That is asserted,
    # and said; anywhere else the earlier day must lock.
    sleep 5
    earlier_is "open 1" || fail "the log's key made without the tie to the screen lock did not open the earlier day on the locked phone: '$result'"
    echo "KNOWN FAILURE (Android's, API level $(adb shell getprop ro.build.version.sdk | tr -d '\r')): the log's key, made without the tie to the screen lock that Android refused (above), opens the earlier day on the locked phone too, as the screen says, though the phone now has a PIN"
else
    within 15 earlier_is locked || fail "the earlier day was '$result' 15 s after the phone was locked"
fi
# The earlier day must open within 2 s of the phone's being seen unlocked.
unlock_by_pin "$PIN" || fail "the phone stayed locked after its PIN was typed (its keyguard shows, is on its way out: $(keyguard_state))"
sleep 2
result=$(earlier_day)
[ "$result" = "open 1" ] || fail "the earlier day was '$result' once the phone was unlocked"
# The network screen, back in front after the unlock, reads the screen lock again.
# Where Android refused the log's key tied to the screen lock (above), the screen keeps saying so with the PIN set, which
# holds: that key opens earlier days at any time (CI run 50034443557, Android 12 and 14); anywhere else it says that they
# open only on the unlocked phone.
if [ -n "$english" ]; then
    said=$(lock_sentence)
    if log_key_refused; then
        case "$said" in
            "This phone did not let Datapavan tie the records to its screen lock"*) ;;
            *) fail "with a PIN and the log's key made without the tie to the screen lock, the screen said: $said" ;;
        esac
        echo "KNOWN FAILURE (Android's, API level $(adb shell getprop ro.build.version.sdk | tr -d '\r')): with a PIN set later, the screen still says that the phone did not let Datapavan tie the records to its screen lock, as holds for the log's key made without it (above)"
    else
        case "$said" in "Records of earlier days can be opened only while the phone is unlocked."*) ;; *) fail "with a PIN, the screen said: $said" ;; esac
        echo "ok: with a PIN, the screen says that earlier days open only while the phone is unlocked"
    fi
fi
adb shell locksettings clear --old "$PIN" >/dev/null
PIN_SET=""
echo "ok: an earlier day is locked with the phone, and opens once it is unlocked"

network_dump log-wipe | grep_whole -q '^log-wiped true$' || fail "the wipe did not finish"
left=$(adb shell run-as "$PKG" ls databases 2>/dev/null | tr -d '\r' | grep -E '^log\.db' || true)
[ -z "$left" ] || fail "the wipe left files: $left"
log_line | grep_whole -qE ' records 0 key-rows 0 key false ' || fail "the wipe left records or the key: $(log_line)"
echo "ok: the wipe leaves no file and no key"

# Expiry does not wait for traffic (ADR 0037). A record put back past retention (30
# days) is never read, and leaves the file, with its key row, when the network process starts again.
now=$(local_day)
past=$((now - 40))
network_dump log-put-day "$past" | grep_whole -q "^log-put-day $past written$" || fail "no record put back for day $past"
raw_days records | grep_whole -qx "$past" && raw_days keys | grep_whole -qx "$past" || fail "the record put back for day $past is not in the file"
result=$(network_dump log-day "$past" | sed -n "s/^log-day $past //p")
[ "$result" = "open 0" ] || fail "day $past, past retention, gave '$result'"
raw_days records | grep_whole -qx "$past" || fail "reading day $past deleted it: the read alone must not be what keeps it out"
adb shell am force-stop "$PKG"
start_network
! raw_days records | grep_whole -qx "$past" && ! raw_days keys | grep_whole -qx "$past" || fail "day $past, past retention, is still in the file after the network part started again"
echo "ok: a day past retention is never read, and leaves the file when the network part starts again"

# On the screen, a shorter retention that deletes days of the log asks first, naming the choice and how many days go, and one that deletes none is taken at
# once; so does "Set up again", whose step stands at the user's own answer (ADR 0037, amended on 2026-12-29): what stands above the choices grows as the
# VPN starts, and a tap meant for another choice deleted days for good.
if [ -n "$english" ]; then
    earlier=$((now - 3))
    for day in "$((now - 10))" "$earlier" "$now"; do
        network_dump log-test-day "$day" | grep_whole -q "^log-test-day $day written$" || fail "no test record for day $day"
    done
    kept_days() { raw_days records | sort -nu | paste -sd ' '; }
    keeps() { log_line | grep_whole -qE "^$1 days "; }
    # Whether the question is on the screen and names the choice $1 and records of $2; what it says stays in $said.
    said=""
    asked() {
        has_id log-shorter || return 1
        said=$(texts_under log-shorter)
        grep -qF "You chose \"$1\". The log holds records of $2 that this does not keep." <<<"$said"
    }
    # Taps "Cancel", and holds the log to the retention $1 and the days $2 that it had.
    cancels() {
        tap_id log-shorter-cancel || fail "the question on a shorter retention has no way back"
        within 10 gone_id log-shorter || fail "the question on a shorter retention stayed after \"Cancel\""
        keeps "$1" && [ "$(kept_days)" = "$2" ] || fail "\"Cancel\" did not leave the log as it was: $(log_line), days $(kept_days), not $2"
    }
    # Taps the choice $1 on the network screen until the question names it and $2, three times at most: the lines above the choices grow while the VPN
    # starts, and can move a choice from under a tap (CI run 51555118924), which then asks about another or about none. The days stay as they were.
    asks() {
        local before retention
        before=$(kept_days)
        retention=$(log_line | cut -d' ' -f1)
        for _ in 1 2 3; do
            tap_text "$1" || fail "no choice of \"$1\" on the network screen"
            within 10 asked "$1" "$2" && break
            keeps "$retention" || fail "choosing \"$1\" set another retention with no question: $(log_line), days $(kept_days), not $before"
            ! has_id log-shorter || cancels "$retention" "$before"
        done
        asked "$1" "$2" || fail "choosing \"$1\" three times did not ask about records of $2; it last said \"$said\""
        [ "$(kept_days)" = "$before" ] || fail "days went before the question was answered: $before, now $(kept_days)"
    }
    # Taps the choice $1, which deletes no day, until the log keeps $2 days, with no question.
    takes() {
        for _ in 1 2 3; do
            tap_text "$1" || fail "no choice of \"$1\" on the network screen"
            within 10 keeps "$2" && break
            ! has_id log-shorter || fail "choosing \"$1\" asked, with no day to go: $(texts_under log-shorter)"
        done
        keeps "$2" || fail "choosing \"$1\" three times did not set the retention: $(log_line)"
    }
    adb shell input keyevent KEYCODE_WAKEUP
    # The screen reads the retention as it opens.
    start_w -n "$PKG/$NETWORK_SCREEN" -f 0x10008000 >/dev/null
    asks "Don't keep any" "3 days"
    cancels 30 "$((now - 10)) $earlier $now"
    asks "7 days" "1 day"
    tap_id log-shorter-confirm || fail "the question on a shorter retention has no button to go on"
    within 10 keeps 7 || fail "the yes did not set the retention: $(log_line)"
    [ "$(kept_days)" = "$earlier $now" ] || fail "7 days on the screen left the days $(kept_days), not $earlier $now"
    takes "30 days" 30
    takes "7 days" 7
    [ "$(kept_days)" = "$earlier $now" ] || fail "choices that keep every day left the days $(kept_days), not $earlier $now"
    echo "ok: on the screen, a shorter retention asks before it deletes days, names the choice and how many go, and deletes them on a yes alone; one that deletes none is taken at once"

    # The replay, by its file, its first two steps passed: the network screen leads to it as the settings do.
    setup_is() { adb shell run-as "$PKG" sh -c "'printf \"$1\" > /data/data/$PKG/no_backup/setup'" </dev/null; }
    setup_is 'seen=what,profile\nsummary=off\nagain=what,profile\n'
    start_w -n "$PKG/$NETWORK_SCREEN" -f 0x10008000 >/dev/null
    within 20 has_id setup-retention || fail "the replay did not come to the retention"
    grep -q 'checked="true"' <<<"$(adb shell cat "$DUMP" </dev/null | grep -o 'resource-id="setup-retention-7"[^>]*')" || fail "the replay does not stand at the retention kept, 7 days"
    tap_whole_id setup-retention-1 || fail "no choice of one day in the replay"
    # "Next" until the question has its number: where the log's thread was busy for a second and a half, it comes without one.
    next_asks() {
        for _ in 1 2 3; do
            scroll_to_id setup-next && tap_id setup-next || fail "no Next under the retention in the replay"
            within 10 asked "1 day" "1 day" && return 0
            ! has_id log-shorter || cancels 7 "$earlier $now"
        done
        fail "the replay did not ask before one day deletes one: $(log_line), days $(kept_days); it last said \"$said\""
    }
    next_asks
    cancels 7 "$earlier $now"
    has_id setup-retention || fail "\"Cancel\" left the replay's step"
    next_asks
    tap_id log-shorter-confirm || fail "the replay's question has no button to go on"
    within 15 has_id setup-tool || fail "the yes did not lead to the next step"
    keeps 1 && [ "$(kept_days)" = "$now" ] || fail "one day in the replay left $(log_line), days $(kept_days), not $now"
    setup_is 'seen=what,profile,retention,tool,start\nsummary=off\n'
    network_dump log-retention 30 | grep_whole -q '^log-retention 30 set$' || fail "retention could not be set back to 30 days"
    echo "ok: \"Set up again\" stands at the retention kept, and asks before a shorter one deletes days"
fi

# A shorter retention deletes at once what it no longer keeps; "none" leaves no file and no key.
earlier=$((now - 3))
for day in "$earlier" "$now"; do
    network_dump log-test-day "$day" | grep_whole -q "^log-test-day $day written$" || fail "no test record for day $day"
done
network_dump log-retention 1 | grep_whole -q '^log-retention 1 set$' || fail "retention could not be set to 1 day"
days=$(raw_days records; raw_days keys)
grep -qx "$now" <<<"$days" || fail "retention 1 deleted today's records"
! grep -qvx "$now" <<<"$days" || fail "retention 1 left earlier days in the file: $(sort -u <<<"$days" | tr '\n' ' ')"
network_dump log-retention 0 | grep_whole -q '^log-retention 0 set$' || fail "retention could not be set to none"
left=$(adb shell run-as "$PKG" ls databases 2>/dev/null | tr -d '\r' | grep -E '^log\.db' || true)
[ -z "$left" ] || fail "retention none left files: $left"
log_line | grep_whole -qE '^0 days 0 records 0 key-rows 0 key false ' || fail "retention none left records or the key: $(log_line)"
network_dump log-retention 30 | grep_whole -q '^log-retention 30 set$' || fail "retention could not be set back to 30 days"
echo "ok: a shorter retention deletes at once, and none leaves no file and no key"

# The log's model test (LogModel): random sequences of writes, reads, clock and time-zone changes,
# restarts, locking, retention changes, wipes, the expiry job, a full database and a failing Keystore,
# each checked against a model of what the log must and must not give back.
# Each seed that once found a defect runs first, as a fixed case, then one drawn now; LOG_MODEL_SEED runs that one alone.
# 3273579274 (docs/ci-flakes.md, 2026-12-02): the Keystore failing as retention went to 0 left the log's key.
# 3819427472 (docs/ci-flakes.md, CI run 50055542414, Android 12): run here after the PIN was removed, it reads an earlier
# day at its fourth step, which Android 12's key pair made with the unlocked-device flag after a screen lock was removed
# could not open.
steps=${LOG_MODEL_STEPS:-300}
for seed in ${LOG_MODEL_SEED:-3273579274 3819427472 $(od -An -N4 -tu4 /dev/urandom | tr -d ' ')}; do
    network_dump log-model "$seed" "$steps" | grep_whole -q "^log-model started seed $seed steps $steps$" ||
        fail "the model test did not start"
    result=""
    for _ in $(seq 1 360); do
        result=$(network_dump log-model-result | grep '^log-model ' || true)
        case "$result" in "log-model running"*) sleep 5 ;; *) break ;; esac
    done
    echo "  $result"
    grep -q '^log-model passed ' <<<"$result" || fail "the log's model test did not pass (repeat it with LOG_MODEL_SEED=$seed)"
    echo "ok: the log's model test passed $steps steps of seed $seed"
done

no_crash_since "$run_mark" || fail "$(crash_said $? verify-log.sh "$PKG")"
echo "ok: no crash"
echo "== The network part's connection log passed"
