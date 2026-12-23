package org.visadahyu.lab.connfixture;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

/**
 * Starts the app's role while it is on screen, as a user who opens an app does (lab/own-connection/run.sh: {@code am start}
 * with the role in the extras). The extra {@code hold} says what keeps the process after it leaves the screen: {@code fgs}, a
 * foreground service; {@code service}, a service without a notification; {@code none}, nothing.
 */
public final class ConnFixture extends Activity {
    private Bundle asked;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView text = new TextView(this);
        text.setPadding(48, 160, 48, 48);
        text.setText("Connection fixture (lab)\n\n" + getPackageName() + "\n\nKeeps or makes connections to the lab's own server "
                + "when a lab run asks, and logs their times.");
        setContentView(text);
        handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handle(intent);
    }

    /** When the app came to the screen: from then until it left, with ADR 0046's grace, it is in use. */
    @Override
    protected void onResume() {
        super.onResume();
        if (asked != null) ConnWork.shown(ConnWork.asked(asked));
    }

    /** When the app left the screen: from then on, with ADR 0046's grace, it is not in use. */
    @Override
    protected void onStop() {
        super.onStop();
        if (asked != null) ConnWork.left(ConnWork.asked(asked));
    }

    private void handle(Intent intent) {
        Bundle extras = intent == null ? null : intent.getExtras();
        if (extras == null || extras.getString("role") == null) return;
        asked = extras;
        String hold = extras.getString("hold", "none");
        if (hold.equals("none")) {
            ConnWork.start(getApplicationContext(), ConnWork.asked(extras));
            return;
        }
        Intent service = new Intent(this, ConnService.class).putExtras(extras);
        if (hold.equals("fgs")) startForegroundService(service);
        else startService(service);
    }
}
