package org.visadahyu.lab.appstate;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;

/** A foreground service with its notification, as music has. */
public class Shown extends Service {
    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("shown", "Lab", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "shown").setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("Lab").build(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        App.say("shown");
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() { App.say("unshown"); super.onDestroy(); }
    @Override public IBinder onBind(Intent intent) { return null; }
}
