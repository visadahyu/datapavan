#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""What the network-check lab's client sends, and what came of it: one JSON line a try. It observes and concludes
nothing: no rule here says what kind of blocking a line means.

    python3 -I probes.py STEP ...

A step is PROBE[/4 or /6][@SECONDS]: a probe, over one IP family or both, at that many seconds from the start (0). The
steps run side by side. "battery" stands for every probe of BATTERY, over both.

  dns.RESOLVER.NAME.TYPE            a question over UDP; dnstcp the same over TCP
  tls.HOST[:PORT].NAME[.how]        a TLS handshake with that server name, then one short answer. how: split, the
                                    ClientHello cut in two inside the name; tail, cut in two after the name; stock,
                                    with the library's own key shares, which may not fit one segment
  get.HOST.NAME.BYTES               the same, then that many bytes
  http.HOST.NAME                    port 80, with that Host
  udp.HOST.PORT[.N]                 a datagram the server echoes, or N of them

NAME is ordinary, listed, missing or wwwmissing (labmap.py). A line: probe, family, t and ms (when it began and how long
it took), cport, stage (how far it came: connect, handshake, answer) and how it ended:
  done        with bytes, or addresses and rcode for DNS (late: a second answer that differed, seen within a moment)
  timeout     nothing more came within the probe's own bound, with the bytes that had come: bytes of the answer, and
              wire, TLS's own, handshake included (a TLS record cut short gives the answer no byte at all)
  reset, refused, closed, unreachable, or the error's name"""

import json
import os
import socket
import ssl
import sys
import threading
import time

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import labmap  # noqa: E402
import packet as pk  # noqa: E402

NAMES = {"ordinary": labmap.ORDINARY, "listed": labmap.LISTED, "missing": labmap.MISSING,
         "wwwmissing": labmap.WWW_MISSING}
# The longest silence each probe waits through. The lab's own path takes well under a millisecond.
BOUND = float(os.environ.get("PROBE_BOUND", "1.5"))
SECOND_ANSWER = 0.3
BATTERY = [
    "dns.net.ordinary.A", "dns.net.ordinary.AAAA", "dns.net.listed.A", "dns.net.listed.AAAA", "dns.net.missing.A",
    "dns.net.wwwmissing.A", "dns.out.ordinary.A", "dns.out.listed.A", "dns.out.wwwmissing.A", "dnstcp.net.listed.A",
    "tls.a.ordinary", "tls.a.listed", "tls.a.listed.split", "tls.a.listed.tail", "tls.a:8443.ordinary",
    "tls.b.ordinary", "tls.b.listed", "tls.c.ordinary", "http.a.ordinary", "http.a.listed", "http.c.ordinary",
    "http.page.ordinary", "udp.a.443", "udp.a.5000", "udp.b.443", "udp.c.5000",
    "get.a.ordinary.49152", "get.a.listed.49152", "get.c.ordinary.49152",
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

    def __init__(self, line, sock, name, cut):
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
        if data and self.cut in ("split", "tail"):
            at = data.index(self.name.encode()) + (len(self.name) // 2 if self.cut == "split" else len(self.name))
            self.cut = None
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


def fetch(line, name, path, send, read):
    line.update(stage="answer", bytes=0)
    send(f"GET {path} HTTP/1.1\r\nHost: {name}\r\nConnection: close\r\n\r\n".encode())
    head = b""
    while b"\r\n\r\n" not in head:
        more = read()
        if not more:
            raise Ended("closed")
        head += more
    head, body = head.split(b"\r\n\r\n", 1)
    wanted = int(head.lower().split(b"content-length: ", 1)[1].split(b"\r\n")[0])
    line["bytes"] = len(body)
    while line["bytes"] < wanted:
        more = read()
        if not more:
            raise Ended("closed")
        line["bytes"] += len(more)
    if path == "/hello":
        line["said"] = body.decode("ascii", "replace").strip()


def tls(line, port, name, address, cut=None, path="/hello"):
    sock = connect(address, port, socket.SOCK_STREAM, line)
    line["stage"] = "handshake"
    secure = Tls(line, sock, NAMES[name], cut)
    secure.handshake()

    def send(data):
        secure.tls.write(data)
        secure.flush()
    fetch(line, NAMES[name], path, send, secure.read)


def http(line, name, address):
    sock = connect(address, labmap.HTTP_PORT, socket.SOCK_STREAM, line)
    fetch(line, NAMES[name], "/hello", sock.sendall, lambda: sock.recv(65536))


def udp(line, port, address, count=1):
    sock = connect(address, port, socket.SOCK_DGRAM, line)
    line.update(stage="answer", bytes=0)
    back = set()

    messages = [b"%08d" % number + bytes(92) for number in range(count)]

    def send():
        for message in messages:
            sock.send(message)
            time.sleep(0.001 if count > 1 else 0)
    sender = threading.Thread(target=send)
    sender.start()
    try:
        while len(back) < count:
            answer = sock.recv(2048)
            if answer not in messages:
                raise Ended("not an echo")
            back.add(answer)
    except TimeoutError:
        if not back:
            raise
    finally:
        sender.join()
        line.update(bytes=100 * len(back), sent=count, back=len(back))


def probe(what, family, began):
    line = {"probe": what, "family": family, "t": round(time.time(), 4), "stage": "connect", "how": "done"}
    kind, host, *rest = what.split(".")
    host, _, port = host.partition(":")
    address = labmap.address(host, family)
    try:
        if kind in ("dns", "dnstcp"):
            dns(line, rest[0], rest[1], address, kind == "dnstcp")
            line["ms"] = line.pop("answered")
        elif kind == "tls":
            tls(line, int(port or 443), rest[0], address, *rest[1:])
        elif kind == "get":
            tls(line, int(port or 443), rest[0], address, None, f"/bytes/{int(rest[1])}")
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
