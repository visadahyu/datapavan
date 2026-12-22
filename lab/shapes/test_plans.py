# SPDX-License-Identifier: Apache-2.0
"""The plans (plans.py): their text, and that each class's plan is what classes.py says of the class."""
import itertools
import unittest

import classes
import plans
from plans import APP, AUDIO, PEER, STEADY, Plan, PlanError, Send, parse


class Text(unittest.TestCase):
    def test_round_trip(self):
        for name in classes.CLASSES:
            for over in (None,) if name.startswith("acks-") else (None, "t", "s"):
                plan = plans.make(name, 3, 40, transport=over)
                self.assertEqual(parse(plan.text()), plan)

    def test_the_lines(self):
        plan = Plan("s-1", "acks-quic", 2, [Send(0, PEER, "u", 1200), Send(1999999, APP, "s", 65000, 3)], [("u", 2, 35)], {"over": "tls"}, {"pool": "trial", "seed": "4"})
        self.assertEqual(plan.text(), "shapes-plan\t1\nsession\ts-1\nclass\tacks-quic\ndetail\tover\ttls\nmade\tpool\ttrial\nmade\tseed\t4\nseconds\t2\nreply\tu\t2\t35\n"
                                      "p\t0\tp\tu\t1200\t0\np\t1999999\ta\ts\t65000\t3\nend\t2\n")
        self.assertEqual(parse(plan.text()), plan)

    def test_refused(self):
        good = Plan("s-1", "mqtt", 2, [Send(5, APP, "u", 10), Send(6, PEER, "t", 11)], [("u", 2, 35)], {}, {"pool": "training"}).text()
        parse(good)
        for old, new in (("shapes-plan\t1", "shapes-plan\t2"), ("end\t2\n", ""), ("end\t2", "end\t1"), ("end\t2\n", "end\t2"), ("end\t2\n", "end\t2\nseconds\t3\n"),
                         ("s-1", "s/1"), ("mqtt", "mqqt"), ("seconds\t2", "seconds\t0"), ("p\t6", "p\t4"), ("p\t6", "p\t2000000"), ("\ta\t", "\tb\t"),
                         ("\tu\t10", "\tx\t10"), ("\t10\t0", "\t0\t0"), ("\t10\t0", "\t65001\t0"), ("\t10\t0", "\t10\t4"), ("\t10\t0", "\t10"),
                         ("reply\tu", "reply\tt"), ("reply\tu\t2", "reply\tu\t0"), ("\t35", "\t1201"), ("seconds", "minutes"), ("session\ts-1\n", ""),
                         ("made\tpool\ttraining\n", ""), ("pool\ttraining", "pool\tboth")):
            self.assertIn(old, good)
            with self.assertRaises(PlanError, msg=f"{old!r} {new!r}"):
                parse(good.replace(old, new, 1))


class Classes(unittest.TestCase):
    def test_every_class_has_a_plan_and_no_other(self):
        self.assertEqual(list(plans.MAKERS), list(classes.CLASSES))

    def test_the_same_seed_is_the_same_session_and_another_pools_is_not(self):
        for name in classes.CLASSES:
            self.assertEqual(plans.make(name, 4, 30).sha256(), plans.make(name, 4, 30).sha256())
        for name in ("sensor-8", "typing", "remote-input", "telemetry", "voice-message"):
            sends = [plans.make(name, seed, 60, pool=pool).sends for seed, pool in ((4, "training"), (5, "training"), (4, "heldout"), (4, "trial"))]
            for a, b in itertools.combinations(sends, 2):
                self.assertNotEqual(a, b, name)

    def test_the_labels_are_the_classes(self):
        for name, (steady, audio) in classes.CLASSES.items():
            for seed in range(1, 4):
                sends = plans.make(name, seed, 60).sends
                own = [s for s in sends if s.side == APP]
                self.assertTrue(all(s.tags == 0 for s in sends if s.side == PEER), name)
                self.assertEqual((any(s.tags & STEADY for s in own), any(s.tags & AUDIO for s in own)), (steady, audio), name)

    def test_steady_is_as_classes_says(self):
        # At a fixed interval, at least MIN_PER_S a second, at least SMALL_PM in a thousand small.
        for name, (steady, _) in classes.CLASSES.items():
            for seed in range(1, 4) if steady else ():
                own = [s for s in plans.make(name, seed, 60).sends if s.tags & STEADY]
                self.assertGreaterEqual(sum(s.size <= 300 for s in own) * 1000, len(own) * classes.SMALL_PM, name)
                gaps = sorted(b.us - a.us for a, b in zip(own, own[1:]))
                usual = gaps[len(gaps) // 2]
                self.assertLessEqual(usual, 1_000_000 / classes.MIN_PER_S, name)
                if not name.endswith("-dtx"):
                    self.assertLessEqual(gaps[-1] - gaps[0], 1, name)

    def test_the_classes_near_the_border_miss_by_one_word(self):
        # Each is quick, small and even but for the one word classes.py gives; and each word has a class.
        self.assertEqual({word for word, _ in classes.BORDER.values()}, {"rate", "spread", "length", "small"})
        for name, (word, _) in classes.BORDER.items():
            self.assertFalse(classes.CLASSES[name][0], name)
            for seed in (1, 2, 3):
                own = [s for s in plans.make(name, seed, 300).sends if s.side == APP]
                times = [s.us / 1e6 for s in own]
                small = sum(s.size <= 300 for s in own) * 1000 >= len(own) * classes.SMALL_PM
                quick = len(own) >= 300 * classes.MIN_PER_S
                # The longest stretch with no gap of a quarter second.
                begin = longest = 0
                for i in range(1, len(times)):
                    begin = i if times[i] - times[i - 1] > 0.25 else begin
                    longest = max(longest, times[i] - times[begin])
                counts = [0] * 300
                for t in times:
                    counts[int(t)] += 1
                even = max(counts[1:299]) - min(counts[1:299]) <= 2
                self.assertEqual(small, word != "small", name)
                self.assertEqual(quick, word != "rate", name)
                if word == "length":
                    self.assertLess(longest, 30, name)
                if word == "spread":
                    self.assertFalse(even, name)
                if word == "small":
                    self.assertTrue(even and longest > 290, name)

    def test_a_silences_lone_frames_are_not_steady(self):
        plan = plans.make("voice-20-dtx", 1, 120)
        own = [s for s in plan.sends if s.side == APP and s.tags & AUDIO]
        lone = [s for s in own if not s.tags & STEADY]
        self.assertTrue(lone)
        times = {s.us for s in own}
        for s in own:
            self.assertEqual(bool(s.tags & STEADY), s.us - 20_000 in times or s.us + 20_000 in times or s.us in (0, 119_980_000), s)

    def test_a_datagram_passes_any_tunnel(self):
        for name in classes.CLASSES:
            self.assertTrue(all(s.size <= plans.LARGEST for s in plans.make(name, 1, 60).sends if s.channel == "u"), name)

    def test_over_another_transport_only_the_channel_changes(self):
        plain, over = plans.make("game-sync-30", 1, 30), plans.make("game-sync-30", 1, 30, transport="s")
        self.assertEqual([(s.us, s.side, s.size, s.tags) for s in plain.sends], [(s.us, s.side, s.size, s.tags) for s in over.sends])
        self.assertEqual(({s.channel for s in over.sends}, over.detail["over"]), ({"s"}, "tls"))
        for name, transport in (("acks-tcp", "s"), ("acks-quic", "t"), ("game-sync-30", "u")):
            with self.assertRaises(PlanError):
                plans.make(name, 1, 30, transport=transport)


if __name__ == "__main__":
    unittest.main()
