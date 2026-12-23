package org.visadahyu.datapavan.network.sensors

import java.time.LocalDate
import java.time.ZoneId
import java.util.TreeMap
import org.visadahyu.datapavan.network.log.HeldRow
import org.visadahyu.datapavan.network.log.LogClock
import org.visadahyu.datapavan.network.log.SensorRecord

/**
 * What the sensor log has for the sealed history and is not written yet (ADR 0060, decision 3), in memory alone, made into
 * [SensorRecord]s as they are due. Its one promise beside the records' own words is that **no row's place tells when a call
 * was**:
 * - a use with its own two times goes out with the connection log's next batch, as a flow does;
 * - a use with no time waits for the end of the day it ended on, and goes with that day's record of calls, which every day
 *   has: all of them in one batch, the first once [SETTLED_MS] of the next day have passed and Android's usage events of
 *   that time were read. By then every use of the day has been told, so that none comes after the others and says that it
 *   ended last; and they go in the order of their bytes, not of their times.
 *
 * What is held is lost at a death of the process, and at a stop the uses and the counts of the day that is not over: written
 * then they would date the calls between two stops. Guarded by the sensor log's lock, as the log that fills it is.
 */
internal open class SensorHistory(private val clock: LogClock) {
    /** A local day, until its rows go. */
    private class Day {
        /** Null while the day is not over, and for a day the log did not run to the end of. */
        var calls: CallDay? = null
        val untimed = ArrayList<SensorUse>()
        var leftOut = 0

        fun add(over: CallDay) {
            val before = calls ?: CallDay(over.day)
            calls = CallDay(
                over.day, before.recordings + over.recordings, before.microphoneMs + over.microphoneMs,
                before.cameras + over.cameras, before.cameraMs + over.cameraMs,
            )
        }
    }

    private val timed = ArrayList<SensorUse>()
    private val days = TreeMap<Long, Day>()

    /** What [due] gave last and nobody said is [written]: the uses with their times, and the days. */
    private var given: Pair<List<SensorUse>, Map<Long, Day>>? = null

    /** [use] is over, and all that will be told of it is. */
    open fun use(use: SensorUse) {
        if (!use.hasRow) return
        val day = days.getOrPut(use.endDay, ::Day)
        hold(if (use.times != null) timed else day.untimed, use, day)
    }

    /** Of too many the shortest goes, so that no flood of short ones pushes out a long one; [day] counts it. */
    private fun hold(held: MutableList<SensorUse>, use: SensorUse, day: Day) {
        held += use
        if (held.size > MOST) held.remove(held.minBy(::length)).also { day.leftOut++ }
    }

    /** A day is over, with what ran in its calls; one the clock was set back into is handed over twice, and is one here. */
    open fun day(over: CallDay) {
        days.getOrPut(over.day, ::Day).add(over)
    }

    /** One more use of [day] than could be held. */
    open fun leftOut(day: Long) {
        days.getOrPut(day, ::Day).leftOut++
    }

    /** Nothing of before now is written any more. */
    open fun forget() {
        timed.clear()
        days.clear()
        given = null
    }

    /** What [due] gave last is on the disk, or is not to be. */
    fun written() {
        given = null
    }

    /** What [due] gave and was not [written], a disk or a Keystore having failed, is held as before. */
    private fun takeBack() {
        val (uses, gone) = given ?: return
        given = null
        for ((day, held) in gone) {
            val now = days.put(day, held) ?: continue
            now.calls?.let(held::add)
            held.leftOut += now.leftOut
            now.untimed.forEach { hold(held.untimed, it, held) }
        }
        val since = timed.toList()
        timed.clear()
        for (use in uses + since) hold(timed, use, days.getOrPut(use.endDay, ::Day))
    }

    /**
     * The rows due at [now], held until they are [written]; [readUntil], up to when the usage events were read. [closing], as
     * the log ends: then every day that is over goes, whole or not, and nothing else will.
     */
    fun due(now: Long, readUntil: Long, closing: Boolean): List<HeldRow> {
        takeBack()
        // Read once: a zone changed in between would cut a use at another's midnights.
        val zone = clock.zone()
        val uses = timed.toList()
        val rows = uses.flatMapTo(ArrayList()) { rows(it, zone) }
        timed.clear()
        given = uses to emptyMap()
        val today = clock.dayOf(now, zone)
        val last = days.entries.lastOrNull { (day, held) ->
            if (closing) day < today else held.calls != null && minOf(now, readUntil) >= startOf(day + 1, zone) + SETTLED_MS
        }?.key ?: return rows
        // A use told so late that its day had gone waits here for the next day that goes, and is filed under its own.
        val going = days.headMap(last, true)
        for ((day, held) in going) {
            held.calls?.let { rows += HeldRow(day, record(it, held.leftOut).bytes()) }
            rows += held.untimed.map { record(it).bytes() }.sortedWith(::compare).map { HeldRow(day, it) }
        }
        given = uses to going.toMap()
        going.clear()
        return rows
    }

    /** [use]'s own times, a row for each local day, cut at each midnight. */
    private fun rows(use: SensorUse, zone: ZoneId): List<HeldRow> {
        val times = checkNotNull(use.times)
        val end = times.end.wall
        // Both by the clock as it was set at the end: a clock set meanwhile changes no length.
        var from = SensorRecord.Side(end - (times.end.elapsed - times.start.elapsed), times.startedBy, times.start.interactive, times.start.locked)
        val last = SensorRecord.Side(end, times.endedBy, times.end.interactive, times.end.locked)
        val rows = ArrayList<HeldRow>(1)
        while (true) {
            val day = clock.dayOf(from.wall, zone)
            val midnight = SensorRecord.Side(startOf(day + 1, zone), null)
            val to = if (end <= midnight.wall) last else midnight
            rows += HeldRow(day, SensorRecord.Session(use.kind, use.source, use.camera, from, to, use.silence, told(use.inferred)).bytes())
            if (to === last) return rows
            from = midnight
        }
    }

    private fun startOf(day: Long, zone: ZoneId): Long = LocalDate.ofEpochDay(day).atStartOfDay(zone).toInstant().toEpochMilli()

    private fun record(calls: CallDay, leftOut: Int) = SensorRecord.Calls(
        calls.recordings, minutes(calls.microphoneMs), calls.cameras, minutes(calls.cameraMs), leftOut,
    )

    private fun record(use: SensorUse): SensorRecord {
        val known = told(use.inferred)
        // Why no app is known may itself date it, as "before the phone's first unlock" does; without its reasons a list does not.
        val apps = when (known.basis) {
            Basis.EVENTS -> known.copy(candidates = known.candidates.map { it.copy(reasons = emptySet()) })
            Basis.NO_ACCESS -> known
            else -> Inferred(Basis.NOT_TOLD)
        }
        return SensorRecord.Untimed(
            use.kind, minutes(use.days.sumOf { it.outsideMs }), minutes(use.days.sumOf { it.maybeMs }),
            minutes(use.days.sumOf { it.silencedMs }), apps,
        )
    }

    /** What the history keeps of [inferred]: a question no reading answered is not "in a moment" there. */
    private fun told(inferred: Inferred) = if (inferred.basis == Basis.NOT_YET) Inferred(Basis.NOT_TOLD) else inferred

    private fun minutes(ms: Long): Int = ((ms + 59_999) / 60_000).toInt()

    private fun length(use: SensorUse) = use.times?.let { it.end.elapsed - it.start.elapsed } ?: use.days.sumOf { it.outsideMs + it.maybeMs }

    private fun compare(a: ByteArray, b: ByteArray): Int {
        for (i in 0 until minOf(a.size, b.size)) if (a[i] != b[i]) return a[i].compareTo(b[i])
        return a.size - b.size
    }

    companion object {
        /**
         * The most uses held with their times, and the most of one day without. Both full took 0.4 MB of a JVM's heap with six
         * candidates each, and 2.3 MB with every bound of theirs reached too, no name shared in either.
         */
        const val MOST = 256

        /**
         * How long after a day's end its rows go at the earliest: longer than anything a use's word waits for with the phone
         * awake, a ring ([SensorLog.RING_MS]) and a reading with the screen off (a minute) among them.
         */
        const val SETTLED_MS = 15 * 60_000L
    }
}
