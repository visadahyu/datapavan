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
    private fun next(after: Return.After, meant: Boolean? = true, setupDone: Boolean = true, inARow: Int = 0, carried: Boolean = false) =
        Return.next(after, meant, setupDone, inARow, carried)

    @Test
    fun onlyATunnelMeantToRunComesBack() {
        for (after in listOf(DEATH, UPDATE)) {
            assertEquals("$after", START, next(after))
            assertEquals("$after, stopped by the user or taken by another VPN", STAY_OFF, next(after, meant = false))
        }
        assertEquals("the settings closed: Android made a running tunnel's service again", START, next(DEATH, meant = null))
        assertEquals("the settings closed: nothing says that it ran", STAY_OFF, next(UPDATE, meant = null))
    }

    /** After a wipe while the tunnel ran (ADR 0047, decision 7, amended on 2026-12-22): the disk says nothing of it. */
    @Test
    fun afterAWipeADeathComesBackAndAnUpdateDoesNot() {
        for (meant in listOf(true, false, null)) {
            assertEquals("a death, the frozen copy back: as it was", START, next(DEATH, meant, setupDone = false, carried = true))
            assertEquals("a death with no copy: it comes back and holds every app", START, next(DEATH, meant, setupDone = false))
            assertEquals("an update", STAY_OFF, next(UPDATE, meant, setupDone = false))
        }
        assertTrue("no copy: held", HeldStart.holds(HeldStart.byUser(null), setupDone = false, frozen = false))
        assertFalse("the copy back: not held", HeldStart.holds(HeldStart.byUser(null), setupDone = false, frozen = true))
        assertEquals("the copy came back, the wipe's own mark on onboarding not yet made", START, next(DEATH, meant = false, carried = true))
        for (carried in listOf(true, false)) {
            assertEquals("the bound holds there too", listOf(START, START, START, GIVE_UP), (0..3).map { next(DEATH, false, setupDone = false, it, carried) })
        }
    }

    @Test
    fun threeStartsInARowAreTheMost() {
        for (after in listOf(DEATH, UPDATE)) {
            assertEquals(listOf(START, START, START, GIVE_UP, GIVE_UP), (0..4).map { next(after, inARow = it) })
            assertEquals("not meant to run: nothing to give up", STAY_OFF, next(after, meant = false, inARow = 3))
        }
    }

    /**
     * What brings the tunnel back after a death is Android's to make again: a started service that nothing binds, in the
     * tunnel's own process, which the process's death ends with the tunnel. The tunnel's own is not made again (run 51065722188).
     */
    @Test
    fun theServiceAndroidMakesAgainIsBesideTheTunnelsInItsProcess() {
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        fun service(name: String) = checkNotNull(Regex("<service\\s[^>]*android:name=\"${Regex.escape(name)}\"[^>]*>").find(manifest)) { "$name is not in the manifest" }.value
        fun process(name: String) = Regex("android:process=\"([^\"]*)\"").find(service(name))?.groupValues?.get(1)
        val keeper = ".${Return.Keeper::class.java.name.substringAfterLast('.')}"
        assertEquals(process(".NetworkVpnService"), process(keeper))
        assertEquals(":network", process(keeper))
        for (name in listOf(keeper, ".CarriedJob")) assertTrue(name, service(name).contains("android:exported=\"false\""))
        assertFalse("a service that Android could bind as a VPN's is forgotten with the tunnel", service(keeper).contains("BIND_VPN_SERVICE"))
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
