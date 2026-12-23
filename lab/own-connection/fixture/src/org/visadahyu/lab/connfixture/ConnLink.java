package org.visadahyu.lab.connfixture;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.CertificateFactory;
import java.util.Arrays;
import java.util.Base64;
import java.util.function.LongSupplier;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;

/**
 * One connection to the lab's server (lab/own-connection/server.py): TLS under the name given, which the hello carries as
 * any app's does, the lab's own certificate alone trusted; then plain requests, or a WebSocket (RFC 6455). Nothing of
 * Android's, so that lab/own-connection/fixture/test tries it on a computer against the real server.
 */
final class ConnLink implements AutoCloseable {
    static final int TEXT = 1;
    static final int CLOSE = 8;
    static final int PING = 9;
    static final int PONG = 10;
    private static final int CONNECT_MS = 10_000;
    private static final int ANSWER_MS = 20_000;

    /** A frame of the server's. */
    static final class Frame {
        final int opcode;
        final byte[] payload;

        Frame(int opcode, byte[] payload) {
            this.opcode = opcode;
            this.payload = payload;
        }

        String text() {
            return new String(payload, StandardCharsets.UTF_8);
        }
    }

    /** The TCP socket beneath the TLS one, for the options of TCP's own keep-alive. */
    final Socket beneath;
    private final SSLSocket socket;
    private final InputStream in;
    private final OutputStream out;
    private final LongSupplier clock;
    private final SecureRandom random = new SecureRandom();
    /** What was read and not taken yet: a read that ran out of time in the middle of a frame loses nothing. */
    private byte[] held = new byte[0];

    /** Connects to {@code server} (HOST:PORT) under the name {@code name}; {@code clock} is in milliseconds. */
    ConnLink(String server, String name, byte[] certificate, LongSupplier clock) throws IOException {
        this.clock = clock;
        int colon = server.lastIndexOf(':');
        beneath = new Socket();
        try {
            beneath.connect(new InetSocketAddress(server.substring(0, colon), Integer.parseInt(server.substring(colon + 1))), CONNECT_MS);
            beneath.setTcpNoDelay(true);
            socket = (SSLSocket) trusting(certificate).getSocketFactory()
                    .createSocket(beneath, name, Integer.parseInt(server.substring(colon + 1)), true);
            socket.setSoTimeout(ANSWER_MS);
            socket.startHandshake();
            in = socket.getInputStream();
            out = socket.getOutputStream();
        } catch (IOException | RuntimeException e) {
            beneath.close();
            throw e;
        }
    }

    private static SSLContext trusting(byte[] certificate) throws IOException {
        try {
            KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
            store.load(null, null);
            store.setCertificateEntry("lab", CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(certificate)));
            TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            factory.init(store);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, factory.getTrustManagers(), null);
            return context;
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    /** Asks for {@code path} and gives the answer's bytes, its head read and its body dropped. */
    long get(String path) throws IOException {
        String head = ask(path, "");
        long length = Long.parseLong(field(head, "content-length"));
        long left = length - held.length;
        held = left >= 0 ? new byte[0] : Arrays.copyOfRange(held, (int) length, held.length);
        byte[] buffer = new byte[16 * 1024];
        while (left > 0) {
            int n = in.read(buffer, 0, (int) Math.min(left, buffer.length));
            if (n < 0) throw new EOFException("cut-in-a-body");
            left -= n;
        }
        return length;
    }

    /** Asks for a body with no end and drops it as it comes, until the connection ends; what came is in {@code moved[0]}. */
    void endless(String path, long[] moved) throws IOException {
        ask(path, "");
        socket.setSoTimeout(120_000);
        byte[] buffer = new byte[16 * 1024];
        moved[0] += held.length;
        for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) moved[0] += n;
    }

    /** Turns the connection into a WebSocket. */
    void upgrade(String path) throws IOException {
        byte[] key = new byte[16];
        random.nextBytes(key);
        String head = ask(path, "Upgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: "
                + Base64.getEncoder().encodeToString(key) + "\r\n");
        if (!head.startsWith("HTTP/1.1 101 ")) throw new IOException("no-websocket");
    }

    private String ask(String path, String fields) throws IOException {
        out.write(("GET " + path + " HTTP/1.1\r\nHost: " + socket.getSession().getPeerHost() + "\r\nUser-Agent: Connection fixture (lab)\r\n"
                + "Accept: */*\r\n" + fields + "\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
        long until = clock.getAsLong() + ANSWER_MS;
        while (true) {
            String seen = new String(held, StandardCharsets.ISO_8859_1);
            int end = seen.indexOf("\r\n\r\n");
            if (end >= 0) {
                held = Arrays.copyOfRange(held, end + 4, held.length);
                return seen.substring(0, end);
            }
            if (!more(until)) throw new SocketTimeoutException("no-answer");
        }
    }

    private static String field(String head, String name) throws IOException {
        for (String line : head.split("\r\n")) {
            if (line.regionMatches(true, 0, name + ":", 0, name.length() + 1)) return line.substring(name.length() + 1).trim();
        }
        throw new IOException("no-" + name);
    }

    /** Sends one frame, masked as an app's are. */
    void send(int opcode, String text) throws IOException {
        byte[] payload = text.getBytes(StandardCharsets.UTF_8);
        if (payload.length > 125) throw new IllegalArgumentException("a longer frame than the fixture's");
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        byte[] frame = new byte[6 + payload.length];
        frame[0] = (byte) (0x80 | opcode);
        frame[1] = (byte) (0x80 | payload.length);
        System.arraycopy(mask, 0, frame, 2, 4);
        for (int i = 0; i < payload.length; i++) frame[6 + i] = (byte) (payload[i] ^ mask[i % 4]);
        out.write(frame);
        out.flush();
    }

    /** The server's next frame, or null where none came whole by {@code until}; an ended connection throws. */
    Frame read(long until) throws IOException {
        while (true) {
            if (held.length >= 2) {
                int size = held[1] & 0x7F;
                int from = size == 126 ? 4 : 2;
                if (size == 127 || (held[1] & 0x80) != 0) throw new IOException("not-a-server-frame");
                if (size == 126 && held.length >= 4) size = (held[2] & 0xFF) << 8 | held[3] & 0xFF;
                if (held.length >= from + size) {
                    Frame frame = new Frame(held[0] & 0x0F, Arrays.copyOfRange(held, from, from + size));
                    held = Arrays.copyOfRange(held, from + size, held.length);
                    return frame;
                }
            }
            if (!more(until)) return null;
        }
    }

    /** Waits with nothing asked until the server ends the connection (true) or until {@code until} (false). */
    boolean ended(long until) throws IOException {
        try {
            while (more(until)) held = new byte[0];
            return false;
        } catch (EOFException e) {
            return true;
        }
    }

    /** Reads what comes into {@link #held}; false where nothing came by {@code until}. */
    private boolean more(long until) throws IOException {
        long left = until - clock.getAsLong();
        if (left <= 0) return false;
        socket.setSoTimeout((int) Math.min(left, 3_600_000));
        byte[] buffer = new byte[4096];
        int n;
        try {
            n = in.read(buffer);
        } catch (SocketTimeoutException e) {
            return clock.getAsLong() < until;
        }
        if (n < 0) throw new EOFException("server-closed");
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        all.write(held);
        all.write(buffer, 0, n);
        held = all.toByteArray();
        return true;
    }

    int localPort() {
        return beneath.getLocalPort();
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException e) {
            // Ended already.
        }
        try {
            beneath.close();
        } catch (IOException e) {
            // Ended already.
        }
    }
}
