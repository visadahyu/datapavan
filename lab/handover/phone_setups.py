#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""What a setup of Advanced's tunnel costs open connections on a real network: on a phone of the project's own, which lab/handover's
emulators cannot say, since their one router answers what leaves outside the tunnel with a reset.

    lab/handover/phone_setups.py --serial SERIAL --host ADDRESS [--port 8790] [--times 20] [--package PACKAGE]
    lab/handover/phone_setups.py --self-test

ADDRESS is this computer's own on the phone's Wi-Fi, where the script listens, on that address alone, until it ends. On the phone:
Advanced's debug build with its tunnel on, and nobody in a call, which is asked before each setup. The script changes nothing there
but that it has the network part set its tunnel up again, with nothing changed (the debug command "setup-again").

Across each setup two connections of adb's shell go through the tunnel: one that sends a line every 10 ms, and one that rests. Each
says at its end that it lived. One line for each setup:

    setup  3: 14 ms without the tunnel; the busy connection was cut after 181 of 500 lines, the resting one lived; netd destroyed connections 0 times by IPv4, 1 by IPv6

then the sum. The last count is netd's own log line, which no Android from android-16.0.0_r4 on writes: 0 says nothing there. For
M2's repair (ADR 0044, "What netd does"): the same with a build of before it and one of after it. Exit: 0 all setups were made,
whatever they cut; 1 one was not, or another way than with the running engine.
"""
import argparse
import os
import pathlib
import re
import shlex
import socket
import subprocess
import sys
import threading
import time

ROOT = pathlib.Path(__file__).resolve().parents[2]
SERVICE = "org.visadahyu.datapavan.network.NetworkVpnService"
LINES, REST = 500, 8
DESTROYED = re.compile(r"^ *([0-9.]+) .*Destroyed [1-9][0-9]* sockets on ([0-9a-f.:]+)")


class Listener:
    """Takes the connections; each names itself in its first line, and says "end" in its last."""

    def __init__(self, address, port):
        self.heard, self.lock = {}, threading.Lock()
        self.socket = socket.create_server((address, port))
        threading.Thread(target=self.accept, daemon=True).start()

    def accept(self):
        while True:
            try:
                connection, _ = self.socket.accept()
            except OSError:
                return
            threading.Thread(target=self.read, args=(connection,), daemon=True).start()

    def read(self, connection):
        name, lines, ended = None, 0, False
        try:
            with connection, connection.makefile(encoding="ascii", errors="replace") as text:
                for line in text:
                    word = line.strip()
                    if name is None:
                        name = word
                    elif word == "end":
                        ended = True
                        break
                    else:
                        lines += 1
                    with self.lock:
                        self.heard[name] = (lines, ended)
        except OSError:
            pass
        with self.lock:
            self.heard[name] = (lines, ended)

    def of(self, name):
        with self.lock:
            return self.heard.get(name)


class Phone:
    def __init__(self, serial):
        self.serial = serial

    def shell(self, command, seconds=60):
        done = subprocess.run(["adb", "-s", self.serial, "shell", command], stdin=subprocess.DEVNULL, capture_output=True, text=True, timeout=seconds)
        return done.stdout.replace("\r", "")

    def begin(self, command):
        return subprocess.Popen(["adb", "-s", self.serial, "shell", command], stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    def in_call(self):
        """By the checks' own rule (scripts/adb-ui.sh, call_idle), which takes anything it cannot read for a call."""
        script = f". {shlex.quote(str(ROOT / 'scripts/adb-ui.sh'))} >/dev/null 2>&1; call_idle"
        return subprocess.run(["bash", "-c", script], env={**os.environ, "ANDROID_SERIAL": self.serial}, stdin=subprocess.DEVNULL,
                              stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=60).returncode != 0


def said(phone, package, *words):
    """The network part's account of itself: its setups, how the last went, and its routes."""
    dump = phone.shell(" ".join(("dumpsys activity service", f"{package}/{SERVICE}", *words)))
    found = {k: re.search(p, dump, re.M) for k, p in (("setups", r"^ *setups kept (\d+) anew (\d+)$"), ("routes", r"^ *routes (\w+)$"),
                                                      ("running", r"^ *running (\w+)$"), ("away", r"^ *stretch \w+ (\d+|-)(?: \d+| -)?$"))}
    return {k: m.groups() if m else None for k, m in found.items()}


def one(phone, listener, package, host, port, n, pause):
    """One setup under the two connections; its line, and what it cut: (busy, resting, by IPv4, by IPv6), None where it was not made."""
    before = said(phone, package)
    # In whole seconds on a phone: the setup before was many of them ago.
    since = float(phone.shell("date +%s").strip() or 0)
    to = f"nc {host} {port}"
    busy = f"{{ echo busy-{n}; i=0; while [ $i -lt {LINES} ]; do echo $i; i=$((i+1)); sleep 0.01; done; echo end; }} | {to}"
    rests = f"{{ echo rests-{n}; sleep {REST}; echo end; }} | {to}"
    sending = phone.begin(f"({busy}) & ({rests}) & wait")
    pause(2.5)
    if listener.of(f"busy-{n}") is None or listener.of(f"rests-{n}") is None:
        sending.kill()
        return f"setup {n:2}: not made: the phone's connections did not reach this computer", None
    said(phone, package, "setup-again")
    pause(1.5)
    after = said(phone, package)
    try:
        sending.wait(timeout=60)
    except subprocess.TimeoutExpired:
        sending.kill()
    pause(0.5)
    if not before["setups"] or not after["setups"]:
        return f"setup {n:2}: not made: the network part does not answer", None
    kept, anew = (int(b) - int(a) for a, b in zip(before["setups"], after["setups"]))
    if (kept, anew) != (1, 0):
        return f"setup {n:2}: not one that the running engine took: {kept} kept, {anew} anew", None
    four = six = 0
    for line in phone.shell("logcat -d -v epoch -s Netd:I").splitlines():
        hit = DESTROYED.match(line)
        if hit and float(hit[1]) >= since:
            four, six = (four, six + 1) if ":" in hit[2] else (four + 1, six)
    lines, busy_lived = listener.of(f"busy-{n}")
    _, rest_lived = listener.of(f"rests-{n}")
    words = "lived" if busy_lived else f"was cut after {lines} of {LINES} lines"
    return (f"setup {n:2}: {after['away'][0] if after['away'] else '-'} ms without the tunnel; the busy connection {words}, the resting one "
            f"{'lived' if rest_lived else 'was cut'}; netd destroyed connections {four} times by IPv4, {six} by IPv6"), (not busy_lived, not rest_lived, four, six)


def run(phone, package, host, port, times, out=print, pause=time.sleep):
    listener = Listener(host, port)
    port = listener.socket.getsockname()[1]
    state = said(phone, package)
    if not state["running"] or state["running"][0] != "true":
        out("the tunnel is not on, or this is no debug build of Advanced")
        return 1
    out(f"Android {phone.shell('getprop ro.build.version.release').strip()}, the tunnel's routes {state['routes'][0] if state['routes'] else 'not told'}, {times} setups")
    sums, made = [0, 0, 0, 0], 0
    try:
        for n in range(1, times + 1):
            if phone.in_call():
                out(f"setup {n:2}: not made: somebody is in a call on the phone, or that cannot be told. Stopped")
                break
            line, cost = one(phone, listener, package, host, port, n, pause)
            out(line)
            if cost:
                made += 1
                sums = [a + int(b) for a, b in zip(sums, cost)]
    finally:
        listener.socket.close()
    out(f"{made} of {times} setups made: the busy connection was cut in {sums[0]}, the resting one in {sums[1]}; netd destroyed connections "
        f"{sums[2]} times by IPv4, {sums[3]} by IPv6")
    return 0 if made == times else 1


# --- The self-test: a made-up phone whose setups cost what each round says -------------------------------------------------------

class MadeUp:
    """Its shell answers what the script asks, and its connections are real ones to the script's listener."""

    def __init__(self, rounds, running=True, call_at=0):
        self.rounds, self.running, self.call_at = rounds, running, call_at
        self.setups, self.n, self.asked, self.log, self.cut = [3, 0], 0, 0, [], threading.Event()

    def in_call(self):
        self.asked += 1
        return self.asked == self.call_at

    def shell(self, command, seconds=60):
        if "setup-again" in command:
            how = self.rounds[self.n - 1]
            self.setups[1 if "anew" in how else 0] += 0 if "skipped" in how else 1
            for ip, address in (("four", "10.1.10.1"), ("six", "fd00:1::1")):
                if ip in how:
                    self.log.append(f"         {time.time():.3f}   381   407 I Netd    : Destroyed 4 sockets on {address} in 585us")
            self.cut.set()
        if command.startswith("dumpsys"):
            return f"SERVICE x\r\n    running {str(self.running).lower()}\r\n    setups kept {self.setups[0]} anew {self.setups[1]}\r\n    routes whole\r\n    stretch set_up 14 1700000000000\r\n    stretch update 900 -\r\n    stretch-watched no\r\n".replace("\r", "")
        if command.startswith("logcat"):
            return "\n".join([" 5.000 1 2 I Netd    : Destroyed 9 sockets on 10.1.10.1 in 5us", "    1.0 1 2 I Netd : Destroyed 0 sockets on 10.1.10.1"] + self.log)
        return f"{time.time():.3f}\n" if command.startswith("date") else "11\n"

    def begin(self, command):
        self.n += 1
        how, host, port = self.rounds[self.n - 1], *re.search(r"nc (\S+) (\d+)", command).groups()
        cut = self.cut = threading.Event()
        assert f"busy-{self.n};" in command and f"rests-{self.n};" in command and command.endswith("& wait"), command

        def connection(name, lines, dies):
            with socket.create_connection((host, int(port))) as to:
                to.sendall(f"{name}-{self.n}\n".encode())
                for i in range(lines // 2):
                    to.sendall(f"{i}\n".encode())
                cut.wait(5)
                if not dies:
                    to.sendall("".join(f"{i}\n" for i in range(lines // 2)).encode() + b"end\n")
        threads = [] if "deaf" in how else [threading.Thread(target=connection, args=a) for a in (("busy", LINES, "busy" in how), ("rests", 0, "rests" in how))]
        for thread in threads:
            thread.start()

        class Sending:
            def wait(self, timeout):
                for thread in threads:
                    thread.join(timeout)

            def kill(self):
                pass
        return Sending()


def self_test():
    def told(rounds, times=None, **how):
        lines = []
        code = run(MadeUp(rounds, **how), "org.example", "127.0.0.1", 0, times or len(rounds), out=lines.append, pause=lambda s: time.sleep(s / 10))
        return code, lines
    code, lines = told([(), ("busy",), ("busy", "rests", "four", "six"), ("six",)])
    assert code == 0 and lines[0] == "Android 11, the tunnel's routes whole, 4 setups", lines
    assert lines[1] == ("setup  1: 14 ms without the tunnel; the busy connection lived, the resting one lived; netd destroyed connections 0 times by IPv4, 0 by IPv6"), lines
    assert "the busy connection was cut after 250 of 500 lines, the resting one lived; netd destroyed connections 0 times" in lines[2], lines
    assert "was cut after 250 of 500 lines, the resting one was cut; netd destroyed connections 1 times by IPv4, 1 by IPv6" in lines[3], lines
    assert "the resting one lived; netd destroyed connections 0 times by IPv4, 1 by IPv6" in lines[4], lines
    assert lines[5] == "4 of 4 setups made: the busy connection was cut in 2, the resting one in 1; netd destroyed connections 1 times by IPv4, 2 by IPv6", lines
    for how, why in ((("anew",), "not one that the running engine took: 0 kept, 1 anew"), (("skipped",), "not one that the running engine took: 0 kept, 0 anew"),
                     (("deaf",), "not made: the phone's connections did not reach this computer")):
        code, lines = told([(), how])
        assert code == 1 and why in lines[2] and lines[3].startswith("1 of 2 setups made: the busy connection was cut in 0"), (how, lines)
    code, lines = told([(), ()], call_at=2)
    assert code == 1 and "somebody is in a call" in lines[2] and lines[3].startswith("1 of 2 setups made"), lines
    code, lines = told([()], running=False)
    assert code == 1 and lines == ["the tunnel is not on, or this is no debug build of Advanced"], lines
    print("the phone's setups: the self-test passed")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--serial")
    parser.add_argument("--host")
    parser.add_argument("--port", type=int, default=8790)
    parser.add_argument("--times", type=int, default=20)
    parser.add_argument("--package", default="org.visadahyu.datapavan.advanced")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        return self_test()
    if not args.serial or not args.host:
        parser.error("--serial and --host, or --self-test")
    sys.exit(run(Phone(args.serial), args.package, args.host, args.port, args.times))


if __name__ == "__main__":
    main()
