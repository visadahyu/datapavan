# SPDX-License-Identifier: Apache-2.0
"""Sessions of the study on the phone made by arithmetic, for the tests of this folder and for its stand-in of the phone: what the recorder's log, the engine's trace and the
observer say of a plan played to the microsecond. Their words are those that the real ones gave on Android 11 in study 1."""
import dataclasses
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [os.path.dirname(HERE), os.path.dirname(os.path.dirname(HERE))]
import applog  # noqa: E402
import plans  # noqa: E402
import synthetic  # noqa: E402
from tracefile import Packet  # noqa: E402

RECORDERS = {"A": "org.visadahyu.lab.recorder.a", "B": "org.visadahyu.lab.recorder.b"}
UIDS = {"A": 10301, "B": 10302}
KEYS = {"A": 41, "B": 33}
FIRST_MS = 19  # B's recording begins so long before A's, as in study 1's c10-a30-1


def played(plan, letter, zero, sound, first=FIRST_MS, alone=1):
    """(the app's log, its packets with `us` since the plan's start, its recordings [(key, begun, closed, [(at, silenced)])] in ms) of a plan that begins at `zero`. `sound`: what Android
    gives its recording, "sound" or "silenced"; a silenced one has the microphone for `alone` ms before that."""
    trace, log = synthetic.play(plan)
    marks = list(zip((-250_000, plan.seconds * 1_000_000 + 250_000), applog.mark_sizes(plan.sha256())))
    packets = [Packet(us, 0, 9, 0, False, size, size + 28) for us, size in marks] + trace.events
    packets = [dataclasses.replace(p, uid=UIDS[letter], wall=zero + p.us // 1000) for p in packets]
    lines = ["shapes-log\t1", f"session\t{plan.session}", f"plan\t{plan.sha256()}", "family\tshell", f"m\t{marks[0][0]}\t{marks[0][1]}", f"clock\t{zero}\t1", "w\t100\t0\t1\t0"]
    lines += [f"s\t{us}\t{i}" for us, i in log.sent] + [f"r\t{us}\tu\t{size}" for us, size in replies(plan)]
    lines += [f"clock\t{zero + plan.seconds * 1000}\t2", f"w\t{plan.seconds * 1_000_000}\t0\t1\t0", f"m\t{marks[1][0]}\t{marks[1][1]}"]
    recordings, key = [], KEYS[letter]
    for us, lasts in plan.records:
        begun, closed = us + 40_000 - (first * 1000 if letter == "B" else 0), us + lasts + 40_000
        silent = sound == "silenced"
        lines += [f"a\t{us - 900_000}\t{us}", f"o\t{begun}\t{key}", *([f"i\t{begun + 100_000}\t{key}\t0", f"i\t{begun + alone * 1000}\t{key}\t1"] if silent and alone > 100 else [
            f"i\t{begun + 100_000}\t{key}\t{int(silent)}"]), f"c\t{closed}\t{key}", f"n\t{key}\t{lasts // 1000 * 32}"]
        ms = lambda at: zero + at // 1000
        recordings.append((key, ms(begun), ms(closed), [(ms(begun), False), (ms(begun) + alone, True)] if silent else [(ms(begun), False)]))
        key += 8
    text = "\n".join([*lines, f"end\t{len(lines)}"]) + "\n"
    return text, sorted(packets, key=lambda p: p.us), recordings


def replies(plan):
    out = []
    for channel, every, size in plan.replies:
        come = [s.us for s in plan.sends if s.side == plans.PEER and s.channel == channel]
        out += [(us, size) for us in come[every - 1 :: every]]
    return out


def observer(recordings, first, others=(), granted="true"):
    """The observer's dump: `recordings`, [(letter, key, begun, closed, silenced)]; `first`, when it began; `others`, more lines, as of the phone's own apps."""
    word = lambda silent: "true" if silent else "false"
    lines, timeline = [], [(first, f"sensor-mode at={first} mode=NORMAL by=start"), (first, f"sensor-ops-grant at={first} granted={granted}"), (first, f"sensor-recordings at={first} list=-")]
    for n, (letter, key, begun, closed, silenced) in enumerate(sorted(recordings, key=lambda r: r[2]), 1):
        app = RECORDERS[letter]
        lines.append(f"sensor-session n={n} kind=mic key={key} source=MIC start={begun} end={closed} silenced=" + "|".join(f"{at}:{word(silent)}" for at, silent in silenced)
                     + f" screen_start=on lock_start=unlocked mode_start=NORMAL screen_end=on lock_end=unlocked mode_end=NORMAL candidates={app}/fgs-typed+in-use/granted/1;com.example.bank/keyboard/denied/6"
                     f" candidates_end={app}/fgs-typed+in-use/granted/1")
        entry = f"op=record_audio app={app} uid={UIDS[letter]} mode=0 running={{}} fg={begun}:{{}} bg=- states=200:{begun}:{{}} parts=200/1/0:{begun}:{{}}"
        now = sum(1 for other in recordings if other[2] <= begun < other[3])
        left = sum(1 for other in recordings if other[2] <= closed < other[3])
        for at, on, lasts, running in ((begun, "true", 1, now), (closed, "false", closed - begun, left)):
            timeline += [(at, f"sensor-recordings at={at} list={key}:MIC:{word(silenced[-1][1])}"), (at + 1, f"sensor-ops-change at={at + 1} prev={at - 20} " + entry.format(on, lasts, lasts, lasts)),
                         (at + 1, f"sensor-ops-edge at={at} kind=mic read={at + 1} grant={granted} running={running} took_us=300")]
    # A line of an earlier time and one of the same moment keep their order, as the observer writes them.
    lines += [text for _, text in sorted(timeline, key=lambda line: line[0])] + list(others)
    return "\n".join([*lines, "sensor-ops-stats op=record_audio readings=9 failed=0 median_us=414 p95_us=628 max_us=10490", "sensor-ops-stats op=camera readings=9 failed=0 median_us=61 p95_us=140 max_us=5365"]) + "\n"


def peers_word(plan, lost=0, more=0):
    """peer.txt of a plan whose datagrams all came but `lost`, and `more` besides."""
    n, size = {}, {}
    for channel, each in [(s.channel, s.size) for s in plan.sends if s.side == plans.APP] + [("u", size) for _, size in replies(plan)]:
        n[channel], size[channel] = n.get(channel, 0) + 1, size.get(channel, 0) + each
    if "u" in n:
        mean = size["u"] // n["u"]
        n["u"], size["u"] = n["u"] - lost + more, size["u"] - (lost - more) * mean
    return "".join(f"received {c} {n[c]} {size[c]}\n" for c in sorted(n)) + "late 0\n" + f"sends {sum(1 for s in plan.sends if s.side == plans.PEER)}\n"


def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)


def as_json(packets):
    return [[p.us, p.flow, p.down, p.payload, p.wire, p.protocol] for p in packets]


def from_json(path):
    with open(path, encoding="ascii") as f:
        return json.load(f)
