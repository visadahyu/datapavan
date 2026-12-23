# SPDX-License-Identifier: Apache-2.0
"""The stand-in for Advanced and the rest of the phone that record.sh asks (test-record.sh): `more.py STATE adb's words...`. Its engine's trace is made
from what the stand-in emulator saw of the network since the trace's start, so that a session's trace and capture are of the same packets.
Files in the folder STATE make it fail, each in one way:

    trace-absent, room-wrong    how a start is answered       other-uid      the packets are another app's
    restarts, drops, no-file    once: the engine starts afresh, the trace lacks room, its file does not come
    vpn-drops-in, went-direct   the tunnel goes down in the session named; the flows go another way
    late-file                   once: the trace's file comes only when the state is asked for the next time
    miscounts                   the engine misses a datagram that came
    tc-fails                    the phone's tc refuses
    stranger, no-fence          the phone's firewall counted a packet for another address; it does not answer
    unlisted                    Android's list lacks the recordings
"""
import dataclasses
import json
import os
import sys
import time

UIDS = {"org.visadahyu.lab.shapesapp": 10234, "org.visadahyu.datapavan.advanced": 10235, "org.visadahyu.datapavan.testtool": 10236,
        "org.visadahyu.lab.recorder.a": 10240, "org.visadahyu.lab.recorder.b": 10241}
RECORDERS = [UIDS["org.visadahyu.lab.recorder.a"], UIDS["org.visadahyu.lab.recorder.b"]]
STATE, WORDS = sys.argv[1], sys.argv[2:]
AT = os.path.join(STATE, "engine.json")
PEER = 18850
if os.path.exists(os.path.join(STATE, "peer")):  # where several run at once
    with open(os.path.join(STATE, "peer"), encoding="ascii") as f:
        PEER = int(f.read())


def flag(name):
    return os.path.exists(os.path.join(STATE, name))


def once(name):
    if flag(name):
        os.remove(os.path.join(STATE, name))
        return True
    return False


def load():
    if os.path.exists(AT):
        with open(AT, encoding="ascii") as f:
            return json.load(f)
    return {"on": False, "room": 0, "since": 0, "until": None, "epoch": 1, "n": 0, "over": True, "way": "direct"}


def keep(state):
    with open(AT, "w", encoding="ascii") as f:
        json.dump(state, f)


def trace(state):
    """The packets of the session's ports since the trace's start."""
    sys.path.insert(0, os.environ["SHAPES_TOOLS"])
    import capture
    from tracefile import Trace, TraceError

    with open(os.path.join(STATE, "plain.pcap"), "rb") as f:
        blob = f.read()
    of = [(PEER, UIDS["org.visadahyu.lab.shapesapp"])] if not state.get("several") else [(PEER, RECORDERS[0]), (PEER + 5, RECORDERS[1])]
    events = []
    for port, uid in of:
        try:
            whole = capture.trace(blob, port, uid)
        except TraceError:
            continue
        base = whole.wall_start * 1000
        first = [e for e in whole.events if state["since"] <= base + e.us <= (state["until"] or 1 << 62)]
        events += [dataclasses.replace(e, us=max(0, base + e.us - state["since"])) for e in first]
    events.sort(key=lambda e: e.us)
    if flag("miscounts"):
        gone = next((e for e in events if e.down and e.protocol == 17 and e.payload > 1), None)
        events = [e for e in events if e is not gone]
    return Trace(state["since"] // 1000, 1, events)


def packets(words):
    state, now = load(), time.time_ns() // 1000
    if flag("trace-absent"):
        return "lab-packets absent"
    if words[0] == "start":
        asked = [int(uid) for uid in words[1].split(",")]
        several = asked[0] in (*RECORDERS, UIDS["org.visadahyu.datapavan.testtool"])
        if len(words) != 3 or not several and asked != [UIDS["org.visadahyu.lab.shapesapp"]]:
            return "lab-usage lab-packets start UID[,UID...] [CAPACITY]"
        state["several"] = several
        state.update(on=True, room=int(words[2]), since=now, until=None, over=False)
        keep(state)
        return f"lab-packets started {state['room'] - flag('room-wrong')}"
    if words[0] == "status":
        time.sleep(0.4)  # the stand-in emulator writes what it saw ten times a second
        n = len(trace(state).events) if not state["over"] else 0
        if n and once("restarts"):
            state["epoch"] += 1
            keep(state)
        mine, others = (0, n) if flag("other-uid") else (n, 7)
        return f"lab-packets {'on' if state['on'] else 'off'} {mine} {state['room']} {state['epoch']} {others}"
    if words[0] == "stop":
        state.update(on=False, until=state["until"] or now)
        keep(state)
        return "lab-packets stopped"
    if words[0] == "drain":
        if state["over"]:
            return "lab-packets drain-failed"
        state.update(over=True, n=state["n"] + 1)
        keep(state)
        if once("no-file"):
            return f"lab-packets drain-failed {state['n']}"
        made = trace(state)
        import tracefile

        made.dropped = 3 if once("drops") else 0
        name = f"packets-{state['n']}.bin"
        tracefile.write(os.path.join(STATE, "late." + name if once("late-file") else name), made)
        return f"lab-packets drain-started {state['n']} {len(made.events)} {made.dropped}"
    return "lab-usage"


def service(words):
    if not flag("vpn"):
        return
    state = load()
    way = "direct" if flag("went-direct") else state["way"]
    print("running true", "routes-held false", "counters-since 1800000000000", "mtu 1500", sep="\n  ")
    print(f"  flow-route 2000 direct 3\n  flow-route {UIDS['org.visadahyu.lab.shapesapp']} {way} 4")
    for uid in RECORDERS:
        print(f"  flow-route {uid} {way} 4")
    if "sensor-start" in words:
        print("  sensor-started sdk=34 redact=false named=-\n  sensor-sources assistant=ok usage=read:7")
    elif "sensor-clear" in words:
        print("  sensor-cleared")
    elif "sensor-dump" in words and not flag("unlisted"):
        with open(os.path.join(STATE, "host.log"), encoding="ascii") as f:
            for n, line in enumerate(line.split() for line in f if line.startswith("recorded ")):
                print(f"  sensor-session n={n} kind=mic key={line[1]} source=mic start={line[2]} end={line[3]} silenced={line[2]}:false candidates=-")
    if "lab-packets" in words:
        print("  " + packets(words[words.index("lab-packets") + 1 :]))
    elif "tunnel-store-add" in words:
        state["way"] = "tunnel:1"
        keep(state)
        print("  tunnel-store-added 1")
    elif "tunnel-store-route" in words:
        print("  tunnel-store-routed", *words[words.index("tunnel-store-route") + 1 :])
    elif "chain" in words:
        state["way"] = "direct" if "off" in words else "tool"
        keep(state)
        print("  chain off" if "off" in words else "  chain on")
    elif "known-apps-hand" in words:
        print("  known-apps-handed 88")


def main():
    line = " ".join(WORDS)
    if "pm list packages -U" in line:
        for name in os.listdir(STATE):
            if name.startswith("late."):
                os.rename(os.path.join(STATE, name), os.path.join(STATE, name[5:]))
        print(f"package:{WORDS[-1]} uid:{UIDS[WORDS[-1]]}")
    elif "appops get" in line:
        print("ACTIVATE_VPN: allow")
    elif "MainActivity" in line:
        open(os.path.join(STATE, "vpn"), "w").close()
    elif "dumpsys activity activities" in line:
        with open(os.path.join(STATE, "front"), encoding="ascii") as f:
            print(f"    topResumedActivity=ActivityRecord{{1 u0 {f.read().strip()}/.X t9}}")
    elif "dumpsys activity service" in line:
        service(WORDS[5:])
    elif "deviceidle" in line:
        print("ACTIVE")
    elif "date +%s%3N" in line:
        print(int(time.time() * 1000))
    elif "date +%s" in line:
        print(int(time.time()))
    elif "wmem_default" in line:
        print(212992)
    elif WORDS[0] == "logcat":
        print("listening 10870")
    elif "su 0" in line:
        with open(os.path.join(STATE, "root.log"), "a", encoding="ascii") as f:
            f.write(line.split("su 0 ", 1)[1] + "\n")
        if "-nvxL" in line:
            print(f"    {3 if flag('stranger') else 0}  120 REJECT  all  --  *  *  0.0.0.0/0  0.0.0.0/0  owner UID match 10240 reject-with icmp-port-unreachable")
            sys.exit(1 if flag("no-fence") else 0)
        sys.exit(1 if flag("tc-fails") else 0)
    elif "rm -f no_backup/lab/packets-*.bin" in line:
        for name in os.listdir(STATE):
            if name.startswith("packets-"):
                os.remove(os.path.join(STATE, name))
    elif "run-as" in line:
        name = os.path.join(STATE, os.path.basename(WORDS[-1]))
        if " ls " in line:
            print(*(n for n in os.listdir(STATE) if n.startswith("packets-")), sep="\n")
        elif " stat " in line:
            print(os.path.getsize(name))
        elif WORDS[0] == "exec-out":
            with open(name, "rb") as f:
                sys.stdout.buffer.write(f.read())
        elif " rm " in line and "packets-" in name:
            os.remove(name)
        elif "cat >files" in line:
            with open(os.path.join(STATE, "shapes.conf"), "w", encoding="ascii") as f:
                f.write(sys.stdin.read())


main()
