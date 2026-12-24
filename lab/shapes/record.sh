#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The shapes lab's sessions inside Datapavan Advanced's tunnel (lab/shapes/README.md), on one emulator of the run's own: the sender plays,
# the engine's own packet trace is kept for each session, each is labelled from its log and that trace, scored, and set beside the
# emulator's capture, second by second.
#
#   lab/build-advanced.sh --lab-trace                    first: Advanced's debug build with the lab's traces, some minutes
#   lab/shapes/record.sh API [SECONDS [CLASS...]]        by default 300 seconds of every class
#   lab/shapes/record.sh --finish FOLDER                 a run that broke off (a crash, a loss of power): what it left running is ended, and what it
#                                                        played is labelled, compared and told as at any run's end
#
# VIA=direct (the default) | wireguard | chain: where the sender's traffic goes: straight on; through Datapavan's own WireGuard tunnel to
#   the lab's peer in Docker (image datapavan-wglab-peer, built already, never fetched); or through a tool on the phone, the lab's own test tool.
# LINK=uplink-800 | uplink-500 | stall | loss-10 | loss-30: a worse link, link.py's levels (`link.py levels`), proposed and not registered;
#   by default then the classes the level is for, and no others.
# OVER=tcp | tls: the datagrams moved to a connection. SCREEN=off: the screen turned off before each session begins (not tried on Android yet).
# POOL=trial (the default) | training | heldout: what the sessions are for. The last two are recorded from a set's list alone (sets.py), by night.py, which
#   gives ROWS, the rows of this run, and the set's own copy of the tools and builds; held-out ones not before their REGISTRATION either. So no session
#   of theirs is played twice for want of another SEED, and none is missing unsaid.
#   study: the situations of the microphone's study (situations.py) in place of classes, by their sessions' names: `POOL=study record.sh 34 1 c01-a34-1`; study.sh
#   says what is done otherwise.
# SESSIONS=1 a class, from SEED=1 on, for trials.
# ADVANCED_APK: another build of Advanced than android/app/build-advanced/outputs/apk/debug/app-debug.apk, with its record beside it.
# ADB_PORT (5580, and the one after it) and PEER_PORT (18850, and the four after it) move its ports, for two at once; CORES, as "0-5", keeps the
# emulator to those CPUs; AWAKE=1 has the sender hold a wake lock. FLOOR_GB=50 of the disk stay free, or the run ends.
#
# Each run makes a folder of its own, build/shapes-record/apiAPI-TIME-PORT, which its first line names. A session counts only where the phone's state and
# the engine's were the same at both ends, its flows went the way asked, and its trace holds every packet; else it is played once more, and
# what the first try left stays in broken/, and what Android's own log said of the lab's apps meanwhile in logs/. A build without the trace, or packets
# that are not under the sender's UID, end the run. Whatever breaks, what was played is labelled. The last line says PASS or not: PASS means that every session was whole, and that what the engine counted is what left the
# phone and came to it (with LINK, that the two could be compared).
. "$(dirname "${BASH_SOURCE[0]}")/emulator.sh" || exit 1
FINISH=''
if [ "${1:-}" = --finish ]; then
    [ $# -eq 2 ] || usage
    FINISH=$(realpath -- "$2") && [ -f "$FINISH/how" ] && [ "$(sed -n 's/^KIND=//p' "$FINISH/how")" = shapes-record ] || refuse "$2 is no run of this script's"
    [ ! -f "$FINISH/ended" ] || { echo "$FINISH ended already"; exit 0; }
    ! runs_still "$FINISH" || refuse "$FINISH runs still"
    told() { sed -n "s/^$1=//p" "$FINISH/how" | tail -1; }
    set -- "$(told API)"
    P=$(told P) PEER=$(told PEER) VIA=$(told VIA) POOL=$(told POOL) LINK='' SCREEN='' OVER=''
fi
[[ ${1:-} =~ ^[0-9]+$ ]] && [[ ${2:-300} =~ ^[1-9][0-9]*$ ]] || usage
API=$1 SECONDS_EACH=${2:-300} KIND=shapes-record AROUND=90; shift; [ $# -eq 0 ] || shift
CLASSES=("$@"); [ $# -gt 0 ] || CLASSES=(all)
VIA=${VIA:-direct} LINK=${LINK:-} POOL=${POOL:-trial}
ADVANCED=org.visadahyu.datapavan.advanced
SERVICE=$ADVANCED/org.visadahyu.datapavan.network.NetworkVpnService
TESTTOOL=org.visadahyu.datapavan.testtool TOOL_PORT=10870
IMAGE=datapavan-wglab-peer WG=$((PEER + 4)) MTU=1420
APK=${ADVANCED_APK:-$R/android/app/build-advanced/outputs/apk/debug/app-debug.apk}
SENDER_UID='' ADVANCED_UID='' DEVICE='' LINKED='' WGLAB=''

case $VIA in direct) WAY=direct ;; wireguard) WAY=tunnel:1 REACH=10.77.0.1 ;; chain) WAY=tool ;; *) usage ;; esac
case ${OVER:-} in '' | tcp | tls) ;; *) usage ;; esac
case ${SCREEN:-on} in on | off) ;; *) usage ;; esac
case $POOL in trial | training | heldout | study) ;; *) refuse "POOL=$POOL: trial, training, heldout or study" ;; esac
[ "$POOL" != study ] || [ "$VIA$LINK${OVER:-}${SCREEN:-}" = direct ] || refuse "a session of the study says its own way, link and screen"
if [ "$POOL" != trial ] && [ "$POOL" != study ] && [ -z "$FINISH" ]; then
    [ -n "${ROWS:-}" ] && [ -n "$FROZEN" ] || refuse "$POOL sessions are recorded from a set's list, by night.py: a seed typed by hand plays one twice"
    [ "$POOL" = training ] || python3 -I "$TOOL/shapes.py" rules --registration "${REGISTRATION:-none}" >/dev/null 2>&1 || refuse "a held-out session waits for its registration (REGISTRATION)"
fi
if [ -n "${ROWS:-}" ]; then
    [ -s "$ROWS" ] && ! awk -F'\t' -v api="$API" -v via="$VIA" '$8 != api || $9 != via { bad = 1 } END { exit !bad }' "$ROWS" || refuse "$ROWS holds no rows, or some of another version or way"
elif [ -n "$LINK" ]; then
    fitting=$(python3 -I "$TOOL/link.py" classes "$LINK" $([ "$VIA" != wireguard ] || echo --wireguard) 2>/dev/null) || refuse "LINK=$LINK is no level of link.py"
    [ "${CLASSES[*]}" != all ] || mapfile -t CLASSES <<<"$fitting"
    for class in "${CLASSES[@]}"; do grep -qxF "$class" <<<"$fitting" || refuse "LINK=$LINK is not for $class, but for: $(paste -sd' ' <<<"$fitting")"; done
fi
if [ -z "$FINISH" ]; then
[ -f "$APK" ] && [ -f "$APK.built-from" ] || refuse "no Advanced with a record at $APK: lab/build-advanced.sh --lab-trace"
[ "$(sed -n 's/^apk_sha256 //p' "$APK.built-from")" = "$(sha256sum "$APK" | cut -d' ' -f1)" ] || refuse "$APK is not the build its record names"
grep -qx "lab_trace yes" "$APK.built-from" || refuse "$APK was built without the lab's traces: lab/build-advanced.sh --lab-trace"
[ "$POOL" = trial ] || [ "$POOL" = study ] && [ -z "${ROWS:-}" ] || grep -qx "dirty no" "$APK.built-from" || refuse "$APK was built from changes no commit holds: no $POOL session with it"
if [ "$VIA" = wireguard ]; then
    timeout 20 docker image inspect "$IMAGE" >/dev/null 2>&1 || refuse "no image $IMAGE in Docker: scripts/wglab.sh builds it (it fetches packages)"
    [ -n "$FAKE" ] || [ -d /sys/module/wireguard ] || refuse "the wireguard module is not loaded on this computer"
fi
fi

# ---- Asking the phone.

net() { a shell dumpsys activity service "$SERVICE" "$@" 2>/dev/null | tr -d '\r' | sed 's/^ *//'; }
packets() { net lab-packets "$@" | grep -m1 -E '^lab-(usage lab-)?packets '; }
uid_of() { a shell pm list packages -U "$1" 2>/dev/null | tr -d '\r' | sed -n "s/^package:${1//./\\.} uid:\([0-9]*\)$/\1/p"; }
# Words for Android's shell that hold keys or a password, on its standard input and never in a file of the run.
feed() { mine && timeout -k 5 60 "$SDK/platform-tools/adb" -s "$S" "$@"; }

# The phone's state and the engine's, a line each, into the file $1.
read_state() {
    local networks dump
    networks=$(a shell dumpsys connectivity 2>/dev/null | tr -d '\r') && dump=$(net) && [ -n "$dump" ] || return 1
    {
        echo "uid_sender $(uid_of $SENDER)"
        echo "uid_advanced $(uid_of $ADVANCED)"
        sed -nE '/ni\{(VPN |\[type: VPN)/{/DISCONNECTED/d;/CONNECTED/!d;s/.*network\{([0-9]*)\}.*(OwnerUid|EstablishingAppUid): ([0-9]*).*/vpn \1 \3/p}' <<<"$networks"
        sed -nE '/ni\{(MOBILE|\[type: MOBILE)/{/DISCONNECTED/d;/CONNECTED/!d;s/.*network\{([0-9]*)\}.*/mobile \1/p}' <<<"$networks"
        sed -nE '/ni\{(MOBILE|\[type: MOBILE)/{/DISCONNECTED/d;/CONNECTED/!d;s/.*InterfaceName: ([a-z0-9_]*) .*/interface \1/p}' <<<"$networks"
        grep -E '^(running|routes-held|settings-held|counters-since|private-dns|always-on|mtu|chain-stored|tunnel) ' <<<"$dump"
        a shell dumpsys power 2>/dev/null | tr -d '\r' | grep -m1 -o 'mWakefulness=[A-Za-z]*'
        echo "doze $(a shell dumpsys deviceidle get deep 2>/dev/null | tr -d '\r') $(a shell dumpsys deviceidle get light 2>/dev/null | tr -d '\r')"
        echo "clock $(a shell date +%s 2>/dev/null | tr -d '\r') $(date +%s)"
        echo "socket_room $(a shell cat /proc/sys/net/core/wmem_default 2>/dev/null | tr -d '\r')"
    } >"$1"
}
# What must be so at each end of a session ($2: Awake, or where its screen was turned off `Asleep|Dozing`), and what must not have changed between the
# two. Says in words what is not.
right_state() {
    local want
    for want in "uid_sender $SENDER_UID" "uid_advanced $ADVANCED_UID" "running true" "routes-held false"; do
        grep -qxF "$want" "$1" || { echo "not '$want'"; return 1; }
    done
    grep -qxE "mWakefulness=($2)" "$1" || { echo "not 'mWakefulness=$2'"; return 1; }
    grep -qE "^vpn [0-9]+ $ADVANCED_UID$" "$1" || { echo "no VPN of Advanced's"; return 1; }
    grep -q '^mobile ' "$1" || { echo "no mobile data"; return 1; }
}
KEPT='^(vpn|mobile|interface|counters-since|doze) '
same_state() { [ "$(grep -E "$KEPT" "$1")" = "$(grep -E "$KEPT" "$2")" ] || { echo "changed: $(diff <(grep -E "$KEPT" "$1") <(grep -E "$KEPT" "$2") | grep '^[<>]' | tr '\n' ' ')"; return 1; }; }

# ---- Advanced, and the sender's way.

tunnel_up() {
    local uid=$ADVANCED_UID vpn
    vpn=$(a shell dumpsys connectivity 2>/dev/null | tr -d '\r' | grep -E 'ni\{(VPN |\[type: VPN)' | grep -v DISCONNECTED | grep CONNECTED) || return 1
    grep -qE "(OwnerUid|EstablishingAppUid): $uid[] ]" <<<"$vpn"
}
end() { note "$*"; exit 1; }
# The lab's own tool on the phone, a set's own or built anew, for a run that sends through it.
take_tool() {
    if [ -n "$FROZEN" ]; then cp "$FROZEN/test-tool.apk" "$W/" || refuse "no test tool in $FROZEN"
    else { [ -n "$FAKE" ] || "$R/scripts/test-tool/build.sh" >/dev/null; } && cp "$R/build/test-tool/test-tool.apk" "$W/" || refuse "the test tool was not built"; fi
}

install_all() {
    install_app "$W/shapes-app.apk" "the sender"
    install_app "$W/advanced.apk" "Advanced"
    [ "$VIA" != chain ] || install_app "$W/test-tool.apk" "the test tool"
    SENDER_UID=$(uid_of $SENDER) ADVANCED_UID=$(uid_of $ADVANCED)
    [ -n "$SENDER_UID" ] && [ -n "$ADVANCED_UID" ] && [ "$SENDER_UID" != "$ADVANCED_UID" ] || end "Android gives no UID for the sender or Advanced"
    note "the sender is UID $SENDER_UID, Advanced $ADVANCED_UID"
    echo "SENDER_UID=$SENDER_UID" >>"$W/how"
}
# The consent as the user's tap gives it, onboarding seen and ADR 0047's switch off, which leaves the lock open: by files of the debug build,
# as scripts/adb-ui.sh's profile_off and setup_done write them.
ready_advanced() {
    local told=wait-for-broadcast-idle home=/data/data/$ADVANCED/no_backup
    for _ in $(seq 10); do
        a shell appops set $ADVANCED ACTIVATE_VPN allow >/dev/null 2>&1
        ! a shell appops get $ADVANCED ACTIVATE_VPN 2>/dev/null | grep -q 'ACTIVATE_VPN: allow' || break
        sleep 1
    done
    # An app that is told installed while its own tunnel is up is cut off from every answer (adb-ui.sh, install_told).
    [ "$API" -lt 34 ] || told=wait-for-broadcast-barrier
    LIMIT=90 a shell am $told >/dev/null 2>&1 || note "Android did not say that it had told the apps of the installs"
    a shell am force-stop $ADVANCED
    a shell run-as $ADVANCED sh -c "'mkdir -p $home && printf off >$home/profile && echo seen=what,profile,retention,tool,start >$home/setup && echo summary=off >>$home/setup'" >/dev/null 2>&1
}
start_tunnel() {
    local try
    for try in 1 2 3; do
        LIMIT=60 a shell am start -n $ADVANCED/org.visadahyu.datapavan.network.MainActivity --ez start true >>"$W/starts.txt" 2>&1
        for _ in $(seq "$BEGIN"); do
            ! tunnel_up || return 0
            alive || return 1
            sleep 1
        done
        a shell am force-stop $ADVANCED
    done
    return 1
}

in_peer() { timeout 30 docker exec -i "$WGLAB" "$@"; }
# The lab's kernel WireGuard peer in a container of the run's own, its one port on this computer's loopback; its key and the phone's are made now.
start_wireguard() {
    local private
    WGLAB=shapes-$STAMP-$$
    echo "WGLAB=$WGLAB" >>"$W/how"
    timeout 60 docker run -d --rm --pull never --init --name "$WGLAB" --cap-add NET_ADMIN --sysctl net.ipv6.conf.all.disable_ipv6=0 \
        --sysctl net.ipv6.conf.default.disable_ipv6=0 -p "127.0.0.1:$WG:51820/udp" "$IMAGE" >/dev/null 2>"$W/docker.txt" || return 1
    for _ in $(seq 30); do ! in_peer test -e /run/wglab/ready 2>/dev/null || break; sleep 1; done
    private=$(in_peer wg genkey) && in_peer wg set wg0 peer "$(in_peer wg pubkey <<<"$private")" allowed-ips 10.77.0.2/32 || return 1
    WG_CONFIG=$(printf '[Interface]\nPrivateKey = %s\nAddress = 10.77.0.2/32\nDNS = 10.77.0.1\nMTU = %s\n[Peer]\nPublicKey = %s\nAllowedIPs = 0.0.0.0/0\nEndpoint = 10.0.2.2:%s\n' \
        "$private" "$MTU" "$(in_peer wg show wg0 public-key)" "$WG")
    mkdir "$W/tls" && python3 -I "$TOOL/peer.py" --tls "$W/tls" --make-tls
}
clean_up() { [ -z "$WGLAB" ] || timeout 60 docker rm -f "$WGLAB" "$WGLAB-peer" >/dev/null 2>&1; }
# Through the tunnel the sender's peer stands behind the lab's, in its network, with nothing of its own but the tools and the run's folders.
[ "$VIA" != wireguard ] || run_peer() {
    exec docker run --rm --pull never --init --name "$WGLAB-peer" --network "container:$WGLAB" --cap-drop ALL --security-opt no-new-privileges --read-only \
        --user "$(id -u):$(id -g)" -v "$TOOL:/shapes:ro" -v "$W/plans:/plans:ro" -v "$W/tls:/tls:ro" -v "$W/sessions:/out" --entrypoint python3 "$IMAGE" \
        -I -B /shapes/peer.py --plans /plans --out /out --bind "$REACH" --port "$PEER" --tls /tls
}
chain_on() {
    grep -qx "chain on" <<<"$(net chain 127.0.0.1 $TOOL_PORT "${CHAIN[@]}")" && grep -qE '^known-apps-handed [1-9]' <<<"$(net known-apps-hand on)"
}
# A tunnel that went down is started again, three times at the most without a whole session between. Its WireGuard configuration is kept by Advanced,
# the chain is not.
MENDS=0
mend_tunnel() {
    # A phone that does not answer says nothing of its tunnel.
    a shell true >/dev/null 2>&1 && [ "$MENDS" -lt 3 ] && ! tunnel_up || return 0
    MENDS=$((MENDS + 1))
    note "Advanced's tunnel is down: started again"
    start_tunnel && { [ "$VIA" != chain ] || chain_on; }
}
set_way() {
    local answer password
    case $VIA in
        wireguard)
            feed shell run-as $ADVANCED sh -c "'mkdir -p files && cat >files/shapes.conf'" <<<"$WG_CONFIG"
            answer=$(net tunnel-store-add shapes.conf - - | grep -m1 -E '^tunnel-store-(added|refused)')
            a shell run-as $ADVANCED rm -f files/shapes.conf
            [ "$answer" = "tunnel-store-added 1" ] || end "the tunnel's configuration was not kept: ${answer:-no answer}"
            grep -qx "tunnel-store-routed $SENDER 1" <<<"$(net tunnel-store-route $SENDER 1)" || end "the sender was not sent through the tunnel"
            ;;
        chain)
            password=$(python3 -I -c 'import secrets; print(secrets.token_urlsafe(15))')
            CHAIN=("$(uid_of $TESTTOOL)" udp "$SENDER_UID" datapavan "$password")
            a shell am start-foreground-service -n $TESTTOOL/.ToolService --ei port $TOOL_PORT --es user datapavan --es password "$password" >/dev/null 2>&1
            for _ in $(seq 20); do
                ! grep -q "^listening $TOOL_PORT" <<<"$(a logcat -d -v raw -s DatapavanTestTool:I 2>/dev/null | tr -d '\r')" || break
                sleep 1
            done
            chain_on || end "the chain did not turn on"
            ;;
    esac
}

# ---- A session: the state, the link, the trace.

# The commands `link.py $1` gives, in the phone's root shell; $2 the session.
link() {
    local what=$1 plan=$W/plans/$2.plan port=$PEER line words=() told
    [ "$VIA" != wireguard ] || port=$WG
    case $what in
        on | stop | go) words=("$plan" "$DEVICE" "$port") ;;
        lift) words=("$DEVICE") ;;
        off) words=("$DEVICE" "$port") ;;
    esac
    [ "$VIA" != wireguard ] || words+=(--wireguard)
    told=$(python3 -I "$TOOL/link.py" "$what" "$LINK" "${words[@]}" 2>&1) || { echo "$2 $what: $told" >>"$W/link.txt"; return 1; }
    while read -r line <&5; do
        # Its words go to su one by one: no line holds a quote.
        a shell su 0 $line >>"$W/link.txt" 2>&1 || { echo "$2 $what: failed: $line" >>"$W/link.txt"; return 1; }
    done 5<<<"$told"
    echo "$2 $what $(date -u +%T)" >>"$W/link.txt"
}
during() {
    [ -n "$LINK" ] || return 0
    local begun=$SECONDS what at
    while read -r what at <&4; do
        while [ $((SECONDS - begun)) -lt "$at" ]; do alive || return; sleep 1; done
        [ "$what" != lift ] || { echo "$1 $(a shell su 0 tc -s class show dev "$DEVICE" 2>/dev/null | tr -d '\r' | tr '\n' ' ')" >>"$W/link.txt"; }
        link "$what" "$1" || LINKED=failed
    done 4< <(python3 -I "$TOOL/link.py" times "$LINK" "$LASTS")
}

FILL='' EPOCH=''
# Why a session was not begun, for the run's words and for the ledger.
unready() { WHY="not played: $1"; [ -n "$HALT" ] || note "$name: $1"; return 1; }
before() {
    local name=$1 room answer why
    mkdir -p "$W/state" "$W/broken"
    read_state "$W/state/$name.before" || { unready "the state could not be read"; return 1; }
    why=$(right_state "$W/state/$name.before" Awake) || { unready "$why"; return 1; }
    # A file that came after its session was given up is not the next one's: the marks of a session's second try are those of its first.
    a shell run-as $ADVANCED sh -c "'rm -f no_backup/lab/packets-*.bin'" >/dev/null 2>&1
    DEVICE=$(sed -n 's/^interface //p' "$W/state/$name.before" | head -1)
    room=$(room_of "$name" 2>&1) || { unready "$room"; return 1; }
    if [ -n "$LINK" ]; then
        LINKED=''
        link off "$name" >/dev/null 2>&1
        link on "$name" || { HALT="the phone did not take the link's limits: $(tail -1 "$W/link.txt")"; unready "$HALT"; return 1; }
        LINKED=yes
    fi
    answer=$(packets start "${TRACED:-$SENDER_UID}" "$room")
    # No answer is adb's failure, and tried again; another answer is this build's, or this script's, and would be the same for every session.
    [ -n "$answer" ] || { unready "the trace's start was not answered"; return 1; }
    [ "$answer" = "lab-packets started $room" ] || { HALT="the trace was not started with room for $room: $answer"; unready "$HALT"; return 1; }
    answer=$(packets status)
    [[ $answer =~ ^lab-packets\ on\ ([0-9]+)\ $room\ ([0-9]+)\ [0-9]+$ ]] || { unready "the trace is not on: $answer"; return 1; }
    FILL=${BASH_REMATCH[1]} EPOCH=${BASH_REMATCH[2]}
}

room_of() { python3 -I "$TOOL/shapes.py" room "$W/plans/$1.plan"; }
# The ways the flows of the app $1 went.
ways_of() { net | sed -n "s/^flow-route $1 \([^ ]*\) [0-9]*$/\1/p" | sort -u | paste -sd' '; }
right_ways() {
    local ways
    ways=$(ways_of "$SENDER_UID")
    [ "$ways" = "$WAY" ] || { echo "its flows went ${ways:-no way}, not $WAY"; return 1; }
}

# Keeps the trace of the session $1 beside its log and says in words what is not as it should be; then the session is to be played again.
after() {
    local name=$1 why
    if why=$(take_trace "$name"); then MENDS=0; return 0; fi
    WHY="not kept: ${why:-its trace was not kept}"
    note "$name: ${WHY#not kept: }"
    [[ $why != "under UID "* ]] || HALT="$why"
    return 1
}
take_trace() {
    local name=$1 folder=$W/sessions/$1 status fill epoch others file='' size got='' why
    [ "$LINKED" != failed ] || { echo "the link's limits were not all taken"; return 1; }
    status=$(packets status)
    for _ in 1 2 3; do [ "$(packets stop)" != "lab-packets stopped" ] || break; sleep 1; done
    [[ $status =~ ^lab-packets\ on\ ([0-9]+)\ [0-9]+\ ([0-9]+)\ ([0-9]+)$ ]] || { echo "the trace did not run to the end: ${status:-no answer}"; return 1; }
    fill=${BASH_REMATCH[1]} epoch=${BASH_REMATCH[2]} others=${BASH_REMATCH[3]}
    printf '%s\t%s\t%s\t%s\t%s\t%s\n' "$name" "$FILL" "$fill" "$EPOCH" "$epoch" "$others" >>"$W/trace.tsv"
    # A greeting, two marks and the plan's own connection are in every session: fewer packets are another's.
    [ $((fill - FILL)) -ge 4 ] || { echo "under UID $SENDER_UID the engine counted $((fill - FILL)) packets, and $others of other apps: the wrong UID, or not in the tunnel"; return 1; }
    [ "$epoch" = "$EPOCH" ] || { echo "the engine started afresh"; return 1; }
    read_state "$W/state/$name.after" || { echo "the state after it could not be read"; return 1; }
    why=$(right_state "$W/state/$name.after" "$([ -n "$SCREEN" ] && echo 'Asleep|Dozing' || echo Awake)") && why=$(same_state "$W/state/$name.before" "$W/state/$name.after") || { echo "$why"; return 1; }
    right_ways "$name" || return 1
    [[ $(packets status) == "lab-packets off "* ]] || { echo "the trace did not stop"; return 1; }
    # Once: a stopped trace gives its file once. Its answer may be lost, so the file is looked for whatever it was.
    packets drain >>"$W/drains.txt"
    for _ in $(seq 30); do
        file=$(a shell run-as $ADVANCED ls no_backup/lab 2>/dev/null | tr -d '\r' | grep -xE 'packets-[0-9]+\.bin' | sort -t- -k2 -n | tail -1)
        [ -z "$file" ] || break
        sleep 1
    done
    [ -n "$file" ] || { echo "the trace's file did not come: $(tail -1 "$W/drains.txt")"; return 1; }
    size=$(a shell run-as $ADVANCED stat -c %s "no_backup/lab/$file" 2>/dev/null | tr -d '\r')
    for _ in 1 2 3; do
        a exec-out run-as $ADVANCED cat "no_backup/lab/$file" >"$folder/engine-0.bin" 2>/dev/null
        [ "$(stat -c %s "$folder/engine-0.bin")" != "$size" ] || { got=yes; break; }
        sleep 1
    done
    a shell run-as $ADVANCED rm -f "no_backup/lab/$file"
    [ -n "$got" ] || { echo "the trace's file was not read whole"; return 1; }
    why=$(python3 -I "$TOOL/shapes.py" head "$folder/engine-0.bin" 2>&1) || { echo "$why"; return 1; }
    [ "$(cut -f2 <<<"$why")" = 0 ] || { echo "its trace dropped $(cut -f2 <<<"$why") packets"; return 1; }
}
# The link's limits are off between sessions, whatever became of one.
put_back() { [ -z "$LINK" ] || [ -z "$LINKED" ] || link off "$1" || note "$1: the link's limits were not taken away"; }

# ---- The end.

before_stop() {
    bare shell dumpsys activity service "$SERVICE" lab-packets stop >/dev/null 2>&1
    bare shell dumpsys activity service "$SERVICE" 2>/dev/null | tr -d '\r' | sed 's/^ *//' | grep -E '^(running|counters|counters-since|mtu|tunnel|flow-route|lab-) ?' >"$W/advanced.txt"
}
label_all() {
    local folder done whole same link
    for folder in "$W"/sessions/*/; do
        [ -d "$folder" ] && [ ! -f "$folder/session.json" ] || continue
        rm -f "$folder/trace-0.bin"  # of a label that broke off
        link=$(awk -F'\t' -v name="$(basename "$folder")" '$1 == name && $3 != "-" { print $3 }' "$W/sessions.txt")
        label_one "${folder%/}" --trace "${folder}engine-0.bin" --uid "${SENDER_UID:-0}" --condition "via=$VIA" ${link:+--condition "link=$link"}
    done | tee -a "$W/labels.txt"
    mapfile -t done < <(labelled)
    if [ "${#done[@]}" -gt 0 ]; then
        timeout -k 5 1800 python3 -I "$TOOL/shapes.py" score "${done[@]}" >"$W/table.tsv" || note "no table"
        timeout -k 5 1800 python3 -I "$TOOL/shapes.py" beside "${done[@]}" --capture "$W/capture.pcap" --uid "$SENDER_UID" --port "$PEER" \
            $([ "$VIA" != wireguard ] || echo "--wireguard $WG") >"$W/beside.tsv" || note "the capture could not be read beside the traces"
    fi
    close_ledger
    whole=$WHOLE
    # On a worse link the two may differ, and be compared all the same.
    same=$(awk -F'\t' 'NR == FNR { any[$1] = $3 != "-"; next } FNR > 1 && ($NF == "same" || any[$1] && $NF !~ /^cannot be compared/)' "$W/sessions.txt" "$W/beside.tsv" 2>/dev/null | wc -l)
    SAME=$same
    [ ! -f "$W/beside.tsv" ] || awk -F'\t' 'NR > 1 { print $1 ": beside the capture: " $NF }' "$W/beside.tsv" | tee -a "$W/labels.txt"
    note "== ${#done[@]} of $PLANNED sessions fit the engine's trace, $whole of them whole, $same as the capture has them$(cut -f3 "$W/sessions.txt" | grep -qvx -- - && echo ' or told apart from it'); $W"
    [ "$whole" -eq "$PLANNED" ] && [ "$same" -eq "$PLANNED" ]
}

# Of the capture the numbers stay, in beside.tsv and each session's seconds.tsv; where one with its engine's trace has no label, could not be compared, or was told
# void by it, someone may look. A session without its engine's trace, cut by the run's end, has nothing to be compared.
SAME=0
no_need_of_capture() { [ "$SAME" -eq "$(find "$W/sessions" -name engine-0.bin | wc -l)" ]; }

MORE_PORTS=()
[ "$VIA" != wireguard ] || MORE_PORTS=("$WG")
[ "$POOL" != study ] || . "$TOOL/study.sh"

if [ -n "$FINISH" ]; then
    W=$FINISH API=$(how API) AVD=$(how AVD) STAMP=$(how STAMP) SENDER_UID=$(how SENDER_UID) WGLAB=$(how WGLAB) TOOL=$W/tools
    PLANNED=$(wc -l <"$W/sessions.txt") HALT="the run broke off"
    who $$ >"$W/owner"
    note "finished $(date -u +%FT%TZ), after it broke off"
    # Its emulator, its peer and its servers by the names no other has, its AVD and its folders of plans and of servers: never by a port.
    for name in "$AVD" "$W/plans" "$W/servers/"; do
        for signal in TERM KILL; do
            pkill "-$signal" -f -- "$name" 2>/dev/null && sleep 3
        done
    done
    clean_up
    if conclude; then exit 0; else exit 1; fi
fi

# From here on the shell has read all of this file: an edit of it changes no run.
{
prepare "${MORE_PORTS[@]}"
printf '%s\n' "VIA=$VIA" "POOL=$POOL" >>"$W/how"
echo "engine=$(sed -n 's/^commit //p' "$APK.built-from" | cut -c1-12)/$(sed -n 's/^apk_sha256 //p' "$APK.built-from" | cut -c1-16)" >>"$W/made.txt"
cp "$APK" "$W/advanced.apk" && cp "$APK.built-from" "$W/advanced.built-from" || refuse "no copy of $APK"
[ "$VIA" != chain ] || take_tool
note "via=$VIA link=${LINK:-none} pool=$POOL; Advanced: $(paste -sd' ' "$W/advanced.built-from")"
start_emulator
[ "$VIA" != wireguard ] || start_wireguard || end "the lab's WireGuard peer did not start: $(tail -1 "$W/docker.txt")"
install_all
screen
settle "$AT_FIRST" || end "Wi-Fi did not stay off, or mobile data did not come up: a capture would miss the sessions"
ready_advanced
start_tunnel || end "Advanced's tunnel did not come up"
steady_state() { cellular_alone && tunnel_up; }
mend() { mend_tunnel; }
set_way
start_peer || end "the peer did not start; see $W/peer.log"
play_all
exit 0
}
