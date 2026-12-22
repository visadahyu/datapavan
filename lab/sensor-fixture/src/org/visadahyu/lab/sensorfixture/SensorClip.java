package org.visadahyu.lab.sensorfixture;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The clipboard's cases of BH3's spike (lab/sensor-log/check_ops.py; ADR 0060, decision 7): one act on the clipboard,
 * from the activity in front or from the background, so that the entry Android's record of use holds for it after can be
 * read. {@code copy} sets a clip of the lab's own words; {@code read} asks for the clip; {@code has} asks only whether
 * there is one; {@code listen} registers a listener for the case's seconds and counts what it is told.
 *
 * <p>What a clip holds is never logged, kept or looked at: the line says only that there was one ({@code got}).
 */
final class SensorClip {
    private SensorClip() {}

    static void use(Context context, SensorCase c, String where) {
        String head = SensorWork.head(context, c, where) + " kind=clip act=" + c.clip;
        ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
        boolean focus = context instanceof Activity && ((Activity) context).hasWindowFocus();
        String got = "-";
        String error = "";
        AtomicLong changes = new AtomicLong(), first = new AtomicLong();
        long at = SensorWork.now();
        try {
            switch (c.clip) {
                case "copy":
                    clipboard.setPrimaryClip(ClipData.newPlainText("lab", "Sensor fixture, lab clip " + c.name));
                    got = "set";
                    break;
                case "read":
                    got = clipboard.getPrimaryClip() == null ? "none" : "clip";
                    break;
                case "has":
                    got = clipboard.hasPrimaryClip() ? "yes" : "no";
                    break;
                case "listen":
                    ClipboardManager.OnPrimaryClipChangedListener listener = () -> {
                        first.compareAndSet(0, SensorWork.now());
                        changes.incrementAndGet();
                    };
                    clipboard.addPrimaryClipChangedListener(listener);
                    SensorWork.sleep(c.seconds * 1000L);
                    clipboard.removePrimaryClipChangedListener(listener);
                    got = changes.get() > 0 ? "told" : "not-told";
                    break;
                default:
                    got = "unknown-act";
            }
        } catch (RuntimeException e) {
            error = " error=" + SensorWork.error(e);
        }
        SensorWork.out(head + " focus=" + focus + " at=" + at + " end=" + SensorWork.now() + " got=" + got
                + " changes=" + changes.get() + " first_change=" + first.get() + (error.isEmpty() ? " result=ok" : " result=failed" + error));
    }
}
