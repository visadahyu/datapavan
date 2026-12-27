# SPDX-License-Identifier: Apache-2.0
"""A phone that is none, behind an adb that is none, for the tests of run.sh: `adb -s SERIAL WORDS...`. What it is lies in the folder $FAKE_PHONE; each call is written into calls there, and a
call that it does not know into unknown, which fails the test.

**It answers in the words of a real Android 11** (study 1's runs, the dumps that lab/gaps-tools/fake-phone-adb.sh was made from, and Android 11's source), and it gives away all that a
phone knows: its serial, its addresses and this computer's, its own device address, its Wi-Fi's name, another app's name and number, in front of every answer that is more than one value, behind
it, and in every error. Nothing of these may be found in what the runner keeps or says.

Files in $FAKE_PHONE/flags change what it is; test-run.sh says which, where it sets them."""
import os
import sys
import time

P = os.environ["FAKE_PHONE"]
HERE = os.path.dirname(os.path.abspath(__file__))
SERIAL, PHONE4, PHONE6, HOST, MAC, WIFI, OTHER, OTHER_UID = "R00FAKE0XYZ", "192.168.7.23", "fe80::1234:56ff:fe78:9abc", "192.168.7.5", "02:11:22:33:44:55", "HomeWifi", "com.example.bank", 10777
A, B, ADVANCED = "org.visadahyu.lab.recorder.a", "org.visadahyu.lab.recorder.b", "org.visadahyu.datapavan.advanced.lab"
UIDS = {A: 10301, B: 10302, ADVANCED: 10303, OTHER: OTHER_UID, "org.visadahyu.datapavan.advanced": 10250, "com.example.home": 10040}
NOISE = f'{SERIAL} {PHONE4} {PHONE6} {HOST} {MAC} "{WIFI}" {OTHER} uid={OTHER_UID} u0a{OTHER_UID - 10000} OwnerUid: {OTHER_UID}'
SERVICE = f"dumpsys activity service {ADVANCED}/org.visadahyu.datapavan.network.NetworkVpnService"


def path(*names):
    return os.path.join(P, *names)


def has(*names):
    return os.path.exists(path(*names))


def text(*names, default=""):
    if not has(*names):
        return default
    with open(path(*names), encoding="utf-8") as f:
        return f.read().strip()


def put(words, *names):
    with open(path(*names), "w", encoding="utf-8") as f:
        f.write(f"{words}\n")


def flag(name):
    """A flag's word, or "yes"; None where it is not there. One that begins with "once" goes as it is read, "N times" one less."""
    if not has("flags", name):
        return None
    said = text("flags", name)
    if said.startswith("once"):
        os.remove(path("flags", name))
        said = said[4:].strip()
    return said or "yes"


def held(name):
    return set(text(name).splitlines())


def hold(name, line, on=True):
    lines = held(name) - {line} | ({line} if on else set())
    put("\n".join(sorted(lines)), name)


def say(*lines):
    """An answer of several values, with all that a phone knows around it."""
    print(NOISE, *lines, NOISE, sep="\n")


def refuse(words):
    print(words)
    print(f"adb: device '{SERIAL}' {words}", file=sys.stderr)
    sys.exit(255)


def installed():
    return sorted([OTHER, "com.example.home", "android", *(["org.visadahyu.datapavan.advanced"] if has("flags", "released") else []), *(name[:-4] for name in os.listdir(path("apks")))])


def packages(words):
    names = [name for name in installed() if not words or words[-1].startswith("-") or words[-1] in name]
    say(*(f"package:{name}" + (f" uid:{UIDS.get(name, 1000)}" if "-U" in words else "") for name in names))


def networks():
    wifi = text("wifi", default="101")
    out = [f"Active default network: {wifi if not has('flags', 'no-wifi') else '100'}"]
    if has("flags", "no-wifi"):
        out.append("  NetworkAgentInfo{ ni{[type: MOBILE[LTE], state: CONNECTED/CONNECTED, extra: ]}  network{100}  nc{[ Transports: CELLULAR ]}}")
    else:
        out.append(f'  NetworkAgentInfo{{ ni{{[type: WIFI[], state: CONNECTED/CONNECTED, extra: ]}}  network{{{wifi}}}  lp{{{{InterfaceName: wlan0 LinkAddresses: [ {PHONE6}/64,{PHONE4}/24 ]}}}} nc{{[ Transports: WIFI Capabilities: INTERNET&NOT_VPN SSID: "{WIFI}" ]}}}}')
    for there, number, owner in ((has("vpn"), text("vpn"), UIDS[ADVANCED]), (has("flags", "other-vpn"), 105, 10250)):
        if there:
            out.append(f"  NetworkAgentInfo{{ ni{{[type: VPN[], state: CONNECTED/CONNECTED, extra: ]}}  network{{{number}}}  lp{{{{InterfaceName: tun0 }}}} nc{{[ Transports: WIFI|VPN OwnerUid: {owner} ]}}}}")
    say(*out)


# ---- Advanced's engine and its observer.

def state(name, default):
    import json

    return json.loads(text(name)) if has(name) else default


def keep(name, value):
    import json

    put(json.dumps(value), name)


def sessions(since):
    """What the player left of the sessions that began since then."""
    out = []
    for name in sorted(os.listdir(path("played"))):
        if name.endswith(".json"):
            one = state(f"played/{name}", None)
            if one["zero"] >= since:
                out.append(one)
    return out


def packets(words):
    trace, now = state("trace", {"on": False, "uids": [], "room": 0, "since": 0, "epoch": 1, "n": 0, "over": True}), int(time.time() * 1000)
    mine = [(one, p) for one in sessions(trace["since"]) if one["uid"] in trace["uids"] for p in one["packets"]]
    what = words[0]
    if what == "start":
        trace.update(on=True, uids=[int(uid) for uid in words[1].split(",")], room=int(words[2]), since=now, over=False)
        keep("trace", trace)
        return f"lab-packets started {trace['room']}"
    if what == "status":
        return f"lab-packets {'on' if trace['on'] else 'off'} {len(mine) if not trace['over'] else 0} {trace['room']} {trace['epoch'] + (len(mine) > 0 and flag('restarts') is not None)} {7 if trace['on'] else 0}"
    if what == "stop":
        trace["on"] = False
        keep("trace", trace)
        return "lab-packets stopped"
    if what == "drain" and not trace["over"]:
        sys.path.insert(0, HERE)
        import made  # noqa: F401
        import tracefile

        trace.update(over=True, n=trace["n"] + 1)
        keep("trace", trace)
        events = [tracefile.Packet((one["zero"] - trace["since"]) * 1000 + us, one["zero"] + us // 1000, flow, one["uid"], down, payload, wire, protocol)
                  for one, (us, flow, down, payload, wire, protocol) in mine]
        tracefile.write(path("lab", f"packets-{trace['n']}.bin"), tracefile.Trace(trace["since"], 1, sorted(events, key=lambda e: e.us)))
        return f"lab-packets drain-started {trace['n']} {len(events)} 0"
    return "lab-packets drain-failed"


def sensor(words):
    now = int(time.time() * 1000)
    granted = "true" if f"{ADVANCED} android.permission.GET_APP_OPS_STATS" in held("grants") else "false"
    if words[0] == "sensor-stop":
        if has("sensor"):
            os.remove(path("sensor"))
        say("  sensor-stopped")
    elif words[0] == "sensor-start":
        first = not has("sensor")
        if first:
            put(now, "sensor")
        usage = "refused" if f"{ADVANCED} GET_USAGE_STATS" not in held("ops") else "unread" if first else "read:7"
        say("  sensor-started sdk=30 redact=true named=-", f"  sensor-sources assistant=ok voice_interaction=ok keyboard=set accessibility=empty usage={usage}")
    elif not has("sensor"):
        say("  sensor-not-running")
    else:
        sys.path.insert(0, HERE)
        import made

        since = int(text("sensor"))
        mine = [tuple(r) for one in sessions(since) for r in one["recordings"]]
        # Another app of the phone's, as the build would name it if it named it: whatever the build does, none of it is to be kept.
        others = [f"sensor-ops-change at={since} prev=- op=record_audio app={OTHER} uid={OTHER_UID} mode=0 running=false fg={since - 9000}:20 bg=- states=200:{since - 9000}:20 parts=200/1/0:{since - 9000}:20"]
        if flag("no-record"):
            others.append(f"sensor-ops-failed at={now} op=record_audio result=refused error=SecurityException:_uid_{OTHER_UID}_{SERIAL}")
        said = made.observer(mine, since, others, granted)
        print(NOISE)
        print("\n".join("    " + line for line in said.splitlines() if granted == "true" or not line.startswith("sensor-ops-stats")))
        print(NOISE)


def service(words):
    if not has("vpn"):
        return say("No services match")
    if words and words[0].startswith("sensor-"):
        return sensor(words)
    count = {}
    for one in sessions(0):
        count[one["uid"]] = count.get(one["uid"], 0) + 3
    ways = [f"    flow-route {uid} {text('flags', 'went', default='direct')} {n}" for uid, n in count.items()]
    say("    running true", f"    private-dns strict dns.{OTHER}", "    always-on false lockdown false off-since-restart false slot-taken false", "    routes-held false", "    settings-held false",
        f"    addresses COMMON {PHONE4} {HOST}", "    counters-since 36987", f"    flow-route {OTHER_UID} direct 14", f"    flow-route {OTHER_UID} tool 3", *ways,
        *(["    " + packets(words[1:])] if words[:1] == ["lab-packets"] else []))


# ---- What it is told to do.

def player(package):
    import signal

    for name in os.listdir(path("players")):
        if name.startswith(package + " "):
            try:
                os.killpg(int(name.split(" ")[1]), signal.SIGKILL)
            except (ProcessLookupError, ValueError):
                pass
            os.remove(path("players", name))


def start(words):
    package = words[3].split("/")[0]
    if package not in installed():
        return print(f"Error: Activity class {{{words[3]}}} does not exist.")
    put(package, "front")
    print(f"Starting: Intent {{ cmp={words[3]} (has extras) }}")
    if words[3] == f"{ADVANCED}/org.visadahyu.datapavan.network.MainActivity":
        if f"{ADVANCED} ACTIVATE_VPN" in held("ops") and not has("flags", "no-tunnel") and not has("vpn"):
            n = int(text("vpns", default="101")) + 1
            put(n, "vpns")
            put(n, "vpn")
        return None
    if not words[3].endswith("/org.visadahyu.lab.shapesapp.ShapesRecorderPhoneActivity") or has("flags", "never-begins"):
        return None
    records = words[-3:] == ["--ez", "records", "true"]
    if records and f"{package} android.permission.RECORD_AUDIO" not in held("grants"):
        return None
    peer, session = (words[words.index(name) + 1] for name in ("peer", "session"))
    import subprocess

    child = subprocess.Popen([sys.executable, "-I", "-B", os.path.join(HERE, "player.py"), P, package, peer, session, *(["records"] if records else [])],
                             stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=open(path("player.err"), "a"), start_new_session=True)
    put("", "players", f"{package} {child.pid}")
    return None


def reach(command):
    """The runner's one line of shell: a word from the phone to each port, by TCP and by UDP."""
    import re
    import socket

    host = re.search(r"nc -w 3 (\S+)", command)[1]
    lists = re.findall(r"for p in ([\d ]+);", command)
    for kind, ports in zip((socket.SOCK_STREAM, socket.SOCK_DGRAM), lists):
        for port in ports.split():
            if port in (flag("closed") or "").split(","):
                continue
            with socket.socket(socket.AF_INET, kind) as s:
                s.settimeout(3)
                s.bind((PHONE4, 0))
                s.connect((host, int(port)))
                if kind == socket.SOCK_DGRAM:
                    s.send(b"x\n")


def run_as(words):
    line = " ".join(words)
    if words[0] == "sh" and "setup" in line:
        put("seen", "onboarding")
    elif words[0] == "ls":
        say(*sorted(os.listdir(path("lab"))))
    elif words[0] == "stat":
        say(os.path.getsize(path("lab", os.path.basename(words[-1]))))
    elif words[0] == "rm" or words[0] == "sh" and "rm -f no_backup/lab/packets-*.bin" in line:
        for name in os.listdir(path("lab")) if words[0] == "sh" else [os.path.basename(words[-1])]:
            os.remove(path("lab", name))
    else:
        unknown()


def unknown():
    with open(path("unknown"), "a", encoding="utf-8") as f:
        f.write(" ".join(sys.argv[3:]) + "\n")
    sys.exit(1)


def shell(words):
    line = " ".join(words)
    of = {"ro.build.version.sdk": text("flags", "sdk", default="30"), "ro.product.model": text("flags", "model", default="SM-A405FN"), "ro.serialno": SERIAL, "ro.boot.serialno": SERIAL,
          "ro.build.display.id": "RP1A.200720.012.A405FNXXU4CVK1", "ro.build.version.security_patch": "2022-11-01"}
    if words[0] == "getprop":
        print(of.get(words[1], ""))
    elif line.startswith("echo @audio;"):
        call = has("flags", "call")
        mode = has("flags", "voip")
        print(NOISE, "@audio", f"  mModeOwnerPid: {'4711' if call or mode else '0'}", NOISE, "@policy", f" Phone state: AUDIO_MODE_{'IN_CALL' if call else 'IN_COMMUNICATION' if mode else 'NORMAL'}", "@telephony",
              f"    mCallState={'2' if call else '0'}", f"    mCallIncomingNumber={SERIAL}", sep="\n")
    elif line == "dumpsys battery":
        say("  AC powered: false", f"  level: {text('flags', 'battery', default='84')}", "  scale: 100")
    elif line == "dumpsys window policy":
        say("    KeyguardServiceDelegate", f"      showing={'true' if has('flags', 'locked') else 'false'}")
    elif line in ("dumpsys activity activities", "dumpsys window"):
        front = OTHER if has("flags", "covered") else text("front", default="com.example.home")
        if words[1] == "activity":
            say("Display #0 (activities from top to bottom):", f"    mResumedActivity: ActivityRecord{{1b7 u0 {front}/.Main t8}}", f"    mKeyguardShowing={'true' if has('flags', 'locked') else 'false'}", f"    * Hist #1: ActivityRecord{{9 u0 {OTHER}/.Main t3}}")
        else:
            say(f"  mCurrentFocus=Window{{c4d u0 {front}/{front}.Main}}")
    elif line == "dumpsys power":
        say(f"  getWakefulnessLocked()={'Asleep' if has('flags', 'asleep') else 'Awake'}")
    elif line in ("dumpsys deviceidle get deep", "dumpsys deviceidle get light"):
        say("ACTIVE")
    elif line == "dumpsys connectivity":
        networks()
    elif line == "dumpsys audio":
        say("", "RecordActivityMonitor dump time: 3:12:11 PM", f"riid 7; active? {'true' if has('flags', 'records') else 'false'}", f"  session:9 -- source client=MIC, dev=MIC -- uid:{OTHER_UID} -- pack:{OTHER}")
    elif line == "dumpsys appops --op RECORD_AUDIO":
        say("Current AppOps Service state:", f"    Package {OTHER}:", "      RECORD_AUDIO (allow): ", *(["          Running start at: +2s100ms"] if has("flags", "uses") else []))
    elif line == "dumpsys wifi":
        say(f'mWifiInfo SSID: {"<none>" if has("flags", "no-name") else WIFI.join(chr(34) * 2)}, BSSID: 0a:bb:cc:dd:ee:ff, MAC: {MAC}, Supplicant state: COMPLETED')
    elif line in ("ip -o addr", "ip -o -4 addr show wlan0"):
        if has("flags", "no-address"):
            return say()
        print(NOISE, f"30: wlan0    inet {PHONE4}/24 brd 192.168.7.255 scope global wlan0\\       valid_lft forever", *([f"30: wlan0    inet6 {PHONE6}/64 scope link \\       valid_lft forever"] if len(words) == 3 else []), sep="\n")
    elif line == "ip -o link":
        say(f"30: wlan0: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500 qdisc mq state UP \\    link/ether {MAC} brd ff:ff:ff:ff:ff:ff")
    elif words[:3] == ["pm", "list", "packages"]:
        packages(words[3:])
    elif words[:2] == ["pm", "path"]:
        if not has("apks", words[2] + ".apk"):
            sys.exit(1)
        say(f"package:/data/app/~~Xy_z-1w==/{words[2]}-Ab-c_9==/base.apk")
    elif words[0] == "sha256sum":
        import hashlib

        with open(path("apks", words[1].split("/")[4].split("-")[0] + ".apk"), "rb") as f:
            say(f"{hashlib.sha256(f.read()).hexdigest()}  {words[1]}")
    elif line == "cmd appops query-op --user 0 ACTIVATE_VPN allow":
        say("com.example.vpn", *sorted(one.split()[0] for one in held("ops") if one.endswith(" ACTIVATE_VPN")))
    elif words[:3] == ["cmd", "package", "resolve-activity"]:
        say("priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=true", "com.example.home/.Launcher")
    elif words[:2] == ["settings", "get"]:
        print("com.example.vpn" if words[3] == "always_on_vpn_app" and has("flags", "always-on") else text("settings", words[3], default="null"))
    elif words[:3] == ["settings", "put", "global"]:
        put(words[4], "settings", words[3])
    elif words[:3] == ["settings", "delete", "global"]:
        if has("settings", words[3]):
            os.remove(path("settings", words[3]))
        print("Deleted 1 rows")
    elif words[:2] in (["pm", "grant"], ["pm", "revoke"]) and words[2:4] == ["--user", "0"]:
        if words[4] not in installed() or words[5].endswith("GET_APP_OPS_STATS") and has("flags", "no-grant"):
            refuse(f"java.lang.SecurityException: Package {words[4]} for {SERIAL}")
        hold("grants", f"{words[4]} {words[5]}", words[1] == "grant")
    elif words[:4] == ["appops", "set", "--user", "0"]:
        hold("ops", f"{words[4]} {words[5]}", words[6] == "allow")
    elif words[:4] == ["appops", "get", "--user", "0"]:
        say(f"{words[5]}: allow" if f"{words[4]} {words[5]}" in held("ops") else "No operations.")
    elif line == "am wait-for-broadcast-idle":
        say("All broadcast queues are idle!")
    elif words[:2] == ["am", "force-stop"]:
        if has("flags", "slow-stop") and has("played"):
            time.sleep(float(text("flags", "slow-stop")))
        player(words[2])
        if text("front") == words[2]:
            put(ADVANCED if has("vpn") else "com.example.home", "front")
        if words[2] == ADVANCED:
            for name in ("vpn", "sensor"):
                if has(name):
                    os.remove(path(name))
    elif words[:3] == ["am", "start", "-n"]:
        start(words)
    elif words[:2] == ["pm", "uninstall"]:
        if not has("apks", words[2] + ".apk") or has("flags", "stuck"):
            refuse("Failure [DELETE_FAILED_INTERNAL_ERROR]")
        player(words[2])
        os.remove(path("apks", words[2] + ".apk"))
        for name in ("grants", "ops"):
            for one in held(name):
                if one.startswith(words[2] + " "):
                    hold(name, one, False)
        if words[2] == ADVANCED and has("vpn"):
            os.remove(path("vpn"))
        print("Success")
    elif line.startswith(SERVICE):
        service(words[4:])
    elif words[:2] == ["run-as", ADVANCED]:
        run_as(words[2:])
    elif line.startswith("for p in "):
        reach(line)
    elif line == "ps -A -o ARGS | grep -c '^nc -[uw] '; true":
        say(text("flags", "nc-stays", default="0"))
    elif line == "date +%s":
        say(int(time.time()))
    else:
        unknown()


def main():
    if sys.argv[1:2] != ["-s"] or sys.argv[2] != SERIAL:
        put(" ".join(sys.argv[1:]), "unnamed")
        sys.exit(1)
    words = sys.argv[3:]
    with open(path("calls"), "a", encoding="utf-8") as f:
        f.write(" ".join(words).replace("\n", " ") + "\n")
    if has("flags", "call"):
        with open(path("calls-in-a-call"), "a", encoding="utf-8") as f:
            f.write(" ".join(words).replace("\n", " ") + "\n")
    # "WORDS|FLAG|ITS WORD": once a call with these words has come, the flag is there.
    after, name, word = (text("flags", "then") + "||").split("|")[:3]
    if after and after in " ".join(words):
        os.remove(path("flags", "then"))
        put(word or "yes", "flags", name)
    print(f"* daemon started; {NOISE}", file=sys.stderr)
    # A cable that is out: nothing is answered, and adb's own words name the phone.
    if has("flags", "gone"):
        print(f"error: device '{SERIAL}' not found", file=sys.stderr)
        sys.exit(1)
    if words[0] == "shell":
        shell(words[1:])
    elif words == ["get-state"]:
        print("device")
    elif words == ["get-serialno"]:
        print(SERIAL)
    elif words[:3] == ["exec-out", "run-as", ADVANCED] and words[3] == "cat":
        with open(path("lab", os.path.basename(words[4])), "rb") as f:
            sys.stdout.buffer.write(f.read())
    elif words[:5] == ["logcat", "-d", "-v", "epoch", "-T"] and words[6:] == ["-s", "ShapesLab:I"]:
        say(*(line for line in text("logcat").splitlines() if float(line.split()[0]) >= float(words[5])))
    elif words != ["reconnect"]:
        unknown()


main()
