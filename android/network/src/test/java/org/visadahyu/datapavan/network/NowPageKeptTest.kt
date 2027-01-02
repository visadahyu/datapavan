package org.visadahyu.datapavan.network

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An app's page over "Now" is asked for, read off the main thread, and stands only then. A screen made anew in between saves what was asked, read here in the source: the activity
 * runs on a phone alone, and `scripts/verify-activity.sh` shows it there.
 */
class NowPageKeptTest {
    private val now = File("src/main/java/org/visadahyu/datapavan/network/NowActivity.kt").readText()

    private fun inOrder(from: String, vararg parts: String) = parts.fold(now.indexOf(from).also { assertTrue("no $from", it >= 0) }) { at, part ->
        now.indexOf(part, at).also { assertTrue("\"$part\" is not there, or not in its place, after \"$from\"", it >= 0) }
    }

    @Test
    fun whatIsAskedIsSavedUntilItStands() {
        inOrder(
            "private fun openHistory(", "historyAsked = asked", "lifecycleScope.launch {", "history.value = shown.copy(", "showDay(index", "if (historyAsked === asked) historyAsked = null",
            "private fun browses(",
        )
        inOrder("override fun onSaveInstanceState(", "history.value?.let { HistoryAsked(it.app.uid, it.index, it.tool) } ?: historyAsked", "SAVED_HISTORY, true", "SAVED_HISTORY_DAY, it.day")
    }
}
