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

    /** A phone of [sdk] with [records] by package; [system] are its system apps, [gone] what it no longer has. */
    private inner class Phone(
        override val sdk: Int = 34,
        private val records: Map<String, InstallSourceRead> = emptyMap(),
        private val system: Set<String> = setOf(agent, opener),
        private val gone: Exception? = null,
    ) : InstallAnswers {
        val asked = mutableListOf<String>()

        override fun flags(packageName: String): Int {
            asked += "flags $packageName"
            if (packageName !in system && packageName !in records) throw PackageManager.NameNotFoundException()
            return if (packageName in system) ApplicationInfo.FLAG_SYSTEM else 0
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

    @Test
    fun `a user app that the phone's own software installed is told by the app that ran the install`() {
        assertEquals(PhoneInstall.Ran(agent), InstallReader(Phone(records = byAgent), "Example").ran("a.b"))
    }

    @Test
    fun `an app with another installer, or with one that is only on record, is not told`() {
        val records = mapOf(
            "by.opener" to InstallSourceRead(opener, opener), "by.shell" to InstallSourceRead(null, PhoneInstalls.SHELL),
            "by.store" to InstallSourceRead("com.android.vending", "com.android.vending"), "on.record" to InstallSourceRead(agent),
            "nothing" to InstallSourceRead(null), "by.user.app" to InstallSourceRead("nothing", "nothing"),
        )
        val reader = InstallReader(Phone(records = records), "Example")
        for (name in records.keys) assertNull(name, reader.ran(name))
    }

    @Test
    fun `a store of this phone's maker is no software that installs by itself`() {
        val market = "com.heytap.market"
        val phone = Phone(records = mapOf("a.b" to InstallSourceRead(market, market)), system = setOf(market, opener))
        assertNull(InstallReader(phone, "OPPO").ran("a.b"))
        assertEquals(PhoneInstall.Ran(market), InstallReader(phone, "samsung").ran("a.b"))
    }

    @Test
    fun `nothing is said of a system app, and its record is not asked for`() {
        val phone = Phone(records = byAgent, system = setOf("a.b", agent, opener))
        assertNull(InstallReader(phone, "Example").ran("a.b"))
        assertEquals(listOf("flags a.b"), phone.asked)
    }

    @Test
    fun `on Android 10 nothing is asked`() {
        val phone = Phone(sdk = 29, records = byAgent)
        assertNull(InstallReader(phone, "Example").ran("a.b"))
        assertEquals(emptyList<String>(), phone.asked)
        assertEquals(PhoneInstall.Ran(agent), InstallReader(Phone(sdk = 30, records = byAgent), "Example").ran("a.b"))
    }

    /** It can go between its flags and its record: Android 10 then throws another exception than later versions. */
    @Test
    fun `an app that is gone is told as nothing, whatever Android throws for it`() {
        assertNull(InstallReader(Phone(), "Example").ran("a.b"))
        for (thrown in listOf(PackageManager.NameNotFoundException(), IllegalArgumentException("Unknown package: a.b"))) {
            val reader = InstallReader(Phone(records = byAgent, gone = thrown), "Example")
            assertNull(reader.ran("a.b"))
            val source = reader.source("a.b")
            assertEquals(listOf(null, null, null, null), listOf(source.installer, source.initiating, source.initiatingSigning, source.packageSource))
        }
    }

    @Test
    fun `an installer that is gone is none of the phone's, and each is read once`() {
        val away = InstallReader(Phone(records = mapOf("a.b" to InstallSourceRead("gone.app", "gone.app"))), "Example")
        assertNull(away.installerFacts("gone.app"))
        assertNull(away.ran("a.b"))
        val phone = Phone(records = byAgent + ("c.d" to InstallSourceRead(agent, agent)))
        val reader = InstallReader(phone, "Example")
        reader.ran("a.b")
        reader.ran("c.d")
        assertEquals(1, phone.asked.count { it == "flags $agent" })
        assertEquals(1, phone.asked.count { it == "permission $agent" })
    }
}
