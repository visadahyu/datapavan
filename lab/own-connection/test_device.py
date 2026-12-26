#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""A made-up Android for lab/own-connection/test-run.sh: it answers what run.sh asks of adb, keeps Doze's state as
`dumpsys deviceidle` moves it, opens each app's connection to the real server.py, and gives the engine's trace and the
connection log in the lab's own formats, one small record for each connection. It knows nothing of the night's traffic: that is
check.py's self-test's. Its clock is the file $OWN_CONNECTION_CLOCK, which the script's own sleeps move and nothing else.

    lab/own-connection/test_device.py serve SOCKET PEM MODE   the device; MODE is "plain"; "no-deep": it refuses deep Doze;
                                                              or "stuck": it never lets go of a Doze that was forced
    lab/own-connection/test_device.py adb ARGS...             one adb command, to the device at $TEST_DEVICE
"""
import importlib.util
import json
import os
import pathlib
import re
import socket
import ssl
import sys
import threading
import time

ROOT = pathlib.Path(__file__).resolve().parents[2]
LAB = "org.visadahyu.lab.connfixture"
ADVANCED = "org.visadahyu.datapavan.advanced"


def check():
    spec = importlib.util.spec_from_file_location("check", ROOT / "lab/own-connection/check.py")
    module = importlib.util.module_from_spec(spec)
    sys.modules["check"] = module
    spec.loader.exec_module(module)
    return module


def clock():
    return int(pathlib.Path(os.environ["OWN_CONNECTION_CLOCK"]).read_text(encoding="ascii"))


def reach(address, seconds=60):
    """A connection to the lab's server, which the run starts a moment before, however long this computer takes."""
    until = time.monotonic() + seconds
    while True:
        try:
            return socket.create_connection(address)
        except ConnectionRefusedError:
            if time.monotonic() > until:
                raise
            time.sleep(0.05)


class Device:
    def __init__(self, pem, mode, path):
        self.check, self.mode, self.history_file = check(), mode, path + ".history"
        self.roles = [r.name for r in self.check.roles(0)]
        self.uids = {f"{LAB}.{n}": 10_200 + i for i, n in enumerate([*self.roles, "pushes", "reader"])} | {ADVANCED: 10_300, "com.google.android.gms": 10_100}
        self.light, self.deep, self.enabled, self.forced = "ACTIVE", "ACTIVE", True, False
        self.screen, self.charging, self.tunnel = True, True, False
        self.deaf = False  # Once it was forced: to the first taking back, as a device that adb lost for a moment.
        self.exempt, self.log, self.files, self.number, self.refusals = set(), [], {}, 0, 1
        self.whole, self.visiting = False, None
        self.page, self.profile, self.cleared = None, False, None  # What is on the screen; and under the profile, since when it counts.
        self.left = 0  # When Home was pressed last.
        self.code, self.open, self.typed, self.field = None, False, {}, ""  # The lock's code, once set; whether it is open; what is typed where.
        self.begun, self.flows, self.context = clock(), [], ssl.create_default_context(cafile=pem)
        self.context.check_hostname = False

    def did(self, what):
        with open(self.history_file, "a", encoding="utf-8") as file:
            file.write(what + "\n")
        return ""

    def app(self, package, x):
        """An app opened: its one connection to the lab's server, held open."""
        name, now = package.rpartition(".")[2], clock()
        host, port = x["server"].split(":")
        assert host == "10.0.2.2", "an emulator reaches the computer at 10.0.2.2"
        conn = self.context.wrap_socket(reach(("127.0.0.1", int(port))), server_hostname=f"{name}.bh7.invalid")
        conn.sendall(f"GET /get?role={name}&conn=1&at={now}&size=10 HTTP/1.1\r\n\r\n".encode())
        conn.recv(4096)
        self.flows.append((len(self.flows) + 1, name, now, conn))
        head = f"{now / 1000:.3f}  1  2 I ConnFixture: run={x['run']} role={name} uid={self.uids[package]} at={now} up={now - self.begun} awake={now - self.begun}"
        self.log += [f"{head} {said}" for said in (["kind=fetched size=2000"] if x.get("cmd") == "fetch" else ["kind=shown", "kind=open conn=1 port=1", "kind=left"])]

    def visit(self, package, kind):
        """An app opened before comes back to the screen, or leaves it."""
        now = clock()
        run = re.search(r"run=(\S+)", self.log[0])[1]
        self.log.append(f"{now / 1000:.3f}  1  2 I ConnFixture: run={run} role={package.rpartition('.')[2]} uid={self.uids[package]} at={now} up={now - self.begun} awake={now - self.begun} kind={kind}")
        self.visiting = package if kind == "shown" else None
        return self.did(f"{kind} {package}")

    def idle(self, words):
        what, which = words[0], words[1] if len(words) > 1 else "deep"
        if what == "get":
            return {"force": str(self.forced or self.mode == "stuck").lower(), "light": self.light, "deep": self.deep, "screen": str(self.screen).lower(), "charging": str(self.charging).lower()}[which]
        if words == ["whitelist"]:
            return "\n".join(f"user,{name},{self.uids[name]}" for name in sorted(self.exempt))
        if what in ("whitelist", "tempwhitelist"):
            if what == "whitelist" and which[0] == "+":
                self.exempt.add(which[1:])
                self.did(f"exempt {which[1:]}")
                return f"Added: {which[1:]}"
            return self.did(f"{what} {words[-1]}")
        self.did(" ".join(words))
        if what == "disable":
            self.enabled, self.light, self.deep = False, "ACTIVE", "ACTIVE"
        elif what == "enable":
            self.enabled = True
        elif what == "force-idle":
            if self.screen or self.charging or not self.enabled:
                return "the run forced Doze with the screen on, on the charger or with Doze off"
            if which == "deep" and (self.mode == "no-deep" or self.refusals):
                self.refusals = 0
                return "Unable to go deep idle; stopped at INACTIVE"
            self.forced, self.deaf = True, True
            self.light, self.deep = ("IDLE", "INACTIVE") if which == "light" else ("OVERRIDE", "IDLE")
        elif what == "step":
            self.forced = False
            setattr(self, which, "IDLE_MAINTENANCE")
            return f"Stepped to {which}: IDLE_MAINTENANCE"
        elif what == "unforce" and self.mode != "stuck" and not self.deaf:
            self.forced, self.light, self.deep = False, "ACTIVE", "ACTIVE"
        elif what == "unforce":
            self.deaf = False
        return ""

    def service(self, words):
        """The network part's debug commands (scripts/real-apps/FORMAT.md, section 2)."""
        if not self.tunnel:
            return "No services match"
        self.did("asked Advanced")
        line = " ".join(words)
        trace = self.check.bursttrace
        if "routes-whole" in line:
            # Made whole by a setup, as the network part's own, some seconds later.
            self.whole = True
            return "  routes-whole asked"
        if "profile-apply" in line:
            return "  profile-applied true"
        if "lab-kept" in line:
            return "\n".join(f"  kept-read {(at - self.begun) // 1000} {at // 1000}" for at in range(self.begun, clock(), 300_000))
        if "lab-" not in line and "log-" not in line:
            return f"  routes {'whole' if self.whole else 'halves'}\n  setups kept 0 anew {1 + self.whole}"
        if "lab-trace start" in line:
            return "  lab-trace started 1048576"
        if "lab-trace drain" in line:
            self.number += 1
            events = [(at - self.begun + 1, ident, self.uids[f"{LAB}.{n}"], False, False, 10) for ident, n, at, _ in self.flows]
            self.files[f"trace-{self.number}.bin"] = trace.encode(sorted(events), wall_start=self.begun, boot_start=1, still_on=True)
            return f"  lab-trace drain-started {self.number} {len(events)} 0"
        if "lab-trace poll" in line:
            return f"  lab-trace drained {words[-1]} 1 0"
        if "log-json-poll" in line:
            return f"  log-json {words[-1]} 12"
        if "log-json" in line:
            self.number += 1
            records = [{"kind": "segment", "flow": ident, "uid": self.uids[f"{LAB}.{n}"], "start": at, "end": at + 9, "up": 1, "down": 1,
                        "wireUp": 1, "wireDown": 1, "protocol": 6, "continues": True, "address": "10.0.2.2", "port": 1, "name": f"{n}.bh7.invalid", "state": 3}
                       for ident, n, at, _ in self.flows]
            self.files[f"log-{self.number}.jsonl"] = "".join(json.dumps(r) + "\n" for r in records).encode()
            return f"  log-json-started {self.number}"
        return "  log-retention 30 set" if "log-retention" in line else "  log-flushed"

    def shown(self, page):
        # A screen started again within the second after Home never stopped, and its lock is as it was (run 51829321553).
        if clock() - self.left >= 1000:
            self.open = False
        self.page = page
        return self.did("page " + " ".join(page))

    def screen_dump(self):
        """The page on the screen, as uiautomator writes it."""
        quoted = self.check.module("pages", ROOT / "lab/own-connection/pages.py").quoteattr
        return "".join(["<hierarchy>", *(f'<node resource-id={quoted(tag)} text={quoted(x)} bounds="[0,{90 * i}][900,{90 * i + 80}]" />' for i, (x, tag) in enumerate(self.on_screen())), "</hierarchy>"])

    def on_screen(self):
        """The page's lines, each with its resource-id: "Now" of one app, which states a connection under the profile alone, ten minutes
        after the clear, and there only behind the lock's code; or the audit's page of the fixture that declares the push services, its
        section "Network" closed until it is tapped."""
        if self.page and self.page[0] == "now" and self.profile and not self.open:
            tags = ("lock-code", "lock-open") if self.code else ("lock-set-code", "lock-set-again", "lock-set-save")
            return [("A code", ""), *(("", tag) for tag in tags)]
        pages, lines = self.check.module("pages", ROOT / "lab/own-connection/pages.py"), ["nothing"]
        if self.page and self.page[0] == "now":
            lines = ["Now", self.page[1], "What this view cannot see"]
            lasted = (clock() - self.cleared) // 60_000 if self.cleared and self.page[1].endswith((".fgs", ".player")) else 0
            if lasted >= 10:
                until = time.strftime("%H:%M", time.gmtime(clock() / 1000))
                lines[2:2] = [f"Kept a connection open for {lasted} min while you were not using the app, until {until}.", pages.MEANING]
        elif self.page:
            edition = "advanced" if self.page[1].endswith("advanced") else "basic"
            lines = [f"{LAB}.pushes", "Network"] + (["Push messages and battery", pages.BUILT, pages.OWN[edition], pages.BATTERY] if self.page[-1] == "open" else [])
        return [(line, "now" if line == "Now" else "") for line in lines]

    def tapped(self, x, y):
        text, self.field = self.on_screen()[int(y) // 90]
        if text == "Network":
            self.shown([*self.page, "open"])
        elif self.field == "lock-set-save" and self.typed.get("lock-set-code") and self.typed["lock-set-code"] == self.typed.get("lock-set-again"):
            self.code, self.open = self.typed["lock-set-code"], True
            self.did("code set")
        elif self.field == "lock-open" and self.typed.pop("lock-code", "") == self.code:
            self.open = True
            self.did("code typed")

    def reader(self):
        lines = ["sdk 35", f"service com.google.firebase.MESSAGING_EVENT {LAB}.push"]
        lines += [f"exempt {LAB}.{n} {str(f'{LAB}.{n}' in self.exempt).lower()}" for n in self.roles] + ["events 3", "done"]
        return 'Broadcast completed: result=0, data="' + "\n".join(lines) + '\n"'

    def sampled(self):
        processes = "".join(f"  *APP* UID {self.uids[f'{LAB}.{n}']} ProcessRecord{{1 2:{LAB}.{n}/u0a1}}\n    curProcState=4\n" for n in self.roles)
        return "\n".join([str(clock() // 1000), self.light, self.deep, str(self.screen).lower(), str(self.charging).lower(), processes])

    def answer(self, words):
        words = words[2:] if words[:1] == ["-s"] else words
        said = " ".join(words)
        x = {words[i + 1]: words[i + 2] for i, w in enumerate(words) if w in ("--es", "--el", "--ez")}
        name = words[words.index("-n") + 1] if "-n" in words else ""
        properties = {"ro.kernel.qemu": "1", "ro.boot.qemu": "1", "ro.build.version.sdk": "35"}

        def key(code):
            if code in ("KEYCODE_SLEEP", "KEYCODE_WAKEUP"):
                self.screen = code == "KEYCODE_WAKEUP"
                self.cleared = clock() if self.profile else None
            if code == "KEYCODE_SLEEP":
                self.open = False
            if code == "KEYCODE_HOME":
                self.left = clock()  # The lock closes once the screen has stopped, not with the key: see `shown`.
            if code == "KEYCODE_HOME" and self.visiting:
                self.visit(self.visiting, "left")
            self.did(f"key {code}")

        def battery(what):
            self.charging = what == "reset"
            self.did(f"battery {what}")

        for pattern, reply in (
                (r"get-state", lambda: "device"),
                (r"install ", lambda: "Success"),
                (r"logcat -d .*ConnFixture:I", lambda: "\n".join(self.log)),
                (r"exec-out run-as \S+ cat no_backup/lab/", lambda: self.files[words[-1].rpartition("/")[2]]),
                (r"shell run-as \S+ rm -f no_backup/lab/", lambda: self.files.pop(words[-1].rpartition("/")[2], None) and ""),
                (r"shell getprop ", lambda: properties.get(words[-1], "test")),
                (r"shell date \+%s; dumpsys deviceidle get light;", self.sampled),
                (r"shell date \+%s$", lambda: str(clock() // 1000)),
                (r"shell input keyevent ", lambda: key(words[-1])),
                (r"shell service check", lambda: "Service package: found"),
                (r"shell cmd package list", lambda: "\n".join(f"package:{p} uid:{u}" for p, u in self.uids.items())),
                (r"shell dumpsys package", lambda: "    pkgFlags=[ DEBUGGABLE HAS_CODE ]"),
                (r"shell appops get", lambda: "ACTIVATE_VPN: allow"),
                (r"shell dumpsys connectivity", lambda: "\n".join(
                    ["Active default network: 101", "  NetworkAgentInfo{network{100} ni{MOBILE CONNECTED extra: }", "  NetworkAgentInfo{network{101} ni{WIFI CONNECTED extra: }"]
                    + (["  NetworkAgentInfo{network{102} ni{VPN CONNECTED extra: } nc{[ OwnerUid: 10300 ]}"] if self.tunnel else []))),
                (r"shell (dumpsys|cmd) deviceidle", lambda: self.idle(words[3:])),
                (r"shell dumpsys battery ", lambda: battery(words[-1])),
                (r"shell dumpsys activity service", lambda: self.service(words)),
                (r"shell am broadcast .*ConnReader", self.reader),
                (r"shell am broadcast .*ConnCommand", lambda: (self.did("woken"), self.app(name.split("/")[0], x))[0]),
                (r"shell am start .*network\.MainActivity .*--ez now true", lambda: self.shown(["now", x["now_package"]])),
                (r"shell am start .*network\.MainActivity", lambda: setattr(self, "tunnel", x.get("start") == "true")),
                (r"shell am start .*screen_for_tests app:", lambda: self.shown(["audit", name.split("/")[0]])),
                (r"shell input tap \d+ \d+$", lambda: self.tapped(*words[-2:])),
                (r"shell input text ", lambda: self.typed.__setitem__(self.field, words[-1])),
                (r"shell cat /data/local/tmp/kept-page\.xml", self.screen_dump),
                (r"shell wm size", lambda: "Physical size: 1080x2400"),
                (r"shell date \+%z$", lambda: "+0000"),
                (r"shell run-as \S+\.advanced sh -c .*printf (on|off) ", lambda: setattr(self, "profile", "printf on" in said)),
                (r"shell am start .*ConnFixture", lambda: self.app(name.split("/")[0], x) if "server" in x else self.visit(name.split("/")[0], "shown") if name.startswith(f"{LAB}.returns/")
                 else self.did(f"opened {name.split('/')[0]}"))):
            if re.match(pattern, said):
                return reply() or ""
        return ""


def serve(path, pem, mode):
    device, server = Device(pem, mode, path), socket.socket(socket.AF_UNIX)
    server.bind(path)
    server.listen(16)

    def one(conn):
        with conn:
            answer = device.answer(json.loads(conn.makefile().readline()))
            conn.sendall(answer if isinstance(answer, bytes) else (answer + "\n").encode())

    while True:
        threading.Thread(target=one, args=(server.accept()[0],), daemon=True).start()


if __name__ == "__main__":
    if sys.argv[1] == "serve":
        serve(*sys.argv[2:5])
    with socket.socket(socket.AF_UNIX) as client:
        client.connect(os.environ["TEST_DEVICE"])
        client.sendall((json.dumps(sys.argv[2:]) + "\n").encode())
        while data := client.recv(65536):
            sys.stdout.buffer.write(data)
