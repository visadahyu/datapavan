package org.visadahyu.datapavan.network.activity

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.log.DayRecord
import org.visadahyu.datapavan.network.log.HeldRow
import org.visadahyu.datapavan.network.log.LogClock

/** The hours that make a day count, and the apps that came back into the VPN (ADR 0061, decision 4). */
class DayMarksTest {
    private class Clock(var now: Long, var zone: ZoneId) : LogClock {
        override fun now() = now
        override fun zone() = zone
    }

    private val berlin = ZoneId.of("Europe/Berlin")
    private fun at(text: String, zone: ZoneId = berlin) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
    private fun day(text: String) = java.time.LocalDate.parse(text).toEpochDay()
    private val clock = Clock(at("2026-12-20T08:20:00"), berlin)
    private val marks = DayMarks(clock).also { it.begin() }

    /** The hours of each day among [rows]. */
    private fun hours(rows: List<HeldRow> = marks.due()) = rows.filter { DayRecord.parse(it.bytes) == DayRecord.Hour }.groupingBy { it.day }.eachCount()

    /** Six hours, wherever they begin and whatever the readings' own length, are six; a minute less is five. */
    @Test
    fun aDayHasEachWholeHourOfItsReadings() {
        for ((minutes, every, whole) in listOf(Triple(359, 7, 5), Triple(360, 1, 6), Triple(360, 360, 6), Triple(361, 7, 6), Triple(59, 1, 0))) {
            val marks = DayMarks(clock).also { it.begin() }
            val end = clock.now + minutes * MINUTE
            var told = clock.now
            while (told < end) {
                val until = minOf(end, told + every * MINUTE)
                // Each reading tells the last ten seconds of the one before again.
                marks.known(told - 10_000, until)
                told = until
            }
            assertEquals("$minutes minutes", whole, hours(marks.due())[day("2026-12-20")] ?: 0)
        }
    }

    /** What the readings did not know, or while no tunnel ran, is not counted; what they knew on both sides of it adds up. */
    @Test
    fun aGapIsNotCountedAndBreaksNothing() {
        marks.known(at("2026-12-20T08:20:00"), at("2026-12-20T09:00:00"))
        assertEquals(emptyMap<Long, Int>(), hours())
        // Without usage access until noon, and the tunnel stopped for an hour.
        marks.known(at("2026-12-20T12:00:00"), at("2026-12-20T12:19:59"))
        clock.now = at("2026-12-20T13:20:00")
        marks.begin()
        marks.known(at("2026-12-20T12:19:59"), at("2026-12-20T13:20:00"))
        assertEquals("a tunnel's first reading reaches back before it", emptyMap<Long, Int>(), hours())
        marks.known(at("2026-12-20T13:19:50"), at("2026-12-20T13:20:01"))
        assertEquals(mapOf(day("2026-12-20") to 1), hours())
    }

    /** Nothing counts before a tunnel begins. */
    @Test
    fun nothingCountsBeforeATunnel() {
        val marks = DayMarks(clock)
        marks.known(clock.now, clock.now + 10 * HOUR)
        marks.forget()
        marks.known(clock.now, clock.now + 10 * HOUR)
        assertEquals(emptyMap<Long, Int>(), hours(marks.due()))
    }

    /** A sleep read once in the morning is cut at midnight, and neither day has the other's minutes. */
    @Test
    fun aNightIsCutAtMidnight() {
        clock.now = at("2026-12-20T21:30:00")
        marks.begin()
        marks.known(at("2026-12-20T21:30:00"), at("2026-12-21T06:45:00"))
        assertEquals(mapOf(day("2026-12-20") to 2, day("2026-12-21") to 6), hours())
        marks.written()
        marks.known(at("2026-12-21T06:45:00"), at("2026-12-21T07:00:00"))
        assertEquals("the quarter hour from midnight's day goes on", mapOf(day("2026-12-21") to 1), hours())
        marks.written()
        marks.known(at("2026-12-21T07:00:00"), at("2026-12-24T01:00:00"))
        assertEquals(mapOf(day("2026-12-21") to 17, day("2026-12-22") to 24, day("2026-12-23") to 24, day("2026-12-24") to 1), hours())
    }

    /** The day is the phone's own, in the zone it has now; a change of zone starts another day's count. */
    @Test
    fun theDayIsTheZonesOwn() {
        marks.known(clock.now, clock.now + HOUR / 2)
        clock.zone = ZoneId.of("Pacific/Kiritimati")
        assertEquals(day("2026-12-20"), clock.dayOf(clock.now))
        marks.known(clock.now + HOUR / 2, clock.now + HOUR)
        assertEquals("both halves lie on the same date", mapOf(day("2026-12-20") to 1), hours())
        marks.written()
        // From 22:20 there to 01:20.
        marks.known(clock.now + HOUR, clock.now + 4 * HOUR)
        assertEquals(mapOf(day("2026-12-20") to 1, day("2026-12-21") to 1), hours())
    }

    /** A clock set ahead leaps over time that did not run; one set back counts what runs again, once each. */
    @Test
    fun aClockThatIsSetMakesNoHours() {
        marks.known(clock.now, at("2026-12-20T08:50:00"))
        clock.now = at("2026-12-20T18:00:00")
        marks.clockSet()
        marks.known(at("2026-12-20T08:49:50"), at("2026-12-20T18:00:10"))
        assertEquals("ten seconds, not nine hours", emptyMap<Long, Int>(), hours())
        marks.known(at("2026-12-20T18:00:00"), at("2026-12-20T18:29:59"))
        assertEquals(emptyMap<Long, Int>(), hours())
        clock.now = at("2026-12-20T09:00:00")
        marks.clockSet()
        marks.known(at("2026-12-20T09:00:00"), at("2026-12-20T09:00:01"))
        assertEquals("half an hour, half an hour less a second, and that second", mapOf(day("2026-12-20") to 1), hours())
    }

    /** An app is told to have come back when the tunnel takes the list without it, by its UID; one that is gone from the phone is not. */
    @Test
    fun anAppComesBackWhenTheTunnelTakesTheList() {
        val uids = mapOf("a" to 10_001, "b" to 10_002, "c" to 10_003)
        fun returned() = marks.due().mapNotNull { row -> (DayRecord.parse(row.bytes) as? DayRecord.Returned)?.let { row.day to it.uids } }
        marks.took(setOf("a", "b", "gone"), uids::get)
        assertEquals("left out, none came back", emptyList<Pair<Long, Set<Int>>>(), returned())
        marks.took(setOf("a", "b", "gone"), uids::get)
        assertEquals(emptyList<Pair<Long, Set<Int>>>(), returned())
        clock.now = at("2026-12-21T00:10:00")
        marks.took(setOf("c"), uids::get)
        assertEquals(listOf(day("2026-12-21") to setOf(10_001, 10_002)), returned())
        marks.written()
        marks.took(emptySet(), uids::get)
        assertEquals(listOf(day("2026-12-21") to setOf(10_003)), returned())
        marks.returned(listOf(10_009))
        assertEquals(2, returned().size)
    }

    /** What the log took is not given again, what it did not is, and what came between waits for the next batch. */
    @Test
    fun whatWasNotWrittenIsHeld() {
        marks.returned(listOf(1))
        assertEquals(1, marks.due().size)
        marks.returned(listOf(2))
        marks.written()
        assertEquals(listOf(DayRecord.Returned(setOf(2))), marks.due().map { DayRecord.parse(it.bytes) })
        assertEquals("not written: a disk failed", 1, marks.due().size)
        marks.written()
        marks.written()
        assertTrue(marks.due().isEmpty())
    }

    /** At a wipe what waits goes, and the minutes of before it make no hour after it. */
    @Test
    fun aWipeForgetsWhatWaits() {
        marks.returned(listOf(1))
        marks.known(clock.now, clock.now + HOUR + 59 * MINUTE)
        clock.now += HOUR + 59 * MINUTE
        assertEquals(2, marks.due().size)
        marks.forget()
        marks.written()
        assertTrue(marks.due().isEmpty())
        marks.known(clock.now - 10 * MINUTE, clock.now + 59 * MINUTE)
        assertTrue(marks.due().isEmpty())
        marks.known(clock.now + 59 * MINUTE, clock.now + HOUR)
        assertEquals(1, marks.due().size)
        // A reading after the wipe tells of a sleep that began before it: only what came after counts.
        marks.written()
        clock.now += HOUR + 30 * MINUTE
        marks.forget()
        marks.known(clock.now - 30 * MINUTE, clock.now + 59 * MINUTE)
        assertTrue(marks.due().isEmpty())
        marks.known(clock.now + 59 * MINUTE, clock.now + HOUR)
        assertEquals(1, marks.due().size)
    }

    /** Each of them serves the comparison alone, for which the log must keep its days long enough. */
    @Test
    fun everyRowServesTheComparisonAlone() {
        marks.returned(listOf(1))
        marks.known(clock.now, clock.now + HOUR)
        assertEquals(listOf(true, true), marks.due().map { it.forComparing })
        assertEquals(listOf(false, false), marks.due().map { it.ofWholeDay })
    }

    private companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
    }
}
