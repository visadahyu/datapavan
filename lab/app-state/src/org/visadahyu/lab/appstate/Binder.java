package org.visadahyu.lab.appstate;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;

/** A screen of the asker's that binds a service of the asked app's, as the launcher does for a widget's list. */
public class Binder extends Activity implements ServiceConnection {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String asked = "org.visadahyu.lab.appstate.asked";
        bindService(new Intent().setComponent(new ComponentName(asked, "org.visadahyu.lab.appstate.Bound")), this, BIND_AUTO_CREATE);
    }

    @Override protected void onDestroy() { unbindService(this); super.onDestroy(); }
    @Override public void onServiceConnected(ComponentName name, IBinder service) { }
    @Override public void onServiceDisconnected(ComponentName name) { }
}
