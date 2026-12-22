package org.visadahyu.lab.sensorfixture;

import android.app.AppOpsManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Process;
import java.lang.reflect.InvocationTargetException;
import java.util.List;

/**
 * BH3's spike: what Android's record of use answers an app that does not hold GET_APP_OPS_STATS, which this one never
 * declares (lab/sensor-fixture/build.sh refuses it), but has entries of its own, since it recorded: a refusal on Android
 * 10 and 11, its own entries alone from 12 on (ADR 0060, the Context). One operation a call, by the system API's name,
 * reached by reflection. Of other apps' entries, if Android gave any, only their number is logged, never a name.
 */
final class SensorOps {
    private static final String[] ASKED = {"android:record_audio", "android:camera", "android:read_clipboard"};

    private SensorOps() {}

    /**
     * Reports of this app itself, through the public API, that it uses the microphone's operation, with no recording:
     * what any app may write into its own entry of the record, to see what the rule that names an app makes of it.
     */
    @SuppressWarnings("deprecation")
    static void report(Context context, SensorCase c, String where, String act, int after, int millis) {
        AppOpsManager ops = context.getSystemService(AppOpsManager.class);
        String head = SensorWork.head(context, c, where) + " kind=report act=" + act;
        SensorWork.sleep(after);
        long at = SensorWork.now();
        try {
            int mode = ops.startOpNoThrow(AppOpsManager.OPSTR_RECORD_AUDIO, Process.myUid(), context.getPackageName());
            SensorWork.sleep(millis);
            if (mode == AppOpsManager.MODE_ALLOWED) ops.finishOp(AppOpsManager.OPSTR_RECORD_AUDIO, Process.myUid(), context.getPackageName());
            SensorWork.out(head + " at=" + at + " end=" + SensorWork.now() + " mode=" + mode
                    + (mode == AppOpsManager.MODE_ALLOWED ? " result=ok" : " result=refused"));
        } catch (RuntimeException e) {
            SensorWork.out(head + " at=" + at + " end=" + SensorWork.now() + " result=failed error=" + SensorWork.error(e));
        }
    }

    static void own(Context context, SensorCase c, String where) {
        AppOpsManager ops = context.getSystemService(AppOpsManager.class);
        boolean holds = context.checkSelfPermission("android.permission.GET_APP_OPS_STATS") == PackageManager.PERMISSION_GRANTED;
        for (String op : ASKED) {
            String head = SensorWork.head(context, c, where) + " kind=ops op=" + op.substring("android:".length()) + " holds=" + holds
                    + " at=" + SensorWork.now();
            try {
                Object answer = AppOpsManager.class.getMethod("getPackagesForOps", String[].class).invoke(ops, (Object) new String[] {op});
                int own = 0, others = 0;
                if (answer != null) {
                    for (Object app : (List<?>) answer) {
                        Object name = app.getClass().getMethod("getPackageName").invoke(app);
                        if (context.getPackageName().equals(name)) own++;
                        else others++;
                    }
                }
                SensorWork.out(head + " result=ok own=" + own + " others=" + others);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getTargetException();
                SensorWork.out(head + " result=" + (cause instanceof SecurityException ? "refused" : "failed") + " error=" + SensorWork.error(cause));
            } catch (ReflectiveOperationException | RuntimeException e) {
                SensorWork.out(head + " result=" + (e instanceof NoSuchMethodException ? "hidden" : "failed") + " error=" + SensorWork.error(e));
            }
        }
    }
}
