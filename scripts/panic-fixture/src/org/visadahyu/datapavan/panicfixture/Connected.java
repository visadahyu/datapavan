package org.visadahyu.datapavan.panicfixture;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;

/**
 * A trigger app's CONNECT and DISCONNECT activity, as PanicKit's {@code PanicTrigger.checkForConnectIntent} reads them:
 * the responder that started it for a result is now connected or not. It logs who, as {@code connected PACKAGE} or
 * {@code disconnected PACKAGE}, and says yes.
 */
public final class Connected extends Activity {
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        String caller = getCallingActivity() == null ? "-" : getCallingActivity().getPackageName();
        boolean connect = "info.guardianproject.panic.action.CONNECT".equals(getIntent().getAction());
        Log.i(Send.TAG, (connect ? "connected " : "disconnected ") + caller);
        setResult(RESULT_OK);
        finish();
    }
}
