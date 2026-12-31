#!/usr/bin/env bash
# Does Android start an app that was installed and never opened, so that it could send? On an emulator (ANDROID_SERIAL): the fixture beside this file is installed, and after each
# thing that happens to a phone the log says whether its process was started, and by what (am_proc_start, Android's own event). Nothing is judged: it prints one line a step.
# Then what an update, a removal that keeps the data, and archiving (Android 15) do to the first install time, by which a new app would be known.
#
#   lab/new-app/measure.sh [seconds to wait after each step, 40]
set -uo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/../.." || exit 1
PKG=org.visadahyu.datapavan.newapp
WAIT=${1:-40}
sh() { adb shell "$@" </dev/null 2>&1 | tr -d '\r'; }
# The two builds of lab/new-app/build.sh, each by its name.
first() { adb install build/new-app/new-app-1.apk </dev/null 2>&1 | tail -1; }
update() { adb install -r build/new-app/new-app-2.apk </dev/null 2>&1 | tail -1; }
state() { sh dumpsys package "$PKG" | grep -oE 'stopped=[a-z]+|notLaunched=[a-z]+|firstInstallTime=[0-9: -]+' | sort -u | tr '\n' ' '; }
clear_log() { adb logcat -b all -c </dev/null >/dev/null 2>&1; }
# What started its process since the log was cleared, and what its own code said.
told() {
    local starts said
    starts=$(adb logcat -b events -d </dev/null 2>/dev/null | grep am_proc_start | grep -F "$PKG" | sed 's/.*am_proc_start: *//' | tr '\r\n' '  ')
    said=$(adb logcat -d -s DatapavanNewApp:I </dev/null 2>/dev/null | grep -F 'DatapavanNewApp:' | sed 's/.*DatapavanNewApp: *//' | tr '\r\n' ' ,')
    echo "STEP $1 | started: ${starts:-no} | said: ${said:-nothing} | $(state)"
    # Android's own line of the start: for what it was. It does not name who asked (seen on 10, 12, 14 and 15).
    adb logcat -b system -d </dev/null 2>/dev/null | tr -d '\r' | grep -F "Start proc" | grep -F "$PKG" | sed 's/^.*Start proc/  Start proc/' | head -3
}
step() { # name, seconds, command...
    local name=$1 wait=$2; shift 2
    clear_log; "$@" >/dev/null 2>&1; sleep "$wait"; told "$name"
}
off_and_on() { sh input keyevent 223; sleep 5; sh input keyevent 224; sh wm dismiss-keyguard; }
booted() { adb wait-for-device </dev/null; for _ in $(seq 90); do [ "$(sh getprop sys.boot_completed)" = 1 ] && return 0; sleep 2; done; return 1; }

lab/new-app/build.sh >/dev/null || exit 1
echo "Android $(sh getprop ro.build.version.release), $(sh getprop ro.build.fingerprint)"
sh pm uninstall "$PKG" >/dev/null

echo "== never opened"
step "installed" "$WAIT" first
step "the screen off and on" 15 off_and_on
step "another time zone" 15 sh cmd alarm set-timezone Asia/Tokyo
step "updated in place" "$WAIT" update
clear_log; adb reboot </dev/null; sleep 5; booted || { echo "FAIL: it did not come back"; exit 1; }
sh wm dismiss-keyguard >/dev/null; sleep "$WAIT"; told "the phone restarted"
step "another app asks its provider" 10 sh content query --uri content://org.visadahyu.datapavan.newapp.asked/x
sh am kill "$PKG" >/dev/null; sleep 2
step "the time zone again, after that" 15 sh cmd alarm set-timezone Europe/Berlin

echo "== opened once, as the other side: what the same steps do then"
step "opened" 10 sh am start -W -n "$PKG/.NewAppMain"
sh input keyevent 3 >/dev/null; sleep 2; sh am kill "$PKG" >/dev/null; sleep 2
step "another time zone" 15 sh cmd alarm set-timezone Asia/Tokyo
step "updated in place" "$WAIT" update

echo "== installed again where a backup of it is kept, as on a new phone, and never opened"
sh bmgr enable true; sh settings put secure backup_auto_restore 1
sh bmgr transport "$(sh bmgr list transports | grep -oE '[a-z.]+/[A-Za-z.]*LocalTransport' | head -1)"
step "backed up" 15 sh bmgr backupnow "$PKG"
sh pm uninstall "$PKG"
step "installed again, its data given back" "$WAIT" first

echo "== the first install time"
echo "now: $(state)"; sleep 61
update; echo "after an update: $(state)"
sh pm uninstall -k "$PKG"; echo "removed, its data kept: $(state)"; update; echo "installed again: $(state)"
if [ "$(sh getprop ro.build.version.sdk)" -ge 35 ]; then
    sleep 61; echo "archive: $(sh pm archive "$PKG" | tail -1)"; echo "archived: $(state)"; echo "in the list without archived ones: $(sh pm list packages "$PKG")"
    update; echo "after: $(state)"
fi
sh pm uninstall "$PKG" >/dev/null
echo "END"
