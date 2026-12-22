package org.visadahyu.datapavan.audit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StoresTest {
    private val shell = PhoneInstalls.SHELL
    private val play = "com.android.vending"

    /** An app whose install [initiating] ran, [proven] what its name says, with [installer] on record. */
    private fun app(
        installer: String?,
        initiating: String? = installer,
        proven: Boolean = initiating in Stores.names,
        phoneInstall: PhoneInstall? = null,
        refuted: Refuted? = null,
        isSystem: Boolean = false,
    ) = AppFacts(
        packageName = "org.example.app", label = "Example", isSystem = isSystem, enabled = true, installer = installer,
        firstInstall = 0, lastUpdate = 0, grantedDangerous = emptyList(), sensors = emptySet(), special = emptySet(),
        isVpnApp = false, vpnAuthorised = false, phoneInstall = phoneInstall, initiating = initiating, initiatingProven = proven, refuted = refuted,
    )

    private fun line(app: AppFacts, label: String? = null) = InstallSource.of(app) { name -> label.takeIf { name == app.installer || name == app.initiating } }

    @Test
    fun aStoreIsTheStoreOnlyAsASystemAppOrByItsKey() {
        val fdroid = "43238d512c1e5eb2d6569f4a3afbf5523418b82e0a3ed1552770abb9a9c9ccab"
        val other = "b".repeat(64)
        fun signed(vararg current: String, history: List<String> = current.toList()) = AppSigning(current.toList(), history, debug = false)
        assertTrue(Stores.isStore("org.fdroid.fdroid", isSystem = false, signing = signed(fdroid)))
        // An app that took the name where the store is not on the phone.
        assertFalse(Stores.isStore("org.fdroid.fdroid", isSystem = false, signing = signed(other)))
        assertFalse(Stores.isStore("org.fdroid.fdroid", isSystem = false, signing = null))
        assertFalse(Stores.isStore("org.fdroid.fdroid", isSystem = false, signing = signed()))
        // Another store's key, or one good signer among several, proves nothing; the key in the lineage does.
        assertFalse(Stores.isStore("com.aurora.store", isSystem = false, signing = signed(fdroid)))
        assertFalse(Stores.isStore("org.fdroid.fdroid", isSystem = false, signing = AppSigning(listOf(fdroid, other), emptyList(), debug = false)))
        assertTrue(Stores.isStore("org.fdroid.fdroid", isSystem = false, signing = signed(other, history = listOf(fdroid, other))))
        // Nobody who uses the phone can put a system app there. The stores with no recorded key are believed as that alone.
        for (store in Stores.names.keys) assertTrue(store, Stores.isStore(store, isSystem = true, signing = signed(other)))
        for (store in listOf("com.sec.android.app.samsungapps", "org.fdroid.fdroid.privileged", "com.huawei.appmarket", "com.xiaomi.market")) {
            assertEquals(store, emptySet<String>(), Stores.certificates[store])
            assertFalse(store, Stores.isStore(store, isSystem = false, signing = signed(fdroid)))
        }
    }

    /** The certificates' record with their sources (data/app-signers/stores.tsv) and the app's list are the same. */
    @Test
    fun theStoresAndTheirCertificatesAreTheRecordedOnes() {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "data/app-signers/stores.tsv") }.first { it.exists() }
        val rows = file.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        assertTrue(rows.all { it.size == 6 && (it[2] == "-" || Regex("[0-9a-f]{64}").matches(it[2])) && it[3].isNotBlank() })
        assertEquals(Stores.names, rows.associate { it[0] to it[1] })
        assertEquals(Stores.certificates, rows.groupBy({ it[0] }, { it[2] }).mapValues { (_, keys) -> keys.filter { it != "-" }.toSet() })
        // A certificate names where it was read.
        assertTrue(rows.filter { it[2] != "-" }.all { it[4] != "-" })
    }

    @Test
    fun anAppFromAStoreNamesTheStoreNotItsPackage() {
        assertEquals(InstallSource.FromStore("Google Play"), line(app(play), "Google Play Store"))
        assertEquals(InstallSource.FromStore("Galaxy Store"), line(app("com.sec.android.app.samsungapps")))
        assertEquals(InstallSource.FromStore("F-Droid"), line(app("org.fdroid.basic")))
        assertEquals(InstallSource.FromStore("F-Droid"), line(app("org.fdroid.fdroid.privileged")))
        // The store that ran the install, whatever the record was changed to.
        assertEquals(InstallSource.FromStore("F-Droid"), line(app("com.example.other", "org.fdroid.fdroid"), "Other"))
        assertEquals(InstallSource.FromStore("F-Droid"), line(app(null, "org.fdroid.fdroid")))
        // An app under the store's name is an app with a package name, not the store.
        assertEquals(InstallSource.ByApp("F-Droid", "org.fdroid.fdroid"), line(app("org.fdroid.fdroid", proven = false), "F-Droid"))
    }

    @Test
    fun anInstallerThatIsOnlyOnRecordIsNotSaidToHaveInstalled() {
        assertEquals(InstallSource.OnRecord("Google Play", null, play), line(app(play, null)))
        assertEquals(InstallSource.OnRecord(null, "Agent", "com.example.agent"), line(app("com.example.agent", null), "Agent"))
        // Another app ran it, and the page says which, whatever name is on the record.
        for (record in listOf(play, "com.example.agent", null)) {
            assertEquals(InstallSource.ByDebugging, line(app(record, shell), "Any"))
            assertEquals(InstallSource.ByApp(null, "com.example.files"), line(app(record, "com.example.files")))
        }
    }

    @Test
    fun anotherInstallerKeepsItsPackageNextToItsOwnLabel() {
        assertEquals(InstallSource.ByApp("Files", "com.google.android.documentsui"), line(app("com.google.android.documentsui"), "Files"))
        // A label is the app's own choice: one that names a store still comes with the real package.
        assertEquals(InstallSource.ByApp("Google Play", "com.example.fake"), line(app("com.example.fake"), "Google Play"))
        assertEquals(InstallSource.OnRecord(null, "Google Play", "com.example.fake"), line(app("com.example.fake", null), "Google Play"))
        assertEquals(InstallSource.ByApp(null, "com.example.gone"), line(app("com.example.gone")))
        assertEquals(InstallSource.ByApp(null, "com.example.bare"), line(app("com.example.bare"), "com.example.bare"))
        assertEquals(InstallSource.Unknown, line(app(null)))
    }

    @Test
    fun aSystemAppsLineFollowsWhoRanItsUpdateToo() {
        fun system(installer: String?, initiating: String? = installer) = line(app(installer, initiating, isSystem = true))
        assertEquals(InstallSource.Preinstalled, system(null))
        assertEquals(InstallSource.PreinstalledUpdated(InstallSource.FromStore("Google Play")), system(play))
        // Over adb with a store's name: never the store.
        assertEquals(InstallSource.PreinstalledUpdated(InstallSource.ByDebugging), system(play, shell))
        assertEquals(InstallSource.PreinstalledUpdated(InstallSource.ByApp(null, "com.example.setup")), system(play, "com.example.setup"))
        assertEquals(InstallSource.PreinstalledUpdated(InstallSource.OnRecord("Google Play", null, play)), system(play, null))
    }

    @Test
    fun theStoresThatNameAnAppAreTheStoresTheRulesTrust() {
        Stores.names.keys.forEach { assertEquals(it, emptyList<FindingKind>(), Rules.forApp(app(it))) }
        assertEquals(listOf(FindingKind.UNKNOWN_SOURCE), Rules.forApp(app("com.example.files")))
        assertEquals(listOf(FindingKind.UNKNOWN_SOURCE), Rules.forApp(app(null)))
    }

    @Test
    fun aStoreIsBelievedOnlyWhereItRanTheInstall() {
        for (store in Stores.names.keys) {
            // By an app that took the store's name.
            assertEquals(store, listOf(FindingKind.STORE_NOT_PROVEN), Rules.forApp(app(store, proven = false)))
            // Over adb, or by any app that wrote the store's name: told, and never "not from a known app store", which the
            // record would contradict on the same page.
            assertEquals(store, listOf(FindingKind.RECORD_OVER_ADB), Rules.forApp(app(store, shell)))
            assertEquals(store, listOf(FindingKind.RECORD_ANOTHER_APP), Rules.forApp(app(store, "com.example.files")))
            // The package installer passes on the name an app gives it with an APK.
            assertEquals(store, listOf(FindingKind.RECORD_ANOTHER_APP), Rules.forApp(app(store, "com.google.android.packageinstaller")))
            // The phone's own software that names a store is told as itself.
            val agent = PhoneInstall.Ran("com.example.agent")
            assertEquals(store, listOf(FindingKind.INSTALLED_BY_PHONE), Rules.forApp(app(store, agent.installer, phoneInstall = agent)))
            // Android names no app that ran it: no finding, since every app of an Android 10 phone is so, unless its source
            // or the dates show that the store did not.
            assertEquals(store, emptyList<FindingKind>(), Rules.forApp(app(store, null)))
            assertEquals(store, listOf(FindingKind.RECORD_REFUTED), Rules.forApp(app(store, null, refuted = Refuted.BY_SOURCE)))
            assertEquals(store, listOf(FindingKind.RECORD_REFUTED_BY_DATES), Rules.forApp(app(store, null, refuted = Refuted.BY_DATES)))
            // The store ran it, and another name was put on the record.
            assertEquals(store, emptyList<FindingKind>(), Rules.forApp(app("com.example.other", store)))
        }
        // One store that ran it, another on record: from a store.
        assertEquals(emptyList<FindingKind>(), Rules.forApp(app(play, "com.aurora.store")))
        // Any name that adb wrote is told, a store's or not; with none it stays an unknown source.
        assertEquals(listOf(FindingKind.RECORD_OVER_ADB), Rules.forApp(app("com.example.agent", shell)))
        assertEquals(listOf(FindingKind.UNKNOWN_SOURCE), Rules.forApp(app(null, shell)))
        // An ordinary app on record that another ran, as a browser and the package installer: an unknown source, as before.
        assertEquals(listOf(FindingKind.UNKNOWN_SOURCE), Rules.forApp(app("com.example.browser", "com.google.android.packageinstaller")))
        // A system app keeps no finding of its source.
        assertEquals(emptyList<FindingKind>(), Rules.forApp(app(play, shell, isSystem = true)))
    }

    /** The levels as the maintainer set them on 2026-12-22 (ADR 0023 and ADR 0050). */
    @Test
    fun theLevelsAreTheMaintainers() {
        val levels = listOf(
            FindingKind.RECORD_OVER_ADB, FindingKind.RECORD_REFUTED, FindingKind.RECORD_REFUTED_BY_DATES, FindingKind.RECORD_ANOTHER_APP,
            FindingKind.STORE_NOT_PROVEN, FindingKind.INSTALLED_BY_WORK_SETUP,
            FindingKind.KEY_UNCONFIRMED, FindingKind.KEY_UNCONFIRMED_OWN, FindingKind.KEY_UNCONFIRMED_UPDATE,
        ).map { it.severity }
        assertEquals(
            listOf(Severity.LOW, Severity.LOW, Severity.INFO, Severity.INFO, Severity.INFO, Severity.INFO, Severity.MEDIUM, Severity.LOW, Severity.INFO),
            levels,
        )
    }

    @Test
    fun theMakersOwnStoreIsBelievedInTheSameWayOnItsPhones() {
        fun findings(record: StoreRecord, initiating: String?, refuted: Refuted? = null) = Rules.forApp(
            app("com.heytap.market", initiating, refuted = refuted),
            keys = KeyFacts(systemKey = false, runsAsSystem = false, untrusted = null, origin = Origin.INSTALLED_LATER, trustedStore = record),
        )
        assertEquals(emptyList<FindingKind>(), findings(StoreRecord.RAN, "com.heytap.market"))
        assertEquals(emptyList<FindingKind>(), findings(StoreRecord.UNCONFIRMED, null))
        assertEquals(listOf(FindingKind.STORE_NOT_PROVEN), findings(StoreRecord.NOT_PROVEN, "com.heytap.market"))
        assertEquals(listOf(FindingKind.RECORD_ANOTHER_APP), findings(StoreRecord.ANOTHER_RAN, "com.example.files"))
        assertEquals(listOf(FindingKind.UNKNOWN_SOURCE), findings(StoreRecord.NONE, "com.heytap.market"))
    }

    @Test
    fun whatEitherSetOfStoresConfirmsHolds() {
        for (one in StoreRecord.entries) {
            assertEquals(StoreRecord.RAN, one.or(StoreRecord.RAN))
            assertEquals(StoreRecord.RAN, StoreRecord.RAN.or(one))
            assertEquals(one, one.or(StoreRecord.NONE))
            assertEquals(one, StoreRecord.NONE.or(one))
        }
    }

    private val rows: List<Map<String, String>> = run {
        val lines = javaClass.getResource("/install-sources.tsv")!!.readText().lines().filter { it.isNotBlank() }
        val names = lines.first().split('\t')
        lines.drop(1).map { names.zip(it.split('\t')).toMap() }
    }

    private fun Map<String, String>.name(column: String) = getValue(column).takeIf { it != "null" && it != "unavailable" }

    /** A row as the app reads it, with the lab's ordinary store as proven as [proven] says. */
    private fun measured(row: Map<String, String>, proven: Boolean = true) =
        app(row.name("installing"), row.name("initiating"), proven = proven).copy(packageSource = row.name("package_source")?.toInt())
            .let { it.copy(refuted = InstallRecords.refuted(it, namedSince = null)) }

    /** Every row the lab measured (install-sources.tsv), with the lab's ordinary store as the one store known. */
    @Test
    fun everyMeasuredInstallSaysOfTheStoreWhatHappened() {
        assertEquals(133, rows.size)
        val stores = setOf("org.visadahyu.lab.installsource.store")
        for (row in rows) {
            val sdk = row.getValue("sdk").toInt()
            val expected = when (val case = row.getValue("case")) {
                // Android 10 names no app that ran an install, so its record of a store confirms nothing.
                "store", "store-again", "adb-then-store", "system-then-store" -> if (sdk >= 30) StoreRecord.RAN else StoreRecord.UNCONFIRMED
                "store-renamed" -> if (sdk >= 30) StoreRecord.RAN else StoreRecord.NONE
                // Over adb with the store's name: known from Android 13 on by the package source, from 14 on by the shell's
                // name too, and before told only as not confirmed. With the shell's package hidden afterwards the source
                // alone tells it on 14; 15 and 16 let nobody hide it.
                "adb-names-store", "shell-hidden" -> if (sdk >= 33) StoreRecord.ANOTHER_RAN else StoreRecord.UNCONFIRMED
                // An app that holds INSTALL_PACKAGES could write the store's name from Android 14 on; before, its own stood.
                "system-names-store" -> if (sdk >= 34) StoreRecord.ANOTHER_RAN else StoreRecord.NONE
                "adb", "adb-again", "opened", "opened-again", "store-gone", "store-then-adb", "adb-names-system", "system", "store-then-system",
                "opened-names-reader", "preinstalled" ->
                    StoreRecord.NONE
                else -> error("no expectation for the case $case")
            }
            val name = "Android ${row["android"]}, ${row["case"]}"
            assertEquals(name, expected, StoreRecord.of(measured(row), stores))
            // The same installs by an app that only took the store's name: never from the store.
            if (expected == StoreRecord.RAN) assertEquals(name, StoreRecord.NOT_PROVEN, StoreRecord.of(measured(row, proven = false), stores))
        }
    }

    /**
     * The package source alone refutes an installer on record, and in the rows only where adb wrote the name: on Android 13,
     * and on 14 where the shell's package was hidden afterwards.
     */
    @Test
    fun theSourceRefutesOnlyWhatAdbWrote() {
        val refuted = rows.filter { measured(it).refuted != null }.map { it.getValue("android") to it.getValue("case") }
        val expected = setOf("13" to "adb-names-store", "13" to "adb-names-system", "13" to "shell-hidden", "14" to "shell-hidden")
        assertEquals(expected, refuted.toSet())
    }

    /** The page's line names an app as the one that installed only where it did the last install of the row. */
    @Test
    fun thePagesLineSaysWhoRanEveryMeasuredInstall() {
        val lab = "org.visadahyu.lab.installsource."
        for (row in rows) {
            val sdk = row.getValue("sdk").toInt()
            val step = row.getValue("steps").split(' ').last { it !in setOf("rename", "gone", "hide-shell") }
            val gone = row.getValue("steps").endsWith("gone")
            val by = when {
                step.startsWith("store") -> InstallSource.ByApp(null, lab + "store")
                step.startsWith("system") -> InstallSource.ByApp(null, lab + "system")
                step.startsWith("open") -> InstallSource.ByApp(null, row.getValue("package_installer"))
                step.startsWith("preinstalled") -> InstallSource.ByApp(null, lab + "preinstalled")
                else -> InstallSource.ByDebugging
            }
            val said = line(measured(row))
            val name = "Android ${row["android"]}, ${row["case"]}: $said"
            when {
                // Nothing of a store that is gone is told, on any version.
                gone -> assertEquals(name, InstallSource.Unknown, said)
                // Android 14 on names the shell; before, and on 14 with the shell's package hidden, an install over adb has
                // nothing, or the name adb gave.
                sdk >= 34 && !(sdk == 34 && row["case"] == "shell-hidden") || sdk >= 30 && by != InstallSource.ByDebugging -> assertEquals(name, by, said)
                row.name("installing") == null -> assertEquals(name, InstallSource.Unknown, said)
                else -> assertEquals(name, InstallSource.OnRecord(null, null, row.name("installing")!!), said)
            }
        }
    }
}
