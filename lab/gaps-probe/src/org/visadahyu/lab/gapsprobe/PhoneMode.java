package org.visadahyu.lab.gapsprobe;

import android.app.Activity;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import java.util.Set;

/**
 * The probe on a phone (M6, ADR 0048's amendment of 2026-12-21). An emulator's network ends in the lab's capture; a
 * phone's is somebody's own. So on a phone, which is any device that is not an emulator by its hardware name, or a
 * start with the extra "phone":
 * <ul>
 *   <li>only M6's behaviours and steps run; those that need a person beside the phone (ADR 0048's amendment of 2026-12-22) only
 *       with the extra "attended" too;</li>
 *   <li>before every trial and lookup the probe checks that its active network is a VPN, and stops the step if it is not
 *       ("stopped trial=&lt;i&gt; vpn=no"): the lab's observer, which forwards nothing, is the only VPN a run allows;</li>
 *   <li>vpn-seen prints the addresses of tun interfaces only (VpnSeen).</li>
 * </ul>
 * On an emulator without the extra, nothing of this runs and the probe's output is as before.
 */
final class PhoneMode {
    /** M6's behaviours, with their steps. */
    private static final Set<String> STEPS = Set.of("proc-net once", "vpn-seen none", "vpn-seen inside", "vpn-seen left-out",
            "loopback listen", "loopback connect", "short-lived udp-closed", "short-lived udp-open", "short-lived tcp-closed",
            "short-lived tcp-open", "carried-by-system resolve-opportunistic");

    /** The steps of the sessions with a person beside the phone: no hidden interface opened, no clip, another app's history asked for the
     * fixture alone. */
    private static final Set<String> ATTENDED = Set.of("appops-closed watch", "appops-closed self-mic", "appops-closed history-default",
            "appops-closed self-instrument", "appops-closed history-granted", "indicators control-before", "indicators control-after",
            "indicators control-end");

    private final ConnectivityManager connectivity;

    private PhoneMode(Context context) {
        connectivity = context.getSystemService(ConnectivityManager.class);
    }

    /** The phone's mode for this start, or null on an emulator. */
    static PhoneMode of(Activity activity) {
        return !hardware() && !activity.getIntent().getBooleanExtra("phone", false) ? null : new PhoneMode(activity);
    }

    /** Whether the hardware's name is not an emulator's. */
    static boolean hardware() {
        return !(Build.HARDWARE.equals("ranchu") || Build.HARDWARE.equals("goldfish"));
    }

    static boolean allows(String behaviour, String step, boolean attended) {
        return STEPS.contains(behaviour + " " + step) || attended && ATTENDED.contains(behaviour + " " + step);
    }

    /** Whether this app's active network is a VPN now. */
    boolean vpn() {
        Network active = connectivity.getActiveNetwork();
        NetworkCapabilities caps = active == null ? null : connectivity.getNetworkCapabilities(active);
        return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
    }

    /** Whether the trial may be sent: always on an emulator (guard null); on a phone only inside a VPN, and said if not. */
    static boolean may(PhoneMode guard, String behaviour, String step, int trial) {
        if (guard == null || guard.vpn()) return true;
        GapsProbe.out(behaviour, step, "stopped trial=" + trial + " vpn=no");
        return false;
    }
}
