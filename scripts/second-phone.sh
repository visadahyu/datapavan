# What the two checks from a second phone share (ADR 0071): scripts/verify-second-phone.sh, one check in which nothing is kept, and scripts/verify-second-memory.sh, what both
# phones remember of one. Sourced by each after ROOT, it begins the check: it asks for an emulator with the debug builds of both editions, makes the check's folder, and puts back at the
# end what the check changed. Then the debug builds' commands (app/src/debug/.../verifier/VerifierDump.kt), and the pages by the tags that they give their buttons.
#
# page() and fail() are read and added to by whoever takes a picture of each page: keep their form.
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

BASIC=org.visadahyu.datapavan
ADVANCED=org.visadahyu.datapavan.advanced
SCREEN=org.visadahyu.datapavan.MainActivity
LAB=files/verifier-lab

is_emulator || { echo "${0##*/} runs on an emulator only" >&2; exit 2; }
for app in "$BASIC" "$ADVANCED"; do
    # run-as answers for a debug build alone, which is what this check drives.
    adb shell run-as "$app" true </dev/null >/dev/null 2>&1 || { echo "${0##*/} needs the debug build of $app on the emulator" >&2; exit 2; }
done
WORK=$(mktemp -d)
cleanup() {
    adb shell settings put system font_scale 1.0 </dev/null >/dev/null 2>&1 || true
    adb shell "rm -f /data/local/tmp/verifier-lab.png" >/dev/null 2>&1 || true
    local app
    for app in "$BASIC" "$ADVANCED"; do adb shell "run-as $app rm -rf $LAB" >/dev/null 2>&1 || true; done
    if [ -n "${WALKED:-}" ]; then
        turned 0 >/dev/null 2>&1 || true
        adb shell settings put system accelerometer_rotation "${ROTATION:-0}" >/dev/null 2>&1 || true
        adb shell settings put global animator_duration_scale "${ANIMATOR:-1}" >/dev/null 2>&1 || true
    fi
    rm -rf "$WORK"
}
check_evidence_on cleanup
BEGAN=$(log_mark)

SAID=""
fail() {
    check_failed "$*"
    echo "SECOND PHONE CHECK FAILED: $*" >&2
    echo "The last command said:" >&2
    printf '%s\n' "${SAID:-(nothing)}" | sed 's/^/    /' >&2
    adb logcat -d -b crash 2>/dev/null | tail -30 >&2 || true
    exit 1
}

# A command of the debug builds' dump, $2 and on, to the app $1. Its screen comes to the front first, as the only one, since Android
# freezes an app in the background, and Advanced's first start puts its onboarding above it.
dump() { adb shell dumpsys activity "$1/$SCREEN" "${@:2}" </dev/null 2>/dev/null | tr -d '\r' | sed 's/^ *//'; }
# The command "${@:2}" of the app $1 has ended. One that came while the app was still starting is lost (Android 10, after a force stop):
# where nothing at all is said for ten looks it is given once more. While one runs, the app takes no second.
ended() {
    local said
    said=$(dump "$1" verifier-said)
    if grep -qx done <<<"$said"; then return 0; fi
    if grep -qvE '^(TASK .*|ACTIVITY .*|)$' <<<"$said"; then UNHEARD=0; return 1; fi
    UNHEARD=$((UNHEARD + 1))
    [ $((UNHEARD % 10)) != 0 ] || dump "$@" >/dev/null
    return 1
}
front() { start_w -n "$1/$SCREEN" --activity-single-top --activity-clear-top >/dev/null; }
tell() {
    front "$1"
    UNHEARD=0
    dump "$@" >/dev/null
    # Making keys and reading pictures takes seconds; a software keystore on a loaded runner far longer.
    within 120 ended "$@" || { SAID=$(dump "$1" verifier-said); fail "$1 $2 did not end in 120 s"; }
    SAID=$(dump "$1" verifier-said)
}
says() { grep -qE -- "$1" <<<"$SAID"; }

# The file $1 of this computer, as the picture $3 of the app $2.
put() {
    adb push "$1" /data/local/tmp/verifier-lab.png >/dev/null
    adb shell "cat /data/local/tmp/verifier-lab.png | run-as $2 sh -c 'mkdir -p $LAB && cat > $LAB/$3.png'" </dev/null
}
# The picture $2 of the app $1, as the picture $4 of the app $3.
carry() {
    adb exec-out run-as "$1" cat "$LAB/$2.png" >"$WORK/$2.png" </dev/null
    [ -s "$WORK/$2.png" ] || fail "$1 has no picture $2"
    put "$WORK/$2.png" "$3" "$4"
}
# The codes $2-1, $2-2 and on, $3 of them, of the app $1, for Basic to read as $4-1 and on.
carry_codes() {
    local at
    adb shell "run-as $BASIC sh -c 'rm -f $LAB/$4-*.png'" </dev/null
    for at in $(seq 1 "$3"); do carry "$1" "$2-$at" "$BASIC" "$4-$at"; done
}

# Android 10's emulator keeps no state of the start in its keys' certificate, so no check of its answer makes a result.
SDK=$(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')
facts_told() { [ "$SDK" -ge 30 ]; }
codes_of() { sed -n "s/^$1 codes=\([0-9]*\) .*/\1/p" <<<"$SAID"; }
ask() {
    tell "$BASIC" verifier-ask
    DIGITS=$(sed -n 's/^question \([0-9]\{24\}\)$/\1/p' <<<"$SAID")
    [ -n "$DIGITS" ] || fail "Basic asked nothing"
}
no_keys() {
    tell "$1" verifier-keys
    says '^keys 0$'
}

for app in "$BASIC" "$ADVANCED"; do adb shell "run-as $app rm -rf $LAB" </dev/null; done
adb shell input keyevent KEYCODE_WAKEUP </dev/null

# --- The pages ---

# What the element tagged $1 says, in one line, and nothing where it is not on the screen.
said_by() {
    dump_screen || return 1
    adb shell cat "$DUMP" </dev/null | python3 -I -c '
import sys, xml.etree.ElementTree as ET
for node in ET.fromstring(sys.stdin.read()).iter("node"):
    if node.get("resource-id") == sys.argv[1]:
        print(" ".join(inner.get("text") for inner in node.iter("node") if inner.get("text")))
        break
' "$1"
}
# The page tagged $1 is in front within $2 seconds, for the caller's failure in the words after them.
page() {
    local tag=$1 seconds=$2
    shift 2
    within "$seconds" has_id "$tag" || { SAID=$(said_by second-said || true); fail "$*"; }
    echo "  $tag"
}
# The button tagged $1, scrolled to and tapped.
press() { tap_whole_id "$1" || fail "no button $1 on the page"; }
turned() {
    adb shell settings put system accelerometer_rotation 0 </dev/null
    adb shell settings put system user_rotation "$1" </dev/null
    sleep 3
}
secure() { window_secure "$1" || fail "a page of $1 is not protected from screenshots"; }

# Before the first page of a check, and before the processes that draw it: with animations off the codes stand still until they are asked to change, so that the screen can be read.
# What stood there before comes back at the end (cleanup).
pages_begin() {
    WALKED=1
    ROTATION=$(adb shell settings get system accelerometer_rotation </dev/null | tr -d '\r')
    ANIMATOR=$(adb shell settings get global animator_duration_scale </dev/null | tr -d '\r')
    case $ANIMATOR in null | "") ANIMATOR=1 ;; esac
    adb shell settings put global animator_duration_scale 0 </dev/null
}

# The digits that a page shows, and the field on the other phone that takes them.
question() { said_by second-question | tr -cd 0-9; }
type_digits() {
    scroll_to_id second-digits || fail "no field for the digits"
    tap_id second-digits || fail "the field for the digits could not be tapped"
    sleep 1
    adb shell input text "$1" </dev/null
    within 10 digits_typed || fail "the field says: $(said_by second-digits-said)"
}
digits_typed() { [[ $(said_by second-digits-said) == "Digits: 24 of 24" ]]; }

# Whether Basic holds Android's permission for the camera.
CAMERA=android.permission.CAMERA
camera_held() { grep -q "$CAMERA: granted=true" <<<"$(adb shell dumpsys package "$BASIC" </dev/null | tr -d '\r')"; }
camera_not_held() { ! camera_held; }

# The end of either check: no process of the readers' outlives it, and neither app crashed since it began.
no_readers() { ! grep -q ':second_phone' <<<"$(adb shell ps -A -o NAME </dev/null | tr -d '\r')"; }
ends_clean() {
    local app
    echo "== The readers' processes end, and nothing crashed"
    within 30 no_readers || fail "a reader's process outlived its check"
    for app in "$BASIC" "$ADVANCED"; do
        no_crash_since "$BEGAN" "$app" || fail "$app crashed, or its crashes could not be read"
    done
}
