#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Holds adb-ui.sh's focus_never_came, which tells the emulator checks that Android's input has no window for the screen in
# front, to the lines Android wrote in three CI runs of December 2026 (docs/ci-flakes.md), with no device.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

failed=0
# is NAME NOW EXPECTED: the reading of the lines on stdin at the device's second NOW.
is() {
    local got
    got=$(focus_never_came "$2")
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
{ healthy; left 200.000 ac23d6c "$APP"; asked 200.100 86b7ef4 "$HOME_SCREEN"; } | is "asked for a moment ago" 203 ""
# Run 51698373064, Android 15: the picker had the focus for nine seconds and closed; the check took it for a lost window, and
# twelve shards that had been well failed by its remedy.
{ asked 27.180 f3d983e "$APP"; entered 28.015 f3d983e "$APP"; left 36.620 f3d983e "$APP"; } | is "a window that had it and is closing" 37 ""
# Run 51682613265, Android 15: the launcher never had it, then the app's own screen did not.
stuck() { asked 25.260 86b7ef4 "$HOME_SCREEN"; line 33.514 "Requesting to set focus to null window,reason=UpdateInputWindows"; asked 34.254 ac23d6c "$APP"; }
stuck | is "never had it, seven seconds on" 42 "$APP"
stuck | is "never had it, five seconds on" 39 ""
# The dialog "isn't responding" then has it: the checks read that dialog themselves (dump_screen).
{ stuck; asked 48.086 c5e512e "Application Not Responding: org.visadahyu.datapavan.advanced"; entered 48.444 c5e512e "Application Not Responding: org.visadahyu.datapavan.advanced"; } |
    is "Android's own dialog in front" 90 ""
{ healthy; left 200.000 ac23d6c "$APP"; line 200.100 "Requesting to set focus to null window,reason=UpdateInputWindows"; } | is "no window asked for, as between two screens" 300 ""
is "no lines, as before Android 12" 300 "" </dev/null
[ "$failed" = 0 ] && echo "== the reading of Android's focus record holds"
exit "$failed"
