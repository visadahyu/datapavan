#!/usr/bin/env bash
# lab/own-connection/run.sh's paths on a made-up device (test_device.py), with the real server and the real check, no
# emulator. The night is whole, by a clock of its own: each `sleep` of the script moves it on by what it asks and returns at
# once, and nothing else moves it, so that what the test asserts does not depend on how fast this computer is.
#
# - the phases force Doze's steps in their order, with the screen off and the device off its charger, try again where
#   Android refuses a step, and give the device back at the end, again where it did not take it the first time;
# - each phase lasts what check.py's table says, to the second, with a sample every 30 s;
# - the apps the table exempts are exempted and no other, and the app built for push is woken once a phase that says so,
#   each time with the network opened to it first;
# - nothing is asked of Advanced in the night, which would lift Android's freezer;
# - the files are what the check reads: every phase is what it is called, each app's connections are at the server, in the log
#   and in the trace, and it misses only what the device never made: a connection kept with signs of life;
# - the run begins once the tunnel's routes are whole, and asks for them where they are not;
# - in the visits the app that returns comes to the screen and leaves it twice, and no Doze is forced;
# - where the device refuses deep Doze, the check says so and judges nothing, and where it cannot be given back, the run says
#   so and does not end as if it were.
#
#   lab/own-connection/test-run.sh
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
PEM="$ROOT/build/connection-fixture/server.pem"
[ -s "$PEM" ] || { echo "no $PEM: run lab/own-connection/fixture/build.sh first" >&2; exit 2; }
mkdir "$WORK/bin"
printf '#!/usr/bin/env bash\nexec python3 -I %q adb "$@"\n' "$HERE/test_device.py" >"$WORK/bin/adb"
# The clock's one hand, whole seconds alone. Written aside and renamed: the device and the server read it at any moment.
cat >"$WORK/bin/sleep" <<'SLEEP'
#!/usr/bin/env bash
[[ ${1:-} =~ ^[0-9]+$ ]] || { echo "the made-up clock moves by whole seconds, not '${1:-}'" >&2; exit 2; }
now=$(<"$OWN_CONNECTION_CLOCK")
echo $((now + $1 * 1000)) >"$OWN_CONNECTION_CLOCK.new"
mv "$OWN_CONNECTION_CLOCK.new" "$OWN_CONNECTION_CLOCK"
SLEEP
chmod +x "$WORK/bin/adb" "$WORK/bin/sleep"
: >"$WORK/advanced.apk"
: >"$WORK/basic.apk"

# One run of the script, in a shell of its own: each has a device, a clock and a port of its own, so that all go side by side.
try_mode() (
    mode=$1
    out="$WORK/$mode"
    mkdir "$out"
    export TEST_DEVICE="$out/device" OWN_CONNECTION_CLOCK="$out/clock"
    echo 1797900000000 >"$OWN_CONNECTION_CLOCK"
    fail() {
        echo "lab/own-connection/test-run.sh: $mode: $1" >&2
        for file in "$out/said.txt" "$out/device.txt" "$TEST_DEVICE.history"; do tail -n 40 "$file" >&2; done
        exit 1
    }
    python3 -I "$HERE/test_device.py" serve "$TEST_DEVICE" "$PEM" "$mode" 2>"$out/device.txt" &
    DEVICE=$!
    trap 'kill "$DEVICE" 2>/dev/null || true' EXIT
    for _ in $(seq 1 600); do [ ! -S "$TEST_DEVICE" ] || break; sleep 0.1; done
    port=$(python3 -I -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')
    code=0
    plan=night
    [ "$mode" != visits ] || plan=visits
    # The bound is for a run that hangs, never for a slow one.
    PATH="$WORK/bin:$PATH" GITHUB_ACTIONS="" timeout 1200 "$HERE/run.sh" --serial emulator-5554 --out "$out/run" --port "$port" --plan "$plan" --seed 5 \
        --advanced "$WORK/advanced.apk" --basic "$WORK/basic.apk" >"$out/said.txt" 2>&1 || code=$?
    kill "$DEVICE"
    wait "$DEVICE" 2>/dev/null || true
    if [ "$mode" = stuck ]; then
        [ "$code" = 1 ] && grep -q '^!! DOZE IS STILL FORCED on emulator-5554' "$out/said.txt" ||
            fail "run.sh ended with $code, and did not say that the device is still in Doze"
        ! grep -q '^ended' "$out/run/run.txt" || fail "a run that could not give the device back says that it ended"
        exit 0
    fi
    [ "$code" = 2 ] || fail "run.sh ended with $code, not 2"
    summary=$(cat "$out/run/summary.txt")
    missing=$(grep '^missing: ' <<<"$summary" || true)
    if [ "$mode" = no-deep ]; then
        grep -q "^missing: the phase deep was not Doze's" <<<"$missing" || fail "the check did not say that there was no deep Doze"
        exit 0
    fi
    [ "$missing" = "missing: the server saw no app keep a connection, so that there was nothing to state" ] ||
        fail "the check misses more than what the device never made: $missing"
    [ "$(python3 -I "$HERE/check.py" --phases "$plan" | cut -d' ' -f1,2)" = "$(awk '{ print $1, $3 - $2 }' "$out/run/phases.tsv")" ] ||
        fail "the phases did not last what the table says: $(paste -sd';' "$out/run/phases.tsv")"
    samples=$(python3 -I "$HERE/check.py" --phases "$plan" | awk '{ n += int(($2 + 29) / 30) } END { print n }')
    [ "$(wc -l <"$out/run/states.tsv")" = "$samples" ] || fail "$(wc -l <"$out/run/states.tsv") samples, not $samples"
    grep -q '^routes whole$' "$out/run/run.txt" && grep -q '^setups-before 2$' "$out/run/run.txt" && grep -q '^setups-after 2$' "$out/run/run.txt" ||
        fail "the run did not wait for whole routes: $(grep -E '^(routes|setups)' "$out/run/run.txt" | paste -sd, -)"
    apps=$(python3 -I "$HERE/check.py" --roles "$plan" 5 | wc -l)
    if [ "$mode" = visits ]; then
        [ "$(grep -c '^ok   log: .*: 1 connection(s) at the server, 1 of them in the log$' <<<"$summary")" = "$apps" ] || fail "an app's connection is not at the server and in the log"
        [ "$(grep -E '^(shown|left) ' "$TEST_DEVICE.history" | sed 's/ .*\./ /' | paste -sd, -)" = "shown returns,left returns,shown returns,left returns" ] ||
            fail "the app that returns did not come and go twice: $(grep -E '^(shown|left) ' "$TEST_DEVICE.history" | paste -sd, -)"
        # Until the screen is read, which begins with a page and turns the screen off and on once, under the profile.
        ! sed '/^page /,$d' "$TEST_DEVICE.history" | grep -qE '^(battery|force-idle|key KEYCODE_SLEEP)' || fail "the visits forced Doze, or turned the screen off"
        [ "$(grep -c '^ok   pages ' "$out/run/pages.txt")" = 5 ] && ! grep -qE '^(FAIL|missing)' "$out/run/pages.txt" || fail "the screen was not read as it stood: $(paste -sd';' "$out/run/pages.txt")"
        pages=$(sed -n 's/^\(page .*\|code .*\|key KEYCODE_SLEEP\)$/\1/p' "$TEST_DEVICE.history" | sed 's/org\.visadahyu\.[a-z.]*\.//' | paste -sd, -)
        wanted="page now fgs,page now player,page now heart,page now returns,page now pool,page now syncs,page audit datapavan,page audit datapavan open"
        wanted+=",page audit advanced,page audit advanced open,key KEYCODE_SLEEP,page now fgs,code set,page now player,code typed,page now fgs,code typed,page now player,code typed"
        [ "${pages//org.visadahyu./}" = "$wanted" ] || fail "the pages read were $pages"
        exit 0
    fi
    [ "$(grep -c '^ok   log: .*: 1 connection(s) at the server, 1 of them in the log$' <<<"$summary")" = $((apps - 1)) ] &&
        grep -q '^ok   log: push: 5 connection(s) at the server, 5 of them in the log$' <<<"$summary" ||
        fail "an app's connection is not at the server and in the log: $(grep ' log: ' <<<"$summary")"
    [ "$(grep -c '^drain ' "$out/run/run.txt")" = 1 ] && [ "$(find "$out/run" -name 'trace-*.bin' | wc -l)" = 1 ] || fail "the trace was not drained once"
    ! sed -n '/^battery unplug$/,/^battery reset$/p' "$TEST_DEVICE.history" | grep -q "^asked Advanced$" || fail "Advanced was asked in the night"
    grep -q "^asked Advanced$" "$TEST_DEVICE.history" || fail "the made-up device does not say when Advanced is asked"
    steps=$(grep -vE '^(exempt|opened|tempwhitelist|woken|asked Advanced|key KEYCODE_HOME)' "$TEST_DEVICE.history" | paste -sd, -)
    wanted="key KEYCODE_WAKEUP,battery unplug,disable all,key KEYCODE_SLEEP,enable all,force-idle light,step light,force-idle deep,force-idle deep"
    wanted+=",step deep,force-idle deep,unforce,enable all,battery reset,unforce,enable all,battery reset,key KEYCODE_WAKEUP"
    [ "$steps" = "$wanted" ] || fail "the night's steps were $steps"
    [ "$(sed -n 's/^exempt //p' "$TEST_DEVICE.history" | sed 's/.*\.//' | paste -sd, -)" = fgsx,nonex,svcx ] || fail "other apps were exempted"
    [ "$(grep -A1 '^tempwhitelist .*\.push$' "$TEST_DEVICE.history" | grep -c '^woken$')" = 5 ] || fail "the app built for push was not woken five times"
    ! grep -q "Traceback" "$out/device.txt" || fail "the made-up device failed"
)
declare -A RUNS=()
for mode in plain visits no-deep stuck; do
    try_mode "$mode" 2>"$WORK/$mode.txt" &
    RUNS[$mode]=$!
done
failed=0
for mode in "${!RUNS[@]}"; do
    wait "${RUNS[$mode]}" || { failed=1; cat "$WORK/$mode.txt" >&2; }
done
[ "$failed" = 0 ] || exit 1
echo "== lab/own-connection/test-run.sh passed: the night's steps, its files, the visits and their pages, a device that refuses deep Doze and one that keeps it"
