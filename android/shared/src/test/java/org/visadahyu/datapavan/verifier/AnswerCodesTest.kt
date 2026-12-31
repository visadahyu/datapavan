package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.verifier.AnswerCodes.Gathering
import org.visadahyu.datapavan.verifier.AnswerCodes.Read
import kotlin.random.Random

class AnswerCodesTest {
    private val random = Random(71)
    private fun answer(size: Int) = random.nextBytes(size)
    private fun parts(answer: ByteArray, room: Int = AnswerCodes.MEDIUM) = requireNotNull(AnswerCodes.part(answer, room))

    @Test
    fun theCodesOfAnAnswerAreJoinedInAnyOrder() {
        for (size in listOf(1, 657, 658, 659, 1_707, 1_910, 3_107, AnswerCodes.LONGEST)) {
            val answer = answer(size)
            val codes = parts(answer)
            assertEquals((size + 657) / 658, codes.size)
            assertTrue(codes.all { it.size <= AnswerCodes.MEDIUM })
            repeat(5) {
                val gathering = Gathering()
                codes.shuffled(random).forEachIndexed { at, code ->
                    assertNull(gathering.answer())
                    assertEquals(Read.NEW, gathering.add(code))
                    assertEquals(at + 1, gathering.read)
                    assertEquals(codes.size, gathering.count)
                }
                assertArrayEquals(answer, gathering.answer())
            }
        }
    }

    @Test
    fun anAnswerThatDoesNotFitIsNotCutShort() {
        assertNull(AnswerCodes.part(answer(AnswerCodes.LONGEST + 1)))
        assertNull(AnswerCodes.part(ByteArray(0)))
        val large = AnswerCodes.MOST * (AnswerCodes.LARGE - AnswerCodes.HEADER)
        assertEquals(AnswerCodes.MOST, parts(answer(large), AnswerCodes.LARGE).size)
        assertNull(AnswerCodes.part(answer(large + 1), AnswerCodes.LARGE))
        // The longest answer measured, a Pixel 3's (ADR 0071, "As built"), fits in the larger codes too.
        assertTrue(parts(answer(2_839), AnswerCodes.LARGE).size <= AnswerCodes.MOST)
    }

    @Test
    fun aCodeReadTwiceIsKnownAndOneOfAnotherAnswerIsNotJoined() {
        val (first, second) = parts(answer(1_500)) to parts(answer(1_500))
        val gathering = Gathering()
        assertEquals(Read.NEW, gathering.add(first[1]))
        assertEquals(Read.KNOWN, gathering.add(first[1]))
        assertEquals(Read.OF_ANOTHER_ANSWER, gathering.add(second[0]))
        assertEquals(1, gathering.read)
        assertEquals(Read.NEW, gathering.add(first[0]))
        assertEquals(Read.NEW, gathering.add(first[2]))
        assertTrue(gathering.answer() != null)
    }

    /** A part whose header says that it belongs and whose bytes do not: the four bytes of the hash catch it at the end, and the first that came stays. */
    @Test
    fun aChangedPartNeverMakesAnAnswer() {
        val codes = parts(answer(1_500))
        for (at in codes.indices) {
            for (byte in listOf(AnswerCodes.HEADER, codes[at].lastIndex)) {
                val changed = codes[at].copyOf().also { it[byte] = (it[byte].toInt() xor 1).toByte() }
                val gathering = Gathering()
                codes.forEachIndexed { i, code -> assertEquals(Read.NEW, gathering.add(if (i == at) changed else code)) }
                assertEquals(Read.OF_ANOTHER_ANSWER, gathering.add(codes[at]))
                assertNull(gathering.answer())
            }
        }
    }

    @Test
    fun whatIsNoCodeOfOursIsLeft() {
        val code = parts(answer(1_500))[1]
        fun with(at: Int, value: Int) = code.copyOf().also { it[at] = value.toByte() }
        val gathering = Gathering()
        for (other in listOf(
            ByteArray(0), code.copyOf(AnswerCodes.HEADER), ByteArray(AnswerCodes.MEDIUM + 1).also { code.copyInto(it) }, with(0, 'd'.code), with(1, 0), with(2, 0), with(2, 2),
            // No part of none, one past the end, more than are taken.
            with(3, 0x00), with(3, 0x33), with(3, 0xf3), with(3, 0x09), with(3, 0x0f),
            "https://datapavan.org/".toByteArray(), "WIFI:S:home;;".toByteArray(),
        )) {
            assertEquals(Read.NOT_OURS, gathering.add(other))
        }
        assertEquals(0, gathering.count)
        assertNull(gathering.answer())
        // The count is the answer's, too: the same tag under another count is another answer's.
        assertEquals(Read.NEW, gathering.add(code))
        assertEquals(Read.OF_ANOTHER_ANSWER, gathering.add(with(3, 0x14)))
    }

    /** A stranger's codes, any bytes at all: nothing is thrown, and no more than an answer's length is ever held. */
    @Test
    fun anyBytesAreAnswered() {
        repeat(20_000) {
            val gathering = Gathering()
            repeat(4) {
                val code = answer(random.nextInt(0, 40))
                if (code.size > 3 && random.nextBoolean()) { code[0] = 'D'.code.toByte(); code[1] = 'V'.code.toByte(); code[2] = 1 }
                gathering.add(code)
            }
            assertTrue(gathering.count <= AnswerCodes.MOST)
            assertTrue((gathering.answer()?.size ?: 0) <= AnswerCodes.LONGEST)
        }
    }
}
