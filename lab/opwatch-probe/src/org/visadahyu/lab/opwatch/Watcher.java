package org.visadahyu.lab.opwatch;

import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.Process;
import android.os.SystemClock;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The probe's foreground service: it keeps the process alive while other screens are in front, and runs each step
 * that adb sends it ("am start-foreground-service -n PKG/.Watcher --es step NAME"), one after another.
 *
 * What it measures:
 * - "watch": startWatchingMode(op, null, listener) for the four ops, for every app, as Datapavan would. Each callback
 *   is logged with its op, package and time, then the probe tries to read the mode (Ops.read). Experiments 1 to 5.
 *   On registering, it logs the last registration and its process, so a gap since then shows (experiment 4).
 * - "unwatch": the watcher removed.
 * - "watch-active": startWatchingActive and startWatchingNoted, both hidden on Android 10 and reached by reflection,
 *   for the microphone, the camera and the four ops. Each callback is logged with its UID: own or another's.
 *   Experiment 7.
 * - "self-ops": this app notes and starts its own microphone and camera ops, so that a watcher of another app has
 *   something to see. The peer build runs it for experiment 7; the main build runs it as the control.
 * - "read", "packages-for-ops", "changed-packages", "usage-events": see Ops.
 * - "overlay-on", "overlay-off": see Overlay.
 * - "status": the process, and whether the watchers are registered.
 */
public final class Watcher extends Service {
    /** The four ops of ADR 0059, as Android 10 names them. */
    static final String[] FOUR = {"android:system_alert_window", "android:get_usage_stats",
            "android:request_install_packages", "android:activate_vpn"};

    private final ExecutorService steps = Executors.newSingleThreadExecutor();
    private AppOpsManager ops;
    private SharedPreferences prefs;
    private AppOpsManager.OnOpChangedListener modeListener;
    private final List<Object[]> otherListeners = new ArrayList<>();
    private int callbacks;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ops = getSystemService(AppOpsManager.class);
        prefs = getSharedPreferences("opwatch", MODE_PRIVATE);
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("opwatch", "Op watch probe (lab)", NotificationManager.IMPORTANCE_LOW));
        Notification notification = new Notification.Builder(this, "opwatch").setContentTitle("Op watch probe (lab)")
                .setSmallIcon(android.R.drawable.stat_notify_sync).build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1, notification);
        OpWatch.out("service", "created pid=" + Process.myPid() + " process_started=" + processStarted()
                + " pkg=" + getPackageName());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        String step = String.valueOf(intent.getStringExtra("step"));
        steps.execute(() -> {
            try {
                run(step, intent);
            } catch (Throwable t) {
                OpWatch.out(step, "error " + OpWatch.word(t));
            }
            OpWatch.out(step, "done pkg=" + getPackageName());
        });
        return START_NOT_STICKY;
    }

    private void run(String step, Intent intent) throws Exception {
        switch (step) {
            case "watch": watch(); break;
            case "unwatch": unwatch(); break;
            case "watch-active": watchOthers(); break;
            case "self-ops": selfOps(); break;
            case "read": Ops.read(this, step, intent.getStringExtra("pkg")); break;
            case "packages-for-ops": Ops.packagesForOps(this, step); break;
            case "changed-packages": Ops.changedPackages(this, step, prefs, intent.getStringExtra("pkg")); break;
            case "usage-events": Ops.usageEvents(this, step, intent.getIntExtra("minutes", 10), intent.getLongExtra("since", 0)); break;
            case "overlay-on": Overlay.show(this, step); break;
            case "overlay-off": Overlay.hide(this, step); break;
            case "status":
                OpWatch.out(step, "pid=" + Process.myPid() + " process_started=" + processStarted()
                        + " mode_watcher=" + (modeListener != null) + " callbacks=" + callbacks
                        + " other_watchers=" + otherListeners.size());
                break;
            default: OpWatch.out(step, "unknown where=service");
        }
    }

    /** The wall-clock time this process started, in milliseconds. */
    private static long processStarted() {
        return System.currentTimeMillis() - (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime());
    }

    private void watch() {
        if (modeListener != null) {
            OpWatch.out("watch", "already pid=" + Process.myPid());
            return;
        }
        // The gap logic: what was the last registration, and in which process? Anything changed since it is unseen.
        long now = System.currentTimeMillis();
        OpWatch.out("watch", "previous registered_at=" + prefs.getLong("registered_at", 0) + " pid="
                + prefs.getInt("registered_pid", 0) + " boot_now=" + (now - SystemClock.elapsedRealtime()));
        modeListener = (op, packageName) -> {
            long at = System.currentTimeMillis();
            callbacks++;
            OpWatch.out("watch", "callback op=" + op + " pkg=" + packageName + " at=" + at
                    + " thread=" + OpWatch.word(Thread.currentThread().getName()));
            // The read, off the binder thread, in the order the callbacks came.
            steps.execute(() -> Ops.readOne(this, "watch", op, packageName));
        };
        for (String op : FOUR) {
            try {
                ops.startWatchingMode(op, null, modeListener);
                OpWatch.out("watch", "registered op=" + op);
            } catch (RuntimeException e) {
                OpWatch.out("watch", "refused op=" + op + " error=" + OpWatch.word(e));
            }
        }
        prefs.edit().putLong("registered_at", now).putInt("registered_pid", Process.myPid()).commit();
        OpWatch.out("watch", "ready pid=" + Process.myPid() + " at=" + now);
    }

    private void unwatch() {
        if (modeListener != null) ops.stopWatchingMode(modeListener);
        modeListener = null;
        OpWatch.out("unwatch", "removed callbacks=" + callbacks);
    }

    /** An op's code on this Android: by the hidden strOpToOp, or the code Android 10 gives it. */
    static int code(String op) {
        try {
            return (int) AppOpsManager.class.getMethod("strOpToOp", String.class).invoke(null, op);
        } catch (ReflectiveOperationException | RuntimeException e) {
            switch (op) {
                case "android:camera": return 26;
                case "android:record_audio": return 27;
                case "android:system_alert_window": return 24;
                case "android:get_usage_stats": return 43;
                case "android:activate_vpn": return 47;
                case "android:request_install_packages": return 66;
                default: return -1;
            }
        }
    }

    /**
     * startWatchingActive(int[], OnOpActiveChangedListener) and startWatchingNoted(int[], OnOpNotedListener), the
     * forms Android 10 has (hidden). Each listener is a proxy of the interface the method takes, so the code does not
     * depend on the interface's shape in the SDK it is built with. Every call of any of its methods is logged.
     */
    private void watchOthers() {
        String[] names = {"android:record_audio", "android:camera", FOUR[0], FOUR[1], FOUR[2], FOUR[3]};
        int[] codes = new int[names.length];
        for (int i = 0; i < names.length; i++) codes[i] = code(names[i]);
        int self = Process.myUid();
        // Which forms of the watchers this Android has, public or hidden.
        for (Method m : AppOpsManager.class.getDeclaredMethods()) {
            if (!m.getName().startsWith("startWatching")) continue;
            StringBuilder form = new StringBuilder();
            for (Class<?> p : m.getParameterTypes()) form.append(form.length() == 0 ? "" : ",").append(p.getSimpleName());
            OpWatch.out("watch-active", "form " + m.getName() + "(" + form + ")");
        }
        for (String kind : new String[] {"startWatchingActive", "startWatchingNoted"}) {
            Method method = null;
            for (Method m : AppOpsManager.class.getMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (m.getName().equals(kind) && p.length == 2 && p[0] == int[].class && p[1].isInterface()) method = m;
            }
            if (method == null) {
                for (Method m : AppOpsManager.class.getDeclaredMethods()) {
                    Class<?>[] p = m.getParameterTypes();
                    if (m.getName().equals(kind) && p.length == 2 && p[0] == int[].class && p[1].isInterface()) method = m;
                }
            }
            if (method == null) {
                OpWatch.out("watch-active", "hidden kind=" + kind + " form=int[]");
                continue;
            }
            Class<?> type = method.getParameterTypes()[1];
            Object listener = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, m, args) -> {
                if (m.getDeclaringClass() == Object.class) {
                    if (m.getName().equals("hashCode")) return System.identityHashCode(proxy);
                    if (m.getName().equals("equals")) return proxy == args[0];
                    return "opwatch-" + kind;
                }
                StringBuilder line = new StringBuilder("callback kind=" + kind + " method=" + m.getName());
                if (args != null) {
                    for (Object a : args) line.append(' ').append(OpWatch.word(a));
                    for (Object a : args) {
                        if (a instanceof Integer && (Integer) a > 1000) {
                            line.append(" who=").append((Integer) a == self ? "own" : "other");
                            break;
                        }
                    }
                }
                OpWatch.out("watch-active", line.append(" at=").append(System.currentTimeMillis()).toString());
                return null;
            });
            try {
                method.setAccessible(true);
                method.invoke(ops, codes, listener);
                otherListeners.add(new Object[] {kind, listener});
                OpWatch.out("watch-active", "registered kind=" + kind + " interface=" + type.getName());
            } catch (InvocationTargetException e) {
                OpWatch.out("watch-active", "refused kind=" + kind + " error=" + OpWatch.word(e.getCause()));
            } catch (ReflectiveOperationException | RuntimeException e) {
                OpWatch.out("watch-active", "hidden kind=" + kind + " error=" + OpWatch.word(e));
            }
        }
        OpWatch.out("watch-active", "ready uid=" + self);
    }

    /** This app's own microphone and camera ops: noted once, and started for two seconds. Nothing is recorded. */
    private void selfOps() throws InterruptedException {
        int uid = Process.myUid();
        String pkg = getPackageName();
        for (String op : new String[] {"android:record_audio", "android:camera"}) {
            OpWatch.out("self-ops", "noted op=" + op + " mode=" + ops.noteOpNoThrow(op, uid, pkg) + " uid=" + uid);
            OpWatch.out("self-ops", "started op=" + op + " mode=" + ops.startOpNoThrow(op, uid, pkg));
            Thread.sleep(2000);
            ops.finishOp(op, uid, pkg);
            OpWatch.out("self-ops", "finished op=" + op);
        }
    }
}
