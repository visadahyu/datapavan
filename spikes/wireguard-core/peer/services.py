"""What answers behind the lab peer's WireGuard interface (W7's spike, ADR 0035; W7's own tests since part 1), on
its IPv4 and IPv6 address in the tunnel: a UDP echo on port 7; on port 8, an answer that names the address and
port the datagram came from, as this peer saw it; a reflector on port 9, which sends each datagram back from an
address outside the client's AllowedIPs for the peer (10.77.1.1, fd77:1::1), for the client to drop; DNS on port
53, which answers every A question with 10.77.0.1 and every AAAA with fd77::1; HTTP on port 80, whose answer
names the client's address and this peer's host name, and has "pong" for /ping, as the emulator checks' workload
app wants; a TCP echo of lines on port 9000; on port 9001, the largest segment this peer may send on the
connection, as its kernel took it from the client's SYN (TCP_MAXSEG), for the lab's check of the MSS clamp (W7's
fix round); and on UDP port 9002 a ticker, which answers a datagram with `tick 1` at once, then after 30 seconds
of silence with `tick 2` to `tick 11` a second apart, and `end`, for the emulator's network switch: the client
sends nothing after its first datagram, and its WireGuard nothing after the keepalive it owes ten seconds after
`tick 1`, so a switch in the silence reaches the peer only where the client tells it its new address. Who
reached the HTTP server, the UDP echo, the DNS server, the TCP echo, the MSS service and the ticker is written to
/run/wglab/seen, a line each, for the emulator check (scripts/verify-wireguard.sh), which reads it from outside. ICMP echo is the kernel's own. Python's standard
library only.

For option B's lab (lab/android10-dns/b-run.sh), names under b-lab.test get addresses of their own, outside the
private ranges, so that the engine gives them stand-ins: a first label `aN` or `aN-...` (N 1 to 254) answers
203.0.113.N, which start.sh routes to this peer itself (an AnyIP local route), so that two names of one N share an
address; a first label beginning with `h` answers 198.51.100.1, the address of this computer's test server on the DNS
lab's network b-lab; one beginning with `v6` has no IPv4 address and answers AAAA with fd77::1; any other answers
203.0.113.10. Their AAAA has no data otherwise. On every address of the peer, HTTP on port 8080 answers with the
address and port it was reached at (`reached ADDRESS PORT`), and "pong" for /ping, and UDP port 7007 echoes each
datagram from the address it was sent to, with `reached ADDRESS` after it, so that a connection carried to the wrong
address shows."""

import http.server
import socket
import struct
import threading
import time

ADDRESSES = {socket.AF_INET: "10.77.0.1", socket.AF_INET6: "fd77::1"}
OUTSIDE = {socket.AF_INET: "10.77.1.1", socket.AF_INET6: "fd77:1::1"}


def bound(family, address, port):
    sock = socket.socket(family, socket.SOCK_DGRAM)
    if family == socket.AF_INET6:
        sock.setsockopt(socket.IPPROTO_IPV6, socket.IPV6_V6ONLY, 1)
    sock.bind((address, port))
    return sock


SEEN = threading.Lock()


def seen(what, sender):
    with SEEN, open("/run/wglab/seen", "a") as log:
        log.write(f"{what} {sender[0]} {sender[1]}\n")


def udp(sock, out, name=None):
    while True:
        data, sender = sock.recvfrom(65535)
        if name:
            seen(name, sender)
        out.sendto(data, sender)


def tcp_echo(server):
    def serve(connection, sender):
        seen("tcp-echo", sender)
        with connection:
            for line in connection.makefile("rb"):
                connection.sendall(line)
    while True:
        connection, sender = server.accept()
        threading.Thread(target=serve, args=(connection, sender), daemon=True).start()


def mss(server):
    while True:
        connection, sender = server.accept()
        with connection:
            largest = connection.getsockopt(socket.IPPROTO_TCP, socket.TCP_MAXSEG)
            seen(f"mss {largest}", sender)
            connection.sendall(f"mss {largest}\n".encode())


def ticker(sock):
    def serve(sender):
        seen("ticker", sender)
        sock.sendto(b"tick 1\n", sender)
        time.sleep(30)
        for n in range(2, 12):
            sock.sendto(f"tick {n}\n".encode(), sender)
            time.sleep(1)
        sock.sendto(b"end\n", sender)
    while True:
        _, sender = sock.recvfrom(65535)
        threading.Thread(target=serve, args=(sender,), daemon=True).start()


def whoami(sock):
    while True:
        _, sender = sock.recvfrom(65535)
        sock.sendto(f"{sender[0]} {sender[1]} {socket.gethostname()}\n".encode(), sender)


B_LAB = ".b-lab.test"
B_LAB_HOST = "198.51.100.1"


def name_of(query, end):
    """The question's name, in lower case, or None when it cannot be read."""
    labels, at = [], 12
    while at < end:
        length = query[at]
        labels.append(query[at + 1:at + 1 + length].decode("ascii", "replace"))
        at += 1 + length
    return ".".join(labels).lower()


def b_lab(name, kind):
    """The address option B's lab gives `name` for the question type `kind` (1 or 28), or None for no data."""
    first = name[:-len(B_LAB)].split(".")[0]
    if first.startswith("v6"):
        return socket.inet_pton(socket.AF_INET6, ADDRESSES[socket.AF_INET6]) if kind == 28 else None
    if kind != 1:
        return None
    if first.startswith("h"):
        return socket.inet_pton(socket.AF_INET, B_LAB_HOST)
    number = first[1:].split("-")[0]
    if first.startswith("a") and number.isdigit() and 1 <= int(number) <= 254:
        return socket.inet_pton(socket.AF_INET, f"203.0.113.{int(number)}")
    return socket.inet_pton(socket.AF_INET, "203.0.113.10")


def dns(sock):
    """A, AAAA: one answer each, 300 s; anything else: no data. One question, as stub resolvers ask."""
    while True:
        query, sender = sock.recvfrom(512)
        if len(query) < 17 or query[2] & 0x80:
            continue
        seen("dns", sender)
        end = 12
        while end < len(query) and query[end] != 0:
            end += query[end] + 1
        if end + 5 > len(query):
            continue
        question = query[12:end + 5]
        kind = int.from_bytes(query[end + 1:end + 3], "big")
        name = name_of(query, end)
        if name.endswith(B_LAB):
            data = b_lab(name, kind)
        else:
            data = {1: socket.inet_pton(socket.AF_INET, ADDRESSES[socket.AF_INET]),
                    28: socket.inet_pton(socket.AF_INET6, ADDRESSES[socket.AF_INET6])}.get(kind)
        header = query[:2] + b"\x81\x80\x00\x01" + (b"\x00\x01" if data else b"\x00\x00") + b"\x00\x00\x00\x00"
        answer = b""
        if data:
            answer = b"\xc0\x0c" + kind.to_bytes(2, "big") + b"\x00\x01" + (300).to_bytes(4, "big") + len(data).to_bytes(2, "big") + data
        sock.sendto(header + question + answer, sender)


class Handler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        seen("http", self.client_address)
        pong = "pong " if self.path == "/ping" else ""
        body = f"{pong}datapavan wglab peer {socket.gethostname()} {self.client_address[0]}\n".encode()
        self.send_response(200)
        self.send_header("Content-Type", "text/plain")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *args):
        pass


class Server6(http.server.ThreadingHTTPServer):
    address_family = socket.AF_INET6


class Reached(http.server.BaseHTTPRequestHandler):
    """Option B's lab: names the address and port the client reached, so that a cross-mapping shows."""

    def do_GET(self):
        address, port = self.connection.getsockname()[:2]
        seen(f"b-http {address}", self.client_address)
        pong = "pong " if self.path == "/ping" else ""
        body = f"{pong}reached {address} {port}\n".encode()
        self.send_response(200)
        self.send_header("Content-Type", "text/plain")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *args):
        pass


IP_PKTINFO = getattr(socket, "IP_PKTINFO", 8)


def reached_echo(sock):
    """Option B's lab: each datagram back from the address it was sent to, with `reached ADDRESS` after it."""
    sock.setsockopt(socket.IPPROTO_IP, IP_PKTINFO, 1)
    while True:
        data, ancillary, _, sender = sock.recvmsg(65535, socket.CMSG_SPACE(12))
        to = None
        for level, kind, value in ancillary:
            if level == socket.IPPROTO_IP and kind == IP_PKTINFO and len(value) >= 12:
                to = value[8:12]
        if to is None:
            continue
        address = socket.inet_ntop(socket.AF_INET, to)
        seen(f"b-udp {address}", sender)
        info = struct.pack("=I4s4s", 0, to, bytes(4))
        try:
            sock.sendmsg([data + f" reached {address}".encode()], [(socket.IPPROTO_IP, IP_PKTINFO, info)], 0, sender)
        except OSError:
            pass


def main():
    # Every socket is bound before the file that says so is written (lab.sh waits for it).
    threads = []
    for family in ADDRESSES:
        echo = bound(family, ADDRESSES[family], 7)
        reflector = bound(family, ADDRESSES[family], 9)
        threads.append(threading.Thread(target=udp, args=(echo, echo, "udp-echo"), daemon=True))
        threads.append(threading.Thread(target=whoami, args=(bound(family, ADDRESSES[family], 8),), daemon=True))
        threads.append(threading.Thread(target=ticker, args=(bound(family, ADDRESSES[family], 9002),), daemon=True))
        threads.append(threading.Thread(target=dns, args=(bound(family, ADDRESSES[family], 53),), daemon=True))
        threads.append(threading.Thread(target=udp, args=(reflector, bound(family, OUTSIDE[family], 9)), daemon=True))
        for port, serve in ((9000, tcp_echo), (9001, mss)):
            server = socket.socket(family, socket.SOCK_STREAM)
            server.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            if family == socket.AF_INET6:
                server.setsockopt(socket.IPPROTO_IPV6, socket.IPV6_V6ONLY, 1)
            server.bind((ADDRESSES[family], port))
            server.listen(16)
            threads.append(threading.Thread(target=serve, args=(server,), daemon=True))
    servers = [http.server.ThreadingHTTPServer((ADDRESSES[socket.AF_INET], 80), Handler),
               Server6((ADDRESSES[socket.AF_INET6], 80), Handler),
               http.server.ThreadingHTTPServer(("0.0.0.0", 8080), Reached)]
    threads.append(threading.Thread(target=reached_echo, args=(bound(socket.AF_INET, "0.0.0.0", 7007),), daemon=True))
    threads += [threading.Thread(target=s.serve_forever, daemon=True) for s in servers]
    for thread in threads:
        thread.start()
    with open("/run/wglab/ready", "w") as ready:
        ready.write("ready\n")
    print("wglab services ready", flush=True)
    for thread in threads:
        thread.join()


main()
