package org.visadahyu.datapavan.audit

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rule of ADR 0050, decision 1, over every row the lab measured (install-sources.tsv, made by
 * lab/install-sources/check.py; docs/spikes/2026-12-bh10-install-sources.md), and what the rows cannot hold.
 */
class PhoneInstallsTest {
    private val system = "org.visadahyu.lab.installsource.system"
    private val shell = "com.android.shell"
    private val installer = "com.google.android.packageinstaller"

    private val rows: List<Map<String, String>> = run {
        val lines = javaClass.getResource("/install-sources.tsv")!!.readText().lines().filter { it.isNotBlank() }
        val names = lines.first().split('\t')
        lines.drop(1).map { names.zip(it.split('\t')).toMap() }
    }

    private fun Map<String, String>.name(column: String): String? = getValue(column).takeIf { it != "null" && it != "unavailable" }

    private fun judge(row: Map<String, String>): PhoneInstall? = PhoneInstalls.judge(
        isSystem = false, installer = row.name("installing"), initiating = row.name("initiating"),
        packageInstallers = setOf(row.getValue("package_installer")), makerStores = emptySet(),
        facts = { name ->
            listOf("installing", "initiating").firstOrNull { row[it] == name }
                ?.let { InstallerFacts(row["${it}_system"] == "true", row["${it}_holds"] == "true") }
        },
    )

    private fun judge(
        installer: String?,
        initiating: String?,
        isSystem: Boolean = false,
        packageInstallers: Set<String> = setOf(this.installer),
        makerStores: Set<String> = emptySet(),
        facts: InstallerFacts? = InstallerFacts(isSystem = true, holdsInstallPackages = true),
    ) = PhoneInstalls.judge(isSystem, installer, initiating, packageInstallers, makerStores) { facts }

    private fun app(phoneInstall: PhoneInstall?, installer: String?, isSystem: Boolean = false, firstInstall: Long = 5, lastUpdate: Long = 5) = AppFacts(
        packageName = "org.example.app", label = "Example", isSystem = isSystem, enabled = true, installer = installer,
        firstInstall = firstInstall, lastUpdate = lastUpdate, grantedDangerous = emptyList(), sensors = emptySet(), special = emptySet(),
        isVpnApp = false, vpnAuthorised = false, phoneInstall = phoneInstall,
        // As Android 11 and later name it: the phone's software where it ran the install, else the installer itself.
        initiating = when (phoneInstall) {
            is PhoneInstall.Ran -> phoneInstall.installer
            is PhoneInstall.OnRecord -> null
            null -> installer
        },
        initiatingProven = true,
    )

    @Test
    fun `the rows are whole runs, each version with every case`() {
        val byVersion = rows.groupBy { it.getValue("android") }
        assertEquals(setOf("10", "11", "12", "13", "14", "15", "16"), byVersion.keys)
        byVersion.forEach { (version, cases) -> assertEquals(version, 19, cases.map { it.getValue("case") }.toSet().size) }
        assertEquals(133, rows.size)
    }

    @Test
    fun `every measured install is judged as it was made`() {
        for (row in rows) {
            // Android 10 names no app that ran an install: what its record holds is said, and no more.
            val ran = if (row.getValue("sdk").toInt() >= 30) PhoneInstall.Ran(system) else PhoneInstall.OnRecord(system)
            val expected = when (val case = row.getValue("case")) {
                // The lab's own app as a system app that installs with INSTALL_PACKAGES, whatever installer it names, and
                // where it put the present version there after a store had installed the app.
                "system", "system-names-store", "store-then-system" -> ran
                // Over adb, with a system app named as the installer: from Android 14 on the shell is the one that ran it;
                // before, Android names none, and nothing is claimed.
                "adb-names-system" -> if (row.getValue("sdk").toInt() >= 34) null else PhoneInstall.OnRecord(system)
                "adb", "adb-again", "adb-names-store", "store", "store-again", "opened", "opened-again", "store-renamed", "store-gone",
                "store-then-adb", "adb-then-store", "system-then-store", "opened-names-reader", "shell-hidden" -> null
                // A system app without INSTALL_PACKAGES, as a preinstalled browser: the person confirmed the install.
                "preinstalled" -> null
                else -> error("no expectation for the case $case")
            }
            assertEquals("Android ${row["android"]}, ${row["case"]}", expected, judge(row))
        }
    }

    @Test
    fun `an install over adb is never said to be the phone's software's`() {
        val overAdb = rows.filter { it.getValue("steps").removeSuffix(" hide-shell").substringAfterLast(' ').startsWith("adb") }
        assertEquals(6 * 7, overAdb.size)
        for (row in overAdb) {
            assertFalse("Android ${row["android"]}, ${row["case"]}", judge(row) is PhoneInstall.Ran)
            val findings = Rules.forApp(app(judge(row), row.name("installing")).copy(initiating = row.name("initiating")))
            assertFalse("Android ${row["android"]}, ${row["case"]}", FindingKind.INSTALLED_BY_PHONE in findings)
        }
        // From Android 14 on the shell is a system app that may install, as the rows say, so the rule must know it by name.
        val named = overAdb.filter { it["initiating"] == shell }
        assertEquals(setOf("14", "15", "16"), named.map { it.getValue("android") }.toSet())
        assertTrue(named.all { it["initiating_system"] == "true" && it["initiating_holds"] == "true" })
    }

    @Test
    fun `only a system app that may install counts, and it must be on the phone`() {
        assertEquals(PhoneInstall.Ran("com.example.agent"), judge("com.example.agent", "com.example.agent"))
        assertNull(judge("com.example.agent", "com.example.agent", facts = InstallerFacts(isSystem = true, holdsInstallPackages = false)))
        assertNull(judge("com.example.agent", "com.example.agent", facts = InstallerFacts(isSystem = false, holdsInstallPackages = true)))
        assertNull(judge("com.example.agent", "com.example.agent", facts = null))
        // A preinstalled app came with the phone: its line on the page says so.
        assertNull(judge("com.example.agent", "com.example.agent", isSystem = true))
    }

    @Test
    fun `stores, the maker's stores and the phone's package installer do not count`() {
        for (store in Stores.names.keys) assertNull(store, judge(store, store))
        assertNull(judge("com.heytap.market", "com.heytap.market", makerStores = SystemKeys.makerStores("OPPO")))
        assertEquals(PhoneInstall.Ran("com.heytap.market"), judge("com.heytap.market", "com.heytap.market", makerStores = SystemKeys.makerStores("samsung")))
        // F-Droid's Privileged Extension is a system app that holds INSTALL_PACKAGES, and a store.
        assertTrue("org.fdroid.fdroid.privileged" in Stores.names)
        // Samsung's update center is its installer, not a store.
        val center = "com.samsung.android.app.updatecenter"
        assertEquals(PhoneInstall.Ran(center), judge(center, center, makerStores = SystemKeys.makerStores("samsung")))
        assertNull(judge(installer, installer))
        // Where the package installer was not found, every opened APK would count: nothing is said.
        assertNull(judge("com.example.agent", "com.example.agent", packageInstallers = emptySet()))
    }

    @Test
    fun `the app that ran the install decides, and the installer of record only where Android names no other`() {
        assertEquals(PhoneInstall.Ran("com.example.agent"), judge("com.android.vending", "com.example.agent"))
        assertNull(judge("com.example.agent", "com.android.vending"))
        assertNull(judge("com.example.agent", shell))
        assertEquals(PhoneInstall.OnRecord("com.example.agent"), judge("com.example.agent", null))
        assertNull(judge(null, null))
    }

    @Test
    fun `the finding takes the place of the unknown source, and claims nothing where Android does not say who installed`() {
        fun findings(phoneInstall: PhoneInstall?, installer: String?, keys: KeyFacts? = null, isSystem: Boolean = false) =
            Rules.forApp(app(phoneInstall, installer, isSystem), keys = keys)
        val agent = "com.example.agent"
        assertEquals(listOf(FindingKind.INSTALLED_BY_PHONE), findings(PhoneInstall.Ran(agent), agent))
        // Even where the installer named a store, or the maker's own installer vouches for the key.
        assertEquals(listOf(FindingKind.INSTALLED_BY_PHONE), findings(PhoneInstall.Ran(agent), "com.android.vending"))
        val vouched = KeyFacts(systemKey = false, runsAsSystem = false, untrusted = null, origin = Origin.INSTALLED_LATER, trustedStore = StoreRecord.RAN)
        assertEquals(listOf(FindingKind.INSTALLED_BY_PHONE), findings(PhoneInstall.Ran(agent), agent, vouched))
        assertEquals(listOf(FindingKind.PHONE_ON_RECORD), findings(PhoneInstall.OnRecord(agent), agent))
        assertEquals(emptyList<FindingKind>(), findings(PhoneInstall.OnRecord(agent), agent, vouched))
        // As before for ordinary apps, for no installer, and for a store that nothing contradicts.
        assertEquals(listOf(FindingKind.UNKNOWN_SOURCE), findings(null, "com.example.files"))
        assertEquals(listOf(FindingKind.UNKNOWN_SOURCE), findings(null, null))
        assertEquals(emptyList<FindingKind>(), findings(null, "com.android.vending"))
        assertEquals(emptyList<FindingKind>(), findings(null, agent, isSystem = true))
        // Information, never something to look at.
        assertEquals(Severity.INFO, FindingKind.INSTALLED_BY_PHONE.severity)
        assertEquals(Severity.INFO, FindingKind.PHONE_ON_RECORD.severity)
    }

    @Test
    fun `what Android's work set-up installed is told as a person's choice, not the maker's`() {
        val setup = PhoneInstalls.WORK_SETUP
        assertEquals(PhoneInstall.Ran(setup), judge(setup, setup))
        assertEquals(listOf(FindingKind.INSTALLED_BY_WORK_SETUP), Rules.forApp(app(PhoneInstall.Ran(setup), setup)))
    }

    @Test
    fun `an installer is judged by its system flag and its permission, as Android gives them`() {
        val system = ApplicationInfo.FLAG_SYSTEM
        val granted = PackageManager.PERMISSION_GRANTED
        val denied = PackageManager.PERMISSION_DENIED
        assertEquals(InstallerFacts(isSystem = true, holdsInstallPackages = true), InstallerFacts.of(system or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP, granted))
        assertEquals(InstallerFacts(isSystem = true, holdsInstallPackages = false), InstallerFacts.of(system, denied))
        assertEquals(InstallerFacts(isSystem = false, holdsInstallPackages = true), InstallerFacts.of(ApplicationInfo.FLAG_INSTALLED, granted))
        assertEquals(InstallerFacts(isSystem = false, holdsInstallPackages = false), InstallerFacts.of(0, denied))
    }

    @Test
    fun `the chooser is no package installer`() {
        assertEquals(setOf(installer), PhoneInstalls.packageInstallers(listOf(installer, installer)))
        assertEquals(setOf(installer), PhoneInstalls.packageInstallers(listOf("android", installer)))
        assertEquals(setOf("com.example.files", installer), PhoneInstalls.packageInstallers(listOf("com.example.files", installer)))
        assertEquals(emptySet<String>(), PhoneInstalls.packageInstallers(listOf("android", null)))
    }

    @Test
    fun `an app is as first installed only while both dates are the same`() {
        assertTrue(PhoneInstalls.neverUpdated(app(null, null)))
        assertFalse(PhoneInstalls.neverUpdated(app(null, null, lastUpdate = 6)))
    }
}
