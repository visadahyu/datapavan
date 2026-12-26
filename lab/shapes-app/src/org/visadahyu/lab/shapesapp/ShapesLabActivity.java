package org.visadahyu.lab.shapesapp;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

/** Starts a session's service while the app is visible, as Android asks: am start with the extras peer and session, awake for a wake lock, and wait for so many seconds
 * before it begins, in which the screen may be turned off: from what is not visible no such service may be started. */
public final class ShapesLabActivity extends Activity {
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        TextView view = new TextView(this);
        view.setPadding(48, 160, 48, 48);
        view.setText("The shapes lab's sender. It sends made-up bytes to the lab's own peer.");
        setContentView(view);
        if (saved == null) begin(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        begin(intent);
    }

    private void begin(Intent intent) {
        if (intent.getStringExtra("session") == null) return;
        startForegroundService(new Intent(this, ShapesLabService.class)
                .putExtra("peer", intent.getStringExtra("peer")).putExtra("session", intent.getStringExtra("session"))
                .putExtra("awake", intent.getBooleanExtra("awake", false)).putExtra("wait", intent.getIntExtra("wait", 0)));
    }
}
