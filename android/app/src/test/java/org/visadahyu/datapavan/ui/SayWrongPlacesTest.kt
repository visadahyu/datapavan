package org.visadahyu.datapavan.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where "Did Datapavan get something wrong?" stands in the audit (0.3.0; ADR 0039, gate 7), held to the pages' own lists: AuditApp's pages, the
 * destinations, Settings' pages and the sections of an app's page. A page or a section that is added comes by here, and gets the line or a reason
 * why not.
 */
class SayWrongPlacesTest {
    private val sources = File("src/main/java/org/visadahyu/datapavan")
    private fun source(name: String) = File(sources, "ui/$name").readText()

    /** The body of the function that [start] begins, by the way the sources are written. */
    private fun body(name: String, start: String) = source(name).substringAfter(start).substringBefore("\n}\n").also { assertTrue("$name: $start", it.length > 200) }

    /** The code with no comment, no blank line and no bracket alone on its line. */
    private fun code(text: String) = text.lines().map(String::trim).filterNot { it.startsWith("//") || it.all { c -> c in "(){}" } }

    private val app by lazy { body("AuditScreens.kt", "private fun AuditApp(") }

    /** AuditApp's pages in the order it looks for them, each with its code. */
    private val pages by lazy {
        val pages = app.substringAfter("beneath.SaveableStateProvider(BENEATH) { when {\n")
        val heads = Regex("^ {12}(\\S.*?) -> ", RegexOption.MULTILINE).findAll(pages).toList()
        heads.mapIndexed { i, head -> head.groupValues[1] to pages.substring(head.range.first, heads.getOrNull(i + 1)?.range?.first ?: pages.length) }.toMap()
    }

    /** Each page of the audit has the line, or says here why it has none. */
    @Test
    fun everyPageHasTheLineOrAReason() {
        val reasons = mapOf(
            "audit == null" to "it shows nothing yet",
            "checked != null" to "a check that the user makes, opened from an app's page, to which it leads back",
            "recordOpen && !BuildConfig.PLAY" to "how to have Android's record read, and nothing that was found",
            "entry != null" to null,
            "identityOpen" to "opened from \"Phone\", to which it leads back",
            "numberOpen" to "words on the number and the SIM, the same for everybody",
            "reviewing" to "a review of what the user allows, each with Android's own answer",
            "planning" to null,
            "journaling" to "what the user did",
            "settingsPage != null" to null,
            "settingsOpen" to "choices",
            "else" to null,
        )
        assertEquals(reasons.keys.toList(), pages.keys.toList())
        assertEquals(reasons.filterValues { it == null }.keys, pages.filterValues { "onWrong" in it }.keys)
        // Of Settings' pages the one that judges, and of the destinations "Phone", and Basic's card on the first.
        assertEquals("DATA_SOURCES, RECORD, OWN_COPY, PRIVACY, LICENCES, ABOUT", source("Settings.kt").substringAfter("enum class SettingsPage { ").substringBefore(" }"))
        assertEquals(1, Regex("onWrong = onWrong").findAll(pages.getValue("settingsPage != null")).count())
        assertTrue("OwnCopyScreen(own?.signing, audit.signatures[context.packageName], insets, onBack = back, onWrong = onWrong)" in pages.getValue("settingsPage != null"))
        assertEquals(listOf(Destination.SUMMARY, Destination.APPS, Destination.PHONE, Destination.NETWORK), Destination.entries.toList())
        val tabs = body("Destinations.kt", "internal fun Destinations(").substringAfter("when (tab) {").split("Destination.").drop(1)
        assertEquals(listOf("SUMMARY", "PHONE"), tabs.filter { "onWrong" in it }.map { it.substringBefore(" ->") })
    }

    /** Under every section of an app's page, those that are closed at first too. */
    @Test
    fun anAppsPageHasItLast() {
        val page = body("AuditScreens.kt", "private fun AppDetail(")
        val sections = Regex("([A-Z]+)\\(R\\.string\\.").findAll(source("AuditScreens.kt").substringAfter("enum class DetailGroup(").substringBefore("\n}\n")).map { it.groupValues[1] }.toList()
        assertEquals(listOf("FINDINGS", "ACCESS", "TRACKERS", "NETWORK", "SIGNATURE"), sections)
        val headers = Regex("GroupHeader\\(DetailGroup\\.([A-Z]+)").findAll(page).toList()
        assertEquals(sections, headers.map { it.groupValues[1] })
        assertTrue(page.indexOf("SayWrongLine(onWrong)") > headers.last().range.first)
        assertEquals("the last of the page", "item { SayWrongLine(onWrong) }", code(page).last())
        // Of the page itself, whatever is open: at the list's own depth.
        assertTrue("\n        item { SayWrongLine(onWrong) }\n" in page)
    }

    /** Under the card, on the stage that shows one. */
    @Test
    fun thePlansCardHasItUnderIt() {
        assertEquals("CHOOSE, CARD, SUMMARY", source("Plan.kt").substringAfter("enum class PlanStage { ").substringBefore(" }"))
        val stages = body("Plan.kt", "internal fun PlanScreen(").substringAfter("when (stage) {").split("            PlanStage.").drop(1).associateBy { it.substringBefore(" ->") }
        assertEquals(listOf("CHOOSE", "CARD", "SUMMARY"), stages.keys.toList())
        assertEquals(listOf("CARD"), stages.filterValues { "SayWrongLine" in it }.keys.toList())
        val card = stages.getValue("CARD")
        assertTrue(card.indexOf("PlanCard(") in 0 until card.indexOf("SayWrongLine(onWrong)"))
        assertEquals("item { SayWrongLine(onWrong) }", code(card).last())
    }

    @Test
    fun phoneAndTheCopysPageHaveItLast() {
        assertEquals("item { SayWrongLine(onWrong) }", code(body("Destinations.kt", "LazyListScope.phone(")).last())
        val copy = code(body("OwnCopy.kt", "internal fun OwnCopyScreen("))
        assertEquals(listOf("item { Note(stringResource(R.string.own_limit)) }", "item { SayWrongLine(onWrong) }"), copy.takeLast(2))
    }

    /** Inside Basic's card, so that it goes with what is said. */
    @Test
    fun whatIsInUseNowHasItInItsCard() {
        val card = source("InUseNow.kt").substringAfter("internal fun InUseCard(").substringBefore("\n}\n")
        val at = listOf("Card(modifier", "Column(", "for (words in now.words)", "\n            SayWrongLine(onWrong)\n").map { card.indexOf(it) }
        assertTrue("$at", at.all { it >= 0 } && at == at.sorted())
        assertTrue("if (inUse.words.isNotEmpty()) item { InUseCard(inUse, onWrong) }" in source("Destinations.kt"))
    }

    @Test
    fun theLineStandsNowhereElse() {
        val places = sources.walk().filter { it.extension == "kt" }.flatMap { file -> Regex("SayWrongLine\\(").findAll(file.readText()).map { file.name } }.toList().sorted()
        assertEquals(listOf("AuditScreens.kt", "Destinations.kt", "InUseNow.kt", "OwnCopy.kt", "Plan.kt"), places)
    }

    /** The page stands over the one it was opened from, which waits beneath it as it was: back from it, the plan's session goes on at its card. */
    @Test
    fun backLeadsToWhereItCameFrom() {
        val over = app.substringAfter("        if (wrongOpen) {\n").substringBefore("        } else beneath.SaveableStateProvider(BENEATH) { when {\n")
        assertTrue(over, "val back: () -> Unit = { wrongOpen = false }" in over && "BackHandler(onBack = back)" in over && "onBack = back" in over)
        assertTrue("it is told nothing", listOf("audit", "selected", "tab", "planning", "settingsPage").none { Regex("\\b$it\\b").containsMatchIn(over) })
        assertTrue("no bar beneath it", "&& !wrongOpen &&" in app.substringAfter("val topLevel = ").substringBefore("\n\n"))
        val launch = app.substringAfter("LaunchedEffect(launch) {").substringBefore("onLaunched()")
        assertTrue("a shortcut leaves it", launch.indexOf("if (wrongOpen) beneath.removeState(BENEATH)") in 0 until launch.indexOf("wrongOpen = false"))
    }
}
