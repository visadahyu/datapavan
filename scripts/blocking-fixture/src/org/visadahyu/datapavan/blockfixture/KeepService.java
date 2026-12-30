package org.visadahyu.datapavan.blockfixture;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * An app that goes on after its screen is left (scripts/verify-internet.sh, ADR 0067), as a foreground service, which any app may start and which is not use:
 * it opens a connection to host:port each second, "times" times, and logs each under the tag DatapavanBlockingFixture as "keep SECOND ok" with what the lab
 * echoed, or "keep SECOND refused" or "keep SECOND silent". Beside them it holds one connection open from the start, says one byte on it and no more, and
 * logs "held open", then "held reset" or "held closed" with its second once it ends.
 */
public class KeepService extends Service {
    private static final String TAG = "DatapavanBlockingFixture";
    private volatile int run;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("keep", "Keep", NotificationManager.IMPORTANCE_LOW));
        Notification shown = new Notification.Builder(this, "keep").setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("Fixture").build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, shown, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1, shown);
        }
        InetSocketAddress to = new InetSocketAddress(intent.getStringExtra("host"), Integer.parseInt(intent.getStringExtra("port")));
        int times = Integer.parseInt(intent.getStringExtra("times"));
        int mine = ++run;
        long began = SystemClock.elapsedRealtime();
        new Thread(() -> hold(to, began)).start();
        new Thread(() -> {
            for (int i = 0; i < times && run == mine; i++) {
                long at = SystemClock.elapsedRealtime();
                Log.i(TAG, "keep " + (at - began) / 1000 + " " + once(to));
                SystemClock.sleep(Math.max(0, at + 1000 - SystemClock.elapsedRealtime()));
            }
            Log.i(TAG, "kept");
            if (run == mine) stopSelf();
        }).start();
        return START_NOT_STICKY;
    }

    private static String once(InetSocketAddress to) {
        try (Socket socket = new Socket()) {
            socket.connect(to, 5_000);
            socket.setSoTimeout(5_000);
            socket.getOutputStream().write('k');
            return socket.getInputStream().read() == 'k' ? "ok" : "closed";
        } catch (java.net.SocketTimeoutException e) {
            return "silent";
        } catch (IOException e) {
            return "refused";
        }
    }

    private static void hold(InetSocketAddress to, long began) {
        String end;
        try (Socket socket = new Socket()) {
            socket.connect(to, 10_000);
            socket.getOutputStream().write('h');
            if (socket.getInputStream().read() == 'h') Log.i(TAG, "held open");
            end = socket.getInputStream().read() < 0 ? "closed" : "spoken to";
        } catch (IOException e) {
            end = "reset";
        }
        Log.i(TAG, "held " + end + " " + (SystemClock.elapsedRealtime() - began) / 1000);
    }

    @Override
    public void onDestroy() {
        run++;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
