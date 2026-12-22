// SPDX-License-Identifier: Apache-2.0
package org.visadahyu.lab.vpndeath;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.Process;
import android.util.Log;

/** An ordinary service, started and sticky as the VPN's, for comparison: Android starts it again after its process dies. */
public final class ControlService extends Service {
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.i(MainActivity.TAG, "control onStartCommand pid=" + Process.myPid() + " intent=" + (intent == null ? "null" : "given"));
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
