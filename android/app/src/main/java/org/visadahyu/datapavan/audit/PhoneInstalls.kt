package org.visadahyu.datapavan.audit

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/** What Android says of an app that installs others, for [PhoneInstalls]. */
data class InstallerFacts(val isSystem: Boolean, val holdsInstallPackages: Boolean) {
    companion object {
        /** From the installer's `ApplicationInfo.flags` and `PackageManager.checkPermission`'s answer for INSTALL_PACKAGES. */
        fun of(flags: Int, permission: Int) =
            InstallerFacts(flags and ApplicationInfo.FLAG_SYSTEM != 0, permission == PackageManager.PERMISSION_GRANTED)
    }
}

/**
 * Where the phone's own software stands in Android's record of a user app's install (ADR 0050, decision 1). The record is
 * of the last install or update: Android keeps no earlier one, so [installer] put the present version there, and brought
 * the app itself only where it was never updated since ([neverUpdated]).
 */
sealed interface PhoneInstall {
    val installer: String

    /** [installer] ran the install, as Android recorded it (the initiating package, Android 11 and later). */
    data class Ran(override val installer: String) : PhoneInstall

    /**
     * Android names [installer] as the installer of record and no app that ran the install, as Android 10 always does and
     * later versions sometimes. An install over adb can name any app so (adb's option -i), so this never says that the
     * phone's software installed the app.
     */
    data class OnRecord(override val installer: String) : PhoneInstall
}

/**
 * The rule of ADR 0050, decision 1: which user apps the phone's own software installed. It is fixed against what the lab
 * measured on Android 10 to 16 (docs/spikes/2026-12-bh10-install-sources.md); its test runs it over every row
 * (src/test/resources/install-sources.tsv).
 *
 * The phone's own software is a system app that holds INSTALL_PACKAGES and is none of these:
 * - a store: one of [Stores], or a store of this phone's maker ([SystemKeys.makerStores]);
 * - the phone's package installer, which installs what a person opens;
 * - the shell, in whose name an install over adb is recorded from Android 14 on: it is a system app that holds
 *   INSTALL_PACKAGES too, but the install came from a computer.
 */
object PhoneInstalls {
    /** Whose name Android 14 and later record for every install by the shell's or root's user, whatever was asked. */
    const val SHELL = "com.android.shell"

    /**
     * Android's own set-up of a phone for work, which downloads and installs the app that manages the phone or its work
     * profile. It is part of the phone's software, but a person chose that app, not the maker or an operator.
     */
    const val WORK_SETUP = "com.android.managedprovisioning"

    /** The system's chooser among several apps, which `resolveActivity` names where the user has set no default. */
    private const val CHOOSER = "android"

    /**
     * The phone's package installer, from the apps [resolved] to open an APK and to uninstall an app: one package on every
     * image the lab measured, two where the user chose another app to open APKs. The chooser stands for neither.
     */
    fun packageInstallers(resolved: List<String?>): Set<String> = resolved.filterNotNull().filterTo(linkedSetOf()) { it != CHOOSER }

    /**
     * [installer] is the installer of record and [initiating] the app that ran the install, null where Android names none.
     * [facts] gives an installer's facts, null when it is not on the phone. Nothing is said of a system app, nor where the
     * phone's package installer was not found ([packageInstallers] is empty), since every opened APK would then count.
     */
    fun judge(
        isSystem: Boolean,
        installer: String?,
        initiating: String?,
        packageInstallers: Set<String>,
        makerStores: Set<String>,
        facts: (String) -> InstallerFacts?,
    ): PhoneInstall? {
        if (isSystem || packageInstallers.isEmpty()) return null
        fun phoneSoftware(name: String): Boolean =
            name != SHELL && name !in Stores.names && name !in makerStores && name !in packageInstallers &&
                facts(name)?.let { it.isSystem && it.holdsInstallPackages } == true
        return when {
            initiating != null -> if (phoneSoftware(initiating)) PhoneInstall.Ran(initiating) else null
            installer != null && phoneSoftware(installer) -> PhoneInstall.OnRecord(installer)
            else -> null
        }
    }

    /**
     * Whether the app is as its first install left it: Android gives both dates the same moment then, on every version the
     * lab measured, and an update changes the second alone.
     */
    fun neverUpdated(app: AppFacts): Boolean = app.firstInstall == app.lastUpdate
}
