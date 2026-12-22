package org.visadahyu.lab.sensorfixture;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.TextView;

/**
 * The cases that start while the app is visible (lab/sensor-log/run.sh: {@code am start} with the case in the extras):
 * with {@code fgs} true it starts its foreground service for the case ({@code where=fgs-visible}), so that the run can
 * then move the app out of sight; otherwise it runs the case itself, on a thread, while it stays on screen
 * ({@code where=activity}). With {@code field} true it shows a text field with the keyboard first (BH3's spike: the
 * keyboard's own look at a copy). It refuses to run anywhere but an emulator, unless built with --lab-phone.
 */
public final class SensorFixture extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView text = new TextView(this);
        text.setPadding(48, 160, 48, 48);
        text.setText("Sensor fixture (lab)\n\nRecords the microphone and opens a camera when a lab run asks, keeps "
                + "nothing it records, and logs only times and counts.\n\n" + Build.MANUFACTURER + " " + Build.MODEL
                + ", Android " + Build.VERSION.RELEASE + (SensorFlags.LAB_PHONE ? "\nBuilt for the lab's phone." : ""));
        setContentView(text);
        handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handle(intent);
    }

    private void handle(Intent intent) {
        Bundle extras = intent == null ? null : intent.getExtras();
        if (extras == null || extras.getString("case") == null) return;
        SensorCase c = SensorCase.of(extras);
        if (!SensorWork.allowed()) {
            SensorWork.out(SensorWork.head(this, c, "activity") + " kind=refused why=not-an-emulator");
            finish();
            return;
        }
        // The extras are read once: an activity created again by Android must not run its case twice.
        intent.removeExtra("case");
        if (extras.getBoolean("field", false)) showField();
        if (extras.getBoolean("fgs", false) || "true".equals(extras.getString("fgs"))) {
            Intent service = new Intent(this, SensorService.class).putExtras(extras).putExtra("where", "fgs-visible");
            try {
                startForegroundService(service);
            } catch (RuntimeException e) {
                SensorWork.out(SensorWork.head(this, c, "fgs-visible") + " kind=fgs result=refused at=" + SensorWork.now()
                        + " error=" + SensorWork.error(e));
                SensorWork.done(this, c, "fgs-visible");
            }
            return;
        }
        new Thread(() -> SensorWork.run(this, c, "activity"), "fixture-case").start();
    }

    private void showField() {
        EditText field = new EditText(this);
        field.setPadding(48, 160, 48, 48);
        field.setHint("Sensor fixture (lab)");
        setContentView(field);
        field.requestFocus();
        field.postDelayed(() -> getSystemService(InputMethodManager.class).showSoftInput(field, 0), 500);
    }
}
