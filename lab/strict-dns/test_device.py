#!/usr/bin/env python3
"""A made-up emulator behind a made-up adb, for lab/strict-dns/test-run.sh: Wi-Fi and mobile data as Android ranks them, the
routes netd adds and a device's loop takes, strict Private DNS that no network's own resolver can satisfy. Its state is the
JSON file TEST_STATE names; its answers are made of read.py's own made-up observation.

    test_device.py adb ARGUMENTS...      what adb would answer
    test_device.py boot                  a fresh boot; "deaths" in the state holds how many of the next ones have a dead Wi-Fi

"fault" in the state is one of: live-network (connections pass whatever the routes), slow-names (no name resolves), whole-wifi
(the device's loop takes nothing).
"""
import fcntl
import importlib.util
import json
import os
import sys

spec = importlib.util.spec_from_file_location("read", os.path.join(os.path.dirname(os.path.abspath(__file__)), "read.py"))
read = importlib.util.module_from_spec(spec)
spec.loader.exec_module(read)

PATH = os.environ["TEST_STATE"]
FRESH = {"wifi": True, "routes": True, "strict": False, "loop": False, "part": True, "said": []}


def connects(state):
    wifi_first = state["wifi"] and (state["strict"] or state["routes"])
    return state.get("fault") == "live-network" or not wifi_first or state["routes"]


def account(state):
    """The state as an observation: Wi-Fi is the default where it is validated, or where nothing is."""
    validated = () if state["strict"] else ("wifi", "mobile") if state["routes"] else ("mobile",)
    default = "wifi" if state["wifi"] and (state["routes"] or state["strict"]) else "mobile"
    text = read._observation(
        default=default, routes=state["routes"], validated=validated, wifi=state["wifi"], get=default == "mobile" or state["routes"],
        flows=("opened",) if connects(state) else ("unreachable",),
    )
    return read.sections(text)


def join(state):
    state["wifi"] = True
    state["routes"] = not state["loop"] or state.get("fault") == "whole-wifi"


def answer(state, words):
    """What adb prints for the command, the state changed by it."""
    if words[0] != "shell":
        return "restarting adbd as root" if words[0] == "root" else ""
    said = " ".join(words[1:])
    if "toybox nc" in said:
        return "HTTP/1.1 200 OK\n\npong" if connects(state) else "nc: connect: No route to host"
    if "nohup" in said:
        state["loop"] = True
    elif "strict-dns-stop" in said:
        state["loop"] = False
    elif said == "svc wifi disable":
        state["wifi"] = False
    elif said == "svc wifi enable" or said.startswith("cmd wifi connect-network"):
        join(state)
    elif said.startswith("settings put global private_dns_mode"):
        state["strict"] = said.endswith("hostname")
    elif said.startswith("settings get"):
        return state.get("always_on", "null") if "always_on_vpn_app" in said else "null"
    elif said.startswith("am force-stop"):
        state["part"] = False
    elif said.startswith("cmd package list packages"):
        return "package:org.visadahyu.datapavan.advanced uid:10192"
    elif said == "getprop ro.build.fingerprint":
        return os.environ.get("TEST_FINGERPRINT", "made/up")
    elif said.startswith("getprop"):
        return {"getprop ro.build.version.sdk": "34", "getprop sys.boot_completed": "1"}.get(said, "")
    elif said == "id -u":
        return "0"
    elif said.startswith("dumpsys activity service"):
        return "\n".join(account(state)["network part"])
    elif said == "dumpsys connectivity":
        return "\n".join(account(state)["connectivity"])
    elif said.startswith("ip route get"):
        return "\n".join(account(state)["route get"])
    elif said.startswith("for of in"):
        parts = account(state)
        parts["ip neigh"] = parts.get("ip neigh", [])
        return "\n".join(line for name in parts if name.startswith("ip ") for line in [f"== {name}", *parts[name]])
    elif said.startswith("date"):
        return "1797939734\n441.35"
    return ""


def main(arguments):
    # One command at a time: a log followed in the background is one too.
    with open(PATH, "r+") as file:
        fcntl.flock(file, fcntl.LOCK_EX)
        state = json.load(file)
        if arguments == ["boot"]:
            deaths = state.get("deaths", 0)
            state = {**state, **FRESH, "routes": deaths == 0, "deaths": max(0, deaths - 1)}
            out = ""
        else:
            out = answer(state, arguments[1:])
        file.seek(0)
        file.truncate()
        json.dump(state, file)
    if out:
        print(out)


if __name__ == "__main__":
    main(sys.argv[1:])
