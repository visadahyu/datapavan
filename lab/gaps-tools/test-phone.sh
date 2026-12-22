#!/usr/bin/env bash
# lab/run-phone.sh and what a phone's run passes after it (M6), tested without a phone or an emulator, on a fake adb that
# answers as one phone would, in a throwaway repository:
#
#   lab/gaps-tools/test-phone.sh [PARTS]
#
# - lab/phone-checks.py's readings: the keyguard, the routes, the networks, the observer's state, the lab phones' file;
# - whole runs: two sessions 10 minutes apart to their row, a timing run of five sessions made over a day with --continue, and
#   the calls they made: nothing the amendment forbids, each step started once;
# - every refusal before a session, with nothing installed, and a public ledger that never says why the phone was not free;
# - a session cut off: a cable that comes back and one that does not, a call, a dialog of Play Protect during an install, an
#   install refused, the observer's tunnel started again, the probe outside the tunnel, a line that is not the lab's, a
#   killed script; each leaves no lab app, or an open session that --recover closes;
# - what is read of the phone's state and build: a value, "none" from a list that was read, or "unread";
# - the read-back that differs, which stops the next session until a person has read it;
# - a registered trigger, whole or part-way, which holds the run with nothing in the public ledger;
# - what is never printed or written: the phone's serial, its other apps, its network's name and addresses;
# - lab/promote.sh's rules for a phone's run.
# The fake phone's clock is a file: a sleep moves it and takes no time. Everything is under build/gaps-phone-test/, made anew.
# With PARTS (an extended regular expression) only the parts whose names match it run: a quicker look at one of them.
set -euo pipefail

REAL="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
CLASSES="$REAL/build/gaps-tools/classes"
[ -d "$CLASSES" ] || { echo "build the gaps tools first: lab/gaps-tools/build.sh" >&2; exit 2; }
ONLY=${1:-.}
H="$REAL/build/gaps-phone-test"
P="$H/phone"
# The fake adb's streams, by their own file, and its fake server, by its own PID: never another checkout's.
stop_fakes() {
    local pid
    for pid in $(ps -eo pid=,args= | awk -v f="$P/logcat" '$2 == "tail" && $NF == f { print $1 }'); do kill "$pid" 2>/dev/null || true; done
    pid=$(cat "$P/adb-server" 2>/dev/null || echo 0)
    [ "$pid" = 0 ] || [ "$(cat "/proc/$pid/comm" 2>/dev/null)" != sleep ] || kill "$pid" 2>/dev/null || true
}
trap stop_fakes EXIT
stop_fakes
rm -rf "${H:?}"
mkdir -p "$H/home/.config/datapavan" "$H/bin" "$H/sdk/platform-tools" "$P/settings"
export HOME="$H/home" GIT_CONFIG_NOSYSTEM=1 GIT_AUTHOR_NAME=lab GIT_AUTHOR_EMAIL=lab@example.invalid \
    GIT_COMMITTER_NAME=lab GIT_COMMITTER_EMAIL=lab@example.invalid ANDROID_HOME="$H/sdk" FAKE_PHONE="$P"
unset XDG_STATE_HOME GAPS_PHONE_GAP_S GAPS_PHONE_LEFT_S GAPS_ROOT GAPS_TOOLS
export GAPS_PHONE_WAIT_S=3 GAPS_PHONE_BOUND_S=60 GAPS_PHONE_SETTLE_S=0 GAPS_PHONE_CUT_S=2 GAPS_PHONE_INSTALL_S=8
printf '# the lab phones\nR00FAKE0XYZ SM-A405FN\nZX0FAKE0ABC SM-A505FN\n10.0.0.5:5555 SM-W1\nemulator-5554 SM-E1\nA1FAKE SM-D1\nA2FAKE SM-D1\n' >"$H/home/.config/datapavan/lab-phones"
passed=0
fail() {
    echo "FAIL $*" >&2
    exit 1
}
ok() { passed=$((passed + 1)); }
expect() {
    [ "$1" = "$2" ] || fail "$3: expected <$1> but was <$2>"
    ok
}
contains() {
    grep -qF -- "$2" <<<"$1" || fail "$3: <$2> not in <$1>"
    ok
}
lacks() {
    ! grep -qF -- "$2" <<<"$1" || fail "$3: <$2> in <$1>"
    ok
}
part() { [[ $1 =~ $ONLY ]] && echo "-- $1"; }

# --- the readings ------------------------------------------------------------------------------------------------------
C="$REAL/lab/phone-checks.py"
if part readings; then
expect off "$(printf 'KeyguardController:\n    mKeyguardShowing=false\n      showing=false\n      showingAndNotOccluded=true\n' | python3 -I "$C" keyguard)" "no keyguard"
expect showing "$(printf '    mKeyguardShowing=false\n      showing=true\n' | python3 -I "$C" keyguard)" "one of the two says it shows"
expect unread "$(printf 'nothing of it\n' | python3 -I "$C" keyguard)" "no keyguard's line is no reading"
expect unread "$(printf 'mKeyguardShowing=\nshowing=maybe\n' | python3 -I "$C" keyguard)" "a value that is neither"
route() { python3 -I "$C" route 10.0.2.2 "${1:--}" "${2:-phone}"; }
expect clear "$(printf 'default via 192.168.7.1 dev wlan0 table 1021 proto static\n192.168.7.0/24 dev wlan0 proto kernel scope link src 192.168.7.23\nbroadcast 192.168.7.255 dev wlan0 table local\n' | route)" "a home network elsewhere"
expect covered "$(printf 'default via 10.0.0.1 dev wlan0\n10.0.0.0/8 dev wlan0 proto kernel scope link src 10.0.9.9\n' | route)" "a home network that covers the lab's address"
expect covered "$(printf 'default via 10.0.2.1 dev wlan0\n10.0.2.0/24 dev wlan0 scope link\n' | route)" "a home network that is the lab's"
expect covered "$(printf 'default via 192.168.7.1 dev wlan0\n10.0.0.0/16 via 192.168.7.2 dev wlan0\n' | route)" "a route to it through a neighbour"
expect covered "$(printf 'local 10.0.2.2 dev wlan0 table local\n' | route)" "the phone itself at that address"
expect unread "$(printf '' | route)" "no route read"
expect unread "$(printf 'RTNETLINK answers: Permission denied\n' | route)" "no route in what was read"
# The observer's own interface routes the lab's address by design; any other tunnel's route, and a home's beside it, count.
TUNNEL='10.0.2.2 dev tun0 table 1040 proto static scope link\n10.222.0.53 dev tun0 table 1040 proto static scope link\nlocal 10.222.0.1 dev tun0 table local\n'
HOME_NET='default via 192.168.7.1 dev wlan0\n192.168.7.0/24 dev wlan0 scope link\n'
expect clear "$(printf "$HOME_NET$TUNNEL" | route tun0)" "the observer's own tunnel routes the lab's address"
expect clear "$(printf "${HOME_NET}0.0.0.0/1 dev tun0\ndefault dev tun0\n$TUNNEL" | route tun0)" "the observer's tunnel routes every address"
expect covered "$(printf "$HOME_NET$TUNNEL" | route)" "a tunnel before the observer's is up"
expect covered "$(printf "$HOME_NET$TUNNEL" | route tun1)" "another tunnel than the observer's"
expect covered "$(printf "$HOME_NET${TUNNEL}10.0.0.0/8 dev wlan0 scope link\n" | route tun0)" "a home network that covers it beside the tunnel"
expect covered "$(printf "$HOME_NET${TUNNEL}10.0.2.2 dev tun01 scope link\n" | route tun0)" "an interface whose name begins as the tunnel's"
expect unread "$(printf "$HOME_NET$TUNNEL" | route wlan0)" "an interface that is no VPN's is never passed over"
expect clear "$(printf 'default via 10.0.2.2 dev eth0\n10.0.2.0/24 dev eth0 scope link\n%b' "$TUNNEL" | route tun0 emulator)" "the emulator's own network, and the tunnel"
expect covered "$(printf 'default via 10.0.2.2 dev eth0\n10.0.2.0/24 dev eth0 scope link\n%b' "$TUNNEL" | route - emulator)" "the dry run judges the tunnel's route as a phone's run does"
expect covered "$(printf 'default via 10.0.2.2 dev eth0\n10.0.0.0/16 dev eth0 scope link\n' | route - emulator)" "another network of the emulator's"
expect covered "$(printf '10.0.2.0/24 dev eth0 scope link\n' | route)" "a phone's network is never taken for the emulator's"
networks() { python3 -I "$C" networks 10312; }
WIFI='  NetworkAgentInfo{ ni{[type: WIFI[], state: CONNECTED/CONNECTED, extra: ]}  network{100}  nc{[ Transports: WIFI Capabilities: INTERNET&NOT_VPN SSID: "HomeWifi" ]}}'
VPN='  NetworkAgentInfo{ ni{[type: VPN[], state: CONNECTED/CONNECTED, extra: ]}  network{101}  lp{{InterfaceName: tun0 LinkAddresses: [ 10.222.0.1/32 ]}} nc{[ Transports: WIFI|VPN OwnerUid: 10312 ]}}'
expect "vpns=0 ours=no iface=- default=wifi" "$(printf 'Active default network: 100\n%s\n' "$WIFI" | networks)" "no VPN"
expect "vpns=1 ours=yes iface=tun0 default=wifi" "$(printf 'Active default network: 100\n%s\n%s\n' "$WIFI" "$VPN" | networks)" "the observer's VPN"
expect "vpns=1 ours=no iface=- default=wifi" "$(printf 'Active default network: 100\n%s\n%s\n' "$WIFI" "${VPN/10312/10200}" | networks)" "another app's VPN"
expect "vpns=1 ours=late iface=tun0 default=wifi" "$(printf 'Active default network: 100\n%s\n%s\n' "$WIFI" "${VPN/CONNECTED\/CONNECTED/DISCONNECTED/DISCONNECTED}" | networks)" "the observer's VPN, not up"
expect "vpns=2 ours=no iface=- default=wifi" "$(printf 'Active default network: 100\n%s\n%s\n%s\n' "$WIFI" "$VPN" "${VPN/101/102}" | networks)" "two VPNs"
expect unread "$(printf '%s\n' "$WIFI" | networks)" "a dump with no default network's line"
expect "running=true since=1797900000123 starts=1 fd_open=true routes=lab apps=peer list=a.b lifetime_s=600 left_s=590 overflow=0" \
    "$(printf 'running true\nobserver routes=lab apps=peer mode=extras since=1797900000123 list=a.b\ntunnel state=up fd_open=true since=1 starts=1\nphone lifetime_s=600 left_s=590\nflows kept=1 max=4096 overflow=0\n' | python3 -I "$C" observer)" "the observer's state"
contains "$(printf '' | python3 -I "$C" observer)" "running=no-dump since=0" "no observer"
expect R00FAKE0XYZ "$(python3 -I "$C" serial SM-A405FN)" "the one phone of its model"
for model in SM-NONE SM-W1 SM-E1 SM-D1; do
    code=0; out=$(python3 -I "$C" serial "$model" 2>&1) || code=$?
    expect 3 "$code" "the lab phones' file and $model"
    for s in 10.0.0.5 emulator-5554 A1FAKE A2FAKE; do lacks "$out" "$s" "the refusal of $model"; done
done
who() { GAPS_SERIAL=$1 python3 -I "$C" identity "${@:2}"; }
expect ok "$(who R00FAKE0XYZ SM-A405FN R00FAKE0XYZ " " SM-A405FN R00FAKE0XYZ "")" "the phone named"
for other in "R00FAKE0XYZ|SM-A405FN|R00FAKE0XYZ| |SM-A505FN|R00FAKE0XYZ" "R00FAKE0XYZ|SM-A405FN|R00FAKE0XYZ| |SM-A405FN|OTHER" \
    "R00FAKE0XYZ|SM-A405FN|R00FAKE0XYZ|1 |SM-A405FN|R00FAKE0XYZ" "R00FAKE0XYZ|SM-A405FN|OTHER| |SM-A405FN|R00FAKE0XYZ" \
    "emulator-5554|SM-A405FN|emulator-5554|1 |SM-A405FN|x" "R00FAKE0XYZ|-|R00FAKE0XYZ| |SM-A405FN|R00FAKE0XYZ" "emulator-5554|-|emulator-5554| |sdk|x"; do
    IFS='|' read -r -a args <<<"$other"
    [ "$(who "${args[@]}")" != ok ] || fail "taken for the device named: $other"
    ok
done
expect ok "$(who emulator-5554 - emulator-5554 "1 " sdk x)" "the dry run's emulator"
expect "the serial is not an emulator's" "$(who R00FAKE0XYZ - R00FAKE0XYZ "1 " x R00FAKE0XYZ)" "a phone is refused for the dry run before anything it says"
fi

# --- the fake phone ----------------------------------------------------------------------------------------------------
# The clock: the computer's, moved by the seconds in $P/clock, which a sleep adds to.
cat >"$H/bin/date" <<'EOF'
#!/usr/bin/env bash
now=$(/usr/bin/date +%s.%N)
exec /usr/bin/date -d "@$((${now%.*} + $(cat "$FAKE_PHONE/clock"))).${now#*.}" "$@"
EOF
cat >"$H/bin/sleep" <<'EOF'
#!/usr/bin/env bash
n=${1%.*}
[ "${n:-0}" -lt 60 ] || echo $(($(cat "$FAKE_PHONE/clock") + n)) >"$FAKE_PHONE/clock"
exec /usr/bin/sleep 0.02
EOF
cat >"$H/sdk/platform-tools/adb" <<'EOF'
#!/usr/bin/env bash
# A fake phone behind a fake adb. Its state is files under $FAKE_PHONE, which a test sets before a run, or from "hook", a
# script read before each call with the call's words in $CALL.
P=${FAKE_PHONE:?}
serial=R00FAKE0XYZ
[ "${1:-}" = -s ] || { echo "no serial named: $*" >>"$P/unnamed"; exit 1; }
[ "$2" = "$(cat "$P/serial")" ] || { echo "another serial" >>"$P/unnamed"; exit 1; }
shift 2
CALL="$*"
echo "$CALL" >>"$P/adb.log"
# The first call starts adb's server, which outlives it and keeps what descriptors it was given.
if [ ! -e "$P/adb-server" ]; then
    /usr/bin/sleep 900 >/dev/null 2>&1 </dev/null &
    echo $! >"$P/adb-server"
fi
# shellcheck disable=SC1091
[ ! -f "$P/hook" ] || . "$P/hook"
if [ -f "$P/gone" ]; then
    left=$(cat "$P/gone")
    if [ "$left" = 0 ]; then rm -f "${P:?}/gone"; else
        [ "$left" = ever ] || echo $((left - 1)) >"$P/gone"
        echo "error: device '$serial' not found" >&2
        exit 1
    fi
fi
now_ms() { date +%s%3N; }
# The time of a whole call, read once: a step writes many lines.
said() { NOW=${NOW:-$(date +%s.%3N)}; echo "         $NOW  4242  $((RANDOM + 1)) I GapsProbe: $1" >>"$P/logcat"; }
setting() { cat "$P/settings/$1" 2>/dev/null || echo null; }
uid_of() { case $1 in *gapsprobe) echo 10310 ;; *peer) echo 10311 ;; *) echo 10312 ;; esac; }
flow() { FIRST=${FIRST:-$(now_ms)}; echo "    flow $1 10.222.0.1:$2 $3 $4 seen first=$FIRST ask_us=$((300 + RANDOM % 50)) packets=1 - $5 -" >>"$P/flows"; }
down() { rm -f "${P:?}/vpn"; }
case ${1:-} in
    get-state) echo device; exit 0 ;;
    get-serialno) cat "$P/serial"; exit 0 ;;
    reconnect) exit 0 ;;
    emu) cat "$P/avd" 2>/dev/null; echo OK; exit 0 ;;
    install)
        if [ -f "$P/play-protect" ]; then echo com.android.vending >"$P/top"; exec /usr/bin/sleep 20; fi
        [ ! -f "$P/slow-install" ] || { echo $$ >"$P/install-pid"; exec /usr/bin/sleep 27.5; }
        if [ -f "$P/install-refused" ]; then echo "adb: failed to install x.apk: Failure [INSTALL_FAILED_VERIFICATION_FAILURE: $serial]"; exit 1; fi
        [ "$2 $3 $4" = "--no-incremental --user 0" ] || exit 1
        case $5 in *peer.apk) app=org.visadahyu.lab.gapsprobe.peer ;; *probe.apk) app=org.visadahyu.lab.gapsprobe ;; *) app=org.visadahyu.lab.gapsobserver ;; esac
        echo "$app" >>"$P/packages"
        echo Success
        exit 0 ;;
    logcat)
        # From the time asked for ("-v epoch -T <seconds>.000"), as the phone's own log gives it, and on.
        touch "$P/logcat"
        exec tail -n "+$(awk -v since="$5" '$1 + 0 >= since + 0 { exit } { n = NR } END { print n + 1 }' "$P/logcat")" -F "$P/logcat" 2>/dev/null ;;
    shell) shift ;;
    *) exit 1 ;;
esac
case "$*" in
    "getprop "*) sed -n "s/^$2=//p" "$P/props" ;;
    "date +%s") date +%s ;;
    "pm list packages") sed 's/^/package:/' "$P/packages" ;;
    "pm list packages --apex-only --show-versioncode") echo "package:com.google.android.resolv versionCode:300900700" ;;
    "pm list packages "*) grep -F "$4" "$P/packages" | sed 's/^/package:/'; true ;;
    "cmd package list packages -U org.visadahyu.lab") grep -F org.visadahyu.lab "$P/packages" | while read -r app; do echo "package:$app uid:$(uid_of "$app")"; done ;;
    "pm uninstall "*)
        grep -qxF "$3" "$P/packages" || { echo "Failure [DELETE_FAILED_INTERNAL_ERROR]"; exit 1; }
        [ ! -f "$P/stuck" ] || { echo Failure; exit 1; }
        grep -vxF "$3" "$P/packages" >"$P/packages.new"; mv "$P/packages.new" "$P/packages"
        [ "$3" != org.visadahyu.lab.gapsobserver ] || { down; : >"$P/consents"; }
        echo Success ;;
    "cmd appops query-op --user 0 ACTIVATE_VPN allow") echo com.example.work.vpn; cat "$P/consents" ;;
    "appops set --user 0 org.visadahyu.lab.gapsobserver ACTIVATE_VPN allow") echo org.visadahyu.lab.gapsobserver >"$P/consents" ;;
    "appops get --user 0 org.visadahyu.lab.gapsobserver ACTIVATE_VPN") [ -s "$P/consents" ] && echo "ACTIVATE_VPN: allow" || echo "No operations." ;;
    "settings get "*) setting "$4" ;;
    "dumpsys connectivity")
        echo "Active default network: 100"
        echo '  NetworkAgentInfo{ ni{[type: WIFI[], state: CONNECTED/CONNECTED, extra: ]}  network{100}  lp{{InterfaceName: wlan0 LinkAddresses: [ fe80::1234:56ff:fe78:9abc/64,192.168.7.23/24 ]}} nc{[ Transports: WIFI Capabilities: INTERNET&NOT_VPN SSID: "HomeWifi" ]}}'
        [ ! -s "$P/other-vpn" ] || echo '  NetworkAgentInfo{ ni{[type: VPN[], state: CONNECTED/CONNECTED, extra: VPN:com.example.work.vpn]}  network{105}  nc{[ Transports: WIFI|VPN OwnerUid: 10199 ]}}'
        late=$(cat "$P/late" 2>/dev/null || echo 0)
        [ ! -s "$P/vpn" ] || [ "$late" = 0 ] || echo $((late - 1)) >"$P/late"
        [ ! -s "$P/vpn" ] || [ "$late" = 0 ] || { echo '  NetworkAgentInfo{ ni{[type: VPN[], state: CONNECTING/CONNECTING, extra: ]}  network{101}  lp{{InterfaceName: tun0 }} nc{[ Transports: WIFI|VPN OwnerUid: 10312 ]}}'; exit 0; }
        [ ! -s "$P/vpn" ] || echo '  NetworkAgentInfo{ ni{[type: VPN[], state: CONNECTED/CONNECTED, extra: ]}  network{101}  lp{{InterfaceName: tun0 LinkAddresses: [ 10.222.0.1/32 ]}} nc{[ Transports: WIFI|VPN OwnerUid: 10312 ]}}' ;;
    "dumpsys window policy") printf '    KeyguardServiceDelegate\n      showing=%s\n' "$([ "$(cat "$P/keyguard")" = off ] && echo false || echo true)" ;;
    "dumpsys activity activities") printf '    mResumedActivity: ActivityRecord{1b7 u0 %s/.Main t8}\n    mKeyguardShowing=%s\n' "$(cat "$P/top")" "$([ "$(cat "$P/keyguard")" = off ] && echo false || echo true)" ;;
    "dumpsys window") echo "  mCurrentFocus=Window{c4d u0 $(cat "$P/top")/$(cat "$P/top").Main}" ;;
    "dumpsys power") echo "  mWakefulness=Awake" ;;
    "dumpsys battery") printf '  level: %s\n  scale: 100\n  temperature: 284\n' "$(cat "$P/battery")" ;;
    "dumpsys thermalservice") echo "Thermal Status: 0" ;;
    "dumpsys package com.google.android.modulemetadata") echo "    versionName=2023-01-01" ;;
    "cat /proc/loadavg") echo "20.31 19.00 18.00 3/3000 4242" ;;
    "ip -4 route show table all")
        cat "$P/routes"
        # The routes of the observer's tunnel, as Android lists them while it is up.
        if [ -s "$P/vpn" ]; then
            printf '10.0.2.2 dev tun0 table 1040 proto static scope link\n10.222.0.53 dev tun0 table 1040 proto static scope link\nlocal 10.222.0.1 dev tun0 table local proto kernel scope host src 10.222.0.1\n'
            [ "$(cut -d' ' -f1 "$P/vpn")" != all ] || echo "default dev tun0 table 1040 proto static scope link"
        fi ;;
    "echo @audio; "*) printf '@audio\n  mModeOwnerPid: %s\n@policy\n Phone state: %s\n@telephony\n    mCallState=%s\n' $(cat "$P/call") ;;
    "input keyevent KEYCODE_WAKEUP") ;;
    "wm dismiss-keyguard") [ "$(cat "$P/keyguard")" != swipe ] || echo off >"$P/keyguard" ;;
    "am force-stop org.visadahyu.lab.gapsobserver") down ;;
    "am force-stop "*) ;;
    *"GapsObserver --es action stop") down ;;
    *"GapsObserver --es routes "*)
        [ -s "$P/consents" ] && [ ! -f "$P/no-tunnel" ] || exit 0
        [ -s "$P/vpn" ] || { echo "$7 ${10} $(now_ms) ${13:-}${16:-none}" >"$P/vpn"; : >"$P/flows"; } ;;
    "dumpsys activity service org.visadahyu.lab.gapsobserver/"*)
        [ -s "$P/vpn" ] || { echo "No services match"; exit 0; }
        read -r routes apps since limit <"$P/vpn"
        printf '    running true\n    observer routes=%s apps=%s mode=extras ttl=300 since=%s list=%s\n' "$routes" "$apps" "$since" \
            "$(cat "$P/list" 2>/dev/null || { [ "$apps" = peer ] && echo org.visadahyu.lab.gapsprobe.peer || echo org.visadahyu.lab.gapsprobe,org.visadahyu.lab.gapsprobe.peer,org.visadahyu.lab.gapsfixture; })"
        printf '    tunnel state=up fd_open=true since=%s starts=1\n' "$since"
        [ "$limit" != "true600" ] || [ -f "$P/endless" ] || printf '    phone lifetime_s=600 left_s=%s\n' "$(cat "$P/left" 2>/dev/null || echo 580)"
        echo "    flows kept=1 max=4096 overflow=0"
        cat "$P/flows" ;;
    *"GapsProbe --es behaviour "*)
        a=("$@")
        for i in "${!a[@]}"; do case ${a[$i]} in behaviour) b=${a[$((i + 1))]} ;; step) s=${a[$((i + 1))]} ;; trials) t=${a[$((i + 1))]} ;; esac; done
        [[ " $* " == *" --ez phone true "* ]] || { said "$b $s error no phone"; exit 0; }
        echo org.visadahyu.lab.gapsprobe >"$P/top"
        [ ! -f "$P/silent" ] || exit 0
        [ ! -f "$P/leaks" ] || said "$b $s network transports=wifi addresses=192.168.7.23/24 dns=192.168.7.1"
        case $b in
            proc-net) for f in tcp tcp6 udp udp6 unix route; do said "proc-net once file=$f answer=refused error=EACCES"; done ;;
            loopback)
                if [ "$s" = listen ]; then said "loopback listen ready"; exit 0; fi
                for v in v4 v6; do said "loopback connect $v answer=match"; said "loopback listen $v accepted=yes ask=match"; done
                said "loopback listen done" ;;
            vpn-seen)
                tun="transports=vpn,wifi not_vpn=false iface=tun0 addresses=10.222.0.1/32 routes=2 dns=10.222.0.53"
                wifi="transports=wifi not_vpn=true iface=other v4=1 v6=1 routes=3 dns_servers=1"
                said "vpn-seen $s active $([ "$s" = inside ] && echo "$tun" || echo "$wifi")"
                said "vpn-seen $s network $wifi"
                [ "$s" = none ] || { said "vpn-seen $s network $tun"; said "vpn-seen $s interface name=tun0 up=true addresses=10.222.0.1/32"; }
                said "vpn-seen $s interface other count=9 v4=2 v6=4" ;;
            *)
                echo "    flow tcp 10.222.0.1:55 10.11.12.13:443 10199 seen first=1 ask_us=1 packets=1 - - -" >>"$P/flows"
                n=$(cat "$P/port")
                echo $((n + t)) >"$P/port"
                for ((i = 0; i < t; i++)); do
                    if [ -f "$P/broken" ] && [ "$i" -ge 5 ]; then said "$b $s error it_broke"; break; fi
                    if [ -f "$P/fewer" ] && [ "$i" = 7 ]; then n=$((n + 1)); continue; fi
                    if [ -f "$P/outside" ] && [ "$i" -ge 5 ]; then said "$b $s stopped trial=$i vpn=no"; break; fi
                    n=$((n + 1))
                    case $s in
                        resolve-opportunistic) flow udp "$n" 10.222.0.53:53 10310 "t$i-ab1.gaps.example"; said "$b $s trial=$i name=t$i-ab1.gaps.example answer=none" ;;
                        *)
                            owner=10310
                            [[ $s != *closed ]] || owner=-
                            [ ! -f "$P/ownerless" ] || [ "$s" != tcp-open ] || [ "$i" != 3 ] || owner=-
                            case $s in udp*) flow udp "$n" 10.0.2.2:8796 "$owner" - ;; *) flow tcp "$n" 10.0.2.2:8792 "$owner" - ;; esac
                            said "$b $s trial=$i local=$n" ;;
                    esac
                done
                [ ! -f "$P/late-error" ] || said "$b $s error it_broke" ;;
        esac
        said "$b $s done" ;;
    *) echo "unknown: $*" >>"$P/unknown"; exit 1 ;;
esac
EOF
chmod +x "$H/bin/date" "$H/bin/sleep" "$H/sdk/platform-tools/adb"
export PATH="$H/bin:$PATH"
echo 0 >"$P/clock"
echo 20000 >"$P/port"
# The phone at rest, as every test finds it.
phone() {
    local file
    for file in gone gone.next cut started hook play-protect install-refused stuck silent leaks outside ownerless other-vpn vpn left list endless avd flows late no-tunnel slow-install broken fewer late-error install-alive install-pid; do rm -f "${P:?}/$file"; done
    for file in "${P:?}"/settings/*; do rm -f "$file"; done
    echo R00FAKE0XYZ >"$P/serial"
    printf 'ro.product.model=SM-A405FN\nro.serialno=R00FAKE0XYZ\nro.boot.serialno=R00FAKE0XYZ\nro.build.version.sdk=30\nro.product.manufacturer=samsung\nro.build.version.sep=120100\nro.build.fingerprint=samsung/labxx/lab:11/RP1A.200720.012/L405FNXXU4CWC1:user/release-keys\nro.build.version.security_patch=2023-03-01\nro.csc.sales_code=XXX\n' >"$P/props"
    printf 'com.android.settings\ncom.example.bank\ncom.example.work.vpn\n' >"$P/packages"
    printf 'default via 192.168.7.1 dev wlan0 table 1021 proto static\n192.168.7.0/24 dev wlan0 proto kernel scope link src 192.168.7.23\n' >"$P/routes"
    echo "0 AUDIO_MODE_NORMAL 0" >"$P/call"
    echo 84 >"$P/battery"
    echo swipe >"$P/keyguard"
    echo com.example.launcher >"$P/top"
    : >"$P/consents"
    : >"$P/logcat"
    : >"$P/adb.log"
}

# --- the throwaway repository --------------------------------------------------------------------------------------------
R="$H/repo"
mkdir -p "$R/docs/platform-gaps/runs" "$R/scripts/real-apps"
cp -a "$REAL/lab" "$R/lab"
rm -rf "${R:?}/lab/gaps-tools/test"
cp "$REAL/scripts/check-lab-privacy.py" "$R/scripts/"
cp "$REAL/scripts/real-apps/device.py" "$R/scripts/real-apps/"
cp "$REAL/docs/platform-gaps/M6-PREREGISTRATION.md" "$REAL/docs/platform-gaps/M1-PREREGISTRATION.md" "$R/docs/platform-gaps/"
head -1 "$REAL/docs/platform-gaps/ledger.csv" >"$R/docs/platform-gaps/ledger.csv"
TODAY=$(date -u +%Y-%m-%d)
printf 'consent SM-A405FN %s 2099-12-31 given %s\n' "$TODAY" "$TODAY" >"$R/docs/platform-gaps/m6-consent.txt"
printf 'build/\n' >"$R/.gitignore"
for app in gaps-probe gaps-observer; do
    cat >"$R/lab/$app/build.sh" <<'EOF'
#!/usr/bin/env bash
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
mkdir -p "$root/build"
apk="$root/build/fake-$(basename "$(dirname "${BASH_SOURCE[0]}")")${1:-}.apk"
echo "fake ${1:-}" >"$apk"
echo "$apk"
EOF
done
cat >"$R/lab/gaps-tools/build.sh" <<'EOF'
#!/usr/bin/env bash
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
rm -rf "${root:?}/build/gaps-tools" && mkdir -p "$root/build/gaps-tools"
cp -a "$GAPS_TEST_CLASSES" "$root/build/gaps-tools/classes"
EOF
export GAPS_TEST_CLASSES="$CLASSES"
git -C "$R" init -q
git -C "$R" add -A
git -C "$R" commit -qm "the lab"
LEDGER="$R/docs/platform-gaps/ledger.csv"
HOLD="$R/build/gaps-hold/ledger.csv"
STATE="$HOME/.local/state/datapavan/lab-phones/SM-A405FN"
LOGS="$H/logs"
mkdir -p "$LOGS"
tests=0
# Runs the script with the arguments after the exit expected ($1) and what it tests ($2); its words in $out, and all of them
# under $LOGS, where the last test looks for what must never be there.
run() {
    local want=$1 what=$2 code=0
    shift 2
    tests=$((tests + 1))
    "$R/lab/run-phone.sh" "$@" >"$LOGS/$tests.log" 2>&1 </dev/null || code=$?
    out=$(cat "$LOGS/$tests.log")
    expect "$want" "$code" "$what ($(tail -2 "$LOGS/$tests.log" | tr '\n' ' '))"
    # Whatever it was: every call named the phone, and no call was one the fake phone does not know.
    [ ! -e "$P/unnamed" ] && [ ! -e "$P/unknown" ] || fail "$what: $(cat "$P/unnamed" "$P/unknown" 2>/dev/null | sort | uniq | sed -n 1,3p)"
}
made() { sed -n 's/^== .*: a run of [0-9]* session(s), //p' <<<"$out"; }
last_line() { tail -1 "$LEDGER"; }
clean() {
    ! grep -q '^org\.visadahyu\.lab' "$P/packages" || fail "$1: an app of the lab was left on the phone"
    [ ! -e "$P/vpn" ] || fail "$1: the observer's tunnel was left up"
    ok
}
started() { grep -c -- "--es step $1 " "$P/adb.log" || true; }
later() { echo $(($(cat "$P/clock") + $1)) >"$P/clock"; }

# --- whole runs ----------------------------------------------------------------------------------------------------------
if part whole; then
phone
run 0 "a run of two sessions of loopback" loopback --phone SM-A405FN --now 2
LOOP=$(made)
contains "$out" "waiting" "the gap between two sessions"
contains "$out" "loopback,-,11,30,-,-,-,-,samsung/labxx/lab:11/" "the run's row"
contains "$out" ",SM-A405FN,samsung,One UI 3.1" "the phone's columns"
contains "$out" "no capture: the phone gives none" "a row without a capture"
expect "session session done" "$(cut -d, -f8 "$LEDGER" | tail -3 | paste -sd' ' -)" "the ledger of a run that is done"
clean "a run that is done"
[ ! -e "$STATE/open" ] || fail "a session left open"
ok
# What the amendment forbids, in every call the run made.
if grep -E 'settings (put|delete)|svc |pm (grant|revoke|clear|disable|suspend)|reboot|screencap|screenrecord|logcat.* -[cd]|input (tap|swipe|text)|bugreport|uiautomator|getprop$|dumpsys$|wipe|^emu |persist.sys.timezone|sales_code|iphonesubinfo' "$P/adb.log"; then fail "a call the amendment forbids"; fi
ok
expect "2 2" "$(grep -c '^shell input keyevent KEYCODE_WAKEUP$' "$P/adb.log") $(grep -c '^shell wm dismiss-keyguard$' "$P/adb.log")" "one wake and one dismissal in each session"
expect 2 "$(grep -c '^shell input' "$P/adb.log")" "no other key"
expect "gapsprobe gapsprobe.peer gapsobserver" "$(grep 'force-stop' "$P/adb.log" | tail -3 | sed 's/.*lab\.//' | paste -sd' ' -)" "the probe and its peer are stopped before the observer"
! grep '^install' "$P/adb.log" | grep -v -- '^install --no-incremental --user 0 ' || fail "an install for more than the phone's first user"
ok
# The lock is free: nothing the run started, adb's server among them, holds it.
(exec 7>>"$STATE/lock"; flock -n 7) || fail "the phone's lock is still held"
ok

# Five sessions of a timing row over a day, one command each, from the run's own copy of its tools.
phone
run 0 "the first of five sessions" carried-by-system --phone SM-A405FN
RESOLVE=$(made)
contains "$out" "1 of 5 sessions made; the next: lab/run-phone.sh --continue $RESOLVE" "what is left to do"
echo "echo changed" >>"$R/lab/gaps-lib.sh"
for i in 2 3 4 5; do
    later 7200
    run 0 "session $i of five" --continue "$RESOLVE"
done
git -C "$R" checkout -q -- lab/gaps-lib.sh
contains "$out" "design effect 1.00 over 5 sessions" "the timing row over its sessions"
contains "$out" ",100,100,1.000,0.963-1.000,0.928-1.000," "the rate and its two intervals"
contains "$out" "the phone's own setting: mode=unset default=unset effective=opportunistic" "the Private DNS mode in the row"
expect "others 1" "$(tail -1 "$RESOLVE/session-1/flows-resolve-opportunistic.txt")" "another app's flow is counted"
expect 21 "$(wc -l <"$RESOLVE/session-1/flows-resolve-opportunistic.txt")" "the lab's own flows are kept"

# A timing run whose last session would come too early stops before it, and makes it once it is time.
phone
later 700
run 2 "five sessions in an hour" carried-by-system --phone SM-A405FN --now 5
EARLY=$(made)
contains "$out" "starts 6 hours or more after its first" "a last session that comes too early"
contains "$(last_line)" ",refused,session 5 of 5: the last session comes 6 hours or more after the first" "a last session too early, in the ledger"
expect 4 "$(ls -d "$EARLY"/session-* | wc -l)" "the sessions made before it"
lines=$(grep -c . "$P/adb.log")
run 2 "the last session, still too early" --continue "$EARLY"
expect "$lines" "$(grep -c . "$P/adb.log")" "nothing is asked of the phone before its time"
later 21600
run 0 "the last session in its time" --continue "$EARLY"
contains "$out" "design effect 1.00 over 5 sessions" "the row of a run whose last session waited"
phone
later 700
run 0 "a smoke run of vpn-seen" vpn-seen --phone SM-A405FN --purpose smoke
contains "$out" "left out: own network not a VPN (wifi), a VPN in getAllNetworks, interface tun0 10.222.0.1/32" "the probe left out"
lacks "$out" "promote it" "a smoke run is not promoted"
phone
later 700
run 0 "a smoke run of short-lived" short-lived --phone SM-A405FN --purpose smoke
for step in udp-closed udp-open tcp-closed tcp-open; do expect 1 "$(started "$step")" "the step $step started once"; done
clean "a smoke run"

# Two sessions closer than ten minutes, by a shortened gap: made, and refused by the rows.
phone
later 700
GAPS_PHONE_GAP_S=0 run 1 "two sessions too close" proc-net --phone SM-A405FN --now 2
contains "$out" "started less than 10 minutes after the one before it ended" "the row tools read the gap again"
contains "$(last_line)" ",failed," "a run that gives no row"
# The run's own tools changed since it started: no session with them.
phone
later 700
run 0 "a run whose tools will change" loopback --phone SM-A405FN
CHANGED=$(made)
echo "# changed" >>"$R/build/gaps-runs/$(basename "$CHANGED")/tools/redact-phone.awk"
: >"$P/adb.log"
run 2 "a run whose tools changed" --continue "$CHANGED"
contains "$out" "gone or changed" "a run whose tools changed"
expect "" "$(cat "$P/adb.log")" "changed tools ask nothing of the phone"
fi

# --- the refusals --------------------------------------------------------------------------------------------------------
if part refusals; then
# One run, refused again and again before its first session: nothing is installed, and the ledger says the same of each.
phone
later 700
echo pin >"$P/keyguard"
run 2 "a keyguard with a secure lock" proc-net --phone SM-A405FN
contains "$out" "the keyguard shows" "the reason, on the terminal"
WAITING=$(made)
RUN=$WAITING OF=2
refusal() { # $1 what, $2 the words expected, $3 the ledger's; the phone is set before
    : >"$P/adb.log"
    run 2 "$1" --continue "$RUN"
    contains "$out" "$2" "$1"
    contains "$(last_line)" ",refused,session 1 of $OF: ${3:-the phone was not free}" "$1, in the ledger"
    ! grep -qE '^install|appops set|am start' "$P/adb.log" || fail "$1: the phone was changed"
    ok
}
phone; echo "0 AUDIO_MODE_RINGTONE 1" >"$P/call"; refusal "a ringing call" "is in a call"
phone; echo "0 AUDIO_MODE_NORMAL 2" >"$P/call"; refusal "a call" "is in a call"
phone; echo "4242 AUDIO_MODE_IN_COMMUNICATION 0" >"$P/call"; refusal "a call over the Internet" "is in a call"
phone; echo 39 >"$P/battery"; refusal "a low battery" "under 40 %"
phone; echo x >"$P/battery"; refusal "a battery that cannot be read" "an unread level"
phone; echo up >"$P/other-vpn"; refusal "a VPN of the phone's own" "a VPN is up"
phone; echo com.example.work.vpn >"$P/settings/always_on_vpn_app"; refusal "an always-on VPN" "always_on_vpn_app is set"
for name in hidden_api_policy hidden_api_policy_pre_p_apps hidden_api_policy_p_apps; do
    phone; echo 1 >"$P/settings/$name"; refusal "hidden APIs opened ($name)" "$name is set"
done
phone; echo org.visadahyu.lab.gapsfixture >>"$P/packages"; refusal "an app of the lab already there" "an app of the lab is on the phone already"
phone; printf 'default via 10.0.0.1 dev wlan0\n10.0.0.0/8 dev wlan0 scope link src 10.0.9.9\n' >"$P/routes"; refusal "a home network that covers 10.0.2.2" "a route that covers 10.0.2.2"
phone; : >"$P/routes"; refusal "routes that cannot be read" "could not be read (unread)"
phone; sed -i 's/^ro.build.version.sdk=.*/ro.build.version.sdk=31/' "$P/props"; refusal "another Android" "registers Android 11" "not Android 11"
phone; sed -i 's/^ro.product.model=.*/ro.product.model=SM-A505FN/' "$P/props"; refusal "another model" "not the device named" "not the device named; or not there"
phone; sed -i 's/^ro.serialno=.*/ro.serialno=OTHER/; s/^ro.boot.serialno=.*/ro.boot.serialno=OTHER/' "$P/props"; refusal "another phone" "not the device named" "not the device named; or not there"
phone; echo ro.boot.qemu=1 >>"$P/props"; refusal "an emulator behind the phone's serial" "says that it is an emulator" "not the device named; or not there"
phone; echo ever >"$P/gone"; refusal "a phone that is not there" "the device is not there" "not the device named; or not there"
phone; cp "$R/docs/platform-gaps/m6-consent.txt" "$H/consent"
printf 'consent SM-A405FN 2020-01-01 2020-01-02 given 2020-01-01\nconsent SM-A505FN 2020-01-01 2099-12-31 given 2020-01-01\n' >"$R/docs/platform-gaps/m6-consent.txt"
refusal "a day no batch was agreed for" "is in no batch of sessions" "no batch agreed for this day"
cp "$H/consent" "$R/docs/platform-gaps/m6-consent.txt"
# Private DNS: strict and off are not M6's step, and the provider's name is never read.
phone; echo hostname >"$P/settings/private_dns_mode"; echo dns.example.net >"$P/settings/private_dns_specifier"
later 700
run 2 "strict Private DNS" carried-by-system --phone SM-A405FN
contains "$out" "Private DNS is hostname" "strict Private DNS"
lacks "$out" dns.example.net "the provider's name"
RUN=$(made) OF=5
phone; echo off >"$P/settings/private_dns_default_mode"; refusal "Private DNS off by the phone's default" "Private DNS is off"
# Another run of either lane holds the phone's lock: it is named, and nothing is asked of the phone.
phone
(exec 7>>"$STATE/lock"; flock -n 7; echo "another lane, process 1" >"$STATE/holder"; touch "$H/locked"; while [ ! -e "$H/unlock" ]; do /usr/bin/sleep 0.1; done) &
holder=$!
while [ ! -e "$H/locked" ]; do /usr/bin/sleep 0.1; done
run 2 "a phone in use" --continue "$WAITING"
contains "$out" "the phone is in use: another lane, process 1" "who holds the lock"
expect "" "$(cat "$P/adb.log")" "nothing is asked of a phone in use"
touch "$H/unlock"; wait "$holder"; rm -f "${H:?}/locked" "${H:?}/unlock" "${STATE:?}/holder"
# The command line: no emulator as a phone, no phone as the dry run's emulator, no counted dry run.
phone
run 2 "an emulator's serial listed as a phone" proc-net --phone SM-E1
run 2 "two phones of one model" proc-net --phone SM-D1
contains "$out" "2 lab phones of the model SM-D1" "two phones of one model"
run 2 "a phone as the dry run's emulator" proc-net --test-emulator R00FAKE0XYZ=gaps-m6-dry
run 2 "another lane's emulator" proc-net --test-emulator emulator-5600=gaps-short-lived-api30
run 2 "a counted dry run" proc-net --test-emulator emulator-5600=gaps-m6-dry --purpose m6
run 2 "too few sessions" short-lived --phone SM-A405FN --sessions 4
run 2 "too few trials" short-lived --phone SM-A405FN --trials 10
run 2 "a behaviour that is not M6's" webview --phone SM-A405FN
expect "" "$(cat "$P/adb.log")" "a refused command line asks nothing of a phone"
echo "# not committed" >>"$R/lab/redact-phone.awk"
run 2 "tools with changes not committed" proc-net --phone SM-A405FN
contains "$(last_line)" "refused,the tools had changes not committed" "a dirty tree, in the ledger"
git -C "$R" checkout -q -- lab/redact-phone.awk
expect "" "$(cat "$P/adb.log")" "tools not committed ask nothing of a phone"
# The dry run's emulator: its AVD must be the one named.
phone; echo emulator-5690 >"$P/serial"; echo ro.boot.qemu=1 >>"$P/props"; echo gaps-m6-other >"$P/avd"
run 2 "another AVD" proc-net --test-emulator emulator-5690=gaps-m6-dry
contains "$out" "does not run the AVD gaps-m6-dry" "another AVD"
echo gaps-m6-dry >"$P/avd"
# The dry run judges the routes as a phone's run does, but for the emulator's own network: through the tunnel to its row.
printf 'default via 10.0.2.2 dev eth0 table 1014\n10.0.2.0/24 dev eth0 table 1014 scope link\nlocal 10.0.2.15 dev eth0 table local\n' >"$P/routes"
later 700
run 0 "a dry run through the tunnel" loopback --test-emulator emulator-5690=gaps-m6-dry
later 700
lines=$(wc -l <"$LEDGER")
run 0 "a dry run" proc-net --test-emulator emulator-5690=gaps-m6-dry
expect "$lines" "$(wc -l <"$LEDGER")" "a dry run writes nothing into the public ledger"
DRY=$(made)
echo "10.0.0.0/8 dev wlan0 scope link" >>"$P/routes"
later 700
run 2 "a dry run beside another network that covers the lab's address" proc-net --test-emulator emulator-5690=gaps-m6-dry
contains "$out" "has a route that covers 10.0.2.2" "the dry run's refusal is the phone's"
run 2 "a dry run continued as a phone's" --continue "$DRY"
fi

# --- sessions cut off ------------------------------------------------------------------------------------------------------
# A new smoke run of $1, whose expected exit is $2; the phone is set before. What it leaves is checked by each test.
smoke() {
    later 700
    run "$2" "$3" "$1" --phone SM-A405FN --purpose smoke
}
if part cable; then
# The cable is out for a while in the middle of a step: the calls that read are made again, the step is not started again,
# and the session ends as it should.
phone
cat >"$P/hook" <<'EOF'
case $CALL in *"--es step udp-open "*) echo 2 >"$P/gone.next" ;; esac
if [ -f "$P/gone.next" ] && [[ $CALL == *"echo @audio"* ]]; then mv "$P/gone.next" "$P/gone"; fi
EOF
smoke short-lived 0 "a cable that comes back"
expect 1 "$(started udp-open)" "a step cut off is not started twice"
clean "a cable that comes back"
# It does not come back: the session is left open, the next one refuses, and --recover puts the phone back.
phone
echo 'case $CALL in *"--es step tcp-closed "*) touch "$P/cut" ;; *"echo @audio"*) [ ! -f "$P/cut" ] || { rm -f "${P:?}/cut"; echo ever >"$P/gone"; } ;; esac' >"$P/hook"
smoke short-lived 4 "a cable that does not come back"
CUT=$(made)
contains "$out" "--recover --phone SM-A405FN" "what to do next"
contains "$(last_line)" ",not-restored,session 1 of 1: the phone left adb; the phone was not read back as it was found" "a session left open, in the ledger"
[ -s "$STATE/open" ] || fail "no record of the open session"
ok
lacks "$(cat "$STATE/open")" com.example "the record of the phone, which names no app"
[ ! -d "$CUT/session-1" ] || fail "a session cut off was kept as one"
ok
rm -f "${P:?}/gone" "${P:?}/hook"
grep -q '^org\.visadahyu\.lab' "$P/packages" || fail "the test's phone lost its apps by itself"
later 700
run 2 "a session after one left open" --continue "$CUT"
contains "$out" "run lab/run-phone.sh --recover first" "a session after one left open"
: >"$P/adb.log"
run 0 "--recover" --recover --phone SM-A405FN
contains "$out" "the phone is as the session found it" "--recover's read-back"
clean "--recover"
! grep 'uninstall' "$P/adb.log" | grep -vE 'pm uninstall org\.visadahyu\.lab\.(gapsprobe|gapsprobe\.peer|gapsobserver)$' || fail "--recover removed something else"
ok
# A list of packages that cannot be read is no proof that an app is gone.
phone; echo org.visadahyu.lab.gapsprobe >>"$P/packages"
echo 'case $CALL in "shell pm list packages org."*) exit 1 ;; esac' >"$P/hook"
run 4 "--recover on a phone whose packages cannot be read" --recover --phone SM-A405FN
lacks "$out" "are not on the phone" "--recover claims nothing it did not read"
phone
run 0 "--recover with nothing left open" --recover --phone SM-A405FN
contains "$out" "nothing to compare" "--recover with nothing left open"
later 700
run 0 "the session made again" --continue "$CUT"
contains "$out" "session 1 of 1 done" "the session made again"
# An app that cannot be removed: said, and left open.
phone; touch "$P/stuck"
smoke proc-net 4 "an app that cannot be removed"
contains "$out" "could not all be removed" "an app that cannot be removed"
run 4 "--recover while it still cannot" --recover --phone SM-A405FN
rm -f "${P:?}/stuck"
run 0 "--recover after it" --recover --phone SM-A405FN
clean "--recover after it"
fi

if part dialog; then
phone; touch "$P/play-protect"
smoke proc-net 1 "a dialog of Play Protect during the install"
contains "$out" "it is not answered" "a dialog of Play Protect"
contains "$(last_line)" "a dialog came up on the phone" "a dialog, in the ledger"
expect 1 "$(grep -c '^shell input' "$P/adb.log")" "a dialog gets no key, no tap"
clean "a dialog of Play Protect"
[ ! -e "$STATE/open" ] || fail "a dialog left the session open"
ok
# The install was cut off while Android weighed it, and goes through after the clean-up began: it is watched for, and removed.
phone; touch "$P/play-protect"
echo 'if [[ $CALL == "shell pm list packages org.visadahyu.lab.gapsobserver" ]]; then n=$(($(cat "$P/lists" 2>/dev/null || echo 0) + 1)); echo $n >"$P/lists"; [ $n != 2 ] || echo org.visadahyu.lab.gapsprobe >>"$P/packages"; fi' >"$P/hook"
smoke proc-net 1 "an install that goes through late"
[ "$(cat "$P/lists")" -ge 3 ] || fail "nothing was watched after the cut install"
clean "an install that goes through late"
rm -f "${P:?}/lists"
# A script ended while Android weighs an install: the install's own process ends with it, and the watch lasts at least as long as
# the install was given, so that one that goes through in that time is removed.
phone; touch "$P/slow-install"
echo 'if [[ $CALL == install* ]]; then (/usr/bin/sleep 5; echo org.visadahyu.lab.gapsprobe >>"$P/packages"; touch "$P/late-app") >/dev/null 2>&1 & fi
if [[ $CALL == "shell am force-stop"* ]] && kill -0 "$(cat "$P/install-pid")" 2>/dev/null; then touch "$P/install-alive"; fi' >"$P/hook"
later 700
"$R/lab/run-phone.sh" proc-net --phone SM-A405FN --purpose smoke >"$LOGS/cut-install.log" 2>&1 </dev/null &
pid=$!
for _ in $(seq 1 300); do ! grep -q '^install' "$P/adb.log" || break; /usr/bin/sleep 0.1; done
/usr/bin/sleep 0.5
kill -TERM "$pid"
code=0; wait "$pid" || code=$?
expect 143 "$code" "a script ended during an install"
[ ! -e "$P/install-alive" ] || fail "the install went on while the phone was put back"
ok
[ -e "$P/late-app" ] || fail "the watch ended before the install's own time"
ok
clean "a script ended during an install"
[ -z "$(ps -eo args= | awk -v f="$R/build/" '$1 !~ /awk$/ && index($0, f) && /phone-checks.py install/')" ] && ! kill -0 "$(cat "$P/install-pid")" 2>/dev/null || fail "the install outlived the script"
ok
rm -f "${P:?}/late-app"
# Another screen comes up while an install is weighed: whatever it is, the session ends, and it is not named.
phone
echo 'if [[ $CALL == install* ]]; then echo com.example.bank >"$P/top"; /usr/bin/sleep 6; fi' >"$P/hook"
smoke proc-net 1 "another screen during the install"
contains "$out" "a screen came up while Android weighed the install" "another screen during the install"
lacks "$out" com.example.bank "the other screen's app"
# A dialog after an install that went through, before the first step.
phone
echo 'if [[ $CALL == *"cmd package list packages -U"* ]]; then echo com.google.android.gms >"$P/top"; fi' >"$P/hook"
smoke proc-net 1 "a dialog before a step"
! grep -q 'GapsProbe --es' "$P/adb.log" || fail "a step was started under a dialog"
ok
phone; touch "$P/install-refused"
smoke proc-net 1 "an install refused"
contains "$out" "INSTALL_FAILED_VERIFICATION_FAILURE" "Android's own code for it"
clean "an install refused"
fi

if part call; then
phone; touch "$P/silent"
echo 'case $CALL in *"--es step udp-closed "*) echo "4242 AUDIO_MODE_RINGTONE 1" >"$P/call" ;; esac' >"$P/hook"
smoke short-lived 1 "a call that comes during a step"
contains "$out" "is in a call" "a call, on the terminal"
contains "$(last_line)" ",failed,session 1 of 1: the phone was not free" "a call, in the ledger"
lacks "$(last_line)" call "the ledger tells of no call"
clean "a call"
# One that comes between two steps: the next step is not started.
phone
echo 'case $CALL in *"--es step udp-closed "*) touch "$P/started" ;; *"dumpsys activity service"*) [ ! -f "$P/started" ] || echo "0 AUDIO_MODE_NORMAL 1" >"$P/call" ;; esac' >"$P/hook"
smoke short-lived 1 "a call between two steps"
expect 0 "$(started udp-open)" "no step into a call"
# One that comes while the observer's tunnel is still up at a phase's end: its stop screen is not opened, and the way out stops it.
phone
echo 'case $CALL in *"--es step inside "*) touch "$P/started" ;; *"dumpsys activity service"*) [ ! -f "$P/started" ] || echo "0 AUDIO_MODE_NORMAL 1" >"$P/call" ;; esac' >"$P/hook"
smoke vpn-seen 1 "a call before the observer's stop"
expect 0 "$(grep -c -- '--es action stop' "$P/adb.log" || true)" "no screen of the observer's into a call"
clean "a call before the observer's stop"
# The way out with nobody to read its words: the terminal closed (HUP) and its error stream full, or a pipe whose reader has gone;
# and a Ctrl-C, which reaches every process of the group at once, twice.
out_of() { # $1 what, $2 the shell's redirections of the script, $3... what is sent, by python, to the script or its group
    local what=$1 streams=$2 signals=$3 log="$LOGS/out-$tests-$((passed)).log"
    phone; touch "$P/silent"
    later 700
    python3 -I - "$R/lab/run-phone.sh" "$streams" "$signals" "$P/adb.log" "$log" <<'EOF' || fail "$what: $(cat "$log" 2>/dev/null | tail -2)"
import os, signal, subprocess, sys, time
script, streams, signals, calls, log = sys.argv[1:6]
command = '"$0" short-lived --phone SM-A405FN --purpose smoke </dev/null ' + streams
def start():
    os.setsid()
    for s in (signal.SIGINT, signal.SIGHUP, signal.SIGPIPE, signal.SIGTERM):
        signal.signal(s, signal.SIG_DFL)
child = subprocess.Popen(["bash", "-c", "exec " + command, script], preexec_fn=start, env=dict(os.environ, LOG=log))
for _ in range(400):
    if "--es step udp-closed " in open(calls).read():
        break
    time.sleep(0.1)
for name in signals.split():
    whole = name.startswith("group:")
    (os.killpg if whole else os.kill)(child.pid, getattr(signal, name.split(":")[-1]))
    time.sleep(0.25)
try:
    child.wait(90)
except subprocess.TimeoutExpired:
    os.killpg(child.pid, signal.SIGKILL)
    sys.exit("it did not end")
# The script may outlive the shell that started it: until none of the group is left.
for _ in range(900):
    try:
        os.killpg(child.pid, 0)
    except ProcessLookupError:
        break
    time.sleep(0.1)
else:
    os.killpg(child.pid, signal.SIGKILL)
    sys.exit("something of its group did not end")
EOF
    clean "$what"
    [ ! -e "$STATE/open" ] || fail "$what: the session was left open"
    ok
    contains "$(last_line)" ",failed,session 1 of 1: ended at udp-closed" "$what, in the ledger"
}
out_of "a closed terminal with a full error stream" '>"$LOG" 2>/dev/full' SIGHUP
out_of "both streams full" '>/dev/full 2>/dev/full' SIGTERM
# A reader that leaves once the first step has started.
READER="until grep -q -- '--es step udp-closed ' $P/adb.log; do /usr/bin/sleep 0.1; done"
out_of "a reader that has gone" "2>&1 | bash -c \"$READER\"" "group:SIGTERM"
out_of "a Ctrl-C of the whole group, again and again" '>"$LOG" 2>&1' "group:SIGINT group:SIGINT group:SIGINT group:SIGINT group:SIGINT group:SIGINT"
# The reader goes away, and the script has something to say before its way out.
phone; touch "$P/outside"
later 700
"$R/lab/run-phone.sh" short-lived --phone SM-A405FN --purpose smoke 2>&1 </dev/null | bash -c "$READER" || true
clean "a void session with nobody to read it"
[ ! -e "$STATE/open" ] || fail "a void session with nobody to read it was left open"
ok
# A script ended from outside, in the middle of a step: the same way out.
phone; touch "$P/silent"
later 700
"$R/lab/run-phone.sh" short-lived --phone SM-A405FN --purpose smoke >"$LOGS/term.log" 2>&1 </dev/null &
pid=$!
for _ in $(seq 1 300); do [ "$(started udp-closed)" = 0 ] || break; /usr/bin/sleep 0.1; done
kill -TERM "$pid"
code=0; wait "$pid" || code=$?
expect 143 "$code" "a script ended from outside"
clean "a script ended from outside"
[ ! -e "$STATE/open" ] || fail "a script ended from outside left its session open"
ok
# And one killed, which no script answers: the lab's log stream ends with it, the phone's lock is free, the session stays open
# (the observer's own end takes its tunnel down), and --recover puts the phone back.
phone; touch "$P/silent"
later 700
"$R/lab/run-phone.sh" short-lived --phone SM-A405FN --purpose smoke >"$LOGS/kill.log" 2>&1 </dev/null &
pid=$!
for _ in $(seq 1 300); do [ "$(started udp-closed)" = 0 ] || break; /usr/bin/sleep 0.1; done
kill -KILL "$pid"
wait "$pid" 2>/dev/null || true
/usr/bin/sleep 1
[ -z "$(ps -eo args= | awk -v f="$R/build/" '$1 !~ /awk$/ && index($0, f) && /phone-checks.py log/')" ] || fail "the log's stream outlived the script"
ok
[ -s "$STATE/open" ] || fail "a killed script left no record of its session"
ok
run 0 "--recover after a killed script" --recover --phone SM-A405FN
contains "$out" "the phone is as the session found it" "--recover after a killed script"
clean "a killed script"
# What it had written is no session: it is set apart, and made again.
KILLED=$(ls -d "$R"/build/gaps-out/*-short-lived-* | tail -1)
[ -d "$KILLED/session-1" ] || fail "the killed script left no session behind it"
ok
phone; later 700
run 0 "the killed session made again" --continue "$KILLED"
contains "$(tail -3 "$LEDGER" | sed -n 1p)" ",failed,session 1 of 1: the script was killed" "a killed script, in the ledger"
contains "$out" "session 1 of 1 done" "the killed session made again"
fi

if part void; then
# The observer's tunnel went and came again over a step: void, whatever the step showed.
phone
echo 'case $CALL in *"--es step udp-open "*) read -r a b c d <"$P/vpn"; echo "$a $b $((c + 500)) $d" >"$P/vpn" ;; esac' >"$P/hook"
smoke short-lived 1 "a tunnel started again"
contains "$(last_line)" ",void,session 1 of 1: the observer's tunnel changed over a step" "a void session, in the ledger"
clean "a tunnel started again"
phone; touch "$P/outside"
smoke short-lived 1 "the probe outside the tunnel"
contains "$(last_line)" ",void,session 1 of 1: the probe found itself outside the tunnel" "the probe outside the tunnel"
expect 0 "$(started udp-open)" "no step after it"
phone; echo 100 >"$P/left"
smoke short-lived 1 "a tunnel with too little time left"
! grep -q 'GapsProbe --es' "$P/adb.log" || fail "a step was started in a tunnel about to end"
ok
# A tunnel without its end, and one that takes another app: neither is the one asked for.
phone; touch "$P/endless"
smoke short-lived 1 "a tunnel without its end"
contains "$out" "not the one asked for" "a tunnel without its end"
phone; echo org.visadahyu.lab.gapsprobe,com.example.bank >"$P/list"
smoke short-lived 1 "a tunnel with another app in it"
contains "$out" "not the one asked for" "a tunnel with another app in it"
! grep -q 'GapsProbe --es' "$P/adb.log" || fail "a step was started in another tunnel than the one asked for"
ok
# The owner turns a VPN on, or sets one always-on, after the session began: the observer is not started, since its start would take
# the slot; and one that comes up in the place of the observer's tunnel is not fought for.
for change in 'echo up >"$P/other-vpn"' 'echo com.example.work.vpn >"$P/settings/always_on_vpn_app"'; do
    phone
    echo "case \$CALL in *\"appops set\"*) $change ;; esac" >"$P/hook"
    smoke short-lived 4 "a VPN of the owner's before the observer's start"
    expect 0 "$(grep -c 'GapsObserver --es routes' "$P/adb.log" || true)" "the observer takes no slot from the owner's VPN"
    contains "$(last_line)" ",not-restored,session 1 of 1: the phone was not free" "the owner's VPN, in the ledger"
    rm -f "${P:?}/hook" "${P:?}/other-vpn" "${P:?}/settings/always_on_vpn_app"
    run 0 "--recover after the owner's VPN" --recover --phone SM-A405FN
done
# The same between the checks before the start and the start itself: the last look is after them all.
phone
echo 'case $CALL in *"appops get"*) touch "$P/started" ;; "shell dumpsys window") [ ! -f "$P/started" ] || echo up >"$P/other-vpn" ;; esac' >"$P/hook"
smoke short-lived 4 "a VPN of the owner's just before the start"
expect 0 "$(grep -c 'GapsObserver --es routes' "$P/adb.log" || true)" "the last look at the VPNs is the last thing before the start"
rm -f "${P:?}/hook" "${P:?}/other-vpn"
run 0 "--recover after a VPN just before the start" --recover --phone SM-A405FN
phone; touch "$P/no-tunnel"
echo 'case $CALL in *"GapsObserver --es routes"*) echo up >"$P/other-vpn" ;; esac' >"$P/hook"
smoke short-lived 4 "a VPN of the owner's in the observer's place"
expect 1 "$(grep -c 'GapsObserver --es routes' "$P/adb.log")" "a start beside the owner's VPN is not tried again"
expect 1 "$(awk '/GapsObserver --es routes/ { on = 1 } /am force-stop/ { on = 0 } on && /dumpsys connectivity/ { n++ } END { print n + 0 }' "$P/adb.log")" "the owner's VPN ends the session at the first reading that shows it"
rm -f "${P:?}/hook" "${P:?}/other-vpn"
run 0 "--recover after it" --recover --phone SM-A405FN
# The observer's own tunnel that comes up late is waited for, and not started twice.
phone; echo 20 >"$P/late"
smoke short-lived 0 "the observer's tunnel, late"
expect 1 "$(grep -c 'GapsObserver --es routes' "$P/adb.log")" "one start of a tunnel that is late"
# A step cut short by an error of the probe's, and one that lacks a trial, end with "done" too: neither counts.
for how in broken fewer late-error; do
    phone; touch "$P/$how"
    smoke short-lived 1 "a step that is not whole ($how)"
    contains "$(last_line)" ",failed,session 1 of 1: a step of the probe " "a step that is not whole, in the ledger"
    expect 0 "$(started udp-open)" "no step after one that is not whole"
done
# A route that covers the lab's address comes up between two steps.
phone
echo 'case $CALL in *"--es step udp-closed "*) echo "10.0.2.0/24 dev wlan0 scope link" >>"$P/routes" ;; esac' >"$P/hook"
smoke short-lived 1 "a network that came to cover the lab's address"
expect 0 "$(started udp-open)" "no step after it"
# Another VPN beside the observer's.
phone
echo 'case $CALL in *"--es step udp-closed "*) echo up >"$P/other-vpn" ;; esac' >"$P/hook"
smoke short-lived 4 "another VPN beside the observer's"
expect 0 "$(started udp-open)" "no step beside another VPN"
rm -f "${P:?}/hook" "${P:?}/other-vpn"
run 0 "--recover after another VPN" --recover --phone SM-A405FN
# Three tries of one session, and no more.
phone; touch "$P/outside"
smoke short-lived 1 "a first try"
TRIED=$(made)
for i in 2 3; do later 700; run 1 "try $i" --continue "$TRIED"; done
later 700
run 2 "a fourth try" --continue "$TRIED"
contains "$out" "failed three times" "a fourth try"
fi

if part facts; then
# What is read of the phone in the record: its values; "none" where the phone's list was read and has no such entry; and "unread"
# for an answer that is empty, of another shape, or fails, each fact alone and never a value nobody read.
said_of() { cat "$(made)/session-1/run.txt" "$(made)/session-1/image.txt" | grep -E '^(phone_before|maker|maker_version|security_patch|play_update|resolver) ' | paste -sd' ' -; }
facts() { # $1 what, $2 the hook, $3 what the record says
    phone
    printf '%s\n' "$2" >"$P/hook"
    smoke proc-net 0 "$1"
    expect "$3" "$(said_of)" "$1"
    clean "$1"
}
facts "a phone that answers as One UI does" 'case $CALL in *"dumpsys power") echo "  getWakefulnessLocked()=Awake"; exit 0 ;; *"--apex-only"*) exit 0 ;; *"getprop ro.apex.updatable") echo false; exit 0 ;; esac' \
    "phone_before load1=20.31 battery=84 temperature_c=28.4 screen=on thermal=0 maker samsung maker_version One UI 3.1 security_patch 2023-03-01 play_update 2023-01 resolver none"
# The battery's level is asked first by the checks before a session, which refuse one that is not read: only its later readings change.
UNREAD="phone_before load1=unread battery=unread temperature_c=unread screen=unread thermal=unread maker unread maker_version unread security_patch unread play_update unread resolver unread"
READS='*"dumpsys power"|*"cat /proc/loadavg"|*"dumpsys thermalservice"|*"--apex-only"*|*modulemetadata|*"getprop ro.build.version.s"[ep]*|*"getprop ro.build.version.oneui"|*"getprop ro.product.manufacturer"'
for how in 'empty|exit 0' 'of another shape|echo "Can not find service: x = ?"; exit 0' 'failed|exit 1'; do
    facts "a phone whose answers are ${how%%|*}" "case \$CALL in *'dumpsys battery') [ ! -f \"\$P/started\" ] || { ${how#*|}; }; touch \"\$P/started\" ;; $READS) ${how#*|} ;; esac" "$UNREAD"
done
phone; echo 'case $CALL in *"getprop ro.build.fingerprint") exit 0 ;; esac' >"$P/hook"
smoke proc-net 1 "a phone whose build is not read"
contains "$out" "the phone's build was not read" "the reason"
clean "a phone whose build is not read"
# Two readings of nothing are not a phone read back as it was.
phone; echo 'case $CALL in *"dumpsys connectivity") echo "Active default network: 100"; exit 0 ;; esac' >"$P/hook"
smoke proc-net 2 "a phone whose default network is not read"
contains "$out" "the phone could not be read whole before the session" "a snapshot of what was not read"
fi

if part readback; then
# Something else changed on the phone while the session ran: named by its kind, never by its value, and the next session waits
# for a person.
phone
echo 'case $CALL in *"GapsProbe"*) grep -q newapp "$P/packages" || echo com.example.newapp >>"$P/packages"; echo opportunistic >"$P/settings/private_dns_mode" ;; esac' >"$P/hook"
smoke proc-net 4 "a phone that is not as it was"
DIFFERS=$(made)
contains "$out" "the phone is not as the session found it: packages setting-private_dns_mode" "what differs"
lacks "$out" newapp "the app that differs"
contains "$(last_line)" ",not-restored," "a phone that is not as it was, in the ledger"
[ ! -d "$DIFFERS/session-1" ] || fail "a session whose phone was not restored was kept"
ok
rm -f "${P:?}/hook"
later 700
run 2 "the next session after it" --continue "$DIFFERS"
run 4 "--recover, and it still differs" --recover --phone SM-A405FN
contains "$out" "in: packages setting-private_dns_mode" "--recover says what differs"
run 2 "a session before a person's word" --continue "$DIFFERS"
run 0 "--recover --accept" --recover --accept --phone SM-A405FN
run 0 "the next session after a person's word" --continue "$DIFFERS"
fi

if part trigger; then
phone; touch "$P/ownerless"
lines=$(wc -l <"$LEDGER")
smoke short-lived 3 "a socket kept open with no owner"
contains "$out" "a registered trigger" "a trigger"
contains "$(tail -1 "$HOLD")" ",held,decision 4: session 1 of 1: " "a trigger, in the hold's ledger"
expect "$lines" "$(wc -l <"$LEDGER")" "a trigger writes nothing into the public ledger"
[ ! -e "$(made)" ] && [ -d "$R/build/gaps-hold/$(basename "$(made)")/session-1" ] || fail "the run was not moved to the hold"
ok
clean "a trigger"
# The same in a session that then fails part-way: read on what it wrote, before any public line.
phone; touch "$P/ownerless"
echo 'case $CALL in *"dumpsys power"*) [ ! -f "$P/started" ] || { rm -f "${P:?}/started"; exit 1; } ;; *"--es step tcp-open "*) touch "$P/started" ;; esac' >"$P/hook"
smoke short-lived 3 "a trigger in a session that failed after its steps"
expect "$lines" "$(wc -l <"$LEDGER")" "a trigger part-way writes nothing into the public ledger"
clean "a trigger part-way"
fi

if part private; then
# The probe logs an address of the phone's own network, as an older build of it would: the line is never written.
phone; touch "$P/leaks"
smoke vpn-seen 1 "a probe that logs the phone's own network"
contains "$(last_line)" "or a line of it was withheld" "a withheld line, in the ledger"
clean "a withheld line"
fi

# --- lab/promote.sh -----------------------------------------------------------------------------------------------------
if part promote; then
[ -n "${LOOP:-}" ] || { phone; later 700; run 0 "a run to promote" loopback --phone SM-A405FN --now 2; LOOP=$(made); }
N=$(basename "$LOOP")
# A copy of the run under another name, for one refusal each.
copy() {
    local dir="$R/build/gaps-out/$1"
    cp -a "$LOOP" "$dir"
    sed -i "s/$N/$1/g" "$dir"/run.txt "$dir"/rows.csv "$dir"/session-*/run.txt "$dir"/session-*/rows.csv
    echo "$dir"
}
refused() {
    local text
    text=$("$R/lab/promote.sh" "$1" 2>&1) && fail "promoted: $1 ($2)"
    contains "$text" "$2" "promote's refusal"
    contains "$(last_line)" ",not-promoted," "promote's ledger line"
}
name() { echo "20261222T1000$1Z-loopback-api30-SM-A405FN"; }
D=$(copy "$(name 01)"); sed -i '/^capture none$/d' "$D/session-2/run.txt"; refused "$D" 'session-2/run.txt does not say "capture none"'
D=$(copy "$(name 02)"); sed -i 's/^restored yes$/restored no/' "$D/session-1/run.txt"; refused "$D" 'does not say "restored yes"'
D=$(copy "$(name 03)"); sed -i '/^ended yes$/d' "$D/session-1/run.txt"; refused "$D" 'does not say "ended yes"'
D=$(copy "$(name 04)"); rm -rf "${D:?}/session-2"; refused "$D" "no session-2/run.txt in the run"
D=$(copy "$(name 05)"); echo "test_emulator yes" >>"$D/run.txt"; refused "$D" "a dry run on an emulator tests the tools"
D=$(copy "$(name 06)"); sed -i 's/^purpose m6$/purpose smoke/' "$D/run.txt"; refused "$D" "a smoke run tests the tools"
D=$(copy "$(name 07)"); sed -i 's/^purpose m6$/purpose m1/' "$D/run.txt"; refused "$D" "its purpose is m6, not m1"
D=$(copy "$(name 08)"); echo "serial R00FAKE0XYZ" >>"$D/session-1/run.txt"; refused "$D" "names a serial"
D=$(copy "$(name 09)"); sed -i 's/^date .*/date 2020-01-01T10:00:00Z/' "$D/session-2/run.txt"; refused "$D" "on a day of no batch agreed for SM-A405FN"
D=$(copy "$(name 10)"); echo "network_apk_sha256 $(printf x | sha256sum | cut -d' ' -f1)" >>"$D/session-1/run.txt"; refused "$D" "names a build of Advanced"
D=$(copy "$(name 11)"); echo "loopback listen dns=192.168.7.1" >>"$D/session-1/probe.log"; refused "$D" "the privacy check failed"
D=$(copy "$(name 12)"); sed -i 's/, over ::1: yes/, over ::1: no/' "$D/rows.csv"; refused "$D" "is not what GapsRows makes"
D=$(copy "$(name 13)"); sed -i 's/^device .*/device SM-A505FN/' "$D/session-2/run.txt"; refused "$D" "session-2 is not of SM-A405FN"
# An emulator's run may not leave its capture out by saying so, nor take M6's purpose.
D="$R/build/gaps-out/emulators"; mkdir -p "$D"
printf 'behaviour proc-net\nandroid 11\napi 30\ndate 2026-12-22T10:00:00Z\nprobe_commit %s\npurpose m1\ncapture none\nrun runs/emulators\n' "$(git -C "$R" rev-parse --short=12 HEAD)" >"$D/run.txt"
for file in image.txt uids.txt rows.csv; do echo x >"$D/$file"; done
refused "$D" "no capture.txt in the run"
echo x >"$D/capture.txt"; sed -i 's/^purpose m1$/purpose m6/' "$D/run.txt"; refused "$D" "(M6's pre-registration), and the run names no device"
# The run as it was made.
text=$("$R/lab/promote.sh" "$LOOP" 2>&1) || fail "a run on a phone was not promoted: $text"
contains "$(last_line)" ",promoted,runs/$N" "a promoted run, in the ledger"
java -cp "$CLASSES" org.visadahyu.lab.gapstools.GapsRows add "$R/docs/platform-gaps/runs/$N" "$R/docs/platform-gaps/results.csv" 2>"$H/add.err" || fail "its row was not added: $(cat "$H/add.err")"
contains "$(tail -1 "$R/docs/platform-gaps/results.csv")" ",SM-A405FN,samsung,One UI 3.1" "its row"
python3 -I "$R/scripts/check-lab-privacy.py" "$R/docs/platform-gaps" || fail "the published run failed the privacy check"
ok
# Tools older than M6's page's last commit.
D=$(copy "$(name 14)")
echo "A dated change." >>"$R/docs/platform-gaps/M6-PREREGISTRATION.md"
git -C "$R" commit -qam "M6's pre-registration changed"
refused "$D" "are older than the pre-registration's last commit"
fi

# --- what is nowhere ------------------------------------------------------------------------------------------------------
# After every run above: the phone's serial, its other apps, its network's name and its addresses are in no log, no run (kept,
# held or not counted), no ledger and no state, under any name.
if part nowhere; then
[ "$tests" -gt 0 ] || fail "nothing was run"
for word in R00FAKE0XYZ com.example. HomeWifi 192.168.7 10.11.12.13 fe80:: sales_code dns.example.net; do
    # The tools name some of them in their own rules; promote's test above plants a serial and an address in copies of a run.
    found=$(grep -rlF -- "$word" "$LOGS" "$R/build" "$R/docs/platform-gaps" "$HOME/.local" 2>/dev/null |
        grep -vE '/(check-lab-privacy\.py|device\.py|run-phone\.sh|phone-checks\.py)$|/gaps-out/20261222T1000|/classes/|M[0-9]-PREREGISTRATION' || true)
    [ -z "$found" ] || fail "$word is in $found"
    ok
done
fi
echo "lab phone paths: $passed checks passed"
