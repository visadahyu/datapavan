package org.visadahyu.datapavan.network.sensors

/**
 * A use that runs, with sound or [silenced]; or one that [paused]: it is over, and another piece may still go on from it
 * ([SensorLog.NEAR_CALL_MS]). Once one did, that pause is time of the use too ([within]).
 */
internal data class Ran(val use: HeldUse, val silenced: Boolean, val paused: Boolean = false, val within: Boolean = !paused)

/**
 * How long which uses ran at once while the screen was off since the phone was last unlocked, for the line outside the app
 * ([ScreenOffLine]; ADR 0060, decision 3, amended 2026-12-25): which of them that line may count is known only at the unlock, or once a use
 * is over, so the time is held by who ran.
 *
 * - **A phone call changes nothing in it.** The time of a call, of its ring and of [SensorLog.NEAR_CALL_MS] on either side counts as what
 *   ran just before, with the sound or the silence it had then. So what a use has here is the same with a call in it and without; were a
 *   call's minutes taken off, or its silence, what is missing would tell how long it was. The silence a card tells of once the call's hour
 *   is over is of here too ([HeldUse.silencedAwayMs]), or the two together would tell it.
 * - **No moment of a call is held,** nor how long a use ran that lost its beginning with the call's hour ([forgetCall]), which would tell it.
 */
internal class RanTogether {
    /** A stretch over which the same ran; [window], which screen-off time since an unlock it lies in, null while the screen was on. */
    private class Stretch(val ran: Set<Ran>, var ms: Long, val window: Int?)

    /** What a call may still make its own, the oldest first; and what ran just before that. */
    private val open = ArrayDeque<Stretch>()
    private var before: Set<Ran> = emptySet()

    private var microphone = Tally()
    private var cameras = Tally()

    /** Which time since an unlock this is, and whether the screen is off. */
    private var window = 0
    private var dark = false

    /** When the screen first went off since the last unlock, by the time since the phone started, how often it did, and for how long in all. */
    var began: Long? = null
        private set
    var times = 0
        private set
    var offMs = 0L
        private set

    /** The screen went off at [at], or came on. */
    fun screen(off: Boolean, at: Long) {
        if (off && !dark) {
            began = began ?: at
            times++
        }
        dark = off
    }

    /** For [ms] more [ran] was in use, away from any call as far as is known. */
    fun ran(ms: Long, ran: Set<Ran>) {
        if (dark) offMs += ms
        val stretch = window.takeIf { dark }
        val last = open.lastOrNull()
        if (last != null && last.window == stretch && last.ran == ran) last.ms += ms else open += Stretch(ran, ms, stretch)
    }

    /** For [ms] more a call was up or had just ended. */
    fun besideCall(ms: Long) {
        if (dark) offMs += ms
        add(before, ms, window.takeIf { dark }, inCall = true)
    }

    /** No call that is still to come makes anything its own but the last [keep] milliseconds. */
    fun settled(keep: Long) {
        var over = open.sumOf { it.ms } - keep
        while (over > 0) {
            val first = open.first()
            val ms = minOf(over, first.ms)
            before = first.ran
            add(before, ms, first.window)
            first.ms -= ms
            over -= ms
            if (first.ms == 0L) open.removeFirst()
        }
    }

    /** A call began: the last [keep] milliseconds are its own. */
    fun callBegan(keep: Long) {
        settled(keep)
        for (stretch in open) add(before, stretch.ms, stretch.window, inCall = true)
        open.clear()
    }

    private fun add(ran: Set<Ran>, ms: Long, window: Int?, inCall: Boolean = false) {
        for (one in ran) one.use.ranOn(ms, one, off = window != null, inCall)
        if (window != this.window) return
        for (kind in SensorKind.entries) tally(kind).add(ran.filterTo(HashSet()) { it.use.kind == kind && !it.use.lengthUntold }, ms)
    }

    /** A call's hour is over: a use that it began does not count here, and for how long it ran goes, until the line has it ([HeldUse.entersLine]). */
    fun forgetCall() {
        for (one in listOf(microphone, cameras)) one.replace { it.takeUnless { ran -> ran.use.lengthUntold } }
    }

    private fun tally(kind: SensorKind) = if (kind == SensorKind.MICROPHONE) microphone else cameras

    /** [one] goes on in [next]: [both] is the two. */
    fun goesOn(one: HeldUse, next: HeldUse, both: HeldUse) = replace {
        if (it.use === one) it.copy(use = both, within = true) else if (it.use === next) it.copy(use = both) else it
    }.also { if (both.lengthUntold) forgetCall() }

    /** [use] is over and goes on in no other: from here on it is known whether it [counts]. */
    fun over(use: HeldUse, counts: Boolean) {
        microphone.over(use, counts)
        cameras.over(use, counts)
        replace { it.takeIf { one -> one.use !== use } }
    }

    private fun replace(by: (Ran) -> Ran?) {
        fun Set<Ran>.replaced() = if (all { by(it) == it }) this else mapNotNullTo(HashSet(), by)
        before = before.replaced()
        open.indices.forEach { i -> open[i] = open[i].let { Stretch(it.ran.replaced(), it.ms, it.window) } }
        microphone.replace(by)
        cameras.replace(by)
    }

    /**
     * How long with the screen off since the last unlock a use that [counts] had sound, or a camera was in use; and how long none had
     * and one had silence. Two at once count once. What a call may still make its own counts as what ran before it, as a call would leave it.
     */
    fun total(kind: SensorKind, counts: (Ran) -> Boolean): Pair<Long, Long> {
        val (heard, silent) = tally(kind).total(counts)
        val now = before.filter { it.use.kind == kind && counts(it) }
        val ms = openMs()
        return if (now.any { !it.silenced }) heard + ms to silent else heard to silent + if (now.isEmpty()) 0 else ms
    }

    private fun openMs() = open.sumOf { if (it.window == window) it.ms else 0 }

    /** How long, of what a call may still make its own, [use] counts as having run with the screen off. */
    fun openOff(use: HeldUse): Long = if (before.any { it.use === use }) open.sumOf { if (it.window != null) it.ms else 0 } else 0

    /** The phone was unlocked: the time after the screen next goes off is counted anew. */
    fun unlocked() {
        window++
        microphone = Tally()
        cameras = Tally()
        began = null
        times = 0
        offMs = 0
    }

    /** Forgets everything. */
    fun clear() {
        unlocked()
        open.clear()
        before = emptySet()
        dark = false
    }

    /** The time of one kind: for each group that ran at once and of which it is not known yet whether they count; and what is known. */
    private class Tally {
        /** [silent]: one that counts had silence meanwhile. */
        private data class Group(val open: Set<Ran>, val silent: Boolean)

        private val groups = HashMap<Group, Long>()
        private var heard = 0L
        private var silent = 0L

        fun add(ran: Set<Ran>, ms: Long, silent: Boolean = false) {
            if (ran.isNotEmpty()) groups.merge(Group(ran, silent), ms, Long::plus) else if (silent) this.silent += ms
            // Only a flood of recordings begun and silenced by turns comes here: the shortest time counts, whoever ran, so that none hides by it.
            if (groups.size > MOST) groups.minBy { it.value }.key.let { heard += groups.remove(it) ?: 0 }
        }

        fun replace(by: (Ran) -> Ran?) = anew { group, ms -> add(group.open.mapNotNullTo(HashSet(), by), ms, group.silent) }

        fun over(use: HeldUse, counts: Boolean) = anew { group, ms ->
            val (its, others) = group.open.partition { it.use === use }
            val known = if (counts) its.filter { it.within } else emptyList()
            if (known.any { !it.silenced }) heard += ms else add(others.toSet(), ms, group.silent || known.isNotEmpty())
        }

        private fun anew(add: (Group, Long) -> Unit) {
            val all = groups.toList()
            groups.clear()
            for ((group, ms) in all) add(group, ms)
        }

        fun total(counts: (Ran) -> Boolean): Pair<Long, Long> {
            var sound = heard
            var silence = silent
            for ((group, ms) in groups) {
                val counted = group.open.filter(counts)
                if (counted.any { !it.silenced }) sound += ms else if (group.silent || counted.isNotEmpty()) silence += ms
            }
            return sound to silence
        }
    }

    private companion object {
        /** The most groups held of each kind. */
        const val MOST = 256
    }
}
