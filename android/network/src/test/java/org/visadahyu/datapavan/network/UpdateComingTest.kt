package org.visadahyu.datapavan.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** An update of Advanced, told by Android's sessions before it ends the process (ADR 0034, amended on 2026-12-22). */
class UpdateComingTest {
    private val names = mutableMapOf<Int, String?>()
    private val asked = mutableListOf<Int>()
    private var now = 1_000L
    private val update = UpdateComing("org.example.own", { asked += it; names[it] }, { now })

    @Test
    fun onlyAnUpdateOfItsOwnIsComingAndOnlyUntilItIsOver() {
        assertFalse(update.coming)
        names[1] = "org.example.other"
        assertFalse(update.sign(1))
        assertFalse("another app's", update.coming)
        names[2] = "org.example.own"
        assertTrue(update.sign(2))
        assertTrue(update.coming)
        update.finished(1)
        assertTrue("another session's end is none of it", update.coming)
        update.finished(2)
        assertFalse("given up, or installed", update.coming)
    }

    @Test
    fun aSessionWithNoNameIsAskedAgainAndAnotherAppsOnce() {
        names[1] = "org.example.other"
        repeat(3) { update.sign(1) }
        assertEquals("its name is asked once", listOf(1), asked)
        assertFalse(update.sign(2))
        assertFalse(update.coming)
        names[2] = "org.example.own"
        assertTrue("the installer named it later", update.sign(2))
        assertTrue(update.coming)
        update.finished(1)
        names[1] = "org.example.own"
        assertTrue("a number used again is asked anew", update.sign(1))
    }

    @Test
    fun anUpdateThatIsNeverFinishedCountsForAnHourAfterItsLastSign() {
        names[1] = "org.example.own"
        update.sign(1)
        now += TunnelRoutes.MOST_MS - 1
        assertTrue(update.coming)
        update.sign(1)
        now += TunnelRoutes.MOST_MS - 1
        assertTrue("each sign counts anew", update.coming)
        now += 1
        assertFalse(update.coming)
        update.sign(1)
        assertTrue("it goes on", update.coming)
    }
}
