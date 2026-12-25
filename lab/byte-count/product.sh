#!/usr/bin/env bash
# What "Now" says went outside the tunnel (BH4, DESIGN §13.3), on one emulator: the apps the user left out, and each stretch without the
# tunnel. The network part asks Android by itself, as on a user's phone, and says it through its debug dump; lab/byte-count/product.py
# holds the cases and judges them against the lab's own server.
#
#   lab/byte-count/product.sh --serial SERIAL --out DIR [--port PORT] [--cases LIST] [--advanced APK] [--no-check]
#
#   --serial     the emulator (emulator-NNNN); every adb command names it
#   --out        where the run's files go (made; an existing run there is refused)
#   --port       the port of the lab's server (server.py), which the run starts and stops; 8798 by default
#   --cases      some of the cases, comma-separated (product.py --cases SDK lists them); by default all
#   --advanced   Advanced's debug APK; build/byte-count/advanced.apk by default (build.sh)
#   --no-check   leaves the check to a later `lab/byte-count/product.py DIR`
#
# It never makes Android count (`dumpsys netstats --poll`), which would prove the network part's readings for it. It installs Advanced's
# debug build and the byte fixtures, gives the VPN consent and usage access with adb, and leaves the fixture `out` out of the tunnel (ADR
# 0041). One version makes a work profile for its case, and removes it. No case has Android's "Block connections without VPN" on.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
command -v adb >/dev/null || PATH="$PATH:$SDK/platform-tools"
ADVANCED=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
NETWORK_SERVICE=$ADVANCED/org.visadahyu.datapavan.network.NetworkVpnService
IN=org.visadahyu.lab.bytefixture
APP_OUT=$IN.out
ACT=$IN.ByteFixture
FIXTURES="$ROOT/build/byte-fixture/byte-fixture"
# How long after Advanced's install a tunnel that starts has its routes whole at once (TunnelRoutes.TOLD_MS), and some seconds.
SETTLED=${BYTE_COUNT_SETTLED:-310}
# How long the network part may take to prove a beginning: two readings of its own, 16.5 s apart, and the two seconds before them. The
# made-up device's is shorter.
PROVEN=${BYTE_COUNT_PROVEN:-24}

SERIAL="" OUT="" PORT=8798 CASES="" CHECK=1
ADVANCED_APK="$ROOT/build/byte-count/advanced.apk"
usage() { sed -n '6,13p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2; exit 2; }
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
# shellcheck source=scripts/emulator-networks.sh
. "$ROOT/scripts/emulator-networks.sh"
# shellcheck source=lab/byte-count/lib.sh
. "$HERE/lib.sh"

[ "$(ad get-state 2>/dev/null)" = device ] || { echo "no device $SERIAL" >&2; exit 1; }
qemu=$(ad shell getprop ro.kernel.qemu | tr -d '\r')$(ad shell getprop ro.boot.qemu | tr -d '\r')
[[ $qemu == *1* ]] || { echo "$SERIAL is not an emulator: this runs on nothing else" >&2; exit 2; }
[ ! -e "$OUT/run.txt" ] || { echo "$OUT already holds a run" >&2; exit 2; }
mkdir -p "$OUT"
: >"$OUT/run.log"
RUN=p$(date -u +%Y%m%d%H%M%S)
SDK_INT=$(ad shell getprop ro.build.version.sdk | tr -d '\r')
[ -n "$CASES" ] || CASES=$(python3 -I "$HERE/product.py" --cases "$SDK_INT" | paste -sd, -)
if [ "${GITHUB_ACTIONS:-}" = true ]; then
    mark=${PIN_MARK:-${RUNNER_TEMP:-/tmp}/emulator-image-pinned}
    [ -s "$mark" ] || die "the AVD was not set on the pinned image (scripts/emulator-image.sh pin's lines above)"
    expected=$(EMULATOR_IMAGES="${EMULATOR_IMAGES:-$HERE/emulator-images.tsv}" "$ROOT/scripts/emulator-image.sh" fingerprint "$SDK_INT")
    fingerprint=$(ad shell getprop ro.build.fingerprint | tr -d '\r')
    [ "$fingerprint" = "$expected" ] || die "the emulator booted $fingerprint, not the pinned $expected"
fi

SERVER_PID="" TUNNEL=0 failed=0
cleanup() {
    [ -z "$SERVER_PID" ] || kill "$SERVER_PID" 2>/dev/null || true
    [ -s "$OUT/logcat.txt" ] || ad logcat -d -v epoch >"$OUT/logcat.txt" 2>/dev/null || true
}
trap cleanup EXIT
{
    echo "product 1"
    # Which code the run judges: the commit the workflow checked out, whose APKs these are, or the tree's here.
    echo "commit ${GITHUB_SHA:-$(git -C "$ROOT" rev-parse HEAD 2>/dev/null || echo unknown)}"
    echo "run $RUN"
    echo "sdk $SDK_INT"
    echo "release $(ad shell getprop ro.build.version.release | tr -d '\r')"
    echo "kernel $(ad shell uname -r | tr -d '\r')"
    echo "build $(ad shell getprop ro.build.fingerprint | tr -d '\r')"
    echo "cases $CASES"
} >"$OUT/run.txt"
say "what \"Now\" says went outside the tunnel: run $RUN, API $SDK_INT"

for apk in "$FIXTURES"-{in,out,reader,updated,updated-2}.apk "$ADVANCED_APK"; do
    [ -f "$apk" ] || die "no $apk (lab/byte-count/build.sh)"
done
python3 -I "$HERE/server.py" --port "$PORT" --log "$OUT/server.jsonl" >>"$OUT/run.log" 2>&1 &
SERVER_PID=$!
sleep 1
kill -0 "$SERVER_PID" 2>/dev/null || die "the lab's server did not start on port $PORT"

ad logcat -G 16M >/dev/null 2>&1 || true
ad logcat -c >/dev/null 2>&1 || true
ad shell svc power stayon true
ad shell input keyevent KEYCODE_WAKEUP
ad shell wm dismiss-keyguard >/dev/null 2>&1 || true
wait_up 60 wifi || wifi_again 60
up WIFI || die "the emulator has no Wi-Fi ($(networks); $(wifi_state))"
for apk in "$FIXTURES"-{in,out,reader,updated}.apk "$ADVANCED_APK"; do
    install_apk "$apk" || die "$apk did not install"
    note "sha256 $(basename "$apk") $(sha256sum "$apk" | cut -d' ' -f1)"
done
INSTALLED=$SECONDS
grep -q 'DEBUGGABLE' <<<"$(ad shell dumpsys package "$ADVANCED" | tr -d '\r' | grep -m1 'pkgFlags=' || true)" ||
    die "$ADVANCED is not installed as a debug build"
UID_ADVANCED=$(uid_of "$ADVANCED")
for who in "in $IN" "out $APP_OUT" "reader $IN.reader" "updated $IN.updated" "advanced $ADVANCED"; do
    uid=$(uid_of "${who#* }")
    [ -n "$uid" ] || die "${who#* } is not installed"
    note "uid ${who%% *} $uid"
done
access() { ad shell appops set "$ADVANCED" GET_USAGE_STATS "$1"; }
access allow

declare -A MOVES=()
while read -r name asked; do MOVES[$name]=$asked; done < <(python3 -I "$HERE/product.py" --moves)
[ "${#MOVES[@]}" -gt 0 ] || die "product.py names nothing to move"

# --- What the network part says ---------------------------------------------------------------------------------------

# The time since the device started, in ms, as the network part's answers have it.
since_boot() { ad shell cat /proc/uptime | awk '{ printf "%d\n", $1 * 1000 }'; }
mark() { note "mark $1 $(since_boot)"; }
# What "Now" says, as the file $1; each ask is a look at the screen, so that the network part goes on reading.
ask() { net outside >"$OUT/said-$1.txt"; }
# Whether it says what $2 (an awk program over its lines) finds, asked each second for up to $1 s; its answer is in said-now.txt.
says() {
    local deadline=$((SECONDS + $1))
    while :; do
        ask now
        if awk "$2" "$OUT/said-now.txt"; then return 0; fi
        [ "$SECONDS" -lt "$deadline" ] || return 1
        sleep 1
    done
}
# The answer as the file $1, once the count of the app $2 is proven up to now: asked as a "Now" that comes back to the screen after more
# than five seconds, which has its end proven at once, by two readings some 17 s apart (Looks.kt). One that stays is read once a
# minute, and would take two of them. A few bytes go through the tunnel meanwhile, of a fixture that no case measures: where no app
# moves anything Android's count does not grow, and nothing is proven (the first run on Android, 51775408566, waited in vain once the
# emulator had come to rest).
TICKS=0
counted() {
    local at code=0
    TICKS=$((TICKS + 1))
    MOVES[tick-$TICKS]=${MOVES[tick]}
    move "tick-$TICKS" --es pace 20000
    pause 6
    at=$(since_boot)
    says 90 "\$1 == \"outside-app\" && \$2 == \"$2\" && \$6 != \"-\" && \$6 >= $at { found = 1 } END { exit !found }" || code=1
    if [ "$code" = 0 ]; then
        mv "$OUT/said-now.txt" "$OUT/said-$1.txt"
    else
        say "$1: the count of $2 was not proven within 90 s: $(grep -F "outside-app $2 " "$OUT/said-now.txt" || echo "no line"), asked at $at"
    fi
    halt "tick-$TICKS"
    return "$code"
}
# The answer as the file $1, once the latest stretch without the tunnel is settled.
settled() {
    says 60 '$1 == "outside-stretch" && !seen++ { found = !($4 == "moved" && $5 == "-") } END { exit !found }' ||
        say "$1: the amount of the latest stretch was not settled within 60 s"
    mv "$OUT/said-now.txt" "$OUT/said-$1.txt"
}
# What Android last counted of every app, as the shell sees it, without having it count.
shell_counts() { ad shell 'dumpsys netstats --uid && echo end-of-dump' | tr -d '\r' >"$OUT/netstats-$1.txt"; }
front() { ad shell am start -n "$1/$ACT" >/dev/null; }

# --- The cases --------------------------------------------------------------------------------------------------------

case_left_out() {
    counted left-out-a "$APP_OUT" || return 1
    moved left-out
    counted left-out-b "$APP_OUT"
}
case_moving() {
    move moving-down --es pace 1500000
    move moving-up --es pace 500000
    pause 3
    left_out "$IN" on
    front "$IN"
    pause "$PROVEN"
    pause 20
    halt moving-down moving-up
    counted moving-b "$IN" || { left_out "$IN" off; return 1; }
    left_out "$IN" off
}
# Which way the download went is Android's to say: its count of the app on the VPN's network, before and after, as it stands.
case_download() {
    counted download-a "$APP_OUT" || return 1
    shell_counts download-a
    moved download
    counted download-b "$APP_OUT" || return 1
    shell_counts download-b
}
# The tunnel off for some $2 s, by the user's tap, with what the function $3 does meanwhile, and on again, with what $4 does at once after.
stop_case() {
    local name=$1 begun
    # Before the mark: the first stop of a run waits for minutes, which are none of the time without the tunnel.
    routes_told
    shell_counts "$name-a"
    mark "$name-off"
    begun=$SECONDS
    stop_tunnel
    "${3:-:}"
    while [ $((SECONDS - begun)) -lt "$2" ]; do sleep 1; done
    start_tunnel
    mark "$name-on"
    "${4:-:}"
    settled "$name-b"
    shell_counts "$name-b"
}
# Longer where the beginning is to be proven first: what then moves is all of it after.
MINUTE=${BYTE_COUNT_MINUTE:-60}
off_out_in() { front "$APP_OUT"; pause "$PROVEN"; moved off-out-in; }
case_off_out() {
    move off-out-stream --es pace 1000000
    pause 3
    stop_case off-out "$((MINUTE * 2 / 3))" off_out_in "front $APP_OUT"
    halt off-out-stream
}
in_front() { front "$IN"; }
case_off_minute() {
    move off-minute-down --es pace 1000000
    move off-minute-up --es pace 500000
    pause 3
    stop_case off-minute "$MINUTE" in_front in_front
    halt off-minute-down off-minute-up
}
case_off_short() {
    move off-short --es pace 1000000
    pause 3
    stop_case off-short 5 in_front in_front
    halt off-short
}
# Nothing of the lab's moves in the stretch; as soon as the tunnel is back, Android's download provider fetches 20 MB for an app.
off_download_after() { move off-download --es pace 2000000; }
case_off_download() { stop_case off-download "$((MINUTE * 2 / 3))" : off_download_after; finish off-download 60; }
# The same with an app that floods the tunnel, beside another's upload.
off_flood_after() { move off-flood-other --es pace 4000000; move off-flood; }
case_off_flood() { stop_case off-flood "$((MINUTE * 2 / 3))" : off_flood_after; halt off-flood-other; finish off-flood 60; }
# From the tile, with no screen of Advanced's: Android may freeze its process some seconds later.
off_tile_in() { ad shell input keyevent KEYCODE_HOME; pause "$PROVEN"; moved off-tile; }
case_off_tile() { stop_case off-tile "$MINUTE" off_tile_in; }

network_pid() { ad shell pidof "$ADVANCED:network" | tr -d '\r'; }
another_process() { local pid; pid=$(network_pid); [ -n "$pid" ] && [ "$pid" != "$1" ] && tunnel_up; }
case_killed() {
    local pid
    move killed --es pace 1000000
    pause 3
    pid=$(network_pid)
    mark killed-off
    kill_app_process "$ADVANCED" "$pid" || { say "the network part's process could not be killed"; return 1; }
    within 60 another_process "$pid" || { say "the tunnel did not come back by itself"; return 1; }
    mark killed-on
    front "$IN"
    halt killed
    settled killed-b
}
case_access() {
    counted access-a "$APP_OUT" || return 1
    access ignore
    says 90 '$1 == "outside-access" && $2 == "false" { found = 1 } END { exit !found }' || say "the network part did not see that usage access is gone"
    mv "$OUT/said-now.txt" "$OUT/said-access-without.txt"
    mark access-back
    access allow
    says 90 '$1 == "outside-access" && $2 == "true" { found = 1 } END { exit !found }' || { say "the network part did not see usage access again"; return 1; }
    pause "$PROVEN"
    moved access
    counted access-back "$APP_OUT"
}
# ADR 0047's switch on while the tunnel runs, then the screen off and on.
case_profile() {
    local code=0
    moved profile-before
    counted profile-a "$APP_OUT" || return 1
    profile_while_running "$ADVANCED" on || { say "the switch was not applied"; return 1; }
    ad shell input keyevent KEYCODE_SLEEP
    pause 5
    mark profile-on
    ad shell input keyevent KEYCODE_WAKEUP
    ad shell wm dismiss-keyguard >/dev/null 2>&1 || true
    pause "$PROVEN"
    front "$APP_OUT"
    moved profile-after || code=1
    counted profile-b "$APP_OUT" || code=1
    profile_while_running "$ADVANCED" off || code=1
    return $code
}
# Every app held, as after a start that the user did not make before onboarding is done (HeldStart.kt): onboarding's file goes and the network
# part's process dies, so that the tunnel comes back by itself (scripts/verify-held-start.sh, 2c). It then leaves nobody out, whatever
# the user's list says. The next case has onboarding done again, and a tunnel of the user's own start.
held() { grep -q '^routes-held true$' <<<"$(net)"; }
case_held() {
    local pid code=0
    counted held-a "$APP_OUT" || return 1
    ad shell run-as "$ADVANCED" rm no_backup/setup || { say "onboarding's file did not go"; return 1; }
    pid=$(network_pid)
    kill_app_process "$ADVANCED" "$pid" || { say "the network part's process could not be killed"; code=1; }
    if [ "$code" = 0 ] && within 60 another_process "$pid" && within 30 held; then
        mark held-on
        # As long as a line's first amount would take.
        ! says "$PROVEN" '$1 == "outside-app" { found = 1 } END { exit !found }' || say "an app is said to be outside while every app is held"
        mv "$OUT/said-now.txt" "$OUT/said-held-b.txt"
    else
        say "the tunnel did not come back holding every app"
        code=1
    fi
    setup_done "$ADVANCED"
    TUNNEL=0
    return $code
}
# The same fixtures in a work profile of the phone's user, which the tunnel does not have (Android gives a profile a VPN of its own):
# 2 MB of the one that is left out here, while the tunnel runs, and 2 MB of the other in a stretch without it.
work_profile_in() { pause "$PROVEN"; moved work-profile-in --user "$PROFILE"; }
case_work_profile() {
    local app code=0
    PROFILE=$(ad shell pm create-user --profileOf 0 --managed byte-lab | tr -d '\r' | sed -n 's/.*created user id \([0-9]*\).*/\1/p')
    [ -n "$PROFILE" ] || { say "Android made no work profile"; return 1; }
    ad shell am start-user -w "$PROFILE" >/dev/null || code=1
    for app in "$IN" "$APP_OUT"; do ad shell cmd package install-existing --user "$PROFILE" "$app" >/dev/null || code=1; done
    pause 5
    counted work-profile-one "$APP_OUT" || code=1
    moved work-profile-out --user "$PROFILE" || code=1
    counted work-profile-two "$APP_OUT" || code=1
    stop_case work-profile "$((MINUTE * 2 / 3))" work_profile_in in_front || code=1
    ad shell pm remove-user "$PROFILE" >/dev/null || true
    return $code
}
# Installed anew while the tunnel runs, the app has another UID, which is inside; its name is still on the user's list.
case_reinstalled() {
    ad uninstall "$APP_OUT" >/dev/null
    install_apk "$FIXTURES-out.apk" || return 1
    pause 3
    moved reinstalled
    says 90 "\$1 == \"outside-app\" && \$2 == \"$APP_OUT\" { found = 1 } END { exit found }" || say "the app installed anew is still said to be outside"
    mv "$OUT/said-now.txt" "$OUT/said-reinstalled-b.txt"
}

allow_vpn "$ADVANCED" || die "Android did not take the VPN consent for $ADVANCED"
profile_off "$ADVANCED"
install_told 60 2>>"$OUT/run.log"
start_tunnel
left_out "$APP_OUT" on
takes 'routes-whole asked' routes-whole
within 20 routes_whole || die "the tunnel's routes were not made whole"
say "the tunnel is up, $APP_OUT left out of it, its routes whole"
for name in ${CASES//,/ }; do
    fn=case_${name//-/_}
    declare -F "$fn" >/dev/null || die "no case $name in product.sh"
    say "case $name"
    start_tunnel
    "$fn" || { failed=1; say "the case $name failed"; note "failed $name"; }
done

ad logcat -d -v epoch >"$OUT/logcat.txt" 2>/dev/null || true
kill "$SERVER_PID" 2>/dev/null || true
SERVER_PID=""
rm -f "${OUT:?}/fixture-now.log" "${OUT:?}/said-now.txt"
note ended
[ "$CHECK" = 1 ] || exit "$failed"
code=0
python3 -I "$HERE/product.py" "$OUT" || code=$?
[ "$code" != 0 ] || [ "$failed" = 0 ] || code=2
exit "$code"
