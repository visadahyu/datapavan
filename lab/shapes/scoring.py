# SPDX-License-Identifier: Apache-2.0
"""Scores R1 and R0 on labelled sessions, at the unit a user would see: the statement.

A session is a folder with its trace's files and `session.json`, which `shapes.py label` makes (applog.py, `label`):

    {"format": 3, "session": "NAME", "class": "voice-20", "split": "training", "family": "WHO MADE THE SENDER",
     "condition": {"network": "wifi", "screen": "off"}, "made": {"pool": "training", ...}, "plan": "SHA256", "uid": 10001,
     "from_ms": 0, "to_ms": 600000, "steady_ms": [[0, 600000]], "audio_ms": [[0, 600000]],
     "sends": {"made": 30000, "late": 0, "failed": 0, "uncounted": 0, "received_pm": 1000, "resent_pm": 0, "lag_ms": 1.2, "behind_ms": 0.4},
     "by": {"engine": "...", "sender": "...", "tools": "..."}, "beside": "same", "files": [{"name": "trace-0.bin", "sha256": "..."}]}

`sends`: how many the app made, left out for lateness and saw fail, and how many of its datagrams the trace lacks; how much of the peer's
bytes came and of its own were sent again, per mille; how much later than its soonest a datagram was counted, and how late the app
came to all but one in twenty of its sends. A row gives them, since a miss may be theirs and not the rule's. Times are ms since the
trace's start. `steady_ms` and `audio_ms` say where the lab app's own log has the class's two labels hold (classes.py). The split is
training, heldout, trial (real senders, to try the chain), or test (made up, for the tools' tests). `by`: which engine counted it, which build
of the sender sent it and which tools recorded it, "-" where nobody said; sessions of two makes are not read together unsaid. `beside`: what
the run's capture has beside the engine's trace, beside.py's last word, or null where nobody compared them.

What is scored, for each class, condition and family apart and never over them together:
- **False statements an hour.** A statement is right when at least half of the window that raised it lies in steady
  seconds, else false. The hours are those of the session outside its steady seconds. Beside it, the share of those hours
  in which a statement showed: one false statement may last an hour.
- **Missed episodes.** An episode is a steady interval of at least one window; it is missed when no statement spans at
  least half a window of it. Episodes come in clusters, their sessions.
- **The time to the first statement** of a session's first episode, from the episode's start.
- **The share of episodes' time shown**, from each statement's first showing to the check that ends it.
- **Sessions with a statement**, whatever the label: beside the audio label, the secondary target's co-occurrence.
- **Sessions with a false statement.** With no event the rate's bound holds only if statements fall independently of each other; a
  fault that takes some sessions whole and not others is likelier, and this share is what bounds it.
A class that no constants could state (classes.ARITHMETIC) and that none was stated of has no bound: its zero was never at risk.

A session is void, and listed, when its trace dropped packets, its engine started afresh, its wall clock moved, too many of its sends
failed, or the capture beside it has other packets than the engine counted on a link nobody made worse; and, for a class that is not steady, when too little of it was sent or received (`Limits`): a pause cuts a steady
stretch's label, but nothing cuts the quiet hours of a class that did not happen.
"""
import hashlib
import json
import os
import time
from dataclasses import asdict, dataclass, field

import classes
import counters
import intervals
import rules
import tracefile

SPLITS = ("training", "heldout", "trial", "test")
KEYS = {"format", "session", "class", "split", "family", "condition", "made", "plan", "uid", "from_ms", "to_ms", "steady_ms", "audio_ms", "sends", "by", "beside", "files"}
BY = ("engine", "sender", "tools")
SENDS = ("made", "late", "failed", "uncounted", "received_pm", "resent_pm", "lag_ms", "behind_ms")


class SessionError(ValueError):
    """A session whose label or files cannot be used."""


@dataclass(frozen=True)
class Limits:
    """What a session must have had to be scored, per mille; registered with the rules."""

    least_made_pm: int = 950
    least_received_pm: int = 950
    most_failed_pm: int = 10

    SOURCE = {"least_made_pm": "open", "least_received_pm": "open", "most_failed_pm": "open"}

    def __post_init__(self):
        if not all(0 <= v <= 1000 for v in asdict(self).values()):
            raise ValueError("limits are per mille")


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
    sends: dict = field(default_factory=lambda: {**dict.fromkeys(SENDS, 0), "received_pm": None})


@dataclass
class Row:
    """The sessions of one class, condition and family."""

    key: tuple
    sessions: list = field(default_factory=list)
    compared: int = 0  # how many of them the capture agrees with


def check_label(label):
    """Refuses a label that is not whole, or that its class contradicts."""
    if set(label) != KEYS or label["format"] != 3:
        raise SessionError(f"keys {sorted(set(label) ^ KEYS)} missing or unknown, or another format")
    name = f"{label['session']}: "
    if label["class"] not in classes.CLASSES:
        raise SessionError(name + f"unknown class {label['class']}")
    if label["split"] not in SPLITS:
        raise SessionError(name + f"unknown split {label['split']}")
    if not 0 <= label["from_ms"] < label["to_ms"]:
        raise SessionError(name + "no time")
    if set(label["sends"]) != set(SENDS) or any(not isinstance(n, (int, float)) or n < 0 for k, n in label["sends"].items() if (k, n) != ("received_pm", None)):
        raise SessionError(name + "sends without their counts")
    if set(label["by"]) != set(BY) or not all(isinstance(v, str) and v for v in label["by"].values()) or not isinstance(label["beside"], str | None):
        raise SessionError(name + "without who made it")
    if label["split"] != "test" and label["made"].get("pool") != label["split"]:
        raise SessionError(name + f"a plan of the pool {label['made'].get('pool')} in the split {label['split']}")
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
    if label.get("format") == 2 and label.get("split") == "trial":  # the first trials, which said neither
        label.update(format=3, by=dict.fromkeys(BY, "-"), beside=None)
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


def differs(label):
    """Whether the capture has other packets than the engine counted, where nothing was there to make it so. On a link made worse packets
    are lost on their way by design, and a mark among them; what could not be compared is no difference, and the table counts it."""
    return label["beside"] not in (None, "same") and not label["beside"].startswith(NOT_COMPARED) and "link" not in label["condition"]


NOT_COMPARED = "cannot be compared"


def void(session, limits=Limits()):
    """Why the session cannot be scored, or None."""
    trace, sends = session.trace, session.label["sends"]
    if trace.dropped:
        return f"{trace.dropped} packets dropped"
    if counters.clock_moved(trace):
        return "the wall clock moved, or an engine started afresh"
    due = sends["made"] + sends["late"] + sends["failed"]
    if sends["failed"] * 1000 > limits.most_failed_pm * due:
        return f"{sends['failed']} of {due} sends failed"
    if differs(session.label):
        return f"the engine's count is not the capture's: {session.label['beside']}"
    if not classes.CLASSES[session.label["class"]][0]:
        if sends["made"] * 1000 < limits.least_made_pm * due:
            return f"{sends['made']} of {due} sends made: the class did not happen"
        if sends["received_pm"] is not None and sends["received_pm"] < limits.least_received_pm:
            return f"{sends['received_pm']} in a thousand of the peer's bytes received: the class did not happen"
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
    said = [s for s in r1.said(session.trace.events) if s.uid == label["uid"] and raised_within(s.stated, whole)]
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


def condition(label):
    """The label's condition as one word, by which its row is known."""
    return ",".join(f"{k}={v}" for k, v in sorted(label["condition"].items())) or "-"


def table(sessions, r1, r0, limits=Limits()):
    """(rows, voids): the sessions, one at a time as they come, scored by class, condition and family; and (name, why) of each that is void."""
    rows, voids = {}, []
    for s in sessions:
        why = void(s, limits)
        if why:
            voids.append((s.label["session"], why))
            continue
        key = (s.label["class"], condition(s.label), s.label["family"])
        row = rows.setdefault(key, Row(key))
        row.sessions.append(score(s, r1, r0))
        row.compared += s.label["beside"] == "same"
    order = list(classes.CLASSES)
    return sorted(rows.values(), key=lambda r: (order.index(r.key[0]), r.key[1:])), voids


COLUMNS = (
    "class", "steady", "audio", "condition", "family", "sessions", "statements", "outside_hours", "false", "false_per_hour",
    "basis", "poisson_low", "poisson_high", "nb_low", "nb_high", "cited_low", "cited_high", "false_sessions", "false_sessions_low", "false_sessions_high",
    "outside_shown_share", "episodes", "missed", "miss_share", "miss_low", "miss_high", "episode_sessions", "missed_sessions",
    "first_median_s", "first_max_s", "shown_share", "sessions_stated", "stated_low", "stated_high",
    "r0_windows", "r0_held", "r0_share", "r0_low", "r0_high", "late_share", "failed_share", "uncounted_share",
    "received_least", "resent_most", "lag_most_ms", "behind_most_ms", "same_as_capture",
)
NO_BOUND = 3600  # a statement each second: a rate above it bounds nothing


def cells(row):
    """The row's columns as text; "-" where the sessions cannot give one."""
    name, condition, family = row.key
    s, n = row.sessions, len(row.sessions)
    steady, audio = classes.CLASSES[name]
    c = dict.fromkeys(COLUMNS, "-")
    c.update({"class": name, "steady": _yes(steady), "audio": _yes(audio), "condition": condition, "family": family,
              "sessions": n, "statements": sum(x.statements for x in s), "same_as_capture": row.compared})
    hours = sum(x.outside for x in s) / 3600
    c["outside_hours"], c["false"] = f"{hours:.2f}", sum(x.false for x in s)
    if hours and name in classes.ARITHMETIC and not c["false"]:
        c.update(false_per_hour=rate(0), basis="arithmetic", outside_shown_share="0.000")
    elif hours:
        low, high = intervals.poisson(c["false"], hours)
        c.update(basis="tried", false_per_hour=rate(c["false"] / hours), poisson_low=rate(low), poisson_high=rate(high))
        c["outside_shown_share"] = f"{sum(x.outside_shown for x in s) / sum(x.outside for x in s):.3f}"
        exposed = [x for x in s if x.outside]
        fit = intervals.negative_binomial([x.false for x in exposed], [x.outside / 3600 for x in exposed])
        if fit:
            c.update(nb_low=rate(fit[2]), nb_high=rate(fit[3]))
            low, high = min(low, fit[2]), max(high, fit[3])
        # The one to cite: at each end the worse of the two.
        c.update(cited_low=rate(low), cited_high=rate(high), false_sessions=sum(1 for x in exposed if x.false))
        bounds(c, "false_sessions", intervals.wilson(c["false_sessions"], len(exposed)))
    with_episodes = [x for x in s if x.episodes]
    c["episodes"], c["missed"] = sum(x.episodes for x in s), sum(x.missed for x in s)
    if with_episodes:
        c["miss_share"] = f"{c['missed'] / c['episodes']:.3f}"
        # One pause of the phone makes several episodes of a session: how many sessions missed one says it without that.
        c.update(episode_sessions=len(with_episodes), missed_sessions=sum(1 for x in with_episodes if x.missed))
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
    sends = {k: sum(x.sends[k] for x in s) for k in ("made", "late", "failed", "uncounted")}
    due = sends["made"] + sends["late"] + sends["failed"]
    if due:
        c.update({f"{k}_share": f"{sends[k] / due:.4f}" for k in ("late", "failed", "uncounted")})
    came = [x.sends["received_pm"] for x in s if x.sends["received_pm"] is not None]
    if came:
        c["received_least"] = f"{min(came) / 1000:.3f}"
    c.update(resent_most=f"{max(x.sends['resent_pm'] for x in s) / 1000:.3f}", lag_most_ms=max(x.sends["lag_ms"] for x in s),
             behind_most_ms=max(x.sends["behind_ms"] for x in s))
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


FIRST_MS = 1_797_897_600_000  # 2026-12-22 UTC: no registration is older than the tools it names


@dataclass(frozen=True)
class Registration:
    """The rules as registered, when, and the hashes of the traces their constants were fitted on."""

    registered_ms: int
    r1: rules.R1
    r0: rules.R0
    limits: Limits
    fitted_on: frozenset
    sizes: tuple = ()  # (class, condition, sessions), as sets.py's `registered` gives them


def registration(path, now_ms=None):
    """A registration's JSON: {"registered_ms": N, "r1": {...}, "r0": {...}, "limits": {...}, "fitted_on": [[SESSION, [SHA256, ...]], ...],
    "sizes": [[CLASS, {condition}, SESSIONS], ...]}, the fit's output with its date and the held-out sets' sizes (`sets.py registered`) added. Refused: a date that is no whole number of ms, before these tools or in the future, and
    one without the sessions its constants came from."""
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    at, now = data["registered_ms"], time.time_ns() // 1_000_000 if now_ms is None else now_ms
    if type(at) is not int or not FIRST_MS <= at <= now:
        raise SessionError(f"registered_ms: {at} is no date a registration can have")
    fitted = frozenset(sha for _, files in data["fitted_on"] for sha in files)
    if not fitted:
        raise SessionError("a registration that names no session its constants were fitted on")
    sizes = tuple((name, dict(condition), n) for name, condition, n in data["sizes"])
    if not sizes or any(name not in classes.CLASSES or type(n) is not int or n < 1 for name, _, n in sizes):
        raise SessionError("a registration without the number of sessions of each class and condition")
    return Registration(at, rules.from_json(rules.R1, data["r1"]), rules.from_json(rules.R0, data["r0"]), rules.from_json(Limits, data["limits"]), fitted, sizes)


def may_read(labels, registered):
    """The one split of the sessions with these labels. Refused: none; two splits together; one session twice, by its name or its
    plan; a held-out one with no registration."""
    splits = {label["split"] for label in labels}
    if len(splits) != 1:
        raise SessionError(f"one split at a time, not {sorted(splits) or 'none'}")
    split, = splits
    for key in ("session", "plan"):
        if len({label[key] for label in labels}) != len(labels):
            raise SessionError(f"a session given twice, by its {key}")
    if split == "heldout" and registered is None:
        raise SessionError("heldout sessions are read only by registered rules (--registration)")
    return split


def makes(labels):
    """What made the sessions with these labels, each make once: (engine, sender, tools)."""
    return sorted({tuple(label["by"][k] for k in BY) for label in labels})


def one_make(labels, mixed=False):
    """Refuses real sessions that two engines, senders or sets of tools made, unless the caller says `mixed`: a fault of one, or a
    change between two, would be read as the traffic's."""
    found = makes(labels)
    if len(found) > 1 and not mixed:
        raise SessionError("made by more than one engine, sender or set of tools (--mixed takes them together): " + "; ".join(" ".join(m) for m in found))
    return found


def after(session, registered):
    """The session; refused where it is held out and was recorded before the registration, or is one the constants came from."""
    if session.label["split"] == "heldout":
        if session.trace.wall_start <= registered.registered_ms:
            raise SessionError(f"recorded before the registration: {session.label['session']}")
        if registered.fitted_on.intersection(f["sha256"] for f in session.label["files"]):
            raise SessionError(f"the constants were fitted on it: {session.label['session']}")
    return session


LEDGER = "ledger.tsv"
UNLISTED = "not in Android's list of recordings"  # a word of the microphone's study (study.py) that ends a situation when it comes twice (sets.py)


def write_ledger(folder, *cells):
    """One line on a played session, in the ledger beside its folder: every one played gets one, whether it fits its trace or not."""
    at = os.path.dirname(os.path.abspath(folder))
    os.makedirs(at, exist_ok=True)
    with open(os.path.join(at, LEDGER), "a", encoding="utf-8") as f:
        f.write("\t".join(" ".join(str(c).split()) for c in cells) + "\n")


def ledger(folders, more=()):
    """Every line in the ledgers beside these folders, and in the folders `more`, in order: (the ledger's folder, the session, its class, its split, what became
    of it)."""
    out = []
    for at in sorted({os.path.dirname(os.path.abspath(folder)) for folder in folders} | {os.path.abspath(at) for at in more}):
        path = os.path.join(at, LEDGER)
        if os.path.exists(path):
            with open(path, encoding="utf-8") as f:
                out += [(at, *line.rstrip("\n").split("\t")) for line in f]
    return out


def is_kept(what):
    """Whether a ledger's word says that the try gave a session that can be scored."""
    return what == "whole" or what.startswith("fits, but ")


def also_played(folders, names, more=()):
    """The ledgers' lines that a table of these folders, whose sessions have these names, does not show: of sessions that are not among them, and of the tries of theirs
    that failed. A try that another one followed is told all the same: every session played is listed, whatever became of it."""
    given = {(os.path.dirname(os.path.abspath(folder)), name) for folder, name in zip(folders, names, strict=True)}
    return [line for line in ledger(folders, more) if not (line[:2] in given and is_kept(line[4]))]
