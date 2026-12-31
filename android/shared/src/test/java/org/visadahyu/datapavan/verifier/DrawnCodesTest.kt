package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.visadahyu.datapavan.qr.QrModules
import org.visadahyu.datapavan.qr.QrPixels
import java.util.Random

class DrawnCodesTest {
    private val random = Random(71)

    private fun picture(code: QrModules) = code.pixels(3).let { (pixels, side) -> requireNotNull(QrPixels.read(pixels, side, side)) }

    @Test
    fun anAnswerIsDrawnReadAndJoinedInBothSizes() {
        for (size in DrawnCodes.Size.entries) {
            // The shortest and the longest answer measured (ADR 0071, "As built").
            for ((length, medium, large) in listOf(Triple(588, 1, 2), Triple(2_839, 5, 8))) {
                val answer = ByteArray(length).also(random::nextBytes)
                val codes = requireNotNull(DrawnCodes.of(answer, size))
                assertEquals(if (size == DrawnCodes.Size.MEDIUM) medium else large, codes.size)
                assertEquals("of one size", 1, codes.map { it.size }.toSet().size)
                val gathering = AnswerCodes.Gathering()
                codes.shuffled(random).forEach { assertEquals(AnswerCodes.Read.NEW, gathering.add(requireNotNull(picture(it).bytes))) }
                assertArrayEquals(answer, gathering.answer())
            }
        }
    }

    @Test
    fun anAnswerTooLongForTheLargerCodesHasNone() {
        val most = AnswerCodes.MOST * (AnswerCodes.LARGE - AnswerCodes.HEADER)
        assertEquals(AnswerCodes.MOST, DrawnCodes.of(ByteArray(most) { 1 }, DrawnCodes.Size.LARGE)?.size)
        assertNull(DrawnCodes.of(ByteArray(most + 1), DrawnCodes.Size.LARGE))
        assertEquals(5, DrawnCodes.of(ByteArray(most + 1), DrawnCodes.Size.MEDIUM)?.size)
    }

    @Test
    fun aQuestionIsReadBackFromItsCode() {
        val question = Question.ask()
        assertEquals(question, Question.read(picture(DrawnCodes.of(question)).text))
    }
}
