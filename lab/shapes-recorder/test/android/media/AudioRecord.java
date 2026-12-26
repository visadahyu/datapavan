package android.media;

import java.util.ArrayList;
import java.util.List;

/**
 * A stand-in of Android's for ShapesMicrophoneTest, slow as a busy phone is. What it goes by is one real boot (Android 14, an emulator at a load of 75, 2026-12-24):
 * of two apps that made a recording ready 0.4 s before its moment, one asked for it 3 ms after the moment and the other 238 ms after, while an app that was alone
 * asked within 19 ms, three times of three. That making ready is what the second one waited in is read from that, and not measured: here it takes 0.45 s, one
 * at a time. Making ready is no recording: Android's own list had none before it was asked to begin.
 */
public final class AudioRecord {
    public static final int STATE_INITIALIZED = 1, RECORDSTATE_RECORDING = 3;
    /** When each was asked to begin, in the clock's nanoseconds. */
    public static final List<Long> ASKED = new ArrayList<>();
    private static int sessions;
    private final int session;

    public AudioRecord(int source, int rate, int channels, int encoding, int size) {
        synchronized (AudioRecord.class) {
            session = ++sessions;
            pause(450);
        }
    }

    public static int getMinBufferSize(int rate, int channels, int encoding) {
        return 1280;
    }

    public int getAudioSessionId() {
        return session;
    }

    public int getState() {
        return STATE_INITIALIZED;
    }

    public int getRecordingState() {
        return RECORDSTATE_RECORDING;
    }

    public void startRecording() {
        synchronized (ASKED) {
            ASKED.add(System.nanoTime());
        }
    }

    public int read(byte[] into, int from, int n) {
        pause(n / 32);
        return n;
    }

    public AudioRecordingConfiguration getActiveRecordingConfiguration() {
        return new AudioRecordingConfiguration(false);
    }

    public void stop() {}

    public void release() {}

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
