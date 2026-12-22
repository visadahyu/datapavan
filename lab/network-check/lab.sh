#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The network-check lab: a client, an access router, a middle box and servers, each in a network namespace of its own,
# with no way to the host's network or beyond. It raises them, runs one command in the client's place and removes
# everything, however it ends. No root, no download: user namespaces, iproute2, nftables, Python and OpenSSL.
#
#   lab/network-check/lab.sh [OPTION ...] -- COMMAND [ARGUMENT ...]
#
#   --policy FILE   what the box does (modes/*.json; default modes/pass.json)
#   --down NETEM    a confounder at the access router towards the client, in tc netem's own words: loss, delay, a
#   --up NETEM      capped link ("delay 40ms loss 2% rate 2mbit limit 50 seed 7"); --up towards the servers. "tbf ..."
#                   makes it tc's shaper instead
#   --mtu N         the access router passes no packet larger than N and says so to its sender (1280 or more)
#   --mute          it does not say so: the messages are lost (with --mtu)
#   --nat UDP TCP   it translates the client's addresses, and forgets a silent UDP exchange after UDP seconds and a
#                   silent connection after TCP seconds
#   --split         it answers every TCP connection itself and opens another to the server (relay.py)
#   --out DIR       leaves there box.jsonl (what the box did) and witness-*.jsonl (what crossed the client's, the box's
#                   and the server's interfaces)
#
# The QUIC server is built beforehand (cargo build --release in client/); LAB_PEER names it elsewhere.
# The command finds LAB_CA (the lab's throwaway authority) and LAB_CERTIFICATE (its servers') in its environment, and the lab's resolver in
# /etc/resolv.conf; LAB_BOX is the box's process, which reads the policy in LAB_POLICY anew at a SIGHUP. Exit: the
# command's own; 97 when the lab did not come up; 98 when a part of it ended early or the
# box or a witness lost packets, so that the run says nothing.
#
# Nothing is made on the host: the namespaces, the interfaces, the rules and the files are inside one user, mount and
# process namespace, which ends with its first process, and that ends with this script (even by SIGKILL). /run is
# hidden from the command, so the host's service sockets (a resolver's, Docker's) are out of its reach too, and so are
# the devices on its USB. Three things are the host's all the same: the user's own files, /tmp and /dev/shm are there
# to read and write; the rest of /dev and /sys are seen; and a kernel module the lab was the first to use stays loaded.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PATH="$PATH:/usr/sbin:/sbin"
usage() { sed -n '7,27s/^# \{0,1\}//p' "$HERE/lab.sh" >&2; exit 2; }

if [ "${1:-}" != --inside ]; then
    policy="$HERE/modes/pass.json" down="" up="" out="" access=""
    while [ $# -gt 0 ]; do
        case "$1" in
            --policy) policy="${2:?}"; shift 2 ;;
            --down) down="${2:?}"; shift 2 ;;
            --up) up="${2:?}"; shift 2 ;;
            --mtu) access+=" mtu ${2:?}"; shift 2 ;;
            --mute) access+=" mute"; shift ;;
            --nat) access+=" nat ${2:?} ${3:?}"; shift 3 ;;
            --split) access+=" split"; shift ;;
            --out) out="${2:?}"; shift 2 ;;
            --) shift; break ;;
            *) usage ;;
        esac
    done
    [ $# -gt 0 ] || usage
    policy="$(realpath -e "$policy")"
    if [ -n "$out" ]; then mkdir -p "$out"; out="$(realpath -e "$out")"; fi
    peer="${LAB_PEER:-${CARGO_TARGET_DIR:-$HERE/client/target}/release/lab-peer}"
    [ -x "$peer" ] || { echo "the QUIC server is not built: cargo build --release --locked, in $HERE/client" >&2; exit 97; }
    export LAB_PEER="$peer"
    inside=""
    trap '[ -z "$inside" ] || kill -KILL "$inside" 2>/dev/null || true' EXIT
    trap 'exit 143' TERM
    trap 'exit 130' INT
    trap 'exit 129' HUP
    setpriv --pdeathsig KILL unshare --user --map-root-user --net --mount --pid --fork --kill-child --mount-proc \
        --propagation private bash "$HERE/lab.sh" --inside "$policy" "$down" "$up" "$out" "$access" "$@" <&0 &
    inside=$!
    status=0
    wait "$inside" || status=$?
    inside=""
    exit "$status"
fi

shift
policy=$1 down=$2 up=$3 out=$4 access=$5
shift 5
failed() { echo "the lab did not come up: $*" >&2; exit 97; }
trap 'failed "line $LINENO"' ERR
trap 'exit 143' TERM

mount -t tmpfs lab /run
mkdir -p /run/netns /run/lab/etc /run/lab/log
work=/run/lab
# No phone on this computer's USB can be opened from the lab, whatever runs in it (an adb server of the lab's own would).
[ ! -d /dev/bus/usb ] || mount -t tmpfs -o ro none /dev/bus/usb
[ -n "$out" ] || out=$work/log
rm -f "$out"/box.jsonl* "$out"/witness-*.jsonl*
in_ns() { local ns=$1; shift; nsenter --net="/run/netns/$ns" -- "$@"; }

for ns in client access box server; do
    ip netns add "$ns"
    ip -n "$ns" link set lo up
    # No waiting for duplicate addresses, and no address of the kernel's own making.
    in_ns "$ns" sysctl -qw net.ipv6.conf.all.accept_dad=0 net.ipv6.conf.default.accept_dad=0 \
        net.ipv6.conf.default.accept_ra=0
done
# The routers answer every packet they have no route for, not only the first in a while.
for ns in access box; do
    in_ns "$ns" sysctl -qw net.ipv4.ip_forward=1 net.ipv6.conf.all.forwarding=1 net.ipv4.icmp_ratelimit=0 \
        net.ipv6.icmp.ratelimit=0
done
# The queue before any link: from the first packet nothing crosses the box but through it. With no program at the
# queue, or a full one, the kernel drops.
in_ns box nft -f - <<'NFT'
table inet box {
    chain forward {
        type filter hook forward priority 0; policy drop;
        queue num 0
    }
}
NFT

python3 -I "$HERE/labmap.py" links >"$work/links"
number=0
while read -r left right prefix left4 right4 left6 right6; do
    number=$((number + 1))
    left_mac=02:00:00:00:0$number:01 right_mac=02:00:00:00:0$number:02
    ip link add "to-$right" netns "$left" address "$left_mac" type veth \
        peer name "to-$left" netns "$right" address "$right_mac"
    # One segment a packet, as on a real link: loss, a rate and the box's counts are by packet.
    ip -n "$left" link set "to-$right" gso_max_segs 1
    ip -n "$right" link set "to-$left" gso_max_segs 1
    ip -n "$left" addr add "$left4/$prefix" dev "to-$right"
    ip -n "$right" addr add "$right4/$prefix" dev "to-$left"
    ip -n "$left" addr add "$left6/64" dev "to-$right" nodad
    ip -n "$right" addr add "$right6/64" dev "to-$left" nodad
    ip -n "$left" link set "to-$right" up
    ip -n "$right" link set "to-$left" up
    # Each end knows the other's link address from the start: no question for it is delayed or lost by a confounder.
    for address in "$right4" "$right6"; do
        ip -n "$left" neigh replace "$address" lladdr "$right_mac" dev "to-$right" nud permanent
    done
    for address in "$left4" "$left6"; do
        ip -n "$right" neigh replace "$address" lladdr "$left_mac" dev "to-$left" nud permanent
    done
    # Towards the servers: the client sends everything, as a phone does; the routers know the lab's own ranges only.
    if [ "$left" = client ]; then
        ip -n client route add default via "$right4"
        ip -n client -6 route add default via "$right6"
        client4=$left4 client6=$left6
    else
        while read -r net; do ip -n "$left" route add "$net" via "$(case $net in *:*) echo "$right6" ;; *) echo "$right4" ;; esac)"
        done < <(python3 -I "$HERE/labmap.py" server-nets)
        ip -n "$right" route add "${client4%.*}.0/25" via "$left4"
        ip -n "$right" route add "${client6%::*}::/64" via "$left6"
        # The access router's own address too: its messages, and what it sends in the client's name, are answered.
        [ "$right" != server ] || ip -n server route add "$access4" via "$left4"
        [ "$right" != server ] || ip -n server route add "$access6" via "$left6"
        access4=$left4 access6=$left6
    fi
done <"$work/links"
# Ping sockets for the client, as every Android app has them.
in_ns client sysctl -qw net.ipv4.ping_group_range="0 0"
while read -r four six; do
    ip -n server addr add "$four/32" dev lo
    ip -n server addr add "$six/128" dev lo nodad
done < <(python3 -I "$HERE/labmap.py" addresses)

# The words go to tc unquoted, one by one.
set -f
link_words() { case "$1" in tbf\ *) echo "$1" ;; *) echo "netem $1" ;; esac; }
[ -z "$down" ] || ip netns exec access tc qdisc add dev to-client root $(link_words "$down")
[ -z "$up" ] || ip netns exec access tc qdisc add dev to-box root $(link_words "$up")
set +f

# The access router's other ways of being a real one.
client_nets=("${client4%.*}.0/25" "${client6%::*}::/64")
split=""
read -ra words <<<"$access"
while [ ${#words[@]} -gt 0 ]; do
    case "${words[0]}" in
        mtu)
            # On its routes, so that the box's link stays as it was. "lock": also what it forwards is held to it.
            while read -r to via; do
                in_ns access ip route del "$to" $via
                in_ns access ip route add "$to" $via mtu lock "${words[1]}"
            done < <(for net in "${client_nets[@]}"; do echo "$net dev to-client"; done
                python3 -I "$HERE/labmap.py" server-nets | while read -r net; do
                    echo "$net via $(ip -n access route get "${net%%/*}" | sed -n 's/.* via \([^ ]*\) .*/\1/p')"; done)
            words=("${words[@]:2}") ;;
        mute)
            in_ns access nft 'table inet mute { chain output { type filter hook output priority 0;
                icmp type destination-unreachable icmp code frag-needed drop; icmpv6 type packet-too-big drop; }; }'
            words=("${words[@]:1}") ;;
        nat)
            in_ns access nft 'table inet nat { chain out { type nat hook postrouting priority 100;
                oifname "to-box" masquerade; }; }'
            in_ns access nft 'table inet filter { chain forward { type filter hook forward priority 0;
                ct state invalid drop; iifname "to-box" ct state new drop; }; }'
            in_ns access sysctl -qw net.netfilter.nf_conntrack_udp_timeout="${words[1]}" \
                net.netfilter.nf_conntrack_udp_timeout_stream="${words[1]}" \
                net.netfilter.nf_conntrack_tcp_timeout_established="${words[2]}" \
                net.netfilter.nf_conntrack_tcp_loose=0
            words=("${words[@]:3}") ;;
        split)
            in_ns access nft 'table inet split { chain in { type nat hook prerouting priority -100;
                iifname "to-client" meta l4proto tcp redirect to :3128; }; }'
            split=1
            words=("${words[@]:1}") ;;
    esac
done

openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -days 2 -subj "/CN=lab.test throwaway" \
    -addext "basicConstraints=critical,CA:TRUE" -addext "keyUsage=critical,keyCertSign" -keyout "$work/ca.key" -out "$work/ca.pem" 2>"$work/openssl"
openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -days 2 -subj "/CN=lab.test" \
    -addext "subjectAltName=DNS:*.lab.test" -addext "basicConstraints=critical,CA:FALSE" \
    -CA "$work/ca.pem" -CAkey "$work/ca.key" -keyout "$work/server.key" -out "$work/server.pem" 2>>"$work/openssl"

parts=()
start() { # start READY-FILE COMMAND...
    local ready=$1
    shift
    "$@" &
    parts+=($!)
    for _ in $(seq 200); do
        [ ! -e "$ready" ] || { rm -f "$ready"; return 0; }
        kill -0 "${parts[-1]}" 2>/dev/null || break
        sleep 0.02
    done
    failed "$*"
}
start "$work/servers.ready" nsenter --net=/run/netns/server python3 -I "$HERE/servers.py" "$work" "$work/servers.ready"
start "$work/quic.ready" nsenter --net=/run/netns/server "$LAB_PEER" serve "$work/server.pem" "$work/server.key" \
    "$work/quic.ready" $(python3 -I "$HERE/labmap.py" quic-addresses)
[ -z "$split" ] || start "$work/relay.ready" nsenter --net=/run/netns/access python3 -I "$HERE/relay.py" 3128 "$work/relay.ready"
servers=${#parts[@]}
cp "$policy" "$work/policy.json"
start "$out/box.jsonl.ready" nsenter --net=/run/netns/box python3 -I "$HERE/box.py" "$work/policy.json" "$out/box.jsonl"
box=${parts[-1]}
if [ "$out" != "$work/log" ]; then
    for tap in client=to-access "box client-side=to-access server-side=to-server" server=to-box; do
        ns=${tap%%[= ]*}
        points=${tap#box }
        # shellcheck disable=SC2086
        start "$out/witness-$ns.jsonl.ready" nsenter --net="/run/netns/$ns" python3 -I "$HERE/witness.py" \
            "$out/witness-$ns.jsonl" $points
    done
fi

# What the command sees of the host's name service: the lab's resolver and nothing else.
echo "nameserver $(python3 -I "$HERE/labmap.py" addresses | sed -n 5p | cut -d' ' -f1)" >"$work/etc/resolv.conf"
echo "hosts: files dns" >"$work/etc/nsswitch.conf"
printf '127.0.0.1 localhost\n::1 localhost\n' >"$work/etc/hosts"
for file in resolv.conf nsswitch.conf hosts; do
    target="$(readlink -m "/etc/$file")"
    case "$target" in /run/*) mkdir -p "${target%/*}"; : >"$target" ;; esac
    [ ! -e "$target" ] || mount --bind "$work/etc/$file" "$target"
done

trap - ERR
status=0
LAB_CA="$work/ca.pem" LAB_CERTIFICATE="$work/server.pem" LAB_POLICY="$work/policy.json" LAB_BOX=$box \
    nsenter --net=/run/netns/client -- "$@" || status=$?

# Both ends fall silent, then what is still under way arrives, so that no packet is between two witnesses at the end.
for ns in client server; do
    in_ns "$ns" nft 'table inet end { chain output { type filter hook output priority 0; policy drop; }; }'
done
sleep 0.3
void=""
for part in "${parts[@]}"; do kill -0 "$part" 2>/dev/null || void="a part of the lab ended early"; done
for part in "${parts[@]:$servers}"; do kill -TERM "$part" 2>/dev/null || true; done
for part in "${parts[@]:$servers}"; do wait "$part" || void="a part of the lab ended with an error"; done
for log in "$out"/box.jsonl "$out"/witness-*.jsonl; do
    [ -e "$log" ] || continue
    if tail -n 1 "$log" | grep -E '"(lost|missed)": [1-9]' >/dev/null; then
        void="packets were lost by the box or a witness"
    fi
done
if [ -n "$void" ]; then
    echo "the run says nothing: $void" >&2
    exit 98
fi
exit "$status"
