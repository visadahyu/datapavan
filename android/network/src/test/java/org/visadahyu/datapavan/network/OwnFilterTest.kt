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
    fun itIsAskedOnlyInTheBootAndTheDayOfAnInstall() {
        for (sdk in 29..36) {
            assertTrue("just after an update", OwnFilter.asks(sdk, sinceInstall = 2_000, sinceBoot = 100 * hour, stands = false))
            assertTrue("a tunnel started by hand hours after it", OwnFilter.asks(sdk, sinceInstall = 5 * hour, sinceBoot = 100 * hour, stands = false))
            assertFalse("a restart ended it", OwnFilter.asks(sdk, sinceInstall = 5 * hour, sinceBoot = 4 * hour, stands = false))
            assertFalse("no habit: a phone that is never restarted", OwnFilter.asks(sdk, sinceInstall = 25 * hour, sinceBoot = 100 * hour, stands = false))
            assertTrue("but where the notice stands", OwnFilter.asks(sdk, sinceInstall = 25 * hour, sinceBoot = 100 * hour, stands = true))
            assertTrue("a clock set back says nothing", OwnFilter.asks(sdk, sinceInstall = -hour, sinceBoot = hour, stands = false))
        }
        assertFalse("Android 17 has not the fault", OwnFilter.asks(37, sinceInstall = 0, sinceBoot = hour, stands = false))
        assertEquals("a few times", 3, OwnFilter.AT_MS.size)
        assertTrue("the last after Android has surely told of it", OwnFilter.AT_MS.last() > TunnelRoutes.TOLD_MS)
        assertEquals(OwnFilter.AT_MS.sorted(), OwnFilter.AT_MS)
    }

    @Test
    fun oneYesIsNotEnoughAndWhatCannotBeToldIsNotSaid() {
        assertNull("asked again first", OwnFilter.notice(Said.HELD, again = false, silent = false))
        assertEquals(true, OwnFilter.notice(Said.HELD, again = true, silent = false))
        for (again in listOf(false, true)) {
            assertEquals("the notice goes", false, OwnFilter.notice(Said.CLEAR, again, silent = false))
            assertNull("the notice stands, and none comes", OwnFilter.notice(Said.UNKNOWN, again, silent = false))
            assertEquals("after a wipe", false, OwnFilter.notice(Said.HELD, again, silent = true))
        }
    }

    @Test
    fun theLibrarysAnswersAreReadAsItMeansThem() {
        assertEquals(listOf(Said.HELD, Said.CLEAR, Said.UNKNOWN, Said.UNKNOWN), listOf(1, 0, -1, 7).map(Said::of))
    }
}
