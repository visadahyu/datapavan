package org.visadahyu.datapavan.network.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.PastDays.Reading
import org.visadahyu.datapavan.network.log.DayCount
import org.visadahyu.datapavan.network.log.DayRecord
import org.visadahyu.datapavan.network.log.SoFar

/** How long what was read of the log's days is held, and what takes it (ADR 0061, decision 4, with the build's audit of 2026-12-27, M6). */
class PastDaysTest {
    private var clock = 1_000_000L
    /** Runs as the clock is asked. */
    private var atClock: () -> Unit = {}
    private val days = PastDays { clock.also { atClock() } }
    private val read = ArrayList<Long>()
    private fun aDay() = DayRecord.Sums("", 1, emptySet(), emptyMap())

    private fun reading(today: Long = 100, retentionDays: Int = 5, lists: String = "a", wanted: () -> Boolean = { true }, sums: (Long) -> DayRecord.Sums? = { aDay() }): Reading {
        read.clear()
        return days.read(today, retentionDays, lists, wanted) { day ->
            read += day
            sums(day)
        }
    }

    /** Every day kept, once; then only the last two, and those not within the minute. */
    @Test
    fun aDayThatIsOverIsReadOnce() {
        val first = reading() as Reading.Days
        assertEquals(listOf(100L, 99L, 98L, 97L, 96L), read)
        assertEquals((96L..100).toSet(), first.days.keys)
        assertEquals(100L, first.today)
        clock += PastDays.FRESH_MS - 1
        reading()
        assertEquals(emptyList<Long>(), read)
        clock += 1
        reading()
        assertEquals("today grows, and yesterday's last records come after midnight", listOf(100L, 99L), read)
        assertEquals(5, days.size)
        // A clock that went back is no reading of a moment ago.
        clock -= 10
        reading()
        assertEquals(listOf(100L, 99L), read)
    }

    /** What is kept of the days that are over is asked for once, before them, and each that it lacks by itself; whoever keeps it is told of the end. */
    @Test
    fun whatIsKeptIsAskedForOnce() {
        val asked = ArrayList<String>()
        fun reading(today: Long, retentionDays: Int, kept: Set<Long>, wanted: () -> Boolean = { true }, sums: (Long) -> DayRecord.Sums? = { aDay() }) =
            days.read(today, retentionDays, "a", wanted, { asked += "kept"; kept.associateWith { aDay() } }, { asked += "done" }) { day ->
                asked += "$day"
                sums(day)
            }.also { read -> asked += read.javaClass.simpleName }.let { asked.toList().also { asked.clear() } }
        assertEquals("today is never one of them", listOf("kept", "100", "97", "done", "Days"), reading(100, 5, setOf(96, 98, 99)))
        clock += PastDays.FRESH_MS
        assertEquals("yesterday alone costs as much by itself", listOf("100", "99", "Days"), reading(100, 5, setOf(99)))
        assertEquals("all are held", listOf("Days"), reading(100, 5, setOf(99)))
        days.forget()
        assertEquals("nobody waits", listOf("Gone"), reading(100, 5, setOf(99), wanted = { false }))
        assertEquals("a day does not open", listOf("kept", "100", "98", "Closed"), reading(100, 5, setOf(99)) { day -> if (day == 98L) null else aDay() })
        days.forget()
        assertEquals("it went meanwhile", listOf("kept", "100", "99", "98", "97", "96", "Gone"), reading(100, 5, emptySet()) { day -> if (day == 96L) days.forget(); aDay() })
        assertEquals("with a day or two there is none to spare", listOf("100", "99", "Days"), reading(100, 2, setOf(99)))
    }

    /** A screen that goes off, a wipe, a retention chosen, the profile: nothing is held, and who shows any of it is told. */
    @Test
    fun whatTakesTheDaysLeavesNone() {
        reading()
        days.forget()
        assertEquals(0 to 1, days.size to days.clears.value)
        reading()
        assertEquals(listOf(100L, 99L, 98L, 97L, 96L), read)
    }

    /** It goes while the days are being read: what was read is not held, and not given either. */
    @Test
    fun aReadingUnderWayBringsNothingBack() {
        val gone = reading { day ->
            if (day == 98L) days.forget()
            aDay()
        }
        assertSame(Reading.Gone, gone)
        assertEquals("nor is it read to its end", listOf(100L, 99L, 98L), read)
        assertEquals(0, days.size)
        // The day could not be opened since the log was wiped under it: that is no locked phone.
        assertSame(Reading.Gone, reading { day -> if (day == 98L) null.also { days.forget() } else aDay() })
        // At the last day too.
        assertSame(Reading.Gone, reading { day -> aDay().also { if (day == 96L) days.forget() } })
        assertEquals(0, days.size)
    }

    /** Nor are days that were held given, where they go as the last of them is taken: a screen that goes off at that moment. */
    @Test
    fun daysThatGoAsTheyAreTakenAreNotGiven() {
        reading(retentionDays = 1)
        assertTrue(reading(retentionDays = 1) is Reading.Days)
        atClock = { days.forget() }
        assertSame(Reading.Gone, reading(retentionDays = 1))
        assertEquals("it was held, and not read", emptyList<Long>(), read)
    }

    /** Another day begins, or other lists are read: what was held is of no use, nor is a reading that goes on by the ones before. */
    @Test
    fun anotherDayOrOtherListsReadAllAnew() {
        reading()
        reading(today = 101)
        assertEquals(listOf(101L, 100L, 99L, 98L, 97L), read)
        assertEquals("the day past the retention is not held", 5, days.size)
        reading(today = 101, lists = "b")
        assertEquals(listOf(101L, 100L, 99L, 98L, 97L), read)
        reading(today = 100, lists = "b")
        assertEquals("a time zone before this one", listOf(100L, 99L, 98L, 97L, 96L), read)
        clock += PastDays.FRESH_MS
        val crossed = days.read(100, 5, "b", { true }) { day -> aDay().also { if (day == 99L) days.read(100, 5, "c", { true }) { aDay() } } }
        assertSame("the lists changed under it", Reading.Gone, crossed)
        assertEquals("what is held is the later one's", 5, days.size)
        reading(lists = "c") { error("read again") }
        assertEquals(emptyList<Long>(), read)
    }

    /** A day that cannot be opened now closes the whole comparison, since a day left out unsaid could be the one with the most; what was read stays. */
    @Test
    fun aDayThatDoesNotOpenIsSaid() {
        assertSame(Reading.Closed, reading { day -> aDay().takeIf { day != 97L } })
        assertEquals(3, days.size)
        reading()
        assertEquals(listOf(97L, 96L), read)
    }

    /** Nobody waits any more: the rest is not read, and what was read serves the next. */
    @Test
    fun aReadingNobodyWaitsForStops() {
        assertSame(Reading.Gone, reading(wanted = { read.size < 2 }))
        assertEquals(listOf(100L, 99L), read)
        assertEquals(2, days.size)
        reading()
        assertEquals(listOf(98L, 97L, 96L), read)
    }

    private object Counted : DayCount.Counted

    /** Counts as the log does: it goes on from what it is given, and leaves how far it came. */
    private fun counting(from: ArrayList<Boolean>, day: Long): DayRecord.Sums? = days.goingOn(day) { soFar ->
        from += soFar.counted != null
        soFar.forget()
        soFar.of(day, "a", 0, 1, setOf(1L), Counted, emptyList(), emptyList())
        aDay()
    }

    /** Today and yesterday are gone on from at the next look, a day before them never; and whatever takes the days takes how far they were counted. */
    @Test
    fun onlyTheDaysThatGrowAreGoneOnFrom() {
        val from = ArrayList<Boolean>()
        fun look(today: Long = 100, lists: String = "a"): List<Boolean> {
            from.clear()
            days.read(today, 3, lists, { true }) { counting(from, it) }
            return from.toList()
        }
        assertEquals("nothing is known yet", listOf(false, false, false), look())
        assertEquals(setOf(100L, 99L), days.growing)
        clock += PastDays.FRESH_MS
        assertEquals(listOf(true, true), look())
        clock += PastDays.FRESH_MS
        assertEquals("and again", listOf(true, true), look())
        days.forget()
        assertEquals("a screen-off", emptySet<Long>(), days.growing)
        assertEquals(listOf(false, false, false), look())
        assertEquals("another day", listOf(false, false, false), look(today = 101))
        assertEquals("other lists", listOf(false, false, false), look(today = 101, lists = "b"))
    }

    /** Two readings at once never go on from the same count, one that fails leaves none, and one whose days went meanwhile brings none back. */
    @Test
    fun aCountIsGoneOnFromByOneReadingAtATime() {
        val from = ArrayList<Boolean>()
        reading(retentionDays = 1)
        counting(from, 100)
        days.goingOn(100) { mine ->
            assertTrue("held from the look before", mine.counted != null)
            counting(from, 100)
            aDay()
        }
        assertEquals("the second began anew", listOf(false, false), from)
        assertEquals(null, days.goingOn(100) { null })
        assertEquals("a day that does not open", emptySet<Long>(), days.growing)
        days.goingOn(100) { soFar ->
            soFar.of(100, "a", 0, 1, setOf(1L), Counted, emptyList(), emptyList())
            days.forget()
            aDay()
        }
        assertEquals("the screen went off meanwhile", emptySet<Long>(), days.growing)
    }

    /** What is held to go on from has none of the sums' rows that it met, which are the largest there are, and nothing once it is let go of. */
    @Test
    fun whatIsHeldToGoOnFromIsSmallAndGoes() {
        val soFar = SoFar()
        soFar.of(100, "a", 2, 7, setOf(1L), Counted, listOf(DayRecord.Hour, aDay(), DayRecord.Returned(setOf(5))), listOf(3L))
        assertEquals(listOf(DayRecord.Hour, DayRecord.Returned(setOf(5))), soFar.own)
        assertEquals(listOf(3L), soFar.older)
        soFar.forget()
        assertEquals(listOf(null, emptySet<Long>(), emptyList<DayRecord>(), emptyList<Long>()), listOf(soFar.counted, soFar.keys, soFar.own, soFar.older))
    }
}
