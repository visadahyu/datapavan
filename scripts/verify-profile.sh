#!/usr/bin/env bash
# W9 part 1's emulator check (ADR 0047, the profile for phones that may be searched; ADR 0040, decision 3): the switch,
# what turning it on deletes, Advanced's own lock, Recents and the keyboard under the profile, the PanicKit responder
# against the project's own fixture (scripts/panic-fixture), the wipes, and that ordinary use keeps everything; then
# Basic's switch, Recents and the connected wipe. The app's files are read with run-as, and its Keystore's aliases by
# the debug build's lab command (`profile-state`); nothing names a real app or server.
#   0. a new install, the switch never answered: Advanced reads it as on, so the log keeps nothing, the audit's journal,
#      review and scan stay off the disk, every network screen asks for a code first, and an app chained with no tool
#      found yet is held until the tool answers, which the service looks for again by itself (review K5, K1, N4);
#   1. ordinary use keeps everything: with the switch off, every file and key a debug-only lab command seeds survives a
#      restart;
#   2. the switch turned on by taps, with a code set in the same flow, leaves the files and the aliases decision 3 keeps;
#   3. the lock: the phone's PIN set by locksettings (removed after), five wrong codes and the wait, the right code;
#      Home under the profile locks at once; screen off and on locks; the keyboard is asked not to learn;
#      `dumpsys activity recents` lists no task of Advanced once it was left; going back to the audit locks and leaves
#      the audit open;
#  3a. the page "If Datapavan is wrong" stands under the profile too: opened from "Now" behind the lock, in a protected window, it leaves no file
#      and nothing on the clipboard, which the test tool reads before and after, and Home locks from it and takes its card from Recents;
#  3b. from Android 14 on, a screen-off Android held for the audit's frozen process until the network screen opened
#      after the screen came on again clears the audit's memory and leaves that screen open (BH1);
#  3c. the same with the audit's task of before left: handed over with nothing in front, the late path ends that task;
#      as the network screen opens, that screen stays, in a task of its own and on the audit's, where only the audit's
#      screen ends;
#   4. PanicKit: .a connected by its CONNECT and the user's tap behind the lock; .b, the impostor (.a signed with another
#      key), .a's plain startActivity and .a's trigger relayed by .b with FLAG_ACTIVITY_FORWARD_RESULT each only lock, as
#      the responder's own answer in the debug log says, and change no file; .a's trigger wipes everything but the kept
#      list, the switch still on, the code and the pin kept, the clipboard cleared of a value copied from a field of the
#      network screen before, which the test tool read there marked sensitive (W9 part 1's review C3), and onboarding,
#      whose file it took, runs again behind the code (W9, part 2);
#   5. the network process killed between the markers: the wipe is finished at its next start;
#   6. the phone's screen lock removed: the code is not let through without its key, and no key is made quietly;
#   7. Basic: the switch, Recents, and .a's connected wipe, with no lock.
#
#   scripts/verify-profile.sh [Advanced's debug APK] [Basic's debug APK]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ADVANCED_APK="${1:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
BASIC_APK="${2:-$ROOT/android/app/build/outputs/apk/debug/app-debug.apk}"
PKG=org.visadahyu.datapavan.advanced
BASIC=org.visadahyu.datapavan
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
SERVICE=org.visadahyu.datapavan.network.NetworkVpnService
FIXTURE=org.visadahyu.datapavan.panicfixture
A=$FIXTURE.a
B=$FIXTURE.b
TOOL=org.visadahyu.datapavan.testtool
TOOL_PORT=10870
CHAIN_XML=$(mktemp)
REVIEW_XML=$(mktemp)
CODE=246813
PIN=1111
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

[ -n "${ANDROID_SERIAL:-}" ] || { echo "set ANDROID_SERIAL to the emulator's serial" >&2; exit 2; }
is_emulator || { echo "verify-profile.sh runs on an emulator only" >&2; exit 2; }
SDK=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
PIN_SET=""

cleanup() {
    adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
    if [ -n "$PIN_SET" ]; then adb shell locksettings clear --old "$PIN" >/dev/null 2>&1 || true; fi
    for app in "$A" "$B" "$TOOL"; do adb uninstall "$app" >/dev/null 2>&1 || true; done
    rm -f "$CHAIN_XML" "$REVIEW_XML"
    adb shell pm clear "$PKG" >/dev/null 2>&1 || true
    adb shell pm clear "$BASIC" >/dev/null 2>&1 || true
}
check_evidence_on cleanup

fail() {
    check_failed "$*"
    echo "PROFILE CHECK FAILED: $*" >&2
    echo "the profile's state:" >&2
    state >&2 || true
    echo "the fixture's lines:" >&2
    fixture_log | tail -20 >&2 || true
    adb logcat -d -b crash 2>/dev/null | tail -30 >&2 || true
    exit 1
}
ok() { echo "ok: $*"; }

dump() { adb shell dumpsys activity service "$PKG/$SERVICE" "$@" | tr -d '\r'; }
state() { dump profile-state; }
state_of() { sed -n "s/^ *$1 //p" <<<"$(state)"; }
fixture_log() { tag_log DatapavanPanicFixture; }
# Whether the tunnel is up: Android names its owner, as OwnerUid from Android 11 on and as EstablishingAppUid on Android
# 10 (vpn_owner_pattern; 2026-12-09, seen on dp-api29).
vpn_up() { vpn_is_up "$PKG"; }

# The app's files, as `ls -R` names them from its data folder, the folders the sweep goes through only; lib, code_cache
# and Android's own are not the app's to keep.
files_of() {
    adb shell run-as "$1" sh -c "'cd /data/data/$1 && for d in files no_backup cache databases shared_prefs; do [ -d \$d ] && find \$d; done'" </dev/null |
        tr -d '\r' | grep -v '^\(files\|no_backup\|cache\|databases\|shared_prefs\)$' | sort
}
# A hash of the app's files, names and bytes, the lock's file left out (a right code rewrites its count). On Android 10 the sealed
# settings' too: the count of the questions to Android moves in them by itself (ADR 0066; CI run 51209061008).
[ "$(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')" != 29 ] || MOVES="! -name network-settings"
hash_of() {
    adb shell run-as "$1" sh -c "'cd /data/data/$1 && find files no_backup databases shared_prefs -type f ! -name lock ! -name lock.new ${MOVES:-} 2>/dev/null | sort | xargs md5sum'" </dev/null | tr -d '\r' | md5sum | cut -d' ' -f1
}
has_file() { grep -qx "$2" <<<"$(files_of "$1")"; }

# A file of the audit's own, put in place while its process does not run, as the audit writes it.
put_file() {
    local pkg=$1 path=$2 text=$3
    adb shell run-as "$pkg" sh -c "'mkdir -p \$(dirname /data/data/$pkg/$path) && printf \"%b\" \"$text\" > /data/data/$pkg/$path'" </dev/null
}
seed_audit() {
    local pkg=$1
    adb shell am force-stop "$pkg"
    put_file "$pkg" files/journal.txt 'datapavan-journal 1\nsession\t1000\tLIGHT\t-\n'
    # Written whole from a local file, its XML's quotes as Android's own preferences write them (W9, part 3: the shell's
    # quoting had taken them out, and only the file's existence was checked).
    printf '%s\n' "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>" '<map>' "    <string name=\"$A\">MICROPHONE</string>" '</map>' \
        >"$REVIEW_XML"
    adb shell "run-as $pkg sh -c 'mkdir -p shared_prefs && cat > shared_prefs/sensor_review.xml'" <"$REVIEW_XML"
    grep -qF "<string name=\"$A\">MICROPHONE</string>" <<<"$(adb shell run-as "$pkg" cat shared_prefs/sensor_review.xml </dev/null | tr -d '\r')" ||
        fail "the seeded sensor review is not the XML Android's preferences write"
    put_file "$pkg" no_backup/tracker-scan.tsv "data\tlab\n$A\t1\t0\t1\t\n"
}

# Starts the network screen with its debug extra that starts the tunnel, waiting for it at most a minute (review K7). While
# no process of the app runs, as after a force-stop, it first lets Android end the old screens (adb-ui.sh's
# old_screens_gone: on Android 14 a removal of one that timed out killed the network process just started for the new
# task, and no tunnel came; dp-api34, 2026-12-15, step 1).
start_tunnel() {
    old_screens_gone "$PKG"
    timeout -k 5 60 adb shell am start -W -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null </dev/null || true
}
# Whether the lab's dump says the chain's tool is kept in memory alone, the chain on.
tool_in_memory() { [ "$(state_of profile-tool)" = "memory chain true" ]; }
# A file of the app's, written whole from the local file $3 while no process of the app runs.
put_whole() { adb exec-in "run-as $1 sh -c 'mkdir -p /data/data/$1/${2%/*} && cat > /data/data/$1/$2'" <"$3"; }

# Turns the switch off for the checks of ordinary use, by its file, while no process of the app runs (debug builds).
switch_file() { adb shell run-as "$1" sh -c "'mkdir -p /data/data/$1/no_backup && printf $2 > /data/data/$1/no_backup/profile'" </dev/null; }

# Types the code into the field tagged $1 and taps the button tagged $2.
type_code() {
    tap_id "$1" || fail "no field $1 on the screen"
    sleep 1
    adb shell input text "$3"
    adb shell input keyevent KEYCODE_ESCAPE >/dev/null 2>&1 || true
    tap_id "$2" || fail "no button $2 on the screen"
}
locked_screen() { dump_screen && has_id lock-code; }
# Whether the network screen shows the lock's lost key: it says that the code can no longer be checked.
lost_key_screen() { dump_screen && screen_has "The code can no longer be checked"; }
unlock() {
    within 10 locked_screen || fail "the lock screen did not show"
    type_code lock-code lock-open "$CODE"
    within 20 gone_id lock-code || fail "the right code did not open Advanced"
}
open_network() {
    adb shell input keyevent KEYCODE_WAKEUP
    adb shell am start -n "$PKG/$NETWORK_SCREEN" >/dev/null
    sleep 2
}
# True when the element tagged $1 is on the screen clear of its bottom edge. An element the edge cuts is moved up first
# by a slow, short swipe in the screen's upper half, where scroll_high's swipes start: on Android 11 only the top 25 px
# of the custom resolver's field showed at the list's bottom, and a tap there reached its frame, not the field, which
# took no focus (the F.2 full run, 2026-12-09, dp-api30).
found_clear() {
    local bounds size width height
    has_id "$1" || return 1
    size=$(adb shell wm size </dev/null | tr -d '\r' | sed -n 's/.*: \([0-9]*\)x\([0-9]*\)$/\1 \2/p' | tail -1)
    width=${size% *}
    height=${size#* }
    for _ in 1 2 3; do
        bounds=$(adb shell cat "$DUMP" </dev/null | grep -o "resource-id=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 |
            grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' ')
        set -- "$1" $bounds
        [ $# -eq 5 ] || return 1
        [ "$5" -le $((height * 7 / 8)) ] && return 0
        adb shell input swipe $((width / 2)) $((height * 9 / 20)) $((width / 2)) $((height * 7 / 20)) 1000 </dev/null
        sleep 1
        has_id "$1" || return 1
    done
    return 0
}
# Scrolls the open network screen down until the text $1 (or, with -id, the element tagged $1) is on it, by swipes in the
# screen's upper half: on Android 10, once the code has been typed in Advanced's lock, the screen's scrolling column ends
# a keyboard's height above the navigation bar, and a swipe that starts below it moves nothing (adb-ui.sh's scroll_to
# starts at three quarters; found on the Android 10 emulator in W9 part 3).
scroll_high() {
    local by=screen_has size width height
    if [ "$1" = -id ]; then by=found_clear; shift; fi
    "$by" "$1" && return 0
    # From the top, as scroll_to goes: its swipes down start at a quarter of the screen, inside the column.
    scroll_to_top
    size=$(adb shell wm size </dev/null | tr -d '\r' | sed -n 's/.*: \([0-9]*\)x\([0-9]*\)$/\1 \2/p' | tail -1)
    width=${size% *}
    height=${size#* }
    for _ in $(seq 1 30); do
        adb shell input swipe $((width / 2)) $((height * 9 / 20)) $((width / 2)) $((height / 10)) 300 </dev/null
        sleep 1
        "$by" "$1" && return 0
    done
    return 1
}
# The clipboard as the test tool reads it with its window in focus, as Android lets only the app in focus read it
# (scripts/test-tool): "none", or "sensitive=BOOL text=TEXT"; empty where the tool logged nothing within 10 s.
clip_now() {
    local word="read$RANDOM" line=""
    timeout -k 5 60 adb shell am start -W -n "$TOOL/.ToolActivity" --es read_clip "$word" </dev/null >/dev/null
    for _ in $(seq 1 10); do
        line=$(adb logcat -d -s DatapavanTestToolClip </dev/null | tr -d '\r' | sed -n "s/.*DatapavanTestToolClip: clip $word //p" | tail -1)
        [ -n "$line" ] && break
        sleep 1
    done
    echo "$line"
}
# Copies the word $1 from the open network screen as a user copies a value from a field: typed into the custom
# resolver's address, selected by a long press on it, and copied by the keyboard's Copy key, through Compose's clipboard,
# which ProtectedContent hands to SensitiveCopy (W9 part 1's review C3). The address is never tested, so nothing is saved.
copy_from_field() {
    local word=$1 bounds tapped
    scroll_high "Your own resolver" || fail "the network screen shows no custom resolver"
    tap_text "Your own resolver" || fail "the custom resolver could not be chosen"
    within 10 scroll_high -id dns-custom-at || fail "no custom resolver's address field"
    tap_id dns-custom-at || fail "the custom resolver's address field could not be tapped"
    # Where the dump before the tap had it, for a failure's line.
    tapped=$(adb shell cat "$DUMP" | grep -o 'resource-id="dns-custom-at"[^>]*bounds="[^"]*"' | head -1 | grep -o 'bounds="[^"]*"' || true)
    sleep 1
    adb shell input text "$word"
    sleep 1
    dump_screen || fail "the screen could not be read"
    adb shell cat "$DUMP" | grep_whole -q "text=\"$word\"" || fail "the custom resolver's address does not hold $word (tapped at ${tapped:-unknown})"
    bounds=$(adb shell cat "$DUMP" | grep -o 'resource-id="dns-custom-at"[^>]*bounds="[^"]*"' | head -1 | grep -o 'bounds="[^"]*"' |
        grep -o '[0-9]\+' | tr '\n' ' ')
    [ -n "$bounds" ] || fail "the custom resolver's address field has no bounds"
    set -- $bounds
    # A long press on the word, near the field's start, where it is written.
    adb shell input swipe $(($1 + 100)) $((($2 + $4) / 2)) $(($1 + 100)) $((($2 + $4) / 2)) 1000
    sleep 1
    adb shell input keyevent KEYCODE_COPY
    sleep 1
}
# Unlocks the phone's own keyguard (the PIN set for the lock's key).
phone_unlock() {
    unlock_by_pin "$PIN" || fail "the phone's keyguard stayed after its PIN, three times (it shows, it is on its way out: $(keyguard_state))"
}
# The screen's broadcasts Android holds for a process of the package $1, one line "PID:PROCESS ACTION" each (SCREEN_OFF or
# SCREEN_ON), as its activity manager's per-process queues list them (`dumpsys activity broadcasts`; "DEFERRED" there).
# From Android 14 on, Android holds them for a cached process until the process is active again, a process of its UID in
# front, or until a dump of a service lifts its freezer for a moment (logged as "freezer override"); this read lifts
# nothing (seen on dp-api35-ci, 2026-12-13). Releases before 14 hold none, and list no such queues. Fails where the dump
# cannot be read, which is never read as nothing held.
held_screen_broadcasts() {
    local queues
    queues=$(adb shell dumpsys activity broadcasts </dev/null) && [ -n "$queues" ] || return 1
    tr -d '\r' <<<"$queues" | awk -v pkg="$1" '
        /^  .*Per-process queues:$/ { queues = 1; next }
        queues && /^  [^ ]/ { queues = 0 }
        queues && /^    [0-9a-f]+ [0-9]+:/ { split($2, path, "/"); process = path[1]; split(process, name, ":"); mine = name[2] == pkg }
        queues && mine && match($0, /android\.intent\.action\.SCREEN_(ON|OFF)/) { print process " " substr($0, RSTART + 22, RLENGTH - 22) }'
}
# Whether Android's freezer holds the process $1 (a pid) now, as its activity manager's list of processes says; a read
# that lifts nothing, as a dump of a service would.
frozen() {
    adb shell dumpsys activity processes </dev/null | tr -d '\r' |
        awk -v pid="$1" '/^  [^ ]/ { mine = 0 } /^  \*[A-Z]+\* UID / { mine = index($0, " " pid ":") > 0 } mine && /isFrozen=true/ { found = 1 } END { exit !found }'
}
# Whether Android holds the screen-off for the process $1 (a pid) of the package, or no longer.
screen_off_held() {
    local held
    held=$(held_screen_broadcasts "$PKG") || return 2
    grep -qx "$1:$PKG SCREEN_OFF" <<<"$held"
}
screen_off_landed() {
    local held
    held=$(held_screen_broadcasts "$PKG") || return 1
    ! grep -qx "$1:$PKG SCREEN_OFF" <<<"$held"
}
# Whether the audit's process $1 no longer has its screen-off held, a dump of the audit's own service made each time it
# still has, saying what Android held before and after it. On Android 15 and 17 one dump hands it over; on Android 14
# one did not within 20 s, and repeated dumps did, some 20 s on (dp-api34, 2026-12-15, step 3's wait and 3c's dump), so
# the dump is made again each try rather than once.
audit_dump_landed() {
    screen_off_landed "$1" && return 0
    echo "held before a dump of the audit's service: $(held_screen_broadcasts "$PKG" | tr '\n' ' ')"
    adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.audit.ScanService" </dev/null >/dev/null
    sleep 1
    echo "held after it: $(held_screen_broadcasts "$PKG" | tr '\n' ' ')"
    screen_off_landed "$1"
}
# Why Android no longer holds the screen-off for the audit's process $1: it was handed over, or Android ended the process,
# which takes what it held, with Android's reason from its events (on dp-api37-16k, 2026-12-13: "Sync transaction while
# frozen", a synchronous call into the process while it was frozen: the network part's own read of the audit's scan,
# one way since BH1's unit 3, no_frozen_sync_kill_since).
hold_lost() {
    local now reason
    now=$(adb shell pidof "$PKG" </dev/null | tr -d '\r' || true)
    if [ "$now" = "$1" ]; then
        echo "the audit's screen-off landed"
        return
    fi
    reason=$(adb logcat -d -b events </dev/null | tr -d '\r' |
        sed -n "s/.* am_kill *: \[[0-9]*,$1,${PKG//./\\.},[0-9]*,\([^],]*\)[],].*/\1/p" | tail -1)
    echo "Android ended the audit's frozen process ${reason:+(\"$reason\") }with what it held"
}
# Whether Android holds no screen's broadcast for a process of the package any more. Each call that finds one says what
# was held, then lifts Android's freezer for a moment by a dump of the network part's service, which hands a cached process
# what Android held for it (seen on dp-api35-ci, 2026-12-13), and says what is held after it, so that the run's log shows
# whether each dump released the hold on every version CI runs (review 9: on 2026-12-12 CI's own timeline read as a dump
# that did not).
screen_broadcasts_landed() {
    local held after
    held=$(held_screen_broadcasts "$PKG") || return 1
    [ -z "$held" ] && return 0
    echo "held before a dump of the service: $(tr '\n' ' ' <<<"$held")"
    dump profile-state >/dev/null
    after=$(held_screen_broadcasts "$PKG") || after="(not read)"
    echo "held after the dump: ${after:+$(tr '\n' ' ' <<<"$after")}${after:-none}"
    [ -z "$after" ]
}
# Holds the audit's screen-off, as CI's emulator held it on 2026-12-12 (steps 3b and 3c): the audit's process $1 running
# with no screen of the app on screen, frozen by Android's own freezer, the screen off, then on and unlocked with no dump
# of a service, which would lift the freezer; fails unless Android still holds the screen-off for that process.
hold_audit_screen_off() {
    within 90 frozen "$1" ||
        fail "Android's freezer did not freeze the audit's process ($1) within 90 s (running now: $(adb shell pidof "$PKG" </dev/null | tr -d '\r' || true))"
    clear_log
    adb shell input keyevent KEYCODE_SLEEP
    sleep 2
    screen_off_held "$1" ||
        fail "Android did not hold the screen-off for the audit's frozen process ($(hold_lost "$1"); held: $(held_screen_broadcasts "$PKG" | tr '\n' ' ')): nothing would be checked"
    phone_unlock
    screen_off_held "$1" || fail "$(hold_lost "$1") before a screen of the app opened: nothing would be checked"
    echo "Android holds the audit's screen-off with the screen on and unlocked"
}
# Whether the audit's line of its last screen-off (ScreenProtection.finishTasksAtScreenOff, debug builds) since the last
# clear_log reads $1, a pattern of the whole rest ("late=... front=... ended=... trimmed=... kept=..."), its memory's
# generation one more after the clear than before it.
audit_screen_off_was() {
    local line before after rest re='^audit memory=([0-9]+)->([0-9]+) (.*)$'
    line=$(tag_log DatapavanScreenOff | grep '^audit ' | tail -1)
    [[ $line =~ $re ]] || return 1
    before=${BASH_REMATCH[1]} after=${BASH_REMATCH[2]} rest=${BASH_REMATCH[3]}
    [ "$after" -eq $((before + 1)) ] && [[ $rest =~ ^$1$ ]]
}
# The task of the screen $1 (a class of the package) that Android has resumed, by its number, or nothing: the resumed
# one, not the first record listed, which can be a screen of before still ending.
task_of_screen() {
    adb shell dumpsys activity activities </dev/null | tr -d '\r' | grep -m1 -oE "ResumedActivity[:=] *ActivityRecord\{[0-9a-f]+ u0 $PKG/$1 t[0-9]+" |
        sed 's/.* t//' || true
}
# The app's kills, ended screens and removed tasks that Android logged since the mark $1 (log_mark), for a failure's
# message: a process that died with its screen stopped and no state saved takes its task with it.
app_endings() {
    adb logcat -d -b events -T "$1" </dev/null 2>/dev/null | tr -d '\r' | grep -E "am_kill|am_proc_died|wm_finish_activity|wm_task_removed" |
        grep -F "$PKG" | sed 's/^[0-9-]* //' | cut -c1-160 | tr '\n' ';' || true
}
# The app's screens as Android lists them, each with its task, for a failure's message.
app_screens() {
    adb shell dumpsys activity activities </dev/null | tr -d '\r' | grep -oE "Hist +#[0-9]+: ActivityRecord\{[0-9a-f]+ u0 $PKG/[^ ]+ t[0-9]+" |
        sed 's/.*\///' | tr '\n' ' ' || true
}
# Whether Android still lists the task numbered $1 among the recent tasks, in Recents or not.
task_listed() { grep -qE "Recent #[0-9]+: Task(Record)?\{[0-9a-f]+ #$1 " <<<"$(adb shell dumpsys activity recents </dev/null | tr -d '\r')"; }
# Whether Android lists the screen $1 (a class of the package) in the task numbered $2.
screen_in_task() {
    local screens
    screens=$(adb shell dumpsys activity activities </dev/null | tr -d '\r') || return 2
    grep -q "ActivityRecord{[0-9a-f]* u0 $PKG/$1 t$2}" <<<"$screens"
}
# Whether Android lists a task of the package $1 in Recents that is not excluded.
in_recents() {
    local line flags
    # Each task's base intent, "intent={flg=0x... cmp=PACKAGE/...}" on Android 10 to 17: a task of the package counts
    # unless its flags hold FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS (0x00800000), which setExcludeFromRecents sets.
    while IFS= read -r line; do
        case $line in *"intent={"*"cmp=$1/"*) ;; *) continue ;; esac
        flags=$(sed -n 's/.*intent={flg=\(0x[0-9a-f]*\).*/\1/p' <<<"$line")
        [ -z "$flags" ] && return 0
        [ $((flags & 0x00800000)) -eq 0 ] && return 0
    done < <(adb shell dumpsys activity recents </dev/null | tr -d '\r')
    return 1
}
# Whether the input method's dump holds the code's field (a number password, inputType 0x12), or a field of the input
# type $2, with IME_FLAG_NO_PERSONALIZED_LEARNING (0x1000000) among its options.
no_learning() {
    local value
    for value in $(grep -o "inputType=${2:-0x12} imeOptions=0x[0-9a-f]*" <<<"$1" | sed 's/.*imeOptions=//'); do
        [ $((value & 0x1000000)) -ne 0 ] && return 0
    done
    return 1
}
fixture() {
    local app=$1 action=$2 how=${3:-result}
    clear_log
    adb shell am start -n "$app/$FIXTURE.Send" --es action "$action" --es target "$4" --es how "$how" --es relay "$B" >/dev/null
}
# The answer the fixture $2 got to its action $1, as it logged it: ok or canceled.
answer_of() {
    local line=""
    for _ in $(seq 1 20); do
        # Only an answer after this action was sent: a slow emulator can log an earlier one's late.
        line=$(fixture_log | awk -v want="^answer $1 [a-z]+ $2\$" '/^sent / { line = ""; after = 1; next } after && $0 ~ want { line = $0 } END { print line }')
        [ -n "$line" ] && break
        sleep 0.5
    done
    line=${line#"answer $1 "}
    printf '%s\n' "${line% *}"
}

"$ROOT/scripts/panic-fixture/build.sh" >/dev/null
"$ROOT/scripts/test-tool/build.sh" >/dev/null
# The device's time before the install: a crash of either edition from here on fails the check.
run_mark=$(log_mark)
adb install -r "$ADVANCED_APK" >/dev/null
clear_data "$PKG" || fail "the data of $PKG was not cleared"
# Onboarding run to its end (W9, part 2; adb-ui.sh's setup_done), so that the network screen opens as it does after it;
# the switch stays unasked until this check sets it.
setup_done "$PKG"
for role in a b; do
    adb uninstall "$FIXTURE.$role" >/dev/null 2>&1 || true
    adb install "$ROOT/build/panic-fixture/panic-fixture-$role.apk" >/dev/null
done
adb uninstall "$TOOL" >/dev/null 2>&1 || true
adb install "$ROOT/build/test-tool/test-tool.apk" >/dev/null
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
[ "$SDK" -lt 37 ] || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK

echo "== 0. a new install, the switch never answered"
has_file "$PKG" no_backup/profile && fail "a new install has a switch file"
start_tunnel
within 20 vpn_up || fail "a new install's tunnel did not come up: $VPN_READ"
[ "$(state_of profile-value)" = "unasked on true" ] || fail "a new install does not read the switch as on: $(state_of profile-value)"
[ "$(state_of profile-log)" = "stored 0 holds 0" ] || fail "a new install's log keeps a retention: $(state_of profile-log)"
within 10 has_id lock-set-code || fail "a new install's network screen opened without asking for a code first"
[ "$(state_of profile-lock | cut -d' ' -f6)" = set_code ] || fail "a new install's gate is not a code first: $(state_of profile-lock)"
# The audit's process reads the switch as on too: its journal, review and scan stay in memory.
start_audit "$PKG" || fail "a new install's audit did not open"
sleep 5
for gone in files/journal.txt shared_prefs/sensor_review.xml no_backup/tracker-scan.tsv databases/log.db; do
    has_file "$PKG" "$gone" && fail "a new install wrote $gone, which the profile keeps in memory alone"
done
ok "a new install reads the switch as on: the log keeps nothing, the audit writes nothing it holds, a code comes first"
# An app chained with no tool found in this process: held, never direct, until the service finds the tool by itself.
adb shell am force-stop "$PKG"
printf '%s\n' "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>" "<map>" "<boolean name='on' value='true' />" \
    "<boolean name='all_apps' value='false' />" "<set name='apps'>" "<string>$A</string>" "</set>" "</map>" >"$CHAIN_XML"
put_whole "$PKG" shared_prefs/chain.xml "$CHAIN_XML"
start_tunnel
within 20 vpn_up || fail "the tunnel with a chain did not come up: $VPN_READ"
[ "$(state_of profile-tool)" = "none chain true" ] || fail "a chain with no tool found is not held: $(state_of profile-tool)"
adb shell am start-foreground-service -n "$TOOL/.ToolService" --ei port "$TOOL_PORT" --es user datapavan --es password lab >/dev/null
within 60 tool_in_memory || fail "the service did not find the tool by itself while the chosen apps were held: $(state_of profile-tool)"
# The chain as the file sealed under key A holds it (W9, part 3b): chain.xml above was an earlier build's, read into it.
grep -qE '^settings-disk chain (tool|host|port) ' <<<"$(dump settings-state | sed 's/^ *//')" &&
    fail "the tool found under the unanswered switch was written to the disk"
adb shell am force-stop "$TOOL"
ok "an app chained with no tool found is held, and the service finds the tool by itself and keeps it in memory alone"
# Ordinary use from here on, as a user who answered "No" has it, from a clean start. Cleared only once the network
# screen has closed (adb-ui.sh's clear_data): on CI run 50500354366 (Android 14) a clear while it was still closing had
# Android kill, a second later, the network process started for step 1.
clear_data "$PKG" || fail "the data of $PKG was not cleared"
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG again"
[ "$SDK" -lt 37 ] || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK

echo "== 1. ordinary use keeps everything"
switch_file "$PKG" off
# The clean start took onboarding's file too: run to its end again (adb-ui.sh's setup_done), as before step 0.
setup_done "$PKG"
seed_audit "$PKG"
start_tunnel
within 20 vpn_up || fail "the network part's tunnel did not come up: $VPN_READ"
[ "$(dump profile-seed "$A" | grep -c '^ *profile-seeded')" = 1 ] || fail "the lab did not seed the network part's stores"
# Preferences written with apply reach the disk a moment after.
sleep 3
seeded=$(files_of "$PKG")
for path in files/journal.txt shared_prefs/sensor_review.xml no_backup/tracker-scan.tsv databases/log.db \
    shared_prefs/log.xml no_backup/network-settings shared_prefs/now_screen.xml no_backup/tunnels no_backup/profile; do
    grep -qx "$path" <<<"$seeded" || fail "the seed left no $path"
done
# The six small settings are sections of the file sealed under key A (W9, part 3b), none a plain file.
sealed=$(dump settings-state | sed 's/^ *//')
for section in chain logged_proxies left_out blocking network_proxy network-dns; do
    grep -q "^settings-disk $section " <<<"$sealed" || fail "the seed left nothing of $section in the sealed file"
    grep -qx "shared_prefs/$section.xml" <<<"$seeded" && fail "the seed left $section in a plain file"
done
for key in network-chain network-log network-tunnels; do grep -qw "$key" <<<"$(state_of profile-keys)" || fail "the seed made no key $key"; done
seeded_keys=$(state_of profile-keys)
# The audit's process starts, reads the switch off, and keeps its journal; the network part keeps retention 7.
start_audit "$PKG" || fail "the audit did not open"
adb shell am force-stop "$PKG"
start_tunnel
within 20 vpn_up || fail "the tunnel did not come up again: $VPN_READ"
# Every seeded file and key survives the restart (review K6), SQLite's and the stores' own files beside them aside,
# which come and go as the files are opened.
missing=$(comm -23 <(grep -v -- '-wal$\|-shm$\|-journal$\|\.new$\|\.bak$' <<<"$seeded" | sort) <(files_of "$PKG" | sort))
[ -z "$missing" ] || fail "with the switch off, a restart lost: $(echo $missing)"
[ "$(state_of profile-keys)" = "$seeded_keys" ] || fail "with the switch off, a restart changed the keys: $(state_of profile-keys)"
[ "$(state_of profile-log)" = "stored 7 holds 7" ] || fail "with the switch off, the log does not keep its retention: $(state_of profile-log)"
[ "$(state_of profile-tool)" = "disk chain true" ] || fail "with the switch off, the tool is not kept: $(state_of profile-tool)"
adb shell input keyevent KEYCODE_HOME
sleep 1
in_recents "$PKG" || fail "with the switch off, Advanced's card left Recents"
ok "with the switch off, every seeded file and key survives a restart, the log keeps 7 days and the card stays in Recents"

echo "== 2. the switch turned on by taps, with a code set in the same flow"
adb shell locksettings set-pin "$PIN" >/dev/null
PIN_SET=1
adb shell am start -n "$PKG/org.visadahyu.datapavan.MainActivity" --es screen_for_tests settings >/dev/null
within 60 tap_text "Keep nothing on this phone" || fail "the audit's settings show no row for the switch"
within 15 tap_id profile-switch || fail "the profile's screen shows no switch"
within 10 tap_text "Turn on and delete" || fail "turning the switch on asked for no confirmation"
within 10 has_id lock-set-code || fail "turning the switch on asked for no code"
tap_id lock-set-code
adb shell input text "$CODE"
tap_id lock-set-again
adb shell input text "$CODE"
adb shell input keyevent KEYCODE_ESCAPE >/dev/null 2>&1 || true
tap_id lock-set-save || fail "no button to set the code"
within 20 sh -c "[ \"\$(adb shell run-as $PKG cat no_backup/profile </dev/null | tr -d '\r')\" = on ]" || fail "the switch did not turn on"
sleep 3
after=$(files_of "$PKG")
for gone in files/journal.txt shared_prefs/sensor_review.xml no_backup/tracker-scan.tsv databases/log.db; do
    grep -qx "$gone" <<<"$after" && fail "turning the switch on left $gone"
done
for kept in no_backup/network-settings shared_prefs/now_screen.xml no_backup/tunnels no_backup/profile no_backup/lock; do
    grep -qx "$kept" <<<"$after" || fail "turning the switch on deleted $kept, which the profile keeps"
done
# The sealed file's sections as it holds them (W9, part 3b): the profile keeps the apps left out, blocking, the proxy
# choices and the names' setting, and of the chain all but the tool.
sealed=$(dump settings-state | sed 's/^ *//')
for section in left_out blocking network_proxy network-dns; do
    grep -q "^settings-disk $section " <<<"$sealed" || fail "turning the switch on deleted $section, which the profile keeps"
done
chain=$(sed -n 's/^settings-disk chain //p' <<<"$sealed")
grep -qE '^(tool|host|port) ' <<<"$chain" && fail "the chain still keeps the tool, its host or its port"
grep -q "$A" <<<"$chain" || fail "the chain lost its chosen apps, which the profile keeps"
grep -q "^settings-disk logged_proxies .*$A" <<<"$sealed" && fail "the apps' proxies chosen are still on the disk"
grep -qw network-log <<<"$(state_of profile-keys)" && fail "turning the switch on left the log's key pair"
grep -qw network-lock <<<"$(state_of profile-keys)" || fail "the lock made no key of its own"
[ "$(state_of profile-log)" = "stored 0 holds 0" ] || fail "the log keeps a retention under the profile: $(state_of profile-log)"
ok "turning the switch on deleted the journal, the review, the scan, the log and its key, and the tool; it kept the rest"

echo "== 3. the lock, Recents and the keyboard under the profile"
adb shell input keyevent KEYCODE_HOME
sleep 2
in_recents "$PKG" && fail "under the profile, Advanced's card stays in Recents once left"
[ "$(state_of profile-lock | cut -d' ' -f4)" = false ] || fail "Home under the profile did not lock: $(state_of profile-lock)"
open_network
within 10 locked_screen || fail "the network screen opened without the code"
# The keyboard is asked not to learn from the code's field.
tap_id lock-code || fail "no code field"
sleep 1
no_learning "$(adb shell dumpsys input_method | tr -d '\r\000')" ||
    fail "the field under the profile does not ask the keyboard not to learn (IME_FLAG_NO_PERSONALIZED_LEARNING)"
adb shell input keyevent KEYCODE_ESCAPE >/dev/null 2>&1 || true
ok "the keyboard is asked not to learn from the field"
for try in 1 2 3 4 5; do
    type_code lock-code lock-open 000000
    sleep 2
done
dump_screen
adb shell cat "$DUMP" | grep_whole -q "Try again in [0-9]* seconds" || fail "five wrong codes asked for no wait"
type_code lock-code lock-open "$CODE"
sleep 2
locked_screen || fail "the right code opened during the wait"
sleep 30
unlock
ok "five wrong codes, then a wait of 30 s, then the right code opens"
# The flag on a field of the network part's own settings too (W9, part 3; part 1's brief named the DNS field): the custom
# resolver's address, a URI field (inputType 0x11), opened, typed in nothing and left as it was.
scroll_high "Your own resolver" || fail "the network screen shows no custom resolver"
tap_text "Your own resolver" || fail "the custom resolver could not be chosen"
within 10 scroll_high -id dns-custom-at || fail "no custom resolver's address field"
tap_id dns-custom-at || fail "the custom resolver's address field could not be tapped"
sleep 1
no_learning "$(adb shell dumpsys input_method | tr -d '\r\000')" '0x[0-9a-f]*11' ||
    fail "the custom resolver's field under the profile does not ask the keyboard not to learn (IME_FLAG_NO_PERSONALIZED_LEARNING)"
adb shell input keyevent KEYCODE_ESCAPE >/dev/null 2>&1 || true
ok "the keyboard is asked not to learn from the custom resolver's field"
adb shell input keyevent KEYCODE_SLEEP
sleep 2
phone_unlock
[ "$(state_of profile-lock | cut -d' ' -f4)" = false ] || fail "the screen's turning off did not lock"
# The network screen opens once Android has handed the app's processes the screen's broadcasts it may hold for them from
# Android 14 on, until a screen of the app starts (docs/ci-flakes.md, 2026-12-12); step 3b opens one while one is held.
# On Android 14 ten dumps over some 20 s were needed (dp-api34, 2026-12-15), so the wait is 40 s.
within 40 screen_broadcasts_landed ||
    fail "Android still held the screen's broadcasts for Advanced 40 s after the screen came on: $(held_screen_broadcasts "$PKG" | tr '\n' ' ')"
open_network
within 10 locked_screen || fail "after the screen turned off and on, the network screen opened without the code"
unlock
ok "the screen off and on locks Advanced; Home under the profile locks it at once and takes its card from Recents"

echo "== 3a. the page \"If Datapavan is wrong\" under the profile"
# ADR 0039, gate 7, and decision 3's row. The clipboard is read first, from the home screen: the tool's window over Advanced's own takes it off the
# screen for long enough to lock it on some runs and not on others (0.7 s on Android 10, docs/ci-flakes.md, 2026-12-28), and Home locks it at once.
adb shell input keyevent KEYCODE_HOME
sleep 2
clip_before=$(clip_now)
[ -n "$clip_before" ] || fail "the test tool could not read the clipboard before the page was opened"
open_network
unlock
adb shell am start -n "$PKG/$NETWORK_SCREEN" --activity-clear-top --ez now true >/dev/null </dev/null
within 20 has_id now || fail "\"Now\" did not open under the profile"
files_before=$(files_of "$PKG")
hash_before=$(hash_of "$PKG")
# On the page: the words of care, the address, the line of versions with nothing else in it, and a window no screenshot shows. Android lists the
# window in front first.
wrong_page_reads() {
    local versions
    screen_has "If someone may be watching this phone or your mail, do not write from here." || { echo "wrong_page_reads: no words of care" >&2; return 1; }
    scroll_to_id say-wrong-versions || { echo "wrong_page_reads: no line of versions" >&2; return 1; }
    versions=$(adb shell cat "$DUMP" </dev/null | grep -o '<node [^>]*resource-id="say-wrong-versions"[^>]*>' | sed -n 's/.* text="\([^"]*\)".*/\1/p')
    grep -qxE 'Datapavan Advanced [0-9.]+ \([0-9]+\), list [0-9]+, Android [0-9A-Za-z.]+' <<<"$versions" || { echo "wrong_page_reads: the line of versions is '$versions'" >&2; return 1; }
    window_secure "$PKG" || { echo "wrong_page_reads: its window is not protected" >&2; return 1; }
    scroll_to "Write to" && screen_has_holding "security@datapavan.org" || { echo "wrong_page_reads: no address" >&2; return 1; }
    scroll_to_top
}
say_wrong_and_back wrong_page_reads || fail "under the profile, the line in \"Now\" does not lead to its page and back"
[ "$(files_of "$PKG")" = "$files_before" ] || fail "the page left or took a file: $(diff <(echo "$files_before") <(files_of "$PKG") | grep '^[<>]' | tr '\n' ' ')"
[ "$(hash_of "$PKG")" = "$hash_before" ] || fail "the page changed a file"
# Left by Home from the page itself. Under the profile "Now" fills anew as it comes back, and moves the line.
at_rest say-wrong
tap_whole_id say-wrong || fail "the line could not be tapped again"
within 10 has_id say-wrong-page || fail "the line did not open its page again"
adb shell input keyevent KEYCODE_HOME
sleep 2
in_recents "$PKG" && fail "under the profile, Home on the page left Advanced's card in Recents"
[ "$(state_of profile-lock | cut -d' ' -f4)" = false ] || fail "Home on the page did not lock: $(state_of profile-lock)"
clip_after=$(clip_now)
[ "$clip_after" = "$clip_before" ] || fail "the page changed the clipboard: $clip_before before, $clip_after after"
open_network
unlock
ok "the page \"If Datapavan is wrong\" opens under the profile behind the lock, and leaves no file, no copy and no card in Recents"

echo "== 3b. a screen-off Android held for the audit's frozen process until a screen of the app opened"
# BH1 (DESIGN §13.3; docs/ci-flakes.md, 2026-12-12). From Android 14 on, Android holds the screen's broadcasts for a cached
# process until it is active again (its power manager's notifier sends them with DEFERRAL_POLICY_UNTIL_ACTIVE). Held here
# as CI's emulator held it: the audit's process in the background and frozen by Android's own freezer, the screen off,
# then on and unlocked with no dump of a service, which would lift the freezer; then the network screen opened, whose
# start hands the audit's process its screen-off. That screen-off clears the audit's memory and ends no screen opened
# since: the network screen stays, behind the code the lock asks for again.
if [ "$SDK" -lt 34 ]; then
    echo "NOT RUN on Android $SDK: Android holds no broadcast for a frozen process before Android 14"
else
    # The audit's process runs with no screen of the app left, as in the back to the audit below: from Home, which under
    # the profile closes the lock and ends every task, the audit in a task of its own (its process started again where
    # Android had ended it, as on dp-api37-16k), the network screen over it opened with the code, and Home again.
    adb shell input keyevent KEYCODE_HOME
    sleep 2
    adb shell am start -n "$PKG/org.visadahyu.datapavan.MainActivity" >/dev/null
    within 30 has_id nav-summary || fail "the audit did not open"
    audit=$(adb shell pidof "$PKG" </dev/null | tr -d '\r' || true)
    [ -n "$audit" ] || fail "the audit's process does not run with its screen open"
    adb shell am start -n "$PKG/$NETWORK_SCREEN" >/dev/null
    unlock
    adb shell input keyevent KEYCODE_HOME
    sleep 2
    hold_audit_screen_off "$audit"
    open_network
    within 20 screen_off_landed "$audit" || fail "Android still held the audit's screen-off 20 s after the network screen opened"
    sleep 2
    locked_screen || fail "a screen-off Android held for the audit's process ended the network screen opened after the screen came on again"
    audit_screen_off_was "late=true front=true ended=0 trimmed=0 kept=1" ||
        fail "the audit's process did not clear its memory and keep the network screen's task at the held screen-off: '$(tag_log DatapavanScreenOff | grep '^audit ' | tail -1)'"
    unlock
    no_frozen_sync_kill_since "$run_mark" || fail "a process of the app was ended for a synchronous call while frozen, or Android's events could not be read to rule it out (above)"
    ok "a screen-off Android held for the audit's frozen process cleared its memory and left the network screen opened since"
fi

echo "== 3c. the same hold with the audit's task of before left: handed over with nothing of the app in front, then as the network screen starts"
# BH1's review, 2 and 3: a screen-off handed over late still ends the tasks of before, and never a screen opened since,
# also where Android puts that screen on a task of before. The audit is left by Home alone, which under the profile ends
# no task of its own, and the network process is ended, so that no screen-off reaches it on time to end every task, as
# the running tunnel's does in 3b. Settings' task is made before the audit's and only brought back after it, so that the
# audit is no longer Android's previous app, which Android does not freeze, while no task is added: under the profile the
# app's tasks are out of Recents, and Android removes such a task once it is hidden and another task is added (seen on
# dp-api35-ci, 2026-12-13: "removeChild" with no kill or finish of the audit). Then the held screen-off is handed over:
#   dump:   by a dump of the audit's own service, with nothing of the app in front: the audit's late path itself ends its
#           task of before (front=false ended=1);
#   own:    as the network screen starts in a task of its own (FLAG_ACTIVITY_NEW_TASK with FLAG_ACTIVITY_MULTIPLE_TASK):
#           the new task makes Android remove the audit's hidden task first, or the late path ends it, and the network
#           screen stays (front=true kept=1);
#   joined: as the network screen starts with a plain start, which Android puts on the audit's task of before, as a tap
#           on the tile or the unlock notice does: only the audit's screen ends there, and the network screen stays in that
#           task (front=true trimmed=1).
if [ "$SDK" -lt 34 ]; then
    echo "NOT RUN on Android $SDK: Android holds no broadcast for a frozen process before Android 14"
else
    for how in dump own joined; do
        step_mark=$(log_mark)
        adb shell am force-stop "$PKG"
        adb shell am start -a android.settings.SETTINGS >/dev/null
        sleep 2
        adb shell am start -n "$PKG/org.visadahyu.datapavan.MainActivity" >/dev/null
        within 30 has_id nav-summary || fail "the audit did not open ($how)"
        audit=$(adb shell pidof "$PKG" </dev/null | tr -d '\r' || true)
        task=$(task_of_screen org.visadahyu.datapavan.MainActivity)
        [ -n "$audit" ] && [ -n "$task" ] || fail "the audit's process or task is not listed ($how): '$audit' '$task'"
        adb shell input keyevent KEYCODE_HOME
        sleep 2
        adb shell am start -a android.settings.SETTINGS >/dev/null
        sleep 2
        adb shell input keyevent KEYCODE_HOME
        sleep 2
        within 90 frozen "$audit" || fail "Android's freezer did not freeze the audit's process ($audit) within 90 s of Home ($how)"
        # The audit's scan may have started the network process (Profile.ACTION_SCAN); ended once the audit is frozen.
        network=$(adb shell pidof "$PKG:network" </dev/null | tr -d '\r' || true)
        if [ -n "$network" ]; then
            kill_app_process "$PKG" "$network" || fail "the network process ($network) could not be ended ($how)"
            within 10 sh -c "[ -z \"\$(adb shell pidof $PKG:network </dev/null | tr -d '\r')\" ]" || fail "the network process outlived its end ($how)"
        fi
        task_listed "$task" || fail "the audit's task $task is gone before the screen-off ($how; listed: $(app_screens); since the step: $(app_endings "$step_mark"))"
        hold_audit_screen_off "$audit"
        case $how in
            dump)
                within 40 audit_dump_landed "$audit" ||
                    fail "Android still held the audit's screen-off 40 s after dumps of its service, made each second ($how)"
                expected="late=true front=false ended=1 trimmed=0 kept=0"
                ;;
            own)
                adb shell am start -n "$PKG/$NETWORK_SCREEN" -f 0x18000000 >/dev/null
                expected="late=true front=true ended=[01] trimmed=0 kept=1"
                ;;
            joined)
                adb shell am start -n "$PKG/$NETWORK_SCREEN" >/dev/null
                expected="late=true front=true ended=0 trimmed=1 kept=0"
                ;;
        esac
        within 20 screen_off_landed "$audit" || fail "Android still held the audit's screen-off 20 s after it was to be handed over ($how)"
        sleep 2
        audit_screen_off_was "$expected" ||
            fail "the audit's held screen-off did not read '$expected' ($how): '$(tag_log DatapavanScreenOff | grep '^audit ' | tail -1)'"
        ! task_listed "$task" || [ "$how" = joined ] || fail "the audit's task of before ($task) outlived the held screen-off ($how)"
        case $how in
            own)
                locked_screen || fail "a screen-off Android held for the audit's process ended the network screen opened in a task of its own"
                ;;
            joined)
                locked_screen || fail "a screen-off Android held for the audit's process ended the network screen Android put on its task of before"
                screen_in_task "$NETWORK_SCREEN" "$task" || fail "the network screen is not in the audit's task of before ($task)"
                ! screen_in_task org.visadahyu.datapavan.MainActivity "$task" || fail "the audit's screen of before outlived the held screen-off in task $task"
                ;;
        esac
    done
    # The tunnel again, behind the code, as the steps after want it.
    adb shell am force-stop "$PKG"
    start_tunnel
    within 20 vpn_up || fail "the tunnel did not come up again after step 3c: $VPN_READ"
    unlock
    ok "a held screen-off ended the audit's task of before, by its own late path with nothing in front, and kept the network screen opened since, in a task of its own and on the audit's"
fi
# Back to the audit (review N3): from Home, which under the profile ends every task, the audit, then the network screen
# opened over it in its task, then Back. The lock closes, and only the network part's screens end: the audit the user
# went back to stays open. No force-stop, so that the tunnel keeps running for the dump and step 4; and adb's own starts
# with a new task each, as Android reuses a task whose first screen the start names.
adb shell input keyevent KEYCODE_HOME
sleep 2
adb shell am start -n "$PKG/org.visadahyu.datapavan.MainActivity" >/dev/null
within 30 has_id nav-summary || fail "the audit did not open"
adb shell am start -n "$PKG/$NETWORK_SCREEN" >/dev/null
unlock
adb shell input keyevent KEYCODE_BACK
sleep 3
has_id nav-summary || fail "under the profile, going back to the audit from the network screen closed the app"
[ "$(state_of profile-lock | cut -d' ' -f4)" = false ] || fail "going back to the audit under the profile did not lock"
ok "going back to the audit under the profile locks the network part and leaves the audit open"

echo "== 4. PanicKit"
# Over an open network screen too, with a code set, a CONNECT asks for the code first (W9, part 3, part 1's loose end 4
# (b)): connecting gives another app the power to delete. Left with Back, which connects nothing.
open_network
unlock
fixture "$A" connect result "$PKG"
within 10 locked_screen || fail "a connection over the open network screen did not ask for the code"
# Back until the connection's screen has gone: on Android 13 the first one was taken by the code's field or its keyboard. A screen left in its task came back with the
# next connection in place of a new one, and its answer belonged to none (Android 13, 1 January 2027).
connection_left() {
    grep -E 'ResumedActivity' <<<"$(adb shell dumpsys activity activities </dev/null | tr -d '\r')" | grep_whole 'PanicConnectActivity' || return 0
    adb shell input keyevent KEYCODE_BACK </dev/null
    return 1
}
within 10 connection_left || fail "Back does not leave the connection's screen"
sleep 1
[ "$(state_of profile-panic)" != "$A" ] || fail "a connection left at its lock screen connected $A"
ok "a connection over the open network screen asks for the code first"
# Left first: under the profile Home locks at once, so the connection must ask for the code.
adb shell input keyevent KEYCODE_HOME
sleep 2
fixture "$A" connect result "$PKG"
within 10 locked_screen || fail "the connection's screen is not behind the lock"
unlock
within 10 tap_id panic-connect-yes || fail "no connection's screen for $A"
[ "$(answer_of connect "$A")" = ok ] || fail "the connection did not answer yes: $(answer_of connect "$A")"
[ "$(state_of profile-panic)" = "$A" ] || fail "the pin is not $A: $(state_of profile-panic)"
# Datapavan's own CONNECT to the trigger app, as the library's setTriggerPackageName sends it, reached .a.
connect_sent() { grep -q "connected $PKG" <<<"$(fixture_log)"; }
within 10 connect_sent || fail "Datapavan did not send $A its own CONNECT"
sleep 2
fixture "$B" connect result "$PKG"
[ "$(answer_of connect "$B")" = canceled ] || fail "a second app's CONNECT was not refused while $A is connected"
[ "$(state_of profile-panic)" = "$A" ] || fail "a second app's CONNECT replaced the pin"
ok "$A connected by its CONNECT and the user's tap behind the lock; $B's CONNECT refused"
# $1 says what is sent, $2 the responder's debug line that must answer it with LOCK, the rest sends it (review K4: the
# lock alone is met by the fixture's screen coming to the front, which a responder that does nothing passes too). The
# responder's lines since the fixture's clear_log alone (adb-ui.sh's tag_log), as for its wipes below.
panic_log() { tag_log DatapavanPanic; }
answered_lock() { grep -qF "$1 answer=LOCK" <<<"$(panic_log)"; }
answered_wipe() { grep -qF "TRIGGER caller=$1 pinned=true forwarded=false answer=WIPE" <<<"$(panic_log)"; }
only_locks() {
    local what=$1 read=$2 before
    open_network
    locked_screen && unlock
    before=$(hash_of "$PKG")
    shift 2
    "$@"
    within 10 answered_lock "$read" ||
        fail "the responder did not answer $what by the lock: $(panic_log | tail -2)"
    sleep 3
    [ "$(state_of profile-lock | cut -d' ' -f4)" = false ] || fail "$what did not lock Advanced"
    [ "$(hash_of "$PKG")" = "$before" ] || fail "$what changed a file"
    [ "$(state_of profile-value)" = "on on true" ] || fail "$what changed the switch"
    ok "$what only locks, and changes no file"
}
only_locks "a stranger's trigger" "TRIGGER caller=$B pinned=false forwarded=false" fixture "$B" trigger result "$PKG"
only_locks "the connected app's plain startActivity" "TRIGGER caller=- pinned=false forwarded=false" fixture "$A" trigger plain "$PKG"
only_locks "the connected app's trigger relayed with FLAG_ACTIVITY_FORWARD_RESULT" "TRIGGER caller=$A pinned=true forwarded=true" \
    fixture "$A" trigger relay "$PKG"
# The flag survived to the responder, which read the connected app as the sender and refused it for the flag.
grep -q "TRIGGER caller=$A pinned=true forwarded=true answer=LOCK" <<<"$(panic_log)" ||
    fail "the responder did not see FLAG_ACTIVITY_FORWARD_RESULT on the relayed trigger: $(panic_log | tail -3)"
ok "FLAG_ACTIVITY_FORWARD_RESULT survives to the responder, which names the connected app as the sender and refuses it"
adb uninstall "$A" >/dev/null
adb install "$ROOT/build/panic-fixture/panic-fixture-a-impostor.apk" >/dev/null
only_locks "the impostor's trigger (the pinned package, another key)" "TRIGGER caller=$A pinned=false forwarded=false" \
    fixture "$A" trigger result "$PKG"
adb uninstall "$A" >/dev/null
adb install "$ROOT/build/panic-fixture/panic-fixture-a.apk" >/dev/null
# A value copied from a field of Datapavan before the wipe (W9 part 1's review C3): on the clipboard, marked sensitive
# under the profile, until the wipe below clears it.
open_network
locked_screen && unlock
copy_from_field clipcheck
copied=$(clip_now)
[ "$copied" = "sensitive=true text=clipcheck" ] ||
    fail "a value copied from the network screen under the profile is not on the clipboard marked sensitive: ${copied:-nothing read}"
ok "a value copied from a field of the network screen is on the clipboard, marked sensitive under the profile"
fixture "$A" trigger result "$PKG"
[ "$(answer_of trigger "$A")" = ok ] || fail "the connected app's trigger got no answer: $(answer_of trigger "$A")"
within 20 answered_wipe "$A" || fail "the connected app's trigger was not answered by the wipe"
sleep 2
within 30 sh -c "! adb shell run-as $PKG ls no_backup </dev/null | tr -d '\r' | grep -q '^wipe-'" || fail "the wipe's markers stayed"
sleep 3
# Onboarding's lock file (W9, part 2) is made again, empty, by any read of onboarding's file after the wipe (the summary
# while the tunnel runs, the debug dump: LockedFile makes its lock at a read); onboarding's file itself goes and stays
# gone, since the profile check never runs onboarding again.
left=$(files_of "$PKG" | grep -v '^\(no_backup/lab\|files/dnslab\|files/attestation-lab\|files/tunnel-key-probe\)\(/.*\)\?$' |
    grep -v '^shared_prefs/log-model\.xml$\|^databases/log-model\.db\(-.*\)\?$\|^files/profileInstalled$\|^no_backup/setup\.lock$' || true)
grep -qx 'no_backup/setup' <<<"$left" && fail "the connected app's wipe left onboarding's file"
expected=$(printf '%s\n' no_backup/lock no_backup/panic no_backup/panic.lock no_backup/profile no_backup/profile.lock | sort)
extra=$(comm -23 <(grep -v '^no_backup/datapack\(/.*\)\?$\|^shared_prefs/settings\.xml$' <<<"$left" | sort) <(echo "$expected"))
[ -z "$extra" ] || fail "the connected app's wipe left: $(echo $extra)"
[ "$(state_of profile-value)" = "on on true" ] || fail "the wipe changed the switch"
[ "$(state_of profile-panic)" = "$A" ] || fail "the wipe took the pin, which the maintainer's word of 2026-11-29 keeps"
[ "$(state_of profile-lock | cut -d' ' -f2)" = true ] || fail "the wipe took the code, which the maintainer's word of 2026-11-29 keeps"
keys=$(state_of profile-keys)
[ "$keys" = network-lock ] || fail "the wipe left keys beside the lock's: $keys"
[ "$(state_of profile-frozen)" = true ] || fail "the running tunnel's chain was not frozen at the wipe"
vpn_still_up "$PKG" || fail "the tunnel stopped at the wipe: $VPN_READ"
ok "$A's trigger wiped everything but the kept list; the switch, the code and the pin stayed; the tunnel's chain is frozen"
cleared=$(clip_now)
[ "$cleared" = none ] || fail "the wipe left the value copied before it on the clipboard: ${cleared:-nothing read}"
ok "the wipe cleared the clipboard of the value copied from Datapavan before it"
# M2 (W9, the threat model's fixes; its audit's J7): while the wipe's frozen copy runs the tunnel, "Forgot the code" and a
# new code open nothing of it: every network screen, "Now" included, shows only that the VPN keeps its earlier settings
# in memory until it stops, and the stop; no chain, no password, no app. The forgotten-code wipe deletes the lock, and the
# gate asks for a new code first (decision 7).
open_network
within 10 locked_screen || fail "after the wipe, the network screen showed before Advanced's code"
tap_id lock-forgot || fail "no \"Forgot the code\" on the lock screen"
# The confirmation is a dialog, a window of its own, whose test tags are not resource ids: its button by its words.
within 10 tap_text "Delete and open" || fail "\"Forgot the code\" asked for no confirmation"
# The forgotten-code wipe ends every task of the app, as the button's does: the network screen is opened again, and the
# gate asks for a new code first.
sleep 3
open_network
within 30 has_id lock-set-code || fail "after \"Forgot the code\", no new code was asked for"
[ "$(state_of profile-frozen)" = true ] || fail "the forgotten-code wipe ended the frozen copy while the tunnel runs"
# At least six digits, as the gate asks.
NEW_CODE=246802
tap_id lock-set-code
adb shell input text "$NEW_CODE"
tap_id lock-set-again
adb shell input text "$NEW_CODE"
adb shell input keyevent KEYCODE_ESCAPE >/dev/null 2>&1 || true
tap_id lock-set-save || fail "no button to set the new code"
within 20 has_id frozen || fail "with the frozen copy running, the network screen showed more than its line and its stop"
for shown in "Password" "Apps and the VPN" "through your tool" "$A"; do
    screen_has "$shown" && fail "with the frozen copy running, the network screen shows \"$shown\""
done
adb shell am start -n "$PKG/$NETWORK_SCREEN" --activity-clear-top --ez now true >/dev/null </dev/null
sleep 3
within 20 has_id frozen || fail "with the frozen copy running, \"Now\" showed more than the frozen line"
for shown in "through your tool" "$A"; do
    screen_has "$shown" && fail "with the frozen copy running, \"Now\" shows \"$shown\""
done
vpn_still_up "$PKG" || fail "the frozen copy's tunnel stopped before its stop: $VPN_READ"
tap_id frozen-stop || fail "the frozen screen has no stop"
vpn_off() { vpn_is_down "$PKG"; }
within 20 vpn_off || fail "the frozen screen's stop did not stop the tunnel: $VPN_READ"
CODE=$NEW_CODE
ok "after \"Forgot the code\" and a new code, every network screen and \"Now\" show only the frozen line and its stop, which stops the tunnel"
# The wipe took onboarding's file (ADR 0047 decision 7; W9, part 2): the network screen opens onboarding again, from its
# first step, behind the new code.
open_network
within 10 locked_screen && type_code lock-code lock-open "$CODE"
within 20 has_id setup-what || fail "after the wipe, the network screen did not open onboarding's first step"
ok "after the wipe and the tunnel's stop, onboarding runs again from its first step, behind the new code"

echo "== 5. the network process killed between the markers"
adb shell am force-stop "$PKG"
# Onboarding run to its end again after the wipe, as its user would, for the steps from here on.
setup_done "$PKG"
for marker in wipe-sweep wipe-app wipe-network; do
    adb shell run-as "$PKG" sh -c "'printf full > /data/data/$PKG/no_backup/$marker'" </dev/null
done
put_file "$PKG" shared_prefs/a_store_added_later.xml "<map/>"
start_tunnel
within 30 sh -c "! adb shell run-as $PKG ls no_backup shared_prefs </dev/null | tr -d '\r' | grep -q '^wipe-\|a_store_added_later'" ||
    fail "the wipe cut short was not finished at the next start"
# The wipe finished every task of the app as it ran. The code stayed through it: the screen asks for it, and once
# open, the tunnel starts as the screen was asked.
sleep 2
adb shell am start -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null </dev/null
unlock
within 20 vpn_up || fail "the tunnel did not come up after the code: $VPN_READ"
ok "a wipe cut between its markers is finished at the next start, a store added later with it"

echo "== 6. the phone's screen lock removed"
# What happens to the lock's key with the phone's PIN depends on Android, and the step reads the Keystore's aliases right
# after the removal to tell the cases apart (BH1, unit 3). Android 15 and later keep a setUnlockedDeviceRequired key
# usable with no screen lock: the code still checks. Android 12 to 14 delete it: their Keystore deletes every key it
# encrypts with the user's screen-lock-bound super key when the screen lock is removed, such keys among them (AOSP
# keystore2's super_key.rs, a user's state reset with no password), and Android 15 changed that. Seen on dp-api31 and
# dp-api34 (2026-12-13, at 880a9905 too, so before BH1; 2026-12-15: the alias gone from the Keystore's list right after
# the removal). The app then shows the lost key's screen at once, as it is built to: "The code can no longer be checked"
# and the forgotten-code route, no code field. That is a known failure of Android's, printed as such and never as an ok:
# the user who removes the screen lock on those versions loses the code's key. Anywhere else a key gone with the screen
# lock fails the step. The code that checks is the only ok: "The code can no longer be checked" is the known failure
# where the key was found gone on API levels 31 to 34, read again then since a deletion may come after the first read,
# and a failure anywhere else, on Android 15 and 17 above all, where the key stays usable (BH1 unit 3's review, major 3).
adb shell locksettings clear --old "$PIN" >/dev/null
PIN_SET=""
sleep 2
keys_after=$(state_of profile-keys)
# Left, which under the profile locks at once.
adb shell input keyevent KEYCODE_HOME
sleep 2
open_network
# Android 12 to 14's deletion of the lock's key, with the app's designed answer to it: the lost key's screen at once, no
# code field, the forgotten-code route; then the known failure's line with the aliases read ($1, $2: when they were read).
key_deleted_known() {
    within 10 lost_key_screen ||
        fail "with the lock's key deleted with the screen lock, the network screen did not say that the code can no longer be checked"
    has_id lock-code && fail "with the lock's key deleted with the screen lock, the network screen still asks for the code"
    has_id lock-forgot || fail "with the lock's key deleted with the screen lock, the network screen offers no forgotten-code route"
    echo "KNOWN FAILURE (Android's, API level $SDK): removing the screen lock deleted the lock's key (the Keystore's aliases $2: ${1:-none}); the network screen says that the code can no longer be checked, and offers only the forgotten-code route"
}
if grep -qw network-lock <<<"$keys_after"; then
    within 10 locked_screen || fail "the lock screen did not show"
    type_code lock-code lock-open "$CODE"
    sleep 3
    dump_screen
    keys_now=$(state_of profile-keys)
    if gone_id lock-code && ! screen_has "The code can no longer be checked" && grep -qw network-lock <<<"$keys_now"; then
        ok "with the screen lock removed, the lock's key stayed and the code still checks (Android $SDK keeps it)"
    elif screen_has "The code can no longer be checked" && ! grep -qw network-lock <<<"$keys_now" && [ "$SDK" -ge 31 ] && [ "$SDK" -le 34 ]; then
        key_deleted_known "$keys_now" "read again once the code was tried, the first read 2 s after the removal still listing it"
    elif screen_has "The code can no longer be checked"; then
        fail "with the screen lock removed, the code can no longer be checked on API level $SDK (the Keystore's aliases 2 s after the removal: ${keys_after:-none}; once the code was tried: ${keys_now:-none}), which only Android 12 to 14's deletion of the key may cause"
    else
        fail "with the screen lock removed, the lock neither checked the code nor said that it cannot"
    fi
elif [ "$SDK" -ge 31 ] && [ "$SDK" -le 34 ]; then
    key_deleted_known "$keys_after" "right after"
else
    fail "with the screen lock removed, API level $SDK deleted the lock's key (the Keystore's aliases right after: ${keys_after:-none}), which only Android 12 to 14 are known to do"
fi

echo "== 7. Basic: the switch, Recents and the connected wipe"
adb install -r "$BASIC_APK" >/dev/null
clear_data "$BASIC" || fail "the data of $BASIC was not cleared"
seed_audit "$BASIC"
# Answered "No" by its file: Basic asks its own question first while it is unanswered (W9, part 3; step 8 checks it).
switch_file "$BASIC" off
adb shell am start -n "$BASIC/org.visadahyu.datapavan.MainActivity" --es screen_for_tests settings >/dev/null
# The section's title says the same words as the switch: the switch is tapped by its tag, once it is on the screen. The
# line found is the one below the switch, and a swipe's fling can leave that line at the list's top with the switch
# above it, off the screen or cut by the list's edge (CI run 46410284508): an absent switch is brought back by a slow
# drag down, and a cut one is tapped where the list shows it (shown_part, scripts/adb-ui.sh).
within 60 scroll_to "With this on, Datapavan keeps no record of what other apps did and no history of what you did." || fail "Basic's settings show no switch"
if ! has_id profile-switch; then
    size=$(adb shell wm size </dev/null | tr -d '\r' | sed -n 's/.*: \([0-9]*\)x\([0-9]*\)$/\1 \2/p' | tail -1)
    adb shell input swipe $((${size% *} / 2)) $((${size#* } / 3)) $((${size% *} / 2)) $((${size#* } / 2)) 1000 </dev/null
    sleep 1
fi
within 10 tap_id profile-switch || fail "Basic's switch is not on the screen"
within 10 tap_text "Turn on and delete" || fail "Basic's switch asked for no confirmation"
sleep 3
for gone in files/journal.txt shared_prefs/sensor_review.xml no_backup/tracker-scan.tsv; do has_file "$BASIC" "$gone" && fail "Basic's switch left $gone"; done
adb shell input keyevent KEYCODE_HOME
sleep 2
in_recents "$BASIC" && fail "under the profile, Basic's card stays in Recents once left"
fixture "$A" connect result "$BASIC"
within 10 tap_id panic-connect-yes || fail "no connection's screen in Basic"
[ "$(answer_of connect "$A")" = ok ] || fail "Basic's connection did not answer yes"
seed_audit "$BASIC"
fixture "$A" trigger result "$BASIC"
[ "$(answer_of trigger "$A")" = ok ] || fail "Basic's connected trigger got no answer: $(answer_of trigger "$A")"
within 20 answered_wipe "$A" || fail "Basic's connected trigger was not answered by the wipe"
sleep 2
within 30 sh -c "! adb shell run-as $BASIC ls no_backup </dev/null | tr -d '\r' | grep -q '^wipe-'" || fail "Basic's wipe's markers stayed"
sleep 3
# androidx.profileinstaller writes its own record again at the process's next start (Stores.patterns).
left=$(files_of "$BASIC" | grep -v '^files/attestation-lab$\|^files/profileInstalled$\|^no_backup/datapack\(/.*\)\?$\|^shared_prefs/settings\.xml$' || true)
extra=$(comm -23 <(sort <<<"$left") <(printf '%s\n' no_backup/panic no_backup/panic.lock no_backup/profile no_backup/profile.lock | sort))
[ -z "$extra" ] || fail "Basic's connected wipe left: $(echo $extra)"
ok "Basic: the switch deletes the journal, the review and the scan, takes the card from Recents, and .a's trigger wipes"

echo "== 8. Basic's own question, and the audit's saved state under the profile (W9, part 3)"
switch_of() { adb shell run-as "$1" cat no_backup/profile </dev/null 2>/dev/null | tr -d '\r'; }
switch_is() { [ "$(switch_of "$1")" = "$2" ]; }
# Opens Basic's audit; with a debug screen ($@) from a fresh start, since the audit reads one only as it is made: an
# intent to its running screen leaves it where it was.
open_basic() {
    [ $# -eq 0 ] || adb shell am force-stop "$BASIC"
    adb shell am start -n "$BASIC/org.visadahyu.datapavan.MainActivity" "$@" >/dev/null
}
# Whether Android holds a task of the package $1 at all, in Recents or not: its affinity is the package, "A=UID:PACKAGE"
# in a Task from Android 12 on, "A=PACKAGE" in a TaskRecord on Android 10 and 11.
task_of() { grep -qE "Recent #[0-9]+: Task(Record)?\{.* A=([0-9]+:)?$1[ }]" <<<"$(adb shell dumpsys activity recents </dev/null | tr -d '\r')"; }
# Chooses the answer $1 (yes, no, unsure) and goes on. Each row is found by its own tag: a text found by its start
# ("Your answer") is also the start of the line above the costs, at the top of the screen, which left the rows below it
# off the screen (the first Android 15 run of 2026-11-30).
answer() {
    within 30 has_id profile-question || fail "the question is not on the screen"
    choose_answer "$1" || fail "the question's answer $1 could not be chosen"
    tap_last_id profile-question-continue || fail "the question has no Continue"
}
# A fresh Basic asks first, in place of everything, and starts no audit: no APK is read while the question shows. The
# scan reads each app's APK in the isolated parser process (ADR 0045, decision 9) and writes its file only every 20 apps,
# so the check watches that process for 25 s, running or ended (W9 parts 3 and 3b's review, the claims review's minor
# 5), and, as its control, sees it run once "No" is answered.
parser_running() { [[ $(adb shell ps -A -o NAME </dev/null | tr -d '\r') == *"$BASIC:parser"* ]]; }
# The parser processes Android recorded as ended, by their pids: a list Android caps, so a new pid tells a new process
# where a count would not. Each record starts "ApplicationExitInfo #n:"; Android 12 and later print its pid= on one line
# with realUid=, Android 11 each field on a line of its own (2026-12-09, seen on dp-api30), so the pid is kept from
# wherever the record has it. Android 10 has no exit-info: there only parser_running sees the process. Read whole: under
# pipefail, a reader that stops early fails.
parsers_ended() {
    adb shell dumpsys activity exit-info "$BASIC" </dev/null | tr -d '\r' | awk '
        /ApplicationExitInfo #/ { pid = "" }
        { for (i = 1; i <= NF; i++) if ($i ~ /^pid=/) pid = substr($i, 5) }
        /process=[^ ]*:parser/ { print pid }' | sort -u
}
new_parser_ended() { [ -n "$(comm -13 <(echo "$ended_before") <(parsers_ended))" ]; }
clear_data "$BASIC" || fail "the data of $BASIC was not cleared"
ended_before=$(parsers_ended)
open_basic
within 30 screen_has "Could someone else look through this phone?" || fail "a fresh Basic does not ask its question first"
has_id nav-summary && fail "a fresh Basic shows its summary before the question is answered"
for _ in $(seq 1 25); do
    parser_running && fail "a fresh Basic read the apps' APKs before the question was answered"
    sleep 1
done
new_parser_ended && fail "a fresh Basic read the apps' APKs before the question was answered (a parser process ended)"
has_file "$BASIC" no_backup/tracker-scan.tsv && fail "a fresh Basic scanned the apps before the question was answered"
[ -z "$(switch_of "$BASIC")" ] || fail "the question wrote the switch before an answer: $(switch_of "$BASIC")"
answer no
within 10 switch_is "$BASIC" off || fail "No did not store off: $(switch_of "$BASIC")"
within 60 has_id nav-summary || fail "after No, Basic does not show its summary"
parser_ran() { parser_running || new_parser_ended; }
within 120 parser_ran || fail "after No, no parser process ran: the watch before the answer saw nothing it could have seen"
ok "a fresh Basic asks first and reads no APK for 25 s; No stores off, shows the summary, and the scan starts"
clear_data "$BASIC" || fail "the data of $BASIC was not cleared"
open_basic
answer unsure
within 10 switch_is "$BASIC" on || fail "I'm not sure did not store on: $(switch_of "$BASIC")"
within 10 screen_has "When you are not sure, Datapavan keeps nothing, the safer choice. You can turn it off below." ||
    fail "after I'm not sure, Basic does not say what it costs"
tap_last_id profile-unsure-continue || fail "the screen after I'm not sure has no Continue"
within 60 has_id nav-summary || fail "after I'm not sure, Basic does not show its summary"
ok "I'm not sure stores on, says what it costs, then shows the summary"
# A phone of 0.1.x: a journal, a review and a scan, the switch never answered. Yes first says what goes.
clear_data "$BASIC" || fail "the data of $BASIC was not cleared"
seed_audit "$BASIC"
open_basic
answer yes
within 10 screen_has "Turn on and delete" || fail "Yes on a phone that keeps a journal did not say what goes"
screen_has "Datapavan deletes now what it would not keep with this on" || fail "the confirmation does not name what goes"
# By its words, as at the switch in steps 2 and 7: a dialog is a window of its own, whose nodes carry no test tags.
tap_text "Turn on and delete" || fail "the confirmation has no button"
within 10 switch_is "$BASIC" on || fail "Yes did not store on: $(switch_of "$BASIC")"
sleep 3
for gone in files/journal.txt shared_prefs/sensor_review.xml no_backup/tracker-scan.tsv; do has_file "$BASIC" "$gone" && fail "Yes on a 0.1.x phone left $gone"; done
ok "on a phone that kept a journal, a review and a scan, Yes first names what goes, and leaves none of them"
# Under the profile an app's page opened in the audit goes at the screen-off with its task, and the next open runs the
# audit again on its summary (part 1's loose end 2).
open_basic --es screen_for_tests "app:$A"
within 90 screen_has_holding "$A" || fail "the audit did not open the page of $A"
screen_off_on
sleep 2
task_of "$BASIC" && fail "under the profile Basic's task outlived the screen-off"
open_basic
within 90 has_id nav-summary || fail "after the screen-off under the profile, Basic did not open on its summary"
ok "under the profile an app's page in Basic goes with its task at the screen-off, and the next open runs the audit again"
# Its process ended with its task kept, as Android ends a process in the background: the state Android restores is the
# last process's, and is dropped (the audit's major 4).
open_basic --es screen_for_tests "app:$A"
within 90 screen_has_holding "$A" || fail "the audit did not open the page of $A"
adb shell input keyevent KEYCODE_HOME
sleep 2
adb shell am kill "$BASIC"
sleep 2
[ -z "$(adb shell pidof "$BASIC" </dev/null | tr -d '\r')" ] || fail "Basic's process outlived am kill"
task_of "$BASIC" || fail "Basic's task did not outlive its process: the restore is not checked"
open_basic
within 90 has_id nav-summary || fail "Basic restored the page of $A from a process that had ended"
ok "under the profile, state Android restores after Basic's process ended is dropped: it opens on its summary"
# Advanced's audit, under the profile with a code: the same at the screen-off.
switch_file "$PKG" on
adb shell am force-stop "$PKG"
adb shell am start -n "$PKG/org.visadahyu.datapavan.MainActivity" --es screen_for_tests "app:$A" >/dev/null
within 90 screen_has_holding "$A" || fail "Advanced's audit did not open the page of $A"
screen_off_on
sleep 2
task_of "$PKG" && fail "under the profile Advanced's task outlived the screen-off"
ok "under the profile an app's page in Advanced's audit goes with its task at the screen-off"
# Android's VPN settings name Advanced once it was let set up its VPN, even while it is off: the words of
# profile_limit_found_advanced (W9, part 3, the audit's minor 3).
adb shell am force-stop "$PKG"
grep -q "ACTIVATE_VPN: allow" <<<"$(adb shell appops get "$PKG" ACTIVATE_VPN </dev/null | tr -d '\r')" || fail "Android holds no VPN consent for Advanced"
adb shell am start -a android.settings.VPN_SETTINGS >/dev/null
within 20 screen_has "Datapavan Advanced" || fail "Android's VPN settings do not name Datapavan Advanced while it is off"
adb shell input keyevent KEYCODE_HOME
ok "Android's VPN settings name Datapavan Advanced while it is off, once it was let set up its VPN"
no_crash_since "$run_mark" || fail "$(crash_said $? verify-profile.sh "$PKG")"
no_frozen_sync_kill_since "$run_mark" || fail "a process of the app was ended for a synchronous call while frozen, or Android's events could not be read to rule it out (above)"
no_crash_since "$run_mark" "$BASIC" || fail "$(crash_said $? verify-profile.sh "$BASIC")"
ok "no crash of either edition"

echo "== the profile check passed"
