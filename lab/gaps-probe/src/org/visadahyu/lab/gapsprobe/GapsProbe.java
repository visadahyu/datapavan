package org.visadahyu.lab.gapsprobe;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.WindowManager;

/**
 * Started by lab/run.sh with the extras "behaviour", "step" and "trials" (ADR 0048, decision 2). Each
 * behaviour is one file of this package and writes its results as lines of logcat under the tag
 * GapsProbe: "behaviour step what key=value ...", then "behaviour step done". Values hold no spaces.
 * The activity stays open until the run stops the app. On a phone (M6) PhoneMode says which steps run and guards
 * each trial, and the screen stays on while this activity is on it.
 */
public final class GapsProbe extends Activity {
    /** The lab's own server, on the computer that runs the emulator. */
    static final String LAB_HOST = "10.0.2.2";

    private String behaviour;
    private String step;
    private boolean clipped;

    static void out(String behaviour, String step, String line) {
        Log.i("GapsProbe", behaviour + " " + step + " " + line);
    }

    /** A value as one word: spaces become underscores, and it is cut at 160 characters. */
    static String word(Object value) {
        String text = String.valueOf(value).replaceAll("\\s+", "_");
        return text.length() > 160 ? text.substring(0, 160) : text;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        behaviour = String.valueOf(getIntent().getStringExtra("behaviour"));
        step = String.valueOf(getIntent().getStringExtra("step"));
        int trials = Math.max(1, Math.min(1000, getIntent().getIntExtra("trials", 1)));
        // This build's package, target SDK and flags (M2's readers are this code built again), under a tag of its own.
        Log.i("GapsReader", VpnOwner.readerLine(this));
        // Android may create the activity again, as on Android 14 just after a start: the step runs once.
        if (state != null) {
            clipped = true;
            return;
        }
        PhoneMode phone = PhoneMode.of(this);
        if (phone != null) {
            // Never a clip on a phone, whatever is asked: it would take the place of its owner's.
            clipped = true;
            if (!PhoneMode.allows(behaviour, step, getIntent().getBooleanExtra("attended", false))) {
                out(word(behaviour), word(step), "refused phone=yes");
                return;
            }
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        if (behaviour.equals("webview")) {
            WebViewOrigin.load(this);
            return;
        }
        if (behaviour.equals("indicators")) {
            if (phone != null) IndicatorsControl.run(this, step);
            return;
        }
        new Thread(() -> {
            try {
                switch (behaviour) {
                    case "vpn-seen": VpnSeen.run(this, step, phone != null); break;
                    case "appops-closed": AppOpsClosed.run(this, step, getIntent().getStringExtra("as"), phone != null); break;
                    case "proc-net": ProcNet.run(step); break;
                    case "loopback": LoopbackExchange.run(step); break;
                    case "carried-by-system": CarriedBySystem.run(this, step, trials, getIntent(), phone); break;
                    case "short-lived": ShortLived.run(step, trials, phone); break;
                    case "vpn-owner": VpnOwner.run(this, step, getIntent()); break;
                    case "vpn-watch": VpnWatch.run(this, step); break;
                    case "adb-trace": AdbTrace.run(this, step); break;
                    case "lockdown": Lockdown.run(step); break;
                    default: out(behaviour, step, "unknown");
                }
            } catch (Throwable t) {
                out(behaviour, step, "error " + word(t));
            }
            out(behaviour, step, "done");
        }, "gaps-probe").start();
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        // Android 10 and later: only the focused app writes and reads the clipboard.
        if (focus && behaviour.equals("indicators") && !clipped) {
            clipped = true;
            IndicatorsClip.set(this, step);
            out(behaviour, step, "done");
        }
    }
}
