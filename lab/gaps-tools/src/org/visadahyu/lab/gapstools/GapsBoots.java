package org.visadahyu.lab.gapstools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The rows of a run of several boots (M1's pre-registration, "Boots" and "The reference observer"): lab/run.sh
 * writes one directory boot-<i> for each, a whole run of one boot, and the run's run.txt names the boots and the
 * observer of each. A row:
 * - takes its values from the boots of Datapavan Advanced, the VPN under test (ADR 0048), or from all the boots
 *   where no VPN observes the behaviour: a timing part pools their counts, with Wilson's interval, and the interval
 *   over boots ("ci95_boots", GapsWilson.cluster, over the boots that gave the part at least one trial) beside it; a
 *   one-trial part is the first boot's;
 * - records each boot's counts, or its result, and its observer ("boots"); a one-trial row whose boots of one
 *   observer differ in result or facts says "the boots disagree", and is held out of a snapshot (GapsSums);
 * - compares the two observers, where the reference observer ran ("observers"): the same result, and for rates both
 *   observers give, the MOVER interval of their difference, from each one's interval over boots, containing 0;
 *   short-lived compares their controls only.
 * Every boot ran the same tools: one probe_commit, without changes not committed (but in a smoke run), one copy of
 * the run's tools (tools_sha256), which lab/run.sh made at the run's start, and the lab's apps the run built
 * (lab_apk_sha256, M2).
 *
 * adb-trace (M3) has no observer: each boot is made in a way ("shell" or "user", the run's "ways" in order), and its
 * four changes' rows compare the boots of the two ways (GapsAdbTrace), which also decides when boots of one way
 * disagree; "boots" names each boot's way and what it shows alone. Its part advanced is compared as one-vpn's parts.
 * A counted adb-trace run has at least two boots of each way, or, for advanced, at least two boots of the shell's.
 *
 * lockdown (M4) runs the reference observer alone, as its VPN under test: its one row is of all the boots together
 * (GapsLockdown), "boots" names what each boot shows alone, and "observers" says why it has the reference observer only.
 * A counted lockdown run has at least three boots.
 *
 * A run on the lab's own phone (M6) has sessions in place of boots (session-<i>/, "sessions" in its run.txt): its rows are
 * those of the reference observer, the only VPN there, or of no observer for proc-net; "boots" and "ci95_boots" then
 * name and weigh the sessions of one phone, "observers" says "reference only", and "capture_sha256" is "-" (GapsPhone).
 */
final class GapsBoots {
    /** The image's identity, which every boot of a run must share. */
    private static final List<String> IMAGE = List.of("image", "image_revision", "archive_sha1", "image_files_sha256", "fingerprint",
            "security_patch", "play_update", "resolver", "emulator");

    /** A phone's identity, which every session of a run must share: an update between two ends the run (M6). */
    private static final List<String> PHONE = List.of("maker", "maker_version", "fingerprint", "security_patch", "play_update", "resolver");

    private GapsBoots() {}

    /** Why the reference observer does not serve a part (M1's pre-registration), or null where it does. */
    static String notServed(String behaviour, String part) {
        switch (behaviour) {
            case "short-lived":
            case "loopback":
                return null;
            case "carried-by-system":
                if (part.startsWith("resolver-cache-") || part.equals("resolver-off") || part.equals("resolver-opportunistic")) return null;
                if (part.equals("resolver-hostname")) return "strict Private DNS waits for an encrypted connection, which it never carries to its end";
                if (part.equals("push")) return "not run";
                return "the transfer needs its connection carried to its end, which it never does";
            case "webview":
                return "the page must load before its second origin is asked for, and it carries no connection to its end";
            case "vpn-seen":
                return "a VPN's facts as the app sees them, not a flow's owner";
            default:
                return null;
        }
    }

    static boolean timingPart(String behaviour, String part) {
        return behaviour.equals("short-lived") || behaviour.equals("carried-by-system") && part.startsWith("resolver-");
    }

    static GapsRows.Loaded combine(GapsRows.GapsRun top) throws IOException {
        boolean phone = top.phone();
        String unit = top.unit();
        int count = Integer.parseInt(top.fact(unit + "s"));
        String[] plan = top.fact("observers").split(",");
        if (plan.length != count) throw new IllegalStateException("run.txt names " + count + " " + unit + "s and " + plan.length + " observers");
        // The registered code: one commit, with no change not committed, for every boot (a smoke run tests the tools).
        if (!top.smoke() && top.fact("probe_commit").endsWith("-dirty")) {
            throw new IllegalStateException("the run's tools had changes not committed (probe_commit " + top.fact("probe_commit") + ")");
        }
        String behaviour = top.fact("behaviour");
        boolean observed = GapsRows.OBSERVED_BY_ADVANCED.contains(behaviour);
        boolean adbTrace = behaviour.equals("adb-trace");
        boolean lockdown = behaviour.equals("lockdown");
        // lockdown (M4): three boots at least, of the reference observer alone (M4's pre-registration).
        if (lockdown && top.counted() && count < 3) throw new IllegalStateException("a counted lockdown run needs three boots (M4's pre-registration), and this one has " + count);
        String[] ways = top.fact("ways").split(",");
        if (adbTrace) {
            if (ways.length != count) throw new IllegalStateException("run.txt names " + count + " boots and " + ways.length + " ways");
            int shell = 0;
            int user = 0;
            for (String w : ways) {
                if (w.equals("shell")) shell++;
                else if (w.equals("user")) user++;
                else throw new IllegalStateException("run.txt names the way " + w + ", not shell or user");
            }
            boolean advanced = top.fact("parts").equals("advanced");
            if (advanced && user > 0) throw new IllegalStateException("adb-trace's part advanced makes its changes over adb in every boot (the way shell)");
            if (top.counted() && (advanced ? shell < 2 : shell < 2 || user < 2)) {
                throw new IllegalStateException("a counted adb-trace run needs " + (advanced ? "two boots" : "two boots of each way")
                        + " (M3's pre-registration), and this one has " + shell + " shell and " + user + " user");
            }
            // The registered order (lab/gaps-lib.sh's way_plan): shell, user, user, shell, and on in the same order, so
            // that neither the order nor the image's first boot falls on one way (the review's minor 11).
            if (top.counted() && !advanced) {
                for (int i = 0; i < ways.length; i++) {
                    String want = i % 4 == 0 || i % 4 == 3 ? "shell" : "user";
                    if (!ways[i].equals(want)) {
                        throw new IllegalStateException("a counted adb-trace run's ways are shell, user, user, shell in that order (M3's pre-registration), and boot "
                                + (i + 1) + " is " + ways[i]);
                    }
                }
            }
        }
        List<GapsRows.GapsRun> boots = new ArrayList<>();
        Map<String, List<GapsRows.GapsRun>> byObserver = new LinkedHashMap<>();
        for (int i = 1; i <= count; i++) {
            Path dir = top.dir.resolve(unit + "-" + i);
            if (!Files.isDirectory(dir)) throw new IllegalStateException("the run names " + count + " " + unit + "s, and " + unit + "-" + i + " is missing");
            GapsRows.GapsRun boot = new GapsRows.GapsRun(dir);
            for (String key : List.of("behaviour", "api", "purpose", "parts", "attended", "trials", "probe_commit", "tools_sha256")) {
                if (!boot.fact(key).equals(top.fact(key))) throw new IllegalStateException(unit + " " + i + "'s " + key + " is not the run's: one run, one set of tools");
            }
            if (phone != boot.phone() || phone && !boot.fact("device").equals(top.fact("device"))) {
                throw new IllegalStateException(unit + " " + i + "'s device is not the run's: one run, one phone");
            }
            // The lab's apps that the run built (M2's one-vpn: lab_apk_sha256 <file> <sha256>, one line each), as tools_sha256.
            if (!labApks(dir).equals(labApks(top.dir))) {
                throw new IllegalStateException(unit + " " + i + "'s lab_apk_sha256 lines are not the run's: one run, one build of the lab's apps");
            }
            String who = observed ? boot.observer() : "none";
            if (observed && !who.equals(plan[i - 1])) throw new IllegalStateException(unit + " " + i + " was observed by " + who + ", not " + plan[i - 1]);
            if (adbTrace && !boot.fact("way").equals(ways[i - 1])) throw new IllegalStateException("boot " + i + " was made in the way " + boot.fact("way") + ", not " + ways[i - 1]);
            if (who.equals("advanced") && !boot.fact("network_apk_sha256").equals(top.fact("network_apk_sha256"))) {
                throw new IllegalStateException("boot " + i + " was observed by another build of Advanced");
            }
            if (!boots.isEmpty()) {
                for (String key : phone ? PHONE : IMAGE) {
                    if (!boot.fact(key).equals(boots.get(0).fact(key))) throw new IllegalStateException(unit + " " + i + "'s " + key + " is not " + unit + " 1's: one run, one " + (phone ? "build of one phone" : "image"));
                }
            }
            boots.add(boot);
            byObserver.computeIfAbsent(who, k -> new ArrayList<>()).add(boot);
        }
        if (phone) GapsPhone.sessions(top, boots);
        // Each boot alone, which checks its gates and its triggers, then each observer's boots together.
        List<List<Map<String, String>>> each = new ArrayList<>();
        for (GapsRows.GapsRun boot : boots) each.add(GapsRows.parts(boot));
        String primary = byObserver.containsKey("advanced") ? "advanced" : byObserver.containsKey("none") ? "none" : "reference";
        List<Map<String, String>> pooled = GapsRows.parts(byObserver.get(primary));
        List<Map<String, String>> reference = primary.equals("reference") || !byObserver.containsKey("reference") ? null
                : GapsRows.parts(byObserver.get("reference"));

        // The run's facts for its rows: the image's from boot 1, and one SHA-256 for the boots' captures.
        for (String key : phone ? PHONE : IMAGE) top.facts.putIfAbsent(key, boots.get(0).fact(key));
        StringBuilder captures = new StringBuilder();
        for (int i = 0; i < boots.size(); i++) captures.append(boots.get(i).fact("capture_sha256")).append("  ").append(unit).append('-').append(i + 1).append('\n');
        // No capture is "-", never the sum of a list of dashes (M6).
        top.facts.put("capture_sha256", phone && boots.stream().anyMatch(GapsRows.GapsRun::noCapture) ? "-" : sha256(captures.toString()));

        List<Map<String, String>> out = new ArrayList<>();
        for (Map<String, String> part : pooled) {
            String name = part.getOrDefault("part", "-");
            boolean timing = timingPart(behaviour, name);
            Map<String, String> row = new HashMap<>(part);
            List<String> words = new ArrayList<>();
            // adb-trace's four changes: each boot's way, and what it shows alone (the comparison is GapsAdbTrace's).
            boolean compared = adbTrace && !name.equals("advanced") || lockdown;
            for (int i = 0; i < boots.size(); i++) {
                Map<String, String> mine = find(each.get(i), name);
                String who = adbTrace ? boots.get(i).fact("way") : observed || lockdown ? boots.get(i).observer() : "none";
                words.add((i + 1) + " " + who + " " + (mine == null ? "-" : timing ? mine.getOrDefault("events", "-") + "/" + mine.getOrDefault("trials", "-")
                        : compared ? mine.getOrDefault("fact:boot", "-") : mine.get("result")));
            }
            String agreement = timing || compared ? null : bootsDisagree(byObserver, boots, each, name);
            if (agreement != null) {
                words.add("the " + unit + "s disagree (" + agreement + ")");
                Set<String> results = new TreeSet<>();
                for (List<Map<String, String>> parts : each) {
                    Map<String, String> mine = find(parts, name);
                    if (mine != null) results.add(mine.get("result"));
                }
                if (results.size() > 1) row.put("result", "in part");
                row.put("measured", row.get("measured") + "; the " + unit + "s disagree (" + agreement + "): the row becomes a timing row (ADR 0048, decision 2)");
            }
            if (timing) {
                int[][] counts = counts(byObserver.get(primary), each, boots, name);
                if (counts != null && !row.getOrDefault("rate", "-").equals("-")) {
                    // Over the boots with at least one trial of the part: a boot of none adds nothing to the counts, and
                    // its cluster has no rate.
                    int left = byObserver.get(primary).size() - counts[0].length;
                    row.put("ci95_boots", GapsWilson.formatCluster(counts[0], counts[1]));
                    words.add(String.format(Locale.ROOT, "design effect %.2f over %d %ss", GapsWilson.designEffect(counts[0], counts[1]), counts[0].length, unit)
                            + (left == 0 ? "" : " with trials (the interval over " + unit + "s leaves out " + left + " " + unit + (left == 1 ? "" : "s") + " of no trial)"));
                }
                if (phone) row.put("measured", row.get("measured") + GapsPhone.beside(name, row.getOrDefault("rate", "-").equals("-") ? null : counts));
            }
            row.put("boots", String.join("; ", words));
            String why = notServed(behaviour, name);
            if (lockdown) row.put("observers", GapsLockdown.OBSERVERS);
            else if (!observed) row.put("observers", behaviour.equals("one-vpn")
                    ? "none (the behaviour's VPNs, the lab's two or Advanced and the lab's, are its fixtures, not observers)"
                    : "none (no VPN in this behaviour)");
            else if (phone) row.put("observers", GapsPhone.REFERENCE_ONLY);
            else if (reference == null) row.put("observers", "advanced only (" + (why == null ? "the reference observer did not run" : why) + ")");
            else {
                Map<String, String> theirs = find(reference, name);
                if (theirs == null) row.put("observers", "advanced only (" + (why == null ? "the reference observer gave no such part" : why) + ")");
                else {
                    int[][] ours = timing ? counts(byObserver.get(primary), each, boots, name) : null;
                    int[][] others = timing ? counts(byObserver.get("reference"), each, boots, name) : null;
                    row.put("observers", observers(behaviour, name, part, ours, theirs, others));
                }
            }
            if (phone) row.put("measured", row.get("measured") + "; " + boots.size() + " session" + (boots.size() == 1 ? "" : "s") + " of one phone, not restarted between them" + (top.attended() ? GapsAttended.PERSON : "")
                    // Every row of a phone says it (the amendment), loopback's in its own place.
                    + (boots.get(0).noCapture() && !row.get("measured").contains("; no capture: ") ? "; no capture: the phone gives none" : ""));
            else row.put("measured", row.get("measured") + "; " + boots.size() + " boots, the row from those of "
                    + (primary.equals("advanced") ? "Advanced" : primary.equals("none") ? "all" : "the reference observer"));
            out.add(row);
        }
        return new GapsRows.Loaded(top, out);
    }

    /** A run.txt's lab_apk_sha256 lines, sorted: each lab APK the run built and its SHA-256. */
    static List<String> labApks(Path dir) throws IOException {
        Path text = dir.resolve("run.txt");
        if (!Files.exists(text)) return List.of();
        List<String> out = new ArrayList<>();
        for (String line : Files.readAllLines(text, StandardCharsets.UTF_8)) if (line.startsWith("lab_apk_sha256 ")) out.add(line.trim());
        out.sort(null);
        return out;
    }

    private static Map<String, String> find(List<Map<String, String>> parts, String name) {
        for (Map<String, String> p : parts) if (p.getOrDefault("part", "-").equals(name)) return p;
        return null;
    }

    /**
     * The events and trials of the boots given that have at least one trial of the part, from each boot's own part (a
     * boot without the part, or with no trial of it, is left out); null when a boot with trials lacks a count of events,
     * or fewer than 2 boots have trials.
     */
    static int[][] counts(List<GapsRows.GapsRun> group, List<List<Map<String, String>>> each, List<GapsRows.GapsRun> boots, String name) {
        List<int[]> kept = new ArrayList<>();
        for (GapsRows.GapsRun boot : group) {
            Map<String, String> mine = find(each.get(boots.indexOf(boot)), name);
            if (mine == null || mine.getOrDefault("trials", "0").equals("0")) continue;
            if (!mine.getOrDefault("events", "-").matches("[0-9]+") || !mine.getOrDefault("trials", "-").matches("[0-9]+")) return null;
            kept.add(new int[] {Integer.parseInt(mine.get("events")), Integer.parseInt(mine.get("trials"))});
        }
        if (kept.size() < 2) return null;
        int[] events = new int[kept.size()];
        int[] trials = new int[kept.size()];
        for (int g = 0; g < kept.size(); g++) {
            events[g] = kept.get(g)[0];
            trials[g] = kept.get(g)[1];
        }
        return new int[][] {events, trials};
    }

    /** For a one-trial part: the facts, and the result, in which one observer's boots differ; null when they agree. */
    static String bootsDisagree(Map<String, List<GapsRows.GapsRun>> byObserver, List<GapsRows.GapsRun> boots, List<List<Map<String, String>>> each, String name) {
        Set<String> differ = new TreeSet<>();
        for (List<GapsRows.GapsRun> group : byObserver.values()) {
            Map<String, String> first = find(each.get(boots.indexOf(group.get(0))), name);
            for (GapsRows.GapsRun boot : group.subList(1, group.size())) {
                Map<String, String> next = find(each.get(boots.indexOf(boot)), name);
                if (first == null || next == null) {
                    if (first != next) differ.add("the part");
                    continue;
                }
                differ.addAll(differences(first, next));
            }
        }
        return differ.isEmpty() ? null : String.join(", ", differ);
    }

    /** The result, if it differs, and each fact ("fact:...") that differs. */
    static List<String> differences(Map<String, String> a, Map<String, String> b) {
        List<String> out = new ArrayList<>();
        if (!String.valueOf(a.get("result")).equals(String.valueOf(b.get("result")))) out.add("result");
        Set<String> facts = new TreeSet<>();
        for (String k : a.keySet()) if (k.startsWith("fact:")) facts.add(k);
        for (String k : b.keySet()) if (k.startsWith("fact:")) facts.add(k);
        for (String k : facts) if (!String.valueOf(a.get(k)).equals(String.valueOf(b.get(k)))) out.add(k.substring(5));
        return out;
    }

    /**
     * The two observers compared (M1's pre-registration, "The two observers"), as the column "observers" words it:
     * "agree (...)" or "disagree (...)". A one-trial part: the same result and facts. A timing part: the same result,
     * and, where both give a rate, the MOVER interval of the difference from each one's interval over boots (Wilson's
     * for one boot) containing 0. short-lived compares only the controls, the kept-open sockets, which must each have a
     * flow with an owner in both observers; each observer's own result and counts are listed, never compared: a closed
     * socket's owner is a race between the app's close and that observer's own question (M1's pre-registration).
     */
    static String observers(String behaviour, String part, Map<String, String> ours, int[][] ourCounts, Map<String, String> theirs, int[][] theirCounts) {
        boolean timing = timingPart(behaviour, part);
        if (!timing) {
            List<String> differ = differences(ours, theirs);
            return differ.isEmpty() ? "agree" : "disagree (" + String.join(", ", differ) + ")";
        }
        String a = ours.get("result");
        String b = theirs.get("result");
        String counts = "Advanced " + ours.getOrDefault("events", "-") + "/" + ours.getOrDefault("trials", "-")
                + ", the reference " + theirs.getOrDefault("events", "-") + "/" + theirs.getOrDefault("trials", "-");
        if (behaviour.equals("short-lived")) {
            String c1 = ours.getOrDefault("fact:control", "-");
            String c2 = theirs.getOrDefault("fact:control", "-");
            boolean control = controlMet(c1) && controlMet(c2);
            return (control ? "agree" : "disagree") + " (the controls, kept-open sockets without owner: Advanced " + c1 + ", the reference " + c2
                    + "; each observer's own: Advanced " + a + ", " + ours.getOrDefault("events", "-") + "/" + ours.getOrDefault("trials", "-")
                    + ", the reference " + b + ", " + theirs.getOrDefault("events", "-") + "/" + theirs.getOrDefault("trials", "-")
                    + "; the closed sockets' results and rates are not compared, each a race with its observer's own question)";
        }
        if (!a.equals(b)) return "disagree (result: " + a + " and " + b + "; " + counts + ")";
        boolean rates = !ours.getOrDefault("rate", "-").equals("-") && !theirs.getOrDefault("rate", "-").equals("-");
        if (!rates) {
            String which = !ours.getOrDefault("rate", "-").equals("-") ? "Advanced only" : !theirs.getOrDefault("rate", "-").equals("-") ? "the reference only" : "neither";
            return "agree (" + a + "; " + counts + "; a rate from " + which + ")";
        }
        double[] d = GapsWilson.mover(rate(ours), interval(ours, ourCounts), rate(theirs), interval(theirs, theirCounts));
        boolean contains = d[0] <= 0 && d[1] >= 0;
        return (contains ? "agree" : "disagree") + String.format(Locale.ROOT, " (%s; %s; difference %.3f to %.3f)", a, counts, d[0], d[1]);
    }

    /** A control of short-lived met: "0/<n>", no kept-open socket's flow without owner, and at least one flow. */
    static boolean controlMet(String control) {
        return control.matches("0/[1-9][0-9]*");
    }

    private static double rate(Map<String, String> part) {
        return Integer.parseInt(part.get("events")) / (double) Integer.parseInt(part.get("trials"));
    }

    private static double[] interval(Map<String, String> part, int[][] counts) {
        if (counts != null) return GapsWilson.cluster(counts[0], counts[1]);
        return GapsWilson.interval(Integer.parseInt(part.get("events")), Integer.parseInt(part.get("trials")));
    }

    static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
