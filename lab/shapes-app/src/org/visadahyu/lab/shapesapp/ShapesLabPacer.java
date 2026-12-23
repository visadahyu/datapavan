package org.visadahyu.lab.shapesapp;

import java.io.IOException;

/**
 * Plays the app's sends on one channel, each at its own moment since the start. The moments are the plan's, never the last
 * send's plus a step, so a late wake-up is not carried into what follows. A send the app comes to late is still sent, at once,
 * as a voice app sends the frames it has waiting; one more than LATE_US late is left out and logged so, since after a sleep
 * there was no sound to send, and a burst of all that was missed would be a shape of the lab's own.
 */
final class ShapesLabPacer {
    /** applog.py's LATE_MS. */
    static final long LATE_US = 200_000;
    /** No single wait is longer, so that a sleep of the phone within one is noticed soon after it. */
    private static final long LONGEST_WAIT = 500_000_000;

    interface Out {
        void send(int size) throws IOException;
    }

    private ShapesLabPacer() {}

    /** `start` is the plan's 0 on the clock's nanoseconds. Returns early when interrupted; what is left is then in no line. */
    static void play(ShapesLabPlan plan, char channel, ShapesLabClock clock, long start, Out out, ShapesLabLog log) throws InterruptedException {
        for (int i = 0; i < plan.sends; i++) {
            if (plan.channel[i] != channel) continue;
            waitUntil(clock, start + plan.us[i] * 1000);
            long now = (clock.nanos() - start) / 1000;
            if (now - plan.us[i] > LATE_US) {
                log.late(now, plan.index[i]);
                continue;
            }
            try {
                out.send(plan.size[i]);
                log.sent(now, plan.index[i]);
            } catch (IOException e) {
                log.failed(now, plan.index[i], e);
            }
        }
    }

    static void waitUntil(ShapesLabClock clock, long due) throws InterruptedException {
        for (long left; (left = due - clock.nanos()) > 0; ) clock.pause(Math.min(left, LONGEST_WAIT));
    }
}
