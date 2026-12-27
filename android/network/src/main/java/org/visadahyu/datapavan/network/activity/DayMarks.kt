package org.visadahyu.datapavan.network.activity

import java.time.LocalDate
import org.visadahyu.datapavan.network.log.DayRecord
import org.visadahyu.datapavan.network.log.HeldRow
import org.visadahyu.datapavan.network.log.HeldRows
import org.visadahyu.datapavan.network.log.LogClock

/**
 * What the log's days need besides their records to be compared (ADR 0061, decision 4), held until the log's next batch: each
 * whole hour in which the network part ran and could tell the apps' states, and the apps that came back into the VPN. The log
 * writes them only while it keeps its records for 30 days.
 *
 * **The hours** are added up from the readings of the apps' states ([StateTracker]), not from a timer, so that the hours of a sleep
 * count once they were read. What is added within one local day makes its hours, wherever the gaps are; what is left as the day
 * ends is lost, and so is what a death of the process takes: a day then counts for less than it was, never for more.
 *
 * **An app came back** when the tunnel took the user's list without it, not when the user tapped: until then it was outside. Where
 * no tunnel runs, the next one takes the list, and no hour is counted before that: the tap's day serves then.
 *
 * One for the process ([current]), across the tunnel's starts. In memory alone; it goes with the process and at each clear.
 */
internal class DayMarks(private val clock: LogClock) : HeldRows {
    private val waiting = ArrayList<HeldRow>()

    /** Told the same as the log is given, whatever the log keeps, where the user turned the baseline on. */
    @Volatile
    var baseline: BaselineStore? = null

    /** How many of [waiting] the log was given last. */
    private var given = 0

    /** Up to when the readings' time is counted, by the wall clock; nothing before a tunnel [begin]s. */
    private var counted = Long.MAX_VALUE
    private var day = Long.MIN_VALUE

    /** Of [day], less than an hour. */
    private var ms = 0L

    /** The apps left out, as the tunnel last had them in this process. */
    private var outside = emptySet<String>()

    /** A tunnel starts now: nothing of before is counted. */
    @Synchronized
    fun begin() {
        counted = clock.now()
    }

    /** The wall clock was set: what it leapt over was no time that ran, and what it went back over was counted. */
    @Synchronized
    fun clockSet() {
        counted = clock.now()
    }

    /** A reading told the apps' states [from] a moment [until] another; the readings tell the last moments of the one before again. */
    @Synchronized
    fun known(from: Long, until: Long) {
        val zone = clock.zone()
        var at = maxOf(from, counted)
        while (at < until) {
            val of = clock.dayOf(at, zone)
            val end = minOf(until, LocalDate.ofEpochDay(of + 1).atStartOfDay(zone).toInstant().toEpochMilli())
            if (of != day) {
                day = of
                ms = 0
            }
            ms += end - at
            while (ms >= HOUR_MS) {
                ms -= HOUR_MS
                waiting += HeldRow(of, DayRecord.Hour.bytes(), forComparing = true)
                baseline?.hour(of)
            }
            at = end
            counted = until
        }
    }

    /** The tunnel has the user's [list] of apps left out from now on: those it had and has no longer came back. */
    @Synchronized
    fun took(list: Set<String>, uidOf: (String) -> Int?) {
        val back = outside - list
        outside = list
        returned(back.mapNotNull(uidOf))
    }

    /** The apps [uids] came back into the VPN, today. */
    @Synchronized
    fun returned(uids: Collection<Int>) {
        if (uids.isEmpty()) return
        val day = clock.dayOf(clock.now())
        waiting += HeldRow(day, DayRecord.Returned(uids.toSet()).bytes(), forComparing = true)
        baseline?.returned(day, uids.toSet())
    }

    @Synchronized
    override fun due(): List<HeldRow> = waiting.toList().also { given = it.size }

    @Synchronized
    override fun written() {
        waiting.subList(0, given).clear()
        given = 0
    }

    @Synchronized
    override fun forget() {
        waiting.clear()
        given = 0
        ms = 0
        if (counted != Long.MAX_VALUE) counted = clock.now()
    }

    companion object {
        private const val HOUR_MS = 3_600_000L

        /** The process's own. */
        val current = DayMarks(LogClock.Phone)
    }
}
