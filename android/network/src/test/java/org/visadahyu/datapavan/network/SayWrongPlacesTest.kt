package org.visadahyu.datapavan.network

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.AppNames
import org.visadahyu.datapavan.network.activity.History
import org.visadahyu.datapavan.network.log.ConnectionLog
import org.visadahyu.datapavan.network.sensors.SensorKind
import org.visadahyu.datapavan.network.ui.HistoryView
import org.visadahyu.datapavan.network.ui.SensorDay
import org.visadahyu.datapavan.network.ui.SensorsAsked
import org.visadahyu.datapavan.network.ui.SensorsView
import org.visadahyu.datapavan.network.ui.settled

/**
 * Where "Did Datapavan get something wrong?" stands in the network part (0.3.0; ADR 0039, gate 7), held to each page's own list of sections: a
 * section added to a page, or a page to this part, comes by here. The two pages of the sensor log are a list of parts, which SensorPageTest holds.
 */
class SayWrongPlacesTest {
    private val sources = File("src/main/java/org/visadahyu/datapavan/network")
    private fun source(name: String) = File(sources, name).readText()

    /** The body of the function that [start] begins, by the way the sources are written. */
    private fun body(name: String, start: String) = source(name).substringAfter(start).substringBefore("\n}\n").also { assertTrue("$name: $start", it.length > 200) }

    private fun assertInOrder(body: String, vararg parts: String) {
        val at = parts.map { body.indexOf(it) }
        assertTrue("${parts.toList()} $at", at.all { it >= 0 } && at == at.sorted())
    }

    /** What the code between two marks calls or says, with no comment and no bracket: nothing, where one stands right after the other. */
    private fun between(body: String, from: String, to: String) =
        body.substringAfter(from).substringBefore(to).lines().map(String::trim).filterNot { it.startsWith("//") || it.all { c -> c in "(){}" } }

    @Test
    fun nowHasItAfterTheFactsAndBeforeTheApps() {
        val now = body("ui/NowScreen.kt", "private fun NowList(")
        assertInOrder(now, "Names(view)", "SensorSection(", "Facts(view, snapshot, onAllowAccess)", "WrongLine()", "WindowChoice(", "items(keys")
        assertEquals("right under them", emptyList<String>(), between(now, "Facts(view, snapshot, onAllowAccess)", "WrongLine()"))
    }

    @Test
    fun anAppsHistoryHasItAfterTheDayAndBeforeItsConnections() {
        val history = body("ui/HistoryScreen.kt", "internal fun HistoryScreen(")
        val sections = Regex("^ +([A-Z][A-Za-z]+)\\(", RegexOption.MULTILINE).findAll(history.substringBefore("items(view.day")).map { it.groupValues[1] }
            .filterNot { it in setOf("Column", "Row", "Text", "TextButton", "OutlinedButton", "LazyColumn") }.toList()
        assertEquals(
            listOf(
                "HistoryMarkLines", "AccessLines", "SensorSection", "InternetSection", "NotWorking", "SendingLines", "AppProxySwitch", "AppChoiceLines", "ToolLogSwitch", "LockFacts", "HistoryBlockingLines",
                "WrongLine",
            ),
            sections,
        )
        assertInOrder(history, "PastLines(", "SplitLines(", "HistoryBlockingLines(", "WrongLine(settled = settled(view))", "items(view.day")
        assertEquals("nothing of the day under it", emptyList<String>(), between(history, "WrongLine(settled = settled(view))", "items(view.day"))
    }

    /** Once, under all that is said of where names go, with the VPN on and under a strict Private DNS, and over what one can choose. */
    @Test
    fun theNamesSectionHasItUnderWhatItSays() {
        val names = body("ui/DnsSection.kt", "internal fun DnsSection(")
        assertInOrder(
            names, "if (privateDns is PrivateDns.Strict) {", "R.string.dns_only_odoh_private_dns", "OnlyOdohLine(", "} else if (view.running) {", "Now(view, catalogue)",
            "if (privateDns is PrivateDns.Strict || view.running) WrongLine()", "R.string.dns_choice",
        )
        assertEquals("under the last word on it", emptyList<String>(), between(names, "Now(view, catalogue)", "if (privateDns is PrivateDns.Strict || view.running) WrongLine()"))
        assertTrue("where something is said at all, it says so in both", names.indexOf("WrongLine()") > names.lastIndexOf("OnlyOdohLine("))
    }

    /** The table whole, and no other place: the widget, the tiles and the notices lead to "Now". */
    @Test
    fun theLineStandsNowhereElse() {
        val places = sources.walk().filter { it.extension == "kt" }.flatMap { file ->
            Regex("^(?!.*fun ).*\\b(WrongLine\\((?=\\)|settled)|SayWrongLine\\(onClick\\)|openSayWrong\\()", RegexOption.MULTILINE).findAll(file.readText()).map { "${file.name} ${it.groupValues[1]}" }
        }.toList().sorted()
        assertEquals(
            listOf(
                "DnsSection.kt WrongLine(", "HistoryScreen.kt WrongLine(", "NowActivity.kt openSayWrong(", "NowScreen.kt WrongLine(",
                "SensorPage.kt SayWrongLine(onClick)", "WrongLine.kt openSayWrong(",
            ),
            places,
        )
        assertTrue("Press.WRONG -> org.visadahyu.datapavan.network.ui.openSayWrong(this)" in source("NowActivity.kt").substringAfter("private fun pressed(").substringBefore("\n    }\n"))
    }

    /**
     * The page is the same from everywhere and under ADR 0047's profile: its intent carries nothing, its activity reads none, asks nothing of the
     * profile and keeps nothing. It stands behind the lock, in a protected window, and no other app can open it.
     */
    @Test
    fun thePageKnowsNothingOfWhereItCameFrom() {
        val opens = source("ui/WrongLine.kt")
        assertTrue("startActivity(Intent(context, SayWrongActivity::class.java))" in opens)
        assertFalse("putExtra" in opens || "setData" in opens)
        val code = source("SayWrongActivity.kt").lines().filterNot { it.trim().startsWith("*") || it.trim().startsWith("//") || it.trim().startsWith("/*") }.joinToString("\n")
        for (word in listOf("intent", "Intent", "Profile", "getSharedPreferences", "File(", "startActivity", "onSaveInstanceState", "EXTRA")) assertFalse(word, word in code)
        assertInOrder(code, "NetworkProcess.ensure(this)", "ScreenProtection.attach(this, screenshotsForTests = false)", "LockGate.guard(this) {", "ProtectedContent {", "Guarded {", "SayWrongPage(")
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val declared = manifest.substringAfter("android:name=\".SayWrongActivity\"").substringBefore("/>")
        assertTrue(declared, "android:exported=\"false\"" in declared && "android:process=\":network\"" in declared && "intent-filter" !in declared)
    }

    /**
     * The page asks for what Datapavan said, so "Now" beneath it keeps what it showed: only there, never under ADR 0047's profile, and no longer than
     * the page is on the screen. A screen-off, Home, a wipe and the profile turned on each take it, as they take what "Now" shows.
     */
    @Test
    fun whatNowShowedStandsBeneathThePageAndNoLonger() {
        val now = source("NowActivity.kt")
        assertTrue("if (!beneathWrong()) dropCopy()" in now.substringAfter("override fun onStop() {").substringBefore("\n    }\n"))
        assertTrue("private fun beneathWrong(): Boolean = SayWrongActivity.shown.value && !Profile.on(this)\n" in now)
        val follows = now.substringAfter("combine(SayWrongActivity.shown, Profile.state) { shown, on -> shown && !on }").substringBefore("\n        }\n")
        assertTrue(follows, "if (!keeps && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) dropCopy()" in follows)
        assertTrue("a wipe", "NetworkProcess.forgets.drop(1).collect { if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) dropSensors() else dropCopy() }" in now)
        assertTrue("a screen-off under the profile", "if (screen.ons > 0 || !screen.on) dropCopy()" in now)
        val page = source("SayWrongActivity.kt")
        assertTrue("shownFlow.value = true" in page.substringAfter("override fun onStart() {").substringBefore("\n    }\n"))
        assertTrue("turned, it is there again", "if (!isChangingConfigurations) shownFlow.value = false" in page.substringAfter("override fun onStop() {").substringBefore("\n    }\n"))
    }

    /** When a page that was read anew has all that stands above its line, so that the line can come back into view. */
    @Test
    fun thePageIsSettledOnceItsDayIsBack() {
        val app = AppNames.Named(10_200, "App", listOf("org.example.app"), null)
        val history = HistoryView(app, 7, ConnectionLog.Lock.ANY_TIME, screenLock = true, days = listOf(20_000), index = 0, day = null, reading = true)
        assertFalse("nothing is back", settled(history))
        assertFalse("the engine's memory alone", settled(history.copy(sending = emptyList())))
        assertFalse("the day alone", settled(history.copy(day = History.Day(20_000, emptyList(), 0, 0), reading = false)))
        assertTrue(settled(history.copy(sending = emptyList(), day = History.Day(20_000, emptyList(), 0, 0), reading = false)))
        assertTrue("a day that cannot be opened", settled(history.copy(sending = emptyList(), reading = false, closed = true)))
        assertTrue("a log that keeps no day, as under the profile", settled(history.copy(sending = emptyList(), days = emptyList(), reading = false)))
        val lastDay = SensorsAsked(SensorKind.MICROPHONE)
        assertFalse(settled(SensorsView(), lastDay))
        assertTrue("the VPN off is an answer", settled(SensorsView(running = false), lastDay))
        val kept = lastDay.copy(day = 1)
        assertFalse(settled(SensorsView(running = true), kept))
        assertFalse(settled(SensorsView(running = true, day = SensorDay(20_000)), kept))
        assertTrue(settled(SensorsView(day = SensorDay(20_000, emptyList(), reading = false)), kept))
        assertTrue("one that cannot be opened", settled(SensorsView(day = SensorDay(20_000, null, reading = false)), kept))
    }
}
