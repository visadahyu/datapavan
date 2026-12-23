#!/usr/bin/env bash
# The check of the SIM's lines and of the page "Your number and your SIM" on an emulator (ADR 0050, decisions 1 and 3;
# docs/YOUR-NUMBER.md).
#
# 1. The app list's filter "Installed by the phone's software" has the card of the SIM. Where Android's own properties say
#    that the SIM is loaded, the card gives the operator's name, codes and country as they stand there, and says that
#    Datapavan has no carrier privileges; in every other state it gives no operator, and says which state it is.
# 2. The same with airplane mode on (Android 11 and later, where adb can set it): the card follows the state the SIM is in
#    then, which is printed, since it is the maker's to say whether a phone reads its SIM with the radio off.
# 3. "About your number and your SIM" on the phone's page opens the page, with its title and its eight sections, and Back
#    returns.
#
# It taps no link of the page, so no browser opens. Only for emulators: it changes airplane mode, and puts it back. Run
# scripts/smoke.sh first, which installs the debug APK.
#
#   scripts/verify-sim.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DATAPAVAN=org.visadahyu.datapavan
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

if [ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" != "1" ] && [ "$(adb shell getprop ro.boot.qemu | tr -d '\r')" != "1" ]; then
    echo "verify-sim.sh changes airplane mode and runs on emulators only" >&2
    exit 2
fi

SCREENS=$(mktemp -d)
CHECK_DUMPS=$SCREENS
AIRPLANE=""
cleanup() {
    [ -z "$AIRPLANE" ] || adb shell cmd connectivity airplane-mode disable >/dev/null 2>&1 || true
    adb shell rm -f "$DUMP" >/dev/null 2>&1 || true
    rm -rf "$SCREENS"
}
check_evidence_on cleanup

fail() {
    check_failed "$*"
    echo "VERIFY FAILED: $*" >&2
    exit 1
}

prop() { adb shell getprop "$1" </dev/null | tr -d '\r'; }

# What $1 holds for the SIM slot $2, from Android's list of one value per slot.
slot_of() { prop "$1" | cut -d, -f"$2"; }

# The filter's chip, in a row that scrolls sideways: tapped once it is on the screen.
tap_filter() {
    local row left top right bottom
    for _ in $(seq 1 10); do
        dump_screen || return 1
        if adb shell cat "$DUMP" </dev/null | grep "resource-id=\"$1\"" >/dev/null; then
            tap_dumped_id "$1"
            return
        fi
        # "left top right bottom" of the last chip on the screen: from its middle to the screen's left edge.
        row=$(adb shell cat "$DUMP" </dev/null | grep -o '<node [^>]*resource-id="filter-[^>]*>' | tail -1 |
            grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | paste -d' ' - - - -)
        [ -n "$row" ] || return 1
        read -r left top right bottom <<<"$row"
        adb shell input swipe $(((left + right) / 2)) $(((top + bottom) / 2)) 20 $(((top + bottom) / 2)) 400 </dev/null
        sleep 1
    done
    return 1
}

# The texts of the SIM's card, one per line, without the marks that hold each value's direction. The card's last line is
# the one on its limits, or the one of a device with no radio.
CARD=""
CARDS=0
read_card() {
    local screen
    CARD=""
    CARDS=$((CARDS + 1))
    start_audit || fail "the audit overview did not appear"
    open_tab apps || fail "no apps destination"
    tap_filter filter-phone_installed || fail "no filter \"Installed by the phone's software\""
    scroll_to_id sim-card || fail "no card of the SIM under the filter"
    for n in $(seq 1 8); do
        screen="$SCREENS/card-$CARDS-$n.xml"
        dump_screen || fail "no screen dump of the SIM's card"
        adb shell cat "$DUMP" </dev/null >"$screen" || fail "the dump of the SIM's card could not be read"
        CARD+=$(grep -o 'text="[^"]\+"' "$screen" | sed 's/^text="//; s/"$//' | perl -CSD -pe 's/[\x{2066}-\x{2069}]//g')$'\n'
        ! grep -q -e '^Android does not record which SIM' -e '^This device has no mobile radio' <<<"$CARD" || return 0
        swipe_up dumped
    done
    fail "the SIM's card has no last line"
}
on_card() { grep -q -F -x -e "$1" <<<"$CARD" || fail "the SIM's card does not say \"$1\""; }
not_on_card() { ! grep -q -e "^$1" <<<"$CARD" || fail "the SIM's card says \"$1\" of a SIM that is $2"; }

# The card against Android's own properties, of the slot that is loaded, else of the first.
check_card() {
    local states state slot name code iso country
    states=$(prop gsm.sim.state)
    slot=$(tr ',' '\n' <<<"$states" | grep -n -m1 -x -e LOADED -e READY | cut -d: -f1 || true)
    state=$(cut -d, -f"${slot:-1}" <<<"$states")
    read_card
    if [ -n "$slot" ]; then
        name=$(slot_of gsm.sim.operator.alpha "$slot")
        code=$(slot_of gsm.sim.operator.numeric "$slot")
        iso=$(slot_of gsm.sim.operator.iso-country "$slot")
        [ -n "$code" ] || fail "Android's own properties hold no code of a SIM that is $state"
        [ -z "$name" ] || on_card "Operator: $name"
        on_card "Codes: MCC ${code:0:3}, MNC ${code:3}"
        if [ -n "$iso" ]; then
            country=$(grep '^Country of the operator: .' <<<"$CARD" | head -1) || fail "the SIM's card names no country, and Android gives $iso"
            [ "$iso" != us ] || [ "$country" = "Country of the operator: United States" ] || fail "the SIM's card says \"$country\" for us"
        fi
        grep -q 'Android says that Datapavan has none' <<<"$CARD" || fail "the SIM's card has no self-check of carrier privileges"
        echo "ok: $1: the SIM is $states, and the card gives its operator (${name:-no name}, $code, ${iso:-no country}) and the self-check"
    else
        not_on_card "Operator: " "$states"
        not_on_card "Codes: " "$states"
        # Android calls the SIM absent only where every slot is empty, and unknown where another one holds something.
        case $states in
            ABSENT | ABSENT,ABSENT) on_card "Android shows no SIM, and no eSIM in use." ;;
            PIN_REQUIRED | PUK_REQUIRED) grep -q '^The SIM is locked' <<<"$CARD" || fail "the SIM's card does not say that the SIM is locked" ;;
            *) grep -q -e 'Android does not show the SIM now' -e '^Android shows no SIM' <<<"$CARD" || fail "the SIM's card does not say that the SIM cannot be read" ;;
        esac
        echo "ok: $1: the SIM is ${states:-in no state}, and the card gives no operator"
    fi
}

sdk=$(prop ro.build.version.sdk)
echo "== The SIM and the page on it, on Android $(prop ro.build.version.release) (API $sdk)"
run_mark=$(log_mark)

# 1. and 2. The card, then with airplane mode on.
check_card "airplane mode off"
if [ "$sdk" -ge 30 ]; then
    AIRPLANE=1
    adb shell cmd connectivity airplane-mode enable </dev/null >/dev/null
    # The radio takes some seconds to go off, and the SIM's state to follow.
    sleep 10
    [ "$(adb shell settings get global airplane_mode_on </dev/null | tr -d '\r')" = 1 ] || fail "airplane mode did not go on"
    check_card "airplane mode on"
    adb shell cmd connectivity airplane-mode disable </dev/null >/dev/null
    AIRPLANE=""
else
    echo "note: airplane mode is not checked: adb cannot set it on Android 10"
fi

# 3. The page, from the phone's page.
start_audit || fail "the audit overview did not appear"
open_tab phone || fail "no phone destination"
scroll_to_id number-open || fail "no \"About your number and your SIM\" on the phone's page"
tap_id number-open || fail "\"About your number and your SIM\" could not be tapped"
within 10 has_id number-page || fail "the page on the number and the SIM did not open"
for section in "Your number and your SIM" "Codes sent by SMS" "What to use in place of SMS codes" "Each messenger" "Your accounts and your operator" \
    "A PIN for your SIM" "What an operator and a SIM can do" "What they cannot do" "Signs to know"; do
    scroll_to "$section" || fail "expected \"$section\" on the page"
    echo "ok: $section"
done
adb shell input keyevent KEYCODE_BACK </dev/null
within 10 has_id nav-phone || fail "Back did not return to the phone's page"

no_crash_since "$run_mark" "$DATAPAVAN" || fail "$(crash_said $? verify-sim.sh "$DATAPAVAN")"
echo "ok: no crash"
echo "SIM verification passed"
