package org.visadahyu.datapavan.network.sensors

/**
 * The uses that "Now" holds once they are over and go on in no other (ADR 0060, decision 3), for a day after their end: at most
 * [SensorLog.MAX_SESSIONS]. Every age goes by the time since the phone started, so a clock that is set empties nothing. Guarded by the
 * sensor log's lock, as the log that fills it is.
 */
internal class HeldUses {
    /** Both edges a call's, and the hour over: the apps alone, together for each most likely one; it goes by steps of six hours ([HeldUse.goesAt]). */
    private class Beside(val kind: SensorKind, val goes: Long, val names: Names, var recorded: Boolean)

    /** In the order they began. */
    private val over = ArrayList<HeldUse>()
    private val beside = ArrayList<Beside>()

    /** How many the bound dropped of each kind, by the hour of the time since the phone started. */
    private val dropped = HashMap<Pair<Long, SensorKind>, Int>()

    /** Of each kind, till when a use that went by steps of six hours may have ended within the last day. */
    private val went = HashMap<SensorKind, Long>()

    /** The last number given to a use whose beginning was forgotten. */
    private var another = 0L

    fun clear() {
        over.clear()
        beside.clear()
        dropped.clear()
        went.clear()
        another = 0
    }

    /** [use] is over, and goes on in no other. */
    fun add(use: HeldUse, now: Long) {
        use.settle()
        use.ended()
        if (use.noTime) return putBeside(use, now)
        over.add(over.indexOfLast { it.number < use.number } + 1, use)
        if (over.size > SensorLog.MAX_SESSIONS) drop(now)
    }

    /**
     * Drops one for the bound: of all but the [SensorLog.RECENT_SESSIONS] last begun the shortest, by the length of the whole, so that a
     * flood of short ones pushes out no long one, and the latest show whatever their length.
     */
    private fun drop(now: Long) {
        val shortest = over.subList(0, over.size - SensorLog.RECENT_SESSIONS).minBy { it.length }
        over.remove(shortest)
        dropped.merge(now / HOUR_MS to shortest.kind, 1, Int::plus)
    }

    private fun putBeside(use: HeldUse, now: Long) {
        val names = use.undated
        val goes = use.goes ?: return
        val same = beside.find { it.kind == use.kind && it.goes == goes && most(it.names.inferred()) == most(names) }
        val recorded = use.alone != null
        if (same != null) same.names.add(names).also { same.recorded = same.recorded && recorded }
        else if (beside.size < SensorHistory.MOST_APPS) beside += Beside(use.kind, goes, Names().add(names), recorded)
        else dropped.merge(now / HOUR_MS to use.kind, 1, Int::plus)
    }

    /** Forgets each call that is [gone] at [now], of these uses and of the [live] ones ([HeldUse.forget]); whether anything went. */
    fun forget(now: Long, since: Long, live: List<HeldUse>, gone: (Called) -> Boolean): Boolean {
        val (touched, others) = over.partition { it.forget(since, { --another }, gone) }
        // One with no beginning stands no more where it began.
        over.clear()
        val (timeless, held) = touched.partition { it.noTime && !it.waits }
        over += (held + others).sortedBy { it.number }
        timeless.forEach { putBeside(it, now) }
        return live.count { it.forget(since, { --another }, gone) } + touched.size > 0
    }

    /** What ended a day ago goes, whether or not it still has its end. */
    fun expire(now: Long): Boolean {
        val sure = went.values.removeAll { it <= now }
        val steps = over.mapNotNull { use -> use.goes?.let { use.kind to it } } + beside.map { it.kind to it.goes }
        for ((kind, goes) in steps) if (goes <= now && goes + HeldUse.WIDE_MS > now) went.merge(kind, goes + HeldUse.WIDE_MS, ::maxOf)
        val uses = over.removeAll { (it.goes ?: it.end.at?.elapsed?.plus(HeldUse.DAY_MS) ?: Long.MAX_VALUE) <= now }
        val names = beside.removeAll { it.goes <= now }
        val counts = dropped.keys.removeAll { (hour, _) -> now / HOUR_MS - hour > 24 }
        return uses || names || counts || sure
    }

    /** The kinds of which nothing says that none was seen, though none is held: one may have gone before its day was over. */
    fun went(): Set<SensorKind> = went.keys.toSet()

    /** Answers came: what is whole needs no question any more. */
    fun settle() = over.forEach { it.settle() }

    /** Those that stand by themselves, for the count at an unlock. */
    fun held(): List<HeldUse> = over

    /** The questions its uses still wait for. */
    fun asked(): List<Asked> = over.flatMap { it.asked() }

    /**
     * What a screen is shown of these and of the [live] ones, at [now], the log having begun or been cleared at [since]: in the order
     * they began, one with no beginning by its end, and one that has neither yet last.
     */
    fun seen(now: Moment, since: Long, live: List<Pair<HeldUse, Boolean>>): Triple<List<SeenUse>, List<SeenBeside>, Map<SensorKind, Int>> {
        val wide = now.elapsed - since >= HeldUse.WIDE_MS
        val order = compareBy<Pair<HeldUse, Boolean>>({ (use, _) -> (use.start.at ?: use.end.at ?: now).elapsed }, { it.first.number })
        val (cards, others) = (over.map { it to false } + live).sortedWith(order).partition { (use, _) -> tells(use, now.elapsed, since) }
        val apps = LinkedHashMap<Pair<SensorKind, String>, Pair<Names, Boolean>>()
        // A use that runs is in no such list: its page has it as in use now once it may say so.
        val timeless = if (!wide) emptyList() else beside.map { Triple(it.kind, it.names.inferred(), it.recorded) } +
            others.filterNot { it.first.running }.map { (use, _) -> Triple(use.kind, use.undated, use.alone != null) }
        for ((kind, names, recorded) in timeless) apps.merge(kind to most(names), Names().add(names) to recorded) { one, other -> one.first.add(other.first) to (one.second && other.second) }
        val told = apps.entries.sortedWith(compareBy({ it.key.first }, { it.key.second })).map { (key, of) -> SeenBeside(key.first, of.first.inferred(), of.second) }
        val counts = SensorKind.entries.associateWith { kind -> dropped.entries.sumOf { (of, count) -> if (of.second == kind) count else 0 } }.filterValues { it > 0 }
        return Triple(cards.map { (use, silenced) -> shown(use, silenced, now) }, told, counts)
    }

    /** When the view next changes by the time alone, after [now]: what [seen] tells only from then on, or no longer. */
    fun turns(now: Long, since: Long, live: List<HeldUse>): Long {
        val waiting = (over + live).filter { it.end.gone && !it.start.gone }.mapNotNull { it.start.at?.elapsed?.plus(HeldUse.WIDE_MS) }
        return (waiting + (since + HeldUse.WIDE_MS) + (since + HeldUse.DAY_MS)).filter { it > now }.minOrNull() ?: Long.MAX_VALUE
    }

    /** Whether [use] is told by itself: one without an edge only where the call can lie anywhere in six hours or more. */
    private fun tells(use: HeldUse, now: Long, since: Long): Boolean {
        if (!use.start.gone && !use.end.gone) return true
        if (use.noTime) return false
        return (use.end.at?.elapsed ?: now) - (use.start.at?.elapsed ?: since) >= HeldUse.WIDE_MS
    }

    private fun shown(use: HeldUse, silencedNow: Boolean, now: Moment) = SeenUse(
        use.number, use.kind, use.source, use.camera, side(use.start, now), side(use.end, now), use.running, use.pieces, use.during,
        use.silence(silencedNow), use.silenceMs, use.inferred, use.recorded, use.recordWaits,
    )

    private fun side(end: HeldUse.End, now: Moment): SeenUse.Side? {
        val at = end.at ?: return null
        return SeenUse.Side(now.wall - (now.elapsed - at.elapsed), at.elapsed, end.by ?: Edge.SENSOR, at.interactive, at.locked)
    }

    private companion object {
        const val HOUR_MS = 3_600_000L

        fun most(names: Inferred): String = names.candidates.firstOrNull()?.app ?: names.basis.name
    }
}
