package org.visadahyu.datapavan.stranger;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;

/**
 * Takes a port on the phone's loopback, as an app that poses as the user's tool would, and logs under the tag
 * DatapavanStranger "listening PORT", then for each connection "accepted N" and, once the other end closed or five
 * seconds passed, "bytes N B", the bytes it read; it never answers. "stop" closes the port ("stopped").
 *
 *   am start-foreground-service -n org.visadahyu.datapavan.stranger/.StrangerService --ei port 10870
 *   am start-foreground-service -n org.visadahyu.datapavan.stranger/.StrangerService --ez stop true
 */
public final class StrangerService extends Service {
    private static final String TAG = "DatapavanStranger";
    private static final String CHANNEL = "stranger";
    private volatile ServerSocket server;
    private int accepted;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Port stranger", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, CHANNEL)
                .setContentTitle("Datapavan port stranger")
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .build());
        if (intent != null && intent.getBooleanExtra("stop", false)) {
            close();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (server != null || intent == null || !intent.hasExtra("port")) return START_NOT_STICKY;
        int port = intent.getIntExtra("port", 10870);
        new Thread(() -> listen(port), "stranger-listen").start();
        return START_NOT_STICKY;
    }

    private void listen(int port) {
        try (ServerSocket s = new ServerSocket()) {
            s.setReuseAddress(true);
            s.bind(new InetSocketAddress(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), port));
            server = s;
            Log.i(TAG, "listening " + port);
            while (true) {
                Socket client = s.accept();
                int n;
                synchronized (this) {
                    n = ++accepted;
                }
                Log.i(TAG, "accepted " + n);
                new Thread(() -> count(client, n), "stranger-client").start();
            }
        } catch (IOException e) {
            Log.i(TAG, "stopped");
        }
    }

    private void count(Socket client, int n) {
        long bytes = 0;
        long until = System.currentTimeMillis() + 5_000;
        try (Socket c = client) {
            c.setSoTimeout(250);
            InputStream in = c.getInputStream();
            byte[] buffer = new byte[512];
            while (System.currentTimeMillis() < until) {
                try {
                    int read = in.read(buffer);
                    if (read < 0) break;
                    bytes += read;
                } catch (SocketTimeoutException e) {
                    // Waits on, until the other end closes or the five seconds end.
                }
            }
        } catch (IOException e) {
            // A reset ends the count as a close does.
        }
        Log.i(TAG, "bytes " + n + " " + bytes);
    }

    private void close() {
        ServerSocket s = server;
        server = null;
        if (s == null) return;
        try {
            s.close();
        } catch (IOException e) {
            // Closed already.
        }
    }

    @Override
    public void onDestroy() {
        close();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
