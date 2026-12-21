package org.visadahyu.lab.sensorfixture;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Bundle;

/**
 * The cases that start while the app is not visible (lab/sensor-log/run.sh: {@code am broadcast -n} to this receiver,
 * which carries no exemption from Android's limits on the background): with {@code fgs} true it starts the foreground
 * service from here ({@code where=fgs-background}), which Android may refuse; otherwise it runs the case itself, with
 * no service, while the broadcast is held open ({@code where=background}). {@code cmd=stop} stops the service and sets
 * the audio mode back to normal, for a run's clean-up.
 */
public final class SensorCommand extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Bundle extras = intent.getExtras();
        if ("stop".equals(intent.getStringExtra("cmd"))) {
            context.stopService(new Intent(context, SensorService.class));
            context.getSystemService(AudioManager.class).setMode(AudioManager.MODE_NORMAL);
            SensorWork.out("stopped pkg=" + context.getPackageName() + " at=" + SensorWork.now());
            return;
        }
        if (extras == null || extras.getString("case") == null) return;
        SensorCase c = SensorCase.of(extras);
        if (!SensorWork.allowed()) {
            SensorWork.out(SensorWork.head(context, c, "background") + " kind=refused why=not-an-emulator");
            return;
        }
        if (extras.getBoolean("fgs", false) || "true".equals(extras.getString("fgs"))) {
            Intent service = new Intent(context, SensorService.class).putExtras(extras).putExtra("where", "fgs-background");
            try {
                context.startForegroundService(service);
            } catch (RuntimeException e) {
                SensorWork.out(SensorWork.head(context, c, "fgs-background") + " kind=fgs result=refused at=" + SensorWork.now()
                        + " error=" + SensorWork.error(e));
                SensorWork.done(context, c, "fgs-background");
            }
            return;
        }
        PendingResult held = goAsync();
        new Thread(() -> {
            try {
                SensorWork.run(context, c, "background");
            } finally {
                held.finish();
            }
        }, "fixture-case").start();
    }
}
