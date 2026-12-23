# SPDX-License-Identifier: Apache-2.0
"""Made-up sessions, one per class, to test the tools of this folder with: a class's plan (plans.py) played by arithmetic, each
send a packet at its own moment, no phone and no network. They are not measurements, so no rate read from them says
anything about a rule. Every trace made here carries the synthetic flag, sessions say split "test", and the score table says
so on its first line."""
import applog
import plans
from tracefile import TCP, UDP, Packet, Trace

APP = 10001
WALL = 1_800_000_000_000
HEADERS = {UDP: 28, TCP: 52}
SEGMENT = 1348  # a TCP segment's payload here
FLOWS = {"u": 1, "t": 2, "s": 3}


def _packets(send):
    protocol = UDP if send.channel == "u" else TCP
    left = send.size + (applog.TLS_RECORD if send.channel == "s" else 0)
    while left:
        part = min(left, SEGMENT) if protocol == TCP else left
        yield Packet(send.us, WALL + send.us // 1000, FLOWS[send.channel], APP, send.side == plans.PEER, part, part + HEADERS[protocol], protocol)
        left -= part


def _received(plan):
    """What the app gives back for what it receives: the plan's answers, and a bare acknowledgement each second segment of TCP."""
    seen = dict.fromkeys(FLOWS, 0)
    for s in plan.sends:
        if s.side != plans.PEER:
            continue
        for _ in _packets(s):
            seen[s.channel] += 1
            if s.channel != "u" and seen[s.channel] % 2 == 0:
                yield Packet(s.us, WALL + s.us // 1000, FLOWS[s.channel], APP, False, 0, HEADERS[TCP], TCP)
            for channel, every, size in plan.replies:
                if channel == s.channel and seen[channel] % every == 0:
                    yield Packet(s.us, WALL + s.us // 1000, FLOWS[channel], APP, False, size, size + HEADERS[UDP], UDP)


def play(plan):
    """The trace of `plan` played to the microsecond, and the app's log of it."""
    packets = [p for s in plan.sends for p in _packets(s)] + list(_received(plan))
    log = applog.Log(plan.session, plan.sha256(), "synthetic", sent=[(s.us, i) for i, s in enumerate(plan.sends) if s.side == plans.APP])
    for s in plan.sends:
        if s.side == plans.PEER:
            count, size = log.received.get(s.channel, (0, 0))
            log.received[s.channel] = (count + 1, size + s.size)
    return Trace(WALL, 60_000_000, sorted(packets, key=lambda p: p.us), 0, True), log


def make(name, seed, seconds):
    """A session of the class `name`: its trace, its plan, and its label but for its files."""
    plan = plans.make(name, seed, seconds)
    trace, log = play(plan)
    return trace, plan, applog.label(log, plan, applog.Match(0, 0, 0, []), APP, [], split="test")
