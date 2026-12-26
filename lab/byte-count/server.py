#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The lab's own server for BH4's byte fixture (lab/byte-count/fixture): the other end of its traffic, and its own count.

    lab/byte-count/server.py --port P --log FILE [--serve FILE]
    lab/byte-count/server.py --self-test

On TCP port P, one line, then bytes:

    down N CASE PACE     it writes N bytes (at most PACE a second, 0 for as fast as it goes) and closes
    up N CASE 0          it reads N bytes and answers "ok N"
    GET /down/N/CASE/PACE        the same as down, as HTTP, for Android's DownloadManager; the file --serve names, where
                                 N is its size
    stream-down CASE WAY PACE    it writes until the other end is gone
    stream-up CASE WAY PACE      it reads until the other end is gone

On UDP port P, one datagram each:

    down COUNT CASE      it sends COUNT datagrams of 1200 bytes, about 600 kB a second, then "end" three times
    up CASE ...          it counts the datagram, by where it came from
    fin CASE             it answers with what it counted from there
    stream CASE WAY ...  it counts the datagram, by the case and the way
    over CASE            it logs what it counted of the case's stream, once, and answers

WAY is what the fixture says of the way the bytes left the device, "inside" the tunnel or "direct"; the count is kept by it.

Each transfer is a line of JSON in FILE: its case, its operation, the bytes of payload and the datagrams the server itself
wrote or read, and whether it ended whole. It keeps no address and none of what it reads. It listens on 127.0.0.1, which
the emulator reaches as 10.0.2.2.
"""
import argparse
import collections
import json
import pathlib
import random
import signal
import socket
import sys
import tempfile
import threading
import time

DATAGRAM = 1200
EVERY = 0.002
WAYS = ("inside", "direct")
BLOCK = random.Random(4).randbytes(64 * 1024)


class Server:
    def __init__(self, port, log, served=b""):
        self.tcp = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        self.tcp.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        self.tcp.bind(("127.0.0.1", port))
        self.port = self.tcp.getsockname()[1]
        self.tcp.listen(16)
        self.udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.udp.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 1 << 21)
        self.udp.bind(("127.0.0.1", self.port))
        self.log = log
        self.served = served
        self.lock = threading.Lock()
        self.stopping = threading.Event()
        self.came = {}
        self.sending = set()
        self.streams = {}
        self.over = set()

    def note(self, case, op, payload, whole, datagrams=0, way=None):
        with self.lock:
            self.log.write(json.dumps({"case": case, "op": op, "payload": payload, "datagrams": datagrams, "whole": whole,
                                       "at": round(time.time(), 3)} | ({"way": way} if way else {})) + "\n")
            self.log.flush()

    def start(self):
        for work in (self.accept, self.datagrams):
            threading.Thread(target=work, daemon=True).start()

    def stop(self):
        self.stopping.set()
        for s in (self.tcp, self.udp):
            s.close()

    def accept(self):
        while not self.stopping.is_set():
            try:
                conn, _ = self.tcp.accept()
            except OSError:
                return
            threading.Thread(target=self.serve, args=(conn,), daemon=True).start()

    def serve(self, conn):
        with conn:
            conn.settimeout(60)
            try:
                stream = conn.makefile("rb")
                words = stream.readline(512).decode("ascii", "replace").split()
                if len(words) == 4 and words[0] == "down" and words[1].isdigit() and words[3].isdigit():
                    self.down(conn, int(words[1]), words[2], int(words[3]), "tcp-down")
                elif len(words) == 4 and words[0] == "up" and words[1].isdigit():
                    self.up(conn, stream, int(words[1]), words[2])
                elif len(words) == 4 and words[0] in ("stream-down", "stream-up") and words[2] in WAYS and words[3].isdigit():
                    self.stream(conn, stream, words[0], words[1], words[2], int(words[3]))
                elif len(words) == 3 and words[0] == "GET":
                    parts = words[1].strip("/").split("/")
                    while stream.readline(4096).strip():
                        pass
                    if len(parts) == 4 and parts[0] == "down" and parts[1].isdigit() and parts[3].isdigit():
                        conn.sendall((f"HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: {parts[1]}\r\n"
                                      "Cache-Control: no-store\r\nConnection: close\r\n\r\n").encode())
                        self.down(conn, int(parts[1]), parts[2], int(parts[3]), "download")
                    else:
                        conn.sendall(b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
            except OSError:
                pass

    def down(self, conn, count, case, pace, op):
        left, begun = count, time.monotonic()
        most = len(BLOCK) if not pace else max(1, min(len(BLOCK), pace // 10))
        file = self.served if op == "download" and count == len(self.served) else None
        try:
            while left:
                part = BLOCK[: min(left, most)] if file is None else file[count - left : count - left + most]
                left -= conn.send(part)
                if pace:
                    ahead = (count - left) / pace - (time.monotonic() - begun)
                    if ahead > 0:
                        time.sleep(ahead)
            conn.shutdown(socket.SHUT_WR)
            # Until the other end has read it all and closed, 5 s at most, so that the log is not kept waiting.
            conn.settimeout(5)
            whole = conn.recv(1) == b""
        except OSError:
            whole = False
        self.note(case, op, count - left, whole)

    def up(self, conn, stream, count, case):
        left = count
        try:
            while left:
                data = stream.read1(min(left, 65536))
                if not data:
                    break
                left -= len(data)
        except OSError:
            pass
        self.note(case, "tcp-up", count - left, left == 0)
        if left == 0:
            conn.sendall(f"ok {count}\n".encode())

    def stream(self, conn, stream, op, case, way, pace):
        """Moves bytes until the other end is gone, as its network may be at any moment: what was moved counts."""
        moved, begun = 0, time.monotonic()
        most = len(BLOCK) if not pace else max(1, min(len(BLOCK), pace // 20))
        try:
            while not self.stopping.is_set():
                n = conn.send(BLOCK[:most]) if op == "stream-down" else len(stream.read1(65536))
                if not n:
                    break
                moved += n
                if pace and op == "stream-down" and (ahead := moved / pace - (time.monotonic() - begun)) > 0:
                    time.sleep(ahead)
        except OSError:
            pass
        self.note(case, op, moved, True, way=way)

    def datagrams(self):
        while not self.stopping.is_set():
            try:
                data, source = self.udp.recvfrom(2048)
            except OSError:
                return
            words = data[:96].split(b" ")
            case = words[1].decode("ascii", "replace") if len(words) > 1 else ""
            if words[0] == b"up" and len(data) == DATAGRAM:
                self.came.setdefault((source, case), [0, False])[0] += 1
            elif words[0] == b"stream" and len(data) == DATAGRAM and len(words) > 2 and words[2].decode("ascii", "replace") in WAYS:
                way = words[2].decode("ascii")
                self.streams.setdefault(case, collections.Counter())[way] += 1
            elif words[0] == b"over":
                if case not in self.over:
                    self.over.add(case)
                    for way, count in self.streams.get(case, {}).items():
                        self.note(case, "datagrams", count * DATAGRAM, True, count, way)
                self.udp.sendto(b"ok", source)
            elif words[0] == b"fin":
                count = self.came.setdefault((source, case), [0, False])
                if not count[1]:
                    count[1] = True
                    self.note(case, "udp-up", count[0] * DATAGRAM, True, count[0])
                self.udp.sendto(f"ok {count[0]}".encode(), source)
            elif words[0] == b"down" and len(words) == 3 and words[1].isdigit():
                case = words[2].decode("ascii", "replace")
                # Asked again by a fixture that has not heard yet: one answer is enough.
                if (source, case) not in self.sending:
                    self.sending.add((source, case))
                    threading.Thread(target=self.send, args=(source, int(words[1]), case), daemon=True).start()

    def send(self, source, count, case):
        sent, next_at = 0, time.monotonic()
        try:
            for _ in range(count):
                self.udp.sendto(BLOCK[:DATAGRAM], source)
                sent += 1
                next_at += EVERY
                wait = next_at - time.monotonic()
                if wait > 0:
                    time.sleep(wait)
            time.sleep(0.3)
            for _ in range(3):
                self.udp.sendto(b"end", source)
        except OSError:
            pass
        self.note(case, "udp-down", sent * DATAGRAM, sent == count, sent)


def self_test():
    def read_all(s):
        total = 0
        while data := s.recv(65536):
            total += len(data)
        return total

    with tempfile.TemporaryFile("w+", encoding="utf-8") as log:
        server = Server(0, log, b"update!" * 10000)
        server.start()
        at = ("127.0.0.1", server.port)
        with socket.create_connection(at, timeout=5) as s:
            s.sendall(b"down 300000 a 0\n")
            assert read_all(s) == 300000
        with socket.create_connection(at, timeout=5) as s:
            begun = time.monotonic()
            s.sendall(b"down 30000 paced 60000\n")
            assert read_all(s) == 30000
            assert time.monotonic() - begun > 0.3, "the pace was not kept"
        with socket.create_connection(at, timeout=5) as s:
            s.sendall(b"up 200000 b 0\n" + b"x" * 200000)
            assert s.recv(64) == b"ok 200000\n"
        with socket.create_connection(at, timeout=5) as s:
            s.sendall(b"up 200000 short 0\n" + b"x" * 1000)
            s.shutdown(socket.SHUT_WR)
            assert s.recv(64) == b"", "a short upload was answered as whole"
        with socket.create_connection(at, timeout=5) as s:
            s.sendall(b"GET /down/5000/c/0 HTTP/1.1\r\nHost: lab\r\n\r\n")
            head, _, body = b"".join(iter(lambda: s.recv(65536), b"")).partition(b"\r\n\r\n")
            assert head.startswith(b"HTTP/1.1 200") and b"Content-Length: 5000" in head and len(body) == 5000
        with socket.create_connection(at, timeout=5) as s:
            s.sendall(b"GET /down/70000/file/0 HTTP/1.1\r\nHost: lab\r\n\r\n")
            assert b"".join(iter(lambda: s.recv(65536), b"")).partition(b"\r\n\r\n")[2] == b"update!" * 10000
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.settimeout(3)
            s.connect(at)
            s.send(b"down 20 d")
            s.send(b"down 20 d")
            got = 0
            while (data := s.recv(2048)) != b"end":
                assert len(data) == DATAGRAM
                got += 1
            assert got == 20, f"{got} datagrams for 20"
            for _ in range(7):
                s.send(b"up e ".ljust(DATAGRAM, b"."))
            time.sleep(0.2)
            s.send(b"fin e")
            answer = s.recv(64)
            while answer == b"end":
                answer = s.recv(64)
            assert answer == b"ok 7", answer
            for way in (b"inside", b"inside", b"direct", b"elsewhere"):
                s.send((b"stream f " + way + b" ").ljust(DATAGRAM, b"."))
            s.send(b"over f")
            s.send(b"over f")
            assert s.recv(64) == b"ok" == s.recv(64)
        with socket.create_connection(at, timeout=5) as s:
            s.sendall(b"stream-down g inside 200000\n")
            begun, got = time.monotonic(), 0
            while got < 60000:
                got += len(s.recv(4096))
            assert time.monotonic() - begun > 0.1, "the stream's pace was not kept"
        with socket.create_connection(at, timeout=5) as s:
            s.sendall(b"stream-up g direct 0\n" + b"x" * 5000)
        time.sleep(0.3)
        server.stop()
        log.seek(0)
        noted = {(r["case"], r["op"], *([r["way"]] if "way" in r else [])): (r["payload"], r["datagrams"], r["whole"]) for r in map(json.loads, log)}
        assert noted.pop(("g", "stream-down", "inside"))[0] >= 60000
        want = {("a", "tcp-down"): (300000, 0, True), ("paced", "tcp-down"): (30000, 0, True), ("b", "tcp-up"): (200000, 0, True),
                ("short", "tcp-up"): (1000, 0, False), ("c", "download"): (5000, 0, True), ("file", "download"): (70000, 0, True), ("d", "udp-down"): (24000, 20, True),
                ("e", "udp-up"): (8400, 7, True), ("f", "datagrams", "inside"): (2400, 2, True),
                ("f", "datagrams", "direct"): (1200, 1, True), ("g", "stream-up", "direct"): (5000, 0, True)}
        assert noted == want, noted
    print("== lab/byte-count/server.py's self-test passed")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--port", type=int)
    parser.add_argument("--log")
    parser.add_argument("--serve")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return 0
    if not args.port or not args.log:
        parser.error("--port and --log are needed")
    stop = threading.Event()
    for sign in (signal.SIGTERM, signal.SIGINT):
        signal.signal(sign, lambda *_: stop.set())
    with open(args.log, "a", encoding="utf-8") as log:
        server = Server(args.port, log, pathlib.Path(args.serve).read_bytes() if args.serve else b"")
        server.start()
        print(f"the byte server listens on port {server.port}, TCP and UDP", flush=True)
        stop.wait()
        server.stop()
    return 0


if __name__ == "__main__":
    sys.exit(main())
