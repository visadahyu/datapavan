package org.visadahyu.datapavan.ui

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Test
import org.visadahyu.datapavan.verifier.Question

/** How the digits of a question are typed, shown and said. */
class SecondPhonePicturesTest {
    @Test
    fun `digits stand in groups of four while they are typed, and the cursor finds its place both ways`() {
        for ((typed, shown) in listOf("" to "", "1" to "1", "1234" to "1234", "12345" to "1234 5", "123456789" to "1234 5678 9", "\u06f1\u06f2\u06f3\u06f4\u06f5" to "\u06f1\u06f2\u06f3\u06f4 \u06f5")) {
            val transformed = GroupedDigits.filter(AnnotatedString(typed))
            assertEquals(shown, transformed.text.text)
            for (at in 0..typed.length) {
                val there = transformed.offsetMapping.originalToTransformed(at)
                assertEquals("$typed $at", typed.take(at), shown.take(there).filter(Char::isDigit))
                assertEquals("$typed $at and back", at, transformed.offsetMapping.transformedToOriginal(there))
            }
            for (at in 0..shown.length) assertEquals("$shown $at", shown.take(at).count(Char::isDigit), transformed.offsetMapping.transformedToOriginal(at))
        }
    }

    @Test
    fun `a screen reader says each digit, and pauses where a group ends`() {
        assertEquals("1 2 3 4, 5 6 7 8, 9", spokenDigits("123456789"))
        val question = Question.ask()
        assertEquals(question.digits, spokenDigits(question.digits).filter(Char::isDigit))
    }
}
