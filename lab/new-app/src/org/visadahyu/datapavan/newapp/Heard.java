package org.visadahyu.datapavan.newapp;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class Heard extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Log.i(App.TAG, "heard " + intent.getAction());
    }
}
