# SPDX-License-Identifier: Apache-2.0
"""The stand-in for Advanced and the rest of the phone that record.sh asks (test-record.sh): `more.py STATE adb's words...`. Its engine's trace is made
from what the stand-in emulator saw of the network since the trace's start, so that a session's trace and capture are of the same packets.

**It answers as the real build does, and never what a runner hopes for:** each answer is written after the code that gives the real one, which is named
beside it. A command that the real one passes over in silence gets no answer here either.

Files in the folder STATE make it fail, each in one way:

    trace-absent, room-wrong    how a start is answered       other-uid      the packets are another app's
    restarts, drops, no-file    once: the engine starts afresh, the trace lacks room, its file does not come
    vpn-drops-in, went-direct   the tunnel goes down in the session named; the flows go another way
    late-file                   once: the trace's file comes only when the state is asked for the next time
    miscounts                   the engine misses a datagram that came
    tc-fails                    the phone's tc refuses
    stranger, no-fence          the phone's firewall counted packets for another address, of the recorder A or of the UID in the file; it does not answer
    jump-gone                   the firewall's own chain is there, and nothing leads to it
    unlisted                    Android's list lacks the recordings
    observer-gone, no-grant     the observer does not run when it is asked for its list; Android's record is refused to it
    switch-does-nothing         the switch for every microphone is taken, and changes nothing
    luanti-idles, mumla-refused the game joins and sends nothing; the server never has Mumla in
    covered, locked             Android's own settings are in front of the app; the phone is locked, and nothing is
"""
import dataclasses
import json
import os
import re
import signal
import subprocess
import sys
import time
from collections import Counter

UIDS = {"org.visadahyu.lab.shapesapp": 10234, "org.visadahyu.datapavan.advanced": 10235, "org.visadahyu.datapavan.testtool": 10236,
        "org.visadahyu.lab.recorder.a": 10240, "org.visadahyu.lab.recorder.b": 10241, "se.lublin.mumla": 10250, "net.minetest.minetest": 10251}
MUMLA, LUANTI = "se.lublin.mumla", "net.minetest.minetest"
APKS = {"shapes-app.apk": "org.visadahyu.lab.shapesapp", "advanced.apk": "org.visadahyu.datapavan.advanced", "test-tool.apk": "org.visadahyu.datapavan.testtool",
        "recorder-a.apk": "org.visadahyu.lab.recorder.a", "recorder-b.apk": "org.visadahyu.lab.recorder.b", "mumla.apk": MUMLA, "luanti.apk": LUANTI}
RECORDERS = [UIDS["org.visadahyu.lab.recorder.a"], UIDS["org.visadahyu.lab.recorder.b"]]
KEPT_FLOWS = 512  # NetworkVpnService.kt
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
    return {"on": False, "room": 0, "since": 0, "until": None, "epoch": 1, "n": 0, "over": True, "ways": {}, "flows": [], "sensor": None, "fence": {}}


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
    for port, uid in ((PEER + 9, UIDS[MUMLA]), (PEER + 4, UIDS[LUANTI])) if state.get("several") else ():
        try:
            whole = capture._between(blob, range(port, port + 1), uid)
        except TraceError:
            continue
        base = whole.wall_start * 1000
        events += [dataclasses.replace(e, us=base + e.us - state["since"], flow=e.flow + 2000) for e in whole.events if state["since"] <= base + e.us <= (state["until"] or 1 << 62)]
    # What goes through the tool is counted twice: as the app's, and as the tool's own.
    tool = UIDS["org.visadahyu.datapavan.testtool"]
    if tool in state.get("uids", ()):
        events += [dataclasses.replace(e, uid=tool, flow=e.flow + 1000) for e in events if way_of(e.uid, state) == "tool"]
    events = sorted((e for e in events if e.uid in state.get("uids", (e.uid,))), key=lambda e: e.us)
    if flag("miscounts"):
        gone = next((e for e in events if e.down and e.protocol == 17 and e.payload > 1), None)
        events = [e for e in events if e is not gone]
    return Trace(state["since"] // 1000, 1, events)


def version():
    """The stand-in's Android, by its AVD's name."""
    with open(os.path.join(STATE, "avd"), encoding="ascii") as f:
        return int(re.search(r"-(\d\d)-\d{8}T", f.read())[1])


def way_of(uid, state):
    return "direct" if flag("went-direct") else state["ways"].get(str(uid), "direct")


def packets(words):
    state, now = load(), time.time_ns() // 1000
    if flag("trace-absent"):
        return "lab-packets absent"
    if words[0] == "start":
        asked = [int(uid) for uid in words[1].split(",")]
        several = asked[0] in (*RECORDERS, UIDS["org.visadahyu.datapavan.testtool"], UIDS[MUMLA], UIDS[LUANTI])
        if len(words) != 3 or not several and asked != [UIDS["org.visadahyu.lab.shapesapp"]]:
            return "lab-usage lab-packets start UID[,UID...] [CAPACITY]"
        state.update(several=several, uids=asked)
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
        if state["on"]:
            # The engine keeps its last flows, whatever session they were of, each with the way it went (engine.rs, `keep_flows`).
            state["flows"] += [[uid, way_of(uid, state)] for uid, _ in sorted({(e.uid, e.flow) for e in trace(state).events})]
            state["flows"] = state["flows"][-KEPT_FLOWS:]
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


def recordings(since):
    """What the apps' stand-ins recorded from `since` on: (Android's number of it, from, to, [(at, silenced)], the app's UID)."""
    out = []
    if os.path.exists(os.path.join(STATE, "host.log")):
        with open(os.path.join(STATE, "host.log"), encoding="ascii") as f:
            for _, key, begun, closed, states, name in (line.split() for line in f if line.startswith("recorded ")):
                if int(begun) >= since:
                    out.append((key, int(begun), int(closed), [(int(at), word == "true") for at, word in (one.split(":") for one in states.split("|"))],
                                UIDS[MUMLA] if name == "mumla" else RECORDERS["AB".index(name[-1])]))
    return out


def observed(sensor):
    """The observer's list as SensorSpike.kt and OpsSpike.kt give it: its timeline holds what came since it began or was cleared, and the line on
    the grant is written once, at the first reading of an observer's life."""
    sdk, lines, timeline = version(), [], []
    since, granted, package = max(sensor["began"], sensor["cleared"]), "false" if flag("no-grant") else "true", {uid: name for name, uid in UIDS.items()}
    if sensor["began"] >= sensor["cleared"]:
        timeline += [f"sensor-mode at={since} mode=NORMAL by=start", f"sensor-recordings at={since} list=-", f"sensor-ops-grant at={since} granted={granted}"]
    for n, (key, begun, closed, states, uid) in enumerate([] if flag("unlisted") else recordings(since)):
        lines.append(f"sensor-session n={n + 1} kind=mic key={key} source=MIC start={begun} end={closed} silenced=" + "|".join(f"{at}:{str(silent).lower()}" for at, silent in states)
                     + f" screen_start=on lock_start=unlocked mode_start=NORMAL candidates={package[uid]}/fgs-typed/granted/1;com.keys/keyboard/denied/6 candidates_end=-")
        timeline += [f"sensor-recordings at={at} list={key}:MIC:{str(silent).lower()}" for at, silent in states] + [f"sensor-recordings at={closed} list=-"]
        timeline += [f"sensor-ops-edge at={at} kind=mic read={at + 5 if granted == 'true' else '-'} grant={granted} running=1 took_us=9" for at in (begun, closed)]
        if granted == "true" and (sdk < 31 or any(not silent for _, silent in states)):
            entry = f"op=record_audio app={package[uid]} uid={uid} mode=0 running={{}} fg={begun}:{{}} bg=- states=200:{begun}:{{}} parts=-"
            timeline += [f"sensor-ops-change at={begun + 2} prev={begun - 50} " + entry.format("true", 2, 2), f"sensor-ops-change at={closed + 40} prev={closed} " + entry.format("false", closed - begun, closed - begun)]
    return lines + timeline + ["sensor-ops-stats op=record_audio readings=9 failed=0 median_us=9 p95_us=9 max_us=9"]


def sensor(words):
    """SensorSpike.dump: nothing else of the service is printed beside it."""
    state, now = load(), int(time.time() * 1000)
    if "sensor-start" in words:
        first = state["sensor"] is None
        state["sensor"] = state["sensor"] or {"began": now, "cleared": 0}
        # What it says of its usage events is of the last reading, and at its first start there was none.
        print("  sensor-started sdk=34 redact=false named=-\n  sensor-sources assistant=ok voice_interaction=ok keyboard=set:com.keys accessibility=empty usage=" + ("unread" if first else "read:7"))
    if "sensor-dump" in words:
        print("  sensor-not-running" if state["sensor"] is None or flag("observer-gone") else "\n".join("  " + line for line in observed(state["sensor"])))
    if "sensor-clear" in words:
        if state["sensor"]:
            state["sensor"]["cleared"] = now
        print("  sensor-cleared")
    if "sensor-stop" in words:
        state["sensor"] = None
        print("  sensor-stopped")
    keep(state)


def service(words):
    if not flag("vpn"):
        return
    if any(w.startswith("sensor-") for w in words):
        return sensor(words)
    state = load()
    print("running true", "routes-held false", "settings-held false", "counters-since 1800000000000", "mtu 1500", sep="\n  ")
    # debugChain, in its order; `chain` with fewer than five words after it is passed over.
    if "unchain" in words:
        state["ways"] = {uid: way for uid, way in state["ways"].items() if way != "tool"}
        print("  chain off")
    elif "chain" in words and len(words) - words.index("chain") > 5:
        apps = words[words.index("chain") + 5]
        state["ways"].update({uid: "tool" for uid in apps.split(",")})
        print("  chain on")
    for (uid, way), n in sorted(Counter(map(tuple, [[2000, "direct"], *state["flows"]])).items()):
        print(f"  flow-route {uid} {way} {n}")
    if "tunnel-store-add" in words:
        print("  tunnel-store-added 1")
    elif "tunnel-store-route" in words:
        package, slot = words[words.index("tunnel-store-route") + 1 :]
        state["ways"][str(UIDS[package])] = f"tunnel:{slot}"
        print("  tunnel-store-routed", package, slot)
    if "known-apps-hand" in words:
        print("  known-apps-handed " + ("88" if words[words.index("known-apps-hand") + 1] == "on" else "none"))
    keep(state)
    if "lab-packets" in words:
        print("  " + packets(words[words.index("lab-packets") + 1 :]))


def stranger():
    """The UID whose packets the firewall refused, or no word of any rule's."""
    if not flag("stranger"):
        return "nobody"
    with open(os.path.join(STATE, "stranger"), encoding="ascii") as f:
        uid = f.read().strip()
    return uid if uid.isdigit() else str(RECORDERS[0])


def fence(words):
    """The phone's iptables, as far as the study's fence asks it."""
    state = load()
    table = state["fence"].setdefault(words[0], {"rules": None, "jump": False})
    ask = words[1:]
    code = 0
    if ask == ["-N", "shapes_lab"]:
        code = int(table["rules"] is not None)
        table["rules"] = table["rules"] or []
    elif table["rules"] is None or flag("no-fence") and "-S" in ask:
        code = 1
    elif ask == ["-F", "shapes_lab"]:
        table["rules"] = []
    elif ask[:2] == ["-A", "shapes_lab"]:
        table["rules"].append(" ".join(ask[2:]))
    elif ask[1:] == ["OUTPUT", "-j", "shapes_lab"]:
        if ask[0] == "-I":
            table["jump"] = True
        else:
            code = int(not table["jump"] or flag("jump-gone") and ask[0] == "-C")
            table["jump"] = table["jump"] and ask[0] != "-D"
    elif "-S" in ask:
        print("-N shapes_lab")
        reads = table["reads"] = table.get("reads", 0) + 1  # what is refused grows from one reading to the next
        went = os.path.getsize(os.path.join(STATE, "plain.pcap")) // 100 if os.path.exists(os.path.join(STATE, "plain.pcap")) and not flag("jump-gone") else 0
        for rule in table["rules"]:
            match, _, target = rule.rpartition(" -j ")
            n = 3 * reads * (stranger() in match.split()) if target == "REJECT" else went if words[0] == "iptables" else 0
            print(f"-A shapes_lab {match + ' ' if match else ''}-c {n} {n * 80} -j {target}")
    keep(state)
    sys.exit(code)


# ---- The two programs, by their sources (Mumla 3.7.3, Luanti 5.18.1; the settings' places and the questions they ask are named in programs.sh).

def on_phone(path):
    return os.path.join(STATE, "files", path.strip("/").replace("/", "_"))


def has(path, *words):
    if not os.path.exists(on_phone(path)):
        return False
    with open(on_phone(path), encoding="utf-8") as f:
        text = f.read()
    return all(word in text for word in words)


def screen(**now):
    path = os.path.join(STATE, "screen.json")
    old = {"front": "", "mumla": None, "luanti": None, "trusted": False}
    if os.path.exists(path):
        with open(path, encoding="ascii") as f:
            old = json.load(f)
    if now:
        with open(path, "w", encoding="ascii") as f:
            json.dump({**old, **now}, f)
        if "front" in now:
            if now["front"] != old["front"]:
                open(os.path.join(STATE, "between"), "w").close()
            with open(os.path.join(STATE, "front"), "w", encoding="ascii") as f:
                f.write(now["front"] + "\n")
    return {**old, **now}


def runs(package, port):
    subprocess.Popen([sys.executable, "-I", "-B", os.path.join(os.path.dirname(os.path.abspath(__file__)), "program.py"), f"{STATE}:{package}", str(port)],
                     stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True)


SPOTS = {"Connect": (700, 1500, 900, 1600), "Allow": (650, 1700, 850, 1800)}


def connected():
    screen(mumla="in")
    if not flag("mumla-refused"):
        runs(MUMLA, PEER + 9)
        with open(os.path.join(STATE, "mumla-records"), "w", encoding="ascii") as f:
            f.write(str(int(time.time() * 1000)))


def at_the_screen(line):
    now = screen()
    if "am start" in line and MUMLA in line:
        if now["mumla"] is None and "action.VIEW" in line and has(f"/data/data/{MUMLA}/shared_prefs/{MUMLA}_preferences.xml", 'name="firstRun" value="false"', ">continuous<"):
            now = screen(mumla="Connect")
        screen(front=f"{MUMLA}/.app.MumlaActivity")
    elif "am start" in line:
        conf = f"/data/media/0/Android/data/{LUANTI}/files/Minetest/minetest.conf"
        if now["luanti"] is None:
            # Without our settings it asks its makers' servers, and an old key's name opens a question before the menu.
            if not has(conf, "address = 10.0.2.2", "serverlist_url = \n", "update_information_url = \n"):
                open(os.path.join(STATE, "stranger"), "w").close()
            screen(luanti="question" if has(conf, "KEY_KEY_") else "menu" if has(conf, "maintab_LAST = online", "enable_split_login_register = false") else "another tab")
        screen(front=f"{LUANTI}/.GameActivity")
    elif "uiautomator dump" in line:
        shown = now["mumla"] if now["front"].startswith(MUMLA) and now["mumla"] in SPOTS else None
        nodes = "" if shown is None else "<node text=\"{0}\" class=\"android.widget.Button\" enabled=\"true\" bounds=\"[{1},{2}][{3},{4}]\" />".format(shown, *SPOTS[shown])
        os.makedirs(os.path.join(STATE, "files"), exist_ok=True)
        with open(on_phone(WORDS[-1]), "w", encoding="utf-8") as f:
            f.write(f"<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation=\"0\"><node text=\"\" class=\"android.widget.FrameLayout\" enabled=\"true\" bounds=\"[0,0][1080,2400]\">{nodes}</node></hierarchy>")
    elif "input tap" in line and now["mumla"] in SPOTS and now["front"].startswith(MUMLA):
        x, y = map(int, WORDS[-2:])
        x1, y1, x2, y2 = SPOTS[now["mumla"]]
        if not (x1 <= x <= x2 and y1 <= y <= y2):
            return
        if now["mumla"] == "Connect" and not now["trusted"]:
            screen(mumla="Allow")
        else:
            screen(trusted=True)
            connected()
    elif "input tap" in line and now["luanti"] == "menu" and now["front"].startswith(LUANTI):
        # The button "Login" of 5.18.1 on a screen of 2400 by 1080, from the picture of 2026-12-25.
        x, y = map(int, WORDS[-2:])
        if 1716 <= x <= 1971 and 793 <= y <= 867:
            screen(luanti="in")
            runs(LUANTI, PEER + 4)
            if has(f"/data/media/0/Android/data/{LUANTI}/files/Minetest/minetest.conf", "continuous_forward = true") and not flag("luanti-idles"):
                open(os.path.join(STATE, "walks"), "w").close()


def stopped(package):
    """What runs of an app ends with it; its stand-in is named by it."""
    subprocess.run(["pkill", "-KILL", "-f", f"^(java -Dapp=|.*/program.py ){re.escape(STATE)}:{re.escape(package)} "], check=False)
    if package == LUANTI:
        screen(luanti=None)
        if flag("walks"):
            os.remove(os.path.join(STATE, "walks"))
    if package == MUMLA:
        screen(mumla=None)
        # What was behind it is in front again, as on Android 14 (2026-12-25).
        if screen()["front"].startswith(MUMLA):
            screen(front="org.visadahyu.datapavan.advanced/org.visadahyu.datapavan.network.MainActivity")
        path = os.path.join(STATE, "mumla-records")
        if os.path.exists(path):
            with open(path, encoding="ascii") as f:
                begun = f.read()
            os.remove(path)
            with open(os.path.join(STATE, "host.log"), "a", encoding="ascii") as f:
                f.write(f"recorded {int(begun) % 1_000_000} {begun} {int(time.time() * 1000)} {begun}:false mumla\n")


def activities():
    """Android's list of activities, long and in two pieces, with the line that is asked for among its first. So it is on a real one: of 80 such lists that this
    project's checks kept from emulators of Android 10 and later in December 2026 (scripts/adb-ui.sh, `activities.txt`) that line begins 190 to 5,100 bytes
    from the top, and 1,300 to 45,000 bytes come after it. What reads them has gone once it has its line, and then adb ends by SIGPIPE. The form of the
    lines is theirs too: Android 13 and later say topResumedActivity=, those before mResumedActivity:, and it is not there while the phone is locked, nor
    for a moment between two apps: here the first list after one of the two programs came to the front, or went, has none."""
    signal.signal(signal.SIGPIPE, signal.SIG_DFL)
    with open(os.path.join(STATE, "front"), encoding="ascii") as f:
        front = f.read().strip()
    between = flag("between")
    if between:
        os.remove(os.path.join(STATE, "between"))
    record = f"ActivityRecord{{98e26ce u0 {front if '/' in front else front + '/org.visadahyu.lab.shapesapp.ShapesRecorderActivity'} t22}}"
    out = ["ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)", "Display #0 (activities from top to bottom):",
           "  * Task{bedf1c #22 type=standard U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}", "    isSleeping=false"]
    if flag("covered"):  # something else is there in the app's place
        record = "ActivityRecord{4b1d0c5 u0 com.android.settings/.Settings t23}"
    if not flag("locked") and not between:
        out.append(("    topResumedActivity=" if version() > 32 else "    mResumedActivity: ") + record)
    out += [f"    * Hist  #0: {record}"] + [f"      mOverrideConfig={{1.0 310mcc260mnc [en_US] ldltr sw411dp w411dp h842dp 420dpi nrml long port finger qwerty/v/v -nav/h s.{n}}}" for n in range(300)]
    text = ("\n".join(out) + "\n").encode()
    os.write(1, text[:4096])
    time.sleep(0.02)
    os.write(1, text[4096:])


def android_log():
    """What `logcat -b main,system,crash,events -v epoch` has, in the words of the logs that this project's checks kept from real emulators in December 2026
    (scripts/adb-ui.sh, `logcat.txt`): lines on our apps among those on others, and an older one that is there only where nobody says from when (-T)."""
    since = float(WORDS[WORDS.index("-T") + 1]) if "-T" in WORDS else 0
    now, app = time.time(), "org.visadahyu.lab.recorder.a"
    for at, tag, words in ((since - 5 if since else now, "I ActivityManager", f"Killing 1971:{app}/u0a240 (adj 200): stop {app} due to from pid 4001"),
                           (now, "I DownloadManager", f"DownloadManager.downloadInternal():385 Download for {app} scheduled"),
                           (now, "I ActivityManager", "Process WebViewLoader-x86_64 (pid 782) has died: psvc PER "),
                           (now, "I am_proc_died", "[0,782,WebViewLoader-x86_64,-700,0]"),
                           (now, "I wm_set_resumed_activity", f"[0,{app}/org.visadahyu.lab.shapesapp.ShapesRecorderActivity,minimalResumeActivityLocked - onActivityStateChanged]"),
                           (now, "I ActivityManager", f"Process {app} (pid 4713) has died: fore TOP "),
                           (now, "I am_kill ", f"[0,4713,{app},200,stop {app} due to from pid 4528]"),
                           (now, "I DatapavanTestTool", "connect 192.0.2.53 443 refused"), (now, "I ShapesLab", "session=c07-a34-1.A result=begun"), (now, "E AndroidRuntime", "FATAL EXCEPTION: main")):
        if at >= since:
            print(f"{at:23.3f}   546  1244 {tag}: {words}")


def main():
    line = " ".join(WORDS)
    if "pm list packages -U" in line:
        for name in os.listdir(STATE):
            if name.startswith("late."):
                os.rename(os.path.join(STATE, name), os.path.join(STATE, name[5:]))
        # Of an app that is not installed Android says nothing.
        with open(os.path.join(STATE, "installed"), encoding="ascii") as f:
            if WORDS[-1] in {APKS.get(line.strip()) for line in f}:
                print(f"package:{WORDS[-1]} uid:{UIDS[WORDS[-1]]}")
    elif "appops get" in line:
        print("ACTIVATE_VPN: allow")
    elif "datapavan.network.MainActivity" in line:
        open(os.path.join(STATE, "vpn"), "w").close()
    elif "dumpsys activity activities" in line:
        activities()
    elif "dumpsys activity service" in line:
        service(WORDS[5:])
    elif "deviceidle" in line:
        print("ACTIVE")
    elif "date +%s%3N" in line:
        print(int(time.time() * 1000))
    elif "date +%s" in line:
        print(int(time.time()))
    elif "am start " in line and (MUMLA in line or LUANTI in line) or "uiautomator" in line or "shell input" in line:
        at_the_screen(line)
    elif "rm -f /data/local/tmp/" in line:
        if os.path.exists(on_phone(WORDS[-1])):
            os.remove(on_phone(WORDS[-1]))
    elif "cat /data/local/tmp/" in line:
        with open(on_phone(WORDS[-1]), encoding="utf-8") as f:
            sys.stdout.write(f.read())
    elif "wmem_default" in line:
        print(212992)
    elif WORDS[0] == "logcat" and "events" in line:
        android_log()
    elif WORDS[0] == "logcat":
        # The log keeps what the tool said at each of its starts.
        if flag("tool.log"):
            with open(os.path.join(STATE, "tool.log"), encoding="ascii") as f:
                sys.stdout.write(f.read())
    elif "start-foreground-service" in line:
        with open(os.path.join(STATE, "tool.log"), "a", encoding="ascii") as f:
            f.write("listening 10870\n")
    elif "am force-stop" in line:
        stopped(WORDS[-1])
    elif "cmd sensor_privacy" in line:
        # It says nothing, whether it did anything or not.
        off = os.path.join(STATE, "mic-off")
        if WORDS[3] == "enable" and not flag("switch-does-nothing"):
            open(off, "w").close()
        elif os.path.exists(off):
            os.remove(off)
    elif "su 0" in line:
        with open(os.path.join(STATE, "root.log"), "a", encoding="ascii") as f:
            f.write(line.split("su 0 ", 1)[1] + "\n")
        asked = line.split("su 0 ", 1)[1].split()
        if asked[0] in ("iptables", "ip6tables"):
            fence(asked)
        os.makedirs(os.path.join(STATE, "files"), exist_ok=True)
        if asked[0] == "sh":
            with open(on_phone(asked[-1].split(">")[1].rstrip("'")), "w", encoding="utf-8") as f:
                f.write(sys.stdin.read())
        elif asked[0] == "cat" and os.path.exists(on_phone(asked[1])):
            with open(on_phone(asked[1]), encoding="utf-8") as f:
                sys.stdout.write(f.read())
        elif asked[0] == "stat":
            print("u:object_r:app_data_file:s0:c10,c256,c512,c768")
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
