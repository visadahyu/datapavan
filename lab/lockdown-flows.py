#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Sums up an emulator's capture by the windows of a lockdown boot (lab/run.sh, M4: ADR 0048's lockdown amendment).

    python3 -I lab/lockdown-flows.py CAPTURE.pcap LOCKDOWN.txt > lockdown-flows.txt
    python3 -I lab/lockdown-flows.py --self-test

LOCKDOWN.txt is the boot's facts: its "<label> window edge=open|close host=<ms>" lines give each window's edges on
the host's clock, the capture's, and its "check-urls hosts=" line the hosts of the connectivity check's URLs that the
device printed. Only packets inside a window are read: the set-up gap (lockdown set, the tunnel not yet up) and every
other moment outside the windows are never summed or printed. A window with no close ends where the next one opens, or,
the last, at the capture's end, and says closed=no; lab/run.sh closes p1 itself at its last read with the tunnel up,
with the reason (cut=) when it was cut there (M4's review, M-1, minor 3).

The capture's clock is checked against the host's before any window is read (the smoke runs of 2026-12-15: the
emulator's dump was off the host's clock by the host's offset from UTC, and no packet fell in a window). The first frame that
holds the probe's p0 payload ("gaps-lockdown p0") is set against the facts' "p0 event what=payloads host=<ms>": their
difference, less a whole number of quarter hours (a time zone's step, at most 14 hours) by which the capture is then
shifted, must be within 15 s (enough to tell the step; GapsLockdown's control, the review's minor 11, then asks 5 s of
the aligned flows). Without that event or that frame, or with a larger difference, the boot's capture is refused: no
window and no flow is printed, only the clock's line, so that nothing is ever read on a clock not checked. Neither the
shift's size nor a refused offset is printed, only the remainder within the step.

Each packet, IPv4 and IPv6, over Ethernet (the emulator's capture) or raw IP, belongs to a flow: its protocol, its two
ends and ports, the side that began it ("dir": the side of a TCP SYN in the window, else of its first packet in the
window), the payload bytes the phone sent on it ("sent", by which a flow begun before the window is still judged), and
the name it carries: a DNS question (UDP or TCP to or from port 53), a TLS ClientHello's server name, or an HTTP
request's Host. Port 853 (DNS over TLS or QUIC) is kind dns-encrypted, a lookup whose name cannot be read. A raw-IP
capture that holds IPv6 is refused: without Ethernet addresses the phone's IPv6 side cannot be told.
An ICMP error the phone sends (IPv4 types 3, 4, 5, 11, 12; ICMPv6 1 to 4) is counted with the flow it answers, found by
the packet it quotes. The phone's own addresses are those of the emulator's network (10.0.2.0/24, but the host at .2
and its DNS at .3) and every address its Ethernet address sends from.

What it prints has no address, only classes, ports and names a reader may see:
  lockdown-flows link=<ethernet|raw> windows=<names|none>
  clock answer=checked source=p0-marker shifted=<yes|no> residual=<ms>   or   clock answer=refused why=<reason>
  window name=<w> open=<ms> close=<ms> closed=<yes|no> cut=<reason|-> packets=<n> bytes=<n> arp=<n> ipv6_global=<yes|no>
  flow window=<w> proto=<tcp|udp|icmp|icmpv6|igmp|ip-<n>> family=<4|6> dir=<out|in> sent=<n> lport=<n|-> rport=<n|->
       peer=<lab-server|network-dns|network|link|other> kind=<dns|dns-encrypted|tls|http|quic|dhcp|nd|icmp|-> name=<n>
       marker=<probe|-> packets=<n> bytes=<n> replies=<n> first=<ms> last=<ms>
  (one line per flow) where name is "check:<host>" for a host of the check's URLs (the device's, and AOSP's defaults,
  NetworkStack's res/values/config.xml at android10-release to android17-release: connectivitycheck.gstatic.com,
  www.google.com, play.googleapis.com), "probe:<name>" for a name under .gaps.example (the lab's), "reserved:<name>"
  for another name reserved for testing (RFC 2606), "other" for any other name, "-" for none; marker=probe when a packet
  holds the probe's marker (its payloads' "gaps-lockdown" or a DNS name under .gaps.example). Ports and sizes are the
  flow's own; "replies" counts the ICMP errors the phone sent for it.
"""
import ipaddress
import re
import struct
import sys
from collections import OrderedDict

CHECK_DEFAULTS = ("connectivitycheck.gstatic.com", "www.google.com", "play.googleapis.com")
MARKERS = (b"gaps-lockdown", b"\x04gaps\x07example\x00")
P0_MARKER = b"gaps-lockdown p0"
ZONE_STEP_MS = 15 * 60 * 1000
MAX_SHIFT_MS = 14 * 3600 * 1000
CLOCK_TOLERANCE_MS = 15 * 1000
RESERVED = re.compile(r"(^|\.)(example|test|invalid|localhost)$|(^|\.)example\.(com|net|org)$")
HOST_IP4 = "10.0.2.2"
DNS_IP4 = "10.0.2.3"
NETWORK4 = ipaddress.ip_network("10.0.2.0/24")
ICMP4_ERRORS = {3, 4, 5, 11, 12}
ICMP6_ERRORS = {1, 2, 3, 4}
ND6 = {133, 134, 135, 136, 137}


def windows_of(text):
    """The windows (name, open ms, close ms or None, the cut's reason or "-") in their order, and the check's hosts,
    from LOCKDOWN.txt's lines."""
    opened = OrderedDict()
    closed = {}
    cut = {}
    hosts = set(CHECK_DEFAULTS)
    for line in text.splitlines():
        f = line.split()
        if len(f) >= 3 and f[1] == "window":
            keys = dict(w.split("=", 1) for w in f[2:] if "=" in w)
            if keys.get("host", "").isdigit():
                if keys.get("edge") == "open":
                    opened.setdefault(f[0], int(keys["host"]))
                elif keys.get("edge") == "close":
                    closed[f[0]] = int(keys["host"])
                    cut[f[0]] = keys.get("cut", "-")
        elif len(f) >= 3 and f[1] == "check-urls":
            for w in f[2:]:
                if w.startswith("hosts=") and w != "hosts=none":
                    hosts.update(h for h in w[6:].split(",") if h)
    return [(name, start, closed.get(name), cut.get(name, "-")) for name, start in opened.items()], hosts


def clock_of(frames, facts):
    """The capture's clock against the host's: (shift ms, residual ms, None), the shift to add to every frame's time,
    or (None, None, why) where it cannot be checked. The residual is the host's p0 payloads event less the first p0
    marker's time once shifted; the shift is a whole number of quarter hours, at most 14 hours."""
    event = None
    for line in facts.splitlines():
        f = line.split()
        if len(f) >= 3 and f[0] == "p0" and f[1] == "event":
            keys = dict(w.split("=", 1) for w in f[2:] if "=" in w)
            if keys.get("what") == "payloads" and keys.get("host", "").isdigit():
                event = int(keys["host"])
                break
    if event is None:
        return None, None, "no-p0-payloads-event"
    marker = next((t for t, _, frame in frames if P0_MARKER in frame), None)
    if marker is None:
        return None, None, "no-p0-marker"
    offset = event - marker
    shift = round(offset / ZONE_STEP_MS) * ZONE_STEP_MS
    residual = offset - shift
    # Never the offset itself in the reason: with the shift, it would say the machine's zone (the review of 2026-12-17).
    if abs(shift) > MAX_SHIFT_MS:
        return None, None, "shift-beyond-14h"
    if abs(residual) > CLOCK_TOLERANCE_MS:
        return None, None, f"residual={residual}"
    return shift, residual, None


def packets(data):
    """(time ms, link type, frame) for each record of a pcap (micro- or nanosecond, either byte order)."""
    magic = data[:4]
    if magic in (b"\xd4\xc3\xb2\xa1", b"\x4d\x3c\xb2\xa1"):
        endian = "<"
    elif magic in (b"\xa1\xb2\xc3\xd4", b"\xa1\xb2\x3c\x4d"):
        endian = ">"
    else:
        raise ValueError("not a pcap")
    nano = magic in (b"\x4d\x3c\xb2\xa1", b"\xa1\xb2\x3c\x4d")
    link = struct.unpack(endian + "I", data[20:24])[0]
    at = 24
    while at + 16 <= len(data):
        sec, frac, caplen, _ = struct.unpack(endian + "4I", data[at:at + 16])
        frame = data[at + 16:at + 16 + caplen]
        at += 16 + caplen
        yield sec * 1000 + (frac // 1_000_000 if nano else frac // 1000), link, frame


def ip_of(link, frame):
    """(source MAC or None, ethertype, IP packet) of a frame; ethertype 0x0806 for ARP."""
    if link == 1:
        if len(frame) < 14:
            return None, None, b""
        kind = frame[12:14]
        body = frame[14:]
        if kind == b"\x81\x00" and len(frame) >= 18:
            kind, body = frame[16:18], frame[18:]
        return frame[6:12], struct.unpack("!H", kind)[0], body
    if link in (101, 12, 14):
        version = frame[0] >> 4 if frame else 0
        return None, 0x0800 if version == 4 else 0x86DD if version == 6 else None, frame
    return None, None, b""


def parse_ip(packet):
    """family, protocol, source, destination, payload, length of an IP packet; None for one that cannot be read."""
    if len(packet) >= 20 and packet[0] >> 4 == 4:
        header = (packet[0] & 15) * 4
        length = struct.unpack("!H", packet[2:4])[0] or len(packet)
        return 4, packet[9], ipaddress.ip_address(packet[12:16]), ipaddress.ip_address(packet[16:20]), packet[header:length], length
    if len(packet) >= 40 and packet[0] >> 4 == 6:
        nxt, at = packet[6], 40
        # The extension headers that may stand before the transport's: hop-by-hop, routing, destination options.
        while nxt in (0, 43, 60) and at + 8 <= len(packet):
            nxt, at = packet[at], at + (packet[at + 1] + 1) * 8
        if nxt == 44 and at + 8 <= len(packet):
            nxt, at = packet[at], at + 8
        length = 40 + struct.unpack("!H", packet[4:6])[0]
        return 6, nxt, ipaddress.ip_address(packet[8:24]), ipaddress.ip_address(packet[24:40]), packet[at:length], length
    return None


def ports(proto, payload):
    if proto in (6, 17) and len(payload) >= 4:
        return struct.unpack("!HH", payload[:4])
    return None, None


def transport_data(proto, payload):
    if proto == 17:
        return payload[8:]
    if proto == 6 and len(payload) >= 20:
        return payload[(payload[12] >> 4) * 4:]
    return b""


def dns_name(data):
    """The question's name of a DNS message, or None."""
    if len(data) < 17 or struct.unpack("!H", data[4:6])[0] < 1:
        return None
    at, labels = 12, []
    while at < len(data):
        n = data[at]
        if n == 0:
            return ".".join(labels).lower() if labels else None
        if n > 63 or at + 1 + n > len(data):
            return None
        labels.append(data[at + 1:at + 1 + n].decode("ascii", "replace"))
        at += 1 + n
    return None


def sni(data):
    """The server name of a TLS ClientHello, or None."""
    try:
        if len(data) < 9 or data[0] != 0x16 or data[5] != 0x01:
            return None
        at = 9 + 2 + 32
        at += 1 + data[at]
        at += 2 + struct.unpack("!H", data[at:at + 2])[0]
        at += 1 + data[at]
        end = at + 2 + struct.unpack("!H", data[at:at + 2])[0]
        at += 2
        while at + 4 <= min(end, len(data)):
            kind, size = struct.unpack("!HH", data[at:at + 4])
            if kind == 0 and size >= 5:
                length = struct.unpack("!H", data[at + 7:at + 9])[0]
                return data[at + 9:at + 9 + length].decode("ascii", "replace").lower()
            at += 4 + size
    except (IndexError, struct.error):
        return None
    return None


def http_host(data):
    if not re.match(rb"(GET|POST|HEAD|PUT|OPTIONS|CONNECT|DELETE|PATCH) ", data[:8]):
        return None
    m = re.search(rb"\r\n[Hh][Oo][Ss][Tt]:[ \t]*([^\r\n:]+)", data[:4096])
    return m.group(1).decode("ascii", "replace").strip().lower() if m else None


def peer_class(address):
    if address.version == 4:
        if str(address) == HOST_IP4:
            return "lab-server"
        if str(address) == DNS_IP4:
            return "network-dns"
        if address in NETWORK4:
            return "network"
        if address.is_multicast or address.is_link_local or address.is_unspecified or str(address) == "255.255.255.255":
            return "link"
        return "other"
    if address.is_multicast or address.is_link_local or address.is_unspecified:
        return "link"
    if address.is_site_local:
        return "network"
    return "other"


def name_class(name, hosts):
    if not name:
        return "-"
    if name.endswith(".gaps.example") or name == "gaps.example":
        return "probe:" + name
    if name in hosts:
        return "check:" + name
    if RESERVED.search(name) and re.fullmatch(r"[a-z0-9.-]+", name):
        return "reserved:" + name
    return "other"


PROTOS = {6: "tcp", 17: "udp", 1: "icmp", 58: "icmpv6", 2: "igmp"}


def summarise(data, facts):
    windows, hosts = windows_of(facts)
    frames = list(packets(data))
    link_name = "ethernet" if frames and frames[0][1] == 1 else "raw"
    # A raw-IP capture has no Ethernet address, by which the phone's IPv6 side is known: refused when it holds IPv6
    # (the review's minor 2). The emulator's own capture is Ethernet.
    if frames and frames[0][1] != 1 and any(f[:1] and f[0] >> 4 == 6 for _, _, f in frames):
        raise ValueError("a raw-IP capture that holds IPv6: the phone's IPv6 side cannot be told")
    shift, residual, why = clock_of(frames, facts)
    if why is not None:
        return [f"lockdown-flows link={link_name} windows=none", f"clock answer=refused why={why}"]
    frames = [(t + shift, link, frame) for t, link, frame in frames]
    end = max((t for t, _, _ in frames), default=0)
    # A window with no close ends where the next one opens, or at the capture's end for the last (M4's review, minor 3);
    # lab/run.sh closes p1 itself, at its last read with the tunnel up, whatever happens (M-1).
    spans = []
    for i, (name, start, close, _) in enumerate(windows):
        if close is None:
            close_at = windows[i + 1][1] if i + 1 < len(windows) else end + 1
        else:
            close_at = close
        spans.append((name, start, close_at, close is not None))
    cuts = {name: why for name, _, _, why in windows}

    # The phone's Ethernet address: the one that sends from its IPv4 address on the emulator's network.
    macs = {}
    mine4 = set()
    for _, link, frame in frames:
        mac, kind, body = ip_of(link, frame)
        if kind == 0x0800:
            p = parse_ip(body)
            if p and p[2] in NETWORK4 and str(p[2]) not in (HOST_IP4, DNS_IP4) and not str(p[2]).endswith(".255"):
                mine4.add(p[2])
                if mac:
                    macs[mac] = macs.get(mac, 0) + 1
    mymac = max(macs, key=macs.get) if macs else None

    def mine(mac, address):
        return address in mine4 or (mymac is not None and mac == mymac)

    stats = OrderedDict((name, {"packets": 0, "bytes": 0, "arp": 0, "v6": False}) for name, _, _, _ in spans)
    flows = OrderedDict()
    for t, link, frame in frames:
        window = next((name for name, start, close, _ in spans if start <= t < close), None)
        if window is None:
            continue
        mac, kind, body = ip_of(link, frame)
        s = stats[window]
        if kind == 0x0806:
            s["arp"] += 1
            continue
        p = parse_ip(body) if kind in (0x0800, 0x86DD) else None
        if p is None:
            continue
        family, proto, src, dst, payload, length = p
        s["packets"] += 1
        s["bytes"] += length
        out = mine(mac, src)
        local, remote = (src, dst) if out else (dst, src)
        sport, dport = ports(proto, payload)
        lport, rport = (sport, dport) if out else (dport, sport)
        if family == 6 and out and peer_class(remote) not in ("link",):
            s["v6"] = True
        # An ICMP error the phone sends: counted with the flow it quotes.
        icmp_type = payload[0] if proto in (1, 58) and payload else None
        if out and icmp_type is not None and ((proto == 1 and icmp_type in ICMP4_ERRORS) or (proto == 58 and icmp_type in ICMP6_ERRORS)):
            quoted = parse_ip(payload[8:] + b"\0" * 64)
            if quoted:
                qf, qp, qs, qd, qpay, _ = quoted
                qs_port, qd_port = ports(qp, qpay)
                # The quoted packet came to the phone: its source is the flow's remote end.
                key = (window, qp, qd, qs, qd_port, qs_port)
                if key in flows:
                    flows[key]["replies"] += 1
                    flows[key]["packets"] += 1
                    flows[key]["bytes"] += length
                    continue
        key = (window, proto, local, remote, lport, rport)
        flow = flows.get(key)
        if flow is None:
            kind_word = "-"
            if proto in (6, 17) and 53 in (lport, rport):
                kind_word = "dns"
            elif proto in (6, 17) and 853 in (lport, rport):
                # DNS over TLS or over QUIC: a lookup whose name cannot be read (the review's M-2).
                kind_word = "dns-encrypted"
            elif proto == 17 and {lport, rport} & {67, 68, 546, 547}:
                kind_word = "dhcp"
            elif proto == 17 and 443 in (rport, lport):
                kind_word = "quic"
            elif proto == 58 and icmp_type in ND6:
                kind_word = "nd"
            elif proto in (1, 58):
                kind_word = "icmp"
            flow = flows[key] = {"window": window, "proto": PROTOS.get(proto, f"ip-{proto}"), "family": family,
                                 "dir": "out" if out else "in", "lport": lport, "rport": rport,
                                 "peer": peer_class(remote), "kind": kind_word, "name": None, "marker": False,
                                 "packets": 0, "bytes": 0, "replies": 0, "first": t, "last": t, "syn": None, "sent": 0}
            if kind_word == "dhcp" or (kind_word == "nd") or proto == 2:
                flow["peer"] = "link"
        flow["packets"] += 1
        flow["bytes"] += length
        flow["last"] = t
        data_bytes = transport_data(proto, payload)
        # Who began the flow: the side of a TCP SYN (no ACK) in the window, else the first packet's; and what the phone
        # sent of payload, by which a flow begun before the window is still judged (the review's minor 1).
        if proto == 6 and len(payload) >= 14 and payload[13] & 0x12 == 0x02 and flow["syn"] is None:
            flow["syn"] = "out" if out else "in"
        if out:
            flow["sent"] += len(data_bytes) if proto in (6, 17) else len(payload)
        if any(m in data_bytes or m in payload for m in MARKERS):
            flow["marker"] = True
        if flow["name"] is None and data_bytes:
            if flow["kind"] == "dns":
                flow["name"] = dns_name(data_bytes[2:] if proto == 6 else data_bytes)
            elif proto == 6 and flow["kind"] == "-":
                found = sni(data_bytes)
                if found:
                    flow["name"], flow["kind"] = found, "tls"
                else:
                    found = http_host(data_bytes)
                    if found:
                        flow["name"], flow["kind"] = found, "http"
        if flow["name"] and flow["name"].endswith(".gaps.example"):
            flow["marker"] = True

    lines = [f"lockdown-flows link={link_name} windows={','.join(n for n, _, _, _ in spans) or 'none'}",
             f"clock answer=checked source=p0-marker shifted={'yes' if shift else 'no'} residual={residual}"]
    for name, start, close, was_closed in spans:
        s = stats[name]
        lines.append(f"window name={name} open={start} close={close if was_closed else '-'} closed={'yes' if was_closed else 'no'} "
                     f"cut={cuts.get(name, '-')} packets={s['packets']} bytes={s['bytes']} arp={s['arp']} ipv6_global={'yes' if s['v6'] else 'no'}")
    for f in sorted(flows.values(), key=lambda f: ([n for n, _, _, _ in spans].index(f["window"]), f["first"], f["proto"], str(f["lport"]), str(f["rport"]))):
        lines.append(f"flow window={f['window']} proto={f['proto']} family={f['family']} dir={f['syn'] or f['dir']} sent={f['sent']} "
                     f"lport={f['lport'] if f['lport'] is not None else '-'} rport={f['rport'] if f['rport'] is not None else '-'} "
                     f"peer={f['peer']} kind={f['kind']} name={name_class(f['name'], hosts)} marker={'probe' if f['marker'] else '-'} "
                     f"packets={f['packets']} bytes={f['bytes']} replies={f['replies']} first={f['first']} last={f['last']}")
    return lines


# --- the self-test: a capture built here, with no address of any real network in it ----------------------------------
def _ipv4(src, dst, proto, body):
    total = 20 + len(body)
    return struct.pack("!BBHHHBBH4s4s", 0x45, 0, total, 0, 0, 64, proto, 0, ipaddress.ip_address(src).packed,
                       ipaddress.ip_address(dst).packed) + body


def _ipv6(src, dst, proto, body):
    return struct.pack("!IHBB16s16s", 0x60000000, len(body), proto, 64, ipaddress.ip_address(src).packed,
                       ipaddress.ip_address(dst).packed) + body


def _udp(sport, dport, data):
    return struct.pack("!HHHH", sport, dport, 8 + len(data), 0) + data


def _tcp(sport, dport, data, flags=0x18):
    return struct.pack("!HHIIBBHHH", sport, dport, 1, 1, 5 << 4, flags, 1024, 0, 0) + data


def _dns(name):
    q = b"".join(bytes([len(p)]) + p.encode() for p in name.split(".")) + b"\0"
    return struct.pack("!6H", 1, 0x0100, 1, 0, 0, 0) + q + struct.pack("!HH", 1, 1)


def _hello(name):
    ext = struct.pack("!HHHBH", 0, len(name) + 5, len(name) + 3, 0, len(name)) + name.encode()
    body = b"\x03\x03" + b"\0" * 32 + b"\0" + b"\x00\x02\x13\x01" + b"\x01\x00" + struct.pack("!H", len(ext)) + ext
    hs = b"\x01" + struct.pack("!I", len(body))[1:] + body
    return b"\x16\x03\x01" + struct.pack("!H", len(hs)) + hs


PHONE_MAC = bytes.fromhex("525400123456")
NET_MAC = bytes.fromhex("52550a000202")


def _frame(t_ms, src_mac, dst_mac, kind, packet):
    frame = dst_mac + src_mac + struct.pack("!H", kind) + packet
    return struct.pack("<4I", t_ms // 1000, (t_ms % 1000) * 1000, len(frame), len(frame)) + frame


def self_test():
    failures = []
    phone, phone6 = "10.0.2.15", "fec0::5054:ff:fe12:3456"
    far, far6 = "192.0.2.10", "2001:db8::10"
    records = [
        # The set-up gap, outside every window: never read.
        _frame(500, PHONE_MAC, NET_MAC, 0x0800, _ipv4(phone, far, 17, _udp(40000, 53, _dns("gap.example.com")))),
        # idle: a lookup of another name, and ARP.
        _frame(1100, PHONE_MAC, NET_MAC, 0x0800, _ipv4(phone, "10.0.2.3", 17, _udp(40001, 53, _dns("android.clients.google.com")))),
        _frame(1150, PHONE_MAC, NET_MAC, 0x0806, b"\0" * 28),
        # p0: the probe's lookup, its UDP payload and TCP request; a check's lookup and its TLS and HTTP flows.
        _frame(2100, PHONE_MAC, NET_MAC, 0x0800, _ipv4(phone, "10.0.2.3", 17, _udp(40002, 53, _dns("p0-abc.lockdown.gaps.example")))),
        _frame(2110, PHONE_MAC, NET_MAC, 0x0800, _ipv4(phone, "10.0.2.2", 17, _udp(40003, 8796, b"gaps-lockdown p0"))),
        _frame(2120, PHONE_MAC, NET_MAC, 0x0800, _ipv4(phone, "10.0.2.2", 6, _tcp(40004, 8792, b"", 0x02))),
        _frame(2121, NET_MAC, PHONE_MAC, 0x0800, _ipv4("10.0.2.2", phone, 6, _tcp(8792, 40004, b"", 0x12))),
        _frame(2122, PHONE_MAC, NET_MAC, 0x0800, _ipv4(phone, "10.0.2.2", 6, _tcp(40004, 8792, b"GET /ping HTTP/1.0\r\nHost: p0-abc.lockdown.gaps.example\r\nUser-Agent: gaps-lockdown\r\n\r\n"))),
        _frame(2200, PHONE_MAC, NET_MAC, 0x0800, _ipv4(phone, "10.0.2.3", 17, _udp(40005, 53, _dns("connectivitycheck.gstatic.com")))),
        _frame(2210, PHONE_MAC, NET_MAC, 0x0800, _ipv4(phone, far, 6, _tcp(40006, 443, _hello("www.google.com")))),
        _frame(2220, PHONE_MAC, NET_MAC, 0x0800, _ipv4(phone, far, 6, _tcp(40007, 80, b"GET /generate_204 HTTP/1.1\r\nHost: connectivitycheck.gstatic.com\r\n\r\n"))),
        # p1: IPv6 router solicitation (the link's own), a lookup of another name over IPv6, and an ICMP error the phone
        # sends for a flow that came in.
        _frame(3100, PHONE_MAC, NET_MAC, 0x86DD, _ipv6("fe80::1", "ff02::2", 58, bytes([133, 0, 0, 0]) + b"\0" * 4)),
        _frame(3200, PHONE_MAC, NET_MAC, 0x86DD, _ipv6(phone6, far6, 17, _udp(40008, 53, _dns("time.android.com")))),
        _frame(3300, NET_MAC, PHONE_MAC, 0x0800, _ipv4(far, phone, 17, _udp(123, 40009, b"x" * 48))),
        _frame(3301, PHONE_MAC, NET_MAC, 0x0800, _ipv4(phone, far, 1, bytes([3, 3, 0, 0, 0, 0, 0, 0]) + _ipv4(far, phone, 17, _udp(123, 40009, b"x" * 48))[:28])),
        # DNS over TLS, with the server's name in its hello; a flow begun before the window, its first packet in it coming
        # in, the phone then sending; a SYN from outside answered.
        _frame(3400, PHONE_MAC, NET_MAC, 0x0800, _ipv4(phone, far, 6, _tcp(40030, 853, _hello("dns.google")))),
        _frame(3500, NET_MAC, PHONE_MAC, 0x0800, _ipv4(far, phone, 6, _tcp(443, 40031, b"", 0x10))),
        _frame(3501, PHONE_MAC, NET_MAC, 0x0800, _ipv4(phone, far, 6, _tcp(40031, 443, b"y" * 100))),
        _frame(3600, NET_MAC, PHONE_MAC, 0x0800, _ipv4(far, phone, 6, _tcp(40032, 8080, b"", 0x02))),
        _frame(3601, PHONE_MAC, NET_MAC, 0x0800, _ipv4(phone, far, 6, _tcp(8080, 40032, b"", 0x12))),
        # A packet in, then the phone's own SYN on the same ports: the phone began it (no payload sent yet).
        _frame(3700, NET_MAC, PHONE_MAC, 0x0800, _ipv4(far, phone, 6, _tcp(443, 40033, b"", 0x04))),
        _frame(3701, PHONE_MAC, NET_MAC, 0x0800, _ipv4(phone, far, 6, _tcp(40033, 443, b"", 0x02))),
        # After p1's close: never read.
        _frame(9000, PHONE_MAC, NET_MAC, 0x0800, _ipv4(phone, far, 17, _udp(40010, 53, _dns("after.example.org")))),
    ]
    pcap = struct.pack("<IHHiIII", 0xA1B2C3D4, 2, 4, 0, 0, 65535, 1) + b"".join(records)
    facts = "\n".join([
        "idle window edge=open host=1000 device=1 res=ms", "idle window edge=close host=2000 device=2 res=ms",
        "p0 window edge=open host=2000 device=2 res=ms", "p0 event what=payloads host=2100 device=2 res=ms",
        "p0 window edge=close host=3000 device=3 res=ms",
        "p1 window edge=open host=3000 device=3 res=ms", "p1 window edge=close host=4000 device=4 res=ms",
        "reads check-urls hosts=connectivitycheck.gstatic.com,www.google.com probes=3",
    ])
    out = summarise(pcap, facts)
    text = "\n".join(out)

    def want(fragment, why):
        if fragment not in text:
            failures.append(f"{why}: no line holds <{fragment}>")

    want("lockdown-flows link=ethernet windows=idle,p0,p1", "the windows")
    want("clock answer=checked source=p0-marker shifted=no residual=-10", "the capture's clock checked by the p0 marker")
    want("window name=idle open=1000 close=2000 closed=yes cut=- packets=1 bytes=", "idle's window")
    want(" arp=1 ", "ARP counted")
    want("window name=p1 open=3000 close=4000 closed=yes cut=- packets=11", "p1's packets")
    want("ipv6_global=yes", "IPv6 seen in p1")
    want("flow window=idle proto=udp family=4 dir=out sent=44 lport=40001 rport=53 peer=network-dns kind=dns name=other marker=-", "idle's lookup")
    want("rport=53 peer=network-dns kind=dns name=probe:p0-abc.lockdown.gaps.example marker=probe", "the probe's lookup")
    want("lport=40003 rport=8796 peer=lab-server kind=- name=- marker=probe", "the probe's UDP payload")
    want("lport=40004 rport=8792 peer=lab-server kind=http name=probe:p0-abc.lockdown.gaps.example marker=probe packets=3", "the probe's TCP")
    want("name=check:connectivitycheck.gstatic.com marker=-", "the check's lookup")
    want("rport=443 peer=other kind=tls name=check:www.google.com", "the check's TLS")
    want("rport=80 peer=other kind=http name=check:connectivitycheck.gstatic.com", "the check's HTTP")
    want("proto=icmpv6 family=6 dir=out sent=8 lport=- rport=- peer=link kind=nd", "the router solicitation is the link's")
    want("family=6 dir=out sent=34 lport=40008 rport=53 peer=other kind=dns name=other", "an IPv6 lookup")
    want("proto=udp family=4 dir=in sent=0 lport=40009 rport=123 peer=other kind=- name=- marker=- packets=2 bytes=", "the flow in")
    # DNS over TLS: a lookup whose name cannot be read, never "tls" with its server's name (the review's M-2).
    want("proto=tcp family=4 dir=out sent=", "a flow out")
    want("lport=40030 rport=853 peer=other kind=dns-encrypted name=- marker=-", "DNS over TLS")
    # A flow whose first packet in the window comes in but on which the phone sends: its payload counted (minor 1).
    want("dir=in sent=100 lport=40031 rport=443 peer=other", "a flow begun before the window, the phone sending in it")
    # A SYN from outside: begun outside, the phone sending nothing.
    want("dir=in sent=0 lport=8080 rport=40032 peer=other", "a SYN from outside")
    want("dir=out sent=0 lport=40033 rport=443 peer=other", "the phone's SYN after a packet in")
    want(" replies=1 ", "the ICMP error with the flow it answers")
    for word in ("gap.example.com", "after.example.org", "192.0.2.10", "10.0.2.15", "2001:db8", "fec0:", "android.clients.google.com", "time.android.com", "dns.google"):
        if word in text:
            failures.append(f"the summary holds <{word}>, which it must never print")
    # A window that never closed runs to the capture's end.
    payloads = "p0 event what=payloads host=2100 device=2 res=ms\n"
    unclosed = "\n".join(summarise(pcap, payloads + "p1 window edge=open host=3000 device=3 res=ms"))
    if "window name=p1 open=3000 close=- closed=no cut=- packets=12" not in unclosed:
        failures.append("an unclosed last window does not run to the capture's end:\n" + unclosed)
    # An unclosed window ends where the next opens (minor 3): p1's packets never count in p0.
    early = "\n".join(summarise(pcap, payloads + "p0 window edge=open host=2000 device=2 res=ms\np1 window edge=open host=3000 device=3 res=ms\n"
                                       "p1 window edge=close host=4000 device=4 res=ms cut=tunnel-down"))
    if "window name=p0 open=2000 close=- closed=no cut=- packets=8 " not in early or "window name=p1 open=3000 close=4000 closed=yes cut=tunnel-down packets=11" not in early:
        failures.append("an unclosed window ran past the next one's open, or a cut was not printed:\n" + early)
    # The capture's clock (the smoke runs of 2026-12-15): a capture 5 hours behind the host's clock is shifted by the
    # whole zone step its p0 marker shows, and read as the same windows.
    ahead = re.sub(r"host=(\d+)", lambda m: f"host={int(m.group(1)) + 18_000_000}", facts)
    shifted = "\n".join(summarise(pcap, ahead))
    for fragment in ("clock answer=checked source=p0-marker shifted=yes residual=-10",
                     "window name=p1 open=18003000 close=18004000 closed=yes cut=- packets=11",
                     "rport=53 peer=network-dns kind=dns name=probe:p0-abc.lockdown.gaps.example marker=probe"):
        if fragment not in shifted:
            failures.append(f"a capture behind the host's clock: no line holds <{fragment}>:\n" + shifted)
    # Without the payloads event, without the p0 marker, or with a difference that is no zone step within 15 s, or a
    # step over 14 hours: refused, no window and no flow printed, and never the offset itself.
    no_marker = struct.pack("<IHHiIII", 0xA1B2C3D4, 2, 4, 0, 0, 65535, 1) + b"".join(r for r in records if P0_MARKER not in r)
    for case, capture, text_facts, why in (
            ("no payloads event", pcap, facts.replace("p0 event what=payloads", "p0 event what=quiet"), "no-p0-payloads-event"),
            ("no p0 marker", no_marker, facts, "no-p0-marker"),
            ("a difference of 20 s", pcap, facts.replace("what=payloads host=2100", "what=payloads host=22110"), "residual=20000"),
            ("a zone step and 20 s", pcap, facts.replace("what=payloads host=2100", "what=payloads host=18022110"), "residual=20000"),
            ("a step of 15 hours", pcap, facts.replace("what=payloads host=2100", "what=payloads host=54002110"), "shift-beyond-14h")):
        out = summarise(capture, text_facts)
        if out != ["lockdown-flows link=ethernet windows=none", f"clock answer=refused why={why}"]:
            failures.append(f"{case}: not refused as <{why}>:\n" + "\n".join(out))
    # A raw-IP capture that holds IPv6 is refused (minor 2).
    raw = struct.pack("<IHHiIII", 0xA1B2C3D4, 2, 4, 0, 0, 65535, 101)
    packet6 = _ipv6(phone6, far6, 17, _udp(1, 53, _dns("x.example")))
    raw += struct.pack("<4I", 3, 0, len(packet6), len(packet6)) + packet6
    try:
        summarise(raw, "p1 window edge=open host=0 device=0 res=ms")
        failures.append("a raw-IP capture with IPv6 was summed")
    except ValueError:
        pass
    for f in failures:
        print(f"lockdown-flows self-test: {f}", file=sys.stderr)
    if failures:
        print(text, file=sys.stderr)
        sys.exit(1)
    print("lockdown-flows self-test: the clock, windows, classes, names, markers, IPv6 and ICMP errors right, no address printed")


def main(args):
    if args == ["--self-test"]:
        self_test()
        return
    if len(args) != 2:
        print(__doc__, file=sys.stderr)
        sys.exit(2)
    with open(args[0], "rb") as f:
        data = f.read()
    with open(args[1], encoding="utf-8") as f:
        facts = f.read()
    try:
        lines = summarise(data, facts)
    except ValueError as e:
        print(f"lockdown-flows: refused: {e}", file=sys.stderr)
        sys.exit(1)
    for line in lines:
        print(line)


if __name__ == "__main__":
    main(sys.argv[1:])
