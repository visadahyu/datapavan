package org.visadahyu.lab.bytefixture;

import android.os.SystemClock;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

/**
 * Known numbers of made-up bytes, to and from the lab's own server (lab/byte-count/server.py says the protocol). The
 * server must be a literal IPv4 address of a private range (the emulator's host, 10.0.2.2, or the lab's computer), so
 * that no case can send to a host outside the lab.
 */
final class ByteTraffic {
    /** Each datagram's payload: with its headers it fits the tunnel's MTU whole. */
    static final int DATAGRAM = 1200;
    /** Between two datagrams sent: about 600 kB a second, which the emulator's own network passes without loss. */
    private static final long DATAGRAM_EVERY_US = 2_000;
    private final InetSocketAddress server;
    private final String name;
    private final int pace;
    private final int tries;

    ByteTraffic(String server, String name, int pace, int tries) {
        this.server = address(server);
        this.name = name;
        this.pace = pace;
        this.tries = Math.max(1, tries);
    }

    static InetSocketAddress address(String server) {
        int colon = server == null ? -1 : server.lastIndexOf(':');
        if (colon < 0) throw new IllegalArgumentException("no-server");
        String host = server.substring(0, colon);
        int port = Integer.parseInt(server.substring(colon + 1));
        if (!privateLiteral(host) || port < 1024 || port > 65535) throw new IllegalArgumentException("server-outside-the-lab");
        return new InetSocketAddress(host, port);
    }

    /** A literal IPv4 address in 10/8, 172.16/12 or 192.168/16: no name is looked up. */
    static boolean privateLiteral(String host) {
        String[] parts = host.split("\\.");
        if (parts.length != 4) return false;
        int[] b = new int[4];
        for (int i = 0; i < 4; i++) {
            if (!parts[i].matches("[0-9]{1,3}")) return false;
            b[i] = Integer.parseInt(parts[i]);
            if (b[i] > 255) return false;
        }
        return b[0] == 10 || (b[0] == 172 && b[1] >= 16 && b[1] <= 31) || (b[0] == 192 && b[1] == 168);
    }

    void move(String op, long asked, ByteWork.Moved moved) throws Exception {
        if (op.startsWith("udp-")) {
            if (op.equals("udp-down")) udpDown(asked, moved); else udpUp(asked, moved);
            return;
        }
        for (int i = 1; ; i++) {
            try {
                if (op.equals("tcp-down")) tcpDown(asked - moved.bytes, moved); else tcpUp(asked - moved.bytes, moved);
                if (moved.bytes >= asked) return;
                throw new java.io.IOException("ended-early");
            } catch (java.io.IOException e) {
                if (i >= tries) throw e;
                SystemClock.sleep(1_000);
            }
        }
    }

    private Socket connect(String line) throws Exception {
        Socket socket = new Socket();
        try {
            socket.setSoTimeout(20_000);
            socket.connect(server, 10_000);
            socket.getOutputStream().write((line + "\n").getBytes(StandardCharsets.US_ASCII));
        } catch (Exception e) {
            socket.close();
            throw e;
        }
        return socket;
    }

    private void tcpDown(long asked, ByteWork.Moved moved) throws Exception {
        try (Socket socket = connect("down " + asked + " " + name + " " + pace)) {
            InputStream in = socket.getInputStream();
            byte[] buffer = new byte[64 * 1024];
            for (int n; (n = in.read(buffer)) > 0; ) moved.bytes += n;
        }
    }

    private void tcpUp(long asked, ByteWork.Moved moved) throws Exception {
        try (Socket socket = connect("up " + asked + " " + name + " 0")) {
            OutputStream out = socket.getOutputStream();
            byte[] buffer = payload(16 * 1024);
            for (long left = asked; left > 0; ) {
                int n = (int) Math.min(left, buffer.length);
                out.write(buffer, 0, n);
                left -= n;
            }
            out.flush();
            // The server answers with what it read, once it has read it all: only that counts as moved.
            byte[] answer = new byte[32];
            int n = socket.getInputStream().read(answer);
            moved.bytes += n > 3 ? Long.parseLong(new String(answer, 3, n - 3, StandardCharsets.US_ASCII).trim()) : 0;
        }
    }

    private void udpDown(long asked, ByteWork.Moved moved) throws Exception {
        long count = asked / DATAGRAM;
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(server);
            socket.setReceiveBufferSize(1 << 20);
            byte[] ask = ("down " + count + " " + name).getBytes(StandardCharsets.US_ASCII);
            DatagramPacket packet = new DatagramPacket(new byte[2048], 2048);
            socket.setSoTimeout(3_000);
            for (int i = 0; i < 5 && moved.datagrams == 0; i++) {
                socket.send(new DatagramPacket(ask, ask.length));
                try {
                    while (true) {
                        packet.setLength(2048);
                        socket.receive(packet);
                        if (packet.getLength() != DATAGRAM) return; // The server's "end".
                        moved.datagrams++;
                        moved.bytes += packet.getLength();
                    }
                } catch (SocketTimeoutException e) {
                    // Nothing for 3 s: asked again if nothing came at all, else taken as the end.
                }
            }
        }
        if (moved.datagrams == 0) throw new java.io.IOException("no-datagram-came");
    }

    private void udpUp(long asked, ByteWork.Moved moved) throws Exception {
        long count = asked / DATAGRAM;
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(server);
            byte[] frame = payload(DATAGRAM);
            byte[] mark = ("up " + name + " ").getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(mark, 0, frame, 0, mark.length);
            long next = System.nanoTime();
            for (long i = 0; i < count; i++) {
                socket.send(new DatagramPacket(frame, frame.length));
                moved.datagrams++;
                moved.bytes += frame.length;
                next += DATAGRAM_EVERY_US * 1_000;
                long wait = next - System.nanoTime();
                if (wait > 0) Thread.sleep(wait / 1_000_000, (int) (wait % 1_000_000));
            }
            // The server says what came, once asked; it logs the same.
            byte[] fin = ("fin " + name).getBytes(StandardCharsets.US_ASCII);
            DatagramPacket answer = new DatagramPacket(new byte[64], 64);
            socket.setSoTimeout(2_000);
            for (int i = 0; i < 5; i++) {
                SystemClock.sleep(300);
                socket.send(new DatagramPacket(fin, fin.length));
                try {
                    socket.receive(answer);
                    return;
                } catch (SocketTimeoutException e) {
                    // Asked again.
                }
            }
        }
        throw new java.io.IOException("no-answer-to-fin");
    }

    /** Bytes that no layer can make smaller, the same on every run. */
    private static byte[] payload(int size) {
        byte[] bytes = new byte[size];
        new java.util.Random(4).nextBytes(bytes);
        return bytes;
    }
}
