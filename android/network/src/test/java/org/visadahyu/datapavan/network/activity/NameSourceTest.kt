package org.visadahyu.datapavan.network.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.SendMarks.ANALYTICS
import org.visadahyu.datapavan.network.activity.SendMarks.LOCATION
import org.visadahyu.datapavan.network.activity.SendMarks.OFF_LIST
import org.visadahyu.datapavan.network.activity.SendMarks.TOTAL
import org.visadahyu.datapavan.network.log.DayRecord
import org.visadahyu.datapavan.network.log.LogRecord

/**
 * Where a name came from decides no mark (the build's review of 2026-12-27, major 1): the same bytes to the same places, named by the
 * connection itself on some days and by a DNS answer alone, or by nothing, on others, as when the user turns WireGuard on or off for an
 * app, are no first send and no day above the most, and "nothing" is not said of them; nor can another app's lookups bring any of it
 * about. By the log and by the baseline, from the same records.
 */
class NameSourceTest {
    private val app = MadeUpList.APP
    private val lists = List(Baseline.KINDS) { it + 1L }
    private val today = 29L

    private val dns = 0
    private val hello = 1
    private val nothing = 4

    private fun to(name: String, by: Int, bytes: Long) = MadeUpList.segment(name, by, bytes)

    /** The same through a WireGuard tunnel with the destinations kept: no hello is read there. */
    private fun tunnelled(name: String, by: Int, bytes: Long) = MadeUpList.segment(name, by, bytes, via = LogRecord.VIA_TUNNEL, tunnel = 5)

    private fun counted(records: List<LogRecord>) = DayCounter(MadeUpList.trackers, { null }, { null }).also { it.take(records) }.apps()

    /** Twenty-nine days with [before], and today with [now], beside each other by the log and by the baseline. */
    private fun compared(before: List<LogRecord>, now: List<LogRecord>): List<Compared> {
        val days = (0..today).associateWith { counted(if (it == today) now else before) }
        val held = days.mapValues { (day, apps) -> HeldDay(day, DayRecord.Sums("", 24, emptySet(), apps)) }
        val baseline = days.entries.sortedBy { it.key }.fold(Baseline.begin(-1, lists)) { of, (day, apps) ->
            of.with(listOf(Baseline.Seen(day, 6).also { seen -> apps[app]?.let { seen.take(app, it) } }), day, lists)
        }
        return listOf(Compared.of(today, today, held, Compared.App(app, null)), baseline.compared(Compared.App(app, null)))
    }

    private fun marks(before: List<LogRecord>, now: List<LogRecord>) = compared(before, now).map { it.marks }

    private val nothingThere = setOf(R.plurals.past_nothing_there, R.string.past_nothing_there_short, R.string.past_since_nothing_there, R.string.past_since_nothing_there_short)
    private fun saysNothing(of: Compared, place: Int) = PastRows.place(of, place, compares = true).any { it.words in nothingThere }

    private val none = listOf(0, 0)

    /** The review's case A: 400 KB a day to one tracker, by a DNS answer's name for 29 days and by the hello's today; and the other way round. */
    @Test
    fun aTrackerThatBeginsToSayItsNameIsNoFirstSend() {
        val byDns = listOf(to("a.counts.example", dns, 400_000))
        val bySelf = listOf(to("a.counts.example", hello, 400_000))
        assertEquals(none, marks(byDns, bySelf))
        assertEquals(none, marks(bySelf, byDns))
        for (of in compared(byDns, bySelf)) assertFalse("nothing is said of 29 days with 400 KB each", saysNothing(of, ANALYTICS))
    }

    /** Its case B: 5 MB to a tracker and 0.5 MB elsewhere each day, today all of it named by DNS alone. */
    @Test
    fun aTrackerThatNoLongerSaysItsNameIsNoOtherPlace() {
        val before = listOf(to("a.counts.example", hello, 5_000_000), to("own.app.example", hello, 500_000))
        val now = listOf(to("a.counts.example", dns, 5_000_000), to("own.app.example", dns, 500_000))
        assertEquals(none, marks(before, now))
        assertEquals(none, marks(now, before))
    }

    /** WireGuard turned on and off with the destinations kept: no hello is read in the tunnel, and of what had no DNS answer either there is no name at all. */
    @Test
    fun wireGuardTurnedOnAndOffMarksNothing() {
        val outside = listOf(to("a.counts.example", hello, 5_000_000), to("a.where.example", hello, 400_000), to("own.app.example", hello, 50_000))
        val inside = listOf(tunnelled("a.counts.example", dns, 5_000_000), tunnelled("", nothing, 400_000), tunnelled("own.app.example", dns, 50_000))
        val unnamed = listOf(tunnelled("", nothing, 5_450_000))
        for (tunnel in listOf(inside, unnamed)) {
            assertEquals("turned on", none, marks(outside, tunnel))
            assertEquals("turned off", none, marks(tunnel, outside))
            for (of in compared(tunnel, outside)) for (place in listOf(ANALYTICS, LOCATION)) assertFalse("$place", saysNothing(of, place))
        }
    }

    /** C1: another app's lookup makes this one no sender to trackers, on the day it names this one's server so nor on the day it no longer does. */
    @Test
    fun anotherAppsLookupBringsNoMarkAndNoNothing() {
        val own = listOf(to("own.app.example", dns, 2_000_000))
        val named = listOf(to("a.counts.example", dns, 2_000_000))
        assertEquals(none, marks(own, named))
        assertEquals("the lookups stop", none, marks(named, own))
        for (of in compared(named, own)) assertFalse(saysNothing(of, OFF_LIST))
        for (of in compared(own, named)) assertEquals("nor is it told as one that sent to them", 0L, of.beside[ANALYTICS].sent)
    }

    /** What it can do is silence one kind for another app: the other kinds and the total go on, and so does a first send above what it could have been. */
    @Test
    fun oneKindIsSilencedAndNothingElse() {
        val before = listOf(to("a.counts.example", dns, 400_000), to("own.app.example", hello, 400_000))
        val now = listOf(to("a.counts.example", hello, 400_000), to("a.where.example", hello, 12_000), to("own.app.example", hello, 400_000))
        assertEquals(List(2) { SendMarks.first(LOCATION) }, marks(before, now))
        val more = listOf(to("a.counts.example", hello, 9_000_000))
        assertEquals(List(2) { SendMarks.above(TOTAL) or SendMarks.above(ANALYTICS) }, marks(before, more))
        val small = listOf(to("a.counts.example", dns, 9_999), to("own.app.example", hello, 400_000))
        assertEquals("less than a first send", List(2) { SendMarks.first(ANALYTICS) }, marks(small, listOf(to("a.counts.example", hello, 10_000), to("own.app.example", hello, 400_000))))
    }
}
