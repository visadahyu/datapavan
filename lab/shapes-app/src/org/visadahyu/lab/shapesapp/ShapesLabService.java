package org.visadahyu.lab.shapesapp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;
import java.util.concurrent.locks.LockSupport;

/**
 * Plays one session at a time in the foreground, and says on logcat, under ShapesLab, when it begins and how it ends. It holds no
 * wake lock, so a phone that sleeps pauses it, and its log says so.
 */
public final class ShapesLabService extends Service {
    private static final String TAG = "ShapesLab";
    private Thread playing;

    /** elapsedRealtimeNanos is CLOCK_BOOTTIME, the clock of the engine's trace. */
    private static final ShapesLabClock CLOCK = new ShapesLabClock() {
        @Override public long nanos() {
            return SystemClock.elapsedRealtimeNanos();
        }

        @Override public long wallMs() {
            return System.currentTimeMillis();
        }

        @Override public void pause(long nanos) throws InterruptedException {
            LockSupport.parkNanos(nanos);
            if (Thread.interrupted()) throw new InterruptedException();
        }
    };

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("session", "Session", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "session").setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("The shapes lab is sending").build());
        String peer = intent == null ? null : intent.getStringExtra("peer");
        String session = intent == null ? null : intent.getStringExtra("session");
        // The next session may be asked for as the last one ends, once the peer has its log.
        try {
            if (playing != null) playing.join(3_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (playing != null && playing.isAlive()) {
            Log.i(TAG, "session=" + session + " result=refused error=another-is-playing");
            return START_NOT_STICKY;
        }
        playing = new Thread(() -> {
            try {
                Log.i(TAG, "session=" + session + " result=begun");
                Log.i(TAG, "session=" + session + " result=ok " + ShapesLabSession.play(ShapesLabAddress.parse(peer), session, "shell", CLOCK));
            } catch (Exception e) {
                Log.i(TAG, "session=" + session + " result=failed error=" + e.getClass().getSimpleName() + " " + e.getMessage());
            }
            stopSelf(id); // not where a later session was asked for
        }, "shapes-session");
        playing.start();
        return START_NOT_STICKY;
    }

    /** Android ends a dataSync service after six hours a day in the background; a session is far shorter. */
    @Override public void onTimeout(int id, int type) {
        Log.i(TAG, "result=failed error=timeout");
        stopSelf();
    }

    @Override public void onDestroy() {
        if (playing != null) playing.interrupt();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
