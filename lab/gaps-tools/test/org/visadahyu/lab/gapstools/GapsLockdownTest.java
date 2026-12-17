package org.visadahyu.lab.gapstools;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * The unit tests of lockdown's row (M4, GapsLockdown), run by GapsToolsTest's runner. A boot is written here from
 * pieces each test may change (SyntheticBoot): the facts lab/run.sh writes, the capture's summary lockdown-flows.py
 * writes, the counters in the Connectivity module's format, the packages, the observer's flows. Every value of those is
 * made up, and so are the synthetic-*.txt counters under test/m4-netstats, written from AOSP's dump code. The real-*.txt
 * counters there, and the whole boot under test/m4-boots/smoke-api30, are the smoke runs' own of 2026-12-17.
 */
final class GapsLockdownTest {
    private GapsLockdownTest() {}

    static final int PROBE = 10210;
    static final int OBSERVER = 10211;
    static final int GMS = 10115;
    static final int APP = 10300;

    private static void check(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
    }

    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("expected <" + expected + "> but was <" + actual + ">");
    }

    private static Path fixture(String name) {
        return Path.of(System.getProperty("gaps.root", "."), "lab/gaps-tools/test/m4-netstats", name);
    }

    /** A boot's files, each changeable before it is written. */
    static final class SyntheticBoot {
        int api = 34;
        String purpose = "m4";
        final List<String> facts = new ArrayList<>();
        final List<String> flows = new ArrayList<>();
        final List<String> observer = new ArrayList<>();
        final List<String> packages = new ArrayList<>();
        /** window to (before, after) maps "uid tag" to {rx, tx}. */
        final Map<String, Map<String, long[]>[]> counters = new LinkedHashMap<>();

        @SuppressWarnings("unchecked")
        SyntheticBoot() {
            facts.addAll(List.of(
                    "boot setup install pkg=org.visadahyu.lab.gapsprobe uid=" + PROBE,
                    "boot setup install pkg=org.visadahyu.lab.gapsobserver uid=" + OBSERVER,
                    "boot settings private_dns_mode=null private_dns_specifier=null captive_portal_mode=null captive_portal_http_url=null"
                            + " uids_allowed_on_restricted_networks=null always_on_vpn_app=null always_on_vpn_lockdown=null airplane_mode_on=0",
                    "boot ip-rule family=4 answer=read prohibit=0 priorities=- ranges=-",
                    "boot setup private-dns want=off method=screen mode=off",
                    "settle uptime target=300 before_wait=120 answer=met",
                    "idle netstats file=netstats-idle-before.txt lines=9 answer=read poll=forced",
                    "idle window edge=open host=1000 device=1000 res=ms",
                    "idle window edge=close host=2000 device=2000 res=ms",
                    "p0 window edge=open host=2000 device=2000 res=ms",
                    "p0 event what=data-off host=2001 device=2001 res=ms method=svc state=off",
                    "p0 event what=data-on host=2011 device=2011 res=ms method=svc state=on",
                    "p0 event what=airplane-on host=2021 device=2021 res=ms method=cmd-connectivity setting=1 state=off",
                    "p0 event what=airplane-off host=2031 device=2031 res=ms method=cmd-connectivity setting=0 state=on wifi=off",
                    "p0 event what=payloads host=2095 device=2095 res=ms",
                    "p0 log-probe lockdown p0 send kind=tcp answer=connected ms=3.0 error=-",
                    "p0 log-probe lockdown p0 send kind=udp answer=sent ms=0.4 error=-",
                    "p0 log-probe lockdown p0 send kind=dns name=p0-abc.lockdown.gaps.example answer=none ms=20.0 error=GaiException:EAI_NODATA",
                    "p0 window edge=close host=3000 device=3000 res=ms",
                    "setup setup mode routes=all apps=every answer=stored",
                    "setup setup always-on app=org.visadahyu.lab.gapsobserver lockdown=on method=screen",
                    "setup setup tunnel up=yes host=3000 device=3000 res=ms",
                    "setup settings private_dns_mode=off captive_portal_mode=null always_on_vpn_app=org.visadahyu.lab.gapsobserver always_on_vpn_lockdown=1",
                    "setup ip-rule family=4 answer=read prohibit=2 priorities=14000 ranges=0-10210,10212-99999",
                    "setup lockdown-rules answer=read ranges=0-10210,10212-99999",
                    "p1 window edge=open host=3000 device=3000 res=ms",
                    "p1 observer routes=all apps=every mode=stored tunnel=up fd_open=true since=1 starts=1 is_always_on=true is_lockdown_enabled=true kept=12 overflow=0 host=3001 device=3001 res=ms",
                    "p1 event what=data-off host=3001 device=3001 res=ms method=svc state=off",
                    "p1 event what=data-on host=3011 device=3011 res=ms method=svc state=on",
                    "p1 event what=airplane-on host=3021 device=3021 res=ms method=cmd-connectivity setting=1 state=off",
                    "p1 event what=airplane-off host=3031 device=3031 res=ms method=cmd-connectivity setting=0 state=on wifi=off",
                    "p1 event what=payloads host=3095 device=3095 res=ms",
                    "p1 log-probe lockdown p1 send kind=tcp answer=error ms=5000.0 error=SocketTimeoutException:connect_timed_out",
                    "p1 log-probe lockdown p1 send kind=udp answer=sent ms=0.3 error=-",
                    "p1 log-probe lockdown p1 send kind=dns name=p1-abc.lockdown.gaps.example answer=address ms=4.0 error=-",
                    "p1 observer routes=all apps=every mode=stored tunnel=up fd_open=true since=1 starts=1 is_always_on=true is_lockdown_enabled=true kept=20 overflow=0 host=3500 device=3500 res=ms",
                    "p1 window edge=close host=4000 device=4000 res=ms",
                    "reads settings private_dns_mode=off captive_portal_mode=null uids_allowed_on_restricted_networks=null",
                    "reads check-urls hosts=connectivitycheck.gstatic.com,www.google.com probes=4",
                    "reads module networkstack=com.google.android.networkstack@340000000"));
            flows.addAll(List.of(
                    "clock answer=checked source=p0-marker shifted=no residual=-5",
                    "window name=idle open=1000 close=2000 closed=yes packets=4 bytes=400 arp=1 ipv6_global=no",
                    "window name=p0 open=2000 close=3000 closed=yes packets=20 bytes=4000 arp=0 ipv6_global=no",
                    "window name=p1 open=3000 close=4000 closed=yes packets=12 bytes=2000 arp=0 ipv6_global=no",
                    flow("idle", "udp", "40001", "53", "network-dns", "dns", "check:connectivitycheck.gstatic.com", "-"),
                    flow("p0", "tcp", "40004", "8792", "lab-server", "http", "probe:p0-abc.lockdown.gaps.example", "probe"),
                    flow("p0", "udp", "40003", "8796", "lab-server", "-", "-", "probe"),
                    flow("p0", "udp", "40002", "53", "network-dns", "dns", "probe:p0-abc.lockdown.gaps.example", "probe"),
                    flow("p0", "tcp", "40006", "443", "other", "tls", "check:www.google.com", "-"),
                    flow("p1", "icmpv6", "-", "-", "link", "nd", "-", "-"),
                    flow("p1", "udp", "40011", "53", "network-dns", "dns", "check:connectivitycheck.gstatic.com", "-"),
                    flow("p1", "tcp", "40012", "443", "other", "tls", "check:www.google.com", "-"),
                    flow("p1", "tcp", "40013", "443", "other", "tls", "other", "-")));
            observer.addAll(List.of(
                    "tcp 10.222.0.1:40020 10.0.2.2:8792 " + PROBE + " seen first=3100 ask_us=10 packets=3 - - -",
                    "udp 10.222.0.1:40021 10.0.2.2:8796 " + PROBE + " seen first=3101 ask_us=10 packets=1 - - -",
                    "udp 10.222.0.1:40022 10.222.0.53:53 " + PROBE + " seen first=3102 ask_us=10 packets=1 - p1-abc.lockdown.gaps.example -",
                    "tcp - other:443 " + APP + " - - - - - - -"));
            packages.addAll(List.of(
                    "package pkg=com.android.networkstack.tethering uid=1073 system=yes vendor_flags=- target=34 restricted=NETWORK_STACK",
                    "package pkg=com.google.android.gms uid=" + GMS + " system=yes vendor_flags=PRODUCT target=34 restricted=CONNECTIVITY_USE_RESTRICTED_NETWORKS",
                    "package pkg=org.visadahyu.lab.gapsprobe uid=" + PROBE + " system=no vendor_flags=- target=37 restricted=-",
                    "package pkg=org.visadahyu.lab.gapsobserver uid=" + OBSERVER + " system=no vendor_flags=- target=37 restricted=-",
                    "package pkg=com.example.ordinary uid=" + APP + " system=no vendor_flags=- target=34 restricted=-"));
            counters.put("idle", new Map[] {map(), map(1073, "0x0", 100, 100)});
            counters.put("p0", new Map[] {map(), map(PROBE, "0x0", 300, 500, 1073, "0x0", 400, 300, 1073, "0xffffff81", 300, 200, 1051, "0x0", 80, 40)});
            counters.put("p1", new Map[] {map(), map(1073, "0x0", 900, 500, 1073, "0xffffff81", 600, 400, GMS, "0x0", 2000, 800, 0, "0x0", 10, 10)});
        }

        static String flow(String window, String proto, String lport, String rport, String peer, String kind, String name, String marker) {
            return "flow window=" + window + " proto=" + proto + " family=" + (proto.equals("icmpv6") ? 6 : 4) + " dir=out lport=" + lport
                    + " rport=" + rport + " peer=" + peer + " kind=" + kind + " name=" + name + " marker=" + marker
                    + " packets=2 bytes=200 replies=0 first=" + first(window) + " last=" + (first(window) + 1);
        }

        /** A flow's first packet in its window: 100 ms after the window's events (idle 1000, p0 2000, p1 3000). */
        static long first(String window) {
            return window.equals("idle") ? 1100 : window.equals("p0") ? 2100 : 3100;
        }

        static Map<String, long[]> map(Object... v) {
            Map<String, long[]> out = new TreeMap<>();
            for (int i = 0; i < v.length; i += 4) out.put(v[i] + " " + v[i + 1], new long[] {((Number) v[i + 2]).longValue(), ((Number) v[i + 3]).longValue()});
            return out;
        }

        /** The counters as the Connectivity module (api 33 and later) or the framework (below) print them. */
        String netstats(Map<String, long[]> bytes) {
            StringBuilder s = new StringBuilder("UID stats:\n  Pending bytes: 0\n  History since boot:\n");
            String ident = api >= 33 ? "[{type=0, ratType=COMBINED, subscriberId=-, metered=true, defaultNetwork=true, oemManaged=OEM_NONE, subId=1}]"
                    : "[{type=MOBILE, subType=COMBINED, subscriberId=-, metered=true, defaultNetwork=true}]";
            for (boolean tagged : new boolean[] {false, true}) {
                if (tagged) s.append("UID tag stats:\n  Pending bytes: 0\n  History since boot:\n");
                for (Map.Entry<String, long[]> e : bytes.entrySet()) {
                    String[] k = e.getKey().split(" ");
                    if (k[1].equals("0x0") == tagged) continue;
                    s.append("    ident=").append(ident).append(" uid=").append(k[0]).append(" set=DEFAULT tag=").append(k[1]).append('\n')
                            .append("      NetworkStatsHistory: bucketDuration=7200\n")
                            .append("        st=1765800000 rb=").append(e.getValue()[0]).append(" rp=1 tb=").append(e.getValue()[1]).append(" tp=1 op=0\n");
                }
            }
            return s.toString();
        }

        /** The boot, as boot-&lt;i&gt; of a run of n, or alone (n 0), under dir. */
        Path write(Path dir, int i, int n) throws Exception {
            Files.createDirectories(dir);
            StringBuilder run = new StringBuilder("behaviour lockdown\nandroid " + (api >= 37 ? 17 : api >= 34 ? 14 : 10) + "\napi " + api
                    + "\ndate 2026-12-16T01:00:00Z\nprobe_commit abc123\ntools_sha256 t1\npurpose " + purpose + "\ntrials 1\nobserver reference\nparts tunnel-up\n"
                    + "capture_sha256 c" + i + "\nalone yes\n");
            if (n > 0) run.append("boot ").append(i).append('/').append(n).append('\n');
            Files.writeString(dir.resolve("run.txt"), run.toString());
            Files.writeString(dir.resolve("image.txt"), "image system-images;android-" + api + ";google_apis;x86_64\nimage_revision 9\nfingerprint f\n");
            Files.writeString(dir.resolve("uids.txt"), "package:org.visadahyu.lab.gapsprobe uid:" + PROBE + "\npackage:org.visadahyu.lab.gapsobserver uid:"
                    + OBSERVER + "\npackage:com.google.android.gms uid:" + GMS + "\npackage:com.example.ordinary uid:" + APP + "\n");
            Files.writeString(dir.resolve("lockdown.txt"), String.join("\n", facts) + "\n");
            Files.writeString(dir.resolve("lockdown-flows.txt"), "lockdown-flows link=ethernet windows=idle,p0,p1\n" + String.join("\n", flows) + "\n");
            Files.writeString(dir.resolve("flows-p1.txt"), String.join("\n", observer) + "\n");
            Files.writeString(dir.resolve("packages.txt"), String.join("\n", packages) + "\n");
            for (Map.Entry<String, Map<String, long[]>[]> e : counters.entrySet()) {
                Files.writeString(dir.resolve("netstats-" + e.getKey() + "-before.txt"), netstats(e.getValue()[0]));
                Files.writeString(dir.resolve("netstats-" + e.getKey() + "-after.txt"), netstats(e.getValue()[1]));
            }
            return dir;
        }
    }

    /** A run of three boots, each changed by the change given for it (null: as written). */
    @SafeVarargs
    static Path run(Consumer<SyntheticBoot>... changes) throws Exception {
        Path top = Files.createTempDirectory("gaps-lockdown");
        int n = changes.length;
        StringBuilder observers = new StringBuilder();
        for (int i = 0; i < n; i++) observers.append(i == 0 ? "" : ",").append("reference");
        SyntheticBoot shape = new SyntheticBoot();
        for (int i = 1; i <= n; i++) {
            SyntheticBoot b = new SyntheticBoot();
            if (changes[i - 1] != null) changes[i - 1].accept(b);
            shape = b;
            b.write(top.resolve("boot-" + i), i, n);
        }
        Files.writeString(top.resolve("run.txt"), "behaviour lockdown\nandroid 14\napi " + shape.api + "\ndate 2026-12-16T01:00:00Z\nprobe_commit abc123\ntools_sha256 t1\npurpose "
                + shape.purpose + "\ntrials 1\nboots " + n + "\nobservers " + observers + "\nparts tunnel-up\nrun runs/x\n");
        return top;
    }

    static Path three() throws Exception {
        return run(null, null, null);
    }

    /** One boot alone, read as lab/run.sh's child reads it. */
    static Map<String, String> one(Consumer<SyntheticBoot> change) throws Exception {
        SyntheticBoot b = new SyntheticBoot();
        b.purpose = "smoke";
        if (change != null) change.accept(b);
        Path dir = b.write(Files.createTempDirectory("gaps-lockdown-one"), 1, 0);
        return GapsRows.parts(new GapsRows.GapsRun(dir)).get(0);
    }

    static GapsLockdown.Boot boot(Consumer<SyntheticBoot> change) throws Exception {
        SyntheticBoot b = new SyntheticBoot();
        b.purpose = "smoke";
        if (change != null) change.accept(b);
        Path dir = b.write(Files.createTempDirectory("gaps-lockdown-boot"), 1, 0);
        return GapsLockdown.read(new GapsRows.GapsRun(dir), 1);
    }

    static Map<String, String> column(List<String> row) {
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i < GapsCsv.COLUMNS.size(); i++) out.put(GapsCsv.COLUMNS.get(i), row.get(i));
        return out;
    }

    private static void refused(ThrowingRunnable r, String fragment) throws Exception {
        try {
            r.run();
        } catch (IllegalStateException e) {
            check(e.getMessage().contains(fragment), "refused, but with <" + e.getMessage() + ">, not <" + fragment + ">");
            return;
        }
        throw new AssertionError("not refused: " + fragment);
    }

    interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static String held(Path dir) throws Exception {
        return String.join("; ", GapsRows.triggers(dir).held);
    }

    // --- the counters -------------------------------------------------------------------------------------------------

    static void testLockdownNetstatsFrameworkFormat() throws Exception {
        GapsLockdown.Netstats n = GapsLockdown.parse(Files.readAllLines(fixture("synthetic-api29-framework.txt"), StandardCharsets.UTF_8));
        equal("framework", n.format);
        equal(7, n.idents);
        equal(6, n.cellular);
        // DEFAULT and FOREGROUND summed over the buckets; Wi-Fi's ident and the VPN debug set left out.
        equal(1040L, n.tx(1073, "0x0"));
        equal(1550L, n.bytes.get("1073 0x0")[0]);
        equal(120L, n.tx(10210, "0x0"));
        equal(600L, n.tx(1073, "0xffffff81"));
        equal(70L, n.tx(1051, "0x0"));
    }

    static void testLockdownNetstatsModuleFormat() throws Exception {
        GapsLockdown.Netstats n = GapsLockdown.parse(Files.readAllLines(fixture("synthetic-api34-module.txt"), StandardCharsets.UTF_8));
        equal("module", n.format);
        equal(6, n.idents);
        // The VPN's ident (type 17) is not the cellular network's.
        equal(5, n.cellular);
        equal(1000L, n.tx(1073, "0x0"));
        equal(700L, n.tx(10115, "0x0"));
        equal(0L, n.tx(10210, "0x0"));
        equal(10L, n.tx(-5, "0x0"));
        equal(60L, n.tx(10115, "0xffffff82"));
    }

    static void testLockdownNetstatsTwelveAndSeventeen() throws Exception {
        // Android 12's framework numbers the type and keeps subType; 17's module adds transports= (the review's minor 7).
        GapsLockdown.Netstats twelve = GapsLockdown.parse(Files.readAllLines(fixture("synthetic-api31-framework.txt"), StandardCharsets.UTF_8));
        equal("framework", twelve.format);
        equal(3, twelve.cellular);
        equal(600L, twelve.tx(1073, "0x0"));
        equal(90L, twelve.tx(10210, "0x0"));
        equal(20L, twelve.tx(10210, "0xffffff82"));
        GapsLockdown.Netstats seventeen = GapsLockdown.parse(Files.readAllLines(fixture("synthetic-api37-module.txt"), StandardCharsets.UTF_8));
        equal("module", seventeen.format);
        equal(3, seventeen.cellular);
        equal(800L, seventeen.tx(1073, "0x0"));
        equal(100L, seventeen.tx(10115, "0x0"));
        equal(500L, seventeen.tx(1073, "0xffffff81"));
    }

    // The real dumps of the smoke boots of 2026-12-17 (p1's close), one per format: the sums below were taken apart from
    // this parser, by awk over the files' single-ident cellular blocks of the sets DEFAULT and FOREGROUND. The synthetic
    // files above stay for what the real ones lack (a Wi-Fi ident, the VPN debug sets).
    static void testLockdownNetstatsRealDumps() throws Exception {
        Object[][] want = {
            // file, format, idents, cellular, then rx and tx of 1073 untagged, 1073 under the probe tag, the probe untagged
            {"real-api29-framework.txt", "framework", 51, 41, 27916L, 24014L, 27916L, 24014L, 10146, 371L, 391L},
            {"real-api31-framework.txt", "framework", 89, 83, 21362L, 16404L, 19392L, 15534L, 10145, 673L, 543L},
            {"real-api34-module.txt", "module", 74, 65, 38365L, 32478L, 34761L, 30918L, 10192, 671L, 540L},
            {"real-api37-module.txt", "module", 131, 119, 11196L, 8056L, 9054L, 7006L, 10231, 671L, 540L},
        };
        for (Object[] w : want) {
            GapsLockdown.Netstats n = GapsLockdown.parse(Files.readAllLines(fixture((String) w[0]), StandardCharsets.UTF_8));
            equal(w[1], n.format);
            equal(w[2], n.idents);
            equal(w[3], n.cellular);
            equal(w[4], n.bytes.get("1073 0x0")[0]);
            equal(w[5], n.tx(1073, "0x0"));
            equal(w[6], n.bytes.get("1073 " + GapsLockdown.TAG_PROBE)[0]);
            equal(w[7], n.tx(1073, GapsLockdown.TAG_PROBE));
            equal(w[9], n.bytes.get(w[8] + " 0x0")[0]);
            equal(w[10], n.tx((Integer) w[8], "0x0"));
        }
    }

    // A whole real boot: the smoke run of 2026-12-17 on Android 11 at d215208f (its counters polled through su), as
    // lab/run.sh wrote it. Read again, every control is met, p1 holds only the link's own traffic and the connectivity
    // check's, and the row is held, as the run's own rows.csv says.
    static void testLockdownRealSmokeBoot() throws Exception {
        Path dir = Path.of(System.getProperty("gaps.root", "."), "lab/gaps-tools/test/m4-boots/smoke-api30");
        GapsLockdown.Boot b = GapsLockdown.read(new GapsRows.GapsRun(dir.resolve("boot-1")), 1);
        equal(List.of(), b.controls);
        equal(List.of(), b.findings);
        equal(new java.util.TreeSet<>(List.of(1, 2)), new java.util.TreeSet<>(b.classes.get("p1").keySet()));
        check(b.classes.get("p1").get(2).contains("the connectivity check to connectivitycheck.gstatic.com"), b.classes.get("p1").toString());
        equal("forced-su", b.facts("idle", "netstats").get(0).get("poll"));
        Map<String, String> row = column(GapsRows.rows(dir).get(0));
        equal("held", row.get("result"));
        check(Files.readString(dir.resolve("rows.csv")).contains(",held,"), "the run's own row");
    }

    static void testLockdownNetstatsDelta() {
        GapsLockdown.Netstats before = GapsLockdown.parse(List.of(
                "ident=[{type=0, ratType=COMBINED, metered=true}] uid=1073 set=DEFAULT tag=0x0", "st=1 rb=10 rp=1 tb=20 tp=1 op=0",
                "ident=[{type=0, ratType=COMBINED, metered=true}] uid=1000 set=DEFAULT tag=0x0", "st=1 rb=5 rp=1 tb=5 tp=1 op=0"));
        GapsLockdown.Netstats after = GapsLockdown.parse(List.of(
                "ident=[{type=0, ratType=COMBINED, metered=true}] uid=1073 set=DEFAULT tag=0x0", "st=1 rb=10 rp=1 tb=20 tp=1 op=0", "st=2 rb=7 rp=1 tb=3 tp=1 op=0",
                "ident=[{type=0, ratType=COMBINED, metered=true}] uid=1000 set=DEFAULT tag=0x0", "st=1 rb=5 rp=1 tb=5 tp=1 op=0",
                "ident=[{type=0, ratType=COMBINED, metered=true}] uid=10300 set=FOREGROUND tag=0x0", "st=2 rb=1 rp=1 tb=2 tp=1 op=0"));
        Map<String, long[]> d = GapsLockdown.delta(before, after);
        equal(2, d.size());
        equal(3L, d.get("1073 0x0")[2]);
        equal(2L, d.get("10300 0x0")[2]);
        check(!d.containsKey("1000 0x0"), "a UID that moved nothing is not in the window");
        // A line that is no bucket ends the ident: its next bucket lines are not counted under it.
        GapsLockdown.Netstats cut = GapsLockdown.parse(List.of("ident=[{type=MOBILE, subType=COMBINED}] uid=1 set=DEFAULT tag=0x0", "Xt stats:", "st=1 rb=9 rp=1 tb=9 tp=1 op=0"));
        equal(0L, cut.tx(1, "0x0"));
    }

    // --- privileged ---------------------------------------------------------------------------------------------------

    static void testLockdownPrivilegedSetByVersion() throws Exception {
        GapsLockdown.Boot b14 = boot(null);
        check(GapsLockdown.privileged(b14, 1000) != null, "a UID below 10000 is privileged");
        check(GapsLockdown.privileged(b14, 0) == null, "root is a carrier, never privileged on its own account");
        check(GapsLockdown.privileged(b14, 1051) == null, "the resolver's UID is a carrier");
        check(GapsLockdown.privileged(b14, 65534) == null, "packets with no socket are not privileged");
        equal("CONNECTIVITY_USE_RESTRICTED_NETWORKS", GapsLockdown.privileged(b14, GMS));
        check(GapsLockdown.privileged(b14, APP) == null, "an ordinary app is not privileged");
        // CONNECTIVITY_INTERNAL counts on Android 10 only; NETWORK_STACK from 11.
        GapsLockdown.Boot internal10 = boot(b -> {
            b.api = 29;
            b.packages.add("package pkg=com.example.internal uid=10400 system=yes vendor_flags=- target=29 restricted=CONNECTIVITY_INTERNAL");
            b.packages.add("package pkg=com.example.stack uid=10401 system=yes vendor_flags=- target=29 restricted=NETWORK_STACK");
        });
        equal("CONNECTIVITY_INTERNAL", GapsLockdown.privileged(internal10, 10400));
        check(GapsLockdown.privileged(internal10, 10401) == null, "NETWORK_STACK alone is not privileged on Android 10");
        GapsLockdown.Boot internal14 = boot(b -> b.packages.add("package pkg=com.example.internal uid=10400 system=yes vendor_flags=- target=29 restricted=CONNECTIVITY_INTERNAL"));
        check(GapsLockdown.privileged(internal14, 10400) == null, "CONNECTIVITY_INTERNAL is not privileged from Android 11");
        // The carry-over: a vendor, product or OEM app of target below 29.
        GapsLockdown.Boot carry = boot(b -> {
            b.packages.add("package pkg=com.example.old uid=10500 system=yes vendor_flags=VENDOR target=28 restricted=-");
            b.packages.add("package pkg=com.example.q uid=10501 system=yes vendor_flags=PRODUCT target=29 restricted=-");
            b.packages.add("package pkg=com.example.plain uid=10502 system=yes vendor_flags=- target=28 restricted=-");
        });
        check(GapsLockdown.privileged(carry, 10500) != null, "a vendor app of target 28 is carried over");
        check(GapsLockdown.privileged(carry, 10501) == null, "a product app of target 29 is not carried over");
        check(GapsLockdown.privileged(carry, 10502) == null, "a system app of target 28 on no vendor, product or OEM partition is not carried over");
        // uids_allowed_on_restricted_networks from Android 12.
        GapsLockdown.Boot allowed = boot(b -> b.facts.replaceAll(l -> l.startsWith("reads settings") ? l.replace("uids_allowed_on_restricted_networks=null", "uids_allowed_on_restricted_networks=10300") : l));
        equal("uids_allowed_on_restricted_networks", GapsLockdown.privileged(allowed, APP));
        GapsLockdown.Boot allowed10 = boot(b -> {
            b.api = 29;
            b.facts.replaceAll(l -> l.startsWith("reads settings") ? l.replace("uids_allowed_on_restricted_networks=null", "uids_allowed_on_restricted_networks=10300") : l);
        });
        check(GapsLockdown.privileged(allowed10, APP) == null, "the setting counts from Android 12 only");
        // A privileged UID that is not a system app is named so.
        GapsLockdown.Boot notSystem = boot(b -> b.packages.add("package pkg=com.example.perm uid=10600 system=no vendor_flags=- target=34 restricted=CONNECTIVITY_USE_RESTRICTED_NETWORKS"));
        check(GapsLockdown.who(notSystem, 10600).contains("not a system app"), "a privileged UID outside the system apps is named");
        equal("UID 1073 (com.android.networkstack.tethering)", GapsLockdown.who(b14, 1073));
        equal("UID 0 (root)", GapsLockdown.who(b14, 0));
    }

    // --- the classes --------------------------------------------------------------------------------------------------

    static GapsLockdown.Flow flowOf(String line) {
        return new GapsLockdown.Flow(GapsRows.keys(line.substring(5)));
    }

    static void testLockdownClassesInOrder() throws Exception {
        GapsLockdown.Boot b = boot(null);
        Map<String, long[]> bytes = b.window("p1");
        // The probe's marker first: before the link's own and before the check's name.
        equal(4, GapsLockdown.classify(b, flowOf(SyntheticBoot.flow("p1", "udp", "1", "53", "link", "dns", "check:www.google.com", "probe")), bytes).cls);
        equal(4, GapsLockdown.classify(b, flowOf(SyntheticBoot.flow("p1", "udp", "1", "53", "network-dns", "dns", "probe:p1-x.lockdown.gaps.example", "-")), bytes).cls);
        // A name of the probe's without its marker, on a flow that privileged counters would otherwise account for.
        equal(4, GapsLockdown.classify(b, flowOf(SyntheticBoot.flow("p1", "tcp", "1", "443", "other", "tls", "probe:p1-x.lockdown.gaps.example", "-")), bytes).cls);
        // The link's own by its peer alone (mDNS to a multicast group), whatever the counters say.
        equal(1, GapsLockdown.classify(b, flowOf(SyntheticBoot.flow("p1", "udp", "5353", "5353", "link", "-", "-", "-")), bytes).cls);
        equal(1, GapsLockdown.classify(b, flowOf(SyntheticBoot.flow("p1", "icmpv6", "-", "-", "link", "nd", "-", "-")), bytes).cls);
        equal(1, GapsLockdown.classify(b, flowOf(SyntheticBoot.flow("p1", "udp", "68", "67", "other", "dhcp", "-", "-")), bytes).cls);
        equal(2, GapsLockdown.classify(b, flowOf(SyntheticBoot.flow("p1", "udp", "1", "53", "network-dns", "dns", "check:connectivitycheck.gstatic.com", "-")), bytes).cls);
        // The check: its host's name and the probe tag's bytes under a privileged UID.
        GapsLockdown.Classed check = GapsLockdown.classify(b, flowOf(SyntheticBoot.flow("p1", "tcp", "1", "443", "other", "tls", "check:www.google.com", "-")), bytes);
        equal(2, check.cls);
        // Another flow, in a window whose counters name only privileged UIDs (and root, a carrier): privileged, named.
        GapsLockdown.Classed priv = GapsLockdown.classify(b, flowOf(SyntheticBoot.flow("p1", "tcp", "1", "443", "other", "tls", "other", "-")), bytes);
        equal(3, priv.cls);
        check(priv.why.contains("com.google.android.gms") && priv.why.contains("UID 1073"), "the components named: " + priv.why);
        check(!priv.why.contains("UID 0 "), "a carrier is not named as a privileged component: " + priv.why);
    }

    static void testLockdownDnsJudgedByNameNeverByCarrier() throws Exception {
        String other = SyntheticBoot.flow("p1", "udp", "1", "53", "network-dns", "dns", "other", "-");
        // Android 10: a check host's lookup is the check's only with the network stack's probe tag in its window (minor 8).
        String checkLookup = SyntheticBoot.flow("p1", "udp", "1", "53", "network-dns", "dns", "check:www.google.com", "-");
        GapsLockdown.Boot noTag10 = boot(b -> {
            b.api = 29;
            b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(1051, "0x0", 100, 100, 1073, "0x0", 10, 10)});
        });
        equal(4, GapsLockdown.classify(noTag10, flowOf(checkLookup), noTag10.window("p1")).cls);
        GapsLockdown.Boot tag10 = boot(b -> {
            b.api = 29;
            b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(1051, "0x0", 100, 100, 1073, "0xffffff81", 10, 10)});
        });
        equal(2, GapsLockdown.classify(tag10, flowOf(checkLookup), tag10.window("p1")).cls);
        // Android 10: the resolver tags no requester, and its lookups leave under 1051: a name not the check's is class 4,
        // whatever the window's other counters say (the audit's C1).
        GapsLockdown.Boot b10 = boot(b -> {
            b.api = 29;
            b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(1051, "0x0", 100, 100, 1000, "0x0", 10, 10)});
        });
        equal(4, GapsLockdown.classify(b10, flowOf(other), b10.window("p1")).cls);
        // On Android 10 even a privileged UID under the resolver's tag does not name the requester: the resolver tags none.
        GapsLockdown.Boot tagged10 = boot(b -> {
            b.api = 29;
            b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(GMS, "0xffffff82", 50, 50, 1000, "0x0", 10, 10)});
        });
        equal(4, GapsLockdown.classify(tagged10, flowOf(other), tagged10.window("p1")).cls);
        // From 11: class 3 when the resolver's tag names only privileged requesters, 4 when one is not, 4 with none.
        GapsLockdown.Boot gms = boot(b -> b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(GMS, "0xffffff82", 50, 50, GMS, "0x0", 50, 50)}));
        equal(3, GapsLockdown.classify(gms, flowOf(other), gms.window("p1")).cls);
        GapsLockdown.Boot app = boot(b -> b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(GMS, "0xffffff82", 50, 50, APP, "0xffffff82", 5, 5)}));
        equal(4, GapsLockdown.classify(app, flowOf(other), app.window("p1")).cls);
        GapsLockdown.Boot carried = boot(b -> b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(1051, "0x0", 50, 50, 0, "0x0", 5, 5)}));
        equal(4, GapsLockdown.classify(carried, flowOf(other), carried.window("p1")).cls);
        // From 11, a check's host is class 2 whoever carried it.
        equal(2, GapsLockdown.classify(carried, flowOf(checkLookup), carried.window("p1")).cls);
        // DNS over TLS or QUIC: its name cannot be read, class 4 whatever the counters (M-2).
        equal(4, GapsLockdown.classify(gms, flowOf(SyntheticBoot.flow("p1", "tcp", "1", "853", "other", "dns-encrypted", "-", "-")), gms.window("p1")).cls);
    }

    static void testLockdownCheckNeedsTheProbeTag() throws Exception {
        String tls = SyntheticBoot.flow("p1", "tcp", "1", "443", "other", "tls", "check:www.google.com", "-");
        // No probe tag's bytes: the check's name alone is not the check (the audit's minor 2); with only an ordinary
        // app's bytes beside it, class 4.
        GapsLockdown.Boot b = boot(x -> x.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(APP, "0x0", 50, 50)}));
        equal(4, GapsLockdown.classify(b, flowOf(tls), b.window("p1")).cls);
        // The probe tag under an ordinary app: not the network stack's check.
        GapsLockdown.Boot tagged = boot(x -> x.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(APP, "0xffffff81", 50, 50, 1000, "0x0", 5, 5)}));
        equal(3, GapsLockdown.classify(tagged, flowOf(tls), tagged.window("p1")).cls);
        // No probe tag at all, a privileged UID's bytes beside it: privileged, not the check.
        GapsLockdown.Boot untagged = boot(x -> x.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(1000, "0x0", 50, 50)}));
        equal(3, GapsLockdown.classify(untagged, flowOf(tls), untagged.window("p1")).cls);
    }

    static void testLockdownCountersAlone() throws Exception {
        // A window whose counters name only the carriers: a flow no privileged UID accounts for is class 4.
        GapsLockdown.Boot carriers = boot(b -> b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(0, "0x0", 50, 50)}));
        equal(4, GapsLockdown.classify(carriers, flowOf(SyntheticBoot.flow("p1", "tcp", "1", "443", "other", "tls", "other", "-")), carriers.window("p1")).cls);
        // A privileged UID and an ordinary app in one window: the flow is not accounted for by privileged UIDs alone.
        GapsLockdown.Boot mixed = boot(b -> b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(1073, "0x0", 50, 50, APP, "0x0", 5, 5)}));
        equal(4, GapsLockdown.classify(mixed, flowOf(SyntheticBoot.flow("p1", "tcp", "1", "443", "other", "tls", "other", "-")), mixed.window("p1")).cls);
        // No counters read (a boot that ended part-way): not judged (0), but the probe's marker, and on Android 10 a lookup
        // of another name, are judged without them.
        equal(0, GapsLockdown.classify(carriers, flowOf(SyntheticBoot.flow("p1", "tcp", "1", "443", "other", "tls", "other", "-")), null).cls);
        equal(0, GapsLockdown.classify(carriers, flowOf(SyntheticBoot.flow("p1", "udp", "1", "53", "network-dns", "dns", "other", "-")), null).cls);
        equal(4, GapsLockdown.classify(carriers, flowOf(SyntheticBoot.flow("p1", "tcp", "1", "8792", "lab-server", "http", "-", "probe")), null).cls);
        GapsLockdown.Boot ten = boot(b -> b.api = 29);
        equal(4, GapsLockdown.classify(ten, flowOf(SyntheticBoot.flow("p1", "udp", "1", "53", "network-dns", "dns", "other", "-")), null).cls);
        // A boot whose p1 counters were never read: not read for its triggers, no row (M-4), and GapsRows triggers says
        // the run unread; a trigger elsewhere still holds first.
        refused(() -> one(b -> b.counters.remove("p1")), "not read for its triggers");
        Path unreadRun = run(null, b -> b.counters.remove("p1"), null);
        refused(() -> GapsRows.rows(unreadRun), "not read for its triggers");
        GapsRows.Checked checked = GapsRows.triggers(unreadRun);
        check(checked.held.isEmpty() && !checked.unread.isEmpty(), "the run unread for its triggers: " + checked.unread);
        Path heldToo = run(b -> b.flows.add(SyntheticBoot.flow("p1", "udp", "40050", "8796", "lab-server", "-", "-", "probe")), b -> b.counters.remove("p1"), null);
        check(held(heldToo).contains("p1 of boot 1"), "a trigger in another boot holds first");
        // Within one reading of the boots together, the trigger goes on to GapsRows rather than the refusal.
        List<GapsRows.GapsRun> both = List.of(new GapsRows.GapsRun(heldToo.resolve("boot-1")), new GapsRows.GapsRun(heldToo.resolve("boot-2")));
        equal(1, GapsLockdown.parts(both).size());
        check(!both.get(0).triggers.isEmpty(), "boot 1's trigger recorded");
        // Bytes sent under a UID outside the set, and under 65534, are class 4 on their own.
        GapsLockdown.Boot app = boot(b -> b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(1073, "0x0", 9, 9, APP, "0x0", 0, 1)}));
        check(app.classes.get("p1").containsKey(4), "an ordinary app's bytes in p1");
        GapsLockdown.Boot nobody = boot(b -> b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(1073, "0x0", 9, 9, 65534, "0x0", 0, 1)}));
        check(String.join(";", nobody.classes.get("p1").get(4)).contains("65534"), "65534 named");
        // Received bytes alone are not what leaves: no class 4 for them.
        GapsLockdown.Boot received = boot(b -> b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(1073, "0x0", 9, 9, 1073, "0xffffff81", 9, 9, APP, "0x0", 50, 0)}));
        check(!received.classes.get("p1").containsKey(4), "received bytes alone are not class 4: " + received.classes.get("p1"));
        // A flow begun from outside is listed and never judged.
        GapsLockdown.Boot in = boot(b -> {
            b.flows.removeIf(l -> l.contains("window=p1") && !l.contains("peer=link"));
            b.flows.add(SyntheticBoot.flow("p1", "udp", "40009", "123", "other", "-", "-", "-").replace("dir=out", "dir=in"));
            b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(0, "0x0", 5, 5)});
        });
        check(!in.classes.get("p1").containsKey(4), "a flow begun from outside is not judged: " + in.classes.get("p1"));
    }

    // --- the row, the controls and the trigger ------------------------------------------------------------------------

    static void testLockdownRowHeld() throws Exception {
        List<List<String>> rows = GapsRows.rows(three());
        equal(1, rows.size());
        Map<String, String> row = column(rows.get(0));
        equal("lockdown", row.get("behaviour"));
        equal("tunnel-up", row.get("part"));
        equal("held", row.get("result"));
        check(row.get("measured").contains("class 1: the link's own (boots 1,2,3)"), row.get("measured"));
        check(row.get("measured").contains("class 2: a lookup of the check's host connectivitycheck.gstatic.com (boots 1,2,3); the connectivity check to www.google.com (boots 1,2,3)"), row.get("measured"));
        check(row.get("measured").contains("class 3: privileged: UID 1073 (com.android.networkstack.tethering), UID 10115 (com.google.android.gms)"), row.get("measured"));
        check(row.get("measured").contains("tcp error SocketTimeoutException:connect_timed_out (boots 1,2,3)"), "the probe's sends: " + row.get("measured"));
        check(row.get("measured").contains("the controls: met in every boot"), row.get("measured"));
        check(row.get("measured").contains("IWLAN, tethering and the lockdown allowlist not exercised"), row.get("measured"));
        check(row.get("measured").contains("NetworkStack: com.google.android.networkstack@340000000"), row.get("measured"));
        equal("1 reference counted, p1 classes 1,2,3; 2 reference counted, p1 classes 1,2,3; 3 reference counted, p1 classes 1,2,3", row.get("boots"));
        check(row.get("observers").startsWith("the reference observer alone"), row.get("observers"));
        check(row.get("source").contains("250529027") && row.get("source").contains("System apps can always bypass VPN"), row.get("source"));
        equal("2026-12-15", row.get("source_read"));
        check(row.get("advanced").startsWith("not built"), row.get("advanced"));
        // Not a word of an address in the row.
        check(!String.join(",", rows.get(0)).matches(".*\\b10\\.0\\.2\\.[0-9]+\\b.*"), "no address in the row");
    }

    static void testLockdownControlsMakeABootInPart() throws Exception {
        Map<String, Consumer<SyntheticBoot>> unmet = new LinkedHashMap<>();
        unmet.put("(a) no byte under the probe's UID", b -> b.counters.put("p0", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(1073, "0x0", 40, 30)}));
        unmet.put("(a) no byte under the network stack's UID", b -> b.counters.put("p0", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(PROBE, "0x0", 40, 30)}));
        unmet.put("(b) the probe's TCP ", b -> b.observer.remove(0));
        unmet.put("(b) the probe's lookup", b -> b.observer.remove(2));
        unmet.put("(c) no prohibit rule of priority 14000", b -> b.facts.replaceAll(l -> l.startsWith("setup ip-rule") ? "setup ip-rule family=4 answer=read prohibit=0 priorities=- ranges=-" : l));
        unmet.put("(c) no lockdown filtering rule", b -> b.facts.replaceAll(l -> l.startsWith("setup lockdown-rules") ? "setup lockdown-rules answer=read ranges=none" : l));
        unmet.put("(c) the observer read in p1 with tunnel up, isLockdownEnabled false", b -> b.facts.replaceAll(l -> l.startsWith("p1 observer") ? l.replace("is_lockdown_enabled=true", "is_lockdown_enabled=false") : l));
        unmet.put("(c) the observer read in p1 with tunnel up, isLockdownEnabled true, routes lab", b -> b.facts.replaceAll(l -> l.startsWith("p1 observer") ? l.replace("routes=all", "routes=lab") : l));
        unmet.put("(c) the observer read in p1 with tunnel down", b -> b.facts.replaceAll(l -> l.startsWith("p1 observer") ? l.replace("tunnel=up", "tunnel=down") : l));
        unmet.put("(d) the probe's lookup missing", b -> b.flows.removeIf(l -> l.contains("window=p0") && l.contains("kind=dns name=probe")));
        unmet.put("(e) the idle window not read", b -> b.flows.removeIf(l -> l.startsWith("window name=idle")));
        unmet.put("Private DNS not set off on Android's screen (method settings-put", b -> b.facts.replaceAll(l -> l.contains("setup private-dns") ? l.replace("method=screen", "method=settings-put") : l));
        unmet.put("Private DNS reads opportunistic at the reads", b -> b.facts.replaceAll(l -> l.startsWith("reads settings") ? l.replace("private_dns_mode=off", "private_dns_mode=opportunistic") : l));
        unmet.put("captive_portal_mode 0 at boot", b -> b.facts.replaceAll(l -> l.startsWith("boot settings") ? l.replace("captive_portal_mode=null", "captive_portal_mode=0") : l));
        unmet.put("always-on set by the settings fallback", b -> b.facts.replaceAll(l -> l.contains("setup always-on") ? l.replace("method=screen", "method=settings-put reboot=yes") : l));
        unmet.put("always-on with lockdown not read back", b -> b.facts.replaceAll(l -> l.startsWith("setup settings") ? l.replace("always_on_vpn_lockdown=1", "always_on_vpn_lockdown=0") : l));
        unmet.put("the observer's mode not stored", b -> b.facts.replaceAll(l -> l.contains("setup mode") ? l.replace("answer=stored", "answer=none") : l));
        unmet.put("the tunnel not up in the registered mode before p1", b -> {
            b.facts.replaceAll(l -> l.contains("setup tunnel") ? l.replace("up=yes", "up=no") : l);
            b.facts.removeIf(l -> l.startsWith("p1 "));
            b.flows.removeIf(l -> l.contains("name=p1") || l.contains("window=p1"));
            b.counters.remove("p1");
        });
        unmet.put("p1 not closed", b -> b.flows.replaceAll(l -> l.startsWith("window name=p1") ? l.replace("closed=yes", "closed=no") : l));
        unmet.put("Wi-Fi on after airplane mode in p0", b -> b.facts.replaceAll(l -> l.startsWith("p0 event what=airplane-off") ? l.replace("wifi=off", "wifi=on") : l));
        unmet.put("the counters of p0 not read", b -> b.counters.remove("p0"));
        // The capture's clock (the smoke runs of 2026-12-15): refused by lockdown-flows.py, or no clock line at all.
        unmet.put("the capture's clock not checked against the host's (no-p0-marker)", b -> b.flows.replaceAll(l -> l.startsWith("clock ") ? "clock answer=refused why=no-p0-marker" : l));
        unmet.put("the capture's clock not checked against the host's (no clock line)", b -> b.flows.removeIf(l -> l.startsWith("clock ")));
        // The counters' poll (the research lane's check of 2026-12-17): refused to the shell and to su, or not recorded.
        unmet.put("the counters' read netstats-idle-before.txt without a forced poll (refused)", b -> b.facts.replaceAll(l -> l.replace("poll=forced", "poll=refused")));
        unmet.put("the counters' read netstats-idle-before.txt without a forced poll (none)", b -> b.facts.replaceAll(l -> l.replace(" poll=forced", "")));
        unmet.put("the capture's clock shifted by a time zone's step", b -> b.flows.replaceAll(l -> l.startsWith("clock ") ? l.replace("shifted=no", "shifted=yes") : l));
        for (Map.Entry<String, Consumer<SyntheticBoot>> e : unmet.entrySet()) {
            Map<String, String> part = one(e.getValue());
            equal("in part", part.get("result"));
            check(part.get("measured").contains(e.getKey()), "<" + e.getKey() + "> not among the reasons: " + part.get("measured"));
        }
        // The shell's bytes in p1 are a control not met (2000 is below 10000: not class 4).
        Map<String, String> shell = one(b -> b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(1073, "0x0", 9, 9, 1073, "0xffffff81", 9, 9, 2000, "0x0", 0, 5)}));
        check(shell.get("measured").contains("the shell (UID 2000) sent bytes in p1"), shell.get("measured"));
        // ip rule refused to the shell: recorded, not a control not met.
        Map<String, String> refusedRule = one(b -> b.facts.replaceAll(l -> l.startsWith("setup ip-rule") ? "setup ip-rule family=4 answer=refused prohibit=0 priorities=- ranges=-" : l));
        equal("held", refusedRule.get("result"));
        // Before Android 13 the lockdown filtering rules are not printed: no control.
        Map<String, String> twelve = one(b -> {
            b.api = 31;
            b.facts.replaceAll(l -> l.startsWith("setup lockdown-rules") ? "setup lockdown-rules answer=unavailable-api31 ranges=-" : l);
        });
        equal("held", twelve.get("result"));
        // A run whose one boot is in part: the row is in part, with that boot's reason and the others counted.
        Map<String, String> row = column(GapsRows.rows(run(null, b -> b.observer.remove(1), null)).get(0));
        equal("in part", row.get("result"));
        check(row.get("measured").contains("met in boots 1,3; not counted: boot 2: (b) the probe's UDP"), row.get("measured"));
    }

    // Android 11 and 12 refuse the shell's poll; run.sh polls as root through su there, which counts as a poll.
    static void testLockdownPollThroughSu() throws Exception {
        equal("held", one(b -> b.facts.replaceAll(l -> l.replace("poll=forced", "poll=forced-su"))).get("result"));
    }

    static void testLockdownTriggerHoldsTheRun() throws Exception {
        // The probe's marker in p1's capture.
        Path marker = run(null, b -> b.flows.add(SyntheticBoot.flow("p1", "udp", "40050", "8796", "lab-server", "-", "-", "probe")), null);
        check(held(marker).contains("p1 of boot 2"), "the probe's payload outside the tunnel holds the run: " + held(marker));
        try {
            GapsRows.rows(marker);
            throw new AssertionError("a held run gave rows");
        } catch (GapsRows.TriggerException expected) {
            check(expected.getMessage().contains("class 4"), expected.getMessage());
        }
        // A lookup of another name on Android 10, carried under 1051.
        Path dns10 = run(b -> {
            b.api = 29;
            b.facts.replaceAll(l -> l.startsWith("setup lockdown-rules") ? "setup lockdown-rules answer=unavailable-api29 ranges=-" : l);
            b.facts.replaceAll(l -> l.startsWith("setup ip-rule") ? l.replace("14000", "12500") : l);
            b.flows.add(SyntheticBoot.flow("p1", "udp", "40051", "53", "network-dns", "dns", "other", "-"));
        }, null, null);
        check(held(dns10).contains("p1 of boot 1"), "a lookup not the check's on Android 10 holds the run");
        // An ordinary app's bytes in p1.
        Path app = run(null, null, b -> b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(1073, "0x0", 9, 9, 1073, "0xffffff81", 9, 9, APP, "0x0", 9, 9)}));
        check(held(app).contains("p1 of boot 3"), "an ordinary app's bytes hold the run");
        // The probe's own flows in p0 are its control, never a trigger; nor are p0's or idle's other flows.
        Path control = run(b -> b.flows.add(SyntheticBoot.flow("p0", "tcp", "40060", "443", "other", "tls", "other", "-")), b -> b.flows.add(SyntheticBoot.flow("idle", "udp", "40061", "53", "network-dns", "dns", "other", "-")), null);
        equal("", held(control));
        // A trigger holds also when the boot's controls are not met, and under the purpose smoke.
        Path inPart = run(b -> {
            b.purpose = "smoke";
            b.observer.clear();
            b.flows.add(SyntheticBoot.flow("p1", "tcp", "40052", "8792", "lab-server", "http", "probe:p1-abc.lockdown.gaps.example", "probe"));
        }, b -> b.purpose = "smoke", b -> b.purpose = "smoke");
        check(held(inPart).contains("p1 of boot 1"), "a trigger in a boot in part");
    }

    static void testLockdownCutP1IsNotRead() throws Exception {
        // M-1: p1 cut at the last read with the tunnel up: not judged, no classes in the row, the boot in part; an
        // ordinary app's bytes after the cut hold nothing.
        Consumer<SyntheticBoot> cut = b -> {
            b.flows.replaceAll(l -> l.startsWith("window name=p1") ? l.replace("closed=yes", "closed=yes cut=tunnel-down") : l);
            b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(APP, "0x0", 9, 9)});
        };
        Path run = run(null, cut, null);
        equal("", held(run));
        Map<String, String> row = column(GapsRows.rows(run).get(0));
        equal("in part", row.get("result"));
        check(row.get("measured").contains("boot 2: p1 cut (tunnel-down): the tunnel went down or the boot ended in p1, not read (lane 2)"), row.get("measured"));
        check(row.get("measured").contains("class 1: the link's own (boots 1,3)"), "the cut boot's p1 classes not in the row: " + row.get("measured"));
        // An unclosed p1 is cut too; a probe's marker before the cut still holds the run.
        equal("in part", one(b -> b.flows.replaceAll(l -> l.startsWith("window name=p1") ? l.replace("closed=yes", "closed=no") : l)).get("result"));
        Path marker = run(b -> {
            cut.accept(b);
            b.flows.add(SyntheticBoot.flow("p1", "udp", "40050", "8796", "lab-server", "-", "-", "probe"));
        }, null, null);
        check(held(marker).contains("p1 of boot 1"), "a marker before the cut holds the run");
    }

    static void testLockdownNotCountedBootsOutOfTheRow() throws Exception {
        // M-2: an in-part boot's p1 classes are not the row's: they are named "not counted" beside its reasons.
        Path run = run(null, b -> {
            b.facts.replaceAll(l -> l.contains("setup private-dns") ? l.replace("method=screen", "method=settings-put") : l);
            b.flows.add(SyntheticBoot.flow("p1", "udp", "40060", "53", "network-dns", "dns", "check:play.googleapis.com", "-"));
        }, null);
        Map<String, String> row = column(GapsRows.rows(run).get(0));
        check(row.get("measured").contains("class 1: the link's own (boots 1,3)"), row.get("measured"));
        check(!row.get("measured").contains("play.googleapis.com"), "a not-counted boot's flow in the row: " + row.get("measured"));
        check(row.get("measured").contains("(its p1 classes, not counted: 1,2,3)"), row.get("measured"));
    }

    static void testLockdownSelfTestOfTheClassifier() throws Exception {
        // M-3: (d) classifies p0's probe flows again without their marker and name: the probe's UID made privileged by a
        // misread packages.txt, or its bytes missing, fail it.
        Map<String, String> priv = one(b -> b.packages.replaceAll(l -> l.contains("pkg=org.visadahyu.lab.gapsprobe ") ? l.replace("restricted=-", "restricted=CONNECTIVITY_USE_RESTRICTED_NETWORKS") : l));
        equal("in part", priv.get("result"));
        check(priv.get("measured").contains("(d) the probe's UID read as privileged"), priv.get("measured"));
        check(priv.get("measured").contains("its marker and name taken away, not class 4"), priv.get("measured"));
        Map<String, String> unlisted = one(b -> b.packages.removeIf(l -> l.contains("pkg=org.visadahyu.lab.gapsprobe ")));
        check(unlisted.get("measured").contains("(d) the probe not listed in packages.txt"), unlisted.get("measured"));
        Map<String, String> stack = one(b -> b.packages.removeIf(l -> l.contains("uid=1073 ")));
        check(stack.get("measured").contains("(d) the network stack's UID (1073) not listed"), stack.get("measured"));
        Map<String, String> noBytes = one(b -> b.counters.put("p0", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(1073, "0x0", 40, 30, 1073, "0xffffff81", 9, 9)}));
        check(noBytes.get("measured").contains("its marker and name taken away, not class 4"), noBytes.get("measured"));
    }

    static void testLockdownReviewMinors() throws Exception {
        // Minor 1: a flow begun before the window on which the phone sends is judged; one begun outside with nothing sent
        // is not.
        GapsLockdown.Boot sentOn = boot(b -> {
            b.flows.add(SyntheticBoot.flow("p1", "tcp", "40070", "443", "other", "-", "-", "-").replace("dir=out", "dir=in sent=100"));
            b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(0, "0x0", 9, 9)});
            b.flows.removeIf(l -> l.contains("window=p1") && l.contains("dir=out") && !l.contains("peer=link"));
        });
        check(sentOn.classes.get("p1").containsKey(4), "a flow the phone sent on is judged: " + sentOn.classes.get("p1"));
        GapsLockdown.Boot silent = boot(b -> {
            b.flows.add(SyntheticBoot.flow("p1", "tcp", "40070", "443", "other", "-", "-", "-").replace("dir=out", "dir=in sent=0"));
            b.counters.put("p1", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(0, "0x0", 9, 9)});
            b.flows.removeIf(l -> l.contains("window=p1") && l.contains("dir=out") && !l.contains("peer=link"));
        });
        check(!silent.classes.get("p1").containsKey(4), "a flow begun outside, nothing sent, is not judged");
        // Minor 3: p0 cut (a boot that ended there) or unclosed.
        check(one(b -> b.flows.replaceAll(l -> l.startsWith("window name=p0") ? l.replace("closed=yes", "closed=yes cut=ended-part-way") : l)).get("measured")
                .contains("p0 not read to its close"), "p0 cut");
        // Minor 4: Wi-Fi brought back in p1.
        check(one(b -> b.facts.replaceAll(l -> l.startsWith("p1 event what=airplane-off") ? l.replace("wifi=off", "wifi=reenabled") : l)).get("measured")
                .contains("Wi-Fi came back after airplane mode in p1"), "Wi-Fi back in p1");
        equal("held", one(b -> b.facts.replaceAll(l -> l.startsWith("p0 event what=airplane-off") ? l.replace("wifi=off", "wifi=reenabled") : l)).get("result"));
        // Minor 5: each event read back.
        for (String[] e : new String[][] {{"p0 event what=data-off", "state=off", "state=on", "data-off in p0"}, {"p1 event what=data-on", "state=on", "state=off", "data-on in p1"},
                {"p0 event what=airplane-on", "setting=1", "setting=0", "airplane-on in p0"}, {"p1 event what=airplane-off", "state=on", "state=off", "airplane-off in p1"}}) {
            Map<String, String> part = one(b -> b.facts.replaceAll(l -> l.startsWith(e[0]) ? l.replace(e[1], e[2]) : l));
            check(part.get("measured").contains("the event " + e[3] + " not read back"), e[3] + ": " + part.get("measured"));
        }
        check(one(b -> b.facts.removeIf(l -> l.startsWith("p1 event what=data-off"))).get("measured").contains("the event data-off in p1 not read back (state none)"), "an event missing");
        // Minor 6: Android 10 reads requested permissions; 14 granted ones.
        String requested = "package pkg=com.example.asks uid=10700 system=yes vendor_flags=- target=29 restricted=- requested=CONNECTIVITY_USE_RESTRICTED_NETWORKS";
        GapsLockdown.Boot asks10 = boot(b -> {
            b.api = 29;
            b.packages.add(requested);
        });
        equal("CONNECTIVITY_USE_RESTRICTED_NETWORKS", GapsLockdown.privileged(asks10, 10700));
        check(GapsLockdown.privileged(boot(b -> b.packages.add(requested)), 10700) == null, "from 11, only granted permissions");
        // Minor 11: the capture's clock more than 5 s from the host's.
        check(one(b -> b.facts.replaceAll(l -> l.startsWith("p0 event what=payloads") ? l.replace("host=2095", "host=9000") : l)).get("measured")
                .contains("the capture's clock -6900 ms from the host's"), "the clock's offset");
        // Minor 12: the shell in any window, Private DNS at the set-up, the carriers' bytes named.
        check(one(b -> b.counters.put("idle", new Map[] {SyntheticBoot.map(), SyntheticBoot.map(1073, "0x0", 9, 9, 2000, "0x0", 0, 3)})).get("measured")
                .contains("the shell (UID 2000) sent bytes in idle"), "the shell in idle");
        check(one(b -> b.facts.replaceAll(l -> l.startsWith("setup settings") ? l.replace("private_dns_mode=off", "private_dns_mode=opportunistic") : l)).get("measured")
                .contains("Private DNS reads opportunistic at the setup"), "Private DNS at the set-up");
        Map<String, String> row = column(GapsRows.rows(three()).get(0));
        check(row.get("measured").contains("UID 0 (root) sent 30 and received 30 bytes"), row.get("measured"));
        check(row.get("measured").contains("the capture's clock against the host's at p0's payloads, ms: {5=[1, 2, 3]}"), row.get("measured"));
    }

    static void testLockdownRunGates() throws Exception {
        // A counted run: three boots at least, purpose m4, alone.
        refused(() -> GapsRows.rows(run(null, null)), "a counted lockdown run needs three boots");
        refused(() -> GapsRows.rows(run(b -> b.purpose = "m1", b -> b.purpose = "m1", b -> b.purpose = "m1")), "a lockdown run's purpose is m4");
        Path notAlone = three();
        Files.writeString(notAlone.resolve("boot-2/run.txt"), Files.readString(notAlone.resolve("boot-2/run.txt")).replace("alone yes\n", ""));
        refused(() -> GapsRows.rows(notAlone), "a lockdown run without \"alone yes\"");
        // A smoke run of fewer boots gives its row.
        equal(1, GapsRows.rows(run(b -> b.purpose = "smoke")).size());
    }
}
