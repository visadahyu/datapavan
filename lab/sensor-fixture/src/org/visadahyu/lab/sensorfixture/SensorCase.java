package org.visadahyu.lab.sensorfixture;

import android.media.AudioManager;
import android.media.MediaRecorder;
import android.os.Bundle;

/**
 * One case of the run (lab/sensor-log/run.sh), from the extras of the intent that asks for it:
 *
 * - {@code run} and {@code case}: the run's id and the case's name, which every line of it carries;
 * - {@code do}: what it uses, comma-separated: {@code mic}, {@code camera}, both, or neither; and {@code watch}, which
 *   uses nothing and logs what any app is told with no permission, for the lab's phone where the network part's
 *   observer does not run (SensorWork.watch); for BH3's spike, {@code clip}, one act on the clipboard (SensorClip), and
 *   {@code ops}, Android's record of use asked without its permission (SensorOps);
 * - for the rule that names an app from that record: {@code mic2}, a second recording by the same app, {@code second}
 *   milliseconds after the first began and lasting {@code second_seconds}; {@code mask}, an access of the microphone's
 *   operation that this app reports of itself, with no recording, a second into the case and for 200 ms; {@code hold}, the
 *   same for the case's seconds (SensorOps);
 * - {@code at}: the device's time in milliseconds at which the uses begin, so that two apps' can be set beside each other;
 *   and {@code millis}, a use's length where a second is too long;
 * - {@code pieces}: how many recordings the case's one is made in, each of the case's length and begun as soon as the last
 *   is closed, 1 to 60, as a recorder that splits its files makes them;
 * - {@code clip}: the act, {@code copy}, {@code read}, {@code has} or {@code listen}; and {@code field}, true to show a
 *   text field with the keyboard in the activity;
 * - {@code source}: the recording's audio source, {@code mic}, {@code voice} (VOICE_COMMUNICATION) or {@code camcorder};
 * - {@code seconds}: how long each use lasts, 1 to 900 (a watch may span a manual case);
 * - {@code delay}: milliseconds to wait before the case begins, so that the run can move the app out of sight or turn
 *   the screen off first, 0 to 30,000;
 * - {@code camera}: the camera's id, or the first back camera Android lists; and {@code stream}, for how many milliseconds it
 *   streams before it is held open and idle, 0 for never (BH3: from Android 12 the record follows the stream);
 * - {@code mode}: the audio mode set for the case, {@code none}, {@code communication}, {@code screening} or
 *   {@code in_call}, and set back to normal after;
 * - {@code traffic}: {@code none}, {@code echo} (two-way, 50 datagrams a second), {@code sparse} (two-way, one each 2 s),
 *   {@code upload-udp} or {@code upload-tcp} (one way, to a peer that never answers); and {@code peer}, the peer's
 *   host:port, whose port answers and whose next port does not.
 */
final class SensorCase {
    final String run;
    final String name;
    final boolean mic;
    final boolean camera;
    final boolean watch;
    final boolean clipboard;
    final boolean ops;
    final boolean mic2;
    final boolean mask;
    final boolean hold;
    final long at;
    final int millis;
    final int pieces;
    final int second;
    final int secondMillis;
    final String clip;
    final String source;
    final int seconds;
    final int delay;
    final String cameraId;
    final int stream;
    final String mode;
    final String traffic;
    final String peer;

    private SensorCase(Bundle extras) {
        Bundle e = extras == null ? new Bundle() : extras;
        run = word(e.getString("run"), "-");
        name = word(e.getString("case"), "unnamed");
        String uses = "," + word(e.getString("do"), "") + ",";
        mic = uses.contains(",mic,");
        camera = uses.contains(",camera,");
        watch = uses.contains(",watch,");
        clipboard = uses.contains(",clip,");
        ops = uses.contains(",ops,");
        clip = word(e.getString("clip"), "none");
        source = word(e.getString("source"), "mic");
        seconds = Math.max(1, Math.min(900, number(e.get("seconds"), 4)));
        mic2 = uses.contains(",mic2,");
        mask = uses.contains(",mask,");
        hold = uses.contains(",hold,");
        at = time(e.getString("at"));
        millis = Math.max(100, Math.min(900_000, number(e.get("millis"), seconds * 1000)));
        pieces = Math.max(1, Math.min(60, number(e.get("pieces"), 1)));
        second = Math.max(0, Math.min(30_000, number(e.get("second"), 2000)));
        secondMillis = 1000 * Math.max(1, Math.min(60, number(e.get("second_seconds"), 5)));
        delay = Math.max(0, Math.min(30_000, number(e.get("delay"), 0)));
        cameraId = e.getString("camera");
        stream = number(e.get("stream"), -1);
        mode = word(e.getString("mode"), "none");
        traffic = word(e.getString("traffic"), "none");
        peer = e.getString("peer");
    }

    static SensorCase of(Bundle extras) {
        return new SensorCase(extras);
    }

    /** A time of the device's clock at most a minute ahead, or 0 for none. */
    private static long time(String value) {
        try {
            long at = value == null ? 0 : Long.parseLong(value);
            return at - System.currentTimeMillis() > 60_000 ? 0 : at;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** The audio source of {@link #source}. */
    int audioSource() {
        switch (source) {
            case "voice": return MediaRecorder.AudioSource.VOICE_COMMUNICATION;
            case "camcorder": return MediaRecorder.AudioSource.CAMCORDER;
            default: return MediaRecorder.AudioSource.MIC;
        }
    }

    /** The audio mode of {@link #mode}, or -1 for none. */
    int audioMode() {
        switch (mode) {
            case "communication": return AudioManager.MODE_IN_COMMUNICATION;
            case "screening": return AudioManager.MODE_CALL_SCREENING;
            case "in_call": return AudioManager.MODE_IN_CALL;
            default: return -1;
        }
    }

    static String sourceName(int source) {
        switch (source) {
            case MediaRecorder.AudioSource.MIC: return "MIC";
            case MediaRecorder.AudioSource.VOICE_COMMUNICATION: return "VOICE_COMMUNICATION";
            case MediaRecorder.AudioSource.CAMCORDER: return "CAMCORDER";
            default: return "SOURCE_" + source;
        }
    }

    static String modeName(int mode) {
        switch (mode) {
            case AudioManager.MODE_NORMAL: return "NORMAL";
            case AudioManager.MODE_RINGTONE: return "RINGTONE";
            case AudioManager.MODE_IN_CALL: return "IN_CALL";
            case AudioManager.MODE_IN_COMMUNICATION: return "IN_COMMUNICATION";
            case AudioManager.MODE_CALL_SCREENING: return "CALL_SCREENING";
            case 5: return "CALL_REDIRECT";
            case 6: return "COMMUNICATION_REDIRECT";
            default: return "MODE_" + mode;
        }
    }

    /** A value made safe for one word of a log line: letters, digits, and . _ - only. */
    private static String word(String value, String otherwise) {
        if (value == null || value.isEmpty()) return otherwise;
        return value.replaceAll("[^A-Za-z0-9._,-]", "_");
    }

    /** An extra given as a number or as text ({@code am start --es} and {@code --ei} alike). */
    private static int number(Object value, int otherwise) {
        if (value instanceof Integer) return (Integer) value;
        if (value instanceof String) {
            try {
                return Integer.parseInt((String) value);
            } catch (NumberFormatException e) {
                return otherwise;
            }
        }
        return otherwise;
    }
}
