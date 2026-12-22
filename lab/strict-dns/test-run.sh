#!/usr/bin/env bash
# lab/strict-dns/rounds.sh's and boots.sh's paths on a made-up device (test_device.py), with the real server and the real
# reader, no emulator: every kind of round, the reading held; a network that carries connections with no route, a lookup that
# never resolves and a loop that takes no route each told; a run begun with an always-on VPN refused; and boots, one dead
# among them, with the check on the first dead one and the first of the others.
#
#   lab/strict-dns/test-run.sh
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
mkdir "$WORK/bin"
printf '#!/usr/bin/env bash\nexec python3 -I %q adb "$@"\n' "$HERE/test_device.py" >"$WORK/bin/adb"
# The waits of a real device are none here. And no test of this file looks for another's emulators, nor ends one.
printf '#!/usr/bin/env bash\nexec %q 0.02\n' "$(command -v sleep)" >"$WORK/bin/sleep"
for never in pkill pgrep docker; do
    printf '#!/usr/bin/env bash\necho "%s was called" >>%q\nexit 1\n' "$never" "$WORK/never" >"$WORK/bin/$never"
done
chmod +x "$WORK"/bin/*
export PATH="$WORK/bin:$PATH" ANDROID_SERIAL=emulator-5554
FRESH='"wifi": true, "routes": true, "strict": false, "loop": false, "part": true'
fail() { echo "lab/strict-dns/test-run.sh: $1" >&2; [ -z "${2:-}" ] || cat "$2" >&2; exit 1; }

# The rounds as verify-private-dns.sh sources them, with that check's functions made up: a name resolves by the provider only
# under strict mode over a network that carries connections. $1 names the run, $2 is more of the device's state. Side by
# side, each on ports of its own, far from the lab's: "started" begins one, "ended" waits for it.
PORTS=23790
declare -A RUNS=()
started() { PORTS=$((PORTS + 300)); HOST_PORTS_FIRST=$PORTS rounds "$@" & RUNS[$1]=$!; }
ended() { wait "${RUNS[$1]}" || fail "$1: the rounds ended with $?" "$WORK/$1.said"; }
rounds() (
    out="$WORK/$1"
    export TEST_STATE="$WORK/$1.json" STRICT_DNS_OUT="$out" STRICT_DNS_WINDOW=1 STRICT_DNS_SETTLE=0
    export STRICT_DNS_KINDS="as-is dead as-is off dead-off"
    echo "{$FRESH${2:+, $2}}" >"$TEST_STATE"
    ROOT="$ROOT" bash -c '
        set -euo pipefail
        PKG=org.visadahyu.datapavan.advanced PROVIDER=10.153.53.1
        . "$ROOT/scripts/adb-ui.sh"
        cleanup() { echo cleaned >>"$STRICT_DNS_OUT.cleaned"; }
        fail() { echo "FAILED: $*" >&2; exit 1; }
        lookup() {
            [[ $(cat "$TEST_STATE") == *slow-names* ]] && { echo failed; return; }
            local answer n=${1#name-}
            answer=$(adb shell toybox nc)
            if [[ $answer == *pong* ]]; then echo "10.53.0.$((${n%%.*} % 256))"; else echo failed; fi
        }
        trap '\''"$CHECK_CLEANUP"'\'' EXIT
        . "$ROOT/lab/strict-dns/rounds.sh"
        exit 0
    ' >"$out.said" 2>&1
)
# The reader ends the run $1 with $2, and its summary says each of the others.
judged() {
    local run=$1 want=$2 code=0 said
    shift 2
    python3 -I "$HERE/read.py" rounds "$WORK/$run" >/dev/null || code=$?
    [ "$code" = "$want" ] || fail "$run: the reader ended with $code, not $want" "$WORK/$run/summary.txt"
    for said in "$@"; do grep -qF "$said" "$WORK/$run/summary.txt" || fail "$run: '$said' was not told" "$WORK/$run/summary.txt"; done
}

started whole
started live '"fault": "live-network"'
started names '"fault": "slow-names"'
started loop '"fault": "whole-wifi"'
# An emulator whose Wi-Fi came up dead by itself, which is what the run is for.
started natural '"routes": false'
started held '"always_on": "org.example.vpn"'

ended whole
judged whole 0 "as-is: passed: 2" "dead: failed (default-without-routes): 1" "off: passed: 1" "dead-off: failed (default-without-routes): 1" \
    "strict mode off: connections pass again" "the reading held in every round"
[ -e "$WORK/whole.cleaned" ] || fail "the check's own cleanup did not run"
kept=$(zcat "$WORK/whole/round-02-dead/connectivity.txt.gz") || fail "a failed round kept no account of Android's"
[[ $kept == *"Active default network: 100"* && $kept != *VALIDATED* ]] || fail "a failed round's account is not of the moment it failed in: $kept"
[ ! -e "$WORK/whole/round-01-as-is/connectivity.txt.gz" ] || fail "a round that passed was kept as a failed one"
ended live
judged live 1 "the reading did not hold in: round-02-dead, round-05-dead-off"
ended names
judged names 1 "as-is: failed (names-only): 2"
ended loop
judged loop 2 "not made" "mobile data was not the default network beside the Wi-Fi"
ended natural
judged natural 0 "caught without being made: round-01-as-is"
if wait "${RUNS[held]}"; then fail "the rounds began with an always-on VPN"; fi
grep -q "always_on_vpn_app is set" "$WORK/held.said" || fail "an always-on VPN was not named" "$WORK/held.said"

# The boots: the second and the third come up dead.
export TEST_STATE="$WORK/boots.json"
echo "{$FRESH, \"deaths\": 2}" >"$TEST_STATE"
# The next boot's state is there once the one before is stopped, so that nothing waits on the made-up emulator's own start.
printf '#!/usr/bin/env bash\necho "$*" >>%q\n' "$WORK/started" >"$WORK/bin/emulator"
printf '#!/usr/bin/env bash\nexec python3 -I %q boot\n' "$HERE/test_device.py" >"$WORK/bin/stop"
cat >"$WORK/bin/check" <<'EOF'
#!/usr/bin/env bash
[[ $(cat "$TEST_STATE") == *'"routes": true'* ]] && exit 0
echo "PRIVATE DNS CHECK FAILED: under strict Private DNS with an app routed, probe.dnslab.test did not resolve by the provider: 'failed'" >&2
exit 1
EOF
chmod +x "$WORK"/bin/{emulator,stop,check}
echo pinned >"$WORK/mark"
TEST_FINGERPRINT=$("$ROOT/scripts/emulator-image.sh" fingerprint 34)
export TEST_FINGERPRINT
boots() {
    GITHUB_ACTIONS=true PIN_MARK="$WORK/mark" STRICT_DNS_SETTLE=0 STRICT_DNS_EMULATOR="$WORK/bin/emulator" STRICT_DNS_STOP="$WORK/bin/stop" \
        STRICT_DNS_CHECK="$WORK/bin/check" "$HERE/boots.sh" --out "$WORK/$1" --until "$2" -- -no-window -no-snapshot >"$WORK/$1.said" 2>&1
}
boots boots 12 || fail "the boots ended with $?" "$WORK/boots.said"
for said in "boot-01: Wi-Fi alive" "boot-02: Wi-Fi dead" "boot-03: Wi-Fi dead" "boot-04: Wi-Fi alive" "dead in 2" "the reading held in every boot"; do
    grep -qF "$said" "$WORK/boots/summary.txt" || fail "the boots: '$said' was not told" "$WORK/boots/summary.txt"
done
[ "$(cat "$WORK/boots/boot-01/step.txt")" = passed ] && [ "$(cat "$WORK/boots/boot-02/step.txt")" = failed ] && [ ! -e "$WORK/boots/boot-04/step.txt" ] ||
    fail "the check did not run on the first boot of each kind alone" "$WORK/boots/summary.txt"
grep -q -- "-avd test -port 5554 -wipe-data -no-window -no-snapshot" "$WORK/started" || fail "the emulator was not started on wiped data" "$WORK/started"
if TEST_FINGERPRINT=another boots unpinned 5; then fail "the boots began on an image that is not pinned"; fi
if GITHUB_ACTIONS="" "$HERE/boots.sh" --out "$WORK/off-ci" -- -no-window >/dev/null 2>&1; then fail "the boots began outside CI"; fi
[ ! -e "$WORK/never" ] || fail "a test looked for another's emulators or containers" "$WORK/never"
echo "lab/strict-dns: the rounds and the boots on a made-up device, each fault told"
