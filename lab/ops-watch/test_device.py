#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""A made-up Android 10 or 11 for lab/ops-watch/test-run.sh: it stands in for adb and answers what run.sh asks. Its state is one
JSON file ($TEST_DEVICE), read and written by each command, since run.sh asks one thing at a time.

It holds the ops of the lab's three apps, Settings' pages as run.sh taps them, the watcher's process and its log. What it does with
an op is what AOSP's code does at android-10.0.0_r47 (AppOpsService.setMode, packageRemoved): a callback for a mode that is not
the one before, none for an app that goes. It is no evidence of Android's behaviour: only a run on Android is.

    TEST_DEVICE=FILE lab/ops-watch/test_device.py new MODE   MODE is "ten" or "eleven", or "ten" with one thing wrong:
        deaf-to-vpn   the watcher is not told of VPN consent
        no-gear       Settings' VPN page has nothing to forget an app by
        stays         `am kill` leaves the watcher's process, `am force-stop` ends it
        no-restart    the device does not restart when asked
        no-switch     Settings' page of usage access shows no switch
    TEST_DEVICE=FILE lab/ops-watch/test_device.py adb ARGS...
"""
import json
import os
import re
import shlex
import sys

PEER, WATCHER, STORE = "org.visadahyu.lab.opwatch.peer", "org.visadahyu.lab.opswatch", "org.visadahyu.lab.installsource.store"
OPS = ("SYSTEM_ALERT_WINDOW", "GET_USAGE_STATS", "REQUEST_INSTALL_PACKAGES", "ACTIVATE_VPN")
DEFAULT = {op: "ignore" if op == "ACTIVATE_VPN" else "default" for op in OPS}
PAGES = {
    "android.settings.action.MANAGE_OVERLAY_PERMISSION": ("SYSTEM_ALERT_WINDOW", "Allow display over other apps", "deny"),
    "android.settings.USAGE_ACCESS_SETTINGS": ("GET_USAGE_STATS", "Permit usage access", "ignore"),
    "android.settings.MANAGE_UNKNOWN_APP_SOURCES": ("REQUEST_INSTALL_PACKAGES", "Allow from this source", "deny"),
}
STATE = os.environ["TEST_DEVICE"]


class Device:
    def __init__(self, state):
        self.__dict__.update(state)

    @staticmethod
    def new(mode):
        return Device({"mode": mode, "sdk": 30 if mode == "eleven" else 29, "boot": 1, "installs": 0, "apps": {}, "ops": {}, "uid": {}, "pid": 0,
                       "pids": 4000, "last": 0, "told": 0, "front": False, "screen": "home", "behind": None, "log": [], "dump": "", "ticks": 5})

    def out(self, line):
        self.log.append(line)

    # The watcher.
    def run_watcher(self):
        if self.pid:
            return
        self.pids += 100
        self.pid = self.pids
        self.out(f"process pid={self.pid} sdk={self.sdk} target=37 permissions=0 watches={'true' if self.sdk == 29 else 'false'} at=1 boot={self.boot} last_pid={self.last} last_at=1 last_boot=1")
        self.last = self.pid
        if self.sdk == 29:
            for op in OPS:
                self.out(f"registered op=android:{op.lower()} us=150 pid={self.pid}")
        self.out(f"ready pid={self.pid}")

    def in_front(self, now):
        if self.pid and self.front != now:
            self.out(f"front now={'yes' if now else 'no'} at=1 pid={self.pid}")
        self.front = now

    def effective(self, package, op):
        if package not in self.apps:
            return "absent"
        return self.uid.get(f"{package} {op}") or self.ops.get(f"{package} {op}") or DEFAULT[op]

    def read(self, why, op, package):
        mode = self.effective(package, op)
        if mode != "absent" and package != WATCHER and self.sdk == 29:
            mode = "refused:SecurityException"
        self.out(f"read why={why} op=android:{op.lower()} pkg={package} mode={mode}")

    def tell(self, package, op):
        if not self.pid or self.sdk != 29 or (self.mode == "deaf-to-vpn" and op == "ACTIVATE_VPN"):
            return
        self.told += 1
        self.out(f"heard n={self.told} op=android:{op.lower()} pkg={package} at=1 front={str(self.front).lower()} pid={self.pid}")
        self.read(f"heard-{self.told}", op, package)

    def set(self, package, op, mode, uid=False):
        store, key = self.uid if uid else self.ops, f"{package} {op}"
        old = store.get(key) or DEFAULT[op]
        if uid and mode == DEFAULT[op]:
            store.pop(key, None)
        else:
            store[key] = mode
        if old != mode:
            self.tell(package, op)

    # The screens: what each shows, as (attribute, text), one below the other.
    def shown(self):
        name = self.screen
        if name in PAGES:
            return [] if self.mode == "no-switch" and "USAGE" in name else [("text", PAGES[name][1])]
        return {
            "apps": [("content-desc", "More options")], "menu": [("text", "Reset app preferences")], "sure": [("text", "Cancel"), ("text", "Reset apps")],
            "overlay-apps": [("text", "Display over other apps"), ("text", "Op watch peer (lab)"), ("text", "Not allowed")],
            "vpn-question": [("text", "Cancel"), ("text", "OK")], "asked": [("text", "Cancel"), ("text", "Settings")],
            "vpns": [("text", "Op watch peer (lab)")] + ([] if self.mode == "no-gear" else [("content-desc", "Settings")]),
            "vpn": [("text", "Always-on VPN"), ("text", "Forget VPN")], "forget": [("text", "Forget"), ("text", "Done")],
        }.get(name, [])

    def dumped(self):
        return "<hierarchy>" + "".join(f'<node {kind}="{text}" bounds="[0,{100 * i}][1080,{100 * i + 80}]" />' for i, (kind, text) in enumerate(self.shown())) + "</hierarchy>"

    def tapped(self, y):
        text = self.shown()[y // 100][1]
        if self.screen in PAGES:
            op, _, off = PAGES[self.screen]
            self.set(PEER, op, off if self.effective(PEER, op) == "allow" else "allow")
        elif (self.screen, text) == ("overlay-apps", "Op watch peer (lab)"):
            self.screen = "android.settings.action.MANAGE_OVERLAY_PERMISSION"
        elif (self.screen, text) == ("apps", "More options"):
            self.screen = "menu"
        elif text == "Reset app preferences":
            self.screen = "sure"
        elif text == "Reset apps":
            for package in self.apps:
                for op in OPS:
                    self.set(package, op, DEFAULT[op])
            self.screen = "apps"
        elif text == "OK":
            self.set(PEER, "ACTIVATE_VPN", "allow")
            self.screen = "home"
        elif self.screen == "vpns" and text == "Settings":
            self.screen = "vpn"
        elif text == "Forget VPN":
            self.screen = "forget"
        elif text == "Forget":
            self.set(PEER, "ACTIVATE_VPN", "ignore")
            self.screen = "vpns"

    def start(self, args):
        extras = {args[i + 1]: args[i + 2] for i, a in enumerate(args[:-2]) if a in ("--es", "--ei")}
        component = args[args.index("-n") + 1] if "-n" in args else ""
        self.behind = None
        if component.startswith(WATCHER + "/"):
            self.run_watcher()
            self.screen = "watcher"
            # An act runs in onCreate, before the screen is in front.
            if extras["act"] == "open":
                self.out(f"opened case={extras['case']} at=1")
            self.in_front(True)
            if extras["act"] == "read":
                for package in extras["packages"].split(","):
                    for op in OPS:
                        self.read("asked", op, package)
                    first, updated = self.apps.get(package, ("absent", "absent"))
                    self.out(f"installed pkg={package} first={first} updated={updated}")
                self.out(f"done case={extras['case']} act=read")
            elif extras["act"] == "open":
                self.screen, self.behind = extras["action"], "watcher"
                self.in_front(False)
            return
        self.in_front(False)
        action = args[args.index("-a") + 1] if "-a" in args else ""
        if action:
            self.screen = {"android.settings.MANAGE_APPLICATIONS_SETTINGS": "apps", "android.settings.VPN_SETTINGS": "vpns"}.get(action, action)
            # Android 11 opens the list of the apps, whichever app its page was asked for (GitHub's run 52087220282).
            if self.sdk == 30 and "OVERLAY" in action:
                self.screen = "overlay-apps"
        elif component.startswith(PEER + "/"):
            self.screen = "vpn-question"
        elif component.startswith(STORE + "/"):
            self.screen = "asked"
            if self.effective(STORE, "REQUEST_INSTALL_PACKAGES") == "default":
                self.set(STORE, "REQUEST_INSTALL_PACKAGES", "deny")

    # adb.
    def install(self, path, again):
        package = {"ops-watch.apk": WATCHER, "opwatch-probe-peer.apk": PEER, "store.apk": STORE}[os.path.basename(path)]
        self.installs += 1
        if package in self.apps and not again:
            return "adb: failed to install: INSTALL_FAILED_ALREADY_EXISTS"
        self.apps[package] = (self.apps[package][0] if package in self.apps else self.installs, self.installs)
        return "Performing Streamed Install\nSuccess"

    def uninstall(self, package):
        if package not in self.apps:
            return "Failure [DELETE_FAILED_INTERNAL_ERROR]"
        del self.apps[package]
        for store in (self.ops, self.uid):
            for key in [k for k in store if k.startswith(package + " ")]:
                del store[key]
        if package == WATCHER:
            self.pid = 0
        return "Success"

    def appops_get(self, package, op):
        if package not in self.apps:
            return f"Error: No UID for {package} in user 0"
        lines = [f"Uid mode: {op}: {self.uid[f'{package} {op}']}"] if f"{package} {op}" in self.uid else []
        if f"{package} {op}" in self.ops:
            lines.append(f"{op}: {self.ops[f'{package} {op}']}; time=+1m2s3ms ago")
        return "\n".join(lines or ["No operations.", f"Default mode: {DEFAULT[op]}"])

    def shell(self, command):
        if found := re.match(r"p=\$\(pidof \S+\); if .*echo \"(\w+) \\?\$p", command):
            return f"{found[1]} {self.pid} {0 if self.front else 700}" if self.pid else f"{found[1]} none"
        if command.startswith("p=$(pidof "):
            return str(self.pid or "none")
        if found := re.match(r"for p in (.*?); do for o in (.*?); do echo \"mode (\w+) ", command):
            return "\n".join(f"mode {found[3]} {pair.split(':')[0]} {op} " + self.appops_get(pair.split(":")[1], op).replace("\n", "|") + "|"
                             for pair in found[1].split() for op in found[2].split())
        if command.startswith("rm -f ") and "uiautomator dump" in command:
            self.dump = self.dumped()
            return ""
        words = shlex.split(command)
        name, args = words[0], words[1:]
        if name == "getprop":
            return {"ro.boot.qemu": "1", "ro.build.version.sdk": str(self.sdk), "ro.build.version.release": str(self.sdk - 19),
                    "ro.build.fingerprint": "made/up", "sys.boot_completed": "1"}.get(args[0], "")
        if name == "log":
            return self.out(args[-1])
        if name == "logcat":
            return "" if "-G" in args else "\n".join(self.log)
        if name == "appops" and args[0] == "get":
            return self.appops_get(args[1], args[2])
        if name == "appops":
            rest = [a for a in args[1:] if a != "--uid"]
            if rest[0] not in self.apps:
                raise SystemExit(1)
            return self.set(rest[0], rest[1], rest[2], "--uid" in args)
        if name == "am" and args[0] == "start":
            return self.start(args[1:])
        if name == "am":
            if args[0] == "force-stop" or (self.mode != "stays" and not self.front):
                self.pid = 0
            return ""
        if name == "pidof":
            return str(self.pid or "")
        if name == "cat" and args[0].endswith("boot_id"):
            return f"boot-{self.boot}"
        if name == "cat" and args[0].endswith("/stat"):
            self.ticks += 1
            return f"{self.pid} (opswatch) S " + " ".join(["0"] * 10) + f" {self.ticks} 1 0"
        if name == "cat":
            return self.dump
        if name == "input" and args[0] == "keyevent":
            if args[1] == "KEYCODE_BACK" and self.behind:
                self.screen, self.behind = self.behind, None
                self.in_front(True)
            elif args[1] in ("KEYCODE_BACK", "KEYCODE_HOME"):
                self.screen, self.behind = "home", None
                self.in_front(False)
            return ""
        if name == "input":
            return self.tapped(int(args[2]))
        if name == "dumpsys" and args[0] == "meminfo":
            return "  Native Heap     1000      900\n        TOTAL    21000    15000        0        0"
        if name == "dumpsys" and args[0] == "user":
            return "State: RUNNING_UNLOCKED"
        if name == "dumpsys":
            top = f"{WATCHER}/.OpsWatchAct" if self.screen == "watcher" else "com.android.settings/.Settings"
            return f"  mResumedActivity: ActivityRecord{{1 u0 {top} t1}}\n  mCurrentFocus=Window{{1 u0 {top}}}"
        if command.endswith("svc power reboot"):
            if self.mode != "no-restart":
                self.boot += 1
                self.pid, self.log, self.screen, self.front = 0, [], "home", False
            return ""
        if name in ("wm", "settings"):
            return ""
        raise SystemExit(f"the made-up device does not know: {command}")

    def adb(self, args):
        if args[0] == "get-state":
            return "device"
        if args[0] == "shell":
            return self.shell(" ".join(args[1:]))
        if args[0] == "exec-out":
            return self.dump if args[1] == "cat" else "picture"
        if args[0] == "install":
            return self.install(args[-1], "-r" in args)
        if args[0] == "uninstall":
            return self.uninstall(args[1])
        raise SystemExit(f"the made-up device does not know: adb {' '.join(args)}")


def main():
    if sys.argv[1] == "new":
        device, said = Device.new(sys.argv[2]), None
    else:
        with open(STATE, encoding="utf-8") as file:
            device = Device(json.load(file))
        # As the real one: `adb shell` takes all that is on its input, a loop's list among it.
        if sys.argv[2] == "shell" and not sys.stdin.isatty():
            sys.stdin.read()
        said = device.adb(sys.argv[2:])
    with open(STATE, "w", encoding="utf-8") as file:
        json.dump(device.__dict__, file)
    if said:
        print(said)


if __name__ == "__main__":
    main()
