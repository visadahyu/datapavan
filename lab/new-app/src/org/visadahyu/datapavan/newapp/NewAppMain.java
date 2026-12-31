package org.visadahyu.datapavan.newapp;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;

public class NewAppMain extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Something for a backup to hold.
        getSharedPreferences("kept", MODE_PRIVATE).edit().putInt("opened", 1).commit();
        Log.i(NewAppApp.TAG, "opened");
    }
}
