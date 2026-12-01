#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Attaches to a debuggable app's process as a Java debugger does, and holds the session, for tests only.

scripts/verify-own-copy.sh uses it to show ADR 0040 decision 4's debugger signal (W9's threat model's fixes, M8):
`adb forward tcp:PORT jdwp:PID` first, then this script opens the JDWP session (the handshake and a debugger's first
question, VirtualMachine.Version) and keeps it open until it is stopped or SECONDS pass. Android counts the app's
debugger as connected for that time. Python's standard library only, so that CI needs no JDK's jdb.

    scripts/jdwp-attach.py PORT SECONDS
"""
import socket
import sys
import time


def main():
    port, seconds = int(sys.argv[1]), float(sys.argv[2])
    with socket.create_connection(("127.0.0.1", port), timeout=10) as session:
        session.sendall(b"JDWP-Handshake")
        answer = b""
        while len(answer) < 14:
            part = session.recv(14 - len(answer))
            if not part:
                sys.exit("the app closed the JDWP connection")
            answer += part
        if answer != b"JDWP-Handshake":
            sys.exit(f"no JDWP handshake: {answer!r}")
        # Length 11, id 1, no flags, command set 1 (VirtualMachine), command 1 (Version).
        session.sendall(bytes([0, 0, 0, 11, 0, 0, 0, 1, 0, 1, 1]))
        print("attached", flush=True)
        time.sleep(seconds)


if __name__ == "__main__":
    main()
