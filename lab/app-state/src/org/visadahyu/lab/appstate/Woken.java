package org.visadahyu.lab.appstate;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** A broadcast that wakes the asked app with no screen, as a push does. */
public class Woken extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        App.say("woken");
    }
}
