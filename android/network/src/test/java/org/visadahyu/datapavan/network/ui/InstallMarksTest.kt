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

    private fun named(vararg packages: Pair<String, PhoneInstall.Ran?>) = AppNames.Named(
        10_100, "Example", packages.map { it.first }, 1L,
        installs = packages.mapNotNull { (name, install) -> install?.let { name to it } }.toMap(),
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
        assertHolds("the history", body("ui/HistoryScreen.kt", "HistoryScreen"), "R.string.history_title", " InstallMarkLines(view.app, alone = true)\n", "R.string.history_intro")
        assertHolds("the lines", body("ui/InstallMarks.kt", "InstallMarkLines"), "if (alone && marks.isNotEmpty()) Text(stringResource(R.string.now_installed_record)")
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
            "newReader = { InstallReader(packageManager, ownPackage, Build.MANUFACTURER.orEmpty())::ran }",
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
