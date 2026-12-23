package org.visadahyu.datapavan.audit

import android.Manifest
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import androidx.core.net.toUri
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/**
 * What Android keeps of an app's last install: the installer of record; the app that ran the install with its signing as
 * Android recorded it then, which Android 10 does not tell; and the package source, from Android 13 on.
 */
class InstallSourceRead(
    val installer: String?,
    val initiating: String? = null,
    val initiatingSigning: AppSigning? = null,
    val packageSource: Int? = null,
)

/**
 * Reads who installed an app, for the rule of ADR 0050, decision 1 ([PhoneInstalls]): the audit for its findings, and
 * Datapavan Advanced's network part, in a process of its own, for the mark in "Now" (decision 4). [ownPackage] is
 * Datapavan's own, [manufacturer] what the phone reports as its maker. An installer's facts and the phone's package
 * installer are read once each: a few apps install all the others.
 */
class InstallReader(private val pm: PackageManager, private val ownPackage: String, private val manufacturer: String) {
    private val installers = ConcurrentHashMap<String, Optional<InstallerFacts>>()

    /** The phone's package installer, by what opens an APK and what uninstalls an app ([PhoneInstalls.packageInstallers]). */
    val packageInstallers: Set<String> by lazy {
        listOf(
            Intent(Intent.ACTION_VIEW).setDataAndType("content://org.visadahyu.datapavan/app.apk".toUri(), "application/vnd.android.package-archive"),
            Intent(Intent.ACTION_DELETE, Uri.fromParts("package", ownPackage, null)),
        ).map { pm.defaultActivity(it)?.activityInfo?.packageName }.let(PhoneInstalls::packageInstallers)
    }

    fun source(packageName: String): InstallSourceRead = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pm.getInstallSourceInfo(packageName).let { source ->
                InstallSourceRead(
                    source.installingPackageName, source.initiatingPackageName,
                    // Read only for a store's name: nothing else is judged by its key.
                    source.initiatingPackageSigningInfo?.takeIf { source.initiatingPackageName in Stores.names }?.let(::appSigning),
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) source.packageSource else null,
                )
            }
        } else {
            @Suppress("DEPRECATION")
            InstallSourceRead(pm.getInstallerPackageName(packageName))
        }
    } catch (_: PackageManager.NameNotFoundException) {
        InstallSourceRead(null)
    }

    /** An installer's facts; null when it is not on the phone. */
    fun installerFacts(packageName: String): InstallerFacts? = installers.getOrPut(packageName) {
        val app = try {
            pm.getApplicationInfo(packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return@getOrPut Optional.empty()
        }
        Optional.of(InstallerFacts.of(app.flags, pm.checkPermission(Manifest.permission.INSTALL_PACKAGES, packageName)))
    }.orElse(null)

    /** Where the phone's own software stands in [source], the record of an app that is a system app or not. */
    fun phoneInstall(isSystem: Boolean, source: InstallSourceRead): PhoneInstall? = PhoneInstalls.judge(
        isSystem, source.installer, source.initiating, packageInstallers, Stores.ofMaker(manufacturer), ::installerFacts,
    )

    /** The same of the app [packageName] by its name alone; null when it is not on the phone. */
    fun phoneInstall(packageName: String): PhoneInstall? {
        val app = try {
            pm.getApplicationInfo(packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        // Nothing is said of a system app, so its record is not asked for.
        if (app.flags and ApplicationInfo.FLAG_SYSTEM != 0) return null
        return phoneInstall(isSystem = false, source(packageName))
    }
}

/** The activity that [intent] opens by default, or null when the user has not chosen one. */
fun PackageManager.defaultActivity(intent: Intent): ResolveInfo? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        resolveActivity(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
    } else {
        @Suppress("DEPRECATION")
        resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
    }
