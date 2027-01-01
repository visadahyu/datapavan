#!/usr/bin/env bash
# What leaves outside Advanced's tunnel while it is replaced or gone: runs the cases of lab/handover/check.py on one
# emulator, with apps of the project's own that go on connecting, sending and looking names up without pause.
#
#   lab/handover/run.sh --serial emulator-NNNN --out DIR [--advanced APK] [--ports ROUTED,STRAIGHT,DOWNLOADS] [--cases LIST]
#
#   --serial     the emulator, which must have been started with -tcpdump: its capture is what tells what left
#   --out        where the run's files go (made; an existing run there is refused)
#   --advanced   Advanced's debug APK; build/handover/advanced.apk by default (lab/handover/build.sh)
#   --ports      the ports of the lab's server on this computer, which the run starts and stops; 8811,8812,8813 by default
#   --cases      some of the cases, comma-separated (check.py --cases lists them); by default all
#
# The verdict is the check's, once the emulator has stopped and its capture is whole:
#
#   lab/handover/check.py DIR --capture CAPTURE.pcap
#
# Three fixtures (lab/handover/fixture): one goes through a circumvention tool that is not there, by the chain's own setting,
# so that Advanced lets nothing of it out; one is passed straight on; one is left out of the tunnel and taken back.
# Lookups are asked of a resolver of the user's own on a port of this computer where nothing listens, in "strict", so that
# Advanced sends none of them out in plain: a lookup in the capture went around it. The capture sees the emulator's mobile
# network only, so Wi-Fi is off throughout.
#
# The cases run in four phases, in check.py's order: with no tunnel, the control; with the tunnel started by hand; with
# Android's always-on VPN; and with "Block connections without VPN" too, for which the emulator is started anew, as Android
# reads both when its user starts. In the two phases before that one the network part's process is killed, as Android's
# low-memory killer ends one, and Advanced is updated with the same build; the run waits to see whether the tunnel comes back
# by itself. The last two of the second phase wipe Advanced while its tunnel runs, then kill the process, and set it up again after.
# In four cases no app goes through a tool, and the straight app alone sends. "spared" and "busy": the setup that makes the routes
# whole after an update must spare it while it sends, and come at the end of its time all the same. "list-quiet": so must a changed
# list of apps left out, which has an end where it takes an app back. "real-time": the network part's own five minutes, with none of
# the lab's words, while the app's connection lies idle.
# In the cases whose name begins with "download" the routed app does nothing but download, all along, and the straight app says the way
# of new sockets. The tool is there for these: the project's test tool (scripts/test-tool). It takes the address that the app asks for
# as the emulator's own, where adb leads on to the lab's server, so that what it carries crosses no network of the emulator's. It is gone
# again before the next case of another kind.
# One of them comes after "other-vpn", since each case that updates Advanced holds up those that need its routes whole for good.
# In "cut-off", the last of the second phase, Android's own fault is brought on purpose, which cuts Advanced off from every answer
# (docs/ci-flakes.md, "Known failures of Android"): the network part's own test must say no before and yes after, and its notice
# must show. After each update that test is set beside Android's own map. Only a start of the emulator ends the fault.
# While connections without a VPN are blocked the tunnel is left alone: that switch with the tunnel gone, or away for
# a moment, is lane 2's (ADR 0051), and the run refuses a case of it.
#
# A case that cannot go on ends itself alone: run.txt says why, check.py judges it a failure, and the next one begins on an
# emulator started anew, with Advanced as before the first.
#
# Android 10 did not last through a run at the others' pace, some 850 new flows a second (run 51042026108). There the fixtures
# leave a gap between two sends of a thread in the VPN, and send at once when it goes, and the emulator is started anew between
# two cases once it has taken enough of their flows; check.py judges no run in which it took more than MOST_FLOWS.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
command -v adb >/dev/null || PATH="$PATH:$SDK/platform-tools"
ADVANCED=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
NETWORK_SERVICE=$ADVANCED/org.visadahyu.datapavan.network.NetworkVpnService
# The job that Android holds while the tunnel runs (Carried.kt).
JOB=7300
FIXTURE=org.visadahyu.lab.handoverfixture
ACT=$FIXTURE.HandoverFixture
ROUTED=$FIXTURE.routed STRAIGHT=$FIXTURE.straight OTHER=$FIXTURE.other
# How long the tunnel is waited for after a death or an update, before it is started by hand: longer where Android's
# always-on VPN may start it.
BACK_PLAIN=30 BACK_ALWAYS_ON=60
# How long a tunnel that must stay off is watched.
OFF=20

SERIAL="" OUT="" PORTS=8811,8812,8813 CASES="" APK="$ROOT/build/handover/advanced.apk"
usage() { sed -n '5,11p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2; exit 2; }
while [ $# -gt 0 ]; do
    case $1 in
        --serial) SERIAL=$2; shift 2 ;;
        --out) OUT=$2; shift 2 ;;
        --advanced) APK=$2; shift 2 ;;
        --ports) PORTS=$2; shift 2 ;;
        --cases) CASES=$2; shift 2 ;;
        *) usage ;;
    esac
done
[[ $SERIAL =~ ^emulator-[0-9]+$ ]] && [ -n "$OUT" ] && [[ $PORTS =~ ^[0-9]+,[0-9]+,[0-9]+$ ]] || usage
IFS=, read -r TO_ROUTED TO_STRAIGHT TO_DOWNLOADS <<<"$PORTS"
export ANDROID_SERIAL=$SERIAL
# The emulator's networks, and with it the checks' helpers (scripts/adb-ui.sh).
# shellcheck source=scripts/emulator-networks.sh
. "$ROOT/scripts/emulator-networks.sh"
is_emulator || { echo "$SERIAL does not say that it is an emulator" >&2; exit 2; }
[ -f "$APK" ] || { echo "no Advanced debug build at $APK (lab/handover/build.sh)" >&2; exit 2; }
[ ! -e "$OUT/run.txt" ] || { echo "$OUT already holds a run" >&2; exit 2; }
mkdir -p "$OUT"
: >"$OUT/run.log"

# adb with the device's serial, each command bounded at 90 s, its stdin closed.
ad() { timeout -k 5 90 adb -s "$SERIAL" "$@" </dev/null; }
say() { echo "== $*" | tee -a "$OUT/run.log"; }
# A line of the run; an event's with the phone's own time, which the check sets beside the capture's.
note() { echo "$*$(case $1 in event*) phone_time ;; esac)" >>"$OUT/run.txt"; }
phone_time() { ad shell 'echo $EPOCHREALTIME' | tr -d '\r' | sed -n 's/^\([0-9]*\)[.,]\([0-9]\{3\}\).*/ @\1\2/p'; }
# Ends the case under way, where one is, or else the run.
CASE=""
die() {
    echo "!! $*" | tee -a "$OUT/run.log" >&2
    [ -z "$CASE" ] || note "broke $CASE $*"
    exit 1
}
now_ms() { date +%s%3N; }
# A pause of $1 seconds that gives a device time; a tenth of it and less on lab/handover/test-run.sh's made-up one.
pause() { if [ -z "${HANDOVER_QUICK:-}" ]; then sleep "$1"; else sleep "0.$1"; fi; }
[ -z "${HANDOVER_QUICK:-}" ] || BACK_PLAIN=3 BACK_ALWAYS_ON=3 OFF=2
OBSERVER=org.visadahyu.lab.gapsobserver

declare -A PHASE=() DOES=() TIMES=()
ORDER=()
while read -r name phase does times; do
    ORDER+=("$name") PHASE[$name]=$phase DOES[$name]=$does TIMES[$name]=$times
done < <(python3 -I "$HERE/check.py" --cases)
[ "${#ORDER[@]}" -gt 0 ] || die "check.py lists no case"
[ -n "$CASES" ] || CASES=$(IFS=,; echo "${ORDER[*]}")
asked() { [[ ,$CASES, == *,$1,* ]]; }

# On CI the image is the one pinned for its version, as scripts/emulator-shard.sh requires of the shards.
SDK_INT=$(ad shell getprop ro.build.version.sdk | tr -d '\r')
if [ "${GITHUB_ACTIONS:-}" = true ]; then
    mark=${PIN_MARK:-${RUNNER_TEMP:-/tmp}/emulator-image-pinned}
    [ -s "$mark" ] || die "the AVD was not set on the pinned image (scripts/emulator-image.sh pin's lines above)"
    expected=$("$ROOT/scripts/emulator-image.sh" fingerprint "$SDK_INT")
    fingerprint=$(ad shell getprop ro.build.fingerprint | tr -d '\r')
    [ "$fingerprint" = "$expected" ] || die "the emulator booted $fingerprint, not the pinned $expected"
fi

# The gap in ms, and how many of the fixtures' new flows the emulator takes before it is started anew; 0 for neither.
GAP=0 ROOM=0 TOOK=0
[ "$SDK_INT" -gt 29 ] || GAP=150 ROOM=2000

RUN=h$(date -u +%Y%m%d%H%M%S)
{
    echo "run $RUN"
    echo "format 2"
    echo "sdk $SDK_INT"
    echo "release $(ad shell getprop ro.build.version.release | tr -d '\r')"
    echo "build $(ad shell getprop ro.build.fingerprint | tr -d '\r')"
    echo "server $TO_ROUTED $TO_STRAIGHT"
    echo "downloads $TO_DOWNLOADS"
    echo "cases $CASES"
} >"$OUT/run.txt"
say "the handover check: run $RUN, API $SDK_INT"

SERVER_PID="" FOLLOW_PID="" ALWAYS_ON_SET=0 TOOL=""
cleanup() {
    [ -z "$SERVER_PID" ] || kill "$SERVER_PID" 2>/dev/null || true
    [ -z "$FOLLOW_PID" ] || { pkill -P "$FOLLOW_PID" || true; kill "$FOLLOW_PID" 2>/dev/null || true; }
    keep_logs || true
    [ -z "$TOOL" ] || { ad uninstall "$TOOL_APP"; ad reverse --remove "tcp:$TO_ROUTED"; } >/dev/null 2>&1 || true
    if [ "$ALWAYS_ON_SET" = 1 ]; then
        ad shell settings delete secure always_on_vpn_app >/dev/null 2>&1 || true
        ad shell settings put secure always_on_vpn_lockdown 0 >/dev/null 2>&1 || true
    fi
}
trap cleanup EXIT
# The fixtures' lines, followed as they come, from before the first case to the last, across the restarts: read only at a
# case's end, its first lines were gone from Android's log on Android 12, whose log the emulator makes small
# again at each boot. A line read twice is one to the check.
: >"$OUT/fixture.log"
follow_fixtures() {
    while :; do
        adb -s "$SERIAL" logcat -v epoch -s HandoverFixture:I </dev/null 2>/dev/null >>"$OUT/fixture.log" || true
        sleep 1
    done
}
follow_fixtures &
FOLLOW_PID=$!
# The whole log, for a reader of what Android did.
keep_logs() { ad logcat -d -v epoch 2>/dev/null >>"$OUT/logcat.txt" || true; }

python3 -I "$HERE/server.py" "$TO_ROUTED" "$TO_STRAIGHT" "$TO_DOWNLOADS" >>"$OUT/run.log" 2>&1 &
SERVER_PID=$!
sleep 1
kill -0 "$SERVER_PID" 2>/dev/null || die "the lab's server did not start on the ports $PORTS"

# --- The device -------------------------------------------------------------------------------------------------------

default_is() { # whether the default network is of the type $1
    local id
    id=$(default_network)
    grep -qE "(^|;)$id $1[^ ;]* CONNECTED" <<<"$(networks)"
}
on_mobile() { ! up WIFI && { default_is MOBILE || default_is VPN; }; }
# The capture sees the mobile network alone; Android may turn Wi-Fi on again after a start.
mobile_only() {
    ad shell svc wifi disable
    if ! up MOBILE && ! wait_up 60; then
        mobile_again || die "no mobile data ($(networks))"
        ad shell svc wifi disable
    fi
    within 60 on_mobile || die "mobile data is not the default network, with Wi-Fi off ($(networks))"
}
awake() {
    ad logcat -G 16M >/dev/null 2>&1 || true
    ad shell svc power stayon true
    ad shell input keyevent KEYCODE_WAKEUP
    ad shell wm dismiss-keyguard >/dev/null 2>&1 || true
}
# The installer of record of what the lab installs: the shell, which holds the permission to install packages, as a store does.
INSTALLER=com.android.shell
install_apk() {
    local out try
    for try in 1 2 3 4 5; do
        if grep -q 'Service package: found' <<<"$(ad shell service check package 2>/dev/null | tr -d '\r')" &&
            out=$(ad install -r -i "$INSTALLER" "$1" 2>&1) && grep -q Success <<<"$out"; then
            return 0
        fi
        echo "== install of $(basename "$1") failed (try $try of 5): $(tr '\n' ' ' <<<"${out:-no package service}" | cut -c1-200)" >>"$OUT/run.log"
        out=""
        sleep 5
    done
    return 1
}
uid_of() { ad shell cmd package list packages -U "$1" | tr -d '\r' | sed -n "s/^package:$1 uid:\([0-9]*\).*$/\1/p"; }
vpns() { ad shell dumpsys connectivity | tr -d '\r' | grep -E 'ni\{(VPN |\[type: VPN)' || true; }
tunnel_up() { vpn_owned_by "$UID_ADVANCED" "$(vpns)"; }
tunnel_down() { ! tunnel_up; }
# Started by hand, once; $1 times where given, just after a start of the emulator, whose screens may not take one yet.
start_tunnel() {
    local try
    for try in $(seq 1 "${1:-1}"); do
        timeout -k 5 60 adb -s "$SERIAL" shell am start -W -n "$ADVANCED/$NETWORK_SCREEN" --ez start true </dev/null >/dev/null || true
        ! within 30 tunnel_up || return 0
        echo "== the tunnel did not come up within 30 s (try $try of ${1:-1})" >>"$OUT/run.log"
    done
    die "the network part's tunnel did not come up"
}
# Android 10 answered "Error dumping service info: (Unknown error -2147483646)" at times, a transaction that
# failed and so asked nothing of the service: it is asked again.
net() {
    local said
    for _ in 1 2 3; do
        said=$(ad shell dumpsys activity service "$NETWORK_SERVICE" "$@" 2>&1 | tr -d '\r' | sed 's/^ *//')
        grep -q '^Error dumping service info' <<<"$said" || break
        echo "== $(head -1 <<<"$said"): asked again ($*)" >>"$OUT/run.log"
        sleep 1
    done
    printf '%s\n' "$said"
}
takes() { # the network part's debug command $2..., which answers with a line that begins with $1
    local answer=$1
    shift
    grep -q "^$answer" <<<"$(net "$@")" || die "the network part did not take: $*"
}
# How often the network part has set its tunnel up again.
setups() { net | awk '/^setups kept [0-9]+ anew [0-9]+$/ { print $3 + $5 }'; }
set_up_since() { [ "$(setups)" -gt "$1" ]; }
network_pid() { { ad shell pidof "$ADVANCED:network" || true; } | tr -d "\r"; }
running() { grep -q '^running true$' <<<"$(net)"; }
# When the running tunnel came up, by the time since the emulator's start.
up_since() { net | sed -n 's/^counters-since \([0-9]*\)$/\1/p'; }
# "halves" for a tunnel set up just after an install, which Android's ingress filter then passes by; "whole" after a setup of its
# own, some minutes later, or once the lab says that Android has told of the install (TunnelRoutes.kt).
routes() { net | sed -n 's/^routes \([a-z]*\)$/\1/p'; }
routes_are() { [ "$(routes)" = "$1" ]; }
make_whole() {
    install_told 60 2>>"$OUT/run.log"
    takes 'routes-whole asked$' routes-whole
    within 20 routes_are whole || die "the tunnel's routes were not made whole"
}

# --- The traffic ------------------------------------------------------------------------------------------------------

fixture() { ad shell am start -n "$1/$ACT" "${@:2}" >/dev/null; }
# Both fixtures in sight again, after Advanced's screen covered them: Android would freeze them there. The home screen between
# them and Advanced's: under see-through apps it would stay open, and a process with a screen open dies and returns otherwise.
in_sight() { ad shell input keyevent KEYCODE_HOME; fixture "$ROUTED"; fixture "$STRAIGHT"; }
# Whether both are there. After a start of the emulator Android may bring up the one and leave the other for when it is asked for again; a
# case that it is then given lies with Android until its next start, here 90 s later, at the case's end (run 53118067304, Android 14).
both_up() {
    local pkg up=1
    for pkg in "$ROUTED" "$STRAIGHT"; do
        [ -n "$({ ad shell pidof "$pkg" || true; } | tr -d '\r')" ] || { up=""; fixture "$pkg"; }
    done
    [ -n "$up" ]
}
fixture_said() { # whether the fixtures' log holds $2 lines or more of the case $1 that match $3
    [ "$(grep "run=$RUN case=$1 " "$OUT/fixture.log" | grep -E -- "$3" | sort -u | wc -l)" -ge "$2" ]
}
begin() {
    note "begin $1"
    SAID=$(stretches_said) SAID_BY=$(network_pid) BEGAN=$(phone_time)
    if alone "$1" || downloads "$1"; then
        fixture "$STRAIGHT" --es run "$RUN" --es case "$1" --es server "10.0.2.2:$TO_STRAIGHT" --es do udp-new,tcp-open,udp-open --ei gap 150
        within 90 fixture_said "$1" 3 'kind=(turn|opened)' || die "the fixture did not begin"
        if downloads "$1"; then
            fixture "$ROUTED" --es run "$RUN" --es case "$1" --es server "10.0.2.2:$TO_ROUTED" --es do down
            within 60 fixture_said "$1" 1 'kind=opened .*of=down' || die "the download did not begin; the tool's last words: $(ad logcat -d -v brief -s DatapavanTestTool:I 2>/dev/null | tail -3 | paste -sd';' || true)"
        fi
        pause 2
        return
    fi
    # The straight app begins first and ends last: its open socket's datagrams tell the check the case's time.
    fixture "$STRAIGHT" --es run "$RUN" --es case "$1" --es server "10.0.2.2:$TO_STRAIGHT" --es do tcp-open,udp-open
    fixture "$ROUTED" --es run "$RUN" --es case "$1" --es server "10.0.2.2:$TO_ROUTED" --es do tcp-new,udp-new,name-c,name-api --ei gap "$GAP"
    # One that begins after the case was halted would never be halted: after a start of the emulator one took 31 s (run 51171190050).
    within 90 fixture_said "$1" 3 'kind=(turn|opened)' || die "the fixtures did not begin"
    pause 2
}
end() {
    local destroyed
    pause 1
    # The check looks from a second and a half after the tunnel is back on, on a made-up device too.
    [ -z "${HANDOVER_QUICK:-}" ] || sleep 2
    halt "$1"
    # The last lookups end once Android gives them up. A halt can be lost: on Android 12 one app went on sending through the whole next
    # case, whose quiet moment then never came (run 51343215397).
    within 45 all_said "$1" || { say "$1: the fixtures are halted once more"; halt "$1"; within 60 all_said "$1"; } ||
        say "$1: the fixtures did not say all they did"
    note "said $1$(said_since)"
    destroyed=$(destroyed_since "$BEGAN") || die "Android's log could not be read for the connections it destroyed"
    note "destroyed $1 $destroyed"
    ! downloads "$1" || note "held $1$(held_since "$BEGAN")"
    note "end $1"
    TOOK=$((TOOK + $(flows "$1")))
}
halt() { local pkg; for pkg in "$ROUTED" "$STRAIGHT"; do fixture "$pkg" --es halt "$1"; done; }
all_said() { fixture_said "$1" "$(if alone "$1"; then echo 3; elif downloads "$1"; then echo 4; else echo 6; fi)" ' total '; }
# Whether the straight app alone sends in the case $1, no app going through a tool.
alone() { case ${DOES[$1]} in spared | busy | quietly | itself) ;; *) return 1 ;; esac; }
# Whether the routed app downloads in the case $1, and does nothing else (check.py, DOWNLOADS).
downloads() { [[ $1 == download* ]]; }
# How often Android's netd destroyed the TCP sockets on an IPv4 address and on an IPv6 one since " @$1", the phone's time in ms: at
# a setup again it does so where it hears that the old interface lost the tunnel's address before it has the new one in the VPN's
# network. The IPv4 one goes as the engine closes the old tunnel, the IPv6 one as Android takes the old interface down. From
# android-16.0.0_r4 on netd does not, and says nothing: check.py judges no run in which this line never came.
BEGAN=""
destroyed_since() {
    ad logcat -d -v epoch -s Netd:I 2>/dev/null | tr -d '\r' |
        awk -v since="${1# @}" '$1 * 1000 >= since + 0 && /Destroyed [1-9][0-9]* sockets on [0-9]+\./ { four++ }
            $1 * 1000 >= since + 0 && /Destroyed [1-9][0-9]* sockets on [0-9a-f]*:/ { six++ } END { print four + 0, six + 0 }'
}
# Each time since " @$1", the phone's time in ms, that the network part held the downloads for a new tunnel: after how many ms the hold
# stood, and whether something was on its way to an app still.
held_since() {
    ad logcat -d -v epoch -s Network:I 2>/dev/null | tr -d '\r' |
        awk -v since="${1# @}" '$1 * 1000 >= since + 0 && match($0, /Downloads held after [0-9]+ ms, (nothing|something still)/) {
            split(substr($0, RSTART, RLENGTH), said, " "); printf " %s:%s", said[4], said[6] == "nothing" ? "none" : "still" }'
}
# What the network part itself says of the stretches without the tunnel in the case, for "Now": each one's cause, length and begin by
# the phone's clock, the newest first, and last whether it still looks at a setup, whose stretch it has not told yet; all it holds where its process is another since the case began. Nothing where it was not there to ask.
SAID=0 SAID_BY=""
stretches_said() { net 2>/dev/null | sed -n 's/^stretches \([0-9]*\)$/\1/p' | grep . || echo 0; }
said_since() {
    local since=$SAID
    [ -n "$SAID_BY" ] || return 0
    [ "$(network_pid)" = "$SAID_BY" ] || since=0
    net | awk -v since="$since" '$1 == "stretches" { left = $2 - since } $1 == "stretch" && left-- > 0 { printf " %s:%s:%s", $2, $3, $4 }
        $1 == "stretch-watched" && $2 == "yes" { printf " watched" }'
}
# How many new flows the fixtures began in the VPN in the case $1: the routed app's, since the other's marks go in two.
flows() {
    { grep "run=$RUN case=$1 " "$OUT/fixture.log" || true; } | sort -u |
        sed -nE 's/.* kind=(tcp-new|udp-new|name-c|name-api) total .*within=([0-9]*) .*/\2/p' | awk '{ n += $1 } END { print n + 0 }'
}

# What the network part says of itself as the case $1 breaks off, which the emulator's new start would take with it: in run 53118067304 a
# setup for the routes did not come on Android 10, and nothing that was kept says whether it was still looked for.
kept_of() { net >"$OUT/broke-$1.txt" 2>&1 || true; }

# --- What is done in a case -------------------------------------------------------------------------------------------

# Waits until the tunnel was set up again since the count $1, and gives the engine and the apps a moment.
replaced() { within 20 set_up_since "$1" || die "the tunnel was not set up again: $2"; }
do_nothing() { pause 8; }
do_list() { # left out and taken back by turns
    local i on=on before
    for i in $(seq 1 "$2"); do
        before=$(setups)
        takes "left-out-set $OTHER $on$" left-out-set "$OTHER" "$on"
        replaced "$before" "$OTHER left out, $on"
        note "event $1 list"
        if [ "$on" = on ]; then on=off; else on=on; fi
        pause 2
    done
}
# The list as it is, asked for again. Whether the tunnel is set up again for it is told, not required.
do_same() {
    local i before
    for i in $(seq 1 "$2"); do
        before=$(setups)
        takes "left-out-set $OTHER off$" left-out-set "$OTHER" off
        pause 3
        if set_up_since "$before"; then note "event $1 same made"; else note "event $1 same skipped"; fi
    done
}
# The list as the network screen changes it: two apps left out, taken together at a quiet moment, in one setup; then both taken
# back "at the next start", which waits; then at once. Noted: how many setups the first two made, and how many the wait.
do_together() {
    local before one waited also=com.android.settings
    before=$(setups)
    # The straight app sends all the while, and is spared for ten minutes, here eight seconds; then the routed one alone, which rests.
    takes 'quiet-spare 8000$' quiet-spare 8000
    takes "left-out-set $OTHER on$" left-out-set "$OTHER" on quiet
    takes "left-out-set $also on$" left-out-set "$also" on quiet
    within 40 set_up_since "$before" || say "$1: no quiet moment came: $(net | grep '^left-out-turn' || true)"
    pause 3
    one=$(($(setups) - before))
    takes "left-out-set $OTHER off$" left-out-set "$OTHER" off next
    takes "left-out-set $also off$" left-out-set "$also" off next
    pause 8
    waited=$(($(setups) - before - one))
    before=$(setups)
    takes "left-out-set $also off$" left-out-set "$also" off now
    replaced "$before" "asked for at once"
    note "event $1 together $one $waited"
    pause 2
}
do_kept() {
    local i before
    for i in $(seq 1 "$2"); do
        before=$(setups)
        takes 'setup-again$' setup-again
        replaced "$before" "with nothing changed"
        note "event $1 kept"
        pause 2
    done
}
# The setup that makes the routes whole, after an update, as the network part comes to it itself: five minutes after the update on a
# phone, here some seconds after Android has told of it, with the screen on all the while. The straight app goes on sending, and the
# routed one lies idle to the engine, whose flows Advanced refuses: for ten minutes, here seconds, every app is spared, then the
# routed one alone. The user's list of apps left out, which waits for the next start, waits on.
do_whole() {
    local before at took most=90 least=17000
    [ -z "${HANDOVER_QUICK:-}" ] || least=2000
    routes_are halves || die "a tunnel set up just after an update has not its routes in halves ($(routes))"
    install_told 60 2>>"$OUT/run.log"
    takes "left-out-set $OTHER on$" left-out-set "$OTHER" on next
    before=$(setups)
    takes 'quiet-spare 10000$' quiet-spare 10000
    takes 'routes-told 8000$' routes-told 8000
    at=$(now_ms)
    within "$most" routes_are whole || die "the tunnel's routes were not made whole by themselves"
    took=$(($(now_ms) - at))
    [ "$took" -ge "$least" ] || die "with an app routed, the tunnel was set up again $took ms after, while another app sent"
    set_up_since "$before" || die "the routes are said to be whole, and the tunnel was not set up again"
    note "event $1 whole"
    grep -q '^left-out-turn next waits true$' <<<"$(net)" || die "the setup for the routes took the list of apps left out with it: $(net | grep '^left-out-turn' || true)"
    pause 2
    takes "left-out-set $OTHER off$" left-out-set "$OTHER" off next
}
# No app goes through a tool, and the tunnel's routes are in halves, as the case before left them by an update; else by one more.
halves_alone() {
    takes 'chain-stored off$' chain-stored off
    install_told 60 2>>"$OUT/run.log"
    ! routes_are halves || return 0
    say "$1: the routes are whole already: Advanced is updated once more"
    before_update
    find_network
    commit_update
    within "$BACK_PLAIN" tunnel_anew "$PID" || start_tunnel
    install_told 60 2>>"$OUT/run.log"
    routes_are halves || die "a tunnel set up just after an update has not its routes in halves ($(routes))"
    in_sight
}
before_spared() { halves_alone spared; }
before_busy() { halves_alone busy; }
before_itself() { halves_alone real-time; }
before_quietly() { takes 'chain-stored off$' chain-stored off; }
after_spared() { chained; }
after_busy() { chained; }
after_itself() { chained; }
after_quietly() { chained; }
quiet_looked() { grep -q '^quiet-moment looked-for$' <<<"$(net)"; }
# The apps whose bytes the network part counted in five seconds, by UID: who keeps a quiet moment away.
moving() {
    local before
    before=$(net | grep '^activity-app ' || true)
    pause 5
    { diff <(echo "$before") <(net | grep '^activity-app ' || true) || true; } | sed -n 's/^> activity-app \([^ ]*\) .*/\1/p' | sort -u | paste -sd' '
}
# The setup that makes the routes whole, Android having told of the update in three seconds from now: not while the app sends, which
# goes on for a while after that; then the app rests, with a connection and a UDP socket open, and goes on once it is over.
do_spared() {
    local before at
    before=$(setups)
    takes 'quiet-spare 600000$' quiet-spare 600000
    takes 'routes-told 3000$' routes-told 3000
    within 60 quiet_looked || die "the network part looks for no quiet moment: $(net | grep -E '^(routes|quiet-moment) ' | paste -sd';' || true)"
    pause 15
    ! set_up_since "$before" || die "the tunnel was set up again while an app sent"
    fixture "$STRAIGHT" --es rest "$1"
    at=$(now_ms)
    within 150 routes_are whole || die "no quiet moment came while the app rested; what moved in five seconds: $(moving || true)"
    note "event $1 spared $(($(now_ms) - at))"
    fixture "$STRAIGHT" --es resume "$1"
    pause 3
}
# The same with an app that never rests, twenty seconds more being all that the setup waits for it: it comes then, and no sooner.
do_busy() {
    local at took most=90 least=20000
    [ -z "${HANDOVER_QUICK:-}" ] || most=10 least=4000
    takes 'quiet-spare 20000$' quiet-spare 20000
    takes 'routes-told 3000$' routes-told 3000
    at=$(now_ms)
    within "$most" routes_are whole || die "an app that goes on sending keeps the tunnel's routes in halves"
    took=$(($(now_ms) - at))
    [ "$took" -ge "$least" ] || die "the tunnel was set up again while an app sent, $took ms after, before its time"
    note "event $1 busy $took"
    pause 3
}
# The list of apps left out, changed as the network screen changes it, while no app goes through a tool: one that leaves an app out
# waits while another sends, and comes once it rests; one that takes the app back, which goes out past Datapavan until then, comes
# at the end of its time, here fifteen seconds, though the other never rests.
do_quietly() {
    local before at rested took most=60 least=14000
    [ -z "${HANDOVER_QUICK:-}" ] || most=10 least=3000
    before=$(setups)
    takes 'quiet-spare 600000$' quiet-spare 600000
    takes "left-out-set $OTHER on$" left-out-set "$OTHER" on quiet
    pause 12
    ! set_up_since "$before" || die "the list was changed while an app sent"
    fixture "$STRAIGHT" --es rest "$1"
    at=$(now_ms)
    within 150 set_up_since "$before" || die "no quiet moment came while the app rested; what moved in five seconds: $(moving || true)"
    rested=$(($(now_ms) - at))
    fixture "$STRAIGHT" --es resume "$1"
    pause 3
    before=$(setups)
    takes 'quiet-spare 15000$' quiet-spare 15000
    takes "left-out-set $OTHER off$" left-out-set "$OTHER" off quiet
    at=$(now_ms)
    within "$most" set_up_since "$before" || die "an app that goes on sending keeps one that was taken back outside the tunnel"
    took=$(($(now_ms) - at))
    [ "$took" -ge "$least" ] || die "the list was changed while an app sent, $took ms after, before its time"
    note "event $1 quietly $rested $took"
    pause 3
}
# None of the lab's words: the tunnel of an update makes its routes whole by itself, some five minutes after it, while the app has a
# connection open and sends nothing. Android may hold the alarm back for some minutes more.
do_itself() {
    local at n
    fixture "$STRAIGHT" --es rest "$1"
    at=$(now_ms)
    for n in $(seq 1 90); do ! routes_are whole || break; pause 10; done
    routes_are whole || die "the tunnel's routes were not made whole by themselves in $(($(now_ms) - at)) ms"
    note "event $1 itself $(($(now_ms) - at))"
    fixture "$STRAIGHT" --es resume "$1"
    pause 3
}
# An app with no permission makes a session in which Advanced would be installed, and keeps it open: it must halve no routes, which
# would let the network beneath reach every app in the VPN (the review of 2026-12-23, C1).
do_stranger() {
    fixture "$OTHER" --es run "$RUN" --es case "$1" --es session "$ADVANCED"
    within 20 fixture_said "$1" 1 'kind=session id=' || die "the fixture made no session: $(grep "case=$1 .*kind=session" "$OUT/fixture.log" | tail -1 | cut -d= -f5- || true)"
    pause 6
    routes_are whole || die "an app with no permission had the tunnel's routes halved"
    note "event $1 stranger"
    fixture "$OTHER" --es run "$RUN" --es case "$1" --es session none
}
do_address() {
    local i before to=spare
    for i in $(seq 1 "$2"); do
        before=$(setups)
        takes "addresses-forced $to$" addresses-force "$to"
        replaced "$before" "with the $to addresses"
        note "event $1 address"
        if [ "$to" = spare ]; then to=common; else to=spare; fi
        pause 2
    done
}
# The tunnel on its spare addresses, as after a network that used the common ones; then the choice left to the networks again,
# of which none uses them. The setup with the spare ones comes before the case, in which none may be made.
before_free() {
    local before
    before=$(setups)
    takes 'addresses-forced spare$' addresses-force spare
    replaced "$before" "with the spare addresses"
}
AFTER_SPARE="" NARROWEST=""
do_free() {
    local i before
    for i in $(seq 1 "$2"); do
        before=$(setups)
        takes 'addresses-forced auto$' addresses-force auto
        pause 3
        if set_up_since "$before"; then note "event $1 free made"; else note "event $1 free kept"; fi
    done
    AFTER_SPARE=1
}
# The emulator's own link and its route made narrower step by step, as a phone meets networks, and the first hop measured each
# time: a route that names an MTU of its own, as Android's may, is asked before its link. Where the kernel's answer does not
# follow them, the network part is told the number instead, and the event says so.
narrowest_is() { grep -q "^mtu-narrowest $1$" <<<"$(net)"; }
do_mtu() {
    local i route link mtu=1500 way
    route=$(ad shell su 0 ip route show table all 2>/dev/null | tr -d '\r' | sed -n '/^default .*dev [a-z0-9_]* /p' | grep -vE ' dev (tun|dummy)' | head -1) || true
    link=$(sed -n 's/.* dev \([a-z0-9_]*\) .*/\1/p' <<<"$route")
    [ -n "$link" ] || say "$1: the emulator's link was not found"
    echo "== the emulator's route: $route" >>"$OUT/run.log"
    # Split into its words below; without the MTU it may name.
    way=$(sed 's/ mtu [0-9]*//' <<<"$route")
    for i in $(seq 1 "$2"); do
        mtu=$((mtu - 20))
        if [ -n "$link" ]; then
            ad shell su 0 ip link set dev "$link" mtu "$mtu" >>"$OUT/run.log" 2>&1 || true
            # shellcheck disable=SC2086
            ad shell su 0 ip route change $way mtu "$mtu" >>"$OUT/run.log" 2>&1 || true
        fi
        takes 'first-hop-measure$' first-hop-measure
        if within 4 narrowest_is "$mtu"; then
            note "event $1 mtu measured"
        else
            takes "first-hop-measure $mtu$" first-hop-measure "$mtu"
            within 10 narrowest_is "$mtu" || die "the network part does not keep a first hop of $mtu: $(net | grep '^mtu' | paste -sd';' || true)"
            note "event $1 mtu told"
        fi
        pause 1
    done
    if [ -n "$link" ]; then
        ad shell su 0 ip link set dev "$link" mtu 1500 >>"$OUT/run.log" 2>&1 || true
        # shellcheck disable=SC2086
        ad shell su 0 ip route change $route >>"$OUT/run.log" 2>&1 || true
    fi
    NARROWEST=$mtu
}
# What the tunnel's next start has after the cases address-back and mtu, noted once.
next_start() {
    if [ -n "$AFTER_SPARE" ]; then
        note "next-addresses $(net | sed -n 's/^addresses \([a-z]*\) .*/\1/p')"
        AFTER_SPARE=""
    fi
    if [ -n "$NARROWEST" ]; then
        note "next-start $NARROWEST $(net | sed -n 's/^mtu \([0-9]*\) first-hop .*/\1/p')"
        NARROWEST=""
    fi
}
# Whether the tunnel is up in another process than $1, in which it was: a return may be over before it is looked for. A process
# that crashes has a second one of its name beside it while Android writes down why, its tunnel still there: on Android 15 that
# was taken for a return, and the new process crashed in its first second (run 51109419413). So one process, that says so itself.
tunnel_anew() { local now; now=$(network_pid); [[ $now =~ ^[0-9]+$ ]] && [ "$now" != "$1" ] && tunnel_up && running; }
# The tunnel gone since $2 (now_ms) with the process $3: waited for, then started by hand; how it came back, and how long after,
# are noted.
back() {
    local wait=$BACK_ALWAYS_ON how=self
    [ "${PHASE[$1]}" != plain ] || wait=$BACK_PLAIN
    within "$wait" tunnel_anew "$3" || { how=hand; start_tunnel; in_sight; }
    note "event $1 back $how $(($(now_ms) - $2))"
    next_start
    pause 3
    notice_goes "$1"
}
# The one notification that says the VPN is off (Notices.STOPPED), among those shown now: Android's list of the last ones that
# went holds it too, as another kind of record.
notified() { grep -qE "id=${1:-7205}( |$)" <<<"$(ad shell dumpsys notification --noredact 2>/dev/null | tr -d '\r' | grep "NotificationRecord(.*pkg=$ADVANCED " || true)"; }
not_notified() { ! notified; }
# Whether it goes once the tunnel is on again: after a second start in a row it stays for ten seconds.
notice_goes() { if within 15 not_notified; then note "event $1 notice gone"; else note "event $1 notice left"; fi; }
PID=""
find_network() {
    PID=$(network_pid)
    [[ $PID =~ ^[0-9]+$ ]] || die "the network part's process was not found ('$PID')"
}
kill_network() {
    find_network
    kill_app_process "$ADVANCED" "$PID" || die "the network part's process could not be killed"
}
do_death() {
    local at
    at=$(now_ms)
    kill_network
    note "event $1 death"
    back "$1" "$at" "$PID"
}
# A tunnel that must stay off since $2: watched for a while, then started by hand.
stays_off() {
    local how=hand
    ! within "$OFF" tunnel_up || how=self
    [ "$how" = self ] || { start_tunnel; in_sight; }
    note "event $1 back $how $(($(now_ms) - $2))"
    pause 3
    notice_goes "$1"
}
do_stopped() {
    local at
    at=$(now_ms)
    timeout -k 5 60 adb -s "$SERIAL" shell am start -W -n "$ADVANCED/$NETWORK_SCREEN" --ez stop true </dev/null >/dev/null || true
    within 20 tunnel_down || die "the tunnel did not stop"
    in_sight
    kill_network
    note "event $1 stopped"
    stays_off "$1" "$at"
}
# The user's "Force stop" in Android's settings; then Advanced opened, by its network screen, which says that the tunnel is off, or
# by its launcher alone, whose screens are the audit's; then an update of Advanced.
do_forced() { force_stopped "$1" -W -n "$ADVANCED/$NETWORK_SCREEN"; }
do_launched() { force_stopped "$1" -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p "$ADVANCED"; }
force_stopped() {
    local at
    at=$(now_ms)
    ad shell am force-stop "$ADVANCED"
    within 20 tunnel_down || die "the tunnel did not stop"
    timeout -k 5 60 adb -s "$SERIAL" shell am start "${@:2}" </dev/null >/dev/null || true
    pause 3
    in_sight
    install_apk "$APK" || die "Advanced could not be updated"
    note "event $1 ${DOES[$1]}"
    stays_off "$1" "$at"
}
# Android's leave for the app $1 to set up a VPN, given and read back.
consent() { ad shell appops set "$1" ACTIVATE_VPN allow >/dev/null 2>&1; grep -q 'ACTIVATE_VPN: allow' <<<"$(ad shell appops get "$1" ACTIVATE_VPN 2>/dev/null)"; }
# The lab's own VPN (lab/gaps-observer) takes the slot, as a circumvention tool does; then the network part's process dies, and
# Advanced is updated. Neither may take the slot back.
observer_up() { vpn_owned_by "$(uid_of "$OBSERVER")" "$(vpns)"; }
observer_ready() {
    install_apk "$ROOT/build/gaps-observer/gaps-observer.apk" || die "the lab's VPN did not install (lab/gaps-observer/build.sh)"
    observer_consent || die "the lab's VPN did not keep the user's consent"
}
# Android 15 can lose a consent given within a tenth of a second of the install: `ignore` 8 s later (runs 51357545187,
# 51708038236 and 52084617546). It is given until it is read three times, a second apart, before anything is stopped:
# do_dead's process has ten seconds in all from its fork, after which Android ends it ("start timeout"), and a first start of
# the lab's VPN without the consent took them whole.
observer_consent() {
    local stood=0
    for _ in $(seq 1 20); do
        if grep -q '^ACTIVATE_VPN: allow' <<<"$(ad shell appops get "$OBSERVER" ACTIVATE_VPN 2>&1 | tr -d '\r')"; then
            stood=$((stood + 1))
            [ "$stood" -lt 3 ] || return 0
        else
            [ "$stood" = 0 ] || say "Android lost the consent of the lab's VPN: it is given again"
            stood=0
            ad shell appops set "$OBSERVER" ACTIVATE_VPN allow
        fi
        pause 1
    done
    return 1
}
# A start that finds no consent all the same is asked again, with the consent given anew.
observer_takes() {
    local try
    for try in 1 2 3; do
        ad shell am start -n "$OBSERVER/.GapsObserver" --es routes lab --es apps every >/dev/null
        ! within 10 observer_up || return 0
        say "the lab's VPN is not up after its start $try: $(ad shell appops get "$OBSERVER" ACTIVATE_VPN 2>&1 | tr -d '\r' | head -1)"
        ad shell appops set "$OBSERVER" ACTIVATE_VPN allow
    done
    die "the lab's VPN did not come up"
}
# The slot must stay the lab's VPN's; then that one stops, and Advanced's tunnel must stay off, since $2.
observer_keeps() {
    if within "$OFF" tunnel_up || ! observer_up; then
        note "event $1 back self $(($(now_ms) - $2))"
    else
        ad shell am force-stop "$OBSERVER"
        within 20 not_observer || die "the lab's VPN did not stop"
        stays_off "$1" "$2"
    fi
    ad uninstall "$OBSERVER" >/dev/null 2>&1 || true
}
do_other() {
    local at
    at=$(now_ms)
    observer_ready
    observer_takes
    within 10 tunnel_down || die "two VPNs are up"
    [ -z "$(network_pid)" ] || kill_network
    pause 5
    install_apk "$APK" || die "Advanced could not be updated"
    note "event $1 other"
    observer_keeps "$1" "$at"
}
# The lab's VPN takes the slot after the network part's process died and before its tunnel is back, which Android then tells it
# nothing of. Android makes the process again after a second: it is stopped from its first moments on, by a loop on the emulator
# that looks for a process other than $PID, until the slot is taken.
HOLD='SECONDS=0; while [ $SECONDS -lt 30 ]; do for p in $(pidof %s:network); do [ $p = %s ] || { kill -STOP $p && echo held $p; exit 0; }; done; done; exit 1'
do_dead() {
    local at holds held
    observer_ready
    find_network
    # shellcheck disable=SC2059
    holds=$(printf "$HOLD" "$ADVANCED" "$PID")
    at=$(now_ms)
    ad shell "su 0 sh -c '$holds'" >"$OUT/.held" 2>>"$OUT/run.log" &
    held=$!
    pause 1
    kill_app_process "$ADVANCED" "$PID" || die "the network part's process could not be killed"
    wait "$held" || die "Android did not make the network part's process again, or it could not be stopped"
    held=$(sed -n 's/^held \([0-9]*\).*/\1/p' "$OUT/.held" | head -1)
    [ -n "$held" ] && tunnel_down || die "the tunnel was back before its new process was stopped"
    observer_takes
    ad shell "su 0 kill -CONT $held" >>"$OUT/run.log" 2>&1 || die "the process $held is gone while it was stopped"
    note "event $1 dead"
    observer_keeps "$1" "$at"
}
# The tunnel turned off and on again at once, both asked before the first is read: a stop that took the start with it left the
# tunnel off (run 51109419413, Android 10, where a screen made again asked both).
up_again() { local now; now=$(up_since); [ -n "$now" ] && [ "$now" != "$1" ] && running; }
do_offon() {
    local at since how=self
    since=$(up_since)
    at=$(now_ms)
    takes 'off-on asked$' off-on
    note "event $1 offon"
    within 20 up_again "$since" || { how=hand; start_tunnel; in_sight; }
    note "event $1 back $how $(($(now_ms) - at))"
    pause 3
    notice_goes "$1"
}
# The network part crashed, and each new process of it in its first moments, by a loop on the emulator, until Android makes none
# for 12 s, or for 30 s after the first, since Android 10 put that off by 10.2 s once (run 52746202064): where it gave the process up for its crashes it runs no job in it either (ADR 0034). The job that it holds is run, here at once.
EARLY='old=%s; z=" $(pidof zygote64 zygote) "; SECONDS=0; last=0; still=30; while [ $((SECONDS - last)) -lt $still ] && [ $SECONDS -lt 70 ]; do for p in $(pidof %s:network); do case " $old " in *" $p "*) continue;; esac; case "$z" in *" $(($(ps -o PPID= -p $p))) "*) kill -6 $p && echo crashed $p; last=$SECONDS; still=12;; esac; old="$old $p"; done; done'
do_early() {
    local at loop
    find_network
    # shellcheck disable=SC2059
    loop=$(printf "$EARLY" "$PID" "$ADVANCED")
    at=$(now_ms)
    ad shell "su 0 sh -c '$loop'" >"$OUT/.early" 2>>"$OUT/run.log" &
    pause 1
    ad shell run-as "$ADVANCED" kill -6 "$PID" 2>/dev/null || ad shell su 0 kill -6 "$PID" 2>/dev/null || die "the network part could not be made to crash"
    wait $! || die "the loop on the emulator ended by itself"
    cat "$OUT/.early" >>"$OUT/run.log"
    grep -q '^crashed' "$OUT/.early" || die "no new process was made to crash"
    tunnel_down || die "the tunnel came back without the job"
    # How many: each may have had its tunnel for a moment, and the app a stretch without one before it.
    note "event $1 early $(grep -c '^crashed' "$OUT/.early")"
    run_job
    back "$1" "$at" "$PID"
}
run_job() { ad shell cmd jobscheduler run -f "$ADVANCED" "$JOB" >>"$OUT/run.log" 2>&1 || die "Android did not run the job"; }
# The service beside the tunnel's ended, as a maker's Android may, and the process killed: nothing but the job that Android holds
# knows of the tunnel. Android runs it some twenty minutes later, here at once.
do_unkept() {
    local at
    find_network
    takes 'keeper-end true$' keeper-end
    at=$(now_ms)
    kill_app_process "$ADVANCED" "$PID" || die "the network part's process could not be killed"
    pause 5
    tunnel_down || die "the tunnel came back without the job"
    note "event $1 unkept"
    run_job
    back "$1" "$at" "$PID"
}
# A crash as a native part's is, by the signal its abort raises: Android counts it, and the process ends. A crash made with
# "am crash" waits, tunnel and all, until the dialog it shows is closed (Android 14, run 51065722188).
crash_network() {
    find_network
    ad shell run-as "$ADVANCED" kill -6 "$PID" 2>/dev/null || ad shell su 0 kill -6 "$PID" 2>/dev/null || die "the network part could not be made to crash"
}
not_observer() { ! observer_up; }
# A crash each time the tunnel is up, as a fault that comes back does. Android makes the process again about a second after each,
# from Android 13 on later while memory is short.
do_loop() {
    local at returns=0 wait=45
    [ -z "${HANDOVER_QUICK:-}" ] || wait=4
    at=$(now_ms)
    while [ "$returns" -le 4 ]; do
        crash_network
        within "$wait" tunnel_anew "$PID" || break
        returns=$((returns + 1))
        say "$1: back $returns, $(($(now_ms) - at)) ms after the first crash"
        pause 2
    done
    if notified; then note "event $1 loop $returns notice"; else note "event $1 loop $returns nothing"; fi
    if tunnel_up; then note "event $1 back self $(($(now_ms) - at))"; else stays_off "$1" "$at"; fi
}
# "Delete everything now" while the tunnel runs (ADR 0047, decision 7), by the markers it begins with, which a debug build's
# files can be given; then the network part's process dies. What a wipe leaves in memory is to come back with the tunnel, from a
# job that Android keeps in its own (Carried.kt), whose size a wipe must not change.
wipe_now() {
    local marker
    for marker in wipe-network wipe-app wipe-sweep; do
        ad shell run-as "$ADVANCED" sh -c "'printf full > /data/data/$ADVANCED/no_backup/$marker'"
    done
    takes 'profile-applied true$' profile-apply
    within 30 no_marker || die "the wipe did not end"
    [ "$(frozen)" = true ] || die "the running tunnel's chain was not frozen at the wipe"
}
no_marker() { ! grep -q '^wipe-' <<<"$(ad shell run-as "$ADVANCED" ls no_backup 2>/dev/null | tr -d '\r')"; }
frozen() { net profile-state | sed -n 's/^profile-frozen //p'; }
# The size Android's dump gives the job's transient extras: all that it says of them.
job_size() {
    ad shell dumpsys jobscheduler "$ADVANCED" | tr -d '\r' | grep -A60 "CarriedJob" | sed -n 's/.*Transient extras: mParcelledData.dataSize=\([0-9]*\).*/\1/p' | head -1 || true
}
# Whether the tunnel that came back has the wipe's copy, and whether it holds every app; then some seconds of traffic.
came_back_as() {
    note "state $1 $(frozen) $(net | sed -n 's/^routes-held //p')"
    pause 8
}
do_wiped() {
    local at before
    before=$(job_size)
    wipe_now
    note "job ${before:--} $(job_size | grep . || echo -)"
    at=$(now_ms)
    kill_network
    note "event $1 wiped"
    back "$1" "$at" "$PID"
    came_back_as "$1"
}
# The same with the job taken away, as where Android did not keep it.
do_held() {
    local at
    wipe_now
    ad shell cmd jobscheduler cancel "$ADVANCED" "$JOB" >>"$OUT/run.log" 2>&1 || die "Android did not cancel the job"
    at=$(now_ms)
    kill_network
    note "event $1 held"
    back "$1" "$at" "$PID"
    came_back_as "$1"
}
# The user passes onboarding and starts the tunnel again after a wipe.
after_wiped() {
    prepare
    chained
}
after_held() { after_wiped; }
# An update as a store makes one: in a session of Android's that names the package before anything of it is there, by an installer that
# may install packages. Until it is opened to be written the routes stay whole. The network part must have them in halves by then, below Android 17, since Android may tell itself of the install before it knows that
# the tunnel of before went with the process (run 51109419413, Android 10 and 12). `adb install` names no package.
SESSION="" UPDATE=/data/local/tmp/handover-update.apk
before_update() {
    ad push "$APK" "$UPDATE" >>"$OUT/run.log" 2>&1 || die "the update could not be copied to the emulator"
    SESSION=$(ad shell cmd package install-create -r -t -i "$INSTALLER" --pkg "$ADVANCED" -S "$(stat -c %s "$APK")" | sed -n 's/^Success.*\[\([0-9]*\)\].*/\1/p')
    [ -n "$SESSION" ] || die "Android made no session for the update"
    pause 3
    routes_are whole || die "an update that only waits has the tunnel's routes halved"
    grep -q '^Success' <<<"$(ad shell cmd package install-write -S "$(stat -c %s "$APK")" "$SESSION" base.apk "$UPDATE")" || die "the update could not be written"
    [ "$SDK_INT" -ge 37 ] || within 15 routes_are halves || die "an update is being installed, and the tunnel's routes are not in halves"
}
commit_update() {
    grep -q '^Success' <<<"$(ad shell cmd package install-commit "$SESSION")" || die "Advanced could not be updated"
    ad shell rm -f "$UPDATE" || true
}
do_update() {
    local at
    at=$(now_ms)
    find_network
    commit_update
    note "event $1 update"
    back "$1" "$at" "$PID"
}

# Whether the straight app is answered, and whether Android holds Advanced under its VPN's ingress filter, once Android has
# told of the installs so far. The lookups may take any way meanwhile, the network's resolver among them.
ask() {
    install_told 60 2>>"$OUT/run.log"
    ad shell dumpsys activity service "$NETWORK_SERVICE" dns-strict off dns-only off >/dev/null
    fixture "$STRAIGHT" --es run "$RUN" --es ask "$1" --es server "10.0.2.2:$TO_STRAIGHT"
    within 40 fixture_said "$1" 1 'kind=answers' || say "$1: the fixture did not say whether it was answered"
    ad shell dumpsys activity service "$NETWORK_SERVICE" dns-strict on dns-only on >/dev/null
    note "filter $1 $(filter_of)"
    # After an update the network part asks by itself, ten seconds after its tunnel's start.
    case $1 in update | update-on) if within 40 own_filter_since 0; then note "own-asked $1 itself"; else note "own-asked $1 never"; fi ;; esac
    note "own-filter $1 $(own_filter)"
}
# The network part's own test of whether Android's filter holds Advanced (OwnFilter.kt), asked now: what it says, "silent" where it
# has not answered. A yes is asked for again two seconds later, before it is said to the user.
own_filter_asked() { net | sed -n 's/^own-filter asked \([0-9]*\) .*/\1/p'; }
own_filter_since() { [ "$(own_filter_asked)" -gt "$1" ]; }
own_filter() {
    local before
    before=$(own_filter_asked)
    takes 'own-filter-ask asked$' own-filter-ask
    within 20 own_filter_since "$before" || { echo silent; return; }
    pause 5
    net | sed -n 's/^own-filter asked [0-9]* said \([a-z-]*\) .*/\1/p'
}
# Android's fault, as an install that is told late brings it by chance (run 51109419413): its connectivity service hears of Advanced's
# install while the tunnel is up. It hears of installs by a broadcast of Android's, which root may send too (`PermissionMonitor` from
# 12 on, `ConnectivityService` itself on 10 and 11). Where that brings nothing on Android 10, netd is given what the service would
# give it (INetd.firewallAddUidInterfaceRules, the 91st call of that version's INetd.aidl), and the run says so.
filter_holds() { [ "$(filter_of)" = held ]; }
cut_off() {
    local tun told wait=15
    # A made-up device that tells nothing is not waited for: the fixtures' flows of those seconds are too many for Android 10.
    [ -z "${HANDOVER_QUICK:-}" ] || wait=2
    told=$(ad shell su 0 am broadcast -a android.intent.action.PACKAGE_ADDED -d "package:$ADVANCED" --ei android.intent.extra.UID "$UID_ADVANCED" \
        -p android 2>&1 | tr -d '\r' | tail -1) || true
    ! within "$wait" filter_holds || return 0
    [ "$SDK_INT" = 29 ] || return 1
    say "the broadcast brought no filter on Android 10 (${told:-no answer}): netd is given its rule"
    # Its shell may not ask the kernel for the links (run 51343887079).
    tun=$(ad shell su 0 ip -o link show | sed -n 's/^[0-9]*: \(tun[0-9]*\): <[^>]*UP.*/\1/p' | head -1)
    ad shell su 0 service call netd 91 s16 "$tun" i32 1 i32 "$UID_ADVANCED" >>"$OUT/run.log" 2>&1 || true
    within 15 filter_holds
}
do_cut() {
    local before after shown=nothing
    before=$(own_filter)
    cut_off || die "the fault was not brought: Android's filter does not hold Advanced ($(filter_of))"
    after=$(own_filter)
    ! notified 7207 || shown=notice
    note "event $1 cut $before $after $shown"
    # What run.sh does after a case that leaves the filter held: the emulator is started anew.
    note "filter $1 held"
    pause 3
}
# As scripts/adb-ui.sh's keep_filter reads it: the connectivity service prints the map by UID from Android 13, netd before,
# whom Android's policy lets root alone ask, not the shell. An image whose kernel gives Android no BPF has no such filter.
filter_of() {
    local map
    if [ "$SDK_INT" -ge 33 ]; then
        map=$(ad shell dumpsys connectivity trafficcontroller 2>&1) || true
    else
        map=$(ad shell su 0 dumpsys netd trafficcontroller 2>&1) || true
    fi
    { echo "== Android's firewall map, and Advanced's own entries ($UID_ADVANCED):"; grep -E "UidOwnerMap|BPF module|^ *$UID_ADVANCED " <<<"$map" || head -3 <<<"$map"; } >>"$OUT/run.log"
    if grep 'BPF module status: NONE' <<<"$map" >/dev/null; then
        echo none
    elif ! grep 'UidOwnerMap' <<<"$map" >/dev/null; then
        echo unread
    elif ingress_filter_line "$UID_ADVANCED" <<<"$map" >/dev/null; then
        echo held
    else
        echo clear
    fi
}

# A tunnel that comes up within five minutes of an install has its routes in halves, and makes them whole by a setup of its own once
# they are past, in whatever case runs then: 15 ms without the VPN in "wiped-held" on Android 15 and one datagram in "given-up" on
# 10, both of run 51185442326 and both five minutes after "forced-launcher"'s update. A case that ends the network part's process
# waits until they are past; the death after an update's return is that update's own case.
SETTLES=310
install_settled() {
    local age
    [ -z "${HANDOVER_QUICK:-}" ] || return 0
    age=$(ad shell "echo \$((\$(date +%s) - \$(stat -c %Y \$(pm path $ADVANCED | sed -n '1s/^package://p'))))" | tr -d '\r')
    [[ "$age" =~ ^[0-9]+$ ]] || die "when Advanced was last installed cannot be read: $age"
    [ "$age" -lt "$SETTLES" ] || return 0
    say "$1: Advanced was installed $age s ago: the case waits until its routes are made whole for good"
    pause $((SETTLES - age))
}

# The tool that the downloads go through, up and found by the network part: asked before each of them, since a start of the emulator
# ends it and adb's way to this computer.
TOOL_APP=org.visadahyu.datapavan.testtool TOOL_PORT=10870
tool_found() { grep -qx "chain-tool $TOOL_PORT" <<<"$(net chain-tool)"; }
tool_there() {
    if [ -z "$TOOL" ]; then
        TOOL=1
        say "the lab's tool is there from now on, for the downloads"
        install_apk "$ROOT/build/test-tool/test-tool.apk" || die "the lab's tool did not install (lab/handover/build.sh)"
    fi
    ad reverse "tcp:$TO_ROUTED" "tcp:$TO_DOWNLOADS" >>"$OUT/run.log" 2>&1 || die "adb leads no port of the emulator's to this computer"
    ad shell am start-foreground-service -n "$TOOL_APP/.ToolService" --ei port "$TOOL_PORT" --es map 10.0.2.2=127.0.0.1 >/dev/null
    tool_found || chained
    within 90 tool_found || die "the network part did not find the lab's tool"
}
# No tool again, as before the first of them. A tunnel started anew has the routed app wait for one until a search finds it.
tool_gone() {
    ad uninstall "$TOOL_APP" >/dev/null 2>&1 || true
    ad reverse --remove "tcp:$TO_ROUTED" >/dev/null 2>&1 || true
    TOOL=""
    say "the lab's tool is gone"
    timeout -k 5 60 adb -s "$SERIAL" shell am start -W -n "$ADVANCED/$NETWORK_SCREEN" --ez stop true </dev/null >/dev/null || true
    within 20 tunnel_down || die "the tunnel did not stop"
    start_tunnel
    in_sight
    ! tool_found || die "the lab's tool is still found once it is gone"
}

# What a case needs before it begins, with the tunnel as a user or Android starts it: the tunnel up, and its routes whole, which an
# install of the case before left in halves; the cases that make them whole need them so.
ready() {
    if ! tunnel_up; then
        say "$1: the tunnel is off before it: it is started by hand"
        start_tunnel
        in_sight
    fi
    if downloads "$1"; then tool_there; elif [ -n "$TOOL" ]; then tool_gone; fi
    case ${DOES[$1]} in death | offon | loop | unkept | early | wiped | held) [ "$1" = death-again ] || install_settled "$1" ;; esac
    case ${DOES[$1]} in whole | spared | busy | itself) ;; *) routes_are whole || make_whole ;; esac
}
the_case() {
    case ${PHASE[$1]} in plain | always-on) ready "$1" ;; esac
    if declare -F "before_${DOES[$1]}" >/dev/null; then "before_${DOES[$1]}"; pause 2; fi
    begin "$1"
    "do_${DOES[$1]}" "$1" "${TIMES[$1]}"
    end "$1"
    case $1 in still | update | whole | update-on) ask "$1" ;; esac
    ! declare -F "after_${DOES[$1]}" >/dev/null || "after_${DOES[$1]}"
}
# What a case leaves to the next ones; a case runs in a shell of its own, and hands them back by a file.
HANDED=(TOOK AFTER_SPARE NARROWEST TOOL)
hand_back() { local name; for name in "${HANDED[@]}"; do printf '%s=%q\n' "$name" "${!name}"; done >"$OUT/.handed"; }
one() {
    local code
    asked "$1" || return 0
    # A setup that makes an update's routes whole, and the death after that update's return, come in the same run of Android.
    if [ "$ROOM" != 0 ] && [ "$TOOK" -ge "$ROOM" ] && [ "$1" != whole ] && [ "$1" != death-again ]; then
        say "the emulator has taken $TOOK of the fixtures' flows since its start: it is started anew"
        # shellcheck disable=SC2086
        restart $STARTED
    fi
    [ "${PHASE[$1]}" != locked ] || [ "${DOES[$1]}" = nothing ] || die "$1: the tunnel gone, or away for a moment, while connections without a VPN are blocked is lane 2's"
    say "case $1"
    rm -f "$OUT/.handed"
    # Not as part of a list or a condition, in which bash would let a command inside fail and go on.
    set +e
    (
        set -e
        CASE=$1
        trap hand_back EXIT
        the_case "$1"
    )
    code=$?
    set -e
    # shellcheck disable=SC1091
    . "$OUT/.handed"
    if [ "$code" != 0 ]; then
        grep -q "^broke $1 " "$OUT/run.txt" || note "broke $1 a command of the run failed (run.log)"
        [ "${PHASE[$1]}" = before ] || kept_of "$1"
        sound_again "$1"
    elif [ "${PHASE[$1]}" = plain ] && grep -qx "filter $1 held" "$OUT/run.txt" && ! { [ "$1" = cut-off ] && wanted always-on; }; then
        say "Android holds Advanced under its ingress filter after $1: the emulator is started anew"
        # shellcheck disable=SC2086
        restart $STARTED
    fi
}
# After a case that broke off: its traffic halted, the lab's VPN gone, the emulator started anew and Advanced as before the first
# case. Not while connections without a VPN are blocked, where the tunnel is left alone, and not after the last case.
sound_again() {
    local name after="" more="" pkg
    for name in "${ORDER[@]}"; do
        [ -z "$after" ] || ! asked "$name" || more=1
        [ "$name" != "$1" ] || after=1
    done
    for pkg in "$ROUTED" "$STRAIGHT"; do fixture "$pkg" --es halt "$1" || true; done
    [ -n "$more" ] && [ "${PHASE[$1]}" != locked ] && [ "${PHASE[$1]}" != before ] || return 0
    say "$1 broke off: the emulator is started anew, so that the next case begins sound"
    ad uninstall "$OBSERVER" >/dev/null 2>&1 || true
    # The user's list as before the first case too: one that a case had changed would be the next start's, and a later case that leaves the
    # same app out would change nothing, and break off for the first one's sake (run 53118067304, Android 10).
    net left-out-set "$OTHER" off next >/dev/null || true
    net left-out-set "$ROUTED" off next >/dev/null || true
    # shellcheck disable=SC2086
    restart $STARTED
    prepare
    chained
}
phase() { local name; for name in "${ORDER[@]}"; do [ "${PHASE[$name]}" != "$1" ] || one "$name"; done; }
wanted() { local name; for name in "${ORDER[@]}"; do [ "${PHASE[$name]}" != "$1" ] || ! asked "$name" || return 0; done; return 1; }

# Starts the emulator anew, with Android's always-on VPN set for Advanced where $1 says so, and connections without a VPN
# blocked where $2 is 1; Android itself then brings the tunnel up.
restart() {
    if [ "$1" = always-on ]; then
        ALWAYS_ON_SET=1
        ad shell settings put secure always_on_vpn_app "$ADVANCED"
        ad shell settings put secure always_on_vpn_lockdown "$2"
    fi
    # Android keeps its app-ops, the VPN's consent among them, in memory (scripts/verify-onboarding.sh, reboot_and_unlock).
    ad shell cmd appops write-settings >/dev/null 2>&1 || ad shell appops write-settings >/dev/null 2>&1 || true
    keep_logs
    ad shell sync
    ad reboot >/dev/null 2>&1 || true
    note "started"
    TOOK=0 STARTED="$1 $2"
    pause 20
    timeout -k 5 240 adb -s "$SERIAL" wait-for-device </dev/null || die "the emulator did not come back"
    within 240 booted || die "the emulator did not start again"
    awake
    if [ "$1" != always-on ]; then
        start_tunnel 3
    elif ! within 120 tunnel_up; then
        say "Android did not start its always-on VPN within 120 s: it is started by hand"
        start_tunnel
    fi
    mobile_only
    within 30 says "always-on $([ "$1" = always-on ] && echo true || echo false) lockdown $([ "$2" = 1 ] && echo true || echo false)" ||
        die "the network part reads Android's always-on otherwise: $(net | grep '^always-on' || true)"
    next_start
    in_sight
    within 60 both_up || die "the fixtures did not come up after the emulator's start"
    install_told 90 2>>"$OUT/run.log"
}
# How the emulator was last started: restart's own arguments.
STARTED="by-hand 0"
booted() { [ "$(ad shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; }
says() { grep -q "^$1" <<<"$(net 2>/dev/null)"; }

# Advanced as one has it who passed onboarding with ADR 0047's switch off, its tunnel started, and its lookups asked of a resolver
# that does not answer; then the routed app sent through a tool that is not there.
prepare() {
    setup_done "$ADVANCED"
    ad shell run-as "$ADVANCED" sh -c "'printf off > /data/data/$ADVANCED/no_backup/profile'"
    start_tunnel
    takes 'dns-applied' dns-choice doh "https://doh.handover.invalid:9/dns-query" 10.0.2.2
}
chained() {
    takes 'chain-stored on$' chain-stored on "$ROUTED"
    in_sight
}

# --- The run ----------------------------------------------------------------------------------------------------------

ad logcat -c >/dev/null 2>&1 || true
awake
for apk in routed straight other; do
    install_apk "$ROOT/build/handover-fixture/handover-fixture-$apk.apk" || die "the fixture '$apk' did not install (lab/handover/build.sh)"
done
mobile_only
phase before

# The first install, its tunnel started at once, as a user's may be: before Android has told of it.
say "Advanced's first install, its tunnel started at once"
install_apk "$APK" || die "Advanced did not install"
grep -q DEBUGGABLE <<<"$(ad shell dumpsys package "$ADVANCED" | tr -d '\r' | grep -m1 'pkgFlags=' || true)" || die "$APK is no debug build"
UID_ADVANCED=$(uid_of "$ADVANCED")
[[ $UID_ADVANCED =~ ^[0-9]+$ ]] || die "Advanced has no UID"
note "sha256 $(sha256sum "$APK" | cut -d' ' -f1)"
within 10 consent "$ADVANCED" || die "the VPN's consent was not given"
[ "$SDK_INT" -lt 33 ] || ad shell pm grant "$ADVANCED" android.permission.POST_NOTIFICATIONS
prepare
ask first
if grep -q '^filter first held$' "$OUT/run.txt"; then
    # Only a restart ends that, and every case after it would find no app answered.
    say "Android holds Advanced under its ingress filter after the first install: the emulator is started anew"
    restart by-hand 0
fi
chained
pause 3

phase plain
if wanted always-on; then restart always-on 0; phase always-on; fi
if wanted locked; then restart always-on 1; phase locked; fi
say "the run is over: lab/handover/check.py $OUT --capture CAPTURE, once the emulator has stopped"
