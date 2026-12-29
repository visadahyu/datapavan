package org.visadahyu.datapavan.network.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A shorter retention deletes days at once and for good: it is asked about first, where days go, and only there (ADR 0037, amended on 2026-12-29). */
class RetentionTapsTest {
    private var kept = 30
    private val chosen = mutableListOf<Int>()
    private var asked: ShorterLog? = null

    /** The counts asked of the log and not answered yet, in their order, and the retentions they were asked for. */
    private val waiting = ArrayDeque<(Int?) -> Unit>()
    private val counted = mutableListOf<Int>()

    private val taps = RetentionTaps(
        kept = { kept },
        lost = { days, told ->
            counted += days
            waiting += told
        },
        choose = { days ->
            chosen += days
            kept = days
        },
        ask = { asked = it },
    )

    @Test
    fun `a choice that keeps as much or more is taken at once`() {
        kept = 7
        taps.tapped(7)
        taps.tapped(30)
        assertEquals(listOf(7, 30), chosen)
        assertEquals(0, waiting.size)
        assertNull(asked)
    }

    @Test
    fun `a shorter one that deletes no day is taken without a question`() {
        taps.tapped(7)
        assertEquals(emptyList<Int>(), chosen)
        waiting.removeFirst()(0)
        assertEquals(listOf(7), chosen)
        assertNull(asked)
    }

    @Test
    fun `one that deletes days waits for the yes`() {
        taps.tapped(1)
        assertEquals(listOf(1), counted)
        waiting.removeFirst()(22)
        assertEquals(ShorterLog(1, 22), asked)
        assertEquals(emptyList<Int>(), chosen)
        taps.confirmed(asked!!)
        assertEquals(listOf(1), chosen)
        assertNull(asked)
    }

    @Test
    fun `a no chooses nothing`() {
        taps.tapped(0)
        waiting.removeFirst()(3)
        taps.cancelled()
        assertEquals(emptyList<Int>(), chosen)
        assertNull(asked)
        assertEquals(30, kept)
    }

    @Test
    fun `where the days could not be counted, it asks`() {
        taps.tapped(7)
        waiting.removeFirst()(null)
        assertEquals(ShorterLog(7, null), asked)
        assertEquals(emptyList<Int>(), chosen)
    }

    @Test
    fun `an answer that comes after a no, or after the screen was left, asks nothing and chooses nothing`() {
        taps.tapped(1)
        taps.cancelled()
        waiting.removeFirst()(5)
        assertNull(asked)
        taps.tapped(1)
        taps.cancelled()
        waiting.removeFirst()(0)
        assertEquals(emptyList<Int>(), chosen)
    }

    @Test
    fun `a yes is for its own question, and a count still under way then changes nothing`() {
        taps.tapped(7)
        waiting.removeFirst()(2)
        val first = asked!!
        taps.tapped(1)
        taps.confirmed(first)
        waiting.removeFirst()(0)
        assertEquals(listOf(7), chosen)
        assertNull(asked)
    }

    @Test
    fun `asked without a number since the count took too long, the question stays as it is`() {
        taps.tapped(7)
        val told = waiting.removeFirst()
        told(null)
        told(0)
        assertEquals(ShorterLog(7, null), asked)
        assertEquals(emptyList<Int>(), chosen)
        told(4)
        assertEquals(ShorterLog(7, null), asked)
    }

    @Test
    fun `the last tap holds, whatever comes of one before it`() {
        taps.tapped(1)
        taps.tapped(30)
        waiting.removeFirst()(0)
        assertEquals(listOf(30), chosen)
        assertNull(asked)

        taps.tapped(1)
        taps.tapped(7)
        waiting.removeFirst()(5)
        assertNull(asked)
        waiting.removeFirst()(2)
        assertEquals(ShorterLog(7, 2), asked)

        // A tap beside an open question takes its place.
        taps.tapped(30)
        assertNull(asked)
        assertEquals(listOf(30, 30), chosen)
    }

    @Test
    fun `the days that go are those that expiry would delete`() {
        val today = 20_816L
        val stored = listOf(today, today - 1, today - 6, today - 7, today - 29)
        assertEquals(5, ConnectionLog.lost(stored, 0, today))
        assertEquals(4, ConnectionLog.lost(stored, 1, today))
        assertEquals(2, ConnectionLog.lost(stored, 7, today))
        assertEquals(0, ConnectionLog.lost(stored, 30, today))
        assertEquals(0, ConnectionLog.lost(emptyList(), 0, today))
        // A day filed ahead, by a clock that was wrong and set back since: none deletes it, a shorter time does not.
        assertEquals(0, ConnectionLog.lost(listOf(today + 3), 1, today))
        assertEquals(1, ConnectionLog.lost(listOf(today + 3), 0, today))
    }
}
