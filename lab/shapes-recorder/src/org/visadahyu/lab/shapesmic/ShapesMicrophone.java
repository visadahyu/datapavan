package org.visadahyu.lab.shapesmic;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.os.SystemClock;
import java.util.Arrays;
import org.visadahyu.lab.shapesapp.ShapesLabBeside;

/**
 * Opens the microphone at a plan's moments, on the lab's own emulators, and drops every chunk as it is read. What it gives back are times,
 * Android's own number of the recording, how many bytes were read, and whether Android said that it gave this recording silence: never a sample,
 * nor anything reckoned from one. It names nothing that sends, stores or prints; lab/shapes-recorder/apart.sh reads its compiled code for that, and
 * fails the build where it names anything but what it needs.
 *
 * Its lines (lab/shapes/applog.py): `a READY ASKED` when it was made ready and when Android was asked to begin it, `o US SESSION` the recording began, `i US SESSION 1|0|-` Android gives it silence, sound, or says neither,
 * at the first chunk and at each change, `n SESSION BYTES` read in all, `c US SESSION` it was closed, `x US WORD` it failed.
 */
public final class ShapesMicrophone implements ShapesLabBeside {
    private static final int RATE = 16_000;
    /** A tenth of a second of 16-bit samples. */
    private static final int CHUNK = RATE / 10 * 2;
    /**
     * How long before its moment a recording is made ready, in microseconds. Android makes two apps ready one after the other. With 0.4 s, on a busy computer,
     * the app in front came to ask 0.24 s late, and the one behind it had the microphone meanwhile (situation 10, a real boot of 2026-12-24).
     */
    static final long AHEAD = 5_000_000;

    private final StringBuilder lines = new StringBuilder();
    private Thread thread;

    @Override public void begin(long[] us, long[] lasts, long start) {
        thread = new Thread(() -> {
            try {
                for (int i = 0; i < us.length; i++) record(start, us[i], lasts[i]);
            } catch (InterruptedException e) {
                line("x\t" + since(start) + "\tinterrupted");
            }
        }, "shapes-microphone");
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
    }

    @Override public String[] lines() throws InterruptedException {
        if (thread != null) thread.join(5_000);
        synchronized (lines) {
            return lines.length() == 0 ? new String[0] : lines.toString().split("\n");
        }
    }

    private void record(long start, long at, long lasts) throws InterruptedException {
        AudioRecord recorder = null;
        byte[] chunk = new byte[CHUNK];
        long bytes = 0;
        int session = 0;
        boolean begun = false;
        try {
            // Made ready before its moment: only the start is on the clock.
            waitUntil(start + Math.max(0, at - AHEAD) * 1000);
            int size = Math.max(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 4 * CHUNK);
            recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size);
            session = recorder.getAudioSessionId();
            if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                line("x\t" + since(start) + "\tnot-initialized");
                return;
            }
            long ready = since(start);
            waitUntil(start + at * 1000);
            line("a\t" + ready + "\t" + since(start));
            recorder.startRecording();
            if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                line("x\t" + since(start) + "\tnot-recording");
                return;
            }
            begun = true;
            line("o\t" + since(start) + "\t" + session);
            String silenced = "";
            while (since(start) < at + lasts) {
                int n = recorder.read(chunk, 0, chunk.length);
                Arrays.fill(chunk, (byte) 0);
                if (n < 0) {
                    line("x\t" + since(start) + "\tread" + n);
                    break;
                }
                bytes += n;
                AudioRecordingConfiguration own = recorder.getActiveRecordingConfiguration();
                String now = own == null ? "-" : own.isClientSilenced() ? "1" : "0";
                if (!now.equals(silenced)) line("i\t" + since(start) + "\t" + session + "\t" + now);
                silenced = now;
            }
        } catch (RuntimeException e) {
            line("x\t" + since(start) + "\t" + e.getClass().getSimpleName());
        } finally {
            if (recorder != null) {
                if (begun) {
                    recorder.stop();
                    line("c\t" + since(start) + "\t" + session);
                    line("n\t" + session + "\t" + bytes);
                }
                recorder.release();
            }
        }
    }

    private void line(String line) {
        synchronized (lines) {
            lines.append(line).append('\n');
        }
    }

    private static long since(long start) {
        return (SystemClock.elapsedRealtimeNanos() - start) / 1000;
    }

    private static void waitUntil(long nanos) throws InterruptedException {
        for (long left; (left = nanos - SystemClock.elapsedRealtimeNanos()) > 0; ) Thread.sleep(Math.min(500, left / 1_000_000), (int) (left % 1_000_000));
    }
}
