#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""A made-up Android for lab/handover/test-run.sh: it answers what run.sh asks of adb, and writes the capture that the
emulator would, with the fixtures' packets in it while the tunnel is up, being replaced, or gone. Its Android is $TEST_SDK's, 35
by default; the fixtures say that they began as many new flows as the real ones do in the time that the real run takes.

    lab/handover/test_device.py serve SOCKET CAPTURE [FAULT]   the device; FAULT: leaks (a lookup leaves while nothing is done),
                                                               breaks (the lab's VPN comes up the first two times alone),
                                                               heedless (routes in halves are made whole while an app
                                                               sends, and not at the end of their time; and the network
                                                               part's own test of Android's filter always says no; and some of a
                                                               download leaves as the tunnel is set up again)
    lab/handover/test_device.py adb ARGS...                    one adb command, to the device at $TEST_DEVICE
"""
import json
import os
import pathlib
import re
import socket
import struct
import sys
import threading
import time

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import check  # noqa: E402

ADVANCED, FIXTURE = "org.visadahyu.datapavan.advanced", "org.visadahyu.lab.handoverfixture"
UIDS = {ADVANCED: 10204, f"{FIXTURE}.routed": 10201, f"{FIXTURE}.straight": 10202, f"{FIXTURE}.other": 10203,
        "org.visadahyu.lab.gapsobserver": 10205}
TOOL, TOOL_PORT = "org.visadahyu.datapavan.testtool", "10870"


class Wire(check.MadeUp):
    """check.py's made-up packets, written to the capture as they are made, at the time they are made."""

    def __init__(self, path):
        self.frames, self.lock, self.file = [], threading.RLock(), open(path, "wb")
        self.file.write(struct.pack("<IHHiIII", 0xA1B2C3D4, 2, 4, 0, 0, 65535, 1))

    @property
    def clock(self):
        return time.time()

    @clock.setter
    def clock(self, _):
        pass

    def ip(self, *args, **kwargs):
        with self.lock:
            super().ip(*args, **kwargs)
            at, frame = self.frames.pop()
            self.file.write(struct.pack("<IIII", int(at), int(at % 1 * 1e6), len(frame), len(frame)) + frame)
            self.file.flush()


class Device:
    def __init__(self, capture, fault):
        self.wire, self.fault, self.log, self.running = Wire(capture), fault, [], {}
        self.installed, self.tunnel, self.gone_until, self.setups = set(), False, 0.0, {"kept": 0, "anew": 0}
        self.settings, self.always_on, self.locked, self.address = {}, False, False, "common"
        self.link, self.narrowest, self.mtu = 1500, 1500, 1500
        self.meant, self.returns, self.observer, self.pid = False, 0, False, 4321
        # The service beside the tunnel's; a new process stopped before its tunnel is up, and whether that one was due; a tunnel
        # that only the job can bring back; how often the lab's VPN was started.
        self.keeper, self.stopped, self.due, self.untold, self.observed = False, False, False, False, 0
        # The consent of the lab's VPN: how often it was given, and how often it was read since.
        self.given, self.read = 0, 0
        # An install that Android has not told of yet, as far as the network part knows, and the tunnel's routes.
        self.fresh, self.routes = False, "whole"
        # Whether an app goes through the tool, the cases whose traffic rests, whether a quiet moment is looked for, and for how many
        # ms every app is spared, a quarter of them here.
        self.chained, self.resting, self.looks, self.spare = False, set(), False, 600_000
        # The lab's tool: installed, listening, taking the emulator's own address for the phone's; adb's way to the lab's server; whether the
        # network part found it since its start; and the cases in which a download goes on, and the number of the server's next mark.
        self.tool, self.listens, self.led, self.found, self.downloads, self.marks = False, False, False, False, set(), 0
        # Whether Android's filter holds Advanced itself, and how often the network part's own test of it was asked.
        self.cut, self.own = False, 0
        # When the user's list is taken, where it waits.
        self.turn = "none"
        # When the tunnel came up; a crash that Android writes down, with a second process of the same name.
        self.since, self.dying = 0, 0.0
        self.stretches, self.taken, self.quiet, self.netd, self.holds = [], {}, None, [], []
        # A wipe: whether it ran, whether the running tunnel has its copy, whether every app is held, and Android's job.
        self.wiped, self.frozen, self.held, self.job = False, False, False, False

    def way(self):
        """The way Android gives a new socket now."""
        return "inside" if self.tunnel and time.time() >= self.gone_until else "none" if self.locked else "direct"

    def say(self, x, pkg, rest):
        self.log.append(f"{time.time():.3f}  1  2 I HandoverFixture: run={x['run']} case={x.get('case') or x.get('ask')} pkg={pkg} {rest}")

    def work(self, pkg, x, number=0):
        """One fixture's case: something of each kind every 5 ms, by the way there is."""
        self.wire.run, self.wire.ports = x["run"], tuple(int(p) for p in os.environ["TEST_PORTS"].split(","))[:2]
        name, routed, last, kinds = x["case"], pkg.endswith("routed"), None, x["do"].split(",")
        self.say(x, pkg, f"kind=begin at={int(time.time() * 1000)}")
        direct, inside, gap, before = 0, 0.0, int(x.get("gap", 0)), time.time()
        while self.running.get((pkg, name)):
            number, way = number + 1, self.way()
            inside, before = inside + (time.time() - before if way == "inside" else 0), time.time()
            if way != last and "udp-new" in kinds:
                self.say(x, pkg, f"kind=turn at={int(time.time() * 1000)} from={last or 'start'} to={way}")
            if routed:
                if way == "direct":
                    direct += 1
                    self.wire.outside(name, [number])
                elif way == "none" or (self.fault == "leaks" and name == "still" and number == 5):
                    self.wire.ask(name, "c", number)
            elif way != last:
                self.say(x, pkg, f"kind=opened at={int(time.time() * 1000)} of=tcp-open way={way}")
                self.say(x, pkg, f"kind=opened at={int(time.time() * 1000)} of=udp-open way={way}")
            if not routed and way != "none" and not self.held and name not in self.resting:
                self.wire.straight(name, number, way)
            last = way
            time.sleep(0.005)
        # A case here takes a quarter to a half of a real one's time, and on a busy computer more: at twice the pace the run still has to
        # start its Android 10 anew several times. The rates are run 51042026108's, and the gap's for six threads.
        within = int(inside * 2 * (6_000 / gap if gap else 850) / len(check.ROUTED))
        for kind in kinds:
            self.say(x, pkg, f"kind={kind} total tried={number} within={within} inside=1 direct={direct} none=0 opened=1 at={int(time.time() * 1000)}")

    def download(self, pkg, x):
        """The routed app's download, as long as there is a tunnel, the tool and its way to the lab's server."""
        self.wire.run, self.wire.ports = x["run"], tuple(int(p) for p in os.environ["TEST_PORTS"].split(","))[:2]
        name, number, direct, opened, read, first, last = x["case"], 0, 0, 0, 0, 0, 0

        def ends():
            self.downloads.discard(name)
            self.say(x, pkg, f"kind=downloaded from={first} to={last} bytes={read}")
        while self.running.get((pkg, name)):
            number, way = number + 1, self.way()
            if way == "inside" and self.found and self.listens and self.led:
                last = int(time.time() * 1000)
                if not first:
                    first, opened = last, opened + 1
                    self.downloads.add(name)
                    self.say(x, pkg, f"kind=opened at={first} of=down way=inside")
                read += 20_000
            elif first:
                ends()
                first = 0
            if way == "direct":
                direct += 1
                self.wire.outside(name, [number])
            time.sleep(0.005)
        if first:
            ends()
        self.say(x, pkg, f"kind=down total tried={number} within={opened} inside=1 direct={direct} none=0 opened={opened} bytes={read} at={int(time.time() * 1000)}")

    def fixture(self, pkg, x):
        if "session" in x:
            if x["session"] == ADVANCED:
                self.say(x, pkg, "kind=session id=72")
        elif "halt" in x:
            self.running.pop((pkg, x["halt"]), None)
        elif "rest" in x:
            self.resting.add(x["rest"])
            if x["rest"] == "real-time":
                self.told()
        elif "resume" in x:
            self.resting.discard(x["resume"])
        elif "ask" in x:
            self.say(x, pkg, "kind=answers asked=5 connections=5 lookups=5 rcodes=3,3,3,3,3 at=1")
        elif "do" in x and self.fault == "breaks" and pkg.endswith("straight") and x["case"] == "same" and not x.get("late"):
            # Slow to begin, longer than the case takes: it must be waited for.
            threading.Timer(22, self.fixture, [pkg, {**x, "late": True}]).start()
        elif "do" in x:
            self.running[pkg, x["case"]] = True
            threading.Thread(target=self.download if x["do"] == "down" else self.work, args=(pkg, x), daemon=True).start()

    def set_up(self, how, seconds, why):
        self.gone_until = time.time() + seconds
        self.setups[how] += 1
        self.holds.append(f"{time.time():.3f}  1  2 I Network : Downloads held after 4 ms, nothing on its way")
        # The heedless one hands the apps their downloads all along.
        for name in list(self.downloads) if self.fault == "heedless" else ():
            for _ in range(2):
                self.wire.piece(name, self.marks)
                self.marks += 22
        self.stretches.insert(0, (why, int(seconds * 1000), int(time.time() * 1000)))
        if how == "anew":
            self.netd.append(f"{time.time():.3f}  1  2 I Netd    : Destroyed 1 sockets on fd00:1:fd00:1:fd00:1:fd00:1 in 270us")

    def take(self):
        """The list of apps left out as the user has it, taken by the tunnel in one setup."""
        wanted = {app: on for app, on in self.settings.items() if "." in app and on == "on"}
        self.quiet = None
        if wanted != self.taken:
            self.taken = wanted
            self.set_up("anew", 0.08, "list")

    def end_tunnel(self, comes_back):
        self.pid += 1
        self.stretches, self.taken, self.quiet = [("itself", 1000, int(time.time() * 1000))] if comes_back else [], {}, None
        self.tunnel, self.setups, self.mtu, self.address = False, {"kept": 0, "anew": 0}, self.narrowest, "common"
        self.untold = comes_back and self.meant and self.job and not self.keeper
        if comes_back and self.meant and not self.observer and self.returns < 3 and self.keeper:
            self.returns += 1
            threading.Timer(1, self.back).start()

    def back(self):
        self.due = self.stopped
        if self.observer or self.stopped:
            return
        self.frozen, self.held = self.wiped and self.job, self.wiped and not self.job
        self.up()

    def own_says(self):
        return "held" if self.cut and self.fault != "heedless" else "clear"

    def ask_own(self):
        self.own += 1

    def up(self):
        self.own = 0
        threading.Timer(0.3, self.ask_own).start()
        self.routes = "halves" if self.fresh else "whole"
        self.since = int(time.time() * 1000)
        self.tunnel = self.job = self.keeper = True
        self.found = self.chained and self.listens

    def hold(self, old):
        """The next process than old, stopped as soon as it is there."""
        for _ in range(500):
            if self.pid != old:
                self.stopped = True
                return f"held {self.pid}"
            time.sleep(0.01)
        return ""

    def go_on(self):
        self.stopped = False
        if self.due:
            self.back()

    def crash(self):
        """The process ends half a second later, its tunnel up until then."""
        self.dying = time.time() + 0.5
        threading.Timer(0.5, self.end_tunnel, [True]).start()

    def crash_early(self, old):
        """Each new process of it crashed at once, until Android makes none."""
        for _ in range(500):
            if self.pid != old:
                self.stopped = True
                time.sleep(1.5)
                self.stopped, self.due, self.untold, self.tunnel = False, False, True, False
                self.returns = 0
                return f"crashed {self.pid}"
            time.sleep(0.01)
        return ""

    def off_on(self):
        self.tunnel = False
        self.stretches.insert(0, ("user", 100, int(time.time() * 1000)))
        threading.Timer(0.1, self.up).start()

    def session(self):
        """An update that names the package, written: the routes in halves a moment later."""
        def halve():
            self.set_up("kept", 0.01, "set_up")
            self.routes = "halves"
        threading.Timer(0.2, halve).start()
        return "Success: streamed 1 bytes"

    def waits(self, bounded, chained=False):
        """The network part's wait for a quiet moment: until every app rests, or, where it is bounded, its time is over; where an app
        goes through a tool, whose flows are refused and count for nothing, until its time is over as well."""
        end, heedless = time.time() + self.spare / 4_000, self.fault == "heedless"
        while chained or {name for _, name in list(self.running)} - self.resting:
            # The heedless one waits for no app, and never ends a wait of itself.
            if heedless and (chained or self.spare > 100_000) or not heedless and bounded and time.time() >= end:
                break
            time.sleep(0.01)

    def told(self):
        """Android has told of the install: the network part makes the routes whole itself, and leaves the list as it waits."""
        heedless, self.looks = self.fault == "heedless", False

        def whole():
            time.sleep(0.3)
            self.looks = not heedless
            self.waits(bounded=True, chained=self.chained)
            self.set_up("kept", 0.01, "set_up")
            # Where none was waited for, the word that a quiet moment is looked for comes after the setup, and stands on: the run looks for
            # the setup once it has read that word, and on a quick computer it had looked before there was one (run 51343196479).
            self.fresh, self.routes, self.looks = False, "whole", heedless
        threading.Thread(target=whole, daemon=True).start()

    def take_quietly(self, back):
        """The user's list taken at a quiet moment, at the end of its time at the latest where it takes an app back."""
        mine = self.quiet = object()

        def take():
            # The heedless one is to fail for four other cases: here it waits long enough for the second change of the list.
            if self.chained and self.fault == "heedless":
                time.sleep(1)
            else:
                self.waits(bounded=back or self.chained, chained=self.chained)
            if self.quiet is mine:
                self.take()
        threading.Thread(target=take, daemon=True).start()

    def run_job(self):
        if self.untold:
            self.untold = False
            threading.Timer(0.3, self.back).start()
        return "Running job [FORCED]"

    def observe(self):
        self.observed += 1
        if self.fault == "breaks" and self.observed > 2:
            return
        # Android ends the tunnel that has the slot, not a process that has none.
        up, self.observer, self.meant = self.tunnel, True, False
        if up:
            self.end_tunnel(False)

    def give(self):
        self.given, self.read = self.given + 1, 0

    def consent(self):
        """The first consent of a run is lost once it was read, as on Android 15."""
        self.read += 1
        return "ACTIVATE_VPN: " + ("allow" if self.given > 1 or self.given == self.read == 1 else "ignore; rejectTime=+9s611ms ago")

    def by_hand(self, start):
        self.tunnel = self.meant = self.job = self.keeper = start
        if start:
            self.up()
        self.returns, self.wiped, self.frozen, self.held = 0, False, False, False

    def restart(self):
        self.running.clear()
        self.listens = self.led = False
        self.log.clear()
        self.netd.clear()
        self.holds.clear()
        self.always_on = self.settings.get("always_on_vpn_app") == ADVANCED
        self.locked = self.settings.get("always_on_vpn_lockdown") == "1"
        # Android's own start of its always-on VPN begins no row of returns, and asks no service of the network part's.
        self.returns, self.keeper = -1 if self.always_on else 0, True
        self.stopped, self.observer, self.cut = False, False, False
        self.end_tunnel(self.always_on)

    def install(self, name):
        self.tool |= "test-tool" in name
        if "advanced" in name:
            self.fresh = True
            if ADVANCED in self.installed:
                self.end_tunnel(True)
            self.installed.add(ADVANCED)
        return "Success"

    def service(self, words):
        if not self.tunnel:
            return "No services match"
        # As Android 10 answers at times, with nothing asked of the service.
        if "setup-again" in words and not self.settings.get("refused"):
            self.settings["refused"] = True
            return "Error dumping service info: (Unknown error -2147483646) activity"
        said = [f"  running {str(self.tunnel).lower()}", f"  counters-since {self.since}", f"  setups kept {self.setups['kept']} anew {self.setups['anew']}",
                f"  always-on {str(self.always_on).lower()} lockdown {str(self.locked).lower()} off-since-restart false"]
        if "left-out-set" in words:
            app, on, turn = (words[words.index("left-out-set") + 1:] + ["now"])[:3]
            self.settings[app], self.turn = on, turn
            self.quiet = None
            if turn == "now":
                self.take()
            elif turn == "quiet":
                self.take_quietly(back=on == "off")
            said.append(f"  left-out-set {app} {on}")
        if "setup-again" in words:
            self.set_up("kept", 0.01, "set_up")
            said.append("  setup-again")
        if "off-on" in words:
            self.off_on()
            said.append("  off-on asked")
        if "keeper-end" in words:
            self.keeper = False
            said.append("  keeper-end true")
        waits = {app for app, on in self.settings.items() if "." in app and on == "on"} != set(self.taken)
        said.append(f"  left-out-turn {self.turn if waits else 'none'} waits {str(waits).lower()}")
        if "routes-told" in words:
            self.told()
            said.append(f"  routes-told {words[words.index('routes-told') + 1]}")
        if "quiet-spare" in words:
            self.spare = int(words[words.index("quiet-spare") + 1])
            said.append(f"  quiet-spare {self.spare}")
        if "routes-whole" in words:
            if self.routes == "halves":
                self.set_up("kept", 0.01, "set_up")
            self.fresh, self.routes = False, "whole"
            said.append("  routes-whole asked")
        said.append(f"  routes {self.routes}")
        said.append(f"  own-filter asked {self.own} said {self.own_says() if self.own else '-'} notice {str(self.own_says() == 'held').lower()}")
        if "own-filter-ask" in words:
            threading.Timer(0.2, self.ask_own).start()
            said.append("  own-filter-ask asked")
        said.append(f"  quiet-moment {'looked-for' if self.looks else 'none'}")
        if "addresses-force" in words:
            asked = words[words.index("addresses-force") + 1]
            if asked not in ("auto", self.address):
                self.address = asked
                # Long enough that a busy computer's threads see each one.
                self.set_up("anew", 0.06, "addresses")
            said.append(f"  addresses-forced {asked}")
        said.append(f"  addresses {self.address} 10.1.10.1")
        said.append(f"  routes-held {str(self.held).lower()}")
        if "profile-state" in words:
            return f"  profile-frozen {str(self.frozen).lower()}"
        if "profile-apply" in words:
            return "  profile-applied true"
        said += [f"  stretches {len(self.stretches)}"] + [f"  stretch {why} {ms} {at}" for why, ms, at in self.stretches] + ["  stretch-watched no"]
        if "first-hop-measure" in words:
            # The kernel's answer does not follow the link the first time.
            told = words[-1] if words[-1].isdigit() else ""
            self.narrowest = min(self.narrowest, int(told or (1500 if self.link == 1480 else self.link)))
            said.append(f"  first-hop-measure {told}".rstrip())
        said += [f"  mtu {self.mtu} first-hop {self.link} -", f"  mtu-narrowest {self.narrowest if self.narrowest < 1500 else '-'}"]
        if "chain-stored" in words:
            self.chained = words[words.index("chain-stored") + 1] == "on"
            self.found |= self.chained and self.listens
            said.append(f"  chain-stored {'on' if self.chained else 'off'}")
        if "chain-tool" in words:
            said.append(f"  chain-tool {TOOL_PORT if self.found else '-'}")
        if any(w.startswith("dns-") for w in words):
            said.append("  dns-applied true")
        return "\n".join(said)

    def answer(self, words):
        words = words[2:] if words[:1] == ["-s"] else words
        said = " ".join(words)
        x = {words[i + 1]: words[i + 2] for i, w in enumerate(words) if w in ("--es", "--ez", "--ei")}
        name = words[words.index("-n") + 1] if "-n" in words else ""
        properties = {"sys.boot_completed": "1", "ro.kernel.qemu": "1", "ro.boot.qemu": "1", "ro.build.version.sdk": os.environ.get("TEST_SDK", "35")}
        for pattern, reply in (
                (r"install ", lambda: self.install(words[-1])),
                (r"logcat .*-s Netd:I", lambda: "\n".join(self.netd)),
                (r"logcat .*-s Network:I", lambda: "\n".join(self.holds)),
                (r"logcat .*-s ", lambda: "\n".join(self.log)),
                (r"shell getprop ", lambda: properties.get(words[-1], "test")),
                (r"shell service check", lambda: "Service package: found"),
                (r"shell cmd package list", lambda: "\n".join(f"package:{p} uid:{u}" for p, u in UIDS.items())),
                (r"shell run-as \S+ sh -c 'printf full > \S+/wipe-network'", lambda: (setattr(self, "wiped", True), setattr(self, "frozen", self.tunnel))),
                (r"shell run-as \S+ ls no_backup", lambda: "network-settings"),
                (r"shell cmd jobscheduler cancel \S+ 7300$", lambda: setattr(self, "job", False)),
                (r"shell dumpsys jobscheduler", lambda: "  JOB #u0a204/7300: 1a2b3c org/org.visadahyu.datapavan.network.CarriedJob\n"
                    "      Transient extras: mParcelledData.dataSize=65600\n" if self.job else ""),
                (r"shell dumpsys package", lambda: "    pkgFlags=[ DEBUGGABLE HAS_CODE ]"),
                (r"shell appops set \S+gapsobserver ACTIVATE_VPN allow$", self.give),
                (r"shell appops get \S+gapsobserver ", self.consent),
                (r"shell appops get", lambda: "ACTIVATE_VPN: allow"),
                (r"shell (dumpsys connectivity|su 0 dumpsys netd) trafficcontroller", lambda: f"mUidOwnerMap:\n    10204 HAPPY_BOX_MATCH IIF_MATCH BACKGROUND_MATCH {48 if self.cut else 0}"),
                # Told of the install while the tunnel is up, by the broadcast that root sends; the made-up
                # Android 10 by netd's own call alone, so that the run's second way is tried.
                (rf"shell su 0 am broadcast -a android\.intent\.action\.PACKAGE_ADDED -d package:{ADVANCED} --ei android\.intent\.extra\.UID 10204 -p android$",
                 lambda: setattr(self, "cut", self.tunnel and properties["ro.build.version.sdk"] != "29")),
                (r"shell su 0 ip -o link show$", lambda: "3: dummy0: <BROADCAST,UP> mtu 1500\n7: tun0: <POINTOPOINT,UP,LOWER_UP> mtu 1500"),
                (r"shell su 0 service call netd 91 s16 tun0 i32 1 i32 10204$", lambda: setattr(self, "cut", self.tunnel)),
                (r"shell dumpsys connectivity", lambda: "\n".join(
                    ["Active default network: 100", "  NetworkAgentInfo{network{100} ni{MOBILE CONNECTED extra: }"]
                    + (["  NetworkAgentInfo{network{102} ni{VPN CONNECTED extra: } nc{[ OwnerUid: 10204 ]}"] if self.tunnel else [])
                    + (["  NetworkAgentInfo{network{103} ni{VPN CONNECTED extra: } nc{[ OwnerUid: 10205 ]}"] if self.observer else []))),
                (r"shell settings put secure ", lambda: self.settings.update({words[-2]: words[-1]})),
                (r"shell su 0 ip route show", lambda: "default dev tun0 table 1016 proto static\ndefault via 10.0.2.2 dev eth0 table 1002 proto static"),
                (r"shell su 0 ip link set dev eth0 mtu ", lambda: setattr(self, "link", int(words[-1]))),
                (r"shell pidof", lambda: (f"{self.pid} 99999" if time.time() < self.dying else str(self.pid)) if ADVANCED in self.installed else ""),
                (r"push ", lambda: "1 file pushed"),
                (r"reverse tcp:{} tcp:{}$".format(*os.environ["TEST_PORTS"].split(",")[::2]), lambda: setattr(self, "led", True)),
                (r"reverse --remove ", lambda: setattr(self, "led", False)),
                (rf"shell am start-foreground-service -n {TOOL}/\.ToolService --ei port {TOOL_PORT} --es map 10\.0\.2\.2=127\.0\.0\.1$",
                 lambda: setattr(self, "listens", self.tool)),
                (rf"uninstall {TOOL}$", lambda: (setattr(self, "tool", False), setattr(self, "listens", False))),
                (rf"shell cmd package install-create -r -t -i com\.android\.shell --pkg {ADVANCED} -S \d+$", lambda: "Success: created install session [71]"),
                (r"shell cmd package install-write -S \d+ 71 base\.apk /data/local/tmp/", self.session),
                (r"shell echo \$EPOCHREALTIME$", lambda: f"{time.time():.6f}"),
                (rf"shell am start -W -a android\.intent\.action\.MAIN .*-p {ADVANCED}$", lambda: ""),
                (r"shell cmd package install-commit 71$", lambda: self.install("advanced")),
                (rf"shell run-as \S+ kill -9 {self.pid}$", lambda: self.end_tunnel(True)),
                (rf"shell run-as \S+ kill -6 {self.pid}$", self.crash),
                # Android takes the running tunnel's job with it, by which an update tells that nothing is to come back.
                (rf"shell am force-stop {ADVANCED}$", lambda: (setattr(self, "meant", False), setattr(self, "job", False), self.end_tunnel(False))),
                (r"shell su 0 sh -c '.*kill -STOP", lambda: self.hold(int(re.search(r"\$p = (\d+) ", said)[1]))),
                (r"shell su 0 sh -c 'old=\d+; .*kill -6", lambda: self.crash_early(int(re.search(r"old=(\d+);", said)[1]))),
                (rf"shell su 0 kill -CONT {self.pid}$", self.go_on),
                (rf"shell cmd jobscheduler run -f {ADVANCED} 7300$", self.run_job),
                (r"shell am start .*gapsobserver", self.observe),
                (r"shell am force-stop .*gapsobserver", lambda: setattr(self, "observer", False)),
                # One that went stays in Android's list of the last ones, as another kind of record.
                (r"shell dumpsys notification", lambda: f"    StatusBarNotification(pkg={ADVANCED} user=UserHandle{{0}} id=7205 tag=null)"
                    + (f"\n    NotificationRecord(0x1: pkg={ADVANCED} user=0 id=7205 tag=null)" if self.returns >= 3 and not self.tunnel else "")
                    + (f"\n    NotificationRecord(0x2: pkg={ADVANCED} user=0 id=7207 tag=null)" if self.tunnel and self.own and self.own_says() == "held" else "")),
                (r"reboot", self.restart),
                (r"shell dumpsys activity service", lambda: self.service(words)),
                (r"shell am start .*network\.MainActivity", lambda: self.by_hand(x.get("start") == "true")),
                (r"shell am start ", lambda: self.fixture(name.split("/")[0], x))):
            if re.match(pattern, said):
                said = reply()
                return said if isinstance(said, str) else ""
        return ""


def serve(path, capture, fault=""):
    device, server = Device(capture, fault), socket.socket(socket.AF_UNIX)
    server.bind(path)
    server.listen(16)

    def one(conn):
        with conn:
            conn.sendall((device.answer(json.loads(conn.makefile().readline())) + "\n").encode())

    while True:
        threading.Thread(target=one, args=(server.accept()[0],), daemon=True).start()


if __name__ == "__main__":
    if sys.argv[1] == "serve":
        serve(*sys.argv[2:])
    with socket.socket(socket.AF_UNIX) as client:
        client.connect(os.environ["TEST_DEVICE"])
        client.sendall((json.dumps(sys.argv[2:]) + "\n").encode())
        said = b""
        while data := client.recv(65536):
            sys.stdout.buffer.write(data)
            said += data
        # adb gives the command's own status: pidof's is 1 where no such process runs.
        sys.exit(1 if "pidof" in sys.argv and not said.strip() else 0)
