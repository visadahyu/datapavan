# SPDX-License-Identifier: Apache-2.0
"""What a policy of the network-check lab's box may say (box.py describes it): anything else, and anything that would have
no effect, is refused before the first packet."""

import ipaddress

ADDRESS_ACTIONS = ("silence", "rate")        # what can be done to a packet the box cannot read


def refuse(where, why):
    raise ValueError(f"{where}: {why}")


def number(low, high=float("inf"), whole=True, above=False):
    def check(value):
        kinds = int if whole else (int, float)
        if isinstance(value, bool) or not isinstance(value, kinds):
            return "is no whole number" if whole else "is no number"
        if value < low or value > high or above and value == low:
            most = f" and at most {high}" if high < float("inf") else ""
            return f"is not {'above' if above else 'at least'} {low}{most}"
        return None
    return check


def one_of(*words):
    return lambda value: None if value in words and type(value) is type(words[0]) else f"is not one of {list(words)}"


def text(value):
    return None if isinstance(value, str) and value else "is no text"


def flag(value):
    return None if isinstance(value, bool) else "is neither true nor false"


def some(check):
    def checks(value):
        if not isinstance(value, list) or not value:
            return "is no list, or an empty one"
        return next((f"holds {item!r}, which {why}" for item in value if (why := check(item))), None)
    return checks


def pattern(value):
    # Names are compared as the wire has them made small: a capital would never match.
    return text(value) or (None if value == value.lower() else "has a capital letter: names are compared in small ones")


def network(value):
    try:
        ipaddress.ip_network(value)
        return None if isinstance(value, str) else "is no text"
    except ValueError as error:
        return f"is no address prefix ({error})"


def address(value):
    try:
        ipaddress.ip_address(value)
        return None if isinstance(value, str) else "is no text"
    except ValueError:
        return "is no address"


def pair(value):
    if (why := some(address)(value)):
        return why
    return None if sorted(":" in item for item in value) == [False, True] else "is not one IPv4 and one IPv6 address"


PORT = some(number(1, 65535))
WHEN = {
    "proto": one_of("tcp", "udp", "icmp"), "port": PORT, "not_port": PORT, "address": some(network),
    "not_address": some(network), "name": some(pattern), "not_name": some(pattern), "ech": flag, "host": some(pattern),
    "dns_tcp": some(pattern), "quic_name": some(pattern), "client_port_above": flag, "quic_bytes": number(1, 65535),
    "unknown_protocol": number(1), "dns": some(pattern), "dns_type": some(one_of("A", "AAAA")), "nxdomain": flag,
}
# Each action with what it needs and what it may have besides.
DO = {
    "silence": ({}, {"direction": one_of("both", "to-server"), "after_packets": number(0), "trigger_passes": flag}),
    "reset": ({}, {"to": some(one_of("client", "server")), "trigger_passes": flag, "once": flag}),
    "turn": ({}, {}),
    "page": ({"body": text, "flags": one_of("fin", "reset")}, {"then": one_of("reset"), "once": flag}),
    "answer": ({"addresses": some(address), "ttl": number(0, 2 ** 31 - 1)}, {"authoritative": flag, "race": flag}),
    "nxdomain": ({}, {"race": flag}),
    "divert": ({"to": pair}, {}),
    "cut": ({"bytes": number(0)}, {}),
    "rate": ({"bits_per_second": number(0, whole=False, above=True), "burst_bytes": number(1)}, {}),
}
RESIDUAL = ({"seconds": number(0, whole=False, above=True), "tuple": one_of(3, 4)},
            {"refresh": flag, "after": number(0, whole=False)})
EVERY = ({"seconds": number(0, whole=False, above=True), "of": number(0, whole=False, above=True)}, {})
HELLO = {"reassemble": flag, "records": flag, "partial": flag, "packets": number(1), "gives_up_over": number(0)}
# What a client says first is one of these; a rule can ask for one kind only.
FIRST_WORDS = {"name": "TLS", "not_name": "TLS", "ech": "TLS", "host": "HTTP", "dns_tcp": "DNS over TCP",
               "quic_name": "QUIC", "dns": "DNS over UDP"}


def fields(where, value, needed, more):
    if not isinstance(value, dict):
        refuse(where, "is no object")
    if missing := set(needed) - set(value):
        refuse(where, f"lacks {', '.join(sorted(missing))}")
    for key, held in value.items():
        check = needed.get(key) or more.get(key)
        if check is None:
            refuse(where, f"unknown or without effect here: {key}")
        if why := check(held):
            refuse(where, f"{key} {why}")


def rule(where, spec):
    fields(where, spec, {"name": text, "when": lambda _: None, "do": lambda _: None},
           {"probability": number(0, 1, whole=False), "every": lambda _: None, "residual": lambda _: None})
    when, do = spec["when"], spec["do"]
    fields(f"{where}, when", when, {}, WHEN)
    if not isinstance(do, dict) or do.get("action") not in DO:
        refuse(f"{where}, do", f"unknown action {do.get('action') if isinstance(do, dict) else do!r}")
    action = do["action"]
    needed, more = DO[action]
    fields(f"{where}, do ({action})", {key: held for key, held in do.items() if key != "action"}, needed, more)
    kinds = {FIRST_WORDS[key] for key in when if key in FIRST_WORDS}
    over = {"QUIC": "udp", "DNS over UDP": "udp"}.get(next(iter(kinds), ""), "tcp") if kinds else None
    if "quic_bytes" in when or when.get("client_port_above") and "quic_name" in when:
        over = over or "udp"
    proto = when.get("proto") or over
    if len(kinds) > 1:
        refuse(where, f"no client says {' and '.join(sorted(kinds))} at once")
    if over and when.get("proto", over) != over:
        refuse(where, f"{', '.join(sorted(kinds)) or 'quic_bytes'} is not said over {when['proto']}")
    if proto == "icmp" and ("port" in when or "not_port" in when or "client_port_above" in when):
        refuse(where, "a ping has no port")
    if "unknown_protocol" in when and proto != "tcp":
        refuse(where, 'unknown_protocol is read over TCP: it needs "proto": "tcp"')
    if action in ("reset", "turn", "page", "cut") and proto != "tcp":
        refuse(where, f'"{action}" acts on TCP alone: the rule must say "proto": "tcp" or something said over it')
    if action == "page" and "host" not in when:
        refuse(where, "a page answers an HTTP request, so it needs when.host")
    if ("dns" in when) != (action in ("answer", "nxdomain")):
        refuse(where, "a rule about dns answers or says nxdomain, and no other rule does")
    if "dns" not in when and {"dns_type", "nxdomain"} & set(when):
        refuse(where, "dns_type and nxdomain are about dns")
    if when.get("nxdomain") and (action != "answer" or "race" in do):
        refuse(where, "the answer that a name does not exist can only be changed into another, with no race")
    if action == "divert" and proto == "icmp":
        refuse(where, "a ping is not diverted")
    if "after_packets" in do and ("trigger_passes" in do or do.get("direction") == "to-server"):
        refuse(where, "after_packets lets the trigger pass and then drops both ways: no other choice has an effect")
    if "residual" in spec:
        fields(f"{where}, residual", spec["residual"], *RESIDUAL)
        if action in ("rate", "turn", "divert"):
            refuse(where, f'"{action}" lets the connection go on, so nothing can outlast it: no residual')
    if "every" in spec:
        fields(f"{where}, every", spec["every"], *EVERY)
        if spec["every"]["seconds"] > spec["every"]["of"]:
            refuse(where, "every: more seconds than there are")


def check(policy):
    """Refuses what the box cannot do.

    Raises ValueError, in words that name the rule."""
    fields("the policy", policy, {"mode": text, "rules": lambda value: None if isinstance(value, list) else "is no list"},
           {"about": text, "source": text, "seed": number(0), "fragments": one_of("pass", "drop"), "hello": lambda _: None})
    hello = policy.get("hello", {})
    fields("hello", hello, {}, HELLO)
    if hello.get("reassemble") and set(hello) & {"partial", "packets", "gives_up_over"}:
        refuse("hello", "partial, packets and gives_up_over have no effect on a box that joins segments")
    if hello.get("records") and not hello.get("reassemble"):
        refuse("hello", "records are joined only with reassemble")
    if "gives_up_over" in hello and hello.get("packets", 1) < 2:
        refuse("hello", "gives_up_over has no effect on a box that reads one packet")
    names = set()
    for place, spec in enumerate(policy["rules"]):
        name = spec.get("name") if isinstance(spec, dict) else None
        where = f"rule {name if isinstance(name, str) else place + 1}"
        rule(where, spec)
        if spec["name"] in names:
            refuse(where, "two rules have this name, by which chance and the log know them")
        names.add(spec["name"])
