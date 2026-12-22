package org.visadahyu.lab.gapsprobe;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.widget.Toast;

/**
 * indicators on a phone (M6, ADR 0048's amendment of 2026-12-22): what the run's readers must see before their "nothing" about the
 * fixture's reads counts. "control-before" posts a notification of this app's own, whose icon stands in the status bar until
 * "control-end", so that every reading of the bar shows whether it read the bar; and shows a toast, as "control-after" does
 * again once the reads are over. Both say "gaps-lab-control" and nothing else. The channel is of default importance, without a
 * sound or a vibration: a phone may keep the icons of silent notifications out of the status bar, and nothing is to be heard.
 */
final class IndicatorsControl {
    static final String WORDS = "gaps-lab-control";
    private static final int ID = 2;

    private IndicatorsControl() {}

    static void run(Activity activity, String step) {
        NotificationManager notifications = activity.getSystemService(NotificationManager.class);
        if (step.equals("control-end")) {
            notifications.cancel(ID);
            GapsProbe.out("indicators", step, "notification=cancelled");
        } else {
            if (step.equals("control-before")) {
                NotificationChannel channel = new NotificationChannel("gaps", "Gaps probe (lab)", NotificationManager.IMPORTANCE_DEFAULT);
                channel.setSound(null, null);
                channel.enableVibration(false);
                notifications.createNotificationChannel(channel);
                notifications.notify(ID, new Notification.Builder(activity, "gaps").setContentTitle("Gaps probe (lab)").setContentText(WORDS)
                        .setSmallIcon(android.R.drawable.stat_notify_sync).setOngoing(true).build());
            }
            Toast.makeText(activity, WORDS, Toast.LENGTH_LONG).show();
            GapsProbe.out("indicators", step, "toast=shown");
        }
        GapsProbe.out("indicators", step, "done");
    }
}
