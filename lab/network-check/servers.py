#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The network-check lab's own servers, in the server's network namespace (lab.sh starts them): TLS and HTTP that send
as many bytes as asked, two DNS resolvers that know the lab's names, and a UDP echo. Nothing they receive is kept.

    python3 -I servers.py CERTIFICATES READY

TLS and HTTP:  GET /hello  a few bytes that say which address answered;  GET /bytes/N  N bytes."""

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


def http(connection, address):
    head = b""
    while b"\r\n\r\n" not in head:
        more = connection.recv(4096)
        if not more or len(head) > 16384:
            return
        head += more
    path = head.split(b" ", 2)[1].decode("ascii", "replace")
    size = path.removeprefix("/bytes/")
    if path.startswith("/bytes/") and size.isdigit() and int(size) <= LIMIT:
        body = bytes(int(size))
    else:
        body = f"answered by {address}\n".encode()
    connection.sendall(b"HTTP/1.1 200 OK\r\nContent-Length: %d\r\nConnection: close\r\n\r\n" % len(body) + body)


def resolve(message):
    question = pk.dns(message)
    if question is None or question.response:
        return None
    if question.name not in labmap.ZONE:
        return pk.dns_answer(question, [], 0, pk.NXDOMAIN)
    return pk.dns_answer(question, labmap.HOSTS[labmap.ZONE[question.name]], 60)


def dns_tcp(connection):
    head = connection.recv(2, socket.MSG_WAITALL)
    answer = resolve(connection.recv(int.from_bytes(head, "big"), socket.MSG_WAITALL))
    if answer:
        connection.sendall(len(answer).to_bytes(2, "big") + answer)


def datagrams(sock, answer):
    while True:
        data, peer = sock.recvfrom(65535)
        reply = answer(data)
        if reply is not None:
            sock.sendto(reply, peer)


def start(function, *args):
    threading.Thread(target=function, args=args, daemon=True).start()


def main():
    certificates, ready = sys.argv[1:]
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(os.path.join(certificates, "server.pem"), os.path.join(certificates, "server.key"))
    for host, addresses in labmap.HOSTS.items():
        for address in addresses:
            if host in ("net", "out"):
                start(datagrams, listener(address, labmap.DNS_PORT, socket.SOCK_DGRAM), resolve)
                start(accept, listener(address, labmap.DNS_PORT, socket.SOCK_STREAM), dns_tcp)
                continue
            start(accept, listener(address, labmap.HTTP_PORT, socket.SOCK_STREAM),
                  lambda c, address=address: http(c, address))
            if host == "page":
                continue
            for port in labmap.TLS_PORTS:
                def tls(connection, address=address):
                    with context.wrap_socket(connection, server_side=True) as inner:
                        http(inner, address)
                start(accept, listener(address, port, socket.SOCK_STREAM), tls)
            for port in labmap.UDP_PORTS:
                start(datagrams, listener(address, port, socket.SOCK_DGRAM), lambda data: data)
    open(ready, "w").close()
    threading.Event().wait()


if __name__ == "__main__":
    main()
