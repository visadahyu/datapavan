package org.visadahyu.datapavan.audit

import org.junit.Assert.assertEquals
import org.junit.Test

class StoresTest {
    private val shell = PhoneInstalls.SHELL

    @Test
    fun anAppFromAStoreNamesTheStoreNotItsPackage() {
        fun from(store: String, label: String? = null) = InstallSource.of(false, store, label, initiating = store)
        assertEquals(InstallSource.FromStore("Google Play"), from("com.android.vending", "Google Play Store"))
        assertEquals(InstallSource.FromStore("Galaxy Store"), from("com.sec.android.app.samsungapps"))
        assertEquals(InstallSource.FromStore("F-Droid"), from("org.fdroid.basic"))
        assertEquals(InstallSource.FromStore("F-Droid"), from("org.fdroid.fdroid.privileged"))
        // The store that ran the install, whatever the record was changed to.
        assertEquals(InstallSource.FromStore("F-Droid"), InstallSource.of(false, "com.example.other", "Other", initiating = "org.fdroid.fdroid"))
        assertEquals(InstallSource.FromStore("F-Droid"), InstallSource.of(false, null, null, initiating = "org.fdroid.fdroid"))
    }

    @Test
    fun aStoreThatIsOnlyOnRecordIsNotSaidToHaveInstalled() {
        assertEquals(InstallSource.StoreOnRecord("Google Play", anotherRan = false), InstallSource.of(false, "com.android.vending", null, initiating = null))
        assertEquals(InstallSource.StoreOnRecord("Google Play", anotherRan = true), InstallSource.of(false, "com.android.vending", null, initiating = shell))
    }

    @Test
    fun anotherInstallerKeepsItsPackageNextToItsOwnLabel() {
        fun by(installer: String, label: String?) = InstallSource.of(false, installer, label, initiating = installer)
        assertEquals(InstallSource.ByApp("Files", "com.google.android.documentsui"), by("com.google.android.documentsui", "Files"))
        // A label is the app's own choice: one that names a store still comes with the real package.
        assertEquals(InstallSource.ByApp("Google Play", "com.example.fake"), by("com.example.fake", "Google Play"))
        assertEquals(InstallSource.ByApp(null, "com.example.gone"), by("com.example.gone", null))
        assertEquals(InstallSource.ByApp(null, "com.example.bare"), by("com.example.bare", "com.example.bare"))
    }

    @Test
    fun noInstallerIsAnUnknownSourceForUserAppsAndTheFactoryForSystemApps() {
        assertEquals(InstallSource.Unknown, InstallSource.of(false, null, null, null))
        assertEquals(InstallSource.Unknown, InstallSource.of(false, null, null, initiating = shell))
        assertEquals(InstallSource.Preinstalled, InstallSource.of(true, null, null, null))
        assertEquals(InstallSource.PreinstalledWith("Google Play"), InstallSource.of(true, "com.android.vending", null, null))
        assertEquals(InstallSource.PreinstalledWith("com.example.setup"), InstallSource.of(true, "com.example.setup", "Setup", null))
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

    /** Every row the lab measured (install-sources.tsv), with the lab's ordinary store as the one store known. */
    @Test
    fun everyMeasuredInstallSaysOfTheStoreWhatHappened() {
        val lines = javaClass.getResource("/install-sources.tsv")!!.readText().lines().filter { it.isNotBlank() }
        val names = lines.first().split('\t')
        val rows = lines.drop(1).map { names.zip(it.split('\t')).toMap() }
        assertEquals(80, rows.size)
        val stores = setOf("org.visadahyu.lab.installsource.store")
        for (row in rows) {
            fun name(column: String) = row.getValue(column).takeIf { it != "null" && it != "unavailable" }
            val named = row.getValue("sdk").toInt() >= 34
            val expected = when (val case = row.getValue("case")) {
                "store", "store-again", "store-renamed", "adb-then-store", "system-then-store" -> StoreRecord.RAN
                // Over adb with the store's name: known from Android 14 on, and before told only as not confirmed.
                "adb-names-store" -> if (named) StoreRecord.ANOTHER_RAN else StoreRecord.UNCONFIRMED
                // An app that holds INSTALL_PACKAGES could write the store's name from Android 14 on; before, its own stood.
                "system-names-store" -> if (named) StoreRecord.ANOTHER_RAN else StoreRecord.NONE
                "adb", "adb-again", "opened", "opened-again", "store-gone", "store-then-adb", "adb-names-system", "system", "store-then-system" ->
                    StoreRecord.NONE
                else -> error("no expectation for the case $case")
            }
            assertEquals("Android ${row["android"]}, ${row["case"]}", expected, StoreRecord.of(name("installing"), name("initiating"), stores))
        }
    }
}
