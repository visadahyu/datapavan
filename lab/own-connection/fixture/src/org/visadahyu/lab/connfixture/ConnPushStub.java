package org.visadahyu.lab.connfixture;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;

/**
 * What the push fixtures' manifests name as the components of a push service (fixture/push, fixture/pushes): they do
 * nothing, since no app of the lab's is registered with any push service, so none ever sends them anything.
 */
public final class ConnPushStub {
    private ConnPushStub() {}

    /** Stands for an app's messaging service. */
    public static final class Messages extends Service {
        @Override
        public IBinder onBind(Intent intent) {
            return null;
        }
    }

    /** Stands for an app's receiver of messages. */
    public static final class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            // Nothing comes.
        }
    }
}
