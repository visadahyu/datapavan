package org.visadahyu.lab.shapesapp;

/** The clocks the pacing goes by, apart so that the tests move them by hand. */
interface ShapesLabClock {
    /** Nanoseconds since the phone started, its sleep included: the clock of the engine's trace. It never jumps. */
    long nanos();

    /** The wall clock, in milliseconds since 1970. */
    long wallMs();

    /** Waits about so long; it may return early, or late, as after a sleep of the phone. */
    void pause(long nanos) throws InterruptedException;
}
