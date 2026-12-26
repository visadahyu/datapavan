# SPDX-License-Identifier: Apache-2.0
"""R2 (rule2.py) at each edge of each constant, on made-up traces with jitter, loss, packets out of order, silences and two flows, and that it
reads nothing of a trace but what it says it does."""
import random
import unittest
from dataclasses import replace

import rule2
import rules
import synthetic
from rule2 import R2
from tracefile import SET_BACK, TCP, Marker, Packet

APP, OTHER = 10001, 10002
WALL = 1_000_000_000_000


def packets(moments_ms, size=100, flow=1, uid=APP, **more):
    """One packet sent at each of `moments_ms` since the trace's start."""
    return [Packet(us, WALL + us // 1000, flow, uid, False, size, size + 28, **more) for us in (round(ms * 1000) for ms in moments_ms)]


def every(step_ms, seconds, begin=0.0):
    return [begin + i * step_ms for i in range(int((seconds * 1000 - begin) / step_ms + 0.999))]


def merged(*streams):
    return sorted((p for s in streams for p in s), key=lambda p: p.us)


def told(events, **constants):
    """R2's statements as (UID, first, stated, end) in seconds since the trace's start."""
    first = WALL // 1000
    return [(s.uid, s.first - first, s.stated - first, s.end - first) for s in R2(**constants).said(events)]


def sent(gaps_us, small=None):
    """A window's packets with these gaps between them, all small unless `small` says which are."""
    moments = [0]
    for gap in gaps_us:
        moments.append(moments[-1] + gap)
    return list(zip(moments, small or [True] * len(moments)))


class Step(unittest.TestCase):
    def test_the_middle_gap(self):
        step = lambda *gaps: rule2.step([us for us, _ in sent(gaps)])
        self.assertEqual([step(20), step(30, 10), step(30, 10, 20), step(40, 30, 10, 20)], [20, 10, 20, 20])

    def test_what_does_not_move_it(self):
        # A pause of a minute, five packets at once after it, a control packet in every fourth frame.
        self.assertEqual(rule2.step([us for us, _ in sent([20] * 7 + [60_000, 0, 0, 0, 0])]), 20)
        self.assertEqual(rule2.step([us for us, _ in sent([20, 20, 20, 7, 13] * 9)]), 20)

    def test_none(self):
        for moments in ([], [7], [7, 7, 7]):
            self.assertEqual(rule2.step(moments), 0)


class Hops(unittest.TestCase):
    def covered(self, moments, step=100, near=200):
        return rule2.in_rhythm(moments, step, near)

    def test_how_near(self):
        # A fifth of a step early or late, and one microsecond more.
        for gap, covered in ((79, 0), (80, 80), (100, 100), (120, 120), (121, 0)):
            self.assertEqual(self.covered([0, gap]), covered, gap)
        self.assertEqual((self.covered([0, 104], 100, 49), self.covered([0, 105], 100, 49), self.covered([0, 105], 100, 50)), (104, 0, 105))

    def test_the_nearest_is_taken_and_of_two_the_earlier(self):
        # From 0 to 110 or 95: after 95 comes 195, after 110 nothing.
        self.assertEqual(self.covered([0, 95, 110, 195]), 195)
        self.assertEqual(self.covered([0, 85, 101, 201]), 201)
        # 90 and 110 are as near: from 90 the next, at 171, is near, from 110 it is not.
        self.assertEqual(self.covered([0, 90, 110, 171]), 171)

    def test_a_packet_between_two_steps_is_passed_over(self):
        self.assertEqual(self.covered([0, 100, 137, 200, 300]), 300)
        # One in every other hop still is; of two hops in a row the second is lost, and what comes after counts again.
        self.assertEqual(self.covered([0, 50, 100, 200, 250, 300, 400]), 400)
        self.assertEqual(self.covered([0, 50, 100, 150, 200, 300]), 200)
        self.assertEqual(self.covered([0, 50, 100, 150, 200, 250, 300, 400]), 200)
        # A break between two such hops forgives nothing.
        self.assertEqual(self.covered([0, 50, 100, 250, 300, 350, 450]), 200)

    def test_twice_as_fast_is_no_rhythm(self):
        self.assertEqual(self.covered(list(range(0, 3001, 50))), 100)
        self.assertEqual(self.covered(list(range(0, 3001, 25))), 100)

    def test_packets_of_one_moment(self):
        self.assertEqual(self.covered([0, 0, 100, 100, 200, 200, 200, 300]), 300)

    def test_begins_anew_where_none_is_near(self):
        # 100 to 350 is no step: what lies between is out of rhythm, and 350 begins a phase of its own.
        self.assertEqual(self.covered([0, 100, 350, 450, 550]), 300)
        # The stray packet at the start is left for the next one.
        self.assertEqual(self.covered([0, 50, 150, 250]), 200)

    def test_no_time_is_counted_twice(self):
        r = random.Random(1)
        for _ in range(200):
            moments = sorted(r.randrange(3000) for _ in range(r.randrange(60)))
            step, near = r.randrange(1, 300), r.randrange(1, 500)
            covered = self.covered(moments, step, near)
            self.assertLessEqual(covered, moments[-1] - moments[0] if moments else 0)
            self.assertEqual(covered, plainly(moments, step, near))

    def test_a_clock_that_drifts_and_a_sender_that_counts_from_its_last(self):
        # A twentieth of a step longer each: after ten the first lattice is half a step off, and each hop is still near.
        moments = [105 * i for i in range(100)]
        self.assertEqual(self.covered(moments, 100, 50), moments[-1])


def plainly(moments, step, near):
    """in_rhythm, as the words say it: every packet looked at from every other."""
    moments = sorted(set(moments))
    hops, at = [], 0
    while at < len(moments):
        due = moments[at] + step
        by = sorted((abs(moments[j] - due), j) for j in range(at + 1, len(moments)) if abs(moments[j] - due) * 1000 <= near * step)
        if by:
            hops.append((at, by[0][1]))
            at = by[0][1]
        else:
            at += 1
    over = [b - a > 1 for a, b in hops]
    return sum(moments[b] - moments[a] for (a, b), this, before in zip(hops, over, [False, *over]) if not (this and before))


class Window(unittest.TestCase):
    """Each constant at its edge, in one window of 2 s."""

    def rule(self, **more):
        return R2(**{"window_s": 2, "off_pm": 100, **more})

    def test_the_least_rate(self):
        for step_us, rate, holds in ((100_000, 10, True), (100_001, 10, False), (125_000, 8, True), (125_000, 9, False), (1_000_000, 1, True)):
            rule = self.rule(min_per_s=rate, off_pm=500)
            self.assertEqual(rule.holds(sent([step_us] * (2_000_000 // step_us - 1))), holds, (step_us, rate))

    def test_the_small_share(self):
        window = lambda large: sent([20_000] * 99, [i >= large for i in range(100)])
        self.assertTrue(self.rule(small_share_pm=900).holds(window(10)))
        self.assertFalse(self.rule(small_share_pm=900).holds(window(11)))
        self.assertTrue(self.rule(small_share_pm=1000).holds(window(0)))
        self.assertFalse(self.rule(small_share_pm=1000).holds(window(1)))

    def test_how_much_may_be_out_of_rhythm(self):
        # 90 hops of 20 ms are 1.8 s of 2: a tenth is out. One fewer is more than that, though what is sent has no fault.
        self.assertTrue(self.rule(off_pm=100).holds(sent([20_000] * 90)))
        self.assertFalse(self.rule(off_pm=100).holds(sent([20_000] * 89)))
        self.assertFalse(self.rule(off_pm=99).holds(sent([20_000] * 90)))
        self.assertTrue(self.rule(off_pm=0).holds(sent([20_000] * 100)))
        # The same time lost within: a hole of 200 ms.
        self.assertTrue(self.rule(off_pm=100).holds(sent([20_000] * 40 + [200_000] + [20_000] * 50)))
        self.assertFalse(self.rule(off_pm=100).holds(sent([20_000] * 40 + [220_000] + [20_000] * 49)))

    def test_how_near(self):
        # Steps of 20 ms with one in five a quarter late, and the next as much early.
        window = sent([20_000, 20_000, 20_000, 25_000, 15_000] * 20)
        self.assertTrue(self.rule(near_pm=250).holds(window))
        self.assertFalse(self.rule(near_pm=249).holds(window))

    def test_nothing_sent(self):
        for window in ([], sent([]), sent([0, 0, 0])):
            self.assertFalse(self.rule(off_pm=999).holds(window))

    def test_constants_out_of_range(self):
        R2(near_pm=1, off_pm=0), R2(near_pm=499, off_pm=999)
        for bad in (dict(window_s=1), dict(window_s=61), dict(small_share_pm=500), dict(small_share_pm=1001), dict(small_max=-1), dict(min_per_s=0), dict(hold_s=-1),
                    dict(near_pm=0), dict(near_pm=500), dict(off_pm=-1), dict(off_pm=1000), dict(counting="some")):
            with self.assertRaises(ValueError, msg=bad):
                R2(**bad)

    def test_each_constant_has_a_source(self):
        self.assertEqual({k: v["source"] for k, v in rules.as_json(R2()).items()}, R2.SOURCE)
        self.assertEqual(rules.from_json(R2, rules.as_json(R2(near_pm=300))), R2(near_pm=300))


class Traces(unittest.TestCase):
    """Whole traces, with the constants that let the tools run."""

    def test_an_even_stream_is_one_statement(self):
        self.assertEqual(told(packets(every(20, 70))), [(APP, 0, 30, 70)])

    def test_the_windows_are_r1s(self):
        # On an even stream that starts and stops, both rules read at the same moments, over the same seconds.
        for begin in (0, 400, 3100):
            events = merged(packets(every(20, 75, begin)), packets([0, 90_000], uid=OTHER))
            r1 = [(s.uid, s.first, s.stated, s.end) for s in rules.R1(spread_pm=100).said(events)]
            r2 = [(s.uid, s.first, s.stated, s.end) for s in R2(off_pm=20).said(events)]
            self.assertEqual([len(r1), len(r2)], [1, 1])
            self.assertLessEqual(max(abs(a - b) for a, b in zip(r1[0], r2[0])), 1, begin)

    def test_jitter(self):
        # Each packet late by up to 2 ms on its own, so a gap is off by up to 2: a tenth of a step of 20 ms, and one gap in four by over 1.
        r = random.Random(2)
        events = packets([ms + r.uniform(0, 2) for ms in every(20, 60)])
        self.assertEqual(told(events, near_pm=150, off_pm=20), [(APP, 0, 30, 60)])
        self.assertEqual(told(events, near_pm=50, off_pm=200), [])
        # The same lateness is half a step of 8 ms: what R1 does not feel, R2 does.
        fast = packets(sorted(ms + r.uniform(0, 4) for ms in every(8, 60)))
        self.assertEqual(told(fast), [])
        self.assertEqual(len(rules.R1(spread_pm=50).said(fast)), 1)

    def test_loss(self):
        # A packet missing alone leaves a hole of two steps: 1 in 100 lost is 2 in 100 of the time, 1 in 10 is a fifth.
        lost = lambda share: packets([ms for i, ms in enumerate(every(20, 60)) if i % share != share - 1])
        self.assertEqual(told(lost(100), off_pm=30), [(APP, 0, 30, 60)])
        self.assertEqual(told(lost(100), off_pm=10), [])
        self.assertEqual(told(lost(10), off_pm=100), [])
        self.assertEqual(told(lost(10), off_pm=300), [(APP, 0, 30, 60)])

    def test_out_of_order(self):
        # The engine writes records in the order it counted them; two whose moments are the other way round are the same packets.
        events = packets(every(20, 60))
        for i in range(0, len(events) - 1, 7):
            events[i], events[i + 1] = events[i + 1], events[i]
        self.assertEqual(R2().said(events), R2().said(sorted(events, key=lambda p: p.us)))
        self.assertEqual(told(events, off_pm=10), [(APP, 0, 30, 60)])

    def test_silence_suppression(self):
        # Talk for 40 s, a lone frame each 400 ms for 20 s, talk for 40 s: two statements, and none of the silence.
        talk = lambda a, b: every(20, b, a * 1000)
        events = packets(talk(0, 40) + every(400, 60, 40_000) + talk(60, 100))
        self.assertEqual(told(events, off_pm=10), [(APP, 0, 30, 40), (APP, 60, 90, 100)])
        # Talk cut by a pause of 1.5 s each 10 s is 15 in 100 out of rhythm.
        cut = packets([ms for ms in every(20, 60) if ms % 10_000 < 8_500])
        self.assertEqual(told(cut, off_pm=100), [])
        self.assertEqual(told(cut, off_pm=200), [(APP, 0, 30, 59)])  # the last pause is no second of the trace

    def test_a_stream_that_stops_two_seconds_in_twenty(self):
        # At least 2 s of any 30 are out: 67 in 1,000. That is arithmetic, and no jitter moves it.
        events = packets([ms for ms in every(50, 120) if ms % 20_000 < 18_000])
        self.assertEqual(told(events, off_pm=50), [])
        self.assertNotEqual(told(events, off_pm=70), [])

    def test_the_rate_that_changes(self):
        # 20 and 45 a second by turns, 3 s each: each rate is even, and no step is kept for more than about half of the time.
        moments = [ms for k in range(20) for ms in every(50 if k % 2 else 1000 / 45, 3 * (k + 1), 3000 * k)]
        self.assertEqual(told(packets(moments), off_pm=300), [])

    def test_random_moments_are_no_rhythm(self):
        # Fifty in every second, at moments of no order: to counts per second there is nothing evener.
        r = random.Random(3)
        events = packets(sorted(1000 * s + r.uniform(0, 1000) for s in range(60) for _ in range(50)))
        self.assertEqual(len(rules.R1(spread_pm=50).said(events)), 1)
        self.assertEqual(told(events, near_pm=400, off_pm=300), [])

    def test_two_flows_of_one_app_at_once(self):
        voice, upload = packets(every(20, 60)), packets(every(7, 60, 3), size=1200, flow=2)
        self.assertEqual(told(merged(voice, upload)), [(APP, 0, 30, 60)])
        self.assertEqual(rules.R1().said(merged(voice, upload)), [])  # R1 adds the two up, and most are large
        # Two streams of one flow add up: most of what it sends is large.
        self.assertEqual(told(merged(voice, packets(every(7, 60, 3), size=1200))), [])

    def test_a_flow_that_takes_over_from_another(self):
        # The two overlap by a window: one statement for the app, whichever flow holds. By less, the app is not stated between them.
        two = lambda until: merged(packets(every(20, until)), packets(every(20, 80, 40_000), flow=2))
        self.assertEqual(told(two(70)), [(APP, 0, 30, 80)])
        self.assertEqual([s[2] for s in told(two(50))], [30, 68])

    def test_the_control_packets_of_a_call(self):
        # One a second between the frames, wherever it falls: no time of the frames' rhythm is lost.
        for at in (3, 137, 142, 159):
            events = merged(packets(every(60, 60)), packets(every(1000, 60, at)))
            self.assertEqual(told(events, off_pm=20), [(APP, 0, 30, 60)], at)

    def test_two_packets_each_step_are_not_told(self):
        # A limit: every hop passes over a twin. R1 states such a sender.
        events = merged(packets(every(40, 60)), packets(every(40, 60, 0.2)))
        self.assertEqual((told(events), len(rules.R1().said(events))), ([], 1))

    def test_the_hold(self):
        # A hole of 5 s at 40 s: with 0.1 of the window allowed, windows that take in more than 3 s of it fail.
        events = packets([ms for ms in every(20, 120) if not 40_000 <= ms < 45_000])
        self.assertEqual(len(told(events)), 2)
        gap = told(events)[1][2] - told(events)[0][3]
        self.assertEqual(len(told(events, hold_s=gap - 2)), 2)
        self.assertEqual(len(told(events, hold_s=gap - 1)), 1)

    def test_the_step_of_the_window_that_raised_it(self):
        self.assertEqual([s.step_us for s in R2().said(packets(every(25, 60)))], [25_000])
        # Of two flows the shorter, whichever sent first.
        for one, other in ((50, 20), (20, 50)):
            two = merged(packets(every(one, 60)), packets(every(other, 60), flow=2))
            self.assertEqual([s.step_us for s in R2().said(two)], [20_000])

    def test_the_largest_small_packet(self):
        self.assertEqual([told(packets(every(20, 60), size=size)) for size in (300, 301)], [[(APP, 0, 30, 60)], []])

    def test_bare_acknowledgements(self):
        # They count only by the other reading of a packet.
        bare = packets(every(20, 60), size=0, protocol=TCP)
        self.assertEqual((told(bare), told(bare, counting="all")), ([], [(APP, 0, 30, 60)]))

    def test_a_clock_set_back(self):
        # The engine's marker ends the run: no window crosses it, though the moments go on evenly.
        before, after = packets(every(20, 25)), packets(every(20, 50, 25_000))
        self.assertEqual(told(before + after), [(APP, 0, 30, 50)])
        self.assertEqual(told([*before, Marker(25_000_000, WALL + 25_000, SET_BACK), *after]), [])
        # One of 0.5 s that it does not mark puts later packets in an earlier second again: they are read by their moment.
        back = before + [replace(p, wall=p.wall - 500) for p in after]
        self.assertEqual(len(told(back)), 1)
        over = packets([24_900, 25_100, 25_300])
        over[2] = replace(over[2], wall=WALL + 24_800)
        run, = rule2.derive(over, 300)
        self.assertEqual([us for us, _ in run.sent(APP, 1, WALL // 1000 + 24, 2)], [24_900_000, 25_100_000, 25_300_000])


class Reads(unittest.TestCase):
    """What R2 reads of a trace: moments, seconds of the wall clock, flow, app, direction, and whether a payload is there and is small."""

    @classmethod
    def setUpClass(cls):
        cls.traces = [synthetic.make(name, 3, 70)[0].events for name in ("voice-20", "voice-60-dtx", "stream-paused", "acks-quic", "game-snapshot", "voice-tls")]
        cls.rule = R2(small_share_pm=850)

    def test_nothing_else(self):
        said = [self.rule.said(events) for events in self.traces]
        self.assertGreater(sum(map(len, said)), 3)
        r = random.Random(5)
        for change in (
            lambda p: replace(p, wire=p.wire + r.randrange(500), protocol=r.choice((6, 17)), held=r.random() < 0.5),
            lambda p: replace(p, flow=p.flow * 977 + 5),
            lambda p: replace(p, payload=p.payload if not p.payload else r.randint(1, 300) if p.payload <= 300 else r.randint(301, 1400)),
            lambda p: replace(p, payload=r.randrange(1400)) if p.down else p,
        ):
            self.assertEqual([self.rule.said([change(p) for p in events]) for events in self.traces], said)

    def test_not_what_is_received_nor_another_app(self):
        for events in self.traces:
            said = self.rule.said(events)
            # The first and last seconds are those of the run whoever made them: they stay.
            ends = (events[0], events[-1])
            self.assertEqual(self.rule.said([p for p in events if not p.down or p in ends]), said)
            other = [replace(p, uid=OTHER, wall=synthetic.WALL + p.us // 1000) for p in packets(every(20, 69))]
            self.assertEqual([s for s in self.rule.said(merged(events, other)) if s.uid == APP], said)

    def test_no_app(self):
        self.assertEqual(R2().said([replace(p, uid=None) for p in packets(every(20, 60))]), [])

    def test_the_same_at_any_time_of_any_day(self):
        events = self.traces[0]
        moved = [replace(p, us=p.us + 123_456, wall=p.wall + 86_400_000) for p in events]
        self.assertEqual([(s.end - s.first, s.step_us) for s in self.rule.said(moved)], [(s.end - s.first, s.step_us) for s in self.rule.said(events)])


if __name__ == "__main__":
    unittest.main()
