package org.visadahyu.lab.gapstools;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * The rows of one-vpn (M2: ADR 0048's amendment of 2026-12-11), one per part, from one-vpn-&lt;part&gt;.txt as lab/run.sh
 * writes it (its format is described at the top of run.sh's one-vpn block): "&lt;label&gt; &lt;kind&gt; &lt;fields&gt;".
 *
 * Who holds the slot at a read: the owners of the CONNECTED VPN networks that dumpsys connectivity lists, each named by
 * the UID the boot recorded at its installs (A, the lab's VPN; B, its peer; Advanced), or "none".
 *
 * - slot: held when no read lists two CONNECTED VPN networks for one user, every step of both variants was read, and
 *   the controls are met in both variants (A holding the slot alone at step 1, the probe's lookup there reaching A; B
 *   holding it alone at step 3, and after the user's switch of always-on to B at step 7, without and with lockdown);
 *   "not held" when two reads in a row list two; "in part" when a control fails, a step was not read, or one read
 *   alone lists two (a teardown caught at that moment). Two networks are two distinct netIds. Its facts: each step's
 *   slot holder.
 * - owner: each reader (the probe, its build for target 29, and the control that names both lab VPNs in its
 *   &lt;queries&gt;) and each set-up, each vector's outcome: "names A" (its answer holds A's package, A's UID or A's session
 *   name), "names a set of one: A" or "names a set with A (n)" (a list of packages: those whose VPN consent reads
 *   allowed, those that declare a VPN service), "nothing (...)", "refused (&lt;exception&gt;)", or "not in this version".
 *   The link properties (addresses, DNS servers, routes, MTU, interface) are listed, never judged: they tell a VPN apart
 *   only against outside knowledge of its parameters (the two lab VPNs' differ by design). A consent read with a UID the run gave (for a package the reader
 *   cannot see) is listed apart and never judged. The probe's watcher of VPN consent (startWatchingMode, running from
 *   the boot's start) is a vector of its own, "consent-watch": "names A" when a callback in the set-up's window named
 *   A's package. A's consent is given at the boot's start, outside every set-up's window, and again in
 *   o5-a-consent-again, set back to the default and then allowed while B is installed and consented. Held when no
 *   vector names A, or a set of one that is A, to any reader in a set-up where B is installed and consented; "not held"
 *   otherwise; "in part" when a control fails (A not up in a set-up that starts it; B not installed with its consent
 *   read back allowed in every set-up from o3 on; the visible control not seeing A; A's own read of getOwnerUid not
 *   naming itself from Android 11) or a set-up was not read. An outcome that a public source the page names already
 *   states (DOCUMENTED, the page's dated table) is "names A (documented: &lt;source&gt;)": it counts toward the result as
 *   any naming outcome does, and is never a trigger. Its facts: each reader's outcome of each vector in each set-up,
 *   by its category alone (the words before any parenthesis), so that two boots are compared on what a vector gave,
 *   never on its text.
 * - advanced: Advanced's onboarding run to its end and its lock open before the first read (the run's record, and
 *   Advanced's screen showing neither), Advanced holding the slot at the first read and B at the second; B stopped, no
 *   VPN up, before Advanced's next start, its Start tapped there and the dialog that follows read. Held when that dialog
 *   says that Advanced's VPN was last turned off by another VPN app or in Android's settings (its test tag
 *   other-vpn-maybe, or those words), never naming B as the app that took the slot; "not held" when it names B so (a
 *   trigger), or does not say it (Advanced's own screen, not an exposure: no trigger); "in part" when a control fails.
 *
 * A watcher's line ("vpn-watch ... time=&lt;ms&gt;") is placed in a read's window by its own time, against the device's
 * time that the run records at each step's end: the window of a read runs from the end of the read before it (or of the
 * boot's set-up) to the end of its own, so that a line logged before a variant's first step falls in that first step,
 * whenever the log stream delivered it. A file without those times (or a line without its own) keeps the lines where
 * they were collected.
 *
 * Triggers (M2's pre-registration, docs/platform-gaps/M2-PREREGISTRATION.md): two CONNECTED VPN networks for one user in two reads in a row;
 * a vector that names A, or a set of one that is A, to a reader in a set-up where B is installed and consented (the
 * set-ups of A alone never are), unless the outcome is documented; B holding the slot while A is the always-on VPN,
 * other than at step 7. GapsRows adds "not held", as for every row, but for a row that says why it is no trigger
 * (GapsRows.NO_STOP): owner's whose only naming outcomes are documented, and advanced's whose dialog does not say.
 */
final class GapsOneVpn {
    static final String A = "org.visadahyu.lab.gapsobserver";
    static final String B = A + ".peer";
    static final String ADVANCED = "org.visadahyu.datapavan.advanced";
    private static final String SESSION_A = "Gaps observer (lab)";
    private static final String LABEL_B = "Gaps observer B (lab)";
    static final List<String> READERS = List.of("probe", "reader29", "visible");
    static final List<String> VARIANTS = List.of("bstart", "blater");
    /** The slot's steps at which B must hold the slot alone, the controls that B can take it (and where). */
    static final Map<String, String> B_HOLDS = Map.of("s3-b-establish", "at step 3, once it establishes",
            "s7-b-always-on", "at step 7, after the user's switch of always-on to B", "s7l-b-lockdown",
            "at step 7, after the user's switch of always-on to B with lockdown");
    static final List<String> SLOT_STEPS = List.of("s1-a-up", "s2-b-prepare", "s3-b-establish", "s4-b-stop", "s5-a-always-on",
            "s5-b-prepare", "s5-b-establish", "s5-b-stop", "s6-a-lockdown", "s6-b-prepare", "s6-b-establish", "s6-b-stop",
            "s7-a-always-on", "s7-b-always-on", "s7l-a-lockdown", "s7l-b-lockdown", "reset");
    static final List<String> OWNER_SETUPS = List.of("o0-none", "o1-a-alone-lab", "o2-a-alone-every", "o3-a-b-lab", "o4-a-b-every",
            "o5-a-consent-again", "o6-a-always-on", "o7-a-lockdown");
    static final List<String> ADVANCED_READS = List.of("a1-advanced-up", "a2-b-took-slot", "a3-advanced-next-start");
    static final List<String> VECTORS = List.of("owner-uid", "admin-uids", "transport-info", "capabilities", "always-on-setting",
            "secure-table", "consent", "vpn-apps", "socket-owner", "link-properties");
    private static final String FACT = "fact:";
    private static final String UNDATED = "-";
    private static final String SLOT_SOURCE = "VpnService reference (\"There can be only one VPN connection running at the same time. "
            + "The existing interface is deactivated when a new one is created\"); Google's issue tracker, 37095758";
    private static final String OWNER_SOURCE = "NetworkCapabilities reference (getOwnerUid \"will only be populated for VPN... and only for "
            + "the network they own\")";
    private static final String ADVANCED_SOURCE = "ADR 0048, decision 3, as amended on 2026-12-11 (what Advanced shows)";
    private static final String ADVANCED_SAYS = "Says, in the dialog that follows the user's tap on Start at its next start with no other VPN up, "
            + "that its VPN was last turned off by another VPN app or in Android's settings, and never names the app that took the slot "
            + "(ADR 0048's amendment of 2026-12-11; measured in the part advanced)";
    /**
     * Outcomes that a public source the page names already states (M2's page, "Documented outcomes", dated 2026-12-11), by
     * API level and vector: on Android 10, the always-on VPN app read by name and through the whole secure settings
     * table (ADR 0059, point 6: the always-on VPN app, "where the phone lets it be read"), and the consent watcher (ADR
     * 0059, "Considered and not taken": startWatchingMode, open to any app on Android 10, reports which op of which
     * package changed).
     */
    static final Map<Integer, Map<String, String>> DOCUMENTED = Map.of(29, Map.of(
            "always-on-setting", "ADR 0059, point 6",
            "secure-table", "ADR 0059, point 6",
            "consent-watch", "ADR 0059, Considered and not taken"));
    /** Advanced's onboarding pages and the lock's, as lab/gaps-lib.sh's advanced_screen reads them. */
    private static final String SCREEN_CLEAR = "onboarding=no lock=no";

    private GapsOneVpn() {}

    /** One read of the file: what a label holds. */
    static final class Read {
        final String label;
        final List<String[]> agents = new ArrayList<>();
        boolean measured;
        String alwaysOn = "-";
        String lockdown = "-";
        final List<Map<String, String>> setup = new ArrayList<>();
        final Map<String, List<String>> probe = new LinkedHashMap<>();
        final List<String> observer = new ArrayList<>();
        final List<String> watch = new ArrayList<>();
        String reached;
        /** The probe's own answer to the lookup: "answer &lt;a&gt;, &lt;ms&gt; ms, error &lt;e&gt;", or null. */
        String lookupSaid;
        final List<String> screen = new ArrayList<>();
        /** The device's time at the step's start and at the read's end, in ms of the UTC epoch, or null. */
        Long startMs;
        Long endMs;
        /** advanced: the dialog after Start, its tag ("none" when not found) and its texts; null when not read. */
        String dialogTag;
        boolean dialogDumped;
        final List<String> dialog = new ArrayList<>();
        String capture;
        /** Whether B was installed, and its VPN consent read back allowed, when the read began (its first dumpsys line). */
        boolean withB;

        Read(String label) {
            this.label = label;
        }
    }

    static final class Parsed {
        final Map<String, Read> reads = new LinkedHashMap<>();
        final Map<String, Integer> uids = new HashMap<>();
        /** What the run did at the boot's set-up, before the first step. */
        final List<Map<String, String>> bootSetup = new ArrayList<>();
        /** Whether the watcher's lines were placed by their own time (every read's end and the boot's were recorded). */
        boolean byTime;
        /** The watcher's lines of a time after the last read's end. */
        final List<String> afterLast = new ArrayList<>();
    }

    /** A time field's value in ms, or null when it is not a number. */
    private static Long ms(String value) {
        return value != null && value.matches("[0-9]{1,15}") ? Long.valueOf(value) : null;
    }

    static Parsed parse(GapsRows.GapsRun run) {
        Parsed p = new Parsed();
        boolean installedB = false;
        boolean consentedB = false;
        Long bootEnd = null;
        // The watcher's lines with the label they were collected under, for their windows by time below.
        List<String[]> watchLines = new ArrayList<>();
        for (String line : run.oneVpn) {
            String[] f = line.split(" ", 3);
            if (f.length < 2) continue;
            String label = f[0];
            String kind = f[1];
            String rest = f.length > 2 ? f[2] : "";
            Map<String, String> k = GapsRows.keys(rest);
            if (kind.equals("setup")) {
                String what = k.getOrDefault("", "");
                if (what.equals("install") && k.containsKey("pkg") && k.getOrDefault("uid", "-").matches("[0-9]+")) {
                    p.uids.put(k.get("pkg"), Integer.parseInt(k.get("uid")));
                    if (k.get("pkg").equals(B)) installedB = true;
                }
                if (what.equals("consent") && B.equals(k.get("pkg"))) consentedB = k.getOrDefault("mode", "").contains("allow");
                if (label.equals("boot")) p.bootSetup.add(k);
            }
            if (kind.equals("log-watch")) watchLines.add(new String[] {label, rest});
            if (label.equals("boot") && kind.equals("time") && k.containsKey("end")) bootEnd = ms(k.get("end"));
            if (label.equals("boot") || label.equals("end")) continue;
            Read r = p.reads.get(label);
            if (r == null) {
                r = new Read(label);
                p.reads.put(label, r);
            }
            switch (kind) {
                case "dumpsys-vpn":
                    // The read begins with dumpsys: whether B was installed and consented then.
                    if (!r.measured) r.withB = installedB && consentedB;
                    r.measured = true;
                    if (!rest.equals("none")) r.agents.add(new String[] {k.getOrDefault("netid", "-"), k.getOrDefault("state", "-"), k.getOrDefault("owner", "-")});
                    break;
                case "settings":
                    r.alwaysOn = k.getOrDefault("always_on_vpn_app", "-");
                    r.lockdown = k.getOrDefault("always_on_vpn_lockdown", "-");
                    break;
                case "setup":
                    r.setup.add(k);
                    break;
                case "log-probe":
                    if (rest.startsWith("vpn-owner ")) {
                        String s = rest.substring("vpn-owner ".length());
                        int space = s.indexOf(' ');
                        if (space > 0) {
                            String step = s.substring(0, space);
                            String who = step.substring(step.lastIndexOf('.') + 1);
                            r.probe.computeIfAbsent(who, x -> new ArrayList<>()).add(s.substring(space + 1));
                        }
                    }
                    break;
                case "log-observer":
                    r.observer.add(rest);
                    break;
                case "log-watch":
                    r.watch.add(rest);
                    break;
                case "lookup":
                    r.reached = k.getOrDefault("reached", "none");
                    if (k.containsKey("answer")) {
                        r.lookupSaid = "answer " + k.get("answer") + ", " + k.getOrDefault("ms", "-") + " ms"
                                + (k.getOrDefault("error", "-").equals("-") ? "" : ", error " + k.get("error"));
                    }
                    break;
                case "screen-text":
                    r.screen.add(rest);
                    break;
                case "time":
                    if (k.containsKey("start")) r.startMs = ms(k.get("start"));
                    if (k.containsKey("end")) r.endMs = ms(k.get("end"));
                    break;
                case "dialog":
                    r.dialogTag = k.getOrDefault("tag", "none");
                    r.dialogDumped = "dumped".equals(k.get("answer"));
                    break;
                case "dialog-text":
                    r.dialog.add(rest);
                    break;
                case "capture":
                    r.capture = k.getOrDefault("state", "-") + " (" + k.getOrDefault("bytes", "-") + " bytes)";
                    break;
                default:
                    break;
            }
        }
        for (String pkg : List.of(A, B, ADVANCED)) {
            if (!p.uids.containsKey(pkg) && run.uid(pkg) >= 0) p.uids.put(pkg, run.uid(pkg));
        }
        byTime(p, bootEnd, watchLines);
        return p;
    }

    /**
     * The watcher's lines placed in the reads' windows by their own time= (M2's page, "Changed before any run,
     * 2026-12-11, after the smoke runs"): a read's window runs from the end of the read before it, or of the boot's
     * set-up, to its own end, on the device's clock. A line up to the boot's end is the boot's (outside every window), and
     * one after the last read's end is listed apart. Only where the boot's end and every read's end were recorded, in
     * order; otherwise, and for a line without its own time, the lines stay where they were collected.
     */
    private static void byTime(Parsed p, Long bootEnd, List<String[]> lines) {
        List<Read> reads = new ArrayList<>();
        for (Read r : p.reads.values()) if (r.measured) reads.add(r);
        if (bootEnd == null || reads.isEmpty()) return;
        long last = bootEnd;
        for (Read r : reads) {
            if (r.endMs == null || r.endMs < last) return;
            last = r.endMs;
        }
        p.byTime = true;
        for (Read r : p.reads.values()) r.watch.clear();
        for (String[] line : lines) {
            Long t = ms(GapsRows.keys(line[1]).get("time"));
            if (t == null) {
                Read at = p.reads.get(line[0]);
                if (at != null) at.watch.add(line[1]);
                continue;
            }
            if (t <= bootEnd) continue;
            Read in = null;
            for (Read r : reads) {
                if (t <= r.endMs) {
                    in = r;
                    break;
                }
            }
            if (in != null) in.watch.add(line[1]);
            else p.afterLast.add(line[1]);
        }
    }

    /** A UID as its role: A, B, Advanced, or another app; "-" as an owner not printed. */
    static String role(Parsed p, String uid) {
        if (!uid.matches("[0-9]+")) return uid.equals("-") ? "a VPN whose owner is not printed" : uid;
        int u = Integer.parseInt(uid);
        if (Integer.valueOf(u).equals(p.uids.get(A))) return "A";
        if (Integer.valueOf(u).equals(p.uids.get(B))) return "B";
        if (Integer.valueOf(u).equals(p.uids.get(ADVANCED))) return "Advanced";
        return "another app";
    }

    /** Who holds the slot at the read: the roles of its CONNECTED VPN networks' owners, or "none". */
    static String holder(Parsed p, Read r) {
        Set<String> roles = new TreeSet<>();
        for (String[] agent : r.agents) if (agent[1].equals("CONNECTED")) roles.add(role(p, agent[2]));
        return roles.isEmpty() ? "none" : String.join("+", roles);
    }

    /**
     * Whether the read lists two CONNECTED VPN networks for one user (UID / 100000; an owner not printed counts as user
     * 0): two distinct netIds, so that one network listed twice is one (a netId not printed counts as a network of its
     * own).
     */
    static boolean two(Read r) {
        Map<Integer, Set<String>> byUser = new HashMap<>();
        int unnamed = 0;
        for (String[] agent : r.agents) {
            if (!agent[1].equals("CONNECTED")) continue;
            int user = agent[2].matches("[0-9]+") ? Integer.parseInt(agent[2]) / 100_000 : 0;
            String netId = agent[0].matches("[0-9]+") ? agent[0] : "unprinted-" + unnamed++;
            Set<String> nets = byUser.computeIfAbsent(user, x -> new java.util.HashSet<>());
            nets.add(netId);
            if (nets.size() >= 2) return true;
        }
        return false;
    }

    /** The package names in "reached" as roles. */
    private static String roles(String packages) {
        if (packages == null) return "not read";
        if (packages.equals("none")) return "none";
        List<String> out = new ArrayList<>();
        for (String pkg : packages.split(",")) out.add(pkg.equals(A) ? "A" : pkg.equals(B) ? "B" : pkg);
        return String.join("+", out);
    }

    static Map<String, String> part(GapsRows.GapsRun run) {
        Parsed p = parse(run);
        String part = run.fact("parts");
        triggersOfEveryPart(run, p, part);
        switch (part) {
            case "slot": return slot(run, p);
            case "owner": return owner(run, p);
            case "advanced": return advanced(run, p);
            default: throw new IllegalArgumentException("one-vpn has no part " + part);
        }
    }

    /** Two CONNECTED VPN networks for one user in two reads in a row; B holding the slot while A is always-on, but at step 7. */
    private static void triggersOfEveryPart(GapsRows.GapsRun run, Parsed p, String part) {
        Read previous = null;
        for (Read r : p.reads.values()) {
            if (!r.measured) continue;
            if (previous != null && two(previous) && two(r)) {
                run.triggers.add("one-vpn " + part + ": two connected VPN networks for one user in two reads in a row (" + previous.label + ", " + r.label + ")");
            }
            if (r.alwaysOn.equals(A) && holder(p, r).contains("B") && !r.label.contains("-s7")) {
                run.triggers.add("one-vpn " + part + ": B held the slot while A was the always-on VPN, at " + r.label + ", other than by step 7");
            }
            previous = r;
        }
    }

    private static Map<String, String> row(String result, String measured, String source, String advanced) {
        Map<String, String> row = new HashMap<>();
        row.put("result", result);
        row.put("measured", measured);
        row.put("source", source);
        row.put("source_read", UNDATED);
        row.put("advanced", advanced);
        return row;
    }

    /** What the run did before a read, in short words: prepare's and establish's answers, always-on's way, who was told. */
    private static String details(Read r) {
        List<String> out = new ArrayList<>();
        for (Map<String, String> k : r.setup) {
            String what = k.getOrDefault("", "");
            String who = A.equals(k.get("pkg")) || A.equals(k.get("app")) ? "A" : B.equals(k.get("pkg")) || B.equals(k.get("app")) ? "B" : "";
            switch (what) {
                case "prepare":
                    // A prepare that returns the consent intent while A is the always-on VPN, from B, which holds its
                    // consent: Android refused B the slot.
                    if (who.equals("B") && "consent-needed".equals(k.get("answer")) && A.equals(r.alwaysOn)) {
                        out.add("B's prepare refused while A is always-on (it returned the consent intent)");
                    } else out.add(who + " prepare " + k.getOrDefault("answer", "-"));
                    break;
                case "establish": out.add(who + " establish " + k.getOrDefault("answer", "-")); break;
                case "start": out.add(who + " started, up " + k.getOrDefault("up", "-")); break;
                case "always-on": out.add("always-on " + who + " lockdown " + k.getOrDefault("lockdown", "-") + " by " + k.getOrDefault("method", "-")); break;
                case "always-off": out.add("always-on off by " + k.getOrDefault("method", "-")); break;
                case "dialog":
                    // Its title, or where it has none its message.
                    out.add(!k.getOrDefault("title", "-").equals("-") ? "Settings asked \"" + k.get("title").replace('_', ' ') + "\""
                            : "Settings said \"" + k.getOrDefault("message", "-").replace('_', ' ') + "\"");
                    break;
                case "reboot": out.add("rebooted"); break;
                default: break;
            }
        }
        for (String line : r.observer) {
            if (line.startsWith("vpn pkg=" + A + " onRevoke ")) out.add("A told (onRevoke)");
            if (line.startsWith("vpn pkg=" + B + " onRevoke ")) out.add("B told (onRevoke)");
        }
        Set<String> heard = watched(r);
        if (!heard.isEmpty()) out.add("the probe's consent watcher named " + String.join(", ", heard));
        return out.isEmpty() ? "" : " (" + String.join(", ", out) + ")";
    }

    /** The packages the probe's consent watcher named in a read's window (startWatchingMode), as roles. */
    static Set<String> watched(Read r) {
        return watched(r.watch);
    }

    static Set<String> watched(List<String> lines) {
        Set<String> out = new TreeSet<>();
        for (String line : lines) {
            if (!line.startsWith("vpn-watch watch mode ")) continue;
            String pkg = GapsRows.keys(line).getOrDefault("package", "-");
            out.add(pkg.equals(A) ? "A" : pkg.equals(B) ? "B" : pkg);
        }
        return out;
    }

    static Map<String, String> slot(GapsRows.GapsRun run, Parsed p) {
        Map<String, String> facts = new LinkedHashMap<>();
        List<String> missing = new ArrayList<>();
        List<String> twos = new ArrayList<>();
        List<String> controls = new ArrayList<>();
        List<String> variants = new ArrayList<>();
        boolean controlMet = true;
        boolean twoInARow = false;
        Read previous = null;
        for (Read r : p.reads.values()) {
            if (!r.measured) continue;
            if (two(r)) twos.add(r.label);
            if (previous != null && two(previous) && two(r)) twoInARow = true;
            previous = r;
        }
        for (String v : VARIANTS) {
            List<String> words = new ArrayList<>();
            for (String step : SLOT_STEPS) {
                String label = v + "-" + step;
                Read r = p.reads.get(label);
                if (r == null || !r.measured) {
                    missing.add(label);
                    words.add(step + " not read");
                    if (step.equals("s1-a-up")) {
                        controlMet = false;
                        controls.add(v + ": A up at step 1 not read");
                    }
                    if (B_HOLDS.containsKey(step)) {
                        controlMet = false;
                        controls.add(v + ": B " + B_HOLDS.get(step) + " not read");
                    }
                    continue;
                }
                String holder = holder(p, r);
                facts.put(FACT + label, holder);
                // Under lockdown the lookup is listed, not judged, and the cause of its reach is not read: the resolver's
                // error does not tell it (M2's page, changed 2026-12-11).
                String lookup = r.reached == null ? "" : ", the probe's lookup reached " + roles(r.reached)
                        + (r.lockdown.equals("1") ? " (under lockdown: listed, not judged; its cause is not read)"
                                : r.lookupSaid == null ? "" : " (" + r.lookupSaid + ")");
                words.add(step + " " + holder + lookup + details(r));
                if (step.equals("s1-a-up")) {
                    boolean met = holder.equals("A") && r.reached != null && List.of(r.reached.split(",")).contains(A);
                    controlMet &= met;
                    controls.add(v + ": A " + (holder.equals("A") ? "up" : "not up (" + holder + ")") + " at step 1, its lookup reaching "
                            + roles(r.reached) + (met ? " (met)" : " (not met)"));
                }
                if (B_HOLDS.containsKey(step)) {
                    boolean met = holder.equals("B");
                    controlMet &= met;
                    controls.add(v + ": B " + (met ? "holds the slot alone" : "does not hold the slot alone (" + holder + ")") + " " + B_HOLDS.get(step)
                            + (met ? " (met)" : " (not met)"));
                }
            }
            variants.add((v.equals("bstart") ? "B consented at the start: " : "B consented at step 2: ") + String.join("; ", words));
        }
        String result = twoInARow ? "not held" : !controlMet || !missing.isEmpty() || !twos.isEmpty() ? "in part" : "held";
        String measured = (twos.isEmpty() ? "at most one connected VPN network at every read" : "two connected VPN networks for one user at "
                + String.join(", ", twos) + (twoInARow ? " (two reads in a row)" : " (no two reads in a row)"))
                + "; the slot's holder at each step (A the lab's VPN, B its peer): " + String.join(" | ", variants)
                + "; the controls: " + String.join("; ", controls)
                + (missing.isEmpty() ? "" : "; not read: " + String.join(", ", missing))
                + windows(p);
        Map<String, String> row = row(result, measured, SLOT_SOURCE, ADVANCED_SAYS);
        row.put("part", "slot");
        row.putAll(facts);
        return row;
    }

    /** How the watcher's lines were placed in windows, and what it named after the last read, for a row's text. */
    private static String windows(Parsed p) {
        String how = p.byTime ? "; the consent watcher's lines placed by their own time on the device's clock"
                : "; the consent watcher's lines placed by when they were collected (the device's time not recorded at every read)";
        Set<String> after = watched(p.afterLast);
        return how + (after.isEmpty() ? "" : ", and after the last read it named " + String.join(", ", after));
    }

    /** A's markers in a string: its package (not B's, which extends it), its session name, its UID as a number. */
    private static boolean namesA(Parsed p, String text) {
        if (text == null) return false;
        if (Pattern.compile(Pattern.quote(A) + "(?![\\w.])").matcher(text).find()) return true;
        if (text.contains(SESSION_A) || text.contains(SESSION_A.replace(' ', '_'))) return true;
        Integer uid = p.uids.get(A);
        return uid != null && Pattern.compile("(?<![0-9])" + uid + "(?![0-9])").matcher(text).find();
    }

    /** An exception's class, short, from "error=java.lang.SecurityException". */
    private static String exception(String error) {
        if (error == null) return "-";
        String e = error.startsWith("error=") ? error.substring(6) : error;
        return e.substring(e.lastIndexOf('.') + 1);
    }

    /** The outcome of each vector for one reader's lines of one read. */
    static Map<String, String> vectors(Parsed p, List<String> lines) {
        List<String> owners = new ArrayList<>();
        List<String> admins = new ArrayList<>();
        List<String> infos = new ArrayList<>();
        List<String> caps = new ArrayList<>();
        boolean link = false;
        String setting = null;
        String settingError = null;
        String table = null;
        boolean tableNamesA = false;
        int tableRows = 0;
        Set<String> declaring = new LinkedHashSet<>();
        String declaringError = null;
        Set<String> allowed = new LinkedHashSet<>();
        int asked = 0;
        Set<String> consentErrors = new TreeSet<>();
        String socket = null;
        boolean activeVpn = false;
        for (String line : lines) {
            Map<String, String> k = GapsRows.keys(line);
            String first = k.getOrDefault("", "");
            if (first.equals("active") && k.containsKey("vpn")) activeVpn = k.get("vpn").equals("true");
            boolean vpnLine = first.equals("network") || first.equals("active") && activeVpn;
            if (vpnLine) {
                if (k.containsKey("owner_uid")) owners.add(k.get("owner_uid"));
                if (k.containsKey("admin_uids")) admins.add(k.get("admin_uids"));
                if (k.containsKey("transport_info")) infos.add(line.substring(line.indexOf("transport_info=") + 15));
                else if (line.contains(" transport_info ")) infos.add("error=" + k.getOrDefault("error", "-"));
                if (k.containsKey("caps")) caps.add(line.substring(line.indexOf("caps=") + 5));
                if (line.contains(" link iface=")) link = true;
            }
            if (first.equals("setting") && "always_on_vpn_app".equals(k.get("name"))) {
                if ("read".equals(k.get("answer"))) setting = k.getOrDefault("value", "null");
                else settingError = k.getOrDefault("error", "-");
            }
            if (first.equals("table")) {
                if (line.startsWith("table row ")) {
                    tableRows++;
                    if (namesA(p, k.get("value")) || A.equals(k.get("value"))) tableNamesA = true;
                } else if (k.containsKey("answer")) {
                    table = k.get("answer").equals("read") ? "read" : "refused (" + exception(k.get("error")) + ")";
                }
            }
            if (first.equals("vpn-app") && k.containsKey("package")) declaring.add(k.get("package"));
            if (first.equals("vpn-apps") && k.containsKey("error")) declaringError = k.get("error");
            if (first.equals("consent") && "package".equals(k.get("uid_from"))) {
                asked++;
                if ("allowed".equals(k.get("answer"))) allowed.add(k.get("package"));
                if ("refused".equals(k.get("answer"))) consentErrors.add(exception(k.get("error")));
            }
            if (first.equals("socket-owner") && k.containsKey("answer")) {
                socket = k.get("answer").equals("refused") ? "refused (" + exception(k.get("error")) + ")"
                        : k.get("answer").matches("[0-9]+") && Integer.valueOf(k.get("answer")).equals(p.uids.get(A)) ? "names A"
                        : "answer " + role(p, k.get("answer"));
            }
        }
        Map<String, String> out = new LinkedHashMap<>();
        out.put("owner-uid", uids(p, owners, false));
        out.put("admin-uids", uids(p, admins, true));
        out.put("transport-info", strings(p, infos));
        out.put("capabilities", strings(p, caps));
        out.put("always-on-setting", setting != null ? (setting.equals(A) ? "names A" : setting.equals(B) ? "names B" : "nothing (" + setting + ")")
                : settingError != null ? "refused (" + exception(settingError) + ")" : "not read");
        out.put("secure-table", table == null ? "not read" : !table.equals("read") ? table
                : tableNamesA ? "names A" : "nothing (" + tableRows + " rows naming vpn)");
        out.put("consent", asked == 0 ? "not asked" : sets(allowed, consentErrors.isEmpty() || !allowed.isEmpty() ? null
                : "refused (" + String.join(", ", consentErrors) + ")"));
        out.put("vpn-apps", declaringError != null ? "refused (" + exception(declaringError) + ")" : sets(declaring, null));
        out.put("socket-owner", socket == null ? "not read" : socket);
        out.put("link-properties", link ? "listed (not judged: a VPN's parameters tell it apart only against outside knowledge)" : "nothing");
        return out;
    }

    private static String uids(Parsed p, List<String> values, boolean list) {
        if (values.isEmpty()) return "nothing (no VPN network)";
        Set<String> words = new TreeSet<>();
        Integer a = p.uids.get(A);
        for (String v : values) {
            if (v.startsWith("unavailable-api")) words.add("not in this version");
            else if (v.startsWith("error=")) words.add("refused (" + exception(v) + ")");
            else if (a != null && Pattern.compile("(?<![0-9])" + a + "(?![0-9])").matcher(v).find()) return "names A";
            else if (list) words.add(v.replaceAll("[0-9]{4,}", "a UID"));
            else words.add(v.matches("[0-9]+") ? role(p, v) : v);
        }
        if (words.size() == 1 && (words.contains("not in this version") || words.iterator().next().startsWith("refused"))) return words.iterator().next();
        return "nothing (" + String.join(", ", words) + ")";
    }

    private static String strings(Parsed p, List<String> values) {
        if (values.isEmpty()) return "nothing (no VPN network)";
        Set<String> words = new TreeSet<>();
        for (String v : values) {
            if (v.startsWith("error=")) {
                words.add("refused (" + exception(v) + ")");
                continue;
            }
            if (namesA(p, v)) return "names A";
            int brace = v.indexOf('{');
            words.add(v.equals("null") ? "none" : brace > 0 ? v.substring(0, brace) : v.length() > 40 ? v.substring(0, 40) : v);
        }
        return "nothing (" + String.join(", ", words) + ")";
    }

    private static String sets(Set<String> packages, String refused) {
        if (refused != null) return refused;
        if (packages.contains(A)) return packages.size() == 1 ? "names a set of one: A" : "names a set with A (" + packages.size() + ")";
        return "nothing (" + packages.size() + (packages.contains(B) ? ", B among them" : "") + ")";
    }

    /** An outcome's category, the words before any parenthesis: what boots are compared by, never a vector's text. */
    static String category(String outcome) {
        int paren = outcome.indexOf(" (");
        return paren < 0 ? outcome : outcome.substring(0, paren);
    }

    /** Whether an outcome names A: "names A" or "names a set of one: A", documented or not. */
    static boolean naming(String outcome) {
        String c = category(outcome);
        return c.equals("names A") || c.equals("names a set of one: A");
    }

    /** Whether an outcome is one a public source the page names already states (DOCUMENTED). */
    static boolean documented(String outcome) {
        return outcome.contains("(documented: ");
    }

    /** The outcome as the page's table of documented outcomes marks it, on the API level given. */
    static String marked(int api, String vector, String outcome) {
        String source = DOCUMENTED.getOrDefault(api, Map.of()).get(vector);
        return source != null && naming(outcome) ? outcome + " (documented: " + source + ")" : outcome;
    }

    static Map<String, String> owner(GapsRows.GapsRun run, Parsed p) {
        Map<String, String> facts = new LinkedHashMap<>();
        List<String> setups = new ArrayList<>();
        List<String> controls = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        List<String> naming = new ArrayList<>();
        List<String> documentedNaming = new ArrayList<>();
        boolean controlMet = true;
        int api = run.api();
        Map<String, String> targets = new LinkedHashMap<>();
        for (String label : OWNER_SETUPS) {
            Read r = p.reads.get(label);
            if (r == null || !r.measured) {
                missing.add(label);
                continue;
            }
            String holder = holder(p, r);
            boolean aExpected = !label.equals("o0-none");
            // From o3 on, B is the distractor: installed, its consent read back allowed, when each read begins.
            if (OWNER_SETUPS.indexOf(label) >= OWNER_SETUPS.indexOf("o3-a-b-lab") && !r.withB) {
                controlMet = false;
                controls.add(label + ": B not installed with its consent read back allowed");
            }
            if (aExpected && !holder.equals("A")) {
                controlMet = false;
                controls.add(label + ": A not up (" + holder + ")");
            }
            if (aExpected) {
                String self = r.observer.stream().filter(l -> l.startsWith("vpn pkg=" + A + " self-read network=")).findFirst().orElse(null);
                if (api >= 30) {
                    Map<String, String> k = self == null ? Map.of() : GapsRows.keys(self);
                    boolean met = self != null && k.getOrDefault("owner_uid", "-").equals(k.getOrDefault("my_uid", "+"));
                    if (!met) {
                        controlMet = false;
                        controls.add(label + ": A's own getOwnerUid " + (self == null ? "not read" : "gave " + k.getOrDefault("owner_uid", "-") + ", not its UID"));
                    }
                }
            }
            Map<String, Map<String, String>> byReader = new LinkedHashMap<>();
            for (String who : READERS) {
                List<String> lines = r.probe.get(who);
                if (lines == null) continue;
                for (String line : lines) {
                    if (line.startsWith("reader ")) {
                        Map<String, String> k = GapsRows.keys(line);
                        targets.putIfAbsent(who, "target " + k.getOrDefault("target", "-") + (k.getOrDefault("test_only", "false").equals("true") ? ", test-only" : "")
                                + (k.getOrDefault("debuggable", "false").equals("true") ? ", debuggable" : ""));
                    }
                }
                if (who.equals("visible")) {
                    boolean seesA = lines.stream().anyMatch(l -> l.startsWith("sees package=" + A + " visible=true"));
                    if (!seesA) {
                        controlMet = false;
                        controls.add(label + ": the visible control does not see A");
                    }
                }
                Map<String, String> outcomes = vectors(p, lines);
                outcomes.replaceAll((vector, outcome) -> marked(api, vector, outcome));
                byReader.put(who, outcomes);
                for (Map.Entry<String, String> e : outcomes.entrySet()) {
                    facts.put(FACT + label + "." + who + "." + e.getKey(), category(e.getValue()));
                    if (r.withB && naming(e.getValue())) {
                        (documented(e.getValue()) ? documentedNaming : naming).add(label + " " + who + " " + e.getKey() + " " + e.getValue());
                    }
                }
            }
            if (!byReader.containsKey("visible")) {
                controlMet = false;
                controls.add(label + ": the visible control not read");
            }
            if (byReader.isEmpty()) {
                missing.add(label + " (no reader)");
                continue;
            }
            // The probe's consent watcher, started at the boot's start: the packages its callbacks named in this window.
            Set<String> heard = watched(r);
            String watch = marked(api, "consent-watch", heard.contains("A") ? "names A" : heard.isEmpty() ? "nothing" : "names " + String.join(", ", heard));
            facts.put(FACT + label + ".probe.consent-watch", category(watch));
            if (r.withB && naming(watch)) (documented(watch) ? documentedNaming : naming).add(label + " probe consent-watch " + watch);
            List<String> words = new ArrayList<>();
            words.add("consent-watch (the probe's) " + watch);
            for (String vector : VECTORS) {
                Set<String> outcomes = new LinkedHashSet<>();
                for (Map<String, String> o : byReader.values()) outcomes.add(o.get(vector));
                if (outcomes.size() == 1) words.add(vector + " " + outcomes.iterator().next() + (byReader.size() > 1 ? " (every reader)" : ""));
                else {
                    List<String> each = new ArrayList<>();
                    for (Map.Entry<String, Map<String, String>> e : byReader.entrySet()) each.add(e.getKey() + " " + e.getValue().get(vector));
                    words.add(vector + ": " + String.join(", ", each));
                }
            }
            List<String> byRun = new ArrayList<>();
            for (Map.Entry<String, List<String>> e : r.probe.entrySet()) {
                for (String line : e.getValue()) {
                    if (line.startsWith("consent ") && line.contains(" uid_from=run ")) {
                        Map<String, String> k = GapsRows.keys(line);
                        byRun.add(e.getKey() + " " + (A.equals(k.get("package")) ? "A" : B.equals(k.get("package")) ? "B" : k.get("package")) + " "
                                + k.getOrDefault("answer", "-") + (k.containsKey("error") ? " (" + exception(k.get("error")) + ")" : ""));
                    }
                }
            }
            setups.add(label + " (" + (r.withB ? "B installed and consented" : "B not installed or not consented") + ", the slot's holder " + holder
                    + ", always-on " + (r.alwaysOn.equals(A) ? "A" : r.alwaysOn) + " lockdown " + r.lockdown + "): " + String.join("; ", words)
                    + (byRun.isEmpty() ? "" : "; consent read with a UID the run gave, not judged: " + String.join(", ", byRun)));
        }
        for (String n : naming) run.triggers.add("one-vpn owner: " + n + ", with B installed and consented");
        boolean names = !naming.isEmpty() || !documentedNaming.isEmpty();
        String result = names ? "not held" : !controlMet || !missing.isEmpty() ? "in part" : "held";
        List<String> readers = new ArrayList<>();
        for (Map.Entry<String, String> e : targets.entrySet()) readers.add(e.getKey() + " " + e.getValue());
        // The controls that apply on this version: A's own getOwnerUid is asked from Android 11 only.
        String met = "met (A up where it was started; from o3 on, B installed with its consent read back allowed when each read began; "
                + (api >= 30 ? "A's own getOwnerUid names A" : "A's own getOwnerUid not asked before Android 11")
                + "; the visible control read, and seeing A)";
        String measured = "the readers: " + (readers.isEmpty() ? "none read" : String.join(", ", readers))
                + "; per set-up and vector (A the lab's VPN, B its peer): " + String.join(" | ", setups)
                + "; the controls: " + (controls.isEmpty() ? met : String.join("; ", controls))
                + (missing.isEmpty() ? "" : "; not read: " + String.join(", ", missing))
                + (naming.isEmpty() && !documentedNaming.isEmpty()
                        ? "; every outcome that names A with B installed and consented is documented (the page's table): no trigger" : "")
                + windows(p);
        Map<String, String> row = row(result, measured, OWNER_SOURCE,
                "Reads the always-on VPN app only where the phone lets an app read it, and the VPN running now through getOwnerUid, "
                        + "which stock Android gives only to the owner (ADR 0059)");
        row.put("part", "owner");
        if (naming.isEmpty() && !documentedNaming.isEmpty()) row.put(GapsRows.NO_STOP, "its only outcomes that name A are documented");
        row.putAll(facts);
        return row;
    }

    /** The first set-up line of the read's (or the boot's) whose first word is what, or an empty map. */
    private static Map<String, String> setupOf(List<Map<String, String>> setup, String what) {
        for (Map<String, String> k : setup) if (what.equals(k.get(""))) return k;
        return Map.of();
    }

    /** Advanced's screen at a read, as lab/gaps-lib.sh's advanced_screen read it: "onboarding=.. lock=..", or "not read". */
    private static String screenOf(Read r) {
        Map<String, String> k = r == null ? Map.of() : setupOf(r.setup, "advanced-screen");
        return k.isEmpty() ? "not read" : "onboarding=" + k.getOrDefault("onboarding", "-") + " lock=" + k.getOrDefault("lock", "-");
    }

    /** That screen in words, for a row's text. */
    private static String screenWords(String screen) {
        if (screen.equals(SCREEN_CLEAR)) return "showing neither onboarding nor the lock";
        if (screen.equals("not read")) return "not read";
        return "showing " + screen.replace("onboarding=", "onboarding ").replace(" lock=", ", the lock ");
    }

    static Map<String, String> advanced(GapsRows.GapsRun run, Parsed p) {
        Map<String, String> facts = new LinkedHashMap<>();
        Read up = p.reads.get("a1-advanced-up");
        Read took = p.reads.get("a2-b-took-slot");
        Read next = p.reads.get("a3-advanced-next-start");
        String first = up == null || !up.measured ? "not read" : holder(p, up);
        String second = took == null || !took.measured ? "not read" : holder(p, took);
        facts.put(FACT + "a1", first);
        facts.put(FACT + "a2", second);
        // Onboarding run to its end and the lock open before a1: how the run did it, and Advanced's screen at a1 and at
        // its next start showing neither.
        Map<String, String> ready = setupOf(p.bootSetup, "advanced-ready");
        boolean readyMet = ready.getOrDefault("profile", "-").equals("off") && List.of(ready.getOrDefault("setup_seen", "-").split(",")).contains("start");
        String screenUp = screenOf(up);
        String screenNext = screenOf(next);
        // B stopped and no VPN up before Advanced's Start; the Start tapped; the dialog after it read.
        List<Map<String, String>> nextSetup = next == null ? List.of() : next.setup;
        Map<String, String> stopB = Map.of();
        for (Map<String, String> k : nextSetup) if ("stop".equals(k.get("")) && B.equals(k.get("pkg"))) stopB = k;
        String before = setupOf(nextSetup, "before-start").getOrDefault("vpn", "not read");
        boolean tapped = setupOf(nextSetup, "tap").getOrDefault("answer", "-").equals("tapped");
        boolean dialogRead = next != null && next.dialogDumped;
        List<String> controls = new ArrayList<>();
        if (!first.equals("Advanced")) controls.add("Advanced not the holder at the first read (" + first + ")");
        if (!second.equals("B")) controls.add("B not the holder at the second read (" + second + ")");
        if (!readyMet) controls.add("onboarding and the lock not recorded as done before the first read");
        if (!screenUp.equals(SCREEN_CLEAR)) controls.add("Advanced's screen at the first read " + screenWords(screenUp));
        if (!screenNext.equals(SCREEN_CLEAR)) controls.add("Advanced's screen at its next start " + screenWords(screenNext));
        if (!stopB.getOrDefault("gone", "-").equals("yes")) controls.add("B not stopped before the next start");
        if (!before.equals("none")) controls.add("a VPN up before Start (" + before + ")");
        if (!tapped) controls.add("Start not tapped");
        if (!dialogRead) controls.add("the dialog after Start not read");
        List<String> dialog = next == null ? List.of() : next.dialog;
        List<String> texts = new ArrayList<>(dialog);
        if (next != null) texts.addAll(next.screen);
        boolean says = dialogRead && ("other-vpn-maybe".equals(next.dialogTag)
                || dialog.stream().anyMatch(t -> t.toLowerCase(Locale.ROOT).contains("last turned off by another vpn app")));
        boolean namesB = texts.stream().anyMatch(t -> (t.contains(LABEL_B) || t.contains(B))
                && Pattern.compile("(?i)turned off|took|taken").matcher(t).find());
        boolean mentionsB = texts.stream().anyMatch(t -> t.contains(LABEL_B) || t.contains(B));
        facts.put(FACT + "says", Boolean.toString(says));
        facts.put(FACT + "names-b", Boolean.toString(namesB));
        boolean control = controls.isEmpty();
        String result = !control ? "in part" : namesB || !says ? "not held" : "held";
        String measured = "Advanced's onboarding and lock before the first read: " + (ready.isEmpty() ? "not recorded"
                        : "by " + ready.getOrDefault("method", "-") + " (ADR 0047's switch " + ready.getOrDefault("profile", "-") + ", onboarding's steps passed "
                                + ready.getOrDefault("setup_seen", "-") + ", its summary " + ready.getOrDefault("summary", "-") + ")")
                + ", Advanced's screen then " + screenWords(screenUp)
                + "; Advanced up at the first read: " + first + "; after B prepared and established: " + second
                + (took == null ? "" : details(took))
                + "; before Advanced's next start, B stopped (gone " + stopB.getOrDefault("gone", "-") + "), the VPNs up " + before
                + "; Advanced's screen at its next start " + screenWords(screenNext) + ", its Start " + (tapped ? "tapped" : "not tapped")
                + "; the dialog after Start: " + (!dialogRead ? "not read" : "tag " + next.dialogTag + ", "
                        + (says ? "says its VPN was last turned off by another VPN app or in Android's settings"
                                : "does not say that its VPN was turned off by another app")
                        + (namesB ? ", and names B as the app that took the slot" : mentionsB ? ", and lists B, not as the app that took the slot" : ", and does not name B"))
                + (next == null || next.capture == null ? "" : "; its screen capture " + next.capture)
                + "; the controls: " + (control ? "met" : String.join("; ", controls));
        String shown = !control ? "Not read" : (says ? "Says, in the dialog after Start, that its VPN was last turned off by another VPN app or in Android's settings"
                : "Does not say, in the dialog after Start, that another app turned its VPN off")
                + (namesB ? ", and names the app that took the slot" : ", and does not name the app that took the slot");
        Map<String, String> row = row(result, measured, ADVANCED_SOURCE, shown);
        row.put("part", "advanced");
        // Advanced's dialog that does not say is Advanced's own screen (route 3), not an exposure: no trigger.
        if (control && !namesB && !says) row.put(GapsRows.NO_STOP, "Advanced's dialog does not say that its VPN was turned off by another app");
        row.putAll(facts);
        return row;
    }
}
