package org.visadahyu.datapavan.testtool;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.util.Log;

/**
 * A launcher entry, so that the network part can see the test tool as it sees the apps a user can open. With the
 * extra "clip64" (Base64), it puts that text on the clipboard first, as a user copying a configuration would, so
 * that a real tool can import it (W6's lab, docs/spikes/2026-11-real-tools.md): only an app on screen
 * may write the clipboard.
 *
 * With the extra "read_clip" (a word that names the reading), it reads the clipboard instead, once its window has the
 * focus (Android 10 and later let only the app in focus read it), and logs under the tag DatapavanTestToolClip either
 * "clip WORD none" or "clip WORD sensitive=BOOL text=TEXT": scripts/verify-profile.sh checks that a value copied from
 * Datapavan is marked sensitive under ADR 0047's profile and is gone after a wipe (W9 part 1's review C3).
 */
public final class ToolActivity extends Activity {
    private static final String TAG = "DatapavanTestToolClip";
    // ClipDescription.EXTRA_IS_SENSITIVE from Android 13; the same string before, which some keyboards read.
    private static final String SENSITIVE = "android.content.extra.IS_SENSITIVE";

    private String reading;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        reading = getIntent().getStringExtra("read_clip");
        if (reading != null) return;
        // Base64, so that a configuration's quotes and braces survive adb's shell.
        String encoded = getIntent().getStringExtra("clip64");
        String clip = encoded == null ? null
                : new String(android.util.Base64.decode(encoded, android.util.Base64.DEFAULT), java.nio.charset.StandardCharsets.UTF_8);
        if (clip != null) {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("config", clip));
        }
        finish();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (reading == null || !hasFocus) return;
        String word = reading;
        reading = null;
        ClipData clip = getSystemService(ClipboardManager.class).getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            Log.i(TAG, "clip " + word + " none");
        } else {
            PersistableBundle extras = clip.getDescription().getExtras();
            boolean sensitive = extras != null && extras.getBoolean(SENSITIVE, false);
            CharSequence text = clip.getItemAt(0).getText();
            Log.i(TAG, "clip " + word + " sensitive=" + sensitive + " text=" + (text == null ? "" : text));
        }
        finish();
    }
}
