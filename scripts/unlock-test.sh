#!/usr/bin/env bash
# The test of adb-ui.sh's unlock_by_pin, which unlocks a phone by its PIN: no device, adb stubbed over a made-up phone whose
# keyguard takes each PIN typed as the case says. It also holds the emulator checks to that one way.
#
#   scripts/unlock-test.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"
T=$(mktemp -d)
trap 'rm -rf "${T:?}"' EXIT

# $T/shows and $T/leaves are the keyguard's two states; $T/pins how it takes the PINs still to come, one a line: "taken"
# (the keyguard goes), "lost" (no bouncer yet), "stuck" (it is on its way out for good, as on CI run 51297487823, until the
# screen goes off), "slow" (it is gone three looks later); $T/typed and $T/off count the PINs and the screen's turnings off.
adb() {
    local take left
    [ "$1" = shell ] && shift
    case "$*" in
        "input keyevent KEYCODE_WAKEUP" | "wm dismiss-keyguard") ;;
        "input keyevent KEYCODE_SLEEP")
            echo off >>"$T/off"
            echo true >"$T/shows"
            echo false >"$T/leaves"
            ;;
        "input text 1111") echo typed >>"$T/typed" ;;
        "input keyevent KEYCODE_ENTER")
            # A keyguard on its way out reads no PIN.
            [ "$(cat "$T/leaves")" = false ] || return 0
            take=$(head -1 "$T/pins")
            sed -i 1d "$T/pins"
            case $take in
                taken) echo false >"$T/shows" ;;
                stuck) echo true >"$T/leaves" ;;
                slow) echo true >"$T/leaves"; echo 3 >"$T/looks" ;;
            esac
            ;;
        "dumpsys activity activities")
            left=$(cat "$T/looks")
            if [ "$left" -gt 0 ]; then
                echo $((left - 1)) >"$T/looks"
                if [ "$left" = 1 ]; then echo false >"$T/shows"; echo false >"$T/leaves"; fi
            fi
            echo "  KeyguardController:"
            [ "$(cat "$T/shows")" = unsaid ] ||
                printf '    mKeyguardShowing=%s\r\n    mAodShowing=false\r\n    mKeyguardGoingAway=%s\r\n' "$(cat "$T/shows")" "$(cat "$T/leaves")"
            ;;
        *) echo "unlock-test.sh: adb was asked for \"$*\"" >&2; return 1 ;;
    esac
}
sleep() { :; }

failed=0
# $1 the case, $2 whether the keyguard shows at first, $3 how it takes the PINs, $4 the status wanted, $5 the PINs typed,
# $6 the screen's turnings off.
try() {
    local status=0 typed off
    echo "$2" >"$T/shows"
    echo false >"$T/leaves"
    echo 0 >"$T/looks"
    tr ' ' '\n' <<<"$3" >"$T/pins"
    : >"$T/typed"
    : >"$T/off"
    unlock_by_pin 1111 2>"$T/said" || status=$?
    typed=$(grep -c . "$T/typed" || true)
    off=$(grep -c . "$T/off" || true)
    if [ "$status" != "$4" ] || [ "$typed" != "$5" ] || [ "$off" != "$6" ]; then
        echo "unlock-test.sh: $1: status $status (wanted $4), $typed PINs typed (wanted $5), the screen off $off times (wanted $6);" \
            "it said: $(cat "$T/said")" >&2
        failed=1
    fi
}
try "the PIN is taken" true "taken" 0 1 0
try "no keyguard: nothing is typed" false "taken" 0 0 0
try "a PIN typed before the bouncer is up" true "lost taken" 0 2 0
try "a keyguard left on its way out (run 51297487823)" true "stuck taken" 0 2 1
try "a keyguard that takes its time" true "slow" 0 1 0
try "a keyguard that takes no PIN" true "lost lost lost" 1 3 0
try "a keyguard left on its way out each time" true "stuck stuck stuck" 1 3 2
try "a release that does not say" unsaid "lost" 0 1 0

# No check types the PIN in a way of its own, but verify-onboarding.sh's step 8, where the bouncer is the one its tap of the
# tile opened, and what it waits for is that tap's click.
own=$(grep -nE 'input text "?\$\{?PIN' "$ROOT"/scripts/*.sh | grep -v '/unlock-test\.sh:' || true)
if [ "$(grep -c . <<<"$own")" != 1 ] || ! grep -q '/verify-onboarding\.sh:' <<<"$own"; then
    echo "unlock-test.sh: a PIN typed outside unlock_by_pin (one is known, verify-onboarding.sh's step 8):" >&2
    echo "${own:-none}" >&2
    failed=1
fi
[ "$failed" = 0 ] || { echo "unlock-test.sh: FAILED" >&2; exit 1; }
echo "unlock-test.sh: passed"
