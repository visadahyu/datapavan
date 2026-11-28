#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The analysis of scripts/verify-lab.sh's traced traffic (audit-T-plan K-1, K-2), on the trace's drains, the log's
export and the burst lab's event log:

  verify_lab.py --traces DIR --logs DIR --events EVENTS --uid UID --ports bursts=P,relay-in=P,relay-out=P,tick-down=P,tick-up=P
                --stop-uptime-ms MS

1. Every event's (epoch, flow) is a segment's flow in the export (the trace's flows are the log's).
2. For each flow opened after the trace's start and ended before its stop, the trace's bytes each way equal the sum of
   its segments' up and down; the fixture's TCP flows (bursts, relay-in, relay-out) must be among them, so that the
   check cannot pass on no flow (the review's minor 19).
3. The bursts flow, cut by PREREG-2b's burst rule: exactly 6 bursts under g = 50 ms and 14 under g = 20 ms, as the
   schedule makes them; under g = 5 ms, from 22 (the schedule's count) to 30, since the 3 ms gaps of the first groups
   can widen past 5 ms on the way. With the minimum b = 4 KiB, 6 under g = 50 ms and 9 under g = 20 ms (the single
   1 KiB sends of the 30 ms groups fall below it), as with b = 1 KiB all count.
4. The relay pair: at least 25 of its 30 arriving bursts coupled under the end lag, the median of B.start - A.end
   within 5 ms of the fixture's 20 ms.
5. The 20 ms two-way ticker's chance rate: the share of its arriving ticks coupled under the start lag with g = 5 ms and
   b = 1 KiB, which periodic traffic both ways makes near 1; at least 0.8.
6. The TCP down lag of audit A4, reported: per burst of the schedule, the trace's time (by the header's wall-clock
   start) minus the lab's send time, its median and the spread from the 10th to the 90th percentile; the spread must
   stay under 50 ms (the two clocks' offset is in the median, not in the spread).
7. Reported, not checked: the ticker's first datagrams apart from its steady ones (FORMAT-builder-a.md: a UDP datagram
   that waits while its flow opens is stamped when it is sent, after the wait). Down, each datagram's trace time minus
   the lab's send; up, each datagram's time against the fixture's 20 ms cadence, as its excess over the steady ones'.
Prints "ok: ..." per check and exits 1 at the first that fails.
"""
import argparse
import glob
import json
import os
import statistics
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import bursttrace  # noqa: E402
import features  # noqa: E402


def fail(text):
    print(f"LAB CHECK FAILED: {text}", file=sys.stderr)
    sys.exit(1)


def load(args):
    blobs = []
    for path in sorted(glob.glob(os.path.join(args.traces, "trace-*.bin"))):
        with open(path, "rb") as f:
            blobs.append(f.read())
    trace = bursttrace.read(blobs)
    segments = {}
    for path in sorted(glob.glob(os.path.join(args.logs, "*.jsonl"))):
        with open(path, encoding="utf-8") as f:
            for line in f:
                if line.strip():
                    segments.setdefault(line.strip(), json.loads(line))
    events = []
    with open(args.events, encoding="utf-8") as f:
        for line in f:
            v = line.split()
            if len(v) == 4 and v[0] in ("send", "recv"):
                events.append((v[0], v[1], int(v[2]), int(v[3])))
    return trace, [s for s in segments.values() if s.get("kind") == "segment"], events


def check(args):
    trace, segments, lab_events = load(args)
    ports = dict(p.split("=") for p in args.ports.split(","))
    flows = features.flows_from_segments(segments, trace, {args.uid: "fixture"}, features.Suffixes())
    # 1. Every event joins a segment.
    unjoined = {(e.epoch, e.flow) for e in trace.events} - set(flows)
    if unjoined:
        fail(f"{len(unjoined)} traced flows are no segment's flow in the export: {sorted(unjoined)[:5]}")
    print(f"ok: every one of the trace's {len(trace.events)} events is on a flow the log's export names")
    # 2. Byte sums for the flows inside the trace.
    stop_wall = trace.wall_start + args.stop_uptime_ms - trace.boot_start
    sums = {}
    for s in segments:
        key = (features.epoch_at(trace.epochs, int(s["start"]) - trace.wall_start), int(s["flow"]))
        x = sums.setdefault(key, {"up": 0, "down": 0, "first": s["start"], "last": s["end"], "open": False})
        x["up"] += int(s["up"])
        x["down"] += int(s["down"])
        x["first"], x["last"] = min(x["first"], s["start"]), max(x["last"], s["end"])
    traced = {}
    for e in trace.events:
        t = traced.setdefault((e.epoch, e.flow), {"up": 0, "down": 0})
        t["down" if e.down else "up"] += e.bytes
    inside = [k for k, x in sums.items() if x["first"] >= trace.wall_start and x["last"] <= stop_wall]
    tcp = {int(ports[p]) for p in ("bursts", "relay-in", "relay-out")}
    missing = tcp - {flows[k].port for k in inside if k in flows}
    if missing:
        fail(f"no flow of the fixture's port(s) {sorted(missing)} lies inside the trace: the byte check would check nothing")
    for key in inside:
        got = traced.get(key, {"up": 0, "down": 0})
        if (got["up"], got["down"]) != (sums[key]["up"], sums[key]["down"]):
            fail(f"flow {key}: the trace has {got['up']} B up and {got['down']} B down, its segments "
                 f"{sums[key]['up']} and {sums[key]['down']}")
    print(f"ok: the trace's bytes equal the segments' for all {len(inside)} flows inside the trace")
    by_port = {}
    for key, f in flows.items():
        by_port.setdefault(f.port, []).append(key)
    events, _ = features.clean(trace.events, flows)

    def on(port_name):
        keys = set(by_port.get(int(ports[port_name]), []))
        return [e for e in events if (e.epoch, e.flow) in keys]
    # 3. Bursts on the known schedule.
    down = [e for e in on("bursts") if e.down]
    counts = {g: len(features.bursts(down, g)) for g in features.GAPS_MS}
    big = {g: sum(1 for b in features.bursts(down, g) if b.bytes >= 4096) for g in (20, 50)}
    if big != {20: 9, 50: 6}:
        fail(f"the schedule's bursts of at least 4 KiB under g = 20, 50 ms: {big[20]}, {big[50]} (want 9, 6)")
    if any(b.bytes < 1024 for g in features.GAPS_MS for b in features.bursts(down, g)):
        fail("a burst of the schedule is under 1 KiB: every send is 1 KiB at least")
    if counts[50] != 6 or counts[20] != 14 or not 22 <= counts[5] <= 30:
        fail(f"the schedule's bursts under g = 5, 20, 50 ms: {counts[5]}, {counts[20]}, {counts[50]} "
             "(want 22 to 30, 14, 6)")
    print(f"ok: the schedule's bursts under g = 5, 20, 50 ms: {counts[5]}, {counts[20]}, {counts[50]}; "
          f"of at least 4 KiB under g = 20, 50 ms: {big[20]}, {big[50]}")
    # 4. The relay pair.
    relay = on("relay-in") + on("relay-out")
    kept = [b for b in features.bursts(relay, 20) if b.bytes >= 1024]
    pairs = features.match(kept, flows, "end")
    lags = [b.start - a.end for a, b in pairs]
    arriving = [b for b in kept if b.down]
    if len(pairs) < 25 or abs(statistics.median(lags) - 20) > 5:
        fail(f"the relay pair: {len(pairs)} of {len(arriving)} arriving bursts coupled, lags {sorted(lags)[:10]}")
    print(f"ok: the relay pair coupled {len(pairs)} of {len(arriving)} times, the median lag {statistics.median(lags)} ms")
    # 5. The ticker's chance rate.
    ticks = on("tick-down") + on("tick-up")
    kept = [b for b in features.bursts(ticks, 5) if b.bytes >= 1024]
    arriving = [b for b in kept if b.down]
    coupled = len(features.match(kept, flows, "start"))
    rate = coupled / len(arriving) if arriving else 0
    if rate < 0.8:
        fail(f"the ticker's chance rate under the start lag: {coupled} of {len(arriving)}")
    print(f"ok: the ticker's chance rate under the start lag: {coupled} of {len(arriving)} ({rate:.2f})")
    # 6. The TCP down lag.
    sends = [ms for kind, name, _, ms in lab_events if kind == "send" and name == "bursts"]
    seen = sorted(e.t for e in down)
    lags = []
    for ms in sends:
        rel = ms - trace.wall_start
        later = [t for t in seen if t >= rel - 1000]
        if later:
            lags.append(min(later, key=lambda t: abs(t - rel)) - rel)
    if len(lags) < 10:
        fail(f"only {len(lags)} of the lab's {len(sends)} sends were found in the trace")
    lags.sort()
    spread = lags[int(0.9 * (len(lags) - 1))] - lags[int(0.1 * (len(lags) - 1))]
    if spread >= 50:
        fail(f"the TCP down lag spreads {spread} ms from its 10th to its 90th percentile")
    print(f"ok: the TCP down lag (trace time minus the lab's send, clocks' offset included): median "
          f"{statistics.median(lags)} ms, 10th to 90th percentile spread {spread} ms")
    # 7. The ticker's first datagrams, apart from the steady ones (reported).
    for line in first_datagrams(trace, on, lab_events):
        print(line)
    return 0


FIRST = 5


def first_datagrams(trace, on, lab_events):
    """The report of check 7: the ticker's first FIRST datagrams each way, apart from its steady ones."""
    out = []
    downs = sorted(e.t for e in on("tick-down") if e.down)
    sends = sorted(ms - trace.wall_start for kind, name, _, ms in lab_events if kind == "send" and name == "tick-down")
    if downs and len(downs) == len(sends) and len(downs) > 2 * FIRST:
        lags = [t - s for t, s in zip(downs, sends)]
        out.append(f"report: the ticker's first {FIRST} datagrams down reached the trace {lags[:FIRST]} ms after the "
                   f"lab's send; the steady ones' median {statistics.median(lags[FIRST:])} ms (clocks' offset included)")
    else:
        out.append(f"report: the ticker's datagrams down: {len(downs)} traced, {len(sends)} sent; not paired")
    ups = sorted(e.t for e in on("tick-up") if not e.down)
    if len(ups) > 2 * FIRST:
        base = [t - 20 * i for i, t in enumerate(ups)]
        steady = statistics.median(base[FIRST:])
        out.append(f"report: the ticker's first {FIRST} datagrams up were stamped {[b - steady for b in base[:FIRST]]} ms "
                   "after the fixture's 20 ms cadence of the steady ones (a wait while the flow opened shows here)")
    else:
        out.append(f"report: the ticker's datagrams up: {len(ups)} traced, too few to read apart")
    return out


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--traces", required=True)
    parser.add_argument("--logs", required=True)
    parser.add_argument("--events", required=True)
    parser.add_argument("--uid", type=int, required=True)
    parser.add_argument("--ports", required=True)
    parser.add_argument("--stop-uptime-ms", type=int, required=True)
    return check(parser.parse_args(argv))


if __name__ == "__main__":
    sys.exit(main())
