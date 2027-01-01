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
        val pages = app.substringAfter(") { insets ->\n        when {\n")
        val heads = Regex("^ {12}(\\S.*?) -> ", RegexOption.MULTILINE).findAll(pages).toList()
        heads.mapIndexed { i, head -> head.groupValues[1] to pages.substring(head.range.first, heads.getOrNull(i + 1)?.range?.first ?: pages.length) }.toMap()
    }

    /** Each page of the audit has the line, or says here why it has none. */
    @Test
    fun everyPageHasTheLineOrAReason() {
        val reasons = mapOf(
            // The check from a second phone: its result, which the test beneath this one holds.
            "second != null" to null,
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
        // Of Settings' pages the one that judges.
        assertEquals("DATA_SOURCES, RECORD, OWN_COPY, PRIVACY, LICENCES, ABOUT", source("Settings.kt").substringAfter("enum class SettingsPage { ").substringBefore(" }"))
        assertEquals(1, Regex("onWrong = onWrong").findAll(pages.getValue("settingsPage != null")).count())
        assertTrue("OwnCopyScreen(own?.signing, audit.signatures[context.packageName], insets, held, onBack = back, onWrong = onWrong)" in pages.getValue("settingsPage != null"))
    }

    /** What another phone answered is told on one page, and what could not be made on the same: the last of it. */
    @Test
    fun theResultOfACheckHasItLast() {
        val result = code(body("SecondPhoneScreens.kt", "private fun ResultPage("))
        assertEquals("item { SayWrongLine(onWrong) }", result.last())
        assertTrue("SecondPhonePage(it, insets, onLeave = { second = null }, onWrong = onWrong, isCovered = isCovered)" in pages.getValue("second != null"))
    }

    /**
     * Back from the page the result is there again. Of one that was held against what is remembered Android keeps nothing, so the check itself waits beneath the page, as across a rotation:
     * the check's page is told, as it goes, that this one covers it, and where a shortcut takes the way back away the check ends (the review of 3b, 2). What waits is SecondPhoneModelTest's.
     */
    @Test
    fun theResultOfACheckIsThereAgain() {
        val check = source("SecondPhoneScreens.kt")
        assertTrue("if (role == SecondRole.CHECKING && !BuildConfig.ADVANCED) CheckingPage(insets, onLeave, onWrong, isCovered) else CheckedPage(insets, onLeave)" in check)
        val page = check.substringAfter("private fun CheckingPage(").substringBefore("\n}\n")
        assertEquals("    WhenLeftForGood(flow) { model.left(flow, isCovered()) }", page.lines().single { "WhenLeftForGood(" in it })
        assertTrue("the one that waited is taken up again", "{ saved -> model.checking ?: model.begin(checkingOnThisPhone(context, pageWorker())).apply { restore(saved) } }," in page)
        assertEquals("all three ask the same one", 3, Regex("= secondPhoneModel\\(\\)").findAll(check + app).count())
        assertTrue("covered by that page alone", "\n    val isCovered = { wrongOpen }\n" in app)
        val launch = app.substringAfter("LaunchedEffect(launch) {").substringBefore("onLaunched()")
        assertTrue("a shortcut ends it", "        if (wrongOpen) {\n            beneath.removeState(BENEATH)\n            check.end()\n        }\n" in launch)
    }

    /** The four destinations, each with the line or why not. */
    @Test
    fun everyDestinationHasTheLineOrAReason() {
        val reasons = mapOf(
            // Basic's card on what is in use now has it, the one fact that the first screen says of itself; the rest leads to pages that have it.
            Destination.SUMMARY to null,
            Destination.APPS to "a list whose every row leads to an app's page, which has it",
            Destination.PHONE to null,
            // It names apps, with how much each sent and which were not opened for a long time.
            Destination.NETWORK to null,
        )
        assertEquals(Destination.entries.toSet(), reasons.keys)
        val tabs = body("Destinations.kt", "internal fun Destinations(").substringAfter("when (tab) {").split("            Destination.").drop(1).associateBy { it.substringBefore(" ->") }
        assertEquals(Destination.entries.map { it.name }, tabs.keys.toList())
        assertEquals(reasons.filterValues { it == null }.keys.map { it.name }, tabs.filterValues { "onWrong" in it }.keys.toList())
        assertTrue("the last of it", code(tabs.getValue("NETWORK")).last() == "item { SayWrongLine(onWrong) }")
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
        assertEquals(listOf("AuditScreens.kt", "Destinations.kt", "Destinations.kt", "InUseNow.kt", "OwnCopy.kt", "Plan.kt", "SecondPhoneScreens.kt"), places)
    }

    /**
     * The page takes the place of the whole screen, the Scaffold with its navigation bar, and never of what stands within one Scaffold that stays. That
     * one gives its body the room it had at its last measure: back from the page, "Phone" was measured once without the bar, its list, at its end, cut
     * to what fits then, and the line came back the bar's 80 dp too low, under the bar (CI run 52332129635). It shows on a screen alone: no test here
     * lays a page out.
     */
    @Test
    fun thePageTakesThePlaceOfTheWholeScreen() {
        val page = app.indexOf("\n    if (wrongOpen) {\n")
        val beneath = app.indexOf("\n    beneath.SaveableStateProvider(BENEATH) { Scaffold(\n")
        assertTrue("$page $beneath", page in 0 until beneath)
        assertTrue("a screen of its own, and nothing after it", app.substring(page, beneath).let { "Scaffold(" in it && "SayWrongPage(" in it && it.endsWith("\n        return\n    }") })
        val screen = app.substring(beneath)
        assertTrue("with the bar", "bottomBar = { if (topLevel) NavigationBar(tab)" in screen)
        assertTrue("one screen, and no page chosen within it by this one", "wrongOpen" !in screen && Regex("\\bScaffold\\(").findAll(screen).count() == 1)
    }

    /** The page stands over the one it was opened from, which waits beneath it as it was: back from it, the plan's session goes on at its card. */
    @Test
    fun backLeadsToWhereItCameFrom() {
        val over = app.substringAfter("\n    if (wrongOpen) {\n").substringBefore("\n        return\n    }\n")
        assertTrue(over, "val back: () -> Unit = { wrongOpen = false }" in over && "BackHandler(onBack = back)" in over && "onBack = back" in over)
        assertTrue("it is told nothing", listOf("audit", "selected", "tab", "planning", "settingsPage").none { Regex("\\b$it\\b").containsMatchIn(over) })
        // What the page beneath had read stands at once as it comes back: read anew, it would be short at first, and its line then pushed off the screen.
        assertTrue("one for each page, outside what the page takes the place of", app.indexOf("val held = remember(selected, settingsPage) { Held() }") in 0 until app.indexOf("Scaffold("))
        val own = source("OwnCopy.kt") + source("PublicRecord.kt")
        for (reading in listOf("produceState(held.record, round)", "produceState(held.host, round)", "held.record = value", "held.host = value")) assertTrue(reading, reading in own)
        assertTrue("produceState(held.lastUse, app.packageName, round)" in source("LastUseSection.kt"))
        assertTrue("the outcome of an import", "var outcome by rememberSaveable" in own)
        val launch = app.substringAfter("LaunchedEffect(launch) {").substringBefore("onLaunched()")
        assertTrue("a shortcut leaves it", launch.indexOf("if (wrongOpen) {\n            beneath.removeState(BENEATH)\n") in 0 until launch.indexOf("wrongOpen = false"))
    }
}
