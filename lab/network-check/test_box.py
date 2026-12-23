#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Unit tests of the network-check lab's box (box.py, packet.py) with a clock of their own and no network: the
published times and rates as the modes' files give them, and the cases the live tests are too short for."""

import glob
import hashlib
import hmac
import json
import os
import ssl
import struct
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.dont_write_bytecode = True
sys.path.insert(0, HERE)
import box as boxes  # noqa: E402
import labmap  # noqa: E402
import packet as pk  # noqa: E402
import policy as policies  # noqa: E402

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


def name_in(data, partial=False):
    return pk.client_hello(data, partial).name


def initial(message, connection=bytes.fromhex("8394c8f03e515708"), offset=0):
    """A client's QUIC version 1 Initial that carries message, sealed as RFC 9001 says but for its tag."""
    secret = pk._expand(hmac.new(pk.QUIC_SALT, connection, hashlib.sha256).digest(), b"client in", 32)
    plain = b"\x06" + struct.pack("!HH", 0x4000 | offset, 0x4000 | len(message)) + message
    plain += bytes(max(0, 1140 - len(plain)))
    cipher, nonce = pk.Aes128(pk._expand(secret, b"quic key", 16)), int.from_bytes(pk._expand(secret, b"quic iv", 12), "big")
    sealed = b"".join(bytes(a ^ b for a, b in zip(plain[i:i + 16], cipher.block(
        (nonce ^ 2).to_bytes(12, "big") + (2 + i // 16).to_bytes(4, "big")))) for i in range(0, len(plain), 16)) + bytes(16)
    head = b"\0\0\0\1" + bytes([len(connection)]) + connection + b"\0\0" + struct.pack("!H", 0x4000 | len(sealed) + 4)
    number = (2).to_bytes(4, "big")
    mask = pk.Aes128(pk._expand(secret, b"quic hp", 16)).block(sealed[:16])
    return bytes([0xC3 ^ mask[0] & 15]) + head + bytes(a ^ b for a, b in zip(number, mask[1:])) + sealed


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
        self.assertEqual(name_in(LISTED), labmap.LISTED)
        name = LISTED.index(labmap.LISTED.encode())
        end = name + len(labmap.LISTED)
        self.assertIs(name_in(LISTED[:-1]), pk.MORE)
        self.assertIs(name_in(LISTED[:name + 5], partial=True), pk.MORE)
        self.assertEqual(name_in(LISTED[:end], partial=True), labmap.LISTED)
        for size in range(len(LISTED)):
            self.assertNotEqual(name_in(LISTED[:size]), labmap.LISTED)
            self.assertEqual(name_in(LISTED[:size], partial=True) == labmap.LISTED, size >= end)
        self.assertIs(name_in(b"GET / HTTP/1.1\r\n"), pk.NO_NAME)
        self.assertIs(name_in(LISTED[name:]), pk.NO_NAME)

    def test_records_and_other_messages(self):
        cut = LISTED.index(labmap.LISTED.encode()) + 4
        spread = b"".join(LISTED[:3] + len(part).to_bytes(2, "big") + part for part in (LISTED[5:cut], LISTED[cut:]))
        self.assertIs(name_in(spread), pk.NO_NAME)
        self.assertEqual(name_in(pk.joined_records(spread)), labmap.LISTED)
        self.assertIs(name_in(pk.joined_records(spread[:-1])), pk.MORE)
        self.assertEqual(pk.joined_records(LISTED), LISTED)
        self.assertEqual(pk.http_host(b"GET / HTTP/1.1\r\nA: b\r\nhost: Listed.lab.test:80\r\n\r\n"), labmap.LISTED)
        self.assertIs(pk.http_host(b"GET / HTTP/1.1\r\n\r\nHost: x"), pk.NO_NAME)
        for data, fits in ((b"GET /x HTTP", True), (b"PATCH /x", False), (LISTED, True), (LISTED[:-1], False),
                           (bytes.fromhex("000001000001000000000000"), False),
                           (pk.dns_query(1, "a.test", pk.A), True), (b"ECHO 0\n", False)):
            self.assertEqual(pk.known_protocol(data), fits, data)

    def test_quic(self):
        # AES-128: FIPS 197, appendix C.1. The keys of a client's Initial: RFC 9001, appendix A.1.
        self.assertEqual(pk.Aes128(bytes(range(16))).block(bytes.fromhex("00112233445566778899aabbccddeeff")).hex(),
                         "69c4e0d86a7b0430d8cdb78070b4c55a")
        secret = pk._expand(hmac.new(pk.QUIC_SALT, bytes.fromhex("8394c8f03e515708"), hashlib.sha256).digest(),
                            b"client in", 32)
        self.assertEqual([pk._expand(secret, label, size).hex() for label, size in (
            (b"quic key", 16), (b"quic iv", 12), (b"quic hp", 16))], [
            "1f369613dd76d5467730efcbe3b1a22d", "fa044b2f42a3fd3b46fb255c", "9f50449e04a0e810283a1e9933adedd2"])
        self.assertEqual(pk.quic_hello(initial(LISTED[5:])).name, labmap.LISTED)
        # What the first datagram holds is read, also when the hello goes on in the next; the rest alone is nothing.
        end = LISTED.index(labmap.LISTED.encode()) + len(labmap.LISTED)
        self.assertEqual(pk.quic_hello(initial(LISTED[5:end])).name, labmap.LISTED)
        self.assertIs(pk.quic_hello(initial(LISTED[5:end - 1])).name, pk.MORE)
        self.assertIs(pk.quic_hello(initial(LISTED[end - 1:], offset=end - 6)).name, pk.NO_NAME)
        for data in (b"", b"\xc0\0\0\0\1", bytes(1200), b"\xc0\0\0\0\2" + bytes(1200)):
            self.assertIsNone(pk.quic_hello(data))

    def test_pings_and_pieces(self):
        ping = pk.parse(bytes.fromhex("4500001c000040004001") + b"\0\0" + bytes([192, 0, 2, 2, 198, 51, 100, 10]) +
                        bytes([8, 0, 0, 0, 0, 7, 0, 1]))
        self.assertEqual((ping.proto, ping.sport, ping.dport), (pk.ICMP, 7, 0))
        whole = pk.udp_packet(CLIENT6, 1, SERVER6, 2, b"x")
        self.assertFalse(pk.is_fragment(whole))
        self.assertTrue(pk.is_fragment(whole[:6] + b"\x2c" + whole[7:]))
        moved = pk.parse(pk.readdressed(pk.parse(whole), CLIENT6, SERVER6))
        self.assertEqual(moved.raw, whole)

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

    def test_what_the_box_cannot_do_is_refused(self):
        def policy(when=None, do=None, **more):
            whole = {key: more.pop(key) for key in ("hello", "fragments", "seed") if key in more}
            return {"mode": "x", "rules": [{"name": "x", "when": {"proto": "tcp"} if when is None else when,
                                            "do": do or {"action": "silence"}, **more}], **whole}
        policies.check(policy())
        for said, words in (
                (policy({"nme": ["a"]}), "nme"), (policy(do={"action": "tarpit"}), "tarpit"),
                (policy({}, {"action": "reset"}), "TCP alone"), (policy({"dns": ["*"]}), "about dns"),
                (policy(colour=1), "colour"), (policy({"proto": "sctp"}), "proto is not one of"),
                (policy({"port": 443}), "port is no list"), (policy({"port": ["443"]}), "no whole number"),
                (policy({"port": [0]}), "at least 1"), (policy({"address": ["198.51.100.10/24"]}), "no address prefix"),
                (policy({"name": "listed.lab.test"}), "name is no list"), (policy({"name": ["Listed"]}), "capital"),
                (policy({"proto": "udp", "name": ["a"]}), "not said over udp"),
                (policy({"name": ["a"], "host": ["a"]}), "at once"), (policy({"proto": "icmp", "port": [1]}), "no port"),
                (policy(do={"action": "silence", "direction": "up"}), "direction"),
                (policy(do={"action": "silence", "bytes": 5}), "without effect here: bytes"),
                (policy(do={"action": "rate", "bits_per_second": 1000}), "lacks burst_bytes"),
                (policy(do={"action": "rate", "bits_per_second": 0, "burst_bytes": 1}), "above 0"),
                (policy({}, {"action": "cut", "bytes": 5}), "TCP alone"),
                (policy({"dns": ["a"]}, {"action": "answer", "addresses": ["x"], "ttl": 1}), "no address"),
                (policy({"port": [53]}, {"action": "divert", "to": ["192.0.2.1"]}), "one IPv4 and one IPv6"),
                (policy({"proto": "icmp"}, {"action": "divert", "to": ["192.0.2.1", "2001:db8::1"]}), "not diverted"),
                (policy(probability=26), "at most 1"), (policy(probability="0.2"), "no number"),
                (policy(residual={"seconds": 5}), "lacks tuple"), (policy(residual={"seconds": 5, "tuple": 2}), "tuple"),
                (policy(do={"action": "rate", "bits_per_second": 9, "burst_bytes": 9},
                        residual={"seconds": 5, "tuple": 3}), "no residual"),
                (policy(every={"seconds": 5, "of": 3}), "more seconds"), (policy(fragments="cut"), "fragments"),
                (policy(hello={"records": True}), "only with reassemble"),
                (policy(hello={"gives_up_over": 9}), "no effect"),
                (policy(hello={"reassemble": True, "packets": 4}), "no effect"),
                ({**policy(), "rules": policy()["rules"] * 2}, "two rules"), ({"mode": "x"}, "lacks rules")):
            with self.subTest(words), self.assertRaisesRegex(ValueError, words):
                policies.check(said)

    def test_a_block_outlasts_whatever_brought_it(self):
        def lasting(policy):
            policy["rules"][0]["residual"] = {"seconds": 30, "tuple": 3}
        c4 = labmap.address("c", 4)
        # A question: from its forged answer on, that resolver is silent for this client.
        b = Bench("dns-forged", lasting)
        ask = pk.udp_packet(CLIENT, 7, SERVER, 53, pk.dns_query(1, labmap.LISTED, pk.A))
        other = pk.udp_packet(CLIENT, 8, SERVER, 53, pk.dns_query(1, labmap.ORDINARY, pk.A))
        self.assertIs(b.box.handle(other), True)
        self.assertIs(b.box.handle(ask), False)
        self.assertIs(b.box.handle(other), False)
        b.time += 30
        self.assertIs(b.box.handle(other), True)
        # A cut and a later silence: from the act, not from the rule's first sight of the connection.
        b = Bench("cut", lasting)
        b.open(1, server=c4)
        self.assertIs(b.open(2, server=c4), True)
        while b.hear(1, bytes(1000), server=c4):
            pass
        self.assertIs(b.open(3, server=c4), False)
        b = Bench("name-silence-later", lasting)
        b.open(1)
        b.say(1, LISTED)
        self.assertIs(b.open(2), True)
        for _ in range(6):
            b.hear(1, b"x")
        self.assertIs(b.open(3), False)
        # A reset: the connection itself is still answered, the next one is not.
        b = Bench("name-reset", lasting)
        b.open(1)
        b.say(1, LISTED)
        before = len(b.sent)
        self.assertIs(b.say(1, LISTED), False)
        self.assertEqual(len(b.sent), before + 2)
        self.assertIs(b.open(2), False)

    def test_reading_on_without_a_limit(self):
        b = Bench("name-reset", lambda policy: policy.update(hello={"packets": 3}))
        b.open(1)
        self.assertIs(b.say(1, bytes(1000)), True)
        self.assertIs(b.say(1, LISTED, at=1000), False)

    def test_a_diversion_leaves_pings_alone(self):
        b = Bench("dns-diverted", lambda policy: policy["rules"][0]["when"].pop("port"))
        ping = pk.parse(pk.udp_packet(CLIENT, 1, SERVER, 2, b"x"))
        raw = bytearray(ping.raw)
        raw[9], raw[20:28] = 1, bytes([8, 0, 0, 0, 0, 7, 0, 1])
        self.assertIs(b.box.handle(bytes(raw)), True)
        self.assertIs(b.box.handle(ping.raw), False)

    def test_a_hello_without_ech_can_be_asked_for(self):
        b = Bench("ech", lambda policy: policy["rules"][0]["when"].update(ech=False))
        b.open(1)
        self.assertIs(b.say(1, LISTED), False)

    def test_both_kinds_of_address_hold_together(self):
        b = Bench("address-silence", lambda policy: policy["rules"][0]["when"].update(
            address=["198.51.100.0/24"], not_address=["198.51.100.20/32"]))
        self.assertEqual([b.open(1, server=server) for server in (SERVER, OTHER, "203.0.113.10")], [False, True, True])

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

    def test_quic_residual_begins_late_and_lasts(self):
        b = Bench("quic-name-residual")

        def say(cport, data, sport=443, server=SERVER):
            return b.box.handle(pk.udp_packet(CLIENT, cport, server, sport, data))
        # The client's port must be the larger one, and the first datagram alone is read.
        self.assertIs(say(400, initial(LISTED[5:])), True)
        self.assertIs(say(5000, b"first"), True)
        self.assertIs(say(5000, initial(LISTED[5:])), True)
        b.time += 10
        self.assertIs(say(5001, b"x"), True)
        self.assertIs(say(6000, initial(LISTED[5:])), True)
        self.assertIs(say(6000, b"at once"), True)
        b.time += 0.06
        self.assertIs(say(6000, b"later"), False)
        self.assertIs(say(6001, b"another"), False)
        self.assertIs(say(6001, b"another", sport=8443), True)
        self.assertIs(b.box.handle(pk.udp_packet(SERVER, 443, CLIENT, 6000, b"answer")), True)
        b.time += 179.9
        self.assertIs(say(6002, b"x"), False)
        b.time += 0.1
        self.assertIs(say(6002, b"x"), True)

    def test_an_unknown_protocol_is_dropped_for_60_seconds(self):
        b = Bench("allow-protocol")
        for sport, port_read in ((80, True), (8080, False)):
            b.open(sport, sport=sport)
            self.assertIs(b.say(sport, b"ECHO 0\n", sport=sport), True)
            self.assertIs(b.say(sport, b"ECHO 1\n", sport=sport, at=7), not port_read)
        b.time += 59
        self.assertIs(b.say(80, b"ECHO 1\n", sport=80, at=7), False)
        b.time += 59
        self.assertIs(b.say(80, b"ECHO 1\n", sport=80, at=7), False)
        b.time += 60
        self.assertIs(b.say(80, b"ECHO 1\n", sport=80, at=7), True)
        # One that fits in the first or the second packet is let be.
        for cport, says in ((90, [b"GET / HTTP/1.1\r\n\r\n", b"x", b"y"]), (91, [b"x", b"GET / HTTP/1.1\r\n\r\n", b"y"])):
            b.open(cport, sport=80)
            self.assertEqual([b.say(cport, data, sport=80) for data in says], [True] * 3)

    def test_how_far_a_box_reads(self):
        for before, more, refused in ((60, 1, True), (60, 2, True), (60, 4, False), (101, 1, False)):
            with self.subTest(before=before, more=more):
                b = Bench("name-reset-patient")
                b.open(1)
                for number in range(more):
                    self.assertIs(b.say(1, bytes(before), at=before * number), True)
                self.assertIs(b.say(1, LISTED, at=before * more), not refused)

    def test_hours(self):
        b = Bench("hours")
        seen = []
        for second in range(12):
            b.time = 1000 + second
            b.open(second + 1)
            seen.append(b.say(second + 1, LISTED))
        self.assertEqual(seen, [False] * 3 + [True] * 3 + [False] * 3 + [True] * 3)

    def test_packets_that_still_pass(self):
        b = Bench("name-silence-later")
        b.open(1)
        self.assertIs(b.say(1, LISTED), True)
        self.assertEqual([b.hear(1, b"x") for _ in range(7)], [True] * 5 + [False] * 2)
        self.assertIs(b.say(1, b"x", at=len(LISTED)), False)

    def test_a_diverted_question(self):
        b = Bench("dns-diverted")
        out, net = labmap.address("out", 4), labmap.address("net", 4)
        self.assertIs(b.box.handle(pk.udp_packet(CLIENT, 7, out, 53, pk.dns_query(1, "x.test", pk.A))), False)
        self.assertEqual((pk.parse(b.sent[-1]).src, pk.parse(b.sent[-1]).dst), (CLIENT, net))
        self.assertIs(b.box.handle(pk.udp_packet(net, 53, CLIENT, 7, b"answer")), False)
        self.assertEqual((pk.parse(b.sent[-1]).src, pk.parse(b.sent[-1]).payload), (out, b"answer"))
        self.assertIs(b.box.handle(pk.udp_packet(CLIENT, 8, net, 53, pk.dns_query(1, "x.test", pk.A))), True)

    def pieces(self, packet, size=800):
        """An IPv4 or IPv6 packet in two pieces."""
        four = packet[0] >> 4 == 4
        head, data = packet[:20 if four else 40], packet[20 if four else 40:]
        cut = []
        for offset, part in ((0, data[:size]), (size, data[size:])):
            more = offset == 0
            if four:
                cut.append(head[:2] + (20 + len(part)).to_bytes(2, "big") + b"id" +
                           (more << 13 | offset // 8).to_bytes(2, "big") + head[8:] + part)
            else:
                cut.append(head[:4] + (8 + len(part)).to_bytes(2, "big") + b"\x2c" + head[7:] + head[6:7] + b"\0" +
                           (offset | more).to_bytes(2, "big") + b"iden" + part)
        return cut

    def test_what_cannot_be_read_does_not_pass_a_rule_about_addresses(self):
        c4, c6 = labmap.HOSTS["c"]
        for mode in ("address-silence", "allow-address", "portal"):
            for client, server in ((CLIENT, c4), (CLIENT6, c6)):
                b = Bench(mode)
                whole = pk.udp_packet(client, 7, server, 5000, bytes(1500))
                back = pk.udp_packet(server, 5000, client, 7, bytes(1500))
                gre = bytearray(whole)
                gre[9 if client == CLIENT else 6] = 47
                for raw in (*self.pieces(whole), *self.pieces(back), bytes(gre), *self.pieces(whole)[1:]):
                    self.assertIs(b.box.handle(raw), False, (mode, client))
                self.assertIs(Bench("pass").box.handle(bytes(gre)), True)
        # An allowed server's pieces pass, and so do those of a rule that is about something else.
        for mode in ("allow-address", "name-reset", "udp-port"):
            self.assertEqual([Bench(mode).box.handle(raw) for raw in self.pieces(
                pk.udp_packet(CLIENT, 7, SERVER, 5000, bytes(1500)))], [True, True], mode)

    def test_pieces_share_the_first_ones_fate(self):
        b = Bench("udp-port")
        for port, passes in ((443, False), (5000, True)):
            pieces = self.pieces(pk.udp_packet(CLIENT, 7, SERVER, port, bytes(1500)))
            self.assertEqual([b.box.handle(raw) for raw in pieces], [passes] * 2, port)
        self.assertEqual([(line["cport"], line["sport"]) for line in b.log], [(7, 443)])
        # And they are counted with their connection where there is a rate.
        b = Bench("rate-range")
        server, passed = labmap.address("c", 4), 0
        for _ in range(3000):
            b.time += 0.02
            passed += sum(len(raw) * b.box.handle(raw) for raw in self.pieces(
                pk.udp_packet(CLIENT, 7, server, 5000, bytes(1500))))
        self.assertLess(passed, 10000 + 60 * 140000 / 8 + 1600)
        self.assertGreater(passed, 0.7 * 60 * 140000 / 8)

    def test_a_reset_is_given_again(self):
        for mode, server, first in (("address-reset", labmap.address("c", 4), None), ("name-reset", SERVER, LISTED)):
            b = Bench(mode)
            b.open(1, server=server)
            if first:
                b.say(1, first, server=server)
            before = len(b.sent)
            for _ in range(3):
                self.assertIs(b.say(1, first, server=server) if first else b.open(1, server=server), False)
            self.assertEqual(len(b.sent), 4 * before, mode)
            # An empty acknowledgement is not answered.
            b.box.handle(pk.tcp_packet(CLIENT, 1, server, 443, 101, 501, pk.ACK))
            self.assertEqual(len(b.sent), 4 * before, mode)
        b = Bench("name-reset", lambda policy: policy["rules"][0]["do"].update(once=True))
        b.open(1)
        b.say(1, LISTED)
        b.say(1, LISTED)
        self.assertEqual(len(b.sent), 2)

    def test_a_hello_sent_again_in_one_piece_is_read(self):
        b = Bench("name-reset-reassembled")
        b.open(1)
        self.assertIs(b.say(1, LISTED[:100]), True)
        self.assertIs(b.say(1, LISTED), False)

    def test_a_connection_from_before_the_policy_is_not_read(self):
        b = Bench("name-reset")
        self.assertIs(b.say(1, LISTED), True)
        self.assertIs(b.say(1, LISTED), True)
        self.assertIs(Bench("allow-protocol").say(1, b"ECHO", sport=80), True)
        self.assertIs(Bench("address-silence").say(1, LISTED, server=labmap.address("c", 4)), False)

    def test_a_diversion_ends_with_a_direct_question(self):
        b = Bench("dns-diverted")
        out, net = labmap.address("out", 4), labmap.address("net", 4)
        question = pk.dns_query(1, "x.test", pk.A)
        b.box.handle(pk.udp_packet(CLIENT, 7, out, 53, question))
        self.assertIs(b.box.handle(pk.udp_packet(CLIENT, 7, net, 53, question)), True)
        self.assertIs(b.box.handle(pk.udp_packet(net, 53, CLIENT, 7, b"answer")), True)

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
