package org.visadahyu.lab.gapsfixture;

import android.os.Process;
import android.service.notification.NotificationListenerService;

/**
 * adb-trace (M3): the fixture's notification listener, the setting a run turns on over adb or through Android's
 * notification-access screen. It logs only its own connection and disconnection, "fixture listener
 * event=connected|disconnected connects=&lt;n&gt; disconnects=&lt;n&gt; at=&lt;UTC&gt;", and keeps their counts for the
 * fixture's own read of its state (FixtureAdbTrace, "self kind=listener"). It overrides none of the callbacks that
 * deliver notifications, so it reads none.
 */
public final class FixtureListener extends NotificationListenerService {
    static volatile boolean connected;
    static volatile int connects;
    static volatile int disconnects;

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        connected = true;
        connects++;
        GapsFixture.out("listener event=connected connects=" + connects + " disconnects=" + disconnects + " pid=" + Process.myPid()
                + GapsFixture.at());
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        connected = false;
        disconnects++;
        GapsFixture.out("listener event=disconnected connects=" + connects + " disconnects=" + disconnects + " pid=" + Process.myPid()
                + GapsFixture.at());
    }
}
