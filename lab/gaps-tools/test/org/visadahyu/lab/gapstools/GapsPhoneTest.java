package org.visadahyu.lab.gapstools;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;

/** The unit tests of a phone's runs (M6, GapsPhone), on sessions shaped as lab/run-phone.sh writes them; GapsToolsTest runs them. */
final class GapsPhoneTest {
    private static final String UIDS = "package:org.visadahyu.lab.gapsprobe uid:10310\npackage:org.visadahyu.lab.gapsprobe.peer uid:10311\n"
            + "package:org.visadahyu.lab.gapsobserver uid:10312\n";
    private static final String IDENTITY = "maker samsung\nmaker_version One UI 3.1\nfingerprint samsung/lab/lab:11/RP1A.200720.012/X1:user/release-keys\n"
            + "security_patch 2023-03-01\nplay_update 2023-01\nresolver com.google.android.resolv@300900700\n";
    private static final long START = 1_797_900_000L;

    private GapsPhoneTest() {}

    private static void check(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
    }

    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("expected <" + expected + "> but was <" + actual + ">");
    }

    private static void refused(Callable<?> call, String expected) throws Exception {
        try {
            call.call();
        } catch (IllegalStateException e) {
            check(!(e instanceof GapsRows.TriggerException), "a trigger, not a refusal: " + e.getMessage());
            check(e.getMessage().contains(expected), "expected <" + expected + "> in <" + e.getMessage() + ">");
            return;
        }
        throw new AssertionError("not refused: " + expected);
    }

    private static void trigger(Path dir, String expected) throws Exception {
        try {
            GapsRows.rows(dir);
        } catch (GapsRows.TriggerException e) {
            check(e.getMessage().contains(expected), "expected <" + expected + "> in <" + e.getMessage() + ">");
            return;
        }
        throw new AssertionError("no trigger: " + expected);
    }

    private static Map<String, String> column(List<String> row) {
        Map<String, String> out = new HashMap<>();
        for (int i = 0; i < row.size(); i++) out.put(GapsCsv.COLUMNS.get(i), row.get(i));
        return out;
    }

    private static boolean timed(String behaviour) {
        return behaviour.equals("short-lived") || behaviour.equals("carried-by-system");
    }

    /** A run of sessions 3 hours apart, of one phone; each session's files, and lines added to every run.txt. */
    private static Path run(String behaviour, List<Map<String, String>> files) throws Exception {
        Path top = Files.createTempDirectory("gaps-phone");
        boolean observed = !behaviour.equals("proc-net");
        String who = observed ? "reference" : "none";
        String head = "behaviour " + behaviour + "\nandroid 11\napi 30\ndate 2026-12-22T10:00:00Z\nprobe_commit 0123456789ab\ntools_sha256 " + "ee".repeat(32)
                + "\npurpose m6\ntrials " + (timed(behaviour) ? 20 : 1) + "\ndevice SM-A405FN\n" + (behaviour.equals("carried-by-system") ? "parts resolver\n" : "");
        Files.writeString(top.resolve("run.txt"), head + "sessions " + files.size() + "\nobservers " + String.join(",", Collections.nCopies(files.size(), who))
                + "\nrun runs/test\n");
        for (int i = 0; i < files.size(); i++) {
            Path dir = Files.createDirectories(top.resolve("session-" + (i + 1)));
            long started = START + i * 3 * 3600L;
            Files.writeString(dir.resolve("run.txt"), head + "session " + (i + 1) + "/" + files.size() + "\n" + (observed ? "observer reference\n" : "")
                    + "capture none\nstarted " + started + "\nrun runs/test/session-" + (i + 1) + "\nended yes\nrestored yes\nfinished " + (started + 120) + "\n");
            Files.writeString(dir.resolve("image.txt"), IDENTITY);
            Files.writeString(dir.resolve("uids.txt"), UIDS);
            for (Map.Entry<String, String> file : files.get(i).entrySet()) Files.writeString(dir.resolve(file.getKey()), file.getValue());
        }
        return top;
    }

    /** One file of a session changed: the text replaced must be there. */
    private static Path edit(Path top, String file, String from, String to) throws Exception {
        String text = Files.readString(top.resolve(file));
        check(text.contains(from), "nothing to edit: " + from + " in " + file);
        Files.writeString(top.resolve(file), text.replace(from, to));
        return top;
    }

    private static String around(String... steps) {
        StringBuilder out = new StringBuilder();
        for (String step : steps) {
            for (String at : List.of("before", "after")) {
                out.append("observer step=").append(step).append(" at=").append(at).append(" running=true since=1797900010 same=yes routes=lab apps=lab lifetime_s=600\n");
            }
        }
        return out.toString();
    }

    private static Map<String, String> procNet(String tcp) {
        StringBuilder log = new StringBuilder();
        for (String f : List.of("tcp", "tcp6", "udp", "udp6", "unix", "route")) {
            log.append("proc-net once file=").append(f).append(" answer=").append(f.equals("tcp") ? tcp : "refused error=EACCES").append('\n');
        }
        return Map.of("probe.log", log + "proc-net once done\n");
    }

    private static Map<String, String> loopback(String flows) {
        return Map.of("probe.log", "loopback listen ready\nloopback connect v4 answer=match\nloopback connect v6 answer=match\nloopback connect done\n"
                + "loopback listen v4 accepted=yes ask=match\nloopback listen v6 accepted=yes ask=match\nloopback listen done\n",
                "flows-before.txt", "", "flows-after.txt", flows, "observed.txt", around("exchange"));
    }

    private static Map<String, String> vpnSeen() {
        String tun = "transports=vpn,wifi not_vpn=false iface=tun0 addresses=10.222.0.1/32 routes=2 dns=10.222.0.53\n";
        String wifi = "transports=wifi not_vpn=true iface=other v4=1 v6=2 routes=4 dns_servers=2\n";
        String face = "interface name=tun0 up=true addresses=10.222.0.1/32\n";
        String other = "interface other count=9 v4=2 v6=4\n";
        StringBuilder log = new StringBuilder();
        log.append("vpn-seen none active ").append(wifi).append("vpn-seen none network ").append(wifi).append("vpn-seen none ").append(other).append("vpn-seen none done\n");
        log.append("vpn-seen inside active ").append(tun).append("vpn-seen inside network ").append(wifi).append("vpn-seen inside network ").append(tun)
                .append("vpn-seen inside ").append(face).append("vpn-seen inside ").append(other).append("vpn-seen inside done\n");
        log.append("vpn-seen left-out active ").append(wifi).append("vpn-seen left-out network ").append(wifi).append("vpn-seen left-out network ").append(tun)
                .append("vpn-seen left-out ").append(face).append("vpn-seen left-out ").append(other).append("vpn-seen left-out done\n");
        return Map.of("probe.log", log.toString(), "observed.txt", around("inside", "left-out"));
    }

    /** One session of short-lived: 20 trials of each step, the first closed and open ones given without owner. */
    private static Map<String, String> shortLived(int udpClosed, int tcpClosed, int open) {
        Map<String, String> out = new TreeMap<>();
        StringBuilder log = new StringBuilder();
        int base = 40_000;
        for (String step : List.of("udp-closed", "udp-open", "tcp-closed", "tcp-open")) {
            StringBuilder flows = new StringBuilder();
            boolean udp = step.startsWith("udp");
            int without = step.endsWith("open") ? open : udp ? udpClosed : tcpClosed;
            for (int i = 0; i < 20; i++) {
                log.append("short-lived ").append(step).append(" trial=").append(i).append(" local=").append(base + i).append('\n');
                flows.append(udp ? "udp" : "tcp").append(" 10.222.0.1:").append(base + i).append(udp ? " 10.0.2.2:8796 " : " 10.0.2.2:8792 ")
                        .append(i < without ? "-" : "10310").append(" seen first=1797900011123 ask_us=").append(400 + i).append(" packets=1 - - -\n");
            }
            log.append("short-lived ").append(step).append(" done\n");
            out.put("flows-" + step + ".txt", flows + "others 3\n");
            base += 1000;
        }
        out.put("probe.log", log.toString());
        out.put("observed.txt", around("udp-closed", "udp-open", "tcp-closed", "tcp-open"));
        return out;
    }

    /** One session of the resolver's part: 20 lookups, the first ones' flows under the owner given. */
    private static Map<String, String> resolver(int odd, String owner) {
        StringBuilder log = new StringBuilder();
        StringBuilder flows = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            String name = "t" + i + "-ab.gaps.example";
            log.append("carried-by-system resolve-opportunistic trial=").append(i).append(" name=").append(name).append(" answer=none\n");
            if (i < odd && owner.isEmpty()) continue;
            boolean app = i < odd && owner.equals("app");
            flows.append("udp ").append(app ? "-" : "10.222.0.1:" + (41_000 + i)).append(" 10.222.0.53:53 ").append(i < odd ? owner : "10310").append(" seen first=")
                    .append(i < odd && !owner.equals("-") ? "-" : "1797900011123").append(" ask_us=300 packets=1 - ").append(name).append(" -\n");
        }
        return Map.of("probe.log", log + "carried-by-system resolve-opportunistic done\n", "flows-resolve-opportunistic.txt", flows + "others 2\n",
                "observed.txt", "private-dns mode=unset default=unset effective=opportunistic\n" + around("resolve-opportunistic"));
    }

    private static List<Map<String, String>> times(int n, Map<String, String> files) {
        return new ArrayList<>(Collections.nCopies(n, files));
    }

    static void testPhoneRowNamesThePhoneAndNoCapture() throws Exception {
        List<List<String>> rows = GapsRows.rows(run("loopback", times(2, loopback(""))));
        equal(1, rows.size());
        Map<String, String> row = column(rows.get(0));
        equal("held", row.get("result"));
        equal("SM-A405FN", row.get("device"));
        equal("samsung", row.get("maker"));
        equal("One UI 3.1", row.get("maker_version"));
        for (String column : List.of("image", "image_revision", "archive_sha1", "image_files_sha256", "emulator", "capture_sha256")) equal("-", row.get(column));
        equal("two apps exchanged the payload over 127.0.0.1: yes, over ::1: yes; the reference observer's flows to loopback: 0; no capture: the phone gives none"
                + "; an app without INTERNET: not run on the phone; 2 sessions of one phone, not restarted between them", row.get("measured"));
        equal("1 reference held; 2 reference held", row.get("boots"));
        equal(GapsPhone.REFERENCE_ONLY, row.get("observers"));
        check(row.get("observers").startsWith("reference only"), row.get("observers"));
    }

    static void testPhoneLoopbackInTheTunnelIsATrigger() throws Exception {
        String flow = "tcp 127.0.0.1:40000 127.0.0.1:8794 10311 seen first=1797900011123 ask_us=300 packets=2 - - -\n";
        trigger(run("loopback", List.of(loopback(""), loopback(flow))), "loopback -: not held");
        trigger(run("loopback", List.of(loopback(""), loopback(flow))), "tunnel is \"true\" on the phone, and \"false\" on the emulator");
    }

    // The same sessions with a capture that saw nothing give the same verdict, and one that saw the payload does not: the
    // dry run on an emulator compares the two. A counted run never has one.
    static void testPhoneWithAndWithoutACapture() throws Exception {
        Path top = run("loopback", times(1, loopback("")));
        for (String file : List.of("run.txt", "session-1/run.txt")) edit(top, file, "purpose m6", "purpose smoke\ntest_emulator yes");
        String without = column(GapsRows.rows(top).get(0)).get("result");
        edit(top, "session-1/run.txt", "capture none\n", "capture_sha256 " + "ab".repeat(32) + "\n");
        Files.writeString(top.resolve("session-1/capture.txt"), "packets 10\npattern gaps-loopback 0\n");
        Map<String, String> with = column(GapsRows.rows(top).get(0));
        equal(without, with.get("result"));
        check(with.get("measured").contains("; packets with the payload in the capture: 0;"), with.get("measured"));
        check(with.get("capture_sha256").matches("[0-9a-f]{64}"), with.get("capture_sha256"));
        Files.writeString(top.resolve("session-1/capture.txt"), "packets 10\npattern gaps-loopback 2\n");
        trigger(top, "loopback -: not held");
        // "capture none" beside a capture, and neither of them, are both refused.
        edit(top, "session-1/run.txt", "capture_sha256 " + "ab".repeat(32), "capture none");
        refused(() -> GapsRows.rows(top), "says \"capture none\", and the session holds a capture.txt");
        Files.delete(top.resolve("session-1/capture.txt"));
        edit(top, "session-1/run.txt", "capture none\n", "");
        refused(() -> GapsRows.rows(top), "without \"capture none\"");
        Path counted = edit(run("loopback", times(2, loopback(""))), "session-1/run.txt", "capture none\n", "");
        Files.writeString(counted.resolve("session-1/capture.txt"), "pattern gaps-loopback 0\n");
        refused(() -> GapsRows.rows(counted), "without \"capture none\"");
    }

    // An emulator's run without its capture stays not held, as before: only a phone may say that it has none.
    static void testEmulatorWithoutACaptureIsNotHeld() throws Exception {
        Path dir = Files.createTempDirectory("gaps-emulator");
        for (Map.Entry<String, String> f : loopback("").entrySet()) Files.writeString(dir.resolve(f.getKey()), f.getValue());
        Files.writeString(dir.resolve("run.txt"), "behaviour loopback\nandroid 11\napi 30\ndate 2026-12-22T10:00:00Z\npurpose m1\ncapture none\nalone yes\nrun runs/x\n");
        trigger(dir, "loopback -: not held");
    }

    static void testPhoneProcNetFacts() throws Exception {
        Map<String, String> row = column(GapsRows.rows(run("proc-net", times(2, procNet("refused error=EACCES")))).get(0));
        equal("held", row.get("result"));
        equal("none (no VPN in this behaviour)", row.get("observers"));
        equal("1 none held; 2 none held", row.get("boots"));
        equal("-", row.get("capture_sha256"));
        check(row.get("measured").endsWith("; no capture: the phone gives none"), row.get("measured"));
        trigger(run("proc-net", List.of(procNet("refused error=EACCES"), procNet("read lines=4"))), "proc-net -: not held");
        // Still closed, but not as on the emulator: a fact that differs is a trigger too.
        trigger(run("proc-net", times(2, procNet("refused error=ENOENT"))), "tcp is \"refused ENOENT\" on the phone, and \"refused EACCES\" on the emulator");
    }

    static void testPhoneVpnSeenFacts() throws Exception {
        Path top = run("vpn-seen", times(2, vpnSeen()));
        Map<String, String> row = column(GapsRows.rows(top).get(0));
        equal("held", row.get("result"));
        equal("inside the tunnel: own network a VPN, a VPN in getAllNetworks, interface tun0 10.222.0.1/32; left out: own network not a VPN (wifi), a VPN in "
                + "getAllNetworks, interface tun0 10.222.0.1/32; no VPN: own network not a VPN (wifi), no VPN in getAllNetworks, no tun interface; the VPN: the lab's "
                + "reference observer, whose tunnel takes the probe and its peer, then its peer alone (left out); 2 sessions of one phone, not restarted between them; no capture: the phone gives none", row.get("measured"));
        equal(GapsPhone.REFERENCE_ONLY, row.get("observers"));
        // The kernel's own "tunl0" is no VPN's interface: with no VPN, it changes no fact.
        edit(top, "session-1/probe.log", "vpn-seen none done", "vpn-seen none interface name=tunl0 up=false addresses=-\nvpn-seen none done");
        equal("held", column(GapsRows.rows(top).get(0)).get("result"));
        // Left out, and the phone hides the tunnel's interface: held by the source, and yet a fact that differs.
        edit(top, "session-2/probe.log", "vpn-seen left-out interface name=tun0 up=true addresses=10.222.0.1/32\n", "");
        trigger(top, "left-out is \"own-vpn=false listed=true tun=false\" on the phone");
    }

    static void testPhoneTimingRowOverSessions() throws Exception {
        List<Map<String, String>> files = List.of(shortLived(20, 18, 0), shortLived(15, 20, 0), shortLived(20, 17, 0), shortLived(10, 20, 0), shortLived(20, 19, 0));
        List<List<String>> rows = GapsRows.rows(run("short-lived", files));
        equal(2, rows.size());
        Map<String, String> udp = column(rows.get(0));
        equal("held", udp.get("result"));
        equal("100", udp.get("trials"));
        equal("85", udp.get("events"));
        int[] twenty = {20, 20, 20, 20, 20};
        equal(GapsWilson.formatCluster(new int[] {20, 15, 20, 10, 20}, twenty), udp.get("ci95_boots"));
        check(udp.get("boots").startsWith("1 reference 20/20; 2 reference 15/20; 3 reference 20/20; 4 reference 10/20; 5 reference 20/20; design effect ")
                && udp.get("boots").endsWith(" over 5 sessions"), udp.get("boots"));
        String measured = udp.get("measured");
        check(measured.contains("; the observer's question took a median of 410 microseconds (400 to 419)"), measured);
        // Far below the emulator's 98 of 100: reported with its interval, and no trigger.
        check(measured.contains("; the emulator's reference boots of the same version: 98 of 100, the question's median 354 microseconds"), measured);
        double[] d = GapsWilson.mover(0.85, GapsWilson.cluster(new int[] {20, 15, 20, 10, 20}, twenty), 0.98, GapsWilson.cluster(new int[] {20, 19, 20, 19, 20}, twenty));
        check(measured.contains(String.format(java.util.Locale.ROOT, "the difference of the two rates -0.130 (95 %% interval %.3f to %.3f), reported and not judged", d[0], d[1])), measured);
        check(!measured.contains("boots, the row"), measured);
        equal("94", column(rows.get(1)).get("events"));
    }

    static void testPhoneKeptOpenSocketWithoutOwnerIsATrigger() throws Exception {
        List<Map<String, String>> files = times(5, shortLived(20, 18, 0));
        files.set(3, shortLived(20, 18, 1));
        trigger(run("short-lived", files), "short-lived udp: 1 of 20 sockets kept open with no owner");
        // The same on what a session wrote before it ended part-way, which nothing else judges.
        Path top = run("short-lived", files);
        edit(top, "session-4/run.txt", "ended yes\n", "");
        check(GapsRows.triggers(top).held.stream().anyMatch(t -> t.contains("sockets kept open with no owner")), GapsRows.triggers(top).held.toString());
    }

    static void testPhoneResolverRow() throws Exception {
        Map<String, String> row = column(GapsRows.rows(run("carried-by-system", times(5, resolver(0, "")))).get(0));
        equal("resolver-opportunistic", row.get("part"));
        equal("measured", row.get("result"));
        equal("100", row.get("events"));
        equal("1.000", row.get("rate"));
        check(row.get("measured").contains("Private DNS opportunistic (the phone's own setting: mode=unset default=unset effective=opportunistic); "), row.get("measured"));
        check(row.get("measured").contains(", 0 without owner, and 10 of other apps, not counted"), row.get("measured"));
        check(row.get("measured").contains("the emulator's reference boots of the same version: 100 of 100"), row.get("measured"));
        // A lookup with no owner, or not seen: in part, with no rate, and no trigger.
        for (String owner : List.of("-", "")) {
            List<Map<String, String>> files = times(5, resolver(0, ""));
            files.set(2, resolver(1, owner));
            Map<String, String> part = column(GapsRows.rows(run("carried-by-system", files)).get(0));
            equal("in part", part.get("result"));
            equal("-", part.get("rate"));
        }
        // Under a UID of the system, which stays a number, or another app's, which does not: a trigger.
        for (String owner : List.of("1051", "app")) {
            List<Map<String, String>> files = times(5, resolver(0, ""));
            files.set(2, resolver(1, owner));
            trigger(run("carried-by-system", files), "resolver-opportunistic: 1 of 20 lookups under another UID than the probe's");
        }
    }

    static void testPhoneGates() throws Exception {
        for (String fact : List.of("ended", "restored")) {
            refused(() -> GapsRows.rows(edit(run("loopback", times(2, loopback(""))), "session-2/run.txt", fact + " yes", fact + " no")), "without \"" + fact + " yes\"");
        }
        refused(() -> GapsRows.rows(edit(run("loopback", times(2, loopback(""))), "session-1/run.txt", "ended yes", "network_apk_sha256 " + "aa".repeat(32) + "\nended yes")),
                "names a build of Advanced");
        // The observer's tunnel around the step: not read, down, started again, or read before the step alone.
        for (String[] e : new String[][] {{around("exchange"), "", "no reading of its observer's tunnel"}, {"at=after running=true", "at=after running=false", "not up around a step"},
                {"at=after running=true since=1797900010", "at=after running=true since=1797900050", "the session is void"},
                {"since=1797900010 same=yes", "since=1797900010 same=no", "the session is void"},
                {around("exchange").split("\n")[1] + "\n", "", "no reading of the observer's tunnel after the step exchange"}}) {
            refused(() -> GapsRows.rows(edit(run("loopback", times(2, loopback(""))), "session-2/observed.txt", e[0], e[1])), e[2]);
        }
        refused(() -> GapsRows.rows(edit(run("loopback", times(2, loopback(""))), "session-2/run.txt", "observer reference", "observer advanced")), "was observed by advanced");
        Path api = run("proc-net", times(2, procNet("refused error=EACCES")));
        for (String file : List.of("run.txt", "session-1/run.txt", "session-2/run.txt")) edit(api, file, "api 30", "api 31");
        refused(() -> GapsRows.rows(api), "for Android 11 (API 30) alone");
        refused(() -> GapsRows.rows(edit(run("proc-net", times(2, procNet("refused error=EACCES"))), "session-2/image.txt", "2023-03-01", "2023-04-01")),
                "session 2's security_patch is not session 1's: one run, one build of one phone");
        refused(() -> GapsRows.rows(edit(run("proc-net", times(2, procNet("refused error=EACCES"))), "session-2/run.txt", "SM-A405FN", "SM-A505FN")), "one run, one phone");
        refused(() -> GapsRows.rows(edit(run("proc-net", times(2, procNet("refused error=EACCES"))), "session-1/run.txt", "device SM-A405FN", "device SM-A405FN\ntest_emulator yes")),
                "a dry run on an emulator is never counted");
    }

    static void testAVpnsInterfaceNameExactly() {
        for (String name : List.of("tun0", "tun1", "tun12")) check(org.visadahyu.lab.gapsprobe.TunnelName.vpn(name), name);
        for (String name : List.of("tunl0", "tun", "tun0a", "atun0", "ip6tnl0", "wlan0", "")) check(!org.visadahyu.lab.gapsprobe.TunnelName.vpn(name), name);
        check(!org.visadahyu.lab.gapsprobe.TunnelName.vpn(null), "no name");
    }

    // A step of the probe that threw says "done" all the same: its session counts only with each of its trials, once.
    static void testPhoneStepsAreWhole() throws Exception {
        String last = "short-lived udp-closed trial=19 local=40019\n";
        for (String[] e : new String[][] {{last, "", "trial 19 has 0"}, {last, last + last, "trial 19 has 2"},
                {last, last + "short-lived udp-closed trial=20 local=40020\n", "has 21 trials, not 20"},
                {last, last + "short-lived udp-closed error x\n", "ended in an error"}, {last, last + "short-lived udp-closed error\n", "ended in an error"},
                {last, last + "withheld: a line the privacy check does not allow\n", "a line of it was withheld"}}) {
            Path top = edit(run("short-lived", times(5, shortLived(20, 18, 0))), "session-3/probe.log", e[0], e[1]);
            refused(() -> GapsRows.rows(top), e[2]);
        }
        refused(() -> GapsRows.rows(edit(run("proc-net", times(2, procNet("refused error=EACCES"))), "session-2/probe.log", "proc-net once done", "proc-net once error x\nproc-net once done")),
                "ended in an error");
        Path lookups = edit(run("carried-by-system", times(5, resolver(0, ""))), "session-1/probe.log", " trial=7 ", " trial=6 ");
        refused(() -> GapsRows.rows(lookups), "trial 6 has 2");
    }

    static void testPhoneSessionsApart() throws Exception {
        refused(() -> GapsRows.rows(run("loopback", times(1, loopback("")))), "needs 2 sessions");
        refused(() -> GapsRows.rows(run("short-lived", times(4, shortLived(20, 18, 0)))), "needs 5 sessions");
        String second = "started " + (START + 3 * 3600);
        refused(() -> GapsRows.rows(edit(run("loopback", times(2, loopback(""))), "session-2/run.txt", second, "started " + (START + 120 + 599))),
                "session 2 started less than 10 minutes after");
        GapsRows.rows(edit(run("loopback", times(2, loopback(""))), "session-2/run.txt", second, "started " + (START + 120 + 600)));
        // Five timing sessions 11 minutes apart: an hour of one day is close to one cluster.
        Path close = run("short-lived", times(5, shortLived(20, 18, 0)));
        for (int i = 1; i < 5; i++) {
            edit(close, "session-" + (i + 1) + "/run.txt", "started " + (START + i * 3 * 3600), "started " + (START + i * 800));
            edit(close, "session-" + (i + 1) + "/run.txt", "finished " + (START + i * 3 * 3600 + 120), "finished " + (START + i * 800 + 120));
        }
        refused(() -> GapsRows.rows(close), "span at least 6 hours");
        Path few = run("short-lived", times(5, shortLived(20, 18, 0)));
        for (String file : List.of("run.txt", "session-1/run.txt", "session-2/run.txt", "session-3/run.txt", "session-4/run.txt", "session-5/run.txt")) edit(few, file, "trials 20", "trials 10");
        refused(() -> GapsRows.rows(few), "needs 100 trials");
    }

    static void testPhonePurpose() throws Exception {
        for (String file : List.of("run.txt", "session-1/run.txt", "session-2/run.txt")) {
            // A phone's run under M1, and M6's purpose with no phone.
            Path m1 = run("proc-net", times(2, procNet("refused error=EACCES")));
            Path none = run("proc-net", times(2, procNet("refused error=EACCES")));
            if (!file.equals("run.txt")) continue;
            for (String f : List.of("run.txt", "session-1/run.txt", "session-2/run.txt")) edit(m1, f, "purpose m6", "purpose m1");
            refused(() -> GapsRows.rows(m1), "has the purpose m6");
            for (String f : List.of("run.txt", "session-1/run.txt")) edit(none, f, "device SM-A405FN\n", "");
            refused(() -> GapsRows.rows(none.resolve("session-1")), "the purpose m6 is a phone's");
        }
        Path webview = run("webview", times(2, Map.of("observed.txt", around("x"))));
        refused(() -> GapsRows.rows(webview), "M6 does not run webview");
        Path download = run("carried-by-system", times(5, resolver(0, "")));
        for (int i = 0; i <= 5; i++) edit(download, i == 0 ? "run.txt" : "session-" + i + "/run.txt", "parts resolver", "parts resolver,download");
        refused(() -> GapsRows.rows(download), "M6 does not run carried-by-system");
    }

    static void testPhoneSessionsThatDisagree() throws Exception {
        // Only a snapshot's hold can see it: every fact that could differ is a trigger first.
        List<String> row = GapsToolsTest.sample("proc-net", "-", "30", "m");
        row.set(GapsCsv.COLUMNS.indexOf("device"), "SM-A405FN");
        row.set(GapsCsv.COLUMNS.indexOf("boots"), "1 none held; 2 none in part; the sessions disagree (result)");
        Path csv = Files.createTempFile("results", ".csv");
        GapsRows.write(List.of(row), csv);
        equal(1, GapsSums.heldOut(csv).size());
        check(GapsSums.heldOut(csv).get(0).contains("|SM-A405FN: a one-trial row whose sessions disagree"), GapsSums.heldOut(csv).toString());
    }

    // The registered facts and counts are the published runs' own, read again here by the same code.
    static void testPhoneRegisteredFactsAreTheEmulators() throws Exception {
        Path docs = Path.of(System.getProperty("gaps.root", "."), "docs/platform-gaps");
        for (Map.Entry<String, Map<String, String>> e : GapsPhone.FACTS.entrySet()) {
            List<String> row = GapsRows.read(docs.resolve("results.csv")).stream()
                    .filter(r -> r.get(0).equals(e.getKey()) && column(r).get("api").equals("30") && column(r).get("device").equals("emulator")).findFirst().orElseThrow();
            Map<String, String> facts = GapsRows.load(docs.resolve(column(row).get("run"))).parts.get(0);
            for (Map.Entry<String, String> fact : e.getValue().entrySet()) equal(fact.getValue(), facts.get("fact:" + fact.getKey()));
        }
        for (Map.Entry<String, GapsPhone.Baseline> e : GapsPhone.BASELINES.entrySet()) {
            List<Integer> asked = new ArrayList<>();
            int g = 0;
            for (int i = 1; i <= 10; i++) {
                GapsRows.GapsRun boot = new GapsRows.GapsRun(docs.resolve(e.getValue().run).resolve("boot-" + i));
                if (!boot.observer().equals("reference")) continue;
                Map<String, String> part = GapsRows.parts(boot).stream().filter(p -> p.get("part").equals(e.getKey())).findFirst().orElseThrow();
                equal(Integer.toString(e.getValue().events[g]), part.get("events"));
                equal(Integer.toString(e.getValue().trials[g]), part.get("trials"));
                g++;
                if (e.getKey().startsWith("resolver")) {
                    // The probe's own lookups: this boot's tunnel took every app, a phone's takes the lab's alone.
                    List<String[]> own = new ArrayList<>();
                    for (String[] f : boot.flows("resolve-opportunistic")) if (f[9].endsWith(".gaps.example")) own.add(f);
                    asked.addAll(GapsPhone.asked(own, "udp", "10.222.0.53:53"));
                } else asked.addAll(GapsPhone.asked(boot.flows(e.getKey() + "-closed"), e.getKey(), e.getKey().equals("udp") ? "10.0.2.2:8796" : "10.0.2.2:8792"));
            }
            equal(5, g);
            equal(100, asked.size());
            equal(e.getValue().askMedian, GapsPhone.median(asked));
        }
    }

    // --- the columns, the tables and the pages -----------------------------------------------------------------------

    static void testColumnsBeforePhonesAreStillRead() throws Exception {
        Path csv = Files.createTempFile("results", ".csv");
        List<String> old = new ArrayList<>(GapsToolsTest.sample("proc-net", "-", "30", "a, b").subList(0, GapsCsv.COLUMNS_BEFORE_PHONES.size()));
        String before = GapsCsv.format(old);
        Files.writeString(csv, String.join(",", GapsCsv.COLUMNS_BEFORE_PHONES) + "\n" + before + "\n");
        equal(31, GapsCsv.COLUMNS_BEFORE_PHONES.size());
        GapsRows.write(GapsRows.read(csv), csv);
        List<String> lines = Files.readAllLines(csv);
        equal(String.join(",", GapsCsv.COLUMNS_BEFORE_PHONES) + ",device,maker,maker_version", lines.get(0));
        equal(before + ",emulator,-,-", lines.get(1));
        Files.writeString(csv, lines.get(0) + "\n" + before + ",-,-,-\n");
        try {
            GapsRows.read(csv);
            throw new AssertionError("a row that names no device was read");
        } catch (java.io.IOException e) {
            check(e.getMessage().contains("names no device"), e.getMessage());
        }
    }

    private static List<List<String>> mixed() throws Exception {
        List<List<String>> rows = new ArrayList<>();
        rows.add(GapsToolsTest.sample("proc-net", "-", "30", "the emulator's"));
        rows.add(GapsRows.rows(run("proc-net", times(2, procNet("refused error=EACCES")))).get(0));
        return rows;
    }

    static void testPhonesTableStandsApart() throws Exception {
        List<List<String>> rows = mixed();
        equal(GapsTable.results(rows.subList(0, 1)), GapsTable.results(rows));
        equal(GapsTable.images(rows.subList(0, 1)), GapsTable.images(rows));
        String[] lines = GapsTable.phones(rows).split("\n");
        equal(7, lines.length);
        equal("| samsung | SM-A405FN | 11 (API 30) | One UI 3.1 | `samsung/lab/lab:11/RP1A.200720.012/X1:user/release-keys` | 2023-03-01 | 2023-01 | `com.google.android.resolv@300900700` |", lines[2]);
        check(lines[4].contains("over sessions of one phone"), lines[4]);
        check(lines[6].startsWith("| SM-A405FN | 11 | `proc-net` | - | held | "), lines[6]);
        equal("No row from a phone yet.\n", GapsTable.phones(rows.subList(0, 1)));
        String readme = GapsTable.RESULTS_START + "\n" + GapsTable.RESULTS_END + "\n" + GapsTable.IMAGES_START + "\n" + GapsTable.IMAGES_END + "\n";
        GapsTable.write(readme, rows.subList(0, 1));
        try {
            GapsTable.write(readme, rows);
            throw new AssertionError("a phone's row with no table to stand in");
        } catch (IllegalArgumentException e) {
            check(e.getMessage().contains("phones"), e.getMessage());
        }
        String whole = GapsTable.write(readme + GapsTable.PHONES_START + "\n" + GapsTable.PHONES_END + "\n", rows);
        check(whole.contains(GapsTable.phones(rows)), whole);
        // A phone's row never takes the emulator's place, nor the other way round.
        Path csv = Files.createTempFile("results", ".csv");
        GapsRows.write(rows.subList(0, 1), csv);
        GapsRows.add(rows.subList(1, 2), csv);
        GapsRows.add(rows.subList(0, 1), csv);
        equal(2, GapsRows.read(csv).size());
    }

    static void testPagesCountPhonesApart() throws Exception {
        List<List<String>> rows = mixed();
        String page = "On <!-- count behaviour=proc-net part=- result=held -->?<!-- /count --> emulators, <!-- count behaviour=proc-net part=- device=SM-A405FN -->?<!-- /count --> phone.\n"
                + "<!-- rows behaviour=proc-net part=- columns=android,measured -->\n" + GapsPages.ROWS_END + "\n";
        GapsPages.Page written = GapsPages.write("P.md", page, rows);
        check(written.text.contains("result=held -->1<!-- /count --> emulators, "), written.text);
        check(written.text.contains("device=SM-A405FN -->1<!-- /count --> phone"), written.text);
        check(written.text.contains("the emulator's") && !written.text.contains("EACCES"), written.text);
        // The page's words and figures are what they were without the phone; its row must still be shown somewhere.
        equal(GapsPages.write("P.md", "<!-- rows behaviour=proc-net part=- columns=android,measured -->\n" + GapsPages.ROWS_END + "\n", rows.subList(0, 1)).text,
                GapsPages.write("P.md", "<!-- rows behaviour=proc-net part=- columns=android,measured -->\n" + GapsPages.ROWS_END + "\n", rows).text);
        equal(List.of("P.md: no block shows the row of proc-net, part -, Android 11 (the phone SM-A405FN), and no rows left out marker names it"),
                GapsPages.coverage(List.of(written), rows));
        GapsPages.Page phones = GapsPages.write("Q.md", "<!-- rows behaviour=proc-net part=- device=SM-A405FN columns=device,maker,maker_version,measured -->\n" + GapsPages.ROWS_END + "\n", rows);
        equal(List.of(), GapsPages.coverage(List.of(written, phones), rows));
        refused(() -> GapsPages.write("P.md", "<!-- count behaviour=proc-net part=- device=SM-X -->?<!-- /count -->\n", rows), "behaviour=proc-net device=SM-X selects no row");
    }

    static void testPhoneRunReachesResultsOnlyOncePromoted() throws Exception {
        Path docs = Files.createTempDirectory("gaps-docs");
        Path csv = docs.resolve("results.csv");
        Files.writeString(csv, String.join(",", GapsCsv.COLUMNS) + "\n", StandardCharsets.UTF_8);
        Path top = run("proc-net", times(2, procNet("refused error=EACCES")));
        refused(() -> {
            GapsRows.add(top, csv);
            return null;
        }, "promote it first");
        for (String f : List.of("run.txt", "session-1/run.txt", "session-2/run.txt")) edit(top, f, "purpose m6", "purpose smoke");
        refused(() -> {
            GapsRows.add(top, csv);
            return null;
        }, "a smoke run tests the tools");
    }
}
