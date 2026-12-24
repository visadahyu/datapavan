package org.visadahyu.datapavan.network.outside

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The period of BH4's readings, and what ends it. */
class PeriodTest {
    private val hour = 60 * 60 * 1_000L
    private val day = 24 * hour

    /** The phone started 1,000 s before 2026-12-24 07:35 UTC. */
    private val wall = 1_798_097_700_000L
    private val now = 1_000_000L
    private val period = Period().apply { begin(now, wall) }

    @Test
    fun itBeginsAtATwoHourMarkADayBefore() {
        assertEquals("2026-12-23 06:00 UTC", 1_798_005_600_000L, period.from)
        assertEquals(0L, period.from % (2 * hour))
        period.begin(now, period.from + day)
        assertEquals("at a mark, that one", 1_798_005_600_000L, period.from)
    }

    @Test
    fun noReadingOfItEndsInsideIt() {
        val last = 50 * day
        assertFalse(period.over(now + last, wall + last))
        assertTrue("after the last, with a clock set forward", period.to > wall + last + 12 * hour)
        assertTrue(period.over(now + last + 1, wall + last + 1))
    }

    /** A clock that is set by less, or that the network corrects, changes nothing: the row goes on, days later too. */
    @Test
    fun aClockSetByMoreThanHalfADayEndsIt() {
        for (set in listOf(12 * hour, -12 * hour)) assertFalse("$set", period.over(now + 3 * day, wall + 3 * day + set))
        for (set in listOf(12 * hour + 1, -12 * hour - 1)) assertTrue("$set", period.over(now + 3 * day, wall + 3 * day + set))
        period.begin(now, wall + 40 * day)
        assertFalse("a new one is by the clock as it is then", period.over(now, wall + 40 * day))
    }
}
