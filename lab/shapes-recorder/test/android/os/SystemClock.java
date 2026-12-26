package android.os;

/** A stand-in of Android's for ShapesMicrophoneTest: this computer's own clock. */
public final class SystemClock {
    private SystemClock() {}

    public static long elapsedRealtimeNanos() {
        return System.nanoTime();
    }
}
