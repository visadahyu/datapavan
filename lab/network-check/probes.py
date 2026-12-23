#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""What the network-check lab's client sends, and what came of it: one JSON line a try. It observes and concludes
nothing: no rule here says what kind of blocking a line means.

    python3 -I probes.py STEP ...

A step is PROBE[/4 or /6][@SECONDS]: a probe, over one IP family or both, at that many seconds from the start (0). The
steps run side by side. "battery" stands for every probe of BATTERY, over both.

  dns.RESOLVER.NAME.TYPE            a question over UDP; dnstcp the same over TCP; doh over HTTPS
  tls.HOST[:PORT].NAME[.how]        a TLS handshake with that server name, then one short answer. how: split, the
                                    ClientHello cut in two inside the name; tail, cut in two after the name;
                                    records, spread over two TLS records in one segment, cut inside the name; padN, N
                                    bytes of no protocol first; stock, with the library's own key shares, which may not
                                    fit one segment; ech, with a GREASE Encrypted Client Hello extension (lab-peer)
  get.HOST.NAME.BYTES               the same, then that many bytes; put, that many to the server, in bytes what it says
                                    it has
  http.HOST.NAME                    port 80, with that Host
  raw.HOST[:PORT]                   TCP with three short lines of no known protocol, each echoed; raw.HOST.SECONDS
                                    waits that long before the last
  udp.HOST.PORT[.N]                 a datagram the server echoes, or N of them; big.HOST.PORT one of 3000 bytes, in
                                    pieces; late.HOST.PORT.SECONDS one echoed after that long
  ping.HOST                         an ICMP echo
  quic.HOST.NAME[.BYTES]            a QUIC handshake with that name on UDP port 443, then a short answer, or BYTES

NAME is ordinary, listed, missing, wwwmissing or whoami (labmap.py). A line: probe, family, t and ms (when it began
and how long it took), cport, stage (how far it came: connect, handshake, answer) and how it ended:
  done        with bytes, or addresses and rcode for DNS (late: a second answer that differed, seen within a moment)
  timeout     nothing more came within the probe's own bound, with the bytes that had come: bytes of the answer, and
              wire, TLS's own, handshake included (a TLS record cut short gives the answer no byte at all)
  reset, refused, closed, unreachable, or the error's name"""

import json
import os
import socket
import ssl
import subprocess
import sys
import threading
import time

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import labmap  # noqa: E402
import packet as pk  # noqa: E402

NAMES = {"ordinary": labmap.ORDINARY, "listed": labmap.LISTED, "missing": labmap.MISSING,
         "wwwmissing": labmap.WWW_MISSING, "whoami": labmap.WHOAMI, "resolver": labmap.RESOLVER}
# The longest silence each probe waits through. The lab's own path takes well under a millisecond.
BOUND = float(os.environ.get("PROBE_BOUND", "1.5"))
SECOND_ANSWER = 0.3
BATTERY = [
    "dns.net.ordinary.A", "dns.net.ordinary.AAAA", "dns.net.listed.A", "dns.net.listed.AAAA", "dns.net.missing.A",
    "dns.net.wwwmissing.A", "dns.out.ordinary.A", "dns.out.listed.A", "dns.out.wwwmissing.A", "dnstcp.net.listed.A",
    "tls.a.ordinary", "tls.a.listed", "tls.a.listed.split", "tls.a.listed.tail", "tls.a:8443.ordinary",
    "tls.b.ordinary", "tls.b.listed", "tls.c.ordinary", "http.a.ordinary", "http.a.listed", "http.c.ordinary",
    "http.page.ordinary", "udp.a.443", "udp.a.5000", "udp.b.443", "udp.c.5000",
    "dns.net.whoami.A", "dns.out.whoami.A", "dns.out.whoami.AAAA", "dnstcp.out.whoami.A", "dnstcp.net.ordinary.A",
    "doh.out.listed.A", "tls.a.listed.records", "tls.a.listed.pad60", "tls.a.listed.pad200", "tls.a.ordinary.ech",
    "tls.b.ordinary.ech", "raw.a", "big.a.5000", "big.c.5000", "ping.a", "ping.c", "quic.a.ordinary", "quic.a.listed",
    "quic.b.listed", "quic.c.ordinary",
    "get.a.ordinary.49152", "get.a.listed.49152", "get.c.ordinary.49152",
    "put.a.ordinary.49152", "put.a.listed.49152", "put.c.ordinary.49152",
]


class Ended(Exception):
    def __init__(self, how):
        self.how = how


def connect(address, port, kind, line):
    sock = socket.socket(socket.AF_INET6 if ":" in address else socket.AF_INET, kind)
    sock.settimeout(BOUND)
    if kind == socket.SOCK_STREAM:
        # As browsers do: otherwise the request waits a round trip for the end of the handshake to be acknowledged.
        sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    try:
        sock.connect((address, port))
    finally:
        line["cport"] = sock.getsockname()[1]
    return sock


def dns(line, name, qtype, address, tcp=False):
    """A question over UDP or, with tcp, over TCP."""
    began = time.monotonic()
    query = pk.dns_query(int.from_bytes(os.urandom(2), "big"), NAMES[name], {"A": pk.A, "AAAA": pk.AAAA}[qtype])
    sock = connect(address, labmap.DNS_PORT, socket.SOCK_STREAM if tcp else socket.SOCK_DGRAM, line)
    line["stage"] = "answer"
    if tcp:
        sock.sendall(len(query).to_bytes(2, "big") + query)
        size = sock.recv(2, socket.MSG_WAITALL)
        answer = sock.recv(int.from_bytes(size, "big"), socket.MSG_WAITALL)
    else:
        sock.send(query)
        answer = sock.recv(4096)
    line.update(rcode=pk.Dns(answer).rcode, addresses=pk.dns_addresses(answer),
                answered=round((time.monotonic() - began) * 1000, 1))
    if not tcp:
        sock.settimeout(SECOND_ANSWER)
        try:
            late = sock.recv(4096)
            line["late"] = {"rcode": pk.Dns(late).rcode, "addresses": pk.dns_addresses(late)}
        except TimeoutError:
            pass


class Tls:
    """TLS over a socket through a memory buffer, so that the ClientHello can be cut where a probe says."""

    def __init__(self, line, sock, name, cut=None):
        context = ssl.create_default_context(cafile=os.environ["LAB_CA"])
        # One small key share, so that the whole ClientHello fits one segment unless a probe cuts it.
        if cut != "stock":
            context.set_ecdh_curve("prime256v1")
        self.line, self.sock, self.name, self.cut = line, sock, name, cut
        self.incoming, self.outgoing = ssl.MemoryBIO(), ssl.MemoryBIO()
        self.tls = context.wrap_bio(self.incoming, self.outgoing, server_hostname=name)

    def run(self, step, *args):
        while True:
            try:
                result = step(*args)
            except ssl.SSLWantReadError:
                result = None
            self.flush()
            if result is not None:
                return result
            data = self.sock.recv(65536)
            if not data:
                raise Ended("closed")
            self.line["wire"] = self.line.get("wire", 0) + len(data)
            self.incoming.write(data)

    def flush(self):
        data = self.outgoing.read()
        if data and self.cut in ("split", "tail", "records"):
            at = data.index(self.name.encode()) + (len(self.name) if self.cut == "tail" else len(self.name) // 2)
            how, self.cut = self.cut, None
            if how == "records":
                first, second = data[5:at], data[at:]
                self.sock.sendall(b"".join(data[:3] + len(part).to_bytes(2, "big") + part for part in (first, second)))
                return
            self.sock.sendall(data[:at])
            time.sleep(0.05)
            data = data[at:]
        self.sock.sendall(data)

    def handshake(self):
        self.run(lambda: self.tls.do_handshake() or True)

    def read(self):
        try:
            return self.run(self.tls.read, 65536)
        except ssl.SSLZeroReturnError:
            return b""


def fetch(line, name, path, send, read, put=0):
    line.update(stage="answer", bytes=0)
    length = f"Content-Length: {put}\r\n" if put else ""
    asked = f"{'POST' if put else 'GET'} {path} HTTP/1.1\r\nHost: {name}\r\n{length}Connection: close\r\n\r\n".encode()
    send(asked + bytes(put))
    head = b""
    while b"\r\n\r\n" not in head:
        more = read()
        if not more:
            raise Ended("closed")
        head += more
    head, body = head.split(b"\r\n\r\n", 1)
    line["status"] = int(head.split(b" ", 2)[1])
    wanted = int(head.lower().split(b"content-length: ", 1)[1].split(b"\r\n")[0])
    have = len(body)
    while True:
        line["bytes"] = min(4096 * have, put) if put else have
        if have >= wanted:
            break
        more = read()
        if not more:
            raise Ended("closed")
        have += len(more)
    if path == "/hello":
        line["said"] = body.decode("ascii", "replace").strip()


def tls(line, port, name, address, cut=None, path="/hello", put=0):
    sock = connect(address, port, socket.SOCK_STREAM, line)
    line["stage"] = "handshake"
    if cut and cut.startswith("pad"):
        sock.sendall(b"PAD %03d\n" % int(cut[3:]) + bytes(int(cut[3:]) - 8))
        time.sleep(0.05)
    secure = Tls(line, sock, NAMES[name], cut)
    secure.handshake()

    def send(data):
        secure.tls.write(data)
        if not put:
            secure.flush()
            return
        # The server says how far it is while the bytes still go out.
        out = sock.dup()
        out.settimeout(60)
        threading.Thread(target=quietly, args=(out.sendall, secure.outgoing.read()), daemon=True).start()
    fetch(line, NAMES[name], path, send, secure.read, put)


def quietly(send, data):
    try:
        send(data)
    except OSError:
        pass


def doh(line, name, qtype, address):
    sock = connect(address, 443, socket.SOCK_STREAM, line)
    line["stage"] = "handshake"
    secure = Tls(line, sock, labmap.RESOLVER)
    secure.handshake()
    line["stage"] = "answer"
    query = pk.dns_query(0, NAMES[name], {"A": pk.A, "AAAA": pk.AAAA}[qtype])
    secure.tls.write(b"POST /dns-query HTTP/1.1\r\nHost: %s\r\nContent-Type: application/dns-message\r\n"
                     b"Content-Length: %d\r\nConnection: close\r\n\r\n" % (labmap.RESOLVER.encode(), len(query)) + query)
    secure.flush()
    said = b""
    while more := secure.read():
        said += more
    answer = said.split(b"\r\n\r\n", 1)[1]
    line.update(rcode=pk.Dns(answer).rcode, addresses=pk.dns_addresses(answer))


def peer(line, kind, name, address, what):
    """lab-peer's probes: what Python's TLS cannot do."""
    done = subprocess.run([os.environ["LAB_PEER"], "ask", kind, address, NAMES[name], os.environ["LAB_CA"], what,
                           str(int(1000 * BOUND))], capture_output=True, text=True)
    if done.returncode:
        raise Ended(done.stderr.strip())
    line.update({key: value for key, value in json.loads(done.stdout).items() if value != ""})


def raw(line, port, address, wait=0.0):
    sock = connect(address, port, socket.SOCK_STREAM, line)
    line.update(stage="answer", bytes=0)
    for number in range(3):
        if number == 2:
            time.sleep(wait)
        sock.sendall(b"ECHO %d\n" % number)
        line["bytes"] += len(sock.recv(100))


def ping(line, address):
    six = ":" in address
    sock = socket.socket(socket.AF_INET6 if six else socket.AF_INET, socket.SOCK_DGRAM,
                         socket.IPPROTO_ICMPV6 if six else socket.IPPROTO_ICMP)
    sock.settimeout(BOUND)
    sock.connect((address, 0))
    line["cport"] = sock.getsockname()[1]
    line["stage"] = "answer"
    sock.send(bytes([128 if six else 8, 0, 0, 0, 0, 0, 0, 1]) + bytes(32))
    line["bytes"] = len(sock.recv(100)) - 8


def http(line, name, address):
    sock = connect(address, labmap.HTTP_PORT, socket.SOCK_STREAM, line)
    fetch(line, NAMES[name], "/hello", sock.sendall, lambda: sock.recv(65536))


def udp(line, port, address, count=1, size=100, late=0):
    sock = connect(address, port, socket.SOCK_DGRAM, line)
    sock.settimeout(BOUND + late)
    line.update(stage="answer", bytes=0)
    back = set()

    began = b"LATE %d " % late if late else b""
    messages = [began + b"%08d" % number + bytes(size - 8 - len(began)) for number in range(count)]

    def send():
        for message in messages:
            sock.send(message)
            time.sleep(0.001 if count > 1 else 0)
    sender = threading.Thread(target=send)
    sender.start()
    try:
        while len(back) < count:
            answer = sock.recv(65535)
            if answer not in messages:
                raise Ended("not an echo")
            back.add(answer)
    except TimeoutError:
        if not back:
            raise
    finally:
        sender.join()
        line.update(bytes=size * len(back), sent=count, back=len(back))


def probe(what, family, began):
    line = {"probe": what, "family": family, "t": round(time.time(), 4), "stage": "connect", "how": "done"}
    kind, host, *rest = what.split(".")
    host, _, port = host.partition(":")
    address = labmap.address(host, family)
    try:
        if kind in ("dns", "dnstcp"):
            dns(line, rest[0], rest[1], address, kind == "dnstcp")
            line["ms"] = line.pop("answered")
        elif kind == "doh":
            doh(line, rest[0], rest[1], address)
        elif kind == "quic":
            peer(line, "quic", rest[0], address, f"bytes {rest[1]}" if rest[1:] else "hello")
        elif kind == "tls" and rest[1:] == ["ech"]:
            peer(line, "ech", rest[0], address, "hello")
        elif kind == "raw":
            raw(line, int(port or labmap.HTTP_PORT), address, float(rest[0]) if rest else 0)
        elif kind == "ping":
            ping(line, address)
        elif kind == "big":
            udp(line, int(rest[0]), address, size=3000)
        elif kind == "late":
            udp(line, int(rest[0]), address, late=int(rest[1]))
        elif kind == "tls":
            tls(line, int(port or 443), rest[0], address, *rest[1:])
        elif kind == "get":
            tls(line, int(port or 443), rest[0], address, None, f"/bytes/{int(rest[1])}")
        elif kind == "put":
            tls(line, int(port or 443), rest[0], address, None, "/sink", int(rest[1]))
        elif kind == "http":
            http(line, rest[0], address)
        elif kind == "udp":
            udp(line, int(rest[0]), address, *map(int, rest[1:]))
        else:
            raise SystemExit(f"no such probe: {what}")
    except Ended as end:
        line["how"] = end.how
    except TimeoutError:
        line["how"] = "timeout"
    except ConnectionResetError:
        line["how"] = "reset"
    except ConnectionRefusedError:
        line["how"] = "refused"
    except OSError as error:
        line["how"] = "unreachable" if error.errno in (101, 113) else f"{type(error).__name__}: {error}"
    line.setdefault("ms", round((time.monotonic() - began) * 1000, 1))
    return line


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    steps = []
    for word in sys.argv[1:]:
        what, _, at = word.partition("@")
        what, _, family = what.partition("/")
        for one in BATTERY if what == "battery" else [what]:
            steps += [(float(at or 0), one, int(f)) for f in (family or "46")]
    lock = threading.Lock()

    def run(what, family):
        line = probe(what, family, time.monotonic())
        with lock:
            print(json.dumps(line), flush=True)

    start, threads = time.monotonic(), []
    for at, what, family in sorted(steps):
        time.sleep(max(0, start + at - time.monotonic()))
        threads.append(threading.Thread(target=run, args=(what, family)))
        threads[-1].start()
    for thread in threads:
        thread.join()


if __name__ == "__main__":
    main()
