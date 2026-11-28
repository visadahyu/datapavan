package org.visadahyu.datapavan.labfixture;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

/**
 * The real-apps lab's traffic fixture (scripts/verify-lab.sh): one action per start, by the extra "action", against
 * the burst lab (scripts/real-apps/burstlab.py). Names are looked up through Android's resolver, so that the network
 * part names each flow by the DNS answer it passed. Each action logs "ACTION RESULT" under the tag DatapavanLabFixture,
 * then "done". Started without an action (as the session runner's launch does), it does nothing and stays open.
 *
 * <ul>
 *   <li>{@code bursts}: to "name":"port", asks for the lab's burst schedule and reads it to its end: "bursts ok BYTES";</li>
 *   <li>{@code relay}: a relay-shaped pair: flow A to "in":"inport" receives 4 KiB messages, and 20 ms after each one has
 *       fully arrived the same 4 KiB leave on flow B to "out":"outport", a second registrable domain: "relay ok N";</li>
 *   <li>{@code ticker}: for "seconds", a datagram of 1,200 bytes arrives every 20 ms on a socket to "in":"inport" (the
 *       lab sends them) and one leaves every 20 ms on a socket to "out":"outport": "ticker ok SENT RECEIVED".</li>
 * </ul>
 */
public class LabActivity extends Activity {
    private static final String TAG = "DatapavanLabFixture";
    private static final int MESSAGE = 4096;
    private static final int TICK = 1200;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        final String action = getIntent().getStringExtra("action");
        if (action == null) {
            return;
        }
        new Thread(() -> {
            String result;
            try {
                result = run(action);
            } catch (Exception e) {
                result = "failed " + e.getClass().getSimpleName();
            }
            Log.i(TAG, action + " " + result);
            Log.i(TAG, "done");
            runOnUiThread(this::finish);
        }).start();
    }

    private String extra(String name) {
        String value = getIntent().getStringExtra(name);
        if (value == null) {
            throw new IllegalArgumentException("missing extra " + name);
        }
        return value;
    }

    private InetSocketAddress at(String name, String port) throws IOException {
        return new InetSocketAddress(InetAddress.getByName(extra(name)), Integer.parseInt(extra(port)));
    }

    private String run(String action) throws Exception {
        switch (action) {
            case "bursts":
                return bursts();
            case "relay":
                return relay();
            case "ticker":
                return ticker();
            default:
                return "unknown";
        }
    }

    private static Socket connect(InetSocketAddress where, String hello) throws IOException {
        Socket socket = new Socket();
        socket.setTcpNoDelay(true);
        socket.connect(where, 5000);
        socket.setSoTimeout(15000);
        socket.getOutputStream().write((hello + "\n").getBytes(StandardCharsets.US_ASCII));
        return socket;
    }

    private String bursts() throws IOException {
        try (Socket socket = connect(at("name", "port"), "bursts")) {
            InputStream in = socket.getInputStream();
            byte[] buffer = new byte[65536];
            long total = 0;
            for (int n; (n = in.read(buffer)) > 0; ) {
                total += n;
            }
            return "ok " + total;
        }
    }

    private String relay() throws Exception {
        try (Socket a = connect(at("in", "inport"), "relay-in"); Socket b = connect(at("out", "outport"), "relay-out")) {
            InputStream in = a.getInputStream();
            OutputStream out = b.getOutputStream();
            byte[] message = new byte[MESSAGE];
            int count = 0;
            while (true) {
                int got = 0;
                while (got < MESSAGE) {
                    int n = in.read(message, got, MESSAGE - got);
                    if (n < 0) {
                        return "ok " + count;
                    }
                    got += n;
                }
                Thread.sleep(20);
                out.write(message);
                out.flush();
                count++;
            }
        }
    }

    private String ticker() throws Exception {
        final int seconds = Integer.parseInt(extra("seconds"));
        final InetSocketAddress down = at("in", "inport");
        final int[] received = {0};
        try (DatagramSocket in = new DatagramSocket(); DatagramSocket out = new DatagramSocket()) {
            in.connect(down);
            byte[] ask = ("ticker " + seconds).getBytes(StandardCharsets.US_ASCII);
            in.send(new DatagramPacket(ask, ask.length));
            // The second name is looked up only once the first flow is open: both names answer the lab's one address,
            // and the network part names a datagram flow by the app's latest lookup of its address when it opens.
            out.connect(at("out", "outport"));
            Thread reader = new Thread(() -> {
                byte[] buffer = new byte[2048];
                try {
                    in.setSoTimeout(2000);
                    while (true) {
                        in.receive(new DatagramPacket(buffer, buffer.length));
                        received[0]++;
                    }
                } catch (SocketTimeoutException e) {
                    // The lab's ticks have ended.
                } catch (IOException e) {
                    // The socket closed.
                }
            });
            reader.start();
            byte[] tick = new byte[TICK];
            long next = System.nanoTime();
            int sent = 0;
            for (int i = 0; i < seconds * 50; i++) {
                out.send(new DatagramPacket(tick, tick.length));
                sent++;
                next += 20_000_000L;
                long wait = next - System.nanoTime();
                if (wait > 0) {
                    Thread.sleep(wait / 1_000_000L, (int) (wait % 1_000_000L));
                }
            }
            reader.join(5000);
            return "ok " + sent + " " + received[0];
        }
    }
}
