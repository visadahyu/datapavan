#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The servers that scripts/app-account.sh has an app try (ADR 0073), on this computer's loopback alone, which the emulator reaches as 10.0.2.2:

- answers: says "pong" to what comes, and closes;
- closes:  takes the connection and the first message, and closes without a word;
- silent:  never takes the connection: its queue is kept full, so that the kernel drops what asks for it;
- refuses: a port that is held and that nobody listens on.

A place is a name to the page, so each has one of its own, NAME.account.home.arpa, from a DNS server that the network part's debug builds ask as the network's resolver
(`dns-network-resolver`): A 10.0.2.2, for a second, so that Android asks each time; no data for another type, and no such name for any other. Nothing here reaches beyond
this computer. It ends with the process that started it.

    scripts/account-lab.py              prints "ACCOUNTLAB dns=P answers=P closes=P silent=P refuses=P" once it listens
    scripts/account-lab.py --self-test  asks each of its own servers, and says what it got
"""

import os
import socket
import socketserver
import struct
import sys
import threading
import time

ZONE = ".account.home.arpa"
NAMES = ("answers", "closes", "silent", "refuses")
LOOPBACK = "127.0.0.1"


def read_name(message, at):
    labels = []
    while message[at]:
        labels.append(message[at + 1:at + 1 + message[at]].decode("ascii", "replace"))
        at += 1 + message[at]
    return ".".join(labels), at + 1


def answer(query):
    """The reply to a question with one name; None for what is none."""
    if len(query) < 17 or struct.unpack("!H", query[4:6])[0] != 1:
        return None
    name, at = read_name(query, 12)
    kind = struct.unpack("!H", query[at:at + 2])[0]
    known = name.lower() in {n + ZONE for n in NAMES}
    record = struct.pack("!HHHIH", 0xC00C, 1, 1, 1, 4) + bytes([10, 0, 2, 2]) if known and kind == 1 else b""
    flags = 0x8580 | (0 if known else 3)
    return query[:2] + struct.pack("!HHHHH", flags, 1, 1 if record else 0, 0, 0) + query[12:at + 4] + record


class Dns(socketserver.BaseRequestHandler):
    def handle(self):
        reply = answer(self.request[0])
        if reply:
            self.request[1].sendto(reply, self.client_address)


class Answers(socketserver.BaseRequestHandler):
    word = b"HTTP/1.0 200 OK\r\n\r\npong"

    def handle(self):
        self.request.settimeout(10)
        try:
            if self.request.recv(65536):
                self.request.sendall(self.word)
        except OSError:
            pass


class Closes(Answers):
    word = b""


class Udp(socketserver.ThreadingMixIn, socketserver.UDPServer):
    daemon_threads = True


class Tcp(socketserver.ThreadingMixIn, socketserver.TCPServer):
    daemon_threads = True


def silent():
    """A listener whose queue is full, and what fills it: Linux then drops a SYN without an answer."""
    listener = socket.socket()
    listener.bind((LOOPBACK, 0))
    listener.listen(0)
    fill = []
    for _ in range(4):
        one = socket.socket()
        one.setblocking(False)
        one.connect_ex(listener.getsockname())
        fill.append(one)
    return listener, fill


def serve():
    servers = [Udp((LOOPBACK, 0), Dns), Tcp((LOOPBACK, 0), Answers), Tcp((LOOPBACK, 0), Closes)]
    for server in servers:
        threading.Thread(target=server.serve_forever, daemon=True).start()
    listener, fill = silent()
    held = socket.socket()
    held.bind((LOOPBACK, 0))
    ports = [s.server_address[1] for s in servers] + [listener.getsockname()[1], held.getsockname()[1]]
    return dict(zip(("dns", "answers", "closes", "silent", "refuses"), ports)), (servers, listener, fill, held)


def self_test(ports):
    def ask(port):
        with socket.socket() as one:
            one.settimeout(3)
            try:
                one.connect((LOOPBACK, port))
                one.sendall(b"GET /ping HTTP/1.0\r\n\r\n")
                return one.recv(100).decode() or "closed"
            except OSError as error:
                return type(error).__name__

    def look_up(name, kind):
        question = b"\x12\x34\x01\x00\x00\x01\x00\x00\x00\x00\x00\x00" + b"".join(bytes([len(p)]) + p.encode() for p in name.split(".")) + b"\x00" + struct.pack("!HH", kind, 1)
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as one:
            one.settimeout(3)
            one.sendto(question, (LOOPBACK, ports["dns"]))
            reply = one.recv(512)
        return reply[3] & 15, struct.unpack("!H", reply[6:8])[0], reply[-4:] if reply[7] else b""

    got = {name: ask(ports[name]) for name in NAMES}
    wanted = {"answers": "HTTP/1.0 200 OK\r\n\r\npong", "closes": "closed", "silent": "TimeoutError", "refuses": "ConnectionRefusedError"}
    names = [look_up("silent" + ZONE, 1), look_up("Silent" + ZONE, 28), look_up("other" + ZONE, 1)]
    if got != wanted or names != [(0, 1, bytes([10, 0, 2, 2])), (0, 0, b""), (3, 0, b"")]:
        sys.exit(f"account-lab.py: {got} {names}")
    print("ok: account-lab.py: one answers, one closes, one is silent, one refuses, and each has its name")


def main():
    ports, held = serve()
    if sys.argv[1:] == ["--self-test"]:
        return self_test(ports)
    if sys.argv[1:]:
        sys.exit(__doc__)
    print("ACCOUNTLAB " + " ".join(f"{name}={port}" for name, port in ports.items()), flush=True)
    parent = os.getppid()
    while os.getppid() == parent:
        time.sleep(1)
    return held


if __name__ == "__main__":
    main()
