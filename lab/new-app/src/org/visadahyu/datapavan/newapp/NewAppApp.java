package org.visadahyu.datapavan.newapp;

import android.app.Application;
import android.util.Log;

/** Its process started, by whatever: from here on its code could send. */
public class NewAppApp extends Application {
    static final String TAG = "DatapavanNewApp";

    @Override
    public void onCreate() {
        super.onCreate();
        Log.i(TAG, "started");
    }
}
