#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""A made-up Android for lab/byte-count/test-run.sh: it answers what run.sh asks of adb, moves the fixture's bytes to and
from the real server.py, and counts them as run 50966200597 showed that Android does: nothing shows until Android counts, which
it does when it is made to and when a tunnel changes; an inside app's bytes are repeated beneath; a new list of the apps left
out takes the VPN away from every app for a moment; and a new tunnel is the apps' network before its engine runs.

    lab/byte-count/test_device.py serve SOCKET POLL    the device; POLL says who may force a poll: shell or root
    lab/byte-count/test_device.py adb ARGS...          one adb command, to the device at $TEST_DEVICE
"""
import collections
import json
import os
import re
import socket
import sys
import threading
import time

IN, OUT = "org.visadahyu.lab.bytefixture", "org.visadahyu.lab.bytefixture.out"
UIDS = {IN: 10201, OUT: 10202, "org.visadahyu.lab.bytefixture.reader": 10203, "org.visadahyu.lab.bytefixture.updated": 10205,
        "org.visadahyu.datapavan.advanced": 10204,
        "com.android.providers.downloads": 10050, "com.google.android.gms": 10060}
FRESH = float(os.environ.get("BYTE_COUNT_FRESH", "16"))
LIMIT = FRESH - 0.5
GAP = 0.08
BOOT = time.time()


class Device:
    def __init__(self, may_poll):
        self.may_poll, self.lock = may_poll, threading.RLock()
        self.android, self.engine = collections.Counter(), collections.Counter()
        self.shown, self.log = {}, []
        self.tunnel, self.left_out, self.setups, self.engine_from, self.query = False, set(), {"kept": 0, "anew": 0}, 0.0, -100.0
        self.gap_until, self.halted, self.whole, self.version = 0.0, set(), False, 1
        # The name of the VPN's interface, what was sent on each, and the first hop's MTU as last measured, which the next start takes.
        self.name, self.tuns, self.mtu, self.narrowest = 0, collections.Counter(), 1500, 1500
        # For product.sh, what the network part says went outside, as it should: the apps left out, each from when and from which
        # counts; the stretches, the newest first; and what moved outside the tunnel for each app.
        self.direct, self.windows, self.stretches, self.off = collections.Counter(), {}, [], None
        # When it last looked and what Android had counted in all then; and up to when that proves its count: only a look that finds more
        # proves what came before the one before it (Reading.kt, Proof). A device at rest proves nothing.
        self.looked, self.proven = (0, 0), 0
        self.access, self.profile, self.pid = True, False, 4_000
        # Whether onboarding is done; and whether every app is held, as after a start by itself while it is not.
        self.onboarded, self.held = True, False
        self.faults = os.environ.get("TEST_FAULT", "").split()

    @staticmethod
    def boot():
        return int((time.time() - BOOT + 1_000) * 1000)

    def window(self, package):
        """The app [package] is left out from now on, or what is said of it begins anew."""
        uid = UIDS[package]
        self.windows[package] = self.boot(), [self.android["wifi", uid, way] for way in (0, 1)], self.services()

    def services(self):
        return [sum(n for (_, uid, w), n in self.engine.items() if uid in (10050, 10060) and w == way) for way in (0, 1)]

    def outside(self):
        with self.lock:
            lines = [f"outside-access {str(self.access).lower()}"]
            here = self.boot(), sum(self.android.values())
            if here[1] > self.looked[1]:
                self.proven = self.looked[0]
            self.looked = here
            for package, (since, base, services) in sorted(self.windows.items()) if not self.held or "held" in self.faults else ():
                most = [self.android["wifi", UIDS[package], way] - base[way] for way in (0, 1)]
                least = [max(0, most[way] - self.services()[way] + services[way]) for way in (0, 1)]
                lines.append(f"outside-app {package} from {since} " + (f"to {self.proven} least {least[0]} {least[1]} most {most[0]} {most[1]}" if self.access and self.proven >= since
                                                                         else "to - least 0 0 most -"))
            return "\n".join(f"  {line}" for line in lines + [f"outside-stretch {s}" for s in self.stretches] + ["outside-end"])

    def moved_outside(self):
        return [sum(n for (p, w), n in self.direct.items() if w == way and p not in self.left_out and ("@" not in p or "elsewhere" in self.faults)) for way in (0, 1)]

    def inside(self, package):
        # An app of another user of the phone, "PACKAGE@USER", is in no tunnel of this one's.
        return self.tunnel and package not in self.left_out and "@" not in package and time.time() >= self.gap_until

    def way(self, package):
        return "inside" if self.inside(package) else "direct"

    def carry(self, package, received, sent, socket_of=None, inside=None, proto="tcp"):
        """IP bytes of [package]; the tunnel sees them as [socket_of]'s, and reads what TCP received once more, from its listener."""
        inside = self.inside(package) if inside is None else inside
        with self.lock:
            places = [("vpn", 1), ("wifi", 0.996)] if inside else [("wifi", 1)]
            for way, n in ((0, received), (1, sent)) if not inside else ():
                self.direct[package, way] += int(n)
            for (network, share), (way, n) in ((p, w) for p in places for w in ((0, received), (1, sent))):
                self.android[network, UIDS[package], way] += int(n * share)
            if inside:
                for way, n in ((0, received), (1, sent)):
                    self.engine[proto, UIDS[socket_of or package], way] += int(n)
                self.tuns[f"tun{self.name}"] += int(sent) + (int(received) if proto == "tcp" else 0)

    def count(self):
        with self.lock:
            self.shown = dict(self.android)

    def set_up(self, how):
        """For a new list, the apps have no VPN for a moment, then the new network, and the engine has it a second later; with the
        list kept, the engine takes the new tunnel and nothing else changes."""
        def done():
            self.setups[how] += 1

        self.count()
        self.name = 1 - self.name
        if how == "anew":
            self.gap_until, self.engine_from = time.time() + GAP, time.time() + 1
            threading.Timer(GAP, self.count).start()
        threading.Timer(1, done).start()

    def set_tunnel(self, up):
        if up != self.tunnel:
            self.count()
            self.name, self.mtu = 1 - self.name, self.narrowest if up else self.mtu
            if not up:
                self.off = self.boot(), self.moved_outside()
            elif self.off:
                moved = [now - was for now, was in zip(self.moved_outside(), self.off[1])]
                if "stretches" in self.faults:
                    moved[0] += 90_000_000
                self.stretches.insert(0, f"user {self.boot() - self.off[0]} moved " + (f"{moved[0]} {moved[1]}" if any(moved) else "unknown"))
        self.tunnel = up
        for package in self.windows if up else ():
            self.window(package)

    def goes_on(self, package, x, op, at, head):
        """An operation that goes on until its case is halted: what it handed to each way, how often its way changed."""
        moved, turns, pace = {"inside": 0, "direct": 0, "none": 0}, 0, int(x.get("pace", 0)) or 1_000_000
        way, stream, until = None, None, time.time() + (int(x["do"].split(":")[1]) / 1000)
        udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        udp.connect(at)
        udp.settimeout(3)
        while x["case"] not in self.halted and time.time() < until:
            now = self.way(package)
            if now != way:
                if way is not None:
                    turns += 1
                    self.log.append(f"{time.time():.3f}  1  2 I ByteFixture: {head} kind=turn at={int(time.time() * 1000)} from={way} to={now}")
                if stream:
                    stream.close()
                way, stream = now, None
            if way == "none":
                moved["none"] += 1
            elif op.startswith("stream"):
                if stream is None:
                    stream = socket.create_connection(at)
                    stream.sendall(f"{op} {x['case']} {way} {pace}\n".encode())
                if op == "stream-up":
                    stream.sendall(b"x" * (pace // 200))
                n = pace // 200 if op == "stream-up" else len(stream.recv(65536))
                self.carry(package, *((n * 0.015, n * 1.03) if op == "stream-up" else (n * 1.03, n * 0.015)), inside=way == "inside")
                moved[way] += n
            else:
                udp.send(f"stream {x['case']} {way} ".encode().ljust(1200, b"."))
                self.carry(package, 0, 1228, inside=way == "inside", proto="udp")
                moved[way] += 1200
            time.sleep(0.005)
        if stream:
            stream.close()
        if not op.startswith("stream"):
            time.sleep(0.2)
            udp.send(f"over {x['case']}".encode())
            udp.recv(64)
        return moved, f" beneath-end=wifi inside={moved['inside']} direct={moved['direct']} none={moved['none']} turns={turns} longest=5"

    def work(self, package, x):
        host, port = x["server"].split(":")
        at = ("127.0.0.1" if host == "10.0.2.2" else host, int(port))
        head = f"run={x['run']} case={x['case']} pkg={package} uid={UIDS[package]}"
        for op, asked in (item.split(":") for item in x["do"].split(",")):
            asked, start, moved, datagrams, error = int(asked), int(time.time() * 1000), 0, 0, None
            while x["net"] != "any" and x["net"] != ("vpn" if self.inside(package) else "direct"):
                time.sleep(0.05)
            vpn, more = self.inside(package), ""
            if op in ("stream-down", "stream-up", "datagrams", "flood"):
                sums, more = self.goes_on(package, x, op, at, head)
                moved = sums["inside"] + sums["direct"]
            elif vpn and time.time() < self.engine_from:
                error = "SocketTimeoutException:Read_timed_out"
            elif op.startswith("tcp"):
                with socket.create_connection(at) as s:
                    s.sendall(f"{op[4:]} {asked} {x['case']} 0\n".encode())
                    if op == "tcp-up":
                        s.sendall(b"x" * asked)
                        s.recv(64)
                        moved = asked
                    while op == "tcp-down" and (got := s.recv(65536)):
                        moved += len(got)
                self.carry(package, *((moved * 1.03, moved * 0.015) if op == "tcp-down" else (moved * 0.015, moved * 1.03)))
            elif op.startswith("udp"):
                with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
                    s.connect(at)
                    s.settimeout(3)
                    if op == "udp-down":
                        s.send(f"down {asked // 1200} {x['case']}".encode())
                        while len(s.recv(2048)) == 1200:
                            datagrams += 1
                    else:
                        for datagrams in range(1, asked // 1200 + 1):
                            s.send(f"up {x['case']} ".encode().ljust(1200, b"."))
                            time.sleep(0.0004)
                        time.sleep(0.2)
                        s.send(f"fin {x['case']}".encode())
                        s.recv(64)
                moved = datagrams * 1200
                self.carry(package, *((datagrams * 1228, 100) if op == "udp-down" else (100, datagrams * 1228)), proto="udp")
            elif op == "download":
                with socket.create_connection(at) as s:
                    s.sendall(f"GET /down/{asked}/{x['case']}/{x.get('pace', 0)} HTTP/1.1\r\n\r\n".encode())
                    moved = len(b"".join(iter(lambda: s.recv(65536), b"")).partition(b"\r\n\r\n")[2])
                # By the provider's own socket, which is in the tunnel whether the app that asked is or not.
                self.carry(package, moved * 1.03, moved * 0.015, "com.android.providers.downloads", inside=self.tunnel)
            self.log.append(f"{time.time():.3f}  1  2 I ByteFixture: {head} kind=op op={op} asked={asked} moved={moved} datagrams={datagrams} "
                            f"vpn={str(vpn).lower()} beneath=wifi{more} start={start} end={int(time.time() * 1000)} "
                            + (f"result=failed error={error}" if error else "result=ok"))
        self.log.append(f"{time.time():.3f}  1  2 I ByteFixture: {head} kind=done at={int(time.time() * 1000)}")

    def netstats(self):
        lines = ["UID stats:"]
        for network, uid in sorted({k[:2] for k in self.shown}):
            received, sent = (self.shown.get((network, uid, way), 0) for way in (0, 1))
            lines += [f"  ident=[{{type={17 if network == 'vpn' else 1}, metered=false, defaultNetwork=true}}] uid={uid} set=DEFAULT tag=0x0",
                      f"      st=1797494400 rb={received} rp=1 tb={sent} tp=1 op=0"]
        return "\n".join(lines)

    @staticmethod
    def since_boot(now):
        """The time since boot as the check reads it, in Android's own seconds: the test's shorter wait counts as the 16."""
        return int((now - BOOT) * 1000 * 16 / FRESH)

    def read(self, asked):
        now, lines = time.time(), []
        if asked["what"] == "counts":
            if now - self.query > LIMIT:
                self.count()
            self.query = now
            lines = [f"q wifi {uid} 2 {self.shown.get(('wifi', uid, 0), 0)} {self.shown.get(('wifi', uid, 1), 0)} 1 1"
                     for uid in sorted({k[1] for k in self.shown})]
        elif asked["what"] == "tuns":
            with self.lock:
                lines = [f"tun {name} 7 {sent} 1 {sent // 1000}" for name, sent in sorted(self.tuns.items())]
        elif asked["what"] == "services":
            lines = ["service 10050", "service 10060"]
        lines = ["me 10203 31", f"at {int(now * 1000)} {self.since_boot(now)}", *lines, "took 5"]
        return 'Broadcast completed: result=0, data="' + "\n".join(lines) + '\n"'

    def service(self, words):
        if not self.tunnel:
            return "No services match"
        if "left-out-set" in words:
            package, on = words[words.index("left-out-set") + 1:][:2]
            (self.left_out.add if on == "on" else self.left_out.discard)(package)
            self.window(package) if on == "on" else self.windows.pop(package, None)
            self.set_up("anew")
            return f"  left-out-set {package} {on}"
        if "outside" in words:
            return self.outside()
        if "profile-apply" in words:
            return "  profile-applied true"
        said = [f"  setups kept {self.setups['kept']} anew {self.setups['anew']}", f"  routes {'whole' if self.whole else 'halves'}",
                f"  routes-held {str(self.held).lower()}",
                f"  mtu {self.mtu} first-hop 1500 -", f"  mtu-narrowest {self.narrowest if self.narrowest < 1500 else '-'}", "  counters " + " ".join(["1"] * 89)]
        if "setup-again" in words:
            self.set_up("kept")
            said.append("  setup-again")
        if "routes-whole" in words:
            self.whole = True
            self.set_up("kept")
            said.append("  routes-whole asked")
        if "first-hop-measure" in words:
            self.narrowest = int(words[words.index("first-hop-measure") + 1])
            said.append(f"  first-hop-measure {self.narrowest}")
        said += ["  log-retention 30 set"] if "log-retention" in words else ["  log-flushed"] if "log-flush" in words else []
        if "log-today" in words:
            with self.lock:
                for proto, uid in sorted({k[:2] for k in self.engine}):
                    received, sent = (self.engine[proto, uid, way] for way in (0, 1))
                    # Payload, but where a way carries acknowledgements alone.
                    down, up = (int(n / 1.036) if n > 0.05 * other else 0 for n, other in ((received, sent), (sent, received)))
                    said.append(f"  log-record {proto} {uid} 10.0.2.2:1 up={up} down={down} ended wire={sent}/{received} - flow=1")
        return "\n".join(said)

    def killed(self):
        self.pid += 1
        # What was kept in its memory went with the process.
        self.stretches = ["itself 90 moved unknown"]
        self.held = not self.onboarded

    def onboarding(self, done):
        self.onboarded = done

    def force_stopped(self):
        self.set_tunnel(False)
        self.held = False

    def another_user(self):
        UIDS.update({f"{package}@10": uid + 1_000_000 for package, uid in UIDS.items() if package.startswith(IN) and "@" not in package})
        return "Success: created user id 10"

    def may_read(self, access):
        if access and not self.access:
            for package in self.windows:
                self.window(package)
        self.access = access

    def switched(self, on):
        self.profile = on

    def slept(self):
        if self.profile:
            self.stretches = []

    def woke(self):
        for package in self.windows if self.profile else ():
            self.window(package)

    def answer(self, words):
        words = words[2:] if words[:1] == ["-s"] else words
        said = " ".join(words)
        x = {words[i + 1]: words[i + 2] for i, w in enumerate(words) if w in ("--es", "--el", "--ez")}
        name = words[words.index("-n") + 1] if "-n" in words else ""
        properties = {"ro.kernel.qemu": "1", "ro.boot.qemu": "1", "ro.build.version.sdk": os.environ.get("TEST_SDK", "31")}
        root = said.startswith("shell su 0 ")
        said = said.replace("shell su 0 ", "shell ", 1)
        for pattern, reply in (
                (r"get-state", lambda: "device"),
                (r"install .*updated-2", lambda: (setattr(self, "version", 2), "Success")[1]),
                (r"install ", lambda: "Success"),
                (r"shell am wait-for-broadcast", lambda: ""),
                (r"uninstall ", lambda: (self.windows.pop(words[-1], None), self.left_out.discard(words[-1]), "Success")[2]),
                (r"shell cat /proc/uptime", lambda: f"{self.boot() / 1000:.2f} 1.00"),
                (r"shell appops set .* GET_USAGE_STATS (allow|ignore)", lambda: self.may_read(words[-1] == "allow")),
                (r"shell pidof ", lambda: str(self.pid)),
                (r"shell run-as \S+ kill -9", self.killed),
                (r"shell run-as .*printf (on|off) ", lambda: self.switched("printf on" in said)),
                (r"shell run-as \S+ rm no_backup/setup$", lambda: self.onboarding(False)),
                (r"shell run-as .*echo seen=", lambda: self.onboarding(True)),
                (r"shell am force-stop ", self.force_stopped),
                (r"shell pm create-user ", self.another_user),
                (r"shell input keyevent KEYCODE_WAKEUP", self.woke),
                (r"shell input keyevent KEYCODE_SLEEP", self.slept),
                (r"shell dumpsys package .*updated$", lambda: f"    versionCode={self.version} minSdk=29 targetSdk=35"),
                (r"logcat .*-s ", lambda: "\n".join(self.log)),
                (r"shell getprop ", lambda: properties.get(words[-1], "test")),
                (r"shell date \+%s$", lambda: str(int(time.time()))),
                (r"shell date \+%H:%M$", lambda: "12:00"),
                (r"shell service check", lambda: "Service package: found"),
                (r"shell cmd package list", lambda: "\n".join(f"package:{p} uid:{u}" for p, u in UIDS.items())),
                (r"shell dumpsys package", lambda: "    pkgFlags=[ DEBUGGABLE HAS_CODE ]"),
                (r"shell appops get", lambda: "ACTIVATE_VPN: allow"),
                (r"shell dumpsys connectivity", lambda: "\n".join(
                    ["Active default network: 101", "  NetworkAgentInfo{network{100} ni{MOBILE CONNECTED extra: }", "  NetworkAgentInfo{network{101} ni{WIFI CONNECTED extra: }"]
                    + (["  NetworkAgentInfo{network{102} ni{VPN CONNECTED extra: } nc{[ OwnerUid: 10204 ]}"] if self.tunnel else []))),
                (r"shell dumpsys netstats --poll", lambda: (self.count(), "Forced poll")[1] if self.may_poll == "shell" or (root and self.may_poll == "root")
                    else "Security exception: Requires one of the following permissions: android.permission.NETWORK_STACK"),
                (r"shell dumpsys netstats", lambda: self.netstats() + "\nend-of-dump" * ("&& echo end-of-dump" in said)),
                (r"shell dumpsys activity service", lambda: self.service(words)),
                (r"shell am broadcast", lambda: self.read(x)),
                (r"shell am start .*network\.MainActivity", lambda: self.set_tunnel(x.get("start") == "true")),
                (r"shell am start .* halt ", lambda: self.halted.add(x["halt"])),
                (r"shell am start -n \S+$", lambda: None),
                (r"shell am start ", lambda: threading.Thread(
                    target=self.work, args=(name.split("/")[0] + (f"@{words[words.index('--user') + 1]}" if "--user" in words else ""), x), daemon=True).start())):
            if re.match(pattern, said):
                return reply() or ""
        return ""


def serve(path, may_poll):
    device, server = Device(may_poll), socket.socket(socket.AF_UNIX)
    server.bind(path)
    server.listen(16)

    def one(conn):
        with conn:
            conn.sendall((device.answer(json.loads(conn.makefile().readline())) + "\n").encode())

    while True:
        threading.Thread(target=one, args=(server.accept()[0],), daemon=True).start()


if __name__ == "__main__":
    if sys.argv[1] == "serve":
        serve(sys.argv[2], sys.argv[3])
    with socket.socket(socket.AF_UNIX) as client:
        client.connect(os.environ["TEST_DEVICE"])
        client.sendall((json.dumps(sys.argv[2:]) + "\n").encode())
        while data := client.recv(65536):
            sys.stdout.buffer.write(data)
