package org.visadahyu.lab.gapsprobe;

import android.app.AppOpsManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.ProxyInfo;
import android.net.RouteInfo;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;
import android.system.OsConstants;
import java.lang.reflect.InvocationTargetException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * vpn-owner (M2, ADR 0048's one-vpn, part "owner"): what this app, with no special access, reads of which app holds
 * the VPN. The step names the moment the run reads in. One line per item, each the answer or the exception (class
 * and message), so that a refusal is recorded as one:
 * <ul>
 *   <li>"reader": this build's package, target SDK, TEST_ONLY and DEBUGGABLE flags, and the Android version;</li>
 *   <li>"sees": whether getPackageInfo sees each of the lab's two VPN apps by name;</li>
 *   <li>"active" and "network": for its active network and each VPN network getAllNetworks lists, getOwnerUid() and
 *       getAdministratorUids() (Android 11 and later; the latter a system API, reached by reflection), the transport info's toString(), the capabilities'
 *       toString(), and the link properties (addresses, DNS servers, routes, MTU, HTTP proxy, interface);</li>
 *   <li>"setting": Settings.Secure.getString of always_on_vpn_app and always_on_vpn_lockdown;</li>
 *   <li>"table": a query of the whole Settings.Secure table, no selection, keeping only the rows whose name holds
 *       "vpn" (name and value), and the count of rows it returned;</li>
 *   <li>"vpn-app": each package it sees that declares a service for the android.net.VpnService intent;</li>
 *   <li>"consent": AppOpsManager.unsafeCheckOpNoThrow("android:activate_vpn") for each of those, and for the two
 *       lab VPN apps by name (with the UID the run passes as the extra "uid_observer" or "uid_peer" when this app
 *       cannot see one; otherwise that one is not asked);</li>
 *   <li>"socket-owner": getConnectionOwnerUid for one of its own UDP sockets, connected but sending nothing
 *       ("pair=own"); a reader without the INTERNET permission, which may open no socket, asks for a made-up pair of
 *       addresses reserved for documentation instead ("pair=made-up"), so that the question is asked all the same.</li>
 * </ul>
 */
final class VpnOwner {
    static final String OBSERVER = "org.visadahyu.lab.gapsobserver";
    static final String OBSERVER_PEER = "org.visadahyu.lab.gapsobserver.peer";
    private static final String B = "vpn-owner";

    private VpnOwner() {}

    static void run(Context context, String step, Intent intent) {
        reader(context, B, step);
        PackageManager packages = context.getPackageManager();
        Map<String, Integer> seen = new LinkedHashMap<>();
        for (String name : new String[] {OBSERVER, OBSERVER_PEER}) {
            try {
                PackageInfo info = packages.getPackageInfo(name, 0);
                seen.put(name, info.applicationInfo.uid);
                out(step, "sees package=" + name + " visible=true uid=" + info.applicationInfo.uid);
            } catch (Exception e) {
                out(step, "sees package=" + name + " visible=false " + error(e));
            }
        }
        ConnectivityManager connectivity = context.getSystemService(ConnectivityManager.class);
        try {
            Network active = connectivity.getActiveNetwork();
            if (active == null) out(step, "active none");
            else network(connectivity, step, "active", active);
        } catch (Exception e) {
            out(step, "active " + error(e));
        }
        try {
            int vpns = 0;
            for (Network network : connectivity.getAllNetworks()) {
                NetworkCapabilities caps = connectivity.getNetworkCapabilities(network);
                if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
                vpns++;
                network(connectivity, step, "network", network);
            }
            out(step, "networks vpn=" + vpns);
        } catch (Exception e) {
            out(step, "networks " + error(e));
        }
        ContentResolver resolver = context.getContentResolver();
        for (String name : new String[] {"always_on_vpn_app", "always_on_vpn_lockdown"}) {
            try {
                out(step, "setting name=" + name + " answer=read value=" + GapsProbe.word(Settings.Secure.getString(resolver, name)));
            } catch (Exception e) {
                out(step, "setting name=" + name + " answer=refused " + error(e));
            }
        }
        table(resolver, step);
        List<String> declaring = new ArrayList<>();
        try {
            for (ResolveInfo info : packages.queryIntentServices(new Intent("android.net.VpnService"), 0)) {
                if (info.serviceInfo == null) continue;
                String name = info.serviceInfo.packageName;
                if (!declaring.contains(name)) declaring.add(name);
                out(step, "vpn-app package=" + name + " service=" + info.serviceInfo.name + " exported=" + info.serviceInfo.exported
                        + " permission=" + info.serviceInfo.permission);
            }
            out(step, "vpn-apps count=" + declaring.size());
        } catch (Exception e) {
            out(step, "vpn-apps " + error(e));
        }
        AppOpsManager ops = context.getSystemService(AppOpsManager.class);
        List<String> asked = new ArrayList<>(declaring);
        for (String name : new String[] {OBSERVER, OBSERVER_PEER}) if (!asked.contains(name)) asked.add(name);
        for (String name : asked) {
            Integer uid = seen.get(name);
            String from = "package";
            if (uid == null) {
                try {
                    uid = packages.getApplicationInfo(name, 0).uid;
                } catch (Exception e) {
                    String extra = name.equals(OBSERVER) ? "uid_observer" : name.equals(OBSERVER_PEER) ? "uid_peer" : null;
                    if (extra != null && intent != null && intent.hasExtra(extra)) {
                        uid = intent.getIntExtra(extra, -1);
                        from = "run";
                    }
                }
            }
            if (uid == null) {
                out(step, "consent package=" + name + " uid=unseen answer=not-asked");
                continue;
            }
            try {
                int mode = ops.unsafeCheckOpNoThrow("android:activate_vpn", uid, name);
                out(step, "consent package=" + name + " uid=" + uid + " uid_from=" + from + " answer=" + mode(mode));
            } catch (Exception e) {
                out(step, "consent package=" + name + " uid=" + uid + " uid_from=" + from + " answer=refused " + error(e));
            }
        }
        socketOwner(context, connectivity, step);
    }

    /** The reader's own build: its package, target SDK, flags and the Android version (also logged at start). */
    static void reader(Context context, String behaviour, String step) {
        GapsProbe.out(behaviour, step, "reader " + readerLine(context));
    }

    static String readerLine(Context context) {
        ApplicationInfo app = context.getApplicationInfo();
        return "package=" + context.getPackageName() + " target=" + app.targetSdkVersion
                + " test_only=" + ((app.flags & ApplicationInfo.FLAG_TEST_ONLY) != 0)
                + " debuggable=" + ((app.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0)
                + " sdk=" + Build.VERSION.SDK_INT + " uid=" + Process.myUid();
    }

    private static void network(ConnectivityManager connectivity, String step, String what, Network network) {
        NetworkCapabilities caps;
        try {
            caps = connectivity.getNetworkCapabilities(network);
        } catch (Exception e) {
            out(step, what + " id=" + network + " caps " + error(e));
            return;
        }
        if (caps == null) {
            out(step, what + " id=" + network + " caps=unreadable");
        } else {
            boolean vpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
            String owner;
            String admins;
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    owner = Integer.toString(caps.getOwnerUid());
                } catch (Exception e) {
                    owner = error(e);
                }
                // A system API, outside the SDK an app compiles against: reached by reflection, as any app may try.
                try {
                    Object uids = NetworkCapabilities.class.getMethod("getAdministratorUids").invoke(caps);
                    admins = uids instanceof int[] ? Arrays.toString((int[]) uids).replace(" ", "") : String.valueOf(uids);
                } catch (InvocationTargetException e) {
                    admins = error(e.getCause());
                } catch (Exception e) {
                    admins = error(e);
                }
            } else {
                owner = "unavailable-api" + Build.VERSION.SDK_INT;
                admins = owner;
            }
            out(step, what + " id=" + network + " vpn=" + vpn + " owner_uid=" + owner + " admin_uids=" + admins);
            try {
                out(step, what + " id=" + network + " transport_info=" + whole(caps.getTransportInfo()));
            } catch (Exception e) {
                out(step, what + " id=" + network + " transport_info " + error(e));
            }
            out(step, what + " id=" + network + " caps=" + whole(caps));
        }
        try {
            LinkProperties link = connectivity.getLinkProperties(network);
            if (link == null) {
                out(step, what + " id=" + network + " link=unreadable");
                return;
            }
            List<String> addresses = new ArrayList<>();
            for (LinkAddress address : link.getLinkAddresses()) addresses.add(address.toString());
            List<String> dns = new ArrayList<>();
            for (InetAddress server : link.getDnsServers()) dns.add(server.getHostAddress());
            List<String> routes = new ArrayList<>();
            // A default route as "default": its unspecified address (0.0.0.0/0, ::/0) is no address of anywhere.
            for (RouteInfo route : link.getRoutes()) routes.add((route.isDefaultRoute() ? "default" : route.getDestination().toString()) + ">" + route.getInterface());
            ProxyInfo proxy = link.getHttpProxy();
            out(step, what + " id=" + network + " link iface=" + link.getInterfaceName() + " addresses=" + list(addresses)
                    + " dns=" + list(dns) + " mtu=" + link.getMtu() + " proxy=" + (proxy == null ? "none" : whole(proxy))
                    + " routes=" + list(routes));
        } catch (Exception e) {
            out(step, what + " id=" + network + " link " + error(e));
        }
    }

    /** The whole Secure table, no selection; only rows whose name holds "vpn" are logged. */
    private static void table(ContentResolver resolver, String step) {
        try (Cursor cursor = resolver.query(Settings.Secure.CONTENT_URI, null, null, null, null)) {
            if (cursor == null) {
                out(step, "table answer=null");
                return;
            }
            int name = cursor.getColumnIndex("name");
            int value = cursor.getColumnIndex("value");
            int rows = 0;
            int kept = 0;
            while (cursor.moveToNext()) {
                rows++;
                String key = name < 0 ? null : cursor.getString(name);
                if (key == null || !key.toLowerCase(Locale.ROOT).contains("vpn")) continue;
                kept++;
                out(step, "table row name=" + GapsProbe.word(key) + " value=" + GapsProbe.word(value < 0 ? null : cursor.getString(value)));
            }
            out(step, "table answer=read rows=" + rows + " vpn_rows=" + kept + " name_column=" + (name >= 0));
        } catch (Exception e) {
            out(step, "table answer=refused " + error(e));
        }
    }

    /**
     * getConnectionOwnerUid for one of this app's own UDP sockets: connected to the lab's server, sending nothing. A
     * reader without the INTERNET permission may open no socket: it asks for a made-up pair instead, 192.0.2.10:40000 to
     * 192.0.2.1:9 (TEST-NET-1, RFC 5737), which no socket holds.
     */
    private static void socketOwner(Context context, ConnectivityManager connectivity, String step) {
        if (context.checkSelfPermission(android.Manifest.permission.INTERNET) != PackageManager.PERMISSION_GRANTED) {
            try {
                InetSocketAddress local = new InetSocketAddress(InetAddress.getByAddress(new byte[] {(byte) 192, 0, 2, 10}), 40000);
                InetSocketAddress remote = new InetSocketAddress(InetAddress.getByAddress(new byte[] {(byte) 192, 0, 2, 1}), 9);
                int uid = connectivity.getConnectionOwnerUid(OsConstants.IPPROTO_UDP, local, remote);
                out(step, "socket-owner answer=" + uid + " my_uid=" + Process.myUid() + " pair=made-up");
            } catch (Exception e) {
                out(step, "socket-owner answer=refused my_uid=" + Process.myUid() + " pair=made-up " + error(e));
            }
            return;
        }
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(new InetSocketAddress(GapsProbe.LAB_HOST, 9));
            InetSocketAddress local = new InetSocketAddress(socket.getLocalAddress(), socket.getLocalPort());
            InetSocketAddress remote = new InetSocketAddress(GapsProbe.LAB_HOST, 9);
            try {
                int uid = connectivity.getConnectionOwnerUid(OsConstants.IPPROTO_UDP, local, remote);
                out(step, "socket-owner answer=" + uid + " my_uid=" + Process.myUid() + " pair=own");
            } catch (Exception e) {
                out(step, "socket-owner answer=refused my_uid=" + Process.myUid() + " pair=own " + error(e));
            }
        } catch (Exception e) {
            out(step, "socket-owner socket " + error(e));
        }
    }

    private static String mode(int mode) {
        switch (mode) {
            case AppOpsManager.MODE_ALLOWED: return "allowed";
            case AppOpsManager.MODE_IGNORED: return "ignored";
            case AppOpsManager.MODE_ERRORED: return "errored";
            case AppOpsManager.MODE_DEFAULT: return "default";
            case AppOpsManager.MODE_FOREGROUND: return "foreground";
            default: return "mode-" + mode;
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

    private static String list(List<String> values) {
        return values.isEmpty() ? "-" : whole(String.join(",", values));
    }

    private static void out(String step, String line) {
        GapsProbe.out(B, step, line);
    }
}
