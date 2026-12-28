package org.visadahyu.datapavan.network

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
                "HistoryMarkLines", "AccessLines", "SensorSection", "SendingLines", "AppProxySwitch", "AppChoiceLines", "ToolLogSwitch", "LockFacts", "HistoryBlockingLines",
                "WrongLine",
            ),
            sections,
        )
        assertInOrder(history, "PastLines(", "SplitLines(", "HistoryBlockingLines(", "WrongLine()", "items(view.day")
        assertEquals("nothing of the day under it", emptyList<String>(), between(history, "WrongLine()", "items(view.day"))
    }

    /** Beside "Only Oblivious DoH", wherever that says something: with the VPN on, and under a strict Private DNS. */
    @Test
    fun theNamesSectionHasItUnderItsLine() {
        val names = body("ui/DnsSection.kt", "internal fun DnsSection(")
        val lines = names.split("OnlyOdohLine(view.says, view.pausedUntil, actions.onPause)").drop(1)
        assertEquals(2, lines.size)
        for (after in lines) assertEquals("WrongLine()", after.trim().lines().first())
    }

    /** The table whole, and no other place: the widget, the tiles and the notices lead to "Now". */
    @Test
    fun theLineStandsNowhereElse() {
        val places = sources.walk().filter { it.extension == "kt" }.flatMap { file ->
            Regex("^(?!.*fun ).*\\b(WrongLine\\(\\)|SayWrongLine\\(onClick\\)|openSayWrong\\()", RegexOption.MULTILINE).findAll(file.readText()).map { "${file.name} ${it.groupValues[1]}" }
        }.toList().sorted()
        assertEquals(
            listOf(
                "DnsSection.kt WrongLine()", "DnsSection.kt WrongLine()", "HistoryScreen.kt WrongLine()", "NowActivity.kt openSayWrong(", "NowScreen.kt WrongLine()",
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
}
