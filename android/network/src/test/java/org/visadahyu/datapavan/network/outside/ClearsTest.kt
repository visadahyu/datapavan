package org.visadahyu.datapavan.network.outside

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What was read before a clear, or while it goes on, says nothing after it (BH4). */
class ClearsTest {
    private val clears = Clears()
    private val said = mutableListOf<String>()

    private fun say(what: String, at: Int?) = clears.since(at) { said += what }

    @Test
    fun aReadingSaysWhatItReadUntilAClear() {
        val at = clears.begin()
        assertTrue(say("before", at))
        clears.done(clears.clear(engine = {}, then = { said += "cleared" }))
        assertFalse("begun before the clear", say("late", at))
        assertTrue(say("after", clears.begin()))
        assertEquals(listOf("before", "cleared", "after"), said)
    }

    /**
     * The readings' own state is cleared on their thread, a moment after. A reading begun in between, beside an engine that counts from
     * nought, would be compared with one of before it.
     */
    @Test
    fun noReadingBeginsBetweenAClearAndItsOwnTurnOnTheReadingsThread() {
        val one = clears.clear(engine = {}, then = {})
        assertNull(clears.begin())
        assertFalse(say("between", clears.begin()))
        // Another came before the first one's turn: that turn is not the last.
        val two = clears.clear(engine = {}, then = {})
        clears.done(one)
        assertNull(clears.begin())
        clears.done(two)
        assertTrue(say("after both", clears.begin()))
        clears.done(one)
        assertTrue("a turn that comes late takes nothing back", say("still", clears.begin()))
    }

    /**
     * The engine's count goes to nought within the clear. A reading that took one side of it before and the other after would
     * take what the tunnel carried for what went outside.
     */
    @Test
    fun aReadingBegunWhileTheEngineIsClearedSaysNothingEither() {
        val before = clears.begin()
        clears.clear(
            engine = {
                assertNull("nor does one begin beside the engine's clear", clears.begin())
                assertFalse("begun before, and read as the engine is cleared", say("across", before))
            },
            then = {},
        )
        assertFalse(say("late", before))
        assertEquals(emptyList<String>(), said)
    }
}
