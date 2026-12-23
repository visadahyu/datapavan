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
TOOL=$HERE W=$T/run HOST=10.0.2.2 LUANTI_PORT=18854 MUMBLE_PORT=18859 API=34
mkdir "$W"
note() { echo "$*" >>"$W/run.txt"; }
end() { note "$*"; exit 1; }
a() { echo "$*" >>"$W/adb"; }
. "$HERE/programs.sh"
bad() { echo "FAILED: $*"; cat "$W/run.txt" "$W"/servers/*.log 2>/dev/null | tail -20; exit 1; }

# Another file under the right name, and one that is not there.
real=$PROGRAMS PROGRAMS=$T/other
mkdir -p "$PROGRAMS/mumla" && echo "another program" >"$PROGRAMS/$(apk_of mumla)"
for who in mumla luanti; do
    (install_app() { echo "installed $1" >>"$W/adb"; }; install_program $who) && bad "$who of another hash went in"
done
[ ! -f "$W/adb" ] || bad "a word to the device: $(cat "$W/adb")"
grep -q "$(apk_of mumla) is not the file it should be" "$W/run.txt" || bad "not said"
unpack_servers && bad "servers of another hash were unpacked"
[ -z "$(ls -A "$W/servers/root")" ] || bad "something was unpacked"
echo "another file is refused, before any word to a device"
SERVER=(); rm -rf "${W:?}/servers"

PROGRAMS=$real
[ -f "$PROGRAMS/SHA256SUMS" ] || { echo "the servers' test: NOT RUN: no files in $PROGRAMS"; exit 0; }
serve_mumble || bad "Mumble's server did not start"
serve_luanti || bad "Luanti's server did not start"
python3 -I - "$MUMBLE_PORT" "$LUANTI_PORT" <<'P' || bad "a server did not answer"
import socket, struct, sys, time
s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
s.settimeout(1)
def ask(port, words, right):
    for _ in range(20):
        s.sendto(words, ("127.0.0.1", port))
        try:
            if right(s.recv(200)):
                return
        except (TimeoutError, ConnectionError):
            time.sleep(0.2)
    sys.exit(f"no answer on {port}")
# Mumble's ping gives its number back; Luanti's first packet asks for a peer's number, and any answer begins with its protocol's.
ask(int(sys.argv[1]), b"\0\0\0\0abcdefgh", lambda got: got[4:12] == b"abcdefgh")
ask(int(sys.argv[2]), struct.pack(">IHBBHB", 0x4F457403, 0, 0, 3, 65500, 1), lambda got: got[:4] == b"\x4f\x45\x74\x03")
P
[ -z "$(ss -Hltun | awk '$5 !~ /^127\.0\.0\.1:/')" ] || bad "something listens elsewhere: $(ss -Hltun)"
pids="${SERVER[mumble]} ${SERVER[luanti]}"
stop_servers
for pid in $pids; do ! kill -0 "$pid" 2>/dev/null || bad "a server runs on"; done
[ ! -e "$W/servers" ] || bad "the unpacked folder stays"
echo "both servers start, answer on this computer's own address alone, and leave nothing"
