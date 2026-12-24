package org.visadahyu.datapavan.audit

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** How Android's answers of an install are read, by the audit and by the network part (ADR 0050, decisions 1 and 4). */
class InstallReaderTest {
    private val agent = "com.example.agent"
    private val opener = "com.example.packageinstaller"

    /**
     * A phone of [sdk] with [records] by package; [system] are its system apps, [updated] those of them updated since, and
     * [gone] what it throws for a record.
     */
    private inner class Phone(
        override val sdk: Int = 34,
        private val records: Map<String, InstallSourceRead> = emptyMap(),
        private val system: Set<String> = setOf(agent, opener),
        private val gone: Exception? = null,
        private val updated: Set<String> = emptySet(),
    ) : InstallAnswers {
        val asked = mutableListOf<String>()

        override fun flags(packageName: String): Int {
            asked += "flags $packageName"
            if (packageName !in system && packageName !in records) throw PackageManager.NameNotFoundException()
            return (if (packageName in system) ApplicationInfo.FLAG_SYSTEM else 0) or
                (if (packageName in updated) ApplicationInfo.FLAG_UPDATED_SYSTEM_APP else 0)
        }

        override fun installPermission(packageName: String): Int {
            asked += "permission $packageName"
            return if (packageName in system) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        }

        override fun record(packageName: String): InstallSourceRead {
            asked += "record $packageName"
            gone?.let { throw it }
            return records.getValue(packageName)
        }

        override fun openers(): List<String?> = listOf(opener, opener)
    }

    private val byAgent = mapOf("a.b" to InstallSourceRead(agent, agent))
    private val softwares = Came(withPhone = false, by = RanBy.PhoneSoftware(agent))

    @Test
    fun `a user app that the phone's own software installed is told by the app that ran the install`() {
        assertEquals(softwares, InstallReader(Phone(records = byAgent), "Example").came("a.b"))
    }

    @Test
    fun `an app with another installer, or with one that is only on record, is not told`() {
        val records = mapOf(
            "by.opener" to InstallSourceRead(opener, opener), "by.shell" to InstallSourceRead(null, PhoneInstalls.SHELL),
            "by.store" to InstallSourceRead("com.android.vending", "com.android.vending"), "on.record" to InstallSourceRead(agent),
            "nothing" to InstallSourceRead(null), "by.user.app" to InstallSourceRead("nothing", "nothing"),
        )
        val reader = InstallReader(Phone(records = records), "Example")
        for (name in records.keys) assertNull(name, reader.came(name))
    }

    @Test
    fun `a store of this phone's maker is no software that installs by itself`() {
        val market = "com.heytap.market"
        val phone = Phone(records = mapOf("a.b" to InstallSourceRead(market, market)), system = setOf(market, opener))
        assertNull(InstallReader(phone, "OPPO").came("a.b"))
        assertEquals(Came(false, RanBy.PhoneSoftware(market)), InstallReader(phone, "samsung").came("a.b"))
    }

    /** On every version: Android 10 tells it as well as any. */
    @Test
    fun `an app that came with the phone is told so, and one never updated has no record to ask for`() {
        for (sdk in listOf(29, 30, 36)) {
            val phone = Phone(sdk = sdk, records = byAgent, system = setOf("a.b", agent, opener))
            assertEquals("$sdk", Came(withPhone = true, by = null), InstallReader(phone, "Example").came("a.b"))
            assertEquals("$sdk", listOf("flags a.b"), phone.asked)
        }
    }

    @Test
    fun `of one updated since, both are told, that it came with the phone and who installed the update`() {
        val play = "com.android.vending"
        val aurora = "com.aurora.store"
        val cases = mapOf(
            InstallSourceRead(agent, agent) to RanBy.PhoneSoftware(agent),
            InstallSourceRead(play, play) to RanBy.Store("Google Play"),
            // Whatever is on record, the app that ran the install is told.
            InstallSourceRead(play, "com.example.files") to RanBy.App("com.example.files"),
            InstallSourceRead(play, PhoneInstalls.SHELL) to RanBy.Debugging,
            InstallSourceRead(opener, opener) to RanBy.App(opener),
            // A store's name that nothing shows to be the store.
            InstallSourceRead(aurora, aurora) to RanBy.App(aurora),
            InstallSourceRead(play) to null,
            InstallSourceRead(null) to null,
        )
        for ((record, by) in cases) {
            val phone = Phone(records = mapOf("a.b" to record), system = setOf("a.b", agent, opener, play), updated = setOf("a.b"))
            assertEquals("$by", Came(withPhone = true, by = by), InstallReader(phone, "Example").came("a.b"))
        }
    }

    @Test
    fun `Android 10 names nobody who ran an install, and is not asked`() {
        val phone = Phone(sdk = 29, records = byAgent)
        assertNull(InstallReader(phone, "Example").came("a.b"))
        assertEquals(listOf("flags a.b"), phone.asked)
        val updated = Phone(sdk = 29, records = byAgent, system = setOf("a.b", agent, opener), updated = setOf("a.b"))
        assertEquals(Came(withPhone = true, by = null), InstallReader(updated, "Example").came("a.b"))
        assertEquals(listOf("flags a.b"), updated.asked)
        assertEquals(softwares, InstallReader(Phone(sdk = 30, records = byAgent), "Example").came("a.b"))
    }

    /** It can go between its flags and its record: Android 10 then throws another exception than later versions. */
    @Test
    fun `an app that is gone is told as nothing, whatever Android throws for it`() {
        assertNull(InstallReader(Phone(), "Example").came("a.b"))
        for (thrown in listOf(PackageManager.NameNotFoundException(), IllegalArgumentException("Unknown package: a.b"))) {
            val reader = InstallReader(Phone(records = byAgent, gone = thrown), "Example")
            assertNull(reader.came("a.b"))
            val preinstalled = Phone(records = byAgent, system = setOf("a.b", agent, opener), updated = setOf("a.b"), gone = thrown)
            assertEquals(Came(withPhone = true, by = null), InstallReader(preinstalled, "Example").came("a.b"))
            val source = reader.source("a.b")
            assertEquals(listOf(null, null, null, null), listOf(source.installer, source.initiating, source.initiatingSigning, source.packageSource))
        }
    }

    @Test
    fun `an installer that is gone is none of the phone's, and each is read once`() {
        val away = InstallReader(Phone(records = mapOf("a.b" to InstallSourceRead("gone.app", "gone.app"))), "Example")
        assertNull(away.installerFacts("gone.app"))
        assertNull(away.came("a.b"))
        val phone = Phone(records = byAgent + ("c.d" to InstallSourceRead(agent, agent)))
        val reader = InstallReader(phone, "Example")
        reader.came("a.b")
        reader.came("c.d")
        assertEquals(1, phone.asked.count { it == "flags $agent" })
        assertEquals(1, phone.asked.count { it == "permission $agent" })
    }
}
