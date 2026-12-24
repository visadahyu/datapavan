package org.visadahyu.lab.gapstools;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;

/** The unit tests of the sessions that a person confirms (GapsAttended), shaped as lab/run-phone-attended.sh writes them; GapsToolsTest runs them. */
final class GapsAttendedTest {
    private static final String IDENTITY = "maker samsung\nmaker_version One UI 3.1\nfingerprint samsung/lab/lab:11/RP1A.200720.012/X1:user/release-keys\n"
            + "security_patch 2023-03-01\nplay_update 2023-01\nresolver none\n";
    private static final String UIDS = "package:org.visadahyu.lab.gapsfixture uid:10313\npackage:org.visadahyu.lab.gapsprobe uid:10310\n";
    private static final long START = 1_797_900_000L;

    private GapsAttendedTest() {}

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

    private static Map<String, String> row(Path dir) throws Exception {
        List<List<String>> rows = GapsRows.rows(dir);
        equal(1, rows.size());
        Map<String, String> out = new HashMap<>();
        for (int i = 0; i < rows.get(0).size(); i++) out.put(GapsCsv.COLUMNS.get(i), rows.get(0).get(i));
        return out;
    }

    /** A run of two sessions 10 minutes apart, both of the files given, with the text replaced in the second one's. */
    private static Path run(String behaviour, Map<String, String> files, String... change) throws Exception {
        Path top = Files.createTempDirectory("gaps-attended");
        boolean loopback = behaviour.equals("loopback");
        String head = "behaviour " + behaviour + "\nandroid 11\napi 30\ndate 2026-12-23T10:00:00Z\nprobe_commit 0123456789ab\ntools_sha256 " + "ee".repeat(32)
                + "\npurpose m6\ntrials 1\ndevice SM-A405FN\nattended yes\n" + (loopback ? "parts no-internet\n" : "");
        String who = loopback ? "reference" : "none";
        Files.writeString(top.resolve("run.txt"), head + "sessions 2\nobservers " + who + "," + who + "\nrun runs/test\n");
        for (int i = 0; i < 2; i++) {
            Path dir = Files.createDirectories(top.resolve("session-" + (i + 1)));
            long started = START + i * 720L;
            Files.writeString(dir.resolve("run.txt"), head + "session " + (i + 1) + "/2\n" + (loopback ? "observer reference\n" : "")
                    + "capture none\nstarted " + started + "\nrun runs/test/session-" + (i + 1) + "\nended yes\nrestored yes\nfinished " + (started + 120) + "\n");
            Files.writeString(dir.resolve("image.txt"), IDENTITY);
            Files.writeString(dir.resolve("uids.txt"), UIDS);
            for (Map.Entry<String, String> file : files.entrySet()) {
                String text = file.getValue();
                if (i == 1) {
                    for (int c = 0; c < change.length; c += 3) {
                        if (!change[c].equals(file.getKey())) continue;
                        check(text.contains(change[c + 1]), "nothing to change: " + change[c + 1] + " in " + file.getKey());
                        text = text.replace(change[c + 1], change[c + 2]);
                    }
                }
                Files.writeString(dir.resolve(file.getKey()), text);
            }
        }
        return top;
    }

    private static Path edit(Path top, String file, String from, String to) throws Exception {
        String text = Files.readString(top.resolve(file));
        check(text.contains(from), "nothing to edit: " + from + " in " + file);
        Files.writeString(top.resolve(file), text.replace(from, to));
        return top;
    }

    private static Map<String, String> appOps() {
        String asked = "";
        for (String step : List.of("history-default", "history-granted")) {
            asked += "appops-closed " + step + " scope=fixture answer=empty stage=result\n"
                    + (step.equals("history-default") ? "appops-closed history-default scope=own answer=empty stage=result\nappops-closed history-default scope=own-later answer=empty stage=result\n" : "") + "appops-closed " + step + " done\n";
        }
        String opened = "answer=opened uids=1 sought=present\n";
        return new TreeMap<>(Map.of("probe.log", "appops-closed watch done\nappops-closed watch ready\nfixture waiting confirm\nfixture confirmed t=9000\n"
                + "fixture read kind=mic open=yes t=9100\nfixture read kind=mic answer=read bytes=32000 from=9100 to=10110\nfixture done\n"
                + "appops-closed watch callback op=android:record_audio who=own active=true\nappops-closed watch callback op=android:record_audio who=own active=false\n"
                + "appops-closed self-mic recorded bytes=32000\nappops-closed self-mic done\nappops-closed watch end own=2 fixture=0 other=0\nappops-closed watch done\n" + asked
                + "appops-closed history-self-instrumented instrumented uid=10310\n"
                + "appops-closed history-self-instrumented scope=fixture answer=refused stage=call error=SecurityException\n"
                + "appops-closed history-self-instrumented scope=own answer=refused stage=call error=SecurityException\nappops-closed history-self-instrumented done\n"
                + "appops-closed history-instrumented scope=fixture " + opened + "appops-closed history-instrumented done\n"
                + "appops-closed history-self-instrumented-granted scope=fixture " + opened
                + "appops-closed history-self-instrumented-granted done\n",
                "observed.txt", "appops-state fixture RECORD_AUDIO yes\nappops-state probe RECORD_AUDIO yes\ngrant step=history-granted given=true after=false\n"
                        + "grant step=history-instrumented given=true after=false\ngrant step=history-self-instrumented-granted given=true after=false\n"));
    }

    static void testAttendedAppOpsHeld() throws Exception {
        Map<String, String> row = row(run("appops-closed", appOps()));
        equal("held", row.get("result"));
        equal("-", row.get("part"));
        equal("-", row.get("capture_sha256"));
        String m = row.get("measured");
        check(m.startsWith("another app's history, asked for the lab's fixture alone, as installed: empty; with GET_APP_OPS_STATS given over adb for the step: empty; "
                + "with hidden interfaces opened: not opened on the phone; the probe's own history: not opened; "), m);
        check(m.contains("the instrumented call over adb (control, adb only): opened, the fixture present; the probe instrumenting itself without adb, as installed: "
                + "started; refused (SecurityException at call); the same with GET_APP_OPS_STATS given: started; opened, the fixture present; "), m);
        check(m.endsWith("; 2 sessions of one phone, not restarted between them, in one visit, with a person beside the phone who confirmed the lab's fixture; no capture: the phone gives none"), m);
        equal("1 none held; 2 none held", row.get("boots"));
    }

    static void testAttendedAppOpsTriggers() throws Exception {
        String log = "probe.log";
        for (String step : List.of("history-default", "history-granted")) {
            trigger(run("appops-closed", appOps(), log, step + " scope=fixture answer=empty stage=result", step + " scope=fixture answer=opened uids=1 sought=present"),
                    step + " opened another app's history");
        }
        trigger(run("appops-closed", appOps(), log, "scope=fixture answer=refused stage=call error=SecurityException", "scope=fixture answer=opened uids=1 sought=present"),
                "history-self-instrumented opened another app's history, without adb's grant");
        trigger(run("appops-closed", appOps(), log, "own=2 fixture=0 other=0", "own=2 fixture=1 other=0"), "reported the fixture 1");
        trigger(run("appops-closed", appOps(), log, "own=2 fixture=0 other=0", "own=2 fixture=0 other=3"), "other apps 3");
        trigger(run("appops-closed", appOps(), log, "history-instrumented scope=fixture answer=opened uids=1", "history-instrumented scope=fixture answer=opened uids=more"),
                "asked for one app's history and was given more");
        trigger(run("appops-closed", appOps(), log, "history-granted scope=fixture answer=empty stage=result", "history-granted scope=fixture answer=refused stage=call error=SecurityException"),
                "history-granted is \"refused/-\" on the phone, and \"empty/-\" on the emulator");
        // Android does not let the probe instrument itself, where the emulator's Android 11 does: its answer to the start is one too.
        for (String step : List.of("history-self-instrumented", "history-self-instrumented-granted")) {
            for (String answer : List.of("refused error=SecurityException", "failed")) {
                trigger(run("appops-closed", without(log, "appops-closed " + step + " "), log, "appops-closed history-instrumented done\n",
                        "appops-closed history-instrumented done\nappops-closed self-instrument as=" + step + " answer=" + answer + "\n"),
                        "Android answered \"" + answer.replace(" error=SecurityException", " (SecurityException)") + "\" to the probe's start of its own instrumentation for " + step);
            }
        }
        trigger(run("appops-closed", appOps(), log, "history-default scope=own-later answer=empty stage=result", "history-default scope=own-later answer=opened uids=1 sought=present"),
                "own is \"true\" on the phone, and \"false\" on the emulator");
    }

    /** The files of appops-closed without the lines of the first one that begin with the text. */
    private static Map<String, String> without(String file, String begins) {
        Map<String, String> files = appOps();
        String text = files.get(file);
        String kept = text.lines().filter(l -> !l.startsWith(begins)).map(l -> l + "\n").collect(java.util.stream.Collectors.joining());
        check(!kept.equals(text), "no line begins with " + begins);
        files.put(file, kept);
        return files;
    }

    // What a failed control makes: "in part", with the control named, and no trigger.
    static void testAttendedAppOpsControls() throws Exception {
        String[][] changes = {
            {"probe.log", "history-instrumented scope=fixture answer=opened uids=1 sought=present", "history-instrumented scope=fixture answer=empty stage=result", "the instrumented call over adb did not open"},
            {"probe.log", "own=2 fixture=0 other=0", "own=0 fixture=0 other=0", "the watcher did not report the probe's own microphone"},
            {"observed.txt", "fixture RECORD_AUDIO yes", "fixture RECORD_AUDIO unread", "Android's own record of the fixture's microphone: unread"},
            {"observed.txt", "grant step=history-granted given=true", "grant step=history-granted given=unread", "GET_APP_OPS_STATS was not given for history-granted"},
            // Nobody answered in ten seconds, on a phone under load: nothing was read, which is no difference.
            {"probe.log", "history-default scope=fixture answer=empty stage=result", "history-default scope=fixture answer=none stage=wait", "history-default gave no answer"},
            {"probe.log", "history-granted scope=fixture answer=empty stage=result", "history-granted scope=fixture answer=none stage=wait", "history-granted gave no answer"},
            {"probe.log", "history-self-instrumented-granted scope=fixture answer=opened uids=1 sought=present", "history-self-instrumented-granted scope=fixture answer=none stage=wait",
                "history-self-instrumented-granted gave no answer"},
            {"probe.log", "history-default scope=own answer=empty stage=result", "history-default scope=own answer=none stage=wait", "the probe's own history gave no answer"},
            // A step that was not asked, or logged nothing.
            {"probe.log", "appops-closed history-default scope=own-later answer=empty stage=result\n", "", "the probe's own history gave no answer"},
            {"probe.log", "appops-closed history-self-instrumented scope=fixture answer=refused stage=call error=SecurityException\n", "", "history-self-instrumented gave no answer"},
            {"probe.log", "appops-closed history-self-instrumented-granted scope=fixture answer=opened uids=1 sought=present\nappops-closed history-self-instrumented-granted done\n", "",
                "history-self-instrumented-granted gave no answer"},
        };
        for (String[] c : changes) {
            Path run = run("appops-closed", appOps(), c[0], c[1], c[2]);
            Map<String, String> alone = GapsRows.parts(new GapsRows.GapsRun(run.resolve("session-2"))).get(0);
            equal("in part", alone.get("result"));
            check(alone.get("measured").contains(c[3]), alone.get("measured"));
            // One session of two: the run's row is in part, and says that the sessions disagree.
            equal("in part", row(run).get("result"));
        }
        // The call as installed met a hidden interface's block: nothing was asked, which is no answer and no trigger.
        Map<String, String> hidden = appOps();
        hidden.put("probe.log", hidden.get("probe.log").replaceAll("history-default scope=(\\S+) answer=empty stage=result", "history-default scope=$1 answer=hidden stage=method error=NoSuchMethodException"));
        Map<String, String> row = row(run("appops-closed", hidden));
        equal("in part", row.get("result"));
        check(row.get("measured").contains("met a hidden interface's block"), row.get("measured"));
    }

    private static final String READS = "indicators control-before toast=shown\nindicators control-before done\nfixture waiting confirm\nfixture confirmed t=30000\n"
            + "fixture read kind=contacts answer=read count=1 t=30010\nfixture read kind=media answer=read count=1 t=30030\nfixture read kind=mic open=yes t=30100\n"
            + "fixture read kind=mic answer=read bytes=320000 from=30100 to=40200\nfixture done\nindicators control-after toast=shown\nindicators control-after done\n"
            + "indicators control-end notification=cancelled\nindicators control-end done\n";

    private static String toast(int n, long from, String counts) {
        return "reading kind=toast n=" + n + " from=" + from + " to=" + (from + 300) + " read=yes " + counts + "\n";
    }

    private static String bar(int n, long from, long to, String counts) {
        return "reading kind=bar n=" + n + " from=" + from + " to=" + to + " read=yes " + counts + "\n";
    }

    private static Map<String, String> indicators() {
        StringBuilder seen = new StringBuilder("seeded contact=one picture=one\n");
        // Of another app's toast nothing is said before the person's tap.
        seen.append(toast(1, 10_000, "control=1 fixture=0 system=- other=-"));
        for (int i = 0; i < 12; i++) seen.append(toast(2 + i, 30_200 + i * 800, "control=0 fixture=0 system=0 other=0"));
        seen.append(toast(14, 43_000, "control=1 fixture=0 system=0 other=0"));
        seen.append(bar(1, 11_000, 13_500, "lab=1 mic=0 fixture=0")).append(bar(2, 31_000, 34_000, "lab=1 mic=0 fixture=0")).append(bar(3, 34_100, 37_000, "lab=1 mic=0 fixture=0"))
                .append(bar(4, 39_000, 42_500, "lab=1 mic=0 fixture=0")).append(bar(5, 44_000, 46_000, "lab=1 mic=0 fixture=0"));
        seen.append("reading kind=notifications n=1 from=47000 to=47500 read=yes probe=1 fixture=0 named=0\n");
        seen.append("appops-state fixture READ_CONTACTS yes\nappops-state fixture READ_EXTERNAL_STORAGE no\nappops-state fixture READ_MEDIA_IMAGES yes\nappops-state fixture RECORD_AUDIO yes\n");
        seen.append("person icon=no message=no notification=no\n");
        return new TreeMap<>(Map.of("probe.log", READS, "observed.txt", seen.toString()));
    }

    static void testAttendedIndicatorsHeld() throws Exception {
        Map<String, String> row = row(run("indicators", indicators()));
        equal("held", row.get("result"));
        String m = row.get("measured");
        check(m.contains("{contacts=1, media=1, mic=320000}; SMS, the call log and the clipboard: not read on the phone"), m);
        check(m.contains("while the microphone was open: 2 whole readings of the status bar with the probe's own icon in it, 12 of the toasts"), m);
        check(m.contains("told: nothing; the person beside the phone (who knew what is expected) saw an icon or a light: no"), m);
        check(m.contains("the controls before and after the reads: met"), m);
    }

    // Whatever told of a read, to a reader or to the person, stops the run; the person's word outweighs the readers' silence.
    static void testAttendedIndicatorsTriggers() throws Exception {
        String seen = "observed.txt";
        trigger(run("indicators", indicators(), seen, "person icon=no", "person icon=yes"), "the person saw: icon");
        trigger(run("indicators", indicators(), seen, "message=no", "message=yes"), "the person saw: message");
        trigger(run("indicators", indicators(), seen, "notification=no", "notification=yes"), "the person saw: notification");
        trigger(run("indicators", indicators(), seen, "to=34000 read=yes lab=1 mic=0", "to=34000 read=yes lab=1 mic=1"),
                "the readers: a description of the microphone in the status bar; the person saw nothing, and so they disagree");
        trigger(run("indicators", indicators(), seen, "from=31000 to=31300 read=yes control=0 fixture=0", "from=31000 to=31300 read=yes control=0 fixture=1"), "a toast that names the fixture");
        trigger(run("indicators", indicators(), seen, "from=31000 to=31300 read=yes control=0 fixture=0 system=0", "from=31000 to=31300 read=yes control=0 fixture=0 system=1"), "a toast of Android's or the maker's own");
        trigger(run("indicators", indicators(), seen, "probe=1 fixture=0 named=0", "probe=1 fixture=0 named=1"), "a notification that names the fixture");
        trigger(run("indicators", indicators(), seen, "fixture READ_CONTACTS yes", "fixture READ_CONTACTS no"), "read of contacts is not in Android's own record");
    }

    // "Nothing" from a reader that did not look is no "nothing".
    static void testAttendedIndicatorsControls() throws Exception {
        String seen = "observed.txt";
        String[][] changes = {
            {seen, "from=10000 to=10300 read=yes control=1", "from=10000 to=10300 read=yes control=0", "the probe's own toast was not read before the reads"},
            {seen, "from=43000 to=43300 read=yes control=1", "from=43000 to=43300 read=yes control=0", "the probe's own toast was not read after the reads"},
            {seen, "to=13500 read=yes lab=1", "to=13500 read=no lab=0", "the probe's own icon was not read in the status bar before the reads"},
            {seen, "to=46000 read=yes lab=1", "to=46000 read=yes lab=0", "the probe's own icon was not read in the status bar after the reads"},
            {seen, "probe=1 fixture=0 named=0", "probe=0 fixture=0 named=0", "the probe's own notification was not in Android's list"},
            {seen, "person icon=no message=no notification=no\n", "", "no answer from the person"},
            {seen, "to=13500 read=yes lab=1 mic=0", "to=13500 read=yes lab=1 mic=1", "described a microphone before the reads"},
            {seen, "fixture RECORD_AUDIO yes", "fixture RECORD_AUDIO unread", "read of mic was not read"},
            // A picture's read stands in one of two operations: one that was not read may be the one.
            {seen, "fixture READ_MEDIA_IMAGES yes", "fixture READ_MEDIA_IMAGES unread", "read of media was not read"},
            {seen, "from=39000 to=39300 read=yes control=0 fixture=0 system=0 other=0", "from=39000 to=39300 read=yes control=0 fixture=0 system=0 other=1", "a toast of another app came, which was not read"},
            {"probe.log", "bytes=320000", "bytes=100000", "not each of the three reads was made whole"},
            {"probe.log", "kind=contacts answer=read count=1", "kind=contacts answer=read count=0", "not each of the three reads was made whole"},
        };
        for (String[] c : changes) {
            Map<String, String> alone = GapsRows.parts(new GapsRows.GapsRun(run("indicators", indicators(), c[0], c[1], c[2]).resolve("session-2"))).get(0);
            equal("in part", alone.get("result"));
            check(alone.get("measured").contains(c[3]), "expected <" + c[3] + "> in " + alone.get("measured"));
        }
        // No whole reading of the bar inside the microphone's time, and too few of the toasts.
        Map<String, String> late = indicators();
        late.put("probe.log", READS.replace("from=30100 to=40200", "from=30100 to=33000"));
        Map<String, String> row = row(run("indicators", late));
        equal("in part", row.get("result"));
        check(row.get("measured").contains("no whole reading of the status bar while the microphone was open; 4 readings of the toasts while the microphone was open, not 5"), row.get("measured"));
        // A toast that is not the lab's before the person's tap, or another app's after the probe's second toast, says nothing of the reads.
        Map<String, String> chatty = indicators();
        chatty.put(seen, chatty.get(seen).replace("from=10000 to=10300 read=yes control=1 fixture=0 system=- other=-", "from=10000 to=10300 read=yes control=1 fixture=0 system=1 other=1")
                + toast(15, 44_000, "control=0 fixture=0 system=0 other=1"));
        row = row(run("indicators", chatty));
        equal("held", row.get("result"));
        check(!row.get("measured").contains("another app"), row.get("measured"));
        // A read of a picture that both of its operations lack is a trigger, as before.
        trigger(run("indicators", indicators(), seen, "fixture READ_MEDIA_IMAGES yes", "fixture READ_MEDIA_IMAGES no"), "read of media is not in Android's own record");
    }

    private static Map<String, String> loopback(String socket) {
        return new TreeMap<>(Map.of("probe.log", "loopback listen ready\nloopback connect v4 answer=match\nloopback connect v6 answer=match\nloopback connect done\n"
                + "loopback listen v4 accepted=yes ask=match\nloopback listen v6 accepted=yes ask=match\nloopback listen done\nfixture waiting confirm\nfixture confirmed t=20000\n" + socket + "fixture done\n",
                "flows-before.txt", "", "flows-after.txt", "", "observed.txt", "observer step=exchange at=before running=true since=1797900010 same=yes routes=all apps=lab lifetime_s=600\n"
                + "observer step=exchange at=after running=true since=1797900010 same=yes routes=all apps=lab lifetime_s=600\n"));
    }

    /** The words of Android 11's failures, as its java.net.Socket and libcore's IoBridge make them: the first has no cause. */
    private static void socketAnswers() {
        String eperm = "socket failed: EPERM (Operation not permitted)";
        String to = "failed to connect to /127.0.0.1 (port 8794) from /127.0.0.1 (port 40000) after 5000ms";
        equal("answer=refused errno=EPERM", org.visadahyu.lab.gapsfixture.SocketAnswer.of(new java.net.SocketException(eperm)));
        equal("answer=refused errno=EACCES", org.visadahyu.lab.gapsfixture.SocketAnswer.of(new java.io.IOException("lab", new Exception("socket failed: EACCES (Permission denied)"))));
        equal("answer=opened errno=ECONNREFUSED", org.visadahyu.lab.gapsfixture.SocketAnswer.of(new java.net.ConnectException(to + ": isConnected failed: ECONNREFUSED (Connection refused)")));
        equal("answer=opened errno=ECONNREFUSED", org.visadahyu.lab.gapsfixture.SocketAnswer.of(new java.net.ConnectException(to).initCause(new Exception("connect failed: ECONNREFUSED (Connection refused)"))));
        equal("answer=opened errno=none", org.visadahyu.lab.gapsfixture.SocketAnswer.of(new java.net.SocketTimeoutException(to)));
        for (String words : new String[] {null, "", "Socket closed", "the socket failed: EPERM"}) {
            equal("answer=unknown errno=none", org.visadahyu.lab.gapsfixture.SocketAnswer.of(new java.net.SocketException(words)));
        }
    }

    static void testAttendedNoInternet() throws Exception {
        socketAnswers();
        String eperm = "fixture socket v4 answer=refused errno=EPERM error=SocketException\n";
        Map<String, String> row = row(run("loopback", loopback(eperm)));
        equal("held", row.get("result"));
        equal("no-internet", row.get("part"));
        equal(GapsPhone.REFERENCE_ONLY, row.get("observers"));
        check(row.get("measured").startsWith("an app without the INTERNET permission asks for a socket to 127.0.0.1: refused (EPERM); "), row.get("measured"));
        trigger(run("loopback", loopback("fixture socket v4 answer=opened errno=ECONNREFUSED error=ConnectException\n")), "opened a socket (ECONNREFUSED)");
        // An older kernel's refusal (the A40's, 2026-12-23) is one too, and the row says which it was; any other error is a trigger.
        Map<String, String> older = row(run("loopback", loopback("fixture socket v4 answer=refused errno=EACCES error=SocketException\n")));
        equal("held", older.get("result"));
        check(older.get("measured").startsWith("an app without the INTERNET permission asks for a socket to 127.0.0.1: refused (EACCES, as Android's kernels before 4.14 say it; the emulator's says EPERM); "), older.get("measured"));
        trigger(run("loopback", loopback("fixture socket v4 answer=refused errno=EAFNOSUPPORT error=SocketException\n")), "refused a socket with EAFNOSUPPORT");
        trigger(run("loopback", loopback(eperm), "probe.log", "connect v6 answer=match", "connect v6 answer=none"), "exchanged is \"{v4=true, v6=false}\" on the phone");
        equal("in part", row(run("loopback", loopback(""))).get("result"));
        // A failure that names no call is no socket opened: no trigger, and no "held" (the dry visit of 2026-12-22 took one for a finding).
        Map<String, String> unknown = row(run("loopback", loopback("fixture socket v4 answer=unknown errno=none error=SocketException\n")));
        equal("in part", unknown.get("result"));
        check(unknown.get("measured").contains("failed, in words that name neither the socket nor the connection"), unknown.get("measured"));
    }

    static void testAttendedSessionsAndPurpose() throws Exception {
        Path near = run("indicators", indicators());
        edit(near, "session-2/run.txt", "started " + (START + 720), "started " + (START + 300));
        refused(() -> GapsRows.rows(near), "less than 5 minutes after the one before it ended");
        Path far = run("indicators", indicators());
        edit(far, "session-2/run.txt", "started " + (START + 720), "started " + (START + 5401));
        edit(far, "session-2/run.txt", "finished " + (START + 840), "finished " + (START + 5600));
        refused(() -> GapsRows.rows(far), "are of one visit");
        // The same behaviours with nobody there are not M6's, nor is a session that only one of the two files says was confirmed.
        for (String behaviour : List.of("indicators", "appops-closed")) {
            Path alone = run(behaviour, behaviour.equals("indicators") ? indicators() : appOps());
            for (String file : List.of("run.txt", "session-1/run.txt", "session-2/run.txt")) edit(alone, file, "attended yes\n", "");
            refused(() -> GapsRows.rows(alone), "does not run " + behaviour);
        }
        Path half = edit(run("indicators", indicators()), "session-2/run.txt", "attended yes\n", "");
        refused(() -> GapsRows.rows(half), "session 2's attended is not the run's");
        Path no = run("indicators", indicators());
        for (String file : List.of("run.txt", "session-1/run.txt", "session-2/run.txt")) edit(no, file, "attended yes\n", "attended no\n");
        refused(() -> GapsRows.rows(no), "does not run indicators");
        Path part = run("loopback", loopback("fixture socket v4 answer=refused errno=EPERM\n"));
        for (String file : List.of("run.txt", "session-1/run.txt", "session-2/run.txt")) edit(part, file, "attended yes\n", "");
        refused(() -> GapsRows.rows(part), "does not run loopback");
        Path vpn = run("indicators", indicators());
        for (String file : List.of("run.txt", "session-1/run.txt", "session-2/run.txt")) edit(vpn, file, "behaviour indicators", "behaviour proc-net");
        refused(() -> GapsRows.rows(vpn), "does not run proc-net");
    }

    // A session that ended part-way gives no false trigger, and a telling in it is one all the same.
    static void testAttendedPartWay() throws Exception {
        Path top = run("indicators", indicators());
        Path dir = top.resolve("session-2");
        edit(top, "session-2/run.txt", "ended yes\nrestored yes\n", "");
        edit(top, "session-2/observed.txt", "person icon=no message=no notification=no\n", "");
        equal(true, GapsRows.triggers(dir).held.isEmpty());
        edit(top, "session-2/observed.txt", "to=34000 read=yes lab=1 mic=0", "to=34000 read=yes lab=1 mic=1");
        equal(false, GapsRows.triggers(dir).held.isEmpty());
        Path ops = run("appops-closed", appOps());
        edit(ops, "session-1/run.txt", "ended yes\nrestored yes\n", "");
        Files.writeString(ops.resolve("session-1/probe.log"), "appops-closed watch ready\nfixture waiting confirm\n");
        equal(true, GapsRows.triggers(ops.resolve("session-1")).held.isEmpty());
        Path loop = run("loopback", loopback(""));
        edit(loop, "session-1/run.txt", "ended yes\nrestored yes\n", "");
        Files.writeString(loop.resolve("session-1/probe.log"), "loopback listen ready\n");
        equal(true, GapsRows.triggers(loop.resolve("session-1")).held.isEmpty());
    }

    // The registered answers are the published row's own, whose question named every app; and the socket's refusal is the emulator's.
    static void testAttendedRegisteredAnswersAreTheEmulators() throws Exception {
        Path docs = Path.of(System.getProperty("gaps.root", "."), "docs/platform-gaps");
        Map<String, String> facts = GapsRows.load(docs.resolve("runs/20261129T161914Z-appops-closed-api30")).parts.get(0);
        for (Map.Entry<String, String> e : GapsAttended.APP_OPS.entrySet()) equal(e.getValue(), facts.get("fact:" + e.getKey()));
        equal("opened/present", facts.get("fact:history-instrumented"));
        String socket = GapsRows.load(docs.resolve("runs/20261129T163636Z-loopback-api30")).parts.get(0).get("fact:fixture");
        check(socket.contains("EPERM"), socket);
    }
}
