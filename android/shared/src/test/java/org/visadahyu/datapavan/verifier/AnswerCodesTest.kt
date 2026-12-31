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

    /** A part whose header says that it belongs and whose bytes do not, as one that was read wrongly: the four bytes of the hash catch it once all are there. */
    @Test
    fun aChangedPartNeverMakesAnAnswerAndDoesNotStandInItsWay() {
        val answer = answer(1_500)
        val codes = parts(answer)
        for (at in codes.indices) {
            for (byte in listOf(AnswerCodes.HEADER, codes[at].lastIndex)) {
                val changed = codes[at].copyOf().also { it[byte] = (it[byte].toInt() xor 1).toByte() }
                val gathering = Gathering()
                codes.forEachIndexed { i, code ->
                    assertEquals(if (i == codes.lastIndex) Read.DO_NOT_FIT else Read.NEW, gathering.add(if (i == at) changed else code))
                }
                // Which of them is wrong nobody can tell, so all are forgotten, and the same codes read again make the answer.
                assertNull(gathering.answer())
                assertEquals(0 to 0, gathering.read to gathering.count)
                codes.forEach { assertEquals(Read.NEW, gathering.add(it)) }
                assertArrayEquals(answer, gathering.answer())
            }
        }
    }

    /** Before all are there a part that differs is only refused: the one that came first may be the right one. */
    @Test
    fun aPartThatDiffersIsRefusedWhileOthersAreMissing() {
        val codes = parts(answer(1_500))
        val changed = codes[0].copyOf().also { it[AnswerCodes.HEADER] = (it[AnswerCodes.HEADER].toInt() xor 1).toByte() }
        val gathering = Gathering()
        assertEquals(Read.NEW, gathering.add(codes[0]))
        assertEquals(Read.OF_ANOTHER_ANSWER, gathering.add(changed))
        assertEquals(1, gathering.read)
        assertEquals(listOf(Read.NEW, Read.NEW), codes.drop(1).map(gathering::add))
        assertTrue(gathering.answer() != null)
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

    /** The codes that one process read, for the next: as they were, and nothing else is taken for them. */
    @Test
    fun whatWasReadIsReadAgain() {
        val whole = answer(AnswerCodes.LONGEST)
        val codes = parts(whole)
        for (some in listOf(emptyList(), listOf(3), listOf(6, 0, 2), codes.indices.toList())) {
            val first = Gathering().apply { some.forEach { add(codes[it]) } }
            val kept = first.kept()
            assertTrue(kept.size <= AnswerCodes.KEPT_LONGEST)
            val next = Gathering()
            assertEquals(if (some.isEmpty()) Read.NOT_OURS else Read.NEW, next.keep(kept))
            assertEquals(first.read to first.count, next.read to next.count)
            assertEquals(some.isNotEmpty(), next.count > 0)
            codes.forEach(next::add)
            assertTrue(whole.contentEquals(next.answer()))
        }
        assertEquals("the longest answer fills it", AnswerCodes.KEPT_LONGEST, Gathering().apply { codes.forEach(::add) }.kept().size)
        val kept = Gathering().apply { add(codes[0]); add(codes[1]) }.kept()
        for (size in 0 until kept.size) Gathering().let { it.keep(kept.copyOf(size)); assertTrue(it.read <= 1) }
        repeat(2_000) { Gathering().keep(answer(random.nextInt(0, 60))) }
        // Misread codes are forgotten, and with them what is kept.
        val wrong = parts(answer(1_500)).map { it.copyOf() }.also { it[0][20] = (it[0][20] + 1).toByte() }
        assertEquals(0, Gathering().apply { wrong.forEach(::add) }.kept().size)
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
