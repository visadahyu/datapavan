package org.visadahyu.datapavan.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.UpdateComing.Session

/** An update of Advanced, told by Android's sessions before it ends the process (ADR 0034, amended on 2026-12-22). */
class UpdateComingTest {
    private val sessions = mutableMapOf<Int, Session?>()
    private val asked = mutableListOf<Int>()
    private var now = 1_000L
    private val update = UpdateComing({ asked += it; sessions[it] }, { now })
    private val ours = Session(own = true, trusted = true)
    private val minute = 60_000L

    /** Any app may make a session that names Advanced, with no permission: it would take Android's filter from every app. */
    @Test
    fun aSessionCountsOnlyOfAnInstallerThatMayUpdateAdvanced() {
        val installs = { name: String -> name == "org.example.store" }
        assertTrue("the one that installed it", UpdateComing.trusted("org.example.shop", "org.example.shop", installs))
        assertTrue("one that may install packages", UpdateComing.trusted("org.example.store", "org.example.shop", installs))
        assertFalse("any other app", UpdateComing.trusted("org.example.game", "org.example.shop", installs))
        assertFalse("no name", UpdateComing.trusted(null, null, installs))
        sessions[1] = Session(own = true, trusted = false)
        repeat(3) { assertFalse(update.sign(1, opened = true)) }
        assertEquals("no halves for it", 0L, update.left)
        assertEquals("and asked once", listOf(1), asked)
    }

    @Test
    fun onlyAnUpdateOfItsOwnIsComingFromItsOpeningUntilItIsOver() {
        sessions[1] = Session(own = false, trusted = false)
        assertFalse("another app's", update.sign(1, opened = true))
        sessions[2] = ours
        assertFalse("one that waits, as for Wi-Fi", update.sign(2, opened = false))
        assertEquals(0L, update.left)
        now += 600 * minute
        assertTrue("opened to be written", update.sign(2, opened = true))
        assertEquals(TunnelRoutes.MOST_MS, update.left)
        update.finished(1)
        assertTrue("another session's end is none of it", update.left > 0)
        update.finished(2)
        assertEquals("given up, or installed", 0L, update.left)
    }

    @Test
    fun aSessionWithNoNameIsAskedAgain() {
        assertFalse(update.sign(2, opened = true))
        sessions[2] = ours
        assertTrue("the installer named it later", update.sign(2, opened = true))
        sessions[1] = Session(own = false, trusted = false)
        update.sign(1, opened = true)
        update.finished(1)
        sessions[1] = ours
        assertTrue("a number used again is asked anew", update.sign(1, opened = true))
    }

    /** What an app could keep going for a month by one word an hour (the review of 2026-12-23, C1). */
    @Test
    fun anHourADayIsAllWhateverIsSaidOfTheSessions() {
        fun halved(days: Int, each: (Int) -> Unit): Long {
            var sum = 0L
            for (step in 0 until days * 24 * 60) {
                each(step)
                if (update.left > 0) sum += minute
                now += minute
            }
            return sum
        }
        sessions[1] = ours
        assertEquals("one that goes on begins no other hour", TunnelRoutes.MOST_MS, halved(30) { if (it % 59 == 0) update.sign(1, opened = true) })
        update.finished(1)
        now += UpdateComing.DAY_MS
        val month = halved(30) {
            // One made anew every ten minutes.
            sessions[it / 10 + 2] = ours
            if (it % 10 == 0) update.sign(it / 10 + 2, opened = true)
            if (it % 10 == 9) update.finished(it / 10 + 2)
        }
        assertTrue("nor does a chain of them: $month", month <= 30 * TunnelRoutes.MOST_MS)
    }

    @Test
    fun aSessionBesideAnotherBeginsNoOtherHour() {
        for (id in 1..4) sessions[id] = ours
        update.sign(1, opened = true)
        for (id in 2..4) {
            now += 10 * minute
            update.sign(id, opened = true)
            update.finished(id - 1)
        }
        assertEquals("counted from the first of them", TunnelRoutes.MOST_MS - 30 * minute, update.left)
    }

    @Test
    fun aSecondUpdateOfTheDayHasWhatTheFirstLeft() {
        sessions[1] = ours
        update.sign(1, opened = true)
        now += 10 * minute
        update.finished(1)
        now += 300 * minute
        sessions[2] = ours
        assertTrue(update.sign(2, opened = true))
        assertEquals(50 * minute, update.left)
        update.finished(2)
        now += UpdateComing.DAY_MS
        sessions[3] = ours
        update.sign(3, opened = true)
        assertEquals("the next day's", TunnelRoutes.MOST_MS, update.left)
    }
}
