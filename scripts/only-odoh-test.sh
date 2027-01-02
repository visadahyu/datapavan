#!/usr/bin/env bash
# The test of scripts/only-odoh.sh, the steps of "Only Oblivious DoH" in the emulator checks: no device, but a phone made up for it,
# with a clock, a network, a relay, an Android that asks for its provider's name at 1, 2, 4 ... seconds, a screen of half pages and a
# list of notifications. Sound, each step passes on it; with each made-up fault it must fail, and for that fault's own reason: a check
# that passes on a phone that says nothing, or says too much, asks nothing. The faults "silent", "words-stay" and "row-holds" are the
# app as it was before 7202e74f, 1907873d and 6acd0366.
#
#   scripts/only-odoh-test.sh [path/to/only-odoh.sh]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"
# shellcheck source=scripts/emulator-networks.sh
. "$ROOT/scripts/emulator-networks.sh"
# shellcheck source=scripts/only-odoh.sh
. "${1:-$ROOT/scripts/only-odoh.sh}"
T=$(mktemp -d)
trap 'rm -rf "${T:?}"' EXIT
PKG=org.example.net
NETWORK_SCREEN=org.example.Main
LAB=lab
FAULT=""
# Whether Android's log says nothing of its asks, as Android 15's.
QUIET=""
# What keeps the emulator's Wi-Fi from coming up anew: it "stays" though turned off, is "gone" for good, or is back "unrouted".
WIFI_ILL=""
KNOWN_FAULTS=" "

# The phone's state, a file each in WORK, a folder of the case's own, since a lookup is asked in a subshell.
is() { [ "$(cat "$WORK/$1")" = "$2" ]; }
put() { echo "$2" >"$WORK/$1"; }
get() { cat "$WORK/$1"; }
been() { [ -e "$WORK/$1" ]; }
fault() { [ "$FAULT" = "$1" ]; }
fresh_phone() {
    local pair
    WORK=$(mktemp -d "$T/case.XXXXXX")
    for pair in clock=1000 net=up relay=pass switch=off since= vpn=up provider=none address=no vpn_on=102 next=0 gap=1 way=none page=0 tool=in \
        stage=all count=100 flood=0 out_at=0 screen=on asked=0 asked_at=0 wifi=100 wifi_named=yes data=on setting=yes; do
        put "${pair%%=*}" "${pair#*=}"
    done
}
# Time passes, and with it what Android and the network part do by themselves.
sleep() {
    put clock $(($(get clock) + ${1%.*}))
    SECONDS=$((SECONDS + ${1%.*}))
    moves
}
fails_now() {
    [ -n "$(get since)" ] || put since "$(get clock)"
    put way failing
}
android_says() { [ -n "$QUIET" ] || printf '    %s.123  2323  5798 D NetworkMonitor/%s: Strict mode hostname %s\n' "$(get next)" "$1" "$2" >>"$WORK/provider-asks.txt"; }
moves() {
    local now
    now=$(get clock)
    while is vpn up && ! is provider none && is address no && [ "$(get next)" -le "$now" ]; do
        if { is switch on && is relay reset; } || fault never-again; then
            fails_now
            android_says "$(get vpn_on)" "resolution failed: p.test"
            android_says 100 "resolution failed: p.test"
        else
            put address yes
            put since ""
            put way "doh-target a"
            android_says "$(get vpn_on)" "resolved: PrivateDnsConfig{true:p.test/[/10.0.0.1]}"
        fi
        put next $(($(get next) + $(get gap)))
        if ! fault restless || [ "$(get gap)" -lt 16 ]; then put gap $(($(get gap) * 2)); fi
    done
    engine_asks "$now"
    if is out_at 0 || [ "$(get out_at)" -gt "$now" ]; then return; fi
    put tool out
}
# While names are out under a provider the engine asks a relay itself, a minute after they went out and after the last time, with the
# screen on. An answer ends that names are out, and Android, told so, looks at once.
engine_asks() {
    local since every=60
    since=$(get since)
    ! fault asks-often || every=10
    [ -n "$since" ] && is switch on && is vpn up && is net up && ! is provider none || return 0
    is screen on || fault asks-asleep || return 0
    [ "$1" -ge $((since + every)) ] && [ "$1" -ge $(($(get asked_at) + every)) ] || return 0
    ! fault asks-nobody || return 0
    ! { fault by-android && is relay pass; } || return 0
    put asked $(($(get asked) + 1))
    put asked_at "$1"
    is relay pass || return 0
    put since ""
    put way none
    if ! fault answer-untold; then
        put next $(($1 + 1))
        put gap 1
    fi
}
log_mark() { echo "$(get clock).000"; }
sdk_below() { [ "$SDK" -lt "$1" ]; }
ok() { echo "ok: $1"; }
fail() {
    echo "FAIL: $*"
    exit 1
}

lab() {
    put relay "$3"
    # Android looks of its own accord, whatever its wait was.
    ! { fault by-android && [ "$3" = pass ] && ! is provider none; } || put next $(($(get clock) + 5))
}
lookup() {
    local n=${1#name-} answer
    n=${n%%.*}
    answer="10.53.0.$((10#$n % 256))"
    if ! is provider none; then
        if is address yes || fault names-anyway; then echo "$answer"; else echo failed; fi
    elif is net down && fault engine-mute; then
        echo failed
    elif is net down || { is relay reset && is switch on; }; then
        fails_now
        echo failed
    elif fault not-back && been was-down; then
        echo failed
    else
        put since ""
        put way "odoh lab-relay lab-target-a"
        echo "$answer"
    fi
}
way() { if is way failing; then echo "failing $(($(get clock) - $(get since)))"; else get way; fi; }
dump() {
    while [ $# -gt 0 ]; do
        case $1 in
            dns-only-odoh)
                put switch "$2"
                shift
                ;;
            left-out-set)
                # Another list brings another network of the VPN's, on which Android has asked nothing yet.
                fault same-network || put vpn_on 105
                put next "$(get clock)"
                put gap 1
                fault keeps-names || put address no
                shift 2
                ;;
            owner-flood)
                put count $(($(get count) + $3))
                put flood 1
                shift 3
                ;;
            owner-bounds)
                if [ "$2" = off ]; then
                    fault stays-out || put tool in
                    put out_at 0
                    put stage all
                    shift
                else
                    put stage needed
                    # The set-up without the tool comes at a quiet moment, six seconds on, once the count is in the last eighth.
                    if [ "$(get count)" -ge $(($3 - ($3 - $2) / 8)) ] && ! fault never-out; then put out_at $(($(get clock) + 6)); fi
                    if [ "$(get count)" -ge "$3" ] || { fault stopped && [ "$3" -lt 1000000 ]; }; then put stage stopped; fi
                    shift 4
                fi
                ;;
        esac
        shift
    done
    echo "  private-dns $(if reads_it; then echo "strict $(get provider)"; else echo plain; fi)"
    echo "  private-dns-from setting $(if fault refused; then echo unread; elif is provider none || is setting no; then echo none; else echo provider; fi) networks $(if is wifi_named yes; then echo own,beneath; else echo -; fi)"
    echo "  dns-only-odoh $(if is switch paused; then echo "paused 3600"; else get switch; fi)"
    echo "  dns-notify $(if is switch off || fault notify-off; then echo off; else echo on; fi)"
    echo "  dns-answers odoh 3 doh 0 dot 0 network $(if fault in-plain; then echo 1; else echo 0; fi) failed 2 local 0 stale 0 cached 0"
    fault asked-unsaid || echo "  dns-asked-itself $(get asked)"
    echo "  owner-questions since-start $(get count) here $(get count)"
    echo "  owner-stage losing true stage $(get stage) tool-out $(if is tool out; then echo true; else echo false; fi)"
    is flood 0 || echo "  owner-flood kind tcp of 4000 done true"
}
# The network part goes by Android's setting; as it was before, by the networks alone ("by-networks"), or not told of a change ("deaf").
reads_it() {
    ! is provider none || return 1
    if fault by-networks; then is wifi_named yes; else is setting yes || fault deaf; fi
}
stage_is() { [ "$(dump | sed -n "s/^ *owner-stage .*$1 \([a-z-]*\).*/\1/p")" = "$2" ]; }
networks() {
    ! fault no-list || return 0
    if is net up || fault wifi-stays; then
        is wifi off || echo -n "$(get wifi) WIFI CONNECTED;"
        is data off || echo -n "101 MOBILE[LTE] CONNECTED;"
    fi
    echo "$(get vpn_on) VPN CONNECTED"
}
default_network() { if is wifi off; then echo 101; else get wifi; fi; }
vpn_is_up() { is vpn up; }
vpn_is_down() { is vpn down; }

# What the network screen says, one text a line, as the app writes it from its state.
says_failing() {
    echo "Oblivious DoH does not answer on this network. \"Only Oblivious DoH\" is on, so $1 cannot look up names until it does."
    fault no-button || echo "Use other encrypted ways for one hour"
}
section() {
    local n
    echo "Datapavan's VPN is on."
    echo "How apps that go directly look up names"
    is provider none || echo "Private DNS is set to p.test, which sees every app's names."
    if is switch paused; then
        fault pause-unsaid || echo '"Only Oblivious DoH" is paused until 15:40. Names may go to other operators.'
        echo "End the pause"
    elif [ -n "$(get since)" ] && is switch on && { is net up || fault words-stay; }; then
        if is provider none || fault apps-words; then
            says_failing "apps that go directly"
        elif ! fault silent && ! { fault words-late && been ended; }; then
            says_failing Datapavan
        fi
    elif is net down && fault strict-words; then
        echo "No encrypted way answers on this network. Strict is on, so apps that go directly cannot look up names until one does."
    elif is net up && is provider none; then
        echo "Names now go by Oblivious DoH."
        echo "Relay: A. Target: B. The relay sees your address but not the names."
        if fault words-left && been was-down; then echo "Use other encrypted ways for one hour"; fi
    fi
    echo "Where names go:"
    for n in 1 2 3 4 5; do echo "Choice $n"; done
    echo "Only Oblivious DoH"
    echo "When an app that goes directly looks up a name, the lookup goes by Oblivious DoH or gets no answer."
    if is tool out && ! fault row-holds; then
        echo "Until this phone restarts, your tool is left out of Datapavan's VPN, and its own lookups go to the network. \"Only Oblivious DoH\" does not hold for those lookups."
    fi
    if { is tool in || fault row-holds || fault both-rows; } && ! fault no-row; then
        echo "This holds for the names of your tool's and your WireGuard servers too."
    fi
    echo 'It also turns on the notification switch below.'
    echo "Strict: never the network's resolver"
    echo "On, as a part of it."
}
# A page is four texts, and half a screen two. Android 15 puts a text with a quotation mark between single quotes; an older Android
# writes the mark as an entity.
page() {
    echo "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation=\"0\">"
    section | tail -n +$(($(get page) + 1)) | sed -n 1,4p | python3 -I -c '
import sys
from xml.sax.saxutils import escape, quoteattr
for line in sys.stdin.read().splitlines():
    text = quoteattr(line) if sys.argv[1] == "35" else "\"" + escape(line, {"\"": "&quot;"}) + "\""
    print("<node text=\"\" /><node index=\"0\" text=" + text + " bounds=\"[0,0][9,9]\" />")' "$SDK"
    echo "</hierarchy>"
}
dump_screen() { sleep 1; }
scroll_to() {
    local at
    at=$(section | awk -v text="$1" 'index($0, text) == 1 && !seen++ { print NR - 1 }')
    sleep 2
    [ -n "$at" ] || return 1
    put page "$at"
}
drag_up() {
    put page $(($(get page) + 2))
    sleep 1
}
tap_text() {
    scroll_to "$1" || return 1
    case $1 in
        "$TAP_PAUSE")
            fault dead-button && return 0
            put switch paused
            # Datapavan tells Android at the tap to look the provider's name up at once; without its word Android waits as long again.
            if fault not-told; then put next $(($(get clock) + 31)); else put next $(($(get clock) + 1)); fi
            put since ""
            put way none
            ;;
        "$TAP_END")
            put switch on
            : >"$WORK/ended"
            ;;
    esac
}
start_w() {
    case "$*" in
        *"start true"*)
            # The log's reader has made its file before Android asks.
            until been provider-asks.txt; do :; done
            put vpn up
            put next "$(get clock)"
            put gap 1
            put address no
            put since ""
            put way none
            ;;
    esac
    sleep 1
}
record() { echo "    NotificationRecord(0x0: pkg=$1 user=UserHandle{0} id=$2 tag=null importance=2 key=0|$1|$2|null|10100)"; }
notifications() {
    local since
    if fault list-unread || { fault list-lost && is net down; }; then return 1; fi
    since=$(get since)
    echo "Current Notification Manager state:"
    echo "  Notification List:"
    record org.example.other 7208
    if is switch on && [ -n "$since" ] && [ $(($(get clock) - since)) -ge 10 ] && ! fault no-notice; then
        if is net up || fault notice-comes; then record "$PKG" 7208; fi
    elif { fault notice-stays && { is switch paused || is net down; }; } || { fault notice-left && been was-down; }; then
        record "$PKG" 7208
    fi
    if { is switch paused && ! fault pause-no-notice; } || { fault pause-notice-stays && been ended; }; then record "$PKG" 7209; fi
    echo "  Archive: id=7209 pkg=$PKG "
}
network_changes() {
    put net "$1"
    put since ""
    put way none
}
adb() {
    case "$*" in
        "shell cat $DUMP") if fault screen-unread || { fault screen-lost && is net down; }; then echo "ERROR: null root node"; else page; fi ;;
        "shell dumpsys notification --noredact") notifications ;;
        "shell am start "*"--ez stop true")
            put vpn down
            put since ""
            ;;
        "shell cmd connectivity airplane-mode enable" | "shell svc wifi disable; svc data disable") network_changes down ;;
        "shell cmd connectivity airplane-mode disable" | "shell svc wifi enable; svc data enable")
            network_changes up
            : >"$WORK/was-down"
            ;;
        "shell svc data disable") put data off ;;
        "shell svc data enable")
            put data on
            : >"$WORK/data-back"
            ;;
        "shell svc wifi disable") [ "$WIFI_ILL" = stays ] || put wifi off ;;
        # The new network came after the setting, and never names the provider. Android joins none by itself that had no internet a moment ago.
        "shell svc wifi enable") put wifi_named no ;;
        "shell cmd wifi connect-network AndroidWifi open") [ "$WIFI_ILL" = gone ] || put wifi 107 ;;
        "shell ip -4 route show table all dev wlan0") is wifi off || [ "$WIFI_ILL" = unrouted ] || echo "default via 10.0.2.2" ;;
        "shell settings put global private_dns_mode off") put setting no ;;
        "shell input keyevent KEYCODE_SLEEP") fault stays-on || put screen off ;;
        "shell input keyevent KEYCODE_WAKEUP") put screen on ;;
        "shell dumpsys power") echo "  mWakefulness=$(if is screen on; then echo Awake; else echo Asleep; fi)" ;;
        "shell pm grant "* | "shell input keyevent KEYCODE_HOME" | "shell wm dismiss-keyguard" | "logcat -v epoch "*) ;;
        *)
            echo "only-odoh-test.sh: adb was asked for \"$*\"" >&2
            return 9
            ;;
    esac
}
# A lookup takes its time, in the loop that waits for it.
eval "real_$(declare -f name_by_provider)"
name_by_provider() {
    sleep 2
    real_name_by_provider
}
eval "real_$(declare -f ask_name)"
ask_name() {
    sleep 1
    real_ask_name
}

# The phone as the provider's step leaves it to asks_a_relay_itself, some time after names went out.
names_are_out() {
    put provider p.test
    put switch on
    put relay reset
    asks_begin
    until been provider-asks.txt; do :; done
    put next "$(get clock)"
    NETWORK_CAME=$(get clock)
    sleep 40
}

failed=0
# $1 the step, $2 the fault ("" for a sound phone), $3 what it must end with (a pattern, of the line that begins with FAIL, or of any
# line for a sound phone). Six at a time, each on a phone of its own; one that did not end as it must leaves a file "wrong".
try() {
    KNOWN_FAULTS+="$2 "
    while [ "$(jobs -rp | wc -l)" -ge 6 ]; do wait -n || true; done
    try_alone "$@" &
}
try_alone() {
    local status=0 out
    fresh_phone
    FAULT=$2
    if [ "$1" = only_odoh_under_a_provider ] || [ "$1" = provider_before_the_network ]; then
        put provider p.test
        put address yes
    elif [ "$1" = asks_a_relay_itself ]; then
        names_are_out
    fi
    # Its step keeps Android's log from before the VPN on; the one after it does not ask when Android asked.
    [ "$1" != provider_before_the_network ] || : >"$WORK/provider-asks.txt"
    out=$(if [ "$1" = only_odoh_under_a_provider ]; then "$1" p.test org.example.app; else "$1" p.test; fi 2>&1) || status=$?
    if [ "$1" = provider_before_the_network ] && [ "$status" = 0 ] && ! been data-back; then out+=$'\nmobile data was left off' status=8; fi
    if [ -z "$2" ]; then
        if [ "$status" = 0 ] && grep -qE -- "$3" <<<"$out"; then return; fi
    else
        if [ "$status" = 1 ] && grep -qE -- "^FAIL: .*($3)" <<<"$out"; then return; fi
    fi
    {
        echo "only-odoh-test.sh: $1, ${2:-a sound phone} (API $SDK): status $status, wanted \"$3\"; it said:"
        sed 's/^/    /' <<<"$out"
    } >"$WORK/wrong"
}

for SDK in 29 35; do
    try only_odoh_under_a_provider "" 'measured: names were away for [0-9]+ s .*, and back within [0-9]+ s .*: 0 s failed, 1 s failed, 3 s failed, 7 s failed.* s resolved'
    try only_odoh_without_a_network "" 'ok: after airplane mode: names go by odoh'
    try only_odoh_with_the_tool_out "" 'ok: from the set-up without the tool on'
    try asks_a_relay_itself "" 'the engine asked it itself, and apps have names within [0-9]+ s \(Android asked since: (0 s failed, )?[0-9]+ s resolved\)'
done
SDK=35
provider() { try only_odoh_under_a_provider "$@"; }
provider silent 'does not say that names have no answer'
provider apps-words 'does not say that names have no answer'
provider screen-unread 'not read from its first line'
provider no-button 'its button is not'
provider notify-off 'did not turn "Notify me" on'
provider no-notice 'the notification that names have no answer is not shown'
provider list-unread 'the notification that names have no answer is not shown'
provider names-anyway 'said what is not so'
provider in-plain 'another way answered a name'
provider dead-button 'the button did not pause it'
provider not-told 'names did not come back within 15 s'
provider never-again 'names did not come back within [0-9]+ s, .*from the VPN on: 0 s failed, 1 s failed'
provider pause-no-notice 'the notification of the pause is not shown'
provider notice-stays 'the notification that names have no answer stayed'
provider pause-unsaid 'does not say until when'
provider pause-notice-stays 'the notification of the pause stayed'
provider keeps-names "the pause ended and Android asking anew: .* got '10"
provider same-network 'the VPN is on the network it was on'
provider words-late 'does not say again'
anew() { try provider_before_the_network "$@"; }
anew "" "ok: the provider set, then the network made anew, then the VPN: no network names the provider, .* from Android's setting"
anew by-networks 'the network part does not read the provider: +private-dns plain; +private-dns-from setting provider networks -'
anew refused "Android's setting was not read: 'setting unread networks own,beneath'"
anew deaf 'the setting off again, .* still reads: +private-dns strict p.test'
for WIFI_ILL in stays gone unrouted; do
    anew "" 'NOT RUN: a provider set before the network came: .* \(network 100 before, now (10[07] WIFI CONNECTED;)?102 VPN'
done
WIFI_ILL=""
itself() { try asks_a_relay_itself "$@"; }
itself asked-unsaid 'does not say how often it did'
itself stays-on 'the screen did not go off'
itself asks-asleep 'the screen off for 75 s, names out: the engine asked a relay itself'
itself asks-nobody 'the screen on again, .* did not ask a relay itself'
itself asks-often 'times in [0-9]+ s, more than once a minute'
itself answer-untold 'nobody asks it: names did not come back within 75 s'
itself by-android 'names came back within [0-9]+ s, and not by the engine'
itself restless "Android's own wait did not grow past 90 s"
QUIET=1
itself "" "the engine asked it itself, and apps have names within [0-9]+ s \(Android's log does not say when it asks; the relay answered (15[5-9]|16[0-5]|3[0-9]{2}) s after"
itself asks-nobody 'the screen on again, .* did not ask a relay itself'
itself answer-untold 'nobody asks it: names did not come back within 75 s'
itself by-android "names came back within [0-9]+ s, and not by the engine: .* Android's log does not say"
QUIET=""
airplane() { try only_odoh_without_a_network "$@"; }
airplane words-stay 'airplane mode: the names. section says that names have no answer'
airplane strict-words 'airplane mode: the names. section says that names have no answer'
airplane screen-unread 'not read from its first line'
airplane no-notice 'before airplane mode, .* the notification'
airplane notice-stays 'airplane mode: the notification that names have no answer stayed'
airplane notice-comes 'airplane mode: the notification 7208 is shown'
airplane list-unread 'the notification that names have no answer is not shown'
airplane list-lost "airplane mode: .* or Android's list was not read"
airplane screen-lost 'airplane mode: the names. section .* or was not read: \(not read'
airplane engine-mute 'this step then asks nothing'
airplane wifi-stays 'the phone still has a network'
airplane no-list 'its list was not read'
airplane not-back 'after airplane mode: .* got .failed'
airplane words-left 'after airplane mode: the names. section still says'
airplane notice-left 'after airplane mode: the notification 7208 is left standing'
tool() { try only_odoh_with_the_tool_out "$@"; }
tool row-holds "the switch's row does not say so"
tool both-rows "the switch's row does not say so"
tool no-row 'does not say that it holds'
tool never-out 'was not set up without the tool'
tool stopped 'the questions had stopped'
tool stays-out 'the tool stayed out'
tool screen-unread 'does not say that it holds for the tool.s names: \(not read'

# Every case has ended, and ran.
wait
tried=$(find "$T" -mindepth 1 -maxdepth 1 -name 'case.*' | wc -l)
[ "$tried" = "$(($(wc -w <<<"$KNOWN_FAULTS") + 13))" ] || { echo "only-odoh-test.sh: $tried cases ran, not every one" >&2; failed=1; }
for one in "$T"/case.*/wrong; do
    [ -e "$one" ] || continue
    cat "$one" >&2
    failed=1
done

# Each fault of the phone's is tried.
for one in $(grep -v '^ *#' "$0" | grep -oE '\bfault [a-z-]+' | cut -d' ' -f2 | sort -u); do
    [[ "$KNOWN_FAULTS" == *" $one "* ]] || { echo "only-odoh-test.sh: the fault $one is never tried" >&2; failed=1; }
done

# Android's own words of its asks, from a kept log of 2026-12-09, between another network's.
fresh_phone
ASKS="$WORK/kept"
cat >"$ASKS" <<'LOG'
--------- beginning of main
      1765305545.431  2323  5798 D NetworkMonitor/102: Strict mode hostname resolved: PrivateDnsConfig{true:resolver.dnslab.test/[/10.153.53.1]}
      1765305545.473  2323  4315 D NetworkMonitor/101: Strict mode hostname resolution failed: resolver.dnslab.test
      1765305548.643  2323  5798 D NetworkMonitor/102: Strict mode hostname resolution failed: resolver.dnslab.test
LOG
asks() { # $1 the network, $2 since when, $3 what is wanted
    local got
    got=$(asks_after "$1" "$2")
    [ "$got" = "$3" ] || { echo "only-odoh-test.sh: the asks on $1 since $2 read as \"$got\", not \"$3\"" >&2; failed=1; }
}
asks 102 1765305545 "0 s resolved, 3 s failed"
asks 102 1765305546 "2 s failed"
asks 103 0 ""

[ "$failed" = 0 ] || { echo "only-odoh-test.sh: FAILED" >&2; exit 1; }
echo "only-odoh-test.sh: passed"
