#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The network-check lab's map (lab/network-check/lab.sh): its links, its servers' addresses and its names.

Every address is from the ranges set aside for documentation (RFC 5737, RFC 3849) and every name is under .test
(RFC 6761), so nothing here can be a real host's, even if it were ever sent outside.

    client --- access --- box --- server

The access router carries the confounders (loss, delay, a capped link), the box the blocking. lab.sh reads them:

    python3 -I labmap.py links | addresses | server-nets | quic-addresses"""

import sys

# link: (left end, right end, IPv4 prefix length, left IPv4, right IPv4, left IPv6, right IPv6); IPv6 is /64
LINKS = [
    ("client", "access", 25, "192.0.2.2", "192.0.2.1", "2001:db8:1::2", "2001:db8:1::1"),
    ("access", "box", 30, "192.0.2.129", "192.0.2.130", "2001:db8:a::1", "2001:db8:a::2"),
    ("box", "server", 30, "192.0.2.133", "192.0.2.134", "2001:db8:b::1", "2001:db8:b::2"),
]
# The client's own link, and the access router's address towards the box, which stands for the client behind --nat.
CLIENT_NETS = ("192.0.2.0/25", "192.0.2.129/32", "2001:db8:1::/64", "2001:db8:a::1/128")
SERVER_NETS = ("198.51.100.0/24", "203.0.113.0/24", "2001:db8:2::/64", "2001:db8:3::/64")

# host: (IPv4, IPv6). a and b are two servers of one range; c is in another range; page is where forged answers
# point; net is the network's own resolver and out a resolver elsewhere.
HOSTS = {
    "a": ("198.51.100.10", "2001:db8:2::10"),
    "b": ("198.51.100.20", "2001:db8:2::20"),
    "c": ("203.0.113.10", "2001:db8:3::10"),
    "page": ("203.0.113.80", "2001:db8:3::80"),
    "net": ("198.51.100.53", "2001:db8:2::53"),
    "out": ("203.0.113.53", "2001:db8:3::53"),
}
DOMAIN = "lab.test"
ORDINARY = "ordinary.lab.test"
LISTED = "listed.lab.test"
# Names that do not exist: the resolvers answer NXDOMAIN.
MISSING = "missing.lab.test"
WWW_MISSING = "www.missing.lab.test"
RESOLVER = "resolver.lab.test"
ZONE = {ORDINARY: "a", LISTED: "a", "page.lab.test": "page", RESOLVER: "out"}
# Each resolver answers this name with its own address, so that a client can see which one answered.
WHOAMI = "whoami.lab.test"

TLS_PORTS = (443, 8443)
HTTP_PORT = 80
DNS_PORT = 53
# Port 443 is the QUIC server's (client/src/bin/lab-peer.rs), which echoes what is no QUIC; 5000 is an echo alone.
UDP_PORTS = (443, 5000)
QUIC_HOSTS = ("a", "b", "c")


def address(host, family):
    return HOSTS[host][0 if family == 4 else 1]


def main():
    if sys.argv[1:] == ["links"]:
        for link in LINKS:
            print(*link)
    elif sys.argv[1:] == ["addresses"]:
        for four, six in HOSTS.values():
            print(four, six)
    elif sys.argv[1:] == ["quic-addresses"]:
        print(*(address for host in QUIC_HOSTS for address in HOSTS[host]))
    elif sys.argv[1:] == ["server-nets"]:
        print(*SERVER_NETS, sep="\n")
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
