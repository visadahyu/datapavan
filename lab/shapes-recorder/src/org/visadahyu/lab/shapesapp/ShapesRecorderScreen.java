package org.visadahyu.lab.shapesapp;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

/**
 * Starts a session's service while the app is visible, as Android asks: am start with the extras peer, session and wait, and records where the
 * session's plan records. Only then is it the service of the kind microphone, so that an app that only sends does not declare itself a recorder in it.
 * Where it may run each build says by one small class of its own, and never by a word of its start: the ordinary one runs on an emulator alone
 * (emulator/), the phone's on one model alone (phone/). Anywhere else it says so and does nothing.
 */
abstract class ShapesRecorderScreen extends Activity {
    /** Whether this build may run here. */
    abstract boolean here();

    /** What its screen says where it may not. */
    abstract String elsewhere();

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        TextView view = new TextView(this);
        view.setPadding(48, 160, 48, 48);
        view.setText(here() ? "The shapes lab's recorder. What it hears is dropped as it comes; it sends made-up bytes to the lab's own peer." : elsewhere());
        setContentView(view);
        if (saved == null) begin(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        begin(intent);
    }

    private void begin(Intent intent) {
        if (intent.getStringExtra("session") == null || !here()) return;
        Class<?> service = intent.getBooleanExtra("records", false) ? ShapesRecorderService.class : ShapesLabService.class;
        startForegroundService(new Intent(this, service)
                .putExtra("peer", intent.getStringExtra("peer")).putExtra("session", intent.getStringExtra("session"))
                .putExtra("wait", intent.getIntExtra("wait", 0)));
    }
}
