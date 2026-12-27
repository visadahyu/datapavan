#!/usr/bin/env bash
# lab/handover/run.sh's paths on a made-up device (test_device.py), with the real server and the real check, no emulator:
# every case of every phase, the restarts between them, a tunnel that comes back by itself and one that is started by hand.
# A run in which nothing leaves where nothing may passes; one in which a single lookup leaves while nothing is done fails; one in
# which a case breaks off fails for that case alone, and goes on to its end with the others as ever; one whose tunnel is set up while
# an app sends, and not at the end of its time, and whose own test of Android's filter always says no, fails for the cases that show it; and on Android 10 one passes
# at that version's own pace, its emulator started anew between the cases, and is judged by neither without the other (check.py's
# MOST_FLOWS).
#
#   lab/handover/test-run.sh
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
mkdir "$WORK/bin"
printf '#!/usr/bin/env bash\nexec python3 -I %q adb "$@"\n' "$HERE/test_device.py" >"$WORK/bin/adb"
chmod +x "$WORK/bin/adb"
: >"$WORK/advanced.apk"
export HANDOVER_QUICK=1 PATH="$WORK/bin:$PATH"

# What Android's firewall map says of an app that its VPN's ingress filter holds, and of one that it does not (scripts/adb-ui.sh).
# shellcheck source=scripts/adb-ui.sh
held() (. "$HERE/../../scripts/adb-ui.sh" >/dev/null 2>&1; ingress_filter_line 10192 <<<"$1" >/dev/null)
for line in "    10192 IIF_MATCH 48" "      10192  IIF_MATCH tun0" "    10192 HAPPY_BOX_MATCH IIF_MATCH BACKGROUND_MATCH 48"; do
    held "$line" || { echo "lab/handover/test-run.sh: the filter that holds an app is not read: $line" >&2; exit 1; }
done
for line in "    10192 HAPPY_BOX_MATCH IIF_MATCH BACKGROUND_MATCH 0" "    10192 HAPPY_BOX_MATCH" "    10193 IIF_MATCH 48"; do
    ! held "$line" || { echo "lab/handover/test-run.sh: an app is said to be held by the filter: $line" >&2; exit 1; }
done

# A run on a device of the API $3 with the fault $2, which the check must end with $1. In a subshell of its own, beside the others;
# its number $4 gives each run ports of its own.
judged() (
    want=$1 fault=$2 sdk=$3 number=$4 out="$WORK/run-${2:-sound}-$3" DEVICE=""
    trap '[ -z "$DEVICE" ] || kill "$DEVICE" 2>/dev/null || true' EXIT
    mkdir "$out"
    export TEST_DEVICE="$out/device"
    # Three that are free by TCP and UDP, below those that the kernel gives any program for its own connections: a port asked of it
    # was another's by the time the server took it (the lab's gate, 2026-12-22).
    TEST_PORTS=$(python3 -I -c '
import random, socket, sys
def free(port):
    for kind in (socket.SOCK_STREAM, socket.SOCK_DGRAM):
        with socket.socket(socket.AF_INET, kind) as one:
            try:
                one.bind(("127.0.0.1", port))
            except OSError:
                return False
    return True
first = 20_000 + 2_000 * int(sys.argv[1])
print(*[port for port in random.sample(range(first, first + 2_000), 200) if free(port)][:3], sep=",")' "$number")
    export TEST_PORTS TEST_SDK="$sdk"
    python3 -I "$HERE/test_device.py" serve "$TEST_DEVICE" "$out/capture.pcap" $fault &
    DEVICE=$!
    for _ in $(seq 1 50); do [ ! -S "$TEST_DEVICE" ] || break; sleep 0.1; done
    fail() {
        echo "lab/handover/test-run.sh: API $sdk, ${fault:-no fault}: $1" >&2
        { cat "$out/run/summary.txt"; tail -20 "$out/run/run.log"; tail -5 "$out/said.txt"; } >&2 || true
        exit 1
    }
    GITHUB_ACTIONS="" "$HERE/run.sh" --serial emulator-5554 --out "$out/run" --ports "$TEST_PORTS" --advanced "$WORK/advanced.apk" \
        >"$out/said.txt" 2>&1 || fail "run.sh ended with $?"
    kill "$DEVICE"
    wait "$DEVICE" 2>/dev/null || true
    DEVICE=""
    # The lab's own VPN has Android's leave before it is started, and before the network part's process is stopped for it.
    [ "$fault" = breaks ] || ! grep -q "the lab's VPN is not up after its start" "$out/said.txt" "$out/run/run.log" ||
        fail "the lab's VPN was started before Android's leave was read"
    code=0
    python3 -I "$HERE/check.py" "$out/run" --capture "$out/capture.pcap" >/dev/null || code=$?
    [ "$code" = "$want" ] || fail "the check ended with $code, not $want"
    for fact in "list: another app left out or taken back, 6 times: without the VPN 6 times" \
        "same: the same list of apps asked for again, 3 times, the tunnel set up again 0 times: never without the VPN" \
        "address: set up again with other addresses, 6 times: without the VPN 6 times" \
        "address-back: on the spare addresses, no network using the common ones, 3 times: never without the VPN; outside the tunnel: nothing" \
        "mtu: a narrower first hop met, 6 times, 5 of them as the phone's kernel said: never without the VPN; outside the tunnel: nothing" \
        "death-on-1: the network part's process killed: without the VPN 1 times" \
        "first: 5 of 5 connections and 5 of 5 lookups answered (rcodes 3,3,3,3,3); Android's ingress filter does not hold"; do
        grep -qF "fact: $fact" "$out/run/summary.txt" || fail "'$fact' was not told"
    done
    grep -qF "ok   address-back: the next start has the common addresses" "$out/run/summary.txt" || fail "the next start's addresses were not judged"
    grep -qF "ok   mtu: the next start has the narrowest first hop met, 1380 (it has 1380)" "$out/run/summary.txt" || fail "the next start's MTU was not judged"
    grep -qE "^fact: death-on-2: .*; the tunnel came back by itself, " "$out/run/summary.txt" || fail "a tunnel that came back by itself was not told"
    grep -qE "^fact: stopped: .*; the tunnel came back only once it was started by hand, " "$out/run/summary.txt" || fail "a tunnel started by hand was not told"
    # Nothing of a download leaves as the tunnel is set up again; where two pieces do each time, they are counted, and fail the case.
    left="0 segments of a download left beneath, 0 bytes; the app read [1-9]" word="ok  "
    [ "$fault" != heedless ] || word=FAIL \
        left="12 segments of a download left beneath, 16896 bytes, 16128 of them once each, in [1-6] moments, [0-9]+ bytes the most in one; "
    for fact in "fact: download: 0 segments of a download left beneath, 0 bytes; the app read [1-9].*; it held none" "ok   download: nothing of a download" \
        "fact: download-kept: $left.*; held 6 times, after 4 to 4 ms" "fact: download-list: $left" "fact: download-address: $left" \
        "$word download-kept: nothing of a download" "$word download-list: nothing of a download" "$word download-address: nothing of a download" \
        "fact: download-other: 0 segments of a download left beneath, 0 bytes; " \
        "fact: download-death: 0 segments of a download left beneath, 0 bytes; .* under way at 1 of the 1 times without the VPN"; do
        grep -qE "^$fact" "$out/run/summary.txt" || fail "'$fact' was not told"
    done
    [ "$(grep "the lab's tool is" "$out/run/run.log" | cut -d' ' -f6 | paste -sd' ')" = "there gone there gone" ] || fail "the lab's tool did not come and go twice"
    [ "$(grep -cF "Android lost the consent of the lab's VPN" "$out/run/run.log")" = 1 ] || fail "a lost consent of the lab's VPN was not given again once"
    dead="ok   other-dead: the tunnel stays off"
    [ "$fault" != breaks ] || dead="FAIL other-dead: it broke off: the lab's VPN did not come up"
    grep -qF "$dead" "$out/run/summary.txt" || fail "'$dead' was not judged"
    spared="ok   spared: a connection that rests lives through the setup" busy="fact: busy: the straight app's open connection broke off 0 times"
    whole="fact: whole: set up again after an update, its routes made whole: without the VPN 1 times" quietly="fact: list-quiet: no app going through a tool"
    [ "$fault" != heedless ] || spared="FAIL spared: it broke off: the tunnel was set up again while an app sent" \
        busy="FAIL busy: it broke off: an app that goes on sending keeps the tunnel's routes in halves" \
        whole="FAIL whole: it broke off: with an app routed, the tunnel was set up again" quietly="FAIL list-quiet: it broke off: the list was changed while an app sent"
    cut="ok   cut-off: the network part's own test says clear before it and held after it, clear and held being right, and its notice shows"
    [ "$fault" != heedless ] || cut="FAIL cut-off: the network part's own test says clear before it and clear after it"
    for said in "$spared" "$busy" "$whole" "$quietly" "$cut" "ok   real-time: a connection that rests lives through the setup" \
        "ok   update: the network part's own test of the filter says clear, as Android's map does" \
        "ok   the network part's own test of the filter: 0 of its datagrams left the phone" \
        "ok   no connection that the app opened past the tunnel hung once it was back: " \
        "ok   kept: Android destroyed the connections on the tunnel's address 0 times by IPv4"; do grep -qF "$said" "$out/run/summary.txt" || fail "'$said' was not judged"; done
    for back in "update: the tunnel comes back by itself" "death-again: the tunnel comes back by itself" "stopped: the tunnel stays off" \
        "forced: the tunnel stays off" "other-vpn: the tunnel stays off" "crash-loop: it came back 3 times" "unkept: the tunnel comes back by itself" \
        "given-up: the tunnel comes back by itself" "off-on: the tunnel comes back by itself" \
        "stranger: nothing leaves outside the tunnel" "forced-launcher: the tunnel stays off" \
        "list: once the tunnel is back nothing leaves outside it" "busy: once the tunnel is back nothing leaves outside it" \
        "death: once the tunnel is back nothing leaves outside it" "crash-loop: once the tunnel is back nothing leaves outside it" \
        "first: Android lets the network part have its answers" "whole: once the tunnel is back nothing leaves outside it" "whole: Android lets the network part have its answers" \
        "update-on: Android lets the network part have its answers" \
        "wiped: back as it was: the copy there, held false; since then 0 left outside" "wiped-held: back holding every app: the copy not there" \
        "wiped: the job in Android's memory is as large before the wipe as after it (65600, 65600)"; do
        case $fault:$back in heedless:whole:* | heedless:busy:*) continue ;; esac
        grep -qF "ok   $back" "$out/run/summary.txt" || fail "'$back' was not judged"
    done
    grep -qF "ok   together: two changes of the list set the tunnel up again 1 times" "$out/run/summary.txt" || fail "two changes taken together were not judged"
    grep -qE "^fact: list: .*; the network part says list 80 ms, " "$out/run/summary.txt" || fail "what the network part says of a stretch was not told"
    grep -qF "ok   still-locked: nothing leaves outside the tunnel" "$out/run/summary.txt" || fail "the case with connections blocked was not judged"
    # The two starts that the phases ask for, one after a case that broke off, and on Android 10 those between the cases of the first.
    starts=$(grep -c '^started$' "$out/run/run.txt")
    if [ "$sdk" -gt 29 ]; then
        due=2
        [ "$fault" != breaks ] || due=3
        [ "$fault" != heedless ] || due=6
        [ "$starts" = "$due" ] || fail "the emulator was started anew $starts times, not $due"
    else
        # And not before each case, as where more than the routed app's flows are counted: a real start takes a minute and more.
        cases=$(grep -c '^begin ' "$out/run/run.txt")
        [ "$starts" -gt 2 ] && [ "$starts" -lt $((cases / 2)) ] || fail "the emulator was started anew $starts times in $cases cases, not 3 to half as often"
        grep -q "^fact: Android 10's pace: at the most " "$out/run/summary.txt" || fail "Android 10's pace was not told"
    fi
    [ -z "${HANDOVER_SHOW:-}" ] || cat "$out/run/summary.txt"
)
judged 0 "" 35 0 &
one=$!
judged 1 leaks 35 1 &
other=$!
judged 1 breaks 35 2 &
broken=$!
judged 0 "" 29 3 &
ten=$!
judged 1 heedless 35 4 &
heedless=$!
# Each read by itself: in a list joined by "&&", set -e passes a failure of the first by.
bad=0
for run in "$one" "$other" "$broken" "$ten" "$heedless"; do wait "$run" || bad=1; done
[ "$bad" = 0 ] || exit 1
echo "== lab/handover/test-run.sh passed: every case on a made-up device, one with nothing leaving, one with a lookup, one with a case that breaks off, one that spares no app, one on Android 10"
