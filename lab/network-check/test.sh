#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The network-check lab's own tests. They need no root and no network: a user namespace, iproute2, nftables, OpenSSL,
# Python 3 and Cargo (whose crates must be in its cache, or are fetched once).
#
#   lab/network-check/test.sh quick     the box with a clock of its own (test_box.py) and, for real, six modes, the
#                                       isolation from the host and the ending of a run
#   lab/network-check/test.sh [whole]   all of it: every mode, every confounder (test_modes.py)
#
#   LAB_AT_ONCE=6      labs side by side
#   CARGO_TARGET_DIR   where the QUIC server is built (default client/target)
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export PATH="$PATH:/usr/sbin:/sbin"

case "${1:-whole}" in
    quick) first=(Isolation Ending) second=(Modes.test_every_mode_has_a_test Modes.test_cut)
        for mode in pass combined portal name_reset_records address_silence; do second+=("Modes.test_battery_$mode"); done ;;
    whole) first=(Confounders Isolation Ending) second=(Modes) ;;
    *) sed -n '3,14s/^# \{0,1\}//p' "$0" >&2; exit 2 ;;
esac
if ! probe=$(unshare --user --map-root-user --net --mount sh -c 'nft list ruleset && ip link set lo up' 2>&1); then
    echo "no network lab here (a user namespace with nftables): $probe" >&2
    exit 1
fi
(cd "$HERE/client" && cargo build --release --locked --quiet)
python3 -I "$HERE/test_box.py"
# Two halves side by side; the first one's words are kept until it ends.
said="$(mktemp)"
trap 'rm -f "$said"' EXIT
python3 -I "$HERE/test_modes.py" "${first[@]}" >"$said" 2>&1 &
half=$!
failed=0
python3 -I "$HERE/test_modes.py" "${second[@]}" || failed=1
wait "$half" || failed=1
cat "$said"
exit "$failed"
