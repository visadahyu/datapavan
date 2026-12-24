package org.visadahyu.datapavan.network.outside

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What was read before a clear, or while it goes on, says nothing after it (BH4). */
class ClearsTest {
    private val clears = Clears()
    private val said = mutableListOf<String>()

    private fun say(what: String, at: Int) = clears.since(at) { said += what }

    @Test
    fun aReadingSaysWhatItReadUntilAClear() {
        val at = clears.now()
        assertTrue(say("before", at))
        clears.clear(engine = {}, then = { said += "cleared" })
        assertFalse("begun before the clear", say("late", at))
        assertTrue(say("after", clears.now()))
        assertEquals(listOf("before", "cleared", "after"), said)
    }

    /**
     * The engine's count goes to nought within the clear. A reading that took one side of it before and the other after would
     * take what the tunnel carried for what went outside.
     */
    @Test
    fun aReadingBegunWhileTheEngineIsClearedSaysNothingEither() {
        var within = -1
        val before = clears.now()
        clears.clear(
            engine = {
                within = clears.now()
                assertFalse("begun before, and read as the engine is cleared", say("across", before))
            },
            then = {},
        )
        assertFalse("begun beside the engine's clear", say("within", within))
        assertEquals(emptyList<String>(), said)
    }
}
