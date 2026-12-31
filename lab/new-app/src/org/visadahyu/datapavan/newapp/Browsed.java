package org.visadahyu.datapavan.newapp;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

/** What a car or a watch looks for among the installed apps. */
public class Browsed extends Service {
    @Override
    public IBinder onBind(Intent intent) {
        Log.i(App.TAG, "browsed");
        return null;
    }
}
