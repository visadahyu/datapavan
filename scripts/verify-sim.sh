#!/usr/bin/env bash
# The check of the SIM's lines and of the page "Your number and your SIM" on an emulator (ADR 0050, decisions 1 and 3;
# docs/YOUR-NUMBER.md).
#
# 1. The app list's filter "Installed by the phone's software" has the card of the SIM, and every line of it is what
#    Android's own properties say of the default SIM, in order: its operator, or the state it is in, the self-check of
#    carrier privileges, and the limits. scripts/sim-card.py judges it, and holds itself to wrong cards in its self-test.
# 2. The card is read again at a return to it: with Datapavan left open and another operator's name written into Android's
#    property meanwhile, the card shows that name when Datapavan comes back, in the same process.
# 3. The same with airplane mode on (Android 11 and later, where adb can set it), and off again: the card follows the state
#    the SIM is in then, which is printed, since it is the maker's to say whether a phone reads its SIM with the radio off.
# 4. "About your number and your SIM" on the phone's page opens the page, every line of it on the screen in its order, read
#    once from its top to its end (scripts/number-page.py judges it by the app's own list), and Back returns.
#
# It taps no link of the page, so no browser opens. Only for emulators of a userdebug image: it changes airplane mode and,
# as root, one property of the SIM, and puts both back. Run scripts/smoke.sh first, which installs the debug APK.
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
NAMES=gsm.sim.operator.alpha
AIRPLANE=""
NAMES_CHANGED=""
NAMES_BEFORE=""
cleanup() {
    [ -z "$AIRPLANE" ] || adb shell cmd connectivity airplane-mode disable >/dev/null 2>&1 || true
    [ -z "$NAMES_CHANGED" ] || adb shell su 0 setprop "$NAMES" "'$NAMES_BEFORE'" >/dev/null 2>&1 || true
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

# The default SIM's slot, counted from 0, from the subscription service's own account; empty where it has none.
default_slot() {
    local account default
    account=$(adb shell dumpsys isub </dev/null | tr -d '\r')
    default=$(sed -n 's/^ *defaultSubId=\(-\{0,1\}[0-9]*\)$/\1/p' <<<"$account" | head -1)
    # Android 14 and later: "Logical SIM slot 0: subId=1"; before: " sSlotIndexToSubId[0]: subIds=0=[1]".
    sed -n -e "s/^ *Logical SIM slot \([0-9]*\): subId=${default:-none}\$/\1/p" \
        -e "s/^ *sSlotIndexToSubId\[\([0-9]*\)\]: subIds=[0-9]*=\[${default:-none}\]\$/\1/p" <<<"$account" | head -1
}

# The operator's name in Android's own list, one value for each of $1 slots, from the telephony service's own account; empty
# where it does not give one for each.
list_names() {
    local names
    names=$(adb shell dumpsys activity service com.android.phone/.TelephonyDebugService </dev/null 2>/dev/null | tr -d '\r' |
        sed -n 's/^ *mCarrierName: //p')
    [ "$(grep -c . <<<"$names")" = "$1" ] || return 0
    sed 's/,/\\,/g' <<<"$names" | paste -sd,
}

# The filter whose chip is $1, in a row that scrolls sideways, tapped until the chip itself says that it is chosen: a touch at
# the screen's edge is Android's Back gesture's, and a tap there can choose nothing (scripts/sim-card.py --filter).
choose_filter() {
    local step what x y to
    for _ in $(seq 1 15); do
        dump_screen || return 1
        adb shell cat "$DUMP" </dev/null >"$SCREENS/filters.xml" || return 1
        step=$(python3 -I "$ROOT/scripts/sim-card.py" --filter "$1" "$WIDTH" "$SCREENS/filters.xml") || return 1
        read -r what x y to <<<"$step"
        case $what in
            chosen) return 0 ;;
            tap) adb shell input tap "$x" "$y" </dev/null ;;
            swipe) adb shell input swipe "$x" "$y" "$to" "$y" 400 </dev/null ;;
            *) return 1 ;;
        esac
        sleep 1
    done
    return 1
}

# The card on the screen, from its top to its last line, against Android's own account of the SIM, read again each time. The
# list stands at its top when the filter was tapped, and is left there by a reading that fitted one screen; any other
# reading scrolls to the top first.
CARD_SAYS=""
AT_TOP=1
card_right() {
    local states n airplane=0
    rm -f "$SCREENS"/card-?.xml
    [ -n "$AT_TOP" ] || scroll_to_top
    AT_TOP=""
    for n in $(seq 1 8); do
        dump_screen || return 1
        adb shell cat "$DUMP" </dev/null >"$SCREENS/card-$n.xml" || return 1
        ! grep -e 'text="Android does not record which SIM' -e 'text="This device has no mobile radio' "$SCREENS/card-$n.xml" >/dev/null || break
        swipe_up dumped
    done
    states=$(prop gsm.sim.state)
    [ "$(adb shell settings get global airplane_mode_on </dev/null | tr -d '\r')" != 1 ] || airplane=1
    CARD_SAYS=$(python3 -I "$ROOT/scripts/sim-card.py" --states "$states" --names "$(prop "$NAMES")" \
        --codes "$(prop gsm.sim.operator.numeric)" --countries "$(prop gsm.sim.operator.iso-country)" --default "$(default_slot)" \
        --lists "$(list_names "$(tr ',' '\n' <<<"$states" | grep -c .)")" --airplane "$airplane" "$SCREENS"/card-?.xml 2>&1) || return 1
    [ "$n" != 1 ] || AT_TOP=1
}
check_card() {
    within 90 card_right || fail "$1: the SIM is '$(prop gsm.sim.state)': ${CARD_SAYS:-the card could not be read}"
    echo "ok: $1: the SIM is $(prop gsm.sim.state): $CARD_SAYS"
}

# Datapavan left with Home, "$@" done meanwhile, and brought back as it was: the same process, not a new start.
while_away() {
    local process
    process=$(adb shell pidof "$DATAPAVAN" </dev/null | tr -d '\r')
    adb shell input keyevent KEYCODE_HOME </dev/null
    sleep 2
    "$@"
    adb shell am start -n "$DATAPAVAN/$DATAPAVAN.MainActivity" </dev/null >/dev/null
    within 20 has_id nav-apps || fail "Datapavan did not come back"
    [ "$(adb shell pidof "$DATAPAVAN" </dev/null | tr -d '\r')" = "$process" ] || fail "Datapavan started anew, so the return was not checked"
}
name_all_slots() { adb shell su 0 setprop "$NAMES" "'$1'" </dev/null; }
sim_is() { [ "$(prop gsm.sim.state)" = "$1" ]; }
sim_is_not() { ! sim_is "$1"; }
# The radio takes some seconds to go off or on, and the SIM's state to follow. Off, the wait ends once the state has changed,
# or after the 10 s in which a phone that reads its SIM with the radio off changes nothing; on again, once the state is what
# it was. Two seconds more, for the names and codes that come with it.
airplane_mode() {
    adb shell cmd connectivity airplane-mode "$1" </dev/null >/dev/null
    if [ "$1" = enable ]; then within 10 sim_is_not "$SIM_BEFORE" || true; else within 40 sim_is "$SIM_BEFORE" || fail "the SIM did not come back to $SIM_BEFORE"; fi
    sleep 2
}

sdk=$(prop ro.build.version.sdk)
echo "== The SIM and the page on it, on Android $(prop ro.build.version.release) (API $sdk)"
run_mark=$(log_mark)

# 1. The card.
WIDTH=$(adb shell wm size </dev/null | tr -d '\r' | sed -n 's/.*: \([0-9]*\)x[0-9]*$/\1/p' | tail -1)
start_audit || fail "the audit overview did not appear"
open_tab apps || fail "no apps destination"
choose_filter filter-phone_installed || fail "the filter \"Installed by the phone's software\" could not be chosen"
check_card "opened"

# 2. Read again at a return: another name for the operator, in every slot.
NAMES_BEFORE=$(prop "$NAMES")
planted=$(tr ',' '\n' <<<"$(prop gsm.sim.state)" | sed 's/.*/Another Operator/' | paste -sd,)
NAMES_CHANGED=1
while_away name_all_slots "$planted"
[ "$(prop "$NAMES")" = "$planted" ] || fail "the operator's name could not be changed: this image gives no root"
check_card "back, with another operator's name"
while_away name_all_slots "$NAMES_BEFORE"
NAMES_CHANGED=""
check_card "back, with the first name again"

# 3. Airplane mode on, and off again.
if [ "$sdk" -ge 30 ]; then
    AIRPLANE=1
    SIM_BEFORE=$(prop gsm.sim.state)
    while_away airplane_mode enable
    [ "$(adb shell settings get global airplane_mode_on </dev/null | tr -d '\r')" = 1 ] || fail "airplane mode did not go on"
    check_card "back, in airplane mode"
    while_away airplane_mode disable
    AIRPLANE=""
    check_card "back, with airplane mode off"
else
    echo "note: airplane mode is not checked: adb cannot set it on Android 10"
fi

# 4. The page, from the phone's page.
open_tab phone || fail "no phone destination"
scroll_to_id number-open || fail "no \"About your number and your SIM\" on the phone's page"
tap_id number-open || fail "\"About your number and your SIM\" could not be tapped"
within 10 has_id number-page || fail "the page on the number and the SIM did not open"
page_end=""
for n in $(seq 10 40); do
    dump_screen || fail "no screen dump of the page"
    adb shell cat "$DUMP" </dev/null >"$SCREENS/page-$n.xml" || fail "the page's dump could not be read"
    if grep "text=\"[^\"]*datapavan.org/\([a-z]*/\)\{0,1\}your-number/" "$SCREENS/page-$n.xml" >/dev/null; then page_end=1; break; fi
    drag_up
done
[ -n "$page_end" ] || fail "the page has no end after 31 half screens"
page_says=$(python3 -I "$ROOT/scripts/number-page.py" --screen "$SCREENS"/page-??.xml 2>&1) || fail "the page: $page_says"
echo "ok: $page_says"
adb shell input keyevent KEYCODE_BACK </dev/null
within 10 has_id nav-phone || fail "Back did not return to the phone's page"

no_crash_since "$run_mark" "$DATAPAVAN" || fail "$(crash_said $? verify-sim.sh "$DATAPAVAN")"
echo "ok: no crash"
echo "SIM verification passed"
