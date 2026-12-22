// SPDX-License-Identifier: Apache-2.0
package org.visadahyu.lab.vpndeath;

import android.content.Intent;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.util.Log;

/** A tunnel for every app that carries nothing: while it is up, no connection is answered. Started, and sticky. */
public final class SampleVpnService extends VpnService {
    private ParcelFileDescriptor tunnel;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (tunnel == null) {
            tunnel = new Builder().setSession("VPN death sample").addAddress("10.111.0.2", 32).addRoute("0.0.0.0", 0).establish();
        }
        Log.i(MainActivity.TAG, "vpn onStartCommand pid=" + Process.myPid() + " intent=" + (intent == null ? "null" : intent.getAction())
                + " tunnel=" + (tunnel != null) + " alwaysOn=" + isAlwaysOn() + " lockdown=" + isLockdownEnabled());
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        Log.i(MainActivity.TAG, "vpn onDestroy");
        super.onDestroy();
    }
}
