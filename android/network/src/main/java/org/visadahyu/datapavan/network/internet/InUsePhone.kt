package org.visadahyu.datapavan.network.internet

import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import android.os.SystemClock
import android.os.UserManager
import java.lang.reflect.InvocationTargetException
import org.visadahyu.datapavan.audit.hasUsageAccess
import org.visadahyu.datapavan.network.activity.StateTracker
import org.visadahyu.datapavan.network.activity.UsageStates

/**
 * The phone's own answers for [InUse]. The importance is a system API that Android's lists leave open to reflection, and that asks for the usage access the user gave
 * (spike G0: read in Android 10, 12, 16 and main); where it is missing or refused, [InUse] waits without it.
 */
internal class InUsePhone(private val context: Context) : InUse.Phone {
    private val usage = context.getSystemService(UsageStatsManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val users = context.getSystemService(UserManager::class.java)
    private val manager = context.getSystemService(ActivityManager::class.java)
    private val importance = try {
        ActivityManager::class.java.getMethod("getUidImportance", Int::class.javaPrimitiveType)
    } catch (e: NoSuchMethodException) {
        null
    }

    override fun wall() = System.currentTimeMillis()
    override fun elapsed() = SystemClock.elapsedRealtime()
    override fun knows() = users.isUserUnlocked && hasUsageAccess(context)
    override fun events(from: Long): List<UsageStates.Event>? = StateTracker.read(usage, from, wall() + 1)
    override fun keyboard() = StateTracker.keyboardOf(context, ::uidOf)
    override fun notifies(packageName: String) = StateTracker.mayNotify(context, packageName)
    override fun screenOn() = power.isInteractive

    override fun uidOf(packageName: String): Int? = try {
        @Suppress("DEPRECATION")
        context.packageManager.getApplicationInfo(packageName, 0).uid
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    override fun onScreen(uid: Int): Boolean? = try {
        importance?.let { it.invoke(manager, uid) as Int <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND }
    } catch (e: InvocationTargetException) {
        // Usage access was taken away meanwhile, or this Android refuses the question.
        null
    } catch (e: IllegalAccessException) {
        null
    }

    override fun pause(ms: Long) = SystemClock.sleep(ms)
}
