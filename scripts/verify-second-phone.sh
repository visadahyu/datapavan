#!/usr/bin/env bash
# The check from a second phone (ADR 0071), from end to end on one emulator, with both editions on it in the place of two phones: Basic
# asks and checks, Advanced and then Basic answer. First the debug builds' dump drives it (app/src/debug/.../verifier/VerifierDump.kt); all
# else is the product's own way: the keystore's keys, the drawn codes read as pictures in the isolated process, the answer checked in
# another. Then the pages are walked once in each role, by the tags that they give their buttons.
#
# 1. Basic asks: 24 digits and their code. Advanced reads the code from its picture and answers; its codes come in both sizes.
# 2. Without the lab's switch a debug build takes what a release build takes: the emulator's keys are in software, under a root that
#    vouches for nothing, so the check could not be made, for TEST_KEY. The question stays open.
# 3. With the switch (a file that only `run-as` can put there) the same answer is read: Advanced's, marked as a test's. The larger codes
#    say the same of a new question. Android 10's emulator does not tell the state of the start, and there the check says that.
# 4. The same answer again is refused, since the question had its answer; so is an old answer to a new question.
# 5. A picture without a code, a file that is no picture, a code that is not ours and a missing code are told apart, and none is a result.
# 6. Basic answers its own question, with AndroidFreshKeys as Advanced did.
# 7. No key of an answer is left in either app. One that a killed process left is gone soon after the next start, in each edition.
# 8. The pages of the phone that is checked, in Advanced, from its settings: the words of care first; the digits typed; the codes held, stepped
#    and made larger; a rotation ends the answer, and the page says so and asks for the digits again; the end.
# 9. The pages of the phone that checks, in Basic, from the phone's page: the words of care first; the digits; a code read, and Android's
#    picker opened. Basic's process is killed there, as Android does for memory: back from the picker the digits and the code read are still
#    there. The other codes make the result, with the limits under it, which a rotation leaves. The codes come from the lab's folder, handed
#    over as the picker hands them, since no emulator photographs another, and Android gives no picture of a protected screen.
# 10. No process of the readers' outlives its check, and neither app crashed.
#
# Only for emulators. It puts no app there: both editions' debug builds of this tree have to be on it already, Basic's as smoke.sh leaves
# it. In no shard yet (scripts/emulator-shard.sh): it joins one after its first green run on GitHub.
#
#   scripts/verify-second-phone.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BASIC=org.visadahyu.datapavan
ADVANCED=org.visadahyu.datapavan.advanced
SCREEN=org.visadahyu.datapavan.MainActivity
LAB=files/verifier-lab
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

is_emulator || { echo "verify-second-phone.sh runs on an emulator only" >&2; exit 2; }
for app in "$BASIC" "$ADVANCED"; do
    # run-as answers for a debug build alone, which is what this check drives.
    adb shell run-as "$app" true </dev/null >/dev/null 2>&1 || { echo "verify-second-phone.sh needs the debug build of $app on the emulator" >&2; exit 2; }
done
WORK=$(mktemp -d)
cleanup() {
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
# What the check says of the answer of the edition $1, which was read whole. Android 10's emulator keeps no state of the start in its
# keys' certificate, and the check then says that and no fact; it asks for the state last, after the root, the question, the app and
# its signer, so that this word too tells that all of them were right.
SDK=$(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')
facts_told() { [ "$SDK" -ge 30 ]; }
judged() {
    if facts_told; then says "^result Facts\\(edition=$1, .*test=true\\)\$"; else says '^result NotMade\(why=STATE_NOT_TOLD,'; fi
}
codes_of() { sed -n "s/^$1 codes=\([0-9]*\) .*/\1/p" <<<"$SAID"; }
ask() {
    tell "$BASIC" verifier-ask
    DIGITS=$(sed -n 's/^question \([0-9]\{24\}\)$/\1/p' <<<"$SAID")
    [ -n "$DIGITS" ] || fail "Basic asked nothing"
}
# The app $1 answers Basic's question, which it reads from the picture of its code.
answers() {
    carry "$BASIC" question "$1" question-in
    tell "$1" verifier-answer
    says "^question $DIGITS\$" || fail "$1 did not read the question from its code"
    MEDIUM=$(codes_of answer)
    LARGE=$(codes_of large)
    [ "${MEDIUM:-0}" -ge 1 ] || fail "$1 did not answer"
    [ "${LARGE:-0}" -ge "$MEDIUM" ] || fail "$1 has $MEDIUM codes, and ${LARGE:-no} larger ones"
}
no_keys() {
    tell "$1" verifier-keys
    says '^keys 0$'
}

for app in "$BASIC" "$ADVANCED"; do adb shell "run-as $app rm -rf $LAB" </dev/null; done
adb shell input keyevent KEYCODE_WAKEUP </dev/null

echo "== Basic asks, and Advanced answers"
ask
answers "$ADVANCED"
echo "  $DIGITS: $MEDIUM codes, or $LARGE larger ones"
carry_codes "$ADVANCED" answer "$MEDIUM" medium

echo "== What a release build takes: not an answer whose keys are in software"
tell "$BASIC" verifier-check medium
[ "$(grep -c '^picture medium-.*read=NEW' <<<"$SAID")" = "$MEDIUM" ] || fail "Basic did not read each of the $MEDIUM codes"
says '^result NotMade\(why=TEST_KEY,' || fail "an emulator's answer was not refused for its test key"

echo "== With the lab's switch: the same answer is read, and marked"
adb shell "run-as $BASIC touch $LAB/test-answers-count" </dev/null
tell "$BASIC" verifier-check medium
judged ADVANCED || fail "Advanced's answer was not read"
sed -n 's/^result /  /p' <<<"$SAID"

echo "== Once, and for its own question"
if facts_told; then
    tell "$BASIC" verifier-check medium
    says '^result NotMade\(why=ANSWERED_ALREADY,' || fail "the same answer was taken twice"
else
    echo "NOT RUN on API level $SDK: the same answer a second time: this emulator's answer makes no result that would close the question"
fi
ask
tell "$BASIC" verifier-check medium
says '^result NotMade\(why=ANOTHER_QUESTION,' || fail "an old answer was taken for a new question"

echo "== The larger codes"
answers "$ADVANCED"
carry_codes "$ADVANCED" large "$LARGE" large
tell "$BASIC" verifier-check large
judged ADVANCED || fail "the larger codes were not read"

echo "== Pictures that hold no answer"
ask
answers "$ADVANCED"
printf 'no picture' >"$WORK/text.png"
put "$WORK/text.png" "$BASIC" odd-1
# A picture of our own and not of the screen: an app's protected screen leaves Android 12 and 14 no picture at all.
python3 -I - "$WORK/plain.png" <<'PNG'
import struct, sys, zlib
side = 480
rows = b"".join(b"\0" + bytes((x * y // 97 + x) % 256 for x in range(side)) for y in range(side))
part = lambda name, data: struct.pack(">I", len(data)) + name + data + struct.pack(">I", zlib.crc32(name + data))
head = struct.pack(">IIBBBBB", side, side, 8, 0, 0, 0, 0)
open(sys.argv[1], "wb").write(b"\x89PNG\r\n\x1a\n" + part(b"IHDR", head) + part(b"IDAT", zlib.compress(rows)) + part(b"IEND", b""))
PNG
put "$WORK/plain.png" "$BASIC" odd-2
carry "$BASIC" question "$BASIC" odd-3
carry "$ADVANCED" large-1 "$BASIC" odd-4
tell "$BASIC" verifier-check odd
says '^picture odd-1.png Failed\(why=NOT_A_PICTURE\)$' || fail "a text was not told from a picture"
says '^picture odd-2.png Failed\(why=NO_CODE\)$' || fail "a picture without a code was not told"
says '^picture odd-3.png Code\(read=NOT_OURS, have=0, count=0\)$' || fail "a code of digits was taken for an answer's"
says "^picture odd-4.png Code\\(read=NEW, have=1, count=$LARGE\\)\$" || fail "a code of the answer was not read"
says '^result NotMade\(why=UNREADABLE,' || fail "an answer with codes missing made a result"

echo "== Basic answers"
answers "$BASIC"
carry_codes "$BASIC" answer "$MEDIUM" own
tell "$BASIC" verifier-check own
judged BASIC || fail "Basic's answer was not read"

echo "== No key is left, and one that a killed process left goes at the next start"
for app in "$BASIC" "$ADVANCED"; do
    no_keys "$app" || fail "$app holds a key of an answer"
    tell "$app" verifier-leave
    says '^keys 1$' || fail "$app did not make the key that the start should delete"
    adb shell am force-stop "$app" </dev/null
    within 30 no_keys "$app" || fail "$app's start left the key"
done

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
# The page in front begins with a text that starts with $1, the words of care: nothing stands above them but the page's title and its way back.
begins_with() {
    local first
    dump_screen || return 1
    first=$(adb shell cat "$DUMP" </dev/null | python3 -I -c '
import sys, xml.etree.ElementTree as ET
for node in ET.fromstring(sys.stdin.read()).iter("node"):
    if node.get("scrollable") == "true":
        texts = [inner.get("text") for inner in node.iter("node") if inner.get("text")]
        print(([text for at, text in enumerate(texts) if at == 0 or text != texts[at - 1]] + ["", "", ""])[2])
        break
')
    [[ $first == "$1"* ]]
}
turned() {
    adb shell settings put system accelerometer_rotation 0 </dev/null
    adb shell settings put system user_rotation "$1" </dev/null
    sleep 3
}
secure() { window_secure "$1" || fail "a page of $1 is not protected from screenshots"; }

WALKED=1
ROTATION=$(adb shell settings get system accelerometer_rotation </dev/null | tr -d '\r')
ANIMATOR=$(adb shell settings get global animator_duration_scale </dev/null | tr -d '\r')
case $ANIMATOR in null | "") ANIMATOR=1 ;; esac
# With animations off the codes stand still until they are asked to change, so that the screen can be read. The processes start after this.
adb shell settings put global animator_duration_scale 0 </dev/null

echo "== The pages: Advanced is checked"
ask
# As a user has it who answered its first questions, and "No" to the one on keeping nothing.
profile_off "$ADVANCED"
start_audit "$ADVANCED" || fail "Advanced did not open"
tap_id settings || fail "Advanced has no settings"
scroll_to_id_from_top second-be-checked || fail "Advanced's settings have no way to have this phone checked"
press second-be-checked
page second-before 10 "the way in opened nothing"
secure "$ADVANCED"
begins_with "Start here if someone else" || fail "the words of care do not stand first on the phone that is checked"
scroll_to "What the other phone will learn" || fail "the page does not say what the other phone will learn"
press second-go-on
page second-digits-page 10 "after the yes there is no page for the digits"
type_digits() {
    scroll_to_id second-digits || fail "no field for the digits"
    tap_id second-digits || fail "the field for the digits could not be tapped"
    sleep 1
    adb shell input text "$1" </dev/null
    within 10 digits_typed || fail "the field says: $(said_by second-digits-said)"
}
digits_typed() { [[ $(said_by second-digits-said) == "Digits: 24 of 24" ]]; }
# The last digit wrong at first, then right.
tap_id second-digits || fail "the field for the digits could not be tapped"
sleep 1
adb shell input text "${DIGITS:0:23}$(((${DIGITS:23:1} + 1) % 10))" </dev/null
digits_refused() { [[ $(said_by second-digits-said) == "These digits do not fit together"* ]]; }
within 10 digits_refused || fail "a wrong digit was not told: $(said_by second-digits-said)"
adb shell input keyevent KEYCODE_MOVE_END KEYCODE_DEL </dev/null
adb shell input text "${DIGITS:23:1}" </dev/null
within 10 digits_typed || fail "the field says: $(said_by second-digits-said)"
echo "  $(said_by second-digits-said)"
press second-answer
page second-codes 120 "the digits were typed and no codes came"
# What the code in front is called, from the page's top, where it stands.
code_name() {
    has_id second-code || scroll_to_top
    said_by second-code
}
first=$(code_name)
[[ $first =~ ^Code\ 1\ of\ ([1-8])$ ]] || fail "the first code is called: $first"
count=${BASH_REMATCH[1]}
echo "  $first"

echo "== A rotation ends the answer, and the page says so"
turned 1
page second-digits-page 20 "after a rotation the page for the digits did not come"
has_id second-ended || fail "the page does not say that the answer ended"
turned 0
within 20 has_id second-digits || fail "the page for the digits did not outlive the second rotation"
type_digits "$DIGITS"
press second-answer
page second-codes 120 "the digits were typed again and no codes came"
if [ "$count" -gt 1 ]; then
    press second-next
    [[ $(code_name) == "Code 2 of "* ]] || fail "the next code is called: $(code_name)"
    # While they change by themselves uiautomator reads no screen, which never comes to rest: held again by a tap at the same place.
    scroll_to_id second-hold || fail "no button to let the codes change"
    [ "$(said_by second-hold)" = "Let them change" ] || fail "a code that was stepped to is not held: $(said_by second-hold)"
    spot=$(adb shell cat "$DUMP" </dev/null | grep -o 'resource-id="second-hold"[^>]*bounds="[^"]*"' | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | paste -sd ' ' -)
    read -r left top right bottom <<<"$spot"
    adb shell input tap $(((left + right) / 2)) $(((top + bottom) / 2)) </dev/null
    sleep 3
    if fresh_dump; then echo "  note: the screen could be read while the codes were to change by themselves: look whether they do"; fi
    adb shell input tap $(((left + right) / 2)) $(((top + bottom) / 2)) </dev/null
    within 10 has_id second-hold || fail "the codes were not held again"
    echo "  $(code_name), after they changed by themselves for a while"
else
    if has_id second-next; then fail "one code alone has a next one"; fi
    echo "NOT RUN: holding and stepping: this emulator's answer is one code"
fi
press second-size
larger=$(code_name)
[[ $larger =~ ^Code\ 1\ of\ ([1-8])$ ]] && [ "${BASH_REMATCH[1]}" -ge "$count" ] || fail "the first of the larger codes is called: $larger"
echo "  larger: $larger"
press second-done
page second-after 10 "the check did not end"
press second-leave
within 10 has_id second-be-checked || fail "the end does not lead back to the settings"
no_keys "$ADVANCED" || fail "Advanced holds a key of the answer that its pages gave"

echo "== The pages: Basic checks"
start_audit "$BASIC" || fail "Basic did not open"
open_tab phone || fail "Basic has no page of the phone"
scroll_to_id_from_top second-check-other || fail "the phone's page has no way to check another phone"
press second-check-other
page second-start 10 "the way in opened nothing"
secure "$BASIC"
begins_with "Start here if someone else" || fail "the words of care do not stand first on the phone that checks"
press second-go-on
page second-ask 10 "after the yes there are no digits"
question() { said_by second-question | tr -cd 0-9; }
DIGITS=$(question)
[ "${#DIGITS}" = 24 ] || fail "the page shows ${#DIGITS} digits"
echo "  $DIGITS"
# Leaving the page ends the question: whoever comes again begins at the first page, and with other digits.
left=$DIGITS
tap_id second-back || fail "the digits have no way back"
within 10 has_id second-check-other || fail "the digits do not lead back to the phone's page"
press second-check-other
page second-start 10 "a question that was left came back"
press second-go-on
page second-ask 10 "after the yes there are no digits"
DIGITS=$(question)
[ "${#DIGITS}" = 24 ] && [ "$DIGITS" != "$left" ] || fail "after leaving the page the digits are $DIGITS, and were $left"
echo "  left and opened again: $DIGITS"
tell "$ADVANCED" verifier-answer "$DIGITS"
says "^question $DIGITS\$" || fail "Advanced did not take the digits that Basic shows"
LARGE=$(codes_of large)
[ "${LARGE:-0}" -ge 1 ] || fail "Advanced did not answer"
carry_codes "$ADVANCED" large "$LARGE" whole
front "$BASIC"
page second-ask 20 "Basic did not come back to its digits"
press second-to-reading
page second-read 10 "the digits do not lead to the reading"
some=""
if [ "$LARGE" -gt 1 ]; then
    carry "$ADVANCED" large-1 "$BASIC" some-1
    dump "$BASIC" verifier-pick some >/dev/null
    some="Codes read: 1 of $LARGE"
    some_read() { [ "$(said_by second-count)" = "$some" ]; }
    within 30 some_read || fail "one code of $LARGE was handed over, and the page says: $(said_by second-count) $(said_by second-said)"
    echo "  $some"
else
    echo "NOT RUN: a code read before Android ends the app: this emulator's answer is one code"
fi

echo "== Android ends Basic behind its picker"
press second-read-pick
picker_came() { case $(resumed_and_focused | sed -n 1p) in "" | none | "$BASIC/"*) return 1 ;; esac; }
within 20 picker_came || fail "Choose pictures opened nothing"
echo "  $(resumed_and_focused | sed -n 1p) is in front"
# The picker may stand over Basic and leave it in sight, and Android keeps the state of a screen only once it is out of it, as behind a camera app.
adb shell input keyevent KEYCODE_HOME </dev/null
within 20 activity_stopped "$BASIC/$SCREEN" || fail "Basic's screen was not stopped behind the picker and the home screen"
pid=$(adb shell pidof "$BASIC" </dev/null | tr -d '\r')
[ -n "$pid" ] || fail "Basic has no process beneath the picker"
kill_app_process "$BASIC" "$pid" || fail "Basic's process $pid could not be killed"
ended_there() { [ "$(adb shell pidof "$BASIC" </dev/null | tr -d '\r')" != "$pid" ]; }
within 20 ended_there || fail "Basic's process $pid is still there"
front "$BASIC"
page second-read 60 "Basic began anew in the place of coming back to its reading"
[ "$(adb shell pidof "$BASIC" </dev/null | tr -d '\r')" != "$pid" ] || fail "Basic runs in the process that was killed"
if [ -n "$some" ]; then
    within 30 some_read || fail "the code read before is lost: $(said_by second-count) $(said_by second-said)"
fi
tap_id second-back || { scroll_to_top; tap_id second-back; } || fail "the reading has no way back to the digits"
page second-ask 10 "back from the reading there are no digits"
[ "$(question)" = "$DIGITS" ] || fail "Basic asks $(question), and asked $DIGITS before"
echo "  the same digits${some:+, and $some}"
press second-to-reading
page second-read 10 "the digits do not lead to the reading again"

echo "== The other codes make the result"
dump "$BASIC" verifier-pick whole >/dev/null
if facts_told; then result=second-result; title="What the other phone answered"; else result=second-not-made; title="The check could not be made"; fi
page "$result" 90 "the codes were handed over and no result came"
turned 1
page "$result" 20 "the result did not outlive a rotation"
turned 0
page "$result" 20 "the result did not outlive the second rotation"
scroll_to_top
screen_has "$title" || fail "the result is not called \"$title\""
if facts_told; then
    scroll_to "Test answer: a release build refuses it" || fail "an emulator's answer is not marked as a test's"
    scroll_to "The other phone.*hardware says" || fail "the result does not say who says it"
    scroll_to "Answered by .*Datapavan Advanced" || fail "the result does not name the edition that answered"
else
    scroll_to "The hardware did not say how the system was started" || fail "the reason is another than Android 10's emulator gives"
fi
scroll_to "This check does not find apps that spy" || fail "the limits do not stand under the result"
# The page over it takes its place: what comes back is the result again, from what was kept of the page.
say_wrong_and_back || fail "the result has no line on a mistake of Datapavan's, or did not come back from its page"
page "$result" 10 "back from the page on a mistake the result was gone"
press second-leave
within 10 has_id second-check-other || fail "the result does not lead back to the phone's page"
no_photos() { [ -z "$(adb shell "run-as $BASIC ls cache/code-photos 2>/dev/null" </dev/null | tr -d '\r')" ]; }
no_photos || fail "a photo is left in Basic's cache"

echo "== The readers' processes end, and nothing crashed"
no_readers() { ! grep -q ':second_phone' <<<"$(adb shell ps -A -o NAME </dev/null | tr -d '\r')"; }
within 30 no_readers || fail "a reader's process outlived its check"
for app in "$BASIC" "$ADVANCED"; do
    no_crash_since "$BEGAN" "$app" || fail "$app crashed, or its crashes could not be read"
done

echo "SECOND PHONE CHECK PASSED"
