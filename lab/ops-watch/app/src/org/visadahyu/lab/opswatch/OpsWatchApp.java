package org.visadahyu.lab.opswatch;

import android.app.Activity;
import android.app.AppOpsManager;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The watcher, registered as the process starts, where Datapavan would register it: on Android 10 alone
 * (startWatchingMode for each of ADR 0059's four ops, no package named). On Android 11 the audit reads the ops themselves,
 * so there this app registers nothing and only reads: it is the control.
 *
 * Every line goes to logcat under one tag, "word key=value ...", values without spaces:
 * - "process": the process, whether the watcher is on, what the last process said of itself (the gap a restart leaves);
 * - "registered" / "refused": one op's registration and what it took;
 * - "heard": one callback, all it carries (the op and the package), the time, and whether this app was in front;
 * - "read": an op's mode as this app can read it, or the exception, for the callback before it or because run.sh asked.
 */
public final class OpsWatchApp extends Application {
    static final String TAG = "OpsWatchLab";
    static final String[] FOUR = {"android:system_alert_window", "android:get_usage_stats",
            "android:request_install_packages", "android:activate_vpn"};

    /** The reads run here, in the callbacks' order. */
    static final ExecutorService READS = Executors.newSingleThreadExecutor();
    private final AtomicInteger heard = new AtomicInteger();
    private volatile boolean front;
    /** Held for the process's life. */
    private AppOpsManager.OnOpChangedListener listener;

    static void out(String line) {
        Log.i(TAG, line);
    }

    static String word(Object value) {
        String text = String.valueOf(value).replaceAll("\\s+", "_");
        return text.length() > 160 ? text.substring(0, 160) : text;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(new Front());
        boolean watches = Build.VERSION.SDK_INT == 29;
        SharedPreferences kept = getSharedPreferences("ops-watch", MODE_PRIVATE);
        long now = System.currentTimeMillis();
        out("process pid=" + Process.myPid() + " sdk=" + Build.VERSION.SDK_INT + " target=" + getApplicationInfo().targetSdkVersion
                + " permissions=" + permissions() + " watches=" + watches + " at=" + now + " boot=" + (now - SystemClock.elapsedRealtime())
                + " last_pid=" + kept.getInt("pid", 0) + " last_at=" + kept.getLong("at", 0) + " last_boot=" + kept.getLong("boot", 0));
        kept.edit().putInt("pid", Process.myPid()).putLong("at", now).putLong("boot", now - SystemClock.elapsedRealtime()).commit();
        if (watches) watch();
        out("ready pid=" + Process.myPid());
    }

    /** How many permissions the installed app asks for: none, or the question is not the one this lab asks. */
    private String permissions() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), PackageManager.GET_PERMISSIONS);
            return String.valueOf(info.requestedPermissions == null ? 0 : info.requestedPermissions.length);
        } catch (PackageManager.NameNotFoundException e) {
            return "unread";
        }
    }

    private void watch() {
        AppOpsManager ops = getSystemService(AppOpsManager.class);
        listener = (op, name) -> {
            int number = heard.incrementAndGet();
            out("heard n=" + number + " op=" + op + " pkg=" + name + " at=" + System.currentTimeMillis() + " front=" + front
                    + " pid=" + Process.myPid());
            READS.execute(() -> read(this, "heard-" + number, op, name));
        };
        for (String op : FOUR) {
            long from = System.nanoTime();
            try {
                ops.startWatchingMode(op, null, listener);
                out("registered op=" + op + " us=" + (System.nanoTime() - from) / 1000 + " pid=" + Process.myPid());
            } catch (RuntimeException e) {
                out("refused op=" + op + " error=" + word(e));
            }
        }
    }

    /** One op of one app as the audit reads it (unsafeCheckOpRawNoThrow), or the exception's name. */
    static void read(Context context, String why, String op, String name) {
        String said;
        try {
            int uid = context.getPackageManager().getPackageUid(name, 0);
            said = mode(context.getSystemService(AppOpsManager.class).unsafeCheckOpRawNoThrow(op, uid, name));
        } catch (PackageManager.NameNotFoundException e) {
            said = "absent";
        } catch (RuntimeException e) {
            said = "refused:" + e.getClass().getSimpleName();
        }
        out("read why=" + why + " op=" + op + " pkg=" + name + " mode=" + said);
    }

    /** The mode in the shell's words (appops get), so that check.py compares like with like. */
    private static String mode(int mode) {
        switch (mode) {
            case AppOpsManager.MODE_ALLOWED: return "allow";
            case AppOpsManager.MODE_IGNORED: return "ignore";
            case AppOpsManager.MODE_ERRORED: return "deny";
            case AppOpsManager.MODE_DEFAULT: return "default";
            case AppOpsManager.MODE_FOREGROUND: return "foreground";
            default: return "mode" + mode;
        }
    }

    /** Whether a screen of this app is in front, and when that changed. */
    private final class Front implements ActivityLifecycleCallbacks {
        @Override
        public void onActivityResumed(Activity activity) {
            front = true;
            out("front now=yes at=" + System.currentTimeMillis() + " pid=" + Process.myPid());
        }

        @Override
        public void onActivityPaused(Activity activity) {
            front = false;
            out("front now=no at=" + System.currentTimeMillis() + " pid=" + Process.myPid());
        }

        @Override public void onActivityCreated(Activity activity, Bundle state) {}
        @Override public void onActivityStarted(Activity activity) {}
        @Override public void onActivityStopped(Activity activity) {}
        @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
        @Override public void onActivityDestroyed(Activity activity) {}
    }
}
