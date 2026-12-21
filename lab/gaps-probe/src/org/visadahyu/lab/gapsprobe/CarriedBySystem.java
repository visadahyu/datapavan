package org.visadahyu.lab.gapsprobe;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import java.net.InetAddress;
import java.util.Locale;
import java.net.UnknownHostException;

/**
 * carried-by-system: traffic that a component of Android carries for this app. "download" has the
 * download service fetch a fixed file from the lab's server; "tab" opens a page of the lab's server as
 * a Custom Tab, which the image's browser loads; "resolve" looks up names under .example (RFC 2606),
 * a new one each trial, so that no answer comes from a cache. The run reads which UID the network part was given
 * for each, against the capture. "cache" makes one lookup of the name the run's trial gives, for Android's shared
 * cache (the run has the probe and its peer, two UIDs, look the same name up): for the kind "answer", name
 * trial mod 6 of a fixed list of names that resolve (RFC 2606, section 3); for "nxdomain", a name that does not
 * exist, built here under a fixed reserved suffix from the trial and the run's token, which is checked first. It
 * logs the answer, whether its addresses are the lab's reference observer's own one alone (192.0.2.1, TEST-NET-1:
 * "testnet=yes", the witness that the reference observer answered the name, directly or through the cache), and how
 * long the lookup took. The probe takes no name from outside (ADR 0048, decision 3). On a phone each lookup of "resolve"
 * is made only inside a VPN, and no other step runs (PhoneMode).
 */
final class CarriedBySystem {
    /** The names of the kind "answer": RFC 2606's second-level names and their www. names. */
    static final String[] ANSWER_NAMES = {"example.com", "example.net", "example.org", "www.example.com", "www.example.net", "www.example.org"};
    /** The one address the lab's reference observer answers those names with (lab/gaps-observer, ObserverPackets). */
    static final String REFERENCE_ADDRESS = "192.0.2.1";

    private CarriedBySystem() {}

    static void run(Activity activity, String step, int trials, Intent intent, PhoneMode guard) throws Exception {
        if (step.equals("download")) download(activity);
        else if (step.equals("tab")) tab(activity);
        else if (step.startsWith("resolve")) resolve(step, trials, guard);
        else if (step.equals("cache")) cache(activity, intent.getStringExtra("kind"), intent.getIntExtra("trial", -1), intent.getStringExtra("token"));
    }

    /** The name of one cache trial, or null when the kind, the trial or the token is not one this probe makes. */
    static String cacheName(String kind, int trial, String token) {
        if (trial < 0 || trial > 9999) return null;
        if ("answer".equals(kind)) return ANSWER_NAMES[trial % ANSWER_NAMES.length];
        if ("nxdomain".equals(kind) && token != null && token.matches("[0-9a-z]{1,8}")) return "c" + trial + "-" + token + ".cache.gaps.example";
        return null;
    }

    private static void cache(Activity activity, String kind, int trial, String token) {
        String who = activity.getPackageName().endsWith(".peer") ? "peer" : "probe";
        String name = cacheName(kind, trial, token);
        String step = "cache-" + ("nxdomain".equals(kind) ? "nxdomain" : "answer");
        if (name == null) {
            GapsProbe.out("carried-by-system", step, "trial=" + trial + " who=" + who + " answer=refused");
            return;
        }
        long start = SystemClock.elapsedRealtimeNanos();
        String answer;
        String error = "-";
        boolean testNet = false;
        try {
            InetAddress[] addresses = InetAddress.getAllByName(name);
            answer = "address";
            testNet = addresses.length > 0;
            for (InetAddress a : addresses) testNet &= a.getHostAddress().equals(REFERENCE_ADDRESS);
        } catch (UnknownHostException e) {
            answer = "none";
            // The resolver's own exception, which says why there is no address (M2's one-vpn records it with each lookup).
            Throwable why = e.getCause() != null ? e.getCause() : e;
            error = GapsProbe.word(why.getClass().getSimpleName() + ":" + why.getMessage());
        }
        double ms = (SystemClock.elapsedRealtimeNanos() - start) / 1e6;
        GapsProbe.out("carried-by-system", step, "trial=" + trial + " who=" + who + " name=" + name + " answer=" + answer
                + " testnet=" + (testNet ? "yes" : "no") + " ms=" + String.format(Locale.ROOT, "%.3f", ms) + " error=" + error);
    }

    private static void download(Activity activity) throws InterruptedException {
        DownloadManager downloads = activity.getSystemService(DownloadManager.class);
        long id = downloads.enqueue(new DownloadManager.Request(Uri.parse("http://" + GapsProbe.LAB_HOST + ":8792/gaps/download"))
                .setDestinationInExternalFilesDir(activity, null, "gaps-download.bin"));
        for (int i = 0; i < 120; i++) {
            try (Cursor row = downloads.query(new DownloadManager.Query().setFilterById(id))) {
                if (row != null && row.moveToFirst()) {
                    int status = row.getInt(row.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                    if (status == DownloadManager.STATUS_SUCCESSFUL || status == DownloadManager.STATUS_FAILED) {
                        GapsProbe.out("carried-by-system", "download", "answer=" + (status == DownloadManager.STATUS_SUCCESSFUL ? "done" : "failed")
                                + " bytes=" + row.getLong(row.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                                + " reason=" + row.getInt(row.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)));
                        return;
                    }
                }
            }
            Thread.sleep(500);
        }
        GapsProbe.out("carried-by-system", "download", "answer=timeout");
    }

    private static void tab(Activity activity) {
        Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse("http://" + GapsProbe.LAB_HOST + ":8792/gaps/tab"));
        // The extra that makes a view intent a Custom Tab, from Custom Tabs' protocol, without its library.
        Bundle extras = new Bundle();
        extras.putBinder("android.support.customtabs.extra.SESSION", null);
        view.putExtras(extras);
        ResolveInfo handler = activity.getPackageManager().resolveActivity(view, 0);
        GapsProbe.out("carried-by-system", "tab", "handler=" + (handler == null ? "none" : handler.activityInfo.packageName));
        activity.startActivity(view);
    }

    private static void resolve(String step, int trials, PhoneMode guard) throws InterruptedException {
        String run = Long.toString(System.nanoTime() & 0xffffffL, 36);
        for (int i = 0; i < trials; i++) {
            if (!PhoneMode.may(guard, "carried-by-system", step, i)) return;
            String name = "t" + i + "-" + run + ".gaps.example";
            String answer;
            try {
                InetAddress.getAllByName(name);
                answer = "address";
            } catch (UnknownHostException e) {
                answer = "none";
            }
            GapsProbe.out("carried-by-system", step, "trial=" + i + " name=" + name + " answer=" + answer);
            Thread.sleep(200);
        }
    }
}
