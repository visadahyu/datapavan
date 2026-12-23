# SPDX-License-Identifier: Apache-2.0
"""The derivation of the counts per app and second (counters.py), against the vectors the engine's own code is held to
(testdata/engine-seconds.tsv; engine-tie/), and for what the engine does not count yet, the packets, on its own."""
import os
import random
import unittest

import counters
import rules
from counters import ALL, PAYLOAD, Second, derive
from tracefile import FRESH_ENGINE, SET_BACK, Marker, Packet, Trace

HERE = os.path.dirname(os.path.abspath(__file__))
APP = 10001


def packet(wall, payload=100, down=False, uid=APP, flow=1, wire=None):
    return Packet(wall * 1000, wall, flow, uid, down, payload, payload + 28 if wire is None else wire)


def vectors():
    """The file's cases: (name, the counts as events, the expected runs)."""
    cases = []
    with open(os.path.join(HERE, "testdata", "engine-seconds.tsv"), encoding="ascii") as f:
        for line in f:
            if line.startswith("#") or not line.strip():
                continue
            kind, *v = line.rstrip("\n").split("\t")
            if kind == "case":
                cases.append((v[0], [], {}))
            elif kind == "count":
                # A TCP packet's payload is counted apart from its wire bytes (wire 0), so not by Packet's rule.
                cases[-1][1].append(Packet(0, int(v[0]), int(v[1]), APP, v[2] == "down", int(v[3]), int(v[4])))
            else:
                run, second, *bytes_ = map(int, v)
                cases[-1][2].setdefault(run, {})[second] = tuple(bytes_)
    return cases


class Engine(unittest.TestCase):
    def test_the_engines_vectors(self):
        cases = vectors()
        self.assertEqual(len(cases), 11)
        for name, events, expected in cases:
            with self.subTest(name):
                runs = derive(counters.marked(events), 300)
                got = {
                    i: {s: (c.up_bytes, c.down_bytes, c.up_wire, c.down_wire) for s, c in run.apps[APP].items()}
                    for i, run in enumerate(runs)
                }
                self.assertEqual(got, expected)


class Packets(unittest.TestCase):
    def test_a_seconds_edges(self):
        run, = derive([packet(5000), packet(5999), packet(6000)], 300)
        self.assertEqual({s: c.up for s, c in run.apps[APP].items()}, {5: 2, 6: 1})
        self.assertEqual((run.first, run.last), (5, 6))

    def test_small_is_at_or_under_the_size_and_sent(self):
        run, = derive([packet(0, 299), packet(0, 300), packet(0, 301), packet(0, 10, down=True)], 300)
        self.assertEqual(run.apps[APP][0], Second(3, 1, 2, 900, 10, 984, 38))

    def test_a_packet_without_payload_counts_only_where_all_do(self):
        events = [packet(0, 0, wire=52), packet(0, 50), packet(1, 0, down=True, wire=52)]
        run, = derive(events, 300, PAYLOAD)
        self.assertEqual((run.apps[APP][0].up, run.apps[APP][0].small, run.apps[APP][0].down), (1, 1, 0))
        self.assertEqual((run.apps[APP][0].up_wire, run.apps[APP][0].down_wire), (130, 52))
        run, = derive(events, 300, ALL)
        self.assertEqual((run.apps[APP][0].up, run.apps[APP][0].small, run.apps[APP][0].down), (2, 2, 1))

    def test_one_byte_is_a_payload(self):
        self.assertEqual(derive([packet(0, 1)], 300)[0].apps[APP][0].up, 1)

    def test_a_gap_reads_as_noughts_in_a_window(self):
        run, = derive([packet(1000), packet(4000)], 300)
        self.assertEqual([s.up for s in run.window(APP, 0, 6)], [0, 1, 0, 0, 1, 0])
        self.assertEqual([s.up for s in run.window(APP + 1, 0, 2)], [0, 0])

    def test_apps_apart_and_none_kept(self):
        run, = derive([packet(0), packet(0, uid=APP + 1), packet(0, uid=None)], 300)
        self.assertEqual({u: c[0].up for u, c in run.apps.items()}, {APP: 1, APP + 1: 1, None: 1})

    def test_order_within_the_step_does_not_matter(self):
        events = [packet(t) for t in range(0, 990, 7)]
        shuffled = events[:]
        random.Random(3).shuffle(shuffled)
        self.assertNotEqual(events, shuffled)
        self.assertEqual(derive(events, 300), derive(shuffled, 300))
        # Times since the start out of order, as a read stamped before its write: only the wall clock places a count.
        late = [Packet(9_000_000, 1000, 1, APP, False, 5, 33), Packet(1, 1001, 1, APP, False, 5, 33)]
        self.assertEqual(derive(late, 300)[0].apps[APP], {1: Second(2, 0, 2, 10, 0, 66, 0)})

    def test_a_clock_set_back(self):
        marks = lambda *events: sum(isinstance(e, Marker) for e in counters.marked(events))
        # By 999 ms: the same run, the earlier second again. By 1,000: a new one.
        self.assertEqual((marks(packet(5000), packet(4001)), marks(packet(5000), packet(4000))), (0, 1))
        # Against the reading before, not the latest there was.
        self.assertEqual(marks(packet(5000), packet(4100), packet(3200)), 0)
        # Whatever app the reading before was of.
        runs = derive(counters.marked([packet(5000), packet(4000, uid=APP + 1)]), 300)
        self.assertEqual([sorted(r.apps) for r in runs], [[APP], [APP + 1]])

    def test_the_engines_markers_decide_and_not_the_packets(self):
        # The clock went back by two seconds between two packets, in three steps under a second each, with the engine reading it
        # for a lookup after each. It saw no step of a second and wrote no marker: one run.
        run, = derive([packet(5900), packet(3900)], 300)
        self.assertEqual({s: c.up for s, c in run.apps[APP].items()}, {5: 1, 3: 1})
        self.assertEqual((run.first, run.last), (3, 5))
        # It read the clock far ahead for a lookup, then a second back for the next packet, which stands after the one before it: the
        # packets show no step, the marker does, and the same second is counted anew.
        events = [packet(5100), Marker(0, 5200, SET_BACK), packet(5300)]
        self.assertEqual([{s: c.up for s, c in r.apps[APP].items()} for r in derive(events, 300)], [{5: 1}, {5: 1}])
        self.assertEqual(len(derive(events[:1] + events[2:], 300)), 1)

    def test_no_window_crosses_a_marker(self):
        # 20 a second for 40 seconds: stated; with the clock set back at the 20th second as the engine saw it, two runs of 20
        # seconds, neither as long as a window.
        steady = [packet(1_000_000 + ms) for ms in range(0, 40_000, 50)]
        cut = steady[:400] + [Marker(0, 1_019_999, SET_BACK)] + steady[400:]
        said = [len(rules.statements(run, rules.R1())) for run in derive(steady, 300)], [len(rules.statements(run, rules.R1())) for run in derive(cut, 300)]
        self.assertEqual(said, ([1], [0, 0]))

    def test_a_clock_set_forward_goes_on(self):
        run, = derive([packet(1000), packet(10**12)], 300)
        self.assertEqual((run.first, run.last, len(run.apps[APP])), (1, 10**9, 2))

    def test_markers_end_a_run_and_make_none_empty(self):
        for kind in (FRESH_ENGINE, SET_BACK):
            events = [Marker(0, 0, kind), packet(1000), Marker(0, 1000, kind), Marker(0, 1000, kind), packet(1001)]
            self.assertEqual([r.apps[APP][1].up for r in derive(events, 300)], [1, 1])

    def test_nothing(self):
        self.assertEqual(derive([], 300), [])
        with self.assertRaises(ValueError):
            derive([], 300, "bytes")


class Clock(unittest.TestCase):
    def test_a_moved_clock_is_told(self):
        def moved(*events):
            return counters.clock_moved(Trace(1000, 0, list(events)))

        self.assertFalse(moved(Packet(0, 1000, 1, 1, False, 1, 1), Packet(2_000_000, 3500, 1, 1, False, 1, 1)))
        self.assertTrue(moved(Packet(2_000_000, 3501, 1, 1, False, 1, 1)))
        self.assertTrue(moved(Packet(2_000_000, 2499, 1, 1, False, 1, 1)))
        self.assertTrue(moved(Marker(0, 1000, FRESH_ENGINE)))


if __name__ == "__main__":
    unittest.main()
