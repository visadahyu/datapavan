#!/usr/bin/env bash
# BH4's spike of Android's count against the tunnel (DESIGN §13.3, BH4): runs the scripted cases on one emulator and checks
# them (lab/byte-count/check.py, which holds the rule); docs/spikes/2026-12-bh4-byte-count.md says how, where, and what came out.
#
#   lab/byte-count/run.sh --serial SERIAL --out DIR [--port PORT] [--cases LIST] [--advanced APK] [--no-check]
#
#   --serial     the emulator (emulator-NNNN); every adb command names it
#   --out        where the run's files go (made; an existing run there is refused)
#   --port       the port of the lab's server (lab/byte-count/server.py), which the run starts and stops; 8798 by default
#   --cases      some of the cases, comma-separated (check.py --cases lists them); by default all
#   --advanced   Advanced's debug APK; build/byte-count/advanced.apk by default (lab/byte-count/build.sh)
#   --no-check   leaves the check to a later `lab/byte-count/check.py DIR`
#
# It installs Advanced's debug build and the fixtures, gives the VPN consent, and usage access to the reader alone, with adb; it
# leaves the fixture `out` out of the tunnel (ADR 0041) and keeps the connection log, whose records hold the tunnel's own count of
# each app. Each reading takes the VPN's interfaces, the tunnel's log, Android's count by the call an app may make, the log again
# and the interfaces again, in the order the rule needs (check.py says why); a snapshot has Android count first and keeps the
# shell's dump too. The cases of lateness, of a tunnel's start and of a restart read by the reader alone, never polled by the
# shell, as an app must. What it did, in its order, is run.txt's lines.
#
# No case runs with Android's "Block connections without VPN" on, and none ends Advanced's process: the tunnel runs, is replaced,
# or was stopped and started as a user does it.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
command -v adb >/dev/null || PATH="$PATH:$SDK/platform-tools"
ADVANCED=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
NETWORK_SERVICE=$ADVANCED/org.visadahyu.datapavan.network.NetworkVpnService
IN=org.visadahyu.lab.bytefixture
APP_OUT=$IN.out READER=$IN.reader UPDATED=$IN.updated
ACT=$IN.ByteFixture
RCV=$IN.ByteReader
FIXTURES="$ROOT/build/byte-fixture/byte-fixture"
# Android's 15 seconds between two polls that an app's query may start (NetworkStatsService's POLL_RATE_LIMIT_MS; ADR
# 0025), and a second more. lab/byte-count/test-run.sh shortens it for its made-up device.
FRESH=${BYTE_COUNT_FRESH:-16}
# How long after Advanced's install a tunnel that starts has its routes whole at once (TunnelRoutes.TOLD_MS), and some seconds.
SETTLED=${BYTE_COUNT_SETTLED:-310}
# A pause of $1 seconds that gives a device time; a tenth of it and less on the made-up one.
pause() { if [ -z "${BYTE_COUNT_QUICK:-}" ]; then sleep "$1"; else sleep "0.$1"; fi; }

SERIAL="" OUT="" PORT=8798 CASES="" CHECK=1
ADVANCED_APK="$ROOT/build/byte-count/advanced.apk"
usage() { sed -n '5,13p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2; exit 2; }
while [ $# -gt 0 ]; do
    case $1 in
        --serial) SERIAL=$2; shift 2 ;;
        --out) OUT=$2; shift 2 ;;
        --port) PORT=$2; shift 2 ;;
        --cases) CASES=$2; shift 2 ;;
        --advanced) ADVANCED_APK=$2; shift 2 ;;
        --no-check) CHECK=0; shift ;;
        *) usage ;;
    esac
done
[ -n "$SERIAL" ] && [ -n "$OUT" ] || usage
export ANDROID_SERIAL=$SERIAL
# The helpers that read the networks, the VPN's owner and Wi-Fi's state, on ANDROID_SERIAL's device.
# shellcheck source=scripts/emulator-networks.sh
. "$ROOT/scripts/emulator-networks.sh"

# adb with the device's serial, each command bounded at 90 s, its stdin closed.
ad() { timeout -k 5 90 adb -s "$SERIAL" "$@" </dev/null; }
say() { echo "== $*" | tee -a "$OUT/run.log"; }
die() { echo "!! $*" | tee -a "$OUT/run.log" >&2; exit 1; }
note() { echo "$*" >>"$OUT/run.txt"; }

[ "$(ad get-state 2>/dev/null)" = device ] || { echo "no device $SERIAL" >&2; exit 1; }
qemu=$(ad shell getprop ro.kernel.qemu | tr -d '\r')$(ad shell getprop ro.boot.qemu | tr -d '\r')
[[ $qemu == *1* ]] || { echo "$SERIAL is not an emulator: this runs on nothing else" >&2; exit 2; }
[ ! -e "$OUT/run.txt" ] || { echo "$OUT already holds a run" >&2; exit 2; }
mkdir -p "$OUT"
: >"$OUT/run.log"
RUN=b$(date -u +%Y%m%d%H%M%S)
SDK_INT=$(ad shell getprop ro.build.version.sdk | tr -d '\r')
[ "$SDK_INT" -ge 31 ] || die "before Android 12 no app is told what a VPN's interface dropped: the rule has nothing to say on API $SDK_INT"
[ -n "$CASES" ] || CASES=$(python3 -I "$HERE/check.py" --cases | paste -sd, -)

# On CI, the image is the one pinned for its version (lab/byte-count/emulator-images.tsv; scripts/emulator-image.sh pin
# leaves its mark before the emulator starts), as scripts/emulator-shard.sh requires of the shards.
if [ "${GITHUB_ACTIONS:-}" = true ]; then
    mark=${PIN_MARK:-${RUNNER_TEMP:-/tmp}/emulator-image-pinned}
    [ -s "$mark" ] || die "the AVD was not set on the pinned image (scripts/emulator-image.sh pin's lines above)"
    expected=$(EMULATOR_IMAGES="$HERE/emulator-images.tsv" "$ROOT/scripts/emulator-image.sh" fingerprint "$SDK_INT")
    fingerprint=$(ad shell getprop ro.build.fingerprint | tr -d '\r')
    [ "$fingerprint" = "$expected" ] || die "the emulator booted $fingerprint, not the pinned $expected"
    say "the image is the one pinned for API level $SDK_INT ($(cat "$mark"))"
fi

SERVER_PID="" TUNNEL=0 WIFI_OFF=0 failed=0
cleanup() {
    [ -z "$SERVER_PID" ] || kill "$SERVER_PID" 2>/dev/null || true
    [ "$WIFI_OFF" = 0 ] || ad shell svc wifi enable >/dev/null 2>&1 || true
    [ -s "$OUT/logcat.txt" ] || ad logcat -d -v epoch >"$OUT/logcat.txt" 2>/dev/null || true
}
trap cleanup EXIT

{
    echo "run $RUN"
    echo "format 3"
    echo "sdk $SDK_INT"
    echo "release $(ad shell getprop ro.build.version.release | tr -d '\r')"
    echo "kernel $(ad shell uname -r | tr -d '\r')"
    echo "build $(ad shell getprop ro.build.fingerprint | tr -d '\r')"
    echo "cases $CASES"
} >"$OUT/run.txt"
say "BH4's byte count spike: run $RUN, API $SDK_INT"

# The connection log keeps its records by the device's day, and the tunnel's count is read from today's.
clock=$(ad shell date +%H:%M | tr -d '\r')
[[ $clock =~ ^([0-9][0-9]):([0-9][0-9])$ ]] || die "the device's clock could not be read ('$clock')"
[ $((1440 - 10#${BASH_REMATCH[1]} * 60 - 10#${BASH_REMATCH[2]})) -ge 90 ] ||
    die "the device's day ends within 90 minutes (it is $clock there): a run across it cannot be read"

for apk in "$FIXTURES"-{in,out,reader,updated,updated-2}.apk "$ADVANCED_APK"; do
    [ -f "$apk" ] || die "no $apk (lab/byte-count/build.sh)"
done
python3 -I "$HERE/server.py" --port "$PORT" --log "$OUT/server.jsonl" --serve "$FIXTURES-updated-2.apk" >>"$OUT/run.log" 2>&1 &
SERVER_PID=$!
sleep 1
kill -0 "$SERVER_PID" 2>/dev/null || die "the lab's server did not start on port $PORT"

ad logcat -G 16M >/dev/null 2>&1 || true
ad logcat -c >/dev/null 2>&1 || true
ad shell svc power stayon true
ad shell input keyevent KEYCODE_WAKEUP
ad shell wm dismiss-keyguard >/dev/null 2>&1 || true
# Both networks up before anything is installed: bringing mobile data back may boot the emulator anew.
wait_up 60 || mobile_again || say "no mobile data ($(networks)): the cases on it will say so"
wait_up 60 wifi || wifi_again 60
up WIFI || die "the emulator has no Wi-Fi ($(networks); $(wifi_state))"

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
for apk in "$FIXTURES"-{in,out,reader,updated}.apk "$ADVANCED_APK"; do
    install_apk "$apk" || die "$apk did not install"
    note "sha256 $(basename "$apk") $(sha256sum "$apk" | cut -d' ' -f1)"
done
INSTALLED=$SECONDS
uid_of() { ad shell cmd package list packages -U "$1" | tr -d '\r' | sed -n "s/^package:$1 uid:\([0-9]*\).*$/\1/p"; }
grep -q 'DEBUGGABLE' <<<"$(ad shell dumpsys package "$ADVANCED" | tr -d '\r' | grep -m1 'pkgFlags=' || true)" ||
    die "$ADVANCED is not installed as a debug build"
UID_ADVANCED=$(uid_of "$ADVANCED")
for who in "in $IN" "out $APP_OUT" "reader $READER" "updated $UPDATED" "advanced $ADVANCED" "downloads com.android.providers.downloads" \
    "gms com.google.android.gms"; do
    uid=$(uid_of "${who#* }")
    [ -n "$uid" ] || die "${who#* } is not installed"
    note "uid ${who%% *} $uid"
done
note "update $(stat -c %s "$FIXTURES-updated-2.apk")"
ad shell appops set "$READER" GET_USAGE_STATS allow
# One period for every reading of the run (ADR 0025): a two-hour boundary at least a day before, to two days after.
NOW=$(ad shell date +%s | tr -d '\r')
START=$(((NOW - 86400) / 7200 * 7200))000 END=$((NOW + 172800))000

# The reader's answer to $1 (ByteReader.java), the rest as extras.
asked() { ad shell am broadcast --include-stopped-packages --receiver-foreground -n "$READER/$RCV" --es what "$@" | tr -d '\r'; }
# The apps that may have Android count their traffic under another app's UID (UPDATE_DEVICE_STATS), as the reader finds them.
SERVICES=$(asked services | sed -n 's/^service \([0-9]*\)$/\1/p')
[ -n "$SERVICES" ] || die "the reader found no app that may charge its traffic to another"
sed 's/^/service /' <<<"$SERVICES" >>"$OUT/run.txt"

vpns() { ad shell dumpsys connectivity | tr -d '\r' | grep -E 'ni\{(VPN |\[type: VPN)' || true; }
tunnel_up() { vpn_owned_by "$UID_ADVANCED" "$(vpns)"; }
tunnel_down() { ! tunnel_up; }
start_tunnel() {
    [ "$TUNNEL" = 0 ] || return 0
    timeout -k 5 60 adb -s "$SERIAL" shell am start -W -n "$ADVANCED/$NETWORK_SCREEN" --ez start true </dev/null >/dev/null || true
    TUNNEL=1
    within 30 tunnel_up || die "the network part's tunnel did not come up"
    note up
}
stop_tunnel() {
    [ "$TUNNEL" = 1 ] || return 0
    # A tunnel that starts soon after Advanced's install has its routes in halves, and is set up again some minutes later (ADR
    # 0034): the cases that stop it wait that out first.
    while [ $((SECONDS - INSTALLED)) -lt "$SETTLED" ]; do sleep 1; done
    timeout -k 5 60 adb -s "$SERIAL" shell am start -W -n "$ADVANCED/$NETWORK_SCREEN" --ez stop true </dev/null >/dev/null || true
    within 30 tunnel_down || die "the network part's tunnel did not go down"
    TUNNEL=0
    note down
}
net() { ad shell dumpsys activity service "$NETWORK_SERVICE" "$@" | tr -d '\r' | sed 's/^ *//'; }
takes() { # the network part's debug command $2..., which answers with a line that matches $1
    local answer=$1
    shift
    grep -q "^$answer$" <<<"$(net "$@")" || die "the network part did not take: $*"
}
# How often the network part has set its tunnel up again; $1 "kept" for those the running engine took, on the VPN network
# that Android kept, or "all".
setups() { net | awk -v kept="${1:-all}" '/^setups kept [0-9]+ anew [0-9]+$/ { print kept == "kept" ? $3 : $3 + $5 }'; }
set_up_since() { [ "$(setups "${2:-all}")" -gt "$1" ]; }
# The app $1 left out of the tunnel, or taken back ($2, on or off): the tunnel is set up again for it, and nothing moves
# until the engine has taken the new one. Android gives the apps the new VPN network a moment before that, and a download
# begun 15 ms before the engine had it stood still after 341 kB (Android 10, run 50966200597).
left_out() {
    local before
    before=$(setups)
    [[ $before =~ ^[0-9]+$ ]] || die "the network part did not say how often it set its tunnel up"
    takes "left-out-set $1 $2" left-out-set "$1" "$2"
    within 20 set_up_since "$before" || die "the tunnel was not set up again after $1 was left out, $2"
    note "replaced list"
    pause 2
}
# The tunnel set up again with the same apps and addresses: Android keeps its network (DESIGN, unit 12b).
set_up_again() {
    local before
    before=$(setups kept)
    [[ $before =~ ^[0-9]+$ ]] || die "the network part did not say how often it kept its tunnel's network"
    takes setup-again setup-again
    within 20 set_up_since "$before" kept || die "the tunnel was not set up again on the network it had"
    note "replaced kept"
    pause 2
}
routes_whole() { grep -q '^routes whole$' <<<"$(net)"; }

# --- A reading --------------------------------------------------------------------------------------------------------

# The tunnel's own count, as the file $1: how the tunnel is, and the connection log's records of today. Its last line says how
# many lines are before it.
engine() {
    local file="$OUT/engine-$1.txt" said
    if [ "$TUNNEL" = 0 ]; then printf 'no-tunnel\nend 1\n' >"$file"; return 0; fi
    said=$(net log-flush)
    grep -q '^log-flushed$' <<<"$said" || die "the connection log did not take the engine's records ($1)"
    { echo log; grep -E '^(setups kept|routes|mtu|counters) ' <<<"$said"; } >"$file"
    said=$(net log-today) || die "the connection log was not read ($1)"
    # Android gives a service's dump 10 seconds, and then cuts it with a line that says so.
    ! grep -qE 'Failure while dumping|DUMP TIMEOUT' <<<"$said" || die "Android cut the connection log's dump ($1)"
    sed -n 's/^log-record //p' <<<"$said" >>"$file"
    echo "end $(wc -l <"$file")" >>"$file"
}
answered() { grep -q '^took ' "$1" || die "the reader gave no answer: $(tail -c 300 "$1")"; }
interfaces() { asked tuns >"$OUT/tuns-$1.txt"; answered "$OUT/tuns-$1.txt"; }
# Android's count by the call an app may make: the reader's answer, and when it was asked, for the 15 seconds' rule.
LAST_QUERY=-100
read_counts() {
    asked counts --el start "$START" --el end "$END" >"$OUT/api-$1.txt"
    LAST_QUERY=$SECONDS
    answered "$OUT/api-$1.txt"
}
wait_fresh() { while [ $((SECONDS - LAST_QUERY)) -le "$FRESH" ]; do sleep 1; done; }
# Makes Android count now, and says how: by the shell; where the image refuses that to the shell, as Android 12's does
# (NETWORK_STACK), as root by the image's own su; "refused" where neither may.
poll() {
    if grep -q '^Forced poll' <<<"$(ad shell dumpsys netstats --poll 2>&1 | tr -d '\r')"; then echo forced; return; fi
    if grep -q '^Forced poll' <<<"$(ad shell su 0 dumpsys netstats --poll 2>&1 | tr -d '\r')"; then echo forced-su; return; fi
    echo refused
}
# One reading, in the order the rule needs: the interfaces, a second, the tunnel, Android, the tunnel, two seconds, the interfaces.
# Of a snapshot Android is made to count first, and the shell's dump is kept too, with a line once it has come to its end on the
# device. Its line in run.txt comes once all of it is there.
reading() {
    local name=$1 how=query kind=${2:-read}
    interfaces "$name-before"
    pause 1
    engine "$name-before"
    [ "$kind" = read ] || how=$(poll)
    read_counts "$name"
    [ "$kind" = read ] || ad shell 'dumpsys netstats --uid --tag && echo end-of-dump' | tr -d '\r' >"$OUT/netstats-$name.txt"
    engine "$name-after"
    pause 2
    interfaces "$name-after"
    note "reading $name $how $kind"
}
fresh_reading() { wait_fresh; reading "$1"; }
# A reading a moment after the traffic, Android made to count first, so that what is compared is what each count holds and
# not how late it is.
snap() { pause 3; reading "$1" snapshot; }

# --- The traffic ------------------------------------------------------------------------------------------------------

# Starts the part $1 of a case, as check.py's table has it (--moves): which fixture, on which network, what; the rest are
# extras. An operation that goes on ends once it is told to (halt).
declare -A MOVES=()
while read -r name asked; do MOVES[$name]=$asked; done < <(python3 -I "$HERE/check.py" --moves)
[ "${#MOVES[@]}" -gt 0 ] || die "check.py names nothing to move"
fixture_of() { if [ "$1" = in ]; then echo "$IN"; else echo "$IN.$1"; fi; }
move() {
    local name=$1 who net what
    [ -n "${MOVES[$name]:-}" ] || die "check.py has no part $name"
    read -r who net what <<<"${MOVES[$name]}"
    what=${what/:update/:$(sed -n 's/^update //p' "$OUT/run.txt")}
    shift
    ad shell am start -n "$(fixture_of "$who")/$ACT" --es run "$RUN" --es case "$name" --es server "10.0.2.2:$PORT" --es do "$what" --es net "$net" "$@" >/dev/null
}
halt() {
    local name who
    for name in "$@"; do
        read -r who _ <<<"${MOVES[$name]}"
        ad shell am start -n "$(fixture_of "$who")/$ACT" --es run "$RUN" --es halt "$name" >/dev/null
    done
    for name in "$@"; do finish "$name" 60; done
}
# Waits up to $2 s until the fixture says the part $1 is done; its lines are kept as they are read. One that does not end is
# told, and the check finds it not ended, since bash does not stop inside a case that is called with a fallback.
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
    say "$1 did not end within $2 s"
    return 1
}
moved() { local name=$1; shift; move "$name" "$@"; finish "$name" 150; }

# --- The cases --------------------------------------------------------------------------------------------------------

simple_case() { local name=$1; shift; snap "$name-a"; moved "$name" "$@"; snap "$name-b"; }
# The first: a reading, and another app that moves a little after it, as something always does on a phone. The next reading then
# differs, which shows an app that Android has counted since the tunnel came up (check.py's Run.since).
case_inside() { reading inside-0; moved inside-mark; simple_case inside; }
case_left_out() { simple_case left-out; }
case_download_in() { simple_case download-in; }
case_dns_in() { simple_case dns-in; }
case_together() {
    snap together-a
    move together-in
    move together-out
    finish together-in 120
    finish together-out 120
    snap together-b
}
# The control: 2 MB of the inside app's that do go around the tunnel while it runs, between 8 MB inside.
case_around() {
    snap around-a
    moved around-1
    left_out "$IN" on
    moved around-gap
    left_out "$IN" off
    moved around-2
    snap around-b
}
# The same with the product's readings: one before each replacement of the tunnel, 16 s after the last query, and one once
# the new one is up, with the other app's few bytes in between.
case_replaced() {
    snap replaced-a
    moved replaced-1
    fresh_reading replaced-r1
    moved replaced-mark
    left_out "$IN" on
    reading replaced-r2
    moved replaced-gap
    fresh_reading replaced-r3
    left_out "$IN" off
    reading replaced-r4
    moved replaced-2
    snap replaced-b
}
# The control while Android fetches an app's update of 30 MB for another app inside, by its DownloadManager; the update is then
# installed, the same file, by the shell, as a store's would be by Android's installer.
case_update() {
    snap update-a
    left_out "$IN" on
    move update-down --es pace 1500000
    pause 3
    moved update-gap
    finish update-down 150
    install_apk "$FIXTURES-updated-2.apk" || return 1
    note "updated $(ad shell dumpsys package "$UPDATED" | tr -d '\r' | sed -n 's/^ *versionCode=\([0-9]*\) .*/\1/p' | head -1)"
    left_out "$IN" off
    moved update-2
    snap update-b
}
# Less than the 2 MB at which Android counts by itself, then readings by the reader alone: at once, some seconds later, and
# once its 15 seconds are over; the snapshot at the end is the truth.
case_late() {
    fresh_reading late-0
    move late-in
    move late-out
    finish late-in 60
    finish late-out 60
    reading late-1
    reading late-2
    fresh_reading late-3
    snap late-end
}
# The inside app goes on moving bytes, both ways, over TCP and UDP, through every reading: two snapshots, and between them
# readings as the product takes them.
case_moving() {
    move moving-tcp --es pace 2000000
    move moving-udp --es every 5000
    pause 4
    snap moving-a
    fresh_reading moving-1
    fresh_reading moving-2
    fresh_reading moving-3
    snap moving-b
    halt moving-tcp moving-udp
}
# The tunnel comes up over an app that is moving bytes: a reading at once, within Android's 15 seconds of another, and then
# as the product goes on reading.
case_start() {
    stop_tunnel
    move start-tcp --es pace 2000000
    move start-udp --es every 5000
    pause 3
    reading start-0
    start_tunnel
    # Advanced's screen covers the app, which Android would freeze there: the app is in front again.
    ad shell am start -n "$IN/$ACT" >/dev/null
    reading start-1
    fresh_reading start-2
    fresh_reading start-3
    snap start-b
    halt start-tcp start-udp
}
# The tunnel's end and start as the product would read them: a reading before the end (1) and one after the start (2),
# with 1 MB between that no tunnel carried. Slow, the start's reading comes 16 s after the last one; quick, at once.
restart_case() {
    local name=$1
    fresh_reading "$name-0"
    moved "$name-1"
    fresh_reading "$name-1"
    stop_tunnel
    moved "$name-gap"
    [ "$2" = quick ] || wait_fresh
    start_tunnel
    reading "$name-2"
    moved "$name-2"
    fresh_reading "$name-3"
    moved "$name-3"
    fresh_reading "$name-4"
    snap "$name-end"
}
case_restart_slow() { restart_case restart-slow slow; }
case_restart_quick() { restart_case restart-quick quick; }
# The inside app sends without pause, over TCP and UDP, while the tunnel is replaced six times: for a new list of the apps
# left out ($2 list: another app's place in it changes, never this one's), or with the list kept.
gap_case() {
    local name=$1 i
    snap "$name-a"
    move "$name-tcp" --es pace 4000000
    move "$name-udp"
    pause 2
    for i in 1 2 3; do
        if [ "$2" = list ]; then left_out "$APP_OUT" off; left_out "$APP_OUT" on; else set_up_again; set_up_again; fi
    done
    halt "$name-tcp" "$name-udp"
    snap "$name-b"
}
case_gap_list() { gap_case gap-list list; }
case_gap_kept() { gap_case gap-kept kept; }
# Datagrams as fast as an app can send them, for four seconds, beside another inside app's stream: more than the tunnel's
# queue holds, so that the kernel has counted bytes the tunnel never sees.
case_flood() {
    snap flood-a
    move flood-other --es pace 4000000
    pause 1
    moved flood
    halt flood-other
    snap flood-b
}
# The control beside a flood: one app inside floods, and meanwhile another, left out for that moment, goes around.
case_flood_around() {
    snap flood-around-a
    left_out "$IN" on
    move flood-around-flood
    pause 1
    moved flood-around-gap
    finish flood-around-flood 60
    left_out "$IN" off
    snap flood-around-b
}
default_is() { # whether the default network is of the type $1
    local id
    id=$(default_network)
    grep -qE "(^|;)$id $1[^ ;]* CONNECTED" <<<"$(networks)"
}
case_mobile() {
    WIFI_OFF=1
    ad shell svc wifi disable
    within 60 default_is MOBILE || { say "mobile data did not become the default network ($(networks))"; return 1; }
    pause 3
    snap mobile-a
    moved mobile-in
    moved mobile-out
    snap mobile-b
}
# The network beneath changes under a session that goes on: from mobile data to Wi-Fi, where the case before left it off.
case_switch() {
    if [ "$WIFI_OFF" = 0 ]; then WIFI_OFF=1; ad shell svc wifi disable; within 60 default_is MOBILE || return 1; fi
    snap switch-a
    move switch --es pace 500000
    pause 4
    ad shell svc wifi enable
    WIFI_OFF=0
    within 40 default_is WIFI || { wifi_again 40; within 40 default_is WIFI; } || say "Wi-Fi did not come back as the default ($(networks))"
    pause 6
    halt switch
    snap switch-b
}
# The tunnel's MTU at its smallest, 1,280, which the network part takes at its next start once a network's first hop was as narrow
# (ADR 0044): 40 MB each way, and another app's download beside them, in packets with more headers than Android counts for them.
mtu_kept() { grep -q '^mtu-narrowest 1280$' <<<"$(net)"; }
case_narrow() {
    takes 'first-hop-measure 1280' first-hop-measure 1280
    within 20 mtu_kept || { say "the network part did not keep the narrow first hop"; return 1; }
    stop_tunnel
    start_tunnel
    snap narrow-a
    move narrow-other --es pace 4000000
    moved narrow
    halt narrow-other
    snap narrow-b
}

ready=0
for name in ${CASES//,/ }; do
    fn=case_${name//-/_}
    declare -F "$fn" >/dev/null || die "no case $name in run.sh"
    if [ "$ready" = 0 ]; then
        allow_vpn "$ADVANCED" || die "Android did not take the VPN consent for $ADVANCED"
        # The profile off and the first start's screens seen, as a user who answered them has it.
        profile_off "$ADVANCED"
        # Android has told of the installs before the tunnel comes up over them (adb-ui.sh says why).
        install_told 60 2>>"$OUT/run.log"
    fi
    start_tunnel
    if [ "$ready" = 0 ]; then
        takes 'log-retention 30 set' log-retention 30
        left_out "$APP_OUT" on
        takes 'routes-whole asked' routes-whole
        within 20 routes_whole || die "the tunnel's routes were not made whole"
        ready=1
        say "the tunnel is up, $APP_OUT left out of it, its routes whole"
    fi
    say "case $name"
    "$fn" || { failed=1; say "the case $name failed"; note "failed $name"; }
done

ad logcat -d -v epoch >"$OUT/logcat.txt" 2>/dev/null || true
kill "$SERVER_PID" 2>/dev/null || true
SERVER_PID=""
rm -f "${OUT:?}/fixture-now.log"
note ended
[ "$failed" = 0 ] || say "a case failed (above)"
[ "$CHECK" = 1 ] || exit "$failed"
code=0
python3 -I "$HERE/check.py" "$OUT" || code=$?
[ "$code" != 0 ] || [ "$failed" = 0 ] || code=2
exit "$code"
