package org.visadahyu.datapavan.recordingfixture;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;

/**
 * Mirrors the screen into a surface it never reads, while it runs: a recording as Android counts one. Stopped by
 * `am stopservice` or `am force-stop`.
 */
public final class Record extends Service {
    static final String EXTRA_RESULT = "result";
    static final String EXTRA_DATA = "data";
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel("record", "Recording", NotificationManager.IMPORTANCE_LOW));
        Notification notice = new Notification.Builder(this, "record").setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("Datapavan recording fixture").build();
        startForeground(1, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        if (projection == null && intent != null) {
            Intent data = intent.getParcelableExtra(EXTRA_DATA, Intent.class);
            projection = getSystemService(MediaProjectionManager.class).getMediaProjection(intent.getIntExtra(EXTRA_RESULT, 0), data);
            projection.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    Log.i(Start.TAG, "projection stopped");
                    stopSelf();
                }
            }, new Handler(Looper.getMainLooper()));
            DisplayMetrics metrics = getResources().getDisplayMetrics();
            reader = ImageReader.newInstance(metrics.widthPixels, metrics.heightPixels, PixelFormat.RGBA_8888, 2);
            display = projection.createVirtualDisplay("datapavan-fixture", metrics.widthPixels, metrics.heightPixels,
                metrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, null);
            Log.i(Start.TAG, "recording");
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (display != null) display.release();
        if (projection != null) projection.stop();
        if (reader != null) reader.close();
        Log.i(Start.TAG, "recording ended");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
