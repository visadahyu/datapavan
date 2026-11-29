package org.visadahyu.lab.gapsobserver;

import android.app.Activity;
import android.content.Intent;
import android.net.VpnService;
import android.os.Bundle;
import android.util.Log;

/**
 * Started by lab/run.sh with the extras "routes" (lab or all) and "apps" (lab or every): starts the reference
 * observer's VPN, which the run has allowed without the consent dialog (appops ACTIVATE_VPN, on its own emulator),
 * and closes. If Android still asks
 * for consent, it says so and starts nothing: the run accepts no dialog for anyone.
 */
public final class GapsObserver extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (VpnService.prepare(this) != null) {
            Log.i(ObserverService.TAG, "observer consent needed");
        } else {
            startService(new Intent(this, ObserverService.class)
                    .putExtra("routes", "all".equals(getIntent().getStringExtra("routes")) ? "all" : "lab")
                    .putExtra("apps", "every".equals(getIntent().getStringExtra("apps")) ? "every" : "lab"));
        }
        finish();
    }
}
