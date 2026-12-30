package org.visadahyu.datapavan.network.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.R

/** "Ask the maker what was sent" (ADR 0068): what stands before the letter, and that nothing of it is kept or sent. */
class AskMakerScreenTest {
    private val activity = File("src/main/java/org/visadahyu/datapavan/network/AskMakerActivity.kt").readText()
    private val screen = File("src/main/java/org/visadahyu/datapavan/network/ui/AskMakerScreen.kt").readText()

    /** Decision 3: the mailbox first, then the maker, the law and what nobody knows; and the way to the letter stands under all of it. */
    @Test
    fun whatItCostsStandsBeforeTheLetter() {
        assertEquals(listOf(R.string.ask_before_mailbox, R.string.ask_before_known, R.string.ask_before_law, R.string.ask_before_unknown), ASK_BEFORE)
        val before = screen.substringAfter("private fun ColumnScope.Before(").substringBefore("\n}\n")
        assertTrue(before.indexOf("for (line in ASK_BEFORE)") in 1 until before.indexOf("AskMakerPage.LETTER"))
        assertEquals("one way to the letter in all", 1, Regex("onPage\\(AskMakerPage.LETTER\\)").findAll(screen + activity).count())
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
