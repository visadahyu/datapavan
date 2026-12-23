#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The network-check lab's own tests. They need no root and no network: a user namespace, iproute2, nftables, OpenSSL,
# Python 3 and Cargo (whose crates must be in its cache, or are fetched once).
#
#   lab/network-check/test.sh quick     the box with a clock of its own (test_box.py), the rule's tests on made-up lines
#                                       (classifier/test_classifier.py), the client's own unit tests and,
#                                       for real, five modes, the isolation from the host and the ending of a run
#   lab/network-check/test.sh [whole]   all of it: every mode and confounder (test_modes.py), and the client under
#                                       every mode and at its caps (test_client.py), and the comparison of routes with
#                                       no emulator (test_routes.py)
#
#   LAB_AT_ONCE=6      labs side by side
#   CARGO_TARGET_DIR   where the QUIC server is built (default client/target)
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export PATH="$PATH:/usr/sbin:/sbin"

modes=test_modes.py client=test_client.py
five=(pass combined portal name_reset_records address_silence)
case "${1:-whole}" in
    quick) parts=("$modes Isolation Ending" "$modes Modes.test_every_mode_has_a_test ${five[*]/#/Modes.test_battery_}"
        "$client Conduct Same.test_battery_combined"
        "test_routes.py Results") ;;
    whole) parts=("$modes Confounders Isolation Ending" "$modes Modes" "$client" "test_routes.py") ;;
    *) sed -n '3,18s/^# \{0,1\}//p' "$0" >&2; exit 2 ;;
esac
if ! probe=$(unshare --user --map-root-user --net --mount sh -c 'nft list ruleset && ip link set lo up' 2>&1); then
    echo "no network lab here (a user namespace with nftables): $probe" >&2
    exit 1
fi
(cd "$HERE/client" && cargo build --release --locked --quiet && cargo test --release --locked --quiet >/dev/null)
python3 -I "$HERE/test_box.py"
python3 -I "$HERE/classifier/test_classifier.py"
# The parts side by side; each one's words are kept until all have ended.
said="$(mktemp -d)"
# The parts' own temporary folders go with it, also when a part is ended before it could remove them.
mkdir "$said/tmp"
export TMPDIR="$said/tmp"
running=()
ending() {
    # Each part is a process group of its own: what a job of this script starts would outlive a Ctrl-C.
    for part in "${running[@]}"; do kill -TERM -- "-$part" 2>/dev/null || true; done
    rm -rf "$said"
}
trap ending EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
for number in "${!parts[@]}"; do
    read -ra words <<<"${parts[$number]}"
    setsid python3 -I "$HERE/${words[0]}" "${words[@]:1}" >"$said/$number" 2>&1 &
    running+=($!)
done
failed=0
for number in "${!parts[@]}"; do
    wait "${running[$number]}" || failed=1
    echo "== ${parts[$number]}"
    cat "$said/$number"
done
exit "$failed"
