#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Whether both servers of the microphone's study (programs.sh) start here, before a night that needs them: from the files named in programs.tsv, as this user, in a
# network of their own that is only a loopback; whether they listen on 127.0.0.1 alone and answer; and whether they leave nothing. No device is asked anything.
# Ends 1 where one of these is not so, and says which.
set -uo pipefail
TOOL="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
if [ "${1:-}" != inside ]; then
    unshare --user --map-root-user --net sh -c 'ip link set lo up' 2>/dev/null || { echo "no network namespace here"; exit 1; }
    exec unshare --user --map-root-user --net bash "$0" inside
fi
ip link set lo up
T=$(mktemp -d)
trap 'rm -rf "${T:?}"' EXIT
W=$T/run HOST=10.0.2.2 LUANTI_PORT=18854 MUMBLE_PORT=18859 API=34 FAKE='' AGAIN=1
mkdir "$W"
note() { echo "$*" | tee -a "$W/run.txt"; }
alive() { :; }
. "$TOOL/programs.sh"
bad() { echo "$*"; cat "$W"/servers/*.log 2>/dev/null | tail -10; exit 1; }
serve_mumble || bad "Mumble's server did not start"
serve_luanti || bad "Luanti's server did not start"
# A second emulator's server beside it, with ports of its own.
(W=$T/second LUANTI_PORT=18864 SERVER=(); mkdir "$W"; serve_luanti; code=$?; stop_servers; exit "$code") || bad "a second server of Luanti's did not start beside the first"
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
[ ! -e "$W/servers" ] && [ ! -e "$W/programs" ] || bad "an unpacked folder stays"
echo "both servers start, answer on this computer's own address alone, and leave nothing"
