package org.visadahyu.lab.sensorfixture;

import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Traffic in the rhythm of a voice call, to the lab's own peer (lab/sensor-log/peer.py), for ADR 0060 decision 1's
 * rule: made-up datagrams of 160 bytes, a counter and a fixed pattern, never anything recorded (this class holds no
 * reference to a recording, and lab/sensor-fixture/build.sh fails if it names one).
 *
 * - {@code echo}: 50 datagrams a second to the peer's port, which sends each back: two-way, as a call;
 * - {@code sparse}: one datagram each 2 s to the same port, answered: two-way, but too few to be a call;
 * - {@code burst}: 30 datagrams 5 ms apart to the same port, answered, once every 5 s: two-way, but in one burst, as an
 *   app's exchange is and a call's media is not;
 * - {@code upload-udp}: 50 datagrams a second to the next port, which never answers: one way;
 * - {@code upload-tcp}: 160 bytes each 20 ms on a TCP connection to the next port, which reads and never writes.
 */
final class SensorTraffic {
    private static final int SIZE = 160;
    private final String head;
    private final String way;
    private final AtomicLong sentPackets = new AtomicLong(), sentBytes = new AtomicLong();
    private final AtomicLong receivedPackets = new AtomicLong(), receivedBytes = new AtomicLong();
    private volatile boolean running = true;
    private volatile String failure;
    private final long start = SensorWork.now();
    private Thread sender;
    private Thread receiver;
    private DatagramSocket datagrams;
    private Socket stream;

    private SensorTraffic(String head, String way) {
        this.head = head;
        this.way = way;
    }

    static SensorTraffic start(String head, String way, String peer) {
        SensorTraffic traffic = new SensorTraffic(head, way);
        traffic.begin(peer);
        return traffic;
    }

    private void begin(String peer) {
        String host;
        int port;
        try {
            int colon = peer.lastIndexOf(':');
            host = peer.substring(0, colon);
            port = Integer.parseInt(peer.substring(colon + 1));
        } catch (RuntimeException e) {
            failure = "no-peer";
            return;
        }
        InetSocketAddress answering = new InetSocketAddress(host, port);
        InetSocketAddress silent = new InetSocketAddress(host, port + 1);
        switch (way) {
            case "echo": datagrams(answering, 20, true); break;
            case "sparse": datagrams(answering, 2000, true); break;
            case "burst": bursts(answering); break;
            case "upload-udp": datagrams(silent, 20, false); break;
            case "upload-tcp": stream(silent); break;
            default: failure = "unknown-way"; break;
        }
    }

    private static byte[] frame(long n) {
        byte[] frame = new byte[SIZE];
        for (int i = 0; i < SIZE; i++) frame[i] = (byte) (0x5a ^ i);
        for (int i = 0; i < 8; i++) frame[i] = (byte) (n >>> (8 * i));
        return frame;
    }

    private void datagrams(InetSocketAddress to, long every, boolean answered) {
        sender = new Thread(() -> {
            try (DatagramSocket socket = new DatagramSocket()) {
                datagrams = socket;
                socket.connect(to);
                if (answered) {
                    receiver = new Thread(() -> receive(socket), "fixture-traffic-in");
                    receiver.start();
                }
                long next = SensorWork.now();
                for (long n = 0; running; n++) {
                    byte[] frame = frame(n);
                    socket.send(new DatagramPacket(frame, frame.length));
                    sentPackets.incrementAndGet();
                    sentBytes.addAndGet(frame.length);
                    next += every;
                    SensorWork.sleep(next - SensorWork.now());
                }
            } catch (Exception e) {
                if (running) failure = SensorWork.error(e);
            }
        }, "fixture-traffic-out");
        sender.start();
    }

    private void bursts(InetSocketAddress to) {
        sender = new Thread(() -> {
            try (DatagramSocket socket = new DatagramSocket()) {
                datagrams = socket;
                socket.connect(to);
                receiver = new Thread(() -> receive(socket), "fixture-traffic-in");
                receiver.start();
                long next = SensorWork.now();
                for (long n = 0; running; ) {
                    for (int i = 0; i < 30 && running; i++, n++) {
                        byte[] frame = frame(n);
                        socket.send(new DatagramPacket(frame, frame.length));
                        sentPackets.incrementAndGet();
                        sentBytes.addAndGet(frame.length);
                        SensorWork.sleep(5);
                    }
                    next += 5_000;
                    SensorWork.sleep(next - SensorWork.now());
                }
            } catch (Exception e) {
                if (running) failure = SensorWork.error(e);
            }
        }, "fixture-traffic-out");
        sender.start();
    }

    private void receive(DatagramSocket socket) {
        byte[] buffer = new byte[2048];
        while (running) {
            try {
                socket.setSoTimeout(250);
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                socket.receive(packet);
                receivedPackets.incrementAndGet();
                receivedBytes.addAndGet(packet.getLength());
            } catch (java.net.SocketTimeoutException e) {
                // Nothing came in this quarter second; go on until stopped.
            } catch (Exception e) {
                if (running) failure = SensorWork.error(e);
                return;
            }
        }
    }

    private void stream(InetSocketAddress to) {
        sender = new Thread(() -> {
            try (Socket socket = new Socket()) {
                stream = socket;
                socket.connect(to, 5_000);
                OutputStream out = socket.getOutputStream();
                long next = SensorWork.now();
                for (long n = 0; running; n++) {
                    byte[] frame = frame(n);
                    out.write(frame);
                    out.flush();
                    sentPackets.incrementAndGet();
                    sentBytes.addAndGet(frame.length);
                    next += 20;
                    SensorWork.sleep(next - SensorWork.now());
                }
            } catch (Exception e) {
                if (running) failure = SensorWork.error(e);
            }
        }, "fixture-traffic-out");
        sender.start();
    }

    /** Stops the traffic and logs what this app sent and received: writes for TCP, datagrams for UDP. */
    void stop() {
        running = false;
        long end = SensorWork.now();
        if (datagrams != null) datagrams.close();
        try {
            if (stream != null) stream.close();
        } catch (Exception ignored) {
            // Closing is best effort; the counts are logged either way.
        }
        for (Thread thread : new Thread[] {sender, receiver}) {
            if (thread == null) continue;
            try {
                thread.join(2_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        SensorWork.out(head + " kind=traffic way=" + way + " start=" + start + " end=" + end + " sent=" + sentPackets.get() + "/"
                + sentBytes.get() + " received=" + receivedPackets.get() + "/" + receivedBytes.get()
                + (failure == null ? " result=ok" : " result=failed error=" + failure));
    }
}
