#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The tests of the shapes lab's offline tools (lab/shapes/README.md): no device, no traces of real apps, and no
# network but this computer's own.
#
#   lab/shapes/test.sh            the Python tools' tests
#   lab/shapes/test.sh speech     the same, and every speech table made again and compared (a minute; NOT RUN is said where
#                                 the encoder or the voices are missing or of another version)
#   lab/shapes/test.sh smoke      the same, and smoke.sh's ways and ends with stand-ins for the emulator (test-smoke.sh; a minute)
#   lab/shapes/test.sh record     the same, and record.sh's, with stand-ins for Advanced and Docker too (test-record.sh; four minutes)
#   lab/shapes/test.sh night      the same, and the night's driver with two emulators of stand-ins (test-night.sh; two minutes)
#   lab/shapes/test.sh study      the same, and the microphone's study with stand-ins, its programs' servers and its recorder's halves (three minutes)
#   lab/shapes/test.sh engine     the same, and the test that the engine's own code keeps the seconds of
#                                 testdata/engine-seconds.tsv, built in a copy of core/ under a temporary folder with the
#                                 crates already on this computer (a few minutes, some 2 GB, removed at the end)
#
# scripts/check.sh does not run it yet.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
case "${1:-}" in "" | speech | smoke | record | night | study | engine) ;; *) echo "usage: $0 [speech | smoke | record | night | study | engine]" >&2; exit 2 ;; esac

# Each file of tests by itself, JOBS (4) side by side, and what it says only where it fails.
one() { local out; out=$(cd "$1" && python3 -I -B -m unittest discover -s "$1" -p "$2" 2>&1) && echo "$2: $(grep -E '^Ran ' <<<"$out")" || { echo "$out"; return 1; }; }
export -f one
(cd "$HERE" && ls test_*.py) | xargs -P "${JOBS:-4}" -I '{}' bash -c 'one "$0" "$1"' "$HERE" '{}'

if [ "${1:-}" = speech ]; then python3 -I -B "$HERE/speech/speech.py" check; fi

if [ "${1:-}" = smoke ]; then "$HERE/test-smoke.sh"; fi

if [ "${1:-}" = record ]; then "$HERE/test-record.sh"; fi

if [ "${1:-}" = night ]; then "$HERE/test-night.sh"; fi

if [ "${1:-}" = study ]; then "$HERE/test-study.sh" && "$HERE/test-programs.sh" && "$ROOT/lab/shapes-recorder/test.sh"; fi

if [ "${1:-}" = engine ]; then
    copy="$(mktemp -d)"
    trap 'rm -rf "$copy"' EXIT
    # core/ without a build of its own, and the repository's other folders, which the engine's build and tests read from.
    tar -C "$ROOT" --exclude=target -cf - core | tar -C "$copy" -xf -
    for other in "$ROOT"/*; do
        [ "${other##*/}" = core ] || ln -s "$other" "$copy/"
    done
    cp "$HERE/engine-tie/shapes_tie.rs" "$copy/core/net/src/engine/"
    cp "$HERE/testdata/engine-seconds.tsv" "$copy/core/net/testdata/"
    printf '\n#[cfg(test)]\nmod shapes_tie;\n' >>"$copy/core/net/src/engine.rs"
    out="$(cd "$copy/core" && CARGO_TARGET_DIR="$copy/target" cargo test --offline --locked -j "${JOBS:-4}" -p datapavan-net --lib shapes_tie 2>"$copy/build.log")" ||
        { tail -40 "$copy/build.log" >&2; echo "$out" >&2; exit 1; }
    # A filter that matched nothing passes too: the one test must have run.
    grep -q '^test result: ok. 1 passed' <<<"$out" || { echo "$out" >&2; exit 1; }
    echo "the engine keeps the seconds of testdata/engine-seconds.tsv"
fi
