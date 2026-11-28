# SPDX-License-Identifier: Apache-2.0
"""Tests of the burst trace's reader and of PREREG-2b's features, on synthetic traces with known bursts and couplings.

  python3 -I -m unittest discover -s scripts/real-apps -p 'test_*.py'
"""
import os
import sys
import unittest
from fractions import Fraction

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import bursttrace  # noqa: E402
import features  # noqa: E402
from bursttrace import Event  # noqa: E402
from features import Flow  # noqa: E402

UID = 10100
PKG = "org.example.app"


def flow(n, domain, prefix="203.0.113.0/24", start=0, package=PKG, epoch=0, blocked=False, asn=64500):
    return Flow(epoch, n, package, 6, 443, domain, prefix, asn, 0, blocked, start, start + 1000)


def run(t0, t1, step, size, n, down, uid=UID, epoch=0):
    """Events every `step` ms from t0 to t1 inclusive on flow n."""
    return [Event(t, epoch, n, uid, down, False, size) for t in range(t0, t1 + 1, step)]


def session(events, flows, end=60_000, screen=None, lossy=()):
    return features.Session(events, {(f.epoch, f.flow): f for f in flows}, screen or [], end, list(lossy))


class TraceFile(unittest.TestCase):
    def test_round_trip_epochs_and_flags(self):
        one = bursttrace.encode([(5, 1, UID, True, False, 1500), ("epoch", 9, 1), (12, 1, None, False, True, 7)],
                                wall_start=1_700_000_000_000, boot_start=42, dropped=3, still_on=True)
        two = bursttrace.encode([(20, 1, UID, False, False, 2**31)], wall_start=1_700_000_000_000, boot_start=42)
        trace = bursttrace.read([one, two])
        self.assertEqual([(e.t, e.epoch, e.flow, e.uid, e.down, e.held) for e in trace.events],
                         [(5, 0, 1, UID, True, False), (12, 1, 1, None, False, True), (20, 1, 1, UID, False, False)])
        self.assertEqual(trace.events[2].bytes, bursttrace.BYTES_MASK)  # saturating
        self.assertEqual(trace.epochs, {0: 0, 1: 9})
        self.assertEqual([d["on"] for d in trace.drains], [True, False])
        self.assertEqual(trace.dropped, 3)

    def test_zeroed_starts_and_bad_files(self):
        data = bursttrace.encode([(1, 2, UID, True, False, 10)], wall_start=123, boot_start=456)
        zeroed = bursttrace.zero_starts(data)
        head = bursttrace.header(zeroed)
        self.assertEqual((head["wall_start"], head["boot_start"], head["events"]), (0, 0, 1))
        self.assertEqual(zeroed[32:], data[32:])
        with self.assertRaises(bursttrace.TraceError):
            bursttrace.header(data[:-1])
        with self.assertRaises(bursttrace.TraceError):
            bursttrace.header(b"XXXX" + data[4:])


class Destinations(unittest.TestCase):
    def setUp(self):
        self.s = features.Suffixes()

    def test_the_pinned_tables(self):
        self.assertEqual(features.sha256_of(features.PUBLIC_SUFFIX), features.PSL_SHA256)
        import tempfile
        with tempfile.NamedTemporaryFile("w", suffix=".dat", delete=False) as f:
            f.write("com\n")
        try:
            with self.assertRaises(ValueError):
                features.Suffixes(f.name)
            self.assertEqual(features.Suffixes(f.name, pin=None).registrable("a.b.com"), "b.com")
        finally:
            os.unlink(f.name)

    def test_public_suffix_list(self):
        self.assertEqual(self.s.registrable("a.b.example.co.uk"), "example.co.uk")
        self.assertEqual(self.s.registrable("in.burstlab-a.home.arpa"), "burstlab-a.home.arpa")
        self.assertEqual(self.s.registrable("a.b.ck"), "a.b.ck")  # *.ck: b.ck is a suffix
        self.assertEqual(self.s.registrable("www.ck"), "www.ck")  # !www.ck
        self.assertIsNone(self.s.registrable("co.uk"))
        self.assertIsNone(self.s.registrable("192.0.2.1"))
        self.assertEqual(features.prefix("2001:db8:1:2::5"), "2001:db8:1::/48")

    def test_differ(self):
        self.assertTrue(features.differ(flow(1, "a.com"), flow(2, "b.com")))
        self.assertFalse(features.differ(flow(1, "a.com"), flow(2, "a.com", prefix="198.51.100.0/24")))
        self.assertFalse(features.differ(flow(1, "-"), flow(2, "a.com")))  # same /24 when either has no domain
        self.assertTrue(features.differ(flow(1, "-"), flow(2, "a.com", prefix="198.51.100.0/24")))

    def test_flows_from_segments_join_epochs(self):
        trace = bursttrace.Trace(1_000_000, 0, [], {0: 0, 1: 50_000}, 0, True, 1, [])
        segments = [
            {"kind": "segment", "flow": 3, "uid": UID, "start": 1_010_000, "end": 1_020_000, "namedBy": 1,
             "name": "x.example.com", "address": "203.0.113.9", "asn": 64500, "protocol": 6, "port": 443, "via": 0,
             "blocked": False},
            {"kind": "segment", "flow": 3, "uid": UID, "start": 1_060_000, "end": 1_070_000, "namedBy": 3,
             "name": "Some Org", "address": "2001:db8::1", "asn": 1, "protocol": 17, "port": 443, "via": 0,
             "blocked": True},
            {"kind": "lookups", "uid": UID, "start": 0, "end": 1, "count": 2},
        ]
        flows = features.flows_from_segments(segments, trace, {UID: PKG}, self.s)
        self.assertEqual(flows[(0, 3)].domain, "example.com")
        self.assertEqual(flows[(0, 3)].prefix, "203.0.113.0/24")
        self.assertEqual(flows[(1, 3)].domain, "-")  # named by organisation: no DNS name
        self.assertEqual(flows[(1, 3)].prefix, "2001:db8::/48")
        self.assertTrue(flows[(1, 3)].blocked)

    def test_flows_tsv_round_trip(self):
        import tempfile
        flows = {(0, 1): flow(1, "a.com"), (1, 1): flow(1, "-", epoch=1, start=-5)}
        with tempfile.TemporaryDirectory() as d:
            features.write_flows(os.path.join(d, "flows.tsv"), flows)
            self.assertEqual(features.read_flows(os.path.join(d, "flows.tsv")), flows)


class Cleaning(unittest.TestCase):
    def test_held_no_uid_and_unjoined_events_are_deleted_and_counted(self):
        events = [Event(1, 0, 1, UID, True, False, 10), Event(2, 0, 1, UID, True, True, 10),
                  Event(3, 0, 1, None, True, False, 10), Event(4, 0, 9, UID, True, False, 10)]
        kept, counts = features.clean(events, {(0, 1): flow(1, "a.com")})
        self.assertEqual([e.t for e in kept], [1])
        self.assertEqual(counts, {"held": 1, "no_uid": 1, "no_flow": 1})


class Bursts(unittest.TestCase):
    def test_gaps(self):
        # Five sends 3 ms apart, then five 10 ms apart, then five 30 ms apart, groups 500 ms apart.
        events = run(0, 12, 3, 300, 1, True) + run(600, 640, 10, 300, 1, True) + run(1200, 1320, 30, 300, 1, True)
        self.assertEqual(len(features.bursts(events, 5)), 1 + 5 + 5)
        self.assertEqual(len(features.bursts(events, 20)), 1 + 1 + 5)
        self.assertEqual(len(features.bursts(events, 50)), 3)
        first = features.bursts(events, 50)[0]
        self.assertEqual((first.start, first.end, first.bytes), (0, 12, 1500))

    def test_tcp_down_records_out_of_time_order(self):
        # A TCP down record carries its upstream read's time, so it can follow a later record of another flow
        # (FORMAT-builder-a.md): the bursts are cut on each flow's events sorted by time.
        events = [Event(30, 0, 1, UID, True, False, 600), Event(100, 0, 2, UID, False, False, 50),
                  Event(10, 0, 1, UID, True, False, 600), Event(20, 0, 1, UID, True, False, 600),
                  Event(95, 0, 1, UID, True, False, 600)]
        cut = [b for b in features.bursts(events, 20) if b.down]
        self.assertEqual([(b.start, b.end, b.bytes) for b in cut], [(10, 30, 1800), (95, 95, 600)])

    def test_never_across_epochs_or_directions(self):
        events = [Event(0, 0, 1, UID, True, False, 10), Event(1, 1, 1, UID, True, False, 10),
                  Event(2, 1, 1, UID, False, False, 10)]
        self.assertEqual(len(features.bursts(events, 50)), 3)


class Spans(unittest.TestCase):
    def test_traced_span_and_lossy_spans(self):
        drains = [{"t": 60_000, "on": True, "dropped": 0}, {"t": 120_000, "on": True, "dropped": 5},
                  {"t": 180_000, "on": False, "dropped": 0}]
        self.assertEqual(features.span_end(drains, 200_000), 120_000)
        self.assertEqual(features.lossy_spans(drains), [(60_000, 120_000)])
        self.assertEqual(features.span_end([], 200_000), 200_000)
        # A drain the runner lost (no answer, drain-failed, a file not pulled) makes its span lossy (the review's R9).
        lost = [{"t": 60_000, "on": True, "dropped": 0}, {"t": 120_000, "on": None, "dropped": 0, "lost": True},
                {"t": 180_000, "on": True, "dropped": 0}]
        self.assertEqual(features.lossy_spans(lost), [(60_000, 120_000)])
        self.assertEqual(features.span_end(lost, 200_000), 180_000)

    def test_sliding_windows_and_a_short_span(self):
        w = features.windows(20 * 60_000, 5 * 60_000)
        self.assertEqual(len(w), (20 - 5) * 6 + 1)
        self.assertEqual(w[1], (10_000, 310_000, False))
        self.assertEqual(features.windows(100_000, 300_000), [(0, 100_000, True)])


def relay(answer_at):
    """An arriving burst on A from 1000 to 1200 ms (41 events of 100 B), and a leaving burst on B of 11 events of
    100 B starting at `answer_at`."""
    return run(1000, 1200, 5, 100, 1, True) + run(answer_at, answer_at + 100, 10, 100, 2, False)


class Coupling(unittest.TestCase):
    def flows(self, b="b.com"):
        return [flow(1, "a.com"), flow(2, b)]

    def pairs(self, events, lag, flows=None, minimum=1024, gap=20):
        s = session(events, flows or self.flows())
        kept = [x for x in features.bursts(s.events, gap) if x.bytes >= minimum]
        return features.match(kept, s.flows, lag)

    def test_streamed_relay_either_couples_end_misses(self):
        events = relay(1030)  # the answer leg starts inside the arriving burst
        self.assertEqual(len(self.pairs(events, "start")), 1)
        self.assertEqual(len(self.pairs(events, "end")), 0)
        self.assertEqual(len(self.pairs(events, "either")), 1)
        self.assertEqual(len(self.pairs(events, "symmetric")), 1)

    def test_store_and_forward_relay_end_couples(self):
        events = relay(1220)  # 20 ms after the arriving burst ended
        self.assertEqual(len(self.pairs(events, "start")), 0)
        self.assertEqual(len(self.pairs(events, "end")), 1)
        self.assertEqual(len(self.pairs(events, "either")), 1)

    def test_symmetric_counts_a_leaving_burst_before(self):
        events = run(1000, 1100, 10, 100, 1, True) + run(970, 1070, 10, 100, 2, False)
        self.assertEqual(len(self.pairs(events, "start")), 0)
        self.assertEqual(len(self.pairs(events, "symmetric")), 1)

    def test_same_destination_flow_and_minimum(self):
        self.assertEqual(len(self.pairs(relay(1030), "either", flows=self.flows(b="a.com"))), 0)
        small = run(1000, 1200, 5, 100, 1, True) + run(1030, 1060, 10, 100, 2, False)  # 400 B leaving
        self.assertEqual(len(self.pairs(small, "either")), 0)
        self.assertEqual(len(self.pairs(relay(1030), "either", minimum=4096)), 0)  # b on both bursts

    def test_one_to_one_earliest_unused(self):
        # Two arriving bursts 30 ms apart on A, one leaving burst on B and one on C after both.
        events = (run(1000, 1010, 5, 400, 1, True) + run(1100, 1110, 5, 400, 1, True)
                  + run(1120, 1130, 5, 600, 2, False) + run(1140, 1150, 5, 600, 3, False))
        flows = [flow(1, "a.com"), flow(2, "b.com"), flow(3, "c.com")]
        pairs = self.pairs(events, "symmetric", flows=flows, gap=20)
        self.assertEqual([(a.start, b.flow) for a, b in pairs], [(1100, 2)])
        pairs = self.pairs(events, "end", flows=flows, gap=20)
        self.assertEqual([(a.start, b.start) for a, b in pairs], [(1100, 1120)])
        # With both leaving bursts in reach of the second arriving burst, the first takes neither (too far), the
        # second takes the earliest.
        events = (run(1095, 1105, 5, 400, 1, True) + run(1100, 1110, 5, 400, 4, True)
                  + run(1120, 1130, 5, 600, 2, False) + run(1140, 1150, 5, 600, 3, False))
        flows.append(flow(4, "d.com"))
        pairs = self.pairs(events, "start", flows=flows, gap=20)
        self.assertEqual([(a.flow, b.flow) for a, b in pairs], [(1, 2), (4, 3)])

    def test_two_way_needs_both_directions_and_balance(self):
        def pair_events(back_bytes):
            return (run(1000, 1010, 5, 400, 1, True) + run(1020, 1030, 5, 400, 2, False)
                    + run(2000, 2010, 5, 400, 2, True) + run(2020, 2030, 5, back_bytes, 1, False))
        for back, expected in ((400, 2), (900, 0), (190, 0)):
            s = session(pair_events(back), self.flows())
            kept = [x for x in features.bursts(s.events, 20) if x.bytes >= 0]
            self.assertEqual(features.two_way(features.match(kept, s.flows, "start")), expected, back)
        s = session(run(1000, 1010, 5, 400, 1, True) + run(1020, 1030, 5, 400, 2, False), self.flows())
        kept = features.bursts(s.events, 20)
        self.assertEqual(features.two_way(features.match(kept, s.flows, "start")), 0)


class Context(unittest.TestCase):
    def test_screen_step_function_and_all_off(self):
        samples = [(0, "on"), (100, "off"), (250, "doze"), (300, "on")]
        self.assertEqual(features.off_share(samples, 0, 400), Fraction(200, 400))
        self.assertEqual(features.off_share(samples, 100, 300), Fraction(1))
        self.assertTrue(features.all_off(samples, 120, 299))
        self.assertFalse(features.all_off(samples, 50, 200))
        self.assertIsNone(features.off_share([], 0, 10))
        self.assertFalse(features.all_off([], 0, 10))
        # Unknown time counts in the denominator, as not off (the review's minor 10): little data cannot reach 0.9.
        gaps = [(0, "off"), (100, "unknown"), (200, "off")]
        self.assertEqual(features.off_share(gaps, 0, 300), Fraction(2, 3))
        self.assertEqual(features.off_share([(250, "off")], 0, 300), Fraction(1, 6))
        self.assertIsNone(features.off_share([(0, "unknown")], 0, 300))
        screen = features.Screen(samples)
        for start, end in ((0, 400), (100, 300), (120, 299), (50, 200), (301, 900), (-50, 10)):
            self.assertEqual(features.off_share(screen, start, end), features.off_share(samples, start, end))
            self.assertEqual(features.all_off(screen, start, end), features.all_off(samples, start, end))


class Grid(unittest.TestCase):
    def test_rows_lossy_fan_out_and_upload(self):
        flows = [flow(1, "a.com", start=1000), flow(2, "b.com", start=2000), flow(3, "-", start=3000, blocked=True),
                 flow(4, "c.com", start=-10)]
        events = relay(1030) + run(400_000, 400_010, 5, 10, 1, False)
        s = session(events, flows, end=20 * 60_000, screen=[(0, "on")], lossy=[(300_000, 360_000)])
        rows = list(features.grid(s))
        first = [r for r in rows if (r["window_min"], r["start_ms"], r["gap_ms"], r["min_bytes"]) == (5, 0, 20, 1024)][0]
        self.assertEqual(first["arriving"], 1)
        self.assertEqual(first["either_one"], 1)
        self.assertEqual(first["end_one"], 0)
        self.assertEqual(first["fan_out"], 3)  # a.com, b.com, the blocked unnamed flow; not flow 4 (before the trace)
        self.assertEqual(first["upload_share"], Fraction(1100, 1100 + 4100))
        self.assertEqual(first["screen_off_share"], Fraction(0))
        lossy = [r for r in rows if r["window_min"] == 5 and r["start_ms"] == 110_000][0]
        self.assertTrue(lossy["lossy"])
        self.assertIsNone(lossy["either_one"])
        self.assertTrue(all(r["window_min"] != 60 or r["short"] for r in rows))

    def test_summary_and_write(self):
        import tempfile
        s = session(relay(1030), [flow(1, "a.com"), flow(2, "b.com")], end=60_000)
        rows = list(features.grid(s))
        summary = features.summary(rows, PKG)
        self.assertEqual(summary["fan_out"]["5"]["max"], 2)
        with tempfile.TemporaryDirectory() as d:
            written = features.write_grid(os.path.join(d, "f.tsv"), features.grid(s))
            with open(os.path.join(d, "f.tsv")) as f:
                self.assertEqual(f.readline().rstrip("\n").split("\t"), list(features.FEATURE_COLUMNS))
                self.assertEqual(sum(1 for _ in f), len(rows))
        self.assertEqual(written[PKG].result(), summary)
        self.assertEqual(s.window_counts(), {5: 1, 15: 1, 60: 1})

    def test_shared_uids_have_no_rows(self):
        flows = [flow(1, "a.com"), flow(2, "b.com", package="shared:10300")]
        s = session(run(1000, 1100, 5, 100, 1, True) + run(1000, 1100, 5, 100, 2, True), flows, end=60_000)
        self.assertEqual(s.packages(), [PKG])
        self.assertEqual({r["package"] for r in features.grid(s)}, {PKG})
        self.assertEqual({r["package"] for r in features.grid(s, ["shared:10300"])}, {"shared:10300"})

    def test_a_long_run_streams_in_bounded_memory(self):
        # The review's R11: a synthetic 4-hour session of 3 apps, each with a 2-flow relay burst every 2 minutes and
        # a flow to a new domain every minute, gives tens of thousands of rows. Before the fix they were all held
        # (about 1.2 KiB each: 13 GiB for 72 hours and 25 apps); streamed, the peak is the events', bursts' and
        # pairs' indices and one row: under 8 MiB here, whatever the number of rows.
        import tempfile
        import tracemalloc
        hours, apps = 4, [f"org.example.app{i}" for i in range(3)]
        flows, events, n = [], [], 0
        for k, package in enumerate(apps):
            uid = UID + k
            for minute in range(hours * 60):
                n += 1
                flows.append(flow(n, f"d{n}.com", start=minute * 60_000, package=package))
                if minute % 2 == 0:
                    t = minute * 60_000 + 500
                    flows.append(flow(n + 100_000, f"r{n}.net", start=t, package=package))
                    events += run(t, t + 40, 5, 300, n, True, uid=uid)
                    events += run(t + 60, t + 100, 5, 300, n + 100_000, False, uid=uid)
        s = session(events, flows, end=hours * 3_600_000, screen=features.Screen([(0, "on"), (3_600_000, "off")]))
        with tempfile.TemporaryDirectory() as d:
            tracemalloc.start()
            try:
                written = features.write_grid(os.path.join(d, "features.tsv"), features.grid(s, apps))
                peak = tracemalloc.get_traced_memory()[1]
            finally:
                tracemalloc.stop()
            with open(os.path.join(d, "features.tsv")) as f:
                rows = sum(1 for _ in f) - 1
        self.assertGreater(rows, 60_000)
        self.assertEqual(set(written), set(apps))
        self.assertLess(peak, 8 * 2**20, f"{rows} rows streamed with a peak of {peak / 2**20:.1f} MiB")

    def test_thresholds_entry_point_says_not_built(self):
        with self.assertRaises(NotImplementedError):
            features.thresholds()


class Tripwire(unittest.TestCase):
    def relays(self, count, flows):
        events = []
        for i in range(count):
            t = 10_000 + i * 1000
            events += run(t, t + 20, 5, 300, 1, True) + run(t + 30, t + 50, 5, 300, 2, False)
        return events

    def test_coupling_trips_in_background_only(self):
        flows = [flow(1, "a.com"), flow(2, "b.com")]
        s = session(self.relays(60, flows), flows, end=120_000, screen=[(0, "on")])
        self.assertEqual(features.tripwire(s, 120_000, "background"), [(PKG, "tripwire-coupling")])
        self.assertEqual(features.tripwire(s, 120_000, "launch"), [])
        self.assertEqual(features.tripwire(s, 120_000, "background", exempt={PKG}), [])
        dark = session(self.relays(60, flows), flows, end=120_000, screen=[(0, "off")])
        self.assertEqual(features.tripwire(dark, 120_000, "hand"), [(PKG, "tripwire-coupling")])
        few = session(self.relays(40, flows), flows, end=120_000, screen=[(0, "off")])
        self.assertEqual(features.tripwire(few, 120_000, "background"), [])

    def test_fan_out_trips_with_every_sample_off(self):
        flows = [flow(i, f"d{i}.com", start=1000 + i) for i in range(1, 51)]
        off = session([], flows, end=120_000, screen=[(0, "off"), (60_000, "doze")])
        self.assertEqual(features.tripwire(off, 120_000, "launch"), [(PKG, "tripwire-fanout")])
        mixed = session([], flows, end=120_000, screen=[(0, "off"), (60_000, "on")])
        self.assertEqual(features.tripwire(mixed, 120_000, "launch"), [])
        fewer = session([], flows[:49], end=120_000, screen=[(0, "off")])
        self.assertEqual(features.tripwire(fewer, 120_000, "screen-off"), [])


if __name__ == "__main__":
    unittest.main()
