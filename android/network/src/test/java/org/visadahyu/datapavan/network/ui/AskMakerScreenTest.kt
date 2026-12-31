package org.visadahyu.datapavan.network.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.ask.MakerLetter

/** "Ask the maker what was sent" (ADR 0068): what stands before the letter, and that nothing of it is kept or sent. */
class AskMakerScreenTest {
    private val activity = File("src/main/java/org/visadahyu/datapavan/network/AskMakerActivity.kt").readText()
    private val screen = File("src/main/java/org/visadahyu/datapavan/network/ui/AskMakerScreen.kt").readText()

    /** Decision 3: the mailbox first, then the maker, the law and what nobody knows; and the way to the letter stands under all of it. */
    @Test
    fun whatItCostsStandsBeforeTheLetter() {
        assertEquals(listOf(R.string.ask_before_mailbox, R.string.ask_before_known, R.string.ask_before_law, R.string.ask_before_answers), ASK_BEFORE)
        val before = screen.substringAfter("private fun ColumnScope.Before(").substringBefore("\n}\n")
        assertTrue(before.indexOf("for (line in ASK_BEFORE)") in 1 until before.indexOf("AskMakerPage.LETTER"))
        assertEquals("one way to the letter in all", 1, Regex("onPage\\(AskMakerPage.LETTER\\)").findAll(screen + activity).count())
    }

    /** Decision 1: the page says where it looked, and nothing that is not so. */
    @Test
    fun whereItLookedIsSaidAsItIs() {
        fun lines(days: Int, closed: Int = 0, memory: Boolean = true, untold: Boolean = false) = lookedLines(MakerLetter.Looked(days, closed, memory, untold))
        assertEquals(listOf(R.plurals.ask_looked_log, R.string.ask_looked_memory), lines(30))
        assertEquals("a locked phone", listOf(R.plurals.ask_looked_log, R.string.ask_looked_closed, R.string.ask_looked_memory), lines(30, closed = 2))
        assertEquals("the VPN off", listOf(R.plurals.ask_looked_log), lines(30, memory = false))
        assertEquals(listOf(R.string.ask_looked_memory, R.string.ask_looked_no_log), lines(0))
        assertEquals(listOf(R.string.ask_looked_no_log, R.string.ask_looked_nowhere), lines(0, memory = false))
        assertEquals(R.string.ask_looked_untold, lines(30, untold = true).last())
        fun anywhere(days: Int, closed: Int, memory: Boolean) = looksAnywhere(MakerLetter.Looked(days, closed, memory, untold = false))
        assertEquals(listOf(true, true, false, false), listOf(anywhere(30, 2, false), anywhere(0, 0, true), anywhere(0, 0, false), anywhere(3, 3, false)))
    }

    /** The look through the days lives as long as the letter does, not as one drawing of the screen; and its failure ends the waiting. */
    @Test
    fun aTurnOfThePhoneDoesNotEndTheLook() {
        val draft = activity.substringAfter("class Draft : ViewModel()").substringBefore("override fun onCreate")
        assertTrue("viewModelScope.launch" in draft && "failed = read == null" in draft)
        assertFalse("lifecycleScope" in activity)
    }

    /** What the maker says on Google Play is told as a question to ask, on the letter's page alone, before the button that leads there; nothing of it is fetched. */
    @Test
    fun whatTheMakerSaysIsAQuestionAndNoVerdict() {
        val letter = screen.substringAfter("private fun ColumnScope.TheLetter(").substringBefore("\n}\n")
        assertTrue(letter.indexOf("R.string.ask_store_says") in 1 until letter.indexOf("R.string.ask_store)"))
        assertEquals("on this page alone", 1, Regex("ask_store_says").findAll(screen).count())
        val words = File("src/main/res/values/strings.xml").readText().substringAfter("name=\"ask_store_says\">", "").substringBefore("</string>")
        assertTrue("the four sentences, as they stand in the app", words.startsWith("On Google Play, that page has a part"))
        assertFalse(words, Regex("(?i)\\b(lie|lies|false|wrong|contradict|fits\\.)").containsMatchIn(words))
        assertFalse("no address of the label's own (ADR 0015)", "datasafety" in screen + activity)
    }

    /** A page opened from the foot of another begins at its top (seen on the emulator, 2026-12-30: "What came back?" opened at its end). */
    @Test
    fun eachPageBeginsAtItsTop() = assertTrue(") = key(page) {\n" in screen && screen.indexOf("key(page)") < screen.indexOf("HoldingPage {"))

    /** Whatever opens another app opens it in a task of its own, not in Datapavan's, whose picture and icon would show the letter. */
    @Test
    fun otherAppsOpenInTheirOwnTask() {
        assertEquals(1, Regex("startActivity\\(").findAll(activity).count())
        assertTrue("startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))" in activity)
    }

    /** Decisions 5 and 7: no address, no web, no file, no saved state. */
    @Test
    fun nothingIsSentLookedUpOrKept() {
        val code = (activity + screen).lines().filterNot { it.trim().startsWith("*") || it.trim().startsWith("/") }.joinToString("\n")
        for (never in listOf("rememberSaveable", "SharedPreferences", "openFileOutput", "File(", "HttpURL", "URL(", "EXTRA_EMAIL", "onSaveInstanceState")) assertFalse(never, never in code)
        assertFalse("Android's log", Regex("\\bLog\\.").containsMatchIn(code))
        assertEquals("mail with no address, and the store's page", listOf("mailto:\"", "market://details?id="), Regex("mailto:\"|mailto:[^\"]+|market://details\\?id=|https?://").findAll(code).map { it.value }.toList())
        assertTrue("not under the profile", "Profile.on(this)" in activity)
    }
}
