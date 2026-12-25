package org.visadahyu.datapavan.network.sensorspike

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.visadahyu.datapavan.network.log.SensorRecord

/** What the lab sets up for the check of the screen (debug builds only): a made-up day that the history's own reader reads. */
class ProductLabTest {
    /** Three uses with their times and the day's one record, on a day of 23, 24 or 25 hours alike, none outside it. */
    @Test
    fun theMadeUpDayIsADayOfTheHistory() {
        val zone = ZoneId.of("Europe/Berlin")
        for (date in listOf("2026-12-22", "2026-10-25", "2026-03-29")) {
            val midnight = ZonedDateTime.parse("${date}T00:00:00+01:00[Europe/Berlin]").toLocalDate().atStartOfDay(zone)
            val day = midnight.toLocalDate().toEpochDay()
            val rows = MadeDay.of(day, zone)
            assertEquals(listOf(day), rows.map { it.day }.distinct())
            assertEquals(listOf(false, false, false, true), rows.map { it.ofWholeDay })
            val read = rows.map { assertNotNull(date, SensorRecord.parse(it.bytes)).let { _ -> SensorRecord.parse(it.bytes)!! } }
            val uses = read.filterIsInstance<SensorRecord.Session>()
            val (from, until) = midnight.toInstant().toEpochMilli() to midnight.plusDays(1).toInstant().toEpochMilli()
            assertEquals(date, listOf(from, until), listOf(uses.first().start.wall, uses.last().end.wall))
            assertEquals("cut at both its midnights", listOf(null, null), listOf(uses.first().start.by, uses.last().end.by))
            assertEquals(2, (read.last() as SensorRecord.Day).recordings)
        }
    }
}
