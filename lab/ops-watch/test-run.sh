#!/usr/bin/env bash
# lab/ops-watch/run.sh on a made-up device (test_device.py), with the real check and no emulator: the script's every step, on
# Android 10 and 11, and what it says and how it ends where something is wrong. A `sleep` of the script returns at once.
#
#   lab/ops-watch/test-run.sh
set -euo pipefail
exec </dev/null

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
for apk in ops-watch/ops-watch opwatch-probe-peer/opwatch-probe-peer install-sources/store; do
    [ -f "$ROOT/build/$apk.apk" ] || { echo "no build/$apk.apk: run lab/ops-watch/build.sh first" >&2; exit 2; }
done
mkdir "$WORK/bin"
printf '#!/usr/bin/env bash\nexec python3 -I %q adb "$@"\n' "$HERE/test_device.py" >"$WORK/bin/adb"
printf '#!/usr/bin/env bash\n' >"$WORK/bin/sleep"
chmod +x "$WORK/bin/adb" "$WORK/bin/sleep"

# One run on a device of the kind $1, which must end with $2; each further argument is a line its summary must hold.
try() (
    kind=$1 want=$2 code=0
    shift 2
    export TEST_DEVICE="$WORK/$kind.json"
    python3 -I "$HERE/test_device.py" new "$kind"
    PATH="$WORK/bin:$PATH" GITHUB_ACTIONS="" timeout 600 "$HERE/run.sh" --serial emulator-5554 --out "$WORK/$kind" >"$WORK/$kind.txt" 2>&1 || code=$?
    fail() {
        echo "lab/ops-watch/test-run.sh: $kind: $1" >&2
        tail -n 60 "$WORK/$kind.txt" >&2
        exit 1
    }
    [ "$code" = "$want" ] || fail "run.sh ended with $code, not $want"
    # Whatever one case ends as, the rest run: each has its file, whole, and the run says that it ended.
    [ "$(grep -lx end "$WORK/$kind"/cases/*.txt | wc -l)" = "$(python3 -I "$HERE/check.py" --cases 29 | wc -l)" ] && grep -q '^ended ' "$WORK/$kind/run.txt" ||
        fail "not every case ran to its end"
    ! grep -q 'does not know' "$WORK/$kind/run.log" "$WORK/$kind.txt" || fail "run.sh asked what the made-up device does not know"
    for line in "$@"; do
        grep -qxF -- "$line" "$WORK/$kind/summary.txt" || fail "its summary does not say: $line"
    done
    # A run that holds says so of each expectation, and one that does not says which.
    if [ "$want" = 0 ]; then
        ! grep -q 'DOES NOT HOLD' "$WORK/$kind/summary.txt" || fail "it ended with 0 and does not hold"
    fi
    echo "ok: $kind"
)

pids=()
try ten 0 "told: holds" "missed: holds" "proven: holds" "guided: holds" \
    "case vpn-consent: peer ACTIVATE_VPN: ignore to allow; told: peer ACTIVATE_VPN" \
    "case install-asked: store REQUEST_INSTALL_PACKAGES: default to deny; told: store REQUEST_INSTALL_PACKAGES" \
    "case killed: peer SYSTEM_ALERT_WINDOW: default to allow; told: nothing" & pids+=($!)
try eleven 0 "unwatched: holds" "agrees: holds" "case overlay-allowed: peer SYSTEM_ALERT_WINDOW: default to allow; told: not watched" \
    "case overlay-off: peer SYSTEM_ALERT_WINDOW: allow to deny; told: not watched" & pids+=($!)
try deaf-to-vpn 3 "told: DOES NOT HOLD" "missed: holds" "  vpn-consent: peer's ACTIVATE_VPN changed and was told 0 times" "brought: holds" & pids+=($!)
try no-gear 0 'not measured: vpn-forgotten: no "Settings" on the screen' & pids+=($!)
try stays 0 "alive: holds" & pids+=($!)
try no-restart 3 "brought: DOES NOT HOLD" "  restarted: the emulator did not come back from its restart" & pids+=($!)
try no-switch 3 "brought: DOES NOT HOLD" '  usage-on: no "Permit usage access" on the screen' '  guided-change: no "Permit usage access" on the screen' & pids+=($!)
failed=0
for pid in "${pids[@]}"; do wait "$pid" || failed=1; done
# Which way the watcher's process was ended is in the case's file.
grep -qx 'how kill' "$WORK/ten/cases/killed.txt" && grep -qx 'how force-stop' "$WORK/stays/cases/killed.txt" ||
    { echo "the case does not say how the process was ended" >&2; failed=1; }
# A folder that already holds a run is refused, and so is a version with no cases.
export TEST_DEVICE="$WORK/ten.json"
! PATH="$WORK/bin:$PATH" "$HERE/run.sh" --serial emulator-5554 --out "$WORK/ten" >/dev/null 2>&1 || { echo "a second run in one folder was not refused" >&2; failed=1; }
sed -i 's/"sdk": 29/"sdk": 31/' "$TEST_DEVICE"
! PATH="$WORK/bin:$PATH" "$HERE/run.sh" --serial emulator-5554 --out "$WORK/other" >/dev/null 2>&1 || { echo "Android 12 was not refused" >&2; failed=1; }
exit "$failed"
