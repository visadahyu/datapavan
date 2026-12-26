package org.visadahyu.lab.bytefixture;

import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.ConnectivityManager;
import android.net.TrafficStats;
import android.os.Build;
import android.os.Process;
import android.os.SystemClock;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * One reading of Android's counts by the calls an app may make, as Datapavan makes them. The extra {@code what} says which:
 *
 * - {@code counts}: querySummary for Wi-Fi and for mobile data, with a null subscriber ID ({@code UsageReader}, ADR 0022),
 *   for the period from the extra {@code start} to {@code end}. Needs usage access, given over adb (appops set ...
 *   GET_USAGE_STATS allow);
 * - {@code tuns}: TrafficStats' counts of the VPN's interfaces, by each name one may have, which any app may ask from
 *   Android 12 on: what an interface's queue dropped is in its sent count. It asks for no app's count, so Android's 15
 *   seconds between two questions go on;
 * - {@code services}: the apps that hold UPDATE_DEVICE_STATS, with which an app may have Android count its traffic under
 *   another app's UID (TrafficStats.setThreadStatsUid): Android's download provider, Google Play services. Datapavan sees
 *   every app's permissions by QUERY_ALL_PACKAGES, and so does this.
 *
 * The result data, which {@code am broadcast} prints, has one line per fact:
 *
 *   me UID SDK | at WALL_MS ELAPSED_MS
 *   q wifi|mobile UID STATE RX TX RX_PACKETS TX_PACKETS     each UID
 *   tun NAME RX TX RX_PACKETS TX_PACKETS                    each name that Android has a count of
 *   service UID
 *   took MS
 */
public final class ByteReader extends BroadcastReceiver {
    private static final String CHARGES = "android.permission.UPDATE_DEVICE_STATS";
    /** Android names a VPN's interface by the first number that is free (jniCreate, "tun%d"). */
    private static final int NAMES = 16;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!ByteFlags.allowed()) {
            setResultData("refused not-an-emulator\n");
            return;
        }
        StringBuilder out = new StringBuilder();
        long began = SystemClock.elapsedRealtime();
        out.append("me ").append(Process.myUid()).append(' ').append(Build.VERSION.SDK_INT).append('\n');
        out.append("at ").append(System.currentTimeMillis()).append(' ').append(began).append('\n');
        String what = intent.getStringExtra("what");
        if ("counts".equals(what)) {
            NetworkStatsManager stats = context.getSystemService(NetworkStatsManager.class);
            long start = intent.getLongExtra("start", 0);
            long end = intent.getLongExtra("end", 0);
            summary(stats, ConnectivityManager.TYPE_WIFI, "wifi", start, end, out);
            summary(stats, ConnectivityManager.TYPE_MOBILE, "mobile", start, end, out);
        } else if ("tuns".equals(what)) {
            tuns(out);
        } else if ("services".equals(what)) {
            services(context, out);
        } else {
            out.append("error what ").append(what).append('\n');
        }
        out.append("took ").append(SystemClock.elapsedRealtime() - began).append('\n');
        setResultData(out.toString());
    }

    @SuppressWarnings("deprecation") // The network types are the documented arguments of querySummary.
    private static void summary(NetworkStatsManager stats, int type, String name, long start, long end, StringBuilder out) {
        Map<String, long[]> totals = new TreeMap<>();
        try (NetworkStats buckets = stats.querySummary(type, null, start, end)) {
            NetworkStats.Bucket bucket = new NetworkStats.Bucket();
            while (buckets.getNextBucket(bucket)) {
                long[] sum = totals.computeIfAbsent(bucket.getUid() + " " + bucket.getState(), k -> new long[4]);
                sum[0] += bucket.getRxBytes();
                sum[1] += bucket.getTxBytes();
                sum[2] += bucket.getRxPackets();
                sum[3] += bucket.getTxPackets();
            }
        } catch (Exception e) {
            out.append("error ").append(name).append(' ').append(ByteWork.error(e)).append('\n');
            return;
        }
        for (Map.Entry<String, long[]> e : totals.entrySet()) {
            long[] s = e.getValue();
            out.append("q ").append(name).append(' ').append(e.getKey()).append(' ').append(s[0]).append(' ').append(s[1])
                    .append(' ').append(s[2]).append(' ').append(s[3]).append('\n');
        }
    }

    private static void tuns(StringBuilder out) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            out.append("error tuns not-before-android-12\n");
            return;
        }
        for (int i = 0; i < NAMES; i++) {
            String name = "tun" + i;
            long[] s = {TrafficStats.getRxBytes(name), TrafficStats.getTxBytes(name), TrafficStats.getRxPackets(name),
                    TrafficStats.getTxPackets(name)};
            if (s[0] <= 0 && s[1] <= 0) continue;
            out.append("tun ").append(name);
            for (long n : s) out.append(' ').append(Math.max(0, n));
            out.append('\n');
        }
    }

    private static void services(Context context, StringBuilder out) {
        TreeSet<Integer> uids = new TreeSet<>();
        for (PackageInfo app : context.getPackageManager().getPackagesHoldingPermissions(new String[] {CHARGES}, 0)) {
            if (app.applicationInfo != null) uids.add(app.applicationInfo.uid);
        }
        for (int uid : uids) out.append("service ").append(uid).append('\n');
    }
}
