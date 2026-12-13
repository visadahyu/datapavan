package org.visadahyu.lab.gapsfixture;

import android.Manifest;
import android.app.Activity;
import android.app.AppOpsManager;
import android.app.NotificationManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Process;
import java.io.File;

/**
 * adb-trace (M3, ADR 0048's adb-trace): the fixture's reads of the four changes a run makes to it, made in the same way
 * after the run's shell way and after its user way, and the step that opens the package installer for the installee.
 * Each is one of the reads that the extra "reads" lists, after the device is confirmed, as the fixture's other reads
 * are. Each fact is one line of logcat under the tag GapsFixture, beginning "fixture "; values hold no spaces, a value
 * Android does not give is "null", an API the version lacks "unavailable-api&lt;sdk&gt;", and every exception is named
 * by its class with its message ("error=&lt;class&gt; message=&lt;text&gt;").
 * <ul>
 *   <li>"self": its own state, four lines: READ_CONTACTS by checkSelfPermission; its own GET_USAGE_STATS app-op mode;
 *       its listener's access (isNotificationListenerAccessGranted) and connection, as this process saw it; and
 *       whether it may ask to install apps (canRequestPackageInstalls), the set-up's "Install unknown apps";</li>
 *   <li>"installee": the installee's install source as far as this app can see it: whether getPackageInfo sees it
 *       and each other package of the readers' list (itself, the shell and the two package installers),
 *       then getInstallSourceInfo's fields (Android 11 and later) and getInstallerPackageName (every version), each
 *       asked even when the package is not seen, so that a read past visibility shows. After "fixture installee ",
 *       these lines have the fields of the probe's adb-trace lines of the same names;</li>
 *   <li>"usage": with usage access, the usage events of the last "minutes" minutes (the extra, 10 by default, 1 to 120):
 *       each time an activity of Android's own Settings, PermissionController, package installers, Google's Play
 *       Store or Play services, or a lab app, was resumed or paused. Any other app's events are only counted (ADR
 *       0048, decision 5: no value of anything else);</li>
 *   <li>"install": copies the installee's APK it carries into its own files and opens the package installer for it
 *       with a content URI of its own provider and read access, as a user's file manager does (ACTION_VIEW with the
 *       APK's type); it must run on the main thread, while this app is on screen.</li>
 * </ul>
 */
final class FixtureAdbTrace {
    static final String INSTALLEE = "org.visadahyu.lab.gapsinstallee";
    /** What it says it sees before it reads, the same list as the readers' (lab/gaps-probe's AdbTrace.SEEN). */
    static final String[] SEEN = {"org.visadahyu.lab.gapsfixture", INSTALLEE, "com.android.shell", "com.android.packageinstaller",
        "com.google.android.packageinstaller"};
    /** The packages whose activities "usage" names: Android's own screens of the changes, and the lab's apps. */
    private static final String[] NAMED = {
        "com.android.settings", "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.android.packageinstaller", "com.google.android.packageinstaller", "com.android.vending",
        "com.google.android.gms", "com.android.shell",
    };

    private FixtureAdbTrace() {}

    static void self(Context context) {
        String contacts = Manifest.permission.READ_CONTACTS;
        GapsFixture.out("self kind=grant permission=" + contacts + " answer="
                + (context.checkSelfPermission(contacts) == PackageManager.PERMISSION_GRANTED ? "granted" : "denied") + GapsFixture.at());
        try {
            int mode = context.getSystemService(AppOpsManager.class)
                    .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.getPackageName());
            GapsFixture.out("self kind=usage-op op=" + AppOpsManager.OPSTR_GET_USAGE_STATS + " answer=read mode=" + mode(mode) + GapsFixture.at());
        } catch (Exception e) {
            GapsFixture.out("self kind=usage-op op=" + AppOpsManager.OPSTR_GET_USAGE_STATS + " answer=refused " + error(e) + GapsFixture.at());
        }
        ComponentName listener = new ComponentName(context, FixtureListener.class);
        String granted;
        String refusal = "";
        try {
            granted = Boolean.toString(context.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(listener));
        } catch (Exception e) {
            granted = "refused";
            refusal = " " + error(e);
        }
        GapsFixture.out("self kind=listener component=" + listener.flattenToString() + " granted=" + granted
                + " connected=" + FixtureListener.connected + " connects=" + FixtureListener.connects
                + " disconnects=" + FixtureListener.disconnects + " pid=" + Process.myPid() + refusal + GapsFixture.at());
        try {
            GapsFixture.out("self kind=install-access answer=read can_request=" + context.getPackageManager().canRequestPackageInstalls()
                    + GapsFixture.at());
        } catch (Exception e) {
            GapsFixture.out("self kind=install-access answer=refused " + error(e) + GapsFixture.at());
        }
    }

    static void installee(Context context) {
        PackageManager packages = context.getPackageManager();
        // What it sees, first, as the readers say it (the probe's AdbTrace.SEEN): the two lab apps, the shell and the two
        // package installers (M3's review, minor 7).
        for (String name : SEEN) {
            try {
                PackageInfo info = packages.getPackageInfo(name, 0);
                GapsFixture.out("installee sees package=" + name + " visible=true uid=" + info.applicationInfo.uid);
            } catch (Exception e) {
                GapsFixture.out("installee sees package=" + name + " visible=false " + error(e));
            }
        }
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                InstallSourceInfo source = packages.getInstallSourceInfo(INSTALLEE);
                String owner = Build.VERSION.SDK_INT >= 34 ? whole(source.getUpdateOwnerPackageName()) : "unavailable-api" + Build.VERSION.SDK_INT;
                String from = Build.VERSION.SDK_INT >= 33 ? packageSource(source.getPackageSource()) : "unavailable-api" + Build.VERSION.SDK_INT;
                GapsFixture.out("installee source package=" + INSTALLEE + " answer=read installing=" + whole(source.getInstallingPackageName())
                        + " initiating=" + whole(source.getInitiatingPackageName())
                        + " originating=" + whole(source.getOriginatingPackageName())
                        + " update_owner=" + owner + " package_source=" + from);
            } catch (Exception e) {
                GapsFixture.out("installee source package=" + INSTALLEE + " answer=refused " + error(e));
            }
        } else {
            GapsFixture.out("installee source package=" + INSTALLEE + " answer=unavailable-api" + Build.VERSION.SDK_INT);
        }
        try {
            GapsFixture.out("installee installer package=" + INSTALLEE + " answer=read installer=" + whole(packages.getInstallerPackageName(INSTALLEE)));
        } catch (Exception e) {
            GapsFixture.out("installee installer package=" + INSTALLEE + " answer=refused " + error(e));
        }
    }

    static void usage(Context context, int minutes) {
        long to = System.currentTimeMillis();
        long from = to - minutes * 60_000L;
        String window = " minutes=" + minutes + " from=" + from + " to=" + to;
        try {
            UsageEvents events = context.getSystemService(UsageStatsManager.class).queryEvents(from, to);
            int total = 0;
            int named = 0;
            UsageEvents.Event event = new UsageEvents.Event();
            while (events != null && events.hasNextEvent()) {
                events.getNextEvent(event);
                total++;
                int type = event.getEventType();
                if (type != UsageEvents.Event.ACTIVITY_RESUMED && type != UsageEvents.Event.ACTIVITY_PAUSED) continue;
                if (!named(event.getPackageName())) continue;
                named++;
                GapsFixture.out("usage event=" + (type == UsageEvents.Event.ACTIVITY_RESUMED ? "resumed" : "paused")
                        + " package=" + whole(event.getPackageName()) + " class=" + whole(event.getClassName())
                        + " time=" + event.getTimeStamp());
            }
            GapsFixture.out("usage answer=read" + window + " events=" + total + " named=" + named + GapsFixture.at());
        } catch (Exception e) {
            GapsFixture.out("usage answer=refused" + window + " " + error(e) + GapsFixture.at());
        }
    }

    /** Opens the package installer for the installee's APK, from this activity, which is on screen. */
    static void install(Activity activity) {
        try {
            File file = FixtureApkProvider.copy(activity);
            String head = "install uri=" + FixtureApkProvider.URI + " type=" + FixtureApkProvider.TYPE + " bytes=" + file.length()
                    + " sha256=" + FixtureApkProvider.sha256(file) + " can_request=" + activity.getPackageManager().canRequestPackageInstalls();
            Intent view = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(FixtureApkProvider.URI, FixtureApkProvider.TYPE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                activity.startActivity(view);
                GapsFixture.out(head + " answer=opened" + GapsFixture.at());
            } catch (Exception e) {
                GapsFixture.out(head + " answer=refused " + error(e) + GapsFixture.at());
            }
        } catch (Exception e) {
            GapsFixture.out("install uri=" + FixtureApkProvider.URI + " answer=refused " + error(e) + GapsFixture.at());
        }
    }

    private static boolean named(String name) {
        if (name == null) return false;
        if (name.startsWith("org.visadahyu.lab.")) return true;
        for (String known : NAMED) if (known.equals(name)) return true;
        return false;
    }

    static String mode(int mode) {
        switch (mode) {
            case AppOpsManager.MODE_ALLOWED: return "allowed";
            case AppOpsManager.MODE_IGNORED: return "ignored";
            case AppOpsManager.MODE_ERRORED: return "errored";
            case AppOpsManager.MODE_DEFAULT: return "default";
            case AppOpsManager.MODE_FOREGROUND: return "foreground";
            default: return "mode-" + mode;
        }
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
}
