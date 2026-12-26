package org.visadahyu.lab.shapesapp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import java.util.concurrent.locks.LockSupport;

/**
 * Plays one session at a time in the foreground, and says on logcat, under ShapesLab, when it begins and how it ends. Only
 * where the start asked for it does it hold a wake lock, for the session alone; else a phone that sleeps pauses it. The log
 * says whether it was held, the screen on and Doze begun, as Android says at the session's start and end.
 */
public class ShapesLabService extends Service {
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

    /** What the app does beside its sends: here nothing, and a plan that asks for it is refused. */
    ShapesLabBeside beside() {
        return ShapesLabBeside.NONE;
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("session", "Session", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "session").setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("The shapes lab is sending").build());
        String peer = intent == null ? null : intent.getStringExtra("peer");
        String session = intent == null ? null : intent.getStringExtra("session");
        boolean awake = intent != null && intent.getBooleanExtra("awake", false);
        int wait = intent == null ? 0 : Math.max(0, Math.min(60, intent.getIntExtra("wait", 0)));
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
        PowerManager power = getSystemService(PowerManager.class);
        PowerManager.WakeLock lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "shapeslab:session");
        lock.setReferenceCounted(false);
        playing = new Thread(() -> {
            try {
                // The bound is for a session that never ends: the longest a plan may ask for, and an hour.
                if (awake) lock.acquire(25 * 3_600_000L);
                Thread.sleep(wait * 1_000L);
                Log.i(TAG, "session=" + session + " result=begun");
                Log.i(TAG, "session=" + session + " result=ok " + ShapesLabSession.play(ShapesLabAddress.parse(peer), session, "shell", CLOCK,
                        () -> word(lock.isHeld()) + "\t" + word(power.isInteractive()) + "\t" + word(power.isDeviceIdleMode()), beside()));
            } catch (Exception e) {
                Log.i(TAG, "session=" + session + " result=failed error=" + e.getClass().getSimpleName() + " " + e.getMessage());
            }
            if (lock.isHeld()) lock.release();
            stopSelf(id); // not where a later session was asked for
        }, "shapes-session");
        playing.start();
        return START_NOT_STICKY;
    }

    private static String word(boolean yes) {
        return yes ? "1" : "0";
    }

    /**
     * Android 15 and later end an app's dataSync services after six hours a day in the background, all of a day's sessions
     * together: sessions with the screen off are spread over days or emulators.
     */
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
