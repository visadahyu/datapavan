#!/usr/bin/env bash
# What Android's own wireless debugging lets the shell do for an expert tool (ADR 0032), on an emulator (ANDROID_SERIAL). It judges nothing and prints what it saw; the emulator is thrown away afterwards.
#   1. wireless debugging turned on by the shell: does it stay on, and on which port;
#   2. what stops it: Wi-Fi gone, turned off by the shell, a restart; and what Android offers to forget a paired key;
#   3. which preinstalled packages Android itself refuses to turn off for the user (`pm disable-user`), asked of each and undone at once;
#   4. what a package that is turned off looks like after a restart, one second and 25 seconds after it was turned off, and whether turning it on again gives back what was there;
#   5. whether what the shell started in the background outlives the session that started it, and adbd itself: the undoing of a change would have to.
# Nothing is installed and nothing is paired. So not seen here: whether an ordinary app reaches that port on the phone's own loopback address, which needs an app of ours.
#
#   lab/expert-tool/measure.sh
set -uo pipefail

SEEN=$(mktemp); trap 'rm -f "$SEEN"' EXIT
sh() { adb shell "$@" </dev/null 2>&1 | tr -d '\r'; }
case $(sh getprop ro.kernel.qemu)$(sh getprop ro.boot.qemu) in *1*) ;; *) echo "an emulator only: this turns preinstalled apps off" >&2; exit 2 ;; esac
booted() { adb wait-for-device </dev/null; for _ in $(seq 90); do [ "$(sh getprop sys.boot_completed)" = 1 ] && return 0; sleep 2; done; echo "FAIL: it did not come back"; exit 1; }
# The port as adbd holds it, read as root, which the emulator lends: the shell itself may not read Android's property for it.
wireless() { echo "setting $(sh settings get global adb_wifi_enabled), port '$(sh "su 0 getprop service.adb.tls.port")', for the shell '$(sh getprop service.adb.tls.port)'"; }

echo "Android $(sh getprop ro.build.version.release), $(sh getprop ro.build.fingerprint)"
echo "the shell: $(sh id | cut -c1-60)"

echo "== 1. wireless debugging"
if [ "$(sh getprop ro.build.version.sdk)" -lt 30 ]; then echo "Android 10 has none"; else
    echo "before: $(wireless)"
    sh settings put global adb_wifi_enabled 1; sleep 4; echo "turned on by the shell: $(wireless)"
    echo "on the screen: $(sh dumpsys window | grep -E 'mCurrentFocus' | tail -1)"
    port=$(sh getprop service.adb.tls.port)
    if [ -z "$port" ] || [ "$port" = 0 ]; then # Android asks about the network first: its "Allow" is the last button
        sh input keyevent 61 61 61 66; sleep 3; echo "after an answer by the keys: $(wireless)"
        sh settings put global adb_wifi_enabled 1; sleep 4; echo "once more: $(wireless)"
    fi
    echo "Android's own words for it: $(sh cmd adb help | head -12 | tr '\n' '|')"
    echo "what it keeps: $(sh dumpsys adb | tr '\n' '|' | cut -c1-700)"
    echo "== 2. what stops it"
    sh svc wifi disable; sleep 6; echo "Wi-Fi off: $(wireless)"; sh svc wifi enable; sleep 12; echo "Wi-Fi on again: $(wireless)"
    sh settings put global adb_wifi_enabled 1; sleep 4; echo "on: $(wireless)"
    sh settings put global adb_wifi_enabled 0; sleep 3; echo "turned off by the shell: $(wireless)"
    sh settings put global adb_wifi_enabled 1; sleep 3
fi

echo "== 3. which packages Android refuses to turn off"
# Left out, since the measurement itself stands on them: the screen, the shell, the settings, the permission controller and the network stack.
adb shell </dev/null 'for p in $(pm list packages -s -e | sed s/package://); do
    case $p in com.android.systemui|com.android.shell|com.android.providers.settings|com.android.permissioncontroller|com.google.android.permissioncontroller|com.android.networkstack*|com.google.android.networkstack*) echo "LEFT $p"; continue ;; esac
    a=$(pm disable-user --user 0 "$p" 2>&1 | tail -1)
    case $a in *disabled-user*) echo "OFF $p"; pm enable --user 0 "$p" >/dev/null 2>&1 ;; *) echo "REFUSED $p | $a" ;; esac
done' 2>&1 | tr -d '\r' >"$SEEN"
echo "turned off and on again: $(grep -c '^OFF' "$SEEN"); refused: $(grep -c '^REFUSED' "$SEEN"); not asked: $(grep -c '^LEFT' "$SEEN")"
grep '^REFUSED' "$SEEN" | cut -c1-260
echo "turned off without a word against it, among what a phone needs: $(grep -E '^OFF (android|com\.android\.(phone|providers\.telephony|settings|packageinstaller|inputmethod\..*|webview|launcher.*)|com\.google\.android\.(gms|webview|packageinstaller|inputmethod.*|apps\.nexuslauncher))$' "$SEEN" | tr '\n' ' ')"
echo "still off after its undoing: $(sh pm list packages -d | tr '\n' ' ')"

echo "== 4. one that is turned off, over a restart"
one=$(grep -oE '^OFF com\.(google\.android\.(apps\.maps|youtube|calendar|apps\.photos)|android\.(calendar|dreams\.basic|gallery3d))$' "$SEEN" | head -1 | cut -c5-)
[ -n "$one" ] || one=$(grep '^OFF' "$SEEN" | tail -1 | cut -c5-)
state() { sh dumpsys package "$one" | grep -E 'User 0:' | head -1 | grep -oE '(installed|hidden|suspended|stopped|enabled)=[a-z0-9]+' | tr '\n' ' '; sh dumpsys package "$one" | grep -E 'lastDisabledCaller' | head -1 | sed 's/^ *//'; }
granted() { sh dumpsys package "$one" | grep -cE 'granted=true'; }
echo "$one before: $(state), permissions granted: $(granted)"
sh pm disable-user --user 0 "$one"; echo "off: $(state)"
adb reboot </dev/null; sleep 5; booted; sleep 10
echo "after a restart at once: $(state)"; echo "wireless debugging after a restart: $(wireless)"
sh pm disable-user --user 0 "$one"; sleep 25
adb reboot </dev/null; sleep 5; booted; sleep 10
echo "after a restart 25 s later: $(state)"
echo "asked to start: $(sh monkey -p "$one" 1 | tail -1)"
sh pm enable --user 0 "$one"; echo "on again: $(state), permissions granted: $(granted)"
sh pm default-state --user 0 "$one"; echo "its state from the maker: $(state)"

echo "== 5. what outlives the session"
left() { sh "ls /data/local/tmp/expert-tool-$1 2>/dev/null | wc -l"; }
sh "rm -f /data/local/tmp/expert-tool-*"
sh "(sleep 12; touch /data/local/tmp/expert-tool-plain) >/dev/null 2>&1 &"
sh "setsid sh -c 'trap \"\" HUP; sleep 12; touch /data/local/tmp/expert-tool-own' >/dev/null 2>&1 </dev/null &"
sleep 20; echo "the session over, a child of the shell did its work: $(left plain); one in a session of its own: $(left own)"
sh "rm -f /data/local/tmp/expert-tool-*"
sh "setsid sh -c 'trap \"\" HUP; sleep 25; touch /data/local/tmp/expert-tool-own' >/dev/null 2>&1 </dev/null &"
sh "su 0 setprop ctl.restart adbd"; sleep 6; adb wait-for-device </dev/null; sleep 26
echo "adbd itself started anew meanwhile, it did its work: $(left own)"
sh "rm -f /data/local/tmp/expert-tool-*"
echo "END"
