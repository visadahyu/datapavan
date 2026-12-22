package org.visadahyu.lab.bytefixture;

import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.TrafficStats;
import android.os.Build;
import android.os.Process;
import android.os.SystemClock;
import java.util.Map;
import java.util.TreeMap;

/**
 * One reading of Android's counts by the calls an app may make with usage access, as Datapavan makes them
 * ({@code UsageReader}, ADR 0022: querySummary for Wi-Fi and for mobile data, with a null subscriber ID), for the period
 * from the extra {@code start} to {@code end}, and, where {@code from} is given, for the period from it to now. The
 * result data, which {@code am broadcast} prints, has one line per fact:
 *
 *   me UID SDK | at WALL_MS ELAPSED_MS | totals RX TX MOBILE_RX MOBILE_TX (TrafficStats, before the queries)
 *   q WINDOW wifi|mobile UID STATE RX TX RX_PACKETS TX_PACKETS     each UID, or with the extra "uids" those alone
 *   tags RESULT                     what the call for another app's traffic by tag says (its downloads by Android)
 *   vpn RESULT                      what the same call says when asked for the VPN's network
 *   tun NAME RX TX                  from Android 12, TrafficStats' count of the interface of the VPN this app is in
 *   service UID                     with the extra "services": each app that may charge its traffic to another's UID
 *   took MS
 *
 * Needs usage access, given over adb (appops set ... GET_USAGE_STATS allow).
 */
public final class ByteReader extends BroadcastReceiver {
    /** The tag of Android's downloads (TrafficStats.TAG_SYSTEM_DOWNLOAD). */
    private static final int DOWNLOADS = 0xFFFFFF01;
    private static final String CHARGES = "android.permission.UPDATE_DEVICE_STATS";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!ByteFlags.allowed()) {
            setResultData("refused not-an-emulator\n");
            return;
        }
        long start = intent.getLongExtra("start", 0);
        long end = intent.getLongExtra("end", 0);
        long from = intent.getLongExtra("from", 0);
        String uids = intent.getStringExtra("uids");
        boolean all = intent.getBooleanExtra("all", false);
        StringBuilder out = new StringBuilder();
        long began = SystemClock.elapsedRealtime();
        long now = System.currentTimeMillis();
        out.append("me ").append(Process.myUid()).append(' ').append(Build.VERSION.SDK_INT).append('\n');
        out.append("at ").append(now).append(' ').append(began).append('\n');
        out.append("totals ").append(TrafficStats.getTotalRxBytes()).append(' ').append(TrafficStats.getTotalTxBytes())
                .append(' ').append(TrafficStats.getMobileRxBytes()).append(' ').append(TrafficStats.getMobileTxBytes()).append('\n');
        NetworkStatsManager stats = context.getSystemService(NetworkStatsManager.class);
        String[] only = uids == null || uids.isEmpty() ? new String[0] : uids.split("/");
        summary(stats, ConnectivityManager.TYPE_WIFI, "wifi", 0, start, end, all ? null : only, out);
        summary(stats, ConnectivityManager.TYPE_MOBILE, "mobile", 0, start, end, all ? null : only, out);
        if (from > 0) {
            summary(stats, ConnectivityManager.TYPE_WIFI, "wifi", 1, from, now, only, out);
            summary(stats, ConnectivityManager.TYPE_MOBILE, "mobile", 1, from, now, only, out);
        }
        if (only.length > 0) out.append("tags ").append(tags(stats, start, end, Integer.parseInt(only[0]))).append('\n');
        out.append("vpn ").append(vpn(stats, start, end)).append('\n');
        tun(context, out);
        if (intent.getBooleanExtra("services", false)) services(context, out);
        out.append("took ").append(SystemClock.elapsedRealtime() - began).append('\n');
        setResultData(out.toString());
    }

    @SuppressWarnings("deprecation") // The network types are the documented arguments of querySummary.
    private static void summary(NetworkStatsManager stats, int type, String name, int window, long start, long end,
                                String[] only, StringBuilder out) {
        Map<String, long[]> totals = new TreeMap<>();
        try (NetworkStats buckets = stats.querySummary(type, null, start, end)) {
            NetworkStats.Bucket bucket = new NetworkStats.Bucket();
            while (buckets.getNextBucket(bucket)) {
                String uid = String.valueOf(bucket.getUid());
                if (only != null && !java.util.Arrays.asList(only).contains(uid)) continue;
                long[] sum = totals.computeIfAbsent(uid + " " + bucket.getState(), k -> new long[4]);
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
            out.append("q ").append(window).append(' ').append(name).append(' ').append(e.getKey()).append(' ').append(s[0])
                    .append(' ').append(s[1]).append(' ').append(s[2]).append(' ').append(s[3]).append('\n');
        }
    }

    /** Whether an app may read another's traffic by tag: refused on Android 10 to 16 (run 50966200597). */
    @SuppressWarnings("deprecation")
    private static String tags(NetworkStatsManager stats, long start, long end, int uid) {
        try (NetworkStats buckets = stats.queryDetailsForUidTag(ConnectivityManager.TYPE_WIFI, null, start, end, uid, DOWNLOADS)) {
            return buckets == null ? "null" : "answered";
        } catch (Exception e) {
            return "refused-" + ByteWork.error(e);
        }
    }

    /** The VPN's interface as TrafficStats counts it, which any app may ask from Android 12: what its queue dropped is in it. */
    private static void tun(Context context, StringBuilder out) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        LinkProperties link = manager.getLinkProperties(manager.getActiveNetwork());
        String name = link == null ? null : link.getInterfaceName();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || name == null || !name.startsWith("tun")) return;
        out.append("tun ").append(name).append(' ').append(TrafficStats.getRxBytes(name)).append(' ')
                .append(TrafficStats.getTxBytes(name)).append('\n');
    }

    /**
     * The apps that hold UPDATE_DEVICE_STATS, with which an app may have Android count its traffic under another app's UID
     * (TrafficStats.setThreadStatsUid): Android's download provider, Google Play services. Datapavan sees every app's
     * permissions by QUERY_ALL_PACKAGES, and so does this.
     */
    private static void services(Context context, StringBuilder out) {
        java.util.TreeSet<Integer> uids = new java.util.TreeSet<>();
        for (PackageInfo app : context.getPackageManager().getPackagesHoldingPermissions(new String[] {CHARGES}, 0)) {
            if (app.applicationInfo != null) uids.add(app.applicationInfo.uid);
        }
        for (int uid : uids) out.append("service ").append(uid).append('\n');
    }

    /** Whether the public call gives the VPN's own network, where Android keeps an inside app's bytes. */
    @SuppressWarnings("deprecation")
    private static String vpn(NetworkStatsManager stats, long start, long end) {
        try (NetworkStats buckets = stats.querySummary(ConnectivityManager.TYPE_VPN, null, start, end)) {
            if (buckets == null) return "null";
            NetworkStats.Bucket bucket = new NetworkStats.Bucket();
            int n = 0;
            while (buckets.getNextBucket(bucket)) n++;
            return "buckets-" + n;
        } catch (Exception e) {
            return "refused-" + ByteWork.error(e);
        }
    }
}
