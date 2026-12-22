package org.visadahyu.lab.bytefixture;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.TextView;

/**
 * Moves the bytes a case asks for (lab/byte-count/run.sh: {@code am start} with the case in the extras), on a thread,
 * while it is on screen or covered by the other fixture. {@link ByteWork} says what a case can ask.
 */
public final class ByteFixture extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView text = new TextView(this);
        text.setPadding(48, 160, 48, 48);
        text.setText("Byte fixture (lab)\n\n" + getPackageName() + "\n\nMoves made-up bytes to and from the lab's own "
                + "server when a lab run asks, and logs how many.");
        setContentView(text);
        // The screen stays on while a case runs, on a phone too.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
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
        if (extras != null && extras.getString("halt") != null) ByteStream.halt(extras.getString("run"), extras.getString("halt"));
        if (extras == null || extras.getString("case") == null) return;
        // Read once: an activity created again by Android must not run its case twice.
        intent.removeExtra("case");
        ByteWork work = new ByteWork(getApplicationContext(), extras);
        new Thread(work, "fixture-case").start();
    }
}
