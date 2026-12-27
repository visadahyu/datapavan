# SPDX-License-Identifier: Apache-2.0
"""The recorder's place in the tests: `player.py PHONE PACKAGE HOST:PORT SESSION [records]` plays a session with the real peer over this computer's own loopback, from the stand-in phone's
address, and leaves what the stand-in's engine and observer are to say of it. Its log, its trace and its recordings are made by arithmetic (made.py); what the peer gets is really sent.

Files in PHONE/flags make it fail, each as named: a file that begins with "once" goes as it is read.

    air-loses=PERCENT   so many of its datagrams never reach the peer          air-adds=N    so many more than its log has do
    cuts-a-byte         a connection's first write lacks one                   no-mark       the engine misses its last mark: counted otherwise than sent
    refused             it finds nobody at the peer's address
    within=FLAG:AT:FOR  the flag FLAG is there from AT ms after its plan's start, for so many ms; a line for each session that is played, the first for the next. wifi-N:AT:0: the phone's
                        Wi-Fi is the network N from then on
"""
import json
import os
import socket
import ssl
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import made  # noqa: E402
import plans  # noqa: E402

PHONE, PACKAGE, PEER, SESSION = sys.argv[1:5]
RECORDS = "records" in sys.argv[5:]
ADDRESS = "192.168.7.23"


def flag(name):
    path = os.path.join(PHONE, "flags", name)
    if not os.path.exists(path):
        return None
    with open(path, encoding="ascii") as f:
        text = f.read().strip()
    if text.startswith("once"):
        os.remove(path)
        text = text[4:].strip()
    return text or "yes"


def logged(words):
    with open(os.path.join(PHONE, "logcat"), "a", encoding="ascii") as f:
        f.write(f"         {time.time():.3f}  4242  4243 I ShapesLab: session={SESSION} {words}\n")


def play():
    host, port = PEER.split(":")
    port, source = int(port) + (100 if flag("refused") else 0), (ADDRESS, 0)
    control = socket.create_connection((host, port), 10, source)
    logged("result=begun")
    control.sendall(f"shapes 1 {SESSION}\n".encode())
    words = control.makefile("rb")
    answer = words.readline().decode().split()
    if answer[0] != "plan":
        raise OSError("the peer said no")
    plan = plans.parse(words.read(int(answer[1])).decode("ascii"))
    streams, used = {}, {s.channel for s in plan.sends}
    for channel, offset in (("s", 3), ("t", 2)):
        if channel in used:
            streams[channel] = socket.create_connection((host, port + offset), 10, source)
            if channel == "s":
                context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
                context.check_hostname, context.verify_mode = False, ssl.CERT_NONE
                streams[channel] = context.wrap_socket(streams[channel])
    datagrams = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    datagrams.bind(source)
    datagrams.connect((host, port + 1))
    datagrams.settimeout(5)
    datagrams.send(b"H")
    datagrams.recv(16)
    control.sendall(b"ready\n")
    control.settimeout(20)
    if words.readline() != b"go\n":
        raise OSError("the peer did not begin")
    start = time.time() + 0.5
    zero = int(start * 1000)
    if soon := (flag("within") or "").splitlines():
        if soon[1:]:
            made.write(os.path.join(PHONE, "flags", "within"), "\n".join(["once", *soon[1:]]) + "\n")
        name, after, lasts = soon[0].split(":")
        # A process of its own: the player may be ended meanwhile, and the phone's call goes on.
        subprocess.Popen(["bash", "-c", 'sleep "$1"; case $2 in */wifi-*) echo "${2##*-}" >"$4/wifi" ;; *) echo yes >"$2"; sleep "$3"; rm -f "$2" ;; esac', "sh", str(max(0, start + int(after) / 1000 - time.time())), os.path.join(PHONE, "flags", name), str(int(lasts) / 1000), PHONE],
                         start_new_session=True, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    text, packets, recordings = made.played(plan, SESSION[-1], zero, "silenced" if SESSION.startswith("c10-") and SESSION[-1] == "B" else "sound")
    mine = [s for s in plan.sends if s.side == plans.APP]
    lose, add, cut = int(flag("air-loses") or 0), int(flag("air-adds") or 0), bool(flag("cuts-a-byte"))
    n = 0
    for s in mine:
        time.sleep(max(0, start + s.us / 1e6 - time.time()))
        if s.channel != "u":
            streams[s.channel].sendall(b"D" * (s.size - cut))
            cut = False
            continue
        n += 1
        # So many of each hundred, spread over them.
        if n * lose // 100 == (n - 1) * lose // 100:
            datagrams.send(b"D" * s.size)
    for _ in range(add):
        datagrams.send(b"D" * 100)
    time.sleep(max(0, start + plan.seconds + 0.5 - time.time()))
    if flag("no-mark"):
        packets = packets[:-1]
    there = os.path.join(PHONE, "played", f"{SESSION}-{zero}.json")
    made.write(there + ".new", json.dumps({"uid": made.UIDS[SESSION[-1]], "zero": zero, "packets": made.as_json(packets), "recordings": [[SESSION[-1], *r] for r in recordings if RECORDS]}))
    os.rename(there + ".new", there)
    control.sendall(f"log {len(text)}\n".encode() + text.encode("ascii"))
    if words.readline() != b"bye\n":
        raise OSError("the peer did not take the log")
    logged(f"result=ok sent={len(mine)} late=0 failed=0")


try:
    play()
except (OSError, ValueError, IndexError) as e:
    # As the app's own line has it: with both addresses in Android's words.
    logged(f"result=failed error={type(e).__name__} failed to connect to /{PEER.split(':')[0]} (port {PEER.split(':')[1]}) from /{ADDRESS} (port 41000) after 10000ms")
