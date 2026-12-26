#!/usr/bin/env bash
# The test of adb-ui.sh's adb_as_root, which has the device's adbd run as root: no device, an adb made up for the test that
# answers `adb root` and `adb shell id -u` from two lists, one line a call. It also holds the emulator checks to that one
# way of asking.
#
#   scripts/adb-root-test.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"
T=$(mktemp -d)
trap 'rm -rf "${T:?}"' EXIT
mkdir "$T/bin"
export ADB_ROOT_TEST=$T
# A command and not a function: adb_as_root runs adb under timeout. A list's last line answers every call after it.
cat >"$T/bin/adb" <<'ADB'
#!/usr/bin/env bash
case "$*" in
    root) list=root ;;
    "shell id -u") list=shell ;;
    *) echo "adb-root-test.sh: adb was asked for \"$*\"" >&2; exit 9 ;;
esac
echo "$list" >>"$ADB_ROOT_TEST/calls"
n=$(grep -c "^$list\$" "$ADB_ROOT_TEST/calls")
line=$(sed -n "${n}p" "$ADB_ROOT_TEST/$list")
[ -n "$line" ] || line=$(tail -1 "$ADB_ROOT_TEST/$list")
case $line in
    0 | 2000) echo "$line" ;;
    ok) echo "restarting adbd as root" ;;
    lost) echo "adb: unable to connect for root: closed" >&2; exit 1 ;;
    second-ask) # root from the second request on, whatever the time the calls took
        [ "$(grep -c '^root$' "$ADB_ROOT_TEST/calls")" -ge 2 ] && echo 0 || echo 2000 ;;
    offline) echo "adb: device offline" >&2; exit 1 ;;
    refused) echo "adbd cannot run as root in production builds" ;;
esac
ADB
chmod +x "$T/bin/adb"
PATH="$T/bin:$PATH"
# Unset, SECONDS is an ordinary variable that this alone moves: the shell's own counts the runner's seconds too.
unset SECONDS
SECONDS=0
sleep() { SECONDS=$((SECONDS + $1)); }

failed=0
# $1 the case, $2 the status wanted, $3 how often root must have been asked for, $4 how often the shell at least, $5 what
# must be said on stderr (a pattern), $6 adb root's answers, $7 the shell's.
try() {
    local status=0 roots shells
    tr ' ' '\n' <<<"$6" >"$T/root"
    tr ' ' '\n' <<<"$7" >"$T/shell"
    : >"$T/calls"
    adb_as_root 2>"$T/said" || status=$?
    roots=$(grep -c '^root$' "$T/calls" || true)
    shells=$(grep -c '^shell$' "$T/calls" || true)
    if [ "$status" != "$2" ] || [ "$roots" != "$3" ] || [ "$shells" -lt "$4" ] || ! grep -q -- "$5" <<<"$(cat "$T/said")"; then
        echo "adb-root-test.sh: $1: status $status (wanted $2), root asked $roots times (wanted $3), the shell $shells times" \
            "(at least $4); it said: $(cat "$T/said")" >&2
        failed=1
    fi
}
try "adbd comes back as root" 0 1 2 "^$" ok "2000 offline 0"
try "the client meets the connection's end, and adbd is root (the two runs)" 0 1 3 "adbd runs as root all the same" lost "offline offline 0"
try "one answer as root, then a drop" 0 1 5 "^$" ok "0 offline offline 0"
try "a request that did nothing is made again" 0 2 4 "^$" ok second-ask
try "a build that refuses" 1 1 0 "^$" refused 2000
[ "$ADB_ROOT_SAID" = "adbd cannot run as root in production builds" ] || { echo "adb-root-test.sh: adb's word is not kept: $ADB_ROOT_SAID" >&2; failed=1; }
try "never root" 1 3 3 "^$" lost 2000
[ "$ADB_ROOT_SAID" = "adb: unable to connect for root: closed" ] || { echo "adb-root-test.sh: adb's word is not kept: $ADB_ROOT_SAID" >&2; failed=1; }

# No script asks in a way of its own.
own=$(grep -nE '^[^#]*\badb root( |$|<|>)' "$ROOT"/scripts/*.sh | grep -vE '/(adb-ui|adb-root-test)\.sh:|(fail|echo|not_run|say) "[^"]*adb root' || true)
[ -z "$own" ] || { echo "adb-root-test.sh: adb root asked for outside adb_as_root:" >&2; echo "$own" >&2; failed=1; }
[ "$failed" = 0 ] || { echo "adb-root-test.sh: FAILED" >&2; exit 1; }
echo "adb-root-test.sh: passed"
