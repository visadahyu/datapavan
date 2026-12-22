package org.visadahyu.lab.gapsobserver;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The reference observer's VPN (M1's pre-registration, "The reference observer"). With apps=lab its tunnel takes
 * only the lab's apps (the probe, its peer and the fixture); with apps=every it takes every app, as Advanced's does,
 * since getConnectionOwnerUid names only UIDs inside the VPN's own range, and the resolver's lookups may leave under
 * a UID of the system. With routes=lab it routes only the lab's own addresses: the lab's server (10.0.2.2) and its
 * own DNS address (10.222.0.53); with routes=all, every address of both families, for loopback.
 * It reads each packet, and at the first packet of each new five-tuple asks getConnectionOwnerUid for its owner at
 * once, keeping the time it read the packet and how long the question took. It drops every packet, except that a DNS
 * query to its own address is answered (ObserverPackets.answer). It forwards nothing and opens no socket.
 *
 * Its record is read with `dumpsys activity service org.visadahyu.lab.gapsobserver/.ObserverService`:
 * "running", "observer routes=<lab|all> apps=<lab|every|peer> mode=<extras|stored|-> ttl=... since=... list=...", then one
 * line per flow in the columns of Advanced's debug flows, so that lab/run.sh and lab/redact-flows.awk read both alike:
 *
 *   flow <tcp|udp> <app address:port> <destination:port> <uid or -> seen first=<ms, UTC epoch> ask_us=<µs> packets=<n> - <query name or -> -
 *
 * The argument "dns-uncached on|off" sets its answers' time to live to 0 or back to 300 seconds, and the line
 * "dns-uncached on|off" says it was done. Since M4 (ADR 0048's lockdown) the record also holds, before the flows:
 * <ul>
 *   <li>"tunnel state=<up|down> fd_open=<b> since=<ms|0> starts=<n>": its tunnel now, read when the dump is asked;</li>
 *   <li>"lockdown is_always_on=<b> is_lockdown_enabled=<b>": VpnService.isAlwaysOn() and isLockdownEnabled() (API 29,
 *       the observer's minimum) read live at the dump, the system's own word on this app, never a value kept from a
 *       start that came before lockdown was set;</li>
 *   <li>"flows kept=<n> max=4096 overflow=<n>": the flows it holds and how many it dropped, eldest first, to stay at
 *       4096 (a run reads it often, and records an overflow).</li>
 * </ul>
 * The record's last line is "vpn pkg=<package> fd_open=<true|false>".
 *
 * The mode (M4): started with the extras "routes" and "apps" (by its screen), it takes them; started without them, as
 * Android starts an always-on VPN app, it takes the mode its screen stored (GapsObserver's action "mode"), lab and lab
 * when none was stored, as before M4. It has no switch that holds its tunnel down and no step that stops it for a
 * phase: lockdown with no tunnel is not measured with it (ADR 0048's lockdown amendment).
 *
 * Two builds (M2, ADR 0048's one-vpn): this package, and its peer (lab/gaps-observer/build.sh --peer,
 * org.visadahyu.lab.gapsobserver.peer), which takes its own session name (its package), tunnel addresses, DNS
 * address and MTU ({@link Tunnel}), so that the two VPNs can be told apart wherever Android shows them. Beside the
 * lines above, each build logs, under the same tag, lines "vpn pkg=<package> <event> ... time=<ms, UTC epoch>":
 * establish's result (ok, null or the exception), onRevoke, a stop asked by its screen (the extra "stop"), its
 * end, and whether the tunnel's descriptor is open at each.
 *
 * On a phone (M6, ADR 0048's amendment of 2026-12-21): nobody may be there when a cable is pulled or a script dies, so a
 * tunnel started on a phone has an end fixed at its start ({@link #PHONE_LIFETIME_S} seconds, or the fewer that the
 * extra "lifetime_s" asks for), which no later start moves. At the end it closes its descriptor, stops, and ends its own
 * process (as it does whenever its tunnel closes there), from an alarm on the elapsed clock that wakes the phone and works in idle; a timer of its own and every
 * packet it reads look at the same end. The dump then holds one line more, "phone lifetime_s=<s> left_s=<s>". A phone
 * is any device that is not an emulator by its hardware name, or a start with the extra "phone". With apps=peer (M6's
 * vpn-seen) its tunnel takes the probe's peer alone, so that the probe is the app left out. On an emulator without the
 * extra, nothing of this runs and its output is as before. On a phone it never takes every app.
 */
public final class ObserverService extends VpnService {
    static final String TAG = "GapsObserver";
    static final String TUN4 = "10.222.0.1";
    static final String DNS4 = "10.222.0.53";
    static final String TUN6 = "fd00:2:fd00:2:fd00:2:fd00:1";
    static final String LAB_SERVER = "10.0.2.2";
    /** The peer build's own: another session name, other addresses in the lab's range, another MTU (M2). */
    static final String PEER = "org.visadahyu.lab.gapsobserver.peer";
    static final String TUN4_PEER = "10.222.0.2";
    static final String DNS4_PEER = "10.222.0.54";
    static final String TUN6_PEER = "fd00:2:fd00:2:fd00:2:fd00:2";
    /**
     * The lab's apps, the only ones in its tunnel; it takes no list from outside. Since M2 also the probe's two
     * readers (lab/gaps-probe/build.sh --reader29 and --visible), each kept only when installed.
     */
    private static final String[] LAB_APPS = {"org.visadahyu.lab.gapsprobe", "org.visadahyu.lab.gapsprobe.peer", "org.visadahyu.lab.gapsfixture",
            "org.visadahyu.lab.gapsprobe.reader29", "org.visadahyu.lab.gapsprobe.visible"};
    /** The flows it keeps, the latest ones (a run reads them every few seconds). */
    private static final int KEPT = 4096;

    /** The longest life of a tunnel on a phone, in seconds, and its default (M6). */
    static final int PHONE_LIFETIME_S = 600;
    private static final int PHONE_LIFETIME_MIN_S = 10;
    private static final String EXPIRE = "org.visadahyu.lab.gapsobserver.EXPIRE";
    /** The probe's peer, apps=peer's only app. */
    private static final String PROBE_PEER = "org.visadahyu.lab.gapsprobe.peer";

    private ParcelFileDescriptor tun;
    private Tunnel tunnel;
    private Thread reader;
    private volatile boolean zero;
    private String routes = "lab";
    private String take = "lab";
    /** The tunnel's end on the elapsed clock, in ms, and its life in seconds; 0 where it has none (an emulator). */
    private volatile long endsAt;
    private int lifetime;
    private BroadcastReceiver expiry;
    private PendingIntent alarm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private String modeFrom = "-";
    private long since;
    private int starts;
    private long overflow;
    private final List<String> apps = new ArrayList<>();
    private final Map<String, Flow> flows = new LinkedHashMap<String, Flow>(KEPT, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Flow> eldest) {
            if (size() <= KEPT) return false;
            overflow++;
            return true;
        }
    };

    /** The tunnel's parameters of this build: the first build's as before M2, or the peer's. */
    static final class Tunnel {
        final String session;
        final String tun4;
        final String dns4;
        final String tun6;
        final int mtu;

        private Tunnel(String session, String tun4, String dns4, String tun6, int mtu) {
            this.session = session;
            this.tun4 = tun4;
            this.dns4 = dns4;
            this.tun6 = tun6;
            this.mtu = mtu;
        }

        static Tunnel of(String packageName) {
            return PEER.equals(packageName) ? new Tunnel(PEER, TUN4_PEER, DNS4_PEER, TUN6_PEER, 1400)
                    : new Tunnel("Gaps observer (lab)", TUN4, DNS4, TUN6, 1500);
        }
    }

    /** The stored mode's file (M4). */
    private static final String MODE = "observer-mode";

    /** Stores the mode routes ("lab" or "all") and apps ("lab" or "every") for a start without extras; true once written. */
    static boolean storeMode(Context context, String routes, String apps) {
        return context.getSharedPreferences(MODE, Context.MODE_PRIVATE).edit()
                .putString("routes", "all".equals(routes) ? "all" : "lab")
                .putString("apps", "every".equals(apps) ? "every" : "lab")
                .commit();
    }

    /** One line of M2's: the package first, so that the two builds' lines are told apart in one logcat. */
    static void say(Context context, String what) {
        Log.i(TAG, "vpn pkg=" + context.getPackageName() + " " + what + " time=" + System.currentTimeMillis());
    }

    /** Whether the tunnel's descriptor is open now. */
    private boolean open() {
        ParcelFileDescriptor mine = tun;
        return mine != null && mine.getFileDescriptor().valid();
    }

    /** One flow: the owner Android named at its first packet, when, and how long the question took. */
    private static final class Flow {
        final String uid;
        final long first;
        final long askMicros;
        final String name;
        int packets = 1;

        Flow(String uid, long first, long askMicros, String name) {
            this.uid = uid;
            this.first = first;
            this.askMicros = askMicros;
            this.name = name;
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getBooleanExtra("stop", false)) {
            // M2: a stop by closing the tunnel's descriptor, the only way Android ends a VPN it keeps bound.
            say(this, "stop fd_open=" + open());
            close();
            say(this, "stopped fd_open=" + open());
            stopSelf();
            return START_NOT_STICKY;
        }
        if (tun == null) {
            if (intent != null && intent.hasExtra("routes")) {
                routes = "all".equals(intent.getStringExtra("routes")) ? "all" : "lab";
                take = takes(intent.getStringExtra("apps"));
                modeFrom = "extras";
            } else {
                // Android's own start of an always-on VPN app carries none of the app's extras (M4).
                SharedPreferences stored = getSharedPreferences(MODE, MODE_PRIVATE);
                routes = "all".equals(stored.getString("routes", "lab")) ? "all" : "lab";
                take = "every".equals(stored.getString("apps", "lab")) ? "every" : "lab";
                modeFrom = "stored";
            }
            say(this, "start mode=" + modeFrom + " routes=" + routes + " apps=" + take + " intent=" + (intent != null));
            try {
                if (phone(intent)) {
                    // No step of M6 takes a phone's other apps: this build never does.
                    if (take.equals("every")) throw new IOException("a phone's other apps are never taken");
                    limit(intent);
                }
                establish();
            } catch (Exception e) {
                Log.i(TAG, "observer establish failed " + e.getClass().getSimpleName());
                if (tun != null) close(); else unlimit();
                stopSelf();
            }
        }
        return START_NOT_STICKY;
    }

    /** The apps a start asks for: "every", "peer" (M6), or "lab" for anything else. */
    static String takes(String asked) {
        return "every".equals(asked) || "peer".equals(asked) ? asked : "lab";
    }

    /** Whether this start is on a phone: it says so, or the hardware is not an emulator's (M6). */
    static boolean phone(Intent intent) {
        return intent != null && intent.getBooleanExtra("phone", false)
                || !(Build.HARDWARE.equals("ranchu") || Build.HARDWARE.equals("goldfish"));
    }

    /**
     * Fixes the tunnel's end before it is established: a tunnel on a phone whose end cannot be set is not started. The
     * receiver lives in this process, as the tunnel does: with the process gone, so is the tunnel.
     */
    private void limit(Intent intent) {
        int asked = intent == null ? PHONE_LIFETIME_S : intent.getIntExtra("lifetime_s", PHONE_LIFETIME_S);
        lifetime = Math.max(PHONE_LIFETIME_MIN_S, Math.min(PHONE_LIFETIME_S, asked));
        endsAt = SystemClock.elapsedRealtime() + lifetime * 1000L;
        expiry = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent received) {
                expire("alarm");
            }
        };
        IntentFilter filter = new IntentFilter(EXPIRE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(expiry, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(expiry, filter);
        alarm = PendingIntent.getBroadcast(this, 0, new Intent(EXPIRE).setPackage(getPackageName()),
                PendingIntent.FLAG_CANCEL_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        AlarmManager alarms = getSystemService(AlarmManager.class);
        // From Android 12 an exact alarm needs a permission that the observer does not ask for.
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, endsAt, alarm);
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, endsAt, alarm);
        }
        main.postDelayed(late, lifetime * 1000L + 1000);
        say(this, "limited lifetime_s=" + lifetime);
    }

    /** The timer beside the alarm: it runs only while the phone is awake. */
    private final Runnable late = () -> expire("timer");

    /** Takes the end back: only for a tunnel that never came up. */
    private void unlimit() {
        main.removeCallbacks(late);
        if (alarm != null) {
            getSystemService(AlarmManager.class).cancel(alarm);
            alarm.cancel();
            alarm = null;
        }
        if (expiry != null) {
            unregisterReceiver(expiry);
            expiry = null;
        }
        endsAt = 0;
    }

    /** The tunnel's end, once its time has come: the descriptor closed, the service stopped, the process ended. */
    private void expire(String by) {
        if (endsAt == 0 || SystemClock.elapsedRealtime() < endsAt) return;
        say(this, "expired by=" + by + " lifetime_s=" + lifetime + " fd_open=" + open());
        close();
        say(this, "ended fd_open=" + open());
        stopSelf();
    }

    private void establish() throws IOException {
        if (tunnel == null) tunnel = Tunnel.of(getPackageName());
        Builder builder = new Builder().setSession(tunnel.session).setMtu(tunnel.mtu).setBlocking(true)
                .addAddress(tunnel.tun4, 32).addDnsServer(tunnel.dns4).addRoute(tunnel.dns4, 32).addRoute(LAB_SERVER, 32);
        if (routes.equals("all")) builder.addRoute("0.0.0.0", 0).addAddress(tunnel.tun6, 128).addRoute("::", 0);
        apps.clear();
        if (take.equals("every")) {
            apps.add("every");
        } else if (take.equals("peer")) {
            // Without the peer installed there is no app for this tunnel: it is not started.
            try {
                builder.addAllowedApplication(PROBE_PEER);
            } catch (PackageManager.NameNotFoundException e) {
                throw new IOException("the probe's peer is not installed");
            }
            apps.add(PROBE_PEER);
        } else {
            for (String app : LAB_APPS) {
                try {
                    builder.addAllowedApplication(app);
                    apps.add(app);
                } catch (PackageManager.NameNotFoundException e) {
                    // Not installed in this run.
                }
            }
            if (apps.isEmpty()) throw new IOException("none of the lab's apps is installed");
        }
        try {
            tun = builder.establish();
        } catch (RuntimeException e) {
            say(this, "establish=error error=" + e.getClass().getSimpleName() + " message=" + word(e.getMessage()));
            throw e;
        }
        say(this, "establish=" + (tun == null ? "null" : "ok") + " fd_open=" + open() + " session=" + word(tunnel.session)
                + " tun4=" + tunnel.tun4 + " dns4=" + tunnel.dns4 + " mtu=" + tunnel.mtu);
        if (tun == null) throw new IOException("not prepared");
        since = System.currentTimeMillis();
        starts++;
        ParcelFileDescriptor mine = tun;
        reader = new Thread(() -> read(mine), "gaps-observer");
        reader.start();
        Log.i(TAG, "observer up routes=" + routes + " apps=" + apps.size());
    }

    private void read(ParcelFileDescriptor pfd) {
        ConnectivityManager connectivity = getSystemService(ConnectivityManager.class);
        byte[] packet = new byte[65536];
        try (FileInputStream in = new FileInputStream(pfd.getFileDescriptor());
                FileOutputStream out = new FileOutputStream(pfd.getFileDescriptor())) {
            while (!Thread.currentThread().isInterrupted()) {
                int length = in.read(packet);
                if (length <= 0) continue;
                long first = System.currentTimeMillis();
                if (endsAt != 0 && SystemClock.elapsedRealtime() >= endsAt) main.post(() -> expire("packet"));
                ObserverPackets.Tuple t = ObserverPackets.read(packet, length);
                if (t == null) continue;
                String key = t.key();
                synchronized (flows) {
                    Flow known = flows.get(key);
                    if (known != null) known.packets++;
                }
                if (!flowKnown(key)) {
                    long start = SystemClock.elapsedRealtimeNanos();
                    String uid = owner(connectivity, t);
                    long askMicros = (SystemClock.elapsedRealtimeNanos() - start) / 1000;
                    String name = t.protocol == ObserverPackets.UDP && t.destinationPort == 53 ? ObserverPackets.queryName(packet, t.payload, length - t.payload) : null;
                    synchronized (flows) {
                        flows.put(key, new Flow(uid, first, askMicros, name == null ? "-" : name));
                    }
                }
                byte[] answer = ObserverPackets.answer(t, packet, length, zero);
                if (answer != null && ObserverPackets.address(t.destination, 53).equals(tunnel.dns4 + ":53")) out.write(answer);
            }
        } catch (IOException e) {
            Log.i(TAG, "observer read ended " + e.getClass().getSimpleName());
        }
    }

    private boolean flowKnown(String key) {
        synchronized (flows) {
            return flows.containsKey(key);
        }
    }

    /** The owner Android names for the tuple now: its UID, "-" when it names none, or "error" when it refuses. */
    private static String owner(ConnectivityManager connectivity, ObserverPackets.Tuple t) {
        try {
            int uid = connectivity.getConnectionOwnerUid(t.protocol,
                    new InetSocketAddress(InetAddress.getByAddress(t.source), t.sourcePort),
                    new InetSocketAddress(InetAddress.getByAddress(t.destination), t.destinationPort));
            return uid < 0 ? "-" : Integer.toString(uid);
        } catch (RuntimeException | IOException e) {
            return "error";
        }
    }

    @Override
    protected void dump(FileDescriptor fd, PrintWriter writer, String[] args) {
        List<String> words = args == null ? List.of() : List.of(args);
        int uncached = words.indexOf("dns-uncached");
        if (uncached >= 0 && uncached + 1 < words.size()) {
            String value = words.get(uncached + 1);
            if (value.equals("on") || value.equals("off")) {
                zero = value.equals("on");
                writer.println("dns-uncached " + value);
            }
        }
        writer.println("running " + (tun != null));
        writer.println("observer routes=" + routes + " apps=" + take + " mode=" + modeFrom + " ttl=" + (zero ? 0 : ObserverPackets.TTL)
                + " since=" + since + " list=" + String.join(",", apps));
        writer.println("tunnel state=" + (open() ? "up" : "down") + " fd_open=" + open() + " since=" + since + " starts=" + starts);
        writer.println("lockdown is_always_on=" + isAlwaysOn() + " is_lockdown_enabled=" + isLockdownEnabled());
        long end = endsAt;
        if (end != 0) writer.println("phone lifetime_s=" + lifetime + " left_s=" + (end - SystemClock.elapsedRealtime()) / 1000);
        synchronized (flows) {
            writer.println("flows kept=" + flows.size() + " max=" + KEPT + " overflow=" + overflow);
            for (Map.Entry<String, Flow> e : flows.entrySet()) {
                Flow f = e.getValue();
                writer.println("flow " + e.getKey() + " " + f.uid + " seen first=" + f.first + " ask_us=" + f.askMicros + " packets=" + f.packets
                        + " - " + f.name + " -");
            }
        }
        writer.println("vpn pkg=" + getPackageName() + " fd_open=" + open());
    }

    /** A value as one word: spaces become underscores. */
    static String word(String value) {
        return String.valueOf(value).replaceAll("\\s+", "_");
    }

    @Override
    public void onRevoke() {
        say(this, "onRevoke fd_open=" + open());
        close();
        say(this, "revoked fd_open=" + open());
        super.onRevoke();
    }

    @Override
    public void onDestroy() {
        say(this, "destroyed fd_open=" + open());
        close();
        super.onDestroy();
    }

    /**
     * Closes the tunnel's descriptor. On a phone, whoever asked for it (the end, the run, Android's onRevoke, the service's
     * own end), the process goes too, half a second later: a read that still waits on the closed descriptor would hold the
     * tunnel's file open. The end stays armed until then, so that no tunnel is ever left without one.
     */
    private void close() {
        if (endsAt != 0) main.postDelayed(() -> Process.killProcess(Process.myPid()), 500);
        if (reader != null) reader.interrupt();
        try {
            if (tun != null) tun.close();
        } catch (IOException ignored) {
            // Closing anyway.
        }
        tun = null;
    }
}
