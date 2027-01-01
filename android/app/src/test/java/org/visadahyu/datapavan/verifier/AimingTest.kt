package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.verifier.AnswerCodes.Read
import java.util.Random

/** What is said to who aims the live camera: what helps, and no more often than a person can follow. */
class AimingTest {
    private var now = 10_000L
    private val aiming = Aiming { now }
    private val none = PictureRead.Failed(PictureFailure.NO_CODE)
    private val closer = PictureRead.Failed(PictureFailure.TOO_SMALL)
    private val still = PictureRead.Failed(PictureFailure.NOT_STEADY)
    private fun code(read: Read, have: Int) = PictureRead.Code(read, have, 3)

    /** Ten frames a second that come to [reads] in turn, over and over, for [ms]: what is said, each with when it began. */
    private fun frames(ms: Long, vararg reads: PictureRead): List<Pair<Long, PictureRead>> = buildList {
        for (at in 0 until ms / 100) {
            now += 100
            aiming.heard(reads[(at % reads.size).toInt()])?.let { if (lastOrNull()?.second != it) add(now to it) }
        }
    }

    @Test
    fun `the first words come after a second, and change after three at the soonest`() {
        assertEquals(listOf(11_000L to none), frames(2_000, none))
        assertEquals("seen at once, and said once the words before it had their time", listOf(12_100L to none, 14_000L to closer), frames(3_000, closer))
        assertEquals(listOf(15_100L to closer, 17_000L to still), frames(5_000, still))
        assertEquals("nothing is said twice", listOf(20_100L to still), frames(60_000, still))
    }

    @Test
    fun `what most frames came to is said, and one frame among many is not`() {
        frames(2_000, none)
        assertEquals(listOf(closer), frames(6_000, closer, closer, none, closer, still).map { it.second }.drop(1))
        // A small code is not found in every frame.
        assertEquals("one in three", listOf(still), frames(6_000, still, none, none).map { it.second }.drop(1))
        assertEquals("one in ten may be a carpet", listOf(none), frames(6_000, none, none, none, none, still, none, none, none, none, none).map { it.second }.drop(1))
    }

    /** Whoever looked for the code for a minute hears of it as soon as it is found. */
    @Test
    fun `frames from long ago do not count`() {
        frames(60_000, none)
        assertEquals(listOf(none, still), frames(1_000, still).map { it.second })
    }

    @Test
    fun `a code that was read is told at once, and two within a second by the last number`() {
        frames(2_000, none)
        now += 100
        assertEquals("while other words have not had their time", code(Read.NEW, 1), aiming.heard(code(Read.NEW, 1)))
        now += 300
        assertEquals(code(Read.NEW, 1), aiming.heard(code(Read.NEW, 2)))
        now += 300
        assertEquals(code(Read.NEW, 1), aiming.heard(none))
        now += 400
        assertEquals("the number waits for no other code", code(Read.NEW, 2), aiming.heard(none))
        // The same code is still in sight: said after the number had its time.
        assertEquals(listOf(code(Read.NEW, 2), code(Read.KNOWN, 2)), frames(4_000, code(Read.KNOWN, 2)).map { it.second })
        val first = Aiming { now }
        assertEquals("before any words", code(Read.NEW, 1), first.heard(code(Read.NEW, 1)))
    }

    @Test
    fun `that codes did not fit is not lost behind the next one`() {
        frames(2_000, none)
        now += 200
        assertEquals(code(Read.DO_NOT_FIT, 0), aiming.heard(code(Read.DO_NOT_FIT, 0)))
        assertEquals(listOf(code(Read.DO_NOT_FIT, 0), code(Read.NEW, 1)), frames(1_500, code(Read.NEW, 1)).map { it.second })
        // Both while the number before them has its time: the one and then the other.
        aiming.heard(code(Read.DO_NOT_FIT, 0))
        assertEquals(listOf(code(Read.NEW, 1), code(Read.DO_NOT_FIT, 0), code(Read.NEW, 1)), frames(3_000, code(Read.NEW, 1), none).map { it.second })
    }

    /** Whatever the frames bring, a screen reader gets to the end of what it says. */
    @Test
    fun `no words stand for less than a second, and none but a number for less than three`() {
        val random = Random(4)
        val kinds = listOf(none, closer, still, code(Read.KNOWN, 1), code(Read.NOT_OURS, 1), code(Read.OF_ANOTHER_ANSWER, 1), code(Read.NEW, 1), code(Read.NEW, 2), code(Read.DO_NOT_FIT, 0))
        var said: PictureRead? = null
        var since = now
        repeat(50_000) {
            now += random.nextInt(120)
            val next = aiming.heard(kinds[random.nextInt(if (it % 50 == 0) kinds.size else 6)])
            if (next != said) {
                val once = next is PictureRead.Code && (next.read == Read.NEW || next.read == Read.DO_NOT_FIT)
                if (said != null) assertTrue("$said for ${now - since} ms, then $next", now - since >= if (once) Aiming.COUNT_MS else Aiming.WORDS_MS)
                said = next
                since = now
            }
        }
    }
}
