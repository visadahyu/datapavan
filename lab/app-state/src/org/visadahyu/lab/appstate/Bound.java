package org.visadahyu.lab.appstate;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** A service of the asked app's that others bind. */
public class Bound extends Service {
    @Override
    public IBinder onBind(Intent intent) {
        App.say("bound");
        return new android.os.Binder();
    }
}
