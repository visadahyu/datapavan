// SPDX-License-Identifier: Apache-2.0
package org.visadahyu.lab.vpndeath;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Locale;

/** Says, five times a second, whether a VPN is there, which processes run, and whether a new connection leaves outside it. */
public final class MainActivity extends Activity {
    static final String TAG = "VpnDeath";
    /** The computer that runs the emulator; a server of run.sh answers there. */
    private static final InetSocketAddress HOST = new InetSocketAddress("10.0.2.2", 8790);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Watched vpn = new Watched("vpn"), vpnProcess = new Watched("vpnProcess"), control = new Watched("control");
    private volatile boolean answered, stopped;
    private TextView network, process, ordinary, connection;

    /** Something that is there or not, and since when. */
    private static final class Watched {
        final String name;
        long since = SystemClock.elapsedRealtime(), lastGap = -1;
        int value;
        boolean seen;

        Watched(String name) {
            this.name = name;
        }

        void set(int now) {
            long at = SystemClock.elapsedRealtime();
            if (seen && now == value) return;
            if (seen && value == 0) lastGap = at - since;
            Log.i(TAG, "state " + name + "=" + now + (seen ? " after=" + (at - since) : ""));
            seen = true;
            value = now;
            since = at;
        }

        String forSeconds() {
            return String.format(Locale.US, "%.1f s", (SystemClock.elapsedRealtime() - since) / 1000.0);
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(48, 160, 48, 48);
        line(page, 20).setText("Android " + Build.VERSION.RELEASE + ", " + Build.ID + "\nissue 599500888");
        network = line(page, 30);
        process = line(page, 20);
        ordinary = line(page, 20);
        connection = line(page, 20);
        setContentView(page);
        startService(new Intent(this, ControlService.class));
        // Null where the user, or adb's appops, has agreed to this app's VPN.
        if (VpnService.prepare(this) == null) startService(new Intent(this, SampleVpnService.class));
        else Log.i(TAG, "no consent to a VPN");
        new Thread(this::connect, "connect").start();
        handler.post(this::look);
    }

    private TextView line(LinearLayout page, int size) {
        TextView text = new TextView(this);
        text.setTextSize(size);
        text.setPadding(0, 0, 0, 48);
        page.addView(text);
        return text;
    }

    private void look() {
        if (stopped) return;
        vpn.set(vpnThere() ? 1 : 0);
        vpnProcess.set(pidOf(":vpn"));
        control.set(pidOf(":control"));
        say(network, vpn.value != 0, vpn.value != 0 ? "VPN is up" : "NO VPN for " + vpn.forSeconds());
        say(process, vpnProcess.value != 0, "VpnService (started, START_STICKY, always-on):\n"
                + (vpnProcess.value != 0 ? "runs, pid " + vpnProcess.value : "process dead, not restarted for " + vpnProcess.forSeconds()));
        say(ordinary, control.value != 0, "Ordinary service (started, START_STICKY):\n"
                + (control.value != 0 ? "runs, pid " + control.value : "process dead for " + control.forSeconds())
                + (control.lastGap >= 0 ? String.format(Locale.US, "\nrestarted by Android after %.1f s", control.lastGap / 1000.0) : ""));
        say(connection, !answered, "A new connection every second:\n" + (answered ? "answered, OUTSIDE the VPN" : "goes into the VPN (this sample answers nothing)"));
        handler.postDelayed(this::look, 200);
    }

    private static void say(TextView view, boolean right, String text) {
        view.setTextColor(right ? Color.rgb(0x66, 0xdd, 0x88) : Color.rgb(0xff, 0x77, 0x66));
        view.setText(text);
    }

    private boolean vpnThere() {
        ConnectivityManager manager = getSystemService(ConnectivityManager.class);
        for (Network one : manager.getAllNetworks()) {
            NetworkCapabilities can = manager.getNetworkCapabilities(one);
            if (can != null && can.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return true;
        }
        return false;
    }

    private int pidOf(String suffix) {
        for (ActivityManager.RunningAppProcessInfo one : getSystemService(ActivityManager.class).getRunningAppProcesses()) {
            if (one.processName.endsWith(suffix)) return one.pid;
        }
        return 0;
    }

    private void connect() {
        while (!stopped) {
            boolean now;
            try (Socket socket = new Socket()) {
                socket.connect(HOST, 800);
                now = socket.getInputStream().read() == 'o';
            } catch (IOException refusedOrLate) {
                now = false;
            }
            if (now != answered) Log.i(TAG, "state outside=" + now);
            answered = now;
            SystemClock.sleep(200);
        }
    }

    @Override
    protected void onDestroy() {
        stopped = true;
        super.onDestroy();
    }
}
