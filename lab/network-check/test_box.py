#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Unit tests of the network-check lab's box (box.py, packet.py) with a clock of their own and no network: the
published times and rates as the modes' files give them, and the cases the live tests are too short for."""

import glob
import json
import os
import ssl
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.dont_write_bytecode = True
sys.path.insert(0, HERE)
import box as boxes  # noqa: E402
import labmap  # noqa: E402
import packet as pk  # noqa: E402

CLIENT, SERVER, OTHER = "192.0.2.2", "198.51.100.10", "198.51.100.20"
CLIENT6, SERVER6 = "2001:db8:1::2", "2001:db8:2::10"


def hello(name):
    context = ssl.create_default_context()
    context.set_ecdh_curve("prime256v1")
    out = ssl.MemoryBIO()
    try:
        context.wrap_bio(ssl.MemoryBIO(), out, server_hostname=name).do_handshake()
    except ssl.SSLWantReadError:
        pass
    return out.read()


LISTED, ORDINARY = hello(labmap.LISTED), hello(labmap.ORDINARY)


class Bench:
    def __init__(self, mode, change=None):
        with open(os.path.join(HERE, "modes", mode + ".json")) as file:
            policy = json.load(file)
        if change:
            change(policy)
        self.time, self.log, self.sent = 1000.0, [], []
        self.box = boxes.Box(policy, self.log.append, self.sent.append, lambda: self.time)

    def open(self, cport, server=SERVER, sport=443, client=CLIENT):
        """The client's SYN, then the server's answer: whether the first passed."""
        passed = self.box.handle(pk.tcp_packet(client, cport, server, sport, 100, 0, pk.SYN))
        if passed is True:
            self.box.handle(pk.tcp_packet(server, sport, client, cport, 500, 101, pk.SYN | pk.ACK))
        return passed

    def say(self, cport, data, server=SERVER, sport=443, at=0, client=CLIENT):
        return self.box.handle(pk.tcp_packet(client, cport, server, sport, 101 + at, 501, pk.ACK | pk.PSH, data))

    def hear(self, cport, data, server=SERVER, sport=443, at=0, client=CLIENT):
        return self.box.handle(pk.tcp_packet(server, sport, client, cport, 501 + at, 101, pk.ACK, data))


class Packets(unittest.TestCase):
    def test_round_trip(self):
        for src, dst in ((CLIENT, SERVER), (CLIENT6, SERVER6)):
            p = pk.parse(pk.tcp_packet(src, 1, dst, 2, 3, 4, pk.ACK, b"data") + b"trailer")
            self.assertEqual((p.src, p.dst, p.sport, p.dport, p.seq, p.ack, p.flags, p.payload),
                             (src, dst, 1, 2, 3, 4, pk.ACK, b"data"))
            p = pk.parse(pk.udp_packet(src, 1, dst, 2, b"odd"))
            self.assertEqual((p.proto, p.payload), (pk.UDP, b"odd"))

    def test_what_is_not_read(self):
        fragment = bytearray(pk.udp_packet(CLIENT, 1, SERVER, 2, b"x"))
        fragment[6] = 0x20
        for raw in (b"", b"\x45", bytes(fragment), b"\x60" + bytes(50)):
            self.assertIsNone(pk.parse(raw))

    def test_client_hello(self):
        self.assertEqual(pk.client_hello(LISTED), labmap.LISTED)
        name = LISTED.index(labmap.LISTED.encode())
        end = name + len(labmap.LISTED)
        self.assertIs(pk.client_hello(LISTED[:-1]), pk.MORE)
        self.assertIs(pk.client_hello(LISTED[:name + 5], partial=True), pk.MORE)
        self.assertEqual(pk.client_hello(LISTED[:end], partial=True), labmap.LISTED)
        for size in range(len(LISTED)):
            self.assertNotEqual(pk.client_hello(LISTED[:size]), labmap.LISTED)
            self.assertEqual(pk.client_hello(LISTED[:size], partial=True) == labmap.LISTED, size >= end)
        self.assertIs(pk.client_hello(b"GET / HTTP/1.1\r\n"), pk.NO_NAME)
        self.assertIs(pk.client_hello(LISTED[name:]), pk.NO_NAME)

    def test_dns(self):
        question = pk.dns(pk.dns_query(7, "Listed.lab.test", pk.AAAA))
        self.assertEqual((question.id, question.name, question.type, question.response), (7, "listed.lab.test", 28, False))
        answer = pk.dns_answer(question, ["192.0.2.9", "2001:db8::9"], 5)
        self.assertEqual(pk.dns_addresses(answer), ["2001:db8::9"])
        self.assertTrue(pk.dns(answer).response)
        for bad in (b"", bytes(12), b"\0" * 5 + b"\1" + bytes(6) + b"\x3fabc"):
            self.assertIsNone(pk.dns(bad))


class Modes(unittest.TestCase):
    def test_every_file(self):
        files = sorted(glob.glob(os.path.join(HERE, "modes", "*.json")))
        self.assertTrue(files)
        for file in files:
            mode = os.path.basename(file)[:-5]
            with open(file) as text:
                policy = json.load(text)
            with self.subTest(mode):
                self.assertEqual(policy["mode"], mode)
                self.assertTrue(policy["about"] and policy["source"])
                Bench(mode)

    def test_unknown_words_are_refused(self):
        for spec in ({"name": "x", "when": {"nme": []}, "do": {"action": "silence"}},
                     {"name": "x", "when": {}, "do": {"action": "tarpit"}},
                     {"name": "x", "when": {}, "do": {"action": "reset"}},
                     {"name": "x", "when": {"dns": ["*"]}, "do": {"action": "silence"}}):
            with self.assertRaises(ValueError):
                boxes.Rule(spec)

    def test_residual_lasts_180_seconds_and_is_not_restarted(self):
        b = Bench("residual")
        b.open(1)
        self.assertIs(b.say(1, LISTED), True)
        self.assertIs(b.hear(1, b"answer"), True)
        self.assertIs(b.say(1, b"more", at=len(LISTED)), False)
        for later in (1, 90, 179.9):
            b.time = 1000 + later
            self.assertIs(b.open(int(10 + later)), False)
            self.assertIs(b.open(int(10 + later), sport=8443), True)
            self.assertIs(b.open(int(10 + later), server=OTHER), True)
            self.assertIs(b.open(int(10 + later), server=SERVER6, client=CLIENT6), True)
        b.time = 1180
        self.assertIs(b.open(300), True)

    def test_residual_of_one_connection_restarts(self):
        b = Bench("residual-refreshed")
        b.open(1)
        b.say(1, LISTED)
        self.assertIs(b.open(2), True)
        for _ in range(3):
            b.time += 119
            self.assertIs(b.open(1), False)
        b.time += 120
        self.assertIs(b.open(1), True)

    def test_rate(self):
        b = Bench("rate")
        b.open(1)
        b.say(1, LISTED)
        # A sender that never slows, for a minute: what passes is the burst and 140 kbit/s, headers included.
        passed = 0
        for step in range(6000):
            b.time += 0.01
            passed += 1040 * (b.hear(1, bytes(1000), at=1000 * step) is True)
        self.assertAlmostEqual(passed, 10000 + 60 * 140000 / 8, delta=2100)
        # The other direction has its own count, and another connection none.
        self.assertIs(b.say(1, bytes(1000), at=len(LISTED)), True)
        b.open(2)
        b.say(2, ORDINARY)
        self.assertTrue(all(b.hear(2, bytes(1000)) is True for _ in range(100)))

    def test_cut(self):
        b = Bench("cut")
        server = "203.0.113.10"
        b.open(1, server=server)
        passed = 0
        while b.hear(1, bytes(1000), server=server) is True:
            passed += 1000
        self.assertEqual(passed, 16000)
        self.assertIs(b.hear(1, b"x", server=server), False)
        self.assertIs(b.say(1, b"x", server=server), False)
        self.assertIs(b.open(2, server=server), True)

    def test_chance(self):
        b = Bench("chance")
        silenced = []
        for cport in range(1, 4001):
            b.open(cport)
            silenced.append(b.say(cport, LISTED) is False)
            b.open(cport, server=OTHER)
            self.assertIs(b.say(cport, ORDINARY, server=OTHER), True)
        self.assertAlmostEqual(sum(silenced) / 4000, 0.263, delta=0.021)      # three standard deviations
        self.assertEqual(silenced, [boxes.chance(1, "chance", n, 0.263) for n in range(4000)])
        other = [boxes.chance(2, "chance", n, 0.263) for n in range(4000)]
        self.assertNotEqual(silenced, other)
        # A connection that was spared stays spared, also when the ClientHello is sent again.
        spared = silenced.index(False) + 1
        self.assertIs(b.say(spared, LISTED), True)

    def test_segments(self):
        half = len(LISTED) // 2
        cases = {"name-reset": True, "name-reset-reassembled": False}
        for mode, last in cases.items():
            for first, second in ((0, 1), (1, 0)):          # in order, and the second segment first
                with self.subTest(mode, first=first):
                    b = Bench(mode)
                    b.open(1)
                    parts = [(LISTED[:half], 0), (LISTED[half:], half)]
                    self.assertIs(b.say(1, *parts[first][:1], at=parts[first][1]), True)
                    self.assertIs(b.say(1, *parts[second][:1], at=parts[second][1]), last)
                    self.assertEqual(len(b.sent), 0 if last else 2)

    def test_resets_are_ones_both_ends_take(self):
        b = Bench("name-reset")
        b.open(1)
        b.say(1, LISTED)
        to_client, to_server = map(pk.parse, b.sent)
        self.assertEqual((to_client.dst, to_client.seq, to_client.ack), (CLIENT, 501, 101 + len(LISTED)))
        self.assertEqual((to_server.dst, to_server.seq), (SERVER, 101))
        b = Bench("address-reset")
        self.assertIs(b.open(1, server="203.0.113.10"), False)
        self.assertEqual([(p.dst, p.seq, p.ack) for p in map(pk.parse, b.sent)], [(CLIENT, 0, 101)])

    def test_a_client_port_used_again_is_a_new_connection(self):
        b = Bench("name-silence")
        b.open(1)
        self.assertIs(b.say(1, LISTED), False)
        self.assertIs(b.open(1), False)                     # the same SYN again: the same connection
        again = pk.tcp_packet(CLIENT, 1, SERVER, 443, 9000, 0, pk.SYN)
        self.assertIs(b.box.handle(again), True)


if __name__ == "__main__":
    unittest.main()
