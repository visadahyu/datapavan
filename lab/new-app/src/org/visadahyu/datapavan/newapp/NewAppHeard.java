package org.visadahyu.datapavan.newapp;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class NewAppHeard extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Log.i(NewAppApp.TAG, "heard " + intent.getAction());
    }
}
