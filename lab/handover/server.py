#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The handover check's server, on the emulator's host: it takes the fixtures' marks (lab/handover/fixture) so that their
connections are made and go on, reads them and answers nothing, but for a connection that begins with "answer?", which gets
"yes": the fixture asks so whether what comes from the network reaches it. What left the virtual phone is read from the emulator's own
capture (lab/handover/check.py), never from here.

    lab/handover/server.py PORT PORT     TCP and UDP on both ports of this computer's loopback, where the emulator's
                                         10.0.2.2 leads: the routed app's, and the one passed straight on's
    lab/handover/server.py --self-test
"""
import selectors
import socket
import sys
import threading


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
    print("the handover server's self-test passed")


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    elif len(sys.argv) == 3:
        serve([one for port in sys.argv[1:] for one in listen(int(port))])
    else:
        sys.exit(__doc__)
