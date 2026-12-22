package org.visadahyu.lab.shapesapp;

import java.util.Arrays;

/**
 * A session's plan (lab/shapes/plans.py says its format): the app's own sends, by moment, channel and size, and the answers it
 * gives. The app reads no more of it: neither the class nor the labels, which are the scorer's, change what it does.
 */
final class ShapesLabPlan {
    /** Datagrams, a TCP connection, a TLS connection. */
    static final String CHANNELS = "uts";
    static final int LARGEST_DATAGRAM = 1200;
    private static final int LARGEST_WRITE = 65000;

    String session = "";
    long seconds;
    /** The app's sends, in order: their moments in microseconds since the start, channels, sizes, and places among all p lines. */
    long[] us = new long[1024];
    char[] channel = new char[1024];
    int[] size = new int[1024];
    int[] index = new int[1024];
    int sends;
    /** The app answers every replyEvery-th datagram it receives with replySize bytes; 0 for never. */
    int replyEvery, replySize;
    /** The channels of either side's sends. */
    String used = "";

    private ShapesLabPlan() {}

    static ShapesLabPlan parse(String text) {
        ShapesLabPlan plan = new ShapesLabPlan();
        String[] lines = text.split("\n", -1);
        if (lines.length < 3 || !lines[0].equals("shapes-plan\t1") || !lines[lines.length - 1].isEmpty()) throw bad("not a version-1 plan");
        int all = 0;
        long last = 0;
        boolean ended = false;
        for (int n = 1; n < lines.length - 1; n++) {
            String[] f = lines[n].split("\t", -1);
            if (ended) throw bad("lines after the end");
            switch (f[0]) {
                case "p": {
                    want(f, 6, lines[n]);
                    long at = number(f[1], Long.MAX_VALUE / 2000);
                    int bytes = (int) number(f[4], LARGEST_WRITE);
                    if (at < last || bytes < 1 || f[3].length() != 1 || CHANNELS.indexOf(f[3]) < 0 || !(f[2].equals("a") || f[2].equals("p"))) throw bad(lines[n]);
                    if (f[3].equals("u") && bytes > LARGEST_DATAGRAM) throw bad(lines[n]);
                    last = at;
                    if (plan.used.indexOf(f[3]) < 0) plan.used += f[3];
                    if (f[2].equals("a")) plan.add(at, f[3].charAt(0), bytes, all);
                    all++;
                    break;
                }
                case "session": want(f, 2, lines[n]); plan.session = f[1]; break;
                case "seconds": want(f, 2, lines[n]); plan.seconds = number(f[1], 86_400); break;
                case "class": case "detail": case "made": break;
                case "reply":
                    want(f, 4, lines[n]);
                    plan.replyEvery = (int) number(f[2], 1_000_000);
                    plan.replySize = (int) number(f[3], LARGEST_DATAGRAM);
                    if (!f[1].equals("u") || plan.replyEvery < 1 || plan.replySize < 1) throw bad(lines[n]);
                    break;
                case "end":
                    want(f, 2, lines[n]);
                    if (number(f[1], Integer.MAX_VALUE) != all) throw bad("cut short");
                    ended = true;
                    break;
                default: throw bad(lines[n]);
            }
        }
        if (!ended || plan.session.isEmpty() || plan.seconds < 1 || last >= plan.seconds * 1_000_000) throw bad("cut short, or without its session or time");
        return plan;
    }

    private void add(long at, char on, int bytes, int place) {
        if (sends == us.length) {
            us = Arrays.copyOf(us, 2 * sends);
            channel = Arrays.copyOf(channel, 2 * sends);
            size = Arrays.copyOf(size, 2 * sends);
            index = Arrays.copyOf(index, 2 * sends);
        }
        us[sends] = at;
        channel[sends] = on;
        size[sends] = bytes;
        index[sends++] = place;
    }

    private static void want(String[] fields, int n, String line) {
        if (fields.length != n) throw bad(line);
    }

    private static long number(String text, long most) {
        if (!text.matches("[0-9]{1,18}") || Long.parseLong(text) > most) throw bad("not a number in range: " + text);
        return Long.parseLong(text);
    }

    private static IllegalArgumentException bad(String what) {
        return new IllegalArgumentException("plan: " + what);
    }
}
