# SPDX-License-Identifier: Apache-2.0
"""W8 part 2b's features from a session's burst trace, exactly as the pre-registered rule defines them
(research/2026-11-a40-real-apps/PREREG-2b.md in the strategy repository, SHA-256 27ea8224…0f11; where it and T-PLAN
Part F or audit-T-plan differ, it wins). The section numbers below are the rule's.

Section 4, in order:
- **Events:** held events, events with no UID and events whose (epoch, flow) has no flows.tsv row are deleted first,
  and counted; epoch markers are read by bursttrace and dropped.
- **The traced span:** from the trace's start to the last drain whose header had flag bit 0 set, or to the session's
  end when the drains' times are not known.
- **Windows:** every interval [s, s + L) with L of 5, 15 and 60 minutes inside the span, s = 0, 10 s, 20 s, ...; a span
  shorter than L gives one window, the whole span, marked short. A window overlapping a lossy span (a drain with
  dropped events, back to the drain before it) is left out of coupling, counted, and kept for fan-out.
- **Bursts:** per (epoch, flow, direction), maximal runs whose gaps between events are at most g (5, 20, 50 ms); start
  and end are the first and last event's times; only bursts of at least b bytes (1 KiB, 4 KiB) count. Never across
  epochs.
- **Destinations:** the registrable domain by the pinned Public Suffix List when the flow is named, else its /24 or /48
  with the ASN; two differ when both have a domain and the domains differ, or, when either has none, their prefixes
  differ.
- **Fan-out:** distinct destinations among the package's flows whose start lies in the window, blocked flows included,
  flows that started before the trace left out.
- **Coupling:** arriving bursts (down) on flow A, leaving bursts (up) on another flow B of the same UID whose
  destination differs; b on both and on the denominator; lags start (B.start - A.start in [0, 50]), end (B.start -
  A.end in [0, 50]), either (start or end) and symmetric (|B.start - A.start| <= 50). Matching is one to one: arriving
  bursts in order of start take the earliest unused leaving burst that fits; a pair belongs to the window of its
  arriving burst's start. Fractions are exact (fractions.Fraction).
- **Two-way coupling:** an arriving burst counts only when its flow pair also has, in the same window, a coupled pair
  in the other direction, and over the window's pairs of that flow pair the bytes leaving on each flow are between 0.5
  and 2 times the bytes arriving on the other.
- **Context:** the screen-off share reads screen.tsv as a step function (each sample holds until the next; doze counts
  as off, the display being off) over the whole window: time whose state is unknown (before the first sample, or an
  `unknown` sample) counts in the denominator as not off (the review's minor 10), and a window with no known time has
  none; the upload share is up bytes over all bytes of the window's events.
- **Not a subject:** a UID several packages share (section 2) is `shared:UID` in flows.tsv and has no grid rows.

Section 8, the tripwire, is `tripwire` below. Sections 6 and 7 (the thresholds and the check) are not built here: their
entry point is `thresholds`, which says so.

The grid is streamed (the review's R11): `write_grid` writes each row as it is made and keeps only each package's
running maxima (`Summary`), so that memory holds the session's events, bursts and pairs, never its rows.
"""
import bisect
import hashlib
import ipaddress
import os
from dataclasses import dataclass, field
from fractions import Fraction

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
PUBLIC_SUFFIX = os.path.join(ROOT, "data", "public-suffix", "icann.dat")
ASN_TABLE = os.path.join(ROOT, "data", "asn-table", "asn.bin")
# PREREG-2b's pinned tables (its "Pinned tables"): the Public Suffix List and the ASN table, by SHA-256.
PSL_SHA256 = "0ecb35ffbf03e4b303fedbcf265686ea330fe8b39dcd84bbf98605ea5b150613"
# PREREG-2b's nights of 2026 were read with the November 2026 table, 1c6676b4a32f116904e9af8a7c9cee83fd1a39093c1137aad9bbe0814d6c8c4d
# (commit eeffd1c of data/asn-table): to do that reading again, take that commit and that hash. From 0.3.0 the lab build
# carries the release's table, DB-IP's of January 2027, and a session with it is held to that one.
ASN_SHA256 = "d69f5d004c14c37951766163fc648bcd0d965590f6a8b67e45117c6e8b61620b"


def sha256_of(data_or_path):
    """The SHA-256 of bytes, or of the file at a path, as hex."""
    if isinstance(data_or_path, (bytes, bytearray)):
        return hashlib.sha256(data_or_path).hexdigest()
    digest = hashlib.sha256()
    with open(data_or_path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def shared(package):
    """Whether a flow's package is a UID several packages share (`shared:UID`), which is not a subject."""
    return package.startswith("shared:")

WINDOWS_MIN = (5, 15, 60)
STEP_MS = 10_000
GAPS_MS = (5, 20, 50)
MIN_BYTES = (1024, 4096)
LAGS = ("start", "end", "either", "symmetric")
MATCH_MS = 50
OFF_STATES = ("off", "doze")

# The log's integer codes (LogRecord, core/net/src/log.rs): how a flow was named.
NAMED_BY_DNS, NAMED_BY_TLS, NAMED_BY_QUIC, NAMED_BY_ORGANISATION, NAMED_BY_UNKNOWN, NAMED_BY_PROXY = range(6)
DNS_NAMES = {NAMED_BY_DNS, NAMED_BY_TLS, NAMED_BY_QUIC, NAMED_BY_PROXY}

FLOW_COLUMNS = ("epoch", "flow", "package", "protocol", "port", "domain", "prefix", "asn", "via", "blocked", "start",
                "end")
FEATURE_COLUMNS = ("package", "window_min", "start_ms", "end_ms", "short", "lossy", "gap_ms", "min_bytes", "arriving",
                   *(f"{lag}_{way}" for lag in LAGS for way in ("one", "two")),
                   "fan_out", "screen_off_share", "all_off", "upload_share", "up_bytes", "down_bytes")


class Suffixes:
    """The ICANN section of the Public Suffix List as data/public-suffix pins it, with the list's own algorithm: the
    longest matching rule, wildcards for one label, exceptions first, and "*" when no rule matches. The file must be the
    one PREREG-2b pins (`pin`, its SHA-256; None only for a test's own list)."""

    def __init__(self, path=PUBLIC_SUFFIX, pin=PSL_SHA256):
        if pin is not None and sha256_of(path) != pin:
            raise ValueError(f"{path} is not the Public Suffix List PREREG-2b pins (SHA-256 {pin[:12]}…)")
        self.rules, self.wildcards, self.exceptions = set(), set(), set()
        with open(path, encoding="utf-8") as f:
            for line in f:
                rule = line.strip()
                if not rule or rule.startswith("//"):
                    continue
                if rule.startswith("!"):
                    self.exceptions.add(rule[1:])
                elif rule.startswith("*."):
                    self.wildcards.add(rule[2:])
                else:
                    self.rules.add(rule)

    def registrable(self, name):
        """The registrable domain of a DNS name, or None for an address, a public suffix itself, or an empty name."""
        name = (name or "").strip().lower().rstrip(".")
        if not name or is_address(name):
            return None
        labels = name.split(".")
        n = len(labels)
        suffix = 1
        for i in range(n):
            candidate = ".".join(labels[i:])
            if candidate in self.exceptions:
                suffix = n - i - 1
                break
            if candidate in self.rules:
                suffix = max(suffix, n - i)
            if i + 1 < n and ".".join(labels[i + 1:]) in self.wildcards:
                suffix = max(suffix, n - i)
        if n <= suffix:
            return None
        return ".".join(labels[n - suffix - 1:])


def is_address(text):
    try:
        ipaddress.ip_address(text)
        return True
    except ValueError:
        return False


def prefix(address):
    """The /24 of an IPv4 address or the /48 of an IPv6 one, as text; '-' for none."""
    try:
        ip = ipaddress.ip_address(address)
    except ValueError:
        return "-"
    return str(ipaddress.ip_network(f"{ip}/{24 if ip.version == 4 else 48}", strict=False))


@dataclass
class Flow:
    """One flow as flows.tsv keeps it (FORMAT.md section 3): epoch and id, package, protocol and port, registrable
    domain or '-', the /24 or /48 and the ASN of every flow, route, whether blocking refused it, and its span in ms
    relative to the trace's start."""

    epoch: int
    flow: int
    package: str
    protocol: int
    port: int
    domain: str
    prefix: str
    asn: int
    via: int
    blocked: bool
    start: int
    end: int

    @property
    def key(self):
        """The destination fan-out counts: the registrable domain, else the prefix with its ASN."""
        return self.domain if self.domain != "-" else f"{self.prefix} AS{self.asn}"


def differ(a, b):
    """Whether two flows' destinations differ (section 4): both named by different domains, or, when either has no
    domain, different prefixes."""
    if a.domain != "-" and b.domain != "-":
        return a.domain != b.domain
    return a.prefix != b.prefix


def epoch_at(epochs, t):
    """The epoch whose span holds the relative time t: the latest epoch that began at or before it, 0 before any."""
    best, began = 0, -1
    for epoch, start in epochs.items():
        if began <= start <= t:
            best, began = epoch, start
    return best


def flows_from_segments(segments, trace, packages, suffixes):
    """The trace's flows from the log's segments (FORMAT.md section 2, `log-json`): each segment joined to an epoch by
    its start relative to the trace's wall-clock start, the segments of one (epoch, flow) merged. `packages` maps a UID
    to its package at the session."""
    flows = {}
    for s in segments:
        if s.get("kind") != "segment":
            continue
        start = int(s["start"]) - trace.wall_start
        end = int(s["end"]) - trace.wall_start
        key = (epoch_at(trace.epochs, start), int(s["flow"]))
        uid = s.get("uid")
        name = s.get("name") or ""
        domain = (suffixes.registrable(name) if s.get("namedBy") in DNS_NAMES else None) or "-"
        net = prefix(s.get("address") or "")
        flow = flows.get(key)
        if flow is None:
            flows[key] = Flow(key[0], key[1], packages.get(uid, "-") if uid is not None else "-",
                              int(s.get("protocol", 0)), int(s.get("port", 0)), domain, net, int(s.get("asn") or 0),
                              int(s.get("via", 0)), bool(s.get("blocked")), start, end)
        else:
            flow.start, flow.end = min(flow.start, start), max(flow.end, end)
            flow.blocked = flow.blocked or bool(s.get("blocked"))
            if flow.domain == "-" and domain != "-":
                flow.domain = domain
    return flows


def write_flows(path, flows):
    with open(path, "w", encoding="utf-8") as f:
        f.write("\t".join(FLOW_COLUMNS) + "\n")
        for key in sorted(flows):
            x = flows[key]
            f.write("\t".join(str(v) for v in (x.epoch, x.flow, x.package, x.protocol, x.port, x.domain, x.prefix,
                                               x.asn, x.via, int(x.blocked), x.start, x.end)) + "\n")


def read_flows(path):
    flows = {}
    with open(path, encoding="utf-8") as f:
        if tuple(f.readline().rstrip("\n").split("\t")) != FLOW_COLUMNS:
            raise ValueError(f"{path}: not a flows.tsv of FORMAT.md section 3")
        for line in f:
            v = line.rstrip("\n").split("\t")
            x = Flow(int(v[0]), int(v[1]), v[2], int(v[3]), int(v[4]), v[5], v[6], int(v[7]), int(v[8]), v[9] == "1",
                     int(v[10]), int(v[11]))
            flows[(x.epoch, x.flow)] = x
    return flows


def read_screen(path):
    """screen.tsv's samples, sorted: (relative ms, state), state one of on, off, doze or unknown."""
    samples = []
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            for line in f:
                v = line.rstrip("\n").split("\t")
                if len(v) == 2 and v[0].lstrip("-").isdigit():
                    samples.append((int(v[0]), v[1]))
    return Screen(samples)


def clean(events, flows):
    """Section 4's first step: the events kept, and the counts of those deleted (held, no UID, no flows.tsv row)."""
    kept, counts = [], {"held": 0, "no_uid": 0, "no_flow": 0}
    for e in events:
        if e.held:
            counts["held"] += 1
        elif e.uid is None:
            counts["no_uid"] += 1
        elif (e.epoch, e.flow) not in flows:
            counts["no_flow"] += 1
        else:
            kept.append(e)
    return kept, counts


def span_end(drains, session_end):
    """The traced span's end: the time of the last drain whose header flag bit 0 was set; the session's end when the
    drains' times are not known. `drains` are dicts with `t` (relative ms) and `on`."""
    timed = [d for d in drains if d.get("t") is not None]
    if not timed:
        return session_end
    on = [d["t"] for d in timed if d.get("on")]
    return min(max(on), session_end) if on else 0


def lossy_spans(drains):
    """The spans (previous drain's time, this drain's time] of the drains that dropped events, of the drains the runner
    lost (`lost`: no answer, `drain-failed`, or a file it could not pull; the review's R9), and of the drains before
    which an epoch marker was dropped (`epoch_lost`: the events' epoch there is not known)."""
    spans, before = [], 0
    for d in drains:
        if d.get("t") is None:
            continue
        if (d.get("dropped") or 0) > 0 or d.get("lost") or d.get("epoch_lost"):
            spans.append((before, d["t"]))
        before = d["t"]
    return spans


def windows(end, length):
    """The windows of a span [0, end): (start, end, short)."""
    if end < length:
        return [(0, end, True)]
    return [(s, s + length, False) for s in range(0, end - length + 1, STEP_MS)]


@dataclass(frozen=True)
class Burst:
    start: int
    end: int
    epoch: int
    flow: int
    uid: int
    down: bool
    bytes: int


def bursts(events, gap):
    """The bursts of cleaned events under one gap, per (epoch, flow, direction), sorted by start."""
    by_key = {}
    for e in events:
        by_key.setdefault((e.epoch, e.flow, e.down), []).append(e)
    out = []
    for (epoch, flow, down), es in by_key.items():
        es.sort(key=lambda e: e.t)
        first = last = es[0].t
        size = 0
        for e in es:
            if e.t - last > gap:
                out.append(Burst(first, last, epoch, flow, es[0].uid, down, size))
                first, size = e.t, 0
            last = e.t
            size += e.bytes
        out.append(Burst(first, last, epoch, flow, es[0].uid, down, size))
    out.sort(key=lambda b: (b.start, b.end, b.epoch, b.flow, b.down))
    return out


def fits(lag, a, b):
    if lag == "start":
        return 0 <= b.start - a.start <= MATCH_MS
    if lag == "end":
        return 0 <= b.start - a.end <= MATCH_MS
    if lag == "either":
        return fits("start", a, b) or fits("end", a, b)
    return abs(b.start - a.start) <= MATCH_MS


def match(kept, flows, lag):
    """The one-to-one coupled pairs (arriving, leaving) of bursts already cut at b: arriving bursts in order of start,
    each taking the earliest unused leaving burst of the same UID on another flow with a differing destination that
    fits the lag."""
    ups = {}
    for b in kept:
        if not b.down:
            ups.setdefault(b.uid, []).append(b)
    starts = {uid: [b.start for b in bs] for uid, bs in ups.items()}
    used = set()
    pairs = []
    for a in kept:
        if not a.down or a.uid not in ups:
            continue
        here = flows[(a.epoch, a.flow)]
        low = a.start - MATCH_MS if lag == "symmetric" else a.start
        high = (a.end if lag in ("end", "either") else a.start) + MATCH_MS
        candidates = ups[a.uid]
        i = bisect.bisect_left(starts[a.uid], low)
        while i < len(candidates) and candidates[i].start <= high:
            b = candidates[i]
            i += 1
            if id(b) in used or (b.epoch, b.flow) == (a.epoch, a.flow) or not fits(lag, a, b):
                continue
            if not differ(here, flows[(b.epoch, b.flow)]):
                continue
            used.add(id(b))
            pairs.append((a, b))
            break
    return pairs


def two_way(pairs):
    """Of a window's pairs, the arriving bursts that count under two-way coupling."""
    groups = {}
    for a, b in pairs:
        groups.setdefault(((a.epoch, a.flow), (b.epoch, b.flow)), []).append((a, b))
    count = 0
    for (x, y), forward in groups.items():
        back = groups.get((y, x))
        if not back:
            continue
        # Leaving on y against arriving on x, and leaving on x against arriving on y, each within [1/2, 2].
        ok = True
        for these in (forward, back):
            arriving = sum(a.bytes for a, _ in these)
            leaving = sum(b.bytes for _, b in these)
            if not (arriving <= 2 * leaving and leaving <= 2 * arriving):
                ok = False
        if ok:
            count += len(forward)
    return count


def covering(samples, start, end):
    """The indices of the samples that hold during [start, end): the one holding at its start and each taken inside it
    (samples sorted by time); found by bisection, so that a 72-hour session's windows stay cheap."""
    times = [t for t, _ in samples] if not isinstance(samples, Screen) else samples.times
    first = max(0, bisect.bisect_right(times, start) - 1)
    last = bisect.bisect_left(times, end)
    return range(first, last)


class Screen(list):
    """screen.tsv's samples, sorted, with their times kept for bisection."""

    def __init__(self, samples=()):
        super().__init__(sorted(samples))
        self.times = [t for t, _ in self]


def off_share(samples, start, end):
    """The share of the window [start, end) with the display off, as a Fraction of the window's length: time whose
    state is unknown counts as not off; None where no time of the window has a known state."""
    known = off = 0
    for i in covering(samples, start, end):
        t, state = samples[i]
        nxt = samples[i + 1][0] if i + 1 < len(samples) else max(end, t)
        a, b = max(t, start), min(nxt, end)
        if b <= a or state == "unknown":
            continue
        known += b - a
        if state in OFF_STATES:
            off += b - a
    return Fraction(off, end - start) if known and end > start else None


def all_off(samples, start, end):
    """Whether every screen sample of the window is off: the one holding at its start and each taken inside it."""
    states = [samples[i][1] for i in covering(samples, start, end) if samples[i][0] < end]
    return bool(states) and all(s in OFF_STATES for s in states)


@dataclass
class Session:
    """One session's inputs: cleaned events, flows, screen samples, the traced span's end and its lossy spans."""

    events: list
    flows: dict
    screen: list
    end: int
    lossy: list
    removed: dict = field(default_factory=dict)

    @classmethod
    def build(cls, trace, flows, screen, drains, session_end, lossy=()):
        """From a trace, its flows, its screen samples, the drains (relative times, header flag bit 0, dropped counts
        and whether the runner lost them, in order), the session's end in relative ms, and spans the runner marked
        lossy itself (an export it lost, the review's R9)."""
        events, removed = clean(trace.events, flows)
        return cls(events, flows, Screen(screen), span_end(drains, session_end),
                   lossy_spans(drains) + [tuple(x) for x in lossy], removed)

    def package(self, e_or_b):
        return self.flows[(e_or_b.epoch, e_or_b.flow)].package

    def packages(self):
        """The packages with flows, a UID several packages share left out (not a subject, section 2)."""
        return sorted({f.package for f in self.flows.values() if f.package != "-" and not shared(f.package)})

    def window_counts(self):
        """The number of windows of each length in the traced span (session.tsv), empty ones included."""
        return {window_min: len(windows(self.end, window_min * 60_000)) for window_min in WINDOWS_MIN}


class Index:
    """Sorted times per package, for counting what lies in a window."""

    def __init__(self, items, time, package):
        self.times, self.items = {}, {}
        for x in sorted(items, key=time):
            p = package(x)
            self.times.setdefault(p, []).append(time(x))
            self.items.setdefault(p, []).append(x)

    def between(self, package, start, end):
        times = self.times.get(package, [])
        i, j = bisect.bisect_left(times, start), bisect.bisect_left(times, end)
        return self.items.get(package, [])[i:j]

    def count(self, package, start, end):
        times = self.times.get(package, [])
        return bisect.bisect_left(times, end) - bisect.bisect_left(times, start)


class Bytes:
    """Each package's events' up and down bytes as running sums over time, for a window's sums by bisection."""

    def __init__(self, events, package):
        self.times, self.up, self.down = {}, {}, {}
        for e in sorted(events, key=lambda e: e.t):
            p = package(e)
            times, up, down = (self.times.setdefault(p, []), self.up.setdefault(p, [0]),
                               self.down.setdefault(p, [0]))
            times.append(e.t)
            up.append(up[-1] + (0 if e.down else e.bytes))
            down.append(down[-1] + (e.bytes if e.down else 0))

    def between(self, package, start, end):
        """(up, down, events) of the package's events in [start, end)."""
        times = self.times.get(package)
        if not times:
            return 0, 0, 0
        i, j = bisect.bisect_left(times, start), bisect.bisect_left(times, end)
        return self.up[package][j] - self.up[package][i], self.down[package][j] - self.down[package][i], j - i


def grid(session, packages=None):
    """Every row of features.tsv, made one at a time: per package (those given, else every package of the session),
    window length, window, gap and minimum, the arriving bursts and the coupled counts of each lag one-way and two-way,
    fan-out, and the context. Rows where the package has nothing in the window (no event, no flow started, no burst)
    are left out; all counts there are 0, and session.tsv's window counts say how many windows there are."""
    s = session
    flows_by = Index([f for f in s.flows.values() if f.start >= 0], lambda f: f.start, lambda f: f.package)
    bytes_by = Bytes(s.events, s.package)
    cells = {}
    for gap in GAPS_MS:
        cut = bursts(s.events, gap)
        for minimum in MIN_BYTES:
            kept = [b for b in cut if b.bytes >= minimum]
            arriving = Index([b for b in kept if b.down], lambda b: b.start, s.package)
            pairs = {lag: Index(match(kept, s.flows, lag), lambda p: p[0].start, lambda p: s.package(p[0]))
                     for lag in LAGS}
            cells[(gap, minimum)] = (arriving, pairs)
    for package in (s.packages() if packages is None else packages):
        for window_min in WINDOWS_MIN:
            for start, end, short in windows(s.end, window_min * 60_000):
                lossy = any(a < end and b > start for a, b in s.lossy)
                up, down, events = bytes_by.between(package, start, end)
                started = flows_by.between(package, start, end)
                context = {
                    "fan_out": len({f.key for f in started}),
                    "screen_off_share": off_share(s.screen, start, end), "all_off": all_off(s.screen, start, end),
                    "upload_share": Fraction(up, up + down) if up + down else None, "up_bytes": up, "down_bytes": down,
                }
                for gap in GAPS_MS:
                    for minimum in MIN_BYTES:
                        arriving, pairs = cells[(gap, minimum)]
                        n = arriving.count(package, start, end)
                        if not (n or events or started):
                            continue
                        row = {"package": package, "window_min": window_min, "start_ms": start, "end_ms": end,
                               "short": short, "lossy": lossy, "gap_ms": gap, "min_bytes": minimum, "arriving": n,
                               **context}
                        for lag in LAGS:
                            these = pairs[lag].between(package, start, end)
                            row[f"{lag}_one"] = None if lossy else len(these)
                            row[f"{lag}_two"] = None if lossy else two_way(these)
                        yield row


def text(value):
    if value is None:
        return "-"
    if isinstance(value, bool):
        return "1" if value else "0"
    return str(value)


def write_grid(path, rows):
    """Writes features.tsv as the rows come, keeping none: gives each package's `Summary` of them."""
    summaries = {}
    with open(path, "w", encoding="utf-8") as f:
        f.write("\t".join(FEATURE_COLUMNS) + "\n")
        for r in rows:
            f.write("\t".join(text(r[c]) for c in FEATURE_COLUMNS) + "\n")
            summaries.setdefault(r["package"], Summary()).add(r)
    return summaries


class Summary:
    """The private record's 2b features of one app (calibrating or of its own group only, section 7a), kept as running
    values while its rows stream past: per cell, its windows, short and lossy ones, the largest coupled fraction among
    windows with a coupled count of at least 20 (as section 6 reads M_C) and the largest coupled count, and per window
    length the largest fan-out, also among windows with a screen-off share of at least 0.9 (M_F and M_F,off)."""

    def __init__(self):
        self.cells, self.fan = {}, {}

    def add(self, r):
        key = (r["window_min"], r["gap_ms"], r["min_bytes"])
        cell = self.cells.get(key)
        if cell is None:
            cell = self.cells[key] = {"windows": 0, "short": 0, "lossy": 0,
                                      **{f"{lag}_{way}": [None, 0] for lag in LAGS for way in ("one", "two")}}
        cell["windows"] += 1
        cell["short"] += bool(r["short"])
        cell["lossy"] += bool(r["lossy"])
        for lag in LAGS:
            for way in ("one", "two"):
                count = r[f"{lag}_{way}"]
                if count is None:
                    continue
                best = cell[f"{lag}_{way}"]
                if count >= 20:
                    fraction = Fraction(count, r["arriving"])
                    best[0] = fraction if best[0] is None else max(best[0], fraction)
                best[1] = max(best[1], count)
        # Fan-out is the same in each cell's row of a window, so the maxima over every row are the windows' maxima.
        fan = self.fan.setdefault(r["window_min"], {"max": 0, "max_off": 0})
        fan["max"] = max(fan["max"], r["fan_out"])
        if r["screen_off_share"] is not None and r["screen_off_share"] >= Fraction(9, 10):
            fan["max_off"] = max(fan["max_off"], r["fan_out"])

    def result(self):
        cells = []
        for window_min in WINDOWS_MIN:
            for gap in GAPS_MS:
                for minimum in MIN_BYTES:
                    c = self.cells.get((window_min, gap, minimum))
                    if c is None:
                        continue
                    cell = {"window_min": window_min, "gap_ms": gap, "min_bytes": minimum, "windows": c["windows"],
                            "short": c["short"], "lossy": c["lossy"]}
                    for lag in LAGS:
                        for way in ("one", "two"):
                            fraction, count = c[f"{lag}_{way}"]
                            cell[f"{lag}_{way}"] = {"max_fraction_20": str(fraction) if fraction is not None else None,
                                                    "max_count": count}
                    cells.append(cell)
        fan = {str(w): {"max": self.fan.get(w, {}).get("max", 0), "max_off": self.fan.get(w, {}).get("max_off", 0)}
               for w in WINDOWS_MIN}
        return {"coupling": cells, "fan_out": fan}


def summary(rows, package):
    """`Summary` of one package's rows among `rows`."""
    s = Summary()
    for r in rows:
        if r["package"] == package:
            s.add(r)
    return s.result()


TRIP_WINDOWS_MIN = (5, 15)
TRIP_GAP_MS = 20
TRIP_MIN_BYTES = 1024
TRIP_LAGS = ("either", "symmetric")
TRIP_TYPES = ("background", "screen-off", "passive")


def tripwire(session, now, session_type, exempt=()):
    """Section 8 at one drain: for each package not exempt, its traffic in the trailing 5 and 15 minutes before `now`
    (relative ms), with g = 20 ms, b = 1 KiB and the either and symmetric lags. It trips on (a) a coupled fraction of at
    least 1/2 with a coupled count of at least 50, in a window whose screen-off share is at least 1/2 or in a background,
    screen-off or passive session; or (b) a fan-out of at least 50 with every screen sample of the window off. Returns
    (package, 'tripwire-coupling' or 'tripwire-fanout') once per package, coupling first."""
    s = session
    kept = [b for b in bursts(s.events, TRIP_GAP_MS) if b.bytes >= TRIP_MIN_BYTES]
    arriving = Index([b for b in kept if b.down], lambda b: b.start, s.package)
    pairs = {lag: Index(match(kept, s.flows, lag), lambda p: p[0].start, lambda p: s.package(p[0])) for lag in TRIP_LAGS}
    flows_by = Index([f for f in s.flows.values() if f.start >= 0], lambda f: f.start, lambda f: f.package)
    trips = []
    for package in s.packages():
        if package in exempt:
            continue
        found = None
        for window_min in TRIP_WINDOWS_MIN:
            start, end = max(0, now - window_min * 60_000), now
            share = off_share(s.screen, start, end)
            context = session_type in TRIP_TYPES or (share is not None and share >= Fraction(1, 2))
            n = len(arriving.between(package, start, end))
            for lag in TRIP_LAGS:
                c = len(pairs[lag].between(package, start, end))
                if context and c >= 50 and n and Fraction(c, n) >= Fraction(1, 2):
                    found = found or "tripwire-coupling"
            if found is None and len({f.key for f in flows_by.between(package, start, end)}) >= 50 \
                    and all_off(s.screen, start, end):
                found = "tripwire-fanout"
        if found:
            trips.append((package, found))
    return trips


def thresholds(*_args, **_kwargs):
    """The entry point for PREREG-2b sections 6 and 7 (T_F, T_F,off, T_C, the fallback, and the held-out check). Not
    built in this unit: the analysis runs once, after the last session, from the kept features.tsv files and the
    split."""
    raise NotImplementedError("PREREG-2b sections 6 and 7 are computed after the lab's last session; not built yet")
