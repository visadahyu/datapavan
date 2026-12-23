package org.visadahyu.datapavan.network.activity

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import org.visadahyu.datapavan.audit.InstallReader
import org.visadahyu.datapavan.audit.PhoneInstall

/**
 * The apps behind a UID, as "Now" and the history name them (ADR 0046, decision 2 (d)): the label of the
 * packages that hold it, all of them where several share one UID, which count together (decision 5); none
 * for a UID no package holds now (an app since removed) or for flows Android named no app for. Read once
 * per UID while the view is open, since a package installed again gets a new UID, and again only where an update changed
 * it ([renewed]). With the names, the packages whose version the phone's own software installed (ADR 0050, decision 4), by
 * the audit's own rule ([InstallReader]).
 */
internal class AppNames(
    private val packagesFor: (Int) -> List<String>,
    private val labelOf: (String) -> String?,
    private val installedAt: (String) -> Long?,
    private val updatedAt: (String) -> Long? = { null },
    /** A new reader of the app of the phone's own software that installed a package, if one did ([InstallReader.ran]). */
    private val newReader: () -> (String) -> PhoneInstall.Ran? = { { null } },
) {
    /**
     * A UID's apps: the label to show, the packages by name, when the first of them was installed, when each was last
     * updated, and which of them the phone's own software installed.
     */
    data class Named(
        val uid: Int?,
        val label: String?,
        val packages: List<String>,
        val installedAt: Long?,
        val updatedAt: Map<String, Long> = emptyMap(),
        val installs: Map<String, PhoneInstall.Ran> = emptyMap(),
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
    private var ranBy = newReader()

    fun of(uid: Int?): Named = known.getOrPut(uid) { read(uid) }

    /**
     * The apps of [uids] that changed since they were read, read again: an app updated, or another one with its UID. For the
     * others two calls are made, and no label is loaded. An app since removed keeps the name its row has, and nothing is
     * said any more of the version it had.
     */
    fun renewed(uids: Collection<Int?>): Map<Int?, Named> {
        // What the reader keeps of the installers may have changed with them.
        ranBy = newReader()
        return uids.mapNotNull { uid ->
            val old = known[uid] ?: return@mapNotNull null
            val packages = uid?.let(packagesFor).orEmpty().sorted()
            val now = when {
                packages.isEmpty() -> old.copy(installs = emptyMap())
                packages == old.packages && packages.all { updatedAt(it) == old.updatedAt[it] } -> old
                else -> read(uid)
            }
            if (now == old) null else uid to now.also { known[uid] = it }
        }.toMap()
    }

    private fun read(uid: Int?): Named {
        if (uid == null) return Named(null, null, emptyList(), null)
        val packages = packagesFor(uid).sorted()
        val labels = packages.map { labelOf(it) ?: it }
        // The label first in the alphabet names the row; every package is listed under it.
        val label = labels.minByOrNull { it.lowercase() }
        val installed = packages.mapNotNull(installedAt).minOrNull()
        val updated = packages.mapNotNull { name -> updatedAt(name)?.let { name to it } }.toMap()
        val installs = packages.mapNotNull { name -> ranBy(name)?.let { name to it } }.toMap()
        return Named(uid, label, packages, installed, updated, installs)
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
            installedAt = { name -> packageManager.info(name)?.firstInstallTime },
            updatedAt = { name -> packageManager.info(name)?.lastUpdateTime },
            newReader = { InstallReader(packageManager, ownPackage, Build.MANUFACTURER.orEmpty())::ran },
        )

        private fun PackageManager.info(name: String): PackageInfo? = try {
            getPackageInfo(name, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }
}
