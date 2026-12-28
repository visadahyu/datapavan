#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The handover check's server, on the emulator's host: it takes the fixtures' marks (lab/handover/fixture) so that their
connections are made and go on, reads them and answers nothing, but for a connection that begins with "answer?", which gets
"yes": the fixture asks so whether what comes from the network reaches it. What left the virtual phone is read from the emulator's own
capture (lab/handover/check.py), never from here.

    lab/handover/server.py ROUTED STRAIGHT DOWNLOADS   TCP and UDP on the first two ports of this computer's loopback, where the
                                                       emulator's 10.0.2.2 leads: the routed app's, and the one passed straight on's;
                                                       and TCP on the third, where adb leads the lab's tool (lab/handover/run.sh)
    lab/handover/server.py --self-test

A connection to the third that asks "download?RUN/CASE;" is sent marks without end, RATE bytes a second, each RECORD bytes long with a
number that no other mark of this server has: so that any piece of a download that is two marks long tells in the capture what it is.
"""
import itertools
import re
import selectors
import socket
import sys
import threading
import time

# A download's bytes: marks of RECORD bytes, a block of them at a time, RATE bytes a second, as from a quick mobile network.
RECORD, BLOCK, RATE = 64, 65_536, 4_000_000
ASKED = re.compile(rb"download\?([a-z0-9]{1,16}/[a-z0-9-]{1,20});")
BLOCKS = itertools.count()


def listen(port):
    tcp = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    tcp.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    tcp.bind(("127.0.0.1", port))
    tcp.listen(256)
    udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    udp.bind(("127.0.0.1", tcp.getsockname()[1]))
    return tcp, udp


def serve(sockets, stop=None):
    chosen = selectors.DefaultSelector()
    for one in sockets:
        one.setblocking(False)
        chosen.register(one, selectors.EVENT_READ, "listens" if one.type == socket.SOCK_STREAM else "reads")
    while stop is None or not stop.is_set():
        for key, _ in chosen.select(0.2):
            try:
                if key.data == "listens":
                    connection, _ = key.fileobj.accept()
                    connection.setblocking(False)
                    chosen.register(connection, selectors.EVENT_READ, "connection")
                    continue
                got = key.fileobj.recv(65536)
                if key.data == "connection" and got.startswith(b"answer?"):
                    key.fileobj.send(b"yes")
                elif key.data == "connection" and not got:
                    chosen.unregister(key.fileobj)
                    key.fileobj.close()
            except BlockingIOError:
                pass
            except OSError:
                if key.data == "connection":
                    chosen.unregister(key.fileobj)
                    key.fileobj.close()


def marks(of):
    """The next block of a download, `of` being its run and case."""
    first = next(BLOCKS) * (BLOCK // RECORD)
    return b"".join((b"download/%s/%08d;" % (of, number % 10**8)).ljust(RECORD, b".") for number in range(first, first + BLOCK // RECORD))


def download(connection):
    """Sends the connection the marks it asks for until it ends, or takes nothing for half a minute."""
    with connection:
        try:
            connection.settimeout(30)
            asked = b""
            while not (of := ASKED.match(asked)):
                got = connection.recv(256)
                if not got or len(asked) > 64:
                    return
                asked += got
            due = time.monotonic()
            while True:
                connection.sendall(marks(of[1]))
                # One that took nothing for a while is not sent the rest at once.
                due = max(due + BLOCK / RATE, time.monotonic() - BLOCK / RATE)
                time.sleep(max(0, due - time.monotonic()))
        except OSError:
            pass


def hand_out(listener):
    while True:
        threading.Thread(target=download, args=(listener.accept()[0],), daemon=True).start()


def downloads():
    """The self-test of what a download is sent."""
    listener = listen(0)[0]
    port = listener.getsockname()[1]
    threading.Thread(target=hand_out, args=(listener,), daemon=True).start()
    seen = set()
    # The first asks in two pieces, the second for another case, after the first closed in the middle.
    for case, asked in (("download-kept", (b"download?h1/down", b"load-kept;")), ("download", (b"download?h1/download;",))):
        with socket.create_connection(("127.0.0.1", port), 3) as one:
            one.settimeout(3)
            for piece in asked:
                one.sendall(piece)
                time.sleep(0.05)
            begun, got = time.monotonic(), b""
            while time.monotonic() - begun < 0.4:
                got += one.recv(65536)
            took = time.monotonic() - begun
        marks = [got[i:i + RECORD] for i in range(0, len(got) - RECORD + 1, RECORD)]
        numbers = [int(re.fullmatch(rb"download/h1/%s/([0-9]{8});\.*" % case.encode(), one)[1]) for one in marks]
        # Within a block they follow each other. Between two of its blocks another download may have taken some: the first's thread goes on
        # until it hears that its connection is closed, which a busy computer shows (CI run 52239306915).
        of_block = BLOCK // RECORD
        assert all(b == a + 1 or (b > a and b % of_block == 0) for a, b in zip(numbers, numbers[1:])), "a download's marks do not follow each other"
        assert not seen & set(numbers), "two downloads have a mark in common"
        seen |= set(numbers)
        # What waited in the sockets as the clock began comes on top of the rate.
        assert BLOCK <= len(got) <= RATE * (took + 0.5), f"{len(got)} bytes in {took:.2f} s"
    for asked in (b"download?h1/Kept;", b"handover/h1/", b"x" * 200):
        with socket.create_connection(("127.0.0.1", port), 3) as one:
            one.settimeout(3)
            one.sendall(asked)
            one.shutdown(socket.SHUT_WR)
            assert one.recv(1) == b"", "asked for no download, the server sent one"


def self_test():
    stop = threading.Event()
    tcp, udp = listen(0)
    port = tcp.getsockname()[1]
    thread = threading.Thread(target=serve, args=((tcp, udp), stop))
    thread.start()
    try:
        # A connection reset, one closed and a datagram leave the next connection as good as the first.
        for reset in (True, False, False):
            with socket.create_connection(("127.0.0.1", port), 3) as one, socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as datagram:
                datagram.sendto(b"mark", ("127.0.0.1", port))
                for _ in range(100):
                    one.sendall(b"mark" * 1000)
                if reset:
                    one.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, b"\1\0\0\0\0\0\0\0")
                else:
                    one.shutdown(socket.SHUT_WR)
                    one.settimeout(3)
                    assert one.recv(1) == b"", "the server answered"
        with socket.create_connection(("127.0.0.1", port), 3) as one:
            one.settimeout(3)
            one.sendall(b"answer?")
            assert one.recv(8) == b"yes", "asked, the server did not answer"
    finally:
        stop.set()
        thread.join()
    downloads()
    print("the handover server's self-test passed")


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    elif len(sys.argv) == 4:
        threading.Thread(target=hand_out, args=(listen(int(sys.argv[3]))[0],), daemon=True).start()
        serve([one for port in sys.argv[1:3] for one in listen(int(port))])
    else:
        sys.exit(__doc__)
