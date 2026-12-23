package org.visadahyu.lab.shapesapp;

/**
 * What an app does beside its sends, at a plan's moments. The sender of the classes does nothing (NONE), and refuses a plan that asks
 * for it; the app of the microphone's study (lab/shapes-recorder) opens the microphone. All that comes back are lines of the log made
 * of times and counts: no way leads from what was heard to what is sent.
 */
public interface ShapesLabBeside {
    ShapesLabBeside NONE = null;

    /** Begins it: the i-th at `us[i]` microseconds after `start`, on the clock's nanoseconds, for `lasts[i]`. Returns at once. */
    void begin(long[] us, long[] lasts, long start);

    /** Its lines for the session's log, once all of it has ended: each a letter and numbers, tab-separated. */
    String[] lines() throws InterruptedException;
}
