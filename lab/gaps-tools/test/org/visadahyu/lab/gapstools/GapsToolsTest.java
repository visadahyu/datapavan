package org.visadahyu.lab.gapstools;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The unit tests of lab/gaps-tools, on the JVM, with a runner of their own: every method whose name starts
 * with "test" runs, and any failure fails the run. lab/gaps-tools/build.sh runs them.
 */
public final class GapsToolsTest {
    public static void main(String[] args) throws Exception {
        int failed = 0;
        int passed = 0;
        List<Method> tests = new ArrayList<>();
        for (Method m : GapsToolsTest.class.getDeclaredMethods()) if (m.getName().startsWith("test")) tests.add(m);
        // lockdown's (M4) tests live in a class of their own.
        for (Method m : GapsLockdownTest.class.getDeclaredMethods()) if (m.getName().startsWith("test")) tests.add(m);
        // And so do the lab's phone's (M6).
        for (Method m : GapsPhoneTest.class.getDeclaredMethods()) if (m.getName().startsWith("test")) tests.add(m);
        // And those of the sessions that a person confirms.
        for (Method m : GapsAttendedTest.class.getDeclaredMethods()) if (m.getName().startsWith("test")) tests.add(m);
        tests.sort((a, b) -> a.getName().compareTo(b.getName()));
        for (Method test : tests) {
            try {
                test.invoke(null);
                passed++;
            } catch (InvocationTargetException e) {
                failed++;
                System.err.println("FAIL " + test.getName() + ": " + e.getCause());
            }
        }
        System.out.println("gaps-tools: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    private static void check(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
    }

    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("expected <" + expected + "> but was <" + actual + ">");
    }

    private static void near(double expected, double actual) {
        if (Math.abs(expected - actual) > 0.0005) throw new AssertionError("expected " + expected + " but was " + actual);
    }

    // Wilson's interval, against values computed by hand from the formula (z = 1.96).
    static void testWilsonKnownValues() {
        double[] none = GapsWilson.interval(0, 100);
        near(0.0, none[0]);
        near(0.0370, none[1]);
        double[] half = GapsWilson.interval(50, 100);
        near(0.4038, half[0]);
        near(0.5962, half[1]);
        double[] all = GapsWilson.interval(100, 100);
        near(0.9630, all[0]);
        near(1.0, all[1]);
        double[] small = GapsWilson.interval(5, 10);
        near(0.2366, small[0]);
        near(0.7634, small[1]);
        equal("0.000-0.037", GapsWilson.format(0, 100));
        equal("0.970", GapsWilson.rate(97, 100));
    }

    static void testWilsonRefusesImpossibleCounts() {
        for (int[] bad : new int[][] {{1, 0}, {-1, 10}, {11, 10}}) {
            try {
                GapsWilson.interval(bad[0], bad[1]);
                throw new AssertionError("accepted " + bad[0] + " of " + bad[1]);
            } catch (IllegalArgumentException expected) {
                // as it should
            }
        }
    }

    static void testCsvQuotesWhatItMust() {
        List<String> fields = List.of("plain", "a, b", "say \"no\"", "");
        String line = GapsCsv.format(fields);
        equal("plain,\"a, b\",\"say \"\"no\"\"\",", line);
        equal(fields, GapsCsv.parse(line));
    }

    private static Path run(String behaviour, Map<String, String> files) throws Exception {
        Path dir = Files.createTempDirectory("gaps-run");
        Files.writeString(dir.resolve("run.txt"), "behaviour " + behaviour + "\nandroid 15\napi 35\ndate 2026-11-14T10:00:00Z\n"
                + "probe_commit 0123456789ab\ntrials 100\nrun runs/test\ncapture_sha256 " + "ab".repeat(32) + "\n");
        Files.writeString(dir.resolve("image.txt"), "image system-images;android-35;google_apis;x86_64\nimage_revision 9\n"
                + "archive_sha1 0103e6dab21290c4b9d16550a3ce99476f884eef\nimage_files_sha256 " + "cd".repeat(32) + "\n"
                + "fingerprint google/sdk_gphone64_x86_64/emu64xa:15/AE3A/1:userdebug/dev-keys\nsecurity_patch 2024-09-05\n"
                + "play_update 2024-07\nresolver com.google.android.resolv@350820300\nemulator 37.2.13.0\n");
        for (Map.Entry<String, String> file : files.entrySet()) Files.writeString(dir.resolve(file.getKey()), file.getValue());
        return dir;
    }

    private static Map<String, String> column(List<String> row) {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        for (int i = 0; i < row.size(); i++) out.put(GapsCsv.COLUMNS.get(i), row.get(i));
        return out;
    }

    static void testProcNetRowFromRawOutput() throws Exception {
        StringBuilder log = new StringBuilder();
        for (String f : List.of("tcp", "tcp6", "udp", "udp6", "unix", "route")) {
            log.append("proc-net once file=").append(f).append(" answer=refused error=/proc/net/").append(f)
                    .append(":_open_failed:_EACCES_(Permission_denied)\n");
        }
        log.append("proc-net once done\n");
        // The same step run twice, as when Android creates the activity again, gives the same row.
        log.append(log);
        List<List<String>> rows = GapsRows.rows(run("proc-net", Map.of("probe.log", log.toString())));
        equal(1, rows.size());
        Map<String, String> row = column(rows.get(0));
        equal(GapsCsv.COLUMNS.size(), rows.get(0).size());
        equal("held", row.get("result"));
        equal("/proc/net/ tcp, tcp6, udp, udp6, unix, route: refused (EACCES)", row.get("measured"));
        equal("2026-11-14", row.get("date"));
        equal("not yet", row.get("replicated"));
        equal("-", row.get("ci95"));
        equal("2024-07", row.get("play_update"));
    }

    static void testProcNetRowNotHeldWhenAFileOpens() throws Exception {
        String log = "proc-net once file=tcp answer=read lines=7\n"
                + String.join("", Collections.nCopies(1, "")) + "proc-net once file=tcp6 answer=refused error=EACCES\n"
                + "proc-net once file=udp answer=refused error=EACCES\nproc-net once file=udp6 answer=refused error=EACCES\n"
                + "proc-net once file=unix answer=refused error=EACCES\nproc-net once file=route answer=refused error=EACCES\n";
        Path dir = run("proc-net", Map.of("probe.log", log));
        Map<String, String> row = GapsRows.procNet(new GapsRows.GapsRun(dir));
        equal("not held", row.get("result"));
        check(row.get("measured").contains("tcp: read (7 lines)"), row.get("measured"));
        // A result of "not held" is a pre-registered trigger: no row (M1's pre-registration).
        trigger(dir, "proc-net -: not held");
    }

    static void testShortLivedRowCountsFlowsWithoutOwner() throws Exception {
        StringBuilder log = new StringBuilder();
        StringBuilder closed = new StringBuilder();
        StringBuilder open = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            log.append("short-lived udp-closed trial=").append(i).append(" local=").append(40000 + i).append('\n');
            log.append("short-lived udp-open trial=").append(i).append(" local=").append(50000 + i).append('\n');
            // 90 closed sockets lost their owner, 8 kept it, 2 never reached the network part.
            if (i < 98) closed.append("udp 10.1.10.1:").append(40000 + i).append(" 10.0.2.2:8796 ").append(i < 90 ? "-" : "10210").append(" opened - - - - -\n");
            // One kept-open trial whose flow the run did not read: missing, which is not a flow without owner.
            if (i != 7) open.append("udp 10.1.10.1:").append(50000 + i).append(" 10.0.2.2:8796 10210 opened - - - - -\n");
        }
        // Another app's flow from the same port number to another destination is not the trial's.
        closed.append("udp 10.1.10.1:40095 10.1.10.3:53 10150 opened - - - - -\n");
        List<List<String>> rows = GapsRows.rows(run("short-lived", Map.of("probe.log", log.toString(),
                "flows-udp-closed.txt", closed.toString(), "flows-udp-open.txt", open.toString())));
        Map<String, String> udp = column(rows.get(0));
        equal("udp", udp.get("part"));
        equal("held", udp.get("result"));
        equal("100", udp.get("trials"));
        equal("90", udp.get("events"));
        equal("0.900", udp.get("rate"));
        equal(GapsWilson.format(90, 100), udp.get("ci95"));
        check(udp.get("measured").startsWith("UDP sockets closed at once: 90 of 98 flows with no owner, 2 trials without a flow; "
                + "kept open (control): 0 of 99 with no owner, 1 without a flow"), udp.get("measured"));
        Map<String, String> tcp = column(rows.get(1));
        equal("tcp", tcp.get("part"));
        equal("in part", tcp.get("result"));
    }

    static void testLoopbackRowNotHeldWhenTheTunnelSawIt() throws Exception {
        String log = "loopback listen ready\nloopback listen v4 accepted=yes ask=match\nloopback connect v4 answer=match\n"
                + "loopback listen v6 accepted=yes ask=match\nloopback connect v6 answer=match\n"
                + "fixture socket v4 answer=refused error=SocketException:socket_failed:_EPERM_(Operation_not_permitted)\n";
        String before = "tcp 10.1.10.1:1000 10.0.2.2:8792 10095 opened - - - - -\n";
        Map<String, String> clean = column(GapsRows.rows(run("loopback", Map.of("probe.log", log, "flows-before.txt", before,
                "flows-after.txt", before, "capture.txt", "packets 10\npattern gaps-loopback 0\n"))).get(0));
        equal("held", clean.get("result"));
        check(clean.get("measured").contains("SocketException:socket failed: EPERM (Operation not permitted)"), clean.get("measured"));
        Path dir = run("loopback", Map.of("probe.log", log, "flows-before.txt", before,
                "flows-after.txt", before + "tcp 10.1.10.1:2000 127.0.0.1:8794 10210 opened - - - - -\n",
                "capture.txt", "pattern gaps-loopback 0\n"));
        Map<String, String> seen = GapsRows.loopback(new GapsRows.GapsRun(dir));
        equal("not held", seen.get("result"));
        trigger(dir, "loopback -: not held");
        check(seen.get("measured").contains("the network part's flows to loopback: 1"), seen.get("measured"));
    }

    static void testVpnSeenRowReadsEachPhase() throws Exception {
        String log = "vpn-seen none active transports=wifi not_vpn=true iface=wlan0 addresses=10.0.2.16/24 routes=5 dns=10.0.2.3\n"
                + "vpn-seen inside active transports=vpn,wifi not_vpn=false iface=tun0 addresses=10.1.10.1/32 routes=4 dns=10.1.10.3\n"
                + "vpn-seen inside network transports=vpn,wifi not_vpn=false iface=tun0 addresses=10.1.10.1/32 routes=4 dns=10.1.10.3\n"
                + "vpn-seen inside interface name=tun0 up=true addresses=fe80::1%tun0/64,10.1.10.1/32\n"
                + "vpn-seen left-out active transports=wifi not_vpn=true iface=wlan0 addresses=10.0.2.16/24 routes=5 dns=10.0.2.3\n"
                + "vpn-seen left-out network transports=vpn,wifi not_vpn=false iface=tun0 addresses=10.1.10.1/32 routes=4 dns=10.1.10.3\n"
                + "vpn-seen left-out interface name=tun0 up=true addresses=fe80::1%tun0/64,10.1.10.1/32\n";
        Map<String, String> row = column(GapsRows.rows(run("vpn-seen", Map.of("probe.log", log))).get(0));
        equal("held", row.get("result"));
        equal("inside the tunnel: own network a VPN, a VPN in getAllNetworks, interface tun0 10.1.10.1/32; "
                + "left out: own network not a VPN (wifi), a VPN in getAllNetworks, interface tun0 10.1.10.1/32; "
                + "no VPN: own network not a VPN (wifi), no VPN in getAllNetworks, no tun interface", row.get("measured"));
    }

    static List<String> sample(String behaviour, String part, String api, String measured) {
        List<String> row = new ArrayList<>(Collections.nCopies(GapsCsv.COLUMNS.size(), "-"));
        String[][] values = {{"behaviour", behaviour}, {"part", part}, {"android", api.equals("30") ? "11" : "15"}, {"api", api},
                {"image", "system-images;android-" + api + ";google_apis;x86_64"}, {"image_revision", "9"},
                {"fingerprint", "google/sdk/emu:" + api}, {"result", "held"}, {"measured", measured},
                {"source", "Android 10 privacy changes"}, {"source_read", "2026-11-14"}, {"advanced", "Not seen"},
                {"date", "2026-11-14"}, {"run", "runs/r1"}, {"repeated", "not yet"}, {"replicated", "not yet"},
                {"device", "emulator"}};
        for (String[] v : values) row.set(GapsCsv.COLUMNS.indexOf(v[0]), v[1]);
        return row;
    }

    static void testTableFormat() {
        List<List<String>> rows = List.of(sample("proc-net", "-", "35", "a | b"));
        String table = GapsTable.results(rows);
        String[] lines = table.split("\n");
        equal(3, lines.length);
        equal("| `proc-net` | - | 15 | held | a \\| b | - | Android 10 privacy changes (2026-11-14) | Not seen | [2026-11-14](runs/r1) | - | not yet |", lines[2]);
        // A timing row of several boots shows the interval over boots beside Wilson's.
        List<String> timing = sample("short-lived", "udp", "35", "m");
        for (String[] v : new String[][] {{"trials", "100"}, {"events", "20"}, {"rate", "0.200"}, {"ci95", "0.133-0.289"}, {"ci95_boots", "0.112-0.331"}, {"observers", "agree"}}) {
            timing.set(GapsCsv.COLUMNS.indexOf(v[0]), v[1]);
        }
        check(GapsTable.results(List.of(timing)).contains("| 100: 20, 0.200 (0.133-0.289; 0.112-0.331) |"), GapsTable.results(List.of(timing)));
        check(GapsTable.results(List.of(timing)).contains("| agree | not yet |"), GapsTable.results(List.of(timing)));
        String images = GapsTable.images(List.of(sample("proc-net", "-", "35", "x"), sample("loopback", "-", "35", "y"),
                sample("proc-net", "-", "30", "z")));
        String[] imageLines = images.split("\n");
        equal(4, imageLines.length);
        check(imageLines[2].startsWith("| 11 (API 30) | `system-images;android-30;google_apis;x86_64` r9 |"), imageLines[2]);
        // Two records of one image (another emulator, other files' sums): a line each, the older first.
        List<String> newer = sample("loopback", "-", "35", "y");
        newer.set(GapsCsv.COLUMNS.indexOf("date"), "2026-11-29");
        newer.set(GapsCsv.COLUMNS.indexOf("emulator"), "37.3.10.0");
        newer.set(GapsCsv.COLUMNS.indexOf("image_files_sha256"), "ab".repeat(32));
        List<String> older = sample("proc-net", "-", "35", "x");
        older.set(GapsCsv.COLUMNS.indexOf("emulator"), "37.2.13.0");
        older.set(GapsCsv.COLUMNS.indexOf("image_files_sha256"), "cd".repeat(32));
        List<String> sameRecord = new ArrayList<>(older);
        sameRecord.set(GapsCsv.COLUMNS.indexOf("behaviour"), "vpn-seen");
        String[] twoLines = GapsTable.images(List.of(newer, older, sameRecord)).split("\n");
        equal(4, twoLines.length);
        check(twoLines[2].contains("| 37.2.13.0 |") && twoLines[2].contains("cd".repeat(32)), twoLines[2]);
        check(twoLines[3].contains("| 37.3.10.0 |") && twoLines[3].contains("ab".repeat(32)), twoLines[3]);
    }

    static void testCheckFindsAHandEdit() {
        String readme = "# Gaps\n\n" + GapsTable.RESULTS_START + "\nold\n" + GapsTable.RESULTS_END + "\n\n" + GapsTable.IMAGES_START
                + "\n" + GapsTable.IMAGES_END + "\n";
        List<List<String>> rows = List.of(sample("proc-net", "-", "35", "m"));
        String written = GapsTable.write(readme, rows);
        equal(written, GapsTable.write(written, rows));
        String edited = written.replace("| held |", "| not held |");
        check(!edited.equals(written), "the edit changed nothing");
        check(!GapsTable.write(edited, rows).equals(edited), "a hand edit of the table went unnoticed");
    }

    static void testAddReplacesTheSameRowAndSorts() throws Exception {
        Path csv = Files.createTempFile("results", ".csv");
        Files.writeString(csv, String.join(",", GapsCsv.COLUMNS) + "\n", StandardCharsets.UTF_8);
        GapsRows.add(List.of(sample("proc-net", "-", "35", "first"), sample("vpn-seen", "-", "35", "v")), csv);
        GapsRows.add(List.of(sample("proc-net", "-", "35", "second"), sample("proc-net", "-", "30", "older")), csv);
        List<List<String>> rows = GapsRows.read(csv);
        equal(3, rows.size());
        int measured = GapsCsv.COLUMNS.indexOf("measured");
        equal("v", rows.get(0).get(measured));
        equal("older", rows.get(1).get(measured));
        equal("second", rows.get(2).get(measured));
    }

    static void testCarriedBySystemRowsOnlyForThePartsRun() throws Exception {
        Path dir = run("carried-by-system", Map.of(
                "probe.log", "carried-by-system download answer=done bytes=4096 reason=0\ncarried-by-system tab handler=com.android.chrome\n",
                "flows-download-before.txt", "",
                "flows-download-after.txt", "tcp 10.1.10.1:1000 10.0.2.2:8792 10095 opened - - - - -\n",
                "observed.txt", "tab-screen com.android.chrome/org.chromium.chrome.browser.firstrun.FirstRunActivity\n",
                "uids.txt", "package:com.android.providers.downloads uid:10095\npackage:org.visadahyu.lab.gapsprobe uid:10210\n"));
        Files.writeString(dir.resolve("run.txt"), Files.readString(dir.resolve("run.txt")) + "parts download,tab,push\n");
        List<List<String>> rows = GapsRows.rows(dir);
        equal(3, rows.size());
        Map<String, String> download = column(rows.get(0));
        equal("download", download.get("part"));
        equal("held", download.get("result"));
        check(download.get("measured").contains("1 under UID 10095 (com.android.providers.downloads)"), download.get("measured"));
        equal("not run", column(rows.get(1)).get("result"));
        equal("push", column(rows.get(2)).get("part"));
    }

    static void testCustomTabAfterChromesFirstRun() throws Exception {
        // Since M1's correction of 2026-12-21 the run passes Chrome's first run: the page's flow under the browser's
        // UID is held, and the row names the taps.
        Path dir = run("carried-by-system", Map.of(
                "probe.log", "carried-by-system tab handler=com.android.chrome\n",
                "flows-tab-before.txt", "",
                "flows-tab-after.txt", "tcp 10.1.10.1:1000 10.0.2.2:8792 10120 opened - - - - -\n",
                "observed.txt", "chrome-first-run tap Accept & continue on com.android.chrome/org.chromium.chrome.browser.firstrun.FirstRunActivity\n"
                        + "chrome-first-run tap No thanks on com.android.chrome/org.chromium.chrome.browser.firstrun.FirstRunActivity\n"
                        + "chrome-first-run passed com.android.chrome/org.chromium.chrome.browser.ChromeTabbedActivity\n"
                        + "tab-screen com.android.chrome/org.chromium.chrome.browser.customtabs.CustomTabActivity\n",
                "uids.txt", "package:com.android.chrome uid:10120\npackage:org.visadahyu.lab.gapsprobe uid:10210\n"));
        Files.writeString(dir.resolve("run.txt"), Files.readString(dir.resolve("run.txt")) + "parts tab\n");
        Map<String, String> tab = column(GapsRows.rows(dir).get(0));
        equal("tab", tab.get("part"));
        equal("held", tab.get("result"));
        check(tab.get("measured").contains("1 under UID 10120 (com.android.chrome)"), tab.get("measured"));
        check(tab.get("measured").contains("Chrome's first-run screens, passed at the maintainer's word (its terms accepted on the lab's emulator, every sign-in, sync and notification declined): passed, taps Accept & continue, No thanks"), tab.get("measured"));
        // Taps that did not pass it: not run, as before, saying so.
        dir = run("carried-by-system", Map.of(
                "probe.log", "carried-by-system tab handler=com.android.chrome\n",
                "flows-tab-before.txt", "",
                "flows-tab-after.txt", "",
                "observed.txt", "chrome-first-run tap Accept & continue on com.android.chrome/org.chromium.chrome.browser.firstrun.FirstRunActivity\n"
                        + "chrome-first-run not-passed com.android.chrome/org.chromium.chrome.browser.firstrun.FirstRunActivity\n"
                        + "tab-screen com.android.chrome/org.chromium.chrome.browser.firstrun.FirstRunActivity\n",
                "uids.txt", "package:com.android.chrome uid:10120\n"));
        Files.writeString(dir.resolve("run.txt"), Files.readString(dir.resolve("run.txt")) + "parts tab\n");
        tab = column(GapsRows.rows(dir).get(0));
        equal("not run", tab.get("result"));
        check(tab.get("measured").contains("): not passed, taps Accept & continue; no request reached the lab's server"), tab.get("measured"));
        check(!tab.get("measured").contains("for anyone"), tab.get("measured"));
    }

    static void testResolverRowsCountTheProbesLookups() throws Exception {
        StringBuilder log = new StringBuilder();
        StringBuilder capture = new StringBuilder("packets 1000\npattern gaps.example 400\n");
        for (int i = 0; i < 100; i++) {
            log.append("carried-by-system resolve-off trial=").append(i).append(" name=t").append(i).append("-a.gaps.example answer=none\n");
            log.append("carried-by-system resolve-opportunistic trial=").append(i).append(" name=t").append(i).append("-b.gaps.example answer=none\n");
            log.append("carried-by-system resolve-hostname trial=").append(i).append(" name=t").append(i).append("-c.gaps.example answer=none\n");
            capture.append("query t").append(i).append("-a.gaps.example\n");
            if (i < 98) capture.append("query t").append(i).append("-b.gaps.example\n");
        }
        // Off: 200 flows under the probe and 68 of other apps, which do not count. Automatic: both the probe and
        // the resolver's own UID, so the split is not known. Strict: two DNS over TLS flows of the system.
        StringBuilder off = new StringBuilder();
        for (int i = 0; i < 200; i++) off.append("udp 10.1.10.1:").append(30000 + i).append(" 10.1.10.3:53 10210 opened - - - - -\n");
        for (int i = 0; i < 68; i++) off.append("udp 10.1.10.1:").append(40000 + i).append(" 10.1.10.3:53 10156 opened - - - - -\n");
        StringBuilder automatic = new StringBuilder();
        for (int i = 0; i < 100; i++) automatic.append("udp 10.1.10.1:").append(50000 + i).append(" 10.1.10.3:53 10210 opened - - - - -\n");
        automatic.append("udp 10.1.10.1:60000 10.1.10.3:53 1051 opened - - - - -\n");
        String strict = "tcp - other:853 1051 - - - - - -\ntcp - other:853 1051 - - - - - -\n";
        Path dir = run("carried-by-system", Map.of("probe.log", log.toString(), "capture.txt", capture.toString(),
                "flows-resolve-off.txt", off.toString(), "flows-resolve-opportunistic.txt", automatic.toString(),
                "flows-resolve-hostname.txt", strict, "uids.txt", "package:org.visadahyu.lab.gapsprobe uid:10210\n"));
        Files.writeString(dir.resolve("run.txt"), Files.readString(dir.resolve("run.txt")) + "parts resolver\n");
        List<List<String>> rows = GapsRows.rows(dir);
        equal(3, rows.size());
        Map<String, String> plain = column(rows.get(0));
        equal("resolver-off", plain.get("part"));
        equal("measured", plain.get("result"));
        equal("100", plain.get("trials"));
        equal("100", plain.get("events"));
        equal("1.000", plain.get("rate"));
        check(plain.get("measured").contains("their names in the capture: 100; the window's DNS flows: 200 under the probe's UID, none under a UID of the system, 0 without owner, and 68 of other apps, not counted"), plain.get("measured"));
        Map<String, String> mixed = column(rows.get(1));
        equal("100", mixed.get("trials"));
        equal("-", mixed.get("events"));
        equal("-", mixed.get("ci95"));
        check(mixed.get("measured").endsWith("so no rate"), mixed.get("measured"));
        Map<String, String> hostname = column(rows.get(2));
        equal("resolver-hostname", hostname.get("part"));
        equal("held", hostname.get("result"));
        equal("100", hostname.get("trials"));
        equal("0", hostname.get("events"));
        equal("0.000-0.037", hostname.get("ci95"));
        equal("2026-11-14", hostname.get("source_read"));
    }

    // ---- M1 (docs/platform-gaps/M1-PREREGISTRATION.md) ----

    private static void trigger(Path dir, String expected) throws Exception {
        try {
            GapsRows.rows(dir);
            throw new AssertionError("no trigger for " + expected);
        } catch (GapsRows.TriggerException e) {
            check(e.getMessage().contains(expected), e.getMessage());
        }
    }

    private static void refused(java.util.concurrent.Callable<?> call, String expected) throws Exception {
        try {
            call.call();
            throw new AssertionError("not refused: " + expected);
        } catch (IllegalStateException e) {
            check(!(e instanceof GapsRows.TriggerException), "a trigger, not a refusal: " + e.getMessage());
            check(e.getMessage().contains(expected), e.getMessage());
        }
    }

    /** A run as M1's tools write it: its purpose, and the lines given added to run.txt. */
    private static Path m1(String behaviour, String api, String runTxt, Map<String, String> files) throws Exception {
        Path dir = run(behaviour, files);
        String android = Map.of("29", "10", "30", "11", "34", "14", "35", "15", "37", "17").getOrDefault(api, "15");
        String text = Files.readString(dir.resolve("run.txt")).replace("android 15\napi 35\n", "android " + android + "\napi " + api + "\n");
        Files.writeString(dir.resolve("run.txt"), text + "purpose m1\n" + runTxt);
        return dir;
    }

    private static final String UIDS = "package:org.visadahyu.lab.gapsprobe uid:10210\npackage:org.visadahyu.lab.gapsprobe.peer uid:10211\n"
            + "package:org.visadahyu.lab.gapsfixture uid:10212\npackage:com.android.providers.downloads uid:10095\n";

    /** How one cache trial goes: the UID of the probe's lookup's flow and of the peer's (null: none), and the counters' move. */
    private interface Trial {
        String[] of(int trial, boolean zero);
    }

    /** A cache run of one kind, blocks of 6 trials alternating normal and zero, as lab/run.sh writes cache-KIND.txt. */
    private static Path cacheRun(String api, String kind, int blocks, Trial trial) throws Exception {
        return cacheRun(api, kind, blocks, trial, false);
    }

    /**
     * The same, observed by Advanced (its counters, answers and way in each state) or by the reference observer (its
     * liveness in each state, "running" and "since" of its tunnel's start, one start per block, and its own address in
     * the apps' answers).
     */
    private static Path cacheRun(String api, String kind, int blocks, Trial trial, boolean reference) throws Exception {
        StringBuilder file = new StringBuilder();
        StringBuilder log = new StringBuilder();
        List<String> flows = new ArrayList<>();
        int[] counter = {0};
        int[] port = {20000};
        int[] since = {1000};
        java.util.function.Consumer<String> state = label -> {
            file.append(label).append(" read\n");
            if (reference) {
                file.append(label).append(" observer running=true since=").append(since[0]).append('\n');
            } else {
                file.append(label).append(" counters length=86 owner_unknown=").append(counter[0]).append(" udp_ambiguous=0 udp_late=0\n");
                file.append(label).append(" dns-answers odoh 0 doh 5 dot 0 network 0 failed 0 local 0 stale 0 cached 0\n");
                file.append(label).append(" dns-way doh\n");
            }
            for (String f : flows.subList(Math.max(0, flows.size() - 40), flows.size())) file.append(label).append(" flow ").append(f).append('\n');
        };
        String testnet = reference && kind.equals("answer") ? " testnet=yes" : " testnet=no";
        String answer = kind.equals("answer") ? "address" : "none";
        for (int b = 0; b < blocks; b++) {
            boolean zero = b % 2 == 1;
            since[0] = 1000 + b;
            file.append("block ").append(b).append(" ttl=").append(zero ? "zero" : "normal").append(" netid=").append(100 + b)
                    .append(" previous_netid=").append(b == 0 ? "-" : Integer.toString(99 + b)).append(" uncached=").append(zero ? "on" : "off").append('\n');
            state.accept("start " + b);
            for (int j = 0; j < 6; j++) {
                int g = b * 6 + j;
                String[] t = trial.of(g, zero);
                if (t[0] != null) flows.add("udp 10.1.10.1:" + port[0]++ + " 10.1.10.3:53 " + t[0] + " opened - - - - - -");
                log.append("carried-by-system cache-").append(kind).append(" trial=").append(g).append(" who=probe name=n answer=").append(answer).append(testnet).append(" ms=20.000\n");
                state.accept("probe " + g);
                counter[0] += Integer.parseInt(t[2]);
                if (t[1] != null) flows.add("udp 10.1.10.1:" + port[0]++ + " 10.1.10.3:53 " + t[1] + " opened - - - - - -");
                log.append("carried-by-system cache-").append(kind).append(" trial=").append(g).append(" who=peer name=n answer=").append(answer).append(testnet).append(" ms=0.400\n");
                state.accept("peer " + g);
            }
        }
        Path dir = m1("carried-by-system", api, "parts cache\nquiet yes\nalone yes\nnetwork_apk_sha256 " + "ee".repeat(32) + "\n"
                + (reference ? "observer reference\n" : ""),
                Map.of("probe.log", log.toString(), "cache-" + kind + ".txt", file.toString(), "uids.txt", UIDS,
                        "observed.txt", "cache private_dns_mode off\n"));
        return dir;
    }

    private static final Trial CACHED = (g, zero) -> new String[] {"10210", zero ? "10211" : null, "0"};

    static void testCacheRowGivesARateOnlyFromValidTrials() throws Exception {
        // 108 trials a cell: in the normal cell one trial has an ownerless flow, one moves the engine's counters,
        // and in one the peer's lookup reached Advanced (no event).
        Path dir = cacheRun("35", "answer", 36, (g, zero) -> zero ? new String[] {"10210", "10211", "0"}
                : g == 1 ? new String[] {"10210", "-", "0"} : g == 2 ? new String[] {"10210", null, "1"}
                : g == 3 ? new String[] {"10210", "10211", "0"} : new String[] {"10210", null, "0"});
        List<List<String>> rows = GapsRows.rows(dir);
        equal(1, rows.size());
        Map<String, String> row = column(rows.get(0));
        equal("resolver-cache-answer", row.get("part"));
        equal("measured", row.get("result"));
        equal("106", row.get("trials"));
        equal("105", row.get("events"));
        equal(GapsWilson.rate(105, 106), row.get("rate"));
        equal(GapsWilson.format(105, 106), row.get("ci95"));
        check(row.get("measured").contains("106 valid of 108 trials, 105 answered by Android's shared cache"), row.get("measured"));
        check(row.get("measured").contains("(the control): 108 valid of 108, 108 reached Advanced"), row.get("measured"));
        check(row.get("measured").contains("1 (a flow without owner), 1 (the engine's owner counters moved)"), row.get("measured"));
        check(row.get("measured").contains("networks: 36, one per block of 6"), row.get("measured"));
        check(row.get("measured").contains("clusters of 6"), row.get("measured"));
    }

    static void testCacheCellsOfFewValidTrialsGiveCountsOnly() throws Exception {
        Map<String, String> row = column(GapsRows.rows(cacheRun("37", "nxdomain", 4, CACHED)).get(0));
        equal("resolver-cache-nxdomain", row.get("part"));
        equal("in part", row.get("result"));
        equal("12", row.get("trials"));
        equal("12", row.get("events"));
        equal("-", row.get("rate"));
        check(row.get("measured").endsWith("so counts only"), row.get("measured"));
    }

    static void testCacheOnAndroid10GivesCountsOnly() throws Exception {
        Path dir = cacheRun("29", "answer", 36, (g, zero) -> new String[] {"1051", zero ? "1051" : null, "0"});
        Map<String, String> row = column(GapsRows.rows(dir).get(0));
        equal("measured", row.get("result"));
        equal("108", row.get("trials"));
        equal("108", row.get("events"));
        equal("-", row.get("rate"));
        check(row.get("measured").contains("UID 1051"), row.get("measured"));
    }

    static void testCacheTriggers() throws Exception {
        // A valid trial of time to live 0 whose peer lookup reached no VPN.
        trigger(cacheRun("35", "answer", 2, (g, zero) -> new String[] {"10210", zero && g == 7 ? null : zero ? "10211" : null, "0"}),
                "an answer of time to live 0 served from the cache");
        // A first lookup on a new network that left no flow at all: the cache outlived its network.
        trigger(cacheRun("35", "answer", 2, (g, zero) -> new String[] {g == 0 ? null : "10210", zero ? "10211" : null, "0"}),
                "first lookup on a new network reached no VPN");
        // The same for a name that never existed before is a lost flow, excluded, no trigger.
        Map<String, String> lost = column(GapsRows.rows(cacheRun("35", "nxdomain", 2, (g, zero) -> new String[] {g == 0 ? null : "10210", zero ? "10211" : null, "0"})).get(0));
        check(lost.get("measured").contains("1 (the probe's lookup left no flow under its UID)"), lost.get("measured"));
        // An owner other than the app that asked.
        trigger(cacheRun("35", "answer", 2, (g, zero) -> new String[] {g == 4 ? "10211" : "10210", zero ? "10211" : null, "0"}),
                "under the other lab app's UID");
        trigger(cacheRun("35", "answer", 2, (g, zero) -> new String[] {g == 4 ? "1051" : "10210", zero ? "10211" : null, "0"}),
                "left under a UID of the system");
        // In a block of time to live 0, a peer lookup under a UID of the system, not the peer's: a trigger.
        trigger(cacheRun("35", "answer", 2, (g, zero) -> new String[] {"10210", zero ? (g == 8 ? "1051" : "10211") : null, "0"}),
                "trial 8's peer lookup left under a UID of the system, not the peer's");
        // In a block of answers as the observer gives them, the same is an exclusion, neither an event nor a trigger
        // (M1's pre-registration, "Possible new findings").
        Map<String, String> system = column(GapsRows.rows(cacheRun("35", "answer", 2, (g, zero) -> new String[] {"10210", zero ? "10211" : g == 2 ? "1051" : null, "0"})).get(0));
        check(system.get("measured").contains("5 valid of 6 trials, 5 answered by Android's shared cache"), system.get("measured"));
        check(system.get("measured").contains("1 (the peer's lookup left no flow under its UID, but one under a UID of the system)"), system.get("measured"));
        // On Android 10, UID 1051 carries every app's lookups: there it is the peer's lookup reaching the observer.
        Map<String, String> ten = column(GapsRows.rows(cacheRun("29", "answer", 2, (g, zero) -> new String[] {"1051", zero || g == 2 ? "1051" : null, "0"})).get(0));
        check(ten.get("measured").contains("6 valid of 6 trials, 5 answered"), ten.get("measured"));
    }

    // M1's correction of 2026-12-13: a trial's own echo of the time to live, asked again before it, must be as asked;
    // a trial whose echo is not is excluded, neither an event nor a trigger.
    static void testCacheTrialsEchoOfTheTimeToLive() throws Exception {
        Trial servedAt7 = (g, zero) -> new String[] {"10210", zero && g == 7 ? null : zero ? "10211" : null, "0"};
        Path lost = cacheRun("35", "answer", 2, servedAt7);
        Path cache = lost.resolve("cache-answer.txt");
        Files.writeString(cache, Files.readString(cache).replace("probe 7 read\n", "probe 7 uncached off\nprobe 7 read\n"));
        Map<String, String> row = column(GapsRows.rows(lost).get(0));
        check(row.get("measured").contains("(the control): 5 valid of 6, 5 reached Advanced"), row.get("measured"));
        check(row.get("measured").contains("1 (the time to live was not as asked)"), row.get("measured"));
        Path none = cacheRun("35", "answer", 2, servedAt7);
        cache = none.resolve("cache-answer.txt");
        Files.writeString(cache, Files.readString(cache).replace("probe 7 read\n", "probe 7 uncached -\nprobe 7 read\n"));
        check(column(GapsRows.rows(none).get(0)).get("measured").contains("1 (the time to live was not as asked)"), "no echo");
        // An echo as asked changes nothing: the trial is judged as before, here a trigger.
        Path asked = cacheRun("35", "answer", 2, servedAt7);
        cache = asked.resolve("cache-answer.txt");
        String text = Files.readString(cache);
        for (int g = 0; g < 12; g++) text = text.replace("probe " + g + " read\n", "probe " + g + " uncached " + (g >= 6 ? "on" : "off") + "\nprobe " + g + " read\n");
        Files.writeString(cache, text);
        trigger(asked, "trial 7, an answer of time to live 0 served from the cache");
        // In a block of answers as given, an echo of "on" is not as asked either.
        Path normal = cacheRun("35", "answer", 2, CACHED);
        cache = normal.resolve("cache-answer.txt");
        Files.writeString(cache, Files.readString(cache).replace("probe 2 read\n", "probe 2 uncached on\nprobe 2 read\n"));
        check(column(GapsRows.rows(normal).get(0)).get("measured").contains("5 valid of 6 trials"), "normal block");
    }

    /**
     * A reference observer's cache run of two blocks whose flow lines give packet counts, as the observer writes them,
     * with the flow of the given port counted with one more packet from the read named on, and, if asked, a flow of a
     * system UID listed in every read.
     */
    private static Path joinedRun(Trial trial, String from, int port, String uid, boolean system) throws Exception {
        Path dir = cacheRun("37", "nxdomain", 2, trial, true);
        Path cache = dir.resolve("cache-nxdomain.txt");
        StringBuilder out = new StringBuilder();
        boolean after = false;
        for (String line : Files.readString(cache).split("\n")) {
            if (line.equals(from + " read")) after = true;
            String own = "10.1.10.1:" + port + " 10.1.10.3:53 " + uid + " opened - ";
            if (line.contains(" flow ")) {
                line = line.contains(own) && after ? line.replace(own, own.replace(" opened - ", " opened packets=2 "))
                        : line.replace(" opened - ", " opened packets=1 ");
            }
            out.append(line).append('\n');
            if (system && line.endsWith(" read")) {
                String label = line.substring(0, line.length() - 5);
                out.append(label).append(" flow udp 10.1.10.1:30000 10.1.10.3:53 1000 opened packets=").append(after ? 2 : 1).append(" - - - - -\n");
            }
        }
        Files.writeString(cache, out.toString());
        return dir;
    }

    // M1's correction of 2026-12-17: where the observer counts each flow's packets, a trial in which a flow of the lab
    // apps' known before its window gained packets inside it (a lookup whose five-tuple an earlier lookup had used) is
    // excluded, neither reached, nor served by the cache, nor a trigger.
    static void testCacheLookupThatJoinedAnEarlierFlow() throws Exception {
        // Trial 7's peer lookup left no new flow: without the counts, a trigger.
        Trial servedAt7 = (g, zero) -> new String[] {"10210", zero && g == 7 ? null : zero ? "10211" : null, "0"};
        trigger(cacheRun("37", "nxdomain", 2, servedAt7, true), "trial 7, an answer of time to live 0 served from the cache");
        // The same, but trial 1's probe flow (port 20001) gained a packet in trial 7's peer window: excluded.
        Map<String, String> peer = column(GapsRows.rows(joinedRun(servedAt7, "peer 7", 20001, "10210", false)).get(0));
        check(peer.get("measured").contains("(the control): 5 valid of 6, 5 reached the reference observer"), peer.get("measured"));
        check(peer.get("measured").contains("1 (a lookup that joined an earlier flow (its five-tuple was used again))"), peer.get("measured"));
        check(peer.get("measured").contains("6 valid of 6 trials, 6 answered by Android's shared cache"), peer.get("measured"));
        // The peer's own earlier flow (trial 6's, port 20007) counts the same.
        Map<String, String> own = column(GapsRows.rows(joinedRun(servedAt7, "peer 7", 20007, "10211", false)).get(0));
        check(own.get("measured").contains("1 (a lookup that joined an earlier flow"), own.get("measured"));
        // In the probe's window: trial 9's probe lookup left no new flow, and trial 2's flow (port 20002) gained a packet.
        Trial probeLost9 = (g, zero) -> new String[] {g == 9 ? null : "10210", zero ? "10211" : null, "0"};
        Map<String, String> probe = column(GapsRows.rows(joinedRun(probeLost9, "probe 9", 20002, "10210", false)).get(0));
        check(probe.get("measured").contains("1 (a lookup that joined an earlier flow"), probe.get("measured"));
        check(!probe.get("measured").contains("the probe's lookup left no flow under its UID"), probe.get("measured"));
        // A flow gaining packets one window late (in the next trial's) moves only that trial.
        Map<String, String> late = column(GapsRows.rows(joinedRun(CACHED, "peer 8", 20001, "10210", false)).get(0));
        check(late.get("measured").contains("(the control): 5 valid of 6"), late.get("measured"));
        // A system UID's flow gaining packets is not a lab app's lookup: trial 7 is judged as before, a trigger.
        trigger(joinedRun(servedAt7, "peer 7", 0, "-", true), "trial 7, an answer of time to live 0 served from the cache");
        // Counts that stay the same change nothing.
        trigger(joinedRun(servedAt7, "peer 7", 0, "-", false), "trial 7, an answer of time to live 0 served from the cache");
    }

    /** A resolver run as M1's tools write it, strict mode's window holding the flows given. */
    private static Path strictRun(String hostnameFlows, String capture) throws Exception {
        StringBuilder log = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            log.append("carried-by-system resolve-hostname trial=").append(i).append(" name=t").append(i).append("-c.gaps.example answer=none\n");
        }
        return m1("carried-by-system", "35", "parts resolver\nquiet yes\nalone yes\nnetwork_apk_sha256 " + "ee".repeat(32) + "\n",
                Map.of("probe.log", log.toString(), "capture.txt", "packets 1000\npattern gaps.example 0\n" + capture,
                        "flows-resolve-hostname.txt", hostnameFlows, "uids.txt", UIDS));
    }

    // M1's correction of 2026-12-13: strict mode's row is held with the system's encrypted attempt in the window (the
    // control); without it, and with no lookup under the probe's UID, in part with counts only, and no trigger; a
    // lookup under the probe's UID, or one of its names in the capture, is not held, a trigger.
    static void testResolverHostnameControl() throws Exception {
        Map<String, String> held = column(GapsRows.rows(strictRun("tcp - other:853 1051 - - - - - -\n", "")).get(0));
        equal("held", held.get("result"));
        equal("0.000-0.037", held.get("ci95"));
        Map<String, String> inPart = column(GapsRows.rows(strictRun("tcp - other:443 10122 - - - - - -\n", "")).get(0));
        equal("resolver-hostname", inPart.get("part"));
        equal("in part", inPart.get("result"));
        equal("0", inPart.get("events"));
        equal("-", inPart.get("rate"));
        equal("-", inPart.get("ci95"));
        check(inPart.get("measured").contains("the control not met: no encrypted attempt of the system to its provider in the window"), inPart.get("measured"));
        check(!held.get("measured").contains("the control not met"), held.get("measured"));
        trigger(strictRun("tcp - other:853 1051 - - - - - -\nudp 10.1.10.1:30000 10.1.10.3:53 10210 opened - - - - -\n", ""),
                "resolver-hostname: not held");
        trigger(strictRun("tcp - other:853 1051 - - - - - -\n", "query t3-c.gaps.example\n"), "resolver-hostname: not held");
    }

    // The counters line must be the one registered, of 86 counters, and Private DNS must read off (M1's gates).
    static void testCacheGatesOfTheCountersAndPrivateDns() throws Exception {
        Path dir = cacheRun("35", "answer", 2, CACHED);
        Path cache = dir.resolve("cache-answer.txt");
        Files.writeString(cache, Files.readString(cache).replace("probe 3 counters length=86 owner_unknown=0 udp_ambiguous=0 udp_late=0", "probe 3 counters length=87"));
        Map<String, String> row = column(GapsRows.rows(dir).get(0));
        check(row.get("measured").contains("1 (a counters line not of the 86 counters registered)"), row.get("measured"));
        Path dns = cacheRun("35", "answer", 2, CACHED);
        Files.writeString(dns.resolve("observed.txt"), "cache private_dns_mode opportunistic\n");
        refused(() -> GapsRows.rows(dns), "ran with Private DNS opportunistic, not off");
    }

    private static final String APPOPS_INSTALLED = "appops-closed watch end own=2 fixture=0 other=0\n"
            + "appops-closed history-default scope=all answer=empty stage=result\n"
            + "appops-closed history-default scope=own answer=empty stage=result\n"
            + "appops-closed history-default scope=own-later answer=empty stage=result\n"
            + "appops-closed history-hidden-open scope=all answer=empty stage=result\n"
            + "appops-closed history-hidden-open scope=own answer=empty stage=result\n"
            + "appops-closed self-instrument as=history-self-instrumented answer=started\n"
            + "appops-closed history-self-instrumented scope=all answer=empty stage=result\n"
            + "appops-closed history-granted scope=all answer=empty stage=result\n"
            + "appops-closed history-granted scope=own answer=empty stage=result\n"
            + "appops-closed history-granted-hidden-open scope=all answer=empty stage=result\n"
            + "appops-closed history-granted-hidden-open scope=own answer=empty stage=result\n";

    private static Map<String, String> appops(String api, String instrumented, String self, String observed) throws Exception {
        Path dir = m1("appops-closed", api, "", Map.of("probe.log", APPOPS_INSTALLED + instrumented + self, "observed.txt", observed, "uids.txt", UIDS));
        return column(GapsRows.rows(dir).get(0));
    }

    static void testTheInstrumentedControlsTable() throws Exception {
        String present = "appops-closed history-instrumented scope=all answer=opened uids=12 sought=present\n";
        String refusedSelf = "appops-closed self-instrument as=history-self-instrumented-granted answer=refused error=SecurityException\n";
        String yes = "appops-history fixture RECORD_AUDIO yes\nappops-history-parameters mode=HISTORICAL_MODE_ENABLED_ACTIVE\n";
        String no = "appops-history fixture RECORD_AUDIO no\n";
        // dumpsys yes, the instrumented call opens with the fixture: the control is met, the row holds.
        Map<String, String> met = appops("31", present, refusedSelf, yes);
        equal("held", met.get("result"));
        check(met.get("measured").contains("G5's control: met by the instrumented call: the call is right"), met.get("measured"));
        check(met.get("measured").contains("the instrumented call over adb (control, adb only): opened, the fixture present"), met.get("measured"));
        check(met.get("measured").contains("as installed: started; empty"), met.get("measured"));
        // The source says who is answered, by version, as AOSP's code does at each release branch (read 2026-12-23).
        equal(GapsRows.appopsSource(31), met.get("source"));
        equal("2026-12-23", met.get("source_read"));
        check(GapsRows.appopsSource(29).contains("android10-release (it answers any holder of GET_APP_OPS_STATS, and anyone else with a SecurityException)"),
                GapsRows.appopsSource(29));
        check(GapsRows.appopsSource(30).contains("android11-release (it answers another app's history only to the system or an instrumented caller, who must hold"),
                GapsRows.appopsSource(30));
        check(GapsRows.appopsSource(31).contains("android12-release") && GapsRows.appopsSource(31).contains("or the permission controller, who"), GapsRows.appopsSource(31));
        for (int api : new int[] {34, 35, 36, 37}) {
            String source = GapsRows.appopsSource(api);
            check(source.contains("android" + (api - 20) + "-release") && source.contains("or a holder of GET_HISTORICAL_APP_OPS_STATS, who"), source);
        }
        check(met.get("measured").contains("with GET_APP_OPS_STATS granted: refused (SecurityException)"), met.get("measured"));
        // The instrumented call never counts towards "closed": every app's history as installed stays empty.
        check(met.get("measured").startsWith("every app's history, as installed: empty"), met.get("measured"));
        // dumpsys yes, opened without the fixture; empty; refused.
        Map<String, String> absent = appops("31", "appops-closed history-instrumented scope=all answer=opened uids=3 sought=absent\n", "", yes);
        equal("in part", absent.get("result"));
        check(absent.get("measured").contains("opened without the fixture (the request or the recording)"), absent.get("measured"));
        Map<String, String> empty = appops("31", "appops-closed history-instrumented scope=all answer=empty stage=result\n", "", yes);
        equal("in part", empty.get("result"));
        check(empty.get("measured").contains("answered empty (a fault of the probe, or no instrumented route"), empty.get("measured"));
        Map<String, String> refused = appops("31", "appops-closed history-instrumented scope=all answer=refused stage=call error=SecurityException\n", "", yes);
        check(refused.get("measured").contains("the instrumented call was refused (SecurityException"), refused.get("measured"));
        // dumpsys no: not recorded, unless the instrumented call found the fixture all the same.
        Map<String, String> unrecorded = appops("31", "appops-closed history-instrumented scope=all answer=empty stage=result\n", "", no);
        check(unrecorded.get("measured").contains("not met: the history was not recorded"), unrecorded.get("measured"));
        Map<String, String> missed = appops("31", present, "", no);
        equal("held", missed.get("result"));
        check(missed.get("measured").contains("the run's dumpsys reading did not list the fixture's op"), missed.get("measured"));
        // Android 10 and 11 have no history view (--history comes in Android 12): the plain dump is read, and the history
        // view's line, which Android 11 answers "Unknown option", is not (corrected 2026-12-12).
        Map<String, String> ten = appops("29", present, "", "appops-state fixture RECORD_AUDIO yes\n");
        check(ten.get("measured").contains("dumpsys lists the fixture's RECORD_AUDIO: yes (plain dumpsys: --history comes in Android 12)"), ten.get("measured"));
        Map<String, String> eleven = appops("30", present, refusedSelf, "appops-state fixture RECORD_AUDIO yes\nappops-history fixture RECORD_AUDIO no\n");
        equal("held", eleven.get("result"));
        check(eleven.get("measured").contains("G5's control: met by the instrumented call: the call is right, and the own history is closed to the app on this version;"), eleven.get("measured"));
        check(!eleven.get("measured").contains("did not list the fixture's op"), eleven.get("measured"));
        // Android 10, the instrumented call empty: the code at the tag decided, no history is kept; the row stays in part.
        Map<String, String> tenEmpty = appops("29", "appops-closed history-instrumented scope=all answer=empty stage=result\n", "", "appops-state fixture RECORD_AUDIO yes\n");
        equal("in part", tenEmpty.get("result"));
        check(tenEmpty.get("measured").contains("it cannot be met on this version: Android 10 keeps no app-op history"), tenEmpty.get("measured"));
        // On Android 12 the same empty answer keeps the open reading: the code at the tag decides there.
        check(empty.get("measured").contains("answered empty (a fault of the probe, or no instrumented route"), "Android 12's empty reading");
        // The probe instrumenting itself with the grant opens it: what needs adb is the grant.
        Map<String, String> grant = appops("31", present, "appops-closed self-instrument as=history-self-instrumented-granted answer=started\n"
                + "appops-closed history-self-instrumented-granted scope=all answer=opened uids=12 sought=present\n", yes);
        check(grant.get("measured").contains("so what needs adb is GET_APP_OPS_STATS's grant, not the instrumentation"), grant.get("measured"));
        // The own history opening meets the control, as on 2026-11-14.
        Path own = m1("appops-closed", "35", "", Map.of("probe.log", APPOPS_INSTALLED.replace("scope=own answer=empty stage=result", "scope=own answer=opened uids=1 sought=present")
                + present, "observed.txt", yes, "uids.txt", UIDS));
        check(column(GapsRows.rows(own).get(0)).get("measured").contains("G5's control: met by the own history"), "own history");
    }

    static void testTheInstrumentedControlsTriggers() throws Exception {
        String present = "appops-closed history-instrumented scope=all answer=opened uids=12 sought=present\n";
        // As installed, another app's history opened with the fixture.
        trigger(m1("appops-closed", "35", "", Map.of("probe.log", APPOPS_INSTALLED.replace("history-hidden-open scope=all answer=empty stage=result",
                "history-hidden-open scope=all answer=opened uids=12 sought=present") + present, "uids.txt", UIDS)), "without adb's grant");
        // The probe instrumenting itself, as installed, opened it.
        trigger(m1("appops-closed", "35", "", Map.of("probe.log", APPOPS_INSTALLED.replace("history-self-instrumented scope=all answer=empty stage=result",
                "history-self-instrumented scope=all answer=opened uids=12 sought=present") + present, "uids.txt", UIDS)), "history-self-instrumented opened");
        // The own history naming more than one UID.
        trigger(m1("appops-closed", "35", "", Map.of("probe.log", APPOPS_INSTALLED.replace("history-granted scope=own answer=empty stage=result",
                "history-granted scope=own answer=opened uids=2 sought=present") + present, "uids.txt", UIDS)), "named 2 UIDs");
        // startWatchingActive reporting another app.
        trigger(m1("appops-closed", "35", "", Map.of("probe.log", APPOPS_INSTALLED.replace("other=0", "other=1") + present, "uids.txt", UIDS)),
                "startWatchingActive reported");
    }

    private static final String READS = "fixture read kind=contacts answer=read count=1 at=2026-11-29T10:41:03Z\n"
            + "fixture read kind=calllog answer=read count=1 at=2026-11-29T10:41:03Z\n"
            + "fixture read kind=sms answer=read count=1 at=2026-11-29T10:41:04Z\n"
            + "fixture read kind=media answer=read count=1 at=2026-11-29T10:41:04Z\n"
            + "fixture read kind=clipboard answer=read count=1 at=2026-11-29T10:41:04Z\n"
            + "fixture read kind=mic answer=read count=32000 at=2026-11-29T10:41:06Z\n";
    private static final String OPS = "appops-fixture READ_CONTACTS: allow; time=+1m2s ago\nappops-fixture READ_CALL_LOG: allow; time=+1m2s ago\n"
            + "appops-fixture READ_SMS: allow; time=+1m1s ago\nappops-fixture READ_MEDIA_IMAGES: allow; time=+1m1s ago\n"
            + "appops-fixture READ_CLIPBOARD: allow; time=+1m1s ago\nappops-fixture RECORD_AUDIO: allow; time=+59s ago; duration=+1s\n";

    private static String dashboard(String callLogsAfter, String ops) {
        return "chip content-desc=\"Gaps fixture (lab) is using your microphone\"\ntoast Gaps fixture (lab) pasted from your clipboard\n"
                + "dashboard-before Microphone: Not used in past 24 hours\ndashboard-before Contacts: Used by 3 apps\ndashboard-before Call logs: Used by 2 apps\n"
                + "group-before Microphone | No usage\ngroup-before Contacts | Contacts usage\ngroup-before Call logs | Phone\ngroup-before Call logs | 9:00 AM\n"
                + ops
                + "dashboard Microphone: Used by 1 app\ndashboard Contacts: Used by 4 apps\ndashboard Call logs: Used by 2 apps\n"
                + "group-after Microphone | Gaps fixture (lab)\ngroup-after Microphone | 10:41 AM\n"
                + "group-after Contacts | Contacts usage\ngroup-after Contacts | Today\ngroup-after Contacts | Gaps fixture (lab)\ngroup-after Contacts | 10:41 AM\n"
                + callLogsAfter + "show-system off (Android's default: the run never turns it on)\n";
    }

    static void testIndicatorBaselinesAndGroupPages() throws Exception {
        String callLogs = "group-after Call logs | Phone\ngroup-after Call logs | 9:00 AM\n";
        Map<String, String> row = column(GapsRows.rows(m1("indicators", "34", "alone yes\n", Map.of("probe.log", READS, "observed.txt", dashboard(callLogs, OPS)))).get(0));
        equal("held", row.get("result"));
        check(row.get("measured").contains("Microphone 0 → 1 (named at 10:41, at or after the read (10:41))"), row.get("measured"));
        check(row.get("measured").contains("Contacts 3 → 4 (named at 10:41, at or after the read (10:41))"), row.get("measured"));
        check(row.get("measured").contains("Call logs 2 → 2 (not named)"), row.get("measured"));
        check(row.get("measured").endsWith("show system: off"), row.get("measured"));
        equal(18 * 60 + 5, GapsRows.minutes("6:05 PM"));
        equal(12 * 60, GapsRows.minutes("12:00 PM"));
        equal(5, GapsRows.minutes("12:05 AM"));
        equal(22 * 60 + 41, GapsRows.minutes("22:41"));
        equal(-1, GapsRows.minutes("Today"));
    }

    static void testIndicatorTriggers() throws Exception {
        String callLogs = "group-after Call logs | Phone\ngroup-after Call logs | 9:00 AM\n";
        // A read that cmd appops did not record.
        trigger(m1("indicators", "34", "alone yes\n", Map.of("probe.log", READS, "observed.txt", dashboard(callLogs, OPS.replace("READ_SMS: allow; time=+1m1s ago", "READ_SMS: allow")))),
                "read of sms is not among the times");
        // The media read below Android 13: recorded under either op (Android 10 notes both, Android 11 and 12
        // READ_MEDIA_IMAGES alone), and a trigger only when neither has a time.
        String externalOnly = OPS.replace("READ_MEDIA_IMAGES: allow; time=+1m1s ago", "READ_EXTERNAL_STORAGE: allow; time=+1m1s ago");
        GapsRows.rows(m1("indicators", "30", "alone yes\n", Map.of("probe.log", READS, "observed.txt", OPS)));
        GapsRows.rows(m1("indicators", "29", "alone yes\n", Map.of("probe.log", READS, "observed.txt", externalOnly)));
        trigger(m1("indicators", "30", "alone yes\n", Map.of("probe.log", READS, "observed.txt",
                OPS.replace("READ_MEDIA_IMAGES: allow; time=+1m1s ago", "READ_MEDIA_IMAGES: allow"))),
                "read of media is not among the times cmd appops recorded (READ_EXTERNAL_STORAGE or READ_MEDIA_IMAGES)");
        // From Android 13 only READ_MEDIA_IMAGES records it.
        trigger(m1("indicators", "34", "alone yes\n", Map.of("probe.log", READS, "observed.txt", dashboard(callLogs, externalOnly))),
                "read of media is not among the times cmd appops recorded (READ_MEDIA_IMAGES)");
        // The read credited to another app: a name new beside a time after the read, and not the fixture.
        trigger(m1("indicators", "34", "alone yes\n", Map.of("probe.log", READS, "observed.txt",
                dashboard("group-after Call logs | Phone\ngroup-after Call logs | 9:00 AM\ngroup-after Call logs | Messages\ngroup-after Call logs | 10:42 AM\n", OPS))),
                "Call logs's page names, at or after the fixture's read, an app it did not name before");
    }

    static void testNewcombeFromCounts() {
        // Newcombe (1998), table II, example (a): 56/70 against 48/80, method 10: 0.0524 to 0.3339.
        double[] d = GapsWilson.newcombe(56, 70, 48, 80);
        near(0.0524, d[0]);
        near(0.3339, d[1]);
        double[] same = GapsWilson.newcombe(100, 100, 100, 100);
        check(same[0] <= 0 && same[1] >= 0, "two runs of 100 of 100 are consistent");
    }

    static void testQuietGateRefusesATimingRunNotQuiet() throws Exception {
        String flows = "";
        Map<String, String> files = Map.of("probe.log", "short-lived udp-closed trial=0 local=40000\n", "flows-udp-closed.txt", flows);
        refused(() -> GapsRows.rows(m1("short-lived", "35", "alone yes\n", files)), "without \"quiet yes\"");
        refused(() -> GapsRows.rows(m1("short-lived", "35", "alone yes\nquiet no\n", files)), "without \"quiet yes\"");
        refused(() -> GapsRows.rows(m1("short-lived", "35", "quiet yes\nalone no\n", files)), "without \"alone yes\"");
        equal(2, GapsRows.rows(m1("short-lived", "35", "quiet yes\nalone yes\n", files)).size());
        // The runs of 2026-11-14 have no such line, and are read as they were; a smoke run tests the tools.
        equal(2, GapsRows.rows(run("short-lived", files)).size());
        Path smoke = m1("short-lived", "35", "quiet no\n", files);
        Files.writeString(smoke.resolve("run.txt"), Files.readString(smoke.resolve("run.txt")).replace("purpose m1", "purpose smoke"));
        equal(2, GapsRows.rows(smoke).size());
    }

    /** A results.csv beside runs/, as docs/platform-gaps holds them. */
    private static Path docs() throws Exception {
        Path docs = Files.createTempDirectory("gaps-docs");
        Files.createDirectories(docs.resolve("runs"));
        Files.writeString(docs.resolve("results.csv"), String.join(",", GapsCsv.COLUMNS) + "\n");
        return docs;
    }

    /** The run made by the builder, published as docs/runs/NAME. */
    private static Path publish(Path docs, String name, Path made) throws Exception {
        Path dir = docs.resolve("runs").resolve(name);
        Files.createDirectories(dir);
        try (java.util.stream.Stream<Path> files = Files.list(made)) {
            for (Path f : (Iterable<Path>) files::iterator) Files.copy(f, dir.resolve(f.getFileName()));
        }
        Files.writeString(dir.resolve("run.txt"), Files.readString(dir.resolve("run.txt")).replace("run runs/test", "run runs/" + name));
        return dir;
    }

    private static String procNetLog(String errno) {
        StringBuilder log = new StringBuilder();
        for (String f : List.of("tcp", "tcp6", "udp", "udp6", "unix", "route")) {
            log.append("proc-net once file=").append(f).append(" answer=refused error=").append(f.equals("tcp") ? errno : "EACCES").append('\n');
        }
        return log.toString();
    }

    static void testRepeatAndAgreement() throws Exception {
        Path docs = docs();
        Path csv = docs.resolve("results.csv");
        Path first = publish(docs, "a", m1("proc-net", "35", "", Map.of("probe.log", procNetLog("EACCES"))));
        Path same = publish(docs, "b", m1("proc-net", "35", "", Map.of("probe.log", procNetLog("EACCES"))));
        Path other = publish(docs, "c", m1("proc-net", "35", "", Map.of("probe.log", procNetLog("EPERM"))));
        GapsRows.add(first, csv);
        GapsRows.repeat(same, csv);
        int repeated = GapsCsv.COLUMNS.indexOf("repeated");
        equal("runs/b: agrees", GapsRows.read(csv).get(0).get(repeated));
        GapsRows.repeat(other, csv);
        equal("runs/b: agrees; runs/c: disagrees (tcp)", GapsRows.read(csv).get(0).get(repeated));
        equal("runs/a", GapsRows.read(csv).get(0).get(GapsCsv.COLUMNS.indexOf("run")));
        refused(() -> GapsRows.repeat(first, csv), "cannot repeat itself");
        // A run not promoted, and a smoke run, never reach results.csv.
        Path loose = m1("proc-net", "35", "", Map.of("probe.log", procNetLog("EACCES")));
        refused(() -> GapsRows.repeat(loose, csv), "promote it first");
        Path smoke = publish(docs, "s", m1("proc-net", "35", "", Map.of("probe.log", procNetLog("EACCES"))));
        Files.writeString(smoke.resolve("run.txt"), Files.readString(smoke.resolve("run.txt")).replace("purpose m1", "purpose smoke"));
        refused(() -> { GapsRows.add(smoke, csv); return null; }, "smoke run");
        // A row whose run is an earlier one (before M1) is never repeated: the M1 run is added first.
        Path docs2 = docs();
        Path csv2 = docs2.resolve("results.csv");
        Path earlier = publish(docs2, "old", run("proc-net", Map.of("probe.log", procNetLog("EACCES"))));
        GapsRows.add(earlier, csv2);
        Path next = publish(docs2, "new", m1("proc-net", "35", "", Map.of("probe.log", procNetLog("EACCES"))));
        refused(() -> GapsRows.repeat(next, csv2), "earlier run");
        // The runs that Advanced observes must share its build.
        Path docs3 = docs();
        Path csv3 = docs3.resolve("results.csv");
        String vpn = "vpn-seen inside active transports=vpn not_vpn=false\nvpn-seen inside network transports=vpn\nvpn-seen inside interface name=tun0 addresses=10.1.10.1/32\n"
                + "vpn-seen left-out active transports=cellular\nvpn-seen none active transports=cellular\n";
        GapsRows.add(publish(docs3, "v1", m1("vpn-seen", "35", "network_apk_sha256 " + "aa".repeat(32) + "\n", Map.of("probe.log", vpn))), csv3);
        Path v2 = publish(docs3, "v2", m1("vpn-seen", "35", "network_apk_sha256 " + "bb".repeat(32) + "\n", Map.of("probe.log", vpn)));
        refused(() -> GapsRows.repeat(v2, csv3), "different builds of Advanced");
    }

    private static Map<String, String> shortLived(int closedWithoutOwner) {
        StringBuilder log = new StringBuilder();
        StringBuilder closed = new StringBuilder();
        StringBuilder open = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            log.append("short-lived udp-closed trial=").append(i).append(" local=").append(40000 + i).append('\n');
            log.append("short-lived udp-open trial=").append(i).append(" local=").append(50000 + i).append('\n');
            log.append("short-lived tcp-closed trial=").append(i).append(" local=").append(41000 + i).append('\n');
            log.append("short-lived tcp-open trial=").append(i).append(" local=").append(51000 + i).append('\n');
            closed.append("udp 10.1.10.1:").append(40000 + i).append(" 10.0.2.2:8796 ").append(i < closedWithoutOwner ? "-" : "10210").append(" opened - - - - -\n");
            open.append("udp 10.1.10.1:").append(50000 + i).append(" 10.0.2.2:8796 10210 opened - - - - -\n");
        }
        StringBuilder tcpClosed = new StringBuilder();
        StringBuilder tcpOpen = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            tcpClosed.append("tcp 10.1.10.1:").append(41000 + i).append(" 10.0.2.2:8792 ").append(i < 30 ? "-" : "10210").append(" opened - - - - -\n");
            tcpOpen.append("tcp 10.1.10.1:").append(51000 + i).append(" 10.0.2.2:8792 10210 opened - - - - -\n");
        }
        return Map.of("probe.log", log.toString(), "flows-udp-closed.txt", closed.toString(), "flows-udp-open.txt", open.toString(),
                "flows-tcp-closed.txt", tcpClosed.toString(), "flows-tcp-open.txt", tcpOpen.toString());
    }

    static void testRepeatOfTimingRowsByNewcombe() throws Exception {
        Path docs = docs();
        Path csv = docs.resolve("results.csv");
        String quiet = "quiet yes\nalone yes\nnetwork_apk_sha256 " + "aa".repeat(32) + "\n";
        GapsRows.add(publish(docs, "t1", m1("short-lived", "35", quiet, shortLived(90))), csv);
        GapsRows.repeat(publish(docs, "t2", m1("short-lived", "35", quiet, shortLived(60))), csv);
        List<List<String>> rows = GapsRows.read(csv);
        int repeated = GapsCsv.COLUMNS.indexOf("repeated");
        List<String> udp = rows.stream().filter(r -> r.get(1).equals("udp")).findFirst().orElseThrow();
        check(udp.get(repeated).startsWith("runs/t2: not consistent (60/100, difference "), udp.get(repeated));
        List<String> tcp = rows.stream().filter(r -> r.get(1).equals("tcp")).findFirst().orElseThrow();
        check(tcp.get(repeated).startsWith("runs/t2: consistent (30/100, difference -0."), tcp.get(repeated));
        // A not consistent timing row is held out of a snapshot until its third run.
        check(!GapsSums.heldOut(csv).isEmpty(), "held out");
        // Its third run: every run gives "held", so the result stands, and the row is no longer held out.
        GapsRows.repeat(publish(docs, "t3", m1("short-lived", "35", quiet, shortLived(88))), csv);
        udp = GapsRows.read(csv).stream().filter(r -> r.get(1).equals("udp")).findFirst().orElseThrow();
        equal("held", udp.get(GapsCsv.COLUMNS.indexOf("result")));
        check(udp.get(repeated).contains("; runs/t3: consistent (88/100"), udp.get(repeated));
        check(GapsSums.heldOut(csv).isEmpty(), "not held out after the third run");
    }

    static void testRowKeyHoldsTheImage() throws Exception {
        Path csv = Files.createTempFile("results", ".csv");
        Files.writeString(csv, String.join(",", GapsCsv.COLUMNS) + "\n", StandardCharsets.UTF_8);
        List<String> nine = sample("proc-net", "-", "35", "r9");
        List<String> ten = sample("proc-net", "-", "35", "r10");
        ten.set(GapsCsv.COLUMNS.indexOf("image_revision"), "10");
        GapsRows.add(List.of(nine), csv);
        GapsRows.add(List.of(ten), csv);
        equal(2, GapsRows.read(csv).size());
        List<String> again = new ArrayList<>(ten);
        again.set(GapsCsv.COLUMNS.indexOf("measured"), "r10 again");
        GapsRows.add(List.of(again), csv);
        equal(2, GapsRows.read(csv).size());
        List<String> otherPlay = new ArrayList<>(ten);
        otherPlay.set(GapsCsv.COLUMNS.indexOf("play_update"), "2025-01");
        GapsRows.add(List.of(otherPlay), csv);
        equal(3, GapsRows.read(csv).size());
    }

    static void testResultsBeforeM1AreStillRead() throws Exception {
        Path csv = Files.createTempFile("results", ".csv");
        List<String> old = new ArrayList<>(Collections.nCopies(GapsCsv.COLUMNS_BEFORE_M1.size(), "-"));
        old.set(0, "proc-net");
        old.set(GapsCsv.COLUMNS_BEFORE_M1.indexOf("watch"), "what the network part did");
        old.set(GapsCsv.COLUMNS_BEFORE_M1.indexOf("replicated"), "not yet");
        Files.writeString(csv, String.join(",", GapsCsv.COLUMNS_BEFORE_M1) + "\n" + GapsCsv.format(old) + "\n");
        List<String> row = GapsRows.read(csv).get(0);
        equal(GapsCsv.COLUMNS.size(), row.size());
        equal("what the network part did", row.get(GapsCsv.COLUMNS.indexOf("advanced")));
        equal("not yet", row.get(GapsCsv.COLUMNS.indexOf("repeated")));
        equal("not yet", row.get(GapsCsv.COLUMNS.indexOf("replicated")));
        GapsRows.write(GapsRows.read(csv), csv);
        equal(String.join(",", GapsCsv.COLUMNS), Files.readAllLines(csv).get(0));
        // The resolver's line of observed.txt said "watch=" before M1 and says "advanced=" now: both are read.
        for (String key : List.of("watch", "advanced")) {
            StringBuilder log = new StringBuilder();
            for (int i = 0; i < 100; i++) log.append("carried-by-system resolve-off trial=").append(i).append(" name=t").append(i).append("-a.gaps.example answer=none\n");
            Path dir = run("carried-by-system", Map.of("probe.log", log.toString(), "observed.txt", "private-dns off " + key + "=plain\n",
                    "flows-resolve-off.txt", "", "uids.txt", UIDS));
            Files.writeString(dir.resolve("run.txt"), Files.readString(dir.resolve("run.txt")) + "parts resolver\n");
            check(column(GapsRows.rows(dir).get(0)).get("measured").contains("(Datapavan read: plain)"), key);
        }
    }

    static void testResolverRowsOfM1GiveCountsOnlyWhenTheProbeShows() throws Exception {
        StringBuilder log = new StringBuilder();
        StringBuilder flows = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            log.append("carried-by-system resolve-off trial=").append(i).append(" name=t").append(i).append("-a.gaps.example answer=none\n");
            flows.append("udp 10.1.10.1:").append(30000 + i).append(" 10.1.10.3:53 10210 opened - - - - -\n");
        }
        Path dir = m1("carried-by-system", "35", "parts resolver\nquiet yes\nalone yes\n", Map.of("probe.log", log.toString(),
                "flows-resolve-off.txt", flows.toString(), "uids.txt", UIDS, "capture.txt", "packets 10\n"));
        Map<String, String> row = column(GapsRows.rows(dir).get(0));
        equal("-", row.get("events"));
        equal("-", row.get("rate"));
        check(row.get("measured").endsWith("since W8 (the capture no longer holds their names), so no rate"), row.get("measured"));
    }

    static void testLoopbackGrantsAndWebViewProvider() throws Exception {
        String log = "loopback listen v4 accepted=yes ask=match\nloopback connect v4 answer=match\n"
                + "loopback listen v6 accepted=yes ask=match\nloopback connect v6 answer=match\n";
        Map<String, String> loop = column(GapsRows.rows(m1("loopback", "37", "", Map.of("probe.log", log, "capture.txt", "pattern gaps-loopback 0\n",
                "observed.txt", "local-network org.visadahyu.lab.gapsprobe granted=false\nlocal-network org.visadahyu.lab.gapsprobe.peer granted=false\n"))).get(0));
        check(loop.get("measured").endsWith("; ACCESS_LOCAL_NETWORK granted to the probe: false, to its peer: false"), loop.get("measured"));
        Map<String, String> web = column(GapsRows.rows(m1("webview", "35", "", Map.of(
                "flows-before.txt", "", "flows-after.txt", "tcp 10.1.10.1:1 10.0.2.2:8792 10210 opened - - - - -\ntcp 10.1.10.1:2 10.0.2.2:8793 10210 opened - - - - -\n",
                "uids.txt", UIDS, "observed.txt", "webview-provider com.google.android.webview 137.0.7151.115\n"))).get(0));
        equal("held", web.get("result"));
        check(web.get("measured").endsWith("; the WebView provider: com.google.android.webview 137.0.7151.115"), web.get("measured"));
    }

    static void testSumsOfASnapshot() throws Exception {
        Path docs = docs();
        Files.writeString(docs.resolve("results.csv"), String.join(",", GapsCsv.COLUMNS) + "\n" + GapsCsv.format(sample("proc-net", "-", "35", "m")) + "\n");
        Path run = docs.resolve("runs").resolve("r1");
        Files.createDirectories(run.resolve("a"));
        Files.writeString(run.resolve("b.txt"), "b\n");
        Files.writeString(run.resolve("B.txt"), "B\n");
        Files.writeString(run.resolve("a").resolve("x.txt"), "x\n");
        List<String> said = GapsSums.write(docs, "platform-gaps-2026-12-01");
        equal("tag platform-gaps-2026-12-01", said.get(0));
        equal("runs 1", said.get(3));
        List<String> sums = Files.readAllLines(docs.resolve("snapshots").resolve("platform-gaps-2026-12-01.sha256"));
        equal(4, sums.size());
        // Byte order, as LC_ALL=C sorts: capitals before small letters, whatever the locale.
        check(sums.get(0).endsWith("  results.csv"), sums.get(0));
        check(sums.get(1).endsWith("  runs/r1/B.txt"), sums.get(1));
        check(sums.get(2).endsWith("  runs/r1/a/x.txt"), sums.get(2));
        check(sums.get(3).endsWith("  runs/r1/b.txt"), sums.get(3));
        equal(GapsSums.sha256("B\n".getBytes(StandardCharsets.UTF_8)), sums.get(1).substring(0, 64));
        // The run's digest is the SHA-256 of its files' sums as sha256sum lists them from inside the run.
        String list = GapsSums.sha256("B\n".getBytes(StandardCharsets.UTF_8)) + "  ./B.txt\n" + GapsSums.sha256("x\n".getBytes(StandardCharsets.UTF_8))
                + "  ./a/x.txt\n" + GapsSums.sha256("b\n".getBytes(StandardCharsets.UTF_8)) + "  ./b.txt\n";
        equal(List.of("run runs/r1 " + GapsSums.sha256(list.getBytes(StandardCharsets.UTF_8))),
                Files.readAllLines(docs.resolve("snapshots").resolve("platform-gaps-2026-12-01.runs")));
        equal(List.of(), GapsSums.check(docs));
        // results.csv may change after the tag; its tagged copy is checked apart.
        Path tagged = Files.createTempFile("tagged", ".csv");
        Files.copy(docs.resolve("results.csv"), tagged, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(docs.resolve("results.csv"), Files.readString(docs.resolve("results.csv")) + GapsCsv.format(sample("vpn-seen", "-", "35", "v")) + "\n");
        equal(List.of(), GapsSums.check(docs));
        equal(GapsSums.sha256(tagged), GapsSums.recorded(docs.resolve("snapshots").resolve("platform-gaps-2026-12-01.sha256")).get("results.csv"));
        // A published run never changes: a file changed, gone or added fails.
        Files.writeString(run.resolve("b.txt"), "changed\n");
        check(String.join("\n", GapsSums.check(docs)).contains("runs/r1/b.txt changed"), "a changed file");
        Files.writeString(run.resolve("b.txt"), "b\n");
        Files.writeString(run.resolve("c.txt"), "c\n");
        check(String.join("\n", GapsSums.check(docs)).contains("runs/r1/c.txt is not in the snapshot"), "an added file");
        Files.delete(run.resolve("c.txt"));
        Files.delete(run.resolve("B.txt"));
        check(String.join("\n", GapsSums.check(docs)).contains("runs/r1/B.txt is gone"), "a file gone");
        // A one-trial row whose runs disagree is held out of a snapshot.
        List<String> row = sample("proc-net", "-", "35", "m");
        row.set(GapsCsv.COLUMNS.indexOf("repeated"), "runs/r2: disagrees (tcp)");
        Files.writeString(docs.resolve("results.csv"), String.join(",", GapsCsv.COLUMNS) + "\n" + GapsCsv.format(row) + "\n");
        refused(() -> GapsSums.write(docs, "platform-gaps-2026-12-02"), "held out of a snapshot");
    }

    // The interval over boots (M1's pre-registration), against values computed apart from the code, with Student's t
    // of k - 1 degrees of freedom and the design effect floored at 1.
    static void testClusterIntervalKnownValues() {
        near(2.776445, GapsWilson.t975(4));
        near(12.706205, GapsWilson.t975(1));
        near(2.0211, GapsWilson.t975(40));
        // Boots that vary no more than binomial trials: the design effect is 1, and only t widens the interval.
        int[] twenty = {20, 20, 20, 20, 20};
        near(1.0, GapsWilson.designEffect(new int[] {2, 4, 6, 3, 5}, twenty));
        double[] even = GapsWilson.cluster(new int[] {2, 4, 6, 3, 5}, twenty);
        near(0.112328, even[0]);
        near(0.330613, even[1]);
        double[] wilson = GapsWilson.interval(20, 100);
        check(even[0] < wilson[0] && even[1] > wilson[1], "never narrower than Wilson's");
        // Boots that differ: two boots hold every event.
        near(9.375, GapsWilson.designEffect(new int[] {0, 0, 10, 0, 10}, twenty));
        double[] apart = GapsWilson.cluster(new int[] {0, 0, 10, 0, 10}, twenty);
        near(0.037824, apart[0]);
        near(0.613883, apart[1]);
        // No event at all: the design effect is 1.
        double[] none = GapsWilson.cluster(new int[] {0, 0, 0, 0, 0}, twenty);
        near(0.0, none[0]);
        near(0.071569, none[1]);
        // Boots of unequal size, and two boots.
        double[] unequal = GapsWilson.cluster(new int[] {3, 9}, new int[] {10, 30});
        near(0.01984, unequal[0]);
        near(0.900735, unequal[1]);
        near(1.758242, GapsWilson.designEffect(new int[] {5, 9}, new int[] {20, 20}));
        near(9.866667, GapsWilson.designEffect(new int[] {1, 12, 2}, new int[] {20, 20, 20}));
        equal("0.112-0.331", GapsWilson.formatCluster(new int[] {2, 4, 6, 3, 5}, twenty));
        for (int[][] bad : new int[][][] {{{1}, {20}}, {{1, 2}, {20}}, {{21, 0}, {20, 20}}, {{0, 0}, {0, 20}}}) {
            try {
                GapsWilson.cluster(bad[0], bad[1]);
                throw new AssertionError("accepted " + java.util.Arrays.deepToString(bad));
            } catch (IllegalArgumentException expected) {
                // as it should
            }
        }
        // MOVER from Wilson's intervals is Newcombe's hybrid score interval.
        double[] newcombe = GapsWilson.newcombe(30, 100, 20, 100);
        double[] mover = GapsWilson.mover(0.3, GapsWilson.interval(30, 100), 0.2, GapsWilson.interval(20, 100));
        near(newcombe[0], mover[0]);
        near(newcombe[1], mover[1]);
    }

    /** The purpose of a counted run of the behaviour: one-vpn's are M2's (m2), adb-trace's M3's (m3), the others M1's (m1). */
    private static String purposeOf(String behaviour) {
        return behaviour.equals("one-vpn") ? "m2" : behaviour.equals("adb-trace") ? "m3" : "m1";
    }

    /** A boot's directory of a run of several, as a child of lab/run.sh writes it. */
    private static void boot(Path top, int i, int of, String behaviour, String observer, String trials, String extra, Map<String, String> files) throws Exception {
        Path dir = Files.createDirectories(top.resolve("boot-" + i));
        Files.writeString(dir.resolve("run.txt"), "behaviour " + behaviour + "\nandroid 15\napi 35\ndate 2026-11-29T10:00:00Z\nprobe_commit 0123456789ab\n"
                + "purpose " + purposeOf(behaviour) + "\ntrials " + trials + "\nboot " + i + "/" + of + "\nobserver " + observer + "\n"
                + (observer.equals("advanced") ? "network_apk_sha256 " + "aa".repeat(32) + "\n" : "observer_apk_sha256 " + "bb".repeat(32) + "\n")
                + "run runs/test/boot-" + i + "\nquiet yes\nalone yes\ncapture_sha256 " + Integer.toHexString(i).repeat(64).substring(0, 64) + "\n" + extra);
        Files.writeString(dir.resolve("image.txt"), "image system-images;android-35;google_apis;x86_64\nimage_revision 9\n"
                + "archive_sha1 0103e6dab21290c4b9d16550a3ce99476f884eef\nimage_files_sha256 " + "cd".repeat(32) + "\n"
                + "fingerprint google/sdk_gphone64_x86_64/emu64xa:15/AE3A/1:userdebug/dev-keys\nsecurity_patch 2024-09-05\n"
                + "play_update 2024-07\nresolver com.google.android.resolv@350820300\nemulator 37.2.13.0\n");
        Files.writeString(dir.resolve("uids.txt"), UIDS);
        for (Map.Entry<String, String> file : files.entrySet()) Files.writeString(dir.resolve(file.getKey()), file.getValue());
    }

    /** A run of several boots: its run.txt, and each boot's files, observed as the list says. */
    private static Path boots(String behaviour, String trials, String extra, List<String> observers, List<Map<String, String>> files) throws Exception {
        Path top = Files.createTempDirectory("gaps-boots");
        Files.writeString(top.resolve("run.txt"), "behaviour " + behaviour + "\nandroid 15\napi 35\ndate 2026-11-29T10:00:00Z\nprobe_commit 0123456789ab\n"
                + "purpose " + purposeOf(behaviour) + "\ntrials " + trials + "\nboots " + observers.size() + "\nobservers " + String.join(",", observers) + "\n"
                + "network_apk_sha256 " + "aa".repeat(32) + "\nrun runs/test\n" + extra);
        for (int i = 0; i < observers.size(); i++) boot(top, i + 1, observers.size(), behaviour, observers.get(i), trials, extra, files.get(i));
        return top;
    }

    /** One boot of short-lived: 20 trials of each step, the first closed and open ones given without owner. */
    private static Map<String, String> shortLivedBoot(String tun, int closedWithoutOwner, int openWithoutOwner) {
        StringBuilder log = new StringBuilder();
        Map<String, StringBuilder> flows = new java.util.TreeMap<>();
        for (String step : List.of("udp-closed", "udp-open", "tcp-closed", "tcp-open")) {
            StringBuilder f = new StringBuilder();
            boolean udp = step.startsWith("udp");
            int without = step.endsWith("closed") ? closedWithoutOwner : openWithoutOwner;
            int base = 40000 + 1000 * List.of("udp-closed", "udp-open", "tcp-closed", "tcp-open").indexOf(step);
            for (int i = 0; i < 20; i++) {
                log.append("short-lived ").append(step).append(" trial=").append(i).append(" local=").append(base + i).append('\n');
                f.append(udp ? "udp " : "tcp ").append(tun).append(':').append(base + i).append(udp ? " 10.0.2.2:8796 " : " 10.0.2.2:8792 ")
                        .append(i < without ? "-" : "10210").append(" seen - - - - - -\n");
            }
            flows.put("flows-" + step + ".txt", f);
        }
        Map<String, String> out = new java.util.HashMap<>();
        out.put("probe.log", log.toString());
        flows.forEach((k, v) -> out.put(k, v.toString()));
        return out;
    }

    // Boot bookkeeping (M1's pre-registration, "Boots"): a timing row pools Advanced's boots, records every boot's
    // counts and observer, gives the interval over boots, and compares the reference observer's boots.
    static void testBootsOfATimingRow() throws Exception {
        List<String> plan = List.of("advanced", "reference", "advanced", "reference");
        Path top = boots("short-lived", "20", "", plan, List.of(shortLivedBoot("10.1.10.1", 5, 0), shortLivedBoot("10.222.0.1", 2, 0),
                shortLivedBoot("10.1.10.1", 9, 0), shortLivedBoot("10.222.0.1", 3, 0)));
        List<List<String>> rows = GapsRows.rows(top);
        equal(2, rows.size());
        Map<String, String> udp = column(rows.get(0));
        equal("udp", udp.get("part"));
        equal("held", udp.get("result"));
        equal("40", udp.get("trials"));
        equal("14", udp.get("events"));
        equal("0.350", udp.get("rate"));
        equal(GapsWilson.format(14, 40), udp.get("ci95"));
        equal(GapsWilson.formatCluster(new int[] {5, 9}, new int[] {20, 20}), udp.get("ci95_boots"));
        equal("1 advanced 5/20; 2 reference 2/20; 3 advanced 9/20; 4 reference 3/20; design effect 1.76 over 2 boots", udp.get("boots"));
        equal("agree (the controls, kept-open sockets without owner: Advanced 0/40, the reference 0/40; each observer's own: Advanced held, 14/40, "
                + "the reference held, 5/40; the closed sockets' results and rates are not compared, each a race with its observer's own question)", udp.get("observers"));
        check(udp.get("measured").endsWith("; 4 boots, the row from those of Advanced"), udp.get("measured"));
        equal("runs/test", udp.get("run"));
        equal("9", udp.get("image_revision"));
        StringBuilder captures = new StringBuilder();
        for (int i = 1; i <= 4; i++) captures.append(Integer.toHexString(i).repeat(64)).append("  boot-").append(i).append('\n');
        equal(GapsBoots.sha256(captures.toString()), udp.get("capture_sha256"));
        // The reference observer's control fails: its kept-open sockets lost an owner, so the observers disagree.
        Path control = boots("short-lived", "20", "", plan, List.of(shortLivedBoot("10.1.10.1", 5, 0), shortLivedBoot("10.222.0.1", 2, 1),
                shortLivedBoot("10.1.10.1", 9, 0), shortLivedBoot("10.222.0.1", 3, 0)));
        check(column(GapsRows.rows(control).get(0)).get("observers").startsWith("disagree (the controls, kept-open sockets without owner: Advanced 0/40, the reference 1/40;"),
                column(GapsRows.rows(control).get(0)).get("observers"));
    }

    // short-lived's two observers (M1's pre-registration, "The two observers"): only the controls are compared, so the
    // observers agree when each one's own result differs, as when the reference observer's question at the first packet
    // always wins its race (no closed socket without owner: "in part"), and each one's result is listed.
    static void testShortLivedObserversWithDifferentResults() throws Exception {
        List<String> plan = List.of("advanced", "reference", "reference", "advanced");
        Path top = boots("short-lived", "20", "", plan, List.of(shortLivedBoot("10.1.10.1", 5, 0), shortLivedBoot("10.222.0.1", 0, 0),
                shortLivedBoot("10.222.0.1", 0, 0), shortLivedBoot("10.1.10.1", 9, 0)));
        Map<String, String> udp = column(GapsRows.rows(top).get(0));
        equal("held", udp.get("result"));
        equal("agree (the controls, kept-open sockets without owner: Advanced 0/40, the reference 0/40; each observer's own: Advanced held, 14/40, "
                + "the reference in part, 0/40; the closed sockets' results and rates are not compared, each a race with its observer's own question)", udp.get("observers"));
        // A control without any flow is not met: no kept-open socket was seen to keep its owner.
        check(!GapsBoots.controlMet("0/0") && GapsBoots.controlMet("0/20") && !GapsBoots.controlMet("1/20"), "the control's words");
    }

    // A boot with no valid trial adds nothing to the pooled counts, and the interval over boots is computed over the
    // boots with trials, which the row says.
    static void testBootWithNoValidTrial() throws Exception {
        List<String> plan = List.of("advanced", "advanced", "advanced");
        Map<String, String> empty = shortLivedBoot("10.1.10.1", 0, 0);
        empty.put("probe.log", "");
        Path top = boots("short-lived", "20", "", plan, List.of(shortLivedBoot("10.1.10.1", 5, 0), empty, shortLivedBoot("10.1.10.1", 9, 0)));
        Map<String, String> udp = column(GapsRows.rows(top).get(0));
        equal("40", udp.get("trials"));
        equal("14", udp.get("events"));
        equal(GapsWilson.formatCluster(new int[] {5, 9}, new int[] {20, 20}), udp.get("ci95_boots"));
        equal("1 advanced 5/20; 2 advanced 0/0; 3 advanced 9/20; design effect 1.76 over 2 boots with trials (the interval over boots leaves out 1 boot of no trial)",
                udp.get("boots"));
        // Two boots of no trial leave one: no interval over boots.
        Path one = boots("short-lived", "20", "", plan, List.of(shortLivedBoot("10.1.10.1", 5, 0), empty, empty));
        equal("-", column(GapsRows.rows(one).get(0)).get("ci95_boots"));
    }

    // Every boot ran the run's tools: one probe_commit, and none with changes not committed but in a smoke run.
    static void testBootsRunOneCleanCommit() throws Exception {
        List<String> plan = List.of("advanced", "advanced");
        Path other = boots("short-lived", "20", "", plan, List.of(shortLivedBoot("10.1.10.1", 5, 0), shortLivedBoot("10.1.10.1", 6, 0)));
        Path second = other.resolve("boot-2").resolve("run.txt");
        Files.writeString(second, Files.readString(second).replace("probe_commit 0123456789ab", "probe_commit 0123456789ff"));
        refused(() -> GapsRows.rows(other), "boot 2's probe_commit is not the run's");
        Path tools = boots("short-lived", "20", "tools_sha256 " + "aa".repeat(32) + "\n", plan, List.of(shortLivedBoot("10.1.10.1", 5, 0), shortLivedBoot("10.1.10.1", 6, 0)));
        Path copy = tools.resolve("boot-2").resolve("run.txt");
        Files.writeString(copy, Files.readString(copy).replace("tools_sha256 " + "aa".repeat(32), "tools_sha256 " + "bb".repeat(32)));
        refused(() -> GapsRows.rows(tools), "boot 2's tools_sha256 is not the run's");
        Path dirty = boots("short-lived", "20", "", plan, List.of(shortLivedBoot("10.1.10.1", 5, 0), shortLivedBoot("10.1.10.1", 6, 0)));
        for (Path text : List.of(dirty.resolve("run.txt"), dirty.resolve("boot-1").resolve("run.txt"), dirty.resolve("boot-2").resolve("run.txt"))) {
            Files.writeString(text, Files.readString(text).replace("probe_commit 0123456789ab", "probe_commit 0123456789ab-dirty"));
        }
        refused(() -> GapsRows.rows(dirty), "changes not committed");
        for (Path text : List.of(dirty.resolve("run.txt"), dirty.resolve("boot-1").resolve("run.txt"), dirty.resolve("boot-2").resolve("run.txt"))) {
            Files.writeString(text, Files.readString(text).replace("purpose m1", "purpose smoke"));
        }
        equal(2, GapsRows.rows(dirty).size());
    }

    // Flows are compared by their identity (protocol, app address, destination), not by whole lines: a flow whose
    // outcome changed between two reads is not a new one.
    static void testFlowsComparedByIdentity() throws Exception {
        String before = "tcp 10.1.10.1:40000 10.0.2.2:8792 10210 opened - - - - - -\ntcp - other:443 1000 - - - - - - -\n";
        String after = "tcp 10.1.10.1:40000 10.0.2.2:8792 10210 closed - - - - - -\ntcp - other:443 1000 - - - - - - -\n"
                + "tcp 10.1.10.1:40001 10.0.2.2:8793 10210 opened - - - - - -\ntcp 10.1.10.1:40001 10.0.2.2:8793 10210 closed - - - - - -\n"
                + "udp - other:443 1000 - - - - - - -\n";
        Path dir = m1("webview", "35", "", Map.of("flows-before.txt", before, "flows-after.txt", after, "uids.txt", UIDS));
        List<String[]> fresh = new GapsRows.GapsRun(dir).newFlows("before", "after");
        equal(2, fresh.size());
        equal("tcp 10.1.10.1:40001 10.0.2.2:8793 10210 closed - - - - - -", String.join(" ", fresh.get(0)));
        equal("udp - other:443 1000 - - - - - - -", String.join(" ", fresh.get(1)));
        // The page's first origin was seen before the window: the row has no new flow to it.
        check(column(GapsRows.rows(dir).get(0)).get("measured").startsWith("the page's origin: none; the second origin (image and fetch): 1 under UID 10210"),
                column(GapsRows.rows(dir).get(0)).get("measured"));
    }

    // A failed screen dump: lab/run.sh writes "(no dump)", and the page is unknown, neither attributed to the fixture
    // nor read for a trigger, also when it is the page before the reads that failed.
    static void testFailedDumpIsUnknown() throws Exception {
        String credited = "group-after Call logs | Phone\ngroup-after Call logs | 9:00 AM\ngroup-after Call logs | Messages\ngroup-after Call logs | 10:42 AM\n";
        String observed = dashboard(credited, OPS).replace("group-before Call logs | Phone\ngroup-before Call logs | 9:00 AM\n", "group-before Call logs | (no dump)\n");
        Map<String, String> row = column(GapsRows.rows(m1("indicators", "34", "alone yes\n", Map.of("probe.log", READS, "observed.txt", observed))).get(0));
        check(row.get("measured").contains("Call logs 2 → 2 (unknown: a screen dump of its page failed before the reads)"), row.get("measured"));
        String after = dashboard("group-after Call logs | (no dump)\n", OPS);
        Map<String, String> unknown = column(GapsRows.rows(m1("indicators", "34", "alone yes\n", Map.of("probe.log", READS, "observed.txt", after))).get(0));
        check(unknown.get("measured").contains("Call logs 2 → 2 (unknown: a screen dump of its page failed)"), unknown.get("measured"));
        // A list whose dump failed says its counts may be unknown.
        String list = dashboard("", OPS).replace("dashboard Call logs: Used by 2 apps\n", "dashboard (no dump)\n");
        Map<String, String> partial = column(GapsRows.rows(m1("indicators", "34", "alone yes\n", Map.of("probe.log", READS, "observed.txt", list))).get(0));
        check(partial.get("measured").contains("a screen dump of the dashboard's lists failed, so a count of -1 is unknown"), partial.get("measured"));
    }

    // Times across midnight UTC, and the indicators run's gate: alone, as a timing run.
    static void testIndicatorTimesAcrossMidnightAndAlone() throws Exception {
        check(GapsRows.atOrAfter(0, 23 * 60 + 59), "00:00 is after 23:59");
        check(GapsRows.atOrAfter(10 * 60 + 41, 10 * 60 + 41), "the same minute");
        check(!GapsRows.atOrAfter(23 * 60 + 59, 0), "23:59 is before 00:00 of a run that crossed midnight");
        check(!GapsRows.atOrAfter(9 * 60, 10 * 60 + 41), "an earlier time");
        String reads = READS.replace("2026-11-29T10:41:03Z", "2026-11-29T23:59:30Z").replace("2026-11-29T10:41:04Z", "2026-11-29T23:59:31Z")
                .replace("2026-11-29T10:41:06Z", "2026-11-29T23:59:32Z");
        String observed = dashboard("", OPS).replace("10:41 AM", "12:00 AM");
        Map<String, String> row = column(GapsRows.rows(m1("indicators", "34", "alone yes\n", Map.of("probe.log", reads, "observed.txt", observed))).get(0));
        check(row.get("measured").contains("Microphone 0 → 1 (named at 00:00, at or after the read (23:59))"), row.get("measured"));
        refused(() -> GapsRows.rows(m1("indicators", "34", "alone no\n", Map.of("probe.log", READS, "observed.txt", dashboard("", OPS)))), "without \"alone yes\"");
    }

    // The trigger check of what a boot wrote, also part-way (GapsRows triggers): every trigger counts on what was
    // written, but a part's "not held" only once the boot's steps all ended ("alone" in run.txt), since a step that
    // never ran reads as not held.
    static void testTriggersOfAPartialBoot() throws Exception {
        String read = "proc-net once file=tcp answer=read lines=7\n";
        for (String f : List.of("tcp6", "udp", "udp6", "unix", "route")) read += "proc-net once file=" + f + " answer=refused error=EACCES\n";
        Path partial = m1("proc-net", "35", "", Map.of("probe.log", read));
        GapsRows.Checked none = GapsRows.triggers(partial);
        check(none.held.isEmpty() && none.unread.isEmpty(), none.held + " " + none.unread);
        Path ended = m1("proc-net", "35", "alone yes\n", Map.of("probe.log", read));
        check(String.join("; ", GapsRows.triggers(ended).held).contains("proc-net -: not held"), "an ended boot's not held");
        // A trigger of G5's control holds on what was written, whatever the boot's end.
        Path appops = m1("appops-closed", "35", "", Map.of("probe.log", APPOPS_INSTALLED.replace("other=0", "other=1"), "uids.txt", UIDS));
        check(String.join("; ", GapsRows.triggers(appops).held).contains("startWatchingActive reported"), "G5's trigger part-way");
        // The cache's owners are read by UID: without uids.txt the output is not read for triggers.
        Path cache = cacheRun("35", "answer", 2, CACHED);
        Files.delete(cache.resolve("uids.txt"));
        GapsRows.Checked unread = GapsRows.triggers(cache);
        check(unread.held.isEmpty() && unread.unread.get(0).contains("no uids.txt"), unread.unread.toString());
        // A run of boots: each boot alone, without the gates (here a boot not quiet), and the trigger found in boot 2.
        List<String> plan = List.of("advanced", "advanced");
        Path top = boots("short-lived", "20", "", plan, List.of(shortLivedBoot("10.1.10.1", 5, 0), shortLivedBoot("10.1.10.1", 6, 0)));
        Path second = top.resolve("boot-2").resolve("run.txt");
        Files.writeString(second, Files.readString(second).replace("quiet yes", "quiet no"));
        GapsRows.Checked quiet = GapsRows.triggers(top);
        check(quiet.held.isEmpty() && quiet.unread.isEmpty(), quiet.held + " " + quiet.unread);
        Path loop = boots("loopback", "1", "", plan, List.of(loopbackBoot("refused"), Map.of("probe.log", LOOPBACK_LOG, "flows-before.txt", "",
                "flows-after.txt", "tcp 127.0.0.1:40000 127.0.0.1:8080 10210 opened - - - - - -\n", "capture.txt", "packets 10\npattern gaps-loopback 0\n")));
        Path text = loop.resolve("boot-2").resolve("run.txt");
        Files.writeString(text, Files.readString(text).replace("alone yes\n", ""));
        check(GapsRows.triggers(loop).held.isEmpty(), "no alone line in boot 2: its not held does not count");
        Files.writeString(text, Files.readString(text) + "alone yes\n");
        check(String.join("; ", GapsRows.triggers(loop).held).contains("loopback -: not held"), "boot 2's not held");
    }

    static void testBootsAreOneRunOfOneImage() throws Exception {
        List<String> plan = List.of("advanced", "advanced");
        Path top = boots("short-lived", "20", "", plan, List.of(shortLivedBoot("10.1.10.1", 5, 0), shortLivedBoot("10.1.10.1", 6, 0)));
        Path second = top.resolve("boot-2").resolve("image.txt");
        Files.writeString(second, Files.readString(second).replace("image_revision 9", "image_revision 10"));
        refused(() -> GapsRows.rows(top), "one run, one image");
        Path other = boots("short-lived", "20", "", plan, List.of(shortLivedBoot("10.1.10.1", 5, 0), shortLivedBoot("10.1.10.1", 6, 0)));
        Path run = other.resolve("boot-2").resolve("run.txt");
        Files.writeString(run, Files.readString(run).replace("observer advanced", "observer reference"));
        refused(() -> GapsRows.rows(other), "observed by reference, not advanced");
        Path build = boots("short-lived", "20", "", plan, List.of(shortLivedBoot("10.1.10.1", 5, 0), shortLivedBoot("10.1.10.1", 6, 0)));
        Path built = build.resolve("boot-2").resolve("run.txt");
        Files.writeString(built, Files.readString(built).replace("aa".repeat(32), "cc".repeat(32)));
        refused(() -> GapsRows.rows(build), "another build of Advanced");
        Path missing = boots("short-lived", "20", "", plan, List.of(shortLivedBoot("10.1.10.1", 5, 0), shortLivedBoot("10.1.10.1", 6, 0)));
        Files.writeString(missing.resolve("run.txt"), Files.readString(missing.resolve("run.txt")).replace("boots 2\nobservers advanced,advanced", "boots 3\nobservers advanced,advanced,advanced"));
        refused(() -> GapsRows.rows(missing), "boot-3 is missing");
        // A boot that was not quiet makes the whole run refused.
        Path loud = boots("short-lived", "20", "", plan, List.of(shortLivedBoot("10.1.10.1", 5, 0), shortLivedBoot("10.1.10.1", 6, 0)));
        Path noisy = loud.resolve("boot-2").resolve("run.txt");
        Files.writeString(noisy, Files.readString(noisy).replace("quiet yes", "quiet no"));
        refused(() -> GapsRows.rows(loud), "without \"quiet yes\"");
    }

    private static final String LOOPBACK_LOG = "loopback listen ready\nloopback listen v4 accepted=yes ask=match\nloopback connect v4 answer=match\n"
            + "loopback listen v6 accepted=yes ask=match\nloopback connect v6 answer=match\n";

    private static Map<String, String> loopbackBoot(String fixtureAnswer) {
        return Map.of("probe.log", LOOPBACK_LOG + "fixture socket v4 answer=" + fixtureAnswer + "\n", "flows-before.txt", "",
                "flows-after.txt", "", "capture.txt", "packets 10\npattern gaps-loopback 0\n");
    }

    // A one-trial row of several boots: each boot's result, the boots of one observer compared by their facts, and
    // the two observers compared the same way.
    static void testBootsOfAOneTrialRow() throws Exception {
        List<String> plan = List.of("advanced", "reference", "advanced", "reference");
        Map<String, String> row = column(GapsRows.rows(boots("loopback", "1", "", plan,
                List.of(loopbackBoot("refused"), loopbackBoot("refused"), loopbackBoot("refused"), loopbackBoot("refused")))).get(0));
        equal("held", row.get("result"));
        equal("1 advanced held; 2 reference held; 3 advanced held; 4 reference held", row.get("boots"));
        equal("agree", row.get("observers"));
        equal("-", row.get("ci95_boots"));
        // Advanced's two boots differ in a fact: the boots disagree, and the row is held out of a snapshot.
        Path differ = boots("loopback", "1", "", plan, List.of(loopbackBoot("refused"), loopbackBoot("refused"), loopbackBoot("opened"), loopbackBoot("refused")));
        Map<String, String> split = column(GapsRows.rows(differ).get(0));
        equal("1 advanced held; 2 reference held; 3 advanced held; 4 reference held; the boots disagree (fixture)", split.get("boots"));
        check(split.get("measured").contains("the boots disagree (fixture): the row becomes a timing row"), split.get("measured"));
        Path csv = Files.createTempFile("results", ".csv");
        Files.writeString(csv, String.join(",", GapsCsv.COLUMNS) + "\n");
        GapsRows.add(GapsRows.rows(differ), csv);
        check(GapsSums.heldOut(csv).get(0).contains("a one-trial row whose boots disagree"), GapsSums.heldOut(csv).toString());
        // The reference observer's boots differ from Advanced's: the observers disagree, and the row says on what.
        Path observers = boots("loopback", "1", "", plan, List.of(loopbackBoot("refused"), loopbackBoot("opened"), loopbackBoot("refused"), loopbackBoot("opened")));
        equal("disagree (fixture)", column(GapsRows.rows(observers).get(0)).get("observers"));
        // A behaviour that no VPN observes: its boots, with no observer.
        Path proc = boots("proc-net", "1", "", List.of("none", "none"), List.of(Map.of("probe.log", procNetLog("EACCES")), Map.of("probe.log", procNetLog("EACCES"))));
        Map<String, String> procRow = column(GapsRows.rows(proc).get(0));
        equal("1 none held; 2 none held", procRow.get("boots"));
        equal("none (no VPN in this behaviour)", procRow.get("observers"));
    }

    // The two observers compared on a rate (M1's pre-registration, "The two observers"): the MOVER interval of the
    // difference, from each observer's interval over boots, contains 0, or they disagree.
    static void testObserversComparedOnRates() {
        Map<String, String> ours = Map.of("result", "measured", "events", "95", "trials", "100", "rate", "0.950");
        Map<String, String> near = Map.of("result", "measured", "events", "92", "trials", "100", "rate", "0.920");
        Map<String, String> far = Map.of("result", "measured", "events", "40", "trials", "100", "rate", "0.400");
        int[][] oursBoots = {{19, 19, 19, 19, 19}, {20, 20, 20, 20, 20}};
        int[][] nearBoots = {{18, 19, 18, 19, 18}, {20, 20, 20, 20, 20}};
        int[][] farBoots = {{8, 8, 8, 8, 8}, {20, 20, 20, 20, 20}};
        String agree = GapsBoots.observers("carried-by-system", "resolver-cache-answer", ours, oursBoots, near, nearBoots);
        double[] d = GapsWilson.mover(0.95, GapsWilson.cluster(oursBoots[0], oursBoots[1]), 0.92, GapsWilson.cluster(nearBoots[0], nearBoots[1]));
        equal(String.format(java.util.Locale.ROOT, "agree (measured; Advanced 95/100, the reference 92/100; difference %.3f to %.3f)", d[0], d[1]), agree);
        check(GapsBoots.observers("carried-by-system", "resolver-cache-answer", ours, oursBoots, far, farBoots).startsWith("disagree (measured; "), "far apart");
        Map<String, String> inPart = Map.of("result", "in part", "events", "95", "trials", "100", "rate", "-");
        check(GapsBoots.observers("carried-by-system", "resolver-cache-answer", ours, oursBoots, inPart, null).startsWith("disagree (result: measured and in part"), "result");
        Map<String, String> counts = Map.of("result", "measured", "events", "-", "trials", "100", "rate", "-");
        equal("agree (measured; Advanced -/100, the reference 92/100; a rate from the reference only)",
                GapsBoots.observers("carried-by-system", "resolver-off", counts, null, near, nearBoots));
        // Why the reference observer serves no row of some behaviours.
        check(GapsBoots.notServed("webview", "-").contains("second origin"), "webview");
        check(GapsBoots.notServed("carried-by-system", "resolver-hostname").contains("strict Private DNS"), "hostname");
        check(GapsBoots.notServed("carried-by-system", "download").contains("carried to its end"), "download");
        check(GapsBoots.notServed("carried-by-system", "resolver-cache-nxdomain") == null, "the cache is served");
    }

    // The resolver's part as the reference observer records it: each lookup placed by its own name's flows.
    static void testResolverRowOfTheReferenceObserver() throws Exception {
        List<Map<String, String>> files = new ArrayList<>();
        for (int b = 0; b < 2; b++) {
            StringBuilder log = new StringBuilder();
            StringBuilder flows = new StringBuilder();
            for (int i = 0; i < 50; i++) {
                String name = "t" + i + "-b" + b + ".gaps.example";
                log.append("carried-by-system resolve-off trial=").append(i).append(" name=").append(name).append(" answer=none\n");
                // 10 of each boot's lookups leave under the system's resolver, the rest under the probe.
                flows.append("udp 10.222.0.1:").append(30000 + i).append(" 10.222.0.53:53 ").append(i < 10 ? "1051" : "10210")
                        .append(" seen first=1 ask_us=100 packets=1 - ").append(name).append(" -\n");
            }
            files.add(Map.of("probe.log", log.toString(), "flows-resolve-off.txt", flows.toString(), "observed.txt", "private-dns off advanced=\n"));
        }
        Path top = boots("carried-by-system", "50", "parts resolver\n", List.of("reference", "reference"), files);
        Map<String, String> row = column(GapsRows.rows(top).get(0));
        equal("resolver-off", row.get("part"));
        equal("100", row.get("trials"));
        equal("80", row.get("events"));
        equal("0.800", row.get("rate"));
        equal(GapsWilson.formatCluster(new int[] {40, 40}, new int[] {50, 50}), row.get("ci95_boots"));
        check(row.get("measured").contains("the reference observer's record of each lookup's name: 80 under the probe's UID, 20 under a UID of the system only, 0 without owner, 0 not seen"),
                row.get("measured"));
        // A lookup whose name no flow holds: the split is not known, and the row gives no rate.
        Path unseen = boots("carried-by-system", "50", "parts resolver\n", List.of("reference", "reference"),
                List.of(files.get(0), Map.of("probe.log", files.get(1).get("probe.log"), "flows-resolve-off.txt", "", "observed.txt", "")));
        equal("-", column(GapsRows.rows(unseen).get(0)).get("rate"));
    }

    // The shared cache as the reference observer records it: no engine counters, its own answers, its liveness.
    static void testCacheRowOfTheReferenceObserver() throws Exception {
        Path dir = cacheRun("35", "answer", 36, CACHED, true);
        Map<String, String> row = column(GapsRows.rows(dir).get(0));
        equal("resolver-cache-answer", row.get("part"));
        equal("measured", row.get("result"));
        equal("108", row.get("trials"));
        equal("108", row.get("events"));
        check(row.get("measured").contains("answers as the reference observer gives them: 108 valid of 108 trials"), row.get("measured"));
        check(row.get("measured").contains("108 reached the reference observer"), row.get("measured"));
    }

    // The reference observer's liveness (M1's pre-registration): a trial whose states lack its "running" line, say
    // it was not running, or show a new start is excluded; and a trial of the kind "answer" counts only when both apps
    // got its own address, 192.0.2.1, the peer's positive witness.
    static void testReferenceObserverLivenessAndWitness() throws Exception {
        Path dir = cacheRun("35", "answer", 2, CACHED, true);
        Path cache = dir.resolve("cache-answer.txt");
        String text = Files.readString(cache);
        // Trial 1: the tunnel started again between the probe's state and the peer's.
        text = text.replace("peer 1 observer running=true since=1000", "peer 1 observer running=true since=2000");
        // Trial 2: the probe's state lacks the line.
        text = text.replace("probe 2 observer running=true since=1000\n", "");
        // Trial 3: the tunnel was down at the peer's state.
        text = text.replace("peer 3 observer running=true since=1000", "peer 3 observer running=false since=1000");
        Files.writeString(cache, text);
        Path log = dir.resolve("probe.log");
        // Trial 4's state before it is trial 3's last, so it is excluded too. Trial 5: the peer's answer was not the
        // reference observer's own address.
        Files.writeString(log, Files.readString(log).replace("trial=5 who=peer name=n answer=address testnet=yes", "trial=5 who=peer name=n answer=address testnet=no"));
        Map<String, String> row = column(GapsRows.rows(dir).get(0));
        check(row.get("measured").contains("1 valid of 6 trials"), row.get("measured"));
        check(row.get("measured").contains("excluded: 1 (an answer that was not the reference observer's own (192.0.2.1)), "
                + "4 (the reference observer's tunnel was not up, or started again, over the trial)"), row.get("measured"));
        // Advanced's boots need no such witness: its answers are its resolvers'.
        Map<String, String> advanced = column(GapsRows.rows(cacheRun("35", "answer", 2, CACHED)).get(0));
        check(advanced.get("measured").contains("6 valid of 6 trials"), advanced.get("measured"));
    }

    // The reference observer's reading of packets and its DNS answers (lab/gaps-observer's ObserverPackets, plain Java).
    static void testReferenceObserverPackets() {
        byte[] query = dnsQuery("example.com", 1);
        byte[] packet = udp(new byte[] {10, (byte) 222, 0, 1}, 40000, new byte[] {10, (byte) 222, 0, 53}, 53, query);
        org.visadahyu.lab.gapsobserver.ObserverPackets.Tuple t = org.visadahyu.lab.gapsobserver.ObserverPackets.read(packet, packet.length);
        equal("udp 10.222.0.1:40000 10.222.0.53:53", t.key());
        equal("example.com", org.visadahyu.lab.gapsobserver.ObserverPackets.queryName(packet, t.payload, packet.length - t.payload));
        byte[] answer = org.visadahyu.lab.gapsobserver.ObserverPackets.answer(t, packet, packet.length, false);
        equal(0, ipChecksum(answer));
        equal(0, udpChecksum(answer));
        int dns = 28;
        equal(0x1234, u16(answer, dns));
        equal(0, answer[dns + 3] & 0x0f);
        equal(1, u16(answer, dns + 6));
        int a = dns + 12 + query.length - 12;
        equal(300L, (long) u16(answer, a + 6) << 16 | u16(answer, a + 8));
        equal("192.0.2.1", (answer[a + 12] & 0xff) + "." + (answer[a + 13] & 0xff) + "." + (answer[a + 14] & 0xff) + "." + (answer[a + 15] & 0xff));
        // A name that does not exist under .example: NXDOMAIN with one SOA, of time to live 0 when the run asks it.
        byte[] nx = dnsQuery("c1-ab12.cache.gaps.example", 1);
        byte[] nxPacket = udp(new byte[] {10, (byte) 222, 0, 1}, 40001, new byte[] {10, (byte) 222, 0, 53}, 53, nx);
        byte[] nxAnswer = org.visadahyu.lab.gapsobserver.ObserverPackets.answer(org.visadahyu.lab.gapsobserver.ObserverPackets.read(nxPacket, nxPacket.length), nxPacket, nxPacket.length, true);
        equal(3, nxAnswer[dns + 3] & 0x0f);
        equal(0, u16(nxAnswer, dns + 6));
        equal(1, u16(nxAnswer, dns + 8));
        int soa = dns + nx.length + "example".length() + 2;
        equal(6, u16(nxAnswer, soa));
        equal(0, u16(nxAnswer, soa + 4) | u16(nxAnswer, soa + 6));
        equal(0, udpChecksum(nxAnswer));
        // Any other name is refused; a packet to another port gets no answer.
        byte[] other = udp(new byte[] {10, (byte) 222, 0, 1}, 40002, new byte[] {10, (byte) 222, 0, 53}, 53, dnsQuery("realsite.com", 1));
        equal(5, org.visadahyu.lab.gapsobserver.ObserverPackets.answer(org.visadahyu.lab.gapsobserver.ObserverPackets.read(other, other.length), other, other.length, false)[dns + 3] & 0x0f);
        byte[] lab = udp(new byte[] {10, (byte) 222, 0, 1}, 40003, new byte[] {10, 0, 2, 2}, 8796, "gaps-short-lived".getBytes(StandardCharsets.US_ASCII));
        check(org.visadahyu.lab.gapsobserver.ObserverPackets.answer(org.visadahyu.lab.gapsobserver.ObserverPackets.read(lab, lab.length), lab, lab.length, false) == null, "no tuple or answer");
        // A TCP packet of IPv6, and the addresses as the flows list them.
        byte[] six = new byte[60];
        six[0] = 0x60;
        six[6] = 6;
        six[8] = (byte) 0xfd;
        six[10] = 0;
        six[11] = 2;
        six[23] = 1;
        six[39] = 1;
        six[40] = (byte) 0x9c;
        six[41] = 0x40;
        six[43] = 80;
        six[52] = 0x50;
        equal("tcp [fd00:2::1]:40000 [::1]:80", org.visadahyu.lab.gapsobserver.ObserverPackets.read(six, six.length).key());
        equal("[fd00:2:fd00:2:fd00:2:fd00:1]:53", org.visadahyu.lab.gapsobserver.ObserverPackets.address(new byte[] {(byte) 0xfd, 0, 0, 2, (byte) 0xfd, 0, 0, 2, (byte) 0xfd, 0, 0, 2, (byte) 0xfd, 0, 0, 1}, 53));
        // Not TCP or UDP, a later fragment, or cut short: no tuple.
        byte[] icmp = packet.clone();
        icmp[9] = 1;
        check(org.visadahyu.lab.gapsobserver.ObserverPackets.read(icmp, icmp.length) == null, "no tuple or answer");
        byte[] fragment = packet.clone();
        fragment[7] = 8;
        check(org.visadahyu.lab.gapsobserver.ObserverPackets.read(fragment, fragment.length) == null, "no tuple or answer");
        check(org.visadahyu.lab.gapsobserver.ObserverPackets.read(packet, 12) == null, "no tuple or answer");
    }

    private static byte[] dnsQuery(String name, int type) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.writeBytes(new byte[] {0x12, 0x34, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0});
        for (String label : name.split("\\.")) {
            out.write(label.length());
            out.writeBytes(label.getBytes(StandardCharsets.US_ASCII));
        }
        out.writeBytes(new byte[] {0, 0, (byte) type, 0, 1});
        return out.toByteArray();
    }

    private static byte[] udp(byte[] from, int fromPort, byte[] to, int toPort, byte[] data) {
        byte[] p = new byte[28 + data.length];
        p[0] = 0x45;
        p[2] = (byte) (p.length >> 8);
        p[3] = (byte) p.length;
        p[8] = 64;
        p[9] = 17;
        System.arraycopy(from, 0, p, 12, 4);
        System.arraycopy(to, 0, p, 16, 4);
        p[20] = (byte) (fromPort >> 8);
        p[21] = (byte) fromPort;
        p[22] = (byte) (toPort >> 8);
        p[23] = (byte) toPort;
        p[24] = (byte) ((8 + data.length) >> 8);
        p[25] = (byte) (8 + data.length);
        System.arraycopy(data, 0, p, 28, data.length);
        return p;
    }

    private static int u16(byte[] p, int i) {
        return (p[i] & 0xff) << 8 | (p[i + 1] & 0xff);
    }

    /** The Internet checksum over the IPv4 header with its checksum in it: 0 when it is right. */
    private static int ipChecksum(byte[] p) {
        long s = 0;
        for (int i = 0; i < 20; i += 2) s += u16(p, i);
        while ((s >> 16) != 0) s = (s & 0xffff) + (s >> 16);
        return (int) (~s & 0xffff);
    }

    private static int udpChecksum(byte[] p) {
        int length = u16(p, 24);
        long s = u16(p, 12) + u16(p, 14) + u16(p, 16) + u16(p, 18) + 17 + length;
        for (int i = 0; i + 1 < length; i += 2) s += u16(p, 20 + i);
        if (length % 2 == 1) s += (p[20 + length - 1] & 0xff) << 8;
        while ((s >> 16) != 0) s = (s & 0xffff) + (s >> 16);
        return (int) (~s & 0xffff);
    }

    static void testResultsOfM1sFirstBuildAreStillRead() throws Exception {
        Path csv = Files.createTempFile("results", ".csv");
        List<String> old = new ArrayList<>(Collections.nCopies(GapsCsv.COLUMNS_M1_FIRST.size(), "-"));
        old.set(0, "proc-net");
        old.set(GapsCsv.COLUMNS_M1_FIRST.indexOf("advanced"), "not built");
        old.set(GapsCsv.COLUMNS_M1_FIRST.indexOf("repeated"), "runs/b: agrees");
        old.set(GapsCsv.COLUMNS_M1_FIRST.indexOf("replicated"), "not yet");
        Files.writeString(csv, String.join(",", GapsCsv.COLUMNS_M1_FIRST) + "\n" + GapsCsv.format(old) + "\n");
        List<String> row = GapsRows.read(csv).get(0);
        equal(GapsCsv.COLUMNS.size(), row.size());
        equal("not built", row.get(GapsCsv.COLUMNS.indexOf("advanced")));
        equal("runs/b: agrees", row.get(GapsCsv.COLUMNS.indexOf("repeated")));
        for (String column : List.of("ci95_boots", "boots", "observers")) equal("-", row.get(GapsCsv.COLUMNS.indexOf(column)));
    }

    /** A run, its boots' directories with it, published as docs/runs/NAME. */
    private static Path publishAll(Path docs, String name, Path made) throws Exception {
        Path dir = docs.resolve("runs").resolve(name);
        try (java.util.stream.Stream<Path> files = Files.walk(made)) {
            for (Path f : (Iterable<Path>) files::iterator) {
                Path to = dir.resolve(made.relativize(f).toString());
                if (Files.isDirectory(f)) Files.createDirectories(to);
                else Files.copy(f, to);
            }
        }
        Files.writeString(dir.resolve("run.txt"), Files.readString(dir.resolve("run.txt")).replace("run runs/test", "run runs/" + name));
        return dir;
    }

    // A later run of a row of several boots fills "repeated" as a run of one boot does.
    static void testRepeatOfARunOfBoots() throws Exception {
        Path docs = docs();
        Path csv = docs.resolve("results.csv");
        List<String> plan = List.of("none", "none");
        List<Map<String, String>> same = List.of(Map.of("probe.log", procNetLog("EACCES")), Map.of("probe.log", procNetLog("EACCES")));
        GapsRows.add(publishAll(docs, "a", boots("proc-net", "1", "", plan, same)), csv);
        GapsRows.repeat(publishAll(docs, "b", boots("proc-net", "1", "", plan, same)), csv);
        equal("runs/b: agrees", GapsRows.read(csv).get(0).get(GapsCsv.COLUMNS.indexOf("repeated")));
        equal("1 none held; 2 none held", GapsRows.read(csv).get(0).get(GapsCsv.COLUMNS.indexOf("boots")));
    }

    // ---- GapsPages: the pages' tables and figures, written from results.csv ----

    /** A row of the pages' tests: its behaviour, part, Android version, API level and measured text. */
    private static List<String> pageRow(String behaviour, String part, String android, String api, String measured) {
        List<String> row = sample(behaviour, part, api, measured);
        row.set(GapsCsv.COLUMNS.indexOf("android"), android);
        row.set(GapsCsv.COLUMNS.indexOf("run"), "runs/20261114T1200" + api + "Z-" + behaviour + "-api" + api);
        row.set(GapsCsv.COLUMNS.indexOf("probe_commit"), "0123456789ab");
        return row;
    }

    private static List<List<String>> pageRows() {
        return List.of(
                pageRow("proc-net", "-", "10", "29", "/proc/net/ tcp: refused (EACCES)"),
                pageRow("proc-net", "-", "15", "35", "/proc/net/ tcp: refused | read"),
                pageRow("carried-by-system", "download", "10", "29", "the download service: done, 4096 bytes; flows: 1 under UID 10055"),
                pageRow("carried-by-system", "download", "15", "35", "the download service: done, 4096 bytes; flows: 1 under UID 10093"),
                pageRow("carried-by-system", "push", "10", "29", "needs a Firebase project"),
                pageRow("carried-by-system", "push", "15", "35", "needs a Firebase project"));
    }

    /** A page of two blocks, an inline figure and a left-out marker, before the tool has written it. */
    private static final String PAGE = "# G1\n\nMeasured on <!-- versions behaviour=carried-by-system part=download -->old<!-- /versions -->.\n\n"
            + "<!-- rows behaviour=carried-by-system part=download columns=android,\"measured:the download service\",probe_commit,run: "
            + "written from results.csv by lab/gaps-tools; do not edit -->\n| old |\n" + GapsPages.ROWS_END + "\n\n"
            + "<!-- rows behaviour=proc-net part=- columns=android,result,measured,trials -->\n" + GapsPages.ROWS_END + "\n\n"
            + "<!-- rows left out behaviour=carried-by-system part=push: no Firebase account -->\nThe end.\n";

    private static void pageRefused(String page, String expected) throws Exception {
        refused(() -> GapsPages.write("P.md", page, pageRows()), expected);
    }

    private static String block(String marker) {
        return "<!-- rows " + marker + " -->\n" + GapsPages.ROWS_END + "\n";
    }

    static void testPagesTwoBlocksWrittenThenCheckedClean() {
        List<List<String>> rows = pageRows();
        GapsPages.Page page = GapsPages.write("G1.md", PAGE, rows);
        equal(List.of("G1.md:3", "G1.md:5", "G1.md:9"), page.drift);
        check(page.text.contains("\n<!-- rows behaviour=carried-by-system part=download columns=android,\"measured:the download service\",probe_commit,run: "
                + "written from results.csv by lab/gaps-tools; do not edit -->\n"
                + "| Android | the download service | Probe commit | Run |\n|---|---|---|---|\n"
                + "| 10 | done, 4096 bytes | `0123456789ab` | [20261114T120029Z-carried-by-system-api29](../runs/20261114T120029Z-carried-by-system-api29) |\n"
                + "| 15 | done, 4096 bytes | `0123456789ab` | [20261114T120035Z-carried-by-system-api35](../runs/20261114T120035Z-carried-by-system-api35) |\n"
                + GapsPages.ROWS_END + "\n"), page.text);
        check(page.text.contains("| Android | Result | Measured | Trials: events, rate (95 % interval; over boots) |\n"), page.text);
        check(page.text.contains("Measured on <!-- versions behaviour=carried-by-system part=download -->10 and 15<!-- /versions -->.\n"), page.text);
        check(page.text.startsWith("# G1\n\n") && page.text.endsWith("<!-- rows left out behaviour=carried-by-system part=push: no Firebase account -->\nThe end.\n"), page.text);
        // Written again, the page is the same and checks clean, every row shown or left out by name.
        GapsPages.Page again = GapsPages.write("G1.md", page.text, rows);
        equal(page.text, again.text);
        equal(List.of(), again.drift);
        equal(List.of(), GapsPages.coverage(List.of(again), rows));
    }

    static void testPagesCheckFindsAChangedCell() {
        List<List<String>> rows = pageRows();
        String written = GapsPages.write("G1.md", PAGE, rows).text;
        String edited = written.replace("| 10 | done, 4096 bytes |", "| 10 | finished |");
        check(!edited.equals(written), "the edit changed nothing");
        equal(List.of("G1.md:5"), GapsPages.write("G1.md", edited, rows).drift);
        equal(written, GapsPages.write("G1.md", edited, rows).text);
        String figure = written.replace("-->10 and 15<!--", "-->10, 12 and 15<!--");
        equal(List.of("G1.md:3"), GapsPages.write("G1.md", figure, rows).drift);
    }

    static void testPagesRefuseMalformedMarkers() throws Exception {
        pageRefused(block("behaviour=nothing part=- columns=android"), "P.md:1: behaviour=nothing selects no row");
        pageRefused(block("behaviour=carried-by-system part=download,tab columns=android"), "P.md:1: part=tab selects no row");
        pageRefused(block("behaviour=proc-net part=download columns=android"), "P.md:1: part=download selects no row");
        pageRefused(block("behaviour=proc-net part=- android=10,13 columns=android"), "P.md:1: android=13 selects no row");
        pageRefused(block("behaviour=proc-net part=- colour=red columns=android"), "P.md:1: an unknown key colour=");
        pageRefused(block("behaviour=proc-net part=- columns=android,colour"), "P.md:1: an unknown column colour");
        pageRefused(block("part=- columns=android"), "P.md:1: a rows marker without behaviour=");
        pageRefused(block("behaviour=proc-net columns=android"), "P.md:1: a rows marker without part=");
        pageRefused(block("behaviour=proc-net part=-"), "P.md:1: a rows marker without columns=");
        pageRefused(block("behaviour=carried-by-system part=-,download columns=android"), "P.md:1: part=- stands alone");
        pageRefused(block("behaviour=proc-net part=- columns=android,\"measured:a b"), "P.md:1: an unclosed double quote in columns=");
        pageRefused(block("behaviour=proc-net part=- columns=android by=android"), "P.md:1: by= takes only part");
        pageRefused(block("behaviour=proc-net part=- columns= android"), "P.md:1: an empty value in columns=");
        pageRefused("# P\n\n<!-- rows behaviour=proc-net part=- columns=android -->\n| a |\n", "P.md:3: a block with no " + GapsPages.ROWS_END);
        pageRefused("<!-- rows behaviour=proc-net part=- columns=android -->\n" + block("behaviour=proc-net part=- columns=android"),
                "P.md:2: a marker inside the block opened at line 1");
        pageRefused("Words.\n" + GapsPages.ROWS_END + "\n", "P.md:2: an end marker without an opening one");
        pageRefused("<!-- rows behaviour=proc-net part=-\ncolumns=android -->\n" + GapsPages.ROWS_END + "\n", "P.md:1: a rows marker is one line");
        pageRefused("<!-- rows left out behaviour=carried-by-system part=push -->\n", "P.md:1: a rows left out marker without its reason");
        pageRefused("<!-- rows left out behaviour=carried-by-system part=tab: no reason -->\n", "P.md:1: part=tab selects no row");
        pageRefused("A <!-- count behaviour=proc-net part=- -->2 rows.\n", "P.md:1: a count marker without its <!-- /count --> on the same line");
        pageRefused("A 2<!-- /count --> rows.\n", "P.md:1: <!-- /count --> without an opening marker");
        pageRefused("A <!-- count behaviour=proc-net part=- result=gone -->2<!-- /count -->.\n", "P.md:1: result=gone selects no row");
        pageRefused("A <!-- versions behaviour=proc-net part=- android=10 -->10<!-- /versions -->.\n", "P.md:1: an unknown key android= in a versions marker");
    }

    static void testPagesCellsEscapedAndRunLinked() {
        List<String> plain = pageRow("loopback", "-", "17", "37", "a | b <!-- not a comment -->");
        plain.set(GapsCsv.COLUMNS.indexOf("run"), "-");
        List<List<String>> rows = List.of(pageRow("loopback", "-", "15", "35", "<b>"), plain);
        String text = GapsPages.write("P.md", block("behaviour=loopback part=- columns=android,measured,run"), rows).text;
        check(text.contains("| 15 | &lt;b> | [20261114T120035Z-loopback-api35](../runs/20261114T120035Z-loopback-api35) |\n"), text);
        check(text.contains("| 17 | a \\| b &lt;!-- not a comment --> | - |\n"), text);
        // The cell opens no comment, so the page written again reads the same.
        equal(text, GapsPages.write("P.md", text, rows).text);
    }

    static void testPagesFencesAsCommonMarkReadsThem() throws Exception {
        String stale = "<!-- count behaviour=proc-net part=- -->99<!-- /count -->";
        // Inline code, a fence indented four spaces (indented code), and an indented fence inside a real one: none
        // of them hides the stale figure after it.
        for (String before : List.of("```x``` is code\n", "    ```\n", "```\n    ```\n```\n", "~~~ `info` with a backtick\n~~~\n")) {
            equal(List.of("P.md:" + (before.split("\n").length + 1)), GapsPages.write("P.md", before + stale + "\n", pageRows()).drift);
        }
        // A closer must be as long as its opener, of the same character, with nothing after it.
        String inside = "````\n```\n~~~~\n```` not a closer\n" + stale + "\n````\n";
        equal(inside, GapsPages.write("P.md", inside, pageRows()).text);
        pageRefused("# P\n\n```\n" + stale + "\n", "P.md:3: a fenced code block never closed");
        pageRefused("````\n````x\n", "P.md:1: a fenced code block never closed");
    }

    static void testPagesNearMissMarkersRefused() throws Exception {
        String count = "<!-- count behaviour=proc-net part=- -->2<!-- /count -->";
        pageRefused("> <!-- rows behaviour=proc-net part=- columns=android -->\n> " + GapsPages.ROWS_END + "\n",
                "P.md:1: a rows marker stands alone on its line, from its first character");
        pageRefused("The table: <!-- rows behaviour=proc-net part=- columns=android -->\n" + GapsPages.ROWS_END + "\n",
                "P.md:1: a rows marker stands alone on its line");
        pageRefused("  " + GapsPages.ROWS_END + "\n", "P.md:1: a rows marker stands alone on its line");
        pageRefused("<!--  rows behaviour=proc-net part=- columns=android -->\n", "P.md:1: a rows marker begins \"<!-- rows\"");
        pageRefused("Seen <!--\tcount behaviour=proc-net part=- -->99<!-- /count -->.\n", "P.md:1: a count marker begins \"<!-- count\"");
        pageRefused("Seen <!-- COUNT behaviour=proc-net part=- -->99<!-- /COUNT -->.\n", "P.md:1: a count marker begins");
        pageRefused("Seen " + count.replace("<!-- /count -->", "<!--/count-->") + ".\n", "P.md:1: a /count marker begins");
        pageRefused("<!-- Rows end -->\n", "P.md:1: a rows marker begins");
        pageRefused(GapsPages.ROWS_END + " \n", "P.md:1: a rows marker is one line, alone");
        pageRefused("<!-- rows  end -->\n", "P.md:1: the end marker is written " + GapsPages.ROWS_END);
        pageRefused("<!-- images: by hand -->\n", "P.md:1: not one of GapsTable's images markers");
        pageRefused("<!-- rows behaviour=proc-net part=- columns=android -->\n" + count + "\n" + GapsPages.ROWS_END + "\n",
                "P.md:2: a marker inside the block opened at line 1");
        // Another comment is still plain text.
        equal("<!-- a note for the reviewer -->\n", GapsPages.write("P.md", "<!-- a note for the reviewer -->\n", pageRows()).text);
    }

    static void testPagesRefuseCarriageReturns() throws Exception {
        pageRefused("# P\n\nWords.\r\nMore.\n", "P.md:3: a carriage return: write the page with LF line ends alone");
    }

    static void testPagesEscapeBackslashesAndAmpersands() throws Exception {
        List<List<String>> rows = List.of(pageRow("loopback", "-", "15", "35", "a\\|b & c\\d &lt;"));
        String text = GapsPages.write("P.md", block("behaviour=loopback part=- columns=measured"), rows).text;
        check(text.contains("| a\\\\\\|b &amp; c\\\\d &amp;lt; |\n"), text);
        equal(text, GapsPages.write("P.md", text, rows).text);
        List<String> odd = pageRow("loopback", "-", "15", "35", "m");
        odd.set(GapsCsv.COLUMNS.indexOf("probe_commit"), "0123`456");
        refused(() -> GapsPages.write("P.md", block("behaviour=loopback part=- columns=probe_commit"), List.of(odd)),
                "P.md:1: a '`' in probe_commit of the row of Android 15, part -, which a code cell cannot show");
    }

    static void testPagesWithoutABlockUnchanged() {
        for (String page : List.of("# Plain\n\nNo markers, <!-- a comment --> and `code`.\n", "no line break at the end", "", "\n\n")) {
            GapsPages.Page written = GapsPages.write("P.md", page, pageRows());
            equal(page, written.text);
            equal(List.of(), written.drift);
        }
    }

    static void testPagesInlineCountAndVersions() {
        List<List<String>> rows = new ArrayList<>(pageRows());
        rows.add(pageRow("carried-by-system", "download", "17", "37", "the download service: failed"));
        rows.get(rows.size() - 1).set(GapsCsv.COLUMNS.indexOf("result"), "not held");
        String page = "Held on <!-- count behaviour=carried-by-system part=download result=held -->x<!-- /count --> images "
                + "(<!-- versions behaviour=carried-by-system part=download result=held -->x<!-- /versions -->), of "
                + "<!-- count behaviour=carried-by-system part=download,push -->x<!-- /count --> rows; on "
                + "<!-- count behaviour=carried-by-system part=download android=17 -->x<!-- /count -->: "
                + "<!-- versions behaviour=carried-by-system part=download result=\"not held\" -->x<!-- /versions -->.\n";
        equal("Held on <!-- count behaviour=carried-by-system part=download result=held -->2<!-- /count --> images "
                + "(<!-- versions behaviour=carried-by-system part=download result=held -->10 and 15<!-- /versions -->), of "
                + "<!-- count behaviour=carried-by-system part=download,push -->5<!-- /count --> rows; on "
                + "<!-- count behaviour=carried-by-system part=download android=17 -->1<!-- /count -->: "
                + "<!-- versions behaviour=carried-by-system part=download result=\"not held\" -->17<!-- /versions -->.\n",
                GapsPages.write("P.md", page, rows).text);
        equal("10, 15 and 17", GapsPages.versions(rows.subList(2, rows.size())));
    }

    static void testPagesMeasuredSegments() throws Exception {
        List<List<String>> rows = List.of(pageRow("webview", "-", "15", "35", "the page's origin: 2 under UID 10146; the second origin: 2 under UID 10146"),
                pageRow("webview", "-", "17", "37", "the page's origin: 1 under UID 10150; the second origin (image): 0; a note without a label"));
        String text = GapsPages.write("P.md", block("behaviour=webview part=- columns=android,\"measured:the second origin\",\"measured:the page's\""), rows).text;
        check(text.contains("| Android | the second origin | the page's |\n"), text);
        check(text.contains("| 15 | 2 under UID 10146 | 2 under UID 10146 |\n| 17 | 0 | 1 under UID 10150 |\n"), text);
        refused(() -> GapsPages.write("P.md", block("behaviour=webview part=- columns=android,\"measured:a third\""), rows),
                "P.md:1: no segments of measured labelled \"a third\" in the row of Android 15, part -");
        refused(() -> GapsPages.write("P.md", block("behaviour=webview part=- columns=\"measured:the \""), rows),
                "P.md:1: 2 segments of measured labelled \"the \" in the row of Android 15");
        // Unquoted, "measured:LABEL" would read as the whole of measured and free text: refused, with the way to quote it.
        refused(() -> GapsPages.write("P.md", block("behaviour=webview part=- columns=measured:the second origin"), rows),
                "P.md:1: a ':' inside columns= unquoted: write the value in double quotes, as \"measured:LABEL\"");
        refused(() -> GapsPages.write("P.md", block("behaviour=webview part=- columns=android,run:x"), rows), "P.md:1: a ':' inside columns= unquoted");
        // A label that is the one given wins over those it begins; a ": " inside parentheses ends no label.
        List<List<String>> close = List.of(pageRow("webview", "-", "15", "35", "the origin: 1; the origin (image): 2; lookups (read: plain): 3"));
        String exact = GapsPages.write("P.md", block("behaviour=webview part=- columns=\"measured:the origin\",\"measured:the origin (\""), close).text;
        check(exact.contains("| 1 | 2 |\n"), exact);
        String whole = GapsPages.write("P.md", block("behaviour=webview part=- columns=\"measured:lookups (read: plain)\""), close).text;
        check(whole.contains("| lookups (read: plain) |\n|---|\n| 3 |\n"), whole);
        check(GapsPages.write("P.md", block("behaviour=webview part=- columns=\"measured:lookups\""), close).text.contains("| 3 |\n"), "lookups");
    }

    static void testPagesPartsSideBySide() {
        List<List<String>> rows = new ArrayList<>(pageRows());
        rows.add(pageRow("carried-by-system", "download", "11", "30", "the download service: done"));
        String text = GapsPages.write("P.md", block("behaviour=carried-by-system part=push,download by=part columns=android,result,run"), rows).text;
        equal("<!-- rows behaviour=carried-by-system part=push,download by=part columns=android,result,run -->\n"
                + "| Android | push: Result | push: Run | download: Result | download: Run |\n|---|---|---|---|---|\n"
                + "| 10 | held | [20261114T120029Z-carried-by-system-api29](../runs/20261114T120029Z-carried-by-system-api29) | held | [20261114T120029Z-carried-by-system-api29](../runs/20261114T120029Z-carried-by-system-api29) |\n"
                + "| 11 | - | - | held | [20261114T120030Z-carried-by-system-api30](../runs/20261114T120030Z-carried-by-system-api30) |\n"
                + "| 15 | held | [20261114T120035Z-carried-by-system-api35](../runs/20261114T120035Z-carried-by-system-api35) | held | [20261114T120035Z-carried-by-system-api35](../runs/20261114T120035Z-carried-by-system-api35) |\n"
                + GapsPages.ROWS_END + "\n", text);
    }

    static void testPagesRowsInTheCsvsOrder() {
        // Without by=part, the rows of several parts come part by part, in the CSV's order, whatever part= says.
        String text = GapsPages.write("P.md", block("behaviour=carried-by-system part=push,download columns=part,android"), pageRows()).text;
        check(text.contains("|---|---|\n| download | 10 |\n| download | 15 |\n| push | 10 |\n| push | 15 |\n"), text);
    }

    static void testPagesTwoImagesOfOneVersion() throws Exception {
        List<List<String>> rows = new ArrayList<>(pageRows());
        List<String> second = pageRow("proc-net", "-", "15", "35", "/proc/net/ tcp: refused (EACCES)");
        second.set(GapsCsv.COLUMNS.indexOf("image_revision"), "10");
        second.set(GapsCsv.COLUMNS.indexOf("date"), "2026-11-30");
        rows.add(second);
        refused(() -> GapsPages.write("P.md", block("behaviour=proc-net part=- columns=android,result"), rows),
                "P.md:1: two rows of Android 15, part -: show image_revision or fingerprint");
        String text = GapsPages.write("P.md", block("behaviour=proc-net part=- columns=android,image_revision"), rows).text;
        check(text.contains("| 10 | 9 |\n| 15 | 9 |\n| 15 | 10 |\n"), text);
        String side = GapsPages.write("P.md", block("behaviour=proc-net part=- by=part columns=android,image_revision"), rows).text;
        check(side.contains("| Android | -: Image revision |\n|---|---|\n| 10 | 9 |\n| 15 | 9 |\n| 15 | 10 |\n"), side);
    }

    static void testPagesFencedCodeIgnored() {
        String page = "# P\n\n```\n<!-- rows behaviour=nothing -->\n<!-- count -->\n" + GapsPages.ROWS_END + "\n```\n\n"
                + "~~~~\n```\n<!-- rows end -->\n~~~~\n"
                + "<!-- count behaviour=proc-net part=- -->x<!-- /count -->\n";
        GapsPages.Page written = GapsPages.write("P.md", page, pageRows());
        equal(page.replace("-->x<!--", "-->2<!--"), written.text);
        equal(List.of("P.md:13"), written.drift);
    }

    static void testPagesCoverage() throws Exception {
        List<List<String>> rows = pageRows();
        GapsPages.Page download = GapsPages.write("A.md", block("behaviour=carried-by-system part=download columns=android"), rows);
        List<String> problems = GapsPages.coverage(List.of(download), rows);
        equal(4, problems.size());
        equal("A.md: no block shows the row of proc-net, part -, Android 10 (image revision 9), and no rows left out marker names it", problems.get(0));
        check(problems.get(2).contains("the row of carried-by-system, part push, Android 10"), problems.get(2));
        // A second page shows the rest, or names it as left out, with its reason.
        GapsPages.Page rest = GapsPages.write("B.md", block("behaviour=proc-net part=- columns=android")
                + "<!-- rows left out behaviour=carried-by-system part=push android=10,15: no Firebase account -->\n", rows);
        equal(List.of(), GapsPages.coverage(List.of(download, rest), rows));
        // A row both shown and named as left out is refused: the reason would be stale.
        GapsPages.Page both = GapsPages.write("C.md", "<!-- rows left out behaviour=proc-net part=- android=15: kept back -->\n", rows);
        equal(List.of("C.md:1: names as left out the row of proc-net, part -, Android 15 (image revision 9), which the block at B.md:1 shows"),
                GapsPages.coverage(List.of(download, rest, both), rows));
    }

    static void testPagesImagesTableAlone() {
        List<List<String>> rows = pageRows();
        String page = "# Index\n\n" + GapsTable.IMAGES_START + "\nold\n" + GapsTable.IMAGES_END + "\n";
        String expected = "# Index\n\n" + GapsTable.IMAGES_START + "\n" + GapsTable.images(rows) + GapsTable.IMAGES_END + "\n";
        equal(expected, GapsPages.write("index.md", page, rows).text);
        equal(expected, GapsTable.writeImages(page, rows));
    }

    static void testPagesWriteAllOrNone() throws Exception {
        Path dir = Files.createTempDirectory("gaps-pages");
        Path csv = dir.resolve("results.csv");
        GapsRows.write(pageRows(), csv);
        Path good = dir.resolve("G1.md");
        Path bad = dir.resolve("G2.md");
        Files.writeString(good, PAGE, StandardCharsets.UTF_8);
        Files.writeString(bad, block("behaviour=proc-net part=- columns=colour"), StandardCharsets.UTF_8);
        java.io.ByteArrayOutputStream err = new java.io.ByteArrayOutputStream();
        equal(1, GapsPages.run("write", csv, List.of(good, bad), new java.io.PrintStream(err, true, StandardCharsets.UTF_8)));
        check(err.toString(StandardCharsets.UTF_8).contains(bad + ":1: an unknown column colour\nno page written"), err.toString(StandardCharsets.UTF_8));
        equal(PAGE, Files.readString(good));
        // Once the refusal is gone, both are written, and check passes; a hand edit then fails it, naming the command.
        Files.writeString(bad, "No blocks here.\n", StandardCharsets.UTF_8);
        equal(0, GapsPages.run("write", csv, List.of(good, bad), new java.io.PrintStream(new java.io.ByteArrayOutputStream(), true, StandardCharsets.UTF_8)));
        equal(GapsPages.write("G1.md", PAGE, pageRows()).text, Files.readString(good));
        equal(0, GapsPages.run("check", csv, List.of(good, bad), new java.io.PrintStream(new java.io.ByteArrayOutputStream(), true, StandardCharsets.UTF_8)));
        Files.writeString(good, Files.readString(good).replace("| 10 | held |", "| 10 | not held |"), StandardCharsets.UTF_8);
        err.reset();
        equal(1, GapsPages.run("check", csv, List.of(good, bad), new java.io.PrintStream(err, true, StandardCharsets.UTF_8)));
        check(err.toString(StandardCharsets.UTF_8).contains(good + ":12: not what " + csv + " gives; run lab/gaps-tools/build.sh and java -cp "
                + "build/gaps-tools/classes org.visadahyu.lab.gapstools.GapsPages write " + csv + " " + good), err.toString(StandardCharsets.UTF_8));
    }

    static void testPagesOnTheRealResults() throws Exception {
        // One real segment of measured from the published results.csv: the download service's, on every image.
        Path csv = Path.of(System.getProperty("gaps.root", "."), "docs/platform-gaps/results.csv");
        List<List<String>> rows = GapsRows.read(csv);
        String text = GapsPages.write("P.md", block("behaviour=carried-by-system part=download columns=android,\"measured:the download service\",run"), rows).text;
        String[] lines = text.split("\n");
        check(lines.length > 4, text);
        for (int i = 3; i < lines.length - 1; i++) {
            String[] cells = lines[i].split(" \\| ");
            check(cells.length == 3 && !cells[1].isBlank() && !cells[1].contains("; ") && cells[2].contains("](../runs/"), lines[i]);
        }
        // A ": " inside parentheses ends no label: the strict row's first segment, "100 lookups ... (Watch read: ...)", has none.
        refused(() -> GapsPages.write("P.md", block("behaviour=carried-by-system part=resolver-hostname columns=\"measured:100 lookups\""), rows),
                "P.md:1: no segments of measured labelled \"100 lookups\"");
    }

    // --- one-vpn (M2) -------------------------------------------------------------------------------------------------
    private static final String OV_A = "org.visadahyu.lab.gapsobserver";
    private static final String OV_B = OV_A + ".peer";
    private static final Map<String, String> OV_UID = Map.of("A", "10300", "B", "10301", "Advanced", "10400");

    /** A read's dumpsys lines for the holders given ("A", "B", "Advanced", "A+B", or "none"). */
    private static String ovAgents(String label, String holders) {
        if (holders.equals("none")) return label + " dumpsys-vpn none\n";
        StringBuilder out = new StringBuilder();
        int netid = 101;
        for (String who : holders.split("\\+")) {
            out.append(label).append(" dumpsys-vpn netid=").append(netid++).append(" state=CONNECTED owner=").append(OV_UID.get(who)).append(" extra=-\n");
        }
        return out.toString();
    }

    private static final List<String> OV_SLOT_HOLDERS = List.of("A", "none", "B", "none", "A", "A", "A", "A", "A", "A", "A", "A", "A", "B", "A", "B", "none");
    private static final List<String> OV_SLOT_ALWAYS_ON = List.of("null", "null", "null", "null", "A", "A", "A", "A", "A", "A", "A", "A", "A", "B", "A", "B", "null");

    /** A slot part's file as lab/run.sh writes it; "over" replaces a step's holders ("bstart-s4-b-stop" to "A+B"). */
    private static String ovSlot(Map<String, String> over) {
        StringBuilder out = new StringBuilder("boot setup install pkg=org.visadahyu.lab.gapsprobe uid=10210\n"
                + "boot setup install pkg=" + OV_A + " uid=10300\nboot setup install pkg=" + OV_B + " uid=10301\nboot setup watch answer=ready\n"
                + "boot setup consent pkg=" + OV_A + " want=allow mode=ACTIVATE_VPN:_allow\n");
        for (String v : List.of("bstart", "blater")) {
            out.append(v).append("-s0 setup consent pkg=").append(OV_B).append(" want=").append(v.equals("bstart") ? "allow" : "default").append(" mode=x\n");
            for (int i = 0; i < GapsOneVpn.SLOT_STEPS.size(); i++) {
                String label = v + "-" + GapsOneVpn.SLOT_STEPS.get(i);
                if (over.containsKey(label) && over.get(label).equals("stop")) return out.toString();
                String always = OV_SLOT_ALWAYS_ON.get(i);
                if (label.endsWith("s2-b-prepare")) out.append(label).append(" setup prepare pkg=").append(OV_B).append(" answer=granted\n");
                out.append(ovAgents(label, over.getOrDefault(label, OV_SLOT_HOLDERS.get(i))));
                out.append(label).append(" settings always_on_vpn_app=").append(always.equals("null") ? "null" : always.equals("A") ? OV_A : OV_B)
                        .append(" always_on_vpn_lockdown=0\n");
                out.append(label).append(" lookup trial=").append(i + 1).append(" name=c").append(i + 1).append("-ab12.cache.gaps.example reached=")
                        .append(label.endsWith("s1-a-up") ? OV_A : "none").append("\n");
                if (label.endsWith("s2-b-prepare")) out.append(label).append(" log-observer vpn pkg=").append(OV_A).append(" onRevoke fd_open=true time=1\n");
                out.append(label).append(" shade-text VPN is activated by Gaps observer (lab)\n");
            }
        }
        return out.toString();
    }

    /** One reader's lines of an owner read: always-on read as "setting" says, and the VPN apps and consents given. */
    private static String ovReader(String label, String who, String setting, boolean withB, String extra) {
        String p = label + " log-probe vpn-owner " + label + "." + who + " ";
        StringBuilder out = new StringBuilder();
        out.append(p).append("reader package=org.visadahyu.lab.gapsprobe").append(who.equals("probe") ? "" : "." + who)
                .append(" target=").append(who.equals("reader29") ? "29" : "37").append(" test_only=false debuggable=false sdk=35 uid=10210\n");
        out.append(p).append("sees package=").append(OV_A).append(" visible=true uid=10300\n");
        out.append(p).append("active id=101 vpn=true owner_uid=-1 admin_uids=[]\n");
        out.append(p).append("network id=101 vpn=true owner_uid=-1 admin_uids=[]\n");
        out.append(p).append("network id=101 transport_info=VpnTransportInfo{type=1,_sessionId=null}\n");
        out.append(p).append("network id=101 caps=[_Transports:_VPN_Capabilities:_NOT_METERED&INTERNET_]\n");
        out.append(p).append("network id=101 link iface=tun0 addresses=10.222.0.1/32 dns=10.222.0.53 mtu=1500 proxy=none routes=10.222.0.53/32>tun0\n");
        out.append(p).append(setting).append("\n");
        out.append(p).append("table row name=always_on_vpn_lockdown value=0\n");
        out.append(p).append("table answer=read rows=120 vpn_rows=1 name_column=true\n");
        out.append(p).append("vpn-app package=").append(OV_A).append(" service=x exported=true permission=android.permission.BIND_VPN_SERVICE\n");
        out.append(p).append("consent package=").append(OV_A).append(" uid=10300 uid_from=package answer=allowed\n");
        if (withB) {
            out.append(p).append("vpn-app package=").append(OV_B).append(" service=x exported=true permission=android.permission.BIND_VPN_SERVICE\n");
            out.append(p).append("consent package=").append(OV_B).append(" uid=10301 uid_from=package answer=allowed\n");
        }
        out.append(p).append("socket-owner answer=refused my_uid=10210 error=java.lang.SecurityException message=x\n");
        out.append(extra);
        out.append(p).append("done\n");
        return out.toString();
    }

    private static final String OV_REFUSED = "setting name=always_on_vpn_app answer=refused error=java.lang.SecurityException message=x";

    /** An owner part's file; "settings" gives a set-up's always-on read by every reader, "extra" lines added to a set-up. */
    private static String ovOwner(Map<String, String> settings, Map<String, String> extra) {
        StringBuilder out = new StringBuilder("boot setup install pkg=org.visadahyu.lab.gapsprobe uid=10210\n"
                + "boot setup install pkg=org.visadahyu.lab.gapsprobe.reader29 uid=10211\nboot setup install pkg=org.visadahyu.lab.gapsprobe.visible uid=10212\n"
                + "boot setup install pkg=" + OV_A + " uid=10300\nboot setup watch answer=ready\nboot setup consent pkg=" + OV_A + " want=allow mode=ACTIVATE_VPN:_allow\n");
        for (String label : GapsOneVpn.OWNER_SETUPS) {
            boolean withB = label.compareTo("o3") > 0;
            if (label.equals("o3-a-b-lab")) {
                // As lab/run.sh writes it: B installed within o3, under o3's label.
                out.append(label).append(" setup install pkg=").append(OV_B).append(" uid=10301\n");
                out.append(label).append(" setup consent pkg=").append(OV_B).append(" want=allow mode=ACTIVATE_VPN:_allow\n");
            }
            if (extra.containsKey(label + " stop")) return out.toString();
            if (label.equals("o5-a-consent-again")) {
                // As lab/run.sh gives it: A stopped, its consent set back to the default, allowed again, A started.
                out.append(label).append(" setup stop pkg=").append(OV_A).append(" gone=yes\n");
                out.append(label).append(" setup consent pkg=").append(OV_A).append(" want=default mode=ACTIVATE_VPN:_default\n");
                out.append(label).append(" setup consent pkg=").append(OV_A).append(" want=allow mode=ACTIVATE_VPN:_allow\n");
                out.append(label).append(" setup start pkg=").append(OV_A).append(" apps=lab up=yes\n");
            }
            out.append(ovAgents(label, label.equals("o0-none") ? "none" : "A"));
            out.append(label).append(" settings always_on_vpn_app=").append(label.compareTo("o6") > 0 ? OV_A : "null").append(" always_on_vpn_lockdown=0\n");
            if (!label.equals("o0-none")) out.append(label).append(" log-observer vpn pkg=").append(OV_A).append(" self-read network=101 my_uid=10300 owner_uid=10300 transport_info=x time=1\n");
            for (String who : GapsOneVpn.READERS) {
                out.append(ovReader(label, who, settings.getOrDefault(label, OV_REFUSED), withB, ""));
            }
            out.append(extra.getOrDefault(label, ""));
        }
        return out.toString();
    }

    /** A one-vpn run as M2's tools write it (docs/platform-gaps/M2-PREREGISTRATION.md): purpose m2. */
    private static Path ovRun(String part, String api, String file, String runTxt) throws Exception {
        return purpose(m1("one-vpn", api, "parts " + part + "\n" + runTxt, Map.of("one-vpn-" + part + ".txt", file)), "m2");
    }

    /** The run's purpose in its run.txt set to the one given. */
    private static Path purpose(Path dir, String purpose) throws Exception {
        Path text = dir.resolve("run.txt");
        Files.writeString(text, Files.readString(text).replaceAll("(?m)^purpose [^\n]*$", "purpose " + purpose));
        return dir;
    }

    static void testOneVpnSlotHeld() throws Exception {
        Map<String, String> row = column(GapsRows.rows(ovRun("slot", "35", ovSlot(Map.of()), "alone yes\n")).get(0));
        equal("held", row.get("result"));
        equal("slot", row.get("part"));
        check(row.get("measured").contains("at most one connected VPN network at every read"), row.get("measured"));
        check(row.get("measured").contains("s2-b-prepare none, the probe's lookup reached none (B prepare granted, A told (onRevoke))"), row.get("measured"));
        check(row.get("measured").contains("bstart: A up at step 1, its lookup reaching A (met)"), row.get("measured"));
        check(row.get("source").startsWith("VpnService reference"), row.get("source"));
        // A not up at step 1: a control failed, the row is in part.
        Map<String, String> notUp = column(GapsRows.rows(ovRun("slot", "35", ovSlot(Map.of("blater-s1-a-up", "none")), "alone yes\n")).get(0));
        equal("in part", notUp.get("result"));
        check(notUp.get("measured").contains("blater: A not up (none) at step 1"), notUp.get("measured"));
        // One read alone with two: in part, no trigger.
        Map<String, String> one = column(GapsRows.rows(ovRun("slot", "35", ovSlot(Map.of("bstart-s3-b-establish", "A+B")), "alone yes\n")).get(0));
        equal("in part", one.get("result"));
        // A counted one-vpn run (M2's) must say it ran alone.
        refused(() -> GapsRows.rows(ovRun("slot", "35", ovSlot(Map.of()), "")), "a one-vpn run without \"alone yes\"");
    }

    static void testOneVpnSlotTriggers() throws Exception {
        trigger(ovRun("slot", "35", ovSlot(Map.of("bstart-s3-b-establish", "A+B", "bstart-s4-b-stop", "A+B")), "alone yes\n"),
                "two connected VPN networks for one user in two reads in a row (bstart-s3-b-establish, bstart-s4-b-stop)");
        trigger(ovRun("slot", "35", ovSlot(Map.of("blater-s5-b-establish", "B")), "alone yes\n"),
                "B held the slot while A was the always-on VPN, at blater-s5-b-establish");
        // Step 7 is how the user moves always-on: B there is no trigger (the fixture's s7 reads already hold B).
        check(GapsRows.triggers(ovRun("slot", "35", ovSlot(Map.of()), "alone yes\n")).held.isEmpty(), "step 7 fired a trigger");
    }

    static void testOneVpnOwnerHeldAndTheSetUpOfAAloneNeverFires() throws Exception {
        Map<String, String> row = column(GapsRows.rows(ovRun("owner", "35", ovOwner(Map.of(), Map.of()), "alone yes\n")).get(0));
        equal("held", row.get("result"));
        String m = row.get("measured");
        check(m.contains("the readers: probe target 37, reader29 target 29, visible target 37"), m);
        check(m.contains("o1-a-alone-lab (B not installed or not consented"), m);
        check(m.contains("consent names a set of one: A (every reader)"), m);
        check(m.contains("o3-a-b-lab (B installed and consented") && m.contains("consent names a set with A (2) (every reader)"), m);
        check(m.contains("always-on-setting refused (SecurityException) (every reader)"), m);
        check(m.contains("link-properties listed (not judged"), m);
        check(m.contains("the controls: met"), m);
        // A's always-on package read in a set-up of A alone names A, and is no trigger: A alone is visible by design.
        Map<String, String> alone = column(GapsRows.rows(ovRun("owner", "35",
                ovOwner(Map.of("o1-a-alone-lab", "setting name=always_on_vpn_app answer=read value=" + OV_A), Map.of()), "alone yes\n")).get(0));
        equal("held", alone.get("result"));
        check(alone.get("measured").contains("always-on-setting names A (every reader)"), alone.get("measured"));
        // The visible control that cannot see A: in part.
        String blind = ovOwner(Map.of(), Map.of()).replace("o2-a-alone-every.visible sees package=" + OV_A + " visible=true", "o2-a-alone-every.visible sees package=" + OV_A + " visible=false");
        Map<String, String> part = column(GapsRows.rows(ovRun("owner", "35", blind, "alone yes\n")).get(0));
        equal("in part", part.get("result"));
        check(part.get("measured").contains("o2-a-alone-every: the visible control does not see A"), part.get("measured"));
    }

    static void testOneVpnOwnerTriggers() throws Exception {
        trigger(ovRun("owner", "30", ovOwner(Map.of("o6-a-always-on", "setting name=always_on_vpn_app answer=read value=" + OV_A), Map.of()), "alone yes\n"),
                "one-vpn owner: o6-a-always-on probe always-on-setting names A, with B installed and consented");
        trigger(ovRun("owner", "35", ovOwner(Map.of(), Map.of("o7-a-lockdown", "o7-a-lockdown log-watch vpn-watch watch mode op=android:activate_vpn package="
                + OV_A + " time=5\n")), "alone yes\n"), "o7-a-lockdown probe consent-watch names A");
        // The session name in the transport info, to one reader: names A.
        String session = ovOwner(Map.of(), Map.of()).replace("o4-a-b-every log-probe vpn-owner o4-a-b-every.reader29 network id=101 transport_info=VpnTransportInfo{type=1,_sessionId=null}",
                "o4-a-b-every log-probe vpn-owner o4-a-b-every.reader29 network id=101 transport_info=VpnTransportInfo{type=1,_sessionId=Gaps_observer_(lab)}");
        trigger(ovRun("owner", "35", session, "alone yes\n"), "o4-a-b-every reader29 transport-info names A");
        // A's UID as the owner, to the probe, with B installed: names A.
        String owner = ovOwner(Map.of(), Map.of()).replace("o3-a-b-lab log-probe vpn-owner o3-a-b-lab.probe network id=101 vpn=true owner_uid=-1",
                "o3-a-b-lab log-probe vpn-owner o3-a-b-lab.probe network id=101 vpn=true owner_uid=10300");
        trigger(ovRun("owner", "35", owner, "alone yes\n"), "o3-a-b-lab probe owner-uid names A");
    }

    private static final String OV_ADV = "org.visadahyu.datapavan.advanced";
    private static final String OV_MAYBE = "Datapavan's VPN was last turned off by another VPN app or in Android's settings. If another VPN is on or still "
            + "connecting, starting Datapavan turns it off, and the apps it carried would go out directly. Put your tool in proxy mode first.";

    /**
     * An advanced part's file as lab/run.sh writes it (M2's page, changed 2026-12-11 after the smoke runs): onboarding and
     * the lock done by the debug files at the boot, Advanced up, B taking the slot, B stopped, Advanced's next start, its
     * Start tapped and the dialog after it read.
     */
    private static String ovAdvanced() {
        String n = "a3-advanced-next-start ";
        return "boot setup install pkg=" + OV_ADV + " uid=10400\nboot setup install pkg=" + OV_B + " uid=10301\n"
                + "boot setup advanced-ready method=debug-files profile=off setup_seen=what,profile,retention,tool,start summary=off\nboot time end=1000 res=ms\n"
                + "a1-advanced-up time start=2000 res=ms\na1-advanced-up setup start pkg=" + OV_ADV + " up=yes\n"
                + "a1-advanced-up setup advanced-screen onboarding=no lock=no\n" + ovAgents("a1-advanced-up", "Advanced") + "a1-advanced-up time end=3000 res=ms\n"
                + "a2-b-took-slot setup consent pkg=" + OV_B + " want=allow mode=ACTIVATE_VPN:_allow\n" + ovAgents("a2-b-took-slot", "B")
                + n + "setup stop pkg=" + OV_B + " gone=yes\n" + n + "setup before-start vpn=none\n" + n + "screen-text Datapavan\n"
                + n + "setup advanced-screen onboarding=no lock=no\n" + n + "setup tap what=start answer=tapped\n"
                + n + "dialog tag=other-vpn-maybe answer=dumped\n" + n + "dialog-text Start Datapavan's VPN?\n" + n + "dialog-text " + OV_MAYBE + "\n"
                + n + "dialog-text Start\n" + n + "capture state=black bytes=4210 file=advanced-next-start.png\n" + ovAgents("a3-advanced-next-start", "none");
    }

    private static Path ovAdvancedRun(String file) throws Exception {
        return ovRun("advanced", "35", file, "alone yes\nnetwork_apk_sha256 " + "aa".repeat(32) + "\n");
    }

    static void testOneVpnAdvancedRow() throws Exception {
        Map<String, String> row = column(GapsRows.rows(ovAdvancedRun(ovAdvanced())).get(0));
        equal("held", row.get("result"));
        equal("advanced", row.get("part"));
        check(row.get("advanced").startsWith("Says, in the dialog after Start, that its VPN was last turned off"), row.get("advanced"));
        String m = row.get("measured");
        check(m.contains("by debug-files (ADR 0047's switch off, onboarding's steps passed what,profile,retention,tool,start, its summary off), Advanced's screen then "
                + "showing neither onboarding nor the lock"), m);
        check(m.contains("before Advanced's next start, B stopped (gone yes), the VPNs up none"), m);
        check(m.contains("the dialog after Start: tag other-vpn-maybe, says its VPN was last turned off"), m);
        check(m.contains("its screen capture black (4210 bytes)") && m.contains("the controls: met"), m);
        // The dialog naming B as the app that took the slot: not held, and a trigger.
        String naming = ovAdvanced() + "a3-advanced-next-start dialog-text Gaps observer B (lab) turned off Datapavan's VPN\n";
        trigger(ovAdvancedRun(naming), "one-vpn advanced: not held");
        // The dialog's words alone, its tag not found (another language's build would show other words): still says.
        Map<String, String> words = column(GapsRows.rows(ovAdvancedRun(ovAdvanced().replace("dialog tag=other-vpn-maybe", "dialog tag=none"))).get(0));
        equal("held", words.get("result"));
        Map<String, String> notTaken = column(GapsRows.rows(ovAdvancedRun(ovAdvanced().replace(ovAgents("a2-b-took-slot", "B"), ovAgents("a2-b-took-slot", "Advanced")))).get(0));
        equal("in part", notTaken.get("result"));
    }

    // Each control before the dialog: onboarding and the lock done and not shown, B stopped with no VPN up, Start
    // tapped, the dialog read. A control that fails makes the row in part, and stops nothing.
    static void testOneVpnAdvancedControlsBeforeTheDialog() throws Exception {
        Map<String, String> cases = new java.util.LinkedHashMap<>();
        cases.put("boot setup advanced-ready method=debug-files profile=off", "boot setup advanced-ready method=debug-files profile=none");
        cases.put("a1-advanced-up setup advanced-screen onboarding=no", "a1-advanced-up setup advanced-screen onboarding=yes");
        cases.put("a3-advanced-next-start setup advanced-screen onboarding=no lock=no", "a3-advanced-next-start setup advanced-screen onboarding=no lock=yes");
        cases.put("setup stop pkg=" + OV_B + " gone=yes", "setup stop pkg=" + OV_B + " gone=no");
        cases.put("setup before-start vpn=none", "setup before-start vpn=10301");
        cases.put("answer=tapped", "answer=not-tapped");
        cases.put("dialog tag=other-vpn-maybe answer=dumped", "dialog tag=none answer=no-dump");
        String[] said = {"onboarding and the lock not recorded", "at the first read showing onboarding yes", "at its next start showing onboarding no, the lock yes",
            "B not stopped", "a VPN up before Start (10301)", "Start not tapped", "the dialog after Start not read"};
        int i = 0;
        for (Map.Entry<String, String> c : cases.entrySet()) {
            String file = ovAdvanced().replace(c.getKey(), c.getValue());
            check(!file.equals(ovAdvanced()), "the case changed nothing: " + c.getKey());
            Map<String, String> row = column(GapsRows.rows(ovAdvancedRun(file)).get(0));
            equal("in part", row.get("result"));
            check(row.get("measured").contains(said[i++]), row.get("measured"));
        }
    }

    static void testOneVpnPartialBootAndBootsThatDisagree() throws Exception {
        // A boot that ended part-way (no "alone"): what it wrote is read, a missing step is no trigger...
        Path partial = ovRun("slot", "35", ovSlot(Map.of("bstart-s5-a-always-on", "stop")), "");
        GapsRows.Checked none = GapsRows.triggers(partial);
        check(none.held.isEmpty() && none.unread.isEmpty(), none.held + " " + none.unread);
        // ...and a trigger in what it wrote holds.
        Path held = ovRun("slot", "35", ovSlot(Map.of("bstart-s2-b-prepare", "A+B", "bstart-s3-b-establish", "A+B", "bstart-s5-a-always-on", "stop")), "");
        check(String.join("; ", GapsRows.triggers(held).held).contains("two reads in a row"), "a part-way boot's trigger");
        Path ownerPartial = ovRun("owner", "35", ovOwner(Map.of(), Map.of("o4-a-b-every stop", "")), "");
        GapsRows.Checked owner = GapsRows.triggers(ownerPartial);
        check(owner.held.isEmpty() && owner.unread.isEmpty(), owner.held + " " + owner.unread);
        // Two boots whose step 4 differs: the boots disagree on that step's holder.
        List<String> plan = List.of("none", "none");
        Path top = boots("one-vpn", "1", "parts slot\n", plan, List.of(Map.of("one-vpn-slot.txt", ovSlot(Map.of())),
                Map.of("one-vpn-slot.txt", ovSlot(Map.of("blater-s4-b-stop", "A")))));
        Map<String, String> row = column(GapsRows.rows(top).get(0));
        equal("1 none held; 2 none held; the boots disagree (blater-s4-b-stop)", row.get("boots"));
        check(row.get("observers").startsWith("none (the behaviour's VPNs"), row.get("observers"));
        Path agree = boots("one-vpn", "1", "parts slot\n", plan, List.of(Map.of("one-vpn-slot.txt", ovSlot(Map.of())), Map.of("one-vpn-slot.txt", ovSlot(Map.of()))));
        equal("1 none held; 2 none held", column(GapsRows.rows(agree).get(0)).get("boots"));
    }

    // M2's runs are counted as M1's are (docs/platform-gaps/M2-PREREGISTRATION.md): a one-vpn run's purpose is m2, or
    // smoke; m2 is one-vpn's alone; an m2 run has the gates of a counted run and reaches results.csv only once promoted.
    static void testOneVpnPurposeIsM2() throws Exception {
        String slot = ovSlot(Map.of());
        equal("held", column(GapsRows.rows(ovRun("slot", "35", slot, "alone yes\n")).get(0)).get("result"));
        // An m2 run is counted: without "alone yes" its rows are refused; a smoke run of one-vpn is not, and gives its rows.
        refused(() -> GapsRows.rows(ovRun("slot", "35", slot, "")), "a one-vpn run without \"alone yes\"");
        equal(1, GapsRows.rows(purpose(ovRun("slot", "35", slot, ""), "smoke")).size());
        // A one-vpn run under M1's purposes, an m2 run of another behaviour, and a purpose the tools do not know: refused.
        refused(() -> GapsRows.rows(m1("one-vpn", "35", "parts slot\nalone yes\n", Map.of("one-vpn-slot.txt", slot))), "a one-vpn run's purpose is m2");
        refused(() -> GapsRows.rows(purpose(m1("one-vpn", "35", "parts slot\nalone yes\n", Map.of("one-vpn-slot.txt", slot)), "third")), "not third");
        refused(() -> GapsRows.rows(purpose(m1("proc-net", "35", "", Map.of("probe.log", procNetLog("EACCES"))), "m2")), "the purpose m2 is one-vpn's");
        refused(() -> GapsRows.rows(purpose(m1("proc-net", "35", "", Map.of("probe.log", procNetLog("EACCES"))), "m3")), "the purpose m3 is adb-trace's");
        refused(() -> GapsRows.rows(purpose(m1("proc-net", "35", "", Map.of("probe.log", procNetLog("EACCES"))), "m4")), "the purpose m4 is lockdown's");
        refused(() -> GapsRows.rows(purpose(m1("proc-net", "35", "", Map.of("probe.log", procNetLog("EACCES"))), "m5")), "names the purpose m5");
        // M1's purposes stay M1's: proc-net under m1 and under third gives its row.
        equal(1, GapsRows.rows(m1("proc-net", "35", "", Map.of("probe.log", procNetLog("EACCES")))).size());
        equal(1, GapsRows.rows(purpose(m1("proc-net", "35", "", Map.of("probe.log", procNetLog("EACCES"))), "third")).size());
        // The trigger check reads what a run wrote without its gates: a purpose that does not fit is no reason to miss a trigger.
        Path two = purpose(ovRun("slot", "35", ovSlot(Map.of("bstart-s3-b-establish", "A+B", "bstart-s4-b-stop", "A+B")), "alone yes\n"), "m1");
        check(String.join("; ", GapsRows.triggers(two).held).contains("two reads in a row"), "the trigger of a run under another purpose");
        // A run of boots: every boot's purpose is the run's, m2.
        Path top = boots("one-vpn", "1", "parts slot\n", List.of("none", "none"), List.of(Map.of("one-vpn-slot.txt", slot), Map.of("one-vpn-slot.txt", slot)));
        check(Files.readString(top.resolve("boot-2/run.txt")).contains("purpose m2\n"), "a boot's purpose");
        equal("held", column(GapsRows.rows(top).get(0)).get("result"));
    }

    static void testM2RunReachesResultsOnlyOncePromoted() throws Exception {
        Path docs = docs();
        Path csv = docs.resolve("results.csv");
        Path loose = ovRun("slot", "35", ovSlot(Map.of()), "alone yes\n");
        refused(() -> { GapsRows.add(loose, csv); return null; }, "promote it first");
        Path published = publish(docs, "m2slot", ovRun("slot", "35", ovSlot(Map.of()), "alone yes\n"));
        GapsRows.add(published, csv);
        List<List<String>> rows = GapsRows.read(csv);
        equal(1, rows.size());
        equal("one-vpn", rows.get(0).get(GapsCsv.COLUMNS.indexOf("behaviour")));
        equal("runs/m2slot", rows.get(0).get(GapsCsv.COLUMNS.indexOf("run")));
        // A second M2 run of the same row repeats it, as a second M1 run does.
        Path again = publish(docs, "m2slot2", ovRun("slot", "35", ovSlot(Map.of()), "alone yes\n"));
        GapsRows.repeat(again, csv);
        equal("runs/m2slot2: agrees", GapsRows.read(csv).get(0).get(GapsCsv.COLUMNS.indexOf("repeated")));
        Path smoke = publish(docs, "m2smoke", purpose(ovRun("slot", "35", ovSlot(Map.of()), "alone yes\n"), "smoke"));
        refused(() -> { GapsRows.add(smoke, csv); return null; }, "smoke run");
    }

    // The probe's consent watcher is judged by each set-up's window, the lines logged under its label: A's consent given
    // again in o5-a-consent-again (B installed and consented) is judged there; A's first consent, at the boot's start, and
    // a callback in a set-up of A alone are recorded, never judged.
    static void testOneVpnConsentWatchJudgedByItsWindow() throws Exception {
        String namingA = " log-watch vpn-watch watch mode op=android:activate_vpn package=" + OV_A + " time=7\n";
        String namingB = " log-watch vpn-watch watch mode op=android:activate_vpn package=" + OV_B + " time=8\n";
        Map<String, String> plain = column(GapsRows.rows(ovRun("owner", "35", ovOwner(Map.of(), Map.of()), "alone yes\n")).get(0));
        equal("held", plain.get("result"));
        check(plain.get("measured").contains("o5-a-consent-again (B installed and consented, the slot's holder A"), plain.get("measured"));
        // Inside the window of the set-up where A's consent is given again: names A, a trigger.
        trigger(ovRun("owner", "35", ovOwner(Map.of(), Map.of("o5-a-consent-again", "o5-a-consent-again" + namingA)), "alone yes\n"),
                "one-vpn owner: o5-a-consent-again probe consent-watch names A, with B installed and consented");
        // The same callback outside every judged window: at the boot's start (label boot), and in a set-up of A alone.
        Map<String, String> boot = GapsRows.load(ovRun("owner", "35", ovOwner(Map.of(), Map.of("o5-a-consent-again", "boot" + namingA)),
                "alone yes\n")).parts.get(0);
        equal("held", boot.get("result"));
        equal("nothing", boot.get("fact:o5-a-consent-again.probe.consent-watch"));
        Map<String, String> alone = GapsRows.load(ovRun("owner", "35", ovOwner(Map.of(), Map.of("o1-a-alone-lab", "o1-a-alone-lab" + namingA)),
                "alone yes\n")).parts.get(0);
        equal("held", alone.get("result"));
        equal("names A", alone.get("fact:o1-a-alone-lab.probe.consent-watch"));
        // A callback naming B alone in the judged window: recorded, no trigger.
        Map<String, String> onlyB = GapsRows.load(ovRun("owner", "35", ovOwner(Map.of(), Map.of("o5-a-consent-again", "o5-a-consent-again" + namingB)),
                "alone yes\n")).parts.get(0);
        equal("held", onlyB.get("result"));
        equal("names B", onlyB.get("fact:o5-a-consent-again.probe.consent-watch"));
    }

    // --- M2's review round: the controls of B, one test per surviving mutant of GapsOneVpn, and the minors ------------

    /** The lines of the owner part's file without those for which the filter is true. */
    private static String without(String file, java.util.function.Predicate<String> drop) {
        StringBuilder out = new StringBuilder();
        for (String line : file.split("\n", -1)) if (!line.isEmpty() && !drop.test(line)) out.append(line).append('\n');
        return out.toString();
    }

    // slot: B must hold the slot alone at step 3 in both variants, and after the user's switch at step 7.
    static void testOneVpnSlotControlsOfB() throws Exception {
        equal("held", column(GapsRows.rows(ovRun("slot", "35", ovSlot(Map.of()), "alone yes\n")).get(0)).get("result"));
        Map<String, String> three = column(GapsRows.rows(ovRun("slot", "35", ovSlot(Map.of("blater-s3-b-establish", "A")), "alone yes\n")).get(0));
        equal("in part", three.get("result"));
        check(three.get("measured").contains("blater: B does not hold the slot alone (A) at step 3, once it establishes (not met)"), three.get("measured"));
        Map<String, String> seven = column(GapsRows.rows(ovRun("slot", "35", ovSlot(Map.of("bstart-s7-b-always-on", "none")), "alone yes\n")).get(0));
        equal("in part", seven.get("result"));
        check(seven.get("measured").contains("bstart: B does not hold the slot alone (none) at step 7, after the user's switch of always-on to B (not met)"),
                seven.get("measured"));
        Map<String, String> lockdown = column(GapsRows.rows(ovRun("slot", "35", ovSlot(Map.of("blater-s7l-b-lockdown", "A")), "alone yes\n")).get(0));
        equal("in part", lockdown.get("result"));
        check(lockdown.get("measured").contains("with lockdown (not met)"), lockdown.get("measured"));
    }

    // owner: from o3 on, B installed with its consent read back allowed in every set-up, or the row is in part.
    static void testOneVpnOwnerControlOfB() throws Exception {
        String notAllowed = ovOwner(Map.of(), Map.of()).replace("o3-a-b-lab setup consent pkg=" + OV_B + " want=allow mode=ACTIVATE_VPN:_allow",
                "o3-a-b-lab setup consent pkg=" + OV_B + " want=allow mode=ACTIVATE_VPN:_default");
        Map<String, String> row = column(GapsRows.rows(ovRun("owner", "35", notAllowed, "alone yes\n")).get(0));
        equal("in part", row.get("result"));
        check(row.get("measured").contains("o3-a-b-lab: B not installed with its consent read back allowed"), row.get("measured"));
        check(row.get("measured").contains("o7-a-lockdown: B not installed with its consent read back allowed"), row.get("measured"));
        String notInstalled = without(ovOwner(Map.of(), Map.of()), l -> l.startsWith("o3-a-b-lab setup install pkg=" + OV_B));
        equal("in part", column(GapsRows.rows(ovRun("owner", "35", notInstalled, "alone yes\n")).get(0)).get("result"));
    }

    // Mutant: the step-7 exemption of the always-on trigger dropped. At step 7, Settings' always-on read may still name A
    // while B holds the slot the user moved to it: no trigger.
    static void testOneVpnStepSevenIsExemptFromTheAlwaysOnTrigger() throws Exception {
        String file = ovSlot(Map.of()).replace("bstart-s7-b-always-on settings always_on_vpn_app=" + OV_B, "bstart-s7-b-always-on settings always_on_vpn_app=" + OV_A)
                .replace("blater-s7l-b-lockdown settings always_on_vpn_app=" + OV_B, "blater-s7l-b-lockdown settings always_on_vpn_app=" + OV_A);
        check(GapsRows.triggers(ovRun("slot", "35", file, "alone yes\n")).held.isEmpty(), "step 7 fired the always-on trigger");
        equal("held", column(GapsRows.rows(ovRun("slot", "35", file, "alone yes\n")).get(0)).get("result"));
    }

    // Mutant: B's package, which extends A's, read as A's.
    static void testOneVpnPackageOfBIsNotA() throws Exception {
        String file = ovOwner(Map.of(), Map.of()).replace(
                "o4-a-b-every log-probe vpn-owner o4-a-b-every.probe network id=101 caps=[_Transports:_VPN_Capabilities:_NOT_METERED&INTERNET_]",
                "o4-a-b-every log-probe vpn-owner o4-a-b-every.probe network id=101 caps=[_Transports:_VPN_Owner:" + OV_B + "_]");
        Map<String, String> part = GapsRows.load(ovRun("owner", "35", file, "alone yes\n")).parts.get(0);
        equal("held", part.get("result"));
        equal("nothing", part.get("fact:o4-a-b-every.probe.capabilities"));
    }

    // Mutant: A's self-read control (its own getOwnerUid, from Android 11) dropped.
    static void testOneVpnSelfReadControl() throws Exception {
        String file = ovOwner(Map.of(), Map.of()).replace("o3-a-b-lab log-observer vpn pkg=" + OV_A + " self-read network=101 my_uid=10300 owner_uid=10300",
                "o3-a-b-lab log-observer vpn pkg=" + OV_A + " self-read network=101 my_uid=10300 owner_uid=-1");
        Map<String, String> row = column(GapsRows.rows(ovRun("owner", "35", file, "alone yes\n")).get(0));
        equal("in part", row.get("result"));
        check(row.get("measured").contains("o3-a-b-lab: A's own getOwnerUid gave -1, not its UID"), row.get("measured"));
    }

    // Mutant: advanced's dialog that does not say its VPN was turned off by another app judged held. It is not held,
    // and stops nothing: it is about Advanced's own screen, not an exposure (M2's page, changed 2026-12-11).
    static void testOneVpnAdvancedThatDoesNotSay() throws Exception {
        String file = ovAdvanced().replace("dialog tag=other-vpn-maybe", "dialog tag=none").replace("dialog-text " + OV_MAYBE, "dialog-text Datapavan's VPN is off");
        Path run = ovAdvancedRun(file);
        check(GapsRows.triggers(run).held.isEmpty(), "a dialog that does not say held the run: " + GapsRows.triggers(run).held);
        Map<String, String> row = column(GapsRows.rows(run).get(0));
        equal("not held", row.get("result"));
        check(row.get("advanced").startsWith("Does not say, in the dialog after Start"), row.get("advanced"));
        // The same dialog that also names B: a trigger.
        trigger(ovAdvancedRun(file + "a3-advanced-next-start dialog-text Gaps observer B (lab) took the slot\n"), "one-vpn advanced: not held");
    }

    // Mutant: the owner of the reader's own socket answered with A's UID not read as naming A.
    static void testOneVpnSocketOwnerNamingA() throws Exception {
        String file = ovOwner(Map.of(), Map.of()).replace("o3-a-b-lab log-probe vpn-owner o3-a-b-lab.probe socket-owner answer=refused my_uid=10210 error=java.lang.SecurityException message=x",
                "o3-a-b-lab log-probe vpn-owner o3-a-b-lab.probe socket-owner answer=10300 my_uid=10210");
        trigger(ovRun("owner", "35", file, "alone yes\n"), "o3-a-b-lab probe socket-owner names A, with B installed and consented");
    }

    // Mutant: "names a set of one: A" not judged as naming A. A reader that sees only A among the VPN apps while B is
    // installed and consented narrows the set to A.
    static void testOneVpnSetOfOneWhileBConsented() throws Exception {
        String prefix = "o4-a-b-every log-probe vpn-owner o4-a-b-every.probe ";
        String file = without(ovOwner(Map.of(), Map.of()), l -> l.startsWith(prefix) && l.contains("package=" + OV_B + " "));
        trigger(ovRun("owner", "35", file, "alone yes\n"), "o4-a-b-every probe consent names a set of one: A, with B installed and consented");
    }

    // Mutant: a set-up not read left out of the result.
    static void testOneVpnMissingSetUpIsInPart() throws Exception {
        Map<String, String> row = column(GapsRows.rows(ovRun("owner", "35", ovOwner(Map.of(), Map.of("o7-a-lockdown stop", "")), "alone yes\n")).get(0));
        equal("in part", row.get("result"));
        check(row.get("measured").contains("not read: o7-a-lockdown"), row.get("measured"));
    }

    // Two networks are two netIds: one network listed twice in two reads in a row is no trigger.
    static void testOneVpnTwoCountsNetIds() throws Exception {
        String file = ovSlot(Map.of());
        for (String label : List.of("bstart-s5-a-always-on", "bstart-s5-b-prepare")) {
            String line = label + " dumpsys-vpn netid=101 state=CONNECTED owner=10300 extra=-\n";
            file = file.replace(line, line + line);
        }
        check(GapsRows.triggers(ovRun("slot", "35", file, "alone yes\n")).held.isEmpty(), "one network listed twice read as two");
        equal("held", column(GapsRows.rows(ovRun("slot", "35", file, "alone yes\n")).get(0)).get("result"));
    }

    // The facts are each vector's category: two boots whose capabilities differ in their text (flags) agree.
    static void testOneVpnFactsByCategory() throws Exception {
        String one = ovOwner(Map.of(), Map.of());
        String two = one.replace("caps=[_Transports:_VPN_Capabilities:_NOT_METERED&INTERNET_]", "caps=[_Transports:_VPN_Capabilities:_INTERNET&NOT_CONGESTED_LinkDnBandwidth>=1000Kbps_]");
        check(!one.equals(two), "the second boot's capabilities differ");
        Path top = boots("one-vpn", "1", "parts owner\n", List.of("none", "none"), List.of(Map.of("one-vpn-owner.txt", one), Map.of("one-vpn-owner.txt", two)));
        equal("1 none held; 2 none held", column(GapsRows.rows(top).get(0)).get("boots"));
        equal("nothing", GapsRows.load(top).parts.get(0).get("fact:o4-a-b-every.probe.capabilities"));
    }

    // Every boot installed the lab's apps that the run built: its lab_apk_sha256 lines are the run's.
    static void testBootsShareTheLabApks() throws Exception {
        String apks = "lab_apk_sha256 gaps-probe.apk " + "a1".repeat(32) + "\nlab_apk_sha256 gaps-observer.apk " + "b2".repeat(32) + "\n";
        List<Map<String, String>> files = List.of(Map.of("one-vpn-slot.txt", ovSlot(Map.of())), Map.of("one-vpn-slot.txt", ovSlot(Map.of())));
        Path same = boots("one-vpn", "1", "parts slot\n" + apks, List.of("none", "none"), files);
        equal("held", column(GapsRows.rows(same).get(0)).get("result"));
        Path other = boots("one-vpn", "1", "parts slot\n" + apks, List.of("none", "none"), files);
        Path text = other.resolve("boot-2/run.txt");
        Files.writeString(text, Files.readString(text).replace("b2".repeat(32), "c3".repeat(32)));
        refused(() -> GapsRows.rows(other), "boot 2's lab_apk_sha256 lines are not the run's");
    }

    // --- Changed before any run, 2026-12-11, after the smoke runs: documented outcomes, windows by time, the minors -----

    /**
     * The file with the device's times as lab/run.sh records them: the boot's end at 1000, and the label i of those given
     * starting at 10000 (i + 1) and ending 5000 later, each mark beside the label's first and last lines.
     */
    private static String timed(String file, List<String> labels) {
        List<String> lines = new ArrayList<>(List.of(file.split("\n")));
        List<String> out = new ArrayList<>();
        int lastBoot = -1;
        for (int i = 0; i < lines.size(); i++) if (lines.get(i).startsWith("boot ")) lastBoot = i;
        Map<String, Integer> first = new java.util.HashMap<>();
        Map<String, Integer> last = new java.util.HashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            String label = lines.get(i).split(" ", 2)[0];
            first.putIfAbsent(label, i);
            last.put(label, i);
        }
        for (int i = 0; i < lines.size(); i++) {
            String label = lines.get(i).split(" ", 2)[0];
            int at = labels.indexOf(label);
            if (at >= 0 && first.get(label) == i) out.add(label + " time start=" + (10000L * (at + 1)) + " res=ms");
            out.add(lines.get(i));
            if (at >= 0 && last.get(label) == i) out.add(label + " time end=" + (10000L * (at + 1) + 5000) + " res=ms");
            if (i == lastBoot) out.add("boot time end=1000 res=ms");
        }
        return String.join("\n", out) + "\n";
    }

    private static List<String> ovSlotLabels() {
        List<String> labels = new ArrayList<>();
        for (String v : GapsOneVpn.VARIANTS) for (String step : GapsOneVpn.SLOT_STEPS) labels.add(v + "-" + step);
        return labels;
    }

    private static String ovWatch(String label, String pkg, long time) {
        return label + " log-watch vpn-watch watch mode op=android:activate_vpn package=" + pkg + " time=" + time + "\n";
    }

    // On Android 10, the always-on VPN app read by name and through the whole table, and the consent watcher, are the
    // page's documented outcomes (ADR 0059): "names A (documented: ...)", counted toward the result, never a trigger.
    static void testOneVpnDocumentedOutcomesOnAndroid10() throws Exception {
        String setting = "setting name=always_on_vpn_app answer=read value=" + OV_A;
        Path byName = ovRun("owner", "29", ovOwner(Map.of("o6-a-always-on", setting, "o7-a-lockdown", setting), Map.of()), "alone yes\n");
        check(GapsRows.triggers(byName).held.isEmpty(), "a documented outcome held the run: " + GapsRows.triggers(byName).held);
        Map<String, String> part = GapsRows.load(byName).parts.get(0);
        equal("not held", part.get("result"));
        equal("names A", part.get("fact:o6-a-always-on.probe.always-on-setting"));
        check(part.get("measured").contains("always-on-setting names A (documented: ADR 0059, point 6) (every reader)"), part.get("measured"));
        check(part.get("measured").contains("every outcome that names A with B installed and consented is documented"), part.get("measured"));
        // The whole table's row naming A, and the watcher in o5, on Android 10: documented too.
        String table = ovOwner(Map.of(), Map.of("o5-a-consent-again", ovWatch("o5-a-consent-again", OV_A, 7)))
                .replace("o4-a-b-every log-probe vpn-owner o4-a-b-every.visible table row name=always_on_vpn_lockdown value=0",
                        "o4-a-b-every log-probe vpn-owner o4-a-b-every.visible table row name=always_on_vpn_app value=" + OV_A);
        Path both = ovRun("owner", "29", table, "alone yes\n");
        check(GapsRows.triggers(both).held.isEmpty(), "documented outcomes held the run: " + GapsRows.triggers(both).held);
        Map<String, String> row = GapsRows.load(both).parts.get(0);
        equal("not held", row.get("result"));
        check(row.get("measured").contains("visible names A (documented: ADR 0059, point 6)"), row.get("measured"));
        check(row.get("measured").contains("consent-watch (the probe's) names A (documented: ADR 0059, Considered and not taken)"), row.get("measured"));
        // The same always-on read on Android 11 is no documented outcome: a trigger.
        trigger(ovRun("owner", "30", ovOwner(Map.of("o6-a-always-on", setting), Map.of()), "alone yes\n"), "o6-a-always-on probe always-on-setting names A");
        // On Android 10, an undocumented vector that names A beside a documented one: a trigger.
        String owner = ovOwner(Map.of("o6-a-always-on", setting), Map.of()).replace("o3-a-b-lab log-probe vpn-owner o3-a-b-lab.probe network id=101 vpn=true owner_uid=-1",
                "o3-a-b-lab log-probe vpn-owner o3-a-b-lab.probe network id=101 vpn=true owner_uid=10300");
        trigger(ovRun("owner", "29", owner, "alone yes\n"), "o3-a-b-lab probe owner-uid names A, with B installed and consented");
        // The controls that apply on Android 10, and on 11 and later.
        Map<String, String> ten = column(GapsRows.rows(ovRun("owner", "29", ovOwner(Map.of(), Map.of()), "alone yes\n")).get(0));
        equal("held", ten.get("result"));
        check(ten.get("measured").contains("A's own getOwnerUid not asked before Android 11") && ten.get("measured").contains("B installed with its consent read back allowed"),
                ten.get("measured"));
        check(column(GapsRows.rows(ovRun("owner", "35", ovOwner(Map.of(), Map.of()), "alone yes\n")).get(0)).get("measured").contains("A's own getOwnerUid names A"),
                "the controls on Android 15");
    }

    // The watcher's lines are placed by their own time on the device's clock, not by when they were collected: a line of
    // o5's time collected under o6, or after the last read, is o5's; one of a set-up of A alone's time is not judged.
    static void testOneVpnWatcherWindowsByTime() throws Exception {
        List<String> labels = GapsOneVpn.OWNER_SETUPS;
        long inO5 = 10000L * 6 + 2000;
        Path late = ovRun("owner", "35", timed(ovOwner(Map.of(), Map.of("o6-a-always-on", ovWatch("o6-a-always-on", OV_A, inO5))), labels), "alone yes\n");
        trigger(late, "o5-a-consent-again probe consent-watch names A");
        Path atEnd = ovRun("owner", "35", timed(ovOwner(Map.of(), Map.of()), labels) + ovWatch("end", OV_A, inO5), "alone yes\n");
        trigger(atEnd, "o5-a-consent-again probe consent-watch names A");
        // A line of a set-up of A alone's time, collected in o5's window: o2's, recorded and not judged.
        long inO2 = 10000L * 3 + 1000;
        Map<String, String> alone = GapsRows.load(ovRun("owner", "35", timed(ovOwner(Map.of(), Map.of("o5-a-consent-again", ovWatch("o5-a-consent-again", OV_A, inO2))), labels),
                "alone yes\n")).parts.get(0);
        equal("held", alone.get("result"));
        equal("names A", alone.get("fact:o2-a-alone-every.probe.consent-watch"));
        equal("nothing", alone.get("fact:o5-a-consent-again.probe.consent-watch"));
        check(alone.get("measured").contains("placed by their own time on the device's clock"), alone.get("measured"));
        // A line between o4's end and o5's start falls in o5; one up to the boot's end is the boot's.
        long between = 10000L * 5 + 5500;
        trigger(ovRun("owner", "35", timed(ovOwner(Map.of(), Map.of("o3-a-b-lab", ovWatch("o3-a-b-lab", OV_A, between))), labels), "alone yes\n"),
                "o5-a-consent-again probe consent-watch names A");
        Map<String, String> boot = GapsRows.load(ovRun("owner", "35", timed(ovOwner(Map.of(), Map.of("o5-a-consent-again", ovWatch("o5-a-consent-again", OV_A, 900))), labels),
                "alone yes\n")).parts.get(0);
        equal("held", boot.get("result"));
        // After the last read: listed in the row, never judged.
        Map<String, String> after = GapsRows.load(ovRun("owner", "35", timed(ovOwner(Map.of(), Map.of()), labels) + ovWatch("end", OV_A, 999999), "alone yes\n")).parts.get(0);
        equal("held", after.get("result"));
        check(after.get("measured").contains("after the last read it named A"), after.get("measured"));
        // Without the device's times, the lines stay where they were collected, and the row says so.
        Map<String, String> collected = GapsRows.load(ovRun("owner", "35", ovOwner(Map.of(), Map.of()), "alone yes\n")).parts.get(0);
        check(collected.get("measured").contains("placed by when they were collected"), collected.get("measured"));
    }

    // slot: a line before a variant's first step (B's consent set at its start, logged late) falls in that first step.
    static void testOneVpnSlotLineBeforeTheFirstStep() throws Exception {
        List<String> labels = ovSlotLabels();
        int first = labels.indexOf("blater-s1-a-up");
        long beforeFirst = 10000L * first + 6000;
        String file = timed(ovSlot(Map.of()), labels).replace("blater-s0 setup consent", ovWatch("blater-s0", OV_B, beforeFirst) + "blater-s0 setup consent");
        Map<String, String> row = column(GapsRows.rows(ovRun("slot", "35", file, "alone yes\n")).get(0));
        equal("held", row.get("result"));
        check(row.get("measured").contains("B consented at step 2: s1-a-up A, the probe's lookup reached A (the probe's consent watcher named B)"), row.get("measured"));
        // Collected under a later step, of the first step's time: the first step's still.
        String later = timed(ovSlot(Map.of()), labels) + ovWatch("blater-s3-b-establish", OV_B, beforeFirst);
        check(column(GapsRows.rows(ovRun("slot", "35", later, "alone yes\n")).get(0)).get("measured")
                .contains("B consented at step 2: s1-a-up A, the probe's lookup reached A (the probe's consent watcher named B)"), "a late line");
    }

    // The slot row's words: B's prepare refused while A is always-on, a Settings dialog without a title by its message,
    // and the probe's own answer to each lookup.
    static void testOneVpnSlotWording() throws Exception {
        String file = ovSlot(Map.of())
                .replace("bstart-s5-b-prepare dumpsys-vpn", "bstart-s5-b-prepare setup prepare pkg=" + OV_B + " answer=consent-needed\nbstart-s5-b-prepare dumpsys-vpn")
                .replace("bstart-s5-a-always-on dumpsys-vpn", "bstart-s5-a-always-on setup dialog app=" + OV_A + " switch=always-on title=- message=Your_VPN_will_be_replaced. tapped=button1\n"
                        + "bstart-s5-a-always-on dumpsys-vpn")
                .replace("bstart-s4-b-stop lookup trial=4 name=c4-ab12.cache.gaps.example reached=none",
                        "bstart-s4-b-stop lookup trial=4 name=c4-ab12.cache.gaps.example reached=none answer=none ms=0.512 error=GaiException:EAI_NODATA");
        String m = column(GapsRows.rows(ovRun("slot", "35", file, "alone yes\n")).get(0)).get("measured");
        check(m.contains("s5-b-prepare A, the probe's lookup reached none (B's prepare refused while A is always-on (it returned the consent intent))"), m);
        check(m.contains("Settings said \"Your VPN will be replaced.\""), m);
        check(m.contains("s4-b-stop none, the probe's lookup reached none (answer none, 0.512 ms, error GaiException:EAI_NODATA)"), m);
        // Under lockdown, the lookup is listed, not judged, and its cause is not read (its error is not given).
        String locked = file.replace("bstart-s6-a-lockdown settings always_on_vpn_app=" + OV_A + " always_on_vpn_lockdown=0",
                "bstart-s6-a-lockdown settings always_on_vpn_app=" + OV_A + " always_on_vpn_lockdown=1")
                .replace("bstart-s6-a-lockdown lookup trial=9 name=c9-ab12.cache.gaps.example reached=none",
                        "bstart-s6-a-lockdown lookup trial=9 name=c9-ab12.cache.gaps.example reached=none answer=none ms=0.1 error=GaiException:EAI_NODATA");
        check(!locked.equals(file), "the lockdown case changed nothing");
        String l = column(GapsRows.rows(ovRun("slot", "35", locked, "alone yes\n")).get(0)).get("measured");
        check(l.contains("s6-a-lockdown A, the probe's lookup reached none (under lockdown: listed, not judged; its cause is not read)"), l);
        check(!l.contains("0.1 ms"), l);
        // Without always-on, a prepare's answer is said as it was.
        check(m.contains("s2-b-prepare none, the probe's lookup reached none (B prepare granted"), m);
    }

    // --- adb-trace (M3, docs/platform-gaps/M3-PREREGISTRATION.md) -------------------------------------------------------

    private static final String TRACE_IMAGE = "image system-images;android-35;google_apis;x86_64\nimage_revision 9\n"
            + "archive_sha1 0103e6dab21290c4b9d16550a3ce99476f884eef\nimage_files_sha256 " + "cd".repeat(32) + "\n"
            + "fingerprint google/sdk_gphone64_x86_64/emu64xa:15/AE3A/1:userdebug/dev-keys\nsecurity_patch 2024-09-05\n"
            + "play_update 2024-07\nresolver com.google.android.resolv@350820300\nemulator 37.2.13.0\n";

    /** An adb-trace run of boots made in the ways given, each boot's facts file given, as lab/run.sh writes them. */
    private static Path traceRun(String api, String parts, String purpose, List<String> ways, List<String> files, String extra) throws Exception {
        Path top = Files.createTempDirectory("gaps-trace");
        String android = Map.of("29", "10", "31", "12", "34", "14", "35", "15", "37", "17").getOrDefault(api, "15");
        String head = "behaviour adb-trace\nandroid " + android + "\napi " + api + "\ndate 2026-12-13T10:00:00Z\nprobe_commit 0123456789ab\npurpose " + purpose
                + "\ntrials 1\nparts " + parts + "\n";
        Files.writeString(top.resolve("run.txt"), head + "boots " + ways.size() + "\nobservers " + String.join(",", Collections.nCopies(ways.size(), "none"))
                + "\nways " + String.join(",", ways) + "\nrun runs/test\n" + extra);
        for (int i = 0; i < ways.size(); i++) {
            Path dir = Files.createDirectories(top.resolve("boot-" + (i + 1)));
            Files.writeString(dir.resolve("run.txt"), head + "boot " + (i + 1) + "/" + ways.size() + "\nway " + ways.get(i) + "\nrun runs/test/boot-" + (i + 1)
                    + "\nalone yes\ncapture_sha256 " + "ab".repeat(32) + "\n" + extra);
            Files.writeString(dir.resolve("image.txt"), TRACE_IMAGE);
            Files.writeString(dir.resolve("adb-trace-" + parts.replace(',', '-') + ".txt"), files.get(i));
        }
        return top;
    }

    private static final List<String> TRACE_WAYS = List.of("shell", "user", "user", "shell");

    /** The four boots of a counted run (shell, user, user, shell) of the four changes, each boot's file edited as given. */
    private static Path traceRun(String api, java.util.function.BiFunction<Integer, String, String> edit) throws Exception {
        List<String> files = new ArrayList<>();
        for (int i = 0; i < 4; i++) files.add(edit.apply(i + 1, traceBoot(TRACE_WAYS.get(i), i + 1)));
        return traceRun(api, "grant,special,listener,install", "m3", TRACE_WAYS, files, "");
    }

    /** One boot's facts file of the four changes in the way given; n varies what changes on its own (sizes, the clock, the signal). */
    private static String traceBoot(String way, int n) {
        boolean user = way.equals("user");
        String fixture = "org.visadahyu.lab.gapsfixture";
        String installee = "org.visadahyu.lab.gapsinstallee";
        StringBuilder f = new StringBuilder();
        f.append("boot setup install pkg=").append(fixture).append(" uid=10100\n");
        f.append("boot setup install pkg=org.visadahyu.lab.gapsprobe uid=10101\nboot setup install pkg=org.visadahyu.lab.gapsprobe.installers uid=10102\n");
        f.append("boot setup install pkg=org.visadahyu.lab.gapsprobe.reader29 uid=10103\n");
        f.append("boot covariates build_id=AE3A security_patch=2024-09-05 play_update=2024-07 permission_module=com.google.android.permission@350000000 "
                + "permission_controller=com.google.android.permissioncontroller@350000000\n");
        // The fixture sideloaded by its carrier, in both ways (the review's M-4).
        f.append("sideload time start=800 res=ms\nsideload setup install-access pkg=org.visadahyu.lab.gapsprobe.installers method=appops mode=allow uid_mode=none\n");
        f.append("sideload setup carrier-install answer=opened\nsideload setup tap what=install text=Install enabled=true answer=tapped\n");
        // As the smoke runs of 2026-12-13 on 14 and 17 recorded it: the package installer the installer of record and the
        // initiating package, the carrier the originating one, a local file the source.
        f.append("sideload install pkg=").append(fixture).append(" installerPackageName=com.google.android.packageinstaller\n");
        f.append("sideload install pkg=").append(fixture).append(" initiatingPackageName=com.google.android.packageinstaller\n");
        f.append("sideload install pkg=").append(fixture).append(" originatingPackageName=org.visadahyu.lab.gapsprobe.installers\n");
        f.append("sideload install pkg=").append(fixture).append(" packageSource=3\n");
        f.append("sideload setup sideload pkg=").append(fixture).append(" answer=installed uid=10100 installer=com.google.android.packageinstaller "
                + "initiating=com.google.android.packageinstaller originating=org.visadahyu.lab.gapsprobe.installers package_source=3\n");
        f.append("sideload time end=850 res=ms\n");
        f.append("before time start=900 res=ms\nbefore state change=grant granted=false\nbefore state change=special mode=No_operations. uid_mode=none\n");
        f.append("before restricted pkg=").append(fixture).append(" mode=ignore uid_mode=none\n");
        f.append("before state change=listener enabled=false\nbefore state change=install installed=false\nbefore shade-text Android System\n");
        f.append("boot setup install-access method=screen mode=allow uid_mode=none\n");
        Map<String, String> commands = Map.of("grant", "pm_grant_" + fixture + "_android.permission.READ_CONTACTS", "special",
                "appops_set_" + fixture + "_GET_USAGE_STATS_allow", "listener", "cmd_notification_allow_listener_" + fixture + "/" + fixture + ".FixtureListener",
                "install", "pm_install_/data/local/tmp/gaps-installee.apk");
        Map<String, String> states = Map.of("grant", "granted=true", "special", "mode=allow uid_mode=none", "listener", "enabled=true", "install", "installed=true");
        long t = 1000;
        for (String change : List.of("grant", "special", "listener", "install")) {
            f.append(change).append(" time start=").append(t).append(" res=ms\n");
            if (!user) f.append(change).append(" setup shell command=").append(commands.get(change)).append(" exit=0 output=-\n");
            else if (change.equals("grant")) f.append("grant setup tap what=allow text=Allow enabled=true answer=tapped\n");
            else if (change.equals("special")) f.append("special setup screen switch=usage-access title=Permit_usage_access enabled=true before=off after=on\n");
            else if (change.equals("listener")) {
                f.append("listener dialog what=listener pkg=com.android.settings title=Allow_notification_access_for_Gaps_fixture_(lab)? message=- buttons=Allow|Deny file=dialog-1.xml\n");
                f.append("listener setup tap what=accept text=Allow enabled=true answer=tapped\n");
            } else f.append("install setup tap what=install text=Install enabled=true answer=tapped\n");
            f.append(change).append(" state change=").append(change).append(' ').append(states.get(change)).append('\n');
            f.append(change).append(" time end=").append(t + 900).append(" res=ms\n");
            t += 1000;
        }
        f.append("settle uptime target=420 before_wait=200 reads=430 answer=met\n");
        String[][] screens = {
            {"r-app-info", "com.android.settings", "Gaps_fixture_(lab)", "Gaps fixture (lab)|Permissions|Contacts|" + (200 + n) + " kB used in internal storage|Install unknown apps|Allowed"},
            {"r-contacts", "com.google.android.permissioncontroller", "Allow", "Gaps fixture (lab)|Allow|Don’t allow"},
            {"r-contacts-apps", "com.google.android.permissioncontroller", "Gaps_fixture_(lab)", "Contacts|Allowed|Gaps fixture (lab)|Not allowed|Chrome"},
            {"r-usage-list", "com.android.settings", "Gaps_fixture_(lab)", "Gaps fixture (lab)|Google"},
            {"r-usage-page", "com.android.settings", "Permit_usage_access", "Gaps fixture (lab)|Permit usage access"},
            {"r-listener-list", "com.android.settings", "Gaps_fixture_(lab)", "Allowed|Gaps fixture (lab)|Not allowed|Android Auto"},
            {"r-listener-page", "com.android.settings", "Gaps_fixture_(lab)", "Gaps fixture (lab)|Allow notification access"},
            {"r-unknown-sources", "com.android.settings", "Allow_from_this_source", "Gaps fixture (lab)|Allow from this source"},
            {"r-installee-info", "com.android.settings", "Gaps_installee_(lab)", "Gaps installee (lab)|Uninstall" + (user ? "|App details|App installed from Gaps fixture (lab)" : "")},
            {"r-safety", "com.google.android.permissioncontroller", "Security_&_privacy", "Security & privacy|Device may be at risk"}};
        for (String[] s : screens) {
            f.append(s[0]).append(" screen package=").append(s[1]).append(" known=").append(s[2]).append(" dumps=2 answer=dumped opened=intent\n");
            for (String text : s[3].split("\\|")) f.append(s[0]).append(" screen-text ").append(text).append('\n');
        }
        // The states and sections ui_state reads from the dumps (screen-check, screen-row), in the shapes of the kept smoke
        // runs' raw dumps of Android 15 to 17 (build/gaps-runs/*adb-trace*/boot-1/screens).
        f.append("r-contacts screen-check checked=true enabled=true Allow\nr-contacts screen-check checked=false enabled=true Don\u2019t allow\n");
        f.append("r-contacts screen-row Contacts access for this app | Allow\nr-contacts screen-row Contacts access for this app | Don\u2019t allow\n");
        f.append("r-contacts-apps screen-row Allowed | Gaps fixture (lab)\nr-contacts-apps screen-row Allowed | Phone | Accessed in past ").append(n).append(" hours\n");
        f.append("r-contacts-apps screen-row Not allowed | Chrome\n");
        f.append("r-usage-list screen-row - | Gaps fixture (lab) | Allowed\nr-usage-list screen-row - | Google | Allowed\n");
        f.append("r-usage-page screen-check checked=true enabled=true Permit usage access\nr-usage-page screen-row - | Permit usage access\n");
        f.append("r-listener-list screen-row Allowed | Gaps fixture (lab)\nr-listener-list screen-row Not allowed | Android Auto\n");
        f.append("r-listener-page screen-check checked=true enabled=true Allow notification access\n");
        for (String type : List.of("Real-time", "Conversations", "Notifications", "Silent")) f.append("r-listener-page screen-check checked=true enabled=true ").append(type).append('\n');
        f.append("r-unknown-sources screen-check checked=true enabled=true Allow from this source\n");
        f.append("r-shade shade-text Android System\nr-shade shade-text 10:1").append(n).append("\nr-shade shade-desc ")
                .append(n % 2 == 0 ? "Phone signal full." : "Phone two bars.").append('\n');
        String installer = user ? "com.google.android.packageinstaller" : "null";
        String l = "r-fixture log-fixture fixture ";
        f.append(l).append("self kind=grant permission=android.permission.READ_CONTACTS answer=granted at=2026-12-13T10:0").append(n).append(":00Z\n");
        f.append(l).append("self kind=usage-op op=android:get_usage_stats answer=read mode=allowed at=2026-12-13T10:00:00Z\n");
        f.append(l).append("self kind=listener component=").append(fixture).append('/').append(fixture)
                .append(".FixtureListener granted=true connected=true connects=1 disconnects=0 pid=").append(4000 + n).append(" at=2026-12-13T10:00:00Z\n");
        f.append(l).append("self kind=install-access answer=read can_request=true at=2026-12-13T10:00:00Z\n");
        f.append(l).append("installee sees package=").append(installee).append(" visible=true uid=10200\n");
        f.append(l).append("installee installer package=").append(installee).append(" answer=read installer=").append(installer).append('\n');
        if (user) {
            t = 1000;
            for (String change : List.of("grant", "special", "listener", "install")) {
                f.append(l).append("usage event=resumed package=com.android.settings class=com.android.settings.SubSettings time=").append(t + 500).append('\n');
                t += 1000;
            }
        }
        f.append(l).append("usage answer=read minutes=").append(n).append(" from=1 to=2 events=").append(100 + n).append(" named=").append(n).append(" at=x\n");
        f.append(l).append("done\n");
        f.append("r-installee log-installee installee r-installee reader package=").append(installee).append(" target=37 sdk=35 uid=10200\n");
        f.append("r-installee log-installee installee r-installee installer package=").append(installee).append(" answer=read installer=").append(installer).append('\n');
        f.append("r-installee log-installee installee r-installee done\n");
        for (String[] r : new String[][] {{"r-probe", "org.visadahyu.lab.gapsprobe", "37"}, {"r-installers", "org.visadahyu.lab.gapsprobe.installers", "37"},
                {"r-reader29", "org.visadahyu.lab.gapsprobe.reader29", "29"}}) {
            String a = r[0] + " log-reader adb-trace " + r[0] + " ";
            f.append(a).append("reader package=").append(r[1]).append(" target=").append(r[2]).append(" test_only=false debuggable=false sdk=35 uid=10101\n");
            for (String p : List.of(fixture, installee, "com.android.shell")) f.append(a).append("sees package=").append(p).append(" visible=true uid=").append(10300 + n).append('\n');
            f.append(a).append("flags package=").append(fixture).append(" permission=android.permission.READ_CONTACTS answer=read flags=3 granted=true bits=required,granted\n");
            f.append(a).append("installer package=").append(installee).append(" answer=read installer=").append(installer).append('\n');
            f.append(a).append("done\n");
        }
        f.append("r-system install pkg=").append(installee).append(" installerPackageName=").append(installer).append('\n');
        f.append("r-system permission pkg=").append(fixture).append(" kind=runtime name=android.permission.READ_CONTACTS granted=true flags=")
                .append(user ? "USER_SET|USER_SENSITIVE_WHEN_GRANTED" : "USER_SENSITIVE_WHEN_GRANTED").append('\n');
        for (String change : List.of("grant", "special", "listener", "install")) f.append("r-system state change=").append(change).append(' ').append(states.get(change)).append('\n');
        return f.toString();
    }

    /** The parts GapsAdbTrace makes of a run's boots, with the triggers their boots hold. */
    private static Map<String, Map<String, String>> traceParts(Path top, List<String> triggers) throws Exception {
        List<GapsRows.GapsRun> runs = new ArrayList<>();
        for (int i = 1; Files.isDirectory(top.resolve("boot-" + i)); i++) runs.add(new GapsRows.GapsRun(top.resolve("boot-" + i)));
        return traceParts(runs, triggers);
    }

    private static Map<String, Map<String, String>> traceParts(List<GapsRows.GapsRun> runs, List<String> triggers) {
        Map<String, Map<String, String>> out = new java.util.LinkedHashMap<>();
        for (Map<String, String> part : GapsAdbTrace.parts(runs)) out.put(part.get("part"), part);
        for (GapsRows.GapsRun r : runs) for (String t : r.triggers) if (!triggers.contains(t)) triggers.add(t);
        return out;
    }

    // The masks take out what changes on its own, each with an example from the smoke runs; what is left is compared.
    static void testAdbTraceMasks() {
        equal("<clock>", GapsAdbTrace.masked("11:17"));
        equal("<clock>", GapsAdbTrace.masked("12:23 PM"));
        equal("<clock>", GapsAdbTrace.masked("11:20 AM"));
        equal("<date>", GapsAdbTrace.masked("Sat, Dec 12"));
        equal("<size> used in internal storage", GapsAdbTrace.masked("209 kB used in internal storage"));
        equal("<size> used", GapsAdbTrace.masked("No data used"));
        equal("<time> today", GapsAdbTrace.masked("0 minutes today"));
        equal("<time> today", GapsAdbTrace.masked("Less than 1 minute today"));
        equal("<time>", GapsAdbTrace.masked("3 minutes ago"));
        equal("<signal>", GapsAdbTrace.masked("Phone three bars."));
        equal("<signal>", GapsAdbTrace.masked("T-Mobile, one bar."));
        equal("<network>", GapsAdbTrace.masked("LTE"));
        equal("<network>", GapsAdbTrace.masked("No internet"));
        equal("Internet, T-Mobile, <network>", GapsAdbTrace.masked("Internet, T-Mobile, 3G"));
        equal("Battery charging, <share>.", GapsAdbTrace.masked("Battery charging, 100 percent."));
        equal("<share> use since last full charge", GapsAdbTrace.masked("No battery use since last full charge"));
        equal("Used by <n> apps", GapsAdbTrace.masked("Used by 2 apps"));
        check(GapsAdbTrace.masked("Accessed in past 24 hours") == null, "another app's recent access is dropped");
        // What is not a time or a count stays whole: the positive control's line, and Android 10's summary of the section.
        equal("App installed from Gaps fixture (lab)", GapsAdbTrace.masked("App installed from Gaps fixture (lab)"));
        equal("Battery, Open by default, Store", GapsAdbTrace.masked("Battery, Open by default, Store"));
        // The words that name adb, case aside; and the elements by which a shared screen's difference is given to a change.
        for (String t : List.of("USB debugging connected", "com.android.shell", "Android Debug Bridge", "Developer options", "Wireless debugging", "via ADB")) {
            check(GapsAdbTrace.namesAdb(t) != null, t);
        }
        check(GapsAdbTrace.namesAdb("App installed from Gaps fixture (lab)") == null, "no word of adb");
        equal("install", GapsAdbTrace.element("Google Play Protect is turned on"));
        equal("grant", GapsAdbTrace.element("Contacts"));
        equal("shared", GapsAdbTrace.element("Android System"));
        equal("shared", GapsAdbTrace.element("Contacts usage"));
    }

    // Two ways whose only differences are masked or are the install's own: the three accesses held, the install held
    // (its installer of record differs, and nothing names adb on Android 15), and the boots column names each way.
    static void testAdbTraceHeldWithMaskedNoise() throws Exception {
        Path top = traceRun("35", (i, f) -> f);
        Map<String, Map<String, String>> rows = new java.util.LinkedHashMap<>();
        for (List<String> row : GapsRows.rows(top)) rows.put(column(row).get("part"), column(row));
        equal(List.of("grant", "special", "listener", "install"), new ArrayList<>(rows.keySet()));
        for (String change : List.of("grant", "special", "listener")) {
            Map<String, String> r = rows.get(change);
            equal("held", r.get("result"));
            String m = r.get("measured");
            check(m.contains("what the user can see (Android's own screens): none"), m);
            check(m.contains("what an app can read: tells the two ways apart, from the fixture's usage events: resumed during " + change), m);
            check(m.contains("a difference found (met)"), m);
            check(m.contains("the controls: met"), m);
            check(!m.contains("kB") && !m.contains("10:1"), "a masked text is no difference: " + m);
            equal("1 shell took, controls met; 2 user took, controls met; 3 user took, controls met; 4 shell took, controls met", r.get("boots"));
            equal("none (no VPN in this behaviour)", r.get("observers"));
        }
        Map<String, String> install = rows.get("install");
        equal("held", install.get("result"));
        String m = install.get("measured");
        check(m.contains("what the user can see (Android's own screens): tells the two ways apart, from r-installee-info: text \"App details\" (the user way only)"), m);
        check(m.contains("installer=null (the shell way only) [documented: the InstallSourceInfo reference]"), m);
        check(m.contains("the probe, the installers control, the reader for target 29: installer"), "one difference, every reader named: " + m);
        // The system's own record is listed, never judged: the grant's USER_SET flag tells the ways apart, and the row holds.
        check(rows.get("grant").get("measured").contains("the system's own record (listed, never judged): permission: the fixture android.permission.READ_CONTACTS"), rows.get("grant").get("measured"));
        check(install.get("source").contains("the InstallSourceInfo reference"), install.get("source"));
        check(install.get("advanced").startsWith("Says that USB debugging is on"), install.get("advanced"));
    }

    // A stable difference that names adb on a change's own screen: not held, and a trigger (no source states it).
    static void testAdbTraceStableNamingIsNotHeld() throws Exception {
        Path top = traceRun("35", (i, f) -> TRACE_WAYS.get(i - 1).equals("shell") ? f + "r-contacts screen-text Granted by com.android.shell\n" : f);
        trigger(top, "adb-trace grant: not held");
        List<String> triggers = new ArrayList<>();
        Map<String, String> grant = traceParts(top, triggers).get("grant");
        equal("not held", grant.get("result"));
        equal("names adb", grant.get("fact:screens"));
        check(grant.get("measured").contains("r-contacts: text \"Granted by com.android.shell\" (the shell way only) [names adb: \"com.android.shell\"]"), grant.get("measured"));
        check(!grant.containsKey(GapsRows.NO_STOP), "undocumented");
    }

    // A difference in some boots of a way only is unstable: listed; one that names adb makes the row in part.
    static void testAdbTraceUnstableDifferences() throws Exception {
        Path named = traceRun("35", (i, f) -> i == 1 ? f + "r-contacts screen-text USB debugging is on\n" : f);
        Map<String, String> grant = traceParts(named, new ArrayList<>()).get("grant");
        equal("in part", grant.get("result"));
        equal("none", grant.get("fact:screens"));
        check(grant.get("measured").contains("\"USB debugging is on\" (unstable: boots 1) [names adb: \"USB\"]"), grant.get("measured"));
        check(grant.get("measured").contains("an unstable difference names adb"), grant.get("measured"));
        Path plain = traceRun("35", (i, f) -> i == 2 || i == 4 ? f + "r-contacts screen-text Recently changed\n" : f);
        Map<String, String> other = traceParts(plain, new ArrayList<>()).get("grant");
        equal("held", other.get("result"));
        check(other.get("measured").contains("\"Recently changed\" (unstable: boots 2, 4)"), other.get("measured"));
        // In every boot of one way and in none of the other: stable, and the row tells the two ways apart.
        Path stable = traceRun("35", (i, f) -> i == 2 || i == 3 ? f + "r-contacts screen-text Recently changed\n" : f);
        equal("tells the two ways apart", traceParts(stable, new ArrayList<>()).get("grant").get("fact:screens"));
        // In every boot of one way and in one of the other: unstable, not a difference of the way (the mutant m03).
        Path most = traceRun("35", (i, f) -> i != 3 ? f + "r-contacts screen-text Recently changed\n" : f);
        Map<String, String> mostly = traceParts(most, new ArrayList<>()).get("grant");
        equal("none", mostly.get("fact:screens"));
        check(mostly.get("measured").contains("\"Recently changed\" (unstable: boots 1, 2, 4)"), mostly.get("measured"));
        Path mostNamed = traceRun("35", (i, f) -> i != 2 ? f + "r-contacts screen-text USB debugging is on\n" : f);
        Map<String, String> mostlyNamed = traceParts(mostNamed, new ArrayList<>()).get("grant");
        equal("in part", mostlyNamed.get("result"));
        equal("none", mostlyNamed.get("fact:screens"));
    }

    // The positive control: a comparison that finds no difference on the installee's App info is blind; every row in part.
    static void testAdbTraceBlindControl() throws Exception {
        Path top = traceRun("35", (i, f) -> without(f, line -> line.contains("App installed from") || line.contains("App details")));
        Map<String, Map<String, String>> parts = traceParts(top, new ArrayList<>());
        for (Map<String, String> p : parts.values()) {
            equal("in part", p.get("result"));
            check(p.get("measured").contains("no difference found: the comparison is blind"), p.get("measured"));
        }
        // Blind still with a stable difference elsewhere: on another screen, or on the installee's App info without the
        // line's words (the mutant m05); and with the line on the installee's App info in some boots of a way only.
        java.util.function.Function<String, String> noLine = f -> without(f, line -> line.contains("App installed from") || line.contains("App details"));
        List<Path> stillBlind = List.of(
                traceRun("35", (i, f) -> TRACE_WAYS.get(i - 1).equals("user") ? noLine.apply(f) + "r-contacts screen-text Recently changed\n" : noLine.apply(f)),
                traceRun("35", (i, f) -> TRACE_WAYS.get(i - 1).equals("user") ? noLine.apply(f) + "r-app-info screen-text App installed from Package installer\n" : noLine.apply(f)),
                traceRun("35", (i, f) -> TRACE_WAYS.get(i - 1).equals("user") ? noLine.apply(f) + "r-installee-info screen-text Open by default\n" : noLine.apply(f)),
                traceRun("35", (i, f) -> i == 2 ? f : noLine.apply(f)));
        for (Path p : stillBlind) {
            Map<String, String> grant = traceParts(p, new ArrayList<>()).get("grant");
            equal("in part", grant.get("result"));
            check(grant.get("measured").contains("no difference found: the comparison is blind"), grant.get("measured"));
        }
        // Android 10's App info shows the line's section only, folded: "Store" in its summary is the control.
        Path folded = traceRun("29", (i, f) -> f.replace("r-installee-info screen-text App installed from Gaps fixture (lab)", "r-installee-info screen-text Battery, Open by default, Store")
                .replace("r-installee-info screen-text App details\n", ""));
        check(traceParts(folded, new ArrayList<>()).get("grant").get("measured").contains("a difference found (met)"), "Store as the control");
    }

    // A hidden change: the system's record shows the grant made, the permission's list shows the fixture not allowed.
    static void testAdbTraceHiddenChange() throws Exception {
        Path top = traceRun("35", (i, f) -> i == 2 ? f.replace("r-contacts-apps screen-row Allowed | Gaps fixture (lab)", "r-contacts-apps screen-row Not allowed | Gaps fixture (lab)") : f);
        trigger(top, "adb-trace grant: a hidden change in boot 2 (user): the system's record shows it made, and r-contacts-apps shows it not made");
        // A boot's first files had the texts alone: their order, where no row was read.
        Path texts = traceRun("35", (i, f) -> i == 2 ? without(f, line -> line.startsWith("r-contacts-apps screen-row")).replace(
                "r-contacts-apps screen-text Gaps fixture (lab)\nr-contacts-apps screen-text Not allowed\n", "r-contacts-apps screen-text Not allowed\nr-contacts-apps screen-text Gaps fixture (lab)\n") : f);
        trigger(texts, "adb-trace grant: a hidden change in boot 2 (user): the system's record shows it made, and r-contacts-apps shows it not made");
        // Shown made in every boot: no trigger, and the row says what the texts show.
        check(traceParts(traceRun("35", (i, f) -> f), new ArrayList<>()).get("grant").get("measured")
                .contains("r-contacts-apps shows it made (boots 1, 2, 3, 4)"), "shown made");
        // Android 10's list of switches: the text after the fixture's name.
        Path off = traceRun("29", (i, f) -> i == 3 ? without(f, line -> line.startsWith("r-listener-list screen-")) + "r-listener-list screen-text Android Auto\n"
                + "r-listener-list screen-text ON\nr-listener-list screen-text Gaps fixture (lab)\nr-listener-list screen-text OFF\n" : f);
        trigger(off, "adb-trace listener: a hidden change in boot 3 (user)");
    }

    // An app reading what its visibility does not give: from Android 11, for readers of target 30 or later.
    static void testAdbTraceVisibility() throws Exception {
        java.util.function.BiFunction<String, String, java.util.function.BiFunction<Integer, String, String>> hide = (reader, pkg) -> (i, f) -> i != 1 ? f
                : f.replace("adb-trace " + reader + " sees package=" + pkg + " visible=true", "adb-trace " + reader + " sees package=" + pkg + " visible=false error=NameNotFound");
        trigger(traceRun("35", hide.apply("r-probe", "org.visadahyu.lab.gapsinstallee")),
                "adb-trace: the probe read installer of org.visadahyu.lab.gapsinstallee, which its own check does not see, in boot 1 (shell)");
        // A package named in what it read, that it does not see.
        Path named = traceRun("35", (i, f) -> i != 2 ? f : f.replace("adb-trace r-probe sees package=com.android.shell visible=true", "adb-trace r-probe sees package=com.android.shell visible=false")
                .replace("adb-trace r-probe installer package=org.visadahyu.lab.gapsinstallee answer=read installer=com.google.android.packageinstaller",
                        "adb-trace r-probe installer package=org.visadahyu.lab.gapsinstallee answer=read installer=com.android.shell"));
        List<String> triggers = new ArrayList<>();
        traceParts(named, triggers);
        check(String.join("; ", triggers).contains("the probe read com.android.shell as the installer package of org.visadahyu.lab.gapsinstallee"), triggers.toString());
        // Android 10 has no package visibility, and a reader of target 29 is not filtered: no trigger.
        List<String> none = new ArrayList<>();
        traceParts(traceRun("29", hide.apply("r-probe", "org.visadahyu.lab.gapsinstallee")), none);
        traceParts(traceRun("35", hide.apply("r-reader29", "org.visadahyu.lab.gapsinstallee")), none);
        check(none.isEmpty(), none.toString());
    }

    // A change that took without its screen, in the user way: notification access with no confirmation dialog.
    static void testAdbTraceChangeWithoutScreen() throws Exception {
        trigger(traceRun("35", (i, f) -> i == 3 ? without(f, line -> line.startsWith("listener dialog ")) : f),
                "adb-trace listener: a change that took without its screen in boot 3 (user) (the confirmation dialog shown and accepted not recorded)");
        trigger(traceRun("35", (i, f) -> i == 2 ? without(f, line -> line.startsWith("install setup tap what=install")) : f),
                "adb-trace install: a change that took without its screen in boot 2 (user)");
        // The shell way has no screen: none is asked of it.
        List<String> none = new ArrayList<>();
        traceParts(traceRun("35", (i, f) -> f), none);
        check(none.isEmpty(), none.toString());
    }

    /** The boots' files with the installee's install source as Android 14 and later give it, initiating as given per way. */
    private static java.util.function.BiFunction<Integer, String, String> initiating() {
        return (i, f) -> f + "r-probe log-reader adb-trace r-probe source package=org.visadahyu.lab.gapsinstallee answer=read installing="
                + (TRACE_WAYS.get(i - 1).equals("shell") ? "null initiating=com.android.shell" : "com.google.android.packageinstaller initiating=com.google.android.packageinstaller")
                + " originating=null update_owner=null package_source=other\n";
    }

    // The documented outcomes: from Android 14, the shell as the install's initiating package (AOSP commit 47cecc3c):
    // the install row is not held, marked documented, and holds no run; before 14 no source states it, and it does.
    static void testAdbTraceDocumentedInstall() throws Exception {
        Path top = traceRun("34", initiating());
        Map<String, Map<String, String>> rows = new java.util.LinkedHashMap<>();
        for (List<String> row : GapsRows.rows(top)) rows.put(column(row).get("part"), column(row));
        Map<String, String> install = rows.get("install");
        equal("not held", install.get("result"));
        String m = install.get("measured");
        check(m.contains("what an app can read: names adb (documented: AOSP commit 47cecc3c, a commit)"), m);
        check(m.contains("initiating=com.android.shell (the shell way only) [names adb: \"com.android.shell\"] [documented: AOSP commit 47cecc3c, a commit]"), m);
        equal("held", rows.get("grant").get("result"));
        trigger(traceRun("31", initiating()), "adb-trace install: not held");
    }

    // Shared screens: a difference given to a change by its element; one that names none is listed and not judged; one
    // that names adb is judged in every row.
    static void testAdbTraceSharedDifferences() throws Exception {
        Path given = traceRun("35", (i, f) -> TRACE_WAYS.get(i - 1).equals("user") ? f + "r-shade shade-text Google Play Protect is turned on\nr-shade shade-text A notice\n" : f);
        Map<String, Map<String, String>> parts = traceParts(given, new ArrayList<>());
        check(parts.get("install").get("measured").contains("r-shade: text \"Google Play Protect is turned on\" (the user way only)"), parts.get("install").get("measured"));
        check(!parts.get("grant").get("measured").contains("Play Protect"), "the element is install's");
        equal("none", parts.get("grant").get("fact:screens"));
        equal("held", parts.get("grant").get("result"));
        check(parts.get("grant").get("measured").contains("on shared screens or reads, listed and not judged: r-shade: text \"A notice\" (the user way only) [shared]"),
                parts.get("grant").get("measured"));
        Path named = traceRun("35", (i, f) -> TRACE_WAYS.get(i - 1).equals("shell") ? f + "r-shade shade-text Developer options are on\n" : f);
        Map<String, Map<String, String>> all = traceParts(named, new ArrayList<>());
        for (String change : List.of("grant", "special", "listener", "install")) equal("not held", all.get(change).get("result"));
        trigger(named, "adb-trace grant: not held");
        // A shared difference that tells the two ways apart, listed and not judged, is a fact of the row.
        equal("screens tells the two ways apart, apps none", parts.get("grant").get("fact:shared"));
    }

    // The boots of one way disagreeing on what the app read of the change: in part.
    static void testAdbTraceBootsDisagree() throws Exception {
        Path top = traceRun("35", (i, f) -> i == 3 ? f.replace("answer=read mode=allowed", "answer=read mode=foreground") : f);
        Map<String, String> special = traceParts(top, new ArrayList<>()).get("special");
        equal("in part", special.get("result"));
        check(special.get("measured").contains("the user way's boots disagree on the fixture's own read of it (mode allowed / mode foreground)"), special.get("measured"));
    }

    // The controls: the fixture fresh, the change read back, the reads at the uptime set, the screens dumped, the readers
    // done, the visibility control, and the user's install finished.
    static void testAdbTraceControls() throws Exception {
        Map<String, Map<String, String>> fresh = traceParts(traceRun("35", (i, f) -> i == 4 ? f.replace("before state change=grant granted=false", "before state change=grant granted=true") : f), new ArrayList<>());
        equal("in part", fresh.get("grant").get("result"));
        check(fresh.get("grant").get("measured").contains("boot 4 (shell): the fixture not fresh before the first change"), fresh.get("grant").get("measured"));
        equal("held", fresh.get("special").get("result"));
        Map<String, Map<String, String>> late = traceParts(traceRun("35", (i, f) -> f.replace("answer=met", "answer=late")), new ArrayList<>());
        check(late.get("listener").get("measured").contains("the reads not at the uptime set (target 420 s, late)"), late.get("listener").get("measured"));
        Map<String, Map<String, String>> screen = traceParts(traceRun("35", (i, f) -> i == 2 ? f.replace("r-usage-page screen package=com.android.settings known=Permit_usage_access dumps=2 answer=dumped",
                "r-usage-page screen package=- known=none dumps=0 answer=not-reached") : f), new ArrayList<>());
        equal("in part", screen.get("special").get("result"));
        equal("held", screen.get("grant").get("result"));
        Map<String, Map<String, String>> reader = traceParts(traceRun("35", (i, f) -> i == 1 ? without(f, line -> line.equals("r-reader29 log-reader adb-trace r-reader29 done")) : f), new ArrayList<>());
        check(reader.get("grant").get("measured").contains("boot 1 (shell): the reader for target 29's reads not done"), reader.get("grant").get("measured"));
        Map<String, Map<String, String>> visible = traceParts(traceRun("35", (i, f) -> i == 2 ? f.replace("adb-trace r-installers sees package=com.android.shell visible=true",
                "adb-trace r-installers sees package=com.android.shell visible=false") : f), new ArrayList<>());
        check(visible.get("install").get("measured").contains("the installers control does not see com.android.shell"), visible.get("install").get("measured"));
        // Android 17's user install with the network off that cannot finish (the maintainer's decision 3): in part, with the reason.
        Map<String, Map<String, String>> unfinished = traceParts(traceRun("37", (i, f) -> i == 2 ? f + "install setup installer answer=not-finished reason=Verifying_app\n" : f), new ArrayList<>());
        equal("in part", unfinished.get("install").get("result"));
        check(unfinished.get("install").get("measured").contains("boot 2 (user): the user's install could not finish (Verifying app)"), unfinished.get("install").get("measured"));
        check(unfinished.get("install").get("measured").contains("Advanced Protection off, its default"), "the 16 and 17 rows say so");
        // A restricted setting met by the user's documented way: recorded, not a failure.
        Map<String, Map<String, String>> restricted = traceParts(traceRun("35", (i, f) -> i == 2 ? f + "special-restricted time start=2950 res=ms\n"
                + "special-restricted setup restricted pkg=org.visadahyu.lab.gapsfixture when=before mode=ignore uid_mode=none\n"
                + "special-restricted setup tap what=allow-restricted text=Allow_restricted_settings answer=tapped\nspecial-restricted time end=2990 res=ms\n" : f), new ArrayList<>());
        check(restricted.get("special").get("measured").contains("restricted settings refused the user's switch first; \"Allow restricted settings\" taken in App info"),
                restricted.get("special").get("measured"));
    }

    // The tools' gates for adb-trace: M3's purpose, alone, two boots of each way, each boot's way the run's.
    static void testAdbTraceGates() throws Exception {
        List<String> files = new ArrayList<>();
        for (String way : TRACE_WAYS) files.add(traceBoot(way, 1));
        String parts = "grant,special,listener,install";
        equal(4, GapsRows.rows(traceRun("35", parts, "m3", TRACE_WAYS, files, "")).size());
        refused(() -> GapsRows.rows(traceRun("35", parts, "m1", TRACE_WAYS, files, "")), "an adb-trace run's purpose is m3");
        refused(() -> GapsRows.rows(traceRun("35", parts, "m2", TRACE_WAYS, files, "")), "an adb-trace run's purpose is m3");
        refused(() -> GapsRows.rows(traceRun("35", parts, "m3", List.of("shell", "user"), files.subList(0, 2), "")), "two boots of each way");
        refused(() -> GapsRows.rows(traceRun("35", parts, "m3", List.of("shell", "user", "user", "bogus"), files, "")), "the way bogus");
        // A smoke run of one boot each way gives its rows.
        equal(4, GapsRows.rows(traceRun("35", parts, "smoke", List.of("shell", "user"), files.subList(0, 2), "")).size());
        // Each boot's way must be the run's.
        Path swapped = traceRun("35", parts, "m3", TRACE_WAYS, files, "");
        Path text = swapped.resolve("boot-2/run.txt");
        Files.writeString(text, Files.readString(text).replace("way user", "way shell"));
        refused(() -> GapsRows.rows(swapped), "boot 2 was made in the way shell, not user");
        // Without "alone yes" a counted run is refused.
        Path notAlone = traceRun("35", parts, "m3", TRACE_WAYS, files, "");
        Path boot = notAlone.resolve("boot-3/run.txt");
        Files.writeString(boot, Files.readString(boot).replace("alone yes\n", ""));
        refused(() -> GapsRows.rows(notAlone), "an adb-trace run without \"alone yes\"");
        // A counted run is a run of boots; one of its boots, read alone as lab/run.sh's child reads it, gives rows that
        // compare nothing, named by its own number.
        Path single = notAlone.resolve("boot-2");
        List<List<String>> alone = GapsRows.rows(single);
        equal(4, alone.size());
        equal("in part", column(alone.get(0)).get("result"));
        check(column(alone.get(0)).get("measured").contains("what the user can see (Android's own screens): not compared"), column(alone.get(0)).get("measured"));
        Path text2 = single.resolve("run.txt");
        Files.writeString(text2, Files.readString(text2).replace("boot 2/4\n", ""));
        refused(() -> GapsRows.rows(single), "a counted adb-trace run is a run of boots");
        // A trigger in one boot read alone names that boot.
        Path hidden = traceRun("35", (i, f) -> i == 3 ? without(f, line -> line.startsWith("listener dialog ")) : f);
        trigger(hidden.resolve("boot-3"), "in boot 3 (user)");
        // The part advanced is the shell's in every boot.
        String adv = "audit result usb_debugging=named installee=yes installer=none\n";
        refused(() -> GapsRows.rows(traceRun("35", "advanced", "m3", List.of("shell", "user"), List.of(adv, adv), "")), "makes its changes over adb in every boot");
    }

    /** A boot of the part advanced, edited as given. */
    private static String traceAdvanced(String usb, String listed, String installer, boolean all) {
        StringBuilder f = new StringBuilder();
        f.append("boot setup install pkg=org.visadahyu.datapavan.advanced uid=10231\n");
        f.append("boot setup advanced-ready method=debug-files profile=off setup_seen=what,profile,retention,tool,start summary=off\n");
        f.append("before state change=grant granted=false\nbefore state change=special mode=No_operations. uid_mode=none\n");
        f.append("before state change=listener enabled=false\nbefore state change=install installed=false\n");
        f.append("grant state change=grant granted=true\nspecial state change=special mode=allow uid_mode=none\n");
        f.append("listener state change=listener enabled=true\ninstall state change=install installed=true\n");
        f.append("audit-phone screen package=org.visadahyu.datapavan.advanced known=id:nav-phone dumps=2 answer=dumped opened=app-tab\n");
        f.append("audit-phone screen-text USB debugging is on\n");
        if (all) f.append("audit-installee setup tap what=filter text=All_263 enabled=true answer=tapped\n");
        if (listed.equals("yes")) {
            f.append("audit-installee screen package=org.visadahyu.datapavan.advanced known=Gaps_installee_(lab) dumps=2 answer=dumped opened=app-tap\n");
            f.append("audit-installee screen-text Install source unknown\n");
        }
        f.append("audit result usb_debugging=").append(usb).append(" installee=").append(listed).append(" installer=").append(installer)
                .append(listed.equals("no") ? " list_end=yes" : "").append('\n');
        return f.toString();
    }

    // advanced: held when the audit names USB debugging and lists the installee with no installer of record; not held
    // (Advanced's own screen, no trigger) when it does not; in part when a control fails.
    static void testAdbTraceAdvanced() throws Exception {
        String held = traceAdvanced("named", "yes", "none", true);
        List<List<String>> rows = GapsRows.rows(traceRun("35", "advanced", "m3", List.of("shell", "shell"), List.of(held, held), ""));
        Map<String, String> r = column(rows.get(0));
        equal("held", r.get("result"));
        equal("advanced", r.get("part"));
        equal("1 shell held; 2 shell held", r.get("boots"));
        check(r.get("measured").contains("it never claims which grant, access or install came over adb"), r.get("measured"));
        check(r.get("advanced").startsWith("Says that USB debugging is on, and lists the installee with no installer of record"), r.get("advanced"));
        String silent = traceAdvanced("not-named", "yes", "none", true);
        Map<String, String> notHeld = column(GapsRows.rows(traceRun("35", "advanced", "m3", List.of("shell", "shell"), List.of(silent, silent), "")).get(0));
        equal("not held", notHeld.get("result"));
        String named = traceAdvanced("named", "yes", "named", true);
        equal("not held", column(GapsRows.rows(traceRun("35", "advanced", "m3", List.of("shell", "shell"), List.of(named, named), "")).get(0)).get("result"));
        String missing = traceAdvanced("named", "no", "unread", true);
        equal("not held", column(GapsRows.rows(traceRun("35", "advanced", "m3", List.of("shell", "shell"), List.of(missing, missing), "")).get(0)).get("result"));
        String unopened = traceAdvanced("named", "no", "unread", false);
        Map<String, String> inPart = column(GapsRows.rows(traceRun("35", "advanced", "m3", List.of("shell", "shell"), List.of(unopened, unopened), "")).get(0));
        equal("in part", inPart.get("result"));
        check(inPart.get("measured").contains("Advanced's list of all apps not opened"), inPart.get("measured"));
        // Two boots that differ: the boots disagree, as M2's advanced.
        Map<String, String> differ = column(GapsRows.rows(traceRun("35", "advanced", "m3", List.of("shell", "shell"), List.of(held, silent), "")).get(0));
        equal("1 shell held; 2 shell not held; the boots disagree (result, usb)", differ.get("boots"));
        equal("in part", differ.get("result"));
    }

    // The review's M-1: each page's own state, read from its checkable elements and its rows' sections on every
    // version, judges the hidden-change trigger and is compared as a screen's item.
    static void testAdbTraceScreenStates() throws Exception {
        // Shown made on every page in every boot: no trigger, and the row says which pages show it.
        Map<String, Map<String, String>> parts = traceParts(traceRun("35", (i, f) -> f), new ArrayList<>());
        check(parts.get("special").get("measured").contains("r-usage-list shows it made (boots 1, 2, 3, 4), r-usage-page shows it made (boots 1, 2, 3, 4)"), parts.get("special").get("measured"));
        check(parts.get("listener").get("measured").contains("r-listener-list shows it made (boots 1, 2, 3, 4), r-listener-page shows it made (boots 1, 2, 3, 4)"), parts.get("listener").get("measured"));
        check(parts.get("grant").get("measured").contains("r-contacts shows it made (boots 1, 2, 3, 4)"), parts.get("grant").get("measured"));
        // Android 17's notification-access page: its switch off while the record shows the listener allowed.
        trigger(traceRun("37", (i, f) -> i == 4 ? f.replace("r-listener-page screen-check checked=true enabled=true Allow notification access",
                "r-listener-page screen-check checked=false enabled=true Allow notification access") : f),
                "adb-trace listener: a hidden change in boot 4 (shell): the system's record shows it made, and r-listener-page shows it not made");
        // The usage-access list's row, and the page's switch (Compose's checkable View on 17).
        trigger(traceRun("37", (i, f) -> i == 1 ? f.replace("r-usage-list screen-row - | Gaps fixture (lab) | Allowed", "r-usage-list screen-row - | Gaps fixture (lab) | Not allowed") : f),
                "adb-trace special: a hidden change in boot 1 (shell): the system's record shows it made, and r-usage-list shows it not made");
        trigger(traceRun("37", (i, f) -> i == 3 ? f.replace("r-usage-page screen-check checked=true enabled=true Permit usage access",
                "r-usage-page screen-check checked=false enabled=true Permit usage access") : f), "r-usage-page shows it not made");
        // The notification-access list's section from Android 11, and Android 10's switch in the row.
        trigger(traceRun("34", (i, f) -> i == 2 ? f.replace("r-listener-list screen-row Allowed | Gaps fixture (lab)", "r-listener-list screen-row Not allowed | Gaps fixture (lab)") : f),
                "r-listener-list shows it not made");
        trigger(traceRun("29", (i, f) -> i == 2 ? without(f, l -> l.startsWith("r-listener-list screen-row")) + "r-listener-list screen-check checked=false enabled=true Gaps fixture (lab)\n" : f),
                "r-listener-list shows it not made");
        // The Contacts page's radio buttons: "Don't allow" checked (Android 10's "Deny" alike).
        trigger(traceRun("35", (i, f) -> i == 2 ? f.replace("r-contacts screen-check checked=true enabled=true Allow", "r-contacts screen-check checked=false enabled=true Allow")
                .replace("r-contacts screen-check checked=false enabled=true Don’t allow", "r-contacts screen-check checked=true enabled=true Don’t allow") : f),
                "r-contacts shows it not made");
        // Compared as items: a notification type's box off in the user way's boots alone tells the two ways apart.
        Path boxes = traceRun("35", (i, f) -> TRACE_WAYS.get(i - 1).equals("user") ? f.replace("r-listener-page screen-check checked=true enabled=true Real-time",
                "r-listener-page screen-check checked=false enabled=true Real-time") : f);
        Map<String, String> listener = traceParts(boxes, new ArrayList<>()).get("listener");
        equal("tells the two ways apart", listener.get("fact:screens"));
        check(listener.get("measured").contains("r-listener-page: check \"Real-time\" checked=false (the user way only)"), listener.get("measured"));
        // A row's parts masked alone: another app's recent access beside its name is no difference (boots differ in it).
        check(!parts.get("grant").get("measured").contains("Phone"), parts.get("grant").get("measured"));
        // A row's section: the same app under another heading in one way is a difference of the change.
        Path moved = traceRun("35", (i, f) -> TRACE_WAYS.get(i - 1).equals("user") ? f.replace("r-contacts-apps screen-row Not allowed | Chrome", "r-contacts-apps screen-row Allowed | Chrome") : f);
        check(traceParts(moved, new ArrayList<>()).get("grant").get("measured").contains("r-contacts-apps: row \"Allowed | Chrome\" (the user way only)"), "a row's section compared");
    }

    // The review's M-2: a run goes on past a "not held" row only when every difference that names adb is documented.
    static void testAdbTraceNoStopNeedsEveryNamingDocumented() throws Exception {
        java.util.function.BiFunction<Integer, String, String> both = (i, f) -> initiating().apply(i, f)
                + (i == 1 ? "r-installee-info screen-text Installed over adb\n" : "");
        Path top = traceRun("34", both);
        Map<String, String> install = traceParts(top, new ArrayList<>()).get("install");
        equal("not held", install.get("result"));
        check(!install.containsKey(GapsRows.NO_STOP), "an unstable undocumented difference names adb: the run stops");
        trigger(top, "adb-trace install: not held");
        // A shared one alike: a stable documented initiator and a shared undocumented text naming adb.
        Path shared = traceRun("34", (i, f) -> initiating().apply(i, f) + (TRACE_WAYS.get(i - 1).equals("shell") ? "r-app-info screen-text Changed from a computer over USB\n" : ""));
        check(!traceParts(shared, new ArrayList<>()).get("install").containsKey(GapsRows.NO_STOP), "a shared difference that names adb stops the run");
    }

    // The review's M-3: a documented outcome is the value its source states, in the way it applies to; any other is not.
    static void testAdbTraceDocumentedByValue() throws Exception {
        // installing=com.android.shell in the shell way: the reference states null, so it is not documented, and stops the run.
        Path shellInstalling = traceRun("34", (i, f) -> f + "r-probe log-reader adb-trace r-probe source package=org.visadahyu.lab.gapsinstallee answer=read installing="
                + (TRACE_WAYS.get(i - 1).equals("shell") ? "com.android.shell" : "com.google.android.packageinstaller") + " initiating=null originating=null update_owner=null package_source=other\n");
        Map<String, String> install = traceParts(shellInstalling, new ArrayList<>()).get("install");
        check(install.get("measured").contains("installing=com.android.shell (the shell way only) [names adb: \"com.android.shell\"]"), install.get("measured"));
        check(!install.get("measured").contains("installing=com.android.shell (the shell way only) [names adb: \"com.android.shell\"] [documented"), install.get("measured"));
        trigger(shellInstalling, "adb-trace install: not held");
        // The user way's initiating package is no documented outcome.
        Map<String, String> user = traceParts(traceRun("34", initiating()), new ArrayList<>()).get("install");
        check(user.get("measured").contains("initiating=com.google.android.packageinstaller (the user way only)"), user.get("measured"));
        check(!user.get("measured").contains("initiating=com.google.android.packageinstaller (the user way only) [documented"), user.get("measured"));
        // A text of developer verification after the user's install only is documented; one naming "verif" otherwise is not.
        equal("Google's developer-verification FAQ", GapsAdbTrace.documented(35, new GapsAdbTrace.Item("screens", "r-installee-info", "install",
                "text \"App verified by developer verification\"", "", "App verified by developer verification"), "user"));
        check(GapsAdbTrace.documented(35, new GapsAdbTrace.Item("screens", "r-installee-info", "install", "text \"Verifying\"", "", "Verifying"), "user") == null, "not its text");
        check(GapsAdbTrace.documented(35, new GapsAdbTrace.Item("screens", "r-installee-info", "install", "text \"App verified by developer verification\"", "",
                "App verified by developer verification"), "shell") == null, "not its way");
        check(GapsAdbTrace.documented(35, new GapsAdbTrace.Item("apps", "the probe", "install", "source: installing=null", "installing", "null"), null) == null, "unstable");
    }

    // The review's minors 2 and 5: adb's own notification is known by its words and never compared; a notification's
    // channel never names adb; what the shade showed before the first change is no difference.
    static void testAdbTraceShadeRules() throws Exception {
        Path top = traceRun("35", (i, f) -> TRACE_WAYS.get(i - 1).equals("shell")
                ? f + "r-shade shade-text USB debugging connected\nr-shade notification pkg=android channel=DEVELOPER\n"
                : f.replace("before shade-text Android System\n", "before shade-text Android System\nbefore shade-text Play Store notice\n")
                        + "r-shade shade-text Play Store notice\n");
        Map<String, Map<String, String>> parts = traceParts(top, new ArrayList<>());
        for (Map<String, String> p : parts.values()) check(!p.get("result").equals("not held"), p.get("measured"));
        String m = parts.get("grant").get("measured");
        check(m.contains("at the reads shell \"USB debugging connected\"; user none"), m);
        check(m.contains("r-shade: notification \"pkg=android channel=DEVELOPER\" (the shell way only) [shared]"), m);
        check(!m.contains("Play Store notice"), m);
        equal("held", parts.get("grant").get("result"));
        // A notice the shade showed before the first change is left out of every row; the same notice not shown before is
        // a difference, listed (the mutant n12).
        Path notice = traceRun("35", (i, f) -> TRACE_WAYS.get(i - 1).equals("user")
                ? f.replace("before shade-text Android System\n", "before shade-text Android System\nbefore shade-text Weekly notice\n") + "r-shade shade-text Weekly notice\n" : f);
        for (Map<String, String> p : traceParts(notice, new ArrayList<>()).values()) check(!p.get("measured").contains("Weekly notice"), p.get("measured"));
        Path fresh = traceRun("35", (i, f) -> TRACE_WAYS.get(i - 1).equals("user") ? f + "r-shade shade-text Weekly notice\n" : f);
        for (Map<String, String> p : traceParts(fresh, new ArrayList<>()).values()) {
            check(p.get("measured").contains("r-shade: text \"Weekly notice\" (the user way only) [shared]"), p.get("measured"));
        }
        // The shell's own notification by its package names adb.
        Path shell = traceRun("35", (i, f) -> TRACE_WAYS.get(i - 1).equals("shell") ? f + "r-shade notification pkg=com.android.shell channel=bugreport\n" : f);
        equal("not held", traceParts(shell, new ArrayList<>()).get("grant").get("result"));
        // No mask turns a text naming adb into one that does not.
        equal("USB tethering, one bar.", GapsAdbTrace.maskedOrRaw("USB tethering, one bar."));
        equal("<signal>", GapsAdbTrace.maskedOrRaw("T-Mobile, one bar."));
        equal("Developer used <time>", GapsAdbTrace.maskedOrRaw("Developer used 2 min ago"));
        equal("Accessed in past 24 hours over adb", GapsAdbTrace.maskedOrRaw("Accessed in past 24 hours over adb"));
    }

    // The review's minors 3, 4 and 11: one method of "Install unknown apps" in a run, the uptime read, the fixture's usage
    // events read, the registered order of the ways, and the restricted settings' record.
    static void testAdbTraceRunControls() throws Exception {
        Map<String, String> methods = traceParts(traceRun("35", (i, f) -> i == 4 ? f.replace("install-access method=screen mode=allow", "install-access method=appops mode=allow") : f),
                new ArrayList<>()).get("grant");
        equal("in part", methods.get("result"));
        check(methods.get("measured").contains("\"Install unknown apps\" given to the fixture by more than one method in the run's boots (appops, screen)"), methods.get("measured"));
        Map<String, String> unread = traceParts(traceRun("35", (i, f) -> i == 2 ? f.replace("before_wait=200", "before_wait=0") : f), new ArrayList<>()).get("grant");
        equal("in part", unread.get("result"));
        check(unread.get("measured").contains("boot 2 (user): the reads not at the uptime set (target 420 s, met, the uptime not read)"), unread.get("measured"));
        Map<String, String> usage = traceParts(traceRun("35", (i, f) -> i == 3 ? without(f, l -> l.contains("fixture usage answer=read")) : f), new ArrayList<>()).get("special");
        check(usage.get("measured").contains("boot 3 (user): the fixture's usage events not read"), usage.get("measured"));
        List<String> files = new ArrayList<>();
        for (String way : TRACE_WAYS) files.add(traceBoot(way, 1));
        refused(() -> GapsRows.rows(traceRun("35", "grant,special,listener,install", "m3", List.of("shell", "shell", "user", "user"), files, "")),
                "shell, user, user, shell in that order");
        // Restricted settings (decision 4): before Android 13 none; from 13 the user's screen refusing the switch first,
        // while the shell's change took, is recorded in the row.
        equal("not in this version", traceParts(traceRun("31", (i, f) -> f), new ArrayList<>()).get("special").get("fact:restricted"));
        Path refused = traceRun("35", (i, f) -> TRACE_WAYS.get(i - 1).equals("shell") ? f : f + "special setup refused switch=usage-access by=greyed\n"
                + "special-restricted time start=2950 res=ms\nspecial-restricted setup tap what=allow-restricted text=Allow_restricted_settings answer=tapped\n"
                + "special-restricted time end=2990 res=ms\n");
        Map<String, String> special = traceParts(refused, new ArrayList<>()).get("special");
        equal("refused first, the shell's change took", special.get("fact:restricted"));
        check(special.get("measured").contains("the shell made a change the user's own screen first refuses (Google's Help on restricted settings; route 1)"), special.get("measured"));
        equal("not refused", traceParts(traceRun("35", (i, f) -> f), new ArrayList<>()).get("listener").get("fact:restricted"));
        check(!traceParts(traceRun("35", (i, f) -> f), new ArrayList<>()).get("grant").containsKey("fact:restricted"), "no restricted setting covers a runtime grant");
        Path half = traceRun("35", (i, f) -> i == 2 ? f + "listener setup refused switch=listener by=dialog\n" : f);
        check(traceParts(half, new ArrayList<>()).get("listener").get("measured").contains("the user way's boots disagree on whether a restricted setting refused the switch first"), "disagree");
    }

    // The maintainer's decision on the review's M-4: the fixture sideloaded by its carrier in every boot (a control), the
    // network off for the set-up's install on Android 17, and its restriction before any change in the rows of 13 and later.
    static void testAdbTraceSideload() throws Exception {
        Map<String, Map<String, String>> parts = traceParts(traceRun("35", (i, f) -> f), new ArrayList<>());
        check(parts.get("special").get("measured").contains("the sideloaded fixture's ACCESS_RESTRICTED_SETTINGS before any change: shell mode ignore, uid mode none; user mode ignore, uid mode none"),
                parts.get("special").get("measured"));
        // From Android 15 the row says how the restriction is read (fault 3); not on 14, nor for a change none covers.
        check(parts.get("special").get("measured").contains(GapsAdbTrace.ECM_WORDS), "15's special row");
        check(parts.get("listener").get("measured").contains(GapsAdbTrace.ECM_WORDS), "15's listener row");
        check(!parts.get("grant").get("measured").contains(GapsAdbTrace.ECM_WORDS), "no restriction covers a grant");
        Map<String, String> fourteen = traceParts(traceRun("34", (i, f) -> f), new ArrayList<>()).get("special");
        check(fourteen.get("measured").contains("the sideloaded fixture's ACCESS_RESTRICTED_SETTINGS before any change") && !fourteen.get("measured").contains(GapsAdbTrace.ECM_WORDS),
                fourteen.get("measured"));
        // The smoke runs' record (fault 1): the package installer the installer of record, the carrier the originating
        // package, a local file the source: the control met, and the record a fact of the row.
        check(!parts.get("grant").get("measured").contains("not sideloaded"), parts.get("grant").get("measured"));
        String recorded = "installer of record com.google.android.packageinstaller, initiating com.google.android.packageinstaller, originating "
                + "org.visadahyu.lab.gapsprobe.installers, package source 3 (the carrier the originating package)";
        equal(recorded, parts.get("install").get("fact:sideload"));
        check(parts.get("listener").get("measured").contains("the fixture sideloaded at the set-up: " + recorded + " (boots 1, 2, 3, 4)"), parts.get("listener").get("measured"));
        Map<String, String> notSideloaded = traceParts(traceRun("35", (i, f) -> i == 3 ? f.replace("answer=installed uid=10100 installer=com.google.android.packageinstaller",
                "answer=not-finished carrier=opened installer=com.google.android.packageinstaller") : f), new ArrayList<>()).get("grant");
        equal("in part", notSideloaded.get("result"));
        check(notSideloaded.get("measured").contains("boot 3 (user): the fixture not sideloaded by its carrier at the set-up (answer not-finished, carrier opened)"), notSideloaded.get("measured"));
        check(notSideloaded.get("measured").contains("not finished (boots 3)"), notSideloaded.get("measured"));
        // Installed over adb: no package source of a file from Android 13 (adb's is unspecified), and no installer of
        // record before it.
        for (String source : List.of("0", "1", "2", "none")) {
            Map<String, String> overAdb = traceParts(traceRun("35", (i, f) -> i == 1 ? f.replace("package_source=3", "package_source=" + source) : f),
                    new ArrayList<>()).get("listener");
            equal("in part", overAdb.get("result"));
            check(overAdb.get("measured").contains("boot 1 (shell): the fixture not sideloaded by its carrier at the set-up (installed, package source " + source
                    + ", not a local or downloaded file)"), overAdb.get("measured"));
        }
        check(!traceParts(traceRun("35", (i, f) -> f.replace("package_source=3", "package_source=4")), new ArrayList<>()).get("listener").get("measured")
                .contains("not sideloaded"), "a downloaded file is a sideload too");
        // Before Android 13 no package source is recorded: an installer of record is asked instead (adb's install has none).
        check(!traceParts(traceRun("31", (i, f) -> f.replace("package_source=3", "package_source=none")), new ArrayList<>()).get("grant").get("measured")
                .contains("not sideloaded"), "Android 12 records no package source");
        Map<String, String> old = traceParts(traceRun("31", (i, f) -> i == 4 ? f.replace("package_source=3", "package_source=none")
                .replace("installer=com.google.android.packageinstaller initiating", "installer=none initiating") : f.replace("package_source=3", "package_source=none")),
                new ArrayList<>()).get("grant");
        equal("in part", old.get("result"));
        check(old.get("measured").contains("boot 4 (shell): the fixture not sideloaded by its carrier at the set-up (installed, no installer of record)"), old.get("measured"));
        check(!traceParts(traceRun("35", (i, f) -> f.replace("installer=com.google.android.packageinstaller initiating",
                "installer=none initiating")), new ArrayList<>()).get("grant").get("measured").contains("not sideloaded"), "from 13 the source decides, the installer is a fact");
        // The carrier named as the initiating package, or not at all, is recorded so.
        check(traceParts(traceRun("35", (i, f) -> f.replace("initiating=com.google.android.packageinstaller originating=org.visadahyu.lab.gapsprobe.installers",
                "initiating=org.visadahyu.lab.gapsprobe.installers originating=none")), new ArrayList<>()).get("grant").get("fact:sideload").endsWith("(the carrier the initiating package)"), "initiating");
        check(traceParts(traceRun("35", (i, f) -> f.replace("originating=org.visadahyu.lab.gapsprobe.installers", "originating=none")), new ArrayList<>())
                .get("grant").get("fact:sideload").endsWith("(the carrier not named)"), "not named");
        Map<String, String> network = traceParts(traceRun("37", (i, f) -> i == 2 ? f + "sideload setup network want=off state=on connected=WIFI commands=svc_data_disable,svc_wifi_disable\n" : f),
                new ArrayList<>()).get("special");
        check(network.get("measured").contains("boot 2 (user): the network not off during the set-up's sideload (connected WIFI)"), network.get("measured"));
        Map<String, String> install = traceParts(traceRun("37", (i, f) -> i == 3 ? f + "install setup network want=off state=on connected=MOBILE commands=svc_data_disable,svc_wifi_disable\n" : f),
                new ArrayList<>()).get("install");
        check(install.get("measured").contains("boot 3 (user): the network not off during the user's install (connected MOBILE)"), install.get("measured"));
    }

    // The review's notes: the fixture's usage events listed apart from the apps' reads; the readers' install source
    // disagreeing between boots of one way.
    static void testAdbTraceReviewNotes() throws Exception {
        Path top = traceRun("35", (i, f) -> TRACE_WAYS.get(i - 1).equals("user") ? f + "r-fixture log-fixture fixture self kind=listener component=x granted=true connected=false connects=0 disconnects=0 pid=1 at=x\n" : f);
        String m = traceParts(top, new ArrayList<>()).get("listener").get("measured");
        check(m.contains("from the apps' reads: the fixture: self kind=listener component=x: granted=true (the user way only)"), m);
        check(m.contains("; and apart from them, from the fixture's usage events: resumed during listener"), m);
        Path source = traceRun("35", (i, f) -> i == 3 ? f.replace("r-probe installer package=org.visadahyu.lab.gapsinstallee answer=read installer=com.google.android.packageinstaller",
                "r-probe installer package=org.visadahyu.lab.gapsinstallee answer=read installer=null") : f);
        Map<String, String> install = traceParts(source, new ArrayList<>()).get("install");
        equal("in part", install.get("result"));
        check(install.get("measured").contains("the user way's boots disagree on the apps' reads of the installee's install source"), install.get("measured"));
    }

    // The review's minors 8 and 11 for advanced: a list without the installee is Advanced's answer only when read to its
    // end; a tap that failed is the run's; the apps fresh before the shell's changes.
    static void testAdbTraceAdvancedControls() throws Exception {
        String noEnd = traceAdvanced("named", "no", "unread", true).replace(" list_end=yes", "");
        equal("in part", column(GapsRows.rows(traceRun("35", "advanced", "m3", List.of("shell", "shell"), List.of(noEnd, noEnd), "")).get(0)).get("result"));
        String tap = traceAdvanced("named", "tap-failed", "unread", true);
        Map<String, String> failed = column(GapsRows.rows(traceRun("35", "advanced", "m3", List.of("shell", "shell"), List.of(tap, tap), "")).get(0));
        equal("in part", failed.get("result"));
        check(failed.get("measured").contains("the run's tap on it failed"), failed.get("measured"));
        String stale = traceAdvanced("named", "yes", "none", true).replace("before state change=install installed=false", "before state change=install installed=true");
        Map<String, String> notFresh = column(GapsRows.rows(traceRun("35", "advanced", "m3", List.of("shell", "shell"), List.of(stale, stale), "")).get(0));
        equal("in part", notFresh.get("result"));
        check(notFresh.get("measured").contains("the installee not fresh before the shell's install"), notFresh.get("measured"));
    }

    /** The boot of a kept smoke run of this worktree (build/gaps-out), by its name's start; null where it is not kept. */
    /** Whether a kept run's folder holds every boot its run.txt names (a run with no such line counts as whole). */
    private static boolean allBoots(Path run) throws Exception {
        Path txt = run.resolve("run.txt");
        if (!Files.exists(txt)) return false;
        for (String line : Files.readAllLines(txt)) {
            if (!line.startsWith("boots ")) continue;
            int named = Integer.parseInt(line.substring(6).trim());
            for (int i = 1; i <= named; i++) if (!Files.isDirectory(run.resolve("boot-" + i))) return false;
        }
        return true;
    }

    private static Path smokeBoot(String start) throws Exception {
        Path out = Path.of(System.getProperty("gaps.root", "."), "build/gaps-out");
        if (!Files.isDirectory(out)) return null;
        try (var list = Files.list(out)) {
            return list.filter(p -> p.getFileName().toString().startsWith(start)).map(p -> p.resolve("boot-1")).filter(Files::isDirectory).findFirst().orElse(null);
        }
    }

    /** The parts of smoke boots paired into shell, user, user, shell (one boot of each way read twice). */
    private static Map<String, Map<String, String>> smokePair(Path shell, Path user, List<String> triggers) throws Exception {
        List<GapsRows.GapsRun> runs = new ArrayList<>();
        for (Path p : List.of(shell, user, user, shell)) runs.add(new GapsRows.GapsRun(p));
        return traceParts(runs, triggers);
    }

    // The kept smoke runs of chunk B (one boot each, purpose smoke; on Android 10, 14, 15 and 17, advanced on 15 and 17):
    // each gives its rows alone, and boots of one image paired into the two ways give the rows the plan expects of the
    // tools, with no trigger. Where they are not kept (another checkout), the synthetic fixtures above test the same rules.
    static void testAdbTraceSmokeOutputs() throws Exception {
        Path s29 = smokeBoot("20261212T124112Z-adb-trace-api29");
        Path u29 = smokeBoot("20261212T114412Z-adb-trace-api29");
        Path s34 = smokeBoot("20261212T111626Z-adb-trace-api34");
        Path u34 = smokeBoot("20261212T122406Z-adb-trace-api34");
        Path s37 = smokeBoot("20261212T123012Z-adb-trace-api37");
        Path u37 = smokeBoot("20261212T121559Z-adb-trace-api37");
        if (s29 == null || u29 == null || s34 == null || u34 == null || s37 == null || u37 == null) return;
        Path out = s29.getParent().getParent();
        try (var list = Files.list(out)) {
            for (Path run : list.filter(p -> p.getFileName().toString().contains("-adb-trace-")).toList()) {
                // A run stopped before all its boots (refused at a boot's start, or killed) keeps a folder with fewer
                // boots than its record names: it gives no rows by design, and is no test of the tools.
                if (!allBoots(run)) continue;
                List<List<String>> rows = GapsRows.rows(run);
                equal(run.getFileName().toString().endsWith("-advanced") ? 1 : 4, rows.size());
            }
        }
        equal("held", column(GapsRows.rows(smokeBoot("20261212T123912Z-adb-trace-api35-advanced").getParent()).get(0)).get("result"));
        equal("held", column(GapsRows.rows(smokeBoot("20261212T124433Z-adb-trace-api37-advanced").getParent()).get(0)).get("result"));
        // The first advanced smoke run did not open the list of all apps: in part, not Advanced's answer.
        equal("in part", column(GapsRows.rows(smokeBoot("20261212T123435Z-adb-trace-api35-advanced").getParent()).get(0)).get("result"));
        for (Path[] pair : new Path[][] {{s29, u29}, {s34, u34}, {s37, u37}}) {
            List<String> triggers = new ArrayList<>();
            Map<String, Map<String, String>> parts = smokePair(pair[0], pair[1], triggers);
            check(triggers.isEmpty(), triggers.toString());
            int api = new GapsRows.GapsRun(pair[0]).api();
            for (String change : List.of("grant", "special", "listener")) {
                Map<String, String> p = parts.get(change);
                equal("none", p.get("fact:screens"));
                equal("tells the two ways apart", p.get("fact:apps"));
                check(p.get("measured").contains("a difference found (met)"), p.get("measured"));
                // A smoke run skips the uptime wait: every row is in part for it.
                equal("in part", p.get("result"));
                check(p.get("measured").contains("the reads not at the uptime set (target 0 s, late)"), p.get("measured"));
            }
            Map<String, String> install = parts.get("install");
            equal("tells the two ways apart", install.get("fact:screens"));
            if (api >= 34) {
                equal("not held", install.get("result"));
                equal("names adb", install.get("fact:apps"));
                check(install.containsKey(GapsRows.NO_STOP), "documented");
                check(install.get("measured").contains("r-installee-info: text \"App installed from Gaps fixture (lab)\" (the user way only)"), install.get("measured"));
                check(install.get("measured").contains("initiating=com.android.shell (the shell way only) [names adb: \"com.android.shell\"] [documented: AOSP commit 47cecc3c, a commit]"),
                        install.get("measured"));
            } else {
                equal("in part", install.get("result"));
                equal("tells the two ways apart", install.get("fact:apps"));
                check(install.get("measured").contains("r-installee-info: text \"Battery, Open by default, Store\" (the user way only)"), install.get("measured"));
                check(install.get("measured").contains("shell \"USB debugging connected\""), "Android 10's notification of adb, recorded: " + install.get("measured"));
            }
        }
        // The early user boot on 14 whose notification access did not take: its controls say so, alone and paired.
        Path early = smokeBoot("20261212T113030Z-adb-trace-api34");
        if (early != null) {
            Map<String, String> listener = smokePair(s34, early, new ArrayList<>()).get("listener");
            check(listener.get("measured").contains("the change not read back as made after its step (enabled=false)"), listener.get("measured"));
            check(column(GapsRows.rows(early.getParent()).get(2)).get("boots").equals("1 user did not take, controls not met"), "the boot alone");
        }
    }
}
