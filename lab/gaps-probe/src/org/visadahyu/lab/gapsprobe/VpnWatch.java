package org.visadahyu.lab.gapsprobe;

import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.IBinder;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * vpn-watch (M2, ADR 0048's one-vpn, parts "slot" and "owner"): two watchers, started by this app with no special
 * access, kept running across the run's
 * steps in a foreground service of this app, as appops-closed's watcher is kept. Step "start" starts them, step
 * "stop" ends them:
 * <ul>
 *   <li>AppOpsManager.startWatchingMode("android:activate_vpn", no package): each callback's op and package, with
 *       the time;</li>
 *   <li>a ConnectivityManager network callback for VPN networks: each one's availability and loss, with the time.</li>
 * </ul>
 * Lines: "vpn-watch start reader ...", "vpn-watch start ready mode=&lt;watching|error&gt; network=&lt;...&gt;", then "vpn-watch
 * watch mode op=... package=... time=&lt;ms, UTC epoch&gt;" and "vpn-watch watch network event=&lt;available|lost&gt; id=...
 * time=...", and at "stop": "vpn-watch stop end mode_callbacks=... network_callbacks=...". The step's own "done"
 * comes when the service was asked to start or stop; "ready" and "end" say that it did. The run starts each step in
 * a new task without stopping the app, so the service outlives the screens; a force-stop of the app ends it.
 */
final class VpnWatch {
    private static final String B = "vpn-watch";

    private VpnWatch() {}

    static void run(Context context, String step) {
        if (step.equals("start")) {
            VpnOwner.reader(context, B, step);
            context.startForegroundService(new Intent(context, Watcher.class));
        } else if (step.equals("stop")) {
            boolean stopped = context.stopService(new Intent(context, Watcher.class));
            GapsProbe.out(B, step, "stopped running=" + stopped);
        } else {
            GapsProbe.out(B, step, "unknown");
        }
    }

    /** The watchers' foreground service: watching from its start until it is stopped. */
    public static final class Watcher extends Service {
        private AppOpsManager ops;
        private AppOpsManager.OnOpChangedListener modes;
        private ConnectivityManager connectivity;
        private ConnectivityManager.NetworkCallback networks;
        private final AtomicInteger modeCallbacks = new AtomicInteger();
        private final AtomicInteger networkCallbacks = new AtomicInteger();

        @Override
        public IBinder onBind(Intent intent) {
            return null;
        }

        @Override
        public int onStartCommand(Intent intent, int flags, int startId) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                    new NotificationChannel("gaps", "Gaps probe (lab)", NotificationManager.IMPORTANCE_LOW));
            Notification notification = new Notification.Builder(this, "gaps").setContentTitle("Gaps probe (lab)")
                    .setSmallIcon(android.R.drawable.stat_notify_sync).build();
            if (Build.VERSION.SDK_INT >= 34) startForeground(2, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(2, notification);
            if (modes != null || networks != null) {
                GapsProbe.out(B, "start", "ready already=true");
                return START_NOT_STICKY;
            }
            String mode;
            try {
                ops = getSystemService(AppOpsManager.class);
                modes = (op, packageName) -> {
                    modeCallbacks.incrementAndGet();
                    GapsProbe.out(B, "watch", "mode op=" + op + " package=" + packageName + " time=" + System.currentTimeMillis());
                };
                ops.startWatchingMode("android:activate_vpn", null, modes);
                mode = "watching";
            } catch (Exception e) {
                modes = null;
                mode = "error " + VpnOwner.error(e);
            }
            String network;
            try {
                connectivity = getSystemService(ConnectivityManager.class);
                networks = new ConnectivityManager.NetworkCallback() {
                    @Override
                    public void onAvailable(Network n) {
                        networkCallbacks.incrementAndGet();
                        GapsProbe.out(B, "watch", "network event=available id=" + n + " time=" + System.currentTimeMillis());
                    }

                    @Override
                    public void onLost(Network n) {
                        networkCallbacks.incrementAndGet();
                        GapsProbe.out(B, "watch", "network event=lost id=" + n + " time=" + System.currentTimeMillis());
                    }
                };
                // A request's default capabilities include NOT_VPN: removed, so that it matches VPN networks.
                NetworkRequest request = new NetworkRequest.Builder()
                        .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                        .build();
                connectivity.registerNetworkCallback(request, networks);
                network = "watching";
            } catch (Exception e) {
                networks = null;
                network = "error " + VpnOwner.error(e);
            }
            GapsProbe.out(B, "start", "ready mode=" + mode + " network=" + network + " time=" + System.currentTimeMillis());
            return START_NOT_STICKY;
        }

        @Override
        public void onDestroy() {
            if (modes != null) {
                try {
                    ops.stopWatchingMode(modes);
                } catch (Exception e) {
                    GapsProbe.out(B, "stop", "mode " + VpnOwner.error(e));
                }
            }
            if (networks != null) {
                try {
                    connectivity.unregisterNetworkCallback(networks);
                } catch (Exception e) {
                    GapsProbe.out(B, "stop", "network " + VpnOwner.error(e));
                }
            }
            GapsProbe.out(B, "stop", "end mode_callbacks=" + modeCallbacks + " network_callbacks=" + networkCallbacks
                    + " time=" + System.currentTimeMillis());
            super.onDestroy();
        }
    }
}
