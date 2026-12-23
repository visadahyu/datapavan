# SPDX-License-Identifier: Apache-2.0
"""What each class of F2 sends, as a plan: a list of moments and sizes for the shell app (lab/shapes-app) and for its peer
(peer.py). The app knows no class: it plays a plan. So every class has the same app, ports, transports and TLS, and
only pacing and sizes differ (one shell for all, against a rule that would learn the shell).

A plan is text, tab-separated, each line's first word saying what it is:

    shapes-plan 1
    session NAME            letters, digits, dot, dash and underscore
    class CLASS             classes.py's; the app only copies it nowhere: it is for the label
    detail KEY VALUE        a condition the plan makes: over, the transport its datagrams were moved to
    made KEY VALUE          how it was made, which is no condition: pool, seed, and what a class leaves to chance, as a step
    seconds N
    record US FOR           the app opens the microphone at US and closes it FOR microseconds later (situations.py alone; the app of the
                            classes refuses it)
    reply CHANNEL EVERY SIZE    the app answers every EVERY-th packet it receives on CHANNEL with SIZE bytes
    p US SIDE CHANNEL SIZE TAGS one send: microseconds since the start, a (the app) or p (its peer), the channel, the bytes
                            handed to the socket, and the labels it stands for: 1 steady and small, 2 audio, 3 both
    end COUNT               the number of p lines

Channels: u, datagrams; t, a TCP connection; s, a TLS connection. Sends are in the order of their times.

**The pool** says what a plan is for, and its label's split follows from it: training, heldout, or trial, to try the chain. Chance is
drawn by pool and seed together, and held-out conversations have other texts and voices (speech/talk.py), so no held-out plan is
a training one again.
"""
import hashlib
import math
import os
import random
import re
import sys
from dataclasses import dataclass, field

import classes

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "speech"))
import speech  # noqa: E402

STEADY, AUDIO = 1, 2
APP, PEER = "a", "p"
CHANNELS = "uts"
NAME = re.compile(r"[A-Za-z0-9._-]{1,80}")
# What a frame gains before the socket: RTP's header (12 bytes), one header extension (8) and SRTP's tag (10). RTP and the
# tag are RFC 3550's and RFC 3711's; one extension is an assumption, to be set beside libwebrtc's packets.
RTP = 30
LARGEST = 1200  # a datagram that passes any tunnel whole
POOLS = ("training", "heldout", "trial", "study")  # study: the situations of situations.py, no session of a class
STUDY = ("none", "file", "text", "place", "signal", "muted", "mumla", "luanti")  # what an app of a situation sends that is none of the classes


class PlanError(ValueError):
    """A plan that is not whole."""


@dataclass(frozen=True)
class Send:
    us: int
    side: str
    channel: str
    size: int
    tags: int = 0


@dataclass
class Plan:
    session: str
    name: str
    seconds: int
    sends: list
    replies: list = field(default_factory=list)  # (channel, every, size)
    detail: dict = field(default_factory=dict)
    made: dict = field(default_factory=dict)
    records: list = field(default_factory=list)  # (us, for how many us)

    def text(self):
        lines = ["shapes-plan\t1", f"session\t{self.session}", f"class\t{self.name}"]
        lines += [f"detail\t{k}\t{v}" for k, v in sorted(self.detail.items())]
        lines += [f"made\t{k}\t{v}" for k, v in sorted(self.made.items())]
        lines += [f"seconds\t{self.seconds}"]
        lines += [f"record\t{us}\t{lasts}" for us, lasts in self.records]
        lines += [f"reply\t{c}\t{n}\t{size}" for c, n, size in self.replies]
        lines += [f"p\t{s.us}\t{s.side}\t{s.channel}\t{s.size}\t{s.tags}" for s in self.sends]
        return "\n".join(lines + [f"end\t{len(self.sends)}"]) + "\n"

    def sha256(self):
        return hashlib.sha256(self.text().encode("ascii")).hexdigest()


def parse(text):
    """The plan in `text`, refused unless it is whole and its parts are in range."""
    plan, ended, last = Plan("", "", 0, []), None, 0
    lines = text.split("\n")
    if lines[0] != "shapes-plan\t1" or lines[-1] != "":
        raise PlanError("not a version-1 plan")
    for line in lines[1:-1]:
        kind, *v = line.split("\t")
        if ended is not None:
            raise PlanError("lines after the end")
        try:
            if kind == "p":
                us, side, channel, size, tags = v
                send = Send(int(us), side, channel, int(size), int(tags))
                if side not in (APP, PEER) or channel not in CHANNELS or not 1 <= send.size <= 65000 or not 0 <= send.tags <= 3 or send.us < last:
                    raise PlanError(line)
                last = send.us
                plan.sends.append(send)
            elif kind == "session" and len(v) == 1:
                plan.session, = v
            elif kind == "class" and len(v) == 1:
                plan.name, = v
            elif kind in ("detail", "made"):
                key, value = v
                getattr(plan, kind)[key] = value
            elif kind == "seconds":
                plan.seconds = int(*v)
            elif kind == "record":
                us, lasts = int(v[0]), int(v[1])
                if len(v) != 2 or lasts < 1 or us < (sum(plan.records[-1]) + 1 if plan.records else 0) or plan.sends:
                    raise PlanError(line)
                plan.records.append((us, lasts))
            elif kind == "reply":
                channel, every, size = v[0], int(v[1]), int(v[2])
                if channel != "u" or every < 1 or not 1 <= size <= LARGEST or len(v) != 3:
                    raise PlanError(line)
                plan.replies.append((channel, every, size))
            elif kind == "end":
                ended = int(*v)
            else:
                raise PlanError(line)
        except (TypeError, ValueError, IndexError) as e:
            raise PlanError(f"not a line of a plan: {line}") from e
    if plan.made.get("pool") not in POOLS:
        raise PlanError("a plan of no pool")
    study = plan.made["pool"] == "study"
    if plan.records and (not study or sum(plan.records[-1]) > plan.seconds * 1_000_000):
        raise PlanError("a recording outside its session, or in one of a class")
    if ended != len(plan.sends) or not NAME.fullmatch(plan.session) or plan.name not in (*classes.CLASSES, *(STUDY if study else ())) or plan.seconds < 1 or last >= plan.seconds * 1_000_000:
        raise PlanError("cut short, or without its session, class or time")
    return plan


class Kept:
    """The kept first minute of script.tsv's conversation, over and over from a moment of its own: for the tools' tests."""

    def __init__(self, seed):
        self.seed = seed

    def sizes(self, frame_ms, dtx, fec, side):
        _, sizes = speech.read_table(os.path.join(speech.TABLES, speech.name(frame_ms, dtx, fec, side)))
        begin = int(random.Random(f"begin {self.seed}").random() * len(sizes))
        return (sizes[begin:] + sizes[:begin]) * 60


class Maker:
    """Collects one plan's sends. Times in ms."""

    def __init__(self, name, pool, seed, seconds, voice):
        self.random = random.Random(f"{name} {pool} {seed}")
        self.steady, self.audio = classes.CLASSES[name]
        self.ms = seconds * 1000
        self.speech = voice
        self.sends, self.replies, self.made = [], [], {}

    def add(self, at, side, channel, size, tags=0):
        if 0 <= at < self.ms:
            self.sends.append(Send(round(at * 1000), side, channel, size, tags))

    def every(self, step, side, channel, size, tags=0, begin=0.0, end=None):
        """One send each `step` ms; `size` a number or a function."""
        end = self.ms if end is None else min(end, self.ms)
        for i in range(max(0, math.ceil((end - begin) / step))):
            self.add(begin + i * step, side, channel, size() if callable(size) else size, tags)

    def between(self, low, high):
        return lambda: self.random.randint(low, high)

    def voice(self, frame_ms, dtx, channel="u", sides=("a", "p"), fec=0):
        """The session's conversation, side A the app's and side B the peer's. A frame is steady where the frame before or after it
        was sent too: in a silence only a lone frame goes out now and then."""
        for side, who in zip(sides, "AB"):
            n = math.ceil(self.ms / frame_ms)
            sizes = [0, *self.speech.sizes(frame_ms, dtx, fec, who)[: n + 1], 0]
            for i in range(n):
                before, size, after = sizes[i : i + 3]
                if size:
                    steady = STEADY if self.steady and (before or after) else 0
                    self.add(i * frame_ms, side, channel, size + RTP, (steady | AUDIO) if side == APP else 0)


def _control(m, *sides):
    for side in sides:
        m.every(1000, side, "u", 80, begin=137)


def _voice(frame_ms, dtx):
    def make(m):
        m.voice(frame_ms, dtx)
        _control(m, APP, PEER)

    return make


def _voice_tls(m):
    m.voice(20, 0, "s")


def _speaker(m):
    m.voice(20, 0, sides=(APP,))
    _control(m, APP, PEER)


def _dictation_opus(m):
    m.voice(20, 0, "s", sides=(APP,))
    m.every(500, PEER, "s", m.between(60, 300), begin=700)


def _dictation_pcm(m):
    m.every(100, APP, "s", 3200, AUDIO)  # 16,000 samples a second of 16 bits, ten times a second
    m.every(500, PEER, "s", m.between(60, 300), begin=700)


def _voice_message(m):
    # A minute of recording at 32 kbit/s, sent as one file.
    at = 5000 + m.random.randrange(1000)
    for i in range(200):
        m.add(at + 4 * i, APP, "s", LARGEST, AUDIO)
    m.add(at + 1000, PEER, "s", 200)


def _video(m, side, fps, low, high, tags=0):
    """A frame each 1/fps s of `low` to `high` full datagrams, 1 ms apart, and one more partly filled."""
    for i in range(int(m.ms * fps / 1000)):
        at = i * 1000 / fps
        n = m.random.randint(low, high)
        for k in range(n):
            m.add(at + k, side, "u", LARGEST, tags)
        m.add(at + n, side, "u", m.random.randint(200, LARGEST), tags)


def _videocall(m):
    m.voice(20, 0)
    _video(m, APP, 30, 1, 4)
    _video(m, PEER, 30, 1, 4)
    _control(m, APP, PEER)


def _screen_share(fps):
    def make(m):
        _video(m, APP, fps, 1, 20)
        _control(m, APP, PEER)

    return make


def _even(hz, low, high, back=20):
    """Packets of `low` to `high` bytes `hz` times a second, and `back` a second from the peer."""

    def make(m):
        m.every(1000 / hz, APP, "u", m.between(low, high), STEADY if m.steady else 0)
        m.every(1000 / back, PEER, "u", m.between(100, 400), begin=9)

    return make


def _game_input(hz):
    def make(m):
        m.every(1000 / hz, APP, "u", m.between(24, 80), STEADY)
        _video(m, PEER, 60, 2, 6)

    return make


def _game_snapshot(m):
    # Thirty small updates a second, every eighth the whole state instead.
    for i in range(math.ceil(m.ms * 30 / 1000)):
        m.add(i * 1000 / 30, APP, "u", m.random.randint(600, 900) if i % 8 == 7 else m.random.randint(40, 120), STEADY)
    m.every(50, PEER, "u", m.between(100, 400), begin=9)


def _data_mixed(m):
    # Forty a second, evenly; 60 of each 100 small, in an order of their own.
    for at in range(0, math.ceil(m.ms * 40 / 1000), 100):
        small = set(m.random.sample(range(100), 60))
        for i in range(100):
            m.add((at + i) * 25, APP, "u", m.random.randint(40, 200) if i in small else m.random.randint(500, LARGEST))
    m.every(100, PEER, "u", 40, begin=5)


def _typing(m):
    at = 0.0
    while at < m.ms:
        at += m.random.uniform(90, 300)
        m.add(at, APP, "s", m.random.randint(40, 90))
        m.add(at + 30, PEER, "s", 40)


def _keepalive_burst(m):
    for at in range(m.random.randrange(5000), m.ms, 5000):
        for k in range(60):
            m.add(at + 8 * k, APP, "u", m.random.randint(40, 110))
            m.add(at + 8 * k + 40, PEER, "u", m.random.randint(40, 110))


def _remote_input(m):
    at = m.random.uniform(0, 2000)
    while at < m.ms:
        moves = m.random.uniform(300, 3000)
        m.every(1000 / 60, APP, "s", m.between(30, 70), begin=at, end=at + moves)
        at += moves + m.random.uniform(200, 3000)
    _screen(m)


def _screen(m):
    m.every(100, PEER, "s", m.between(300, LARGEST), begin=3)


def _game_play(m):
    # A rate from 8 to 45 a second that changes every 2 to 5 s to one at least half as large again, or as much smaller.
    at, rate = 0.0, 20.0
    while at < m.ms:
        lasts = m.random.uniform(2000, 5000)
        m.every(1000 / rate, APP, "u", m.between(40, 160), begin=at, end=at + lasts)
        at += lasts
        choices = [new for new in (8, 12, 18, 27, 45) if max(new / rate, rate / new) >= 1.5]
        rate = float(m.random.choice(choices))
    m.every(50, PEER, "u", m.between(100, 400), begin=9)


def _stream_paused(m):
    for at in range(-m.random.randrange(20000), m.ms, 20000):
        m.every(50, APP, "u", m.between(60, 200), begin=max(0, at), end=at + 18000)
    m.every(1000, PEER, "u", 40, begin=500)


def _push_to_talk(m):
    """Frames of the conversation without silence suppression, while the key is held."""
    sizes, at = m.speech.sizes(20, 0, 0, "A"), m.random.uniform(0, 5000)
    while at < m.ms:
        held = m.random.uniform(10000, 25000)
        for i in range(int(held / 20)):
            m.add(at + 20 * i, APP, "u", sizes[int(at / 20) + i] + RTP if at + 20 * i < m.ms else 1, AUDIO)
        at += held + m.random.uniform(3000, 15000)
    _control(m, APP, PEER)


def _sparse(low_ms, high_ms, channel, low, high, burst=1):
    """`burst` small sends each so often, each answered."""

    def make(m):
        step = m.made["step_ms"] = m.random.randint(low_ms, high_ms)
        begin = m.random.randrange(1000)
        for k in range(burst):
            m.every(step, APP, channel, m.between(low, high), begin=begin + 60 * k)
            m.every(step, PEER, channel, 40, begin=begin + 60 * k + 30)

    return make


def _listener(m):
    for i, size in enumerate(m.speech.sizes(20, 0, 0, "A")[: math.ceil(m.ms / 20)]):
        m.add(i * 20, PEER, "u", size + RTP)
    _control(m, APP, PEER)


def _upload(m):
    m.every(6, APP, "s", LARGEST)


def _backup(m):
    for at in range(m.random.randrange(5000), m.ms, 20000):
        m.every(5, APP, "s", LARGEST, begin=at, end=at + 1500)


def _download(channel):
    def make(m):
        m.every(5, PEER, channel, LARGEST)
        if channel == "u":
            # QUIC acknowledges at least every second packet that asks for it (RFC 9000, 13.2.2).
            m.replies.append(("u", 2, 35))

    return make


MAKERS = {
    "voice-20": _voice(20, 0), "voice-40": _voice(40, 0), "voice-60": _voice(60, 0),
    "voice-20-dtx": _voice(20, 1), "voice-40-dtx": _voice(40, 1), "voice-60-dtx": _voice(60, 1),
    "voice-tls": _voice_tls, "liveroom-speaker": _speaker, "dictation-opus": _dictation_opus,
    "videocall": _videocall, "dictation-pcm": _dictation_pcm, "voice-message": _voice_message, "push-to-talk": _push_to_talk,
    "game-sync-20": _even(20, 40, 120), "game-sync-30": _even(30, 40, 120), "game-sync-60": _even(60, 40, 120),
    "game-input-60": _game_input(60), "game-input-125": _game_input(125),
    "datachannel-15": _even(15, 60, 280, 15), "datachannel-40": _even(40, 60, 280, 40),
    "sensor-12": _even(12, 60, 200, 1), "game-snapshot": _game_snapshot,
    "sensor-5": _even(5, 60, 200, 1), "sensor-8": _even(8, 60, 200, 1), "typing": _typing,
    "remote-input": _remote_input, "game-play": _game_play, "stream-paused": _stream_paused, "data-mixed": _data_mixed,
    "telemetry": _sparse(1000, 1000, "s", 80, 250), "location": _sparse(1000, 5000, "s", 100, 250),
    "mqtt": _sparse(60000, 60000, "s", 2, 2), "messenger-idle": _sparse(30000, 60000, "s", 60, 200),
    "wearable": _sparse(15000, 15000, "s", 80, 600, burst=3), "keepalive-burst": _keepalive_burst, "medium-even": _even(25, 280, 400, 25),
    "tunnel-keepalive": _sparse(25000, 25000, "u", 32, 32),
    "liveroom-listener": _listener, "screen-share-5": _screen_share(5), "screen-share-15": _screen_share(15),
    "upload": _upload, "backup": _backup, "acks-tcp": _download("t"), "acks-quic": _download("u"),
}


def make(name, seed, seconds, session=None, transport=None, pool="trial", voice=None):
    """The plan of one session of the class `name`. `transport` moves its datagrams to another channel, so that no class is
    told by its transport alone; the acknowledgements' two classes keep theirs. `voice`: what its speech is, speech.py's
    Conversation for a session that is recorded; by default the kept minute, enough to try the tools."""
    if pool not in POOLS:
        raise PlanError(f"no pool {pool}")
    m = Maker(name, pool, seed, seconds, voice or Kept(f"{name} {seed}"))
    MAKERS[name](m)
    sends, detail = sorted(m.sends, key=lambda s: s.us), {}
    if transport:
        if transport not in ("t", "s") or name.startswith("acks-"):
            raise PlanError(f"{name} over {transport}")
        sends = [Send(s.us, s.side, transport if s.channel == "u" else s.channel, s.size, s.tags) for s in sends]
        detail["over"] = {"t": "tcp", "s": "tls"}[transport]
    made = {**m.made, "pool": pool, "seed": seed, "speech": type(m.speech).__name__.lower()}
    return Plan(session or f"{name}-{seed}", name, seconds, sends, m.replies, detail, {k: str(v) for k, v in made.items()})
