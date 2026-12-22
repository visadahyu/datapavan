#!/usr/bin/env bash
# BH4's spike of Android's count against the tunnel (DESIGN §13.3, BH4): runs the scripted cases on one device and checks
# them (lab/byte-count/check.py); docs/spikes/2026-12-bh4-byte-count.md says how, where, and what came out.
#
#   lab/byte-count/run.sh --serial SERIAL --out DIR [--port PORT] [--cases LIST] [--advanced APK] [--no-check]
#                         [--phone --bind ADDRESS --installed --package PKG]
#
#   --serial     the device: an emulator (emulator-NNNN), or with --phone the lab's phone; every adb command names it
#   --out        where the run's files go (made; an existing run there is refused)
#   --port       the port of the lab's server (lab/byte-count/server.py), which the run starts and stops; 8798 by default
#   --cases      some of the cases, comma-separated (check.py --cases lists them); by default all of the device's
#   --advanced   Advanced's debug APK; build/byte-count/advanced.apk by default (lab/byte-count/build.sh)
#   --no-check   leaves the check to a later `lab/byte-count/check.py DIR`
#   --phone      the device is the lab's phone, not an emulator, and then:
#     --bind       this computer's address on the phone's network, where the server listens
#     --installed  the fixtures and Advanced's lab build are installed already, by the maintainer from their terminal (the
#                  lane guard reads each install's path): the run checks that they are there and installs nothing
#     --package    the lab's build beside the released Advanced: org.visadahyu.datapavan.advanced.lab
#
# On an emulator it installs Advanced's debug build and the three fixtures, gives the VPN consent, and usage access to the
# reader alone, with adb; it leaves the fixture `out` out of the tunnel (ADR 0041) and keeps the connection log, whose
# records hold the tunnel's own count of each app. Around each case it takes a snapshot of three counts: Android's by the
# shell (dumpsys netstats, polled first), Android's by the call an app may make (the reader), and the tunnel's own (the
# log's `wire=`). The cases of lateness and of a restart read by the reader alone, never polled by the shell, as an app
# must. On the lab's phone it changes no setting, keeps only the counts of the project's own apps and of Android's download
# provider, checks the call state before each step that drives the screen, and stops if a call is up or another VPN is on.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
command -v adb >/dev/null || PATH="$PATH:$SDK/platform-tools"
ADVANCED=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
IN=org.visadahyu.lab.bytefixture
APP_OUT=org.visadahyu.lab.bytefixture.out
READER=org.visadahyu.lab.bytefixture.reader
ACT=org.visadahyu.lab.bytefixture.ByteFixture
RCV=org.visadahyu.lab.bytefixture.ByteReader
# Android's 15 seconds between two polls that an app's query may start (NetworkStatsService's POLL_RATE_LIMIT_MS; ADR
# 0025), and a second more. lab/byte-count/test-run.sh shortens it for its made-up device.
FRESH=${BYTE_COUNT_FRESH:-16}
# The session of question 3: 10 MB of payload, TCP and UDP, both ways.
SESSION=tcp-down:4000000,tcp-up:3000000,udp-down:1000000,udp-up:2000000

SERIAL="" OUT="" PORT=8798 CASES="" CHECK=1 PHONE=0 BIND=127.0.0.1 INSTALLED=0
ADVANCED_APK="$ROOT/build/byte-count/advanced.apk"
usage() { sed -n '5,20p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2; exit 2; }
while [ $# -gt 0 ]; do
    case $1 in
        --serial) SERIAL=$2; shift 2 ;;
        --out) OUT=$2; shift 2 ;;
        --port) PORT=$2; shift 2 ;;
        --cases) CASES=$2; shift 2 ;;
        --advanced) ADVANCED_APK=$2; shift 2 ;;
        --no-check) CHECK=0; shift ;;
        --phone) PHONE=1; shift ;;
        --bind) BIND=$2; shift 2 ;;
        --installed) INSTALLED=1; shift ;;
        --package) ADVANCED=$2; shift 2 ;;
        *) usage ;;
    esac
done
[ -n "$SERIAL" ] && [ -n "$OUT" ] || usage
[[ $ADVANCED =~ ^org\.visadahyu\.datapavan\.advanced(\.lab)?$ ]] || { echo "--package names an Advanced build of the project's" >&2; exit 2; }
NETWORK_SERVICE=$ADVANCED/org.visadahyu.datapavan.network.NetworkVpnService
export ANDROID_SERIAL=$SERIAL
# The helpers that read the networks, the VPN's owner and Wi-Fi's state, on ANDROID_SERIAL's device.
# shellcheck source=scripts/emulator-networks.sh
. "$ROOT/scripts/emulator-networks.sh"

# adb with the device's serial, each command bounded at 90 s, its stdin closed.
ad() { timeout -k 5 90 adb -s "$SERIAL" "$@" </dev/null; }
say() { echo "== $*" | tee -a "$OUT/run.log"; }
die() { echo "!! $*" | tee -a "$OUT/run.log" >&2; exit 1; }

[ "$(ad get-state 2>/dev/null)" = device ] || { echo "no device $SERIAL" >&2; exit 1; }
qemu=$(ad shell getprop ro.kernel.qemu | tr -d '\r')$(ad shell getprop ro.boot.qemu | tr -d '\r')
if [[ $qemu == *1* ]]; then
    [ "$PHONE" = 0 ] || { echo "$SERIAL is an emulator; --phone is for the lab's phone" >&2; exit 2; }
    KIND=emulator SERVER=10.0.2.2:$PORT FIXTURE=byte-fixture
else
    [ "$PHONE" = 1 ] || { echo "$SERIAL is not an emulator: this runs on a phone only with --phone, the lab's phone" >&2; exit 2; }
    [ "$INSTALLED" = 1 ] && [ "$BIND" != 127.0.0.1 ] && [[ $ADVANCED == *.lab ]] ||
        { echo "on the lab's phone: --installed --bind ADDRESS --package $ADVANCED.lab" >&2; exit 2; }
    KIND=phone SERVER=$BIND:$PORT FIXTURE=byte-fixture-lab-phone
fi
[ ! -e "$OUT/run.txt" ] || { echo "$OUT already holds a run" >&2; exit 2; }
mkdir -p "$OUT"
: >"$OUT/run.log"
RUN=b$(date -u +%Y%m%d%H%M%S)
SDK_INT=$(ad shell getprop ro.build.version.sdk | tr -d '\r')
[ -n "$CASES" ] || CASES=$(python3 -I "$HERE/check.py" --cases "$KIND" | paste -sd, -)

# On CI, the image is the one pinned for its version (lab/byte-count/emulator-images.tsv; scripts/emulator-image.sh pin
# leaves its mark before the emulator starts), as scripts/emulator-shard.sh requires of the shards.
if [ "${GITHUB_ACTIONS:-}" = true ] && [ "$KIND" = emulator ]; then
    mark=${PIN_MARK:-${RUNNER_TEMP:-/tmp}/emulator-image-pinned}
    [ -s "$mark" ] || die "the AVD was not set on the pinned image (scripts/emulator-image.sh pin's lines above)"
    expected=$(EMULATOR_IMAGES="$HERE/emulator-images.tsv" "$ROOT/scripts/emulator-image.sh" fingerprint "$SDK_INT")
    fingerprint=$(ad shell getprop ro.build.fingerprint | tr -d '\r')
    [ "$fingerprint" = "$expected" ] || die "the emulator booted $fingerprint, not the pinned $expected"
    say "the image is the one pinned for API level $SDK_INT ($(cat "$mark"))"
fi

device_s() { ad shell date +%s | tr -d '\r'; }
uid_of() { ad shell cmd package list packages -U "$1" | tr -d '\r' | sed -n "s/^package:$1 uid:\([0-9]*\).*$/\1/p"; }
# The lab phone's rule: nothing is driven during a call.
idle() {
    [ "$KIND" = phone ] || return 0
    local states
    states=$(ad shell dumpsys telephony.registry | tr -d '\r' | sed -n 's/.*mCallState=\([0-9]*\).*/\1/p' | sort -u | paste -sd, -) || states=unread
    [ "$states" = 0 ] || die "the phone's call state is '$states', not idle: the run stops and drives nothing"
}

SERVER_PID="" TUNNEL=0 WIFI_OFF=0 CLOCK_MOVED=0 failed=0
cleanup() {
    [ -z "$SERVER_PID" ] || kill "$SERVER_PID" 2>/dev/null || true
    if [ "$KIND" = emulator ]; then
        [ "$WIFI_OFF" = 0 ] || ad shell svc wifi enable >/dev/null 2>&1 || true
        [ "$CLOCK_MOVED" = 0 ] || ad shell settings put global auto_time 1 >/dev/null 2>&1 || true
        [ -s "$OUT/logcat.txt" ] || ad logcat -d -v epoch >"$OUT/logcat.txt" 2>/dev/null || true
    elif [ "$TUNNEL" = 1 ]; then
        # Never during a call: the maintainer then stops it in the lab build's screen.
        if (idle) 2>/dev/null; then stop_tunnel || true; else say "a call is up: stop the lab build's tunnel after it"; fi
    fi
}
trap cleanup EXIT

{
    echo "run $RUN"
    echo "kind $KIND"
    echo "sdk $SDK_INT"
    echo "release $(ad shell getprop ro.build.version.release | tr -d '\r')"
    echo "model $(ad shell getprop ro.product.model | tr -d '\r' | tr ' ' _)"
    echo "kernel $(ad shell uname -r | tr -d '\r')"
    if [ "$KIND" = emulator ]; then
        echo "build $(ad shell getprop ro.build.fingerprint | tr -d '\r')"
    else
        # The firmware's build: the same on every phone of the model, never a device's own identifier.
        echo "build $(ad shell getprop ro.build.display.id | tr -d '\r' | tr ' ' _)"
    fi
    echo "cases $CASES"
} >"$OUT/run.txt"
say "BH4's byte count spike: run $RUN, $KIND, API $SDK_INT"

# The connection log keeps its records by the device's day, and the tunnel's count is read from today's.
clock=$(ad shell date +%H:%M | tr -d '\r')
[[ $clock =~ ^([0-9][0-9]):([0-9][0-9])$ ]] || die "the device's clock could not be read ('$clock')"
[ $((1440 - 10#${BASH_REMATCH[1]} * 60 - 10#${BASH_REMATCH[2]})) -ge 90 ] ||
    die "the device's day ends within 90 minutes (it is $clock there): a run across it cannot be read"

python3 -I "$HERE/server.py" --port "$PORT" --bind "$BIND" --log "$OUT/server.jsonl" >>"$OUT/run.log" 2>&1 &
SERVER_PID=$!
sleep 1
kill -0 "$SERVER_PID" 2>/dev/null || die "the lab's server did not start on port $PORT"

if [ "$KIND" = emulator ]; then
    ad logcat -G 16M >/dev/null 2>&1 || true
    ad logcat -c >/dev/null 2>&1 || true
    ad shell svc power stayon true
    ad shell input keyevent KEYCODE_WAKEUP
    ad shell wm dismiss-keyguard >/dev/null 2>&1 || true
    # Both networks up before anything is installed: bringing mobile data back may boot the emulator anew.
    wait_up 60 || mobile_again || say "no mobile data ($(networks)): the cases on it will say so"
    wait_up 60 wifi || wifi_again 60
    up WIFI || die "the emulator has no Wi-Fi ($(networks); $(wifi_state))"
fi

# Installs an APK once Android's package service answers, at most 5 tries 10 s apart, as lab/sensor-log/run.sh does.
install_apk() {
    local apk=$1 out try
    for try in 1 2 3 4 5; do
        if grep -q 'Service package: found' <<<"$(ad shell service check package 2>/dev/null | tr -d '\r')" &&
            out=$(ad install -r "$apk" 2>&1) && grep -q Success <<<"$out"; then
            return 0
        fi
        echo "== install of $(basename "$apk") failed (try $try of 5): $(tr '\n' ' ' <<<"${out:-no package service}" | cut -c1-200)" >>"$OUT/run.log"
        out=""
        sleep 10
    done
    return 1
}
if [ "$INSTALLED" = 0 ]; then
    [ -f "$ADVANCED_APK" ] || die "no Advanced debug build at $ADVANCED_APK (lab/byte-count/build.sh)"
    for apk in "$ROOT/build/$FIXTURE/$FIXTURE"-{in,out,reader}.apk "$ADVANCED_APK"; do
        install_apk "$apk" || die "$apk did not install"
        echo "sha256 $(basename "$apk") $(sha256sum "$apk" | cut -d' ' -f1)" >>"$OUT/run.txt"
    done
fi
grep -q 'DEBUGGABLE' <<<"$(ad shell dumpsys package "$ADVANCED" | tr -d '\r' | grep -m1 'pkgFlags=' || true)" ||
    die "$ADVANCED is not installed as a debug build"
UID_IN=$(uid_of "$IN") UID_OUT=$(uid_of "$APP_OUT") UID_READER=$(uid_of "$READER") UID_ADVANCED=$(uid_of "$ADVANCED")
UID_DOWNLOADS=$(uid_of com.android.providers.downloads)
[ -n "$UID_IN" ] && [ -n "$UID_OUT" ] && [ -n "$UID_READER" ] && [ -n "$UID_ADVANCED" ] || die "a fixture or Advanced is not installed"
{
    echo "uid in $UID_IN"
    echo "uid out $UID_OUT"
    echo "uid reader $UID_READER"
    echo "uid advanced $UID_ADVANCED"
    [ -z "$UID_DOWNLOADS" ] || echo "uid downloads $UID_DOWNLOADS"
    [ "$KIND" = phone ] || echo "uid gms $(uid_of com.google.android.gms)"
} >>"$OUT/run.txt"
OWN_UIDS=$UID_IN/$UID_OUT/$UID_ADVANCED
# What a phone's run keeps: the project's own apps, and Android's download provider, under whose UID the tunnel sees the
# downloads Android makes for an app.
KEPT_UIDS=$OWN_UIDS${UID_DOWNLOADS:+/$UID_DOWNLOADS}
ad shell appops set "$READER" GET_USAGE_STATS allow
# One period for every reading of the run (ADR 0025): a two-hour boundary at least a day before, to two days after.
NOW=$(device_s)
START=$(((NOW - 86400) / 7200 * 7200))000 END=$((NOW + 172800))000
echo "period $START $END" >>"$OUT/run.txt"

vpns() { ad shell dumpsys connectivity | tr -d '\r' | grep -E 'ni\{(VPN |\[type: VPN)' || true; }
tunnel_up() { vpn_owned_by "$UID_ADVANCED" "$(vpns)"; }
tunnel_down() { ! tunnel_up; }
start_tunnel() {
    [ "$TUNNEL" = 0 ] || return 0
    idle
    timeout -k 5 60 adb -s "$SERIAL" shell am start -W -n "$ADVANCED/$NETWORK_SCREEN" --ez start true </dev/null >/dev/null || true
    TUNNEL=1
    within 30 tunnel_up || die "the network part's tunnel did not come up"
}
stop_tunnel() {
    [ "$TUNNEL" = 1 ] || return 0
    idle
    timeout -k 5 60 adb -s "$SERIAL" shell am start -W -n "$ADVANCED/$NETWORK_SCREEN" --ez stop true </dev/null >/dev/null || true
    within 30 tunnel_down || die "the network part's tunnel did not go down"
    TUNNEL=0
}
net() { ad shell dumpsys activity service "$NETWORK_SERVICE" "$@" | tr -d '\r' | sed 's/^ *//'; }
# How often the network part has set its tunnel up again.
setups() { net | awk '/^setups kept [0-9]+ anew [0-9]+$/ { print $3 + $5 }'; }
set_up_since() { [ "$(setups)" -gt "$1" ]; }
# The app $1 left out of the tunnel, or taken back ($2, on or off): the tunnel is set up again for it, and nothing moves
# until the engine has taken the new one. Android gives the apps the new VPN network a moment before that, and a download
# begun 15 ms before the engine had it stood still after 341 kB (Android 10, run 50966200597).
left_out() {
    local before
    before=$(setups)
    [[ $before =~ ^[0-9]+$ ]] || die "the network part did not say how often it set its tunnel up"
    grep -q "^left-out-set $1 $2$" <<<"$(net left-out-set "$1" "$2")" || die "the network part did not take: $1 left out, $2"
    within 20 set_up_since "$before" || die "the tunnel was not set up again after $1 was left out, $2"
    sleep 2
}

# --- The three counts -------------------------------------------------------------------------------------------------

# The tunnel's own count: the connection log's records of today; on a phone those of the project's own apps alone, and
# the bytes alone, with no destination, of Android's download provider.
engine() {
    local file="$OUT/engine-$1.txt"
    if [ "$TUNNEL" = 0 ]; then echo "no-tunnel" >"$file"; return 0; fi
    grep -q '^log-flushed$' <<<"$(net log-flush)" || die "the connection log did not take the engine's records ($1)"
    echo "log" >"$file"
    if [ "$KIND" = emulator ]; then
        net log-today | sed -n 's/^log-record //p' >>"$file"
    else
        net log-today | sed -n 's/^log-record //p' | awk -v uids="/$OWN_UIDS/" -v provider="${UID_DOWNLOADS:-none}" '
            index(uids, "/" $2 "/") { print; next }
            $2 == provider && match($0, / wire=[0-9]+\/[0-9]+/) { print "sum", $2 substr($0, RSTART, RLENGTH) }' >>"$file"
    fi
}
# Android's count by the call an app may make: the reader's answer, and when it was asked, for the 15 seconds' rule.
LAST_QUERY=-100
FROM=""
read_counts() {
    local file="$OUT/api-$1.txt" args=()
    # On an emulator every UID; on a phone those kept alone.
    [ "$KIND" = phone ] || args+=(--ez all true)
    [ -z "$FROM" ] || args+=(--el from "$FROM")
    ad shell am broadcast --include-stopped-packages --receiver-foreground -n "$READER/$RCV" --el start "$START" --el end "$END" \
        --es uids "$KEPT_UIDS" "${args[@]}" | tr -d '\r' >"$file"
    LAST_QUERY=$SECONDS
    grep -q '^took ' "$file" || die "the reader gave no counts ($1): $(tail -c 300 "$file")"
}
wait_fresh() { while [ $((SECONDS - LAST_QUERY)) -le "$FRESH" ]; do sleep 1; done; }
# Makes Android count now, and says how: by the shell; where the image refuses that to the shell, as Android 11's and 12's
# do (NETWORK_STACK), as root by the image's own su; "query" where neither may, as on a phone: the reader's own query then
# does it, 16 s after the last one.
poll() {
    if grep -q '^Forced poll' <<<"$(ad shell dumpsys netstats --poll 2>&1 | tr -d '\r')"; then echo forced; return; fi
    if [ "$KIND" = emulator ] && grep -q '^Forced poll' <<<"$(ad shell su 0 dumpsys netstats --poll 2>&1 | tr -d '\r')"; then
        echo forced-su
        return
    fi
    echo query
}
# All three, a moment after the traffic, Android made to count first, so that what is compared is what each count holds
# and not how late it is.
snap() {
    local how
    sleep 3
    engine "$1"
    how=$(poll)
    [ "$how" != query ] || wait_fresh
    read_counts "$1"
    echo "poll $1 $how" >>"$OUT/run.txt"
    if [ "$KIND" = emulator ]; then
        ad shell dumpsys netstats --uid --tag | tr -d '\r' >"$OUT/netstats-$1.txt"
    else
        ad shell dumpsys netstats --uid --tag | tr -d '\r' | python3 -I "$HERE/check.py" --own-netstats "$KEPT_UIDS" >"$OUT/netstats-$1.txt"
    fi
}

# --- The traffic ------------------------------------------------------------------------------------------------------

# The fixture $1 (in or out) moves $3 as the case $2, with the rest as extras.
move() {
    local pkg=$IN name=$2 what=$3
    [ "$1" = in ] || pkg=$APP_OUT
    shift 3
    idle
    ad shell am start -n "$pkg/$ACT" --es run "$RUN" --es case "$name" --es server "$SERVER" --es do "$what" "$@" >/dev/null
}
# Waits up to $2 s until the fixture says the case $1 is done; its lines are kept as they are read. A case that does not
# end marks the run (`failed`), since bash does not stop inside a case that is called with a fallback.
finish() {
    local deadline=$((SECONDS + $2)) log
    while :; do
        log=$(ad logcat -d -v epoch -s ByteFixture:I 2>/dev/null || true)
        grep " run=$RUN " <<<"$log" >"$OUT/fixture-now.log" || true
        if grep -q " case=$1 .*kind=done" "$OUT/fixture-now.log"; then cat "$OUT/fixture-now.log" >>"$OUT/fixture.log"; return 0; fi
        [ "$SECONDS" -lt "$deadline" ] || break
        sleep 1
    done
    cat "$OUT/fixture-now.log" >>"$OUT/fixture.log"
    say "the case $1 did not end within $2 s"
    failed=1
    return 1
}

# --- The cases --------------------------------------------------------------------------------------------------------

case_plain() { stop_tunnel; snap plain-a; move in plain "$SESSION" --es net direct; finish plain 90; snap plain-b; }
case_inside() { snap inside-a; move in inside "$SESSION" --es net vpn; finish inside 90; snap inside-b; }
case_left_out() { snap left-out-a; move out left-out "$SESSION" --es net direct; finish left-out 90; snap left-out-b; }
case_together() {
    snap together-a
    move in together-in "$SESSION" --es net vpn
    move out together-out "$SESSION" --es net direct
    finish together-in 120
    finish together-out 120
    snap together-b
}
# The control: 2 MB of the inside app's that do go around the tunnel while it runs, between 8 MB inside.
case_around() {
    snap around-a
    move in around-1 tcp-down:4000000 --es net vpn
    finish around-1 90
    left_out "$IN" on
    move in around-gap tcp-down:1500000,tcp-up:500000 --es net direct
    finish around-gap 90
    left_out "$IN" off
    move in around-2 tcp-down:4000000 --es net vpn
    finish around-2 90
    snap around-b
}
# The same with the product's readings: one before each replacement of the tunnel, 16 s after the last query, and one once
# the new one is up.
case_replaced() {
    snap replaced-a
    move in replaced-1 tcp-down:4000000 --es net vpn
    finish replaced-1 90
    before_replacing replaced-r1
    left_out "$IN" on
    after_replacing replaced-r2
    move in replaced-gap tcp-down:1500000,tcp-up:500000 --es net direct
    finish replaced-gap 90
    before_replacing replaced-r3
    left_out "$IN" off
    after_replacing replaced-r4
    move in replaced-2 tcp-down:4000000 --es net vpn
    finish replaced-2 90
    snap replaced-b
}
before_replacing() { wait_fresh; engine "$1"; read_counts "$1"; }
after_replacing() { read_counts "$1"; engine "$1"; }
# Less than the 2 MB at which Android counts by itself, then readings by the reader alone: at once, some seconds later, and
# once its 15 seconds are over; the snapshot at the end is the truth.
case_late() {
    wait_fresh
    read_counts late-0
    move in late-in tcp-down:300000 --es net vpn
    move out late-out tcp-down:300000 --es net direct
    finish late-in 60
    finish late-out 60
    read_counts late-1
    sleep 6
    read_counts late-2
    wait_fresh
    read_counts late-3
    snap late-end
}
# The tunnel's end and start as the product would read them: a reading before the end (1) and one after the start (2),
# with 1 MB between that no tunnel carried. Slow, the start's reading comes 16 s after the last one; quick, at once.
restart_case() {
    local name=$1
    wait_fresh
    engine "$name-0"
    read_counts "$name-0"
    move in "$name-1" tcp-down:2000000 --es net vpn
    finish "$name-1" 60
    wait_fresh
    engine "$name-1"
    read_counts "$name-1"
    stop_tunnel
    move in "$name-gap" tcp-down:1000000 --es net direct
    finish "$name-gap" 60
    [ "$2" = quick ] || wait_fresh
    start_tunnel
    read_counts "$name-2"
    engine "$name-2"
    move in "$name-2" tcp-down:2000000 --es net vpn
    finish "$name-2" 60
    wait_fresh
    engine "$name-3"
    read_counts "$name-3"
    snap "$name-end"
}
case_restart_slow() { restart_case restart-slow slow; }
case_restart_quick() { restart_case restart-quick quick; }
android_case() { # $1 case, $2 in or out, $3 what, the rest extras
    local name=$1 who=$2 what=$3 network=vpn
    shift 3
    [ "$who" = in ] || network=direct
    snap "$name-a"
    move "$who" "$name" "$what" --es net "$network" "$@"
    finish "$name" 150
    snap "$name-b"
}
case_download_in() { android_case download-in in download:2000000; }
case_download_out() { android_case download-out out download:2000000; }
case_dns_in() { android_case dns-in in dns:60; }
case_dns_out() { android_case dns-out out dns:60; }
# An app that puts the tag of Android's downloads on its own socket: whether a tag alone says that Android did it.
case_tag_own() { android_case tag-own out tcp-down:500000 --es tag ffffff01; }
default_is() { # whether the default network is of the type $1
    local id
    id=$(default_network)
    grep -qE "(^|;)$id $1[^ ;]* CONNECTED" <<<"$(networks)"
}
case_mobile() {
    WIFI_OFF=1
    ad shell svc wifi disable
    within 60 default_is MOBILE || { say "mobile data did not become the default network ($(networks))"; return 1; }
    sleep 3
    snap mobile-a
    move in mobile-in tcp-down:2000000,tcp-up:1000000,udp-up:500000 --es net vpn
    finish mobile-in 90
    move out mobile-out tcp-down:2000000,tcp-up:1000000,udp-up:500000 --es net direct
    finish mobile-out 90
    snap mobile-b
}
# The network beneath changes under a running session: from mobile data to Wi-Fi, where the case before left it off.
case_switch() {
    if [ "$WIFI_OFF" = 0 ]; then WIFI_OFF=1; ad shell svc wifi disable; within 60 default_is MOBILE || return 1; fi
    snap switch-a
    move in switch tcp-down:500000,tcp-down:500000,tcp-down:500000,tcp-down:500000,tcp-down:500000,tcp-down:500000,tcp-down:500000,tcp-down:500000 \
        --es net vpn --es pause 1500 --es tries 8 --es pace 400000
    sleep 4
    ad shell svc wifi enable
    WIFI_OFF=0
    finish switch 150
    within 40 default_is WIFI || { wifi_again 40; within 40 default_is WIFI; } || say "Wi-Fi did not come back as the default ($(networks))"
    snap switch-b
}
# A session across a two-hour edge of Android's records, the emulator's clock set 20 s before one that is not its midnight.
# Android's statistics may keep the network's time and not the clock's: the check reads from the buckets whether the
# session crossed an edge.
case_edge() {
    local now edge zone
    zone=$(ad shell date +%z | tr -d '\r')
    zone=$(((10#${zone:1:2} * 3600 + 10#${zone:3:2} * 60) * (${zone:0:1}1)))
    now=$(device_s)
    edge=$(((now / 7200 + 1) * 7200))
    [ $(((edge + zone) % 86400)) != 0 ] || edge=$((edge + 7200))
    CLOCK_MOVED=1
    ad shell settings put global auto_time 0
    ad shell settings put global ntp_server bh4.invalid
    say "the network's time forgotten: $(ad shell su 0 cmd network_time_update_service clear_time 2>&1 | tr -d '\r' | head -1 | cut -c1-120)"
    ad shell su 0 date -u "$(date -u -d "@$((edge - 20))" +%m%d%H%M%Y.%S)" >/dev/null || say "the clock could not be set"
    FROM=$((edge - 20))000
    echo "edge ${edge}000 from $FROM" >>"$OUT/run.txt"
    snap edge-a
    move in edge-in tcp-down:3000000 --es net vpn --es pace 75000
    move out edge-out tcp-down:3000000 --es net direct --es pace 75000
    finish edge-in 120
    finish edge-out 120
    snap edge-b
    FROM=""
    ad shell settings delete global ntp_server >/dev/null
}

if [ "$KIND" = phone ]; then
    idle
    [ -z "$(vpns)" ] || die "a VPN is on: switch it off for the session, then run again (the run changes no setting)"
fi
ready=0
for name in ${CASES//,/ }; do
    fn=case_${name//-/_}
    declare -F "$fn" >/dev/null || die "no case $name in run.sh"
    if [ "$name" != plain ]; then
        if [ "$ready" = 0 ]; then
            allow_vpn "$ADVANCED" || die "Android did not take the VPN consent for $ADVANCED"
            # The profile off and the first start's screens seen, as a user who answered them has it.
            profile_off "$ADVANCED"
            [[ $ADVANCED != *.lab ]] || setup_done "$ADVANCED"
        fi
        start_tunnel
        if [ "$ready" = 0 ]; then
            grep -q '^log-retention 30 set$' <<<"$(net log-retention 30)" || die "the connection log's retention could not be set"
            left_out "$APP_OUT" on
            ready=1
            say "the tunnel is up, $APP_OUT left out of it"
        fi
    fi
    say "case $name"
    "$fn" || { failed=1; say "the case $name failed"; }
done

[ "$KIND" != emulator ] || ad logcat -d -v epoch >"$OUT/logcat.txt" 2>/dev/null || true
[ "$KIND" = emulator ] || stop_tunnel
kill "$SERVER_PID" 2>/dev/null || true
SERVER_PID=""
rm -f "${OUT:?}/fixture-now.log"
echo "ended" >>"$OUT/run.txt"
[ "$failed" = 0 ] || say "a case failed (above)"
[ "$CHECK" = 1 ] || exit "$failed"
code=0
python3 -I "$HERE/check.py" "$OUT" || code=$?
[ "$code" != 0 ] || [ "$failed" = 0 ] || code=2
exit "$code"
