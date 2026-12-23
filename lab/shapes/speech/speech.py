#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The sizes and moments of real speech packets, made with no person's voice: a made-up conversation is spoken by a program
(Flite, two of its voices), and each side is encoded with Opus as a voice app would, frame by frame.

A session that is recorded has a conversation of its own, from its seed (`Conversation`; talk.py). The tables below, all of the one
conversation of script.tsv, are what the tests read, and what shows that this computer still makes the same.

    python3 -I lab/shapes/speech/speech.py make OUT       every table of `CONFIGS` into OUT
    python3 -I lab/shapes/speech/speech.py check          makes them again and compares them with tables.sha256 and with
                                                          tables/, the first minute of six of them, which the tests read

It uses the libraries already on the computer: libflite.so.1 with its voices slt and rms, and libopus.so.0. The tables of
tables.sha256 were made with the versions its first line names, on an x86-64 processor; another version, or a processor for which
Opus takes other instructions, may give other sizes, so `check` says NOT RUN where the version differs.

A side that does not speak is not digital silence: a quiet even noise lies under both, or no codec would show its
silence suppression as it works on a microphone's sound. With DTX the encoder answers with one or two bytes for a frame that
need not be sent; the table holds 0 for it.

A table is text: a line of names, a line of values, then the frames' sizes in order, 20 to a line. Sizes are the Opus
payload alone; plans.py adds what RTP and SRTP add.
"""
import array
import ctypes as C
import hashlib
import os
import random
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import talk  # noqa: E402

SCRIPT = os.path.join(HERE, "script.tsv")
TABLES = os.path.join(HERE, "tables")
SUMS = os.path.join(HERE, "tables.sha256")
RATE = 16000
VOICES = {"A": "slt", "B": "rms"}
# Held-out conversations are other texts in other voices.
POOL_VOICES = {"training": VOICES, "trial": VOICES, "heldout": {"A": "awb", "B": "kal16"}}
BITRATE = 32000  # what WebRTC asks of Opus for one channel of wide-band speech
LOSS = 10  # the loss in per cent the encoder is told of where it adds error correction
CONFIGS = [(ms, dtx, fec) for ms in (20, 40, 60) for dtx in (0, 1) for fec in (0, 1)]

VOIP = 2048  # OPUS_APPLICATION_VOIP
SET_BITRATE, SET_FEC, SET_LOSS, SET_DTX = 4002, 4012, 4014, 4016


class Wave(C.Structure):
    """Flite's cst_wave."""

    _fields_ = [("type", C.c_char_p), ("rate", C.c_int), ("samples", C.c_int), ("channels", C.c_int), ("data", C.POINTER(C.c_short))]


class Unavailable(Exception):
    """A library of the two is not on this computer."""


def script():
    """The conversation: (side, pause in ms, text) of each turn."""
    turns = []
    with open(SCRIPT, encoding="utf-8") as f:
        for line in f:
            if not line.startswith("#"):
                side, pause, text = line.rstrip("\n").split("\t")
                turns.append((side, int(pause), text))
    return turns


def _library(name):
    try:
        return C.CDLL(name)
    except OSError as e:
        raise Unavailable(name) from e


def opus():
    """libopus, and its version's name."""
    lib = _library("libopus.so.0")
    lib.opus_get_version_string.restype = C.c_char_p
    lib.opus_encoder_create.restype = C.c_void_p
    lib.opus_encoder_destroy.argtypes = [C.c_void_p]
    lib.opus_encode.argtypes = [C.c_void_p, C.POINTER(C.c_short), C.c_int, C.POINTER(C.c_ubyte), C.c_int]
    return lib, lib.opus_get_version_string().decode("ascii")


def speak(turns, voices_of=None, pace=None, until=None):
    """Each side's sound as 16-bit samples at RATE, both as long as the conversation, which ends with `turns` or, where they go on,
    past `until` seconds. `pace`: how far each side's words are stretched."""
    names = voices_of or VOICES
    flite = _library("libflite.so.1")
    flite.flite_init()
    flite.flite_text_to_wave.restype = C.POINTER(Wave)
    flite.flite_text_to_wave.argtypes = [C.c_char_p, C.c_void_p]
    flite.delete_wave.argtypes = [C.POINTER(Wave)]
    voices = {}
    flite.feat_set_float.argtypes = [C.c_void_p, C.c_char_p, C.c_float]
    for side, name in names.items():
        register = getattr(_library(f"libflite_cmu_us_{name}.so.1"), f"register_cmu_us_{name}")
        register.restype = C.c_void_p
        voices[side] = register(None)
        # cst_voice: its name, then its features. A voice is one object however often it is asked for, so the pace is always set.
        features = C.cast(voices[side], C.POINTER(C.c_void_p))[1]
        flite.feat_set_float(features, b"duration_stretch", (pace or {}).get(side, 1.0))
    said, end = [], 0
    for side, pause, text in turns:
        if until and end > until * RATE:
            break
        wave = flite.flite_text_to_wave(text.encode("ascii"), voices[side])
        if wave.contents.rate != RATE or wave.contents.channels != 1:
            raise ValueError("a voice of another rate")
        samples = array.array("h", wave.contents.data[: wave.contents.samples])
        flite.delete_wave(wave)
        begin = max(0, end + pause * RATE // 1000)
        said.append((side, begin, samples))
        end = max(end, begin + len(samples))
    sound = {}
    for side in names:
        # Even noise of up to 8 either way, under the voice: about 75 dB below the loudest sample there is.
        noise = random.Random(f"noise {side}").randbytes(end)
        track = array.array("h", [(b & 15) - 8 for b in noise])
        for who, begin, samples in said:
            if who == side:
                for i, s in enumerate(samples, begin):
                    track[i] = max(-32768, min(32767, track[i] + s))
        sound[side] = track
    return sound


def encode(lib, samples, frame_ms, dtx, fec):
    """The size of each whole frame of `samples`, 0 where DTX sends none."""
    error = C.c_int()
    encoder = C.c_void_p(lib.opus_encoder_create(RATE, 1, VOIP, C.byref(error)))
    if error.value:
        raise ValueError(f"opus_encoder_create: {error.value}")
    try:
        for request, value in ((SET_BITRATE, BITRATE), (SET_DTX, dtx), (SET_FEC, fec), (SET_LOSS, LOSS if fec else 0)):
            if lib.opus_encoder_ctl(encoder, C.c_int(request), C.c_int(value)):
                raise ValueError(f"opus_encoder_ctl: {request}")
        n = RATE * frame_ms // 1000
        out, sizes = (C.c_ubyte * 4000)(), []
        whole = (C.c_short * len(samples)).from_buffer_copy(samples)
        for at in range(0, len(samples) - n + 1, n):
            frame = C.cast(C.byref(whole, 2 * at), C.POINTER(C.c_short))
            size = lib.opus_encode(encoder, frame, n, out, len(out))
            if size < 0:
                raise ValueError(f"opus_encode: {size}")
            sizes.append(size if size > 2 else 0)
        return sizes
    finally:
        lib.opus_encoder_destroy(encoder)


class Conversation:
    """One session's own conversation, at least `seconds` long: the frames' sizes of each side, as the tables hold them."""

    def __init__(self, pool, seed, seconds):
        talked = talk.turns(pool, seed)
        pace = next(talked)
        self.lib, _ = opus()
        self.sound = speak(talked, POOL_VOICES[pool], pace, seconds + 1)
        self.known = {}

    def sizes(self, frame_ms, dtx, fec, side):
        key = (frame_ms, dtx, fec, side)
        if key not in self.known:
            self.known[key] = encode(self.lib, self.sound[side], *key[:3])
        return self.known[key]


def name(frame_ms, dtx, fec, side):
    return f"opus-{frame_ms}{'-dtx' if dtx else ''}{'-fec' if fec else ''}-{side}.txt"


def table(version, frame_ms, dtx, fec, side, sizes):
    """A table's text."""
    lines = ["encoder\tframe_ms\tdtx\tfec\tbitrate\tside", f"{version}\t{frame_ms}\t{dtx}\t{fec}\t{BITRATE}\t{side}"]
    lines += [" ".join(map(str, sizes[i : i + 20])) for i in range(0, len(sizes), 20)]
    return "\n".join(lines) + "\n"


def read_table(path):
    """(its values by name, its sizes)."""
    with open(path, encoding="ascii") as f:
        names, values, *rows = f.read().splitlines()
    return dict(zip(names.split("\t"), values.split("\t"))), [int(x) for row in rows for x in row.split()]


def make(out):
    """Writes every table into the folder `out`: about a minute's work."""
    lib, version = opus()
    sound = speak(script())

    def one(config, side):
        text = table(version, *config, side, encode(lib, sound[side], *config))
        with open(os.path.join(out, name(*config, side)), "w", encoding="ascii") as f:
            f.write(text)

    with ThreadPoolExecutor(4) as pool:  # Opus runs outside Python's lock
        for done in [pool.submit(one, config, side) for config in CONFIGS for side in VOICES]:
            done.result()
    return version


def excerpt(path):
    """The first minute of a table, its frames still 20 to a line."""
    values, _ = read_table(path)
    with open(path, encoding="ascii") as f:
        lines = f.read().splitlines()
    return "\n".join(lines[: 2 + 60_000 // int(values["frame_ms"]) // 20]) + "\n"


def sums(folder, version):
    """tables.sha256's text for the tables in `folder`."""
    lines = [f"# {version}, Flite's voices {' and '.join(VOICES.values())}, x86-64"]
    for config in CONFIGS:
        for side in VOICES:
            with open(os.path.join(folder, name(*config, side)), "rb") as f:
                lines.append(f"{hashlib.sha256(f.read()).hexdigest()}  {name(*config, side)}")
    return "\n".join(lines) + "\n"


def check():
    """What differs from tables.sha256 as (whether it ran, words)."""
    with open(SUMS, encoding="ascii") as f:
        kept = f.read()
    try:
        with tempfile.TemporaryDirectory() as folder:
            version = make(folder)
            now = sums(folder, version)
            first = {n: excerpt(os.path.join(folder, n)) for n in os.listdir(TABLES)}
    except Unavailable as e:
        return False, f"{e} is not on this computer"
    if now.splitlines()[0] != kept.splitlines()[0]:
        return False, f"made with {kept.splitlines()[0][2:]}, not {version}"
    different = [a.split()[-1] for a, b in zip(kept.splitlines(), now.splitlines()) if a != b]
    for n, text in sorted(first.items()):
        with open(os.path.join(TABLES, n), encoding="ascii") as f:
            different += [f"tables/{n}"] * (f.read() != text)
    return True, f"differ: {' '.join(different)}" if different else ""


def main(argv):
    if len(argv) == 2 and argv[0] == "make":
        os.makedirs(argv[1])
        print(sums(argv[1], make(argv[1])), end="")
        return 0
    if argv == ["check"]:
        ran, words = check()
        print(f"speech tables: {'NOT RUN: ' if not ran else ''}{words or 'the same as tables.sha256'}")
        return 1 if ran and words else 0
    print("usage: speech.py make OUT | check", file=sys.stderr)
    return 2


if __name__ == "__main__":
    try:
        sys.exit(main(sys.argv[1:]))
    except (Unavailable, OSError, ValueError) as e:
        print(f"speech.py: {type(e).__name__}: {e}", file=sys.stderr)
        sys.exit(1)
