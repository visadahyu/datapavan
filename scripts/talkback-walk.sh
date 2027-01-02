#!/usr/bin/env bash
# The TalkBack walk (docs/ACCESSIBILITY.md): what Google's screen reader says on each of Datapavan Advanced's screens,
# arriving and then item after item, with each screen's accessibility tree, in each language of WALK_LOCALES (default
# English, Persian and Arabic). Local only: TalkBack ships only in Google Play system images (the dp-api37-16k AVD), and
# CI's image has none. scripts/talkback-check.py reads the record.
#
# The project's own scripts/speech-log (emulators only, never shipped) makes it work:
# - a speech engine that speaks nothing and writes each utterance TalkBack hands it, with the language and voice
#   TalkBack asks for, to logcat;
# - an accessibility service that performs TalkBack's swipes through Android's gesture dispatch (which passes through
#   touch exploration as a finger would; "adb shell input" does not), clicks elements by test tag while TalkBack stays
#   on, so that what it says on arriving at a screen is heard, and writes the screen's node tree.
# TalkBack stays on for the whole walk: no uiautomator dump is made, since a dump unbinds every accessibility service.
#
#   scripts/talkback-walk.sh [output directory, default build/talkback]
#
# WALK_ONLY=setup walks only W9 part 2's screens: Advanced's onboarding, opened as Settings' "Set up again", with the answers
# of a user who answers "No", its setup checklist, and the two Quick Settings tiles in SystemUI's panel, whose state and
# subtitle TalkBack says (W9 part 2's S-tier verdict). WALK_ONLY=new walks only the pages since 0.2.2 (walk_new), and
# WALK_ONLY=network the network screen alone, WALK_ONLY=rest the code, "Keep nothing on this phone", the panic app, the apps chosen one by one,
# the import of a WireGuard configuration and the questions in windows of their own (walk_rest, which wants the project's own panic app on the emulator:
# scripts/panic-fixture/build.sh, the fixture named a), WALK_ONLY=second the check from a second phone (walk_second, which wants Basic's debug build there), WALK_ONLY=memory what both phones remember of it (walk_memory, the same),
# WALK_ONLY=after the last seven days, an app's page with its internet and "This app does not work", and the letter to its maker (walk_after, which wants the
# project's own blocking fixture on the emulator: scripts/blocking-fixture/build.sh, the fixture named a; AFTER_ONLY_EVERYDAY=yes its first page alone); WALK_PAGES="number settings:privacy" walks those of the audit's pages. Without it every screen is walked, the first two last.
#
# Needs ANDROID_SERIAL set to an emulator with TalkBack, Advanced's debug APK and build/speech-log/speech-log.apk
# (scripts/speech-log/build.sh). Every setting it changes is put back at the end.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT="${1:-$ROOT/build/talkback}"
ADVANCED=org.visadahyu.datapavan.advanced
BASIC=org.visadahyu.datapavan
PKG=$ADVANCED
NETWORK=org.visadahyu.datapavan.network.MainActivity
SETUP=org.visadahyu.datapavan.network.setup.SetupActivity
GUIDE=org.visadahyu.datapavan.network.GuideActivity
PROFILE=org.visadahyu.datapavan.network.ProfileActivity
CHOSEN=org.visadahyu.datapavan.network.ChosenActivity
# The project's own panic app, which walk_rest connects.
PANIC=org.visadahyu.datapavan.panicfixture
SERVICE=org.visadahyu.datapavan.network.NetworkVpnService
# Advanced holds Basic's classes, so its audit's activity is named in full.
AUDIT=org.visadahyu.datapavan.MainActivity
TALKBACK=com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService
GESTURES=org.visadahyu.datapavan.speechlog/org.visadahyu.datapavan.speechlog.GestureService
ACTION=org.visadahyu.datapavan.speechlog.GESTURE
# The app whose guided check is walked: TalkBack itself, an accessibility service on every phone that has it.
CHECKED=com.google.android.marvin.talkback
# The app that walk_after opens: the project's own blocking fixture.
AFTER=org.visadahyu.datapavan.blockfixture.a
AFTER_LAB=""
CLOCK_AUTO=""
APK="$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk"
LOG_APK="$ROOT/build/speech-log/speech-log.apk"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

# What stood on the screen is kept as its tree: the app lets nobody take a picture of its screens.
fail() {
    echo "TALKBACK WALK FAILED: $*" >&2
    if [ -d "$OUT" ] && [ -n "${ANDROID_SERIAL:-}" ]; then
        adb shell am broadcast -a "$ACTION" --es do tree >/dev/null 2>&1 || true
        sleep 2
        { adb shell dumpsys activity activities </dev/null | grep -E 'ResumedActivity|mFocusedApp' || true
          adb shell settings get secure enabled_accessibility_services </dev/null || true
          adb shell dumpsys accessibility </dev/null | grep -iE 'bound services|enabled services|binding services|crashed services|touchExploration' | cut -c1-600 || true
          adb logcat -d -b crash </dev/null | tail -60 || true
          adb logcat -d </dev/null | grep -iE 'speechlog|AccessibilityManager|AccessibilityUser|marvin.talkback' | tail -80 || true
          adb logcat -d -s DatapavanSpeech:I DatapavanTree:I | tr -d '\r' | tail -400 || true; } >"$OUT/failed.log" 2>/dev/null || true
    fi
    exit 1
}
[ -n "${ANDROID_SERIAL:-}" ] || fail "set ANDROID_SERIAL to the emulator to walk"
is_emulator || fail "emulators only: it replaces the speech engine and turns on accessibility services"
adb shell pm path com.google.android.marvin.talkback | grep_whole -q . || fail "no TalkBack on this image (Google Play images have it)"
[ -f "$APK" ] && [ -f "$LOG_APK" ] || fail "build Advanced's debug APK and scripts/speech-log first"

old_tts=$(adb shell settings get secure tts_default_synth | tr -d '\r')
old_services=$(adb shell settings get secure enabled_accessibility_services | tr -d '\r')
old_enabled=$(adb shell settings get secure accessibility_enabled | tr -d '\r')
# "Google Play services keeps stopping", on an emulator without an account, stood over a page half walked, and the walk went on in it (run 53308720788).
old_errors=$(adb shell settings get global hide_error_dialogs | tr -d '\r')
# The settings as they were: an emulator may carry accessibility services of its own.
put_back() {
    if [ "$2" = null ]; then adb shell settings delete secure "$1" >/dev/null 2>&1 || true
    else adb shell settings put secure "$1" "$2" >/dev/null 2>&1 || true; fi
}
restore() {
    [ -z "$AFTER_LAB" ] || kill "$AFTER_LAB" 2>/dev/null || true
    if [ -n "$CLOCK_AUTO" ]; then
        adb shell cmd alarm set-time "$(($(date +%s) * 1000))" >/dev/null 2>&1 || true
        adb shell settings put global auto_time "$CLOCK_AUTO" >/dev/null 2>&1 || true
    fi
    put_back enabled_accessibility_services "$old_services"
    put_back accessibility_enabled "$old_enabled"
    put_back tts_default_synth "$old_tts"
    if [ "$old_errors" = null ]; then adb shell settings delete global hide_error_dialogs >/dev/null 2>&1 || true
    else adb shell settings put global hide_error_dialogs "$old_errors" >/dev/null 2>&1 || true; fi
    adb shell cmd locale set-app-locales "$PKG" --locales en >/dev/null 2>&1 || true
    adb shell rm -f /sdcard/Download/walk-import.conf >/dev/null 2>&1 || true
}
trap restore EXIT
adb shell settings put global hide_error_dialogs 1

adb install -r -g "$APK" >/dev/null
# ADR 0047's switch as a user who answered "No" has it (W9, part 1; adb-ui.sh's profile_off).
profile_off "$PKG"
# The speech log is signed with a key made at each build: an older copy is removed first.
adb uninstall org.visadahyu.datapavan.speechlog >/dev/null 2>&1 || true
adb install "$LOG_APK" >/dev/null
adb shell settings put secure tts_default_synth org.visadahyu.datapavan.speechlog
adb shell settings delete global datapavan_speechlog_without >/dev/null 2>&1 || true
# A walk of a long screen writes thousands of lines; the default log buffer would drop the first.
adb logcat -G 16M >/dev/null 2>&1 || true
# On Android 13 and later, TalkBack's suite asks once for leave to notify, in a dialog over the screen being walked; the
# emulator gives it beforehand, so that nothing is tapped.
adb shell pm grant com.google.android.marvin.talkback android.permission.POST_NOTIFICATIONS 2>/dev/null || true
mkdir -p "$OUT"
talkback=$(adb shell dumpsys package com.google.android.marvin.talkback | tr -d '\r' | sed -n 's/^ *versionName=//p' | head -1)
echo "TalkBack $talkback, default settings; Android $(adb shell getprop ro.build.version.release | tr -d '\r')" >"$OUT/about.txt"

tell() { adb shell am broadcast -a "$ACTION" --es do "$@" >/dev/null; }
spoken() { adb logcat -d -s DatapavanSpeech:I | grep -c $'\t' || true; }
# What TalkBack said since the last gesture: the utterances after the last "gesture" line.
said_last() { adb logcat -d -s DatapavanSpeech:I | tr -d '\r' | sed -n 's/^.* DatapavanSpeech: //p' | awk '/^gesture /{block=""; next} /^load /{next} {block=block $0 "|"} END{print block}'; }

# Right after the install Android may not know the walk's own service yet, and then takes it off the list again, TalkBack left alone on it (Android 15 and
# 16 on GitHub, run 53308108095), so the list is written again for as long as it lacks it.
talkback_on() {
    local _
    listed() { adb shell settings get secure enabled_accessibility_services | grep_whole -q "${GESTURES%%/*}"; }
    for _ in $(seq 1 60); do
        if adb logcat -d -s DatapavanSpeech:I | grep_whole -q 'gestures ready'; then
            sleep 4
            ! listed || return 0
        fi
        if ! listed; then
            adb shell settings put secure enabled_accessibility_services "$TALKBACK:$GESTURES"
            adb shell settings put secure accessibility_enabled 1
        fi
        sleep 1
    done
    fail "the walk's own accessibility service did not start"
}

# A click by test tag, with TalkBack on; fails the walk if the element is not there.
click() {
    local answer="" try
    # The service may scroll a list to reach the element: it answers when it has clicked, or found nothing. A miss is
    # tried again once, a few seconds later, as the screen may still be changing.
    for try in 1 2; do
        tell click --es id "$1"
        for _ in $(seq 1 20); do
            answer=$(adb logcat -d -s DatapavanSpeech:I | grep -o "gesture click $1 \(done\|missing\)" | tail -1 || true)
            [ -z "$answer" ] || break
            sleep 1
        done
        [ "$answer" != "gesture click $1 done" ] || break
        clear_log
        sleep 4
    done
    [ "$answer" = "gesture click $1 done" ] || fail "no element $1 to click in $locale"
    sleep 2
}

# One gesture of the service's by test tag or by words, waited for: $1 is what it does, $2 what it names, the rest its extras.
told() {
    local what=$1 name=$2 answer="" _
    shift 2
    clear_log
    tell "$what" "$@"
    for _ in $(seq 1 20); do
        answer=$(adb logcat -d -s DatapavanSpeech:I | grep -o "gesture $what $name \(done\|missing\)" | tail -1 || true)
        [ -z "$answer" ] || break
        sleep 1
    done
    [ "$answer" = "gesture $what $name done" ] || fail "could not $what $name in $locale"
    sleep 1
}
# Puts $2 into the field with the test tag $1, as TalkBack's own keyboard does.
type_in() { told type "$1" --es id "$1" --es text "$2"; }
# Clicks the element of exactly these words, in a screen that is not Datapavan's.
click_words() { told click "$1" --es text "$1"; }
back() { tell back; sleep 3; }

# The screen on display: what TalkBack said on arriving (since the record began), the tree, then a swipe to the next
# item at a time, until TalkBack comes round to items it said before, two swipes bring nothing new within 9 s each,
# or WALK_MAX swipes (default 80). The record of the screen begins with the step that led to it: call begin before.
begin() { clear_log; }
walk() {
    local name=$1 before after quiet=0 i now key reason=cap
    local -a blocks=()
    local -A seen=()
    sleep 2
    tell tree
    sleep 2
    for i in $(seq 1 "${WALK_MAX:-80}"); do
        before=$(spoken)
        tell next
        sleep 1.5
        after=$(spoken)
        # A long item, a licence read whole, keeps TalkBack busy past the wait, and it goes on to the next item some
        # seconds later (seen on the data sources page, 2026-11-24): a swipe is quiet only if nothing comes within 9 s.
        for _ in 1 2 3 4 5 6; do
            [ "$after" = "$before" ] || break
            sleep 1.25
            after=$(spoken)
        done
        if [ "$after" = "$before" ]; then quiet=$((quiet + 1)); else quiet=0; fi
        if [ "$quiet" -ge 2 ]; then reason=quiet; break; fi
        now=$(said_last)
        blocks+=("$now")
        # TalkBack goes on from the last item to the first: three steps in a row that were said before, in the same
        # order, mean it has come round (one repeated item alone may be two items with the same words).
        if [ "${#blocks[@]}" -ge 3 ]; then
            key="${blocks[-3]}"$'\x1f'"${blocks[-2]}"$'\x1f'"${blocks[-1]}"
            if [ -n "${seen[$key]:-}" ]; then reason=wrap; break; fi
            seen[$key]=1
        fi
    done
    tell end --es id "$reason"
    sleep 1
    adb logcat -d -s DatapavanSpeech:I DatapavanTree:I | tr -d '\r' | sed -n 's/^.* Datapavan\(Speech\|Tree\): /\1\t/p' |
        grep -v $'^Speech\tgestures ready$' >"$OUT/$locale-$name.txt"
    # A walk whose swipes never ran, that TalkBack never spoke in, or whose tree is missing, is no record.
    grep -q $'^Speech\tgesture next done$' "$OUT/$locale-$name.txt" || fail "no swipe was performed on $name in $locale"
    grep -qP '^Speech\t[^\t]+\t' "$OUT/$locale-$name.txt" || fail "TalkBack said nothing on $name in $locale"
    grep -q $'^Tree\tend$' "$OUT/$locale-$name.txt" || fail "no tree of $name in $locale"
    echo "walked: $name in $locale"
}

start_activity() { start_w -n "$PKG/$1" "${@:2}" >/dev/null; }

# W9 part 2: onboarding again from Settings, answered as "No", the checklist after it, and the tiles in SystemUI's panel.
walk_setup() {
    adb shell am force-stop "$PKG"
    # Opened as Settings' "Set up again" opens it (debug builds export the screen): a click could not scroll Settings' list
    # to the row while TalkBack holds its focus there.
    begin; adb shell am start -n "$PKG/$SETUP" --ez again true >/dev/null; sleep 6; walk setup-what
    begin; click setup-next; walk setup-profile
    click profile-answer-no
    begin; click profile-question-continue; walk setup-retention
    click setup-retention-0
    begin; click setup-next; sleep 4
    # Where walk_new left a day in the log, keeping none asks first (ADR 0037, amended on 2026-12-29).
    if [ -n "$kept_day" ]; then
        walk log-shorter
        kept_day=""
        begin; click log-shorter-confirm; sleep 4
    fi
    walk setup-tool
    begin; click setup-next; walk setup-start
    begin; click setup-skip; sleep 4; walk setup-checklist
    adb shell cmd statusbar add-tile "$PKG/org.visadahyu.datapavan.network.tiles.NetworkTile" >/dev/null
    adb shell cmd statusbar add-tile "$PKG/org.visadahyu.datapavan.network.tiles.PauseTile" >/dev/null
    adb shell input keyevent KEYCODE_HOME
    begin; adb shell cmd statusbar expand-settings >/dev/null; sleep 4; walk qs-tiles
    adb shell cmd statusbar collapse >/dev/null
}

# Waits, at most some 30 s, until the audit's page shows and not its progress: a page has a heading. In Persian, after the
# language had changed, the record page's tree was once taken while the phone was still being looked at (2026-12-29).
audited() {
    local _
    for _ in $(seq 1 15); do
        tell tree
        sleep 2
        adb logcat -d -s DatapavanTree:I | grep_whole -q '|heading|' && return 0
    done
    fail "the audit's page did not come in $locale"
}
# The pages since 0.2.2, and what 0.2.x never walked: Android's record of last use with its steps on a computer, a tool's
# guide, and with the VPN on, where alone they are, the network screen with a WireGuard configuration, "Now" with its apps,
# "Microphone", "Cameras" and an app's history. The configuration is made for the walk: its keys are random and its server is
# a documentation address (RFC 5737), and no app is sent through it.
random_key() { head -c 32 /dev/urandom | base64; }
walk_new() {
    adb shell am force-stop "$PKG"
    # The page as it opens before the permission, its steps, and the page once a computer gave it (the install's -g gave it too).
    adb shell pm revoke "$PKG" android.permission.GET_APP_OPS_STATS </dev/null
    begin; start_activity "$AUDIT" --es screen_for_tests record; audited; walk record
    begin; click record-show-steps; walk record-steps
    adb shell am force-stop "$PKG"
    adb shell pm grant "$PKG" android.permission.GET_APP_OPS_STATS </dev/null
    begin; start_activity "$AUDIT" --es screen_for_tests record; audited; walk record-given
    adb shell am force-stop "$PKG"
    begin; start_activity "$GUIDE" --es guide happ; sleep 4; walk guide
    allow_vpn "$PKG" || fail "Android's VPN consent could not be given"
    adb shell am force-stop "$PKG"
    start_activity "$NETWORK" --ez start true
    within 30 vpn_is_up "$PKG" || fail "the tunnel did not come up in $locale: $VPN_READ"
    # Kept over a new install, so made once: in the first language, or in a walk before.
    if ! adb shell dumpsys activity service "$PKG/$SERVICE" tunnel-store </dev/null | grep_whole -qE '^ *tunnel-slot 1 '; then
        walk_config |
            adb shell run-as "$PKG" sh -c "'mkdir -p files && cat > files/walk.conf'"
        adb shell dumpsys activity service "$PKG/$SERVICE" tunnel-store-add walk.conf - - </dev/null | grep_whole -q 'tunnel-store-added 1' ||
            fail "the walk's WireGuard configuration was not kept"
        adb shell run-as "$PKG" rm -f files/walk.conf </dev/null
    fi
    adb shell input keyevent KEYCODE_HOME
    begin; start_activity "$NETWORK" --activity-clear-top; sleep 4; WALK_MAX=${WALK_MAX:-240} walk network-running
    begin; start_activity "$NETWORK" --activity-clear-top --ez now true; sleep 8; WALK_MAX=${WALK_MAX:-160} walk now-running
    for page in microphone cameras; do
        start_activity "$NETWORK" --activity-clear-top --ez now true; sleep 6
        begin; click "now-$page"; walk "$page"
    done
    start_activity "$NETWORK" --activity-clear-top --ez now true; sleep 6
    begin; click now-app; walk history
    # A day of ten days ago in the log, for the question that walk_setup then meets.
    adb shell dumpsys activity service "$PKG/$SERVICE" log-retention 30 </dev/null | grep_whole -q 'log-retention 30 set' || fail "the log's retention was not set"
    adb shell dumpsys activity service "$PKG/$SERVICE" log-test-day "$(($(adb shell date +%s </dev/null | tr -d '\r') / 86400 - 10))" </dev/null |
        grep_whole -q 'log-test-day [0-9]* written' || fail "no day was written into the log"
    kept_day=yes
    start_activity "$NETWORK" --activity-clear-top --ez stop true
}

# A WireGuard configuration made for the walk: random keys, and a server at a documentation address (RFC 5737).
walk_config() { printf '[Interface]\nPrivateKey = %s\nAddress = 10.66.0.2/32\nDNS = 10.66.0.1\n[Peer]\nPublicKey = %s\nEndpoint = 192.0.2.10:51820\nAllowedIPs = 0.0.0.0/0\n' "$(random_key)" "$(random_key)"; }
# The network part's own file of ADR 0047's switch, while no process of the app runs.
switch_file() { adb shell run-as "$PKG" sh -c "'mkdir -p /data/data/$PKG/no_backup && printf $1 > /data/data/$PKG/no_backup/profile'" </dev/null; }
# The app with no data, its language and the leave to notify given again, which the clear takes, and the switch off as walk_* want it.
begin_anew() {
    clear_data "$PKG" || fail "the app's data was not cleared"
    adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS </dev/null 2>/dev/null || true
    adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK </dev/null 2>/dev/null || true
    adb shell cmd locale set-app-locales "$PKG" --locales "$locale"
    profile_off "$PKG"
}

# What the walks before left out (ADR 0039, gate 9: every screen): the page of "Keep nothing on this phone" with the code and the panic app, the code's own
# screens, the lock, the apps chosen one by one, the import of a WireGuard configuration, and the questions in windows of their own.
# Each question is left with Back, so that nothing it asks about happens. The app begins with no data, and is left so.
# WALK_REST names the parts to walk, all by default: each sets up what it needs by itself.
WALK_CODE=482913
set_code() {
    start_activity "$PROFILE" --activity-clear-top; sleep 4
    click lock-set
    type_in lock-set-code "$WALK_CODE"
    type_in lock-set-again "$WALK_CODE"
    click lock-set-save; sleep 2
}
open_lock() { type_in lock-code "$WALK_CODE"; begin; click lock-open; sleep 4; }
# No code yet, the switch off, one panic app on the phone.
walk_code() {
    begin; start_activity "$PROFILE"; sleep 4; walk profile-off
    begin; click "panic-connect-$PANIC.a"; walk panic-connect
    back
    start_activity "$PROFILE" --activity-clear-top; sleep 4
    begin; click lock-set; walk lock-set
    type_in lock-set-code 12
    type_in lock-set-again 12
    begin; click lock-set-save; walk lock-set-short
    type_in lock-set-code "$WALK_CODE"
    type_in lock-set-again "$WALK_CODE"
    begin; click lock-set-save; sleep 3; walk profile-code
    start_activity "$PROFILE" --activity-clear-top; sleep 4
    begin; click profile-switch; walk profile-question
    back
}
# The panic app's own request, which asks for the code first, since the panic app was in front and the lock had closed; then the lock with a wrong
# code, the page with the app connected, and the question before it goes.
walk_panic() {
    set_code
    begin; adb shell am start -n "$PANIC.a/$PANIC.Send" --es action connect --es target "$PKG" --es how result --es relay "$PANIC.b" >/dev/null
    sleep 5; walk lock
    open_lock; walk panic-asked
    click panic-connect-yes
    adb shell am force-stop "$PKG"
    start_activity "$PROFILE"; sleep 4
    type_in lock-code 000000
    begin; click lock-open; sleep 3; walk lock-wrong
    begin; click lock-forgot; walk lock-forgot
    back
    open_lock; walk profile-panic
    begin; click panic-disconnect; walk panic-disconnect
    back
}
# With the switch on: the lock offers the wipe, and the page says what the switch sets.
walk_on() {
    set_code
    adb shell am force-stop "$PKG"
    switch_file on
    start_activity "$PROFILE"; sleep 4
    begin; click wipe-now; walk wipe-question
    back
    open_lock; walk profile-on
}
# The import of a WireGuard configuration from Android's own picker, and the question before one goes.
walk_import() {
    local dir
    dir=$(mktemp -d)
    walk_config >"$dir/walk-import.conf"
    adb push "$dir/walk-import.conf" /sdcard/Download/walk-import.conf >/dev/null
    rm -r "$dir"
    adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/walk-import.conf >/dev/null
    start_activity "$NETWORK" --activity-clear-top; sleep 4
    click tunnel-add-file; sleep 5
    begin; click_words walk-import.conf; sleep 5; walk import-confirm
    click tunnel-save; sleep 4
    begin; click tunnel-remove-1; walk tunnel-remove
    back
}
# The apps chosen one by one: none, then one.
walk_chosen() {
    begin; start_activity "$CHOSEN"; sleep 4; walk chosen-none
    allow_vpn "$PKG" || fail "Android's VPN consent could not be given"
    adb shell am force-stop "$PKG"
    start_activity "$NETWORK" --ez start true
    within 30 vpn_is_up "$PKG" || fail "the tunnel did not come up in $locale: $VPN_READ"
    adb shell dumpsys activity service "$PKG/$SERVICE" profile-seed "$PANIC.a" </dev/null | grep_whole -q "profile-seeded $PANIC.a" || fail "the lab's seed was refused"
    begin; start_activity "$CHOSEN"; sleep 4; walk chosen
    start_activity "$NETWORK" --activity-clear-top --ez stop true
    sleep 3
}
walk_rest() {
    local part
    adb shell pm path "$PANIC.a" | grep_whole -q . || fail "the project's panic app ($PANIC.a) is not on the emulator"
    for part in ${WALK_REST:-code panic on import chosen}; do
        begin_anew
        "walk_$part"
    done
    begin_anew
}

# A day in the log for walk_setup's question: walk_new writes it; WALK_KEPT_DAY=yes says that one is there from a walk before.
kept_day=${WALK_KEPT_DAY:-}
# Longer than the others: past 80 items since 0.3.0's texts.
walk_network() { begin; start_activity "$NETWORK"; WALK_MAX=${WALK_MAX:-240} walk network-screen; }
# One of the audit's pages opened by itself, walked once it shows and not while the phone is still looked at: in the whole walk of 2026-12-29 four of the
# Persian ones were read too early.
walk_page() {
    local name=${1%%:*}
    case $name in settings | second) name=$name-${1#*:} ;; esac
    adb shell am force-stop "$PKG"
    begin
    if [ "$1" = plan ]; then start_w -a org.visadahyu.datapavan.action.OPEN_PLAN -f 0x1000c000 -n "$PKG/$AUDIT" >/dev/null
    else start_activity "$AUDIT" --es screen_for_tests "$1"; fi
    audited
    walk "$name"
}
# The pages since 0.3.0 that stand behind an app's row in "Now" or beside it, with the VPN on: the last seven days (ADR 0069) with 30 days kept and with 7, an
# app's page with a marked day and its internet (ADR 0067), "This app does not work" on it (ADR 0073), the letter to its maker with each page (ADR 0068),
# and the app once it is limited, on its page and in "Now". The app is the project's own blocking fixture, the one named a (scripts/blocking-fixture/build.sh),
# which has to be on the emulator already. It says a tracker's name to the lab on this computer (scripts/blocklab.py), as in scripts/verify-maker-letter.sh:
# nothing of the walk leaves this computer. Its days are made up by the debug builds' dump.
after_dump() { adb shell dumpsys activity service "$PKG/$SERVICE" "$@" </dev/null | tr -d '\r' | sed 's/^ *//'; }
after_lab() {
    local _
    [ -z "${AFTER_PORT:-}" ] || return 0
    adb shell pm path "$AFTER" | grep_whole -q . || fail "the project's blocking fixture ($AFTER) is not on the emulator"
    python3 -I "$ROOT/scripts/blocklab.py" "$OUT/lab-events.log" >"$OUT/lab.out" 2>"$OUT/lab.err" &
    AFTER_LAB=$!
    for _ in $(seq 1 20); do grep -q '^BLOCKLAB ' "$OUT/lab.out" && break; sleep 0.25; done
    AFTER_PORT=$(sed -n 's/^BLOCKLAB dns=[0-9]* tcp=\([0-9]*\) udp=[0-9]*$/\1/p' "$OUT/lab.out")
    [ -n "$AFTER_PORT" ] || fail "the lab did not start"
    sdk_below 37 || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK
}
# The fixture says the name $1 to the lab. Its own word of it is not read, since a limited app's try fails on purpose.
after_says() {
    adb shell am force-stop "$AFTER"
    adb shell am start -n "$AFTER/org.visadahyu.datapavan.blockfixture.BlockActivity" --es action hello --es name "$1" --es host 10.0.2.2 --es port "$AFTER_PORT" </dev/null >/dev/null
    sleep 6
    after_dump activity-read >/dev/null
    after_dump log-flush >/dev/null
}
# The page of the app $1, from its row in "Now", which then shows that app alone.
after_page() {
    start_activity "$NETWORK" --activity-clear-top --ez now true --es now_package "$1"; sleep 6
    begin; click now-app; sleep 4
}
# The days compared and the week tell nothing of an app from before its installation, and a fresh image's own apps are as old as its first boot: its clock
# goes 40 days on, as in scripts/verify-sends.sh, here by Android's own command, since a Google Play image has no root.
after_clock() {
    local since now
    now=$(adb shell date +%s </dev/null | tr -d '\r')
    since=$(adb shell dumpsys package com.android.shell </dev/null | tr -d '\r' | sed -n 's/^.*firstInstallTime=\([-0-9]* [:0-9]*\).*/\1/p' | sed -n 1p)
    since=$(adb shell "date -d '$since' +%s" </dev/null | tr -d '\r')
    [ $((now - since)) -lt $((31 * 86400)) ] || return 0
    CLOCK_AUTO=$(adb shell settings get global auto_time </dev/null | tr -d '\r')
    adb shell settings put global auto_time 0
    adb shell cmd alarm set-time "$(((now + 40 * 86400) * 1000))" </dev/null || true
    now=$(adb shell date +%s </dev/null | tr -d '\r')
    [ $((now - since)) -ge $((39 * 86400)) ] || fail "the emulator's clock was not moved: $(adb shell date </dev/null)"
}
walk_after() {
    local today day through label
    after_lab
    adb shell am force-stop "$PKG"
    after_clock
    allow_vpn "$PKG" || fail "Android's VPN consent could not be given"
    adb shell appops set "$PKG" GET_USAGE_STATS allow
    start_activity "$NETWORK" --ez start true
    within 30 vpn_is_up "$PKG" || fail "the tunnel did not come up in $locale: $VPN_READ"
    # The emulator stands in the zone that puts it near midday, so that the day in UTC is the local one.
    today=$(adb shell date +%Y-%m-%d </dev/null | tr -d '\r')
    today=$(($(date -u -d "$today" +%s) / 86400))
    after_dump log-wipe | grep_whole -q '^log-wiped true$' || fail "the log could not be wiped"
    after_dump log-retention 30 | grep_whole -q '^log-retention 30 set$' || fail "the log's retention was not set"
    for day in $(seq $((today - 14)) "$today"); do
        if [ "$day" = $((today - 3)) ]; then
            # Of the shell, which was there on that day: what stands from before an app's install is not told of it.
            after_dump log-sends "$day" 6 "2000:12000:background:api.mixpanel.com" "2000:4000000:notification:files.sends.example" |
                grep_whole -q "^log-sends $day hours 6 sends 2$" || fail "no made-up day $day"
        else
            after_dump log-sends "$day" 6 | grep_whole -q "^log-sends $day hours 6 sends 0$" || fail "no made-up day $day"
        fi
    done
    # A sign-in with Google, by its name alone: the line that says whose address it is and what the tracker list counts it as (ADR 0046, 2027-01-02).
    after_says accounts.google.com
    begin; start_activity "$NETWORK" --activity-clear-top --ez now true --es now_package "$AFTER"; sleep 6; WALK_MAX=${WALK_MAX:-160} walk now-everyday
    grep -P '^Speech\t[^\t]+\t.*google\.com.*Google Ads' "$OUT/$locale-now-everyday.txt" >/dev/null || fail "\"Now\" does not say what the list counts google.com as in $locale"
    [ -z "${AFTER_ONLY_EVERYDAY:-}" ] || return 0
    python3 -I "$ROOT/scripts/sends-lab.py" send 9000 api.mixpanel.com "$OUT/sends.bin"
    adb push "$OUT/sends.bin" /data/local/tmp/walk-sends.bin >/dev/null
    timeout 30 adb shell "nc -w 5 10.0.2.2 $AFTER_PORT </data/local/tmp/walk-sends.bin; rm -f /data/local/tmp/walk-sends.bin" </dev/null >/dev/null || true
    after_says app.adjust.com
    through=$SECONDS
    start_activity "$NETWORK" --activity-clear-top --ez now true; sleep 6
    begin; click now-week; sleep 8; WALK_MAX=${WALK_MAX:-160} walk week
    grep -q '|week-app$' "$OUT/$locale-week.txt" || fail "no app stands on the page of the week in $locale"
    after_page com.android.shell; WALK_MAX=${WALK_MAX:-240} walk history-days
    after_page "$AFTER"; begin; click not-working; sleep 4; WALK_MAX=${WALK_MAX:-240} walk not-working
    after_page "$AFTER"; begin; click history-ask; sleep 4; walk ask
    begin; click ask-letter; sleep 3; walk ask-letter
    begin; click ask-answers; sleep 3; walk ask-answers
    after_page "$AFTER"; click internet-never
    after_says app.adjust.com
    after_page "$AFTER"; WALK_MAX=${WALK_MAX:-240} walk history-limited
    begin; start_activity "$NETWORK" --activity-clear-top --ez now true --es now_package "$AFTER"; sleep 6; WALK_MAX=${WALK_MAX:-160} walk now-limited
    # Ten minutes after the last bytes that came through for it, a limited app has no row any more, and stands under the apps with its tries.
    while [ "$SECONDS" -lt $((through + 630)) ]; do sleep 5; done
    after_says app.adjust.com
    begin; start_activity "$NETWORK" --activity-clear-top --ez now true --es now_package "$AFTER"; sleep 6; WALK_MAX=${WALK_MAX:-160} walk now-quiet
    # From there to its page, whose choice is given back for the next language.
    label=$'\u2068Datapavan blocking fixture\u2069'
    told click "$label" --es text "'$label'"; sleep 4
    click internet-always
    after_dump log-retention 7 | grep_whole -q '^log-retention 7 set$' || fail "the log's retention was not set"
    start_activity "$NETWORK" --activity-clear-top --ez now true; sleep 6
    begin; click now-week; sleep 6; walk week-not
    start_activity "$NETWORK" --activity-clear-top --ez stop true
}

# The check from a second phone (ADR 0071), both editions in the place of two phones: every page of the checked one in Advanced, a step to the next code,
# which has to be heard without looking for it, and of the checking one in Basic up to its result, whose codes the debug builds' dump hands over.
# Basic's debug build of this tree has to be on the emulator already, as for scripts/verify-second-phone.sh and scripts/verify-second-memory.sh.
second_dump() { adb shell dumpsys activity "$1/$AUDIT" "${@:2}" </dev/null | tr -d '\r' | sed 's/^ *//'; }
second_front() { start_w -n "$1/$AUDIT" --activity-single-top --activity-clear-top >/dev/null; sleep 3; }
walk_second() {
    local digits count at lab=files/verifier-lab
    adb shell run-as "$BASIC" true </dev/null >/dev/null 2>&1 || fail "the debug build of $BASIC is not on the emulator"
    profile_off "$BASIC"
    adb shell cmd locale set-app-locales "$BASIC" --locales "$locale"
    walk_page second:checked
    begin; click second-go-on; walk second-digits
    # Digits that fit together, as another phone could show them.
    type_in second-digits 112345012345678901234520
    begin; click second-answer; sleep 20; walk second-codes
    begin; click second-next; sleep 3; WALK_MAX=2 walk second-next-code
    begin; click second-done; walk second-after
    PKG=$BASIC
    walk_page second:checking
    begin; click second-go-on; walk second-ask
    digits=$(tr -d '\r' <"$OUT/$locale-second-ask.txt" | grep -oE '([0-9] ){3}[0-9](, ([0-9] ){3}[0-9]){5}' | head -1 | tr -cd 0-9)
    [ "${#digits}" = 24 ] || fail "TalkBack did not say the 24 digits in $locale: $digits"
    begin; click second-to-reading; walk second-read
    for at in "$ADVANCED" "$BASIC"; do adb shell "run-as $at sh -c 'rm -rf $lab; mkdir -p $lab'" </dev/null; done
    adb shell "run-as $BASIC touch $lab/test-answers-count" </dev/null
    second_front "$ADVANCED"
    second_dump "$ADVANCED" verifier-answer "$digits" >/dev/null
    answered() { second_dump "$ADVANCED" verifier-said | grep_whole -qx done; }
    within 120 answered || fail "Advanced did not answer the page's digits in $locale"
    count=$(second_dump "$ADVANCED" verifier-said | sed -n 's/^answer codes=\([0-9]*\) .*/\1/p')
    for at in $(seq 1 "${count:-0}"); do
        adb exec-out run-as "$ADVANCED" cat "$lab/answer-$at.png" </dev/null >"$OUT/code.png"
        adb push "$OUT/code.png" /data/local/tmp/walk-code.png >/dev/null
        adb shell "cat /data/local/tmp/walk-code.png | run-as $BASIC sh -c 'cat > $lab/whole-$at.png'; rm -f /data/local/tmp/walk-code.png" </dev/null
    done
    rm -f "$OUT/code.png"
    second_front "$BASIC"
    begin; second_dump "$BASIC" verifier-pick whole >/dev/null; sleep 25; walk second-result
    for at in "$ADVANCED" "$BASIC"; do adb shell "run-as $at rm -rf $lab" </dev/null; done
    adb shell cmd locale set-app-locales "$BASIC" --locales en >/dev/null 2>&1 || true
    PKG=$ADVANCED
}
# What both phones remember of that check (ADR 0071, unit 3b), in the order of two people who check again and again: the empty lists, the choice, the offer to
# remember, both lists, a later check with each of its results, and the questions before forgetting, which are left without an answer.
# The digits that Basic's page says go into Advanced's field, and the codes that Advanced's page shows back to Basic, by the debug builds' dump.
memory_says() { # app, command, the line that it has to end with
    second_front "$1"
    second_dump "$1" "$2" >/dev/null
    memory_ended() { second_dump "$1" verifier-said | grep_whole -qx done; }
    within 120 memory_ended "$1" || fail "$1 did not end $2 in $locale"
    second_dump "$1" verifier-said | grep_whole -qx -- "$3" || fail "$1 did not say \"$3\" to $2 in $locale"
}
memory_opens() { # app, role: a page of the check, opened by itself and not walked
    PKG=$1
    adb shell am force-stop "$PKG"
    begin; start_activity "$AUDIT" --es screen_for_tests "second:$2"; audited
}
# The digits that Basic's page shows, as its tree has them for TalkBack.
memory_digits() {
    local shown
    tell tree
    sleep 2
    shown=$(adb logcat -d -s DatapavanTree:I | tr -d '\r' | grep -oE '([0-9] ){3}[0-9](, ([0-9] ){3}[0-9]){5}' || true)
    DIGITS=$(head -1 <<<"$shown" | tr -cd 0-9)
    [ "${#DIGITS}" = 24 ] || fail "Basic's page did not show the 24 digits in $locale: $DIGITS"
}
memory_types() {
    memory_opens "$ADVANCED" checked
    click second-go-on
    type_in second-digits "$DIGITS"
    begin
}
memory_asks_again() {
    memory_opens "$BASIC" checking
    click second-to-phones; click second-phone-1
    begin; click second-again; sleep 4
    memory_digits
}
# The codes of Advanced's page to Basic, whose result is walked as $1.
memory_reads() {
    local at count lab=files/verifier-lab
    sleep 20
    memory_says "$ADVANCED" verifier-shown 'shown codes=[0-9]*'
    count=$(second_dump "$ADVANCED" verifier-said | sed -n 's/^shown codes=\([0-9]*\)$/\1/p')
    adb shell "run-as $BASIC sh -c 'rm -f $lab/walked-*.png'" </dev/null
    for at in $(seq 1 "${count:-0}"); do
        adb exec-out run-as "$ADVANCED" cat "$lab/shown-$at.png" </dev/null >"$OUT/code.png"
        adb push "$OUT/code.png" /data/local/tmp/walk-code.png >/dev/null
        adb shell "cat /data/local/tmp/walk-code.png | run-as $BASIC sh -c 'cat > $lab/walked-$at.png'; rm -f /data/local/tmp/walk-code.png" </dev/null
    done
    rm -f "$OUT/code.png"
    PKG=$BASIC
    second_front "$BASIC"
    # From its digits to the page that reads, which alone takes the pictures; on the digits they were let go, and the walk took that page for the result.
    click second-to-reading
    begin; second_dump "$BASIC" verifier-pick walked >/dev/null; sleep 25
    tell tree
    sleep 2
    ! adb logcat -d -s DatapavanTree:I | tr -d '\r' | grep_whole -qE '([0-9] ){3}[0-9](, ([0-9] ){3}[0-9]){5}' || fail "Basic still shows its digits in the place of $1 in $locale"
    walk "$1"
}
walk_memory() {
    local at lab=files/verifier-lab DIGITS
    adb shell run-as "$BASIC" true </dev/null >/dev/null 2>&1 || fail "the debug build of $BASIC is not on the emulator"
    for at in "$BASIC" "$ADVANCED"; do
        profile_off "$at"
        adb shell cmd locale set-app-locales "$at" --locales "$locale"
        adb shell "run-as $at sh -c 'rm -rf $lab; mkdir -p $lab'" </dev/null
    done
    adb shell "run-as $BASIC touch $lab/test-answers-count $lab/unlocked-phones-count" </dev/null
    memory_says "$BASIC" verifier-forget-remembered 'forgotten true'
    memory_says "$ADVANCED" verifier-forget-recognisers 'forgotten true'
    memory_opens "$ADVANCED" checked
    begin; click second-to-list; walk second-list-none
    memory_opens "$BASIC" checking
    begin; click second-to-phones; walk second-phones-none
    memory_opens "$BASIC" checking
    begin; click second-go-on; sleep 4
    memory_digits
    memory_types
    walk second-digits-typed
    begin; click second-choose; sleep 4; walk second-choice
    begin; click second-recognise
    memory_reads second-result-first
    type_in second-name Maryam
    begin; click second-remember; sleep 4; walk second-remembered
    PKG=$ADVANCED; second_front "$ADVANCED"
    begin; click second-done; walk second-after-new
    memory_opens "$ADVANCED" checked
    begin; click second-to-list; walk second-list
    begin; click "second-forget-${DIGITS:4:2}"; walk second-list-question
    memory_opens "$BASIC" checking
    begin; click second-to-phones; walk second-phones
    begin; click second-phone-1; walk second-phone
    begin; click second-forget; walk second-phone-question

    memory_asks_again; memory_types
    begin; click second-answer; sleep 4; walk second-known
    begin; click second-as-known
    memory_reads second-no-change
    memory_asks_again; memory_types
    click second-answer; sleep 4
    begin; click second-as-new; walk second-new
    begin; click second-for-now
    memory_reads second-not-recognised
    memory_says "$BASIC" verifier-alter 'altered 1'
    memory_asks_again; memory_types
    click second-answer; sleep 4
    begin; click second-as-known
    memory_reads second-changed

    # With "Keep nothing on this phone" the same button leads to a page without a choice: why is heard after "Why?", and nothing of it before.
    memory_says "$ADVANCED" "verifier-keep-nothing on" 'keeps nothing true'
    memory_types
    begin; click second-choose; sleep 4; walk second-no-choice
    begin; click second-why; walk second-no-choice-why
    profile_off "$ADVANCED"

    memory_says "$BASIC" verifier-forget-remembered 'forgotten true'
    memory_says "$ADVANCED" verifier-forget-recognisers 'forgotten true'
    for at in "$BASIC" "$ADVANCED"; do
        adb shell "run-as $at rm -rf $lab" </dev/null
        adb shell cmd locale set-app-locales "$at" --locales en >/dev/null 2>&1 || true
    done
    PKG=$ADVANCED
}
talkback_on
for locale in ${WALK_LOCALES:-en fa ar}; do
    adb shell cmd locale set-app-locales "$PKG" --locales "$locale"
    if [ "${WALK_ONLY:-}" = setup ]; then
        walk_setup
        continue
    elif [ "${WALK_ONLY:-}" = new ]; then
        walk_new
        continue
    elif [ "${WALK_ONLY:-}" = network ]; then
        adb shell am force-stop "$PKG"
        walk_network
        continue
    elif [ "${WALK_ONLY:-}" = rest ]; then
        walk_rest
        continue
    elif [ "${WALK_ONLY:-}" = second ]; then
        walk_second
        continue
    elif [ "${WALK_ONLY:-}" = memory ]; then
        walk_memory
        continue
    elif [ "${WALK_ONLY:-}" = after ]; then
        walk_after
        continue
    elif [ -n "${WALK_PAGES:-}" ]; then
        for page in $WALK_PAGES; do walk_page "$page"; done
        continue
    fi
    adb shell am force-stop "$PKG"
    begin; start_activity "$AUDIT"; sleep 6; walk summary
    for tab in apps phone network; do begin; click "nav-$tab"; walk "$tab"; done
    begin; click settings; walk settings
    # The settings' pages, the strict review, the guided check, the journal, the phone's identity, the page on the number and the SIM and the one on a mistake of Datapavan's are opened directly (debug builds'
    # screen_for_tests): TalkBack keeps its focus in a list, so a list cannot be scrolled to the way in.
    for screen in settings:{data_sources,own_copy,privacy,licences,about} review journal identity number question wrong "check:$CHECKED"; do
        walk_page "$screen"
    done
    adb shell am force-stop "$PKG"
    begin; start_activity "$AUDIT"; sleep 6
    begin; click nav-apps
    begin; click app-row; walk app
    walk_page plan
    adb shell am force-stop "$PKG"
    walk_network
    begin; start_activity "$NETWORK" --activity-clear-top --ez now true; walk now
    # Opened again, so that the pause is at the top: the walk scrolled "Now" down.
    adb shell am force-stop "$PKG"
    start_activity "$NETWORK" --activity-clear-top --ez now true; sleep 4
    begin; click now-pause; walk now-paused
    walk_new
    walk_setup
    walk_rest
    walk_second
    # Its texts are in English alone until they are translated.
    [ "$locale" != en ] || walk_memory
done

# What a reader of the record looks for first.
python3 -I "$ROOT/scripts/talkback-check.py" "$OUT" | tee "$OUT/summary.txt"
