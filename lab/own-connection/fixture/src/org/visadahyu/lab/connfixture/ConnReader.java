package org.visadahyu.lab.connfixture;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.PowerManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * What an installed app can read of the others without the network, by the calls Datapavan makes or could: which apps declare
 * the components of a push service, which Android exempts from battery optimisation, and which ran a foreground service. The
 * reader's package alone declares what these need (fixture/reader). It answers the run's broadcast with lines, of the
 * lab's own apps alone unless the extra {@code all} is true:
 *
 *   service|receiver ACTION PACKAGE,...   the apps with a component of that kind for the action, as Android's package manager tells
 *   guarded PERMISSION PACKAGE,...        the apps with a receiver that only a holder of the permission may send to
 *   declares PACKAGE PERMISSION,...       the permissions of a push service or of the exemption's request it asks for
 *   types PACKAGE TYPES                   the foreground service types its services declare, or'ed together
 *   exempt PACKAGE true|false             PowerManager.isIgnoringBatteryOptimizations
 *   foreground PACKAGE starts=N stops=N   its foreground services since {@code from}, by usage events; needs usage access
 *   done
 */
public final class ConnReader extends BroadcastReceiver {
    private static final String LAB = "org.visadahyu.lab.connfixture";

    /** The actions by which each push service reaches an app; docs/spikes/2026-12-bh7-own-connection.md gives the sources. */
    private static final String[] SERVICES = {
        "com.google.firebase.MESSAGING_EVENT",
        "com.huawei.push.action.MESSAGING_EVENT",
        "com.hihonor.push.action.MESSAGING_EVENT",
        "com.heytap.mcs.action.RECEIVE_MCS_MESSAGE",
        "com.heytap.msp.push.RECEIVE_MCS_MESSAGE",
        "org.unifiedpush.android.connector.PUSH_EVENT",
    };
    private static final String[] RECEIVERS = {
        "com.google.android.c2dm.intent.RECEIVE",
        "org.unifiedpush.android.connector.MESSAGE",
        "com.xiaomi.mipush.RECEIVE_MESSAGE",
        "com.vivo.pushclient.action.RECEIVE",
        "com.amazon.device.messaging.intent.RECEIVE",
    };
    private static final String[] GUARDS = {"com.google.android.c2dm.permission.SEND", "com.amazon.device.messaging.permission.SEND"};
    private static final String[] ASKED = {
        "com.google.android.c2dm.permission.RECEIVE",
        "com.amazon.device.messaging.permission.RECEIVE",
        "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
    };

    private boolean all;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!ConnFlags.allowed()) {
            setResultData("refused\n");
            return;
        }
        all = intent.getBooleanExtra("all", false);
        StringBuilder out = new StringBuilder("sdk " + Build.VERSION.SDK_INT + "\n");
        try {
            packages(context, out);
            foreground(context, intent.getLongExtra("from", 0), out);
        } catch (RuntimeException e) {
            out.append("error ").append(ConnRole.error(e)).append('\n');
        }
        setResultData(out + "done\n");
    }

    private void packages(Context context, StringBuilder out) {
        PackageManager manager = context.getPackageManager();
        for (String action : SERVICES) list(out, "service", action, services(manager.queryIntentServices(new Intent(action), 0)));
        for (String action : RECEIVERS) list(out, "receiver", action, receivers(manager.queryBroadcastReceivers(new Intent(action), 0)));
        PowerManager power = context.getSystemService(PowerManager.class);
        Map<String, TreeSet<String>> guarded = new TreeMap<>();
        StringBuilder each = new StringBuilder();
        for (PackageInfo app : manager.getInstalledPackages(
                PackageManager.GET_PERMISSIONS | PackageManager.GET_RECEIVERS | PackageManager.GET_SERVICES)) {
            if (!shown(app.packageName)) continue;
            if (app.receivers != null) {
                for (ActivityInfo receiver : app.receivers) {
                    if (receiver.permission != null) guarded.computeIfAbsent(receiver.permission, p -> new TreeSet<>()).add(app.packageName);
                }
            }
            if (app.requestedPermissions != null) {
                List<String> asked = new ArrayList<>(List.of(ASKED));
                asked.retainAll(List.of(app.requestedPermissions));
                if (!asked.isEmpty()) each.append("declares ").append(app.packageName).append(' ').append(String.join(",", asked)).append('\n');
            }
            int types = 0;
            if (app.services != null) for (ServiceInfo service : app.services) types |= service.getForegroundServiceType();
            if (types != 0) each.append("types ").append(app.packageName).append(' ').append(types).append('\n');
            boolean exempt = power.isIgnoringBatteryOptimizations(app.packageName);
            // Of Android's own, only those it exempts: their list is long.
            if (exempt || app.packageName.startsWith(LAB)) each.append("exempt ").append(app.packageName).append(' ').append(exempt).append('\n');
        }
        for (String guard : GUARDS) list(out, "guarded", guard, guarded.getOrDefault(guard, new TreeSet<>()));
        out.append(each);
    }

    private void foreground(Context context, long from, StringBuilder out) {
        UsageEvents events = context.getSystemService(UsageStatsManager.class).queryEvents(from, System.currentTimeMillis());
        Map<String, int[]> counts = new TreeMap<>();
        long seen = 0;
        UsageEvents.Event event = new UsageEvents.Event();
        while (events != null && events.getNextEvent(event)) {
            seen++;
            boolean start = event.getEventType() == UsageEvents.Event.FOREGROUND_SERVICE_START;
            if (!start && event.getEventType() != UsageEvents.Event.FOREGROUND_SERVICE_STOP || !shown(event.getPackageName())) continue;
            counts.computeIfAbsent(event.getPackageName(), p -> new int[2])[start ? 0 : 1]++;
        }
        out.append("events ").append(seen).append('\n');
        counts.forEach((name, n) -> out.append("foreground ").append(name).append(" starts=").append(n[0]).append(" stops=").append(n[1]).append('\n'));
    }

    private boolean shown(String name) {
        return all || name.startsWith(LAB);
    }

    private TreeSet<String> services(List<ResolveInfo> found) {
        TreeSet<String> names = new TreeSet<>();
        for (ResolveInfo one : found) names.add(one.serviceInfo.packageName);
        return names;
    }

    private TreeSet<String> receivers(List<ResolveInfo> found) {
        TreeSet<String> names = new TreeSet<>();
        for (ResolveInfo one : found) names.add(one.activityInfo.packageName);
        return names;
    }

    private void list(StringBuilder out, String kind, String of, TreeSet<String> names) {
        names.removeIf(name -> !shown(name));
        out.append(kind).append(' ').append(of).append(' ').append(names.isEmpty() ? "-" : String.join(",", names)).append('\n');
    }
}
