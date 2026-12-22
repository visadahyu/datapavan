#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The tests of the shapes lab's sender, on this computer's JVM alone:
#
#   lab/shapes-app/test.sh
#
# - its own rules on a clock moved by hand: the pacing (no drift, a late wake-up, a pause), the plans, addresses and names it
#   refuses, its log's text (lab/shapes/testdata/app.log, which lab/shapes/test_app.py reads too);
# - the chain, in a network namespace of its own that holds nothing but a loopback: the sender's code plays short sessions with
#   lab/shapes/peer.py, the packets are captured, and lab/shapes-app/chain.py sets each session's log beside them and scores
#   it. NOT RUN is said where this computer lets no user make a namespace.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT="$ROOT/build/shapes-app-test"

rm -rf "$OUT" && mkdir -p "$OUT/classes"
trap 'rm -rf "$OUT"' EXIT
# Without the two classes that name Android's: the rest is what the app runs.
javac --release 17 -XDsuppressNotes -d "$OUT/classes" \
    $(find "$HERE/src" "$HERE/test" -name '*.java' ! -name ShapesLabActivity.java ! -name ShapesLabService.java)
java -cp "$OUT/classes" org.visadahyu.lab.shapesapp.ShapesLabTest "$ROOT/lab/shapes/testdata"

if ! why=$(unshare --user --map-root-user --net sh -c 'ip link set lo up' 2>&1); then
    echo "the chain's test: NOT RUN: no network namespace here: $why"
    exit 0
fi
unshare --user --map-root-user --net sh -c 'ip link set lo up && exec python3 -I -B "$@"' sh "$HERE/chain.py" "$OUT/classes"
