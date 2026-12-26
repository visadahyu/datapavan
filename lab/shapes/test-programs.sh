#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The test of programs.sh without an emulator: a file that is not the one named is refused, before any command to a device; and, where the servers' files
# are on this computer (PROGRAMS), both servers start as this user in a network that is only a loopback, listen on 127.0.0.1 alone, answer, and leave nothing.
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
if [ "${1:-}" != inside ]; then
    unshare --user --map-root-user --net sh -c 'ip link set lo up' 2>/dev/null || { echo "the programs' test: NOT RUN: no network namespace here"; exit 0; }
    exec unshare --user --map-root-user --net bash "$0" inside
fi
ip link set lo up
T=$(mktemp -d)
trap 'rm -rf "${T:?}"' EXIT
TOOL=$HERE W=$T/run HOST=10.0.2.2 LUANTI_PORT=18854 MUMBLE_PORT=18859 API=34 FAKE='' AGAIN=0
mkdir "$W"
note() { echo "$*" | tee -a "$W/run.txt"; }
a() { echo "$*" >>"$W/adb"; }
. "$HERE/programs.sh"
bad() { echo "FAILED: $*"; cat "$W/run.txt" "$W"/servers/*.log 2>/dev/null | tail -20; exit 1; }

# Another file under the right name, and one that is not there: neither goes in, and why is kept for the sessions that need it.
real=$PROGRAMS PROGRAMS=$T/other
mkdir -p "$PROGRAMS/mumla" && echo "another program" >"$PROGRAMS/$(apk_of mumla)"
for who in mumla luanti; do
    ! install_program $who || bad "$who of another hash went in"
    [ "${DOWN[$who]:-}" = "$who is not the file it should be" ] || bad "not said why: ${DOWN[$who]:-}"
done
[ ! -f "$W/adb" ] || bad "a word to the device: $(cat "$W/adb")"
grep -q "$(apk_of mumla) is not the file it should be" "$W/run.txt" || bad "not said"
! unpack_servers || bad "servers of another hash were unpacked"
[ -z "$(ls -A "$W/servers/root")" ] && [ -z "$(ls -A "$W/programs")" ] || bad "something was unpacked or copied"
echo "another file is refused, before any word to a device"

[ -f "$real/SHA256SUMS" ] || { echo "the servers' test: NOT RUN: no files in $real"; exit 0; }
PROGRAMS=$real "$HERE/programs-check.sh"
