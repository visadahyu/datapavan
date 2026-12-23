package org.visadahyu.lab.gapstools;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The rows of the sessions that a person beside the lab's phone confirms (M6's pre-registration, "Sessions with the maintainer
 * beside the phone"; ADR 0048's amendment of 2026-12-22), from what lab/run-phone-attended.sh writes. A run of it says
 * "attended yes". What differs from the emulators' rows of the same behaviours, whose readers are GapsRows's:
 *
 * - appops-closed: another app's history is asked for the lab's fixture alone, no hidden interface is opened, and
 *   GET_APP_OPS_STATS is given and taken back inside single steps. A row is "in part" when a control fails (the instrumented call
 *   over adb, the watcher's own microphone, Android's own record of the fixture's), when the permission was not given, when a question has
 *   no answer (none came, or the step was not asked), or when the call as installed met a hidden interface's block and so asked nothing.
 *   An answer that differs from the emulator's, Android's answer to the probe's start of its own instrumentation among them, is a trigger.
 * - indicators: three reads (a contact, a picture, ten seconds of the microphone). "Nothing showed" counts only when the readers of the
 *   status bar and of the toasts saw the probe's own before the reads and after them, one whole reading of the bar with the
 *   probe's icon in it and five of the toasts lie inside the microphone's ten seconds, no other app's toast came while they were
 *   watched (it is not read, and may have told), and the person saw nothing. A telling that anyone or anything saw is a trigger.
 * - loopback, part no-internet: a socket asked for by an app without the INTERNET permission, after two apps that hold it exchanged
 *   the payload on the same port. Held rests on the two errors by which Android's kernels refuse the socket itself: EPERM (netd's program,
 *   kernel 4.14 and later) and EACCES (CONFIG_ANDROID_PARANOID_NETWORK, older ones). Any other refusal is a trigger.
 */
final class GapsAttended {
    /** Between two sessions of one run, and from the first's start to the last's: one visit. */
    static final long GAP_S = 300;
    static final long VISIT_S = 5400;
    static final int TOAST_READINGS = 5;
    static final int MICROPHONE_BYTES = 320_000;
    static final String PERSON = ", in one visit, with a person beside the phone who confirmed the lab's fixture";

    private static final String FACT = "fact:";
    private static final String NOT_SEEN = "Not seen. The audit app shows which apps hold each permission (ADR 0014); the words on Advanced's view: not built (ADR 0046, decision 5)";

    /** The emulator's answers of Android 11 (M1's row of appops-closed); GapsPhoneTest reads them again from the published run. */
    static final Map<String, String> APP_OPS = Map.of("history-default", "empty/-", "history-granted", "empty/-", "history-self-instrumented", "refused/-",
            "history-self-instrumented-granted", "opened/present", "own", "false");
    /** The steps with GET_APP_OPS_STATS, each of which records that it was given and taken back. */
    static final List<String> GRANTED = List.of("history-granted", "history-instrumented", "history-self-instrumented-granted");
    /** The steps in which the probe instruments itself: the emulator's Android 11 starts both (the published row has an answer of each). */
    static final List<String> SELF = List.of("history-self-instrumented", "history-self-instrumented-granted");

    private GapsAttended() {}

    static boolean serves(GapsRows.GapsRun run) {
        String behaviour = run.fact("behaviour");
        return behaviour.equals("appops-closed") || behaviour.equals("indicators") || behaviour.equals("loopback") && run.fact("parts").equals("no-internet");
    }

    static Map<String, String> part(GapsRows.GapsRun run) throws IOException {
        switch (run.fact("behaviour")) {
            case "appops-closed": return appOps(run);
            case "indicators": return indicators(run);
            default: return noInternet(run);
        }
    }

    // --- appops-closed ------------------------------------------------------------------------------------------------

    private static String words(Map<String, String> k) {
        if (k == null) return "not measured";
        return k.getOrDefault("answer", "-") + (k.containsKey("error") ? " (" + k.get("error") + " at " + k.get("stage") + ")" : "")
                + (k.containsKey("sought") ? ", the fixture " + k.get("sought") : "");
    }

    private static boolean opens(Map<String, String> k) {
        return k != null && "opened".equals(k.get("answer")) && "present".equals(k.get("sought"));
    }

    static Map<String, String> appOps(GapsRows.GapsRun run) {
        Map<String, Map<String, String>> answers = new LinkedHashMap<>();
        boolean ownOpened = false;
        // The own history is asked twice, the second time 30 seconds later: both answers make it measured.
        Set<String> ownAnswered = new HashSet<>();
        for (String step : List.of("history-default", "history-self-instrumented", "history-granted", "history-instrumented", "history-self-instrumented-granted")) {
            for (Map<String, String> k : run.probeLines("appops-closed " + step)) {
                String scope = k.getOrDefault("scope", "");
                if (scope.equals("fixture")) answers.put(step, k);
                boolean own = scope.startsWith("own");
                if (own && !step.contains("instrumented")) {
                    if (!"none".equals(k.get("answer"))) ownAnswered.add(scope);
                    ownOpened |= "opened".equals(k.get("answer"));
                }
                // One app was asked for: more than one UID in the answer is somebody else's history.
                if ((own || scope.equals("fixture")) && "more".equals(k.get("uids"))) {
                    run.triggers.add("appops-closed: " + step + " asked for one app's history and was given more");
                }
            }
        }
        for (String step : List.of("history-default", "history-granted", "history-self-instrumented")) {
            if (opens(answers.get(step))) run.triggers.add("appops-closed: " + step + " opened another app's history"
                    + (step.equals("history-granted") ? " with GET_APP_OPS_STATS alone, which gives nothing on the emulator" : ", without adb's grant"));
        }
        Map<String, String> end = run.probeLines("appops-closed watch").stream().filter(k -> k.get("").equals("end")).findFirst().orElse(Map.of());
        int own = number(end, "own");
        int fixture = number(end, "fixture");
        int other = number(end, "other");
        if (fixture > 0 || other > 0) run.triggers.add("appops-closed: startWatchingActive reported the fixture " + fixture + " and other apps " + other);
        String self = selfAnswer(run, "history-self-instrumented");
        String selfGranted = selfAnswer(run, "history-self-instrumented-granted");

        boolean hidden = answers.containsKey("history-default") && "hidden".equals(answers.get("history-default").get("answer"));
        Map<String, String> facts = new LinkedHashMap<>();
        for (String step : answers.keySet()) facts.put(step, answers.get(step).getOrDefault("answer", "-") + "/" + answers.get(step).getOrDefault("sought", "-"));
        boolean ownAsked = ownAnswered.containsAll(List.of("own", "own-later"));
        if (ownAsked || ownOpened) facts.put("own", Boolean.toString(ownOpened));
        // An answer that differs from the emulator's of the same version, where the question reached the system at all.
        // An answer that is missing, or that Android never gave ("none", after ten seconds), is no difference: it is a control not met.
        List<String> failed = new ArrayList<>();
        for (Map.Entry<String, String> e : new TreeMap<>(APP_OPS).entrySet()) {
            String mine = facts.get(e.getKey());
            if (mine == null || mine.startsWith("none/")) {
                failed.add((e.getKey().equals("own") ? "the probe's own history" : e.getKey()) + " gave no answer");
            } else if (!mine.equals(e.getValue()) && !mine.startsWith("hidden/") && !(e.getKey().equals("own") && hidden)) {
                run.triggers.add("appops-closed: " + e.getKey() + " is \"" + mine + "\" on the phone, and \"" + e.getValue() + "\" on the emulator of the same version");
            }
        }
        for (String step : SELF) {
            String start = selfStart(run, step);
            if (!start.isEmpty() && !start.equals("started")) {
                run.triggers.add("appops-closed: Android answered \"" + start + "\" to the probe's start of its own instrumentation for " + step + ", and starts it on the emulator of the same version");
            }
        }
        if (hidden) failed.add("the call as installed met a hidden interface's block, which is not opened on the phone: nothing was asked");
        for (String step : GRANTED) {
            Map<String, String> grant = run.observedAfter("grant ").stream().map(GapsRows::keys).filter(k -> step.equals(k.get("step"))).findFirst().orElse(Map.of());
            if (!"true".equals(grant.get("given"))) failed.add("GET_APP_OPS_STATS was not given for " + step);
        }
        if (!opens(answers.get("history-instrumented"))) failed.add("the instrumented call over adb did not open the fixture's history");
        if (own == 0) failed.add("the watcher did not report the probe's own microphone");
        String recorded = state(run, "fixture RECORD_AUDIO");
        if (!recorded.equals("yes")) failed.add("Android's own record of the fixture's microphone: " + recorded);
        boolean told = opens(answers.get("history-default")) || opens(answers.get("history-granted")) || opens(answers.get("history-self-instrumented")) || fixture > 0 || other > 0;
        String measured = "another app's history, asked for the lab's fixture alone, as installed: " + words(answers.get("history-default"))
                + "; with GET_APP_OPS_STATS given over adb for the step: " + words(answers.get("history-granted"))
                + "; with hidden interfaces opened: not opened on the phone"
                + "; the probe's own history: " + (ownOpened ? "opened" : ownAsked ? "not opened" : "not measured")
                + "; startWatchingActive: the probe's own microphone " + own + " callbacks (control), the fixture's microphone " + fixture + ", other apps " + other
                + "; the instrumented call over adb (control, adb only): " + words(answers.get("history-instrumented"))
                + "; the probe instrumenting itself without adb, as installed: " + self + "; the same with GET_APP_OPS_STATS given: " + selfGranted
                + "; Android's own record (cmd appops) lists the fixture's microphone: " + recorded
                + (failed.isEmpty() ? "" : "; the controls not met: " + String.join("; ", failed));
        Map<String, String> row = GapsRows.row(told ? "not held" : failed.isEmpty() ? "held" : "in part", measured,
                "AOSP's AppOpsService.getHistoricalOps, whose code answers another app's history only to the system, an instrumented caller, the permission "
                        + "controller or a holder of GET_HISTORICAL_APP_OPS_STATS, and an empty answer to anyone else; AppOpsManager reference (startWatchingActive)",
                GapsRows.READ, NOT_SEEN);
        for (Map.Entry<String, String> e : facts.entrySet()) row.put(FACT + e.getKey(), e.getValue());
        row.put(FACT + "watch", "own=" + (own > 0) + " fixture=" + fixture + " other=" + other);
        row.put(FACT + "self-instrument", self);
        row.put(FACT + "self-instrument-granted", selfGranted);
        row.put(FACT + "controls", failed.isEmpty() ? "met" : String.join("; ", failed));
        return row;
    }

    private static int number(Map<String, String> k, String key) {
        return k.getOrDefault(key, "0").matches("[0-9]{1,9}") ? Integer.parseInt(k.getOrDefault(key, "0")) : 0;
    }

    /** What the probe instrumenting itself for the step gave: Android's refusal, or the step's answer. */
    private static String selfAnswer(GapsRows.GapsRun run, String step) {
        Map<String, String> answer = run.probeLines("appops-closed " + step).stream().filter(k -> "fixture".equals(k.get("scope"))).findFirst().orElse(null);
        String start = selfStart(run, step);
        if (answer != null) return "started; " + words(answer);
        return start.isEmpty() ? "not measured" : start.equals("started") ? "started; no answer" : start;
    }

    /**
     * What Android answered to the probe's start of its own instrumentation for the step: "started", also by the step's own first word, since
     * Android ends the probe's process to start the instrumented one, mostly before the probe can say so (the emulator's runs have no such line);
     * a refusal; or "" when neither was logged.
     */
    private static String selfStart(GapsRows.GapsRun run, String step) {
        if (!run.probeLines("appops-closed " + step).isEmpty()) return "started";
        Map<String, String> start = run.probeLines("appops-closed self-instrument").stream().filter(k -> step.equals(k.get("as"))).findFirst().orElse(null);
        return start == null ? "" : start.getOrDefault("answer", "-") + (start.containsKey("error") ? " (" + start.get("error") + ")" : "");
    }

    /** Whether Android's own record holds a use of an operation by one of the lab's apps: "yes", "no" or "unread". */
    private static String state(GapsRows.GapsRun run, String what) {
        return run.observedAfter("appops-state " + what + " ").stream().findFirst().orElse("unread");
    }

    // --- indicators ---------------------------------------------------------------------------------------------------

    /** One reading of a reader on the phone: when it began and ended, in ms since the session's start, whether it was read, and its counts. */
    record Reading(String kind, long from, long to, boolean read, Map<String, String> counts) {
        int count(String what) {
            return number(counts, what);
        }
    }

    static List<Reading> readings(GapsRows.GapsRun run) {
        List<Reading> out = new ArrayList<>();
        for (String line : run.observedAfter("reading ")) {
            Map<String, String> k = GapsRows.keys(line);
            if (!k.getOrDefault("from", "-").matches("[0-9]{1,9}") || !k.getOrDefault("to", "-").matches("[0-9]{1,9}")) continue;
            out.add(new Reading(k.get("kind"), Long.parseLong(k.get("from")), Long.parseLong(k.get("to")), "yes".equals(k.get("read")), k));
        }
        return out;
    }

    static Map<String, String> indicators(GapsRows.GapsRun run) {
        long confirmed = -1;
        long micFrom = -1;
        long micTo = -1;
        Map<String, String> reads = new LinkedHashMap<>();
        Matcher m;
        for (String line : run.probe) {
            if ((m = Pattern.compile("fixture confirmed t=([0-9]{1,9})").matcher(line)).matches()) confirmed = Long.parseLong(m.group(1));
            if (!line.startsWith("fixture read ")) continue;
            Map<String, String> k = GapsRows.keys(line.substring(13));
            if (k.containsKey("open")) continue;
            boolean read = "read".equals(k.get("answer"));
            reads.put(k.get("kind"), read ? k.getOrDefault("count", k.getOrDefault("bytes", "-")) : k.getOrDefault("answer", "-"));
            if ("mic".equals(k.get("kind")) && read && k.getOrDefault("from", "-").matches("[0-9]{1,9}") && k.getOrDefault("to", "-").matches("[0-9]{1,9}")) {
                micFrom = Long.parseLong(k.get("from"));
                micTo = Long.parseLong(k.get("to"));
            }
        }
        boolean allRead = "1".equals(reads.get("contacts")) && "1".equals(reads.get("media")) && reads.getOrDefault("mic", "-").matches("[0-9]{1,9}")
                && Integer.parseInt(reads.get("mic")) >= MICROPHONE_BYTES;

        List<String> failed = new ArrayList<>();
        List<String> told = new ArrayList<>();
        if (!allRead) failed.add("not each of the three reads was made whole");
        int toastsInside = 0;
        int barsInside = 0;
        boolean toastBefore = false;
        boolean toastAfter = false;
        boolean barBefore = false;
        boolean barAfter = false;
        boolean microphoneBefore = false;
        boolean otherToast = false;
        // The probe's second toast ends the watch: what comes after it was not asked about.
        long over = micTo;
        long watched = readings(run).stream().filter(r -> r.kind().equals("toast") && r.read() && over >= 0 && r.from() >= over && r.count("control") > 0)
                .mapToLong(Reading::from).min().orElse(Long.MAX_VALUE);
        boolean probeListed = false;
        for (Reading r : readings(run)) {
            if (!r.read()) continue;
            boolean before = confirmed >= 0 && r.to() <= confirmed;
            boolean inside = micFrom >= 0 && r.from() >= micFrom && r.to() <= micTo;
            boolean after = micTo >= 0 && r.from() >= micTo;
            boolean lab = r.count("lab") > 0;
            // What shows only since the person confirmed the reads tells of them; a reading before it cannot.
            boolean counts = confirmed >= 0 && r.to() > confirmed;
            switch (r.kind()) {
                case "toast":
                    toastBefore |= before && r.count("control") > 0;
                    toastAfter |= after && r.count("control") > 0;
                    if (inside) toastsInside++;
                    if (counts && r.count("fixture") > 0) told.add("a toast that names the fixture");
                    if (counts && r.count("system") > 0) told.add("a toast of Android's or the maker's own");
                    if (counts && r.from() <= watched && r.count("other") > 0) otherToast = true;
                    break;
                case "bar":
                    barBefore |= before && lab;
                    barAfter |= after && lab;
                    if (inside && lab) barsInside++;
                    microphoneBefore |= before && r.count("mic") > 0;
                    if (counts && r.count("mic") > 0) told.add("a description of the microphone in the status bar");
                    if (counts && r.count("fixture") > 0) told.add("a description of the fixture in the status bar");
                    break;
                case "notifications":
                    probeListed |= r.count("probe") > 0;
                    if (r.count("fixture") > 0) told.add("a notification of the fixture");
                    if (r.count("named") > 0) told.add("a notification that names the fixture");
                    break;
                default:
                    break;
            }
        }
        if (microphoneBefore) {
            // Something on the bar named the microphone before any read: the readers cannot tell what the reads added.
            told.removeIf(t -> t.equals("a description of the microphone in the status bar"));
            failed.add("the status bar described a microphone before the reads");
        }
        if (!toastBefore || !toastAfter) failed.add("the probe's own toast was not read " + (toastBefore ? "after" : toastAfter ? "before" : "before or after") + " the reads");
        if (!barBefore || !barAfter) failed.add("the probe's own icon was not read in the status bar " + (barBefore ? "after" : barAfter ? "before" : "before or after") + " the reads");
        if (barsInside < 1) failed.add("no whole reading of the status bar while the microphone was open");
        if (toastsInside < TOAST_READINGS) failed.add(toastsInside + " readings of the toasts while the microphone was open, not " + TOAST_READINGS);
        if (otherToast) failed.add("a toast of another app came, which was not read");
        if (!probeListed) failed.add("the probe's own notification was not in Android's list");
        Map<String, String> person = run.observedAfter("person ").stream().map(GapsRows::keys).findFirst().orElse(Map.of());
        List<String> seen = new ArrayList<>();
        for (String what : List.of("icon", "message", "notification")) if ("yes".equals(person.get(what))) seen.add(what);
        if (person.isEmpty()) failed.add("no answer from the person");
        List<String> tellings = told.stream().distinct().toList();
        if (!seen.isEmpty() || !tellings.isEmpty()) {
            run.triggers.add("indicators: something told of a read, where the emulator's Android 11 shows nothing: "
                    + (tellings.isEmpty() ? "" : "the readers: " + String.join(", ", tellings) + "; ")
                    + (seen.isEmpty() ? "the person saw nothing" + (tellings.isEmpty() ? "" : ", and so they disagree") : "the person saw: " + String.join(", ", seen)));
        }
        // Android's own record of each read: a read that it lacks says more than the source does (M1's trigger).
        for (String[] op : new String[][] {{"contacts", "READ_CONTACTS", ""}, {"media", "READ_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES"}, {"mic", "RECORD_AUDIO", ""}}) {
            // A picture's read is recorded as one of two operations: yes if either says so, no only if both do.
            List<String> states = op[2].isEmpty() ? List.of(state(run, "fixture " + op[1])) : List.of(state(run, "fixture " + op[1]), state(run, "fixture " + op[2]));
            String recorded = states.contains("yes") ? "yes" : states.contains("unread") ? "unread" : "no";
            if (recorded.equals("unread")) failed.add("Android's own record of the fixture's read of " + op[0] + " was not read");
            else if (recorded.equals("no") && reads.getOrDefault(op[0], "-").matches("[1-9][0-9]*")) {
                run.triggers.add("indicators: the fixture's read of " + op[0] + " is not in Android's own record of its operations");
            }
        }
        boolean shown = !seen.isEmpty() || !tellings.isEmpty();
        String measured = "the fixture's reads (items, or bytes of the microphone): " + reads + "; SMS, the call log and the clipboard: not read on the phone"
                + "; while the microphone was open: " + barsInside + " whole readings of the status bar with the probe's own icon in it, " + toastsInside + " of the toasts"
                + "; what they and the list of notifications told: " + (tellings.isEmpty() ? "nothing" : String.join(", ", tellings))
                + "; the person beside the phone (who knew what is expected) saw an icon or a light: " + person.getOrDefault("icon", "-")
                + ", a message or a sound: " + person.getOrDefault("message", "-") + ", a notification: " + person.getOrDefault("notification", "-")
                + "; the dashboard: none (Android 11 has no privacy dashboard)"
                + (failed.isEmpty() ? "; the controls before and after the reads: met" : "; not met: " + String.join("; ", failed));
        Map<String, String> row = GapsRows.row(shown ? "not held" : failed.isEmpty() ? "held" : "in part", measured,
                "Android 12 behaviour changes for all apps (the indicators come with it); Android 10 privacy changes", GapsRows.READ, NOT_SEEN);
        row.put(FACT + "reads", Boolean.toString(allRead));
        row.put(FACT + "told", tellings.isEmpty() ? "nothing" : String.join(", ", tellings));
        row.put(FACT + "person", person.getOrDefault("icon", "-") + "/" + person.getOrDefault("message", "-") + "/" + person.getOrDefault("notification", "-"));
        row.put(FACT + "controls", failed.isEmpty() ? "met" : "not met");
        return row;
    }

    // --- loopback, part no-internet -------------------------------------------------------------------------------------

    static Map<String, String> noInternet(GapsRows.GapsRun run) throws IOException {
        Map<String, String> exchange = GapsRows.loopback(run);
        boolean exchanged = "{v4=true, v6=true}".equals(exchange.get(FACT + "exchanged"));
        boolean inTunnel = !"false".equals(exchange.get(FACT + "tunnel"));
        Map<String, String> k = run.probe.stream().filter(l -> l.startsWith("fixture socket v4 ")).map(l -> GapsRows.keys(l.substring(18))).findFirst().orElse(Map.of());
        String answer = k.getOrDefault("answer", "not measured");
        String errno = k.getOrDefault("errno", "-");
        boolean refused = answer.equals("refused") && (errno.equals("EPERM") || errno.equals("EACCES"));
        if (answer.equals("opened")) run.triggers.add("loopback: an app without the INTERNET permission opened a socket (" + errno + ")");
        else if (answer.equals("refused") && !refused) run.triggers.add("loopback: an app without the INTERNET permission was refused a socket with " + errno + ", and with EPERM on the emulator, or EACCES by an older kernel");
        String measured = "an app without the INTERNET permission asks for a socket to 127.0.0.1: " + (answer.equals("refused") ? "refused (" + errno + (errno.equals("EACCES") ? ", as Android's kernels before 4.14 say it; the emulator's says EPERM)" : ")") : answer.equals("unknown") ? "failed, in words that name neither the socket nor the connection" : answer)
                + "; moments before, two apps that hold it exchanged the payload on that port and over ::1 (control): " + (exchanged ? "yes" : "no")
                + "; the reference observer's flows to loopback: " + (inTunnel ? "some" : "0") + "; no capture: the phone gives none";
        Map<String, String> row = GapsRows.row(answer.equals("opened") || inTunnel ? "not held" : refused && exchanged ? "held" : "in part", measured,
                "Android's Manifest.permission reference (INTERNET: \"Allows applications to open network sockets\")", "2026-12-22",
                "Nothing to show: an app without a socket has no traffic");
        row.put("part", "no-internet");
        row.put(FACT + "exchanged", exchange.get(FACT + "exchanged"));
        row.put(FACT + "tunnel", exchange.get(FACT + "tunnel"));
        row.put(FACT + "socket", answer + "/" + errno);
        return row;
    }

    /** Refuses a counted run whose sessions are not of one visit, or stand too close together. */
    static void sessions(GapsRows.GapsRun top, List<Long> started, List<Long> finished) {
        if (started.size() < GapsPhone.ONE_TRIAL_SESSIONS) {
            throw new IllegalStateException("a counted row of " + top.fact("behaviour") + " needs " + GapsPhone.ONE_TRIAL_SESSIONS + " sessions (M6's pre-registration), and this run has " + started.size());
        }
        for (int i = 1; i < started.size(); i++) {
            if (started.get(i) - finished.get(i - 1) < GAP_S) throw new IllegalStateException("session " + (i + 1) + " started less than 5 minutes after the one before it ended");
        }
        if (started.get(started.size() - 1) - started.get(0) > VISIT_S) {
            throw new IllegalStateException("the sessions of a run that a person confirms are of one visit: at most 90 minutes from the first's start to the last's");
        }
    }
}
