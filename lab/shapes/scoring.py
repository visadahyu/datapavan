# SPDX-License-Identifier: Apache-2.0
"""Scores R1 and R0 on labelled sessions, at the unit a user would see: the statement.

A session is a folder with its trace's files and `session.json`:

    {"format": 1, "session": "NAME", "class": "voice-20", "split": "training", "family": "WHO MADE THE SENDER",
     "condition": {"network": "wifi", "screen": "off"}, "uid": 10001, "from_ms": 0, "to_ms": 600000,
     "steady_ms": [[0, 600000]], "audio_ms": [[0, 600000]], "sends": {"made": 30000, "late": 0, "failed": 0, "uncounted": 0},
     "files": [{"name": "trace-0.bin", "sha256": "..."}]}

`sends`: how many the app made, left out for lateness and saw fail, and how many of its datagrams the trace lacks; a row gives
their shares, since a miss may be theirs and not the rule's. Times are ms since the trace's start. `steady_ms` and `audio_ms` say where the lab app's own log has the class's two
labels hold (classes.py). The split is training, heldout, external or test (made up, for the tools' tests).

What is scored, for each class, condition and family apart and never over them together:
- **False statements an hour.** A statement is right when at least half of the window that raised it lies in steady
  seconds, else false. The hours are those of the session outside its steady seconds. Beside it, the share of those hours
  in which a statement showed: one false statement may last an hour.
- **Missed episodes.** An episode is a steady interval of at least one window; it is missed when no statement spans at
  least half a window of it. Episodes come in clusters, their sessions.
- **The time to the first statement** of a session's first episode, from the episode's start.
- **The share of episodes' time shown**, from each statement's first showing to the check that ends it.
- **Sessions with a statement**, whatever the label: beside the audio label, the secondary target's co-occurrence.
A session is void, and listed, when its trace dropped packets, its engine started afresh or its wall clock moved.
"""
import hashlib
import json
import os
from dataclasses import dataclass, field

import classes
import counters
import intervals
import rules
import tracefile

SPLITS = ("training", "heldout", "external", "test")
KEYS = {"format", "session", "class", "split", "family", "condition", "uid", "from_ms", "to_ms", "steady_ms", "audio_ms", "sends", "files"}
SENDS = ("made", "late", "failed", "uncounted")


class SessionError(ValueError):
    """A session whose label or files cannot be used."""


@dataclass
class Session:
    """A labelled session and its trace."""

    label: dict
    trace: tracefile.Trace


@dataclass
class Scored:
    """What one session gives the table. Times in seconds."""

    outside: int = 0
    outside_shown: int = 0
    statements: int = 0
    false: int = 0
    episodes: int = 0
    missed: int = 0
    first: float | None = None
    episode_seconds: int = 0
    shown_seconds: int = 0
    windows: int = 0
    held: int = 0
    sends: dict = field(default_factory=lambda: dict.fromkeys(SENDS, 0))


@dataclass
class Row:
    """The sessions of one class, condition and family."""

    key: tuple
    sessions: list = field(default_factory=list)


def check_label(label):
    """Refuses a label that is not whole, or that its class contradicts."""
    if set(label) != KEYS or label["format"] != 1:
        raise SessionError(f"keys {sorted(set(label) ^ KEYS)} missing or unknown, or another format")
    name = f"{label['session']}: "
    if label["class"] not in classes.CLASSES:
        raise SessionError(name + f"unknown class {label['class']}")
    if label["split"] not in SPLITS:
        raise SessionError(name + f"unknown split {label['split']}")
    if not 0 <= label["from_ms"] < label["to_ms"]:
        raise SessionError(name + "no time")
    if set(label["sends"]) != set(SENDS) or any(not isinstance(n, int) or n < 0 for n in label["sends"].values()):
        raise SessionError(name + "sends without their four counts")
    steady, audio = classes.CLASSES[label["class"]]
    for key, may in (("steady_ms", steady), ("audio_ms", audio)):
        last = label["from_ms"]
        for a, b in label[key]:
            if not last <= a < b <= label["to_ms"]:
                raise SessionError(name + f"{key} out of order or outside the session")
            last = b
        if label[key] and not may:
            raise SessionError(name + f"{key} for a class that is never so")
    if audio and not label["audio_ms"]:
        raise SessionError(name + "an audio class without audio_ms")
    if steady and not label["steady_ms"] and not label["class"].endswith("-dtx"):
        raise SessionError(name + "a steady class without steady_ms")


def load_label(folder):
    """The label of the session in `folder`."""
    with open(os.path.join(folder, "session.json"), encoding="utf-8") as f:
        label = json.load(f)
    check_label(label)
    return label


def load(folder):
    """The session in `folder`, its files checked against their hashes."""
    label = load_label(folder)
    blobs = []
    for entry in label["files"]:
        if os.path.basename(entry["name"]) != entry["name"]:
            raise SessionError(f"{label['session']}: a file outside its folder")
        with open(os.path.join(folder, entry["name"]), "rb") as f:
            blobs.append(f.read())
        if hashlib.sha256(blobs[-1]).hexdigest() != entry["sha256"]:
            raise SessionError(f"{label['session']}: {entry['name']} is not the file the label names")
    trace = tracefile.decode(blobs)
    if trace.synthetic != (label["split"] == "test"):
        raise SessionError(f"{label['session']}: synthetic traces are for the split test, and only they")
    return Session(label, trace)


def void(trace):
    """Why the trace cannot be scored, or None."""
    if trace.dropped:
        return f"{trace.dropped} packets dropped"
    if counters.clock_moved(trace):
        return "the wall clock moved, or an engine started afresh"
    return None


def _seconds(start_ms, interval):
    """The whole seconds of the wall clock inside `interval`, ms since the trace's start at `start_ms`."""
    return range(-(-(start_ms + interval[0]) // 1000), (start_ms + interval[1]) // 1000)


def _common(a, b):
    """How many seconds two ranges share."""
    return max(0, min(a.stop, b.stop) - max(a.start, b.start))


def times(label, wall_start):
    """The session's whole seconds, and those of each of its steady intervals, on the wall clock of its counts."""
    return _seconds(wall_start, (label["from_ms"], label["to_ms"])), [_seconds(wall_start, i) for i in label["steady_ms"]]


def raised_within(stated, whole):
    """Whether a statement first shown at `stated` is the session's: its window may reach into the second the session began
    in."""
    return whole.start < stated <= whole.stop


def is_false(first, stated, steady, window_s):
    """Whether less than half of the window that raised a statement lies in steady seconds. In whole numbers, twice the
    seconds shared against the window."""
    return 2 * sum(_common(range(first, stated), i) for i in steady) < window_s


def finds(first, end, episode, window_s):
    """Whether a statement spans at least half a window of an episode."""
    return 2 * _common(range(first, end), episode) >= window_s


def score(session, r1, r0):
    """What the session gives the table."""
    label, start = session.label, session.trace.wall_start
    whole, steady = times(label, start)
    out = Scored(outside=len(whole) - sum(len(s) for s in steady), sends=label["sends"])
    said = []
    for run in counters.derive(session.trace.events, r1.small_max, r1.counting):
        said += [s for s in rules.statements(run, r1) if s.uid == label["uid"] and raised_within(s.stated, whole)]
    out.statements = len(said)
    out.false = sum(1 for s in said if is_false(s.first, s.stated, steady, r1.window_s))
    # From the end of the window that raised it to the check that ends it, a second after the last that held it, and its hold.
    shown = {t for s in said for t in range(s.stated, s.end + 1 + r1.hold_s)}
    out.outside_shown = len(shown.intersection(whole)) - sum(len(shown.intersection(s)) for s in steady)
    for interval, seconds in zip(label["steady_ms"], steady):
        if len(seconds) < r1.window_s:
            continue
        spans = [s for s in said if finds(s.first, s.end, seconds, r1.window_s)]
        if out.episodes == 0 and spans:
            out.first = (spans[0].stated * 1000 - start - interval[0]) / 1000
        out.episodes += 1
        out.missed += not spans
        out.episode_seconds += len(seconds)
        out.shown_seconds += len(shown.intersection(seconds))
    # A session with no packet at all has windows too, none held.
    for run in counters.derive(session.trace.events, 0, r0.counting) or [counters.Run()]:
        judged = rules.two_way(run, r0, start + label["from_ms"], start + label["to_ms"])
        out.windows += len(judged)
        out.held += sum(1 for _, held in judged if held)
    return out


def table(sessions, r1, r0):
    """(rows, voids): the sessions, one at a time as they come, scored by class, condition and family; and (name, why) of each that is void."""
    rows, voids = {}, []
    for s in sessions:
        why = void(s.trace)
        if why:
            voids.append((s.label["session"], why))
            continue
        condition = ",".join(f"{k}={v}" for k, v in sorted(s.label["condition"].items())) or "-"
        key = (s.label["class"], condition, s.label["family"])
        rows.setdefault(key, Row(key)).sessions.append(score(s, r1, r0))
    order = list(classes.CLASSES)
    return sorted(rows.values(), key=lambda r: (order.index(r.key[0]), r.key[1:])), voids


COLUMNS = (
    "class", "steady", "audio", "condition", "family", "sessions", "statements", "outside_hours", "false", "false_per_hour",
    "poisson_low", "poisson_high", "nb_low", "nb_high", "outside_shown_share", "episodes", "missed", "miss_share", "miss_low", "miss_high",
    "first_median_s", "first_max_s", "shown_share", "sessions_stated", "stated_low", "stated_high",
    "r0_windows", "r0_held", "r0_share", "r0_low", "r0_high", "late_share", "failed_share", "uncounted_share",
)
NO_BOUND = 3600  # a statement each second: a rate above it bounds nothing


def cells(row):
    """The row's columns as text; "-" where the sessions cannot give one."""
    name, condition, family = row.key
    s, n = row.sessions, len(row.sessions)
    steady, audio = classes.CLASSES[name]
    c = dict.fromkeys(COLUMNS, "-")
    c.update({"class": name, "steady": _yes(steady), "audio": _yes(audio), "condition": condition, "family": family,
              "sessions": n, "statements": sum(x.statements for x in s)})
    hours = sum(x.outside for x in s) / 3600
    c["outside_hours"], c["false"] = f"{hours:.2f}", sum(x.false for x in s)
    if hours:
        low, high = intervals.poisson(c["false"], hours)
        c.update(false_per_hour=rate(c["false"] / hours), poisson_low=rate(low), poisson_high=rate(high))
        c["outside_shown_share"] = f"{sum(x.outside_shown for x in s) / sum(x.outside for x in s):.3f}"
        exposed = [x for x in s if x.outside]
        fit = intervals.negative_binomial([x.false for x in exposed], [x.outside / 3600 for x in exposed])
        if fit:
            c.update(nb_low=rate(fit[2]), nb_high=rate(fit[3]))
    with_episodes = [x for x in s if x.episodes]
    c["episodes"], c["missed"] = sum(x.episodes for x in s), sum(x.missed for x in s)
    if with_episodes:
        c["miss_share"] = f"{c['missed'] / c['episodes']:.3f}"
        bounds(c, "miss", intervals.cluster_wilson([x.missed for x in with_episodes], [x.episodes for x in with_episodes]))
        c["shown_share"] = f"{sum(x.shown_seconds for x in s) / sum(x.episode_seconds for x in s):.3f}"
        firsts = sorted(x.first for x in s if x.first is not None)
        # A first episode with no statement has no time to it: it is among the missed, and not in the median.
        if firsts:
            c["first_median_s"] = f"{(firsts[(len(firsts) - 1) // 2] + firsts[len(firsts) // 2]) / 2:.1f}"
            c["first_max_s"] = f"{firsts[-1]:.1f}"
    c["sessions_stated"] = sum(1 for x in s if x.statements)
    bounds(c, "stated", intervals.wilson(c["sessions_stated"], n))
    judged = [x for x in s if x.windows]
    if judged:
        c["r0_windows"], c["r0_held"] = sum(x.windows for x in judged), sum(x.held for x in judged)
        c["r0_share"] = f"{c['r0_held'] / c['r0_windows']:.3f}"
        bounds(c, "r0", intervals.cluster_wilson([x.held for x in judged], [x.windows for x in judged]))
    sends = {k: sum(x.sends[k] for x in s) for k in SENDS}
    due = sends["made"] + sends["late"] + sends["failed"]
    if due:
        c.update({f"{k}_share": f"{sends[k] / due:.4f}" for k in SENDS[1:]})
    return [str(c[k]) for k in COLUMNS]


def _yes(label):
    return "yes" if label else "no"


def rate(x):
    """A rate an hour as text; "none" where it is no bound at all."""
    return "none" if x > NO_BOUND else f"{x:.3f}"


def bounds(c, name, interval, form="{:.3f}".format):
    """Writes an interval, where there is one, into the columns NAME_low and NAME_high."""
    if interval:
        c[f"{name}_low"], c[f"{name}_high"] = map(form, interval)


def registration(path):
    """(registered_ms, R1, R0) of a registration's JSON: {"registered_ms": N, "r1": {...}, "r0": {...}}."""
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    return data["registered_ms"], rules.from_json(rules.R1, data["r1"]), rules.from_json(rules.R0, data["r0"])


def may_score(labels, registered_ms):
    """The one split of the sessions with these labels. Refused: none; two splits together; a held-out or external session
    with no registration."""
    splits = {label["split"] for label in labels}
    if len(splits) != 1:
        raise SessionError(f"one split at a time, not {sorted(splits) or 'none'}")
    split, = splits
    if split in ("heldout", "external") and registered_ms is None:
        raise SessionError(f"{split} sessions are read only by registered rules (--registration)")
    return split


def recorded_after(session, registered_ms):
    """The session; refused where it is held out and was recorded before the registration."""
    if session.label["split"] == "heldout" and session.trace.wall_start <= registered_ms:
        raise SessionError(f"recorded before the registration: {session.label['session']}")
    return session
