#!/usr/bin/env bash
# The reading of the screen in lab/sensor-log/run.sh (read_pages and what it uses) on a made-up device, no emulator: what it opens,
# where it gives up, and what it leaves as it was. The first run on an emulator (51775421164) opened a screen that Android refuses to
# adb's shell, threw Android's answer away and went down the launcher's list of apps for eight minutes a stage; and it read a command's
# answer through a `grep -q` that ended before the dump did, which under pipefail is a failure.
#
#   lab/sensor-log/test-pages.sh [path/to/run.sh]
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
sed -n '/^PAGES_LEFT=1$/,/^product_files()/p' "${1:-$HERE/run.sh}" | sed '$d' >"$WORK/pages.sh"
grep -q '^read_pages() {$' "$WORK/pages.sh" || { echo "test-pages.sh: run.sh's reading of the screen was not found" >&2; exit 1; }
ADVANCED=org.visadahyu.datapavan.advanced NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity FIX=org.visadahyu.lab.sensorfixture
KIND=emulator PRODUCT="$WORK/product" RUN=r1 SDK_INT=34 CALLER=5551234
# shellcheck source=/dev/null
. "$WORK/pages.sh"

say() { echo "$*" >>"$WORK/said"; }
sleep() { :; }
state() { cat "$WORK/$1"; }
put() { echo "$2" >"$WORK/$1"; }
# The device: which screen is in front and how far down it stands. Each screen has the elements that $WORK/screens gives it, a line
# "SCREEN PLACE TAG TEXT" each; the last place is its end. MODE is what goes wrong.
cat >"$WORK/screens" <<'S'
launcher 0 - Calendar
launcher 1 - Phone
launcher 2 - Settings
now 0 now Now
now 0 now-pause Pause
now 1 now-microphone Microphone
now 1 now-cameras Cameras
now 2 - Show traffic of
microphone 0 - Microphone
microphone 1 sensor-app Fixture
microphone 2 sensor-see-days See the days you keep
cameras 0 - Cameras
cameras 1 - No use
days 0 sensor-earlier Earlier
days 1 - Microphone
history 0 - Fixture
history 1 - Not in the VPN
setlock 0 lock-set-code Code
setlock 0 lock-set-again Again
setlock 0 lock-set-save Save
lock 0 lock-code Code
lock 0 lock-open Open
S
screen() {
    local front place tag text package=$ADVANCED top=100
    front=$(state front) place=$(state place)
    [ "$front" != launcher ] || package=com.example.launcher
    echo "<?xml version='1.0'?><hierarchy rotation=\"0\">"
    while read -r s p tag text; do
        [ "$s $p" = "$front $place" ] || continue
        [ "$MODE $tag" != "no-cameras now-cameras" ] || continue
        [ "$tag" != - ] || tag=""
        echo "<node text=\"$text\" resource-id=\"$tag\" package=\"$package\" bounds=\"[0,$top][1000,$((top + 100))]\">"
        [ "$tag" != sensor-app ] || [ "$MODE" = no-fixture ] || echo "<node text=\"Fixture · $FIX\" resource-id=\"\" package=\"$package\" bounds=\"[0,$top][1000,$((top + 50))]\" />"
        echo "</node>"
        top=$((top + 100))
    done <"$WORK/screens"
    echo "</hierarchy>"
}
to() { put front "$1"; put place 0; }
ad() {
    local y tag last all="$*"
    case "$*" in
        "shell uiautomator dump "*) screen >"$WORK/dump"; [ "$MODE" != no-dump ] || : >"$WORK/dump" ;;
        "shell cat /data/local/tmp/sensor-page.xml") cat "$WORK/dump" ;;
        "shell am start -f 0x10008000 -n $ADVANCED/$NETWORK_SCREEN --ez now true --ez screenshots_for_tests true")
            if [ "$MODE" = refused ]; then echo "java.lang.SecurityException: Permission Denial: starting Intent"; return 1; fi
            to now
            if [ "$MODE" = lost-once ] && [ ! -e "$WORK/lost" ]; then touch "$WORK/lost"; to launcher; fi
            [ "$MODE" != locked ] && [ "$MODE" != deaf-lock ] || { [ -e "$WORK/code" ] && to lock || to setlock; : >"$WORK/typed"; }
            ;;
        "shell input text 271828") echo "$(tail -n 1 "$WORK/taps")" >>"$WORK/typed" ;;
        "shell input keyevent KEYCODE_ESCAPE") ;;
        "shell am start "*) echo "test-pages.sh: opened another way: $*" >>"$WORK/wrong"; return 1 ;;
        "shell input keyevent KEYCODE_HOME") to launcher ;;
        "shell input swipe "*)
            echo swipe >>"$WORK/swipes"
            last=$(awk -v s="$(state front)" '$1 == s { n = $2 } END { print n }' "$WORK/screens")
            if [ "$5" -lt "$7" ]; then
                [ "$(state place)" -le 0 ] || put place $(($(state place) - 1))
            elif [ "$(state place)" -lt "$last" ]; then
                put place $(($(state place) + 1))
            fi
            case "$MODE $(state front)" in "gone microphone" | "gone-early now") to launcher ;; esac
            ;;
        "shell input tap "*)
            y=${*: -1}
            tag=$(awk -v s="$(state front)" -v p="$(state place)" -v skip="$([ "$MODE" != no-cameras ] || echo now-cameras)" -v y="$y" \
                '$1 == s && $2 == p && $3 != skip { n++; if (y > 100 * n && y < 100 * (n + 1)) print $3 }' "$WORK/screens")
            echo "$tag" >>"$WORK/taps"
            case $tag in now-microphone) to microphone ;; now-cameras) to cameras ;; sensor-app) to history ;; sensor-see-days) to days; [ "$MODE" != late-page ] || put place 1 ;;
                lock-set-save) [ "$(paste -sd ' ' "$WORK/typed")" != "lock-set-code lock-set-again" ] || { touch "$WORK/code"; to now; } ;;
                lock-open) [ "$(cat "$WORK/typed")" != lock-code ] || to now ;;
            esac
            [ "$MODE" != deaf-lock ] || [ "$tag" != lock-set-code ] || to launcher
            ;;
        "shell dumpsys activity activities")
            printf '  topResumedActivity=ActivityRecord{1 u0 %s}\r\n' "$(state front)"
            printf '  mKeyguardShowing=%s mAodShowing=false\r\n' "$([ -e "$WORK/keyguard" ] && echo true || echo false)"
            ;;
        "shell locksettings set-pin 2718") act "pin set" ;;
        "shell locksettings clear --old 2718") act "pin away" ;;
        "shell input keyevent KEYCODE_WAKEUP" | "shell wm dismiss-keyguard") ;;
        "shell input text 2718") [ "$MODE" = deaf-pin ] || touch "$WORK/pin-typed" ;;
        "shell input keyevent KEYCODE_ENTER") [ ! -e "$WORK/pin-typed" ] || { rm -f "$WORK/pin-typed" "$WORK/keyguard"; act unlocked; } ;;
        "shell wm size") echo "Physical size: 1000x2000" ;;
        "emu gsm "*) act "${all#emu gsm }" ;;
        "shell pm grant $ADVANCED android.permission.POST_NOTIFICATIONS") ;;
        # The answers' file, as the device's own shell writes it.
        "shell run-as $ADVANCED sh -c '"*) eval "sh -c $(sed "s#/data/data/$ADVANCED/no_backup#$WORK#" <<<"${all#*sh -c }")" && act "answers $(paste -sd ' ' "$WORK/setup")" ;;
        "shell dumpsys notification --noredact")
            act "list"
            printf '    NotificationRecord(0x1: pkg=com.example.other user=0 id=7302 tag=null)\r\n      theirs\r\n    NotificationRecord(0x2: pkg=%s user=0 id=7302 tag=null)\r\n      ours\r\n' "$ADVANCED"
            ;;
        "shell am force-stop com.android.settings" | "shell am force-stop $FIX" | "shell rm -f /data/local/tmp/sensor-page.xml") ;;
        *) echo "test-pages.sh: adb was asked for \"$*\"" >>"$WORK/wrong"; return 9 ;;
    esac
}
# A dump of the network part answers first and goes on for long, as the real one does.
net() {
    echo "$*" >>"$WORK/asked"
    case $1 in
        sensor-log) echo "sensor-now" ;;
        sensor-made-day) echo "sensor-made-day 3" ;;
        left-out-set) echo "left-out-set $2 $3" ;;
    esac
    head -c 300000 /dev/zero | tr '\0' 'x'
    echo
}

# What the run itself has for the cases, for the stage that records around calls: each is noted in its order, and the time goes on by itself.
act() { echo "$*" >>"$WORK/acts"; }
device_ms() { local now; now=$(($(cat "$WORK/clock" 2>/dev/null || echo 0) + 7000)); echo "$now" | tee "$WORK/clock"; }
fgs() { act "record $1"; }
wait_done() { act "done $1"; }
screen_off() { act off; touch "$WORK/keyguard"; }
screen_on() { act on; }
home() { to launcher; }
after_calls() { act "far from the last call"; }

failed=0
wrong() { echo "test-pages.sh: $1; it said: $(cat "$WORK/said" 2>/dev/null)" >&2; failed=1; }
# $1 the case, $2 the mode, $3 the status wanted, $4 a pattern of what is said ("" for nothing), $5 swipes at the most, then the command.
try() {
    local name=$1 status=0 want=$3 pattern=$4 most=$5 swipes
    MODE=$2
    shift 5
    rm -rf "${PRODUCT:?}"
    rm -f "$WORK"/{said,swipes,taps,asked,wrong}
    touch "$WORK"/{said,swipes,taps,asked}
    mkdir -p "$PRODUCT/pages"
    to launcher
    "$@" || status=$?
    swipes=$(grep -c swipe "$WORK/swipes" || true)
    [ "$status" = "$want" ] || wrong "$name: status $status, not $want"
    [ "$swipes" -le "$most" ] || wrong "$name: $swipes swipes, more than $most"
    [ ! -s "$WORK/wrong" ] || wrong "$name: $(cat "$WORK/wrong")"
    if [ -z "$pattern" ]; then [ ! -s "$WORK/said" ] || wrong "$name: something was said"; else grep -qE -- "$pattern" "$WORK/said" || wrong "$name: not said: $pattern"; fi
}
holds() { [ -s "$PRODUCT/pages/$1" ] || wrong "$name_now: no $1"; }
dumps() { local n; n=$(find "$PRODUCT/pages/$1" -name '*.xml' 2>/dev/null | wc -l); [ "$n" = "$2" ] || wrong "$name_now: $1 has $n dumps, not $2"; }

name_now="a stage read whole"
try "$name_now" plain 0 "" 12 pages_of run
dumps run/now 3; dumps run/microphone 3; dumps run/cameras 2; holds run/before.txt; holds run/after.txt; holds run/ahead.txt
[ "$(paste -sd ' ' "$WORK/taps")" = "now-pause now-microphone now-cameras" ] || wrong "$name_now: tapped $(paste -sd ' ' "$WORK/taps")"
name_now="Android refuses the screen"
try "$name_now" refused 1 '^"Now" did not open \(java.lang.SecurityException: Permission Denial' 0 pages_of run
grep -q '^Datapavan is not in front ("Now"): ActivityRecord{1 u0 launcher}$' "$WORK/said" || wrong "$name_now: what is in front is not said"
holds run/after.txt
name_now="the first start brings the launcher"
rm -f "$WORK/lost"
try "$name_now" lost-once 0 '^asked for once more$' 12 pages_of run
dumps run/now 3; dumps run/microphone 3; dumps run/cameras 2
name_now="another app comes to the front"
try "$name_now" gone 1 '^Datapavan is not in front \(run/microphone\): ActivityRecord\{1 u0 launcher\}$' 8 pages_of run
dumps run/cameras 2
name_now="another app comes to the front before the page is found"
try "$name_now" gone-early 1 '^Datapavan is not in front \(now-microphone\): ActivityRecord\{1 u0 launcher\}$' 3 pages_of run
name_now="an element that is not there"
try "$name_now" no-cameras 1 '^no now-cameras on the screen$' 17 pages_of run
dumps run/now 3; dumps run/microphone 3; holds none-now-cameras.xml
name_now="no dump"
try "$name_now" no-dump 1 '^the screen gave no dump, five times$' 0 pages_of run
name_now="behind the lock's code"
rm -f "$WORK/code"
try "$name_now" locked 0 "" 12 pages_of run
dumps run/now 3; dumps run/microphone 3; dumps run/cameras 2
[ "$(paste -sd ' ' "$WORK/taps")" = "lock-set-code lock-set-again lock-set-save now-pause lock-code lock-open now-microphone lock-code lock-open now-cameras" ] ||
    wrong "$name_now: tapped $(paste -sd ' ' "$WORK/taps")"
name_now="a lock that does not take its code"
rm -f "$WORK/code"
try "$name_now" deaf-lock 1 '^the lock did not take its code$' 0 pages_of run
name_now="the made-up day"
try "$name_now" plain 0 "" 6 kept_pages
[ "$(paste -sd ' ' "$WORK/taps")" = "now-microphone sensor-see-days sensor-earlier sensor-earlier" ] || wrong "$name_now: tapped $(paste -sd ' ' "$WORK/taps")"
name_now="the made-up day, its page opened late"
try "$name_now" late-page 0 "" 9 kept_pages
[ "$(paste -sd ' ' "$WORK/taps")" = "now-microphone sensor-see-days sensor-earlier sensor-earlier" ] || wrong "$name_now: tapped $(paste -sd ' ' "$WORK/taps")"
name_now="the app left out"
try "$name_now" plain 0 "" 5 left_out_pages
dumps left/history 2
[ "$(paste -sd ';' "$WORK/asked")" = "left-out-set $FIX on now;left-out-set $FIX off now" ] || wrong "$name_now: asked $(cat "$WORK/asked")"
name_now="the app left out is in no list"
try "$name_now" no-fixture 1 "^no app of the fixture's in a list on the screen$" 10 left_out_pages
[ "$(tail -n 1 "$WORK/asked")" = "left-out-set $FIX off now" ] || wrong "$name_now: it was not taken back in"
# Outside the app: the choices as the checklist writes them, a look at "Now", then each recording with its call between the screen's going off
# and its coming on, and Android's list, of Datapavan's own notifications alone, only once it is on again.
name_now="what shows outside the app"
rm -f "$WORK"/{acts,clock}
try "$name_now" plain 0 "" 8 outside_pages
call="call 5551234;accept 5551234;off;cancel 5551234"
[ "$(paste -sd ';' "$WORK/acts")" = "pin set;answers seen=what,profile,retention,tool,start summary=on sensors=on events=on;far from the last call;list;record through;off;$call;done through;unlocked;list;list;record cut;off;$call;done cut;unlocked;list;record begun;off;$call;done begun;unlocked;list;list;answers seen=what,profile,retention,tool,start summary=off;pin away" ] ||
    wrong "$name_now: $(paste -sd ';' "$WORK/acts")"
for file in clean through tick cut begun seen; do
    holds "outside/$file.txt"
    grep -q ours "$PRODUCT/pages/outside/$file.txt" && ! grep -q theirs "$PRODUCT/pages/outside/$file.txt" || wrong "$name_now: $file has not Datapavan's own alone"
done
[ "$(cut -d ' ' -f 1,2 "$PRODUCT/pages/outside/marks.txt" | paste -sd ';')" = "call through;call cut;call begun" ] || wrong "$name_now: the calls are not marked"
holds outside/after.txt
name_now="a phone that does not take its PIN, which is taken away all the same"
rm -f "$WORK"/{acts,clock,keyguard}
try "$name_now" deaf-pin 1 '^the phone did not take its PIN$' 8 outside_pages
[ "$(tail -n 1 "$WORK/acts")" = "pin away" ] || wrong "$name_now: $(paste -sd ';' "$WORK/acts")"
rm -f "$WORK/keyguard"
# What records comes before the log's clock is set on.
order=$(sed -n '/^read_pages() {$/,/^}$/p' "$WORK/pages.sh" | grep -oE '(pieces|outside|work)_pages|ahead_by [0-9]+' | paste -sd ' ')
[ "$order" = "pieces_pages outside_pages work_pages ahead_by 3660000 ahead_by 18000000 ahead_by 90000000" ] || wrong "the stages' order: $order"
[ "$failed" = 0 ] || { echo "test-pages.sh: FAILED" >&2; exit 1; }
echo "test-pages.sh: passed"
