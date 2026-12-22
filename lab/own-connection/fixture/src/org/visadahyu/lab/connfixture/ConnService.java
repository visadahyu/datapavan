package org.visadahyu.lab.connfixture;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;

/** Holds the role's process: in the foreground with its notification, or as a plain started service ({@link ConnFixture}). */
public final class ConnService extends Service {
    private static final String CHANNEL = "connection";

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || intent.getExtras() == null) return START_NOT_STICKY;
        if ("fgs".equals(intent.getStringExtra("hold"))) {
            getSystemService(NotificationManager.class)
                    .createNotificationChannel(new NotificationChannel(CHANNEL, "Connection (lab)", NotificationManager.IMPORTANCE_LOW));
            Notification shown = new Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.stat_notify_sync)
                    .setContentTitle("Connection fixture (lab)").build();
            startForeground(1, shown, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        }
        ConnWork.start(getApplicationContext(), ConnWork.asked(intent.getExtras()));
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
