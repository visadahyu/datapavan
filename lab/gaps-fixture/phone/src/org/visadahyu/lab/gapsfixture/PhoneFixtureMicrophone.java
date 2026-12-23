package org.visadahyu.lab.gapsfixture;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import java.util.Arrays;

/**
 * Opens the microphone for a number of seconds and drops what it hears: a tenth of a second at a time in one buffer, each
 * written over the one before, and zeros at the end. It says when the microphone was open, so that a reading of the
 * screen can be placed inside it, and how many bytes came.
 */
final class PhoneFixtureMicrophone {
    private static final int RATE = 16_000;

    private PhoneFixtureMicrophone() {}

    static void record(int seconds) {
        byte[] tenth = new byte[RATE * 2 / 10];
        int wanted = RATE * 2 * seconds;
        int total = 0;
        long from = 0;
        long to = 0;
        try {
            int size = Math.max(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE * 2);
            AudioRecord recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, size);
            try {
                recorder.startRecording();
                from = PhoneFixture.t();
                PhoneFixture.out("read kind=mic open=yes t=" + from);
                while (total < wanted) {
                    int n = recorder.read(tenth, 0, Math.min(tenth.length, wanted - total));
                    if (n <= 0) break;
                    total += n;
                }
                to = PhoneFixture.t();
                recorder.stop();
            } finally {
                recorder.release();
            }
            PhoneFixture.out("read kind=mic answer=read bytes=" + total + " from=" + from + " to=" + to);
        } catch (RuntimeException e) {
            PhoneFixture.out("read kind=mic answer=refused error=" + e.getClass().getSimpleName() + " t=" + PhoneFixture.t());
        } finally {
            Arrays.fill(tenth, (byte) 0);
        }
    }
}
