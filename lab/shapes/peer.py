#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The shell app's other end (lab/shapes-app): gives it its plan, plays the peer's side of it, and keeps the app's log.

    python3 -I lab/shapes/peer.py --plans DIR --out DIR [--bind 127.0.0.1] [--port 18850] [--also PORT] [--count N] [--tls DIR]

--plans: a folder of NAME.plan files (plans.py). --out: a folder that gets one folder a session, NAME/, with the plan as it was
given, the app's log and a line on what the peer sent and received; a session it holds already is refused. One that
broke off leaves its line in ledger.tsv there. --count: stop
after so many sessions whole; by default on SIGTERM or SIGINT.

Ports, all on --bind, which must be a private or loopback IPv4 address (an emulator reaches the host's 127.0.0.1 as
10.0.2.2): PORT for the plan and the log (TCP), PORT + 1 for datagrams, PORT + 2 for a TCP connection, PORT + 3 for a TLS
one, whose certificate is made anew at each start and named to the app by its hash. One session at a time. --tls: a folder with
key.pem and cert.pem to use instead, for a place without openssl; `--tls DIR --make-tls` makes them there and ends.

--also: a second peer on this port and the three after it, for a second app at the same time. Where a plan says that several apps are played
in its session (situations.py: `made cell`, `made apps`), the peers say `go` to all of them at once, or to none.

A session: the app says `shapes 1 NAME`; the peer answers `plan LENGTH SHA256 CERTIFICATE_SHA256` and the plan, or `no WORDS`; the app
opens the channels the plan uses, says `ready`, and the peer `go`: both begin half a second later. At the end the app sends
`log LENGTH` and its log, and the peer says `bye`. All of it is before or after the session's own time.
"""
import argparse
import hashlib
import ipaddress
import os
import select
import signal
import socket
import ssl
import subprocess
import sys
import tempfile
import threading
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import applog  # noqa: E402
import plans  # noqa: E402
import scoring  # noqa: E402

PORT = 18850
START_AFTER = 0.5
LARGEST_LOG = 64 * 1024 * 1024
HELLO, HELLO_BACK, FRAME, MARK = b"H", b"h", b"D", b"M"


def private(text):
    """The IPv4 address `text`, refused unless it is private (RFC 1918) or loopback."""
    address = ipaddress.IPv4Address(text)
    nets = ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "127.0.0.0/8")
    if not any(address in ipaddress.IPv4Network(n) for n in nets):
        raise ValueError(f"{text} is not a private or loopback address")
    return str(address)


class Refused(Exception):
    """A session the peer does not play."""


class Gone(Exception):
    """A connection whose app went away before its turn came: no session."""


def left(conn):
    """Whether the other side has ended the connection, and nothing it said is waiting."""
    try:
        return bool(select.select([conn], [], [], 0)[0]) and not conn.recv(1, socket.MSG_PEEK)
    except OSError:
        return True


class Together:
    """Where the apps of one session wait for each other before they begin."""

    WAIT_S = 15  # an app waits 20 for the peer's word

    def __init__(self):
        self.lock, self.barriers = threading.Lock(), {}

    def wait(self, plan):
        n = int(plan.made.get("apps", 1))
        if n < 2:
            return
        name = plan.made["cell"]
        with self.lock:
            barrier = self.barriers.get(name)
            if barrier is None or barrier.broken:
                barrier = self.barriers[name] = threading.Barrier(n)
        try:
            barrier.wait(self.WAIT_S)
        except threading.BrokenBarrierError:
            raise Refused(f"not all {n} apps of {name} came") from None


class Peer:
    def __init__(self, plans_dir, out, bind="127.0.0.1", port=PORT, say=lambda words: None, tls=None, together=None, refused=None):
        self.refused = refused  # where the log of a session goes that does not fit its plan; None: nowhere
        self.together = together or Together()
        self.plans, self.out, self.say = plans_dir, out, say
        self.bind = private(bind)
        self.stopping = threading.Event()
        self.done = 0
        self.playing = None  # the plan of the session being played
        self.named = "-"  # the session that the app asked for
        self.app = None  # the address the session's datagrams come from
        self.received = {}
        self.lock = threading.Lock()
        self.listeners = {}
        self.sockets = []
        try:
            self.control = self._listen(port)
            self.port = self.control.getsockname()[1]
            self.datagrams = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            self.sockets.append(self.datagrams)
            self.datagrams.bind((self.bind, self.port + 1))
            self.datagrams.settimeout(0.25)
            self.listeners = {"t": self._listen(self.port + 2), "s": self._listen(self.port + 3)}
            self.tls, self.certificate = _tls(tls)
        except BaseException:
            self.close()
            raise

    def _listen(self, port):
        s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        self.sockets.append(s)
        s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        s.bind((self.bind, port))
        s.listen(4)
        s.settimeout(0.25)
        return s

    def close(self):
        for s in self.sockets:
            s.close()

    def run(self, count=0):
        """Plays sessions until stopped, or until `count` of them were whole."""
        reader = threading.Thread(target=self._datagrams)
        reader.start()
        try:
            while not self.stopping.is_set() and not (count and self.done >= count):
                try:
                    conn, _ = self.control.accept()
                except TimeoutError:
                    continue
                with conn:
                    try:
                        self._session(conn)
                        self.done += 1
                    except Gone:
                        self.say(f"gone before its turn: {self.named}")
                    except (Refused, OSError, ValueError) as e:
                        # By its name: a runner that waits for another session is not to take it for that one's.
                        self.say(f"session failed: {self.named}: {type(e).__name__}: {e}")
                        if self.playing:
                            scoring.write_ledger(os.path.join(self.out, self.playing.session), self.playing.session, self.playing.name,
                                                 self.playing.made["pool"], f"not whole: {type(e).__name__}: {e}")
        finally:
            self.stopping.set()
            reader.join()
            self.close()

    def _datagrams(self):
        while not self.stopping.is_set():
            try:
                data, source = self.datagrams.recvfrom(65536)
            except TimeoutError:
                continue
            except OSError:
                return
            if data[:1] == HELLO:
                self.app = source
                self.datagrams.sendto(HELLO_BACK, source)
            elif data[:1] != MARK:
                self._count("u", len(data))

    def _count(self, channel, size):
        with self.lock:
            n, total = self.received.get(channel, (0, 0))
            self.received[channel] = (n + 1, total + size)

    def _session(self, conn):
        self.playing, self.named = None, "-"
        conn.settimeout(15)
        words = conn.makefile("rb")
        hello = words.readline(200).decode("ascii", "replace").split()
        if len(hello) == 3 and plans.NAME.fullmatch(hello[2]):
            self.named = hello[2]
        # It waited while another was played, and its app was ended meanwhile: its second try is not to be taken for begun by it.
        if left(conn):
            raise Gone
        try:
            plan, text = self._plan(hello)
        except Refused as e:
            conn.sendall(f"no {e}\n".encode("ascii"))
            raise
        self.playing = plan
        self.say(f"session begun: {plan.session}")
        self._leave_none_waiting()
        folder = os.path.join(self.out, plan.session)
        self.app, self.received = None, {}  # before the app has the plan, and may greet
        conn.sendall(f"plan {len(text)} {hashlib.sha256(text).hexdigest()} {self.certificate}\n".encode("ascii") + text)
        streams = {}
        try:
            used = {s.channel for s in plan.sends}
            for channel in sorted(used & {"t", "s"}):
                streams[channel] = self._stream(channel)
            if words.readline(200) != b"ready\n":
                raise Refused("the app was not ready")
            if self.app is None:
                raise Refused("no greeting on the datagrams' port")
            self.together.wait(plan)
            conn.sendall(b"go\n")
            if "cell" in plan.made:  # when the plan's time begins, for a runner that acts within it
                self.say(f"session goes: {plan.session} {time.time_ns() // 1_000_000 + int(START_AFTER * 1000)}")
            start = time.monotonic() + START_AFTER
            over = threading.Event()
            players = [threading.Thread(target=self._play, args=(plan, c, streams.get(c), start, over)) for c in sorted(used)]
            for p in players:
                p.start()
            try:
                conn.settimeout(plan.seconds + 60)
                line = words.readline(200).decode("ascii", "replace").split()
                if len(line) != 2 or line[0] != "log" or not line[1].isdigit() or int(line[1]) > LARGEST_LOG:
                    raise Refused("no log came")
                for p in players:
                    p.join()
            finally:
                # An app that went away has nobody to be played to. A datagram has no connection to fail with, so the players would go on to the plan's end, and
                # keep the peer from every session that comes meanwhile (the trial of 2026-12-24: for as long as six minutes).
                over.set()
                for p in players:
                    p.join()
            log = words.read(int(line[1]))
            try:
                applog.check(applog.parse(log.decode("ascii")), plan)
            except ValueError:
                if self.refused:
                    kept = os.path.join(self.refused, f"{plan.session}-{time.strftime('%H%M%S', time.gmtime())}.log")
                    os.makedirs(self.refused, exist_ok=True)
                    with open(kept, "wb") as f:
                        f.write(log)
                raise
            os.makedirs(folder)
            for name, content in (("session.plan", text), ("app.log", log), ("peer.txt", self._told(plan))):
                with open(os.path.join(folder, name), "wb") as f:
                    f.write(content)
            conn.sendall(b"bye\n")
            self.say(f"session whole: {plan.session}")
        finally:
            for s in streams.values():
                s.close()

    def _plan(self, hello):
        if len(hello) != 3 or hello[:2] != ["shapes", "1"] or not plans.NAME.fullmatch(hello[2]) or hello[2].startswith("."):
            raise Refused("not a greeting")
        path = os.path.join(self.plans, hello[2] + ".plan")
        if not os.path.isfile(path):
            raise Refused(f"no plan {hello[2]}")
        if os.path.exists(os.path.join(self.out, hello[2])):
            raise Refused(f"{hello[2]} was played already")
        with open(path, "rb") as f:
            text = f.read()
        plan = plans.parse(text.decode("ascii"))
        if plan.session != hello[2]:
            raise Refused("a plan of another name")
        return plan, text

    def _leave_none_waiting(self):
        """Drops the connections of a session that broke off before the peer took them: the next one's are its own."""
        for listener in self.listeners.values():
            listener.settimeout(0)
            try:
                while True:
                    listener.accept()[0].close()
            except (BlockingIOError, TimeoutError):
                pass

    def _stream(self, channel):
        """The app's connection on a channel, read and dropped as it comes."""
        self.listeners[channel].settimeout(15)
        conn, _ = self.listeners[channel].accept()
        conn.settimeout(15)
        conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        if channel == "s":
            conn = self.tls.wrap_socket(conn, server_side=True)
        # A bound on both ways, not a blocking socket: a read that waits would hold the TLS connection from the sender.
        conn.settimeout(5)
        threading.Thread(target=self._drop, args=(channel, conn), daemon=True).start()
        return conn

    def _drop(self, channel, conn):
        while True:
            try:
                data = conn.recv(65536)
            except TimeoutError:
                continue
            except (OSError, ValueError):
                return
            if not data:
                return
            self._count(channel, len(data))

    def _play(self, plan, channel, stream, start, over):
        """The peer's sends on one channel, each at its time, until the session is over; one that is late by more than the app's own bound is left out."""
        for s in plan.sends:
            if s.side != plans.PEER or s.channel != channel:
                continue
            due = start + s.us / 1e6
            while (wait := due - time.monotonic()) > 0:
                time.sleep(min(wait, 0.25))
                if self.stopping.is_set() or over.is_set():
                    return
            if -wait > applog.LATE_MS / 1000:
                self._count("late", 1)
                continue
            payload = (FRAME * s.size)[: s.size]
            try:
                self.datagrams.sendto(payload, self.app) if channel == "u" else stream.sendall(payload)
            except (OSError, ValueError):
                return  # the app went away; its missing log says so

    def _told(self, plan):
        lines = [f"received {c} {n} {size}" for c, (n, size) in sorted(self.received.items()) if c != "late"]
        late = self.received.get("late", (0, 0))[0]
        return ("\n".join(lines + [f"late {late}", f"sends {sum(1 for s in plan.sends if s.side == plans.PEER)}"]) + "\n").encode("ascii")


def make_tls(folder):
    """A key and a certificate of its own, made now, into `folder`."""
    subprocess.run(
        ["openssl", "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:prime256v1", "-nodes", "-days", "30",
         "-subj", "/CN=shapes lab peer", "-keyout", os.path.join(folder, "key.pem"), "-out", os.path.join(folder, "cert.pem")], check=True, capture_output=True)


def _tls(folder=None):
    """A server's TLS context with the certificate in `folder`, by default one made now, and the SHA-256 of that certificate."""
    if folder is None:
        with tempfile.TemporaryDirectory() as made:
            make_tls(made)
            return _tls(made)
    cert = os.path.join(folder, "cert.pem")
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.minimum_version = ssl.TLSVersion.TLSv1_3
    context.load_cert_chain(cert, os.path.join(folder, "key.pem"))
    with open(cert, encoding="ascii") as f:
        return context, hashlib.sha256(ssl.PEM_cert_to_DER_cert(f.read())).hexdigest()


def main():
    parser = argparse.ArgumentParser(description="The shell app's other end (lab/shapes/README.md).")
    parser.add_argument("--plans")
    parser.add_argument("--out")
    parser.add_argument("--bind", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=PORT)
    parser.add_argument("--also", type=int)
    parser.add_argument("--count", type=int, default=0)
    parser.add_argument("--refused")
    parser.add_argument("--tls")
    parser.add_argument("--make-tls", action="store_true")
    args = parser.parse_args()
    if args.make_tls and args.tls:
        make_tls(args.tls)
        return 0
    if args.make_tls or not (args.plans and args.out):
        parser.error("--plans and --out, or --tls and --make-tls")
    os.makedirs(args.out, exist_ok=True)
    say, together, second = lambda words: print(words, flush=True), Together(), None
    try:
        peer = Peer(args.plans, args.out, args.bind, args.port, say, args.tls, together, args.refused)
        if args.also:
            second = Peer(args.plans, args.out, args.bind, args.also, say, args.tls, together, args.refused)
    except (OSError, ValueError, OverflowError) as e:
        print(f"peer.py: {type(e).__name__}: {e}", file=sys.stderr)
        return 1
    for number in (signal.SIGTERM, signal.SIGINT):
        signal.signal(number, lambda *_: [p.stopping.set() for p in (peer, second) if p])
    if second:
        threading.Thread(target=second.run, daemon=True).start()
    print(f"peer ready on {args.bind}:{peer.port}", flush=True)
    peer.run(args.count)
    return 0 if not args.count or peer.done >= args.count else 1


if __name__ == "__main__":
    sys.exit(main())
