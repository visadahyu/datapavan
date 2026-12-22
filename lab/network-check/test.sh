#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The network-check lab's own tests: the box with a clock of its own (test_box.py, a second), then the lab for real,
# mode by mode, with its confounders, its isolation and its ending (test_modes.py, about a minute). They need no
# root, no download and no network: a user namespace, iproute2, nftables, OpenSSL and Python 3.
#
#   lab/network-check/test.sh [unittest's arguments for test_modes.py]     LAB_AT_ONCE=4 labs side by side
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export PATH="$PATH:/usr/sbin:/sbin"

if ! probe=$(unshare --user --map-root-user --net --mount sh -c 'nft list ruleset && ip link set lo up' 2>&1); then
    echo "no network lab here (a user namespace with nftables): $probe" >&2
    exit 1
fi
python3 -I "$HERE/test_box.py"
python3 -I "$HERE/test_modes.py" "$@"
