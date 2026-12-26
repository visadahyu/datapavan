# SPDX-License-Identifier: Apache-2.0
"""What a program of another maker's sends, and nothing of what it is: `program.py STATE:PACKAGE PORT`, as more.py starts it once it would be on its server.
Mumla's sends 108 bytes fifty times a second; Luanti's joins, and once the file STATE/walks is there sends 57 bytes ten times a second."""
import os
import socket
import sys
import time

state, package = sys.argv[1].rsplit(":", 1)
to = ("127.0.0.1", int(sys.argv[2]))
s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
s.sendto(b"join", to)
mumla = "mumla" in package
size, step = (108, 0.02) if mumla else (57, 0.1)
due = time.monotonic()
# A hard end leaves nobody to stop it: it ends with its test's folder.
while os.path.isdir(state):
    due += step
    time.sleep(max(0, due - time.monotonic()))
    if mumla or os.path.exists(os.path.join(state, "walks")):
        try:
            s.sendto(b"D" * size, to)
        except OSError:
            pass
