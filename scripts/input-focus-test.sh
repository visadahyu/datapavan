#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Holds adb-ui.sh's readings of Android's focus record to the lines Android wrote in CI runs of December 2026
# (docs/ci-flakes.md), with no device: focus_waits, which says that the screen in front waits for Android's input and for how
# long, focus_quiet, by which a check knows after a restart that the home screen has settled, and what wait_for_input does.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

failed=0
# is NAME NOW EXPECTED: the reading of the lines on stdin at the device's second NOW.
is() {
    local got
    got=$("${READ:-focus_waits}" "$2")
    if [ "$got" = "$3" ]; then echo "ok: $1"; else
        echo "FAILED: $1: read \"$got\", expected \"$3\"" >&2
        failed=1
    fi
}
line() { echo "$1   575   707 I input_focus: [$2]"; }
APP=org.visadahyu.datapavan.advanced/org.visadahyu.datapavan.network.setup.SetupActivity
HOME_SCREEN=com.google.android.apps.nexuslauncher/com.google.android.apps.nexuslauncher.NexusLauncherActivity

asked() { line "$1" "Focus request $2 $3,reason=UpdateInputWindows"; }
entered() { line "$1" "Focus entering $2 $3 (server),reason=Window became focusable. Previous reason: NOT_VISIBLE"; }
left() { line "$1" "Focus leaving $2 $3 (server),reason=NO_WINDOW"; }

healthy() { asked 100.100 86b7ef4 "$HOME_SCREEN"; entered 100.400 86b7ef4 "$HOME_SCREEN"; left 110.000 86b7ef4 "$HOME_SCREEN"; asked 110.254 ac23d6c "$APP"; entered 110.600 ac23d6c "$APP"; }
healthy | is "a window that had the focus, a long time after" 400 ""
{ healthy; asked 200.000 ac23d6c "$APP"; } | is "asked again for the window that has it" 300 ""
{ healthy; left 200.000 ac23d6c "$APP"; asked 200.100 86b7ef4 "$HOME_SCREEN"; } | is "asked for a moment ago" 203 "2 $HOME_SCREEN"
# Run 51698373064, Android 15: the picker had the focus for nine seconds and closed; the check took it for a lost window, and
# twelve shards that had been well failed by its remedy.
{ asked 27.180 f3d983e "$APP"; entered 28.015 f3d983e "$APP"; left 36.620 f3d983e "$APP"; } | is "a window that had it and is closing" 37 ""
# Run 51682613265, Android 15: the launcher never had it, then the app's own screen did not.
stuck() { asked 25.260 86b7ef4 "$HOME_SCREEN"; line 33.514 "Requesting to set focus to null window,reason=UpdateInputWindows"; asked 34.254 ac23d6c "$APP"; }
stuck | is "never had it, seven seconds on" 42 "7 $APP"
stuck | is "never had it, four seconds on" 39 "4 $APP"
stuck | is "never had it, asked for in this very second" 34 "0 $APP"
# The dialog "isn't responding" then has it: the checks read that dialog themselves (dump_screen).
{ stuck; asked 48.086 c5e512e "Application Not Responding: org.visadahyu.datapavan.advanced"; entered 48.444 c5e512e "Application Not Responding: org.visadahyu.datapavan.advanced"; } |
    is "Android's own dialog in front" 90 ""
{ healthy; left 200.000 ac23d6c "$APP"; line 200.100 "Requesting to set focus to null window,reason=UpdateInputWindows"; } | is "no window asked for, as between two screens" 300 ""
is "no lines, as before Android 12" 300 "" </dev/null

# After a restart (run 52267445475, Android 15): the launcher has the focus, is made anew, has it again, loses it.
READ=focus_quiet
FALLBACK=com.android.settings/com.android.settings.FallbackHome
{ asked 29.175 979965f "$FALLBACK"; entered 34.749 979965f "$FALLBACK"; } | is "Android's stand-in for the home screen" 90 0
restarted() { left 35.675 979965f "$FALLBACK"; asked 38.578 d3c6d19 "$HOME_SCREEN"; entered 41.007 d3c6d19 "$HOME_SCREEN"; line 44.064 "Requesting to set focus to null window,reason=UpdateInputWindows"; asked 44.252 4254f61 "$HOME_SCREEN"; }
restarted | is "asked for and not had" 60 0
{ restarted; entered 44.626 4254f61 "$HOME_SCREEN"; } | is "had for a second, when the check opened its screen" 46 1
{ restarted; entered 44.626 4254f61 "$HOME_SCREEN"; } | is "had for five seconds" 50 5
{ restarted; entered 44.626 4254f61 "$HOME_SCREEN"; left 46.065 4254f61 "$HOME_SCREEN"; } | is "left" 90 0
is "no lines at all" 300 0 </dev/null

# What wait_for_input does with what it reads, one line of READS a reading, the device and the remedy stood in for.
WORK=$(mktemp -d); trap 'rm -rf "$WORK"' EXIT
input_waits() { head -1 "$WORK/reads"; sed -i 1d "$WORK/reads"; }
sleep() { echo "sleep" >>"$WORK/did"; }
wake_input() { echo "wake" >>"$WORK/did"; }
does() {
    local got
    : >"$WORK/did"
    cat >"$WORK/reads"
    wait_for_input
    got=$(sort "$WORK/did" | uniq -c | awk '{ printf "%s%s %d", (NR > 1 ? ", " : ""), $2, $1 }')
    if [ "$got" = "$2" ]; then echo "ok: $1"; else
        echo "FAILED: $1: did \"$got\", expected \"$2\"" >&2
        failed=1
    fi
}
echo | does "no window waits: the screen is read at once" ""
printf '%s\n' "0 $APP" "1 $APP" "" | does "a window that comes: waited for, nothing done" "sleep 2"
printf '%s\n' "5 $APP" "6 $APP" "6 $APP" "7 $APP" | does "a window that does not come: woken at its seven seconds" "sleep 3, wake 1"
printf '%s\n' "9 $APP" | does "a window lost already: woken at once" "wake 1"
printf '%s\n' "6 $HOME_SCREEN" "0 $APP" "1 $APP" "" | does "another window asked for meanwhile: its own seconds count" "sleep 3"

[ "$failed" = 0 ] && echo "== the reading of Android's focus record holds"
exit "$failed"
