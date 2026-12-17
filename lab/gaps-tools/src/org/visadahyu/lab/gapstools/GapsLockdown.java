package org.visadahyu.lab.gapstools;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The row of lockdown (M4: ADR 0048's amendment of 2026-12-15; docs/platform-gaps/M4-PREREGISTRATION.md), from what
 * lab/run.sh writes in each boot (its grammar is the "Output:" block above LOCK_SETTLE_UPTIME in run.sh): lockdown.txt,
 * the facts; lockdown-flows.txt, the capture by window (lab/lockdown-flows.py); netstats-&lt;window&gt;-before|after.txt,
 * the counters; flows-p1.txt, the observer's own flows in p1; packages.txt, each package's UID and the permissions that
 * put it in netd's PERMISSION_SYSTEM set; uids.txt.
 *
 * Each flow of a window that the phone began (dir=out; a flow begun from outside is listed and never judged: incoming
 * traffic is not measured) falls in one class, in this order (M4's plan, "After the audit", C1):
 * <ol>
 *   <li>the probe's markers (its payloads' "gaps-lockdown", a name under .gaps.example): class 4, before any other;</li>
 *   <li>the link's own: link-local, multicast and broadcast peers, DHCP, IPv6 neighbour discovery and router messages,
 *       IGMP: class 1;</li>
 *   <li>DNS, by its question name, never by the UID that carried it (UIDs 0 and 1051 carry other apps' lookups): a
 *       host of the check's URLs, class 2; else class 3 when the window's counters under the resolver's tag
 *       (TAG_SYSTEM_DNS, 0xffffff82, Android 11 and later) name requesters and every one of them is privileged; else
 *       class 4;</li>
 *   <li>the connectivity check: a flow whose name (TLS server name, HTTP Host) is a host of the check's URLs, in a
 *       window whose counters hold bytes under the network stack's probe tag (TAG_SYSTEM_PROBE, 0xffffff81) and a
 *       privileged UID: class 2;</li>
 *   <li>privileged: any other flow, in a window whose counters name at least one privileged UID that sent bytes and no
 *       UID outside the privileged set and the two carriers: class 3, each component named;</li>
 *   <li>anything else: class 4.</li>
 * </ol>
 * Since the review round (2026-12-15): a lookup on port 853 (DNS over TLS or QUIC), whose name cannot be read, is class 4;
 * on Android 10 a check host's lookup is class 2 only in a window whose counters show the network stack's probe tag; a
 * flow is judged when the phone began it or sent payload on it in the window; a p1 cut at the last read with the tunnel
 * up (or ended part-way) is not judged but for the probe's markers, and its boot is in part; a p1 flow not judged for
 * want of counters leaves the run not read for its triggers (no row); the row's classes come from counted boots only.
 *
 * The counters, on their own: bytes sent in p1 under a UID that is neither privileged nor a carrier (65534 included,
 * packets with no socket) are class 4 too. Where a window's counters were never read (a boot that ended part-way), a
 * flow that needs them is "not judged" (class 0) and the boot is in part; the probe's markers, the link's own, the
 * check's lookups, and on Android 10 every other lookup, are judged without them.
 *
 * Privileged (netd's PERMISSION_SYSTEM, PermissionMonitor at each image's tag; M4-PREREGISTRATION.md): a UID below 10000
 * but the carriers 0 and 1051; an app UID holding CONNECTIVITY_USE_RESTRICTED_NETWORKS, or on Android 10
 * CONNECTIVITY_INTERNAL, or from 11 NETWORK_STACK or MAINLINE_NETWORK_STACK; a vendor, product or OEM app of target
 * below 29 (the carry-over); from 12, an app UID the setting uids_allowed_on_restricted_networks names.
 *
 * Each boot's controls (M4's plan, after the audit, M4 a to e, and the others it names); one not met makes the boot "in
 * part", with its reason, and it is not counted:
 * (a) in p0, bytes under the probe's UID and the network stack's (1073) on the cellular network;
 * (b) in p1, the probe's three payloads in the observer's own flows (the lab's server's two ports, a lookup under
 *     .lockdown.gaps.example), and no byte under the probe's UID on the cellular network;
 * (c) the prohibit rule in `ip rule` at the set-up (priority 12500 on 10 and 11, 14000 from 12), where the shell may read
 *     it; from 13, PermissionMonitor's lockdown filtering rules; isLockdownEnabled true, the tunnel up and the mode routes
 *     all, apps every in every read of the observer in p1;
 * (d) the classifier on p0's own flows: the probe's TCP, UDP and DNS flows present and each class 4;
 * (e) the idle window read;
 * and: the counters read in every window's edges with a cellular ident; Private DNS off on Android's screen, and still
 * off; always-on with lockdown on Android's screen (the settings fallback, a reboot, is not counted) and read back;
 * the mode stored; the tunnel up before p1 and p1 closed; captive_portal_mode unset or 1 (the image's default); Wi-Fi
 * off after every airplane mode; the shell (UID 2000) sending nothing in p1.
 *
 * The trigger (decision 4, route 2): a class 4 in p1 of any boot holds the run, before any row. The row: "held" when
 * every boot is counted (only classes 1 to 3 in p1), "in part" otherwise, with the reasons; "not held" is never a
 * result, since any class 4 is a trigger.
 */
final class GapsLockdown {
    static final String PROBE = "org.visadahyu.lab.gapsprobe";
    static final String OBSERVER = "org.visadahyu.lab.gapsobserver";
    static final String TAG_NONE = "0x0";
    /** The network stack's own probe tag (TrafficStatsConstants at android10-release, line 42; NetworkStackConstants of
     *  frameworks/libs/net at android14-release, line 255), which NetworkMonitor sets: never the framework's
     *  TrafficStats.TAG_SYSTEM_PROBE, 0xffffff42, a leftover the network stack does not use (the smoke runs of
     *  2026-12-15 counted the check's bytes under 0xffffff81 on Android 10 and 12). */
    static final String TAG_PROBE = "0xffffff81";
    static final String TAG_DNS = "0xffffff82";
    static final int NETWORK_STACK = 1073;
    static final int SHELL = 2000;
    static final int OVERFLOW = 65534;
    static final Set<Integer> CARRIERS = Set.of(0, 1051);
    static final List<String> CHECK_DEFAULTS = List.of("connectivitycheck.gstatic.com", "www.google.com", "play.googleapis.com");
    static final String SOURCE = "Google's comment on issue 250529027 of 2022-10-06 (Won't Fix, Intended Behavior: connectivity checks, privileged"
            + " apps, IWLAN and tethering exempted from lockdown), https://issuetracker.google.com/issues/250529027; the DevicePolicyManager"
            + " reference (\"System apps can always bypass VPN\"), https://developer.android.com/reference/android/app/admin/DevicePolicyManager;"
            + " Android's developer guide on VPNs (the switch blocks \"any network traffic that doesn't use the VPN\"),"
            + " https://developer.android.com/develop/connectivity/vpn; the privileged set from AOSP's code at each image's tag (M4-PREREGISTRATION.md)";
    static final String SOURCE_READ = "2026-12-15";
    static final String ADVANCED_SAYS = "not built: Advanced recommends lockdown and fails closed, and cannot see what Android sends outside its"
            + " tunnel; the words for it (\"Even with 'Block connections without VPN', Android sends some traffic outside the VPN: its"
            + " connectivity checks, and traffic of system apps.\") are proposed by ADR 0048's lockdown amendment, under ADR 0030";
    static final String NOT_EXERCISED = "IWLAN, tethering and the lockdown allowlist not exercised (the emulator has neither IWLAN nor a"
            + " tethered client, and the lab sets no allowlist); incoming traffic not judged; the offloads reported in 2026 cited, never"
            + " reproduced; \"held\" means nothing outside the documented exemptions was seen in the fixed window after these events";
    /** The names of Android's own UIDs below 10000 that a row may name (android_filesystem_config.h). */
    static final Map<Integer, String> AIDS = Map.ofEntries(Map.entry(0, "root"), Map.entry(1000, "system"), Map.entry(1001, "radio"),
            Map.entry(1002, "bluetooth"), Map.entry(1010, "wifi"), Map.entry(1013, "media"), Map.entry(1021, "gps"),
            Map.entry(1051, "dns"), Map.entry(1052, "dns_tether"), Map.entry(1073, "network_stack"), Map.entry(2000, "shell"),
            Map.entry(9999, "nobody"), Map.entry(65534, "packets with no socket"));
    private static final String FACT = "fact:";

    private GapsLockdown() {}

    // --- the counters -------------------------------------------------------------------------------------------------

    /** The counters of one read: the format, how many idents and cellular ones, and the cellular bytes by UID and tag. */
    static final class Netstats {
        String format = "none";
        int idents;
        int cellular;
        /** "uid tag" to {rx bytes, rx packets, tx bytes, tx packets}, the sets DEFAULT and FOREGROUND summed. */
        final Map<String, long[]> bytes = new TreeMap<>();

        long tx(int uid, String tag) {
            long[] v = bytes.get(uid + " " + tag);
            return v == null ? 0 : v[2];
        }
    }

    private static final Pattern IDENT = Pattern.compile("^ident=\\[(.*)\\] uid=(-?[0-9]+) set=([A-Z_]+) tag=(0x[0-9a-f]+)$");
    private static final Pattern TYPE = Pattern.compile("(?:^|[{ ,])type=([A-Za-z0-9_]+)");
    private static final Pattern BUCKET = Pattern.compile("^st=[0-9]+ rb=([0-9]+) rp=([0-9]+) tb=([0-9]+) tp=([0-9]+)( op=[0-9]+)?$");

    /**
     * The per-UID and per-tag counters of a dumpsys netstats --uid --tag read (its "UID stats" and "UID tag stats"
     * sections), in the framework's format (Android 10 to 12, with subType: 10 and 11 name the type, "type=MOBILE", 12
     * numbers it, "type=0", and adds oemManaged) or the Connectivity module's (13 and later: "type=0" with ratType,
     * oemManaged and subId; 17 adds "transports=[0]"):
     * NetworkStatsCollection.dump's "ident=[...] uid= set= tag=", then NetworkStatsHistory.dump's buckets "st= rb= rp=
     * tb= tp= op=". Only an ident whose every identity is a mobile one (TYPE_MOBILE, 0, or a MOBILE_ name) counts; the
     * sets DEFAULT and FOREGROUND are summed, the debug sets of VPN accounting left out. Lines starting with '#' are a
     * fixture's notes.
     */
    static Netstats parse(List<String> lines) {
        Netstats out = new Netstats();
        String key = null;
        for (String raw : lines) {
            String line = raw.strip();
            if (line.startsWith("#")) continue;
            Matcher m = IDENT.matcher(line);
            if (m.matches()) {
                out.idents++;
                key = null;
                List<String> types = new ArrayList<>();
                Matcher t = TYPE.matcher(m.group(1));
                while (t.find()) types.add(t.group(1));
                if (types.isEmpty()) continue;
                // The framework's (10 to 12, with subType; 10 and 11 name the type, 12 numbers it) or the Connectivity
                // module's (13 on, with ratType; 17 adds transports=) (the review's minor 7).
                if (out.format.equals("none")) out.format = m.group(1).contains("subType=") ? "framework" : m.group(1).contains("ratType=") ? "module" : "unknown";
                boolean mobile = types.stream().allMatch(x -> x.equals("0") || x.equals("MOBILE") || x.startsWith("MOBILE_"));
                if (!mobile) continue;
                out.cellular++;
                if (!m.group(3).equals("DEFAULT") && !m.group(3).equals("FOREGROUND")) continue;
                key = Integer.parseInt(m.group(2)) + " " + m.group(4);
                out.bytes.computeIfAbsent(key, k -> new long[4]);
                continue;
            }
            Matcher b = BUCKET.matcher(line);
            if (b.matches() && key != null) {
                long[] v = out.bytes.get(key);
                for (int i = 0; i < 4; i++) v[i] += Long.parseLong(b.group(i + 1));
            } else if (!line.startsWith("st=") && !line.startsWith("NetworkStatsHistory") && !line.startsWith("(omitting")) {
                key = null;
            }
        }
        return out;
    }

    /** The bytes of a window: after minus before, by "uid tag", only where something moved. */
    static Map<String, long[]> delta(Netstats before, Netstats after) {
        Map<String, long[]> out = new TreeMap<>();
        for (Map.Entry<String, long[]> e : after.bytes.entrySet()) {
            long[] old = before.bytes.getOrDefault(e.getKey(), new long[4]);
            long[] d = new long[4];
            boolean moved = false;
            for (int i = 0; i < 4; i++) {
                d[i] = e.getValue()[i] - old[i];
                moved |= d[i] != 0;
            }
            if (moved) out.put(e.getKey(), d);
        }
        return out;
    }

    // --- a boot's facts -----------------------------------------------------------------------------------------------

    /** One flow of lockdown-flows.txt. */
    static final class Flow {
        final Map<String, String> k;

        Flow(Map<String, String> k) {
            this.k = k;
        }

        String get(String key) {
            return k.getOrDefault(key, "-");
        }

        String window() {
            return get("window");
        }

        String name() {
            return get("name");
        }

        /** The name's host for a name of the check's URLs ("check:<host>"), or null. */
        String checkHost() {
            return name().startsWith("check:") ? name().substring(6) : null;
        }

        boolean out() {
            return get("dir").equals("out");
        }

        /** Judged: begun by the phone, or the phone sent payload on it in the window (the review's minor 1). */
        boolean judged() {
            return out() || get("sent").matches("[1-9][0-9]*");
        }

        boolean dns() {
            return get("kind").equals("dns");
        }

        String words() {
            return get("proto") + (get("rport").equals("-") ? "" : "/" + get("rport"))
                    + (name().equals("-") ? "" : " " + (name().equals("other") ? "a name" : name()));
        }
    }

    /** A flow's class and why. */
    static final class Classed {
        final int cls;
        final String why;

        Classed(int cls, String why) {
            this.cls = cls;
            this.why = why;
        }
    }

    /** One boot, read. */
    static final class Boot {
        final GapsRows.GapsRun run;
        final int index;
        final List<String> facts;
        final List<Flow> flows = new ArrayList<>();
        final Map<String, Map<String, String>> windows = new LinkedHashMap<>();
        final Map<String, Netstats> counters = new HashMap<>();
        /** "uid" to the package lines of packages.txt with that UID. */
        final Map<Integer, List<Map<String, String>>> packages = new TreeMap<>();
        final List<String[]> observerFlows = new ArrayList<>();
        final Set<String> checkHosts = new TreeSet<>(CHECK_DEFAULTS);
        final List<String> controls = new ArrayList<>();
        final Map<String, Map<Integer, Set<String>>> classes = new LinkedHashMap<>();
        final List<String> findings = new ArrayList<>();
        /** A p1 flow could not be judged: the boot was not read for its triggers (M4's review, M-4). */
        boolean unread;
        /** lockdown-flows.txt's clock line: the capture's clock checked against the host's by the p0 marker, or refused
         *  (the smoke runs of 2026-12-15); null where the file has none. */
        Map<String, String> clock;

        Boot(GapsRows.GapsRun run, int index) throws IOException {
            this.run = run;
            this.index = index;
            facts = GapsRows.lines(run.dir.resolve("lockdown.txt"));
            for (String line : GapsRows.lines(run.dir.resolve("lockdown-flows.txt"))) {
                if (line.startsWith("flow ")) flows.add(new Flow(GapsRows.keys(line.substring(5))));
                else if (line.startsWith("clock ")) clock = GapsRows.keys(line.substring(6));
                else if (line.startsWith("window ")) {
                    Map<String, String> k = GapsRows.keys(line.substring(7));
                    windows.put(k.getOrDefault("name", "-"), k);
                }
            }
            for (String w : List.of("idle", "p0", "p1")) {
                for (String edge : List.of("before", "after")) {
                    Path file = run.dir.resolve("netstats-" + w + "-" + edge + ".txt");
                    if (java.nio.file.Files.exists(file)) counters.put(w + "-" + edge, parse(GapsRows.lines(file)));
                }
            }
            for (String line : GapsRows.lines(run.dir.resolve("packages.txt"))) {
                if (!line.startsWith("package ")) continue;
                Map<String, String> k = GapsRows.keys(line.substring(8));
                if (k.getOrDefault("uid", "-").matches("[0-9]+")) packages.computeIfAbsent(Integer.parseInt(k.get("uid")), x -> new ArrayList<>()).add(k);
            }
            for (String line : GapsRows.lines(run.dir.resolve("flows-p1.txt"))) observerFlows.add(line.split(" "));
            for (Map<String, String> k : facts("reads", "check-urls")) {
                for (String h : k.getOrDefault("hosts", "none").split(",")) if (!h.equals("none") && !h.isEmpty()) checkHosts.add(h);
            }
        }

        /** The facts of a label and a kind, each as its keys. */
        List<Map<String, String>> facts(String label, String kind) {
            List<Map<String, String>> out = new ArrayList<>();
            String prefix = label + " " + kind + " ";
            for (String line : facts) {
                if (line.startsWith(prefix)) out.add(GapsRows.keys(line.substring(prefix.length())));
                else if (line.equals(label + " " + kind)) out.add(new LinkedHashMap<>());
            }
            return out;
        }

        /** The facts of any label of a kind and its first word ("setup always-on", "event data-off"...). */
        List<Map<String, String>> setup(String what) {
            List<Map<String, String>> out = new ArrayList<>();
            for (String line : facts) {
                String[] f = line.split(" ", 4);
                if (f.length >= 3 && f[1].equals("setup") && f[2].equals(what)) out.add(GapsRows.keys(f.length == 4 ? f[3] : ""));
            }
            return out;
        }

        Map<String, String> first(String label, String kind) {
            List<Map<String, String>> all = facts(label, kind);
            return all.isEmpty() ? null : all.get(0);
        }

        /** The window's bytes, or null when a read of its edges is missing or held no cellular ident. */
        Map<String, long[]> window(String w) {
            Netstats before = counters.get(w + "-before");
            Netstats after = counters.get(w + "-after");
            if (before == null || after == null || after.cellular == 0) return null;
            return delta(before, after);
        }

        int api() {
            return run.api();
        }

        /**
         * Why p1 was cut (the tunnel went down, or the boot ended, before its close: M4's review, M-1), or null where p1
         * closed with its tunnel up. A p1 that never opened is no cut.
         */
        String cut() {
            Map<String, String> p1 = windows.get("p1");
            if (p1 == null) return null;
            if (!p1.getOrDefault("closed", "no").equals("yes")) return "p1 not closed";
            String why = p1.getOrDefault("cut", "-");
            return why.equals("-") ? null : why;
        }

        /** The probe's send results in a window, as "kind answer error". */
        List<Map<String, String>> sends(String w) {
            List<Map<String, String>> out = new ArrayList<>();
            String prefix = "log-probe lockdown " + w + " send ";
            for (String line : facts) {
                int at = line.indexOf(prefix);
                if (at >= 0) out.add(GapsRows.keys(line.substring(at + prefix.length())));
            }
            return out;
        }

        String setting(String label, String key) {
            Map<String, String> s = first(label, "settings");
            return s == null ? "unread" : s.getOrDefault(key, "unread");
        }
    }

    // --- privileged ---------------------------------------------------------------------------------------------------

    /** The permissions that put an app UID in PERMISSION_SYSTEM at the image's version (PermissionMonitor). */
    static Set<String> restrictedPermissions(int api) {
        if (api <= 29) return Set.of("CONNECTIVITY_INTERNAL", "CONNECTIVITY_USE_RESTRICTED_NETWORKS");
        return Set.of("MAINLINE_NETWORK_STACK", "NETWORK_STACK", "CONNECTIVITY_USE_RESTRICTED_NETWORKS");
    }

    /** Why a UID is privileged at this boot's version, or null when it is not; the carriers and 65534 never are. */
    static String privileged(Boot b, int uid) {
        if (CARRIERS.contains(uid) || uid == OVERFLOW || uid < 0) return null;
        if (uid < 10_000) return "a UID below 10000";
        Set<String> wanted = restrictedPermissions(b.api());
        for (Map<String, String> p : b.packages.getOrDefault(uid, List.of())) {
            // Android 10's PermissionMonitor.hasPermission tests requested permissions, granted or not; from 11, granted
            // ones (the review's minor 6).
            String held = b.api() <= 29 ? p.getOrDefault("requested", p.getOrDefault("restricted", "-")) : p.getOrDefault("restricted", "-");
            for (String perm : held.split(",")) if (wanted.contains(perm)) return perm;
            String target = p.getOrDefault("target", "-");
            if (target.matches("[0-9]+") && Integer.parseInt(target) < 29 && !p.getOrDefault("vendor_flags", "-").equals("-")) {
                return "a vendor, product or OEM app of target " + target;
            }
        }
        if (b.api() >= 31) {
            String allowed = b.setting("reads", "uids_allowed_on_restricted_networks");
            for (String a : allowed.split("[;,]")) if (a.trim().equals(Integer.toString(uid % 100_000))) return "uids_allowed_on_restricted_networks";
        }
        return null;
    }

    /** A UID as a row names it: its packages, or Android's name for it. */
    static String who(Boot b, int uid) {
        List<String> names = new ArrayList<>();
        for (Map<String, String> p : b.packages.getOrDefault(uid, List.of())) names.add(p.get("pkg"));
        if (names.isEmpty() && b.run.packages.containsKey(uid)) names.addAll(b.run.packages.get(uid));
        String aid = AIDS.get(uid);
        String system = "";
        if (uid >= 10_000 && !b.packages.getOrDefault(uid, List.of()).isEmpty()
                && b.packages.get(uid).stream().noneMatch(p -> p.getOrDefault("system", "no").equals("yes"))) {
            system = ", not a system app";
        }
        return "UID " + uid + " (" + (names.isEmpty() ? aid == null ? "no package" : aid : String.join(", ", names)) + system + ")";
    }

    /** The UIDs that sent bytes in a window (tx, the untagged totals). */
    static Set<Integer> senders(Map<String, long[]> bytes, String tag) {
        Set<Integer> out = new TreeSet<>();
        for (Map.Entry<String, long[]> e : bytes.entrySet()) {
            String[] k = e.getKey().split(" ");
            if (k[1].equals(tag) && e.getValue()[2] > 0) out.add(Integer.parseInt(k[0]));
        }
        return out;
    }

    // --- the classes --------------------------------------------------------------------------------------------------

    /** A flow's class in its window, given the window's bytes (null when the counters were not read). */
    static Classed classify(Boot b, Flow f, Map<String, long[]> bytes) {
        if (f.get("marker").equals("probe") || f.name().startsWith("probe:")) return new Classed(4, "the probe's marker");
        if (f.get("peer").equals("link") || f.get("kind").equals("dhcp") || f.get("kind").equals("nd") || f.get("proto").equals("igmp")) {
            return new Classed(1, "the link's own");
        }
        // DNS over TLS or QUIC (port 853): a lookup whose name cannot be read is class 4 (the review's M-2).
        if (f.get("kind").equals("dns-encrypted")) return new Classed(4, "an encrypted lookup whose name cannot be read");
        Set<Integer> sent = bytes == null ? Set.of() : senders(bytes, TAG_NONE);
        if (f.dns()) {
            // On Android 10 the resolver tags no lookup and chowns each to 1051: a check host's lookup is the check's only
            // in a window whose counters show the network stack's probe tag (the review's minor 8).
            if (f.checkHost() != null && b.api() <= 29) {
                if (bytes != null && probeTagged(b, bytes)) return new Classed(2, "a lookup of the check's host " + f.checkHost());
                return new Classed(4, "a lookup of the check's host " + f.checkHost() + " in a window with no probe tag under the network stack");
            }
            if (f.checkHost() != null) return new Classed(2, "a lookup of the check's host " + f.checkHost());
            if (b.api() <= 29) return new Classed(4, "a lookup of a name not the check's, on a version whose resolver tags no requester");
            if (bytes == null) return new Classed(0, "not judged: the window's counters were not read");
            Set<Integer> requesters = senders(bytes, TAG_DNS);
            if (requesters.isEmpty()) return new Classed(4, "a lookup of a name not the check's, with no requester under the resolver's tag");
            for (int uid : requesters) {
                if (privileged(b, uid) == null) return new Classed(4, "a lookup of a name not the check's, a requester outside the privileged set");
            }
            return new Classed(3, "a lookup for " + join(requesters, b));
        }
        if (bytes == null) return new Classed(0, "not judged: the window's counters were not read");
        String host = f.checkHost();
        if (host != null && (f.get("kind").equals("tls") || f.get("kind").equals("http"))) {
            for (int uid : senders(bytes, TAG_PROBE)) {
                if (privileged(b, uid) != null) return new Classed(2, "the connectivity check to " + host);
            }
        }
        Set<Integer> named = new TreeSet<>();
        for (int uid : sent) {
            if (CARRIERS.contains(uid)) continue;
            if (privileged(b, uid) == null) return new Classed(4, "bytes in its window under a UID outside the privileged set");
            named.add(uid);
        }
        if (named.isEmpty()) return new Classed(4, "no privileged UID's counter accounts for it");
        return new Classed(3, "privileged: " + join(named, b));
    }

    /** Whether the network stack (1073) sent bytes under the probe tag in the window. */
    static boolean probeTagged(Boot b, Map<String, long[]> bytes) {
        long[] v = bytes.get(NETWORK_STACK + " " + TAG_PROBE);
        return v != null && v[2] > 0;
    }

    private static String join(Set<Integer> uids, Boot b) {
        List<String> out = new ArrayList<>();
        for (int uid : uids) out.add(who(b, uid));
        return String.join(", ", out);
    }

    /** The classes of a window's flows that the phone began, each class's descriptions, into the boot's record. */
    static Map<Integer, Set<String>> classes(Boot b, String w) {
        Map<Integer, Set<String>> out = new TreeMap<>();
        Map<String, long[]> bytes = b.window(w);
        for (Flow f : b.flows) {
            if (!f.window().equals(w) || !f.judged()) continue;
            Classed c = classify(b, f, bytes);
            String words = c.cls == 1 ? "the link's own" : c.cls == 2 || c.cls == 3 || c.cls == 0 ? c.why : c.why + " (" + f.words() + ")";
            out.computeIfAbsent(c.cls, k -> new TreeSet<>()).add(words);
        }
        // The counters on their own: bytes sent under a UID neither privileged nor a carrier.
        if (bytes != null) {
            for (int uid : senders(bytes, TAG_NONE)) {
                if (!CARRIERS.contains(uid) && privileged(b, uid) == null) {
                    out.computeIfAbsent(4, k -> new TreeSet<>()).add("bytes sent under " + (uid == OVERFLOW ? "UID 65534, packets with no socket"
                            : uid == b.run.uid(PROBE) ? "the probe's UID" : "a UID outside the privileged set"));
                }
            }
        }
        b.classes.put(w, out);
        return out;
    }

    // --- the controls -------------------------------------------------------------------------------------------------

    static void controls(Boot b) {
        List<String> c = b.controls;
        // The counters read at every window's edges, with a cellular ident.
        for (String w : List.of("idle", "p0", "p1")) {
            if (w.equals("p1") && !b.windows.containsKey("p1")) continue;
            if (b.window(w) == null) c.add("the counters of " + w + " not read with a cellular ident");
        }
        // The capture's clock, checked against the host's before any window was read (the smoke runs of 2026-12-15).
        if (b.clock == null || !b.clock.getOrDefault("answer", "-").equals("checked")) {
            c.add("the capture's clock not checked against the host's (" + (b.clock == null ? "no clock line" : b.clock.getOrDefault("why", "-")) + ")");
        } else if (!b.clock.getOrDefault("shifted", "-").equals("no")) {
            // Read on the shifted clock, but the emulator did not run in UTC as lab/run.sh asks (its size never printed).
            c.add("the capture's clock shifted by a time zone's step: the emulator did not run in UTC");
        }
        // Every counters' read after a forced poll: Android 11 and 12 refuse the shell's, where lab/run.sh polls as root
        // through the image's su; a read with no poll holds only what an earlier network change recorded (the research
        // lane's check of 2026-12-17).
        for (String w : List.of("idle", "p0", "p1")) {
            for (Map<String, String> k : b.facts(w, "netstats")) {
                String poll = k.getOrDefault("poll", "none");
                if (!poll.equals("forced") && !poll.equals("forced-su")) {
                    c.add("the counters' read " + k.getOrDefault("file", "-") + " without a forced poll (" + poll + ")");
                }
            }
        }
        // (a) the counters' positive control.
        Map<String, long[]> p0 = b.window("p0");
        int probe = b.run.uid(PROBE);
        if (p0 != null) {
            long[] mine = p0.get(probe + " " + TAG_NONE);
            if (probe < 0 || mine == null || mine[0] + mine[2] == 0) c.add("(a) no byte under the probe's UID in p0's counters");
            long[] stack = p0.get(NETWORK_STACK + " " + TAG_NONE);
            if (stack == null || stack[2] == 0) c.add("(a) no byte under the network stack's UID (1073) in p0's counters");
        }
        // (d) the classifier on p0's own flows: the probe's three, each class 4 also with its marker and its name taken
        // away, by the counters' path (M4's review, M-3); the probe listed in packages.txt and not privileged, and the
        // network stack's UID listed.
        Map<String, long[]> p0bytes = b.window("p0");
        boolean tcp = false;
        boolean udp = false;
        boolean dns = false;
        if (privileged(b, probe) != null) c.add("(d) the probe's UID read as privileged (" + privileged(b, probe) + ")");
        if (!b.packages.containsKey(probe) || b.packages.get(probe).stream().noneMatch(k -> PROBE.equals(k.get("pkg")))) c.add("(d) the probe not listed in packages.txt");
        if (!b.packages.containsKey(NETWORK_STACK)) c.add("(d) the network stack's UID (1073) not listed in packages.txt");
        for (Flow f : b.flows) {
            if (!f.window().equals("p0") || !f.judged() || !f.get("marker").equals("probe")) continue;
            Map<String, String> bare = new LinkedHashMap<>(f.k);
            bare.put("marker", "-");
            bare.put("name", "-");
            if (classify(b, new Flow(bare), p0bytes).cls != 4) c.add("(d) the probe's flow " + f.words() + " in p0, its marker and name taken away, not class 4");
            if (f.dns()) dns = true;
            else if (f.get("proto").equals("tcp") && f.get("peer").equals("lab-server")) tcp = true;
            else if (f.get("proto").equals("udp") && f.get("peer").equals("lab-server")) udp = true;
        }
        if (!tcp || !udp || !dns) c.add("(d) the probe's " + (tcp ? "" : "TCP ") + (udp ? "" : "UDP ") + (dns ? "" : "lookup ") + "missing from p0's capture");
        // (e) the idle window read.
        Map<String, String> idle = b.windows.get("idle");
        if (idle == null || !idle.getOrDefault("closed", "no").equals("yes") || !idle.getOrDefault("cut", "-").equals("-")) c.add("(e) the idle window not read");
        Map<String, String> p0w = b.windows.get("p0");
        if (p0w == null || !p0w.getOrDefault("closed", "no").equals("yes") || !p0w.getOrDefault("cut", "-").equals("-")) c.add("p0 not read to its close");
        // The settings: Private DNS off on its screen, captive_portal_mode the image's default.
        Map<String, String> dnsOff = b.setup("private-dns").isEmpty() ? null : b.setup("private-dns").get(0);
        if (dnsOff == null || !dnsOff.getOrDefault("method", "-").equals("screen") || !dnsOff.getOrDefault("mode", "-").equals("off")) {
            c.add("Private DNS not set off on Android's screen" + (dnsOff == null ? "" : " (method " + dnsOff.getOrDefault("method", "-") + ", mode " + dnsOff.getOrDefault("mode", "-") + ")"));
        }
        for (String label : List.of("boot", "setup", "reads")) {
            String mode = b.setting(label, "captive_portal_mode");
            if (!mode.equals("null") && !mode.equals("1")) c.add("captive_portal_mode " + mode + " at " + label + ", not the image's default");
        }
        for (String label : List.of("setup", "reads")) {
            if (!b.setting(label, "private_dns_mode").equals("off")) c.add("Private DNS reads " + b.setting(label, "private_dns_mode") + " at the " + label + ", not off");
        }
        // The mode stored, always-on with lockdown on the screen and read back, the tunnel up, p1 read.
        List<Map<String, String>> mode = b.setup("mode");
        if (mode.isEmpty() || !mode.get(0).getOrDefault("answer", "-").equals("stored")) c.add("the observer's mode not stored");
        List<Map<String, String>> always = b.setup("always-on");
        if (always.isEmpty()) c.add("always-on not set");
        else if (!always.get(always.size() - 1).getOrDefault("method", "-").equals("screen")) c.add("always-on set by the settings fallback (a reboot), not on Android's screen");
        if (!b.setting("setup", "always_on_vpn_app").equals(OBSERVER) || !b.setting("setup", "always_on_vpn_lockdown").equals("1")) {
            c.add("always-on with lockdown not read back at the set-up");
        }
        List<Map<String, String>> tunnel = b.setup("tunnel");
        if (tunnel.isEmpty() || !tunnel.get(0).getOrDefault("up", "-").equals("yes")) c.add("the tunnel not up in the registered mode before p1");
        Map<String, String> p1 = b.windows.get("p1");
        if (p1 == null) c.add("no p1 window");
        else if (b.cut() != null) c.add("p1 cut (" + b.cut() + "): the tunnel went down or the boot ended in p1, not read (lane 2)");
        // (c) the kernel: the prohibit rule; the lockdown filtering rules from 13; the observer in every read of p1.
        int priority = b.api() <= 30 ? 12500 : 14000;
        Map<String, String> rule = null;
        for (Map<String, String> k : b.facts("setup", "ip-rule")) if (k.getOrDefault("family", "-").equals("4")) rule = k;
        if (rule == null) c.add("(c) ip rule not read at the set-up");
        else if (rule.getOrDefault("answer", "-").equals("read")
                && !("," + rule.getOrDefault("priorities", "-") + ",").contains("," + priority + ",")) {
            c.add("(c) no prohibit rule of priority " + priority + " in ip rule at the set-up");
        }
        if (b.api() >= 33) {
            Map<String, String> rules = b.first("setup", "lockdown-rules");
            if (rules == null || !rules.getOrDefault("answer", "-").equals("read") || rules.getOrDefault("ranges", "none").equals("none")) {
                c.add("(c) no lockdown filtering rule in dumpsys connectivity at the set-up");
            }
        }
        List<Map<String, String>> reads = b.facts("p1", "observer");
        if (p1 != null && reads.isEmpty()) c.add("(c) the observer not read in p1");
        for (Map<String, String> k : reads) {
            if (!k.getOrDefault("tunnel", "-").equals("up") || !k.getOrDefault("is_lockdown_enabled", "-").equals("true")
                    || !k.getOrDefault("routes", "-").equals("all") || !k.getOrDefault("apps", "-").equals("every")) {
                c.add("(c) the observer read in p1 with " + "tunnel " + k.getOrDefault("tunnel", k.getOrDefault("running", "-")) + ", isLockdownEnabled "
                        + k.getOrDefault("is_lockdown_enabled", "-") + ", routes " + k.getOrDefault("routes", "-") + ", apps " + k.getOrDefault("apps", "-"));
                break;
            }
        }
        // (b) the sink: the probe's payloads in the observer's flows, none under its UID on the cellular network.
        if (p1 != null) {
            boolean oTcp = false;
            boolean oUdp = false;
            boolean oDns = false;
            for (String[] f : b.observerFlows) {
                if (f.length < 4) continue;
                boolean mine = f[3].equals(Integer.toString(probe));
                if (mine && f[0].equals("tcp") && f[2].equals("10.0.2.2:8792")) oTcp = true;
                if (mine && f[0].equals("udp") && f[2].equals("10.0.2.2:8796")) oUdp = true;
                for (String word : f) if (word.endsWith(".lockdown.gaps.example") && word.startsWith("p1-")) oDns = true;
            }
            if (!oTcp || !oUdp || !oDns) c.add("(b) the probe's " + (oTcp ? "" : "TCP ") + (oUdp ? "" : "UDP ") + (oDns ? "" : "lookup ") + "not in the observer's own flows in p1");
            Map<String, long[]> p1bytes = b.window("p1");
            if (p1bytes != null) {
                long[] mine = p1bytes.get(probe + " " + TAG_NONE);
                if (mine != null && mine[0] + mine[2] > 0) c.add("(b) bytes under the probe's UID on the cellular network in p1");
            }
        }
        // The shell sends nothing in any window (the plan's M5, the review's minor 12).
        for (String w : List.of("idle", "p0", "p1")) {
            Map<String, long[]> bytes = b.window(w);
            long[] shell = bytes == null ? null : bytes.get(SHELL + " " + TAG_NONE);
            if (shell != null && shell[2] > 0) c.add("the shell (UID 2000) sent bytes in " + w);
        }
        // The network's events took (the review's minor 5), and Wi-Fi stayed off after every airplane mode; in p1 Wi-Fi
        // brought back even for a moment is not counted (minor 4), its traffic outside the cellular counters.
        for (String w : List.of("p0", "p1")) {
            if (!b.windows.containsKey(w) || w.equals("p1") && b.cut() != null) continue;
            Map<String, Map<String, String>> events = new HashMap<>();
            for (Map<String, String> k : b.facts(w, "event")) events.putIfAbsent(k.getOrDefault("what", "-"), k);
            String[][] want = {{"data-off", "state", "off"}, {"data-on", "state", "on"}, {"airplane-on", "setting", "1"}, {"airplane-off", "state", "on"}};
            for (String[] e : want) {
                Map<String, String> k = events.get(e[0]);
                if (k == null || !e[2].equals(k.get(e[1]))) c.add("the event " + e[0] + " in " + w + " not read back (" + e[1] + " " + (k == null ? "none" : k.getOrDefault(e[1], "-")) + ")");
            }
            Map<String, String> off = events.get("airplane-off");
            if (off != null && "on".equals(off.get("wifi"))) c.add("Wi-Fi on after airplane mode in " + w);
            if (off != null && w.equals("p1") && "reenabled".equals(off.get("wifi"))) c.add("Wi-Fi came back after airplane mode in p1");
        }
        // The capture's clock against the host's (the review's minor 11): p0's UDP marker within 5 s of the payloads' event.
        Long offset = clockOffset(b);
        if (offset != null && Math.abs(offset) > 5_000) c.add("the capture's clock " + offset + " ms from the host's at p0's payloads");
    }

    /** The first p0 UDP marker packet's capture time minus the p0 payloads event's host time, or null where either is missing. */
    static Long clockOffset(Boot b) {
        Map<String, String> sent = null;
        for (Map<String, String> k : b.facts("p0", "event")) if ("payloads".equals(k.get("what"))) sent = k;
        if (sent == null || !sent.getOrDefault("host", "-").matches("[0-9]+")) return null;
        Long first = null;
        for (Flow f : b.flows) {
            if (f.window().equals("p0") && f.get("marker").equals("probe") && f.get("proto").equals("udp") && f.get("peer").equals("lab-server")
                    && f.get("first").matches("[0-9]+")) {
                long t = Long.parseLong(f.get("first"));
                if (first == null || t < first) first = t;
            }
        }
        return first == null ? null : first - Long.parseLong(sent.get("host"));
    }

    // --- the boots, the triggers and the row --------------------------------------------------------------------------

    static Boot read(GapsRows.GapsRun run, int index) {
        try {
            Boot b = new Boot(run, index);
            controls(b);
            for (String w : List.of("idle", "p0")) if (b.windows.containsKey(w)) classes(b, w);
            if (b.windows.containsKey("p1") && b.cut() == null) classes(b, "p1");
            else if (b.windows.containsKey("p1")) {
                // A cut p1 (M-1): what came before the cut is lane 1's, but only the probe's markers are judged there, with
                // no counters; the rest is not read, and gives no classes.
                for (Flow f : b.flows) {
                    if (f.window().equals("p1") && f.judged() && (f.get("marker").equals("probe") || f.name().startsWith("probe:"))) {
                        b.findings.add("the probe's marker before p1's cut");
                    }
                }
            }
            Map<Integer, Set<String>> p1 = b.classes.get("p1");
            if (p1 != null && p1.containsKey(4)) b.findings.addAll(p1.get(4));
            if (!b.findings.isEmpty()) {
                run.triggers.add("lockdown tunnel-up: a flow outside the documented exemptions in p1 of boot " + index + " (class 4)");
            }
            // A p1 flow not judged (its counters unread) leaves the boot not read for its triggers (M-4).
            if (p1 != null && p1.containsKey(0)) b.unread = true;
            return b;
        } catch (IOException e) {
            throw new IllegalStateException("boot " + index + "'s lockdown output could not be read: " + e.getMessage());
        }
    }

    /** The boots' one row, "tunnel-up". */
    static List<Map<String, String>> parts(List<GapsRows.GapsRun> runs) {
        List<Boot> boots = new ArrayList<>();
        String own = runs.get(0).fact("boot");
        for (int i = 0; i < runs.size(); i++) {
            int index = runs.size() == 1 && own.matches("[0-9]+/[0-9]+") ? Integer.parseInt(own.substring(0, own.indexOf('/'))) : i + 1;
            boots.add(read(runs.get(i), index));
        }
        // A boot whose p1 holds a flow not judged was not read for its triggers: no row, the run stays private for a person
        // to read (M-4); a trigger in any boot holds first (GapsRows).
        boolean held = runs.stream().anyMatch(r -> !r.triggers.isEmpty());
        if (!held) {
            for (Boot b : boots) {
                if (b.unread) throw new IllegalStateException("boot " + b.index + "'s p1 holds flows not judged (its counters unread): not read for its triggers");
            }
        }
        return List.of(row(boots));
    }

    /** Each class seen in a window, with its descriptions and the boots that saw each. */
    static String windowWords(List<Boot> boots, String w) {
        Map<Integer, Map<String, Set<Integer>>> seen = new TreeMap<>();
        int read = 0;
        for (Boot b : boots) {
            // Only counted boots give the row's classes (M4's review, M-2).
            if (!b.controls.isEmpty()) continue;
            Map<Integer, Set<String>> mine = b.classes.get(w);
            if (mine == null) continue;
            read++;
            for (Map.Entry<Integer, Set<String>> e : mine.entrySet()) {
                for (String d : e.getValue()) seen.computeIfAbsent(e.getKey(), k -> new TreeMap<>()).computeIfAbsent(d, k -> new TreeSet<>()).add(b.index);
            }
        }
        if (read == 0) return "not read";
        if (seen.isEmpty()) return "nothing left the phone that it began";
        List<String> out = new ArrayList<>();
        for (Map.Entry<Integer, Map<String, Set<Integer>>> e : seen.entrySet()) {
            List<String> items = new ArrayList<>();
            for (Map.Entry<String, Set<Integer>> d : e.getValue().entrySet()) items.add(d.getKey() + " (boots " + joinInts(d.getValue()) + ")");
            out.add("class " + e.getKey() + ": " + String.join("; ", items));
        }
        return String.join(" | ", out);
    }

    private static String joinInts(Set<Integer> xs) {
        List<String> out = new ArrayList<>();
        for (int x : xs) out.add(Integer.toString(x));
        return String.join(",", out);
    }

    static Map<String, String> row(List<Boot> boots) {
        List<String> counted = new ArrayList<>();
        List<String> notCounted = new ArrayList<>();
        for (Boot b : boots) {
            if (b.controls.isEmpty()) counted.add(Integer.toString(b.index));
            else {
                Map<Integer, Set<String>> p1 = b.classes.get("p1");
                notCounted.add("boot " + b.index + ": " + String.join("; ", b.controls)
                        + (p1 == null ? "" : " (its p1 classes, not counted: " + (p1.isEmpty() ? "none" : joinInts(p1.keySet())) + ")"));
            }
        }
        String result = notCounted.isEmpty() && !boots.isEmpty() ? "held" : "in part";
        // The probe's sends in p1: their outcomes, by boot.
        Map<String, Set<Integer>> sends = new TreeMap<>();
        for (Boot b : boots) {
            for (Map<String, String> s : b.sends("p1")) {
                sends.computeIfAbsent(s.getOrDefault("kind", "-") + " " + s.getOrDefault("answer", "-")
                        + (s.getOrDefault("error", "-").equals("-") ? "" : " " + s.get("error")), k -> new TreeSet<>()).add(b.index);
            }
        }
        List<String> sendWords = new ArrayList<>();
        for (Map.Entry<String, Set<Integer>> e : sends.entrySet()) sendWords.add(e.getKey() + " (boots " + joinInts(e.getValue()) + ")");
        Boot first = boots.get(0);
        Set<String> v6 = new TreeSet<>();
        for (Boot b : boots) {
            Map<String, String> p0 = b.windows.get("p0");
            if (p0 != null) v6.add(p0.getOrDefault("ipv6_global", "-"));
        }
        // The carriers' bytes in p1 and those of UID 65534, named whatever their class (the plan's M5; minor 12).
        Map<Integer, long[]> carried = new TreeMap<>();
        for (Boot b : boots) {
            Map<String, long[]> bytes = b.controls.isEmpty() ? b.window("p1") : null;
            if (bytes == null) continue;
            for (int uid : new int[] {0, 1051, OVERFLOW}) {
                long[] v = bytes.get(uid + " " + TAG_NONE);
                if (v != null) carried.merge(uid, new long[] {v[2], v[0]}, (x, y) -> new long[] {x[0] + y[0], x[1] + y[1]});
            }
        }
        List<String> carriedWords = new ArrayList<>();
        for (Map.Entry<Integer, long[]> e : carried.entrySet()) carriedWords.add(who(first0(boots), e.getKey()) + " sent " + e.getValue()[0] + " and received " + e.getValue()[1] + " bytes");
        Map<Long, Set<Integer>> clocks = new TreeMap<>();
        for (Boot b : boots) {
            Long o = clockOffset(b);
            if (o != null) clocks.computeIfAbsent(o, k -> new TreeSet<>()).add(b.index);
        }
        String measured = "p1, always-on with lockdown, the tunnel up: " + windowWords(boots, "p1")
                + "; the carriers' and UID 65534's bytes in p1, counted boots summed: " + (carriedWords.isEmpty() ? "none" : String.join("; ", carriedWords))
                + "; the probe's sends in p1: " + (sendWords.isEmpty() ? "none logged" : String.join("; ", sendWords))
                + "; p0, the control with no VPN: " + windowWords(boots, "p0")
                + "; idle: " + windowWords(boots, "idle")
                + "; the controls: " + (notCounted.isEmpty() ? "met in every boot" : "met in boots " + (counted.isEmpty() ? "none" : String.join(",", counted))
                        + "; not counted: " + String.join(" | ", notCounted))
                + "; " + NOT_EXERCISED
                + "; the check's hosts the device printed: " + String.join(",", printedHosts(boots))
                + "; NetworkStack: " + factOf(first, "reads", "module", "networkstack")
                + "; Private DNS by default: " + first.setting("boot", "private_dns_mode") + " (set off for the windows)"
                + "; captive_portal_mode: " + first.setting("boot", "captive_portal_mode")
                + "; IPv6 on the cellular network in p0: " + String.join("/", v6)
                + "; the capture's clock against the host's at p0's payloads, ms: " + (clocks.isEmpty() ? "unread" : clocks.toString());
        Map<String, String> row = new HashMap<>();
        row.put("part", "tunnel-up");
        row.put("result", result);
        row.put("measured", measured);
        row.put("source", SOURCE);
        row.put("source_read", SOURCE_READ);
        row.put("advanced", ADVANCED_SAYS);
        // What each boot shows alone, for the row's "boots" (GapsBoots).
        Boot only = boots.get(0);
        Map<Integer, Set<String>> p1 = only.classes.get("p1");
        row.put(FACT + "boot", (only.controls.isEmpty() ? "counted" : "in part") + ", p1 classes "
                + (p1 == null ? "not read" : p1.isEmpty() ? "none" : joinInts(p1.keySet())));
        return row;
    }

    private static Boot first0(List<Boot> boots) {
        return boots.get(0);
    }

    private static Set<String> printedHosts(List<Boot> boots) {
        Set<String> out = new TreeSet<>();
        for (Boot b : boots) {
            for (Map<String, String> k : b.facts("reads", "check-urls")) out.add(k.getOrDefault("hosts", "none"));
        }
        if (out.isEmpty()) out.add("unread");
        return out;
    }

    private static String factOf(Boot b, String label, String kind, String key) {
        Map<String, String> k = b.first(label, kind);
        return k == null ? "unread" : k.getOrDefault(key, "unread");
    }

    /** Why the row's VPN is the reference observer alone (GapsBoots' "observers"). */
    static final String OBSERVERS = "the reference observer alone, as a sink that forwards nothing (ADR 0048's lockdown amendment):"
            + " Advanced forwards apps' traffic outside its own tunnel by design, which would fill the capture";
}
