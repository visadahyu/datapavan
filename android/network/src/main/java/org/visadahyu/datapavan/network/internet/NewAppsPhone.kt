package org.visadahyu.datapavan.network.internet

import android.Manifest
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import org.visadahyu.datapavan.audit.hasUsageAccess
import org.visadahyu.datapavan.network.LeftOut
import org.visadahyu.datapavan.network.blocking.Coverage

/** The phone's own answers for [NewApps]. */
internal object NewAppsPhone {
    /** Every app's UID, and the packages among them that ask for the internet permission. */
    class Read(val uids: Set<Int>, val asking: List<NewApps.Installed>)

    /**
     * The apps as they are now, in one question. One that is archived, or hidden by its owner, counts as there: it comes back with the time it had. Every app: Datapavan Advanced holds
     * QUERY_ALL_PACKAGES, the audit's (ADR 0014), which this library's own manifest does not name.
     */
    @android.annotation.SuppressLint("QueryPermissionsNeeded")
    fun read(packages: PackageManager): Read {
        val gone = PackageManager.MATCH_UNINSTALLED_PACKAGES.toLong()
        val flags = PackageManager.GET_PERMISSIONS.toLong() or gone or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) PackageManager.MATCH_ARCHIVED_PACKAGES else 0L)
        val all = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packages.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags))
        } else {
            @Suppress("DEPRECATION")
            packages.getInstalledPackages(flags.toInt())
        }
        val uids = all.mapNotNullTo(HashSet()) { it.applicationInfo?.uid }
        val asking = all.mapNotNull { one ->
            one.applicationInfo?.takeIf { one.requestedPermissions?.contains(Manifest.permission.INTERNET) == true }?.let { NewApps.Installed(one.packageName, it.uid, one.firstInstallTime) }
        }
        return Read(uids, asking)
    }

    /**
     * What never counts as new, of [found]: Datapavan itself, what the user left out of the VPN, Google Play services, and a circumvention tool, by its signing key
     * ([org.visadahyu.datapavan.network.chain.Tools.isTool]) and not by its name.
     */
    fun never(context: Context, found: List<NewApps.Installed>): Set<String> =
        LeftOut.of(context).apps + context.packageName + Coverage.PLAY_SERVICES +
            found.map { it.name }.filterTo(HashSet()) { org.visadahyu.datapavan.network.chain.Tools.isTool(context, it) }

    /** Whether usage access says that [app] was on the screen since it was installed; false where nothing can be told. */
    fun opened(context: Context, app: NewApps.Installed, now: Long): Boolean {
        if (!hasUsageAccess(context) || app.since >= now) return false
        val used = context.getSystemService(UsageStatsManager::class.java)?.queryAndAggregateUsageStats(app.since, now)?.get(app.name) ?: return false
        return used.lastTimeUsed >= app.since && used.totalTimeInForeground > 0
    }

    /** Whether [packageName] has no screen that its user can open, so that it is never "in use" (decision 7). */
    fun noScreen(packages: PackageManager, packageName: String): Boolean = packages.getLaunchIntentForPackage(packageName) == null
}
