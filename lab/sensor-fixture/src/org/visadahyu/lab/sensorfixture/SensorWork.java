package org.visadahyu.lab.sensorfixture;

import android.content.Context;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * What a case does, wherever it runs (the activity, the foreground service, or a receiver in the background), and
 * its lines in logcat under the tag SensorFixture, one per use, each {@code key=value} separated by spaces, times in
 * milliseconds of the wall clock ({@code System.currentTimeMillis}), as the network part's observer stamps its own.
 *
 * <p>A recording is read in 100 ms chunks and dropped at once; the line holds its session, the times around
 * {@code startRecording} and {@code stop}, the silenced state Android gave this app's own recording
 * ({@code AudioRecord.getActiveRecordingConfiguration}, read after each chunk, each change with its time), the bytes
 * read, and how many samples were not zero. A camera is opened, streams to a reader whose frames are closed unread,
 * and is closed; its line holds the times of the open, the first frame and the close.
 */
final class SensorWork {
    static final String TAG = "SensorFixture";

    private SensorWork() {}

    static void out(String line) {
        Log.i(TAG, "fixture " + line);
    }

    static long now() {
        return System.currentTimeMillis();
    }

    /** Whether this build may run here: on an emulator, or anywhere for a build made with --lab-phone. */
    static boolean allowed() {
        if (SensorFlags.LAB_PHONE) return true;
        boolean hardware = Build.HARDWARE.equals("ranchu") || Build.HARDWARE.equals("goldfish");
        boolean qemu = "1".equals(property("ro.boot.qemu")) || "1".equals(property("ro.kernel.qemu"));
        return hardware && qemu;
    }

    private static String property(String name) {
        try {
            Process getprop = new ProcessBuilder("/system/bin/getprop", name).redirectErrorStream(true).start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(getprop.getInputStream()))) {
                String line = reader.readLine();
                return line == null ? "" : line.trim();
            }
        } catch (Exception e) {
            return "";
        }
    }

    /** The start of every line of the case [c] run [where], in the package [context] runs as. */
    static String head(Context context, SensorCase c, String where) {
        return "run=" + c.run + " case=" + c.name + " pkg=" + context.getPackageName() + " where=" + where;
    }

    /** The end of a case: every use done, the traffic stopped and the mode set back. The run waits for this line. */
    static void done(Context context, SensorCase c, String where) {
        out(head(context, c, where) + " kind=done at=" + now());
    }

    static String error(Throwable e) {
        String message = String.valueOf(e.getMessage()).replaceAll("\\s+", "_");
        if (message.length() > 120) message = message.substring(0, 120);
        return e.getClass().getSimpleName() + ":" + message;
    }

    /** Runs the case's uses at once, each on a thread of its own, within its mode and traffic; then says done. */
    static void run(Context context, SensorCase c, String where) {
        try {
            sleep(c.delay);
            sleep(c.at - now());
            AudioManager audio = context.getSystemService(AudioManager.class);
            int mode = c.audioMode();
            if (mode >= 0) setMode(context, c, where, audio, mode);
            SensorTraffic traffic = null;
            if (!c.traffic.equals("none")) {
                traffic = SensorTraffic.start(head(context, c, where), c.traffic, c.peer);
                // A lead, so that the traffic's rhythm is there before the first use, as a call's is.
                sleep(1000);
            }
            List<Thread> uses = new ArrayList<>();
            if (c.mic) uses.add(new Thread(() -> {
                for (int piece = 0; piece < c.pieces; piece++) record(context, c, where, 0, c.millis);
            }, "fixture-mic"));
            if (c.mic2) uses.add(new Thread(() -> record(context, c, where, c.second, c.secondMillis), "fixture-mic-2"));
            if (c.camera) uses.add(new Thread(() -> camera(context, c, where), "fixture-camera"));
            if (c.watch) uses.add(new Thread(() -> watch(context, c, where), "fixture-watch"));
            if (c.clipboard) uses.add(new Thread(() -> SensorClip.use(context, c, where), "fixture-clip"));
            if (c.ops) uses.add(new Thread(() -> SensorOps.own(context, c, where), "fixture-ops"));
            if (c.mask) uses.add(new Thread(() -> SensorOps.report(context, c, where, "mask", 1000, 200), "fixture-mask"));
            if (c.hold) uses.add(new Thread(() -> SensorOps.report(context, c, where, "hold", 0, c.millis), "fixture-hold"));
            for (Thread use : uses) use.start();
            for (Thread use : uses) join(use);
            if (traffic != null) {
                sleep(500);
                traffic.stop();
            }
            if (mode >= 0) setMode(context, c, where, audio, AudioManager.MODE_NORMAL);
        } catch (RuntimeException e) {
            out(head(context, c, where) + " kind=case result=failed error=" + error(e));
        } finally {
            done(context, c, where);
        }
    }

    private static void setMode(Context context, SensorCase c, String where, AudioManager audio, int mode) {
        long at = now();
        String error = "";
        try {
            audio.setMode(mode);
        } catch (RuntimeException e) {
            error = " error=" + error(e);
        }
        out(head(context, c, where) + " kind=mode set=" + SensorCase.modeName(mode) + " got="
                + SensorCase.modeName(audio.getMode()) + " at=" + at + error);
    }

    /** Records from the case's source, {@code after} ms into its uses and for {@code millis}, dropping each chunk. */
    static void record(Context context, SensorCase c, String where, int after, int millis) {
        sleep(after);
        int rate = 16_000;
        byte[] chunk = new byte[rate / 10 * 2];
        int source = c.audioSource();
        String head = head(context, c, where) + " kind=mic source=" + SensorCase.sourceName(source);
        AudioRecord recorder = null;
        long start = 0, started = 0, end = 0, stopped = 0, bytes = 0, nonzero = 0;
        int session = -1;
        StringBuilder silenced = new StringBuilder();
        Boolean last = null;
        String error = null;
        try {
            int size = Math.max(AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT),
                    chunk.length * 4);
            recorder = new AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size);
            session = recorder.getAudioSessionId();
            if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                error = "not-initialized";
            } else {
                start = now();
                recorder.startRecording();
                started = now();
                if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                    error = "not-recording";
                } else {
                    long until = started + millis;
                    while (now() < until) {
                        int n = recorder.read(chunk, 0, chunk.length);
                        if (n < 0) {
                            error = "read-" + n;
                            break;
                        }
                        bytes += n;
                        for (int i = 0; i + 1 < n; i += 2) {
                            if (chunk[i] != 0 || chunk[i + 1] != 0) nonzero++;
                        }
                        Arrays.fill(chunk, (byte) 0);
                        AudioRecordingConfiguration own = recorder.getActiveRecordingConfiguration();
                        Boolean now = own == null ? null : own.isClientSilenced();
                        if (!Objects.equals(now, last)) {
                            silenced.append(silenced.length() == 0 ? "" : "|").append(now()).append(':').append(now);
                            last = now;
                        }
                    }
                    end = now();
                    recorder.stop();
                    stopped = now();
                }
            }
        } catch (RuntimeException e) {
            error = error(e);
        } finally {
            if (recorder != null) recorder.release();
            Arrays.fill(chunk, (byte) 0);
        }
        out(head + " session=" + session + " start=" + start + " started=" + started + " end=" + end + " stopped=" + stopped
                + " silenced=" + (silenced.length() == 0 ? "-" : silenced) + " bytes=" + bytes + " nonzero=" + nonzero
                + (error == null ? " result=ok" : " result=refused error=" + error));
    }

    /** Opens the case's camera, streams to a reader for the case's seconds, closing each frame unread, and closes it. */
    static void camera(Context context, SensorCase c, String where) {
        String head = head(context, c, where) + " kind=camera";
        CameraManager cameras = context.getSystemService(CameraManager.class);
        HandlerThread thread = new HandlerThread("fixture-camera-callbacks");
        thread.start();
        Handler handler = new Handler(thread.getLooper());
        CountDownLatch opened = new CountDownLatch(1);
        CountDownLatch configured = new CountDownLatch(1);
        CountDownLatch closed = new CountDownLatch(1);
        AtomicLong openedAt = new AtomicLong(), firstFrame = new AtomicLong(), closedAt = new AtomicLong(), frames = new AtomicLong();
        CameraDevice[] device = {null};
        // Why the camera did not open (the use was refused), and why an opened camera did not stream (a fault of the
        // emulated camera or of this app, not a refusal): the observer sees the use from the open, streaming or not.
        String[] failure = {null};
        String[] stream = {null};
        CameraCaptureSession[] capture = {null};
        // Android may open the camera for an app out of sight and cut it a moment later (Android 12 to 16 on the
        // emulators, 2026-12-21): the use happened, from the open to the cut, and is no refusal.
        String[] cut = {null};
        AtomicLong cutAt = new AtomicLong();
        String id = "-";
        long open = 0, streaming = 0, idle = 0, close = 0;
        ImageReader reader = null;
        try {
            id = c.cameraId != null ? c.cameraId : firstBack(cameras);
            open = now();
            cameras.openCamera(id, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice camera) {
                    openedAt.set(now());
                    device[0] = camera;
                    opened.countDown();
                }

                @Override
                public void onDisconnected(CameraDevice camera) {
                    if (device[0] != null) {
                        cut[0] = "disconnected";
                        cutAt.set(now());
                    } else {
                        failure[0] = "disconnected";
                    }
                    camera.close();
                    opened.countDown();
                }

                @Override
                public void onError(CameraDevice camera, int code) {
                    if (device[0] != null) {
                        cut[0] = "error-" + code;
                        cutAt.set(now());
                    } else {
                        failure[0] = "error-" + code;
                    }
                    camera.close();
                    opened.countDown();
                }

                @Override
                public void onClosed(CameraDevice camera) {
                    closedAt.set(now());
                    closed.countDown();
                }
            }, handler);
            if (!opened.await(10, TimeUnit.SECONDS)) failure[0] = "open-timeout";
            if (device[0] != null && failure[0] == null) {
                reader = ImageReader.newInstance(320, 240, ImageFormat.YUV_420_888, 2);
                reader.setOnImageAvailableListener(r -> {
                    Image image = r.acquireLatestImage();
                    if (image != null) {
                        firstFrame.compareAndSet(0, now());
                        frames.incrementAndGet();
                        image.close();
                    }
                }, handler);
                CameraDevice camera = device[0];
                ImageReader target = reader;
                @SuppressWarnings("deprecation")
                Runnable create = () -> {
                    try {
                        camera.createCaptureSession(Collections.singletonList(target.getSurface()),
                                new CameraCaptureSession.StateCallback() {
                                    @Override
                                    public void onConfigured(CameraCaptureSession session) {
                                        capture[0] = session;
                                        try {
                                            CaptureRequest.Builder request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                            request.addTarget(target.getSurface());
                                            session.setRepeatingRequest(request.build(), null, handler);
                                        } catch (Exception e) {
                                            stream[0] = "repeat-" + error(e);
                                        }
                                        configured.countDown();
                                    }

                                    @Override
                                    public void onConfigureFailed(CameraCaptureSession session) {
                                        stream[0] = "configure-failed";
                                        configured.countDown();
                                    }
                                }, handler);
                    } catch (Exception e) {
                        stream[0] = "session-" + error(e);
                        configured.countDown();
                    }
                };
                if (c.stream != 0) {
                    create.run();
                    configured.await(10, TimeUnit.SECONDS);
                    streaming = now();
                }
                if (c.stream > 0) {
                    sleep(c.stream);
                    // Held open and idle from here on: no request repeats, and the last ones are dropped.
                    if (capture[0] != null) {
                        capture[0].stopRepeating();
                        capture[0].abortCaptures();
                    }
                    idle = now();
                }
                sleep(Math.max(0, open + c.millis - now()));
                close = now();
                camera.close();
                closed.await(5, TimeUnit.SECONDS);
            }
        } catch (Exception e) {
            if (device[0] == null) failure[0] = error(e);
            else stream[0] = error(e);
        } finally {
            if (device[0] != null && close == 0) {
                close = now();
                device[0].close();
                try {
                    closed.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            if (reader != null) reader.close();
            thread.quitSafely();
        }
        out(head + " camera=" + id + " open=" + open + " opened=" + openedAt.get() + " streaming=" + streaming
                + " first_frame=" + firstFrame.get() + " close=" + close + " closed=" + closedAt.get() + " frames=" + frames.get()
                + " idle=" + idle + " stream=" + (stream[0] == null ? "ok" : stream[0])
                + " cut=" + (cut[0] == null ? "-" : cut[0]) + " cut_at=" + cutAt.get()
                + (failure[0] == null && device[0] != null ? " result=ok" : " result=refused error=" + failure[0]));
    }

    /**
     * Logs, for the case's seconds, what Android tells any app with no permission and names no app by: each camera's
     * availability and torch, and the list of recordings (session, source, silenced). For the lab's phone, where the
     * network part's observer cannot run beside the edition installed there: the torch's and face unlock's cases.
     */
    static void watch(Context context, SensorCase c, String where) {
        String head = head(context, c, where) + " kind=watch";
        CameraManager cameras = context.getSystemService(CameraManager.class);
        AudioManager audio = context.getSystemService(AudioManager.class);
        HandlerThread thread = new HandlerThread("fixture-watch-callbacks");
        thread.start();
        Handler handler = new Handler(thread.getLooper());
        CameraManager.AvailabilityCallback availability = new CameraManager.AvailabilityCallback() {
            @Override
            public void onCameraAvailable(String id) {
                out(head + " event=camera camera=" + id + " available=true at=" + now());
            }

            @Override
            public void onCameraUnavailable(String id) {
                out(head + " event=camera camera=" + id + " available=false at=" + now());
            }
        };
        CameraManager.TorchCallback torch = new CameraManager.TorchCallback() {
            @Override
            public void onTorchModeChanged(String id, boolean enabled) {
                out(head + " event=torch camera=" + id + " state=" + (enabled ? "on" : "off") + " at=" + now());
            }

            @Override
            public void onTorchModeUnavailable(String id) {
                out(head + " event=torch camera=" + id + " state=unavailable at=" + now());
            }
        };
        AudioManager.AudioRecordingCallback recordings = new AudioManager.AudioRecordingCallback() {
            @Override
            public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
                StringBuilder list = new StringBuilder();
                for (AudioRecordingConfiguration config : configs) {
                    list.append(list.length() == 0 ? "" : ",").append(config.getClientAudioSessionId()).append(':')
                            .append(SensorCase.sourceName(config.getClientAudioSource())).append(':').append(config.isClientSilenced());
                }
                out(head + " event=recordings list=" + (list.length() == 0 ? "-" : list) + " at=" + now());
            }
        };
        out(head + " event=start mode=" + SensorCase.modeName(audio.getMode()) + " at=" + now());
        cameras.registerAvailabilityCallback(availability, handler);
        cameras.registerTorchCallback(torch, handler);
        audio.registerAudioRecordingCallback(recordings, handler);
        sleep(c.seconds * 1000L);
        cameras.unregisterAvailabilityCallback(availability);
        cameras.unregisterTorchCallback(torch);
        audio.unregisterAudioRecordingCallback(recordings);
        thread.quitSafely();
        out(head + " event=end mode=" + SensorCase.modeName(audio.getMode()) + " at=" + now());
    }

    /** The first camera facing back that Android lists, or the first of any. */
    private static String firstBack(CameraManager cameras) throws Exception {
        String[] ids = cameras.getCameraIdList();
        for (String id : ids) {
            Integer facing = cameras.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
            if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) return id;
        }
        if (ids.length == 0) throw new IllegalStateException("no-camera");
        return ids[0];
    }

    static void sleep(long ms) {
        if (ms <= 0) return;
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void join(Thread thread) {
        try {
            thread.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
