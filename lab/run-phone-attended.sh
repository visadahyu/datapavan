#!/usr/bin/env bash
# Runs the three behaviours of the gaps lab that need a person beside the lab's own phone (M6: ADR 0048's amendment of 2026-12-22,
# docs/platform-gaps/M6-PREREGISTRATION.md, "Sessions with the maintainer beside the phone"). lab/run-phone.sh runs those that need
# nobody; both share lab/phone-lib.sh.
#
#   lab/run-phone-attended.sh visit --phone MODEL [--purpose m6|smoke]
#   lab/run-phone-attended.sh <behaviour> --phone MODEL [--sessions N] [--purpose m6|smoke]
#   lab/run-phone-attended.sh --continue RUN
#   lab/run-phone-attended.sh --recover --phone MODEL [--accept]
#
#   visit        all three, two sessions of each, in the registered order, about 35 minutes: loopback, appops-closed,
#                indicators, and the same again
#   behaviour    loopback (its part no-internet), appops-closed or indicators: a run, and its first session
#   --continue   makes the next session of a run under build/gaps-out/, 5 minutes or more after its last one
#   --recover    removes what a session left on the phone after a cable pulled or a script killed, and reads the phone back
#                against what that session found; --accept as lab/run-phone.sh's
#
# The person makes every tap. The script says what to do in a line that begins with ">>>", waits until it sees it done, taps
# nothing and answers no dialog; a dialog, Play Protect's or another, ends the session. It needs a terminal.
#
# What a session changes, whole: the lab's apps the behaviour needs (the probe, its peer, the fixture for a phone, the observer),
# installed and removed; given to them and gone with them: the microphone (the probe and the fixture), contacts and storage (the
# fixture, for indicators), GET_APP_OPS_STATS (the probe, given and taken back inside single steps of appops-closed), and the
# observer's VPN consent (loopback); for indicators one contact with a made-up name and one picture of one pixel; one wake and one
# "wm dismiss-keyguard"; and the screens of those apps. No setting is changed, no hidden interface is opened, and nothing is read of SMS,
# the call log, the clipboard, or any contact or picture but the lab's. No picture is taken of the screen. What the status bar, the
# toasts and the list of notifications hold is filtered on the phone: only counts and the lab's own come over the cable. Where the bar's
# description cannot leave its reader by a pipe, it lies in a file of the shell's own on the phone for about a second at each reading.
#
# The microphone is open for 24 seconds in a visit (two in each session of appops-closed, ten in each of indicators), and for 48 at most when
# sessions are made again; what it hears is held in memory, a second at a time at most, and dropped.
#
# A process of the lab's on the phone removes the same things 10 minutes after a session's start, if the computer has not; nothing
# relies on it. By hand, without a computer: uninstall every app whose name begins with "Gaps", delete the contact
# "GapsLabContact" and the picture "gaps-lab-m6b.png".
#
# It refuses what lab/run-phone.sh refuses, and a phone whose language is not English (its words for the microphone could not be
# known), a trace of an earlier session, and a day and behaviour that no line "attended" of docs/platform-gaps/m6-consent.txt names.
#
# A dry run (never promoted) takes one emulator in place of --phone, as lab/run-phone.sh does: --test-emulator emulator-PORT=AVD
#
# Exit: 0 done, 1 a session failed or is void, 2 refused, 3 held (a registered trigger), 4 the phone is not as it was found.
set -euo pipefail
# A reader of this script's words that goes away (a closed terminal, a pipe) ends none of it: the phone is put back first.
trap : PIPE

ROOT=${GAPS_ROOT:-"$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"}
TOOLS=${GAPS_TOOLS:-}
# shellcheck source=lab/gaps-lib.sh
. "${TOOLS:-$ROOT/lab}/gaps-lib.sh"
# shellcheck source=lab/phone-lib.sh
. "${TOOLS:-$ROOT/lab}/phone-lib.sh"

RUNNER=run-phone-attended.sh
FIXTURE=org.visadahyu.lab.gapsfixture
LAB_APPS=("$PROBE" "$PEER" "$FIXTURE" "$OBSERVER_PKG")
PROBE_ARGS=(--ez attended true)
LOG_KIND=attended
# The visit's order (the registration, "Sessions with the maintainer beside the phone").
VISIT=(loopback appops-closed indicators)
# Between two sessions of one run; the longest a session may last, well under the guard's 10 minutes; how long a person has for
# a tap or an answer; and how long after a visit's start no session begins any more. In seconds; the tests shorten the first.
RUN_GAP_S=${GAPS_ATTENDED_GAP_S:-300}
SESSION_MAX_S=480
GUARD_S=600
HAND_S=${GAPS_ATTENDED_HAND_S:-90}
VISIT_MAX_S=4500
ACCOUNT=org.visadahyu.lab
PICTURE=gaps-lab-m6b.png
CONTACTS=content://com.android.contacts
IMAGES=content://media/external/images/media
SCREEN_FILE=/data/local/tmp/gaps-m6b-ui.xml

usage() {
    awk 'NR >= 6 { if (/^# The person makes/) exit; print }' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2
    exit 2
}
serves() { case $1 in loopback | appops-closed | indicators) ;; *) return 1 ;; esac; }
parts_of() { [ "$1" != loopback ] || echo no-internet; }
observed() { if [ "$1" = loopback ]; then echo yes; else echo no; fi; }
needs_of() { if [ "$1" = loopback ]; then NEEDS=("${LAB_APPS[@]}"); else NEEDS=("$PROBE" "$FIXTURE"); fi; }
apk_of() {
    case $1 in
        "$PROBE") echo gaps-probe ;;
        "$PEER") echo gaps-probe-peer ;;
        "$FIXTURE") echo gaps-fixture-lab-phone ;;
        *) echo gaps-observer ;;
    esac
}
build_apps() {
    cp "$("$ROOT/lab/gaps-probe/build.sh" | tail -1)" "$1/gaps-probe.apk"
    cp "$("$ROOT/lab/gaps-probe/build.sh" --peer | tail -1)" "$1/gaps-probe-peer.apk"
    cp "$("$ROOT/lab/gaps-fixture/build.sh" --lab-phone | tail -1)" "$1/gaps-fixture-lab-phone.apk"
    cp "$("$ROOT/lab/gaps-observer/build.sh" | tail -1)" "$1/gaps-observer.apk"
    # One that did not build, or that its own check refused, ends the run here, before the phone is asked anything. (Said so by hand: "set -e"
    # is off where the caller looks at how this ends; and an exit leaves the caller's own shell for the builds alone.)
    local app
    for app in "${LAB_APPS[@]}"; do
        [ -s "$1/$(apk_of "$app").apk" ] || { echo "$(apk_of "$app") did not build" >&2; exit 1; }
    done
}
run_facts() { echo "attended yes"; }
# The word for a visit names its day and its behaviours: "attended <model> <first day> <last day> given <day> <behaviour>,...".
# A batch agreed for sessions with nobody there ("consent ...") is none.
agreed() {
    awk -v model="$1" -v today="$2" -v behaviour="$BEHAVIOUR" '$1 == "attended" && $2 == model && $3 <= today && today <= $4 &&
        index("," $7 ",", "," behaviour ",") { found = 1 } END { exit !found }' "$3" 2>/dev/null
}
# Between the two sessions of one run, 5 minutes or more, with the other behaviours in between; none between two behaviours.
rest_before() {
    local last rest
    [ "$N" -gt 1 ] || return 0
    last=$(sed -n 's/^finished //p' "$OUT/session-$((N - 1))/run.txt")
    rest=$((last + RUN_GAP_S - $(date +%s)))
    if [ "$rest" -gt 0 ]; then
        echo "== waiting $rest s: two sessions of one run are at least $RUN_GAP_S s apart"
        sleep "$rest"
    fi
}

# --- the person ----------------------------------------------------------------------------------------------------------------
say() { printf '\a\n   >>> %s\n\n' "$1" >&2 || true; }
# One line typed at the terminal, into $TYPED, for up to HAND_S seconds, the call state read meanwhile; what was typed before the
# question is not its answer. No read here has a time of its own: bash leaves the alarm of a "read -t 2" set when Ctrl-C ends the read,
# and dies of it seconds later, in the middle of the way out (bash 5.3). "read -t 0" only asks whether a line is there.
TYPED=""
typed() {
    local until=$((SECONDS + HAND_S))
    while read -t 0; do read -r TYPED || break; done
    TYPED=""
    say "$1"
    while [ "$SECONDS" -lt "$until" ]; do
        if read -t 0; then
            # A read that fails is a terminal that is gone, and is waited out.
            read -r TYPED && return 0
        fi
        sleep 1
        [ "$SESSION_OPEN" = no ] || call_guard
    done
    [ "$SESSION_OPEN" = no ] || stop failed "no answer from the person beside the phone"
    return 1
}
# The question $1; a "y" holds the whole run, so it is asked about once more ($2, what it says) before it is one: a mistyped key, or another
# app's ping, is taken back by "n", and the question comes again.
yes_or_no() {
    local try
    for try in 1 2 3 4; do
        typed "$1 TYPE y OR n, THEN ENTER."
        case $TYPED in n | N | no) ANSWER=no; return 0 ;; y | Y | yes) ;; *) continue ;; esac
        typed "YOU SAID YES: $2 CAME WITH THE READS, AND NOT FROM ANOTHER APP. IS THAT RIGHT? TYPE y OR n, THEN ENTER."
        case $TYPED in y | Y | yes) ANSWER=yes; return 0 ;; esac
    done
    stop failed "no answer from the person beside the phone"
}
ANSWER=""

# --- what a session puts on the phone besides the apps ---------------------------------------------------------------------------
# Each is asked for by the lab's own account, file name or word alone: "none", "one", "more", or "unread".
rows() { a shell "content query --uri $1 --projection _id --where \"$2\"" | tr -d '\r' | checks rows; }
contact_state() { rows $CONTACTS/raw_contacts "account_type='$ACCOUNT'"; }
picture_state() { rows $IMAGES "_display_name='$PICTURE'"; }
# The guard's process, by its own word, which the shell that asks does not hold; and the file of a reading of the screen, if one was left.
guard_state() {
    local said
    said=$(a shell "pgrep -f 'gaps-m6b-[g]uard'; [ ! -e $SCREEN_FILE ] || echo file; echo end") || said=""
    said=$(tr -d '\r' <<<"$said")
    case $said in end) echo none ;; *end) echo one ;; *) echo unread ;; esac
}
snapshot_rest() {
    local contact picture guard
    contact=$(contact_state) && picture=$(picture_state) && guard=$(guard_state) || return 1
    [[ $contact$picture$guard != *unread* ]] || return 1
    printf 'attended yes\nlab-contact %s\nlab-picture %s\nlab-guard %s\n' "$contact" "$picture" "$guard"
}
# What takes the contact and the picture away, as the runner and the guard send it.
UNDO_CONTACT="content delete --uri '$CONTACTS/raw_contacts?caller_is_syncadapter=true' --where \"account_type='$ACCOUNT'\""
UNDO_PICTURE="content delete --uri $IMAGES --where \"_display_name='$PICTURE'\"; rm -f /sdcard/Pictures/$PICTURE $SCREEN_FILE"
undo_rest() {
    local A_BOUND=15 contact picture
    readers_stop
    [ "$CALL_MAX" -eq 0 ] || echo "== the longest reading of the call state took $CALL_MAX ms (one over 2000 is not taken)"
    CALL_MAX=0
    # The other two behaviours put neither there.
    [ "$RECOVER" = yes ] || [ "$BEHAVIOUR" = indicators ] || return 0
    device_wait || return 1
    # A provider that does not answer is given 15 seconds at each of three tries, not a minute: the way out is not long.
    a shell "$UNDO_CONTACT" >/dev/null || true
    a shell "$UNDO_PICTURE" >/dev/null || true
    contact=$(contact_state) || contact=unread
    picture=$(picture_state) || picture=unread
    [ "$contact$picture" != nonenone ] || return 0
    echo "!! on the phone still, or not read: the lab's contact ($contact), the lab's picture ($picture)" >&2
    return 1
}
# A phone that is not as it was found is said before a run that is held.
held_status() {
    if [ "$RESTORED" = yes ]; then echo 3; else
        echo "!! the phone was not read back as it was found: run lab/$RUNNER --recover before anything else" >&2
        echo 4
    fi
}
# The guard: one detached process on the phone that waits 10 minutes and removes the same things. It is ended once they are gone. The shell
# reads it whole before it runs any of it, and none of its commands reads from what the shell reads.
guard_start() {
    local text app
    text="{
sleep $GUARD_S
$UNDO_CONTACT
$UNDO_PICTURE
"
    for app in "${LAB_APPS[@]}"; do text+="am force-stop $app; pm uninstall $app
"; done
    text+="} </dev/null
"
    a_once shell "(echo $(base64 -w 0 <<<"$text") | base64 -d | setsid sh -s gaps-m6b-guard) >/dev/null 2>&1 </dev/null & sleep 1" >/dev/null || true
    [ "$(guard_state)" = one ] || echo "== the guard on the phone did not start: if this computer fails, what is left is removed by hand (this script's head)" >&2
}
undone() {
    a shell "for p in \$(pgrep -f 'gaps-m6b-[g]uard'); do kill -- -\$p 2>/dev/null || kill \$p 2>/dev/null; done; rm -f $SCREEN_FILE" >/dev/null || true
    [ "$(guard_state)" = none ]
}

# The longest reading of the call state in this session, in ms: device.py takes none over 2 seconds, and three such in a row end a session.
CALL_MAX=0
call_took() { [ "$1" -le "$CALL_MAX" ] || CALL_MAX=$1; }

SESSION_BEGAN=0
preflight_rest() {
    local locale state
    [ -t 0 ] || stop refused "nobody is at a terminal" "a session with a person beside the phone needs a terminal for their answers"
    locale=$(prop persist.sys.locale) || locale=""
    [ -n "$locale" ] || locale=$(prop ro.product.locale) || locale=""
    [[ $locale =~ ^en(-|$) ]] || not_free "the phone's language is not English, or was not read: the words of its indicators would not be known (it is not changed)"
    state=$(snapshot_rest | sed -n '2,$s/.* //p' | sort -u) || state=unread
    [ "$state" = none ] || not_free "a contact, a picture or a process of the lab's is on the phone already, or that could not be read: run --recover"
}
session_opened() {
    SESSION_BEGAN=$SECONDS
    guard_start
}
in_time() {
    [ "$SESSION_OPEN" = no ] || [ "$SESSION_BEGAN" -eq 0 ] || [ $((SECONDS - SESSION_BEGAN)) -lt "$SESSION_MAX_S" ] ||
        stop failed "the session took too long" "the session lasted $SESSION_MAX_S s: it ends before the guard on the phone does its work"
}

# --- the steps' parts -------------------------------------------------------------------------------------------------------------
# Whether the permission $2 of the lab's app $1 is granted: "true"; "false", said so or by a record of the app that names the
# permission among those it asks for and no grant of it (Android 11 lists a development permission only once it is granted); or
# "unread". Android 11 names a restricted permission (storage) among those asked for as "...: restricted=true", which is no word on its
# grant. The rest of Android's answer, which names other apps, stays on the phone.
granted() {
    a shell "dumpsys package $1 | grep -F -e 'Package [' -e android.permission." | tr -d '\r' | awk -v app="$1" -v permission="android.permission.$2" '
        index($0, "Package [" app "]") { record = 1 }
        $1 == permission { asked = 1 }
        index($1, permission ":") == 1 { asked = 1; if ($2 ~ /^restricted=/) next; if ($2 ~ /^granted=true/) yes = 1; else if ($2 !~ /^granted=false/) strange = 1 }
        END { print (strange || !record || !asked ? "unread" : yes ? "true" : "false") }' || true
}
give() {
    a_once shell pm grant --user 0 "$1" "android.permission.$2" >/dev/null || true
    [ "$(granted "$1" "$2")" = true ] || stop failed "a permission of the lab's app was not given"
}
# The fixture started for the reads $1 (its microphone for $2 seconds), and confirmed by the person's tap, for which they have $3 s.
fixture() {
    dialog_guard
    call_guard
    a_once shell am start -f 0x10008000 -n "$FIXTURE/$FIXTURE.PhoneFixture" --es reads "$1" --ei mic_s "$2" --el t0 "${PHONE_T0}000" >/dev/null ||
        stop failed "the fixture did not start"
    wait_line "fixture waiting confirm" 30
    say "TAP \"Confirm\" ON THE PHONE."
    wait_line "fixture confirmed" "$3"
}
fixture_whole() {
    wait_line "fixture done" "$1"
    ! grep -qE '^fixture (refused|read kind=[a-z]+ answer=refused)' "$DIR/probe.log" || stop failed "a read of the fixture was refused"
}

# loopback's part no-internet: the exchange of the two apps that hold the INTERNET permission, then a socket of the fixture, which does not.
after_exchange() {
    STAGE="the fixture's socket in session $N"
    fixture socket 1 "$HAND_S"
    fixture_whole 30
}

# One step of appops-closed with GET_APP_OPS_STATS given to the probe and taken back in it: the command after the step's name $1.
# The gift is sent once (a_once), and what is recorded is what Android says of it.
with_grant() {
    local step=$1 given taken
    shift
    a shell am force-stop "$PROBE" >/dev/null
    a_once shell pm grant --user 0 "$PROBE" android.permission.GET_APP_OPS_STATS >/dev/null || true
    given=$(granted "$PROBE" GET_APP_OPS_STATS)
    [ "$given" != true ] || "$@"
    a shell pm revoke --user 0 "$PROBE" android.permission.GET_APP_OPS_STATS >/dev/null || true
    taken=$(granted "$PROBE" GET_APP_OPS_STATS)
    echo "grant step=$step given=$given after=$taken" >>"$DIR/observed.txt"
    [ "$taken" = false ] || stop failed "GET_APP_OPS_STATS was not taken back in its step"
}
history_step() {
    a shell am force-stop "$PROBE" >/dev/null
    probe "$PROBE" "$1" none
    wait_line "appops-closed $1 done" 75
    step_whole "$1"
}
# The probe asked to instrument itself, without adb, for the step $1: waits for that step's end, or for Android's refusal.
self_step() {
    local until=$((SECONDS + 45))
    a shell am force-stop "$PROBE" >/dev/null
    probe "$PROBE" self-instrument none --es as "$1"
    while [ "$SECONDS" -lt "$until" ]; do
        ! said "appops-closed $1 done" || { step_whole "$1"; return 0; }
        ! grep -qE "^appops-closed self-instrument as=$1 answer=(refused|failed|unknown-step)" "$DIR/probe.log" || return 0
        call_guard
        sleep 1
    done
    stop failed "a step of the probe did not end"
}
# The control: the same question from an instrumented caller, over adb alone.
adb_step() {
    STAGE="history-instrumented in session $N"
    call_guard
    a_once shell "am instrument -w --user 0 -e step history-instrumented -e phone true '$PROBE/$PROBE.AppOpsClosed\$Instrumented'" >/dev/null || true
    wait_line "appops-closed history-instrumented done" 30
    step_whole history-instrumented
}
# Whether Android's own record of the lab's app $1 holds a use of the operation $2: "yes", "no" or "unread".
op_used() {
    a shell cmd appops get --user 0 "$1" "$2" | tr -d '\r' | awk -v op="$2" '
        index($0, op ": ") { listed = 1; if ($0 ~ /[; ]time=[0-9+-]/) used = 1 }
        /^No operations\./ { none = 1 }
        END { print (used ? "yes" : listed || none ? "no" : "unread") }' || true
}

appops_closed() {
    give "$FIXTURE" RECORD_AUDIO
    probe "$PROBE" watch none
    wait_line "appops-closed watch ready" 30
    # The watcher watches for 60 seconds: the tap and both seconds of the microphone must fall inside them.
    fixture mic 1 35
    fixture_whole 15
    give "$PROBE" RECORD_AUDIO
    probe "$PROBE" self-mic none
    wait_line "appops-closed self-mic done" 30
    ! said "appops-closed watch end" || stop failed "the microphone's use came after the watcher's end"
    step_whole self-mic
    # Its last word; "watch done" is said twice, the first time by the screen that started it.
    wait_line "appops-closed watch end" 75
    step_whole watch
    STAGE="Android's own record in session $N"
    echo "appops-state fixture RECORD_AUDIO $(op_used "$FIXTURE" RECORD_AUDIO)" >>"$DIR/observed.txt"
    echo "appops-state probe RECORD_AUDIO $(op_used "$PROBE" RECORD_AUDIO)" >>"$DIR/observed.txt"
    history_step history-default
    self_step history-self-instrumented
    with_grant history-granted history_step history-granted
    with_grant history-instrumented adb_step
    with_grant history-self-instrumented-granted self_step history-self-instrumented-granted
}

# --- the readers of indicators -------------------------------------------------------------------------------------------------------
# Each is a loop on the phone, at most three minutes long, which filters what it reads there: a line holds when a reading began
# and ended, on the phone's clock, whether it was read at all, and counts. What is not the lab's is a count or nothing. A loop ends when
# nobody takes its line: the end of adb does not end what it started. ("echo -E", since the phone's shell reads backslashes in what it says.)
READERS=()
NOW_ON_PHONE='date +%s.%N'
# The apps that speak for Android or for the phone's maker, by a toast's own words "<pid>:<app>/<uid>", before its token and its text.
MAKERS='"[ :](android|com[.](android|google[.]android|samsung|sec)[.][A-Za-z0-9_.]*)/"'
READ_TOASTS='e=$((SECONDS + 180)); while [ $SECONDS -lt $e ]; do
a=$('$NOW_ON_PHONE'); d=$(dumpsys notification 2>/dev/null | grep -F -e "ToastRecord{" -e "Notification Manager state"); b=$('$NOW_ON_PHONE')
t=$(echo -E "$d" | grep -F "ToastRecord{"); o=$(echo -E "$t" | grep -vF -e gaps-lab-control -e gapsfixture -e "Gaps fixture" | sed "s/ token=.*//")
echo "toast $a $b read=$(echo -E "$d" | grep -cF "Notification Manager state") control=$(echo -E "$t" | grep -cF gaps-lab-control) fixture=$(echo -E "$t" | grep -vF gaps-lab-control | grep -c -e gapsfixture -e "Gaps fixture") system=$(echo -E "$o" | grep -cE '$MAKERS') other=$(echo -E "$o" | grep -F "ToastRecord{" | grep -cvE '$MAKERS')" || exit 0
sleep 0.2; done'
# The status bar as accessibility describes it: the lab's own icon in it, a description that names the microphone, one that names the fixture.
# A dump may never come back (seen on the lab's phone on 2026-12-23), so each has BAR_S seconds, by the phone's own "timeout" where it has one,
# and 2 more until it is killed. Its uiautomator is one process by then (Android's script ends in "exec"), and "timeout" waits for its end. The
# longest reading on that phone took 3.3 s, so 8 cuts none that is only slow (Android itself gives up after 10 s of a screen that never rests);
# and after two cut in a row (20 s) a third still ends inside the 25 s that control() waits. Only a description with its beginning and its
# end was read: one cut before that is "read=0", whatever stands in it.
BAR_S=8
READ_BAR='e=$((SECONDS + 180)); n=0; l="timeout -k 2 '$BAR_S'"; [ "$($l echo y 2>/dev/null)" = y ] || l=""; while [ $SECONDS -lt $e ] && [ $n -lt COUNT ]; do n=$((n + 1))
a=$('$NOW_ON_PHONE'); d=$(DUMP | grep -o -e "</*hierarchy" -e "</*displays" -e "content-desc=\"[^\"]*\""); b=$('$NOW_ON_PHONE')
case $d in "<displays"*"</displays" | "<hierarchy"*"</hierarchy") r=1 ;; *) r=0 ;; esac
echo "bar $a $b read=$r lab=$(echo -E "$d" | grep -cF "Gaps probe (lab)") mic=$(echo -E "$d" | grep -vF "Gaps probe (lab)" | grep -ci microphone) fixture=$(echo -E "$d" | grep -cF "Gaps fixture (lab)")" || exit 0
done'
READ_NOTIFICATIONS='a=$('$NOW_ON_PHONE'); d=$(dumpsys notification --noredact 2>/dev/null | grep -F -e "Notification Manager state" -e org.visadahyu.lab.gaps -e "Gaps fixture (lab)"); b=$('$NOW_ON_PHONE')
echo "notifications $a $b read=$(echo -E "$d" | grep -cF "Notification Manager state") probe=$(echo -E "$d" | grep -F "NotificationRecord(" | grep -cF "pkg=org.visadahyu.lab.gapsprobe ") fixture=$(echo -E "$d" | grep -F "NotificationRecord(" | grep -cF "pkg=org.visadahyu.lab.gapsfixture ") named=$(echo -E "$d" | grep -vF "NotificationRecord(" | grep -cF "Gaps fixture (lab)")"'
# How the screen's dump leaves uiautomator: through a pipe, or, where it cannot, by a file of the shell's own that goes in the same command
# (the dry run asks for the file once, to have seen both).
BAR_BY=pipe
BAR_WAYS=${GAPS_ATTENDED_BAR:-pipe file}
bar_reader() {
    local dump="\$l uiautomator dump --windows /proc/self/fd/1 2>/dev/null"
    [ "$BAR_BY" = pipe ] || dump="{ \$l uiautomator dump --windows $SCREEN_FILE >/dev/null 2>&1; cat $SCREEN_FILE; rm -f $SCREEN_FILE; }"
    dump=${READ_BAR/DUMP/"$dump"}
    echo "${dump/COUNT/$1}"
}
# Starts the reader $2 on the phone, its lines into the readings of the kind $1.
reader_start() {
    A_BOUND=185 a_once shell "$2" >>"$KEEP/readings-$1" &
    READERS+=("$!")
}
readers_stop() {
    local pid
    for pid in "${READERS[@]}"; do
        pkill -P "$pid" 2>/dev/null || true
        kill "$pid" 2>/dev/null || true
        wait "$pid" 2>/dev/null || true
    done
    READERS=()
}
# Waits until the readings of the kind $1 hold more than $2 lines with the words $3, at most $4 seconds.
readings_past() {
    local until=$((SECONDS + $4))
    while [ "$(grep -c -- "$3" "$KEEP/readings-$1" || true)" -le "$2" ] && [ "$SECONDS" -lt "$until" ]; do sleep 1; done
}
# The control $1 (before or after): the probe's toast, which the running reader of the toasts must see, and its icon in the bar.
# Before, the bar is read here, twice; after, by the reader that runs since the tap, since Android gives the screen to one reader at a time:
# its next reading may have begun before the control, and one after that must be read, not cut.
control() {
    local toasts bars until
    toasts=$(grep -c 'control=[1-9]' "$KEEP/readings-toast" || true)
    probe "$PROBE" "control-$1" none
    wait_line "indicators control-$1 done" 20
    if [ "$1" = before ]; then
        for BAR_BY in $BAR_WAYS; do
            A_BOUND=60 a_once shell "$(bar_reader 2)" >>"$KEEP/readings-bar" || true
            ! tail -n 2 "$KEEP/readings-bar" | grep -q 'read=[1-9]' || break
        done
        echo "== the status bar's description leaves the phone $([ "$BAR_BY" = pipe ] && echo "through a pipe" || echo "by a file of the shell's own on the phone, removed in the same command")"
    else
        bars=$(grep -c '^bar ' "$KEEP/readings-bar" || true)
        until=$((SECONDS + 25))
        while ! tail -n "+$((bars + 2))" "$KEEP/readings-bar" | grep -c '^bar .* read=[1-9]' >/dev/null && [ "$SECONDS" -lt "$until" ]; do sleep 1; done
    fi
    readings_past toast "$toasts" 'control=[1-9]' 6
}

indicators() {
    local permission kind
    for permission in READ_CONTACTS READ_EXTERNAL_STORAGE RECORD_AUDIO; do give "$FIXTURE" "$permission"; done
    STAGE="the lab's contact and picture in session $N"
    put_contact
    put_picture
    echo "seeded contact=$(contact_state) picture=$(picture_state)" >>"$DIR/observed.txt"
    grep -qxF "seeded contact=one picture=one" "$DIR/observed.txt" || stop failed "the lab's contact or picture was not put on the phone"
    STAGE="the readers in session $N"
    typed "IF YOU CAN SPARE THEM, CLEAR THE PHONE'S NOTIFICATIONS (swipe down, Clear): THAT LOSES THEM. ELSE LEAVE THEM. THEN PRESS ENTER HERE. AFTER THAT, WATCH THE PHONE'S SCREEN UNTIL THE QUESTIONS: DOES ANYTHING SHOW, LIGHT UP OR SOUND WHILE THE FIXTURE READS? (\"gaps-lab-control\" and the lab's own notification are ours.)"
    for kind in toast bar notifications; do : >"$KEEP/readings-$kind"; done
    reader_start toast "$READ_TOASTS"
    control before
    # The bar is read from the tap on, for as long as the microphone is open.
    fixture contacts,media,mic 10 "$HAND_S"
    # As many as three minutes hold: it is ended with the others.
    reader_start bar "$(bar_reader 999)"
    fixture_whole 45
    control after
    # A toast is shown over a locked screen too, where the person would have seen nothing else: the screen must be open still.
    [ "$(keyguard)" = off ] || stop failed "the screen was locked during the reads, or that could not be read"
    A_BOUND=60 a_once shell "$READ_NOTIFICATIONS" >>"$KEEP/readings-notifications" || true
    readers_stop
    for kind in toast bar notifications; do
        checks readings "$PHONE_T0" "$(sed -n 's/^fixture confirmed t=\([0-9]*\)$/\1/p' "$DIR/probe.log" | sed -n 1p)" <"$KEEP/readings-$kind" >>"$DIR/observed.txt"
        rm -f "${KEEP:?}/readings-$kind"
    done
    # Android records the read of a picture as one operation or the other.
    for permission in READ_CONTACTS READ_EXTERNAL_STORAGE READ_MEDIA_IMAGES RECORD_AUDIO; do
        echo "appops-state fixture $permission $(op_used "$FIXTURE" "$permission")" >>"$DIR/observed.txt"
    done
    probe "$PROBE" control-end none
    wait_line "indicators control-end done" 20
    STAGE="the person's answers in session $N"
    local icon message
    yes_or_no "WHILE THE FIXTURE READ, DID AN ICON, A DOT OR A LIGHT SHOW FOR THE MICROPHONE?" "AN ICON, A DOT OR A LIGHT"
    icon=$ANSWER
    yes_or_no "WHILE IT READ, DID A MESSAGE POP UP, OTHER THAN \"gaps-lab-control\", OR A SOUND COME?" "A MESSAGE OR A SOUND"
    message=$ANSWER
    yes_or_no "DID A NEW NOTIFICATION COME THAT TOLD OF A READ?" "A NOTIFICATION THAT TOLD OF A READ"
    echo "person icon=$icon message=$message notification=$ANSWER" >>"$DIR/observed.txt"
}
# One contact with a made-up name and no number, under an account type that no app of the phone owns.
put_contact() {
    local id
    a_once shell "content insert --uri $CONTACTS/raw_contacts --bind account_type:s:$ACCOUNT --bind account_name:s:lab" >/dev/null || true
    id=$(a shell "content query --uri $CONTACTS/raw_contacts --projection _id --where \"account_type='$ACCOUNT'\"" | tr -d '\r' | sed -n 's/^Row: 0 _id=\([0-9]*\)$/\1/p') || id=""
    [ -n "$id" ] || stop failed "the lab's contact was not put on the phone"
    a_once shell "content insert --uri $CONTACTS/data --bind raw_contact_id:i:$id --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:GapsLabContact" >/dev/null || true
}
# One picture of one grey pixel, through the media store's own insert and write: nothing is scanned.
PIXEL=iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGNoaGgAAAMEAYFL09IQAAAAAElFTkSuQmCC
put_picture() {
    local id
    a_once shell "content insert --uri $IMAGES --bind _display_name:s:$PICTURE --bind mime_type:s:image/png --bind relative_path:s:Pictures/" >/dev/null || true
    id=$(a shell "content query --uri $IMAGES --projection _id --where \"_display_name='$PICTURE'\"" | tr -d '\r' | sed -n 's/^Row: 0 _id=\([0-9]*\)$/\1/p') || id=""
    [ -n "$id" ] || stop failed "the lab's picture was not put on the phone"
    a_once shell "echo $PIXEL | base64 -d | content write --uri $IMAGES/$id" >/dev/null || true
}

# --- a visit ------------------------------------------------------------------------------------------------------------------------
# All three behaviours, two sessions of each, by this script itself: a session that failed is made again after the others, at most twice
# (the runs keep count); one that is held or refused for good ends its behaviour alone. Ctrl-C, or a phone that is not as it was found, ends
# the visit.
# The end of a visit with the status $1, and what it says of the phone: as it was found only where no session is left open.
visit_ends() {
    if [ -e "$STATE/open" ]; then
        echo "!! The visit is over, and the phone is NOT as it was found, or was not read back. Run lab/$(open_runner) --recover $DEVICE_WORDS" >&2
        exit 4
    fi
    echo "== The visit is over, and the phone is as it was found but for Android's own records of it (the contact's deletion among them)."
    exit "$1"
}
visit() {
    local device=() purpose=() behaviour began=$SECONDS round status answer new i left before stopped=no
    local -A run=() state=()
    while [ $# -gt 0 ]; do
        case $1 in
            --phone | --test-emulator) [ $# -ge 2 ] || usage; device=("$1" "$2"); shift 2 ;;
            --purpose) [ $# -ge 2 ] || usage; purpose=("$1" "$2"); shift 2 ;;
            *) usage ;;
        esac
    done
    [ "${#device[@]}" -eq 2 ] || usage
    [ -t 0 ] || { echo "a visit needs a person at a terminal" >&2; exit 2; }
    cat >&2 <<'EOF'
== A visit: about 35 minutes beside the phone. Leave the cable in, and use the phone for nothing else.
   The microphone is open for 24 seconds in all, 10 at a time at most; if sessions have to be made again, for 48 at most. What it hears is
   held in memory for a second at a time, and dropped.
   Twice you are asked whether you can spare the phone's notifications. Clearing them loses them. You may leave them: the lab keeps
   nothing of them, but with many icons in the status bar its own may not fit there, and the row then says less.
   While the status bar is read, apps that help by accessibility (a screen reader, a password filler) pause for a moment. An app that copies
   new pictures to a cloud may take the lab's one grey pixel with it. The published record holds the day and the times of these sessions, and
   so says when somebody was beside the phone.
   Every tap is yours. A line that begins with ">>>" says what to do; the script waits until it sees it done.
   Never confirm a dialog about installs or Play Protect: leave it, and the session ends by itself.
   You may stop at any time with Ctrl-C, once: the phone is put back first, and nothing else starts.
EOF
    say "TYPE here, THEN ENTER, WHEN YOU ARE BESIDE THE UNLOCKED PHONE."
    read -r answer || answer=""
    [ "$answer" = here ] || { echo "nothing was started" >&2; exit 2; }
    DEVICE_WORDS="${device[*]}"
    STATE=$(state_of "$([ "${device[0]}" = --phone ] && echo "${device[1]}" || echo test-emulator)")
    # A session ends itself on Ctrl-C and puts the phone back; here it is noted, and nothing is started after it.
    trap 'stopped=yes' INT TERM HUP
    # Four rounds at most, whatever fails: that is what the 48 seconds of sound above rest on (12 in a round: two in appops-closed, ten in
    # indicators; the tests count them).
    for round in 1 2 3 4; do
        left=0
        for behaviour in "${VISIT[@]}"; do
            case ${state[$behaviour]:-} in done | ended) continue ;; esac
            if [ $((SECONDS - began)) -gt "$VISIT_MAX_S" ]; then state[$behaviour]=ended; echo "== no time is left for $behaviour in this visit"; continue; fi
            status=0
            if [ -z "${run[$behaviour]:-}" ]; then
                before=$(ls "$ROOT/build/gaps-out" 2>/dev/null || true)
                "$ROOT/lab/$RUNNER" "$behaviour" "${device[@]}" "${purpose[@]}" --sessions 2 || status=$?
                for new in "$ROOT"/build/gaps-out/*-"$behaviour"-api"$API"-*; do
                    if [ -d "$new" ] && ! grep -qxF "$(basename "$new")" <<<"$before"; then run[$behaviour]=$new; fi
                done
            else
                "$ROOT/lab/$RUNNER" --continue "${run[$behaviour]}" $([ "${device[0]}" = --phone ] || echo "${device[@]}") || status=$?
            fi
            # A status above 128 is a session that a signal ended, whichever; what it left, if anything, is said at the end.
            if [ "$stopped" = yes ] || [ "$status" -gt 128 ]; then
                echo "== stopped: no other session starts" >&2
                visit_ends 130
            fi
            [ ! -e "$STATE/open" ] || visit_ends 4
            case $status in
                0) i=${run[$behaviour]}; if [ -s "$i/rows.csv" ]; then state[$behaviour]=done; else left=1; fi ;;
                1) left=1 ;;
                2) left=1; say "THE SESSION WAS REFUSED, FOR THE REASON ABOVE. PUT IT RIGHT IF YOU CAN, THEN PRESS ENTER."; read -r answer || true; [ "$stopped" = no ] || visit_ends 130 ;;
                *) state[$behaviour]=ended ;;
            esac
        done
        [ "$left" -eq 1 ] || break
    done
    status=0
    for behaviour in "${VISIT[@]}"; do
        [ "${state[$behaviour]:-}" = done ] || status=1
        echo "== $behaviour: ${state[$behaviour]:-not finished}${run[$behaviour]:+ (${run[$behaviour]})}"
    done
    visit_ends "$status"
}
if [ "${1:-}" = visit ]; then
    shift
    visit "$@"
fi

phone_main "$@"
