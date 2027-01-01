#!/usr/bin/env bash
# The test of adb-ui.sh's process_over, which says whether an app's process is gone for Android's activity manager too: no device, adb stubbed with
# lines of Android's own `dumpsys activity processes`. A start between the process's end and that moment is given up by Android 10 (CI run 53196155096).
#
#   scripts/process-over-test.sh [path/to/adb-ui.sh]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/adb-ui.sh
. "${1:-$ROOT/scripts/adb-ui.sh}"
P=org.visadahyu.datapavan
RUNS=""
KNOWN=""
adb() {
    case "$*" in
        "shell pidof $P") printf '%s\r\n' "$RUNS" ;;
        "shell dumpsys activity processes") [ "$KNOWN" = none ] || printf '%s\r\n' "ACTIVITY MANAGER RUNNING PROCESSES (dumpsys activity processes)" "$KNOWN" ;;
        *) echo "process-over-test.sh: adb was asked for: $*" >&2; exit 2 ;;
    esac
}
failed=0
says() { # $1 the status wanted, $2 the case, $3 what pidof says, $4 what the activity manager lists
    local got=0
    RUNS=$3 KNOWN=$4
    process_over "$P" 21167 || got=$?
    [ "$got" = "$1" ] || { echo "process-over-test.sh: $2: ended with $got, not $1" >&2; failed=1; }
}
says 1 "still there" 21167 "  *APP* UID 10156 ProcessRecord{1458635 21167:$P/u0a156}"
says 1 "gone, and Android has not heard of it" "" "  *APP* UID 10156 ProcessRecord{1458635 21167:$P/u0a156}"
says 0 "gone for both" "" "  *APP* UID 10145 ProcessRecord{77aa 4711:$P.advanced/u0a145}"
says 0 "a new process in its place" 22934 "  *APP* UID 10156 ProcessRecord{9c1 22934:$P/u0a156}"
says 1 "a dump that was not written" "" none
[ "$failed" = 0 ] || exit 1
echo "== process-over-test.sh: a process is over once Android's activity manager has let go of it too"
