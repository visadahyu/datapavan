# SPDX-License-Identifier: Apache-2.0
"""Made-up sessions, one per class, to test the tools of this folder with. They are arithmetic, not measurements: their
sizes and pauses are guesses, so no rate read from them says anything about a rule. Every trace made here carries the
synthetic flag, sessions say split "test", and the score table says so on each line."""
import math
import random

import classes
from tracefile import TCP, UDP, Packet, Trace

APP, OTHER = 10001, 10002
WALL = 1_800_000_000_000
HEADERS = {UDP: 28, TCP: 52}


class Maker:
    """Collects one session's packets; `ms` are since its start."""

    def __init__(self, seed, seconds):
        self.random = random.Random(seed)
        self.seconds = seconds
        self.packets = []

    def add(self, ms, payload, down=False, protocol=UDP, uid=APP, flow=1):
        if 0 <= ms < self.seconds * 1000:
            self.packets.append(Packet(int(ms * 1000), WALL + int(ms), flow, uid, down, payload, payload + HEADERS[protocol], protocol))

    def every(self, step_ms, size, down=False, jitter=0.0, begin=0.0, end=None, **more):
        """One packet each `step_ms`, `size` a number or a function, moved by up to `jitter` ms either way."""
        end = self.seconds * 1000 if end is None else end
        for i in range(math.ceil((end - begin) / step_ms)):
            at = begin + i * step_ms + self.random.uniform(-jitter, jitter)
            self.add(at, size() if callable(size) else size, down, **more)

    def trace(self):
        return Trace(WALL, 60_000_000, sorted(self.packets, key=lambda p: p.us), 0, True)


def _speech(m, frame_ms, dtx, protocol=UDP):
    """A conversation in turns: who speaks sends a frame each `frame_ms`; the other the same without silence suppression,
    else a small frame each 400 ms. The intervals in which the app's own side sent every frame."""
    r = m.random
    frame = lambda: max(20, int(r.gauss(2.6 * frame_ms + 24, 0.5 * frame_ms)))
    if not dtx:
        for down in (False, True):
            m.every(frame_ms, frame, down, jitter=4, protocol=protocol)
        return [(0, m.seconds * 1000)]
    at, down, sent = 0.0, False, []
    while at < m.seconds * 1000:
        end = min(at + r.uniform(3000, 50000), m.seconds * 1000)
        m.every(frame_ms, frame, down, 4, at, end, protocol=protocol)
        m.every(400, 30, not down, 4, at, end, protocol=protocol)
        if not down:
            sent.append((int(at), int(end)))
        at, down = end, not down
    return sent


def make(name, seed, seconds):
    """A session of the class `name`: its trace and, in ms since its start, the intervals of its two labels."""
    m, r = Maker(seed, seconds), random.Random(seed + 1)
    whole = [(0, seconds * 1000)]
    steady, audio = classes.CLASSES[name]
    steady, audio = whole if steady else [], whole if audio else []
    if name.startswith("voice-") and name.split("-")[1] in ("20", "40", "60"):
        steady = _speech(m, int(name.split("-")[1]), name.endswith("dtx"))
    elif name in ("voice-tls", "videocall-camera-off", "liveroom-speaker", "dictation-opus"):
        _speech(m, 20, False, TCP if name == "voice-tls" else UDP)
    elif name == "videocall":
        _speech(m, 20, False)
        for down in (False, True):
            m.every(8, lambda: r.randint(900, 1200), down, 3)
    elif name == "dictation-pcm":
        m.every(33, 1100, jitter=5, protocol=TCP)
    elif name == "voice-message":
        for i in range(200):
            m.add(5000 + i * 4, 1300, protocol=TCP)
    elif name in ("game-sync", "game-input", "datachannel"):
        m.every({"game-sync": 50, "game-input": 16, "datachannel": 25}[name], lambda: r.randint(40, 120), jitter=3)
        m.every(50, lambda: r.randint(100, 400), True, 3)
    elif name in ("telemetry", "location", "mqtt", "messenger-idle", "wearable", "tunnel-keepalive"):
        step = {"telemetry": 1000, "location": 3000, "mqtt": 60000, "messenger-idle": 45000, "wearable": 15000, "tunnel-keepalive": 25000}[name]
        m.every(step, lambda: r.randint(80, 250), jitter=20, begin=100)
        m.every(step, 40, True, 20, begin=150)
    elif name == "liveroom-listener":
        m.every(20, 80, True, 4)
        m.every(5000, 60)
    elif name in ("screen-share", "upload"):
        m.every(8 if name == "upload" else 20, 1300, jitter=3, protocol=TCP)
    elif name == "backup":
        for at in range(0, seconds * 1000, 20000):
            m.every(5, 1300, begin=at, end=at + 1500, protocol=TCP)
    elif name in ("acks-tcp", "acks-quic"):
        m.every(5, 1300, True, 2, protocol=TCP if name == "acks-tcp" else UDP)
        m.every(20, 0 if name == "acks-tcp" else 35, jitter=2, protocol=TCP if name == "acks-tcp" else UDP)
    else:
        raise ValueError(f"no generator for {name}")
    return m.trace(), steady, audio
