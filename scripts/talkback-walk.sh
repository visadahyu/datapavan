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
# WALK_ONLY=network the network screen alone; WALK_PAGES="number settings:privacy" walks those of the audit's pages. Without it every screen is walked, the first two last.
#
# Needs ANDROID_SERIAL set to an emulator with TalkBack, Advanced's debug APK and build/speech-log/speech-log.apk
# (scripts/speech-log/build.sh). Every setting it changes is put back at the end.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT="${1:-$ROOT/build/talkback}"
PKG=org.visadahyu.datapavan.advanced
NETWORK=org.visadahyu.datapavan.network.MainActivity
SETUP=org.visadahyu.datapavan.network.setup.SetupActivity
GUIDE=org.visadahyu.datapavan.network.GuideActivity
SERVICE=org.visadahyu.datapavan.network.NetworkVpnService
# Advanced holds Basic's classes, so its audit's activity is named in full.
AUDIT=org.visadahyu.datapavan.MainActivity
TALKBACK=com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService
GESTURES=org.visadahyu.datapavan.speechlog/org.visadahyu.datapavan.speechlog.GestureService
ACTION=org.visadahyu.datapavan.speechlog.GESTURE
# The app whose guided check is walked: TalkBack itself, an accessibility service on every phone that has it.
CHECKED=com.google.android.marvin.talkback
APK="$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk"
LOG_APK="$ROOT/build/speech-log/speech-log.apk"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

fail() { echo "TALKBACK WALK FAILED: $*" >&2; exit 1; }
[ -n "${ANDROID_SERIAL:-}" ] || fail "set ANDROID_SERIAL to the emulator to walk"
is_emulator || fail "emulators only: it replaces the speech engine and turns on accessibility services"
adb shell pm path com.google.android.marvin.talkback | grep_whole -q . || fail "no TalkBack on this image (Google Play images have it)"
[ -f "$APK" ] && [ -f "$LOG_APK" ] || fail "build Advanced's debug APK and scripts/speech-log first"

old_tts=$(adb shell settings get secure tts_default_synth | tr -d '\r')
old_services=$(adb shell settings get secure enabled_accessibility_services | tr -d '\r')
old_enabled=$(adb shell settings get secure accessibility_enabled | tr -d '\r')
# The settings as they were: an emulator may carry accessibility services of its own.
put_back() {
    if [ "$2" = null ]; then adb shell settings delete secure "$1" >/dev/null 2>&1 || true
    else adb shell settings put secure "$1" "$2" >/dev/null 2>&1 || true; fi
}
restore() {
    put_back enabled_accessibility_services "$old_services"
    put_back accessibility_enabled "$old_enabled"
    put_back tts_default_synth "$old_tts"
    adb shell cmd locale set-app-locales "$PKG" --locales en >/dev/null 2>&1 || true
}
trap restore EXIT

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

talkback_on() {
    adb shell settings put secure enabled_accessibility_services "$TALKBACK:$GESTURES"
    adb shell settings put secure accessibility_enabled 1
    for _ in $(seq 1 20); do
        adb logcat -d -s DatapavanSpeech:I | grep_whole -q 'gestures ready' && break
        sleep 1
    done
    sleep 4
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
        printf '[Interface]\nPrivateKey = %s\nAddress = 10.66.0.2/32\n[Peer]\nPublicKey = %s\nEndpoint = 192.0.2.10:51820\nAllowedIPs = 0.0.0.0/0\n' "$(random_key)" "$(random_key)" |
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

# A day in the log for walk_setup's question: walk_new writes it; WALK_KEPT_DAY=yes says that one is there from a walk before.
kept_day=${WALK_KEPT_DAY:-}
# Longer than the others: past 80 items since 0.3.0's texts.
walk_network() { begin; start_activity "$NETWORK"; WALK_MAX=${WALK_MAX:-240} walk network-screen; }
# One of the audit's pages opened by itself, walked once it shows and not while the phone is still looked at: in the whole walk of 2026-12-29 four of the
# Persian ones were read too early.
walk_page() {
    local name=${1%%:*}
    [ "$name" != settings ] || name=settings-${1#*:}
    adb shell am force-stop "$PKG"
    begin
    if [ "$1" = plan ]; then start_w -a org.visadahyu.datapavan.action.OPEN_PLAN -f 0x1000c000 -n "$PKG/$AUDIT" >/dev/null
    else start_activity "$AUDIT" --es screen_for_tests "$1"; fi
    audited
    walk "$name"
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
done

# What a reader of the record looks for first.
python3 -I "$ROOT/scripts/talkback-check.py" "$OUT" | tee "$OUT/summary.txt"
