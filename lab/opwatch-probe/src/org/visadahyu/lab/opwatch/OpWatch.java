package org.visadahyu.lab.opwatch;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.net.VpnService;
import android.os.Bundle;
import android.util.Log;

/**
 * The probe's one activity, and its log. Most steps run in the foreground service (Watcher), which adb starts with
 * "am start-foreground-service ... --es step NAME". Two steps need an activity, since Android 10 lets an app open a
 * screen only from the front:
 * - "vpn-prepare" asks Android to let this app be a VPN (VpnService.prepare). The consent dialog then shows, and its
 *   answer is logged. Experiment 2: does the consent fire the watcher of the other app?
 * - "open-settings" sends the user to Settings' page for one app and one kind of access, as an app that asks for it
 *   does (extras "action" and "target"). Experiment 8: what do the usage events name?
 *
 * Every result is one line of logcat under the tag OpWatch: "step fact key=value ...". Values hold no spaces.
 */
public final class OpWatch extends Activity {
    static final String TAG = "OpWatch";

    static void out(String step, String line) {
        Log.i(TAG, step + " " + line);
    }

    /** A value as one word: spaces become underscores, and it is cut at 160 characters. */
    static String word(Object value) {
        String text = String.valueOf(value).replaceAll("\\s+", "_");
        return text.length() > 160 ? text.substring(0, 160) : text;
    }

    private String step;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        step = String.valueOf(getIntent().getStringExtra("step"));
        if (state != null) return;
        try {
            if (step.equals("vpn-prepare")) {
                Intent consent = VpnService.prepare(this);
                if (consent == null) {
                    out(step, "answer=already-allowed pkg=" + getPackageName());
                    finish();
                    return;
                }
                out(step, "dialog=asked pkg=" + getPackageName());
                startActivityForResult(consent, 1);
            } else if (step.equals("open-settings")) {
                String action = getIntent().getStringExtra("action");
                String target = getIntent().getStringExtra("target");
                startActivity(new Intent(action, Uri.parse("package:" + target)));
                out(step, "sent action=" + action + " target=" + target + " at=" + System.currentTimeMillis());
                finish();
            } else {
                out(step, "unknown where=activity");
                finish();
            }
        } catch (RuntimeException e) {
            out(step, "error " + word(e));
            finish();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        out(step, "answer=" + (result == RESULT_OK ? "allowed" : "refused") + " pkg=" + getPackageName()
                + " at=" + System.currentTimeMillis());
        finish();
    }
}
