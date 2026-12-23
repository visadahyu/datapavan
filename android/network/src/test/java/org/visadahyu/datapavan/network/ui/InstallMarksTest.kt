package org.visadahyu.datapavan.network.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.audit.PhoneInstall
import org.visadahyu.datapavan.audit.PhoneInstalls
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.AppNames

/** The mark of how an app came, in "Now" and in its history (ADR 0050, decision 4). */
class InstallMarksTest {
    private val agent = "com.example.agent"

    private fun named(vararg packages: Pair<String, PhoneInstall?>) = AppNames.Named(
        10_100, "Example", packages.map { it.first }, 1L, packages.mapNotNull { (name, install) -> install?.let { name to it } }.toMap(),
    )

    @Test
    fun `an app whose version the phone's own software installed is marked so`() {
        assertEquals(listOf(InstallMark(R.string.now_installed_by_phone)), installMarks(named("a.b" to PhoneInstall.Ran(agent))))
    }

    @Test
    fun `what Android's work set-up installed has words of its own`() {
        assertEquals(
            listOf(InstallMark(R.string.now_installed_by_work_setup)),
            installMarks(named("a.b" to PhoneInstall.Ran(PhoneInstalls.WORK_SETUP))),
        )
    }

    /** Android 10, and an install over adb that names a system app: the name on record alone claims nothing. */
    @Test
    fun `an installer that is only on record makes no mark`() {
        assertEquals(emptyList<InstallMark>(), installMarks(named("a.b" to PhoneInstall.OnRecord(agent))))
        assertEquals(emptyList<InstallMark>(), installMarks(named("a.b" to PhoneInstall.OnRecord(PhoneInstalls.WORK_SETUP))))
    }

    @Test
    fun `any other app has no mark, nor a row that no app names`() {
        assertEquals(emptyList<InstallMark>(), installMarks(named("a.b" to null)))
        assertEquals(emptyList<InstallMark>(), installMarks(AppNames.Named(null, null, emptyList(), null)))
        assertEquals(emptyList<InstallMark>(), installMarks(null))
    }

    @Test
    fun `where several apps count together, each mark names the one it is of`() {
        assertEquals(
            listOf(InstallMark(R.string.now_installed_by_phone, "c.d"), InstallMark(R.string.now_installed_by_work_setup, "e.f")),
            installMarks(named("a.b" to null, "c.d" to PhoneInstall.Ran(agent), "e.f" to PhoneInstall.Ran(PhoneInstalls.WORK_SETUP))),
        )
    }

    /**
     * Read in the source, since the activity runs on a phone alone: the names are read again as the view comes back, once the
     * lock is open and before the history or the rows are drawn from them.
     */
    @Test
    fun `the names are read again when the view comes back`() {
        val source = File("src/main/java/org/visadahyu/datapavan/network/NowActivity.kt").readText()
        var from = 0
        for (step in listOf("repeatOnLifecycle(Lifecycle.State.STARTED) {", "AppLock.gate.first {", " renewNames()", "showDay(it.index)", " refresh()")) {
            from = source.indexOf(step, from)
            assertTrue("$step is not in its place", from >= 0)
        }
        assertTrue("appNames.again(shown)" in source.substringAfter("suspend fun renewNames()").substringBefore("\n    }"))
    }
}
