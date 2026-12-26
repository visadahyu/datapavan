#!/usr/bin/env bash
# The test of verify-proxies.sh's over_wifi, which makes a request again only where the emulator's Wi-Fi itself stood
# still while it ran: no device, adb stubbed with one watch's answers and the fixture with one line, a request each.
#
#   scripts/over-wifi-test.sh [path/to/verify-proxies.sh]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
sed -n '/^over_wifi() {$/,/^}$/p; /^watch_over() /p' "${1:-$ROOT/scripts/verify-proxies.sh}" >"$WORK/over_wifi.sh"
[ "$(grep -cE '^(over_wifi|watch_over)\(\)' "$WORK/over_wifi.sh")" = 2 ] || { echo "over-wifi-test.sh: over_wifi or watch_over not found" >&2; exit 1; }
# shellcheck source=/dev/null
. "$WORK/over_wifi.sh"
HOST=10.0.2.2

within() {
    local tries=$1
    shift
    until "$@"; do
        [ "$((tries -= 1))" -gt 0 ] || return 1
        command sleep 0.05
    done
}
fail() { echo "FAILED: $*"; exit 1; }
# The watch of request n is the n-th word of $WATCHES: steady, still (3 s without an answer), silent, refused, or stays
# (steady, and its adb client does not end by itself). The device's clock at a request's end is always 104.0.
adb() {
    local watch t
    case "$*" in
        "shell echo begin "*"ping -n -D -i 0.2 -w 90 -I wlan0 $HOST")
            watch=$(cut -d ' ' -f "$(($(cat "$WORK/made") + 1))" <<<"$WATCHES")
            echo "begin 100.0"
            case $watch in
                steady | stays) awk -v host="$HOST" 'BEGIN { for (t = 1; t <= 19; t++) printf "[%.6f] 64 bytes from %s: icmp_seq=%d ttl=255 time=0.4 ms\r\n", 100 + t / 5, host, t }' ;;
                still) printf '[100.2] 64 bytes from %s: x\r\n[103.7] 64 bytes from %s: x\r\n' "$HOST" "$HOST" ;;
                refused) echo "ping: SO_BINDTODEVICE: Operation not permitted" ;;
            esac
            [ "$watch" != stays ] || exec sleep 60
            ;;
        "shell date +%s.%N") command sleep 0.1; printf '104.0\r\n' ;;
        "shell pkill -INT -x ping") ;;
        *) echo "over-wifi-test.sh: adb was asked for \"$*\"" >&2; return 9 ;;
    esac
}
request() {
    local n
    command sleep 0.1
    n=$(($(cat "$WORK/made") + 1))
    echo "$n" >"$WORK/made"
    REQUEST_LINE=$(cut -d '|' -f "$n" <<<"$LINES_GIVEN")
}

failed=0
# $1 the case, $2 the status wanted, $3 the requests it must make, $4 a pattern of what it says ("" for nothing said),
# $5 the watches, $6 the fixture's lines, "|" between them.
try() {
    local status=0 said
    echo 0 >"$WORK/made"
    WATCHES=$5 LINES_GIVEN=$6
    said=$(over_wifi "get ok 200" request 2>&1) || status=$?
    if [ "$status" != "$2" ] || [ "$(cat "$WORK/made")" != "$3" ] || { [ -z "$4" ] && [ -n "$said" ]; } || ! grep -qE -- "$4" <<<"$said"; then
        echo "over-wifi-test.sh: $1: status $status (wanted $2) after $(cat "$WORK/made") requests (wanted $3); it said: $said" >&2
        failed=1
    fi
}
try "answered at once" 0 1 "" "steady" "get ok 200"
try "answered, whatever the watch says" 0 1 "" "refused" "get ok 200"
try "answered while Wi-Fi stood still" 0 1 "" "still" "get ok 200"
try "answered, and the watch does not end by itself" 0 1 "" "stays" "get ok 200"
try "failed while Wi-Fi stood still, then answered" 0 2 "^  note: request 1 over Wi-Fi: get failed ConnectException, .* stood still for 3500 ms$" "still steady" "get failed ConnectException|get ok 200"
try "failed while Wi-Fi carried everything" 1 1 "FAILED: .*get failed ConnectException, while Wi-Fi itself carried everything \(19 answers, 200 ms" "steady steady" "get failed ConnectException|get ok 200"
try "a wrong answer is not made again" 1 1 "FAILED: .*get ok 204, while Wi-Fi itself carried everything" "steady steady" "get ok 204|get ok 200"
try "failed, and the watch was refused" 1 1 "FAILED: .*no answer to the watch of Wi-Fi either: .*Operation not permitted" "refused steady" "get failed ConnectException|get ok 200"
try "no line at all" 1 1 "FAILED: .*: no answer, and no answer to the watch" "silent steady" "|get ok 200"
try "the engine's failure after a standstill" 1 2 "FAILED: .*while Wi-Fi itself carried everything" "still steady steady" "get failed A|get failed B|get ok 200"
try "Wi-Fi stood still three times" 1 3 "FAILED: .*three times" "still still still still" "get failed A|get failed B|get failed C|get ok 200"
[ "$failed" = 0 ] || { echo "over-wifi-test.sh: FAILED" >&2; exit 1; }
echo "over-wifi-test.sh: passed"
