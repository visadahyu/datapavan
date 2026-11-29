package org.visadahyu.datapavan.panicfixture;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

/**
 * The stranger's relay: started for a result by the connected app, it passes the action on to the responder with
 * {@code FLAG_ACTIVITY_FORWARD_RESULT}, so that the responder's {@code getCallingActivity()} names the connected app,
 * not this one, as another app with a TRIGGER activity could pass Ripple's launch on (W9, part 1, the audit's major 3).
 * The responder must see the flag and treat it as a stranger's.
 */
public final class Relay extends Activity {
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Intent intent = new Intent(getIntent().getStringExtra("action")).setPackage(getIntent().getStringExtra("target"))
                .addFlags(Intent.FLAG_ACTIVITY_FORWARD_RESULT);
        try {
            startActivity(intent);
            Log.i(Send.TAG, "relayed " + intent.getAction());
        } catch (RuntimeException e) {
            Log.i(Send.TAG, "relay refused " + e.getClass().getSimpleName());
        }
        finish();
    }
}
