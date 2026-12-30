package org.visadahyu.lab.appstate;

import android.app.Application;
import android.os.SystemClock;
import android.util.Log;

/** Says when this app's own code first runs, which is the first moment it could open a connection. */
public class App extends Application {
    static final String TAG = "AppState";

    static void say(String what) {
        Log.i(TAG, "own " + what + " " + SystemClock.elapsedRealtimeNanos() / 1000);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        say("process");
    }
}
