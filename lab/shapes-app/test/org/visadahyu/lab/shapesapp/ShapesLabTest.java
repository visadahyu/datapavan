package org.visadahyu.lab.shapesapp;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The sender's own rules on the JVM, its clock moved by hand: what it sends when, what it refuses, what its log says. */
final class ShapesLabTest {
    private static int checks;

    private ShapesLabTest() {}

    /** A clock that moves only when waited on, by what was asked and what the test adds, and when a send takes its time. */
    private static final class Hand implements ShapesLabClock {
        long now = 5_000_000_000L;
        long wall = 1_800_000_000_000L;
        long sendTakes;
        int waits;
        long[] oversleep = new long[0];

        @Override public long nanos() {
            return now;
        }

        @Override public long wallMs() {
            return wall + now / 1_000_000;
        }

        @Override public void pause(long nanos) {
            check(nanos > 0 && nanos <= 500_000_000, "a wait of " + nanos);
            now += nanos + (waits < oversleep.length ? oversleep[waits] : 0);
            waits++;
        }
    }

    private static String plan(int n, long stepUs, String extra) {
        StringBuilder text = new StringBuilder("shapes-plan\t1\nsession\ts-1\nclass\tvoice-20\ndetail\tover\ttls\nmade\tpool\ttrial\nseconds\t60\n").append(extra);
        for (int i = 0; i < n; i++) text.append("p\t").append(i * stepUs).append("\t").append(i % 2 == 0 ? "a" : "p").append("\tu\t").append(100 + i % 1000).append("\t3\n");
        return text.append("end\t").append(n).append("\n").toString();
    }

    /** What was sent as "moment in ms:size", and the log. */
    private static List<String> play(Hand clock, ShapesLabPlan plan, ShapesLabLog log) throws InterruptedException {
        List<String> sent = new ArrayList<>();
        long start = clock.now + 1_000_000;
        ShapesLabPacer.play(plan, 'u', clock, start, size -> {
            sent.add((clock.now - start) / 1_000_000 + ":" + size);
            clock.now += clock.sendTakes;
        }, log);
        return sent;
    }

    /** A plan with a recording: the sender refuses it, the recorder's build reads it, and both read the same sends. */
    static void testARecordingIsForTheRecorderAlone() throws Exception {
        String line = "record\t1000000\t2000000\n";
        ShapesLabPlan without = ShapesLabPlan.parse(plan(40, 10_000, "")), with = ShapesLabPlan.parse(plan(40, 10_000, line + "record\t4000000\t1\n"), true);
        equal(List.of(1_000_000L, 2_000_000L, 4_000_000L, 1L), List.of(with.besideAt[0], with.besideFor[0], with.besideAt[1], with.besideFor[1]));
        equal(play(new Hand(), without, new ShapesLabLog()), play(new Hand(), with, new ShapesLabLog()));
        for (String bad : new String[] {line, "record\t1\t1\n"}) refused(() -> ShapesLabPlan.parse(plan(4, 10_000, bad)));
        for (String bad : new String[] {line + line, "record\t0\t0\n", "record\t59000000\t1000001\n", "record\t1\n", "record\t-1\t5\n"}) refused(() -> ShapesLabPlan.parse(plan(4, 10_000, bad), true));
        ShapesLabLog log = new ShapesLabLog();
        for (String good : new String[] {"a\t-3\t5", "o\t5\t33", "i\t5\t33\t-", "n\t33\t32000", "x\t5\tread-3"}) log.beside(good);
        for (String bad : new String[] {"s\t5\t3", "o\t5\t33\ns\t1\t1", "n\t33\t1,2,3,4", "o", "x\t5\ta b"}) refused(() -> log.beside(bad));
    }

    private static void refused(Runnable what) {
        try {
            what.run();
        } catch (IllegalArgumentException e) {
            check(true, "");
            return;
        }
        check(false, "not refused");
    }

    static void testOnTimeWithNoDrift() throws Exception {
        Hand clock = new Hand();
        clock.sendTakes = 3_000_000;
        List<String> sent = play(clock, ShapesLabPlan.parse(plan(2000, 10_000, "")), new ShapesLabLog());
        equal(1000, sent.size());
        // A send that takes 3 ms moves none after it: the thousandth is still at 999 times 20 ms.
        for (int i = 0; i < 1000; i++) equal(20 * i + ":" + (100 + 2 * i % 1000), sent.get(i));
    }

    static void testALateWakeUpIsNotCarriedOn() throws Exception {
        Hand clock = new Hand();
        // The first wait is the start's; the wait for the second send returns 50 ms late.
        clock.oversleep = new long[] {0, 50_000_000};
        ShapesLabLog log = new ShapesLabLog();
        List<String> sent = play(clock, ShapesLabPlan.parse(plan(14, 10_000, "")), log);
        // Those due at 40 and 60 ms wait no more: both go at 70, and 80 is on time again.
        equal(List.of("0:100", "70:102", "70:104", "70:106", "80:108", "100:110", "120:112"), sent);
        equal("sent=7 late=0 failed=0", log.summary());
    }

    static void testAPauseLeavesOutWhatIsPast() throws Exception {
        Hand clock = new Hand();
        clock.oversleep = new long[] {0, 10_000_000_000L};
        ShapesLabLog log = new ShapesLabLog();
        List<String> sent = play(clock, ShapesLabPlan.parse(plan(2000, 10_000, "")), log);
        // Awake at 10,020 ms: what was due up to 9,819 ms is left out, from 9,820 it goes at once, from 10,040 on time.
        equal(List.of("0:100", "10020:1082", "10020:1084"), sent.subList(0, 3));
        equal("10040:104", sent.get(12));
        equal(1000 - 490, sent.size());
        equal("sent=510 late=490 failed=0", log.summary());
        String text = log.end();
        check(text.contains("\nk\t10020000\t2\n") && text.contains("\nk\t10020000\t980\n") && text.contains("\ns\t10020000\t982\n"), "the pause in the log");
    }

    static void testAFailedSendIsToldAndTheRestGoesOn() throws Exception {
        Hand clock = new Hand();
        ShapesLabLog log = new ShapesLabLog();
        int[] n = {0};
        ShapesLabPacer.play(ShapesLabPlan.parse(plan(6, 10_000, "")), 'u', clock, clock.now, size -> {
            if (n[0]++ == 1) throw new IOException("the network is away");
        }, log);
        equal("sent=2 late=0 failed=1", log.summary());
        check(log.end().contains("\nf\t20000\t2\tIOException\n"), "the failure in the log");
    }

    static void testOnlyItsChannel() throws Exception {
        String text = "shapes-plan\t1\nsession\tx\nclass\tc\nseconds\t1\np\t0\ta\tu\t5\t0\np\t1\ta\ts\t6\t0\np\t2\tp\tt\t7\t0\nend\t3\n";
        ShapesLabPlan plan = ShapesLabPlan.parse(text);
        equal("ust", plan.used);
        equal(2, plan.sends);
        Hand clock = new Hand();
        List<Integer> sizes = new ArrayList<>();
        ShapesLabPacer.play(plan, 's', clock, clock.now, sizes::add, new ShapesLabLog());
        equal(List.of(6), sizes);
    }

    /** The log as lab/shapes/test_app.py reads it: a change of the format fails on one side or the other. */
    static void testTheLogsText(Path testdata) throws Exception {
        String text = Files.readString(testdata.resolve("app.plan"), StandardCharsets.US_ASCII);
        ShapesLabPlan plan = ShapesLabPlan.parse(text);
        Hand clock = new Hand();
        clock.oversleep = new long[] {0, 0, 0, 0, 0, 0, 0, 0, 900_000_000};
        ShapesLabLog log = new ShapesLabLog();
        String sha256 = ShapesLabSession.hex(text.getBytes(StandardCharsets.US_ASCII));
        log.head(plan.session, sha256, "jvm");
        long start = clock.now;
        log.mark(-250_001, ShapesLabSession.markSize(sha256, 0));
        log.clock(clock);
        log.phone(3, "1\t0\t0");
        ShapesLabPacer.play(plan, 'u', clock, start, size -> {
            if (size == 77) throw new IOException();
        }, log);
        log.reply(1_990_000, 'u', 35);
        ShapesLabPacer.waitUntil(clock, start + plan.seconds * 1_000_000_000L);
        log.clock(clock);
        log.phone(3_000_001, "1\t0\t0");
        log.refused(2_990_000, 'u', new IOException());
        log.received('u', 12, 3456);
        log.mark(3_250_002, ShapesLabSession.markSize(sha256, 4));
        String kept = log.end();
        log.sent(1, 1);
        equal(kept, log.end());
        Path file = testdata.resolve("app.log");
        if (System.getenv("SHAPES_WRITE_FIXTURE") != null) Files.writeString(file, kept);
        equal(Files.readString(file), kept);
    }

    static void testPlansRefused() {
        String good = plan(4, 10_000, "reply\tu\t2\t35\n");
        ShapesLabPlan plan = ShapesLabPlan.parse(good);
        equal("s-1 60 2 35", plan.session + " " + plan.seconds + " " + plan.replyEvery + " " + plan.replySize);
        equal("[0, 2]", Arrays.toString(Arrays.copyOf(plan.index, plan.sends)));
        for (String bad : new String[] {
            "", good.substring(0, good.length() - 1), good + "p\t0\ta\tu\t5\t0\n", good.replace("end\t4", "end\t3"), good.replace("end\t4\n", ""),
            good.replace("shapes-plan\t1", "shapes-plan\t2"), good.replace("p\t10000", "p\t30001"), good.replace("p\t30000", "p\t60000000"),
            good.replace("p\t10000\tp\tu", "p\t10000\tq\tu"), good.replace("p\t10000\tp\tu", "p\t10000\tp\tx"), good.replace("\t101\t", "\t0\t"),
            good.replace("\t101\t", "\t1201\t"), good.replace("\t101\t", "\t-1\t"), good.replace("p\t10000", "p\t1e4"), good.replace("session\ts-1\n", ""),
            good.replace("seconds\t60\n", ""), good.replace("reply\tu", "reply\tt"), good.replace("reply\tu\t2", "reply\tu\t0"), good.replace("detail", "other"),
        }) refused(() -> ShapesLabPlan.parse(bad), bad);
    }

    static void testAddresses() {
        for (String good : new String[] {"10.0.2.2:18850", "127.0.0.1:1024", "172.16.0.1:65532", "172.31.255.255:18850", "192.168.0.7:18850"}) {
            equal("/" + good, ShapesLabAddress.parse(good).toString());
        }
        equal("/10.0.2.2:18853", ShapesLabAddress.channel(ShapesLabAddress.parse("10.0.2.2:18850"), 's').toString());
        equal("/10.0.2.2:18851", ShapesLabAddress.channel(ShapesLabAddress.parse("10.0.2.2:18850"), 'u').toString());
        for (String bad : new String[] {
            null, "", "10.0.2.2", "10.0.2.2:", "8.8.8.8:18850", "11.0.0.1:18850", "172.15.0.1:18850", "172.32.0.1:18850", "192.167.0.1:18850", "192.169.0.1:18850",
            "169.254.1.1:18850", "100.64.0.1:18850", "0.0.0.0:18850", "255.255.255.255:18850", "224.0.0.1:18850", "010.0.0.1:18850", "10.0.0.256:18850", "10.0.1:18850",
            "10.0.0.1.1:18850", "10.0.0.:18850", "localhost:18850", "example.com:18850", "[::1]:18850", "::1:18850", "10.0.2.2:80", "10.0.2.2:65533", "10.0.2.2:99999",
            "10.0.2.2:018850", " 10.0.2.2:18850", "10.0.2.2:18850 ", "+10.0.2.2:18850", "10.0.2.2:18850@8.8.8.8",
        }) refused(() -> ShapesLabAddress.parse(bad), bad);
    }

    static void testSessionNames() {
        for (String bad : new String[] {null, "", ".hidden", "a/b", "../x", "a b", "a\n", "x".repeat(81)}) {
            refused(() -> {
                try {
                    ShapesLabSession.play(ShapesLabAddress.parse("127.0.0.1:1024"), bad, "jvm", new Hand(), ShapesLabSession.Phone.NONE);
                } catch (IOException | java.security.GeneralSecurityException | InterruptedException e) {
                    throw new AssertionError("tried to connect for " + bad, e);
                }
            }, bad);
        }
    }

    private static void refused(Runnable work, String what) {
        try {
            work.run();
        } catch (IllegalArgumentException e) {
            checks++;
            return;
        }
        throw new AssertionError("accepted " + what);
    }

    private static void check(boolean holds, String what) {
        checks++;
        if (!holds) throw new AssertionError(what);
    }

    private static void equal(Object wanted, Object got) {
        checks++;
        if (!wanted.equals(got)) throw new AssertionError("wanted " + wanted + ", got " + got);
    }

    public static void main(String[] args) throws Exception {
        testOnTimeWithNoDrift();
        testALateWakeUpIsNotCarriedOn();
        testAPauseLeavesOutWhatIsPast();
        testAFailedSendIsToldAndTheRestGoesOn();
        testOnlyItsChannel();
        testTheLogsText(Path.of(args[0]));
        testPlansRefused();
        testARecordingIsForTheRecorderAlone();
        testAddresses();
        testSessionNames();
        System.out.println("the shapes sender's tests passed: " + checks + " checks");
    }
}
