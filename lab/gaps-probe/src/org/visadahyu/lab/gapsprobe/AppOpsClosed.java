package org.visadahyu.lab.gapsprobe;

import android.app.Activity;
import android.app.AppOpsManager;
import android.app.Instrumentation;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * appops-closed: whether this app reaches Android's history of other apps' operations, and whether
 * startWatchingActive tells it of another app's microphone. Steps: "history-..." asks getHistoricalOps,
 * a system API reached by reflection, for the last hour, for every app (sought: the fixture) and, as
 * the control, for this app alone, and records the answer or the first stage that fails (the run names
 * the step after the condition it set, such as a granted permission); "watch" watches the
 * microphone and the camera for 40 seconds, from a foreground service, so that Android neither freezes
 * nor ends this app while the fixture is on screen; "self-mic" records one second with this app's own
 * microphone, the watcher's control. The recording stays in memory and is dropped.
 *
 * G5's control (M1): "history-default" asks for the own history again 30 seconds later ("scope=own-later");
 * {@link Instrumented}, this app's own instrumentation, asks the same history as an instrumented caller, which
 * AOSP's AppOpsService names among the callers it answers. lab/run.sh starts it over adb ("history-instrumented",
 * am instrument), and the step "self-instrument" has this app start it itself, without adb, through
 * Context.startInstrumentation, as any installed app may try: the step it names ("as") then runs in the
 * instrumented process, and this line records whether Android let it start.
 *
 * On a phone (M6, ADR 0048's amendment of 2026-12-22) no question reaches the history of the owner's apps: another app's is asked
 * for the fixture's UID alone ("scope=fixture" in the place of "scope=all"), a count of UIDs is said as 0, 1 or "more", and the
 * watcher, open for a minute since a person taps meanwhile, only counts the callbacks of other apps.
 */
final class AppOpsClosed {
    private static final String FIXTURE = "org.visadahyu.lab.gapsfixture";

    private AppOpsClosed() {}

    /** The steps an instrumented process may run. */
    static final java.util.List<String> INSTRUMENTED_STEPS = java.util.List.of("history-instrumented", "history-self-instrumented",
            "history-self-instrumented-granted");

    static void run(Context context, String step, String as, boolean phone) throws Exception {
        if (step.equals("self-instrument")) selfInstrument(context, as, phone);
        else if (step.startsWith("history")) history(context, step, phone);
        else if (step.equals("watch")) context.startForegroundService(new Intent(context, Watcher.class).putExtra("phone", phone));
        else if (step.equals("self-mic")) GapsProbe.out("appops-closed", step, "recorded bytes=" + recordOneSecond());
    }

    private static void history(Context context, String step, boolean phone) throws Exception {
        int fixture = context.getPackageManager().getPackageUid(FIXTURE, 0);
        GapsProbe.out("appops-closed", step, phone ? "scope=fixture " + few(ask(context, fixture, fixture)) : "scope=all " + ask(context, -1, fixture));
        // On a phone, a step that holds GET_APP_OPS_STATS or is instrumented over adb asks for the fixture's history and nothing else.
        if (phone && !step.equals("history-default") && !step.equals("history-self-instrumented")) return;
        // The control: the same call for this app's own UID only.
        String own = ask(context, Process.myUid(), Process.myUid());
        GapsProbe.out("appops-closed", step, "scope=own " + (phone ? few(own) : own));
        if (step.equals("history-default")) {
            // The same, 30 seconds later: a history written with a delay would open now.
            Thread.sleep(30_000);
            own = ask(context, Process.myUid(), Process.myUid());
            GapsProbe.out("appops-closed", step, "scope=own-later " + (phone ? few(own) : own));
        }
    }

    /** An answer whose count of UIDs, where it is above one, is only "more": how many apps a phone holds is its owner's. */
    static String few(String answer) {
        return answer.replaceAll("\\buids=(?![01]\\b)\\S+", "uids=more");
    }

    /** Starts this app's own instrumentation, without adb, for the step "as"; the process is then started again. */
    private static void selfInstrument(Context context, String as, boolean phone) {
        if (!INSTRUMENTED_STEPS.contains(as)) {
            GapsProbe.out("appops-closed", "self-instrument", "as=" + as + " answer=unknown-step");
            return;
        }
        Bundle arguments = new Bundle();
        arguments.putString("step", as);
        if (phone) arguments.putString("phone", "true");
        try {
            boolean started = context.startInstrumentation(new ComponentName(context, Instrumented.class), null, arguments);
            GapsProbe.out("appops-closed", "self-instrument", "as=" + as + " answer=" + (started ? "started" : "failed"));
        } catch (RuntimeException e) {
            GapsProbe.out("appops-closed", "self-instrument", "as=" + as + " answer=refused error=" + e.getClass().getSimpleName());
        }
    }

    /**
     * This app instrumenting itself: the history asked as an instrumented caller, then the instrumentation ends.
     * Its step comes from its arguments ("step"), one of {@link #INSTRUMENTED_STEPS}.
     */
    public static final class Instrumented extends Instrumentation {
        private String step = "history-instrumented";
        private boolean phone;

        @Override
        public void onCreate(Bundle arguments) {
            super.onCreate(arguments);
            String asked = arguments == null ? null : arguments.getString("step");
            if (asked != null && INSTRUMENTED_STEPS.contains(asked)) step = asked;
            // A phone is one by its hardware too, whoever started this and whatever they left out.
            phone = PhoneMode.hardware() || arguments != null && "true".equals(arguments.getString("phone"));
            start();
        }

        @Override
        public void onStart() {
            try {
                GapsProbe.out("appops-closed", step, "instrumented uid=" + Process.myUid());
                history(getTargetContext(), step, phone);
            } catch (Throwable t) {
                GapsProbe.out("appops-closed", step, "error " + GapsProbe.word(t));
            }
            GapsProbe.out("appops-closed", step, "done");
            finish(Activity.RESULT_OK, new Bundle());
        }
    }

    /** One call of getHistoricalOps for the last hour, for every UID (-1) or one; the first stage that fails. */
    private static String ask(Context context, int uid, int sought) throws InterruptedException {
        AppOpsManager ops = context.getSystemService(AppOpsManager.class);
        String stage = "class";
        try {
            Class<?> builder = Class.forName("android.app.AppOpsManager$HistoricalOpsRequest$Builder");
            stage = "builder";
            long now = System.currentTimeMillis();
            Object request = builder.getConstructor(long.class, long.class).newInstance(now - 3_600_000L, now);
            if (uid >= 0) {
                stage = "uid";
                builder.getMethod("setUid", int.class).invoke(request, uid);
            }
            stage = "build";
            request = builder.getMethod("build").invoke(request);
            stage = "method";
            Method get = AppOpsManager.class.getMethod("getHistoricalOps", request.getClass(), Executor.class, Consumer.class);
            stage = "call";
            CountDownLatch answered = new CountDownLatch(1);
            Object[] answer = new Object[1];
            Consumer<Object> callback = result -> {
                answer[0] = result;
                answered.countDown();
            };
            get.invoke(ops, request, (Executor) Runnable::run, callback);
            if (!answered.await(10, TimeUnit.SECONDS)) return "answer=none stage=wait";
            if (answer[0] == null) return "answer=empty stage=result";
            stage = "read";
            Object uids = answer[0].getClass().getMethod("getUidCount").invoke(answer[0]);
            Object found = answer[0].getClass().getMethod("getUidOps", int.class).invoke(answer[0], sought);
            return "answer=opened uids=" + uids + " sought=" + (found == null ? "absent" : "present");
        } catch (InvocationTargetException e) {
            return "answer=refused stage=" + stage + " error=" + e.getCause().getClass().getSimpleName();
        } catch (ReflectiveOperationException e) {
            return "answer=hidden stage=" + stage + " error=" + e.getClass().getSimpleName();
        }
    }

    /** The watcher's foreground service: it runs the watch, then stops. */
    public static final class Watcher extends Service {
        @Override
        public IBinder onBind(Intent intent) {
            return null;
        }

        @Override
        public int onStartCommand(Intent intent, int flags, int startId) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                    new NotificationChannel("gaps", "Gaps probe (lab)", NotificationManager.IMPORTANCE_LOW));
            Notification notification = new Notification.Builder(this, "gaps").setContentTitle("Gaps probe (lab)")
                    .setSmallIcon(android.R.drawable.stat_notify_sync).build();
            if (Build.VERSION.SDK_INT >= 34) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(1, notification);
            new Thread(() -> {
                try {
                    watch(this, intent != null && intent.getBooleanExtra("phone", false));
                } catch (Exception e) {
                    GapsProbe.out("appops-closed", "watch", "error " + GapsProbe.word(e));
                }
                GapsProbe.out("appops-closed", "watch", "done");
                stopSelf();
            }, "gaps-watch").start();
            return START_NOT_STICKY;
        }
    }

    private static void watch(Context context, boolean phone) throws Exception {
        if (Build.VERSION.SDK_INT < 30) {
            // startWatchingActive came with Android 11 (API 30).
            GapsProbe.out("appops-closed", "watch", "ready");
            GapsProbe.out("appops-closed", "watch", "end unavailable=api" + Build.VERSION.SDK_INT);
            return;
        }
        AppOpsManager ops = context.getSystemService(AppOpsManager.class);
        int self = Process.myUid();
        int fixture = context.getPackageManager().getPackageUid(FIXTURE, 0);
        AtomicInteger own = new AtomicInteger();
        AtomicInteger theFixture = new AtomicInteger();
        AtomicInteger other = new AtomicInteger();
        AppOpsManager.OnOpActiveChangedListener listener = (op, uid, packageName, active) -> {
            String who = uid == self ? "own" : uid == fixture ? "fixture" : "other";
            (uid == self ? own : uid == fixture ? theFixture : other).incrementAndGet();
            if (phone && who.equals("other")) return;
            GapsProbe.out("appops-closed", "watch", "callback op=" + op + " who=" + who + " active=" + active);
        };
        ops.startWatchingActive(new String[] {AppOpsManager.OPSTR_RECORD_AUDIO, AppOpsManager.OPSTR_CAMERA},
                Runnable::run, listener);
        GapsProbe.out("appops-closed", "watch", "ready");
        Thread.sleep(phone ? 60_000 : 40_000);
        ops.stopWatchingActive(listener);
        GapsProbe.out("appops-closed", "watch", "end own=" + own + " fixture=" + theFixture + " other=" + other);
    }

    private static int recordOneSecond() {
        int rate = 16_000;
        byte[] second = new byte[rate * 2];
        int size = Math.max(AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), second.length);
        AudioRecord recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, size);
        int total = 0;
        try {
            recorder.startRecording();
            while (total < second.length) {
                int n = recorder.read(second, total, second.length - total);
                if (n <= 0) break;
                total += n;
            }
            recorder.stop();
        } finally {
            recorder.release();
            Arrays.fill(second, (byte) 0);
        }
        return total;
    }
}
