#!/usr/bin/env python3
"""Reads what lab/strict-dns/rounds.sh and boots.sh kept, and says of each round and each boot why it went as it did.

    read.py facts FILE           one observation (observe.sh), a "name value" line for each fact
    read.py rounds DIR           the rounds of a run: summary.txt in DIR, printed too
    read.py boots DIR            the boots of a run: the same
    read.py --self-test

The question (docs/ci-flakes.md, the rows of verify-private-dns.sh): under strict Private DNS every TCP connection of the
network part's is at times unreachable. The reading these runs try to break: the emulator's Wi-Fi came up without IPv4 routes
in the kernel, though Android's account of it lists them, so Android's default network was mobile data; strict mode takes
mobile data's validation, since its resolver does not know the lab's provider, and Android's default network becomes that
Wi-Fi, on which nothing leaves. A failing round is given the first cause whose facts it has:

    default-without-routes  the kernel has no IPv4 default route for Android's default network
    kernel-default-differs  the kernel's own default network is another than Android's, or none
    ingress-filter          Android's filter holds the network part's own UID
    gateway-silent          the route is there, and its gateway answers no ARP
    network-part            the kernel routes a protected socket, its gateway answers, and the connections of the apps in the
                            tunnel still fail: the network part's own fault, or one not named here
    names-only              connections pass, names do not resolve
    not-told                an observation is missing or cannot be read

Exit status: 0 where the run is whole and the reading held in every round, 1 where it did not, 2 where the run is not whole.
"""
import gzip
import os
import re
import sys
import tempfile

KINDS = ("as-is", "dead", "off", "dead-off")
# A default route's destination, as Android's account writes it and as `ip route` does.
V4_DEFAULT = "0.0.0.0/0"


def sections(text):
    """The observation's parts, by the name after "== "."""
    parts, name = {}, None
    for line in text.replace("\r", "").splitlines():
        if line.startswith("== "):
            name = line[3:].strip()
            parts.setdefault(name, [])
        elif name is not None:
            parts[name].append(line)
    return parts


def networks(lines):
    """Android's own account: its default network's number, and each network's, by number."""
    default, found = None, {}
    for line in lines:
        said = re.match(r"\s*Active default network: (\S+)", line)
        if said:
            default = int(said[1]) if said[1].isdigit() else None
        agent = re.search(r"NetworkAgentInfo\s*\{\s*network\s*\{(\d+)\}", line)
        if not agent or int(agent[1]) in found:
            continue
        transports = re.search(r"Transports: ([A-Z_|]+)", line)
        capabilities = re.search(r"Capabilities: ([A-Z_&]+)", line)
        interface = re.search(r"InterfaceName: (\S+)", line)
        routes = re.search(r"Routes: \[([^\]]*)\]", line)
        holds = set(capabilities[1].split("&")) if capabilities else set()
        found[int(agent[1])] = {
            "transports": transports[1] if transports else "?",
            "validated": "VALIDATED" in holds,
            "private_dns_broken": "PRIVATE_DNS_BROKEN" in holds,
            "interface": interface[1] if interface else None,
            "v4_default": V4_DEFAULT in (routes[1] if routes else ""),
        }
    return default, found


def table_routes(lines, interface):
    """The destinations of the routes over the interface in Android's table for it. Not the kernel's main and local tables, nor
    the second one of Android 14's netd ("wlan0_local"), which holds what is on the link alone: a socket bound to its network,
    as the network part's resolver's are, never uses it, and nothing beyond the link is reached by it."""
    found = []
    for line in lines:
        words = line.split()
        if "table" not in words or "dev" not in words:
            continue
        table = words[words.index("table") + 1]
        if table in ("local", "main") or table.endswith("_local") or (table.isdigit() and int(table) >= 10**9):
            continue
        if words[words.index("dev") + 1] != interface:
            continue
        if words[0] in ("local", "broadcast", "multicast", "anycast"):
            continue
        found.append(words[0])
    return found


def kernel_default(lines):
    """The table the kernel's rule for a socket of no network names (netd's RULE_PRIORITY_DEFAULT_NETWORK), or None."""
    for line in lines:
        rule = re.match(r"\d+:\s+from all fwmark 0x0/0xffff iif lo lookup (\S+)", line)
        if rule:
            return rule[1]
    return None


def facts(text):
    """What one observation says, None for what it does not."""
    parts = sections(text)
    default, found = networks(parts.get("connectivity", []))
    now = found.get(default)
    interface = now["interface"] if now else None
    fact = {
        "default": default,
        "transport": now["transports"] if now else None,
        "validated": now["validated"] if now else None,
        "interface": interface,
        "android_v4_default": now["v4_default"] if now else None,
        "kernel_v4": None,
        "kernel_v4_default": None,
        "kernel_v6_default": None,
        "kernel_default": kernel_default(parts.get("ip rule", [])),
        "route_get": None,
        "neighbour": None,
        "filter": None,
        "wifi": None,
        "wifi_v4_default": None,
        "wifi_validated": None,
        "first_hop": None,
        "tcp_unreachable": None,
        "tcp_opened": None,
        "networks": "; ".join(
            f"{number} {of['transports']} {'validated' if of['validated'] else 'not-validated'}"
            for number, of in sorted(found.items())
        ),
    }
    v4 = parts.get("ip -4 route show table all")
    if v4 and interface:
        routes = table_routes(v4, interface)
        fact["kernel_v4"] = " ".join(routes) or "none"
        fact["kernel_v4_default"] = "default" in routes
        v6 = parts.get("ip -6 route show table all") or []
        fact["kernel_v6_default"] = "default" in table_routes(v6, interface)
    for number, of in found.items():
        if of["transports"] == "WIFI":
            fact["wifi"] = number
            fact["wifi_validated"] = of["validated"]
            fact["wifi_v4_default"] = "default" in table_routes(v4, of["interface"]) if v4 else None
    got = " ".join(line.strip() for line in parts.get("route get", []) if line.strip())
    if got:
        # "RTNETLINK answers: Network is unreachable", or "10.153.53.1 via 10.0.2.2 dev wlan0 table wlan0 src 10.0.2.16 ...".
        fact["route_get"] = "unreachable" not in got and " dev " in f" {got} "
    if interface:
        for line in parts.get("ip neigh", []):
            words = line.split()
            if len(words) > 3 and words[0] == "10.0.2.2" and interface in words:
                fact["neighbour"] = words[-1]
    held = parts.get("filter")
    if held is not None:
        fact["filter"] = any(line.strip() for line in held)
    part = parts.get("network part", [])
    outcomes = [line.split()[5] for line in part if re.match(r"\s*flow tcp ", line) and len(line.split()) > 5]
    if part:
        fact["tcp_unreachable"], fact["tcp_opened"] = outcomes.count("unreachable"), outcomes.count("opened")
        for line in part:
            hop = re.match(r"\s*mtu \d+ first-hop (\S+) (\S+)", line)
            if hop:
                fact["first_hop"] = f"{hop[1]} {hop[2]}"
    return fact


def cause(fact):
    """Why connections fail in the state observed, the first of the causes above."""
    if fact is None or fact["default"] is None or fact["kernel_v4_default"] is None:
        return "not-told"
    if not fact["kernel_v4_default"]:
        return "default-without-routes"
    if fact["kernel_default"] != fact["interface"]:
        return "kernel-default-differs"
    if fact["filter"]:
        return "ingress-filter"
    if fact["neighbour"] in ("FAILED", "INCOMPLETE"):
        return "gateway-silent"
    return "network-part"


def read_file(path):
    for name, opener in ((path, open), (path + ".gz", gzip.open)):
        if os.path.exists(name):
            with opener(name, "rt", errors="replace") as file:
                return file.read()
    return None


def observed(path):
    text = read_file(path)
    return facts(text) if text and "== connectivity" in text else None


def one_round(folder):
    """A round's kind, its probes by phase, and what was observed in it."""
    said = {"folder": os.path.basename(folder), "kind": None, "made": True, "probes": {}, "names": [], "notes": []}
    for line in (read_file(os.path.join(folder, "said.tsv")) or "").splitlines():
        words = line.split("\t")
        if words[0] == "kind":
            said["kind"] = words[1]
        elif words[0] == "tcp" and len(words) >= 4:
            said["probes"].setdefault(words[1], []).append((words[2] == "ok", int(words[3])))
        elif words[0] == "name" and len(words) >= 3:
            said["names"].append(words[2] == "ok")
        elif words[0] == "not-made":
            said["made"] = False
            said["notes"].append(words[1])
        elif words[0] == "note":
            said["notes"].append(words[1])
        elif words[0] == "end":
            said["ended"] = True
    for phase in ("before", "early", "during", "after"):
        said[phase] = observed(os.path.join(folder, phase + ".txt"))
    return said


def judge(said):
    """The round's outcome under strict mode, its cause where it failed, and whether the reading held in it."""
    if not said["made"]:
        return "not made", "-", None
    during = said["probes"].get("during", [])
    if not during or not said.get("ended") or said["kind"] not in KINDS:
        return "not whole", "-", None
    connected = during[-1][0]
    # Names are asked only where the network part runs: without it the lab's provider has a name nothing answers.
    resolved = said["names"][-1] if said["names"] else None
    dead = said["kind"].startswith("dead")
    if connected and resolved is not False:
        return "passed", "-", not dead
    if connected:
        return "failed", "names-only", False
    why = cause(said["during"])
    # The reading holds where the default network's IPv4 routes are missing, whether the round made them so or the
    # emulator did.
    return "failed", why, why == "default-without-routes"


def words(fact):
    if fact is None:
        return "not observed"
    return (
        f"default {fact['default']} {fact['transport']} on {fact['interface']}, IPv4 routes in the kernel: {fact['kernel_v4']}, "
        f"in Android's account a default: {'yes' if fact['android_v4_default'] else 'no'}; networks: {fact['networks']}"
        + (f"; the network part's first hop: {fact['first_hop']}" if fact["first_hop"] else "")
    )


def rounds(directory):
    """The summary of a run of rounds and its exit status."""
    folders = sorted(name for name in os.listdir(directory) if re.fullmatch(r"round-\d+-[a-z-]+", name))
    planned = re.search(r"^planned (\d+)$", read_file(os.path.join(directory, "run.txt")) or "", re.M)
    lines, broken, whole, counts = [], [], True, {}
    for name in folders:
        said = one_round(os.path.join(directory, name))
        outcome, why, held = judge(said)
        counts.setdefault((said["kind"], outcome, why), []).append(name)
        lines.append(f"{name}: {outcome}{'' if why == '-' else ', ' + why}{'; ' + '; '.join(said['notes']) if said['notes'] else ''}")
        if outcome == "not whole":
            whole = False
        if outcome == "failed" or said["kind"] in ("dead", "dead-off"):
            for phase in ("before", "during", "after"):
                lines.append(f"    {phase}: {words(said[phase])}")
            fails = [ms for ok, ms in said["probes"].get("during", []) if not ok]
            if fails:
                lines.append(f"    a connection failed after {min(fails)} to {max(fails)} ms")
            after = said["probes"].get("after", [])
            lines.append(f"    strict mode off: {'connections pass again' if after and after[-1][0] else 'connections still fail'}")
        if held is False:
            broken.append(name)
    asked = int(planned[1]) if planned else 0
    if not asked or len(folders) < asked:
        # Rounds the time did not reach are said; a run that did not reach every kind is not whole.
        lines.append(f"{len(folders)} of {asked} rounds were begun")
    if {said_kind for said_kind, outcome, _ in counts if outcome in ("passed", "failed")} != set(KINDS):
        whole = False
        lines.append("not every kind of round was run")
    lines.append("")
    for (kind, outcome, why), names in sorted(counts.items(), key=str):
        lines.append(f"{kind}: {outcome}{'' if why == '-' else ' (' + why + ')'}: {len(names)}")
    natural = [name for name in folders if judge(one_round(os.path.join(directory, name)))[:2] == ("failed", "default-without-routes") and "dead" not in name]
    if natural:
        lines.append(f"caught without being made: {', '.join(natural)}")
    elif whole:
        lines.append("no round failed that was not made to")
    lines.append("the reading held in every round" if not broken else f"the reading did not hold in: {', '.join(broken)}")
    status = 2 if not whole else 1 if broken else 0
    return "\n".join(lines) + "\n", status


def route_events(folder):
    """How the Wi-Fi's IPv4 routes went, from netd's log and the kernel's own notices (ip monitor)."""
    log = read_file(os.path.join(folder, "logcat.txt")) or ""
    added = [
        line for line in log.splitlines()
        if "networkAddRouteParcel(" in line and "wlan0" in line and re.search(r"destination: \d+\.\d+\.\d+\.\d+/", line)
    ]
    refused = [line for line in added if "Exception" in line]
    monitor = (read_file(os.path.join(folder, "monitor.txt")) or "").replace("\r", "").splitlines()
    gone = [
        line.strip() for line in monitor
        if "wlan0" in line and line.lstrip().startswith("Deleted") and re.search(r"Deleted (\d+:\s+wlan0\s+inet |default |\d+\.\d+)", line)
    ]
    if not added:
        return "netd's log has no IPv4 route for wlan0", gone
    if refused:
        return f"netd refused {len(refused)} of {len(added)} IPv4 routes for wlan0", refused
    return f"netd added {len(added)} IPv4 routes for wlan0", gone


def one_boot(folder):
    """A boot's state once settled: "dead" (Wi-Fi connected, no IPv4 default route in the kernel), "alive", "no-wifi", or "not-told"."""
    fact = observed(os.path.join(folder, "settled.txt"))
    if fact is None:
        return "not-told", None
    if fact["wifi"] is None:
        return "no-wifi", fact
    if fact["wifi_v4_default"] is None:
        return "not-told", fact
    return ("alive" if fact["wifi_v4_default"] else "dead"), fact


def boots(directory):
    """The summary of a run of boots and its exit status."""
    lines, states, broken = [], [], []
    names = sorted(name for name in os.listdir(directory) if re.fullmatch(r"boot-\d+", name))
    for name in names:
        folder = os.path.join(directory, name)
        state, fact = one_boot(folder)
        states.append(state)
        how, notices = route_events(folder)
        step = (read_file(os.path.join(folder, "step.txt")) or "").strip()
        lines.append(f"{name}: Wi-Fi {state}; {fact['networks'] if fact else 'not observed'}; {how}" + (f"; the check of strict Private DNS: {step}" if step else ""))
        if state == "dead":
            lines.extend(f"    {line}" for line in notices[:12])
        if state == "dead" and fact["wifi_validated"]:
            broken.append(f"{name}: Android validated a Wi-Fi without IPv4 routes")
        if (step == "passed" and state == "dead") or (step == "failed" and state == "alive"):
            broken.append(f"{name}: the check {step} with the Wi-Fi {state}")
    told = [state for state in states if state in ("dead", "alive")]
    lines.append("")
    lines.append(f"{len(names)} boots: Wi-Fi " + ", ".join(f"{state} in {states.count(state)}" for state in ("dead", "alive", "no-wifi", "not-told")))
    if told and "dead" not in told:
        lines.append("no boot had a dead Wi-Fi: this run shows nothing of how it comes to be")
    lines.append("the reading held in every boot" if not broken else "the reading did not hold: " + "; ".join(broken))
    return "\n".join(lines) + "\n", 2 if len(told) < 2 else 1 if broken else 0


# --- The self-test: an observation of each state, made up on the lines of the runs' own logs, and each expectation broken once.

def _agent(number, transports, capabilities, interface, routes):
    kind = {"CELLULAR": "MOBILE[LTE]"}.get(transports, transports)
    return (
        f"  NetworkAgentInfo{{network{{{number}}}  handle{{437197393933}}  ni{{{kind} CONNECTED extra: }} Score(Policies : EVER_EVALUATED ; "
        f"KeepConnected : 0)  lp{{{{InterfaceName: {interface} LinkAddresses: [ 10.0.2.16/24 ] DnsAddresses: [ /10.0.2.3 ] Domains: null MTU: 0 "
        f"Routes: [ {routes} ]}}}}  nc{{[ Transports: {transports} Capabilities: {capabilities} LinkUpBandwidth>=12000Kbps]}}}}"
    )


def _observation(default="wifi", routes=True, rule=None, get=True, neighbour="REACHABLE", held="", flows=("opened",), validated=("wifi", "mobile"), wifi=True):
    """An emulator with Wi-Fi (100, wlan0) and mobile data (101, eth0), in the state named; test_device.py's too."""
    interface = {"wifi": "wlan0", "mobile": "eth0"}[default]
    wlan = "0.0.0.0/0 -> 10.0.2.2 wlan0 mtu 0,10.0.2.0/24 -> 0.0.0.0 wlan0 mtu 0"
    base = "INTERNET&NOT_RESTRICTED&TRUSTED&NOT_VPN"
    lines = [
        "== time", "1797939734", "== ip rule",
        "0:\tfrom all lookup local",
        "16000:\tfrom all fwmark 0x10064/0x1ffff iif lo lookup wlan0 ",
        "26000:\tfrom all fwmark 0x0/0x10000 iif lo lookup wlan0_local ",
        f"31000:\tfrom all fwmark 0x0/0xffff iif lo lookup {rule or interface}",
        "32000:\tfrom all unreachable",
        "== ip -4 route show table all",
        "default via 10.0.2.2 dev eth0 table eth0 proto static",
        "10.0.2.0/24 dev eth0 table eth0 proto static scope link",
        "10.0.2.0/24 dev wlan0 proto kernel scope link src 10.0.2.16",
        "local 10.0.2.16 dev wlan0 table local proto kernel scope host src 10.0.2.16",
        "10.0.2.0/24 dev wlan0 table wlan0_local proto static scope link",
        "10.0.2.0/24 dev wlan0 table 1000000016 proto static scope link",
    ]
    if routes:
        lines += ["default via 10.0.2.2 dev wlan0 table wlan0 proto static", "10.0.2.0/24 dev wlan0 table wlan0 proto static scope link"]
    lines += [
        "== ip -6 route show table all", "default via fe80::2 dev wlan0 table wlan0 proto ra metric 1024 expires 1700sec",
        "== ip neigh", f"10.0.2.2 dev {interface} lladdr 52:55:0a:00:02:02 {neighbour}",
        "== route get", f"10.153.53.1 via 10.0.2.2 dev {interface} table {interface} src 10.0.2.16 mark 0x20064 uid 0" if get else "RTNETLINK answers: Network is unreachable",
        "== filter", held,
        "== connectivity", f"Active default network: {100 if default == 'wifi' else 101}",
        _agent(100, "WIFI", base + ("&VALIDATED" if "wifi" in validated else ""), "wlan0", wlan) if wifi else "",
        _agent(101, "CELLULAR", base + ("&VALIDATED" if "mobile" in validated else ""), "eth0", "0.0.0.0/0 -> 10.0.2.2 eth0 mtu 1500"),
        "== network part", f"    mtu 1500 first-hop {'1500' if routes else '-'} 1500",
    ]
    lines += [f"    flow tcp 10.1.10.1:337{n:02} 10.153.53.1:8790 2000 {flow} - - - - - -" for n, flow in enumerate(flows)]
    return "\n".join(lines) + "\n"


def _round(directory, number, kind, during=True, names=None, state=None, ended=True, extra=()):
    folder = os.path.join(directory, f"round-{number:02}-{kind}")
    os.makedirs(folder)
    said = [f"kind\t{kind}", "tcp\tbefore\tok\t40", f"tcp\tduring\t{'ok' if during else 'failed'}\t60"]
    said += [f"name\tduring\t{'ok' if name else 'failed'}" for name in (names or [])]
    said += list(extra) + ["tcp\tafter\tok\t50"] + (["end"] if ended else [])
    with open(os.path.join(folder, "said.tsv"), "w") as file:
        file.write("\n".join(said) + "\n")
    for phase in ("before", "during", "after"):
        with open(os.path.join(folder, phase + ".txt"), "w") as file:
            file.write((state or _observation()) if phase == "during" else _observation())


DEAD = dict(routes=False, get=False, flows=("unreachable",), validated=())


def _whole(directory, but=()):
    """A run in which every kind went as the reading says, but for the rounds `but` holds by number."""
    dead = _observation(**DEAD)
    plan = {
        1: dict(kind="as-is", names=[False, True]),
        2: dict(kind="dead", during=False, names=[False], state=dead),
        3: dict(kind="off"),
        4: dict(kind="dead-off", during=False, state=dead),
    }
    plan.update(but)
    with open(os.path.join(directory, "run.txt"), "w") as file:
        file.write(f"planned {len(plan)}\n")
    for number, of in plan.items():
        _round(directory, number, **of)


def self_test():
    # Each state's cause.
    assert cause(facts(_observation(**DEAD))) == "default-without-routes"
    assert cause(facts(_observation(rule="eth0"))) == "kernel-default-differs"
    assert cause(facts(_observation(held="10192 IIF_MATCH 48"))) == "ingress-filter"
    assert cause(facts(_observation(neighbour="FAILED"))) == "gateway-silent"
    assert cause(facts(_observation(flows=("unreachable",)))) == "network-part"
    assert cause(facts("== connectivity\nActive default network: none\n")) == "not-told"
    assert cause(None) == "not-told"
    fact = facts(_observation(**DEAD))
    assert (fact["default"], fact["interface"], fact["validated"]) == (100, "wlan0", False)
    # Android's account keeps the routes the kernel lost; the kernel's own IPv6 route stays; the main table's is not
    # Android's, and what is left in the second table for the link itself does not make the network one that has its routes.
    assert fact["android_v4_default"] and not fact["kernel_v4_default"] and fact["kernel_v6_default"] and fact["kernel_v4"] == "none"
    assert fact["route_get"] is False and facts(_observation())["route_get"] is True
    assert (fact["first_hop"], fact["tcp_unreachable"], fact["tcp_opened"]) == ("- 1500", 1, 0)
    assert (fact["wifi"], fact["wifi_v4_default"], fact["wifi_validated"]) == (100, False, False)
    assert facts(_observation(default="mobile", routes=False))["kernel_v4_default"], "mobile data's routes are its own"

    def judged(but=(), missing=()):
        with tempfile.TemporaryDirectory() as directory:
            _whole(directory, dict(but))
            for name in missing:
                os.remove(os.path.join(directory, name))
            return rounds(directory)

    said, status = judged()
    assert status == 0 and "the reading held in every round" in said and "no round failed that was not made to" in said, said
    # The emulator's own dead Wi-Fi, in a round nobody made so, is what the run is for.
    said, status = judged({1: dict(kind="as-is", during=False, names=[False], state=_observation(**DEAD))})
    assert status == 0 and "caught without being made: round-01-as-is" in said, said
    # A failure with its routes in place breaks the reading, whatever else it is.
    for state, named in ((dict(), "network-part"), (dict(neighbour="FAILED"), "gateway-silent"), (dict(rule="eth0"), "kernel-default-differs")):
        said, status = judged({1: dict(kind="as-is", during=False, names=[False], state=_observation(**state))})
        assert status == 1 and named in said and "did not hold in: round-01-as-is" in said, said
    # So do connections that pass over a Wi-Fi without routes, with the network part and without it, and names that alone fail.
    for number, kind in ((2, "dead"), (4, "dead-off")):
        said, status = judged({number: dict(kind=kind, state=_observation(**DEAD))})
        assert status == 1 and f"did not hold in: round-0{number}-{kind}" in said, said
    said, status = judged({1: dict(kind="as-is", names=[False])})
    assert status == 1 and "names-only" in said, said
    # A round that was cut short, a kind that never ran, or an observation missing where a round failed.
    assert judged({1: dict(kind="as-is", ended=False)})[1] == 2
    assert judged({3: dict(kind="as-is")})[1] == 2
    said, status = judged({4: dict(kind="dead-off", extra=["not-made\tthe Wi-Fi was validated"])})
    assert status == 2 and "the Wi-Fi was validated" in said, said
    said, status = judged(missing=("round-02-dead/during.txt",))
    assert status == 1 and "not-told" in said, said

    def booted(states, logs=None, steps=None):
        with tempfile.TemporaryDirectory() as directory:
            for number, state in enumerate(states, 1):
                folder = os.path.join(directory, f"boot-{number:02}")
                os.makedirs(folder)
                files = {"settled.txt": state, "logcat.txt": (logs or {}).get(number, ("", ""))[0], "monitor.txt": (logs or {}).get(number, ("", ""))[1]}
                if steps and number in steps:
                    files["step.txt"] = steps[number]
                for name, text in files.items():
                    with open(os.path.join(folder, name), "w") as file:
                        file.write(text)
            return boots(directory)

    alive, dead = _observation(), _observation(default="mobile", routes=False, validated=("mobile",))
    added = "I netd    : networkAddRouteParcel(100, RouteInfoParcel{destination: 10.0.2.0/24, ifName: wlan0, nextHop: , mtu: 0})"
    said, status = booted([alive, dead], {2: (added + " <0.14ms>\n", "[2026-12-22T11:35:02.1] Deleted 5: eth0 inet 10.0.2.15/24\nDeleted 16: wlan0    inet 10.0.2.16/24 scope global wlan0\n")}, {1: "passed", 2: "failed"})
    assert status == 0 and "dead in 1, alive in 1" in said and "netd added 1 IPv4 routes" in said and "Deleted 16: wlan0" in said and "eth0 inet" not in said, said
    said, status = booted([alive, dead], {2: (added + ' -> ServiceSpecificException(100, "Network is down") <0.02ms>\n', "")})
    assert status == 0 and "netd refused 1 of 1" in said, said
    said, status = booted([alive, alive])
    assert status == 0 and "shows nothing of how it comes to be" in said, said
    for state, step in ((dead, "passed"), (alive, "failed")):
        said, status = booted([alive, state], steps={2: step})
        assert status == 1 and f"boot-02: the check {step}" in said, said
    assert booted([alive, _observation(default="mobile", routes=False)])[1] == 1, "a validated Wi-Fi without routes breaks the reading"
    assert booted([alive])[1] == 2 and booted(["", ""])[1] == 2
    print("lab/strict-dns/read.py: every cause told apart, and each expectation broken once")


def main(arguments):
    if arguments == ["--self-test"]:
        self_test()
        return 0
    if len(arguments) != 2 or arguments[0] not in ("facts", "rounds", "boots"):
        print(__doc__, file=sys.stderr)
        return 2
    if arguments[0] == "facts":
        with open(arguments[1], errors="replace") as file:
            for name, value in facts(file.read()).items():
                print(name, "-" if value is None else str(value).lower() if isinstance(value, bool) else value)
        return 0
    said, status = {"rounds": rounds, "boots": boots}[arguments[0]](arguments[1])
    with open(os.path.join(arguments[1], "summary.txt"), "w") as file:
        file.write(said)
    print(said, end="")
    return status


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
