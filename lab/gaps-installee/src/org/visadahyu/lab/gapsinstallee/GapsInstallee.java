package org.visadahyu.lab.gapsinstallee;

import android.Manifest;
import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * adb-trace (M3, ADR 0048's adb-trace): the installee reading its own install, one of the behaviour's readers. Started
 * by lab/run.sh with the extra "step"; each fact is one line of logcat under the tag GapsInstallee, "installee
 * &lt;step&gt; &lt;what&gt; key=value ...", then "installee &lt;step&gt; done". Values hold no spaces; a value Android
 * does not give is "null", an API the version lacks "unavailable-api&lt;sdk&gt;", and every exception is named by its
 * class with its message. After "installee &lt;step&gt; ", the lines "source", "installer" and "flags" have the same
 * fields as the probe's adb-trace lines of the same names, so that one parser reads both:
 * <ul>
 *   <li>"reader": this app's package, target SDK, the Android version and its UID;</li>
 *   <li>"source": getInstallSourceInfo of itself (Android 11 and later): the installing, initiating and originating
 *       packages, the update owner (14 and later) and the package source (13 and later);</li>
 *   <li>"installer": getInstallerPackageName of itself, on every version (deprecated from Android 11, never
 *       removed);</li>
 *   <li>"flags": requestedPermissionsFlags of READ_CALL_LOG, the restricted permission it declares;</li>
 *   <li>"allowlist": getWhitelistedRestrictedPermissions of itself for each of the three allowlists (system,
 *       installer, upgrade), which Android answers only to the installer of record or the system: the refusal is
 *       recorded as one.</li>
 * </ul>
 * It reads nothing else, and the activity stays open until the run stops the app.
 */
public final class GapsInstallee extends Activity {
    static final String RESTRICTED = Manifest.permission.READ_CALL_LOG;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Android may create the activity again: the step runs once.
        if (state != null) return;
        String step = String.valueOf(getIntent().getStringExtra("step"));
        new Thread(() -> {
            try {
                read(step);
            } catch (Throwable t) {
                out(step, "error " + whole(t));
            }
            out(step, "done");
        }, "gaps-installee").start();
    }

    private void read(String step) {
        ApplicationInfo app = getApplicationInfo();
        String self = getPackageName();
        out(step, "reader package=" + self + " target=" + app.targetSdkVersion + " sdk=" + Build.VERSION.SDK_INT
                + " uid=" + Process.myUid());
        PackageManager packages = getPackageManager();
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                InstallSourceInfo source = packages.getInstallSourceInfo(self);
                String owner = Build.VERSION.SDK_INT >= 34 ? whole(source.getUpdateOwnerPackageName()) : "unavailable-api" + Build.VERSION.SDK_INT;
                String from = Build.VERSION.SDK_INT >= 33 ? packageSource(source.getPackageSource()) : "unavailable-api" + Build.VERSION.SDK_INT;
                out(step, "source package=" + self + " answer=read installing=" + whole(source.getInstallingPackageName())
                        + " initiating=" + whole(source.getInitiatingPackageName())
                        + " originating=" + whole(source.getOriginatingPackageName())
                        + " update_owner=" + owner + " package_source=" + from);
            } catch (Exception e) {
                out(step, "source package=" + self + " answer=refused " + error(e));
            }
        } else {
            out(step, "source package=" + self + " answer=unavailable-api" + Build.VERSION.SDK_INT);
        }
        try {
            out(step, "installer package=" + self + " answer=read installer=" + whole(packages.getInstallerPackageName(self)));
        } catch (Exception e) {
            out(step, "installer package=" + self + " answer=refused " + error(e));
        }
        try {
            PackageInfo info = packages.getPackageInfo(self, PackageManager.GET_PERMISSIONS);
            out(step, flagsLine(self, RESTRICTED, info));
        } catch (Exception e) {
            out(step, "flags package=" + self + " permission=" + RESTRICTED + " answer=refused " + error(e));
        }
        String[] lists = {"system", "installer", "upgrade"};
        int[] which = {PackageManager.FLAG_PERMISSION_WHITELIST_SYSTEM, PackageManager.FLAG_PERMISSION_WHITELIST_INSTALLER,
            PackageManager.FLAG_PERMISSION_WHITELIST_UPGRADE};
        for (int i = 0; i < lists.length; i++) {
            try {
                Set<String> held = packages.getWhitelistedRestrictedPermissions(self, which[i]);
                List<String> sorted = new ArrayList<>(held == null ? Collections.<String>emptySet() : held);
                Collections.sort(sorted);
                out(step, "allowlist package=" + self + " list=" + lists[i] + " answer=read permissions="
                        + (held == null ? "null" : sorted.isEmpty() ? "-" : whole(String.join(",", sorted))));
            } catch (Exception e) {
                out(step, "allowlist package=" + self + " list=" + lists[i] + " answer=refused " + error(e));
            }
        }
    }

    /** One "flags" line: the permission's requestedPermissionsFlags, as a number and as the names of its bits. */
    static String flagsLine(String name, String permission, PackageInfo info) {
        String head = "flags package=" + name + " permission=" + permission;
        String[] requested = info.requestedPermissions;
        int[] flags = info.requestedPermissionsFlags;
        if (requested == null || flags == null) return head + " answer=not-requested";
        for (int i = 0; i < requested.length && i < flags.length; i++) {
            if (!permission.equals(requested[i])) continue;
            return head + " answer=read flags=" + flags[i] + " granted=" + ((flags[i] & PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0)
                    + " bits=" + bits(flags[i]);
        }
        return head + " answer=not-requested";
    }

    /** requestedPermissionsFlags' bits by name; a bit without a public name as its hexadecimal value. */
    static String bits(int flags) {
        List<String> names = new ArrayList<>();
        int rest = flags;
        int[] known = {1, PackageInfo.REQUESTED_PERMISSION_GRANTED, PackageInfo.REQUESTED_PERMISSION_IMPLICIT,
            PackageInfo.REQUESTED_PERMISSION_NEVER_FOR_LOCATION, PackageInfo.REQUESTED_PERMISSION_ONLY_FOR_LOCATION_BUTTON};
        String[] labels = {"required", "granted", "implicit", "never-for-location", "only-for-location-button"};
        for (int i = 0; i < known.length; i++) {
            if ((flags & known[i]) == 0) continue;
            names.add(labels[i]);
            rest &= ~known[i];
        }
        if (rest != 0) names.add("0x" + Integer.toHexString(rest));
        return names.isEmpty() ? "-" : String.join(",", names);
    }

    static String packageSource(int source) {
        switch (source) {
            case 0: return "unspecified";
            case 1: return "other";
            case 2: return "store";
            case 3: return "local-file";
            case 4: return "downloaded-file";
            default: return "source-" + source;
        }
    }

    static String error(Throwable e) {
        return "error=" + e.getClass().getName() + " message=" + whole(e.getMessage());
    }

    /** A value as one word, kept whole up to 3000 characters (logcat's line is about 4000 bytes). */
    static String whole(Object value) {
        String text = String.valueOf(value).replaceAll("\\s+", "_");
        return text.length() > 3000 ? text.substring(0, 3000) : text;
    }

    private static void out(String step, String line) {
        Log.i("GapsInstallee", "installee " + step + " " + line);
    }
}
