package org.visadahyu.datapavan.network.activity

import android.content.pm.PackageManager
import android.os.Build
import org.visadahyu.datapavan.audit.InstallReader
import org.visadahyu.datapavan.audit.PhoneInstall

/**
 * The apps behind a UID, as "Now" and the history name them (ADR 0046, decision 2 (d)): the label of the
 * packages that hold it, all of them where several share one UID, which count together (decision 5); none
 * for a UID no package holds now (an app since removed) or for flows Android named no app for. Read once
 * per UID while the view is on the screen, since a package installed again gets a new UID; read [again] when it comes
 * back, since an update may have come another way meanwhile. With the names, where the phone's own software stands in
 * Android's record of each package's install (ADR 0050, decision 4), by the audit's own rule ([InstallReader]).
 */
internal class AppNames(
    private val packagesFor: (Int) -> List<String>,
    private val labelOf: (String) -> String?,
    private val installedAt: (String) -> Long?,
    private val installOf: (String) -> PhoneInstall? = { null },
) {
    /**
     * A UID's apps: the label to show, the packages by name, when the first of them was installed, and the packages in whose
     * install the phone's own software stands.
     */
    data class Named(
        val uid: Int?,
        val label: String?,
        val packages: List<String>,
        val installedAt: Long?,
        val installs: Map<String, PhoneInstall> = emptyMap(),
    ) {
        /** What the row is called by when no package names it. */
        val kind: Kind
            get() = when {
                uid == null -> Kind.UNNAMED
                packages.isNotEmpty() -> Kind.NAMED
                // A UID below the first of apps' is Android's own, root and the system's services among them,
                // not an app since removed (review c1 of W5's third part, screens, nit 7).
                uid < FIRST_APPLICATION_UID -> Kind.SYSTEM
                else -> Kind.REMOVED
            }
    }

    /** By what a UID is named: its packages, Android's own, an app since removed, or no app Android named. */
    enum class Kind { NAMED, SYSTEM, REMOVED, UNNAMED }

    private val known = HashMap<Int?, Named>()

    fun of(uid: Int?): Named = known.getOrPut(uid) { read(uid) }

    /** The apps of [uids] read anew, whatever was known of them. */
    fun again(uids: Collection<Int?>): Map<Int?, Named> {
        known.clear()
        return uids.associateWith(::of)
    }

    private fun read(uid: Int?): Named {
        if (uid == null) return Named(null, null, emptyList(), null)
        val packages = packagesFor(uid).sorted()
        val labels = packages.map { labelOf(it) ?: it }
        // The label first in the alphabet names the row; every package is listed under it.
        val label = labels.minByOrNull { it.lowercase() }
        val installed = packages.mapNotNull(installedAt).minOrNull()
        val installs = packages.mapNotNull { name -> installOf(name)?.let { name to it } }.toMap()
        return Named(uid, label, packages, installed, installs)
    }

    companion object {
        /** `android.os.Process.FIRST_APPLICATION_UID`: UIDs below it are Android's own. */
        const val FIRST_APPLICATION_UID = 10_000

        /** Names read from Android's package manager, for Datapavan's own package [ownPackage]. */
        fun of(packageManager: PackageManager, ownPackage: String): AppNames = AppNames(
            packagesFor = { uid -> packageManager.getPackagesForUid(uid)?.toList().orEmpty() },
            labelOf = { name ->
                try {
                    packageManager.getApplicationLabel(packageManager.getApplicationInfo(name, 0)).toString()
                } catch (e: PackageManager.NameNotFoundException) {
                    null
                }
            },
            installedAt = { name ->
                try {
                    packageManager.getPackageInfo(name, 0).firstInstallTime
                } catch (e: PackageManager.NameNotFoundException) {
                    null
                }
            },
            installOf = InstallReader(packageManager, ownPackage, Build.MANUFACTURER.orEmpty()).let { reader -> { reader.phoneInstall(it) } },
        )
    }
}
