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
# 6. Basic answers its own question, with AndroidFreshKeys as Advanced did. Its codes are read as frames of the live camera: through the memory that the
#    app shares with the isolated process.
# 7. No key of an answer is left in either app. One that a killed process left is gone soon after the next start, in each edition.
# 8. The memory of both phones, which no page has yet, by the dump's commands. With "Keep nothing on this phone" a yes gives an answer for now only, and no lasting key. Without it
#    Advanced answers as a phone that wants to be recognised: an unlocked phone, as every emulator is, is not remembered, and is where the lab's second switch lets it. At the next
#    check, after both apps were ended, no change is seen. Without its lasting key Advanced says that it cannot answer as known, and its answer for now only is not
#    recognised; nor is one with a new key, until Basic is told to remember that, nor those of another phone, in whose place Basic stands: with a key of its own and as if it were known.
#    All of it goes as the setting is turned on, with a wipe, and under the setting as the screen goes dark, the key that sealed it too. Where the phone names attest keys the lasting key has
#    to be one; the kind that was not seen is said. Android 10's emulator makes no result to remember.
# 9. The pages of the phone that is checked, in Advanced, from its settings: the words of care first; the digits typed; the codes held, stepped
#    and made larger; a rotation leaves the answer; the end.
# 10. The pages of the phone that checks, in Basic, from the phone's page: the words of care first; the digits; a code read, and Android's
#    picker opened. Basic's process is killed there, as Android does for memory: back from the picker the digits and the code read are still
#    there. The other codes make the result, with the limits under it, which a rotation leaves. The codes come from the lab's folder, handed
#    over as the picker hands them, since no emulator photographs another, and Android gives no picture of a protected screen.
# 11. The live camera, where the emulator has one: what it is for stands on the page before Android asks; a no leaves the pictures and is asked nothing more;
#    a yes turns it on, and it says "No code seen" of a scene without one. It goes off as the page is left, behind another app, behind the notifications
#    and with the screen, and comes back with the page alone. The app left at the result, and with no check open, the permission is given back from Android 13 on,
#    and the result is still there. On an emulator without a camera there is no "Scan".
# 12. The phone's own camera app, which Android opens for Basic only while it holds that permission: its photo is read and deleted. A photo from before a start
#    goes under "Keep nothing on this phone", and stays without it for the page that may come back.
# 13. With SCENE, the live camera reads a whole answer: SCENE names the file on this computer that the emulator shows its camera
#    (`emulator -camera-back imagefile:FILE`), and the codes are laid into its middle one after the other. Without it no code is ever seen by a live camera here, and
#    the last lines say so.
# 14. The pages of the memory of both phones, by taps: Advanced is let be recognised from the page that says what that is, and Basic remembers it by the button under its result, and
#    neither does before the tap. A later check begins at the phone's page in Basic's list, and Advanced says that it is known before it answers: no change; as a new phone, not recognised;
#    beside values that the lab moved, a change, which is remembered by its button. Each side forgets by its list, after a question. Under the setting the button leads to a page without a choice, which names the setting after "Why?" alone.
# 15. No process of the readers' outlives its check, and neither app crashed.
#
# Only for emulators. It puts no app there: both editions' debug builds of this tree have to be on it already, Basic's as smoke.sh leaves
# it and Advanced's as smoke-network.sh does (the proxies shard, scripts/emulator-shard.sh).
#
#   [SCENE=FILE] scripts/verify-second-phone.sh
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
# What the check says of the answer of the edition $1, which was read whole. Android 10's emulator keeps no state of the start in its
# keys' certificate, and the check then says that and no fact; it asks for the state last, after the root, the question, the app and
# its signer, so that this word too tells that all of them were right.
# Every answer that is judged here is for now only, so it is tied to no lasting key.
SDK=$(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')
facts_told() { [ "$SDK" -ge 30 ]; }
judged() {
    if facts_told; then says "^result Facts\\(edition=$1, .*test=true, tied=null\\)\$"; else says '^result NotMade\(why=STATE_NOT_TOLD,'; fi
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

echo "== Basic answers, and its codes are read as frames of the live camera"
answers "$BASIC"
carry_codes "$BASIC" answer "$MEDIUM" own
tell "$BASIC" verifier-check own frames
[ "$(grep -c '^picture own-.*read=NEW' <<<"$SAID")" = "$MEDIUM" ] || fail "Basic did not read each of the $MEDIUM codes as a frame"
judged BASIC || fail "Basic's answer was not read"

echo "== No key is left, and one that a killed process left goes at the next start"
for app in "$BASIC" "$ADVANCED"; do
    no_keys "$app" || fail "$app holds a key of an answer"
    tell "$app" verifier-leave
    says '^keys 1$' || fail "$app did not make the key that the start should delete"
    adb shell am force-stop "$app" </dev/null
    within 30 no_keys "$app" || fail "$app's start left the key"
done

echo "== The memory of both phones, by the lab's commands: no page has it yet"
# Basic asks again the phone that it remembers under the number $1, with the digits of their pair.
ask_again() {
    tell "$BASIC" verifier-ask-again "$1"
    DIGITS=$(sed -n 's/^question \([0-9]\{24\}\)$/\1/p' <<<"$SAID")
    [ "${DIGITS:1:5}" = "$PAIR" ] || fail "Basic asked phone $1 with the digits $DIGITS, and their pair is $PAIR"
}
# $1 answers Basic's question by its command $2, and Basic says what the answer says beside what it remembers.
compares() {
    carry "$BASIC" question "$1" question-in
    tell "$1" "$2"
    says "^question $DIGITS\$" || fail "$1 did not read the question from its code"
    MEDIUM=$(codes_of answer)
    [ "${MEDIUM:-0}" -ge 1 ] || fail "$1 did not answer to $2"
    carry_codes "$1" answer "$MEDIUM" memory
    tell "$BASIC" verifier-compare memory
    echo "  $1, $2: $(sed -n 's/^told //p' <<<"$SAID")"
}
told() { says "^told $1" || fail "$2"; }
# The app $1 says $3 to its command $2.
gives() {
    tell "$1" "$2"
    says "^$3\$"
}
REMEMBERED=no_backup/remembered-phones
no_memory_file() { [ -z "$(adb shell "run-as $BASIC ls $REMEMBERED 2>/dev/null" </dev/null | tr -d '\r')" ]; }
# Whether Basic's keystore holds the key that seals that file: $1, true or false.
sealing_key() { gives "$BASIC" verifier-sealing-key "sealing key $1"; }
if facts_told; then
    ask
    profile_off "$ADVANCED"
    tell "$ADVANCED" verifier-keep-nothing on
    compares "$ADVANCED" verifier-recognise
    told 'First mayRemember=NO_LASTING_KEY$' "with \"Keep nothing on this phone\" a yes did not give an answer for now only"
    gives "$ADVANCED" verifier-recognisers 'recognisers 0' || fail "with \"Keep nothing on this phone\" Advanced made a lasting key"
    profile_off "$ADVANCED"
    profile_off "$BASIC"

    ask
    PAIR=${DIGITS:1:5}
    compares "$ADVANCED" verifier-recognise
    told 'First mayRemember=NOT_VOUCHED_FOR$' "an unlocked phone is not told as one that cannot be remembered"
    gives "$BASIC" verifier-remember 'remembering REFUSED' || fail "an unlocked phone was remembered"
    no_memory_file || fail "Basic wrote a file for a phone that it may not remember"
    sealing_key false || fail "Basic has a key for a file that it did not write"
    gives "$ADVANCED" verifier-recognisers 'recognisers 1' || fail "Advanced has not one lasting key after one yes"
    adb shell "run-as $BASIC touch $LAB/unlocked-phones-count" </dev/null
    gives "$BASIC" verifier-remember 'remembering DONE' || fail "after a yes Basic did not remember the phone"
    gives "$BASIC" verifier-remembered 'remembered 1' || fail "Basic does not remember one phone"
    echo "  $(sed -n 's/^phone //p' <<<"$SAID" | cut -c1-110)"
    WAY=$(sed -n 's/^phone 1 way=\([A-Z]*\) .*/\1/p' <<<"$SAID")
    # An attest key where the phone names them (decision 5), or every step below would pass with the other kind alone.
    if [ "$SDK" -ge 31 ] && [ "$(adb shell pm list features </dev/null | tr -d '\r' | grep -cE '^feature:android\.hardware\.keystore\.app_attest_key(=|$)')" != 0 ]; then
        [ "$WAY" = ATTESTS ] || fail "this phone names attest keys, and Advanced's lasting key is of the kind ${WAY:-(none)}"
        echo "NOT RUN: a lasting key that signs the answer: this emulator has attest keys"
    else
        [ "$WAY" = SIGNS ] || fail "this phone names no attest keys, and Advanced's lasting key is of the kind ${WAY:-(none)}"
        echo "NOT RUN: a lasting key that attests the fresh one: this emulator names no attest keys"
    fi
    ! no_memory_file || fail "what Basic remembers is in no file"
    sealing_key true || fail "the key that seals what Basic remembers is not in its keystore"
    [ "$(adb exec-out run-as "$BASIC" cat "$REMEMBERED" </dev/null | grep -acE "$PAIR|[Gg]oogle|[0-9a-f]{20}")" = 0 ] || fail "what Basic remembers can be read in its file"

    for app in "$BASIC" "$ADVANCED"; do adb shell am force-stop "$app" </dev/null; done
    ask_again 1
    compares "$ADVANCED" verifier-again
    told 'NoChange newer=\[\] isWritten=true$' "the same phone at the next check is not told as unchanged"
    no_keys "$ADVANCED" || fail "Advanced holds a fresh key of an answer"

    echo "  the lasting key is gone"
    gives "$ADVANCED" verifier-forget-recognisers 'forgotten true' || fail "Advanced could not forget who recognises it"
    gives "$ADVANCED" verifier-recognisers 'recognisers 0' || fail "Advanced still has a lasting key"
    ask_again 1
    carry "$BASIC" question "$ADVANCED" question-in
    tell "$ADVANCED" verifier-again
    says '^known null$' && says '^answer NotAsKnown$' || fail "without its lasting key Advanced does not say that it cannot answer as known"
    compares "$ADVANCED" verifier-answer
    told 'NotRecognised why=FOR_NOW_ONLY ' "an answer for now only was taken for the phone that is remembered"
    gives "$BASIC" verifier-remember 'remembering REFUSED' || fail "an answer for now only was remembered"
    ask_again 1
    compares "$ADVANCED" verifier-recognise
    told 'NotRecognised why=NEW_KEY .*mayRemember=YES$' "a new lasting key was taken for the one that is remembered"
    # Until the user says so, the old one is what the next answer is held against.
    ask_again 1
    compares "$ADVANCED" verifier-again
    told 'NotRecognised why=ANOTHER_KEY ' "another lasting key was taken for the one that is remembered"
    ask_again 1
    compares "$ADVANCED" verifier-recognise
    gives "$BASIC" verifier-remember 'remembering DONE' || fail "Basic did not remember the phone by its new key"
    ask_again 1
    compares "$ADVANCED" verifier-again
    told 'NoChange newer=\[\] isWritten=true$' "the phone is not recognised by its new key"

    echo "  another phone answers in its place"
    ask_again 1
    compares "$BASIC" verifier-recognise
    told 'NotRecognised why=NEW_KEY ' "another phone was taken for the one that is remembered"
    ask_again 1
    compares "$BASIC" verifier-again
    told 'NotRecognised why=ANOTHER_KEY ' "another phone that has a key for the same digits was taken for the one that is remembered"
    ask_again 1
    compares "$ADVANCED" verifier-again
    told 'NoChange newer=\[\] isWritten=true$' "after another phone's answers the right one is not recognised"

    echo "  all of it goes with the setting, with a wipe, and under the setting with the screen"
    # Under the setting "remembered 0" is the memory's word, which is empty then: there the file and the two kinds of key count.
    forgotten() { no_memory_file && gives "$BASIC" verifier-remembered 'remembered 0' && gives "$BASIC" verifier-recognisers 'recognisers 0' && sealing_key false; }
    gives "$BASIC" verifier-recognisers 'recognisers 1' || fail "Basic has not one lasting key of its own"
    tell "$BASIC" verifier-keep-nothing on
    within 60 forgotten || fail "with the setting turned on Basic kept a phone or a key: $SAID"
    ask
    PAIR=${DIGITS:1:5}
    compares "$ADVANCED" verifier-recognise
    gives "$BASIC" verifier-remember 'remembering DONE' || fail "with the setting on Basic did not remember the phone for now"
    gives "$BASIC" verifier-remembered 'remembered 1' || fail "with the setting on Basic does not remember the phone for now"
    no_memory_file && sealing_key false || fail "with the setting on what Basic remembers is on the disk"
    screen_off_on
    gives "$BASIC" verifier-remembered 'remembered 0' || fail "with the setting on a phone is remembered after the screen was off"
    profile_off "$BASIC"
    ask
    PAIR=${DIGITS:1:5}
    compares "$ADVANCED" verifier-recognise
    gives "$BASIC" verifier-remember 'remembering DONE' || fail "Basic did not remember the phone again"
    ask_again 1
    compares "$BASIC" verifier-recognise
    ! forgotten || fail "nothing is there for the wipe"
    front "$BASIC"
    dump "$BASIC" verifier-wipe >/dev/null
    within 60 forgotten || fail "after a wipe Basic has a phone or a key: $SAID"
    gives "$ADVANCED" verifier-forget-recognisers 'forgotten true' || fail "Advanced could not forget who recognises it"
    # The wipe leaves the lab's folder in a debug build, and no more of an unlocked phone is to be remembered.
    adb shell "run-as $BASIC rm -f $LAB/unlocked-phones-count" </dev/null
    echo "NOT RUN: what an update, an older system or another state of the start changes, and the secure chip: an emulator has one state for ever"
    echo "NOT RUN: what becomes of the file's key as a screen lock is taken off, and after an unlocking by a face: this emulator has no screen lock"
else
    echo "NOT RUN on API level $SDK: the memory: this emulator's answer makes no result that could be remembered"
fi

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
# The page tagged $1 begins with a text that starts with $2, the words of care: nothing stands above them but the page's title and its way back.
begins_with() {
    local first
    dump_screen || return 1
    # Within the page's own tag: a page that is whole on the screen does not scroll.
    first=$(adb shell cat "$DUMP" </dev/null | python3 -I -c '
import sys, xml.etree.ElementTree as ET
for node in ET.fromstring(sys.stdin.read()).iter("node"):
    if node.get("resource-id") == sys.argv[1]:
        texts = [inner.get("text") for inner in node.iter("node") if inner.get("text")]
        print(([text for at, text in enumerate(texts) if at == 0 or text != texts[at - 1]] + ["", "", ""])[2])
        break
' "$1")
    [[ $first == "$2"* ]] || { SAID="the third text of $1 is: $first"; return 1; }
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
begins_with second-before "Start here if someone else" || fail "the words of care do not stand first on the phone that is checked"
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
digits_refused() { [[ $(said_by second-digits-said) == "These digits do not fit together"* ]]; }
no_digits() { [[ $(said_by second-digits-said) == "Digits: 0 of 24" ]]; }
WRONG=${DIGITS:0:23}$(((${DIGITS:23:1} + 1) % 10))
# With the text at 200 per cent: what is said of a wrong digit stands under the field, where the keyboard hid it (seen on 1 January 2027). "On the screen" is what
# said_by reads. The digits are taken out again from their end, where typing left the cursor: after a new start of the screen it is where the field is tapped.
adb shell settings put system font_scale 2.0 </dev/null
sleep 2
page second-digits-page 20 "the page for the digits did not outlive a larger text"
scroll_to_id second-digits || fail "no field for the digits at 200 per cent"
tap_id second-digits || fail "the field for the digits could not be tapped"
sleep 1
adb shell input text "$WRONG" </dev/null
within 10 digits_refused || fail "at 200 per cent a wrong digit was not told: $(said_by second-digits-said)"
# shellcheck disable=SC2046 # twenty-four words
adb shell input keyevent $(printf 'KEYCODE_DEL %.0s' {1..24}) </dev/null
scroll_to_id second-digits-said || fail "nothing is said of the digits once they are taken out"
within 10 no_digits || fail "the digits could not be taken out: $(said_by second-digits-said)"
adb shell settings put system font_scale 1.0 </dev/null
sleep 2
page second-digits-page 20 "the page for the digits did not outlive the usual text size"
# The last digit wrong at first, then right.
tap_id second-digits || fail "the field for the digits could not be tapped"
sleep 1
adb shell input text "$WRONG" </dev/null
within 10 digits_refused || fail "a wrong digit was not told: $(said_by second-digits-said)"
adb shell input keyevent KEYCODE_MOVE_END KEYCODE_DEL </dev/null
adb shell input text "${DIGITS:23:1}" </dev/null
within 10 digits_typed || fail "the field says: $(said_by second-digits-said)"
echo "  $(said_by second-digits-said)"
turned 1
page second-digits-page 20 "after a rotation the page of the digits was gone"
turned 0
scroll_to_id second-digits || fail "after two rotations there is no field for the digits"
within 10 digits_typed || fail "a rotation cost the typed digits: $(said_by second-digits-said)"
press second-answer
page second-codes 120 "the digits were typed and no codes came"
# What the code in front is called, from the page's top, where it stands.
code_name() {
    has_id second-code || scroll_to_top
    said_by second-code
}
# The code is whole on the screen: a square, where one that is cut off by the screen's edge is not.
code_whole() {
    dump_screen || return 1
    local left top right bottom
    read -r left top right bottom <<<"$(adb shell cat "$DUMP" </dev/null | grep -om1 'resource-id="second-code"[^>]*bounds="[^"]*"' | grep -o 'bounds=.*' | grep -o '[0-9]\+' | paste -sd ' ' -)"
    [ -n "${bottom:-}" ] && [ $((right - left)) -gt 200 ] && [ $((right - left - bottom + top)) -le 2 ] && [ $((bottom - top - right + left)) -le 2 ]
}
first=$(code_name)
code_whole || fail "the code is not whole on the screen as the page opens"
[[ $first =~ ^Code\ 1\ of\ ([1-8])$ ]] || fail "the first code is called: $first"
count=${BASH_REMATCH[1]}
echo "  $first"

echo "== A rotation leaves the answer"
turned 1
page second-codes 20 "after a rotation the codes were gone"
within 10 code_whole || fail "on a phone that lies on its side the code is cut off"
turned 0
page second-codes 20 "after the second rotation the codes were gone"
[[ $(code_name) =~ ^Code\ [1-8]\ of\ $count$ ]] || fail "after two rotations the code is called: $(code_name)"
if [ "$count" -gt 1 ]; then
    press second-next
    [[ $(code_name) == "Code 2 of "* ]] || fail "the next code is called: $(code_name)"
    # While they change by themselves uiautomator may read no screen, since none comes to rest. Where it does, it reads both codes in turn.
    scroll_to_id second-hold || fail "no button to let the codes change"
    [ "$(said_by second-hold)" = "Let them change" ] || fail "a code that was stepped to is not held: $(said_by second-hold)"
    spot=$(adb shell cat "$DUMP" </dev/null | grep -o 'resource-id="second-hold"[^>]*bounds="[^"]*"' | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | paste -sd ' ' -)
    read -r left top right bottom <<<"$spot"
    adb shell input tap $(((left + right) / 2)) $(((top + bottom) / 2)) </dev/null
    sleep 3
    names=""
    looked=0
    # A look takes about two seconds, and with two codes that change twice a second each falls on the same one (CI run 53041072769): every other look
    # comes half a second later.
    for at in 1 2 3 4 5 6 7 8 9 10 11 12; do
        [ $((at % 2)) = 1 ] || sleep 0.5
        if fresh_dump; then
            name=$(adb shell cat "$DUMP" </dev/null | grep -om1 'Code [1-8] of [1-8]' | sed -n 1p) || name=""
            [ -n "$name" ] || continue
            looked=$((looked + 1))
            case $names in *"$name;"*) ;; *) names="$names$name;" ;; esac
            case $names in *";"*";"*) break ;; esac
        fi
    done
    case "$looked $names" in "0 "*) echo "  the screen does not come to rest" ;; *";"*";"*) echo "  they change by themselves: $names" ;; *) fail "let to change, the codes stood still for $looked looks: $names" ;; esac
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
# The settings come back from their top, and the way in stands further down.
within 10 scroll_to_id_from_top second-be-checked || fail "the end does not lead back to the settings"
no_keys "$ADVANCED" || fail "Advanced holds a key of the answer that its pages gave"

echo "== The pages: Basic checks"
# As a phone has it on which nobody was asked for the camera yet. Android 10 has no word for the second part.
CAMERA=android.permission.CAMERA
adb shell pm revoke "$BASIC" "$CAMERA" </dev/null >/dev/null 2>&1 || true
adb shell pm clear-permission-flags "$BASIC" "$CAMERA" user-set user-fixed </dev/null >/dev/null 2>&1 || true
camera_held() { grep -q "$CAMERA: granted=true" <<<"$(adb shell dumpsys package "$BASIC" </dev/null | tr -d '\r')"; }
camera_not_held() { ! camera_held; }
camera_not_held || fail "Basic holds the camera before anybody was asked"
start_audit "$BASIC" || fail "Basic did not open"
open_tab phone || fail "Basic has no page of the phone"
scroll_to_id_from_top second-check-other || fail "the phone's page has no way to check another phone"
press second-check-other
page second-start 10 "the way in opened nothing"
secure "$BASIC"
begins_with second-start "Start here if someone else" || fail "the words of care do not stand first on the phone that checks"
press second-go-on
page second-ask 10 "after the yes there are no digits"
question() { said_by second-question | tr -cd 0-9; }
DIGITS=$(question)
[ "${#DIGITS}" = 24 ] || fail "the page shows ${#DIGITS} digits"
echo "  $DIGITS"
# Leaving the page ends the question: whoever comes again begins at the first page, and with other digits.
left=$DIGITS
tap_id second-back || fail "the digits have no way back"
# As every page of the app, it comes back from its top.
within 10 scroll_to_id_from_top second-check-other || fail "the digits do not lead back to the phone's page"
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
no_photos() { [ -z "$(adb shell "run-as $BASIC ls cache/code-photos 2>/dev/null" </dev/null | tr -d '\r')" ]; }

# An emulator without a camera offers none of this, and has a check of its own further down.
has_camera() { grep -qE 'Number of camera devices: [1-9]' <<<"$(adb shell dumpsys media.camera </dev/null | tr -d '\r')"; }
# Whether Basic has a camera open now, by the word of Android's own camera service.
camera_on() { grep -q "Client Package Name: $BASIC," <<<"$(adb shell dumpsys media.camera </dev/null | tr -d '\r')"; }
camera_off() { ! camera_on; }
aim() { said_by second-aim; }
# Of a frame that the isolated process read, and found no code in: one that it cannot look at ends the scan, with other words.
sees_nothing() { [[ $(aim) == "No code seen"* ]]; }
DENY=com.android.permissioncontroller:id/permission_deny_button
# After a first no the same place holds another button, that asks Android not to ask again.
camera_asked() { has_id "$DENY" || has_id com.android.permissioncontroller:id/permission_deny_and_dont_ask_again_button; }
# Yes to Android's question, which has another button for it on each side of Android 11.
camera_allowed() {
    dump_screen || return 1
    tap_dumped_id com.android.permissioncontroller:id/permission_allow_foreground_only_button || tap_dumped_id com.android.permissioncontroller:id/permission_allow_button
}
# The camera is on again with the page, and sees.
scans_again() {
    page second-scanning 20 "$1 the live camera's page was gone"
    within 20 camera_on || fail "$1 the camera did not come back with its page"
}

echo "== The live camera"
if has_camera; then
    scroll_to "Android first asks you to allow the camera" || fail "the page does not say what the camera is for before it is asked for"
    scroll_to "The camera is on only while you scan. Datapavan keeps no picture of it" || fail "the page does not say that no picture is kept"
    if [ "$SDK" -ge 33 ]; then scroll_to "After the check, Datapavan gives the permission back" || fail "the page does not say what becomes of the permission"
    else scroll_to "On this version of Android, Datapavan cannot give the permission back" || fail "the page does not say that the permission stays"; fi
    scroll_to_id second-read-pick || fail "the page has no way to choose pictures"
    ! has_id second-read-photo || fail "the page offers the camera app, which Android does not open for an app without the permission"
    camera_off || fail "the camera is on before anybody asked for it"
    scroll_to_top
    press second-scan
    within 20 camera_asked || fail "Scan asked for nothing"
    tap_dumped_id "$DENY"
    page second-read 20 "after a no the page of the reading was gone"
    scroll_to_id_from_top second-refused || fail "after a no the page does not say how to go on"
    echo "  $(said_by second-refused | cut -c1-90)..."
    turned 1
    page second-read 20 "after a rotation the page of the reading was gone"
    turned 0
    ! camera_asked || fail "after a no the page asked again by itself"
    camera_not_held && camera_off || fail "after a no Basic has the camera"
    scroll_to_id second-read-pick || fail "after a no the way with pictures is gone"
    scroll_to_top
    press second-scan
    within 20 camera_asked || fail "a second tap on Scan asked for nothing"
    camera_allowed || fail "Android's question has no yes"
    page second-scanning 20 "after a yes there is no live camera"
    secure "$BASIC"
    within 20 camera_on || fail "the live camera's page is open and the camera is not"
    if [ -z "${SCENE:-}" ]; then
        # Of a frame that went from the camera through the shared memory to the isolated process, and came back as words.
        within 30 sees_nothing || fail "of a scene without a code the page says: $(aim)"
    fi
    echo "  $(aim)"
    adb shell input keyevent KEYCODE_HOME </dev/null
    within 10 camera_off || fail "behind the home screen the camera stayed on"
    front "$BASIC"
    scans_again "back from the home screen"
    adb shell cmd statusbar expand-notifications </dev/null
    within 10 camera_off || fail "behind the notifications the camera stayed on"
    adb shell cmd statusbar collapse </dev/null
    scans_again "back from the notifications"
    adb shell input keyevent KEYCODE_SLEEP </dev/null
    within 10 camera_off || fail "with the screen off the camera stayed on"
    screen_off_on
    front "$BASIC"
    scans_again "with the screen on again"
    turned 1
    scans_again "after a rotation"
    turned 0
    scans_again "after the second rotation"
    press second-scan-end
    page second-read 10 "the live camera does not lead back to the reading"
    within 10 camera_off || fail "back on the page of the reading the camera is on"
    [ -z "$some" ] || within 10 some_read || fail "the live camera cost the code read before: $(said_by second-count) $(said_by second-said)"
    echo "  off behind another app, the notifications and a dark screen, and with its page"
    echo "NOT RUN: the camera in one half of a split screen while the other is used, and its going off after three minutes with nothing new"
else
    scroll_to_top
    ! has_id second-scan || fail "a phone without a camera offers to scan"
    scroll_to_id second-read-pick || fail "the page has no way to choose pictures"
    ! has_id second-scan && ! has_id second-read-photo || fail "a phone without a camera offers one"
    echo "NOT RUN: the live camera, Android's question and the giving back: this emulator has no camera (CI's run with -camera-back none)"
fi

echo "== The phone's own camera app"
# A photo of whatever the emulator's camera shows, which is no code: said so, and the codes read before stay. An emulator without a camera is left out here:
# its camera app crashes as it opens, and Android then ends the screen beneath it too ("force-crash", CI run 53041072769 on Android 12 and 14).
if has_camera; then
    # There now, since Basic holds the permission.
    press second-read-photo
    within 30 has_id com.android.camera2:id/shutter_button || fail "the camera did not open"
    ! no_photos || fail "no file of Basic's waits for the camera's photo"
    tap_dumped_id com.android.camera2:id/shutter_button
    within 15 has_id com.android.camera2:id/done_button || fail "the camera did not offer its photo"
    tap_dumped_id com.android.camera2:id/done_button
    page second-read 30 "the camera did not lead back to the reading"
    no_code() { [[ $(said_by second-said) == "No code of Datapavan's was found"* ]]; }
    within 60 no_code || fail "of a photo without a code the page says: $(said_by second-said)"
    echo "  a photo without a code was read"
    [ -z "$some" ] || within 30 some_read || fail "the camera cost the code read before: $(said_by second-count) $(said_by second-said)"
    within 10 no_photos || fail "the camera's photo is left in Basic's cache"
else
    echo "NOT RUN: a photo by the camera: this emulator has none (CI's run with -camera-back none)"
fi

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
    scroll_to "About this check" || fail "what the hardware does not say has no heading of its own"
    scroll_to "Answered by .*Datapavan Advanced" || fail "the result does not name the edition that answered"
else
    scroll_to "The hardware did not say how the system was started" || fail "the reason is another than Android 10's emulator gives"
fi
scroll_to "This check does not find apps that spy" || fail "the limits do not stand under the result"
# The page over it takes its place: what comes back is the result again, from what was kept of the page.
say_wrong_and_back || fail "the result has no line on a mistake of Datapavan's, or did not come back from its page"
page "$result" 10 "back from the page on a mistake the result was gone"
if has_camera; then
    # The ordinary way out of an app, with the result still on the page: Android takes the permission a minute after Basic is out of sight, and ends its processes with it.
    camera_held || fail "Basic does not hold the camera at its result, so its giving back cannot be asked"
    adb shell input keyevent KEYCODE_HOME </dev/null
    if [ "$SDK" -ge 33 ]; then
        within 150 camera_not_held || fail "left at the result, Basic keeps the camera's permission"
        front "$BASIC"
        page "$result" 60 "the result is gone after Android took the permission"
        echo "  left at the result: the permission was given back, and the result is still there"
    else
        sleep 5
        camera_held || fail "the permission is gone on a version of Android that has no way to give it back"
        front "$BASIC"
        page "$result" 30 "the result is gone after the home screen"
        echo "NOT RUN on API level $SDK: giving the permission back, which Android has from 13 on"
    fi
    scroll_to_id second-leave || fail "the result has no way to end"
fi
press second-leave
within 10 scroll_to_id_from_top second-check-other || fail "the result does not lead back to the phone's page"
no_photos || fail "a photo is left in Basic's cache"
if has_camera && [ "$SDK" -ge 33 ]; then
    # And where no check is open at all. Android takes it at once where the processes have ended.
    adb shell pm grant "$BASIC" "$CAMERA" </dev/null
    front "$BASIC"
    adb shell input keyevent KEYCODE_HOME </dev/null
    sleep 3
    adb shell am kill "$BASIC" </dev/null
    within 60 camera_not_held || fail "left with no check open, Basic keeps the camera's permission"
    echo "  left with no check open: the permission was given back"
fi
if [ -n "${SCENE:-}" ]; then
    echo "== The live camera reads an answer, whose codes are laid into its scene"
    has_camera || fail "SCENE is given, and the emulator has no camera"
    adb shell pm grant "$BASIC" "$CAMERA" </dev/null
    start_audit "$BASIC" || fail "Basic did not open again"
    open_tab phone || fail "Basic has no page of the phone"
    scroll_to_id_from_top second-check-other || fail "the phone's page has no way to check another phone"
    press second-check-other
    press second-go-on
    page second-ask 10 "after the yes there are no digits"
    DIGITS=$(question)
    tell "$ADVANCED" verifier-answer "$DIGITS"
    LARGE=$(codes_of large)
    [ "${LARGE:-0}" -ge 1 ] || fail "Advanced did not answer"
    front "$BASIC"
    page second-ask 20 "Basic did not come back to its digits"
    press second-to-reading
    page second-read 10 "the digits do not lead to the reading"
    # The code of the picture $1 in the middle of a wider one, $2, as a phone at a hand's length has it: the scan looks at the middle half of what the camera
    # sees. Each code is 0.45 of the scene's height. The scene lies, four by three, and the code stands in the middle of its left part: of a scene the emulator takes
    # four by three, and shows an upright phone only what stands at its left, as wide as three quarters of its height (measured on two pictures of 1 January 2027).
    in_scene() {
        python3 -I - "$1" "$2" <<'PNG'
import struct, sys, zlib
data = open(sys.argv[1], "rb").read()
at, body = 8, b""
while at < len(data):
    size, name = struct.unpack(">I4s", data[at:at + 8])
    part = data[at + 8:at + 8 + size]
    if name == b"IHDR": wide, high, bits, kind = struct.unpack(">IIBB", part[:10])
    if name == b"IDAT": body += part
    at += 12 + size
step = {0: 1, 2: 3, 4: 2, 6: 4}[kind]
assert bits == 8
raw, rows, last = zlib.decompress(body), [], bytes(wide * step)
for y in range(high):
    line = raw[y * (wide * step + 1):(y + 1) * (wide * step + 1)]
    way, now = line[0], bytearray(line[1:])
    for x in range(len(now)):
        a, b, c = (now[x - step] if x >= step else 0), last[x], (last[x - step] if x >= step else 0)
        near = min((abs(b - c), 0, a), (abs(a - c), 1, b), (abs(a + b - 2 * c), 2, c))[2]
        now[x] = (now[x] + (0, a, b, (a + b) // 2, near)[way]) & 255
    rows.append(bytes(now[::step]))
    last = bytes(now)
tall = int(high / 0.45)
broad = tall * 4 // 3
left, top = (tall * 3 // 4 - wide) // 2, (tall - high) // 2
grey = bytes([110]) * broad
made = b"".join(b"\0" + (grey if not top <= y < top + high else grey[:left] + rows[y - top] + grey[left + wide:]) for y in range(tall))
part = lambda name, data: struct.pack(">I", len(data)) + name + data + struct.pack(">I", zlib.crc32(name + data))
with open(sys.argv[2], "wb") as out:
    out.write(b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", broad, tall, 8, 0, 0, 0, 0)) + part(b"IDAT", zlib.compress(made)) + part(b"IEND", b""))
PNG
    }
    # The camera is opened anew for each code: the emulator reads the file then.
    scanned() { [ "$(said_by second-count)" = "Codes read: $1 of $LARGE" ]; }
    for at in $(seq 1 "$LARGE"); do
        adb exec-out run-as "$ADVANCED" cat "$LAB/large-$at.png" >"$WORK/scene.png" </dev/null
        in_scene "$WORK/scene.png" "$SCENE"
        scroll_to_top
        press second-scan
        if [ "$at" = "$LARGE" ]; then page "$result" 90 "the live camera read no whole answer"; else
            page second-scanning 20 "Scan did not open the live camera"
            within 60 scanned "$at" || fail "code $at stands before the camera, and the page says: $(aim) $(said_by second-count)"
            echo "  $(said_by second-count)"
            press second-scan-end
            page second-read 10 "the live camera does not lead back to the reading"
        fi
    done
    within 10 camera_off || fail "the answer is read and the camera is still on"
    press second-leave
    within 10 scroll_to_id_from_top second-check-other || fail "the result does not lead back to the phone's page"
else
    echo "NOT RUN: a code that a live camera sees: no SCENE is given (an emulator with -camera-back imagefile:FILE, and that file)"
fi
if ! has_camera; then
    # Basic may open the camera app only while it holds the permission, which nobody can give it by "Scan" here.
    adb shell pm grant "$BASIC" "$CAMERA" </dev/null
    # The app's screen may be ended with the camera's here: whatever becomes of the page, no file is left.
    press second-check-other
    press second-go-on
    press second-to-reading
    page second-read 10 "the digits do not lead to the reading"
    # Android 10's camera app asks for its permissions first, the place among them, in a process that outlives its crash and over a page that Back does not leave: the photo may
    # still come, so Basic's file rightly waits (CI runs 53048323304 and 53057006671). With them given it crashes at once, as on the other versions.
    for right in CAMERA RECORD_AUDIO {READ,WRITE}_EXTERNAL_STORAGE ACCESS_{COARSE,FINE}_LOCATION; do adb shell pm grant com.android.camera2 "android.permission.$right" </dev/null >/dev/null 2>&1 || true; done
    press second-read-photo
    sleep 5
    within 20 no_photos || fail "a camera app that crashed left Basic's file for its photo"
    echo "  no file is left by a camera app that crashes"
fi

echo "== A photo from before a start: gone under \"Keep nothing on this phone\", where no page comes back for it, and else left for its page"
adb shell pm revoke "$BASIC" "$CAMERA" </dev/null >/dev/null 2>&1 || true
kept_before=$(adb shell run-as "$BASIC" cat no_backup/profile </dev/null 2>/dev/null | tr -d '\r')
begun_with() {
    adb shell am force-stop "$BASIC" </dev/null
    adb shell "run-as $BASIC sh -c 'mkdir -p no_backup cache/code-photos && printf $1 > no_backup/profile && echo x > cache/code-photos/0123456789abcdef01234567.jpg'" </dev/null
    ! no_photos || fail "the photo could not be laid"
    start_audit "$BASIC" || fail "Basic did not open with the setting $1"
}
begun_with on
within 20 no_photos || fail "with the setting on, the photo of a process that ended is left"
begun_with off
sleep 3
! no_photos || fail "with the setting off, the photo that a page may come back for is gone"
adb shell am force-stop "$BASIC" </dev/null
adb shell "run-as $BASIC sh -c 'rm -f cache/code-photos/0123456789abcdef01234567.jpg; printf ${kept_before:-off} > no_backup/profile'" </dev/null

echo "== The pages of the memory of both phones"
if facts_told; then
    for app in "$BASIC" "$ADVANCED"; do profile_off "$app"; done
    gives "$BASIC" verifier-forget-remembered 'forgotten true' || fail "Basic could not forget what it remembers"
    gives "$ADVANCED" verifier-forget-recognisers 'forgotten true' || fail "Advanced could not forget who recognises it"
    adb shell "run-as $BASIC sh -c 'mkdir -p $LAB && touch $LAB/test-answers-count $LAB/unlocked-phones-count'" </dev/null
    checking_begins() {
        start_audit "$BASIC" || fail "Basic did not open"
        open_tab phone || fail "Basic has no page of the phone"
        scroll_to_id_from_top second-check-other || fail "the phone's page has no way to check another phone"
        press second-check-other
        page second-start 10 "the way in opened nothing"
    }
    checked_begins() {
        start_audit "$ADVANCED" || fail "Advanced did not open"
        tap_id settings || fail "Advanced has no settings"
        scroll_to_id_from_top second-be-checked || fail "Advanced's settings have no way to have this phone checked"
        press second-be-checked
        page second-before 10 "the way in opened nothing"
    }
    # Advanced's page for the digits, with those that Basic shows.
    checked_types() {
        checked_begins
        press second-go-on
        page second-digits-page 10 "after the yes there is no page for the digits"
        type_digits "$DIGITS"
    }
    # The page of Basic's list for the phone 1, and its digits.
    asks_again() {
        checking_begins
        press second-to-phones
        page second-phones 20 "the list of the phones that Basic remembers did not open"
        press second-phone-1
        page second-phone 10 "the phone that Basic remembers has no page"
        scroll_to_top
        press second-again
        page second-ask 20 "from the phone's page there are no digits"
        DIGITS=$(question)
        [ "${DIGITS:1:5}" = "$PAIR" ] || fail "the phone was asked with the digits $DIGITS, and its pair is $PAIR"
    }
    # Basic reads the codes that Advanced's page shows, and its result is on the page $1.
    reads() {
        page second-codes 120 "Advanced showed no codes"
        tell "$ADVANCED" verifier-shown
        LARGE=$(sed -n 's/^shown codes=\([0-9]*\)$/\1/p' <<<"$SAID")
        [ "${LARGE:-0}" -ge 1 ] || fail "the lab drew no code of Advanced's page"
        carry_codes "$ADVANCED" shown "$LARGE" walked
        front "$BASIC"
        page second-ask 20 "Basic did not come back to its digits"
        press second-to-reading
        page second-read 10 "the digits do not lead to the reading"
        dump "$BASIC" verifier-pick walked >/dev/null
        page "$1" 90 "the codes were handed over, and the result is another or none"
    }
    remembered_as() { [ "$(said_by second-remembering)" = "Remembered as:" ]; }

    checking_begins
    press second-to-phones
    page second-phones 20 "the list of the phones that Basic remembers did not open"
    scroll_to "This phone remembers no other phone" || fail "an empty list does not say that it is one"
    checking_begins
    press second-go-on
    page second-ask 20 "after the yes there are no digits"
    DIGITS=$(question)
    PAIR=${DIGITS:1:5}
    checked_begins
    press second-to-list
    page second-list 20 "the list of the phones that can recognise Advanced did not open"
    scroll_to "No phone can recognise this one" || fail "an empty list does not say that it is one"
    checked_types
    press second-choose
    page second-choice 30 "the choice did not open"
    secure "$ADVANCED"
    scroll_to "This phone.*secure hardware makes a key for that one phone" || fail "the choice does not say what is made"
    scroll_to "You can end it at any time" || fail "the choice does not say how to end it"
    gives "$ADVANCED" verifier-recognisers 'recognisers 0' || fail "Advanced made a lasting key before the tap"
    front "$ADVANCED"
    page second-choice 10 "the choice was gone"
    press second-recognise
    reads second-result
    secure "$BASIC"
    scroll_to "Remember this phone" || fail "the result does not offer to remember the phone"
    gives "$BASIC" verifier-remembered 'remembered 0' || fail "Basic remembered the phone before the tap"
    front "$BASIC"
    page second-result 10 "the result was gone"
    scroll_to_id second-name || fail "there is no field for a name"
    tap_id second-name || fail "the field for a name could not be tapped"
    sleep 1
    adb shell input text Maryam </dev/null
    press second-remember
    within 30 remembered_as || fail "after the tap the page says: $(said_by second-remembering)"
    [ "$(said_by second-phone-name | tr -cd 'A-Za-z')" = Maryam ] || fail "the phone is remembered as $(said_by second-phone-name)"
    gives "$BASIC" verifier-remembered 'remembered 1' || fail "Basic does not remember the phone"
    front "$ADVANCED"
    page second-codes 20 "Advanced's codes were gone"
    press second-done
    page second-after 10 "the check did not end"
    scroll_to "This phone keeps a key" || fail "Advanced does not say that it keeps a key"
    echo "  remembered on both phones, each by a tap"

    asks_again
    checked_types
    press second-answer
    page second-known 30 "Advanced does not say that the phone that asks knows it"
    press second-as-known
    reads second-no-change
    scroll_to_top
    screen_has "No change seen" || fail "the page of no change has another title"
    scroll_to "This check does not find apps that spy" || fail "the limits do not stand under no change"
    ! scroll_to_id_from_top second-remember || fail "where nothing changed there is something to remember"

    asks_again
    checked_types
    press second-answer
    page second-known 30 "Advanced does not say that the phone that asks knows it"
    press second-as-new
    page second-new 10 "\"Answer as a new phone\" opened nothing"
    press second-for-now
    reads second-not-recognised
    scroll_to_top
    screen_has "Not recognised" || fail "the page of a phone that was not recognised has another title"
    ! scroll_to "No change" || fail "a phone that was not recognised is told with the words of no change"
    scroll_to "This check does not find apps that spy" || fail "the limits do not stand under it"

    gives "$BASIC" verifier-alter 'altered 1' || fail "the lab could not move what Basic remembers"
    asks_again
    checked_types
    press second-answer
    page second-known 30 "Advanced does not say that the phone that asks knows it"
    press second-as-known
    reads second-changed
    scroll_to "Older than what is remembered" || fail "an older patch is not told as older"
    press second-remember
    within 30 remembered_as || fail "after the tap the page says: $(said_by second-remembering)"

    checking_begins
    press second-to-phones
    page second-phones 20 "the list of the phones that Basic remembers did not open"
    press second-phone-1
    page second-phone 10 "the phone has no page"
    press second-forget
    within 10 has_id second-forget-yes || fail "Basic forgets without a question"
    ! no_memory_file || fail "Basic forgot before the answer to its question"
    tap_id second-forget-yes || fail "the question has no yes"
    page second-phones 20 "after forgetting the list did not come"
    scroll_to "This phone remembers no other phone" || fail "the phone is in the list still"
    no_memory_file || fail "the file is there still"
    checked_begins
    press second-to-list
    page second-list 20 "the list did not open"
    press "second-forget-${PAIR:3}"
    within 10 has_id second-forget-yes || fail "Advanced forgets without a question"
    tap_id second-forget-yes || fail "the question has no yes"
    within 30 scroll_to "No phone can recognise this one" || fail "the phone is in the list still: $(said_by second-said)"
    gives "$ADVANCED" verifier-recognisers 'recognisers 0' || fail "Advanced has the key still"
    echo "  forgotten on both phones, each after a question"

    tell "$ADVANCED" verifier-keep-nothing on
    checked_types
    press second-choose
    page second-no-choice 30 "with the setting on the button leads to no page that says that there is no choice"
    screen_has "no other phone can be let recognise it" && has_id second-for-now || fail "the page without a choice does not say so, or has no way on"
    ! has_id second-recognise && ! screen_has "Keep nothing" || fail "the page without a choice has a yes, or names the setting before anybody asked"
    press second-why
    within 10 screen_has "With .*Keep nothing on this phone.* that phone cannot recognise this one" || fail "asked why, the page does not say it"
    start_audit "$BASIC" || fail "Basic did not open"
    tap_id settings || fail "Basic has no settings"
    press profile-switch
    within 10 screen_has "It also deletes the phones that this one remembers" || fail "the setting does not say what else it deletes"
    adb shell input keyevent KEYCODE_BACK </dev/null
    for app in "$BASIC" "$ADVANCED"; do profile_off "$app"; done
    adb shell "run-as $BASIC rm -f $LAB/unlocked-phones-count" </dev/null
    echo "NOT RUN: a memory that cannot be read, a lasting key that Android lets be used no more, and what comes back once Android has ended the app at such a result: the unit tests have them"
else
    echo "NOT RUN on API level $SDK: the pages of the memory: this emulator's answer makes no result that could be remembered"
fi

echo "== The readers' processes end, and nothing crashed"
no_readers() { ! grep -q ':second_phone' <<<"$(adb shell ps -A -o NAME </dev/null | tr -d '\r')"; }
within 30 no_readers || fail "a reader's process outlived its check"
for app in "$BASIC" "$ADVANCED"; do
    no_crash_since "$BEGAN" "$app" || fail "$app crashed, or its crashes could not be read"
done

echo "SECOND PHONE CHECK PASSED"
