package org.visadahyu.datapavan.network.sensors

/**
 * When Android's record is read for the sensor log, and what each reading is for (ADR 0060, decision 4): the uses that run, each with its
 * [Naming], and those whose answer is still to come. Pure, and guarded by the log's lock: [SensorWatch] asks Android what [asks] says, on a
 * thread of its own, brings the answer to [answered], and wakes the log at [next].
 *
 * A reading is made as a use opens, to name nobody but to tell what was before it; for a camera again a second later, once its stream may
 * have begun, and for a recording that began in silence as it first has sound; and as it closes. Each is worked out a second after it. Of uses
 * shorter than ten seconds [A_MINUTE] a minute are read, so that an app that begins and ends recordings in a loop does not have Datapavan ask
 * without end; one whose opening was not read is read once it ran that long, and one of ten seconds or more always at its end.
 */
internal class Namings(private val sdk: Int, private val user: Int) {
    private enum class Why { OPENING, SOUND, RUNNING, END }

    /** One question to Android's record: what it is for is the log's own. */
    class Ask internal constructor(val kind: SensorKind, internal val of: List<Any>)

    private class Wanted(val naming: Naming, val why: Why)
    private class Due(val at: Long, val naming: Naming, val why: Why, val reading: Reading?)

    private val together = Together()

    /** What runs, and what is over and not told yet. */
    private val live = LinkedHashSet<Naming>()
    private val wanted = ArrayList<Wanted>()
    private val later = ArrayList<Pair<Long, Wanted>>()
    private val due = ArrayList<Due>()

    /** When the last short uses were first read, for a minute; and the calls that some use may still tell of. */
    private val made = ArrayDeque<Long>()
    private val calls = ArrayList<Called>()

    /**
     * The wall clock less the time since the phone started, as last heard; and once it was found set back, what it would have read by then: until it reads
     * that again, the record may hold a use of before with a time of now.
     */
    private var offset: Long? = null
    private var ahead = Long.MIN_VALUE

    /** When the clock was last found set, by the time since the phone started. */
    private var stepped = Long.MIN_VALUE

    fun clear() {
        together.clear()
        live.clear()
        wanted.clear()
        later.clear()
        due.clear()
        calls.clear()
    }

    /** A use opens at [at], or the log begins to hold one that runs; it knows what else ran from [since] on. */
    fun began(kind: SensorKind, source: Int?, number: Long, at: Moment, silenced: Boolean, since: Long): Naming {
        val naming = Naming(kind, source, number, at.elapsed, at.wall - at.elapsed, silenced, sdk, user, maxOf(since, stepped), behind = at.wall < ahead + Naming.LATE_MS)
        live += naming
        if (sounds(kind, silenced)) together.began(kind, number, at.elapsed)
        val opening = Wanted(naming, Why.OPENING)
        if (naming.asksFirst) if (affordable(naming, at.elapsed)) wanted += opening else later += at.elapsed + SHORT_MS to opening
        if (kind == SensorKind.CAMERA) later += at.elapsed + Naming.LATE_MS to Wanted(naming, Why.RUNNING)
        return naming
    }

    private fun sounds(kind: SensorKind, silenced: Boolean) = kind == SensorKind.CAMERA || !silenced || sdk < Naming.SOUND_ONLY

    fun silence(naming: Naming, at: Long, silenced: Boolean) {
        naming.silence(at, silenced)
        if (sounds(naming.kind, silenced)) together.began(naming.kind, naming.number, at) else together.ended(naming.kind, naming.number, at)
        if (!silenced && naming.asksSound && (at - naming.open >= SHORT_MS || affordable(naming, at))) wanted += Wanted(naming, Why.SOUND)
    }

    fun ended(naming: Naming, at: Long) {
        val long = at - naming.open >= SHORT_MS
        // From Android 11 on an access has its end by its beginning and its length: by the clock as it was set then, whatever was set since.
        offset?.let { if (it < naming.offset - Naming.MOVED_MS) ahead = maxOf(ahead, at + naming.offset) }
        naming.ended(at)
        together.ended(naming.kind, naming.number, at)
        if (naming.asksLast && (long || affordable(naming, at))) wanted += Wanted(naming, Why.END) else due += Due(at + Naming.LATE_MS, naming, Why.END, null)
    }

    /** Whether [naming], a use that is short or may turn out so, can be read at [at]: one that was once is to its end. */
    private fun affordable(naming: Naming, at: Long): Boolean {
        if (naming.paid) return true
        while (made.firstOrNull()?.let { at - it >= MINUTE_MS } == true) made.removeFirst()
        if (made.size >= A_MINUTE) return false
        made += at
        naming.paid = true
        return true
    }

    fun call(one: Called) {
        if (one !in calls) calls += one
    }

    /** What is to be asked of Android now, each once: one reading serves all of its kind. */
    fun asks(): List<Ask> {
        if (wanted.isEmpty()) return emptyList()
        return wanted.groupBy { it.naming.kind }.map { (kind, of) -> Ask(kind, of) }.also { wanted.clear() }
    }

    /** What came of [ask]. */
    fun answered(ask: Ask, read: RecordRead, now: Long) {
        for (one in ask.of) {
            one as Wanted
            val naming = one.naming
            if (naming !in live) continue
            when (read) {
                is Reading -> {
                    if (one.why == Why.OPENING) naming.opened(read)
                    if (one.why == Why.SOUND) naming.sounded(read)
                    due += Due(read.elapsed + Naming.LATE_MS, naming, one.why, read)
                }
                RecordRead.Failed -> when (one.why) {
                    Why.END -> due += Due(now + Naming.LATE_MS, naming, Why.END, null)
                    Why.OPENING -> if (now - naming.open < SHORT_MS) later += naming.open + SHORT_MS to one
                    Why.SOUND, Why.RUNNING -> Unit
                }
                RecordRead.Off -> {
                    naming.off()
                    live -= naming
                }
            }
        }
    }

    /** When something is due though nothing happens, by the time since the phone started. */
    fun next(): Long? = (due.map { it.at } + later.map { it.first }).minOrNull()

    /** What fell due by [now], in its order; whether a use was told, or named. */
    fun settle(now: Moment): Boolean {
        clock(now)
        live.forEach { if (it.end == null) it.clock(now.wall, now.elapsed) }
        if (due.isEmpty() && later.isEmpty()) return forgetPast(now.elapsed).let { false }
        for (one in later.filter { it.first <= now.elapsed }) {
            later.remove(one)
            val (naming, why) = one.second.naming to one.second.why
            if (naming in live && naming.end == null && naming.waits && (why == Why.OPENING || affordable(naming, now.elapsed))) wanted += one.second
        }
        var told = false
        for (one in due.filter { it.at <= now.elapsed }.sortedBy { it.at }) {
            due.remove(one)
            val naming = one.naming
            if (naming !in live) continue
            val waited = naming.waits
            when (one.why) {
                Why.OPENING, Why.SOUND -> if (naming.kind == SensorKind.MICROPHONE) naming.settleOpening(one.at, together)
                Why.RUNNING -> if (naming.end == null && one.reading != null) naming.settleRunning(one.reading, one.at, together)
                Why.END -> {
                    if (one.reading == null) naming.settle() else naming.settleEnd(one.reading, one.at, together)
                    live -= naming
                }
            }
            if (waited != naming.waits) told = true
        }
        forgetPast(now.elapsed)
        return told
    }

    private fun clock(now: Moment) {
        offset?.let {
            if (now.wall - now.elapsed < it - Naming.MOVED_MS) ahead = maxOf(ahead, now.elapsed + it)
            if (kotlin.math.abs(now.wall - now.elapsed - it) > Naming.MOVED_MS) stepped = now.elapsed
        }
        offset = now.wall - now.elapsed
    }

    /** What none of the uses can need any more goes. */
    private fun forgetPast(now: Long) {
        together.forget(minOf(now, live.mapNotNull { it.needs }.minOrNull() ?: now) - KEPT_MS)
        while (made.firstOrNull()?.let { now - it >= MINUTE_MS } == true) made.removeFirst()
    }

    /** The hour of each call that is [over] ended: nothing here dates it any more. [offset] is the wall clock less the time since the phone started. */
    fun forget(offset: Long, over: (Called) -> Boolean) {
        for (call in calls.filter(over)) {
            calls.remove(call)
            val span = call.span ?: continue
            live.forEach { it.forget(call, span, offset) }
            together.forget(span)
        }
    }

    companion object {
        /** How long a use is short, and how many such are read a minute, each two times or three. Choices, not measurements: one reading took 0.2 to 2.1 ms [lab: BH3's spike]. */
        const val SHORT_MS = 10_000L
        const val A_MINUTE = 20
        private const val MINUTE_MS = 60_000L

        /** How long past the last use that needs it what ran beside is held: the two seconds in which one is told. */
        private const val KEPT_MS = 3 * Naming.LATE_MS
    }
}
