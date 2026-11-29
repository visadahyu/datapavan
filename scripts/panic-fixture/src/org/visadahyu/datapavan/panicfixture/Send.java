package org.visadahyu.datapavan.panicfixture;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

/**
 * Sends one PanicKit action to the responder named by the extra {@code target} (a package), as PanicKit's
 * {@code PanicTrigger.sendTrigger} does: {@code action} is trigger, connect or disconnect; {@code how} is result (the
 * default, {@code startActivityForResult}, which lets the responder read the sender) or plain ({@code startActivity},
 * which does not). With {@code how} relay, the action goes through the stranger's {@link Relay} ({@code relay}, a
 * package), started for a result, which passes it on with {@code FLAG_ACTIVITY_FORWARD_RESULT}. Each answer is logged
 * under the tag DatapavanPanicFixture as {@code answer ACTION CODE PACKAGE}, the package telling .a's from .b's.
 */
public final class Send extends Activity {
    static final String TAG = "DatapavanPanicFixture";
    private String action;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        // Made again while it waits (Android 10 does so as the responder's tasks close): the answer still names its action.
        action = getIntent().getStringExtra("action");
        if (saved != null) return;
        String target = getIntent().getStringExtra("target");
        String how = getIntent().getStringExtra("how");
        String name = "info.guardianproject.panic.action." + (action == null ? "TRIGGER" : action.toUpperCase(java.util.Locale.ROOT));
        Intent intent = new Intent(name).setPackage(target);
        try {
            if ("plain".equals(how)) {
                startActivity(intent);
                Log.i(TAG, "sent " + action + " plain");
                finish();
            } else if ("relay".equals(how)) {
                Intent relay = new Intent().setComponent(new ComponentName(getIntent().getStringExtra("relay"), "org.visadahyu.datapavan.panicfixture.Relay"))
                        .putExtra("action", name).putExtra("target", target);
                startActivityForResult(relay, 1);
                Log.i(TAG, "sent " + action + " relay");
            } else {
                startActivityForResult(intent, 1);
                Log.i(TAG, "sent " + action + " result");
            }
        } catch (RuntimeException e) {
            Log.i(TAG, "answer " + action + " refused " + e.getClass().getSimpleName());
            finish();
        }
    }

    @Override
    protected void onActivityResult(int request, int code, Intent data) {
        Log.i(TAG, "answer " + action + " " + (code == RESULT_OK ? "ok" : "canceled") + " " + getPackageName());
        finish();
    }
}
