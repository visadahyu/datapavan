package org.visadahyu.lab.opwatch;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ChangedPackages;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;

/**
 * The reads the probe tries, each as an ordinary app on Android 10 can:
 * - "read" (extra "pkg"): the mode of each of the four ops for one app, by unsafeCheckOpNoThrow and
 *   unsafeCheckOpRawNoThrow. For another app Android 10 asks UPDATE_APP_OPS_STATS (verifyIncomingUid), so the
 *   sought answer is the exception; for this app itself it is the canary's read (experiment 5). The watcher's
 *   callbacks use the same read (readOne).
 * - "packages-for-ops": getPackagesForOps, a system API reached by reflection, for the four ops. It needs
 *   GET_APP_OPS_STATS, which the manifest declares and adb may grant (experiment 6). It logs whether the
 *   permission is held, how many apps the answer names, and each named op of the apps of interest and every op
 *   that is not at its default.
 * - "changed-packages" (extra "pkg"): getChangedPackages since the sequence number kept from the last call, and
 *   the app's first install and last update times (experiment 3).
 * - "usage-events" (extra "minutes", or "since" in milliseconds of the wall clock): the usage events of Settings, the
 *   VPN dialogs and the lab's apps since then (experiment 8).
 */
final class Ops {
    static final String FIXTURE = "org.visadahyu.datapavan.fixture";
    static final String PEER = "org.visadahyu.lab.opwatch.peer";
    static final String MAIN = "org.visadahyu.lab.opwatch";

    private Ops() {}

    static String modeName(int mode) {
        switch (mode) {
            case AppOpsManager.MODE_ALLOWED: return "allowed";
            case AppOpsManager.MODE_IGNORED: return "ignored";
            case AppOpsManager.MODE_ERRORED: return "errored";
            case AppOpsManager.MODE_DEFAULT: return "default";
            case 4: return "foreground";
            default: return "mode" + mode;
        }
    }

    static void read(Context context, String step, String pkg) {
        for (String op : Watcher.FOUR) readOne(context, step, op, pkg);
    }

    /** One op of one app: the mode, or the exception, by each of the two checks. */
    static void readOne(Context context, String step, String op, String pkg) {
        AppOpsManager ops = context.getSystemService(AppOpsManager.class);
        int uid;
        try {
            uid = context.getPackageManager().getPackageUid(pkg, 0);
        } catch (PackageManager.NameNotFoundException e) {
            OpWatch.out(step, "read op=" + op + " pkg=" + pkg + " uid=absent");
            return;
        }
        String who = pkg.equals(context.getPackageName()) ? "own" : "other";
        String checked;
        try {
            checked = modeName(ops.unsafeCheckOpNoThrow(op, uid, pkg));
        } catch (RuntimeException e) {
            checked = "refused:" + e.getClass().getSimpleName();
        }
        String raw;
        try {
            raw = modeName(ops.unsafeCheckOpRawNoThrow(op, uid, pkg));
        } catch (RuntimeException e) {
            raw = "refused:" + e.getClass().getSimpleName();
        }
        OpWatch.out(step, "read op=" + op + " pkg=" + pkg + " who=" + who + " check=" + checked + " raw=" + raw);
    }

    static void packagesForOps(Context context, String step) {
        AppOpsManager ops = context.getSystemService(AppOpsManager.class);
        OpWatch.out(step, "permission GET_APP_OPS_STATS=" + (context.checkSelfPermission(
                "android.permission.GET_APP_OPS_STATS") == PackageManager.PERMISSION_GRANTED ? "granted" : "denied"));
        Object answer = null;
        String form = null;
        int[] codes = new int[Watcher.FOUR.length];
        for (int i = 0; i < codes.length; i++) codes[i] = Watcher.code(Watcher.FOUR[i]);
        for (Object[] attempt : new Object[][] {{String[].class, Watcher.FOUR}, {int[].class, codes}}) {
            Class<?> type = (Class<?>) attempt[0];
            try {
                Method method = AppOpsManager.class.getMethod("getPackagesForOps", type);
                form = type.getSimpleName();
                answer = method.invoke(ops, attempt[1]);
                break;
            } catch (InvocationTargetException e) {
                OpWatch.out(step, "refused form=" + type.getSimpleName() + " error=" + OpWatch.word(e.getCause()));
                return;
            } catch (ReflectiveOperationException | RuntimeException e) {
                OpWatch.out(step, "hidden form=" + type.getSimpleName() + " error=" + OpWatch.word(e));
            }
        }
        if (form == null) return;
        if (answer == null) {
            OpWatch.out(step, "answer=null form=" + form);
            return;
        }
        List<?> packages = (List<?>) answer;
        OpWatch.out(step, "answer=opened form=" + form + " packages=" + packages.size());
        try {
            for (Object entry : packages) {
                String pkg = (String) entry.getClass().getMethod("getPackageName").invoke(entry);
                boolean interest = pkg.equals(FIXTURE) || pkg.equals(PEER) || pkg.equals(MAIN);
                for (Object op : (List<?>) entry.getClass().getMethod("getOps").invoke(entry)) {
                    Object name;
                    try {
                        name = op.getClass().getMethod("getOpStr").invoke(op);
                    } catch (ReflectiveOperationException e) {
                        name = op.getClass().getMethod("getOp").invoke(op);
                    }
                    int mode = (int) op.getClass().getMethod("getMode").invoke(op);
                    if (interest || mode != AppOpsManager.MODE_DEFAULT) {
                        OpWatch.out(step, "entry pkg=" + pkg + " op=" + name + " mode=" + modeName(mode));
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            OpWatch.out(step, "unreadable error=" + OpWatch.word(e));
        }
    }

    static void changedPackages(Context context, String step, SharedPreferences prefs, String pkg) {
        PackageManager pm = context.getPackageManager();
        int since = prefs.getInt("sequence", 0);
        ChangedPackages changed = pm.getChangedPackages(since);
        if (changed == null) {
            OpWatch.out(step, "since=" + since + " changed=none");
        } else {
            List<String> names = changed.getPackageNames();
            StringBuilder ours = new StringBuilder();
            for (String n : names) if (n.startsWith("org.visadahyu.")) ours.append(ours.length() == 0 ? "" : ",").append(n);
            OpWatch.out(step, "since=" + since + " sequence=" + changed.getSequenceNumber() + " count=" + names.size()
                    + " lab=" + (ours.length() == 0 ? "none" : ours));
            prefs.edit().putInt("sequence", changed.getSequenceNumber()).commit();
        }
        if (pkg == null) return;
        try {
            PackageInfo info = pm.getPackageInfo(pkg, 0);
            OpWatch.out(step, "installed pkg=" + pkg + " first=" + info.firstInstallTime + " updated=" + info.lastUpdateTime);
        } catch (PackageManager.NameNotFoundException e) {
            OpWatch.out(step, "installed pkg=" + pkg + " absent");
        }
    }

    static void usageEvents(Context context, String step, int minutes, long since) {
        long now = System.currentTimeMillis();
        UsageEvents events = context.getSystemService(UsageStatsManager.class).queryEvents(since > 0 ? since : now - minutes * 60_000L, now);
        UsageEvents.Event event = new UsageEvents.Event();
        int all = 0;
        int shown = 0;
        while (events != null && events.hasNextEvent()) {
            events.getNextEvent(event);
            all++;
            String pkg = event.getPackageName();
            if (!(pkg.equals("com.android.settings") || pkg.equals("com.android.vpndialogs")
                    || pkg.startsWith("org.visadahyu."))) continue;
            int type = event.getEventType();
            // Activity resumed (1), paused (2) and stopped (23): where the screen went.
            if (type != 1 && type != 2 && type != 23) continue;
            if (++shown > 200) continue;
            OpWatch.out(step, "event type=" + type + " pkg=" + pkg + " class=" + event.getClassName() + " at="
                    + event.getTimeStamp());
        }
        OpWatch.out(step, "events all=" + all + " shown=" + shown + " since=" + (since > 0 ? since : now - minutes * 60_000L));
    }
}
