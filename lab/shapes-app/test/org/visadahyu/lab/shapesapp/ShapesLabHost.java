package org.visadahyu.lab.shapesapp;

import java.util.concurrent.locks.LockSupport;

/**
 * The app's own session code on the host, for the chain's test (lab/shapes-app/test.sh): PEER SESSION [records]. With the third word it is the
 * recorder's, with a microphone that is none: it keeps a recording's times and opens nothing.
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
                args.length > 2 ? new None(clock) : ShapesLabBeside.NONE));
        System.exit(0);
    }

    private static final class None implements ShapesLabBeside {
        private final ShapesLabClock clock;
        private final StringBuilder lines = new StringBuilder();
        private Thread thread;

        None(ShapesLabClock clock) {
            this.clock = clock;
        }

        @Override public void begin(long[] us, long[] lasts, long start) {
            thread = new Thread(() -> {
                try {
                    for (int i = 0; i < us.length; i++) {
                        // One number for each recording of this computer's, as Android gives them.
                        long session = ProcessHandle.current().pid() * 10 + i;
                        ShapesLabPacer.waitUntil(clock, start + us[i] * 1000);
                        long at = (clock.nanos() - start) / 1000, begun = clock.wallMs();
                        lines.append("o\t").append(at).append('\t').append(session).append("\ni\t").append(at + 100_000).append('\t').append(session).append("\t0\n");
                        ShapesLabPacer.waitUntil(clock, start + (us[i] + lasts[i]) * 1000);
                        lines.append("c\t").append((clock.nanos() - start) / 1000).append('\t').append(session).append("\nn\t").append(session).append("\t").append(lasts[i] * 4 / 125).append('\n');
                        // For a stand-in of Android's list (lab/shapes/standins/more.py).
                        System.out.println("recorded " + session + " " + begun + " " + clock.wallMs());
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
