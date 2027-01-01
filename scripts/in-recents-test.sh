#!/usr/bin/env bash
# The test of adb-ui.sh's in_recents, which says whether Android lists a task of a package that is not marked as left out of Recents: no device, adb
# stubbed with lines of Android's own `dumpsys activity recents`. A task that the launcher's icon began has "act=... cat=[...]" before its flags; the
# older reading asked for the flags first, found none there and called a task that was left out listed (CI run 53191442940, Android 12 and 15).
#
#   scripts/in-recents-test.sh [path/to/adb-ui.sh]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/adb-ui.sh
. "${1:-$ROOT/scripts/adb-ui.sh}"
P=org.visadahyu.datapavan.advanced
ICON="act=android.intent.action.MAIN cat=[android.intent.category.LAUNCHER]"
TASKS=""
adb() {
    [ "$*" = "shell dumpsys activity recents" ] || { echo "in-recents-test.sh: adb was asked for: $*" >&2; exit 2; }
    printf '%s\r\n' "ACTIVITY MANAGER RECENT TASKS (dumpsys activity recents)" "  * Recent #0: Task{e10469c #23 type=standard A=10209:$P}" "$TASKS"
}
failed=0
says() { # $1 the status wanted, $2 the case, then the tasks' intents
    local want=$1 name=$2 got=0
    shift 2
    TASKS=$(printf '    intent={%s}\n' "$@")
    in_recents "$P" || got=$?
    [ "$got" = "$want" ] || { echo "in-recents-test.sh: $name: ended with $got, not $want" >&2; failed=1; }
}
says 1 "begun by the icon, left out" "$ICON flg=0x10800000 cmp=$P/org.visadahyu.datapavan.MainActivity"
says 0 "begun by the icon, not left out" "$ICON flg=0x10000000 cmp=$P/org.visadahyu.datapavan.MainActivity"
says 1 "begun by a command, left out" "flg=0x14800000 cmp=$P/org.visadahyu.datapavan.network.MainActivity"
says 0 "begun by a command, not left out" "flg=0x14000000 cmp=$P/org.visadahyu.datapavan.network.MainActivity"
says 0 "no flags at all" "cmp=$P/org.visadahyu.datapavan.MainActivity"
says 0 "one left out and one not" "$ICON flg=0x10800000 cmp=$P/.A" "$ICON flg=0x10000000 cmp=$P/.B"
says 1 "another app's alone" "$ICON flg=0x10000000 cmp=org.visadahyu.datapavan/.MainActivity"
[ "$failed" = 0 ] || exit 1
echo "== in-recents-test.sh: what is left out of Recents is read from the task's flags, wherever they stand"
