# SPDX-License-Identifier: Apache-2.0
"""The external check (external.py) on files made up here in the layout its docstring says. The dataset itself was not opened to write
either: a file of its own may still answer one of the questions otherwise, and is then refused."""
import contextlib
import copy
import io
import json
import os
import tempfile
import unittest

import external
import intervals
import rules
import scoring
from external import LayoutError, capture
from rules import R0, R1
from tracefile import TCP, UDP

T = 1_630_000_000  # 2021-08-26
APP = "com.example.talk"
NAME = f"1630000000_{APP}_x.json"


def flow(packets, label=APP, activity="Audiocall", up=0, how="exact", **about):
    """A flow of (seconds since T, sent, payload) packets; `up` is the value its lists give for sent."""
    return {
        "packet_data": {
            "timestamp": [T + t for t, _, _ in packets], "src_port": [1] * len(packets), "packet_dir": [up if sent else 1 - up for _, sent, _ in packets],
            "IP_packet_bytes": [n + 28 for _, _, n in packets], "L4_payload_bytes": [n for _, _, n in packets], "L4_raw_payload": [[1, 2]] * len(packets),
        },
        "flow_features": {},
        "flow_metadata": {"BF_label": label, "BF_activity": activity, "BF_labeling_type": how, "BF_num_packets": len(packets),
                          "UF_num_packets": sum(1 for _, sent, _ in packets if sent), **about},
    }


def steady(first, last, rate=50, size=100, sent=True):
    return [(first + i / rate, sent, size) for i in range(int((last - first) * rate))]


def key(number, protocol="17"):
    return f"10.0.0.1,{number},198.51.100.7,443,{protocol}"


def text(*flows, protocol="17"):
    return json.dumps({key(i, protocol): f for i, f in enumerate(flows)})


class Reading(unittest.TestCase):
    def test_a_capture(self):
        call = [(0.25, True, 100), (0.5, False, 200), (3.75, True, 0)]
        c = capture(NAME, text(flow(call), flow([(-2.5, True, 9), (9.5, False, 9)], "com.example.other", "Unknown"), flow([(0.3, True, 5)], how="most-common")))
        self.assertEqual((c.app, c.activity, c.void, c.guessed), (APP, "audiocall", None, 1))
        self.assertEqual(c.span, range(T - 2, T + 9))  # the capture's, of any app
        spread = capture(NAME, text(flow([(3, True, 1), (0, True, 1), (7, True, 1), (5, True, 1)])))
        self.assertEqual(spread.span, range(T, T + 7))
        self.assertEqual([(p.us - T * 1_000_000, p.wall - T * 1000, p.flow, p.uid, p.down, p.payload, p.wire, p.protocol) for p in c.packets],
                         [(250_000, 250, 1, 1, False, 100, 128, UDP), (300_000, 300, 2, 1, False, 5, 33, UDP), (500_000, 500, 1, 1, True, 200, 228, UDP), (3_750_000, 3750, 1, 1, False, 0, 28, UDP)])

    def test_the_direction_is_read_and_not_assumed(self):
        packets = [(0, True, 5), (1, True, 6), (2, False, 7)]
        for up in (0, 1):
            c = capture(NAME, text(flow(packets, up=up)))
            self.assertEqual([p.down for p in c.packets], [False, False, True])
        # A flow with as many each way does not say; another of the capture does.
        c = capture(NAME, text(flow(packets[1:], up=1), flow(packets, up=1)))
        self.assertEqual([(p.flow, p.down) for p in c.packets], [(2, False), (1, False), (2, False), (1, True), (2, True)])
        self.assertIn("which direction", capture(NAME, text(flow(packets[1:]))).void)
        with self.assertRaises(LayoutError):
            capture(NAME, text(flow(packets, up=1), flow(packets, up=0)))

    def test_flows_cut_short_void_a_capture(self):
        c = capture(NAME, text(flow([(0, True, 5), (1, True, 6)], BF_num_packets=9), flow([(0, True, 5)])))
        self.assertEqual(c.void, "1 of the app's 2 flows have fewer packets listed than counted")
        # Another app's does not.
        self.assertIsNone(capture(NAME, text(flow([(0, True, 5)]), flow([(0, True, 5)], "com.example.other", BF_num_packets=9))).void)

    def test_the_activity(self):
        one = [(0, True, 5)]
        self.assertEqual(capture(NAME, text(flow(one, activity="Video-Call"), flow(one, activity="Unknown"))).activity, "videocall")
        self.assertEqual(capture(NAME, text(flow(one), flow(one, activity="Chat"))).void, "2 activities in one capture")
        self.assertEqual(capture(NAME, text(flow(one, activity="Unknown"))).void, "0 activities in one capture")
        self.assertEqual(capture(NAME, text(flow(one, "com.example.other"))).void, "0 activities in one capture")

    def test_names_whatever_their_case(self):
        lower = json.loads(text(flow([(0, True, 5)])))
        lower = {k: {part.lower(): {n.lower(): v for n, v in fields.items()} for part, fields in f.items()} for k, f in lower.items()}
        self.assertEqual(len(capture(NAME, json.dumps(lower)).packets), 1)
        self.assertEqual(len(capture(f"1_{APP.upper()}_x.json", text(flow([(0, True, 5)]))).packets), 1)

    def test_protocols(self):
        for protocol, wanted in (("6", [TCP]), ("tcp", [TCP]), ("17", [UDP]), ("UDP", [UDP]), ("1", []), ("OTHER", [])):
            self.assertEqual([p.protocol for p in capture(NAME, text(flow([(0, True, 5)]), protocol=protocol)).packets], wanted)

    def test_no_app_under_test(self):
        self.assertIsNone(capture("1630000000_None_x.json", "never read"))

    def test_other_layouts_are_questions(self):
        good = json.loads(text(flow([(0, True, 5), (1, False, 6)], BF_activity="Chat"), flow([(0, True, 5)], activity="Chat")))
        capture(NAME, json.dumps(good))
        packets, about = "packet_data", "flow_metadata"
        for part, field, value in (
            (packets, "timestamp", [T * 1000, T * 1000 + 1]), (packets, "timestamp", [0, 1]), (packets, "timestamp", [T]), (packets, "timestamp", ["a", "b"]),
            (packets, "timestamp", None), (packets, "packet_dir", [1, 2]), (packets, "packet_dir", [True, False]), (packets, "L4_payload_bytes", [1, 2, 3]),
            (packets, "IP_packet_bytes", 5), (about, "BF_activity", "Lecture"), (about, "BF_num_packets", 1),
        ):
            bad = copy.deepcopy(good)
            bad[key(0)][part][field] = value
            with self.assertRaises(LayoutError, msg=(field, value)):
                capture(NAME, json.dumps(bad))
        for part, field in ((packets, "timestamp"), (packets, "packet_dir"), (about, "BF_label"), (about, "BF_activity"), (about, "UF_num_packets"), (about, "BF_num_packets"), (about, "BF_labeling_type")):
            bad = copy.deepcopy(good)
            del bad[key(0)][part][field]
            with self.assertRaises(LayoutError, msg=field):
                capture(NAME, json.dumps(bad))
        twice = copy.deepcopy(good)
        twice[key(0)][about]["bf_label"] = "x"
        for blob in ("", "[]", "{}", "[1]", json.dumps({key(0): []}), json.dumps({"flow": good[key(0)]}), json.dumps(twice)):
            with self.assertRaises(LayoutError):
                capture(NAME, blob)
        with self.assertRaises(LayoutError):
            capture("capture.json", json.dumps(good))

    def test_no_address_in_a_question(self):
        bad = json.loads(text(flow([(0, True, 5)])))
        bad[key(0)]["packet_data"]["packet_dir"] = [7]
        with self.assertRaises(LayoutError) as told:
            capture(NAME, json.dumps(bad))
        self.assertNotIn("198.51", str(told.exception))


class Table(unittest.TestCase):
    RULE = R1(window_s=4, spread_pm=100)

    def test_two_statements_and_a_hold(self):
        # Stated at 14 and at 24, each shown 1 s past its last window and 2 more by the hold; the breaks of 5 s are longer than it.
        twice = capture(NAME, text(flow(steady(10, 15) + steady(20, 25)), flow([(0, True, 1), (40, True, 1)], "com.example.other")))
        once = capture(NAME, text(flow(steady(10, 15)), flow([(0, True, 1), (40, True, 1)], "com.example.other")))
        r = self.row(twice, once, rule=R1(window_s=4, spread_pm=100, hold_s=2))
        self.assertEqual((r["statements"], r["first_median_s"], r["shown_share"]), ("3", "14", f"{3 * 4 / 80:.3f}"))
        _, _, low, high = intervals.negative_binomial([2, 1], [40 / 3600] * 2)
        self.assertEqual((r["nb_low"], r["nb_high"]), (f"{low:.3f}", f"{high:.3f}"))

    def row(self, *captures, rule=None):
        row = external.Row()
        for c in captures:
            self.assertIsNone(c.void)
            external.add(row, c, rule or self.RULE, R0())
        return dict(zip(external.COLUMNS, external.cells(APP, captures[0].activity, row)))

    def test_a_row(self):
        # Of 39 s the app sends from 10 to 20: stated at 14, ended by the check at 21, so 7 s shown. It receives as much from 10 to
        # 15: one of the seven whole windows is two-way.
        ends = flow([(0, True, 1), (39.999, True, 1), (0.5, True, 1)], "com.example.other")
        one = capture(NAME, text(flow(steady(10, 20) + steady(10, 15, sent=False)), ends))
        none = capture(NAME, text(flow([(5, True, 80), (6, True, 80), (7, False, 80)], how="most-common"), ends))
        self.assertEqual((len(one.span), len(none.span)), (39, 39))
        r = self.row(one, none)
        self.assertEqual([r[k] for k in ("audio", "captures", "hours", "statements", "captures_stated", "first_median_s", "shown_share")], ["yes", "2", "0.02", "1", "1", "14", f"{7 / 78:.3f}"])
        low, high = intervals.poisson(1, 78 / 3600)
        self.assertEqual((r["per_hour"], r["poisson_low"], r["poisson_high"]), (f"{3600 / 78:.3f}", f"{low:.3f}", f"{high:.3f}"))
        self.assertEqual((r["stated_low"], r["stated_high"]), tuple(f"{x:.3f}" for x in intervals.wilson(1, 2)))
        self.assertEqual((r["r0_share"], r["label_guessed_share"]), (f"{1 / 14:.3f}", f"{3 / 753:.3f}"))

    def test_a_statement_before_the_captures_first_whole_second_is_none(self):
        r = self.row(capture(NAME, text(flow([(0.5, True, 1)], activity="Chat"))))
        self.assertEqual((r["audio"], r["hours"], r["per_hour"], r["first_median_s"], r["r0_share"]), ("no", "0.00", "-", "-", "-"))


class CommandLine(unittest.TestCase):
    REGISTERED = {"registered_ms": scoring.FIRST_MS, "r1": rules.as_json(R1()), "r0": rules.as_json(R0()), "limits": rules.as_json(scoring.Limits()), "fitted_on": [["s", ["0" * 64]]], "sizes": [["mqtt", {}, 1]]}

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = folder.name
        self.data = os.path.join(self.folder, "data", "Talk")
        os.makedirs(self.data)
        self.registration = os.path.join(self.folder, "registration.json")
        with open(self.registration, "w", encoding="utf-8") as f:
            json.dump(self.REGISTERED, f)

    def run_(self, *args):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            status = external.main(list(args))
        return status, out.getvalue(), err.getvalue()

    def keep(self, name, content):
        with open(os.path.join(self.data, name), "w", encoding="utf-8") as f:
            f.write(content)

    def test_a_table_and_nothing_else(self):
        self.keep(NAME, text(flow(steady(0, 60)), flow([(t, True, 0) for t in range(60)], activity="Unknown")))
        self.keep("2_None_x.json", "{")
        self.keep(f"3_{APP}_x.json", text(flow([(0, True, 5)], BF_num_packets=2)))
        self.keep("sets.pickle", "never opened")
        before = sorted(os.walk(self.folder))
        status, out, err = self.run_("--registration", self.registration, os.path.join(self.folder, "data"))
        self.assertEqual((status, err), (0, ""))
        lines = out.splitlines()
        self.assertEqual(sum(1 for line in lines if line.startswith(f"{APP}\taudiocall\tyes\t1\t")), 2)  # both readings of a packet
        self.assertIn("the registered reading: r1=", lines[1])
        self.assertIn('"counting": "all"', out)
        self.assertIn("# void: 1; with no app under test: 1", lines)
        self.assertIn(f"# void: {os.path.join('Talk', '3_' + APP + '_x.json')}: 1 of the app's 1 flows", lines[-1])
        self.assertEqual(sorted(os.walk(self.folder)), before)

    def test_refused(self):
        with self.assertRaises(SystemExit), contextlib.redirect_stderr(io.StringIO()):
            external.main([self.data])  # no registration
        self.keep(NAME, text(flow([(0, True, 5)])))
        for change, words in (({"registered_ms": None}, "no date"), ({"registered_ms": 0}, "no date"), ({"registered_ms": 4 * 10**12}, "no date"), ({"fitted_on": []}, "names no session")):
            with open(self.registration, "w", encoding="utf-8") as f:
                json.dump({**self.REGISTERED, **change}, f)
            self.assertIn(words, self.run_("--registration", self.registration, self.data)[2])

    def test_an_empty_folder_and_a_question(self):
        self.assertIn("unpacked first", self.run_("--registration", self.registration, self.data)[2])
        self.keep(NAME, "[]")
        status, out, err = self.run_("--registration", self.registration, self.data)
        self.assertEqual((status, out), (1, ""))
        self.assertIn("LayoutError", err)


if __name__ == "__main__":
    unittest.main()
