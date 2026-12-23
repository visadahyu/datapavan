# SPDX-License-Identifier: Apache-2.0
"""A netfilter queue (the kernel's nfnetlink_queue) from Python's standard library alone: the box reads each packet the
nftables rule queues, whole, and gives its verdict. Without NFQA_CFG_F_GSO the kernel hands over packets no larger than
the link's, with their checksums filled in."""

import socket
import struct

NETLINK_NETFILTER = 12
SUBSYSTEM = 3 << 8
MSG_PACKET, MSG_VERDICT, MSG_CONFIG = SUBSYSTEM | 0, SUBSYSTEM | 1, SUBSYSTEM | 2
NFQA_PACKET_HDR, NFQA_VERDICT_HDR, NFQA_PAYLOAD = 1, 2, 10
NFQA_CFG_CMD, NFQA_CFG_PARAMS, NFQA_CFG_QUEUE_MAXLEN = 1, 2, 3
CMD_BIND, COPY_PACKET = 1, 2
DROP, ACCEPT = 0, 1
NLM_F_REQUEST, NLM_F_ACK = 1, 4
NLMSG_ERROR = 2


def attribute(kind, data):
    return struct.pack("=HH", 4 + len(data), kind) + data + bytes(-len(data) % 4)


class Queue:
    def __init__(self, number, length=16384):
        self.number = number
        self.sock = socket.socket(socket.AF_NETLINK, socket.SOCK_RAW, NETLINK_NETFILTER)
        self.sock.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 4 << 20)
        self.sock.bind((0, 0))
        self.config(attribute(NFQA_CFG_CMD, struct.pack("!BBH", CMD_BIND, 0, 0)))
        self.config(attribute(NFQA_CFG_PARAMS, struct.pack("!IB", 0xFFFF, COPY_PACKET)))
        self.config(attribute(NFQA_CFG_QUEUE_MAXLEN, struct.pack("!I", length)))

    def message(self, kind, flags, attributes):
        body = struct.pack("!BBH", 0, 0, self.number) + attributes
        return struct.pack("=IHHII", 16 + len(body), kind, NLM_F_REQUEST | flags, 0, 0) + body

    def config(self, attributes):
        self.sock.send(self.message(MSG_CONFIG, NLM_F_ACK, attributes))
        answer = self.sock.recv(65536)
        kind = struct.unpack("=H", answer[4:6])[0]
        error = struct.unpack("=i", answer[16:20])[0] if kind == NLMSG_ERROR else 0
        if error:
            raise OSError(-error, "the netfilter queue refused its configuration")

    def fileno(self):
        return self.sock.fileno()

    def packets(self):
        """The packets of one read: (id, the IP packet's bytes) each."""
        data = self.sock.recv(1 << 17)
        at = 0
        while at + 16 <= len(data):
            length, kind = struct.unpack("=IH", data[at:at + 6])
            if kind == MSG_PACKET:
                ident, payload, pos = None, b"", at + 20
                while pos + 4 <= at + length:
                    size, name = struct.unpack("=HH", data[pos:pos + 4])
                    if name & 0x3FFF == NFQA_PACKET_HDR:
                        ident = struct.unpack("!I", data[pos + 4:pos + 8])[0]
                    elif name & 0x3FFF == NFQA_PAYLOAD:
                        payload = data[pos + 4:pos + size]
                    pos += (size + 3) & ~3
                if ident is not None:
                    yield ident, payload
            at += (length + 3) & ~3

    def verdict(self, ident, accept):
        verdict = attribute(NFQA_VERDICT_HDR, struct.pack("!II", ACCEPT if accept else DROP, ident))
        self.sock.send(self.message(MSG_VERDICT, 0, verdict))

    def lost(self):
        """Packets the kernel dropped because the queue or its socket was full: any makes a run void."""
        with open("/proc/self/net/netfilter/nfnetlink_queue") as table:
            for line in table:
                fields = line.split()
                if int(fields[0]) == self.number:
                    return int(fields[5]) + int(fields[6])
        return 0
