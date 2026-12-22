package org.visadahyu.lab.bytefixture;

import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * An app that goes on moving bytes, as an app on a phone does while Android counts and while the tunnel is replaced, until
 * it is told to stop ({@link #halt}) or its time is over:
 *
 * - {@code stream-down}, {@code stream-up}: one TCP connection, {@code pace} bytes a second at most; when it breaks, the
 *   next one at once;
 * - {@code datagrams}: a UDP datagram each {@code every} microseconds, its way out asked anew before each;
 * - {@code flood}: UDP datagrams as fast as they go, on one socket: more than the tunnel's queue holds.
 *
 * Which way bytes leave is told by the local address Android gives the app's socket once it is connected: that of the VPN's
 * interface ("inside") or another's ("direct"); "none" where Android gives it no network, as "Block connections without
 * VPN" does. The word goes to the lab's server with the bytes, which counts them by it.
 */
final class ByteStream {
    private static final Set<String> HALTED = ConcurrentHashMap.newKeySet();
    private final InetSocketAddress server;
    private final String run;
    private final String name;
    private final int pace;
    private final int every;
    private final String head;
    private final Map<InetAddress, String> known = new HashMap<>();
    private long deadline;
    private long inside;
    private long direct;
    private long none;
    private long longest;
    private int turns;
    private String way;

    ByteStream(String server, String run, String name, int pace, int every, String head) {
        this.server = ByteTraffic.address(server);
        this.run = run;
        this.name = name;
        this.pace = pace;
        this.every = every;
        this.head = head;
    }

    /** Ends the operation that goes on in the case {@code name} of the run {@code run}. */
    static void halt(String run, String name) {
        HALTED.add(run + " " + name);
    }

    void move(String op, long most, ByteWork.Moved moved) throws Exception {
        deadline = SystemClock.elapsedRealtime() + most;
        switch (op) {
            case "datagrams": datagrams(moved); break;
            case "flood": flood(moved); break;
            default: streams(op.equals("stream-down"), moved);
        }
        moved.more = " inside=" + inside + " direct=" + direct + " none=" + none + " turns=" + turns + " longest=" + longest;
    }

    private boolean going() {
        return !HALTED.contains(run + " " + name) && SystemClock.elapsedRealtime() < deadline;
    }

    /** Where a socket with the local address {@code from} sends; each change of it is a line of the log. */
    private String way(InetAddress from) {
        String now = from == null || from.isAnyLocalAddress() ? "none" : known.get(from);
        if (now == null) {
            try {
                NetworkInterface of = NetworkInterface.getByInetAddress(from);
                // An interface that is gone already is asked for again with the next socket.
                now = of == null ? "none" : of.getName().startsWith("tun") ? "inside" : "direct";
                if (of != null) known.put(from, now);
            } catch (IOException e) {
                now = "none";
            }
        }
        if (!now.equals(way)) {
            if (way != null) {
                turns++;
                ByteWork.out(head + " kind=turn at=" + System.currentTimeMillis() + " from=" + way + " to=" + now);
            }
            way = now;
        }
        return now;
    }

    private void count(String to, long bytes, ByteWork.Moved moved) {
        moved.bytes += bytes;
        if (to.equals("inside")) inside += bytes; else direct += bytes;
    }

    private void streams(boolean down, ByteWork.Moved moved) {
        byte[] buffer = new byte[16 * 1024];
        new java.util.Random(4).nextBytes(buffer);
        while (going()) {
            try (Socket socket = new Socket()) {
                socket.setSoTimeout(3_000);
                socket.connect(server, 3_000);
                String to = way(socket.getLocalAddress());
                if (to.equals("none")) throw new IOException("no-way");
                OutputStream out = socket.getOutputStream();
                out.write(((down ? "stream-down " : "stream-up ") + name + " " + to + " " + pace + "\n")
                        .getBytes(StandardCharsets.US_ASCII));
                InputStream in = socket.getInputStream();
                long begun = SystemClock.elapsedRealtime();
                long bytes = 0;
                while (going()) {
                    int n = buffer.length;
                    if (down) {
                        n = in.read(buffer);
                        if (n < 0) break;
                    } else {
                        out.write(buffer);
                        long ahead = pace <= 0 ? 0 : (bytes + n) * 1_000 / pace - (SystemClock.elapsedRealtime() - begun);
                        if (ahead > 0) SystemClock.sleep(ahead);
                    }
                    bytes += n;
                    count(to, n, moved);
                }
            } catch (IOException e) {
                // Broken, or no way out: the next one at once, a moment later where not even that can be asked.
                none++;
                SystemClock.sleep(2);
            }
        }
    }

    /** A UDP socket connected to the server, which sends nothing: Android gives it its way out now. For both families, as Java's. */
    private FileDescriptor connected() throws ErrnoException, IOException {
        FileDescriptor socket = Os.socket(OsConstants.AF_INET6, OsConstants.SOCK_DGRAM, 0);
        try {
            Os.connect(socket, server.getAddress(), server.getPort());
            return socket;
        } catch (ErrnoException | IOException e) {
            Os.close(socket);
            throw e;
        }
    }

    private String way(FileDescriptor socket) throws ErrnoException {
        return way(((InetSocketAddress) Os.getsockname(socket)).getAddress());
    }

    private byte[] frame(String to) {
        byte[] frame = new byte[ByteTraffic.DATAGRAM];
        Arrays.fill(frame, (byte) '.');
        byte[] mark = ("stream " + name + " " + to + " ").getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(mark, 0, frame, 0, mark.length);
        return frame;
    }

    private void datagrams(ByteWork.Moved moved) throws Exception {
        FileDescriptor socket = null;
        String to = "none";
        byte[] frame = null;
        long last = 0;
        while (going()) {
            long now = System.nanoTime();
            if (last != 0) longest = Math.max(longest, (now - last) / 1_000_000);
            long wait = last == 0 ? 0 : every * 1_000 - (now - last);
            if (wait > 0) Thread.sleep(wait / 1_000_000, (int) (wait % 1_000_000));
            last = System.nanoTime();
            FileDescriptor probe = null;
            String found;
            try {
                probe = connected();
                found = way(probe);
            } catch (ErrnoException | IOException e) {
                found = way((InetAddress) null);
            }
            if (found.equals("none")) {
                if (probe != null) Os.close(probe);
                none++;
                continue;
            }
            // The flow goes on with the socket it has while its way out is the same, as an app's does.
            if (socket == null || !found.equals(to)) {
                if (socket != null) Os.close(socket);
                socket = probe;
                to = found;
                frame = frame(to);
            } else {
                Os.close(probe);
            }
            try {
                Os.write(socket, frame, 0, frame.length);
                moved.datagrams++;
                count(to, frame.length, moved);
            } catch (ErrnoException | IOException e) {
                // The old VPN's network is gone, and the new one gave the same address: a new socket.
                none++;
                Os.close(socket);
                socket = null;
            }
        }
        if (socket != null) Os.close(socket);
        told();
    }

    private void flood(ByteWork.Moved moved) throws Exception {
        FileDescriptor socket = connected();
        try {
            String to = way(socket);
            if (to.equals("none")) throw new IOException("no-way");
            byte[] frame = frame(to);
            while (going()) {
                try {
                    Os.write(socket, frame, 0, frame.length);
                    moved.datagrams++;
                    count(to, frame.length, moved);
                } catch (ErrnoException e) {
                    none++;
                }
            }
        } finally {
            Os.close(socket);
        }
        told();
    }

    /** Has the server log what came of the case's datagrams, and waits until it says so. */
    private void told() throws Exception {
        byte[] over = ("over " + name).getBytes(StandardCharsets.US_ASCII);
        for (int i = 0; i < 10; i++) {
            SystemClock.sleep(300);
            try (DatagramSocket socket = new DatagramSocket()) {
                socket.setSoTimeout(2_000);
                socket.connect(server);
                socket.send(new DatagramPacket(over, over.length));
                socket.receive(new DatagramPacket(new byte[64], 64));
                return;
            } catch (SocketTimeoutException e) {
                // Asked again.
            } catch (IOException e) {
                // No way out at this moment: asked again.
            }
        }
        throw new IOException("no-answer-to-over");
    }
}
