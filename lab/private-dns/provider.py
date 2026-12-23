#!/usr/bin/env python3
"""The lab's Private DNS provider and the plain resolver beneath it, for lab/private-dns/run.sh. The DNS lab's responder and
certificate (scripts/dnslab), without its containers: this lab needs two of its servers, and one thing they do not do, an
answer that changes while they run.

    provider.py serve --address ADDRESS --mode-file FILE [--upstream ADDRESS]
    provider.py --self-test

On ADDRESS, port 853, DNS over TLS as resolver.dnslab.test: name-N.dnslab.test is 10.53.0.(N mod 256). Android's test names
(RANDOM-dnsotls-ds.metric.gstatic.com) do not exist while FILE says "refuse", and have an address while it says "answer". Every
other name does not exist. On port 53, UDP and TCP, the resolver of the emulator's network (the emulator is started with
-dns-server ADDRESS): it knows resolver.dnslab.test, no other name under .test, and hands every other question on to the
upstream, this computer's own resolver.

One line per connection and per answered question on stdout, each with the time in milliseconds since 1970:

    MS provider connected
    MS provider NAME TYPE ANSWER
    MS plain NAME TYPE ANSWER        (questions under .test only: the others are Android's own, and are not kept)
"""
import argparse
import importlib.util
import os
import socket
import ssl
import struct
import sys
import tempfile
import threading
import time

HERE = os.path.dirname(os.path.abspath(__file__))
DNSLAB = os.path.join(HERE, "..", "..", "scripts", "dnslab")
spec = importlib.util.spec_from_file_location("dnsserver", os.path.join(DNSLAB, "py", "dnsserver.py"))
dnsserver = importlib.util.module_from_spec(spec)
spec.loader.exec_module(dnsserver)

PROVIDER = "resolver.dnslab.test"
TEST_SUFFIX = "-dnsotls-ds.metric.gstatic.com"
TEST_ADDRESS = "10.53.9.9"


def say(*words):
    print(int(time.time() * 1000), *words, flush=True)


def log(service, proto, query, size, said):
    if service == "provider" or query.name.endswith(".test"):
        say(service, query.name or "-", dnsserver.TYPES.get(query.qtype, query.qtype), said.replace(" ", ":"))


dnsserver.log = log


class ProviderZone(dnsserver.Zone):
    """The provider's names; whether Android's test names exist is the mode file's to say, at each question."""

    def __init__(self, mode_file):
        super().__init__("10.53.5.5", {})
        self.mode_file = mode_file

    def address(self, name):
        if name.endswith(TEST_SUFFIX):
            with open(self.mode_file, encoding="ascii") as mode:
                return TEST_ADDRESS if mode.read().strip() == "answer" else None
        return super().address(name)


class PlainZone(dnsserver.Zone):
    def __init__(self, address):
        super().__init__(address, {})
        self.records = {PROVIDER: address}

    def address(self, name):
        return self.records.get(name)


def under_test(data):
    """Whether the question is this lab's own to answer; what cannot be read is handed on as it came."""
    try:
        return dnsserver.Query(data).name.endswith(".test")
    except (ValueError, struct.error, UnicodeError):
        return False


def serve_tls(server, context, zone):
    def one(connection):
        try:
            connection.settimeout(10)
            wrapped = context.wrap_socket(connection, server_side=True)
        except OSError as error:
            say("provider", "handshake-failed", type(error).__name__)
            connection.close()
            return
        say("provider", "connected")
        dnsserver.serve_tcp_connection(wrapped, "provider", zone)

    while True:
        connection, _ = server.accept()
        threading.Thread(target=one, args=(connection,), daemon=True).start()


def serve_udp(sock, zone, upstream):
    def one(data, sender):
        if under_test(data):
            reply = dnsserver.handle(data, "plain", "udp", zone, lambda query: 1232)
        else:
            with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as onward:
                onward.settimeout(5)
                try:
                    onward.connect(upstream)
                    onward.send(data)
                    reply = onward.recv(65535)
                except OSError:
                    return
        if reply:
            sock.sendto(reply, sender)

    while True:
        data, sender = sock.recvfrom(65535)
        threading.Thread(target=one, args=(data, sender), daemon=True).start()


def framed(connection):
    head = connection.recv(2, socket.MSG_WAITALL)
    return connection.recv(struct.unpack(">H", head)[0], socket.MSG_WAITALL) if len(head) == 2 else b""


def serve_tcp(server, zone, upstream):
    def one(connection):
        with connection:
            connection.settimeout(30)
            try:
                while data := framed(connection):
                    if under_test(data):
                        reply = dnsserver.handle(data, "plain", "tcp", zone, lambda query: 0)
                    else:
                        with socket.create_connection(upstream, timeout=5) as onward:
                            onward.sendall(struct.pack(">H", len(data)) + data)
                            reply = framed(onward)
                    if not reply:
                        return
                    connection.sendall(struct.pack(">H", len(reply)) + reply)
            except OSError:
                return

    while True:
        connection, _ = server.accept()
        threading.Thread(target=one, args=(connection,), daemon=True).start()


def listen(address, port):
    server = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    server.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    server.bind((address, port))
    server.listen(64)
    return server


def start(address, mode_file, upstream, tls_port=853, plain_port=53):
    """Starts the servers; returns the ports they took (0 asks for free ones)."""
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(os.path.join(DNSLAB, "certs", "resolver.pem"), os.path.join(DNSLAB, "certs", "resolver.key"))
    tls, tcp = listen(address, tls_port), listen(address, plain_port)
    udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    udp.bind((address, tcp.getsockname()[1]))
    plain = PlainZone(address)
    for target, words in ((serve_tls, (tls, context, ProviderZone(mode_file))), (serve_udp, (udp, plain, upstream)),
                          (serve_tcp, (tcp, plain, upstream))):
        threading.Thread(target=target, args=words, daemon=True).start()
    return tls.getsockname()[1], tcp.getsockname()[1]


def own_resolver():
    with open("/etc/resolv.conf", encoding="utf-8") as lines:
        for line in lines:
            words = line.split()
            if len(words) > 1 and words[0] == "nameserver" and ":" not in words[1]:
                return words[1]
    raise SystemExit("no IPv4 nameserver in /etc/resolv.conf: name one with --upstream")


def self_test():
    question = lambda name, kind: (struct.pack(">HHHHHH", 7, 0x0100, 1, 0, 0, 0) + dnsserver.encode_name(name) +
                                   struct.pack(">HH", kind, 1))

    def read(reply):
        """The code of the answer and its address, if it has one."""
        code, answers = reply[3] & 0xF, struct.unpack(">H", reply[6:8])[0]
        return (code, socket.inet_ntoa(reply[-4:]) if answers else None)

    def exchange(connection, name, kind=1):
        data = question(name, kind)
        connection.sendall(struct.pack(">H", len(data)) + data)
        stream = b""
        while len(stream) < 2 or len(stream) < 2 + struct.unpack(">H", stream[:2])[0]:
            more = connection.recv(4096)
            assert more, "the connection ended"
            stream += more
        return read(stream[2:])

    # The upstream: another of the lab's responders, which knows probe.dnslab.test and "outside.example".
    outside = dnsserver.Zone("10.53.5.5", {"outside.example": "192.0.2.7"})
    upstream_tcp = listen("127.0.0.1", 0)
    upstream = upstream_tcp.getsockname()
    upstream_udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    upstream_udp.bind(upstream)
    threading.Thread(target=dnsserver.serve_tcp, args=(upstream_tcp, "upstream", outside), daemon=True).start()
    threading.Thread(target=dnsserver.serve_udp, args=(upstream_udp, "upstream", outside), daemon=True).start()

    with tempfile.TemporaryDirectory() as work:
        mode = os.path.join(work, "mode")

        def set_mode(word):
            with open(mode, "w", encoding="ascii") as file:
                file.write(word + "\n")

        set_mode("refuse")
        tls_port, plain_port = start("127.0.0.1", mode, upstream, 0, 0)
        context = ssl.create_default_context(cafile=os.path.join(DNSLAB, "certs", "ca.pem"))
        test_name = "0a1b2c3d" + TEST_SUFFIX
        with context.wrap_socket(socket.create_connection(("127.0.0.1", tls_port), 5), server_hostname=PROVIDER) as tls:
            assert exchange(tls, "name-300.dnslab.test") == (0, "10.53.0.44")
            assert exchange(tls, test_name) == (3, None)
            assert exchange(tls, test_name, 28) == (3, None)
            set_mode("answer")
            # On the same connection: the answer changes, not the server.
            assert exchange(tls, test_name) == (0, TEST_ADDRESS)
            assert exchange(tls, test_name, 28) == (0, None)
            assert exchange(tls, "outside.example") == (3, None), "the provider hands nothing on"
        with socket.create_connection(("127.0.0.1", plain_port), 5) as tcp:
            assert exchange(tcp, PROVIDER) == (0, "127.0.0.1")
            assert exchange(tcp, "outside.example") == (0, "192.0.2.7")
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as udp:
            udp.settimeout(5)
            udp.connect(("127.0.0.1", plain_port))
            for name, wanted in ((PROVIDER, (0, "127.0.0.1")), ("name-300.dnslab.test", (3, None)),
                                 ("outside.example", (0, "192.0.2.7"))):
                udp.send(question(name, 1))
                assert read(udp.recv(4096)) == wanted, name
    print("== lab/private-dns/provider.py's tests passed")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("command", nargs="?", choices=["serve"])
    parser.add_argument("--self-test", action="store_true")
    parser.add_argument("--address")
    parser.add_argument("--mode-file")
    parser.add_argument("--upstream")
    args = parser.parse_args()
    if args.self_test:
        return self_test()
    if not (args.command and args.address and args.mode_file):
        parser.error("serve needs --address and --mode-file")
    start(args.address, args.mode_file, (args.upstream or own_resolver(), 53))
    say("ready", args.address)
    threading.Event().wait()


if __name__ == "__main__":
    sys.exit(main())
