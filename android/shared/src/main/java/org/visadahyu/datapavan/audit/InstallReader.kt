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
     * How [packageName] came to the phone; null where it is gone, or where there is nothing to say: of a user app only what
     * the phone's own software installed is told. That an app came with the phone is told on every version. Who installed the
     * version the phone has now is asked only where an install can have been: never of a preinstalled app that was not updated,
     * and not below Android 11, which names no app that ran an install.
     */
    fun came(packageName: String): Came? {
        val flags = flags(packageName) ?: return null
        val withPhone = flags and ApplicationInfo.FLAG_SYSTEM != 0
        val updated = flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
        val by = if (android.sdk >= Build.VERSION_CODES.R && (updated || !withPhone)) ranBy(source(packageName)) else null
        return if (withPhone || by is RanBy.PhoneSoftware) Came(withPhone, by) else null
    }

    /** The app that ran the install [source] is of, where Android names one. The rule for the phone's own software is [PhoneInstalls]'. */
    private fun ranBy(source: InstallSourceRead): RanBy? {
        val name = source.initiating ?: return null
        val store = Stores.names[name]
        return when {
            phoneInstall(isSystem = false, source) is PhoneInstall.Ran -> RanBy.PhoneSoftware(name)
            name == PhoneInstalls.SHELL -> RanBy.Debugging
            store != null && Stores.isStore(name, installerFacts(name)?.isSystem == true, source.initiatingSigning) -> RanBy.Store(store)
            else -> RanBy.App(name)
        }
    }
}

/**
 * How an app came to the phone, by Android's record: with it ([withPhone], one of the system's apps, which an update of the
 * system can have added as well), and [by] whom the version it has now was installed, null where Android names nobody or
 * nothing was installed over the version that came. Both can hold, and neither stands for the other.
 */
data class Came(val withPhone: Boolean, val by: RanBy? = null)

/** The app that ran an install, as Android names it: never the installer that is only on record. */
sealed interface RanBy {
    /** The phone's own software ([PhoneInstalls]). */
    data class PhoneSoftware(val packageName: String) : RanBy

    /** One of [Stores], which it is shown to be, by its [name]. */
    data class Store(val name: String) : RanBy

    /** Android's shell, for an install over its debugging (Android 14 and later). */
    data object Debugging : RanBy

    /** Any other app; its [label] on this phone is its own choice, so its package name always shows. */
    data class App(val packageName: String, val label: String? = null) : RanBy
}

/** The activity that [intent] opens by default, or null when the user has not chosen one. */
fun PackageManager.defaultActivity(intent: Intent): ResolveInfo? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        resolveActivity(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
    } else {
        @Suppress("DEPRECATION")
        resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
    }
