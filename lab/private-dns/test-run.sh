#!/usr/bin/env bash
# lab/private-dns/run.sh's paths on a made-up device (test_device.py), with the real reader, no emulator and no server: a device
# that keeps the provider's address and one that looks it up afresh, which the run must tell apart, and one where nothing
# resolves, whose controls must fail the run; and the first two again, filmed: a film of the first is one to show, and of the second,
# where names come back, none is, and the run must fail. They run side by side, in about a minute.
#
#   lab/private-dns/test-run.sh
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
mkdir "$WORK/bin"
printf '#!/usr/bin/env bash\nexec python3 -I %q "$@"\n' "$HERE/test_device.py" >"$WORK/bin/adb"
chmod +x "$WORK/bin/adb"

run() { # the device (and, after a dot, a word of the run's own), the kinds or --film, the status the run must end with
    local out="$WORK/$1" code=0 what=(--kinds "$2")
    [ "$2" != --film ] || what=(--film)
    mkdir -p "$out/device" "$out/host"
    export TEST_DEVICE="$out/device" TEST_HOST="$out/host" TEST_KIND=${1%%.*}
    echo "0 ready made-up" >"$out/host/provider.log"
    echo answer >"$out/host/mode"
    python3 -I "$HERE/test_device.py" make
    # The watch outlasts the 4 s the made-up monitor waits after its fourth refusal: a watch of 4 s ended before that try, or not.
    PATH="$WORK/bin:$PATH" GITHUB_ACTIONS="" ANDROID_SERIAL=emulator-5554 PRIVATE_DNS_WATCH=6 PRIVATE_DNS_OFF=0 PRIVATE_DNS_LONG=6 PRIVATE_DNS_WAITED=2 PRIVATE_DNS_QUIET=1 PRIVATE_DNS_FILMS=2 \
        timeout 300 "$HERE/run.sh" --host "$out/host" --out "$out/run" "${what[@]}" >"$out/said.txt" 2>&1 || code=$?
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
run keeps.film --film 0 & film=$!
run afresh.film --film 2 & no_film=$!
wait $keeps || failed="$failed keeps"
wait $afresh || failed="$failed afresh"
wait $none || failed="$failed no-names"
wait $film || failed="$failed keeps.film"
wait $no_film || failed="$failed afresh.film"
stuck="no name resolved in .*before: 4 tests refused, 1 of 1 lookups resolved; .*looked up 0 times \(asked of the network's resolver 0 times\); resolver handed \[\]; .*0 connections, 0 questions, .* 0 of the lab's names; not validated"
holds keeps "^round  1 answered +a name first .*looked up 1 times.*handed \[10.153.53.1\].*; validated" \
    "^round  2 toggled-off +$stuck; then strict mode off until Android validated the network, then on: a name after [0-9]+ s" \
    "^round  3 untouched +a name first .*; validated" "^round  4 toggled-wifi +$stuck; then Wi-Fi off and on: a name after [0-9]+ s" \
    "^round  5 toggled-long +$stuck" "^round  6 async +a name first" "whole and its controls held" || failed="$failed keeps"
holds afresh "^toggled-off: 1 planned, 1 read; names resolved in 1" "^toggled-wifi: 1 planned, 1 read; names resolved in 1" \
    "whole and its controls held" || failed="$failed afresh"
holds no-names "^untouched: 1 planned, 1 read; names resolved in 0" "A control round had no names" || failed="$failed no-names"
holds keeps.film "^round  1 film +${stuck/4 tests/[0-9]+ tests}; then Wi-Fi off and on: a name after [0-9]+ s" "whole and its controls held" \
    "^film/round-1: shows the fault, no name came back in [0-9]+ s" "^film/round-2: shows the fault" "^The film to show: film/round-1" || failed="$failed keeps.film"
holds afresh.film "^film/round-1: not to be shown: a name came back after 0 s$" "^film/round-2: not to be shown" "^No filmed round shows the fault" || failed="$failed afresh.film"
# What the film shows, in its order: strict mode with a name that resolves, off, on, no name, Wi-Fi off and on, a name.
steps=$(cut -d ' ' -f 2- "$WORK/keeps.film/run/film/round-1/steps.txt" | tr '\n' '~')
grep -qE 'specifier resolver.dnslab.test~\$ settings put global private_dns_mode hostname~\$ ping [^~]*: PING name-1001[^~]*~.*~\$ settings put global private_dns_mode off~\$ settings put global private_dns_mode hostname~\$ ping [^~]*: ping: unknown host name-1002.*~# Wi-Fi off and on~.*: PING name-' <<<"$steps" ||
    { echo "the film's lines are not the round's: $steps"; failed="$failed keeps.film"; }
if [ -n "$failed" ]; then
    echo "lab/private-dns/test-run.sh failed:$failed" >&2
    for device in $(tr ' ' '\n' <<<"$failed" | sort -u); do
        echo "== $device" >&2
        tail -n 25 "$WORK/$device/said.txt" "$WORK/$device/run/events.tsv" >&2 || true
    done
    exit 1
fi
echo "== lab/private-dns/run.sh's tests passed"
