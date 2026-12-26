package org.visadahyu.lab.shapesapp;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * One session with the lab's peer (lab/shapes/peer.py says the exchange): takes the plan, plays the app's side of it, and hands
 * over the log. Every byte it sends is made up: a letter that says what the datagram is, over its whole length. Nothing of
 * Android's is named here, so that the same code runs on the host, in the tests.
 */
final class ShapesLabSession {
    /** What the phone says of itself: whether the app holds a wake lock, the screen is on, and Doze has begun. */
    interface Phone {
        /** Three words, each 1 or 0, or - where there is no phone: the wake lock, the screen, Doze. */
        String state();

        Phone NONE = () -> "-\t-\t-";
    }

    private static final long START_AFTER = 500_000_000;
    private static final int LARGEST_PLAN = 64 * 1024 * 1024;

    private final InetSocketAddress peer;
    private final ShapesLabClock clock;
    private final Phone phone;
    private final ShapesLabBeside beside;
    private final ShapesLabLog log = new ShapesLabLog();
    private final AtomicLong[] counts = new AtomicLong[2 * ShapesLabPlan.CHANNELS.length()];
    private volatile boolean over;

    private ShapesLabSession(InetSocketAddress peer, ShapesLabClock clock, Phone phone, ShapesLabBeside beside) {
        this.peer = peer;
        this.clock = clock;
        this.phone = phone;
        this.beside = beside;
        Arrays.setAll(counts, i -> new AtomicLong());
    }

    /** Plays the session `name`; `phone` says its state when asked. One line on how it went. */
    static String play(InetSocketAddress peer, String name, String family, ShapesLabClock clock, Phone phone)
            throws IOException, GeneralSecurityException, InterruptedException {
        return play(peer, name, family, clock, phone, ShapesLabBeside.NONE);
    }

    static String play(InetSocketAddress peer, String name, String family, ShapesLabClock clock, Phone phone, ShapesLabBeside beside)
            throws IOException, GeneralSecurityException, InterruptedException {
        if (name == null || !name.matches("[A-Za-z0-9_-][A-Za-z0-9._-]{0,79}")) throw new IllegalArgumentException("not a session's name");
        return new ShapesLabSession(peer, clock, phone, beside).play(name, family);
    }

    private String play(String name, String family) throws IOException, GeneralSecurityException, InterruptedException {
        List<Thread> threads = new ArrayList<>();
        Socket[] streams = new Socket[ShapesLabPlan.CHANNELS.length()];
        try (Socket control = connect(peer); DatagramSocket datagrams = new DatagramSocket()) {
            control.setSoTimeout(20_000);
            InputStream in = new BufferedInputStream(control.getInputStream());
            OutputStream out = control.getOutputStream();
            out.write(ascii("shapes 1 " + name + "\n"));
            String[] answer = line(in).split(" ");
            if (answer.length != 4 || !answer[0].equals("plan") || !answer[1].matches("[0-9]{1,8}")) throw new IOException("the peer said: " + String.join(" ", answer));
            byte[] text = whole(in, Integer.parseInt(answer[1]));
            if (!hex(text).equals(answer[2])) throw new IOException("a plan of another hash");
            ShapesLabPlan plan = ShapesLabPlan.parse(new String(text, StandardCharsets.US_ASCII), beside != null);
            if (!plan.session.equals(name)) throw new IOException("a plan of another session");

            // The connections in the order of their names, as the peer takes them.
            for (char channel : new char[] {'s', 't'}) {
                if (plan.used.indexOf(channel) < 0) continue;
                Socket stream = connect(ShapesLabAddress.channel(peer, channel));
                streams[ShapesLabPlan.CHANNELS.indexOf(channel)] = stream;
                if (channel == 's') streams[ShapesLabPlan.CHANNELS.indexOf(channel)] = stream = tls(stream, answer[3]);
                InputStream from = stream.getInputStream();
                threads.add(reader(() -> drop(from, channel)));
            }
            datagrams.connect(ShapesLabAddress.channel(peer, 'u'));
            greet(datagrams);

            out.write(ascii("ready\n"));
            if (!line(in).equals("go")) throw new IOException("the peer did not begin");
            long start = clock.nanos() + START_AFTER;
            threads.add(reader(() -> receive(datagrams, plan, start)));
            log.head(name, answer[2], family);
            mark(datagrams, start, start - START_AFTER / 2, markSize(answer[2], 0));
            if (beside != null) beside.begin(plan.besideAt, plan.besideFor, start);
            ShapesLabPacer.waitUntil(clock, start);
            log.clock(clock);
            log.phone((clock.nanos() - start) / 1000, phone.state());
            List<Thread> players = new ArrayList<>();
            for (char channel : plan.used.toCharArray()) {
                Socket stream = streams[ShapesLabPlan.CHANNELS.indexOf(channel)];
                OutputStream to = stream == null ? null : stream.getOutputStream();
                players.add(player(plan, channel, start, size -> send(datagrams, to, size)));
            }
            threads.addAll(players);
            for (Thread player : players) player.join();
            ShapesLabPacer.waitUntil(clock, start + plan.seconds * 1_000_000_000L);
            log.clock(clock);
            log.phone((clock.nanos() - start) / 1000, phone.state());
            // The peer's last sends may come a little after their time: they count until the mark.
            mark(datagrams, start, start + plan.seconds * 1_000_000_000L + START_AFTER / 2, markSize(answer[2], 4));
            over = true;
            for (char channel : plan.used.toCharArray()) {
                int at = 2 * ShapesLabPlan.CHANNELS.indexOf(channel);
                log.received(channel, counts[at].get(), counts[at + 1].get());
            }
            // The session's own seconds end before the log's bytes cross the tunnel.
            ShapesLabPacer.waitUntil(clock, start + plan.seconds * 1_000_000_000L + 2 * START_AFTER);
            if (beside != null) for (String line : beside.lines()) log.beside(line);
            byte[] kept = ascii(log.end());
            out.write(ascii("log " + kept.length + "\n"));
            out.write(kept);
            out.flush();
            if (!line(in).equals("bye")) throw new IOException("the peer did not take the log");
            return log.summary();
        } finally {
            over = true;
            for (Socket stream : streams) if (stream != null) stream.close();
            for (Thread thread : threads) thread.interrupt();
        }
    }

    private static Socket connect(InetSocketAddress to) throws IOException {
        Socket socket = new Socket();
        try {
            socket.setTcpNoDelay(true); // each write is a packet of its own where it fits one
            socket.connect(to, 10_000);
            return socket;
        } catch (IOException e) {
            socket.close();
            throw e;
        }
    }

    /** TLS 1.3 over `socket` with the one certificate the peer named on its first line, and no other. */
    private Socket tls(Socket socket, String certificate) throws IOException, GeneralSecurityException {
        X509TrustManager pinned = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String how) throws CertificateException {
                throw new CertificateException("no client is trusted");
            }

            @Override public void checkServerTrusted(X509Certificate[] chain, String how) throws CertificateException {
                if (chain.length < 1 || !hex(chain[0].getEncoded()).equals(certificate)) throw new CertificateException("not the peer's certificate");
            }

            @Override public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };
        SSLContext context = SSLContext.getInstance("TLSv1.3");
        context.init(null, new TrustManager[] {pinned}, null);
        javax.net.ssl.SSLSocket over = (javax.net.ssl.SSLSocket) context.getSocketFactory().createSocket(socket, peer.getAddress().getHostAddress(), peer.getPort() + 3, true);
        over.setEnabledProtocols(new String[] {"TLSv1.3"});
        over.startHandshake();
        return over;
    }

    /** Tells the peer where the session's datagrams come from, until it answers. */
    private static void greet(DatagramSocket socket) throws IOException {
        socket.setSoTimeout(250);
        byte[] hello = {'H'}, answer = new byte[16];
        for (int i = 0; i < 40; i++) {
            socket.send(new DatagramPacket(hello, 1));
            try {
                DatagramPacket back = new DatagramPacket(answer, answer.length);
                socket.receive(back);
                if (back.getLength() == 1 && answer[0] == 'h') return;
            } catch (SocketTimeoutException e) {
                // Lost, or the peer is not up yet: again.
            }
        }
        throw new IOException("no answer on the datagrams' port");
    }

    /** The sizes of a session's two marks come from its plan's hash, so that no other session in one trace has both. */
    static int markSize(String planSha256, int at) {
        return 100 + Integer.parseInt(planSha256.substring(at, at + 4), 16) % 1000;
    }

    /** A datagram a quarter second before the session's own time, and one after it: where the log and a trace meet. */
    private void mark(DatagramSocket socket, long start, long at, int size) throws IOException, InterruptedException {
        ShapesLabPacer.waitUntil(clock, at);
        byte[] bytes = new byte[size];
        Arrays.fill(bytes, (byte) 'M');
        long now = (clock.nanos() - start) / 1000;
        socket.send(new DatagramPacket(bytes, size));
        log.mark(now, size);
    }

    private static void send(DatagramSocket datagrams, OutputStream stream, int size) throws IOException {
        byte[] bytes = new byte[size];
        Arrays.fill(bytes, (byte) 'D');
        if (stream == null) {
            datagrams.send(new DatagramPacket(bytes, size));
        } else {
            stream.write(bytes);
            stream.flush();
        }
    }

    /** Counts what comes in datagrams, and gives the plan's answers. A greeting's late answer is one byte, and no frame. */
    private void receive(DatagramSocket socket, ShapesLabPlan plan, long start) {
        byte[] buffer = new byte[2048];
        long n = 0;
        while (!over) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                socket.receive(packet);
                if (buffer[0] != 'D') continue;
                count('u', packet.getLength());
                if (plan.replyEvery > 0 && ++n % plan.replyEvery == 0) {
                    long now = (clock.nanos() - start) / 1000;
                    try {
                        send(socket, null, plan.replySize);
                        log.reply(now, 'u', plan.replySize);
                    } catch (IOException e) {
                        if (!over) log.refused(now, 'u', e);
                    }
                }
            } catch (SocketTimeoutException e) {
                // Nothing in this quarter second.
            } catch (IOException e) {
                if (socket.isClosed()) return;
            }
        }
    }

    private void drop(InputStream from, char channel) {
        byte[] buffer = new byte[16384];
        try {
            for (int n; (n = from.read(buffer)) >= 0; ) count(channel, n);
        } catch (IOException e) {
            // The connection's end, the session's own or the peer's: the counts are in the log either way.
        }
    }

    private void count(char channel, int bytes) {
        if (over) return;
        int at = 2 * ShapesLabPlan.CHANNELS.indexOf(channel);
        counts[at].incrementAndGet();
        counts[at + 1].addAndGet(bytes);
    }

    private Thread player(ShapesLabPlan plan, char channel, long start, ShapesLabPacer.Out out) {
        Thread thread = new Thread(() -> {
            try {
                ShapesLabPacer.play(plan, channel, clock, start, out, log);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "shapes-out-" + channel);
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
        return thread;
    }

    private static Thread reader(Runnable work) {
        Thread thread = new Thread(work, "shapes-in");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder text = new StringBuilder();
        for (int b; (b = in.read()) != '\n'; text.append((char) b)) {
            if (b < 0 || text.length() > 300) throw new EOFException("the peer's line was cut");
        }
        return text.toString();
    }

    private static byte[] whole(InputStream in, int length) throws IOException {
        if (length > LARGEST_PLAN) throw new IOException("a plan too large");
        byte[] bytes = new byte[length];
        for (int at = 0, n; at < length; at += n) {
            if ((n = in.read(bytes, at, length - at)) < 0) throw new EOFException("the plan was cut");
        }
        return bytes;
    }

    static String hex(byte[] of) {
        try {
            StringBuilder text = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(of)) text.append(Character.forDigit(b >> 4 & 15, 16)).append(Character.forDigit(b & 15, 16));
            return text.toString();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
