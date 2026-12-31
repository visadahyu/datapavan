package org.visadahyu.datapavan.network.internet

import android.Manifest
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import org.visadahyu.datapavan.audit.hasUsageAccess
import org.visadahyu.datapavan.network.LeftOut

/** The phone's own answers for [NewApps]. */
internal object NewAppsPhone {
    /**
     * The apps as they are now that ask for the internet permission, in one question, and those that are not here: Android keeps an entry of an app that is archived or was removed with its data kept, with
     * no word of its permissions, so that it is taken whatever it asks for. Every app: Datapavan Advanced holds QUERY_ALL_PACKAGES, the audit's (ADR 0014), which this library's own manifest does not
     * name.
     */
    @android.annotation.SuppressLint("QueryPermissionsNeeded")
    fun read(packages: PackageManager): List<NewApps.Installed> {
        val flags = PackageManager.GET_PERMISSIONS.toLong() or PackageManager.MATCH_UNINSTALLED_PACKAGES.toLong() or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) PackageManager.MATCH_ARCHIVED_PACKAGES else 0L)
        val all = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packages.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags))
        } else {
            @Suppress("DEPRECATION")
            packages.getInstalledPackages(flags.toInt())
        }
        return all.mapNotNull { one ->
            val app = one.applicationInfo ?: return@mapNotNull null
            val here = app.flags and ApplicationInfo.FLAG_INSTALLED != 0
            if (here && one.requestedPermissions?.contains(Manifest.permission.INTERNET) != true) return@mapNotNull null
            NewApps.Installed(one.packageName, app.uid, one.firstInstallTime, here, phone = app.flags and ApplicationInfo.FLAG_SYSTEM != 0)
        }
    }

    /**
     * What is not limited of the apps [found] new: Datapavan itself, what the user left out of the VPN, and a circumvention tool, by its signing key
     * ([org.visadahyu.datapavan.network.chain.Tools.among]) and not by its name.
     */
    fun never(context: Context, found: List<NewApps.Installed>): Set<String> =
        LeftOut.of(context).apps + context.packageName + org.visadahyu.datapavan.network.chain.Tools.among(context, found.map { it.name })

    /** Which of [apps] usage access says were on the screen since they were installed; none where nothing can be told. One question for all. */
    @android.annotation.SuppressLint("MissingPermission") // PACKAGE_USAGE_STATS: the app's manifest has it, and the user's leave is asked about first.
    fun opened(context: Context, apps: List<NewApps.Installed>, now: Long): Set<String> {
        val from = apps.minOfOrNull { it.since } ?: return emptySet()
        if (!hasUsageAccess(context) || from >= now) return emptySet()
        val used = context.getSystemService(UsageStatsManager::class.java)?.queryAndAggregateUsageStats(from, now) ?: return emptySet()
        return apps.filter { app -> used[app.name]?.let { it.lastTimeUsed >= app.since && it.totalTimeInForeground > 0 } == true }.mapTo(HashSet()) { it.name }
    }

    /**
     * The setting was turned on while no tunnel runs, which would take the list of the apps that are there at its start: taken now, so that what comes from this moment on is new. Off the main thread.
     */
    fun begin(context: Context) {
        val settings = InternetSettings.of(context)
        if (settings.forNew != InternetChoice.Use.ALWAYS && settings.there() == null) settings.welcome(NewApps.find(null, read(context.packageManager)), emptySet())
    }

    /** Whether [packageName] has no screen that its user can open, so that it is never "in use" (decision 7). */
    fun noScreen(packages: PackageManager, packageName: String): Boolean = packages.getLaunchIntentForPackage(packageName) == null
}
