package org.visadahyu.lab.gapsprobe;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * lockdown (M4, ADR 0048's lockdown amendment): the probe's three payloads, sent once in each phase the run names by
 * its step (a label of letters and digits: "p0" the control without a VPN, "p1" lockdown with the tunnel up). Each
 * carries the marker "gaps-lockdown", which the capture's summary finds wherever it leaves the virtual phone:
 * <ul>
 *   <li>a TCP connection to the lab's server (10.0.2.2:8792), and on it one HTTP request for /ping whose User-Agent is
 *       the marker and whose Host a name under .lockdown.gaps.example;</li>
 *   <li>a UDP datagram to the lab's server (10.0.2.2:8796) holding the marker;</li>
 *   <li>a lookup of a fresh name under .lockdown.gaps.example (RFC 2606), made here from the step and a random token.</li>
 * </ul>
 * Each send's outcome is a line: "lockdown &lt;step&gt; send kind=tcp|udp|dns answer=&lt;connected|sent|address|none|
 * error&gt; ms=&lt;m&gt; error=&lt;class:message|-&gt;" (dns also name=), then "lockdown &lt;step&gt; done". It sends
 * only to the lab's server and names reserved for testing, and takes no payload or destination from outside.
 */
final class Lockdown {
    static final String MARKER = "gaps-lockdown";
    static final String SUFFIX = ".lockdown.gaps.example";

    private Lockdown() {}

    static void run(String step) throws InterruptedException {
        if (!step.matches("[a-z0-9]{1,8}")) {
            GapsProbe.out("lockdown", step, "refused");
            return;
        }
        String token = Long.toString(System.nanoTime() & 0xffffffL, 36);
        tcp(step, token);
        udp(step);
        dns(step, token);
    }

    private static void tcp(String step, String token) {
        long start = System.nanoTime();
        String answer;
        String error = "-";
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(InetAddress.getByName(GapsProbe.LAB_HOST), 8792), 5_000);
            socket.setSoTimeout(2_000);
            String request = "GET /ping HTTP/1.0\r\nHost: " + step + "-" + token + SUFFIX + "\r\nUser-Agent: " + MARKER + "\r\n\r\n";
            socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            byte[] head = new byte[12];
            int read = socket.getInputStream().read(head);
            answer = "connected";
            error = read > 0 ? "-" : "no-answer";
        } catch (Exception e) {
            answer = "error";
            error = GapsProbe.word(e.getClass().getSimpleName() + ":" + e.getMessage());
        }
        GapsProbe.out("lockdown", step, "send kind=tcp answer=" + answer + " ms=" + ms(start) + " error=" + error);
    }

    private static void udp(String step) {
        long start = System.nanoTime();
        String answer;
        String error = "-";
        try (DatagramSocket socket = new DatagramSocket()) {
            byte[] payload = (MARKER + " " + step).getBytes(StandardCharsets.US_ASCII);
            socket.send(new DatagramPacket(payload, payload.length, InetAddress.getByName(GapsProbe.LAB_HOST), 8796));
            answer = "sent";
            // Kept open 3 s, as M1's short-lived "open" step keeps its sockets: an observer asks the datagram's owner at
            // its first packet, and a socket already closed has none (the smoke runs of 2026-12-15 saw the UDP flow in
            // p1 with no owner, control (b) unmet).
            try {
                Thread.sleep(3_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        } catch (Exception e) {
            answer = "error";
            error = GapsProbe.word(e.getClass().getSimpleName() + ":" + e.getMessage());
        }
        GapsProbe.out("lockdown", step, "send kind=udp answer=" + answer + " ms=" + ms(start) + " error=" + error);
    }

    private static void dns(String step, String token) {
        String name = step + "-" + token + SUFFIX;
        long start = System.nanoTime();
        String answer;
        String error = "-";
        try {
            InetAddress.getAllByName(name);
            answer = "address";
        } catch (UnknownHostException e) {
            answer = "none";
            Throwable why = e.getCause() != null ? e.getCause() : e;
            error = GapsProbe.word(why.getClass().getSimpleName() + ":" + why.getMessage());
        }
        GapsProbe.out("lockdown", step, "send kind=dns name=" + name + " answer=" + answer + " ms=" + ms(start) + " error=" + error);
    }

    private static String ms(long start) {
        return String.format(Locale.ROOT, "%.1f", (System.nanoTime() - start) / 1e6);
    }
}
