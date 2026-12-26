#!/usr/bin/env bash
# W8, part 1's emulator check (ADR 0042, "How it is built"): the network part's encrypted resolver for the names of apps
# that go directly, on a real Android, against the DNS lab (scripts/dnslab.sh, Compose project datapavan-dnslab). Each
# of the lab's servers answers probe.dnslab.test with an address of its own, and each logs the names it was asked, so
# the check reads which way answered from what the app was given and from the servers' logs, and that nothing reached
# the network's resolver from the network resolver's own log (what reached it, as a capture would show it).
#
# The network part asks the lab's resolver as the network's (W8's fix round, review R-M4): a debug build's command
# points its exchanges with the network's resolver at the lab's resolver front, so that any emulator works, CI's
# included. An emulator started with `-dns-server 10.153.53.1` (the lab's bridge on this computer; the emulator ignores
# a loopback address there) also sends Android's own lookups to the lab, and the check then says so. With
# DNSLAB_REQUIRED=1 (CI's dns shard) the check fails where it would otherwise skip. The check:
#   0. "Notify me" without Android's leave to notify (Android 13 and later): the screen asks, the user refuses, the
#      switch stays off and the screen says why (review R-M3);
#   1. a direct app's name goes by Oblivious DoH through the lab's relay to the first target, and the network's
#      resolver never sees it; the network part's own process looks up no name at all; nor when the tunnel is set up
#      again;
#   2. Android's opportunistic DNS over TLS to the network part's address is refused, at least once, and its lookups
#     come on
#      port 53;
#   3. the user's preset (DoH, then DoT) and the user's own DoH resolver answer;
#   4. strict, with every encrypted way down (the censor drops them): the app gets no address, nothing reaches the
#      network's resolver, the network part's state says so, and a local name (printer.home.arpa) still resolves;
#   5. outside strict, the same: the network's resolver answers, the state says fallback, the notification shows;
#      the ways come back, and once their back-off ends the names go by ODoH again;
#  5b. "Only Oblivious DoH" (since 2026-12-26): a name goes by a pair, and one that no server answers takes none from the
#      name beside it; with the relay's connections reset the app gets no address, at once, no server of the lab is asked
#      for the name, no other way answers any app's, and a local name still resolves; the screen says so, and its button
#      pauses the switch: a name then goes by another encrypted way, never by the network's resolver, with a notification
#      while it lasts; and once the relay answers again the pause is over by itself, and its notification with it;
#   6. the censor's methods one by one: a reset on the relay's server name holds ODoH for six minutes and the next
#      way answers; port 853 blocked fails the DoT preset over to the next way, and with "only this resolver" to
#      nothing at all; an injected answer reaches a name that goes encrypted never, and the app only through the
#      fallback;
#   7. behind a captive portal failures count, a reset holding a way only as long as a refusal (the fix's review,
#      2026-12-11: the network can make Android say portal); on a network Android has not validated, failures count
#      as anywhere; and once Android validates the network after a portal, the holds made before go (2026-12-11).
#      Android's own validation reaches the engine where the emulator reaches the internet; the portal and "not
#      validated" are set by debug commands, since no emulator here sits behind a real portal (the lab's portal
#      container serves its selftest);
#  7b. on a network Android does not validate and that is not behind a portal, with ODoH dropped by the censor (the
#      relay and both targets, whose own DoH is the next rung), the lookups after the first are answered by a preset
#      within their deadline, in strict so that nothing else can answer: the ladder holds the dropped steps, where
#      until 2026-12-11 every lookup waited them out again and failed, as the same lookups still do with the ways
#      started afresh before each (the case's control). Android's own state where the emulator cannot validate its
#      network (one started with `-dns-server`), else told by the debug commands;
#   8. a WireGuard endpoint's name goes the encrypted way;
#   9. a network's search domains (review S-C1): `com` is refused; a name under the network's own domain goes the
#      encrypted way first and to the network's resolver only when the internet does not know it;
#  10. a target's key rotated (review S-M1): its pair is held, the other carries the names, the key is fetched
#      later at the target's own addresses, and the pair answers again.
#
# Once the tunnel is up, a step's result is said only while the network part runs: a step that finds its process gone
# or started again, or its service's dump with no way or the way off, fails at once and names it, rather than going on
# with no network part (CI run 47075547223). The lookups clear only logcat's main buffer, so that a crash's stack stays in the crash buffer, which a
# failure prints and its evidence keeps.
#
#   scripts/verify-dns.sh [path/to/Datapavan-Advanced-debug.apk]
#
#   DNSLAB_RELAY=caddy     the lab's relay is Datapavan's own as its server runs it (ADR 0055: Debian 13's Caddy with
#                          server/'s files, scripts/dnslab.sh says how), at /odoh/proxy
#   DNSLAB_ONLY=odoh       the ODoH steps alone: the setup, 1, 1b, 2 and 10 (the key's rotation, whose 401 comes back
#                          through the relay); not 3b, the speed budget, which is timing-sensitive and runs whole on
#                          CI's dns shard
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="${1:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
PKG=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
WORKLOAD=org.visadahyu.datapavan.workload
LAB="$ROOT/scripts/dnslab.sh"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

ONLY="${DNSLAB_ONLY:-}"
case $ONLY in "" | odoh) ;; *) echo "DNSLAB_ONLY is odoh or unset, not $ONLY" >&2; exit 2 ;; esac
# Whether a step outside the ODoH steps runs.
all_steps() { [ -z "$ONLY" ]; }
[ -n "${ANDROID_SERIAL:-}" ] || { echo "set ANDROID_SERIAL to the emulator's serial" >&2; exit 2; }
is_emulator || { echo "verify-dns.sh runs on an emulator only" >&2; exit 2; }
WORK="$(mktemp -d)"
PRIVATE_MODE=""

# Every front of the censor back on pass.
all_pass() {
    local front
    for front in relay target-a target-b doh dot resolver resolver-dot; do "$LAB" censor "$front" pass >/dev/null 2>&1 || true; done
}

cleanup() {
    all_pass
    "$LAB" portal open >/dev/null 2>&1 || true
    [ -z "$PRIVATE_MODE" ] || adb shell settings put global private_dns_mode "$PRIVATE_MODE" >/dev/null 2>&1 || true
    adb shell run-as "$PKG" rm -rf files/dnslab files/wg-dns.conf >/dev/null 2>&1 || true
    adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
    adb uninstall "$WORKLOAD" >/dev/null 2>&1 || true
    "$LAB" stop >/dev/null 2>&1 || true
    rm -rf "$WORK"
}
check_evidence_on cleanup

dump() { adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" "$@" | tr -d '\r'; }
way() { sed -n 's/^ *dns-way //p' <<<"$(dump)"; }
held() { sed -n 's/^ *dns-held //p' <<<"$(dump)"; }
# Each step held, one a line: its way, "failed", and the seconds left of it, 0 for a step on trial (its hold has ended, and
# it has not answered since); then each pair whose target's key is missing, "key", and the seconds until it is fetched.
holds() { sed -n 's/^ *dns-holds //p' <<<"$(dump)" | tr ';' '\n' | sed '/^$/d'; }
# Whether target-a's pair is held, and by its target's 401: not by a timeout or a refusal, which any app's lookup can meet.
held_by_401() { grep -q '^odoh lab-relay lab-target-a key [1-9]' <<<"$(holds)"; }
# Whether the time has come to fetch target-a's key, or it is here already ($1 empty); with "here", only the latter. Read
# from a dump that lists the holds: one cut short says nothing.
target_a_key() {
    local now left='[1-9]'
    [ "${1:-}" != here ] || left=''
    now=$(dump)
    grep -q '^ *dns-holds' <<<"$now" && ! grep -q "^ *dns-holds.*odoh lab-relay lab-target-a key $left" <<<"$now"
}
workload_log() { tag_log DatapavanWorkload; }
# Clears what the workload app logged before: the main buffer alone (adb-ui.sh's clear_log). logcat -c with no buffer
# named clears the crash buffer too, which took the stack of the network part's crash in CI run 47075547223 from its
# failure and its evidence.
clear_workload_log() { clear_log; }
# Looks $1 up in the workload app, through Android's resolver; prints the address, or "failed".
lookup() {
    # A new process each time: Android's libcore keeps an answer for two seconds in the app's own memory.
    adb shell am force-stop "$WORKLOAD"
    clear_workload_log
    start_w -n "$WORKLOAD/.WorkActivity" --es name "$1" >/dev/null
    for _ in $(seq 1 30); do
        grep -qx done <<<"$(workload_log)" && break
        sleep 1
    done
    local line
    line=$(grep -E "^(resolved|resolve) $1 " <<<"$(workload_log)" | tail -1)
    case $line in
        "resolved $1 "*) echo "${line##* }" ;;
        *) echo failed ;;
    esac
}
# Whether the lab's server $1 was asked the name $2 since the mark $3 (a count of its log's lines).
asked() { tail -n +$(($3 + 1)) <<<"$("$LAB" log "$1" 2>/dev/null | tr -d '\000')" | grep -q "$2"; }
mark() { "$LAB" log "$1" 2>/dev/null | tr -d '\000' | wc -l; }
# Both lab targets' marks, and whether either was asked $1 since: the order of the pairs is learned per network and
# the hedge asks the second after 400 ms, so which target a name reaches is a race, not a property (CI run
# 44906315436). Only a step that leaves one pair (the key's rotation) names its target.
target_marks() { echo "$(mark target-a) $(mark target-b)"; }
asked_target() {
    local a b
    read -r a b <<<"$2"
    asked target-a "$1" "$a" || asked target-b "$1" "$b"
}
fail() {
    check_failed "$*"
    # Reached from a step's result (ok or expect, and running beneath them): where the failure is kept (what.txt) names
    # the step's line, not the helper's.
    local i
    for ((i = 1; i < ${#FUNCNAME[@]}; i++)); do
        case ${FUNCNAME[i]} in running | ok | expect) ;; *) break ;; esac
    done
    [ "$i" -eq 1 ] || CHECK_FAILED_AT="$(check_where "${BASH_SOURCE[i]:-$0}"):${BASH_LINENO[i - 1]:-?}"
    echo "DNS CHECK FAILED: $*" >&2
    echo "the network part's process: $(network_process | grep . || echo "not running")" >&2
    echo "the network part's DNS state:" >&2
    grep -E '^ *dns-' <<<"$(dump)" >&2 || true
    echo "The censor's counts:" >&2
    "$LAB" counts >&2 || true
    adb logcat -d -b crash 2>/dev/null | tail -30 >&2 || true
    exit 1
}
vpn_up() { vpn_is_up "$PKG"; }
# The network part's process when the tunnel first came up: from then on a step's result is said only while that same
# process runs, with its engine (running).
STARTED_PID=""
# The network part's process ID, or nothing where it does not run.
network_process() { adb shell pidof "$PKG:network" | tr -d '\r' || true; }
# Whether the network part runs: the process that started the tunnel, not one that crashed and came back, and its
# service's dump with a way, which it always has, and not "off", which says no engine runs. A step that finds it not
# running fails at once, naming it, rather than going on without it: in CI run 47075547223 its process crashed in step
# 6's "port 853 blocked", whose result then read "the next way answers ()", and the check failed two steps later at
# something else. Each step's result comes here, through ok and expect.
running() {
    [ -n "$STARTED_PID" ] || return 0
    local pid now
    pid=$(network_process)
    [ -n "$pid" ] || fail "$1: the network part is not running (no process $PKG:network; it was $STARTED_PID)"
    [ "$pid" = "$STARTED_PID" ] || fail "$1: the network part's process started again ($pid; it was $STARTED_PID)"
    now=$(way)
    # Read once more: a dump that dumpsys cut short at its timeout has no way either, and an engine handed over (a
    # tunnel set up again) could read off for a moment.
    [ -n "$now" ] && [ "$now" != off ] || { sleep 1; now=$(way); }
    [ -n "$now" ] || fail "$1: the network part is not running (process $pid, whose service's dump has no way)"
    [ "$now" != off ] || fail "$1: the network part's engine is not running (process $pid, its way off)"
}
# A step's result, said once the network part is found running.
ok() {
    running "$1"
    echo "ok: $1"
}
expect() {
    # $1 what, $2 got, $3 wanted
    running "$1"
    [ "$2" = "$3" ] || fail "$1: got '$2', wanted '$3'"
    echo "ok: $1 ($2)"
}
# A fresh name each time, so that no cache answers.
n=0
fresh() { n=$((n + 1)); echo "name-$n-$RANDOM.dnslab.test"; }

# Skipped, and saying so, only where the lab cannot run here at all: the check then proves nothing, and its line
# says it. With DNSLAB_REQUIRED=1, as on CI's dns shard, that is a failure.
skip() {
    if [ "${DNSLAB_REQUIRED:-}" = 1 ]; then
        echo "DNS CHECK FAILED: it would skip, with DNSLAB_REQUIRED=1: $1" >&2
        exit 1
    fi
    echo "SKIPPED verify-dns.sh: $1; nothing of W8's part 1 was checked on the emulator"
    [ -z "${GITHUB_ACTIONS:-}" ] || echo "::notice title=W8's emulator check skipped::$1"
    exit 0
}
# Taps the first element whose text starts with $1 (a text with an apostrophe, which the dump may escape).
tap_starting() {
    dump_screen || return 1
    local bounds
    bounds=$(adb shell cat "$DUMP" | grep -o "text=\"$1[^\"]*\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' ')
    [ -n "$bounds" ] || return 1
    set -- $bounds
    adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}
command -v docker >/dev/null 2>&1 && docker info >/dev/null 2>&1 || skip "no Docker answers here"

# The lab, its fronts and its datasets as the emulator sees them.
"$LAB" up >"$WORK/fronts" || fail "the DNS lab did not start"
. <(sed -n 's/^\([a-z-]*\)=\(.*\)$/FRONT_\1=\2/p' "$WORK/fronts" | tr '-' '_')
"$LAB" data "$WORK/data" >/dev/null || fail "the lab's datasets were not written"
# Then both targets change their keys, as every target does about once a day: the tables the app starts with hold old keys,
# as a data pack does a day after it is made. Written after the change, they hid what a start does with them.
"$LAB" rotate both >/dev/null || fail "the lab's targets did not change their keys, or do not answer through the relay with them"
ok "the DNS lab runs; fronts $(tr '\n' ' ' <"$WORK/fronts")"

"$ROOT/scripts/workload-app/build.sh" >/dev/null
# The device's time before the install: a crash of the app from here on fails the check.
run_mark=$(log_mark)
adb install -r "$APK" >/dev/null
clear_data "$PKG" || fail "the data of $PKG was not cleared"
adb uninstall "$WORKLOAD" >/dev/null 2>&1 || true
adb install "$ROOT/build/workload-app/workload-app.apk" >/dev/null

# Before the network part: whether the emulator's own resolver is the lab's too (started with -dns-server 10.153.53.1).
# Then a lookup that slipped past the network part would show in the lab's log as well; otherwise only the network
# part's own exchanges do.
if [ "$(lookup printer.home.arpa)" = 192.168.1.50 ]; then
    ok "the emulator's own resolver is the lab's too: a lookup past the network part would show in its log"
else
    ok "the emulator's own resolver is not the lab's; the network part is pointed at the lab's resolver below"
fi

# The phone reaches the lab before any tunnel is up: every way failing below then tells of the network part. On CI run
# 51555118924 Android 15's emulator had no network of its own a minute after its boot (no route in "ip rule" but the
# tunnel's), and the first name went to the network's resolver, as it must where every way fails.
lab_reached() {
    local rc
    # nc ends with 0 once the front closed, or is ended by timeout (124, or 143 as toybox says it) with the connection open.
    rc=$(adb shell "timeout 6 toybox nc -w 3 10.0.2.2 ${FRONT_relay##*:} </dev/null >/dev/null 2>&1; echo \$?" </dev/null | tr -d '\r')
    [ "$rc" = 0 ] || [ "$rc" = 124 ] || [ "$rc" = 143 ]
}
if ! within 60 lab_reached; then
    echo "  note: the emulator does not reach the lab; its Wi-Fi is turned off and on" >&2
    adb shell svc wifi disable </dev/null
    sleep 2
    adb shell svc wifi enable </dev/null
    within 60 lab_reached || fail "the phone does not reach the lab at 10.0.2.2:${FRONT_relay##*:} with no tunnel up: its own network, not the network part: $(adb shell ip rule </dev/null | tr -d '\r' | grep -cE 'lookup (wlan|eth|radio|rmnet)') rules of a network"
fi

# The lab's tables and root in the network part's files, in place of the pack's (debug builds only).
adb push "$WORK/data/." /data/local/tmp/dnslab >/dev/null
adb shell run-as "$PKG" sh -c "'mkdir -p files/dnslab && cp /data/local/tmp/dnslab/* files/dnslab/'"
adb shell rm -rf /data/local/tmp/dnslab
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
# ADR 0047's switch as a user who answered "No" has it (W9, part 1; adb-ui.sh's profile_off).
profile_off "$PKG"
[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -lt 37 ] || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK
relayed_before=$(mark relay)
start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
within 25 vpn_up || fail "the network part's tunnel did not come up: $VPN_READ"
up_by=$(date -u +%s%3N)
routes_settled "$PKG" || fail "the tunnel's routes were not made whole"
STARTED_PID=$(network_process)
[ -n "$STARTED_PID" ] || fail "the network part's tunnel came up with no process $PKG:network"
applied_dump=$(dump dns-apply; dump)
applied=$(sed -n 's/^ *dns-applied //p' <<<"$applied_dump")
expect "the network part read the lab's tables (relays targets pairs presets)" "$applied" "1 2 2 2"
# The network's resolver is the lab's from here on, through its censor's front on this computer's loopback, as the
# emulator reaches it (10.0.2.2).
set_resolver=$(sed -n 's/^ *dns-network-resolver-set //p' <<<"$(dump dns-network-resolver "10.0.2.2:${FRONT_resolver_alt##*:}")")
expect "the network part asks the lab's resolver as the network's" "$set_resolver" "/10.0.2.2:${FRONT_resolver_alt##*:}"
# A start with old keys: the first names wait for a target's key, two seconds at most for each, and go by Oblivious DoH, and
# none by a target's own DoH, whose operator would see the phone's address and every name. The count is of every app's
# lookups since the tables were read, the way each lookup's of the check. The times are said, for what the wait costs on this
# Android.
# The last such line of a dump, or of two in one text: with two numbers in it the comparison below failed as a command, and the
# check said "ok" without having compared (CI run 51555118924).
own_doh_in() { sed -n 's/^ *dns-answers odoh [0-9]* doh \([0-9]*\) .*/\1/p' <<<"$1" | tail -1; }
started_with=$(own_doh_in "$applied_dump")
[ -n "$started_with" ] || started_with=0
took=""
# Android may still change the network beneath in these seconds: its Wi-Fi was validated only then in CI run 51828983498, and
# became the default network in place of mobile data 0.3 s after the first name's answer. The network part forgets with the
# network which way its names went, as it should, and its dump says "none" until the next name. Such a name is asked for
# again under another, twice in all at most, and only where a lab target was asked for it: by Oblivious DoH, since the count
# of the targets' own DoH may not rise (below).
moved=0
for i in 1 2 3 4 5; do
    while :; do
        name="name-$i-$RANDOM.dnslab.test"
        marks=$(target_marks)
        lookup "$name" >/dev/null
        took="$took $(sed -n "s/^resolve-ms $name \([0-9]*\)$/\1/p" <<<"$(workload_log)" | tail -1) ms"
        went=$(way)
        [ "$went" = none ] && [ "$moved" -lt 2 ] && asked_target "$name" "$marks" || break
        moved=$((moved + 1))
        echo "  note: a start with old keys: name $i was answered, and the network beneath changed before its way was read; asked again" >&2
    done
    [[ "$went" == "odoh lab-relay lab-target-"[ab] ]] ||
        fail "a start with old keys: name $i went by '$went', not by Oblivious DoH; what is held or missing: $(holds | paste -sd, -)"
done
own_doh=$(own_doh_in "$(dump)")
[[ "$own_doh" =~ ^[0-9]+$ ]] || fail "a start with old keys: the dump does not say how many names went by a target's own DoH ('$own_doh')"
# A lookup gives the pairs 3.4 s in all (the engine's PAIRS_TIME), the wait for a target's new key among them, and then goes on to the
# target's own DoH, as strict mode off allows. So on a computer so slow that the first answer through the relay came later than that
# after the tunnel, names asked meanwhile may have gone so; one did in CI run 51849376754, on Android 15. That is said, not hidden,
# and any that went so where the relay had answered in time fails.
if [ "$own_doh" -ne "$started_with" ]; then
    first_relayed=$(tail -n +$((relayed_before + 1)) <<<"$("$LAB" log relay 2>/dev/null | tr -d '\000')" |
        sed -n 's|^\([0-9]*\)/\([0-9]*\)/\([0-9]*\) \([0-9:.]*\) relayed to .*: 200$|\1-\2-\3 \4|p' | sed -n 1p)
    waited=$(($(date -u -d "${first_relayed:-1970-01-01}" +%s%3N) - up_by))
    [ "$waited" -ge 3400 ] ||
        fail "a start with old keys: $((own_doh - started_with)) names went by a target's own DoH or a preset, the relay's first answer $waited ms after the tunnel"
    echo "  note: a start with old keys: $((own_doh - started_with)) names went by a target's own DoH, the relay's first answer only $waited ms after the tunnel" >&2
fi
ok "a start with old keys: the first names went by Oblivious DoH, $((own_doh - started_with)) of all apps' by a target's own DoH (they took$took)"
# The precheck, once the lab is up: a failure, never a skip.
expect "a local name through the network part reaches the lab's resolver" "$(lookup printer.home.arpa)" 192.168.1.50
# Android's own check of the network: where the emulator reaches the internet, its "validated" reaches the engine
# by the real path; where it cannot (its own resolver is the lab's), the engine is told so.
validated=""
for _ in $(seq 1 20); do
    grep -q "dns-validated 1" <<<"$(dump)" && { validated=android; break; }
    sleep 1
done
if [ -n "$validated" ]; then
    ok "Android's own validation of the network reached the engine"
    validated_again=android
else
    dump dns-validated on >/dev/null
    ok "Android cannot validate the network here (its resolver knows only the lab's names): the engine is told it is"
    validated_again=on
fi

# 0. "Notify me" without Android's leave to notify (Android 13 and later): the switch asks; refused, it stays off
# and the screen says why (review R-M3). Then the leave, as W9's onboarding will ask it.
if all_steps && [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -ge 33 ]; then
    adb shell pm revoke "$PKG" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
    start_w -n "$PKG/$NETWORK_SCREEN" >/dev/null
    scroll_to "Notify me while names go to the network" || fail "the screen has no \"Notify me\" switch"
    tap_starting "Notify me while names go to the network" || fail "the \"Notify me\" switch could not be tapped"
    denied=""
    for _ in $(seq 1 10); do
        tap_id "com.android.permissioncontroller:id/permission_deny_button" && { denied=yes; break; }
        sleep 1
    done
    [ -n "$denied" ] || fail "turning \"Notify me\" on did not ask for Android's leave to notify"
    sleep 1
    scroll_to "Android does not let Datapavan show notifications" || fail "refused, the screen does not say why"
    grep -q "dns-notify off" <<<"$(dump)" || fail "refused, \"Notify me\" did not stay off"
    ok "refused Android's leave to notify, \"Notify me\" stayed off and the screen said why"
    adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
fi

# 1. ODoH by default; nothing to the network's resolver; no lookup of the network part's own.
resolver_mark=$(mark resolver)
# Which pair answers first depends on time: the second pair is asked after the hedge's 400 ms, and on CI's slower
# emulator it can answer first (run 44796928789). Either is ODoH through the lab's relay; the order itself is held by
# the ladder's unit tests and by step 8, which holds a pair. What this step proves is that the name goes by ODoH and
# nothing reaches the network's resolver.
probe=$(lookup probe.dnslab.test)
case "$probe" in
    10.53.1.1) target=target-a ;;
    10.53.2.2) target=target-b ;;
    *) fail "a direct app's name goes by ODoH to a lab target: got '$probe', wanted 10.53.1.1 or 10.53.2.2" ;;
esac
ok "a direct app's name goes by ODoH ($target answered)"
expect "the network part's way" "$(way)" "odoh lab-relay lab-$target"
name=$(fresh)
target_mark=$(mark "$target")
lookup "$name" >/dev/null
asked "$target" "$name" "$target_mark" || fail "the target of the network part's way ($target) was not asked $name"
asked resolver "$name" "$resolver_mark" && fail "the network's resolver saw $name"
asked resolver "probe.dnslab.test" "$resolver_mark" && fail "the network's resolver saw probe.dnslab.test"
asked resolver "dnslab.test" "$resolver_mark" && fail "the network's resolver saw a name of the lab's servers: the network part looked one up"
ok "the network's resolver saw none of these names, nor any of the lab's servers"

# 1b. The tunnel set up again (ADR 0044, unit 12b): the engine that takes it has the resolver before its first
# packet, so no lookup slips to the network's resolver meanwhile.
resolver_mark=$(mark resolver)
dump setup-again >/dev/null
names=""
for _ in 1 2 3; do
    name=$(fresh)
    names="$names $name"
    lookup "$name" >/dev/null
done
for name in $names; do
    asked resolver "$name" "$resolver_mark" && fail "after the tunnel was set up again, the network's resolver saw $name"
done
ok "the tunnel set up again, and the network's resolver saw none of the lookups around it"

# 2. Android's opportunistic DNS over TLS: port 853 at the network part's address refused, lookups on port 53.
PRIVATE_MODE=$(adb shell settings get global private_dns_mode | tr -d '\r')
adb shell settings put global private_dns_mode opportunistic
sleep 3
# Either lab pair, as in step 1: the second pair is asked after the hedge's 400 ms, and on CI's slower emulator its
# target can answer first (CI run 44906315436); the property is that the name goes by ODoH, not which pair won.
probe=$(lookup probe.dnslab.test)
case "$probe" in
    10.53.1.1 | 10.53.2.2) ;;
    *) fail "with Private DNS on automatic, a name did not go by ODoH to a lab target: got '$probe', wanted 10.53.1.1 or 10.53.2.2" ;;
esac
[[ "$(way)" == odoh* ]] || fail "with Private DNS on automatic, the network part's way is not ODoH: $(way)"
ok "with Private DNS on automatic, names still go by ODoH ($probe)"
# The network part's DNS addresses, of the set the tunnel took (ADR 0041): Android may try either family.
read -r dns4 dns6 < <(sed -n 's/^ *addresses [^ ]* [^ ]* \([^ ]*\) [^ ]* \([^ ]*\)$/\1 \2/p' <<<"$(dump)")
refused=0
for _ in $(seq 1 30); do
    refused=$(grep -cE "^ *flow tcp [^ ]+ (${dns4//./\\.}|\[$dns6\]):853 [0-9]+ refused" <<<"$(dump)" || true)
    [ "$refused" -ge 1 ] && break
    sleep 1
done
if [ "$refused" -lt 1 ]; then
    grep -E '^ *(addresses|flow tcp .*:853 )' <<<"$(dump)" >&2 || true
    fail "Android's DNS over TLS to the network part's addresses ($dns4, $dns6) at port 853 was never seen refused"
fi
ok "flows to the network part's address at port 853 refused: $refused"
adb shell settings put global private_dns_mode "${PRIVATE_MODE/null/off}"
PRIVATE_MODE=""

# What the resolver learned (its holds) stays across a change of strict or of the choice (review R-m1), but not of
# the pairs, whose steps are others then: a step that needs the ways fresh changes the pairs and back.
fresh_resolver() {
    dump dns-pairs "'lab-relay>lab-target-b'" >/dev/null
    dump dns-pairs default >/dev/null
    [ "$(held)" = 0 ] || fail "a change of pairs did not start the ways afresh: $(held) held"
}

# Steps 3 to 7 are not ODoH's (DNSLAB_ONLY=odoh leaves them out); they keep their indentation.
if all_steps; then
# 3. The user's preset (DoH, then DoT) and own resolver.
dump dns-choice preset lab-doh >/dev/null
expect "the DoH preset answers" "$(lookup probe.dnslab.test)" 10.53.3.3
dump dns-choice preset lab-dot >/dev/null
expect "the DoT preset answers" "$(lookup probe.dnslab.test)" 10.53.4.4
dump dns-choice doh "https://doh.dnslab.test:${FRONT_doh##*:}/dns-query" 10.0.2.2 >/dev/null
expect "the user's own DoH resolver answers" "$(lookup probe.dnslab.test)" 10.53.3.3

# 3a. The network beneath changes while a DoT connection is open (the DoT crash, docs/ci-flakes.md, CI run 45033044776).
# Closing a TLS socket writes its close notice, and the network part's callbacks run on the main thread, where Android
# refuses network I/O: the process crashed with its tunnel whenever a switch came within a minute of a DoT lookup.
# A real switch reaches this only when the lookup, the idle timer and Android's choice of network line up, so the
# debug build's `dns-network-changed` runs the callbacks' own call, on the main thread as Android runs dump, with a
# connection certainly open. "Only this resolver" keeps every lookup on DoT, and the DoT server's own log proves it.
dump dns-only on >/dev/null
# dns-choice takes the words after it: last in its call.
dump dns-choice preset lab-dot >/dev/null
dot_mark=$(mark dot)
name=$(fresh)
lookup "$name" >/dev/null
asked dot "$name" "$dot_mark" || fail "only the DoT preset: the lab's DoT server was not asked $name ($(way))"
dot_open() { sed -n 's/^ *dot-connections \([0-9]*\) [0-9]*$/\1/p' <<<"$(dump dot-connections)"; }
[ "$(dot_open)" -ge 1 ] 2>/dev/null || fail "no DoT connection open before the change: '$(dump dot-connections | grep dot-connections)'"
# pidof fails when no such process runs: that is what the check reads, so it must not end the script unsaid.
pid_before=$(adb shell pidof "$PKG:network" | tr -d '\r' || true)
[ -n "$pid_before" ] || fail "the network part's process ($PKG:network) is not running before the change"
change_mark=$(log_mark)
# The count is read in the same dump call, right after the change: the connections of the network before must be out
# at once. Read later, any app's lookup (every app goes through the tunnel here) could have opened a new one, rightly.
after_change=$(dump dns-network-changed dot-connections || true)
changed=$(grep -c '^ *dns-network-changed done$' <<<"$after_change" || true)
open_after=$(sed -n 's/^ *dot-connections \([0-9]*\) [0-9]*$/\1/p' <<<"$after_change")
sleep 2
pid_after=$(adb shell pidof "$PKG:network" | tr -d '\r' || true)
[ "$changed" = 1 ] && [ -n "$pid_after" ] && [ "$pid_after" = "$pid_before" ] ||
    fail "the network part did not survive a change of the network beneath with a DoT connection open (process $pid_before, now ${pid_after:-none})"
no_crash_since "$change_mark" || fail "$(crash_said $? verify-dns.sh "$PKG"), at the change of the network beneath"
vpn_still_up "$PKG" || fail "the tunnel went down at the change of the network beneath: $VPN_READ"
[ "$open_after" = 0 ] ||
    fail "the DoT connections of the network before still took queries right after the change: '$(grep dot-connections <<<"$after_change")'"
dot_mark=$(mark dot)
name=$(fresh)
lookup "$name" >/dev/null
asked dot "$name" "$dot_mark" || fail "after the change, the lab's DoT server was not asked $name ($(way))"
[ "$(dot_open)" -ge 1 ] 2>/dev/null || fail "after the change, no new DoT connection: '$(dump dot-connections | grep dot-connections)'"
ok "the network beneath changed with a DoT connection open: the network part kept running, closed it, and opened a new one"
dump dns-only off >/dev/null
dump dns-choice odoh >/dev/null

# 3b. The speed budget (ADR 0039, "The speed budget of direct apps' names"): the network part's own cost of each way in
# the lab, where every server is a few milliseconds away, written as ADR 0039 writes the budget on real networks:
# against plain DNS timed in the same step. The engine times each exchange it hands over and answers, per carry (latency
# CARRY COUNT P50 P95, in ms). Each way's lookups go one for one with fresh local names under home.arpa, which only the
# network's resolver answers (the lab's with NXDOMAIN, which the engine times as an answer), so that a stall of the
# emulator, which holds every process on it, falls on both carries alike; the durations are cleared before each way, so
# that only its own exchanges count; and each way gets BUDGET_LOOKUPS lookups, so that its p95 is not its largest few
# (CI's runs 44899858955, 44905337897, 44910873200 and 44910928225, docs/ci-flakes.md). The bounds: each way's p50
# at most 100 ms above plain DNS's, its p95 at most 250 ms above plain DNS's, and plain DNS's own p50 through the
# network part at most 100 ms, so that a slowness common to every carry still fails. No retry. The CPU time the network
# process spends per lookup is read from its /proc/PID/stat (ticks of 10 ms).
BUDGET_LOOKUPS=100
BUDGET_P50_ABOVE_MS=100
BUDGET_P95_ABOVE_MS=250
BUDGET_PLAIN_P50_MS=100
network_pid=$(adb shell pidof "$PKG:network" | tr -d '\r')
[ -n "$network_pid" ] || network_pid=$(adb shell pidof "$PKG" | tr -d '\r')
cpu() { adb shell cat "/proc/$network_pid/stat" | tr -d '\r' | awk '{print $14 + $15}'; }
# Looks the names $1 (by commas) up in the workload app, in order, in one process (fresh names: no cache answers);
# sets LOGGED to how many of them it logged an answer or a failure for. Called in this shell, never in a command
# substitution: its clear's mark (adb-ui.sh's LOG_CLEARED_AT) must reach the reads of the workload's log that follow,
# or on Android 10 and 11, whose logcat -c leaves lines, they read the warm-up's lines too (101 of the 100 names,
# 2026-12-09).
lookups() {
    adb shell am force-stop "$WORKLOAD"
    clear_workload_log
    start_w -n "$WORKLOAD/.WorkActivity" --es names "$1" >/dev/null
    for _ in $(seq 1 180); do
        grep -qx done <<<"$(workload_log)" && break
        sleep 1
    done
    LOGGED=$(grep -cE '^(resolved|resolve) ' <<<"$(workload_log)" || true)
}
# The figures of carry $1 in the dump $2: COUNT P50 P95.
latency_of() { sed -n "s/^ *dns-latency $1 \([0-9]*\) \([0-9]*\) \([0-9]*\)$/\1 \2 \3/p" <<<"$2"; }
# A token of this run: the names below are new to every cache, the emulator's own across runs included.
stamp=$RANDOM
k=0
for choice in "odoh" "preset lab-doh" "preset lab-dot"; do
    k=$((k + 1))
    case $choice in
        odoh) carry=odoh ;;
        "preset lab-doh") carry=doh ;;
        *) carry=dot ;;
    esac
    # shellcheck disable=SC2086 # the choice's words are the dump's arguments
    dump dns-choice $choice >/dev/null
    # Warm, as the budget on real networks is: the way's first exchange opens its connection, which the network part
    # then keeps.
    lookups "name-${stamp}${k}0000.dnslab.test,warm-$stamp-$k.home.arpa"
    # name-N.dnslab.test answers 10.53.0.(N mod 256) on every way; a local name the lab's resolver does not hold
    # gets NXDOMAIN.
    names=""
    for i in $(seq 1 "$BUDGET_LOOKUPS"); do
        names="$names,name-${stamp}${k}$(printf %04d "$i").dnslab.test,plain-$stamp-$k-$i.home.arpa"
    done
    dump dns-times-clear >/dev/null
    before=$(cpu)
    lookups "${names#,}"
    logged=$LOGGED
    after=$(cpu)
    [ "$logged" -eq $((2 * BUDGET_LOOKUPS)) ] ||
        fail "$choice: the workload app logged $logged of its $((2 * BUDGET_LOOKUPS)) lookups within 180 s"
    answered=$(grep -c "^resolved name-${stamp}${k}[0-9]*\.dnslab\.test 10\.53\.0\." <<<"$(workload_log)" || true)
    [ "$answered" -eq "$BUDGET_LOOKUPS" ] || fail "$choice: $answered of the $BUDGET_LOOKUPS names of the way got their address"
    status=$(dump)
    read -r count p50 p95 < <(latency_of "$carry" "$status") || true
    read -r plain_count plain_p50 plain_p95 < <(latency_of network "$status") || true
    figures="$carry p50 ${p50:-?} ms, p95 ${p95:-?} ms (${count:-0} exchanges); plain DNS in the same step p50 ${plain_p50:-?} ms, p95 ${plain_p95:-?} ms (${plain_count:-0} exchanges)"
    [ "${count:-0}" -ge "$BUDGET_LOOKUPS" ] || fail "too few $carry exchanges timed in the lab: $figures"
    [ "${plain_count:-0}" -ge "$BUDGET_LOOKUPS" ] || fail "too few exchanges of plain DNS timed beside $carry in the lab: $figures"
    [ "$plain_p50" -le "$BUDGET_PLAIN_P50_MS" ] && [ "$p50" -le $((plain_p50 + BUDGET_P50_ABOVE_MS)) ] &&
        [ "$p95" -le $((plain_p95 + BUDGET_P95_ABOVE_MS)) ] ||
        fail "$carry in the lab over the budget of ADR 0039 (the way's p50 at most $BUDGET_P50_ABOVE_MS ms above plain DNS's, its p95 at most $BUDGET_P95_ABOVE_MS ms above, plain DNS's p50 at most $BUDGET_PLAIN_P50_MS ms): $figures"
    ok "$carry in the lab, within the budget (ADR 0039): $figures; the network part's CPU per lookup $(( (after - before) * 10 / (2 * BUDGET_LOOKUPS) )) ms ($((2 * BUDGET_LOOKUPS)) lookups, half of them local)"
done
dump dns-choice odoh >/dev/null

# 4. Strict, every encrypted way down.
dump dns-strict on >/dev/null
for front in relay target-a target-b doh; do "$LAB" censor "$front" drop >/dev/null; done
"$LAB" censor dot block >/dev/null
resolver_mark=$(mark resolver)
name=$(fresh)
expect "strict, every way down: the app gets no address" "$(lookup "$name")" failed
asked resolver "$name" "$resolver_mark" && fail "strict: the network's resolver saw $name"
[[ "$(way)" == failing* ]] || fail "strict: the state does not say failing: $(way)"
ok "strict sent nothing to the network's resolver, and the network part's state says $(way)"
expect "strict: a local name still goes to the network's resolver" "$(lookup printer.home.arpa)" 192.168.1.50

# Whether the notification $1 of the network part's is shown now: a NotificationRecord of the network part's, the list of the
# notifications Android shows. The match on "id=" anywhere in the dump, as before, still found it a second after the
# fallback ended on dp-api29 (2026-12-09); a line of another section, or a removal that takes longer there, would do so.
notice_shown() {
    adb shell dumpsys notification --noredact </dev/null | tr -d '\r' |
        awk -v pkg="pkg=$PKG" -v id=" id=$1 " 'index($0, "NotificationRecord(") && index($0, pkg) && index($0, id) { found = 1 } END { exit !found }'
}
# The fallback's.
fallback_notice() { notice_shown 7203; }

# 5. Outside strict: the fallback, its notification, and its end.
dump dns-strict off dns-notify on >/dev/null
name=$(fresh)
resolver_mark=$(mark resolver)
lookup "$name" >/dev/null
asked resolver "$name" "$resolver_mark" || fail "outside strict the network's resolver was not asked $name"
[[ "$(way)" == fallback* ]] || fail "the state does not say fallback: $(way)"
sleep 1
within 10 fallback_notice || fail "the fallback's notification is not shown"
ok "outside strict the network's resolver answered, the state says $(way), and the notification shows"
all_pass
# Target A's operator's own DoH answers as target A does: the way, not the address, says ODoH is back.
climbed=""
for _ in $(seq 1 40); do
    lookup "$(fresh)" >/dev/null
    if [[ "$(way)" == odoh* ]]; then climbed=yes; break; fi
    sleep 3
done
[ -n "$climbed" ] || fail "the names did not climb back to ODoH once the ways answered"
[[ "$(way)" == "odoh lab-relay lab-target-"[ab] ]] || fail "the network part's way once the ways came back is not ODoH through a lab pair: $(way)"
ok "the network part's way once the ways came back ($(way))"
notice_gone() { ! fallback_notice; }
within 10 notice_gone || fail "the notification stayed after the fallback ended: $(adb shell dumpsys notification --noredact </dev/null | tr -d '\r' | grep -E 'NotificationRecord.* id=7203 ' | head -2)"
ok "the fallback ended and its notification went"

# 5b. "Only Oblivious DoH" (ADR 0042, "Only Oblivious DoH"; since 2026-12-26). Its line in the dump is the engine's own.
only_odoh() { sed -n 's/^ *dns-only-odoh //p' <<<"$(dump)"; }
# How many lookups a way below the pairs, or the network's resolver, has answered, of every app: a name of the internet alone,
# since local ones are counted apart.
by_others() { sed -n 's/^ *dns-answers odoh [0-9]* doh \([0-9]*\) dot \([0-9]*\) network \([0-9]*\) .*/\1 \2 \3/p' <<<"$(dump)" | tail -1; }
# Asks a new name that every way answers, and sets ASKED to it, GOT to its address and WENT to the way after it. Android may
# change the network beneath between the name and the reading of its way, which the network part then forgets, as it should,
# and says "none" (CI run 51828983498): such a name is asked again under another, three times in all at most, each time with a
# note. A name that got no address has no way to lose: that is told from its address alone.
ask_name() {
    local i
    for i in 1 2 3; do
        ASKED="name-$RANDOM$RANDOM.dnslab.test"
        GOT=$(lookup "$ASKED")
        WENT=$(way)
        [ "$WENT" = none ] && [ "$GOT" != failed ] || return 0
        echo "  note: $ASKED was answered ($GOT), and the network beneath changed before its way was read; asked again ($i)" >&2
    done
}
dump dns-only-odoh on >/dev/null
expect "\"Only Oblivious DoH\" is on in the engine" "$(only_odoh)" on
others=$(by_others)
[[ "$others" =~ ^[0-9]+\ [0-9]+\ [0-9]+$ ]] || fail "only ODoH: the dump does not say how many names went by other ways ('$others')"
ask_name
[[ "$WENT" == odoh* ]] || fail "only ODoH: $ASKED went by '$WENT' ($GOT)"
ok "only ODoH: a name goes by a pair ($WENT)"
# A name that no server answers, as a dead tracker's, asked by adb's shell, whose lookups go through the tunnel too, beside
# one of the workload's that every server answers.
silent="silent-$RANDOM$RANDOM.dnslab.test"
targets=$(target_marks)
adb shell "timeout 20 toybox ping -c 1 -W 1 $silent" </dev/null >/dev/null 2>&1 &
silent_pid=$!
silent_asked() { asked_target "$silent" "$targets"; }
within 10 silent_asked || fail "only ODoH: no target was asked the name that nobody answers ($silent)"
ask_name
[ "$GOT" != failed ] && [[ "$WENT" == odoh* ]] || fail "only ODoH: beside a name that nobody answers, $ASKED got '$GOT', by '$WENT'"
wait "$silent_pid" || true
[[ "$(way)" != failing* ]] || fail "only ODoH: one name that nobody answers had the state say that names have no answer: $(way)"
ok "only ODoH: a name that nobody answers took none from the name beside it ($GOT, $WENT)"
# The relay's connections reset. The marks before the first name asked after it, of every server that a name could reach.
"$LAB" censor relay reset >/dev/null
marks="$(target_marks) $(mark doh) $(mark dot) $(mark resolver)"
nobody_asked() {
    local a b doh dot resolver
    read -r a b doh dot resolver <<<"$marks"
    ! { asked target-a "$1" "$a" || asked target-b "$1" "$b" || asked doh "$1" "$doh" || asked dot "$1" "$dot" || asked resolver "$1" "$resolver"; }
}
# Up to three names: a connection the phone had open before is reset with the first, and a change of the network beneath has
# the network part begin anew.
failing=""
for _ in 1 2 3; do
    ask_name
    [ "$GOT" = failed ] || fail "only ODoH, the relay reset: $ASKED got '$GOT', by '$WENT'"
    nobody_asked "$ASKED" || fail "only ODoH, the relay reset: a server of the lab was asked $ASKED"
    [[ "$WENT" == failing* ]] && { failing=yes; break; }
done
[ -n "$failing" ] || fail "only ODoH, the relay reset: the state does not say that names have no answer: $WENT; $(holds | paste -sd, -)"
ok "only ODoH, the relay reset: the app gets no address, no server of the lab is asked for the name, and the state says $WENT"
# At once: Android waits five seconds and more for a lookup that nobody answers, where "server failure" ends it.
ask_name
took=$(sed -n "s/^resolve-ms $ASKED \([0-9]*\)$/\1/p" <<<"$(workload_log)" | tail -1)
[ "$GOT" = failed ] && [[ "$took" =~ ^[0-9]+$ ]] && [ "$took" -lt 2500 ] ||
    fail "only ODoH, the relay reset: the next name got '$GOT' after '$took' ms, not a failure within 2.5 s"
nobody_asked "$ASKED" || fail "only ODoH, the relay reset: a server of the lab was asked $ASKED"
expect "only ODoH, the relay reset: a local name still goes to the network's resolver" "$(lookup printer.home.arpa)" 192.168.1.50
expect "only ODoH: how many names of any app other ways answered (DoH DoT network), as before it" "$(by_others)" "$others"
ok "only ODoH, the relay reset: the next name failed in $took ms"
# The screen says so, and its button is the way back.
start_w -n "$PKG/$NETWORK_SCREEN" >/dev/null
# What the names' section says, from its heading down, for a failure's words.
names_section() {
    scroll_to "How apps that go directly look up names" || { echo "(no such section)"; return 0; }
    local screen
    screen=$(adb shell cat "$DUMP" 2>/dev/null) || true
    grep -oE "text=(\"[^\"]+\"|'[^']+')" <<<"$screen" | sed -n '/How apps that go directly/,$p' | cut -c1-90 | sed -n 1,8p | paste -sd ' ' -
}
scroll_to "Oblivious DoH does not answer on this network" ||
    fail "only ODoH: the screen does not say that names have no answer, the way being '$(way)'; it says $(names_section)"
within 20 notice_shown 7208 || fail "only ODoH: the notification that names have no answer is not shown"
scroll_to "Use other encrypted ways for one hour" && tap_starting "Use other encrypted ways for one hour" || fail "only ODoH: the screen has no button that pauses it, or it could not be tapped"
paused() { [[ "$(only_odoh)" == paused* ]]; }
within 10 paused || fail "only ODoH: the button did not pause it: $(only_odoh)"
left=$(only_odoh)
[ "${left#paused }" -gt 3500 ] && [ "${left#paused }" -le 3600 ] || fail "only ODoH: the pause is not of an hour: $left"
resolver_mark=$(mark resolver)
ask_name
[ "$GOT" != failed ] && [[ "$WENT" == doh-target* || "$WENT" == preset* ]] || fail "only ODoH, paused: $ASKED got '$GOT', by '$WENT'"
asked resolver "$ASKED" "$resolver_mark" && fail "only ODoH, paused: the network's resolver saw $ASKED"
within 10 notice_shown 7209 || fail "only ODoH: the notification of the pause is not shown"
no_answer_gone() { ! notice_shown 7208; }
within 10 no_answer_gone || fail "only ODoH: the notification that names have no answer stayed after the pause brought them"
ok "only ODoH, paused with the screen's button ($left s left): a name goes by $WENT, not to the network's resolver, and the notification says so"
# The relay answers again: its pairs are asked at their holds' end, and the first name they answer ends the pause.
"$LAB" censor relay pass >/dev/null
back=""
for _ in $(seq 1 40); do
    ask_name
    [[ "$WENT" == odoh* ]] && { back=yes; break; }
    sleep 3
done
[ -n "$back" ] || fail "only ODoH, paused: the names did not go by ODoH again once the relay answered: $WENT; $(holds | paste -sd, -)"
expect "only ODoH: the pause is over once a pair answers" "$(only_odoh)" on
pause_notice_gone() { ! notice_shown 7209; }
within 10 pause_notice_gone || fail "only ODoH: the notification of the pause stayed after it"
others=$(by_others)
ask_name
[[ "$WENT" == odoh* ]] || fail "only ODoH, after the pause: $ASKED went by '$WENT' ($GOT)"
expect "only ODoH, after the pause: no other way answers a name of any app" "$(by_others)" "$others"
ok "only ODoH: the pause ended by itself, and its notification with it"
dump dns-only-odoh off >/dev/null
expect "\"Only Oblivious DoH\" is off in the engine" "$(only_odoh)" off

# 6. The censor's methods one by one.
# Step 5's drops held the rungs below ODoH for their back-off (up to ladder::BACKOFF_MOST, a minute), and ODoH
# answering again does not end those holds: a rung below is tried only while the ones above are held. The reset
# below asks that the next rung answers, so it starts once nothing is held; the network part falling back to the network
# while every encrypted way is held is right (CI's run 44877347782 met it on a slower emulator).
released=""
for _ in $(seq 1 45); do
    if [ "$(held)" = 0 ]; then released=yes; break; fi
    sleep 2
done
[ -n "$released" ] || fail "the holds of step 5 did not end within 90 s: held $(held)"
"$LAB" censor relay reset-sni relay.dnslab.test >/dev/null
name=$(fresh)
lookup "$name" >/dev/null
[[ "$(way)" == doh-target* || "$(way)" == preset* ]] || fail "a reset on the relay's name did not move to the next way: $(way)"
ok "a reset on the relay's server name: the next way answers ($(way)); held $(held)"
"$LAB" censor relay pass >/dev/null
expect "ODoH stays held after a reset, though the relay answers again" "$(lookup probe.dnslab.test)" "$(lookup probe.dnslab.test)"
[[ "$(way)" != odoh* ]] || fail "ODoH was not held after the reset"
ok "ODoH held after the reset ($(way))"
dump dns-choice preset lab-dot >/dev/null
"$LAB" censor dot block >/dev/null
name=$(fresh)
lookup "$name" >/dev/null
[[ "$(way)" != choice ]] || fail "port 853 blocked: the DoT preset still answered"
ok "port 853 blocked: the next way answers ($(way))"
# "Only this resolver" (review R-M1): nothing else is asked, the network's resolver included.
dump dns-only on >/dev/null
targets=$(target_marks)
resolver_mark=$(mark resolver)
name=$(fresh)
expect "port 853 blocked, only this resolver: the app gets no address" "$(lookup "$name")" failed
asked_target "$name" "$targets" && fail "only this resolver: a target was asked $name"
asked resolver "$name" "$resolver_mark" && fail "only this resolver: the network's resolver saw $name"
ok "only this resolver: nothing else was asked ($(way))"
dump dns-only off >/dev/null
"$LAB" censor dot pass >/dev/null
dump dns-choice odoh >/dev/null
# An injected answer: never for a name that goes encrypted; for a local name, which only the network's resolver
# answers, and for any name once the fallback sends it there.
"$LAB" censor resolver inject >/dev/null
# ODoH is still held from the reset above: whichever encrypted way answers, its own address, never the forged one.
encrypted=$(lookup probe.dnslab.test)
case $encrypted in
    10.53.1.1 | 10.53.2.2 | 10.53.3.3 | 10.53.4.4) ok "an injected answer never reaches a name that goes encrypted ($encrypted, $(way))" ;;
    *) fail "with the network's resolver forging answers, a name that goes encrypted got '$encrypted'" ;;
esac
expect "an injected answer reaches a local name, which only the network's resolver answers" "$(lookup printer.home.arpa)" 10.53.6.6
for front in relay target-a target-b doh; do "$LAB" censor "$front" drop >/dev/null; done
"$LAB" censor dot block >/dev/null
expect "outside strict, every way down: the injected answer reaches the app through the fallback" "$(lookup "$(fresh)")" 10.53.6.6
all_pass
"$LAB" censor resolver pass >/dev/null
dump dns-choice odoh >/dev/null

# 7. Behind a captive portal failures count (the fix's review, 2026-12-11: a network can make Android say it is behind
# one), and a reset holds a way only as long as a refusal, since a portal resets or answers every TLS hello: told the
# network is behind one and not validated, as Android says behind one (debug commands: no emulator here sits behind a
# real portal). The ways start afresh, so that no hold of the steps before is counted. Every encrypted front resets the
# TLS hello, which fails each step at once. Then the fronts pass again: a held step is not tried until its hold ends,
# so the holds go within seconds only if they were brief; off the portal a reset holds six minutes.
fresh_resolver
dump dns-validated off dns-portal on >/dev/null
sleep 1
status=$(dump)
grep -q "dns-portal 1" <<<"$status" && grep -q "dns-validated 0" <<<"$status" ||
    fail "the engine was not told the network is behind a captive portal and not validated: $(grep -E '^ *dns-(validated|portal) ' <<<"$status" | tr -d ' ' | tr '\n' ' ')"
for front in relay target-a target-b doh dot; do "$LAB" censor "$front" reset >/dev/null; done
lookup "$(fresh)" >/dev/null
made=$(held)
[ "$made" -ge 1 ] || fail "behind a captive portal, the failures held no way"
all_pass
cleared() { [ "$(held)" = 0 ]; }
within 40 cleared || fail "behind a captive portal, the resets' holds lasted longer than a refusal's: $(held) held after 40 s: $(holds | paste -sd, -)"
ok "behind a captive portal, the failures held ways ($made held), the resets only as long as a refusal (none held within 40 s)"
# No longer behind the portal, still not validated: the failures count (2026-12-11), as on any network.
for front in relay target-a target-b doh dot; do "$LAB" censor "$front" reset >/dev/null; done
dump dns-portal off >/dev/null
sleep 1
grep -q "dns-portal 0" <<<"$(dump)" || fail "the engine was not told the network is no longer behind a captive portal"
lookup "$(fresh)" >/dev/null
made=$(held)
[ "$made" -ge 1 ] || fail "not validated and not behind a captive portal, the failures held no way"
ok "not validated and not behind a captive portal, the failures held ways ($made held)"
# Validated, the portal having been there since the network was last validated: the holds made before go, as after a
# portal where the user signed in.
all_pass
dump dns-validated "$validated_again" dns-portal android >/dev/null
within 10 cleared || fail "once the network was validated, the holds made before stayed: $(held) held: $(holds | paste -sd, -)"
ok "once the network was validated, the holds made before went ($made held before, $(held) now)"

# 7b. Not validated, not behind a portal, ODoH dropped (2026-12-11): the relay and both targets, so that the dropped
# steps above the presets take longer than one lookup's deadline (4.5 s) to wait out, the pairs together and then each
# target's own DoH. Until 2026-12-11 no failure counted on a network Android had not validated, so every lookup waited
# them out again and failed, in strict as here (0 of 9 on an emulator started with -dns-server). Now the first
# lookup holds them, and every lookup after it is answered by a preset, one that meets steps whose holds have ended
# too: they have a second before the lookup goes on to the preset, known to answer by then, or not failed where two rungs
# have (Ladder::overdue). Until 2026-12-23 such a lookup waited them all out, and one or two of the six were let fail
# for it; on CI run 51251202579 the four came due at once at the last, which took 11.5 s. On run 51393811789 they came due
# at the first of the six, before any preset had been asked, and it failed after nine seconds. Android's own state where it cannot validate the network
# here; else the debug commands. First the control: the same lookups, each with the ways started afresh before it, so
# that none is held, as on every unvalidated network before: none is answered within its deadline (Android's later tries
# may be, by what the first try's failures held), so that what answers the lookups after within theirs is the holds.
if [ "$validated_again" = android ]; then
    dump dns-validated off dns-portal off >/dev/null
    state="told by the debug commands, Android having validated the network"
else
    dump dns-validated android dns-portal android >/dev/null
    state="Android's own state"
fi
sleep 1
status=$(dump)
grep -q "dns-validated 0" <<<"$status" && grep -q "dns-portal 0" <<<"$status" ||
    fail "the engine was not told the network is not validated and not behind a portal ($state): $(grep -E '^ *dns-(validated|portal) ' <<<"$status" | tr -d ' ' | tr '\n' ' ')"
fresh_resolver
dump dns-strict on >/dev/null
for front in relay target-a target-b; do "$LAB" censor "$front" drop >/dev/null; done
# Names that every way answers (name-N.dnslab.test: 10.53.0.(N mod 256)), new to every cache; fresh's names are known
# to none. Each result is the address or "failed", and how long Android's resolver took, in tenths of a second, as the
# workload app timed it (its line resolve-ms): the lookup's own time, which the deadline is of. Until 2026-12-23 the
# script timed it from the app's start, some 0.4 to 1.8 s more by the emulator. "-" where the app did not say.
stamp=$RANDOM$RANDOM
timed() {
    local got took
    got=$(lookup "$1")
    took=$(sed -n "s/^resolve-ms $1 \([0-9][0-9]*\)$/\1/p" <<<"$(workload_log)" | tail -1)
    [ -n "$took" ] || { echo "$got/-"; return; }
    echo "$got/$((took / 1000)).$((took % 1000 / 100))s"
}
# Whether a timed result came within one lookup's deadline, 4.5 s: Android asks again after a lookup fails, and a
# later try can be answered by what the first one's failures held, so only the time tells the first try's answer.
in_time() {
    local tenths=${1#*/}
    tenths=${tenths%s}
    [ "$tenths" != - ] && [ "$((10#${tenths/./}))" -lt 45 ]
}
# Whether a timed result took from a second to under 2.5 s.
a_trial() {
    local tenths=${1#*/}
    tenths=${tenths%s}
    [ "$tenths" != - ] && [ "$((10#${tenths/./}))" -ge 10 ] && [ "$((10#${tenths/./}))" -lt 25 ]
}
# Whether the first pair and a target's own DoH are on trial together: their holds have ended, and nothing asked them since. The
# other pair is on trial with them, or has no key and none is due: since 0.2.2 a target's key is one fetched in this run
# (core/net/src/targetkeys.rs), target-b's cannot be fetched while its front drops everything, and a pair without a key is asked
# nothing (CI run 51555118924, where this waited for a trial of it that could not come).
dropped_on_trial() {
    local now
    now=$(holds)
    grep -qxE 'odoh lab-relay lab-target-a failed 0 of [0-9]+' <<<"$now" &&
        grep -qxE 'odoh lab-relay lab-target-b (failed 0 of [0-9]+|key [1-9][0-9]*)' <<<"$now" &&
        grep -qxE 'doh-target lab-target-[ab] failed 0 of [0-9]+' <<<"$now"
}
control=""
for i in 1 2 3; do
    fresh_resolver
    control="$control $(timed "name-${stamp}1$i.dnslab.test")"
done
for got in $control; do
    [ "${got#*/}" != - ] || fail "the control: the workload app did not say how long a lookup took ($control)"
    if [[ "$got" == 10.53.* ]] && in_time "$got"; then
        fail "the control, the ways afresh before each lookup with ODoH dropped: a lookup was answered within its deadline, so the case below would not tell the holds' work ($control)"
    fi
done
fresh_resolver
first=$(timed "name-${stamp}20.dnslab.test")
ANSWERED_AFTER=6
answered=0
results=""
found=""
for i in $(seq 1 "$ANSWERED_AFTER"); do
    name="name-${stamp}2$i.dnslab.test"
    # What the lookup finds held, and on trial, for a failure: run 51251202579's logs could not say which came due.
    found="$found; before $i: $(holds | paste -sd, -)"
    doh_mark=$(mark doh)
    dot_mark=$(mark dot)
    got=$(timed "$name")
    if [[ "$got" == 10.53.0.* ]] && in_time "$got" && { asked doh "$name" "$doh_mark" || asked dot "$name" "$dot_mark"; }; then
        answered=$((answered + 1))
        results="$results ok/${got#*/}"
    else
        results="$results $got"
    fi
done
said="the control, the ways afresh before each:$control; then the first lookup $first, then$results; held $(held), way $(way); $state"
[ "$answered" -eq "$ANSWERED_AFTER" ] ||
    fail "not validated and not behind a portal, ODoH dropped: $answered of the $ANSWERED_AFTER lookups after the first answered by a preset within their deadline ($said; the holds$found)"
[[ "$(way)" == preset* ]] || fail "not validated and not behind a portal, ODoH dropped: the way is not a preset ($said)"
# And a lookup that finds the dropped ways' holds ended, waited for here: whether one of the six does is chance, and
# without the repair (Ladder::overdue) the six passed in three of five runs. On trial, the dropped ways have a second
# before the lookup goes on to the preset; Android 10 asks for AAAA and then A, so two seconds there. Without the repair no
# lookup that finds one takes under 2.5 s, since a dropped way fails no sooner, and one that finds these three is past its
# deadline. So only a time from 1 to 2.5 s shows the repair. A quicker one found them held again by another app's lookup,
# and shows nothing, as does a slower one within the deadline: waited for again, three times in all.
shown=""
due=""
for i in 1 2 3; do
    if ! within 75 dropped_on_trial; then
        due="$due; $i: not on trial together within 75 s ($(holds | paste -sd, -))"
        continue
    fi
    name="name-${stamp}3$i.dnslab.test"
    doh_mark=$(mark doh)
    dot_mark=$(mark dot)
    got=$(timed "$name")
    due="$due; $i: $got"
    [[ "$got" == 10.53.0.* ]] && in_time "$got" && { asked doh "$name" "$doh_mark" || asked dot "$name" "$dot_mark"; } ||
        fail "ODoH dropped: a lookup that found the dropped ways' holds ended was not answered by a preset within its deadline (${due#; }; $said)"
    a_trial "$got" && { shown=yes; break; }
done
[ -n "$shown" ] || fail "ODoH dropped: no lookup of three found the dropped ways' holds ended and was answered after their second (${due#; }; $said)"
ok "ODoH dropped, the dropped ways' holds ended: a preset answered once they had had their second (${due#; })"
ok "not validated and not behind a portal, ODoH dropped: $answered of the $ANSWERED_AFTER lookups after the first answered by a preset within their deadline, none in the control ($said)"
all_pass
dump dns-strict off dns-validated "$validated_again" dns-portal android >/dev/null
fi

# Steps 8 and 9 are not ODoH's either.
if all_steps; then
# 8. A WireGuard endpoint's name goes the encrypted way.
fresh_resolver
targets=$(target_marks)
resolver_mark=$(mark resolver)
key=$(python3 -I -c 'import base64,os; print(base64.b64encode(os.urandom(32)).decode())')
peer=$(python3 -I -c 'import base64,os; print(base64.b64encode(os.urandom(32)).decode())')
printf '[Interface]\nPrivateKey = %s\nAddress = 10.77.9.2/32\nDNS = 10.77.9.1\n[Peer]\nPublicKey = %s\nAllowedIPs = 0.0.0.0/0\nEndpoint = probe.dnslab.test:51820\n' "$key" "$peer" |
    adb shell run-as "$PKG" sh -c "'cat > files/wg-dns.conf'"
dump tunnel-add 9 wg-dns.conf >/dev/null
adb shell run-as "$PKG" rm -f files/wg-dns.conf
uid=$(adb shell cmd package list packages -U "$WORKLOAD" | tr -d '\r' | sed -n "s/^package:$WORKLOAD uid:\([0-9]*\)$/\1/p")
dump tunnel-route "$uid" 9 >/dev/null
start_w -n "$WORKLOAD/.WorkActivity" --es udp 10.77.9.1:7 >/dev/null
for _ in $(seq 1 15); do
    asked_target probe.dnslab.test "$targets" && break
    sleep 1
done
asked_target probe.dnslab.test "$targets" || fail "the endpoint's name did not go by ODoH"
asked resolver probe.dnslab.test "$resolver_mark" && fail "the endpoint's name reached the network's resolver"
state=$(sed -n 's/^ *tunnel 9 //p' <<<"$(dump)")
ok "the WireGuard endpoint's name went by ODoH, not to the network's resolver (tunnel state: $state)"
dump tunnel-remove 9 >/dev/null
# The workload app back on its own way: a removed configuration's apps wait for it otherwise.
dump tunnel-route "$uid" 0 >/dev/null

fresh_resolver
# 9. A network's search domains (review S-C1): a public suffix is refused; under the network's own domain, the
# encrypted way first, the network's resolver only for a name the internet does not know.
search=$(sed -n 's/^ *dns-search-set //p' <<<"$(dump dns-search "com,office.example")")
expect "the search domains the network part keeps of com and office.example" "$search" office.example
for _ in $(seq 1 10); do grep -q "dns-search office.example" <<<"$(dump)" && break; sleep 1; done
grep -q "dns-search office.example" <<<"$(dump)" || fail "the engine does not show the network's domain in use"
targets=$(target_marks)
resolver_mark=$(mark resolver)
expect "a name only the network knows, under its own domain" "$(lookup nas.office.example)" 192.168.1.60
asked_target nas.office.example "$targets" || fail "nas.office.example did not go the encrypted way first"
asked resolver nas.office.example "$resolver_mark" || fail "nas.office.example did not reach the network's resolver"
leak="leak-$RANDOM.example.com"
expect "a name under com, which the network set as its domain" "$(lookup "$leak")" failed
asked resolver "$leak" "$resolver_mark" && fail "a name under com reached the network's resolver"
ok "com refused as a search domain; office.example's name reached the network only after the internet did not know it"
dump dns-search "" >/dev/null
fi

fresh_resolver
# 10. A target's key rotated (review S-M1, S-C2): the pair that meets the 401 is held, the other carries the names;
# the key is fetched minutes later in the product, eight to ten seconds here, at the target's own addresses; then the
# pair answers again. Not one or two seconds, as until 2026-12-09: on dp-api29 the lookup came back after the new key
# was in, and the hold had ended before it was read.
dump dns-refresh 8 10 >/dev/null
# The step's precondition, made and named, not left to the order learned in the steps before: target-a's pair must be
# the one asked first, and its 401 must come back before the hedge's 400 ms ask target-b, since an attempt still running
# when the other pair answers is dropped with whatever it would have said (resolver.rs, resolve_with). On CI run
# 50458609334 (Android 10) target-b carried the name and nothing was held 1.4 s after the rotation. So the pairs are set
# again, which resets what the ladder learned and keeps the keys (Resolver::set: the ways are the same), and a lookup
# makes target-a's pair the way with its key of before, tried three times at most; and the lab's rotation ends only
# once target-a answers through the relay with its new key (scripts/dnslab.sh rotate), as it did before its restart.
# And the pairs are set once more after the rotation: another app's lookup during target-a's restart finds no target
# behind the relay, and holds the pair as refused, for 5 to 10 s. By all signs one did on CI runs 51237755030 (Android 14)
# and 51278494701 (Android 10), before the step's own lookup: that one never asked target-a, the check took the refusal's
# hold for the 401's and its end for the new key's fetch, and the lookup it then expected by target-a's pair was the first
# to meet the 401. Set again once target-a answers, the pair keeps no hold of the restart; and the step reads the hold's
# kind (held_by_401) and waits for the end of the 401's alone. The relay's log says what the target answered each time
# (scripts/dnslab/odoh-server-go/lab.patch), and CI keeps it.
for _ in 1 2 3; do
    dump dns-pairs "'lab-relay>lab-target-a'" >/dev/null
    dump dns-pairs default >/dev/null
    lookup "$(fresh)" >/dev/null
    [ "$(way)" = "odoh lab-relay lab-target-a" ] && break
done
expect "target-a's pair is the way before its key rotates" "$(way)" "odoh lab-relay lab-target-a"
"$LAB" rotate >/dev/null || fail "the lab's target-a did not rotate its key, or does not answer through the relay with its new key"
for _ in 1 2 3; do
    dump dns-pairs "'lab-relay>lab-target-a'" >/dev/null
    dump dns-pairs default >/dev/null
    target_b_mark=$(mark target-b)
    name=$(fresh)
    lookup "$name" >/dev/null
    held_by_401 && break
done
held_by_401 || fail "target-a's pair was not held by its 401; the holds: $(holds | paste -sd, -)"
asked target-b "$name" "$target_b_mark" || fail "after target-a's new key, the other pair did not carry $name"
ok "target-a's key rotated: the other pair carried the name ($(way)), target-a's held by its 401 ($(holds | paste -sd, -))"
# The fetch, eight to ten seconds after the 401: the next lookup after that time has it made aside, and still goes by the
# other pair, so that target-a sees the phone's address apart from any name it is asked.
within 30 target_a_key || fail "the time to fetch target-a's new key did not come: $(holds | paste -sd, -)"
target_b_mark=$(mark target-b)
name=$(fresh)
lookup "$name" >/dev/null
asked target-b "$name" "$target_b_mark" || fail "the lookup that had target-a's key fetched did not go by the other pair"
within 10 target_a_key here || fail "target-a's new key was not fetched: $(holds | paste -sd, -)"
dump dns-refresh off >/dev/null
# The first pair alone, its key kept across the change: it answers with the new key.
dump dns-pairs "'lab-relay>lab-target-a'" >/dev/null
target_mark=$(mark target-a)
name=$(fresh)
lookup "$name" >/dev/null
asked target-a "$name" "$target_mark" || fail "target-a's pair did not answer again after its new key"
expect "the way after target-a's new key" "$(way)" "odoh lab-relay lab-target-a"
dump dns-pairs default >/dev/null
ok "target-a's new key was fetched apart from the lookup, and its pair answers again"

no_crash_since "$run_mark" || fail "$(crash_said $? verify-dns.sh "$PKG")"
ok "no crash"
if all_steps; then
    echo "== the DNS check passed"
else
    echo "== the DNS check's ODoH steps passed (1, 1b, 2, 10), through the relay $(sed -n 's/^lab-relay\t\([^\t]*\)\t.*/\1/p' "$WORK/data/relays.tsv")"
fi
