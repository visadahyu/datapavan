#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Fails if a published gaps run could tell where the computer that ran it is (ADR 0048).

    scripts/check-lab-privacy.py [docs/platform-gaps]
    scripts/check-lab-privacy.py --phone RUN_OR_SESSION     (a phone's run alone; it names files and rules, never a text)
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

A run made on the lab's own phone (M6: its run.txt names a "device") is held to stricter rules, since a phone is in somebody's
home and pocket (ADR 0048's amendment of 2026-12-21; phone_problems below): only the files, and in them only the kinds of
line, that lab/run-phone.sh writes; only the lab's exact addresses, no other of 10/8, no link-local and no unique local one;
no package but the lab's three and the resolver module's; no app's UID but the lab's; no time of day, no date but the run's own in
UTC, no millisecond but of the lab's own flows; and nothing shaped like a serial, an IMEI, a number, a MAC address or a time
zone. A problem there is told by its file, line and rule alone. A run whose run.txt says "attended yes"
(lab/run-phone-attended.sh, ADR 0048's amendment of 2026-12-22) may hold the lab's fixture, and the lines that script
writes, besides: each count there is of the lab's own, and no other run may hold them.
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


# --- the lab's own phone (M6) ---
PHONE_ADDRESSES = {"10.0.2.2", "10.222.0.1", "10.222.0.53", "127.0.0.1", "::1", "fd00:2:fd00:2:fd00:2:fd00:1"}
LAB_PACKAGES = {"org.visadahyu.lab.gapsprobe", "org.visadahyu.lab.gapsprobe.peer", "org.visadahyu.lab.gapsobserver"}
PHONE_PACKAGES = LAB_PACKAGES | {"com.android.resolv", "com.google.android.resolv"}
# An address of a phone is one wherever it stands in a word: after a slash, a letter or an underscore, which the probe puts in the
# place of every space ("from_/192.168.1.5_(port_53)"). So four numbers or more joined by dots are read whole, whatever is around
# them; and so is every run of hexadecimal digits and colons that has two colons or more. The emulators' patterns above leave
# such words out, for their versions' sake.
PHONE_IPV4 = re.compile(r"\d+(?:\.\d+){3,}")
PHONE_COLONS = re.compile(r"[0-9a-fA-F:]*:[0-9a-fA-F]*:[0-9a-fA-F:]*")
DOTTED = re.compile(r"(?<![\w.])([a-z][a-z0-9_]*(?:\.[a-zA-Z_][a-zA-Z0-9_]*)+)(?![\w-])")
UTC_DATE = r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z"
FINGERPRINT = r"[\w.-]+/[\w.-]+/[\w.-]+:\d+/[\w.-]+/[\w.-]+:(?:user|userdebug)/(?:release|dev)-keys"
PHONE_SHAPES = [
    ("a MAC address", re.compile(r"(?<![0-9a-fA-F:])[0-9a-fA-F]{2}(?::[0-9a-fA-F]{2}){5}(?![0-9a-fA-F:])")),
    ("a time of day", re.compile(r"(?<![\d.:])\d{1,2}:\d{2}(?::\d{2})?(?:\.\d+)?(?![\w:])")),
    ("a time zone", re.compile(r"\b(?:Africa|America|Antarctica|Arctic|Asia|Atlantic|Australia|Europe|Indian|Pacific)/[A-Z]|\b(?:GMT|UTC)[+-]\d")),
    ("a long number (an IMEI, an IMSI, a SIM's)", re.compile(r"\d{14,}")),
    ("a phone number", re.compile(r"\+\d{7,}")),
    ("a serial's shape", re.compile(r"(?<![A-Za-z0-9])(?=[A-Z0-9]*[A-Z])(?=[A-Z0-9]*\d)[A-Z0-9]{8,20}(?![A-Za-z0-9])")),
    ("a serial's or an identifier's shape", re.compile(r"(?<!\w)(?=[0-9a-f]*[a-f])(?=[0-9a-f]*\d)(?:[0-9a-f]{8}|[0-9a-f]{16})(?!\w)")),
    ("an e-mail address", re.compile(r"[\w.+-]+@[\w-]+\.[a-z]{2,}")),
]
MILLISECONDS = re.compile(r"(?<!\d)1[6-9]\d{11}(?!\d)")

# The lines lab/run-phone.sh writes, whole, by file: a line of any other kind is a problem, whatever it holds.
WORD = r"[A-Za-z0-9_.,/-]+"
PHONE_LINES = {
    "run.txt": [
        r"behaviour (?:proc-net|vpn-seen|loopback|short-lived|carried-by-system)", r"android \d+", r"api \d+", "date " + UTC_DATE,
        r"probe_commit [0-9a-f]{12}(?:-dirty)?", r"tools_sha256 [0-9a-f]{64}", r"purpose (?:m6|smoke)", r"trials \d+", r"device [A-Za-z0-9_-]+",
        r"test_emulator yes", r"sessions \d+", r"observers (?:none|reference)(?:,(?:none|reference))*", r"parts resolver", r"session \d+/\d+",
        r"observer reference", r"observer_routes (?:lab|all)", r"observer_apps (?:lab|lab,peer)", r"observer_apk_sha256 [0-9a-f]{64}",
        r"lab_apk_sha256 gaps-[a-z-]+\.apk [0-9a-f]{64}", r"capture none", r"started \d{10}", r"finished \d{10}", r"ended yes", r"restored yes",
        r"phone_(?:before|after) load1=(?:[\d.]+|unread) battery=(?:\d+|unread) temperature_c=(?:[\d.-]+|unread) screen=(?:on|off|unread) thermal=(?:\d|unread)",
        r"run runs/[A-Za-z0-9_-]+(?:/session-\d+)?",
    ],
    "image.txt": [
        r"maker [A-Za-z0-9 ._-]{1,30}", r"maker_version (?:One UI \d+(?:\.\d+){1,2}|none|unread)", "fingerprint " + FINGERPRINT, r"security_patch (?:\d{4}-\d{2}-\d{2}|unread)",
        r"play_update (?:\d{4}-\d{2}|none|unread)", r"resolver (?:com\.(?:google\.)?android\.resolv@\d+|none|unread)",
    ],
    "uids.txt": [r"package:org\.visadahyu\.lab\.(?:gapsprobe|gapsprobe\.peer|gapsobserver) uid:\d{5,7}"],
    "observed.txt": [
        r"private-dns mode=(?:unset|off|opportunistic|hostname) default=(?:unset|off|opportunistic|hostname) effective=(?:off|opportunistic|hostname)",
        r"observer step=[a-z-]+ at=(?:before|after) running=(?:true|false|no-dump) since=\d{1,10} same=(?:yes|no) starts=\d+ routes=(?:lab|all) apps=(?:lab|peer) "
        r"lifetime_s=\d+ overflow=\d+",
    ],
    "probe.log": [
        r"(?:proc-net|vpn-seen|loopback|short-lived|carried-by-system) [a-z0-9-]+ (?:done|ready|" + WORD + r"(?:[ =:][^\n]*)?)",
    ],
    "rows.csv": [r".*"],
}

# The lines that lab/run-phone-attended.sh's sessions hold besides.
FIXTURE_PACKAGE = "org.visadahyu.lab.gapsfixture"
_YES = "(?:yes|no)"
_GIVEN = "(?:true|false|unread)"
ATTENDED_LINES = {
    "run.txt": [r"behaviour (?:appops-closed|indicators)", r"attended yes", r"parts no-internet"],
    "uids.txt": [r"package:org\.visadahyu\.lab\.gapsfixture uid:\d{5,7}"],
    "observed.txt": [
        rf"grant step=history-[a-z-]+ given={_GIVEN} after={_GIVEN}", r"appops-state (?:fixture|probe) [A-Z_]+ (?:yes|no|unread)",
        r"seeded contact=one picture=one", r"reading kind=unread",
        rf"reading kind=toast n=\d+ from=\d+ to=\d+ read={_YES} control=\d fixture=\d system=[01-] other=[01-]",
        rf"reading kind=bar n=\d+ from=\d+ to=\d+ read={_YES} lab=\d mic=[01] fixture=\d",
        rf"reading kind=notifications n=\d+ from=\d+ to=\d+ read={_YES} probe=\d fixture=\d named=[01]",
        rf"person icon={_YES} message={_YES} notification={_YES}",
    ],
    "probe.log": [
        r"appops-closed watch (?:ready|done|callback op=android:(?:record_audio|camera) who=(?:own|fixture) active=(?:true|false)|end own=\d+ fixture=\d+ other=\d+)",
        r"appops-closed self-mic (?:recorded bytes=\d+|done)", r"appops-closed self-instrument (?:as=history-[a-z-]+ answer=[a-z-]+(?: error=\w+)?|done)",
        r"appops-closed history-[a-z-]+ (?:done|instrumented uid=\d{5,7}|scope=(?:fixture|own|own-later) answer=[a-z]+(?: stage=[a-z]+)?(?: error=\w+)?"
        r"(?: uids=(?:0|1|more) sought=(?:present|absent))?)",
        r"indicators control-(?:before|after|end) (?:toast=shown|notification=cancelled|done)",
        r"fixture (?:waiting confirm|confirmed t=\d+|done)", r"fixture read kind=(?:contacts|media) answer=read count=(?:0|1|more) t=\d+",
        r"fixture read kind=[a-z]+ answer=refused error=\w+ t=\d+", r"fixture read kind=mic open=yes t=\d+",
        r"fixture read kind=mic answer=read bytes=\d+ from=\d+ to=\d+", r"fixture socket v4 answer=(?:refused|opened|unknown) errno=\w+(?: error=\w+)?",
    ],
}


def is_attended(directory):
    """Whether a phone's run or session is one that a person confirmed: its run.txt says so."""
    text = directory / "run.txt"
    return text.is_file() and "attended yes" in text.read_text(encoding="utf-8", errors="replace").splitlines()


def phone_text(text, allowed_packages=PHONE_PACKAGES):
    """The rules a phone's text breaks, by their names and nothing of what it holds: an address that is not one of the lab's exact ones, a
    package that is not the lab's, a time, or the shape of something that names a phone, a person or a place."""
    text = re.sub(UTC_DATE, "DATE", text)
    # A run's name, "20261222T100000Z-loopback-...", is its UTC date.
    text = re.sub(r"(?<!\w)\d{8}T\d{6}Z(?=-)", "DATE", text)
    # The probe writes a space as an underscore: a word beside one stands alone.
    text = text.replace("_", " ")
    problems = []
    for match in PHONE_IPV4.finditer(text):
        if match.group(0) not in PHONE_ADDRESSES:
            problems.append("an IPv4 address that is not the lab's")
    for match in PHONE_COLONS.finditer(text):
        # One colon at an end is the sentence's ("over ::1: yes"), two are the address's.
        run = re.sub(r"(?<!:):$", "", re.sub(r"^:(?!:)", "", match.group(0)))
        if run.count(":") >= 2 and run not in PHONE_ADDRESSES:
            problems.append("an IPv6 address that is not the lab's")
    for match in DOTTED.finditer(text):
        name = match.group(1)
        if name not in allowed_packages and not name.endswith(".gaps.example"):
            problems.append("a package or a host's name that is not the lab's")
    for what, shape in PHONE_SHAPES:
        if shape.search(text):
            problems.append(what)
    return problems


def is_phone(directory):
    """Whether a run's directory, or a session's, is of a run on a phone: its run.txt names a device."""
    text = directory / "run.txt"
    return text.is_file() and any(line.startswith("device ") for line in text.read_text(encoding="utf-8", errors="replace").splitlines())


def phone_flow(line, uids):
    """The rules a flow of a phone's window breaks: the lab's exact addresses, its names, its apps' UIDs, its times."""
    if re.fullmatch(r"others \d+", line):
        return []
    f = line.split(" ")
    if len(f) != 11 or f[0] not in ("tcp", "udp") or f[4] != "seen" or f[8] != "-" or f[10] != "-" \
            or not re.fullmatch(r"ask_us=\d+", f[6]) or not re.fullmatch(r"packets=\d+", f[7]):
        return ["not a flow as lab/redact-phone.awk writes one"]
    problems = []
    for address in f[1:3]:
        if host(address).strip("[]") not in PHONE_ADDRESSES or not re.search(r":\d+$", address):
            problems.append("a flow to or from an address that is not the lab's")
    if not (f[3] in uids or f[3] in ("-", "error", "app") or re.fullmatch(r"\d{1,4}", f[3])):
        problems.append("the UID of an app that is not the lab's")
    if not re.fullmatch(r"first=\d+", f[5]) and f[5] != "first=-":
        problems.append("not a flow's time")
    if f[5] != "first=-" and not (f[3] in uids or f[3] == "-"):
        problems.append("the time of a flow that is not the lab's")
    if f[9] != "-" and not re.fullmatch(r"[a-z0-9-]+(?:\.[a-z0-9-]+)*\.gaps\.example", f[9]):
        problems.append("a name that is not the lab's")
    return problems


def phone_problems(directory):
    """The problems of one phone's run, or of one session of it, each "<file>:<line>: <rule>"; never the text itself."""
    problems = []
    attended = is_attended(directory)
    packages = PHONE_PACKAGES | ({FIXTURE_PACKAGE} if attended else set())
    for path in sorted(directory.rglob("*")):
        if path.is_symlink() or not (path.is_dir() or path.is_file()):
            problems.append(f"{shown(path)}: neither a file nor a directory")
            continue
        if path.is_dir():
            if not re.fullmatch(r"session-\d+", path.name):
                problems.append(f"{shown(path)}: a directory that a phone's run has not")
            continue
        flows = re.fullmatch(r"flows-[a-z-]+\.txt", path.name) is not None
        if not flows and path.name not in PHONE_LINES:
            problems.append(f"{shown(path)}: a file that a phone's run has not")
            continue
        uids = set()
        listed = path.parent / "uids.txt"
        if listed.is_file():
            uids = set(re.findall(r"^package:org\.visadahyu\.lab\.\S+ uid:(\d+)$", listed.read_text(encoding="utf-8", errors="replace"), re.M))
        for number, line in enumerate(path.read_text(encoding="utf-8", errors="replace").splitlines(), 1):
            if not line:
                continue
            found = []
            if flows:
                found = phone_flow(line, uids)
            elif path.name == "rows.csv":
                # What the row took from the phone; the other columns are the tools' own words and the repository's sources.
                found = phone_row(next(csv.reader([line])))
            else:
                if not any(re.fullmatch(kind, line) for kind in PHONE_LINES[path.name] + (ATTENDED_LINES.get(path.name, []) if attended else [])):
                    found.append("a line that a phone's run has not")
                if path.name == "probe.log" and any(uid not in uids for uid in re.findall(r"\buid=(\d+)", line)):
                    found.append("the UID of an app that is not the lab's")
                # The build's fingerprint holds the maker's build name, shaped like a serial: its own form is checked above.
                scanned = re.sub("^fingerprint " + FINGERPRINT + "$", "fingerprint", line)
                scanned = re.sub(r"^(probe_commit|tools_sha256|observer_apk_sha256|lab_apk_sha256 gaps-[a-z-]+\.apk) [0-9a-f]+(-dirty)?$", r"", scanned)
                scanned = re.sub(r"^(device) .*$", r"\1", scanned)
                found += phone_text(scanned, packages)
                if MILLISECONDS.search(line):
                    found.append("a time to the millisecond")
            problems += [f"{shown(path)}:{number}: {rule}" for rule in dict.fromkeys(found)]
    return problems


# The columns of a phone's row that hold what was read of the phone; the tools' columns after M6 (lab/gaps-tools, GapsCsv).
PHONE_COLUMNS = {"measured": 14, "boots": 27, "maker": 32, "maker_version": 33}


def phone_row(fields):
    """The rules a phone's row breaks: 34 columns, its device named, and what it read of the phone within phone_text."""
    if len(fields) != 34 or not re.fullmatch(r"[A-Za-z0-9_-]+", fields[31]) or not re.fullmatch(FINGERPRINT + "|-", fields[8]):
        return ["not a phone's row"]
    found = []
    for index in PHONE_COLUMNS.values():
        found += phone_text(fields[index])
    return found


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
    # A phone's runs by their own rules, and every published row of a phone (a run's rows.csv is read with its run).
    phones = [run for run in sorted(base.glob("runs/*")) if run.is_dir() and is_phone(run)]
    for run in phones:
        problems += phone_problems(run)
    # A session, or a boot, that names a device in a run that names none is no way round them.
    for text in sorted(base.glob("runs/*/*/run.txt")):
        if is_phone(text.parent) and text.parent.parent not in phones:
            problems.append(f"{shown(text)}: names a device, and its run names none")
    of_phones = tuple(str(run) + "/" for run in phones)
    for path, number, line in flow_lines(base):
        if str(path).startswith(of_phones):
            continue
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
        if str(path).startswith(of_phones):
            continue
        if not path.is_file() or path.name in ("image.txt", "rows.csv") or path.suffix == ".png":
            continue
        for found in addresses(path.read_text(encoding="utf-8", errors="replace")):
            problems.append(f"{shown(path)}: holds the address {found}")
    results = base / "results.csv"
    if results.exists():
        for row in csv.DictReader(results.open(encoding="utf-8")):
            if row.get("device", "emulator") != "emulator":
                for rule in dict.fromkeys(phone_row(list(row.values()))):
                    problems.append(f"{shown(results)}: a phone's row of {row['behaviour']}: {rule}")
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
    failures += phone_self_test()
    for failure in failures:
        print(failure, file=sys.stderr)
    print("lab privacy: the redaction and the check read the DNS name apart, and a phone's runs hold the lab's own alone" if not failures else "self-test failed")
    return 1 if failures else 0


PHONE_SESSION = {
    "run.txt": "behaviour short-lived\nandroid 11\napi 30\ndate 2026-12-22T10:00:00Z\nprobe_commit 0123456789ab\ntools_sha256 " + "0f" * 32
               + "\npurpose m6\ntrials 20\ndevice SM-A405FN\nsession 1/5\nobserver reference\nobserver_routes lab\nobserver_apps lab\nobserver_apk_sha256 "
               + "0f" * 32 + "\nlab_apk_sha256 gaps-probe.apk " + "0f" * 32 + "\ncapture none\nstarted 1797900000\n"
               "phone_before load1=20.31 battery=84 temperature_c=28.4 screen=on thermal=0\n"
               "run runs/20261222T100000Z-short-lived-api30-SM-A405FN/session-1\nended yes\nrestored yes\nfinished 1797900120\n",
    "image.txt": "maker samsung\nmaker_version One UI 3.1\nfingerprint samsung/labxx/lab:11/RP1A.200720.012/L405FNXXU4CWC1:user/release-keys\n"
                 "security_patch 2023-03-01\nplay_update 2023-01\nresolver com.google.android.resolv@300900700\n",
    "uids.txt": "package:org.visadahyu.lab.gapsobserver uid:10312\npackage:org.visadahyu.lab.gapsprobe uid:10310\n",
    "observed.txt": "private-dns mode=unset default=unset effective=opportunistic\n"
                    "observer step=udp-closed at=before running=true since=1797900010 same=yes starts=1 routes=lab apps=lab lifetime_s=600 overflow=0\n",
    "probe.log": "short-lived udp-closed trial=0 local=40001\nshort-lived udp-closed done\n"
                 "vpn-seen inside active transports=vpn,wifi not_vpn=false iface=tun0 addresses=10.222.0.1/32 routes=2 dns=10.222.0.53\n"
                 "vpn-seen inside interface other count=9 v4=2 v6=4\n"
                 "proc-net once file=tcp answer=refused error=/proc/net/tcp:_open_failed:_EACCES_(Permission_denied)\n"
                 "carried-by-system resolve-opportunistic trial=0 name=t0-1ab2c.gaps.example answer=none\n",
    "flows-udp-closed.txt": "udp 10.222.0.1:40001 10.0.2.2:8796 - seen first=1797900011123 ask_us=400 packets=1 - - -\n"
                            "udp 10.222.0.1:40002 10.222.0.53:53 10310 seen first=1797900011124 ask_us=400 packets=1 - t0-1ab2c.gaps.example -\n"
                            "udp 10.222.0.1:40003 10.222.0.53:53 1051 seen first=- ask_us=400 packets=1 - - -\nothers 3\n",
}
# What a phone's run must never publish, each planted alone in a file that would otherwise pass (audit M5 and question 6).
PHONE_PLANTED = [
    ("probe.log", "vpn-seen none active transports=wifi not_vpn=true iface=other addresses=10.11.12.13/24"),
    ("probe.log", "vpn-seen none active transports=wifi dns=10.11.12.1"),
    ("probe.log", "vpn-seen none active transports=wifi addresses=192.168.1.5/24"),
    ("probe.log", "vpn-seen none active transports=wifi addresses=10.0.2.15/24"),
    # An address inside a word, as an exception's text has it once its spaces are underscores.
    ("probe.log", "loopback connect v4 error=/192.168.1.5"),
    ("probe.log", "loopback connect v4 error=from_/192.168.1.5_(port"),
    ("probe.log", "loopback connect v4 error=x_192.168.1.5"),
    ("probe.log", "loopback connect v4 error=addr192.168.1.5x"),
    ("probe.log", "loopback connect v4 error=failed_to_connect_to_/192.168.1.5:443"),
    ("probe.log", "loopback connect v4 error=at_10.222.0.1.192.168.1.5"),
    ("probe.log", "loopback connect v4 error=at_10.222.0.1.5"),
    ("probe.log", "loopback connect v6 error=from_/fe80::1234:56ff:fe78:9abc_(port"),
    ("probe.log", "loopback connect v6 error=x_fd12:3456:789a:1::5"),
    ("probe.log", "loopback connect v6 error=addrsfe80::9abc%wlan0"),
    ("probe.log", "loopback connect v6 error=[2a01:4f8:1:2::5]:443"),
    ("probe.log", "loopback connect v6 error=x_::ffff:c0a8:105"),
    ("probe.log", "vpn-seen none active handler=x_R00FAKE1234_y"),
    ("probe.log", "vpn-seen none active handler=id-R00FAKE1234"),
    ("probe.log", "vpn-seen none active handler=x-com.example.bank"),
    ("probe.log", "vpn-seen none active handler=X_com.example.bank"),
    ("probe.log", "vpn-seen none active handler=x_13:45:07_y"),
    ("probe.log", "vpn-seen none active handler=n356789101234567"),
    ("probe.log", "vpn-seen inside active transports=vpn addresses=10.222.0.7/32"),
    ("probe.log", "vpn-seen none active transports=wifi addresses=fd12:3456:789a:1::5/64"),
    ("probe.log", "vpn-seen none active transports=wifi addresses=fe80::1234:56ff:fe78:9abc/64"),
    ("probe.log", "vpn-seen none active transports=wifi addresses=fe80::1234:56ff:fe78:9abc%wlan0/64"),
    ("probe.log", "vpn-seen none active transports=wifi addresses=2a01:4f8:1:2::5/64"),
    ("probe.log", "vpn-seen none active transports=wifi addresses=fd00:2:fd00:2:fd00:2:fd00:9/128"),
    ("probe.log", "vpn-seen none active mac=a4:c3:f0:12:34:56"),
    ("probe.log", "vpn-seen none active handler=com.example_bank.app"),
    ("probe.log", "vpn-seen none active handler=org.visadahyu.datapavan.advanced"),
    ("probe.log", "vpn-seen none active host=router.home"),
    ("probe.log", "vpn-seen none active serial=R00FAKE1234"),
    ("probe.log", "vpn-seen none active id=ce051715b2aa8c1f"),
    ("probe.log", "vpn-seen none active imei=356789101234567"),
    ("probe.log", "vpn-seen none active number=+15550100000"),
    ("probe.log", "vpn-seen none active at=13:45:07.123"),
    ("probe.log", "vpn-seen none active zone=Antarctica/Troll"),
    ("probe.log", "vpn-seen none active zone=GMT+9"),
    ("probe.log", "vpn-seen none active time=1797900011123"),
    ("probe.log", "vpn-seen none active account=somebody@example.org"),
    ("probe.log", "vpn-seen none active account=somebody@x-7.test"),
    ("probe.log", "I ActivityManager: Start proc"),
    ("run.txt", "serial R00FAKE1234"),
    ("run.txt", "sales_code XXX"),
    ("run.txt", "timezone unset"),
    ("run.txt", "operator Somebody"),
    ("run.txt", "beside_before load=1,1,1"),
    ("image.txt", "sales_code XXX"),
    ("image.txt", "fingerprint R00FAKE1234"),
    ("uids.txt", "package:com.whatsapp uid:10200"),
    ("uids.txt", "package:org.visadahyu.lab.gapsfixture uid:10313"),
    ("observed.txt", "private-dns mode=hostname default=unset effective=dns.example.com"),
    ("observed.txt", "observer step=udp-open at=before running=true since=1797900010123 same=yes starts=1 routes=lab apps=lab lifetime_s=600 overflow=0"),
    ("observed.txt", "ssid Home"),
    ("flows-udp-closed.txt", "udp 10.222.0.1:40004 10.11.12.1:53 10310 seen first=1797900011123 ask_us=4 packets=1 - - -"),
    ("flows-udp-closed.txt", "udp 10.11.12.13:40004 10.222.0.53:53 10310 seen first=1797900011123 ask_us=4 packets=1 - - -"),
    ("flows-udp-closed.txt", "udp 10.222.0.1:40004 10.222.0.53:53 10199 seen first=- ask_us=4 packets=1 - - -"),
    ("flows-udp-closed.txt", "udp 10.222.0.1:40004 10.222.0.53:53 app seen first=1797900011123 ask_us=4 packets=1 - t1-1ab2c.gaps.example -"),
    ("flows-udp-closed.txt", "udp 10.222.0.1:40004 10.222.0.53:53 1051 seen first=1797900011123 ask_us=4 packets=1 - - -"),
    ("flows-udp-closed.txt", "udp 10.222.0.1:40004 10.222.0.53:53 10310 seen first=1797900011123 ask_us=4 packets=1 - realsite.com -"),
    ("flows-udp-closed.txt", "tcp - other:443 10310 - - - - - - -"),
    ("logcat.txt", "anything"),
    ("screen.png", "anything"),
    ("capture.txt", "packets 10"),
]


# The same of a session that a person confirmed, and what it must not hold; a line of the first in a session with nobody there fails too.
ATTENDED_SESSION = {
    "run.txt": PHONE_SESSION["run.txt"].replace("behaviour short-lived", "behaviour indicators").replace("device SM-A405FN\n", "device SM-A405FN\nattended yes\n")
               .replace("observer reference\nobserver_routes lab\nobserver_apps lab\nobserver_apk_sha256 " + "0f" * 32 + "\n", "")
               .replace("gaps-probe.apk", "gaps-fixture-lab-phone.apk").replace("-short-lived-", "-indicators-"),
    "image.txt": PHONE_SESSION["image.txt"],
    "uids.txt": "package:org.visadahyu.lab.gapsfixture uid:10313\npackage:org.visadahyu.lab.gapsprobe uid:10310\n",
    "observed.txt": "seeded contact=one picture=one\nreading kind=toast n=1 from=100 to=300 read=yes control=1 fixture=0 system=- other=-\n"
                    "reading kind=toast n=2 from=31200 to=31400 read=yes control=0 fixture=0 system=0 other=1\n"
                    "reading kind=bar n=1 from=100 to=2300 read=yes lab=1 mic=0 fixture=0\n"
                    "reading kind=notifications n=1 from=1 to=2 read=yes probe=1 fixture=0 named=0\nappops-state fixture RECORD_AUDIO yes\n"
                    "grant step=history-granted given=true after=false\nperson icon=no message=no notification=no\n",
    "probe.log": "indicators control-before toast=shown\nindicators control-before done\nfixture waiting confirm\nfixture confirmed t=31000\n"
                 "fixture read kind=contacts answer=read count=1 t=31002\nfixture read kind=mic open=yes t=31100\n"
                 "fixture read kind=mic answer=read bytes=320000 from=31100 to=41150\nfixture done\n"
                 "appops-closed watch callback op=android:record_audio who=own active=true\nappops-closed watch end own=2 fixture=0 other=1\n"
                 "appops-closed history-instrumented instrumented uid=10310\nappops-closed history-instrumented scope=fixture answer=opened uids=1 sought=present\n"
                 "appops-closed history-self-instrumented scope=fixture answer=refused stage=call error=SecurityException\n"
                 "fixture socket v4 answer=refused errno=EPERM error=SocketException\n",
}
ATTENDED_PLANTED = [
    ("observed.txt", "seeded contact=214 picture=one"),
    ("observed.txt", "reading kind=toast n=1 from=1 to=2 read=yes control=0 fixture=0 system=0 other=2"),
    ("observed.txt", "reading kind=toast n=1 from=1 to=2 read=yes control=0 fixture=0 system=0 other=0 text=Copied"),
    ("observed.txt", "reading kind=bar n=1 from=1 to=2 read=yes lab=0 mic=0 fixture=0 desc=Ada: see you at nine"),
    ("observed.txt", "chip \"Chat notification: Ada\""),
    ("observed.txt", "notification com.example.chat messages"),
    ("observed.txt", "person icon=no message=no notification=no name=Ada"),
    ("observed.txt", "screen-row Allowed | Example Bank"),
    ("probe.log", "fixture read kind=contacts answer=read count=214 t=31002"),
    ("probe.log", "fixture read kind=sms answer=read count=1 t=31002"),
    ("probe.log", "fixture read kind=media answer=read count=1 t=31002 at=13:45"),
    ("probe.log", "fixture confirmed t=31000 zone=Antarctica/Troll"),
    ("probe.log", "appops-closed watch callback op=android:record_audio who=other active=true"),
    ("probe.log", "appops-closed history-instrumented scope=all answer=opened uids=32 sought=present"),
    ("probe.log", "appops-closed history-instrumented scope=fixture answer=opened uids=32 sought=present"),
    ("probe.log", "appops-closed history-instrumented instrumented uid=10199"),
    ("uids.txt", "package:com.example.chat uid:10200"),
    ("window.xml", "anything"),
]


def phone_self_test():
    """A phone's session as lab/run-phone.sh writes it passes; each planted text, alone, fails, and is not repeated."""
    import contextlib
    import io
    import subprocess
    import tempfile
    failures = []

    def written(base, change=None, of=PHONE_SESSION):
        run = pathlib.Path(base) / "runs" / "run"
        session = run / "session-1"
        session.mkdir(parents=True, exist_ok=True)
        for path in session.iterdir():
            path.unlink()
        (run / "run.txt").write_text(of["run.txt"].replace("session 1/5\n", "sessions 5\nobservers reference,reference\n"), encoding="utf-8")
        for name, text in of.items():
            (session / name).write_text(text, encoding="utf-8")
        if change:
            path = session / change[0]
            path.write_text((path.read_text(encoding="utf-8") if path.exists() else "") + change[1] + "\n", encoding="utf-8")
        out = io.StringIO()
        with contextlib.redirect_stderr(out):
            return main(pathlib.Path(base)), out.getvalue()

    with tempfile.TemporaryDirectory() as base:
        code, said = written(base)
        if code != 0:
            failures.append(f"a phone's session of the lab's own content failed: {said}")
        for name, unread in (("run.txt", "phone_after load1=unread battery=unread temperature_c=unread screen=unread thermal=unread"),
                             ("image.txt", "maker unread\nmaker_version unread\nsecurity_patch unread\nplay_update unread\nresolver unread")):
            code, said = written(base, (name, unread))
            if code != 0:
                failures.append(f"a phone's session whose facts were not read failed: {said}")
        for change in PHONE_PLANTED:
            code, said = written(base, change)
            if code == 0:
                failures.append(f"a phone's {change[0]} passed with: {change[1]}")
            if max(change[1].split(" "), key=len) in said:
                failures.append(f"the check repeated what it found: {said}")
        code, said = written(base, of=ATTENDED_SESSION)
        if code != 0:
            failures.append(f"a session that a person confirmed failed: {said}")
        for change in ATTENDED_PLANTED:
            code, said = written(base, change, ATTENDED_SESSION)
            if code == 0:
                failures.append(f"a confirmed session's {change[0]} passed with: {change[1]}")
            if max(change[1].split(" "), key=len) in said:
                failures.append(f"the check repeated what it found: {said}")
        for name in ("observed.txt", "probe.log", "uids.txt"):
            for line in ATTENDED_SESSION[name].splitlines():
                if "gapsprobe uid" not in line and written(base, (name, line))[0] == 0:
                    failures.append(f"a session with nobody there passed with a confirmed one's line: {line}")
        written(base)
        run = pathlib.Path(base) / "runs" / "run"
        # A device named by the session alone, so that the run would be read by the emulators' looser rules.
        (run / "run.txt").write_text("behaviour short-lived\n", encoding="utf-8")
        if main_quiet(pathlib.Path(base)) == 0:
            failures.append("a phone's session in a run that names no device passed")
    row = ["-"] * 34
    row[8], row[14], row[27], row[31:] = "samsung/labxx/lab:11/RP1A.200720.012/L405FNXXU4CWC1:user/release-keys", \
        "interface tun0 10.222.0.1/32; the emulator's reference boots (runs/20261212T164653Z-short-lived-api30)", "1 reference 20/20", ["SM-A405FN", "samsung", "One UI 3.1"]
    if phone_row(row):
        failures.append(f"a phone's row failed: {phone_row(row)}")
    for index, text in ((14, "interface wlan0 10.11.12.13/24"), (27, "R00FAKE1234"), (8, "R00FAKE1234"), (31, "a b"), (33, "Antarctica/Troll")):
        if not phone_row(row[:index] + [text] + row[index + 1:]):
            failures.append(f"a phone's row passed with: {text}")
    # The redaction: what it gives passes the check whole, and what must stay readable for the row stays so.
    seen = "seen first=1797900011123 ask_us=4 packets=1"
    given = [f"udp 10.222.0.1:40001 10.0.2.2:8796 10310 {seen} - - -",
             f"udp 10.222.0.1:40002 10.0.2.2:8796 - {seen} - - -",
             f"udp 10.222.0.1:40003 10.222.0.53:53 1051 {seen} - t1-ab.gaps.example -",
             f"udp 10.222.0.1:40004 10.222.0.53:53 10199 {seen} - t2-ab.gaps.example -",
             f"udp 10.222.0.1:40005 10.222.0.53:53 10199 {seen} - realsite.com -",
             f"udp 10.222.0.1:40006 10.222.0.53:53 10310 {seen} - realsite.com -",
             f"tcp 10.222.0.1:40007 10.11.12.1:443 10310 {seen} - - -",
             f"tcp 10.11.12.13:40008 10.222.0.53:853 0 {seen} - - -",
             f"tcp [fe80::1]:40009 [2a01:4f8:1:2::5]:443 10199 {seen} - - -",
             "tcp 10.222.0.1:40010 10.0.2.2:8792 10310"]
    expected = [given[0], given[1], given[2].replace("first=1797900011123", "first=-"),
                given[3].replace("10199", "app").replace("first=1797900011123", "first=-"), given[5].replace("realsite.com", "-"), "others 5"]
    got = subprocess.run(["awk", "-v", "lab=10310 10311 10312", "-f", str(ROOT / "lab" / "redact-phone.awk")],
                         input="\n".join(given) + "\n", capture_output=True, text=True, check=True).stdout.splitlines()
    if got != expected:
        failures.append(f"the redaction of a phone's flows gave {got}")
    if any(phone_flow(line, {"10310"}) for line in got):
        failures.append("the redacted flows of a phone failed the check")
    return failures


def main_quiet(base):
    """main(base), its problems not printed, whose paths it reports relative to the repository."""
    import contextlib
    import io
    with contextlib.redirect_stderr(io.StringIO()):
        return main(base)


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        sys.exit(self_test())
    if len(sys.argv) == 3 and sys.argv[1] == "--phone":
        found = phone_problems(pathlib.Path(sys.argv[2]))
        for problem in found:
            print(problem, file=sys.stderr)
        sys.exit(1 if found else 0)
    sys.exit(main(pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "docs" / "platform-gaps"))
