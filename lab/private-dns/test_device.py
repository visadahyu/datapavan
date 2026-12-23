#!/usr/bin/env python3
"""A made-up emulator behind a made-up adb, for lab/private-dns/test-run.sh: one Wi-Fi network, its monitor's tries of the
provider at twice the wait each time, and the provider's log written as provider.py writes it. Its state is the folder TEST_DEVICE
names, and TEST_HOST the run's --host. TEST_KIND says how it takes strict mode back:

    keeps     it keeps the address it looked up, and does not hand it over again (what the run asks of Android)
    afresh    it looks the provider up at every try
    no-names  no name ever resolves in strict mode
"""
import fcntl
import importlib.util
import json
import os
import sys
import time

DEVICE, HOST, KIND = os.environ["TEST_DEVICE"], os.environ["TEST_HOST"], os.environ["TEST_KIND"]
UNIT = 0.5  # the wait after the first refusal, in seconds, a second on Android
FLAG = "networkmonitor_async_privdns_resolution"
PROVIDER = "resolver.dnslab.test"
spec = importlib.util.spec_from_file_location("read", os.path.join(os.path.dirname(os.path.abspath(__file__)), "read.py"))
read = importlib.util.module_from_spec(spec)
spec.loader.exec_module(read)


def path(name):
    return os.path.join(DEVICE, name)


def write(tag, text):
    with open(path("log"), "a", encoding="ascii") as log:
        log.write(f"  {time.time():.3f}  900  950 D {tag}: {text}\n")


def served(line):
    with open(os.path.join(HOST, "provider.log"), "a", encoding="ascii") as log:
        log.write(f"{int(time.time() * 1000)} {line}\n")


def hand_over(state):
    strict = state["mode"] == "hostname"
    addresses = "10.153.53.1" if strict and state["handed"] else ""
    write("DnsManager", f"sendDnsConfigurationForNetwork({state['network']}, [10.0.2.3], [], 1800, 25, 8, 64, 0, 0, "
          f"{PROVIDER if strict else ''}, [{addresses}], [1], false, [wlan0])")


def evaluate(state):
    """One try of the monitor's, in strict mode."""
    if KIND == "afresh" or state["flag"] or not state["kept"]:
        write(f"NetworkMonitor/{state['network']}", "Strict mode hostname resolution 3ms OK 10.153.53.1")
        write(f"NetworkMonitor/{state['network']}", f"Strict mode hostname resolution OK: {PROVIDER} 10.153.53.1")
        served(f"plain {PROVIDER} A NOERROR:10.153.53.1")
        state["kept"] = state["handed"] = True
        hand_over(state)
    with open(os.path.join(HOST, "mode"), encoding="ascii") as mode:
        passed = state["handed"] and mode.read().strip() == "answer"
    write(f"NetworkMonitor/{state['network']}", "PROBE_PRIVDNS 0a1b2c3d-dnsotls-ds.metric.gstatic.com 900us" +
          (": [/10.53.9.9]" if passed else " - Error: Unable to resolve host"))
    return passed


def advance(state):
    """What the monitor did until now: a try that is due, and the next one put off."""
    if state["wifi"] and state["due"] is not None and time.time() >= state["due"]:
        if state["mode"] != "hostname" or evaluate(state):
            state.update(due=None, validated=True, kept=False)
            write("ConnectivityService", f"[{state['network']} WIFI] validation passed")
        else:
            state.update(due=time.time() + state["wait"], wait=state["wait"] * 2, validated=False)


def join(state):
    state.update(wifi=True, network=state["network"] + 1, kept=False, handed=False, wait=UNIT, flag=state["set_flag"],
                 validated=state["mode"] != "hostname", due=time.time() if state["mode"] == "hostname" else None)
    hand_over(state)


def answer(state, said):
    if "cmd notification post" in said:
        state["shown"] = said.split("private-dns '")[1].rstrip("'")
        return ""
    if "log -t private-dns-lab" in said:
        write("private-dns-lab", said.split("'")[1])
    if "private_dns_mode" in said:
        state["mode"] = said.split("private_dns_mode ")[1].split()[0]
        state["handed"] = False
        hand_over(state)
        state["wait"] = UNIT
        if state["mode"] == "hostname":
            state["due"] = time.time()
        return ""
    if said.startswith("ping"):
        name = next(word for word in said.split() if word.endswith(".test"))
        if state["mode"] == "off":
            return f"PING {name} (10.153.53.1) 56(84) bytes of data." if name == PROVIDER else f"ping: unknown host {name}"
        if not state["handed"] or KIND == "no-names":
            return f"ping: unknown host {name}"
        number = int(name.split(".")[0].split("-")[1])
        served("provider connected")
        served(f"provider {name} A NOERROR:10.53.0.{number % 256}")
        return f"PING {name} (10.53.0.{number % 256}) 56(84) bytes of data."
    if said == "dumpsys connectivity":
        if not state["wifi"]:
            return "Active default network: none"
        return (f"Active default network: {state['network']}\n  NetworkAgentInfo{{network{{{state['network']}}}  handle{{1}}  "
                f"ni{{WIFI CONNECTED extra: }} lp{{{{UsePrivateDns: true}}}} nc{{[ Transports: WIFI Capabilities: INTERNET"
                f"{'&VALIDATED' if state['validated'] else ''}&TRUSTED ]}}}}")
    if said == "svc wifi disable":
        state["wifi"] = False
    if said == "svc wifi enable" and not state["wifi"]:
        join(state)
    if FLAG in said:
        if " put " in said:
            state["set_flag"] = True
        return "1" if state["set_flag"] else "null"
    if said == "dumpsys notification --noredact":
        return f"  extras={{\n    android.bigText=String ({state['shown']})\n"
    if said == "dumpsys account":
        return "User UserInfo{0:Owner:4c13}:\n  Accounts: 0\n"
    if said.startswith("date "):
        return time.strftime("%H:%M:%S")
    if said.startswith("pkill"):
        state["recording"] = False
    if said == "id -u":
        return "0"
    if said.startswith("getprop "):
        return {"ro.boot.qemu": "1", "gsm.sim.state": "LOADED", "ro.build.version.sdk": "35", "ro.build.version.release": "15",
                "ro.build.fingerprint": "made/up"}.get(said.split()[1], "")
    if said.startswith("dumpsys package"):
        return "    versionName=made-up"
    return ""


def locked(work):
    with open(path("lock"), "w", encoding="ascii") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        with open(path("state"), encoding="ascii") as file:
            state = json.load(file)
        advance(state)
        said = work(state)
        with open(path("state"), "w", encoding="ascii") as file:
            json.dump(state, file)
        return said


def main():
    words = sys.argv[1:]
    if words == ["make"]:
        with open(path("state"), "w", encoding="ascii") as file:
            json.dump({"wifi": True, "network": 100, "mode": "off", "handed": False, "kept": False, "validated": True, "due": None,
                       "wait": UNIT, "flag": False, "set_flag": False, "shown": "", "recording": False}, file)
        open(path("log"), "w", encoding="ascii").close()
        return
    if words[0] == "logcat":
        # The log followed; and the device's time, which goes on whether adb is asked or not.
        with open(path("log"), encoding="ascii") as log:
            while True:
                locked(lambda state: None)
                sys.stdout.write(log.read())
                sys.stdout.flush()
                time.sleep(0.05)
    if words[:2] == ["shell", "screenrecord"]:
        began = time.time()
        locked(lambda state: state.update(recording=True))
        while locked(lambda state: state["recording"]):
            time.sleep(0.05)
        with open(path("film"), "wb") as film:
            film.write(read.made_up_film(int(time.time() - began)))
        return
    if words[0] == "pull":
        os.replace(path("film"), words[2])
        return
    if words[0] == "bugreport":
        with open(path("log"), encoding="ascii") as log, open(words[1], "wb") as report:
            report.write(read.made_up_report(log.read()))
        return
    if words[0] == "shell":
        said = locked(lambda state: answer(state, " ".join(words[1:])))
        if said:
            print(said)


if __name__ == "__main__":
    main()
