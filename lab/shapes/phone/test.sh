#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The tests of the study on the lab's phone (README.md): no phone, no emulator, no adb, and no network but a namespace's own.
#
#   lab/shapes/phone/test.sh            the tools' tests and the runner's on a stand-in, side by side, one to two minutes
#   lab/shapes/phone/test.sh without    each rule taken out of a copy in turn, and the test that holds it asked: it must fail (test-without.sh; some minutes)
#
# The recorder's two builds have their test in lab/shapes-recorder/test.sh.
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
case "${1:-}" in "") ;; without) exec "$HERE/test-without.sh" ;; *) echo "usage: $0 [without]" >&2; exit 2 ;; esac
"$HERE/test-run.sh" & runner=$!
status=0
for one in "$HERE"/test_*.py; do
    if out=$(python3 -I -B -m unittest discover -s "$HERE" -p "$(basename "$one")" 2>&1); then echo "$(basename "$one"): $(grep -E '^Ran ' <<<"$out")"; else echo "$out"; status=1; fi
done
wait "$runner" || status=1
exit "$status"
