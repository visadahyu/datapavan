package org.visadahyu.lab.installsource;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;

/**
 * BH10's install sources (docs/spikes/2026-12-bh10-install-sources.md): one act of an installer, named by the extras, on
 * the one app the fixture carries:
 * <ul>
 *   <li>act=session: a session of Android's PackageInstaller, as a store installs. "reason" and "source" are what the
 *       installer says of the install (setInstallReason; setPackageSource, Android 13 and later), "record" another
 *       package it names as the installer of record;</li>
 *   <li>act=open: the APK handed to the phone's package installer with ACTION_VIEW, as a browser or a file manager
 *       does; with "record", also the package it asks the package installer to put on record
 *       (Intent.EXTRA_INSTALLER_PACKAGE_NAME);</li>
 *   <li>act=rename: setInstallerPackageName for the installed app, to "record".</li>
 * </ul>
 * "version" is 1 or 2, or of the system fixture also 3 (InstallSourceTalk). Every step is one line of logcat under the tag InstallSource, "act &lt;case&gt; ...".
 */
public final class InstallSourceAct extends Activity {
    static final String TAG = "InstallSource";
    static final String APP = "org.visadahyu.lab.installsource.app";

    /** FLAG_MUTABLE, which Android 12 asks for: the installer adds its status to the intent. */
    private static final int MUTABLE = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;

    /** The activity on screen, from which Android's confirmation opens. */
    static WeakReference<InstallSourceAct> shown = new WeakReference<>(null);

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        shown = new WeakReference<>(this);
        // Android may create the activity again: an act runs once.
        if (state == null) act(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        act(intent);
    }

    private void act(Intent intent) {
        String name = String.valueOf(intent.getStringExtra("case"));
        String act = String.valueOf(intent.getStringExtra("act"));
        int version = intent.getIntExtra("version", 1);
        String record = intent.getStringExtra("record");
        try {
            switch (act) {
                case "session":
                    int reason = intent.getIntExtra("reason", 0);
                    int source = intent.getIntExtra("source", 0);
                    new Thread(() -> {
                        try {
                            session(name, version, record, reason, source);
                        } catch (Throwable t) {
                            line(name, "session answer=refused " + error(t));
                        }
                    }, "install-source").start();
                    break;
                case "open":
                    Uri apk = Uri.parse("content://" + getPackageName() + ".apks/" + asset(version));
                    Intent view = new Intent(Intent.ACTION_VIEW)
                            .setDataAndType(apk, "application/vnd.android.package-archive")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    if (record != null) view.putExtra(Intent.EXTRA_INSTALLER_PACKAGE_NAME, record);
                    startActivity(view);
                    line(name, "open answer=opened version=" + version + " record=" + (record == null ? "-" : record));
                    break;
                case "rename":
                    getPackageManager().setInstallerPackageName(APP, record);
                    line(name, "rename answer=done record=" + record);
                    break;
                default:
                    line(name, act + " answer=unknown-act");
            }
        } catch (Throwable t) {
            line(name, act + " answer=refused " + error(t));
        }
    }

    static String asset(int version) {
        return "app-" + version + ".apk";
    }

    private void session(String name, int version, String record, int reason, int source) throws IOException {
        PackageInstaller installer = getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(APP);
        params.setInstallReason(reason);
        String said = "unavailable";
        if (Build.VERSION.SDK_INT >= 33) {
            params.setPackageSource(source);
            said = String.valueOf(source);
        }
        String named = "-";
        if (record != null) {
            // Hidden before Android 14: what the call answers there is part of the row.
            try {
                params.setInstallerPackageName(record);
                named = record;
            } catch (Throwable t) {
                named = "refused:" + t.getClass().getSimpleName();
            }
        }
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (InputStream in = getAssets().open(asset(version)); OutputStream out = session.openWrite("app", 0, -1)) {
                byte[] buffer = new byte[16_384];
                for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
                session.fsync(out);
            }
            IntentSender result = PendingIntent.getBroadcast(this, id,
                    new Intent(this, InstallSourceResult.class).putExtra("case", name),
                    PendingIntent.FLAG_UPDATE_CURRENT | MUTABLE).getIntentSender();
            line(name, "session answer=committed version=" + version + " reason=" + reason + " source=" + said + " record=" + named);
            session.commit(result);
        }
    }

    static String error(Throwable t) {
        return "error=" + t.getClass().getName() + " message=" + String.valueOf(t.getMessage()).replaceAll("\\s+", "_");
    }

    static void line(String name, String text) {
        Log.i(TAG, "act " + name + " " + text);
    }
}
