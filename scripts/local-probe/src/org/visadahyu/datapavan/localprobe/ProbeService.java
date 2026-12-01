package org.visadahyu.datapavan.localprobe;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.util.Log;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.PortUnreachableException;
import java.net.Socket;
import java.net.SocketTimeoutException;

/**
 * Tries each destination of the extra "probes" (comma separated, each "tcp HOST PORT" or "udp HOST PORT") once, one after
 * another, and logs under the tag DatapavanLocalProbe "probe RUN KIND HOST PORT RESULT", then "done RUN": for TCP
 * connected, refused, timeout or the error's name (EPERM, EACCES, ENETUNREACH, EHOSTUNREACH); for UDP sent, answered,
 * unreachable (an ICMP error came back) or the send's error's name. A UDP probe sends a DNS question for example.com (a
 * valid one, so that a resolver answers it, and an echo server echoes it) and waits a second for anything back. RUN is
 * the extra "run", for the check to read one run's lines.
 *
 *   am start-foreground-service -n PACKAGE/org.visadahyu.datapavan.localprobe.ProbeService --es run 1 \
 *       --es probes "tcp 10.0.2.2 8790,udp 224.0.0.251 5353"
 */
public final class ProbeService extends Service {
    private static final String TAG = "DatapavanLocalProbe";
    private static final String CHANNEL = "probe";
    private static final byte[] QUESTION = {
        0x12, 0x34, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0,
        7, 'e', 'x', 'a', 'm', 'p', 'l', 'e', 3, 'c', 'o', 'm', 0, 0, 1, 0, 1,
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Local probe", NotificationManager.IMPORTANCE_LOW));
        Notification notification = new Notification.Builder(this, CHANNEL)
                .setContentTitle("Datapavan local probe")
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .build();
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        String run = intent == null ? "-" : String.valueOf(intent.getStringExtra("run"));
        String probes = intent == null ? null : intent.getStringExtra("probes");
        new Thread(() -> {
            if (probes != null) {
                for (String probe : probes.split(",")) {
                    String[] parts = probe.trim().split(" ");
                    if (parts.length != 3) continue;
                    String result;
                    try {
                        InetAddress address = InetAddress.getByName(parts[1]);
                        int port = Integer.parseInt(parts[2]);
                        result = parts[0].equals("tcp") ? tcp(address, port) : udp(address, port);
                    } catch (IOException | NumberFormatException e) {
                        result = "error:" + e.getClass().getSimpleName();
                    }
                    Log.i(TAG, "probe " + run + " " + parts[0] + " " + parts[1] + " " + parts[2] + " " + result);
                }
            }
            Log.i(TAG, "done " + run);
        }, "probe").start();
        return START_NOT_STICKY;
    }

    private static String tcp(InetAddress address, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(address, port), 4_000);
            return "connected";
        } catch (SocketTimeoutException e) {
            return "timeout";
        } catch (IOException e) {
            return errno(e, "refused");
        }
    }

    private static String udp(InetAddress address, int port) {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            socket.connect(new InetSocketAddress(address, port));
            try {
                socket.send(new DatagramPacket(QUESTION, QUESTION.length));
            } catch (IOException e) {
                return errno(e, "send-failed");
            }
            socket.setSoTimeout(1_000);
            byte[] buffer = new byte[1500];
            try {
                socket.receive(new DatagramPacket(buffer, buffer.length));
                return "answered";
            } catch (PortUnreachableException e) {
                return "unreachable";
            } catch (SocketTimeoutException e) {
                return "sent";
            } catch (IOException e) {
                return errno(e, "unreachable");
            }
        } catch (IOException e) {
            return errno(e, "error");
        }
    }

    /** The error's name in the exception's message, such as EPERM or ECONNREFUSED, else [otherwise]. */
    private static String errno(IOException e, String otherwise) {
        String message = String.valueOf(e.getMessage());
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\bE[A-Z]{2,}\\b").matcher(message);
        if (!m.find()) return otherwise;
        String name = m.group();
        return name.equals("ECONNREFUSED") ? "refused" : name;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
