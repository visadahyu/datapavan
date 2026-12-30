#!/usr/bin/env bash
# Runs the app-state spike on the device of ANDROID_SERIAL, with both apps installed before (lab/app-state/build.sh), in some 80 s, and prints what
# lab/app-state/read.py makes of it. The record goes to the file named, default build/app-state/record-<API level>.txt.
#
# On a phone: never in a call, and only while its lock file is held by whoever runs this (research/LAB-PHONE-FIRST.md in the maintainer's notes).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
P=org.visadahyu.lab.appstate
ad() { adb shell "$@" </dev/null | tr -d '\r'; }
[ -n "${ANDROID_SERIAL:-}" ] || { echo "set ANDROID_SERIAL" >&2; exit 2; }
if ad dumpsys telephony.registry | grep 'mCallState=[12]' >/dev/null; then echo "a call: stopped" >&2; exit 1; fi
api=$(ad getprop ro.build.version.sdk)
OUT=${1:-$ROOT/build/app-state/record-$api.txt}
uid=$(ad cmd package list packages -U "$P.asked" | sed -n 's/.*uid://p')
[ -n "$uid" ] || { echo "$P.asked is not installed" >&2; exit 2; }
ad appops set "$P.asker" GET_USAGE_STATS allow
ad pm grant "$P.asked" android.permission.POST_NOTIFICATIONS 2>/dev/null >&2 || true
ad input keyevent KEYCODE_WAKEUP; ad wm dismiss-keyguard; ad am force-stop "$P.asked"; ad input keyevent KEYCODE_HOME
adb logcat -c </dev/null 2>/dev/null || true
step() { ad log -t AppState "step $1"; }
screen() { ad am start -n "$P.asked/$P.StateScreen" "$@" >/dev/null; }
home() { ad input keyevent KEYCODE_HOME; }

adb shell am instrument -w -e uid "$uid" -e seconds 72 "$P.asker/$P.Ask" </dev/null >/dev/null &
asking=$!
sleep 4
step cold; screen; sleep 4
step home; home; sleep 8
step warm; screen; sleep 3
step over; ad am start -n "$P.asker/$P.Over" >/dev/null; sleep 4; ad input keyevent KEYCODE_BACK; sleep 1
step shown; screen --es do shown; sleep 2
step shown-home; home; sleep 5
step unshown; screen --es do unshown; sleep 2
step unshown-home; home; sleep 4
step pip; screen --es do pip; sleep 5
step pip-ended; screen; sleep 1; ad am force-stop "$P.asked"; sleep 1
step bound; ad am start -n "$P.asker/$P.Binder" >/dev/null; sleep 4; ad input keyevent KEYCODE_BACK; home; sleep 2
step woken; ad am force-stop "$P.asked"; ad am broadcast --include-stopped-packages -n "$P.asked/$P.Woken" >/dev/null; sleep 3
step screen-off; screen; sleep 2; ad input keyevent KEYCODE_SLEEP; sleep 5
step screen-on; ad input keyevent KEYCODE_WAKEUP; ad wm dismiss-keyguard; sleep 3
step end; home
wait "$asking" || true
mkdir -p "$(dirname "$OUT")"
{ echo "Android API $api"; adb logcat -d -s AppState:I </dev/null | tr -d '\r' | sed -n 's/^.* AppState *: //p'; } >"$OUT"
ad am force-stop "$P.asked"; ad am force-stop "$P.asker"
python3 -I "$ROOT/lab/app-state/read.py" "$OUT"
