package org.visadahyu.lab.shapesapp;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;

/**
 * The one address the app talks to, given at its start as "A.B.C.D:PORT": a literal IPv4 address of a private range (RFC 1918)
 * or loopback, so that nothing can be sent outside a private network: such an address may still be any machine of the network
 * the phone is on. No name is looked up, and a number written with a leading
 * nought is refused, since some readers take it as octal. The three ports after PORT are the session's (lab/shapes/peer.py).
 */
final class ShapesLabAddress {
    private ShapesLabAddress() {}

    static InetSocketAddress parse(String text) {
        int colon = text == null ? -1 : text.indexOf(':');
        if (colon < 0) throw new IllegalArgumentException("no peer: A.B.C.D:PORT");
        String[] parts = text.substring(0, colon).split("\\.", -1);
        String port = text.substring(colon + 1);
        if (parts.length != 4 || !port.matches("[1-9][0-9]{3,4}")) throw new IllegalArgumentException("not A.B.C.D:PORT");
        byte[] bytes = new byte[4];
        for (int i = 0; i < 4; i++) {
            if (!parts[i].matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(parts[i]) > 255) throw new IllegalArgumentException("not A.B.C.D:PORT");
            bytes[i] = (byte) Integer.parseInt(parts[i]);
        }
        int first = bytes[0] & 0xff, second = bytes[1] & 0xff, number = Integer.parseInt(port);
        boolean inside = first == 10 || first == 127 || (first == 172 && second >= 16 && second <= 31) || (first == 192 && second == 168);
        if (!inside) throw new IllegalArgumentException("a peer outside the lab");
        if (number < 1024 || number > 65532) throw new IllegalArgumentException("a port out of range");
        try {
            return new InetSocketAddress(InetAddress.getByAddress(bytes), number);
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException(e);
        }
    }

    /** The session's port for a channel: datagrams at PORT + 1, a TCP connection at PORT + 2, a TLS one at PORT + 3. */
    static InetSocketAddress channel(InetSocketAddress peer, char channel) {
        return new InetSocketAddress(peer.getAddress(), peer.getPort() + 1 + ShapesLabPlan.CHANNELS.indexOf(channel));
    }
}
