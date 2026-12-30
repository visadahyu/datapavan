package org.visadahyu.lab.appstate;

import android.app.ActivityManager;
import android.app.Instrumentation;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;

/**
 * Asks Android about the asked app in the three ways an app with usage access has, and says each change with its time:
 *
 *   importance: ActivityManager.getUidImportance(uid), a system API that Android's own lists leave open to reflection, asked over and over;
 *   told:       ActivityManager.addOnUidImportanceListener, the same told by Android as it changes;
 *   event:      UsageStatsManager.queryEvents, read up to now, with how late each event came into the record.
 *
 *   am instrument -w -e uid UID -e seconds N org.visadahyu.lab.appstate.asker/org.visadahyu.lab.appstate.Ask
 */
public class Ask extends Instrumentation {
    private Bundle arguments;

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        this.arguments = arguments;
        start();
    }

    private static long micros() {
        return SystemClock.elapsedRealtimeNanos() / 1000;
    }

    @Override
    public void onStart() {
        super.onStart();
        Context context = getTargetContext();
        int uid = Integer.parseInt(arguments.getString("uid"));
        long until = SystemClock.elapsedRealtime() + 1000L * Integer.parseInt(arguments.getString("seconds"));
        ActivityManager manager = context.getSystemService(ActivityManager.class);
        Bundle result = new Bundle();
        try {
            Method ask = ActivityManager.class.getMethod("getUidImportance", int.class);
            Class<?> type = Class.forName("android.app.ActivityManager$OnUidImportanceListener");
            Object listener = Proxy.newProxyInstance(Ask.class.getClassLoader(), new Class<?>[] {type}, (proxy, method, values) -> {
                switch (method.getName()) {
                    case "onUidImportance":
                        if ((int) values[0] == uid) Log.i(App.TAG, "told " + values[1] + " " + micros());
                        return null;
                    case "hashCode": return System.identityHashCode(proxy);
                    case "equals": return proxy == values[0];
                    default: return "listener";
                }
            });
            // Crossings of "on screen" (100); a second listener would tell those of "with its notification" (125).
            ActivityManager.class.getMethod("addOnUidImportanceListener", type, int.class).invoke(manager, listener, 100);
            Thread events = new Thread(() -> events(context, until));
            events.start();
            Log.i(App.TAG, "asking " + uid + " " + micros());
            long[] took = new long[200_000];
            int asked = 0, last = -1;
            while (SystemClock.elapsedRealtime() < until) {
                long before = micros();
                int now = (int) ask.invoke(manager, uid);
                long after = micros();
                if (asked < took.length) took[asked++] = after - before;
                if (now != last) Log.i(App.TAG, "importance " + last + " " + now + " " + before + " " + after);
                last = now;
                SystemClock.sleep(3);
            }
            events.join();
            took = Arrays.copyOf(took, asked);
            Arrays.sort(took);
            Log.i(App.TAG, "took asked=" + asked + " median=" + took[asked / 2] + " p99=" + took[asked * 99 / 100] + " most=" + took[asked - 1]);
            result.putString("result", "done");
        } catch (Throwable e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            Log.i(App.TAG, "refused " + cause);
            result.putString("result", "refused " + cause);
        }
        finish(0, result);
    }

    /** Each event of the asked app's, with the time Android gives it and how long after that it could be read. */
    private static void events(Context context, long until) {
        UsageStatsManager usage = context.getSystemService(UsageStatsManager.class);
        long from = System.currentTimeMillis();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        while (SystemClock.elapsedRealtime() < until) {
            long now = System.currentTimeMillis();
            UsageEvents read = usage.queryEvents(from, now + 1);
            UsageEvents.Event event = new UsageEvents.Event();
            while (read != null && read.getNextEvent(event)) {
                if (!"org.visadahyu.lab.appstate.asked".equals(event.getPackageName())) continue;
                if (!seen.add(event.getEventType() + " " + event.getTimeStamp() + " " + event.getClassName())) continue;
                long wall = System.currentTimeMillis();
                Log.i(App.TAG, "event " + event.getEventType() + " " + (micros() - (wall - event.getTimeStamp()) * 1000) + " late " + (wall - event.getTimeStamp()));
            }
            SystemClock.sleep(10);
        }
    }
}
