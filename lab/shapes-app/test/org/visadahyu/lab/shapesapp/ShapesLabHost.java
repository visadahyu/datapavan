package org.visadahyu.lab.shapesapp;

import java.util.concurrent.locks.LockSupport;

/** The app's own session code on the host, for the chain's test (lab/shapes-app/test.sh): PEER SESSION. */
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
        System.out.println(ShapesLabSession.play(ShapesLabAddress.parse(args[0]), args[1], "jvm", clock, ShapesLabSession.Phone.NONE));
        System.exit(0);
    }
}
