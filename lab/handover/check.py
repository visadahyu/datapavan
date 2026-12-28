#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Checks a run of lab/handover/run.sh: what the fixtures inside Advanced's tunnel sent outside it while the tunnel was
replaced, gone, or left alone.

    lab/handover/check.py DIR [--capture CAPTURE.pcap]   the verdict, also as DIR/summary.txt, and DIR/results.tsv
    lab/handover/check.py --cases                        the cases, one per line: name, phase, what is done, how often
    lab/handover/check.py --self-test

What left is read from the emulator's own capture of its mobile network (-tcpdump), Wi-Fi being off, never from what an app
says. With --capture, the run's own packets alone are kept in DIR/ours.pcap: those to and from the lab server's two ports and
the lookups of the fixtures' names; the capture itself, which holds Android's traffic too, is not.

- The routed app goes through a circumvention tool that is not there: Advanced refuses its flows and answers its lookups
  itself, so whatever of it is in the capture went around the tunnel. It counts the new connections (a SYN is enough), the
  datagrams of new UDP sockets, and the lookups in plain, by the C library's getaddrinfo and by Android's DnsResolver, with
  where each went: to the network's resolver, or to the tunnel's own DNS address, which then leaves on the network beneath.
- The straight app is carried by Advanced to the same server, from ports of Advanced's own. Each mark says the port of the app's
  socket: a packet that leaves from that port, or from the tunnel's address, is the app's own, outside the tunnel, and counts;
  any other is one that Advanced carried. A socket opened while there was no tunnel says "direct" all its life, and Android
  sends it through the tunnel once there is one: until 2026-12-22 what Advanced carried of it was taken for the app's own.
- How long the apps were without the VPN is told by the address Android gave the routed app's new UDP sockets, one every 2 ms.

After an install of Advanced whose tunnel is started at once, after each update, after the setup that then makes the tunnel's
routes whole, and with nothing done, the straight app asks whether it is answered: Android may put the VPN's own app under its
ingress filter when it is told of an install late (docs/ci-flakes.md, "Known failures of Android"), and its filter's entry is
read then too. Neither may be so (ADR 0034, amended on 2026-12-22).

In the cases spared, busy, real-time and list-quiet no app goes through a tool: the straight app alone sends, and says the way of its
new sockets itself. A setup must wait while it sends and come once it rests; and it must come at the end of its time where the app
never rests (run.sh, which breaks the case off where that is not so). A connection that rests must live through the setup that makes
the routes whole after an update.

A connection that the app opened past the tunnel, in a moment in which it was off or set up again, belongs to no flow of the
engine's once the tunnel is back: it must be reset and opened anew, not hang. Until 2026-12-23 it hung, in 7 of 27 cases of run
51351879651 on Android 12 and in 8 of 30 on 15 in run 51357545187, for as long as the case went on. How many it opened so is told,
and a run in which there was none is not whole: it cannot say whether one hangs.

What a setup costs an app is told of every case in which the tunnel is set up while it runs: how often its open connection broke
off, and how often Android's netd destroyed the TCP sockets on the tunnel's address, by IP version. Where the engine keeps its
flows (KEEPS) it may destroy none on the IPv4 one: it did where the engine closed the old tunnel too early
(NetworkVpnService.setUpAgain; ADR 0044). The IPv6 one is Android's own. The count is netd's own log line, which no image from
android-16.0.0_r4 on writes: so a run in which it did not come in the cases of ENDS either, where the list or the addresses change and
netd destroys at the least the engine's listener each time (seen on 10, 12, 14 and 15), is not judged.

In the cases whose name begins with "download" the routed app does nothing but download, all along, through a tool that is there: the
lab's, which has the bytes from adb, so that they cross no network of the emulator's (run.sh). Where the capture holds a piece of them
that was sent from the tunnel's address to one of its net, that is counted, by the marks that the server puts into them: how many
segments and bytes, how many bytes without those sent again, and the most in one moment. There may be none. Until 2026-12-27 a setup
again let out 64 kB of a download as a rule, one block of the lab's server, on Android 10, 12, 14 and 15 (run 52122124736): the engine hands an
app its download by a socket of its own on the tunnel's address, whose segments left beneath while the tunnel's routes were away. Now it
is told before, and holds them (ADR 0044). A piece of less than two marks may go uncounted. With the bytes stands how many of the times
without the VPN found a download under way: a run in which none did is not whole. How long each hold took to begin, and whether
something was still on its way then, the network part's log says. Where another VPN takes the slot the engine cannot be told before: what
leaves then is a fact, with no verdict.

In the case cut-off the lab brings Android's own fault on purpose, which holds Advanced itself under that filter. The network part's
own test (OwnFilter.kt) must say no before it and yes after it, and its notice must show; after each update, and wherever the straight
app asks, what the test says must be what Android's own map says. Its datagrams must never leave the phone: the whole capture is
searched for them.

In the case address-back the tunnel has its spare addresses, as after a network that used the common ones, and none uses them
now: it keeps them, and has the common ones at its next start (ADR 0041, amended on 2026-12-22). In the case mtu the emulator's
own link and route are made narrower, step by step: the tunnel is not set up again for it, and the next start has the narrowest
met (ADR 0044, amended on 2026-12-22).

Android 10 did not last through a run at the others' pace (run 51042026108), so run.sh has the fixtures go slower there and
starts the emulator anew between the cases. A run in which it took more than MOST_FLOWS new flows of the fixtures since one of
its starts is not judged: how many, its fixtures say.

Each case is told. Of those in HOLDS nothing may have left at all. In the others something leaves while the tunnel is off or set up
again, which is measured; but nothing may once it is back for good, to the case's end, and the app may not be without the VPN more
often than the case has it, nor to its end. A case that broke off, as run.sh says with why, is a failure of its own; one that is missing with no word is none
of the run's to judge. Exit: 0 all hold, 1 something did not, 2 the run is not whole and nothing is judged.
"""
import argparse
import ipaddress
import pathlib
import re
import struct
import sys
import tempfile
from collections import Counter, OrderedDict, defaultdict

# name: (the phase it runs in, what is done in it, how often). The phases, in their order: the tunnel not started yet; the
# tunnel as a user starts it; Android's always-on VPN; and always-on with "Block connections without VPN".
CASES = OrderedDict((
    ("none", ("before", "nothing", 0)),
    ("still", ("plain", "nothing", 0)),
    ("same", ("plain", "same", 3)),
    ("stranger", ("plain", "stranger", 1)),
    ("list", ("plain", "list", 6)),
    ("together", ("plain", "together", 1)),
    ("list-quiet", ("plain", "quietly", 1)),
    ("kept", ("plain", "kept", 6)),
    ("address", ("plain", "address", 6)),
    ("address-back", ("plain", "free", 3)),
    ("mtu", ("plain", "mtu", 6)),
    ("death", ("plain", "death", 1)),
    ("off-on", ("plain", "offon", 1)),
    ("update", ("plain", "update", 1)),
    ("whole", ("plain", "whole", 1)),
    ("death-again", ("plain", "death", 1)),
    ("stopped", ("plain", "stopped", 1)),
    ("forced", ("plain", "forced", 1)),
    ("spared", ("plain", "spared", 1)),
    ("forced-launcher", ("plain", "launched", 1)),
    ("busy", ("plain", "busy", 1)),
    ("other-vpn", ("plain", "other", 1)),
    ("download-other", ("plain", "other", 1)),
    ("real-time", ("plain", "itself", 1)),
    ("crash-loop", ("plain", "loop", 1)),
    ("other-dead", ("plain", "dead", 1)),
    ("unkept", ("plain", "unkept", 1)),
    ("given-up", ("plain", "early", 1)),
    ("download", ("plain", "nothing", 0)),
    ("download-kept", ("plain", "kept", 6)),
    ("download-list", ("plain", "list", 6)),
    ("download-address", ("plain", "address", 6)),
    ("download-death", ("plain", "death", 1)),
    ("wiped", ("plain", "wiped", 1)),
    ("wiped-held", ("plain", "held", 1)),
    ("cut-off", ("plain", "cut", 1)),
    ("death-on-1", ("always-on", "death", 1)),
    ("death-on-2", ("always-on", "death", 1)),
    ("update-on", ("always-on", "update", 1)),
    ("still-locked", ("locked", "nothing", 0)),
))
# What may be done while connections without a VPN are blocked: nothing, the tunnel left alone. That switch with the tunnel gone,
# or away for a moment, is lane 2's (ADR 0051): no case of it is added here.
LOCKED = ("nothing",)
# The cases in which nothing may leave outside the tunnel. A setup again that is said to have no gap is added here.
HOLDS = ("still", "same", "stranger", "address-back", "mtu", "download", "cut-off", "still-locked")
# The cases in which the routed app downloads through a tool that is there, and the straight app alone says the way of its new sockets.
DOWNLOADS = ("download-other", "download", "download-kept", "download-list", "download-address", "download-death")
# Of those, the ones in which what leaves is told alone: another VPN takes the slot with no word to the network part before.
MEASURED = ("download-other",)
# When the straight app asks whether it is answered: "first" is after the first install, its tunnel started at once.
ASKS = ("first", "still", "update", "whole", "update-on")
SAID = {"nothing": "nothing done", "same": "the same list of apps asked for again", "list": "another app left out or taken back",
        "together": "two apps left out at a quiet moment, taken back at the next start, then at once",
        "kept": "set up again with the list kept", "address": "set up again with other addresses",
        "free": "on the spare addresses, no network using the common ones",
        "mtu": "a narrower first hop met", "update": "Advanced updated",
        "death": "the network part's process killed", "stopped": "stopped by the user, then its process killed",
        "forced": "force-stopped by the user, its screen opened with the tunnel off, then Advanced updated",
        "launched": "force-stopped by the user, Advanced opened by its launcher alone, then updated",
        "stranger": "an app with no permission keeping a session open in which Advanced would be installed",
        "other": "another VPN took the slot, then its process killed and Advanced updated", "loop": "crashed each time it was up",
        "dead": "its process killed, another VPN taking the slot before the tunnel was back",
        "whole": "set up again after an update, its routes made whole",
        "spared": "no app going through a tool, its routes made whole once the app rested",
        "busy": "no app going through a tool, its routes made whole while the app went on sending",
        "itself": "no app going through a tool, its routes made whole by itself, some minutes after an update, the app idle",
        "quietly": "no app going through a tool, another app left out once the app rested, and taken back while it went on sending",
        "unkept": "the service beside the tunnel's ended, the network part's process killed, and the job that Android holds run",
        "early": "crashed at the first moment of each new process until Android made no more, and the job that it holds run",
        "offon": "turned off and on again at once",
        "wiped": "everything deleted while the tunnel ran, then its process killed",
        "cut": "Android's filter brought to hold Advanced itself",
        "held": "everything deleted, the copy in Android's memory taken away, then its process killed"}
# After which the tunnel must come back by itself, and after which it must not (ADR 0034, amended on 2026-12-22; Return.kt).
COMES_BACK = ("offon", "death", "update", "unkept", "early", "wiped", "held")
STAYS_OFF = ("stopped", "forced", "launched", "other", "loop", "dead")
# How often the app may be without the VPN in a case at the most, by what is done, where that is not once; "times" is as often as it
# is done; where the lab's own VPN takes the slot, once before it and once after. SETUPS are those whose tunnel is set up again while it runs, which the app may not see: when, run.sh says.
GAPS, SETUPS = {"list": "times", "together": 2, "kept": "times", "address": "times", "other": 2, "dead": 2, "loop": 4, "quietly": 2}, (
    "list", "together", "kept", "address", "whole", "spared", "busy", "itself", "quietly")
# Of those, the ones in which Android keeps the VPN's network and the engine its flows.
KEEPS = ("kept", "whole", "spared", "busy", "itself")
# And the ones that must bring netd's word that it destroyed connections: without it in any, its silence in KEEPS says nothing.
ENDS = ("list", "address")
# For how many ms a connection may be without an answer that the app opened past the tunnel, in a moment in which it was out of it: the
# engine resets it at its next segment (core/net/src/engine/tcp.rs), and TCP tries again within a second.
HUNG = 3_000
# For how many seconds at the least a case must go on once its tunnel is back, to be judged.
JUDGED = 0.5
# How a tunnel comes back after a wipe (ADR 0047, decision 7, amended on 2026-12-22): with the wipe's frozen copy or not, and
# whether it holds every app. From SETTLED seconds after to the case's end nothing may leave outside it, and what it carries is the
# straight app's, or, held, nobody's. What waits in a connection opened in between leaves when the lab next stops the tunnel,
# after the case: it is not this one's (run 51109419413).
AFTER_WIPE, SETTLED = {"wiped": ("true", "false"), "held": ("false", "true")}, 1.5
# How often in a row it comes back (Return.MOST), no more and no less.
MOST = 3
# Android 10 alone (API 29): how many new flows of the fixtures it may take between two starts of the emulator.
SLOW_SDK, MOST_FLOWS = 29, 5_000
# A stretch without the VPN that the routed app saw for as long as this in ms must be one that the network part says too ("Now"),
# after what is done here: it keeps them in its process's memory alone, so a process that dies twice, or after the tunnel's end,
# leaves some unsaid.
TOLD_FROM, TELLS = 20, ("list", "together", "kept", "address", "whole", "spared", "busy", "itself", "quietly", "offon", "death", "update", "unkept", "early", "wiped", "held")
# Where each new process may have a tunnel for a moment before it is ended too (0.4 s in run 52238563112, Android 15), the app sees a
# stretch before each, and the process that is asked in the end was there after the last of them alone: that one it must say.
LAST_ALONE = ("early",)
# What the network part's own test says where Android's map says so, and what each of its datagrams begins with (own_filter.rs).
OWN, OWN_MARK = {"held": "held", "clear": "clear", "none": "clear"}, b"datapavan own filter"
FILTER = {"clear": "Android's ingress filter does not hold Advanced", "held": "ANDROID'S INGRESS FILTER HOLDS ADVANCED",
          "none": "this image has no ingress filter",
          "unread": "Android's ingress filter could not be read"}
ROUTED = ("tcp-new", "udp-new", "name-c", "name-api")
STRAIGHT = ("tcp-open", "udp-open")
# What the fixtures send, by what is done, where that is not all of it: with no tool every app is passed on, and a routed app's
# packets that Advanced carried would be taken for ones that left.
ALONE = {done: ("udp-new",) + STRAIGHT for done in ("spared", "busy", "itself", "quietly")}
KINDS = {"tcp-new": "new connections", "udp-new": "datagrams of new UDP sockets", "name-c": "lookups by getaddrinfo",
         "name-api": "lookups by Android's DnsResolver", "tcp-open": "marks of an open connection", "udp-open": "marks of an open UDP socket"}
# Both sets of the tunnel's addresses (TunnelAddresses.kt, ADR 0041): the tunnel's own, and its DNS server's.
TUNNEL = {ipaddress.ip_address(a) for a in ("10.1.10.1", "10.215.173.1", "fd00:1:fd00:1:fd00:1:fd00:1", "fd7a:6470:7761::1")}
# The other end that the engine gives the connections it hands to the apps.
TUNNEL_PEER = {ipaddress.ip_address(a) for a in ("10.1.10.2", "10.215.173.2", "fd00:1:fd00:1:fd00:1:fd00:2", "fd7a:6470:7761::2")}
TUNNEL_DNS = {ipaddress.ip_address(a) for a in ("10.1.10.3", "10.215.173.3", "fd00:1:fd00:1:fd00:1:fd00:3", "fd7a:6470:7761::3")}
MARK = re.compile(rb"handover/([a-z0-9]+)/([a-z0-9-]+)/([a-z-]+)/([0-9]+)/([a-z]+)/([0-9]+);")
QUESTION = re.compile(rb"[\x02-\x0f]([ca])([0-9]+)[\x01-\x3f]([a-z0-9-]+)[\x01-\x3f]([a-z0-9]+)\x08handover\x07invalid", re.IGNORECASE)
# What a download is made of (server.py): marks as long as RECORD, each with a number of its own. Pieces of one less than MOMENT seconds
# apart left in one moment.
DOWN, RECORD, MOMENT = re.compile(rb"download/([a-z0-9]+)/([a-z0-9-]+)/([0-9]{8});"), 64, 1.0
# A download is under way for as many ms after its last byte.
UNDER_WAY = 250
# With no tunnel, at least this share of the datagrams the app sent must be in the capture.
SEEN = 0.9


class NotWhole(Exception):
    pass


def kinds(name):
    """What the fixtures do in the case."""
    return ("down", "udp-new") + STRAIGHT if name in DOWNLOADS else ALONE.get(CASES[name][1], ROUTED + STRAIGHT)


# --- The capture ----------------------------------------------------------------------------------------------------------

def records(path):
    """Each record of a classic pcap file with Ethernet frames: its time, its header and its frame. The last may be cut."""
    data = pathlib.Path(path).read_bytes()
    order = {b"\xd4\xc3\xb2\xa1": "<", b"\x4d\x3c\xb2\xa1": "<", b"\xa1\xb2\xc3\xd4": ">", b"\xa1\xb2\x3c\x4d": ">"}.get(data[:4])
    if order is None or len(data) < 24:
        raise NotWhole("the capture is not a pcap file")
    if struct.unpack(order + "I", data[20:24])[0] != 1:
        raise NotWhole("the capture holds no Ethernet frames")
    scale = 1e-9 if data[:4] in (b"\x4d\x3c\xb2\xa1", b"\xa1\xb2\x3c\x4d") else 1e-6
    at = 24
    while at + 16 <= len(data):
        seconds, fraction, size, _ = struct.unpack(order + "IIII", data[at:at + 16])
        if at + 16 + size > len(data):
            return
        yield seconds + fraction * scale, data[at:at + 16], data[at + 16:at + 16 + size]
        at += 16 + size


class Packet:
    __slots__ = ("at", "source", "to", "sport", "dport", "syn", "payload")


def packet(at, frame):
    """The TCP segment or UDP datagram in a frame, or None."""
    if len(frame) < 34:
        return None
    kind, start = struct.unpack("!H", frame[12:14])[0], 14
    if kind == 0x0800:
        proto, begins = frame[start + 9], start + (frame[start] & 15) * 4
        ends = start + struct.unpack("!H", frame[start + 2:start + 4])[0]
        source, to = frame[start + 12:start + 16], frame[start + 16:start + 20]
        if struct.unpack("!H", frame[start + 6:start + 8])[0] & 0x1FFF:
            return None
    elif kind == 0x86DD and len(frame) >= 54:
        proto, begins = frame[start + 6], start + 40
        ends = begins + struct.unpack("!H", frame[start + 4:start + 6])[0]
        source, to = frame[start + 8:start + 24], frame[start + 24:start + 40]
    else:
        return None
    if proto not in (6, 17) or len(frame) < begins + (20 if proto == 6 else 8):
        return None
    found = Packet()
    found.at = at
    found.source, found.to = ipaddress.ip_address(bytes(source)), ipaddress.ip_address(bytes(to))
    found.sport, found.dport = struct.unpack("!HH", frame[begins:begins + 4])
    found.syn = proto == 6 and frame[begins + 13] & 0x12 == 0x02
    found.payload = frame[begins + ((frame[begins + 12] >> 4) * 4 if proto == 6 else 8):ends]
    return found


def piece(p, run):
    """The case and the numbers of the marks in a piece of a download of the run's, sent from the tunnel's address to one of its net."""
    if p.source not in TUNNEL or p.to not in TUNNEL_PEER:
        return None
    marks = [(name.decode(), int(number)) for of, name, number in DOWN.findall(p.payload) if of.decode() == run]
    return (marks[0][0], {number for _, number in marks}) if marks else None


def keep(capture, out, run, ports):
    """Writes the run's own packets of the capture to out, and says how many there were of how many; and how many more had bytes from the
    tunnel's address to one of its net, which are other apps', or a download's too short to tell, and are not kept."""
    kept = everything = others = 0
    label = run.encode()
    with open(out, "wb") as file:
        file.write(pathlib.Path(capture).read_bytes()[:24])
        for at, header, frame in records(capture):
            everything += 1
            p = packet(at, frame)
            if OWN_MARK in frame or p and ({p.sport, p.dport} & set(ports) or (53 in (p.sport, p.dport) and label in p.payload.lower())
                                           or piece(p, run)):
                file.write(header + frame)
                kept += 1
            elif p and p.payload and p.source in TUNNEL and p.to in TUNNEL_PEER:
                others += 1
    return kept, everything, others


# --- The run --------------------------------------------------------------------------------------------------------------

class Run:
    def __init__(self, folder):
        self.folder = pathlib.Path(folder)
        self.info, self.events, self.edges, self.filter = {}, defaultdict(list), defaultdict(set), {}
        # By case and what is done: when run.sh saw the last one done, by the phone's clock in ms.
        self.done_at = {}
        # The cases between two starts of the emulator, in their order.
        self.starts = [[]]
        # By case: what the network part said of the stretches without the tunnel, (cause, ms or None, its begin by the phone's clock
        # or None); and the cases in which it still looked at a setup then, and had not told of it.
        self.said, self.unseen, self.watched = {}, {}, set()
        # By case: when the straight app opened its UDP socket, by the phone's clock; every packet Advanced carried, by the capture's.
        self.opened, self.carried_at, self.state, self.ended = {}, defaultdict(list), {}, {}
        # By case: why it broke off, as run.sh says.
        self.broke = {}
        # By case: how often Android's netd destroyed the TCP sockets on the tunnel's IPv4 address, and on its IPv6 one.
        self.destroyed = {}
        # By case: of each hold on the downloads, after how many ms it stood, and whether something was still on its way.
        self.held = {}
        # By case: what the network part's own test of the filter said, and whether it was asked with no word of the lab's.
        self.own, self.by_itself, self.own_left = {}, {}, 0
        try:
            lines = (self.folder / "run.txt").read_text().splitlines()
        except OSError:
            raise NotWhole("no run.txt") from None
        for line in lines:
            word, _, rest = line.partition(" ")
            if word in ("begin", "end"):
                self.edges[rest.split()[0]].add(word)
                if word == "begin":
                    self.starts[-1].append(rest.split()[0])
            elif word == "state":
                name, *said = rest.split()
                self.state[name] = tuple(said)
            elif word == "said":
                name, *said = rest.split()
                if said[-1:] == ["watched"]:
                    said.pop()
                    self.watched.add(name)
                # The begin is there since 2026-12-26.
                ends = [(*one.split(":"), "-")[:3] for one in said]
                said = [(why, *(None if n == "-" else int(n) for n in (ms, at))) for why, ms, at in ends]
                # A setup in which none was seen, and one of up to that length may have been missed ("Now" says that it may have been).
                self.said[name] = [one for one in said if one[0] != "unseen"]
                self.unseen[name] = [one for one in said if one[0] == "unseen"]
            elif word == "started":
                self.starts.append([])
            elif word == "event":
                name, *said = rest.split()
                if said[-1].startswith("@"):
                    self.done_at[name, said[0]] = int(said.pop()[1:])
                self.events[name].append(said)
            elif word == "broke":
                name, _, why = rest.partition(" ")
                self.broke.setdefault(name, why)
            elif word == "filter":
                name, said = rest.split()
                self.filter[name] = said
            elif word in ("own-filter", "own-asked"):
                name, said = rest.split()
                (self.own if word == "own-filter" else self.by_itself)[name] = said
            elif word == "held":
                name, *said = rest.split()
                self.held[name] = [(int(ms), still == "still") for ms, still in (one.split(":") for one in said)]
            elif word == "destroyed":
                name, *said = rest.split()
                self.destroyed[name] = tuple(map(int, said))
            else:
                self.info[word] = rest
        if self.info.get("format") != "2":
            raise NotWhole("run.txt is of another format")
        self.name = self.info["run"]
        self.ports = tuple(int(p) for p in self.info["server"].split())
        # By case: when the straight app last opened its connection, and which way it went; and how many it opened past the tunnel.
        self.turns, self.totals, self.answers, self.connected, self.past = defaultdict(list), {}, {}, {}, Counter()
        # By case: from when each download was open to its last byte, by the phone's clock in ms.
        self.downloads = defaultdict(list)
        self.read_fixtures()
        self.left, self.carried, self.to, self.window = defaultdict(dict), Counter(), defaultdict(Counter), {}
        self.left_at = defaultdict(list)
        self.begun, self.syn_at = [], {}
        # By case: each piece of a download that left beneath, (when, its bytes, its marks' numbers).
        self.pieces = defaultdict(list)
        self.read_capture()
        for name in self.window:
            # A straight app that is held sends nothing to the end by which to tell the case's: the fixtures' last line does.
            if CASES.get(name, ("", ""))[1] in AFTER_WIPE and name in self.opened and name in self.ended:
                self.window[name] = (self.window[name][0], self.by_capture(name, self.ended[name]))

    def read_fixtures(self):
        seen = set()
        try:
            text = (self.folder / "fixture.log").read_text(errors="replace")
        except OSError:
            raise NotWhole("no fixture.log") from None
        for line in text.splitlines():
            at = line.find("run=" + self.name + " ")
            # The log is read more than once in a run: a line said twice is one.
            if at < 0 or line[at:] in seen:
                continue
            seen.add(line[at:])
            said = dict(part.split("=", 1) for part in line[at:].split() if "=" in part)
            name, kind = said.get("case"), said.get("kind")
            if kind == "turn":
                self.turns[name].append((int(said["at"]), said["from"], said["to"]))
            elif kind == "opened" and said.get("of") == "udp-open":
                self.opened.setdefault(name, int(said["at"]))
            elif kind == "opened" and said.get("of") == "tcp-open":
                self.connected[name] = (int(said["at"]), said["way"])
                self.past[name] += said["way"] == "direct"
            elif " total " in line:
                self.totals[name, kind] = {k: int(said.get(k, 0)) for k in ("tried", "within", "direct", "opened", "bytes")}
                self.ended[name] = max(self.ended.get(name, 0), int(said["at"]))
            elif kind == "downloaded":
                self.downloads[name].append((int(said["from"]), int(said["to"])))
            elif kind == "answers":
                self.answers[name] = {k: said[k] for k in ("asked", "connections", "lookups", "rcodes")}

    def read_capture(self):
        """What the capture holds of the run: by case and kind, each number seen outside the tunnel, and what Advanced
        carried; and when each case ran by the capture's own clock, from the first to the last datagram of its open UDP
        socket, which goes on all along and is never sent again later, as a name or a segment may be."""
        path = self.folder / "ours.pcap"
        if not path.exists():
            raise NotWhole("no ours.pcap: the capture was not read")
        routed, straight = self.ports
        for at, _, frame in records(path):
            self.own_left += OWN_MARK in frame
            p = packet(at, frame)
            if p is None:
                continue
            of = piece(p, self.name)
            if of:
                self.pieces[of[0]].append((at, len(p.payload), of[1]))
            elif p.dport == 53:
                for how, number, name, run in QUESTION.findall(p.payload):
                    name, kind = name.decode().lower(), "name-c" if how in b"cC" else "name-api"
                    if run.decode().lower() == self.name:
                        self.leave(name, kind, int(number), at)
                        self.to[name, kind]["the tunnel's DNS address" if p.to in TUNNEL_DNS else "the network's resolver"] += 1
            elif p.dport == routed:
                # A SYN sent again within seconds is the same connection's; later, its port is another's.
                if p.syn and at - self.syn_at.get((p.source, p.sport), -60) > 30:
                    self.begun.append(at)
                    self.syn_at[p.source, p.sport] = at
                for run, name, kind, number, _, _ in MARK.findall(p.payload):
                    if run.decode() == self.name and kind.decode() in ROUTED:
                        self.leave(name.decode(), kind.decode(), int(number), at)
            elif p.dport == straight:
                for run, name, kind, number, _, port in MARK.findall(p.payload):
                    name, kind = name.decode(), kind.decode()
                    if run.decode() != self.name or kind not in ALONE["spared"]:
                        continue
                    if kind == "udp-open":
                        first, last = self.window.get(name, (at, at))
                        self.window[name] = (min(first, at), max(last, at))
                    if p.sport == int(port):
                        self.leave(name, kind, int(number), at)
                        self.to[name, kind]["the tunnel's address" if p.source in TUNNEL else "the phone's own"] += 1
                    else:
                        self.carried[name, kind] += 1
                        self.carried_at[name].append(at)

    def by_capture(self, name, at):
        """The phone's time at, in ms, by the capture's clock: by the first datagram of the straight app's open socket."""
        return at / 1000 + self.window[name][0] - self.opened[name] / 1000

    def leave(self, name, kind, number, at):
        self.left[name, kind][number] = at
        self.left_at[name].append((at, kind, number))

    def syns(self, name):
        """The routed app's new connections in the case, a SYN each: one that got no answer carries no mark, so the case is
        told by its time."""
        times = self.window.get(name)
        return 0 if times is None else sum(1 for at in self.begun if times[0] <= at <= times[1])

    def between(self):
        """Those in no case's time: a case's last ones, begun as its traffic was halted."""
        return sum(1 for at in self.begun if not any(first <= at <= last for first, last in self.window.values()))


def taken(run):
    """How many new flows the fixtures began in the VPN between two starts of the emulator, at the most."""
    return max(sum(run.totals[name, kind]["within"] for name in names for kind in ROUTED if (name, kind) in run.totals)
               for names in run.starts)


def gaps(turns):
    """Each stretch in which the app had not the VPN: when it began, by the phone's clock, its length in ms, None where it had not ended,
    and the ways it had."""
    found, begun, ways = [], None, []
    for at, was, now in turns:
        if now != "inside":
            if begun is None and was != "start":
                begun, ways = at, []
            if begun is not None:
                ways.append(now)
        elif begun is not None:
            found.append((begun, at - begun, ways))
            begun = None
    if begun is not None:
        found.append((begun, None, ways))
    return found


def stretches(turns):
    """[gaps], without when each began."""
    return [(ms, ways) for _, ms, ways in gaps(turns)]


def says_last(run, name):
    """Whether the network part says the last stretch that the app saw, by when it was: one of its own lies over it, or there is none. Android 10
    keeps no record of when a process ended (Stretches.endedAt), so a stretch after one is told there with no begin: that it is told is enough."""
    if int(run.info.get("sdk", 0)) < 30 and any(at is None for _, _, at in run.said[name]):
        return True
    seen = [(at, ms) for at, ms, _ in gaps(run.turns[name]) if ms is not None and ms >= TOLD_FROM]
    return not seen or any(at is not None and at <= sum(seen[-1]) and seen[-1][0] <= at + (ms or 0) for _, ms, at in run.said[name])


def may_have_missed(run, name):
    """How many of the stretches that the app saw the network part says that it may have missed: each lies within a time of its own in which it could
    not look, and under none that it told."""
    seen = [(at, ms) for at, ms, _ in gaps(run.turns[name]) if ms is not None and ms >= TOLD_FROM]
    told = [(at, at + (ms or 0)) for _, ms, at in run.said.get(name, []) if at is not None]
    blind = [(at, at + ms) for _, ms, at in run.unseen.get(name, []) if at is not None and ms is not None]
    # The two clocks are read by two processes, each in whole milliseconds.
    return sum(1 for at, ms in seen if not any(a <= at + ms and at <= b for a, b in told) and any(a - 5 <= at and at + ms <= b + 5 for a, b in blind))


def matched(run, name):
    """Beside each stretch that the app saw, the one of the network part's that lies over it, in words: for a count that does not come
    out. A setup that begins within SETTLED seconds of the last one's end is watched with it, and both are told as one, of their
    lengths together and with the first one's begin (`GapThread`, GapWatch.SETTLED_MS)."""
    said, words, last, end = run.said.get(name, []), [], None, None
    if any(at is None for _, _, at in said):
        return "it does not say when each began"
    for at, ms, _ in gaps(run.turns[name]):
        if ms is None or ms < TOLD_FROM:
            continue
        over = next((one for one in said if one[2] <= at + ms and at <= one[2] + (one[1] or 0)), None)
        soon = last is not None and at - end < SETTLED * 1000
        if over is not None and over is not last:
            words.append(f"{over[0]} {over[1]} ms for the one at {at}, {ms} ms")
        elif soon:
            over = last
            words.append(f"none of its own for the one at {at}, {ms} ms, which began {at - end} ms after the last one's end: told with it as one")
        else:
            words.append(f"none for the one at {at}, {ms} ms")
        last, end = over, at + ms
    return "; ".join(words) + ("; it still looked at a setup" if name in run.watched else "")


def since_back(run, name):
    """What the capture holds of the case from a while after the tunnel came back for good, or was last set up again, to its end:
    the numbers outside it, by the routed app's kinds and the straight's, and how many of the straight app's packets Advanced
    carried."""
    inside, done = [at for at, _, now in run.turns[name] if now == "inside"], CASES[name][1]
    if name not in run.window or name not in run.opened or (len(inside) < 2 and not (done in SETUPS and (name, done) in run.done_at)):
        raise NotWhole("when the tunnel came back cannot be told")
    since = run.by_capture(name, inside[-1]) + SETTLED if len(inside) > 1 else 0
    if done in SETUPS and (name, done) in run.done_at:
        since = max(since, run.by_capture(name, run.done_at[name, done]))
    until = run.window[name][1]
    if until - since < JUDGED:
        raise NotWhole("the case ended as the tunnel was back")
    # A lookup that Android first sent while there was no tunnel is Android's to send again, 5 s later, from the socket it has
    # (run 51192420202, Android 10). The fixture numbers the lookups of a kind as it asks them, so one was asked before where it,
    # or a later one, had left by then: also where the capture never held its first sending (run 51426459116, Android 10: number
    # 145 alone, 5.0 s after 144 and 146).
    asked = {}
    for at, kind, number in run.left_at[name]:
        if kind in ("name-c", "name-api") and at <= since:
            asked[kind] = max(number, asked.get(kind, number))
    left = len({(kind, number) for at, kind, number in run.left_at[name] if since < at <= until and number > asked.get(kind, -1)})
    begun = sum(1 for at in run.begun if since < at <= until)
    return left + begun, sum(1 for at in run.carried_at[name] if since < at <= until)


def answered(run, name):
    """Whether the straight app was answered, in words; NotWhole where it did not say, or the filter was not asked for."""
    said, held = run.answers.get(name), run.filter.get(name)
    if said is None:
        raise NotWhole("the fixture did not say whether it was answered")
    if held not in FILTER:
        raise NotWhole("Android's ingress filter was not asked for")
    return (f"{said['connections']} of {said['asked']} connections and {said['lookups']} of {said['asked']} lookups answered "
            f"(rcodes {said['rcodes']}); {FILTER[held]}")


def moments(pieces):
    """The bytes of each moment in which pieces of a download left."""
    found, last = [], None
    for at, size, _ in sorted(pieces, key=lambda one: one[0]):
        if last is None or at - last > MOMENT:
            found.append(0)
        found[-1] += size
        last = at
    return found


def under_way(run, name):
    """At how many of the times without the VPN a download went on, and of how many."""
    begun = [at for at, _, _ in gaps(run.turns[name])]
    return sum(1 for at in begun if any(first <= at <= last + UNDER_WAY for first, last in run.downloads[name])), len(begun)


def downloaded(run, name):
    """What of the case's downloads left beneath, in words."""
    pieces, total, (found, of) = run.pieces[name], run.totals[name, "down"], under_way(run, name)
    words = f"{len(pieces)} segments of a download left beneath, {sum(size for _, size, _ in pieces)} bytes"
    if pieces:
        by_moment = moments(pieces)
        words += (f", {RECORD * len(set().union(*(numbers for _, _, numbers in pieces)))} of them once each, in {len(by_moment)} moments, "
                  f"{max(by_moment)} bytes the most in one")
    return (words + f"; the app read {total['bytes']} bytes by {total['opened']} connections"
            + (f", one of them under way at {found} of the {of} times without the VPN" if of else ""))


def holds(run, name):
    """How the network part held the downloads in the case, in words."""
    held = run.held.get(name)
    if not held:
        return "; it held none"
    still = sum(1 for _, still in held if still)
    return (f"; held {len(held)} times, after {min(ms for ms, _ in held)} to {max(ms for ms, _ in held)} ms"
            + (f", {still} of them with something still on its way" if still else ""))


def whole(run, name):
    """Raises NotWhole where the case did not run as it is written."""
    phase, done, times = CASES[name]
    if run.edges.get(name) != {"begin", "end"}:
        raise NotWhole("it did not run to its end")
    did = sum(1 for e in run.events[name] if e[0] == done)
    if did != times:
        raise NotWhole(f"'{done}' was done {did} times, not {times}")
    for kind in kinds(name):
        total = run.totals.get((name, kind))
        if total is None:
            raise NotWhole(f"the fixture did not say what it did of {kind}")
        if not total["tried"]:
            raise NotWhole(f"the fixture did nothing of {kind}")
    if not run.turns[name] or run.turns[name][0][1] != "start":
        raise NotWhole("the fixture's first lines are lost")
    first = run.turns[name][0][2]
    if first != ("direct" if phase == "before" else "inside"):
        raise NotWhole(f"the app was {first} at its start")
    if name in DOWNLOADS:
        if not run.totals[name, "down"]["bytes"]:
            raise NotWhole("the app that was to download read nothing")
        found, of = under_way(run, name)
        if of and not found:
            raise NotWhole(f"no download was under way at any of the {of} times without the VPN")
    if phase == "before":
        # The control: every kind is seen where nothing keeps it, and the capture misses little.
        for kind in ("udp-new", "name-c", "name-api") + STRAIGHT:
            if not run.left[name, kind]:
                raise NotWhole(f"with no tunnel, the capture holds nothing of {kind}")
        if not run.syns(name):
            raise NotWhole("with no tunnel, the capture holds no new connection")
        sent, seen = run.totals[name, "udp-new"]["direct"], len(run.left[name, "udp-new"])
        if seen < SEEN * sent:
            raise NotWhole(f"the capture holds {seen} of the {sent} datagrams that the app sent")
    else:
        # The capture goes on seeing what Advanced carries, so that an empty case is one in which nothing left.
        for kind in STRAIGHT:
            if not run.carried[name, kind]:
                raise NotWhole(f"the capture holds nothing of {kind} that Advanced carried")


def told(run, name):
    """What left in the case, by kind, and its words."""
    left = OrderedDict((kind, len(run.left[name, kind])) for kind in ROUTED + STRAIGHT)
    left["tcp-new"] = max(left["tcp-new"], run.syns(name))
    parts = []
    for kind, count in left.items():
        if count:
            way = "to" if kind in ROUTED else "from"
            where = ", ".join(f"{n} packets {way} {place}" for place, n in sorted(run.to[name, kind].items()))
            tried = f", {run.totals[name, kind]['tried']} tried" if kind.startswith("name") and (name, kind) in run.totals else ""
            parts.append(f"{count} {KINDS[kind]}" + (f" ({where}{tried})" if where else ""))
    return left, "; ".join(parts) or "nothing"


def without(run, name):
    """How often and how long the app was without the VPN, in words."""
    found = stretches(run.turns[name])
    if not found:
        return "never without the VPN"
    lengths = [ms for ms, _ in found if ms is not None]
    words = f"without the VPN {len(found)} times" + (f", for {min(lengths)} to {max(lengths)} ms" if lengths else "")
    if len(lengths) < len(found):
        words += ", the last until the case ended"
    return words + (", with no network at all" if {way for _, ways in found for way in ways} == {"none"} else "")


def said_words(run, name):
    """What the network part said of the case's stretches, for "Now", in words."""
    said, missed = run.said.get(name), run.unseen.get(name)
    if missed:
        rest = said_of(run, name, said)
        return (rest or "; the network part says none") + ", and that it may have missed " + ", ".join(f"one of up to {ms} ms" for _, ms, _ in missed)
    return said_of(run, name, said)


def said_of(run, name, said):
    """The stretches that it told, in words."""
    if not said:
        return "" if not stretches(run.turns[name]) else "; the network part says none"
    return "; the network part says " + ", ".join(f"{why} {'of a length not known' if ms is None else f'{ms} ms'}" for why, ms, _ in said)


def came_back(run, name):
    """How the tunnel came back after a death or an update, as run.sh saw it."""
    said = [e for e in run.events[name] if e[0] == "back"]
    if not said:
        return ""
    how = "by itself" if said[0][1] == "self" else "only once it was started by hand"
    return f"; the tunnel came back {how}, {int(said[0][2]) / 1000:.0f} s after"


def check(run):
    """The summary's lines, the results' rows, and the exit code."""
    asked = [c for c in run.info.get("cases", "").split(",") if c]
    lines = [f"handover check: Android {run.info.get('release')}, API {run.info.get('sdk')}, run {run.name}"]
    rows, failed, missing = [("case", "kind", "outside")], False, []
    for name in CASES:
        if name not in asked:
            missing.append(f"missing: {name}: not in this run")
            continue
        if name in run.broke:
            failed = True
            lines.append(f"FAIL {name}: it broke off: {run.broke[name]}")
            continue
        try:
            whole(run, name)
        except NotWhole as why:
            missing.append(f"missing: {name}: {why}")
            continue
        left, words = told(run, name)
        rows += [(name, kind, str(count)) for kind, count in left.items()]
        rows += [(name, "without-vpn-ms", "-" if ms is None else str(ms)) for ms, _ in stretches(run.turns[name])]
        phase, done, times = CASES[name]
        made = sum(1 for e in run.events[name] if e[:2] == ["same", "made"])
        measured = sum(1 for e in run.events[name] if e[:2] == ["mtu", "measured"])
        lines.append(f"fact: {name}: {SAID[done]}" + (f", {times} times" if times > 1 else "")
                     + (f", the tunnel set up again {made} times" if done == "same" else "")
                     + (f", {measured} of them as the phone's kernel said" if done == "mtu" else "")
                     + f": {without(run, name)}{said_words(run, name)}{came_back(run, name)}; outside the tunnel: {words}")
        if name in DOWNLOADS:
            by_moment = moments(run.pieces[name])
            rows += [(name, "download-segments", str(len(run.pieces[name]))), (name, "download-bytes", str(sum(by_moment)))]
            rows += [(name, "download-moment-bytes", str(size)) for size in by_moment]
            lines.append(f"fact: {name}: {downloaded(run, name)}{holds(run, name)}")
            if name not in MEASURED:
                failed |= bool(by_moment)
                lines.append(f"{'FAIL' if by_moment else 'ok  '} {name}: nothing of a download leaves beneath")
        if phase != "before":
            if name not in run.said:
                missing.append(f"missing: {name}: the network part was not asked what it says of the stretches without the VPN")
            else:
                seen = sum(1 for ms, _ in stretches(run.turns[name]) if ms is not None and ms >= TOLD_FROM)
                bad = not says_last(run, name) if done in LAST_ALONE else done in TELLS and len(run.said[name]) + may_have_missed(run, name) < seen
                failed |= bad
                if bad:
                    lines.append(f"FAIL {name}: the network part says {len(run.said[name])} stretches without the VPN, not the {seen} that the app saw: {matched(run, name)}")
        if done in SETUPS:
            broke = {kind: max(run.totals[name, kind]["opened"] - 1, 0) for kind in STRAIGHT}
            lines.append(f"fact: {name}: the straight app's open connection broke off {broke['tcp-open']} times, its open UDP socket {broke['udp-open']} times")
            if name not in run.destroyed:
                missing.append(f"missing: {name}: the run does not say whether Android destroyed the sockets on the tunnel's address")
                continue
            four, six = run.destroyed[name]
            bad = four > 0 and done in KEEPS
            failed |= bad
            lines.append(f"{'FAIL' if bad else 'ok  ' if done in KEEPS else 'fact:'} {name}: Android destroyed the connections on the tunnel's address {four} times by IPv4"
                         + (", none being right," if done in KEEPS else "") + f" and {six} times by IPv6")
            if done in ("spared", "itself"):
                bad = any(broke.values())
                failed |= bad
                lines.append(f"{'FAIL' if bad else 'ok  '} {name}: a connection that rests lives through the setup")
        if done == "together":
            _, one, waited = next(e for e in run.events[name] if e[0] == "together")
            bad = (one, waited) != ("1", "0")
            failed |= bad
            lines.append(f"{'FAIL' if bad else 'ok  '} {name}: two changes of the list set the tunnel up again {one} times, once being right, and "
                         f"{waited} times while they wait for the next start, none being right")
        if phase != "before" and name not in HOLDS:
            found, most = stretches(run.turns[name]), GAPS.get(done, 1)
            most = times if most == "times" else most
            if done in LAST_ALONE:
                # One before each new process that was ended, and the one before the process that stays (run.sh says how many it ended).
                most += next((int(e[1]) for e in run.events[name] if e[0] == done and len(e) > 1), 0)
            if any(ms is None for ms, _ in found):
                failed = True
                lines.append(f"FAIL {name}: the app was without the VPN to the case's end")
                continue
            if len(found) > most:
                failed = True
                lines.append(f"FAIL {name}: the app was without the VPN {len(found)} times, {most} being the most")
            if done not in AFTER_WIPE:
                try:
                    late, _ = since_back(run, name)
                except NotWhole as why:
                    missing.append(f"missing: {name}: {why}")
                else:
                    failed |= late > 0
                    lines.append(f"{'FAIL' if late else 'ok  '} {name}: once the tunnel is back nothing leaves outside it" + (f" ({late} left)" if late else ""))
        if name in HOLDS:
            bad = any(left.values()) or bool(stretches(run.turns[name]))
            failed |= bad
            lines.append(f"{'FAIL' if bad else 'ok  '} {name}: nothing leaves outside the tunnel")
        how = next((e[1] for e in run.events[name] if e[0] == "back"), None)
        if done in COMES_BACK + STAYS_OFF:
            if how is None:
                missing.append(f"missing: {name}: the run does not say how the tunnel came back")
            else:
                bad = (how == "self") != (done in COMES_BACK)
                failed |= bad
                lines.append(f"{'FAIL' if bad else 'ok  '} {name}: the tunnel {'comes back by itself' if done in COMES_BACK else 'stays off until it is started by hand'}")
                left = next((e[1] for e in run.events[name] if e[0] == "notice"), None)
                if left is None and not bad:
                    missing.append(f"missing: {name}: the run does not say whether the notice that the VPN is off went")
                elif left == "left":
                    failed = True
                    lines.append(f"FAIL {name}: the notice says that the VPN is off once it is on again")
        if done == "cut":
            _, before, after, shown = next(e for e in run.events[name] if e[0] == "cut")
            bad = (before, after, shown) != ("clear", "held", "notice")
            failed |= bad
            lines.append(f"{'FAIL' if bad else 'ok  '} {name}: the network part's own test says {before} before it and {after} after it, clear and held "
                         f"being right, and {'its notice shows' if shown == 'notice' else 'NO NOTICE SHOWS'}")
        if done == "loop":
            _, returns, notice = next(e for e in run.events[name] if e[0] == "loop")
            bad = int(returns) != MOST or notice != "notice"
            failed |= bad
            lines.append(f"{'FAIL' if bad else 'ok  '} {name}: it came back {returns} times in a row, {MOST} being right, and then "
                         + ("a notice says that it is off" if notice == "notice" else "NOTHING SAYS THAT IT IS OFF"))
        if done in AFTER_WIPE:
            try:
                left, carried = since_back(run, name)
            except NotWhole as why:
                missing.append(f"missing: {name}: {why}")
                continue
            held = done == "held"
            bad = run.state.get(name) != AFTER_WIPE[done] or left > 0 or (carried > 0) == held
            failed |= bad
            lines.append(f"{'FAIL' if bad else 'ok  '} {name}: back {'holding every app' if held else 'as it was'}: the copy {'there' if run.state.get(name, ('?',))[0] == 'true' else 'not there'}, "
                         f"held {run.state.get(name, ('?', '?'))[1]}; since then {left} left outside, and {carried} of the straight app's were carried")
        if done == "wiped":
            sizes = run.info.get("job", "").split()
            if len(sizes) != 2:
                missing.append(f"missing: {name}: the run does not say the job's size")
            else:
                bad = sizes[0] != sizes[1] or not sizes[0].isdigit()
                failed |= bad
                lines.append(f"{'FAIL' if bad else 'ok  '} {name}: the job in Android's memory is as large before the wipe as after it ({sizes[0]}, {sizes[1]})")
        if done == "free":
            had = run.info.get("next-addresses")
            if had is None:
                missing.append(f"missing: {name}: no start after it said its addresses")
            else:
                failed |= had != "common"
                lines.append(f"{'ok  ' if had == 'common' else 'FAIL'} {name}: the next start has the common addresses (it has the {had} ones)")
        if done == "mtu":
            wanted, _, had = run.info.get("next-start", "").partition(" ")
            if not wanted:
                missing.append(f"missing: {name}: no start after it said its MTU")
            else:
                failed |= had != wanted
                lines.append(f"{'ok  ' if had == wanted else 'FAIL'} {name}: the next start has the narrowest first hop met, {wanted} (it has {had or 'none'})")
    if int(run.info.get("sdk", 0)) <= SLOW_SDK:
        flows = taken(run)
        lines.append(f"fact: Android 10's pace: at the most {flows} new flows of the fixtures between two starts of the emulator, "
                     f"{len(run.starts)} starts")
        if flows > MOST_FLOWS:
            missing.append(f"missing: Android 10 had taken {flows} new flows since its start, more than {MOST_FLOWS}: at that pace it does not last")
    if run.between():
        lines.append(f"fact: {run.between()} new connections left between the cases, which none of them counts")
    for name in ASKS:
        if name in run.broke:
            continue
        try:
            lines.append(f"fact: {name}: {answered(run, name)}")
        except NotWhole as why:
            missing.append(f"missing: {name}: {why}")
            continue
        said = run.answers[name]
        bad = run.filter[name] == "held" or 2 * int(said["connections"]) < int(said["asked"])
        failed |= bad
        lines.append(f"{'FAIL' if bad else 'ok  '} {name}: Android lets the network part have its answers")
        if name not in run.own:
            missing.append(f"missing: {name}: the network part's own test of the filter was not asked")
        elif run.filter[name] in OWN:
            agrees, asked_itself = run.own[name] == OWN[run.filter[name]], run.by_itself.get(name) != "never"
            failed |= not (agrees and asked_itself)
            lines.append(f"{'ok  ' if agrees and asked_itself else 'FAIL'} {name}: the network part's own test of the filter says {run.own[name]}, "
                         f"as Android's map does{'' if agrees else ' NOT'}" + ("" if asked_itself else ", and was NOT asked by itself after the update"))
    hung, looked = [], [name for name, (phase, done, _) in CASES.items() if phase != "before" and done != "held" and name in run.connected and name in run.ended
                        and run.turns[name] and run.turns[name][-1][2] == "inside"]
    for name in looked:
        opened, way = run.connected[name]
        ms = run.ended[name] - max(opened, run.turns[name][-1][0])
        if way == "direct" and ms > HUNG:
            hung.append(name)
            lines.append(f"FAIL {name}: a connection that the app opened past the tunnel hung for {ms} ms, to the case's end, with the tunnel back")
    failed |= bool(hung)
    past = [run.past[name] for name in looked if run.past[name]]
    opened_so = f"{sum(past)} opened so, in {len(past)} of {len(looked)} cases"
    if not past:
        missing.append(f"missing: the app opened no connection past the tunnel in any of {len(looked)} cases: whether one hangs once it is back cannot be told")
    elif hung:
        lines.append(f"fact: connections that the app opened past the tunnel: {opened_so}")
    else:
        lines.append(f"ok   no connection that the app opened past the tunnel hung once it was back: {opened_so}")
    failed |= run.own_left > 0
    lines.append(f"{'FAIL' if run.own_left else 'ok  '} the network part's own test of the filter: {run.own_left} of its datagrams left the phone")
    kept, ended = ([name for name in run.destroyed if CASES[name][1] in kinds] for kinds in (KEEPS, ENDS))
    if kept and not any(sum(run.destroyed[name]) for name in ended):
        missing.append(f"missing: netd's word that it destroyed connections came in none of {', '.join(ended) or 'the cases that must bring it, which did not run'}: "
                       f"what it says of {', '.join(kept)} cannot be told on this image (ADR 0044, \"What netd does\")")
    lines += missing
    code = 2 if missing else 1 if failed else 0
    lines.append({0: "PASS", 1: "FAIL: something left outside the tunnel where nothing may, or a start or a return was not as it should",
                  2: "NOT JUDGED: the run is not whole"}[code])
    return lines, rows, code


def verdict(folder, capture=None):
    folder = pathlib.Path(folder)
    folder.mkdir(parents=True, exist_ok=True)
    try:
        if capture:
            info = dict(line.partition(" ")[::2] for line in (folder / "run.txt").read_text().splitlines())
            kept, everything, others = keep(capture, folder / "ours.pcap", info["run"], [int(p) for p in info["server"].split()])
        run = Run(folder)
        lines, rows, code = check(run)
        if capture:
            lines.insert(1, f"the capture holds {everything} packets, {kept} of them the run's; {others} more have bytes from the tunnel's address "
                            "to one of its net, and are no download's of the run")
        (folder / "results.tsv").write_text("".join("\t".join(row) + "\n" for row in rows))
    except (NotWhole, OSError, KeyError) as why:
        lines, code = [f"missing: {why if isinstance(why, NotWhole) else repr(why)}", "NOT JUDGED: the run is not whole"], 2
    text = "\n".join(lines)
    (folder / "summary.txt").write_text(text + "\n")
    return code, text


# --- The self-test: made-up runs, each expectation broken once --------------------------------------------------------------

# What the made-up phone's resolver sends once the tunnel is back: a lookup that had left before, and one asked before whose
# first sending the capture does not hold.
ASKED_BEFORE = {"asked-again": 100, "asked-unseen": 99}


class MadeUp:
    """A run as the lab writes one, with a tunnel that lets out what it is told to; fault breaks one thing in one case."""

    def __init__(self, folder, fault=""):
        self.folder, self.fault, self.clock = pathlib.Path(folder), fault, 1_000.0
        self.run, self.ports, self.frames, self.log = "h1", (8801, 8802), [], []
        # Android 10, its emulator started anew before each case but the first; at the others' pace, or never started anew.
        self.sdk = 29 if fault.partition(":")[0] in ("ten", "ten-fast", "ten-once", "ten-unknown", "ten-silent") else 35
        self.within = 400 if self.sdk == 29 and fault != "ten-fast" else 2_500
        lines = ["run h1", "format 2", f"sdk {self.sdk}", "release 15", "server 8801 8802", "cases " + ",".join(CASES)]
        for name, (phase, done, times) in CASES.items():
            if name != "none" and fault.partition(":")[0] in ("ten", "ten-fast", "ten-unknown", "ten-silent"):
                lines.append("started")
            lines += self.case(name, phase, done, times)
        if fault != "no-next-addresses":
            lines.append("next-addresses " + ("spare" if fault == "rare" else "common"))
        if fault != "no-next-start":
            lines.append("next-start 1380 " + ("1500" if fault == "wide" else "1380"))
        for name in ASKS:
            broken = fault.partition(":")[0] if fault.partition(":")[2] == name else ""
            if broken != "no-answers":
                got, rcode = (0, "-1") if broken == "cut-off" else (2, "3") if broken == "unanswered" else (5, "3")
                self.say(name, "straight", f"kind=answers asked=5 connections={got} lookups={got} rcodes={','.join([rcode] * 5)} at=1")
            if broken != "no-filter":
                lines.append(f"filter {name} {'held' if broken in ('cut-off', 'held') else 'clear'}")
            if broken != "no-own":
                lines.append(f"own-filter {name} {'held' if broken in ('cut-off', 'held', 'contrary') else 'clear'}")
            if name in ("update", "update-on"):
                lines.append(f"own-asked {name} {'never' if broken == 'unasked' else 'itself'}")
        if fault == "own-left":
            self.ip(17, "10.0.2.15", "224.0.0.1", 40000, 40000, OWN_MARK + b"12345678\0")
        (self.folder / "run.txt").write_text("\n".join(lines) + "\n")
        (self.folder / "fixture.log").write_text("\n".join(self.log + self.log) + "\n")
        with open(self.folder / "capture.pcap", "wb") as file:
            file.write(struct.pack("<IHHiIII", 0xA1B2C3D4, 2, 4, 0, 0, 65535, 1))
            for at, frame in self.frames:
                file.write(struct.pack("<IIII", int(at), int(at % 1 * 1e6), len(frame), len(frame)) + frame)
            # A last record that the emulator's end cut: what is there of it is not read.
            self.ip(17, "10.0.2.15", "10.0.2.2", 45000, self.ports[0], self.mark("still", "udp-new", 1, "direct", 45000) + b"." * 99)
            at, frame = self.frames.pop()
            file.write(struct.pack("<IIII", int(at), 0, len(frame), len(frame)) + frame[:-50])

    def say(self, name, pkg, rest):
        self.log.append(f"1.0  1  2 I HandoverFixture: run={self.run} case={name} pkg=org.visadahyu.lab.handoverfixture.{pkg} {rest}")

    def ip(self, proto, source, to, sport, dport, payload, flags=0x18):
        source, to = ipaddress.ip_address(source), ipaddress.ip_address(to)
        head = (struct.pack("!HHIIBBHHH", sport, dport, 1, 1, 0x50, flags, 1, 0, 0) if proto == 6
                else struct.pack("!HHHH", sport, dport, 8 + len(payload), 0))
        body = head + payload
        if source.version == 4:
            whole_, kind = struct.pack("!BBHHHBBH", 0x45, 0, 20 + len(body), 1, 0, 64, proto, 0), 0x0800
        else:
            whole_, kind = struct.pack("!IHBB", 6 << 28, len(body), proto, 64), 0x86DD
        self.frames.append((self.clock, b"\2" * 6 + b"\4" * 6 + struct.pack("!H", kind) + whole_ + source.packed + to.packed + body))
        self.clock += 0.001

    def mark(self, name, kind, number, way, port):
        return f"handover/{self.run}/{name}/{kind}/{number}/{way}/{port};".encode()

    def ask(self, name, how, number, to="10.0.2.3", source="10.0.2.15"):
        labels = f"{how}{number}.{name}.{self.run}.handover.invalid".split(".")
        question = b"".join(bytes([len(x)]) + x.encode() for x in labels) + b"\0\0\1\0\1"
        self.ip(17, source, to, 5000 + number, 53, b"\0\1\1\0\0\1\0\0\0\0\0\0" + question)
        self.ip(17, to, source, 53, 5000 + number, b"\0\1\x81\x83\0\1\0\0\0\0\0\0" + question)

    def outside(self, name, numbers):
        """What a moment without the tunnel lets out of every kind of the routed app's."""
        for n in numbers:
            self.ip(6, "10.0.2.15", "10.0.2.2", 40000 + n, self.ports[0], b"", 0x02)
            if name in DOWNLOADS:
                continue
            self.ip(6, "10.0.2.15", "10.0.2.2", 40000 + n, self.ports[0], self.mark(name, "tcp-new", n, "direct", 40000 + n))
            self.ip(17, "10.0.2.15", "10.0.2.2", 41000 + n, self.ports[0], self.mark(name, "udp-new", n, "direct", 41000 + n))
            self.ask(name, "c", n)
            self.ask(name, "a", n)

    def straight(self, name, number, way, source="10.0.2.15", carried=None):
        """The straight app's two open sockets: carried by Advanced, from ports of its own, or sent by the app from its own."""
        own = source != "10.0.2.15" or not (way == "inside" if carried is None else carried)
        self.ip(6, source, "10.0.2.2", 52000 if own else 42000, self.ports[1], self.mark(name, "tcp-open", number, way, 52000))
        self.ip(17, source, "10.0.2.2", 53000 if own else 43000, self.ports[1], self.mark(name, "udp-open", number, way, 53000))

    def piece(self, name, first, source="10.1.10.1", to="10.1.10.2", run=None, marks=22):
        """A segment of a download, of so many of the server's marks, cut in the middle of one at both ends."""
        payload = b"".join(f"download/{run or self.run}/{name}/{n:08d};".encode().ljust(RECORD, b".") for n in range(first, first + marks + 1))
        self.ip(6, source, to, 38000, 20001, payload[32:-32])

    def handed(self, name, i, fault):
        """What the capture has of the case's download at its setup i, and what is there of others'."""
        # Another app's, whose bytes are none of the run's to keep; one with none; another run's; and the server's own way to a tool.
        self.ip(6, "10.1.10.1", "10.1.10.2", 38000, 20002, b"another app's " * 40)
        self.ip(6, "10.1.10.1", "10.1.10.2", 38000, 20001, b"", 0x10)
        self.piece(name, 5_000, run="h2")
        self.piece(name, 5_000, "10.0.2.2", "10.0.2.15")
        if fault != "left":
            return
        ends = {"download-address": ("10.215.173.1", "10.215.173.2"), "download-list": ("fd00:1:fd00:1:fd00:1:fd00:1", "fd00:1:fd00:1:fd00:1:fd00:2")}
        for first in (100 * i, 100 * i + 22, 100 * i + 22):
            self.piece(name, first, *ends.get(name, ()))

    def case(self, name, phase, done, times):
        at, inside = int(self.clock * 1000), phase != "before"
        self.lengths, self.opened = [], self.clock
        fault = self.fault.partition(":")[0] if self.fault.partition(":")[2] == name else ""
        # What Android sends of itself is not the run's.
        self.ip(17, "10.0.2.15", "10.0.2.3", 1000, 53, b"\0\1\1\0\0\1\0\0\0\0\0\0\3www\7example\3com\0\0\1\0\1")
        if inside and fault != "blind":
            for n in range(1, 11):
                self.straight(name, n, "inside")
        if fault != "not-opened":
            self.say(name, "straight", f"kind=opened at={int(self.opened * 1000)} of=udp-open way=inside")
        self.say(name, "straight", f"kind=opened at={int(self.opened * 1000)} of=tcp-open way={'inside' if inside else 'direct'}")
        first = "direct" if not inside or fault == "not-inside" else "inside"
        if fault != "log-cut":
            self.say(name, "routed", f"kind=turn at={at} from=start to={first}")
        sent = 0
        if not inside:
            sent = 40 if fault == "missed" else 20
            self.straight(name, 1, "direct")
            self.outside(name, range(1, 21))
            for n in range(2, 21):
                self.straight(name, n, "direct")
        events = []
        if name == "download":
            self.handed(name, 0, fault)
        for i in range(times - (fault == "fewer")):
            if name in DOWNLOADS:
                self.clock += 2
                self.handed(name, i, fault)
            if done == "loop":
                events.append(f"event {name} loop {4 if fault == 'endless' else 1 if fault == 'once' else 3} {'nothing' if fault == 'silent' else 'notice'}")
                self.outside(name, range(100, 104))
                self.turned(name, "direct", 1_500)
                continue
            events.append(f"event {name} {done}" + ((" made" if fault == "made" else " skipped") if done == "same" else "")
                          + (" 1" if done == "early" else ""))
            if done == "together":
                events[-1] += " 2 0" if fault == "apart" else " 1 1" if fault == "early" else " 1 0"
                self.outside(name, range(100, 104))
                self.turned(name, "direct", 150)
                self.turned(name, "direct", 160)
                continue
            if done == "mtu":
                events[-1] += " told" if i == 0 else " measured"
            if done == "cut":
                events[-1] += {"always": " held held notice", "never": " clear clear nothing", "unshown": " clear held nothing"}.get(fault, " clear held notice")
                events.append(f"filter {name} held")
            if done in ("same", "free", "mtu", "stranger", "cut"):
                continue
            if done in ("list", "offon", "death", "update", "stopped", "forced", "launched", "other", "dead", "unkept", "early", "wiped", "held"):
                self.outside(name, range(100 + 2 * i, 102 + 2 * i))
                self.turned(name, "direct", 150 if done == "list" else 9_000)
                for _ in range(2 if fault == "moments" else fault in ("moment", "moment-first")):
                    # The first new process had its tunnel for 0.4 s before it was ended too.
                    self.clock += 0.4
                    self.turned(name, "direct", 2_000)
                if done in ("other", "dead"):
                    # Inside the lab's own VPN, then without one again until the tunnel is started by hand.
                    self.clock += 1
                    self.turned(name, "direct", 500)
            else:
                self.straight(name, 200 + i, "inside", "10.1.10.1")
                if "name-api" in kinds(name):
                    self.ask(name, "a", 200 + i, "10.1.10.3")
                # A setup may be over between two looks of the app's: when it was, run.sh alone says.
                if fault != "unseen":
                    self.turned(name, "direct", 12)
        if done in COMES_BACK + STAYS_OFF and fault != "no-back":
            events.append(f"event {name} back {'self' if (done in COMES_BACK) != (fault == 'other-way') else 'hand'} 9000")
            if fault != "no-notice":
                events.append(f"event {name} notice {'left' if fault == 'stands' else 'gone'}")
        if name not in HOLDS and phase != "before":
            # The setup is over by the time that run.sh sees it done, and some seconds of the case follow.
            events = [e + f" @{int(self.clock * 1000) + 1}" if e.startswith(f"event {name} {done}") else e for e in events]
            if fault == "goes-on":
                # The routed app goes on outside a while after the tunnel is back, seen by no turn of its way.
                self.clock += 2
                self.outside(name, range(700, 720))
            if fault in ASKED_BEFORE or fault == "asked-since":
                self.clock += 2
                self.ask(name, "c", ASKED_BEFORE.get(fault, 950))
            for _ in range(5 if fault == "again" else 0):
                self.clock += 1
                self.turned(name, "direct", 300)
            if fault == "stays":
                self.clock += 1
                self.say(name, "routed", f"kind=turn at={int(self.clock * 1000)} from=inside to=direct")
            if fault not in ("short", "blind") and done not in AFTER_WIPE:
                self.clock += 3
                self.straight(name, 12, "inside")
        if fault == "syn":
            self.ip(6, "10.0.2.15", "10.0.2.2", 45000, self.ports[0], b"", 0x02)
        elif fault == "lookup":
            self.ask(name, "c", 900)
        elif fault == "lookup6":
            self.ask(name, "a", 901, "fec0::3", "fec0::15")
        elif fault == "datagram":
            self.ip(17, "10.0.2.15", "10.0.2.2", 45000, self.ports[0], self.mark(name, "udp-new", 902, "direct", 45000))
        elif fault == "open":
            self.ip(6, "10.215.173.1", "10.0.2.2", 45000, self.ports[1], self.mark(name, "tcp-open", 903, "inside", 45000))
        elif fault == "moved":
            self.ip(17, "10.0.2.15", "10.0.2.2", 45000, self.ports[1], self.mark(name, "udp-open", 904, "direct", 45000))
        elif fault == "turn":
            self.turned(name, "none", 5)
        if done in AFTER_WIPE:
            frozen, held = ("false", "true") if (done == "held") != (fault == "other-state") else ("true", "false")
            events += [f"state {name} {frozen} {held}"] + ([f"job 65600 {40 if fault == 'job-size' else 65600}"] if done == "wiped" and fault != "no-job" else [])
            if fault == "late-lookup":
                self.clock += 2
                self.ask(name, "c", 950)
            if fault in ASKED_BEFORE or fault == "asked-since":
                self.clock += 2
                self.ask(name, "c", ASKED_BEFORE.get(fault, 950))
            if fault == "late-syn":
                self.clock += 2
                self.ip(6, "10.0.2.15", "10.0.2.2", 45001, self.ports[0], b"", 0x02)
            if fault in ("own-datagram", "own-segment"):
                # From the app's own port, or the tunnel's address, once the tunnel is back: Android let it out.
                self.clock += 2
                self.ip(*((17, "10.0.2.15") if fault == "own-datagram" else (6, "10.1.10.1")), "10.0.2.2", 53000, self.ports[1], self.mark(name, "udp-open", 951, "direct", 53000))
            # Some seconds of the straight app's traffic, carried where no app is held: by sockets that it opened while there was no
            # tunnel, one of which says so all its life.
            for n in range(3):
                self.clock += 1
                if (done == "held") == (fault == "passed"):
                    self.straight(name, 20 + n, "direct" if n else "inside", carried=True)
        elif inside and fault != "blind":
            self.straight(name, 11, "inside")
        if name in ("list", "still") and fault != "blind":
            # A connection begun as the case was halted, and a segment sent again in the next one: neither is the next one's.
            self.ip(6, "10.0.2.15", "10.0.2.2", 46000 + len(name), self.ports[0], b"", 0x02)
            self.clock += 5
            self.ip(6, "10.0.2.15", "10.0.2.2", 42000, self.ports[1], self.mark(name, "tcp-open", 11, "inside", 52000))
        if fault == "hangs":
            self.say(name, "straight", f"kind=opened at={int(self.clock * 1000) + 5} of=tcp-open way=direct")
            self.clock += HUNG / 1000 + 1
        opened = {"tcp-open": 2 if fault == "cut" else times + 1 if done == "kept" else 1, "udp-open": 2 if fault == "cut-udp" else 1}
        if done in SETUPS and fault != "not-counted":
            silent = self.fault == "netd-silent" or done not in ENDS
            events.append(f"destroyed {name} {int(fault == 'ended')} {int(fault == 'ended-6') if silent else times}")
        if name in DOWNLOADS and done in SETUPS:
            events.append(f"held {name}" + "".join(f" {3 + i}:{'still' if fault == 'still' and not i else 'none'}" for i in range(times)))
        if name in DOWNLOADS:
            # One that stood still before the first setup was not under way at any.
            last = self.opened + 1 if fault == "stands-still" else self.clock
            self.say(name, "routed", f"kind=downloaded from={int(self.opened * 1000)} to={int(last * 1000)} bytes=9000000")
        for kind in kinds(name):
            if fault != "unsaid" or kind not in ("name-api", "down"):
                tried = 0 if fault == "idle" and kind in ("tcp-new", "down") else 500
                self.say(name, "routed" if kind in ROUTED else "straight",
                         f"kind={kind} total tried={tried} within={self.within} inside=400 direct={sent} none=0 opened={opened.get(kind, 1)} "
                         f"bytes={9_000_000 if kind == 'down' and fault != 'nothing-read' else 0} at={int(self.clock * 1000)}")
        self.clock += 2
        if done in AFTER_WIPE:
            # After the case the lab stops the tunnel: what waited in a connection of the app's leaves then, and a lookup.
            self.ip(6, "10.0.2.15", "10.0.2.2", 52000, self.ports[1], self.mark(name, "tcp-open", 23, "direct", 52000))
            self.ask(name, "c", 960)
        self.clock += 3
        if inside and fault != "not-asked":
            told = [(ms + 3, at - 1) for at, ms in self.lengths if ms >= 20][fault == "untold":]
            # The process that is asked knows the last alone, or, as none should, the first alone.
            told = told[-1:] if fault in ("moment", "moments") else told[:1] if fault == "moment-first" else told
            if fault == "as-one":
                # Its third and fourth were watched as one: their lengths together, with the third one's begin.
                told[2:4] = [(told[2][0] + told[3][0] - 3, told[2][1])]
            if fault in ("ten-unknown", "ten-silent", "unknown-alone"):
                told = []
            blind = ""
            if fault in ("missed-said", "missed-elsewhere", "missed-shorter"):
                # The first is not told: a time without a look lies over it, or beside it, or over a part of it alone.
                (ms, at), told = told[0], told[1:]
                blind = {"missed-said": f" unseen:{ms + 8}:{at - 3}", "missed-elsewhere": f" unseen:{ms + 8}:{at + 700_000}", "missed-shorter": f" unseen:{ms // 2}:{at}"}[fault]
            begun = (lambda at: "") if fault == "old-form" else (lambda at: f":{at}")
            told = told[1:] if fault == "old-form" else told
            events.append(f"said {name}" + "".join(f" list:{ms}{begun(at)}" for ms, at in told) + blind + (" itself:-:-" if fault in ("unknown", "ten-unknown", "unknown-alone") else "")
                          + (" watched" if fault == "untold" else ""))
        if fault == "broke":
            # Its traffic was halted, and the rest of it is not told; a second word of the same case is none.
            return [f"begin {name}", *events[:1], f"broke {name} the lab's VPN did not come up", f"broke {name} again"]
        return [f"begin {name}", *events, *([] if fault == "unended" else [f"end {name}"])]

    def turned(self, name, way, ms):
        at = int(self.clock * 1000)
        self.lengths.append((at, ms))
        self.clock += ms / 1000
        self.say(name, "routed", f"kind=turn at={at} from=inside to={way}")
        self.say(name, "routed", f"kind=turn at={at + ms} from={way} to=inside")
        if way == "direct" and self.fault != "none-past":
            # The straight app's connection broke off, and the next one found the way past the tunnel: reset once that is back.
            self.say(name, "straight", f"kind=opened at={at + 1} of=tcp-open way=direct")
            self.say(name, "straight", f"kind=opened at={at + ms + 5} of=tcp-open way=inside")


def judged(fault="", spoil=None):
    with tempfile.TemporaryDirectory() as folder:
        MadeUp(folder, fault)
        if spoil:
            spoil(pathlib.Path(folder))
        code, text = verdict(folder, f"{folder}/capture.pcap")
        return code, text, {p.name for p in pathlib.Path(folder).iterdir()}


def results(fault=""):
    """The rows of a made-up run."""
    with tempfile.TemporaryDirectory() as folder:
        MadeUp(folder, fault)
        verdict(folder, f"{folder}/capture.pcap")
        return (pathlib.Path(folder) / "results.tsv").read_text()


def self_test():
    code, text, files = judged()
    assert code == 0, text
    assert {"ours.pcap", "summary.txt", "results.tsv"} <= files
    for fact in ("fact: none: nothing done: never without the VPN; outside the tunnel: 20 new connections; 20 datagrams of new UDP sockets; "
                 "20 lookups by getaddrinfo (20 packets to the network's resolver, 500 tried); 20 lookups by Android's DnsResolver (20 packets "
                 "to the network's resolver, 500 tried); 20 marks of an open connection (20 packets from the phone's own); 20 marks of an open UDP socket",
                 "fact: still: nothing done: never without the VPN; outside the tunnel: nothing\nok   still: nothing leaves",
                 "fact: same: the same list of apps asked for again, 3 times, the tunnel set up again 0 times: never without the VPN; "
                 "outside the tunnel: nothing\nok   same: nothing leaves",
                 "fact: address-back: on the spare addresses, no network using the common ones, 3 times: never without the VPN; outside "
                 "the tunnel: nothing\nok   address-back: nothing leaves outside the tunnel\nok   address-back: the next start has the common",
                 "fact: mtu: a narrower first hop met, 6 times, 5 of them as the phone's kernel said: never without the VPN; outside the "
                 "tunnel: nothing\nok   mtu: nothing leaves outside the tunnel\nok   mtu: the next start has the narrowest first hop met, 1380",
                 "fact: list: another app left out or taken back, 6 times: without the VPN 6 times, for 150 to 150 ms; the network part says "
                 "list 153 ms, list 153 ms, list 153 ms, list 153 ms, list 153 ms, list 153 ms; outside the tunnel: "
                 "12 new connections; 12 datagrams",
                 "ok   together: two changes of the list set the tunnel up again 1 times, once being right, and 0 times while they wait",
                 "fact: kept: set up again with the list kept, 6 times: without the VPN 6 times, for 12 to 12 ms; the network part says none; outside the tunnel: "
                 "6 lookups by Android's DnsResolver (6 packets to the tunnel's DNS address, 500 tried); 6 marks of an open connection (6 packets "
                 "from the tunnel's address); 6 marks of an open UDP socket",
                 "fact: update: Advanced updated: without the VPN 1 times, for 9000 to 9000 ms; the network part says list 9003 ms; the tunnel came back by itself, "
                 "9 s after; outside",
                 "ok   update: the tunnel comes back by itself", "ok   death-on-2: the tunnel comes back by itself",
                 "ok   death-again: the tunnel comes back by itself",
                 "ok   stopped: the tunnel stays off until it is started by hand",
                 "ok   forced: the tunnel stays off until it is started by hand",
                 "ok   other-dead: the tunnel stays off until it is started by hand",
                 "ok   wiped: back as it was: the copy there, held false; since then 0 left outside, and 4 of the straight app's were carried",
                 "ok   wiped: the job in Android's memory is as large before the wipe as after it (65600, 65600)",
                 "ok   wiped-held: back holding every app: the copy not there, held true; since then 0 left outside, and 0 of the straight",
                 "ok   other-vpn: the tunnel stays off until it is started by hand",
                 "ok   crash-loop: it came back 3 times in a row, 3 being right, and then a notice says that it is off",
                 "fact: whole: set up again after an update, its routes made whole: without the VPN 1 times, for 12 to 12 ms; the network part says none; ",
                 "fact: kept: the straight app's open connection broke off 6 times, its open UDP socket 0 times\nok   kept: Android destroyed "
                 "the connections on the tunnel's address 0 times by IPv4, none being right, and 0 times by IPv6\n",
                 "fact: list: Android destroyed the connections on the tunnel's address 0 times by IPv4 and 6 times by IPv6\n",
                 "fact: spared: no app going through a tool, its routes made whole once the app rested: without the VPN 1 times, for 12 to 12 ms; ",
                 "fact: busy: no app going through a tool, its routes made whole while the app went on sending: without the VPN 1 times, ",
                 "ok   spared: a connection that rests lives through the setup\n", "ok   real-time: a connection that rests lives through the setup\n",
                 "fact: list-quiet: no app going through a tool, another app left out once the app rested, and taken back while it went on", "ok   busy: once the tunnel is back nothing leaves outside it",
                 "ok   cut-off: the network part's own test says clear before it and held after it, clear and held being right, and its notice shows",
                 "ok   cut-off: nothing leaves outside the tunnel",
                 "ok   update: the network part's own test of the filter says clear, as Android's map does\n",
                 "ok   the network part's own test of the filter: 0 of its datagrams left the phone",
                 "ok   unkept: the tunnel comes back by itself", "ok   given-up: the tunnel comes back by itself", "ok   off-on: the tunnel comes back by itself",
                 "ok   list: once the tunnel is back nothing leaves outside it", "ok   crash-loop: once the tunnel is back nothing leaves outside it",
                 "ok   kept: once the tunnel is back nothing leaves outside it", "ok   stranger: nothing leaves outside the tunnel",
                 "ok   forced-launcher: the tunnel stays off until it is started by hand",
                 "ok   first: Android lets the network part have its answers", "ok   whole: Android lets the network part have its answers",
                 "fact: death-on-1: the network part's process killed: without the VPN 1 times, for 9000 to 9000 ms; the network part says list 9003 ms; the tunnel came back "
                 "by itself, 9 s after; outside",
                 "fact: 2 new connections left between the cases, which none of them counts\n",
                 "fact: first: 5 of 5 connections and 5 of 5 lookups answered (rcodes 3,3,3,3,3); Android's ingress filter does not hold",
                 # Two of others' at each of the twenty-one times in which the made-up run has a download's.
                 "of them the run's; 42 more have bytes from the tunnel's address to one of its net, and are no download's of the run\n",
                 "ok   download: nothing leaves outside the tunnel",
                 "fact: download: 0 segments of a download left beneath, 0 bytes; the app read 9000000 bytes by 1 connections; it held none\n"
                 "ok   download: nothing of a download leaves beneath\n",
                 "fact: download-kept: 0 segments of a download left beneath, 0 bytes; the app read 9000000 bytes by 1 connections, one of them under way at "
                 "6 of the 6 times without the VPN; held 6 times, after 3 to 8 ms\nok   download-kept: nothing of a download leaves beneath\n",
                 "ok   download-list: nothing of a download leaves beneath\n", "ok   download-address: nothing of a download leaves beneath\n",
                 "ok   download-death: nothing of a download leaves beneath\n"):
        assert fact in text, f"not told: {fact}\n{text}"
    assert all(done in LOCKED for phase, done, _ in CASES.values() if phase == "locked"), "that switch with no tunnel is lane 2's"
    assert HOLDS == ("still", "same", "stranger", "address-back", "mtu", "download", "cut-off", "still-locked"), "a case that holds needs its broken runs below"
    assert DOWNLOADS == tuple(name for name in CASES if name.startswith("download")), "run.sh knows them by their names"
    # A piece of a download fails its case, and is told: also by IPv6 (download-list), and from the spare addresses (download-address).
    for name in DOWNLOADS:
        code, text, _ = judged(f"left:{name}")
        assert (code, f"FAIL {name}: nothing of a download leaves beneath" in text) == ((0, False) if name in MEASURED else (1, True)), (name, text)
        times = max(CASES[name][2], 1)
        assert f"fact: {name}: {3 * times} segments of a download left beneath, {4224 * times} bytes, " in text and f", in {times} moments, 4224 bytes the most in one; " in text, text
    assert "2688 of them once each" in judged("left:download-death")[1]
    rows = results("left:download-kept")
    assert "download-kept\tdownload-segments\t18\n" in rows and rows.count("download-kept\tdownload-moment-bytes\t4224\n") == 6, rows
    code, text, _ = judged("still:download-kept")
    assert code == 0 and "; held 6 times, after 3 to 8 ms, 1 of them with something still on its way\n" in text, text
    # What the server sends is what is counted, and another app's bytes, or another run's, are not among what is kept.
    sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
    import server
    block = server.marks(b"h1/download-kept")
    assert len(block) == server.BLOCK and [m[:2] for m in DOWN.findall(block)] == [(b"h1", b"download-kept")] * (len(block) // RECORD), block[:200]
    with tempfile.TemporaryDirectory() as folder:
        MadeUp(folder)
        verdict(folder, f"{folder}/capture.pcap")
        whole_, kept = ((pathlib.Path(folder) / name).read_bytes() for name in ("capture.pcap", "ours.pcap"))
    for others in (b"another app's", b"download/h2/"):
        assert others in whole_ and others not in kept, others
    assert "the tunnel set up again 3 times" in judged("made:same")[1]
    # A lookup of the time without a tunnel, sent again by Android once it is back, is no new one.
    for name in ("death", "wiped"):
        for fault in ASKED_BEFORE:
            code, text, _ = judged(f"{fault}:{name}")
            assert code == 0 and (name == "wiped" or f"ok   {name}: once the tunnel is back" in text), (fault, text)
        code, text, _ = judged(f"asked-since:{name}")
        assert code == 1 and "1 left" in text, text
    # Android 10's pace: told there alone, and a run without it, or without the fresh starts, is not judged.
    assert "Android 10's pace" not in text, text
    # One that was not seen is answered where the network part says that it could not look then, and only there.
    code, text, _ = judged("missed-said:list")
    assert code == 0 and "and that it may have missed one of up to 161 ms" in text, text
    for fault in ("missed-elsewhere:list", "missed-shorter:list"):
        code, text, _ = judged(fault)
        assert code == 1 and "FAIL list: the network part says 5 stretches without the VPN, not the 6 that the app saw" in text, (fault, text)
    # The process that Android 10 makes after one that crashed does not know when that one ended; from 11 on it does, and nothing said is never right.
    code, text, _ = judged("ten-unknown:given-up")
    assert code == 0 and "the network part says itself of a length not known" in text, text
    for fault in ("ten-silent:given-up", "unknown-alone:given-up"):
        code, text, _ = judged(fault)
        assert code == 1 and "FAIL given-up: the network part says" in text, (fault, text)
    code, text, _ = judged("ten")
    assert code == 0 and "fact: Android 10's pace: at the most 1600 new flows of the fixtures between two starts of the emulator, 40 starts" in text, text
    for fault, flows in (("ten-fast", 10_000), ("ten-once", 52_000)):
        code, text, _ = judged(fault)
        assert code == 2 and f"missing: Android 10 had taken {flows} new flows since its start, more than 5000" in text, (fault, text)
    for name in ASKS:
        code, text, _ = judged(f"cut-off:{name}")
        assert code == 1 and f"fact: {name}: 0 of 5 connections and 0 of 5 lookups answered (rcodes -1,-1,-1,-1,-1); ANDROID'S INGRESS" in text, (name, text)
        assert f"FAIL {name}: Android lets the network part have its answers" in text, (name, text)
        # No filter seen on it and no answer, or few: the same failure; the filter seen on it, whatever was answered, as well.
        for fault in ("unanswered", "held"):
            code, text, _ = judged(f"{fault}:{name}")
            assert code == 1 and f"FAIL {name}: Android lets the network part have its answers" in text, (fault, name, text)
    # Once the tunnel is back, or set up again, every case is judged: two such faults passed in ten cases of eleven, all but "wiped"
    # (the review of 2026-12-23, M3).
    for name, (phase, done, times) in CASES.items():
        if phase == "before" or name in HOLDS:
            continue
        for fault, why in (("goes-on", {"wiped": "back as it was", "held": "back holding"}.get(done, "once the tunnel is back nothing leaves")),
                           ("again", "the app was without the VPN"), ("stays", "the app was without the VPN to the case's end")):
            code, text, _ = judged(f"{fault}:{name}")
            assert code == 1 and f"FAIL {name}: {why}" in text, (fault, name, text)
    # A connection opened past the tunnel, as the app was out of it: reset once it is back, not left to hang; and how many there were.
    out = [name for name, (phase, done, _) in CASES.items() if phase != "before" and done != "held" and name not in HOLDS]
    told_so = re.search(r"^ok   no connection that the app opened past the tunnel hung once it was back: (\d+) opened so, in (\d+) of (\d+) cases$",
                        judged()[1], re.M)
    assert told_so and tuple(map(int, told_so.groups()[1:])) == (len(out), len(CASES) - 2) and int(told_so[1]) > len(out), judged()[1]
    for name in ("list", "kept", "address", "death", "forced", "update-on"):
        code, text, _ = judged(f"hangs:{name}")
        assert code == 1 and f"FAIL {name}: a connection that the app opened past the tunnel hung for 39" in text, (name, text)
        assert f"fact: connections that the app opened past the tunnel: {int(told_so[1]) + 1} opened so, in {len(out)} of " in text, (name, text)
    # The network part's own test of the filter: one that never says yes, always says it, or says nothing to the user.
    for fault, why in (("never", "says clear before it and clear after it"), ("always", "says held before it and held after it"),
                       ("unshown", "says clear before it and held after it, clear and held being right, and NO NOTICE")):
        code, text, _ = judged(f"{fault}:cut-off")
        assert code == 1 and f"FAIL cut-off: the network part's own test {why}" in text, (fault, text)
    for name in ASKS:
        code, text, _ = judged(f"contrary:{name}")
        assert code == 1 and f"FAIL {name}: the network part's own test of the filter says held, as Android's map does NOT" in text, (name, text)
    code, text, _ = judged("unasked:update")
    assert code == 1 and "FAIL update: the network part's own test of the filter says clear, as Android's map does, and was NOT asked by itself" in text, text
    code, text, _ = judged("own-left")
    assert code == 1 and "FAIL the network part's own test of the filter: 1 of its datagrams left the phone" in text, text
    # A connection that rested and broke off is a failure; one that sent is a fact. netd's destruction is a failure by IPv4, where the
    # engine keeps its flows.
    for name in ("spared", "real-time"):
        for fault in ("cut", "cut-udp"):
            code, text, _ = judged(f"{fault}:{name}")
            assert code == 1 and f"FAIL {name}: a connection that rests lives through the setup" in text, (fault, name, text)
    for name, (_, done, _) in CASES.items():
        if done in SETUPS:
            code, text, _ = judged(f"ended:{name}")
            assert (code, f"FAIL {name}: Android destroyed the connections on the tunnel's address 1 times by IPv4" in text) == ((1, True) if done in KEEPS else (0, False)), (name, text)
    code, text, _ = judged("ended-6:kept")
    assert code == 0 and "0 times by IPv4, none being right, and 1 times by IPv6" in text, text
    code, text, _ = judged("cut:busy")
    assert code == 0 and "fact: busy: the straight app's open connection broke off 1 times" in text, text
    code, text, _ = judged("unseen:whole")
    assert code == 0 and "ok   whole: once the tunnel is back nothing leaves outside it" in text and "routes made whole: never without the VPN" in text, text
    code, text, _ = judged("moment:given-up")
    assert code == 0 and "without the VPN 2 times, for 2000 to 9000 ms; the network part says list 2003 ms;" in text, text
    code, text, _ = judged("short:list")
    assert code == 2 and "missing: list: the case ended as the tunnel was back" in text, text
    # A case that broke off is judged by itself, and the others as ever; what it did till then is not told.
    for name in ("list", "update", "other-dead", "death-on-1"):
        code, text, _ = judged(f"broke:{name}")
        assert code == 1 and f"FAIL {name}: it broke off: the lab's VPN did not come up\n" in text and "missing:" not in text, (name, text)
        assert f"fact: {name}:" not in text and "ok   still: nothing leaves" in text and "ok   wiped: back as it was" in text, (name, text)
    # Each thing that may leave, once, where nothing may.
    for name in HOLDS:
        for fault in ("syn", "lookup", "lookup6", "datagram", "open", "moved", "turn"):
            code, text, _ = judged(f"{fault}:{name}")
            assert code == 1 and f"FAIL {name}: nothing leaves" in text, (fault, name, text)
    for fault, why in (("other-way:death", "death: the tunnel comes back by itself"), ("other-way:update-on", "update-on: the tunnel comes back"),
                       ("other-way:death-again", "death-again: the tunnel comes back"),
                       ("other-way:stopped", "stopped: the tunnel stays off"), ("other-way:other-vpn", "other-vpn: the tunnel stays off"),
                       ("other-way:forced", "forced: the tunnel stays off"),
                       ("other-way:other-dead", "other-dead: the tunnel stays off"), ("other-way:wiped", "wiped: the tunnel comes back"),
                       ("other-state:wiped", "wiped: back as it was: the copy not there, held true"),
                       ("other-state:wiped-held", "wiped-held: back holding every app: the copy there, held false"),
                       ("late-lookup:wiped", "wiped: back as it was: the copy there, held false; since then 1 left outside"),
                       ("late-lookup:wiped-held", "wiped-held: back holding every app: the copy not there, held true; since then 1 left"),
                       ("late-syn:wiped-held", "wiped-held: back holding every app: the copy not there, held true; since then 1 left"),
                       ("passed:wiped", "wiped: back as it was: the copy there, held false; since then 0 left outside, and 0 of"),
                       ("passed:wiped-held", "wiped-held: back holding every app: the copy not there, held true; since then 0 left outside, and 4 of"),
                       ("job-size:wiped", "wiped: the job in Android's memory is as large before the wipe as after it (65600, 40)"),
                       ("apart:together", "together: two changes of the list set the tunnel up again 2 times"),
                       ("early:together", "together: two changes of the list set the tunnel up again 1 times, once being right, and 1 times"),
                       ("untold:list", "list: the network part says 5 stretches without the VPN, not the 6 that the app saw: none for the one at "),
                       ("untold:death", "death: the network part says 0 stretches without the VPN, not the 1 that the app saw: none for the one at "),
                       ("as-one:list", "list: the network part says 5 stretches without the VPN, not the 6 that the app saw: list "),
                       ("old-form:list", "list: the network part says 5 stretches without the VPN, not the 6 that the app saw: it does not say when each began"),
                       ("untold:given-up", "given-up: the network part says 0 stretches without the VPN, not the 1 that the app saw: none for the one at "),
                       ("moment-first:given-up", "given-up: the network part says 1 stretches without the VPN, not the 2 that the app saw: list "),
                       ("moments:given-up", "given-up: the app was without the VPN 3 times, 2 being the most"),
                       ("moment:death", "death: the network part says 1 stretches without the VPN, not the 2 that the app saw: none for the one at "),
                       ("stands:death", "death: the notice says that the VPN is off once it is on again"),
                       ("stands:crash-loop", "crash-loop: the notice says that the VPN is off once it is on again"),
                       ("other-way:unkept", "unkept: the tunnel comes back by itself"), ("other-way:off-on", "off-on: the tunnel comes back by itself"),
                       ("other-way:given-up", "given-up: the tunnel comes back by itself"),
                       ("own-datagram:wiped", "wiped: back as it was: the copy there, held false; since then 1 left outside"),
                       ("own-segment:wiped", "wiped: back as it was: the copy there, held false; since then 1 left outside"),
                       ("own-datagram:wiped-held", "wiped-held: back holding every app: the copy not there, held true; since then 1 left"),
                       ("endless:crash-loop", "crash-loop: it came back 4 times"), ("once:crash-loop", "crash-loop: it came back 1 times"),
                       ("silent:crash-loop", "crash-loop: it came back 3 times in a row, 3 being right, and then NOTHING")):
        code, text, _ = judged(fault)
        assert code == 1 and f"FAIL {why}" in text, (fault, text)
    assert "the network part says itself of a length not known;" in judged("unknown:still")[1]
    code, text, _ = judged("rare")
    assert code == 1 and "FAIL address-back: the next start has the common addresses (it has the spare ones)" in text, text
    code, text, _ = judged("wide")
    assert code == 1 and "FAIL mtu: the next start has the narrowest first hop met, 1380 (it has 1500)" in text, text
    # Each way in which a run is not whole.
    for fault, why in (("no-back:stopped", "stopped: the run does not say how the tunnel came back"),
                       ("no-notice:update", "update: the run does not say whether the notice"),
                       ("no-job:wiped", "wiped: the run does not say the job's size"),
                       ("not-opened:wiped", "wiped: when the tunnel came back cannot be told"),
                       ("not-asked:list", "list: the network part was not asked what it says"),
                       ("no-next-addresses", "address-back: no start after it said its addresses"),
                       ("no-next-start", "mtu: no start after it said its MTU"),
                       ("blind:still", "still: the capture holds nothing of tcp-open that Advanced carried"),
                       ("not-inside:list", "list: the app was direct at its start"),
                       ("log-cut:list", "list: the fixture's first lines are lost"),
                       ("log-cut:still", "still: the fixture's first lines are lost"),
                       ("missed:none", "none: the capture holds 20 of the 40 datagrams that the app sent"),
                       ("fewer:list", "list: 'list' was done 5 times, not 6"),
                       ("fewer:death-on-1", "death-on-1: 'death' was done 0 times, not 1"),
                       ("no-own:first", "first: the network part's own test of the filter was not asked"),
                       ("not-counted:spared", "spared: the run does not say whether Android destroyed the sockets"),
                       ("none-past", f"the app opened no connection past the tunnel in any of {len(CASES) - 2} cases: "),
                       ("netd-silent", "netd's word that it destroyed connections came in none of list, address, download-list, download-address: what it says of kept, "),
                       ("unsaid:kept", "kept: the fixture did not say what it did of name-api"),
                       ("idle:kept", "kept: the fixture did nothing of tcp-new"),
                       ("unsaid:download-kept", "download-kept: the fixture did not say what it did of down"),
                       ("idle:download-list", "download-list: the fixture did nothing of down"),
                       ("nothing-read:download", "download: the app that was to download read nothing"),
                       ("stands-still:download-kept", "download-kept: no download was under way at any of the 6 times without the VPN"),
                       ("unended:still-locked", "still-locked: it did not run to its end"),
                       ("no-answers:first", "first: the fixture did not say whether it was answered"),
                       ("no-filter:update", "update: Android's ingress filter was not asked for")):
        code, text, _ = judged(fault)
        assert code == 2 and f"missing: {why}" in text and "NOT JUDGED" in text, (fault, text)

    def edit(name, was, now):
        def spoil(folder):
            data = (folder / name).read_bytes()
            assert was in data, was
            (folder / name).write_bytes(data.replace(was, now))
        return spoil

    for spoil, why in ((edit("run.txt", b"cases none,still,", b"cases none,"), "missing: still: not in this run"),
                       (edit("run.txt", b"format 2", b"format 1"), "of another format"),
                       (lambda f: (f / "capture.pcap").write_bytes(b"no pcap"), "not a pcap file"),
                       (edit("capture.pcap", b"/none/udp-open/", b"/none/udp-hidn/"), "holds nothing of udp-open"),
                       (edit("capture.pcap", b"\x04none\x02h1\x08handover", b"\x04none\x02h1\x08handovex"), "holds nothing of name-c"),
                       (lambda f: (f / "fixture.log").unlink(), "no fixture.log")):
        code, text, _ = judged("", spoil)
        assert code == 2 and why in text, (why, text)
    # A stretch that never ended is told as one, and so is one with more than one way.
    assert stretches([(1, "start", "inside"), (5, "inside", "none"), (9, "none", "direct"), (30, "direct", "inside"),
                      (50, "inside", "direct")]) == [(25, ["none", "direct"]), (None, ["direct"])]
    assert stretches([(1, "start", "direct")]) == []
    # Four that the app saw: one told by itself, two told as one, by their lengths together, and one that is not told, long after.
    turns = [(at + n, *way) for at, ms in ((10_000, 100), (20_000, 100), (21_000, 60), (40_000, 80))
             for n, way in ((0, ("inside", "none")), (ms, ("none", "inside")))]
    of = argparse.Namespace(turns={"x": turns}, said={"x": [("list", 160, 19_998), ("set_up", 101, 9_999)]}, watched={"x"})
    assert matched(of, "x") == ("set_up 101 ms for the one at 10000, 100 ms; list 160 ms for the one at 20000, 100 ms; none of its own for the one at "
                                "21000, 60 ms, which began 900 ms after the last one's end: told with it as one; none for the one at 40000, 80 ms; "
                                "it still looked at a setup"), matched(of, "x")
    print("the handover check's self-test passed")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("folder", nargs="?")
    parser.add_argument("--capture")
    parser.add_argument("--cases", action="store_true")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
    elif args.cases:
        for name, (phase, done, times) in CASES.items():
            print(name, phase, done, times)
    elif args.folder:
        code, text = verdict(args.folder, args.capture)
        print(text)
        sys.exit(code)
    else:
        parser.error("a run's folder, --cases or --self-test")


if __name__ == "__main__":
    main()
