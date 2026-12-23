#!/usr/bin/env bash
# This computer's side of lab/private-dns on GitHub's runner: the address 10.153.53.1, which is the DNS lab's on its bridge
# (scripts/dnslab.sh), here on an interface of its own, and provider.py on its ports 53 and 853. Before the emulator starts,
# which is given that address as its network's resolver (-dns-server 10.153.53.1). It uses sudo and changes the machine's
# network settings, so it refuses to run anywhere but on a runner; the runner's end takes all of it away.
#
#   lab/private-dns/host.sh DIR       starts it; DIR holds the provider's log (provider.log), its mode (mode) and its errors
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
[ "${GITHUB_ACTIONS:-}" = true ] || { echo "refused: this is for GitHub's runner only" >&2; exit 2; }
DIR=${1:?usage: $0 DIR}
ADDRESS=10.153.53.1
mkdir -p "$DIR"
echo answer >"$DIR/mode"
: >"$DIR/provider.log"
sudo ip link add dnslab0 type dummy
sudo ip addr add "$ADDRESS/24" dev dnslab0
sudo ip link set dnslab0 up
sudo sysctl -q -w net.ipv4.ip_unprivileged_port_start=53
nohup python3 -I "$HERE/provider.py" serve --address "$ADDRESS" --mode-file "$DIR/mode" >"$DIR/provider.log" 2>"$DIR/provider.err" </dev/null &
for _ in $(seq 20); do
    grep -q ' ready ' "$DIR/provider.log" && break
    sleep 0.5
done
asked() { python3 -I "$ROOT/scripts/dnslab/dnsclient.py" "$@"; }
said() { # what is asked, what the answer must hold, the answer
    echo "$1: $3"
    [[ $3 == *"$2"* ]] || { echo "the lab's servers do not answer as they should" >&2; cat "$DIR/provider.err" >&2; exit 1; }
}
said "the provider's name, of the network's resolver" "a=$ADDRESS " "$(asked udp "$ADDRESS" 53 resolver.dnslab.test || true)"
said "a name of the lab's, of the provider" "a=10.53.0.44 " \
    "$(asked dot "$ADDRESS" 853 name-300.dnslab.test --sni resolver.dnslab.test --ca "$ROOT/scripts/dnslab/certs/ca.pem" || true)"
said "a name outside, by this computer's own resolver" "rcode=NOERROR a=" "$(asked udp "$ADDRESS" 53 connectivitycheck.gstatic.com || true)"
