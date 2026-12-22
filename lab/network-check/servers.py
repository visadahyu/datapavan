#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The network-check lab's own servers, in the server's network namespace (lab.sh starts them): TLS and HTTP that send
as many bytes as asked, two DNS resolvers that know the lab's names, and a UDP echo. Nothing they receive is kept.

    python3 -I servers.py CERTIFICATES READY

TLS and HTTP:  GET /hello  a few bytes that say which address answered;  GET /bytes/N  N bytes;  POST /sink  takes the
body and says one byte for every 4096 it has, and one for the rest. An HTTP connection that
begins with "ECHO" is no HTTP: each line comes back as it is. A TLS connection may begin with "PAD NNN\\n" and NNN bytes in
all, which are thrown away. The resolver "out" also answers DNS over HTTPS (RFC 8484, POST /dns-query).
UDP 5000: a datagram comes back as it is; one that begins with "LATE N " comes back after N seconds.
QUIC, and UDP port 443, are lab-peer's (client/src/bin/lab-peer.rs)."""

import os
import socket
import ssl
import sys
import threading

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import labmap  # noqa: E402
import packet as pk  # noqa: E402

LIMIT = 64 << 20
SINK_STEP = 4096


def listener(address, port, kind):
    family = socket.AF_INET6 if ":" in address else socket.AF_INET
    sock = socket.socket(family, kind)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.bind((address, port))
    if kind == socket.SOCK_STREAM:
        sock.listen(128)
    return sock


def accept(sock, serve):
    while True:
        connection, _ = sock.accept()
        threading.Thread(target=guarded, args=(serve, connection), daemon=True).start()


def guarded(serve, connection):
    try:
        connection.settimeout(60)
        serve(connection)
    except OSError:
        pass
    finally:
        connection.close()


def http(connection, address, resolver=False):
    head = b""
    while b"\r\n\r\n" not in head:
        more = connection.recv(4096)
        if not more or len(head) > 16384:
            return
        head += more
        if head.startswith(b"ECHO"):
            while more:
                connection.sendall(more)
                more = connection.recv(4096)
            return
    if resolver and head.startswith(b"POST /dns-query "):
        head, body = head.split(b"\r\n\r\n", 1)
        size = int(head.lower().split(b"content-length: ", 1)[1].split(b"\r\n")[0])
        while len(body) < size:
            body += connection.recv(4096)
        answer = resolve(body, address)
        connection.sendall(b"HTTP/1.1 200 OK\r\nContent-Type: application/dns-message\r\nContent-Length: %d\r\n"
                           b"Connection: close\r\n\r\n" % len(answer) + answer)
        return
    if head.startswith(b"POST /sink "):
        head, body = head.split(b"\r\n\r\n", 1)
        size, have = int(head.lower().split(b"content-length: ", 1)[1].split(b"\r\n")[0]), len(body)
        steps = -(-min(size, LIMIT) // SINK_STEP)
        connection.sendall(b"HTTP/1.1 200 OK\r\nContent-Length: %d\r\nConnection: close\r\n\r\n" % steps)
        said = 0
        while said < steps:
            now = steps if have >= size else have // SINK_STEP
            if now > said:
                connection.sendall(b"." * (now - said))
                said = now
            elif not (more := connection.recv(65536)):
                return
            else:
                have += len(more)
        return
    path = head.split(b" ", 2)[1].decode("ascii", "replace")
    size = path.removeprefix("/bytes/")
    if path.startswith("/bytes/") and size.isdigit() and int(size) <= LIMIT:
        body = bytes(int(size))
    else:
        body = f"answered by {address}\n".encode()
    connection.sendall(b"HTTP/1.1 200 OK\r\nContent-Length: %d\r\nConnection: close\r\n\r\n" % len(body) + body)


def resolve(message, resolver):
    question = pk.dns(message)
    if question is None or question.response:
        return None
    if question.name == labmap.WHOAMI:
        return pk.dns_answer(question, next(host for host in labmap.HOSTS.values() if resolver in host), 0)
    if question.name not in labmap.ZONE:
        return pk.dns_answer(question, [], 0, pk.NXDOMAIN)
    return pk.dns_answer(question, labmap.HOSTS[labmap.ZONE[question.name]], 60)


def dns_tcp(connection, resolver):
    head = connection.recv(2, socket.MSG_WAITALL)
    answer = resolve(connection.recv(int.from_bytes(head, "big"), socket.MSG_WAITALL), resolver)
    if answer:
        connection.sendall(len(answer).to_bytes(2, "big") + answer)


def datagrams(sock, answer):
    while True:
        data, peer = sock.recvfrom(65535)
        reply = answer(data)
        if reply is not None:
            sock.sendto(reply, peer)


def echo(sock):
    while True:
        data, peer = sock.recvfrom(65535)
        late = float(data.split(b" ", 2)[1]) if data.startswith(b"LATE ") else 0
        if late:
            threading.Timer(late, sock.sendto, (data, peer)).start()
        else:
            sock.sendto(data, peer)


def padded(connection):
    """Throws away what a client may say before its ClientHello."""
    if connection.recv(4, socket.MSG_PEEK | socket.MSG_WAITALL) == b"PAD ":
        head = connection.recv(8, socket.MSG_WAITALL)
        connection.recv(int(head[4:7]) - 8, socket.MSG_WAITALL)


def start(function, *args):
    threading.Thread(target=function, args=args, daemon=True).start()


def main():
    certificates, ready = sys.argv[1:]
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(os.path.join(certificates, "server.pem"), os.path.join(certificates, "server.key"))
    for host, addresses in labmap.HOSTS.items():
        for address in addresses:
            resolver = host in ("net", "out")
            if resolver:
                start(datagrams, listener(address, labmap.DNS_PORT, socket.SOCK_DGRAM),
                      lambda data, address=address: resolve(data, address))
                start(accept, listener(address, labmap.DNS_PORT, socket.SOCK_STREAM),
                      lambda c, address=address: dns_tcp(c, address))
            else:
                start(accept, listener(address, labmap.HTTP_PORT, socket.SOCK_STREAM),
                      lambda c, address=address: http(c, address))
            if host in ("page", "net"):
                continue

            def tls(connection, address=address, resolver=resolver):
                padded(connection)
                with context.wrap_socket(connection, server_side=True) as inner:
                    http(inner, address, resolver)
                    inner.settimeout(1)
                    inner.unwrap()
            for port in labmap.TLS_PORTS[:1] if resolver else labmap.TLS_PORTS:
                start(accept, listener(address, port, socket.SOCK_STREAM), tls)
            if not resolver:
                start(echo, listener(address, labmap.UDP_PORTS[1], socket.SOCK_DGRAM))
    open(ready, "w").close()
    threading.Event().wait()


if __name__ == "__main__":
    main()
