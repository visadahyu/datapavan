#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The phone's link made worse for a session on an emulator (record.sh, LINK=...): a slow uplink, one that stalls, and loss.

    python3 -I lab/shapes/link.py levels                         each level, its numbers and why, and the classes it is for
    python3 -I lab/shapes/link.py on LEVEL PLAN DEVICE PORT [--wireguard]        commands for the phone's root shell, a line each
    python3 -I lab/shapes/link.py stop|go LEVEL PLAN DEVICE PORT [--wireguard]   the uplink stalls; it goes on again
    python3 -I lab/shapes/link.py lift LEVEL DEVICE              no limit any more, and what waits leaves
    python3 -I lab/shapes/link.py off LEVEL DEVICE PORT [--wireguard]            everything taken away
    python3 -I lab/shapes/link.py classes LEVEL [--wireguard]    the classes the level is for, a line each
    python3 -I lab/shapes/link.py times LEVEL SECONDS            when it stalls (`stop SECOND`, `go SECOND`) and is lifted

PORT is the peer's: its session ports are the three after it. With --wireguard it is the tunnel's port, and the limit is on the tunnel.

**These numbers are proposals, not registered.** They fill OPEN 14 of the pre-registration once they are accepted.

**A slow uplink is made on the phone,** by a token bucket under the network's device, because what the study asks is what the engine counts when
a datagram finds no room. The engine counts one sent directly once its socket took it. The queue under the device here is longer than any
socket's room, so the socket fills first and the datagram is refused, uncounted, as on a phone whose modem takes no more. A short queue
would drop datagrams the socket had taken: the kernel tells a socket that did not ask for errors nothing of it, and they would be counted. The
emulator's own limit (its console's `network speed`) stands behind the phone's device and fills no socket. netem's rate would not do either:
it frees the socket of a packet that it delays.

**A socket's room comes first.** It holds HELD_BYTES, the kernel's default, and each datagram takes more of it than its length: about 830 bytes for a
small one, 2,300 for a full one, so some 90 to 260 datagrams. Until it is full nothing is refused, and nothing changes in the counts. `fills`
reckons how long that takes. This is arithmetic from the kernel's rules; the first trial session measures it.

**Loss, with a delay, is past the phone's queue** and only for the connections' packets, both ways: so only classes that send again are tried
under it. On the direct path the engine ends the app's connection itself and opens its own, so what is lost there reaches the app only where
the engine stops reading; through the tunnel the app's own TCP meets it.
"""
import argparse
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import plans  # noqa: E402

DIRECT = ("voice-20", "voice-60", "game-sync-30", "game-input-125", "datachannel-40", "acks-quic", "videocall", "screen-share-15", "sensor-8")
QUICK = ("voice-20", "game-input-125", "datachannel-40", "acks-quic", "videocall", "screen-share-15")
ADAPT = ("voice-tls", "upload", "backup", "acks-tcp")
TUNNEL = ("voice-20", "game-sync-30")

# The uplink's rate, per mille of what the class itself sends: a share of its own, since one rate for all would be nothing to one class and a
# wall to another.
UPLINK_PM = {
    "uplink-800": (800, "a fifth is refused: every class but sensor-8 still counts more than the ten a second of `steady and small`, so what R1 misses is its spread's doing"),
    "uplink-500": (500, "half is refused: voice-60 falls from 18 a second to 9, under that ten, and voice-20 stays at 25: a miss by the rate beside one by the spread"),
}
STALL_BPS = 4000  # what a stalled uplink still lets out: under a tenth of voice-20's; at nothing the kernel would wake a minute late
STALL_S = 10  # voice-20 sends 51 a second, so its socket is full after 2 to 5 s: half of a stall or more is seen. A class of 30 a second may not fill it
STALL_FIRST_S, STALL_EVERY_S = 45, 60  # after a first window of 30 s and the statement's 15 more, and 50 s between, room for a window again
STALL_WHY = "ten seconds in every sixty: longer than a socket's room lasts, and a whole window of quiet time between two"
# Delay on the way out alone, which a round trip meets once; no jitter, since netem's would change the packets' order, which a phone's link keeps.
DELAY_MS = 40
LOSS_PM = {
    "loss-10": (10, "1 in 100: what 3GPP lets a voice bearer lose (TS 23.203, table 6.1.7, QCI 1: 10^-2)"),
    "loss-30": (30, "3 in 100: the most ITU-T G.1010 gives for conversational voice; with 40 ms TCP still carries about 2 Mbit/s by the square-root rule, "
                    "above the upload's 1.7, so the class still happens. Loss makes TCP send again, and the match allows a quarter more"),
}
LEVELS = {name: ("uplink", DIRECT, why) for name, (_, why) in UPLINK_PM.items()} | {"stall": ("uplink", QUICK, STALL_WHY)} | {
    name: ("loss", ADAPT, why) for name, (_, why) in LOSS_PM.items()}

OPEN_BPS = 1_000_000_000
QUEUE = 4000  # packets under the device: more than a socket of small datagrams holds
BURST = 1600  # bytes let out at once: one full packet
LIFT_S = 6  # before the session's end: its second mark must find room
HELD_BYTES, TAKES = 212_992, (832, 2304)
ETHERNET, HEADERS, MESSAGE = 14, 28, 60


def offered(plan, tunnel=False):
    """(bits a second under the device, datagrams a second) that the app's side of the plan sends in datagrams, its answers too."""
    sizes = [s.size for s in plan.sends if s.side == plans.APP and s.channel == "u"]
    for channel, every, size in plan.replies:
        sizes += [size] * (sum(1 for s in plan.sends if s.side == plans.PEER and s.channel == channel) // every)
    under = (lambda n: ETHERNET + MESSAGE + -(-(n + HEADERS) // 16) * 16) if tunnel else (lambda n: ETHERNET + HEADERS + n)
    return sum(under(n) for n in sizes) * 8 / plan.seconds, len(sizes) / plan.seconds


def fills(level, plan):
    """(the least, the most) seconds until the app's socket is full at this level, or None where it does not limit the uplink."""
    if LEVELS[level][0] != "uplink":
        return None
    _, each = offered(plan)
    refused = each * (1 - UPLINK_PM[level][0] / 1000 if level in UPLINK_PM else 1)
    return tuple(round(HELD_BYTES / takes / refused, 1) for takes in reversed(TAKES)) if refused else None


def rate(level, plan, tunnel):
    if level not in UPLINK_PM:
        return OPEN_BPS
    bits, _ = offered(plan, tunnel)
    if not bits:
        raise plans.PlanError(f"{plan.name} sends no datagram: {level} is nothing to it")
    return max(1000, round(bits * UPLINK_PM[level][0] / 1000))


def _ports(level, port, tunnel):
    """(protocol number and name, ports) the level holds for."""
    if tunnel:
        return 17, "udp", [port]
    return (17, "udp", [port + 1]) if LEVELS[level][0] == "uplink" else (6, "tcp", [port + 2, port + 3])


def _lost(level, device, port, tunnel, how):
    _, name, ports = _ports(level, port, tunnel)
    share = LOSS_PM[level][0] / 1000
    return [f"iptables {how} INPUT -i {device} -p {name} --sport {p} -m statistic --mode random --probability {share} -j DROP" for p in ports]


def on(level, plan, device, port, tunnel=False):
    number, _, ports = _ports(level, port, tunnel)
    bps = rate(level, plan, tunnel)
    out = [f"tc qdisc replace dev {device} root handle 1: htb", _class("add", device, bps)]
    if LEVELS[level][0] == "uplink":
        out.append(f"tc qdisc add dev {device} parent 1:10 handle 10: pfifo limit {QUEUE}")
    else:
        out.append(f"tc qdisc add dev {device} parent 1:10 handle 10: netem limit {QUEUE} delay {DELAY_MS}ms loss {LOSS_PM[level][0] / 10:g}%")
    out += [f"tc filter add dev {device} parent 1: protocol ip prio 1 u32 match ip protocol {number} 0xff match ip dport {p} 0xffff flowid 1:10" for p in ports]
    return out + (_lost(level, device, port, tunnel, "-I") if LEVELS[level][0] == "loss" else [])


def _class(how, device, bps):
    return f"tc class {how} dev {device} parent 1: classid 1:10 htb rate {bps}bit burst {BURST}b cburst {BURST}b"


def lift(level, device):
    return [_class("change", device, OPEN_BPS)]


def off(level, device, port, tunnel=False):
    return [f"tc qdisc del dev {device} root"] + (_lost(level, device, port, tunnel, "-D") if LEVELS[level][0] == "loss" else [])


def times(level, seconds):
    """What happens within a session of so many seconds: ("stop" or "go" or "lift", the second), in order."""
    end, out = max(0, seconds - LIFT_S), []
    if level == "stall":
        for at in range(STALL_FIRST_S, end - STALL_S, STALL_EVERY_S):
            out += [("stop", at), ("go", at + STALL_S)]
    return out + [("lift", end)]


def read(path):
    with open(path, encoding="ascii") as f:
        return plans.parse(f.read())


def main(argv=None):
    parser = argparse.ArgumentParser(prog="link.py", description="The phone's link made worse for a session (lab/shapes/README.md).")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("levels")
    for name, wants in (("on", "plan device port"), ("stop", "plan device port"), ("go", "plan device port"), ("lift", "device"), ("off", "device port"), ("times", "seconds"), ("classes", "")):
        p = commands.add_parser(name)
        p.add_argument("level", choices=LEVELS)
        for want in wants.split():
            p.add_argument(want, type=int if want in ("port", "seconds") else str)
        p.add_argument("--wireguard", action="store_true")
    args = parser.parse_args(argv)
    try:
        if args.command == "levels":
            print("level\tkind\tclasses\tseconds until the socket is full, by class\twhy")
            for name, (kind, names, why) in LEVELS.items():
                full = [f"{c} {f[0]:g}-{f[1]:g}" for c in names if (f := fills(name, plans.make(c, 1, 60)))]
                print(name, kind, " ".join(names), ", ".join(full) or "-", why, sep="\t")
        elif args.command == "classes":
            kind, names, _ = LEVELS[args.level]
            print(*(TUNNEL if args.wireguard and kind == "uplink" else names), sep="\n")
        elif args.command == "times":
            for what, at in times(args.level, args.seconds):
                print(what, at)
        elif args.command == "lift":
            print(*lift(args.level, args.device), sep="\n")
        elif args.command == "off":
            print(*off(args.level, args.device, args.port, args.wireguard), sep="\n")
        elif args.command == "on":
            print(*on(args.level, read(args.plan), args.device, args.port, args.wireguard), sep="\n")
        else:
            print(_class("change", args.device, STALL_BPS if args.command == "stop" else rate(args.level, read(args.plan), args.wireguard)))
    except (OSError, ValueError) as e:
        print(f"link.py: {type(e).__name__}: {e}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
