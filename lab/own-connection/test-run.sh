#!/usr/bin/env bash
# lab/own-connection/run.sh's paths on a made-up device (test_device.py), its night 300 times faster than the clock, with the
# real server and the real check, no emulator:
#
# - the phases force Doze's steps in their order, with the screen off and the device off its charger, try again where
#   Android refuses a step, and give the device back at the end;
# - the apps the table exempts are exempted and no other, and the app built for push is woken once a phase that says so,
#   each time with the network opened to it first;
# - nothing is asked of Advanced in the night, which would lift Android's freezer;
# - the files are what the check reads: it finds each app at the server, in the log and in the trace, and stops only at a
#   night of some seconds;
# - where the device refuses deep Doze, the check says so and judges nothing.
#
#   lab/own-connection/test-run.sh
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
WORK=$(mktemp -d)
DEVICE=""
trap '[ -z "$DEVICE" ] || kill "$DEVICE" 2>/dev/null || true; rm -rf "${WORK:?}"' EXIT
PEM="$ROOT/build/connection-fixture/server.pem"
[ -s "$PEM" ] || { echo "no $PEM: run lab/own-connection/fixture/build.sh first" >&2; exit 2; }
mkdir "$WORK/bin"
printf '#!/usr/bin/env bash\nexec python3 -I %q adb "$@"\n' "$HERE/test_device.py" >"$WORK/bin/adb"
chmod +x "$WORK/bin/adb"
: >"$WORK/advanced.apk"
export OWN_CONNECTION_SPEED=300 PATH="$WORK/bin:$PATH"

for mode in plain no-deep; do
    out="$WORK/$mode"
    mkdir "$out"
    export TEST_DEVICE="$out/device"
    python3 -I "$HERE/test_device.py" serve "$TEST_DEVICE" "$PEM" "$mode" 2>"$out/device.txt" &
    DEVICE=$!
    for _ in $(seq 1 50); do [ ! -S "$TEST_DEVICE" ] || break; sleep 0.1; done
    port=$(python3 -I -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')
    code=0
    GITHUB_ACTIONS="" timeout 300 "$HERE/run.sh" --serial emulator-5554 --out "$out/run" --port "$port" --advanced "$WORK/advanced.apk" \
        >"$out/said.txt" 2>&1 || code=$?
    kill "$DEVICE"
    wait "$DEVICE" 2>/dev/null || true
    DEVICE=""
    fail() { echo "lab/own-connection/test-run.sh: $mode: $1" >&2; for file in "$out/said.txt" "$out/device.txt" "$TEST_DEVICE.history"; do tail -n 40 "$file" >&2; done; exit 1; }
    [ "$code" = 2 ] || fail "run.sh ended with $code, not 2"
    summary=$(cat "$out/run/summary.txt")
    missing=$(grep '^missing: ' <<<"$summary" || true)
    if [ "$mode" = no-deep ]; then
        grep -q "^missing: the phase deep was not Doze's" <<<"$missing" || fail "the check did not say that there was no deep Doze"
        continue
    fi
    [ "$(wc -l <<<"$missing")" = 1 ] && grep -q "^missing: the night was -\{0,1\}0\.[0-9]* min alone$" <<<"$missing" || fail "the check misses more than the night's length: $missing"
    [ "$(grep -c '^drain ' "$out/run/run.txt")" = 1 ] && [ "$(find "$out/run" -name 'trace-*.bin' | wc -l)" = 1 ] || fail "the trace was not drained once"
    ! sed -n '/^battery unplug$/,/^battery reset$/p' "$TEST_DEVICE.history" | grep -q "^asked Advanced$" || fail "Advanced was asked in the night"
    grep -q "^asked Advanced$" "$TEST_DEVICE.history" || fail "the made-up device does not say when Advanced is asked"
    steps=$(grep -vE '^(exempt|opened|tempwhitelist|woken|asked Advanced|key KEYCODE_HOME)' "$TEST_DEVICE.history" | paste -sd, -)
    wanted="key KEYCODE_WAKEUP,battery unplug,disable all,key KEYCODE_SLEEP,enable all,force-idle light,step light,force-idle deep,force-idle deep,step deep,force-idle deep,unforce,enable all,battery reset,key KEYCODE_WAKEUP"
    [ "$steps" = "$wanted" ] || fail "the night's steps were $steps"
    [ "$(sed -n 's/^exempt //p' "$TEST_DEVICE.history" | sed 's/.*\.//' | paste -sd, -)" = fgsx,nonex,svcx ] || fail "other apps were exempted"
    [ "$(grep -A1 '^tempwhitelist .*\.push$' "$TEST_DEVICE.history" | grep -c '^woken$')" = 5 ] || fail "the app built for push was not woken five times"
    ! grep -q "Traceback" "$out/device.txt" || fail "the made-up device failed"
done
echo "== lab/own-connection/test-run.sh passed: the night's steps, its files, and a device that refuses deep Doze"
