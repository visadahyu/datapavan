#!/usr/bin/env bash
# The three ways in with "Keep nothing on this phone" on (ADR 0047, "As built", 2027-01-01). Until then a configuration could not be added with it
# on: Android's documents screen stands in Advanced's own task, and the lock that closed as the network screen left for it ended that task (run
# 53154274473, Android 12 and 15). From an empty store, on the audit's screen as a user has it, with the tunnel running:
#   a. the documents screen stays, with the lock closed beneath it; Home from it leaves it where it was; the file picked there, the code is asked
#      first, with no word of a file, also once the phone was turned and the page made anew; a wrong code says none either; the right one brings the
#      confirmation;
#   b. a picture, by the same way where Android's screen covers the page whole, and by the picker's sheet, which covers it in part: the lock is
#      open beneath that one until the user leaves;
#   c. a photo, where the emulator has a camera, as Android's camera service says;
#   d. the screen turned off ends every task, with Android's screen on top and with a file waiting for the code. What comes after the code is a new
#      page's, so that this shows the end of the tasks; that a page which lives on forgets the request is AskedTest's and AskedWiringTest's;
#   e. Home from the code with a file waiting ends everything too;
#   f. the network process ended while the documents screen stands: the file is not taken, and the page says so after the code;
#   g. the switch turned on while the documents screen stands ends both;
#   h. from Android 14 on, the screen turned off with the VPN off, where Android may tell the network part only later: what stands then is said, and a
#      file that is picked there must not be taken.
# The phone has a PIN meanwhile, as such a user's has: with the setting on, a configuration is kept under a key that needs an unlocked phone, and
# Android 12 to 14 make none without a screen lock (verify-wireguard-import.sh, step 5b). On Android 12 the PIN comes only after a first try without one, whose refusal has to
# say so. The panic app's lock and a wipe end every task by one call (ScreenProtection.finishTasks);
# verify-profile.sh has them, with no screen of Android's on top.
#
# It needs no WireGuard server: that a configuration's tunnel carries an app is verify-wireguard-import.sh's, as the ways in without the setting are.
#
#   scripts/verify-import-locked.sh [path/to/Datapavan-Advanced-debug.apk]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="${1:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
PKG=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
WORKLOAD=org.visadahyu.datapavan.workload
CAMERA_SHUTTER=com.android.camera2:id/shutter_button
CAMERA_DONE=com.android.camera2:id/done_button
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

is_emulator || { echo "verify-import-locked.sh runs on an emulator only" >&2; exit 2; }
HOST=10.0.2.2
WORK="$(mktemp -d)"
# The dumps of tap_tag's searches that found nothing, which a failure keeps (adb-ui.sh's keep_evidence).
CHECK_DUMPS=$WORK/dumps
mkdir "$CHECK_DUMPS"
PIN=""

cleanup() {
    [ -z "$PIN" ] || adb shell locksettings clear --old "$PIN" >/dev/null 2>&1 || true
    adb shell "rm -f /sdcard/Download/wg-import-one.conf /sdcard/Pictures/wg-import-two-*.png" >/dev/null 2>&1 || true
    adb shell "content delete --uri content://media/external/file --where \"_display_name LIKE 'wg-import-%'\"" >/dev/null 2>&1 || true
    adb emu virtualscene-image wall >/dev/null 2>&1 || true
    adb shell pm clear "$PKG" >/dev/null 2>&1 || true
    adb uninstall "$WORKLOAD" >/dev/null 2>&1 || true
    rm -rf "$WORK"
}
check_evidence_on cleanup
# shellcheck source=scripts/import-ui.sh
. "$ROOT/scripts/import-ui.sh"
fail() {
    check_failed "$*"
    echo "LOCKED IMPORT CHECK FAILED: $*" >&2
    echo "The last tap: ${LAST_TAP:-none}" >&2
    echo "the network part's store and tunnels:" >&2
    grep -E '^ *tunnel' <<<"$(dump tunnel-store)" >&2 || true
    echo "On screen:" >&2
    screen_text | grep -o 'text="[^"]\+"' | head -30 >&2 || true
    adb logcat -d -b crash 2>/dev/null | tail -30 >&2 || true
    exit 1
}

LOCK_CODE=482913
types() { tap_id "$1" && sleep 1 && adb shell input text "$2" </dev/null && sleep 1 && keyboard_away; }
gives_code() { within 15 has_id lock-code && types lock-code "$1" && tap_id lock-open; }
opens_lock() { gives_code "$LOCK_CODE" && within 20 gone_id lock-code; }
# The network screen with the lock open, the code given where it is asked.
unlocked_screen() {
    network_screen
    if within 3 has_id lock-code; then opens_lock || fail "the right code did not open the network screen"; fi
    scroll_to_top
}
lock_closed() { [ "$(sed -n 's/^ *profile-lock //p' <<<"$(dump profile-state)" | cut -d' ' -f4)" = false ]; }
# What the page was read as at its last leaves, in the debug builds' own words.
leaves_said() { tag_log DatapavanLeave | tail -3 | paste -sd';' -; }
# Whether the screen in front is another app's than Advanced and the home screen: Android's for a file or a picture, whatever its package (a picker can
# come with Google Play services), or the camera's. The home screen's package is read from the home screen.
androids_screen() {
    local front
    front=$(resumed_and_focused | sed -n 1p)
    case ${front%%/*} in "" | none | "$PKG" | "$HOME_PKG") return 1 ;; esac
}
# It is in front, and Advanced's screens are still beneath it.
androids_screen_stands() { androids_screen && ! no_screen_listed "$PKG"; }
# Nothing of Advanced's is left on any task, nor what stood on top of one.
# Asked for 25 s at each place: where the audit's process is frozen, Android waits 10 s for its screen to end before it takes the record away
# (run 53179830781, Android 14: every screen was finished 15 ms after the page's leave, the last record went 9 s later).
all_ended() { no_screen_listed "$PKG" && ! androids_screen; }
# The code's page says nothing of what was chosen, by name or in words.
nothing_told() {
    local text
    text=$(screen_text)
    [ -n "$text" ] && ! grep -qiE 'wg-import|tunnel-confirm|tunnel-message|your choice|WireGuard|QR' <<<"$text"
}
code_or_confirmation() { has_id lock-code || has_id tunnel-confirm; }
# After the right code, no confirmation, which would take the whole screen, and no photo's file: nothing of what was chosen before.
nothing_waits() {
    unlocked_screen
    sleep 3
    gone_id tunnel-confirm && no_capture
}
# The screen turned off and on, and the phone unlocked as its user does.
off_and_unlocked() {
    adb shell input keyevent KEYCODE_SLEEP </dev/null
    sleep 3
    unlock_by_pin "$PIN" || fail "the phone's keyguard stayed after its PIN (it shows, it is on its way out: $(keyguard_state))"
}
# What Android's list of recent tasks holds of Advanced: whether its task is still marked as left out of it, and whether the part Android calls
# visible, where the version prints one, names it. Said, not judged.
recents_said() {
    local recents visible
    recents=$(adb shell dumpsys activity recents </dev/null | tr -d '\r')
    visible=$(sed -n '/Visible recent tasks/,$p' <<<"$recents")
    echo "measure: $1, Advanced's task is $(in_recents "$PKG" && echo "NOT left out of" || echo "left out of") Android's recent tasks; among those Android calls visible it is $(
        if [ -z "$visible" ]; then echo "not said"; elif grep -qF "$PKG" <<<"$visible"; then echo "listed"; else echo "not listed"; fi)"
    # Which of its tasks, with the flags of each: 0x00800000 is the mark that leaves one out.
    grep -E "Recent #[0-9]+:|intent=\{" <<<"$recents" | grep -B1 -F "cmp=$PKG/" | sed 's/^ */    /' | cut -c1-200 | head -8 || true
}
opens_files() { opens_picker tunnel-add-file || fail "$1: the network screen's button for a file opened nothing in three taps"; }
picks_file() {
    opens_files "$1"
    pick_file
    within 15 has_id lock-code || fail "$1: the code was not asked after the file was picked ($(leaves_said))"
}

zxing_jar
"$ROOT/scripts/workload-app/build.sh" >/dev/null
run_mark=$(log_mark)
adb install -r "$APK" >/dev/null
adb uninstall "$WORKLOAD" >/dev/null 2>&1 || true
adb install "$ROOT/build/workload-app/workload-app.apk" >/dev/null
# Two configurations whose keys and server are made up: nothing here asks whether their tunnels answer, only whether they are added.
key() { head -c 32 /dev/urandom | base64 -w 0; }
config "$(key)" 10.77.0.2 fd77::2 51820 "$(key)" "IncludedApplications = $WORKLOAD" >"$WORK/wg-import-one.conf"
file_put
config "$(key)" 10.77.0.4 fd77::4 51821 "$(key)" "MTU = 1380" >"$WORK/two.conf"
picture_put
adb emu virtualscene-image wall "$WORK/$PICTURE" >/dev/null 2>&1 || true
# Whether the phone has a camera: where it has, its screen has to come and to stay (c).
camera_there=$(adb shell dumpsys media.camera </dev/null 2>/dev/null | tr -d '\r' | sed -n 's/^ *Number of camera devices: \([0-9]*\).*/\1/p' | head -1)
echo "  note: Android's camera service counts ${camera_there:-an unknown number of} cameras"
[ "$camera_there" != 0 ] || camera_there=""
clear_data "$PKG" || fail "the data of $PKG was not cleared"
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
sdk_below 37 || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK </dev/null
adb shell cmd locale set-app-locales "$PKG" --locales en >/dev/null 2>&1 </dev/null || true
adb shell input keyevent KEYCODE_HOME </dev/null
sleep 2
HOME_PKG=$(resumed_and_focused | sed -n 1p)
HOME_PKG=${HOME_PKG%%/*}
case $HOME_PKG in "" | none | "$PKG") fail "the home screen could not be read: '$HOME_PKG'" ;; esac
phone_gets_pin() {
    PIN=4927
    adb shell locksettings set-pin "$PIN" >/dev/null </dev/null
}
lockless=""
if ! sdk_below 31 && sdk_below 33; then lockless=1; else phone_gets_pin; fi
setup_done "$PKG"
adb shell run-as "$PKG" sh -c "'printf on > /data/data/$PKG/no_backup/profile'" </dev/null
clear_log
# As the app's icon starts it, which also brings its task back as it was left.
by_icon() { start_w -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$PKG/org.visadahyu.datapavan.MainActivity" >/dev/null; }
by_icon
within 60 has_id nav-summary || fail "the audit did not open with the setting on"
start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
within 20 vpn_up || fail "the tunnel did not come up with the setting on: $VPN_READ"
within 15 has_id lock-set-code || fail "with the setting on and no code, the network screen asks for none"
types lock-set-code "$LOCK_CODE" && types lock-set-again "$LOCK_CODE" && tap_id lock-set-save || fail "the code could not be set"
within 20 gone_id lock-set-code || fail "the code was not set"

# a.
unlocked_screen
opens_files "with the setting on"
sleep 5
androids_screen_stands || fail "with the setting on, the documents screen did not stay: $(resumed_and_focused | paste -sd' ' -) ($(leaves_said))"
lock_closed || fail "the lock is open while the documents screen stands"
recents_said "with the documents screen in front"
adb shell input keyevent KEYCODE_HOME </dev/null
sleep 3
! no_screen_listed "$PKG" || fail "Home from the documents screen ended Advanced's task: the record says that it lies behind until the screen turns off"
lock_closed || fail "the lock is open after Home from the documents screen"
recents_said "after Home from the documents screen"
by_icon
within 10 androids_screen_stands || fail "the app's icon did not bring the documents screen back: $(resumed_and_focused | paste -sd' ' -)"
pick_file
within 15 has_id lock-code || fail "the code is not asked after the file was picked ($(leaves_said))"
nothing_told || fail "before the code, the page tells of what was chosen"
# The page made anew at the code, by a turn of the phone and back: the file waits on, and nothing tells of it.
adb shell settings put system accelerometer_rotation 0 </dev/null
adb shell settings put system user_rotation 1 </dev/null
sleep 2
within 15 has_id lock-code && nothing_told || { restore_display; fail "turned at the code, the page does not ask for it, or tells of what was chosen"; }
restore_display
sleep 2
within 15 has_id lock-code || fail "turned back at the code, the page does not ask for it"
gives_code 000000 || fail "the wrong code could not be typed"
within 10 has_id lock-said || fail "the wrong code was not refused"
nothing_told || fail "after a wrong code, the page tells of what was chosen"
opens_lock || fail "the right code did not open the network screen"
within 25 has_id tunnel-confirm || fail "with the setting on, no confirmation after the file was picked and the code given ($(leaves_said))"
grep -q 'text="wg-import-one"' <<<"$(screen_text)" || fail "the confirmation is not the picked file's"
if [ -n "$lockless" ]; then
    save_confirmation
    scroll_to "Not saved. This phone has no screen lock" || fail "on a phone with no screen lock, the refusal to save does not say so"
    echo "ok: with the setting on and no screen lock on the phone, nothing was saved, and the page said why"
    phone_gets_pin
    unlocked_screen
    picks_file "once the phone has a PIN"
    opens_lock || fail "the right code did not open the network screen once the phone has a PIN"
    within 25 has_id tunnel-confirm || fail "no confirmation once the phone has a PIN ($(leaves_said))"
fi
save_confirmation
within 15 store_has 1 "^tunnel-slot 1 default - name known set routes 1$" || fail "with the setting on, the configuration is not kept and set: $(store_line 1)"
echo "ok: with the setting on, a file picked on the documents screen, after Home and back, waited through a turn of the phone for the right code, told nothing before it, and was added"

# b.
unlocked_screen
opens_picker tunnel-add-picture || fail "with the setting on, the picture's button opened nothing in three taps"
within 20 picker_opened || fail "with the setting on, the picture's button opened no picker"
sleep 5
androids_screen_stands || fail "with the setting on, the picture's screen did not stay ($(leaves_said))"
case $picker in
    *documentsui) lock_closed || fail "the lock is open while the documents screen stands for a picture" ;;
    *)
        # The picker's sheet covers the page in part, so the page leaves only at Home, and Home ends everything where Android says that the page's
        # task left the screen (Android 12L and later; before, as after Home from the documents screen).
        adb shell input keyevent KEYCODE_HOME </dev/null
        if sdk_below 32; then
            sleep 3
            echo "  note: after Home from the picker on this version, Advanced's task is $(no_screen_listed "$PKG" && echo ended || echo "still there")"
        else
            within 25 all_ended || fail "Home from the photo picker did not end Advanced's tasks ($(leaves_said))"
        fi
        unlocked_screen
        opens_picker tunnel-add-picture || fail "the picture's button opened nothing the second time"
        within 20 picker_opened || fail "the picture's button opened no picker the second time"
        ;;
esac
pick_picture
within 30 code_or_confirmation || fail "after the picture was picked, neither the code nor the confirmation ($(leaves_said))"
case $picker in
    *documentsui) has_id lock-code || fail "the documents screen covered the page whole, and the code is not asked after the picture ($(leaves_said))" ;;
esac
if has_id lock-code; then
    nothing_told || fail "before the code, the page tells of the picture"
    opens_lock || fail "the right code did not open the network screen after the picture"
fi
within 30 has_id tunnel-confirm || fail "with the setting on, no confirmation after the picture was picked ($(leaves_said))"
confirmation_end && swipe_up && has_id tunnel-cancel && tap_dumped_id tunnel-cancel || fail "the picture's confirmation could not be cancelled"
echo "ok: with the setting on, a picture picked on $picker came to its confirmation"

# c.
unlocked_screen
tap_tag tunnel-add-camera || fail "with the setting on, the network screen has no way to take a photo"
if within 15 has_id "$CAMERA_SHUTTER"; then
    sleep 3
    androids_screen_stands || fail "with the setting on, the camera's screen did not stay ($(leaves_said))"
    [ -n "$(capture_left)" ] || fail "no file waits for the camera's photo"
    tap_dumped_id "$CAMERA_SHUTTER"
    within 15 has_id "$CAMERA_DONE" || fail "the camera did not offer its photo"
    tap_dumped_id "$CAMERA_DONE"
    within 15 has_id lock-code || fail "the code is not asked after the photo ($(leaves_said))"
    nothing_told || fail "before the code, the page tells of the photo"
    opens_lock || fail "the right code did not open the network screen after the photo"
    within 30 confirmation_or_refusal || fail "with the setting on, the camera's photo was not read after the code"
    if has_id tunnel-confirm; then confirmation_end && swipe_up && has_id tunnel-cancel && tap_dumped_id tunnel-cancel; fi
    echo "ok: with the setting on, the camera's photo was read after the code"
else
    [ -z "$camera_there" ] || fail "with the setting on, the camera's screen did not come or did not stay, and the emulator has a camera ($(leaves_said))"
    echo "SKIPPED the camera's photo with the setting on: this emulator has no camera (CI's run with -camera-back none); that its file goes is checked"
    adb shell input keyevent KEYCODE_BACK </dev/null
    sleep 2
    unlocked_screen
fi
within 10 no_capture || fail "with the setting on, the camera's photo was not deleted: $(capture_left)"

# d.
unlocked_screen
opens_files "before the screen turns off"
sleep 3
androids_screen_stands || fail "the documents screen did not stay before the screen's turning off ($(leaves_said))"
off_and_unlocked
within 20 all_ended || fail "the screen's turning off did not end Advanced's tasks with the documents screen on top: $(resumed_and_focused | paste -sd' ' -)"
nothing_waits || fail "after the screen turned off on the documents screen, something of the request is still there"
picks_file "before the screen turns off at the code"
off_and_unlocked
within 20 all_ended || fail "the screen's turning off did not end Advanced's tasks with a file waiting for the code"
nothing_waits || fail "a file chosen before the screen turned off came after the code"
echo "ok: the screen's turning off ended everything, with the documents screen on top and with a file waiting for the code, and the code then brought nothing"

# e.
picks_file "before Home at the code"
adb shell input keyevent KEYCODE_HOME </dev/null
within 25 all_ended || fail "Home at the code, with a file waiting, did not end Advanced's tasks ($(leaves_said))"
nothing_waits || fail "a file chosen before Home at the code came after it"
echo "ok: Home at the code ended everything, and the file did not come after it"

# f.
opens_files "before the network process ends"
sleep 3
end_network_process "$PKG" || fail "the network process could not be ended"
within 30 vpn_up || fail "the tunnel did not come back after its process ended: $VPN_READ"
androids_screen_stands || fail "the documents screen did not outlive the network process"
pick_file
within 20 has_id lock-code || fail "after the process ended, the page made anew does not ask for the code"
nothing_told || fail "before the code, the page made anew tells of what was chosen"
opens_lock || fail "the right code did not open the page made anew"
scroll_to "Android closed Datapavan while you were choosing" || fail "the page made anew does not say that the choice was not kept"
! has_id tunnel-confirm || fail "a file chosen for a process that had ended was taken"
echo "ok: the network process ended while the documents screen stood, the file was not taken, and the page said so after the code"

# g.
profile_while_running "$PKG" off || fail "the setting could not be turned off"
unlocked_screen
opens_files "before the setting is turned on"
sleep 3
# As the switch itself does it: its file, then a broadcast to each process's receiver. These are not exported, so a shell reaches them as root alone,
# which the userdebug images have; elsewhere the debug builds' dump stands in for the network part's.
switch_on() {
    local to sent=0
    adb shell run-as "$PKG" sh -c "'printf on > /data/data/$PKG/no_backup/profile'" </dev/null
    for to in org.visadahyu.datapavan.ProfileReceiver org.visadahyu.datapavan.network.ProfileReceiver; do
        ! grep -q "Broadcast completed" <<<"$(adb shell su 0 am broadcast --user 0 -a org.visadahyu.datapavan.profile.APPLY -n "$PKG/$to" </dev/null 2>&1)" ||
            sent=$((sent + 1))
    done
    how="its receivers"
    [ "$sent" = 2 ] || { how="the debug builds' dump, with no root shell here"; profile_while_running "$PKG" on; }
}
switch_on || fail "the setting could not be turned on"
within 25 all_ended || fail "the setting turned on did not end the documents screen and its task: $(resumed_and_focused | paste -sd' ' -)"
nothing_waits || fail "a request made before the setting was turned on is still there"
recents_said "at the end"
echo "ok: the setting turned on while the documents screen stood, by $how, ended both"

# h. With the VPN off, Android 14 and later hold the screen-off for a process they keep cached, until it is active again (verify-profile.sh, 3b). Two
# looks: right after the leave, while the network part's process was the last one in use; and once Android froze it, after the user looked into another
# app and came back by the icon. Settings' task is made first and only brought back then, since under the profile Android ends a hidden task of
# Advanced's where another is added. Nothing here dumps the app's own services, which would lift the freezer. What is seen is said ("saw:"); only a
# file that is taken, or shown, fails.
NETWORK_PROCESS=$PKG:network
settings_in_front() { adb shell am start -a android.settings.SETTINGS </dev/null >/dev/null 2>&1; sleep 2; }
after_screen_off() {
    local held code="the code was not asked"
    sleep 3
    held=$(held_screen_broadcasts "$PKG" | paste -sd, -) || held="not read"
    if ! androids_screen_stands; then
        echo "saw: $1, everything of Advanced's had ended once the phone was unlocked again (Android holds for it: ${held:-nothing})"
        return 0
    fi
    echo "saw: $1, Android's screen still stood once the phone was unlocked again (Android holds for Advanced: ${held:-nothing})"
    pick_file
    if within 10 has_id lock-code; then
        code="the code was asked"
        nothing_told || fail "$1, the page at the code tells of the file"
        if opens_lock; then code="the code was asked and opened the page"; fi
    fi
    ! within 20 has_id tunnel-confirm || fail "$1, a file picked after the screen had been off was taken"
    echo "saw: $1, a file picked there was not taken: $code; in front after it: $(resumed_and_focused | sed -n 1p)"
}
if sdk_below 34; then
    echo "NOT RUN on this Android: the screen-off with the VPN off, which Android holds for a cached process from Android 14 on"
else
    settings_in_front
    adb shell input keyevent KEYCODE_HOME </dev/null
    sleep 1
    by_icon
    start_w -n "$PKG/$NETWORK_SCREEN" --ez stop true >/dev/null
    within 20 vpn_is_down "$PKG" || fail "the tunnel did not stop: $VPN_READ"
    unlocked_screen
    opens_files "with the VPN off"
    sleep 3
    androids_screen_stands || fail "with the VPN off, the documents screen did not stay"
    off_and_unlocked
    after_screen_off "with the VPN off, right after the leave"
    adb shell input keyevent KEYCODE_HOME </dev/null
    sleep 1
    by_icon
    unlocked_screen
    opens_files "with the VPN off, a second time"
    sleep 3
    settings_in_front
    by_icon
    if ! within 10 androids_screen_stands; then
        echo "  note: Android ended Advanced's task while Settings was in front; the documents screen is opened again, and not left"
        unlocked_screen
        opens_files "with the VPN off, a third time"
        sleep 3
    fi
    pid=$(adb shell pidof "$NETWORK_PROCESS" </dev/null | tr -d '\r' || true)
    if [ -z "$pid" ]; then state="with no network process"; elif within 100 frozen "$pid"; then state="with the network process frozen"; else
        state="with the network process not frozen within 100 s"; fi
    off_and_unlocked
    after_screen_off "with the VPN off, $state"
fi
adb shell locksettings clear --old "$PIN" >/dev/null </dev/null && PIN=""
no_crash_since "$run_mark" || fail "$(crash_said $? verify-import-locked.sh "$PKG")"
echo "ok: no crash"

echo "== the import with \"Keep nothing on this phone\" on checked on the emulator"
