#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Servers that do not behave, on the loopback of the network-check lab's client, and the client run against them.

    lab.sh -- python3 -I hostile.py CLIENT < PLAN        the client's lines, then one of this program's own:
                                                          {"seconds": how long it ran, "megabytes": its memory at most,
                                                          "crossed": the bytes that crossed the loopback}

Each is a port of 127.0.0.1 (PORTS), so that a plan can name it. What they send could come from a server or, but for what
is inside TLS, from anyone on the way."""

import json
import os
import resource
import socket
import ssl
import struct
import subprocess
import sys
import threading
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.dont_write_bytecode = True
sys.path.insert(0, HERE)
import packet as pk  # noqa: E402

PORTS = {name: 8001 + place for place, name in enumerate((
    "http-endless-head", "http-endless-body", "http-drip", "http-crumbs", "http-page", "tls-after-the-end",
    "tls-endless-body", "tls-another-length", "tls-endless-handshake", "dns-strangers", "dns-flood", "dns-garbled",
    "dns-garbled-then-right", "dns-tcp-endless", "quic-strangers"))}
CHUNK = bytes(1 << 16)


def serve(name):
    def over(function):
        kind = socket.SOCK_DGRAM if name.startswith("dns-") and "tcp" not in name or "quic" in name else socket.SOCK_STREAM
        sock = socket.socket(socket.AF_INET, kind)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        sock.bind(("127.0.0.1", PORTS[name]))

        def run():
            if kind == socket.SOCK_DGRAM:
                while True:
                    data, peer = sock.recvfrom(65535)
                    threading.Thread(target=quietly, args=(function, sock, data, peer), daemon=True).start()
            sock.listen(16)
            while True:
                threading.Thread(target=quietly, args=(function, sock.accept()[0]), daemon=True).start()
        threading.Thread(target=run, daemon=True).start()
        return function
    return over


def quietly(function, *args):
    try:
        function(*args)
    except OSError:
        pass


def forever(send, data, pause=0.0):
    while True:
        send(data)
        time.sleep(pause)


def start_all():
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    certificate = os.environ["LAB_CERTIFICATE"]
    context.load_cert_chain(certificate, certificate.removesuffix(".pem") + ".key")

    def secure(sock):
        inner = context.wrap_socket(sock, server_side=True)
        inner.recv(4096)
        return inner

    @serve("http-endless-head")
    def _(sock):
        sock.recv(4096)
        sock.sendall(b"HTTP/1.1 200 OK\r\nX: ")
        forever(sock.sendall, b"a" * len(CHUNK))

    @serve("http-endless-body")
    def _(sock):
        sock.recv(4096)
        sock.sendall(b"HTTP/1.1 200 OK\r\nContent-Length: 1000000000000\r\n\r\n")
        forever(sock.sendall, CHUNK)

    @serve("http-drip")
    def _(sock):
        sock.recv(4096)
        sock.sendall(b"HTTP/1.1 200 OK\r\nContent-Length: 15000\r\n\r\n")
        forever(sock.sendall, b"a", 0.1)

    @serve("http-crumbs")
    def _(sock):
        sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        sock.recv(4096)
        sock.sendall(b"HTTP/1.1 200 OK\r\nContent-Length: 15000\r\n\r\n")
        forever(sock.sendall, b"a", 0.001)

    @serve("http-page")
    def _(sock):
        sock.recv(4096)
        sock.sendall(b"HTTP/1.1 403 No\r\nContent-Length: 15000\r\n\r\n" + b"a" * 15000)
        sock.recv(4096)

    @serve("tls-after-the-end")
    def _(sock):
        inner = secure(sock)
        # The record that says the end, and bytes after it in the same segment, as anyone on the way could add them.
        inner.sendall(b"HTTP/1.1 200 OK\r\nContent-Length: 400\r\n\r\n" + b"a" * 100)
        inner.settimeout(0)
        try:
            sock_end = inner.unwrap
            with Corked(inner):
                try:
                    sock_end()
                except (ssl.SSLWantReadError, BlockingIOError):
                    pass
                socket.socket(fileno=os.dup(inner.fileno())).send(bytes(6000))
        finally:
            time.sleep(5)

    @serve("tls-endless-body")
    def _(sock):
        inner = secure(sock)
        inner.sendall(b"HTTP/1.1 200 OK\r\nContent-Length: 1000\r\n\r\n")
        forever(inner.sendall, CHUNK)

    @serve("tls-another-length")
    def _(sock):
        inner = secure(sock)
        inner.sendall(b"HTTP/1.1 200 OK\r\nContent-Length: 1000000000\r\n\r\n")
        forever(inner.sendall, CHUNK)

    @serve("tls-endless-handshake")
    def _(sock):
        sock.recv(4096)
        forever(sock.sendall, b"\x16\x03\x03\x40\x00\x02\xff\xff\xff" + bytes(0x4000 - 4), 0.01)

    @serve("dns-strangers")
    def _(sock, data, peer):
        forever(lambda other: sock.sendto(other, peer), bytes([data[0] ^ 1]) + data[1:] + bytes(200), 0.1)

    @serve("dns-flood")
    def _(sock, data, peer):
        for _ in range(100_000):
            sock.sendto(bytes([data[0] ^ 1]) + data[1:] + bytes(400), peer)

    @serve("dns-garbled")
    def _(sock, data, peer):
        sock.sendto(pk.dns_answer(pk.dns(data), ["192.0.2.9"], 5)[:-1], peer)

    @serve("dns-garbled-then-right")
    def _(sock, data, peer):
        sock.sendto(pk.dns_answer(pk.dns(pk.dns_query(pk.dns(data).id, "other.test", pk.A)), ["192.0.2.8"], 5), peer)
        sock.sendto(pk.dns_answer(pk.dns(data), ["192.0.2.9"], 5), peer)

    @serve("dns-tcp-endless")
    def _(sock):
        sock.recv(4096)
        sock.sendall(struct.pack("!H", 65535))
        forever(sock.sendall, bytes(1000), 0.01)

    @serve("quic-strangers")
    def _(sock, data, peer):
        if data[0] & 0x80:
            forever(lambda other: sock.sendto(other, peer), bytes([0x40]) + bytes(300), 0.1)


class Corked:
    """What is sent inside goes out as one segment, as far as it fits."""

    def __init__(self, sock):
        self.sock = sock

    def __enter__(self):
        self.sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_CORK, 1)

    def __exit__(self, *_):
        self.sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_CORK, 0)


def crossed():
    with open("/proc/net/dev") as table:
        return next(int(line.split(":")[1].split()[8]) for line in table if line.split(":")[0].strip() == "lo")


def main():
    start_all()
    before = crossed()
    began = time.monotonic()
    status = subprocess.run(sys.argv[1:], stdin=sys.stdin).returncode
    print(json.dumps({"seconds": round(time.monotonic() - began, 1),
                      "megabytes": resource.getrusage(resource.RUSAGE_CHILDREN).ru_maxrss // 1024,
                      "crossed": crossed() - before}))
    sys.exit(status)


if __name__ == "__main__":
    main()
