package org.visadahyu.lab.sensorfixture;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * The foreground service that runs a case out of sight: started by the activity while it is visible
 * ({@code where=fgs-visible}) or by the receiver while the app is not ({@code where=fgs-background}). It goes into the
 * foreground at once with the types the case uses (microphone, camera; Android 11 and later), logs whether Android let
 * it, runs the case on a thread, and stops itself after.
 */
public final class SensorService extends Service {
    private static final int NOTIFICATION = 1;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        SensorCase c = SensorCase.of(intent == null ? null : intent.getExtras());
        String where = intent == null ? "fgs-unknown" : String.valueOf(intent.getStringExtra("where"));
        String head = SensorWork.head(this, c, where) + " kind=fgs";
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                int types = 0;
                if (c.mic || !c.camera) types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                if (c.camera) types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
                startForeground(NOTIFICATION, notification(c), types);
            } else {
                startForeground(NOTIFICATION, notification(c));
            }
            SensorWork.out(head + " result=ok at=" + SensorWork.now());
        } catch (RuntimeException e) {
            SensorWork.out(head + " result=refused at=" + SensorWork.now() + " error=" + SensorWork.error(e));
            SensorWork.done(this, c, where);
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        new Thread(() -> {
            SensorWork.run(this, c, where);
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf(startId);
        }, "fixture-case").start();
        return START_NOT_STICKY;
    }

    private Notification notification(SensorCase c) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("fixture", "Sensor fixture (lab)", NotificationManager.IMPORTANCE_LOW));
        return new Notification.Builder(this, "fixture")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Sensor fixture (lab)")
                .setContentText("Case " + c.name)
                .setOngoing(true)
                .build();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
