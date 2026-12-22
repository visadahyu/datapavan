#!/usr/bin/env bash
# lab/byte-count/run.sh's paths on a made-up device (test_device.py), with the real server and the real check, no emulator:
#
# - Android counts before each snapshot whoever may force it: the shell; root alone, as on Android 11's and 12's images;
#   nobody, as on a phone, where the reader's own query does it once Android's limit is over. The made-up device shows
#   nothing until then, so a snapshot that did not make it count would hold nothing of its case;
# - nothing moves after an app is left out until the engine has the new tunnel: a transfer before it fails there;
# - an app goes on moving bytes while the readings are taken, while a tunnel comes up and while it is replaced, and is told to
#   stop; what went around while it was replaced is counted, and none did with "Block connections without VPN" on, for which
#   the device is started anew.
#
#   lab/byte-count/test-run.sh
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK=$(mktemp -d)
DEVICE=""
trap '[ -z "$DEVICE" ] || kill "$DEVICE" 2>/dev/null || true; rm -rf "${WORK:?}"' EXIT
mkdir "$WORK/bin"
printf '#!/usr/bin/env bash\nexec python3 -I %q adb "$@"\n' "$HERE/test_device.py" >"$WORK/bin/adb"
chmod +x "$WORK/bin/adb"
: >"$WORK/advanced.apk"
export BYTE_COUNT_FRESH=2 BYTE_COUNT_QUICK=1 PATH="$WORK/bin:$PATH"

for may in root:forced-su shell:forced nobody:query; do
    # Every path once, as root; who else may force the poll, on two cases.
    # The snapshots are the two of each case, but for the tunnel's start, which has one.
    cases=plain,inside judge=("left-out: plain" "inside: inside" "others: inside") told=() snaps=4
    [ "$may" != root:forced-su ] || {
        cases+=,left-out,around,replaced,moving,start,download-in,gap-list,gap-kept,flood,gap-list-locked,gap-kept-locked
        judge+=("left-out: left-out" "around: around" "replaced: replaced" "moving: moving" "moving: start" "moving: flood" "named: download-in"
            "gap: gap-list" "gap: gap-kept" "gap: gap-list-locked" "gap: gap-kept-locked")
        told+=("gap-list: over 6 replacements (list) the app was without the VPN 6 times" "gap-kept: over 6 replacements (kept) the app was without the VPN 0 times"
            "gap-list-locked: over 6 replacements (list)")
        snaps=25
    }
    out="$WORK/${may%:*}"
    mkdir "$out"
    export TEST_DEVICE="$out/device"
    python3 -I "$HERE/test_device.py" serve "$TEST_DEVICE" "${may%:*}" &
    DEVICE=$!
    for _ in $(seq 1 50); do [ ! -S "$TEST_DEVICE" ] || break; sleep 0.1; done
    port=$(python3 -I -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')
    # Some cases only: the check says that the run is not whole (2), and judges what it holds.
    code=0
    GITHUB_ACTIONS="" "$HERE/run.sh" --serial emulator-5554 --out "$out/run" --port "$port" --advanced "$WORK/advanced.apk" \
        --cases "$cases" >"$out/said.txt" 2>&1 || code=$?
    kill "$DEVICE"
    wait "$DEVICE" 2>/dev/null || true
    DEVICE=""
    fail() {
        echo "lab/byte-count/test-run.sh: $may: $1" >&2
        { grep -E "^(FAIL|missing)" "$out/run/summary.txt"; tail -20 "$out/run/run.log"; tail -5 "$out/said.txt"; } >&2 || true
        exit 1
    }
    [ "$code" = 2 ] || fail "run.sh ended with $code, not 2"
    ! grep -q "^FAIL " "$out/run/summary.txt" || fail "an expectation failed"
    for judged in "${judge[@]}"; do
        grep -q "^ok   $judged" "$out/run/summary.txt" || fail "'$judged' was not judged"
    done
    for fact in "${told[@]}"; do
        grep -qF "fact: $fact" "$out/run/summary.txt" || fail "'$fact' was not told"
    done
    # Only the cases that were not asked for are missing, and nothing of those that were.
    ! grep "^missing: " "$out/run/summary.txt" | grep -v "not in this run$" || fail "a case that ran is not whole"
    [ "$(grep -c "^reading .* snapshot$" "$out/run/run.txt")" = "$snaps" ] && [ "$(grep -c "^reading .* ${may#*:} snapshot$" "$out/run/run.txt")" = "$snaps" ] ||
        fail "the snapshots do not say that Android was made to count (${may#*:})"
done
echo "== lab/byte-count/test-run.sh passed: Android made to count by the shell, by root and by the reader's query"
