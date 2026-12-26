#!/usr/bin/env bash
# BH7's lab of apps that keep a connection of their own (DESIGN §13.3, BH7): runs a night of forced Doze, an hour long, or the
# visits, one app coming back to the screen, on one device and checks it (lab/own-connection/check.py);
# docs/spikes/2026-12-bh7-own-connection.md says how, where, and what came out.
#
#   lab/own-connection/run.sh --serial SERIAL --out DIR [--plan night|visits] [--seed N] [--port PORT] [--advanced APK] [--basic APK] [--no-check]
#                             [--phone --bind ADDRESS --installed --package PKG]
#
#   --serial     the device: an emulator (emulator-NNNN), or with --phone the lab's phone; every adb command names it
#   --out        where the run's files go (made; an existing run there is refused)
#   --plan       the night by default (check.py --phases)
#   --seed       what the apps' schedules are drawn from (check.py --roles); drawn anew by default, said and kept either way
#   --port       the port of the lab's server (lab/own-connection/server.py), which the run starts and stops; 8805 by default
#   --advanced   Advanced's debug APK with the engine's trace; build/own-connection/advanced.apk by default (build.sh)
#   --basic      Basic's debug APK, whose page of an app the visits read; build/own-connection/basic.apk by default (build.sh)
#   --no-check   leaves the check to a later `lab/own-connection/check.py DIR`
#   --phone      the device is the lab's phone, not an emulator, and then:
#     --bind       this computer's address on the phone's network, where the server listens
#     --installed  the fixtures and Advanced's lab build are installed already, by the maintainer from their terminal (the
#                  lane guard reads each install's path): the run checks that they are there and installs nothing
#     --package    the lab's build beside the released Advanced: org.visadahyu.datapavan.advanced.lab
#
# It installs Advanced's debug build and one fixture for each role of `check.py --roles`, exempts some of them from battery
# optimisation, starts the tunnel, and once its routes are whole (some minutes after an install the tunnel is set up again for
# them, which can cut a connection) the connection log and the engine's trace, opens each app once and leaves it, and then goes
# through the phases of `check.py --phases`: in the night the screen off, light Doze, its window, deep Doze, its window, deep Doze
# again, and the device awake; in the visits the screen on throughout. In each it reads Doze's state and each process's every 30 s,
# and in the night wakes the app built for push once, as a push would. Until the last phase is over it asks nothing of Advanced:
# `dumpsys activity service` lifts Android's freezer for every app while it runs (run 51005703202), so the engine's lab build writes
# down by itself what its rule states. After it the run drains the trace, takes those statements, exports the log, and asks the reader
# what an app can tell without the network. After the visits, on an emulator, it reads the screen (pages.py): "Now" of six of the apps,
# a page of the audit in both editions, and "Now" again under "Keep nothing on this phone", as the screen came on and twelve minutes
# later. On the lab's phone it keeps the counts of the project's own apps alone, checks the call state before it drives the screen,
# stops if a call is up or a VPN is on, and gives Doze, the battery's state and the exemptions back at its end.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
command -v adb >/dev/null || PATH="$PATH:$SDK/platform-tools"
ADVANCED=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
LAB=org.visadahyu.lab.connfixture
ACT=$LAB.ConnFixture
CMD=$LAB.ConnCommand
READER=$LAB.ConnReader

SERIAL="" OUT="" PORT=8805 CHECK=1 PHONE=0 BIND=127.0.0.1 INSTALLED=0 PLAN=night SEED=$((RANDOM * 32768 + RANDOM))
ADVANCED_APK="$ROOT/build/own-connection/advanced.apk" BASIC_APK="$ROOT/build/own-connection/basic.apk"
usage() { sed -n '6,23p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2; exit 2; }
while [ $# -gt 0 ]; do
    case $1 in
        --serial) SERIAL=$2; shift 2 ;;
        --out) OUT=$2; shift 2 ;;
        --plan) PLAN=$2; shift 2 ;;
        --seed) SEED=$2; shift 2 ;;
        --port) PORT=$2; shift 2 ;;
        --advanced) ADVANCED_APK=$2; shift 2 ;;
        --basic) BASIC_APK=$2; shift 2 ;;
        --no-check) CHECK=0; shift ;;
        --phone) PHONE=1; shift ;;
        --bind) BIND=$2; shift 2 ;;
        --installed) INSTALLED=1; shift ;;
        --package) ADVANCED=$2; shift 2 ;;
        *) usage ;;
    esac
done
[ -n "$SERIAL" ] && [ -n "$OUT" ] && [[ $PLAN =~ ^(night|visits)$ && $SEED =~ ^[0-9]+$ ]] || usage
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
    KIND=emulator SERVER=10.0.2.2:$PORT FIXTURE=connection-fixture
else
    [ "$PHONE" = 1 ] || { echo "$SERIAL is not an emulator: this runs on a phone only with --phone, the lab's phone" >&2; exit 2; }
    [ "$INSTALLED" = 1 ] && [ "$BIND" != 127.0.0.1 ] && [[ $ADVANCED == *.lab ]] ||
        { echo "on the lab's phone: --installed --bind ADDRESS --package $ADVANCED.lab" >&2; exit 2; }
    KIND=phone SERVER=$BIND:$PORT FIXTURE=connection-fixture-lab-phone
fi
PEM="$ROOT/build/$FIXTURE/server.pem"
[ -s "$PEM" ] || { echo "no $PEM: build the fixtures first (lab/own-connection/fixture/build.sh)" >&2; exit 2; }
[ ! -e "$OUT/run.txt" ] || { echo "$OUT already holds a run" >&2; exit 2; }
mkdir -p "$OUT"
: >"$OUT/run.log"
: >"$OUT/phases.tsv"
: >"$OUT/states.tsv"
: >"$OUT/fixture-all.log"
RUN=k$(date -u +%Y%m%d%H%M%S)
SDK_INT=$(ad shell getprop ro.build.version.sdk | tr -d '\r')
mapfile -t ROLES < <(python3 -I "$HERE/check.py" --roles "$PLAN" "$SEED")
mapfile -t PHASES < <(python3 -I "$HERE/check.py" --phases "$PLAN")
[ "${#ROLES[@]}" -gt 0 ] && [ "${#PHASES[@]}" -gt 0 ] || die "check.py gave no roles or no phases"

# On CI, the image is the one pinned for its version (lab/own-connection/emulator-images.tsv; scripts/emulator-image.sh pin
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
role_names() { printf '%s\n' "${ROLES[@]}" | cut -d' ' -f1; }

SERVER_PID="" TUNNEL=0 DOZE=0
# Doze and the battery as they were before the night, tried again where the device did not answer, and said loudly where it
# never did: a phone left so is in Doze, and believes it is off its charger, until it restarts.
give_back() {
    [ "$DOZE" = 1 ] || return 0
    local try
    for try in 1 2 3 4 5 6; do
        if ad shell dumpsys deviceidle unforce >/dev/null 2>&1 && ad shell dumpsys deviceidle enable all >/dev/null 2>&1 &&
            ad shell dumpsys battery reset >/dev/null 2>&1 && [ "$(ad shell dumpsys deviceidle get force 2>/dev/null | tr -d '\r')" = false ]; then
            DOZE=0
            return 0
        fi
        sleep 10
    done
    echo "!! DOZE IS STILL FORCED on $SERIAL, and its battery still unplugged by the run. Give them back by hand: adb -s $SERIAL shell" \
        "'dumpsys deviceidle unforce; dumpsys deviceidle enable all; dumpsys battery reset'" | tee -a "$OUT/run.log" >&2
    return 1
}
cleanup() {
    [ -z "$SERVER_PID" ] || kill "$SERVER_PID" 2>/dev/null || true
    give_back || true
    if [ "$KIND" = emulator ]; then
        [ -s "$OUT/logcat.txt" ] || ad logcat -d -v epoch >"$OUT/logcat.txt" 2>/dev/null || true
        return
    fi
    for role in $(role_names); do
        ad shell cmd deviceidle whitelist "-$LAB.$role" >/dev/null 2>&1 || true
        ad shell am force-stop "$LAB.$role" >/dev/null 2>&1 || true
    done
    # Every app's connections are in the trace's own files: none stays on the phone.
    ad shell run-as "$ADVANCED" sh -c "'rm -f no_backup/lab/trace-*.bin no_backup/lab/log-*.jsonl'" >/dev/null 2>&1 || true
    end_tunnel
}
trap cleanup EXIT

{
    echo "run $RUN"
    echo "kind $KIND"
    echo "plan $PLAN"
    echo "seed $SEED"
    echo "sdk $SDK_INT"
    echo "release $(ad shell getprop ro.build.version.release | tr -d '\r')"
    echo "model $(ad shell getprop ro.product.model | tr -d '\r' | tr ' ' _)"
    if [ "$KIND" = emulator ]; then
        echo "build $(ad shell getprop ro.build.fingerprint | tr -d '\r')"
    else
        # The firmware's build: the same on every phone of the model, never a device's own identifier.
        echo "build $(ad shell getprop ro.build.display.id | tr -d '\r' | tr ' ' _)"
    fi
} >"$OUT/run.txt"
say "BH7's own connection lab: the $PLAN, run $RUN, seed $SEED, $KIND, API $SDK_INT"
printf '%s\n' "${ROLES[@]}" >"$OUT/roles.txt"

python3 -I "$HERE/server.py" --port "$PORT" --bind "$BIND" --pem "$PEM" --log "$OUT/server.jsonl" --seed "$SEED" >>"$OUT/run.log" 2>&1 &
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
    wait_up 60 || mobile_again || say "no mobile data ($(networks))"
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
    [ -f "$ADVANCED_APK" ] || die "no Advanced debug build at $ADVANCED_APK (lab/own-connection/build.sh)"
    for apk in $(role_names | sed "s|.*|$ROOT/build/$FIXTURE/$FIXTURE-&.apk|") "$ROOT/build/$FIXTURE/$FIXTURE"-{pushes,reader}.apk "$ADVANCED_APK"; do
        install_apk "$apk" || die "$apk did not install"
        echo "sha256 $(basename "$apk") $(sha256sum "$apk" | cut -d' ' -f1)" >>"$OUT/run.txt"
    done
    if [ "$PLAN" = visits ]; then
        [ -f "$BASIC_APK" ] || die "no Basic debug build at $BASIC_APK (lab/own-connection/build.sh)"
        install_apk "$BASIC_APK" || die "$BASIC_APK did not install"
    fi
fi
grep -q 'DEBUGGABLE' <<<"$(ad shell dumpsys package "$ADVANCED" | tr -d '\r' | grep -m1 'pkgFlags=' || true)" ||
    die "$ADVANCED is not installed as a debug build"
OWN_UIDS=""
for role in $(role_names) pushes reader; do
    uid=$(uid_of "$LAB.$role")
    [ -n "$uid" ] || die "the fixture $role is not installed"
    echo "uid $role $uid" >>"$OUT/run.txt"
    OWN_UIDS=$OWN_UIDS${OWN_UIDS:+/}$uid
done
UID_ADVANCED=$(uid_of "$ADVANCED")
echo "uid advanced $UID_ADVANCED" >>"$OUT/run.txt"
if [ "$KIND" = emulator ]; then
    uid=$(uid_of com.google.android.gms)
    [ -z "$uid" ] || echo "uid gms $uid" >>"$OUT/run.txt"
fi

FROM=$(($(device_s) - 60))000
ad shell appops set "$LAB.reader" GET_USAGE_STATS allow
# What the reader tells, kept under the name $1: on an emulator of every app, on a phone of the lab's own alone.
facts() {
    local file="$OUT/facts-$1.txt" args=()
    [ "$KIND" = phone ] || args+=(--ez all true)
    ad shell am broadcast --include-stopped-packages --receiver-foreground -n "$LAB.reader/$READER" --el from "$FROM" "${args[@]}" |
        tr -d '\r' >"$file"
    grep -q '^done' "$file" || die "the reader gave no whole answer ($1): $(tail -c 300 "$file")"
}
facts before
for line in "${ROLES[@]}"; do
    read -r role _ exempt notify _ <<<"$line"
    [ "$exempt" != exempt ] || grep -q "^Added: $LAB.$role" <<<"$(ad shell cmd deviceidle whitelist "+$LAB.$role" | tr -d '\r')" ||
        die "Android did not take $role on its list of apps exempt from battery optimisation"
    [ "$notify" != notify ] || [ "$SDK_INT" -lt 33 ] || ad shell pm grant "$LAB.$role" android.permission.POST_NOTIFICATIONS
done
facts after

# --- The tunnel, the log and the trace --------------------------------------------------------------------------------

vpns() { ad shell dumpsys connectivity | tr -d '\r' | grep -E 'ni\{(VPN |\[type: VPN)' || true; }
tunnel_up() { vpn_owned_by "$UID_ADVANCED" "$(vpns)"; }
tunnel_down() { ! tunnel_up; }
stop_tunnel() {
    timeout -k 5 60 adb -s "$SERIAL" shell am start -W -n "$ADVANCED/$NETWORK_SCREEN" --ez stop true </dev/null >/dev/null || true
    within 30 tunnel_down || return 1
    TUNNEL=0
}
# The tunnel stopped through the lab build's screen, never during a call: the maintainer then stops it there.
end_tunnel() {
    [ "$TUNNEL" = 1 ] || return 0
    if ! (idle) >/dev/null 2>&1; then
        say "a call is up, or could not be ruled out: stop the lab build's tunnel in its screen after it"
    elif ! stop_tunnel; then
        say "the lab build's tunnel did not stop: stop it in its screen"
    fi
}
net() { ad shell dumpsys activity service "$NETWORK_SERVICE" "$@" | tr -d '\r' | sed 's/^ *//'; }
idle
if [ "$KIND" = phone ]; then
    [ -z "$(vpns)" ] || die "a VPN is on: switch it off for the night, then run again (the run changes no VPN setting)"
fi
allow_vpn "$ADVANCED" || die "Android did not take the VPN consent for $ADVANCED"
# The profile off and the first start's screens seen, as a user who answered them has it.
profile_off "$ADVANCED"
[[ $ADVANCED != *.lab ]] || setup_done "$ADVANCED"
# The app's state beside each record comes from Android's usage events (ADR 0046).
ad shell appops set "$ADVANCED" GET_USAGE_STATS allow
timeout -k 5 60 adb -s "$SERIAL" shell am start -W -n "$ADVANCED/$NETWORK_SCREEN" --ez start true </dev/null >/dev/null || true
TUNNEL=1
within 30 tunnel_up || die "the network part's tunnel did not come up"
# Some minutes after an install the tunnel is set up again, its routes in halves until then made whole, at a moment in which no app
# sends, or ten minutes later at the most; a connection in which an app sends just then is cut (TunnelRoutes.kt). The run begins after
# that. On an emulator it is asked for once Android has told of the install.
routes() { net | sed -n 's/^routes \([a-z]*\)$/\1/p'; }
routes_whole() { [ "$(routes)" = whole ]; }
setups() { net | awk '/^setups kept [0-9]+ anew [0-9]+$/ { print $3 + $5 }'; }
if ! routes_whole; then
    if [ "$KIND" = emulator ]; then
        install_told 60 2>>"$OUT/run.log"
        grep -q '^routes-whole asked$' <<<"$(net routes-whole)" || die "the network part was not asked for whole routes"
        within 30 routes_whole || die "the tunnel's routes were not made whole"
    else
        within 1020 routes_whole || die "the tunnel's routes were not made whole within seventeen minutes"
    fi
fi
within 30 tunnel_up || die "the network part's tunnel did not come back with whole routes"
sleep 5
echo "routes $(routes)" >>"$OUT/run.txt"
echo "setups-before $(setups)" >>"$OUT/run.txt"
grep -q '^log-retention 30 set$' <<<"$(net log-retention 30)" || die "the connection log's retention could not be set"
grep -q '^lab-trace started ' <<<"$(net lab-trace start 1048576)" || die "the engine has no trace: build Advanced by lab/own-connection/build.sh"
say "the tunnel, the connection log and the engine's trace are on"

# A file of Advanced's lab folder, taken from the device and removed there: $1 its name, $2 what filters it on a phone.
pull() {
    if [ "$KIND" = emulator ]; then
        timeout -k 5 180 adb -s "$SERIAL" exec-out run-as "$ADVANCED" cat "no_backup/lab/$1" </dev/null
    else
        timeout -k 5 180 adb -s "$SERIAL" exec-out run-as "$ADVANCED" cat "no_backup/lab/$1" </dev/null | python3 -I "$HERE/check.py" "$2" "$OWN_UIDS"
    fi
    ad shell run-as "$ADVANCED" rm -f "no_backup/lab/$1" >/dev/null
}
DRAINS=0
drained() { grep -q "^lab-trace drained $1 " <<<"$(net lab-trace poll "$1")"; }
drain() {
    local answer n
    answer=$(net lab-trace drain | grep '^lab-trace' || true)
    n=$(sed -n 's/^lab-trace drain-started \([0-9]*\) .*/\1/p' <<<"$answer")
    [ -n "$n" ] || die "the engine's trace did not drain: ${answer:-no answer}"
    within 60 drained "$n" || die "the engine's trace was not written ($answer)"
    DRAINS=$((DRAINS + 1))
    pull "trace-$n.bin" --own-trace >"$OUT/trace-$DRAINS.bin"
    echo "drain $DRAINS $1 $answer" >>"$OUT/run.txt"
}
exported() { grep -qE "^log-json $1 [0-9]+$" <<<"$(net log-json-poll "$1")"; }
# The log's records since $1, in milliseconds of the device's clock, to the file $2.
export_log() {
    local answer n
    answer=$(net log-json "$1" "$(($(device_s) + 60))000" | grep '^log-json' || true)
    n=$(sed -n 's/^log-json-started \([0-9]*\)$/\1/p' <<<"$answer")
    [ -n "$n" ] || die "the connection log was not exported: ${answer:-no answer}"
    within 180 exported "$n" || die "the connection log's export did not end"
    pull "log-$n.jsonl" --own-log >"$OUT/$2"
}

# --- The apps, each opened once and left ------------------------------------------------------------------------------

keep_lines() { ad logcat -d -v epoch -s ConnFixture:I 2>/dev/null | grep " run=$RUN " >>"$OUT/fixture-all.log" || true; }
opened() { grep -q " run=$RUN role=$1 .*kind=open" <<<"$(ad logcat -d -v epoch -s ConnFixture:I 2>/dev/null || true)"; }
for line in "${ROLES[@]}"; do
    read -r role hold _ _ asked <<<"$line"
    idle
    if [[ " $asked " == *" do=fetch "* ]]; then
        # Built for push: opened as a user would, it does nothing until it is woken.
        ad shell am start -n "$LAB.$role/$ACT" >/dev/null
        continue
    fi
    extras=()
    for pair in $asked; do extras+=(--es "${pair%%=*}" "${pair#*=}"); done
    ad shell am start -n "$LAB.$role/$ACT" --es run "$RUN" --es role "$role" --es hold "$hold" --es server "$SERVER" "${extras[@]}" >/dev/null
    within 40 opened "$role" || die "the app $role opened no connection within 40 s"
done
idle
ad shell input keyevent KEYCODE_HOME
echo "background $(device_s)000" >>"$OUT/run.txt"
say "every app has its connection and is off the screen"

# --- The phases -------------------------------------------------------------------------------------------------------

# A line of states.tsv: the device's time, light and deep Doze, the screen and the charger, and each of the lab's processes.
sample() {
    ad shell 'date +%s; dumpsys deviceidle get light; dumpsys deviceidle get deep; dumpsys deviceidle get screen; dumpsys deviceidle get charging; dumpsys activity processes' |
        tr -d '\r' | python3 -I "$HERE/check.py" --sample >>"$OUT/states.tsv" || echo "== a sample could not be read" >>"$OUT/run.log"
}
doze_is() { [ "$(ad shell dumpsys deviceidle get "$1" | tr -d '\r')" = "$2" ]; }
# Forces Doze of the kind $1 (light or deep); Android may refuse it a moment for a sensor or an alarm.
force() {
    local try answer
    for try in 1 2 3 4 5 6; do
        answer=$(ad shell dumpsys deviceidle force-idle "$1" | tr -d '\r' | paste -sd' ' -)
        ! doze_is "$1" IDLE || return 0
        echo "== forcing $1 Doze, try $try: $answer" >>"$OUT/run.log"
        sleep 5
    done
    say "$1 Doze could not be forced: $answer"
}
# Opens a window of the Doze $1. On Android 15 a step from deep Doze once came back in Doze (run 51005703202).
step() {
    local try
    for try in 1 2 3; do
        say "stepped: $(ad shell dumpsys deviceidle step "$1" | tr -d '\r' | paste -sd' ' -)"
        ! doze_is "$1" IDLE_MAINTENANCE || return 0
        sleep 2
    done
    say "no window of $1 Doze opened"
}
enter() {
    case $1 in
        screen-off)
            DOZE=1
            ad shell dumpsys battery unplug >/dev/null
            ad shell dumpsys deviceidle disable all >/dev/null
            [ "$KIND" = phone ] || ad shell svc power stayon false
            idle
            ad shell input keyevent KEYCODE_SLEEP
            ;;
        light)
            ad shell dumpsys deviceidle enable all >/dev/null
            force light
            ;;
        light-window) step light ;;
        deep | deep-again) force deep ;;
        deep-window) step deep ;;
        awake)
            give_back || die "the device was not given back after the night"
            [ "$KIND" = phone ] || ad shell svc power stayon true
            idle
            ad shell input keyevent KEYCODE_WAKEUP
            [ "$KIND" = phone ] || ad shell wm dismiss-keyguard >/dev/null 2>&1 || true
            ;;
        away) ;;
        away-2 | away-3)
            idle
            ad shell input keyevent KEYCODE_HOME
            ;;
        visit | moment)
            idle
            ad shell am start -n "$LAB.returns/$ACT" >/dev/null
            ;;
        *) die "no phase $1 in run.sh" ;;
    esac
}
# The app built for push, woken as Google's service wakes one: it may use the network for some seconds, Doze or not.
wake_push() {
    ad shell cmd deviceidle tempwhitelist -d 15000 "$LAB.push" >/dev/null || true
    ad shell am broadcast --include-stopped-packages --receiver-foreground -n "$LAB.push/$CMD" --es cmd fetch --es run "$RUN" --es role push \
        --es server "$SERVER" --es size 2000 >/dev/null
}
samples=0
for line in "${PHASES[@]}"; do
    read -r phase seconds wake <<<"$line"
    enter "$phase"
    begun=$(device_s)
    say "phase $phase, $seconds s"
    spent=0
    while [ "$spent" -lt "$seconds" ]; do
        sample
        samples=$((samples + 1))
        [ $((samples % 5)) != 0 ] || keep_lines
        part=$((seconds - spent < 30 ? seconds - spent : 30))
        if [ "$wake" -gt "$spent" ] && [ "$wake" -le $((spent + part)) ]; then wake_push; fi
        # By the device's clock, so that what the samples take does not stretch the phase.
        spent=$((spent + part))
        left=$((begun + spent - $(device_s)))
        [ "$left" -le 0 ] || sleep "$left"
    done
    printf '%s\t%s\t%s\n' "$phase" "$begun" "$(device_s)" >>"$OUT/phases.tsv"
done
keep_lines

# --- After it ---------------------------------------------------------------------------------------------------------

# The whole run's trace: some thousands of counts, far below its room of a million.
drain "$PLAN"
echo "setups-after $(setups)" >>"$OUT/run.txt"
# What the engine's own rule stated, a reading each five minutes.
net lab-kept | grep '^kept' >"$OUT/kept-all.txt" || die "the engine wrote down nothing of its rule: build Advanced by lab/own-connection/build.sh"
if [ "$KIND" = emulator ]; then mv "$OUT/kept-all.txt" "$OUT/kept.txt"; else
    python3 -I "$HERE/check.py" --own-kept "$OWN_UIDS" <"$OUT/kept-all.txt" >"$OUT/kept.txt"
    rm -f "${OUT:?}/kept-all.txt"
fi
# The seconds not told yet get their app's state (ADR 0046: a reading at most every 5 s, with the screen on), then the log.
sleep 12
export_log "$FROM" log-night.jsonl
facts end
keep_lines

# --- The screen (pages.py) --------------------------------------------------------------------------------------------

PAGES="$OUT/pages" DUMP=/data/local/tmp/kept-page.xml UI_SIZE="" CODE=271828
page() { python3 -I "$HERE/pages.py" "$@"; }
ui_dump() { # $1 the file the screen's dump goes to
    local try
    for try in 1 2 3 4 5; do
        ad shell rm -f "$DUMP"
        ad shell uiautomator dump "$DUMP" >/dev/null 2>&1 || true
        ad shell cat "$DUMP" 2>/dev/null | tr -d '\r' >"$1"
        ! grep -q '</hierarchy>' "$1" || return 0
        sleep 1
    done
    echo "== no dump of the screen after $try tries" >>"$OUT/run.log"
    return 1
}
# Half a screen, slowly, so that it does not fling past a line: what two dumps share joins them.
ui_down() {
    [ -n "$UI_SIZE" ] || UI_SIZE=$(ad shell wm size | tr -d '\r' | sed -n 's/.*: \([0-9]*x[0-9]*\)$/\1/p' | tail -n 1)
    local width=${UI_SIZE%x*} height=${UI_SIZE#*x}
    ad shell input swipe $((width / 2)) $((height * 75 / 100)) $((width / 2)) $((height * 25 / 100)) 1500
}
# The screen's dumps from where it stands down to the text $2, or to its end, in the folder $1.
read_down() {
    local n last=""
    mkdir -p "$1"
    for n in $(seq -w 0 40); do
        ui_dump "$1/$n.xml" || return 1
        [ "$last" != "$(md5sum <"$1/$n.xml")" ] || { rm -f "$1/$n.xml"; return 0; }
        ! grep -qF "text=\"$2" "$1/$n.xml" || return 0
        last=$(md5sum <"$1/$n.xml")
        ui_down
    done
    say "$1 did not end within 40 swipes"
    return 1
}
# Taps the element of the resource-id $1 on a new dump of the screen; fails where it is not there.
tap_on() {
    local at
    ui_dump "$PAGES/tap.xml" || return 1
    at=$(page --id "$PAGES/tap.xml" "$1")
    [ -n "$at" ] || return 1
    # shellcheck disable=SC2086 # two numbers
    ad shell input tap $at
    sleep 1
}
type_code() {
    ad shell input text "$CODE"
    sleep 1
}
# "Keep nothing on this phone" has every screen of the network part ask for the lock's code (ADR 0047): set at the first, and typed at
# each one after it, since the lock closes as the screen is left. $CODE is the run's own, on an emulator.
open_lock() {
    if tap_on lock-set-code; then
        type_code
        tap_on lock-set-again || return 1
        type_code
        ad shell input keyevent KEYCODE_ESCAPE
        tap_on lock-set-save || return 1
    else
        tap_on lock-code || return 1
        type_code
        ad shell input keyevent KEYCODE_ESCAPE
        tap_on lock-open || return 1
    fi
    # The code's key is stretched for as long as this device takes; "Now" opens behind the network screen, which the lock covers too.
    for _ in $(seq 1 15); do
        sleep 2
        ui_dump "$PAGES/tap.xml" || return 1
        if ! grep -q 'resource-id="lock-' "$PAGES/tap.xml"; then sleep 5; return 0; fi
    done
    return 1
}
# "Now" for the lab's app $2 alone, in the folder $1. The screen is left first, and seen left: in run 51829321553 it was started
# again 0.2 s after Home, before it had stopped, so the lock rightly asked for no code and the reading waited for its field. So the
# lock is answered where it asks, and "Now" itself says that it is open; under the profile ($1 is not "now") the first field must come.
read_now() {
    local asked=""
    ad shell input keyevent KEYCODE_HOME
    sleep 3
    ad shell am start -f 0x10008000 -n "$ADVANCED/$NETWORK_SCREEN" --ez now true --es now_package "$LAB.$2" >/dev/null
    for _ in $(seq 1 10); do
        sleep 2
        ui_dump "$PAGES/tap.xml" || continue
        if grep -qF 'resource-id="now"' "$PAGES/tap.xml"; then
            [ "$1" = now ] || [ -n "$asked" ] || { say "\"Now\" opened under the profile and asked for no code"; keep_tap "$1-$2"; return 1; }
            sleep 3
            read_down "$PAGES/$1-$2" "What this view cannot see"
            return
        fi
        if grep -qE 'resource-id="lock-(set-)?code"' "$PAGES/tap.xml"; then
            asked=yes
            open_lock || { say "the lock did not take its code"; keep_tap "$1-$2"; return 1; }
        fi
    done
    say "\"Now\" did not open"
    keep_tap "$1-$2"
    return 1
}
# The screen as it stood at a failure, beside the pages.
keep_tap() { cp "$PAGES/tap.xml" "$PAGES/failed-$1.xml" 2>/dev/null || true; }
# The audit's page of the fixture that declares the push services' components, in the edition $2 ($1 its package), its section "Network" opened.
read_audit() {
    local at="" n
    ad shell input keyevent KEYCODE_HOME
    ad shell am start -n "$1/org.visadahyu.datapavan.MainActivity" --es screen_for_tests "app:$LAB.pushes" >/dev/null
    for n in $(seq 1 40); do
        sleep 3
        ui_dump "$PAGES/tap.xml" || return 1
        ! grep -qF "$LAB.pushes" "$PAGES/tap.xml" || break
    done
    for n in $(seq 1 15); do
        at=$(page --at "$PAGES/tap.xml" Network)
        [ -z "$at" ] || break
        ui_down
        ui_dump "$PAGES/tap.xml" || return 1
    done
    [ -n "$at" ] || { say "no section \"Network\" on the audit's page ($2)"; return 1; }
    # shellcheck disable=SC2086 # two numbers
    ad shell input tap $at
    sleep 2
    read_down "$PAGES/audit-$2" "&quot;Unrestricted battery use&quot;"
}
profile() { # $1 on or off, taken by the running network part
    ad shell run-as "$ADVANCED" sh -c "'mkdir -p /data/data/$ADVANCED/no_backup && printf $1 > /data/data/$ADVANCED/no_backup/profile'"
    grep -q 'profile-applied true' <<<"$(net profile-apply)"
}
read_pages() {
    local app
    mkdir -p "$PAGES"
    ad shell date +%z | tr -d '\r' >"$PAGES/zone.txt"
    for app in $(page --apps); do read_now now "$app" || say "the row of $app was not read whole"; done
    ad shell cmd deviceidle whitelist "+$LAB.pushes" >/dev/null
    profile_off org.visadahyu.datapavan
    setup_done org.visadahyu.datapavan
    read_audit org.visadahyu.datapavan basic || say "Basic's page was not read whole"
    read_audit "$ADVANCED" advanced || say "Advanced's page was not read whole"
    # Under "Keep nothing on this phone" the live view is cleared as the screen goes off and as it comes on.
    profile on || { say "the profile was not applied"; return 0; }
    ad shell input keyevent KEYCODE_SLEEP
    sleep 5
    ad shell input keyevent KEYCODE_WAKEUP
    device_s >"$PAGES/screen-on.txt"
    ad shell wm dismiss-keyguard >/dev/null 2>&1 || true
    for app in fgs player; do read_now clear "$app" || say "the row of $app was not read whole under the profile"; done
    app=$(($(<"$PAGES/screen-on.txt") + 720 - $(device_s)))
    [ "$app" -le 0 ] || sleep "$app"
    for app in fgs player; do read_now later "$app" || say "the row of $app was not read whole, twelve minutes on"; done
    rm -f "$PAGES/tap.xml"
}
if [ "$KIND" = emulator ] && [ "$PLAN" = visits ]; then
    say "the screen"
    read_pages
fi
sort -u "$OUT/fixture-all.log" >"$OUT/fixture.log"
rm -f "${OUT:?}/fixture-all.log"
if [ "$KIND" = emulator ]; then
    ad logcat -d -v epoch >"$OUT/logcat.txt" 2>/dev/null || true
    # What Android did to each process: its starts, its ends, its freezing, and each time a command lifted the freezer.
    { ad logcat -d -b events -v epoch 2>/dev/null | grep -E "am_[a-z_]+: .*$LAB" || true; grep "freezer override set to" "$OUT/logcat.txt" || true; } >"$OUT/processes.txt"
    ad shell dumpsys deviceidle whitelist | tr -d '\r' >"$OUT/exempt.txt" || true
else
    end_tunnel
fi
kill "$SERVER_PID" 2>/dev/null || true
wait "$SERVER_PID" 2>/dev/null || true
SERVER_PID=""
echo "ended" >>"$OUT/run.txt"
[ "$CHECK" = 1 ] || exit 0
code=0
python3 -I "$HERE/check.py" "$OUT" || code=$?
if [ -d "$PAGES" ]; then
    pages=0
    page "$OUT" >"$OUT/pages.txt" || pages=$?
    tee -a "$OUT/summary.txt" <"$OUT/pages.txt"
    # A run not whole is not judged, whatever else was found; else one fault is enough.
    if [ "$code" = 2 ] || [ "$pages" = 2 ]; then code=2; elif [ "$pages" != 0 ]; then code=1; fi
fi
exit "$code"
