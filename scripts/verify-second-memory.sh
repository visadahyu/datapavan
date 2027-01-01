#!/usr/bin/env bash
# What both phones remember of a check from a second phone (ADR 0071, unit 3), from end to end on one emulator, with both editions on it in the place of two phones: Basic asks, checks
# and remembers, Advanced answers and can be recognised. First by the debug builds' commands, then by the pages. What one check is without a memory is scripts/verify-second-phone.sh's;
# what the two share stands in scripts/second-phone.sh.
#
# 1. The memory by the dump's commands. With "Keep nothing on this phone" a yes gives an answer for now only, and no lasting key. Without it
#    Advanced answers as a phone that wants to be recognised: an unlocked phone, as every emulator is, is not remembered, and is where the lab's second switch lets it. At the next
#    check, after both apps were ended, no change is seen. Without its lasting key Advanced says that it cannot answer as known, and its answer for now only is not
#    recognised; nor is one with a new key, until Basic is told to remember that, nor those of another phone, in whose place Basic stands: with a key of its own and as if it were known.
#    All of it goes as the setting is turned on, with a wipe, and under the setting as the screen goes dark, the key that sealed it too. Where the phone names attest keys the lasting key has
#    to be one; the kind that was not seen is said.
# 2. The pages, by taps. The way in is walked once in each role; after that a debug build opens the first page by itself, as for scripts/talkback-walk.sh.
#    - Advanced is let be recognised from the page that says what that is, and Basic remembers it by the button under its result; neither does before the tap.
#    - A later check begins at the phone's page in Basic's list, and Advanced says that it is known before it answers: no change. For now only, as a new phone: not recognised, and nothing
#      changes on Advanced.
#    - With a new key: not recognised, and remembered by its button. Beside values that the lab moved: a change, by the new key. The page on Datapavan's mistakes leads back to that result
#      and its offer; remembered from now on, the next check sees no change from this day's. Left at that
#      result for longer than a minute, Basic keeps it and the camera's permission, which goes after "Done".
#    - Each side forgets after a question, which is protected from screenshots as the lists are: one phone on either, all of them on Advanced. Its list shows the last digits that tell two apart.
#    - With "Keep nothing on this phone" the page for the digits is the same, and the one behind its button has no choice, no yes, and names the setting after "Why?" alone.
# 3. No process of the readers' outlives its check, and neither app crashed.
#
# Android 10's emulator makes no result to remember, so there nothing of this runs, and the check says so.
#
# Only for emulators. It puts no app there: both editions' debug builds of this tree have to be on it already, Basic's as smoke.sh leaves it and Advanced's as smoke-network.sh does
# (the second shard, scripts/emulator-shard.sh). The seconds since it began stand behind each part, since a shard has a bound.
#
#   scripts/verify-second-memory.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/second-phone.sh
. "$ROOT/scripts/second-phone.sh"

part() { echo "== $* (at $SECONDS s)"; }

if ! facts_told; then
    echo "NOT RUN on API level $SDK: the memory of both phones, by the lab's commands and by its pages: this emulator's answer makes no result that could be remembered"
    ends_clean
    echo "SECOND MEMORY CHECK PASSED"
    exit 0
fi

part "The memory of both phones, by the lab's commands"
# An emulator's answer is a test phone's, which a debug build takes where this file says so.
adb shell "run-as $BASIC sh -c 'mkdir -p $LAB && touch $LAB/test-answers-count'" </dev/null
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
echo "NOT RUN: what an update, an older system or another state of the start changes, and the secure chip: an emulator has one state for ever"
echo "NOT RUN: what becomes of the file's key as a screen lock is taken off, and after an unlocking by a face: this emulator has no screen lock"

# --- The pages ---

# The button tagged $1, tapped where it stands if it is on the screen, which costs one look at it and not three; else as press() does.
tapped() { tap_id "$1" || press "$1"; }
# Flings the page in front to its foot, or to its head: none of them is longer than three flings.
flung() { # foot or head
    local size width height from to
    size=$(adb shell wm size </dev/null | tr -d '\r' | sed -n 's/.*: \([0-9]*\)x\([0-9]*\)$/\1 \2/p' | tail -1)
    width=${size% *}
    height=${size#* }
    from=$((height * 3 / 4))
    to=$((height / 4))
    [ "$1" = foot ] || { from=$to; to=$((height * 3 / 4)); }
    for _ in 1 2 3; do adb shell input swipe $((width / 2)) "$from" $((width / 2)) "$to" 200 </dev/null; done
    sleep 1
}
# The button tagged $1, which stands at the foot of its page: the way down is flung at once, and not looked at in half screens.
press_low() {
    flung foot
    tapped "$1"
}
# Reads the page in front, from where it is down to the element tagged $1, into READ: one walk down a page for every question on its words. A line for each text and for each thing that a
# screen reader would say in its place, without the signs that hold a value's direction; and for each tag "#tag", with whether it can be tapped.
read_down() {
    local seen
    READ=""
    for _ in $(seq 1 30); do
        dump_screen || return 1
        seen=$(adb shell cat "$DUMP" </dev/null | python3 -I -c '
import sys, xml.etree.ElementTree as ET
signs = {ord(sign): None for sign in "\u200e\u200f\u2066\u2067\u2068\u2069"}
for node in ET.fromstring(sys.stdin.read()).iter("node"):
    if not node.get("package", "").startswith("org.visadahyu.datapavan"):
        continue
    for words in (node.get("text"), node.get("content-desc")):
        if words:
            print(" ".join(words.translate(signs).split()))
    tag = node.get("resource-id")
    if tag:
        print("#" + tag)
        if node.get("clickable") == "true":
            print("#" + tag, "can be tapped" if node.get("enabled") == "true" else "is off")
')
        READ+=$seen$'\n'
        if grep -qxF -- "#$1" <<<"$seen"; then return 0; fi
        drag_up
    done
    return 1
}
# Whether a line of what was read holds the pattern $1, in the letters' case.
read_has() { grep -qE -- "$1" <<<"$READ"; }
# Whether Android lists $2 windows of the package $1 at the least, a page's and that of the question over it, and protects every one of them from screenshots.
windows_secure() {
    local windows
    windows=$(adb shell dumpsys window windows </dev/null 2>/dev/null | tr -d '\r') || return 1
    awk -v app="package=$1 " -v least="$2" '
        # By the package that owns it, since a question may have a name of its own.
        /^ *Window #[0-9]+ Window\{/ { ours = 0; attrs = 0 }
        !attrs && index($0 " ", app) { ours = 1 }
        ours && /mAttrs=/ { attrs = 1; seen++; said = "" }
        ours && attrs {
            said = said " " $0
            if (!/}$/) next
            # The flags of the window alone: what follows them, pfl= among it, begins with a small letter.
            if (match(said, /[^p]fl=[A-Z_ ]+/) && substr(said, RSTART, RLENGTH) ~ /[= ]SECURE( |$)/) secure++
            attrs = 0; ours = 0
        }
        END { exit !(seen >= least && secure == seen) }' <<<"$windows"
}
# The question before something is forgotten, over a page of the app $1, which is protected as the page is.
asked_first() {
    within 10 has_id second-forget-yes || fail "$1 forgets without a question"
    within 10 windows_secure "$1" 2 || fail "the question of $1 before it forgets is not protected from screenshots, or not in a window of its own"
}

# The first page of the check in the app $1 as $2, checking or checked: opened by the debug build itself, as if somebody had gone there.
opens() {
    adb shell am force-stop "$1" </dev/null
    start_w -n "$1/$SCREEN" --es screen_for_tests "second:$2" >/dev/null
    if [ "$2" = checking ]; then page second-start 60 "the check's first page did not open in $1"; else page second-before 60 "the check's first page did not open in $1"; fi
}
# Advanced's page for the digits from its first one, with those that Basic shows.
types_digits() {
    press_low second-go-on
    page second-digits-page 10 "after the yes there is no page for the digits"
    type_digits "$DIGITS"
}
# The page of Basic's list for the phone 1, and its digits; and Advanced, which has them, says that it knows the phone that asks.
asks_again_by_pages() {
    opens "$BASIC" checking
    press_low second-to-phones
    page second-phones 20 "the list of the phones that Basic remembers did not open"
    tapped second-phone-1
    page second-phone 10 "the phone that Basic remembers has no page"
    tapped second-again
    page second-ask 20 "from the phone's page there are no digits"
    DIGITS=$(question)
    [ "${DIGITS:1:5}" = "$PAIR" ] || fail "the phone was asked with the digits $DIGITS, and its pair is $PAIR"
    opens "$ADVANCED" checked
    types_digits
    press second-answer
    page second-known 30 "Advanced does not say that the phone that asks knows it"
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
    press_low second-to-reading
    page second-read 10 "the digits do not lead to the reading"
    dump "$BASIC" verifier-pick walked >/dev/null
    page "$1" 90 "the codes were handed over, and the result is another or none"
}
remembered_as() { [ "$(said_by second-remembering)" = "Remembered as:" ]; }
# The button under the result on Basic's page $1, which stands near its foot, and what the page says then.
remembers() {
    press_low second-remember
    within 30 remembered_as || fail "after the tap the page $1 says: $(said_by second-remembering)"
}
# The last digits that tell the pair $1 from the pair $2, two at the least: as either list shows it beside that one.
ending() {
    local many
    for many in 2 3 4; do
        [ "${1: -$many}" = "${2: -$many}" ] || { echo "${1: -$many}"; return; }
    done
    echo "$1"
}

# Digits of another pair than the pages will have, for a second phone in Advanced's list.
OTHERS=$DIGITS
OTHER=${OTHERS:1:5}
pages_begin
for app in "$BASIC" "$ADVANCED"; do profile_off "$app"; done
gives "$BASIC" verifier-forget-remembered 'forgotten true' || fail "Basic could not forget what it remembers"
gives "$ADVANCED" verifier-forget-recognisers 'forgotten true' || fail "Advanced could not forget who recognises it"
adb shell "run-as $BASIC sh -c 'mkdir -p $LAB && touch $LAB/test-answers-count $LAB/unlocked-phones-count'" </dev/null

part "The pages: both lists are empty, by the way that a user goes"
start_audit "$BASIC" || fail "Basic did not open"
open_tab phone || fail "Basic has no page of the phone"
scroll_to_id_from_top second-check-other || fail "the phone's page has no way to check another phone"
press second-check-other
page second-start 10 "the way in opened nothing"
press_low second-to-phones
page second-phones 20 "the list of the phones that Basic remembers did not open"
within 10 screen_has "This phone remembers no other phone" || fail "an empty list does not say that it is one"
secure "$BASIC"
tap_id second-back || fail "the list has no way back"
page second-start 10 "the list does not lead back to the first page"
press_low second-go-on
page second-ask 20 "after the yes there are no digits"
DIGITS=$(question)
[ "${#DIGITS}" = 24 ] || fail "the page shows ${#DIGITS} digits"
PAIR=${DIGITS:1:5}
start_audit "$ADVANCED" || fail "Advanced did not open"
tap_id settings || fail "Advanced has no settings"
scroll_to_id_from_top second-be-checked || fail "Advanced's settings have no way to have this phone checked"
press second-be-checked
page second-before 10 "the way in opened nothing"
press_low second-to-list
page second-list 20 "the list of the phones that can recognise Advanced did not open"
within 10 screen_has "No phone can recognise this one" || fail "an empty list does not say that it is one"
secure "$ADVANCED"
tap_id second-back || fail "the list has no way back"
page second-before 10 "the list does not lead back to the first page"

part "Advanced is let be recognised, and Basic remembers it, each by a tap"
types_digits
# What the page for the digits says and has, for the same with the setting on: of the lines with a letter in them, which leaves out the digits themselves.
digits_page() {
    flung head
    read_down second-choose || fail "the page for the digits has no button that lets the other phone recognise this one"
    read_has '^#second-choose can be tapped$' || fail "the button under the digits cannot be tapped"
    grep -E '[A-Za-z]' <<<"$READ" | sort -u
}
digits_page >"$WORK/without-the-setting"
tapped second-choose
page second-choice 30 "the choice did not open"
secure "$ADVANCED"
read_down second-recognise || fail "the page of the choice has no yes"
for words in "secure hardware makes a key for that one phone" "You can end it at any time" "then says that it does not recognise this one" "the numbers of the certificates"; do
    read_has "$words" || fail "the choice does not say: $words"
done
gives "$ADVANCED" verifier-recognisers 'recognisers 0' || fail "Advanced made a lasting key before the tap"
page second-choice 10 "the choice was gone"
tapped second-recognise
reads second-result
secure "$BASIC"
read_down second-name || fail "there is no field for a name"
read_has '^Remember this phone\?$' || fail "the result does not offer to remember the phone"
gives "$BASIC" verifier-remembered 'remembered 0' || fail "Basic remembered the phone before the tap"
page second-result 10 "the result was gone"
scroll_to_id second-name || fail "there is no field for a name"
tap_id second-name || fail "the field for a name could not be tapped"
sleep 1
adb shell input text Maryam </dev/null
press second-remember
within 30 remembered_as || fail "after the tap the page says: $(said_by second-remembering)"
maryam() { [ "$(said_by second-phone-name | tr -cd 'A-Za-z')" = Maryam ]; }
maryam || fail "the phone is remembered as $(said_by second-phone-name)"
gives "$BASIC" verifier-remembered 'remembered 1' || fail "Basic does not remember the phone"
front "$ADVANCED"
page second-codes 20 "Advanced's codes were gone"
press_low second-done
page second-after 10 "the check did not end"
within 10 screen_has "This phone keeps a key" || fail "Advanced does not say that it keeps a key"
echo "  remembered on both phones, each by a tap"

part "No change"
asks_again_by_pages
tapped second-as-known
reads second-no-change
read_down say-wrong || fail "the page of no change does not end with the line on a mistake"
read_has '^No change seen$' || fail "the page of no change has another title"
read_has '^The same key answered\. Nothing but updates differs from the check of [0-9]{4}-[0-9]{2}-[0-9]{2}\.$' || fail "no change does not name the check that it was held against"
read_has "This check does not find apps that spy" || fail "the limits do not stand under no change"
! read_has '^#second-remember$' || fail "where nothing changed there is something to remember"

part "Not recognised: as a new phone, for now only"
asks_again_by_pages
tapped second-as-new
page second-new 10 "\"Answer as a new phone\" opened nothing"
within 10 screen_has "If you answer for now only, nothing changes here" || fail "the page does not say that nothing changes here"
tapped second-for-now
reads second-not-recognised
read_down say-wrong || fail "the page does not end with the line on a mistake"
read_has '^Not recognised$' || fail "the page of a phone that was not recognised has another title"
! read_has "No change|Nothing but updates" || fail "a phone that was not recognised is told with the words of no change"
read_has "This check does not find apps that spy" || fail "the limits do not stand under it"
read_has "^Until you know why, write and open nothing private on that phone" || fail "the last words are not those for a phone that nobody is known to have changed"
gives "$ADVANCED" verifier-recognisers 'recognisers 1' || fail "an answer for now only cost Advanced its lasting key"

part "Not recognised: as a new phone, with a new key, which is remembered"
asks_again_by_pages
tapped second-as-new
page second-new 10 "\"Answer as a new phone\" opened nothing"
tapped second-choose
page second-choice 30 "the choice did not open"
read_down second-recognise || fail "the page of the choice has no yes"
read_has "^The key by which that phone knew this one until now goes as soon as the new codes are shown" || fail "the choice does not say that the key from before goes"
tapped second-recognise
reads second-not-recognised
remembers second-not-recognised
maryam || fail "the phone lost its name: $(said_by second-phone-name)"
gives "$ADVANCED" verifier-recognisers 'recognisers 1' || fail "Advanced has not the new lasting key alone"
gives "$BASIC" verifier-remembered 'remembered 1' || fail "Basic does not remember one phone"

part "A change, by the new key"
gives "$BASIC" verifier-alter 'altered 1' || fail "the lab could not move what Basic remembers"
asks_again_by_pages
tapped second-as-known
reads second-changed
read_down say-wrong || fail "the page of a change does not end with the line on a mistake"
read_has '^Something changed$' || fail "the page of a change has another title"
read_has '^Older than what is remembered$' || fail "an older patch is not told as older"
read_has "^Choose this only if you know what changed it" || fail "the offer to remember a change does not say when to take it"
# The page over it takes its place, and the check waits beneath it: Android keeps nothing that this result could come back from.
say_wrong_and_back || fail "the result has no line on a mistake of Datapavan's, or did not come back from its page"
page second-changed 10 "back from the page on a mistake the result was gone"
remembers second-changed

part "No change, from what was remembered from now on"
today=$(adb shell date +%F </dev/null | tr -d '\r')
asks_again_by_pages
tapped second-as-known
reads second-no-change
within 10 screen_has "The same key answered. Nothing but updates differs from the check of .*$today" || fail "after \"Remember this from now on\" the next check was not held against this day's"

if [ "$SDK" -ge 33 ]; then
    # Android would take the permission a minute after Basic is out of sight, and end its process with this result in it: of one that cannot come back it is not given back.
    # Basic stays behind Advanced from here on, for what is asked of that one alone.
    adb shell pm grant "$BASIC" "$CAMERA" </dev/null
    left=$SECONDS
fi

part "Forgotten in Advanced, after a question"
# A second phone that can recognise Advanced, by the lab: its digits are of the part before. With one entry alone nothing would be told apart, and "Forget all of them" would be one more "Forget".
tell "$ADVANCED" verifier-recognise "$OTHERS"
gives "$ADVANCED" verifier-recognisers 'recognisers 2' || fail "Advanced has not two lasting keys for two pairs"
opens "$ADVANCED" checked
press_low second-to-list
page second-list 20 "the list did not open"
ours="second-forget-$(ending "$PAIR" "$OTHER")"
other="second-forget-$(ending "$OTHER" "$PAIR")"
within 20 has_id "$ours" && has_id "$other" || fail "the list does not show the last digits of $PAIR and $OTHER: $(said_by second-list)"
secure "$ADVANCED"
read_down second-forget-all || fail "the list has no \"Forget all of them\""
! read_has "$PAIR|$OTHER" || fail "the list shows a whole pair"
scroll_to_id_from_top "$ours" || fail "the phone is not in the list any more"
press "$ours"
asked_first "$ADVANCED"
tap_id second-forget-yes || fail "the question has no yes"
only_other() { has_id "second-forget-${OTHER:3}" && gone_id "$ours"; }
[ "$ours" != "second-forget-${OTHER:3}" ] && within 30 only_other || fail "the phone is in the list still, or the other is not: $(said_by second-list)"
gives "$ADVANCED" verifier-recognisers 'recognisers 1' || fail "Advanced has the key still, or has lost the other"
page second-list 10 "the list was gone"
press second-forget-all
asked_first "$ADVANCED"
tap_id second-forget-yes || fail "the question has no yes"
within 30 screen_has "No phone can recognise this one" || fail "a phone is in the list still: $(said_by second-list)"
gives "$ADVANCED" verifier-recognisers 'recognisers 0' || fail "Advanced has a key still"

part "With \"Keep nothing on this phone\""
tell "$ADVANCED" verifier-keep-nothing on
opens "$ADVANCED" checked
types_digits
digits_page >"$WORK/with-the-setting"
diff "$WORK/without-the-setting" "$WORK/with-the-setting" >"$WORK/differs" || { SAID=$(cat "$WORK/differs"); fail "the page for the digits is another one with the setting on"; }
tapped second-choose
page second-no-choice 30 "with the setting on the button leads to no page that says that there is no choice"
secure "$ADVANCED"
read_down second-why || fail "the page without a choice has no \"Why?\""
read_has "^On this phone, no other phone can be let recognise it" && read_has '^#second-for-now can be tapped$' || fail "the page without a choice does not say so, or has no way on"
! read_has '^#second-recognise$|Keep nothing' || fail "the page without a choice has a yes, or names the setting before anybody asked"
tapped second-why
within 10 screen_has "With .*Keep nothing on this phone.* that phone cannot recognise this one" || fail "asked why, the page does not say it"
tapped second-for-now
page second-codes 120 "the way on from there gives no codes"
gives "$ADVANCED" verifier-recognisers 'recognisers 0' || fail "with the setting on Advanced made a lasting key"

part "Basic's result after all that"
if [ "$SDK" -ge 33 ]; then
    [ $((SECONDS - left)) -ge 80 ] || sleep $((80 - SECONDS + left))
    camera_held || fail "left at a result that cannot come back, Basic gave the camera's permission back"
    front "$BASIC"
    page second-no-change 20 "left for more than a minute, Basic lost its result"
    press_low second-leave
    adb shell input keyevent KEYCODE_HOME </dev/null
    sleep 3
    adb shell am kill "$BASIC" </dev/null
    within 60 camera_not_held || fail "after \"Done\" Basic keeps the camera's permission"
    echo "  it outlived $((SECONDS - left)) s behind another app, and \"Done\" gave the camera's permission back"
else
    echo "NOT RUN on API level $SDK: the camera's permission at a result that cannot come back: Android can take one back from 13 on"
fi

part "Forgotten in Basic, after a question"
opens "$BASIC" checking
press_low second-to-phones
page second-phones 20 "the list of the phones that Basic remembers did not open"
tapped second-phone-1
page second-phone 10 "the phone has no page"
secure "$BASIC"
read_down second-forget || fail "the phone's page has no way to forget it"
read_has "^Remembered, or remembered anew, on: $today\$" && read_has "^What stands below is of the check of: $today\$" || fail "the phone's page does not say of which day it is"
read_has "the last digits ${PAIR:3}\\." || fail "the phone's page does not show the last two digits alone"
! read_has "$PAIR" || fail "the phone's page shows the whole pair"
press second-forget
asked_first "$BASIC"
! no_memory_file || fail "Basic forgot before the answer to its question"
tap_id second-forget-yes || fail "the question has no yes"
page second-phones 20 "after forgetting the list did not come"
within 10 screen_has "This phone remembers no other phone" || fail "the phone is in the list still"
no_memory_file || fail "the file is there still"

start_audit "$BASIC" || fail "Basic did not open"
tap_id settings || fail "Basic has no settings"
press profile-switch
within 10 screen_has "It also deletes the phones that this one remembers" || fail "the setting does not say what else it deletes"
adb shell input keyevent KEYCODE_BACK </dev/null
for app in "$BASIC" "$ADVANCED"; do profile_off "$app"; done
echo "NOT RUN: a memory that cannot be read, a keystore that does not say who can recognise this phone, a lasting key that Android lets be used no more, leaving while an answer is made, and what comes back once Android has ended the app at such a result: the unit tests have them"
echo "NOT RUN: a new name for a phone that is remembered, \"Forget all of them\" in Basic, a rotation, text at 200 per cent and a language from right to left on these pages, and the keyboard's own suggestions for a name"

ends_clean

echo "  $SECONDS s in all"
echo "SECOND MEMORY CHECK PASSED"
