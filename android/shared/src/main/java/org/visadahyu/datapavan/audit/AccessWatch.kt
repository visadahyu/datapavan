package org.visadahyu.datapavan.audit

import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager

/**
 * The four accesses of another app that Android 10 lets no app read (ADR 0059), by the names of their ops. Android 10 does tell any app
 * that one of them changed, and of which package, never what it became
 * (docs/spikes/2026-12-bh8-ops-watch.md).
 */
enum class UnreadOp(val op: String) {
    OVERLAY("android:system_alert_window"),
    USAGE_ACCESS("android:get_usage_stats"),
    INSTALL_UNKNOWN_APPS("android:request_install_packages"),
    VPN("android:activate_vpn"),
    ;

    companion object {
        fun of(op: String?): UnreadOp? = entries.firstOrNull { it.op == op }

        /** Which access a callback of [op] on [packageName] is of; null for Datapavan's own, and for a package this user of the phone has not ([known]). */
        fun told(op: String?, packageName: String?, own: String, known: (String) -> Boolean): UnreadOp? =
            of(op)?.takeIf { packageName != null && packageName != own && known(packageName) }
    }
}

/**
 * Hears of changes to [UnreadOp]s from [begin] to [end], while this process lives. **A change is not a grant:** a switch turned off, a
 * reset, and an app that only asked to install something come the same way. And silence says nothing: what happens at an uninstall,
 * a new install, or with no process is never told.
 */
class AccessWatch(context: Context, private val told: (UnreadOp, packageName: String) -> Unit) {
    private val app = context.applicationContext
    private val ops: AppOpsManager? = app.getSystemService(AppOpsManager::class.java)

    /** Called on a thread of the binder's. */
    private val listener = AppOpsManager.OnOpChangedListener { op, packageName ->
        UnreadOp.told(op, packageName, app.packageName, ::installed)?.let { told(it, packageName) }
    }

    /** [which] of the four, of every package or of [packageName] alone. One that this Android refuses or does not know is left out. */
    fun begin(which: Collection<UnreadOp>, packageName: String? = null) {
        for (access in which) {
            try {
                ops?.startWatchingMode(access.op, packageName, listener)
            } catch (e: SecurityException) {
                android.util.Log.w(TAG, "Android tells no change of ${access.op}", e)
            } catch (e: IllegalArgumentException) {
                android.util.Log.w(TAG, "This Android has no ${access.op}", e)
            }
        }
    }

    fun end() {
        ops?.stopWatchingMode(listener)
    }

    private fun installed(packageName: String): Boolean = try {
        app.packageManager.getApplicationInfo(packageName, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    private companion object {
        const val TAG = "AccessWatch"
    }
}
