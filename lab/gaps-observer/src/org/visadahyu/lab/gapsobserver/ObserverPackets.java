package org.visadahyu.lab.gapsobserver;

import java.util.Locale;
import java.util.Set;

/**
 * The reference observer's reading of the packets its tunnel gives it, and its DNS answers: plain Java, nothing of
 * Android's, so that lab/gaps-tools tests it on the JVM. Nothing here comes from Datapavan Advanced's engine.
 *
 * A packet is read as IPv4 or IPv6 and, when it is TCP or UDP (the first fragment, for IPv4), as its five-tuple:
 * protocol, source address and port (the app's socket), destination address and port. A DNS query sent to the
 * observer's own DNS address is answered at once with fixed answers, so that a lookup ends as it would through any
 * resolver while nothing leaves the phone:
 * - the six names of the probe's shared-cache step (RFC 2606, section 3) get the address 192.0.2.1 (TEST-NET-1, RFC
 *   5737) for A, and no data (with the zone's SOA) for any other type;
 * - any other name under .example gets NXDOMAIN, with the SOA of example, so that Android may keep the negative
 *   answer for its time to live (RFC 2308);
 * - any other name gets REFUSED.
 * Every answer carries one fixed time to live, 300 seconds, or 0 when the run asks for it (the cache's control).
 */
public final class ObserverPackets {
    public static final int TCP = 6;
    public static final int UDP = 17;
    /** The time to live of every answer, unless the run asks for 0. */
    public static final int TTL = 300;
    static final Set<String> ANSWER_NAMES = Set.of("example.com", "example.net", "example.org", "www.example.com",
            "www.example.net", "www.example.org");
    private static final byte[] ANSWER_ADDRESS = {(byte) 192, 0, 2, 1};

    private ObserverPackets() {}

    /** A packet's five-tuple, and where its transport's payload starts. */
    public static final class Tuple {
        public final int protocol;
        public final byte[] source;
        public final int sourcePort;
        public final byte[] destination;
        public final int destinationPort;
        public final int payload;

        Tuple(int protocol, byte[] source, int sourcePort, byte[] destination, int destinationPort, int payload) {
            this.protocol = protocol;
            this.source = source;
            this.sourcePort = sourcePort;
            this.destination = destination;
            this.destinationPort = destinationPort;
            this.payload = payload;
        }

        /** "udp 10.222.0.1:40000 10.222.0.53:53", as the observer lists its flows. */
        public String key() {
            return (protocol == TCP ? "tcp" : "udp") + " " + address(source, sourcePort) + " " + address(destination, destinationPort);
        }
    }

    /** The packet's five-tuple, or null when it is not TCP or UDP, or not a first fragment, or cut short. */
    public static Tuple read(byte[] p, int length) {
        if (length < 1) return null;
        int version = (p[0] >> 4) & 0xf;
        int protocol;
        byte[] source;
        byte[] destination;
        int l4;
        if (version == 4) {
            if (length < 20) return null;
            l4 = (p[0] & 0xf) * 4;
            // Not the first fragment: no ports.
            if (((p[6] & 0x1f) << 8 | (p[7] & 0xff)) != 0) return null;
            protocol = p[9] & 0xff;
            source = slice(p, 12, 4);
            destination = slice(p, 16, 4);
        } else if (version == 6) {
            if (length < 40) return null;
            l4 = 40;
            protocol = p[6] & 0xff;
            source = slice(p, 8, 16);
            destination = slice(p, 24, 16);
        } else {
            return null;
        }
        if (protocol != TCP && protocol != UDP || length < l4 + 4) return null;
        int payload = protocol == UDP ? l4 + 8 : l4 + 4 * (length >= l4 + 13 ? (p[l4 + 12] >> 4) & 0xf : 5);
        return new Tuple(protocol, source, u16(p, l4), destination, u16(p, l4 + 2), payload);
    }

    /** The name a DNS query asks for, in lower case, or null when the payload is not one query of one question. */
    public static String queryName(byte[] p, int offset, int length) {
        int end = offset + length;
        if (length < 17 || (p[offset + 2] & 0x80) != 0 || u16(p, offset + 4) != 1) return null;
        StringBuilder name = new StringBuilder();
        int i = offset + 12;
        while (i < end) {
            int label = p[i] & 0xff;
            if (label == 0) return i + 5 <= end ? (name.length() == 0 ? "." : name.toString().toLowerCase(Locale.ROOT)) : null;
            if (label > 63 || i + 1 + label > end) return null;
            if (name.length() > 0) name.append('.');
            for (int j = i + 1; j <= i + label; j++) {
                char c = (char) (p[j] & 0xff);
                if (c <= ' ' || c > '~') return null;
                name.append(c);
            }
            i += 1 + label;
        }
        return null;
    }

    /**
     * The IPv4 packet that answers the DNS query in p, sent by the tuple t to the observer's DNS address, with the
     * time to live 0 when zero is set; null when it is not such a query.
     */
    public static byte[] answer(Tuple t, byte[] p, int length, boolean zero) {
        if (t == null || t.protocol != UDP || t.destinationPort != 53 || t.source.length != 4) return null;
        int offset = t.payload;
        String name = queryName(p, offset, length - offset);
        if (name == null) return null;
        int questionEnd = offset + 12;
        while ((p[questionEnd] & 0xff) != 0) questionEnd += 1 + (p[questionEnd] & 0xff);
        questionEnd += 5;
        int type = u16(p, questionEnd - 4);
        int ttl = zero ? 0 : TTL;
        boolean resolves = ANSWER_NAMES.contains(name);
        boolean reserved = resolves || name.equals("example") || name.endsWith(".example");
        int rcode = !reserved ? 5 : resolves ? 0 : 3;
        Bytes dns = new Bytes();
        dns.u16(u16(p, offset));
        dns.u8(0x84 | (p[offset + 2] & 0x01));
        dns.u8(0x80 | rcode);
        boolean address = resolves && type == 1;
        dns.u16(1).u16(address ? 1 : 0).u16(reserved && !address ? 1 : 0).u16(0);
        dns.raw(p, offset + 12, questionEnd - offset - 12);
        if (address) {
            dns.u16(0xc00c).u16(1).u16(1).u32(ttl).u16(4).raw(ANSWER_ADDRESS, 0, 4);
        } else if (reserved) {
            String zone = resolves ? name.replaceFirst("^www\\.", "") : "example";
            Bytes soa = new Bytes().name("observer.gaps.example").name("lab.gaps.example").u32(1).u32(3600).u32(600).u32(86400).u32(ttl);
            dns.name(zone).u16(6).u16(1).u32(ttl).u16(soa.size()).raw(soa.bytes(), 0, soa.size());
        }
        return udp4(t.destination, 53, t.source, t.sourcePort, dns.bytes());
    }

    /** An IPv4 packet of UDP, with both checksums. */
    static byte[] udp4(byte[] from, int fromPort, byte[] to, int toPort, byte[] data) {
        int udpLength = 8 + data.length;
        Bytes ip = new Bytes().u8(0x45).u8(0).u16(20 + udpLength).u16(0).u16(0x4000).u8(64).u8(UDP).u16(0)
                .raw(from, 0, 4).raw(to, 0, 4);
        byte[] packet = ip.u16(fromPort).u16(toPort).u16(udpLength).u16(0).raw(data, 0, data.length).bytes();
        put16(packet, 10, checksum(packet, 0, 20, 0));
        long pseudo = sum(from, 0, 4) + sum(to, 0, 4) + UDP + udpLength;
        int udpSum = checksum(packet, 20, udpLength, pseudo);
        put16(packet, 26, udpSum == 0 ? 0xffff : udpSum);
        return packet;
    }

    /** The Internet checksum (RFC 1071) of length bytes from offset, with a sum to start from. */
    static int checksum(byte[] p, int offset, int length, long start) {
        long s = start + sum(p, offset, length);
        while ((s >> 16) != 0) s = (s & 0xffff) + (s >> 16);
        return (int) (~s & 0xffff);
    }

    private static long sum(byte[] p, int offset, int length) {
        long s = 0;
        for (int i = 0; i + 1 < length; i += 2) s += u16(p, offset + i);
        if (length % 2 == 1) s += (p[offset + length - 1] & 0xff) << 8;
        return s;
    }

    /** An address and its port as the flows list them: "10.0.2.2:8792", or "[fd00:2::1]:53" (RFC 5952's form). */
    public static String address(byte[] a, int port) {
        if (a.length == 4) return (a[0] & 0xff) + "." + (a[1] & 0xff) + "." + (a[2] & 0xff) + "." + (a[3] & 0xff) + ":" + port;
        int[] g = new int[8];
        for (int i = 0; i < 8; i++) g[i] = u16(a, 2 * i);
        int best = -1;
        int bestLength = 1;
        for (int i = 0; i < 8; ) {
            int j = i;
            while (j < 8 && g[j] == 0) j++;
            if (j - i > bestLength) {
                best = i;
                bestLength = j - i;
            }
            i = j == i ? i + 1 : j;
        }
        StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < 8; i++) {
            if (i == best) {
                out.append(i == 0 ? "::" : ":");
                i += bestLength - 1;
                continue;
            }
            out.append(Integer.toHexString(g[i]));
            if (i < 7) out.append(':');
        }
        return out.append("]:").append(port).toString();
    }

    static int u16(byte[] p, int i) {
        return (p[i] & 0xff) << 8 | (p[i + 1] & 0xff);
    }

    private static void put16(byte[] p, int i, int v) {
        p[i] = (byte) (v >> 8);
        p[i + 1] = (byte) v;
    }

    private static byte[] slice(byte[] p, int from, int length) {
        byte[] out = new byte[length];
        System.arraycopy(p, from, out, 0, length);
        return out;
    }

    /** A growing buffer of bytes, big-endian. */
    static final class Bytes {
        private byte[] data = new byte[128];
        private int size;

        Bytes u8(int v) {
            if (size == data.length) data = java.util.Arrays.copyOf(data, size * 2);
            data[size++] = (byte) v;
            return this;
        }

        Bytes u16(int v) {
            return u8(v >> 8).u8(v);
        }

        Bytes u32(long v) {
            return u16((int) (v >> 16)).u16((int) v);
        }

        Bytes raw(byte[] p, int offset, int length) {
            for (int i = 0; i < length; i++) u8(p[offset + i]);
            return this;
        }

        /** A name as DNS writes it, label by label, without compression. */
        Bytes name(String name) {
            for (String label : name.split("\\.")) {
                u8(label.length());
                for (char c : label.toCharArray()) u8(c);
            }
            return u8(0);
        }

        int size() {
            return size;
        }

        byte[] bytes() {
            return java.util.Arrays.copyOf(data, size);
        }
    }
}
