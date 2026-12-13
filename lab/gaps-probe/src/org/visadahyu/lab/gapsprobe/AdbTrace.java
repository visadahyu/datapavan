package org.visadahyu.lab.gapsprobe;

import android.Manifest;
import android.content.Context;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import java.util.ArrayList;
import java.util.List;

/**
 * adb-trace (M3, ADR 0048's adb-trace): what this app, an ordinary reader with no special access, reads of the changes
 * a run made to the fixture and the installee, over adb or through Android's own screens. The probe (target 37, the
 * installee in its queries), its control build (build.sh --installers, which also names the shell and the two package
 * installers) and M2's reader for target SDK 29 run this same step, each with a step name of its own. One line per
 * fact, "adb-trace &lt;step&gt; &lt;what&gt; key=value ...", values without spaces; a value Android does not give is
 * "null", an API the version lacks "unavailable-api&lt;sdk&gt;", and every exception is named by its class with its
 * message ("error=&lt;class&gt; message=&lt;text&gt;"):
 * <ul>
 *   <li>"reader": this build's package, target SDK, flags, the Android version and its UID;</li>
 *   <li>"sees", first, for the fixture, the installee, the shell and the two package installers: whether
 *       getPackageInfo sees each by name;</li>
 *   <li>then, for the fixture and the installee in turn, each read asked whether or not the package was seen, so that
 *       a read past visibility shows: "flags", requestedPermissionsFlags of READ_CONTACTS (the fixture) or of the
 *       installee's restricted permission READ_CALL_LOG; "source", getInstallSourceInfo's installing, initiating and
 *       originating packages, its update owner (Android 14 and later) and package source (13 and later), on Android 11
 *       and later; "installer", getInstallerPackageName, on every version (deprecated from Android 11, never
 *       removed).</li>
 * </ul>
 */
final class AdbTrace {
    static final String FIXTURE = "org.visadahyu.lab.gapsfixture";
    static final String INSTALLEE = "org.visadahyu.lab.gapsinstallee";
    /** What each reader says it sees before it reads: the two lab apps, then the packages of the control's queries. */
    static final String[] SEEN = {FIXTURE, INSTALLEE, "com.android.shell", "com.android.packageinstaller", "com.google.android.packageinstaller"};
    private static final String B = "adb-trace";

    private AdbTrace() {}

    static void run(Context context, String step) {
        VpnOwner.reader(context, B, step);
        PackageManager packages = context.getPackageManager();
        for (String name : SEEN) {
            try {
                PackageInfo info = packages.getPackageInfo(name, 0);
                out(step, "sees package=" + name + " visible=true uid=" + info.applicationInfo.uid);
            } catch (Exception e) {
                out(step, "sees package=" + name + " visible=false " + VpnOwner.error(e));
            }
        }
        read(packages, step, FIXTURE, Manifest.permission.READ_CONTACTS);
        read(packages, step, INSTALLEE, Manifest.permission.READ_CALL_LOG);
    }

    private static void read(PackageManager packages, String step, String name, String permission) {
        try {
            out(step, flagsLine(name, permission, packages.getPackageInfo(name, PackageManager.GET_PERMISSIONS)));
        } catch (Exception e) {
            out(step, "flags package=" + name + " permission=" + permission + " answer=refused " + VpnOwner.error(e));
        }
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                InstallSourceInfo source = packages.getInstallSourceInfo(name);
                String owner = Build.VERSION.SDK_INT >= 34 ? VpnOwner.whole(source.getUpdateOwnerPackageName()) : "unavailable-api" + Build.VERSION.SDK_INT;
                String from = Build.VERSION.SDK_INT >= 33 ? packageSource(source.getPackageSource()) : "unavailable-api" + Build.VERSION.SDK_INT;
                out(step, "source package=" + name + " answer=read installing=" + VpnOwner.whole(source.getInstallingPackageName())
                        + " initiating=" + VpnOwner.whole(source.getInitiatingPackageName())
                        + " originating=" + VpnOwner.whole(source.getOriginatingPackageName())
                        + " update_owner=" + owner + " package_source=" + from);
            } catch (Exception e) {
                out(step, "source package=" + name + " answer=refused " + VpnOwner.error(e));
            }
        } else {
            out(step, "source package=" + name + " answer=unavailable-api" + Build.VERSION.SDK_INT);
        }
        try {
            out(step, "installer package=" + name + " answer=read installer=" + VpnOwner.whole(packages.getInstallerPackageName(name)));
        } catch (Exception e) {
            out(step, "installer package=" + name + " answer=refused " + VpnOwner.error(e));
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

    /** requestedPermissionsFlags' bits by name (1 is REQUESTED_PERMISSION_REQUIRED, no longer in the SDK); a bit without
     * a public name as its hexadecimal value. */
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

    private static void out(String step, String line) {
        GapsProbe.out(B, step, line);
    }
}
