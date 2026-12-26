package org.visadahyu.lab.shapesapp;

import java.io.File;
import java.util.concurrent.locks.LockSupport;

/**
 * The app's own session code on the host, for the chain's test (lab/shapes-app/test.sh): PEER SESSION [sound|silenced[:MS]|unopened [FILE]]. With the third word it is the
 * recorder's, with a microphone that is none: it keeps a recording's times and opens nothing. The word is what Android would say that it gives the
 * recording: with MS, sound for so long and then silence, as to one that began a moment before the app in front. Unopened: Android gives it no recorder.
 * From the moment FILE is there, the phone's switch for every microphone is off, and it says silence.
 */
final class ShapesLabHost {
    private ShapesLabHost() {}

    public static void main(String[] args) throws Exception {
        long origin = System.nanoTime() - 3_600_000_000_000L;
        ShapesLabClock clock = new ShapesLabClock() {
            @Override public long nanos() {
                return System.nanoTime() - origin;
            }

            @Override public long wallMs() {
                return System.currentTimeMillis();
            }

            @Override public void pause(long nanos) throws InterruptedException {
                LockSupport.parkNanos(nanos);
                if (Thread.interrupted()) throw new InterruptedException();
            }
        };
        System.out.println(ShapesLabSession.play(ShapesLabAddress.parse(args[0]), args[1], "jvm", clock, ShapesLabSession.Phone.NONE,
                args.length > 2 ? new None(clock, args[1], args[2], args.length > 3 ? new File(args[3]) : null) : ShapesLabBeside.NONE));
        System.exit(0);
    }

    private static final class None implements ShapesLabBeside {
        private final ShapesLabClock clock;
        private final String name;
        /** From how long after a recording's beginning Android gives it silence, in ms; none for one with sound. */
        private final long silencedFrom;
        private final boolean unopened;
        private long begun;
        private final File off;
        private final StringBuilder lines = new StringBuilder();
        private Thread thread;

        None(ShapesLabClock clock, String name, String word, File off) {
            this.clock = clock;
            this.name = name;
            this.unopened = word.equals("unopened");
            this.silencedFrom = word.equals("sound") ? Long.MAX_VALUE : word.startsWith("silenced:") ? Long.parseLong(word.substring(9)) : 0;
            this.off = off;
        }

        private boolean silent() {
            return clock.wallMs() - begun >= silencedFrom || off != null && off.exists();
        }

        @Override public void begin(long[] us, long[] lasts, long start) {
            thread = new Thread(() -> {
                try {
                    for (int i = 0; i < us.length; i++) {
                        // One number for each recording of this computer's, as Android gives them.
                        long session = ProcessHandle.current().pid() * 10 + i;
                        ShapesLabPacer.waitUntil(clock, start + us[i] * 1000);
                        long at = (clock.nanos() - start) / 1000;
                        if (unopened) {
                            lines.append("x\t").append(at).append("\tnot-initialized\n");
                            continue;
                        }
                        begun = clock.wallMs();
                        boolean silent = silent();
                        StringBuilder states = new StringBuilder(begun + ":" + silent);
                        lines.append("a\t0\t").append(at).append("\no\t").append(at).append('\t').append(session).append("\ni\t").append(at + 100_000).append('\t').append(session).append(silent ? "\t1\n" : "\t0\n");
                        for (long until = start + (us[i] + lasts[i]) * 1000; clock.nanos() < until; ) {
                            ShapesLabPacer.waitUntil(clock, Math.min(until, clock.nanos() + 100_000_000));
                            if (silent() == silent) continue;
                            silent = !silent;
                            states.append('|').append(clock.wallMs()).append(':').append(silent);
                            lines.append("i\t").append((clock.nanos() - start) / 1000).append('\t').append(session).append(silent ? "\t1\n" : "\t0\n");
                        }
                        lines.append("c\t").append((clock.nanos() - start) / 1000).append('\t').append(session).append("\nn\t").append(session).append("\t").append(lasts[i] * 4 / 125).append('\n');
                        // For a stand-in of Android's list (lab/shapes/standins/more.py).
                        System.out.println("recorded " + session + " " + begun + " " + clock.wallMs() + " " + states + " " + name);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        @Override public String[] lines() throws InterruptedException {
            thread.join();
            return lines.length() == 0 ? new String[0] : lines.toString().split("\n");
        }
    }
}
