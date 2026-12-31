#!/usr/bin/env bash
# The check from a second phone (ADR 0071), from end to end on one emulator, with both editions on it in the place of two phones: Basic
# asks and checks, Advanced and then Basic answer. The check has no screen yet, so the debug builds' dump drives it
# (app/src/debug/.../verifier/VerifierDump.kt); all else is the product's own way: the keystore's keys, the drawn codes read as pictures
# in the isolated process, the answer checked in another.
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
# 8. No process of the readers' outlives its check, and neither app crashed.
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

echo "== The readers' processes end, and nothing crashed"
no_readers() { ! grep -q ':second_phone' <<<"$(adb shell ps -A -o NAME </dev/null | tr -d '\r')"; }
within 30 no_readers || fail "a reader's process outlived its check"
for app in "$BASIC" "$ADVANCED"; do
    no_crash_since "$BEGAN" "$app" || fail "$app crashed, or its crashes could not be read"
done

echo "SECOND PHONE CHECK PASSED"
