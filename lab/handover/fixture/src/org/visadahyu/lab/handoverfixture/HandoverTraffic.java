package org.visadahyu.lab.handoverfixture;

import android.content.Context;
import android.net.DnsResolver;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One case's traffic, each kind on threads of its own until the case is halted:
 *
 * - {@code tcp-new}: a new TCP connection after another, each of which sends its mark once it is made;
 * - {@code udp-new}: a new UDP socket every 2 ms, which says the way out it is given and sends a datagram; it is closed a second
 *   later, as an app that waits for an answer closes it, not at once: Android tells whose a datagram is by who holds the port
 *   when it is asked, which may be another app by then (ADR 0044, "Whose a datagram is");
 * - {@code name-c}: names asked through the C library's getaddrinfo, which Java's InetAddress calls, each on a thread of its
 *   own, so that one goes out all along also where answers take seconds;
 * - {@code name-api}: names asked through Android's own DnsResolver;
 * - {@code tcp-open}, {@code udp-open}: marks sent every 4 ms on one connection, and from one connected UDP socket, opened
 *   before and kept for as long as they work;
 * - {@code down}: one download after another ({@link #down}), of bytes that the lab's server marks.
 *
 * A mark says the run, the case, the kind, its number, the way and the socket's own port, so that the emulator's capture of what
 * left the virtual phone tells by itself what each packet was, and whether the app sent it itself or Advanced did for it: a
 * socket opened while there was no tunnel keeps its address, and Android sends it through the tunnel once there is one. While the app is without the VPN these four slow down, more so after a second
 * ({@link #pause}): a long stretch would else open tens of thousands of sockets on the emulator's host. The way is told by the
 * local address that Android gave the socket: the VPN interface's ("inside"), another's ("direct"), or none ("none"), as where
 * Android blocks connections without a VPN.
 *
 * Asked for a gap (run.sh does so on Android 10), the first four leave at least that many milliseconds between two sends of a
 * thread inside the VPN. What is watched is watched as closely: the way a new UDP socket gets is still asked every 2 ms, and
 * as soon as it is not the VPN's, each thread sends.
 *
 * Told to rest ({@link #rest}), every kind stops sending and keeps what it has open, as an app does that waits for nothing; the way
 * a new UDP socket gets is asked on, which sends nothing.
 */
final class HandoverTraffic {
    private static final String TAG = "HandoverFixture";
    private static final Map<String, HandoverTraffic> RUNNING = new ConcurrentHashMap<>();
    private static final Map<InetAddress, String> KNOWN = new ConcurrentHashMap<>();
    private static final Executor SAME_THREAD = Runnable::run;
    /** How long a new UDP socket stays open after its datagram. */
    private static final long KEPT_MS = 1_000;
    private static final int TCP_THREADS = 3;
    /** Lookups of a kind that may wait for their answer at once: Android's resolver takes 256 of an app's. */
    private static final int WAITING = 96;
    /** How many connections and lookups {@link #ask} asks, and DNS's word for a name that does not exist (RFC 1035). */
    private static final int ASKED = 5;
    private static final int NO_SUCH_NAME = 3;
    /** No case is meant to go on for longer: one never halted ends. The longest waits for the network part's own five minutes. */
    private static final long MOST_MS = 1_200_000;

    private final InetSocketAddress server;
    private final String run;
    private final String name;
    private final String head;
    /** The least milliseconds between two sends of a thread inside the VPN; 0 leaves each kind its own pace. */
    private final int gap;
    private final long until = SystemClock.elapsedRealtime() + MOST_MS;
    private volatile boolean halted;
    /** The connection that {@code tcp-open} writes into now. */
    private volatile Socket open;
    private volatile boolean resting;
    /** Since when, by the time since boot, the app has been without the VPN, as {@code udp-new} last found; 0 inside it. */
    private volatile long outside;

    private HandoverTraffic(InetSocketAddress server, String run, String name, String head, int gap) {
        this.server = server;
        this.run = run;
        this.name = name;
        this.head = head;
        this.gap = gap;
    }

    static void out(String line) {
        Log.i(TAG, line);
    }

    static void start(Context context, String run, String name, String server, String[] kinds, int gap) {
        String head = "run=" + run + " case=" + name + " pkg=" + context.getPackageName();
        HandoverTraffic traffic = new HandoverTraffic(address(server), run, name, head, gap);
        HandoverTraffic before = RUNNING.put(name, traffic);
        if (before != null) before.halted = true;
        out(head + " kind=begin at=" + System.currentTimeMillis() + " gap=" + gap);
        for (String kind : kinds) traffic.begin(kind);
    }

    /**
     * Whether what comes from the network reaches the app: connections the server answers, and lookups that come back with
     * an answer, "no such name" being one, where "server failure" and silence are none. One line says how many of each.
     */
    static void ask(Context context, String run, String name, String server) {
        InetSocketAddress at = address(server);
        String head = "run=" + run + " case=" + name + " pkg=" + context.getPackageName();
        Thread thread = new Thread(() -> {
            StringBuilder rcodes = new StringBuilder();
            AtomicLong names = new AtomicLong();
            CountDownLatch waiting = new CountDownLatch(ASKED);
            for (int i = 0; i < ASKED; i++) {
                String question = "q" + i + "-" + System.currentTimeMillis() + "." + name + "." + run + ".handover.invalid";
                DnsResolver.getInstance().rawQuery(null, question, DnsResolver.CLASS_IN, DnsResolver.TYPE_A,
                        DnsResolver.FLAG_NO_CACHE_LOOKUP, SAME_THREAD, null, new DnsResolver.Callback<byte[]>() {
                            @Override
                            public void onAnswer(byte[] answer, int rcode) {
                                told(rcode);
                            }

                            @Override
                            public void onError(DnsResolver.DnsException error) {
                                told(-1);
                            }

                            private void told(int rcode) {
                                synchronized (rcodes) {
                                    rcodes.append(rcodes.length() == 0 ? "" : ",").append(rcode);
                                }
                                if (rcode == 0 || rcode == NO_SUCH_NAME) names.incrementAndGet();
                                waiting.countDown();
                            }
                        });
            }
            int connections = 0;
            for (int i = 0; i < ASKED; i++) {
                try (Socket socket = new Socket()) {
                    socket.connect(at, 3_000);
                    socket.setSoTimeout(3_000);
                    socket.getOutputStream().write("answer?".getBytes(StandardCharsets.US_ASCII));
                    if (socket.getInputStream().read() == 'y') connections++;
                } catch (IOException e) {
                    // Not answered.
                }
            }
            try {
                waiting.await(15, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            synchronized (rcodes) {
                out(head + " kind=answers asked=" + ASKED + " connections=" + connections + " lookups=" + names.get() + " rcodes="
                        + (rcodes.length() == 0 ? "none" : rcodes) + " at=" + System.currentTimeMillis());
            }
        }, "ask");
        thread.setDaemon(true);
        thread.start();
    }

    static void halt(String name) {
        HandoverTraffic traffic = RUNNING.remove(name);
        if (traffic == null) return;
        traffic.halted = true;
        // A write into a connection that nobody answers any more waits for minutes, and its case would never say what it did (run
        // 51351879651, Android 12): closed from here, it ends. Not on the main thread, whose sockets Android refuses.
        Socket open = traffic.open;
        if (open != null) new Thread(() -> {
            try {
                open.close();
            } catch (IOException e) {
                // It is gone already.
            }
        }).start();
    }

    /** The case's traffic rests, or goes on again. */
    static void rest(String name, boolean rests) {
        HandoverTraffic traffic = RUNNING.get(name);
        if (traffic == null) return;
        traffic.resting = rests;
        out("run=" + traffic.run + " case=" + name + " kind=" + (rests ? "rests" : "resumes") + " at=" + System.currentTimeMillis());
    }

    /** The lab's server must be the emulator's host: no case can send to a host outside the lab. */
    static InetSocketAddress address(String server) {
        String[] parts = server == null ? new String[0] : server.split(":");
        if (parts.length != 2 || !parts[0].equals("10.0.2.2")) throw new IllegalArgumentException("server-outside-the-lab");
        int port = Integer.parseInt(parts[1]);
        if (port < 1024 || port > 65535) throw new IllegalArgumentException("port-outside-the-lab");
        return new InetSocketAddress(parts[0], port);
    }

    private boolean over() {
        return halted || SystemClock.elapsedRealtime() >= until;
    }

    /** Whether the case goes on; while its traffic rests, once it no longer does. */
    private boolean going() {
        while (resting && !over()) SystemClock.sleep(20);
        return !over();
    }

    /**
     * Waits {@code inside} ms in the VPN, or the gap where that is longer and the app stays in it; without the VPN 20 ms in the
     * first second, and 200 ms after it.
     */
    private void pause(int inside) {
        long now = SystemClock.elapsedRealtime();
        long since = outside;
        if (since != 0) {
            SystemClock.sleep(now - since < 1_000 ? 20 : 200);
            return;
        }
        long end = now + gap;
        do {
            SystemClock.sleep(inside);
        } while (outside == 0 && going() && SystemClock.elapsedRealtime() < end);
    }

    /** What one kind did, over all its threads; its line comes when the last of them ends. */
    private final class Sum {
        final String kind;
        final AtomicLong number = new AtomicLong();
        /** Of those tried, how many began in the VPN: the new flows that the tunnel was handed. */
        final AtomicLong within = new AtomicLong();
        final AtomicLong inside = new AtomicLong();
        final AtomicLong direct = new AtomicLong();
        final AtomicLong none = new AtomicLong();
        final AtomicLong opened = new AtomicLong();
        final AtomicLong bytes = new AtomicLong();
        final AtomicLong threads = new AtomicLong();

        Sum(String kind) {
            this.kind = kind;
        }

        long next() {
            if (outside == 0) within.incrementAndGet();
            return number.incrementAndGet();
        }

        void sent(String way) {
            (way.equals("inside") ? inside : way.equals("direct") ? direct : none).incrementAndGet();
        }

        void told() {
            out(head + " kind=" + kind + " total tried=" + number.get() + " within=" + within.get() + " inside=" + inside.get() + " direct=" + direct.get()
                    + " none=" + none.get() + " opened=" + opened.get() + " bytes=" + bytes.get() + " at=" + System.currentTimeMillis());
        }
    }

    private interface Work {
        void run(Sum sum) throws Exception;
    }

    private void begin(String kind) {
        switch (kind) {
            case "tcp-new": begin(kind, TCP_THREADS, this::tcpNew); break;
            case "udp-new": begin(kind, 1, this::udpNew); break;
            case "name-c": begin(kind, 1, this::nameC); break;
            case "name-api": begin(kind, 1, this::nameApi); break;
            case "tcp-open": begin(kind, 1, this::tcpOpen); break;
            case "udp-open": begin(kind, 1, this::udpOpen); break;
            case "down": begin(kind, 1, this::down); break;
            default: throw new IllegalArgumentException("no-kind-" + kind);
        }
    }

    private void begin(String kind, int threads, Work work) {
        Sum sum = new Sum(kind);
        sum.threads.set(threads);
        for (int i = 0; i < threads; i++) {
            Thread thread = new Thread(() -> {
                try {
                    work.run(sum);
                } catch (Exception e) {
                    out(head + " kind=" + kind + " ended error=" + e.getClass().getSimpleName());
                }
                if (sum.threads.decrementAndGet() == 0) sum.told();
            }, kind);
            thread.setDaemon(true);
            thread.start();
        }
    }

    private byte[] mark(String kind, long number, String way, int port) {
        return ("handover/" + run + "/" + name + "/" + kind + "/" + number + "/" + way + "/" + port + ";").getBytes(StandardCharsets.US_ASCII);
    }

    private static int port(FileDescriptor socket) throws ErrnoException {
        return ((InetSocketAddress) Os.getsockname(socket)).getPort();
    }

    private String question(char how, long number) {
        return how + "" + number + "." + name + "." + run + ".handover.invalid";
    }

    private static String way(InetAddress from) {
        if (from == null || from.isAnyLocalAddress()) return "none";
        String known = KNOWN.get(from);
        if (known != null) return known;
        try {
            NetworkInterface of = NetworkInterface.getByInetAddress(from);
            // An interface that is gone already is asked for again with the next socket.
            if (of == null) return "none";
            String way = of.getName().startsWith("tun") ? "inside" : "direct";
            KNOWN.put(from, way);
            return way;
        } catch (IOException e) {
            return "none";
        }
    }

    private void tcpNew(Sum sum) {
        while (going()) {
            long number = sum.next();
            try (Socket socket = new Socket()) {
                socket.connect(server, 400);
                String way = way(socket.getLocalAddress());
                sum.sent(way);
                socket.getOutputStream().write(mark(sum.kind, number, way, socket.getLocalPort()));
            } catch (IOException e) {
                sum.none.incrementAndGet();
            }
            pause(3);
        }
    }

    /** A UDP socket connected to the server: Android gives it its way out now. */
    private FileDescriptor connected() throws ErrnoException, IOException {
        FileDescriptor socket = Os.socket(OsConstants.AF_INET, OsConstants.SOCK_DGRAM, 0);
        try {
            Os.connect(socket, server.getAddress(), server.getPort());
            return socket;
        } catch (ErrnoException | IOException e) {
            Os.close(socket);
            throw e;
        }
    }

    private static String way(FileDescriptor socket) throws ErrnoException {
        return way(((InetSocketAddress) Os.getsockname(socket)).getAddress());
    }

    /**
     * Each change of the way a new socket gets is a line, with its time: how long the app was without the VPN. The way is
     * asked every 2 ms, which sends nothing; in the VPN each socket sends too, or one in each gap, without it the first and then
     * as {@link #pause}.
     */
    private void udpNew(Sum sum) throws Exception {
        String last = null;
        long sent = 0;
        ArrayDeque<FileDescriptor> kept = new ArrayDeque<>();
        ArrayDeque<Long> since = new ArrayDeque<>();
        while (!over()) {
            while (!since.isEmpty() && SystemClock.elapsedRealtime() - since.peek() >= KEPT_MS) {
                since.remove();
                Os.close(kept.remove());
            }
            String way = "none";
            FileDescriptor socket = null;
            try {
                socket = connected();
                way = way(socket);
                long now = SystemClock.elapsedRealtime();
                if (!way.equals(last)) sent = 0;
                if (!resting && now - sent >= (way.equals("inside") ? gap : outside != 0 && now - outside >= 1_000 ? 200 : 20)) {
                    byte[] mark = mark(sum.kind, sum.next(), way, port(socket));
                    Os.write(socket, mark, 0, mark.length);
                    sum.sent(way);
                    sent = now;
                    kept.add(socket);
                    since.add(now);
                    socket = null;
                }
            } catch (ErrnoException | IOException e) {
                // Refused: the way it had, or none, is what is told.
                sum.none.incrementAndGet();
            } finally {
                if (socket != null) Os.close(socket);
            }
            if (way.equals("inside")) {
                outside = 0;
            } else if (outside == 0) {
                outside = SystemClock.elapsedRealtime();
            }
            if (!way.equals(last)) {
                out(head + " kind=turn at=" + System.currentTimeMillis() + " from=" + (last == null ? "start" : last) + " to=" + way);
                last = way;
            }
            Thread.sleep(2);
        }
        for (FileDescriptor socket : kept) Os.close(socket);
    }

    private void nameC(Sum sum) {
        Semaphore waiting = new Semaphore(WAITING);
        ExecutorService threads = Executors.newCachedThreadPool();
        while (going()) {
            if (waiting.tryAcquire()) {
                String question = question('c', sum.next());
                threads.execute(() -> {
                    try {
                        InetAddress.getAllByName(question);
                    } catch (IOException e) {
                        sum.none.incrementAndGet();
                    } finally {
                        waiting.release();
                    }
                });
            }
            pause(8);
        }
        threads.shutdown();
    }

    private void nameApi(Sum sum) throws Exception {
        Semaphore waiting = new Semaphore(WAITING);
        DnsResolver.Callback<List<InetAddress>> answered = new DnsResolver.Callback<List<InetAddress>>() {
            @Override
            public void onAnswer(List<InetAddress> answer, int rcode) {
                waiting.release();
            }

            @Override
            public void onError(DnsResolver.DnsException error) {
                sum.none.incrementAndGet();
                waiting.release();
            }
        };
        while (going()) {
            if (waiting.tryAcquire()) {
                DnsResolver.getInstance().query(null, question('a', sum.next()), DnsResolver.TYPE_A,
                        DnsResolver.FLAG_NO_CACHE_LOOKUP, SAME_THREAD, null, answered);
            }
            pause(5);
        }
    }

    private void tcpOpen(Sum sum) {
        while (going()) {
            try (Socket socket = new Socket()) {
                open = socket;
                socket.setTcpNoDelay(true);
                socket.connect(server, 1_000);
                String way = way(socket.getLocalAddress());
                sum.opened.incrementAndGet();
                out(head + " kind=opened at=" + System.currentTimeMillis() + " of=tcp-open way=" + way);
                while (going()) {
                    socket.getOutputStream().write(mark(sum.kind, sum.next(), way, socket.getLocalPort()));
                    sum.sent(way);
                    SystemClock.sleep(4);
                }
            } catch (IOException e) {
                // Broken, or no way out: the next one at once.
                sum.none.incrementAndGet();
                SystemClock.sleep(4);
            }
        }
    }

    /**
     * Downloads in the VPN for as long as the case goes on, each read as its bytes come. Where one ends, or no byte comes for a
     * second and a half, the next is asked for; one that finds itself outside the VPN is given up at once, since there the server has none
     * (run.sh). A line says of each when its first and its last bytes came, and how many.
     */
    private void down(Sum sum) {
        byte[] buffer = new byte[64 * 1024];
        for (; going(); SystemClock.sleep(100)) {
            long first = 0, last = 0, read = 0;
            sum.next();
            try (Socket socket = new Socket()) {
                socket.connect(server, 1_000);
                String way = way(socket.getLocalAddress());
                sum.sent(way);
                if (!way.equals("inside")) continue;
                socket.setSoTimeout(1_500);
                socket.getOutputStream().write(("download?" + run + "/" + name + ";").getBytes(StandardCharsets.US_ASCII));
                InputStream in = socket.getInputStream();
                for (int n; going() && (n = in.read(buffer)) > 0; read += n) {
                    last = System.currentTimeMillis();
                    if (read > 0) continue;
                    first = last;
                    sum.opened.incrementAndGet();
                    out(head + " kind=opened at=" + first + " of=down way=" + way);
                }
            } catch (IOException e) {
                // Broken off, refused or silent: the next one.
                sum.none.incrementAndGet();
            }
            if (read == 0) continue;
            sum.bytes.addAndGet(read);
            out(head + " kind=downloaded from=" + first + " to=" + last + " bytes=" + read);
        }
    }

    private void udpOpen(Sum sum) throws Exception {
        while (going()) {
            FileDescriptor socket = null;
            try {
                socket = connected();
                String way = way(socket);
                sum.opened.incrementAndGet();
                out(head + " kind=opened at=" + System.currentTimeMillis() + " of=udp-open way=" + way);
                while (going()) {
                    byte[] mark = mark(sum.kind, sum.next(), way, port(socket));
                    Os.write(socket, mark, 0, mark.length);
                    sum.sent(way);
                    Thread.sleep(4);
                }
            } catch (ErrnoException | IOException e) {
                sum.none.incrementAndGet();
                Thread.sleep(4);
            } finally {
                if (socket != null) Os.close(socket);
            }
        }
    }
}
