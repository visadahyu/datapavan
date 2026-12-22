package org.visadahyu.lab.handoverfixture;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;

/**
 * Starts and stops the fixture's traffic, as lab/handover/run.sh asks over adb: {@code --es run R --es case C --es server
 * HOST:PORT --es do KIND,KIND} starts it, slower with {@code --ei gap MS}, {@code --es halt C} ends the case's, and
 * {@code --es ask C} with the run and the server asks once whether connections and lookups are answered. It runs on an
 * emulator only.
 */
public final class HandoverFixture extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        take(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        take(intent);
    }

    private void take(Intent intent) {
        if (!emulator()) {
            HandoverTraffic.out("refused: not an emulator");
            finish();
            return;
        }
        String halt = intent.getStringExtra("halt");
        if (halt != null) {
            HandoverTraffic.halt(halt);
            return;
        }
        String run = intent.getStringExtra("run");
        String ask = intent.getStringExtra("ask");
        if (run != null && ask != null) {
            HandoverTraffic.ask(getApplicationContext(), run, ask, intent.getStringExtra("server"));
            return;
        }
        String name = intent.getStringExtra("case");
        String kinds = intent.getStringExtra("do");
        if (run == null || name == null || kinds == null) return;
        try {
            HandoverTraffic.start(getApplicationContext(), run, name, intent.getStringExtra("server"), kinds.split(","),
                    intent.getIntExtra("gap", 0));
        } catch (IllegalArgumentException e) {
            HandoverTraffic.out("refused: " + e.getMessage());
        }
    }

    /** Google's emulator images name their board so (ro.hardware). */
    private static boolean emulator() {
        return Build.HARDWARE.equals("ranchu") || Build.HARDWARE.equals("goldfish");
    }
}
