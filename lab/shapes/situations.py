#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The 25 situations of F2's first study, "with the microphone open, which app does each way of naming point at?", as plans: who records, who
sends, who is in front, and when. The runner plays them (record.sh), and naming.py predicts from them alone.

    python3 -I lab/shapes/situations.py list                          the sessions of the study: number, name, Android, seconds
    python3 -I lab/shapes/situations.py make OUT [SESSION...]         writes each session's files into the folder OUT; by default all
    python3 -I lab/shapes/situations.py show SESSION-FILE             reads a session back and says it in short

**A session is a .cell file and one plan for each app in it,** all in one folder:

    c08-a34-1.cell      the session
    c08-a34-1.A.plan    what app A does, c08-a34-1.B.plan what app B does

The .cell file is text, tab-separated, each line's first word saying what it is:

    shapes-cell 1
    cell NUMBER             1 to 25
    words TEXT              what it is, in one line
    session NAME            cNN-aAPI-K: the situation, Android's API level, and which of its like
    android API
    via direct|chain        the way of the apps' traffic: straight on, or through a tool on the phone
    seconds N               every plan's own length: they begin together
    app LETTER WHO PLACE SOUND PLAYED
                            one line an app, in the order they are started. WHO: lab-a, lab-b (the lab's app, twice), mumla, luanti, or tool.
                            PLACE: front or behind while the session runs; the last one started is in front. SOUND: what Android is to give its
                            recording: sound, silenced, or - where it records nothing. PLAYED: yes where the app plays its plan; no
                            where the plan is a model of a program that does as it likes, for the prediction alone
    do US WHAT              the runner's own act at a moment of the plans' clock: mic-off, the phone's switch for every app's microphone
    end COUNT               the lines before it

**A plan** is the one of plans.py, whose times are microseconds since the common start, with one kind of line more, before the first `p`:

    record US FOR           the app opens the microphone at US and closes it FOR later; several do not overlap, and are in order

So the truth of a prediction is: the apps with `record` lines whose SOUND is `sound` recorded, from US to US + FOR. What an app sends is its `p` lines
of side `a`, with their bytes as handed to the socket (channel s adds TLS's own, applog.py's TLS_RECORD at the least), **and the answers of its
`reply` line:** every EVERY-th datagram of side `p` on that channel is answered at once with SIZE bytes; `acks-quic` sends nothing else. `sends(plan)`
gives both. Each played plan also has two marks of 100 to 1,099 bytes, a quarter second before its start and after its end, far from any recording.

**What a survey of open programs' sources changed on 2026-12-23,** before anything was registered: Luanti's packet is 57 bytes and leaves ten times a
second (45 and eleven were a guess), so it passes 4 kbit/s and not 6. It sends by the picture's frames, so ten a second only at some rates of them, and
programs.sh fixes that rate and a walk within blocks of the map already sent; what it acknowledges besides is not in the model, and decides whether it
counts as even or as kept up: whatever hangs on that is open in 16 and 21, either way. Situation 2 sends as Signal does: a constant rate, so that the frame that keeps a silence
alive, one each 0.42 s or so, is as large as any other, 268 bytes with what is around it; and after it, as after the last frame of speech, goes one packet with a
frame of 1 or 2 bytes, for libwebrtc drops such a frame only where the one before it was one too (opus_interface.cc, 180 to 195; the survey's second reading). Its minute is one of turns: the lab's conversations often hold a stretch of half a minute and more, in
which any sender is even, so one is drawn in which A speaks for a quarter to three quarters of the time and never TURN_S at a stretch. And 25 is new: a muted call by libwebrtc's defaults goes on sending, with the microphone open.

`made cell NAME` and `made apps N` in a plan say which session it is of and how many apps are played in it: their peers let them begin together.
"""
import argparse
import os
import sys
from dataclasses import dataclass, field

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import applog  # noqa: E402
import plans  # noqa: E402

LAB, WHO = ("lab-a", "lab-b"), ("lab-a", "lab-b", "mumla", "luanti", "tool")
PLACES, SOUNDS, ACTS = ("front", "behind"), ("sound", "silenced", "-"), ("mic-off",)
# Situations 1 to 14, and 25: a minute of recording between two of quiet. 15 to 24: 260 s, between two of quiet too: the edges of 30 s look at the 30 s beyond them.
SHORT, LONG, QUIET, QUIET_LONG, LATER = 60, 260, 60, 60, 180
VERSIONS, EACH, EACH_LONG = ("30", "31", "34", "36"), 3, 5


class CellError(ValueError):
    """A session that is not whole."""


@dataclass
class App:
    letter: str
    who: str
    place: str
    sound: str
    played: bool
    plan: plans.Plan


@dataclass
class Cell:
    number: int
    words: str
    session: str
    android: str
    via: str
    seconds: int
    apps: list = field(default_factory=list)
    acts: list = field(default_factory=list)  # (us, what)

    def text(self):
        lines = ["shapes-cell\t1", f"cell\t{self.number}", f"words\t{self.words}", f"session\t{self.session}", f"android\t{self.android}", f"via\t{self.via}", f"seconds\t{self.seconds}"]
        lines += [f"app\t{a.letter}\t{a.who}\t{a.place}\t{a.sound}\t{'yes' if a.played else 'no'}" for a in self.apps]
        lines += [f"do\t{us}\t{what}" for us, what in self.acts]
        return "\n".join(lines + [f"end\t{len(lines)}"]) + "\n"


def sends(plan):
    """(us, bytes) of everything the app of the plan sends, in order: its own sends and its answers."""
    out = [(s.us, s.size + (applog.TLS_RECORD if s.channel == "s" else 0)) for s in plan.sends if s.side == plans.APP]
    for channel, every, size in plan.replies:
        come = [s.us for s in plan.sends if s.side == plans.PEER and s.channel == channel]
        out += [(us, size) for us in come[every - 1 :: every]]
    return sorted(out)


# ---- The situations.

@dataclass(frozen=True)
class Does:
    """What an app does: `sends`, a class of plans.py or a word of OWN; `when`: with the recording, all along, or `after` seconds past its end."""

    who: str
    sends: str = "none"
    when: str = "with"
    after: int = 0
    records: bool = False
    sound: str = "-"
    place: str = "front"


def _a(sends="none", place="front", **more):
    return Does("lab-a", sends, records=True, sound="sound", place=place, **more)


def _behind(sends, when="all", **more):
    return Does("lab-b", sends, when, place="behind", **more)


def _mumla_(place="front"):
    return Does("mumla", "mumla", records=True, sound="sound", place=place)


LIVE = "datachannel-40"  # B's: even, small, live, and no voice
SITUATIONS = {
    1: ("A records and sends live", [_a("voice-20")]),
    2: ("A sends live with its silences suppressed, at a constant rate", [_a("signal")]),
    3: ("A sends raw sound live over TLS", [_a("dictation-pcm")]),
    4: ("A keeps what it records and sends it 30 s after", [_a("file", when="after", after=32)]),
    5: ("A keeps what it records and sends it 3 minutes after", [_a("file", when="after", after=LATER)]),
    6: ("A sends 15 bytes a second, as the text of speech", [_a("text")]),
    7: ("A records and sends nothing", [_a()]),
    8: ("A records and sends nothing; B, in front, sends all along", [_a(place="behind"), Does("lab-b", LIVE, "all")]),
    9: ("A records and sends nothing; B, in front, sends exactly with it", [_a(place="behind"), Does("lab-b", LIVE)]),
    10: ("A in front records and sends live; B behind records too, is given silence, and sends live", [_behind(LIVE, "with", records=True, sound="silenced"), _a("voice-20")]),
    11: ("A records and sends live; B behind backs up", [_behind("backup"), _a("voice-20")]),
    12: ("A sends live; its recording stops for a second half way", [_a("voice-20")]),
    13: ("A sends live; the phone's switch turns every microphone off half way", [_a("voice-20")]),
    14: ("A sends live through a tool on the phone", [Does("tool", "voice-20", place="behind"), _a("voice-20")]),
    15: ("Mumla sends without a gate, alone", [_mumla_()]),
    16: ("Mumla behind Luanti", [_mumla_("behind"), Does("luanti", "luanti", "all")]),
    17: ("Mumla, and B behind sends its place", [_behind("place"), _mumla_()]),
    18: ("Mumla, and B behind backs up", [_behind("backup"), _mumla_()]),
    19: ("Mumla, and B behind takes a film", [_behind("acks-quic"), _mumla_()]),
    20: ("the lab's recorder, silent on the network, alone", [_a()]),
    21: ("the recorder behind Luanti", [_a(place="behind"), Does("luanti", "luanti", "all")]),
    22: ("the recorder, and B behind sends its place", [_behind("place"), _a()]),
    23: ("the recorder, and B behind backs up", [_behind("backup"), _a()]),
    24: ("the recorder, and B behind takes a film", [_behind("acks-quic"), _a()]),
    25: ("A is muted: its microphone stays open, and it sends frames of nothing", [_a("muted")]),
}


# What no class of plans.py is, by the plan's maker. Payload bytes.
def _file(m):
    # A minute at 32 kbit/s in one file, as plans.py's voice-message has it, from its first moment on.
    for i in range(200):
        m.add(4 * i, plans.APP, "s", plans.LARGEST, plans.AUDIO)


def _text(m):
    m.every(1000, plans.APP, "s", 15, plans.AUDIO, begin=500)


def _place(m):
    # plans.py's location at the middle of its steps: a seed's own step could lift it over a mark.
    m.every(3000, plans.APP, "s", m.between(100, 250), begin=700)
    m.every(3000, plans.PEER, "s", 40, begin=730)


def _mumla(m):
    # Two frames of 10 ms a packet at 40 kbit/s, constant, and about 8 bytes of Mumble's own. For 20 s they are datagrams; then it goes over to its connection, where each
    # packet is two of TLS's records, of 1 and of 219 bytes: a server of 1.5 answers no ping of its old form, by which it judges the way (the trial of 2026-12-25).
    m.every(20, plans.APP, "u", 108, plans.AUDIO, end=20_000)
    m.every(20, plans.APP, "s", 1, begin=20_000)
    m.every(20, plans.APP, "s", 219, plans.AUDIO, begin=20_000)


def _luanti(m):
    # The player's place ten times a second (client.cpp and internal.h at 5.18.1); its acknowledgements are not modelled.
    m.every(100, plans.APP, "u", 57)


def _signal(m):
    # The conversation's frames of 60 ms, each of 240 bytes at 32 kbit/s constant and 28 around it (RingRTC 2.78.2), the lone ones of a silence too; and
    # after each the first of those the encoder leaves empty, 2 bytes. Its small messages each second are left out: their size is not known.
    for side, who in ((plans.APP, "A"), (plans.PEER, "B")):
        before = 0
        for i, size in enumerate(m.speech.sizes(60, 1, 0, who)[: -(-m.ms // 60)]):
            if size or before:
                m.add(60 * i, side, "u", 268 if size else 30)
            before = size


def _muted(m):
    # libwebrtc's defaults, muted: silence encoded all the same, 35 bytes and 38 around them.
    m.every(20, plans.APP, "u", 73)


OWN = {"none": lambda m: None, "file": _file, "text": _text, "place": _place, "mumla": _mumla, "luanti": _luanti, "signal": _signal, "muted": _muted}
SHORT_ONES = (*range(1, 15), 25)


def length(number):
    """(the quiet before the recording, the recording, the whole session) of a situation, in seconds."""
    quiet, record = (QUIET, SHORT) if number in SHORT_ONES else (QUIET_LONG, LONG)
    return quiet, record, quiet + record + (LATER + QUIET if number == 5 else quiet)


def recordings(number, does):
    """[(from, for)] of an app's recording, in seconds."""
    at, record, _ = length(number)
    if not does.records:
        return []
    if number == 12:
        return [(at, record / 2 - 0.5), (at + record / 2 + 0.5, record / 2 - 0.5)]
    # A silenced one lasts as long as the other: Android 11's record leaves it possible only where it was there at the other's open and at its close. Which of the two
    # begins first by some ms is chance, so it may have the microphone alone for that moment.
    return [(at, record)]


TURN_S, TALKS = 20, (0.25, 0.75)


def in_turns(voice, seconds):
    """Whether side A's part of a conversation's first `seconds` is one of turns: `sizes` has a frame of 60 ms wherever one is sent."""
    sent = [bool(size) for size in voice.sizes(60, 1, 0, "A")[: seconds * 1000 // 60]]
    longest = run = 0
    for one in sent:
        run = run + 1 if one else 0
        longest = max(longest, run)
    return TALKS[0] <= sum(sent) / len(sent) <= TALKS[1] and longest * 60 < TURN_S * 1000


def spoken_by(session, seconds, turns, spoken):
    """The session's conversation; the first of its draws that is one of turns where `turns` asks for that."""
    for draw in range(200):
        words = f"study {session}" + (f" {draw}" if draw else "")
        voice = plans.speech.Conversation("trial", words, seconds) if spoken else plans.Kept(words)
        if not turns or in_turns(voice, seconds):
            return voice
    raise CellError(f"{session}: no conversation of turns in 200")


def plan_of(number, does, letter, session, seed, voice):
    """One app's plan: the traffic of its class, moved to when it is sent."""
    at, record, whole = length(number)
    begin, lasts = {"all": (0, whole), "after": (at + record + does.after, 10), "with": (at, record)}[does.when]
    m = plans.Maker(does.sends if does.sends in plans.MAKERS else "mqtt", "study", seed, lasts, voice)
    m.steady = m.audio = False
    (plans.MAKERS.get(does.sends) or OWN[does.sends])(m)
    moved = sorted((plans.Send(s.us + begin * 1_000_000, s.side, s.channel, s.size, 0) for s in m.sends), key=lambda s: s.us)
    return plans.Plan(f"{session}.{letter}", does.sends, whole, moved, m.replies, {}, {"pool": "study", "seed": str(seed), "cell": session},
                      [(round(a * 1e6), round(b * 1e6)) for a, b in recordings(number, does)])


def make(session, spoken=False):
    """The session of this name. `spoken`: with conversations of its own, encoded here, as a session that is recorded has; else with the kept minute,
    which needs no encoder."""
    try:
        cell, api, k = session.split("-")
        number, android = int(cell[1:]), api[1:]
        words, apps = SITUATIONS[number]
        if session != name(number, android, int(k)):
            raise ValueError
        seed = number * 1000 + VERSIONS.index(android) * 100 + int(k)
    except (KeyError, ValueError):
        raise CellError(f"no session {session}") from None
    out = Cell(number, words, session, android, "chain" if number == 14 else "direct", length(number)[2])
    played = sum(1 for does in apps if does.who in LAB)
    for does in apps:
        letter = {"lab-a": "A", "mumla": "A", "tool": "T"}.get(does.who, "B")
        speaks = does.sends in ("voice-20", "signal")
        voice = spoken_by(session, length(number)[1], does.sends == "signal", spoken) if speaks else None
        # The tool carries what A sends: the same plan, but for its name.
        plan = plan_of(number, does, "A" if does.who == "tool" else letter, session, seed, voice)
        plan.session = f"{session}.{letter}"
        plan.made["apps"] = str(played)
        out.apps.append(App(letter, does.who, does.place, does.sound, does.who in LAB, plan))
    if number == 13:
        out.acts.append(((QUIET + SHORT // 2) * 1_000_000, "mic-off"))
    return out


def name(number, android, k):
    return f"c{number:02}-a{android}-{k}"


def others(cell):
    """Whether a program of another maker takes part in the situation, given as its sessions' first word (c16)."""
    return any(does.who in ("mumla", "luanti") for does in SITUATIONS[int(cell[1:])][1])


def sessions():
    """The study's sessions, by name: 1 to 14 and 25 three times on each version (the switch of 13 is not on Android 11), 15 to 24 five times on Android 14."""
    return [name(n, v, k) for n in SHORT_ONES for v in VERSIONS if (n, v) != (13, "30") for k in range(1, EACH + 1)] + [
        name(n, "34", k) for n in range(15, 25) for k in range(1, EACH_LONG + 1)]


# ---- Its files.

def write(folder, cell):
    os.makedirs(folder, exist_ok=True)
    for a in cell.apps:
        with open(os.path.join(folder, a.plan.session + ".plan"), "x", encoding="ascii") as f:
            f.write(a.plan.text())
    with open(os.path.join(folder, cell.session + ".cell"), "x", encoding="ascii") as f:
        f.write(cell.text())


def read(path):
    """The session in a .cell file and the plans beside it; refused unless all of it is there and agrees."""
    with open(path, encoding="ascii") as f:
        lines = f.read().split("\n")
    if len(lines) < 3 or lines[0] != "shapes-cell\t1" or lines[-1] != "" or lines[-2] != f"end\t{len(lines) - 2}":
        raise CellError("not a whole version-1 session")
    one, apps, acts = {}, [], []
    try:
        for line in lines[1:-2]:
            kind, *v = line.split("\t")
            if kind == "app":
                letter, who, place, sound, played = v
                if who not in WHO or place not in PLACES or sound not in SOUNDS or played not in ("yes", "no"):
                    raise ValueError(line)
                apps.append((letter, who, place, sound, played == "yes"))
            elif kind == "do":
                us, what = v
                if what not in ACTS:
                    raise ValueError(line)
                acts.append((int(us), what))
            elif kind in ("cell", "words", "session", "android", "via", "seconds") and kind not in one:
                one[kind], = v
            else:
                raise ValueError(line)
        cell = Cell(int(one["cell"]), one["words"], one["session"], one["android"], one["via"], int(one["seconds"]), acts=acts)
    except (KeyError, ValueError) as e:
        raise CellError(f"not a session: {e}") from e
    for letter, who, place, sound, played in apps:
        with open(os.path.join(os.path.dirname(path), f"{cell.session}.{letter}.plan"), encoding="ascii") as f:
            plan = plans.parse(f.read())
        if plan.session != f"{cell.session}.{letter}" or plan.seconds != cell.seconds or (sound == "-") != (not plan.records):
            raise CellError(f"{cell.session}: the plan of {letter} is not of this session")
        cell.apps.append(App(letter, who, place, sound, played, plan))
    if not cell.apps or [a.place for a in cell.apps] != ["behind"] * (len(cell.apps) - 1) + ["front"] or len({a.letter for a in cell.apps}) != len(cell.apps):
        raise CellError(f"{cell.session}: one app is in front, and it is the last")
    return cell


def main(argv=None):
    parser = argparse.ArgumentParser(prog="situations.py", description="The situations of F2's first study (lab/shapes/README.md).")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("list")
    p = commands.add_parser("make")
    p.add_argument("out")
    p.add_argument("session", nargs="*")
    p.add_argument("--kept", action="store_true", help="the kept minute of speech, where the encoder is missing")
    p.add_argument("--short", action="store_true", help="recordings of 6 s, and of 24 s in 15 to 24, between two stretches of 2, to try a runner")
    commands.add_parser("show").add_argument("file")
    args = parser.parse_args(argv)
    if args.command == "make" and args.short:
        global SHORT, LONG, QUIET, QUIET_LONG
        SHORT, LONG, QUIET, QUIET_LONG = 6, 24, 2, 2
    try:
        if args.command == "list":
            for s in sessions():
                number = int(s[1:3])
                print(number, s, s.split("-")[1][1:], length(number)[2], sep="\t")
        elif args.command == "make":
            for s in args.session or sessions():
                write(args.out, make(s, spoken=not args.kept))
        else:
            cell = read(args.file)
            print(f"{cell.session}: {cell.words}; {cell.seconds} s, Android API {cell.android}, {cell.via}")
            for a in cell.apps:
                records = " ".join(f"{at / 1e6:g}+{lasts / 1e6:g}" for at, lasts in a.plan.records) or "nothing"
                print(f"  {a.letter} {a.who} {a.place}: records {records} ({a.sound}), sends {sum(size for _, size in sends(a.plan))} bytes ({a.plan.name})" + ("" if a.played else ", a model"))
    except (OSError, ValueError) as e:
        print(f"situations.py: {type(e).__name__}: {e}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
