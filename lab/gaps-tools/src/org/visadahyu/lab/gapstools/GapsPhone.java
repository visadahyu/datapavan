package org.visadahyu.lab.gapstools;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * What a run on the lab's own phone changes in the rules (M6's pre-registration, docs/platform-gaps/M6-PREREGISTRATION.md;
 * ADR 0048's amendment of 2026-12-21). A run of lab/run-phone.sh names its "device"; a run without one is an emulator's,
 * and nothing here touches it.
 *
 * - Its units are sessions (install, run, uninstall, read back), in session-&lt;i&gt;/, never boots: the phone is not
 *   restarted between them.
 * - Its only VPN is the lab's reference observer, so its rows are the reference's, and are set beside the emulators'
 *   reference boots alone (the registered facts and counts below), never beside Advanced's numbers.
 * - It has no capture, and says "capture none": a fact, never a count of 0. Only a run that is not counted (the dry run
 *   on an emulator, which has one) may hold a capture.txt instead, so that both readings can be compared.
 * - Its triggers beside a "not held": a fact of proc-net, vpn-seen or loopback that differs from the emulator's of the
 *   same version, a socket kept open with no owner, and a lookup under another UID than the probe's. A rate that
 *   differs is given with its interval, and stops nothing.
 */
final class GapsPhone {
    /** The Android versions with registered facts: M6 registers Android 11 alone. */
    private static final int API = 30;
    /** The fewest sessions and trials of a counted row, the gap between two sessions, and the span of a timing row's. */
    static final int TIMING_SESSIONS = 5;
    static final int ONE_TRIAL_SESSIONS = 2;
    static final int TIMING_TRIALS = 100;
    static final long GAP_S = 600;
    static final long SPAN_S = 6 * 3600;
    static final String REFERENCE_ONLY = "reference only (on a phone the lab's reference observer is the only VPN: ADR 0048's amendment of 2026-12-21)";

    /** The facts of the emulator's rows of Android 11, by behaviour; GapsToolsTest reads them again from the published runs. */
    static final Map<String, Map<String, String>> FACTS = facts();

    private static Map<String, Map<String, String>> facts() {
        Map<String, String> procNet = new LinkedHashMap<>();
        for (String file : List.of("tcp", "tcp6", "udp", "udp6", "unix", "route")) procNet.put(file, "refused EACCES");
        return Map.of("proc-net", procNet,
                "vpn-seen", Map.of("inside", "own-vpn=true listed=true tun=true", "left-out", "own-vpn=false listed=true tun=true",
                        "none", "own-vpn=false listed=false tun=false"),
                "loopback", Map.of("exchanged", "{v4=true, v6=true}", "tunnel", "false"));
    }

    /** The emulator's reference boots of one timing part: each boot's events and trials, the median of ask_us, the run. */
    static final class Baseline {
        final int[] events;
        final int[] trials;
        final double askMedian;
        final String run;

        Baseline(int[] events, int[] trials, double askMedian, String run) {
            this.events = events;
            this.trials = trials;
            this.askMedian = askMedian;
            this.run = run;
        }
    }

    private static final int[] TWENTY = {20, 20, 20, 20, 20};
    static final Map<String, Baseline> BASELINES = Map.of(
            "udp", new Baseline(new int[] {20, 19, 20, 19, 20}, TWENTY, 354, "runs/20261212T164653Z-short-lived-api30"),
            "tcp", new Baseline(new int[] {18, 20, 18, 20, 18}, TWENTY, 302, "runs/20261212T164653Z-short-lived-api30"),
            "resolver-opportunistic", new Baseline(TWENTY, TWENTY, 340.5, "runs/20261213T104038Z-carried-by-system-api30-resolver"));

    private GapsPhone() {}

    /** The behaviours M6 runs on a phone; of carried-by-system, the resolver's part alone. */
    static boolean serves(GapsRows.GapsRun run) {
        if (run.attended()) return GapsAttended.serves(run);
        String behaviour = run.fact("behaviour");
        if (behaviour.equals("loopback") && !run.fact("parts").equals("-")) return false;
        return List.of("proc-net", "vpn-seen", "loopback", "short-lived").contains(behaviour)
                || behaviour.equals("carried-by-system") && run.fact("parts").equals("resolver");
    }

    /** Refuses a session whose record does not show what a row of a phone rests on. */
    static void gate(GapsRows.GapsRun run) throws IOException {
        if (run.api() != API) throw new IllegalStateException("M6 registers a phone's facts for Android 11 (API 30) alone, not API " + run.fact("api"));
        if (run.facts.containsKey("network_apk_sha256")) {
            throw new IllegalStateException("a run on a phone names a build of Advanced: its only VPN is the reference observer (M6's pre-registration)");
        }
        if (run.counted() && run.facts.containsKey("test_emulator")) throw new IllegalStateException("a dry run on an emulator is never counted");
        boolean captured = Files.exists(run.dir.resolve("capture.txt"));
        if (run.noCapture() && captured) throw new IllegalStateException("run.txt says \"capture none\", and the session holds a capture.txt");
        if (!run.noCapture() && (run.counted() || !captured)) {
            throw new IllegalStateException("a run on a phone without \"capture none\" in run.txt: a phone gives no capture, and the row says so");
        }
        for (String fact : List.of("ended", "restored")) {
            if (!run.fact(fact).equals("yes")) throw new IllegalStateException("a session on a phone without \"" + fact + " yes\" in run.txt (" + run.fact(fact) + ")");
        }
        whole(run);
        if (run.facts.containsKey("attended") && !run.attended()) throw new IllegalStateException("run.txt says attended " + run.fact("attended") + ", not yes");
        if (run.observer().equals("none") != List.of("proc-net", "appops-closed", "indicators").contains(run.fact("behaviour")) || run.observer().equals("advanced")) {
            throw new IllegalStateException("a session on a phone observed by " + run.observer() + ": its only VPN is the reference observer");
        }
        if (run.observer().equals("none")) return;
        // The observer's tunnel is one and the same around each step: a tunnel that fell or started again voids the session.
        List<String> read = run.observedAfter("observer ");
        if (read.isEmpty()) throw new IllegalStateException("a session on a phone with no reading of its observer's tunnel around a step");
        Map<String, String> before = new TreeMap<>();
        for (String line : read) {
            Map<String, String> k = GapsRows.keys(line);
            String step = k.get("step");
            if (step == null || !"true".equals(k.get("running")) || !k.getOrDefault("since", "-").matches("[0-9]+")) {
                throw new IllegalStateException("the observer's tunnel was not up around a step: " + line);
            }
            if ("before".equals(k.get("at"))) before.put(step, k.get("since"));
            else if (!k.get("since").equals(before.remove(step)) || !"yes".equals(k.get("same"))) {
                throw new IllegalStateException("the observer's tunnel changed over the step " + step + ": the session is void");
            }
        }
        if (!before.isEmpty()) throw new IllegalStateException("no reading of the observer's tunnel after the step " + String.join(", ", before.keySet()));
    }

    /**
     * Refuses a session whose probe did not run its steps whole: a step that threw ends with "done" all the same, after an
     * "error", and one of a timing part then lacks trials, which would count as if it had been asked for fewer.
     */
    static void whole(GapsRows.GapsRun run) {
        String behaviour = run.fact("behaviour");
        for (String line : run.probe) {
            if (line.matches("\\S+ \\S+ error( .*)?") || line.startsWith("withheld:")) throw new IllegalStateException("a step of the probe ended in an error, or a line of it was withheld: " + line);
        }
        if (!GapsRows.timing(run)) return;
        int trials = Integer.parseInt(run.fact("trials"));
        for (String step : behaviour.equals("short-lived") ? List.of("udp-closed", "udp-open", "tcp-closed", "tcp-open") : List.of("resolve-opportunistic")) {
            List<String> said = run.probeLines(behaviour + " " + step).stream().filter(k -> k.containsKey("trial")).map(k -> k.get("trial")).toList();
            for (int i = 0; i < trials; i++) {
                if (Collections.frequency(said, Integer.toString(i)) != 1) {
                    throw new IllegalStateException("the step " + step + " has not each of its " + trials + " trials once: trial " + i + " has " + Collections.frequency(said, Integer.toString(i)));
                }
            }
            if (said.size() != trials) throw new IllegalStateException("the step " + step + " has " + said.size() + " trials, not " + trials);
        }
    }

    /** The registered facts a session's part differs in, each a trigger. */
    static List<String> differences(String behaviour, Map<String, String> part) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, String> e : FACTS.getOrDefault(behaviour, Map.of()).entrySet()) {
            String mine = String.valueOf(part.get("fact:" + e.getKey()));
            if (!mine.equals(e.getValue())) {
                out.add(behaviour + ": " + e.getKey() + " is \"" + mine + "\" on the phone, and \"" + e.getValue() + "\" on the emulator of the same version");
            }
        }
        return out;
    }

    /** Refuses a counted run with too few sessions or trials, or sessions too close together (M6's pre-registration, "Sessions"). */
    static void sessions(GapsRows.GapsRun top, List<GapsRows.GapsRun> sessions) {
        if (!top.counted()) return;
        if (top.attended()) {
            List<Long> begun = new ArrayList<>();
            List<Long> over = new ArrayList<>();
            for (int i = 0; i < sessions.size(); i++) {
                begun.add(seconds(sessions.get(i), "started", i));
                over.add(seconds(sessions.get(i), "finished", i));
            }
            GapsAttended.sessions(top, begun, over);
            return;
        }
        boolean timing = GapsRows.timing(top);
        int least = timing ? TIMING_SESSIONS : ONE_TRIAL_SESSIONS;
        if (sessions.size() < least) {
            throw new IllegalStateException("a counted row of " + top.fact("behaviour") + " needs " + least + " sessions (M6's pre-registration), and this run has " + sessions.size());
        }
        if (timing && sessions.size() * Integer.parseInt(top.fact("trials")) < TIMING_TRIALS) {
            throw new IllegalStateException("a timing row needs " + TIMING_TRIALS + " trials over its sessions (ADR 0048, decision 2)");
        }
        long first = 0;
        long last = 0;
        long ended = 0;
        for (int i = 0; i < sessions.size(); i++) {
            long started = seconds(sessions.get(i), "started", i);
            if (i == 0) first = started;
            else if (started - ended < GAP_S) throw new IllegalStateException("session " + (i + 1) + " started less than 10 minutes after the one before it ended");
            last = started;
            ended = seconds(sessions.get(i), "finished", i);
            if (ended < started) throw new IllegalStateException("session " + (i + 1) + " finished before it started");
        }
        if (timing && last - first < SPAN_S) {
            throw new IllegalStateException("a timing row's sessions span at least 6 hours from the first's start to the last's (M6's pre-registration)");
        }
    }

    private static long seconds(GapsRows.GapsRun session, String fact, int i) {
        String value = session.fact(fact);
        if (!value.matches("[0-9]{9,11}")) throw new IllegalStateException("session " + (i + 1) + " has no \"" + fact + "\" in seconds");
        return Long.parseLong(value);
    }

    /** The microseconds the observer's question took at each of a step's flows to the destination given. */
    static List<Integer> asked(List<String[]> flows, String protocol, String destination) {
        List<Integer> out = new ArrayList<>();
        for (String[] f : flows) {
            if (f.length < 4 || !f[0].equals(protocol) || !f[2].equals(destination)) continue;
            for (String word : f) if (word.matches("ask_us=[0-9]+")) out.add(Integer.parseInt(word.substring(7)));
        }
        return out;
    }

    static double median(List<Integer> values) {
        int[] sorted = values.stream().mapToInt(Integer::intValue).sorted().toArray();
        int half = sorted.length / 2;
        return sorted.length % 2 == 1 ? sorted[half] : (sorted[half - 1] + sorted[half]) / 2.0;
    }

    static String askedWords(List<Integer> values) {
        if (values.isEmpty()) return "; how long the observer's question took: not read";
        return String.format(Locale.ROOT, "; the observer's question took a median of %.0f microseconds (%d to %d)", median(values),
                values.stream().mapToInt(Integer::intValue).min().getAsInt(), values.stream().mapToInt(Integer::intValue).max().getAsInt());
    }

    /**
     * A timing part's rate beside the emulator's reference boots of the same version: the difference with its MOVER
     * interval, from each side's interval over its own clusters. It is reported, and judged by nobody here.
     */
    static String beside(String part, int[][] counts) {
        Baseline base = BASELINES.get(part);
        if (base == null) return "";
        int events = Arrays.stream(base.events).sum();
        int trials = Arrays.stream(base.trials).sum();
        String words = "; the emulator's reference boots of the same version: " + events + " of " + trials
                + String.format(Locale.ROOT, ", the question's median %.0f microseconds (%s)", base.askMedian, base.run);
        if (counts == null) return words;
        int mine = Arrays.stream(counts[0]).sum();
        int of = Arrays.stream(counts[1]).sum();
        double[] d = GapsWilson.mover(mine / (double) of, GapsWilson.cluster(counts[0], counts[1]), events / (double) trials,
                GapsWilson.cluster(base.events, base.trials));
        return words + String.format(Locale.ROOT, "; the difference of the two rates %.3f (95 %% interval %.3f to %.3f), reported and not judged",
                mine / (double) of - events / (double) trials, d[0], d[1]);
    }
}
