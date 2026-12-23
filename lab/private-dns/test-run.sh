#!/usr/bin/env bash
# lab/private-dns/run.sh's paths on a made-up device (test_device.py), with the real reader, no emulator and no server: a device
# that keeps the provider's address and one that looks it up afresh, which the run must tell apart, and one where nothing
# resolves, whose controls must fail the run. The three run side by side, in under a minute.
#
#   lab/private-dns/test-run.sh
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
mkdir "$WORK/bin"
printf '#!/usr/bin/env bash\nexec python3 -I %q "$@"\n' "$HERE/test_device.py" >"$WORK/bin/adb"
chmod +x "$WORK/bin/adb"

run() { # the device, the kinds, the status the run must end with
    local out="$WORK/$1" code=0
    mkdir -p "$out/device" "$out/host"
    export TEST_DEVICE="$out/device" TEST_HOST="$out/host" TEST_KIND=$1
    echo "0 ready made-up" >"$out/host/provider.log"
    echo answer >"$out/host/mode"
    python3 -I "$HERE/test_device.py" make
    PATH="$WORK/bin:$PATH" GITHUB_ACTIONS="" ANDROID_SERIAL=emulator-5554 PRIVATE_DNS_WATCH=4 PRIVATE_DNS_OFF=0 PRIVATE_DNS_LONG=6 PRIVATE_DNS_WAITED=2 \
        timeout 300 "$HERE/run.sh" --host "$out/host" --out "$out/run" --kinds "$2" >"$out/said.txt" 2>&1 || code=$?
    [ "$code" = "$3" ] || { echo "ended with $code, not $3" >>"$out/said.txt"; return 1; }
}
holds() { # the device, and lines (regular expressions) its summary must hold
    local device=$1 line
    shift
    for line in "$@"; do
        grep -qE -- "$line" "$WORK/$device/run/summary.txt" || { echo "$device: the summary does not say: $line"; return 1; }
    done
}
failed=""
run keeps "answered toggled-off untouched toggled-wifi toggled-long async" 0 & keeps=$!
run afresh "answered toggled-off untouched toggled-wifi" 0 & afresh=$!
run no-names "untouched" 1 & none=$!
wait $keeps || failed="$failed keeps"
wait $afresh || failed="$failed afresh"
wait $none || failed="$failed no-names"
stuck="no name resolved in .*before: 4 tests refused, 1 of 1 lookups resolved; .*looked up 0 times \(asked of the network's resolver 0 times\); resolver handed \[\]; .*0 connections, 0 questions, .* 0 of the lab's names; not validated"
holds keeps "^round  1 answered +a name first .*looked up 1 times.*handed \[10.153.53.1\].*; validated" \
    "^round  2 toggled-off +$stuck; then strict mode off until Android validated the network, then on: a name after [0-9]+ s" \
    "^round  3 untouched +a name first .*; validated" "^round  4 toggled-wifi +$stuck; then Wi-Fi off and on: a name after [0-9]+ s" \
    "^round  5 toggled-long +$stuck" "^round  6 async +a name first" "whole and its controls held" || failed="$failed keeps"
holds afresh "^toggled-off: 1 planned, 1 read; names resolved in 1" "^toggled-wifi: 1 planned, 1 read; names resolved in 1" \
    "whole and its controls held" || failed="$failed afresh"
holds no-names "^untouched: 1 planned, 1 read; names resolved in 0" "A control round had no names" || failed="$failed no-names"
if [ -n "$failed" ]; then
    echo "lab/private-dns/test-run.sh failed:$failed" >&2
    for device in $(tr ' ' '\n' <<<"$failed" | sort -u); do
        echo "== $device" >&2
        tail -n 25 "$WORK/$device/said.txt" "$WORK/$device/run/events.tsv" >&2 || true
    done
    exit 1
fi
echo "== lab/private-dns/run.sh's tests passed"
