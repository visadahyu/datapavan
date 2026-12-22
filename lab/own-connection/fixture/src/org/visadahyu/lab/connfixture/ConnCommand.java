package org.visadahyu.lab.connfixture;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/**
 * The run's broadcasts: {@code cmd=fetch}, which stands for a push that woke the app (one small request, then nothing), and
 * {@code cmd=stop}.
 */
public final class ConnCommand extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Bundle extras = intent.getExtras();
        if (extras == null) return;
        if ("stop".equals(extras.getString("cmd"))) {
            ConnWork.stop();
            return;
        }
        if (!"fetch".equals(extras.getString("cmd"))) return;
        PendingResult result = goAsync();
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                ConnWork.fetch(app, ConnWork.asked(extras));
            } finally {
                result.finish();
            }
        }, "fixture-fetch").start();
    }
}
