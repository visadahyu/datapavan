package org.visadahyu.lab.gapsfixture;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The fixture on a lab phone (ADR 0048, decision 5 and its amendment of 2026-12-22), started by
 * lab/run-phone-attended.sh. It shows the device and waits for a person's tap on "Confirm"; only then does it what the
 * extra "reads" lists, in order: contacts and media (the lab's own contact and picture alone), mic (the extra
 * "mic_s", 1 to 10 seconds) and socket. It knows nothing else, whatever it is asked. Each result is one line of logcat under the
 * tag GapsFixture; a time there is "t", the milliseconds since the session's start, which the extra "t0" names.
 *
 * One tap is all it takes: a screen that Android makes again offers no second one, whose reads and microphone would come beside the
 * session's own. It shows the device by its maker, model and build; an app cannot read a serial since Android 10.
 */
public final class PhoneFixture extends Activity {
    private static long start;
    /** Whether the person's tap came already in this process, whichever screen had it; only the screen's thread looks. */
    private static boolean confirmed;

    static void out(String line) {
        Log.i("GapsFixture", "fixture " + line);
    }

    /** Now, in milliseconds since the session's start; never a time of day. */
    static long t() {
        return System.currentTimeMillis() - start;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        start = getIntent().getLongExtra("t0", System.currentTimeMillis());
        // The person has a minute and a half to tap: the phone does not sleep meanwhile.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setPadding(48, 160, 48, 48);
        TextView text = new TextView(this);
        text.setText("Gaps fixture (lab)\n\nThis app reads test data that the lab put on this phone, and records only that each "
                + "read happened. It cannot read your messages, your calls or what you copied, and asks for no contact or "
                + "picture but the lab's.\n\nNow: " + reads() + "\n\nDevice: " + Build.MANUFACTURER + " " + Build.MODEL + "\nBuild: " + Build.FINGERPRINT);
        Button confirm = new Button(this);
        confirm.setText("Confirm");
        confirm.setEnabled(!confirmed);
        confirm.setOnClickListener(v -> {
            if (confirmed) return;
            confirmed = true;
            confirm.setEnabled(false);
            out("confirmed t=" + t());
            new Thread(this::run, "gaps-fixture").start();
        });
        screen.addView(text);
        screen.addView(confirm);
        setContentView(screen);
        if (!confirmed) out("waiting confirm");
    }

    private String reads() {
        return String.valueOf(getIntent().getStringExtra("reads"));
    }

    private void run() {
        for (String kind : reads().split(",")) {
            switch (kind) {
                case "contacts": case "media": PhoneFixtureReads.read(this, kind); break;
                case "mic": PhoneFixtureMicrophone.record(Math.max(1, Math.min(10, getIntent().getIntExtra("mic_s", 1)))); break;
                case "socket": PhoneFixtureSocket.attempt(); break;
                default: out("refused kind");
            }
        }
        out("done");
    }
}
