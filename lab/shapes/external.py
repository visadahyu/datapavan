#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The external check: real apps' calls and chats, from MIRAGE-COVID-CCMA-2022, reduced to the counts per second the rules read.

    python3 -I lab/shapes/external.py --registration FILE FOLDER

FOLDER holds the dataset's raw JSON files, unpacked, at any depth. Nothing of it is read without a registration (rules fixed and
dated), and only a table is written, on the screen: the dataset's licence (CC BY-NC-ND 4.0) lets nobody share what is
adapted from it, so no count of a capture leaves this program.

**The layout is written from public descriptions, with the dataset unopened** (2026-12-22): the dataset's page and app list
(traffic.comics.unina.it/mirage), the authors' paper (Guarino et al., Computer Networks, 2022, section 3.1: one capture is one
activity of one app, 15 to 80 minutes, Android 10, April to December 2021, each flow labelled with its app by netstat), and, for the
names of the fields, which neither gives, the published reader of another project (tcbench, its schema page and
mirage19_json_to_parquet.py). A file is one capture:

    {"SRC,SPORT,DST,DPORT,PROTO": {
        "packet_data": {"timestamp": [...], "packet_dir": [0 or 1, ...], "IP_packet_bytes": [...], "L4_payload_bytes": [...], ...},
        "flow_metadata": {"BF_label": "PACKAGE", "BF_activity": "...", "BF_num_packets": N, "UF_num_packets": N, ...}, ...}, ...}

and its name's second part, between underscores, is the package of the app under test. Names are read whatever their case.

What those descriptions leave open is checked in each file and never guessed; a file that answers otherwise stops the program with
the question in words (LayoutError):
- which direction is 1: the one that does not add up to UF_num_packets, the packets sent;
- whether a flow's lists hold all its packets: a capture where one of the app's does not is void, since counts would be short;
- the unit of the timestamps: seconds since 1970, within the months the paper names;
- the words for the activities: those of the app list.

One thing differs from what the engine counts, and no code here can mend it: the packets are those of the phone's network side, a
TCP packet sent again among them, not those that enter a tunnel. The payloads in the files are dropped as they are read.

The primary target cannot be scored here: nobody made these apps' traffic, so where it is steady and small is not known. The table
says how often R1 states anything, by app and activity, beside whether the activity carries audio.
"""
import argparse
import json
import os
import statistics
import sys
from dataclasses import dataclass, field

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import counters  # noqa: E402
import intervals  # noqa: E402
import rules  # noqa: E402
import scoring  # noqa: E402
from tracefile import TCP, UDP, Packet  # noqa: E402

# The app list's words, and whether the activity carries audio. A flow of no known activity says "Unknown" (tcbench).
ACTIVITIES = {"audiocall": ("audiocall", True), "videocall": ("videocall", True), "chat": ("chat", False)}
NO_ACTIVITY = ("unknown", "")
PROTOCOLS = {"6": TCP, "TCP": TCP, "17": UDP, "UDP": UDP}
APRIL_2021, YEAR_2022 = 1_617_235_200, 1_640_995_200
APP = 1  # the app under test, as the counts name it


class LayoutError(ValueError):
    """A file that is not as the public descriptions say: a question for a person, not a thing to guess."""


@dataclass
class Capture:
    """One capture's packets of the app under test, and what is needed to score it."""

    app: str
    activity: str | None
    packets: list
    span: range  # the whole seconds between the capture's first and last packet, of any app
    guessed: int  # packets of flows whose app was not read from netstat but taken as the capture's most common
    void: str | None = None


def _get(where, mapping, name):
    """The value under `name`, whatever its case."""
    if not isinstance(mapping, dict):
        raise LayoutError(f"{where}: not an object")
    found = [v for k, v in mapping.items() if k.lower() == name.lower()]
    if len(found) != 1:
        raise LayoutError(f"{where}: {len(found)} fields named {name}")
    return found[0]


def _without_payload(pairs):
    return {k: v for k, v in pairs if k.lower() != "l4_raw_payload"}


def _numbers(where, data, name):
    values = _get(where, data, name)
    if not isinstance(values, list) or any(isinstance(v, bool) or not isinstance(v, (int, float)) for v in values):
        raise LayoutError(f"{where}: {name} is not a list of numbers")
    return values


def capture(name, text):
    """The capture in a file called `name`; None where its name says no app was under test."""
    parts = os.path.basename(name).split("_")
    if len(parts) < 3 and "None" not in name:
        raise LayoutError(f"{name}: no app in the file's name")
    if "None" in parts:
        return None
    app = parts[1]
    try:
        data = json.loads(text, object_pairs_hook=_without_payload)
    except ValueError as e:
        raise LayoutError(f"{name}: not JSON") from e
    if not isinstance(data, dict) or not data:
        raise LayoutError(f"{name}: no flows")
    flows, first, last, activities, cut = [], None, None, set(), 0
    for number, (key, flow) in enumerate(data.items()):
        where = f"{name}: flow {number}"  # never the key: it holds addresses
        ends = key.split(",")
        if len(ends) != 5:
            raise LayoutError(f"{where}: its name is not five parts")
        packets, about = _get(where, flow, "packet_data"), _get(where, flow, "flow_metadata")
        times, ways, payloads, sizes = (_numbers(where, packets, n) for n in ("timestamp", "packet_dir", "L4_payload_bytes", "IP_packet_bytes"))
        if len({len(times), len(ways), len(payloads), len(sizes)}) != 1:
            raise LayoutError(f"{where}: lists of unequal length")
        if any(not APRIL_2021 <= t < YEAR_2022 for t in times):
            raise LayoutError(f"{where}: timestamps that are not seconds since 1970 within the months of the captures")
        if set(ways) - {0, 1}:
            raise LayoutError(f"{where}: a direction that is neither 0 nor 1")
        if times:
            first = min(times) if first is None else min(first, *times)
            last = max(times) if last is None else max(last, *times)
        if str(_get(where, about, "BF_label")).lower() != app.lower():
            continue
        activity = str(_get(where, about, "BF_activity")).lower().replace("-", "").replace("_", "").replace(" ", "")
        if activity not in ACTIVITIES and activity not in NO_ACTIVITY:
            raise LayoutError(f"{where}: an activity the app list does not name: {activity}")
        if activity in ACTIVITIES:
            activities.add(activity)
        whole, up = _get(where, about, "BF_num_packets"), _get(where, about, "UF_num_packets")
        if len(times) > whole:
            raise LayoutError(f"{where}: more packets than BF_num_packets")
        cut += len(times) < whole
        protocol = PROTOCOLS.get(ends[4].strip().upper())
        flows.append((times, ways, payloads, sizes, protocol, whole, up, str(_get(where, about, "BF_labeling_type")).lower()))
    received = _received(name, flows)
    packets, guessed = [], 0
    for number, (times, ways, payloads, sizes, protocol, _, _, how) in enumerate(flows, 1):
        if protocol is None:
            continue  # neither TCP nor UDP: the engine's counts are of these two
        guessed += len(times) * (how != "exact")
        packets += [Packet(round(t * 1e6), round(t * 1e6) // 1000, number, APP, way == received, payload, size, protocol)
                    for t, way, payload, size in zip(times, ways, payloads, sizes)]
    packets.sort(key=lambda p: p.us)
    span = range(-int(-first // 1), int(last // 1)) if first is not None else range(0)
    void = None
    if cut:
        void = f"{cut} of the app's {len(flows)} flows have fewer packets listed than counted"
    elif len(activities) != 1:
        void = f"{len(activities)} activities in one capture"
    elif packets and received is None:
        void = "no flow says which direction is sent"
    return Capture(app, activities.pop() if len(activities) == 1 else None, packets, span, guessed, void)


def _received(name, flows):
    """The direction that is not the one sent, by the flows whose lists are whole: 0 or 1; None where every one of them has as
    many each way."""
    fits = {0, 1}
    for times, ways, _, _, _, whole, up, _ in flows:
        if len(times) == whole:
            fits &= {way for way in (0, 1) if ways.count(way) == whole - up}
    if not fits:
        raise LayoutError(f"{name}: neither direction adds up to UF_num_packets")
    return None if len(fits) == 2 else fits.pop()


@dataclass
class Row:
    """The captures of one app and activity."""

    captures: int = 0
    seconds: list = field(default_factory=list)
    statements: list = field(default_factory=list)
    shown: int = 0
    first: list = field(default_factory=list)
    windows: list = field(default_factory=list)
    held: list = field(default_factory=list)
    guessed: int = 0
    packets: int = 0


def add(row, c, r1, r0):
    """Scores one capture into its row."""
    said, shown, windows, held = [], set(), 0, 0
    for run in counters.derive(c.packets, r1.small_max, r1.counting):
        said += [s for s in rules.statements(run, r1) if scoring.raised_within(s.stated, c.span)]
    for s in said:
        shown.update(t for t in range(s.stated, s.end + 1 + r1.hold_s) if t in c.span)
    for run in counters.derive(c.packets, 0, r0.counting) or [counters.Run()]:
        judged = rules.two_way(run, r0, c.span.start * 1000, c.span.stop * 1000)
        windows, held = windows + len(judged), held + sum(1 for _, h in judged if h)
    row.captures += 1
    row.seconds.append(len(c.span))
    row.statements.append(len(said))
    row.shown += len(shown)
    row.first += [min(s.stated for s in said) - c.span.start] if said else []
    row.windows.append(windows)
    row.held.append(held)
    row.guessed += c.guessed
    row.packets += len(c.packets)


COLUMNS = ("app", "activity", "audio", "captures", "hours", "statements", "per_hour", "poisson_low", "poisson_high", "nb_low", "nb_high", "shown_share",
           "captures_stated", "stated_low", "stated_high", "first_median_s", "r0_share", "r0_low", "r0_high", "label_guessed_share")


def cells(app, activity, row):
    """A row's columns as text; "-" where the captures cannot give one."""
    c = dict.fromkeys(COLUMNS, "-")
    hours, n = sum(row.seconds) / 3600, sum(row.statements)
    stated = sum(1 for s in row.statements if s)
    c.update(app=app, activity=activity, audio="yes" if ACTIVITIES[activity][1] else "no", captures=row.captures, hours=f"{hours:.2f}", statements=n,
             captures_stated=stated)
    scoring.bounds(c, "stated", intervals.wilson(stated, row.captures))
    if hours:
        scoring.bounds(c, "poisson", intervals.poisson(n, hours), scoring.rate)
        c.update(per_hour=scoring.rate(n / hours), shown_share=f"{row.shown / sum(row.seconds):.3f}")
        used = [(s, t / 3600) for s, t in zip(row.statements, row.seconds) if t]
        fit = intervals.negative_binomial(*map(list, zip(*used)))
        if fit:
            scoring.bounds(c, "nb", fit[2:], scoring.rate)
    if row.first:
        c["first_median_s"] = f"{statistics.median(row.first):.0f}"
    judged = [(h, w) for h, w in zip(row.held, row.windows) if w]
    if judged:
        c["r0_share"] = f"{sum(h for h, _ in judged) / sum(w for _, w in judged):.3f}"
        scoring.bounds(c, "r0", intervals.cluster_wilson(*map(list, zip(*judged))))
    if row.packets:
        c["label_guessed_share"] = f"{row.guessed / row.packets:.3f}"
    return [str(c[k]) for k in COLUMNS]


def files(folder):
    """The JSON files under `folder`, in order; no other kind of file is opened."""
    out = [os.path.join(at, n) for at, _, names in os.walk(folder) for n in names if n.lower().endswith(".json")]
    if not out:
        raise LayoutError(f"no JSON file under {folder}: the dataset's archives are unpacked first, into a folder of their own")
    return sorted(out)


def main(argv=None):
    parser = argparse.ArgumentParser(prog="external.py", description="Scores the registered rules on the external dataset (lab/shapes/README.md).")
    parser.add_argument("--registration", required=True)
    parser.add_argument("folder")
    args = parser.parse_args(argv)
    try:
        registered = scoring.registration(args.registration)
        r1, r0 = registered.r1, registered.r0
        other = rules.R1(**{**rules.asdict(r1), "counting": counters.ALL if r1.counting == counters.PAYLOAD else counters.PAYLOAD})
        tables, voids, none = [(r1, {}), (other, {})], [], 0
        for path in files(args.folder):
            with open(path, "rb") as f:
                c = capture(os.path.relpath(path, args.folder), f.read())
            if c is None:
                none += 1
            elif c.void:
                voids.append((os.path.relpath(path, args.folder), c.void))
            else:
                for rule, rows in tables:
                    add(rows.setdefault((c.app, c.activity), Row()), c, rule, r0)
    except (LayoutError, OSError, KeyError, ValueError) as e:
        print(f"external.py: {type(e).__name__}: {e}", file=sys.stderr)
        return 1
    print("# Network-side captures of real apps by their makers' labels: how often the rule states anything, not an error of it.")
    for rule, rows in tables:
        print(f"# {'the registered reading' if rule is r1 else 'beside it, the other reading of a packet'}: r1={json.dumps(rules.asdict(rule))}")
        print("\t".join(COLUMNS))
        for (app, activity), row in sorted(rows.items()):
            print("\t".join(cells(app, activity, row)))
    print(f"# void: {len(voids)}; with no app under test: {none}")
    for name, why in voids:
        print(f"# void: {name}: {why}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
