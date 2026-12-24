# SPDX-License-Identifier: Apache-2.0
"""A way to one server of the DNS lab past its censor (scripts/verify-private-dns.sh): the relay as the user's tool
reaches it while the phone's own network blocks it. Listens on ADDRESS:PORT, on the lab's bridge, and passes each
connection to SERVER:SERVER_PORT. Python's standard library only; nothing it passes is kept.

  python3 -I beside.py ADDRESS PORT SERVER SERVER_PORT"""

import socket
import sys
import threading


def pump(source, sink):
    try:
        while data := source.recv(16384):
            sink.sendall(data)
        sink.shutdown(socket.SHUT_WR)
    except OSError:
        pass


def serve(client, server):
    with client:
        try:
            upstream = socket.create_connection(server, timeout=5)
        except OSError as error:
            print(f"no way to {server[0]}:{server[1]}: {error}", flush=True)
            return
        upstream.settimeout(None)
        with upstream:
            back = threading.Thread(target=pump, args=(upstream, client), daemon=True)
            back.start()
            pump(client, upstream)
            back.join()


def main():
    address, port, server, server_port = sys.argv[1:]
    with socket.create_server((address, int(port))) as listener:
        print(f"listening {address}:{port}", flush=True)
        while True:
            client, _ = listener.accept()
            threading.Thread(target=serve, args=(client, (server, int(server_port))), daemon=True).start()


if __name__ == "__main__":
    main()
