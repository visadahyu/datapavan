package org.visadahyu.datapavan.workload;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Does what the extras ask, in this app's own process and so under its own UID, then finishes:
 * "name" is looked up through Android's resolver, "tcp" (host:port) gets an HTTP request for /ping,
 * "udp" (host:port) gets a datagram and waits for its echo, and "stun" (first,second:port) resolves two
 * names, then sends a STUN Binding request to each on one port back to back, from one socket, sending each
 * again as a STUN client does until it is answered, and waits for both responses, each from the name's own
 * address with its own transaction ID (ADR 0044, unit 9b). Each result is one line of logcat under the tag
 * DatapavanWorkload, and "done" ends them. "names" (by commas) looks each of its names up in order, one after
 * the other in this one process, and logs each as "name" does: the DNS check's speed budget (scripts/verify-dns.sh,
 * step 3b) times a way over many lookups without starting the app for each.
 *
 * For W5's live view (ADR 0046, scripts/verify-activity.sh): "background" (host:port,seconds,bytes) opens a
 * connection that sends while this screen shows, and then in the background from {@link SendJob}, and the
 * screen stays three seconds and a half; "stay" (seconds) with "udp-every" (host:port) keeps the screen up that long,
 * sending a datagram of 300 bytes each second; "service" (host:port,seconds,bytes) starts
 * {@link NoticeService}, a foreground service with its notification, and the screen leaves at once. Their
 * lines begin with the app's package name, as several copies of it run side by side.
 *
 * <p>The extras are done once, at the screen's first creation. A screen that Android creates again for a change of
 * its configuration, with the state it saved, does nothing more: the first creation's threads go on and finish it, as
 * the screen's record is the same. On CI run 50500354366 (Android 14) Android relaunched this screen a second after its
 * start for new asset paths (a relaunch with 0x80000000, CONFIG_ASSETS_PATHS, as its overlay manager took the apps just
 * installed), the extras were done twice, and the app sent its background bytes twice on two connections. A screen that
 * was already finishing has no state saved: AOSP's ActivityThread.callActivityOnStop saves none for it. So the start's
 * intent, which a relaunch hands to the new screen as the old one held it, carries a mark of its own ({@link #BEGUN}): on
 * CI run 51393811789 (Android 14) the app of the foreground service, whose screen finishes at once, was relaunched 0.45 s
 * after its start and began its service twice.
 *
 * <p>For option B's lab (ADR 0058, point 9; lab/android10-dns/b-run.sh): "fetch" (names by commas, then :port) times
 * each name in turn, "fetch-repeat" times over (1), "fetch-gap" ms apart (0), the first "fetch-wait" ms after this screen
 * was made: at once by default (0), while Android still starts the app and draws it; a wait logs "fetch-waited MS", as long
 * as it was. Each part is timed: its lookup through Android's resolver, its TCP connection (at most "fetch-timeout" ms,
 * 8000), its first byte back after an HTTP request for "fetch-path" (/ping), and the whole to the answer's end. Each try is
 * one line, "fetch N NAME PORT ADDRESS
 * RESOLVE-MS CONNECT-MS FIRST-BYTE-MS TOTAL-MS OUTCOME AT-MS LAST-LINE", "-" for a part not reached, OUTCOME "ok" or
 * where it failed ("resolve:", "connect:", "read:" and the exception's class), AT-MS the try's start on the boot clock
 * (SystemClock.elapsedRealtime), LAST-LINE the answer's last line, or for a path "/bytes/N" (a download of N bytes)
 * "bytes" and how many came, also where it failed on the way. "udp-pair" (first,second:port) sends a datagram to
 * each of two names from one socket, again each 500 ms until answered, up to 10 times, and logs "udp-pair TARGET got
 * N" with how many echoes came back from the name's own address: two names of one address meet option B's direct UDP
 * collision. "own-dns" (name@server) is a lookup of the app's own, as a browser's built-in DNS client makes one: an A
 * question from a socket of the app's to the server's port 53, never through Android's resolver, so that on Android 10
 * too Android names the app for it. It is done before "fetch", and logs "own-dns NAME ADDRESS", ADDRESS "none" for an
 * answer without one.
 *
 * <p>For ADR 0072 (scripts/verify-wireguard-import.sh): "document" (a file in Base64) puts a file in this app's place on Android's
 * documents screen ({@link WorkDocuments}), and "document-there" logs whether it is still there.
 */
public final class WorkActivity extends Activity {
    static final String TAG = "DatapavanWorkload";

    /** The mark on a start's intent that its extras have been begun. */
    private static final String BEGUN = "begun";

    /** When this screen last stopped being visible, in milliseconds since 1970; 0 while it has not. */
    static volatile long stoppedAt;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String name = getIntent().getStringExtra("name");
        String names = getIntent().getStringExtra("names");
        String tcp = getIntent().getStringExtra("tcp");
        String udp = getIntent().getStringExtra("udp");
        String stun = getIntent().getStringExtra("stun");
        String background = getIntent().getStringExtra("background");
        String stay = getIntent().getStringExtra("stay");
        String udpEvery = getIntent().getStringExtra("udp-every");
        String service = getIntent().getStringExtra("service");
        String fetch = getIntent().getStringExtra("fetch");
        String udpPair = getIntent().getStringExtra("udp-pair");
        String ownDns = getIntent().getStringExtra("own-dns");
        int fetchRepeat = getIntent().getIntExtra("fetch-repeat", 1);
        int fetchGap = getIntent().getIntExtra("fetch-gap", 0);
        int fetchWait = getIntent().getIntExtra("fetch-wait", 0);
        int fetchTimeout = getIntent().getIntExtra("fetch-timeout", 8000);
        String fetchPath = getIntent().getStringExtra("fetch-path");
        String document = getIntent().getStringExtra("document");
        boolean documentThere = getIntent().getBooleanExtra("document-there", false);
        // Visible again, also after a relaunch, whose stop of the screen before was no leaving.
        stoppedAt = 0;
        if (state != null || getIntent().getBooleanExtra(BEGUN, false)) {
            Log.i(TAG, getPackageName() + " created again, the extras not done again" + (state == null ? ", no state saved" : ""));
            return;
        }
        getIntent().putExtra(BEGUN, true);
        long made = android.os.SystemClock.elapsedRealtime();
        if (background != null) SendJob.begin(this, background);
        if (service != null) {
            startForegroundService(new android.content.Intent(this, NoticeService.class).putExtra("service", service));
        }
        new Thread(() -> {
            if (document != null) WorkDocuments.keep(this, document);
            if (documentThere) WorkDocuments.say(this);
            if (name != null) resolve(name);
            if (names != null) {
                for (String each : names.split(",")) {
                    if (!each.isEmpty()) resolve(each);
                }
            }
            if (tcp != null) tcp(tcp);
            if (udp != null) udp(udp);
            if (stun != null) stun(stun);
            if (ownDns != null) ownDns(ownDns);
            if (fetch != null) {
                if (fetchWait > 0) {
                    pause(Math.max(0, made + fetchWait - android.os.SystemClock.elapsedRealtime()));
                    Log.i(TAG, "fetch-waited " + (android.os.SystemClock.elapsedRealtime() - made));
                }
                fetch(fetch, fetchRepeat, fetchGap, fetchTimeout, fetchPath == null ? "/ping" : fetchPath);
            }
            if (udpPair != null) udpPair(udpPair);
            if (background != null) pause(3_500);
            if (stay != null && udpEvery != null) stay(Integer.parseInt(stay), udpEvery);
            Log.i(TAG, "done");
            runOnUiThread(this::finish);
        }, "workload").start();
    }

    @Override
    protected void onStop() {
        super.onStop();
        stoppedAt = System.currentTimeMillis();
    }

    static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Sends a datagram of 300 bytes to `target` (host:port) each second for `seconds`, while on screen, and logs
     * "PACKAGE stay-sent N", N the bytes the kernel took. A datagram the kernel refuses is not counted, and the
     * sending goes on: the line then ends "refused K, first at second S: ERROR". On CI run 50523083300 (Android 10) the
     * first datagram, sent as the app's new process started, was refused with EPERM: Android had waited its 200 ms for
     * the network rules of the app's new state and gone on without them ("Total time waited for network rules to get
     * updated: 203"), and the run ended at that one datagram.
     */
    private void stay(int seconds, String target) {
        String[] hostPort = target.split(":", 2);
        long sent = 0;
        int refused = 0;
        String first = "";
        try (DatagramSocket socket = new DatagramSocket()) {
            InetAddress host = InetAddress.getByName(hostPort[0]);
            byte[] out = new byte[300];
            for (int i = 0; i < seconds; i++) {
                try {
                    socket.send(new DatagramPacket(out, out.length, host, Integer.parseInt(hostPort[1])));
                    sent += out.length;
                } catch (java.io.IOException e) {
                    if (refused++ == 0) first = ", first at second " + i + ": " + e;
                }
                pause(1_000);
            }
            Log.i(TAG, getPackageName() + " stay-sent " + sent + (refused == 0 ? "" : " refused " + refused + first));
        } catch (Exception e) {
            Log.i(TAG, getPackageName() + " stay failed: " + e);
        }
    }

    private static void resolve(String name) {
        long began = System.nanoTime();
        try {
            Log.i(TAG, "resolved " + name + " " + InetAddress.getByName(name).getHostAddress());
        } catch (Exception e) {
            Log.i(TAG, "resolve " + name + " failed: " + e);
        }
        // How long the lookup took, on a line of its own, after the answer's, which the checks read by its last word.
        Log.i(TAG, "resolve-ms " + name + " " + (System.nanoTime() - began) / 1_000_000);
    }

    private static void tcp(String target) {
        String[] hostPort = target.split(":", 2);
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(hostPort[0], Integer.parseInt(hostPort[1])), 8000);
            socket.setSoTimeout(8000);
            socket.getOutputStream().write("GET /ping HTTP/1.0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            InputStream in = socket.getInputStream();
            ByteArrayOutputStream answer = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) > 0; ) answer.write(buffer, 0, n);
            boolean pong = answer.toString("US-ASCII").contains("pong");
            Log.i(TAG, "tcp " + target + (pong ? " pong" : " no pong"));
        } catch (Exception e) {
            Log.i(TAG, "tcp " + target + " failed: " + e);
        }
    }

    /** RFC 8489 6.2.1's defaults for a STUN client over UDP: the first retransmission timeout, doubled
     * after each, how many requests in all, and how many timeouts after the last before giving up. */
    private static final long RTO = 500;
    private static final int RC = 7;
    private static final int RM = 16;

    /**
     * Sends a STUN Binding request (RFC 8489) to each of the two names in [target], "first,second:port",
     * from one socket, back to back once both names are resolved (the test tool's STUN server holds its
     * answers until it has both, so that both stand-ins wait on the port when the first answer comes back,
     * verify-chain.sh); each one not answered yet is sent again with its transaction
     * ID as RFC 8489 6.2.1 has a client do over UDP, after 500 ms, then after twice as long each time, 7
     * requests in all, until 16 times 500 ms after the last (fix round 2 of unit 9b: a datagram lost on
     * the emulator's way no longer fails the step). Logs "stun TARGET both after N sendings" once each
     * name's address answered with a Binding success response carrying the transaction ID sent to it, or
     * "stun TARGET got M after N sendings" with how many did by then.
     */
    private static void stun(String target) {
        String[] namesPort = target.split(":", 2);
        String[] names = namesPort[0].split(",", 2);
        int port = Integer.parseInt(namesPort[1]);
        java.util.Map<InetSocketAddress, byte[]> asked = new java.util.LinkedHashMap<>();
        java.util.Set<InetSocketAddress> answered = new java.util.HashSet<>();
        java.security.SecureRandom random = new java.security.SecureRandom();
        try (DatagramSocket socket = new DatagramSocket()) {
            // Both names first: a lookup between the two requests would let the first answer come back
            // before the second stand-in waited, which unit 9 handled too.
            for (String name : names) {
                byte[] id = new byte[12];
                random.nextBytes(id);
                asked.put(new InetSocketAddress(InetAddress.getByName(name), port), id);
            }
            java.util.Map<InetSocketAddress, DatagramPacket> requests = new java.util.LinkedHashMap<>();
            for (java.util.Map.Entry<InetSocketAddress, byte[]> entry : asked.entrySet()) {
                byte[] request = new byte[20];
                request[1] = 0x01;
                request[4] = 0x21;
                request[5] = 0x12;
                request[6] = (byte) 0xa4;
                request[7] = 0x42;
                System.arraycopy(entry.getValue(), 0, request, 8, 12);
                requests.put(entry.getKey(), new DatagramPacket(request, request.length, entry.getKey()));
            }
            long start = System.currentTimeMillis();
            long timeout = RTO;
            long next = start;
            int sent = 0;
            byte[] in = new byte[1500];
            while (answered.size() < asked.size()) {
                long now = System.currentTimeMillis();
                if (now >= next) {
                    if (sent == RC) break;
                    for (java.util.Map.Entry<InetSocketAddress, DatagramPacket> request : requests.entrySet()) {
                        if (!answered.contains(request.getKey())) socket.send(request.getValue());
                    }
                    sent++;
                    // After the last request, the client waits Rm times the first timeout.
                    next = now + (sent == RC ? RM * RTO : timeout);
                    timeout *= 2;
                    continue;
                }
                socket.setSoTimeout((int) Math.max(1, next - now));
                DatagramPacket reply = new DatagramPacket(in, in.length);
                try {
                    socket.receive(reply);
                } catch (java.net.SocketTimeoutException e) {
                    continue;
                }
                InetSocketAddress from = (InetSocketAddress) reply.getSocketAddress();
                byte[] id = asked.get(from);
                boolean success = reply.getLength() >= 20 && in[0] == 0x01 && in[1] == 0x01;
                if (id != null && success && java.util.Arrays.equals(java.util.Arrays.copyOfRange(in, 8, 20), id)) {
                    answered.add(from);
                }
            }
            Log.i(TAG, "stun " + target + (answered.size() == names.length ? " both" : " got " + answered.size())
                    + " after " + sent + " sendings");
        } catch (Exception e) {
            Log.i(TAG, "stun " + target + " failed: " + e);
        }
    }

    /** Option B's lab: each name of [target] (names by commas, then :port) fetched [repeat] times (see the class). */
    private static void fetch(String target, int repeat, int gap, int timeout, String path) {
        int colon = target.lastIndexOf(':');
        String[] names = target.substring(0, colon).split(",");
        int port = Integer.parseInt(target.substring(colon + 1));
        int n = 0;
        for (int round = 0; round < repeat; round++) {
            for (String name : names) {
                if (name.isEmpty()) continue;
                if (n > 0 && gap > 0) pause(gap);
                Log.i(TAG, fetchOnce(++n, name, port, timeout, path));
            }
        }
    }

    private static String fetchOnce(int n, String name, int port, int timeout, String path) {
        long at = android.os.SystemClock.elapsedRealtime();
        long began = System.nanoTime();
        String address = "-";
        String resolve = "-";
        String connect = "-";
        String first = "-";
        String outcome = "ok";
        String last = "-";
        long all = 0;
        String step = "resolve:";
        try {
            InetAddress host = InetAddress.getByName(name);
            address = host.getHostAddress();
            long resolved = System.nanoTime();
            resolve = Long.toString((resolved - began) / 1_000_000);
            step = "connect:";
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(host, port), timeout);
                long connected = System.nanoTime();
                connect = Long.toString((connected - resolved) / 1_000_000);
                step = "read:";
                socket.setSoTimeout(Math.max(timeout, 8000));
                socket.getOutputStream().write(("GET " + path + " HTTP/1.0\r\nHost: " + name + "\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                InputStream in = socket.getInputStream();
                ByteArrayOutputStream answer = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int got = in.read(buffer);
                all = Math.max(got, 0);
                if (got > 0) {
                    first = Long.toString((System.nanoTime() - connected) / 1_000_000);
                    answer.write(buffer, 0, got);
                    for (int more; (more = in.read(buffer)) > 0; all += more) {
                        // A download's bytes are counted, never kept: only its head stays.
                        if (answer.size() < 65_536) answer.write(buffer, 0, more);
                    }
                }
                String[] lines = answer.toString("US-ASCII").trim().split("\n");
                last = lines[lines.length - 1].trim().replace('\r', ' ');
                if (path.startsWith("/bytes/")) {
                    // The body the server announced, whole or not (scripts/network-lab/server.py).
                    long body = Long.parseLong(path.substring("/bytes/".length()));
                    last = "bytes " + all;
                    if (all < body) outcome = "read:short";
                }
                if (got <= 0) outcome = "read:empty";
            }
        } catch (Exception e) {
            outcome = step + e.getClass().getSimpleName();
            if (path.startsWith("/bytes/")) last = "bytes " + all;
        }
        long total = (System.nanoTime() - began) / 1_000_000;
        return "fetch " + n + " " + name + " " + port + " " + address + " " + resolve + " " + connect + " " + first
                + " " + total + " " + outcome + " " + at + " " + (last.isEmpty() ? "-" : last);
    }

    /** Option B's lab: an A question for the name of [target] (name@server) from the app's own socket (see the class). */
    private static void ownDns(String target) {
        String[] nameServer = target.split("@", 2);
        String name = nameServer[0];
        try (DatagramSocket socket = new DatagramSocket()) {
            ByteArrayOutputStream query = new ByteArrayOutputStream();
            byte[] id = new byte[2];
            new java.security.SecureRandom().nextBytes(id);
            query.write(id);
            query.write(new byte[] {1, 0, 0, 1, 0, 0, 0, 0, 0, 0});
            for (String label : name.split("\\.")) {
                query.write(label.length());
                query.write(label.getBytes(StandardCharsets.US_ASCII));
            }
            query.write(new byte[] {0, 0, 1, 0, 1});
            byte[] out = query.toByteArray();
            socket.setSoTimeout(5000);
            socket.send(new DatagramPacket(out, out.length, InetAddress.getByName(nameServer[1]), 53));
            byte[] in = new byte[1500];
            DatagramPacket reply = new DatagramPacket(in, in.length);
            do socket.receive(reply); while (reply.getLength() < out.length || in[0] != id[0] || in[1] != id[1]);
            Log.i(TAG, "own-dns " + name + " " + firstAddress(in, reply.getLength(), out.length));
        } catch (Exception e) {
            Log.i(TAG, "own-dns " + name + " failed: " + e);
        }
    }

    /** The first A record's address in the answer of [length] bytes, whose records begin at [at], or "none". */
    private static String firstAddress(byte[] answer, int length, int at) throws java.net.UnknownHostException {
        int records = (answer[6] & 0xff) << 8 | answer[7] & 0xff;
        for (int i = 0; i < records && at < length; i++) {
            while (at < length && answer[at] != 0 && (answer[at] & 0xc0) != 0xc0) at += 1 + answer[at];
            at += at < length && answer[at] == 0 ? 1 : 2;
            if (at + 10 > length) break;
            int type = (answer[at] & 0xff) << 8 | answer[at + 1] & 0xff;
            int size = (answer[at + 8] & 0xff) << 8 | answer[at + 9] & 0xff;
            at += 10;
            if (type == 1 && size == 4 && at + 4 <= length) {
                return InetAddress.getByAddress(java.util.Arrays.copyOfRange(answer, at, at + 4)).getHostAddress();
            }
            at += size;
        }
        return "none";
    }

    /** Option B's lab: a datagram to each of two names from one socket, as the class says. */
    private static void udpPair(String target) {
        String[] namesPort = target.split(":", 2);
        String[] names = namesPort[0].split(",", 2);
        int port = Integer.parseInt(namesPort[1]);
        java.util.Set<InetSocketAddress> answered = new java.util.HashSet<>();
        try (DatagramSocket socket = new DatagramSocket()) {
            java.util.List<InetSocketAddress> to = new java.util.ArrayList<>();
            for (String name : names) to.add(new InetSocketAddress(InetAddress.getByName(name), port));
            byte[] out = "workload-udp".getBytes(StandardCharsets.US_ASCII);
            byte[] in = new byte[512];
            for (int round = 0; round < 10 && answered.size() < to.size(); round++) {
                for (InetSocketAddress each : to) {
                    if (!answered.contains(each)) socket.send(new DatagramPacket(out, out.length, each));
                }
                long until = System.currentTimeMillis() + 500;
                for (long left; (left = until - System.currentTimeMillis()) > 0; ) {
                    socket.setSoTimeout((int) left);
                    DatagramPacket reply = new DatagramPacket(in, in.length);
                    try {
                        socket.receive(reply);
                    } catch (java.net.SocketTimeoutException e) {
                        break;
                    }
                    String said = new String(in, 0, reply.getLength(), StandardCharsets.US_ASCII);
                    boolean echo = said.contains("workload-udp");
                    if (echo && to.contains((InetSocketAddress) reply.getSocketAddress())) {
                        answered.add((InetSocketAddress) reply.getSocketAddress());
                    }
                }
            }
            // Two names of one address are one destination: its echo counts for both.
            int got = 0;
            for (InetSocketAddress each : to) if (answered.contains(each)) got++;
            Log.i(TAG, "udp-pair " + target + " got " + got);
        } catch (Exception e) {
            Log.i(TAG, "udp-pair " + target + " failed: " + e);
        }
    }

    private static void udp(String target) {
        String[] hostPort = target.split(":", 2);
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(5000);
            byte[] out = "workload-udp".getBytes(StandardCharsets.US_ASCII);
            InetAddress host = InetAddress.getByName(hostPort[0]);
            socket.send(new DatagramPacket(out, out.length, host, Integer.parseInt(hostPort[1])));
            byte[] in = new byte[512];
            DatagramPacket reply = new DatagramPacket(in, in.length);
            socket.receive(reply);
            boolean echo = new String(in, 0, reply.getLength(), StandardCharsets.US_ASCII).contains("workload-udp");
            Log.i(TAG, "udp " + target + (echo ? " echo" : " no echo"));
        } catch (Exception e) {
            Log.i(TAG, "udp " + target + " failed: " + e);
        }
    }
}
