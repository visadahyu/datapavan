package org.visadahyu.datapavan.network.sensors

import java.time.LocalDate
import java.time.ZoneId
import java.util.TreeMap
import org.visadahyu.datapavan.network.log.HeldRow
import org.visadahyu.datapavan.network.log.LogClock
import org.visadahyu.datapavan.network.log.SensorRecord

/**
 * What the sensor log has for the sealed history and is not written yet (ADR 0060, decision 3, amended 2026-12-23), in memory
 * alone, made into [SensorRecord]s as they are due. Its one promise beside the records' own words is that **no row tells when a
 * call was, by itself or with the others**:
 * - a use with its own two times goes out with the connection log's next batch, as a flow does;
 * - all else of a day is in **the day's one record** ([SensorRecord.Day]), of one length whatever is in it: the count and
 *   minutes of what ran under the phone's own call mode, of the uses that have no times alone, so that they point at none that
 *   has; the uses with no time, told together for each most likely app, so that no two calls are told apart; and what still
 *   ran as the day ended, so that a recorder that never stops is in the history;
 * - a day has one only where the log ran for [ENOUGH_MS] of it, since a record of ten minutes would date a call to them. It goes
 *   once [SETTLED_MS] of the next day have passed and Android's usage events of that time were read, or as the log ends.
 *
 * What is held is lost at a death of the process. Guarded by the sensor log's lock, as the log that fills it is.
 */
internal open class SensorHistory(private val clock: LogClock) {
    /** The uses with no time whose most likely app is the same; [recorded], as long as each of them had it alone in Android's own record. */
    private class Touched(val kind: SensorKind) {
        val names = Names()
        var recorded = true
        var outsideMs = 0L
        var maybeMs = 0L
        var silencedMs = 0L
    }

    /** What ran under the phone's own call mode: how many uses, and the time that at least one of them did. */
    private class Counted {
        var uses = 0
        private var spans = emptyList<SensorUse.Span>()
        val ms: Long get() = spans.sumOf { it.until - it.from }

        fun add(more: Counted) = add(more.uses, more.spans)

        fun add(uses: Int, more: List<SensorUse.Span>) {
            this.uses += uses
            val joined = ArrayList<SensorUse.Span>()
            for (span in (spans + more).sortedBy { it.from }) {
                val last = joined.lastOrNull()
                if (last != null && span.from <= last.until) joined[joined.lastIndex] = last.copy(until = maxOf(last.until, span.until)) else joined += span
            }
            spans = joined
        }
    }

    /** A local day since the log or the history began in it, or since its midnight. */
    private class Day(val day: Long) {
        var ranMs = 0L
        val counted = SensorKind.entries.associateWith { Counted() }
        val touched = LinkedHashMap<Pair<SensorKind, String>, Touched>()
        val running = ArrayList<Triple<SensorKind, Boolean, () -> Inferred>>()
        var leftOut = 0

        fun touched(kind: SensorKind, names: Inferred): Touched? {
            val most = kind to most(names)
            if (most !in touched && touched.size >= MOST_APPS) return null.also { leftOut++ }
            return touched.getOrPut(most) { Touched(kind) }
        }

        /** The same day met twice, a clock having been set back. */
        fun add(other: Day) {
            ranMs += other.ranMs
            for ((kind, counted) in other.counted) this.counted.getValue(kind).add(counted)
            for ((_, more) in other.touched) touched(more.kind, more.names.inferred())?.let {
                it.names.add(more.names)
                it.recorded = it.recorded && more.recorded
                it.outsideMs += more.outsideMs
                it.maybeMs += more.maybeMs
                it.silencedMs += more.silencedMs
            }
            running += other.running
            leftOut += other.leftOut
        }
    }

    private val timed = ArrayList<SensorUse>()

    /** The day the log runs in; and those that are over, of which the log ran enough. */
    private var open: Day? = null
    private val over = TreeMap<Long, Day>()

    /** What [due] gave last and nobody said is [written]: the uses with their times, and the days. */
    private var given: Pair<List<SensorUse>, Collection<Day>>? = null

    /** The history begins now, on [day]: nothing of before is written any more, and its hours count from here. */
    open fun begin(day: Long) {
        forget()
        open = Day(day)
    }

    /** Nothing of before now is written any more; nor of after, until it [begin]s. */
    open fun forget() {
        timed.clear()
        over.clear()
        open = null
        given = null
    }

    /** The log ran for [ms] more of the day. */
    open fun ran(ms: Long) {
        open?.let { it.ranMs += ms }
    }

    /** The day is over, and [day] begins. */
    open fun turn(day: Long) {
        close()
        open = Day(day)
    }

    /**
     * The day the log ran in ends, for its record where it ran enough of it. One that a clock was set back into goes with the
     * part before, while that is not written.
     */
    private fun close() {
        open?.takeIf { it.ranMs >= ENOUGH_MS || it.day in over || given?.second.orEmpty().any { gone -> gone.day == it.day } }?.let(::hold)
        open = null
    }

    private fun hold(day: Day) {
        over[day.day]?.add(day) ?: over.put(day.day, day)
    }

    /** One of [kind] still ran as [day] ended; [names] gives its apps once they are told, but where Android's record had [recorded] alone. */
    open fun running(day: Long, kind: SensorKind, recorded: String? = null, names: () -> Inferred) {
        held(day)?.running?.add(Triple(kind, recorded != null, if (recorded == null) names else ({ names().only(recorded) })))
    }

    /** [use] is over, and all that will be told of it is. */
    open fun use(use: SensorUse) {
        if (use.times != null) return hold(use)
        val day = held(use.endDay) ?: return
        if (use.inCalls.isNotEmpty()) day.counted.getValue(use.kind).add(1, use.inCalls)
        val names = use.recorded?.let(use.inferred::only) ?: use.inferred
        if (use.hasRow) day.touched(use.kind, names)?.let {
            it.names.add(names)
            it.recorded = it.recorded && use.recorded != null
            it.outsideMs += use.days.sumOf { day -> day.outsideMs }
            it.maybeMs += use.days.sumOf { day -> day.maybeMs }
            it.silencedMs += use.days.sumOf { day -> day.silencedMs }
        }
    }

    /** Of too many the shortest goes, so that no flood of short ones pushes out a long one; its day counts it. */
    private fun hold(use: SensorUse) {
        timed += use
        if (timed.size > MOST) timed.minBy(::length).let {
            timed.remove(it)
            leftOut(it.endDay)
        }
    }

    /** One more use of [day] than could be held. */
    open fun leftOut(day: Long) {
        held(day)?.let { it.leftOut++ }
    }

    /** [day] while its record is still to come; null for one that has none. */
    private fun held(day: Long): Day? = open?.takeIf { it.day == day } ?: over[day]

    /** What [due] gave last is on the disk, or is not to be; a later part of one of its days that is too short by itself goes. */
    fun written() {
        for (gone in given?.second.orEmpty()) if (over[gone.day]?.let { it.ranMs < ENOUGH_MS } == true) over.remove(gone.day)
        given = null
    }

    /** What [due] gave and was not [written], a disk or a Keystore having failed, is held as before. */
    private fun takeBack() {
        val (uses, days) = given ?: return
        given = null
        for (day in days) {
            over.put(day.day, day)?.let(day::add)
        }
        val since = timed.toList()
        timed.clear()
        (uses + since).forEach(::hold)
    }

    /**
     * The rows due at [now], held until they are [written]; [readUntil], up to when the usage events were read. [closing], as
     * the log ends: then every day that is held goes, the one it ends in too where it ran enough of it, and nothing else will.
     */
    fun due(now: Long, readUntil: Long, closing: Boolean): List<HeldRow> {
        takeBack()
        // Read once: a zone changed in between would cut a use at another's midnights.
        val zone = clock.zone()
        val uses = timed.toList()
        timed.clear()
        if (closing) close()
        val days = over.values.filter { closing || minOf(now, readUntil) >= startOf(it.day + 1, zone) + SETTLED_MS }
        days.forEach { over.remove(it.day) }
        given = uses to days
        return uses.flatMap { rows(it, zone) } + days.map { HeldRow(it.day, record(it).bytes(), ofWholeDay = true) }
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
            rows += HeldRow(day, SensorRecord.Session(use.kind, use.source, use.camera, from, to, use.silence, told(use.inferred), use.recorded).bytes())
            if (to === last) return rows
            from = midnight
        }
    }

    private fun startOf(day: Long, zone: ZoneId): Long = LocalDate.ofEpochDay(day).atStartOfDay(zone).toInstant().toEpochMilli()

    /** The uses of one app each together, in an order that is their apps' alone: which came first is not told. */
    private fun record(day: Day): SensorRecord.Day {
        fun <T> inOrder(all: List<T>, kind: (T) -> SensorKind, names: (T) -> Inferred) = all.sortedWith(compareBy(kind).thenBy { most(names(it)) })
        val touched = day.touched.values.map {
            SensorRecord.Touched(it.kind, coarse(it.outsideMs), coarse(it.maybeMs), coarse(it.silencedMs), undated(it.names.inferred()), it.recorded)
        }
        val running = day.running.map { (kind, recorded, names) -> Triple(kind, recorded, names()) }.groupBy { (kind, _, names) -> kind to most(names) }.map { (most, all) ->
            SensorRecord.Running(most.first, undated(Names().also { sum -> all.forEach { sum.add(it.third) } }.inferred()), all.all { it.second })
        }
        val (microphone, camera) = day.counted.getValue(SensorKind.MICROPHONE) to day.counted.getValue(SensorKind.CAMERA)
        return SensorRecord.Day(
            microphone.uses, minutes(microphone.ms), camera.uses, minutes(camera.ms), day.leftOut + (running.size - MOST_APPS).coerceAtLeast(0),
            inOrder(touched, { it.kind }, { it.inferred }), inOrder(running, { it.kind }, { it.inferred }).take(MOST_APPS),
        )
    }

    /** What the history keeps of [inferred]: a question no reading answered is not "in a moment" there. */
    private fun told(inferred: Inferred) = if (inferred.basis == Basis.NOT_YET) Inferred(Basis.NOT_TOLD) else inferred

    private fun length(use: SensorUse) = use.times?.let { it.end.elapsed - it.start.elapsed } ?: 0

    companion object {
        /** The most uses held with their times: 256 took 0.2 MB of a JVM's heap with six candidates each. */
        const val MOST = 256

        /** The most apps told of in each part of a day's record. */
        const val MOST_APPS = 64

        /**
         * How much of a day the log ran, at the least, for the day to have its record. A choice and not a measurement (the
         * maintainer, 2026-12-23): it dates a call to six hours at the best.
         */
        const val ENOUGH_MS = 6 * 3_600_000L

        /**
         * How long after a day's end its record goes at the earliest: longer than anything a use's word waits for with the phone
         * awake, a ring ([SensorLog.RING_MS]) and a reading with the screen off (a minute) among them.
         */
        const val SETTLED_MS = 15 * 60_000L

        /** Whole minutes, rounded up. */
        internal fun minutes(ms: Long): Int = ((ms + 59_999) / 60_000).toInt()

        /**
         * Minutes in steps, rounded up, whole hours from the first on: beside a time that is known, as when an app was opened, an
         * exact number would date the call that ended a recording.
         */
        internal fun coarse(ms: Long): Int = minutes(ms).let { all -> STEPS.firstOrNull { all <= it } ?: ((all + 59) / 60 * 60) }

        private val STEPS = listOf(0, 1, 5, 15, 30, 60)

        /**
         * The apps of a use that has no time: of their reasons only what the phone was set to ([Reason.AT_ANY_TIME]), since the
         * connections say when an app was in use. That one of these was active too is not said either, for the same reason. That one
         * left with none was, its name in the list says in any case (ADR 0060, decision 8). Why none is known may date it too, as
         * "before the phone's first unlock" does.
         */
        private fun undated(names: Inferred): Inferred = when (names.basis) {
            Basis.EVENTS -> names.copy(candidates = names.candidates.map { it.copy(reasons = it.reasons intersect Reason.AT_ANY_TIME) })
            Basis.NO_ACCESS -> names
            else -> Inferred(Basis.NOT_TOLD)
        }

        /** By what the uses without times are told together: the most likely app, or why none is known. */
        private fun most(names: Inferred): String = names.candidates.firstOrNull()?.app ?: undated(names).basis.name
    }
}
