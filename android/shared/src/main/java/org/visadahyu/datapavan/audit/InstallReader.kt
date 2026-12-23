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

/** What Android answers of the apps on the phone and their installs, apart from [InstallReader], which reads it. */
interface InstallAnswers {
    /** The Android version, `Build.VERSION.SDK_INT`. */
    val sdk: Int

    /** An app's `ApplicationInfo.flags`; throws NameNotFoundException where it is gone. */
    fun flags(packageName: String): Int

    /** `PackageManager.checkPermission`'s answer for INSTALL_PACKAGES. */
    fun installPermission(packageName: String): Int

    /** Android's record; of an app that is gone, NameNotFoundException, or on Android 10 IllegalArgumentException. */
    fun record(packageName: String): InstallSourceRead

    /** The apps that open an APK and that uninstall an app, by default. */
    fun openers(): List<String?>
}

/** The answers of Android's package manager; [ownPackage] is Datapavan's own. */
private class PackageManagerAnswers(private val pm: PackageManager, private val ownPackage: String) : InstallAnswers {
    override val sdk = Build.VERSION.SDK_INT

    override fun flags(packageName: String): Int = pm.getApplicationInfo(packageName, 0).flags

    override fun installPermission(packageName: String): Int = pm.checkPermission(Manifest.permission.INSTALL_PACKAGES, packageName)

    override fun record(packageName: String): InstallSourceRead =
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

    override fun openers(): List<String?> = listOf(
        Intent(Intent.ACTION_VIEW).setDataAndType("content://org.visadahyu.datapavan/app.apk".toUri(), "application/vnd.android.package-archive"),
        Intent(Intent.ACTION_DELETE, Uri.fromParts("package", ownPackage, null)),
    ).map { pm.defaultActivity(it)?.activityInfo?.packageName }
}

/**
 * Reads who installed an app, for the rule of ADR 0050, decision 1 ([PhoneInstalls]): the audit for its findings, and
 * Datapavan Advanced's network part, in a process of its own, for the mark in "Now" (decision 4). [manufacturer] is what the
 * phone reports as its maker. An installer's facts and the phone's package installer are read once each: a few apps install
 * all the others. An app can go between two answers, so each read takes one that is gone as such, and never throws for it.
 */
class InstallReader(private val android: InstallAnswers, private val manufacturer: String) {
    constructor(pm: PackageManager, ownPackage: String, manufacturer: String) : this(PackageManagerAnswers(pm, ownPackage), manufacturer)

    private val installers = ConcurrentHashMap<String, Optional<InstallerFacts>>()

    /** The phone's package installer, by what opens an APK and what uninstalls an app ([PhoneInstalls.packageInstallers]). */
    val packageInstallers: Set<String> by lazy { PhoneInstalls.packageInstallers(android.openers()) }

    fun source(packageName: String): InstallSourceRead = try {
        android.record(packageName)
    } catch (_: PackageManager.NameNotFoundException) {
        InstallSourceRead(null)
    } catch (_: IllegalArgumentException) {
        // Android 10's "Unknown package", for an app that is gone (AOSP's Settings.getInstallerPackageNameLPr).
        InstallSourceRead(null)
    }

    /** An app's flags, or null when it is not on the phone. */
    private fun flags(packageName: String): Int? = try {
        android.flags(packageName)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /** An installer's facts; null when it is not on the phone. */
    fun installerFacts(packageName: String): InstallerFacts? = installers.getOrPut(packageName) {
        Optional.ofNullable(flags(packageName)?.let { InstallerFacts.of(it, android.installPermission(packageName)) })
    }.orElse(null)

    /** Where the phone's own software stands in [source], the record of an app that is a system app or not. */
    fun phoneInstall(isSystem: Boolean, source: InstallSourceRead): PhoneInstall? = PhoneInstalls.judge(
        isSystem, source.installer, source.initiating, packageInstallers, Stores.ofMaker(manufacturer), ::installerFacts,
    )

    /**
     * The app that ran the install of [packageName], where it is of the phone's own software; null for any other, for a system
     * app and for one that is gone. Below Android 11 nothing is read: Android 10 names no app that ran an install.
     */
    fun ran(packageName: String): PhoneInstall.Ran? {
        if (android.sdk < Build.VERSION_CODES.R) return null
        val flags = flags(packageName) ?: return null
        // Nothing is said of a system app, so its record is not asked for.
        if (flags and ApplicationInfo.FLAG_SYSTEM != 0) return null
        return phoneInstall(isSystem = false, source(packageName)) as? PhoneInstall.Ran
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
