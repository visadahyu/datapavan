#!/usr/bin/env python3
"""What a run of lab/private-dns/run.sh shows.

The question: strict Private DNS (a provider by its name) is turned off and on again with the same provider while Android has
not yet had an answer to its test name from it. Do names resolve afterwards, on Android alone, with no app of ours on the
emulator? In every round the provider itself answers the lab's names all along; only Android's test name is refused at first and
answered later. The rounds' kinds:

    answered       control: the provider answers the test name from the start; strict mode off and on after Android validated it
    untouched      control: refused at first, then answered; strict mode is not touched
    toggled-off    refused, strict mode off and on, answered from before the "on"; watched; then strict mode off until Android
                   validated the network, and on
    toggled-wifi   the same, ended by turning Wi-Fi off and on, strict mode left on
    toggled-long   the same, watched for minutes, ended as toggled-wifi
    async          toggled-wifi with Android's networkmonitor_async_privdns_resolution on (Android 15 and later)

    read.py run DIR          reads the run, writes DIR/summary.txt and prints it. Exit status: 0 where the run is whole and its
                             controls held, 1 where a control did not, 2 where the run is not whole. What the toggled rounds
                             came to is the answer looked for, and never changes the status.
    read.py state FILE       the default network of one `dumpsys connectivity`: its id, whether Android validated it, whether
                             it says Private DNS is broken, the provider's validated addresses
    read.py refusals FILE N  how many of Android's tests of the provider failed since round N turned strict mode on
    read.py --self-test
"""
import os
import re
import statistics
import sys
import tempfile

CONTROLS = ("answered", "untouched")
MARK = re.compile(r"private-dns-lab\s*: round (\d+) (\S+)")
# One line a lookup: beside the line of its two questions together, "OK: " or "FAIL: ", the older code writes one for each question.
LOOKUP = re.compile(r"NetworkMonitor/(\d+)\s*: Strict mode hostname resolution (?:OK: |FAIL: |\d+[nm]s OK .* for |\d+ns FAIL )")
TEST = re.compile(r"NetworkMonitor/(\d+)\s*: PROBE_PRIVDNS (\S+) (.*)")
# Android 12 to 15 print the resolver's parameters by place, 16 by name (AOSP, DnsManager.sendDnsConfigurationForNetwork).
BY_PLACE = re.compile(r"sendDnsConfigurationForNetwork\((\d+), \[[^\]]*\], \[[^\]]*\], (?:-?\d+, ){6}([^,\[\]]*), \[([^\]]*)\]")
BY_NAME = re.compile(r"sendDnsConfigurationForNetwork\(.*?\bnetId: (\d+),.*?\btlsName: ([^,]*),.*?\btlsServers: \[([^\]]*)\]")


def test_passed(rest):
    """Whether a test of the provider got an address: "1234us: [/10.53.9.9]", against "- Error: ..." or "12ms: []"."""
    return re.search(r": \[[^\]]+\]\s*$", rest) is not None


def handed(line):
    """(network, provider's name, its addresses) of a line that hands the resolver its servers, or None."""
    found = BY_PLACE.search(line) or BY_NAME.search(line)
    if not found:
        return None
    return found[1], found[2].strip(), [address.strip() for address in found[3].split(",") if address.strip()]


def state(text):
    default = re.search(r"Active default network: (\d+)", text)
    if not default:
        return {"network": "none", "validated": False, "broken": False, "servers": []}
    line = next((line for line in text.splitlines()
                 if re.search(r"NetworkAgentInfo\s*\{\s*network\s*\{%s\}" % default[1], line)), "")
    capabilities = re.search(r"Capabilities: ([A-Z_0-9&]+)", line)
    servers = re.search(r"ValidatedPrivateDnsAddresses: \[([^\]]*)\]", line)
    return {"network": default[1], "validated": bool(capabilities) and "VALIDATED" in capabilities[1].split("&"),
            "broken": "PrivateDnsBroken" in line,
            "servers": [server.strip(" /") for server in servers[1].split(",") if server.strip(" /")] if servers else []}


def log_after(lines, number, first, last=None):
    """The device log's lines between two marks of a round; None where the first mark is not there."""
    inside, found, kept = False, False, []
    for line in lines:
        mark = MARK.search(line)
        if mark and int(mark[1]) == number:
            if mark[2] == first:
                inside, found, kept = True, True, []
                continue
            if mark[2] == last:
                inside = False
        if inside:
            kept.append(line)
    return kept if found else None


def refusals(lines, number):
    tests = [TEST.search(line) for line in log_after(lines, number, "on") or []]
    return sum(1 for test in tests if test and not test_passed(test[3]))


class Round:
    def __init__(self, number, kind):
        self.number, self.kind = number, kind
        self.events = []  # (seconds, word, rest)
        self.notes = []

    def at(self, word):
        return next((time for time, said, _ in self.events if said == word), None)

    def names(self, phase):
        """[(seconds, resolved)] of the lookups of a phase."""
        return [(time, rest[1] == "ok") for time, word, rest in self.events if word == "name" and rest[0] == phase]

    def told(self, word):
        """The state kept with a mark: {field: text}."""
        for _, said, rest in self.events:
            if said == "state" and rest[0] == word:
                return dict(field.split("=", 1) for field in rest[1:])
        return {}


def rounds_of(text):
    rounds = []
    for line in text.splitlines():
        time, number, word, *rest = line.split("\t")
        if word == "begin":
            rounds.append(Round(int(number), rest[0]))
        elif rounds and rounds[-1].number == int(number):
            rounds[-1].events.append((int(time) / 1000, word, rest))
            if word in ("note", "not-made"):
                rounds[-1].notes.append(" ".join(rest))
    return rounds


def facts(one, log, provider):
    """What the round came to, or a string that says what of it is missing."""
    if one.at("not-made") is not None:
        return "not made: " + "; ".join(one.notes)
    if one.at("end") is None:
        return "cut short"
    start = "answers" if one.kind == "untouched" else "on-again"
    began, ended = one.at(start), one.at("watched")
    asked = one.names("watch")
    if began is None or ended is None or not asked:
        return "nothing was asked after the provider answered"
    lines = log_after(log, one.number, start, "watched")
    before = log_after(log, one.number, "on", start)
    if lines is None or before is None:
        return "its marks are not in Android's log"
    network = one.told("watched").get("network")
    servers = [given for given in map(handed, lines) if given and given[0] == network]
    if one.kind != "untouched" and not servers:
        return "Android's log does not say what the resolver was handed"
    tests = [test for test in map(TEST.search, lines) if test and test[1] == network]
    came = [words for time, service, words in provider if service == "provider" and began <= time <= ended]
    # How long after the last refusal strict mode came back: Android's next try is 8 s after the fourth.
    clock = lambda line: float(re.match(r"\s*(\d+\.\d+)", line)[1])
    last = [clock(line) for line in before if (test := TEST.search(line)) and not test_passed(test[3])]
    back = [clock(line) for line in log if (mark := MARK.search(line)) and int(mark[1]) == one.number and mark[2] == "on-again"]
    if one.kind not in CONTROLS and any(test_passed(test[3]) for test in map(TEST.search, before) if test):
        return "Android's test passed before strict mode was turned off: not the round that was asked for"
    first = next((time - began for time, ok in asked if ok), None)
    fact = {
        "first": first, "asked": len(asked), "resolved": sum(ok for _, ok in asked), "watched": ended - began,
        "off": (began - one.at("off")) if one.at("off") is not None else None,
        "refused": len(last), "since": back[0] - last[-1] if back and last else None,
        "looked-up": sum(1 for found in map(LOOKUP.search, lines) if found and found[1] == network),
        "handed": servers[-1][2] if servers else None,
        "tests-failed": sum(not test_passed(test[3]) for test in tests), "tests-passed": sum(test_passed(test[3]) for test in tests),
        "asked-for": sum(service == "plain" and words[:2] == ["resolver.dnslab.test", "A"] and began <= time <= ended
                         for time, service, words in provider),
        "connections": sum(words[0] == "connected" for words in came),
        "questions": sum(words[0] not in ("connected", "handshake-failed") for words in came),
        "validated": one.told("watched").get("validated") == "true", "broken": one.told("watched").get("broken") == "true",
        "before": one.names("before"), "ending": None,
    }
    ending = one.at("ending")
    if ending is not None:
        way = next(rest[0] for _, word, rest in one.events if word == "ending")
        after = next((time - ending for time, ok in one.names("after") if ok), None)
        fact["ending"] = (way, after)
    return fact


def seconds(value):
    return "never" if value is None else f"{value:.0f} s"


def describe(one, fact):
    head = f"round {one.number:2d} {one.kind:13s}"
    if isinstance(fact, str):
        return f"{head} {fact}"
    said = [f"a name first resolved after {seconds(fact['first'])}" if fact["first"] is not None
            else f"no name resolved in {fact['watched']:.0f} s"]
    said.append(f"{fact['resolved']} of {fact['asked']} lookups")
    if fact["refused"]:
        resolved = sum(ok for _, ok in fact["before"])
        said.append(f"before: {fact['refused']} tests refused, {resolved} of {len(fact['before'])} lookups resolved")
    if fact["off"] is not None:
        said.append(f"off for {fact['off']:.1f} s" +
                    (f", on again {fact['since']:.1f} s after the last refusal" if fact["since"] is not None else ""))
    said.append(f"provider's name looked up {fact['looked-up']} times (asked of the network's resolver {fact['asked-for']} times)")
    if fact["handed"] is not None:
        said.append(f"resolver handed [{', '.join(fact['handed'])}]")
    said.append(f"Android's tests {fact['tests-passed']} passed, {fact['tests-failed']} failed")
    said.append(f"provider saw {fact['connections']} connections, {fact['questions']} questions")
    said.append(("validated" if fact["validated"] else "not validated") + (", Private DNS broken" if fact["broken"] else ""))
    if fact["ending"]:
        way, after = fact["ending"]
        ways = {"off": "strict mode off until Android validated the network, then on", "wifi": "Wi-Fi off and on"}
        said.append(f"then {ways[way]}: a name after {seconds(after)}")
    return "; ".join([f"{head} {said[0]}"] + said[1:] + one.notes)


def judge(directory):
    def text(name):
        try:
            with open(os.path.join(directory, name), encoding="utf-8", errors="replace") as file:
                return file.read()
        except FileNotFoundError:
            return ""

    about = dict(line.split(" ", 1) for line in text("run.txt").splitlines() if " " in line)
    planned = about.get("kinds", "").split()
    log = text("logcat.txt").splitlines()
    provider = []
    for line in text("provider.log").splitlines():
        words = line.split()
        if len(words) > 2 and words[1] in ("provider", "plain"):
            provider.append((int(words[0]) / 1000, words[1], words[2:]))
    rounds = rounds_of(text("events.tsv"))
    read = [(one, facts(one, log, provider)) for one in rounds]

    lines = [f"Android {about.get('android', '?')}, {about.get('fingerprint', '?')}",
             f"network stack {about.get('network-stack', '?')}; networkmonitor_async_privdns_resolution {about.get('async', '?')}", ""]
    lines += [describe(one, fact) for one, fact in read]
    lines.append("")
    status = 0
    for kind in dict.fromkeys(planned):
        told = [fact for one, fact in read if one.kind == kind and not isinstance(fact, str)]
        came = [fact["first"] for fact in told if fact["first"] is not None]
        line = f"{kind}: {planned.count(kind)} planned, {len(told)} read; names resolved in {len(came)}"
        if came:
            line += f", first after {min(came):.0f} to {max(came):.0f} s (median {statistics.median(came):.0f})"
        lines.append(line)
        if kind in CONTROLS and len(came) < len(told):
            status = 1
    # The ways out are part of the answer: said, and never counted against the run.
    if not planned or [one.kind for one in rounds] != planned or any(isinstance(fact, str) for _, fact in read):
        status = 2
    lines.append({0: "The run is whole and its controls held.", 1: "A control round had no names: the rounds beside it say nothing of Android alone.",
                  2: "The run is not whole."}[status])
    return "\n".join(lines) + "\n", status


# The self-test: a made-up run, and each thing the reading rests on broken once.

def made_up_log(number, kind, servers, looked_up, passed, by_name=False):
    def give(name, addresses):
        if by_name:
            return ("DnsManager: sendDnsConfigurationForNetwork(android.net.ResolverParamsParcel{netId: 100, sampleValiditySeconds: 1800, "
                    f"servers: [10.0.2.3], domains: [], tlsName: {name}, tlsServers: [{addresses}], tlsFingerprints: []}})")
        return f"DnsManager: sendDnsConfigurationForNetwork(100, [10.0.2.3], [], 1800, 25, 8, 64, 0, 0, {name}, [{addresses}])"

    mark = lambda word: f"private-dns-lab: round {number} {word}"
    test = lambda ok: ("NetworkMonitor/100: PROBE_PRIVDNS 0a1b2c3d-dnsotls-ds.metric.gstatic.com 4200us" +
                       (": [/10.53.9.9]" if ok else " - Error: Unable to resolve host"))
    lookup = ["NetworkMonitor/100: Strict mode hostname resolution 3ms OK 10.153.53.1",
              "NetworkMonitor/100: Strict mode hostname resolution 3ms FAIL in type AAAA NODATA",
              "NetworkMonitor/100: Strict mode hostname resolution OK: resolver.dnslab.test 10.153.53.1"]
    refused = kind != "answered"
    lines = [mark("on"), give("resolver.dnslab.test", ""), *lookup, give("resolver.dnslab.test", "10.153.53.1")]
    lines += [test(False)] * 4 if refused else [test(True)]
    if kind == "untouched":
        lines += [mark("answers"), test(True), mark("watched")]
    else:
        lines += [mark("off"), give("", ""), mark("on-again"), give("resolver.dnslab.test", "")]
        lines += (lookup if looked_up else []) + ([give("resolver.dnslab.test", servers)] if servers else [])
        lines += [test(passed)] * 2 + [mark("watched")]
    return [f"  {1798000000 + 100 * number + at}.000  900  950 D {line}" for at, line in enumerate(lines)]


def made_up_run(directory, kinds, stuck=("toggled-off", "toggled-wifi"), by_name=False):
    events, log, provider, now = [], [], [], 1798000000000
    for number, kind in enumerate(kinds, 1):
        healthy = kind not in stuck

        def event(after, *words):
            nonlocal now
            now += after
            events.append("\t".join([str(now), str(number), *words]))

        event(0, "begin", kind)
        event(1000, "on")
        event(5000, "name", "before", "ok", "10.53.0.1")
        event(5000, "answers")
        if kind != "untouched":
            event(100, "off")
            event(3000, "on-again")
        for _ in range(1 if healthy else 5):
            event(5000, "name", "watch", "ok" if healthy else "none", "-")
            if healthy:
                provider += [f"{now - 95} plain resolver.dnslab.test A NOERROR:10.153.53.1", f"{now - 90} provider connected", f"{now - 80} provider name-1.dnslab.test A NOERROR:10.53.0.1"]
        event(10, "state", "watched", "network=100", f"validated={'true' if healthy else 'false'}", "broken=false", "servers=")
        event(10, "watched")
        if kind.startswith("toggled"):
            event(10, "ending", "off" if kind == "toggled-off" else "wifi")
            event(9000, "name", "after", "ok", "10.53.0.2")
        event(1000, "end")
        log += made_up_log(number, kind, "10.153.53.1" if healthy else "", healthy, healthy, by_name)
    files = {"run.txt": f"android 15\nfingerprint made/up\nnetwork-stack 1\nasync null\nkinds {' '.join(kinds)}\n",
             "events.tsv": "\n".join(events) + "\n", "logcat.txt": "\n".join(log) + "\n", "provider.log": "\n".join(provider) + "\n"}
    for name, content in files.items():
        with open(os.path.join(directory, name), "w", encoding="utf-8") as file:
            file.write(content)


def self_test():
    kinds = ["answered", "toggled-off", "untouched", "toggled-wifi"]

    def run(change=None, wanted=0, **options):
        with tempfile.TemporaryDirectory() as directory:
            made_up_run(directory, kinds, **options)
            if change:
                name, old, new = change
                path = os.path.join(directory, name)
                with open(path, encoding="utf-8") as file:
                    content = file.read()
                assert re.search(old, content, re.S | re.M), change
                with open(path, "w", encoding="utf-8") as file:
                    file.write(re.sub(old, new, content, count=1, flags=re.S | re.M))
            text, status = judge(directory)
            assert status == wanted, f"{change}: {status}, not {wanted}\n{text}"
            return text

    for by_name in (False, True):
        text = run(by_name=by_name)
        for wanted in ("round  2 toggled-off   no name resolved in 25 s; 0 of 5 lookups; before: 4 tests refused, 1 of 1 lookups resolved; "
                       "off for 3.0 s, on again 3.0 s after the last refusal; provider's name looked up 0 times (asked of the network's resolver 0 times); resolver handed []; Android's tests 0 passed, 2 failed; "
                       "provider saw 0 connections, 0 questions; not validated; then strict mode off until Android validated the "
                       "network, then on: a name after 9 s",
                       "then Wi-Fi off and on: a name after 9 s",
                       "round  1 answered      a name first resolved after 5 s; 1 of 1 lookups; off for 3.0 s; provider's name looked up 1 "
                       "times (asked of the network's resolver 1 times); resolver handed [10.153.53.1]; Android's tests 2 passed, 0 failed; provider saw 1 connections, 1 questions; validated",
                       "toggled-off: 1 planned, 1 read; names resolved in 0", "answered: 1 planned, 1 read; names resolved in 1, first after 5 to 5 s",
                       "The run is whole and its controls held."):
            assert wanted in text, f"not said: {wanted}\n{text}"
    # The answer looked for may be the other one: the status is the same, the words are not.
    text = run(stuck=())
    assert "toggled-off: 1 planned, 1 read; names resolved in 1" in text and "no name resolved" not in text, text
    # A control without names, and a run that is not whole, by each thing that can be missing.
    run(stuck=("answered",), wanted=1)
    run(stuck=("untouched",), wanted=1)
    for change in (("run.txt", r"^kinds .*$", "kinds"), ("run.txt", r"toggled-wifi$", "toggled-wifi untouched"),
                   ("events.tsv", r"^\d+\t4\tend\n", ""), ("events.tsv", r"^(\d+\t2\t)on$", r"\1not-made\tWi-Fi did not connect"),
                   ("events.tsv", r"^\d+\t1\tname\twatch.*?\n", ""), ("logcat.txt", r"round 3 answers", "round 3 lost"),
                   ("logcat.txt", r"(round 2 on\n.*?)Error: Unable to resolve host", r"\1: [/10.53.9.9]"),
                   ("logcat.txt", r"round 2 on\n", "round 2 lost\n"),
                   ("logcat.txt", r"(round 2 on-again\n.*?)sendDnsConfigurationForNetwork\(", r"\1sendSomethingElse(")):
        run(change, wanted=2)
    # An ending that brought nothing back is said, and is no fault of the run's.
    assert "Wi-Fi off and on: a name after never" in run(("events.tsv", r"(\t4\tname\tafter\t)ok", r"\1none"))

    lines = made_up_log(3, "toggled-off", "", False, False)
    # Refusals are counted from the round's own "on", a passed test not among them, nor an async test's empty answer missed.
    assert refusals(lines[:10], 3) == 4 and refusals(lines, 2) == 0
    assert refusals(lines[:1] + ["D NetworkMonitor/100: PROBE_PRIVDNS x 12ms: []", "D NetworkMonitor/100: PROBE_PRIVDNS x 12ms: [/10.53.9.9]"], 3) == 1
    for line, lookup in (("OK: a.test 10.1.1.1", True), ("FAIL: a.test", True), ("3ms OK 10.1.1.1", False), ("3ms FAIL in type AAAA", False),
                         ("1200ns OK [/10.1.1.1] for a.test", True), ("3ms OK [/10.1.1.1] for a.test", True), ("9ns FAIL lastRCode 3 for a.test", True)):
        assert bool(LOOKUP.search("D NetworkMonitor/100: Strict mode hostname resolution " + line)) is lookup, line
    account = ("Active default network: 101\n"
               "  NetworkAgentInfo{network{100}  lp{{ ValidatedPrivateDnsAddresses: [192.0.2.1]}}  nc{[ Transports: CELLULAR Capabilities: INTERNET&VALIDATED ]}}\n"
               "  NetworkAgentInfo{network{101}  lp{{ UsePrivateDns: true ValidatedPrivateDnsAddresses: [10.153.53.1]}}  nc{[ Transports: WIFI Capabilities: INTERNET&NOT_VALIDATED PrivateDnsBroken ]}}\n")
    assert state(account) == {"network": "101", "validated": False, "broken": True, "servers": ["10.153.53.1"]}
    assert state(account.replace("network: 101", "network: 100"))["validated"] is True
    assert state("Active default network: none\n")["network"] == "none"
    # Android 15's line goes on after the addresses.
    assert handed("sendDnsConfigurationForNetwork(100, [10.0.2.3, fec0::3], [], 1800, 25, 8, 64, 0, 0, a.test, [10.1.1.1, 10.1.1.2], [1], "
                  "false, [wlan0])") == ("100", "a.test", ["10.1.1.1", "10.1.1.2"])
    print("== lab/private-dns/read.py's tests passed")


def main():
    words = sys.argv[1:]
    if words == ["--self-test"]:
        return self_test()
    if len(words) == 2 and words[0] == "run":
        text, status = judge(words[1])
        with open(os.path.join(words[1], "summary.txt"), "w", encoding="utf-8") as file:
            file.write(text)
        print(text, end="")
        return status
    if len(words) == 2 and words[0] == "state":
        with open(words[1], encoding="utf-8", errors="replace") as file:
            now = state(file.read())
        print("\t".join(f"{name}={','.join(value) if isinstance(value, list) else str(value).lower()}" for name, value in now.items()))
        return 0
    if len(words) == 3 and words[0] == "refusals":
        with open(words[1], encoding="utf-8", errors="replace") as file:
            print(refusals(file, int(words[2])))
        return 0
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main())
