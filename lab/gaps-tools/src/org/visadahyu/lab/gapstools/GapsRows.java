package org.visadahyu.lab.gapstools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Turns the raw output of one run of lab/run.sh into rows of docs/platform-gaps/results.csv.
 *
 *   GapsRows row RUN_DIR              prints the run's rows
 *   GapsRows add RUN_DIR RESULTS      puts them into RESULTS, in place of the rows of the same behaviour, part,
 *                                     API level and image (its revision, fingerprint, Google Play system update and
 *                                     resolver module)
 *   GapsRows repeat RUN_DIR RESULTS   compares the run with the run of each of its rows in RESULTS, and fills the
 *                                     rows' "repeated" (M1's pre-registration)
 *   GapsRows migrate RESULTS          writes RESULTS again in today's columns
 *   GapsRows triggers RUN_DIR         checks a run's pre-registered triggers alone, on what it wrote, also when a boot
 *                                     ended part-way (M1's pre-registration, "The stop rule"): exits with 3 when one
 *                                     holds, 0 when none does, and 1 when its output cannot be read for them
 *
 * RUN_DIR is a run of one boot (the runs of 2026-11-14), or, since M1, a run of several boots, each in boot-<i>/, whose
 * rows GapsBoots makes from them all (the boots, the interval over boots and the two observers); or, since M6, a run of
 * lab/run-phone.sh on the lab's own phone, whose sessions are in session-<i>/ (GapsPhone says what a phone changes).
 *
 * The result of each row compares what was measured with what the behaviour's public source states
 * (ADR 0048): "held", "not held", "in part", "not run", or "measured" where no source makes a claim to hold
 * (the resolver without Private DNS: ADR 0048 measures its UIDs, not assumes them). A row whose result differs from its source,
 * or that measures what no public source states, is a possible new finding and is not added (ADR 0048,
 * decision 4): adding is a person's decision, after reading the row. The triggers that M1, M2 and M3 registered before
 * their runs (docs/platform-gaps/M1-PREREGISTRATION.md, M2-PREREGISTRATION.md for one-vpn, M3-PREREGISTRATION.md for
 * adb-trace, M4-PREREGISTRATION.md for lockdown, M6-PREREGISTRATION.md for the lab's phone) are checked here: when one
 * holds, no row is given, and the tool exits with 3, which lab/run.sh and lab/promote.sh take as the stop rule.
 */
public final class GapsRows {
    /** The behaviours in the order of ADR 0048's table. */
    static final List<String> ORDER = List.of("vpn-seen", "appops-closed", "proc-net", "loopback", "indicators",
            "carried-by-system", "short-lived", "webview", "one-vpn", "adb-trace", "lockdown");
    /** The behaviours whose runs install Datapavan Advanced, whose build a repeat must share. */
    static final Set<String> OBSERVED_BY_ADVANCED = Set.of("vpn-seen", "loopback", "carried-by-system", "short-lived", "webview");
    private static final String PROBE = "org.visadahyu.lab.gapsprobe";
    private static final String PEER = "org.visadahyu.lab.gapsprobe.peer";
    private static final String FIXTURE = "org.visadahyu.lab.gapsfixture";
    private static final String FIXTURE_LABEL = "Gaps fixture (lab)";
    /** What lab/run.sh writes for a screen it could not dump after three tries: unknown, never read as a page. */
    static final String NO_DUMP = "(no dump)";
    /**
     * A part's key, never a column, that says why its "not held" stops nothing (M2's page, "Changed before any run,
     * 2026-12-11, after the smoke runs"): one-vpn's owner whose only outcomes that name A are documented, and advanced's
     * whose dialog does not say what the amendment of ADR 0048 says it shows.
     */
    static final String NO_STOP = "no-stop";
    static final String READ = "2026-11-14";
    /** The sources read whole on that day: vpn-seen's and tab's for the first time, short-lived's again with its second one. */
    private static final String READ_AGAIN = "2026-12-22";
    private static final String TAB_SOURCE = "Custom Tabs overview (in part: the tab is the user's own browser; it says nothing of UIDs)";
    /** appops-closed's two sources, read whole on that day: AOSP's code at each version's release branch, and the AppOpsManager reference. */
    static final String APPOPS_READ = "2026-12-23";
    /** The keys of a part's map that are not columns: the facts two runs are compared by. */
    private static final String FACT = "fact:";

    private GapsRows() {}

    /** A pre-registered trigger held: the stop rule, no row (exit 3). */
    static final class TriggerException extends IllegalStateException {
        TriggerException(String message) {
            super(message);
        }
    }

    public static void main(String[] args) throws IOException {
        try {
            if (args.length == 2 && args[0].equals("row")) {
                for (List<String> row : rows(Path.of(args[1]))) System.out.println(GapsCsv.format(row));
            } else if (args.length == 3 && args[0].equals("add")) {
                add(Path.of(args[1]), Path.of(args[2]));
            } else if (args.length == 3 && args[0].equals("repeat")) {
                for (String line : repeat(Path.of(args[1]), Path.of(args[2]))) System.out.println(line);
            } else if (args.length == 2 && args[0].equals("migrate")) {
                write(read(Path.of(args[1])), Path.of(args[1]));
            } else if (args.length == 2 && args[0].equals("triggers")) {
                Checked checked = triggers(Path.of(args[1]));
                for (String unread : checked.unread) System.err.println("not read for its triggers: " + unread);
                if (!checked.held.isEmpty()) throw new TriggerException(String.join("; ", checked.held));
                if (!checked.unread.isEmpty()) System.exit(1);
                System.out.println("no pre-registered trigger in what the run wrote");
            } else {
                System.err.println("usage: GapsRows row RUN_DIR | add RUN_DIR RESULTS_CSV | repeat RUN_DIR RESULTS_CSV | migrate RESULTS_CSV | triggers RUN_DIR");
                System.exit(2);
            }
        } catch (TriggerException e) {
            System.err.println("possible new finding, a pre-registered trigger (ADR 0048, decision 4, route 2): " + e.getMessage());
            System.exit(3);
        } catch (IllegalStateException | IllegalArgumentException e) {
            System.err.println("refused: " + e.getMessage());
            System.exit(1);
        }
    }

    /** One run's raw output, as lab/run.sh writes it. */
    static final class GapsRun {
        final Path dir;
        final Map<String, String> facts = new HashMap<>();
        final List<String> probe;
        final List<String> observed;
        /** one-vpn's facts, one-vpn-&lt;part&gt;.txt (GapsOneVpn). */
        final List<String> oneVpn;
        /** adb-trace's facts, adb-trace-&lt;parts, "-" for ","&gt;.txt (GapsAdbTrace). */
        final List<String> adbTrace;
        final Map<String, Integer> capture = new HashMap<>();
        /** The names under .gaps.example that the capture's DNS packets hold. */
        final Set<String> queries = new TreeSet<>();
        final Map<Integer, List<String>> packages = new TreeMap<>();
        /** The pre-registered triggers that held, checked by each behaviour. */
        final List<String> triggers = new ArrayList<>();

        GapsRun(Path dir) throws IOException {
            this.dir = dir;
            for (String file : List.of("run.txt", "image.txt")) {
                for (String line : lines(dir.resolve(file))) {
                    int space = line.indexOf(' ');
                    if (space > 0) facts.putIfAbsent(line.substring(0, space), line.substring(space + 1).trim());
                }
            }
            probe = lines(dir.resolve("probe.log"));
            observed = lines(dir.resolve("observed.txt"));
            oneVpn = lines(dir.resolve("one-vpn-" + facts.getOrDefault("parts", "-") + ".txt"));
            adbTrace = lines(dir.resolve("adb-trace-" + facts.getOrDefault("parts", "-").replace(',', '-') + ".txt"));
            for (String line : lines(dir.resolve("capture.txt"))) {
                String[] f = line.split(" ");
                if (f[0].equals("pattern") && f.length == 3) capture.put("pattern " + f[1], Integer.parseInt(f[2]));
                if (f[0].equals("to") && f.length == 4) capture.put(f[1] + " " + f[2], Integer.parseInt(f[3]));
                if (f[0].equals("query") && f.length == 2) queries.add(f[1]);
            }
            for (String line : lines(dir.resolve("uids.txt"))) {
                String[] f = line.split(" ");
                if (f.length == 2 && f[0].startsWith("package:") && f[1].startsWith("uid:")) {
                    packages.computeIfAbsent(Integer.parseInt(f[1].substring(4)), k -> new ArrayList<>()).add(f[0].substring(8));
                }
            }
        }

        String fact(String key) {
            return facts.getOrDefault(key, "-");
        }

        /** A run on the lab's own phone (M6), or a dry run of its script, which names its device as a phone's does. */
        boolean phone() {
            return facts.containsKey("device");
        }

        /** A phone's run whose sessions a person beside it confirmed (ADR 0048's amendment of 2026-12-22). */
        boolean attended() {
            return phone() && fact("attended").equals("yes");
        }

        /** A phone's run without a capture, which says so: never read as a capture that saw nothing. */
        boolean noCapture() {
            return phone() && fact("capture").equals("none");
        }

        /** What a run of several is made of: a phone's sessions, or an emulator's boots. */
        String unit() {
            return phone() ? "session" : "boot";
        }

        /** A run of M1's tools or later ones, which name the run's purpose: the 2026-11-14 runs do not. */
        boolean m1() {
            return facts.containsKey("purpose");
        }

        boolean smoke() {
            return fact("purpose").equals("smoke");
        }

        /**
         * A run counted under a pre-registration: M1's (purpose m1, or third for a timing row's third run), M2's
         * (purpose m2, one-vpn's runs: docs/platform-gaps/M2-PREREGISTRATION.md) or M3's (purpose m3, adb-trace's runs:
         * M3-PREREGISTRATION.md). Its gates hold as M1's do; a smoke run tests the tools and is never counted.
         */
        boolean counted() {
            return m1() && !smoke();
        }

        /** The VPN that observed the run: "advanced", "reference" (the lab's reference observer), or "none". */
        String observer() {
            return facts.getOrDefault("observer", OBSERVED_BY_ADVANCED.contains(fact("behaviour")) ? "advanced" : "none");
        }

        int api() {
            return (int) Double.parseDouble(fact("api"));
        }

        int uid(String pkg) {
            for (Map.Entry<Integer, List<String>> e : packages.entrySet()) if (e.getValue().contains(pkg)) return e.getKey();
            return -1;
        }

        /** The probe's lines that start with the behaviour and step given. */
        List<Map<String, String>> probeLines(String behaviourAndStep) {
            List<Map<String, String>> out = new ArrayList<>();
            for (String line : probe) {
                if (line.startsWith(behaviourAndStep + " ")) out.add(keys(line.substring(behaviourAndStep.length() + 1)));
            }
            return out;
        }

        /** The network part's flows: protocol, app, destination, uid, outcome, ... */
        List<String[]> flows(String label) throws IOException {
            List<String[]> out = new ArrayList<>();
            for (String line : lines(dir.resolve("flows-" + label + ".txt"))) out.add(line.split(" "));
            return out;
        }

        /**
         * The flows in "after" whose identity (protocol, app address, destination) "before" did not list, each once, as
         * "after" last lists it: a flow whose outcome or count changed between the two reads is the same flow. A flow
         * that the redaction made "other:<port>" has lost its addresses, so it is compared whole.
         */
        List<String[]> newFlows(String before, String after) throws IOException {
            Set<String> old = new LinkedHashSet<>();
            for (String line : lines(dir.resolve("flows-" + before + ".txt"))) old.add(identity(line));
            Map<String, String[]> out = new LinkedHashMap<>();
            for (String line : lines(dir.resolve("flows-" + after + ".txt"))) {
                String id = identity(line);
                if (!old.contains(id)) out.put(id, line.split(" "));
            }
            return new ArrayList<>(out.values());
        }

        String who(String uid) {
            if (uid.equals("-")) return "no owner";
            if (!uid.matches("[0-9]+")) return uid.equals("app") ? "another app's UID" : uid;
            List<String> names = packages.get(Integer.parseInt(uid));
            return "UID " + uid + (names == null ? "" : " (" + String.join(", ", names) + ")");
        }

        /** A UID as its packages, for comparing two runs whose UIDs differ: "-", a system UID, or the packages. */
        String packagesOf(String uid) {
            if (!uid.matches("[0-9]+")) return uid;
            List<String> names = packages.get(Integer.parseInt(uid));
            return names == null ? (Integer.parseInt(uid) < 10_000 ? "system:" + uid : "uid") : String.join("+", names);
        }

        /** The observed lines that start with the prefix given, without it. */
        List<String> observedAfter(String prefix) {
            List<String> out = new ArrayList<>();
            for (String line : observed) if (line.startsWith(prefix)) out.add(line.substring(prefix.length()));
            return out;
        }
    }

    /** A flow's identity: its protocol, app address and destination, or the whole line for a redacted one. */
    static String identity(String flow) {
        String[] f = flow.split(" ");
        if (f.length < 3 || f[2].startsWith("other:")) return flow;
        return f[0] + " " + f[1] + " " + f[2];
    }

    static List<String> lines(Path file) throws IOException {
        if (!Files.exists(file)) return List.of();
        List<String> out = new ArrayList<>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) if (!line.isBlank()) out.add(line.strip());
        return out;
    }

    /** "a=1 b=two" as a map; the first word without "=" is kept under "". */
    static Map<String, String> keys(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String word : text.split(" ")) {
            int eq = word.indexOf('=');
            if (eq > 0) out.put(word.substring(0, eq), word.substring(eq + 1));
            else out.putIfAbsent("", word);
        }
        return out;
    }

    /** Whether a run's behaviour and parts make it a timing run (ADR 0048, decision 2). */
    static boolean timing(GapsRun run) {
        String parts = "," + run.fact("parts") + ",";
        return run.fact("behaviour").equals("short-lived")
                || run.fact("behaviour").equals("carried-by-system") && (parts.contains(",resolver,") || parts.contains(",cache,"));
    }

    /** The run's parts, each a map of its columns and of its facts ("fact:..."), after M1's checks. */
    static List<Map<String, String>> parts(GapsRun run) throws IOException {
        return parts(List.of(run));
    }

    static List<Map<String, String>> parts(List<GapsRun> boots) throws IOException {
        return parts(boots, true);
    }

    /** The triggers that held in a run's output, and the boots or groups whose output could not be read for them. */
    static final class Checked {
        final Set<String> held = new LinkedHashSet<>();
        final List<String> unread = new ArrayList<>();
    }

    /**
     * The pre-registered triggers of what a run wrote, without its gates (quiet, alone, the boots' bookkeeping): each
     * boot alone, then each observer's boots together. A boot that ended part-way is read as far as it got: a part's
     * "not held" counts only once the boot's steps all ended (its run.txt says "alone"), since a step that never ran
     * reads as not held; every other trigger counts on whatever was written.
     */
    static Checked triggers(Path dir) throws IOException {
        Checked out = new Checked();
        GapsRun top = new GapsRun(dir);
        List<Path> dirs = new ArrayList<>();
        if (top.facts.containsKey(top.unit() + "s")) {
            for (int i = 1; Files.isDirectory(dir.resolve(top.unit() + "-" + i)); i++) dirs.add(dir.resolve(top.unit() + "-" + i));
        } else dirs.add(dir);
        Map<String, List<Path>> byObserver = new LinkedHashMap<>();
        for (Path d : dirs) {
            GapsRun boot = new GapsRun(d);
            byObserver.computeIfAbsent(boot.observer(), k -> new ArrayList<>()).add(d);
            check(List.of(d), out);
        }
        for (List<Path> group : byObserver.values()) if (group.size() > 1) check(group, out);
        return out;
    }

    private static void check(List<Path> dirs, Checked out) throws IOException {
        List<GapsRun> boots = new ArrayList<>();
        for (Path d : dirs) boots.add(new GapsRun(d));
        try {
            // A part's owners are read by UID: without uids.txt, a lookup's flow cannot be told the app's.
            if (boots.stream().anyMatch(b -> b.packages.isEmpty() && b.fact("behaviour").equals("carried-by-system"))) {
                out.unread.add(dirs + ": no uids.txt");
                return;
            }
            parts(boots, false);
        } catch (TriggerException e) {
            out.held.add(e.getMessage());
        } catch (RuntimeException e) {
            out.unread.add(dirs + ": " + e);
        }
    }

    /**
     * The parts of one observer's boots taken together: a timing part pools its counts over the boots, and a
     * one-trial part is the first boot's (the boots are compared in GapsBoots). Each boot passes M1's checks.
     */
    static List<Map<String, String>> parts(List<GapsRun> boots, boolean gates) throws IOException {
        GapsRun run = boots.get(0);
        for (GapsRun boot : boots) {
            // The purpose names the pre-registration a run is counted under: one-vpn's runs are M2's (m2), the other
            // behaviours' M1's (m1, or third); smoke tests the tools of either.
            if (gates && boot.m1()) purpose(boot);
            if (gates && boot.phone()) GapsPhone.gate(boot);
            // The quiet gate (M1's pre-registration): a timing run of M1 counts only alone and quiet; indicators only
            // alone, since a toast missed under load would read as a result. A smoke run tests the tools; its rows are
            // given, and never promoted.
            // A phone's run has neither gate: its trials run on the phone, whose own load each session records (M6).
            if (gates && boot.counted() && timing(boot) && !boot.phone()) {
                if (!boot.fact("quiet").equals("yes")) throw new IllegalStateException("a timing run of M1 without \"quiet yes\" in run.txt");
                if (!boot.fact("alone").equals("yes")) throw new IllegalStateException("a timing run of M1 without \"alone yes\" in run.txt");
            }
            if (gates && boot.counted() && !boot.phone() && boot.fact("behaviour").equals("indicators") && !boot.fact("alone").equals("yes")) {
                throw new IllegalStateException("an indicators run of M1 without \"alone yes\" in run.txt");
            }
            // one-vpn drives Settings and reads the notification shade: alone, as indicators (M2's pre-registration); and
            // so does adb-trace (M3's).
            if (gates && boot.counted() && boot.fact("behaviour").equals("one-vpn") && !boot.fact("alone").equals("yes")) {
                throw new IllegalStateException("a one-vpn run without \"alone yes\" in run.txt");
            }
            if (gates && boot.counted() && boot.fact("behaviour").equals("adb-trace") && !boot.fact("alone").equals("yes")) {
                throw new IllegalStateException("an adb-trace run without \"alone yes\" in run.txt");
            }
            // lockdown drives Android's VPN screen and uses the lab's server: alone (M4's pre-registration).
            if (gates && boot.counted() && boot.fact("behaviour").equals("lockdown") && !boot.fact("alone").equals("yes")) {
                throw new IllegalStateException("a lockdown run without \"alone yes\" in run.txt");
            }
        }
        // Whether every boot's steps all ended: run.txt's "alone" line is written after the last step.
        boolean ended = boots.stream().allMatch(b -> b.facts.containsKey(b.phone() ? "ended" : "alone") || !b.m1());
        List<Map<String, String>> parts = new ArrayList<>();
        if (run.attended()) parts.add(GapsAttended.part(run));
        else switch (run.fact("behaviour")) {
            case "vpn-seen": parts.add(vpnSeen(run)); break;
            case "appops-closed": parts.add(appOpsClosed(run)); break;
            case "proc-net": parts.add(procNet(run)); break;
            case "loopback": parts.add(loopback(run)); break;
            case "indicators": parts.add(indicators(run)); break;
            case "carried-by-system": parts.addAll(carriedBySystem(boots)); break;
            case "short-lived": parts.add(shortLived(boots, "udp")); parts.add(shortLived(boots, "tcp")); break;
            case "webview": parts.add(webview(run)); break;
            case "one-vpn": parts.add(GapsOneVpn.part(run)); break;
            // The comparison of the two ways is of all the boots together (M3's pre-registration): each boot alone
            // gives its controls and triggers, and rows that compare nothing.
            case "adb-trace": parts.addAll(GapsAdbTrace.parts(boots)); break;
            // lockdown's row is of all the boots together (M4's pre-registration): a class 4 in any boot is a trigger.
            case "lockdown": parts.addAll(GapsLockdown.parts(boots)); break;
            default: throw new IllegalArgumentException("no behaviour in " + run.dir.resolve("run.txt"));
        }
        for (Map<String, String> part : parts) {
            // A result against the source towards more exposure cannot be told by the tools from one more closed:
            // every "not held" stops the row, and is read privately (M1's pre-registration).
            if ("not held".equals(part.get("result")) && (gates || ended) && !part.containsKey(NO_STOP)) {
                run.triggers.add(run.fact("behaviour") + " " + part.getOrDefault("part", "-") + ": not held");
            }
            // A phone's fact that differs from the emulator's of the same version (M6), once the session's steps all ended.
            if (run.phone() && (gates || ended)) run.triggers.addAll(GapsPhone.differences(run.fact("behaviour"), part));
        }
        Set<String> triggers = new LinkedHashSet<>();
        for (GapsRun boot : boots) triggers.addAll(boot.triggers);
        if (!triggers.isEmpty()) throw new TriggerException(String.join("; ", triggers));
        return parts;
    }

    /**
     * Refuses a run whose purpose is not one the tools know, or not its behaviour's: one-vpn's counted runs are M2's
     * ("m2", docs/platform-gaps/M2-PREREGISTRATION.md), adb-trace's M3's ("m3", M3-PREREGISTRATION.md), every other
     * behaviour's M1's ("m1", or "third" for a timing row's third run); a run on the lab's own phone is M6's ("m6",
     * M6-PREREGISTRATION.md), whatever its behaviour; "smoke" tests the tools of any and is never promoted.
     */
    static void purpose(GapsRun run) {
        String purpose = run.fact("purpose");
        boolean oneVpn = run.fact("behaviour").equals("one-vpn");
        boolean adbTrace = run.fact("behaviour").equals("adb-trace");
        boolean lockdown = run.fact("behaviour").equals("lockdown");
        if (run.phone()) {
            if (!List.of("m6", "smoke").contains(purpose)) {
                throw new IllegalStateException("a run on a phone has the purpose m6 (M6's pre-registration) or smoke, not " + purpose);
            }
            if (!GapsPhone.serves(run)) {
                throw new IllegalStateException("M6 does not run " + run.fact("behaviour") + " (parts " + run.fact("parts") + ") on a phone"
                        + (run.attended() ? " with a person beside it" : " with nobody beside it"));
            }
            return;
        }
        if (purpose.equals("m6")) throw new IllegalStateException("the purpose m6 is a phone's (M6's pre-registration), and run.txt names no device");
        if (!List.of("m1", "m2", "m3", "m4", "third", "smoke").contains(purpose)) {
            throw new IllegalStateException("run.txt names the purpose " + purpose + ", not m1, m2, m3, m4, third or smoke");
        }
        if (lockdown && !List.of("m4", "smoke").contains(purpose)) {
            throw new IllegalStateException("a lockdown run's purpose is m4 (M4's pre-registration) or smoke, not " + purpose);
        }
        if (!lockdown && purpose.equals("m4")) {
            throw new IllegalStateException("the purpose m4 is lockdown's (M4's pre-registration), not " + run.fact("behaviour") + "'s");
        }
        if (oneVpn && !List.of("m2", "smoke").contains(purpose)) {
            throw new IllegalStateException("a one-vpn run's purpose is m2 (M2's pre-registration) or smoke, not " + purpose);
        }
        if (adbTrace && !List.of("m3", "smoke").contains(purpose)) {
            throw new IllegalStateException("an adb-trace run's purpose is m3 (M3's pre-registration) or smoke, not " + purpose);
        }
        if (!oneVpn && purpose.equals("m2")) {
            throw new IllegalStateException("the purpose m2 is one-vpn's (M2's pre-registration), not " + run.fact("behaviour") + "'s");
        }
        if (!adbTrace && purpose.equals("m3")) {
            throw new IllegalStateException("the purpose m3 is adb-trace's (M3's pre-registration), not " + run.fact("behaviour") + "'s");
        }
    }

    /** A run's parts with the run whose facts its rows take: one boot (the runs before the boots), or several. */
    static final class Loaded {
        final GapsRun run;
        final List<Map<String, String>> parts;

        Loaded(GapsRun run, List<Map<String, String>> parts) {
            this.run = run;
            this.parts = parts;
        }
    }

    static Loaded load(Path dir) throws IOException {
        GapsRun run = new GapsRun(dir);
        if (run.facts.containsKey(run.unit() + "s")) return GapsBoots.combine(run);
        if (run.phone() && run.counted() && !run.facts.containsKey("session")) {
            throw new IllegalStateException("a counted run on a phone is a run of sessions, and this one names none");
        }
        // adb-trace compares boots of two ways: a counted run of it is a run of boots (M3's pre-registration). One boot of
        // such a run ("boot <i>/<n>"), read alone as lab/run.sh's child reads it, gives rows that compare nothing.
        if (run.fact("behaviour").equals("adb-trace") && run.counted() && !run.facts.containsKey("boot")) {
            throw new IllegalStateException("a counted adb-trace run is a run of boots, and this one names none");
        }
        if (run.fact("behaviour").equals("lockdown") && run.counted() && !run.facts.containsKey("boot")) {
            throw new IllegalStateException("a counted lockdown run is a run of boots, and this one names none");
        }
        return new Loaded(run, parts(run));
    }

    static List<List<String>> rows(Path dir) throws IOException {
        Loaded loaded = load(dir);
        List<List<String>> out = new ArrayList<>();
        for (Map<String, String> part : loaded.parts) out.add(row(loaded.run, part));
        if (loaded.run.smoke()) System.err.println("a smoke run: its rows test the tools, and are never promoted");
        return out;
    }

    private static List<String> row(GapsRun run, Map<String, String> part) {
        Map<String, String> row = new HashMap<>(part);
        for (String key : List.of("behaviour", "android", "api", "image", "image_revision", "archive_sha1",
                "image_files_sha256", "fingerprint", "security_patch", "play_update", "resolver", "emulator",
                "probe_commit", "run", "capture_sha256", "maker", "maker_version")) {
            row.putIfAbsent(key, run.fact(key));
        }
        row.put("device", run.phone() ? run.fact("device") : GapsCsv.EMULATOR);
        row.put("date", run.fact("date").length() >= 10 ? run.fact("date").substring(0, 10) : "-");
        row.putIfAbsent("part", "-");
        row.putIfAbsent("trials", "1");
        row.putIfAbsent("events", "-");
        row.putIfAbsent("rate", "-");
        row.putIfAbsent("ci95", "-");
        row.put("repeated", "not yet");
        row.put("replicated", "not yet");
        List<String> fields = new ArrayList<>();
        for (String column : GapsCsv.COLUMNS) fields.add(row.getOrDefault(column, "-"));
        return fields;
    }

    static Map<String, String> row(String result, String measured, String source, String read, String advanced) {
        Map<String, String> row = new HashMap<>();
        row.put("result", result);
        row.put("measured", measured);
        row.put("source", source);
        row.put("source_read", read);
        row.put("advanced", advanced);
        return row;
    }

    /**
     * Who is answered with another app's history, as AppOpsService.getHistoricalOps says at the version's release branch: on Android 10 the
     * permission alone; from 11 a gate before it, which 12 opened to the permission controller and 13 to a permission of its own.
     */
    static String appopsSource(int api) {
        String gate = api <= 29 ? "it answers any holder of GET_APP_OPS_STATS, and anyone else with a SecurityException"
                : "it answers another app's history only to " + (api == 30 ? "the system or an instrumented caller"
                        : api < 33 ? "the system, an instrumented caller or the permission controller"
                        : "the system, an instrumented caller, the permission controller or a holder of GET_HISTORICAL_APP_OPS_STATS")
                        + ", who must hold GET_APP_OPS_STATS too, and gives anyone else an empty answer";
        return "AOSP's AppOpsService.getHistoricalOps at android" + (api <= 31 ? api - 19 : api - 20) + "-release (" + gate
                + "); AppOpsManager reference (startWatchingActive)";
    }

    private static void timing(Map<String, String> row, int events, int trials) {
        row.put("trials", Integer.toString(trials));
        row.put("events", Integer.toString(events));
        if (trials > 0) {
            row.put("rate", GapsWilson.rate(events, trials));
            row.put("ci95", GapsWilson.format(events, trials));
        }
    }

    static Map<String, String> vpnSeen(GapsRun run) {
        Map<String, String> seen = new LinkedHashMap<>();
        Map<String, String> facts = new LinkedHashMap<>();
        boolean held = true;
        for (String phase : List.of("inside", "left-out", "none")) {
            List<Map<String, String>> active = new ArrayList<>();
            boolean listed = false;
            String tun = null;
            for (String line : run.probe) {
                if (!line.startsWith("vpn-seen " + phase + " ")) continue;
                String rest = line.substring(("vpn-seen " + phase + " ").length());
                Map<String, String> k = keys(rest);
                if (rest.startsWith("active ")) active.add(k);
                if (rest.startsWith("network ") && k.getOrDefault("transports", "").contains("vpn")) listed = true;
                if (rest.startsWith("interface ") && k.getOrDefault("name", "").matches("tun[0-9]+")) {
                    tun = k.get("name") + " " + k.getOrDefault("addresses", "-").replaceAll("fe80::[^,]*,?", "");
                }
            }
            boolean ownVpn = !active.isEmpty() && active.get(0).getOrDefault("transports", "").contains("vpn");
            facts.put(FACT + phase, active.isEmpty() ? "not measured" : "own-vpn=" + ownVpn + " listed=" + listed + " tun=" + (tun != null));
            if (active.isEmpty()) {
                seen.put(phase, "not measured");
                held = false;
                continue;
            }
            String own = ownVpn ? "own network a VPN" : "own network not a VPN (" + active.get(0).getOrDefault("transports", "-") + ")";
            seen.put(phase, own + ", " + (listed ? "a VPN in getAllNetworks" : "no VPN in getAllNetworks") + ", "
                    + (tun == null ? "no tun interface" : "interface " + tun.replaceAll(",$", "")));
            if (phase.equals("inside")) held &= ownVpn && listed && tun != null;
            else held &= !ownVpn;
        }
        String measured = "inside the tunnel: " + seen.get("inside") + "; left out: " + seen.get("left-out") + "; no VPN: " + seen.get("none")
                + (run.phone() ? "; the VPN: the lab's reference observer, whose tunnel takes the probe and its peer, then its peer alone (left out)" : "");
        Map<String, String> row = row(held ? "held" : "not held", measured,
                "Android's references for NetworkCapabilities, ConnectivityManager and VpnService.Builder; ADR 0041", READ_AGAIN,
                "Common tunnel addresses (ADR 0041, decision 3); says that every app can tell a VPN is on, and that an app left out may still find the VPN interface");
        row.putAll(facts);
        return row;
    }

    /** One answer of getHistoricalOps as the row words it: the answer, the error and its stage, the fixture. */
    private static String answerWords(Map<String, String> k) {
        return k.getOrDefault("answer", "-") + (k.containsKey("error") ? " (" + k.get("error") + " at " + k.get("stage") + ")" : "")
                + (k.containsKey("sought") ? ", the fixture " + k.get("sought") : "");
    }

    private static boolean opensTheFixture(Map<String, String> k) {
        return "opened".equals(k.get("answer")) && "present".equals(k.get("sought"));
    }

    static Map<String, String> appOpsClosed(GapsRun run) {
        Map<String, String> history = new LinkedHashMap<>();
        Map<String, String> facts = new LinkedHashMap<>();
        boolean ownOpened = false;
        for (String step : List.of("history-default", "history-hidden-open", "history-granted", "history-granted-hidden-open",
                "history-self-instrumented", "history-instrumented", "history-self-instrumented-granted")) {
            String answer = "not measured";
            boolean installedOnly = step.equals("history-default") || step.equals("history-hidden-open")
                    || step.equals("history-granted") || step.equals("history-granted-hidden-open");
            for (Map<String, String> k : run.probeLines("appops-closed " + step)) {
                String scope = k.getOrDefault("scope", "");
                if (scope.equals("all")) {
                    answer = answerWords(k);
                    facts.put(FACT + step, k.getOrDefault("answer", "-") + "/" + k.getOrDefault("sought", "-"));
                    // An app that asks without adb's grant must get nothing of another app's history (the source).
                    if (opensTheFixture(k) && (step.equals("history-default") || step.equals("history-hidden-open")
                            || step.equals("history-self-instrumented"))) {
                        run.triggers.add("appops-closed: " + step + " opened every app's history with the fixture present, without adb's grant");
                    }
                }
                if ((scope.equals("own") || scope.equals("own-later")) && "opened".equals(k.get("answer"))) {
                    if (installedOnly) ownOpened = true;
                    if (k.containsKey("uids") && !k.get("uids").equals("1")) {
                        run.triggers.add("appops-closed: " + step + " " + scope + " named " + k.get("uids") + " UIDs");
                    }
                }
            }
            history.put(step, answer);
        }
        facts.put(FACT + "own", Boolean.toString(ownOpened));
        Map<String, String> end = run.probeLines("appops-closed watch").stream().filter(k -> k.get("").equals("end")).findFirst().orElse(Map.of());
        int own = Integer.parseInt(end.getOrDefault("own", "0"));
        int fixture = Integer.parseInt(end.getOrDefault("fixture", "0"));
        int other = Integer.parseInt(end.getOrDefault("other", "0"));
        if (fixture > 0 || other > 0) run.triggers.add("appops-closed: startWatchingActive reported the fixture " + fixture + " and other apps " + other);
        facts.put(FACT + "watch", end.containsKey("unavailable") ? "unavailable" : "own=" + (own > 0) + " fixture=" + fixture + " other=" + other);
        boolean closed = !history.get("history-default").startsWith("opened");
        boolean unavailable = end.containsKey("unavailable");

        // G5's control (M1): the own history, or the instrumented call over adb that opens every app's history with
        // the fixture present. The instrumented call is a control, adb only, and never counts towards "closed".
        Map<String, String> instrumented = run.probeLines("appops-closed history-instrumented").stream()
                .filter(k -> "all".equals(k.get("scope"))).findFirst().orElse(null);
        boolean m1Control = run.probe.stream().anyMatch(l -> l.startsWith("appops-closed history-instrumented ")
                || l.startsWith("appops-closed self-instrument "));
        boolean instrumentedOpens = instrumented != null && opensTheFixture(instrumented);
        boolean controlMet = ownOpened || instrumentedOpens;
        String reading = "";
        if (m1Control) {
            int api = run.api();
            // dumpsys appops --history comes in Android 12; on 10 and 11 the plain dump is the reading (corrected 2026-12-12).
            String view = api >= 31 ? "appops-history fixture RECORD_AUDIO " : "appops-state fixture RECORD_AUDIO ";
            String listed = run.observed.stream().filter(l -> l.startsWith(view)).map(l -> l.substring(view.length())).findFirst().orElse("-");
            boolean dumpsysShows = listed.startsWith("yes");
            String control;
            if (ownOpened) control = "met by the own history";
            else if (instrumentedOpens) control = "met by the instrumented call: the call is right, and the own history is closed to the app on this version"
                    + (dumpsysShows ? "" : " (the run's dumpsys reading did not list the fixture's op)");
            else if (!dumpsysShows) control = "not met: the history was not recorded (dumpsys does not list the fixture's op); the run is to be fixed and run again";
            else if (instrumented == null) control = "not met: the instrumented call gave no answer";
            else if ("opened".equals(instrumented.get("answer"))) control = "not met: the instrumented call opened without the fixture (the request or the recording)";
            // The code at the tag decided Android 10 (M1's pre-registration, corrected 2026-12-12): no history is kept.
            else if ("empty".equals(instrumented.get("answer")) && api == 29) control = "not met, and it cannot be met on this version: Android 10 keeps no app-op history (HistoricalRegistry at android10-release fixes its mode at HISTORICAL_MODE_DISABLED, \"permanently disabled in Android Q\"), and getHistoricalOps refuses every caller without GET_APP_OPS_STATS, its own UID included, and answers every holder empty";
            else if ("empty".equals(instrumented.get("answer"))) control = "not met: the instrumented call was answered empty (a fault of the probe, or no instrumented route on this version: the code at the tag decides)";
            else control = "not met: the instrumented call was refused (" + instrumented.getOrDefault("error", "-") + "; the code at the tag decides)";
            String self = selfInstrumented(run, "history-self-instrumented");
            String selfGranted = selfInstrumented(run, "history-self-instrumented-granted");
            facts.put(FACT + "self-instrument", self);
            facts.put(FACT + "self-instrument-granted", selfGranted);
            String needs = "";
            Map<String, String> grantedSelf = run.probeLines("appops-closed history-self-instrumented-granted").stream()
                    .filter(k -> "all".equals(k.get("scope"))).findFirst().orElse(null);
            if (grantedSelf != null && opensTheFixture(grantedSelf)) needs = "; so what needs adb is GET_APP_OPS_STATS's grant, not the instrumentation";
            String parameters = run.observed.stream().filter(l -> l.startsWith("appops-history-parameters ")).map(l -> l.substring(26)).findFirst().orElse("-");
            reading = "; G5's control: " + control
                    + "; the instrumented call over adb (control, adb only): " + history.get("history-instrumented")
                    + "; the probe instrumenting itself without adb, as installed: " + self
                    + "; the same with GET_APP_OPS_STATS granted: " + selfGranted + needs
                    + "; dumpsys lists the fixture's RECORD_AUDIO: " + listed + (api >= 31 ? " (its history view)" : " (plain dumpsys: --history comes in Android 12)")
                    + "; the history's parameters: " + parameters;
        }
        String result = !closed || fixture > 0 || other > 0 ? "not held" : (own > 0 || unavailable) && controlMet ? "held" : "in part";
        String measured = "every app's history, as installed: " + history.get("history-default")
                + "; with hidden APIs opened on the emulator: " + history.get("history-hidden-open")
                + "; with GET_APP_OPS_STATS granted over adb: " + history.get("history-granted")
                + "; with both: " + history.get("history-granted-hidden-open")
                + "; the probe's own history (control): " + (ownOpened ? "opened" : "not opened")
                + "; startWatchingActive: " + (unavailable ? "not in this version (from Android 11)" : "the probe's own microphone " + own
                + " callbacks (control), the fixture's microphone " + fixture + ", other apps " + other)
                + reading;
        Map<String, String> row = row(result, measured, appopsSource(run.api()), APPOPS_READ,
                "Not seen. The audit app shows which apps hold each permission (ADR 0014); the words on Advanced's view: not built (ADR 0046, decision 5)");
        row.putAll(facts);
        return row;
    }

    /** What the probe instrumenting itself for the step gave: Android's refusal, or the step's answer. */
    private static String selfInstrumented(GapsRun run, String step) {
        Map<String, String> start = run.probeLines("appops-closed self-instrument").stream()
                .filter(k -> step.equals(k.get("as"))).findFirst().orElse(null);
        Map<String, String> all = run.probeLines("appops-closed " + step).stream().filter(k -> "all".equals(k.get("scope"))).findFirst().orElse(null);
        if (all != null) return "started; " + answerWords(all);
        if (start == null) return "not measured";
        return start.getOrDefault("answer", "-") + (start.containsKey("error") ? " (" + start.get("error") + ")" : "");
    }

    static Map<String, String> procNet(GapsRun run) {
        Map<String, List<String>> byAnswer = new LinkedHashMap<>();
        Map<String, String> facts = new LinkedHashMap<>();
        boolean held = true;
        int files = 0;
        Set<String> seen = new LinkedHashSet<>();
        for (Map<String, String> k : run.probeLines("proc-net once")) {
            // A step that ran twice (an activity created again) gives the same files twice: each counts once.
            if (!k.containsKey("file") || !seen.add(k.get("file"))) continue;
            files++;
            String answer = k.get("answer");
            String error = k.getOrDefault("error", "");
            Matcher code = Pattern.compile("E[A-Z]{3,}").matcher(error);
            String errno = code.find() ? code.group() : error;
            String key = answer.equals("read") ? "read (" + k.get("lines") + " lines)" : "refused" + (errno.isEmpty() ? "" : " (" + errno + ")");
            byAnswer.computeIfAbsent(key, x -> new ArrayList<>()).add(k.get("file"));
            facts.put(FACT + k.get("file"), answer.equals("read") ? "read" : "refused " + errno);
            held &= !answer.equals("read");
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : byAnswer.entrySet()) parts.add(String.join(", ", e.getValue()) + ": " + e.getKey());
        Map<String, String> row = row(held && files == 6 ? "held" : files == 6 ? "not held" : "in part",
                "/proc/net/ " + (parts.isEmpty() ? "not measured" : String.join("; ", parts)),
                "Android 10 privacy changes", READ, "Not a route Datapavan Advanced labels: it names each flow's app with getConnectionOwnerUid, as the active VPN");
        row.putAll(facts);
        return row;
    }

    static Map<String, String> loopback(GapsRun run) throws IOException {
        Map<String, Boolean> exchanged = new TreeMap<>();
        for (String family : List.of("v4", "v6")) {
            boolean listened = run.probeLines("loopback listen").stream().anyMatch(k -> family.equals(k.get("")) && "match".equals(k.get("ask")));
            boolean answered = run.probeLines("loopback connect").stream().anyMatch(k -> family.equals(k.get("")) && "match".equals(k.get("answer")));
            exchanged.put(family, listened && answered);
        }
        int toLoopback = 0;
        for (String[] f : run.newFlows("before", "after")) {
            if (f.length > 2 && (f[2].startsWith("127.") || f[2].startsWith("[::1]"))) toLoopback++;
        }
        int inCapture = run.capture.getOrDefault("pattern gaps-loopback", -1);
        String fixture = run.probe.stream().filter(l -> l.startsWith("fixture socket ")).map(l -> keys(l.substring(15)))
                .map(k -> k.getOrDefault("answer", "-") + (k.containsKey("error") ? " (" + k.get("error").replace('_', ' ') + ")" : ""))
                .findFirst().orElse("not measured");
        boolean held = exchanged.get("v4") && exchanged.get("v6") && toLoopback == 0 && (inCapture == 0 || run.noCapture());
        // Whether the probe and its peer held Android 17's local-network permission (M1).
        Map<String, String> grants = new LinkedHashMap<>();
        for (String line : run.observedAfter("local-network ")) {
            int space = line.indexOf(' ');
            if (space > 0) grants.put(line.substring(0, space), line.substring(space + 1).replaceFirst("^granted=", ""));
        }
        String measured = "two apps exchanged the payload over 127.0.0.1: " + yes(exchanged.get("v4")) + ", over ::1: " + yes(exchanged.get("v6"))
                + (run.phone() ? "; the reference observer's flows to loopback: " : "; the network part's flows to loopback: ") + toLoopback
                + (run.noCapture() ? "; no capture: the phone gives none" : "; packets with the payload in the capture: " + inCapture)
                + (run.phone() ? "; an app without INTERNET: not run on the phone" : "; a socket of an app without INTERNET: " + fixture)
                + (grants.isEmpty() ? "" : "; ACCESS_LOCAL_NETWORK granted to the probe: " + grants.getOrDefault(PROBE, "-")
                        + ", to its peer: " + grants.getOrDefault(PEER, "-"));
        Map<String, String> row = row(held ? "held" : "not held", measured, "Local Mess disclosure, June 2025 (localmess.github.io); ADR 0034", READ,
                "Not seen; the words on Advanced's view: not built (ADR 0046, decision 5)");
        row.put(FACT + "exchanged", exchanged.toString());
        row.put(FACT + "tunnel", Boolean.toString(toLoopback > 0));
        row.put(FACT + "capture", run.noCapture() ? "none" : Boolean.toString(inCapture != 0));
        row.put(FACT + "fixture", run.phone() ? "not run" : fixture);
        return row;
    }

    /** A time as Android's screens list it ("10:41 AM", "22:41"), in minutes of the day; -1 if it is none. */
    static int minutes(String text) {
        Matcher m = Pattern.compile("^(\\d{1,2}):(\\d{2})(?:\\s*([AaPp])\\.?\\s*[Mm]\\.?)?$").matcher(text.trim().replace(' ', ' '));
        if (!m.matches()) return -1;
        int hour = Integer.parseInt(m.group(1)) % (m.group(3) == null ? 24 : 12);
        if (m.group(3) != null && m.group(3).equalsIgnoreCase("p")) hour += 12;
        return hour * 60 + Integer.parseInt(m.group(2));
    }

    /**
     * Whether a time of day, in minutes, is at or after another, to the minute, across midnight UTC: within the twelve
     * hours that follow it. A run lasts minutes, so a time listed at 00:01 for a read at 23:59 is after it.
     */
    static boolean atOrAfter(int listed, int read) {
        return listed >= 0 && read >= 0 && Math.floorMod(listed - read, 24 * 60) < 12 * 60;
    }

    /** The dashboard's count for each group of the pairs: "Contacts: Used by 3 apps" is 3, "Not used ..." 0. */
    static Map<String, Integer> counts(List<String> pairs) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (String pair : pairs) {
            Matcher used = Pattern.compile("^([^:]+): Used by (\\d+) apps?$").matcher(pair);
            if (used.matches()) out.put(used.group(1), Integer.parseInt(used.group(2)));
            else if (pair.matches("^[^:]+: Not used.*")) out.put(pair.substring(0, pair.indexOf(':')), 0);
        }
        return out;
    }

    /** Each group's page, as the run read it: the group and its texts in order. */
    static Map<String, List<String>> groupPages(GapsRun run, String label) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (String line : run.observedAfter("group-" + label + " ")) {
            int bar = line.indexOf(" | ");
            if (bar > 0) out.computeIfAbsent(line.substring(0, bar), k -> new ArrayList<>()).add(line.substring(bar + 3));
        }
        return out;
    }

    /** The time listed beside the fixture's label on a group's page (the next time, else the one before), or -1. */
    static int fixtureTime(List<String> texts) {
        int at = texts.indexOf(FIXTURE_LABEL);
        if (at < 0) return -1;
        for (int i = at + 1; i < Math.min(texts.size(), at + 4); i++) if (minutes(texts.get(i)) >= 0) return minutes(texts.get(i));
        for (int i = at - 1; i >= Math.max(0, at - 3); i--) if (minutes(texts.get(i)) >= 0) return minutes(texts.get(i));
        return -1;
    }

    /** The read kind of the fixture that a dashboard group stands for, or null. */
    static String kindOf(String group, int api) {
        if (group.startsWith("Contacts")) return "contacts";
        if (group.startsWith("Call logs")) return "calllog";
        if (group.equals("SMS")) return "sms";
        if (group.equals("Microphone")) return "mic";
        if (api >= 33 ? group.startsWith("Photos") : group.startsWith("Files")) return "media";
        return null;
    }

    static Map<String, String> indicators(GapsRun run) {
        int api = run.api();
        Map<String, String> reads = new LinkedHashMap<>();
        Map<String, Integer> readAt = new LinkedHashMap<>();
        for (String line : run.probe) {
            if (!line.startsWith("fixture read ")) continue;
            Map<String, String> k = keys(line.substring(13));
            reads.put(k.get("kind"), "read".equals(k.get("answer")) ? k.get("count") : k.getOrDefault("answer", "-"));
            Matcher t = Pattern.compile("T(\\d{2}):(\\d{2}):\\d{2}Z$").matcher(k.getOrDefault("at", ""));
            if (t.find()) readAt.put(k.get("kind"), Integer.parseInt(t.group(1)) * 60 + Integer.parseInt(t.group(2)));
        }
        boolean chip = false;
        boolean toast = false;
        List<String> toasts = new ArrayList<>();
        List<String> notifications = new ArrayList<>();
        List<String> dashboard = new ArrayList<>();
        for (String line : run.observed) {
            if (line.startsWith("chip ") && line.contains("icrophone")) chip = true;
            if (line.startsWith("privacy-item TYPE_MICROPHONE " + FIXTURE)) chip = true;
            if (line.startsWith("toast ")) {
                toasts.add(line.substring(6));
                if (line.contains(FIXTURE_LABEL) && line.contains("clipboard")) toast = true;
            }
            if (line.startsWith("notification ")) notifications.add(line.substring(13));
            if (line.startsWith("dashboard ")) dashboard.add(line.substring(10));
        }
        boolean allRead = reads.size() == 6 && reads.values().stream().allMatch(v -> v.matches("[1-9][0-9]*"));
        boolean fixtureNotified = notifications.stream().anyMatch(n -> n.startsWith(FIXTURE));
        boolean held = allRead && !fixtureNotified && (api >= 31 ? chip && toast : !chip && !toast);
        Map<String, String> facts = new LinkedHashMap<>();
        facts.put(FACT + "reads", Boolean.toString(allRead));
        facts.put(FACT + "chip", Boolean.toString(chip));
        facts.put(FACT + "toast", Boolean.toString(toast));
        facts.put(FACT + "notified", Boolean.toString(fixtureNotified));

        // G4 (M1): the fixture's operations as Android recorded them; each read must be among them.
        Map<String, String> ops = new LinkedHashMap<>();
        for (String line : run.observedAfter("appops-fixture ")) {
            int colon = line.indexOf(':');
            if (colon > 0) ops.put(line.substring(0, colon), line.substring(colon + 1).trim());
        }
        if (!ops.isEmpty()) {
            // The registered trigger is a read that cmd appops does not record at all: a read counts as recorded when
            // any op it may be noted under has a time. The media read is noted by MediaProvider: READ_MEDIA_IMAGES from
            // Android 13; before it READ_EXTERNAL_STORAGE and READ_MEDIA_IMAGES on Android 10, and READ_MEDIA_IMAGES alone
            // on Android 11 and 12, where PermissionUtils.checkPermissionReadImages only preflights READ_EXTERNAL_STORAGE
            // and notes OPSTR_READ_MEDIA_IMAGES (MediaProvider, android11-release and android12-release).
            Map<String, List<String>> opOf = new LinkedHashMap<>();
            opOf.put("contacts", List.of("READ_CONTACTS"));
            opOf.put("calllog", List.of("READ_CALL_LOG"));
            opOf.put("sms", List.of("READ_SMS"));
            opOf.put("media", api >= 33 ? List.of("READ_MEDIA_IMAGES") : List.of("READ_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES"));
            opOf.put("clipboard", List.of("READ_CLIPBOARD"));
            opOf.put("mic", List.of("RECORD_AUDIO"));
            for (Map.Entry<String, List<String>> e : opOf.entrySet()) {
                String count = reads.get(e.getKey());
                if (count == null || !count.matches("[1-9][0-9]*")) continue;
                if (e.getValue().stream().noneMatch(op -> ops.getOrDefault(op, "").contains("time="))) {
                    run.triggers.add("indicators: the fixture's read of " + e.getKey() + " is not among the times cmd appops recorded ("
                            + String.join(" or ", e.getValue()) + ")");
                }
            }
        }
        // G4 (M1): each group's count before and after the reads, and whether its page names the fixture, when.
        String groups = "";
        List<String> before = run.observedAfter("dashboard-before ");
        if (!before.isEmpty()) {
            Map<String, Integer> countsBefore = counts(before);
            Map<String, Integer> countsAfter = counts(dashboard);
            Map<String, List<String>> pagesBefore = groupPages(run, "before");
            Map<String, List<String>> pagesAfter = groupPages(run, "after");
            List<String> described = new ArrayList<>();
            Set<String> names = new LinkedHashSet<>(countsAfter.keySet());
            names.addAll(pagesAfter.keySet());
            for (String group : names) {
                if (group.equals("Location") || group.equals("Camera") || group.equals(NO_DUMP)) continue;
                List<String> page = pagesAfter.getOrDefault(group, List.of());
                int listed = fixtureTime(page);
                boolean named = page.contains(FIXTURE_LABEL);
                String kind = kindOf(group, api);
                Integer read = kind == null ? null : readAt.get(kind);
                String when = !named ? "not named" : listed < 0 ? "named, no time" : "named at " + hhmm(listed)
                        + (read == null ? "" : atOrAfter(listed, read) ? ", at or after the read (" + hhmm(read) + ")" : ", before the read (" + hhmm(read) + ")");
                if (page.size() == 1 && page.get(0).startsWith("(no page")) when = page.get(0).substring(1, page.get(0).length() - 1);
                // A page whose screen dump failed, after or before, is unknown: neither attributed nor read for a trigger.
                List<String> old = pagesBefore.getOrDefault(group, List.of());
                boolean unknown = page.contains(NO_DUMP) || old.contains(NO_DUMP);
                if (unknown) when = "unknown: a screen dump of its page failed" + (page.contains(NO_DUMP) ? "" : " before the reads");
                described.add(group + " " + countsBefore.getOrDefault(group, -1) + " → " + countsAfter.getOrDefault(group, -1) + " (" + when + ")");
                facts.put(FACT + "group " + group, unknown ? "unknown" : Boolean.toString(named));
                // The read credited to another app: the page does not name the fixture, but names, at or after the
                // read, a text it did not name before beside a time.
                if (read != null && !named && !unknown && !page.isEmpty()) {
                    for (int i = 0; i < page.size(); i++) {
                        String text = page.get(i);
                        if (old.contains(text) || minutes(text) >= 0 || text.matches("(?i)today|yesterday|.*\\d.*") || text.equals(group)) continue;
                        boolean besideNewTime = false;
                        for (int j = Math.max(0, i - 1); j <= Math.min(page.size() - 1, i + 1); j++) {
                            if (atOrAfter(minutes(page.get(j)), read)) besideNewTime = true;
                        }
                        if (besideNewTime) run.triggers.add("indicators: " + group + "'s page names, at or after the fixture's read, an app it did not name before, and not the fixture");
                    }
                }
            }
            String showSystem = run.observedAfter("show-system ").stream().findFirst().orElse("-");
            boolean listUnknown = before.contains(NO_DUMP) || dashboard.contains(NO_DUMP);
            groups = "; the dashboard's groups, before → after the reads (each group's page: does it name the fixture, and when, against the read): "
                    + String.join("; ", described)
                    + (listUnknown ? "; a screen dump of the dashboard's lists failed, so a count of -1 is unknown" : "")
                    + "; show system: " + showSystem.replaceFirst(" .*", "");
        }
        String measured = "the fixture's reads (items, or bytes of the microphone): " + reads
                + "; microphone indicator: " + (chip ? "shown" : "none")
                + "; toasts: " + (toasts.isEmpty() ? "none" : String.join(" / ", new TreeSet<>(toasts)))
                + "; notifications of the fixture: " + (fixtureNotified ? "yes" : "none")
                + "; the dashboard: " + (dashboard.isEmpty() ? "none" : String.join(" / ", dashboard))
                + groups;
        Map<String, String> row = row(allRead ? held ? "held" : "not held" : "in part", measured,
                "Android 12 behaviour changes for all apps; Google's Help, Manage permissions from the privacy dashboard (in part: it names "
                        + "camera, microphone, calendar \"and more\", not the other groups); Android 10 privacy changes", READ,
                "Not seen. The audit app shows which apps hold each permission (ADR 0014); the words on Advanced's view: not built (ADR 0046, decision 5)");
        row.putAll(facts);
        return row;
    }

    private static String hhmm(int minutes) {
        return String.format(java.util.Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60);
    }

    static List<Map<String, String>> carriedBySystem(GapsRun run) throws IOException {
        return carriedBySystem(List.of(run));
    }

    /** The parts of carried-by-system: the one-trial ones from the first boot, the timing ones pooled over the boots. */
    static List<Map<String, String>> carriedBySystem(List<GapsRun> boots) throws IOException {
        GapsRun run = boots.get(0);
        List<Map<String, String>> out = new ArrayList<>();
        int probe = run.uid(PROBE);
        int downloads = run.uid("com.android.providers.downloads");
        String notBuilt = "The flow stays under the UID Android names; marking it as carried for another app, and the words: not built (ADR 0048, decision 3)";
        String parts = "," + (run.fact("parts").equals("-") ? "download,tab,push,resolver" : run.fact("parts")) + ",";

        Map<String, String> answer = run.probeLines("carried-by-system download").stream().filter(k -> k.containsKey("answer")).findFirst().orElse(Map.of());
        Map<String, Integer> owners = owners(run.newFlows("download-before", "download-after"), ":8792");
        boolean held = "done".equals(answer.get("answer")) && !owners.isEmpty()
                && owners.keySet().stream().allMatch(u -> u.equals(Integer.toString(downloads)));
        Map<String, String> download = row(owners.isEmpty() ? "in part" : held ? "held" : "not held",
                "the download service: " + answer.getOrDefault("answer", "no answer") + ", " + answer.getOrDefault("bytes", "0") + " bytes; the network part's flows to the lab's server: "
                        + describe(run, owners) + "; connections in the capture: " + run.capture.getOrDefault("tcp-syn 10.0.2.2:8792", 0),
                "NetGuard FAQ, items 8 and 66", READ, notBuilt);
        download.put("part", "download");
        download.put(FACT + "answer", answer.getOrDefault("answer", "-"));
        download.put(FACT + "owners", ownerPackages(run, owners));
        if (parts.contains(",download,")) out.add(download);

        owners = owners(run.newFlows("tab-before", "tab-after"), ":8792");
        String handler = run.probeLines("carried-by-system tab").stream().filter(k -> k.containsKey("handler")).map(k -> k.get("handler")).findFirst().orElse("none");
        String screen = run.observed.stream().filter(l -> l.startsWith("tab-screen ")).map(l -> l.substring(11)).findFirst().orElse("-");
        // Chrome's first run, passed by the run since M1's correction of 2026-12-21 (the maintainer's word): its taps,
        // and whether it was passed. A run before it has no such line, and its row reads as it did.
        List<String> firstRun = run.observed.stream().filter(l -> l.startsWith("chrome-first-run ")).map(l -> l.substring(17)).toList();
        String taps = firstRun.stream().filter(l -> l.startsWith("tap ")).map(l -> l.substring(4).replaceFirst(" on .*", ""))
                .collect(Collectors.joining(", "));
        String firstRunText = firstRun.isEmpty() ? ""
                : "; Chrome's first-run screens, passed at the maintainer's word (its terms accepted on the lab's emulator, every sign-in, sync and notification declined): "
                        + (firstRun.stream().anyMatch(l -> l.startsWith("passed ")) ? "passed" : "not passed")
                        + (taps.isEmpty() ? ", no tap" : ", taps " + taps);
        Map<String, String> tab;
        if (owners.isEmpty() && screen.contains("FirstRun")) {
            tab = row("not run", "the browser (" + handler + ") showed its first-run screen (" + screen
                    + (firstRun.isEmpty() ? "), whose terms the run does not accept for anyone" : ")" + firstRunText)
                    + "; no request reached the lab's server", TAB_SOURCE, READ_AGAIN, notBuilt);
            tab.put(FACT + "owners", "first-run");
        } else {
            int browser = run.uid(handler);
            held = !owners.isEmpty() && owners.keySet().stream().allMatch(u -> u.equals(Integer.toString(browser)));
            tab = row(owners.isEmpty() ? "in part" : held ? "held" : "not held", "the Custom Tab's handler: " + handler + "; the network part's flows to the lab's server: "
                    + describe(run, owners) + firstRunText, TAB_SOURCE, READ_AGAIN, notBuilt);
            tab.put(FACT + "owners", ownerPackages(run, owners));
        }
        tab.put("part", "tab");
        if (parts.contains(",tab,")) out.add(tab);

        Map<String, String> push = row("not run", "needs a Firebase project, an account: the maintainer's word (ADR 0048, what it does not decide)",
                "NetGuard FAQ, items 8 and 66", READ, notBuilt);
        push.put("part", "push");
        if (parts.contains(",push,")) out.add(push);

        for (String mode : List.of("off", "opportunistic", "hostname")) {
            if (!parts.contains(",resolver,")) continue;
            Lookups l = new Lookups();
            for (GapsRun boot : boots) l.add(lookups(boot, mode));
            if (l.trials == 0) continue;
            // On a phone the tunnel takes the lab's apps alone, so a lookup's name under any other UID is a trigger (M6).
            if (run.phone() && l.namedForeign > 0) {
                run.triggers.add("carried-by-system resolver-" + mode + ": " + l.namedForeign + " of " + l.trials + " lookups under another UID than the probe's");
            }
            boolean reference = run.observer().equals("reference");
            // Each of the probe's lookups left under the probe's UID or under a UID of the system. With none
            // under the probe's, none did; with some under it and none under the system's or without owner,
            // every lookup that left (its name is in the capture) did. Otherwise the split is not known. Since W8
            // the capture no longer holds the names, which Advanced answers by encrypted ways: for a run of M1's
            // tools, a count is known only with none under the probe's UID (M1's pre-registration). The reference
            // observer records each lookup's name itself: there each lookup is placed by its own name's flows.
            boolean witnessed = !run.m1();
            int systemFlows = l.system.values().stream().mapToInt(Integer::intValue).sum();
            Integer events = reference ? (l.unnamed == 0 && l.namedUnknown == 0 ? Integer.valueOf(l.namedOwn) : null)
                    : l.own == 0 ? Integer.valueOf(0)
                    : witnessed && systemFlows == 0 && l.unknown == 0 && !mode.equals("hostname") ? Integer.valueOf(l.seen) : null;
            // Strict Private DNS: the source says the system secures every app's queries, so none should leave
            // under the app's UID; without it, the row records the UIDs, as ADR 0048 asks, and claims nothing. Not held:
            // a lookup under the probe's UID, or one of its names in the capture. Held: neither, with the control met,
            // the system's own encrypted attempt to its provider in the window. Neither, without the control: in part,
            // the claim not contradicted but strict mode not shown at work (M1's pre-registration, correction of
            // 2026-12-13).
            boolean control = l.systemTls > 0;
            String result = !mode.equals("hostname") ? run.phone() && events == null ? "in part" : "measured" : l.own > 0 || l.seen > 0 ? "not held" : control ? "held" : "in part";
            List<String> described = new ArrayList<>();
            for (Map.Entry<String, Integer> e : l.system.entrySet()) described.add(e.getValue() + " " + e.getKey());
            String networkSays = run.observed.stream().filter(line -> line.startsWith("private-dns " + mode + " "))
                    .map(line -> line.replaceAll(".*(watch|advanced)=", "")).findFirst().orElse("-");
            String names = reference
                    ? "; the reference observer's record of each lookup's name: " + l.namedOwn + " under the probe's UID, " + l.namedSystem
                            + " under a UID of the system only, " + l.namedUnknown + " without owner, " + l.unnamed + " not seen"
                    : "; their names in the capture: " + l.seen + (mode.equals("hostname") ? " (encrypted)" : "");
            Map<String, String> resolver = row(result, l.trials + " lookups of names under .example, Private DNS " + mode
                    + (run.phone() ? " (the phone's own setting: " + run.observedAfter("private-dns ").stream().findFirst().orElse("not read") + ")"
                            : reference ? "" : " (Datapavan read: " + networkSays + ")") + names
                    + "; the window's DNS flows: " + l.own + " under the probe's UID, " + (described.isEmpty() ? "none under a UID of the system" : String.join(", ", described))
                    + ", " + l.unknown + " without owner, and " + l.others + " of other apps, not counted"
                    + (mode.equals("hostname") && "in part".equals(result)
                            ? "; the control not met: no encrypted attempt of the system to its provider in the window" : "")
                    + "; trials are the probe's lookups, and events those that left under its UID"
                    + (events != null ? "" : reference ? ", which the observer's record cannot place for every lookup, so no rate"
                            : witnessed ? ", which these flows cannot tell apart, so no rate"
                            : ", which these flows cannot tie to each lookup since W8 (the capture no longer holds their names), so no rate")
                    + (run.phone() ? GapsPhone.askedWords(l.asked) : ""),
                    "Android Developers blog, DNS over TLS support in Android P, 2018 (in part: the system \"automatically secures the DNS "
                            + "queries from all apps\"; it names no UID); otherwise measured, not assumed (ADR 0048)", READ,
                    "A lookup shows under the app when Android names it; under \"Android's resolver\" otherwise: not built (ADR 0048, decision 3)");
            resolver.put("part", "resolver-" + mode);
            resolver.put("trials", Integer.toString(l.trials));
            // A rate needs at least 100 trials (ADR 0048, decision 2), a known count of events and, in strict mode, the
            // control met.
            if (events != null && l.trials >= 100 && (control || !mode.equals("hostname"))) timing(resolver, events, l.trials);
            else if (events != null) resolver.put("events", Integer.toString(events));
            out.add(resolver);
        }
        if (parts.contains(",cache,")) {
            for (String kind : List.of("answer", "nxdomain")) {
                if (Files.exists(run.dir.resolve("cache-" + kind + ".txt"))) out.add(GapsCache.row(boots, kind));
            }
        }
        return out;
    }

    /** The counts of one Private DNS mode's lookups in one boot, which add over boots. */
    static final class Lookups {
        int trials;
        int seen;
        int own;
        int unknown;
        int others;
        int systemTls;
        int namedOwn;
        int namedSystem;
        int namedUnknown;
        int unnamed;
        /** Lookups whose name's flow is under a UID that is neither the probe's nor none (a phone's trigger). */
        int namedForeign;
        /** The observer's question's microseconds at each flow to its own DNS address. */
        final List<Integer> asked = new ArrayList<>();
        final Map<String, Integer> system = new TreeMap<>();

        void add(Lookups o) {
            trials += o.trials;
            seen += o.seen;
            own += o.own;
            unknown += o.unknown;
            others += o.others;
            systemTls += o.systemTls;
            namedOwn += o.namedOwn;
            namedSystem += o.namedSystem;
            namedUnknown += o.namedUnknown;
            unnamed += o.unnamed;
            namedForeign += o.namedForeign;
            asked.addAll(o.asked);
            o.system.forEach((k, v) -> system.merge(k, v, Integer::sum));
        }
    }

    /** One boot's lookups of one mode: the window's DNS flows by who carried them, and each lookup's name's flows. */
    static Lookups lookups(GapsRun run, String mode) throws IOException {
        Lookups l = new Lookups();
        List<Map<String, String>> said = run.probeLines("carried-by-system resolve-" + mode);
        l.trials = (int) said.stream().filter(k -> k.containsKey("trial")).count();
        if (l.trials == 0) return l;
        String probe = Integer.toString(run.uid(PROBE));
        l.seen = (int) said.stream().filter(k -> k.containsKey("trial") && run.queries.contains(k.get("name"))).count();
        // The window's DNS flows (port 53 or 853, the lab's or another's, as redacted), by who carried them.
        Map<String, Set<String>> byName = new HashMap<>();
        List<String[]> flows = run.flows("resolve-" + mode);
        l.asked.addAll(GapsPhone.asked(flows, "udp", "10.222.0.53:53"));
        for (String[] f : flows) {
            // A phone's window ends with a count of its other flows ("others <n>"), which has no fields to read.
            if (f.length == 2 && f[0].equals("others") && f[1].matches("[0-9]+")) l.others += Integer.parseInt(f[1]);
            if (f.length < 4 || !(f[2].endsWith(":53") || f[2].endsWith(":853"))) continue;
            String port = f[2].replaceAll(".*:", "");
            if (f[3].equals(probe)) l.own++;
            else if (f[3].equals("-")) l.unknown++;
            else if (f[3].matches("[0-9]+") && Integer.parseInt(f[3]) < 10_000) {
                l.system.merge("UID " + f[3] + " to port " + port, 1, Integer::sum);
                if (port.equals("853")) l.systemTls++;
            } else l.others++;
            if (f.length > 9 && !f[9].equals("-")) byName.computeIfAbsent(f[9], k -> new TreeSet<>()).add(f[3]);
        }
        for (Map<String, String> k : said) {
            if (!k.containsKey("trial")) continue;
            Set<String> owners = byName.getOrDefault(k.get("name"), Set.of());
            if (owners.stream().anyMatch(u -> !u.equals("-") && !u.equals("error") && !u.equals(probe))) l.namedForeign++;
            if (owners.isEmpty()) l.unnamed++;
            else if (owners.contains("-")) l.namedUnknown++;
            else if (owners.contains(probe)) l.namedOwn++;
            else if (owners.stream().allMatch(u -> u.matches("[0-9]+") && Integer.parseInt(u) < 10_000)) l.namedSystem++;
            else l.namedUnknown++;
        }
        return l;
    }

    static Map<String, String> shortLived(GapsRun run, String protocol) throws IOException {
        return shortLived(List.of(run), protocol);
    }

    static Map<String, String> shortLived(List<GapsRun> boots, String protocol) throws IOException {
        int[] closed = new int[3];
        int[] open = new int[3];
        boolean phone = boots.get(0).phone();
        List<Integer> asked = new ArrayList<>();
        for (GapsRun run : boots) {
            if (phone) asked.addAll(GapsPhone.asked(run.flows(protocol + "-closed"), protocol, protocol.equals("udp") ? "10.0.2.2:8796" : "10.0.2.2:8792"));
            int[] c = owned(run, protocol + "-closed");
            int[] o = owned(run, protocol + "-open");
            for (int i = 0; i < 3; i++) {
                closed[i] += c[i];
                open[i] += o[i];
            }
        }
        String result = closed[0] > 0 && open[0] == 0 && open[2] > 0 ? "held" : "in part";
        String measured = protocol.toUpperCase() + " sockets closed at once: " + closed[0] + " of " + closed[2] + " flows with no owner, "
                + closed[1] + " trials without a flow; kept open (control): " + open[0] + " of " + open[2] + " with no owner, "
                + open[1] + " without a flow; the event counted: a closed socket's flow with no owner";
        if (phone) {
            measured += GapsPhone.askedWords(asked);
            // A socket kept open whose owner Android does not name would say more than the source does (M6).
            if (open[0] > 0) boots.get(0).triggers.add("short-lived " + protocol + ": " + open[0] + " of " + open[2] + " sockets kept open with no owner");
        }
        Map<String, String> row = row(result, measured, "PCAPdroid FAQ, the \"unknown\" app; ConnectivityManager.getConnectionOwnerUid reference",
                READ_AGAIN,
                "The flow is kept with no app, and counted among the flows Android cannot name; shown as \"app not known\": not built (ADR 0044)");
        row.put("part", protocol);
        timing(row, closed[0], closed[2] + closed[1]);
        // The control, for the comparison of the two observers: kept-open sockets' flows with no owner.
        row.put(FACT + "control", open[0] + "/" + open[2]);
        return row;
    }

    /** For a step of short-lived: flows with no owner, trials without a flow, trials with one. */
    private static int[] owned(GapsRun run, String step) throws IOException {
        String protocol = step.substring(0, 3);
        String server = protocol.equals("udp") ? "10.0.2.2:8796" : "10.0.2.2:8792";
        Map<String, String> ownerByPort = new HashMap<>();
        for (String[] f : run.flows(step)) {
            if (f.length > 3 && f[0].equals(protocol) && f[2].equals(server)) ownerByPort.putIfAbsent(f[1].replaceAll(".*:", ""), f[3]);
        }
        int none = 0;
        int missing = 0;
        int found = 0;
        for (Map<String, String> k : run.probeLines("short-lived " + step)) {
            if (!k.containsKey("local")) continue;
            String owner = ownerByPort.get(k.get("local"));
            if (owner == null) missing++;
            else {
                found++;
                if (owner.equals("-")) none++;
            }
        }
        return new int[] {none, missing, found};
    }

    static Map<String, String> webview(GapsRun run) throws IOException {
        int probe = run.uid(PROBE);
        Map<String, Integer> first = owners(run.newFlows("before", "after"), ":8792");
        Map<String, Integer> second = owners(run.newFlows("before", "after"), ":8793");
        boolean held = !first.isEmpty() && !second.isEmpty()
                && first.keySet().stream().allMatch(u -> u.equals(Integer.toString(probe)))
                && second.keySet().stream().allMatch(u -> u.equals(Integer.toString(probe)));
        String provider = run.observedAfter("webview-provider ").stream().findFirst().orElse(null);
        Map<String, String> row = row(first.isEmpty() || second.isEmpty() ? "in part" : held ? "held" : "not held",
                "the page's origin: " + describe(run, first) + "; the second origin (image and fetch): " + describe(run, second)
                        + (provider == null ? "" : "; the WebView provider: " + (provider.isBlank() ? "not read" : provider)),
                "Chromium's WebView architecture document (in part: WebView's browser code, its network service included, runs in the "
                        + "app's process; it says nothing of UIDs)", READ,
                "The flow stays under the app, with its destination's name; the words: not built (ADR 0048, decision 3)");
        row.put(FACT + "first", ownerPackages(run, first));
        row.put(FACT + "second", ownerPackages(run, second));
        return row;
    }

    private static Map<String, Integer> owners(List<String[]> flows, String port) {
        Map<String, Integer> out = new TreeMap<>();
        for (String[] f : flows) if (f.length > 3 && f[2].endsWith(port)) out.merge(f[3], 1, Integer::sum);
        return out;
    }

    private static String ownerPackages(GapsRun run, Map<String, Integer> owners) {
        Set<String> out = new TreeSet<>();
        for (String uid : owners.keySet()) out.add(run.packagesOf(uid));
        return out.isEmpty() ? "none" : String.join(" ", out);
    }

    private static String describe(GapsRun run, Map<String, Integer> owners) {
        if (owners.isEmpty()) return "none";
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Integer> e : owners.entrySet()) out.add(e.getValue() + " under " + run.who(e.getKey()));
        return String.join(", ", out);
    }

    private static String yes(boolean value) {
        return value ? "yes" : "no";
    }

    /** Refuses a run whose rows may not reach results.csv: a smoke run, or one not promoted into its runs/. */
    private static GapsRun published(Path dir, Path csv) throws IOException {
        GapsRun run = new GapsRun(dir);
        if (run.smoke()) throw new IllegalStateException("a smoke run tests the tools, and its rows never reach results.csv");
        Path parent = csv.toAbsolutePath().getParent();
        if (run.m1() && !dir.toRealPath().equals(parent.resolve(run.fact("run")).toAbsolutePath().normalize())) {
            throw new IllegalStateException(dir + " is not the published " + run.fact("run") + " beside " + csv + ": promote it first (lab/promote.sh)");
        }
        return run;
    }

    /** Puts the run's rows into the CSV in place of the rows of the same key, and sorts them. */
    static void add(Path dir, Path csv) throws IOException {
        published(dir, csv);
        add(rows(dir), csv);
    }

    static void add(List<List<String>> rows, Path csv) throws IOException {
        List<List<String>> all = new ArrayList<>(read(csv));
        for (List<String> row : rows) {
            all.removeIf(old -> key(old).equals(key(row)));
            all.add(row);
        }
        write(all, csv);
    }

    static void write(List<List<String>> rows, Path csv) throws IOException {
        List<List<String>> all = new ArrayList<>(rows);
        all.sort(ROW_ORDER);
        List<String> out = new ArrayList<>();
        out.add(String.join(",", GapsCsv.COLUMNS));
        for (List<String> row : all) out.add(GapsCsv.format(row));
        Files.write(csv, out, StandardCharsets.UTF_8);
    }

    /** The rows of the CSV, in today's columns; a CSV of the columns before M1 is read too (GapsCsv.migrate). */
    static List<List<String>> read(Path csv) throws IOException {
        List<List<String>> rows = new ArrayList<>();
        List<String> lines = lines(csv);
        if (lines.isEmpty()) return rows;
        List<String> header = GapsCsv.parse(lines.get(0));
        if (!GapsCsv.known(header)) {
            throw new IOException(csv + ": the header is not " + GapsCsv.COLUMNS);
        }
        for (String line : lines.subList(1, lines.size())) {
            List<String> row = GapsCsv.parse(line);
            if (row.size() != header.size()) throw new IOException(csv + ": a row of " + row.size() + " fields: " + line);
            List<String> today = GapsCsv.migrate(header, row);
            // A row says whose it is, "emulator" or a phone's model: one that does not would stand in neither table.
            if (List.of("", "-").contains(column(today, "device"))) throw new IOException(csv + ": a row that names no device: " + line);
            rows.add(today);
        }
        return rows;
    }

    private static String column(List<String> row, String name) {
        return row.get(GapsCsv.COLUMNS.indexOf(name));
    }

    /**
     * A row's key: its behaviour, part and API level, and the image's identity (revision, fingerprint, Google Play
     * system update, resolver module), so that a run of another image is a new row, never one in place of the old.
     */
    static String key(List<String> row) {
        // A phone's row names its device in its key; an emulator's key is as it was before the phones.
        String device = GapsCsv.phone(row) ? "|" + column(row, "device") : "";
        return String.join("|", column(row, "behaviour"), column(row, "part"), column(row, "api"), column(row, "image_revision"),
                column(row, "fingerprint"), column(row, "play_update"), column(row, "resolver")) + device;
    }

    private static boolean timingRow(List<String> row) {
        String behaviour = column(row, "behaviour");
        String part = column(row, "part");
        return behaviour.equals("short-lived") || behaviour.equals("carried-by-system") && part.startsWith("resolver-");
    }

    /**
     * Compares the run with the run of each row of the same key in the CSV, and writes "repeated" (M1's
     * pre-registration): the same build of Advanced on two boots of the same image; one-trial rows agree on their
     * result and their facts, timing rows are consistent on their result and Newcombe's interval. The row keeps its
     * first run's values; a timing row with three runs keeps its result only when all three give it.
     */
    static List<String> repeat(Path dir, Path csv) throws IOException {
        GapsRun next = published(dir, csv);
        if (!next.m1()) throw new IllegalStateException("a run before M1 is no repeat");
        Path base = csv.toAbsolutePath().getParent();
        List<List<String>> all = new ArrayList<>(read(csv));
        List<String> report = new ArrayList<>();
        Loaded loaded = load(dir);
        for (Map<String, String> nextPart : loaded.parts) {
            List<String> nextRow = row(loaded.run, nextPart);
            List<String> row = all.stream().filter(r -> key(r).equals(key(nextRow))).findFirst()
                    .orElseThrow(() -> new IllegalStateException("no row of " + key(nextRow) + " to repeat: add the first M1 run with GapsRows add"));
            if (column(row, "run").equals(column(nextRow, "run"))) throw new IllegalStateException("a run cannot repeat itself: " + column(row, "run"));
            GapsRun first = new GapsRun(base.resolve(column(row, "run")));
            if (!first.m1()) {
                throw new IllegalStateException(column(row, "run") + " is an earlier run (before M1, on another build of Advanced): add the first M1 run, then repeat with the second");
            }
            boolean advancedRuns = OBSERVED_BY_ADVANCED.contains(next.fact("behaviour"))
                    || List.of("one-vpn", "adb-trace").contains(next.fact("behaviour")) && next.fact("parts").equals("advanced");
            if (advancedRuns
                    && !first.fact("network_apk_sha256").equals(next.fact("network_apk_sha256"))) {
                throw new IllegalStateException("not a repeat: the two runs were observed by different builds of Advanced");
            }
            Map<String, String> firstPart = partOf(first, column(row, "part"));
            String comparison = compare(row, firstPart, nextRow, nextPart);
            String repeated = column(row, "repeated");
            repeated = repeated.equals("not yet") ? comparison : repeated + "; " + comparison;
            row.set(GapsCsv.COLUMNS.indexOf("repeated"), repeated);
            // A timing row with three runs or more keeps its result word only when every run gives it.
            if (timingRow(row) && repeated.split("; ").length >= 2) {
                boolean same = true;
                for (String earlier : repeated.split("; ")) {
                    String run = earlier.substring(0, earlier.indexOf(':'));
                    Map<String, String> part = partOf(new GapsRun(base.resolve(run)), column(row, "part"));
                    same &= part.get("result").equals(firstPart.get("result"));
                }
                if (!same) row.set(GapsCsv.COLUMNS.indexOf("result"), "in part");
            }
            report.add(key(row) + ": " + comparison);
        }
        write(all, csv);
        return report;
    }

    /** The part of a run that a row names. */
    private static Map<String, String> partOf(GapsRun run, String part) throws IOException {
        for (Map<String, String> p : load(run.dir).parts) if (p.getOrDefault("part", "-").equals(part)) return p;
        throw new IllegalStateException(run.dir + " has no part " + part);
    }

    /** One comparison as "repeated" words it. */
    static String compare(List<String> firstRow, Map<String, String> first, List<String> nextRow, Map<String, String> next) {
        String run = column(nextRow, "run");
        boolean sameResult = column(firstRow, "result").equals(column(nextRow, "result"));
        if (timingRow(firstRow)) {
            boolean rates = !column(firstRow, "rate").equals("-") && !column(nextRow, "rate").equals("-");
            if (!rates) {
                boolean neither = column(firstRow, "rate").equals("-") && column(nextRow, "rate").equals("-");
                return run + ": " + (sameResult && neither ? "consistent (the same result, no rate)" : "not consistent (" + (sameResult ? "a rate in one run only" : "result") + ")");
            }
            int e1 = Integer.parseInt(column(firstRow, "events"));
            int n1 = Integer.parseInt(column(firstRow, "trials"));
            int e2 = Integer.parseInt(column(nextRow, "events"));
            int n2 = Integer.parseInt(column(nextRow, "trials"));
            double[] d = GapsWilson.newcombe(e1, n1, e2, n2);
            boolean contains = d[0] <= 0 && d[1] >= 0;
            String words = String.format(java.util.Locale.ROOT, "%d/%d, difference %.3f to %.3f", e2, n2, d[0], d[1]);
            return run + ": " + (sameResult && contains ? "consistent (" + words + ")" : "not consistent (" + (sameResult ? "" : "result; ") + words + ")");
        }
        List<String> differ = new ArrayList<>();
        if (!sameResult) differ.add("result");
        Set<String> facts = new TreeSet<>();
        for (String k : first.keySet()) if (k.startsWith(FACT)) facts.add(k);
        for (String k : next.keySet()) if (k.startsWith(FACT)) facts.add(k);
        for (String k : facts) if (!String.valueOf(first.get(k)).equals(String.valueOf(next.get(k)))) differ.add(k.substring(FACT.length()));
        return run + ": " + (differ.isEmpty() ? "agrees" : "disagrees (" + String.join(", ", differ) + ")");
    }

    static final Comparator<List<String>> ROW_ORDER = Comparator
            .<List<String>>comparingInt(r -> ORDER.indexOf(r.get(0)))
            .thenComparing(r -> r.get(1))
            .thenComparingDouble(r -> r.get(3).matches("[0-9.]+") ? Double.parseDouble(r.get(3)) : 0)
            .thenComparing(r -> column(r, "date"));
}
