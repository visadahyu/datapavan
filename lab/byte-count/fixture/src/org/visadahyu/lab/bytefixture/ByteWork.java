package org.visadahyu.lab.bytefixture;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.TrafficStats;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

/**
 * One case: the operations of the extra {@code do}, comma-separated, one after the other, each {@code NAME:N}:
 *
 * - {@code tcp-down}, {@code tcp-up}, {@code udp-down}, {@code udp-up}: N bytes of payload ({@link ByteTraffic});
 * - {@code download}: a file of N bytes, by Android's DownloadManager ({@link ByteAndroid});
 * - {@code dns}: N names looked up, each new and none that exists ({@link ByteAndroid});
 * - {@code stream-down}, {@code stream-up}, {@code datagrams}, {@code flood}: an app that goes on moving bytes, N
 *   milliseconds at most, or until an intent with the extra {@code halt} names the case ({@link ByteStream}).
 *
 * The extra {@code net} says which network the app must have first, as Android gives it to the app: {@code vpn},
 * {@code direct} (no VPN) or {@code any}; it is waited for, 30 s at most, before each operation. {@code pace} is the most
 * bytes a second of a TCP download or stream, 0 for as fast as it goes; {@code every} the microseconds between two
 * {@code datagrams}; {@code pause} the milliseconds between operations;
 * {@code tries} how often a broken TCP operation is asked again for the rest of its bytes (a network that changes);
 * {@code tag} the tag, in hexadecimal, the app sets on its own sockets, as any app may (TrafficStats).
 *
 * One line per operation goes to the device's log under the tag ByteFixture, and one when the case is done:
 *
 *   run=R case=C pkg=P uid=U kind=op op=NAME asked=N moved=N datagrams=N vpn=true|false beneath=wifi|cellular|...
 *   start=MS end=MS result=ok|failed [error=...]
 *   run=R case=C pkg=P uid=U kind=turn at=MS from=inside|direct|none to=inside|direct|none
 *   run=R case=C pkg=P uid=U kind=done at=MS
 *
 * An operation that goes on adds, before start: beneath-end=..., what is beneath once it ends; inside=N direct=N, the bytes
 * of payload it handed to the tunnel's network and to another; none=N, how often it had no network; turns=N, how often its
 * way out changed, each a turn's line of its own; longest=MS, its longest pause.
 */
final class ByteWork implements Runnable {
    static final String TAG = "ByteFixture";
    private static final long NETWORK_WAIT_MS = 30_000;

    /** What an operation moved: bytes of payload, datagrams for UDP (lookups for DNS), and why it failed, or null. */
    static final class Moved {
        long bytes;
        long datagrams;
        String error;
        /** Of an operation that goes on, what {@link ByteStream} adds to its line; else empty. */
        String more = "";
    }

    private final Context context;
    private final Bundle extras;
    private final String head;
    private final String name;

    ByteWork(Context context, Bundle extras) {
        this.context = context;
        this.extras = extras;
        this.name = extras.getString("case");
        this.head = "run=" + extras.getString("run") + " case=" + name + " pkg=" + context.getPackageName()
                + " uid=" + Process.myUid();
    }

    static void out(String line) {
        Log.i(TAG, line);
    }

    static String error(Throwable e) {
        String text = e.getClass().getSimpleName() + ":" + e.getMessage();
        return text.replaceAll("[^A-Za-z0-9_.:()=/-]+", "_");
    }

    @Override
    public void run() {
        if (!ByteFlags.allowed()) {
            out(head + " kind=refused why=not-an-emulator");
            return;
        }
        String net = extras.getString("net", "any");
        int pause = number("pause", 0);
        String tag = extras.getString("tag");
        if (tag != null) TrafficStats.setThreadStatsTag(Integer.parseUnsignedInt(tag, 16));
        for (String item : extras.getString("do", "").split(",")) {
            String[] parts = item.split(":");
            if (parts.length != 2 || !parts[1].matches("[0-9]{1,9}")) {
                out(head + " kind=op op=" + parts[0] + " asked=0 moved=0 datagrams=0 vpn=- beneath=- start=0 end=0"
                        + " result=failed error=not-an-operation");
                continue;
            }
            long asked = Long.parseLong(parts[1]);
            String seen = network(net);
            long start = System.currentTimeMillis();
            Moved moved = new Moved();
            if (seen == null) {
                moved.error = "no-network-as-asked:" + net;
                seen = "vpn=- beneath=-";
            } else {
                try {
                    act(parts[0], asked, moved);
                } catch (Exception e) {
                    moved.error = error(e);
                }
            }
            out(head + " kind=op op=" + parts[0] + " asked=" + asked + " moved=" + moved.bytes + " datagrams=" + moved.datagrams
                    + " " + seen + moved.more + " start=" + start + " end=" + System.currentTimeMillis()
                    + (moved.error == null ? " result=ok" : " result=failed error=" + moved.error));
            if (pause > 0) SystemClock.sleep(pause);
        }
        out(head + " kind=done at=" + System.currentTimeMillis());
    }

    private void act(String op, long asked, Moved moved) throws Exception {
        switch (op) {
            case "stream-down":
            case "stream-up":
            case "datagrams":
            case "flood":
                new ByteStream(extras.getString("server"), extras.getString("run"), name, number("pace", 0),
                        number("every", 1_000), head).move(op, asked, moved);
                String after = network("any");
                moved.more = " beneath-end=" + (after == null ? "-" : after.replaceFirst(".*beneath=", "")) + moved.more;
                break;
            case "tcp-down":
            case "tcp-up":
            case "udp-down":
            case "udp-up":
                new ByteTraffic(extras.getString("server"), name, number("pace", 0), number("tries", 1)).move(op, asked, moved);
                break;
            case "download":
                ByteAndroid.download(context, extras.getString("server"), name, asked, moved);
                break;
            case "dns":
                ByteAndroid.lookUp(extras.getString("run"), name, asked, moved);
                break;
            default:
                moved.error = "not-an-operation";
        }
    }

    private int number(String key, int otherwise) {
        String value = extras.getString(key);
        return value == null ? otherwise : Integer.parseInt(value);
    }

    /** The app's own network once it is as {@code net} asks: whether it is a VPN, and what Android says is beneath. */
    private String network(String net) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        long deadline = SystemClock.elapsedRealtime() + NETWORK_WAIT_MS;
        do {
            Network active = manager.getActiveNetwork();
            NetworkCapabilities is = active == null ? null : manager.getNetworkCapabilities(active);
            if (is != null) {
                boolean vpn = is.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
                if (net.equals("any") || net.equals(vpn ? "vpn" : "direct")) {
                    String beneath = is.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "wifi" : "";
                    if (is.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) beneath += beneath.isEmpty() ? "cellular" : "+cellular";
                    return "vpn=" + vpn + " beneath=" + (beneath.isEmpty() ? "other" : beneath);
                }
            }
            SystemClock.sleep(200);
        } while (SystemClock.elapsedRealtime() < deadline);
        return null;
    }
}
