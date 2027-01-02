package org.visadahyu.datapavan.network.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every question in a window of its own has a heading, which a screen reader says and jumps to: Compose's AlertDialog gives its title
 * none by itself (TalkBack's walk over the questions before forgetting a phone, Android 17, 2 January 2027). Read in the sources of every part.
 */
class QuestionsHeadingTest {
    @Test
    fun everyQuestionsTitleIsAHeading() {
        val questions = listOf("..", "../../android").map(::File).first { File(it, "shared/src/main").isDirectory }.let { root ->
            listOf("app", "network", "shared").flatMap { part ->
                File(root, "$part/src/main").walk().filter { it.extension == "kt" }.flatMap { file ->
                    val text = file.readText()
                    Regex("""AlertDialog\(""").findAll(text).map { file.name to text.substring(it.range.first).substringBefore("text = {") }
                }
            }
        }
        assertTrue("${questions.size} questions found", questions.size >= 13)
        assertEquals(emptyList<String>(), questions.filter { (_, head) -> "title = {" in head && "heading()" !in head }.map { it.first })
    }
}
