package org.visadahyu.datapavan.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.Return.After.DEATH
import org.visadahyu.datapavan.network.Return.After.UPDATE
import org.visadahyu.datapavan.network.Return.Next.GIVE_UP
import org.visadahyu.datapavan.network.Return.Next.START
import org.visadahyu.datapavan.network.Return.Next.STAY_OFF

/** When the tunnel starts again by itself (ADR 0034, amended on 2026-12-22). */
class ReturnTest {
    private fun next(after: Return.After, meant: Boolean? = true, setupDone: Boolean = true, inARow: Int = 0) =
        Return.next(after, meant, setupDone, inARow)

    @Test
    fun onlyATunnelMeantToRunComesBack() {
        for (after in listOf(DEATH, UPDATE)) {
            assertEquals("$after", START, next(after))
            assertEquals("$after, stopped by the user or taken by another VPN", STAY_OFF, next(after, meant = false))
            assertEquals("$after, before onboarding is done", STAY_OFF, next(after, setupDone = false))
            assertEquals("$after, before onboarding is done, the settings closed", STAY_OFF, next(after, meant = null, setupDone = false))
        }
        assertEquals("the settings closed: Android made a running tunnel's service again", START, next(DEATH, meant = null))
        assertEquals("the settings closed: nothing says that it ran", STAY_OFF, next(UPDATE, meant = null))
    }

    @Test
    fun threeStartsInARowAreTheMost() {
        for (after in listOf(DEATH, UPDATE)) {
            assertEquals(listOf(START, START, START, GIVE_UP, GIVE_UP), (0..4).map { next(after, inARow = it) })
            assertEquals("not meant to run: nothing to give up", STAY_OFF, next(after, meant = false, inARow = 3))
        }
    }

    @Test
    fun oneDeathAloneMakesNoSoundAndItsNoticeGoesWithTheReturn() {
        assertFalse("one death alone does not sound", Return.sounds(0))
        assertEquals("and its notice goes as soon as the tunnel is back", 0L, Return.noticeStaysMs(0))
        for (row in 1..2) {
            assertTrue("$row in a row before sound", Return.sounds(row))
            assertEquals("and stay a while, in which the next may come", Return.UP_MS, Return.noticeStaysMs(row))
        }
    }

    @Test
    fun lostOrClosedSettingsSayNothingOfTheTunnel() {
        assertEquals(true, Return.meant(open = true, lost = false) { true })
        assertEquals(false, Return.meant(open = true, lost = false) { false })
        // Lost settings are open and empty: read as an answer, they would leave the tunnel off after a death.
        assertNull("lost", Return.meant(open = true, lost = true) { false })
        assertNull("not open", Return.meant(open = false, lost = false) { false })
        assertEquals("the tunnel comes back, and holds every app", START, next(DEATH, meant = Return.meant(open = true, lost = true) { false }))
    }

    @Test
    fun anUpdateStartsNoTunnelThatTheUserSawOff() {
        assertFalse("never seen off", TunnelState.offBefore(null, 20))
        assertTrue("seen off under the install before", TunnelState.offBefore(10, 20))
        assertFalse("the screen opened since the update, before its return", TunnelState.offBefore(20, 20))
    }

    @Test
    fun meantToRunIsThisBootsTunnelThatNobodyEnded() {
        assertTrue("it ran in this boot", TunnelState.meantToRun(ranIn = 7, now = 7, slotTaken = false))
        assertFalse("in the one before", TunnelState.meantToRun(6, 7, false))
        assertFalse("stopped by the user, who takes the boot away", TunnelState.meantToRun(-1, 7, false))
        assertFalse("a phone that counts no boots", TunnelState.meantToRun(-1, -1, false))
        assertFalse("another VPN took the slot", TunnelState.meantToRun(7, 7, true))
    }
}
