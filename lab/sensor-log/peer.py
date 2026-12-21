#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The lab's own peer for BH2's sensor fixture (lab/sensor-fixture, SensorTraffic.java): the other end of its traffic.

    lab/sensor-log/peer.py --port P [--bind ADDRESS]
    lab/sensor-log/peer.py --self-test

On UDP port P it sends each datagram back to where it came from (the fixture's "echo" and "sparse" ways, two-way, as a
call's media); on UDP port P+1 it reads and drops (the "upload-udp" way); on TCP port P+1 it accepts, reads and never
writes (the "upload-tcp" way). It keeps nothing it reads and logs only counts, one line on stdout when it is stopped
(SIGTERM or SIGINT): `peer echo=N/BYTES udp-sink=N/BYTES tcp-sink=N/BYTES`. On CI it listens on the runner, which the
emulator reaches as 10.0.2.2; for the lab's phone, on the lab's computer on the phone's network (docs/spikes/2026-12-bh2-sensor-log.md).
"""
import argparse
import selectors
import signal
import socket
import sys
import threading
import time


class Peer:
    def __init__(self, port, bind="0.0.0.0"):
        self.counts = {"echo": [0, 0], "udp-sink": [0, 0], "tcp-sink": [0, 0]}
        self.stopping = threading.Event()
        self.echo = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.echo.bind((bind, port))
        self.port = self.echo.getsockname()[1]
        self.sink = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.sink.bind((bind, self.port + 1))
        self.listener = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        self.listener.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        self.listener.bind((bind, self.port + 1))
        self.listener.listen(8)
        for s in (self.echo, self.sink, self.listener):
            s.setblocking(False)

    def run(self):
        selector = selectors.DefaultSelector()
        selector.register(self.echo, selectors.EVENT_READ, "echo")
        selector.register(self.sink, selectors.EVENT_READ, "udp-sink")
        selector.register(self.listener, selectors.EVENT_READ, "accept")
        while not self.stopping.is_set():
            for key, _ in selector.select(timeout=0.25):
                what = key.data
                if what == "accept":
                    try:
                        conn, _ = self.listener.accept()
                    except OSError:
                        continue
                    conn.setblocking(False)
                    selector.register(conn, selectors.EVENT_READ, "tcp-sink")
                    continue
                try:
                    if what == "tcp-sink":
                        data = key.fileobj.recv(65536)
                        if not data:
                            selector.unregister(key.fileobj)
                            key.fileobj.close()
                            continue
                    else:
                        data, source = key.fileobj.recvfrom(65536)
                        if what == "echo":
                            key.fileobj.sendto(data, source)
                except (BlockingIOError, ConnectionError, OSError):
                    continue
                self.counts[what][0] += 1
                self.counts[what][1] += len(data)
        selector.close()
        for s in (self.echo, self.sink, self.listener):
            s.close()

    def summary(self):
        return "peer " + " ".join(f"{k}={v[0]}/{v[1]}" for k, v in self.counts.items())


def self_test():
    peer = Peer(0, "127.0.0.1")
    thread = threading.Thread(target=peer.run)
    thread.start()
    try:
        client = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        client.settimeout(2)
        client.sendto(b"x" * 160, ("127.0.0.1", peer.port))
        data, _ = client.recvfrom(2048)
        assert data == b"x" * 160, "the echo did not answer with the same datagram"
        client.sendto(b"y" * 160, ("127.0.0.1", peer.port + 1))
        client.settimeout(0.5)
        try:
            client.recvfrom(2048)
            raise AssertionError("the UDP sink answered")
        except socket.timeout:
            pass
        stream = socket.create_connection(("127.0.0.1", peer.port + 1), timeout=2)
        stream.sendall(b"z" * 320)
        stream.settimeout(0.5)
        try:
            got = stream.recv(10)
            assert got == b"", "the TCP sink wrote"
        except socket.timeout:
            pass
        stream.close()
        deadline = time.time() + 2
        while time.time() < deadline and peer.counts["tcp-sink"][1] < 320:
            time.sleep(0.05)
        assert peer.counts["echo"] == [1, 160], peer.counts
        assert peer.counts["udp-sink"] == [1, 160], peer.counts
        assert peer.counts["tcp-sink"][1] == 320, peer.counts
    finally:
        peer.stopping.set()
        thread.join()
    print("== lab/sensor-log/peer.py's self-test passed")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--port", type=int)
    parser.add_argument("--bind", default="0.0.0.0")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return 0
    if not args.port:
        parser.error("--port is needed")
    peer = Peer(args.port, args.bind)

    def stop(*_):
        peer.stopping.set()

    signal.signal(signal.SIGTERM, stop)
    signal.signal(signal.SIGINT, stop)
    print(f"peer listening on {args.port} (echo) and {args.port + 1} (sinks)", flush=True)
    peer.run()
    print(peer.summary(), flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
