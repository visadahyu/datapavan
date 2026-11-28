#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The real-apps lab's burst lab (scripts/verify-lab.sh, audit-T-plan K-1): what stands for the internet while the lab
fixture (scripts/real-apps/fixture) makes traffic of a known shape, on this computer's loopback alone, which the
emulator reaches as 10.0.2.2. Like scripts/blocklab.py, it serves:
- a DNS server, which the network part's debug builds ask as the network's resolver (`dns-network-resolver`), knowing
  the names in NAMES (A 10.0.2.2; other types have no data, other names do not exist). They sit under two registrable
  domains, burstlab-a.home.arpa and burstlab-b.home.arpa, so that a relay's two legs go to different destinations;
- TCP `bursts`: on "bursts", sends the schedule SCHEDULE (for each gap of 3, 10 and 30 ms and each size of 1 KiB and
  4 KiB, five sends that far apart; 500 ms between groups), each send one write with Nagle off, then closes;
- TCP `relay-in`: on "relay-in", sends RELAY_COUNT messages of 4 KiB, RELAY_EVERY ms apart, then closes;
- TCP `relay-out`: reads what the fixture forwards;
- UDP `tick-down`: on "ticker N", sends a datagram of 1,200 bytes every 20 ms for N seconds;
- UDP `tick-up`: counts the fixture's datagrams.
Every send and receive is written to the event log with this computer's wall clock in ms: `send PORTNAME BYTES MS`,
`recv PORTNAME BYTES MS`, `dns NAME TYPE`.

  burstlab.py EVENT_LOG     prints "BURSTLAB dns=P bursts=P relay-in=P relay-out=P tick-down=P tick-up=P" once it
                            listens, then serves until killed
"""
import os
import socket
import socketserver
import struct
import sys
import threading
import time

NAMES = {"bursts.burstlab-a.home.arpa", "in.burstlab-a.home.arpa", "out.burstlab-b.home.arpa",
         "tick.burstlab-a.home.arpa", "tock.burstlab-b.home.arpa"}
ADDRESS = bytes([10, 0, 2, 2])
SCHEDULE = [(gap, size) for gap in (3, 10, 30) for size in (1024, 4096)]
SENDS = 5
GROUP_GAP_MS = 500
RELAY_COUNT = 30
RELAY_EVERY = 300
TICK = 1200
LOCK = threading.Lock()
LOG = None


def now_ms():
    return time.time_ns() // 1_000_000


def log(line):
    with LOCK:
        LOG.write(line + "\n")
        LOG.flush()


def answer(query):
    ident, flags, qd = struct.unpack("!HHH", query[:6])
    if qd != 1:
        return None
    labels, at = [], 12
    while query[at]:
        labels.append(query[at + 1:at + 1 + query[at]].decode("ascii", "replace"))
        at += 1 + query[at]
    at += 1
    kind, _ = struct.unpack("!HH", query[at:at + 4])
    question = query[12:at + 4]
    name = ".".join(labels).lower()
    log(f"dns {name} {kind}")
    known = name in NAMES
    records = struct.pack("!HHHIH", 0xC00C, 1, 1, 300, 4) + ADDRESS if known and kind == 1 else b""
    header = struct.pack("!HHHHHH", ident, 0x8180 | (flags & 0x0100) | (0 if known else 3), 1, 1 if records else 0, 0, 0)
    return header + question + records


class Dns(socketserver.BaseRequestHandler):
    def handle(self):
        data, sock = self.request
        reply = answer(data)
        if reply:
            sock.sendto(reply, self.client_address)


class Tcp(socketserver.BaseRequestHandler):
    def handle(self):
        conn = self.request
        conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        conn.settimeout(30)
        hello = b""
        while not hello.endswith(b"\n"):
            chunk = conn.recv(1)
            if not chunk:
                return
            hello += chunk
        word = hello.decode("ascii", "replace").strip()
        if word == "bursts":
            for gap, size in SCHEDULE:
                for i in range(SENDS):
                    conn.sendall(os.urandom(size))
                    log(f"send bursts {size} {now_ms()}")
                    if i < SENDS - 1:
                        time.sleep(gap / 1000)
                time.sleep(GROUP_GAP_MS / 1000)
        elif word == "relay-in":
            for _ in range(RELAY_COUNT):
                conn.sendall(os.urandom(4096))
                log(f"send relay-in 4096 {now_ms()}")
                time.sleep(RELAY_EVERY / 1000)
        elif word == "relay-out":
            try:
                while True:
                    data = conn.recv(65536)
                    if not data:
                        break
                    log(f"recv relay-out {len(data)} {now_ms()}")
            except OSError:
                pass


class TickDown(socketserver.BaseRequestHandler):
    def handle(self):
        data, sock = self.request
        words = data.decode("ascii", "replace").split()
        if len(words) == 2 and words[0] == "ticker" and words[1].isdigit():
            start = time.monotonic()
            for i in range(int(words[1]) * 50):
                sock.sendto(os.urandom(TICK), self.client_address)
                log(f"send tick-down {TICK} {now_ms()}")
                wait = start + (i + 1) * 0.02 - time.monotonic()
                if wait > 0:
                    time.sleep(wait)


class TickUp(socketserver.BaseRequestHandler):
    def handle(self):
        data, _ = self.request
        log(f"recv tick-up {len(data)} {now_ms()}")


class ThreadedUdp(socketserver.ThreadingMixIn, socketserver.UDPServer):
    daemon_threads = True


class ThreadedTcp(socketserver.ThreadingMixIn, socketserver.TCPServer):
    daemon_threads = True
    allow_reuse_address = True


def main():
    global LOG
    if len(sys.argv) != 2:
        print(__doc__, file=sys.stderr)
        sys.exit(2)
    LOG = open(sys.argv[1], "w", encoding="utf-8")
    servers = {"dns": ThreadedUdp(("127.0.0.1", 0), Dns), "bursts": ThreadedTcp(("127.0.0.1", 0), Tcp),
               "relay-in": ThreadedTcp(("127.0.0.1", 0), Tcp), "relay-out": ThreadedTcp(("127.0.0.1", 0), Tcp),
               "tick-down": ThreadedUdp(("127.0.0.1", 0), TickDown), "tick-up": ThreadedUdp(("127.0.0.1", 0), TickUp)}
    for server in servers.values():
        threading.Thread(target=server.serve_forever, daemon=True).start()
    print("BURSTLAB " + " ".join(f"{k}={s.server_address[1]}" for k, s in servers.items()), flush=True)
    threading.Event().wait()


if __name__ == "__main__":
    main()
