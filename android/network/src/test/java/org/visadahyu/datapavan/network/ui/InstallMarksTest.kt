package org.visadahyu.datapavan.network.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.audit.Came
import org.visadahyu.datapavan.audit.PhoneInstalls
import org.visadahyu.datapavan.audit.RanBy
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.AppNames

/** The mark of how an app came, in "Now" and in its history (ADR 0050, decision 4). */
class InstallMarksTest {
    private val software = RanBy.PhoneSoftware("com.example.agent")
    private val setup = RanBy.PhoneSoftware(PhoneInstalls.WORK_SETUP)
    private val play = RanBy.Store("Google Play")
    private val files = RanBy.App("com.example.files", "Files")

    private fun named(vararg packages: Pair<String, Came?>) = AppNames.Named(
        10_100, "Example", packages.map { it.first }, 1L,
        came = packages.mapNotNull { (name, came) -> came?.let { name to it } }.toMap(),
    )

    private fun user(by: RanBy) = Came(withPhone = false, by = by)

    private fun preinstalled(by: RanBy? = null) = Came(withPhone = true, by = by)

    @Test
    fun `an app whose version the phone's own software installed is marked so, in its row and over its history`() {
        val app = named("a.b" to user(software))
        assertEquals(listOf(InstallMark(R.string.now_installed_by_phone)), rowMarks(app))
        assertEquals(listOf(InstallMark(R.string.now_installed_by_phone)), historyMarks(app))
    }

    @Test
    fun `what Android's work set-up installed has words of its own`() {
        val app = named("a.b" to user(setup))
        assertEquals(listOf(InstallMark(R.string.now_installed_by_work_setup)), rowMarks(app))
        assertEquals(listOf(InstallMark(R.string.now_installed_by_work_setup)), historyMarks(app))
    }

    @Test
    fun `any other app has no mark, nor a row that no app names`() {
        for (app in listOf(named("a.b" to null), AppNames.Named(null, null, emptyList(), null), null)) {
            assertEquals(emptyList<InstallMark>(), rowMarks(app))
            assertEquals(emptyList<InstallMark>(), historyMarks(app))
        }
    }

    /** The maintainer's answer of 2026-12-23: over the history, and nowhere in the rows of "Now". */
    @Test
    fun `an app that came with the phone says so over its history alone`() {
        val app = named("a.b" to preinstalled())
        assertEquals(listOf(InstallMark(R.string.history_came_with_phone)), historyMarks(app))
        assertEquals(emptyList<InstallMark>(), rowMarks(app))
    }

    @Test
    fun `one updated since says both, that it came with the phone and who installed the version it has`() {
        val words = mapOf(
            software to InstallMark(R.string.now_installed_by_phone),
            setup to InstallMark(R.string.now_installed_by_work_setup),
            play to InstallMark(R.string.history_installed_by, by = play),
            files to InstallMark(R.string.history_installed_by, by = files),
            RanBy.Debugging to InstallMark(R.string.history_installed_by_debugging),
        )
        for ((by, mark) in words) {
            val app = named("a.b" to preinstalled(by))
            assertEquals(listOf(InstallMark(R.string.history_came_with_phone), mark), historyMarks(app))
            assertEquals("no row speaks of an app that came with the phone", emptyList<InstallMark>(), rowMarks(app))
        }
    }

    @Test
    fun `where several apps count together, each line names the one it is of`() {
        val app = named("a.b" to null, "c.d" to user(software), "e.f" to preinstalled(play))
        assertEquals(listOf(InstallMark(R.string.now_installed_by_phone, "c.d")), rowMarks(app))
        assertEquals(
            listOf(
                InstallMark(R.string.now_installed_by_phone, "c.d"), InstallMark(R.string.history_came_with_phone, "e.f"),
                InstallMark(R.string.history_installed_by, "e.f", play),
            ),
            historyMarks(app),
        )
    }

    @Test
    fun `several apps that all came with the phone say it once, and each update by itself`() {
        assertEquals(
            listOf(InstallMark(R.string.history_apps_came_with_phone), InstallMark(R.string.history_installed_by, "c.d", play)),
            historyMarks(named("a.b" to preinstalled(), "c.d" to preinstalled(play))),
        )
    }

    private val sources = File("src/main/java/org/visadahyu/datapavan/network")

    /** The body of the function [name] of the source file [file], from its line to the brace that closes it at the same depth. */
    private fun body(file: String, name: String): String {
        val source = File(sources, file).readText()
        val start = Regex("(?m)^ *(?:(?:private|override|internal|suspend) )*fun ${Regex.escape(name)}\\(").findAll(source).single().range.first
        val depth = source.substring(start).takeWhile { it == ' ' }
        return source.substring(start, Regex("\n$depth[})]\n(?! *\\{)").find(source, start)!!.range.first)
    }

    private fun assertHolds(where: String, body: String, vararg parts: String) {
        var from = 0
        for (part in parts) {
            from = body.indexOf(part, from)
            assertTrue("$where: \"$part\" is not there, or not in its place", from >= 0)
        }
    }

    // Read in the sources, since the screens run on a phone alone, and no check has seen the line on one yet.

    @Test
    fun `an app's row in Now has the lines, under its packages and over its state`() {
        assertHolds("NowScreen's row", body("ui/NowScreen.kt", "AppRow"), "R.string.now_app_together", " InstallMarkLines(named)\n", "R.string.now_state_now")
    }

    @Test
    fun `an app's history has them under its title, with what they do not say`() {
        assertHolds("the history", body("ui/HistoryScreen.kt", "HistoryScreen"), "R.string.history_title", " HistoryMarkLines(view.app)\n", "R.string.history_intro")
        assertHolds("the lines", body("ui/InstallMarks.kt", "HistoryMarkLines"), "historyMarks(named)", "Text(markText(mark)", "R.string.now_installed_record")
        assertHolds("the row's lines", body("ui/InstallMarks.kt", "InstallMarkLines"), "rowMarks(named)", "Text(markText(mark)")
    }

    @Test
    fun `what the view cannot see tells of them`() {
        assertHolds("the limits", body("ui/NowScreen.kt", "CannotSee"), "R.string.cannot_see_installed")
    }

    @Test
    fun `the names read who installed an app by the audit's reader`() {
        assertHolds(
            "AppNames.of", File(sources, "activity/AppNames.kt").readText().substringAfter("fun of(packageManager: PackageManager, ownPackage: String)"),
            "updatedAt = { name -> packageManager.info(name)?.lastUpdateTime }",
            "newReader = { InstallReader(packageManager, ownPackage, Build.MANUFACTURER.orEmpty())::came }",
        )
    }

    @Test
    fun `an update is told while the view is on the screen, and after the first rows as it comes back`() {
        val activity = File(sources, "NowActivity.kt").readText()
        assertHolds(
            "the view's reading", activity, "repeatOnLifecycle(Lifecycle.State.STARTED) {", "AppLock.gate.first {", " launch { followPackages() }",
            "showDay(it.index)", " refresh()", " if (renew) renewNames(",
        )
        assertHolds(
            "the packages' changes", body("NowActivity.kt", "followPackages"), "ACTION_PACKAGE_ADDED", "ACTION_PACKAGE_REPLACED", "ACTION_PACKAGE_REMOVED",
            "addDataScheme(\"package\")", "SystemBroadcasts.register(this, packages, filter)", "finally", "unregisterReceiver(packages)",
        )
        assertHolds("their receiver", body("NowActivity.kt", "onReceive"), "Intent.EXTRA_REPLACING", "Intent.EXTRA_UID", "renewNames(listOf(uid))")
        assertHolds("the renewal", body("NowActivity.kt", "renewNames"), "appNames.renewed(uids)", "names.putAll(", "history.value = ")
    }
}
