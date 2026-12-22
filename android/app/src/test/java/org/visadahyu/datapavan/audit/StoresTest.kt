package org.visadahyu.datapavan.audit

import org.junit.Assert.assertEquals
import org.junit.Test

class StoresTest {
    private val shell = PhoneInstalls.SHELL

    private fun of(installer: String?, initiating: String?, label: String? = null, isSystem: Boolean = false) =
        InstallSource.of(isSystem, installer, initiating) { name -> label.takeIf { name == installer || name == initiating } }

    @Test
    fun anAppFromAStoreNamesTheStoreNotItsPackage() {
        fun from(store: String, label: String? = null) = of(store, store, label)
        assertEquals(InstallSource.FromStore("Google Play"), from("com.android.vending", "Google Play Store"))
        assertEquals(InstallSource.FromStore("Galaxy Store"), from("com.sec.android.app.samsungapps"))
        assertEquals(InstallSource.FromStore("F-Droid"), from("org.fdroid.basic"))
        assertEquals(InstallSource.FromStore("F-Droid"), from("org.fdroid.fdroid.privileged"))
        // The store that ran the install, whatever the record was changed to.
        assertEquals(InstallSource.FromStore("F-Droid"), of("com.example.other", "org.fdroid.fdroid", "Other"))
        assertEquals(InstallSource.FromStore("F-Droid"), of(null, "org.fdroid.fdroid"))
    }

    @Test
    fun anInstallerThatIsOnlyOnRecordIsNotSaidToHaveInstalled() {
        assertEquals(InstallSource.OnRecord("Google Play", null, "com.android.vending"), of("com.android.vending", null))
        assertEquals(InstallSource.OnRecord(null, "Agent", "com.example.agent"), of("com.example.agent", null, "Agent"))
        // Another app ran it, and the page says which, whatever name is on the record.
        for (record in listOf("com.android.vending", "com.example.agent", null)) {
            assertEquals(InstallSource.ByDebugging, of(record, shell, "Any"))
            assertEquals(InstallSource.ByApp(null, "com.example.files"), of(record, "com.example.files"))
        }
    }

    @Test
    fun anotherInstallerKeepsItsPackageNextToItsOwnLabel() {
        fun by(installer: String, label: String?) = of(installer, installer, label)
        assertEquals(InstallSource.ByApp("Files", "com.google.android.documentsui"), by("com.google.android.documentsui", "Files"))
        // A label is the app's own choice: one that names a store still comes with the real package.
        assertEquals(InstallSource.ByApp("Google Play", "com.example.fake"), by("com.example.fake", "Google Play"))
        assertEquals(InstallSource.OnRecord(null, "Google Play", "com.example.fake"), of("com.example.fake", null, "Google Play"))
        assertEquals(InstallSource.ByApp(null, "com.example.gone"), by("com.example.gone", null))
        assertEquals(InstallSource.ByApp(null, "com.example.bare"), by("com.example.bare", "com.example.bare"))
    }

    @Test
    fun noInstallerIsAnUnknownSourceForUserAppsAndTheFactoryForSystemApps() {
        assertEquals(InstallSource.Unknown, of(null, null))
        assertEquals(InstallSource.Preinstalled, of(null, null, isSystem = true))
        assertEquals(InstallSource.PreinstalledWith("Google Play"), of("com.android.vending", null, isSystem = true))
        assertEquals(InstallSource.PreinstalledWith("com.example.setup"), of("com.example.setup", null, "Setup", isSystem = true))
    }

    private fun app(installer: String?, initiating: String? = installer, phoneInstall: PhoneInstall? = null) = AppFacts(
        packageName = "org.example.app", label = "Example", isSystem = false, enabled = true, installer = installer,
        firstInstall = 0, lastUpdate = 0, grantedDangerous = emptyList(), sensors = emptySet(), special = emptySet(),
        isVpnApp = false, vpnAuthorised = false, phoneInstall = phoneInstall, initiating = initiating,
    )

    @Test
    fun theStoresThatNameAnAppAreTheStoresTheRulesTrust() {
        Stores.names.keys.forEach { assertEquals(it, emptyList<FindingKind>(), Rules.forApp(app(it))) }
        assertEquals(listOf(FindingKind.UNKNOWN_SOURCE), Rules.forApp(app("com.example.files")))
        assertEquals(listOf(FindingKind.UNKNOWN_SOURCE), Rules.forApp(app(null)))
    }

    @Test
    fun aStoreIsBelievedOnlyWhereItRanTheInstall() {
        for (store in Stores.names.keys) {
            // Over adb, or by any app that wrote the store's name: told, and never "not from a known app store", which the
            // record would contradict on the same page.
            assertEquals(store, listOf(FindingKind.STORE_DID_NOT_INSTALL), Rules.forApp(app(store, initiating = shell)))
            assertEquals(store, listOf(FindingKind.STORE_DID_NOT_INSTALL), Rules.forApp(app(store, initiating = "com.example.files")))
            // The phone's own software that names a store is told as itself.
            val agent = PhoneInstall.Ran("com.example.agent")
            assertEquals(store, listOf(FindingKind.INSTALLED_BY_PHONE), Rules.forApp(app(store, initiating = agent.installer, phoneInstall = agent)))
            // Android names no app that ran it: no finding, since every app of an Android 10 phone is so.
            assertEquals(store, emptyList<FindingKind>(), Rules.forApp(app(store, initiating = null)))
            // The store ran it, and another name was put on the record.
            assertEquals(store, emptyList<FindingKind>(), Rules.forApp(app("com.example.other", initiating = store)))
        }
        // One store that ran it, another on record: from a store.
        assertEquals(emptyList<FindingKind>(), Rules.forApp(app("com.android.vending", initiating = "com.aurora.store")))
        // The plain install over adb stays as it was.
        assertEquals(listOf(FindingKind.UNKNOWN_SOURCE), Rules.forApp(app(null, initiating = shell)))
        assertEquals(Severity.INFO, FindingKind.STORE_DID_NOT_INSTALL.severity)
    }

    @Test
    fun theMakersOwnStoreIsBelievedInTheSameWayOnItsPhones() {
        fun findings(record: StoreRecord, initiating: String?) = Rules.forApp(
            app("com.heytap.market", initiating),
            keys = KeyFacts(systemKey = false, runsAsSystem = false, untrusted = null, origin = Origin.INSTALLED_LATER, trustedStore = record),
        )
        assertEquals(emptyList<FindingKind>(), findings(StoreRecord.RAN, "com.heytap.market"))
        assertEquals(emptyList<FindingKind>(), findings(StoreRecord.UNCONFIRMED, null))
        assertEquals(listOf(FindingKind.STORE_DID_NOT_INSTALL), findings(StoreRecord.ANOTHER_RAN, shell))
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

    /** Every row the lab measured (install-sources.tsv), with the lab's ordinary store as the one store known. */
    @Test
    fun everyMeasuredInstallSaysOfTheStoreWhatHappened() {
        assertEquals(112, rows.size)
        val stores = setOf("org.visadahyu.lab.installsource.store")
        for (row in rows) {
            val sdk = row.getValue("sdk").toInt()
            val expected = when (val case = row.getValue("case")) {
                // Android 10 names no app that ran an install, so its record of a store confirms nothing.
                "store", "store-again", "adb-then-store", "system-then-store" -> if (sdk >= 30) StoreRecord.RAN else StoreRecord.UNCONFIRMED
                "store-renamed" -> if (sdk >= 30) StoreRecord.RAN else StoreRecord.NONE
                // Over adb with the store's name: known from Android 14 on, and before told only as not confirmed.
                "adb-names-store" -> if (sdk >= 34) StoreRecord.ANOTHER_RAN else StoreRecord.UNCONFIRMED
                // An app that holds INSTALL_PACKAGES could write the store's name from Android 14 on; before, its own stood.
                "system-names-store" -> if (sdk >= 34) StoreRecord.ANOTHER_RAN else StoreRecord.NONE
                "adb", "adb-again", "opened", "opened-again", "store-gone", "store-then-adb", "adb-names-system", "system", "store-then-system" ->
                    StoreRecord.NONE
                else -> error("no expectation for the case $case")
            }
            assertEquals("Android ${row["android"]}, ${row["case"]}", expected, StoreRecord.of(row.name("installing"), row.name("initiating"), stores))
        }
    }

    /** The page's line names an app as the one that installed only where it did the last install of the row. */
    @Test
    fun thePagesLineSaysWhoRanEveryMeasuredInstall() {
        val lab = "org.visadahyu.lab.installsource."
        for (row in rows) {
            val sdk = row.getValue("sdk").toInt()
            val step = row.getValue("steps").split(' ').last { it != "rename" && it != "gone" }
            val gone = row.getValue("steps").endsWith("gone")
            val by = when {
                step.startsWith("store") -> InstallSource.ByApp(null, lab + "store")
                step.startsWith("system") -> InstallSource.ByApp(null, lab + "system")
                step.startsWith("open") -> InstallSource.ByApp(null, row.getValue("package_installer"))
                else -> InstallSource.ByDebugging
            }
            val said = InstallSource.of(false, row.name("installing"), row.name("initiating")) { null }
            val name = "Android ${row["android"]}, ${row["case"]}: $said"
            when {
                // Nothing of a store that is gone is told, on any version.
                gone -> assertEquals(name, InstallSource.Unknown, said)
                // Android 14 on names the shell; before, an install over adb has nothing, or the name adb gave.
                sdk >= 34 || sdk >= 30 && by != InstallSource.ByDebugging -> assertEquals(name, by, said)
                row.name("installing") == null -> assertEquals(name, InstallSource.Unknown, said)
                else -> assertEquals(name, InstallSource.OnRecord(null, null, row.name("installing")!!), said)
            }
        }
    }
}
