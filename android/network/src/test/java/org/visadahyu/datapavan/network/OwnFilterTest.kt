package org.visadahyu.datapavan.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.OwnFilter.Said

/** Android's own fault after an install or update, asked for a few times and said once (ADR 0034, amended on 2026-12-23). */
class OwnFilterTest {
    private val hour = 60 * 60_000L

    @Test
    fun itIsAskedOnlyInTheBootOfAnInstall() {
        for (sdk in 29..36) {
            assertTrue("just after an update", OwnFilter.asks(sdk, sinceInstall = 2_000, sinceBoot = 100 * hour, stands = false))
            assertTrue("a tunnel started by hand hours after it", OwnFilter.asks(sdk, sinceInstall = 5 * hour, sinceBoot = 100 * hour, stands = false))
            assertFalse("a restart ended it", OwnFilter.asks(sdk, sinceInstall = 5 * hour, sinceBoot = 4 * hour, stands = false))
            assertTrue("a VPN turned off for the fault, and on again days later", OwnFilter.asks(sdk, sinceInstall = 99 * hour, sinceBoot = 100 * hour, stands = false))
            assertTrue("the notice stands, whatever the clock says", OwnFilter.asks(sdk, sinceInstall = 101 * hour, sinceBoot = 100 * hour, stands = true))
            assertTrue("a clock set back says nothing", OwnFilter.asks(sdk, sinceInstall = -hour, sinceBoot = hour, stands = false))
        }
        assertFalse("Android 17 has not the fault", OwnFilter.asks(37, sinceInstall = 0, sinceBoot = hour, stands = false))
        assertEquals("a few times", 3, OwnFilter.AT_MS.size)
        assertTrue("the last after Android has surely told of it", OwnFilter.AT_MS.last() > TunnelRoutes.TOLD_MS)
        assertEquals(OwnFilter.AT_MS.sorted(), OwnFilter.AT_MS)
    }

    @Test
    fun oneYesIsNotEnoughAndWhatCannotBeToldIsNotSaid() {
        assertNull("asked again first", OwnFilter.notice(Said.HELD, again = false, told = false, silent = false))
        assertEquals(true, OwnFilter.notice(Said.HELD, again = true, told = false, silent = false))
        for (again in listOf(false, true)) for (told in listOf(false, true)) {
            assertEquals("the notice goes", false, OwnFilter.notice(Said.CLEAR, again, told, silent = false))
            assertNull("the notice stands, and none comes", OwnFilter.notice(Said.UNKNOWN, again, told, silent = false))
            assertEquals("after a wipe", false, OwnFilter.notice(Said.HELD, again, told, silent = true))
        }
    }

    /** What becomes of the notice at each of a run's [looks], the service's own two values between them; [reaches] by the look's number. */
    private fun run(vararg looks: Said, reaches: (Int) -> Boolean = { true }): List<Boolean?> {
        var held = false
        var told = false
        return looks.mapIndexed { look, said ->
            val again = held
            held = said == Said.HELD
            OwnFilter.notice(said, again, told, silent = false).also { told = OwnFilter.told(told, it, reaches(look)) }
        }
    }

    @Test
    fun aNoticeThatTheUserSwipedAwayDoesNotComeBackInThatRun() {
        assertEquals("once, of the looks after a start", listOf(null, true, null, null), run(Said.HELD, Said.HELD, Said.HELD, Said.HELD))
        assertEquals("no word between changes nothing", listOf(null, true, null, null, null), run(Said.HELD, Said.HELD, Said.UNKNOWN, Said.HELD, Said.HELD))
        assertEquals("told anew once it had ended", listOf(null, true, false, null, true), run(Said.HELD, Said.HELD, Said.CLEAR, Said.HELD, Said.HELD))
        assertEquals("notifications allowed only later", listOf(null, true, true, null), run(Said.HELD, Said.HELD, Said.HELD, Said.HELD) { it >= 2 })
    }

    /** What the page of an app says (ADR 0073): as the notice, and still once that was told. */
    @Test
    fun aPageSaysItForAsLongAsItHolds() {
        fun stands(vararg looks: Said): List<Boolean> {
            var held = false
            var stands = false
            return looks.map { said ->
                stands = OwnFilter.stands(said, again = held, stands)
                held = said == Said.HELD
                stands
            }
        }
        assertEquals("one yes is not enough", listOf(false, true, true, true), stands(Said.HELD, Said.HELD, Said.HELD, Said.HELD))
        assertEquals("no word changes nothing", listOf(false, true, true, true), stands(Said.HELD, Said.HELD, Said.UNKNOWN, Said.HELD))
        assertEquals("nor makes two of one", listOf(false, false, false, true), stands(Said.HELD, Said.UNKNOWN, Said.HELD, Said.HELD))
        assertEquals(listOf(false, true, false, false), stands(Said.HELD, Said.HELD, Said.CLEAR, Said.HELD))
    }

    @Test
    fun theLibrarysAnswersAreReadAsItMeansThem() {
        assertEquals(listOf(Said.HELD, Said.CLEAR, Said.UNKNOWN, Said.UNKNOWN), listOf(1, 0, -1, 7).map(Said::of))
    }
}
