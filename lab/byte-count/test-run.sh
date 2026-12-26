#!/usr/bin/env bash
# lab/byte-count/run.sh's paths on made-up devices (test_device.py), with the real server and the real check, no emulator; four
# devices side by side, about a minute:
#
# - Android counts before each snapshot whoever may force it: the shell, or root alone, as on Android 12's image. The made-up
#   device shows nothing until then, so a snapshot that did not make it count would hold nothing of its case;
# - nothing moves after an app is left out until the engine has the new tunnel: a transfer before it fails there;
# - the tunnel comes up with its routes in halves, and nothing is measured before they were made whole;
# - an app goes on moving bytes while the readings are taken, while a tunnel comes up and while it is replaced, and is told to
#   stop; what went around while it was replaced is counted;
# - an app's update is fetched for it and installed, while another app goes around; and the tunnel starts anew with a small MTU.
#
# And product.sh's, in all its cases, on a device whose network part says what it should of what went outside, and whose routes are told
# only after the first cases, so that the first stop waits; and on one that is wrong in four ways, each of which fails by its name.
#
#   lab/byte-count/test-run.sh
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK=$(mktemp -d)
trap 'kill $(jobs -p) 2>/dev/null || true; wait; rm -rf "${WORK:?}"' EXIT
mkdir "$WORK/bin"
printf '#!/usr/bin/env bash\nexec python3 -I %q adb "$@"\n' "$HERE/test_device.py" >"$WORK/bin/adb"
chmod +x "$WORK/bin/adb"
: >"$WORK/advanced.apk"
export BYTE_COUNT_FRESH=2 BYTE_COUNT_QUICK=1 BYTE_COUNT_SETTLED=1 BYTE_COUNT_PROVEN=1 BYTE_COUNT_MINUTE=6 PATH="$WORK/bin:$PATH"

# One device: $1 its name, $2 who may force Android to count and the word of it, $3 the cases, $4 how many snapshots they take, and
# then what must be judged to hold ("name: case"), or told ("fact: ...").
on_a_device() {
    local out="$WORK/$1" may=${2%:*} word=${2#*:} cases=$3 snaps=$4 device port code=0 said
    fail() {
        echo "lab/byte-count/test-run.sh: $(basename "$out"): $1" >&2
        { grep -E "^(FAIL|missing)" "$out/run/summary.txt"; tail -20 "$out/run/run.log"; tail -5 "$out/said.txt"; } >&2 || true
        exit 1
    }
    mkdir "$out"
    export TEST_DEVICE="$out/device"
    python3 -I "$HERE/test_device.py" serve "$TEST_DEVICE" "$may" &
    device=$!
    # shellcheck disable=SC2064
    trap "kill $device 2>/dev/null || true" EXIT
    for _ in $(seq 1 50); do [ ! -S "$TEST_DEVICE" ] || break; sleep 0.1; done
    port=$(python3 -I -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')
    # Some cases only: the check says that the run is not whole (2), and judges what it holds.
    GITHUB_ACTIONS="" "$HERE/run.sh" --serial emulator-5554 --out "$out/run" --port "$port" --advanced "$WORK/advanced.apk" \
        --cases "$cases" >"$out/said.txt" 2>&1 || code=$?
    [ "$code" = 2 ] || fail "run.sh ended with $code, not 2"
    ! grep -q "^FAIL " "$out/run/summary.txt" || fail "an expectation failed"
    for said in "${@:5}"; do
        case $said in fact:*) ;; *) said="ok   $said" ;; esac
        grep -qF -- "$said" "$out/run/summary.txt" || fail "'$said' is not in the summary"
    done
    # Only the cases that were not asked for are missing, and nothing of those that were.
    ! grep "^missing: " "$out/run/summary.txt" | grep -v "not in this run$" || fail "a case that ran is not whole"
    [ "$(grep -c "^reading .* snapshot$" "$out/run/run.txt")" = "$snaps" ] && [ "$(grep -c "^reading .* $word snapshot$" "$out/run/run.txt")" = "$snaps" ] ||
        fail "the snapshots do not say that Android was made to count ($word)"
}

on_a_device shell shell:forced inside,left-out,around,replaced 8 \
    "inside: inside" "others: inside" "left-out: left-out" "around: around" "replaced: replaced" &
on_a_device update root:forced-su inside,update,gap-list 6 "around: update" "gap: gap-list" \
    "fact: gap-list: over 6 replacements (list) the app was without the VPN 6 times" &
on_a_device moving root:forced-su inside,moving,start 5 "moving: moving" "moving: start" &
on_a_device flood root:forced-su inside,gap-kept,flood,flood-around,narrow 10 "gap: gap-kept" "moving: flood" "interface: flood" "around: flood-around" \
    "moving: narrow" "fact: gap-kept: over 6 replacements (kept) the app was without the VPN 0 times" &
# $1 its name, $2 what is wrong with the network part, or nothing; $3 how the run must end, and then what it must say.
on_a_phone() {
    local out="$WORK/$1" port code=0 said device
    mkdir "$out"
    export TEST_DEVICE="$out/device" TEST_SDK=33
    TEST_FAULT=$2 python3 -I "$HERE/test_device.py" serve "$TEST_DEVICE" shell &
    device=$!
    # shellcheck disable=SC2064
    trap "kill $device 2>/dev/null || true" EXIT
    for _ in $(seq 1 50); do [ ! -S "$TEST_DEVICE" ] || break; sleep 0.1; done
    port=$(python3 -I -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')
    GITHUB_ACTIONS="" "$HERE/product.sh" --serial emulator-5554 --out "$out/run" --port "$port" --advanced "$WORK/advanced.apk" \
        >"$out/said.txt" 2>&1 || code=$?
    for said in "exit $code" "${@:4}"; do
        grep -qF -- "$said" <(echo "exit $3"; cat "$out/run/product.txt") || {
            echo "lab/byte-count/test-run.sh: $1: '$said' is not what product.sh says" >&2
            { cat "$out/run/product.txt"; tail -20 "$out/run/run.log"; tail -5 "$out/said.txt"; } >&2 || true
            exit 1
        }
    done
}
BYTE_COUNT_SETTLED=30 on_a_phone right "" 0 "PASSES" "ok   no-line: held" "ok   elsewhere: work-profile" &
on_a_phone wrong "stretches held elsewhere" 1 "FAILS: no-line, elsewhere, never-more" "FAIL no-line: held" &
failed=0
for job in $(jobs -p); do wait "$job" || failed=1; done
[ "$failed" = 0 ] || exit 1
echo "== lab/byte-count/test-run.sh passed: Android made to count by the shell and by root, and the product's own statements"
