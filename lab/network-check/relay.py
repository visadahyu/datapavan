#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The network-check lab's splitting proxy (lab.sh --split): on the access router, it answers every TCP connection of the
client's itself, opens its own to the address the client meant and copies both ways. So the client's connection
completes before the server's does, its segments are joined and cut anew, and the box sees the proxy's TCP.

    python3 -I relay.py PORT READY        nftables redirects the client's connections to PORT"""

import socket
import struct
import sys
import threading

SO_ORIGINAL_DST = 80


def meant(connection):
    """Where the client was going, which the kernel's redirection remembers."""
    if connection.family == socket.AF_INET:
        raw = connection.getsockopt(socket.SOL_IP, SO_ORIGINAL_DST, 16)
        return socket.inet_ntoa(raw[4:8]), int.from_bytes(raw[2:4], "big")
    raw = connection.getsockopt(socket.IPPROTO_IPV6, SO_ORIGINAL_DST, 28)
    return socket.inet_ntop(socket.AF_INET6, raw[8:24]), int.from_bytes(raw[2:4], "big")


def reset(sock):
    try:
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("ii", 1, 0))
        # The other thread may be waiting on it, and a socket someone waits on is not closed.
        sock.shutdown(socket.SHUT_RD)
    except OSError:
        pass
    sock.close()


def copy(source, sink):
    try:
        while data := source.recv(65536):
            sink.sendall(data)
        sink.shutdown(socket.SHUT_WR)
    except OSError:
        reset(source)
        reset(sink)


def carry(client):
    try:
        server = socket.create_connection(meant(client), 60)
        server.settimeout(None)
    except OSError:
        reset(client)
        return
    for sock in (client, server):
        sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    threading.Thread(target=copy, args=(client, server), daemon=True).start()
    copy(server, client)


def listen(address, port):
    listener = socket.create_server((address, port), family=socket.AF_INET6 if ":" in address else socket.AF_INET)
    while True:
        threading.Thread(target=carry, args=(listener.accept()[0],), daemon=True).start()


def main():
    port, ready = sys.argv[1:]
    for address in ("0.0.0.0", "::"):
        threading.Thread(target=listen, args=(address, int(port)), daemon=True).start()
    open(ready, "w").close()
    threading.Event().wait()


if __name__ == "__main__":
    main()
