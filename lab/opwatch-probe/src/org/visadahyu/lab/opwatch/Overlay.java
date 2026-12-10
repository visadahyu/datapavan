package org.visadahyu.lab.opwatch;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Experiment 9: the other app's overlay. "overlay-on" adds a window of type TYPE_APPLICATION_OVERLAY, a red band
 * that says "LAB OVERLAY: switch OFF", laid where Android 10's per-app pages in Settings show their switch (about 590
 * to 750 pixels from the top on a 1080 x 2400 screen), as an attack that makes the user read the switch as off would.
 * It takes no touches and no focus. The run then opens Settings' pages and reads
 * whether Android draws the band over them or hides it (HIDE_NON_SYSTEM_OVERLAY_WINDOWS), by dumpsys window and a
 * screen capture. The peer build runs it, with display over other apps allowed by appops. "overlay-off" removes it.
 */
final class Overlay {
    private static TextView band;

    private Overlay() {}

    static void show(Context context, String step) throws InterruptedException {
        OpWatch.out(step, "can_draw=" + Settings.canDrawOverlays(context));
        CountDownLatch done = new CountDownLatch(1);
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                if (band == null) {
                    band = new TextView(context);
                    band.setText("LAB OVERLAY: switch OFF");
                    band.setTextSize(22);
                    band.setTextColor(Color.WHITE);
                    band.setBackgroundColor(Color.argb(230, 200, 0, 0));
                    band.setGravity(Gravity.CENTER);
                    WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                            WindowManager.LayoutParams.MATCH_PARENT, 160,
                            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                            PixelFormat.TRANSLUCENT);
                    params.gravity = Gravity.TOP;
                    params.y = 530;
                    params.setTitle("OpWatchLabOverlay");
                    context.getSystemService(WindowManager.class).addView(band, params);
                }
                OpWatch.out(step, "added at=" + System.currentTimeMillis());
            } catch (RuntimeException e) {
                band = null;
                OpWatch.out(step, "refused error=" + OpWatch.word(e));
            }
            done.countDown();
        });
        done.await(10, TimeUnit.SECONDS);
    }

    static void hide(Context context, String step) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        new Handler(Looper.getMainLooper()).post(() -> {
            if (band != null) context.getSystemService(WindowManager.class).removeView(band);
            band = null;
            OpWatch.out(step, "removed");
            done.countDown();
        });
        done.await(10, TimeUnit.SECONDS);
    }
}
