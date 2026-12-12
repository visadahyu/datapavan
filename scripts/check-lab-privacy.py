#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Fails if a published gaps run could tell where the computer that ran it is (ADR 0048).

    scripts/check-lab-privacy.py [docs/platform-gaps]
    scripts/check-lab-privacy.py --self-test

An emulator reaches the Internet through its computer's network, and the image's own components talk to
servers near it: their addresses and names would name the network's provider and region. So in the runs'
files and the results' measured values:
- every flow (runs/*/flows-*.txt, and the shared cache's states in runs/*/cache-*.txt, and the same in each
  boot's directory of a run of several boots) goes to the lab's own addresses or is the placeholder "other:<port>", with
  names only under .example or another name reserved for testing (lab/redact-flows.awk): its DNS name, the
  tenth field since W5's first part, and its name, the rest of the line, each one name with no space (a flow
  written before has its name tenth and nothing after); one-vpn's lookups (M2: runs/*/one-vpn-*.txt, its
  "lookup-flow" lines' flows, and each "lookup" line's name, which must be reserved);
- no IPv4 address lies outside 10/8, 127/8 and the documentation ranges, and no IPv6 address is global.
The images' identity (image.txt, and each run's rows.csv) holds versions, not addresses, and is left out of
the address scan.
"""
import csv
import ipaddress
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
# The lab's own addresses, as lab/redact-flows.awk keeps them (the reference observer's, 10.222.0.0/24 and
# fd00:2:fd00:2:fd00:2:fd00::/112, since M1).
OURS = re.compile(r"^(10\.0\.2\.\d+|10\.1\.10\.\d+|10\.215\.173\.\d+|10\.222\.0\.\d+|127\.\d+\.\d+\.\d+|\[::1\]"
                  r"|\[fd00:1:fd00:1:fd00:1:fd00:[0-9a-f]+\]|\[fd00:2:fd00:2:fd00:2:fd00:[0-9a-f]+\])$")
RESERVED = re.compile(r"^(-|[^ ]*(^|\.)(example|test|invalid|localhost)|[^ ]*(^|\.)example\.(com|net|org))$")
# A dotted quad after "/" is a version (a User-Agent's "Chrome/145.0.0.0"), not an address.
IPV4 = re.compile(r"(?<![\w./])(\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3})(?![\w.])")
IPV6 = re.compile(r"(?<![\w:])([0-9a-fA-F]{1,4}(?::[0-9a-fA-F]{0,4}){2,7})(?![\w:])")
ALLOWED4 = [ipaddress.ip_network(n) for n in ("10.0.0.0/8", "127.0.0.0/8", "192.0.2.0/24", "198.51.100.0/24", "203.0.113.0/24")]


def shown(path):
    """`path` as a problem names it: from the repository, or in full outside it, as in the self-test."""
    return path.relative_to(ROOT) if path.is_relative_to(ROOT) else path


def host(address):
    return address[:address.index("]") + 1] if address.startswith("[") else address.rsplit(":", 1)[0]


def addresses(text):
    found = []
    for match in IPV4.finditer(text):
        try:
            address = ipaddress.ip_address(match.group(1))
        except ValueError:
            continue
        if not any(address in network for network in ALLOWED4):
            found.append(str(address))
    for match in IPV6.finditer(text):
        try:
            address = ipaddress.ip_address(match.group(1).split("%")[0])
        except ValueError:
            continue
        if address in ipaddress.ip_network("2000::/3"):
            found.append(str(address))
    return found


def flow_lines(base):
    """Every flow a run published, with where it is: the lines of runs/*/flows-*.txt, and the flows of the shared
    cache's states in runs/*/cache-*.txt ("<label> <n> flow <the flow>", M1); in a run of several boots, those of
    each boot (runs/*/boot-*/)."""
    for path in sorted(base.glob("runs/**/flows-*.txt")):
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            yield path, number, line
    for path in sorted(base.glob("runs/**/cache-*.txt")):
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            words = line.split(" ", 3)
            if len(words) == 4 and words[2] == "flow":
                yield path, number, words[3]
    # one-vpn (M2): "<label> lookup-flow pkg=<package> <the flow>".
    for path in sorted(base.glob("runs/**/one-vpn-*.txt")):
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            words = line.split(" ", 3)
            if len(words) == 4 and words[1] == "lookup-flow":
                yield path, number, words[3]


def lookup_names(base):
    """one-vpn's lookups (M2): each "<label> lookup trial=<n> name=<name> reached=..." line's name."""
    for path in sorted(base.glob("runs/**/one-vpn-*.txt")):
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            words = line.split(" ")
            if len(words) > 2 and words[1] == "lookup":
                names = [w[5:] for w in words[2:] if w.startswith("name=")]
                yield path, number, names[0] if names else ""


def main(base):
    problems = []
    for path, number, line in flow_lines(base):
        fields = line.split(" ")
        if len(fields) < 4:
            continue
        dns_name = fields[9] if len(fields) > 9 else "-"
        name = " ".join(fields[10:]) or "-"
        destination_ours = OURS.match(host(fields[2])) or re.fullmatch(r"other:(\d+|-)", fields[2])
        names_reserved = RESERVED.match(dns_name) and RESERVED.match(name)
        if not destination_ours or not (fields[1] == "-" or OURS.match(host(fields[1]))) or not names_reserved:
            problems.append(f"{shown(path)}:{number}: a flow that is not the lab's: {line}")
    for path, number, name in lookup_names(base):
        if not name or name == "-" or not RESERVED.match(name):
            problems.append(f"{shown(path)}:{number}: a lookup of a name not reserved for testing: {name or '(none)'}")
    for path in sorted(base.glob("runs/**/*")):
        # image.txt and rows.csv hold the emulator's version, dotted like an address; rows.csv's measured
        # values are checked in results.csv below.
        if not path.is_file() or path.name in ("image.txt", "rows.csv") or path.suffix == ".png":
            continue
        for found in addresses(path.read_text(encoding="utf-8", errors="replace")):
            problems.append(f"{shown(path)}: holds the address {found}")
    results = base / "results.csv"
    if results.exists():
        for row in csv.DictReader(results.open(encoding="utf-8")):
            for found in addresses(row["measured"]):
                problems.append(f"{shown(results)}: a row of {row['behaviour']} holds the address {found}")
    for problem in problems:
        print(problem, file=sys.stderr)
    return 1 if problems else 0


def self_test():
    """The redaction and this check read the dump's flows as the network part writes them since W5's first part, with a
    DNS name before the name: a flow to the lab whose name is reserved and whose DNS name is not leaked through both
    while they read the two as one name (review 1 of W5's first part, names, finding 3)."""
    import subprocess
    import tempfile
    leaking = "tcp 10.1.10.1:40000 10.0.2.2:443 2000 opened tls - - - realsite.com probe.gaps.example"
    kept = "udp 10.1.10.1:40001 10.0.2.2:53 2000 opened dns - plain - - probe.gaps.example"
    written_before = "tcp 10.1.10.1:40002 10.0.2.2:443 2000 opened tls - - - probe.gaps.example"
    elsewhere = "tcp 10.1.10.1:40003 93.184.216.34:443 2000 opened tls - - - - www.example.com"
    failures = []
    redacted = subprocess.run(
        ["awk", "-f", str(ROOT / "lab" / "redact-flows.awk")],
        input="\n".join([leaking, kept, elsewhere]) + "\n", capture_output=True, text=True, check=True,
    ).stdout.splitlines()
    expected = [
        "tcp 10.1.10.1:40000 10.0.2.2:443 2000 opened tls - - - - probe.gaps.example",
        kept,
        "tcp - other:443 2000 - - - - - - -",
    ]
    if redacted != expected:
        failures.append(f"the redaction gave {redacted}")
    with tempfile.TemporaryDirectory() as base:
        runs = pathlib.Path(base) / "runs" / "run"
        runs.mkdir(parents=True)
        (runs / "flows-leaking.txt").write_text(leaking + "\n", encoding="utf-8")
        if main_quiet(pathlib.Path(base)) == 0:
            failures.append("a flow with a DNS name of the network passed the check")
        (runs / "flows-leaking.txt").write_text("\n".join(redacted + [written_before]) + "\n", encoding="utf-8")
        if main_quiet(pathlib.Path(base)) != 0:
            failures.append("the redacted flows, and one written before W5, failed the check")
        # The shared cache's states (M1) hold flows too: one with a name of the network fails.
        (runs / "cache-answer.txt").write_text("probe 3 flow " + leaking + "\n", encoding="utf-8")
        if main_quiet(pathlib.Path(base)) == 0:
            failures.append("a flow of the shared cache's states with a DNS name of the network passed the check")
        (runs / "cache-answer.txt").write_text("probe 3 flow " + kept + "\nprobe 3 counters owner_unknown=0\n", encoding="utf-8")
        if main_quiet(pathlib.Path(base)) != 0:
            failures.append("the shared cache's redacted states failed the check")
        # The reference observer's flows (M1), in a boot's directory of a run of several boots: its own addresses are
        # the lab's, and a query name of the network is redacted like any other.
        observed = "udp 10.222.0.1:40004 10.222.0.53:53 2000 seen first=1764400000000 ask_us=210 packets=1 - t1-ab.gaps.example -"
        named = "udp 10.222.0.1:40005 10.222.0.53:53 2000 seen first=1764400000001 ask_us=190 packets=1 - realsite.com -"
        observer = subprocess.run(
            ["awk", "-f", str(ROOT / "lab" / "redact-flows.awk")],
            input=observed + "\n" + named + "\n", capture_output=True, text=True, check=True,
        ).stdout.splitlines()
        if observer != [observed, named.replace("realsite.com", "-")]:
            failures.append(f"the redaction of the reference observer's flows gave {observer}")
        boot = runs / "boot-2"
        boot.mkdir()
        (boot / "flows-udp-closed.txt").write_text("\n".join(observer) + "\n", encoding="utf-8")
        if main_quiet(pathlib.Path(base)) != 0:
            failures.append("the reference observer's redacted flows in a boot failed the check")
        (boot / "flows-udp-closed.txt").write_text(named + "\n", encoding="utf-8")
        if main_quiet(pathlib.Path(base)) == 0:
            failures.append("a boot's flow with a name of the network passed the check")
        (boot / "flows-udp-closed.txt").write_text("\n".join(observer[:1]) + "\n", encoding="utf-8")
        # one-vpn (M2): what its file holds passes (the lab's packages, labels and addresses, the emulator's own network,
        # Settings' and SystemUI's texts); a lookup's flow or name of the network, or an address of it, fails.
        one = boot / "one-vpn-slot.txt"
        b_flow = "udp 10.222.0.2:40006 10.222.0.54:53 2000 seen first=1764400000002 ask_us=150 packets=1 - c1-ab12cd34.cache.gaps.example -"
        lines = [
            "boot setup install pkg=org.visadahyu.lab.gapsobserver uid=10300",
            "bstart-s1-a-up dumpsys-vpn netid=101 state=CONNECTED owner=10300 extra=VPN:org.visadahyu.lab.gapsobserver",
            "bstart-s1-a-up settings always_on_vpn_app=null always_on_vpn_lockdown=null",
            "bstart-s1-a-up observer-state pkg=org.visadahyu.lab.gapsobserver running=true fd_open=true",
            "bstart-s1-a-up log-probe vpn-owner bstart-s1-a-up.probe active id=100 vpn=false owner_uid=-1 admin_uids=[]",
            "bstart-s1-a-up log-probe vpn-owner bstart-s1-a-up.probe active id=100 link iface=eth0 addresses=10.0.2.15/24,fec0::5054:ff:fe12:3456/64"
            " dns=10.0.2.3 mtu=1500 proxy=none routes=default>eth0,10.0.2.0/24>eth0",
            "bstart-s1-a-up log-observer vpn pkg=org.visadahyu.lab.gapsobserver.peer establish=ok fd_open=true session=org.visadahyu.lab.gapsobserver.peer"
            " tun4=10.222.0.2 dns4=10.222.0.54 mtu=1400 time=1764400000003",
            "bstart-s1-a-up lookup trial=1 name=c1-ab12cd34.cache.gaps.example reached=org.visadahyu.lab.gapsobserver.peer",
            "bstart-s1-a-up lookup-flow pkg=org.visadahyu.lab.gapsobserver.peer " + b_flow,
            "bstart-s1-a-up shade-text VPN is activated by Gaps observer B (lab)",
            "bstart-s1-a-up statusbar slot=vpn visible",
            "bstart-s5-a-always-on setup dialog app=org.visadahyu.lab.gapsobserver switch=always-on title=Replace_existing_VPN? message=- tapped=button1",
        ]
        one.write_text("\n".join(lines) + "\n", encoding="utf-8")
        if main_quiet(pathlib.Path(base)) != 0:
            failures.append("a one-vpn file of the lab's own content failed the check")
        one.write_text("\n".join(lines + ["bstart-s2-b-prepare lookup-flow pkg=org.visadahyu.lab.gapsobserver " + named]) + "\n", encoding="utf-8")
        if main_quiet(pathlib.Path(base)) == 0:
            failures.append("a one-vpn lookup's flow with a name of the network passed the check")
        one.write_text("\n".join(lines + ["bstart-s2-b-prepare lookup trial=2 name=realsite.com reached=none"]) + "\n", encoding="utf-8")
        if main_quiet(pathlib.Path(base)) == 0:
            failures.append("a one-vpn lookup of a name of the network passed the check")
        one.write_text("\n".join(lines + ["bstart-s2-b-prepare log-probe vpn-owner bstart-s2-b-prepare.probe active id=100 link iface=eth0"
                                        " addresses=2a01:4f8:1:2::5/64 dns=10.0.2.3"]) + "\n", encoding="utf-8")
        if main_quiet(pathlib.Path(base)) == 0:
            failures.append("a one-vpn file with a global address passed the check")
    for failure in failures:
        print(failure, file=sys.stderr)
    print("lab privacy: the redaction and the check read the DNS name apart" if not failures else "self-test failed")
    return 1 if failures else 0


def main_quiet(base):
    """main(base), its problems not printed, whose paths it reports relative to the repository."""
    import contextlib
    import io
    with contextlib.redirect_stderr(io.StringIO()):
        return main(base)


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        sys.exit(self_test())
    sys.exit(main(pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "docs" / "platform-gaps"))
